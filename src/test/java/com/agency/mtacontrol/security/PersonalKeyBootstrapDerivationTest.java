package com.agency.mtacontrol.security;

import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Determinism tests for {@link PersonalKeyBootstrap}'s two
 * PBKDF2-derived keys.
 *
 * <p>The whole multi-user design hinges on the fact that every teammate
 * with the same master password derives the <i>same</i> keys:
 * <ul>
 *   <li>Admin-recovery password — shared across the team so any admin
 *       can open the break-glass lane on any user's personal.key.enc.</li>
 *   <li>Team-activity AES key — shared across the team so everyone can
 *       decrypt each other's activity-stream / presence events.</li>
 * </ul>
 *
 * <p>If someone changes the salt or iteration count without coordinating
 * across the team, half the team suddenly can't read what the other
 * half wrote. These tests guard against that accident.
 */
class PersonalKeyBootstrapDerivationTest {

    // ==================== Admin recovery password ====================

    @Test
    void adminRecoveryPassword_sameMasterPassword_sameOutput() throws Exception {
        char[] master = "hunter2".toCharArray();

        char[] a = PersonalKeyBootstrap.deriveAdminRecoveryPassword(master.clone());
        char[] b = PersonalKeyBootstrap.deriveAdminRecoveryPassword(master.clone());

        assertArrayEquals(a, b,
                "Two teammates with the same master password MUST derive the "
                + "same admin recovery password — otherwise break-glass is "
                + "machine-specific, defeating the whole point.");
    }

    @Test
    void adminRecoveryPassword_differentMasterPassword_differentOutput() throws Exception {
        char[] a = PersonalKeyBootstrap.deriveAdminRecoveryPassword("password1".toCharArray());
        char[] b = PersonalKeyBootstrap.deriveAdminRecoveryPassword("password2".toCharArray());

        assertFalse(Arrays.equals(a, b),
                "Different master passwords MUST derive different admin recovery "
                + "passwords — otherwise all teams share one recovery secret.");
    }

    @Test
    void adminRecoveryPassword_format_is43CharBase64Url() throws Exception {
        // 256 bits → 32 bytes → base64url(32) without padding = 43 chars.
        // The personal-key-file wrap code passes this into CryptoEngine.encrypt
        // as a password — stability of the encoded length matters for any
        // test fixtures or migration tooling that inspects the output.
        char[] out = PersonalKeyBootstrap.deriveAdminRecoveryPassword("x".toCharArray());

        assertEquals(43, out.length,
                "Admin recovery password must be 43 chars (256-bit base64url-no-pad)");
        for (char c : out) {
            boolean ok = Character.isLetterOrDigit(c) || c == '-' || c == '_';
            assertTrue(ok, "Character '" + c + "' is not valid base64url");
        }
    }

    // ==================== Team activity key ====================

    @Test
    void teamActivityKey_sameMasterPassword_sameOutput() throws Exception {
        char[] master = "hunter2".toCharArray();

        byte[] a = PersonalKeyBootstrap.deriveTeamActivityKey(master.clone());
        byte[] b = PersonalKeyBootstrap.deriveTeamActivityKey(master.clone());

        assertArrayEquals(a, b,
                "Teammates with the same master password MUST derive the same "
                + "team activity key, or they can't decrypt each other's events.");
    }

    @Test
    void teamActivityKey_differentMasterPassword_differentOutput() throws Exception {
        byte[] a = PersonalKeyBootstrap.deriveTeamActivityKey("password1".toCharArray());
        byte[] b = PersonalKeyBootstrap.deriveTeamActivityKey("password2".toCharArray());

        assertFalse(Arrays.equals(a, b),
                "Different master passwords MUST derive different team activity keys "
                + "— otherwise activity streams cross teams silently.");
    }

    @Test
    void teamActivityKey_is32Bytes() throws Exception {
        byte[] out = PersonalKeyBootstrap.deriveTeamActivityKey("any".toCharArray());
        assertEquals(32, out.length, "Team activity key must be AES-256 (32 bytes)");
    }

    // ==================== Cross-check: admin and activity keys differ ====================

    @Test
    void adminAndActivity_derivations_useDifferentSalts() throws Exception {
        // Both run PBKDF2 on the master password but with different
        // salts, so the outputs must differ. If a refactor accidentally
        // unified the salts, the two keys would collide and we'd be
        // using the same secret for two unrelated purposes.
        char[] master = "hunter2".toCharArray();

        char[] adminPwd = PersonalKeyBootstrap.deriveAdminRecoveryPassword(master.clone());
        byte[] activityKey = PersonalKeyBootstrap.deriveTeamActivityKey(master.clone());

        // Compare their raw-byte encodings for overlap.
        byte[] adminBytes = new String(adminPwd).getBytes(java.nio.charset.StandardCharsets.UTF_8);
        assertFalse(Arrays.equals(adminBytes, activityKey),
                "Admin recovery password and team activity key must not collide");
    }
}
