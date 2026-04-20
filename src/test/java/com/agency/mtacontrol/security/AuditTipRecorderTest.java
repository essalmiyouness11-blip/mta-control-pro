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

class AuditTipRecorderTest {

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);

    @TempDir Path tmp;
    private AuditChainSigner signer;
    private AuditChainVerifier verifier;
    private Path logDir;

    @BeforeEach
    void setup() throws Exception {
        signer = new AuditChainSigner(tmp.resolve("key"));
        logDir = tmp.resolve("audit");
        Files.createDirectories(logDir);
        verifier = new AuditChainVerifier(signer, logDir);
    }

    private AuditLogger.AuditEntry makeEntry(String prevHmac, String detail) {
        AuditLogger.AuditEntry e = new AuditLogger.AuditEntry();
        e.setTimestamp(Instant.parse("2025-01-01T00:00:00Z"));
        e.setAction("LOGIN");
        e.setDetails(detail);
        e.setUsername("alice");
        e.setMachineId("m1");
        e.setRole("ADMIN");
        byte[] canon = AuditChainSigner.canonicalize(
                e.getTimestamp().toString(), e.getAction(), e.getDetails(),
                null, e.getUsername(), null, e.getMachineId(), e.getRole());
        e.setPrevHmac(prevHmac);
        e.setHmac(signer.sign(prevHmac, canon));
        return e;
    }

    private void writeEntries(List<AuditLogger.AuditEntry> entries) throws Exception {
        Path file = logDir.resolve("audit-2025-01-01.jsonl");
        StringBuilder sb = new StringBuilder();
        for (AuditLogger.AuditEntry e : entries) sb.append(MAPPER.writeValueAsString(e)).append('\n');
        Files.writeString(file, sb.toString(), StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
    }

    @Test
    void captureWritesSnapshotFile() throws Exception {
        AuditLogger.AuditEntry e1 = makeEntry(AuditChainSigner.GENESIS_HMAC, "one");
        AuditLogger.AuditEntry e2 = makeEntry(e1.getHmac(), "two");
        writeEntries(List.of(e1, e2));

        AuditTipRecorder r = new AuditTipRecorder(tmp, verifier, "mach-1");
        AuditTipSnapshot snap = r.capture("test");

        assertNotNull(snap);
        assertEquals(2, snap.getCount());
        assertEquals(e2.getHmac(), snap.getTipHmac());
        assertEquals("mach-1", snap.getMachineId());
        assertEquals("test", snap.getTrigger());
        assertTrue(Files.exists(tmp.resolve("audit-tips.jsonl")));
    }

    @Test
    void loadMostRecentReturnsLatestSnapshot() throws Exception {
        AuditLogger.AuditEntry e1 = makeEntry(AuditChainSigner.GENESIS_HMAC, "one");
        writeEntries(List.of(e1));

        AuditTipRecorder r = new AuditTipRecorder(tmp, verifier, "m");
        r.capture("first");
        AuditLogger.AuditEntry e2 = makeEntry(e1.getHmac(), "two");
        writeEntries(List.of(e1, e2));
        r.capture("second");

        AuditTipSnapshot latest = r.loadMostRecent();
        assertNotNull(latest);
        assertEquals(2, latest.getCount());
        assertEquals("second", latest.getTrigger());
    }

    @Test
    void checkForTruncationDetectsDeletedTrailingEntries() throws Exception {
        // Start with 3 entries, snapshot, then delete the last one
        AuditLogger.AuditEntry e1 = makeEntry(AuditChainSigner.GENESIS_HMAC, "one");
        AuditLogger.AuditEntry e2 = makeEntry(e1.getHmac(), "two");
        AuditLogger.AuditEntry e3 = makeEntry(e2.getHmac(), "three");
        writeEntries(List.of(e1, e2, e3));

        AuditTipRecorder r = new AuditTipRecorder(tmp, verifier, "m");
        r.capture("before-tamper");

        // Silently truncate to 2 entries
        writeEntries(List.of(e1, e2));

        String truncation = r.checkForTruncation();
        assertNotNull(truncation, "Truncation should be detected");
        assertTrue(truncation.contains("TRAILING DELETION"),
                "Message should clearly flag trailing deletion: " + truncation);
        assertTrue(truncation.contains("1 entries silently removed"),
                "Should specify how many: " + truncation);
    }

    @Test
    void checkForTruncationReturnsNullWhenHealthy() throws Exception {
        AuditLogger.AuditEntry e1 = makeEntry(AuditChainSigner.GENESIS_HMAC, "one");
        writeEntries(List.of(e1));

        AuditTipRecorder r = new AuditTipRecorder(tmp, verifier, "m");
        r.capture("baseline");

        // Add more entries — healthy growth
        AuditLogger.AuditEntry e2 = makeEntry(e1.getHmac(), "two");
        AuditLogger.AuditEntry e3 = makeEntry(e2.getHmac(), "three");
        writeEntries(List.of(e1, e2, e3));

        assertNull(r.checkForTruncation(), "Growth from 1 to 3 entries should be healthy");
    }

    @Test
    void checkForTruncationReturnsNullOnFirstRun() {
        AuditTipRecorder r = new AuditTipRecorder(tmp, verifier, "m");
        assertNull(r.checkForTruncation(),
                "No prior snapshot = first run = healthy (nothing to compare)");
    }

    @Test
    void snapshotFileIsAppendOnly() throws Exception {
        AuditLogger.AuditEntry e1 = makeEntry(AuditChainSigner.GENESIS_HMAC, "one");
        writeEntries(List.of(e1));

        AuditTipRecorder r = new AuditTipRecorder(tmp, verifier, "m");
        r.capture("a");
        r.capture("b");
        r.capture("c");

        List<String> lines = Files.readAllLines(tmp.resolve("audit-tips.jsonl"));
        long nonEmpty = lines.stream().filter(l -> !l.isBlank()).count();
        assertEquals(3, nonEmpty, "Each capture appends one line");
    }
}
