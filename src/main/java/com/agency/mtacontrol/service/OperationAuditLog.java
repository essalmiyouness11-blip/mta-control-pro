package com.agency.mtacontrol.service;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.*;
import java.nio.file.*;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.*;
import java.util.stream.Collectors;

/**
 * Persistent audit log for all operations performed in the application.
 * Logs operations with timestamps, user, targets, and results.
 */
public class OperationAuditLog {

    private static final Logger log = LoggerFactory.getLogger(OperationAuditLog.class);
    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter DATETIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private static OperationAuditLog instance;

    private final ObjectMapper objectMapper;
    private final Path auditDir;
    private final ExecutorService writeExecutor;
    private final BlockingQueue<AuditEntry> writeQueue;
    private volatile boolean running = true;

    /**
     * Represents a single audit log entry.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class AuditEntry {
        private String id;
        private LocalDateTime timestamp;
        private String username;
        private String operationType;
        private String operationName;
        private String status; // SUCCESS, FAILURE, CANCELLED
        private long durationMs;
        private List<String> targetServers;
        private List<String> targetIps;
        private Map<String, Object> parameters;
        private String result;
        private List<String> errors;
        private String ipAddress; // User's IP if available

        public AuditEntry() {
            this.id = UUID.randomUUID().toString();
            this.timestamp = LocalDateTime.now();
            this.parameters = new HashMap<>();
            this.errors = new ArrayList<>();
        }

        // Builder pattern
        public static AuditEntry create() {
            return new AuditEntry();
        }

        public AuditEntry withUsername(String username) {
            this.username = username;
            return this;
        }

        public AuditEntry withOperationType(String type) {
            this.operationType = type;
            return this;
        }

        public AuditEntry withOperationName(String name) {
            this.operationName = name;
            return this;
        }

        public AuditEntry withStatus(String status) {
            this.status = status;
            return this;
        }

        public AuditEntry withDuration(long ms) {
            this.durationMs = ms;
            return this;
        }

        public AuditEntry withTargetServers(List<String> servers) {
            this.targetServers = servers;
            return this;
        }

        public AuditEntry withTargetIps(List<String> ips) {
            this.targetIps = ips;
            return this;
        }

        public AuditEntry withParameters(Map<String, Object> params) {
            this.parameters = params != null ? new HashMap<>(params) : new HashMap<>();
            return this;
        }

        public AuditEntry withResult(String result) {
            this.result = result;
            return this;
        }

        public AuditEntry withErrors(List<String> errors) {
            this.errors = errors != null ? new ArrayList<>(errors) : new ArrayList<>();
            return this;
        }

        public AuditEntry addError(String error) {
            if (this.errors == null) this.errors = new ArrayList<>();
            this.errors.add(error);
            return this;
        }

        // Getters and setters
        public String getId() { return id; }
        public void setId(String id) { this.id = id; }

        public LocalDateTime getTimestamp() { return timestamp; }
        public void setTimestamp(LocalDateTime timestamp) { this.timestamp = timestamp; }
        public String getTimestampFormatted() { return timestamp.format(DATETIME_FORMAT); }

        public String getUsername() { return username; }
        public void setUsername(String username) { this.username = username; }

        public String getOperationType() { return operationType; }
        public void setOperationType(String operationType) { this.operationType = operationType; }

        public String getOperationName() { return operationName; }
        public void setOperationName(String operationName) { this.operationName = operationName; }

        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }

        public long getDurationMs() { return durationMs; }
        public void setDurationMs(long durationMs) { this.durationMs = durationMs; }

        public String getDurationFormatted() {
            if (durationMs < 1000) return durationMs + "ms";
            if (durationMs < 60000) return String.format("%.1fs", durationMs / 1000.0);
            return String.format("%.1fm", durationMs / 60000.0);
        }

        public List<String> getTargetServers() { return targetServers; }
        public void setTargetServers(List<String> targetServers) { this.targetServers = targetServers; }

        public List<String> getTargetIps() { return targetIps; }
        public void setTargetIps(List<String> targetIps) { this.targetIps = targetIps; }

        public Map<String, Object> getParameters() { return parameters; }
        public void setParameters(Map<String, Object> parameters) { this.parameters = parameters; }

        public String getResult() { return result; }
        public void setResult(String result) { this.result = result; }

        public List<String> getErrors() { return errors; }
        public void setErrors(List<String> errors) { this.errors = errors; }

        public String getIpAddress() { return ipAddress; }
        public void setIpAddress(String ipAddress) { this.ipAddress = ipAddress; }

        public boolean isSuccess() { return "SUCCESS".equals(status); }
        public boolean isFailure() { return "FAILURE".equals(status); }
    }

    /**
     * Container for daily log file.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    private static class DailyLog {
        public String date;
        public List<AuditEntry> entries = new ArrayList<>();
    }

    /**
     * Query parameters for searching logs.
     */
    public static class AuditQuery {
        private LocalDate startDate;
        private LocalDate endDate;
        private String username;
        private String operationType;
        private String status;
        private String searchText;
        /** Exact or substring match against any entry in targetServers / targetIps. */
        private String resource;
        private int limit = 100;
        private int offset = 0;

        public static AuditQuery builder() { return new AuditQuery(); }

        public AuditQuery startDate(LocalDate date) { this.startDate = date; return this; }
        public AuditQuery endDate(LocalDate date) { this.endDate = date; return this; }
        public AuditQuery username(String username) { this.username = username; return this; }
        public AuditQuery operationType(String type) { this.operationType = type; return this; }
        public AuditQuery status(String status) { this.status = status; return this; }
        public AuditQuery searchText(String text) { this.searchText = text; return this; }
        public AuditQuery resource(String resource) { this.resource = resource; return this; }
        public AuditQuery limit(int limit) { this.limit = limit; return this; }
        public AuditQuery offset(int offset) { this.offset = offset; return this; }

        public LocalDate getStartDate() { return startDate; }
        public LocalDate getEndDate() { return endDate; }
        public String getUsername() { return username; }
        public String getOperationType() { return operationType; }
        public String getStatus() { return status; }
        public String getSearchText() { return searchText; }
        public String getResource() { return resource; }
        public int getLimit() { return limit; }
        public int getOffset() { return offset; }
    }

    /**
     * Result of an audit query.
     */
    public static class AuditQueryResult {
        public List<AuditEntry> entries;
        public int totalCount;
        public int returnedCount;
        public boolean hasMore;

        public AuditQueryResult(List<AuditEntry> entries, int totalCount) {
            this.entries = entries;
            this.returnedCount = entries.size();
            this.totalCount = totalCount;
            this.hasMore = totalCount > entries.size();
        }
    }

    private OperationAuditLog() {
        this.objectMapper = new ObjectMapper();
        this.objectMapper.registerModule(new JavaTimeModule());
        this.objectMapper.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        this.objectMapper.enable(SerializationFeature.INDENT_OUTPUT);

        // Audit logs directory
        String userHome = System.getProperty("user.home");
        this.auditDir = Paths.get(userHome, ".mta-control-center-preview", "audit-logs");
        try {
            Files.createDirectories(auditDir);
        } catch (IOException e) {
            log.error("Failed to create audit directory: {}", e.getMessage());
        }

        // Async write queue with bounded capacity to prevent OOM
        this.writeQueue = new LinkedBlockingQueue<>(10_000);
        this.writeExecutor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r);
            t.setDaemon(true);
            t.setName("AuditLog-Writer");
            return t;
        });

        startWriteProcessor();
    }

    public static synchronized OperationAuditLog getInstance() {
        if (instance == null) {
            instance = new OperationAuditLog();
        }
        return instance;
    }

    /**
     * Log an operation from OperationManager.
     */
    public void log(OperationManager.Operation operation) {
        String username = getCurrentUsername();

        AuditEntry entry = AuditEntry.create()
                .withUsername(username)
                .withOperationType(operation.getType().getDisplayName())
                .withOperationName(operation.getName())
                .withStatus(operation.isFailed() ? "FAILURE" :
                           operation.isCancelled() ? "CANCELLED" : "SUCCESS")
                .withResult(operation.getMessage())
                .withErrors(operation.getErrors());

        // Calculate duration
        if (operation.getStartTime() != null && operation.getEndTime() != null) {
            entry.withDuration(java.time.Duration.between(
                    operation.getStartTime(), operation.getEndTime()).toMillis());
        }

        writeQueue.offer(entry);
        log.debug("Queued audit entry: {} - {}", operation.getName(), entry.getStatus());
    }

    /**
     * Log an operation with full details.
     */
    public void log(String operationType, String operationName, String status,
                    long durationMs, List<String> servers, List<String> ips,
                    Map<String, Object> params, String result, List<String> errors) {
        AuditEntry entry = AuditEntry.create()
                .withUsername(getCurrentUsername())
                .withOperationType(operationType)
                .withOperationName(operationName)
                .withStatus(status)
                .withDuration(durationMs)
                .withTargetServers(servers)
                .withTargetIps(ips)
                .withParameters(params)
                .withResult(result)
                .withErrors(errors);

        writeQueue.offer(entry);
    }

    /**
     * Log a simple success operation.
     */
    public void logSuccess(String operationType, String operationName, String result) {
        log(operationType, operationName, "SUCCESS", 0, null, null, null, result, null);
    }

    /**
     * Log a simple failure operation.
     */
    public void logFailure(String operationType, String operationName, String error) {
        log(operationType, operationName, "FAILURE", 0, null, null, null, null, List.of(error));
    }

    /**
     * Query audit logs.
     */
    public AuditQueryResult query(AuditQuery query) {
        List<AuditEntry> allEntries = new ArrayList<>();

        // Determine date range
        LocalDate start = query.getStartDate() != null ? query.getStartDate() : LocalDate.now().minusDays(30);
        LocalDate end = query.getEndDate() != null ? query.getEndDate() : LocalDate.now();

        // Load entries from date range
        for (LocalDate date = start; !date.isAfter(end); date = date.plusDays(1)) {
            allEntries.addAll(loadDayEntries(date));
        }

        // Apply filters
        List<AuditEntry> filtered = allEntries.stream()
                .filter(e -> query.getUsername() == null ||
                        (e.getUsername() != null && e.getUsername().contains(query.getUsername())))
                .filter(e -> query.getOperationType() == null ||
                        (e.getOperationType() != null && e.getOperationType().equals(query.getOperationType())))
                .filter(e -> query.getStatus() == null ||
                        (e.getStatus() != null && e.getStatus().equals(query.getStatus())))
                .filter(e -> query.getSearchText() == null || matchesSearch(e, query.getSearchText()))
                .filter(e -> query.getResource() == null || matchesResource(e, query.getResource()))
                .sorted(Comparator.comparing(AuditEntry::getTimestamp).reversed())
                .collect(Collectors.toList());

        int totalCount = filtered.size();

        // Apply pagination
        List<AuditEntry> paged = filtered.stream()
                .skip(query.getOffset())
                .limit(query.getLimit())
                .collect(Collectors.toList());

        return new AuditQueryResult(paged, totalCount);
    }

    /**
     * Get entries for today.
     */
    public List<AuditEntry> getTodayEntries() {
        return loadDayEntries(LocalDate.now());
    }

    /**
     * Get recent entries (most recent first), limited to count.
     */
    public List<AuditEntry> getRecentEntries(int count) {
        List<AuditEntry> entries = getTodayEntries();
        // Sort by timestamp descending (most recent first)
        entries.sort((a, b) -> {
            if (a.getTimestamp() == null) return 1;
            if (b.getTimestamp() == null) return -1;
            return b.getTimestamp().compareTo(a.getTimestamp());
        });
        // Return up to count entries
        if (entries.size() > count) {
            return entries.subList(0, count);
        }
        return entries;
    }

    /**
     * Get statistics for a date range.
     */
    public Map<String, Object> getStatistics(LocalDate start, LocalDate end) {
        Map<String, Object> stats = new HashMap<>();

        List<AuditEntry> entries = new ArrayList<>();
        for (LocalDate date = start; !date.isAfter(end); date = date.plusDays(1)) {
            entries.addAll(loadDayEntries(date));
        }

        stats.put("totalOperations", entries.size());
        stats.put("successCount", entries.stream().filter(AuditEntry::isSuccess).count());
        stats.put("failureCount", entries.stream().filter(AuditEntry::isFailure).count());

        // By operation type
        Map<String, Long> byType = entries.stream()
                .filter(e -> e.getOperationType() != null)
                .collect(Collectors.groupingBy(AuditEntry::getOperationType, Collectors.counting()));
        stats.put("byOperationType", byType);

        // By user
        Map<String, Long> byUser = entries.stream()
                .filter(e -> e.getUsername() != null)
                .collect(Collectors.groupingBy(AuditEntry::getUsername, Collectors.counting()));
        stats.put("byUser", byUser);

        // Average duration
        double avgDuration = entries.stream()
                .mapToLong(AuditEntry::getDurationMs)
                .average()
                .orElse(0);
        stats.put("averageDurationMs", avgDuration);

        return stats;
    }

    /**
     * Export logs to CSV.
     */
    public void exportToCsv(File file, AuditQuery query) throws IOException {
        AuditQueryResult result = query(query);

        try (PrintWriter writer = new PrintWriter(new FileWriter(file))) {
            // Header
            writer.println("Timestamp,Username,Operation Type,Operation Name,Status,Duration,Result,Errors");

            // Data
            for (AuditEntry entry : result.entries) {
                writer.printf("\"%s\",\"%s\",\"%s\",\"%s\",\"%s\",\"%s\",\"%s\",\"%s\"%n",
                        entry.getTimestampFormatted(),
                        entry.getUsername() != null ? entry.getUsername() : "",
                        entry.getOperationType() != null ? entry.getOperationType() : "",
                        entry.getOperationName() != null ? entry.getOperationName() : "",
                        entry.getStatus() != null ? entry.getStatus() : "",
                        entry.getDurationFormatted(),
                        entry.getResult() != null ? entry.getResult().replace("\"", "\"\"") : "",
                        entry.getErrors() != null ? String.join("; ", entry.getErrors()).replace("\"", "\"\"") : "");
            }
        }
        log.info("Exported {} audit entries to {}", result.entries.size(), file.getName());
    }

    /**
     * Clean up old logs.
     */
    public int cleanupOldLogs(int daysToKeep) {
        LocalDate cutoff = LocalDate.now().minusDays(daysToKeep);
        int deleted = 0;

        try (DirectoryStream<Path> stream = Files.newDirectoryStream(auditDir, "*.json")) {
            for (Path path : stream) {
                String filename = path.getFileName().toString();
                try {
                    LocalDate fileDate = LocalDate.parse(filename.replace(".json", ""), DATE_FORMAT);
                    if (fileDate.isBefore(cutoff)) {
                        Files.delete(path);
                        deleted++;
                    }
                } catch (Exception e) {
                    // Skip files that don't match pattern
                }
            }
        } catch (IOException e) {
            log.error("Error cleaning up old logs: {}", e.getMessage());
        }

        log.info("Cleaned up {} old audit log files", deleted);
        return deleted;
    }

    private void startWriteProcessor() {
        writeExecutor.submit(() -> {
            while (running) {
                try {
                    AuditEntry entry = writeQueue.poll(1, TimeUnit.SECONDS);
                    if (entry != null) {
                        writeEntry(entry);
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        });
    }

    private void writeEntry(AuditEntry entry) {
        LocalDate date = entry.getTimestamp().toLocalDate();
        Path logFile = auditDir.resolve(date.format(DATE_FORMAT) + ".json");

        try {
            DailyLog dailyLog;
            if (Files.exists(logFile)) {
                dailyLog = objectMapper.readValue(logFile.toFile(), DailyLog.class);
            } else {
                dailyLog = new DailyLog();
                dailyLog.date = date.format(DATE_FORMAT);
            }

            dailyLog.entries.add(entry);
            objectMapper.writeValue(logFile.toFile(), dailyLog);

        } catch (IOException e) {
            log.error("Failed to write audit entry: {}", e.getMessage());
        }
    }

    private List<AuditEntry> loadDayEntries(LocalDate date) {
        Path logFile = auditDir.resolve(date.format(DATE_FORMAT) + ".json");
        if (!Files.exists(logFile)) {
            return new ArrayList<>();
        }

        try {
            DailyLog dailyLog = objectMapper.readValue(logFile.toFile(), DailyLog.class);
            return dailyLog.entries != null ? dailyLog.entries : new ArrayList<>();
        } catch (IOException e) {
            log.error("Failed to load audit entries for {}: {}", date, e.getMessage());
            return new ArrayList<>();
        }
    }

    private boolean matchesSearch(AuditEntry entry, String searchText) {
        String lower = searchText.toLowerCase();
        return (entry.getOperationName() != null && entry.getOperationName().toLowerCase().contains(lower)) ||
               (entry.getOperationType() != null && entry.getOperationType().toLowerCase().contains(lower)) ||
               (entry.getResult() != null && entry.getResult().toLowerCase().contains(lower)) ||
               (entry.getUsername() != null && entry.getUsername().toLowerCase().contains(lower)) ||
               matchesResource(entry, lower);
    }

    /** Case-insensitive substring match against any targetServer or targetIp entry. */
    private boolean matchesResource(AuditEntry entry, String resource) {
        if (resource == null || resource.isBlank()) return true;
        String needle = resource.toLowerCase();
        if (entry.getTargetServers() != null) {
            for (String s : entry.getTargetServers()) {
                if (s != null && s.toLowerCase().contains(needle)) return true;
            }
        }
        if (entry.getTargetIps() != null) {
            for (String s : entry.getTargetIps()) {
                if (s != null && s.toLowerCase().contains(needle)) return true;
            }
        }
        return false;
    }

    /**
     * Return all audit entries that mention the given resource (IP, allocation ID,
     * server ID, etc.) across the last {@code daysBack} days, newest first.
     */
    public List<AuditEntry> getEntriesForResource(String resource, int daysBack) {
        if (resource == null || resource.isBlank()) return List.of();
        AuditQueryResult r = query(AuditQuery.builder()
                .startDate(LocalDate.now().minusDays(Math.max(0, daysBack)))
                .endDate(LocalDate.now())
                .resource(resource)
                .limit(1000));
        return r.entries;
    }

    private volatile String currentUsername = null;

    /**
     * Set the current username for audit logging.
     * Should be called when user logs in.
     * Thread-safe: volatile ensures visibility across threads.
     */
    public void setCurrentUsername(String username) {
        this.currentUsername = username;
    }

    private String getCurrentUsername() {
        // Read volatile field once to avoid TOCTOU race
        String username = this.currentUsername;
        if (username != null) {
            return username;
        }
        return System.getProperty("user.name", "unknown");
    }

    public void shutdown() {
        running = false;
        writeExecutor.shutdown();
        try {
            // Drain remaining entries
            while (!writeQueue.isEmpty()) {
                AuditEntry entry = writeQueue.poll();
                if (entry != null) writeEntry(entry);
            }
            writeExecutor.awaitTermination(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            writeExecutor.shutdownNow();
        }
    }
}
