package com.agency.mtacontrol.service.operation;

import javafx.application.Platform;
import javafx.beans.property.DoubleProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableMap;

/**
 * One item being acted on by an operation — an IP, a server, a domain, etc.
 * The operation declares a list of targets via {@code getTargets()}, and the
 * UI's {@code LiveTargetTable} renders each one with live status.
 *
 * <p>Targets are observable so widgets auto-update as the work function
 * transitions them through {@code QUEUED → RUNNING → SUCCESS | FAILED | SKIPPED}.
 *
 * <p>The {@code payload} is an opaque reference to the domain object — a
 * {@code String allocationId}, an {@code IpAllocation}, a {@code Server},
 * whatever the operation cares about. The UI only uses the label and state.
 */
public class Target {

    public enum State { QUEUED, RUNNING, SUCCESS, FAILED, SKIPPED, RETRYING }

    private final String id;
    private final String label;
    private final String subtitle;
    private final Object payload;

    private final ObjectProperty<State> state = new SimpleObjectProperty<>(State.QUEUED);
    private final DoubleProperty progress = new SimpleDoubleProperty(-1);
    private final StringProperty message = new SimpleStringProperty("");
    private final ObjectProperty<Throwable> error = new SimpleObjectProperty<>(null);

    /**
     * Free-form observable attributes. Used by custom target tables built via
     * {@link Operation#buildTargetTable(ExecutionState)} to render domain-specific
     * columns (e.g. {@code "oldIp"}, {@code "newIp"} for IP renewal).
     *
     * <p>Writes hop to the FX thread so a worker can safely call
     * {@link #putAttribute(String, String)} from any background task.
     */
    private final ObservableMap<String, String> attributes = FXCollections.observableHashMap();

    private Target(String id, String label, String subtitle, Object payload) {
        this.id = id;
        this.label = label;
        this.subtitle = subtitle;
        this.payload = payload;
    }

    // ==================== Factories ====================

    public static Target of(String id, String label) {
        return new Target(id, label, null, null);
    }

    public static Target of(String id, String label, String subtitle) {
        return new Target(id, label, subtitle, null);
    }

    public static Target of(String id, String label, Object payload) {
        return new Target(id, label, null, payload);
    }

    public static Target of(String id, String label, String subtitle, Object payload) {
        return new Target(id, label, subtitle, payload);
    }

    // ==================== Accessors ====================

    public String getId() { return id; }
    public String getLabel() { return label; }
    public String getSubtitle() { return subtitle; }
    public Object getPayload() { return payload; }

    @SuppressWarnings("unchecked")
    public <T> T getPayload(Class<T> type) {
        return payload != null && type.isInstance(payload) ? (T) payload : null;
    }

    public State getState() { return state.get(); }
    public ObjectProperty<State> stateProperty() { return state; }

    public double getProgress() { return progress.get(); }
    public DoubleProperty progressProperty() { return progress; }

    public String getMessage() { return message.get(); }
    public StringProperty messageProperty() { return message; }

    public Throwable getError() { return error.get(); }
    public ObjectProperty<Throwable> errorProperty() { return error; }

    // ==================== Attributes (custom target-table columns) ====================

    /** Read-only view of the observable attribute map (safe to bind from FX thread). */
    public ObservableMap<String, String> getAttributes() { return attributes; }

    public String getAttribute(String key) { return attributes.get(key); }

    /**
     * Set or update a free-form attribute. Safe to call from any thread —
     * the update hops to the FX thread so bound views receive a
     * {@link javafx.collections.MapChangeListener} notification.
     */
    public void putAttribute(String key, String value) {
        if (key == null) return;
        if (Platform.isFxApplicationThread()) {
            attributes.put(key, value);
        } else {
            Platform.runLater(() -> attributes.put(key, value));
        }
    }

    // ==================== State Machine ====================

    /**
     * Valid transitions. Any transition not in this set is logged as a
     * warning but still allowed (soft enforcement) so existing operations
     * don't break. The guard catches bugs during development; production
     * execution is never blocked by it.
     */
    private static final java.util.Set<String> VALID_TRANSITIONS = java.util.Set.of(
            // Normal forward flow
            "QUEUED->RUNNING", "QUEUED->SKIPPED",
            "RUNNING->SUCCESS", "RUNNING->FAILED", "RUNNING->SKIPPED", "RUNNING->RETRYING",
            "RETRYING->RUNNING", "RETRYING->FAILED",
            // Recovery paths
            "FAILED->RETRYING", "FAILED->RUNNING",
            "SKIPPED->RUNNING",
            // Direct terminal (some operations mark QUEUED->SUCCESS or QUEUED->FAILED when
            // the workflow callback doesn't emit per-target RUNNING messages)
            "QUEUED->SUCCESS", "QUEUED->FAILED"
    );

    /** Event listener — set by ExecutionState to collect OperationEvent records. */
    private java.util.function.Consumer<OperationEvent> eventSink;

    /** Wire an event sink so transitions produce OperationEvent records. */
    public void setEventSink(java.util.function.Consumer<OperationEvent> sink) {
        this.eventSink = sink;
    }

    /**
     * Central transition method. All {@code markX()} methods delegate here.
     * Validates the transition, emits an {@link OperationEvent}, and sets
     * the new state.
     */
    private void transition(State newState, String msg) {
        State oldState = state.get();
        if (oldState == newState) return; // No-op same-state transitions

        // Soft validation — warn but don't block
        String key = oldState + "->" + newState;
        if (!VALID_TRANSITIONS.contains(key)) {
            // Log at debug level — common in bulk operations where callbacks skip RUNNING
            org.slf4j.LoggerFactory.getLogger(Target.class)
                    .debug("Unusual target transition: {} for target {}", key, id);
        }

        // Emit event before state change so listeners see the old state
        if (eventSink != null) {
            eventSink.accept(OperationEvent.of(id, oldState, newState, msg));
        }

        // Property writes fire listeners synchronously — if callers are on a
        // background thread, those listeners can touch the scene graph and
        // throw "Not on FX application thread". Hop to FX when needed.
        if (Platform.isFxApplicationThread()) {
            if (msg != null) message.set(msg);
            state.set(newState);
        } else {
            Platform.runLater(() -> {
                if (msg != null) message.set(msg);
                state.set(newState);
            });
        }
    }

    // ==================== Transitions (public API, unchanged signatures) ====================

    public void markRunning() {
        transition(State.RUNNING, null);
    }

    public void markRunning(String msg) {
        transition(State.RUNNING, msg);
    }

    public void markSuccess() {
        setProgress(1.0);
        transition(State.SUCCESS, null);
    }

    public void markSuccess(String msg) {
        setProgress(1.0);
        transition(State.SUCCESS, msg);
    }

    public void markFailed(String msg) {
        transition(State.FAILED, msg);
    }

    public void markFailed(Throwable t) {
        setError(t);
        String msg = t != null ? t.getClass().getSimpleName() + ": " + t.getMessage() : "failed";
        transition(State.FAILED, msg);
    }

    public void markSkipped(String reason) {
        transition(State.SKIPPED, reason);
    }

    public void markRetrying() {
        transition(State.RETRYING, null);
    }

    /** Reset a target back to the QUEUED state — used when the user re-queues
     *  a failed row from the row context menu so the next Retry Failed picks it up. */
    public void markQueued() {
        setProgress(0);
        transition(State.QUEUED, "Re-queued");
    }

    public void setProgress(double p) {
        if (Platform.isFxApplicationThread()) progress.set(p);
        else Platform.runLater(() -> progress.set(p));
    }

    private void setError(Throwable t) {
        if (Platform.isFxApplicationThread()) error.set(t);
        else Platform.runLater(() -> error.set(t));
    }

    public boolean isTerminal() {
        State s = state.get();
        return s == State.SUCCESS || s == State.FAILED || s == State.SKIPPED;
    }
}
