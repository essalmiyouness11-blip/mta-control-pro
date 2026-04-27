package com.agency.mtacontrol.model;

import com.agency.mtacontrol.security.Role;
import com.agency.mtacontrol.security.UserLicense;
import com.agency.mtacontrol.security.UserSession;
import com.agency.mtacontrol.service.cloud.CloudAccount;
import com.agency.mtacontrol.service.cloud.CloudAccountRegistry;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Utility for filtering vault data by cloud account scope.
 * Centralizes the account visibility logic for credentials, servers, and task groups.
 *
 * Rules:
 * - cloudAccountId == null on an entity means "shared/global" → always visible
 * - ADMIN/SUPER_ADMIN users see everything
 * - Users with empty/null allowedAccountIds see everything (unrestricted)
 * - Otherwise, only entities matching the user's allowedAccountIds are visible
 */
public final class AccountScope {

    private AccountScope() {} // Static utility

    /**
     * Get the set of cloud account IDs (UUIDs) the current user is allowed to see.
     * Returns null if unrestricted (ADMIN/SUPER_ADMIN, no restrictions, or no session).
     */
    public static Set<String> getAllowedAccountIds() {
        UserSession session = UserSession.getInstance();
        if (session == null || !session.isAuthenticated()) {
            return null;
        }
        UserLicense license = session.getCurrentLicense();
        if (license == null) {
            return null;
        }
        if (license.getRole() == Role.ADMIN || license.getRole() == Role.SUPER_ADMIN) {
            return null;
        }
        Set<String> allowed = license.getAllowedAccountIds();
        if (allowed == null || allowed.isEmpty()) {
            return null;
        }
        return allowed;
    }

    /**
     * Check if an entity with the given cloudAccountId is visible to the current user.
     * null cloudAccountId = shared/global = always visible.
     */
    public static boolean isVisible(String entityCloudAccountId) {
        if (entityCloudAccountId == null) {
            return true;
        }
        Set<String> allowed = getAllowedAccountIds();
        if (allowed == null) {
            return true;
        }
        return allowed.contains(entityCloudAccountId);
    }

    /**
     * Get the cloudAccountId to stamp on newly created entities.
     * Returns the active account's internal UUID, or null if no active account.
     */
    public static String getActiveCloudAccountId() {
        CloudAccountRegistry registry = CloudAccountRegistry.getInstance();
        if (registry == null) {
            return null;
        }
        CloudAccount active = registry.getActiveAccount();
        return active != null ? active.getId() : null;
    }

    /**
     * Filter a list of credentials by account visibility.
     *
     * <p>DNS provider credentials (Cloudflare, Namecheap, GoDaddy, DeSec) are
     * global — they are NOT tied to an AWS/Azure cloud account and must never
     * be stripped by the cloud-account scope filter. Access to DNS zones is
     * governed separately by the per-user DNS domain ACL
     * ({@code User.allowedDnsDomains} / {@code UserLicense.allowedDnsDomains})
     * enforced in {@code DnsRecordService}. Cloud credentials (AWS, Azure) and
     * any other account-scoped credentials go through the normal
     * {@link #isVisible(String)} check.
     */
    public static List<Credentials> filterCredentials(List<Credentials> all) {
        if (all == null) return List.of();
        return all.stream()
                .filter(c -> isDnsProviderCredential(c) || isVisible(c.getCloudAccountId()))
                .collect(Collectors.toList());
    }

    private static boolean isDnsProviderCredential(Credentials c) {
        return c instanceof Credentials.CloudflareCredentials
                || c instanceof Credentials.NamecheapCredentials
                || c instanceof Credentials.GodaddyCredentials
                || c instanceof Credentials.DesecCredentials;
    }

    /**
     * Filter a list of servers by account visibility.
     */
    public static List<Server> filterServers(List<Server> all) {
        if (all == null) return List.of();
        return all.stream()
                .filter(s -> isVisible(s.getCloudAccountId()))
                .collect(Collectors.toList());
    }

    /**
     * Filter a list of task groups by account visibility.
     */
    public static List<TaskGroup> filterTaskGroups(List<TaskGroup> all) {
        if (all == null) return List.of();
        return all.stream()
                .filter(tg -> isVisible(tg.getCloudAccountId()))
                .collect(Collectors.toList());
    }
}
