package com.agency.mtacontrol.security;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/**
 * Predefined roles with associated permissions.
 * Roles provide a baseline set of permissions that can be extended with overrides.
 */
public enum Role {
    /**
     * Super Administrator - Full access to everything including user management.
     */
    SUPER_ADMIN("Super Administrator", "Full system access with user management capabilities",
            EnumSet.of(Permission.SYSTEM_ADMIN)),

    /**
     * Administrator - Full operational access but cannot manage users.
     */
    ADMIN("Administrator", "Full operational access without user management",
            EnumSet.of(
                    Permission.IP_VIEW, Permission.IP_ALLOCATE, Permission.IP_RELEASE,
                    Permission.IP_RENEW, Permission.IP_ASSOCIATE, Permission.IP_BULK_MANAGE,
                    Permission.PTR_VIEW, Permission.PTR_SET, Permission.PTR_REMOVE,
                    Permission.DNS_VIEW, Permission.DNS_MANAGE, Permission.DNS_DOMAIN_CREATE,
                    Permission.CREDENTIALS_VIEW, Permission.CREDENTIALS_MANAGE, Permission.CREDENTIALS_EXPORT,
                    Permission.OPERATIONS_VIEW, Permission.OPERATIONS_EXECUTE, Permission.OPERATIONS_CANCEL,
                    Permission.SETTINGS_VIEW, Permission.SETTINGS_MANAGE,
                    Permission.USERS_VIEW, Permission.USERS_MANAGE, Permission.USERS_AUDIT,
                    // EC2 permissions - full access
                    Permission.EC2_TERMINATE, Permission.EC2_LAUNCH,
                    // Spot Fleet — admin-default; admins can grant per-operator overrides
                    Permission.SPOT_FLEET_MANAGE,
                    // Rename instances/servers (Name tag) — granted to admins and operators
                    Permission.INSTANCE_RENAME,
                    // Manual server + SSH + PMTA
                    Permission.MANUAL_SERVER_MANAGE, Permission.SSH_MANAGE, Permission.PMTA_CONFIG,
                    // Azure permissions - full access including create/delete
                    Permission.AZURE_VM_VIEW, Permission.AZURE_VM_CREATE, Permission.AZURE_VM_DELETE,
                    Permission.AZURE_VM_START, Permission.AZURE_VM_STOP, Permission.AZURE_VM_REBOOT,
                    Permission.AZURE_IP_VIEW, Permission.AZURE_IP_ALLOCATE,
                    Permission.AZURE_IP_RELEASE, Permission.AZURE_IP_ASSOCIATE, Permission.AZURE_RESOURCE_GROUP_VIEW,
                    // Team Sync permissions
                    Permission.TEAM_SYNC_MANAGE, Permission.TEAM_SYNC_FORCE_PUSH
            )),

    /**
     * Operator - Can execute operations but cannot modify credentials or settings.
     */
    OPERATOR("Operator", "Execute operations, manage IPs and PTR records",
            EnumSet.of(
                    Permission.IP_VIEW, Permission.IP_ALLOCATE, Permission.IP_RELEASE,
                    Permission.IP_RENEW, Permission.IP_ASSOCIATE,
                    Permission.PTR_VIEW, Permission.PTR_SET, Permission.PTR_REMOVE,
                    Permission.DNS_VIEW, Permission.DNS_MANAGE,
                    Permission.CREDENTIALS_VIEW,
                    Permission.OPERATIONS_VIEW, Permission.OPERATIONS_EXECUTE, Permission.OPERATIONS_CANCEL,
                    Permission.SETTINGS_VIEW,
                    // Rename instances/servers (Name tag)
                    Permission.INSTANCE_RENAME,
                    // Azure permissions - operational access (no release)
                    Permission.AZURE_VM_VIEW, Permission.AZURE_VM_START, Permission.AZURE_VM_STOP,
                    Permission.AZURE_IP_VIEW, Permission.AZURE_IP_ASSOCIATE, Permission.AZURE_RESOURCE_GROUP_VIEW
            )),

    /**
     * DNS Manager - Focus on DNS and PTR operations only.
     */
    DNS_MANAGER("DNS Manager", "Manage DNS records and PTR configurations",
            EnumSet.of(
                    Permission.IP_VIEW,
                    Permission.PTR_VIEW, Permission.PTR_SET, Permission.PTR_REMOVE,
                    Permission.DNS_VIEW, Permission.DNS_MANAGE, Permission.DNS_DOMAIN_CREATE,
                    Permission.CREDENTIALS_VIEW,
                    Permission.OPERATIONS_VIEW, Permission.OPERATIONS_EXECUTE,
                    Permission.SETTINGS_VIEW
            )),

    /**
     * IP Manager - Focus on IP allocation and management only.
     */
    IP_MANAGER("IP Manager", "Manage Elastic IP allocations and associations",
            EnumSet.of(
                    Permission.IP_VIEW, Permission.IP_ALLOCATE, Permission.IP_RELEASE,
                    Permission.IP_RENEW, Permission.IP_ASSOCIATE, Permission.IP_BULK_MANAGE,
                    Permission.CREDENTIALS_VIEW,
                    Permission.OPERATIONS_VIEW, Permission.OPERATIONS_EXECUTE,
                    Permission.SETTINGS_VIEW
            )),

    /**
     * Viewer - Read-only access to all data.
     */
    VIEWER("Viewer", "Read-only access to view all data",
            EnumSet.of(
                    Permission.IP_VIEW,
                    Permission.PTR_VIEW,
                    Permission.DNS_VIEW,
                    Permission.CREDENTIALS_VIEW,
                    Permission.OPERATIONS_VIEW,
                    Permission.SETTINGS_VIEW,
                    // Azure permissions - view only
                    Permission.AZURE_VM_VIEW, Permission.AZURE_IP_VIEW, Permission.AZURE_RESOURCE_GROUP_VIEW
            )),

    /**
     * Custom - No baseline permissions, all permissions come from overrides.
     */
    CUSTOM("Custom", "Custom permissions defined per user",
            EnumSet.noneOf(Permission.class));

    private final String displayName;
    private final String description;
    private final Set<Permission> permissions;

    Role(String displayName, String description, Set<Permission> permissions) {
        this.displayName = displayName;
        this.description = description;
        this.permissions = Collections.unmodifiableSet(permissions);
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getDescription() {
        return description;
    }

    public Set<Permission> getPermissions() {
        return permissions;
    }

    /**
     * Check if this role has a specific permission.
     */
    public boolean hasPermission(Permission permission) {
        // SYSTEM_ADMIN implies all permissions
        if (permissions.contains(Permission.SYSTEM_ADMIN)) {
            return true;
        }
        // Check direct permission
        if (permissions.contains(permission)) {
            return true;
        }
        // Check implied permissions
        for (Permission p : permissions) {
            if (p.implies(permission)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Get role by display name.
     */
    public static Role fromDisplayName(String displayName) {
        for (Role r : values()) {
            if (r.displayName.equalsIgnoreCase(displayName)) {
                return r;
            }
        }
        return CUSTOM;
    }
}
