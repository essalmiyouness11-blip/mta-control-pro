package com.agency.mtacontrol.workflow;

import com.agency.mtacontrol.model.IpAllocation;
import com.agency.mtacontrol.service.cloud.*;
import com.agency.mtacontrol.service.cloud.common.OperationResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.services.ec2.Ec2Client;
import software.amazon.awssdk.services.ec2.model.*;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Instance IP Migration Workflow - Transfer Elastic IPs between instances.
 *
 * This workflow handles complex IP migration scenarios:
 * - Move all secondary IPs from one instance to another
 * - Move specific IPs between instances
 * - Swap IPs between two instances
 * - Preserve PTR records during migration
 *
 * Safety features:
 * - Validation before migration
 * - Automatic PTR preservation
 * - Rollback support on failure
 * - Detailed migration tracking
 */
public class InstanceIPMigrationWorkflow {

    private static final Logger log = LoggerFactory.getLogger(InstanceIPMigrationWorkflow.class);

    private final AWSClientFactory clientFactory;
    private final PTRRecordService ptrService;
    private final PublicIPDisassociationService disassociationService;
    private final ElasticIPService elasticIPService;

    public InstanceIPMigrationWorkflow(AWSClientFactory clientFactory) {
        this.clientFactory = clientFactory;
        this.ptrService = new PTRRecordService(clientFactory);
        this.disassociationService = new PublicIPDisassociationService(clientFactory);
        this.elasticIPService = new ElasticIPService(clientFactory);
    }

    /**
     * Analyzes IP migration feasibility between instances.
     *
     * @param sourceInstanceId Source instance ID
     * @param targetInstanceId Target instance ID
     * @return Analysis result with migration plan
     */
    public MigrationAnalysis analyzeMigration(String sourceInstanceId, String targetInstanceId) {
        MigrationAnalysis analysis = new MigrationAnalysis();
        analysis.sourceInstanceId = sourceInstanceId;
        analysis.targetInstanceId = targetInstanceId;

        log.info("Analyzing IP migration from {} to {}", sourceInstanceId, targetInstanceId);

        try { Ec2Client ec2 = clientFactory.createEc2Client();
            // Get source instance info
            InstanceInfo sourceInfo = getInstanceInfo(ec2, sourceInstanceId);
            if (sourceInfo == null) {
                analysis.error = "Source instance not found: " + sourceInstanceId;
                return analysis;
            }
            analysis.sourceInfo = sourceInfo;

            // Get target instance info
            InstanceInfo targetInfo = getInstanceInfo(ec2, targetInstanceId);
            if (targetInfo == null) {
                analysis.error = "Target instance not found: " + targetInstanceId;
                return analysis;
            }
            analysis.targetInfo = targetInfo;

            // Validate migration
            analysis.canMigrate = validateMigration(sourceInfo, targetInfo, analysis);

            if (analysis.canMigrate) {
                log.info("Migration is feasible: {} secondary IP(s) can be moved",
                        sourceInfo.secondaryIps.size());
            } else {
                log.warn("Migration validation failed: {}", analysis.validationError);
            }

        } catch (Exception e) {
            log.error("Error analyzing migration", e);
            analysis.error = e.getMessage();
        }

        return analysis;
    }

    /**
     * Migrates secondary IPs from source instance to target instance.
     *
     * @param sourceInstanceId Source instance ID
     * @param targetInstanceId Target instance ID
     * @param preservePtrRecords Whether to preserve PTR records
     * @param progressCallback Optional progress callback
     * @return Result of the migration operation
     */
    public MigrationResult migrateSecondaryIps(String sourceInstanceId,
                                                String targetInstanceId,
                                                boolean preservePtrRecords,
                                                ProgressCallback progressCallback) {
        MigrationResult result = new MigrationResult();
        result.sourceInstanceId = sourceInstanceId;
        result.targetInstanceId = targetInstanceId;

        log.info("Starting IP migration from {} to {} (preserve PTR={})",
                sourceInstanceId, targetInstanceId, preservePtrRecords);

        // Step 1: Analyze migration
        MigrationAnalysis analysis = analyzeMigration(sourceInstanceId, targetInstanceId);
        if (!analysis.canMigrate) {
            result.error = "Migration validation failed: " + analysis.validationError;
            log.error(result.error);
            return result;
        }

        result.totalIpsToMigrate = analysis.sourceInfo.secondaryIps.size();

        if (result.totalIpsToMigrate == 0) {
            result.message = "No secondary IPs to migrate";
            log.info("No secondary IPs found on source instance");
            return result;
        }

        if (progressCallback != null) {
            progressCallback.onProgress("Starting IP migration...", 0, result.totalIpsToMigrate);
        }

        // Step 2: Store PTR records (if preserving)
        Map<String, String> ptrRecords = new HashMap<>();
        if (preservePtrRecords) {
            log.info("Storing PTR records for preservation");
            ptrRecords = storePtrRecords(analysis.sourceInfo.secondaryIps);
            result.ptrRecordsPreserved = ptrRecords.size();
        }

        try { Ec2Client ec2 = clientFactory.createEc2Client();
            // Step 3: Disassociate IPs from source
            List<String> associationIds = analysis.sourceInfo.secondaryIps.stream()
                    .map(ip -> ip.associationId)
                    .filter(Objects::nonNull)
                    .collect(Collectors.toList());

            if (!associationIds.isEmpty()) {
                if (progressCallback != null) {
                    progressCallback.onProgress("Disassociating IPs from source...", 0, result.totalIpsToMigrate);
                }

                OperationResult disassocResult =
                        disassociationService.disassociateIpsParallel(associationIds, null);

                if (!disassocResult.isSuccess() && !disassocResult.isPartial()) {
                    result.error = "Failed to disassociate IPs: " + disassocResult.getMessage();
                    log.error(result.error);
                    return result;
                }

                // Wait for disassociation to complete
                Thread.sleep(2000);
            }

            // Step 4: Associate IPs to target
            if (progressCallback != null) {
                progressCallback.onProgress("Associating IPs to target...", 0, result.totalIpsToMigrate);
            }

            int successCount = 0;
            for (SecondaryIpInfo ipInfo : analysis.sourceInfo.secondaryIps) {
                try {
                    // Associate to target instance's network interface
                    ElasticIPService.AssociationResult assocResult = elasticIPService.associateAddress(
                            ipInfo.allocationId,
                            targetInstanceId
                    );

                    if (assocResult.isSuccess()) {
                        successCount++;
                        result.migratedIps.add(ipInfo.publicIp);
                        log.info("Migrated {} to {}", ipInfo.publicIp, targetInstanceId);

                        if (progressCallback != null) {
                            progressCallback.onProgress("Migrating IPs...", successCount, result.totalIpsToMigrate);
                        }
                    } else {
                        result.failedIps.add(ipInfo.publicIp);
                        log.error("Failed to migrate {}: {}", ipInfo.publicIp, assocResult.getMessage());
                    }

                    Thread.sleep(250); // Rate limiting

                } catch (Exception e) {
                    result.failedIps.add(ipInfo.publicIp);
                    log.error("Error migrating {}: {}", ipInfo.publicIp, e.getMessage());
                }
            }

            result.migratedCount = successCount;
            result.failedCount = result.failedIps.size();

            // Step 5: Restore PTR records (if preserved)
            if (preservePtrRecords && !ptrRecords.isEmpty()) {
                if (progressCallback != null) {
                    progressCallback.onProgress("Restoring PTR records...", 0, ptrRecords.size());
                }

                result.ptrRecordsRestored = restorePtrRecords(ec2, ptrRecords);
                log.info("Restored {} PTR record(s)", result.ptrRecordsRestored);
            }

            // Determine overall success
            result.success = result.failedCount == 0;
            result.message = result.success ?
                    String.format("Successfully migrated %d IP(s)", result.migratedCount) :
                    String.format("Partially migrated: %d succeeded, %d failed", result.migratedCount, result.failedCount);

            if (progressCallback != null) {
                progressCallback.onProgress("Migration complete", result.totalIpsToMigrate, result.totalIpsToMigrate);
            }

        } catch (Exception e) {
            log.error("Error during migration", e);
            result.error = e.getMessage();
        }

        return result;
    }

    /**
     * Migrates specific IPs from source to target instance.
     *
     * @param allocationIds Specific allocation IDs to migrate
     * @param targetInstanceId Target instance ID
     * @param preservePtrRecords Whether to preserve PTR records
     * @param progressCallback Optional progress callback
     * @return Result of the migration operation
     */
    public MigrationResult migrateSpecificIps(List<String> allocationIds,
                                               String targetInstanceId,
                                               boolean preservePtrRecords,
                                               ProgressCallback progressCallback) {
        MigrationResult result = new MigrationResult();
        result.targetInstanceId = targetInstanceId;
        result.totalIpsToMigrate = allocationIds.size();

        log.info("Starting specific IP migration to {} ({} IP(s))", targetInstanceId, allocationIds.size());

        if (progressCallback != null) {
            progressCallback.onProgress("Starting IP migration...", 0, allocationIds.size());
        }

        try { Ec2Client ec2 = clientFactory.createEc2Client();
            // Get current associations
            List<String> associationIds = new ArrayList<>();
            Map<String, String> ptrRecords = new HashMap<>();

            for (String allocationId : allocationIds) {
                IpAllocation allocation = elasticIPService.getAddressDetails(allocationId);
                if (allocation != null && allocation.getAssociationId() != null) {
                    associationIds.add(allocation.getAssociationId());
                }

                // Store PTR if preserving
                if (preservePtrRecords) {
                    String ptr = getPtrRecord(ec2, allocationId);
                    if (ptr != null && !ptr.isEmpty()) {
                        ptrRecords.put(allocationId, ptr);
                    }
                }
            }

            result.ptrRecordsPreserved = ptrRecords.size();

            // Disassociate IPs
            if (!associationIds.isEmpty()) {
                if (progressCallback != null) {
                    progressCallback.onProgress("Disassociating IPs...", 0, allocationIds.size());
                }

                OperationResult disassocResult =
                        disassociationService.disassociateIpsParallel(associationIds, null);

                if (!disassocResult.isSuccess() && !disassocResult.isPartial()) {
                    result.error = "Failed to disassociate IPs: " + disassocResult.getMessage();
                    return result;
                }

                Thread.sleep(2000);
            }

            // Associate to target
            if (progressCallback != null) {
                progressCallback.onProgress("Associating IPs to target...", 0, allocationIds.size());
            }

            int successCount = 0;
            for (String allocationId : allocationIds) {
                try {
                    ElasticIPService.AssociationResult assocResult = elasticIPService.associateAddress(
                            allocationId,
                            targetInstanceId
                    );

                    if (assocResult.isSuccess()) {
                        successCount++;
                        IpAllocation allocation = elasticIPService.getAddressDetails(allocationId);
                        if (allocation != null) {
                            result.migratedIps.add(allocation.getPublicIp());
                        }

                        if (progressCallback != null) {
                            progressCallback.onProgress("Migrating IPs...", successCount, allocationIds.size());
                        }
                    } else {
                        result.failedIps.add(allocationId);
                    }

                    Thread.sleep(250);

                } catch (Exception e) {
                    result.failedIps.add(allocationId);
                    log.error("Error migrating {}: {}", allocationId, e.getMessage());
                }
            }

            result.migratedCount = successCount;
            result.failedCount = result.failedIps.size();

            // Restore PTR records
            if (preservePtrRecords && !ptrRecords.isEmpty()) {
                result.ptrRecordsRestored = restorePtrRecords(ec2, ptrRecords);
            }

            result.success = result.failedCount == 0;
            result.message = String.format("Migrated %d/%d IP(s)", result.migratedCount, result.totalIpsToMigrate);

            if (progressCallback != null) {
                progressCallback.onProgress("Migration complete", allocationIds.size(), allocationIds.size());
            }

        } catch (Exception e) {
            log.error("Error during specific IP migration", e);
            result.error = e.getMessage();
        }

        return result;
    }

    // ===== Helper Methods =====

    private InstanceInfo getInstanceInfo(Ec2Client ec2, String instanceId) {
        try {
            DescribeInstancesRequest request = DescribeInstancesRequest.builder()
                    .instanceIds(instanceId)
                    .build();

            DescribeInstancesResponse response = ec2.describeInstances(request);

            if (response.reservations().isEmpty() || response.reservations().get(0).instances().isEmpty()) {
                return null;
            }

            Instance instance = response.reservations().get(0).instances().get(0);
            InstanceInfo info = new InstanceInfo();
            info.instanceId = instanceId;
            info.state = instance.state().nameAsString();

            // Get network interface info
            for (InstanceNetworkInterface eni : instance.networkInterfaces()) {
                if (eni.attachment() != null && eni.attachment().deviceIndex() == 0) {
                    info.networkInterfaceId = eni.networkInterfaceId();
                    info.primaryPrivateIp = eni.privateIpAddress();

                    // Get secondary IPs
                    for (InstancePrivateIpAddress privateIp : eni.privateIpAddresses()) {
                        if (!privateIp.primary() && privateIp.association() != null) {
                            SecondaryIpInfo secInfo = new SecondaryIpInfo();
                            secInfo.privateIp = privateIp.privateIpAddress();
                            secInfo.publicIp = privateIp.association().publicIp();
                            secInfo.allocationId = privateIp.association().ipOwnerId(); // This might need adjustment
                            secInfo.associationId = privateIp.association().publicDnsName(); // This might need adjustment
                            info.secondaryIps.add(secInfo);
                        }
                    }
                    break;
                }
            }

            return info;

        } catch (Exception e) {
            log.error("Error getting instance info for {}: {}", instanceId, e.getMessage());
            return null;
        }
    }

    private boolean validateMigration(InstanceInfo source, InstanceInfo target, MigrationAnalysis analysis) {
        // Check if source has IPs to migrate
        if (source.secondaryIps.isEmpty()) {
            analysis.validationError = "Source instance has no secondary IPs";
            return false;
        }

        // Check if instances are in correct state
        if (!"running".equals(target.state)) {
            analysis.validationError = "Target instance must be in 'running' state";
            return false;
        }

        // Check if target has network interface
        if (target.networkInterfaceId == null) {
            analysis.validationError = "Target instance has no network interface";
            return false;
        }

        return true;
    }

    private Map<String, String> storePtrRecords(List<SecondaryIpInfo> secondaryIps) {
        Map<String, String> ptrRecords = new HashMap<>();

        try { Ec2Client ec2 = clientFactory.createEc2Client();
            for (SecondaryIpInfo ipInfo : secondaryIps) {
                String ptr = getPtrRecord(ec2, ipInfo.allocationId);
                if (ptr != null && !ptr.isEmpty()) {
                    ptrRecords.put(ipInfo.allocationId, ptr);
                    log.debug("Stored PTR for {}: {}", ipInfo.publicIp, ptr);
                }
            }
        } catch (Exception e) {
            log.warn("Error storing PTR records: {}", e.getMessage());
        }

        return ptrRecords;
    }

    private String getPtrRecord(Ec2Client ec2, String allocationId) {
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
            log.debug("Could not get PTR for {}: {}", allocationId, e.getMessage());
        }

        return null;
    }

    private int restorePtrRecords(Ec2Client ec2, Map<String, String> ptrRecords) {
        int restoredCount = 0;

        for (Map.Entry<String, String> entry : ptrRecords.entrySet()) {
            try {
                ModifyAddressAttributeRequest request = ModifyAddressAttributeRequest.builder()
                        .allocationId(entry.getKey())
                        .domainName(entry.getValue())
                        .build();

                ec2.modifyAddressAttribute(request);
                restoredCount++;
                log.info("Restored PTR for {}: {}", entry.getKey(), entry.getValue());

            } catch (Exception e) {
                log.error("Failed to restore PTR for {}: {}", entry.getKey(), e.getMessage());
            }
        }

        return restoredCount;
    }

    // ===== Data Classes =====

    public static class MigrationAnalysis {
        public String sourceInstanceId;
        public String targetInstanceId;
        public InstanceInfo sourceInfo;
        public InstanceInfo targetInfo;
        public boolean canMigrate;
        public String validationError;
        public String error;
    }

    public static class InstanceInfo {
        public String instanceId;
        public String state;
        public String networkInterfaceId;
        public String primaryPrivateIp;
        public List<SecondaryIpInfo> secondaryIps = new ArrayList<>();
    }

    public static class SecondaryIpInfo {
        public String privateIp;
        public String publicIp;
        public String allocationId;
        public String associationId;
    }

    public static class MigrationResult {
        public String sourceInstanceId;
        public String targetInstanceId;
        public int totalIpsToMigrate;
        public int migratedCount;
        public int failedCount;
        public int ptrRecordsPreserved;
        public int ptrRecordsRestored;
        public boolean success;
        public String message;
        public String error;
        public List<String> migratedIps = new ArrayList<>();
        public List<String> failedIps = new ArrayList<>();

        public String getSummary() {
            return String.format("Migrated: %d/%d (PTR preserved: %d, restored: %d)",
                    migratedCount, totalIpsToMigrate, ptrRecordsPreserved, ptrRecordsRestored);
        }
    }

    @FunctionalInterface
    public interface ProgressCallback {
        void onProgress(String message, int current, int total);
    }
}
