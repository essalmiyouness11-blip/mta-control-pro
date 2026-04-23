package com.agency.mtacontrol.security;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

/**
 * End-to-end test for the break-glass path. Exercises
 * {@link AdminBreakGlassService} against a real on-disk
 * {@code personal.key.enc} created by {@link PersonalKeyService} —
 * catches the integration bugs unit tests can't: salt drift between the
 * two derivation implementations, path resolution, file-format
 * incompatibility.
 *
 * <p>Side effects that require app wiring (AuditLogger, activity
 * stream, session state) are all self-swallowing when the app isn't
 * initialized, so this test runs standalone without any fixtures.
 */
class AdminBreakGlassServiceTest {

    /**
     * Create a personal key file for {@code username} wrapped with the
     * admin recovery password derived from {@code masterPassword} — the
     * exact same derivation the break-glass service will redo on unwrap.
     * Returns the raw 32-byte key so the caller can assert equality.
     */
    private byte[] provision(Path vault, String username, char[] userPwd, char[] masterPwd) throws Exception {
        PersonalKeyService svc = new PersonalKeyService(vault);
        byte[] key = svc.generatePersonalKey();
        char[] adminRecoveryPwd = PersonalKeyBootstrap.deriveAdminRecoveryPassword(masterPwd.clone());
        try {
            svc.savePersonalKey(username, key, userPwd, adminRecoveryPwd);
        } finally {
            Arrays.fill(adminRecoveryPwd, '\0');
        }
        return key;
    }

    // ==================== Happy path ====================

    @Test
    void breakGlass_returnsSameKeyAsUserLane(@TempDir Path vault) throws Exception {
        char[] master = "team-master-secret".toCharArray();
        byte[] expected = provision(vault, "alice", "alice-pw".toCharArray(), master);

        AdminBreakGlassService svc = new AdminBreakGlassService(vault);
        byte[] viaBreakGlass = svc.unwrapUserPersonalKey("alice", master.clone(),
                "compliance review 2026-Q2");

        assertArrayEquals(expected, viaBreakGlass,
                "Admin break-glass lane MUST yield the same key as the user's own "
                + "lane — otherwise admin reads would decrypt to garbage.");
    }

    @Test
    void breakGlass_matchesServiceAndBootstrapDerivations(@TempDir Path vault) throws Exception {
        // Regression guard: AdminBreakGlassService has its own copy of
        // deriveAdminRecoveryPassword (to stay independent of bootstrap).
        // If someone changes one side's salt/iterations and forgets the
        // other, break-glass silently stops working. This test catches
        // that by provisioning via bootstrap's derivation and unwrapping
        // via the service — any drift blows up as SecurityException.
        char[] master = "drift-check".toCharArray();
        provision(vault, "bob", "bob-pw".toCharArray(), master);

        AdminBreakGlassService svc = new AdminBreakGlassService(vault);
        assertDoesNotThrow(() -> svc.unwrapUserPersonalKey("bob", master.clone(), "drift check"),
                "AdminBreakGlassService and PersonalKeyBootstrap must use the SAME "
                + "PBKDF2 salt and iteration count for admin-recovery derivation.");
    }

    @Test
    void breakGlass_wipesNothingOfCallersInputs(@TempDir Path vault) throws Exception {
        // Contract: we wipe the buffers we OWN (the derived recovery pwd)
        // but must not scrub the caller's master-password buffer — the
        // caller may reuse it. This also documents the ownership rule.
        char[] master = "owned-by-caller".toCharArray();
        char[] masterCopy = master.clone();
        provision(vault, "alice", "pw".toCharArray(), master);

        new AdminBreakGlassService(vault).unwrapUserPersonalKey("alice", master, "audit");

        assertArrayEquals(masterCopy, master,
                "Service must NOT mutate the caller's master-password buffer");
    }

    // ==================== Failure modes ====================

    @Test
    void breakGlass_throwsOnMissingUser(@TempDir Path vault) {
        AdminBreakGlassService svc = new AdminBreakGlassService(vault);
        SecurityException ex = assertThrows(SecurityException.class, () ->
                svc.unwrapUserPersonalKey("ghost", "m".toCharArray(), "r"));
        assertTrue(ex.getMessage().toLowerCase().contains("no personal key"));
    }

    @Test
    void breakGlass_refusesBlankReason(@TempDir Path vault) throws Exception {
        provision(vault, "alice", "pw".toCharArray(), "master".toCharArray());
        AdminBreakGlassService svc = new AdminBreakGlassService(vault);

        assertThrows(IllegalArgumentException.class, () ->
                svc.unwrapUserPersonalKey("alice", "master".toCharArray(), ""));
        assertThrows(IllegalArgumentException.class, () ->
                svc.unwrapUserPersonalKey("alice", "master".toCharArray(), "   "));
        assertThrows(IllegalArgumentException.class, () ->
                svc.unwrapUserPersonalKey("alice", "master".toCharArray(), null));
    }

    @Test
    void breakGlass_refusesMissingInputs(@TempDir Path vault) {
        AdminBreakGlassService svc = new AdminBreakGlassService(vault);
        assertThrows(IllegalArgumentException.class, () ->
                svc.unwrapUserPersonalKey(null, "m".toCharArray(), "r"));
        assertThrows(IllegalArgumentException.class, () ->
                svc.unwrapUserPersonalKey("", "m".toCharArray(), "r"));
        assertThrows(IllegalArgumentException.class, () ->
                svc.unwrapUserPersonalKey("alice", null, "r"));
        assertThrows(IllegalArgumentException.class, () ->
                svc.unwrapUserPersonalKey("alice", new char[0], "r"));
    }

    @Test
    void breakGlass_throwsOnWrongMasterPassword(@TempDir Path vault) throws Exception {
        provision(vault, "alice", "pw".toCharArray(), "correct-master".toCharArray());
        AdminBreakGlassService svc = new AdminBreakGlassService(vault);

        assertThrows(Exception.class, () ->
                svc.unwrapUserPersonalKey("alice", "wrong-master".toCharArray(),
                        "trying the wrong password"));
    }

    @Test
    void breakGlass_wrongMasterPassword_leavesNoPersistentSideEffects(@TempDir Path vault) throws Exception {
        // Hardening: a failed break-glass attempt should not mutate the
        // personal.key.enc file or create stray artefacts. Verify by
        // checksumming before and after.
        char[] master = "correct-master".toCharArray();
        provision(vault, "alice", "pw".toCharArray(), master);
        Path keyFile = vault.resolve("users").resolve("alice").resolve("personal.key.enc");
        byte[] before = java.nio.file.Files.readAllBytes(keyFile);

        AdminBreakGlassService svc = new AdminBreakGlassService(vault);
        assertThrows(Exception.class, () -> svc.unwrapUserPersonalKey(
                "alice", "wrong-master".toCharArray(), "fail probe"));

        byte[] after = java.nio.file.Files.readAllBytes(keyFile);
        assertArrayEquals(before, after,
                "Failed break-glass must leave the key file byte-identical");
    }
}
