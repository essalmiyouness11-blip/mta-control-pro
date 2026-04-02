package com.agency.mtacontrol.security;

import com.agency.mtacontrol.service.db.AuditRepository;
import com.agency.mtacontrol.service.db.DatabaseService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;

/**
 * Persistent audit logger for security events.
 * Writes audit entries to a rotating log file in JSON format.
 *
 * Features:
 * - Asynchronous logging (non-blocking)
 * - Daily log rotation
 * - JSON format for easy parsing
 * - Automatic cleanup of old logs
 */
public class AuditLogger {

    private static final Logger log = LoggerFactory.getLogger(AuditLogger.class);

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .enable(SerializationFeature.INDENT_OUTPUT);

    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final int MAX_LOG_DAYS = 30;

    private static AuditLogger instance;

    private final Path logDirectory;
    private final BlockingQueue<AuditEntry> logQueue;
    private final Thread writerThread;
    private volatile boolean running = true;

    private Path currentLogFile;
    private String currentLogDate;
    private BufferedWriter writer;

    private AuditLogger(Path dataDirectory) {
        this.logDirectory = dataDirectory.resolve("audit");
        this.logQueue = new LinkedBlockingQueue<>();

        // Create log directory
        try {
            Files.createDirectories(logDirectory);
        } catch (IOException e) {
            log.error("Failed to create audit log directory", e);
        }

        // Start async writer thread
        this.writerThread = new Thread(this::writerLoop, "AuditLogger");
        this.writerThread.setDaemon(true);
        this.writerThread.start();

        // Clean up old logs
        cleanupOldLogs();

        log.info("Audit logger initialized. Log directory: {}", logDirectory);
    }

    /**
     * Get singleton instance with specified data directory.
     */
    public static synchronized AuditLogger getInstance(Path dataDirectory) {
        if (instance == null) {
            instance = new AuditLogger(dataDirectory);
        }
        return instance;
    }

    /**
     * Get existing singleton instance.
     * @throws IllegalStateException if not initialized
     */
    public static synchronized AuditLogger getInstance() {
        if (instance == null) {
            throw new IllegalStateException("AuditLogger not initialized. Call getInstance(Path) first.");
        }
        return instance;
    }

    /**
     * Log an audit entry.
     */
    public void log(UserSession.AuditAction action, String details) {
        log(action, details, null);
    }

    /**
     * Log an audit entry with additional context.
     */
    public void log(UserSession.AuditAction action, String details, String additionalData) {
        UserSession session = UserSession.getInstance();

        AuditEntry entry = new AuditEntry();
        entry.setTimestamp(Instant.now());
        entry.setAction(action.name());
        entry.setActionDisplay(action.getDisplayName());
        entry.setDetails(details);
        entry.setAdditionalData(additionalData);
        entry.setUsername(session.isAuthenticated() ? session.getUsername() : "anonymous");
        entry.setSessionId(session.getSessionId());
        entry.setMachineId(session.getMachineId());
        entry.setRole(session.isAuthenticated() ? session.getRole().name() : null);

        // Add to queue (non-blocking)
        if (!logQueue.offer(entry)) {
            log.warn("Audit log queue full, entry dropped: {}", action);
        }
    }

    /**
     * Writer loop - runs in background thread.
     */
    private void writerLoop() {
        while (running) {
            try {
                AuditEntry entry = logQueue.take();
                writeEntry(entry);
            } catch (InterruptedException e) {
                if (!running) break;
                Thread.currentThread().interrupt();
            } catch (Exception e) {
                log.error("Error writing audit entry", e);
            }
        }

        // Flush remaining entries
        AuditEntry entry;
        while ((entry = logQueue.poll()) != null) {
            try {
                writeEntry(entry);
            } catch (Exception e) {
                log.error("Error writing remaining audit entry", e);
            }
        }

        closeWriter();
    }

    /**
     * Write a single entry to the log file.
     */
    private void writeEntry(AuditEntry entry) throws IOException {
        String today = LocalDateTime.now().format(DATE_FORMAT);

        // Rotate log file if needed
        if (!today.equals(currentLogDate)) {
            closeWriter();
            currentLogDate = today;
            currentLogFile = logDirectory.resolve("audit-" + today + ".jsonl");

            writer = Files.newBufferedWriter(currentLogFile,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.APPEND);

            log.debug("Rotated to new audit log: {}", currentLogFile);
        }

        // Write entry as JSON line
        String json = MAPPER.writeValueAsString(entry);
        writer.write(json);
        writer.newLine();
        writer.flush();

        // Persist to H2 database
        persistToDatabase(entry);
    }

    /**
     * Persist an audit entry to the H2 database.
     */
    private void persistToDatabase(AuditEntry entry) {
        try {
            if (!DatabaseService.getInstance().isInitialized()) return;

            AuditRepository repo = new AuditRepository();
            AuditRepository.SecurityAuditEntry auditEntry = new AuditRepository.SecurityAuditEntry();
            auditEntry.timestamp = LocalDateTime.ofInstant(entry.getTimestamp(), ZoneId.systemDefault());
            auditEntry.action = entry.getAction();
            auditEntry.details = entry.getDetails();
            auditEntry.username = entry.getUsername();
            auditEntry.sessionId = entry.getSessionId();
            auditEntry.role = entry.getRole();
            auditEntry.ipAddress = entry.getMachineId();

            repo.saveSecurityAudit(auditEntry);
        } catch (Exception e) {
            log.debug("Failed to persist audit entry to H2 database: {}", e.getMessage());
        }
    }

    /**
     * Close the current writer.
     */
    private void closeWriter() {
        if (writer != null) {
            try {
                writer.close();
            } catch (IOException e) {
                log.error("Error closing audit log writer", e);
            }
            writer = null;
        }
    }

    /**
     * Clean up logs older than MAX_LOG_DAYS.
     */
    private void cleanupOldLogs() {
        try {
            LocalDateTime cutoff = LocalDateTime.now().minusDays(MAX_LOG_DAYS);

            Files.list(logDirectory)
                    .filter(p -> p.getFileName().toString().startsWith("audit-"))
                    .filter(p -> p.getFileName().toString().endsWith(".jsonl"))
                    .forEach(p -> {
                        try {
                            String dateStr = p.getFileName().toString()
                                    .replace("audit-", "")
                                    .replace(".jsonl", "");
                            LocalDateTime fileDate = LocalDateTime.parse(dateStr + "T00:00:00");

                            if (fileDate.isBefore(cutoff)) {
                                Files.delete(p);
                                log.info("Deleted old audit log: {}", p.getFileName());
                            }
                        } catch (Exception e) {
                            log.warn("Error processing audit log file: {}", p, e);
                        }
                    });
        } catch (IOException e) {
            log.error("Error cleaning up old audit logs", e);
        }
    }

    /**
     * Read audit entries from a specific date.
     */
    public List<AuditEntry> readEntries(LocalDateTime date) {
        List<AuditEntry> entries = new ArrayList<>();
        String dateStr = date.format(DATE_FORMAT);
        Path logFile = logDirectory.resolve("audit-" + dateStr + ".jsonl");

        if (!Files.exists(logFile)) {
            return entries;
        }

        try (BufferedReader reader = Files.newBufferedReader(logFile)) {
            String line;
            while ((line = reader.readLine()) != null) {
                try {
                    AuditEntry entry = MAPPER.readValue(line, AuditEntry.class);
                    entries.add(entry);
                } catch (Exception e) {
                    log.warn("Error parsing audit entry: {}", line, e);
                }
            }
        } catch (IOException e) {
            log.error("Error reading audit log: {}", logFile, e);
        }

        return entries;
    }

    /**
     * Read audit entries from a date range.
     */
    public List<AuditEntry> readEntries(LocalDateTime from, LocalDateTime to) {
        List<AuditEntry> entries = new ArrayList<>();
        LocalDateTime current = from;

        while (!current.isAfter(to)) {
            entries.addAll(readEntries(current));
            current = current.plusDays(1);
        }

        // Filter by exact time range
        Instant fromInstant = from.atZone(ZoneId.systemDefault()).toInstant();
        Instant toInstant = to.atZone(ZoneId.systemDefault()).toInstant();

        return entries.stream()
                .filter(e -> !e.getTimestamp().isBefore(fromInstant) && !e.getTimestamp().isAfter(toInstant))
                .toList();
    }

    /**
     * Get available log dates.
     */
    public List<LocalDateTime> getAvailableDates() {
        List<LocalDateTime> dates = new ArrayList<>();

        try {
            Files.list(logDirectory)
                    .filter(p -> p.getFileName().toString().startsWith("audit-"))
                    .filter(p -> p.getFileName().toString().endsWith(".jsonl"))
                    .forEach(p -> {
                        try {
                            String dateStr = p.getFileName().toString()
                                    .replace("audit-", "")
                                    .replace(".jsonl", "");
                            dates.add(LocalDateTime.parse(dateStr + "T00:00:00"));
                        } catch (Exception e) {
                            // Skip invalid files
                        }
                    });
        } catch (IOException e) {
            log.error("Error listing audit logs", e);
        }

        dates.sort(LocalDateTime::compareTo);
        return dates;
    }

    /**
     * Get the most recent N audit entries from today's JSONL file.
     */
    public List<AuditEntry> getRecentEntries(int limit) {
        List<AuditEntry> entries = readEntries(LocalDateTime.now());
        if (entries.size() <= limit) {
            return entries;
        }
        return entries.subList(entries.size() - limit, entries.size());
    }

    /**
     * Export JSONL lines for all entries with timestamp after the given instant.
     * Reads all JSONL files in the log directory.
     */
    public List<String> exportEntriesSince(Instant since) {
        List<String> matchingLines = new ArrayList<>();

        try {
            if (!Files.exists(logDirectory)) {
                return matchingLines;
            }

            List<Path> logFiles = Files.list(logDirectory)
                    .filter(p -> p.getFileName().toString().startsWith("audit-"))
                    .filter(p -> p.getFileName().toString().endsWith(".jsonl"))
                    .sorted()
                    .toList();

            for (Path logFile : logFiles) {
                try (BufferedReader reader = Files.newBufferedReader(logFile)) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        try {
                            AuditEntry entry = MAPPER.readValue(line, AuditEntry.class);
                            if (entry.getTimestamp() != null && entry.getTimestamp().isAfter(since)) {
                                matchingLines.add(line);
                            }
                        } catch (Exception e) {
                            log.debug("Skipping unparseable audit line: {}", e.getMessage());
                        }
                    }
                }
            }
        } catch (IOException e) {
            log.error("Error exporting audit entries", e);
        }

        return matchingLines;
    }

    /**
     * Import remote audit entries from JSONL lines into the H2 database.
     * Skips duplicates based on timestamp + username + action uniqueness.
     */
    public void importRemoteEntries(List<String> jsonLines, String sourceMachineId) {
        if (!DatabaseService.getInstance().isInitialized()) {
            log.warn("Cannot import remote entries: database not initialized");
            return;
        }

        AuditRepository repo = new AuditRepository();
        int imported = 0;
        int skipped = 0;

        for (String line : jsonLines) {
            try {
                AuditEntry entry = MAPPER.readValue(line, AuditEntry.class);
                LocalDateTime ts = LocalDateTime.ofInstant(entry.getTimestamp(), ZoneId.systemDefault());

                // Check for duplicates
                if (repo.isDuplicateAudit(ts, entry.getUsername(), entry.getAction())) {
                    skipped++;
                    continue;
                }

                AuditRepository.SecurityAuditEntry auditEntry = new AuditRepository.SecurityAuditEntry();
                auditEntry.timestamp = ts;
                auditEntry.action = entry.getAction();
                auditEntry.details = entry.getDetails();
                auditEntry.username = entry.getUsername();
                auditEntry.sessionId = entry.getSessionId();
                auditEntry.role = entry.getRole();
                auditEntry.ipAddress = entry.getMachineId();

                repo.saveRemoteSecurityAudit(auditEntry, sourceMachineId);
                imported++;
            } catch (Exception e) {
                log.debug("Skipping invalid remote audit line: {}", e.getMessage());
            }
        }

        log.info("Imported {} remote audit entries from machine {} ({} duplicates skipped)",
                imported, sourceMachineId, skipped);
    }

    /**
     * Shutdown the logger gracefully.
     */
    public void shutdown() {
        running = false;
        writerThread.interrupt();
        try {
            writerThread.join(5000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Audit entry for JSON serialization.
     */
    public static class AuditEntry {
        private Instant timestamp;
        private String action;
        private String actionDisplay;
        private String details;
        private String additionalData;
        private String username;
        private String sessionId;
        private String machineId;
        private String role;

        public Instant getTimestamp() {
            return timestamp;
        }

        public void setTimestamp(Instant timestamp) {
            this.timestamp = timestamp;
        }

        public String getAction() {
            return action;
        }

        public void setAction(String action) {
            this.action = action;
        }

        public String getActionDisplay() {
            return actionDisplay;
        }

        public void setActionDisplay(String actionDisplay) {
            this.actionDisplay = actionDisplay;
        }

        public String getDetails() {
            return details;
        }

        public void setDetails(String details) {
            this.details = details;
        }

        public String getAdditionalData() {
            return additionalData;
        }

        public void setAdditionalData(String additionalData) {
            this.additionalData = additionalData;
        }

        public String getUsername() {
            return username;
        }

        public void setUsername(String username) {
            this.username = username;
        }

        public String getSessionId() {
            return sessionId;
        }

        public void setSessionId(String sessionId) {
            this.sessionId = sessionId;
        }

        public String getMachineId() {
            return machineId;
        }

        public void setMachineId(String machineId) {
            this.machineId = machineId;
        }

        public String getRole() {
            return role;
        }

        public void setRole(String role) {
            this.role = role;
        }

        public String getTimestampFormatted() {
            return LocalDateTime.ofInstant(timestamp, ZoneId.systemDefault())
                    .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
        }

        @Override
        public String toString() {
            return String.format("[%s] %s - %s: %s",
                    getTimestampFormatted(), username, actionDisplay, details);
        }
    }
}
