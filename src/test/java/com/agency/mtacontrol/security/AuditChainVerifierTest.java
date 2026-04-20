package com.agency.mtacontrol.security;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AuditChainVerifierTest {

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);

    @TempDir Path tmp;
    private AuditChainSigner signer;
    private Path logDir;

    @BeforeEach
    void setup() throws Exception {
        signer = new AuditChainSigner(tmp.resolve("key"));
        logDir = tmp.resolve("audit");
        Files.createDirectories(logDir);
    }

    private AuditLogger.AuditEntry makeEntry(String prevHmac, String action, String user) {
        AuditLogger.AuditEntry e = new AuditLogger.AuditEntry();
        e.setTimestamp(Instant.parse("2025-01-01T00:00:00Z"));
        e.setAction(action);
        e.setDetails("test");
        e.setUsername(user);
        e.setMachineId("m");
        e.setRole("ADMIN");
        byte[] canon = AuditChainSigner.canonicalize(
                e.getTimestamp().toString(), e.getAction(), e.getDetails(),
                e.getAdditionalData(), e.getUsername(), e.getSessionId(),
                e.getMachineId(), e.getRole());
        e.setPrevHmac(prevHmac);
        e.setHmac(signer.sign(prevHmac, canon));
        return e;
    }

    private void writeEntries(List<AuditLogger.AuditEntry> entries) throws Exception {
        Path file = logDir.resolve("audit-2025-01-01.jsonl");
        StringBuilder sb = new StringBuilder();
        for (AuditLogger.AuditEntry e : entries) {
            sb.append(MAPPER.writeValueAsString(e)).append('\n');
        }
        Files.writeString(file, sb.toString(), StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
    }

    @Test
    void okWhenEmptyDirectory() {
        AuditChainVerifier v = new AuditChainVerifier(signer, logDir);
        AuditChainVerifier.Result r = v.verifyAll();
        assertTrue(r.ok);
        assertEquals(0, r.totalEntries);
    }

    @Test
    void okForWellFormedChain() throws Exception {
        AuditLogger.AuditEntry e1 = makeEntry(AuditChainSigner.GENESIS_HMAC, "LOGIN", "alice");
        AuditLogger.AuditEntry e2 = makeEntry(e1.getHmac(), "VAULT_MODIFIED", "alice");
        AuditLogger.AuditEntry e3 = makeEntry(e2.getHmac(), "LOGOUT", "alice");
        writeEntries(List.of(e1, e2, e3));

        AuditChainVerifier.Result r = new AuditChainVerifier(signer, logDir).verifyAll();
        assertTrue(r.ok, "Valid chain should verify: " + r.summary());
        assertEquals(3, r.verifiedEntries);
        assertEquals(0, r.unsignedEntries);
    }

    @Test
    void detectsModifiedEntry() throws Exception {
        AuditLogger.AuditEntry e1 = makeEntry(AuditChainSigner.GENESIS_HMAC, "LOGIN", "alice");
        AuditLogger.AuditEntry e2 = makeEntry(e1.getHmac(), "VAULT_MODIFIED", "alice");
        // Tamper with details AFTER hmac was computed — the fields don't match the hmac anymore
        e2.setDetails("TAMPERED");
        writeEntries(List.of(e1, e2));

        AuditChainVerifier.Result r = new AuditChainVerifier(signer, logDir).verifyAll();
        assertFalse(r.ok, "Tampered entry should fail verification");
        assertTrue(r.reason.contains("hmac mismatch") || r.reason.contains("modified"),
                "Reason should describe the failure: " + r.reason);
    }

    @Test
    void detectsDeletedMiddleEntry() throws Exception {
        AuditLogger.AuditEntry e1 = makeEntry(AuditChainSigner.GENESIS_HMAC, "LOGIN", "alice");
        AuditLogger.AuditEntry e2 = makeEntry(e1.getHmac(), "VAULT_MODIFIED", "alice");
        AuditLogger.AuditEntry e3 = makeEntry(e2.getHmac(), "LOGOUT", "alice");
        // Skip e2 — e3's prevHmac points at e2's hmac, but the file only has e1 then e3
        writeEntries(List.of(e1, e3));

        AuditChainVerifier.Result r = new AuditChainVerifier(signer, logDir).verifyAll();
        assertFalse(r.ok, "Deleted middle entry should be detected");
        assertTrue(r.reason.contains("broken chain link"),
                "Reason should mention chain link: " + r.reason);
    }

    @Test
    void allowsLegacyUnsignedEntriesToBeSkipped() throws Exception {
        AuditLogger.AuditEntry legacy = new AuditLogger.AuditEntry();
        legacy.setTimestamp(Instant.parse("2025-01-01T00:00:00Z"));
        legacy.setAction("OLD_LOGIN");
        legacy.setUsername("u");
        // No prevHmac/hmac — legacy

        AuditLogger.AuditEntry signed = makeEntry(AuditChainSigner.GENESIS_HMAC, "LOGIN", "alice");
        writeEntries(List.of(legacy, signed));

        AuditChainVerifier.Result r = new AuditChainVerifier(signer, logDir).verifyAll();
        assertTrue(r.ok, "Legacy unsigned + new signed should pass: " + r.summary());
        assertEquals(1, r.verifiedEntries);
        assertEquals(1, r.unsignedEntries);
    }

    @Test
    void detectsWrongKeyByChainFailure(@TempDir Path otherTmp) throws Exception {
        // Sign with one key, verify with another → should fail
        AuditLogger.AuditEntry e1 = makeEntry(AuditChainSigner.GENESIS_HMAC, "LOGIN", "alice");
        writeEntries(List.of(e1));

        AuditChainSigner wrongKey = new AuditChainSigner(otherTmp.resolve("other-key"));
        AuditChainVerifier.Result r = new AuditChainVerifier(wrongKey, logDir).verifyAll();
        assertFalse(r.ok, "Verify with wrong key should fail");
    }
}
