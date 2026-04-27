package com.agency.mtacontrol.security;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

/**
 * Single point of truth for filtering DNS zone lists against the current
 * user's per-user DNS domain ACL ({@code UserLicense.allowedDnsDomains}).
 *
 * <p>Every UI that enumerates DNS zones — directly via
 * {@code provider.listDomains()} or otherwise — must route the result
 * through {@link #filter(Collection)} before populating combo boxes,
 * tables, or sending the list onward to a worker. Without this filter,
 * an operator with access to one zone can still see (and target) every
 * other zone the credential happens to manage.
 *
 * <p>Admins / super-admins are pass-through. Unauthenticated callers
 * are also pass-through (CLI tooling / unit tests / pre-login init).
 * Non-admin sessions whose license is missing or has an empty
 * {@code allowedDnsDomains} set get an empty list (safe default).
 *
 * <p>Comparison is case-insensitive on the canonical zone name.
 */
public final class DnsDomainAcl {

    private DnsDomainAcl() {} // static utility

    /**
     * Filter a list of DNS zone names by the current session's allowed set.
     * Returns a new list — the input is not modified.
     */
    public static List<String> filter(Collection<String> domains) {
        if (domains == null || domains.isEmpty()) return Collections.emptyList();
        UserSession s;
        try { s = UserSession.getInstance(); }
        catch (Exception e) { return new ArrayList<>(domains); }

        if (!s.isAuthenticated()) return new ArrayList<>(domains);
        UserLicense lic = s.getCurrentLicense();
        if (lic == null) return new ArrayList<>(domains);

        // Admin / super-admin: full pass-through, no per-zone check.
        if (lic.getRole() == Role.ADMIN || lic.getRole() == Role.SUPER_ADMIN) {
            return new ArrayList<>(domains);
        }

        // Non-admin with a domain set: keep only allowed zones (case-insensitive).
        List<String> out = new ArrayList<>();
        for (String d : domains) {
            if (d != null && lic.canAccessDnsDomain(d)) out.add(d);
        }
        return out;
    }
}
