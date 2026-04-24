package com.agency.mtacontrol.service;

import com.agency.mtacontrol.security.Role;
import com.agency.mtacontrol.security.UserSession;
import javafx.application.Platform;
import javafx.beans.property.*;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.LocalDateTime;
import java.time.Duration;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.function.Consumer;

/**
 * Manages parallel operations across the application.
 * Provides tracking, status updates, error tracking, and notifications for long-running tasks.
 */
public class OperationManager {

    private static final Logger log = LoggerFactory.getLogger(OperationManager.class);
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final DateTimeFormatter DATETIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final int MAX_OPERATION_HISTORY = 200;

    // Singleton instance
    private static OperationManager instance;

    // Thread pool for parallel operations (bounded to prevent thread explosion)
    private final ExecutorService executor;

    // Observable list of operations for UI binding
    private final ObservableList<Operation> operations = FXCollections.observableArrayList();

    // Per-user filtered view — lazily created, re-evaluates on mutation
    private FilteredList<Operation> currentUserView;

    // Listeners for operation events
    private Consumer<Operation> onOperationComplete;
    private Consumer<Operation> onOperationFailed;
    private Consumer<Operation> onOperationStarted;
    private Consumer<Operation> onOperationCancelled;

    // Map of operation IDs to their futures for cancellation
    private final ConcurrentHashMap<String, Future<?>> operationFutures = new ConcurrentHashMap<>();

    private OperationManager() {
        // Bounded thread pool to prevent thread explosion under load
        this.executor = Executors.newFixedThreadPool(8, r -> {
            Thread t = new Thread(r);
            t.setDaemon(true);
            t.setName("OperationManager-" + System.nanoTime());
            return t;
        });
        startLogTrimmer();
        wireAuditEmission();
    }

    /**
     * Auto-emit audit entries for every op registered in this manager so the
     * Team Activity Feed (which reads audit entries via CrossMachineAuditSync)
     * sees operations — not just LOGIN/LOGOUT. Fires on any registration path
     * (OperationManager.submit, addOperation, BackgroundJobManager direct add).
     */
    private void wireAuditEmission() {
        operations.addListener((javafx.collections.ListChangeListener<Operation>) c -> {
            while (c.next()) {
                if (!c.wasAdded()) continue;
                for (Operation op : c.getAddedSubList()) {
                    emitStartAudit(op);
                    op.statusProperty().addListener((obs, oldS, newS) -> emitTerminalAudit(op, newS));
                }
            }
        });
    }

    private static final java.util.Set<String> auditedStart = java.util.Collections.newSetFromMap(
            new ConcurrentHashMap<>());
    private static final java.util.Set<String> auditedTerminal = java.util.Collections.newSetFromMap(
            new ConcurrentHashMap<>());

    private static void emitStartAudit(Operation op) {
        if (op == null || op.getId() == null) return;
        if (!auditedStart.add(op.getId())) return;
        try {
            String details = op.getName();
            if (op.getAccountName() != null) details += " (" + op.getAccountName() + ")";
            UserSession.getInstance().audit(UserSession.AuditAction.OPERATION_START, details);
        } catch (Exception ignored) {}
    }

    private static void emitTerminalAudit(Operation op, OperationStatus newStatus) {
        if (op == null || op.getId() == null || newStatus == null) return;
        UserSession.AuditAction action = switch (newStatus) {
            case COMPLETED -> UserSession.AuditAction.OPERATION_COMPLETE;
            case FAILED -> UserSession.AuditAction.OPERATION_FAILED;
            case CANCELLED -> UserSession.AuditAction.OPERATION_CANCEL;
            default -> null;
        };
        if (action == null) return;
        if (!auditedTerminal.add(op.getId())) return;
        try {
            StringBuilder sb = new StringBuilder(op.getName());
            if (op.getMessage() != null && !op.getMessage().isEmpty()) {
                sb.append(" — ").append(op.getMessage());
            }
            if (op.getErrorCount() > 0) {
                sb.append(" (").append(op.getErrorCount()).append(" error(s))");
            }
            UserSession.getInstance().audit(action, sb.toString());
        } catch (Exception ignored) {}
    }

    /**
     * Periodic background task that trims logs/results/errors on operations
     * whose endTime is older than {@link #COMPLETED_LOG_TTL_MINUTES} minutes.
     * The Operation itself stays in the list (so history UI still finds it),
     * but its in-memory log/result buffers drop to empty to free heap. This
     * can easily free 5–50 MB after a long session of bulk operations.
     */
    private static final int COMPLETED_LOG_TTL_MINUTES = 10;
    private java.util.concurrent.ScheduledExecutorService logTrimmer;
    private void startLogTrimmer() {
        logTrimmer = java.util.concurrent.Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "op-log-trimmer");
            t.setDaemon(true);
            return t;
        });
        logTrimmer.scheduleAtFixedRate(this::trimCompletedLogs, 5, 5, java.util.concurrent.TimeUnit.MINUTES);
    }

    private void trimCompletedLogs() {
        try {
            for (Operation op : operations) {
                if (!op.isFinished() || op.getEndTime() == null) continue;
                long ageMin = Duration.between(op.getEndTime(), LocalDateTime.now()).toMinutes();
                if (ageMin < COMPLETED_LOG_TTL_MINUTES) continue;
                op.trimTransientBuffers();
            }
        } catch (Exception e) {
            log.debug("Log trim failed", e);
        }
    }

    /**
     * Run the given action on the FX thread inline if we're already on it;
     * hop via {@link Platform#runLater} otherwise. Avoids queueing an extra
     * pulse when a listener or cell factory already runs on FX — which would
     * otherwise delay UI updates by one frame and flood the FX event queue
     * under high-frequency progress/status changes.
     */
    private static void onFx(Runnable r) {
        if (Platform.isFxApplicationThread()) r.run();
        else Platform.runLater(r);
    }

    public static synchronized OperationManager getInstance() {
        if (instance == null) {
            instance = new OperationManager();
        }
        return instance;
    }

    /**
     * Submit a new operation to run in the background.
     *
     * @param name Display name for the operation
     * @param type Type of operation (for grouping/filtering)
     * @param task The task to execute
     * @return The Operation object for tracking
     */
    public Operation submit(String name, OperationType type, Callable<OperationResult> task) {
        Operation operation = new Operation(name, type);

        // Tag operation with active account/role info for audit trail
        try {
            com.agency.mtacontrol.service.cloud.CloudAccountRegistry registry =
                com.agency.mtacontrol.service.cloud.CloudAccountRegistry.getInstance();
            if (registry != null) {
                com.agency.mtacontrol.service.cloud.CloudAccount active = registry.getActiveAccount();
                if (active != null) {
                    operation.setAccountId(active.getId());
                    operation.setAccountName(active.getDisplayName());
                    com.agency.mtacontrol.service.cloud.AWSSessionManager sm = registry.getSessionManager(active);
                    if (sm != null && sm.getActiveRoleName() != null) {
                        operation.setRoleName(sm.getActiveRoleName());
                    }
                }
            }
        } catch (Exception e) {
            // Non-critical, ignore
        }

        stampCurrentUser(operation);
        Platform.runLater(() -> operations.add(operation));

        Future<?> future = CompletableFuture.supplyAsync(() -> {
            try {
                // Check if already cancelled before starting
                if (operation.isCancellationRequested()) {
                    handleCancellation(operation);
                    return OperationResult.failure("Cancelled before start");
                }

                operation.setStatus(OperationStatus.RUNNING);
                Platform.runLater(() -> {
                    operation.setMessage("Running...");
                    if (onOperationStarted != null) {
                        onOperationStarted.accept(operation);
                    }
                });

                // Activity stream: tell the team this operation is running.
                try {
                    String typeName = operation.getType() != null ? operation.getType().name() : "UNKNOWN";
                    com.agency.mtacontrol.service.sync.ActivityStreamService.recordEvent(
                            "operation.start", operation.getName(),
                            java.util.Map.of("type", typeName,
                                    "id", operation.getId()));
                    com.agency.mtacontrol.service.sync.PresenceService.get()
                            .setActiveOperation(typeName);
                } catch (Throwable ignored) {}

                // V1 audit log: EVERY operation submitted gets a local
                // audit entry, regardless of type. Was the big coverage
                // gap — operations were only logged via activity stream
                // and users couldn't see them in the main feed.
                try {
                    String typeName = operation.getType() != null ? operation.getType().name() : "UNKNOWN";
                    com.agency.mtacontrol.security.UserSession.getInstance().audit(
                            com.agency.mtacontrol.security.UserSession.AuditAction.OPERATION_START,
                            operation.getName() + " (" + typeName + ")");
                } catch (Throwable ignored) {}

                // Wrap task execution with cancellation check
                OperationResult result = task.call();

                // Check if cancelled during execution
                if (operation.isCancellationRequested()) {
                    handleCancellation(operation);
                    return OperationResult.failure("Cancelled");
                }

                Platform.runLater(() -> {
                    operation.setEndTime(LocalDateTime.now());
                    if (result.isSuccess()) {
                        operation.setProgress(100);  // Progress is 0-100 (percentage)
                        operation.setStatus(OperationStatus.COMPLETED);
                        operation.setMessage(result.getMessage());
                        if (onOperationComplete != null) {
                            onOperationComplete.accept(operation);
                        }
                        try {
                            com.agency.mtacontrol.service.sync.ActivityStreamService.recordEvent(
                                    "operation.complete", operation.getName(),
                                    java.util.Map.of("id", operation.getId()));
                        } catch (Throwable ignored) {}
                        try {
                            com.agency.mtacontrol.security.UserSession.getInstance().audit(
                                    com.agency.mtacontrol.security.UserSession.AuditAction.OPERATION_COMPLETE,
                                    operation.getName() + ": " + (result.getMessage() == null ? "Success" : result.getMessage()));
                        } catch (Throwable ignored) {}
                    } else {
                        operation.setProgress(100);  // Also set to 100 on failure
                        operation.setStatus(OperationStatus.FAILED);
                        operation.setMessage(result.getMessage());
                        operation.addError(result.getMessage());
                        if (result.getErrors() != null) {
                            result.getErrors().forEach(operation::addError);
                        }
                        if (onOperationFailed != null) {
                            onOperationFailed.accept(operation);
                        }
                        try {
                            com.agency.mtacontrol.service.sync.ActivityStreamService.recordEvent(
                                    "operation.failed", operation.getName(),
                                    java.util.Map.of("id", operation.getId(),
                                            "reason", String.valueOf(result.getMessage())));
                        } catch (Throwable ignored) {}
                        try {
                            com.agency.mtacontrol.security.UserSession.getInstance().audit(
                                    com.agency.mtacontrol.security.UserSession.AuditAction.OPERATION_FAILED,
                                    operation.getName() + ": " + (result.getMessage() == null ? "Failed" : result.getMessage()));
                        } catch (Throwable ignored) {}
                    }
                    // Clear presence marker regardless of outcome.
                    try {
                        com.agency.mtacontrol.service.sync.PresenceService.get()
                                .setActiveOperation(null);
                    } catch (Throwable ignored) {}

                    // System beep on completion
                    try { java.awt.Toolkit.getDefaultToolkit().beep(); } catch (Exception ignored) {}

                    // Persist to H2
                    try {
                        if (com.agency.mtacontrol.service.db.DatabaseService.getInstance().isInitialized()) {
                            com.agency.mtacontrol.service.db.OperationRepository repo =
                                com.agency.mtacontrol.service.db.DatabaseService.getInstance().operations();
                            com.agency.mtacontrol.service.db.OperationRepository.OperationRecord record =
                                new com.agency.mtacontrol.service.db.OperationRepository.OperationRecord();
                            record.id = operation.getId();
                            record.name = operation.getName();
                            record.type = operation.getType().name();
                            record.status = operation.getStatus().name();
                            record.startTime = operation.getStartTime();
                            record.endTime = operation.getEndTime();
                            record.message = result != null ? result.getMessage() : "";
                            record.itemCount = operation.getTotalItems();
                            record.successCount = operation.getProcessedItems() - operation.getErrorCount();
                            record.errorCount = operation.getErrorCount();
                            // App user (for per-user filtering / admin "by user" queries)
                            record.username = operation.getUsername();
                            // AWS account/role context (separate audit dimension)
                            if (operation.getAccountName() != null) {
                                record.accountContext = operation.getAccountName()
                                    + (operation.getRoleName() != null ? " / " + operation.getRoleName() : "");
                            }
                            repo.save(record);
                        }
                    } catch (Exception dbEx) {
                        log.debug("Failed to persist operation to H2: {}", dbEx.getMessage());
                    }
                });

                // Clean up future reference
                operationFutures.remove(operation.getId());
                return result;

            } catch (InterruptedException e) {
                // Thread was interrupted - treat as cancellation
                log.info("Operation interrupted (cancelled): {}", name);
                handleCancellation(operation);
                return OperationResult.failure("Cancelled");

            } catch (Exception e) {
                // Check if this was due to cancellation
                if (operation.isCancellationRequested()) {
                    handleCancellation(operation);
                    return OperationResult.failure("Cancelled");
                }

                log.error("Operation failed: {}", name, e);
                Platform.runLater(() -> {
                    operation.setEndTime(LocalDateTime.now());
                    operation.setStatus(OperationStatus.FAILED);
                    operation.setMessage("Error: " + e.getMessage());
                    operation.addError(e.getClass().getSimpleName() + ": " + e.getMessage());
                    if (e.getCause() != null) {
                        operation.addError("Caused by: " + e.getCause().getMessage());
                    }
                    if (onOperationFailed != null) {
                        onOperationFailed.accept(operation);
                    }
                });
                operationFutures.remove(operation.getId());
                return OperationResult.failure(e.getMessage());
            }
        }, executor);

        // Store future for potential cancellation
        operationFutures.put(operation.getId(), future);

        log.info("Submitted operation: {} ({})", name, type);
        return operation;
    }

    private void handleCancellation(Operation operation) {
        Platform.runLater(() -> {
            operation.setEndTime(LocalDateTime.now());
            operation.setStatus(OperationStatus.CANCELLED);
            operation.setMessage("Operation cancelled");
            if (onOperationCancelled != null) {
                onOperationCancelled.accept(operation);
            }
        });
        operationFutures.remove(operation.getId());
    }

    /**
     * Submit a simple runnable operation.
     */
    public Operation submit(String name, OperationType type, Runnable task) {
        return submit(name, type, () -> {
            task.run();
            return OperationResult.success("Completed");
        });
    }

    /**
     * Get all operations (unfiltered — admin / system views).
     * Per-user UI should call {@link #getOperationsForCurrentUser()} instead.
     */
    public ObservableList<Operation> getOperations() {
        return operations;
    }

    /**
     * Get operations visible to the currently logged-in user. Admins see everything;
     * everyone else sees only ops they own (or legacy/system ops with no owner stamp).
     * Returns a stable {@link FilteredList} — safe to bind and add listeners to.
     */
    public ObservableList<Operation> getOperationsForCurrentUser() {
        if (currentUserView == null) {
            currentUserView = new FilteredList<>(operations, OperationManager::isVisibleToCurrentUser);
        }
        return currentUserView;
    }

    /**
     * Re-evaluate the per-user filter. Call on login/logout/role change so ops
     * added by the previous session are re-tested against the new identity.
     */
    public void refreshCurrentUserFilter() {
        if (currentUserView != null) {
            currentUserView.setPredicate(OperationManager::isVisibleToCurrentUser);
        }
    }

    /**
     * True if the given operation should be visible to the currently authenticated user.
     * Admins see everything. Unauthenticated / legacy / unstamped ops are visible (no hiding).
     */
    public static boolean isVisibleToCurrentUser(Operation op) {
        if (op == null) return true;
        UserSession session;
        try { session = UserSession.getInstance(); } catch (Exception e) { return true; }
        String currentUser = session.getUsername();
        if (currentUser == null || currentUser.isEmpty()) return true;
        Role role = session.getRole();
        if (role == Role.SUPER_ADMIN || role == Role.ADMIN) return true;
        String opUser = op.getUsername();
        if (opUser == null || opUser.isEmpty()) return true;
        return opUser.equals(currentUser);
    }

    private static void stampCurrentUser(Operation op) {
        if (op == null || op.getUsername() != null) return;
        try {
            String u = UserSession.getInstance().getUsername();
            if (u != null && !u.isEmpty()) op.setUsername(u);
        } catch (Exception ignored) {}
    }

    /**
     * Add an externally created operation to the tracking list.
     * Use this when you want to manually manage the operation lifecycle.
     */
    public void addOperation(Operation operation) {
        stampCurrentUser(operation);
        Platform.runLater(() -> {
            pruneOldOperations();
            operations.add(operation);
            if (onOperationStarted != null) {
                onOperationStarted.accept(operation);
            }
        });
        log.info("Added operation: {} ({})", operation.getName(), operation.getType());
    }

    /**
     * Remove oldest finished operations when the list exceeds MAX_OPERATION_HISTORY.
     */
    private void pruneOldOperations() {
        if (operations.size() < MAX_OPERATION_HISTORY) return;
        operations.removeIf(op -> {
            if (!op.isFinished()) return false;
            if (op.getEndTime() == null) return false;
            Duration age = Duration.between(op.getEndTime(), LocalDateTime.now());
            return age.getSeconds() > 86400;
        });
    }

    /**
     * Get running operations count.
     */
    public long getRunningCount() {
        return operations.stream()
                .filter(op -> op.getStatus() == OperationStatus.RUNNING)
                .count();
    }

    /**
     * Get failed operations count.
     */
    public long getFailedCount() {
        return operations.stream()
                .filter(op -> op.getStatus() == OperationStatus.FAILED)
                .count();
    }

    /**
     * Get completed operations count.
     */
    public long getCompletedCount() {
        return operations.stream()
                .filter(op -> op.getStatus() == OperationStatus.COMPLETED)
                .count();
    }

    /**
     * Check if any operation is running.
     */
    public boolean hasRunningOperations() {
        return getRunningCount() > 0;
    }

    /**
     * Check if any operation has failed.
     */
    public boolean hasFailedOperations() {
        return getFailedCount() > 0;
    }

    /**
     * Get all failed operations.
     */
    public List<Operation> getFailedOperations() {
        return operations.stream()
                .filter(op -> op.getStatus() == OperationStatus.FAILED)
                .toList();
    }

    /**
     * Clear completed and failed operations from the list.
     */
    public void clearCompleted() {
        Platform.runLater(() -> {
            operations.removeIf(op ->
                    op.getStatus() == OperationStatus.COMPLETED ||
                    op.getStatus() == OperationStatus.FAILED ||
                    op.getStatus() == OperationStatus.CANCELLED);
        });
    }

    /**
     * Clear only failed operations.
     */
    public void clearFailed() {
        Platform.runLater(() -> {
            operations.removeIf(op -> op.getStatus() == OperationStatus.FAILED);
        });
    }

    /**
     * Cancel a specific operation by ID.
     * @param operationId The ID of the operation to cancel
     * @return true if cancellation was requested, false if operation not found or not cancellable
     */
    public boolean cancelOperation(String operationId) {
        Operation operation = operations.stream()
                .filter(op -> op.getId().equals(operationId))
                .findFirst()
                .orElse(null);

        if (operation == null || !operation.canCancel()) {
            return false;
        }

        return cancelOperation(operation);
    }

    /**
     * Cancel a specific operation.
     * @param operation The operation to cancel
     * @return true if cancellation was requested
     */
    public boolean cancelOperation(Operation operation) {
        if (operation == null || !operation.canCancel()) {
            return false;
        }

        log.info("Requesting cancellation for operation: {}", operation.getName());
        operation.requestCancellation();

        // Run custom cancel action if set (e.g. stop a service, interrupt a managed thread)
        Runnable onCancel = operation.getOnCancel();
        if (onCancel != null) {
            try {
                onCancel.run();
            } catch (Exception e) {
                log.error("Error in operation cancel callback", e);
            }
        }

        // Try to interrupt the thread via future
        Future<?> future = operationFutures.get(operation.getId());
        if (future != null) {
            future.cancel(true);
        }

        return true;
    }

    /**
     * Cancel all running operations.
     * @return The number of operations that were requested to cancel
     */
    public int cancelAllRunning() {
        List<Operation> runningOps = operations.stream()
                .filter(Operation::canCancel)
                .toList();

        int cancelled = 0;
        for (Operation op : runningOps) {
            if (cancelOperation(op)) {
                cancelled++;
            }
        }

        log.info("Requested cancellation for {} operations", cancelled);
        return cancelled;
    }

    /**
     * Get all running operations.
     */
    public List<Operation> getRunningOperations() {
        return operations.stream()
                .filter(op -> op.getStatus() == OperationStatus.RUNNING)
                .toList();
    }

    /**
     * Pause a specific operation.
     */
    public boolean pauseOperation(String operationId) {
        Operation operation = operations.stream()
                .filter(op -> op.getId().equals(operationId))
                .findFirst()
                .orElse(null);

        if (operation == null || !operation.canPause()) {
            return false;
        }

        log.info("Pausing operation: {}", operation.getName());
        operation.requestPause();
        return true;
    }

    /**
     * Resume a specific operation.
     */
    public boolean resumeOperation(String operationId) {
        Operation operation = operations.stream()
                .filter(op -> op.getId().equals(operationId))
                .findFirst()
                .orElse(null);

        if (operation == null || !operation.canResume()) {
            return false;
        }

        log.info("Resuming operation: {}", operation.getName());
        operation.requestResume();
        return true;
    }

    /**
     * Get paused operations count.
     */
    public long getPausedCount() {
        return operations.stream()
                .filter(op -> op.getStatus() == OperationStatus.PAUSED)
                .count();
    }

    /**
     * Set callback for operation start.
     */
    public void setOnOperationStarted(Consumer<Operation> callback) {
        this.onOperationStarted = callback;
    }

    /**
     * Set callback for operation completion.
     */
    public void setOnOperationComplete(Consumer<Operation> callback) {
        this.onOperationComplete = callback;
    }

    /**
     * Set callback for operation failure.
     */
    public void setOnOperationFailed(Consumer<Operation> callback) {
        this.onOperationFailed = callback;
    }

    /**
     * Set callback for operation cancellation.
     */
    public void setOnOperationCancelled(Consumer<Operation> callback) {
        this.onOperationCancelled = callback;
    }

    /**
     * Shutdown the executor service.
     */
    public void shutdown() {
        executor.shutdown();
        try {
            if (!executor.awaitTermination(5, TimeUnit.SECONDS)) {
                executor.shutdownNow();
            }
        } catch (InterruptedException e) {
            executor.shutdownNow();
        }
    }

    // ==================== Inner Classes ====================

    public enum OperationType {
        SPF_DMARC("SPF/DMARC", "#17a2b8"),
        DKIM("DKIM", "#6f42c1"),
        IP_RENEWAL("IP Renewal", "#fd7e14"),
        INSTANCE_ACTION("Instance", "#20c997"),
        IP_RELEASE("IP Release", "#dc3545"),
        IP_ASSOCIATION("IP Associate", "#36B37E"),
        IP_DISASSOCIATION("IP Disassociate", "#ff9800"),
        DNS_UPDATE("DNS", "#007bff"),
        PTR_MANAGEMENT("PTR", "#e83e8c"),
        DISCOVERY("Discovery", "#6c757d"),
        OTHER("Other", "#6c757d");

        private final String displayName;
        private final String color;

        OperationType(String displayName, String color) {
            this.displayName = displayName;
            this.color = color;
        }

        public String getDisplayName() {
            return displayName;
        }

        public String getColor() {
            return color;
        }
    }

    public enum OperationStatus {
        PENDING("Pending", "#6c757d", "⏳"),
        RUNNING("Running", "#007bff", "⚡"),
        PAUSED("Paused", "#ff9900", "⏸"),
        COMPLETED("Completed", "#28a745", "✓"),
        FAILED("Failed", "#dc3545", "✗"),
        CANCELLED("Cancelled", "#ffc107", "⊘"),
        STOPPED("Stopped", "#6c757d", "⏹");

        private final String displayName;
        private final String color;
        private final String icon;

        OperationStatus(String displayName, String color, String icon) {
            this.displayName = displayName;
            this.color = color;
            this.icon = icon;
        }

        public String getDisplayName() {
            return displayName;
        }

        public String getColor() {
            return color;
        }

        public String getIcon() {
            return icon;
        }
    }

    /**
     * Log level for operation log entries.
     */
    public enum LogLevel {
        INFO("INFO", "#4fc3f7"),      // Light blue
        SUCCESS("SUCCESS", "#4caf50"), // Green
        WARN("WARN", "#ff9800"),       // Orange
        ERROR("ERROR", "#f44336"),     // Red
        DEBUG("DEBUG", "#9e9e9e"),     // Gray
        PHASE("PHASE", "#ce93d8");     // Purple - for phase changes

        private final String label;
        private final String color;

        LogLevel(String label, String color) {
            this.label = label;
            this.color = color;
        }

        public String getLabel() {
            return label;
        }

        public String getColor() {
            return color;
        }
    }

    /**
     * A structured log entry with timestamp, level, and message.
     */
    public static class LogEntry {
        private final LocalDateTime timestamp;
        private final LogLevel level;
        private final String message;

        public LogEntry(LogLevel level, String message) {
            this.timestamp = LocalDateTime.now();
            this.level = level;
            this.message = message;
        }

        public LocalDateTime getTimestamp() {
            return timestamp;
        }

        public LogLevel getLevel() {
            return level;
        }

        public String getMessage() {
            return message;
        }

        public String getFormattedTimestamp() {
            return timestamp.format(TIME_FORMAT);
        }

        /**
         * Get formatted log line for display: [HH:mm:ss] [LEVEL] message
         */
        public String getFormattedLine() {
            return String.format("[%s] [%s] %s", getFormattedTimestamp(), level.getLabel(), message);
        }

        /**
         * Get formatted log line with ANSI-style color markers for rich text display.
         * Format: timestamp|level|color|message
         */
        public String getColoredLine() {
            return String.format("%s|%s|%s|%s", getFormattedTimestamp(), level.getLabel(), level.getColor(), message);
        }

        @Override
        public String toString() {
            return getFormattedLine();
        }
    }

    /**
     * Structured result entry for per-item operation results.
     * Used by IP Renewal, PTR, SPF operations to track per-IP outcomes.
     */
    public static class ResultEntry {
        private final String serverName;
        private final String publicIp;
        private final String privateIp;
        private final boolean success;
        private String ptrHostname;
        private String ptrDomain;
        private String spfSubdomain;
        private String spfDomain;
        private String dkimSelector;
        private String error;
        private String phase;
        private final LocalDateTime timestamp;

        public ResultEntry(String serverName, String publicIp, boolean success) {
            this.serverName = serverName;
            this.publicIp = publicIp;
            this.privateIp = null;
            this.success = success;
            this.timestamp = LocalDateTime.now();
        }

        public ResultEntry(String serverName, String publicIp, String privateIp, boolean success) {
            this.serverName = serverName;
            this.publicIp = publicIp;
            this.privateIp = privateIp;
            this.success = success;
            this.timestamp = LocalDateTime.now();
        }

        public String getServerName() { return serverName; }
        public String getPublicIp() { return publicIp; }
        public String getPrivateIp() { return privateIp; }
        public boolean isSuccess() { return success; }
        public String getPtrHostname() { return ptrHostname; }
        public void setPtrHostname(String v) { this.ptrHostname = v; }
        public String getPtrDomain() { return ptrDomain; }
        public void setPtrDomain(String v) { this.ptrDomain = v; }
        public String getSpfSubdomain() { return spfSubdomain; }
        public void setSpfSubdomain(String v) { this.spfSubdomain = v; }
        public String getSpfDomain() { return spfDomain; }
        public void setSpfDomain(String v) { this.spfDomain = v; }
        public String getDkimSelector() { return dkimSelector; }
        public void setDkimSelector(String v) { this.dkimSelector = v; }
        public String getError() { return error; }
        public void setError(String v) { this.error = v; }
        public String getPhase() { return phase; }
        public void setPhase(String v) { this.phase = v; }
        public LocalDateTime getTimestamp() { return timestamp; }

        /**
         * Format as a copyable summary line.
         */
        public String toCopyString() {
            StringBuilder sb = new StringBuilder();
            sb.append(serverName != null ? serverName : "").append("\t");
            sb.append(publicIp != null ? publicIp : "").append("\t");
            sb.append(ptrHostname != null ? ptrHostname : "").append("\t");
            sb.append(ptrDomain != null ? ptrDomain : "").append("\t");
            sb.append(spfSubdomain != null ? spfSubdomain : "").append("\t");
            sb.append(spfDomain != null ? spfDomain : "").append("\t");
            sb.append(success ? "OK" : "FAILED");
            if (error != null) sb.append("\t").append(error);
            return sb.toString();
        }
    }

    /**
     * Represents a single operation being tracked.
     */
    public static class Operation {
        // Caps chosen to bound per-Op retention at ~2MB worst case (1000 log
        // entries × ~1KB avg). Hit under 5% of realistic workloads; bulk ops
        // that exceed get their oldest 10% trimmed (see addLog below).
        private static final int MAX_ERRORS = 200;
        private static final int MAX_WARNINGS = 200;
        private static final int MAX_LOGS = 1000;
        private static final int MAX_RESULTS = 500;

        private final String id;
        private final String name;
        private final OperationType type;
        private final LocalDateTime startTime;
        private LocalDateTime endTime;
        private final List<String> errors = new java.util.concurrent.CopyOnWriteArrayList<>();
        private final List<String> warnings = new java.util.concurrent.CopyOnWriteArrayList<>();
        private final List<String> logs = new java.util.concurrent.CopyOnWriteArrayList<>();
        private final List<LogEntry> structuredLogs = new java.util.concurrent.CopyOnWriteArrayList<>();
        private String accountId;
        private String accountName;
        private String roleName;
        private String username;
        private volatile boolean cancellationRequested = false;
        private volatile boolean pauseRequested = false;
        private volatile Runnable onCancel;
        private volatile Runnable onPause;
        private volatile Runnable onResume;
        private String currentPhase = "";
        private int processedItems = 0;
        private int totalItems = 0;

        // Structured per-item results (for IP renewal, PTR, SPF operations)
        private final List<ResultEntry> results = new java.util.concurrent.CopyOnWriteArrayList<>();

        // ETA tracking
        private LocalDateTime lastProgressTime;
        private double lastProgressValue = 0;
        private long estimatedSecondsRemaining = -1;

        private final ObjectProperty<OperationStatus> status = new SimpleObjectProperty<>(OperationStatus.PENDING);
        private final StringProperty message = new SimpleStringProperty("");
        private final DoubleProperty progress = new SimpleDoubleProperty(-1);
        private final IntegerProperty errorCount = new SimpleIntegerProperty(0);
        private final BooleanProperty cancellable = new SimpleBooleanProperty(true);
        private final StringProperty etaProperty = new SimpleStringProperty("");

        public Operation(String name, OperationType type) {
            this.id = UUID.randomUUID().toString();
            this.name = name;
            this.type = type;
            this.startTime = LocalDateTime.now();
            this.lastProgressTime = this.startTime;
        }

        public String getId() {
            return id;
        }

        public String getName() {
            return name;
        }

        public OperationType getType() {
            return type;
        }

        public LocalDateTime getStartTime() {
            return startTime;
        }

        public LocalDateTime getEndTime() {
            return endTime;
        }

        public void setEndTime(LocalDateTime endTime) {
            this.endTime = endTime;
        }

        public String getStartTimeFormatted() {
            return startTime.format(TIME_FORMAT);
        }

        public String getEndTimeFormatted() {
            return endTime != null ? endTime.format(TIME_FORMAT) : "";
        }

        public String getAccountId() {
            return accountId;
        }

        public void setAccountId(String accountId) {
            this.accountId = accountId;
        }

        public String getAccountName() {
            return accountName;
        }

        public void setAccountName(String accountName) {
            this.accountName = accountName;
        }

        public String getRoleName() {
            return roleName;
        }

        public void setRoleName(String roleName) {
            this.roleName = roleName;
        }

        public String getUsername() {
            return username;
        }

        public void setUsername(String username) {
            this.username = username;
        }

        public String getDuration() {
            LocalDateTime end = endTime != null ? endTime : LocalDateTime.now();
            Duration duration = Duration.between(startTime, end);
            long seconds = duration.getSeconds();
            if (seconds < 60) {
                return seconds + "s";
            } else if (seconds < 3600) {
                return (seconds / 60) + "m " + (seconds % 60) + "s";
            } else {
                return (seconds / 3600) + "h " + ((seconds % 3600) / 60) + "m";
            }
        }

        public OperationStatus getStatus() {
            return status.get();
        }

        public void setStatus(OperationStatus status) {
            onFx(() -> this.status.set(status));
        }

        public ObjectProperty<OperationStatus> statusProperty() {
            return status;
        }

        public String getMessage() {
            return message.get();
        }

        public void setMessage(String message) {
            onFx(() -> this.message.set(message));
        }

        public StringProperty messageProperty() {
            return message;
        }

        public double getProgress() {
            return progress.get();
        }

        public void setProgress(double newProgress) {
            // Calculate ETA based on progress rate
            LocalDateTime now = LocalDateTime.now();
            double currentProgress = this.progress.get();

            if (newProgress > 0 && newProgress > currentProgress && currentProgress >= 0) {
                double progressDelta = newProgress - lastProgressValue;
                if (progressDelta > 0) {
                    long elapsedMs = Duration.between(lastProgressTime, now).toMillis();
                    if (elapsedMs > 0) {
                        // Calculate rate: progress per millisecond
                        double rate = progressDelta / elapsedMs;
                        // Remaining progress to reach 100%
                        double remaining = 100.0 - newProgress;
                        // Estimated time in seconds
                        if (rate > 0) {
                            estimatedSecondsRemaining = (long) (remaining / rate / 1000);
                            onFx(() -> etaProperty.set(formatEta(estimatedSecondsRemaining)));
                        }
                    }
                }
                lastProgressTime = now;
                lastProgressValue = newProgress;
            }

            onFx(() -> this.progress.set(newProgress));
        }

        /**
         * Format ETA seconds into human-readable string.
         */
        private String formatEta(long seconds) {
            if (seconds < 0) return "";
            if (seconds < 60) return seconds + "s remaining";
            if (seconds < 3600) return (seconds / 60) + "m " + (seconds % 60) + "s remaining";
            return (seconds / 3600) + "h " + ((seconds % 3600) / 60) + "m remaining";
        }

        /**
         * Get estimated time remaining.
         */
        public String getEta() {
            return etaProperty.get();
        }

        /**
         * Get ETA property for binding.
         */
        public StringProperty etaProperty() {
            return etaProperty;
        }

        /**
         * Get estimated seconds remaining.
         */
        public long getEstimatedSecondsRemaining() {
            return estimatedSecondsRemaining;
        }

        public DoubleProperty progressProperty() {
            return progress;
        }

        public boolean isRunning() {
            return status.get() == OperationStatus.RUNNING;
        }

        public boolean isComplete() {
            return status.get() == OperationStatus.COMPLETED;
        }

        public boolean isFailed() {
            return status.get() == OperationStatus.FAILED;
        }

        public boolean isCancelled() {
            return status.get() == OperationStatus.CANCELLED;
        }

        public boolean isFinished() {
            OperationStatus s = status.get();
            return s == OperationStatus.COMPLETED || s == OperationStatus.FAILED || s == OperationStatus.CANCELLED || s == OperationStatus.STOPPED;
        }

        /**
         * Set a callback to run when cancellation is requested (e.g. stop a service, interrupt a thread).
         */
        public void setOnCancel(Runnable onCancel) {
            this.onCancel = onCancel;
        }

        public Runnable getOnCancel() {
            return onCancel;
        }

        /**
         * Request cancellation of this operation.
         * The operation will be cancelled at the next cancellation check point.
         */
        public void requestCancellation() {
            this.cancellationRequested = true;
        }

        /**
         * Check if cancellation has been requested.
         */
        public boolean isCancellationRequested() {
            return cancellationRequested;
        }

        /**
         * Check if this operation can be cancelled (only running operations can be cancelled).
         */
        public boolean canCancel() {
            return isRunning() && cancellable.get();
        }

        /**
         * Set whether this operation can be cancelled.
         */
        public void setCancellable(boolean cancellable) {
            onFx(() -> this.cancellable.set(cancellable));
        }

        public boolean isCancellable() {
            return cancellable.get();
        }

        public BooleanProperty cancellableProperty() {
            return cancellable;
        }

        // Error tracking (capped to prevent unbounded growth)
        public void addError(String error) {
            if (error != null && !error.isEmpty()) {
                if (errors.size() >= MAX_ERRORS) return; // Cap reached
                Platform.runLater(() -> {
                    if (errors.size() < MAX_ERRORS) {
                        errors.add(error);
                        errorCount.set(errors.size());
                    }
                });
            }
        }

        public void addWarning(String warning) {
            if (warning != null && !warning.isEmpty() && warnings.size() < MAX_WARNINGS) {
                warnings.add(warning);
            }
        }

        public List<String> getErrors() {
            return new ArrayList<>(errors);
        }

        public List<String> getWarnings() {
            return new ArrayList<>(warnings);
        }

        // Structured results (per-IP operation outcomes)

        public void addResult(ResultEntry result) {
            if (result != null && results.size() < MAX_RESULTS) results.add(result);
        }

        public List<ResultEntry> getResults() {
            return new ArrayList<>(results);
        }

        public boolean hasResults() {
            return !results.isEmpty();
        }

        /**
         * Get all results as a tab-separated copyable string with header.
         */
        public String getResultsAsCopyText() {
            if (results.isEmpty()) return "";
            StringBuilder sb = new StringBuilder();
            sb.append("Server\tPublic IP\tPTR Hostname\tPTR Domain\tSPF Subdomain\tSPF Domain\tStatus\tError\n");
            for (ResultEntry r : results) {
                sb.append(r.toCopyString()).append("\n");
            }
            return sb.toString();
        }

        public int getErrorCount() {
            return errorCount.get();
        }

        public IntegerProperty errorCountProperty() {
            return errorCount;
        }

        public boolean hasErrors() {
            return !errors.isEmpty();
        }

        public boolean hasWarnings() {
            return !warnings.isEmpty();
        }

        public String getErrorsSummary() {
            if (errors.isEmpty()) return "";
            if (errors.size() == 1) return errors.get(0);
            return errors.size() + " errors occurred";
        }

        public String getFullErrorReport() {
            if (errors.isEmpty()) return "No errors";
            StringBuilder sb = new StringBuilder();
            sb.append("Operation: ").append(name).append("\n");
            sb.append("Type: ").append(type.getDisplayName()).append("\n");
            sb.append("Started: ").append(startTime.format(DATETIME_FORMAT)).append("\n");
            if (endTime != null) {
                sb.append("Ended: ").append(endTime.format(DATETIME_FORMAT)).append("\n");
            }
            sb.append("Duration: ").append(getDuration()).append("\n");
            sb.append("\nErrors (").append(errors.size()).append("):\n");
            for (int i = 0; i < errors.size(); i++) {
                sb.append("  ").append(i + 1).append(". ").append(errors.get(i)).append("\n");
            }
            if (!warnings.isEmpty()) {
                sb.append("\nWarnings (").append(warnings.size()).append("):\n");
                for (int i = 0; i < warnings.size(); i++) {
                    sb.append("  ").append(i + 1).append(". ").append(warnings.get(i)).append("\n");
                }
            }
            return sb.toString();
        }

        // ==================== Pause/Resume Support ====================

        /**
         * Request pause of this operation.
         */
        public void requestPause() {
            if (status.get() == OperationStatus.RUNNING) {
                this.pauseRequested = true;
                onFx(() -> status.set(OperationStatus.PAUSED));
                if (onPause != null) {
                    try {
                        onPause.run();
                    } catch (Exception e) {
                        log.error("Error in pause callback", e);
                    }
                }
            }
        }

        /**
         * Request resume of this operation.
         */
        public void requestResume() {
            if (status.get() == OperationStatus.PAUSED) {
                this.pauseRequested = false;
                onFx(() -> status.set(OperationStatus.RUNNING));
                if (onResume != null) {
                    try {
                        onResume.run();
                    } catch (Exception e) {
                        log.error("Error in resume callback", e);
                    }
                }
            }
        }

        /**
         * Check if pause has been requested.
         */
        public boolean isPauseRequested() {
            return pauseRequested;
        }

        /**
         * Check if operation is paused.
         */
        public boolean isPaused() {
            return status.get() == OperationStatus.PAUSED;
        }

        /**
         * Check if operation can be paused.
         */
        public boolean canPause() {
            return status.get() == OperationStatus.RUNNING && onPause != null;
        }

        /**
         * Check if operation can be resumed.
         */
        public boolean canResume() {
            return status.get() == OperationStatus.PAUSED;
        }

        /**
         * Set callback for pause.
         */
        public void setOnPause(Runnable onPause) {
            this.onPause = onPause;
        }

        /**
         * Set callback for resume.
         */
        public void setOnResume(Runnable onResume) {
            this.onResume = onResume;
        }

        // ==================== Progress Details ====================

        /**
         * Set current phase description.
         */
        public void setCurrentPhase(String phase) {
            this.currentPhase = phase;
        }

        /**
         * Get current phase description.
         */
        public String getCurrentPhase() {
            return currentPhase;
        }

        /**
         * Set progress item counts and calculate percentage (0-100).
         */
        public void setItemProgress(int processed, int total) {
            this.processedItems = processed;
            this.totalItems = total;
            if (total > 0) {
                // Progress is stored as 0-100 (percentage)
                setProgress((processed * 100.0) / total);
            }
        }

        /**
         * Get processed items count.
         */
        public int getProcessedItems() {
            return processedItems;
        }

        /**
         * Get total items count.
         */
        public int getTotalItems() {
            return totalItems;
        }

        /**
         * Get progress text (e.g., "36/60" or "50%").
         * Note: progress is stored as percentage (0-100), not normalized (0-1).
         */
        public String getProgressText() {
            if (totalItems > 0) {
                return processedItems + "/" + totalItems;
            }
            double p = progress.get();
            if (p >= 0) {
                return String.format("%.0f%%", p);  // p is already 0-100
            }
            return "";
        }

        // ==================== Logging ====================

        /**
         * Add a log entry with default INFO level.
         */
        public void addLog(String message) {
            addLog(LogLevel.INFO, message);
        }

        /**
         * Add a log entry with specified level.
         */
        public void addLog(LogLevel level, String message) {
            if (message != null && !message.isEmpty()) {
                LogEntry entry = new LogEntry(level, message);
                // Cap structuredLogs to prevent unbounded growth
                if (structuredLogs.size() >= MAX_LOGS) {
                    // Remove oldest 10% to avoid frequent single-element removals (O(n) on COW list)
                    int toRemove = MAX_LOGS / 10;
                    structuredLogs.subList(0, toRemove).clear();
                }
                structuredLogs.add(entry);
                if (logs.size() >= MAX_LOGS) {
                    int toRemove = MAX_LOGS / 10;
                    logs.subList(0, toRemove).clear();
                }
                logs.add(entry.getFormattedLine());
            }
        }

        /**
         * Add an INFO log entry.
         */
        public void logInfo(String message) {
            addLog(LogLevel.INFO, message);
        }

        /**
         * Add a SUCCESS log entry.
         */
        public void logSuccess(String message) {
            addLog(LogLevel.SUCCESS, message);
        }

        /**
         * Add a WARNING log entry.
         */
        public void logWarn(String message) {
            addLog(LogLevel.WARN, message);
        }

        /**
         * Add an ERROR log entry.
         */
        public void logError(String message) {
            addLog(LogLevel.ERROR, message);
        }

        /**
         * Add a PHASE log entry (for phase transitions).
         */
        public void logPhase(String message) {
            addLog(LogLevel.PHASE, message);
        }

        /**
         * Add a DEBUG log entry.
         */
        public void logDebug(String message) {
            addLog(LogLevel.DEBUG, message);
        }

        /**
         * Get all log entries (formatted strings for backward compatibility).
         */
        public List<String> getLogs() {
            return new ArrayList<>(logs);
        }

        /**
         * Get all structured log entries.
         */
        public List<LogEntry> getStructuredLogs() {
            return new ArrayList<>(structuredLogs);
        }

        /**
         * Free transient per-operation buffers (logs, structured logs, results,
         * errors/warnings) to drop heap footprint. Called by the OperationManager's
         * log trimmer a while after the op reaches a terminal state. The Operation
         * remains in the list so history UIs can still render name/status/duration
         * — only the large collections are cleared.
         */
        public void trimTransientBuffers() {
            logs.clear();
            structuredLogs.clear();
            results.clear();
            // Keep errors.get(0) for display if present — but cap at 3.
            if (errors.size() > 3) {
                List<String> keep = new ArrayList<>(errors.subList(0, 3));
                errors.clear();
                errors.addAll(keep);
            }
            warnings.clear();
        }

        /**
         * Get full operation report including logs.
         */
        public String getFullReport() {
            StringBuilder sb = new StringBuilder();
            sb.append("═══════════════════════════════════════\n");
            sb.append("OPERATION REPORT\n");
            sb.append("═══════════════════════════════════════\n\n");
            sb.append("Name: ").append(name).append("\n");
            sb.append("Type: ").append(type.getDisplayName()).append("\n");
            sb.append("Status: ").append(status.get().getDisplayName()).append("\n");
            sb.append("Started: ").append(startTime.format(DATETIME_FORMAT)).append("\n");
            if (endTime != null) {
                sb.append("Ended: ").append(endTime.format(DATETIME_FORMAT)).append("\n");
            }
            sb.append("Duration: ").append(getDuration()).append("\n");
            if (totalItems > 0) {
                sb.append("Progress: ").append(processedItems).append("/").append(totalItems).append("\n");
            }
            if (currentPhase != null && !currentPhase.isEmpty()) {
                sb.append("Current Phase: ").append(currentPhase).append("\n");
            }

            if (!errors.isEmpty()) {
                sb.append("\n═══ ERRORS (").append(errors.size()).append(") ═══\n");
                for (int i = 0; i < errors.size(); i++) {
                    sb.append(i + 1).append(". ").append(errors.get(i)).append("\n");
                }
            }

            if (!warnings.isEmpty()) {
                sb.append("\n═══ WARNINGS (").append(warnings.size()).append(") ═══\n");
                for (int i = 0; i < warnings.size(); i++) {
                    sb.append(i + 1).append(". ").append(warnings.get(i)).append("\n");
                }
            }

            if (!logs.isEmpty()) {
                sb.append("\n═══ ACTIVITY LOG ═══\n");
                for (String log : logs) {
                    sb.append(log).append("\n");
                }
            }

            return sb.toString();
        }
    }

    /**
     * Result of an operation.
     */
    public static class OperationResult {
        private final boolean success;
        private final String message;
        private final Object data;
        private final List<String> errors;

        private OperationResult(boolean success, String message, Object data, List<String> errors) {
            this.success = success;
            this.message = message;
            this.data = data;
            this.errors = errors;
        }

        public static OperationResult success(String message) {
            return new OperationResult(true, message, null, null);
        }

        public static OperationResult success(String message, Object data) {
            return new OperationResult(true, message, data, null);
        }

        public static OperationResult failure(String message) {
            return new OperationResult(false, message, null, null);
        }

        public static OperationResult failure(String message, List<String> errors) {
            return new OperationResult(false, message, null, errors);
        }

        public static OperationResult partial(String message, List<String> errors) {
            return new OperationResult(false, message, null, errors);
        }

        public boolean isSuccess() {
            return success;
        }

        public String getMessage() {
            return message;
        }

        public Object getData() {
            return data;
        }

        public List<String> getErrors() {
            return errors;
        }
    }
}
