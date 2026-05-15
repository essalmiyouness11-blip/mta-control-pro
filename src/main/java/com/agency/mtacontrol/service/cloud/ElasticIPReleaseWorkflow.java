package com.agency.mtacontrol.service.cloud;

import com.agency.mtacontrol.model.IpAllocation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.services.ec2.Ec2Client;
import software.amazon.awssdk.services.ec2.model.*;

import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

/**
 * Smart workflow for releasing Elastic IPs with proper checks:
 * 1. Check association status - disassociate if needed
 * 2. Check PTR records - clear using AWS ResetAddressAttribute API
 * 3. Batch operations with rate limiting
 * 4. Detailed progress reporting
 */
public class ElasticIPReleaseWorkflow {

    private static final Logger log = LoggerFactory.getLogger(ElasticIPReleaseWorkflow.class);

    // AWS rate limiting - be conservative but efficient
    private static final int BATCH_SIZE = 20;  // AWS allows up to 200 allocation IDs per request
    private static final long BATCH_DELAY_MS = 200;
    private static final long OPERATION_DELAY_MS = 50;

    // PTR reset - AWS needs time to process and clear "Pending" status
    // AWS validates PTR against whitelist/blacklist which can take time to propagate
    public static final int DEFAULT_PTR_CHECK_DELAY_SECONDS = 90; // Default delay between PTR checks
    private static final int MAX_PTR_CHECK_ATTEMPTS = 5;  // Max retries for Pending status

    private final AWSClientFactory clientFactory;
    private final AtomicBoolean stopRequested = new AtomicBoolean(false);

    public ElasticIPReleaseWorkflow(AWSClientFactory clientFactory) {
        this.clientFactory = clientFactory;
    }

    /**
     * Request the workflow to stop processing.
     * The workflow will stop at the next safe checkpoint.
     */
    public void requestStop() {
        stopRequested.set(true);
        log.info("Stop requested for release workflow");
    }

    /**
     * Check if stop has been requested.
     */
    public boolean isStopRequested() {
        return stopRequested.get();
    }

    /**
     * Analyzes the selected IPs and returns a pre-release report.
     * This should be called first to show the user what will happen.
     * Optimized: Skips PTR checking since we'll reset all PTRs anyway during release.
     */
    public PreReleaseAnalysis analyzeForRelease(List<IpAllocation> ipsToRelease) {
        PreReleaseAnalysis analysis = new PreReleaseAnalysis();

        try (Ec2Client ec2 = clientFactory.createEc2Client()) {
            List<String> allocationIds = ipsToRelease.stream()
                    .map(IpAllocation::getAllocationId)
                    .collect(Collectors.toList());

            if (allocationIds.isEmpty()) {
                return analysis;
            }

            // Batch fetch all address info (association status only, skip PTR check for speed)
            Map<String, IpReleaseInfo> ipInfoMap = new HashMap<>();

            for (int i = 0; i < allocationIds.size(); i += BATCH_SIZE) {
                List<String> batch = allocationIds.subList(i, Math.min(i + BATCH_SIZE, allocationIds.size()));

                try {
                    DescribeAddressesRequest request = DescribeAddressesRequest.builder()
                            .allocationIds(batch)
                            .build();

                    DescribeAddressesResponse response = ec2.describeAddresses(request);

                    for (Address addr : response.addresses()) {
                        IpReleaseInfo info = new IpReleaseInfo();
                        info.publicIp = addr.publicIp();
                        info.allocationId = addr.allocationId();
                        info.associationId = addr.associationId();
                        info.instanceId = addr.instanceId();
                        info.networkInterfaceId = addr.networkInterfaceId();
                        info.isAssociated = addr.associationId() != null;

                        // Skip PTR check - we'll reset all PTRs during release anyway
                        info.hasPtrRecord = false; // Will be reset regardless
                        info.ptrValue = null;

                        ipInfoMap.put(addr.allocationId(), info);

                        if (info.isAssociated) {
                            analysis.associatedCount++;
                        }

                        analysis.ips.add(info);
                    }

                } catch (Exception e) {
                    log.error("Error fetching addresses batch", e);
                }
            }

        } catch (Exception e) {
            log.error("Error analyzing IPs for release", e);
            analysis.error = e.getMessage();
        }

        analysis.totalCount = analysis.ips.size();
        // withPtrCount = 0 since we skip PTR checking
        return analysis;
    }

    /**
     * Batch check PTR records for multiple allocation IDs at once.
     * Returns a map of allocationId -> ptrRecord (null if no PTR).
     */
    private Map<String, String> batchCheckPtrRecords(Ec2Client ec2, List<String> allocationIds) {
        Map<String, String> ptrRecords = new HashMap<>();

        for (int i = 0; i < allocationIds.size(); i += BATCH_SIZE) {
            List<String> batch = allocationIds.subList(i, Math.min(i + BATCH_SIZE, allocationIds.size()));

            try {
                DescribeAddressesAttributeRequest request = DescribeAddressesAttributeRequest.builder()
                        .allocationIds(batch)
                        .attribute(AddressAttributeName.DOMAIN_NAME)
                        .build();

                DescribeAddressesAttributeResponse response = ec2.describeAddressesAttribute(request);

                for (AddressAttribute attr : response.addresses()) {
                    ptrRecords.put(attr.allocationId(), attr.ptrRecord());
                }

            } catch (Exception e) {
                log.debug("Could not batch check PTR records: {}", e.getMessage());
                // Initialize with null for this batch
                for (String allocId : batch) {
                    ptrRecords.putIfAbsent(allocId, null);
                }
            }
        }

        return ptrRecords;
    }

    /**
     * Check if an address has a PTR record using DescribeAddressesAttribute.
     */
    private boolean checkPtrRecord(Ec2Client ec2, String allocationId) {
        try {
            DescribeAddressesAttributeRequest request = DescribeAddressesAttributeRequest.builder()
                    .allocationIds(allocationId)
                    .attribute(AddressAttributeName.DOMAIN_NAME)
                    .build();

            DescribeAddressesAttributeResponse response = ec2.describeAddressesAttribute(request);

            if (!response.addresses().isEmpty()) {
                AddressAttribute attr = response.addresses().get(0);
                String ptrRecord = attr.ptrRecord();
                return ptrRecord != null && !ptrRecord.isEmpty();
            }
        } catch (Exception e) {
            log.debug("Could not check PTR for {}: {}", allocationId, e.getMessage());
        }
        return false;
    }

    /**
     * Get the PTR value for an address.
     */
    private String getPtrValue(Ec2Client ec2, String allocationId) {
        try {
            DescribeAddressesAttributeRequest request = DescribeAddressesAttributeRequest.builder()
                    .allocationIds(allocationId)
                    .attribute(AddressAttributeName.DOMAIN_NAME)
                    .build();

            DescribeAddressesAttributeResponse response = ec2.describeAddressesAttribute(request);

            if (!response.addresses().isEmpty()) {
                return response.addresses().get(0).ptrRecord();
            }
        } catch (Exception e) {
            log.debug("Could not get PTR value for {}: {}", allocationId, e.getMessage());
        }
        return null;
    }

    /**
     * Reset/clear the PTR record for an Elastic IP using AWS API.
     * Note: This only works for PTR records set via AWS ModifyAddressAttribute.
     * PTR records managed externally (Route53, DeSec, etc.) must be cleared there first.
     */
    private ClearPtrResult clearPtrRecord(Ec2Client ec2, String allocationId, String publicIp) {
        try {
            log.info("Attempting to clear PTR record for {} ({}) via AWS API", publicIp, allocationId);

            // First try ResetAddressAttribute
            ResetAddressAttributeRequest request = ResetAddressAttributeRequest.builder()
                    .allocationId(allocationId)
                    .attribute(AddressAttributeName.DOMAIN_NAME)
                    .build();

            ResetAddressAttributeResponse response = ec2.resetAddressAttribute(request);

            if (response.address() != null) {
                log.info("PTR record reset initiated for {}", publicIp);
                return ClearPtrResult.initiated();
            }

            return ClearPtrResult.failed("Reset returned no address");

        } catch (Ec2Exception e) {
            String errorMsg = e.awsErrorDetails().errorMessage();
            log.warn("AWS ResetAddressAttribute failed for {}: {}", publicIp, errorMsg);

            // Check if this is an external PTR that can't be reset via AWS
            if (errorMsg.contains("does not have") || errorMsg.contains("not associated")) {
                // No PTR set via AWS - might be external
                return ClearPtrResult.externalPtr("PTR may be managed externally (DNS provider)");
            }

            return ClearPtrResult.failed(errorMsg);
        } catch (Exception e) {
            log.error("Failed to clear PTR for {}: {}", publicIp, e.getMessage());
            return ClearPtrResult.failed(e.getMessage());
        }
    }

    private static class ClearPtrResult {
        final boolean initiated;
        final boolean isExternal;
        final String error;

        private ClearPtrResult(boolean initiated, boolean isExternal, String error) {
            this.initiated = initiated;
            this.isExternal = isExternal;
            this.error = error;
        }

        static ClearPtrResult initiated() {
            return new ClearPtrResult(true, false, null);
        }

        static ClearPtrResult externalPtr(String msg) {
            return new ClearPtrResult(false, true, msg);
        }

        static ClearPtrResult failed(String error) {
            return new ClearPtrResult(false, false, error);
        }
    }

    /**
     * Executes the release workflow with progress callbacks using default PTR check delay.
     */
    public ReleaseResult executeRelease(List<IpReleaseInfo> ips, ProgressCallback progressCallback) {
        return executeRelease(ips, progressCallback, DEFAULT_PTR_CHECK_DELAY_SECONDS, null);
    }

    /**
     * Execute release with a cooperation hook invoked before every per-IP
     * operation. Workers plumb this to {@link com.agency.mtacontrol.service.job.JobContext#awaitResume()}
     * + {@code checkCancelled()} so the user can pause/cancel long runs.
     */
    public ReleaseResult executeRelease(List<IpReleaseInfo> ips, ProgressCallback progressCallback,
                                        int ptrCheckDelaySeconds) {
        return executeRelease(ips, progressCallback, ptrCheckDelaySeconds, null);
    }

    /**
     * Executes the release workflow with progress callbacks and configurable PTR check delay.
     * Optimized: Releases IPs incrementally as their PTR clears, not waiting for all.
     *
     * @param ips List of IPs to release
     * @param progressCallback Progress callback
     * @param ptrCheckDelaySeconds Delay between PTR status checks (0 to skip waiting)
     */
    public ReleaseResult executeRelease(List<IpReleaseInfo> ips, ProgressCallback progressCallback,
                                        int ptrCheckDelaySeconds, Runnable cooperationHook) {
        ReleaseResult result = new ReleaseResult();
        int total = ips.size();
        Runnable hook = cooperationHook != null ? cooperationHook : () -> { /* no-op */ };

        try (Ec2Client ec2 = clientFactory.createEc2Client()) {

            // ===== PHASE 1: Reset PTR for ALL IPs (batch) - no checking needed =====
            progressCallback.onProgress("Phase 1/4: Resetting PTR for all " + total + " IP(s)...", 0, 4);

            int ptrResetCount = 0;
            int ptrIndex = 0;
            for (IpReleaseInfo ip : ips) {
                hook.run();
                ptrIndex++;
                // We used to emit "Resetting PTR for X" here BEFORE knowing
                // whether AWS even had a PTR set on this allocation. That
                // produced noisy paired log lines like "Resetting PTR for X"
                // immediately followed by "No PTR to reset for X" — making
                // it look like the reset didn't apply when it never had to.
                // Now we only emit the outcome line.
                try {
                    ClearPtrResult ptrResult = clearPtrRecord(ec2, ip.allocationId, ip.publicIp);
                    if (ptrResult.initiated) {
                        ip.ptrCleared = true;
                        result.ptrClearedCount++;
                        ptrResetCount++;
                        progressCallback.onProgress("PTR reset for " + ip.publicIp
                                + " (" + ip.allocationId + ")", ptrIndex, total);
                    } else if (ptrResult.isExternal) {
                        // External PTR (DNS provider) - log but continue
                        log.info("External PTR detected for {}: {}", ip.publicIp, ptrResult.error);
                        progressCallback.onProgress("External PTR detected for " + ip.publicIp
                                + " — must be cleared at the DNS provider", ptrIndex, total);
                    } else {
                        progressCallback.onProgress("No PTR set on " + ip.publicIp + " — nothing to reset", ptrIndex, total);
                    }
                    // No error - continue with release even if reset didn't apply
                } catch (Exception e) {
                    log.debug("PTR reset skipped for {}: {}", ip.publicIp, e.getMessage());
                    progressCallback.onProgress("PTR reset skipped for " + ip.publicIp + ": "
                            + e.getMessage(), ptrIndex, total);
                }
            }
            progressCallback.onProgress("Phase 1/4: PTR reset initiated for " + ptrResetCount + " IP(s)", 0, 4);
            log.info("PTR reset initiated for {} IPs", ptrResetCount);

            // ===== PRE-FLIGHT: Refresh association IDs from AWS =====
            // The input IPs carry cached allocation+association IDs that may be
            // minutes (or longer) stale. Another user or an external workflow
            // may have already disassociated/released them. Refresh now so
            // Phase 2 acts on the current AWS state rather than failing 20x
            // with "association does not exist".
            try {
                java.util.Map<String, String> liveAssociationByAlloc = new java.util.HashMap<>();
                java.util.Set<String> liveAllocations = new java.util.HashSet<>();
                java.util.List<String> allocIds = ips.stream()
                        .map(i -> i.allocationId)
                        .filter(a -> a != null && !a.isBlank())
                        .collect(Collectors.toList());
                if (!allocIds.isEmpty()) {
                    DescribeAddressesResponse fresh = ec2.describeAddresses(
                            DescribeAddressesRequest.builder().allocationIds(allocIds).build());
                    for (Address a : fresh.addresses()) {
                        if (a.allocationId() != null) {
                            liveAllocations.add(a.allocationId());
                            if (a.associationId() != null) {
                                liveAssociationByAlloc.put(a.allocationId(), a.associationId());
                            }
                        }
                    }
                    // Reconcile input rows against AWS truth.
                    int adopted = 0, gone = 0, alreadyDisassoc = 0;
                    for (IpReleaseInfo ip : ips) {
                        if (ip.allocationId == null) continue;
                        if (!liveAllocations.contains(ip.allocationId)) {
                            // EIP itself no longer exists on AWS — already released.
                            ip.released = true;
                            ip.isAssociated = false;
                            gone++;
                            continue;
                        }
                        String liveAssoc = liveAssociationByAlloc.get(ip.allocationId);
                        if (liveAssoc == null) {
                            // EIP exists but isn't associated anymore.
                            ip.isAssociated = false;
                            alreadyDisassoc++;
                        } else if (!liveAssoc.equals(ip.associationId)) {
                            // Association id changed under us — adopt the fresh one.
                            ip.associationId = liveAssoc;
                            ip.isAssociated = true;
                            adopted++;
                        }
                    }
                    log.info("Pre-flight EIP refresh: {} adopted fresh associationId, {} already disassociated, {} already released",
                            adopted, alreadyDisassoc, gone);
                    if (gone + alreadyDisassoc > 0) {
                        progressCallback.onProgress(
                                "Pre-flight: " + gone + " already released, "
                                        + alreadyDisassoc + " already disassociated — adjusting plan",
                                1, 4);
                    }
                }
            } catch (Exception preflightEx) {
                // Don't fail the op on pre-flight error — the idempotency handling in
                // Phase 2/3 will catch the same conditions, just less elegantly.
                log.warn("Pre-flight EIP refresh failed (continuing with cached state): {}", preflightEx.getMessage());
            }

            // ===== PHASE 2: Disassociate ALL associated IPs first =====
            List<IpReleaseInfo> associatedIps = ips.stream()
                    .filter(ip -> ip.isAssociated && ip.error == null)
                    .collect(Collectors.toList());

            if (!associatedIps.isEmpty()) {
                progressCallback.onProgress("Phase 2/4: Disassociating " + associatedIps.size() + " IP(s)...", 1, 4);

                int disassociatedCount = 0;
                int disIndex = 0;
                int totalAssoc = associatedIps.size();
                for (IpReleaseInfo ip : associatedIps) {
                    hook.run();
                    disIndex++;
                    progressCallback.onProgress("Disassociating " + ip.publicIp
                            + " from " + ip.instanceId, disIndex, totalAssoc);
                    try {
                        DisassociateAddressRequest request = DisassociateAddressRequest.builder()
                                .associationId(ip.associationId)
                                .build();

                        ec2.disassociateAddress(request);
                        ip.isAssociated = false;
                        ip.disassociateSuccess = true;
                        result.disassociatedCount++;
                        disassociatedCount++;
                        log.info("Disassociated {} from {}", ip.publicIp, ip.instanceId);
                        progressCallback.onProgress("Disassociated " + ip.publicIp
                                + " from " + ip.instanceId, disIndex, totalAssoc);

                    } catch (Ec2Exception e) {
                        // IDEMPOTENCY: "InvalidAssociationID.NotFound" / "InvalidAssociationId.NotFound"
                        // means the association no longer exists — most commonly because another user
                        // already disassociated it, or the instance was terminated (auto-detach). Either
                        // way, our goal is achieved: the IP is no longer associated. Continue to release
                        // instead of failing the whole IP. Likewise "InvalidAddress.NotFound" means
                        // the EIP itself was already released by someone else — also a success outcome.
                        String code = e.awsErrorDetails() != null ? e.awsErrorDetails().errorCode() : "";
                        if (code != null && (code.equalsIgnoreCase("InvalidAssociationID.NotFound")
                                || code.equalsIgnoreCase("InvalidAssociationId.NotFound")
                                || code.equalsIgnoreCase("InvalidAddress.NotFound"))) {
                            ip.isAssociated = false;
                            ip.disassociateSuccess = true;
                            result.disassociatedCount++;
                            disassociatedCount++;
                            log.info("{} already disassociated (AWS: {}) — proceeding to release",
                                    ip.publicIp, code);
                            progressCallback.onProgress(ip.publicIp + " already disassociated — proceeding",
                                    disIndex, totalAssoc);
                        } else {
                            ip.error = "Disassociate failed: " + e.awsErrorDetails().errorMessage();
                            result.errors.add(ip.publicIp + ": " + ip.error);
                            result.failedCount++;
                            log.error("Failed to disassociate {}: {}", ip.publicIp, e.getMessage());
                            progressCallback.onProgress("Failed to disassociate " + ip.publicIp
                                    + ": " + e.awsErrorDetails().errorMessage(), disIndex, totalAssoc);
                        }
                    }
                }

                progressCallback.onProgress("Phase 2/4: Disassociated " + disassociatedCount + " IP(s)", 1, 4);
                Thread.sleep(1000); // Brief wait for AWS to process
            }

            // ===== PHASE 3 & 4: Wait for PTR to clear + Release incrementally =====
            // As each IP's PTR clears, release it immediately instead of waiting for all

            List<IpReleaseInfo> pendingRelease = ips.stream()
                    .filter(ip -> !ip.isAssociated && ip.error == null && !ip.released)
                    .collect(Collectors.toList());

            if (pendingRelease.isEmpty()) {
                progressCallback.onProgress("Phase 3/4: No IPs to release", 2, 4);
            } else {
                int attempt = 0;
                long delayMs = ptrCheckDelaySeconds * 1000L;

                while (!pendingRelease.isEmpty() && attempt < MAX_PTR_CHECK_ATTEMPTS) {
                    attempt++;

                    // Batch check PTR status for all pending IPs
                    List<String> pendingAllocationIds = pendingRelease.stream()
                            .map(ip -> ip.allocationId)
                            .collect(Collectors.toList());

                    Map<String, String> ptrStatus = batchCheckPtrRecords(ec2, pendingAllocationIds);

                    // Find IPs ready to release (PTR cleared)
                    List<IpReleaseInfo> readyNow = new ArrayList<>();
                    List<IpReleaseInfo> stillPending = new ArrayList<>();

                    for (IpReleaseInfo ip : pendingRelease) {
                        String ptr = ptrStatus.get(ip.allocationId);
                        if (ptr == null || ptr.isEmpty()) {
                            ip.hasPtrRecord = false;
                            readyNow.add(ip);
                        } else {
                            ip.hasPtrRecord = true;
                            stillPending.add(ip);
                        }
                    }

                    // Release IPs that are ready NOW
                    if (!readyNow.isEmpty()) {
                        progressCallback.onProgress(
                                "Phase 3/4: Releasing " + readyNow.size() + " IP(s) with cleared PTR...", 2, 4);

                        int relIdx = 0;
                        int totalReady = readyNow.size();
                        for (IpReleaseInfo ip : readyNow) {
                            hook.run();
                            relIdx++;
                            progressCallback.onProgress("Releasing " + ip.publicIp
                                    + " (" + ip.allocationId + ")", relIdx, totalReady);
                            try {
                                ReleaseAddressRequest request = ReleaseAddressRequest.builder()
                                        .allocationId(ip.allocationId)
                                        .build();

                                ec2.releaseAddress(request);
                                ip.released = true;
                                result.releasedCount++;
                                log.info("Released {} ({})", ip.publicIp, ip.allocationId);
                                progressCallback.onProgress("Released " + ip.publicIp
                                        + " (" + ip.allocationId + ")", relIdx, totalReady);

                            } catch (Ec2Exception e) {
                                // Idempotency: if the EIP was already released (by another user or
                                // by an in-flight instance-terminate flow), AWS returns
                                // InvalidAllocationID.NotFound. That's the outcome we wanted —
                                // count as success rather than failing the row.
                                String code = e.awsErrorDetails() != null ? e.awsErrorDetails().errorCode() : "";
                                if (code != null && (code.equalsIgnoreCase("InvalidAllocationID.NotFound")
                                        || code.equalsIgnoreCase("InvalidAllocationId.NotFound")
                                        || code.equalsIgnoreCase("InvalidAddress.NotFound"))) {
                                    ip.released = true;
                                    result.releasedCount++;
                                    log.info("{} already released (AWS: {})", ip.publicIp, code);
                                    progressCallback.onProgress(ip.publicIp + " already released",
                                            relIdx, totalReady);
                                } else {
                                    String errorMsg = e.awsErrorDetails().errorMessage();
                                    ip.error = "Release failed: " + errorMsg;
                                    result.errors.add(ip.publicIp + ": " + ip.error);
                                    result.failedCount++;
                                    log.error("Failed to release {}: {}", ip.publicIp, errorMsg);
                                    progressCallback.onProgress("Failed to release " + ip.publicIp
                                            + ": " + errorMsg, relIdx, totalReady);
                                }
                            }
                        }

                        progressCallback.onProgress(
                                "Phase 3/4: Released " + result.releasedCount + "/" + total +
                                " (" + stillPending.size() + " pending PTR)", 2, 4);
                    }

                    pendingRelease = stillPending;

                    // If still have pending IPs and more attempts, wait and retry
                    if (!pendingRelease.isEmpty() && attempt < MAX_PTR_CHECK_ATTEMPTS) {
                        if (ptrCheckDelaySeconds > 0) {
                            progressCallback.onProgress(
                                    "Phase 4/4: Waiting " + ptrCheckDelaySeconds + "s for " +
                                    pendingRelease.size() + " IP(s) with Pending PTR (retry " +
                                    attempt + "/" + MAX_PTR_CHECK_ATTEMPTS + ")...", 3, 4);
                            log.info("Waiting {}s for {} IPs with pending PTR (attempt {})",
                                    ptrCheckDelaySeconds, pendingRelease.size(), attempt);
                            Thread.sleep(delayMs);
                        } else {
                            // No delay - just one check
                            break;
                        }
                    }
                }

                // Mark remaining IPs as failed if PTR still pending after all retries
                if (!pendingRelease.isEmpty()) {
                    int totalWaitTime = ptrCheckDelaySeconds * MAX_PTR_CHECK_ATTEMPTS;
                    for (IpReleaseInfo ip : pendingRelease) {
                        ip.error = "PTR still Pending after " + totalWaitTime + "s. Try again later or increase delay.";
                        result.errors.add(ip.publicIp + ": " + ip.error);
                        result.failedCount++;
                        log.warn("PTR still pending for {} after {} attempts", ip.publicIp, MAX_PTR_CHECK_ATTEMPTS);
                    }
                    progressCallback.onProgress(
                            "Phase 4/4: " + pendingRelease.size() + " IP(s) could not be released (PTR pending)", 3, 4);
                }
            }

            // Count any IPs that weren't processed
            for (IpReleaseInfo ip : ips) {
                if (!ip.released && ip.error == null) {
                    if (ip.hasPtrRecord) {
                        ip.error = "PTR still active/pending";
                    } else if (ip.isAssociated) {
                        ip.error = "Still associated";
                    } else {
                        ip.error = "Could not release";
                    }
                    result.errors.add(ip.publicIp + ": " + ip.error);
                    result.failedCount++;
                }
            }

        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            result.errors.add("Operation interrupted");
        } catch (Exception e) {
            log.error("Error during release workflow", e);
            result.errors.add("Workflow error: " + e.getMessage());
        }

        result.totalProcessed = ips.size();
        progressCallback.onProgress("Complete", 4, 4);

        return result;
    }

    // ===== Data Classes =====

    public static class PreReleaseAnalysis {
        public List<IpReleaseInfo> ips = new ArrayList<>();
        public int totalCount = 0;
        public int associatedCount = 0;
        public int withPtrCount = 0;
        public String error = null;

        public boolean hasIssues() {
            return associatedCount > 0 || withPtrCount > 0;
        }

        public int getReadyCount() {
            return (int) ips.stream()
                    .filter(ip -> !ip.isAssociated && !ip.hasPtrRecord)
                    .count();
        }

        public String getSummary() {
            StringBuilder sb = new StringBuilder();
            sb.append("Total: ").append(totalCount).append(" IP(s)\n\n");
            sb.append("Release workflow:\n");
            sb.append("1. Reset PTR for all IPs\n");
            if (associatedCount > 0) {
                sb.append("2. Disassociate ").append(associatedCount).append(" IP(s)\n");
            }
            sb.append("3. Check PTR status & release IPs as they clear\n");
            sb.append("4. Retry for pending IPs (configurable delay)");
            return sb.toString();
        }
    }

    public static class IpReleaseInfo {
        public String publicIp;
        public String allocationId;
        public String associationId;
        public String instanceId;
        public String networkInterfaceId;
        public String ptrValue;
        public boolean isAssociated;
        public boolean hasPtrRecord;
        public boolean disassociateSuccess;
        public boolean ptrCleared;
        public boolean released;
        public String error;
    }

    public static class ReleaseResult {
        public int totalProcessed = 0;
        public int disassociatedCount = 0;
        public int ptrClearedCount = 0;
        public int releasedCount = 0;
        public int failedCount = 0;
        public List<String> errors = new ArrayList<>();

        public boolean isSuccess() {
            return failedCount == 0 && errors.isEmpty() && releasedCount > 0;
        }

        public boolean isPartialSuccess() {
            return releasedCount > 0 && (failedCount > 0 || !errors.isEmpty());
        }

        public String getSummary() {
            StringBuilder sb = new StringBuilder();
            if (disassociatedCount > 0) {
                sb.append("Disassociated: ").append(disassociatedCount).append("\n");
            }
            if (ptrClearedCount > 0) {
                sb.append("PTR cleared: ").append(ptrClearedCount).append("\n");
            }
            sb.append("Released: ").append(releasedCount).append("/").append(totalProcessed);
            if (failedCount > 0) {
                sb.append("\nFailed: ").append(failedCount);
            }
            return sb.toString();
        }
    }

    @FunctionalInterface
    public interface ProgressCallback {
        void onProgress(String message, int current, int total);
    }
}
