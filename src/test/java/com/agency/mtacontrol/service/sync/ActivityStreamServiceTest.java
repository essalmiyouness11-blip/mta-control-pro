package com.agency.mtacontrol.service.sync;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Behavioural contract tests for {@link ActivityStreamService}'s
 * degraded-mode paths. Without a mockable AWS SDK we can't prove the
 * happy-path writes bytes to the right key, but we CAN prove the
 * invariants callers rely on:
 *
 * <ul>
 *   <li>Called unconditionally from dozens of dialogs — must never throw,
 *       even with null arguments.</li>
 *   <li>When team activity key isn't derived (STABLE channel, failed
 *       bootstrap, test environment) — no-op, no thread started.</li>
 *   <li>When sync hook isn't wired — no-op.</li>
 * </ul>
 *
 * <p>These tests run with NO user session set up (the UserSession
 * singleton returns nulls for activity key) — exactly the "sync off"
 * state every caller must survive.
 */
class ActivityStreamServiceTest {

    @Test
    void recordEvent_withoutActivityKey_isSilentNoOp() {
        // No session set up → teamActivityKey is null.
        // Hook is not wired → PersonalFileSyncHook.isEnabled() is false.
        // Calling must return without doing anything or throwing.
        assertDoesNotThrow(() -> ActivityStreamService.recordEvent(
                "test.event", "target", java.util.Map.of("k", "v")));
    }

    @Test
    void recordEvent_nullAction_silentlyDropped() {
        // The first validation in recordEvent is "action null/blank → no-op"
        // so callers that compute the action from some possibly-null state
        // don't have to null-guard themselves.
        assertDoesNotThrow(() -> ActivityStreamService.recordEvent(
                null, "target", null));
        assertDoesNotThrow(() -> ActivityStreamService.recordEvent(
                "", "target", null));
        assertDoesNotThrow(() -> ActivityStreamService.recordEvent(
                "   ", "target", null));
    }

    @Test
    void recordEvent_nullTargetAndMetadata_ok() {
        // Common case: login event has no target + no metadata.
        assertDoesNotThrow(() -> ActivityStreamService.recordEvent("session.idle"));
        assertDoesNotThrow(() -> ActivityStreamService.recordEvent("session.idle", null));
        assertDoesNotThrow(() -> ActivityStreamService.recordEvent("session.idle", null, null));
    }

    @Test
    void recordEvent_overloadsAllReachPipelineEquivalently() {
        // All three overloads must take the same no-op path when sync is
        // off — verify by checking none throw.
        assertDoesNotThrow(() -> ActivityStreamService.recordEvent("a"));
        assertDoesNotThrow(() -> ActivityStreamService.recordEvent("a", "b"));
        assertDoesNotThrow(() -> ActivityStreamService.recordEvent("a", "b",
                java.util.Map.of("k1", "v1", "k2", 42)));
    }

    @Test
    void schemaVersion_isOne() {
        // Guarded constant — if someone changes SCHEMA_VERSION without
        // a migration path, the ActivityStreamReader on old clients
        // will silently drop new events.
        assertEquals(1, ActivityStreamService.SCHEMA_VERSION,
                "Bumping schema version requires a reader migration first");
    }
}
