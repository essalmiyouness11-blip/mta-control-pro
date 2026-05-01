package com.agency.mtacontrol.security;

/**
 * Granular permissions for MTA Control Center operations.
 * Permissions follow the pattern: RESOURCE_ACTION
 */
public enum Permission {
    // IP Management
    IP_VIEW("ip:view", "View IP Allocations", "View Elastic IPs and their status"),
    IP_ALLOCATE("ip:allocate", "Allocate IPs", "Allocate new Elastic IP addresses"),
    IP_RELEASE("ip:release", "Release IPs", "Release Elastic IP addresses"),
    IP_RENEW("ip:renew", "Renew IPs", "Execute IP renewal operations"),
    IP_ASSOCIATE("ip:associate", "Associate IPs", "Associate/disassociate IPs with instances"),
    IP_BULK_MANAGE("ip:bulk", "Bulk IP Operations", "Perform bulk IP management operations"),

    // PTR/Reverse DNS
    PTR_VIEW("ptr:view", "View PTR Records", "View reverse DNS records"),
    PTR_SET("ptr:set", "Set PTR Records", "Configure reverse DNS records"),
    PTR_REMOVE("ptr:remove", "Remove PTR Records", "Remove reverse DNS records"),

    // DNS Management
    DNS_VIEW("dns:view", "View DNS", "View DNS records and domains"),
    DNS_MANAGE("dns:manage", "Manage DNS", "Create, modify, delete DNS records"),
    DNS_DOMAIN_CREATE("dns:domain:create", "Create Domains", "Create new DNS domains"),

    // Credentials Management
    CREDENTIALS_VIEW("credentials:view", "View Credentials", "View stored credentials (masked)"),
    CREDENTIALS_MANAGE("credentials:manage", "Manage Credentials", "Add, edit, delete credentials"),
    CREDENTIALS_EXPORT("credentials:export", "Export Credentials", "Export credentials (sensitive)"),

    // Operations
    OPERATIONS_VIEW("operations:view", "View Operations", "View background operations"),
    OPERATIONS_EXECUTE("operations:execute", "Execute Operations", "Start background operations"),
    OPERATIONS_CANCEL("operations:cancel", "Cancel Operations", "Cancel running operations"),

    // Settings
    SETTINGS_VIEW("settings:view", "View Settings", "View application settings"),
    SETTINGS_MANAGE("settings:manage", "Manage Settings", "Modify application settings"),

    // User/License Management (Admin only)
    USERS_VIEW("users:view", "View Users", "View user licenses and permissions"),
    USERS_MANAGE("users:manage", "Manage Users", "Create, modify, revoke user licenses"),
    USERS_AUDIT("users:audit", "View Audit Log", "View security audit logs"),

    // EC2 Instance Operations
    EC2_TERMINATE("ec2:terminate", "Terminate EC2 Instances", "Permanently terminate EC2 instances"),
    EC2_LAUNCH("ec2:launch", "Launch EC2 Instances", "Launch new EC2 instances"),
    /**
     * Distinct from {@link #EC2_LAUNCH} so admins can grant Spot Fleet
     * authority to specific operators without also enabling on-demand
     * EC2 launches. ADMIN inherits this; OPERATOR does NOT by default
     * — admins must explicitly tick it per operator in User Details.
     */
    SPOT_FLEET_MANAGE("ec2:spot-fleet:manage", "Manage Spot Fleet",
            "Create, modify, and cancel Spot Fleet requests (admin-only by default)"),

    /**
     * Rename instances/servers (Name tag for AWS/Azure, registry name for Manual Servers).
     * Single + bulk + inline-edit. Granted to ADMIN and OPERATOR by default.
     */
    INSTANCE_RENAME("instance:rename", "Rename Instances",
            "Rename EC2 instances, Azure VMs, and Manual Servers (single, bulk, inline-edit)"),

    // Manual Server Operations
    MANUAL_SERVER_MANAGE("manual:manage", "Manage Manual Servers", "Add, edit, delete manual servers"),

    // SSH Credential Management
    SSH_MANAGE("ssh:manage", "Manage SSH Credentials", "Add, edit, delete SSH credentials"),

    // PMTA Infrastructure
    PMTA_CONFIG("pmta:config", "Manage PMTA Config", "Edit PMTA configuration files"),

    // System
    SYSTEM_ADMIN("system:admin", "System Administration", "Full system administration access"),

    // Azure VM Operations
    AZURE_VM_VIEW("azure:vm:view", "View Azure VMs", "View Azure Virtual Machines"),
    AZURE_VM_CREATE("azure:vm:create", "Create Azure VMs", "Create new Azure Virtual Machines"),
    AZURE_VM_DELETE("azure:vm:delete", "Delete Azure VMs", "Delete/Terminate Azure Virtual Machines"),
    AZURE_VM_START("azure:vm:start", "Start Azure VMs", "Start Azure Virtual Machines"),
    AZURE_VM_STOP("azure:vm:stop", "Stop Azure VMs", "Stop Azure Virtual Machines"),
    AZURE_VM_REBOOT("azure:vm:reboot", "Reboot Azure VMs", "Reboot Azure Virtual Machines"),

    // Azure IP Operations
    AZURE_IP_VIEW("azure:ip:view", "View Azure IPs", "View Azure Public IP Addresses"),
    AZURE_IP_ALLOCATE("azure:ip:allocate", "Allocate Azure IPs", "Allocate new Azure Public IPs"),
    AZURE_IP_RELEASE("azure:ip:release", "Release Azure IPs", "Release Azure Public IP Addresses"),
    AZURE_IP_ASSOCIATE("azure:ip:associate", "Associate Azure IPs", "Associate/Disassociate Azure IPs with VMs"),

    // Azure Resource Management
    AZURE_RESOURCE_GROUP_VIEW("azure:rg:view", "View Resource Groups", "View Azure Resource Groups"),

    // Team Sync
    TEAM_SYNC_MANAGE("team:sync:manage", "Manage Team Sync", "Configure and manage team vault synchronization"),
    TEAM_SYNC_FORCE_PUSH("team:sync:forcepush", "Force Push Sync", "Force overwrite remote vault with local changes");

    private final String code;
    private final String displayName;
    private final String description;

    Permission(String code, String displayName, String description) {
        this.code = code;
        this.displayName = displayName;
        this.description = description;
    }

    public String getCode() {
        return code;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getDescription() {
        return description;
    }

    /**
     * Parse permission from code string.
     */
    public static Permission fromCode(String code) {
        for (Permission p : values()) {
            if (p.code.equals(code)) {
                return p;
            }
        }
        return null;
    }

    /**
     * Check if this permission implies another permission.
     * For example, SYSTEM_ADMIN implies all other permissions.
     */
    public boolean implies(Permission other) {
        if (this == SYSTEM_ADMIN) {
            return true; // Admin has all permissions
        }
        if (this == other) {
            return true;
        }
        // Resource-level implications
        if (this == CREDENTIALS_MANAGE && other == CREDENTIALS_VIEW) {
            return true;
        }
        if (this == DNS_MANAGE && other == DNS_VIEW) {
            return true;
        }
        if (this == SETTINGS_MANAGE && other == SETTINGS_VIEW) {
            return true;
        }
        if (this == USERS_MANAGE && (other == USERS_VIEW || other == USERS_AUDIT)) {
            return true;
        }
        if (this == IP_BULK_MANAGE && (other == IP_VIEW || other == IP_ALLOCATE ||
                other == IP_RELEASE || other == IP_ASSOCIATE)) {
            return true;
        }
        // EC2 implications
        if ((this == EC2_TERMINATE || this == EC2_LAUNCH) && other == IP_VIEW) {
            return true;
        }
        // Manual server implications
        if (this == MANUAL_SERVER_MANAGE && other == IP_VIEW) {
            return true;
        }
        // SSH implications
        if (this == SSH_MANAGE && other == CREDENTIALS_VIEW) {
            return true;
        }
        // PMTA implications
        if (this == PMTA_CONFIG && other == OPERATIONS_VIEW) {
            return true;
        }
        // Azure-specific implications
        if (this == AZURE_VM_CREATE && other == AZURE_VM_VIEW) {
            return true;
        }
        if (this == AZURE_VM_DELETE && other == AZURE_VM_VIEW) {
            return true;
        }
        if (this == AZURE_VM_START && other == AZURE_VM_VIEW) {
            return true;
        }
        if (this == AZURE_VM_STOP && other == AZURE_VM_VIEW) {
            return true;
        }
        if (this == AZURE_VM_REBOOT && other == AZURE_VM_VIEW) {
            return true;
        }
        if (this == AZURE_IP_ALLOCATE && other == AZURE_IP_VIEW) {
            return true;
        }
        if (this == AZURE_IP_RELEASE && other == AZURE_IP_VIEW) {
            return true;
        }
        if (this == AZURE_IP_ASSOCIATE && other == AZURE_IP_VIEW) {
            return true;
        }
        return false;
    }

    /**
     * Get the resource category for this permission.
     */
    public String getCategory() {
        String[] parts = code.split(":");
        return parts.length > 0 ? parts[0].toUpperCase() : "OTHER";
    }
}
