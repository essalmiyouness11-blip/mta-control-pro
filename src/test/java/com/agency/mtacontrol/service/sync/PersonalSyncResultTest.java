package com.agency.mtacontrol.service.sync;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Characterization tests for {@link S3SyncService.PersonalSyncResult} —
 * the result type returned by every per-user S3 push/pull. It's the
 * contract surface between the sync layer and every UI caller that
 * branches on {@code isSuccess()} / {@code isConflict()} / etc.
 *
 * <p>These tests pin the factory semantics so a refactor that moves
 * the outcome logic around can't silently change what callers see.
 */
class PersonalSyncResultTest {

    @Test
    void success_carriesETagAndIsSuccess() {
        S3SyncService.PersonalSyncResult r = S3SyncService.PersonalSyncResult.success("\"et-1\"");
        assertTrue(r.isSuccess());
        assertFalse(r.isConflict());
        assertFalse(r.isNotFound());
        assertEquals(S3SyncService.PersonalSyncResult.Outcome.SUCCESS, r.outcome());
        assertEquals("\"et-1\"", r.eTag());
        assertNull(r.bytes(), "success() factory doesn't carry bytes — use pulled() for that");
    }

    @Test
    void pulled_carriesBytesAndETagAndIsSuccess() {
        byte[] body = new byte[]{1, 2, 3};
        S3SyncService.PersonalSyncResult r = S3SyncService.PersonalSyncResult.pulled(body, "\"et-2\"");
        assertTrue(r.isSuccess());
        assertEquals("\"et-2\"", r.eTag());
        assertArrayEquals(body, r.bytes());
    }

    @Test
    void notFound_doesNotCarryETagOrBytes() {
        S3SyncService.PersonalSyncResult r = S3SyncService.PersonalSyncResult.notFound();
        assertFalse(r.isSuccess());
        assertFalse(r.isConflict());
        assertTrue(r.isNotFound());
        assertEquals(S3SyncService.PersonalSyncResult.Outcome.NOT_FOUND, r.outcome());
        assertNull(r.eTag());
        assertNull(r.bytes());
    }

    @Test
    void conflict_carriesMessageAndIsConflict() {
        S3SyncService.PersonalSyncResult r = S3SyncService.PersonalSyncResult
                .conflict("Remote changed under us");
        assertFalse(r.isSuccess());
        assertTrue(r.isConflict());
        assertFalse(r.isNotFound());
        assertEquals("Remote changed under us", r.message());
        // Conflict doesn't carry an ETag — client must re-pull to get the new one
        assertNull(r.eTag());
    }

    @Test
    void error_carriesMessageAndIsNotSuccess() {
        S3SyncService.PersonalSyncResult r = S3SyncService.PersonalSyncResult.error("AccessDenied");
        assertFalse(r.isSuccess());
        assertFalse(r.isConflict());
        assertFalse(r.isNotFound());
        assertEquals(S3SyncService.PersonalSyncResult.Outcome.ERROR, r.outcome());
        assertEquals("AccessDenied", r.message());
    }

    @Test
    void outcomes_areDistinct() {
        // Regression guard: ensure the four primary factory methods each
        // produce a different outcome (no copy-paste sharing by accident).
        var outcomes = new java.util.HashSet<S3SyncService.PersonalSyncResult.Outcome>();
        outcomes.add(S3SyncService.PersonalSyncResult.success("").outcome());
        outcomes.add(S3SyncService.PersonalSyncResult.notFound().outcome());
        outcomes.add(S3SyncService.PersonalSyncResult.conflict("").outcome());
        outcomes.add(S3SyncService.PersonalSyncResult.error("").outcome());
        assertEquals(4, outcomes.size(),
                "success / notFound / conflict / error must all map to different outcomes");
        assertTrue(outcomes.contains(S3SyncService.PersonalSyncResult.Outcome.SUCCESS));
        assertTrue(outcomes.contains(S3SyncService.PersonalSyncResult.Outcome.NOT_FOUND));
        assertTrue(outcomes.contains(S3SyncService.PersonalSyncResult.Outcome.CONFLICT));
        assertTrue(outcomes.contains(S3SyncService.PersonalSyncResult.Outcome.ERROR));
    }

    @Test
    void pulledAndSuccess_mapToSameOutcome() {
        // Documenting the deliberate aliasing: pulled() and success() both
        // return SUCCESS because callers branch on success/failure, not
        // on "was this a push or a pull".
        var push = S3SyncService.PersonalSyncResult.success("\"e\"");
        var pull = S3SyncService.PersonalSyncResult.pulled(new byte[]{1}, "\"e\"");
        assertEquals(push.outcome(), pull.outcome());
        assertTrue(push.isSuccess() && pull.isSuccess());
    }
}
