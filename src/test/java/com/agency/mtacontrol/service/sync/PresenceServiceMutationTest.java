package com.agency.mtacontrol.service.sync;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for {@link PresenceService}'s mutation surface
 * ({@code setCurrentView} / {@code setActiveOperation}). These are the
 * hooks that feature code calls to update "what am I doing right now"
 * — they're supposed to be null-safe and thread-safe.
 */
class PresenceServiceMutationTest {

    private String readField(PresenceService svc, String name) throws Exception {
        Field f = PresenceService.class.getDeclaredField(name);
        f.setAccessible(true);
        return (String) f.get(svc);
    }

    @Test
    void setCurrentView_storesValue() throws Exception {
        PresenceService svc = PresenceService.get();
        svc.setCurrentView("IP Renewal Wizard");

        assertEquals("IP Renewal Wizard", readField(svc, "currentView"));
    }

    @Test
    void setCurrentView_nullConvertsToEmpty() throws Exception {
        PresenceService svc = PresenceService.get();
        svc.setCurrentView("something");
        svc.setCurrentView(null);

        assertEquals("", readField(svc, "currentView"),
                "null currentView must normalize to empty string so heartbeat JSON "
                + "stays consistent and listOnline() UI code can call .isEmpty()");
    }

    @Test
    void setActiveOperation_storesValue() throws Exception {
        PresenceService svc = PresenceService.get();
        svc.setActiveOperation("IP_RENEWAL");

        assertEquals("IP_RENEWAL", readField(svc, "activeOperation"));
    }

    @Test
    void setActiveOperation_nullConvertsToEmpty() throws Exception {
        PresenceService svc = PresenceService.get();
        svc.setActiveOperation("OP_IN_PROGRESS");
        svc.setActiveOperation(null);

        assertEquals("", readField(svc, "activeOperation"),
                "Setting activeOperation=null from OperationManager's completion "
                + "path must clear the field cleanly, not leave a null in heartbeat JSON");
    }

    @Test
    void singleton_returnsSameInstance() {
        assertSame(PresenceService.get(), PresenceService.get(),
                "PresenceService is a singleton — MtaControlApp lifecycle depends on this");
    }

    @Test
    void setters_canBeCalledBeforeStart() {
        // Instrumentation fires setActiveOperation as soon as an operation
        // starts — which can happen BEFORE the presence heartbeat has been
        // started (e.g., on STABLE channel, or during login race). Must
        // not throw.
        assertDoesNotThrow(() -> PresenceService.get().setCurrentView("pre-start"));
        assertDoesNotThrow(() -> PresenceService.get().setActiveOperation("pre-start-op"));
    }
}
