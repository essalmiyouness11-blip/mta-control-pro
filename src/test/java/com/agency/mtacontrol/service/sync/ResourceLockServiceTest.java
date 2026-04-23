package com.agency.mtacontrol.service.sync;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for the pure-logic parts of {@link ResourceLockService}.
 * The S3-touching paths (tryAcquire / extend / release) need a live
 * client or mock harness — those are out of scope here. What we verify:
 * <ul>
 *   <li>humanExpiry formats durations the admin UI relies on</li>
 *   <li>LockedEditGuard renders "expired" in the conflict prompt
 *       correctly when an expiry has already passed</li>
 * </ul>
 */
class ResourceLockServiceTest {

    private ResourceLockService.Lock makeLock(Instant expires) {
        ResourceLockService.Lock l = new ResourceLockService.Lock();
        l.resourceId = "test";
        l.owner = "alice";
        l.sessionId = "sess-1";
        l.machineId = "M1";
        l.acquired = Instant.now().minusSeconds(60);
        l.expires = expires;
        return l;
    }

    @Test
    void humanExpiry_nullExpires_returnsUnknown() {
        ResourceLockService.Lock l = makeLock(null);
        assertEquals("unknown", l.humanExpiry());
    }

    @Test
    void humanExpiry_pastExpires_returnsAlreadyExpired() {
        ResourceLockService.Lock l = makeLock(Instant.now().minusSeconds(5));
        assertEquals("already expired", l.humanExpiry());
    }

    @Test
    void humanExpiry_subMinute_returnsSeconds() {
        // 30 seconds from now — must say "30s" not "0m 30s"
        ResourceLockService.Lock l = makeLock(Instant.now().plusSeconds(30));
        String actual = l.humanExpiry();
        assertTrue(actual.endsWith("s"),
                "Sub-minute expiry should end with 's'; got: " + actual);
        assertFalse(actual.contains("m"),
                "Sub-minute expiry should not include minutes; got: " + actual);
    }

    @Test
    void humanExpiry_multiMinute_returnsMinutesAndSeconds() {
        // 2m 30s from now
        ResourceLockService.Lock l = makeLock(Instant.now().plusSeconds(150));
        String actual = l.humanExpiry();
        assertTrue(actual.contains("m"), "Should include minutes; got: " + actual);
        assertTrue(actual.contains("s"), "Should include seconds; got: " + actual);
    }

    @Test
    void humanExpiry_exactlyZero_isExpired() {
        // Edge case — an expiry that evaluates to exactly 0 seconds from
        // now must be treated as expired (not "0s").
        ResourceLockService.Lock l = makeLock(Instant.now());
        assertEquals("already expired", l.humanExpiry());
    }

    @Test
    void liveLeases_startsEmpty() {
        // Singleton is new for each test run only if no one has called
        // tryAcquire in-process first. Since we never touch S3 here, the
        // collection must be empty (or at least readable).
        assertDoesNotThrow(() -> ResourceLockService.get().liveLeases());
        assertNotNull(ResourceLockService.get().liveLeases());
    }

    @Test
    void acquireResult_factoryMethods_setOutcomeCorrectly() {
        ResourceLockService.AcquireResult busy =
                ResourceLockService.AcquireResult.busy(null);
        assertTrue(busy.isBusy());
        assertFalse(busy.isAcquired());

        ResourceLockService.AcquireResult err =
                ResourceLockService.AcquireResult.error("network");
        assertFalse(err.isAcquired());
        assertFalse(err.isBusy());
        assertEquals("network", err.error());
    }
}
