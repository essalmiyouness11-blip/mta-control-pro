package com.agency.mtacontrol.service.cloud;

import com.agency.mtacontrol.model.IpAllocation;
import com.agency.mtacontrol.service.dns.DesecAccountManager;
import com.agency.mtacontrol.service.dns.DesecDnsService;
import com.agency.mtacontrol.service.dns.DnsProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.services.ec2.Ec2Client;
import software.amazon.awssdk.services.ec2.model.*;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * Secondary IP Renewal Service - Reusable service for automating IP renewal operations
 * on secondary private IPs of EC2 instances.
 *
 * Features:
 * - Discover secondary IPs from instances
 * - Remove RDNS (AWS PTR + forward DNS A records)
 * - Release old Elastic IPs
 * - Allocate new Elastic IPs
 * - Associate new IPs with secondary private IPs
 * - Set new RDNS (AWS PTR + forward DNS A records)
 * - Configurable delays for retry and propagation
 * - DNS provider integration (DeSec, etc.)
 */
public class SecondaryIPRenewalService {

    private static final Logger log = LoggerFactory.getLogger(SecondaryIPRenewalService.class);

    // Default delay configurations (in seconds for user-friendliness)
    public static final int DEFAULT_RETRY_ATTEMPTS = 3;
    public static final int DEFAULT_RETRY_DELAY_SECONDS = 2;           // Wait between retries
    public static final int DEFAULT_PROPAGATION_DELAY_SECONDS = 5;     // DNS propagation wait
    public static final int DEFAULT_OPERATION_DELAY_SECONDS = 1;       // Between AWS API calls (rate limit safe)
    public static final int DEFAULT_RELEASE_WAIT_SECONDS = 15;         // Wait after ALL IPs released before allocating new ones

    // AWS Rate limit safety - operations per minute targets
    // EC2 Elastic IP API: ~100 requests/second burst, sustained ~20/s
    // ModifyAddressAttribute (PTR): ~20/s is safe
    public static final int SAFE_OPERATIONS_PER_MINUTE = 60;

    // Parallel execution settings
    public static final int DEFAULT_MAX_CONCURRENT_OPERATIONS = 10; // Safe concurrency for AWS
    public static final int DEFAULT_BATCH_DELAY_SECONDS = 1;        // Delay between operations

    private final AWSClientFactory clientFactory;
    private final AWSNetworkService networkService;

    // Thread pool for parallel operations
    private ExecutorService executorService;

    // Control flags for Stop/Pause/Resume
    private volatile boolean stopRequested = false;
    private volatile boolean pauseRequested = false;
    private volatile boolean networkPauseOccurred = false; // Set when auto-pause triggers during a phase
    private final Object pauseLock = new Object();

    // Configurable delay settings (stored in seconds)
    private int retryAttempts = DEFAULT_RETRY_ATTEMPTS;
    private int retryDelaySeconds = DEFAULT_RETRY_DELAY_SECONDS;
    private int propagationDelaySeconds = DEFAULT_PROPAGATION_DELAY_SECONDS;
    private int operationDelaySeconds = DEFAULT_OPERATION_DELAY_SECONDS;
    private int releaseWaitSeconds = DEFAULT_RELEASE_WAIT_SECONDS;     // Wait between release and allocate phases
    private boolean useExponentialBackoff = true;  // AWS best practice
    private int maxConcurrentOperations = DEFAULT_MAX_CONCURRENT_OPERATIONS;
    private int batchDelaySeconds = DEFAULT_BATCH_DELAY_SECONDS;
    private java.util.concurrent.Semaphore externalRateLimiter = null;  // Shared across instances if set

    public SecondaryIPRenewalService(AWSClientFactory clientFactory) {
        this.clientFactory = clientFactory;
        this.networkService = new AWSNetworkService(clientFactory);
    }

    // ==================== Configuration (all delays in seconds) ====================

    public SecondaryIPRenewalService withRetryAttempts(int attempts) {
        this.retryAttempts = attempts;
        return this;
    }

    public SecondaryIPRenewalService withRetryDelaySeconds(int delaySeconds) {
        this.retryDelaySeconds = delaySeconds;
        return this;
    }

    public SecondaryIPRenewalService withPropagationDelaySeconds(int delaySeconds) {
        this.propagationDelaySeconds = delaySeconds;
        return this;
    }

    public SecondaryIPRenewalService withOperationDelaySeconds(int delaySeconds) {
        this.operationDelaySeconds = delaySeconds;
        return this;
    }

    public SecondaryIPRenewalService withReleaseWaitSeconds(int delaySeconds) {
        this.releaseWaitSeconds = delaySeconds;
        return this;
    }

    public SecondaryIPRenewalService withExponentialBackoff(boolean enabled) {
        this.useExponentialBackoff = enabled;
        return this;
    }

    public SecondaryIPRenewalService withMaxConcurrentOperations(int maxConcurrent) {
        this.maxConcurrentOperations = Math.max(1, Math.min(maxConcurrent, 10)); // Cap between 1-10
        return this;
    }

    public SecondaryIPRenewalService withBatchDelaySeconds(int delaySeconds) {
        this.batchDelaySeconds = delaySeconds;
        return this;
    }

    /**
     * Set an external rate limiter (shared semaphore) instead of creating a local one.
     * Enables cross-instance rate limiting when multiple services share the same semaphore.
     */
    public SecondaryIPRenewalService withExternalRateLimiter(java.util.concurrent.Semaphore rateLimiter) {
        this.externalRateLimiter = rateLimiter;
        return this;
    }

    // ==================== Control Methods (Stop/Pause/Resume) ====================

    /**
     * Request to stop the renewal operation.
     * The operation will stop at the next safe point.
     */
    public void requestStop() {
        this.stopRequested = true;
        this.pauseRequested = false; // Unpause if paused so it can stop
        synchronized (pauseLock) {
            pauseLock.notifyAll();
        }
        log.info("Stop requested for IP renewal operation");
    }

    /**
     * Request to pause the renewal operation.
     * The operation will pause at the next safe point.
     */
    public void requestPause() {
        this.pauseRequested = true;
        log.info("Pause requested for IP renewal operation");
    }

    /**
     * Resume a paused renewal operation.
     */
    public void requestResume() {
        this.pauseRequested = false;
        synchronized (pauseLock) {
            pauseLock.notifyAll();
        }
        log.info("Resume requested for IP renewal operation");
    }

    /**
     * Reset control flags for a new operation.
     */
    public void resetControlFlags() {
        this.stopRequested = false;
        this.networkPauseOccurred = false;
        this.pauseRequested = false;
    }

    /**
     * Check if stop was requested.
     */
    public boolean isStopRequested() {
        return stopRequested;
    }

    /**
     * Check if pause was requested.
     */
    public boolean isPauseRequested() {
        return pauseRequested;
    }

    /**
     * Check for pause/stop and wait if paused.
     * @return true if should continue, false if stop requested
     */
    private boolean checkPauseAndStop(ProgressCallback progressCallback) throws InterruptedException {
        if (stopRequested) {
            return false;
        }
        if (pauseRequested) {
            boolean networkPause = !com.agency.mtacontrol.service.NetworkHealthCheck.isInternetAvailable();
            notifyProgress(progressCallback, -1, networkPause
                    ? "⏸️ PAUSED — Network down, waiting for recovery..."
                    : "⏸️ PAUSED - Click Resume to continue...");
            synchronized (pauseLock) {
                while (pauseRequested && !stopRequested) {
                    pauseLock.wait(5000); // Check every 5 seconds
                    // Auto-resume if network comes back (only for network-triggered pauses)
                    if (pauseRequested && networkPause
                            && com.agency.mtacontrol.service.NetworkHealthCheck.isInternetAvailable()) {
                        notifyProgress(progressCallback, -1, "✅ Network restored — auto-resuming...");
                        pauseRequested = false;
                    }
                }
            }
            if (stopRequested) {
                return false;
            }
            notifyProgress(progressCallback, -1, "▶️ RESUMED - Continuing operation...");
        }
        return true;
    }

    /**
     * Triggers auto-pause when network error is detected during parallel tasks.
     * Called from catch blocks inside parallel execution loops.
     */
    private void autoPauseOnNetworkError(ProgressCallback callback, String ipInfo, Exception e) {
        if (!stopRequested) {
            log.warn("Network error for {} — triggering auto-pause: {}", ipInfo, e.getMessage());
            notifyProgress(callback, -1, "⚠️ Network error detected (" + ipInfo + ") — auto-pausing...");
            networkPauseOccurred = true;
            requestPause();
        }
    }

    /**
     * After a phase completes, check if network pause occurred during it.
     * If so, wait for resume then return true (caller should retry the phase).
     * Returns false if no retry needed.
     */
    private boolean shouldRetryPhaseAfterNetworkPause(ProgressCallback callback) throws InterruptedException {
        if (networkPauseOccurred && !stopRequested) {
            notifyProgress(callback, -1, "⏸ Phase had network errors — waiting for network recovery to retry...");
            // Wait for the pause to resolve (either auto-resume or user resume)
            if (!checkPauseAndStop(callback)) {
                return false; // Stop requested during pause
            }
            // Network recovered — clear flag and signal retry
            networkPauseOccurred = false;
            notifyProgress(callback, -1, "🔄 Retrying phase after network recovery...");
            return true;
        }
        return false;
    }

    /**
     * Reset network pause flag after a phase completes successfully.
     * Ensures a subsequent phase can re-trigger auto-pause if needed.
     */
    private void resetNetworkPauseAfterPhase() {
        if (networkPauseOccurred) {
            log.debug("Clearing networkPauseOccurred flag after successful phase completion");
            networkPauseOccurred = false;
        }
    }

    // Convert seconds to milliseconds for internal use
    private long toMs(int seconds) {
        return seconds * 1000L;
    }

    // Calculate delay with exponential backoff: base * 2^attempt
    private long calculateBackoffDelay(int attempt) {
        if (useExponentialBackoff) {
            return toMs(retryDelaySeconds) * (1L << attempt);  // 2^attempt
        }
        return toMs(retryDelaySeconds);
    }

    // ==================== Discovery ====================

    /**
     * Discovers secondary IPs for ALL running instances.
     */
    public List<SecondaryIPInfo> discoverAllSecondaryIPs() {
        try {
            Ec2Client ec2 = clientFactory.createEc2Client();
            DescribeInstancesRequest request = DescribeInstancesRequest.builder()
                    .filters(Filter.builder()
                            .name("instance-state-name")
                            .values("running")
                            .build())
                    .build();
            DescribeInstancesResponse response = ec2.describeInstances(request);

            List<String> instanceIds = new ArrayList<>();
            for (Reservation reservation : response.reservations()) {
                for (Instance instance : reservation.instances()) {
                    instanceIds.add(instance.instanceId());
                }
            }

            if (!instanceIds.isEmpty()) {
                return discoverSecondaryIPs(instanceIds);
            }
        } catch (Exception e) {
            log.error("Error discovering all secondary IPs: {}", e.getMessage(), e);
        }
        return new ArrayList<>();
    }

    /**
     * Discovers secondary IPs for selected instances.
     * Only returns IPs attached to secondary private IPs (excludes primary).
     */
    /**
     * Legacy API — returns an empty list on failure, which is indistinguishable
     * from "genuinely no secondary IPs". Prefer {@link #discoverSecondaryIPsResult}
     * for new code so callers can render a proper "couldn't load" state.
     */
    public List<SecondaryIPInfo> discoverSecondaryIPs(List<String> instanceIds) {
        AwsCallResult<List<SecondaryIPInfo>> r = discoverSecondaryIPsResult(instanceIds);
        return r.isOk() ? r.value() : new ArrayList<>();
    }

    /**
     * Discover secondary IPs with a discriminated result. Distinguishes
     * empty-list-because-no-IPs from empty-list-because-the-call-failed.
     * Retries network failures with exponential backoff.
     */
    public AwsCallResult<List<SecondaryIPInfo>> discoverSecondaryIPsResult(List<String> instanceIds) {
        return AwsCallWrapper.call("discover-secondary-ips", () -> discoverSecondaryIPsInternal(instanceIds));
    }

    private List<SecondaryIPInfo> discoverSecondaryIPsInternal(List<String> instanceIds) throws Exception {
        List<SecondaryIPInfo> result = new ArrayList<>();

        try {
            Ec2Client ec2 = clientFactory.createEc2Client();
            DescribeInstancesRequest instanceRequest = DescribeInstancesRequest.builder()
                    .instanceIds(instanceIds)
                    .build();
            DescribeInstancesResponse instanceResponse = ec2.describeInstances(instanceRequest);

            // Get all Elastic IPs
            DescribeAddressesResponse addressResponse = ec2.describeAddresses(DescribeAddressesRequest.builder().build());
            Map<String, Address> addressByPrivateIp = new HashMap<>();
            for (Address addr : addressResponse.addresses()) {
                if (addr.privateIpAddress() != null) {
                    addressByPrivateIp.put(addr.privateIpAddress(), addr);
                }
            }

            // Get PTR records for all allocation IDs
            Map<String, String> ptrRecords = getPtrRecords(ec2, addressResponse.addresses());

            // Process each instance
            for (Reservation reservation : instanceResponse.reservations()) {
                for (Instance instance : reservation.instances()) {
                    String instanceId = instance.instanceId();
                    String instanceName = instance.tags().stream()
                            .filter(t -> t.key().equals("Name"))
                            .map(Tag::value)
                            .findFirst()
                            .orElse(instanceId);

                    // Process network interfaces
                    for (InstanceNetworkInterface eni : instance.networkInterfaces()) {
                        String eniId = eni.networkInterfaceId();

                        for (InstancePrivateIpAddress privateIpInfo : eni.privateIpAddresses()) {
                            String privateIp = privateIpInfo.privateIpAddress();
                            boolean isPrimary = privateIpInfo.primary();

                            // Skip primary IPs
                            if (isPrimary) {
                                continue;
                            }

                            SecondaryIPInfo info = new SecondaryIPInfo();
                            info.instanceId = instanceId;
                            info.instanceName = instanceName;
                            info.networkInterfaceId = eniId;
                            info.privateIp = privateIp;

                            // Check if this private IP has an Elastic IP
                            Address elasticIp = addressByPrivateIp.get(privateIp);
                            if (elasticIp != null) {
                                info.publicIp = elasticIp.publicIp();
                                info.allocationId = elasticIp.allocationId();
                                info.associationId = elasticIp.associationId();
                                info.hasPublicIp = true;

                                // Get RDNS from pre-fetched PTR records
                                String ptrRecord = ptrRecords.get(elasticIp.allocationId());
                                if (ptrRecord != null && !ptrRecord.isEmpty() &&
                                        !ptrRecord.contains("ec2-") && !ptrRecord.contains("compute.amazonaws.com")) {
                                    info.currentRdns = ptrRecord;
                                    info.hasRdns = true;
                                } else {
                                    info.hasRdns = false;
                                }
                            } else {
                                // Secondary private IP without public IP attached
                                info.hasPublicIp = false;
                                info.hasRdns = false;
                            }

                            result.add(info);
                        }
                    }
                }
            }
        } catch (Exception e) {
            // Don't swallow — let AwsCallWrapper classify + retry.
            // The legacy signature catches and returns the empty list above;
            // the Result signature propagates so callers see the real status.
            log.debug("Error discovering secondary IPs (will be classified + retried): {}", e.getMessage());
            throw e;
        }

        return result;
    }

    /**
     * Get PTR records for a list of addresses.
     */
    private Map<String, String> getPtrRecords(Ec2Client ec2, List<Address> addresses) {
        Map<String, String> ptrRecords = new HashMap<>();

        List<String> allocationIds = addresses.stream()
                .map(Address::allocationId)
                .filter(Objects::nonNull)
                .toList();

        if (allocationIds.isEmpty()) {
            return ptrRecords;
        }

        try {
            DescribeAddressesAttributeRequest request = DescribeAddressesAttributeRequest.builder()
                    .allocationIds(allocationIds)
                    .attribute(AddressAttributeName.DOMAIN_NAME)
                    .build();

            DescribeAddressesAttributeResponse response = ec2.describeAddressesAttribute(request);

            for (AddressAttribute attr : response.addresses()) {
                if (attr.ptrRecord() != null && !attr.ptrRecord().isBlank()) {
                    ptrRecords.put(attr.allocationId(), attr.ptrRecord());
                }
            }
        } catch (Exception e) {
            log.warn("Could not fetch PTR records: {}", e.getMessage());
        }

        return ptrRecords;
    }

    // ==================== Renewal Operations ====================

    /**
     * Instance-based IP renewal with PARALLEL processing for speed.
     * Uses controlled concurrency to respect AWS rate limits.
     * Includes Stop/Pause/Resume support and release verification.
     *
     * Flow (all phases execute in parallel where possible):
     * 1. PHASE 1 - CLEANUP: Remove ALL RDNS (parallel by instance)
     * 2. PHASE 2 - RELEASE: Disassociate + Release ALL old IPs (parallel by instance)
     * 3. VERIFY PHASE: Verify ALL IPs were successfully released
     * 4. WAIT PHASE: User-configurable delay (default 60s) to let AWS "forget" old IPs
     * 5. PHASE 3 - ALLOCATE: Allocate new IPs for all instances' private IPs (parallel)
     * 6. PHASE 4 - ASSOCIATE: Associate new IPs with private IPs (parallel by instance)
     * 7. PHASE 5 - RDNS: Set new RDNS for all instances (parallel by instance)
     *
     * This ensures all old IPs are fully released before any new ones are allocated,
     * reducing the chance of getting the same IPs back.
     */
    /**
     * Backward-compatible entry point: single RDNS config for all IPs.
     * Converts to a single-group list and delegates.
     */
    public RenewalResult renewSecondaryIPs(List<SecondaryIPInfo> ipsToRenew,
                                           RdnsConfiguration rdnsConfig,
                                           ProgressCallback progressCallback) {
        if (rdnsConfig == null || !rdnsConfig.enabled) {
            return renewSecondaryIPs(ipsToRenew, Collections.emptyList(), progressCallback);
        }
        // Convert single config to single-group list with all instances
        RdnsGroupConfiguration singleGroup = new RdnsGroupConfiguration();
        singleGroup.name = "Default";
        singleGroup.pattern = rdnsConfig.pattern;
        singleGroup.domain = rdnsConfig.domain;
        singleGroup.startIndex = rdnsConfig.startIndex;
        singleGroup.forwardDnsProvider = rdnsConfig.forwardDnsProvider != null ?
                rdnsConfig.forwardDnsProvider : rdnsConfig.dnsService;
        singleGroup.dnsPropagationSeconds = rdnsConfig.dnsPropagationSeconds;
        singleGroup.desecCreateNew = rdnsConfig.desecCreateNew;
        singleGroup.desecNewDomain = rdnsConfig.desecNewDomain;
        singleGroup.desecApiToken = rdnsConfig.desecApiToken;
        singleGroup.instanceIds = ipsToRenew.stream()
                .map(ip -> ip.instanceId).distinct().collect(Collectors.toList());
        return renewSecondaryIPs(ipsToRenew, List.of(singleGroup), progressCallback);
    }

    /**
     * Main renewal method with RDNS group support (backward compatible, no SPF groups).
     */
    public RenewalResult renewSecondaryIPs(List<SecondaryIPInfo> ipsToRenew,
                                           List<RdnsGroupConfiguration> rdnsGroups,
                                           ProgressCallback progressCallback) {
        return renewSecondaryIPs(ipsToRenew, rdnsGroups, Collections.emptyList(), null, progressCallback);
    }

    /**
     * Full renewal method with RDNS + SPF group support.
     * Optimized pipeline:
     *   Phase 1: Remove old RDNS (parallel)
     *   Phase 2: Release old IPs (parallel)
     *   Phase 3: Allocate new IPs (parallel)
     *   Phase 4: Associate + RDNS A records + SPF A records (ALL parallel)
     *   Phase 5: DNS Propagation Wait (after Phase 4 completes)
     *   Phase 6: PTR + SPF TXT + DMARC TXT (ALL parallel)
     */
    public RenewalResult renewSecondaryIPs(List<SecondaryIPInfo> ipsToRenew,
                                           List<RdnsGroupConfiguration> rdnsGroups,
                                           List<SpfGroupConfiguration> spfGroups,
                                           com.agency.mtacontrol.service.dns.SpfDmarcService spfDmarcService,
                                           ProgressCallback progressCallback) {
        // Reset control flags for new operation
        resetControlFlags();

        RenewalResult result = new RenewalResult();
        result.totalIps = ipsToRenew.size();
        result.details = new ArrayList<>();
        result.currentPhase = "INITIALIZING";

        if (ipsToRenew.isEmpty()) {
            result.success = true;
            result.message = "No IPs to renew";
            result.currentPhase = "COMPLETED";
            return result;
        }

        // Create thread pool for parallel operations
        executorService = Executors.newFixedThreadPool(maxConcurrentOperations);
        Semaphore rateLimiter = (externalRateLimiter != null)
                ? externalRateLimiter : new Semaphore(maxConcurrentOperations);

        // Group IPs by instance for instance-centric processing
        Map<String, List<SecondaryIPInfo>> ipsByInstance = new LinkedHashMap<>();
        for (SecondaryIPInfo ip : ipsToRenew) {
            ipsByInstance.computeIfAbsent(ip.instanceId, k -> new ArrayList<>()).add(ip);
        }

        int totalInstances = ipsByInstance.size();
        log.info("Starting PARALLEL IP renewal for {} IPs across {} instances (concurrency: {})",
                ipsToRenew.size(), totalInstances, maxConcurrentOperations);
        notifyProgress(progressCallback, 0,
                "🚀 START | Parallel renewal: " + ipsToRenew.size() + " IPs across " + totalInstances + " instances (×" + maxConcurrentOperations + " threads)");

        // Thread-safe detail map and tracking
        Map<String, IPRenewalDetail> detailMap = new ConcurrentHashMap<>();
        List<String> releasedAllocationIds = Collections.synchronizedList(new ArrayList<>());
        Map<String, IpAllocation> newAllocations = new ConcurrentHashMap<>();
        AtomicInteger successfulReleases = new AtomicInteger(0);
        AtomicInteger failedReleases = new AtomicInteger(0);

        for (SecondaryIPInfo ip : ipsToRenew) {
            IPRenewalDetail detail = new IPRenewalDetail();
            detail.instanceId = ip.instanceId;
            detail.instanceName = ip.instanceName;
            detail.privateIp = ip.privateIp;
            detail.oldPublicIp = ip.publicIp;
            detail.oldAllocationId = ip.allocationId;
            detail.phase = "PENDING";
            detailMap.put(ip.privateIp, detail);
        }

        try {
            // ============ PHASE 1: Remove ALL RDNS (PARALLEL) ============
            ensureNetworkAvailable(progressCallback);
            if (!checkPauseAndStop(progressCallback)) {
                result.stopped = true;
                result.message = "Operation stopped by user";
                result.currentPhase = "STOPPED";
                return finalizeResult(result, detailMap, totalInstances, "STOPPED");
            }

            result.currentPhase = "PHASE_1_RDNS_REMOVAL";
            notifyProgress(progressCallback, 5, "📋 PHASE 1/5 | Removing RDNS records in parallel...");

            // Only process IPs that have public IPs with RDNS
            List<SecondaryIPInfo> ipsWithRdns = ipsToRenew.stream()
                    .filter(ip -> ip.hasPublicIp && ip.hasRdns && ip.currentRdns != null)
                    .toList();

            // Delete old wildcard A records for groups using wildcard mode
            for (RdnsGroupConfiguration group : rdnsGroups) {
                if (group.manualDomain || group.forwardDnsProvider == null) continue;
                if (group.useWildcard) {
                    try {
                        group.forwardDnsProvider.deleteARecord("*");
                        log.info("Deleted old wildcard A record *.{}", group.domain);
                        notifyProgress(progressCallback, 6, "🗑️ Old wildcard *." + group.domain + " deleted");
                    } catch (Exception e) {
                        log.debug("No old wildcard A record to delete for {}: {}", group.domain, e.getMessage());
                    }
                }
            }

            if (ipsWithRdns.isEmpty()) {
                notifyProgress(progressCallback, 15,
                        "⏭️ PHASE 1/5 SKIPPED | No existing RDNS to remove");
            }

            if (!ipsWithRdns.isEmpty()) {
                AtomicInteger rdnsRemoveCount = new AtomicInteger(0);
                AtomicInteger rdnsRemoveSuccess = new AtomicInteger(0);
                AtomicInteger rdnsRemoveFailed = new AtomicInteger(0);
                int totalRdns = ipsWithRdns.size();

                List<CompletableFuture<Void>> rdnsFutures = new ArrayList<>();
                for (SecondaryIPInfo ip : ipsWithRdns) {
                    if (stopRequested) break;

                    CompletableFuture<Void> future = CompletableFuture.runAsync(() -> {
                        if (stopRequested) return;
                        try {
                            rateLimiter.acquire();
                            try {
                                if (stopRequested) return;
                                detailMap.get(ip.privateIp).phase = "REMOVING_RDNS";
                                removeRdns(ip, null);
                                detailMap.get(ip.privateIp).rdnsRemoved = true;
                                int success = rdnsRemoveSuccess.incrementAndGet();
                                int count = rdnsRemoveCount.incrementAndGet();
                                int progress = 5 + (count * 10 / totalRdns);
                                notifyProgress(progressCallback, progress,
                                        "🗑️ RDNS Remove | ✓ " + success + " | " + count + "/" + totalRdns + " | " + ip.publicIp);
                            } finally {
                                rateLimiter.release();
                                if (!stopRequested) Thread.sleep(toMs(batchDelaySeconds));
                            }
                        } catch (Exception e) {
                            rdnsRemoveFailed.incrementAndGet();
                            rdnsRemoveCount.incrementAndGet();
                            log.warn("Failed to remove RDNS for {}: {}", ip.publicIp, e.getMessage());
                            notifyProgress(progressCallback, -1,
                                    "⚠️ RDNS Remove | WARN: " + ip.publicIp + " - " + e.getMessage());
                        }
                    }, executorService);
                    rdnsFutures.add(future);
                }

                CompletableFuture.allOf(rdnsFutures.toArray(new CompletableFuture[0])).join();

                notifyProgress(progressCallback, 15,
                        "✅ PHASE 1 COMPLETE | RDNS Removed: " + rdnsRemoveSuccess.get() + "/" + totalRdns +
                                (rdnsRemoveFailed.get() > 0 ? " | ⚠️ Failed: " + rdnsRemoveFailed.get() : ""));
                resetNetworkPauseAfterPhase();
            }

            // ============ PHASE 2: DISASSOCIATE + RELEASE ALL old IPs (PARALLEL) ============
            // Filter only IPs that have public IPs to release
            List<SecondaryIPInfo> ipsWithPublicIps = ipsToRenew.stream()
                    .filter(ip -> ip.hasPublicIp && ip.allocationId != null)
                    .toList();

            if (ipsWithPublicIps.isEmpty()) {
                // SKIP RELEASE PHASE - No public IPs to release
                notifyProgress(progressCallback, 38,
                        "⏭️ PHASE 2/5 SKIPPED | No public IPs attached to release - proceeding to allocation...");
                log.info("Skipping release phase - no public IPs attached to secondary private IPs");
            } else {
                ensureNetworkAvailable(progressCallback);
                if (!checkPauseAndStop(progressCallback)) {
                    result.stopped = true;
                    return finalizeResult(result, detailMap, totalInstances, "STOPPED");
                }

                result.currentPhase = "PHASE_2_RELEASE";
                notifyProgress(progressCallback, 20, "📋 PHASE 2/5 | Releasing " + ipsWithPublicIps.size() + " public IPs in parallel...");

                AtomicInteger releaseCount = new AtomicInteger(0);
                int totalRelease = ipsWithPublicIps.size();

                List<CompletableFuture<Void>> releaseFutures = new ArrayList<>();
                for (SecondaryIPInfo ip : ipsWithPublicIps) {
                    if (stopRequested) break;

                    CompletableFuture<Void> future = CompletableFuture.runAsync(() -> {
                        if (stopRequested) return;
                        IPRenewalDetail detail = detailMap.get(ip.privateIp);
                        try {
                            rateLimiter.acquire();
                            try {
                                if (stopRequested) return;
                                detail.phase = "DISASSOCIATING";

                                // Disassociate first
                                if (ip.associationId != null) {
                                    disassociateWithRetry(ip.associationId);
                                    notifyProgress(progressCallback, -1,
                                            "🔗 Disassociated | " + ip.publicIp + " from " + ip.privateIp);
                                }

                                detail.phase = "RELEASING";

                                // Then release with retry. releaseWithRetry now THROWS on
                                // final failure (with the real AWS error in the message),
                                // so the catch block below records the actual cause —
                                // e.g. "Rate exceeded", "InvalidAllocationID.NotFound" —
                                // instead of the generic "Release failed after retries"
                                // that used to be shown for every failed row. A boolean
                                // false now means "interrupted" and is silent.
                                if (releaseWithRetry(ip.allocationId)) {
                                    detail.oldIpReleased = true;
                                    detail.phase = "RELEASED";
                                    releasedAllocationIds.add(ip.allocationId);
                                    int success = successfulReleases.incrementAndGet();
                                    int count = releaseCount.incrementAndGet();
                                    int progress = 20 + (count * 15 / totalRelease);
                                    notifyProgress(progressCallback, progress,
                                            "🗑️ Released | ✓ " + success + "/" + totalRelease + " | " + ip.publicIp);
                                }
                                // else branch = interrupted; silent. Errors throw and
                                // land in the catch below with the real message.
                            } finally {
                                rateLimiter.release();
                                if (!stopRequested) Thread.sleep(toMs(batchDelaySeconds));
                            }
                        } catch (Exception e) {
                            if (com.agency.mtacontrol.service.cloud.AWSNetworkService.isRetryableError(e)) {
                                autoPauseOnNetworkError(progressCallback, detail.privateIp, e);
                                return; // Don't mark as failed — will be retried after resume
                            }
                            String msg = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                            detail.error = msg;  // ← raw AWS error, not generic
                            detail.phase = "RELEASE_FAILED";
                            failedReleases.incrementAndGet();
                            releaseCount.incrementAndGet();
                            log.error("Failed to release IP {}: {}", ip.publicIp, msg);
                            notifyProgress(progressCallback, -1,
                                    "❌ Release FAILED | " + ip.publicIp + " — " + msg);
                        }
                    }, executorService);
                    releaseFutures.add(future);
                }

                // Wait for all releases to complete
                CompletableFuture.allOf(releaseFutures.toArray(new CompletableFuture[0])).join();

                // ============ VERIFY PHASE: Verify ALL releases completed ============
                result.currentPhase = "VERIFY_RELEASES";
                int released = successfulReleases.get();
                int failed = failedReleases.get();

                notifyProgress(progressCallback, 35,
                        "🔍 VERIFICATION | Released: " + released + "/" + totalRelease +
                                " | Success: ✓ " + released + " | Failed: ❌ " + failed);

                // Verify by checking AWS that IPs are actually released
                notifyProgress(progressCallback, 36, "🔍 VERIFICATION | Checking AWS for unreleased IPs...");

                List<String> stillAllocated = verifyIPsReleased(ipsWithPublicIps, detailMap);

                if (!stillAllocated.isEmpty()) {
                    notifyProgress(progressCallback, 36,
                            "⚠️ VERIFICATION WARNING | " + stillAllocated.size() + " IP(s) still allocated - attempting retry...");

                    // Retry releasing still-allocated IPs
                    for (String allocId : stillAllocated) {
                        if (stopRequested) break;
                        try {
                            if (releaseWithRetry(allocId)) {
                                successfulReleases.incrementAndGet();
                                failedReleases.decrementAndGet();
                                notifyProgress(progressCallback, -1, "✓ Retry release success: " + allocId);
                            }
                        } catch (Exception e) {
                            log.error("Retry release failed for {}: {}", allocId, e.getMessage());
                        }
                    }

                    // Re-verify
                    stillAllocated = verifyIPsReleased(ipsWithPublicIps, detailMap);
                    if (!stillAllocated.isEmpty()) {
                        notifyProgress(progressCallback, 37,
                                "❌ VERIFICATION FAILED | " + stillAllocated.size() + " IP(s) could not be released!");
                    }
                }

                notifyProgress(progressCallback, 38,
                        "✅ PHASE 2 COMPLETE | Released: " + successfulReleases.get() + "/" + totalRelease +
                                (failedReleases.get() > 0 ? " | ❌ Failed: " + failedReleases.get() : " | All IPs released!"));
                resetNetworkPauseAfterPhase();

                // ============ WAIT PHASE: Wait before allocating new IPs ============
                if (!checkPauseAndStop(progressCallback)) {
                    result.stopped = true;
                    return finalizeResult(result, detailMap, totalInstances, "STOPPED");
                }

                if (releaseWaitSeconds > 0) {
                    result.currentPhase = "WAIT_PHASE";
                    log.info("All IPs released. Waiting {}s before allocating new IPs...", releaseWaitSeconds);
                    notifyProgress(progressCallback, 38,
                            "⏳ WAIT PHASE | Waiting " + formatTime(releaseWaitSeconds) + " before allocation...");

                    for (int remaining = releaseWaitSeconds; remaining > 0 && !stopRequested; remaining--) {
                        notifyProgressStatus(progressCallback, 38,
                                "⏳ WAIT PHASE | " + formatTime(remaining) + " remaining before allocation...");
                        Thread.sleep(1000);
                        if (pauseRequested && !checkPauseAndStop(progressCallback)) {
                            result.stopped = true;
                            return finalizeResult(result, detailMap, totalInstances, "STOPPED");
                        }
                    }
                    notifyProgress(progressCallback, 40, "✅ WAIT COMPLETE | Starting allocation phase...");
                }
            }

            // ============ PHASE 3: ALLOCATE new IPs + ADD A RECORDS (PARALLEL) ============
            ensureNetworkAvailable(progressCallback);
            if (!checkPauseAndStop(progressCallback)) {
                result.stopped = true;
                return finalizeResult(result, detailMap, totalInstances, "STOPPED");
            }

            result.currentPhase = "PHASE_3_ALLOCATE";

            // ============ DeSec Domain Switch per group (if "Create new domain" was selected) ============
            for (RdnsGroupConfiguration group : rdnsGroups) {
                if (stopRequested) break;
                if (group.desecCreateNew && group.desecApiToken != null && group.desecNewDomain != null) {
                    notifyProgress(progressCallback, 42, "🔄 DESEC [" + group.name + "] | Switching to new domain: " + group.desecNewDomain + "...");
                    try {
                        DesecAccountManager accountManager = new DesecAccountManager();
                        DesecAccountManager.DomainSwitchResult switchResult =
                                accountManager.switchDomain(group.desecApiToken, group.desecNewDomain);

                        if (switchResult.success) {
                            String msg = "✅ DESEC [" + group.name + "] | " + switchResult.message;
                            if (switchResult.deletedDomains != null && !switchResult.deletedDomains.isEmpty()) {
                                msg += " (deleted: " + String.join(", ", switchResult.deletedDomains) + ")";
                            }
                            notifyProgress(progressCallback, 44, msg);
                            log.info("DeSec domain switch successful for group {}: {}", group.name, switchResult.message);

                            group.domain = switchResult.newDomain != null ?
                                    switchResult.newDomain.name : group.desecNewDomain;
                            if (!group.domain.endsWith(".dedyn.io")) {
                                group.domain = group.domain + ".dedyn.io";
                            }
                        } else {
                            notifyProgress(progressCallback, 44, "⚠️ DESEC [" + group.name + "] | Domain switch failed: " + switchResult.error);
                            log.warn("DeSec domain switch failed for group {}: {}", group.name, switchResult.error);
                        }
                    } catch (Exception e) {
                        notifyProgress(progressCallback, 44, "⚠️ DESEC [" + group.name + "] | Domain switch error: " + e.getMessage());
                        log.error("DeSec domain switch error for group {}: {}", group.name, e.getMessage(), e);
                    }
                }
            }

            // Build per-group mappings for hostname generation and wildcard creation
            Map<String, RdnsGroupConfiguration> instanceToGroup = new HashMap<>();
            Map<String, AtomicInteger> groupIndexCounters = new HashMap<>();
            for (RdnsGroupConfiguration group : rdnsGroups) {
                groupIndexCounters.put(group.name, new AtomicInteger(group.startIndex));
                for (String id : group.instanceIds) {
                    instanceToGroup.put(id, group);
                }
            }

            Map<String, String> hostnameMap = new ConcurrentHashMap<>();
            AtomicInteger aRecordSuccess = new AtomicInteger(0);
            AtomicInteger aRecordFailed = new AtomicInteger(0);

            // ---- Phase 3a: AWS Allocation (parallel, fast) ----
            notifyProgress(progressCallback, 45, "📋 PHASE 3a/5 | Allocating new IPs in parallel...");

            AtomicInteger allocCount = new AtomicInteger(0);
            AtomicInteger allocSuccess = new AtomicInteger(0);
            AtomicInteger allocFailed = new AtomicInteger(0);
            int totalAlloc = ipsToRenew.size();

            List<CompletableFuture<Void>> allocFutures = new ArrayList<>();
            for (SecondaryIPInfo ip : ipsToRenew) {
                if (stopRequested) break;

                IPRenewalDetail detail = detailMap.get(ip.privateIp);
                if (detail.error != null) {
                    allocCount.incrementAndGet();
                    allocFailed.incrementAndGet();
                    continue;
                }

                CompletableFuture<Void> future = CompletableFuture.runAsync(() -> {
                    if (stopRequested) return;
                    try {
                        rateLimiter.acquire();
                        try {
                            if (stopRequested) return;
                            detail.phase = "ALLOCATING";

                            IpAllocation newAllocation = allocateWithRetry(releasedAllocationIds);
                            if (newAllocation == null) {
                                throw new RuntimeException("Failed to allocate new IP after retries");
                            }
                            newAllocations.put(ip.privateIp, newAllocation);
                            detail.newAllocationId = newAllocation.getAllocationId();
                            detail.newPublicIp = newAllocation.getPublicIp();
                            detail.phase = "ALLOCATED";

                            // Authoritative per-IP update: lets the UI fill in
                            // the "New IP" cell immediately instead of waiting
                            // for end-of-run results.
                            notifyIpDetail(progressCallback, detail);

                            int success = allocSuccess.incrementAndGet();
                            int count = allocCount.incrementAndGet();
                            int progress = 45 + (count * 5 / totalAlloc); // 45-50%
                            notifyProgress(progressCallback, progress,
                                    "🆕 Allocated | ✓ " + success + "/" + totalAlloc + " | " + ip.privateIp + " → " + detail.newPublicIp);

                            // Generate hostname now so it's available for A records phase
                            RdnsGroupConfiguration ipGroup = instanceToGroup.get(ip.instanceId);
                            if (ipGroup != null) {
                                AtomicInteger groupIdx = groupIndexCounters.get(ipGroup.name);
                                int currentIndex = groupIdx.getAndIncrement();
                                String hostname = ipGroup.generateHostname(detail.newPublicIp, currentIndex);
                                hostnameMap.put(detail.newPublicIp, hostname);
                            }
                        } finally {
                            rateLimiter.release();
                            if (!stopRequested) Thread.sleep(toMs(batchDelaySeconds));
                        }
                    } catch (Exception e) {
                        if (com.agency.mtacontrol.service.cloud.AWSNetworkService.isRetryableError(e)) {
                            autoPauseOnNetworkError(progressCallback, detail.privateIp, e);
                            return; // Don't mark as failed — will be retried after resume
                        }
                        detail.error = "Allocation failed: " + e.getMessage();
                        detail.phase = "ALLOCATE_FAILED";
                        allocFailed.incrementAndGet();
                        allocCount.incrementAndGet();
                        log.error("Failed to allocate IP for {}: {}", ip.privateIp, e.getMessage());
                        notifyProgress(progressCallback, -1,
                                "❌ Allocate FAILED | " + ip.privateIp + " - " + e.getMessage());
                    }
                }, executorService);
                allocFutures.add(future);
            }

            CompletableFuture.allOf(allocFutures.toArray(new CompletableFuture[0])).join();

            // Retry failed allocations after network recovery
            if (shouldRetryPhaseAfterNetworkPause(progressCallback)) {
                notifyProgress(progressCallback, 42, "🔄 Retrying Phase 3 allocations after network recovery...");
                ensureNetworkAvailable(progressCallback);
                List<CompletableFuture<Void>> retryFutures = new ArrayList<>();
                for (SecondaryIPInfo ip : ipsToRenew) {
                    IPRenewalDetail detail = detailMap.get(ip.privateIp);
                    if (detail != null && "ALLOCATE_FAILED".equals(detail.phase)) {
                        retryFutures.add(CompletableFuture.runAsync(() -> {
                            try {
                                detail.phase = "ALLOCATING";
                                IpAllocation alloc = networkService.allocateElasticIpWithAntiStickiness(3);
                                detail.newPublicIp = alloc.getPublicIp();
                                detail.newAllocationId = alloc.getAllocationId();
                                detail.phase = "ALLOCATED";
                                notifyIpDetail(progressCallback, detail);
                                allocSuccess.incrementAndGet();
                                allocFailed.decrementAndGet();
                                notifyProgress(progressCallback, -1, "✅ Retry Alloc OK | " + ip.privateIp + " → " + alloc.getPublicIp());
                            } catch (Exception e) {
                                detail.error = "Retry alloc failed: " + e.getMessage();
                                notifyProgress(progressCallback, -1, "❌ Retry Alloc FAILED | " + ip.privateIp);
                            }
                        }, executorService));
                    }
                }
                if (!retryFutures.isEmpty()) {
                    CompletableFuture.allOf(retryFutures.toArray(new CompletableFuture[0])).join();
                }
            }

            notifyProgress(progressCallback, 50,
                    "✅ PHASE 3a COMPLETE | Allocated: " + allocSuccess.get() + "/" + totalAlloc +
                            (allocFailed.get() > 0 ? " | ❌ Failed: " + allocFailed.get() : ""));

            // ============ PHASE 4: Associate + RDNS A Records + SPF A Records (ALL IN PARALLEL) ============
            ensureNetworkAvailable(progressCallback);
            if (!checkPauseAndStop(progressCallback)) {
                result.stopped = true;
                return finalizeResult(result, detailMap, totalInstances, "STOPPED");
            }

            result.currentPhase = "PHASE_4_ASSOCIATE_DNS";
            notifyProgress(progressCallback, 51, "📋 PHASE 4/6 | Associate + DNS A records (RDNS + SPF) in parallel...");

            // Build instance → new IPs map for SPF groups
            Map<String, List<String>> newIpsByInstance = new ConcurrentHashMap<>();
            for (SecondaryIPInfo ip : ipsToRenew) {
                IPRenewalDetail detail = detailMap.get(ip.privateIp);
                if (detail != null && detail.newPublicIp != null && detail.error == null) {
                    newIpsByInstance.computeIfAbsent(ip.instanceId, k -> new ArrayList<>()).add(detail.newPublicIp);
                }
            }

            // --- Task A: RDNS A Records (parallel per group) ---
            CompletableFuture<Void> rdnsDnsFuture;
            if (!rdnsGroups.isEmpty() && !stopRequested) {
                List<CompletableFuture<Void>> groupFutures = new ArrayList<>();
                final int totalGroups = rdnsGroups.size();

                for (RdnsGroupConfiguration group : rdnsGroups) {
                    if (stopRequested) break;
                    if (group.manualDomain) {
                        notifyProgress(progressCallback, -1, "⏭️ RDNS " + group.name + " | Manual domain — skipping DNS");
                        continue;
                    }
                    DnsProvider groupDnsProvider = group.forwardDnsProvider;
                    if (groupDnsProvider == null) continue;

                    List<String> groupIps = new ArrayList<>();
                    for (SecondaryIPInfo ip : ipsToRenew) {
                        RdnsGroupConfiguration ipGroup = instanceToGroup.get(ip.instanceId);
                        if (ipGroup == group) {
                            IPRenewalDetail detail = detailMap.get(ip.privateIp);
                            if (detail != null && detail.newPublicIp != null && detail.error == null) {
                                groupIps.add(detail.newPublicIp);
                            }
                        }
                    }
                    if (groupIps.isEmpty()) continue;

                    final List<String> finalGroupIps = groupIps;
                    groupFutures.add(CompletableFuture.runAsync(() -> {
                        if (stopRequested) return;
                        try {
                            processGroupDns(group, finalGroupIps, groupDnsProvider, hostnameMap,
                                    aRecordSuccess, aRecordFailed, progressCallback, totalGroups);
                        } catch (Exception e) {
                            log.error("[{}] RDNS DNS failed: {}", group.name, e.getMessage());
                            notifyProgress(progressCallback, -1, "❌ RDNS " + group.name + " | DNS failed: " + e.getMessage());
                        }
                    }, executorService));
                }
                rdnsDnsFuture = groupFutures.isEmpty()
                        ? CompletableFuture.completedFuture(null)
                        : CompletableFuture.allOf(groupFutures.toArray(new CompletableFuture[0]));
            } else {
                rdnsDnsFuture = CompletableFuture.completedFuture(null);
            }

            // --- Task B: SPF A Records (parallel per SPF group) ---
            AtomicInteger spfARecordSuccess = new AtomicInteger(0);
            AtomicInteger spfARecordFailed = new AtomicInteger(0);
            CompletableFuture<Void> spfDnsFuture;
            if (spfGroups != null && !spfGroups.isEmpty() && !stopRequested) {
                List<CompletableFuture<Void>> spfFutures = new ArrayList<>();
                Set<String> wipedDomains = Collections.synchronizedSet(new HashSet<>());

                for (SpfGroupConfiguration spfGroup : spfGroups) {
                    if (stopRequested) break;
                    if (spfGroup.dnsProvider == null) continue;

                    // Collect IPs for this SPF group
                    List<String> spfGroupIps = new ArrayList<>();
                    for (String instanceId : spfGroup.instanceIds) {
                        List<String> ips = newIpsByInstance.get(instanceId);
                        if (ips != null) spfGroupIps.addAll(ips);
                    }
                    if (spfGroupIps.isEmpty()) continue;

                    // Tag each detail in this group so the runner's target table
                    // can show which SPF group / domain the IP landed in. Without
                    // this the SPF/DMARC columns stay at "—" forever even though
                    // the records were actually published.
                    String spfDomainName = spfGroup.dnsProvider.getDomain();
                    Set<String> groupInstanceIds = new HashSet<>(spfGroup.instanceIds);
                    for (SecondaryIPInfo ip : ipsToRenew) {
                        if (!groupInstanceIds.contains(ip.instanceId)) continue;
                        IPRenewalDetail det = detailMap.get(ip.privateIp);
                        if (det != null) {
                            det.spfGroupName = spfGroup.name;
                            det.spfDomain = spfDomainName;
                        }
                    }

                    final List<String> finalSpfIps = spfGroupIps;
                    spfFutures.add(CompletableFuture.runAsync(() -> {
                        if (stopRequested) return;
                        try {
                            // Wipe old records if requested (once per domain)
                            if (spfGroup.wipeOldRecords) {
                                String domainKey = spfGroup.dnsProvider.getProviderName() + ":" + spfGroup.dnsProvider.getDomain();
                                if (wipedDomains.add(domainKey)) {
                                    notifyProgress(progressCallback, -1,
                                            "🗑️ SPF " + spfGroup.name + " | Wiping old records on " + spfGroup.dnsProvider.getDomain());
                                    try {
                                        spfGroup.dnsProvider.deleteAllRecordsOnDomain();
                                    } catch (Exception e) {
                                        log.warn("[SPF {}] Domain wipe failed: {}", spfGroup.name, e.getMessage());
                                    }
                                }
                            }

                            // Create A records for SPF subdomain
                            notifyProgress(progressCallback, -1,
                                    "📋 SPF " + spfGroup.name + " | Creating " + finalSpfIps.size() + " A records at " +
                                            spfGroup.subdomain + "." + spfGroup.dnsProvider.getDomain());
                            spfGroup.dnsProvider.setARecords(spfGroup.subdomain, finalSpfIps, 3600);
                            spfARecordSuccess.addAndGet(finalSpfIps.size());
                            notifyProgress(progressCallback, -1,
                                    "✅ SPF " + spfGroup.name + " | " + finalSpfIps.size() + " A records created");
                        } catch (Exception e) {
                            spfARecordFailed.incrementAndGet();
                            log.error("[SPF {}] A record creation failed: {}", spfGroup.name, e.getMessage());
                            notifyProgress(progressCallback, -1,
                                    "❌ SPF " + spfGroup.name + " | A records failed: " + e.getMessage());
                        }
                    }, executorService));
                }
                spfDnsFuture = spfFutures.isEmpty()
                        ? CompletableFuture.completedFuture(null)
                        : CompletableFuture.allOf(spfFutures.toArray(new CompletableFuture[0]));
            } else {
                spfDnsFuture = CompletableFuture.completedFuture(null);
            }

            // --- Task C: Association (parallel) ---
            AtomicInteger assocCount = new AtomicInteger(0);
            AtomicInteger assocSuccess = new AtomicInteger(0);
            AtomicInteger assocFailed = new AtomicInteger(0);
            int totalAssoc = ipsToRenew.size();

            List<CompletableFuture<Void>> assocFutures = new ArrayList<>();
            for (SecondaryIPInfo ip : ipsToRenew) {
                if (stopRequested) break;
                IPRenewalDetail detail = detailMap.get(ip.privateIp);
                IpAllocation newAllocation = newAllocations.get(ip.privateIp);

                if (detail.error != null || newAllocation == null) {
                    assocCount.incrementAndGet();
                    if (detail.error != null) assocFailed.incrementAndGet();
                    continue;
                }

                assocFutures.add(CompletableFuture.runAsync(() -> {
                    if (stopRequested) return;
                    try {
                        rateLimiter.acquire();
                        try {
                            if (stopRequested) return;
                            detail.phase = "ASSOCIATING";
                            String newAssociationId = networkService.associateElasticIp(
                                    newAllocation.getAllocationId(), ip.networkInterfaceId, ip.privateIp);
                            detail.newAssociationId = newAssociationId;
                            detail.phase = "ASSOCIATED";
                            int success = assocSuccess.incrementAndGet();
                            assocCount.incrementAndGet();
                            notifyProgress(progressCallback, -1,
                                    "🔗 Associated | ✓ " + success + "/" + totalAssoc + " | " + detail.newPublicIp + " → " + ip.privateIp);
                        } finally {
                            rateLimiter.release();
                            if (!stopRequested) Thread.sleep(toMs(batchDelaySeconds));
                        }
                    } catch (Exception e) {
                        if (com.agency.mtacontrol.service.cloud.AWSNetworkService.isRetryableError(e)) {
                            autoPauseOnNetworkError(progressCallback, detail.privateIp, e);
                            return; // Don't mark as failed — will be retried after resume
                        }
                        detail.error = "Association failed: " + e.getMessage();
                        detail.phase = "ASSOCIATE_FAILED";
                        assocFailed.incrementAndGet();
                        assocCount.incrementAndGet();
                        log.error("Failed to associate IP for {}: {}", ip.privateIp, e.getMessage());
                        notifyProgress(progressCallback, -1, "❌ Associate FAILED | " + ip.privateIp + " - " + e.getMessage());
                    }
                }, executorService));
            }
            CompletableFuture<Void> assocFuture = CompletableFuture.allOf(assocFutures.toArray(new CompletableFuture[0]));

            // --- Wait for ALL tasks: RDNS A records + SPF A records + Association ---
            CompletableFuture.allOf(rdnsDnsFuture, spfDnsFuture, assocFuture).join();

            // Check if network pause occurred during Phase 4 — retry failed items
            if (shouldRetryPhaseAfterNetworkPause(progressCallback)) {
                // Re-run association for IPs that failed due to network
                notifyProgress(progressCallback, 52, "🔄 Retrying Phase 4 associations after network recovery...");
                ensureNetworkAvailable(progressCallback);
                List<CompletableFuture<Void>> retryFutures = new ArrayList<>();
                for (SecondaryIPInfo ip : ipsToRenew) {
                    IPRenewalDetail detail = detailMap.get(ip.privateIp);
                    if (detail != null && "ASSOCIATE_FAILED".equals(detail.phase) && detail.newAllocationId != null) {
                        retryFutures.add(CompletableFuture.runAsync(() -> {
                            try {
                                detail.phase = "ASSOCIATING";
                                String assocId = networkService.associateElasticIp(
                                        detail.newAllocationId, ip.networkInterfaceId, ip.privateIp);
                                detail.newAssociationId = assocId;
                                detail.phase = "ASSOCIATED";
                                assocSuccess.incrementAndGet();
                                assocFailed.decrementAndGet();
                                notifyProgress(progressCallback, -1, "✅ Retry OK | " + ip.privateIp + " → " + detail.newPublicIp);
                            } catch (Exception e) {
                                detail.error = "Retry failed: " + e.getMessage();
                                notifyProgress(progressCallback, -1, "❌ Retry FAILED | " + ip.privateIp + " - " + e.getMessage());
                            }
                        }, executorService));
                    }
                }
                if (!retryFutures.isEmpty()) {
                    CompletableFuture.allOf(retryFutures.toArray(new CompletableFuture[0])).join();
                }
            }

            notifyProgress(progressCallback, 65, "✅ PHASE 4 COMPLETE | Associated: " + assocSuccess.get() + "/" + totalAssoc +
                    " | RDNS A: " + aRecordSuccess.get() + " ok, " + aRecordFailed.get() + " failed" +
                    " | SPF A: " + spfARecordSuccess.get() + " ok" +
                    (assocFailed.get() > 0 ? " | ❌ Assoc Failed: " + assocFailed.get() : ""));
            resetNetworkPauseAfterPhase();

            // ============ PHASE 5: DNS Propagation Wait (RDNS A records only) ============
            // This wait is the gap between creating RDNS A records and writing the
            // matching PTR records in Phase 6. PTR doesn't validate the target
            // against live DNS at write time, but giving the A record a moment to
            // propagate prevents intermittent verification failures in downstream
            // tooling (mail servers, blacklist checkers) that resolve immediately
            // after we report success.
            //
            // The wait is RDNS-specific. SPF TXT records don't need it: they reference
            // IPs or A names but creation doesn't validate them, and any
            // brief unresolvability after publish self-heals within the A record's
            // TTL. Previously this phase ran whenever EITHER RDNS or SPF A records
            // were created, which surprised users who configured only SPF — they'd
            // sit through a 1m+ wait they never asked for. Now it runs only when
            // RDNS A records were actually created.
            //
            // Timing: uses max(service-level propagation setting, per-RDNS-group
            // override). With no RDNS groups configured, both are zero and the
            // phase is skipped entirely regardless of this gate.
            int groupMaxPropagation = rdnsGroups.stream()
                    .mapToInt(g -> g.dnsPropagationSeconds).max().orElse(0);
            int maxPropagationSeconds = Math.max(propagationDelaySeconds, groupMaxPropagation);
            boolean rdnsConfigured = rdnsGroups != null && !rdnsGroups.isEmpty();
            boolean needPropagationWait = rdnsConfigured
                    && maxPropagationSeconds > 0
                    && aRecordSuccess.get() > 0;
            if (needPropagationWait) {
                if (!checkPauseAndStop(progressCallback)) {
                    result.stopped = true;
                    return finalizeResult(result, detailMap, totalInstances, "STOPPED");
                }

                result.currentPhase = "PHASE_5_PROPAGATION";
                int waitSeconds = maxPropagationSeconds;
                notifyProgress(progressCallback, 66,
                        "⏳ PHASE 5/6 | DNS Propagation | Waiting " + formatTime(waitSeconds) + " for A records to propagate...");

                int updateInterval = Math.max(5, waitSeconds / 20);
                for (int elapsed = 0; elapsed < waitSeconds && !stopRequested; elapsed += updateInterval) {
                    int remaining = waitSeconds - elapsed;
                    int progress = 66 + (elapsed * 14 / waitSeconds); // 66-80%
                    notifyProgressStatus(progressCallback, progress,
                            "⏳ DNS Propagation | " + formatTime(remaining) + " remaining...");
                    try {
                        Thread.sleep(Math.min(updateInterval, remaining) * 1000L);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                    if (pauseRequested && !checkPauseAndStop(progressCallback)) {
                        result.stopped = true;
                        return finalizeResult(result, detailMap, totalInstances, "STOPPED");
                    }
                }
                if (!stopRequested) {
                    notifyProgress(progressCallback, 80, "✅ DNS Propagation COMPLETE");
                }
            }

            // ============ PHASE 6: PTR + SPF TXT + DMARC TXT (ALL IN PARALLEL) ============
            ensureNetworkAvailable(progressCallback);
            if (!checkPauseAndStop(progressCallback)) {
                result.stopped = true;
                return finalizeResult(result, detailMap, totalInstances, "STOPPED");
            }

            result.currentPhase = "PHASE_6_PTR_SPF_DMARC";
            notifyProgress(progressCallback, 81, "📋 PHASE 6/6 | PTR + SPF/DMARC TXT records (parallel)...");

            // --- Task A: AWS PTR Records (parallel) ---
            CompletableFuture<Void> ptrFuture;
            AtomicInteger ptrSetSuccess = new AtomicInteger(0);
            AtomicInteger ptrSetFailed = new AtomicInteger(0);
            if (!rdnsGroups.isEmpty() && !stopRequested) {
                int totalRdnsSet = ipsToRenew.size();
                AtomicInteger ptrSetCount = new AtomicInteger(0);

                List<CompletableFuture<Void>> ptrSetFutures = new ArrayList<>();
                for (SecondaryIPInfo ip : ipsToRenew) {
                    if (stopRequested) break;
                    IPRenewalDetail detail = detailMap.get(ip.privateIp);

                    if (detail.error != null || detail.newAllocationId == null) {
                        ptrSetCount.incrementAndGet();
                        if (detail.error != null) ptrSetFailed.incrementAndGet();
                        continue;
                    }

                    String hostname = hostnameMap.get(detail.newPublicIp);
                    if (hostname == null) {
                        ptrSetCount.incrementAndGet();
                        continue;
                    }

                    ptrSetFutures.add(CompletableFuture.runAsync(() -> {
                        if (stopRequested) return;
                        try {
                            rateLimiter.acquire();
                            try {
                                if (stopRequested) return;
                                detail.phase = "SETTING_PTR";

                                for (int attempt = 0; attempt < retryAttempts; attempt++) {
                                    try {
                                        networkService.setReverseDns(detail.newAllocationId, hostname);
                                        break;
                                    } catch (Exception e) {
                                        if (attempt < retryAttempts - 1) {
                                            log.warn("PTR set failed (attempt {}), retrying: {}", attempt + 1, e.getMessage());
                                            sleepWithBackoff(attempt);
                                        } else {
                                            throw e;
                                        }
                                    }
                                }

                                detail.newRdns = hostname;
                                detail.rdnsSet = true;
                                detail.phase = "RDNS_SET";

                                int success = ptrSetSuccess.incrementAndGet();
                                int count = ptrSetCount.incrementAndGet();
                                int progress = 81 + (count * 15 / totalRdnsSet); // 81-96%
                                notifyProgress(progressCallback, progress,
                                        "📝 PTR | ✓ " + success + "/" + totalRdnsSet + " | " + detail.newPublicIp + " → " + hostname);
                            } finally {
                                rateLimiter.release();
                                if (!stopRequested) Thread.sleep(toMs(batchDelaySeconds));
                            }
                        } catch (Exception e) {
                            if (com.agency.mtacontrol.service.cloud.AWSNetworkService.isRetryableError(e)) {
                                autoPauseOnNetworkError(progressCallback, detail.privateIp, e);
                                return; // Don't mark as failed — will be retried after resume
                            }
                            detail.error = "PTR failed: " + e.getMessage();
                            detail.phase = "RDNS_FAILED";
                            ptrSetFailed.incrementAndGet();
                            ptrSetCount.incrementAndGet();
                            log.error("Failed to set PTR for {}: {}", detail.newPublicIp, e.getMessage());
                            notifyProgress(progressCallback, -1, "❌ PTR FAILED | " + detail.newPublicIp + " - " + e.getMessage());
                        }
                    }, executorService));
                }
                ptrFuture = ptrSetFutures.isEmpty()
                        ? CompletableFuture.completedFuture(null)
                        : CompletableFuture.allOf(ptrSetFutures.toArray(new CompletableFuture[0]));
            } else {
                notifyProgress(progressCallback, -1,
                        "⏭️ PTR step SKIPPED | No RDNS groups configured");
                ptrFuture = CompletableFuture.completedFuture(null);
            }

            // --- Task B: SPF TXT + DMARC TXT Records (parallel per SPF group) ---
            AtomicInteger spfTxtSuccess = new AtomicInteger(0);
            AtomicInteger spfTxtFailed = new AtomicInteger(0);
            CompletableFuture<Void> spfTxtFuture;
            if (spfGroups != null && !spfGroups.isEmpty() && spfDmarcService != null && !stopRequested) {
                List<CompletableFuture<Void>> txtFutures = new ArrayList<>();

                for (SpfGroupConfiguration spfGroup : spfGroups) {
                    if (stopRequested) break;
                    if (spfGroup.dnsProvider == null) continue;

                    List<String> spfGroupIps = new ArrayList<>();
                    for (String instanceId : spfGroup.instanceIds) {
                        List<String> ips = newIpsByInstance.get(instanceId);
                        if (ips != null) spfGroupIps.addAll(ips);
                    }
                    if (spfGroupIps.isEmpty()) continue;

                    final List<String> finalSpfIps = spfGroupIps;
                    txtFutures.add(CompletableFuture.runAsync(() -> {
                        if (stopRequested) return;
                        try {
                            // Generate and set SPF TXT record
                            String spfRecord = spfDmarcService.generateSpfRecord(finalSpfIps, false, false, spfGroup.spfPolicy);
                            spfGroup.dnsProvider.setTxtRecord(spfGroup.subdomain, spfRecord, 3600);
                            notifyProgress(progressCallback, -1,
                                    "✅ SPF " + spfGroup.name + " | SPF TXT set at " + spfGroup.subdomain);
                            recordDnsAudit(spfGroup.dnsProvider.getDomain(), spfGroup.subdomain,
                                    spfRecord, spfGroup.dnsProvider.getProviderName());

                            // Generate and set DMARC TXT record
                            String dmarcRecord = spfDmarcService.generateDmarcRecord(
                                    spfGroup.dmarcPolicy, spfGroup.dmarcEmail, null, null, null);
                            spfGroup.dnsProvider.setTxtRecord("_dmarc." + spfGroup.subdomain, dmarcRecord, 3600);
                            notifyProgress(progressCallback, -1,
                                    "✅ SPF " + spfGroup.name + " | DMARC TXT set at _dmarc." + spfGroup.subdomain);
                            recordDnsAudit(spfGroup.dnsProvider.getDomain(),
                                    "_dmarc." + spfGroup.subdomain,
                                    dmarcRecord, spfGroup.dnsProvider.getProviderName());

                            spfTxtSuccess.incrementAndGet();
                        } catch (Exception e) {
                            spfTxtFailed.incrementAndGet();
                            log.error("[SPF {}] TXT record failed: {}", spfGroup.name, e.getMessage());
                            notifyProgress(progressCallback, -1,
                                    "❌ SPF " + spfGroup.name + " | TXT failed: " + e.getMessage());
                        }
                    }, executorService));
                }
                spfTxtFuture = txtFutures.isEmpty()
                        ? CompletableFuture.completedFuture(null)
                        : CompletableFuture.allOf(txtFutures.toArray(new CompletableFuture[0]));
            } else {
                notifyProgress(progressCallback, -1,
                        "⏭️ SPF/DMARC step SKIPPED | No SPF groups configured");
                spfTxtFuture = CompletableFuture.completedFuture(null);
            }

            // --- Wait for ALL: PTR + SPF/DMARC TXT ---
            CompletableFuture.allOf(ptrFuture, spfTxtFuture).join();

            notifyProgress(progressCallback, 98, "✅ PHASE 6 COMPLETE | PTR: " + ptrSetSuccess.get() + " ok" +
                    (ptrSetFailed.get() > 0 ? ", " + ptrSetFailed.get() + " failed" : "") +
                    " | SPF/DMARC TXT: " + spfTxtSuccess.get() + " groups ok" +
                    (spfTxtFailed.get() > 0 ? ", " + spfTxtFailed.get() + " failed" : ""));
            resetNetworkPauseAfterPhase();

            result.currentPhase = "COMPLETED";

        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.error("Renewal interrupted");
            result.currentPhase = "INTERRUPTED";
        } catch (java.io.IOException e) {
            log.error("Renewal aborted due to network failure: {}", e.getMessage());
            result.currentPhase = "NETWORK_ERROR";
            result.message = "Network unavailable: " + e.getMessage();
        } finally {
            // Shutdown executor
            if (executorService != null) {
                executorService.shutdown();
                try {
                    if (!executorService.awaitTermination(30, TimeUnit.SECONDS)) {
                        executorService.shutdownNow();
                    }
                } catch (InterruptedException e) {
                    executorService.shutdownNow();
                    Thread.currentThread().interrupt();
                }
            }
        }

        return finalizeResult(result, detailMap, totalInstances, result.currentPhase);
    }

    /**
     * Process DNS A records for a single RDNS group.
     * - Wildcard mode: sequential validate-then-batch (no sleep, executeWithRetry handles pacing).
     *   Batch-first is skipped because rejected IPs are common and would always fail the whole batch.
     * - Individual mode: batch-first (single API call), sequential validation fallback if needed.
     * Called in parallel for each group from Phase 3b.
     */
    private void processGroupDns(RdnsGroupConfiguration group, List<String> groupIps,
                                  DnsProvider groupDnsProvider, Map<String, String> hostnameMap,
                                  AtomicInteger aRecordSuccess, AtomicInteger aRecordFailed,
                                  ProgressCallback progressCallback, int totalGroups) throws Exception {

        if (group.useWildcard) {
            // ---- WILDCARD MODE: sequential validate-then-batch (no artificial sleep) ----
            // We skip batch-first because DeSec rejects the entire request if ANY IP is blacklisted,
            // and blacklisted IPs are common. Sequential validation identifies which IPs are clean.
            notifyProgress(progressCallback, -1, "📋 " + group.name + " | Validating " +
                    groupIps.size() + " IPs for wildcard *." + group.domain + "...");

            try { groupDnsProvider.deleteARecord("_check"); } catch (Exception e) { /* ignore */ }

            List<String> acceptedIps = new ArrayList<>();
            int checked = 0;
            for (String ip : groupIps) {
                if (stopRequested) break;
                checked++;
                try {
                    groupDnsProvider.setARecord("_check", ip, 3600);
                    acceptedIps.add(ip);
                    aRecordSuccess.incrementAndGet();
                    notifyProgress(progressCallback, -1,
                            "🔍 " + group.name + " | ✓ " + ip + " accepted (" + checked + "/" + groupIps.size() + ")");
                } catch (Exception e) {
                    aRecordFailed.incrementAndGet();
                    log.warn("[{}] IP {} rejected by DNS: {}", group.name, ip, e.getMessage());
                    notifyProgress(progressCallback, -1,
                            "⚠️ " + group.name + " | ✗ " + ip + " — rejected");
                }
                // No Thread.sleep — executeWithRetry handles DeSec rate limiting (429)
            }

            try { groupDnsProvider.deleteARecord("_check"); } catch (Exception e) { /* ignore */ }

            if (!acceptedIps.isEmpty() && !stopRequested) {
                notifyProgress(progressCallback, -1, "📝 " + group.name + " | Creating wildcard *." +
                        group.domain + " with " + acceptedIps.size() + " IPs...");
                try {
                    groupDnsProvider.setARecords("*", acceptedIps, 3600);
                    log.info("[{}] Wildcard *.{} created with {} IPs", group.name, group.domain, acceptedIps.size());
                    notifyProgress(progressCallback, -1, "✅ " + group.name + " | Wildcard *." +
                            group.domain + " created with " + acceptedIps.size() + "/" + groupIps.size() + " IPs");
                } catch (Exception e) {
                    log.error("[{}] Failed to create wildcard batch: {}", group.name, e.getMessage());
                    notifyProgress(progressCallback, -1,
                            "❌ " + group.name + " | Wildcard batch failed: " + e.getMessage());
                }
            }

            log.info("[{}] Wildcard *.{}: {} accepted / {} total IPs",
                    group.name, group.domain, acceptedIps.size(), groupIps.size());

        } else {
            // ---- INDIVIDUAL MODE: batch-first, then sequential validation fallback ----
            // Build subdomain → IPs mapping
            Map<String, List<String>> batchRecords = new LinkedHashMap<>();
            Map<String, String> ipToSubdomain = new LinkedHashMap<>();
            for (String ip : groupIps) {
                String hostname = hostnameMap.get(ip);
                if (hostname == null) continue;
                String subdomain = hostname;
                if (hostname.endsWith("." + group.domain)) {
                    subdomain = hostname.substring(0, hostname.length() - group.domain.length() - 1);
                } else if (hostname.contains(".")) {
                    subdomain = hostname.split("\\.")[0];
                }
                batchRecords.computeIfAbsent(subdomain, k -> new ArrayList<>()).add(ip);
                ipToSubdomain.put(ip, subdomain);
            }

            notifyProgress(progressCallback, -1, "📋 " + group.name + " | Batch-creating " +
                    groupIps.size() + " A records on " + group.domain + "...");

            // Try batch first — single API call
            boolean batchOk = false;
            try {
                groupDnsProvider.setARecordsBulk(batchRecords, 3600);
                aRecordSuccess.addAndGet(groupIps.size());
                batchOk = true;
                log.info("[{}] Individual A records batch created: {} IPs in one call on {}",
                        group.name, groupIps.size(), group.domain);
                notifyProgress(progressCallback, -1, "✅ " + group.name + " | " +
                        groupIps.size() + " A records created (batch) on " + group.domain);
            } catch (Exception e) {
                log.warn("[{}] Batch A records failed, falling back to sequential validation: {}",
                        group.name, e.getMessage());
                notifyProgress(progressCallback, -1, "⚠️ " + group.name + " | Batch rejected, validating individually...");
            }

            // Fallback: sequential validation → filtered batch
            if (!batchOk && !stopRequested) {
                try { groupDnsProvider.deleteARecord("_check"); } catch (Exception e) { /* ignore */ }

                List<String> acceptedIps = new ArrayList<>();
                int checked = 0;
                for (String ip : groupIps) {
                    if (stopRequested) break;
                    checked++;
                    try {
                        groupDnsProvider.setARecord("_check", ip, 3600);
                        acceptedIps.add(ip);
                        notifyProgress(progressCallback, -1,
                                "🔍 " + group.name + " | ✓ " + ip + " (" + checked + "/" + groupIps.size() + ")");
                    } catch (Exception ex) {
                        aRecordFailed.incrementAndGet();
                        notifyProgress(progressCallback, -1,
                                "⚠️ " + group.name + " | ✗ " + ip + " — rejected");
                    }
                    // No Thread.sleep — executeWithRetry handles DeSec rate limiting (429)
                }

                try { groupDnsProvider.deleteARecord("_check"); } catch (Exception e) { /* ignore */ }

                if (!acceptedIps.isEmpty() && !stopRequested) {
                    Map<String, List<String>> filteredBatch = new LinkedHashMap<>();
                    for (String ip : acceptedIps) {
                        String sub = ipToSubdomain.get(ip);
                        if (sub != null) filteredBatch.computeIfAbsent(sub, k -> new ArrayList<>()).add(ip);
                    }
                    try {
                        groupDnsProvider.setARecordsBulk(filteredBatch, 3600);
                        aRecordSuccess.addAndGet(acceptedIps.size());
                        notifyProgress(progressCallback, -1, "✅ " + group.name + " | " +
                                acceptedIps.size() + " A records created (filtered batch) on " + group.domain);
                    } catch (Exception e) {
                        log.error("[{}] Filtered batch also failed: {}", group.name, e.getMessage());
                        notifyProgress(progressCallback, -1,
                                "❌ " + group.name + " | Filtered batch failed: " + e.getMessage());
                    }
                }

                log.info("[{}] Individual A records on {}: {} accepted / {} total",
                        group.name, group.domain, acceptedIps.size(), groupIps.size());
            }
        }
    }

    /**
     * Release secondary IPs from instances without allocating new ones.
     * Executes Phase 1 (remove RDNS) + Phase 2 (disassociate + release) only.
     * Skips allocation, association, and PTR setting phases.
     */
    public RenewalResult releaseSecondaryIPs(List<SecondaryIPInfo> ipsToRelease,
                                              RdnsConfiguration rdnsConfig,
                                              ProgressCallback progressCallback) {
        resetControlFlags();

        RenewalResult result = new RenewalResult();
        result.totalIps = ipsToRelease.size();
        result.details = new ArrayList<>();
        result.currentPhase = "INITIALIZING";

        if (ipsToRelease.isEmpty()) {
            result.success = true;
            result.message = "No IPs to release";
            result.currentPhase = "COMPLETED";
            return result;
        }

        executorService = Executors.newFixedThreadPool(maxConcurrentOperations);
        Semaphore rateLimiter = (externalRateLimiter != null)
                ? externalRateLimiter : new Semaphore(maxConcurrentOperations);

        Map<String, List<SecondaryIPInfo>> ipsByInstance = new LinkedHashMap<>();
        for (SecondaryIPInfo ip : ipsToRelease) {
            ipsByInstance.computeIfAbsent(ip.instanceId, k -> new ArrayList<>()).add(ip);
        }

        int totalInstances = ipsByInstance.size();
        log.info("Starting IP release for {} IPs across {} instances", ipsToRelease.size(), totalInstances);
        notifyProgress(progressCallback, 0,
                "🚀 START | Releasing " + ipsToRelease.size() + " IPs across " + totalInstances + " instances");

        Map<String, IPRenewalDetail> detailMap = new ConcurrentHashMap<>();
        AtomicInteger successfulReleases = new AtomicInteger(0);
        AtomicInteger failedReleases = new AtomicInteger(0);

        for (SecondaryIPInfo ip : ipsToRelease) {
            IPRenewalDetail detail = new IPRenewalDetail();
            detail.instanceId = ip.instanceId;
            detail.instanceName = ip.instanceName;
            detail.privateIp = ip.privateIp;
            detail.oldPublicIp = ip.publicIp;
            detail.oldAllocationId = ip.allocationId;
            detail.phase = "PENDING";
            detailMap.put(ip.privateIp, detail);
        }

        try {
            // ============ PHASE 1: Remove RDNS (PARALLEL) ============
            ensureNetworkAvailable(progressCallback);
            if (!checkPauseAndStop(progressCallback)) {
                result.stopped = true;
                return finalizeReleaseResult(result, detailMap, totalInstances, "STOPPED");
            }

            result.currentPhase = "PHASE_1_RDNS_REMOVAL";
            List<SecondaryIPInfo> ipsWithRdns = ipsToRelease.stream()
                    .filter(ip -> ip.hasPublicIp && ip.hasRdns && ip.currentRdns != null)
                    .toList();

            if (!ipsWithRdns.isEmpty()) {
                notifyProgress(progressCallback, 5, "📋 PHASE 1/2 | Removing RDNS records...");
                AtomicInteger rdnsCount = new AtomicInteger(0);
                AtomicInteger rdnsSuccess = new AtomicInteger(0);
                int totalRdns = ipsWithRdns.size();

                List<CompletableFuture<Void>> rdnsFutures = new ArrayList<>();
                for (SecondaryIPInfo ip : ipsWithRdns) {
                    if (stopRequested) break;
                    CompletableFuture<Void> future = CompletableFuture.runAsync(() -> {
                        if (stopRequested) return;
                        try {
                            rateLimiter.acquire();
                            try {
                                if (stopRequested) return;
                                detailMap.get(ip.privateIp).phase = "REMOVING_RDNS";
                                removeRdns(ip, rdnsConfig);
                                detailMap.get(ip.privateIp).rdnsRemoved = true;
                                int success = rdnsSuccess.incrementAndGet();
                                int count = rdnsCount.incrementAndGet();
                                int progress = 5 + (count * 20 / totalRdns);
                                notifyProgress(progressCallback, progress,
                                        "🗑️ RDNS Remove | ✓ " + success + "/" + totalRdns + " | " + ip.publicIp);
                            } finally {
                                rateLimiter.release();
                                if (!stopRequested) Thread.sleep(toMs(batchDelaySeconds));
                            }
                        } catch (Exception e) {
                            rdnsCount.incrementAndGet();
                            log.warn("Failed to remove RDNS for {}: {}", ip.publicIp, e.getMessage());
                        }
                    }, executorService);
                    rdnsFutures.add(future);
                }

                CompletableFuture.allOf(rdnsFutures.toArray(new CompletableFuture[0])).join();
                notifyProgress(progressCallback, 25,
                        "✅ PHASE 1 COMPLETE | RDNS removed: " + rdnsSuccess.get() + "/" + totalRdns);
                resetNetworkPauseAfterPhase();
                // Note: No DNS propagation wait needed after RDNS removal
            } else {
                notifyProgress(progressCallback, 25, "⏭️ PHASE 1/2 SKIPPED | No RDNS records to remove");
            }

            // ============ PHASE 2: DISASSOCIATE + RELEASE (PARALLEL) ============
            List<SecondaryIPInfo> ipsWithPublicIps = ipsToRelease.stream()
                    .filter(ip -> ip.hasPublicIp && ip.allocationId != null)
                    .toList();

            if (ipsWithPublicIps.isEmpty()) {
                notifyProgress(progressCallback, 90, "⏭️ PHASE 2/2 SKIPPED | No public IPs to release");
            } else {
                ensureNetworkAvailable(progressCallback);
                if (!checkPauseAndStop(progressCallback)) {
                    result.stopped = true;
                    return finalizeReleaseResult(result, detailMap, totalInstances, "STOPPED");
                }

                result.currentPhase = "PHASE_2_RELEASE";
                notifyProgress(progressCallback, 30, "📋 PHASE 2/2 | Releasing " + ipsWithPublicIps.size() + " public IPs...");

                AtomicInteger releaseCount = new AtomicInteger(0);
                int totalRelease = ipsWithPublicIps.size();

                List<CompletableFuture<Void>> releaseFutures = new ArrayList<>();
                for (SecondaryIPInfo ip : ipsWithPublicIps) {
                    if (stopRequested) break;
                    CompletableFuture<Void> future = CompletableFuture.runAsync(() -> {
                        if (stopRequested) return;
                        IPRenewalDetail detail = detailMap.get(ip.privateIp);
                        try {
                            rateLimiter.acquire();
                            try {
                                if (stopRequested) return;
                                detail.phase = "DISASSOCIATING";
                                if (ip.associationId != null) {
                                    disassociateWithRetry(ip.associationId);
                                }
                                detail.phase = "RELEASING";
                                if (releaseWithRetry(ip.allocationId)) {
                                    detail.oldIpReleased = true;
                                    detail.phase = "RELEASED";
                                    int success = successfulReleases.incrementAndGet();
                                    int count = releaseCount.incrementAndGet();
                                    int progress = 30 + (count * 50 / totalRelease);
                                    notifyProgress(progressCallback, progress,
                                            "🗑️ Released | ✓ " + success + "/" + totalRelease + " | " + ip.publicIp);
                                }
                                // else (false) = interrupted, silent. Errors throw
                                // and are handled in the catch below with the actual
                                // AWS message instead of a generic placeholder.
                            } finally {
                                rateLimiter.release();
                                if (!stopRequested) Thread.sleep(toMs(batchDelaySeconds));
                            }
                        } catch (Exception e) {
                            String msg = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                            detail.error = msg;  // ← raw AWS error, not generic
                            detail.phase = "RELEASE_FAILED";
                            failedReleases.incrementAndGet();
                            releaseCount.incrementAndGet();
                        }
                    }, executorService);
                    releaseFutures.add(future);
                }

                CompletableFuture.allOf(releaseFutures.toArray(new CompletableFuture[0])).join();

                // Verify releases
                result.currentPhase = "VERIFY_RELEASES";
                List<String> stillAllocated = verifyIPsReleased(ipsWithPublicIps, detailMap);
                if (!stillAllocated.isEmpty()) {
                    for (String allocId : stillAllocated) {
                        if (stopRequested) break;
                        try {
                            if (releaseWithRetry(allocId)) {
                                successfulReleases.incrementAndGet();
                                failedReleases.decrementAndGet();
                            }
                        } catch (Exception e) {
                            log.error("Retry release failed for {}: {}", allocId, e.getMessage());
                        }
                    }
                }

                notifyProgress(progressCallback, 90,
                        "✅ PHASE 2 COMPLETE | Released: " + successfulReleases.get() + "/" + totalRelease +
                                (failedReleases.get() > 0 ? " | ❌ Failed: " + failedReleases.get() : ""));
                resetNetworkPauseAfterPhase();
            }

            result.currentPhase = "COMPLETED";
            notifyProgress(progressCallback, 100, "✅ IP RELEASE COMPLETE");

        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            result.stopped = true;
            result.currentPhase = "STOPPED";
        } catch (Exception e) {
            log.error("IP release failed: {}", e.getMessage(), e);
            result.currentPhase = "ERROR";
        } finally {
            if (executorService != null) {
                executorService.shutdown();
                try {
                    if (!executorService.awaitTermination(30, TimeUnit.SECONDS)) {
                        executorService.shutdownNow();
                    }
                } catch (InterruptedException e) {
                    executorService.shutdownNow();
                    Thread.currentThread().interrupt();
                }
            }
        }

        return finalizeReleaseResult(result, detailMap, totalInstances, result.currentPhase);
    }

    /**
     * Finalize release result — success is based on oldIpReleased (not newPublicIp).
     */
    private RenewalResult finalizeReleaseResult(RenewalResult result, Map<String, IPRenewalDetail> detailMap,
                                                 int totalInstances, String finalPhase) {
        result.successCount = 0;
        result.failedCount = 0;
        result.details.clear();
        for (IPRenewalDetail detail : detailMap.values()) {
            detail.success = (detail.error == null && detail.oldIpReleased);
            if (!detail.success && detail.error == null) {
                if (result.stopped || stopRequested) {
                    detail.error = "Operation stopped before this IP was processed (phase: " + detail.phase + ")";
                } else if (!detail.oldIpReleased) {
                    detail.error = "IP release incomplete - stuck at phase: " + detail.phase;
                } else {
                    detail.error = "Unknown failure at phase: " + detail.phase;
                }
            }
            if (detail.success) {
                result.successCount++;
            } else {
                result.failedCount++;
            }
            result.details.add(detail);
        }

        result.success = result.failedCount == 0 && !result.stopped;
        result.currentPhase = finalPhase;

        if (result.stopped) {
            result.message = String.format("⏹️ STOPPED | Released %d/%d IPs (stopped at %s)",
                    result.successCount, result.totalIps, finalPhase);
        } else if (result.success) {
            result.message = String.format("✅ SUCCESS | Released %d/%d IPs across %d instances",
                    result.successCount, result.totalIps, totalInstances);
        } else {
            result.message = String.format("⚠️ PARTIAL | Released %d/%d IPs | Failed: %d",
                    result.successCount, result.totalIps, result.failedCount);
        }

        log.info("IP release completed: {}", result.message);
        return result;
    }

    /**
     * Finalize the result by compiling statistics and generating summary.
     */
    private RenewalResult finalizeResult(RenewalResult result, Map<String, IPRenewalDetail> detailMap,
                                          int totalInstances, String finalPhase) {
        // Compile results (only once)
        result.successCount = 0;
        result.failedCount = 0;
        result.details.clear();
        for (IPRenewalDetail detail : detailMap.values()) {
            detail.success = (detail.error == null && detail.newPublicIp != null);
            if (!detail.success && detail.error == null) {
                // Set descriptive error for failed details that have no error message
                if (result.stopped || stopRequested) {
                    detail.error = "Operation stopped before this IP was processed (phase: " + detail.phase + ")";
                } else if (detail.oldIpReleased && detail.newPublicIp == null) {
                    detail.error = "Old IP was released but new IP allocation failed or was skipped";
                } else if (!detail.oldIpReleased && detail.newPublicIp == null) {
                    detail.error = "IP renewal incomplete - stuck at phase: " + detail.phase;
                } else {
                    detail.error = "Unknown failure at phase: " + detail.phase;
                }
            }
            if (detail.success) {
                result.successCount++;
            } else {
                result.failedCount++;
            }
            result.details.add(detail);
        }

        result.success = result.failedCount == 0 && !result.stopped;
        result.currentPhase = finalPhase;

        if (result.stopped) {
            result.message = String.format("⏹️ STOPPED | Renewed %d/%d IPs (stopped at %s)",
                    result.successCount, result.totalIps, finalPhase);
        } else if (result.success) {
            result.message = String.format("✅ SUCCESS | Renewed %d/%d IPs across %d instances",
                    result.successCount, result.totalIps, totalInstances);
        } else {
            result.message = String.format("⚠️ PARTIAL | Renewed %d/%d IPs | Failed: %d",
                    result.successCount, result.totalIps, result.failedCount);
        }

        log.info("IP renewal completed: {}", result.message);
        return result;
    }

    /**
     * Verify that all IPs in the list have been released by checking AWS.
     * Returns list of allocation IDs that are still allocated.
     */
    private List<String> verifyIPsReleased(List<SecondaryIPInfo> ipsToCheck, Map<String, IPRenewalDetail> detailMap) {
        List<String> stillAllocated = new ArrayList<>();

        try {
            Ec2Client ec2 = clientFactory.createEc2Client();
            // Get all currently allocated Elastic IPs
            DescribeAddressesResponse response = ec2.describeAddresses(DescribeAddressesRequest.builder().build());
            Set<String> currentAllocations = response.addresses().stream()
                    .map(Address::allocationId)
                    .collect(Collectors.toSet());

            // Check which of our old IPs are still allocated
            for (SecondaryIPInfo ip : ipsToCheck) {
                if (currentAllocations.contains(ip.allocationId)) {
                    stillAllocated.add(ip.allocationId);
                    IPRenewalDetail detail = detailMap.get(ip.privateIp);
                    if (detail != null) {
                        detail.oldIpReleased = false;
                        if (detail.error == null) {
                            detail.error = "IP still allocated after release attempt";
                        }
                    }
                }
            }
        } catch (Exception e) {
            log.error("Failed to verify IP releases: {}", e.getMessage());
        }

        return stillAllocated;
    }

    // ==================== Helper Methods ====================

    /**
     * Sleep for rate limit safety between AWS API operations.
     * Uses the configured operation delay.
     */
    private void sleepForRateLimit() {
        try {
            if (operationDelaySeconds > 0) {
                Thread.sleep(toMs(operationDelaySeconds));
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Sleep with exponential backoff for retries.
     */
    private void sleepWithBackoff(int attempt) throws InterruptedException {
        long delay = calculateBackoffDelay(attempt);
        log.debug("Backoff sleep: {}ms (attempt {})", delay, attempt + 1);
        Thread.sleep(delay);

        // After backoff, check if network is available before retrying
        if (!com.agency.mtacontrol.service.NetworkHealthCheck.isInternetAvailable()) {
            log.warn("Network down detected during backoff — waiting for recovery");
            com.agency.mtacontrol.service.NetworkHealthCheck.waitForNetwork(120_000,
                    msg -> log.info("Network wait: {}", msg));
        }
    }

    private void removeRdns(SecondaryIPInfo ip, RdnsConfiguration rdnsConfig) throws Exception {
        // Remove AWS PTR record with retry
        for (int attempt = 0; attempt < retryAttempts; attempt++) {
            try {
                networkService.resetReverseDns(ip.allocationId);
                break;
            } catch (Exception e) {
                if (attempt < retryAttempts - 1) {
                    log.warn("PTR reset failed (attempt {}), retrying: {}", attempt + 1, e.getMessage());
                    sleepWithBackoff(attempt);
                } else {
                    throw e;
                }
            }
        }

        // Remove forward DNS A record if DNS service configured
        if (rdnsConfig != null && rdnsConfig.dnsService != null && ip.currentRdns != null) {
            try {
                String hostname = extractHostname(ip.currentRdns, rdnsConfig.domain);
                if (hostname != null) {
                    rdnsConfig.dnsService.deleteARecord(hostname);
                }
            } catch (Exception e) {
                log.warn("Failed to remove forward DNS for {}: {}", ip.currentRdns, e.getMessage());
            }
        }
    }

    private void disassociateWithRetry(String associationId) {
        String lastError = null;
        for (int attempt = 0; attempt < retryAttempts; attempt++) {
            try {
                networkService.disassociateElasticIp(associationId);
                return;
            } catch (Exception e) {
                lastError = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                if (attempt < retryAttempts - 1) {
                    log.warn("Disassociate failed (attempt {}), retrying: {}", attempt + 1, lastError);
                    try {
                        sleepWithBackoff(attempt);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        throw new RuntimeException("Disassociation interrupted for " + associationId + ": " + lastError);
                    }
                } else {
                    log.error("Disassociate failed after {} attempts for {}: {}", retryAttempts, associationId, lastError);
                }
            }
        }
        throw new RuntimeException("IP disassociation failed after " + retryAttempts + " attempts: " + lastError);
    }

    /**
     * Returns true on success. On final failure throws a RuntimeException whose
     * message includes the actual AWS error text from the last attempt — so
     * the caller's catch block can write a meaningful per-IP error string
     * (e.g. "Rate exceeded", "InvalidAllocationID.NotFound") instead of the
     * generic "Release failed after retries" that hid the cause from users.
     * Returns false silently only when the worker thread was interrupted.
     */
    private boolean releaseWithRetry(String allocationId) {
        String lastError = null;
        for (int attempt = 0; attempt < retryAttempts; attempt++) {
            try {
                networkService.releaseElasticIp(allocationId);
                return true;
            } catch (Exception e) {
                lastError = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                if (attempt < retryAttempts - 1) {
                    log.warn("Release failed (attempt {}), retrying: {}", attempt + 1, lastError);
                    try {
                        sleepWithBackoff(attempt);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        log.warn("Release interrupted for {}: {}", allocationId, lastError);
                        return false;
                    }
                } else {
                    log.error("Release failed after {} attempts for {}: {}", retryAttempts, allocationId, lastError);
                }
            }
        }
        // Surface the actual AWS error to the caller — previously the boolean
        // return swallowed it and every failed row showed the same generic text.
        throw new RuntimeException("Release failed after " + retryAttempts
                + " attempts: " + (lastError != null ? lastError : "unknown error"));
    }

    private IpAllocation allocateWithRetry(List<String> bannedIds) {
        String lastError = null;
        for (int attempt = 0; attempt < retryAttempts; attempt++) {
            try {
                IpAllocation allocation = networkService.allocateElasticIp();

                // Check if we got a banned IP (one we just released)
                if (bannedIds.contains(allocation.getAllocationId())) {
                    log.info("Got banned allocation ID {}, releasing and trying again", allocation.getAllocationId());
                    networkService.releaseElasticIp(allocation.getAllocationId());
                    sleepWithBackoff(attempt);
                    continue;
                }

                return allocation;
            } catch (Exception e) {
                lastError = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                if (attempt < retryAttempts - 1) {
                    log.warn("Allocation failed (attempt {}), retrying: {}", attempt + 1, lastError);
                    try {
                        sleepWithBackoff(attempt);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        throw new RuntimeException("Allocation interrupted after " + (attempt + 1) + " attempts: " + lastError);
                    }
                }
            }
        }
        throw new RuntimeException("Failed to allocate new IP after " + retryAttempts + " attempts: " + lastError);
    }

    private String extractHostname(String fqdn, String domain) {
        if (fqdn == null || domain == null) return null;
        if (fqdn.endsWith("." + domain)) {
            return fqdn.substring(0, fqdn.length() - domain.length() - 1);
        }
        return fqdn;
    }

    private int getProgress(int completed, int total) {
        return (int) ((completed * 100.0) / total);
    }

    /**
     * Check network connectivity before a phase that calls AWS APIs.
     * If network is down, waits up to 2 minutes for it to come back.
     *
     * @throws java.io.IOException if network doesn't recover within timeout
     */
    private void ensureNetworkAvailable(ProgressCallback progressCallback) throws java.io.IOException {
        if (!com.agency.mtacontrol.service.NetworkHealthCheck.isInternetAvailable()) {
            notifyProgress(progressCallback, -1, "⚠️ Network unavailable — waiting for connection...");
            if (!com.agency.mtacontrol.service.NetworkHealthCheck.waitForNetwork(120_000,
                    msg -> notifyProgress(progressCallback, -1, "ℹ️ " + msg))) {
                notifyProgress(progressCallback, -1, "❌ Network unavailable for 2 minutes — aborting phase");
                throw new java.io.IOException("Network unavailable");
            }
            notifyProgress(progressCallback, -1, "✅ Network restored — continuing");
        }
    }

    private void notifyProgress(ProgressCallback callback, int progress, String message) {
        if (callback != null) {
            callback.onProgress(progress, message);
        }
    }

    /**
     * Fire the structured per-IP detail hook (lets UIs update the matching
     * row by {@code privateIp} without parsing message text). Safe to call
     * with a partial detail — null fields are simply not surfaced.
     */
    private void notifyIpDetail(ProgressCallback callback, IPRenewalDetail detail) {
        if (callback != null && detail != null) {
            try {
                callback.onIpDetail(detail);
            } catch (Exception e) {
                log.debug("onIpDetail listener threw (non-fatal): {}", e.getMessage());
            }
        }
    }

    /**
     * Record a successful SPF/DMARC TXT record write to the DNS audit log.
     * The Instance Details dialog reads this table to display SPF/DMARC
     * configuration; without this write, those sections stay "Not found"
     * even after a successful renewal.
     */
    private void recordDnsAudit(String domain, String recordName, String newValue, String provider) {
        try {
            com.agency.mtacontrol.service.dns.DnsAuditService auditService =
                    new com.agency.mtacontrol.service.dns.DnsAuditService();
            String user = null;
            try { user = com.agency.mtacontrol.security.UserSession.getInstance().getUsername(); }
            catch (Throwable ignored) {}
            auditService.recordSuccess(
                    domain, "TXT", recordName,
                    com.agency.mtacontrol.service.dns.DnsAuditService.DnsOperation.CREATE,
                    null, newValue, provider, user);
        } catch (Exception e) {
            log.debug("DNS audit write failed (non-fatal): {}", e.getMessage());
        }
    }

    /**
     * Notify progress with a status-bar-only update (prefixed with \r).
     * The UI callback should detect this prefix and update the progress label
     * without appending to the log area.
     */
    private void notifyProgressStatus(ProgressCallback callback, int progress, String message) {
        if (callback != null) {
            callback.onProgress(progress, "\r" + message);
        }
    }

    /**
     * Format seconds into a human-readable time string (e.g., "2m 15s", "45s").
     */
    private String formatTime(int seconds) {
        if (seconds >= 60) {
            int m = seconds / 60;
            int s = seconds % 60;
            return s > 0 ? m + "m " + s + "s" : m + "m";
        }
        return seconds + "s";
    }

    // ==================== Data Classes ====================

    /**
     * Information about a secondary IP attached to an instance.
     */
    public static class SecondaryIPInfo {
        public String instanceId;
        public String instanceName;
        public String networkInterfaceId;
        public String privateIp;
        public String publicIp;
        public String allocationId;
        public String associationId;
        public String currentRdns;
        public boolean hasRdns;
        public boolean hasPublicIp;     // True if secondary private IP has a public IP attached
    }

    /**
     * RDNS configuration for renewal operations.
     */
    public static class RdnsConfiguration {
        public boolean enabled = true;
        public String pattern;        // e.g., "mail-{ip_last}" or "server{index}"
        public String domain;         // e.g., "example.dedyn.io"
        public int startIndex = 1;
        public DesecDnsService dnsService;  // Legacy - for DeSec DNS service
        public DnsProvider forwardDnsProvider;  // Generic DNS provider for forward DNS (A records)

        // New fields for matching Set PTR dialog pattern
        public int ipsToAddToDns = 3;           // Number of IPs to add to DNS before setting PTR
        public int dnsPropagationSeconds = 30;  // Wait time for DNS propagation (default 30s)

        // DeSec-specific fields for domain management
        public boolean desecCreateNew = false;  // If true, create new domain before adding A records
        public String desecNewDomain;           // The new domain name to create (subdomain of .dedyn.io)
        public String desecApiToken;            // DeSec API token for domain operations

        /**
         * Generate hostname from pattern using IP and index.
         * Supports: {ip} = full IP (1-2-3-4), {ip_last} = last octet, {index} = sequence number, {n} = legacy
         */
        public String generateHostname(String publicIp, int index) {
            if (pattern == null) return null;

            String hostname = pattern;

            // Replace {ip} with full IP (dots replaced with dashes)
            hostname = hostname.replace("{ip}", publicIp.replace(".", "-"));

            // Replace {ip_last} with last octet
            String[] octets = publicIp.split("\\.");
            if (octets.length == 4) {
                hostname = hostname.replace("{ip_last}", octets[3]);
            }

            // Replace {index} or {n} with sequence number
            hostname = hostname.replace("{index}", String.valueOf(index));
            hostname = hostname.replace("{n}", String.valueOf(index));

            // If hostname doesn't contain a dot, append the domain
            if (!hostname.contains(".") && domain != null) {
                hostname = hostname + "." + domain;
            }

            return hostname;
        }

        /**
         * Legacy method for backwards compatibility.
         */
        public String generateHostname(int index) {
            // Use placeholder IP for legacy pattern (just index-based)
            return generateHostname("0.0.0.0", index);
        }
    }

    /**
     * RDNS group configuration for multi-group renewal operations.
     * Each group represents a set of instances that share the same DNS domain, hostname pattern,
     * and DNS provider for their RDNS/PTR records.
     */
    public static class RdnsGroupConfiguration {
        public String name;
        public String pattern;        // e.g., "mail-{ip_last}" or "server{index}"
        public String domain;         // e.g., "example.dedyn.io"
        public int startIndex = 1;
        public DnsProvider forwardDnsProvider;
        public int dnsPropagationSeconds = 30;
        public boolean desecCreateNew = false;
        public String desecNewDomain;
        public String desecApiToken;
        public boolean useWildcard = false;   // false = individual A records per hostname (default), true = batch wildcard
        public boolean manualDomain = false;  // true = skip DNS A record creation (user manages DNS externally)
        public List<String> instanceIds = new ArrayList<>();

        /**
         * Generate hostname from pattern using IP and index.
         * Supports: {ip} = full IP (1-2-3-4), {ip_last} = last octet, {index} = sequence number
         */
        public String generateHostname(String publicIp, int index) {
            if (pattern == null) return null;

            String hostname = pattern;
            hostname = hostname.replace("{ip}", publicIp.replace(".", "-"));

            String[] octets = publicIp.split("\\.");
            if (octets.length == 4) {
                hostname = hostname.replace("{ip_last}", octets[3]);
            }

            hostname = hostname.replace("{index}", String.valueOf(index));
            hostname = hostname.replace("{n}", String.valueOf(index));

            if (!hostname.contains(".") && domain != null) {
                hostname = hostname + "." + domain;
            }

            return hostname;
        }
    }

    /**
     * SPF/DMARC group configuration for multi-group renewal operations.
     * Each group represents a set of instances that share the same SPF subdomain and DNS provider.
     * A records are created during Phase 3 (parallel with association), TXT records in Phase 5 (after propagation).
     */
    public static class SpfGroupConfiguration {
        public String name;
        public String subdomain;          // e.g., "mail1" for mail1.domain.com
        public String spfPolicy = "-all"; // SPF policy suffix
        public String dmarcPolicy = "quarantine";
        public String dmarcEmail;
        public DnsProvider dnsProvider;
        public List<String> instanceIds = new ArrayList<>();
        public boolean wipeOldRecords = false;
    }

    /**
     * Result of a renewal operation.
     */
    public static class RenewalResult {
        public int totalIps;
        public int successCount;
        public int failedCount;
        public boolean success;
        public boolean stopped;        // True if operation was stopped by user
        public String message;
        public String currentPhase;    // Current phase of the operation
        public List<IPRenewalDetail> details;
    }

    /**
     * Details of individual IP renewal.
     */
    public static class IPRenewalDetail {
        public String instanceId;
        public String instanceName;
        public String privateIp;
        public String oldPublicIp;
        public String oldAllocationId;
        public String newPublicIp;
        public String newAllocationId;
        public String newAssociationId;
        public String newRdns;
        public boolean rdnsRemoved;
        public boolean oldIpReleased;
        public boolean rdnsSet;
        public boolean success;
        public String error;
        public String phase;           // Current phase for this IP (PENDING, RELEASING, ALLOCATED, etc.)

        // SPF/DMARC tracking (populated during Phase 6)
        public String spfSubdomain;
        public String spfDomain;
        public String spfGroupName;
    }

    /**
     * Progress callback interface.
     */
    public interface ProgressCallback {
        void onProgress(int percentage, String message);

        /**
         * Structured per-IP progress hook. Called by the service whenever a
         * specific IP transitions phase or has authoritative new fields
         * (e.g. {@code newPublicIp} after allocation). UI implementations
         * should match by {@code privateIp} and update the corresponding
         * row directly — far more reliable than parsing log messages.
         *
         * <p>Default is a no-op so existing implementations stay compatible.
         */
        default void onIpDetail(IPRenewalDetail detail) {
            // no-op default
        }
    }
}
