package com.agency.mtacontrol.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SessionRegistryTest {

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    private void writeHeartbeat(Path sessionsDir, String username, Instant lastBeat) throws Exception {
        Files.createDirectories(sessionsDir);
        SessionHeartbeat hb = new SessionHeartbeat(username, "sess-" + username, "machine-x", lastBeat);
        hb.setLastHeartbeat(lastBeat);
        Files.write(sessionsDir.resolve(username + ".heartbeat"),
                MAPPER.writeValueAsBytes(hb));
    }

    @Test
    void listAllReturnsAllHeartbeats(@TempDir Path tmp) throws Exception {
        Path sessions = tmp.resolve("sessions");
        writeHeartbeat(sessions, "alice", Instant.now());
        writeHeartbeat(sessions, "bob", Instant.now().minus(Duration.ofMinutes(5)));

        SessionRegistry reg = new SessionRegistry(tmp);
        List<SessionHeartbeat> all = reg.listAll();

        assertEquals(2, all.size());
    }

    @Test
    void isOnlineTrueForFreshHeartbeat(@TempDir Path tmp) throws Exception {
        Path sessions = tmp.resolve("sessions");
        writeHeartbeat(sessions, "alice", Instant.now().minusSeconds(30));
        SessionRegistry reg = new SessionRegistry(tmp);
        assertTrue(reg.isOnline("alice"));
    }

    @Test
    void isOnlineFalseForStaleHeartbeat(@TempDir Path tmp) throws Exception {
        Path sessions = tmp.resolve("sessions");
        writeHeartbeat(sessions, "alice", Instant.now().minus(Duration.ofMinutes(5)));
        SessionRegistry reg = new SessionRegistry(tmp);
        assertFalse(reg.isOnline("alice"));
    }

    @Test
    void isOnlineFalseForUnknownUser(@TempDir Path tmp) {
        SessionRegistry reg = new SessionRegistry(tmp);
        assertFalse(reg.isOnline("ghost"));
    }

    @Test
    void revokeAllWritesStarMarker(@TempDir Path tmp) throws Exception {
        SessionRegistry reg = new SessionRegistry(tmp);
        reg.revoke("alice", null);

        Path revokeFile = tmp.resolve("sessions").resolve("alice.revoked");
        assertTrue(Files.exists(revokeFile));
        String content = Files.readString(revokeFile, StandardCharsets.UTF_8);
        assertTrue(content.contains("*"));
    }

    @Test
    void revokeSpecificSessionsWritesIds(@TempDir Path tmp) throws Exception {
        SessionRegistry reg = new SessionRegistry(tmp);
        reg.revoke("alice", List.of("sess-1", "sess-2"));

        String content = Files.readString(tmp.resolve("sessions").resolve("alice.revoked"),
                StandardCharsets.UTF_8);
        assertTrue(content.contains("sess-1"));
        assertTrue(content.contains("sess-2"));
        assertFalse(content.contains("*\n"));
    }

    @Test
    void clearRevocationDeletesFile(@TempDir Path tmp) throws Exception {
        SessionRegistry reg = new SessionRegistry(tmp);
        reg.revoke("alice", null);
        assertTrue(Files.exists(tmp.resolve("sessions").resolve("alice.revoked")));

        reg.clearRevocation("alice");
        assertFalse(Files.exists(tmp.resolve("sessions").resolve("alice.revoked")));
    }

    @Test
    void sweepStaleRemovesOldHeartbeats(@TempDir Path tmp) throws Exception {
        Path sessions = tmp.resolve("sessions");
        writeHeartbeat(sessions, "fresh", Instant.now());
        writeHeartbeat(sessions, "old", Instant.now().minus(Duration.ofHours(2)));

        SessionRegistry reg = new SessionRegistry(tmp);
        int removed = reg.sweepStale(60); // 60s window — both older than this? "fresh" is <60s

        // "old" is ~2h old, definitely stale. "fresh" is <60s.
        assertEquals(1, removed);
        assertTrue(Files.exists(sessions.resolve("fresh.heartbeat")));
        assertFalse(Files.exists(sessions.resolve("old.heartbeat")));
    }

    @Test
    void latestByUserReturnsMostRecent(@TempDir Path tmp) throws Exception {
        Path sessions = tmp.resolve("sessions");
        writeHeartbeat(sessions, "alice", Instant.now().minusSeconds(10));
        SessionRegistry reg = new SessionRegistry(tmp);

        assertTrue(reg.find("alice").isPresent());
        assertEquals("alice", reg.find("alice").get().getUsername());
    }

    @Test
    void heartbeatFreshnessRespectsWindow() {
        SessionHeartbeat hb = new SessionHeartbeat("u", "s", "m", Instant.now());
        hb.setLastHeartbeat(Instant.now().minusSeconds(30));

        assertTrue(hb.isFresh(60));
        assertFalse(hb.isFresh(10));
    }
}
