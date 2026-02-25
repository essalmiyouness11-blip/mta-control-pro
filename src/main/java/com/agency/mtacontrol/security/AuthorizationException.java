package com.agency.mtacontrol.security;

/**
 * Exception thrown when authorization fails for a cloud operation.
 * Provides context about the required permission and resource scope.
 */
public class AuthorizationException extends SecurityException {

    private final Permission requiredPermission;
    private final String resourceScope;
    private final String resourceGroup;
    private final String subscriptionId;

    public AuthorizationException(String message) {
        super(message);
        this.requiredPermission = null;
        this.resourceScope = null;
        this.resourceGroup = null;
        this.subscriptionId = null;
    }

    public AuthorizationException(String message, Permission permission) {
        super(message);
        this.requiredPermission = permission;
        this.resourceScope = null;
        this.resourceGroup = null;
        this.subscriptionId = null;
    }

    public AuthorizationException(String message, Permission permission, String resourceScope) {
        super(message);
        this.requiredPermission = permission;
        this.resourceScope = resourceScope;
        this.resourceGroup = null;
        this.subscriptionId = null;
    }

    public AuthorizationException(String message, Permission permission,
                                   String resourceGroup, String subscriptionId) {
        super(message);
        this.requiredPermission = permission;
        this.resourceScope = null;
        this.resourceGroup = resourceGroup;
        this.subscriptionId = subscriptionId;
    }

    /**
     * Create an exception for a missing permission.
     */
    public static AuthorizationException permissionDenied(Permission permission) {
        return new AuthorizationException(
                "Permission denied: " + permission.getDisplayName() + " (" + permission.getCode() + ")",
                permission
        );
    }

    /**
     * Create an exception for a scope violation.
     */
    public static AuthorizationException scopeViolation(String resourceGroup, String subscriptionId) {
        String message = "Access denied to resource";
        if (resourceGroup != null) {
            message += " in resource group: " + resourceGroup;
        }
        if (subscriptionId != null) {
            message += " (subscription: " + subscriptionId + ")";
        }
        return new AuthorizationException(message, null, resourceGroup, subscriptionId);
    }

    /**
     * Create an exception for Azure RBAC failure.
     */
    public static AuthorizationException azureRbacDenied(String action, String suggestion) {
        String message = "Azure RBAC check failed for action: " + action;
        if (suggestion != null) {
            message += "\nSuggestion: " + suggestion;
        }
        return new AuthorizationException(message);
    }

    public Permission getRequiredPermission() {
        return requiredPermission;
    }

    public String getResourceScope() {
        return resourceScope;
    }

    public String getResourceGroup() {
        return resourceGroup;
    }

    public String getSubscriptionId() {
        return subscriptionId;
    }

    /**
     * Check if this is a scope violation (vs permission denial).
     */
    public boolean isScopeViolation() {
        return resourceGroup != null || (resourceScope != null && requiredPermission == null);
    }
}
