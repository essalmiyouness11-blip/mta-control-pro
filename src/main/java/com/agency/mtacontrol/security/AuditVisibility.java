package com.agency.mtacontrol.security;

import java.util.ArrayList;
import java.util.List;

/**
 * Role-scoped audit-entry filtering.
 *
 * <p>Administrators (SUPER_ADMIN, ADMIN) see every audit entry across the
 * team. Operators and viewers see only entries they themselves generated,
 * so they cannot observe what other operators on the team have done.
 *
 * <p>Applied once at read time by the dashboard and the audit-log viewer;
 * the underlying log file itself is unchanged.
 */
public final class AuditVisibility {

    private AuditVisibility() {}

    /** Filter for {@link AuditLogger.AuditEntry} items. */
    public static List<AuditLogger.AuditEntry> scope(List<AuditLogger.AuditEntry> all) {
        if (all == null || all.isEmpty() || canSeeAll()) return all;
        String me = currentUsername();
        if (me == null) return List.of();
        List<AuditLogger.AuditEntry> out = new ArrayList<>(all.size());
        for (AuditLogger.AuditEntry e : all) {
            if (e != null && me.equals(e.getUsername())) out.add(e);
        }
        return out;
    }

    /** Filter for {@link com.agency.mtacontrol.service.OperationAuditLog.AuditEntry}. */
    public static List<com.agency.mtacontrol.service.OperationAuditLog.AuditEntry> scopeOps(
            List<com.agency.mtacontrol.service.OperationAuditLog.AuditEntry> all) {
        if (all == null || all.isEmpty() || canSeeAll()) return all;
        String me = currentUsername();
        if (me == null) return List.of();
        List<com.agency.mtacontrol.service.OperationAuditLog.AuditEntry> out = new ArrayList<>(all.size());
        for (var e : all) {
            if (e != null && me.equals(e.getUsername())) out.add(e);
        }
        return out;
    }

    /** True if the current user is an administrator with full audit visibility. */
    public static boolean canSeeAll() {
        try {
            Role r = UserSession.getInstance().getRole();
            return r == Role.SUPER_ADMIN || r == Role.ADMIN;
        } catch (Exception ignored) {
            return false;
        }
    }

    private static String currentUsername() {
        try {
            UserSession s = UserSession.getInstance();
            return s.isAuthenticated() ? s.getUsername() : null;
        } catch (Exception ignored) {
            return null;
        }
    }
}
