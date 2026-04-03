package com.agency.mtacontrol.service.resilience;

import com.agency.mtacontrol.service.NetworkHealthCheck;
import com.agency.mtacontrol.service.NetworkHealthMonitor;
import com.agency.mtacontrol.service.cloud.AWSNetworkService;
import javafx.application.Platform;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Reusable controller for resilient operation execution.
 * Provides auto-pause on network loss, auto-resume on recovery,
 * graceful stop with checkpoint, and retry from checkpoint.
 *
 * Usage in any execution dialog:
 * <pre>
 *   controller = new ResilientOperationController<>("IP Release");
 *   controller.setEventHandler(event -> { update UI });
 *
 *   // In execution loop:
 *   for (OperationItem<T> item : items) {
 *       if (!controller.checkContinue()) break;  // Blocks on pause, returns false on stop
 *       item.markInProgress("PHASE_1");
 *       try { doWork(item); item.markCompleted(); }
 *       catch (Exception e) { controller.handleError(item, e); }
 *   }
 * </pre>
 */
public class ResilientOperationController<T> {

    private static final Logger log = LoggerFactory.getLogger(ResilientOperationController.class);

    public enum ExecutionEvent {
        NETWORK_DOWN, NETWORK_RESTORED,
        PAUSED, RESUMED,
        GRACEFUL_STOP_INITIATED, GRACEFUL_STOP_COMPLETED,
        ITEM_COMPLETED, ITEM_FAILED,
        ALL_COMPLETED
    }

    private final String operationName;

    // Execution state
    private volatile boolean running = false;
    private volatile boolean paused = false;
    private volatile boolean stopRequested = false;
    private volatile boolean networkPaused = false;
    private final Object pauseLock = new Object();

    // Checkpoint
    private OperationCheckpoint<T> checkpoint;

    // Listeners
    private final List<Consumer<ExecutionEvent>> eventHandlers = new CopyOnWriteArrayList<>();
    private Consumer<String> statusCallback;

    // Network monitor integration
    private final Consumer<Boolean> networkListener;
    private boolean networkMonitorRegistered = false;

    public ResilientOperationController(String operationName) {
        this.operationName = operationName;

        // Network listener: auto-pause/resume
        this.networkListener = available -> {
            if (!running) return;

            if (!available && !networkPaused) {
                // Network lost — auto-pause
                networkPaused = true;
                log.warn("[{}] Network lost — auto-pausing operation", operationName);
                fireEvent(ExecutionEvent.NETWORK_DOWN);
                if (statusCallback != null) {
                    Platform.runLater(() -> statusCallback.accept("Network lost — operation paused"));
                }
            } else if (available && networkPaused) {
                // Network restored — auto-resume after brief delay
                log.info("[{}] Network restored — auto-resuming in 3s", operationName);
                fireEvent(ExecutionEvent.NETWORK_RESTORED);
                if (statusCallback != null) {
                    Platform.runLater(() -> statusCallback.accept("Network restored — resuming..."));
                }
                try { Thread.sleep(3000); } catch (InterruptedException ignored) {}
                networkPaused = false;
                synchronized (pauseLock) {
                    pauseLock.notifyAll();
                }
            }
        };
    }

    // ─── Core API ───

    /**
     * Check if execution should continue. Blocks if paused (user or network).
     * Returns false if graceful stop was requested.
     *
     * Call this at the beginning of each item's processing loop.
     */
    public boolean checkContinue() {
        if (stopRequested) return false;

        if (paused || networkPaused) {
            synchronized (pauseLock) {
                while ((paused || networkPaused) && !stopRequested) {
                    try {
                        pauseLock.wait(2000);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return false;
                    }
                }
            }
            return !stopRequested;
        }
        return true;
    }

    /**
     * Handle an error during item processing.
     * If retryable (network error), auto-pauses. Otherwise marks item as failed.
     */
    public void handleError(OperationItem<T> item, Exception e) {
        if (AWSNetworkService.isRetryableError(e) || !NetworkHealthCheck.isInternetAvailable()) {
            // Network issue — don't mark as failed, auto-pause for recovery
            log.warn("[{}] Retryable error for {} — auto-pausing: {}", operationName, item.getId(), e.getMessage());
            networkPaused = true;
            fireEvent(ExecutionEvent.NETWORK_DOWN);
        } else {
            // Permanent error — mark as failed
            item.markFailed(AWSNetworkService.getFriendlyErrorMessage(e));
            fireEvent(ExecutionEvent.ITEM_FAILED);
        }
    }

    /**
     * User-initiated pause.
     */
    public void pause() {
        paused = true;
        log.info("[{}] User paused", operationName);
        fireEvent(ExecutionEvent.PAUSED);
    }

    /**
     * User-initiated resume.
     */
    public void resume() {
        paused = false;
        synchronized (pauseLock) {
            pauseLock.notifyAll();
        }
        log.info("[{}] User resumed", operationName);
        fireEvent(ExecutionEvent.RESUMED);
    }

    /**
     * Graceful stop — finish current item, mark remaining as PENDING (not FAILED).
     * The checkpoint is preserved for retry.
     */
    public void gracefulStop() {
        stopRequested = true;
        paused = false;
        networkPaused = false;
        synchronized (pauseLock) {
            pauseLock.notifyAll();
        }
        log.info("[{}] Graceful stop requested", operationName);
        fireEvent(ExecutionEvent.GRACEFUL_STOP_INITIATED);
    }

    /**
     * Initialize checkpoint tracking for a list of items.
     */
    public OperationCheckpoint<T> initCheckpoint(String operationId, String operationType, List<OperationItem<T>> items) {
        this.checkpoint = new OperationCheckpoint<>(operationId, operationType, items);
        return this.checkpoint;
    }

    /**
     * Get the current checkpoint.
     */
    public OperationCheckpoint<T> getCheckpoint() {
        return checkpoint;
    }

    /**
     * Reset for retry — clears stop flag, resets pause state.
     */
    public void resetForRetry() {
        stopRequested = false;
        paused = false;
        networkPaused = false;
        running = true;
    }

    // ─── Lifecycle ───

    /**
     * Start the controller. Registers with NetworkHealthMonitor.
     */
    public void start() {
        running = true;
        stopRequested = false;
        paused = false;
        networkPaused = false;

        if (!networkMonitorRegistered) {
            NetworkHealthMonitor.getInstance().addListener(networkListener);
            networkMonitorRegistered = true;
        }
    }

    /**
     * Stop the controller. Unregisters from NetworkHealthMonitor.
     */
    public void dispose() {
        running = false;
        if (networkMonitorRegistered) {
            NetworkHealthMonitor.getInstance().removeListener(networkListener);
            networkMonitorRegistered = false;
        }
    }

    // ─── Event Handling ───

    public void addEventHandler(Consumer<ExecutionEvent> handler) {
        eventHandlers.add(handler);
    }

    public void setStatusCallback(Consumer<String> callback) {
        this.statusCallback = callback;
    }

    private void fireEvent(ExecutionEvent event) {
        for (Consumer<ExecutionEvent> handler : eventHandlers) {
            try {
                handler.accept(event);
            } catch (Exception e) {
                log.warn("Event handler error", e);
            }
        }
    }

    // ─── State Queries ───

    public boolean isRunning() { return running; }
    public boolean isPaused() { return paused || networkPaused; }
    public boolean isNetworkPaused() { return networkPaused; }
    public boolean isStopRequested() { return stopRequested; }
    public String getOperationName() { return operationName; }

    /**
     * Static helper for simple dialogs — wraps a single operation with network check.
     * If network is down, waits up to 2 minutes for recovery.
     */
    public static void withNetworkCheck(Runnable operation) throws java.io.IOException {
        if (!NetworkHealthCheck.isInternetAvailable()) {
            log.warn("Network unavailable — waiting for recovery before operation");
            if (!NetworkHealthCheck.waitForNetwork(120_000, null)) {
                throw new java.io.IOException("Network unavailable for 2 minutes");
            }
        }
        operation.run();
    }

    /**
     * Static helper — wraps a callable with network check.
     */
    public static <R> R withNetworkCheck(java.util.concurrent.Callable<R> operation) throws Exception {
        if (!NetworkHealthCheck.isInternetAvailable()) {
            if (!NetworkHealthCheck.waitForNetwork(120_000, null)) {
                throw new java.io.IOException("Network unavailable for 2 minutes");
            }
        }
        return operation.call();
    }
}
