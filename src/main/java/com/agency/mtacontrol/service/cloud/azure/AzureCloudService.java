package com.agency.mtacontrol.service.cloud.azure;

import com.agency.mtacontrol.model.CloudProvider;
import com.agency.mtacontrol.model.IpAllocation;
import com.agency.mtacontrol.model.Server;
import com.agency.mtacontrol.service.cloud.CloudAccount;
import com.agency.mtacontrol.service.cloud.common.*;
import com.azure.core.management.Region;
import com.azure.resourcemanager.AzureResourceManager;
import com.azure.resourcemanager.compute.models.PowerState;
import com.azure.resourcemanager.compute.models.VirtualMachine;
import com.azure.resourcemanager.network.models.NetworkInterface;
import com.azure.resourcemanager.network.models.NicIpConfiguration;
import com.azure.resourcemanager.network.models.PublicIpAddress;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * Azure implementation of CloudService.
 * Manages Azure Virtual Machines and Public IP Addresses.
 */
public class AzureCloudService implements CloudService {

    private static final Logger logger = LoggerFactory.getLogger(AzureCloudService.class);
    private static final int MAX_CONCURRENT = 5;

    private final AzureCredentialsManager credentialsManager;
    private String currentRegion;
    private String defaultResourceGroup;

    public AzureCloudService(AzureCredentialsManager credentialsManager) {
        this.credentialsManager = credentialsManager;
    }

    public AzureCloudService(AzureCredentialsManager credentialsManager, String region, String resourceGroup) {
        this.credentialsManager = credentialsManager;
        this.currentRegion = region;
        this.defaultResourceGroup = resourceGroup;
    }

    @Override
    public CloudAccount.Provider getProvider() {
        return CloudAccount.Provider.AZURE;
    }

    private AzureResourceManager getAzure() {
        return credentialsManager.getAzureResourceManager();
    }

    /**
     * Public accessor for the underlying Azure SDK handle, used by surface-level
     * services that need direct SDK access (e.g. {@code AzureRenameService}'s
     * {@code DisplayName} tag write). Avoid using this from controllers — prefer
     * the operation-level methods on this service or {@link CloudService}.
     */
    public AzureResourceManager getAzureResourceManager() {
        return getAzure();
    }

    @Override
    public ConnectionTestResult testConnection() {
        return credentialsManager.testConnection();
    }

    // ==================== Server/VM Operations ====================

    @Override
    public List<Server> listServers() {
        return listServers(null);
    }

    @Override
    public List<Server> listServers(Consumer<String> progressCallback) {
        List<Server> servers = new ArrayList<>();

        try {
            if (progressCallback != null) {
                progressCallback.accept("Fetching Azure Virtual Machines...");
            }

            AzureResourceManager azure = getAzure();

            // List all VMs (optionally filter by region)
            var vmsIterable = azure.virtualMachines().list();

            for (VirtualMachine vm : vmsIterable) {
                // Filter by region if specified
                if (currentRegion != null && !vm.regionName().equalsIgnoreCase(currentRegion)) {
                    continue;
                }

                Server server = convertVmToServer(vm);
                servers.add(server);

                if (progressCallback != null) {
                    progressCallback.accept("Found VM: " + server.getLabel());
                }
            }

            logger.info("Listed {} Azure VMs", servers.size());

        } catch (Exception e) {
            logger.error("Failed to list Azure VMs", e);
            throw new RuntimeException("Failed to list Azure Virtual Machines: " + com.agency.mtacontrol.service.ErrorSuggestionEngine.friendly(e), e);
        }

        return servers;
    }

    @Override
    public Server getServer(String serverId) {
        try {
            AzureResourceManager azure = getAzure();
            VirtualMachine vm = azure.virtualMachines().getById(serverId);

            if (vm == null) {
                return null;
            }

            return convertVmToServer(vm);

        } catch (Exception e) {
            logger.error("Failed to get Azure VM: {}", serverId, e);
            return null;
        }
    }

    @Override
    public OperationResult startServer(String serverId) {
        try {
            logger.info("Starting Azure VM: {}", serverId);

            AzureResourceManager azure = getAzure();
            VirtualMachine vm = azure.virtualMachines().getById(serverId);

            if (vm == null) {
                return OperationResult.failure("VM not found: " + serverId);
            }

            vm.start();

            logger.info("Started Azure VM: {}", vm.name());
            return OperationResult.success("VM started successfully", serverId);

        } catch (Exception e) {
            logger.error("Failed to start Azure VM: {}", serverId, e);
            return OperationResult.failure("Failed to start VM: " + e.getMessage(), e);
        }
    }

    @Override
    public OperationResult stopServer(String serverId, boolean force) {
        try {
            logger.info("Stopping Azure VM: {} (force={})", serverId, force);

            AzureResourceManager azure = getAzure();
            VirtualMachine vm = azure.virtualMachines().getById(serverId);

            if (vm == null) {
                return OperationResult.failure("VM not found: " + serverId);
            }

            if (force) {
                vm.powerOff();  // Immediate power off
            } else {
                vm.deallocate(); // Graceful shutdown and deallocate
            }

            logger.info("Stopped Azure VM: {}", vm.name());
            return OperationResult.success("VM stopped successfully", serverId);

        } catch (Exception e) {
            logger.error("Failed to stop Azure VM: {}", serverId, e);
            return OperationResult.failure("Failed to stop VM: " + e.getMessage(), e);
        }
    }

    @Override
    public OperationResult rebootServer(String serverId) {
        try {
            logger.info("Rebooting Azure VM: {}", serverId);

            AzureResourceManager azure = getAzure();
            VirtualMachine vm = azure.virtualMachines().getById(serverId);

            if (vm == null) {
                return OperationResult.failure("VM not found: " + serverId);
            }

            vm.restart();

            logger.info("Rebooted Azure VM: {}", vm.name());
            return OperationResult.success("VM rebooted successfully", serverId);

        } catch (Exception e) {
            logger.error("Failed to reboot Azure VM: {}", serverId, e);
            return OperationResult.failure("Failed to reboot VM: " + e.getMessage(), e);
        }
    }

    @Override
    public OperationResult createServer(ServerCreationConfig config) {
        try {
            config.validate();
            logger.info("Creating Azure VM: {} in resource group: {}", config.getName(), config.getResourceGroup());

            AzureResourceManager azure = getAzure();
            String resourceGroup = config.getResourceGroup() != null ? config.getResourceGroup() : defaultResourceGroup;
            String region = config.getRegion() != null ? config.getRegion() : currentRegion;

            if (resourceGroup == null || resourceGroup.isBlank()) {
                return OperationResult.failure("Resource group is required for Azure VM creation");
            }
            if (region == null || region.isBlank()) {
                region = "eastus";
            }

            // Use the simple fluent API for VM creation
            VirtualMachine vm = azure.virtualMachines()
                    .define(config.getName())
                    .withRegion(region)
                    .withExistingResourceGroup(resourceGroup)
                    .withNewPrimaryNetwork("10.0.0.0/24")
                    .withPrimaryPrivateIPAddressDynamic()
                    .withoutPrimaryPublicIPAddress()
                    .withPopularLinuxImage(com.azure.resourcemanager.compute.models.KnownLinuxVirtualMachineImage.UBUNTU_SERVER_18_04_LTS)
                    .withRootUsername(config.getAdminUsername())
                    .withRootPassword(config.getAdminPassword())
                    .withSize(config.getInstanceType())
                    .create();

            logger.info("Created Azure VM: {} (ID: {})", vm.name(), vm.id());
            return OperationResult.success("VM created successfully: " + vm.name(), vm.id());

        } catch (IllegalArgumentException e) {
            logger.error("Invalid VM creation config", e);
            return OperationResult.failure("Invalid configuration: " + e.getMessage());
        } catch (Exception e) {
            logger.error("Failed to create Azure VM: {}", config.getName(), e);
            return OperationResult.failure("Failed to create VM: " + e.getMessage(), e);
        }
    }

    @Override
    public OperationResult deleteServer(String serverId) {
        try {
            logger.info("Deleting Azure VM: {}", serverId);

            AzureResourceManager azure = getAzure();
            VirtualMachine vm = azure.virtualMachines().getById(serverId);

            if (vm == null) {
                return OperationResult.failure("VM not found: " + serverId);
            }

            String vmName = vm.name();
            String resourceGroup = vm.resourceGroupName();

            // Get associated resources before deletion
            List<String> nicIds = new ArrayList<>(vm.networkInterfaceIds());
            String osDiskId = vm.osDiskId();

            // Delete the VM
            azure.virtualMachines().deleteById(serverId);
            logger.info("Deleted Azure VM: {}", vmName);

            // Optionally delete associated NICs and their public IPs
            for (String nicId : nicIds) {
                try {
                    NetworkInterface nic = azure.networkInterfaces().getById(nicId);
                    if (nic != null) {
                        // Get public IP before deleting NIC
                        PublicIpAddress pip = nic.primaryIPConfiguration().getPublicIpAddress();

                        azure.networkInterfaces().deleteById(nicId);
                        logger.info("Deleted NIC: {}", nicId);

                        // Delete public IP if it exists
                        if (pip != null) {
                            azure.publicIpAddresses().deleteById(pip.id());
                            logger.info("Deleted Public IP: {}", pip.ipAddress());
                        }
                    }
                } catch (Exception e) {
                    logger.warn("Failed to delete NIC {}: {}", nicId, e.getMessage());
                }
            }

            // Optionally delete OS disk
            if (osDiskId != null) {
                try {
                    azure.disks().deleteById(osDiskId);
                    logger.info("Deleted OS disk: {}", osDiskId);
                } catch (Exception e) {
                    logger.warn("Failed to delete OS disk {}: {}", osDiskId, e.getMessage());
                }
            }

            return OperationResult.success("VM deleted successfully: " + vmName, serverId);

        } catch (Exception e) {
            logger.error("Failed to delete Azure VM: {}", serverId, e);
            return OperationResult.failure("Failed to delete VM: " + e.getMessage(), e);
        }
    }

    // ==================== Public IP Operations ====================

    @Override
    public List<CloudPublicIP> listPublicIPs() {
        List<CloudPublicIP> publicIPs = new ArrayList<>();

        try {
            AzureResourceManager azure = getAzure();

            for (PublicIpAddress pip : azure.publicIpAddresses().list()) {
                // Filter by region if specified
                if (currentRegion != null && !pip.regionName().equalsIgnoreCase(currentRegion)) {
                    continue;
                }

                CloudPublicIP cloudIP = convertPublicIpToCloudIP(pip);
                publicIPs.add(cloudIP);
            }

            logger.info("Listed {} Azure Public IPs", publicIPs.size());

        } catch (Exception e) {
            logger.error("Failed to list Azure Public IPs", e);
            throw new RuntimeException("Failed to list Azure Public IPs: " + com.agency.mtacontrol.service.ErrorSuggestionEngine.friendly(e), e);
        }

        return publicIPs;
    }

    @Override
    public AllocationResult allocatePublicIP() {
        try {
            AzureResourceManager azure = getAzure();

            String resourceGroup = getResourceGroupForAllocation();
            String region = currentRegion != null ? currentRegion : "eastus";
            String ipName = "pip-" + System.currentTimeMillis();

            logger.info("Allocating Azure Public IP: {} in {} / {}", ipName, resourceGroup, region);

            PublicIpAddress publicIp = azure.publicIpAddresses()
                    .define(ipName)
                    .withRegion(region)
                    .withExistingResourceGroup(resourceGroup)
                    .withDynamicIP()  // Or .withStaticIP() for static
                    .create();

            logger.info("Allocated Azure Public IP: {} ({})", publicIp.ipAddress(), publicIp.id());

            return AllocationResult.success(publicIp.id(), publicIp.ipAddress());

        } catch (Exception e) {
            logger.error("Failed to allocate Azure Public IP", e);
            return AllocationResult.failure("Failed to allocate Public IP: " + e.getMessage(), e);
        }
    }

    @Override
    public List<AllocationResult> allocatePublicIPs(int count, Consumer<Integer> progressCallback) {
        List<AllocationResult> results = new CopyOnWriteArrayList<>();
        AtomicInteger completed = new AtomicInteger(0);

        ExecutorService executor = Executors.newFixedThreadPool(Math.min(count, MAX_CONCURRENT));

        try {
            for (int i = 0; i < count; i++) {
                executor.submit(() -> {
                    AllocationResult result = allocatePublicIP();
                    results.add(result);

                    int done = completed.incrementAndGet();
                    if (progressCallback != null) {
                        progressCallback.accept(done);
                    }
                });
            }

            executor.shutdown();
            executor.awaitTermination(5, TimeUnit.MINUTES);

        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            logger.error("IP allocation interrupted", e);
        }

        return results;
    }

    @Override
    public OperationResult releasePublicIP(String allocationId) {
        try {
            logger.info("Releasing Azure Public IP: {}", allocationId);

            AzureResourceManager azure = getAzure();
            azure.publicIpAddresses().deleteById(allocationId);

            logger.info("Released Azure Public IP: {}", allocationId);
            return OperationResult.success("Public IP released successfully", allocationId);

        } catch (Exception e) {
            logger.error("Failed to release Azure Public IP: {}", allocationId, e);
            return OperationResult.failure("Failed to release Public IP: " + e.getMessage(), e);
        }
    }

    @Override
    public AssociationResult associatePublicIP(String allocationId, String serverId) {
        try {
            logger.info("Associating Azure Public IP {} with VM {}", allocationId, serverId);

            AzureResourceManager azure = getAzure();

            PublicIpAddress pip = azure.publicIpAddresses().getById(allocationId);
            if (pip == null) {
                return AssociationResult.failure("Public IP not found: " + allocationId);
            }

            VirtualMachine vm = azure.virtualMachines().getById(serverId);
            if (vm == null) {
                return AssociationResult.failure("VM not found: " + serverId);
            }

            // Get the primary NIC of the VM
            NetworkInterface primaryNic = vm.getPrimaryNetworkInterface();
            if (primaryNic == null) {
                return AssociationResult.failure("VM has no primary network interface");
            }

            // Update the primary IP configuration to use this public IP
            String ipConfigName = primaryNic.primaryIPConfiguration().name();
            primaryNic.update()
                    .updateIPConfiguration(ipConfigName)
                    .withExistingPublicIpAddress(pip)
                    .parent()
                    .apply();

            logger.info("Associated Azure Public IP {} with VM {}", pip.ipAddress(), vm.name());

            return AssociationResult.success(
                    primaryNic.primaryIPConfiguration().name(),
                    pip.ipAddress(),
                    serverId
            );

        } catch (Exception e) {
            logger.error("Failed to associate Azure Public IP", e);
            return AssociationResult.failure("Failed to associate Public IP: " + e.getMessage(), e);
        }
    }

    @Override
    public OperationResult disassociatePublicIP(String associationId) {
        try {
            logger.info("Disassociating Azure Public IP: {}", associationId);

            AzureResourceManager azure = getAzure();

            // In Azure, associationId is the Public IP resource ID
            PublicIpAddress pip = azure.publicIpAddresses().getById(associationId);
            if (pip == null) {
                return OperationResult.failure("Public IP not found: " + associationId);
            }

            // Check if it's associated with a NIC
            if (pip.hasAssignedNetworkInterface()) {
                NicIpConfiguration ipConfig = pip.getAssignedNetworkInterfaceIPConfiguration();
                if (ipConfig != null) {
                    NetworkInterface nic = azure.networkInterfaces().getById(ipConfig.parent().id());

                    if (nic != null) {
                        // Remove the public IP from the NIC's IP configuration
                        nic.update()
                                .updateIPConfiguration(ipConfig.name())
                                .withoutPublicIpAddress()
                                .parent()
                                .apply();
                    }
                }
            }

            logger.info("Disassociated Azure Public IP: {}", pip.ipAddress());
            return OperationResult.success("Public IP disassociated successfully", associationId);

        } catch (Exception e) {
            logger.error("Failed to disassociate Azure Public IP: {}", associationId, e);
            return OperationResult.failure("Failed to disassociate Public IP: " + e.getMessage(), e);
        }
    }

    // ==================== Secondary IP Operations ====================

    @Override
    public List<CloudSecondaryIP> listSecondaryIPs(String serverId) {
        List<CloudSecondaryIP> secondaryIPs = new ArrayList<>();

        try {
            AzureResourceManager azure = getAzure();
            VirtualMachine vm = azure.virtualMachines().getById(serverId);

            if (vm == null) {
                return secondaryIPs;
            }

            // Get all NICs for this VM
            for (String nicId : vm.networkInterfaceIds()) {
                NetworkInterface nic = azure.networkInterfaces().getById(nicId);
                if (nic == null) continue;

                for (NicIpConfiguration ipConfig : nic.ipConfigurations().values()) {
                    CloudSecondaryIP secIP = new CloudSecondaryIP(CloudAccount.Provider.AZURE)
                            .withPrivateIp(ipConfig.privateIpAddress())
                            .withServerId(serverId)
                            .withNetworkInterfaceId(nic.id())
                            .withIpConfigurationId(ipConfig.name())
                            .withPrimary(ipConfig.isPrimary());

                    // Check if this IP config has a public IP
                    PublicIpAddress pubIp = ipConfig.getPublicIpAddress();
                    if (pubIp != null) {
                        secIP.withPublicIp(pubIp.ipAddress());
                    }

                    secondaryIPs.add(secIP);
                }
            }

            logger.info("Listed {} IP configurations for VM {}", secondaryIPs.size(), serverId);

        } catch (Exception e) {
            logger.error("Failed to list secondary IPs for VM: {}", serverId, e);
        }

        return secondaryIPs;
    }

    @Override
    public OperationResult addSecondaryIP(String serverId) {
        // Note: Adding secondary IPs to Azure NICs requires creating a new NIC IP configuration
        // This is a more complex operation in Azure - for now, return not supported
        // Users can use Azure Portal or CLI for this operation
        logger.warn("Adding secondary IPs via API is not yet fully implemented for Azure");
        return OperationResult.failure("Adding secondary IPs is not yet supported for Azure VMs. Please use Azure Portal or CLI.");
    }

    @Override
    public OperationResult removeSecondaryIP(String serverId, String privateIP) {
        try {
            logger.info("Removing secondary IP {} from Azure VM: {}", privateIP, serverId);

            AzureResourceManager azure = getAzure();
            VirtualMachine vm = azure.virtualMachines().getById(serverId);

            if (vm == null) {
                return OperationResult.failure("VM not found: " + serverId);
            }

            NetworkInterface primaryNic = vm.getPrimaryNetworkInterface();
            if (primaryNic == null) {
                return OperationResult.failure("VM has no primary network interface");
            }

            // Find the IP configuration with this private IP
            String configToRemove = null;
            for (NicIpConfiguration ipConfig : primaryNic.ipConfigurations().values()) {
                if (privateIP.equals(ipConfig.privateIpAddress()) && !ipConfig.isPrimary()) {
                    configToRemove = ipConfig.name();
                    break;
                }
            }

            if (configToRemove == null) {
                return OperationResult.failure("Secondary IP not found or is primary: " + privateIP);
            }

            // Remove the IP configuration
            primaryNic.update()
                    .withoutIPConfiguration(configToRemove)
                    .apply();

            logger.info("Removed secondary IP {} from VM {}", privateIP, vm.name());
            return OperationResult.success("Secondary IP removed: " + privateIP, configToRemove);

        } catch (Exception e) {
            logger.error("Failed to remove secondary IP from VM: {}", serverId, e);
            return OperationResult.failure("Failed to remove secondary IP: " + e.getMessage(), e);
        }
    }

    // ==================== Bulk Operations ====================

    @Override
    public BulkOperationResult startServers(List<String> serverIds, Consumer<Integer> progressCallback) {
        return executeBulkOperation(serverIds, progressCallback, this::startServer);
    }

    @Override
    public BulkOperationResult stopServers(List<String> serverIds, boolean force, Consumer<Integer> progressCallback) {
        return executeBulkOperation(serverIds, progressCallback, id -> stopServer(id, force));
    }

    @Override
    public BulkOperationResult releasePublicIPs(List<String> allocationIds, Consumer<Integer> progressCallback) {
        return executeBulkOperation(allocationIds, progressCallback, this::releasePublicIP);
    }

    private BulkOperationResult executeBulkOperation(
            List<String> ids,
            Consumer<Integer> progressCallback,
            java.util.function.Function<String, OperationResult> operation) {

        List<OperationResult> results = new CopyOnWriteArrayList<>();
        AtomicInteger completed = new AtomicInteger(0);

        ExecutorService executor = Executors.newFixedThreadPool(Math.min(ids.size(), MAX_CONCURRENT));

        try {
            for (String id : ids) {
                executor.submit(() -> {
                    OperationResult result = operation.apply(id);
                    results.add(result);

                    int done = completed.incrementAndGet();
                    if (progressCallback != null) {
                        progressCallback.accept(done);
                    }
                });
            }

            executor.shutdown();
            executor.awaitTermination(10, TimeUnit.MINUTES);

        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            logger.error("Bulk operation interrupted", e);
        }

        return BulkOperationResult.from(ids.size(), results);
    }

    // ==================== Region Operations ====================

    @Override
    public List<CloudRegion> listRegions() {
        List<CloudRegion> regions = new ArrayList<>();

        // Azure regions
        for (Region region : Region.values()) {
            regions.add(new CloudRegion(
                    CloudAccount.Provider.AZURE,
                    region.name(),
                    region.label(),
                    getGeographicArea(region.name())
            ));
        }

        return regions;
    }

    @Override
    public String getCurrentRegion() {
        return currentRegion;
    }

    @Override
    public void setRegion(String region) {
        this.currentRegion = region;
    }

    public void setDefaultResourceGroup(String resourceGroup) {
        this.defaultResourceGroup = resourceGroup;
    }

    // ==================== Helper Methods ====================

    private Server convertVmToServer(VirtualMachine vm) {
        Server server = new Server();
        server.setId(vm.id());
        // DisplayName tag (set by AzureRenameService) overrides the VM resource name
        // for UI purposes; falls back to vm.name() when unset.
        Map<String, String> tags = vm.tags();
        String displayName = tags != null ? tags.get(com.agency.mtacontrol.service.rename.AzureRenameService.DISPLAY_NAME_TAG) : null;
        server.setLabel(displayName != null && !displayName.isBlank() ? displayName : vm.name());
        server.setProvider(CloudProvider.AZURE);
        server.setRegion(vm.regionName());
        server.setInstanceType(vm.size().toString());

        // Get power state
        PowerState powerState = vm.powerState();
        if (powerState == PowerState.RUNNING) {
            server.setInstanceState(Server.Status.RUNNING);
        } else if (powerState == PowerState.STOPPED || powerState == PowerState.DEALLOCATED) {
            server.setInstanceState(Server.Status.STOPPED);
        } else if (powerState == PowerState.STARTING) {
            server.setInstanceState(Server.Status.PENDING);
        } else {
            server.setInstanceState(Server.Status.UNKNOWN);
        }

        // Get network info from primary NIC
        try {
            NetworkInterface primaryNic = vm.getPrimaryNetworkInterface();
            if (primaryNic != null) {
                NicIpConfiguration primaryIpConfig = primaryNic.primaryIPConfiguration();
                if (primaryIpConfig != null) {
                    server.setPrimaryPrivateIp(primaryIpConfig.privateIpAddress());

                    PublicIpAddress publicIp = primaryIpConfig.getPublicIpAddress();
                    if (publicIp != null) {
                        server.setPrimaryPublicIp(publicIp.ipAddress());
                    }
                }

                // Get secondary IPs as IpAllocation objects
                List<IpAllocation> secondaryIps = new ArrayList<>();
                for (NicIpConfiguration ipConfig : primaryNic.ipConfigurations().values()) {
                    if (!ipConfig.isPrimary()) {
                        IpAllocation allocation = new IpAllocation();
                        allocation.setPrivateIp(ipConfig.privateIpAddress());
                        allocation.setNetworkInterfaceId(primaryNic.id());
                        allocation.setInstanceId(vm.id());
                        allocation.setInstanceName(vm.name());

                        PublicIpAddress secPublicIp = ipConfig.getPublicIpAddress();
                        if (secPublicIp != null) {
                            allocation.setPublicIp(secPublicIp.ipAddress());
                            allocation.setAllocationId(secPublicIp.id());
                        }

                        secondaryIps.add(allocation);
                    }
                }
                server.setSecondaryIps(secondaryIps);
            }
        } catch (Exception e) {
            logger.warn("Failed to get network info for VM: {}", vm.name(), e);
        }

        // Azure-specific: store resource group in subnetId field for now
        server.setSubnetId(vm.resourceGroupName());

        return server;
    }

    private CloudPublicIP convertPublicIpToCloudIP(PublicIpAddress pip) {
        CloudPublicIP cloudIP = new CloudPublicIP(CloudAccount.Provider.AZURE)
                .withAllocationId(pip.id())
                .withPublicIp(pip.ipAddress())
                .withRegion(pip.regionName())
                .withResourceGroup(pip.resourceGroupName());

        // Check if associated
        if (pip.hasAssignedNetworkInterface()) {
            cloudIP.withAssociated(true);

            try {
                NicIpConfiguration ipConfig = pip.getAssignedNetworkInterfaceIPConfiguration();
                if (ipConfig != null) {
                    cloudIP.withNetworkInterfaceId(ipConfig.parent().id());
                    cloudIP.withAssociationId(ipConfig.name());
                    cloudIP.withPrivateIp(ipConfig.privateIpAddress());

                    // Try to get the VM name
                    NetworkInterface nic = ipConfig.parent();
                    if (nic.virtualMachineId() != null) {
                        cloudIP.withServerId(nic.virtualMachineId());
                        // Extract VM name from ID
                        String vmId = nic.virtualMachineId();
                        int lastSlash = vmId.lastIndexOf('/');
                        if (lastSlash >= 0) {
                            cloudIP.withServerName(vmId.substring(lastSlash + 1));
                        }
                    }
                }
            } catch (Exception e) {
                logger.warn("Failed to get association details for Public IP: {}", pip.ipAddress(), e);
            }
        } else {
            cloudIP.withAssociated(false);
        }

        // Check for reverse DNS
        if (pip.reverseFqdn() != null && !pip.reverseFqdn().isBlank()) {
            cloudIP.withReverseDnsRecord(pip.reverseFqdn());
        }

        return cloudIP;
    }

    private String getResourceGroupForAllocation() {
        if (defaultResourceGroup != null && !defaultResourceGroup.isBlank()) {
            return defaultResourceGroup;
        }

        // Try to get first available resource group
        try {
            AzureResourceManager azure = getAzure();
            var rg = azure.resourceGroups().list().stream().findFirst();
            if (rg.isPresent()) {
                return rg.get().name();
            }
        } catch (Exception e) {
            logger.warn("Failed to get default resource group", e);
        }

        throw new IllegalStateException("No resource group configured and none available");
    }

    private String getGeographicArea(String regionName) {
        if (regionName == null) return "Unknown";

        String lower = regionName.toLowerCase();
        if (lower.contains("us") || lower.contains("america")) return "Americas";
        if (lower.contains("europe") || lower.contains("uk") || lower.contains("france") || lower.contains("germany")) return "Europe";
        if (lower.contains("asia") || lower.contains("japan") || lower.contains("korea") || lower.contains("india") || lower.contains("china")) return "Asia Pacific";
        if (lower.contains("australia")) return "Australia";
        if (lower.contains("brazil") || lower.contains("south")) return "South America";
        if (lower.contains("africa")) return "Africa";
        if (lower.contains("middle") || lower.contains("uae") || lower.contains("qatar")) return "Middle East";

        return "Global";
    }
}
