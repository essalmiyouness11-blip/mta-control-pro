package com.agency.mtacontrol.service.operation;

import javafx.beans.property.LongProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleLongProperty;
import javafx.beans.property.SimpleObjectProperty;
import org.kordamp.ikonli.Ikon;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;

/**
 * One step in a multi-step operation. Phases are observable so UI widgets
 * like {@code PhaseProgressBar} can bind to the current state and re-render
 * automatically without imperative method calls.
 *
 * <p>A typical workflow defines its phases upfront:
 * <pre>
 * List&lt;Phase&gt; phases = List.of(
 *     Phase.of("Release"),
 *     Phase.of("Allocate"),
 *     Phase.of("Associate"),
 *     Phase.of("Verify"));
 * </pre>
 *
 * <p>The work function then advances the current phase via
 * {@link ExecutionState#setCurrentPhase(int)}, and each phase's state
 * transitions from PENDING → RUNNING → (COMPLETED | FAILED | SKIPPED).
 */
public class Phase {

    public enum State { PENDING, RUNNING, COMPLETED, FAILED, SKIPPED }

    private final String name;
    private final String description;
    private final Ikon icon;
    private final ObjectProperty<State> state = new SimpleObjectProperty<>(State.PENDING);
    private final LongProperty startedAt = new SimpleLongProperty(0);
    private final LongProperty endedAt = new SimpleLongProperty(0);

    private Phase(String name, String description, Ikon icon) {
        this.name = name;
        this.description = description;
        this.icon = icon != null ? icon : FontAwesomeSolid.CIRCLE;
    }

    // ==================== Factories ====================

    /** Create a phase with just a name. */
    public static Phase of(String name) {
        return new Phase(name, null, null);
    }

    /** Create a phase with a name and explicit icon. */
    public static Phase of(String name, Ikon icon) {
        return new Phase(name, null, icon);
    }

    /** Create a phase with name + description + icon (most descriptive). */
    public static Phase of(String name, String description, Ikon icon) {
        return new Phase(name, description, icon);
    }

    /**
     * Sentinel for single-phase operations (ops that don't use a stepper).
     * The runner view suppresses the phase bar entirely when it sees only
     * this single phase.
     */
    public static Phase single() {
        return new Phase("Run", null, FontAwesomeSolid.PLAY);
    }

    // ==================== Accessors ====================

    public String getName() { return name; }
    public String getDescription() { return description; }
    public Ikon getIcon() { return icon; }

    public State getState() { return state.get(); }
    public ObjectProperty<State> stateProperty() { return state; }

    public long getStartedAt() { return startedAt.get(); }
    public long getEndedAt() { return endedAt.get(); }
    public LongProperty startedAtProperty() { return startedAt; }
    public LongProperty endedAtProperty() { return endedAt; }

    /** Elapsed milliseconds if running/completed, or 0 if not started. */
    public long getElapsedMs() {
        long s = startedAt.get();
        if (s == 0) return 0;
        long e = endedAt.get();
        return (e == 0 ? System.currentTimeMillis() : e) - s;
    }

    // ==================== Transitions (called by ExecutionState/work) ====================

    void markRunning() {
        state.set(State.RUNNING);
        startedAt.set(System.currentTimeMillis());
    }

    void markCompleted() {
        state.set(State.COMPLETED);
        endedAt.set(System.currentTimeMillis());
    }

    void markFailed() {
        state.set(State.FAILED);
        endedAt.set(System.currentTimeMillis());
    }

    void markSkipped() {
        state.set(State.SKIPPED);
        endedAt.set(System.currentTimeMillis());
    }
}
