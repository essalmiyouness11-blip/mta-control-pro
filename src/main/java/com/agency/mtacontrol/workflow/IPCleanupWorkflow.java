package com.agency.mtacontrol.workflow;

import com.agency.mtacontrol.service.cloud.*;
import com.agency.mtacontrol.service.cloud.common.OperationResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.services.ec2.Ec2Client;
import software.amazon.awssdk.services.ec2.model.*;

import java.util.*;
import java.util.stream.Collectors;

/**
 * IP Cleanup Workflow - Remove unused and orphaned Elastic IPs.
 *
 * This workflow helps identify and clean up:
 * - Unassociated (orphaned) Elastic IPs
 * - IPs with stale PTR records
 * - IPs matching specific filters (tags, domains, etc.)
 *
 * Safety features:
 * - Dry-run mode to preview actions
 * - Whitelist support to protect specific IPs
 * - Detailed reporting of cleanup operations
 */
public class IPCleanupWorkflow {

    private static final Logger log = LoggerFactory.getLogger(IPCleanupWorkflow.class);

    private final AWSClientFactory clientFactory;
    private final PTRRecordService ptrService;
    private final PublicIPReleaseService releaseService;

    public IPCleanupWorkflow(AWSClientFactory clientFactory) {
        this.clientFactory = clientFactory;
        this.ptrService = new PTRRecordService(clientFactory);
        this.releaseService = new PublicIPReleaseService(clientFactory);
    }

    /**
     * Scans for unassociated (orphaned) Elastic IPs.
     * Use case: Identify unused IPs that are costing money.
     *
     * @return Analysis result with orphaned IPs
     */
    public CleanupAnalysis analyzeOrphanedIps() {
        CleanupAnalysis analysis = new CleanupAnalysis();

        log.info("Scanning for orphaned Elastic IPs...");

        try { Ec2Client ec2 = clientFactory.createEc2Client();
            DescribeAddressesResponse response = ec2.describeAddresses();

            for (Address address : response.addresses()) {
                OrphanedIpInfo ipInfo = new OrphanedIpInfo();
                ipInfo.publicIp = address.publicIp();
                ipInfo.allocationId = address.allocationId();
                ipInfo.isAssociated = address.associationId() != null;
                ipInfo.associationId = address.associationId();
                ipInfo.instanceId = address.instanceId();
                ipInfo.networkInterfaceId = address.networkInterfaceId();

                // Check for tags
                if (address.hasTags()) {
                    ipInfo.tags = address.tags().stream()
                            .collect(Collectors.toMap(Tag::key, Tag::value));
                }

                // Check for PTR record
                ipInfo.hasPtrRecord = ptrService.hasPtrRecord(address.allocationId());

                // Add to appropriate list
                if (!ipInfo.isAssociated) {
                    analysis.orphanedIps.add(ipInfo);
                } else {
                    analysis.associatedIps.add(ipInfo);
                }
            }

            analysis.totalIps = response.addresses().size();
            analysis.orphanedCount = analysis.orphanedIps.size();
            analysis.associatedCount = analysis.associatedIps.size();

            log.info("Found {} orphaned IP(s) out of {} total", analysis.orphanedCount, analysis.totalIps);

        } catch (Exception e) {
            log.error("Error analyzing orphaned IPs", e);
            analysis.error = e.getMessage();
        }

        return analysis;
    }

    /**
     * Cleans up orphaned Elastic IPs.
     * Use case: Remove unused IPs to reduce costs.
     *
     * @param whitelist IPs to exclude from cleanup (protection list)
     * @param resetPtrFirst Whether to reset PTR before release
     * @param dryRun If true, only simulates the cleanup without making changes
     * @param progressCallback Optional progress callback
     * @return Result of the cleanup operation
     */
    public CleanupResult cleanupOrphanedIps(Set<String> whitelist,
                                             boolean resetPtrFirst,
                                             boolean dryRun,
                                             ProgressCallback progressCallback) {
        CleanupResult result = new CleanupResult();

        log.info("Starting orphaned IP cleanup (dry-run={})", dryRun);

        // Step 1: Analyze orphaned IPs
        CleanupAnalysis analysis = analyzeOrphanedIps();
        if (analysis.error != null) {
            result.error = "Analysis failed: " + analysis.error;
            return result;
        }

        result.totalScanned = analysis.totalIps;
        result.orphanedFound = analysis.orphanedCount;

        // Step 2: Filter by whitelist
        List<String> ipsToClean = analysis.orphanedIps.stream()
                .filter(ip -> whitelist == null || !whitelist.contains(ip.publicIp))
                .map(ip -> ip.allocationId)
                .collect(Collectors.toList());

        result.whitelistedCount = analysis.orphanedCount - ipsToClean.size();
        result.targetedForCleanup = ipsToClean.size();

        if (ipsToClean.isEmpty()) {
            log.info("No orphaned IPs to clean up");
            result.message = "No orphaned IPs found or all are whitelisted";
            return result;
        }

        log.info("Found {} orphaned IP(s) to clean up ({} whitelisted)",
                ipsToClean.size(), result.whitelistedCount);

        if (dryRun) {
            result.dryRun = true;
            result.message = String.format("DRY RUN: Would clean up %d IP(s)", ipsToClean.size());
            result.ipsToClean = analysis.orphanedIps.stream()
                    .filter(ip -> ipsToClean.contains(ip.allocationId))
                    .collect(Collectors.toList());
            return result;
        }

        // Step 3: Execute cleanup
        if (progressCallback != null) {
            progressCallback.onProgress("Cleaning up orphaned IPs...", 0, ipsToClean.size());
        }

        if (resetPtrFirst) {
            // Reset PTR records first
            log.info("Resetting PTR records before cleanup");
            OperationResult ptrResult = ptrService.resetPtrRecordsParallel(
                    ipsToClean,
                    progressCallback != null ? (msg, cur, tot) -> progressCallback.onProgress("Resetting PTR...", cur, tot) : null
            );
            result.ptrResetSuccess = ptrResult.isSuccess();
        }

        // Release IPs
        OperationResult releaseResult = releaseService.releaseIpsParallel(
                ipsToClean,
                progressCallback != null ? (msg, cur, tot) -> progressCallback.onProgress("Releasing IPs...", cur, tot) : null
        );

        result.success = releaseResult.isSuccess();
        result.message = releaseResult.getMessage();
        result.details = releaseResult.getDetails();

        if (releaseResult.isSuccess()) {
            result.cleanedCount = ipsToClean.size();
            log.info("Successfully cleaned up {} orphaned IP(s)", result.cleanedCount);
        } else if (releaseResult.isPartial()) {
            // Extract success count
            String[] parts = releaseResult.getMessage().split(",");
            if (parts.length > 0 && parts[0].contains("Released")) {
                try {
                    result.cleanedCount = Integer.parseInt(parts[0].replaceAll("[^0-9]", ""));
                } catch (NumberFormatException e) {
                    result.cleanedCount = 0;
                }
            }
            log.warn("Partially cleaned up orphaned IPs: {}", releaseResult.getMessage());
        }

        if (progressCallback != null) {
            progressCallback.onProgress("Cleanup complete", ipsToClean.size(), ipsToClean.size());
        }

        return result;
    }

    /**
     * Cleans up IPs with specific PTR records.
     * Use case: Remove IPs with stale or unwanted PTR records.
     *
     * @param ptrPattern PTR pattern to match (e.g., "*.olddomain.com")
     * @param dryRun If true, only simulates the cleanup
     * @param progressCallback Optional progress callback
     * @return Result of the cleanup operation
     */
    public CleanupResult cleanupByPtrPattern(String ptrPattern,
                                              boolean dryRun,
                                              ProgressCallback progressCallback) {
        CleanupResult result = new CleanupResult();

        log.info("Starting PTR-based cleanup for pattern: {} (dry-run={})", ptrPattern, dryRun);

        try { Ec2Client ec2 = clientFactory.createEc2Client();
            // Get all addresses
            DescribeAddressesResponse response = ec2.describeAddresses();
            List<String> matchingAllocationIds = new ArrayList<>();

            // Filter by PTR pattern
            for (Address address : response.addresses()) {
                try {
                    DescribeAddressesAttributeRequest attrRequest = DescribeAddressesAttributeRequest.builder()
                            .allocationIds(address.allocationId())
                            .attribute(AddressAttributeName.DOMAIN_NAME)
                            .build();

                    DescribeAddressesAttributeResponse attrResponse = ec2.describeAddressesAttribute(attrRequest);

                    if (!attrResponse.addresses().isEmpty()) {
                        AddressAttribute attr = attrResponse.addresses().get(0);
                        if (attr.ptrRecord() != null && matchesPtrPattern(attr.ptrRecord(), ptrPattern)) {
                            matchingAllocationIds.add(address.allocationId());
                            log.debug("IP {} matches PTR pattern: {}", address.publicIp(), attr.ptrRecord());
                        }
                    }
                } catch (Exception e) {
                    log.warn("Could not check PTR for {}: {}", address.allocationId(), e.getMessage());
                }
            }

            result.totalScanned = response.addresses().size();
            result.targetedForCleanup = matchingAllocationIds.size();

            if (matchingAllocationIds.isEmpty()) {
                result.message = "No IPs found matching PTR pattern: " + ptrPattern;
                log.info("No IPs match PTR pattern");
                return result;
            }

            log.info("Found {} IP(s) matching PTR pattern", matchingAllocationIds.size());

            if (dryRun) {
                result.dryRun = true;
                result.message = String.format("DRY RUN: Would clean up %d IP(s) with PTR pattern: %s",
                        matchingAllocationIds.size(), ptrPattern);
                return result;
            }

            // Execute cleanup with PTR reset
            OperationResult releaseResult = releaseService.releaseIpsWithRDNS(
                    matchingAllocationIds,
                    true,  // Verify PTR removal
                    5,     // Max attempts
                    30,    // Delay seconds
                    progressCallback != null ? (msg, cur, tot) -> progressCallback.onProgress(msg, cur, tot) : null
            );

            result.success = releaseResult.isSuccess();
            result.message = releaseResult.getMessage();
            result.details = releaseResult.getDetails();

            if (releaseResult.isSuccess()) {
                result.cleanedCount = matchingAllocationIds.size();
                log.info("Successfully cleaned up {} IP(s) by PTR pattern", result.cleanedCount);
            }

        } catch (Exception e) {
            log.error("Error during PTR-based cleanup", e);
            result.error = e.getMessage();
        }

        return result;
    }

    /**
     * Checks if a PTR record matches a pattern.
     * Supports wildcards: *.example.com
     */
    private boolean matchesPtrPattern(String ptrRecord, String pattern) {
        if (pattern == null || ptrRecord == null) {
            return false;
        }

        // Convert pattern to regex
        String regex = pattern
                .replace(".", "\\.")
                .replace("*", ".*")
                .toLowerCase();

        return ptrRecord.toLowerCase().matches(regex);
    }

    // ===== Result Classes =====

    /**
     * Analysis of IP cleanup candidates.
     */
    public static class CleanupAnalysis {
        public int totalIps;
        public int orphanedCount;
        public int associatedCount;
        public List<OrphanedIpInfo> orphanedIps = new ArrayList<>();
        public List<OrphanedIpInfo> associatedIps = new ArrayList<>();
        public String error;

        public String getSummary() {
            StringBuilder sb = new StringBuilder();
            sb.append("Total IPs: ").append(totalIps).append("\n");
            sb.append("Orphaned: ").append(orphanedCount).append("\n");
            sb.append("Associated: ").append(associatedCount);
            return sb.toString();
        }
    }

    /**
     * Information about an orphaned IP.
     */
    public static class OrphanedIpInfo {
        public String publicIp;
        public String allocationId;
        public boolean isAssociated;
        public String associationId;
        public String instanceId;
        public String networkInterfaceId;
        public boolean hasPtrRecord;
        public Map<String, String> tags = new HashMap<>();
    }

    /**
     * Result of cleanup operation.
     */
    public static class CleanupResult {
        public int totalScanned;
        public int orphanedFound;
        public int whitelistedCount;
        public int targetedForCleanup;
        public int cleanedCount;
        public boolean success;
        public boolean ptrResetSuccess;
        public boolean dryRun;
        public String message;
        public String details;
        public String error;
        public List<OrphanedIpInfo> ipsToClean = new ArrayList<>();

        public String getSummary() {
            if (dryRun) {
                return String.format("DRY RUN: %d IP(s) would be cleaned up", targetedForCleanup);
            }
            return String.format("Cleaned: %d/%d (Scanned: %d, Orphaned: %d, Whitelisted: %d)",
                    cleanedCount, targetedForCleanup, totalScanned, orphanedFound, whitelistedCount);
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
