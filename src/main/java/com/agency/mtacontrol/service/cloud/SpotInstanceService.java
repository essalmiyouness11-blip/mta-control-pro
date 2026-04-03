package com.agency.mtacontrol.service.cloud;

import com.agency.mtacontrol.model.SpotInstance;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.services.ec2.Ec2Client;
import software.amazon.awssdk.services.ec2.model.*;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Service for managing AWS EC2 Spot Instances.
 */
public class SpotInstanceService {
    private static final Logger log = LoggerFactory.getLogger(SpotInstanceService.class);

    private final Ec2Client ec2Client;

    public SpotInstanceService(Ec2Client ec2Client) {
        this.ec2Client = ec2Client;
    }

    /**
     * Describe all spot instance requests.
     */
    public List<SpotInstance> describeSpotInstanceRequests() {
        try {
            DescribeSpotInstanceRequestsResponse response = ec2Client.describeSpotInstanceRequests();

            return response.spotInstanceRequests().stream()
                    .map(this::mapToSpotInstance)
                    .collect(Collectors.toList());

        } catch (Exception e) {
            log.error("Failed to describe spot instance requests", e);
            throw new RuntimeException("Failed to list spot instances: " + AWSNetworkService.getFriendlyErrorMessage(e), e);
        }
    }

    /**
     * Request spot instances using the standard RequestSpotInstances API.
     * This is simpler than Spot Fleet and doesn't require an IAM fleet role.
     */
    public String requestSpotInstances(SpotRequestConfig config) {
        try {
            // Build launch specification
            RequestSpotLaunchSpecification.Builder launchSpec = RequestSpotLaunchSpecification.builder()
                    .imageId(config.getAmiId())
                    .instanceType(InstanceType.fromValue(config.getInstanceType()));

            // Key pair
            if (config.getKeyName() != null && !config.getKeyName().isEmpty()) {
                launchSpec.keyName(config.getKeyName());
            }

            // Placement (availability zone)
            if (config.getAvailabilityZone() != null) {
                launchSpec.placement(SpotPlacement.builder()
                        .availabilityZone(config.getAvailabilityZone())
                        .build());
            }

            // Block device mapping (storage)
            if (config.getVolumeSize() > 0) {
                EbsBlockDevice ebs = EbsBlockDevice.builder()
                        .volumeSize(config.getVolumeSize())
                        .volumeType(VolumeType.fromValue(config.getVolumeType() != null ? config.getVolumeType() : "gp3"))
                        .deleteOnTermination(config.isDeleteOnTermination())
                        .build();

                BlockDeviceMapping bdm = BlockDeviceMapping.builder()
                        .deviceName("/dev/sda1")
                        .ebs(ebs)
                        .build();

                launchSpec.blockDeviceMappings(bdm);
            }

            // Network interface (subnet + security groups + public IP)
            if (config.getSubnetId() != null) {
                InstanceNetworkInterfaceSpecification.Builder networkInterface =
                        InstanceNetworkInterfaceSpecification.builder()
                                .deviceIndex(0)
                                .subnetId(config.getSubnetId())
                                .deleteOnTermination(true);

                if (config.isAutoAssignPublicIp()) {
                    networkInterface.associatePublicIpAddress(true);
                }

                if (config.getSecurityGroupIds() != null && !config.getSecurityGroupIds().isEmpty()) {
                    networkInterface.groups(config.getSecurityGroupIds());
                }

                launchSpec.networkInterfaces(networkInterface.build());
            } else {
                // No subnet — attach security groups directly
                if (config.getSecurityGroupIds() != null && !config.getSecurityGroupIds().isEmpty()) {
                    launchSpec.securityGroupIds(config.getSecurityGroupIds());
                }
            }

            // Build the spot request
            RequestSpotInstancesRequest.Builder requestBuilder = RequestSpotInstancesRequest.builder()
                    .spotPrice(config.getMaxPrice())
                    .instanceCount(config.getInstanceCount())
                    .type(SpotInstanceType.fromValue(config.getRequestType()))
                    .launchSpecification(launchSpec.build());

            // Valid until
            if (config.getValidUntil() != null) {
                Instant validUntil = config.getValidUntil().atZone(ZoneId.systemDefault()).toInstant();
                requestBuilder.validUntil(validUntil);
            }

            // Instance interruption behavior
            if (config.getInterruptionBehavior() != null) {
                requestBuilder.instanceInterruptionBehavior(
                        InstanceInterruptionBehavior.fromValue(config.getInterruptionBehavior()));
            }

            // Submit request
            RequestSpotInstancesResponse response = ec2Client.requestSpotInstances(requestBuilder.build());

            List<String> requestIds = response.spotInstanceRequests().stream()
                    .map(SpotInstanceRequest::spotInstanceRequestId)
                    .collect(Collectors.toList());

            log.info("Spot instance request(s) created: {}", requestIds);
            return String.join(", ", requestIds);

        } catch (Exception e) {
            log.error("Failed to request spot instances", e);
            throw new RuntimeException("Failed to request spot instances: " + AWSNetworkService.getFriendlyErrorMessage(e), e);
        }
    }

    /**
     * Cancel spot fleet requests and terminate associated instances.
     */
    public void cancelSpotFleetRequests(List<String> fleetRequestIds) {
        try {
            CancelSpotFleetRequestsRequest request = CancelSpotFleetRequestsRequest.builder()
                    .spotFleetRequestIds(fleetRequestIds)
                    .terminateInstances(true)  // Terminate instances when canceling fleet
                    .build();

            ec2Client.cancelSpotFleetRequests(request);

            log.info("Cancelled {} spot fleet request(s) and terminated associated instances",
                fleetRequestIds.size());

        } catch (Exception e) {
            log.error("Failed to cancel spot fleet requests", e);
            throw new RuntimeException("Failed to cancel spot fleet requests: " + AWSNetworkService.getFriendlyErrorMessage(e), e);
        }
    }

    /**
     * Terminate spot instances.
     */
    public void terminateInstances(List<String> instanceIds) {
        try {
            TerminateInstancesRequest request = TerminateInstancesRequest.builder()
                    .instanceIds(instanceIds)
                    .build();

            ec2Client.terminateInstances(request);
            log.info("Terminated {} instances", instanceIds.size());

        } catch (Exception e) {
            log.error("Failed to terminate instances", e);
            throw new RuntimeException("Failed to terminate instances: " + AWSNetworkService.getFriendlyErrorMessage(e), e);
        }
    }

    /**
     * Get spot price history for analysis.
     */
    public List<SpotPrice> getSpotPriceHistory(String instanceType, String availabilityZone, int hours) {
        try {
            Instant startTime = Instant.now().minusSeconds(hours * 3600L);

            DescribeSpotPriceHistoryRequest.Builder requestBuilder = DescribeSpotPriceHistoryRequest.builder()
                    .startTime(startTime)
                    .productDescriptions("Linux/UNIX")
                    .maxResults(1000);

            if (instanceType != null) {
                requestBuilder.instanceTypes(InstanceType.fromValue(instanceType));
            }

            if (availabilityZone != null) {
                requestBuilder.availabilityZone(availabilityZone);
            }

            DescribeSpotPriceHistoryResponse response = ec2Client.describeSpotPriceHistory(requestBuilder.build());
            return response.spotPriceHistory();

        } catch (Exception e) {
            log.error("Failed to get spot price history", e);
            return new ArrayList<>();
        }
    }

    private SpotInstance mapToSpotInstance(software.amazon.awssdk.services.ec2.model.SpotInstanceRequest request) {
        SpotInstance spot = new SpotInstance();
        spot.setSpotInstanceRequestId(request.spotInstanceRequestId());
        spot.setInstanceId(request.instanceId());
        spot.setState(request.stateAsString());

        if (request.status() != null) {
            spot.setStatus(request.status().code());
            spot.setStatusMessage(request.status().message());
        }

        spot.setSpotPrice(request.spotPrice());
        spot.setMaxPrice(request.spotPrice()); // Actual price paid

        if (request.createTime() != null) {
            spot.setCreateTime(LocalDateTime.ofInstant(request.createTime(), ZoneId.systemDefault()));
        }

        if (request.validUntil() != null) {
            spot.setValidUntil(LocalDateTime.ofInstant(request.validUntil(), ZoneId.systemDefault()));
        }

        spot.setProductDescription(request.productDescriptionAsString());
        spot.setRequestType(request.typeAsString());

        if (request.launchSpecification() != null) {
            LaunchSpecification launch = request.launchSpecification();
            spot.setInstanceType(launch.instanceTypeAsString());
            spot.setAmiId(launch.imageId());
            spot.setSubnetId(launch.subnetId());

            if (launch.placement() != null) {
                spot.setAvailabilityZone(launch.placement().availabilityZone());
            }
        }

        if (request.instanceInterruptionBehavior() != null) {
            spot.setInterruptionBehavior(request.instanceInterruptionBehaviorAsString());
        }

        return spot;
    }

    /**
     * Configuration for spot instance request.
     */
    public static class SpotRequestConfig {
        private String instanceType;
        private String amiId;
        private String keyName;
        private String vpcId;
        private String subnetId;
        private String availabilityZone;
        private List<String> securityGroupIds;
        private boolean autoAssignPublicIp;
        private int volumeSize = 8;
        private String volumeType = "gp3";
        private boolean deleteOnTermination = true;
        private String maxPrice;
        private String requestType = "one-time";
        private String interruptionBehavior = "terminate";
        private LocalDateTime validUntil;
        private int instanceCount = 1;
        private String iamFleetRole;

        // Getters and Setters
        public String getInstanceType() { return instanceType; }
        public void setInstanceType(String instanceType) { this.instanceType = instanceType; }

        public String getAmiId() { return amiId; }
        public void setAmiId(String amiId) { this.amiId = amiId; }

        public String getKeyName() { return keyName; }
        public void setKeyName(String keyName) { this.keyName = keyName; }

        public String getVpcId() { return vpcId; }
        public void setVpcId(String vpcId) { this.vpcId = vpcId; }

        public String getSubnetId() { return subnetId; }
        public void setSubnetId(String subnetId) { this.subnetId = subnetId; }

        public String getAvailabilityZone() { return availabilityZone; }
        public void setAvailabilityZone(String availabilityZone) { this.availabilityZone = availabilityZone; }

        public List<String> getSecurityGroupIds() { return securityGroupIds; }
        public void setSecurityGroupIds(List<String> securityGroupIds) { this.securityGroupIds = securityGroupIds; }

        public boolean isAutoAssignPublicIp() { return autoAssignPublicIp; }
        public void setAutoAssignPublicIp(boolean autoAssignPublicIp) { this.autoAssignPublicIp = autoAssignPublicIp; }

        public int getVolumeSize() { return volumeSize; }
        public void setVolumeSize(int volumeSize) { this.volumeSize = volumeSize; }

        public String getVolumeType() { return volumeType; }
        public void setVolumeType(String volumeType) { this.volumeType = volumeType; }

        public boolean isDeleteOnTermination() { return deleteOnTermination; }
        public void setDeleteOnTermination(boolean deleteOnTermination) { this.deleteOnTermination = deleteOnTermination; }

        public String getMaxPrice() { return maxPrice; }
        public void setMaxPrice(String maxPrice) { this.maxPrice = maxPrice; }

        public String getRequestType() { return requestType; }
        public void setRequestType(String requestType) { this.requestType = requestType; }

        public String getInterruptionBehavior() { return interruptionBehavior; }
        public void setInterruptionBehavior(String interruptionBehavior) { this.interruptionBehavior = interruptionBehavior; }

        public LocalDateTime getValidUntil() { return validUntil; }
        public void setValidUntil(LocalDateTime validUntil) { this.validUntil = validUntil; }

        public int getInstanceCount() { return instanceCount; }
        public void setInstanceCount(int instanceCount) { this.instanceCount = instanceCount; }

        public String getIamFleetRole() { return iamFleetRole; }
        public void setIamFleetRole(String iamFleetRole) { this.iamFleetRole = iamFleetRole; }
    }
}
