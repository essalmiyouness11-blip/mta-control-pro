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

    /**
     * Whitelist of instance types operators are allowed to request via
     * Spot Fleet. Constraint comes from product policy: keep cost predictable
     * and stop accidental mxlarge/24xlarge requests. Validation runs both
     * client-side (combo box) and here in the service so an admin script
     * or future REST surface can't bypass the UI.
     */
    public static final java.util.Set<String> ALLOWED_INSTANCE_TYPES = java.util.Set.of(
            "t2.micro", "t2.small", "t2.medium",
            "t3.micro", "t3.small", "t3.medium"
    );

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
     * Describe all spot fleet requests in the region. Each fleet is mapped to a
     * {@link SpotInstance} row so the table can render fleets and standalone
     * requests in a single unified view (matching the AWS Console "Spot Requests" page).
     *
     * The {@code instanceId} field on a fleet row is set to {@code "(fleet)"} as a
     * placeholder — fleets don't have a single instance, but rather many child
     * {@code sir-} requests. Capacity (e.g. {@code "1 of 2"}) goes in {@code statusMessage}.
     */
    public List<SpotInstance> describeSpotFleetRequests() {
        try {
            DescribeSpotFleetRequestsResponse response = ec2Client.describeSpotFleetRequests();
            return response.spotFleetRequestConfigs().stream()
                    .map(this::mapFleetToSpotInstance)
                    .collect(Collectors.toList());
        } catch (Exception e) {
            log.error("Failed to describe spot fleet requests", e);
            // Don't throw — fleets are an optional layer; return empty so the
            // standalone-request listing still works if fleet describe fails
            // (e.g. IAM is missing the spot-fleet read permission).
            return new ArrayList<>();
        }
    }

    /**
     * Unified listing combining fleets ({@code sfr-}) and standalone instance
     * requests ({@code sir-}), mirroring the AWS Console's "Spot Requests" page.
     * Fleets sort first (parents before children).
     */
    public List<SpotInstance> describeAllSpotRequests() {
        List<SpotInstance> fleets = describeSpotFleetRequests();
        List<SpotInstance> instances = describeSpotInstanceRequests();
        List<SpotInstance> combined = new ArrayList<>(fleets.size() + instances.size());
        combined.addAll(fleets);
        combined.addAll(instances);
        return combined;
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
     * Request a Spot Fleet — the multi-instance, AZ-distributed Spot API.
     * Unlike {@link #requestSpotInstances} this requires an IAM fleet role
     * (Spot Fleet calls EC2 on the user's behalf via {@code PassRole}). The
     * caller supplies the role ARN on the config; if missing we fall back to
     * the conventional {@code aws-ec2-spot-fleet-tagging-role} name and let
     * AWS surface a clear error if the role doesn't exist.
     *
     * <p>Validation:
     * <ul>
     *   <li>Instance type must be in {@link #ALLOWED_INSTANCE_TYPES}.
     *       Rejected here (not at the dialog) so future callers (CLI, REST)
     *       can't bypass the constraint.</li>
     *   <li>iamFleetRole must be set — fleet creation will fail
     *       cryptically without it.</li>
     * </ul>
     *
     * @param config request data; subnet/SG/AMI etc. are reused from the
     *               existing single-request flow
     * @param createdByUsername the application user requesting this fleet,
     *                          stamped as a tag on the fleet for audit
     * @return the SpotFleetRequestId from AWS
     */
    public String requestSpotFleet(SpotRequestConfig config, String createdByUsername) {
        // Validate type whitelist
        String type = config.getInstanceType();
        if (type == null || !ALLOWED_INSTANCE_TYPES.contains(type)) {
            throw new IllegalArgumentException(
                    "Instance type '" + type + "' is not allowed. Allowed: "
                  + String.join(", ", ALLOWED_INSTANCE_TYPES));
        }
        if (config.getAmiId() == null || config.getAmiId().isBlank()) {
            throw new IllegalArgumentException("AMI ID is required");
        }

        try {
            // Build the per-launch spec — SpotFleetLaunchSpecification mirrors
            // RequestSpotLaunchSpecification but lives under SpotFleet APIs.
            SpotFleetLaunchSpecification.Builder launchSpec = SpotFleetLaunchSpecification.builder()
                    .imageId(config.getAmiId())
                    .instanceType(InstanceType.fromValue(type));

            if (config.getKeyName() != null && !config.getKeyName().isEmpty()) {
                launchSpec.keyName(config.getKeyName());
            }

            if (config.getAvailabilityZone() != null) {
                launchSpec.placement(SpotPlacement.builder()
                        .availabilityZone(config.getAvailabilityZone())
                        .build());
            }

            if (config.getVolumeSize() > 0) {
                EbsBlockDevice ebs = EbsBlockDevice.builder()
                        .volumeSize(config.getVolumeSize())
                        .volumeType(VolumeType.fromValue(config.getVolumeType() != null ? config.getVolumeType() : "gp3"))
                        .deleteOnTermination(config.isDeleteOnTermination())
                        .build();
                launchSpec.blockDeviceMappings(BlockDeviceMapping.builder()
                        .deviceName("/dev/sda1")
                        .ebs(ebs)
                        .build());
            }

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
                if (config.getSecondaryPrivateIpCount() > 0) {
                    networkInterface.secondaryPrivateIpAddressCount(config.getSecondaryPrivateIpCount());
                }
                launchSpec.networkInterfaces(networkInterface.build());
            } else if (config.getSecurityGroupIds() != null && !config.getSecurityGroupIds().isEmpty()) {
                launchSpec.securityGroups(config.getSecurityGroupIds().stream()
                        .map(id -> GroupIdentifier.builder().groupId(id).build())
                        .collect(Collectors.toList()));
            }

            // Tag instances with the application user who requested the
            // fleet — audit trail for "who created sir-xxx".
            if (createdByUsername != null && !createdByUsername.isBlank()) {
                launchSpec.tagSpecifications(SpotFleetTagSpecification.builder()
                        .resourceType(ResourceType.INSTANCE)
                        .tags(
                                software.amazon.awssdk.services.ec2.model.Tag.builder()
                                        .key("mta-control-center:createdBy").value(createdByUsername).build(),
                                software.amazon.awssdk.services.ec2.model.Tag.builder()
                                        .key("mta-control-center:createdAt")
                                        .value(java.time.Instant.now().toString()).build()
                        )
                        .build());
            }

            // Build the fleet request config
            String iamFleetRole = config.getIamFleetRole();
            if (iamFleetRole == null || iamFleetRole.isBlank()) {
                throw new IllegalArgumentException(
                        "Spot Fleet IAM role ARN is required. Default is "
                      + "arn:aws:iam::<ACCOUNT_ID>:role/aws-ec2-spot-fleet-tagging-role");
            }

            SpotFleetRequestConfigData.Builder fleetConfig = SpotFleetRequestConfigData.builder()
                    .iamFleetRole(iamFleetRole)
                    .targetCapacity(config.getInstanceCount())
                    .spotPrice(config.getMaxPrice())
                    .launchSpecifications(launchSpec.build())
                    .terminateInstancesWithExpiration(true)
                    // MAINTAIN keeps the fleet at target capacity if instances
                    // are interrupted; REQUEST is one-shot. Map from the
                    // existing one-time/persistent toggle.
                    .type("persistent".equalsIgnoreCase(config.getRequestType())
                            ? FleetType.MAINTAIN : FleetType.REQUEST)
                    // Lowest-price across the AZs/types — predictable cost.
                    .allocationStrategy(AllocationStrategy.LOWEST_PRICE);

            if (config.getValidUntil() != null) {
                Instant validUntil = config.getValidUntil().atZone(ZoneId.systemDefault()).toInstant();
                fleetConfig.validUntil(validUntil);
            }
            if (config.getInterruptionBehavior() != null) {
                fleetConfig.instanceInterruptionBehavior(
                        InstanceInterruptionBehavior.fromValue(config.getInterruptionBehavior()));
            }

            RequestSpotFleetResponse response = ec2Client.requestSpotFleet(
                    RequestSpotFleetRequest.builder()
                            .spotFleetRequestConfig(fleetConfig.build())
                            .build());

            String fleetId = response.spotFleetRequestId();
            log.info("Spot Fleet request created: {} (by '{}', type={}, count={})",
                    fleetId, createdByUsername, type, config.getInstanceCount());
            return fleetId;

        } catch (IllegalArgumentException ie) {
            throw ie; // surfaced verbatim — these are user-fixable validation errors
        } catch (Exception e) {
            log.error("Failed to request spot fleet", e);
            throw new RuntimeException(
                    "Failed to request Spot Fleet: " + AWSNetworkService.getFriendlyErrorMessage(e), e);
        }
    }

    /**
     * Cancel spot fleet requests and terminate associated instances.
     */
    /**
     * Fetch the recent event history for a Spot Fleet — same view as the AWS
     * Console "History" tab. Useful for diagnosing why a fleet's instances
     * terminated unexpectedly. Returns events newest-first; we ask AWS for the
     * last 24 hours by default (configurable via {@code since}).
     */
    public List<software.amazon.awssdk.services.ec2.model.HistoryRecord> describeSpotFleetRequestHistory(
            String fleetRequestId, Instant since) {
        List<software.amazon.awssdk.services.ec2.model.HistoryRecord> all = new ArrayList<>();
        // AWS EC2 rejects startTime values with sub-second precision ("Parameter:
        // StartTime is invalid"). Truncate to seconds. Also default to 48h window
        // (Spot Fleet retains history for ~48h so longer is wasted).
        Instant start = (since != null ? since
                : Instant.now().minus(java.time.Duration.ofHours(48)))
                .truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
        String token = null;
        try {
            do {
                DescribeSpotFleetRequestHistoryRequest.Builder b =
                        DescribeSpotFleetRequestHistoryRequest.builder()
                                .spotFleetRequestId(fleetRequestId)
                                .startTime(start);
                if (token != null) b.nextToken(token);
                DescribeSpotFleetRequestHistoryResponse resp = ec2Client.describeSpotFleetRequestHistory(b.build());
                if (resp.historyRecords() != null) all.addAll(resp.historyRecords());
                token = resp.nextToken();
            } while (token != null && !token.isBlank() && all.size() < 500); // sanity cap
        } catch (Exception e) {
            log.warn("Failed to describe spot fleet history for {}: {}", fleetRequestId, e.getMessage());
            // Propagate so the dialog can surface the real error instead of
            // silently showing "No events" when the call actually failed.
            throw new RuntimeException("Failed to load fleet history: " + e.getMessage(), e);
        }
        return all;
    }

    /**
     * Fetch per-instance state transition reasons for a batch of instance IDs.
     * Returns a map of {@code instanceId → reasonMessage} so callers can show
     * a clear "why did this die" tooltip in the spot table. AWS keeps
     * terminated instance state for ~1 hour; after that the entries are
     * dropped from the response and won't appear in the result map.
     */
    public java.util.Map<String, String> fetchInstanceTerminationReasons(java.util.Collection<String> instanceIds) {
        java.util.Map<String, String> out = new java.util.HashMap<>();
        if (instanceIds == null || instanceIds.isEmpty()) return out;
        try {
            DescribeInstancesResponse resp = ec2Client.describeInstances(
                    DescribeInstancesRequest.builder().instanceIds(instanceIds).build());
            for (Reservation r : resp.reservations()) {
                for (Instance i : r.instances()) {
                    StringBuilder msg = new StringBuilder();
                    if (i.stateReason() != null && i.stateReason().message() != null) {
                        msg.append(i.stateReason().message());
                    }
                    if (i.stateTransitionReason() != null && !i.stateTransitionReason().isBlank()) {
                        if (msg.length() > 0) msg.append("  ·  ");
                        msg.append(i.stateTransitionReason());
                    }
                    if (msg.length() > 0) {
                        out.put(i.instanceId(), msg.toString());
                    }
                }
            }
        } catch (Exception e) {
            log.warn("Failed to fetch instance termination reasons: {}", e.getMessage());
        }
        return out;
    }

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
     * Cancel a mixed list of spot request IDs ({@code sir-...} and {@code sfr-...}/{@code fleet-...}),
     * routing each to the correct AWS API:
     * <ul>
     *   <li>{@code sfr-...} / {@code fleet-...} → {@code CancelSpotFleetRequests}
     *       with {@code terminateInstances=true} (parent + children both gone).</li>
     *   <li>{@code sir-...} → {@code CancelSpotInstanceRequests} (cancels the request).
     *       To match the "delete" semantic, the associated underlying instance
     *       (if any) is also terminated.</li>
     * </ul>
     * Returns a structured result so callers can display partial-success messages
     * instead of conflating "fleet cancel failed" with "instance request cancel failed".
     */
    public CancelResult cancelSpotRequests(List<String> ids,
                                            java.util.function.Function<String, String> instanceIdResolver) {
        if (ids == null || ids.isEmpty()) {
            return new CancelResult(0, 0, 0, java.util.Collections.emptyList());
        }

        List<String> fleetIds = new java.util.ArrayList<>();
        List<String> sirIds = new java.util.ArrayList<>();
        List<String> unknownIds = new java.util.ArrayList<>();
        for (String id : ids) {
            if (id == null || id.isBlank()) continue;
            if (id.startsWith("sfr-") || id.startsWith("fleet-")) {
                fleetIds.add(id);
            } else if (id.startsWith("sir-")) {
                sirIds.add(id);
            } else {
                unknownIds.add(id);
            }
        }

        int fleetsCancelled = 0;
        int sirsCancelled = 0;
        int instancesTerminated = 0;
        List<String> errors = new java.util.ArrayList<>();

        if (!fleetIds.isEmpty()) {
            try {
                ec2Client.cancelSpotFleetRequests(CancelSpotFleetRequestsRequest.builder()
                        .spotFleetRequestIds(fleetIds)
                        .terminateInstances(true)
                        .build());
                fleetsCancelled = fleetIds.size();
                log.info("Cancelled {} spot fleet request(s)", fleetsCancelled);
            } catch (Exception e) {
                log.error("Failed to cancel spot fleet requests {}", fleetIds, e);
                errors.add("Fleet cancel failed: " + AWSNetworkService.getFriendlyErrorMessage(e));
            }
        }

        if (!sirIds.isEmpty()) {
            try {
                ec2Client.cancelSpotInstanceRequests(CancelSpotInstanceRequestsRequest.builder()
                        .spotInstanceRequestIds(sirIds)
                        .build());
                sirsCancelled = sirIds.size();
                log.info("Cancelled {} spot instance request(s)", sirsCancelled);
            } catch (Exception e) {
                log.error("Failed to cancel spot instance requests {}", sirIds, e);
                errors.add("Instance request cancel failed: " + AWSNetworkService.getFriendlyErrorMessage(e));
            }

            // For sir-* the cancel doesn't terminate the instance — do that explicitly
            // so the user gets the same "delete everything" semantic as the fleet path.
            if (instanceIdResolver != null) {
                List<String> toTerminate = new java.util.ArrayList<>();
                for (String sir : sirIds) {
                    String instanceId = instanceIdResolver.apply(sir);
                    if (instanceId != null && !instanceId.isBlank()
                            && !"-".equals(instanceId) && instanceId.startsWith("i-")) {
                        toTerminate.add(instanceId);
                    }
                }
                if (!toTerminate.isEmpty()) {
                    try {
                        ec2Client.terminateInstances(TerminateInstancesRequest.builder()
                                .instanceIds(toTerminate)
                                .build());
                        instancesTerminated = toTerminate.size();
                        log.info("Terminated {} instance(s) backing cancelled sir- requests", instancesTerminated);
                    } catch (Exception e) {
                        log.error("Failed to terminate {} instance(s)", toTerminate, e);
                        errors.add("Instance terminate failed: " + AWSNetworkService.getFriendlyErrorMessage(e));
                    }
                }
            }
        }

        if (!unknownIds.isEmpty()) {
            errors.add("Unrecognized request IDs (not sir-/sfr-): " + String.join(", ", unknownIds));
        }

        return new CancelResult(fleetsCancelled, sirsCancelled, instancesTerminated, errors);
    }

    /** Result of a mixed-type cancel operation. */
    public static final class CancelResult {
        public final int fleetsCancelled;
        public final int sirsCancelled;
        public final int instancesTerminated;
        public final List<String> errors;

        public CancelResult(int fleetsCancelled, int sirsCancelled, int instancesTerminated, List<String> errors) {
            this.fleetsCancelled = fleetsCancelled;
            this.sirsCancelled = sirsCancelled;
            this.instancesTerminated = instancesTerminated;
            this.errors = errors;
        }

        public boolean isFullSuccess() {
            return errors.isEmpty();
        }

        public int totalCancelled() {
            return fleetsCancelled + sirsCancelled;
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

    /**
     * Map a Spot Fleet request to a {@link SpotInstance} row so it can render in the
     * unified table alongside standalone {@code sir-} requests. Fleets don't have a
     * single child instance, so {@code instanceId} is set to a constant marker and
     * capacity ("X of Y fulfilled") is stuffed into {@code statusMessage}.
     */
    private SpotInstance mapFleetToSpotInstance(SpotFleetRequestConfig fleet) {
        SpotInstance row = new SpotInstance();
        row.setSpotInstanceRequestId(fleet.spotFleetRequestId());
        row.setInstanceId("(fleet)");
        row.setState(fleet.spotFleetRequestStateAsString());

        SpotFleetRequestConfigData cfg = fleet.spotFleetRequestConfig();
        if (cfg != null) {
            // Fleet "type" — REQUEST or MAINTAIN. Surface as the request type so users
            // can tell one-shot fleets apart from auto-replenishing ones at a glance.
            if (cfg.type() != null) {
                row.setRequestType(cfg.type().toString().toLowerCase()); // "request" / "maintain"
            }

            // Capacity status: "1 of 2 fulfilled" — matches AWS Console wording.
            int target = cfg.targetCapacity() != null ? cfg.targetCapacity() : 0;
            int filled = cfg.fulfilledCapacity() != null ? cfg.fulfilledCapacity().intValue() : 0;
            row.setStatusMessage(filled + " of " + target + " fulfilled");
            row.setStatus(filled >= target && target > 0 ? "fulfilled" : "pending-fulfillment");

            row.setSpotPrice(cfg.spotPrice());
            row.setMaxPrice(cfg.spotPrice());

            if (cfg.validUntil() != null) {
                row.setValidUntil(LocalDateTime.ofInstant(cfg.validUntil(), ZoneId.systemDefault()));
            }

            // Pull instance type / AMI / subnet from the first launch spec — fleets
            // can have multiple launch specs but the table only has one slot for each.
            if (cfg.launchSpecifications() != null && !cfg.launchSpecifications().isEmpty()) {
                SpotFleetLaunchSpecification spec = cfg.launchSpecifications().get(0);
                row.setInstanceType(spec.instanceTypeAsString());
                row.setAmiId(spec.imageId());
                row.setSubnetId(spec.subnetId());
                if (spec.placement() != null) {
                    row.setAvailabilityZone(spec.placement().availabilityZone());
                }
            }
        }

        if (fleet.createTime() != null) {
            row.setCreateTime(LocalDateTime.ofInstant(fleet.createTime(), ZoneId.systemDefault()));
        }
        return row;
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
        /**
         * Number of secondary private IPs to attach to each launched instance's primary
         * network interface. AWS caps this per instance type (see
         * {@code AWSInstanceTypeLimits#getMaxIpsPerEni}); the wizard validates before submit.
         * Zero means "primary IP only" (legacy behavior).
         */
        private int secondaryPrivateIpCount = 0;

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

        public int getSecondaryPrivateIpCount() { return secondaryPrivateIpCount; }
        public void setSecondaryPrivateIpCount(int secondaryPrivateIpCount) {
            this.secondaryPrivateIpCount = Math.max(0, secondaryPrivateIpCount);
        }
    }
}
