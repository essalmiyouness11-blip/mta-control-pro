package com.agency.mtacontrol.security;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Characterization tests for the v2 "MTP1" raw-key AEAD path
 * ({@link CryptoEngine#encryptWithKey} / {@link CryptoEngine#decryptWithKey}).
 * The PBKDF2 path has its own coverage elsewhere; this focuses on the
 * new-format invariants we rely on in Items 1–7:
 * <ul>
 *   <li>encrypt → decrypt round-trips for the same key</li>
 *   <li>output is recognisable via {@link CryptoEngine#isPersonalKeyEncrypted}</li>
 *   <li>legacy PBKDF2 output is <i>not</i> recognised as MTP1</li>
 *   <li>wrong key throws SecurityException, not silent corruption</li>
 *   <li>IV is unique per encryption (no ciphertext reuse)</li>
 * </ul>
 */
class CryptoEngineMtp1Test {

    private final CryptoEngine crypto = new CryptoEngine();
    private final SecureRandom rng = new SecureRandom();

    private byte[] freshKey() {
        byte[] key = new byte[32];
        rng.nextBytes(key);
        return key;
    }

    @Test
    void encryptDecrypt_roundTripsArbitraryPayload() {
        byte[] key = freshKey();
        byte[] payload = "workspace data: stage=draft, drafts=[…]".getBytes(StandardCharsets.UTF_8);

        byte[] ct = crypto.encryptWithKey(payload, key);
        byte[] pt = crypto.decryptWithKey(ct, key);

        assertArrayEquals(payload, pt);
    }

    @Test
    void encryptedOutput_startsWithMtp1Magic() {
        byte[] key = freshKey();
        byte[] ct = crypto.encryptWithKey("hi".getBytes(StandardCharsets.UTF_8), key);

        assertEquals('M', ct[0]);
        assertEquals('T', ct[1]);
        assertEquals('P', ct[2]);
        assertEquals('1', ct[3]);
        assertTrue(CryptoEngine.isPersonalKeyEncrypted(ct));
    }

    @Test
    void pbkdf2Output_isNotRecognisedAsMtp1() {
        // Legacy path: PBKDF2-derived key with a password. We should NOT
        // misinterpret those blobs as MTP1 — they start with a random
        // 16-byte salt, which would only collide with "MTP1" once in 2^32.
        char[] password = "hunter2".toCharArray();
        byte[] ct = crypto.encrypt("legacy".getBytes(StandardCharsets.UTF_8), password);

        assertFalse(CryptoEngine.isPersonalKeyEncrypted(ct),
                "PBKDF2 output must not look like MTP1 to avoid read-path confusion");
    }

    @Test
    void isPersonalKeyEncrypted_toleratesNullAndShortBuffers() {
        assertFalse(CryptoEngine.isPersonalKeyEncrypted(null));
        assertFalse(CryptoEngine.isPersonalKeyEncrypted(new byte[0]));
        assertFalse(CryptoEngine.isPersonalKeyEncrypted(new byte[]{'M', 'T', 'P', '1'}),
                "Bare magic with no IV or ciphertext is invalid — must not pass the sniff");
    }

    @Test
    void decryptWithKey_rejectsNonMtp1Blobs() {
        byte[] key = freshKey();
        char[] password = "pw".toCharArray();
        byte[] legacy = crypto.encrypt("x".getBytes(StandardCharsets.UTF_8), password);

        SecurityException ex = assertThrows(SecurityException.class,
                () -> crypto.decryptWithKey(legacy, key));
        assertTrue(ex.getMessage().toLowerCase().contains("v2") || ex.getMessage().toLowerCase().contains("mtp1"),
                "Error message should signal format mismatch, not a key-mismatch");
    }

    @Test
    void decryptWithKey_throwsOnWrongKey() {
        byte[] keyA = freshKey();
        byte[] keyB = freshKey();
        byte[] ct = crypto.encryptWithKey("secret".getBytes(StandardCharsets.UTF_8), keyA);

        assertThrows(SecurityException.class, () -> crypto.decryptWithKey(ct, keyB),
                "GCM tag check must fail loudly on wrong key — no silent garbage out");
    }

    @Test
    void encryptWithKey_rejectsBadKeySize() {
        byte[] payload = "x".getBytes();
        assertThrows(IllegalArgumentException.class,
                () -> crypto.encryptWithKey(payload, new byte[16]),
                "16-byte key (AES-128) must be rejected — policy is AES-256 only");
        assertThrows(IllegalArgumentException.class,
                () -> crypto.encryptWithKey(payload, null));
    }

    @Test
    void consecutiveEncryptions_produceDifferentCiphertexts() {
        byte[] key = freshKey();
        byte[] payload = "same message".getBytes(StandardCharsets.UTF_8);

        byte[] ctA = crypto.encryptWithKey(payload, key);
        byte[] ctB = crypto.encryptWithKey(payload, key);

        assertFalse(java.util.Arrays.equals(ctA, ctB),
                "IV is random per call — identical plaintext must not produce identical ciphertext");
        // But both must still round-trip.
        assertArrayEquals(payload, crypto.decryptWithKey(ctA, key));
        assertArrayEquals(payload, crypto.decryptWithKey(ctB, key));
    }
}
