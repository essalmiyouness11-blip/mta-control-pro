package com.agency.mtacontrol.service.cloud;

import com.agency.mtacontrol.model.IpAllocation;
import com.agency.mtacontrol.model.Server;
import com.agency.mtacontrol.service.cloud.common.OperationResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.services.ec2.Ec2Client;
import software.amazon.awssdk.services.ec2.model.*;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

/**
 * Workflow for renewing public IPs on EC2 instances.
 *
 * Use cases:
 * 1. Instance with NO secondary IPs -> Allocate new Elastic IPs
 * 2. Instance WITH secondary IPs -> Release existing secondary IPs -> Allocate new ones
 *
 * Options:
 * - Renew without PTR (fast)
 * - Renew with PTR (uses existing PTR workflow)
 */
public class RenewPublicIpsWorkflow {

    private static final Logger log = LoggerFactory.getLogger(RenewPublicIpsWorkflow.class);

    // Default configuration
    public static final int DEFAULT_NEW_IPS_COUNT = 5; // Default number of new IPs per instance
    public static final int DEFAULT_PTR_CHECK_DELAY_SECONDS = 90;
    public static final int DEFAULT_POST_RELEASE_DELAY_SECONDS = 60; // 1 minute delay after releasing all IPs
    private static final int MAX_PTR_CHECK_ATTEMPTS = 5;
    private static final int BATCH_SIZE = 20;

    // Parallel processing configuration
    private static final int MAX_CONCURRENT_INSTANCES = 3; // Process 3 instances in parallel (safe for AWS limits)
    private static final int MAX_CONCURRENT_IP_ALLOCATIONS = 4; // Max 4 concurrent EIP allocations (AWS limit ~5/sec)
    private static final long IP_ALLOCATION_DELAY_MS = 250; // 250ms between allocations (4/sec rate)
    private static final long IP_ASSOCIATION_DELAY_MS = 250; // 250ms between associations
    private static final long PTR_OPERATION_DELAY_MS = 250; // 250ms between PTR operations

    private final AWSClientFactory clientFactory;
    private final PTRRecordService ptrService;
    private final PublicIPDisassociationService disassociationService;
    private final PublicIPReleaseService releaseService;

    public RenewPublicIpsWorkflow(AWSClientFactory clientFactory) {
        this.clientFactory = clientFactory;
        this.ptrService = new PTRRecordService(clientFactory);
        this.disassociationService = new PublicIPDisassociationService(clientFactory);
        this.releaseService = new PublicIPReleaseService(clientFactory);
    }

    /**
     * Analyzes instances for IP renewal.
     * Returns info about current secondary IPs and what will happen.
     */
    public RenewalAnalysis analyzeForRenewal(List<Server> instances) {
        RenewalAnalysis analysis = new RenewalAnalysis();

        try { Ec2Client ec2 = clientFactory.createEc2Client();
            for (Server instance : instances) {
                InstanceRenewalInfo info = analyzeInstance(ec2, instance);
                analysis.instances.add(info);
                analysis.totalSecondaryIps += info.currentSecondaryCount;
            }
        } catch (Exception e) {
            log.error("Error analyzing instances for renewal", e);
            analysis.error = e.getMessage();
        }

        analysis.totalInstances = analysis.instances.size();
        return analysis;
    }

    /**
     * Analyzes a single instance for renewal.
     */
    private InstanceRenewalInfo analyzeInstance(Ec2Client ec2, Server instance) {
        InstanceRenewalInfo info = new InstanceRenewalInfo();
        info.instanceId = instance.getId();
        info.instanceLabel = instance.getLabel();
        info.primaryPrivateIp = instance.getPrimaryPrivateIp();
        info.primaryPublicIp = instance.getPrimaryPublicIp();

        try {
            // Get instance details including network interface
            DescribeInstancesRequest request = DescribeInstancesRequest.builder()
                    .instanceIds(instance.getId())
                    .build();

            DescribeInstancesResponse response = ec2.describeInstances(request);

            if (!response.reservations().isEmpty() && !response.reservations().get(0).instances().isEmpty()) {
                Instance ec2Instance = response.reservations().get(0).instances().get(0);

                // Get primary network interface
                for (InstanceNetworkInterface eni : ec2Instance.networkInterfaces()) {
                    if (eni.attachment() != null && eni.attachment().deviceIndex() == 0) {
                        info.networkInterfaceId = eni.networkInterfaceId();
                        info.primaryPrivateIp = eni.privateIpAddress();

                        // Count secondary private IPs
                        for (InstancePrivateIpAddress privateIp : eni.privateIpAddresses()) {
                            if (!privateIp.primary()) {
                                SecondaryIpInfo secondaryInfo = new SecondaryIpInfo();
                                secondaryInfo.privateIp = privateIp.privateIpAddress();

                                // Check if it has an associated Elastic IP
                                if (privateIp.association() != null) {
                                    secondaryInfo.publicIp = privateIp.association().publicIp();
                                    secondaryInfo.hasElasticIp = true;
                                }

                                info.secondaryIps.add(secondaryInfo);
                            }
                        }
                        break;
                    }
                }
            }

            // Get Elastic IP details for secondary IPs
            if (!info.secondaryIps.isEmpty()) {
                List<String> publicIps = info.secondaryIps.stream()
                        .filter(s -> s.publicIp != null)
                        .map(s -> s.publicIp)
                        .collect(Collectors.toList());

                if (!publicIps.isEmpty()) {
                    DescribeAddressesRequest addrRequest = DescribeAddressesRequest.builder()
                            .publicIps(publicIps)
                            .build();

                    try {
                        DescribeAddressesResponse addrResponse = ec2.describeAddresses(addrRequest);
                        Map<String, Address> addressMap = addrResponse.addresses().stream()
                                .collect(Collectors.toMap(Address::publicIp, a -> a));

                        for (SecondaryIpInfo secIp : info.secondaryIps) {
                            if (secIp.publicIp != null && addressMap.containsKey(secIp.publicIp)) {
                                Address addr = addressMap.get(secIp.publicIp);
                                secIp.allocationId = addr.allocationId();
                                secIp.associationId = addr.associationId();
                            }
                        }
                    } catch (Exception e) {
                        log.debug("Could not get address details: {}", e.getMessage());
                    }
                }
            }

            info.currentSecondaryCount = info.secondaryIps.size();

        } catch (Exception e) {
            log.error("Error analyzing instance {}: {}", instance.getId(), e.getMessage());
            info.error = e.getMessage();
        }

        return info;
    }

    /**
     * Executes the IP renewal workflow with proper phasing.
     *
     * Phase 1: Release all old IPs from all instances (parallel)
     * Phase 2: Wait for post-release delay (prevents old IP re-allocation)
     * Phase 3: Allocate new IPs for all instances (parallel, rate-limited)
     * Phase 4: Mark IPs for PTR setup (if enabled)
     *
     * @param instances List of instances to renew IPs for
     * @param newIpsPerInstance Number of new IPs to allocate per instance
     * @param setPtrRecords Whether to set PTR records for new IPs
     * @param ptrDomain Domain for PTR records (if setPtrRecords is true)
     * @param ptrPattern Hostname pattern for PTR (e.g., "mail{n}.{domain}")
     * @param ptrCheckDelaySeconds Delay between PTR checks during release
     * @param postReleaseDelaySeconds Delay after all releases complete before allocating new IPs
     * @param keepExistingPrivateIps If true, keep existing private IPs and only renew public IPs
     * @param progressCallback Progress callback
     */
    public RenewalResult executeRenewal(List<InstanceRenewalInfo> instances,
                                         int newIpsPerInstance,
                                         boolean setPtrRecords,
                                         String ptrDomain,
                                         String ptrPattern,
                                         int ptrCheckDelaySeconds,
                                         int postReleaseDelaySeconds,
                                         boolean keepExistingPrivateIps,
                                         ProgressCallback progressCallback) {
        RenewalResult result = new RenewalResult();
        int totalInstances = instances.size();

        // Thread-safe counters and collections
        AtomicInteger totalReleasedIps = new AtomicInteger(0);
        AtomicInteger totalNewIps = new AtomicInteger(0);
        Set<String> releasedIpAddresses = ConcurrentHashMap.newKeySet(); // Track released IPs to prevent re-allocation
        List<IpAllocation> ipsNeedingPtr = new CopyOnWriteArrayList<>();

        // Semaphore for rate-limiting Elastic IP allocations
        Semaphore ipAllocationSemaphore = new Semaphore(MAX_CONCURRENT_IP_ALLOCATIONS);

        ExecutorService executor = Executors.newFixedThreadPool(MAX_CONCURRENT_INSTANCES);

        try {
            // ==================== PHASE 1: Release ALL old IPs (parallel) ====================
            progressCallback.onProgress("Phase 1/3: Releasing old IPs from all instances...", 0, totalInstances);

            List<Future<Integer>> releaseFutures = new ArrayList<>();
            AtomicInteger releaseIndex = new AtomicInteger(0);

            for (InstanceRenewalInfo instance : instances) {
                Future<Integer> future = executor.submit(() -> {
                    int idx = releaseIndex.incrementAndGet();
                    String instanceLabel = instance.instanceLabel != null ? instance.instanceLabel : instance.instanceId;

                    if (instance.secondaryIps.isEmpty()) {
                        progressCallback.onProgress(
                                "[" + idx + "/" + totalInstances + "] " + instanceLabel + ": No secondary IPs to release",
                                idx, totalInstances);
                        return 0;
                    }

                    progressCallback.onProgress(
                            "[" + idx + "/" + totalInstances + "] " + instanceLabel + ": Releasing " +
                            instance.secondaryIps.size() + " existing IP(s)...",
                            idx, totalInstances);

                    // Store old IPs before releasing them
                    for (SecondaryIpInfo secIp : instance.secondaryIps) {
                        if (secIp.publicIp != null) {
                            releasedIpAddresses.add(secIp.publicIp);
                        }
                    }

                    try { Ec2Client ec2 = clientFactory.createEc2Client();
                        int released = releaseSecondaryIpsParallel(ec2, instance, ptrCheckDelaySeconds, keepExistingPrivateIps, progressCallback);
                        progressCallback.onProgress(
                                "[" + idx + "/" + totalInstances + "] " + instanceLabel + ": Released " + released + " IP(s)",
                                idx, totalInstances);
                        return released;
                    } catch (Exception e) {
                        log.error("Error releasing IPs for instance {}: {}", instance.instanceId, e.getMessage());
                        instance.error = "Release failed: " + e.getMessage();
                        return 0;
                    }
                });

                releaseFutures.add(future);
            }

            // Wait for ALL releases to complete
            for (Future<Integer> future : releaseFutures) {
                try {
                    // [AGENT-FIX] Added 60s timeout to prevent indefinite blocking
                    int released = future.get(60, java.util.concurrent.TimeUnit.SECONDS);
                    totalReleasedIps.addAndGet(released);
                } catch (Exception e) {
                    log.error("Error waiting for release", e);
                }
            }

            progressCallback.onProgress(
                    "Phase 1/3: Complete - Released " + totalReleasedIps.get() + " IPs from " + totalInstances + " instances",
                    totalInstances, totalInstances);

            // ==================== PHASE 2: Post-Release Delay ====================
            // Only wait if we actually released IPs (prevents old IP re-allocation)
            if (postReleaseDelaySeconds > 0 && totalReleasedIps.get() > 0) {
                progressCallback.onProgress(
                        "Phase 2/3: Waiting " + postReleaseDelaySeconds + " seconds to ensure old IPs are fully released...",
                        0, postReleaseDelaySeconds);

                for (int i = 0; i < postReleaseDelaySeconds; i++) {
                    Thread.sleep(1000);
                    if (i % 10 == 0 || i == postReleaseDelaySeconds - 1) {
                        int remaining = postReleaseDelaySeconds - i - 1;
                        progressCallback.onProgress(
                                "Phase 2/3: Waiting... " + remaining + " seconds remaining",
                                i + 1, postReleaseDelaySeconds);
                    }
                }

                progressCallback.onProgress(
                        "Phase 2/3: Complete - Ready to allocate new IPs",
                        postReleaseDelaySeconds, postReleaseDelaySeconds);
            } else if (totalReleasedIps.get() == 0) {
                // No IPs were released, skip the delay
                progressCallback.onProgress(
                        "Phase 2/3: Skipped - No old IPs to release, proceeding directly to allocation",
                        1, 1);
                log.info("Skipping post-release delay - no IPs were released");
            } else {
                // Delay is 0, skip
                progressCallback.onProgress(
                        "Phase 2/3: Skipped - Post-release delay disabled",
                        1, 1);
            }

            // ==================== PHASE 3: Allocate NEW IPs for ALL instances (parallel) ====================
            progressCallback.onProgress("Phase 3/3: Allocating new IPs for all instances...", 0, totalInstances);

            List<Future<?>> allocationFutures = new ArrayList<>();
            AtomicInteger allocationIndex = new AtomicInteger(0);
            AtomicInteger successfulInstances = new AtomicInteger(0);
            AtomicInteger failedInstances = new AtomicInteger(0);

            for (InstanceRenewalInfo instance : instances) {
                Future<?> future = executor.submit(() -> {
                    int idx = allocationIndex.incrementAndGet();
                    String instanceLabel = instance.instanceLabel != null ? instance.instanceLabel : instance.instanceId;

                    try { Ec2Client ec2 = clientFactory.createEc2Client();
                        List<String> privateIpsToUse;

                        if (keepExistingPrivateIps) {
                            // Use existing private IPs from the instance
                            privateIpsToUse = instance.secondaryIps.stream()
                                    .map(secIp -> secIp.privateIp)
                                    .filter(Objects::nonNull)
                                    .collect(Collectors.toList());

                            progressCallback.onProgress(
                                    "[" + idx + "/" + totalInstances + "] " + instanceLabel +
                                    ": Using " + privateIpsToUse.size() + " existing private IP(s)...",
                                    idx, totalInstances);

                            if (privateIpsToUse.isEmpty()) {
                                instance.error = "No existing secondary private IPs found";
                                failedInstances.incrementAndGet();
                                return;
                            }
                        } else {
                            // Allocate new secondary private IPs
                            progressCallback.onProgress(
                                    "[" + idx + "/" + totalInstances + "] " + instanceLabel +
                                    ": Allocating " + newIpsPerInstance + " new private IP(s)...",
                                    idx, totalInstances);

                            privateIpsToUse = allocateSecondaryPrivateIps(ec2, instance, newIpsPerInstance);

                            if (privateIpsToUse.isEmpty()) {
                                instance.error = "Failed to allocate secondary private IPs";
                                failedInstances.incrementAndGet();
                                return;
                            }
                        }

                        // Allocate and associate Elastic IPs (with old IP blacklist)
                        progressCallback.onProgress(
                                "[" + idx + "/" + totalInstances + "] " + instanceLabel +
                                ": Allocating " + privateIpsToUse.size() + " Elastic IP(s)...",
                                idx, totalInstances);

                        List<IpAllocation> newAllocations = allocateAndAssociateElasticIpsWithBlacklist(
                                ec2, instance.networkInterfaceId, privateIpsToUse,
                                ipAllocationSemaphore, releasedIpAddresses);

                        instance.newAllocations.addAll(newAllocations);
                        totalNewIps.addAndGet(newAllocations.size());

                        // Mark for PTR setup if needed
                        if (setPtrRecords && ptrDomain != null && !newAllocations.isEmpty()) {
                            for (IpAllocation alloc : newAllocations) {
                                alloc.setReverseDnsConfigured(false);
                            }
                            ipsNeedingPtr.addAll(newAllocations);
                        }

                        successfulInstances.incrementAndGet();
                        progressCallback.onProgress(
                                "[" + idx + "/" + totalInstances + "] " + instanceLabel +
                                ": Allocated " + newAllocations.size() + " new IP(s)",
                                idx, totalInstances);

                    } catch (Exception e) {
                        log.error("Error allocating IPs for instance {}: {}", instance.instanceId, e.getMessage());
                        instance.error = "Allocation failed: " + e.getMessage();
                        failedInstances.incrementAndGet();
                    }
                });

                allocationFutures.add(future);
            }

            // Wait for ALL allocations to complete
            for (Future<?> future : allocationFutures) {
                try {
                    // [AGENT-FIX] Added 60s timeout to prevent indefinite blocking
                    future.get(60, java.util.concurrent.TimeUnit.SECONDS);
                } catch (Exception e) {
                    log.error("Error waiting for allocation", e);
                }
            }

            // Consolidate results
            result.totalInstances = totalInstances;
            result.successfulInstances = successfulInstances.get();
            result.failedInstances = failedInstances.get();
            result.totalNewIps = totalNewIps.get();
            result.totalReleasedIps = totalReleasedIps.get();
            result.ipsNeedingPtr.addAll(ipsNeedingPtr);

            progressCallback.onProgress(
                    "Phase 3/3: Complete - Allocated " + totalNewIps.get() + " new IPs",
                    totalInstances, totalInstances);

        } catch (Exception e) {
            log.error("Error during renewal workflow", e);
            result.error = e.getMessage();
        } finally {
            executor.shutdown();
            try {
                if (!executor.awaitTermination(120, TimeUnit.SECONDS)) {
                    executor.shutdownNow();
                }
            } catch (InterruptedException e) {
                executor.shutdownNow();
                Thread.currentThread().interrupt();
            }
        }

        progressCallback.onProgress("Complete: " + result.successfulInstances + "/" + totalInstances +
                " instances processed successfully", totalInstances, totalInstances);

        return result;
    }

    /**
     * Releases secondary IPs for an instance using the new service-based architecture.
     *
     * This method orchestrates the release workflow using dedicated services:
     * 1. PTRRecordService - Resets and verifies PTR removal
     * 2. PublicIPDisassociationService - Disassociates IPs from instance
     * 3. PublicIPReleaseService - Releases Elastic IPs
     * 4. AWS EC2 API - Unassigns secondary private IPs (if not keeping them)
     *
     * @param ec2 EC2 client
     * @param instance Instance information
     * @param ptrCheckDelaySeconds Delay between PTR verification attempts
     * @param keepExistingPrivateIps Whether to keep existing private IPs
     * @param progressCallback Progress callback
     * @return Number of IPs released
     */
    private int releaseSecondaryIpsParallel(Ec2Client ec2, InstanceRenewalInfo instance,
                                             int ptrCheckDelaySeconds,
                                             boolean keepExistingPrivateIps,
                                             ProgressCallback progressCallback) {
        int releasedCount = 0;

        // Collect allocation IDs and association IDs
        List<String> allocationIds = instance.secondaryIps.stream()
                .map(secIp -> secIp.allocationId)
                .filter(Objects::nonNull)
                .collect(Collectors.toList());

        List<String> associationIds = instance.secondaryIps.stream()
                .map(secIp -> secIp.associationId)
                .filter(Objects::nonNull)
                .collect(Collectors.toList());

        if (allocationIds.isEmpty()) {
            log.info("No Elastic IPs to release for {}", instance.instanceId);
            return 0;
        }

        log.info("Starting IP release for {} - {} Elastic IP(s)", instance.instanceId, allocationIds.size());

        // ===== Step 1: Reset PTR records in parallel =====
        OperationResult ptrResetResult = ptrService.resetPtrRecordsParallel(
                allocationIds,
                null  // No progress callback for sub-operations
        );

        if (ptrResetResult.isSuccess()) {
            log.info("Successfully reset {} PTR record(s) for {}", allocationIds.size(), instance.instanceId);
        } else if (ptrResetResult.isPartial()) {
            log.warn("Partially reset PTR records for {}: {}", instance.instanceId, ptrResetResult.getMessage());
        } else {
            log.warn("Failed to reset PTR records for {}: {}", instance.instanceId, ptrResetResult.getMessage());
        }

        // ===== Step 2: Verify PTR removal (with smart polling) =====
        PTRRecordService.VerificationResult verifyResult = ptrService.verifyPtrRemoval(
                allocationIds,
                MAX_PTR_CHECK_ATTEMPTS,
                ptrCheckDelaySeconds
        );

        if (verifyResult.isSuccess()) {
            log.info("Verified: All {} PTR(s) removed for {} after {} attempt(s)",
                    verifyResult.getVerifiedCount(), instance.instanceId, verifyResult.getAttempts());
        } else if (verifyResult.isPartial()) {
            log.warn("PTR verification incomplete for {}: {} verified, {} pending",
                    instance.instanceId, verifyResult.getVerifiedCount(), verifyResult.getPendingCount());
        }

        // ===== Step 3: Disassociate Elastic IPs =====
        if (!associationIds.isEmpty()) {
            OperationResult disassocResult = disassociationService.disassociateIpsParallel(
                    associationIds,
                    null  // No progress callback for sub-operations
            );

            if (disassocResult.isSuccess()) {
                log.info("Successfully disassociated {} IP(s) from {}", associationIds.size(), instance.instanceId);
            } else {
                log.warn("Disassociation incomplete for {}: {}", instance.instanceId, disassocResult.getMessage());
            }

            // Brief wait for disassociations to complete
            try {
                Thread.sleep(1000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }

        // ===== Step 4: Release Elastic IPs =====
        OperationResult releaseResult = releaseService.releaseIpsParallel(
                allocationIds,
                null  // No progress callback for sub-operations
        );

        if (releaseResult.isSuccess()) {
            releasedCount = allocationIds.size();
            log.info("Successfully released {} Elastic IP(s) for {}", releasedCount, instance.instanceId);
        } else if (releaseResult.isPartial()) {
            // Extract success count from result message (e.g., "Released 3, failed 2")
            String[] parts = releaseResult.getMessage().split(",");
            if (parts.length > 0 && parts[0].contains("Released")) {
                try {
                    releasedCount = Integer.parseInt(parts[0].replaceAll("[^0-9]", ""));
                } catch (NumberFormatException e) {
                    releasedCount = allocationIds.size(); // Assume partial success
                }
            }
            log.warn("Partially released IPs for {}: {}", instance.instanceId, releaseResult.getMessage());
        } else {
            log.error("Failed to release IPs for {}: {}", instance.instanceId, releaseResult.getMessage());
        }

        // ===== Step 5: Unassign secondary private IPs (if not keeping them) =====
        if (!keepExistingPrivateIps) {
            List<String> privateIpsToUnassign = instance.secondaryIps.stream()
                    .map(s -> s.privateIp)
                    .filter(Objects::nonNull)
                    .collect(Collectors.toList());

            if (!privateIpsToUnassign.isEmpty() && instance.networkInterfaceId != null) {
                try {
                    ec2.unassignPrivateIpAddresses(
                            UnassignPrivateIpAddressesRequest.builder()
                                    .networkInterfaceId(instance.networkInterfaceId)
                                    .privateIpAddresses(privateIpsToUnassign)
                                    .build()
                    );
                    log.info("Unassigned {} secondary private IP(s) from {}",
                            privateIpsToUnassign.size(), instance.networkInterfaceId);
                } catch (Exception e) {
                    log.warn("Could not unassign private IPs for {}: {}", instance.instanceId, e.getMessage());
                }
            }
        } else {
            log.info("Keeping {} existing secondary private IP(s) for {}",
                    instance.secondaryIps.size(), instance.instanceId);
        }

        log.info("Completed IP release for {} - released {} IP(s)", instance.instanceId, releasedCount);
        return releasedCount;
    }


    /**
     * Allocates secondary private IPs on the network interface.
     */
    private List<String> allocateSecondaryPrivateIps(Ec2Client ec2, InstanceRenewalInfo instance, int count) {
        try {
            AssignPrivateIpAddressesResponse response = ec2.assignPrivateIpAddresses(
                    AssignPrivateIpAddressesRequest.builder()
                            .networkInterfaceId(instance.networkInterfaceId)
                            .secondaryPrivateIpAddressCount(count)
                            .build()
            );

            List<String> assignedIps = response.assignedPrivateIpAddresses().stream()
                    .map(AssignedPrivateIpAddress::privateIpAddress)
                    .collect(Collectors.toList());

            log.info("Allocated {} secondary private IPs on {}: {}",
                    count, instance.networkInterfaceId, assignedIps);
            return assignedIps;

        } catch (Exception e) {
            log.error("Failed to allocate secondary private IPs for {}: {}",
                    instance.instanceId, e.getMessage());
            return Collections.emptyList();
        }
    }

    /**
     * Allocates Elastic IPs with blacklist checking to prevent re-allocation of just-released IPs.
     * This version checks each newly allocated IP against the blacklist and releases it if it matches.
     */
    private List<IpAllocation> allocateAndAssociateElasticIpsWithBlacklist(Ec2Client ec2, String networkInterfaceId,
                                                                             List<String> privateIps,
                                                                             Semaphore rateLimiter,
                                                                             Set<String> blacklistedIps) {
        List<IpAllocation> allocations = new CopyOnWriteArrayList<>();
        int maxRetries = 3; // Max retries if we get a blacklisted IP

        for (String privateIp : privateIps) {
            boolean allocated = false;
            int attempt = 0;

            while (!allocated && attempt < maxRetries) {
                attempt++;

                try {
                    // Acquire permit before allocation
                    rateLimiter.acquire();

                    try {
                        // Allocate Elastic IP
                        AllocateAddressResponse allocResponse = ec2.allocateAddress(
                                AllocateAddressRequest.builder()
                                        .domain(DomainType.VPC)
                                        .build()
                        );

                        String newIp = allocResponse.publicIp();
                        String allocationId = allocResponse.allocationId();

                        // CHECK: Is this one of the old IPs we just released?
                        if (blacklistedIps.contains(newIp)) {
                            log.warn("Allocated IP {} was just released! Releasing it and retrying... (attempt {}/{})",
                                    newIp, attempt, maxRetries);

                            // Release this IP immediately
                            try {
                                ec2.releaseAddress(ReleaseAddressRequest.builder()
                                        .allocationId(allocationId)
                                        .build());
                                Thread.sleep(1000); // Wait 1 second before retrying
                            } catch (Exception releaseEx) {
                                log.error("Failed to release blacklisted IP {}: {}", newIp, releaseEx.getMessage());
                            }

                            // Don't associate, try again
                            continue;
                        }

                        // IP is clean, proceed with association
                        Thread.sleep(IP_ALLOCATION_DELAY_MS);

                        AssociateAddressResponse assocResponse = ec2.associateAddress(
                                AssociateAddressRequest.builder()
                                        .allocationId(allocationId)
                                        .networkInterfaceId(networkInterfaceId)
                                        .privateIpAddress(privateIp)
                                        .allowReassociation(true)
                                        .build()
                        );

                        IpAllocation alloc = new IpAllocation();
                        alloc.setAllocationId(allocationId);
                        alloc.setPublicIp(newIp);
                        alloc.setPrivateIp(privateIp);
                        alloc.setAssociationId(assocResponse.associationId());
                        alloc.setNetworkInterfaceId(networkInterfaceId);

                        allocations.add(alloc);
                        log.info("Allocated and associated {} -> {} (clean IP, attempt {})", newIp, privateIp, attempt);

                        allocated = true;
                        Thread.sleep(IP_ASSOCIATION_DELAY_MS);

                    } finally {
                        rateLimiter.release();
                    }

                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    log.error("Interrupted during IP allocation for {}", privateIp);
                    break;
                } catch (Ec2Exception e) {
                    if (e.awsErrorDetails() != null &&
                        e.awsErrorDetails().errorCode().contains("RequestLimitExceeded")) {
                        long backoffMs = (long) Math.pow(2, attempt) * 1000; // Exponential backoff
                        log.warn("Rate limit hit for {}, retrying after {}ms (attempt {})...", privateIp, backoffMs, attempt);
                        try {
                            Thread.sleep(backoffMs);
                        } catch (InterruptedException ie) {
                            Thread.currentThread().interrupt();
                            break;
                        }
                    } else {
                        log.error("Failed to allocate/associate IP for {}: {}", privateIp, e.getMessage());
                        break;
                    }
                } catch (Exception e) {
                    log.error("Failed to allocate/associate IP for {}: {}", privateIp, e.getMessage());
                    break;
                }
            }

            if (!allocated) {
                log.error("Failed to allocate clean IP for {} after {} attempts", privateIp, maxRetries);
            }
        }

        return new ArrayList<>(allocations);
    }

    // ===== Data Classes =====

    public static class RenewalAnalysis {
        public List<InstanceRenewalInfo> instances = new ArrayList<>();
        public int totalInstances = 0;
        public int totalSecondaryIps = 0;
        public String error = null;

        public String getSummary() {
            StringBuilder sb = new StringBuilder();
            sb.append("Instances: ").append(totalInstances).append("\n");
            sb.append("Current secondary IPs: ").append(totalSecondaryIps).append("\n\n");
            sb.append("Workflow:\n");
            sb.append("1. Release existing secondary IPs\n");
            sb.append("2. Allocate new secondary private IPs\n");
            sb.append("3. Allocate and associate Elastic IPs\n");
            sb.append("4. (Optional) Set PTR records");
            return sb.toString();
        }
    }

    public static class InstanceRenewalInfo {
        public String instanceId;
        public String instanceLabel;
        public String networkInterfaceId;
        public String primaryPrivateIp;
        public String primaryPublicIp;
        public List<SecondaryIpInfo> secondaryIps = new ArrayList<>();
        public int currentSecondaryCount = 0;
        public List<IpAllocation> newAllocations = new ArrayList<>();
        public String error;
    }

    public static class SecondaryIpInfo {
        public String privateIp;
        public String publicIp;
        public String allocationId;
        public String associationId;
        public boolean hasElasticIp;
    }

    public static class RenewalResult {
        public int totalInstances = 0;
        public int successfulInstances = 0;
        public int failedInstances = 0;
        public int totalReleasedIps = 0;
        public int totalNewIps = 0;
        public List<IpAllocation> ipsNeedingPtr = new ArrayList<>();
        public String error;

        public boolean isSuccess() {
            return failedInstances == 0 && error == null;
        }

        public String getSummary() {
            StringBuilder sb = new StringBuilder();
            sb.append("Instances processed: ").append(successfulInstances).append("/").append(totalInstances).append("\n");
            sb.append("IPs released: ").append(totalReleasedIps).append("\n");
            sb.append("New IPs allocated: ").append(totalNewIps);
            if (!ipsNeedingPtr.isEmpty()) {
                sb.append("\nIPs needing PTR: ").append(ipsNeedingPtr.size());
            }
            if (failedInstances > 0) {
                sb.append("\nFailed: ").append(failedInstances);
            }
            return sb.toString();
        }
    }

    @FunctionalInterface
    public interface ProgressCallback {
        void onProgress(String message, int current, int total);
    }
}
