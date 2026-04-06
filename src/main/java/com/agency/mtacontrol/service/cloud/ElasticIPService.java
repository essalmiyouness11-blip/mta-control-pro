package com.agency.mtacontrol.service.cloud;

import com.agency.mtacontrol.model.IpAllocation;
import com.agency.mtacontrol.service.cloud.common.OperationResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.services.ec2.Ec2Client;
import software.amazon.awssdk.services.ec2.model.*;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Service for Elastic IP operations (Allocate, Release, Associate, Disassociate).
 * Supports parallel processing for bulk operations.
 */
public class ElasticIPService {

    private static final Logger log = LoggerFactory.getLogger(ElasticIPService.class);

    // Parallel processing configuration
    private static final int MAX_CONCURRENT_OPERATIONS = 5; // Process 5 operations concurrently
    private static final long OPERATION_DELAY_MS = 200; // 200ms between operations for rate limiting

    private final AWSClientFactory clientFactory;

    public ElasticIPService(AWSClientFactory clientFactory) {
        this.clientFactory = clientFactory;
    }

    /**
     * Allocates a new Elastic IP address.
     *
     * @return Result containing the new allocation details
     */
    public AllocationResult allocateAddress() {
        try { Ec2Client ec2 = clientFactory.createEc2Client();
            AllocateAddressRequest request = AllocateAddressRequest.builder()
                    .domain(DomainType.VPC)
                    .build();

            AllocateAddressResponse response = ec2.allocateAddress(request);

            IpAllocation allocation = new IpAllocation();
            allocation.setPublicIp(response.publicIp());
            allocation.setAllocationId(response.allocationId());

            log.info("Allocated new Elastic IP: {} ({})", response.publicIp(), response.allocationId());
            return AllocationResult.success("Allocated " + response.publicIp(), allocation);

        } catch (Ec2Exception e) {
            log.error("Failed to allocate Elastic IP: {}", e.getMessage(), e);
            return AllocationResult.failure("Failed to allocate: " + e.awsErrorDetails().errorMessage());
        } catch (Exception e) {
            log.error("Unexpected error allocating Elastic IP", e);
            return AllocationResult.failure("Unexpected error: " + e.getMessage());
        }
    }

    /**
     * Releases one or more Elastic IP addresses.
     *
     * @param allocationIds List of allocation IDs to release
     * @return Result containing success status
     */
    public OperationResult releaseAddresses(List<String> allocationIds) {
        if (allocationIds == null || allocationIds.isEmpty()) {
            return OperationResult.failure("No allocation IDs specified");
        }

        StringBuilder details = new StringBuilder();
        int successCount = 0;
        int failCount = 0;

        try { Ec2Client ec2 = clientFactory.createEc2Client();
            for (String allocationId : allocationIds) {
                try {
                    ReleaseAddressRequest request = ReleaseAddressRequest.builder()
                            .allocationId(allocationId)
                            .build();

                    ec2.releaseAddress(request);
                    details.append("✓ Released ").append(allocationId).append("\n");
                    successCount++;
                    log.info("Released Elastic IP: {}", allocationId);

                } catch (Ec2Exception e) {
                    details.append("✗ ").append(allocationId).append(": ").append(e.awsErrorDetails().errorMessage()).append("\n");
                    failCount++;
                    log.error("Failed to release {}: {}", allocationId, e.getMessage());
                }
            }

            if (failCount == 0) {
                return OperationResult.success("Released " + successCount + " address(es)", details.toString());
            } else if (successCount == 0) {
                return OperationResult.failure("Failed to release all addresses\n" + details);
            } else {
                return OperationResult.partial("Released " + successCount + ", failed " + failCount, details.toString());
            }

        } catch (Exception e) {
            log.error("Unexpected error releasing addresses", e);
            return OperationResult.failure("Unexpected error: " + e.getMessage());
        }
    }

    /**
     * Associates an Elastic IP with an instance.
     *
     * @param allocationId The Elastic IP allocation ID
     * @param instanceId   The instance ID to associate with
     * @return Result containing the association ID
     */
    public AssociationResult associateAddress(String allocationId, String instanceId) {
        if (allocationId == null || allocationId.isBlank()) {
            return AssociationResult.failure("Allocation ID is required");
        }
        if (instanceId == null || instanceId.isBlank()) {
            return AssociationResult.failure("Instance ID is required");
        }

        try { Ec2Client ec2 = clientFactory.createEc2Client();
            AssociateAddressRequest request = AssociateAddressRequest.builder()
                    .allocationId(allocationId)
                    .instanceId(instanceId)
                    .allowReassociation(true)
                    .build();

            AssociateAddressResponse response = ec2.associateAddress(request);

            log.info("Associated {} with instance {} (association: {})",
                    allocationId, instanceId, response.associationId());
            return AssociationResult.success(
                    "Associated with " + instanceId,
                    response.associationId());

        } catch (Ec2Exception e) {
            log.error("Failed to associate address: {}", e.getMessage(), e);
            return AssociationResult.failure("Failed to associate: " + e.awsErrorDetails().errorMessage());
        } catch (Exception e) {
            log.error("Unexpected error associating address", e);
            return AssociationResult.failure("Unexpected error: " + e.getMessage());
        }
    }

    /**
     * Associates an Elastic IP with a network interface (for secondary IPs).
     *
     * @param allocationId       The Elastic IP allocation ID
     * @param networkInterfaceId The network interface ID
     * @param privateIp          Optional private IP to associate with
     * @return Result containing the association ID
     */
    public AssociationResult associateAddressToENI(String allocationId, String networkInterfaceId, String privateIp) {
        if (allocationId == null || allocationId.isBlank()) {
            return AssociationResult.failure("Allocation ID is required");
        }
        if (networkInterfaceId == null || networkInterfaceId.isBlank()) {
            return AssociationResult.failure("Network Interface ID is required");
        }

        try { Ec2Client ec2 = clientFactory.createEc2Client();
            AssociateAddressRequest.Builder requestBuilder = AssociateAddressRequest.builder()
                    .allocationId(allocationId)
                    .networkInterfaceId(networkInterfaceId)
                    .allowReassociation(true);

            if (privateIp != null && !privateIp.isBlank()) {
                requestBuilder.privateIpAddress(privateIp);
            }

            AssociateAddressResponse response = ec2.associateAddress(requestBuilder.build());

            log.info("Associated {} with ENI {} (association: {})",
                    allocationId, networkInterfaceId, response.associationId());
            return AssociationResult.success(
                    "Associated with " + networkInterfaceId,
                    response.associationId());

        } catch (Ec2Exception e) {
            log.error("Failed to associate address to ENI: {}", e.getMessage(), e);
            return AssociationResult.failure("Failed to associate: " + e.awsErrorDetails().errorMessage());
        } catch (Exception e) {
            log.error("Unexpected error associating address to ENI", e);
            return AssociationResult.failure("Unexpected error: " + e.getMessage());
        }
    }

    /**
     * Disassociates an Elastic IP from its current association.
     *
     * @param associationId The association ID to disassociate
     * @return Result containing success status
     */
    public OperationResult disassociateAddress(String associationId) {
        if (associationId == null || associationId.isBlank()) {
            return OperationResult.failure("Association ID is required");
        }

        try { Ec2Client ec2 = clientFactory.createEc2Client();
            DisassociateAddressRequest request = DisassociateAddressRequest.builder()
                    .associationId(associationId)
                    .build();

            ec2.disassociateAddress(request);

            log.info("Disassociated address: {}", associationId);
            return OperationResult.success("Address disassociated", "Association " + associationId + " removed");

        } catch (Ec2Exception e) {
            log.error("Failed to disassociate address: {}", e.getMessage(), e);
            return OperationResult.failure("Failed to disassociate: " + e.awsErrorDetails().errorMessage());
        } catch (Exception e) {
            log.error("Unexpected error disassociating address", e);
            return OperationResult.failure("Unexpected error: " + e.getMessage());
        }
    }

    /**
     * Gets details of a specific Elastic IP.
     *
     * @param allocationId The allocation ID
     * @return The IP allocation details or null if not found
     */
    public IpAllocation getAddressDetails(String allocationId) {
        try { Ec2Client ec2 = clientFactory.createEc2Client();
            DescribeAddressesRequest request = DescribeAddressesRequest.builder()
                    .allocationIds(allocationId)
                    .build();

            DescribeAddressesResponse response = ec2.describeAddresses(request);

            if (!response.addresses().isEmpty()) {
                Address addr = response.addresses().get(0);
                IpAllocation allocation = new IpAllocation();
                allocation.setPublicIp(addr.publicIp());
                allocation.setPrivateIp(addr.privateIpAddress());
                allocation.setAllocationId(addr.allocationId());
                allocation.setAssociationId(addr.associationId());
                allocation.setNetworkInterfaceId(addr.networkInterfaceId());
                return allocation;
            }

            return null;

        } catch (Exception e) {
            log.error("Failed to get address details for {}", allocationId, e);
            return null;
        }
    }

    // ===== Parallel Processing Methods =====

    /**
     * Releases addresses in parallel for faster processing.
     * Automatically uses parallel processing for 5+ addresses.
     *
     * @param allocationIds List of allocation IDs to release
     * @param progressCallback Optional callback for progress updates
     * @return Result containing success status
     */
    public OperationResult releaseAddressesParallel(List<String> allocationIds, ProgressCallback progressCallback) {
        if (allocationIds == null || allocationIds.isEmpty()) {
            return OperationResult.failure("No allocation IDs specified");
        }

        // For small batches, use sequential method
        if (allocationIds.size() < 5) {
            return releaseAddresses(allocationIds);
        }

        AtomicInteger successCount = new AtomicInteger(0);
        AtomicInteger failCount = new AtomicInteger(0);
        List<String> errors = new CopyOnWriteArrayList<>();
        List<String> successMessages = new CopyOnWriteArrayList<>();

        ExecutorService executor = Executors.newFixedThreadPool(MAX_CONCURRENT_OPERATIONS);
        List<Future<?>> futures = new ArrayList<>();

        try { Ec2Client ec2 = clientFactory.createEc2Client();
            for (String allocationId : allocationIds) {
                Future<?> future = executor.submit(() -> {
                    try {
                        Thread.sleep(OPERATION_DELAY_MS); // Rate limiting

                        ReleaseAddressRequest request = ReleaseAddressRequest.builder()
                                .allocationId(allocationId)
                                .build();

                        ec2.releaseAddress(request);
                        successCount.incrementAndGet();
                        successMessages.add("✓ Released " + allocationId);
                        log.info("Released Elastic IP: {}", allocationId);

                        if (progressCallback != null) {
                            int total = successCount.get() + failCount.get();
                            progressCallback.onProgress("Releasing Elastic IPs...", total, allocationIds.size());
                        }

                    } catch (Ec2Exception e) {
                        failCount.incrementAndGet();
                        String error = "✗ " + allocationId + ": " + e.awsErrorDetails().errorMessage();
                        errors.add(error);
                        log.error("Failed to release {}: {}", allocationId, e.getMessage());

                        // Retry with exponential backoff if rate limited
                        if (e.awsErrorDetails().errorCode().equals("RequestLimitExceeded")) {
                            try {
                                Thread.sleep(2000);
                                ReleaseAddressRequest request = ReleaseAddressRequest.builder()
                                        .allocationId(allocationId)
                                        .build();
                                ec2.releaseAddress(request);
                                successCount.incrementAndGet();
                                failCount.decrementAndGet();
                                successMessages.add("✓ Released " + allocationId + " (retry)");
                            } catch (Exception retryEx) {
                                log.error("Retry failed for {}", allocationId, retryEx);
                            }
                        }

                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        errors.add("Operation interrupted for " + allocationId);
                    } catch (Exception e) {
                        failCount.incrementAndGet();
                        errors.add("✗ " + allocationId + ": " + e.getMessage());
                        log.error("Unexpected error releasing {}", allocationId, e);
                    }
                });

                futures.add(future);
            }

            // Wait for all operations to complete
            for (Future<?> future : futures) {
                try {
                    future.get(30, TimeUnit.SECONDS);
                } catch (TimeoutException e) {
                    future.cancel(true);
                    errors.add("Operation timed out after 30s — IP may still be releasing in AWS. Check AWS Console.");
                    log.error("Release operation timed out after 30s. Future cancelled. This IP may need manual cleanup.", e);
                } catch (Exception e) {
                    errors.add("Operation failed: " + e.getMessage());
                    log.error("Error waiting for release operation", e);
                }
            }

        } catch (Exception e) {
            log.error("Fatal error in parallel release", e);
            return OperationResult.failure("Fatal error: " + e.getMessage());
        } finally {
            executor.shutdown();
            try {
                if (!executor.awaitTermination(10, TimeUnit.SECONDS)) {
                    executor.shutdownNow();
                }
            } catch (InterruptedException e) {
                executor.shutdownNow();
                Thread.currentThread().interrupt();
            }
        }

        // Build result
        StringBuilder details = new StringBuilder();
        successMessages.forEach(msg -> details.append(msg).append("\n"));
        errors.forEach(error -> details.append(error).append("\n"));

        if (failCount.get() == 0) {
            return OperationResult.success("Released " + successCount.get() + " address(es)", details.toString());
        } else if (successCount.get() == 0) {
            return OperationResult.failure("Failed to release all addresses\n" + details);
        } else {
            return OperationResult.partial("Released " + successCount.get() + ", failed " + failCount.get(), details.toString());
        }
    }

    /**
     * Callback interface for progress updates.
     */
    public interface ProgressCallback {
        void onProgress(String message, int current, int total);
    }

    // ===== Result Classes =====

    /**
     * Result of an allocation operation.
     */
    public static class AllocationResult {
        private final boolean success;
        private final String message;
        private final IpAllocation allocation;

        private AllocationResult(boolean success, String message, IpAllocation allocation) {
            this.success = success;
            this.message = message;
            this.allocation = allocation;
        }

        public static AllocationResult success(String message, IpAllocation allocation) {
            return new AllocationResult(true, message, allocation);
        }

        public static AllocationResult failure(String message) {
            return new AllocationResult(false, message, null);
        }

        public boolean isSuccess() { return success; }
        public String getMessage() { return message; }
        public IpAllocation getAllocation() { return allocation; }
    }

    /**
     * Result of an association operation.
     */
    public static class AssociationResult {
        private final boolean success;
        private final String message;
        private final String associationId;

        private AssociationResult(boolean success, String message, String associationId) {
            this.success = success;
            this.message = message;
            this.associationId = associationId;
        }

        public static AssociationResult success(String message, String associationId) {
            return new AssociationResult(true, message, associationId);
        }

        public static AssociationResult failure(String message) {
            return new AssociationResult(false, message, null);
        }

        public boolean isSuccess() { return success; }
        public String getMessage() { return message; }
        public String getAssociationId() { return associationId; }
    }

}
