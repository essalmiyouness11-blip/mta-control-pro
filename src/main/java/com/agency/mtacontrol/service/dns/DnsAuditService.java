package com.agency.mtacontrol.service.dns;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.agency.mtacontrol.service.db.AuditRepository;
import com.agency.mtacontrol.service.db.DatabaseService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Collectors;

/**
 * Service for tracking and auditing DNS record changes.
 * Provides change history, rollback capability, and export functionality.
 */
public class DnsAuditService {
    private static final Logger logger = LoggerFactory.getLogger(DnsAuditService.class);

    private final ObjectMapper objectMapper;
    private final Path auditDir;
    private final Map<String, List<DnsAuditEntry>> domainHistory;
    private final List<DnsAuditEntry> globalHistory;
    private static final int MAX_HISTORY_PER_DOMAIN = 100;
    private static final int MAX_GLOBAL_HISTORY = 1000;

    /**
     * Create DnsAuditService with default app data directory.
     */
    public DnsAuditService() {
        this(Path.of(System.getProperty("user.home"), ".config", "mta-control-center-preview"));
    }

    public DnsAuditService(Path appDataDir) {
        this.objectMapper = new ObjectMapper()
                .registerModule(new JavaTimeModule())
                .enable(SerializationFeature.INDENT_OUTPUT)
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        this.auditDir = appDataDir.resolve("dns-audit");
        this.domainHistory = new ConcurrentHashMap<>();
        this.globalHistory = new CopyOnWriteArrayList<>();

        initializeAuditDir();
        loadHistory();
    }

    private void initializeAuditDir() {
        try {
            Files.createDirectories(auditDir);
        } catch (IOException e) {
            logger.error("Failed to create audit directory: {}", e.getMessage());
        }
    }

    /**
     * Record a DNS change operation.
     */
    public DnsAuditEntry recordChange(DnsChangeRequest request) {
        DnsAuditEntry entry = new DnsAuditEntry();
        entry.setId(UUID.randomUUID().toString());
        entry.setTimestamp(LocalDateTime.now());
        entry.setDomain(request.getDomain());
        entry.setRecordType(request.getRecordType());
        entry.setRecordName(request.getRecordName());
        entry.setOperation(request.getOperation());
        entry.setOldValue(request.getOldValue());
        entry.setNewValue(request.getNewValue());
        entry.setProvider(request.getProvider());
        entry.setUser(request.getUser());
        entry.setSuccess(request.isSuccess());
        entry.setErrorMessage(request.getErrorMessage());
        entry.setTtl(request.getTtl());
        entry.setMetadata(request.getMetadata());

        // Add to domain history
        domainHistory.computeIfAbsent(request.getDomain(), k -> new CopyOnWriteArrayList<>())
                .add(0, entry); // Add at beginning (most recent first)

        // Trim domain history if needed
        List<DnsAuditEntry> domainList = domainHistory.get(request.getDomain());
        while (domainList.size() > MAX_HISTORY_PER_DOMAIN) {
            domainList.remove(domainList.size() - 1);
        }

        // Add to global history
        globalHistory.add(0, entry);
        while (globalHistory.size() > MAX_GLOBAL_HISTORY) {
            globalHistory.remove(globalHistory.size() - 1);
        }

        // Persist asynchronously to JSON
        persistHistoryAsync();

        // Persist to H2 database
        persistDnsAuditToDatabase(entry);

        logger.info("DNS audit: {} {} record {} on {} - {}",
                request.getOperation(), request.getRecordType(),
                request.getRecordName(), request.getDomain(),
                request.isSuccess() ? "SUCCESS" : "FAILED");

        return entry;
    }

    /**
     * Record a successful DNS change.
     */
    public DnsAuditEntry recordSuccess(String domain, String recordType, String recordName,
                                        DnsOperation operation, String oldValue, String newValue,
                                        String provider, String user) {
        DnsChangeRequest request = new DnsChangeRequest();
        request.setDomain(domain);
        request.setRecordType(recordType);
        request.setRecordName(recordName);
        request.setOperation(operation);
        request.setOldValue(oldValue);
        request.setNewValue(newValue);
        request.setProvider(provider);
        request.setUser(user);
        request.setSuccess(true);
        return recordChange(request);
    }

    /**
     * Record a failed DNS change.
     */
    public DnsAuditEntry recordFailure(String domain, String recordType, String recordName,
                                        DnsOperation operation, String attemptedValue,
                                        String provider, String user, String errorMessage) {
        DnsChangeRequest request = new DnsChangeRequest();
        request.setDomain(domain);
        request.setRecordType(recordType);
        request.setRecordName(recordName);
        request.setOperation(operation);
        request.setNewValue(attemptedValue);
        request.setProvider(provider);
        request.setUser(user);
        request.setSuccess(false);
        request.setErrorMessage(errorMessage);
        return recordChange(request);
    }

    /**
     * Get history for a specific domain.
     */
    public List<DnsAuditEntry> getDomainHistory(String domain) {
        return new ArrayList<>(domainHistory.getOrDefault(domain, Collections.emptyList()));
    }

    /**
     * Get history for a specific domain and record type.
     */
    public List<DnsAuditEntry> getDomainHistory(String domain, String recordType) {
        return getDomainHistory(domain).stream()
                .filter(e -> e.getRecordType().equalsIgnoreCase(recordType))
                .collect(Collectors.toList());
    }

    /**
     * Get history for a specific record.
     */
    public List<DnsAuditEntry> getRecordHistory(String domain, String recordType, String recordName) {
        return getDomainHistory(domain).stream()
                .filter(e -> e.getRecordType().equalsIgnoreCase(recordType)
                        && e.getRecordName().equalsIgnoreCase(recordName))
                .collect(Collectors.toList());
    }

    /**
     * Get global history (all domains).
     */
    public List<DnsAuditEntry> getGlobalHistory() {
        return new ArrayList<>(globalHistory);
    }

    /**
     * Get global history filtered by date range.
     */
    public List<DnsAuditEntry> getGlobalHistory(LocalDateTime from, LocalDateTime to) {
        return globalHistory.stream()
                .filter(e -> !e.getTimestamp().isBefore(from) && !e.getTimestamp().isAfter(to))
                .collect(Collectors.toList());
    }

    /**
     * Get recent changes (last N entries).
     */
    public List<DnsAuditEntry> getRecentChanges(int limit) {
        return globalHistory.stream()
                .limit(limit)
                .collect(Collectors.toList());
    }

    /**
     * Get failed operations.
     */
    public List<DnsAuditEntry> getFailedOperations() {
        return globalHistory.stream()
                .filter(e -> !e.isSuccess())
                .collect(Collectors.toList());
    }

    /**
     * Get changes by user.
     */
    public List<DnsAuditEntry> getChangesByUser(String user) {
        return globalHistory.stream()
                .filter(e -> user.equals(e.getUser()))
                .collect(Collectors.toList());
    }

    /**
     * Get changes by provider.
     */
    public List<DnsAuditEntry> getChangesByProvider(String provider) {
        return globalHistory.stream()
                .filter(e -> provider.equals(e.getProvider()))
                .collect(Collectors.toList());
    }

    /**
     * Get the previous value for a record (for potential rollback).
     */
    public Optional<String> getPreviousValue(String domain, String recordType, String recordName) {
        return getRecordHistory(domain, recordType, recordName).stream()
                .filter(e -> e.getOldValue() != null && e.isSuccess())
                .map(DnsAuditEntry::getOldValue)
                .findFirst();
    }

    /**
     * Get all domains with recorded history.
     */
    public Set<String> getTrackedDomains() {
        return new HashSet<>(domainHistory.keySet());
    }

    /**
     * Get statistics for a domain.
     */
    public DomainStats getDomainStats(String domain) {
        List<DnsAuditEntry> history = getDomainHistory(domain);

        DomainStats stats = new DomainStats(domain);
        stats.setTotalChanges(history.size());
        stats.setSuccessfulChanges((int) history.stream().filter(DnsAuditEntry::isSuccess).count());
        stats.setFailedChanges((int) history.stream().filter(e -> !e.isSuccess()).count());

        // Count by record type
        Map<String, Long> byType = history.stream()
                .collect(Collectors.groupingBy(DnsAuditEntry::getRecordType, Collectors.counting()));
        stats.setChangesByType(byType);

        // Count by operation
        Map<DnsOperation, Long> byOp = history.stream()
                .collect(Collectors.groupingBy(DnsAuditEntry::getOperation, Collectors.counting()));
        stats.setChangesByOperation(byOp);

        // Last change
        if (!history.isEmpty()) {
            stats.setLastChange(history.get(0).getTimestamp());
        }

        return stats;
    }

    /**
     * Export history to CSV.
     */
    public String exportToCSV(List<DnsAuditEntry> entries) {
        StringBuilder csv = new StringBuilder();
        csv.append("Timestamp,Domain,Record Type,Record Name,Operation,Old Value,New Value,Provider,User,Success,Error\n");

        DateTimeFormatter formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

        for (DnsAuditEntry entry : entries) {
            csv.append(entry.getTimestamp().format(formatter)).append(",");
            csv.append(escapeCSV(entry.getDomain())).append(",");
            csv.append(escapeCSV(entry.getRecordType())).append(",");
            csv.append(escapeCSV(entry.getRecordName())).append(",");
            csv.append(entry.getOperation()).append(",");
            csv.append(escapeCSV(entry.getOldValue())).append(",");
            csv.append(escapeCSV(entry.getNewValue())).append(",");
            csv.append(escapeCSV(entry.getProvider())).append(",");
            csv.append(escapeCSV(entry.getUser())).append(",");
            csv.append(entry.isSuccess()).append(",");
            csv.append(escapeCSV(entry.getErrorMessage())).append("\n");
        }

        return csv.toString();
    }

    private String escapeCSV(String value) {
        if (value == null) return "";
        if (value.contains(",") || value.contains("\"") || value.contains("\n")) {
            return "\"" + value.replace("\"", "\"\"") + "\"";
        }
        return value;
    }

    /**
     * Clear history for a domain.
     */
    public void clearDomainHistory(String domain) {
        domainHistory.remove(domain);
        globalHistory.removeIf(e -> domain.equals(e.getDomain()));
        persistHistoryAsync();
        logger.info("Cleared DNS audit history for domain: {}", domain);
    }

    /**
     * Clear all history.
     */
    public void clearAllHistory() {
        domainHistory.clear();
        globalHistory.clear();
        persistHistoryAsync();
        logger.info("Cleared all DNS audit history");
    }

    // ==================== Persistence ====================

    private void persistDnsAuditToDatabase(DnsAuditEntry entry) {
        if (!DatabaseService.getInstance().isInitialized()) return;
        try {
            AuditRepository repo = new AuditRepository();
            AuditRepository.DnsAuditEntry dbEntry = new AuditRepository.DnsAuditEntry();
            dbEntry.timestamp = entry.getTimestamp();
            dbEntry.domain = entry.getDomain();
            dbEntry.recordType = entry.getRecordType();
            dbEntry.recordName = entry.getRecordName();
            dbEntry.operation = entry.getOperation() != null ? entry.getOperation().name() : null;
            dbEntry.oldValue = entry.getOldValue();
            dbEntry.newValue = entry.getNewValue();
            dbEntry.provider = entry.getProvider();
            dbEntry.ttl = entry.getTtl();
            dbEntry.username = entry.getUser();
            dbEntry.success = entry.isSuccess();
            dbEntry.errorMessage = entry.getErrorMessage();
            repo.saveDnsAudit(dbEntry);
        } catch (Exception e) {
            logger.debug("Failed to persist DNS audit to H2: {}", e.getMessage());
        }
    }

    private void persistHistoryAsync() {
        Thread.startVirtualThread(this::persistHistory);
    }

    private void persistHistory() {
        try {
            Path historyFile = auditDir.resolve("dns-audit-history.json");
            objectMapper.writeValue(historyFile.toFile(), globalHistory);
        } catch (IOException e) {
            logger.error("Failed to persist DNS audit history: {}", e.getMessage());
        }
    }

    private void loadHistory() {
        try {
            Path historyFile = auditDir.resolve("dns-audit-history.json");
            // Treat a 0-byte file as "no history yet" — same as missing.
            // An empty file is a normal artifact of a prior crash before the
            // first save flushed; without this guard Jackson throws and the
            // error path logs a misleading "Failed to load" line on startup.
            if (Files.exists(historyFile) && Files.size(historyFile) > 0) {
                List<DnsAuditEntry> loaded = objectMapper.readValue(
                        historyFile.toFile(),
                        new TypeReference<List<DnsAuditEntry>>() {}
                );

                globalHistory.addAll(loaded);

                // Rebuild domain history from global history
                for (DnsAuditEntry entry : loaded) {
                    domainHistory.computeIfAbsent(entry.getDomain(), k -> new CopyOnWriteArrayList<>())
                            .add(entry);
                }

                // Sort domain histories
                for (List<DnsAuditEntry> list : domainHistory.values()) {
                    list.sort((a, b) -> b.getTimestamp().compareTo(a.getTimestamp()));
                }

                logger.info("Loaded {} DNS audit entries", loaded.size());
            }
        } catch (IOException e) {
            logger.error("Failed to load DNS audit history: {}", e.getMessage());
        }
    }

    // ==================== Data Classes ====================

    public enum DnsOperation {
        CREATE, UPDATE, DELETE, VERIFY, BATCH_CREATE, BATCH_DELETE
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class DnsAuditEntry {
        private String id;
        @JsonFormat(pattern = "yyyy-MM-dd'T'HH:mm:ss")
        private LocalDateTime timestamp;
        private String domain;
        private String recordType;
        private String recordName;
        private DnsOperation operation;
        private String oldValue;
        private String newValue;
        private String provider;
        private String user;
        private boolean success;
        private String errorMessage;
        private Integer ttl;
        private Map<String, String> metadata;

        // Getters and setters
        public String getId() { return id; }
        public void setId(String id) { this.id = id; }
        public LocalDateTime getTimestamp() { return timestamp; }
        public void setTimestamp(LocalDateTime timestamp) { this.timestamp = timestamp; }
        public String getDomain() { return domain; }
        public void setDomain(String domain) { this.domain = domain; }
        public String getRecordType() { return recordType; }
        public void setRecordType(String recordType) { this.recordType = recordType; }
        public String getRecordName() { return recordName; }
        public void setRecordName(String recordName) { this.recordName = recordName; }
        public DnsOperation getOperation() { return operation; }
        public void setOperation(DnsOperation operation) { this.operation = operation; }
        public String getOldValue() { return oldValue; }
        public void setOldValue(String oldValue) { this.oldValue = oldValue; }
        public String getNewValue() { return newValue; }
        public void setNewValue(String newValue) { this.newValue = newValue; }
        public String getProvider() { return provider; }
        public void setProvider(String provider) { this.provider = provider; }
        public String getUser() { return user; }
        public void setUser(String user) { this.user = user; }
        public boolean isSuccess() { return success; }
        public void setSuccess(boolean success) { this.success = success; }
        public String getErrorMessage() { return errorMessage; }
        public void setErrorMessage(String errorMessage) { this.errorMessage = errorMessage; }
        public Integer getTtl() { return ttl; }
        public void setTtl(Integer ttl) { this.ttl = ttl; }
        public Map<String, String> getMetadata() { return metadata; }
        public void setMetadata(Map<String, String> metadata) { this.metadata = metadata; }

        public String getDisplayOperation() {
            return operation != null ? operation.name().replace("_", " ") : "";
        }

        public String getDisplayTimestamp() {
            return timestamp != null ?
                    timestamp.format(DateTimeFormatter.ofPattern("MMM dd, yyyy HH:mm:ss")) : "";
        }
    }

    public static class DnsChangeRequest {
        private String domain;
        private String recordType;
        private String recordName;
        private DnsOperation operation;
        private String oldValue;
        private String newValue;
        private String provider;
        private String user;
        private boolean success;
        private String errorMessage;
        private Integer ttl;
        private Map<String, String> metadata;

        // Getters and setters
        public String getDomain() { return domain; }
        public void setDomain(String domain) { this.domain = domain; }
        public String getRecordType() { return recordType; }
        public void setRecordType(String recordType) { this.recordType = recordType; }
        public String getRecordName() { return recordName; }
        public void setRecordName(String recordName) { this.recordName = recordName; }
        public DnsOperation getOperation() { return operation; }
        public void setOperation(DnsOperation operation) { this.operation = operation; }
        public String getOldValue() { return oldValue; }
        public void setOldValue(String oldValue) { this.oldValue = oldValue; }
        public String getNewValue() { return newValue; }
        public void setNewValue(String newValue) { this.newValue = newValue; }
        public String getProvider() { return provider; }
        public void setProvider(String provider) { this.provider = provider; }
        public String getUser() { return user; }
        public void setUser(String user) { this.user = user; }
        public boolean isSuccess() { return success; }
        public void setSuccess(boolean success) { this.success = success; }
        public String getErrorMessage() { return errorMessage; }
        public void setErrorMessage(String errorMessage) { this.errorMessage = errorMessage; }
        public Integer getTtl() { return ttl; }
        public void setTtl(Integer ttl) { this.ttl = ttl; }
        public Map<String, String> getMetadata() { return metadata; }
        public void setMetadata(Map<String, String> metadata) { this.metadata = metadata; }
    }

    public static class DomainStats {
        private final String domain;
        private int totalChanges;
        private int successfulChanges;
        private int failedChanges;
        private Map<String, Long> changesByType;
        private Map<DnsOperation, Long> changesByOperation;
        private LocalDateTime lastChange;

        public DomainStats(String domain) { this.domain = domain; }

        public String getDomain() { return domain; }
        public int getTotalChanges() { return totalChanges; }
        public void setTotalChanges(int totalChanges) { this.totalChanges = totalChanges; }
        public int getSuccessfulChanges() { return successfulChanges; }
        public void setSuccessfulChanges(int successfulChanges) { this.successfulChanges = successfulChanges; }
        public int getFailedChanges() { return failedChanges; }
        public void setFailedChanges(int failedChanges) { this.failedChanges = failedChanges; }
        public Map<String, Long> getChangesByType() { return changesByType; }
        public void setChangesByType(Map<String, Long> changesByType) { this.changesByType = changesByType; }
        public Map<DnsOperation, Long> getChangesByOperation() { return changesByOperation; }
        public void setChangesByOperation(Map<DnsOperation, Long> changesByOperation) { this.changesByOperation = changesByOperation; }
        public LocalDateTime getLastChange() { return lastChange; }
        public void setLastChange(LocalDateTime lastChange) { this.lastChange = lastChange; }

        public double getSuccessRate() {
            return totalChanges > 0 ? (successfulChanges * 100.0 / totalChanges) : 0;
        }
    }
}
