package com.agency.mtacontrol.service;

import com.agency.mtacontrol.model.Server;
import com.agency.mtacontrol.ui.components.ToastNotification;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import javafx.application.Platform;
import javafx.beans.property.*;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

/**
 * Service for monitoring thresholds and generating alerts.
 * Monitors delivery rates, bounce rates, queue sizes, and other metrics.
 */
public class ThresholdAlertService {

    private static final Logger log = LoggerFactory.getLogger(ThresholdAlertService.class);
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm:ss");

    private static ThresholdAlertService instance;

    /**
     * Types of metrics that can be monitored.
     */
    public enum MetricType {
        DELIVERY_RATE("Delivery Rate", "%", true),      // Higher is better
        BOUNCE_RATE("Bounce Rate", "%", false),          // Lower is better
        QUEUE_SIZE("Queue Size", "msgs", false),         // Lower is better
        CONNECTIONS("Active Connections", "", false),
        CPU_USAGE("CPU Usage", "%", false),
        MEMORY_USAGE("Memory Usage", "%", false),
        DISK_USAGE("Disk Usage", "%", false),
        RESPONSE_TIME("Response Time", "ms", false),
        RBL_LISTINGS("RBL Listings", "", false),
        FAILED_DELIVERIES("Failed Deliveries", "/hr", false);

        private final String displayName;
        private final String unit;
        private final boolean higherIsBetter;

        MetricType(String displayName, String unit, boolean higherIsBetter) {
            this.displayName = displayName;
            this.unit = unit;
            this.higherIsBetter = higherIsBetter;
        }

        public String getDisplayName() { return displayName; }
        public String getUnit() { return unit; }
        public boolean isHigherBetter() { return higherIsBetter; }
    }

    /**
     * Severity levels for alerts.
     */
    public enum AlertSeverity {
        INFO("Info", "#17a2b8", "ℹ"),
        WARNING("Warning", "#ffc107", "⚠"),
        CRITICAL("Critical", "#dc3545", "🔴"),
        RESOLVED("Resolved", "#28a745", "✓");

        private final String displayName;
        private final String color;
        private final String icon;

        AlertSeverity(String displayName, String color, String icon) {
            this.displayName = displayName;
            this.color = color;
            this.icon = icon;
        }

        public String getDisplayName() { return displayName; }
        public String getColor() { return color; }
        public String getIcon() { return icon; }
    }

    /**
     * Represents a threshold configuration.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class ThresholdConfig {
        private String id;
        private String name;
        private MetricType metricType;
        private double warningThreshold;
        private double criticalThreshold;
        private boolean enabled;
        private List<String> targetServerIds; // null = all servers
        private int cooldownMinutes; // Time before re-alerting
        private boolean notifyOnResolve;

        public ThresholdConfig() {
            this.id = UUID.randomUUID().toString();
            this.enabled = true;
            this.cooldownMinutes = 5;
            this.notifyOnResolve = true;
        }

        public ThresholdConfig(String name, MetricType metricType, double warning, double critical) {
            this();
            this.name = name;
            this.metricType = metricType;
            this.warningThreshold = warning;
            this.criticalThreshold = critical;
        }

        // Getters and setters
        public String getId() { return id; }
        public void setId(String id) { this.id = id; }

        public String getName() { return name; }
        public void setName(String name) { this.name = name; }

        public MetricType getMetricType() { return metricType; }
        public void setMetricType(MetricType metricType) { this.metricType = metricType; }

        public double getWarningThreshold() { return warningThreshold; }
        public void setWarningThreshold(double warningThreshold) { this.warningThreshold = warningThreshold; }

        public double getCriticalThreshold() { return criticalThreshold; }
        public void setCriticalThreshold(double criticalThreshold) { this.criticalThreshold = criticalThreshold; }

        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }

        public List<String> getTargetServerIds() { return targetServerIds; }
        public void setTargetServerIds(List<String> targetServerIds) { this.targetServerIds = targetServerIds; }

        public int getCooldownMinutes() { return cooldownMinutes; }
        public void setCooldownMinutes(int cooldownMinutes) { this.cooldownMinutes = cooldownMinutes; }

        public boolean isNotifyOnResolve() { return notifyOnResolve; }
        public void setNotifyOnResolve(boolean notifyOnResolve) { this.notifyOnResolve = notifyOnResolve; }

        /**
         * Check if a value exceeds the threshold.
         */
        public AlertSeverity checkValue(double value) {
            if (metricType.isHigherBetter()) {
                // For metrics where higher is better (e.g., delivery rate)
                if (value <= criticalThreshold) return AlertSeverity.CRITICAL;
                if (value <= warningThreshold) return AlertSeverity.WARNING;
            } else {
                // For metrics where lower is better (e.g., bounce rate)
                if (value >= criticalThreshold) return AlertSeverity.CRITICAL;
                if (value >= warningThreshold) return AlertSeverity.WARNING;
            }
            return null; // No alert
        }
    }

    /**
     * Represents an active alert.
     */
    public static class Alert {
        private final String id;
        private final ThresholdConfig config;
        private final String serverId;
        private final String serverName;
        private final double currentValue;
        private final LocalDateTime triggeredAt;
        private LocalDateTime resolvedAt;

        private final ObjectProperty<AlertSeverity> severity = new SimpleObjectProperty<>();
        private final BooleanProperty acknowledged = new SimpleBooleanProperty(false);
        private final StringProperty notes = new SimpleStringProperty("");

        public Alert(ThresholdConfig config, String serverId, String serverName,
                     double currentValue, AlertSeverity severity) {
            this.id = UUID.randomUUID().toString();
            this.config = config;
            this.serverId = serverId;
            this.serverName = serverName;
            this.currentValue = currentValue;
            this.severity.set(severity);
            this.triggeredAt = LocalDateTime.now();
        }

        public String getId() { return id; }
        public ThresholdConfig getConfig() { return config; }
        public String getServerId() { return serverId; }
        public String getServerName() { return serverName; }
        public double getCurrentValue() { return currentValue; }
        public LocalDateTime getTriggeredAt() { return triggeredAt; }
        public String getTriggeredAtFormatted() { return triggeredAt.format(TIME_FORMAT); }

        public LocalDateTime getResolvedAt() { return resolvedAt; }
        public void setResolvedAt(LocalDateTime resolvedAt) { this.resolvedAt = resolvedAt; }

        public AlertSeverity getSeverity() { return severity.get(); }
        public void setSeverity(AlertSeverity s) { Platform.runLater(() -> this.severity.set(s)); }
        public ObjectProperty<AlertSeverity> severityProperty() { return severity; }

        public boolean isAcknowledged() { return acknowledged.get(); }
        public void setAcknowledged(boolean ack) { Platform.runLater(() -> this.acknowledged.set(ack)); }
        public BooleanProperty acknowledgedProperty() { return acknowledged; }

        public String getNotes() { return notes.get(); }
        public void setNotes(String n) { Platform.runLater(() -> this.notes.set(n)); }
        public StringProperty notesProperty() { return notes; }

        public boolean isResolved() { return severity.get() == AlertSeverity.RESOLVED; }
        public boolean isActive() { return !isResolved(); }

        public String getFormattedValue() {
            return String.format("%.2f%s", currentValue, config.getMetricType().getUnit());
        }

        public String getMessage() {
            return String.format("%s on %s: %s (threshold: %s)",
                    config.getName(), serverName, getFormattedValue(),
                    severity.get() == AlertSeverity.CRITICAL ?
                            config.getCriticalThreshold() : config.getWarningThreshold());
        }
    }

    /**
     * Metric data point for tracking.
     */
    public static class MetricDataPoint {
        public final String serverId;
        public final MetricType metricType;
        public final double value;
        public final LocalDateTime timestamp;

        public MetricDataPoint(String serverId, MetricType metricType, double value) {
            this.serverId = serverId;
            this.metricType = metricType;
            this.value = value;
            this.timestamp = LocalDateTime.now();
        }
    }

    // Storage
    private final Map<String, ThresholdConfig> thresholds = new ConcurrentHashMap<>();
    private final ObservableList<Alert> activeAlerts = FXCollections.observableArrayList();
    // Bounded ring buffer of recent alerts. Was an unbounded CopyOnWriteArrayList
    // which (a) grew forever over a long session and (b) cost O(n) full-array
    // copy per add. ArrayDeque + synchronized access keeps memory predictable
    // (1000 entries × ~200 bytes ≈ 200 KB ceiling) and per-add cost O(1).
    private static final int ALERT_HISTORY_MAX = 1000;
    private final java.util.ArrayDeque<Alert> alertHistory = new java.util.ArrayDeque<>(ALERT_HISTORY_MAX);
    private final Object alertHistoryLock = new Object();
    private final Map<String, LocalDateTime> lastAlertTime = new ConcurrentHashMap<>();

    // Persistence
    private final ObjectMapper objectMapper;
    private final File configFile;

    // Callbacks
    private Consumer<Alert> onAlertTriggered;
    private Consumer<Alert> onAlertResolved;
    private Consumer<Alert> onAlertAcknowledged;

    private ThresholdAlertService() {
        this.objectMapper = new ObjectMapper();
        this.objectMapper.registerModule(new JavaTimeModule());
        this.objectMapper.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        this.objectMapper.enable(SerializationFeature.INDENT_OUTPUT);

        String userHome = System.getProperty("user.home");
        File configDir = new File(userHome, ".mta-control-center-preview");
        if (!configDir.exists()) configDir.mkdirs();
        this.configFile = new File(configDir, "threshold-config.json");

        loadConfig();
        createDefaultThresholds();
    }

    public static synchronized ThresholdAlertService getInstance() {
        if (instance == null) {
            instance = new ThresholdAlertService();
        }
        return instance;
    }

    /**
     * Record a metric value and check thresholds.
     */
    public void recordMetric(String serverId, String serverName, MetricType metricType, double value) {
        // Check all thresholds for this metric type
        for (ThresholdConfig config : thresholds.values()) {
            if (!config.isEnabled() || config.getMetricType() != metricType) continue;

            // Check if this server is targeted
            if (config.getTargetServerIds() != null &&
                !config.getTargetServerIds().isEmpty() &&
                !config.getTargetServerIds().contains(serverId)) {
                continue;
            }

            AlertSeverity severity = config.checkValue(value);
            String alertKey = config.getId() + "-" + serverId;

            if (severity != null) {
                // Check cooldown
                LocalDateTime lastAlert = lastAlertTime.get(alertKey);
                if (lastAlert != null) {
                    long minutesSince = java.time.Duration.between(lastAlert, LocalDateTime.now()).toMinutes();
                    if (minutesSince < config.getCooldownMinutes()) {
                        continue; // Still in cooldown
                    }
                }

                // Check if already alerting at same or higher severity
                Alert existingAlert = findActiveAlert(config.getId(), serverId);
                if (existingAlert != null) {
                    if (severity.ordinal() <= existingAlert.getSeverity().ordinal()) {
                        continue; // Already alerting at same or higher severity
                    }
                    // Escalate severity
                    existingAlert.setSeverity(severity);
                    continue;
                }

                // Create new alert
                triggerAlert(config, serverId, serverName, value, severity);
                lastAlertTime.put(alertKey, LocalDateTime.now());

            } else {
                // Value is OK - resolve any existing alert
                Alert existingAlert = findActiveAlert(config.getId(), serverId);
                if (existingAlert != null) {
                    resolveAlert(existingAlert);
                }
            }
        }
    }

    /**
     * Record metrics for a server.
     */
    public void recordServerMetrics(Server server, Map<MetricType, Double> metrics) {
        for (Map.Entry<MetricType, Double> entry : metrics.entrySet()) {
            recordMetric(server.getId(), server.getDisplayName(), entry.getKey(), entry.getValue());
        }
    }

    private void triggerAlert(ThresholdConfig config, String serverId, String serverName,
                               double value, AlertSeverity severity) {
        Alert alert = new Alert(config, serverId, serverName, value, severity);

        Platform.runLater(() -> activeAlerts.add(alert));
        synchronized (alertHistoryLock) {
            alertHistory.addLast(alert);
            while (alertHistory.size() > ALERT_HISTORY_MAX) {
                alertHistory.pollFirst();
            }
        }

        log.warn("Alert triggered: {} - {} on {} = {}",
                severity.getDisplayName(), config.getName(), serverName, value);

        // Show toast notification
        String message = alert.getMessage();
        Platform.runLater(() -> {
            if (severity == AlertSeverity.CRITICAL) {
                ToastNotification.error(message, 10000);
            } else {
                ToastNotification.warning(message);
            }
        });

        if (onAlertTriggered != null) {
            Platform.runLater(() -> onAlertTriggered.accept(alert));
        }
    }

    private void resolveAlert(Alert alert) {
        alert.setSeverity(AlertSeverity.RESOLVED);
        alert.setResolvedAt(LocalDateTime.now());

        Platform.runLater(() -> activeAlerts.remove(alert));

        log.info("Alert resolved: {} on {}", alert.getConfig().getName(), alert.getServerName());

        if (alert.getConfig().isNotifyOnResolve()) {
            Platform.runLater(() ->
                    ToastNotification.success(alert.getConfig().getName() + " resolved on " + alert.getServerName()));
        }

        if (onAlertResolved != null) {
            Platform.runLater(() -> onAlertResolved.accept(alert));
        }
    }

    private Alert findActiveAlert(String configId, String serverId) {
        return activeAlerts.stream()
                .filter(a -> a.getConfig().getId().equals(configId) && a.getServerId().equals(serverId))
                .findFirst()
                .orElse(null);
    }

    /**
     * Acknowledge an alert.
     */
    public void acknowledgeAlert(Alert alert, String notes) {
        alert.setAcknowledged(true);
        if (notes != null) alert.setNotes(notes);

        log.info("Alert acknowledged: {} on {}", alert.getConfig().getName(), alert.getServerName());

        if (onAlertAcknowledged != null) {
            Platform.runLater(() -> onAlertAcknowledged.accept(alert));
        }
    }

    /**
     * Manually resolve an alert.
     */
    public void manuallyResolve(Alert alert, String notes) {
        if (notes != null) alert.setNotes(notes);
        resolveAlert(alert);
    }

    // Threshold configuration management

    public Collection<ThresholdConfig> getAllThresholds() {
        return new ArrayList<>(thresholds.values());
    }

    public Optional<ThresholdConfig> getThreshold(String id) {
        return Optional.ofNullable(thresholds.get(id));
    }

    public ThresholdConfig saveThreshold(ThresholdConfig config) {
        thresholds.put(config.getId(), config);
        persistConfig();
        return config;
    }

    public boolean deleteThreshold(String id) {
        ThresholdConfig removed = thresholds.remove(id);
        if (removed != null) {
            persistConfig();
            return true;
        }
        return false;
    }

    public void enableThreshold(String id, boolean enabled) {
        ThresholdConfig config = thresholds.get(id);
        if (config != null) {
            config.setEnabled(enabled);
            persistConfig();
        }
    }

    // Alert access

    public ObservableList<Alert> getActiveAlerts() {
        return activeAlerts;
    }

    public List<Alert> getAlertHistory() {
        synchronized (alertHistoryLock) {
            return new ArrayList<>(alertHistory);
        }
    }

    public List<Alert> getAlertHistory(LocalDateTime since) {
        List<Alert> snapshot;
        synchronized (alertHistoryLock) {
            snapshot = new ArrayList<>(alertHistory);
        }
        return snapshot.stream()
                .filter(a -> a.getTriggeredAt().isAfter(since))
                .toList();
    }

    public long getActiveAlertCount() {
        return activeAlerts.size();
    }

    public long getCriticalAlertCount() {
        return activeAlerts.stream()
                .filter(a -> a.getSeverity() == AlertSeverity.CRITICAL)
                .count();
    }

    public long getUnacknowledgedCount() {
        return activeAlerts.stream()
                .filter(a -> !a.isAcknowledged())
                .count();
    }

    // Callbacks

    public void setOnAlertTriggered(Consumer<Alert> callback) {
        this.onAlertTriggered = callback;
    }

    public void setOnAlertResolved(Consumer<Alert> callback) {
        this.onAlertResolved = callback;
    }

    public void setOnAlertAcknowledged(Consumer<Alert> callback) {
        this.onAlertAcknowledged = callback;
    }

    // Persistence

    @JsonIgnoreProperties(ignoreUnknown = true)
    private static class ConfigContainer {
        public List<ThresholdConfig> thresholds = new ArrayList<>();
    }

    private void loadConfig() {
        if (!configFile.exists()) return;

        try {
            ConfigContainer container = objectMapper.readValue(configFile, ConfigContainer.class);
            for (ThresholdConfig config : container.thresholds) {
                thresholds.put(config.getId(), config);
            }
            log.info("Loaded {} threshold configurations", thresholds.size());
        } catch (IOException e) {
            log.error("Failed to load threshold config: {}", e.getMessage());
        }
    }

    private void persistConfig() {
        try {
            ConfigContainer container = new ConfigContainer();
            container.thresholds = new ArrayList<>(thresholds.values());
            objectMapper.writeValue(configFile, container);
        } catch (IOException e) {
            log.error("Failed to persist threshold config: {}", e.getMessage());
        }
    }

    private void createDefaultThresholds() {
        if (!thresholds.isEmpty()) return;

        // Default thresholds
        saveThreshold(new ThresholdConfig("High Bounce Rate", MetricType.BOUNCE_RATE, 5.0, 10.0));
        saveThreshold(new ThresholdConfig("Low Delivery Rate", MetricType.DELIVERY_RATE, 95.0, 90.0));
        saveThreshold(new ThresholdConfig("Queue Backlog", MetricType.QUEUE_SIZE, 10000, 50000));
        saveThreshold(new ThresholdConfig("RBL Detection", MetricType.RBL_LISTINGS, 1, 3));

        log.info("Created default threshold configurations");
    }
}
