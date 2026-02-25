package com.agency.mtacontrol.service.cloud.common;

import com.agency.mtacontrol.model.Server;
import com.agency.mtacontrol.service.cloud.CloudAccount;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/**
 * Common interface for cloud provider operations.
 * Abstracts AWS, Azure, and future cloud providers behind a unified API.
 */
public interface CloudService {

    /**
     * Get the cloud provider type for this service.
     */
    CloudAccount.Provider getProvider();

    /**
     * Test connection to the cloud provider.
     *
     * @return ConnectionTestResult with success status and details
     */
    ConnectionTestResult testConnection();

    // ==================== Server/Instance Operations ====================

    /**
     * List all servers/instances in the configured region.
     *
     * @return List of servers
     */
    List<Server> listServers();

    /**
     * List all servers/instances with progress callback.
     *
     * @param progressCallback Callback for progress updates
     * @return List of servers
     */
    List<Server> listServers(Consumer<String> progressCallback);

    /**
     * Get details of a specific server.
     *
     * @param serverId Server/Instance ID
     * @return Server details or null if not found
     */
    Server getServer(String serverId);

    /**
     * Start a server/instance.
     *
     * @param serverId Server/Instance ID
     * @return Operation result
     */
    OperationResult startServer(String serverId);

    /**
     * Stop a server/instance.
     *
     * @param serverId Server/Instance ID
     * @param force    Force stop (unsafe)
     * @return Operation result
     */
    OperationResult stopServer(String serverId, boolean force);

    /**
     * Reboot a server/instance.
     *
     * @param serverId Server/Instance ID
     * @return Operation result
     */
    OperationResult rebootServer(String serverId);

    /**
     * Create a new server/instance.
     *
     * @param config Server creation configuration
     * @return Operation result with the new server ID
     */
    default OperationResult createServer(ServerCreationConfig config) {
        return OperationResult.failure("Create server not supported by this provider");
    }

    /**
     * Delete/terminate a server/instance.
     *
     * @param serverId Server/Instance ID
     * @return Operation result
     */
    default OperationResult deleteServer(String serverId) {
        return OperationResult.failure("Delete server not supported by this provider");
    }

    // ==================== Public IP Operations ====================

    /**
     * List all public IPs.
     *
     * @return List of public IP allocations
     */
    List<CloudPublicIP> listPublicIPs();

    /**
     * Allocate a new public IP address.
     *
     * @return Allocation result with the new IP details
     */
    AllocationResult allocatePublicIP();

    /**
     * Allocate multiple public IPs.
     *
     * @param count Number of IPs to allocate
     * @param progressCallback Progress callback
     * @return List of allocation results
     */
    List<AllocationResult> allocatePublicIPs(int count, Consumer<Integer> progressCallback);

    /**
     * Release a public IP address.
     *
     * @param allocationId The allocation ID (AWS) or resource ID (Azure)
     * @return Operation result
     */
    OperationResult releasePublicIP(String allocationId);

    /**
     * Associate a public IP with a server.
     *
     * @param allocationId The allocation ID
     * @param serverId     The server/instance ID
     * @return Association result
     */
    AssociationResult associatePublicIP(String allocationId, String serverId);

    /**
     * Disassociate a public IP from its current server.
     *
     * @param associationId The association ID (AWS) or public IP resource ID (Azure)
     * @return Operation result
     */
    OperationResult disassociatePublicIP(String associationId);

    // ==================== Secondary IP Operations ====================

    /**
     * List secondary IPs for a server.
     *
     * @param serverId The server ID
     * @return List of secondary IPs
     */
    List<CloudSecondaryIP> listSecondaryIPs(String serverId);

    /**
     * Add a secondary private IP to a server.
     *
     * @param serverId Server/Instance ID
     * @return The new secondary IP address
     */
    OperationResult addSecondaryIP(String serverId);

    /**
     * Remove a secondary private IP from a server.
     *
     * @param serverId  Server/Instance ID
     * @param privateIP The private IP to remove
     * @return Operation result
     */
    OperationResult removeSecondaryIP(String serverId, String privateIP);

    // ==================== Async Operations ====================

    /**
     * List servers asynchronously.
     *
     * @return CompletableFuture with list of servers
     */
    default CompletableFuture<List<Server>> listServersAsync() {
        return CompletableFuture.supplyAsync(this::listServers);
    }

    /**
     * List public IPs asynchronously.
     *
     * @return CompletableFuture with list of public IPs
     */
    default CompletableFuture<List<CloudPublicIP>> listPublicIPsAsync() {
        return CompletableFuture.supplyAsync(this::listPublicIPs);
    }

    // ==================== Bulk Operations ====================

    /**
     * Start multiple servers in parallel.
     *
     * @param serverIds        List of server IDs
     * @param progressCallback Progress callback (current count)
     * @return Bulk operation result
     */
    BulkOperationResult startServers(List<String> serverIds, Consumer<Integer> progressCallback);

    /**
     * Stop multiple servers in parallel.
     *
     * @param serverIds        List of server IDs
     * @param force            Force stop
     * @param progressCallback Progress callback
     * @return Bulk operation result
     */
    BulkOperationResult stopServers(List<String> serverIds, boolean force, Consumer<Integer> progressCallback);

    /**
     * Release multiple public IPs in parallel.
     *
     * @param allocationIds    List of allocation IDs
     * @param progressCallback Progress callback
     * @return Bulk operation result
     */
    BulkOperationResult releasePublicIPs(List<String> allocationIds, Consumer<Integer> progressCallback);

    // ==================== Region Operations ====================

    /**
     * List available regions for this provider.
     *
     * @return List of available regions
     */
    List<CloudRegion> listRegions();

    /**
     * Get the currently configured region.
     *
     * @return Current region string
     */
    String getCurrentRegion();

    /**
     * Set the region for operations.
     *
     * @param region Region identifier
     */
    void setRegion(String region);
}
