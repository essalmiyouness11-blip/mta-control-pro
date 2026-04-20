package com.agency.mtacontrol.security;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class AuditChainSignerTest {

    @Test
    void signReturnsStableHmacForSameInput(@TempDir Path tmp) {
        Path keyPath = tmp.resolve("audit.key");
        AuditChainSigner signer = new AuditChainSigner(keyPath);
        byte[] canon = AuditChainSigner.canonicalize(
                "2025-01-01T00:00:00Z", "LOGIN", "details", null, "alice", "s1", "m1", "ADMIN");
        String a = signer.sign(AuditChainSigner.GENESIS_HMAC, canon);
        String b = signer.sign(AuditChainSigner.GENESIS_HMAC, canon);
        assertEquals(a, b, "Same input should produce same HMAC");
        assertEquals(64, a.length(), "HMAC-SHA256 hex is 64 chars");
    }

    @Test
    void signProducesDifferentHmacForDifferentPrevHmac(@TempDir Path tmp) {
        AuditChainSigner signer = new AuditChainSigner(tmp.resolve("k"));
        byte[] canon = AuditChainSigner.canonicalize(
                "2025-01-01T00:00:00Z", "LOGIN", "d", null, "u", "s", "m", "r");
        String h1 = signer.sign(AuditChainSigner.GENESIS_HMAC, canon);
        String h2 = signer.sign("ffff", canon);
        assertNotEquals(h1, h2, "Different prevHmac must produce different HMAC");
    }

    @Test
    void signProducesDifferentHmacForDifferentEntry(@TempDir Path tmp) {
        AuditChainSigner signer = new AuditChainSigner(tmp.resolve("k"));
        byte[] c1 = AuditChainSigner.canonicalize("t", "LOGIN", "d1", null, "u", "s", "m", "r");
        byte[] c2 = AuditChainSigner.canonicalize("t", "LOGIN", "d2", null, "u", "s", "m", "r");
        String h1 = signer.sign(AuditChainSigner.GENESIS_HMAC, c1);
        String h2 = signer.sign(AuditChainSigner.GENESIS_HMAC, c2);
        assertNotEquals(h1, h2, "Mutated field must produce different HMAC");
    }

    @Test
    void verifyAcceptsCorrectSignature(@TempDir Path tmp) {
        AuditChainSigner signer = new AuditChainSigner(tmp.resolve("k"));
        byte[] canon = AuditChainSigner.canonicalize("t", "A", "d", null, "u", "s", "m", "r");
        String hmac = signer.sign(AuditChainSigner.GENESIS_HMAC, canon);
        assertTrue(signer.verify(AuditChainSigner.GENESIS_HMAC, canon, hmac));
    }

    @Test
    void verifyRejectsTamperedContent(@TempDir Path tmp) {
        AuditChainSigner signer = new AuditChainSigner(tmp.resolve("k"));
        byte[] original = AuditChainSigner.canonicalize("t", "A", "original", null, "u", "s", "m", "r");
        byte[] tampered = AuditChainSigner.canonicalize("t", "A", "tampered", null, "u", "s", "m", "r");
        String hmac = signer.sign(AuditChainSigner.GENESIS_HMAC, original);
        assertFalse(signer.verify(AuditChainSigner.GENESIS_HMAC, tampered, hmac));
    }

    @Test
    void verifyRejectsNullHmac(@TempDir Path tmp) {
        AuditChainSigner signer = new AuditChainSigner(tmp.resolve("k"));
        byte[] canon = AuditChainSigner.canonicalize("t", "A", "d", null, "u", "s", "m", "r");
        assertFalse(signer.verify(AuditChainSigner.GENESIS_HMAC, canon, null));
    }

    @Test
    void keyFileCreatedIfMissing(@TempDir Path tmp) throws Exception {
        Path keyPath = tmp.resolve("audit.key");
        assertFalse(Files.exists(keyPath));
        new AuditChainSigner(keyPath);
        assertTrue(Files.exists(keyPath));
        assertEquals(32, Files.size(keyPath), "Key file should be 256 bits = 32 bytes");
    }

    @Test
    void twoInstancesWithSameKeyProduceSameHmac(@TempDir Path tmp) {
        Path keyPath = tmp.resolve("shared.key");
        AuditChainSigner a = new AuditChainSigner(keyPath);
        AuditChainSigner b = new AuditChainSigner(keyPath);
        byte[] canon = AuditChainSigner.canonicalize("t", "A", "d", null, "u", "s", "m", "r");
        assertEquals(a.sign(AuditChainSigner.GENESIS_HMAC, canon),
                b.sign(AuditChainSigner.GENESIS_HMAC, canon),
                "Reloading the same key file should produce identical signatures");
    }

    @Test
    void canonicalizeIsStableAcrossCalls() {
        byte[] a = AuditChainSigner.canonicalize("t", "LOGIN", "d", "extra", "alice", "s1", "m1", "ADMIN");
        byte[] b = AuditChainSigner.canonicalize("t", "LOGIN", "d", "extra", "alice", "s1", "m1", "ADMIN");
        assertArrayEquals(a, b);
    }

    @Test
    void canonicalizeHandlesNullFields() {
        byte[] bytes = AuditChainSigner.canonicalize("t", null, null, null, null, null, null, null);
        assertNotNull(bytes);
        assertTrue(bytes.length > 0);
    }
}
