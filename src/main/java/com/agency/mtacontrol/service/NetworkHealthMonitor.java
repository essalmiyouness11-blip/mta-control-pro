package com.agency.mtacontrol.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Global network health monitor that detects connectivity changes.
 *
 * Polls every 5 seconds. On state change:
 * - Loss detected within 5s (one failed check)
 * - Recovery confirmed after 2 consecutive successes (10s) to prevent flapping
 *
 * Used by ResilientOperationController to auto-pause/resume operations.
 */
public class NetworkHealthMonitor {

    private static final Logger log = LoggerFactory.getLogger(NetworkHealthMonitor.class);
    private static NetworkHealthMonitor instance;

    private static final long POLL_INTERVAL_MS = 5000;
    private static final int RECOVERY_CONFIRMATIONS = 2;

    private volatile boolean networkAvailable = true;
    private int consecutiveSuccesses = 0;
    private final List<Consumer<Boolean>> listeners = new CopyOnWriteArrayList<>();
    private ScheduledExecutorService scheduler;

    private NetworkHealthMonitor() {}

    public static synchronized NetworkHealthMonitor getInstance() {
        if (instance == null) {
            instance = new NetworkHealthMonitor();
        }
        return instance;
    }

    /**
     * Start monitoring. Safe to call multiple times.
     */
    public synchronized void start() {
        if (scheduler != null && !scheduler.isShutdown()) return;

        scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "network-health-monitor");
            t.setDaemon(true);
            return t;
        });

        scheduler.scheduleWithFixedDelay(this::checkNetwork, 0, POLL_INTERVAL_MS, TimeUnit.MILLISECONDS);
        log.info("Network health monitor started (polling every {}ms)", POLL_INTERVAL_MS);
    }

    /**
     * Stop monitoring.
     */
    public synchronized void stop() {
        if (scheduler != null) {
            scheduler.shutdownNow();
            scheduler = null;
            log.info("Network health monitor stopped");
        }
    }

    /**
     * Register a listener for network status changes.
     * Called with true (online) or false (offline) on state change.
     */
    public void addListener(Consumer<Boolean> listener) {
        listeners.add(listener);
    }

    public void removeListener(Consumer<Boolean> listener) {
        listeners.remove(listener);
    }

    public boolean isNetworkAvailable() {
        return networkAvailable;
    }

    private void checkNetwork() {
        try {
            boolean available = NetworkHealthCheck.isInternetAvailable();

            if (available) {
                consecutiveSuccesses++;
                if (!networkAvailable && consecutiveSuccesses >= RECOVERY_CONFIRMATIONS) {
                    // Recovery confirmed
                    networkAvailable = true;
                    consecutiveSuccesses = 0;
                    log.info("Network RESTORED (confirmed after {} checks)", RECOVERY_CONFIRMATIONS);
                    notifyListeners(true);
                }
            } else {
                consecutiveSuccesses = 0;
                if (networkAvailable) {
                    // Loss detected
                    networkAvailable = false;
                    log.warn("Network DOWN detected");
                    notifyListeners(false);
                }
            }
        } catch (Exception e) {
            log.debug("Network check error: {}", e.getMessage());
        }
    }

    private void notifyListeners(boolean available) {
        for (Consumer<Boolean> listener : listeners) {
            try {
                listener.accept(available);
            } catch (Exception e) {
                log.warn("Network listener error", e);
            }
        }
    }
}
