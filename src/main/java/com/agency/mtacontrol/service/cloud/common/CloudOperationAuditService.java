package com.agency.mtacontrol.service.cloud.common;

import com.agency.mtacontrol.security.Permission;
import com.agency.mtacontrol.security.UserSession;
import com.agency.mtacontrol.service.cloud.CloudAccount;
import com.agency.mtacontrol.service.db.AuditRepository;
import com.agency.mtacontrol.service.db.DatabaseService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Collectors;

/**
 * Service for auditing cloud operations.
 * Integrates with the existing audit infrastructure and provides
 * specialized logging for cloud authorization and operations.
 */
public class CloudOperationAuditService {

    private static final Logger log = LoggerFactory.getLogger(CloudOperationAuditService.class);

    // Singleton instance
    private static CloudOperationAuditService instance;

    // In-memory audit log, bounded ring buffer. Was a CopyOnWriteArrayList
    // which duplicated the whole backing array on every add (O(n) per add,
    // ~40 KB allocation at 10k entries). ArrayDeque + a lock gives O(1)
    // add + O(1) trim and zero copy overhead. Readers that stream take a
    // snapshot via arrayDequeSnapshot() so the lock window stays tiny.
    private final java.util.ArrayDeque<CloudOperationAuditEntry> auditLog = new java.util.ArrayDeque<>(10_000);
    private final Object auditLogLock = new Object();

    // Maximum entries to keep in memory
    private static final int MAX_ENTRIES = 10000;

    /** Snapshot under lock — callers stream over the returned list without holding anything. */
    private List<CloudOperationAuditEntry> auditSnapshot() {
        synchronized (auditLogLock) {
            return new ArrayList<>(auditLog);
        }
    }

    private CloudOperationAuditService() {
    }

    /**
     * Get singleton instance.
     */
    public static synchronized CloudOperationAuditService getInstance() {
        if (instance == null) {
            instance = new CloudOperationAuditService();
        }
        return instance;
    }

    // ==================== Logging Methods ====================

    /**
     * Log an operation start.
     */
    public CloudOperationAuditEntry logOperationStart(String operation, Permission permission,
                                                       CloudAccount.Provider provider,
                                                       String subscriptionId, String resourceGroup,
                                                       List<String> targetResources) {
        UserSession session = UserSession.getInstance();

        CloudOperationAuditEntry entry = CloudOperationAuditEntry.builder()
                .username(session.getUsername())
                .userId(session.getCurrentLicense() != null ? session.getCurrentLicense().getUserId() : null)
                .operation(operation)
                .provider(provider)
                .subscriptionId(subscriptionId)
                .resourceGroup(resourceGroup)
                .targetResources(targetResources != null ? targetResources : Collections.emptyList())
                .requiredPermission(permission)
                .authorized(true)
                .build();

        addEntry(entry);
        log.info("Cloud operation started: {}", entry.getSummary());

        return entry;
    }

    /**
     * Log operation completion.
     */
    public void logOperationComplete(CloudOperationAuditEntry entry, boolean success,
                                      String errorMessage, long durationMs) {
        if (entry == null) return;

        if (success) {
            entry.markSuccess(durationMs);
        } else {
            entry.markFailed(errorMessage, durationMs);
        }

        log.info("Cloud operation completed: {}", entry.getSummary());

        // Also log to UserSession audit
        UserSession.getInstance().audit(
                success ? UserSession.AuditAction.OPERATION_START : UserSession.AuditAction.OPERATION_CANCEL,
                entry.getOperation() + ": " + (success ? "SUCCESS" : errorMessage)
        );
    }

    /**
     * Log authorization denied.
     */
    public void logAuthorizationDenied(Permission permission, String reason,
                                        String operation, String resourceGroup) {
        UserSession session = UserSession.getInstance();

        CloudOperationAuditEntry entry = CloudOperationAuditEntry.builder()
                .username(session.getUsername())
                .userId(session.getCurrentLicense() != null ? session.getCurrentLicense().getUserId() : null)
                .operation(operation)
                .provider(CloudAccount.Provider.AZURE)
                .resourceGroup(resourceGroup)
                .requiredPermission(permission)
                .authorized(false)
                .authorizationReason(reason)
                .build();

        addEntry(entry);
        log.warn("Cloud authorization DENIED: {}", entry.getSummary());

        // Also log to UserSession audit
        session.audit(UserSession.AuditAction.PERMISSION_DENIED,
                "Azure " + operation + ": " + reason);
    }

    /**
     * Log scope violation.
     */
    public void logScopeViolation(String operation, String resourceGroup,
                                   String subscriptionId, String reason) {
        UserSession session = UserSession.getInstance();

        CloudOperationAuditEntry entry = CloudOperationAuditEntry.builder()
                .username(session.getUsername())
                .operation(operation)
                .provider(CloudAccount.Provider.AZURE)
                .resourceGroup(resourceGroup)
                .subscriptionId(subscriptionId)
                .authorized(false)
                .authorizationReason("Scope violation: " + reason)
                .build();

        addEntry(entry);
        log.warn("Cloud scope violation: {}", entry.getSummary());

        session.audit(UserSession.AuditAction.PERMISSION_DENIED,
                "Azure scope violation: " + reason);
    }

    // ==================== Query Methods ====================

    /**
     * Get all audit entries.
     */
    public List<CloudOperationAuditEntry> getAllEntries() {
        return new ArrayList<>(auditLog);
    }

    /**
     * Query entries by username.
     */
    public List<CloudOperationAuditEntry> queryByUser(String username, LocalDate from, LocalDate to) {
        Instant fromInstant = from.atStartOfDay().atZone(java.time.ZoneId.systemDefault()).toInstant();
        Instant toInstant = to.plusDays(1).atStartOfDay().atZone(java.time.ZoneId.systemDefault()).toInstant();

        return auditSnapshot().stream()
                .filter(e -> e.getUsername() != null && e.getUsername().equals(username))
                .filter(e -> !e.getTimestamp().isBefore(fromInstant) && e.getTimestamp().isBefore(toInstant))
                .collect(Collectors.toList());
    }

    /**
     * Query entries by resource group.
     */
    public List<CloudOperationAuditEntry> queryByResourceGroup(String resourceGroup, LocalDate from, LocalDate to) {
        Instant fromInstant = from.atStartOfDay().atZone(java.time.ZoneId.systemDefault()).toInstant();
        Instant toInstant = to.plusDays(1).atStartOfDay().atZone(java.time.ZoneId.systemDefault()).toInstant();

        return auditSnapshot().stream()
                .filter(e -> e.getResourceGroup() != null && e.getResourceGroup().equalsIgnoreCase(resourceGroup))
                .filter(e -> !e.getTimestamp().isBefore(fromInstant) && e.getTimestamp().isBefore(toInstant))
                .collect(Collectors.toList());
    }

    /**
     * Query denied operations.
     */
    public List<CloudOperationAuditEntry> queryDeniedOperations(LocalDate from, LocalDate to) {
        Instant fromInstant = from.atStartOfDay().atZone(java.time.ZoneId.systemDefault()).toInstant();
        Instant toInstant = to.plusDays(1).atStartOfDay().atZone(java.time.ZoneId.systemDefault()).toInstant();

        return auditSnapshot().stream()
                .filter(e -> !e.isAuthorized())
                .filter(e -> !e.getTimestamp().isBefore(fromInstant) && e.getTimestamp().isBefore(toInstant))
                .collect(Collectors.toList());
    }

    /**
     * Query failed operations.
     */
    public List<CloudOperationAuditEntry> queryFailedOperations(LocalDate from, LocalDate to) {
        Instant fromInstant = from.atStartOfDay().atZone(java.time.ZoneId.systemDefault()).toInstant();
        Instant toInstant = to.plusDays(1).atStartOfDay().atZone(java.time.ZoneId.systemDefault()).toInstant();

        return auditSnapshot().stream()
                .filter(e -> e.isAuthorized() && !e.isSuccess())
                .filter(e -> !e.getTimestamp().isBefore(fromInstant) && e.getTimestamp().isBefore(toInstant))
                .collect(Collectors.toList());
    }

    /**
     * Get recent entries (last N).
     */
    public List<CloudOperationAuditEntry> getRecentEntries(int count) {
        synchronized (auditLogLock) {
            int size = auditLog.size();
            if (size <= count) return new ArrayList<>(auditLog);
            List<CloudOperationAuditEntry> tail = new ArrayList<>(count);
            int skip = size - count;
            int i = 0;
            for (CloudOperationAuditEntry e : auditLog) {
                if (i++ >= skip) tail.add(e);
            }
            return tail;
        }
    }

    // ==================== Internal Methods ====================

    private void addEntry(CloudOperationAuditEntry entry) {
        synchronized (auditLogLock) {
            while (auditLog.size() >= MAX_ENTRIES) auditLog.pollFirst();
            auditLog.addLast(entry);
        }
        // Persist to H2 database
        persistToDatabase(entry);
    }

    private void persistToDatabase(CloudOperationAuditEntry entry) {
        if (!DatabaseService.getInstance().isInitialized()) return;
        try {
            AuditRepository repo = new AuditRepository();
            AuditRepository.CloudAuditEntry dbEntry = new AuditRepository.CloudAuditEntry();
            dbEntry.timestamp = entry.getTimestamp() != null ?
                    java.time.LocalDateTime.ofInstant(entry.getTimestamp(), java.time.ZoneId.systemDefault()) :
                    java.time.LocalDateTime.now();
            dbEntry.username = entry.getUsername();
            dbEntry.operation = entry.getOperation();
            dbEntry.provider = entry.getProvider() != null ? entry.getProvider().name() : null;
            dbEntry.resourceType = entry.getResourceGroup();
            dbEntry.authorized = entry.isAuthorized();
            dbEntry.success = entry.isSuccess();
            dbEntry.durationMs = entry.getDurationMs();
            dbEntry.errorMessage = entry.getErrorMessage();
            repo.saveCloudAudit(dbEntry);
        } catch (Exception e) {
            log.debug("Failed to persist cloud audit to H2: {}", e.getMessage());
        }
    }

    /**
     * Clear all entries (for testing).
     */
    public void clear() {
        synchronized (auditLogLock) { auditLog.clear(); }
    }

    /**
     * Get entry count.
     */
    public int getEntryCount() {
        synchronized (auditLogLock) { return auditLog.size(); }
    }
}
