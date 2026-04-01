package com.agency.mtacontrol.service.dns;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

/**
 * Service for monitoring DNS propagation across multiple global resolvers.
 * Provides real-time tracking of DNS record propagation status.
 */
public class DnsPropagationService {
    private static final Logger logger = LoggerFactory.getLogger(DnsPropagationService.class);

    // Global DNS resolvers with geographic information
    public static final Map<String, ResolverInfo> GLOBAL_RESOLVERS = new LinkedHashMap<>() {{
        // North America
        put("8.8.8.8", new ResolverInfo("Google Public DNS", "United States", "North America"));
        put("8.8.4.4", new ResolverInfo("Google Public DNS (Secondary)", "United States", "North America"));
        put("1.1.1.1", new ResolverInfo("Cloudflare DNS", "United States", "North America"));
        put("1.0.0.1", new ResolverInfo("Cloudflare DNS (Secondary)", "United States", "North America"));
        put("208.67.222.222", new ResolverInfo("OpenDNS", "United States", "North America"));
        put("208.67.220.220", new ResolverInfo("OpenDNS (Secondary)", "United States", "North America"));
        put("9.9.9.9", new ResolverInfo("Quad9", "United States", "North America"));
        put("149.112.112.112", new ResolverInfo("Quad9 (Secondary)", "United States", "North America"));

        // Europe
        put("77.88.8.8", new ResolverInfo("Yandex DNS", "Russia", "Europe"));
        put("77.88.8.1", new ResolverInfo("Yandex DNS (Secondary)", "Russia", "Europe"));
        put("195.46.39.39", new ResolverInfo("SafeDNS", "Germany", "Europe"));
        put("195.46.39.40", new ResolverInfo("SafeDNS (Secondary)", "Germany", "Europe"));

        // Asia Pacific
        put("180.76.76.76", new ResolverInfo("Baidu DNS", "China", "Asia"));
        put("119.29.29.29", new ResolverInfo("DNSPod", "China", "Asia"));
        put("223.5.5.5", new ResolverInfo("AliDNS", "China", "Asia"));
        put("168.95.1.1", new ResolverInfo("HiNet DNS", "Taiwan", "Asia"));

        // Additional Global
        put("4.2.2.1", new ResolverInfo("Level3 DNS", "United States", "North America"));
        put("4.2.2.2", new ResolverInfo("Level3 DNS (Secondary)", "United States", "North America"));
        put("64.6.64.6", new ResolverInfo("Verisign DNS", "United States", "North America"));
        put("64.6.65.6", new ResolverInfo("Verisign DNS (Secondary)", "United States", "North America"));
    }};

    private final DnsVerificationService dnsVerificationService;
    private final ScheduledExecutorService scheduler;
    private final ExecutorService executor;
    private final Map<String, PropagationMonitor> activeMonitors;

    public DnsPropagationService() {
        this.dnsVerificationService = new DnsVerificationService();
        this.scheduler = Executors.newScheduledThreadPool(2);
        this.executor = Executors.newFixedThreadPool(10);
        this.activeMonitors = new ConcurrentHashMap<>();
    }

    public DnsPropagationService(DnsVerificationService dnsVerificationService) {
        this.dnsVerificationService = dnsVerificationService;
        this.scheduler = Executors.newScheduledThreadPool(2);
        this.executor = Executors.newFixedThreadPool(10);
        this.activeMonitors = new ConcurrentHashMap<>();
    }

    /**
     * Check propagation status for a DNS record across all resolvers.
     */
    public PropagationReport checkPropagation(String hostname, DnsVerificationService.RecordType recordType) {
        return checkPropagation(hostname, recordType, null);
    }

    /**
     * Check propagation status with expected value validation.
     */
    public PropagationReport checkPropagation(String hostname, DnsVerificationService.RecordType recordType,
                                               String expectedValue) {
        PropagationReport report = new PropagationReport(hostname, recordType, expectedValue);
        report.setStartTime(LocalDateTime.now());

        List<Future<ResolverResult>> futures = new ArrayList<>();

        for (Map.Entry<String, ResolverInfo> resolver : GLOBAL_RESOLVERS.entrySet()) {
            futures.add(executor.submit(() ->
                    checkResolver(hostname, recordType, expectedValue, resolver.getKey(), resolver.getValue())));
        }

        // Collect results
        for (Future<ResolverResult> future : futures) {
            try {
                ResolverResult result = future.get(10, TimeUnit.SECONDS);
                report.addResult(result);
            } catch (Exception e) {
                logger.debug("Resolver check failed: {}", e.getMessage());
            }
        }

        report.setEndTime(LocalDateTime.now());
        report.calculateStatistics();

        return report;
    }

    /**
     * Check a single resolver.
     */
    private ResolverResult checkResolver(String hostname, DnsVerificationService.RecordType recordType,
                                          String expectedValue, String resolverIp, ResolverInfo resolverInfo) {
        ResolverResult result = new ResolverResult();
        result.setResolverIp(resolverIp);
        result.setResolverInfo(resolverInfo);

        DnsVerificationService.DnsLookupResult lookup = dnsVerificationService.lookup(
                hostname, recordType, resolverInfo.getName(), resolverIp);

        result.setResponseTimeMs(lookup.getResponseTimeMs());
        result.setSuccess(lookup.isSuccess());
        result.setRecords(lookup.getRecords());

        if (lookup.isSuccess()) {
            if (expectedValue != null) {
                boolean found = lookup.getRecords().stream()
                        .anyMatch(r -> normalizeValue(r).contains(normalizeValue(expectedValue)));
                result.setPropagated(found);
            } else {
                result.setPropagated(!lookup.getRecords().isEmpty());
            }
        } else {
            result.setPropagated(false);
            result.setError(lookup.getError());
        }

        return result;
    }

    private String normalizeValue(String value) {
        if (value == null) return "";
        return value.trim().toLowerCase().replaceAll("\\s+", " ");
    }

    /**
     * Start monitoring propagation until fully propagated or timeout.
     */
    public String startMonitoring(String hostname, DnsVerificationService.RecordType recordType,
                                   String expectedValue, Duration timeout, Duration checkInterval,
                                   Consumer<PropagationReport> onUpdate, Consumer<PropagationReport> onComplete) {
        String monitorId = UUID.randomUUID().toString();

        PropagationMonitor monitor = new PropagationMonitor(
                monitorId, hostname, recordType, expectedValue,
                LocalDateTime.now().plus(timeout), checkInterval,
                onUpdate, onComplete);

        activeMonitors.put(monitorId, monitor);

        // Schedule periodic checks
        ScheduledFuture<?> future = scheduler.scheduleAtFixedRate(() -> {
            try {
                PropagationReport report = checkPropagation(hostname, recordType, expectedValue);
                monitor.setLatestReport(report);

                if (onUpdate != null) {
                    onUpdate.accept(report);
                }

                // Check if fully propagated or timed out
                if (report.isFullyPropagated() || LocalDateTime.now().isAfter(monitor.getTimeoutAt())) {
                    stopMonitoring(monitorId);
                    if (onComplete != null) {
                        onComplete.accept(report);
                    }
                }
            } catch (Exception e) {
                logger.error("Monitoring check failed: {}", e.getMessage());
            }
        }, 0, checkInterval.toMillis(), TimeUnit.MILLISECONDS);

        monitor.setScheduledFuture(future);

        logger.info("Started propagation monitoring for {} (ID: {})", hostname, monitorId);
        return monitorId;
    }

    /**
     * Stop monitoring propagation.
     */
    public void stopMonitoring(String monitorId) {
        PropagationMonitor monitor = activeMonitors.remove(monitorId);
        if (monitor != null && monitor.getScheduledFuture() != null) {
            monitor.getScheduledFuture().cancel(false);
            logger.info("Stopped propagation monitoring: {}", monitorId);
        }
    }

    /**
     * Get current monitoring status.
     */
    public Optional<PropagationReport> getMonitoringStatus(String monitorId) {
        PropagationMonitor monitor = activeMonitors.get(monitorId);
        return monitor != null ? Optional.ofNullable(monitor.getLatestReport()) : Optional.empty();
    }

    /**
     * Get all active monitors.
     */
    public Map<String, PropagationMonitor> getActiveMonitors() {
        return new HashMap<>(activeMonitors);
    }

    /**
     * Get resolvers by region.
     */
    public Map<String, List<Map.Entry<String, ResolverInfo>>> getResolversByRegion() {
        Map<String, List<Map.Entry<String, ResolverInfo>>> byRegion = new LinkedHashMap<>();

        for (Map.Entry<String, ResolverInfo> entry : GLOBAL_RESOLVERS.entrySet()) {
            byRegion.computeIfAbsent(entry.getValue().getRegion(), k -> new ArrayList<>())
                    .add(entry);
        }

        return byRegion;
    }

    /**
     * Shutdown the service.
     */
    public void shutdown() {
        // Stop all active monitors
        for (String monitorId : new ArrayList<>(activeMonitors.keySet())) {
            stopMonitoring(monitorId);
        }

        scheduler.shutdown();
        executor.shutdown();
        dnsVerificationService.shutdown();

        try {
            if (!scheduler.awaitTermination(5, TimeUnit.SECONDS)) {
                scheduler.shutdownNow();
            }
            if (!executor.awaitTermination(5, TimeUnit.SECONDS)) {
                executor.shutdownNow();
            }
        } catch (InterruptedException e) {
            scheduler.shutdownNow();
            executor.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }

    // ==================== Data Classes ====================

    public static class ResolverInfo {
        private final String name;
        private final String country;
        private final String region;

        public ResolverInfo(String name, String country, String region) {
            this.name = name;
            this.country = country;
            this.region = region;
        }

        public String getName() { return name; }
        public String getCountry() { return country; }
        public String getRegion() { return region; }
    }

    public static class ResolverResult {
        private String resolverIp;
        private ResolverInfo resolverInfo;
        private boolean success;
        private boolean propagated;
        private List<String> records;
        private long responseTimeMs;
        private String error;

        public String getResolverIp() { return resolverIp; }
        public void setResolverIp(String resolverIp) { this.resolverIp = resolverIp; }
        public ResolverInfo getResolverInfo() { return resolverInfo; }
        public void setResolverInfo(ResolverInfo resolverInfo) { this.resolverInfo = resolverInfo; }
        public boolean isSuccess() { return success; }
        public void setSuccess(boolean success) { this.success = success; }
        public boolean isPropagated() { return propagated; }
        public void setPropagated(boolean propagated) { this.propagated = propagated; }
        public List<String> getRecords() { return records; }
        public void setRecords(List<String> records) { this.records = records; }
        public long getResponseTimeMs() { return responseTimeMs; }
        public void setResponseTimeMs(long responseTimeMs) { this.responseTimeMs = responseTimeMs; }
        public String getError() { return error; }
        public void setError(String error) { this.error = error; }
    }

    public static class PropagationReport {
        private final String hostname;
        private final DnsVerificationService.RecordType recordType;
        private final String expectedValue;
        private LocalDateTime startTime;
        private LocalDateTime endTime;
        private final List<ResolverResult> results = new CopyOnWriteArrayList<>();

        // Statistics
        private int totalResolvers;
        private int propagatedCount;
        private int failedCount;
        private double propagationPercentage;
        private long averageResponseTimeMs;

        public PropagationReport(String hostname, DnsVerificationService.RecordType recordType, String expectedValue) {
            this.hostname = hostname;
            this.recordType = recordType;
            this.expectedValue = expectedValue;
        }

        public void addResult(ResolverResult result) {
            results.add(result);
        }

        public void calculateStatistics() {
            totalResolvers = results.size();
            propagatedCount = (int) results.stream().filter(ResolverResult::isPropagated).count();
            failedCount = (int) results.stream().filter(r -> !r.isSuccess()).count();
            propagationPercentage = totalResolvers > 0 ? (propagatedCount * 100.0 / totalResolvers) : 0;
            averageResponseTimeMs = (long) results.stream()
                    .filter(ResolverResult::isSuccess)
                    .mapToLong(ResolverResult::getResponseTimeMs)
                    .average()
                    .orElse(0);
        }

        public String getHostname() { return hostname; }
        public DnsVerificationService.RecordType getRecordType() { return recordType; }
        public String getExpectedValue() { return expectedValue; }
        public LocalDateTime getStartTime() { return startTime; }
        public void setStartTime(LocalDateTime startTime) { this.startTime = startTime; }
        public LocalDateTime getEndTime() { return endTime; }
        public void setEndTime(LocalDateTime endTime) { this.endTime = endTime; }
        public List<ResolverResult> getResults() { return results; }
        public int getTotalResolvers() { return totalResolvers; }
        public int getPropagatedCount() { return propagatedCount; }
        public int getFailedCount() { return failedCount; }
        public double getPropagationPercentage() { return propagationPercentage; }
        public long getAverageResponseTimeMs() { return averageResponseTimeMs; }

        public boolean isFullyPropagated() {
            return propagatedCount == totalResolvers && failedCount == 0;
        }

        public Duration getDuration() {
            if (startTime != null && endTime != null) {
                return Duration.between(startTime, endTime);
            }
            return Duration.ZERO;
        }

        public List<ResolverResult> getPropagatedResolvers() {
            return results.stream().filter(ResolverResult::isPropagated).toList();
        }

        public List<ResolverResult> getPendingResolvers() {
            return results.stream().filter(r -> r.isSuccess() && !r.isPropagated()).toList();
        }

        public List<ResolverResult> getFailedResolvers() {
            return results.stream().filter(r -> !r.isSuccess()).toList();
        }

        public Map<String, List<ResolverResult>> getResultsByRegion() {
            Map<String, List<ResolverResult>> byRegion = new LinkedHashMap<>();
            for (ResolverResult result : results) {
                String region = result.getResolverInfo() != null ?
                        result.getResolverInfo().getRegion() : "Unknown";
                byRegion.computeIfAbsent(region, k -> new ArrayList<>()).add(result);
            }
            return byRegion;
        }

        public String getStatusSummary() {
            if (isFullyPropagated()) {
                return "Fully Propagated";
            } else if (propagatedCount == 0) {
                return "Not Propagated";
            } else {
                return String.format("Propagating (%.0f%%)", propagationPercentage);
            }
        }
    }

    public static class PropagationMonitor {
        private final String id;
        private final String hostname;
        private final DnsVerificationService.RecordType recordType;
        private final String expectedValue;
        private final LocalDateTime timeoutAt;
        private final Duration checkInterval;
        private final Consumer<PropagationReport> onUpdate;
        private final Consumer<PropagationReport> onComplete;
        private PropagationReport latestReport;
        private ScheduledFuture<?> scheduledFuture;

        public PropagationMonitor(String id, String hostname, DnsVerificationService.RecordType recordType,
                                   String expectedValue, LocalDateTime timeoutAt, Duration checkInterval,
                                   Consumer<PropagationReport> onUpdate, Consumer<PropagationReport> onComplete) {
            this.id = id;
            this.hostname = hostname;
            this.recordType = recordType;
            this.expectedValue = expectedValue;
            this.timeoutAt = timeoutAt;
            this.checkInterval = checkInterval;
            this.onUpdate = onUpdate;
            this.onComplete = onComplete;
        }

        public String getId() { return id; }
        public String getHostname() { return hostname; }
        public DnsVerificationService.RecordType getRecordType() { return recordType; }
        public String getExpectedValue() { return expectedValue; }
        public LocalDateTime getTimeoutAt() { return timeoutAt; }
        public Duration getCheckInterval() { return checkInterval; }
        public PropagationReport getLatestReport() { return latestReport; }
        public void setLatestReport(PropagationReport latestReport) { this.latestReport = latestReport; }
        public ScheduledFuture<?> getScheduledFuture() { return scheduledFuture; }
        public void setScheduledFuture(ScheduledFuture<?> scheduledFuture) { this.scheduledFuture = scheduledFuture; }
    }
}
