package com.agency.mtacontrol.service;

import com.agency.mtacontrol.service.OperationManager.Operation;
import com.agency.mtacontrol.service.OperationManager.OperationType;
import com.agency.mtacontrol.service.OperationManager.OperationStatus;
import com.agency.mtacontrol.service.db.DatabaseService;
import com.agency.mtacontrol.service.db.OperationRepository;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Service for persisting operation history to disk.
 * Stores completed, failed, and cancelled operations for later review.
 */
public class OperationHistoryService {

    private static final Logger log = LoggerFactory.getLogger(OperationHistoryService.class);
    private static final String HISTORY_FILE = "operation_history.json";
    private static final int MAX_HISTORY_ENTRIES = 100;
    private static final DateTimeFormatter DATETIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private static OperationHistoryService instance;
    private final ObjectMapper objectMapper;
    private final Path historyFilePath;
    private List<OperationHistoryEntry> history = new ArrayList<>();

    private OperationHistoryService() {
        this.objectMapper = new ObjectMapper();
        this.objectMapper.registerModule(new JavaTimeModule());
        this.objectMapper.enable(SerializationFeature.INDENT_OUTPUT);
        this.objectMapper.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

        // Store in user's home directory under .mta-control-center-preview
        Path configDir = Path.of(System.getProperty("user.home"), ".mta-control-center-preview");
        try {
            Files.createDirectories(configDir);
        } catch (IOException e) {
            log.error("Failed to create config directory", e);
        }
        this.historyFilePath = configDir.resolve(HISTORY_FILE);

        loadHistory();
        setupOperationListeners();
    }

    public static synchronized OperationHistoryService getInstance() {
        if (instance == null) {
            instance = new OperationHistoryService();
        }
        return instance;
    }

    /**
     * Load history from disk.
     */
    private void loadHistory() {
        File file = historyFilePath.toFile();
        if (file.exists()) {
            try {
                history = objectMapper.readValue(file, new TypeReference<List<OperationHistoryEntry>>() {});
                log.info("Loaded {} operation history entries", history.size());
            } catch (IOException e) {
                log.error("Failed to load operation history", e);
                history = new ArrayList<>();
            }
        }
    }

    /**
     * Save history to disk.
     */
    private synchronized void saveHistory() {
        try {
            // Prune old entries
            while (history.size() > MAX_HISTORY_ENTRIES) {
                history.remove(0);
            }
            objectMapper.writeValue(historyFilePath.toFile(), history);
        } catch (IOException e) {
            log.error("Failed to save operation history", e);
        }
    }

    /**
     * Setup listeners for operation completion events.
     */
    private void setupOperationListeners() {
        OperationManager manager = OperationManager.getInstance();

        manager.setOnOperationComplete(this::addToHistory);
        manager.setOnOperationFailed(this::addToHistory);
        manager.setOnOperationCancelled(this::addToHistory);
    }

    /**
     * Add a completed operation to history.
     */
    public void addToHistory(Operation operation) {
        OperationHistoryEntry entry = new OperationHistoryEntry();
        entry.id = operation.getId();
        entry.name = operation.getName();
        entry.type = operation.getType().name();
        entry.typeDisplayName = operation.getType().getDisplayName();
        entry.status = operation.getStatus().name();
        entry.statusDisplayName = operation.getStatus().getDisplayName();
        entry.startTime = operation.getStartTime();
        entry.endTime = operation.getEndTime();
        entry.duration = operation.getDuration();
        entry.message = operation.getMessage();
        entry.errorCount = operation.getErrorCount();
        entry.errors = operation.getErrors();
        entry.logs = operation.getLogs();
        entry.progress = operation.getProgress();
        entry.ownerUsername = operation.getUsername();

        history.add(entry);
        saveHistory();

        // Persist to H2 database
        persistToDatabase(operation);

        log.debug("Added operation to history: {} ({})", operation.getName(), operation.getStatus());
    }

    /**
     * Get all history entries (unfiltered — admin / audit views only).
     * Per-user UI should call {@link #getHistoryForCurrentUser()} instead.
     */
    public List<OperationHistoryEntry> getHistory() {
        return new ArrayList<>(history);
    }

    /**
     * Entries visible to the currently logged-in user. Admins see everything;
     * other roles see only entries they own (or legacy/unstamped entries).
     */
    public List<OperationHistoryEntry> getHistoryForCurrentUser() {
        return history.stream().filter(this::isVisibleToCurrentUser).collect(Collectors.toList());
    }

    private boolean isVisibleToCurrentUser(OperationHistoryEntry e) {
        if (e == null) return false;
        com.agency.mtacontrol.security.UserSession session;
        try { session = com.agency.mtacontrol.security.UserSession.getInstance(); } catch (Exception ex) { return true; }
        String currentUser = session.getUsername();
        if (currentUser == null || currentUser.isEmpty()) return true;
        com.agency.mtacontrol.security.Role r = session.getRole();
        if (r == com.agency.mtacontrol.security.Role.SUPER_ADMIN || r == com.agency.mtacontrol.security.Role.ADMIN) return true;
        if (e.ownerUsername == null || e.ownerUsername.isEmpty()) return true;
        return e.ownerUsername.equals(currentUser);
    }

    /**
     * Get history entries filtered by status.
     */
    public List<OperationHistoryEntry> getHistoryByStatus(OperationStatus status) {
        return history.stream()
                .filter(e -> e.status.equals(status.name()))
                .collect(Collectors.toList());
    }

    /**
     * Get history entries filtered by type.
     */
    public List<OperationHistoryEntry> getHistoryByType(OperationType type) {
        return history.stream()
                .filter(e -> e.type.equals(type.name()))
                .collect(Collectors.toList());
    }

    /**
     * Get recent history (last N entries).
     */
    public List<OperationHistoryEntry> getRecentHistory(int count) {
        int start = Math.max(0, history.size() - count);
        return new ArrayList<>(history.subList(start, history.size()));
    }

    /**
     * Get history entries from today.
     */
    public List<OperationHistoryEntry> getTodayHistory() {
        LocalDateTime startOfDay = LocalDateTime.now().toLocalDate().atStartOfDay();
        return history.stream()
                .filter(e -> e.startTime != null && e.startTime.isAfter(startOfDay))
                .collect(Collectors.toList());
    }

    /**
     * Clear all history.
     */
    /**
     * Persist operation to H2 database for long-term queryable storage.
     */
    private void persistToDatabase(Operation operation) {
        if (!DatabaseService.getInstance().isInitialized()) return;

        try {
            OperationRepository repo = new OperationRepository();
            OperationRepository.OperationRecord record = new OperationRepository.OperationRecord();
            record.id = operation.getId();
            record.name = operation.getName();
            record.type = operation.getType().name();
            record.status = operation.getStatus().name();
            record.startTime = operation.getStartTime();
            record.endTime = operation.getEndTime();
            record.durationMs = operation.getDuration() != null ?
                    java.time.Duration.between(operation.getStartTime(), operation.getEndTime()).toMillis() : 0;
            record.message = operation.getMessage();
            record.itemCount = 0;
            record.successCount = 0;
            record.errorCount = operation.getErrorCount();
            // App user (for per-user filtering / admin "by user" queries)
            record.username = operation.getUsername();
            // AWS account/role context (separate audit dimension)
            if (operation.getAccountName() != null) {
                record.accountContext = operation.getAccountName()
                    + (operation.getRoleName() != null ? " / " + operation.getRoleName() : "");
            }

            repo.save(record);

            // Save errors
            if (operation.getErrors() != null) {
                for (String error : operation.getErrors()) {
                    repo.addError(record.id, error);
                }
            }
        } catch (Exception e) {
            log.debug("Failed to persist operation to H2: {}", e.getMessage());
        }
    }

    public void clearHistory() {
        history.clear();
        saveHistory();
        log.info("Operation history cleared");
    }

    /**
     * Delete a specific history entry.
     */
    public void deleteEntry(String id) {
        history.removeIf(e -> e.id.equals(id));
        saveHistory();
    }

    /**
     * Get statistics summary.
     */
    public HistoryStats getStats() {
        HistoryStats stats = new HistoryStats();
        stats.totalOperations = history.size();
        stats.completedCount = (int) history.stream().filter(e -> "COMPLETED".equals(e.status)).count();
        stats.failedCount = (int) history.stream().filter(e -> "FAILED".equals(e.status)).count();
        stats.cancelledCount = (int) history.stream().filter(e -> "CANCELLED".equals(e.status)).count();

        // Today's stats
        LocalDateTime startOfDay = LocalDateTime.now().toLocalDate().atStartOfDay();
        stats.todayCount = (int) history.stream()
                .filter(e -> e.startTime != null && e.startTime.isAfter(startOfDay))
                .count();

        return stats;
    }

    /**
     * History entry data class for JSON serialization.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class OperationHistoryEntry {
        public String id;
        public String name;
        public String type;
        public String typeDisplayName;
        public String status;
        public String statusDisplayName;
        public LocalDateTime startTime;
        public LocalDateTime endTime;
        public String duration;
        public String message;
        public int errorCount;
        public List<String> errors = new ArrayList<>();
        public List<String> logs = new ArrayList<>();
        public double progress;
        public String ownerUsername;

        public String getStartTimeFormatted() {
            return startTime != null ? startTime.format(DATETIME_FORMAT) : "";
        }

        public String getEndTimeFormatted() {
            return endTime != null ? endTime.format(DATETIME_FORMAT) : "";
        }

        public boolean isSuccess() {
            return "COMPLETED".equals(status);
        }

        public boolean isFailed() {
            return "FAILED".equals(status);
        }

        public boolean isCancelled() {
            return "CANCELLED".equals(status);
        }
    }

    /**
     * Statistics summary.
     */
    public static class HistoryStats {
        public int totalOperations;
        public int completedCount;
        public int failedCount;
        public int cancelledCount;
        public int todayCount;

        public double getSuccessRate() {
            if (totalOperations == 0) return 0;
            return (completedCount * 100.0) / totalOperations;
        }
    }
}
