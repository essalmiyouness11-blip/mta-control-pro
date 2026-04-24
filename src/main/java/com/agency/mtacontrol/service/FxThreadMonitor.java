package com.agency.mtacontrol.service;

import javafx.application.Platform;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Monitors the JavaFX Application Thread for backpressure and responsiveness.
 *
 * Enterprise desktop apps (IntelliJ, VS Code) use similar monitoring to detect
 * when the UI thread is overloaded. This utility:
 *
 * 1. Measures FX thread latency every 2 seconds by posting a timestamp and
 *    checking how long until it's processed.
 * 2. Logs warnings when latency exceeds thresholds (UI is becoming unresponsive).
 * 3. Tracks peak latency for diagnostics.
 *
 * Usage:
 *   FxThreadMonitor.start();     // Call once at app startup
 *   FxThreadMonitor.stop();      // Call at app shutdown
 *   FxThreadMonitor.getStats();  // Get current monitoring stats
 */
public final class FxThreadMonitor {

    private static final Logger log = LoggerFactory.getLogger(FxThreadMonitor.class);

    private static final long WARN_THRESHOLD_MS = 100;   // >100ms = noticeable lag
    private static final long SEVERE_THRESHOLD_MS = 500;  // >500ms = UI freeze
    // 15s instead of 2s — this is a diagnostic, not a user-facing signal.
    // At 2s we were waking the CPU 30x/minute to check FX latency, which
    // prevents laptop CPU power states from dropping. Long-stalls get
    // caught just as well at 15s cadence.
    private static final long POLL_INTERVAL_MS = 15_000;

    private static ScheduledExecutorService scheduler;
    private static final AtomicLong peakLatencyMs = new AtomicLong(0);
    private static final AtomicLong lastLatencyMs = new AtomicLong(0);
    private static final AtomicLong warnCount = new AtomicLong(0);
    private static final AtomicLong severeCount = new AtomicLong(0);

    private FxThreadMonitor() {}

    /**
     * Start monitoring the FX thread. Call once at application startup.
     */
    public static void start() {
        if (scheduler != null) return; // Already running

        scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "fx-monitor");
            t.setDaemon(true);
            return t;
        });

        scheduler.scheduleAtFixedRate(() -> {
            // Respect idle mode: if the window is minimised there is no
            // FX latency worth sampling. Saves wake-ups on the FX thread
            // when the user isn't looking at us.
            if (com.agency.mtacontrol.service.IdleModeService.get().isHidden()) {
                return;
            }
            long submitTime = System.nanoTime();
            Platform.runLater(() -> {
                long latency = (System.nanoTime() - submitTime) / 1_000_000; // ms
                lastLatencyMs.set(latency);

                // Update peak
                long peak = peakLatencyMs.get();
                if (latency > peak) peakLatencyMs.compareAndSet(peak, latency);

                if (latency > SEVERE_THRESHOLD_MS) {
                    severeCount.incrementAndGet();
                    log.warn("[FX-MONITOR] SEVERE: FX thread latency {}ms — UI is frozen. " +
                            "Check for blocking I/O or heavy computation on FX thread.", latency);
                } else if (latency > WARN_THRESHOLD_MS) {
                    warnCount.incrementAndGet();
                    log.debug("[FX-MONITOR] FX thread latency {}ms — consider moving work off FX thread.", latency);
                }
            });
        }, POLL_INTERVAL_MS, POLL_INTERVAL_MS, TimeUnit.MILLISECONDS);

        log.info("[FX-MONITOR] Started — polling every {}ms, warn>{}ms, severe>{}ms",
                POLL_INTERVAL_MS, WARN_THRESHOLD_MS, SEVERE_THRESHOLD_MS);
    }

    /**
     * Stop monitoring. Call at application shutdown.
     */
    public static void stop() {
        if (scheduler != null) {
            scheduler.shutdownNow();
            scheduler = null;
            log.info("[FX-MONITOR] Stopped. Peak latency: {}ms, Warnings: {}, Severe: {}",
                    peakLatencyMs.get(), warnCount.get(), severeCount.get());
        }
    }

    /**
     * Get current monitoring stats as a formatted string.
     * Useful for status bars or diagnostics panels.
     */
    public static String getStats() {
        return String.format("FX latency: %dms (peak: %dms, warns: %d, severe: %d)",
                lastLatencyMs.get(), peakLatencyMs.get(), warnCount.get(), severeCount.get());
    }

    /**
     * Get last measured FX thread latency in milliseconds.
     */
    public static long getLastLatencyMs() {
        return lastLatencyMs.get();
    }

    /**
     * Get peak FX thread latency observed since app start.
     */
    public static long getPeakLatencyMs() {
        return peakLatencyMs.get();
    }
}
