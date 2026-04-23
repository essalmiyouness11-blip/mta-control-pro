package com.agency.mtacontrol.security;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Characterization tests for the dual-wrap personal-key store. These
 * guarantee the invariants that Item 5's break-glass path depends on:
 * <ul>
 *   <li>Saving a key creates a file at the expected per-user path.</li>
 *   <li>Unwrapping with the user password and unwrapping with the admin
 *       recovery password both return the same 32-byte key.</li>
 *   <li>A wrong password throws SecurityException, not silent junk.</li>
 *   <li>personal key files aren't readable by PersonalKeyService after
 *       rotation except with the new passwords.</li>
 * </ul>
 */
class PersonalKeyServiceTest {

    @Test
    void savePersonalKey_createsFileAtUsersSlash(@TempDir Path vault) throws IOException {
        PersonalKeyService svc = new PersonalKeyService(vault);
        byte[] key = svc.generatePersonalKey();
        svc.savePersonalKey("alice", key,
                "userpass".toCharArray(), "adminpass".toCharArray());

        Path expected = vault.resolve("users").resolve("alice").resolve("personal.key.enc");
        assertTrue(Files.exists(expected));
        assertTrue(svc.personalKeyExists("alice"));
    }

    @Test
    void generatedKey_is32Bytes() {
        PersonalKeyService svc = new PersonalKeyService(Path.of("/tmp"));
        byte[] key = svc.generatePersonalKey();
        assertEquals(32, key.length);
    }

    @Test
    void bothLanes_unwrapToTheSameKey(@TempDir Path vault) throws Exception {
        // This is THE core invariant of the dual-wrap design: whichever
        // lane you open, you get the same 32 bytes. If this ever fails,
        // admin break-glass would decrypt files with a different key than
        // the user — data loss, silently.
        PersonalKeyService svc = new PersonalKeyService(vault);
        byte[] original = svc.generatePersonalKey();
        svc.savePersonalKey("bob", original,
                "userpass".toCharArray(), "adminpass".toCharArray());

        byte[] viaUser = svc.unwrapWithUserPassword("bob", "userpass".toCharArray());
        byte[] viaAdmin = svc.unwrapWithAdminRecovery("bob", "adminpass".toCharArray());

        assertArrayEquals(original, viaUser);
        assertArrayEquals(original, viaAdmin);
        assertArrayEquals(viaUser, viaAdmin,
                "Dual-wrap invariant: both lanes must produce the same key");
    }

    @Test
    void wrongUserPassword_throwsSecurityException(@TempDir Path vault) throws IOException {
        PersonalKeyService svc = new PersonalKeyService(vault);
        byte[] key = svc.generatePersonalKey();
        svc.savePersonalKey("bob", key,
                "correct".toCharArray(), "adminpass".toCharArray());

        assertThrows(SecurityException.class, () ->
                svc.unwrapWithUserPassword("bob", "wrong".toCharArray()));
    }

    @Test
    void wrongAdminRecoveryPassword_throwsSecurityException(@TempDir Path vault) throws IOException {
        PersonalKeyService svc = new PersonalKeyService(vault);
        byte[] key = svc.generatePersonalKey();
        svc.savePersonalKey("bob", key,
                "userpass".toCharArray(), "rightadmin".toCharArray());

        assertThrows(SecurityException.class, () ->
                svc.unwrapWithAdminRecovery("bob", "wrongadmin".toCharArray()));
    }

    @Test
    void unwrap_onMissingKey_throws(@TempDir Path vault) {
        PersonalKeyService svc = new PersonalKeyService(vault);
        assertThrows(IOException.class, () ->
                svc.unwrapWithUserPassword("ghost", "x".toCharArray()));
    }

    @Test
    void savePersonalKey_refusesDuplicateCreate(@TempDir Path vault) throws IOException {
        PersonalKeyService svc = new PersonalKeyService(vault);
        byte[] key = svc.generatePersonalKey();
        svc.savePersonalKey("bob", key,
                "p".toCharArray(), "a".toCharArray());

        assertThrows(IllegalStateException.class, () ->
                svc.savePersonalKey("bob", key, "p".toCharArray(), "a".toCharArray()));
    }

    @Test
    void rotatePersonalKey_replacesKeyAndPasswordsTogether(@TempDir Path vault) throws Exception {
        PersonalKeyService svc = new PersonalKeyService(vault);
        byte[] oldKey = svc.generatePersonalKey();
        svc.savePersonalKey("bob", oldKey,
                "oldpass".toCharArray(), "oldadmin".toCharArray());

        byte[] newKey = svc.generatePersonalKey();
        svc.rotatePersonalKey("bob", newKey,
                "newpass".toCharArray(), "newadmin".toCharArray());

        // Old credentials no longer work
        assertThrows(SecurityException.class, () ->
                svc.unwrapWithUserPassword("bob", "oldpass".toCharArray()));
        assertThrows(SecurityException.class, () ->
                svc.unwrapWithAdminRecovery("bob", "oldadmin".toCharArray()));

        // New credentials open both lanes to the same new key
        byte[] viaUser = svc.unwrapWithUserPassword("bob", "newpass".toCharArray());
        byte[] viaAdmin = svc.unwrapWithAdminRecovery("bob", "newadmin".toCharArray());
        assertArrayEquals(newKey, viaUser);
        assertArrayEquals(newKey, viaAdmin);
    }

    @Test
    void usernamePath_cannotEscapeUsersSubtree(@TempDir Path vault) {
        // The path accessor must not let a malicious username escape the
        // users/ subtree — if it did, break-glass on "../secrets" could
        // read anything on disk. Invariants:
        //   1. normalized path stays rooted under <vault>/users
        //   2. the sanitized username is a single path segment (path
        //      separators from the input must be collapsed, not honored)
        PersonalKeyService svc = new PersonalKeyService(vault);
        Path usersRoot = vault.resolve("users").normalize();
        int baseSegments = vault.normalize().getNameCount();

        for (String name : new String[]{"../../etc/passwd", "foo/bar/baz", "..\\windows\\system32"}) {
            Path p = svc.getPersonalKeyPath(name).normalize();
            assertTrue(p.startsWith(usersRoot),
                    "Sanitized path must stay under users/ for input '" + name + "': " + p);
            // Expected: <vault segments> + "users" + "<sanitized-username>" + "personal.key.enc"
            assertEquals(baseSegments + 3, p.getNameCount(),
                    "Expected one username segment under users/ for input '" + name + "': " + p);
        }
    }

    @Test
    void wipe_zerosOutKeyBuffer() {
        byte[] key = new byte[]{1, 2, 3, 4, 5, 6, 7, 8};
        PersonalKeyService.wipe(key);
        byte[] expected = new byte[8];
        assertArrayEquals(expected, key, "wipe() must zero-fill the buffer");

        // Must tolerate null without NPE
        assertDoesNotThrow(() -> PersonalKeyService.wipe(null));
    }
}
