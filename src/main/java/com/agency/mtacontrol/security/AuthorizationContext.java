package com.agency.mtacontrol.security;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/**
 * Encapsulates the authorization context for a cloud operation.
 * Contains user identity, permissions, and scope restrictions.
 */
public class AuthorizationContext {

    private final String userId;
    private final String username;
    private final Role role;
    private final Set<Permission> effectivePermissions;
    private final ResourceScopeRestriction scopeRestriction;
    private final boolean bypassAuthorization;

    private AuthorizationContext(Builder builder) {
        this.userId = builder.userId;
        this.username = builder.username;
        this.role = builder.role;
        this.effectivePermissions = Collections.unmodifiableSet(builder.effectivePermissions);
        this.scopeRestriction = builder.scopeRestriction;
        this.bypassAuthorization = builder.bypassAuthorization;
    }

    // ==================== Factory Methods ====================

    /**
     * Create an authorization context from the current session.
     * Uses UserSession singleton to get current user info.
     */
    public static AuthorizationContext fromCurrentSession() {
        UserSession session = UserSession.getInstance();

        if (!session.isAuthenticated()) {
            // Return an empty context with no permissions
            return new Builder()
                    .userId("anonymous")
                    .username("anonymous")
                    .role(Role.VIEWER)
                    .effectivePermissions(EnumSet.noneOf(Permission.class))
                    .scopeRestriction(ResourceScopeRestriction.unrestricted())
                    .build();
        }

        UserLicense license = session.getCurrentLicense();
        ResourceScopeRestriction restriction = ResourceScopeRestriction.unrestricted();

        // Get scope restriction from license if available
        if (license != null && license.getResourceScopeRestriction() != null) {
            restriction = license.getResourceScopeRestriction();
        }

        return new Builder()
                .userId(license != null ? license.getUserId() : session.getUsername())
                .username(session.getUsername())
                .role(session.getRole())
                .effectivePermissions(session.getEffectivePermissions())
                .scopeRestriction(restriction)
                .build();
    }

    /**
     * Create a system context that bypasses authorization.
     * Use for internal system operations only.
     */
    public static AuthorizationContext system() {
        return new Builder()
                .userId("system")
                .username("system")
                .role(Role.SUPER_ADMIN)
                .effectivePermissions(EnumSet.allOf(Permission.class))
                .scopeRestriction(ResourceScopeRestriction.unrestricted())
                .bypassAuthorization(true)
                .build();
    }

    /**
     * Create a context for a specific user (for testing or impersonation).
     */
    public static AuthorizationContext forUser(String userId, String username, Role role,
                                                Set<Permission> permissions) {
        return new Builder()
                .userId(userId)
                .username(username)
                .role(role)
                .effectivePermissions(permissions)
                .scopeRestriction(ResourceScopeRestriction.unrestricted())
                .build();
    }

    // ==================== Permission Checks ====================

    /**
     * Check if the context has a specific permission.
     */
    public boolean hasPermission(Permission permission) {
        if (bypassAuthorization) {
            return true;
        }
        // Check direct permission
        if (effectivePermissions.contains(permission)) {
            return true;
        }
        // Check implied permissions
        for (Permission p : effectivePermissions) {
            if (p.implies(permission)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Check if the context has any of the specified permissions.
     */
    public boolean hasAnyPermission(Permission... permissions) {
        for (Permission p : permissions) {
            if (hasPermission(p)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Check if the context has all specified permissions.
     */
    public boolean hasAllPermissions(Permission... permissions) {
        for (Permission p : permissions) {
            if (!hasPermission(p)) {
                return false;
            }
        }
        return true;
    }

    // ==================== Scope Checks ====================

    /**
     * Check if a resource group is allowed.
     */
    public boolean isResourceGroupAllowed(String resourceGroup) {
        if (bypassAuthorization) {
            return true;
        }
        return scopeRestriction.isResourceGroupAllowed(resourceGroup);
    }

    /**
     * Check if a subscription is allowed.
     */
    public boolean isSubscriptionAllowed(String subscriptionId) {
        if (bypassAuthorization) {
            return true;
        }
        return scopeRestriction.isSubscriptionAllowed(subscriptionId);
    }

    /**
     * Check if a resource is allowed based on all scope criteria.
     */
    public boolean isResourceAllowed(String subscriptionId, String resourceGroup, String resourceId) {
        if (bypassAuthorization) {
            return true;
        }
        return scopeRestriction.isResourceAllowed(subscriptionId, resourceGroup, resourceId);
    }

    // ==================== Authorization Check ====================

    /**
     * Require a specific permission, throw AuthorizationException if not granted.
     */
    public void requirePermission(Permission permission) throws AuthorizationException {
        if (!hasPermission(permission)) {
            throw AuthorizationException.permissionDenied(permission);
        }
    }

    /**
     * Require access to a resource group, throw AuthorizationException if not allowed.
     */
    public void requireResourceGroup(String resourceGroup) throws AuthorizationException {
        if (!isResourceGroupAllowed(resourceGroup)) {
            throw AuthorizationException.scopeViolation(resourceGroup, null);
        }
    }

    /**
     * Full authorization check: permission + scope.
     */
    public void authorize(Permission permission, String resourceGroup) throws AuthorizationException {
        requirePermission(permission);
        if (resourceGroup != null) {
            requireResourceGroup(resourceGroup);
        }
    }

    // ==================== Getters ====================

    public String getUserId() {
        return userId;
    }

    public String getUsername() {
        return username;
    }

    public Role getRole() {
        return role;
    }

    public Set<Permission> getEffectivePermissions() {
        return effectivePermissions;
    }

    public ResourceScopeRestriction getScopeRestriction() {
        return scopeRestriction;
    }

    public boolean isBypassAuthorization() {
        return bypassAuthorization;
    }

    @Override
    public String toString() {
        return "AuthorizationContext{" +
                "username='" + username + '\'' +
                ", role=" + role +
                ", permissions=" + effectivePermissions.size() +
                ", scope=" + scopeRestriction.getScopeType() +
                ", bypass=" + bypassAuthorization +
                '}';
    }

    // ==================== Builder ====================

    public static class Builder {
        private String userId;
        private String username;
        private Role role = Role.VIEWER;
        private Set<Permission> effectivePermissions = EnumSet.noneOf(Permission.class);
        private ResourceScopeRestriction scopeRestriction = ResourceScopeRestriction.unrestricted();
        private boolean bypassAuthorization = false;

        public Builder userId(String userId) {
            this.userId = userId;
            return this;
        }

        public Builder username(String username) {
            this.username = username;
            return this;
        }

        public Builder role(Role role) {
            this.role = role;
            return this;
        }

        public Builder effectivePermissions(Set<Permission> permissions) {
            this.effectivePermissions = permissions != null ?
                    EnumSet.copyOf(permissions) : EnumSet.noneOf(Permission.class);
            return this;
        }

        public Builder scopeRestriction(ResourceScopeRestriction restriction) {
            this.scopeRestriction = restriction != null ?
                    restriction : ResourceScopeRestriction.unrestricted();
            return this;
        }

        public Builder bypassAuthorization(boolean bypass) {
            this.bypassAuthorization = bypass;
            return this;
        }

        public AuthorizationContext build() {
            return new AuthorizationContext(this);
        }
    }
}
