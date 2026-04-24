package com.agency.mtacontrol.service;

import javafx.stage.Stage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * App-wide idle-mode signal. Schedulers that don't have a real reason to
 * keep ticking when the user is away from the keyboard can query this
 * service and skip or stretch their work.
 *
 * <p>Three levels of activity:
 * <ul>
 *   <li><b>ACTIVE</b> — window focused, normal operation</li>
 *   <li><b>BACKGROUND</b> — window visible but unfocused (user is using
 *       another app)</li>
 *   <li><b>HIDDEN</b> — window minimised / iconified</li>
 * </ul>
 *
 * <p>Wired to the primary stage's {@code focusedProperty} and
 * {@code iconifiedProperty} once at app startup. Safe to query from any
 * thread; state reads are cheap volatile reads.
 *
 * <p>This is a hint, not a hard gate. Schedulers that MUST run even when
 * the user is away (audit sync, session heartbeat, network health) should
 * ignore this. Diagnostics and UI-polling tasks can respect it.
 */
public final class IdleModeService {

    private static final Logger log = LoggerFactory.getLogger(IdleModeService.class);

    public enum Activity {
        ACTIVE,      // Window focused + visible
        BACKGROUND,  // Window visible but unfocused
        HIDDEN       // Window minimised / iconified
    }

    private static final IdleModeService INSTANCE = new IdleModeService();
    public static IdleModeService get() { return INSTANCE; }

    private volatile Activity activity = Activity.ACTIVE;

    private IdleModeService() {}

    /**
     * Wire to the primary stage's focus + iconify properties. Call once
     * from the app's startup path after the stage is shown. Safe to call
     * with null stage (no-op).
     */
    public void attach(Stage stage) {
        if (stage == null) return;
        stage.focusedProperty().addListener((o, a, b) -> recompute(stage));
        stage.iconifiedProperty().addListener((o, a, b) -> recompute(stage));
        stage.showingProperty().addListener((o, a, b) -> recompute(stage));
        recompute(stage);
        log.info("IdleModeService attached to primary stage");
    }

    private void recompute(Stage stage) {
        if (stage.isIconified() || !stage.isShowing()) {
            activity = Activity.HIDDEN;
        } else if (stage.isFocused()) {
            activity = Activity.ACTIVE;
        } else {
            activity = Activity.BACKGROUND;
        }
    }

    public Activity activity() { return activity; }
    public boolean isActive()     { return activity == Activity.ACTIVE; }
    public boolean isBackground() { return activity == Activity.BACKGROUND; }
    public boolean isHidden()     { return activity == Activity.HIDDEN; }

    /**
     * Multiplier that schedulers can use to stretch intervals. Returns
     * 1.0 when active, 2.0 when backgrounded, 5.0 when hidden. So a
     * 15-second heartbeat becomes 30 seconds in the background or 75
     * seconds when the window is minimised.
     *
     * <p>Schedulers that respect this are responsible for reading it
     * each tick and re-scheduling themselves if the multiplier changed.
     */
    public double intervalMultiplier() {
        return switch (activity) {
            case ACTIVE -> 1.0;
            case BACKGROUND -> 2.0;
            case HIDDEN -> 5.0;
        };
    }
}
