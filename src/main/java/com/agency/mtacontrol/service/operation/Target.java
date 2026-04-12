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

    // ==================== Transitions ====================

    public void markRunning() {
        state.set(State.RUNNING);
    }

    public void markRunning(String msg) {
        message.set(msg != null ? msg : "");
        state.set(State.RUNNING);
    }

    public void markSuccess() {
        progress.set(1.0);
        state.set(State.SUCCESS);
    }

    public void markSuccess(String msg) {
        message.set(msg != null ? msg : "");
        progress.set(1.0);
        state.set(State.SUCCESS);
    }

    public void markFailed(String msg) {
        message.set(msg != null ? msg : "");
        state.set(State.FAILED);
    }

    public void markFailed(Throwable t) {
        error.set(t);
        message.set(t != null ? t.getClass().getSimpleName() + ": " + t.getMessage() : "failed");
        state.set(State.FAILED);
    }

    public void markSkipped(String reason) {
        message.set(reason != null ? reason : "");
        state.set(State.SKIPPED);
    }

    public void markRetrying() {
        state.set(State.RETRYING);
    }

    public void setProgress(double p) {
        progress.set(p);
    }

    public boolean isTerminal() {
        State s = state.get();
        return s == State.SUCCESS || s == State.FAILED || s == State.SKIPPED;
    }
}
