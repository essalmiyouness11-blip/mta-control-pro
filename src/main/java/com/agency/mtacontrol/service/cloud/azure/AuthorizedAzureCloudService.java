package com.agency.mtacontrol.service.cloud.azure;

import com.agency.mtacontrol.model.Server;
import com.agency.mtacontrol.security.AuthorizationContext;
import com.agency.mtacontrol.security.AuthorizationException;
import com.agency.mtacontrol.security.Permission;
import com.agency.mtacontrol.service.cloud.CloudAccount;
import com.agency.mtacontrol.service.cloud.common.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

/**
 * Authorization decorator for AzureCloudService.
 * Wraps the underlying service with permission and scope checks at two levels:
 * 1. Application-level (user permissions in MTA Control Center)
 * 2. Azure-level (Azure RBAC permissions for the connected credentials)
 * All operations are audited.
 */
public class AuthorizedAzureCloudService implements CloudService {

    private static final Logger log = LoggerFactory.getLogger(AuthorizedAzureCloudService.class);

    private final AzureCloudService delegate;
    private final CloudOperationAuditService auditService;
    private final String subscriptionId;
    private final String defaultResourceGroup;

    private AuthorizationContext authContext;
    private AzureRBACValidator azureRbacValidator;
    private boolean enforceAzureRbac = true; // Enable Azure-level RBAC checks

    public AuthorizedAzureCloudService(AzureCloudService delegate,
                                        String subscriptionId,
                                        String defaultResourceGroup) {
        this.delegate = delegate;
        this.auditService = CloudOperationAuditService.getInstance();
        this.subscriptionId = subscriptionId;
        this.defaultResourceGroup = defaultResourceGroup;
    }

    /**
     * Set the Azure RBAC validator for Azure-level permission checks.
     */
    public void setAzureRbacValidator(AzureRBACValidator validator) {
        this.azureRbacValidator = validator;
    }

    /**
     * Enable or disable Azure-level RBAC enforcement.
     */
    public void setEnforceAzureRbac(boolean enforce) {
        this.enforceAzureRbac = enforce;
    }

    /**
     * Check if Azure RBAC enforcement is enabled.
     */
    public boolean isEnforceAzureRbac() {
        return enforceAzureRbac;
    }

    /**
     * Get the Azure RBAC permission summary for the connected credentials.
     */
    public AzureRBACValidator.AzurePermissionSummary getAzurePermissionSummary() {
        if (azureRbacValidator == null) {
            return null;
        }
        return azureRbacValidator.getPermissionSummary();
    }

    /**
     * Set the authorization context for subsequent operations.
     */
    public void setAuthorizationContext(AuthorizationContext context) {
        this.authContext = context;
    }

    /**
     * Get the current authorization context.
     */
    public AuthorizationContext getAuthorizationContext() {
        if (authContext == null) {
            authContext = AuthorizationContext.fromCurrentSession();
        }
        return authContext;
    }

    // ==================== Authorization Helpers ====================

    private void requireAuthorization(Permission permission, String resourceGroup) {
        AuthorizationContext ctx = getAuthorizationContext();

        // 1. Check application-level permission (user's MTA Control Center permissions)
        if (!ctx.hasPermission(permission)) {
            auditService.logAuthorizationDenied(permission,
                    "Missing application permission: " + permission.getCode(),
                    permission.getDisplayName(), resourceGroup);
            throw AuthorizationException.permissionDenied(permission);
        }

        // 2. Check application-level scope restriction
        if (resourceGroup != null && !ctx.isResourceGroupAllowed(resourceGroup)) {
            auditService.logScopeViolation(permission.getDisplayName(),
                    resourceGroup, subscriptionId,
                    "Resource group not in allowed scope");
            throw AuthorizationException.scopeViolation(resourceGroup, subscriptionId);
        }

        // 3. Check Azure-level RBAC permission (credentials' Azure permissions)
        if (enforceAzureRbac && azureRbacValidator != null) {
            String resourceScope = resourceGroup != null ?
                    "/subscriptions/" + subscriptionId + "/resourceGroups/" + resourceGroup :
                    "/subscriptions/" + subscriptionId;

            if (!azureRbacValidator.hasAzurePermission(permission, resourceScope)) {
                String suggestion = azureRbacValidator.getSuggestedRoleForPermission(permission);
                auditService.logAuthorizationDenied(permission,
                        "Azure RBAC denied - suggest assigning '" + suggestion + "' role",
                        permission.getDisplayName(), resourceGroup);
                throw AuthorizationException.azureRbacDenied(
                        permission.getDisplayName(),
                        "Assign the '" + suggestion + "' role to the Azure credentials"
                );
            }
        }
    }

    private CloudOperationAuditEntry startAudit(String operation, Permission permission,
                                                  String resourceGroup, List<String> targets) {
        return auditService.logOperationStart(operation, permission,
                CloudAccount.Provider.AZURE, subscriptionId, resourceGroup, targets);
    }

    private void completeAudit(CloudOperationAuditEntry entry, boolean success,
                                String error, long startTime) {
        long duration = System.currentTimeMillis() - startTime;
        auditService.logOperationComplete(entry, success, error, duration);
    }

    // ==================== CloudService Implementation ====================

    @Override
    public CloudAccount.Provider getProvider() {
        return delegate.getProvider();
    }

    @Override
    public ConnectionTestResult testConnection() {
        // No authorization required for connection test
        return delegate.testConnection();
    }

    @Override
    public List<Server> listServers() {
        requireAuthorization(Permission.AZURE_VM_VIEW, null);
        return delegate.listServers();
    }

    @Override
    public List<Server> listServers(Consumer<String> progressCallback) {
        requireAuthorization(Permission.AZURE_VM_VIEW, null);
        return delegate.listServers(progressCallback);
    }

    @Override
    public Server getServer(String serverId) {
        requireAuthorization(Permission.AZURE_VM_VIEW, getResourceGroupFromId(serverId));
        return delegate.getServer(serverId);
    }

    @Override
    public OperationResult startServer(String serverId) {
        String resourceGroup = getResourceGroupFromId(serverId);
        requireAuthorization(Permission.AZURE_VM_START, resourceGroup);

        CloudOperationAuditEntry audit = startAudit("startServer", Permission.AZURE_VM_START,
                resourceGroup, Collections.singletonList(serverId));
        long startTime = System.currentTimeMillis();

        try {
            OperationResult result = delegate.startServer(serverId);
            completeAudit(audit, result.isSuccess(), result.getMessage(), startTime);
            return result;
        } catch (Exception e) {
            completeAudit(audit, false, e.getMessage(), startTime);
            throw e;
        }
    }

    @Override
    public OperationResult stopServer(String serverId, boolean force) {
        String resourceGroup = getResourceGroupFromId(serverId);
        requireAuthorization(Permission.AZURE_VM_STOP, resourceGroup);

        CloudOperationAuditEntry audit = startAudit("stopServer", Permission.AZURE_VM_STOP,
                resourceGroup, Collections.singletonList(serverId));
        long startTime = System.currentTimeMillis();

        try {
            OperationResult result = delegate.stopServer(serverId, force);
            completeAudit(audit, result.isSuccess(), result.getMessage(), startTime);
            return result;
        } catch (Exception e) {
            completeAudit(audit, false, e.getMessage(), startTime);
            throw e;
        }
    }

    @Override
    public OperationResult rebootServer(String serverId) {
        String resourceGroup = getResourceGroupFromId(serverId);
        requireAuthorization(Permission.AZURE_VM_REBOOT, resourceGroup);

        CloudOperationAuditEntry audit = startAudit("rebootServer", Permission.AZURE_VM_REBOOT,
                resourceGroup, Collections.singletonList(serverId));
        long startTime = System.currentTimeMillis();

        try {
            OperationResult result = delegate.rebootServer(serverId);
            completeAudit(audit, result.isSuccess(), result.getMessage(), startTime);
            return result;
        } catch (Exception e) {
            completeAudit(audit, false, e.getMessage(), startTime);
            throw e;
        }
    }

    @Override
    public OperationResult createServer(ServerCreationConfig config) {
        String resourceGroup = config.getResourceGroup() != null ? config.getResourceGroup() : defaultResourceGroup;
        requireAuthorization(Permission.AZURE_VM_CREATE, resourceGroup);

        CloudOperationAuditEntry audit = startAudit("createServer", Permission.AZURE_VM_CREATE,
                resourceGroup, Collections.singletonList(config.getName()));
        long startTime = System.currentTimeMillis();

        try {
            OperationResult result = delegate.createServer(config);
            completeAudit(audit, result.isSuccess(), result.getMessage(), startTime);
            return result;
        } catch (Exception e) {
            completeAudit(audit, false, e.getMessage(), startTime);
            throw e;
        }
    }

    @Override
    public OperationResult deleteServer(String serverId) {
        String resourceGroup = getResourceGroupFromId(serverId);
        requireAuthorization(Permission.AZURE_VM_DELETE, resourceGroup);

        CloudOperationAuditEntry audit = startAudit("deleteServer", Permission.AZURE_VM_DELETE,
                resourceGroup, Collections.singletonList(serverId));
        long startTime = System.currentTimeMillis();

        try {
            OperationResult result = delegate.deleteServer(serverId);
            completeAudit(audit, result.isSuccess(), result.getMessage(), startTime);
            return result;
        } catch (Exception e) {
            completeAudit(audit, false, e.getMessage(), startTime);
            throw e;
        }
    }

    @Override
    public List<CloudPublicIP> listPublicIPs() {
        requireAuthorization(Permission.AZURE_IP_VIEW, null);
        return delegate.listPublicIPs();
    }

    @Override
    public AllocationResult allocatePublicIP() {
        requireAuthorization(Permission.AZURE_IP_ALLOCATE, defaultResourceGroup);

        CloudOperationAuditEntry audit = startAudit("allocatePublicIP", Permission.AZURE_IP_ALLOCATE,
                defaultResourceGroup, Collections.emptyList());
        long startTime = System.currentTimeMillis();

        try {
            AllocationResult result = delegate.allocatePublicIP();
            completeAudit(audit, result.isSuccess(), result.getMessage(), startTime);
            return result;
        } catch (Exception e) {
            completeAudit(audit, false, e.getMessage(), startTime);
            throw e;
        }
    }

    @Override
    public List<AllocationResult> allocatePublicIPs(int count, Consumer<Integer> progressCallback) {
        requireAuthorization(Permission.AZURE_IP_ALLOCATE, defaultResourceGroup);

        CloudOperationAuditEntry audit = startAudit("allocatePublicIPs", Permission.AZURE_IP_ALLOCATE,
                defaultResourceGroup, Collections.emptyList());
        long startTime = System.currentTimeMillis();

        try {
            List<AllocationResult> results = delegate.allocatePublicIPs(count, progressCallback);
            long successCount = results.stream().filter(AllocationResult::isSuccess).count();
            boolean success = successCount == count;
            completeAudit(audit, success,
                    success ? null : (count - successCount) + " allocations failed",
                    startTime);
            return results;
        } catch (Exception e) {
            completeAudit(audit, false, e.getMessage(), startTime);
            throw e;
        }
    }

    @Override
    public OperationResult releasePublicIP(String allocationId) {
        String resourceGroup = getResourceGroupFromId(allocationId);
        requireAuthorization(Permission.AZURE_IP_RELEASE, resourceGroup);

        CloudOperationAuditEntry audit = startAudit("releasePublicIP", Permission.AZURE_IP_RELEASE,
                resourceGroup, Collections.singletonList(allocationId));
        long startTime = System.currentTimeMillis();

        try {
            OperationResult result = delegate.releasePublicIP(allocationId);
            completeAudit(audit, result.isSuccess(), result.getMessage(), startTime);
            return result;
        } catch (Exception e) {
            completeAudit(audit, false, e.getMessage(), startTime);
            throw e;
        }
    }

    @Override
    public AssociationResult associatePublicIP(String allocationId, String serverId) {
        String resourceGroup = getResourceGroupFromId(serverId);
        requireAuthorization(Permission.AZURE_IP_ASSOCIATE, resourceGroup);

        CloudOperationAuditEntry audit = startAudit("associatePublicIP", Permission.AZURE_IP_ASSOCIATE,
                resourceGroup, List.of(allocationId, serverId));
        long startTime = System.currentTimeMillis();

        try {
            AssociationResult result = delegate.associatePublicIP(allocationId, serverId);
            completeAudit(audit, result.isSuccess(), result.getMessage(), startTime);
            return result;
        } catch (Exception e) {
            completeAudit(audit, false, e.getMessage(), startTime);
            throw e;
        }
    }

    @Override
    public OperationResult disassociatePublicIP(String associationId) {
        String resourceGroup = getResourceGroupFromId(associationId);
        requireAuthorization(Permission.AZURE_IP_ASSOCIATE, resourceGroup);

        CloudOperationAuditEntry audit = startAudit("disassociatePublicIP", Permission.AZURE_IP_ASSOCIATE,
                resourceGroup, Collections.singletonList(associationId));
        long startTime = System.currentTimeMillis();

        try {
            OperationResult result = delegate.disassociatePublicIP(associationId);
            completeAudit(audit, result.isSuccess(), result.getMessage(), startTime);
            return result;
        } catch (Exception e) {
            completeAudit(audit, false, e.getMessage(), startTime);
            throw e;
        }
    }

    @Override
    public List<CloudSecondaryIP> listSecondaryIPs(String serverId) {
        requireAuthorization(Permission.AZURE_IP_VIEW, getResourceGroupFromId(serverId));
        return delegate.listSecondaryIPs(serverId);
    }

    @Override
    public OperationResult addSecondaryIP(String serverId) {
        String resourceGroup = getResourceGroupFromId(serverId);
        requireAuthorization(Permission.AZURE_IP_ALLOCATE, resourceGroup);

        CloudOperationAuditEntry audit = startAudit("addSecondaryIP", Permission.AZURE_IP_ALLOCATE,
                resourceGroup, Collections.singletonList(serverId));
        long startTime = System.currentTimeMillis();

        try {
            OperationResult result = delegate.addSecondaryIP(serverId);
            completeAudit(audit, result.isSuccess(), result.getMessage(), startTime);
            return result;
        } catch (Exception e) {
            completeAudit(audit, false, e.getMessage(), startTime);
            throw e;
        }
    }

    @Override
    public OperationResult removeSecondaryIP(String serverId, String privateIP) {
        String resourceGroup = getResourceGroupFromId(serverId);
        requireAuthorization(Permission.AZURE_IP_RELEASE, resourceGroup);

        CloudOperationAuditEntry audit = startAudit("removeSecondaryIP", Permission.AZURE_IP_RELEASE,
                resourceGroup, List.of(serverId, privateIP));
        long startTime = System.currentTimeMillis();

        try {
            OperationResult result = delegate.removeSecondaryIP(serverId, privateIP);
            completeAudit(audit, result.isSuccess(), result.getMessage(), startTime);
            return result;
        } catch (Exception e) {
            completeAudit(audit, false, e.getMessage(), startTime);
            throw e;
        }
    }

    @Override
    public BulkOperationResult startServers(List<String> serverIds, Consumer<Integer> progressCallback) {
        // Check permission for all servers
        for (String serverId : serverIds) {
            requireAuthorization(Permission.AZURE_VM_START, getResourceGroupFromId(serverId));
        }

        CloudOperationAuditEntry audit = startAudit("startServers", Permission.AZURE_VM_START,
                null, serverIds);
        long startTime = System.currentTimeMillis();

        try {
            BulkOperationResult result = delegate.startServers(serverIds, progressCallback);
            completeAudit(audit, result.isAllSuccess(),
                    result.isAllSuccess() ? null : result.getSummary(), startTime);
            return result;
        } catch (Exception e) {
            completeAudit(audit, false, e.getMessage(), startTime);
            throw e;
        }
    }

    @Override
    public BulkOperationResult stopServers(List<String> serverIds, boolean force,
                                            Consumer<Integer> progressCallback) {
        for (String serverId : serverIds) {
            requireAuthorization(Permission.AZURE_VM_STOP, getResourceGroupFromId(serverId));
        }

        CloudOperationAuditEntry audit = startAudit("stopServers", Permission.AZURE_VM_STOP,
                null, serverIds);
        long startTime = System.currentTimeMillis();

        try {
            BulkOperationResult result = delegate.stopServers(serverIds, force, progressCallback);
            completeAudit(audit, result.isAllSuccess(),
                    result.isAllSuccess() ? null : result.getSummary(), startTime);
            return result;
        } catch (Exception e) {
            completeAudit(audit, false, e.getMessage(), startTime);
            throw e;
        }
    }

    @Override
    public BulkOperationResult releasePublicIPs(List<String> allocationIds,
                                                 Consumer<Integer> progressCallback) {
        for (String allocationId : allocationIds) {
            requireAuthorization(Permission.AZURE_IP_RELEASE, getResourceGroupFromId(allocationId));
        }

        CloudOperationAuditEntry audit = startAudit("releasePublicIPs", Permission.AZURE_IP_RELEASE,
                null, allocationIds);
        long startTime = System.currentTimeMillis();

        try {
            BulkOperationResult result = delegate.releasePublicIPs(allocationIds, progressCallback);
            completeAudit(audit, result.isAllSuccess(),
                    result.isAllSuccess() ? null : result.getSummary(), startTime);
            return result;
        } catch (Exception e) {
            completeAudit(audit, false, e.getMessage(), startTime);
            throw e;
        }
    }

    @Override
    public List<CloudRegion> listRegions() {
        requireAuthorization(Permission.AZURE_VM_VIEW, null);
        return delegate.listRegions();
    }

    @Override
    public String getCurrentRegion() {
        return delegate.getCurrentRegion();
    }

    @Override
    public void setRegion(String region) {
        delegate.setRegion(region);
    }

    // ==================== Helper Methods ====================

    /**
     * Extract resource group from Azure resource ID.
     * Azure resource IDs have the format:
     * /subscriptions/{sub}/resourceGroups/{rg}/providers/...
     */
    private String getResourceGroupFromId(String resourceId) {
        if (resourceId == null || resourceId.isEmpty()) {
            return defaultResourceGroup;
        }

        // Check if it's a full Azure resource ID
        if (resourceId.startsWith("/subscriptions/")) {
            String[] parts = resourceId.split("/");
            for (int i = 0; i < parts.length - 1; i++) {
                if ("resourceGroups".equalsIgnoreCase(parts[i]) ||
                    "resourcegroups".equalsIgnoreCase(parts[i])) {
                    return parts[i + 1];
                }
            }
        }

        // Return default if not found
        return defaultResourceGroup;
    }

    /**
     * Get the underlying delegate service.
     */
    public AzureCloudService getDelegate() {
        return delegate;
    }
}
