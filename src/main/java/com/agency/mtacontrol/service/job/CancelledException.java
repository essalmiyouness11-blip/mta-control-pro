package com.agency.mtacontrol.service.job;

/**
 * Thrown by {@link JobContext#checkCancelled()} when a background job has
 * been asked to stop. Treated as a normal terminal state (CANCELLED) — not
 * FAILED — by the {@code BackgroundJobManager}.
 *
 * <p>Work functions should let this propagate freely; never catch it and
 * continue, because that defeats cooperative cancellation.
 */
public class CancelledException extends RuntimeException {
    public CancelledException() {
        super("Job was cancelled");
    }

    public CancelledException(String message) {
        super(message);
    }
}
