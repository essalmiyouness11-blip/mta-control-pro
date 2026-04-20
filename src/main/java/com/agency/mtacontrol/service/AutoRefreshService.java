package com.agency.mtacontrol.service;

import javafx.application.Platform;
import javafx.beans.property.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

/**
 * Service for managing auto-refresh of dashboard data.
 * Periodically refreshes server stats, DNS status, IP health, and other data.
 */
public class AutoRefreshService {

    private static final Logger log = LoggerFactory.getLogger(AutoRefreshService.class);
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm:ss");

    private static AutoRefreshService instance;

    /**
     * Types of data that can be auto-refreshed.
     */
    public enum RefreshType {
        SERVER_STATUS("Server Status", 30),           // Refresh every 30 seconds
        SERVER_HEALTH("Server Health", 60),           // Refresh every 60 seconds
        DNS_STATUS("DNS Status", 120),                // Refresh every 2 minutes
        IP_HEALTH("IP Health", 60),                   // Refresh every 60 seconds
        RBL_CHECK("RBL Check", 300),                  // Refresh every 5 minutes
        PMTA_STATS("PMTA Stats", 30),                 // Refresh every 30 seconds
        QUEUE_STATUS("Queue Status", 15),             // Refresh every 15 seconds
        INSTANCE_STATUS("Instance Status", 60),       // Refresh every 60 seconds
        THRESHOLD_CHECK("Threshold Check", 30);       // Refresh every 30 seconds

        private final String displayName;
        private final int defaultIntervalSeconds;

        RefreshType(String displayName, int defaultIntervalSeconds) {
            this.displayName = displayName;
            this.defaultIntervalSeconds = defaultIntervalSeconds;
        }

        public String getDisplayName() { return displayName; }
        public int getDefaultIntervalSeconds() { return defaultIntervalSeconds; }
    }

    /**
     * Configuration for a refresh task.
     */
    public static class RefreshConfig {
        private final RefreshType type;
        private int intervalSeconds;
        private boolean enabled;
        private Runnable refreshTask;
        private Consumer<Exception> errorHandler;

        public RefreshConfig(RefreshType type) {
            this.type = type;
            this.intervalSeconds = type.getDefaultIntervalSeconds();
            this.enabled = true;
        }

        public RefreshType getType() { return type; }

        public int getIntervalSeconds() { return intervalSeconds; }
        public void setIntervalSeconds(int intervalSeconds) { this.intervalSeconds = intervalSeconds; }

        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }

        public Runnable getRefreshTask() { return refreshTask; }
        public void setRefreshTask(Runnable refreshTask) { this.refreshTask = refreshTask; }

        public Consumer<Exception> getErrorHandler() { return errorHandler; }
        public void setErrorHandler(Consumer<Exception> errorHandler) { this.errorHandler = errorHandler; }
    }

    /**
     * Status of a refresh task.
     */
    public static class RefreshStatus {
        private final RefreshType type;
        private final ObjectProperty<LocalDateTime> lastRefresh = new SimpleObjectProperty<>();
        private final ObjectProperty<LocalDateTime> nextRefresh = new SimpleObjectProperty<>();
        private final BooleanProperty running = new SimpleBooleanProperty(false);
        private final BooleanProperty error = new SimpleBooleanProperty(false);
        private final StringProperty errorMessage = new SimpleStringProperty("");
        private final IntegerProperty refreshCount = new SimpleIntegerProperty(0);

        public RefreshStatus(RefreshType type) {
            this.type = type;
        }

        public RefreshType getType() { return type; }

        public LocalDateTime getLastRefresh() { return lastRefresh.get(); }
        public void setLastRefresh(LocalDateTime time) { onFx(() -> lastRefresh.set(time)); }
        public ObjectProperty<LocalDateTime> lastRefreshProperty() { return lastRefresh; }

        public String getLastRefreshFormatted() {
            LocalDateTime time = lastRefresh.get();
            return time != null ? time.format(TIME_FORMAT) : "Never";
        }

        public LocalDateTime getNextRefresh() { return nextRefresh.get(); }
        public void setNextRefresh(LocalDateTime time) { onFx(() -> nextRefresh.set(time)); }
        public ObjectProperty<LocalDateTime> nextRefreshProperty() { return nextRefresh; }

        public boolean isRunning() { return running.get(); }
        public void setRunning(boolean r) { onFx(() -> running.set(r)); }
        public BooleanProperty runningProperty() { return running; }

        public boolean isError() { return error.get(); }
        public void setError(boolean e) { onFx(() -> error.set(e)); }
        public BooleanProperty errorProperty() { return error; }

        public String getErrorMessage() { return errorMessage.get(); }
        public void setErrorMessage(String msg) { onFx(() -> errorMessage.set(msg)); }
        public StringProperty errorMessageProperty() { return errorMessage; }

        public int getRefreshCount() { return refreshCount.get(); }
        public void incrementRefreshCount() { onFx(() -> refreshCount.set(refreshCount.get() + 1)); }
        public IntegerProperty refreshCountProperty() { return refreshCount; }

        /** Run inline if already on FX, else hop. Avoids queuing a pulse
         *  when the refresh scheduler itself is on the FX thread. */
        private static void onFx(Runnable r) {
            if (Platform.isFxApplicationThread()) r.run();
            else Platform.runLater(r);
        }
    }

    // Service state
    private final Map<RefreshType, RefreshConfig> configs = new ConcurrentHashMap<>();
    private final Map<RefreshType, RefreshStatus> statuses = new ConcurrentHashMap<>();
    private final Map<RefreshType, ScheduledFuture<?>> scheduledTasks = new ConcurrentHashMap<>();

    private final ScheduledExecutorService scheduler;
    private final BooleanProperty globalEnabled = new SimpleBooleanProperty(true);
    private final BooleanProperty paused = new SimpleBooleanProperty(false);

    private Consumer<RefreshType> onRefreshStarted;
    private Consumer<RefreshType> onRefreshCompleted;
    private Consumer<RefreshType> onRefreshError;

    private AutoRefreshService() {
        this.scheduler = Executors.newScheduledThreadPool(2, r -> {
            Thread t = new Thread(r);
            t.setDaemon(true);
            t.setName("AutoRefresh-" + System.nanoTime());
            return t;
        });

        // Initialize configs and statuses for all refresh types
        for (RefreshType type : RefreshType.values()) {
            configs.put(type, new RefreshConfig(type));
            statuses.put(type, new RefreshStatus(type));
        }

        log.info("AutoRefreshService initialized");
    }

    public static synchronized AutoRefreshService getInstance() {
        if (instance == null) {
            instance = new AutoRefreshService();
        }
        return instance;
    }

    /**
     * Register a refresh task for a specific type.
     */
    public void registerRefreshTask(RefreshType type, Runnable task) {
        registerRefreshTask(type, task, null);
    }

    /**
     * Register a refresh task with error handler.
     */
    public void registerRefreshTask(RefreshType type, Runnable task, Consumer<Exception> errorHandler) {
        RefreshConfig config = configs.get(type);
        config.setRefreshTask(task);
        config.setErrorHandler(errorHandler);
        log.debug("Registered refresh task for {}", type.getDisplayName());
    }

    /**
     * Start auto-refresh for a specific type.
     */
    public void start(RefreshType type) {
        RefreshConfig config = configs.get(type);
        if (config.getRefreshTask() == null) {
            log.warn("No refresh task registered for {}", type.getDisplayName());
            return;
        }

        stop(type); // Stop existing task if any

        RefreshStatus status = statuses.get(type);

        ScheduledFuture<?> future = scheduler.scheduleAtFixedRate(() -> {
            if (!globalEnabled.get() || paused.get() || !config.isEnabled()) {
                return;
            }

            executeRefresh(type);

        }, config.getIntervalSeconds(), config.getIntervalSeconds(), TimeUnit.SECONDS);

        scheduledTasks.put(type, future);
        status.setNextRefresh(LocalDateTime.now().plusSeconds(config.getIntervalSeconds()));

        log.info("Started auto-refresh for {} (every {}s)", type.getDisplayName(), config.getIntervalSeconds());
    }

    /**
     * Stop auto-refresh for a specific type.
     */
    public void stop(RefreshType type) {
        ScheduledFuture<?> future = scheduledTasks.remove(type);
        if (future != null) {
            future.cancel(false);
            log.info("Stopped auto-refresh for {}", type.getDisplayName());
        }
    }

    /**
     * Start all registered refresh tasks.
     */
    public void startAll() {
        for (RefreshType type : RefreshType.values()) {
            if (configs.get(type).getRefreshTask() != null) {
                start(type);
            }
        }
    }

    /**
     * Stop all refresh tasks.
     */
    public void stopAll() {
        for (RefreshType type : RefreshType.values()) {
            stop(type);
        }
    }

    /**
     * Trigger an immediate refresh for a specific type.
     */
    public void refreshNow(RefreshType type) {
        scheduler.execute(() -> executeRefresh(type));
    }

    /**
     * Trigger immediate refresh for all types.
     */
    public void refreshAllNow() {
        for (RefreshType type : RefreshType.values()) {
            if (configs.get(type).getRefreshTask() != null) {
                refreshNow(type);
            }
        }
    }

    private void executeRefresh(RefreshType type) {
        RefreshConfig config = configs.get(type);
        RefreshStatus status = statuses.get(type);

        if (config.getRefreshTask() == null) return;

        status.setRunning(true);
        status.setError(false);
        status.setErrorMessage("");

        if (onRefreshStarted != null) {
            Platform.runLater(() -> onRefreshStarted.accept(type));
        }

        try {
            config.getRefreshTask().run();

            status.setLastRefresh(LocalDateTime.now());
            status.setNextRefresh(LocalDateTime.now().plusSeconds(config.getIntervalSeconds()));
            status.incrementRefreshCount();

            if (onRefreshCompleted != null) {
                Platform.runLater(() -> onRefreshCompleted.accept(type));
            }

            log.debug("Completed refresh for {}", type.getDisplayName());

        } catch (Exception e) {
            log.error("Error during refresh for {}: {}", type.getDisplayName(), e.getMessage());

            status.setError(true);
            status.setErrorMessage(e.getMessage());

            if (config.getErrorHandler() != null) {
                config.getErrorHandler().accept(e);
            }

            if (onRefreshError != null) {
                Platform.runLater(() -> onRefreshError.accept(type));
            }

        } finally {
            status.setRunning(false);
        }
    }

    // Configuration

    /**
     * Set refresh interval for a type.
     */
    public void setInterval(RefreshType type, int seconds) {
        RefreshConfig config = configs.get(type);
        config.setIntervalSeconds(seconds);

        // Restart if already running
        if (scheduledTasks.containsKey(type)) {
            start(type);
        }
    }

    /**
     * Enable/disable a specific refresh type.
     */
    public void setEnabled(RefreshType type, boolean enabled) {
        configs.get(type).setEnabled(enabled);
    }

    /**
     * Enable/disable all auto-refresh globally.
     */
    public void setGlobalEnabled(boolean enabled) {
        globalEnabled.set(enabled);
        log.info("Auto-refresh globally {}", enabled ? "enabled" : "disabled");
    }

    /**
     * Pause all auto-refresh temporarily.
     */
    public void pause() {
        paused.set(true);
        log.info("Auto-refresh paused");
    }

    /**
     * Resume all auto-refresh.
     */
    public void resume() {
        paused.set(false);
        log.info("Auto-refresh resumed");
    }

    // Status access

    public RefreshConfig getConfig(RefreshType type) {
        return configs.get(type);
    }

    public RefreshStatus getStatus(RefreshType type) {
        return statuses.get(type);
    }

    public Map<RefreshType, RefreshStatus> getAllStatuses() {
        return new HashMap<>(statuses);
    }

    public boolean isGlobalEnabled() {
        return globalEnabled.get();
    }

    public BooleanProperty globalEnabledProperty() {
        return globalEnabled;
    }

    public boolean isPaused() {
        return paused.get();
    }

    public BooleanProperty pausedProperty() {
        return paused;
    }

    public boolean isRunning(RefreshType type) {
        return statuses.get(type).isRunning();
    }

    public boolean isAnyRunning() {
        return statuses.values().stream().anyMatch(RefreshStatus::isRunning);
    }

    // Callbacks

    public void setOnRefreshStarted(Consumer<RefreshType> callback) {
        this.onRefreshStarted = callback;
    }

    public void setOnRefreshCompleted(Consumer<RefreshType> callback) {
        this.onRefreshCompleted = callback;
    }

    public void setOnRefreshError(Consumer<RefreshType> callback) {
        this.onRefreshError = callback;
    }

    public void shutdown() {
        stopAll();
        scheduler.shutdown();
        try {
            if (!scheduler.awaitTermination(5, TimeUnit.SECONDS)) {
                scheduler.shutdownNow();
            }
        } catch (InterruptedException e) {
            scheduler.shutdownNow();
        }
        log.info("AutoRefreshService shut down");
    }
}
