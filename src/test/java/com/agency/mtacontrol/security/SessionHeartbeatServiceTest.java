package com.agency.mtacontrol.security;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class SessionHeartbeatServiceTest {

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);

    @Test
    void startWritesHeartbeatFileImmediately(@TempDir Path tmp) throws Exception {
        SessionHeartbeatService svc = new SessionHeartbeatService(tmp, () -> {});
        svc.start("alice", "sess-1", "m1");
        try {
            Path hbFile = svc.heartbeatPath("alice");
            assertTrue(Files.exists(hbFile), "Heartbeat file should be created synchronously on start");
            SessionHeartbeat hb = MAPPER.readValue(Files.readAllBytes(hbFile), SessionHeartbeat.class);
            assertEquals("alice", hb.getUsername());
            assertEquals("sess-1", hb.getSessionId());
            assertEquals("m1", hb.getMachineId());
            assertNotNull(hb.getLastHeartbeat());
        } finally {
            svc.stop();
        }
    }

    @Test
    void stopRemovesHeartbeatFile(@TempDir Path tmp) throws Exception {
        SessionHeartbeatService svc = new SessionHeartbeatService(tmp, () -> {});
        svc.start("alice", "sess-1", "m1");
        Path hbFile = svc.heartbeatPath("alice");
        assertTrue(Files.exists(hbFile));

        svc.stop();
        assertFalse(Files.exists(hbFile), "stop() must delete the heartbeat file — clean logout");
    }

    @Test
    void restartReplacesPreviousSchedule(@TempDir Path tmp) throws Exception {
        SessionHeartbeatService svc = new SessionHeartbeatService(tmp, () -> {});
        svc.start("alice", "sess-1", "m1");
        // Start again — should not throw or leak threads
        svc.start("alice", "sess-2", "m1");
        try {
            SessionHeartbeat hb = MAPPER.readValue(
                    Files.readAllBytes(svc.heartbeatPath("alice")), SessionHeartbeat.class);
            assertEquals("sess-2", hb.getSessionId(), "Restart should overwrite with new session");
        } finally {
            svc.stop();
        }
    }

    @Test
    void registryRevocationWritesExpectedFile(@TempDir Path tmp) throws Exception {
        // We can't deterministically trigger the 30s tick in a unit test, so we
        // verify the contract: registry.revoke() writes to the exact path the
        // heartbeat service polls. Integration of poll→callback is exercised
        // at runtime; SessionRegistryTest covers the revoke logic in isolation.
        SessionHeartbeatService svc = new SessionHeartbeatService(tmp, () -> {});
        svc.start("alice", "sess-1", "m1");
        try {
            SessionRegistry reg = new SessionRegistry(tmp);
            reg.revoke("alice", null);
            Path revokePath = svc.revocationPath("alice");
            assertTrue(Files.exists(revokePath));
            String content = Files.readString(revokePath, StandardCharsets.UTF_8);
            assertTrue(content.contains("*"), "Revoke-all should write star marker");
        } finally {
            svc.stop();
        }
    }

    @Test
    void heartbeatPathSanitizesUsername(@TempDir Path tmp) {
        SessionHeartbeatService svc = new SessionHeartbeatService(tmp, () -> {});
        // Username with path traversal attempt
        Path p = svc.heartbeatPath("../evil");
        assertFalse(p.toString().contains(".."), "Path traversal must be sanitized");
    }

    @Test
    void multipleStopsAreIdempotent(@TempDir Path tmp) throws Exception {
        SessionHeartbeatService svc = new SessionHeartbeatService(tmp, () -> {});
        svc.start("alice", "s1", "m1");
        svc.stop();
        svc.stop(); // should not throw
        svc.stop();
        // No assertion — the contract is "does not throw"
    }
}
