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
 * PTR Management Workflow - Dedicated PTR/RDNS configuration interface.
 *
 * This workflow provides comprehensive PTR record management:
 * - Set PTR records for Elastic IPs (via DNS providers)
 * - Reset/remove PTR records
 * - Verify PTR record configuration
 * - Bulk PTR operations
 * - PTR record auditing and reporting
 *
 * Supports multiple DNS providers:
 * - DeSec (primary)
 * - Cloudflare
 * - Route53
 * - Custom providers
 */
public class PTRManagementWorkflow {

    private static final Logger log = LoggerFactory.getLogger(PTRManagementWorkflow.class);

    private final AWSClientFactory clientFactory;
    private final PTRRecordService ptrService;

    public PTRManagementWorkflow(AWSClientFactory clientFactory) {
        this.clientFactory = clientFactory;
        this.ptrService = new PTRRecordService(clientFactory);
    }

    /**
     * Analyzes PTR records for Elastic IPs.
     * Provides overview of current PTR configuration.
     *
     * @param allocationIds Optional list of specific allocation IDs to analyze (null = all)
     * @return Analysis result with PTR status
     */
    public PTRAnalysis analyzePtrRecords(List<String> allocationIds) {
        PTRAnalysis analysis = new PTRAnalysis();

        log.info("Analyzing PTR records for {} IP(s)",
                allocationIds != null ? allocationIds.size() : "all");

        try { Ec2Client ec2 = clientFactory.createEc2Client();
            // Get addresses to analyze
            DescribeAddressesRequest.Builder requestBuilder = DescribeAddressesRequest.builder();
            if (allocationIds != null && !allocationIds.isEmpty()) {
                requestBuilder.allocationIds(allocationIds);
            }

            DescribeAddressesResponse response = ec2.describeAddresses(requestBuilder.build());
            analysis.totalIps = response.addresses().size();

            // Analyze each IP
            for (Address address : response.addresses()) {
                PTRInfo ptrInfo = analyzeSinglePtr(ec2, address);
                analysis.ptrInfos.add(ptrInfo);

                // Categorize
                if (ptrInfo.hasPtrRecord) {
                    if (ptrInfo.isCustomPtr) {
                        analysis.ipsWithCustomPtr.add(ptrInfo);
                    } else {
                        analysis.ipsWithDefaultPtr.add(ptrInfo);
                    }
                } else {
                    analysis.ipsWithoutPtr.add(ptrInfo);
                }
            }

            analysis.customPtrCount = analysis.ipsWithCustomPtr.size();
            analysis.defaultPtrCount = analysis.ipsWithDefaultPtr.size();
            analysis.noPtrCount = analysis.ipsWithoutPtr.size();

            log.info("PTR Analysis: {} total, {} custom, {} default, {} none",
                    analysis.totalIps, analysis.customPtrCount,
                    analysis.defaultPtrCount, analysis.noPtrCount);

        } catch (Exception e) {
            log.error("Error analyzing PTR records", e);
            analysis.error = e.getMessage();
        }

        return analysis;
    }

    /**
     * Sets PTR records for Elastic IPs using AWS EC2 API.
     * Note: For full DNS integration (DeSec, etc.), use the DNS service directly.
     *
     * @param ptrMappings Map of allocation ID -> PTR hostname
     * @param progressCallback Optional progress callback
     * @return Result of PTR set operation
     */
    public PTRSetResult setPtrRecords(Map<String, String> ptrMappings,
                                       ProgressCallback progressCallback) {
        PTRSetResult result = new PTRSetResult();
        result.totalIps = ptrMappings.size();

        log.info("Setting PTR records for {} IP(s)", ptrMappings.size());

        if (progressCallback != null) {
            progressCallback.onProgress("Setting PTR records...", 0, ptrMappings.size());
        }

        try { Ec2Client ec2 = clientFactory.createEc2Client();
            int successCount = 0;
            int failedCount = 0;

            for (Map.Entry<String, String> entry : ptrMappings.entrySet()) {
                String allocationId = entry.getKey();
                String ptrHostname = entry.getValue();

                try {
                    // Set PTR via AWS EC2 API
                    ModifyAddressAttributeRequest request = ModifyAddressAttributeRequest.builder()
                            .allocationId(allocationId)
                            .domainName(ptrHostname)
                            .build();

                    ec2.modifyAddressAttribute(request);

                    result.successfulIps.add(allocationId);
                    successCount++;
                    log.info("Set PTR for {}: {}", allocationId, ptrHostname);

                    if (progressCallback != null) {
                        progressCallback.onProgress("Setting PTR records...",
                                successCount + failedCount, ptrMappings.size());
                    }

                    // Rate limiting
                    Thread.sleep(250);

                } catch (Ec2Exception e) {
                    result.failedIps.put(allocationId, e.awsErrorDetails().errorMessage());
                    failedCount++;
                    log.error("Failed to set PTR for {}: {}", allocationId, e.getMessage());

                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    result.error = "Operation interrupted";
                    break;
                }
            }

            result.successCount = successCount;
            result.failedCount = failedCount;
            result.success = failedCount == 0;
            result.message = String.format("Set PTR for %d/%d IP(s)", successCount, ptrMappings.size());

            if (progressCallback != null) {
                progressCallback.onProgress("PTR configuration complete", ptrMappings.size(), ptrMappings.size());
            }

        } catch (Exception e) {
            log.error("Error setting PTR records", e);
            result.error = e.getMessage();
        }

        return result;
    }

    /**
     * Resets PTR records with verification.
     *
     * @param allocationIds List of allocation IDs to reset PTR for
     * @param verifyRemoval Whether to verify PTR removal
     * @param verificationAttempts Max verification attempts (if verifyRemoval is true)
     * @param verificationDelaySeconds Delay between verification attempts in seconds
     * @param progressCallback Optional progress callback
     * @return Result of PTR reset operation
     */
    public PTRResetResult resetPtrRecords(List<String> allocationIds,
                                           boolean verifyRemoval,
                                           int verificationAttempts,
                                           int verificationDelaySeconds,
                                           ProgressCallback progressCallback) {
        PTRResetResult result = new PTRResetResult();
        result.totalIps = allocationIds.size();

        log.info("Resetting PTR records for {} IP(s) (verify={})",
                allocationIds.size(), verifyRemoval);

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
        } else if (resetResult.isPartial()) {
            // Extract success count
            String[] parts = resetResult.getMessage().split(",");
            if (parts.length > 0 && parts[0].contains("Reset")) {
                try {
                    result.resetCount = Integer.parseInt(parts[0].replaceAll("[^0-9]", ""));
                } catch (NumberFormatException e) {
                    result.resetCount = 0;
                }
            }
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

            if (!verifyResult.isSuccess() && verifyResult.isPartial()) {
                result.pendingAllocationIds = verifyResult.getPendingAllocationIds();
            }
        }

        result.success = result.resetSuccess &&
                (!verifyRemoval || result.verificationSuccess || result.pendingCount == 0);
        result.message = String.format("Reset PTR for %d/%d IP(s)", result.resetCount, result.totalIps);

        if (progressCallback != null) {
            progressCallback.onProgress("PTR reset complete", allocationIds.size(), allocationIds.size());
        }

        return result;
    }

    /**
     * Generates PTR hostnames using a pattern.
     * Useful for bulk PTR configuration.
     *
     * @param ipMappings Map of allocation ID -> public IP
     * @param pattern Hostname pattern (e.g., "mail{n}.example.com" or "smtp-{ip}.example.com")
     * @param domain Base domain
     * @param startIndex Starting index for {n} placeholder
     * @return Map of allocation ID -> generated PTR hostname
     */
    public Map<String, String> generatePtrHostnames(Map<String, String> ipMappings,
                                                     String pattern,
                                                     String domain,
                                                     int startIndex) {
        Map<String, String> ptrMappings = new HashMap<>();
        int index = startIndex;

        for (Map.Entry<String, String> entry : ipMappings.entrySet()) {
            String allocationId = entry.getKey();
            String publicIp = entry.getValue();

            String hostname = generateHostname(pattern, domain, publicIp, index);
            ptrMappings.put(allocationId, hostname);

            index++;
        }

        log.info("Generated {} PTR hostname(s) using pattern: {}", ptrMappings.size(), pattern);
        return ptrMappings;
    }

    /**
     * Validates PTR records against expected values.
     * Useful for verifying PTR configuration.
     *
     * @param expectedMappings Map of allocation ID -> expected PTR hostname
     * @param progressCallback Optional progress callback
     * @return Validation result
     */
    public PTRValidationResult validatePtrRecords(Map<String, String> expectedMappings,
                                                    ProgressCallback progressCallback) {
        PTRValidationResult result = new PTRValidationResult();
        result.totalIps = expectedMappings.size();

        log.info("Validating PTR records for {} IP(s)", expectedMappings.size());

        if (progressCallback != null) {
            progressCallback.onProgress("Validating PTR records...", 0, expectedMappings.size());
        }

        try { Ec2Client ec2 = clientFactory.createEc2Client();
            int validatedCount = 0;

            for (Map.Entry<String, String> entry : expectedMappings.entrySet()) {
                String allocationId = entry.getKey();
                String expectedPtr = entry.getValue();

                try {
                    DescribeAddressesAttributeRequest request = DescribeAddressesAttributeRequest.builder()
                            .allocationIds(allocationId)
                            .attribute(AddressAttributeName.DOMAIN_NAME)
                            .build();

                    DescribeAddressesAttributeResponse response = ec2.describeAddressesAttribute(request);

                    if (!response.addresses().isEmpty()) {
                        AddressAttribute attr = response.addresses().get(0);
                        String actualPtr = attr.ptrRecord();

                        if (expectedPtr.equals(actualPtr)) {
                            result.validIps.add(allocationId);
                        } else {
                            result.mismatchedIps.put(allocationId,
                                    String.format("Expected: %s, Actual: %s", expectedPtr, actualPtr));
                        }
                    } else {
                        result.missingIps.add(allocationId);
                    }

                    validatedCount++;
                    if (progressCallback != null) {
                        progressCallback.onProgress("Validating PTR records...",
                                validatedCount, expectedMappings.size());
                    }

                } catch (Exception e) {
                    result.errorIps.put(allocationId, e.getMessage());
                    log.error("Error validating PTR for {}: {}", allocationId, e.getMessage());
                }
            }

            result.validCount = result.validIps.size();
            result.mismatchedCount = result.mismatchedIps.size();
            result.missingCount = result.missingIps.size();
            result.errorCount = result.errorIps.size();
            result.success = result.mismatchedCount == 0 && result.missingCount == 0 && result.errorCount == 0;

            if (progressCallback != null) {
                progressCallback.onProgress("Validation complete", expectedMappings.size(), expectedMappings.size());
            }

        } catch (Exception e) {
            log.error("Error during PTR validation", e);
            result.error = e.getMessage();
        }

        return result;
    }

    /**
     * Exports PTR configuration to a map for backup or documentation.
     *
     * @param allocationIds List of allocation IDs to export (null = all)
     * @return Map of allocation ID -> PTR hostname
     */
    public Map<String, String> exportPtrConfiguration(List<String> allocationIds) {
        Map<String, String> ptrConfiguration = new HashMap<>();

        log.info("Exporting PTR configuration for {} IP(s)",
                allocationIds != null ? allocationIds.size() : "all");

        try { Ec2Client ec2 = clientFactory.createEc2Client();
            DescribeAddressesRequest.Builder requestBuilder = DescribeAddressesRequest.builder();
            if (allocationIds != null && !allocationIds.isEmpty()) {
                requestBuilder.allocationIds(allocationIds);
            }

            DescribeAddressesResponse response = ec2.describeAddresses(requestBuilder.build());

            for (Address address : response.addresses()) {
                try {
                    DescribeAddressesAttributeRequest attrRequest = DescribeAddressesAttributeRequest.builder()
                            .allocationIds(address.allocationId())
                            .attribute(AddressAttributeName.DOMAIN_NAME)
                            .build();

                    DescribeAddressesAttributeResponse attrResponse = ec2.describeAddressesAttribute(attrRequest);

                    if (!attrResponse.addresses().isEmpty()) {
                        AddressAttribute attr = attrResponse.addresses().get(0);
                        if (attr.ptrRecord() != null && !attr.ptrRecord().isEmpty()) {
                            // Filter out default AWS PTR
                            boolean isDefaultPtr = attr.ptrRecord().startsWith("ec2-") &&
                                    attr.ptrRecord().contains(".compute.amazonaws.com");

                            if (!isDefaultPtr) {
                                ptrConfiguration.put(address.allocationId(), attr.ptrRecord());
                            }
                        }
                    }
                } catch (Exception e) {
                    log.warn("Could not get PTR for {}: {}", address.allocationId(), e.getMessage());
                }
            }

            log.info("Exported {} PTR configuration(s)", ptrConfiguration.size());

        } catch (Exception e) {
            log.error("Error exporting PTR configuration", e);
        }

        return ptrConfiguration;
    }

    // ===== Helper Methods =====

    private PTRInfo analyzeSinglePtr(Ec2Client ec2, Address address) {
        PTRInfo info = new PTRInfo();
        info.allocationId = address.allocationId();
        info.publicIp = address.publicIp();
        info.isAssociated = address.associationId() != null;
        info.instanceId = address.instanceId();

        try {
            DescribeAddressesAttributeRequest request = DescribeAddressesAttributeRequest.builder()
                    .allocationIds(address.allocationId())
                    .attribute(AddressAttributeName.DOMAIN_NAME)
                    .build();

            DescribeAddressesAttributeResponse response = ec2.describeAddressesAttribute(request);

            if (!response.addresses().isEmpty()) {
                AddressAttribute attr = response.addresses().get(0);
                info.ptrRecord = attr.ptrRecord();

                if (info.ptrRecord != null && !info.ptrRecord.isEmpty()) {
                    info.hasPtrRecord = true;

                    // Check if it's default AWS PTR
                    info.isDefaultPtr = info.ptrRecord.startsWith("ec2-") &&
                            info.ptrRecord.contains(".compute.amazonaws.com");
                    info.isCustomPtr = !info.isDefaultPtr;
                }
            }
        } catch (Exception e) {
            log.warn("Could not get PTR for {}: {}", address.allocationId(), e.getMessage());
        }

        return info;
    }

    private String generateHostname(String pattern, String domain, String publicIp, int index) {
        String hostname = pattern;

        // Replace placeholders
        hostname = hostname.replace("{n}", String.valueOf(index));
        hostname = hostname.replace("{ip}", publicIp.replace(".", "-"));
        hostname = hostname.replace("{domain}", domain);

        // Ensure domain is included
        if (!hostname.contains(".")) {
            hostname = hostname + "." + domain;
        }

        return hostname;
    }

    // ===== Data Classes =====

    /**
     * PTR analysis result.
     */
    public static class PTRAnalysis {
        public int totalIps;
        public int customPtrCount;
        public int defaultPtrCount;
        public int noPtrCount;
        public List<PTRInfo> ptrInfos = new ArrayList<>();
        public List<PTRInfo> ipsWithCustomPtr = new ArrayList<>();
        public List<PTRInfo> ipsWithDefaultPtr = new ArrayList<>();
        public List<PTRInfo> ipsWithoutPtr = new ArrayList<>();
        public String error;

        public String getSummary() {
            return String.format("Total: %d, Custom PTR: %d, Default PTR: %d, No PTR: %d",
                    totalIps, customPtrCount, defaultPtrCount, noPtrCount);
        }
    }

    /**
     * PTR information for a single IP.
     */
    public static class PTRInfo {
        public String allocationId;
        public String publicIp;
        public boolean isAssociated;
        public String instanceId;
        public boolean hasPtrRecord;
        public boolean isCustomPtr;
        public boolean isDefaultPtr;
        public String ptrRecord;
    }

    /**
     * PTR set operation result.
     */
    public static class PTRSetResult {
        public int totalIps;
        public int successCount;
        public int failedCount;
        public boolean success;
        public String message;
        public String error;
        public List<String> successfulIps = new ArrayList<>();
        public Map<String, String> failedIps = new HashMap<>();

        public String getSummary() {
            return String.format("Set PTR: %d/%d", successCount, totalIps);
        }
    }

    /**
     * PTR reset operation result.
     */
    public static class PTRResetResult {
        public int totalIps;
        public boolean resetSuccess;
        public String resetMessage;
        public int resetCount;
        public boolean verificationSuccess;
        public int verifiedCount;
        public int pendingCount;
        public int verificationAttempts;
        public boolean success;
        public String message;
        public List<String> pendingAllocationIds = new ArrayList<>();

        public String getSummary() {
            if (verifiedCount > 0 || pendingCount > 0) {
                return String.format("Reset: %d/%d, Verified: %d, Pending: %d",
                        resetCount, totalIps, verifiedCount, pendingCount);
            }
            return String.format("Reset: %d/%d", resetCount, totalIps);
        }
    }

    /**
     * PTR validation result.
     */
    public static class PTRValidationResult {
        public int totalIps;
        public int validCount;
        public int mismatchedCount;
        public int missingCount;
        public int errorCount;
        public boolean success;
        public String error;
        public List<String> validIps = new ArrayList<>();
        public Map<String, String> mismatchedIps = new HashMap<>();
        public List<String> missingIps = new ArrayList<>();
        public Map<String, String> errorIps = new HashMap<>();

        public String getSummary() {
            return String.format("Valid: %d, Mismatched: %d, Missing: %d, Errors: %d",
                    validCount, mismatchedCount, missingCount, errorCount);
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
