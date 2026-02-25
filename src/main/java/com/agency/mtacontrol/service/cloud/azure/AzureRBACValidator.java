package com.agency.mtacontrol.service.cloud.azure;

import com.agency.mtacontrol.security.AuthorizationException;
import com.agency.mtacontrol.security.Permission;
import com.azure.resourcemanager.AzureResourceManager;
import com.azure.resourcemanager.authorization.models.RoleAssignment;
import com.azure.resourcemanager.authorization.models.RoleDefinition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * Validates Azure RBAC permissions for operations.
 * Checks the actual Azure-level permissions of the connected user/service principal.
 */
public class AzureRBACValidator {

    private static final Logger log = LoggerFactory.getLogger(AzureRBACValidator.class);

    private final AzureCredentialsManager credentialsManager;

    // Cache for role assignments (expires after 5 minutes)
    private List<AzureRoleInfo> cachedRoleAssignments;
    private long cacheTimestamp = 0;
    private static final long CACHE_TTL_MS = 5 * 60 * 1000; // 5 minutes

    // Cache for permission check results
    private final Map<String, Boolean> permissionCache = new ConcurrentHashMap<>();

    // Mapping from application permissions to Azure RBAC actions
    private static final Map<Permission, List<String>> PERMISSION_TO_AZURE_ACTIONS = new HashMap<>();

    // Well-known Azure built-in role IDs
    private static final Map<String, String> BUILTIN_ROLES = new HashMap<>();

    static {
        // VM Operations - each permission may require multiple Azure actions
        PERMISSION_TO_AZURE_ACTIONS.put(Permission.AZURE_VM_VIEW, List.of(
                "Microsoft.Compute/virtualMachines/read"
        ));
        PERMISSION_TO_AZURE_ACTIONS.put(Permission.AZURE_VM_START, List.of(
                "Microsoft.Compute/virtualMachines/start/action",
                "Microsoft.Compute/virtualMachines/read"
        ));
        PERMISSION_TO_AZURE_ACTIONS.put(Permission.AZURE_VM_STOP, List.of(
                "Microsoft.Compute/virtualMachines/deallocate/action",
                "Microsoft.Compute/virtualMachines/powerOff/action",
                "Microsoft.Compute/virtualMachines/read"
        ));
        PERMISSION_TO_AZURE_ACTIONS.put(Permission.AZURE_VM_REBOOT, List.of(
                "Microsoft.Compute/virtualMachines/restart/action",
                "Microsoft.Compute/virtualMachines/read"
        ));
        PERMISSION_TO_AZURE_ACTIONS.put(Permission.AZURE_VM_CREATE, List.of(
                "Microsoft.Compute/virtualMachines/write",
                "Microsoft.Compute/virtualMachines/read",
                "Microsoft.Compute/disks/write",
                "Microsoft.Compute/disks/read",
                "Microsoft.Network/networkInterfaces/write",
                "Microsoft.Network/networkInterfaces/read",
                "Microsoft.Network/virtualNetworks/subnets/join/action"
        ));
        PERMISSION_TO_AZURE_ACTIONS.put(Permission.AZURE_VM_DELETE, List.of(
                "Microsoft.Compute/virtualMachines/delete",
                "Microsoft.Compute/virtualMachines/read",
                "Microsoft.Compute/disks/delete",
                "Microsoft.Network/networkInterfaces/delete",
                "Microsoft.Network/publicIPAddresses/delete"
        ));

        // IP Operations
        PERMISSION_TO_AZURE_ACTIONS.put(Permission.AZURE_IP_VIEW, List.of(
                "Microsoft.Network/publicIPAddresses/read"
        ));
        PERMISSION_TO_AZURE_ACTIONS.put(Permission.AZURE_IP_ALLOCATE, List.of(
                "Microsoft.Network/publicIPAddresses/write",
                "Microsoft.Network/publicIPAddresses/read"
        ));
        PERMISSION_TO_AZURE_ACTIONS.put(Permission.AZURE_IP_RELEASE, List.of(
                "Microsoft.Network/publicIPAddresses/delete",
                "Microsoft.Network/publicIPAddresses/read"
        ));
        PERMISSION_TO_AZURE_ACTIONS.put(Permission.AZURE_IP_ASSOCIATE, List.of(
                "Microsoft.Network/networkInterfaces/write",
                "Microsoft.Network/networkInterfaces/read",
                "Microsoft.Network/publicIPAddresses/join/action"
        ));

        // Resource Group
        PERMISSION_TO_AZURE_ACTIONS.put(Permission.AZURE_RESOURCE_GROUP_VIEW, List.of(
                "Microsoft.Resources/subscriptions/resourceGroups/read"
        ));

        // Well-known Azure built-in roles
        BUILTIN_ROLES.put("Owner", "/subscriptions/*/providers/Microsoft.Authorization/roleDefinitions/8e3af657-a8ff-443c-a75c-2fe8c4bcb635");
        BUILTIN_ROLES.put("Contributor", "/subscriptions/*/providers/Microsoft.Authorization/roleDefinitions/b24988ac-6180-42a0-ab88-20f7382dd24c");
        BUILTIN_ROLES.put("Reader", "/subscriptions/*/providers/Microsoft.Authorization/roleDefinitions/acdd72a7-3385-48ef-bd42-f606fba81ae7");
        BUILTIN_ROLES.put("Virtual Machine Contributor", "/subscriptions/*/providers/Microsoft.Authorization/roleDefinitions/9980e02c-c2be-4d73-94e8-173b1dc7cf3c");
        BUILTIN_ROLES.put("Network Contributor", "/subscriptions/*/providers/Microsoft.Authorization/roleDefinitions/4d97b98b-1d4f-4787-a291-c67834d212e7");
    }

    public AzureRBACValidator(AzureCredentialsManager credentialsManager) {
        this.credentialsManager = credentialsManager;
    }

    /**
     * Get all role assignments for the current user/service principal.
     */
    public List<AzureRoleInfo> getRoleAssignments() {
        // Check cache
        if (cachedRoleAssignments != null &&
            System.currentTimeMillis() - cacheTimestamp < CACHE_TTL_MS) {
            return cachedRoleAssignments;
        }

        try {
            AzureResourceManager azure = credentialsManager.getAzureResourceManager();
            List<AzureRoleInfo> roles = new ArrayList<>();

            // Get role assignments for the current subscription
            String subscriptionScope = "/subscriptions/" + azure.subscriptionId();
            for (RoleAssignment assignment : azure.accessManagement().roleAssignments().listByScope(subscriptionScope)) {
                try {
                    RoleDefinition roleDef = azure.accessManagement().roleDefinitions()
                            .getById(assignment.roleDefinitionId());

                    AzureRoleInfo roleInfo = new AzureRoleInfo(
                            assignment.id(),
                            roleDef.roleName(),
                            roleDef.type(),
                            assignment.scope(),
                            getActionsFromRoleDefinition(roleDef),
                            getNotActionsFromRoleDefinition(roleDef)
                    );
                    roles.add(roleInfo);
                } catch (Exception e) {
                    log.debug("Could not resolve role definition: {}", assignment.roleDefinitionId());
                }
            }

            // Cache the results
            cachedRoleAssignments = roles;
            cacheTimestamp = System.currentTimeMillis();

            log.info("Found {} Azure role assignments for current principal", roles.size());
            return roles;

        } catch (Exception e) {
            log.error("Failed to get Azure role assignments", e);
            return Collections.emptyList();
        }
    }

    /**
     * Check if the current credentials have a specific Azure RBAC permission.
     */
    public boolean hasAzurePermission(Permission permission, String resourceScope) {
        List<String> requiredActions = PERMISSION_TO_AZURE_ACTIONS.get(permission);
        if (requiredActions == null || requiredActions.isEmpty()) {
            // Unknown permission - assume allowed
            return true;
        }

        // Check cache
        String cacheKey = permission.getCode() + ":" + (resourceScope != null ? resourceScope : "subscription");
        Boolean cached = permissionCache.get(cacheKey);
        if (cached != null) {
            return cached;
        }

        List<AzureRoleInfo> roles = getRoleAssignments();
        if (roles.isEmpty()) {
            log.warn("No role assignments found - assuming limited permissions");
            permissionCache.put(cacheKey, false);
            return false;
        }

        // Check if any role grants all required actions
        for (String requiredAction : requiredActions) {
            boolean actionGranted = false;

            for (AzureRoleInfo role : roles) {
                if (roleGrantsAction(role, requiredAction, resourceScope)) {
                    actionGranted = true;
                    break;
                }
            }

            if (!actionGranted) {
                log.debug("Azure permission denied: {} requires action {}",
                        permission.getCode(), requiredAction);
                permissionCache.put(cacheKey, false);
                return false;
            }
        }

        permissionCache.put(cacheKey, true);
        return true;
    }

    /**
     * Validate Azure permissions and throw if denied.
     */
    public void requireAzurePermission(Permission permission, String resourceScope)
            throws AuthorizationException {
        if (!hasAzurePermission(permission, resourceScope)) {
            String suggestion = getSuggestedRoleForPermission(permission);
            throw AuthorizationException.azureRbacDenied(
                    permission.getDisplayName(),
                    "Assign the '" + suggestion + "' role to the Azure credentials"
            );
        }
    }

    /**
     * Get a validation result with details.
     */
    public ValidationResult validateForPermission(Permission permission, String resourceScope) {
        List<String> requiredActions = PERMISSION_TO_AZURE_ACTIONS.get(permission);
        if (requiredActions == null) {
            return ValidationResult.success();
        }

        List<AzureRoleInfo> roles = getRoleAssignments();
        List<String> missingActions = new ArrayList<>();

        for (String action : requiredActions) {
            boolean found = false;
            for (AzureRoleInfo role : roles) {
                if (roleGrantsAction(role, action, resourceScope)) {
                    found = true;
                    break;
                }
            }
            if (!found) {
                missingActions.add(action);
            }
        }

        if (missingActions.isEmpty()) {
            return ValidationResult.success();
        } else {
            return ValidationResult.failure(
                    String.join(", ", missingActions),
                    "Assign '" + getSuggestedRoleForPermission(permission) + "' role"
            );
        }
    }

    /**
     * Get summary of current Azure permissions.
     */
    public AzurePermissionSummary getPermissionSummary() {
        List<AzureRoleInfo> roles = getRoleAssignments();

        Set<String> roleNames = roles.stream()
                .map(AzureRoleInfo::getRoleName)
                .collect(Collectors.toSet());

        Map<Permission, Boolean> permissionStatus = new EnumMap<>(Permission.class);
        for (Permission perm : Permission.values()) {
            if (perm.getCode().startsWith("azure:")) {
                permissionStatus.put(perm, hasAzurePermission(perm, null));
            }
        }

        return new AzurePermissionSummary(roleNames, permissionStatus, roles.size());
    }

    /**
     * Clear the permission cache (call after role assignment changes).
     */
    public void clearCache() {
        cachedRoleAssignments = null;
        cacheTimestamp = 0;
        permissionCache.clear();
    }

    // ==================== Helper Methods ====================

    private boolean roleGrantsAction(AzureRoleInfo role, String requiredAction, String resourceScope) {
        // Check if scope matches (subscription level or specific resource group)
        if (resourceScope != null && !scopeMatches(role.getScope(), resourceScope)) {
            return false;
        }

        // Check if action is explicitly denied
        for (String notAction : role.getNotActions()) {
            if (actionMatches(notAction, requiredAction)) {
                return false;
            }
        }

        // Check if action is granted
        for (String action : role.getActions()) {
            if (actionMatches(action, requiredAction)) {
                return true;
            }
        }

        return false;
    }

    private boolean scopeMatches(String roleScope, String resourceScope) {
        if (roleScope == null || resourceScope == null) {
            return true; // Subscription-level scope
        }
        // Role scope should be equal to or parent of resource scope
        return resourceScope.toLowerCase().startsWith(roleScope.toLowerCase());
    }

    private boolean actionMatches(String pattern, String action) {
        // Handle wildcards
        if (pattern.equals("*")) {
            return true;
        }
        if (pattern.endsWith("/*")) {
            String prefix = pattern.substring(0, pattern.length() - 1);
            return action.toLowerCase().startsWith(prefix.toLowerCase());
        }
        if (pattern.endsWith("*")) {
            String prefix = pattern.substring(0, pattern.length() - 1);
            return action.toLowerCase().startsWith(prefix.toLowerCase());
        }
        return pattern.equalsIgnoreCase(action);
    }

    private Set<String> getActionsFromRoleDefinition(RoleDefinition roleDef) {
        Set<String> actions = new HashSet<>();
        if (roleDef.permissions() != null) {
            roleDef.permissions().forEach(perm -> {
                if (perm.actions() != null) {
                    actions.addAll(perm.actions());
                }
                if (perm.dataActions() != null) {
                    actions.addAll(perm.dataActions());
                }
            });
        }
        return actions;
    }

    private Set<String> getNotActionsFromRoleDefinition(RoleDefinition roleDef) {
        Set<String> notActions = new HashSet<>();
        if (roleDef.permissions() != null) {
            roleDef.permissions().forEach(perm -> {
                if (perm.notActions() != null) {
                    notActions.addAll(perm.notActions());
                }
                if (perm.notDataActions() != null) {
                    notActions.addAll(perm.notDataActions());
                }
            });
        }
        return notActions;
    }

    /**
     * Get suggested Azure role for a permission.
     */
    public String getSuggestedRoleForPermission(Permission permission) {
        if (permission == null) return "Contributor";

        switch (permission) {
            case AZURE_VM_VIEW:
                return "Reader";
            case AZURE_VM_START:
            case AZURE_VM_STOP:
            case AZURE_VM_REBOOT:
                return "Virtual Machine Contributor";
            case AZURE_IP_VIEW:
                return "Reader";
            case AZURE_IP_ALLOCATE:
            case AZURE_IP_RELEASE:
            case AZURE_IP_ASSOCIATE:
                return "Network Contributor";
            case AZURE_RESOURCE_GROUP_VIEW:
                return "Reader";
            default:
                return "Contributor";
        }
    }

    /**
     * Get the Azure RBAC actions for an application permission.
     */
    public List<String> getAzureActions(Permission permission) {
        return PERMISSION_TO_AZURE_ACTIONS.getOrDefault(permission, Collections.emptyList());
    }

    /**
     * Check if an exception indicates an Azure RBAC permission error.
     */
    public boolean isPermissionError(Exception e) {
        if (e == null || e.getMessage() == null) {
            return false;
        }
        String message = e.getMessage().toLowerCase();
        return message.contains("authorizationfailed") ||
                message.contains("authorization failed") ||
                message.contains("does not have authorization") ||
                message.contains("forbidden") ||
                message.contains("access denied") ||
                message.contains("insufficient privileges") ||
                message.contains("403");
    }

    /**
     * Get a helpful error message when an Azure operation fails due to permissions.
     */
    public String getPermissionErrorMessage(Permission permission, Exception e) {
        List<String> actions = getAzureActions(permission);
        String suggestedRole = getSuggestedRoleForPermission(permission);

        StringBuilder message = new StringBuilder();
        message.append("Azure RBAC authorization failed for: ").append(permission.getDisplayName());
        message.append("\n\nRequired Azure actions:");
        for (String action : actions) {
            message.append("\n  - ").append(action);
        }
        message.append("\n\nSuggested Azure role: ").append(suggestedRole);
        message.append("\n\nTo fix this issue:");
        message.append("\n1. Go to Azure Portal > Subscriptions > Access control (IAM)");
        message.append("\n2. Click 'Add role assignment'");
        message.append("\n3. Select the '").append(suggestedRole).append("' role");
        message.append("\n4. Assign to the Service Principal or user being used");
        message.append("\n5. Wait a few minutes for the role to propagate");

        if (e != null && e.getMessage() != null) {
            message.append("\n\nOriginal error: ").append(e.getMessage());
        }

        return message.toString();
    }

    // ==================== Inner Classes ====================

    /**
     * Information about an Azure role assignment.
     */
    public static class AzureRoleInfo {
        private final String assignmentId;
        private final String roleName;
        private final String roleType;
        private final String scope;
        private final Set<String> actions;
        private final Set<String> notActions;

        public AzureRoleInfo(String assignmentId, String roleName, String roleType,
                             String scope, Set<String> actions, Set<String> notActions) {
            this.assignmentId = assignmentId;
            this.roleName = roleName;
            this.roleType = roleType;
            this.scope = scope;
            this.actions = actions != null ? actions : Collections.emptySet();
            this.notActions = notActions != null ? notActions : Collections.emptySet();
        }

        public String getAssignmentId() { return assignmentId; }
        public String getRoleName() { return roleName; }
        public String getRoleType() { return roleType; }
        public String getScope() { return scope; }
        public Set<String> getActions() { return actions; }
        public Set<String> getNotActions() { return notActions; }

        @Override
        public String toString() {
            return roleName + " @ " + scope;
        }
    }

    /**
     * Result of an Azure RBAC validation.
     */
    public static class ValidationResult {
        private final boolean valid;
        private final String missingActions;
        private final String suggestion;

        private ValidationResult(boolean valid, String missingActions, String suggestion) {
            this.valid = valid;
            this.missingActions = missingActions;
            this.suggestion = suggestion;
        }

        public static ValidationResult success() {
            return new ValidationResult(true, null, null);
        }

        public static ValidationResult failure(String missingActions, String suggestion) {
            return new ValidationResult(false, missingActions, suggestion);
        }

        public boolean isValid() { return valid; }
        public String getMissingActions() { return missingActions; }
        public String getSuggestion() { return suggestion; }
    }

    /**
     * Summary of Azure permissions for the current principal.
     */
    public static class AzurePermissionSummary {
        private final Set<String> assignedRoles;
        private final Map<Permission, Boolean> permissionStatus;
        private final int totalRoleAssignments;

        public AzurePermissionSummary(Set<String> assignedRoles,
                                       Map<Permission, Boolean> permissionStatus,
                                       int totalRoleAssignments) {
            this.assignedRoles = assignedRoles;
            this.permissionStatus = permissionStatus;
            this.totalRoleAssignments = totalRoleAssignments;
        }

        public Set<String> getAssignedRoles() { return assignedRoles; }
        public Map<Permission, Boolean> getPermissionStatus() { return permissionStatus; }
        public int getTotalRoleAssignments() { return totalRoleAssignments; }

        public boolean canPerform(Permission permission) {
            return permissionStatus.getOrDefault(permission, false);
        }

        public String getSummaryText() {
            long allowed = permissionStatus.values().stream().filter(b -> b).count();
            long total = permissionStatus.size();
            return String.format("Azure Roles: %s | Permissions: %d/%d allowed",
                    String.join(", ", assignedRoles), allowed, total);
        }
    }
}
