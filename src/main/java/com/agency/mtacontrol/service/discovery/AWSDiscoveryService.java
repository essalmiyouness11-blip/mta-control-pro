package com.agency.mtacontrol.service.discovery;

import com.agency.mtacontrol.model.CloudProvider;
import com.agency.mtacontrol.model.IpAllocation;
import com.agency.mtacontrol.model.Server;
import com.agency.mtacontrol.service.cloud.AWSClientFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.services.ec2.Ec2Client;
import software.amazon.awssdk.services.ec2.model.*;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * AWS EC2 Discovery Service - Implements stateless live discovery.
 * Queries AWS APIs in real-time to build dynamic infrastructure view.
 */
public class AWSDiscoveryService {

    private static final Logger log = LoggerFactory.getLogger(AWSDiscoveryService.class);

    private final AWSClientFactory clientFactory;

    // Cache for label to instance ID mapping
    private final Map<String, String> labelCache = new ConcurrentHashMap<>();

    // Client-side cache for describe results — eliminates ~80% of AWS API calls
    // when the user navigates between EC2 / Elastic IP panels within 60s of a
    // refresh. Invalidated explicitly by allocate/release/terminate flows via
    // invalidateCaches() so user actions always show fresh state.
    private static final long DESCRIBE_CACHE_TTL_MS = 60_000;
    private volatile List<Server> cachedInstances;
    private volatile long cachedInstancesAt;
    private volatile List<IpAllocation> cachedElasticIps;
    private volatile long cachedElasticIpsAt;

    public AWSDiscoveryService(AWSClientFactory clientFactory) {
        this.clientFactory = clientFactory;
    }

    /**
     * Drop describe caches — call after any write operation (allocate, release,
     * terminate, associate) so the next read returns fresh data.
     */
    public void invalidateCaches() {
        cachedInstances = null;
        cachedInstancesAt = 0;
        cachedElasticIps = null;
        cachedElasticIpsAt = 0;
    }

    /**
     * Discovers all EC2 instances in the configured region.
     * Returns a list of Server objects with live data.
     */
    public List<Server> discoverInstances() {
        long now = System.currentTimeMillis();
        List<Server> cached = cachedInstances;
        if (cached != null && now - cachedInstancesAt < DESCRIBE_CACHE_TTL_MS) {
            log.debug("Returning {} cached EC2 instances (age {}ms)", cached.size(), now - cachedInstancesAt);
            return cached;
        }

        log.info("Starting EC2 instance discovery");

        // Wrap in AwsCallWrapper so transient DNS / network blips get
        // 3-attempt exponential-backoff retries (300ms / 900ms / 2500ms)
        // before bubbling up. The user sees a single recoverable hiccup
        // as a brief delay rather than an interrupting error toast.
        com.agency.mtacontrol.service.cloud.AwsCallResult<List<Server>> result =
                com.agency.mtacontrol.service.cloud.AwsCallWrapper.call("ec2-discover-instances", () -> {
            try (Ec2Client ec2 = clientFactory.createEc2Client()) {
                DescribeInstancesResponse response = ec2.describeInstances(
                        DescribeInstancesRequest.builder()
                                .filters(Filter.builder()
                                        .name("instance-state-name")
                                        .values("running", "stopped", "pending")
                                        .build())
                                .build()
                );
                List<Server> servers = new ArrayList<>();
                for (Reservation reservation : response.reservations()) {
                    for (Instance instance : reservation.instances()) {
                        servers.add(mapInstanceToServer(instance));
                    }
                }
                return servers;
            }
        });

        if (result.isOk()) {
            List<Server> servers = result.value();
            log.info("Discovered {} EC2 instances", servers.size());
            cachedInstances = servers;
            cachedInstancesAt = now;
            return servers;
        }

        // Final-failure fallback: if we have ANY prior cache, return it
        // stale rather than crashing the user's workflow. Better to show
        // last-known instances than wipe the table on a brief outage.
        if (cached != null) {
            log.warn("EC2 discovery failed after retries ({}); returning stale cache of {} instances",
                    result.errorMessage(), cached.size());
            return cached;
        }
        log.error("EC2 discovery failed and no cache to fall back to: {}", result.errorMessage());
        throw new RuntimeException("EC2 discovery failed: " + result.errorMessage());
    }

    /**
     * Discovers a specific instance by ID.
     */
    public Optional<Server> discoverInstance(String instanceId) {
        try (Ec2Client ec2 = clientFactory.createEc2Client()) {
            DescribeInstancesResponse response = ec2.describeInstances(
                    DescribeInstancesRequest.builder()
                            .instanceIds(instanceId)
                            .build()
            );

            return response.reservations().stream()
                    .flatMap(r -> r.instances().stream())
                    .findFirst()
                    .map(this::mapInstanceToServer);

        } catch (Exception e) {
            log.error("Failed to discover instance: {}", instanceId, e);
            return Optional.empty();
        }
    }

    /**
     * Discovers all Elastic IPs in the region.
     */
    public List<IpAllocation> discoverElasticIps() {
        long now = System.currentTimeMillis();
        List<IpAllocation> cached = cachedElasticIps;
        if (cached != null && now - cachedElasticIpsAt < DESCRIBE_CACHE_TTL_MS) {
            log.debug("Returning {} cached Elastic IPs (age {}ms)", cached.size(), now - cachedElasticIpsAt);
            return cached;
        }

        log.info("Starting Elastic IP discovery");

        // Same retry+stale-fallback pattern as discoverInstances: transient
        // DNS / STS / network blips never surface as scary toasts, and on
        // total failure the user keeps their previously-loaded view.
        com.agency.mtacontrol.service.cloud.AwsCallResult<List<IpAllocation>> result =
                com.agency.mtacontrol.service.cloud.AwsCallWrapper.call("ec2-discover-elastic-ips", () -> {
            try (Ec2Client ec2 = clientFactory.createEc2Client()) {
                DescribeAddressesResponse response = ec2.describeAddresses();
                List<IpAllocation> allocations = response.addresses().stream()
                        .map(this::mapAddressToAllocation)
                        .collect(Collectors.toList());
                enrichWithInstanceIdsFromENI(ec2, allocations);
                enrichWithPtrRecords(ec2, allocations);
                enrichWithInstanceNames(ec2, allocations);
                return allocations;
            }
        });

        if (result.isOk()) {
            List<IpAllocation> allocations = result.value();
            log.info("Discovered {} Elastic IPs", allocations.size());
            cachedElasticIps = allocations;
            cachedElasticIpsAt = now;
            return allocations;
        }

        if (cached != null) {
            log.warn("Elastic IP discovery failed after retries ({}); returning stale cache of {} IPs",
                    result.errorMessage(), cached.size());
            return cached;
        }
        log.error("Elastic IP discovery failed and no cache to fall back to: {}", result.errorMessage());
        throw new RuntimeException("Elastic IP discovery failed: " + result.errorMessage());
    }

    /**
     * Discovers all IPs associated with a specific instance.
     */
    public List<IpAllocation> discoverInstanceIps(String instanceId) {
        try (Ec2Client ec2 = clientFactory.createEc2Client()) {
            // Get instance network interfaces
            DescribeInstancesResponse instanceResponse = ec2.describeInstances(
                    DescribeInstancesRequest.builder()
                            .instanceIds(instanceId)
                            .build()
            );

            List<String> networkInterfaceIds = instanceResponse.reservations().stream()
                    .flatMap(r -> r.instances().stream())
                    .flatMap(i -> i.networkInterfaces().stream())
                    .map(InstanceNetworkInterface::networkInterfaceId)
                    .collect(Collectors.toList());

            if (networkInterfaceIds.isEmpty()) {
                return Collections.emptyList();
            }

            // Get Elastic IPs for these interfaces
            DescribeAddressesResponse addressResponse = ec2.describeAddresses(
                    DescribeAddressesRequest.builder()
                            .filters(Filter.builder()
                                    .name("network-interface-id")
                                    .values(networkInterfaceIds)
                                    .build())
                            .build()
            );

            return addressResponse.addresses().stream()
                    .map(this::mapAddressToAllocation)
                    .collect(Collectors.toList());

        } catch (Exception e) {
            log.error("Failed to discover IPs for instance: {}", instanceId, e);
            return Collections.emptyList();
        }
    }

    /**
     * Discovers all network interfaces for an instance with their private IPs.
     */
    public List<NetworkInterfaceInfo> discoverNetworkInterfaces(String instanceId) {
        try (Ec2Client ec2 = clientFactory.createEc2Client()) {
            DescribeNetworkInterfacesResponse response = ec2.describeNetworkInterfaces(
                    DescribeNetworkInterfacesRequest.builder()
                            .filters(Filter.builder()
                                    .name("attachment.instance-id")
                                    .values(instanceId)
                                    .build())
                            .build()
            );

            return response.networkInterfaces().stream()
                    .map(this::mapNetworkInterface)
                    .collect(Collectors.toList());

        } catch (Exception e) {
            log.error("Failed to discover network interfaces for instance: {}", instanceId, e);
            return Collections.emptyList();
        }
    }

    /**
     * Performs a full discovery: instances + their IPs.
     * Uses Virtual Threads for parallel execution.
     */
    public DiscoveryResult performFullDiscovery() {
        log.info("Starting full infrastructure discovery");
        long startTime = System.currentTimeMillis();

        DiscoveryResult result = new DiscoveryResult();

        try {
            // Fire both in parallel — they hit different AWS APIs and the
            // SDK's own connection pool handles the concurrency. Cuts
            // full-refresh latency roughly in half for populated accounts.
            var ioPool = com.agency.mtacontrol.service.ThreadPoolManager.get().ioPool();
            var serversFuture = java.util.concurrent.CompletableFuture.supplyAsync(
                    this::discoverInstances, ioPool);
            var ipsFuture = java.util.concurrent.CompletableFuture.supplyAsync(
                    this::discoverElasticIps, ioPool);

            List<Server> servers = serversFuture.join();
            List<IpAllocation> allIps = ipsFuture.join();

            // Pre-index EIPs by both instanceId AND publicIp/privateIp. AWS may
            // omit Address.instanceId when an EIP is associated with a secondary
            // private IP on a network interface — those EIPs would be invisible
            // to instances if we relied on instanceId alone. We fall back to
            // matching by private IP and public IP against the server's known
            // addresses (same fix we applied in the PTR flow).
            Map<String, List<IpAllocation>> ipsByInstance = allIps.stream()
                    .filter(ip -> ip.getInstanceId() != null && !ip.getInstanceId().isBlank())
                    .collect(Collectors.groupingBy(IpAllocation::getInstanceId));
            Map<String, IpAllocation> ipsByPublicIp = allIps.stream()
                    .filter(ip -> ip.getPublicIp() != null && !ip.getPublicIp().isBlank())
                    .collect(Collectors.toMap(IpAllocation::getPublicIp, ip -> ip, (a, b) -> a));
            Map<String, IpAllocation> ipsByPrivateIp = allIps.stream()
                    .filter(ip -> ip.getPrivateIp() != null && !ip.getPrivateIp().isBlank())
                    .collect(Collectors.toMap(IpAllocation::getPrivateIp, ip -> ip, (a, b) -> a));

            // Attach IPs to servers. Replace the secondaryIps list entirely on
            // every refresh — appending here caused per-refresh duplicate
            // accumulation that surfaced as ghost IPs in the UI and stale
            // allocation IDs in operations.
            for (Server server : servers) {
                java.util.LinkedHashSet<IpAllocation> serverIps = new java.util.LinkedHashSet<>();

                // 1) Direct instance-id match (the happy path)
                serverIps.addAll(ipsByInstance.getOrDefault(server.getId(), Collections.emptyList()));

                // 2) Fallback: match by the server's known public/private IPs.
                //    Captures EIPs that AWS returned without an instanceId.
                if (server.getPrimaryPublicIp() != null) {
                    IpAllocation hit = ipsByPublicIp.get(server.getPrimaryPublicIp());
                    if (hit != null) serverIps.add(hit);
                }
                if (server.getPrimaryPrivateIp() != null) {
                    IpAllocation hit = ipsByPrivateIp.get(server.getPrimaryPrivateIp());
                    if (hit != null) serverIps.add(hit);
                }

                // Backfill instanceId on any matched EIP so downstream ops (Set PTR,
                // Release, etc.) can correlate without re-fetching.
                for (IpAllocation ip : serverIps) {
                    if (ip.getInstanceId() == null || ip.getInstanceId().isBlank()) {
                        ip.setInstanceId(server.getId());
                        ip.setInstanceName(server.getDisplayName());
                    }
                }

                // Replace, don't append.
                List<IpAllocation> secondaries = serverIps.stream()
                        .filter(ip -> !ip.isPrimary())
                        .collect(Collectors.toList());
                server.setSecondaryIps(secondaries);
            }

            result.setServers(servers);
            result.setElasticIps(allIps);
            result.setSuccess(true);

            long elapsed = System.currentTimeMillis() - startTime;
            log.info("Full discovery completed in {}ms: {} servers, {} IPs (parallel)",
                    elapsed, servers.size(), allIps.size());

        } catch (java.util.concurrent.CompletionException ce) {
            Throwable cause = ce.getCause() != null ? ce.getCause() : ce;
            log.error("Full discovery failed", cause);
            result.setSuccess(false);
            result.setError(cause.getMessage());
        } catch (Exception e) {
            log.error("Full discovery failed", e);
            result.setSuccess(false);
            result.setError(e.getMessage());
        }

        return result;
    }

    /**
     * Same as {@link #performFullDiscovery()} but returns a discriminated
     * {@link com.agency.mtacontrol.service.cloud.AwsCallResult} so UI
     * code can distinguish "account genuinely empty" from "couldn't load"
     * and retry network failures with proper backoff.
     */
    public com.agency.mtacontrol.service.cloud.AwsCallResult<DiscoveryResult> performFullDiscoveryResult() {
        return com.agency.mtacontrol.service.cloud.AwsCallWrapper.call("full-discovery", () -> {
            DiscoveryResult r = performFullDiscovery();
            if (!r.isSuccess()) {
                throw new RuntimeException(r.getError() == null ? "Discovery failed" : r.getError());
            }
            return r;
        });
    }

    /**
     * Updates the label cache with server label to instance ID mappings.
     */
    public void updateLabelCache(Map<String, String> labels) {
        labelCache.clear();
        labelCache.putAll(labels);
    }

    /**
     * Finds instance ID by label.
     */
    public Optional<String> findInstanceIdByLabel(String label) {
        return Optional.ofNullable(labelCache.get(label));
    }

    // ===== Private Helper Methods =====

    private Server mapInstanceToServer(Instance instance) {
        Server server = new Server();
        server.setId(instance.instanceId());
        server.setProvider(CloudProvider.AWS);

        // Extract name from tags
        instance.tags().stream()
                .filter(tag -> "Name".equals(tag.key()))
                .findFirst()
                .ifPresent(tag -> server.setLabel(tag.value()));

        // Update label cache
        if (server.getLabel() != null) {
            labelCache.put(server.getLabel(), server.getId());
        }

        // Network info
        server.setPrimaryPublicIp(instance.publicIpAddress());
        server.setPrimaryPrivateIp(instance.privateIpAddress());
        server.setPublicDnsName(instance.publicDnsName());

        // Instance info
        server.setInstanceType(instance.instanceType().toString());
        if (instance.placement() != null) {
            server.setAvailabilityZone(instance.placement().availabilityZone());
            server.setTenancy(instance.placement().tenancy() != null ? instance.placement().tenancy().toString() : "default");
            // Extract region from AZ (e.g., "eu-west-1c" -> "eu-west-1")
            String az = instance.placement().availabilityZone();
            if (az != null && az.length() > 1) {
                server.setRegion(az.substring(0, az.length() - 1));
            }
        }

        // VPC and Network
        server.setVpcId(instance.vpcId());
        server.setSubnetId(instance.subnetId());

        // Security Groups
        if (instance.securityGroups() != null && !instance.securityGroups().isEmpty()) {
            String sgs = instance.securityGroups().stream()
                    .map(sg -> sg.groupName() + " (" + sg.groupId() + ")")
                    .collect(java.util.stream.Collectors.joining(", "));
            server.setSecurityGroups(sgs);
        }

        // IAM Role
        if (instance.iamInstanceProfile() != null) {
            String arn = instance.iamInstanceProfile().arn();
            if (arn != null) {
                // Extract role name from ARN (arn:aws:iam::123456789012:instance-profile/MyRole -> MyRole)
                String[] parts = arn.split("/");
                server.setIamRole(parts.length > 0 ? parts[parts.length - 1] : arn);
            }
        }

        // Platform and Image
        server.setImageId(instance.imageId());
        server.setPlatform(instance.platformAsString() != null ? instance.platformAsString() : "Linux");
        server.setArchitecture(instance.architecture() != null ? instance.architecture().toString() : "x86_64");
        server.setKeyName(instance.keyName());

        // Monitoring
        server.setMonitoring(instance.monitoring() != null &&
                            instance.monitoring().state() == software.amazon.awssdk.services.ec2.model.MonitoringState.ENABLED);

        // State
        server.setInstanceState(mapInstanceState(instance.state()));

        // Launch time
        if (instance.launchTime() != null) {
            server.setLaunchTime(instance.launchTime());
        }

        return server;
    }

    private Server.Status mapInstanceState(InstanceState state) {
        if (state == null) return Server.Status.UNKNOWN;

        return switch (state.name()) {
            case RUNNING -> Server.Status.RUNNING;
            case STOPPED -> Server.Status.STOPPED;
            case PENDING, STOPPING, SHUTTING_DOWN -> Server.Status.PENDING;
            default -> Server.Status.UNKNOWN;
        };
    }

    private IpAllocation mapAddressToAllocation(Address address) {
        IpAllocation alloc = new IpAllocation();
        alloc.setAllocationId(address.allocationId());
        alloc.setAssociationId(address.associationId());
        alloc.setPublicIp(address.publicIp());
        alloc.setPrivateIp(address.privateIpAddress());
        alloc.setNetworkInterfaceId(address.networkInterfaceId());

        // Store instance ID if attached (check for blank — SDK may return "" for ENI-based associations)
        if (address.instanceId() != null && !address.instanceId().isBlank()) {
            alloc.setInstanceId(address.instanceId());
        }

        // PTR and instance name will be enriched in batch later

        return alloc;
    }

    private NetworkInterfaceInfo mapNetworkInterface(NetworkInterface eni) {
        NetworkInterfaceInfo info = new NetworkInterfaceInfo();
        info.setNetworkInterfaceId(eni.networkInterfaceId());
        info.setSubnetId(eni.subnetId());
        info.setVpcId(eni.vpcId());

        // Extract private IPs
        List<String> privateIps = eni.privateIpAddresses().stream()
                .map(NetworkInterfacePrivateIpAddress::privateIpAddress)
                .collect(Collectors.toList());
        info.setPrivateIps(privateIps);

        // Find primary private IP
        eni.privateIpAddresses().stream()
                .filter(NetworkInterfacePrivateIpAddress::primary)
                .findFirst()
                .ifPresent(pip -> info.setPrimaryPrivateIp(pip.privateIpAddress()));

        return info;
    }

    /**
     * For EIPs that have a networkInterfaceId but no instanceId (e.g. secondary ENIs),
     * resolve the instance ID by looking up the ENI attachment.
     * Uses DescribeNetworkInterfaces first, then falls back to DescribeInstances.
     */
    private void enrichWithInstanceIdsFromENI(Ec2Client ec2, List<IpAllocation> allocations) {
        // Collect allocations missing instanceId
        List<IpAllocation> unresolved = allocations.stream()
                .filter(a -> a.getInstanceId() == null || a.getInstanceId().isBlank())
                .collect(Collectors.toList());

        if (unresolved.isEmpty()) {
            return;
        }

        log.info("Resolving instance IDs for {} IPs without direct instance association", unresolved.size());

        // Strategy 1: DescribeNetworkInterfaces (works if permission granted)
        Map<String, List<IpAllocation>> byEni = new LinkedHashMap<>();
        for (IpAllocation alloc : unresolved) {
            if (alloc.getNetworkInterfaceId() != null && !alloc.getNetworkInterfaceId().isBlank()) {
                byEni.computeIfAbsent(alloc.getNetworkInterfaceId(), k -> new ArrayList<>()).add(alloc);
            }
        }

        if (!byEni.isEmpty()) {
            try {
                List<String> eniIds = new ArrayList<>(byEni.keySet());
                int batchSize = 200;
                for (int i = 0; i < eniIds.size(); i += batchSize) {
                    List<String> batch = eniIds.subList(i, Math.min(i + batchSize, eniIds.size()));

                    DescribeNetworkInterfacesRequest request = DescribeNetworkInterfacesRequest.builder()
                            .networkInterfaceIds(batch)
                            .build();

                    DescribeNetworkInterfacesResponse response = ec2.describeNetworkInterfaces(request);

                    for (NetworkInterface eni : response.networkInterfaces()) {
                        if (eni.attachment() != null && eni.attachment().instanceId() != null
                                && !eni.attachment().instanceId().isBlank()) {
                            String instanceId = eni.attachment().instanceId();
                            List<IpAllocation> ips = byEni.get(eni.networkInterfaceId());
                            if (ips != null) {
                                for (IpAllocation alloc : ips) {
                                    alloc.setInstanceId(instanceId);
                                }
                            }
                        }
                    }
                }
            } catch (Exception e) {
                log.warn("DescribeNetworkInterfaces failed ({}), trying fallback via DescribeInstances", e.getMessage());
            }
        }

        // Strategy 2 (fallback): DescribeInstances — build ENI→Instance map from all running instances
        unresolved = allocations.stream()
                .filter(a -> a.getInstanceId() == null || a.getInstanceId().isBlank())
                .collect(Collectors.toList());

        if (unresolved.isEmpty()) {
            return;
        }

        log.info("Fallback: resolving {} remaining IPs via DescribeInstances", unresolved.size());

        try {
            // Build map of ENI ID → Instance ID from all running instances
            Map<String, String> eniToInstance = new HashMap<>();
            // Also build map of Private IP → Instance ID as secondary fallback
            Map<String, String> privateIpToInstance = new HashMap<>();

            DescribeInstancesResponse instResponse = ec2.describeInstances(
                    DescribeInstancesRequest.builder()
                            .filters(Filter.builder().name("instance-state-name").values("running").build())
                            .build());

            for (var reservation : instResponse.reservations()) {
                for (var instance : reservation.instances()) {
                    String instId = instance.instanceId();
                    for (var eni : instance.networkInterfaces()) {
                        eniToInstance.put(eni.networkInterfaceId(), instId);
                        // Map all private IPs on this ENI
                        for (var pip : eni.privateIpAddresses()) {
                            privateIpToInstance.put(pip.privateIpAddress(), instId);
                        }
                    }
                }
            }

            // Apply ENI mapping first
            for (IpAllocation alloc : unresolved) {
                String eniId = alloc.getNetworkInterfaceId();
                if (eniId != null && eniToInstance.containsKey(eniId)) {
                    alloc.setInstanceId(eniToInstance.get(eniId));
                }
            }

            // Apply private IP mapping for any still unresolved
            for (IpAllocation alloc : unresolved) {
                if (alloc.getInstanceId() == null || alloc.getInstanceId().isBlank()) {
                    String pip = alloc.getPrivateIp();
                    if (pip != null && privateIpToInstance.containsKey(pip)) {
                        alloc.setInstanceId(privateIpToInstance.get(pip));
                    }
                }
            }

            long resolved = unresolved.stream()
                    .filter(a -> a.getInstanceId() != null && !a.getInstanceId().isBlank())
                    .count();
            log.info("Fallback resolved {}/{} IPs to instances", resolved, unresolved.size());

        } catch (Exception e) {
            log.warn("Failed to resolve instance IDs via DescribeInstances fallback: {}", e.getMessage());
        }
    }

    /**
     * Enriches IpAllocations with PTR records in batch.
     */
    private void enrichWithPtrRecords(Ec2Client ec2, List<IpAllocation> allocations) {
        if (allocations.isEmpty()) {
            return;
        }
        log.info("Enriching {} IPs with PTR records...", allocations.size());

        try {
            // Batch PTR lookup - up to 100 allocation IDs per request
            int batchSize = 100;
            for (int i = 0; i < allocations.size(); i += batchSize) {
                int end = Math.min(i + batchSize, allocations.size());
                List<IpAllocation> batch = allocations.subList(i, end);

                List<String> allocationIds = batch.stream()
                        .map(IpAllocation::getAllocationId)
                        .filter(java.util.Objects::nonNull)
                        .collect(Collectors.toList());

                if (allocationIds.isEmpty()) {
                    continue;
                }

                try {
                    software.amazon.awssdk.services.ec2.model.DescribeAddressesAttributeRequest request =
                            software.amazon.awssdk.services.ec2.model.DescribeAddressesAttributeRequest.builder()
                                    .allocationIds(allocationIds)
                                    .attribute(software.amazon.awssdk.services.ec2.model.AddressAttributeName.DOMAIN_NAME)
                                    .build();

                    software.amazon.awssdk.services.ec2.model.DescribeAddressesAttributeResponse response =
                            ec2.describeAddressesAttribute(request);

                    // Map PTR records back to allocations
                    Map<String, String> ptrMap = response.addresses().stream()
                            .filter(attr -> attr.ptrRecord() != null && !attr.ptrRecord().isBlank())
                            .collect(Collectors.toMap(
                                    software.amazon.awssdk.services.ec2.model.AddressAttribute::allocationId,
                                    software.amazon.awssdk.services.ec2.model.AddressAttribute::ptrRecord
                            ));

                    log.info("PTR lookup: {} IPs queried, {} responses, {} custom PTR records found",
                        allocationIds.size(), response.addresses().size(), ptrMap.size());
                    // Log first few PTR records for debugging
                    response.addresses().stream().limit(3).forEach(attr ->
                        log.info("  PTR sample: allocId={}, ptrRecord={}", attr.allocationId(),
                            attr.ptrRecord() != null ? attr.ptrRecord() : "null"));

                    for (IpAllocation alloc : batch) {
                        String ptr = ptrMap.get(alloc.getAllocationId());
                        if (ptr != null) {
                            // Check if this is a custom PTR or default AWS PTR
                            // Default AWS PTR format: ec2-X-X-X-X.region.compute.amazonaws.com
                            boolean isDefaultAwsPtr = ptr.startsWith("ec2-") &&
                                    ptr.contains(".compute.amazonaws.com");

                            if (!isDefaultAwsPtr) {
                                // Only set if it's a custom PTR record
                                alloc.setReverseDnsRecord(ptr);
                                alloc.setReverseDnsConfigured(true);
                            }
                            // If it's default AWS PTR, leave reverseDnsRecord as null (will show "-")
                        }
                    }

                } catch (Exception e) {
                    log.warn("Could not fetch PTR records for batch ({}): {}", allocationIds.size(), e.getMessage());
                }
            }

        } catch (Exception e) {
            log.warn("Failed to enrich IPs with PTR records: {}", e.getMessage(), e);
        }
    }

    /**
     * Enriches IpAllocations with instance names in batch.
     */
    private void enrichWithInstanceNames(Ec2Client ec2, List<IpAllocation> allocations) {
        // Collect unique instance IDs
        Set<String> instanceIds = allocations.stream()
                .map(IpAllocation::getInstanceId)
                .filter(java.util.Objects::nonNull)
                .filter(id -> !id.isBlank())
                .collect(Collectors.toSet());

        if (instanceIds.isEmpty()) {
            return;
        }

        try {
            // Fetch instance details in one call
            software.amazon.awssdk.services.ec2.model.DescribeInstancesRequest request =
                    software.amazon.awssdk.services.ec2.model.DescribeInstancesRequest.builder()
                            .instanceIds(instanceIds)
                            .build();

            software.amazon.awssdk.services.ec2.model.DescribeInstancesResponse response = ec2.describeInstances(request);

            // Build map of instance ID -> Name tag
            Map<String, String> nameMap = response.reservations().stream()
                    .flatMap(r -> r.instances().stream())
                    .collect(Collectors.toMap(
                            software.amazon.awssdk.services.ec2.model.Instance::instanceId,
                            instance -> instance.tags().stream()
                                    .filter(tag -> "Name".equals(tag.key()))
                                    .map(software.amazon.awssdk.services.ec2.model.Tag::value)
                                    .findFirst()
                                    .orElse(instance.instanceId())
                    ));

            // Apply instance names to allocations
            for (IpAllocation alloc : allocations) {
                if (alloc.getInstanceId() != null) {
                    String name = nameMap.get(alloc.getInstanceId());
                    if (name != null) {
                        alloc.setInstanceName(name);
                    }
                }
            }

        } catch (Exception e) {
            log.warn("Failed to enrich IPs with instance names: {}", e.getMessage());
        }
    }

    // ===== Inner Classes =====

    /**
     * Result of a full discovery operation.
     */
    public static class DiscoveryResult {
        private List<Server> servers = new ArrayList<>();
        private List<IpAllocation> elasticIps = new ArrayList<>();
        private boolean success;
        private String error;

        public List<Server> getServers() {
            return servers;
        }

        public void setServers(List<Server> servers) {
            this.servers = servers;
        }

        public List<IpAllocation> getElasticIps() {
            return elasticIps;
        }

        public void setElasticIps(List<IpAllocation> elasticIps) {
            this.elasticIps = elasticIps;
        }

        public boolean isSuccess() {
            return success;
        }

        public void setSuccess(boolean success) {
            this.success = success;
        }

        public String getError() {
            return error;
        }

        public void setError(String error) {
            this.error = error;
        }
    }

    /**
     * Network interface information.
     */
    public static class NetworkInterfaceInfo {
        private String networkInterfaceId;
        private String subnetId;
        private String vpcId;
        private String primaryPrivateIp;
        private List<String> privateIps = new ArrayList<>();

        public String getNetworkInterfaceId() {
            return networkInterfaceId;
        }

        public void setNetworkInterfaceId(String networkInterfaceId) {
            this.networkInterfaceId = networkInterfaceId;
        }

        public String getSubnetId() {
            return subnetId;
        }

        public void setSubnetId(String subnetId) {
            this.subnetId = subnetId;
        }

        public String getVpcId() {
            return vpcId;
        }

        public void setVpcId(String vpcId) {
            this.vpcId = vpcId;
        }

        public String getPrimaryPrivateIp() {
            return primaryPrivateIp;
        }

        public void setPrimaryPrivateIp(String primaryPrivateIp) {
            this.primaryPrivateIp = primaryPrivateIp;
        }

        public List<String> getPrivateIps() {
            return privateIps;
        }

        public void setPrivateIps(List<String> privateIps) {
            this.privateIps = privateIps;
        }
    }
}
