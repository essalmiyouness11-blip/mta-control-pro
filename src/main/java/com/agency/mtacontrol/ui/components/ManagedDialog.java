package com.agency.mtacontrol.ui.components;

import javafx.animation.Timeline;
import javafx.scene.control.Dialog;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Future;

/**
 * Base class for dialogs with automatic lifecycle management.
 *
 * Solves the common problem of resource leaks when dialogs close:
 * - Timers (Timeline, PauseTransition) left running
 * - CompletableFuture tasks outliving the dialog
 * - Platform.runLater calls hitting dead UI
 * - Listeners not removed
 *
 * Usage:
 *   public class MyDialog extends ManagedDialog<Void> {
 *       MyDialog() {
 *           super();
 *           // ... build UI ...
 *           trackTimer(myPollingTimer);
 *           trackFuture(CompletableFuture.runAsync(...));
 *       }
 *
 *       @Override
 *       protected void onCleanup() {
 *           // Custom cleanup (remove listeners, null references, etc.)
 *       }
 *   }
 *
 * All tracked timers are stopped and futures cancelled automatically
 * when the dialog is closed by ANY path (Close button, X, ESC, programmatic).
 */
public abstract class ManagedDialog<R> extends Dialog<R> {

    private static final Logger log = LoggerFactory.getLogger(ManagedDialog.class);

    private final List<Future<?>> trackedFutures = new CopyOnWriteArrayList<>();
    private final List<Timeline> trackedTimers = new CopyOnWriteArrayList<>();
    private volatile boolean cleaned = false;

    protected ManagedDialog() {
        super();

        // Cleanup when dialog result is produced (Close button, cancel, etc.)
        setResultConverter(buttonType -> {
            performCleanup();
            return null;
        });

        // Cleanup when window is hidden (X button, ESC, programmatic close)
        getDialogPane().sceneProperty().addListener((obs, oldScene, newScene) -> {
            if (newScene != null) {
                newScene.windowProperty().addListener((wobs, oldW, newW) -> {
                    if (newW != null) {
                        newW.setOnHidden(e -> performCleanup());
                    }
                });
            }
        });
    }

    /**
     * Track a CompletableFuture so it gets cancelled on dialog close.
     * Returns the same future for chaining.
     */
    protected <T> java.util.concurrent.CompletableFuture<T> trackFuture(java.util.concurrent.CompletableFuture<T> future) {
        if (future != null) trackedFutures.add(future);
        return future;
    }

    /**
     * Track a generic Future so it gets cancelled on dialog close.
     */
    protected void trackFuture(Future<?> future) {
        if (future != null) trackedFutures.add(future);
    }

    /**
     * Track a Timeline (animation timer) so it gets stopped on dialog close.
     */
    protected void trackTimer(Timeline timer) {
        if (timer != null) trackedTimers.add(timer);
    }

    /**
     * Check if the dialog has been closed/cleaned up.
     * Use this in Platform.runLater callbacks to avoid updating dead UI.
     */
    protected boolean isClosed() {
        return cleaned;
    }

    /**
     * Override this to perform custom cleanup when the dialog is closing.
     * Called once, on any close path. Safe to call heavy operations here.
     */
    protected void onCleanup() {
        // Subclasses override this
    }

    private void performCleanup() {
        if (cleaned) return; // Prevent double-cleanup
        cleaned = true;

        // Stop all tracked timers
        for (Timeline timer : trackedTimers) {
            try { timer.stop(); } catch (Exception e) { /* ignore */ }
        }
        trackedTimers.clear();

        // Cancel all tracked futures
        for (Future<?> future : trackedFutures) {
            try {
                if (!future.isDone()) future.cancel(true);
            } catch (Exception e) { /* ignore */ }
        }
        trackedFutures.clear();

        // Subclass cleanup
        try {
            onCleanup();
        } catch (Exception e) {
            log.warn("Error during dialog cleanup", e);
        }

        log.debug("ManagedDialog cleaned up: {}", getTitle());
    }
}
