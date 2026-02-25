package com.agency.mtacontrol.workflow;

import com.agency.mtacontrol.service.cloud.*;
import com.agency.mtacontrol.service.cloud.common.OperationResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Bulk IP Management Workflow - Standalone operations for managing Elastic IPs.
 *
 * This workflow provides high-level operations for bulk IP management:
 * - Bulk PTR reset/removal
 * - Bulk IP disassociation
 * - Bulk IP release (with/without RDNS handling)
 * - Bulk IP filtering and analysis
 *
 * All operations use the service-based architecture for consistency and reusability.
 */
public class BulkIPManagementWorkflow {

    private static final Logger log = LoggerFactory.getLogger(BulkIPManagementWorkflow.class);

    private final AWSClientFactory clientFactory;
    private final PTRRecordService ptrService;
    private final PublicIPDisassociationService disassociationService;
    private final PublicIPReleaseService releaseService;

    public BulkIPManagementWorkflow(AWSClientFactory clientFactory) {
        this.clientFactory = clientFactory;
        this.ptrService = new PTRRecordService(clientFactory);
        this.disassociationService = new PublicIPDisassociationService(clientFactory);
        this.releaseService = new PublicIPReleaseService(clientFactory);
    }

    /**
     * Resets PTR records for multiple Elastic IPs.
     * Use case: Bulk PTR cleanup before IP transfer or release.
     *
     * @param allocationIds List of allocation IDs to reset PTR for
     * @param verifyRemoval Whether to verify PTR removal after reset
     * @param verificationAttempts Max verification attempts (if verifyRemoval is true)
     * @param verificationDelaySeconds Delay between verification attempts in seconds
     * @param progressCallback Optional progress callback
     * @return Result of the PTR reset operation
     */
    public PTROperationResult resetPtrRecords(List<String> allocationIds,
                                               boolean verifyRemoval,
                                               int verificationAttempts,
                                               int verificationDelaySeconds,
                                               ProgressCallback progressCallback) {
        PTROperationResult result = new PTROperationResult();
        result.totalIps = allocationIds.size();

        log.info("Starting bulk PTR reset for {} IP(s)", allocationIds.size());

        if (progressCallback != null) {
            progressCallback.onProgress("Resetting PTR records...", 0, allocationIds.size());
        }

        // Step 1: Reset PTR records
        OperationResult resetResult = ptrService.resetPtrRecordsParallel(
                allocationIds,
                progressCallback != null ? (msg, cur, tot) -> progressCallback.onProgress(msg, cur, tot) : null
        );

        result.resetSuccess = resetResult.isSuccess();
        result.resetMessage = resetResult.getMessage();

        if (resetResult.isSuccess()) {
            result.resetCount = allocationIds.size();
            log.info("Successfully reset {} PTR record(s)", allocationIds.size());
        } else if (resetResult.isPartial()) {
            // Extract success count from message
            String[] parts = resetResult.getMessage().split(",");
            if (parts.length > 0 && parts[0].contains("Reset")) {
                try {
                    result.resetCount = Integer.parseInt(parts[0].replaceAll("[^0-9]", ""));
                } catch (NumberFormatException e) {
                    result.resetCount = 0;
                }
            }
            log.warn("Partially reset PTR records: {}", resetResult.getMessage());
        }

        // Step 2: Verify PTR removal (optional)
        if (verifyRemoval) {
            if (progressCallback != null) {
                progressCallback.onProgress("Verifying PTR removal...", 0, allocationIds.size());
            }

            PTRRecordService.VerificationResult verifyResult = ptrService.verifyPtrRemoval(
                    allocationIds,
                    verificationAttempts,
                    verificationDelaySeconds
            );

            result.verificationSuccess = verifyResult.isSuccess();
            result.verifiedCount = verifyResult.getVerifiedCount();
            result.pendingCount = verifyResult.getPendingCount();
            result.verificationAttempts = verifyResult.getAttempts();

            if (verifyResult.isSuccess()) {
                log.info("Verified: All {} PTR(s) successfully removed after {} attempt(s)",
                        verifyResult.getVerifiedCount(), verifyResult.getAttempts());
            } else if (verifyResult.isPartial()) {
                log.warn("PTR verification incomplete: {} verified, {} pending",
                        verifyResult.getVerifiedCount(), verifyResult.getPendingCount());
                result.pendingAllocationIds = verifyResult.getPendingAllocationIds();
            }
        }

        if (progressCallback != null) {
            progressCallback.onProgress("PTR reset complete", allocationIds.size(), allocationIds.size());
        }

        return result;
    }

    /**
     * Disassociates Elastic IPs from their current associations.
     * Use case: Bulk IP disassociation before release or reassignment.
     *
     * @param associationIds List of association IDs to disassociate
     * @param progressCallback Optional progress callback
     * @return Result of the disassociation operation
     */
    public DisassociationOperationResult disassociateIps(List<String> associationIds,
                                                          ProgressCallback progressCallback) {
        DisassociationOperationResult result = new DisassociationOperationResult();
        result.totalIps = associationIds.size();

        log.info("Starting bulk IP disassociation for {} IP(s)", associationIds.size());

        if (progressCallback != null) {
            progressCallback.onProgress("Disassociating IPs...", 0, associationIds.size());
        }

        OperationResult disassocResult = disassociationService.disassociateIpsParallel(
                associationIds,
                progressCallback != null ? (msg, cur, tot) -> progressCallback.onProgress(msg, cur, tot) : null
        );

        result.success = disassocResult.isSuccess();
        result.message = disassocResult.getMessage();
        result.details = disassocResult.getDetails();

        if (disassocResult.isSuccess()) {
            result.disassociatedCount = associationIds.size();
            log.info("Successfully disassociated {} IP(s)", associationIds.size());
        } else if (disassocResult.isPartial()) {
            // Extract success count
            String[] parts = disassocResult.getMessage().split(",");
            if (parts.length > 0 && parts[0].contains("Disassociated")) {
                try {
                    result.disassociatedCount = Integer.parseInt(parts[0].replaceAll("[^0-9]", ""));
                } catch (NumberFormatException e) {
                    result.disassociatedCount = 0;
                }
            }
            log.warn("Partially disassociated IPs: {}", disassocResult.getMessage());
        }

        if (progressCallback != null) {
            progressCallback.onProgress("Disassociation complete", associationIds.size(), associationIds.size());
        }

        return result;
    }

    /**
     * Releases Elastic IPs WITHOUT RDNS handling.
     * Use case: Quick release of IPs that are known to not have PTR records.
     *
     * @param allocationIds List of allocation IDs to release
     * @param progressCallback Optional progress callback
     * @return Result of the release operation
     */
    public ReleaseOperationResult releaseIpsWithoutRDNS(List<String> allocationIds,
                                                         ProgressCallback progressCallback) {
        ReleaseOperationResult result = new ReleaseOperationResult();
        result.totalIps = allocationIds.size();

        log.info("Starting bulk IP release (without RDNS) for {} IP(s)", allocationIds.size());

        if (progressCallback != null) {
            progressCallback.onProgress("Releasing IPs...", 0, allocationIds.size());
        }

        OperationResult releaseResult = releaseService.releaseIpsParallel(
                allocationIds,
                progressCallback != null ? (msg, cur, tot) -> progressCallback.onProgress(msg, cur, tot) : null
        );

        result.success = releaseResult.isSuccess();
        result.message = releaseResult.getMessage();
        result.details = releaseResult.getDetails();

        if (releaseResult.isSuccess()) {
            result.releasedCount = allocationIds.size();
            log.info("Successfully released {} IP(s)", allocationIds.size());
        } else if (releaseResult.isPartial()) {
            // Extract success count
            String[] parts = releaseResult.getMessage().split(",");
            if (parts.length > 0 && parts[0].contains("Released")) {
                try {
                    result.releasedCount = Integer.parseInt(parts[0].replaceAll("[^0-9]", ""));
                } catch (NumberFormatException e) {
                    result.releasedCount = 0;
                }
            }
            log.warn("Partially released IPs: {}", releaseResult.getMessage());
        }

        if (progressCallback != null) {
            progressCallback.onProgress("Release complete", allocationIds.size(), allocationIds.size());
        }

        return result;
    }

    /**
     * Releases Elastic IPs WITH full RDNS handling.
     * Use case: Safe release of IPs that may have PTR records.
     * This performs: PTR reset → PTR verification → IP release
     *
     * @param allocationIds List of allocation IDs to release
     * @param verifyPtrRemoval Whether to verify PTR removal before release
     * @param ptrCheckMaxAttempts Max verification attempts
     * @param ptrCheckDelaySeconds Delay between verification attempts in seconds
     * @param progressCallback Optional progress callback
     * @return Result of the release operation
     */
    public ReleaseOperationResult releaseIpsWithRDNS(List<String> allocationIds,
                                                      boolean verifyPtrRemoval,
                                                      int ptrCheckMaxAttempts,
                                                      int ptrCheckDelaySeconds,
                                                      ProgressCallback progressCallback) {
        ReleaseOperationResult result = new ReleaseOperationResult();
        result.totalIps = allocationIds.size();

        log.info("Starting bulk IP release (with RDNS) for {} IP(s)", allocationIds.size());

        if (progressCallback != null) {
            progressCallback.onProgress("Releasing IPs with RDNS handling...", 0, allocationIds.size());
        }

        OperationResult releaseResult = releaseService.releaseIpsWithRDNS(
                allocationIds,
                verifyPtrRemoval,
                ptrCheckMaxAttempts,
                ptrCheckDelaySeconds,
                progressCallback != null ? (msg, cur, tot) -> progressCallback.onProgress(msg, cur, tot) : null
        );

        result.success = releaseResult.isSuccess();
        result.message = releaseResult.getMessage();
        result.details = releaseResult.getDetails();

        if (releaseResult.isSuccess()) {
            result.releasedCount = allocationIds.size();
            log.info("Successfully released {} IP(s) with RDNS handling", allocationIds.size());
        } else if (releaseResult.isPartial()) {
            // Extract success count
            String[] parts = releaseResult.getMessage().split(",");
            if (parts.length > 0 && parts[0].contains("Released")) {
                try {
                    result.releasedCount = Integer.parseInt(parts[0].replaceAll("[^0-9]", ""));
                } catch (NumberFormatException e) {
                    result.releasedCount = 0;
                }
            }
            log.warn("Partially released IPs with RDNS: {}", releaseResult.getMessage());
        }

        if (progressCallback != null) {
            progressCallback.onProgress("Release with RDNS complete", allocationIds.size(), allocationIds.size());
        }

        return result;
    }

    /**
     * Filters allocation IDs by PTR presence.
     * Use case: Identify which IPs have PTR records before bulk operations.
     *
     * @param allocationIds List of allocation IDs to filter
     * @return Filtered result with IPs grouped by PTR presence
     */
    public PTRFilterResult filterByPtrPresence(List<String> allocationIds) {
        PTRFilterResult result = new PTRFilterResult();
        result.totalIps = allocationIds.size();

        log.info("Filtering {} IP(s) by PTR presence", allocationIds.size());

        result.ipsWithPtr = ptrService.filterByPtrPresence(allocationIds, true);
        result.ipsWithoutPtr = ptrService.filterByPtrPresence(allocationIds, false);

        log.info("Filter result: {} with PTR, {} without PTR",
                result.ipsWithPtr.size(), result.ipsWithoutPtr.size());

        return result;
    }

    // ===== Result Classes =====

    /**
     * Result of PTR operations.
     */
    public static class PTROperationResult {
        public int totalIps;
        public boolean resetSuccess;
        public String resetMessage;
        public int resetCount;
        public boolean verificationSuccess;
        public int verifiedCount;
        public int pendingCount;
        public int verificationAttempts;
        public List<String> pendingAllocationIds = new ArrayList<>();

        public boolean isFullySuccessful() {
            return resetSuccess && (verificationSuccess || pendingCount == 0);
        }

        public String getSummary() {
            StringBuilder sb = new StringBuilder();
            sb.append("Total IPs: ").append(totalIps).append("\n");
            sb.append("Reset: ").append(resetCount).append("/").append(totalIps).append("\n");
            if (verifiedCount > 0 || pendingCount > 0) {
                sb.append("Verified: ").append(verifiedCount).append("\n");
                sb.append("Pending: ").append(pendingCount);
            }
            return sb.toString();
        }
    }

    /**
     * Result of disassociation operations.
     */
    public static class DisassociationOperationResult {
        public int totalIps;
        public boolean success;
        public String message;
        public String details;
        public int disassociatedCount;

        public String getSummary() {
            return String.format("Disassociated: %d/%d", disassociatedCount, totalIps);
        }
    }

    /**
     * Result of release operations.
     */
    public static class ReleaseOperationResult {
        public int totalIps;
        public boolean success;
        public String message;
        public String details;
        public int releasedCount;

        public String getSummary() {
            return String.format("Released: %d/%d", releasedCount, totalIps);
        }
    }

    /**
     * Result of PTR filtering.
     */
    public static class PTRFilterResult {
        public int totalIps;
        public List<String> ipsWithPtr = new ArrayList<>();
        public List<String> ipsWithoutPtr = new ArrayList<>();

        public String getSummary() {
            return String.format("Total: %d, With PTR: %d, Without PTR: %d",
                    totalIps, ipsWithPtr.size(), ipsWithoutPtr.size());
        }
    }

    /**
     * Progress callback interface.
     */
    @FunctionalInterface
    public interface ProgressCallback {
        void onProgress(String message, int current, int total);
    }
}
