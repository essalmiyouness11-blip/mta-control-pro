package com.agency.mtacontrol.service.job;

import com.agency.mtacontrol.service.OperationManager.Operation;
import javafx.application.Platform;

/**
 * The execution context a {@link BackgroundJobManager} hands to a job's work
 * function. Provides progress reporting, phase tracking, log emission, and
 * cooperative cancellation — all thread-safe and FX-thread-aware.
 *
 * <p>Work functions should call {@link #checkCancelled()} at every natural
 * interruption point (top of loops, between external API calls) so the job
 * can be stopped cleanly when the user clicks cancel. Never ignore the flag.
 *
 * <p>This context is intentionally a thin adapter over the existing
 * {@link Operation} model — the entire UI (Operation Center, task tray,
 * history panel, details dialog) already knows how to render it, so jobs
 * become visible everywhere for free.
 */
public class JobContext {

    private final Operation operation;
    private final com.agency.mtacontrol.service.operation.ExecutionState state;
    private volatile long lastProgressUpdate = 0;
    /** Minimum milliseconds between progress updates pushed to the FX thread. */
    private static final long PROGRESS_THROTTLE_MS = 100;

    JobContext(Operation operation, com.agency.mtacontrol.service.operation.ExecutionState state) {
        this.operation = operation;
        this.state = state;
    }

    /**
     * Create a standalone JobContext not tied to a real background job.
     *
     * <p>Used by the operation runner view to invoke
     * {@code Operation.plan(input, ctx)} off the FX thread without
     * submitting an actual job — plan() is side-effect-free by contract,
     * so wrapping it in a throwaway context is safe.
     */
    public static JobContext detached(String name,
                                      com.agency.mtacontrol.service.operation.ExecutionState state) {
        Operation op = new Operation(name != null ? name : "detached",
                com.agency.mtacontrol.service.OperationManager.OperationType.OTHER);
        return new JobContext(op, state);
    }

    /**
     * The bindable ViewModel for this job. Work functions push progress,
     * log lines, and per-target updates into this state; UI panels bind
     * their widgets to it. This is the preferred modern API — the legacy
     * methods below (setProgress/setPhase/logInfo/…) remain as a compat
     * shim so existing code keeps working, but new code should use
     * {@code ctx.getState()} directly.
     */
    public com.agency.mtacontrol.service.operation.ExecutionState getState() {
        return state;
    }

    // ==================== Progress ====================

    /**
     * Set the overall progress as a fraction in [0, 1]. Use {@code -1} for
     * indeterminate. Updates are throttled to ~10Hz so a tight loop reporting
     * every iteration doesn't flood the FX thread.
     */
    public void setProgress(double fraction) {
        long now = System.currentTimeMillis();
        if (fraction >= 1.0 || fraction < 0 || now - lastProgressUpdate >= PROGRESS_THROTTLE_MS) {
            lastProgressUpdate = now;
            // Operation uses 0..100 scale, not 0..1.
            double scaled = fraction < 0 ? -1 : Math.max(0, Math.min(100, fraction * 100));
            Platform.runLater(() -> operation.setProgress(scaled));
        }
        // Also push into the ViewModel (already throttled internally).
        if (state != null) state.pushProgress(fraction);
    }

    /**
     * Set progress by reporting processed items out of a total. Convenience
     * wrapper around {@link #setProgress(double)}.
     */
    public void setProgress(int processed, int total) {
        if (total > 0) {
            Platform.runLater(() -> operation.setItemProgress(processed, total));
            setProgress((double) processed / total);
        }
    }

    /**
     * Set the current phase label (shown in the UI above the progress bar).
     * Use to tell the user what high-level step the job is currently doing,
     * e.g., "Releasing old IPs" or "Verifying DNS propagation".
     */
    public void setPhase(String phase) {
        Platform.runLater(() -> operation.setCurrentPhase(phase != null ? phase : ""));
        // Also advance the ViewModel's phase tracker if the phase name matches
        // one of the declared phases.
        if (state != null && phase != null) state.setCurrentPhase(phase);
    }

    /**
     * Set a short status message (shown inline in the tray pill and operation
     * center). Unlike phase, this updates frequently — e.g., "Processing IP 42/200".
     */
    public void setMessage(String message) {
        Platform.runLater(() -> operation.setMessage(message != null ? message : ""));
        if (state != null) state.setStatusMessage(message);
    }

    // ==================== Logging ====================

    /** Append an info-level log line visible in the operation details view. */
    public void logInfo(String message) {
        Platform.runLater(() -> operation.logInfo(message));
        if (state != null) state.logInfo(message);
    }

    /** Append a warning line (the operation will be marked as "has warnings" in UI). */
    public void logWarn(String message) {
        Platform.runLater(() -> operation.logWarn(message));
        if (state != null) state.logWarn(message);
    }

    /**
     * Append an error line. Does NOT fail the job — the work function can
     * still return normally. Use {@link #addError(String)} to also increment
     * the error counter shown in the operation center.
     */
    public void logError(String message) {
        Platform.runLater(() -> operation.logError(message));
        if (state != null) state.logError(message);
    }

    /** Increment the operation's error counter AND log the message. */
    public void addError(String message) {
        Platform.runLater(() -> {
            operation.logError(message);
            operation.addError(message);
        });
        if (state != null) state.addError(message);
    }

    // ==================== Cancellation ====================

    /**
     * Returns true if the user or system has asked this job to stop. Work
     * loops should check this at natural interruption points.
     */
    public boolean isCancelled() {
        return operation.isCancellationRequested() || Thread.currentThread().isInterrupted();
    }

    /**
     * Throw {@link CancelledException} if the job has been cancelled.
     * Preferred over {@link #isCancelled()} inside loops — the exception
     * short-circuits all pending work and the job manager catches it cleanly.
     */
    public void checkCancelled() {
        if (isCancelled()) {
            throw new CancelledException();
        }
    }

    /** True while the user has paused the operation. Work loops should block
     *  on {@link #awaitResume()} at natural interruption points to honour it. */
    public boolean isPaused() {
        return operation.isPauseRequested();
    }

    /**
     * Block the worker thread while the operation is paused. Called at natural
     * interruption points (between IPs, between phases). Wakes up when the
     * user resumes or cancels. Cheap no-op when not paused.
     *
     * @throws CancelledException if cancellation is requested while paused
     */
    public void awaitResume() {
        while (isPaused() && !isCancelled()) {
            try {
                Thread.sleep(200);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                throw new CancelledException();
            }
        }
        checkCancelled();
    }

    // ==================== Accessors ====================

    /** The underlying Operation (useful for code that already speaks the old API). */
    public Operation getOperation() {
        return operation;
    }

    /** Stable id, matches the Operation id and the BackgroundJob id. */
    public String getJobId() {
        return operation.getId();
    }
}
