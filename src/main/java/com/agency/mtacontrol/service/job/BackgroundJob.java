package com.agency.mtacontrol.service.job;

import com.agency.mtacontrol.service.OperationManager.Operation;
import com.agency.mtacontrol.service.OperationManager.OperationStatus;
import javafx.beans.property.DoubleProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.StringProperty;

import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.Future;

/**
 * Handle returned by {@link BackgroundJobManager#submit}. Lets callers
 * observe live progress, wait for completion, or cancel cooperatively.
 *
 * <p>A BackgroundJob is a thin wrapper around an existing {@link Operation}
 * so it plugs into every existing UI consumer (Operation Center, task tray,
 * details dialog, history) without modification.
 *
 * <p>UI-facing fields are JavaFX properties so dialogs can bind directly
 * and receive automatic updates on the FX thread.
 */
public class BackgroundJob {

    private final Operation operation;
    private final JobSpec spec;
    private final com.agency.mtacontrol.service.operation.ExecutionState state =
            new com.agency.mtacontrol.service.operation.ExecutionState();
    private volatile Future<?> future;
    private volatile JobResult result;

    BackgroundJob(Operation operation, JobSpec spec) {
        this.operation = operation;
        this.spec = spec;
        // Seed identity so any binding view can show the title/id immediately.
        this.state.setJobId(operation.getId());
        this.state.setTitle(operation.getName());
        // Register no-op pause/resume callbacks so Operation.canPause() returns
        // true (it checks onPause != null). The actual pause logic is
        // cooperative — workers poll JobContext.awaitResume() between steps.
        operation.setOnPause(() -> { /* cooperative — worker blocks via awaitResume */ });
        operation.setOnResume(() -> { /* no-op */ });
    }

    /**
     * The observable ViewModel for this job. Dialogs bind their execution
     * surface (OperationRunnerView / ExecutionPanel) to this state; it
     * persists across dialog close, can be shown in multiple places, and
     * is replayable from history.
     */
    public com.agency.mtacontrol.service.operation.ExecutionState getState() {
        return state;
    }

    /** Package-private — called by BackgroundJobManager after submitting. */
    void attachFuture(Future<?> future) {
        this.future = future;
    }

    // ==================== Identity ====================

    public String getId() { return operation.getId(); }
    public String getName() { return operation.getName(); }
    public String getCategory() { return spec.category; }
    public LocalDateTime getStartTime() { return operation.getStartTime(); }
    public LocalDateTime getEndTime() { return operation.getEndTime(); }

    // ==================== Live properties ====================

    /** Status enum — RUNNING/COMPLETED/FAILED/CANCELLED etc. */
    public ObjectProperty<OperationStatus> statusProperty() { return operation.statusProperty(); }
    public OperationStatus getStatus() { return operation.getStatus(); }

    /** Progress 0..100 (matches Operation scale) — use {@code / 100.0} for 0..1. */
    public DoubleProperty progressProperty() { return operation.progressProperty(); }
    public double getProgress() { return operation.getProgress(); }

    /** Short status line ("Running...", "Releasing IP 42/200"). */
    public StringProperty messageProperty() { return operation.messageProperty(); }
    public String getMessage() { return operation.getMessage(); }

    /** High-level phase label ("Releasing old IPs", "Verifying DNS"). */
    public String getPhase() { return operation.getCurrentPhase(); }

    // ==================== Terminal state ====================

    /** The JobResult once the job is done; {@code null} while running. */
    public JobResult getResult() { return result; }

    /** Non-fatal errors accumulated via {@link JobContext#addError(String)}. */
    public List<String> getErrors() { return operation.getErrors(); }

    public boolean isDone() {
        OperationStatus s = getStatus();
        return s == OperationStatus.COMPLETED || s == OperationStatus.FAILED
                || s == OperationStatus.CANCELLED || s == OperationStatus.STOPPED;
    }

    public boolean isSuccessful() {
        return getStatus() == OperationStatus.COMPLETED
                && (result == null || result.isSuccess());
    }

    // ==================== Control ====================

    /**
     * Request cooperative cancellation. The work function will see
     * {@link JobContext#isCancelled()} return true and should exit cleanly.
     * Also interrupts the worker thread so blocking calls (I/O, sleep) throw.
     */
    public void cancel() {
        operation.requestCancellation();
        if (future != null && !future.isDone()) {
            future.cancel(true);
        }
    }

    /** Request cooperative pause — worker thread blocks on JobContext.awaitResume(). */
    public void pause() { operation.requestPause(); }

    /** Resume a paused job. */
    public void resume() { operation.requestResume(); }

    public boolean canPause() { return operation.canPause(); }
    public boolean canResume() { return operation.canResume(); }
    public boolean isPaused() { return operation.isPaused(); }

    // ==================== Internal ====================

    /** Package-private — used by BackgroundJobManager when work returns. */
    void setResult(JobResult result) {
        this.result = result;
    }

    Operation getOperation() {
        return operation;
    }

    JobSpec getSpec() {
        return spec;
    }
}
