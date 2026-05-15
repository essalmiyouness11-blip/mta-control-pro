package com.agency.mtacontrol.service.operation;

import javafx.application.Platform;
import javafx.beans.property.DoubleProperty;
import javafx.beans.property.IntegerProperty;
import javafx.beans.property.LongProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.beans.property.SimpleLongProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.ObservableMap;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The observable ViewModel that carries everything the execution UI needs.
 * Owned by a {@link com.agency.mtacontrol.service.job.BackgroundJob}, updated
 * from the worker thread via helper methods, consumed by
 * {@code OperationRunnerView} (and any other surface that wants to render
 * the same live execution — Activity Center, detached window, history replay).
 *
 * <h2>Why this exists</h2>
 * The old {@code ExecutionPanel} was imperative-push: the dialog called
 * {@code panel.logInfo(...)} / {@code panel.startPhase(...)} directly. That
 * meant execution state lived <em>in the panel</em> — closing the dialog
 * destroyed it, and two UI surfaces couldn't show the same job. This class
 * moves the state into a standalone ViewModel that outlives any particular
 * view and can be bound by N consumers simultaneously.
 *
 * <h2>Thread safety</h2>
 * Worker threads call {@code pushLog / pushProgress / upsertTarget / ...}.
 * Those methods batch updates and hop to the FX thread before touching
 * any observable collections. Binders must attach listeners on the FX thread.
 *
 * <h2>Rate limiting</h2>
 * Log lines are flushed in batches every {@link #FLUSH_INTERVAL_MS} ms so a
 * tight loop producing 10k lines/sec doesn't flood the FX event queue.
 * Progress updates below {@link #PROGRESS_THROTTLE_MS} ms are dropped except
 * at 0%/100% boundaries.
 */
public class ExecutionState {

    /** High-level lifecycle state. Drives header chrome and enables/disables controls. */
    public enum Status { PENDING, PLANNING, RUNNING, PAUSED, COMPLETED, FAILED, CANCELLED }

    private static final int MAX_LOG_ENTRIES = 2000;
    private static final long FLUSH_INTERVAL_MS = 120;
    private static final long PROGRESS_THROTTLE_MS = 100;

    // ==================== Identity ====================
    private final StringProperty jobId = new SimpleStringProperty();
    private final StringProperty title = new SimpleStringProperty();
    private final StringProperty category = new SimpleStringProperty("general");
    private final StringProperty categoryColor = new SimpleStringProperty();

    // ==================== Lifecycle ====================
    private final ObjectProperty<Status> status = new SimpleObjectProperty<>(Status.PENDING);
    private final LongProperty startedAt = new SimpleLongProperty(0);
    private final LongProperty endedAt = new SimpleLongProperty(0);
    private final StringProperty statusMessage = new SimpleStringProperty("");

    // ==================== Phases ====================
    private final ObservableList<Phase> phases = FXCollections.observableArrayList();
    private final IntegerProperty currentPhaseIndex = new SimpleIntegerProperty(-1);

    // ==================== Overall progress ====================
    /** Overall progress in [0, 1]; -1 means indeterminate. */
    private final DoubleProperty overallProgress = new SimpleDoubleProperty(-1);
    private final LongProperty etaMs = new SimpleLongProperty(-1);

    // ==================== Stats (counters) ====================
    private final IntegerProperty totalItems = new SimpleIntegerProperty(0);
    private final IntegerProperty successItems = new SimpleIntegerProperty(0);
    private final IntegerProperty failedItems = new SimpleIntegerProperty(0);
    private final IntegerProperty skippedItems = new SimpleIntegerProperty(0);
    private final IntegerProperty runningItems = new SimpleIntegerProperty(0);

    // ==================== Live data streams ====================
    private final ObservableList<LogLine> log = FXCollections.observableArrayList();
    private final ObservableList<Target> targets = FXCollections.observableArrayList();
    private final ObservableList<ErrorEntry> errors = FXCollections.observableArrayList();

    /**
     * Typed event log — one {@link OperationEvent} per target state transition.
     * Populated automatically when targets transition via {@code markX()} methods.
     * Powers "retry failed" (filter by {@code newState == FAILED}), history replay,
     * and audit trail.
     */
    private final ObservableList<OperationEvent> events = FXCollections.observableArrayList();

    /**
     * Free-form artifacts published by an operation mid-execution. The
     * keystone of the runner-view slot mechanism: a specialized operation
     * (DKIM, SPF/DMARC, renewal…) computes domain-specific data during
     * {@code execute()} and publishes it here; its custom artifact pane,
     * bound to this map, reveals itself and renders the data. Keys are
     * operation-scoped (e.g. {@code "dkim.dnsRecords"}).
     *
     * <p>Entries are stored as {@code Object} so any type fits. Callers
     * cast on the way out. Using an {@link ObservableMap} lets bound views
     * react via {@link javafx.collections.MapChangeListener}.
     */
    private final ObservableMap<String, Object> artifacts = FXCollections.observableHashMap();

    /** Lookup so upsertTarget() is O(1) instead of O(n). Concurrent because
     *  operations set targets on a worker thread and we need readers on the
     *  same thread to see them without waiting for the FX-thread observable-list
     *  hop. Without this, parallel Operation.execute() workers would see a
     *  stale empty index for the first few hundred ms and skip every UI
     *  update for the targets they couldn't find. */
    private final Map<String, Target> targetIndex = new java.util.concurrent.ConcurrentHashMap<>();

    // ==================== Batching ====================
    private final Deque<LogLine> pendingLog = new ArrayDeque<>();
    private final AtomicBoolean flushScheduled = new AtomicBoolean(false);
    private volatile long lastProgressFlush = 0;

    public ExecutionState() {}

    // ==================== Identity setters ====================

    public void setJobId(String id) { runOnFx(() -> jobId.set(id)); }
    public void setTitle(String t) { runOnFx(() -> title.set(t)); }
    public void setCategory(String c, String color) {
        runOnFx(() -> {
            category.set(c);
            categoryColor.set(color);
        });
    }

    // ==================== Lifecycle transitions ====================

    public void markPlanning() {
        runOnFx(() -> status.set(Status.PLANNING));
    }

    public void markRunning() {
        runOnFx(() -> {
            if (startedAt.get() == 0) startedAt.set(System.currentTimeMillis());
            status.set(Status.RUNNING);
        });
    }

    public void markPaused() {
        runOnFx(() -> status.set(Status.PAUSED));
    }

    public void markCompleted(String msg) {
        runOnFx(() -> {
            // Reconcile dangling targets BEFORE flipping status — otherwise the
            // UI may render "Completed" while targets still show QUEUED.
            // Root cause: many ops correlate workflow log messages back to
            // targets by text matching; when the format doesn't match exactly,
            // the target stays QUEUED forever and the user sees a "skipped"
            // resource that actually succeeded (or failed) silently.
            reconcileDanglingTargets("Workflow finished but did not report this resource. "
                    + "AWS may have processed it — check Elastic IPs / Instances view to confirm.");
            endedAt.set(System.currentTimeMillis());
            overallProgress.set(1.0);
            statusMessage.set(msg != null ? msg : "Completed");
            status.set(Status.COMPLETED);
            // Auto-complete any still-RUNNING phase as a courtesy.
            int idx = currentPhaseIndex.get();
            if (idx >= 0 && idx < phases.size()
                    && phases.get(idx).getState() == Phase.State.RUNNING) {
                phases.get(idx).markCompleted();
            }
        });
    }

    public void markFailed(String msg) {
        runOnFx(() -> {
            // Same reconciliation on failure — surface what the workflow left behind.
            reconcileDanglingTargets("Operation failed before this resource was processed.");
            endedAt.set(System.currentTimeMillis());
            statusMessage.set(msg != null ? msg : "Failed");
            status.set(Status.FAILED);
            int idx = currentPhaseIndex.get();
            if (idx >= 0 && idx < phases.size()
                    && phases.get(idx).getState() == Phase.State.RUNNING) {
                phases.get(idx).markFailed();
            }
        });
    }

    public void markCancelled() {
        runOnFx(() -> {
            reconcileDanglingTargets("Operation cancelled before this resource was processed.");
            endedAt.set(System.currentTimeMillis());
            statusMessage.set("Cancelled");
            status.set(Status.CANCELLED);
            int idx = currentPhaseIndex.get();
            if (idx >= 0 && idx < phases.size()
                    && phases.get(idx).getState() == Phase.State.RUNNING) {
                phases.get(idx).markSkipped();
            }
        });
    }

    /**
     * Sweep targets still in {@code QUEUED} or {@code RUNNING} at terminal time
     * and resolve them with a clear reason, so the UI never shows mysterious
     * "skipped/not processed" rows after an op declared itself Completed.
     *
     * Background: many ops correlate workflow log messages back to target rows
     * by text matching (substring of IP/instance ID). When the workflow's
     * progress message doesn't match (variable formatting, missing identifier,
     * or per-resource error never emitted), the target stays in QUEUED forever
     * and the user sees "0 of N processed" with no explanation. This catches
     * those silent leaks at the framework level so every op gets the benefit.
     *
     * Always called from inside {@link #runOnFx}, so it runs on the FX thread.
     */
    private void reconcileDanglingTargets(String reason) {
        for (Target t : targets) {
            Target.State st = t.getState();
            if (st == Target.State.QUEUED || st == Target.State.RUNNING || st == Target.State.RETRYING) {
                t.markFailed(reason);
            }
        }
    }

    // ==================== Phases ====================

    public void setPhases(List<Phase> newPhases) {
        runOnFx(() -> phases.setAll(newPhases));
    }

    /**
     * Advance to phase {@code index}, marking the previous phase completed
     * and the new one running. Safe to call from a worker thread.
     */
    public void setCurrentPhase(int index) {
        runOnFx(() -> {
            int prev = currentPhaseIndex.get();
            if (prev >= 0 && prev < phases.size()
                    && phases.get(prev).getState() == Phase.State.RUNNING) {
                phases.get(prev).markCompleted();
            }
            currentPhaseIndex.set(index);
            if (index >= 0 && index < phases.size()) {
                phases.get(index).markRunning();
            }
        });
    }

    /** Find a phase by name and advance to it. */
    public void setCurrentPhase(String name) {
        for (int i = 0; i < phases.size(); i++) {
            if (phases.get(i).getName().equals(name)) {
                setCurrentPhase(i);
                return;
            }
        }
    }

    /**
     * Mark a specific phase as {@link Phase.State#SKIPPED} without altering
     * {@code currentPhaseIndex}. Used when an operation's optional step is
     * disabled (e.g. SPF/DMARC's "Wipe" when {@code wipeExisting=false}) so
     * the phase stepper renders a distinct skipped glyph instead of leaving
     * the circle stuck at PENDING after the run completes.
     */
    public void skipPhase(int index) {
        runOnFx(() -> {
            if (index >= 0 && index < phases.size()
                    && phases.get(index).getState() == Phase.State.PENDING) {
                phases.get(index).markSkipped();
            }
        });
    }

    /** Convenience: skip a phase by name. No-op if the name doesn't match. */
    public void skipPhase(String name) {
        for (int i = 0; i < phases.size(); i++) {
            if (phases.get(i).getName().equals(name)) {
                skipPhase(i);
                return;
            }
        }
    }

    public void failCurrentPhase() {
        runOnFx(() -> {
            int idx = currentPhaseIndex.get();
            if (idx >= 0 && idx < phases.size()) {
                phases.get(idx).markFailed();
            }
        });
    }

    // ==================== Progress + status message ====================

    /** Set overall progress in [0, 1] (or -1 for indeterminate). Throttled. */
    public void pushProgress(double fraction) {
        long now = System.currentTimeMillis();
        boolean atBoundary = fraction <= 0 || fraction >= 1.0;
        if (!atBoundary && now - lastProgressFlush < PROGRESS_THROTTLE_MS) return;
        lastProgressFlush = now;
        runOnFx(() -> overallProgress.set(fraction));
    }

    /** Convenience: set progress as processed/total. */
    public void pushProgress(int processed, int total) {
        if (total > 0) pushProgress((double) processed / total);
    }

    public void setStatusMessage(String msg) {
        runOnFx(() -> statusMessage.set(msg != null ? msg : ""));
    }

    public void setEtaMs(long ms) {
        runOnFx(() -> etaMs.set(ms));
    }

    // ==================== Stats ====================

    public void incrementSuccess() {
        runOnFx(() -> successItems.set(successItems.get() + 1));
    }

    public void incrementFailed() {
        runOnFx(() -> failedItems.set(failedItems.get() + 1));
    }

    public void incrementSkipped() {
        runOnFx(() -> skippedItems.set(skippedItems.get() + 1));
    }

    public void setTotalItems(int total) {
        runOnFx(() -> totalItems.set(total));
    }

    /**
     * Run the given action on the FX thread. Executes inline if we're
     * already on the FX thread — avoids queueing an extra pulse when the
     * caller is the FX thread itself (e.g. a listener firing synchronously
     * from a bind). Workers still get correctly deferred via runLater.
     */
    private static void runOnFx(Runnable r) {
        if (Platform.isFxApplicationThread()) r.run();
        else Platform.runLater(r);
    }

    // ==================== Log streaming ====================

    public void pushLog(LogLine line) {
        if (line == null) return;
        synchronized (pendingLog) {
            pendingLog.add(line);
        }
        scheduleFlush();
    }

    /** Convenience helpers that mirror the LogLine factories. */
    public void logInfo(String msg) { pushLog(LogLine.info(msg)); }
    public void logSuccess(String msg) { pushLog(LogLine.success(msg)); }
    public void logWarn(String msg) { pushLog(LogLine.warn(msg)); }
    public void logError(String msg) { pushLog(LogLine.error(msg)); }
    public void logPhase(String msg) { pushLog(LogLine.phase(msg)); }
    public void logDebug(String msg) { pushLog(LogLine.debug(msg)); }

    private void scheduleFlush() {
        if (flushScheduled.compareAndSet(false, true)) {
            javafx.animation.Timeline t = new javafx.animation.Timeline(
                    new javafx.animation.KeyFrame(javafx.util.Duration.millis(FLUSH_INTERVAL_MS),
                            e -> flushLog()));
            t.play();
        }
    }

    private void flushLog() {
        flushScheduled.set(false);
        List<LogLine> snapshot;
        synchronized (pendingLog) {
            if (pendingLog.isEmpty()) return;
            snapshot = new ArrayList<>(pendingLog);
            pendingLog.clear();
        }
        runOnFx(() -> {
            log.addAll(snapshot);
            // Cap memory — drop oldest when we exceed MAX_LOG_ENTRIES.
            while (log.size() > MAX_LOG_ENTRIES) log.remove(0);
        });
    }

    // ==================== Targets ====================

    /**
     * Add or replace a target in the live list. O(1) via an internal index.
     * Increments the stats counters when the target transitions to a
     * terminal state.
     */
    public void upsertTarget(Target target) {
        if (target == null) return;
        wireEventSink(target);
        runOnFx(() -> {
            Target existing = targetIndex.get(target.getId());
            if (existing == null) {
                targetIndex.put(target.getId(), target);
                targets.add(target);
            } else if (existing != target) {
                int idx = targets.indexOf(existing);
                if (idx >= 0) {
                    targetIndex.put(target.getId(), target);
                    targets.set(idx, target);
                }
            }
            // Update counters for terminal transitions.
            Target.State s = target.getState();
            if (s == Target.State.SUCCESS) successItems.set(successItems.get() + 1);
            else if (s == Target.State.FAILED) failedItems.set(failedItems.get() + 1);
            else if (s == Target.State.SKIPPED) skippedItems.set(skippedItems.get() + 1);
        });
    }

    /**
     * Replace the whole target list (e.g. after enumerating upfront).
     *
     * <p>The targetIndex is populated SYNCHRONOUSLY on the calling thread so
     * that a background worker which does {@code state.setTargets(...)} then
     * immediately calls {@code state.findTarget(id)} gets its Target back
     * without waiting for the FX-thread ObservableList update to run. Only
     * the FX-observable bits (the {@link #targets} list, {@link #totalItems})
     * hop to the FX thread.
     */
    public void setTargets(List<Target> newTargets) {
        // Synchronous: index + event sinks so findTarget() works immediately
        // from any thread that just seeded the targets.
        targetIndex.clear();
        for (Target t : newTargets) {
            targetIndex.put(t.getId(), t);
            wireEventSink(t);
        }
        // Deferred to the FX thread: the JavaFX-observable list binding.
        runOnFx(() -> {
            targets.setAll(newTargets);
            totalItems.set(newTargets.size());
        });
    }

    /**
     * Install the event sink on a target so every state transition produces
     * an {@link OperationEvent} appended to {@link #events}. Idempotent —
     * safe to call multiple times on the same target.
     */
    private void wireEventSink(Target target) {
        target.setEventSink(event -> {
            runOnFx(() -> events.add(event));
        });
    }

    public Target findTarget(String id) {
        return targetIndex.get(id);
    }

    // ==================== Errors ====================

    public void addError(ErrorEntry entry) {
        if (entry == null) return;
        runOnFx(() -> errors.add(entry));
    }

    public void addError(String msg) {
        addError(ErrorEntry.of(msg));
    }

    public void addError(Throwable t, String context) {
        addError(ErrorEntry.from(t, context));
    }

    // ==================== Property accessors (for binding) ====================

    public StringProperty jobIdProperty() { return jobId; }
    public StringProperty titleProperty() { return title; }
    public StringProperty categoryProperty() { return category; }
    public StringProperty categoryColorProperty() { return categoryColor; }

    public ObjectProperty<Status> statusProperty() { return status; }
    public Status getStatus() { return status.get(); }
    public LongProperty startedAtProperty() { return startedAt; }
    public LongProperty endedAtProperty() { return endedAt; }
    public StringProperty statusMessageProperty() { return statusMessage; }

    public ObservableList<Phase> getPhases() { return phases; }
    public IntegerProperty currentPhaseIndexProperty() { return currentPhaseIndex; }

    public DoubleProperty overallProgressProperty() { return overallProgress; }
    public LongProperty etaMsProperty() { return etaMs; }

    public IntegerProperty totalItemsProperty() { return totalItems; }
    public IntegerProperty successItemsProperty() { return successItems; }
    public IntegerProperty failedItemsProperty() { return failedItems; }
    public IntegerProperty skippedItemsProperty() { return skippedItems; }
    public IntegerProperty runningItemsProperty() { return runningItems; }

    public ObservableList<LogLine> getLog() { return log; }
    public ObservableList<Target> getTargets() { return targets; }
    public ObservableList<ErrorEntry> getErrors() { return errors; }
    public ObservableList<OperationEvent> getEvents() { return events; }

    /**
     * Get all targets that ended in FAILED state — used by "Retry Failed" to
     * know which targets to re-run. Derived from the events list for accuracy.
     */
    public List<Target> getFailedTargets() {
        return targets.stream()
                .filter(t -> t.getState() == Target.State.FAILED)
                .collect(java.util.stream.Collectors.toList());
    }
    public ObservableMap<String, Object> getArtifacts() { return artifacts; }

    /**
     * Publish an artifact produced mid-execution. Safe to call from any
     * thread — the update hops to the FX thread before mutating the map.
     * Bound views receive a {@link javafx.collections.MapChangeListener}
     * notification and can reveal themselves.
     */
    public void publishArtifact(String key, Object value) {
        if (key == null) return;
        runOnFx(() -> artifacts.put(key, value));
    }

    /** Remove a single artifact (e.g. before retry so stale data doesn't bleed through). */
    public void removeArtifact(String key) {
        if (key == null) return;
        runOnFx(() -> artifacts.remove(key));
    }

    /**
     * Drop all artifacts. Called by the runner before {@code operation.retry()}
     * so a previous run's DNS records / diff previews / etc. don't survive into
     * the new attempt.
     */
    public void clearArtifacts() {
        Platform.runLater(artifacts::clear);
    }

    public long getElapsedMs() {
        long s = startedAt.get();
        if (s == 0) return 0;
        long e = endedAt.get();
        return (e == 0 ? System.currentTimeMillis() : e) - s;
    }
}
