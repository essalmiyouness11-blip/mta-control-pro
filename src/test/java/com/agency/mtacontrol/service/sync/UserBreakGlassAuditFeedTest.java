package com.agency.mtacontrol.service.sync;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Characterization tests for {@link UserBreakGlassAuditFeed.BreakGlassEntry#from}
 * — the parser that turns an activity-stream event into the user-facing
 * "admins who accessed me" record. This is the last untested parse path
 * in the v2 sync layer.
 */
class UserBreakGlassAuditFeedTest {

    /** Invoke package-private BreakGlassEntry.from via reflection. */
    private UserBreakGlassAuditFeed.BreakGlassEntry parse(ActivityStreamReader.Event e) throws Exception {
        Method m = UserBreakGlassAuditFeed.BreakGlassEntry.class
                .getDeclaredMethod("from", ActivityStreamReader.Event.class);
        m.setAccessible(true);
        return (UserBreakGlassAuditFeed.BreakGlassEntry) m.invoke(null, e);
    }

    /** Build a realistic break-glass activity event. */
    private ActivityStreamReader.Event event(Map<String, Object> metadata) {
        return new ActivityStreamReader.Event(
                "evt-42",
                Instant.parse("2026-04-22T14:05:32.000Z"),
                "admin-alice",     // actor
                "sess-admin-1",
                "M-ADMIN",
                "audit.admin.breakglass.access",
                "bob",             // target
                metadata,
                "activity/2026/04/22/14/ts-sess.json.enc");
    }

    @Test
    void from_extractsActorAsAdminAndTargetAsTargetUser() throws Exception {
        UserBreakGlassAuditFeed.BreakGlassEntry e = parse(event(
                Map.of("reason", "compliance review 2026-Q2")));

        assertEquals("admin-alice", e.admin,
                "BreakGlassEntry.admin is the event actor — the admin who did the access");
        assertEquals("bob", e.targetUser,
                "BreakGlassEntry.targetUser is the event target — the user whose data was read");
    }

    @Test
    void from_extractsTimestampAndMachineId() throws Exception {
        UserBreakGlassAuditFeed.BreakGlassEntry e = parse(event(
                Map.of("reason", "checking backups")));

        assertEquals(Instant.parse("2026-04-22T14:05:32.000Z"), e.timestamp);
        assertEquals("M-ADMIN", e.machineId);
        assertEquals("evt-42", e.eventId);
    }

    @Test
    void from_reasonExtracted_whenMetadataPresent() throws Exception {
        UserBreakGlassAuditFeed.BreakGlassEntry e = parse(event(
                Map.of("reason", "investigating missing account")));

        assertEquals("investigating missing account", e.reason);
    }

    @Test
    void from_reasonEmpty_whenMetadataIsNull() throws Exception {
        // Some events are emitted without any metadata block at all.
        // Reason must come back as "" not null so the UI can treat it
        // uniformly.
        UserBreakGlassAuditFeed.BreakGlassEntry e = parse(event(null));

        assertEquals("", e.reason);
    }

    @Test
    void from_reasonEmpty_whenMetadataLacksReasonKey() throws Exception {
        UserBreakGlassAuditFeed.BreakGlassEntry e = parse(event(
                Map.of("other", "value")));

        assertEquals("", e.reason);
    }

    @Test
    void from_reasonEmpty_whenReasonValueIsNull() throws Exception {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("reason", null);
        meta.put("other", "value");
        UserBreakGlassAuditFeed.BreakGlassEntry e = parse(event(meta));

        assertEquals("", e.reason);
    }

    @Test
    void from_reasonToString_worksForNonStringValues() throws Exception {
        // Forward-compat: if a future writer uses a richer value for
        // "reason" (a structured doc, for example), parsing must not
        // throw — we call toString() which always works.
        UserBreakGlassAuditFeed.BreakGlassEntry e = parse(event(
                Map.of("reason", 42)));

        assertEquals("42", e.reason);
    }
}
