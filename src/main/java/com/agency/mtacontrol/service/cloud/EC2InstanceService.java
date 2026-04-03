package com.agency.mtacontrol.service.cloud;

import com.agency.mtacontrol.service.cloud.common.ServerCreationConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.services.ec2.Ec2Client;
import software.amazon.awssdk.services.ec2.model.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

/**
 * Service for EC2 instance operations (Start, Stop, Reboot, Terminate).
 * Supports both sequential (AWS SDK batch) and parallel processing for large batches.
 */
public class EC2InstanceService {

    private static final Logger log = LoggerFactory.getLogger(EC2InstanceService.class);

    // Parallel processing configuration
    private static final int MAX_CONCURRENT_OPERATIONS = 5; // Process 5 instances concurrently
    private static final int BATCH_SIZE = 10; // AWS API accepts up to 50 instances per call, we use 10 for safety
    private static final long OPERATION_DELAY_MS = 200; // 200ms between operations for rate limiting

    private final AWSClientFactory clientFactory;

    public EC2InstanceService(AWSClientFactory clientFactory) {
        this.clientFactory = clientFactory;
    }

    /**
     * Launch new EC2 instances (On-Demand or Spot).
     *
     * @param config Server creation configuration with AMI, type, network, and purchase type
     * @return Result containing success status and launched instance IDs
     */
    public com.agency.mtacontrol.service.cloud.common.OperationResult launchInstances(ServerCreationConfig config) {
        try {
            config.validate();
            log.info("Launching {} {} EC2 instance(s): type={}, ami={}",
                    config.getInstanceCount(), config.getPurchaseType().getDisplayName(),
                    config.getInstanceType(), config.getImageId());

            Ec2Client ec2 = clientFactory.createEc2Client();
                RunInstancesRequest.Builder requestBuilder = RunInstancesRequest.builder()
                        .imageId(config.getImageId())
                        .instanceType(InstanceType.fromValue(config.getInstanceType()))
                        .minCount(config.getInstanceCount())
                        .maxCount(config.getInstanceCount());

                // Key pair
                if (config.getKeyPairName() != null && !config.getKeyPairName().isBlank()) {
                    requestBuilder.keyName(config.getKeyPairName());
                }

                // Security group
                if (config.getSecurityGroupId() != null && !config.getSecurityGroupId().isBlank()) {
                    requestBuilder.securityGroupIds(config.getSecurityGroupId());
                }

                // Subnet + public IP
                if (config.getSubnetId() != null && !config.getSubnetId().isBlank()) {
                    InstanceNetworkInterfaceSpecification nic = InstanceNetworkInterfaceSpecification.builder()
                            .deviceIndex(0)
                            .subnetId(config.getSubnetId())
                            .associatePublicIpAddress(config.isAssignPublicIp())
                            .groups(config.getSecurityGroupId() != null ? List.of(config.getSecurityGroupId()) : null)
                            .build();
                    requestBuilder.networkInterfaces(nic);
                    // Clear top-level SG since it's in the NIC
                    requestBuilder.securityGroupIds((List<String>) null);
                }

                // IAM instance profile
                if (config.getIamInstanceProfile() != null && !config.getIamInstanceProfile().isBlank()) {
                    requestBuilder.iamInstanceProfile(
                            IamInstanceProfileSpecification.builder()
                                    .name(config.getIamInstanceProfile())
                                    .build());
                }

                // Storage
                BlockDeviceMapping rootVolume = BlockDeviceMapping.builder()
                        .deviceName("/dev/sda1")
                        .ebs(EbsBlockDevice.builder()
                                .volumeSize(config.getRootVolumeSizeGb())
                                .volumeType(VolumeType.fromValue(config.getRootVolumeType()))
                                .deleteOnTermination(true)
                                .build())
                        .build();
                requestBuilder.blockDeviceMappings(rootVolume);

                // Spot instance market options
                if (config.getPurchaseType() == ServerCreationConfig.PurchaseType.SPOT) {
                    SpotMarketOptions.Builder spotBuilder = SpotMarketOptions.builder()
                            .spotInstanceType(SpotInstanceType.ONE_TIME);
                    if (config.getSpotMaxPrice() != null && !config.getSpotMaxPrice().isBlank()) {
                        spotBuilder.maxPrice(config.getSpotMaxPrice());
                    }
                    requestBuilder.instanceMarketOptions(
                            InstanceMarketOptionsRequest.builder()
                                    .marketType(MarketType.SPOT)
                                    .spotOptions(spotBuilder.build())
                                    .build());
                }

                // Tags (Name + custom)
                List<Tag> tags = new ArrayList<>();
                if (config.getName() != null && !config.getName().isBlank()) {
                    tags.add(Tag.builder().key("Name").value(config.getName()).build());
                }
                if (config.getTags() != null) {
                    for (Map.Entry<String, String> entry : config.getTags().entrySet()) {
                        tags.add(Tag.builder().key(entry.getKey()).value(entry.getValue()).build());
                    }
                }
                if (!tags.isEmpty()) {
                    requestBuilder.tagSpecifications(
                            TagSpecification.builder()
                                    .resourceType(ResourceType.INSTANCE)
                                    .tags(tags)
                                    .build());
                }

                RunInstancesResponse response = ec2.runInstances(requestBuilder.build());
                List<String> launchedIds = response.instances().stream()
                        .map(Instance::instanceId)
                        .collect(Collectors.toList());

                String msg = "Launched " + launchedIds.size() + " " +
                        config.getPurchaseType().getDisplayName() + " instance(s): " +
                        String.join(", ", launchedIds);
                log.info(msg);
                return com.agency.mtacontrol.service.cloud.common.OperationResult.success(
                        msg, launchedIds.isEmpty() ? null : launchedIds.get(0));
        } catch (IllegalArgumentException e) {
            log.error("Invalid launch config", e);
            return com.agency.mtacontrol.service.cloud.common.OperationResult.failure(
                    "Invalid configuration: " + e.getMessage());
        } catch (Ec2Exception e) {
            log.error("EC2 launch failed: {}", e.getMessage(), e);
            return com.agency.mtacontrol.service.cloud.common.OperationResult.failure(
                    "EC2 error: " + e.getMessage(), e);
        } catch (Exception e) {
            log.error("Failed to launch instances", e);
            return com.agency.mtacontrol.service.cloud.common.OperationResult.failure(
                    "Launch failed: " + e.getMessage(), e);
        }
    }

    /**
     * Starts one or more stopped instances.
     *
     * @param instanceIds List of instance IDs to start
     * @return Result containing success status and details
     */
    public OperationResult startInstances(List<String> instanceIds) {
        if (instanceIds == null || instanceIds.isEmpty()) {
            return OperationResult.failure("No instances specified");
        }

        try { Ec2Client ec2 = clientFactory.createEc2Client();
            StartInstancesRequest request = StartInstancesRequest.builder()
                    .instanceIds(instanceIds)
                    .build();

            StartInstancesResponse response = ec2.startInstances(request);

            StringBuilder details = new StringBuilder();
            for (InstanceStateChange change : response.startingInstances()) {
                details.append(String.format("%s: %s -> %s\n",
                        change.instanceId(),
                        change.previousState().nameAsString(),
                        change.currentState().nameAsString()));
            }

            log.info("Started instances: {}", instanceIds);
            return OperationResult.success("Instances starting", details.toString());

        } catch (Ec2Exception e) {
            log.error("Failed to start instances: {}", e.getMessage(), e);
            return OperationResult.failure("Failed to start instances: " + e.awsErrorDetails().errorMessage());
        } catch (Exception e) {
            log.error("Unexpected error starting instances", e);
            return OperationResult.failure("Unexpected error: " + e.getMessage());
        }
    }

    /**
     * Stops one or more running instances.
     *
     * @param instanceIds List of instance IDs to stop
     * @param force       Force stop (like pulling the power plug)
     * @return Result containing success status and details
     */
    public OperationResult stopInstances(List<String> instanceIds, boolean force) {
        if (instanceIds == null || instanceIds.isEmpty()) {
            return OperationResult.failure("No instances specified");
        }

        try { Ec2Client ec2 = clientFactory.createEc2Client();
            StopInstancesRequest request = StopInstancesRequest.builder()
                    .instanceIds(instanceIds)
                    .force(force)
                    .build();

            StopInstancesResponse response = ec2.stopInstances(request);

            StringBuilder details = new StringBuilder();
            for (InstanceStateChange change : response.stoppingInstances()) {
                details.append(String.format("%s: %s -> %s\n",
                        change.instanceId(),
                        change.previousState().nameAsString(),
                        change.currentState().nameAsString()));
            }

            log.info("Stopped instances: {} (force={})", instanceIds, force);
            return OperationResult.success("Instances stopping", details.toString());

        } catch (Ec2Exception e) {
            log.error("Failed to stop instances: {}", e.getMessage(), e);
            return OperationResult.failure("Failed to stop instances: " + e.awsErrorDetails().errorMessage());
        } catch (Exception e) {
            log.error("Unexpected error stopping instances", e);
            return OperationResult.failure("Unexpected error: " + e.getMessage());
        }
    }

    /**
     * Reboots one or more instances.
     *
     * @param instanceIds List of instance IDs to reboot
     * @return Result containing success status and details
     */
    public OperationResult rebootInstances(List<String> instanceIds) {
        if (instanceIds == null || instanceIds.isEmpty()) {
            return OperationResult.failure("No instances specified");
        }

        try { Ec2Client ec2 = clientFactory.createEc2Client();
            RebootInstancesRequest request = RebootInstancesRequest.builder()
                    .instanceIds(instanceIds)
                    .build();

            ec2.rebootInstances(request);

            log.info("Rebooted instances: {}", instanceIds);
            return OperationResult.success("Reboot initiated",
                    "Reboot command sent to: " + String.join(", ", instanceIds));

        } catch (Ec2Exception e) {
            log.error("Failed to reboot instances: {}", e.getMessage(), e);
            return OperationResult.failure("Failed to reboot instances: " + e.awsErrorDetails().errorMessage());
        } catch (Exception e) {
            log.error("Unexpected error rebooting instances", e);
            return OperationResult.failure("Unexpected error: " + e.getMessage());
        }
    }

    /**
     * Terminates one or more instances (DESTRUCTIVE - cannot be undone).
     *
     * @param instanceIds List of instance IDs to terminate
     * @return Result containing success status and details
     */
    public OperationResult terminateInstances(List<String> instanceIds) {
        if (instanceIds == null || instanceIds.isEmpty()) {
            return OperationResult.failure("No instances specified");
        }

        try { Ec2Client ec2 = clientFactory.createEc2Client();
            TerminateInstancesRequest request = TerminateInstancesRequest.builder()
                    .instanceIds(instanceIds)
                    .build();

            TerminateInstancesResponse response = ec2.terminateInstances(request);

            StringBuilder details = new StringBuilder();
            for (InstanceStateChange change : response.terminatingInstances()) {
                details.append(String.format("%s: %s -> %s\n",
                        change.instanceId(),
                        change.previousState().nameAsString(),
                        change.currentState().nameAsString()));
            }

            log.warn("TERMINATED instances: {}", instanceIds);
            return OperationResult.success("Instances terminating", details.toString());

        } catch (Ec2Exception e) {
            log.error("Failed to terminate instances: {}", e.getMessage(), e);
            return OperationResult.failure("Failed to terminate instances: " + e.awsErrorDetails().errorMessage());
        } catch (Exception e) {
            log.error("Unexpected error terminating instances", e);
            return OperationResult.failure("Unexpected error: " + e.getMessage());
        }
    }

    /**
     * Gets the current state of an instance.
     *
     * @param instanceId The instance ID
     * @return The instance state or null if not found
     */
    public InstanceStateName getInstanceState(String instanceId) {
        try { Ec2Client ec2 = clientFactory.createEc2Client();
            DescribeInstancesRequest request = DescribeInstancesRequest.builder()
                    .instanceIds(instanceId)
                    .build();

            DescribeInstancesResponse response = ec2.describeInstances(request);

            for (Reservation reservation : response.reservations()) {
                for (Instance instance : reservation.instances()) {
                    if (instance.instanceId().equals(instanceId)) {
                        return instance.state().name();
                    }
                }
            }

            return null;

        } catch (Exception e) {
            log.error("Failed to get instance state for {}", instanceId, e);
            return null;
        }
    }

    // ===== Parallel Processing Methods =====

    /**
     * Starts instances in parallel batches for faster processing.
     * Automatically uses parallel processing for 10+ instances.
     *
     * @param instanceIds List of instance IDs to start
     * @param progressCallback Optional callback for progress updates
     * @return Result containing success status and details
     */
    public OperationResult startInstancesParallel(List<String> instanceIds, ProgressCallback progressCallback) {
        if (instanceIds == null || instanceIds.isEmpty()) {
            return OperationResult.failure("No instances specified");
        }

        // For small batches, use regular method
        if (instanceIds.size() < BATCH_SIZE) {
            return startInstances(instanceIds);
        }

        return executeParallelOperation(instanceIds, "Start", progressCallback,
                (ec2, batch) -> {
                    StartInstancesRequest request = StartInstancesRequest.builder()
                            .instanceIds(batch)
                            .build();
                    StartInstancesResponse response = ec2.startInstances(request);
                    return response.startingInstances().size();
                });
    }

    /**
     * Stops instances in parallel batches for faster processing.
     *
     * @param instanceIds List of instance IDs to stop
     * @param force Force stop (like pulling the power plug)
     * @param progressCallback Optional callback for progress updates
     * @return Result containing success status and details
     */
    public OperationResult stopInstancesParallel(List<String> instanceIds, boolean force, ProgressCallback progressCallback) {
        if (instanceIds == null || instanceIds.isEmpty()) {
            return OperationResult.failure("No instances specified");
        }

        if (instanceIds.size() < BATCH_SIZE) {
            return stopInstances(instanceIds, force);
        }

        return executeParallelOperation(instanceIds, "Stop", progressCallback,
                (ec2, batch) -> {
                    StopInstancesRequest request = StopInstancesRequest.builder()
                            .instanceIds(batch)
                            .force(force)
                            .build();
                    StopInstancesResponse response = ec2.stopInstances(request);
                    return response.stoppingInstances().size();
                });
    }

    /**
     * Reboots instances in parallel batches for faster processing.
     *
     * @param instanceIds List of instance IDs to reboot
     * @param progressCallback Optional callback for progress updates
     * @return Result containing success status and details
     */
    public OperationResult rebootInstancesParallel(List<String> instanceIds, ProgressCallback progressCallback) {
        if (instanceIds == null || instanceIds.isEmpty()) {
            return OperationResult.failure("No instances specified");
        }

        if (instanceIds.size() < BATCH_SIZE) {
            return rebootInstances(instanceIds);
        }

        return executeParallelOperation(instanceIds, "Reboot", progressCallback,
                (ec2, batch) -> {
                    RebootInstancesRequest request = RebootInstancesRequest.builder()
                            .instanceIds(batch)
                            .build();
                    ec2.rebootInstances(request);
                    return batch.size();
                });
    }

    /**
     * Terminates instances in parallel batches for faster processing.
     *
     * @param instanceIds List of instance IDs to terminate
     * @param progressCallback Optional callback for progress updates
     * @return Result containing success status and details
     */
    public OperationResult terminateInstancesParallel(List<String> instanceIds, ProgressCallback progressCallback) {
        if (instanceIds == null || instanceIds.isEmpty()) {
            return OperationResult.failure("No instances specified");
        }

        if (instanceIds.size() < BATCH_SIZE) {
            return terminateInstances(instanceIds);
        }

        return executeParallelOperation(instanceIds, "Terminate", progressCallback,
                (ec2, batch) -> {
                    TerminateInstancesRequest request = TerminateInstancesRequest.builder()
                            .instanceIds(batch)
                            .build();
                    TerminateInstancesResponse response = ec2.terminateInstances(request);
                    return response.terminatingInstances().size();
                });
    }

    /**
     * Core parallel execution engine for instance operations.
     */
    private OperationResult executeParallelOperation(
            List<String> instanceIds,
            String operationName,
            ProgressCallback progressCallback,
            InstanceOperation operation) {

        AtomicInteger successCount = new AtomicInteger(0);
        AtomicInteger failCount = new AtomicInteger(0);
        List<String> errors = new CopyOnWriteArrayList<>();

        ExecutorService executor = Executors.newFixedThreadPool(MAX_CONCURRENT_OPERATIONS);
        List<Future<?>> futures = new ArrayList<>();

        try { Ec2Client ec2 = clientFactory.createEc2Client();
            // Split into batches
            for (int i = 0; i < instanceIds.size(); i += BATCH_SIZE) {
                final int batchStart = i;
                final int batchEnd = Math.min(i + BATCH_SIZE, instanceIds.size());
                List<String> batch = instanceIds.subList(batchStart, batchEnd);

                Future<?> future = executor.submit(() -> {
                    try {
                        Thread.sleep(OPERATION_DELAY_MS); // Rate limiting
                        int processed = operation.execute(ec2, batch);
                        successCount.addAndGet(processed);

                        if (progressCallback != null) {
                            int total = successCount.get() + failCount.get();
                            progressCallback.onProgress(operationName + "ing instances...",
                                    total, instanceIds.size());
                        }

                        log.info("{} batch of {} instances successful", operationName, batch.size());

                    } catch (Ec2Exception e) {
                        failCount.addAndGet(batch.size());
                        String error = operationName + " failed for batch: " + e.awsErrorDetails().errorMessage();
                        errors.add(error);
                        log.error(error, e);

                        // Retry with exponential backoff if rate limited
                        if (e.awsErrorDetails().errorCode().equals("RequestLimitExceeded")) {
                            int maxRetries = 3;
                            for (int retry = 1; retry <= maxRetries; retry++) {
                                try {
                                    long backoffMs = (long) Math.pow(2, retry) * 1000; // 2s, 4s, 8s
                                    log.info("Rate limited, retrying batch in {}ms (attempt {}/{})", backoffMs, retry, maxRetries);
                                    Thread.sleep(backoffMs);
                                    int processed = operation.execute(ec2, batch);
                                    successCount.addAndGet(processed);
                                    failCount.addAndGet(-batch.size()); // Adjust fail count
                                    break; // Success, stop retrying
                                } catch (Ec2Exception retryEc2Ex) {
                                    if (retry == maxRetries || !retryEc2Ex.awsErrorDetails().errorCode().equals("RequestLimitExceeded")) {
                                        log.error("Retry {} failed for batch: {}", retry, retryEc2Ex.getMessage());
                                        break;
                                    }
                                } catch (Exception retryEx) {
                                    log.error("Retry {} failed for batch", retry, retryEx);
                                    break;
                                }
                            }
                        }

                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        errors.add("Operation interrupted");
                    } catch (Exception e) {
                        failCount.addAndGet(batch.size());
                        errors.add(operationName + " failed: " + e.getMessage());
                        log.error("Unexpected error in batch operation", e);
                    }
                });

                futures.add(future);
            }

            // Wait for all operations to complete
            for (Future<?> future : futures) {
                try {
                    future.get(60, TimeUnit.SECONDS); // 60s timeout per batch
                } catch (TimeoutException e) {
                    future.cancel(true);
                    errors.add("Operation timed out");
                    log.error("Operation timed out", e);
                } catch (Exception e) {
                    errors.add("Operation failed: " + e.getMessage());
                    log.error("Error waiting for operation", e);
                }
            }

        } catch (Exception e) {
            log.error("Fatal error in parallel operation", e);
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
        String details = String.format("Processed: %d successful, %d failed\n",
                successCount.get(), failCount.get());
        if (!errors.isEmpty()) {
            details += "Errors:\n" + String.join("\n", errors);
        }

        if (failCount.get() == 0) {
            return OperationResult.success(operationName + " completed for " + successCount.get() + " instances", details);
        } else if (successCount.get() == 0) {
            return OperationResult.failure(operationName + " failed for all instances\n" + details);
        } else {
            return OperationResult.partial(
                    operationName + " partially completed: " + successCount.get() + " succeeded, " + failCount.get() + " failed",
                    details);
        }
    }

    /**
     * Functional interface for instance operations.
     */
    @FunctionalInterface
    private interface InstanceOperation {
        int execute(Ec2Client ec2, List<String> batch) throws Ec2Exception;
    }

    /**
     * Callback interface for progress updates.
     */
    public interface ProgressCallback {
        void onProgress(String message, int current, int total);
    }

    /**
     * Result of an EC2 operation.
     */
    public static class OperationResult {
        private final boolean success;
        private final boolean partial;
        private final String message;
        private final String details;

        private OperationResult(boolean success, boolean partial, String message, String details) {
            this.success = success;
            this.partial = partial;
            this.message = message;
            this.details = details;
        }

        public static OperationResult success(String message, String details) {
            return new OperationResult(true, false, message, details);
        }

        public static OperationResult partial(String message, String details) {
            return new OperationResult(false, true, message, details);
        }

        public static OperationResult failure(String message) {
            return new OperationResult(false, false, message, null);
        }

        public boolean isSuccess() {
            return success;
        }

        public boolean isPartial() {
            return partial;
        }

        public String getMessage() {
            return message;
        }

        public String getDetails() {
            return details;
        }
    }

    /**
     * Describe available AMIs (Amazon Machine Images).
     * Returns both public and private AMIs owned by the account.
     */
    /**
     * Describe AMIs owned by the current account (My AMIs).
     */
    public List<Image> describeMyAMIs() {
        try { Ec2Client ec2 = clientFactory.createEc2Client();
            DescribeImagesRequest request = DescribeImagesRequest.builder()
                    .owners("self")
                    .build();
            DescribeImagesResponse response = ec2.describeImages(request);
            log.info("Found {} own AMIs", response.images().size());
            return sortImagesByDate(response.images());
        } catch (Exception e) {
            log.error("Failed to describe own AMIs", e);
            throw new RuntimeException("Failed to list own AMIs: " + AWSNetworkService.getFriendlyErrorMessage(e), e);
        }
    }

    /**
     * Describe Quick Start AMIs (Amazon official, Ubuntu, Debian).
     */
    public List<Image> describeQuickStartAMIs() {
        try { Ec2Client ec2 = clientFactory.createEc2Client();
            DescribeImagesRequest request = DescribeImagesRequest.builder()
                    .owners("amazon", "099720109477", "136693071363") // Amazon + Canonical (Ubuntu) + Debian
                    .filters(
                            Filter.builder().name("state").values("available").build(),
                            Filter.builder().name("architecture").values("x86_64").build(),
                            Filter.builder().name("root-device-type").values("ebs").build(),
                            Filter.builder().name("virtualization-type").values("hvm").build(),
                            Filter.builder().name("name").values(
                                    "ubuntu/images/hvm-ssd/ubuntu-*-22.04-amd64-server-*",
                                    "ubuntu/images/hvm-ssd-gp3/ubuntu-*-24.04-amd64-server-*",
                                    "al2023-ami-2023*-x86_64",
                                    "amzn2-ami-hvm-*-x86_64-gp2",
                                    "debian-12-amd64-*",
                                    "debian-11-amd64-*"
                            ).build()
                    )
                    .build();
            DescribeImagesResponse response = ec2.describeImages(request);
            log.info("Found {} quick start AMIs", response.images().size());
            return sortImagesByDate(response.images());
        } catch (Exception e) {
            log.error("Failed to describe quick start AMIs", e);
            throw new RuntimeException("Failed to list quick start AMIs: " + AWSNetworkService.getFriendlyErrorMessage(e), e);
        }
    }

    /**
     * Search community AMIs by name pattern.
     */
    public List<Image> searchCommunityAMIs(String searchTerm) {
        try { Ec2Client ec2 = clientFactory.createEc2Client();
            DescribeImagesRequest request = DescribeImagesRequest.builder()
                    .executableUsers("all")
                    .filters(
                            Filter.builder().name("state").values("available").build(),
                            Filter.builder().name("architecture").values("x86_64").build(),
                            Filter.builder().name("root-device-type").values("ebs").build(),
                            Filter.builder().name("virtualization-type").values("hvm").build(),
                            Filter.builder().name("name").values("*" + searchTerm + "*").build()
                    )
                    .build();
            DescribeImagesResponse response = ec2.describeImages(request);
            List<Image> results = sortImagesByDate(response.images());
            // Limit to 100 results
            if (results.size() > 100) {
                results = results.subList(0, 100);
            }
            log.info("Found {} community AMIs for '{}'", results.size(), searchTerm);
            return results;
        } catch (Exception e) {
            log.error("Failed to search community AMIs", e);
            throw new RuntimeException("Failed to search community AMIs: " + AWSNetworkService.getFriendlyErrorMessage(e), e);
        }
    }

    /**
     * Describe a specific AMI by ID.
     */
    public Image describeAMI(String amiId) {
        try { Ec2Client ec2 = clientFactory.createEc2Client();
            DescribeImagesRequest request = DescribeImagesRequest.builder()
                    .imageIds(amiId)
                    .build();
            DescribeImagesResponse response = ec2.describeImages(request);
            if (response.images().isEmpty()) {
                throw new RuntimeException("AMI not found: " + amiId);
            }
            return response.images().get(0);
        } catch (Exception e) {
            log.error("Failed to describe AMI: {}", amiId, e);
            throw new RuntimeException("Failed to describe AMI: " + AWSNetworkService.getFriendlyErrorMessage(e), e);
        }
    }

    private List<Image> sortImagesByDate(List<Image> images) {
        List<Image> sorted = new java.util.ArrayList<>(images);
        sorted.sort((a, b) -> {
            String dateA = a.creationDate() != null ? a.creationDate() : "";
            String dateB = b.creationDate() != null ? b.creationDate() : "";
            return dateB.compareTo(dateA);
        });
        return sorted;
    }

    /**
     * Describe VPCs in the account.
     */
    public List<Vpc> describeVPCs() {
        try { Ec2Client ec2 = clientFactory.createEc2Client();
            DescribeVpcsResponse response = ec2.describeVpcs();
            log.info("Found {} VPCs", response.vpcs().size());
            return response.vpcs();
        } catch (Exception e) {
            log.error("Failed to describe VPCs", e);
            throw new RuntimeException("Failed to list VPCs: " + AWSNetworkService.getFriendlyErrorMessage(e), e);
        }
    }

    /**
     * Describe subnets in a VPC or all subnets.
     */
    public List<Subnet> describeSubnets(String vpcId) {
        try { Ec2Client ec2 = clientFactory.createEc2Client();
            DescribeSubnetsRequest.Builder requestBuilder = DescribeSubnetsRequest.builder();
            if (vpcId != null) {
                requestBuilder.filters(Filter.builder()
                        .name("vpc-id")
                        .values(vpcId)
                        .build());
            }

            DescribeSubnetsResponse response = ec2.describeSubnets(requestBuilder.build());
            log.info("Found {} subnets", response.subnets().size());
            return response.subnets();
        } catch (Exception e) {
            log.error("Failed to describe subnets", e);
            throw new RuntimeException("Failed to list subnets: " + AWSNetworkService.getFriendlyErrorMessage(e), e);
        }
    }

    /**
     * Describe security groups in a VPC or all security groups.
     */
    public List<SecurityGroup> describeSecurityGroups(String vpcId) {
        try { Ec2Client ec2 = clientFactory.createEc2Client();
            DescribeSecurityGroupsRequest.Builder requestBuilder = DescribeSecurityGroupsRequest.builder();
            if (vpcId != null) {
                requestBuilder.filters(Filter.builder()
                        .name("vpc-id")
                        .values(vpcId)
                        .build());
            }

            DescribeSecurityGroupsResponse response = ec2.describeSecurityGroups(requestBuilder.build());
            log.info("Found {} security groups", response.securityGroups().size());
            return response.securityGroups();
        } catch (Exception e) {
            log.error("Failed to describe security groups", e);
            throw new RuntimeException("Failed to list security groups: " + AWSNetworkService.getFriendlyErrorMessage(e), e);
        }
    }

    /**
     * Describe key pairs.
     */
    public List<KeyPairInfo> describeKeyPairs() {
        try { Ec2Client ec2 = clientFactory.createEc2Client();
            DescribeKeyPairsResponse response = ec2.describeKeyPairs();
            log.info("Found {} key pairs", response.keyPairs().size());
            return response.keyPairs();
        } catch (Exception e) {
            log.error("Failed to describe key pairs", e);
            throw new RuntimeException("Failed to list key pairs: " + AWSNetworkService.getFriendlyErrorMessage(e), e);
        }
    }

    /**
     * Describe availability zones in the current region.
     */
    public List<AvailabilityZone> describeAvailabilityZones() {
        try { Ec2Client ec2 = clientFactory.createEc2Client();
            DescribeAvailabilityZonesRequest request = DescribeAvailabilityZonesRequest.builder()
                    .filters(Filter.builder().name("state").values("available").build())
                    .build();
            DescribeAvailabilityZonesResponse response = ec2.describeAvailabilityZones(request);
            log.info("Found {} availability zones", response.availabilityZones().size());
            return response.availabilityZones();
        } catch (Exception e) {
            log.error("Failed to describe availability zones", e);
            throw new RuntimeException("Failed to list availability zones: " + AWSNetworkService.getFriendlyErrorMessage(e), e);
        }
    }
}
