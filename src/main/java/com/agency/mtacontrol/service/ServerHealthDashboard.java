package com.agency.mtacontrol.service;

import com.agency.mtacontrol.model.Server;
import com.agency.mtacontrol.model.Server.HealthStatus;
import com.agency.mtacontrol.model.Server.Status;
import javafx.application.Platform;
import javafx.beans.property.*;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

/**
 * Real-time monitoring dashboard for server health status.
 * Provides aggregated health metrics across all servers.
 */
public class ServerHealthDashboard {

    private static final Logger log = LoggerFactory.getLogger(ServerHealthDashboard.class);
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm:ss");

    private static ServerHealthDashboard instance;

    /**
     * Aggregated health metrics for a single server.
     */
    public static class ServerHealthMetrics {
        private final String serverId;
        private final StringProperty serverName = new SimpleStringProperty();
        private final ObjectProperty<Status> instanceStatus = new SimpleObjectProperty<>(Status.UNKNOWN);
        private final ObjectProperty<HealthStatus> healthStatus = new SimpleObjectProperty<>(HealthStatus.HEALTHY);
        private final BooleanProperty pmtaRunning = new SimpleBooleanProperty(false);
        private final StringProperty pmtaVersion = new SimpleStringProperty("");
        private final IntegerProperty totalIps = new SimpleIntegerProperty(0);
        private final IntegerProperty healthyIps = new SimpleIntegerProperty(0);
        private final IntegerProperty rblListings = new SimpleIntegerProperty(0);
        private final DoubleProperty deliveryRate = new SimpleDoubleProperty(0);
        private final DoubleProperty bounceRate = new SimpleDoubleProperty(0);
        private final LongProperty queueSize = new SimpleLongProperty(0);
        private final IntegerProperty activeConnections = new SimpleIntegerProperty(0);
        private final ObjectProperty<Instant> lastUpdated = new SimpleObjectProperty<>();
        private final StringProperty statusMessage = new SimpleStringProperty("");
        private final BooleanProperty hasAlert = new SimpleBooleanProperty(false);

        public ServerHealthMetrics(String serverId) {
            this.serverId = serverId;
        }

        // Getters
        public String getServerId() { return serverId; }

        public String getServerName() { return serverName.get(); }
        public void setServerName(String name) { Platform.runLater(() -> serverName.set(name)); }
        public StringProperty serverNameProperty() { return serverName; }

        public Status getInstanceStatus() { return instanceStatus.get(); }
        public void setInstanceStatus(Status s) { Platform.runLater(() -> instanceStatus.set(s)); }
        public ObjectProperty<Status> instanceStatusProperty() { return instanceStatus; }

        public HealthStatus getHealthStatus() { return healthStatus.get(); }
        public void setHealthStatus(HealthStatus h) { Platform.runLater(() -> healthStatus.set(h)); }
        public ObjectProperty<HealthStatus> healthStatusProperty() { return healthStatus; }

        public boolean isPmtaRunning() { return pmtaRunning.get(); }
        public void setPmtaRunning(boolean r) { Platform.runLater(() -> pmtaRunning.set(r)); }
        public BooleanProperty pmtaRunningProperty() { return pmtaRunning; }

        public String getPmtaVersion() { return pmtaVersion.get(); }
        public void setPmtaVersion(String v) { Platform.runLater(() -> pmtaVersion.set(v)); }
        public StringProperty pmtaVersionProperty() { return pmtaVersion; }

        public int getTotalIps() { return totalIps.get(); }
        public void setTotalIps(int i) { Platform.runLater(() -> totalIps.set(i)); }
        public IntegerProperty totalIpsProperty() { return totalIps; }

        public int getHealthyIps() { return healthyIps.get(); }
        public void setHealthyIps(int i) { Platform.runLater(() -> healthyIps.set(i)); }
        public IntegerProperty healthyIpsProperty() { return healthyIps; }

        public int getRblListings() { return rblListings.get(); }
        public void setRblListings(int r) { Platform.runLater(() -> rblListings.set(r)); }
        public IntegerProperty rblListingsProperty() { return rblListings; }

        public double getDeliveryRate() { return deliveryRate.get(); }
        public void setDeliveryRate(double d) { Platform.runLater(() -> deliveryRate.set(d)); }
        public DoubleProperty deliveryRateProperty() { return deliveryRate; }

        public double getBounceRate() { return bounceRate.get(); }
        public void setBounceRate(double b) { Platform.runLater(() -> bounceRate.set(b)); }
        public DoubleProperty bounceRateProperty() { return bounceRate; }

        public long getQueueSize() { return queueSize.get(); }
        public void setQueueSize(long q) { Platform.runLater(() -> queueSize.set(q)); }
        public LongProperty queueSizeProperty() { return queueSize; }

        public int getActiveConnections() { return activeConnections.get(); }
        public void setActiveConnections(int c) { Platform.runLater(() -> activeConnections.set(c)); }
        public IntegerProperty activeConnectionsProperty() { return activeConnections; }

        public Instant getLastUpdated() { return lastUpdated.get(); }
        public void setLastUpdated(Instant t) { Platform.runLater(() -> lastUpdated.set(t)); }
        public ObjectProperty<Instant> lastUpdatedProperty() { return lastUpdated; }

        public String getLastUpdatedFormatted() {
            Instant t = lastUpdated.get();
            if (t == null) return "Never";
            return LocalDateTime.ofInstant(t, ZoneId.systemDefault()).format(TIME_FORMAT);
        }

        public String getStatusMessage() { return statusMessage.get(); }
        public void setStatusMessage(String m) { Platform.runLater(() -> statusMessage.set(m)); }
        public StringProperty statusMessageProperty() { return statusMessage; }

        public boolean hasAlert() { return hasAlert.get(); }
        public void setHasAlert(boolean a) { Platform.runLater(() -> hasAlert.set(a)); }
        public BooleanProperty hasAlertProperty() { return hasAlert; }

        public boolean isHealthy() {
            return instanceStatus.get() == Status.RUNNING &&
                   healthStatus.get() == HealthStatus.HEALTHY &&
                   pmtaRunning.get() &&
                   rblListings.get() == 0;
        }

        public boolean needsAttention() {
            return healthStatus.get() == HealthStatus.NEEDS_ATTENTION ||
                   rblListings.get() > 0 ||
                   bounceRate.get() > 5.0;
        }

        public boolean isCritical() {
            return instanceStatus.get() == Status.UNREACHABLE ||
                   healthStatus.get() == HealthStatus.CRITICAL ||
                   !pmtaRunning.get() ||
                   rblListings.get() >= 3;
        }

        public String getIpHealthSummary() {
            return String.format("%d/%d healthy", healthyIps.get(), totalIps.get());
        }
    }

    /**
     * Dashboard-wide aggregated statistics.
     */
    public static class DashboardStats {
        private final IntegerProperty totalServers = new SimpleIntegerProperty(0);
        private final IntegerProperty healthyServers = new SimpleIntegerProperty(0);
        private final IntegerProperty warningServers = new SimpleIntegerProperty(0);
        private final IntegerProperty criticalServers = new SimpleIntegerProperty(0);
        private final IntegerProperty offlineServers = new SimpleIntegerProperty(0);

        private final IntegerProperty totalIps = new SimpleIntegerProperty(0);
        private final IntegerProperty healthyIps = new SimpleIntegerProperty(0);
        private final IntegerProperty blacklistedIps = new SimpleIntegerProperty(0);

        private final DoubleProperty avgDeliveryRate = new SimpleDoubleProperty(0);
        private final DoubleProperty avgBounceRate = new SimpleDoubleProperty(0);
        private final LongProperty totalQueueSize = new SimpleLongProperty(0);
        private final IntegerProperty totalRblListings = new SimpleIntegerProperty(0);

        private final ObjectProperty<Instant> lastRefresh = new SimpleObjectProperty<>();

        // Getters with properties
        public int getTotalServers() { return totalServers.get(); }
        public void setTotalServers(int v) { Platform.runLater(() -> totalServers.set(v)); }
        public IntegerProperty totalServersProperty() { return totalServers; }

        public int getHealthyServers() { return healthyServers.get(); }
        public void setHealthyServers(int v) { Platform.runLater(() -> healthyServers.set(v)); }
        public IntegerProperty healthyServersProperty() { return healthyServers; }

        public int getWarningServers() { return warningServers.get(); }
        public void setWarningServers(int v) { Platform.runLater(() -> warningServers.set(v)); }
        public IntegerProperty warningServersProperty() { return warningServers; }

        public int getCriticalServers() { return criticalServers.get(); }
        public void setCriticalServers(int v) { Platform.runLater(() -> criticalServers.set(v)); }
        public IntegerProperty criticalServersProperty() { return criticalServers; }

        public int getOfflineServers() { return offlineServers.get(); }
        public void setOfflineServers(int v) { Platform.runLater(() -> offlineServers.set(v)); }
        public IntegerProperty offlineServersProperty() { return offlineServers; }

        public int getTotalIps() { return totalIps.get(); }
        public void setTotalIps(int v) { Platform.runLater(() -> totalIps.set(v)); }
        public IntegerProperty totalIpsProperty() { return totalIps; }

        public int getHealthyIps() { return healthyIps.get(); }
        public void setHealthyIps(int v) { Platform.runLater(() -> healthyIps.set(v)); }
        public IntegerProperty healthyIpsProperty() { return healthyIps; }

        public int getBlacklistedIps() { return blacklistedIps.get(); }
        public void setBlacklistedIps(int v) { Platform.runLater(() -> blacklistedIps.set(v)); }
        public IntegerProperty blacklistedIpsProperty() { return blacklistedIps; }

        public double getAvgDeliveryRate() { return avgDeliveryRate.get(); }
        public void setAvgDeliveryRate(double v) { Platform.runLater(() -> avgDeliveryRate.set(v)); }
        public DoubleProperty avgDeliveryRateProperty() { return avgDeliveryRate; }

        public double getAvgBounceRate() { return avgBounceRate.get(); }
        public void setAvgBounceRate(double v) { Platform.runLater(() -> avgBounceRate.set(v)); }
        public DoubleProperty avgBounceRateProperty() { return avgBounceRate; }

        public long getTotalQueueSize() { return totalQueueSize.get(); }
        public void setTotalQueueSize(long v) { Platform.runLater(() -> totalQueueSize.set(v)); }
        public LongProperty totalQueueSizeProperty() { return totalQueueSize; }

        public int getTotalRblListings() { return totalRblListings.get(); }
        public void setTotalRblListings(int v) { Platform.runLater(() -> totalRblListings.set(v)); }
        public IntegerProperty totalRblListingsProperty() { return totalRblListings; }

        public Instant getLastRefresh() { return lastRefresh.get(); }
        public void setLastRefresh(Instant t) { Platform.runLater(() -> lastRefresh.set(t)); }
        public ObjectProperty<Instant> lastRefreshProperty() { return lastRefresh; }

        public String getOverallStatus() {
            if (criticalServers.get() > 0) return "CRITICAL";
            if (warningServers.get() > 0) return "WARNING";
            if (offlineServers.get() > 0) return "DEGRADED";
            return "HEALTHY";
        }

        public String getOverallStatusColor() {
            return switch (getOverallStatus()) {
                case "CRITICAL" -> "#dc3545";
                case "WARNING" -> "#ffc107";
                case "DEGRADED" -> "#fd7e14";
                default -> "#28a745";
            };
        }
    }

    // Dashboard state
    private final ObservableList<ServerHealthMetrics> serverMetrics = FXCollections.observableArrayList();
    private final Map<String, ServerHealthMetrics> metricsMap = new ConcurrentHashMap<>();
    private final DashboardStats stats = new DashboardStats();

    // Callbacks
    private Consumer<ServerHealthMetrics> onServerHealthChanged;
    private Consumer<DashboardStats> onStatsUpdated;
    private Runnable onCriticalAlert;

    private ServerHealthDashboard() {
        log.info("ServerHealthDashboard initialized");
    }

    public static synchronized ServerHealthDashboard getInstance() {
        if (instance == null) {
            instance = new ServerHealthDashboard();
        }
        return instance;
    }

    /**
     * Register a server for health monitoring.
     */
    public ServerHealthMetrics registerServer(Server server) {
        ServerHealthMetrics metrics = metricsMap.computeIfAbsent(server.getId(), id -> {
            ServerHealthMetrics m = new ServerHealthMetrics(id);
            Platform.runLater(() -> serverMetrics.add(m));
            return m;
        });

        metrics.setServerName(server.getDisplayName());
        metrics.setInstanceStatus(server.getInstanceState() != null ? server.getInstanceState() : Status.UNKNOWN);
        metrics.setHealthStatus(server.getHealthStatus());
        metrics.setPmtaRunning(server.isPmtaInstalled());
        metrics.setPmtaVersion(server.getPmtaVersion());
        metrics.setTotalIps(server.getTotalIpCount());

        return metrics;
    }

    /**
     * Unregister a server.
     */
    public void unregisterServer(String serverId) {
        ServerHealthMetrics metrics = metricsMap.remove(serverId);
        if (metrics != null) {
            Platform.runLater(() -> serverMetrics.remove(metrics));
        }
    }

    /**
     * Update health metrics for a server.
     */
    public void updateServerHealth(String serverId, Map<String, Object> healthData) {
        ServerHealthMetrics metrics = metricsMap.get(serverId);
        if (metrics == null) {
            log.warn("No metrics registered for server: {}", serverId);
            return;
        }

        // Update metrics from health data
        if (healthData.containsKey("pmtaRunning")) {
            metrics.setPmtaRunning((Boolean) healthData.get("pmtaRunning"));
        }
        if (healthData.containsKey("pmtaVersion")) {
            metrics.setPmtaVersion((String) healthData.get("pmtaVersion"));
        }
        if (healthData.containsKey("deliveryRate")) {
            metrics.setDeliveryRate((Double) healthData.get("deliveryRate"));
        }
        if (healthData.containsKey("bounceRate")) {
            metrics.setBounceRate((Double) healthData.get("bounceRate"));
        }
        if (healthData.containsKey("queueSize")) {
            metrics.setQueueSize(((Number) healthData.get("queueSize")).longValue());
        }
        if (healthData.containsKey("activeConnections")) {
            metrics.setActiveConnections((Integer) healthData.get("activeConnections"));
        }
        if (healthData.containsKey("rblListings")) {
            metrics.setRblListings((Integer) healthData.get("rblListings"));
        }
        if (healthData.containsKey("healthyIps")) {
            metrics.setHealthyIps((Integer) healthData.get("healthyIps"));
        }
        if (healthData.containsKey("instanceStatus")) {
            metrics.setInstanceStatus((Status) healthData.get("instanceStatus"));
        }
        if (healthData.containsKey("healthStatus")) {
            metrics.setHealthStatus((HealthStatus) healthData.get("healthStatus"));
        }
        if (healthData.containsKey("statusMessage")) {
            metrics.setStatusMessage((String) healthData.get("statusMessage"));
        }

        metrics.setLastUpdated(Instant.now());

        // Check for alerts
        boolean hadAlert = metrics.hasAlert();
        boolean hasAlertNow = metrics.isCritical();
        metrics.setHasAlert(hasAlertNow);

        // Trigger callbacks
        if (onServerHealthChanged != null) {
            Platform.runLater(() -> onServerHealthChanged.accept(metrics));
        }

        // Trigger critical alert if newly critical
        if (hasAlertNow && !hadAlert && onCriticalAlert != null) {
            Platform.runLater(onCriticalAlert);
        }

        // Recalculate dashboard stats
        recalculateStats();
    }

    /**
     * Update metrics from threshold alerts.
     */
    public void updateFromThresholdAlert(String serverId, ThresholdAlertService.MetricType metricType, double value) {
        ServerHealthMetrics metrics = metricsMap.get(serverId);
        if (metrics == null) return;

        switch (metricType) {
            case DELIVERY_RATE -> metrics.setDeliveryRate(value);
            case BOUNCE_RATE -> metrics.setBounceRate(value);
            case QUEUE_SIZE -> metrics.setQueueSize((long) value);
            case CONNECTIONS -> metrics.setActiveConnections((int) value);
            case RBL_LISTINGS -> metrics.setRblListings((int) value);
            default -> {}
        }

        metrics.setLastUpdated(Instant.now());
        recalculateStats();
    }

    /**
     * Recalculate aggregated dashboard statistics.
     */
    private void recalculateStats() {
        int total = serverMetrics.size();
        int healthy = 0, warning = 0, critical = 0, offline = 0;
        int totalIps = 0, healthyIps = 0, blacklisted = 0;
        double totalDelivery = 0, totalBounce = 0;
        long totalQueue = 0;
        int totalRbl = 0;
        int activeCount = 0;

        for (ServerHealthMetrics m : serverMetrics) {
            if (m.getInstanceStatus() == Status.STOPPED || m.getInstanceStatus() == Status.UNREACHABLE) {
                offline++;
            } else if (m.isCritical()) {
                critical++;
            } else if (m.needsAttention()) {
                warning++;
            } else {
                healthy++;
            }

            totalIps += m.getTotalIps();
            healthyIps += m.getHealthyIps();
            totalRbl += m.getRblListings();
            if (m.getRblListings() > 0) {
                blacklisted++;
            }

            totalQueue += m.getQueueSize();

            if (m.getDeliveryRate() > 0) {
                totalDelivery += m.getDeliveryRate();
                activeCount++;
            }
            totalBounce += m.getBounceRate();
        }

        stats.setTotalServers(total);
        stats.setHealthyServers(healthy);
        stats.setWarningServers(warning);
        stats.setCriticalServers(critical);
        stats.setOfflineServers(offline);
        stats.setTotalIps(totalIps);
        stats.setHealthyIps(healthyIps);
        stats.setBlacklistedIps(blacklisted);
        stats.setTotalQueueSize(totalQueue);
        stats.setTotalRblListings(totalRbl);

        if (activeCount > 0) {
            stats.setAvgDeliveryRate(totalDelivery / activeCount);
            stats.setAvgBounceRate(totalBounce / total);
        }

        stats.setLastRefresh(Instant.now());

        if (onStatsUpdated != null) {
            Platform.runLater(() -> onStatsUpdated.accept(stats));
        }
    }

    /**
     * Get metrics for a specific server.
     */
    public Optional<ServerHealthMetrics> getServerMetrics(String serverId) {
        return Optional.ofNullable(metricsMap.get(serverId));
    }

    /**
     * Get all server metrics.
     */
    public ObservableList<ServerHealthMetrics> getAllServerMetrics() {
        return serverMetrics;
    }

    /**
     * Get servers needing attention (warning or critical).
     */
    public List<ServerHealthMetrics> getServersNeedingAttention() {
        return serverMetrics.stream()
                .filter(m -> m.needsAttention() || m.isCritical())
                .toList();
    }

    /**
     * Get critical servers.
     */
    public List<ServerHealthMetrics> getCriticalServers() {
        return serverMetrics.stream()
                .filter(ServerHealthMetrics::isCritical)
                .toList();
    }

    /**
     * Get dashboard statistics.
     */
    public DashboardStats getStats() {
        return stats;
    }

    /**
     * Get servers sorted by health (worst first).
     */
    public List<ServerHealthMetrics> getServersSortedByHealth() {
        List<ServerHealthMetrics> sorted = new ArrayList<>(serverMetrics);
        sorted.sort((a, b) -> {
            // Critical first, then warning, then healthy
            int aScore = a.isCritical() ? 0 : (a.needsAttention() ? 1 : 2);
            int bScore = b.isCritical() ? 0 : (b.needsAttention() ? 1 : 2);
            return Integer.compare(aScore, bScore);
        });
        return sorted;
    }

    /**
     * Check if any server is in critical state.
     */
    public boolean hasAnyCritical() {
        return serverMetrics.stream().anyMatch(ServerHealthMetrics::isCritical);
    }

    /**
     * Get uptime for servers (percentage of servers running).
     */
    public double getUptimePercentage() {
        if (serverMetrics.isEmpty()) return 100.0;
        long running = serverMetrics.stream()
                .filter(m -> m.getInstanceStatus() == Status.RUNNING)
                .count();
        return (running * 100.0) / serverMetrics.size();
    }

    // Callbacks

    public void setOnServerHealthChanged(Consumer<ServerHealthMetrics> callback) {
        this.onServerHealthChanged = callback;
    }

    public void setOnStatsUpdated(Consumer<DashboardStats> callback) {
        this.onStatsUpdated = callback;
    }

    public void setOnCriticalAlert(Runnable callback) {
        this.onCriticalAlert = callback;
    }

    /**
     * Force refresh of all stats.
     */
    public void forceRefresh() {
        recalculateStats();
    }

    /**
     * Clear all metrics.
     */
    public void clear() {
        metricsMap.clear();
        Platform.runLater(serverMetrics::clear);
        recalculateStats();
    }
}
