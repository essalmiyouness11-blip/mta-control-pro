package com.agency.mtacontrol.ui.components;

import javafx.animation.Timeline;
import javafx.stage.Stage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Future;

/**
 * Base class for Stage-based dialogs with automatic lifecycle management.
 * Same concept as {@link ManagedDialog} but for classes extending Stage
 * (SetPtrExecutionDialog, ElasticIPReleaseExecutionDialog, IPOperationDialog, etc.).
 *
 * Automatically stops tracked timers and cancels tracked futures on close/hide.
 */
public abstract class ManagedStage extends Stage {

    private static final Logger log = LoggerFactory.getLogger(ManagedStage.class);

    private final List<Future<?>> trackedFutures = new CopyOnWriteArrayList<>();
    private final List<Timeline> trackedTimers = new CopyOnWriteArrayList<>();
    private volatile boolean cleaned = false;

    protected ManagedStage() {
        super();
        // Cleanup on window hidden (covers all close paths: X button, close(), hide())
        setOnHidden(e -> performCleanup());
    }

    /**
     * Track a CompletableFuture so it gets cancelled on stage close.
     */
    protected <T> java.util.concurrent.CompletableFuture<T> trackFuture(java.util.concurrent.CompletableFuture<T> future) {
        if (future != null) trackedFutures.add(future);
        return future;
    }

    /**
     * Track a generic Future so it gets cancelled on stage close.
     */
    protected void trackFuture(Future<?> future) {
        if (future != null) trackedFutures.add(future);
    }

    /**
     * Track a Timeline so it gets stopped on stage close.
     */
    protected void trackTimer(Timeline timer) {
        if (timer != null) trackedTimers.add(timer);
    }

    /**
     * Check if the stage has been closed/cleaned up.
     * Use this in Platform.runLater callbacks to avoid updating dead UI.
     */
    protected boolean isCleaned() {
        return cleaned;
    }

    /**
     * Override this to perform custom cleanup when the stage is closing.
     */
    protected void onCleanup() {
        // Subclasses override
    }

    private void performCleanup() {
        if (cleaned) return;
        cleaned = true;

        for (Timeline timer : trackedTimers) {
            try { timer.stop(); } catch (Exception e) { /* ignore */ }
        }
        trackedTimers.clear();

        for (Future<?> future : trackedFutures) {
            try {
                if (!future.isDone()) future.cancel(true);
            } catch (Exception e) { /* ignore */ }
        }
        trackedFutures.clear();

        try {
            onCleanup();
        } catch (Exception e) {
            log.warn("Error during stage cleanup", e);
        }

        log.debug("ManagedStage cleaned up: {}", getTitle());
    }
}
