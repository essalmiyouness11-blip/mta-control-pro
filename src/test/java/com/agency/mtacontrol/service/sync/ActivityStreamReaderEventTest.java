package com.agency.mtacontrol.service.sync;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests {@link ActivityStreamReader.Event#from(Map, String)} — the
 * pure-parsing shim from a decrypted JSON Map to the public Event
 * record. Reader tolerance matters: this path runs on admins scanning
 * history written by different versions of the writer over time.
 */
class ActivityStreamReaderEventTest {

    /**
     * Invoke the package-private Event.from via reflection so tests don't
     * have to sit in the same package AND don't require the method to
     * become public.
     */
    private ActivityStreamReader.Event parse(Map<String, Object> json) throws Exception {
        Method m = ActivityStreamReader.Event.class
                .getDeclaredMethod("from", Map.class, String.class);
        m.setAccessible(true);
        return (ActivityStreamReader.Event) m.invoke(null, json, "test/key");
    }

    private Map<String, Object> baseEvent() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("schemaVersion", 1);
        m.put("eventId", "evt-42");
        m.put("ts", "2026-04-22T14:05:32.000Z");
        m.put("actor", "alice");
        m.put("sessionId", "sess-1");
        m.put("machineId", "M-ABC");
        m.put("action", "session.login");
        return m;
    }

    @Test
    void parsesFullyPopulatedEvent() throws Exception {
        Map<String, Object> json = baseEvent();
        json.put("target", "alice");
        json.put("metadata", Map.of("role", "ADMIN"));

        ActivityStreamReader.Event e = parse(json);

        assertEquals("evt-42", e.eventId());
        assertEquals(Instant.parse("2026-04-22T14:05:32.000Z"), e.timestamp());
        assertEquals("alice", e.actor());
        assertEquals("sess-1", e.sessionId());
        assertEquals("M-ABC", e.machineId());
        assertEquals("session.login", e.action());
        assertEquals("alice", e.target());
        assertNotNull(e.metadata());
        assertEquals("ADMIN", e.metadata().get("role"));
        assertEquals("test/key", e.s3Key());
    }

    @Test
    void missingOptionalFields_becomeEmptyStringOrNull() throws Exception {
        // Writer may omit target/metadata when they don't apply.
        Map<String, Object> json = baseEvent();

        ActivityStreamReader.Event e = parse(json);

        assertEquals("", e.target(), "Missing target must read as empty string");
        assertNull(e.metadata(), "Missing metadata must read as null, not empty map");
    }

    @Test
    void nullFields_doNotThrow() throws Exception {
        // Forward-compat: a future writer might emit null for fields we
        // decide to drop. Must not blow up — log-and-continue.
        Map<String, Object> json = baseEvent();
        json.put("target", null);
        json.put("metadata", null);

        ActivityStreamReader.Event e = parse(json);
        assertEquals("", e.target());
        assertNull(e.metadata());
    }

    @Test
    void malformedTimestamp_resultsInNullInstant() throws Exception {
        // Poison-pill tolerance: a bad ts must not drop the whole event,
        // it just reads back with timestamp=null. Caller (the Live Stream
        // dialog) still shows the other fields.
        Map<String, Object> json = baseEvent();
        json.put("ts", "not-a-timestamp");

        ActivityStreamReader.Event e = parse(json);
        assertNull(e.timestamp());
        assertEquals("alice", e.actor());
    }

    @Test
    void unknownFields_areIgnoredSilently() throws Exception {
        // A future writer might add fields we don't know. The reader must
        // ignore them, not fail.
        Map<String, Object> json = baseEvent();
        json.put("futureField", "some value");
        json.put("nestedNew", Map.of("a", 1));

        assertDoesNotThrow(() -> parse(json));
        ActivityStreamReader.Event e = parse(json);
        assertEquals("alice", e.actor());
    }

    @Test
    void nonMapMetadata_becomesNull() throws Exception {
        // Writer shouldn't send a non-map metadata, but if it ever does,
        // we must not crash.
        Map<String, Object> json = baseEvent();
        json.put("metadata", "a string not a map");

        ActivityStreamReader.Event e = parse(json);
        assertNull(e.metadata());
    }
}
