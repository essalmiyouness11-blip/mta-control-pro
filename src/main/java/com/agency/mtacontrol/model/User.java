package com.agency.mtacontrol.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

/**
 * User profile stored in the encrypted vault.
 *
 * Role-Based Access Control:
 * - ADMIN: Full access - manages AWS config, users, all settings
 * - OPERATOR: App usage only - can run operations, no config/settings access
 * - VIEWER: Read-only - dashboard viewing only
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class User {

    /**
     * User roles with hierarchical permissions.
     */
    public enum Role {
        /**
         * ADMIN (Master User):
         * - Configure AWS IAM Role & MFA settings
         * - Manage users (create, edit, delete)
         * - Access all settings
         * - Execute all operations
         * - View all data
         */
        ADMIN("Administrator", "Full system access including AWS config and user management"),

        /**
         * OPERATOR (Standard User):
         * - Execute operations (IP renewal, DNS updates, etc.)
         * - Start AWS sessions (with MFA)
         * - View all data
         * - NO access to: AWS config, user management, system settings
         */
        OPERATOR("Operator", "Can execute operations but no admin access"),

        /**
         * VIEWER (Read-Only User):
         * - View dashboard and reports
         * - NO execution permissions
         * - NO access to settings
         */
        VIEWER("Viewer", "Read-only access to dashboard");

        private final String displayName;
        private final String description;

        Role(String displayName, String description) {
            this.displayName = displayName;
            this.description = description;
        }

        public String getDisplayName() {
            return displayName;
        }

        public String getDescription() {
            return description;
        }
    }

    /**
     * Specific permissions that can be checked.
     */
    public enum Permission {
        // View permissions
        VIEW_DASHBOARD,
        VIEW_INSTANCES,
        VIEW_ELASTIC_IPS,
        VIEW_DNS,
        VIEW_LOGS,

        // Operation permissions
        EXECUTE_IP_OPERATIONS,
        EXECUTE_DNS_OPERATIONS,
        EXECUTE_BULK_OPERATIONS,
        START_AWS_SESSION,

        // Admin permissions
        CONFIGURE_AWS,
        CONFIGURE_DNS_PROVIDERS,
        MANAGE_USERS,
        MANAGE_TASK_GROUPS,
        CHANGE_SYSTEM_SETTINGS,
        EXPORT_DATA
    }

    private String id;
    private String username;
    private String displayName;
    private String email;
    private Role role;
    private Instant createdAt;
    private Instant lastLoginAt;
    private boolean active;

    // Cloud account access restriction (null = unrestricted, empty = no access)
    private Set<String> allowedAccountIds;

    // DNS domain access restriction. Same safe-default semantics as
    // allowedAccountIds: admin is always unrestricted, non-admin with a
    // null or empty set has NO access. Domains are stored as the canonical
    // lowercase zone name (e.g. "pawclips.io") — the key DnsRecordService
    // exposes on ProviderInfo.domain.
    private Set<String> allowedDnsDomains;

    // Per-permission overrides layered on top of the role baseline. An admin
    // can grant a single Permission (additionalPermissions) or revoke one
    // (revokedPermissions) without swapping the whole role. Revocations win
    // over additions; both layer on top of whatever the role grants.
    private Set<Permission> additionalPermissions;
    private Set<Permission> revokedPermissions;

    // Activation code system
    private String activationCode;
    private Instant activationCodeExpiry;
    private boolean activated;

    public User() {
        this.id = UUID.randomUUID().toString();
        this.createdAt = Instant.now();
        this.active = true;
        this.activated = false;
    }

    public User(String username, String displayName, Role role) {
        this();
        if (username == null || username.isBlank()) {
            throw new IllegalArgumentException("Username must not be null or blank");
        }
        if (role == null) {
            throw new IllegalArgumentException("Role must not be null");
        }
        this.username = username;
        this.displayName = displayName;
        this.role = role;
    }

    // Getters and setters

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getDisplayName() {
        return displayName;
    }

    public void setDisplayName(String displayName) {
        this.displayName = displayName;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public Role getRole() {
        return role;
    }

    public void setRole(Role role) {
        this.role = role;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public Instant getLastLoginAt() {
        return lastLoginAt;
    }

    public void setLastLoginAt(Instant lastLoginAt) {
        this.lastLoginAt = lastLoginAt;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    public Set<String> getAllowedAccountIds() {
        return allowedAccountIds;
    }

    public void setAllowedAccountIds(Set<String> allowedAccountIds) {
        this.allowedAccountIds = allowedAccountIds;
    }

    public Set<String> getAllowedDnsDomains() {
        return allowedDnsDomains;
    }

    public void setAllowedDnsDomains(Set<String> allowedDnsDomains) {
        this.allowedDnsDomains = allowedDnsDomains;
    }

    public Set<Permission> getAdditionalPermissions() {
        return additionalPermissions;
    }

    public void setAdditionalPermissions(Set<Permission> additionalPermissions) {
        this.additionalPermissions = additionalPermissions;
    }

    public Set<Permission> getRevokedPermissions() {
        return revokedPermissions;
    }

    public void setRevokedPermissions(Set<Permission> revokedPermissions) {
        this.revokedPermissions = revokedPermissions;
    }

    public String getActivationCode() { return activationCode; }
    public void setActivationCode(String activationCode) { this.activationCode = activationCode; }

    public Instant getActivationCodeExpiry() { return activationCodeExpiry; }
    public void setActivationCodeExpiry(Instant activationCodeExpiry) { this.activationCodeExpiry = activationCodeExpiry; }

    public boolean isActivated() { return activated; }
    public void setActivated(boolean activated) { this.activated = activated; }

    /**
     * Returns true if the user has unrestricted access to all cloud accounts.
     * Only admins default to unrestricted. Non-admin users with null/empty
     * allowed set have NO access (safe default), not unrestricted access.
     */
    public boolean hasUnrestrictedAccountAccess() {
        return role == Role.ADMIN;
    }

    /**
     * Checks if the user can access a specific cloud account by ID.
     * Non-admin users must have the account ID explicitly in
     * {@code allowedAccountIds} — an empty / null set denies access.
     */
    public boolean canAccessAccount(String accountId) {
        if (role == Role.ADMIN) {
            return true;
        }
        if (allowedAccountIds == null || allowedAccountIds.isEmpty()) {
            return false;
        }
        return allowedAccountIds.contains(accountId);
    }

    /**
     * Checks if the user can access a specific DNS domain / zone. Matches
     * the cloud-account semantics: admins are always unrestricted; non-admin
     * users with a null or empty allowed set have NO access. Comparison is
     * case-insensitive on the canonical zone name.
     */
    public boolean canAccessDnsDomain(String domain) {
        if (role == Role.ADMIN) {
            return true;
        }
        if (domain == null || allowedDnsDomains == null || allowedDnsDomains.isEmpty()) {
            return false;
        }
        String needle = domain.toLowerCase(java.util.Locale.ROOT);
        for (String d : allowedDnsDomains) {
            if (d != null && d.toLowerCase(java.util.Locale.ROOT).equals(needle)) return true;
        }
        return false;
    }

    public boolean canExecuteOperations() {
        return role == Role.ADMIN || role == Role.OPERATOR;
    }

    public boolean canModifyConfig() {
        return role == Role.ADMIN;
    }

    /**
     * Checks if the user has a specific permission.
     */
    public boolean hasPermission(Permission permission) {
        if (!active) {
            return false;
        }

        // Explicit revocation always wins (even over role defaults).
        if (revokedPermissions != null && revokedPermissions.contains(permission)) {
            return false;
        }
        // Explicit grant short-circuits to true if the role would have denied.
        if (additionalPermissions != null && additionalPermissions.contains(permission)) {
            return true;
        }

        return switch (role) {
            case ADMIN -> true; // Admin has all permissions

            case OPERATOR -> switch (permission) {
                // Operators can view and execute, but not configure
                case VIEW_DASHBOARD,
                     VIEW_INSTANCES,
                     VIEW_ELASTIC_IPS,
                     VIEW_DNS,
                     VIEW_LOGS,
                     EXECUTE_IP_OPERATIONS,
                     EXECUTE_DNS_OPERATIONS,
                     EXECUTE_BULK_OPERATIONS,
                     START_AWS_SESSION -> true;

                // Operators cannot configure or manage
                case CONFIGURE_AWS,
                     CONFIGURE_DNS_PROVIDERS,
                     MANAGE_USERS,
                     MANAGE_TASK_GROUPS,
                     CHANGE_SYSTEM_SETTINGS,
                     EXPORT_DATA -> false;
            };

            case VIEWER -> switch (permission) {
                // Viewers can only view
                case VIEW_DASHBOARD,
                     VIEW_INSTANCES,
                     VIEW_ELASTIC_IPS,
                     VIEW_DNS,
                     VIEW_LOGS -> true;

                // Viewers cannot execute or configure anything
                default -> false;
            };
        };
    }

    /**
     * Checks if the user is an administrator.
     */
    public boolean isAdmin() {
        return role == Role.ADMIN;
    }

    /**
     * Checks if the user can access the settings screen.
     */
    public boolean canAccessSettings() {
        return role == Role.ADMIN;
    }

    /**
     * Checks if the user can manage other users.
     */
    public boolean canManageUsers() {
        return role == Role.ADMIN;
    }

    /**
     * Checks if the user can start an AWS session.
     */
    public boolean canStartAwsSession() {
        return role == Role.ADMIN || role == Role.OPERATOR;
    }

    @Override
    public String toString() {
        return "User{" +
                "username='" + username + '\'' +
                ", role=" + role +
                '}';
    }
}
