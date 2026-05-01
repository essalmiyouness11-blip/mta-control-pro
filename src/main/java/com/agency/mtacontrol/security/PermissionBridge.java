package com.agency.mtacontrol.security;

import com.agency.mtacontrol.model.User;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.EnumSet;
import java.util.Set;

/**
 * Bridge between the existing User.Permission system and the new license-based Permission system.
 *
 * This allows gradual migration:
 * 1. Both systems can coexist
 * 2. Checks either system based on configuration
 * 3. Maps permissions between systems
 *
 * Usage:
 *   // Check if user can allocate IPs (checks both systems)
 *   if (PermissionBridge.hasPermission(User.Permission.EXECUTE_IP_OPERATIONS)) { ... }
 *
 *   // Or use the new granular permission directly
 *   if (PermissionBridge.hasPermission(Permission.IP_ALLOCATE)) { ... }
 */
public final class PermissionBridge {

    private static final Logger log = LoggerFactory.getLogger(PermissionBridge.class);

    // Configuration: which system to use
    private static boolean useLicenseSystem = false;
    private static boolean useHybridMode = true; // Check both systems

    // Reference to legacy session manager for hybrid mode
    private static SessionManager sessionManager;

    private PermissionBridge() {
        // Utility class
    }

    /**
     * Set the legacy SessionManager so the bridge can query the current user.
     * Must be called during login initialization.
     */
    public static void setSessionManager(SessionManager sm) {
        sessionManager = sm;
        log.info("PermissionBridge connected to SessionManager");
    }

    /**
     * Enable/disable the license-based permission system.
     */
    public static void setUseLicenseSystem(boolean use) {
        useLicenseSystem = use;
        log.info("License-based permissions: {}", use ? "enabled" : "disabled");
    }

    /**
     * Enable/disable hybrid mode (check both systems).
     */
    public static void setHybridMode(boolean hybrid) {
        useHybridMode = hybrid;
        log.info("Hybrid permission mode: {}", hybrid ? "enabled" : "disabled");
    }

    /**
     * Check if user has a permission (using the existing User.Permission).
     */
    public static boolean hasPermission(User.Permission legacyPermission) {
        return hasPermission(legacyPermission, null);
    }

    /**
     * Check if user has a permission (using the new Permission enum).
     */
    public static boolean hasPermission(Permission newPermission) {
        return hasPermission(null, newPermission);
    }

    /**
     * Check permission with both systems.
     */
    private static boolean hasPermission(User.Permission legacyPerm, Permission newPerm) {
        boolean legacyResult = false;
        boolean licenseResult = false;

        // Check legacy system
        if (legacyPerm != null) {
            User currentUser = getCurrentLegacyUser();
            if (currentUser != null) {
                legacyResult = currentUser.hasPermission(legacyPerm);
            }
        }

        // Check license system. IMPORTANT: read the license directly off the
        // session — never call {@code session.hasPermission(...)} from here,
        // because UserSession.hasPermission falls back to this method when
        // the license is missing, and that produces an infinite ping-pong
        // (StackOverflowError seen in the wild). Going via the license
        // breaks the loop and is the same check semantically.
        if (newPerm != null) {
            UserSession session = UserSession.getInstance();
            UserLicense lic = session.getCurrentLicense();
            if (session.isAuthenticated() && lic != null) {
                licenseResult = lic.hasPermission(newPerm);
            }
        }

        // Map between systems if needed
        if (legacyPerm != null && newPerm == null) {
            newPerm = mapToNewPermission(legacyPerm);
            if (newPerm != null) {
                UserSession session = UserSession.getInstance();
                UserLicense lic = session.getCurrentLicense();
                if (session.isAuthenticated() && lic != null) {
                    licenseResult = lic.hasPermission(newPerm);
                }
            }
        }

        if (newPerm != null && legacyPerm == null) {
            legacyPerm = mapToLegacyPermission(newPerm);
            if (legacyPerm != null) {
                User currentUser = getCurrentLegacyUser();
                if (currentUser != null) {
                    legacyResult = currentUser.hasPermission(legacyPerm);
                }
            }
        }

        // Decide based on mode
        if (useHybridMode) {
            // In hybrid mode, allow if either system grants permission
            return legacyResult || licenseResult;
        } else if (useLicenseSystem) {
            return licenseResult;
        } else {
            return legacyResult;
        }
    }

    /**
     * Map legacy permission to new permission.
     */
    public static Permission mapToNewPermission(User.Permission legacy) {
        return switch (legacy) {
            case VIEW_DASHBOARD -> Permission.IP_VIEW;
            case VIEW_INSTANCES -> Permission.IP_VIEW;
            case VIEW_ELASTIC_IPS -> Permission.IP_VIEW;
            case VIEW_DNS -> Permission.DNS_VIEW;
            case VIEW_LOGS -> Permission.OPERATIONS_VIEW;
            case EXECUTE_IP_OPERATIONS -> Permission.IP_RENEW;
            case EXECUTE_DNS_OPERATIONS -> Permission.DNS_MANAGE;
            case EXECUTE_BULK_OPERATIONS -> Permission.IP_BULK_MANAGE;
            case START_AWS_SESSION -> Permission.CREDENTIALS_VIEW;
            case CONFIGURE_AWS -> Permission.CREDENTIALS_MANAGE;
            case CONFIGURE_DNS_PROVIDERS -> Permission.CREDENTIALS_MANAGE;
            case MANAGE_USERS -> Permission.USERS_MANAGE;
            case MANAGE_TASK_GROUPS -> Permission.SETTINGS_MANAGE;
            case CHANGE_SYSTEM_SETTINGS -> Permission.SETTINGS_MANAGE;
            case EXPORT_DATA -> Permission.CREDENTIALS_EXPORT;
        };
    }

    /**
     * Map new permission to legacy permission.
     */
    public static User.Permission mapToLegacyPermission(Permission newPerm) {
        return switch (newPerm) {
            case IP_VIEW, IP_ALLOCATE, IP_RELEASE, IP_ASSOCIATE -> User.Permission.VIEW_ELASTIC_IPS;
            case IP_RENEW -> User.Permission.EXECUTE_IP_OPERATIONS;
            case IP_BULK_MANAGE -> User.Permission.EXECUTE_BULK_OPERATIONS;
            case PTR_VIEW, PTR_SET, PTR_REMOVE -> User.Permission.EXECUTE_DNS_OPERATIONS;
            case DNS_VIEW -> User.Permission.VIEW_DNS;
            case DNS_MANAGE, DNS_DOMAIN_CREATE -> User.Permission.EXECUTE_DNS_OPERATIONS;
            case CREDENTIALS_VIEW -> User.Permission.START_AWS_SESSION;
            case CREDENTIALS_MANAGE, CREDENTIALS_EXPORT -> User.Permission.CONFIGURE_AWS;
            case OPERATIONS_VIEW, OPERATIONS_EXECUTE, OPERATIONS_CANCEL -> User.Permission.VIEW_LOGS;
            case SETTINGS_VIEW, SETTINGS_MANAGE -> User.Permission.CHANGE_SYSTEM_SETTINGS;
            case USERS_VIEW, USERS_MANAGE, USERS_AUDIT -> User.Permission.MANAGE_USERS;
            case SYSTEM_ADMIN -> User.Permission.MANAGE_USERS; // Highest available
            // Azure permissions map to generic cloud operations
            case AZURE_VM_VIEW, AZURE_IP_VIEW, AZURE_RESOURCE_GROUP_VIEW -> User.Permission.VIEW_INSTANCES;
            case AZURE_VM_CREATE, AZURE_VM_DELETE -> User.Permission.CONFIGURE_AWS; // Admin-level operations
            case AZURE_VM_START, AZURE_VM_STOP, AZURE_VM_REBOOT -> User.Permission.EXECUTE_IP_OPERATIONS;
            case AZURE_IP_ALLOCATE, AZURE_IP_RELEASE, AZURE_IP_ASSOCIATE -> User.Permission.EXECUTE_IP_OPERATIONS;
            // Team Sync permissions map to admin-level
            case TEAM_SYNC_MANAGE, TEAM_SYNC_FORCE_PUSH -> User.Permission.CHANGE_SYSTEM_SETTINGS;
            // EC2 operations (incl. Spot Fleet — gated separately at the
            // new-permission layer, but maps to the same legacy bucket since
            // the legacy User.Permission enum has no spot-specific entry).
            case EC2_TERMINATE, EC2_LAUNCH, SPOT_FLEET_MANAGE, INSTANCE_RENAME -> User.Permission.CONFIGURE_AWS;
            // Manual server, SSH, PMTA
            case MANUAL_SERVER_MANAGE -> User.Permission.CONFIGURE_AWS;
            case SSH_MANAGE -> User.Permission.CONFIGURE_AWS;
            case PMTA_CONFIG -> User.Permission.CHANGE_SYSTEM_SETTINGS;
        };
    }

    /**
     * Get all new permissions that correspond to a legacy permission.
     */
    public static Set<Permission> getNewPermissionsFor(User.Permission legacy) {
        Set<Permission> perms = EnumSet.noneOf(Permission.class);

        switch (legacy) {
            case VIEW_DASHBOARD -> perms.addAll(EnumSet.of(
                    Permission.IP_VIEW, Permission.DNS_VIEW, Permission.OPERATIONS_VIEW));
            case VIEW_INSTANCES -> perms.add(Permission.IP_VIEW);
            case VIEW_ELASTIC_IPS -> perms.add(Permission.IP_VIEW);
            case VIEW_DNS -> perms.add(Permission.DNS_VIEW);
            case VIEW_LOGS -> perms.add(Permission.OPERATIONS_VIEW);
            case EXECUTE_IP_OPERATIONS -> perms.addAll(EnumSet.of(
                    Permission.IP_ALLOCATE, Permission.IP_RELEASE, Permission.IP_RENEW, Permission.IP_ASSOCIATE));
            case EXECUTE_DNS_OPERATIONS -> perms.addAll(EnumSet.of(
                    Permission.DNS_MANAGE, Permission.PTR_SET, Permission.PTR_REMOVE));
            case EXECUTE_BULK_OPERATIONS -> perms.add(Permission.IP_BULK_MANAGE);
            case START_AWS_SESSION -> perms.add(Permission.CREDENTIALS_VIEW);
            case CONFIGURE_AWS -> perms.add(Permission.CREDENTIALS_MANAGE);
            case CONFIGURE_DNS_PROVIDERS -> perms.add(Permission.CREDENTIALS_MANAGE);
            case MANAGE_USERS -> perms.addAll(EnumSet.of(
                    Permission.USERS_VIEW, Permission.USERS_MANAGE, Permission.USERS_AUDIT));
            case MANAGE_TASK_GROUPS -> perms.add(Permission.SETTINGS_MANAGE);
            case CHANGE_SYSTEM_SETTINGS -> perms.addAll(EnumSet.of(
                    Permission.SETTINGS_VIEW, Permission.SETTINGS_MANAGE));
            case EXPORT_DATA -> perms.add(Permission.CREDENTIALS_EXPORT);
        }

        return perms;
    }

    /**
     * Get the current legacy user from SessionManager.
     */
    private static User getCurrentLegacyUser() {
        if (sessionManager != null && sessionManager.isSessionActive()) {
            return sessionManager.getCurrentUser();
        }
        return null;
    }

    /**
     * Check if user is authenticated in either system.
     */
    public static boolean isAuthenticated() {
        // Check license system
        if (UserSession.getInstance().isAuthenticated()) {
            return true;
        }

        // Check legacy system
        User legacyUser = getCurrentLegacyUser();
        return legacyUser != null;
    }

    /**
     * Get current username from either system.
     */
    public static String getCurrentUsername() {
        // Prefer license system
        UserSession session = UserSession.getInstance();
        if (session.isAuthenticated()) {
            return session.getUsername();
        }

        // Fallback to legacy
        User legacyUser = getCurrentLegacyUser();
        if (legacyUser != null) {
            return legacyUser.getUsername();
        }

        return "anonymous";
    }

    /**
     * Get current role name from either system.
     */
    public static String getCurrentRoleName() {
        // Prefer license system
        UserSession session = UserSession.getInstance();
        if (session.isAuthenticated()) {
            return session.getRole().getDisplayName();
        }

        // Fallback to legacy
        User legacyUser = getCurrentLegacyUser();
        if (legacyUser != null) {
            return legacyUser.getRole().getDisplayName();
        }

        return "Unknown";
    }

    /**
     * Check if current user is an admin in either system.
     */
    public static boolean isAdmin() {
        // Check license system
        UserSession session = UserSession.getInstance();
        if (session.isAuthenticated()) {
            Role role = session.getRole();
            return role == Role.SUPER_ADMIN || role == Role.ADMIN;
        }

        // Check legacy system
        User legacyUser = getCurrentLegacyUser();
        if (legacyUser != null) {
            return legacyUser.getRole() == User.Role.ADMIN;
        }

        return false;
    }
}
