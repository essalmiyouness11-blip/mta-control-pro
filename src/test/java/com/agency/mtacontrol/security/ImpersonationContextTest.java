package com.agency.mtacontrol.security;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ImpersonationContextTest {

    @AfterEach
    void cleanup() {
        // Each test leaves the singleton in a clean state for the next one
        if (ImpersonationContext.get().isActive()) {
            ImpersonationContext.get().end();
        }
    }

    @Test
    void startSetsImpersonatedUsernameAndActor() {
        ImpersonationContext ctx = ImpersonationContext.get();
        boolean ok = ctx.start("admin-alice", "user-bob", "Bug repro for #1234");

        assertTrue(ok);
        assertTrue(ctx.isActive());
        assertEquals("user-bob", ctx.getImpersonatedUsername());
        assertEquals("admin-alice", ctx.getActor());
        assertEquals("Bug repro for #1234", ctx.getReason());
        assertNotNull(ctx.getStartedAt());
    }

    @Test
    void endClearsAllFields() {
        ImpersonationContext ctx = ImpersonationContext.get();
        ctx.start("admin-alice", "user-bob", "reason");
        ctx.end();

        assertFalse(ctx.isActive());
        assertNull(ctx.getImpersonatedUsername());
        assertNull(ctx.getActor());
        assertNull(ctx.getStartedAt());
    }

    @Test
    void cannotImpersonateSelf() {
        ImpersonationContext ctx = ImpersonationContext.get();
        boolean ok = ctx.start("alice", "alice", "reason");

        assertFalse(ok);
        assertFalse(ctx.isActive());
    }

    @Test
    void cannotStartWhenAlreadyActive() {
        ImpersonationContext ctx = ImpersonationContext.get();
        assertTrue(ctx.start("admin", "user-1", "r1"));
        boolean secondStart = ctx.start("admin", "user-2", "r2");

        assertFalse(secondStart, "Must end current impersonation before starting another");
        assertEquals("user-1", ctx.getImpersonatedUsername(),
                "Original impersonation should be untouched");
    }

    @Test
    void rejectsNullOrBlankUsernames() {
        ImpersonationContext ctx = ImpersonationContext.get();
        assertFalse(ctx.start(null, "bob", "r"));
        assertFalse(ctx.start("admin", null, "r"));
        assertFalse(ctx.start("", "bob", "r"));
        assertFalse(ctx.start("admin", "   ", "r"));
        assertFalse(ctx.isActive());
    }

    @Test
    void endWhenInactiveIsNoOp() {
        ImpersonationContext ctx = ImpersonationContext.get();
        assertFalse(ctx.isActive());
        ctx.end(); // should not throw
        assertFalse(ctx.isActive());
    }

    @Test
    void effectiveUsernameReflectsImpersonation() {
        ImpersonationContext ctx = ImpersonationContext.get();
        // When not active, effectiveUsername uses the real session (or null in tests)
        assertTrue(ctx.start("admin", "bob", "r"));
        assertEquals("bob", ImpersonationContext.effectiveUsername());

        ctx.end();
        // After ending, effective drops back to the session username (null in tests)
        // Can't assert exact value here without a full UserSession setup,
        // but we can assert the ctx-active path works
    }

    @Test
    void propertyFiresOnChange() {
        ImpersonationContext ctx = ImpersonationContext.get();
        var property = ctx.impersonatedUsernameProperty();
        final String[] observed = { null };
        property.addListener((obs, o, n) -> observed[0] = n);

        ctx.start("admin", "carol", "r");
        assertEquals("carol", observed[0], "Observable property must fire on start");

        ctx.end();
        assertNull(observed[0], "Observable property must fire on end");
    }
}
