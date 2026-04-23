package com.agency.mtacontrol.service.sync;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Parse tests for {@link PresenceService.PresenceEntry}. Mirrors the
 * shape of {@link ActivityStreamReaderEventTest} — the parsing code is
 * similar, but the schema is different enough that each deserves its
 * own forward-compat assertions.
 */
class PresenceServiceEntryTest {

    private PresenceService.PresenceEntry parse(Map<String, Object> json) throws Exception {
        Method m = PresenceService.PresenceEntry.class
                .getDeclaredMethod("from", Map.class);
        m.setAccessible(true);
        return (PresenceService.PresenceEntry) m.invoke(null, json);
    }

    private Map<String, Object> baseEntry() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("schemaVersion", 1);
        m.put("sessionId", "sess-1");
        m.put("user", "alice");
        m.put("machineId", "M-ABC");
        m.put("lastSeen", "2026-04-22T14:05:32.000Z");
        return m;
    }

    @Test
    void parsesFullyPopulatedEntry() throws Exception {
        Map<String, Object> json = baseEntry();
        json.put("currentView", "IP Renewal");
        json.put("activeOperation", "IP_RENEWAL");

        PresenceService.PresenceEntry e = parse(json);

        assertEquals("alice", e.user());
        assertEquals("sess-1", e.sessionId());
        assertEquals("M-ABC", e.machineId());
        assertEquals(Instant.parse("2026-04-22T14:05:32.000Z"), e.lastSeen());
        assertEquals("IP Renewal", e.currentView());
        assertEquals("IP_RENEWAL", e.activeOperation());
    }

    @Test
    void optionalFields_defaultToEmptyString() throws Exception {
        // Heartbeat writer omits currentView/activeOperation for idle
        // sessions. Reader must present them as empty strings so UI code
        // can safely .isEmpty() without a null-guard.
        Map<String, Object> json = baseEntry();

        PresenceService.PresenceEntry e = parse(json);

        assertEquals("", e.currentView());
        assertEquals("", e.activeOperation());
    }

    @Test
    void malformedLastSeen_resultsInNullInstant() throws Exception {
        Map<String, Object> json = baseEntry();
        json.put("lastSeen", "not-a-timestamp");

        PresenceService.PresenceEntry e = parse(json);
        assertNull(e.lastSeen());
        assertEquals("alice", e.user());
    }

    @Test
    void missingLastSeen_resultsInNullInstant() throws Exception {
        Map<String, Object> json = baseEntry();
        json.remove("lastSeen");

        PresenceService.PresenceEntry e = parse(json);
        assertNull(e.lastSeen(),
                "Missing lastSeen must not throw; it just looks stale to listOnline()");
    }

    @Test
    void allFieldsNull_doesNotThrow() throws Exception {
        // Forward-compat: if a future writer drops fields we currently
        // treat as required, we should still return an entry with safe
        // defaults rather than crashing the whole list.
        Map<String, Object> json = new LinkedHashMap<>();
        json.put("user", null);
        json.put("sessionId", null);
        json.put("machineId", null);
        json.put("lastSeen", null);
        json.put("currentView", null);
        json.put("activeOperation", null);

        PresenceService.PresenceEntry e = parse(json);
        assertEquals("", e.user());
        assertEquals("", e.sessionId());
        assertEquals("", e.machineId());
        assertNull(e.lastSeen());
        assertEquals("", e.currentView());
        assertEquals("", e.activeOperation());
    }

    @Test
    void unknownFields_areIgnored() throws Exception {
        Map<String, Object> json = baseEntry();
        json.put("futureField", "ignored");

        assertDoesNotThrow(() -> parse(json));
    }
}
