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
    private volatile long lastProgressUpdate = 0;
    /** Minimum milliseconds between progress updates pushed to the FX thread. */
    private static final long PROGRESS_THROTTLE_MS = 100;

    JobContext(Operation operation) {
        this.operation = operation;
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
    }

    /**
     * Set a short status message (shown inline in the tray pill and operation
     * center). Unlike phase, this updates frequently — e.g., "Processing IP 42/200".
     */
    public void setMessage(String message) {
        Platform.runLater(() -> operation.setMessage(message != null ? message : ""));
    }

    // ==================== Logging ====================

    /** Append an info-level log line visible in the operation details view. */
    public void logInfo(String message) {
        Platform.runLater(() -> operation.logInfo(message));
    }

    /** Append a warning line (the operation will be marked as "has warnings" in UI). */
    public void logWarn(String message) {
        Platform.runLater(() -> operation.logWarn(message));
    }

    /**
     * Append an error line. Does NOT fail the job — the work function can
     * still return normally. Use {@link #addError(String)} to also increment
     * the error counter shown in the operation center.
     */
    public void logError(String message) {
        Platform.runLater(() -> operation.logError(message));
    }

    /** Increment the operation's error counter AND log the message. */
    public void addError(String message) {
        Platform.runLater(() -> {
            operation.logError(message);
            operation.addError(message);
        });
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
