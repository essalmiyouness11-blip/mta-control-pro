package com.agency.mtacontrol.security;

import javafx.application.Platform;
import javafx.beans.property.*;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Manages the current user session with permission checking and audit logging.
 * Thread-safe singleton that provides reactive bindings for UI integration.
 *
 * Usage:
 *   UserSession.getInstance().requirePermission(Permission.IP_ALLOCATE);
 *   if (UserSession.getInstance().hasPermission(Permission.DNS_MANAGE)) { ... }
 */
public class UserSession {

    private static final Logger log = LoggerFactory.getLogger(UserSession.class);

    // Singleton instance
    private static UserSession instance;

    // Current session state
    private final ObjectProperty<UserLicense> currentLicense = new SimpleObjectProperty<>();
    private final BooleanProperty authenticated = new SimpleBooleanProperty(false);
    private final StringProperty username = new SimpleStringProperty("");
    private final StringProperty displayName = new SimpleStringProperty("");
    private final ObjectProperty<Role> role = new SimpleObjectProperty<>(Role.VIEWER);
    private final StringProperty machineId = new SimpleStringProperty("");

    // Session metadata
    private Instant sessionStart;
    private String sessionId;

    /**
     * Per-user encryption key (v2 architecture). 256-bit AES key loaded at
     * login time from the user's personal.key.enc (see PersonalKeyService).
     * Used to encrypt/decrypt this user's workspace.enc and personal-vault.enc.
     *
     * <p>Null before login or if personal-key operations failed at login.
     * Wiped and nulled on endSession() to limit exposure in heap dumps.
     *
     * <p>Only populated on PREVIEW channel builds. STABLE builds leave this
     * null and continue using master-password encryption.
     */
    private byte[] personalKey;

    /**
     * Team-wide activity encryption key (v2 architecture). 256-bit AES key
     * derived deterministically from the master password at login via
     * PBKDF2 with a fixed team-activity salt. Every teammate with the same
     * master password derives the same key, so the activity stream is
     * encrypted under one team key that any member (or admin) can decrypt.
     *
     * <p>Separate from {@link #personalKey} deliberately: personal key is
     * per-user and protects files admins must break-glass to read;
     * activity key is team-wide and protects the shared monitoring stream.
     *
     * <p>Null before login. Wiped and nulled on endSession().
     */
    private byte[] teamActivityKey;

    // Audit log (in-memory, can be persisted)
    private final ObservableList<AuditEntry> auditLog = FXCollections.observableArrayList();
    private static final int MAX_AUDIT_ENTRIES = 1000;

    // Permission denied handlers
    private final CopyOnWriteArrayList<Consumer<PermissionDeniedException>> permissionDeniedHandlers =
            new CopyOnWriteArrayList<>();

    // Session expiry monitoring
    private ScheduledExecutorService sessionMonitor;
    private final CopyOnWriteArrayList<Consumer<SessionExpiryEvent>> sessionExpiryHandlers =
            new CopyOnWriteArrayList<>();
    private static final Duration SESSION_CHECK_INTERVAL = Duration.ofMinutes(1);
    private static final Duration EXPIRY_WARNING_THRESHOLD = Duration.ofMinutes(15);
    private volatile Instant lastActivity = Instant.now();
    private Duration inactivityTimeout = Duration.ofHours(8); // Default 8 hours inactivity timeout
    private boolean expiryWarningShown = false;

    private UserSession() {
        this.machineId.set(LicenseManager.getMachineId());
    }

    /**
     * Get singleton instance.
     */
    public static synchronized UserSession getInstance() {
        if (instance == null) {
            instance = new UserSession();
        }
        return instance;
    }

    /**
     * Start a new session with a validated license.
     */
    public void startSession(UserLicense license) {
        if (license == null) {
            throw new IllegalArgumentException("License cannot be null");
        }
        if (!license.isSignatureValid()) {
            throw new SecurityException("Cannot start session with invalid license");
        }
        if (license.isExpired()) {
            throw new SecurityException("Cannot start session with expired license");
        }

        this.currentLicense.set(license);
        this.authenticated.set(true);
        this.username.set(license.getUsername());
        this.displayName.set(license.getDisplayName() != null ? license.getDisplayName() : license.getUsername());
        this.role.set(license.getRole());
        this.sessionStart = Instant.now();
        this.sessionId = java.util.UUID.randomUUID().toString();
        this.lastActivity = Instant.now();
        this.expiryWarningShown = false;

        // Start session monitoring
        startSessionMonitor();

        audit(AuditAction.LOGIN, "Session started for user: " + license.getUsername());
        log.info("Session started for user: {} with role: {}", license.getUsername(), license.getRole());

        // Activity stream: tell the team who's here. Fires on a delay
        // because bootstrapForLogin (which derives the team activity key)
        // runs AFTER this method. If we emit here directly the call bails
        // at the activityKey==null guard and session.login never reaches
        // S3. 2-second defer gives bootstrap time to complete.
        final String finalUser = license.getUsername();
        final String finalRole = String.valueOf(license.getRole());
        com.agency.mtacontrol.service.ThreadPoolManager.get().scheduler().schedule(() -> {
            try {
                com.agency.mtacontrol.service.sync.ActivityStreamService.recordEvent(
                        "session.login", finalUser,
                        java.util.Map.of("role", finalRole));
            } catch (Throwable ignored) {}
        }, 2, TimeUnit.SECONDS);

        // Start presence heartbeats so other clients see this user online.
        try {
            com.agency.mtacontrol.service.sync.PresenceService.get().start();
        } catch (Throwable ignored) {}

        // Diagnostic: log team activity key state AFTER bootstrap runs.
        // startSession fires before PersonalKeyBootstrap, so we defer the
        // read by a few seconds. If the keys still read null here, the
        // v2 personal-key path really failed and activity events won't
        // publish.
        com.agency.mtacontrol.service.ThreadPoolManager.get().scheduler().schedule(() -> {
            log.info("Activity-stream state (post-bootstrap): teamActivityKey={}, personalKey={}, syncHookEnabled={}",
                    teamActivityKey != null ? "derived" : "NULL (events will NOT publish)",
                    personalKey != null ? "set" : "null",
                    com.agency.mtacontrol.service.sync.PersonalFileSyncHook.isEnabled());
        }, 3, TimeUnit.SECONDS);

        // Break-glass awareness: once sync has had a few seconds to warm
        // up, scan the activity stream for any admin access that targeted
        // this user. If anything is there, surface a toast so the user
        // is never in the dark about admins reading their data.
        com.agency.mtacontrol.service.ThreadPoolManager.get().scheduler().schedule(() -> {
            try {
                String summary = com.agency.mtacontrol.service.sync.UserBreakGlassAuditFeed
                        .loginBannerSummary();
                if (summary != null) {
                    Platform.runLater(() -> {
                        try {
                            com.agency.mtacontrol.ui.components.ToastNotification.warning(summary);
                        } catch (Throwable ignored) {}
                    });
                }
            } catch (Throwable ignored) {}
        }, 5, TimeUnit.SECONDS);

        // Re-evaluate per-user visibility filters so any ops/history left in-memory
        // from a previous session are hidden/shown against the new identity.
        try {
            com.agency.mtacontrol.service.OperationManager.getInstance().refreshCurrentUserFilter();
        } catch (Throwable ignored) {}

        // Pull any remote notifications first, then capture unread count for
        // the login banner. Fire-and-forget; the banner's visibility is bound
        // to the resulting count so late-arriving pulls also wake it up.
        try {
            com.agency.mtacontrol.service.notifications.CrossMachineNotificationSync
                    .get().pullNow();
        } catch (Throwable ignored) {}
        try {
            com.agency.mtacontrol.ui.components.notifications.UnreadNotificationBanner
                    .refreshForCurrentSession();
        } catch (Throwable ignored) {}
    }

    /**
     * End the current session.
     */
    public void endSession() {
        stopSessionMonitor();

        if (authenticated.get()) {
            String user = username.get();
            audit(AuditAction.LOGOUT, "Session ended for user: " + user);
            log.info("Session ended for user: {}", user);

            // Activity stream: emit BEFORE clearing session state so the
            // event carries actor/sessionId. Swallows errors — logout must
            // never fail on telemetry.
            try {
                com.agency.mtacontrol.service.sync.ActivityStreamService.recordEvent(
                        "session.logout", user);
            } catch (Throwable ignored) {}

            // Stop presence heartbeats + delete our own presence object
            // so other clients see us go offline promptly.
            try {
                com.agency.mtacontrol.service.sync.PresenceService.get().stop();
            } catch (Throwable ignored) {}
        }

        this.currentLicense.set(null);
        this.authenticated.set(false);
        this.username.set("");
        this.displayName.set("");
        this.role.set(Role.VIEWER);
        this.sessionStart = null;
        this.sessionId = null;
        this.expiryWarningShown = false;

        // Wipe the v2 personal key from memory and drop the reference, so a
        // subsequent heap dump can't recover it and the next login starts
        // clean. Safe no-op if never set (STABLE builds, failed init).
        if (this.personalKey != null) {
            com.agency.mtacontrol.security.PersonalKeyService.wipe(this.personalKey);
            this.personalKey = null;
        }
        if (this.teamActivityKey != null) {
            com.agency.mtacontrol.security.PersonalKeyService.wipe(this.teamActivityKey);
            this.teamActivityKey = null;
        }

        try {
            com.agency.mtacontrol.service.OperationManager.getInstance().refreshCurrentUserFilter();
        } catch (Throwable ignored) {}

        // Reset per-session banner state so the next login re-evaluates unread count
        try {
            com.agency.mtacontrol.ui.components.notifications.UnreadNotificationBanner
                    .resetSessionState();
        } catch (Throwable ignored) {}
    }

    // ==================== Session Monitoring ====================

    /**
     * Start session expiry monitoring.
     * Should be called after successful login.
     */
    public void startSessionMonitor() {
        stopSessionMonitor(); // Stop any existing monitor

        sessionMonitor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "SessionMonitor");
            t.setDaemon(true);
            return t;
        });

        sessionMonitor.scheduleAtFixedRate(
                this::checkSessionExpiry,
                SESSION_CHECK_INTERVAL.toMillis(),
                SESSION_CHECK_INTERVAL.toMillis(),
                TimeUnit.MILLISECONDS
        );

        log.debug("Session monitor started");
    }

    /**
     * Stop session expiry monitoring.
     */
    private void stopSessionMonitor() {
        if (sessionMonitor != null && !sessionMonitor.isShutdown()) {
            sessionMonitor.shutdownNow();
            sessionMonitor = null;
            log.debug("Session monitor stopped");
        }
    }

    /**
     * Check if session has expired or is about to expire.
     */
    private void checkSessionExpiry() {
        try {
            UserLicense license = currentLicense.get();
            if (license == null || !authenticated.get()) {
                return;
            }

            // Check license expiry
            if (license.isExpired()) {
                log.warn("License has expired for user: {}", username.get());
                stopSessionMonitor();
                fireSessionExpiryEvent(new SessionExpiryEvent(
                        SessionExpiryEvent.Type.EXPIRED,
                        Duration.ZERO,
                        "Your license has expired. Please contact administrator."
                ));
                return;
            }

            // Check for upcoming expiry warning
            Instant expiresAt = license.getExpiresAt();
            if (expiresAt != null && !expiryWarningShown) {
                Duration remaining = Duration.between(Instant.now(), expiresAt);
                if (remaining.compareTo(EXPIRY_WARNING_THRESHOLD) <= 0 && !remaining.isNegative()) {
                    expiryWarningShown = true;
                    log.info("License expiring soon for user: {}, remaining: {}", username.get(), remaining);
                    fireSessionExpiryEvent(new SessionExpiryEvent(
                            SessionExpiryEvent.Type.WARNING,
                            remaining,
                            String.format("Your session will expire in %d minutes.", remaining.toMinutes())
                    ));
                }
            }

            // Check inactivity timeout
            Duration inactivityDuration = Duration.between(lastActivity, Instant.now());
            if (inactivityDuration.compareTo(inactivityTimeout) > 0) {
                log.warn("Session timed out due to inactivity for user: {}", username.get());
                // Stop the monitor BEFORE firing event to prevent repeated dialogs
                stopSessionMonitor();
                fireSessionExpiryEvent(new SessionExpiryEvent(
                        SessionExpiryEvent.Type.INACTIVITY,
                        Duration.ZERO,
                        "Session timed out due to inactivity."
                ));
            }

        } catch (Exception e) {
            log.error("Error checking session expiry", e);
        }
    }

    /**
     * Record user activity to reset inactivity timer.
     */
    public void recordActivity() {
        this.lastActivity = Instant.now();
    }

    /**
     * Set inactivity timeout duration.
     */
    public void setInactivityTimeout(Duration timeout) {
        this.inactivityTimeout = timeout;
    }

    /**
     * Get remaining time until inactivity timeout.
     */
    public Duration getRemainingInactivityTime() {
        Duration elapsed = Duration.between(lastActivity, Instant.now());
        Duration remaining = inactivityTimeout.minus(elapsed);
        return remaining.isNegative() ? Duration.ZERO : remaining;
    }

    /**
     * Add session expiry event handler.
     */
    public void addSessionExpiryHandler(Consumer<SessionExpiryEvent> handler) {
        sessionExpiryHandlers.add(handler);
    }

    /**
     * Remove session expiry event handler.
     */
    public void removeSessionExpiryHandler(Consumer<SessionExpiryEvent> handler) {
        sessionExpiryHandlers.remove(handler);
    }

    /**
     * Fire session expiry event to all handlers.
     */
    private void fireSessionExpiryEvent(SessionExpiryEvent event) {
        for (Consumer<SessionExpiryEvent> handler : sessionExpiryHandlers) {
            try {
                Platform.runLater(() -> handler.accept(event));
            } catch (Exception e) {
                log.error("Error in session expiry handler", e);
            }
        }
    }

    /**
     * Check if user has a specific permission.
     */
    public boolean hasPermission(Permission permission) {
        UserLicense license = currentLicense.get();
        if (license != null && authenticated.get()) {
            return license.hasPermission(permission);
        }
        // Fallback to legacy vault-based user via PermissionBridge (hybrid mode)
        return PermissionBridge.hasPermission(permission);
    }

    /**
     * Check if user has any of the specified permissions.
     */
    public boolean hasAnyPermission(Permission... permissions) {
        for (Permission p : permissions) {
            if (hasPermission(p)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Check if user has all of the specified permissions.
     */
    public boolean hasAllPermissions(Permission... permissions) {
        for (Permission p : permissions) {
            if (!hasPermission(p)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Require a permission - throws exception if not granted.
     */
    public void requirePermission(Permission permission) throws PermissionDeniedException {
        if (!hasPermission(permission)) {
            PermissionDeniedException ex = new PermissionDeniedException(permission);
            audit(AuditAction.PERMISSION_DENIED, "Permission denied: " + permission.getCode());

            // Notify handlers
            for (Consumer<PermissionDeniedException> handler : permissionDeniedHandlers) {
                try {
                    handler.accept(ex);
                } catch (Exception e) {
                    log.error("Error in permission denied handler", e);
                }
            }

            throw ex;
        }
    }

    /**
     * Require any of the permissions - throws exception if none granted.
     */
    public void requireAnyPermission(Permission... permissions) throws PermissionDeniedException {
        if (!hasAnyPermission(permissions)) {
            PermissionDeniedException ex = new PermissionDeniedException(
                    "One of the following permissions required: " +
                            java.util.Arrays.stream(permissions)
                                    .map(Permission::getCode)
                                    .reduce((a, b) -> a + ", " + b)
                                    .orElse("none"));
            audit(AuditAction.PERMISSION_DENIED, ex.getMessage());

            for (Consumer<PermissionDeniedException> handler : permissionDeniedHandlers) {
                try {
                    handler.accept(ex);
                } catch (Exception e) {
                    log.error("Error in permission denied handler", e);
                }
            }

            throw ex;
        }
    }

    /**
     * Get all effective permissions for current user.
     */
    public Set<Permission> getEffectivePermissions() {
        UserLicense license = currentLicense.get();
        if (license == null) {
            return java.util.Collections.emptySet();
        }
        return license.getEffectivePermissions();
    }

    /**
     * Add audit entry.
     */
    public void audit(AuditAction action, String details) {
        AuditEntry entry = new AuditEntry(
                Instant.now(),
                username.get(),
                action,
                details,
                machineId.get()
        );

        // Keep audit log bounded
        if (auditLog.size() >= MAX_AUDIT_ENTRIES) {
            auditLog.remove(0);
        }
        auditLog.add(entry);

        // Persist to AuditLogger (file + H2)
        try {
            AuditLogger.getInstance().log(action, details);
        } catch (IllegalStateException ignored) {
            // AuditLogger not yet initialized, skip persistence
        }

        log.debug("AUDIT: {} - {} - {}", action, username.get(), details);
    }

    /**
     * Add handler for permission denied events.
     */
    public void addPermissionDeniedHandler(Consumer<PermissionDeniedException> handler) {
        permissionDeniedHandlers.add(handler);
    }

    /**
     * Remove permission denied handler.
     */
    public void removePermissionDeniedHandler(Consumer<PermissionDeniedException> handler) {
        permissionDeniedHandlers.remove(handler);
    }

    // Observable properties for UI binding

    public ReadOnlyBooleanProperty authenticatedProperty() {
        return authenticated;
    }

    public boolean isAuthenticated() {
        return authenticated.get();
    }

    public ReadOnlyStringProperty usernameProperty() {
        return username;
    }

    public String getUsername() {
        return username.get();
    }

    public ReadOnlyStringProperty displayNameProperty() {
        return displayName;
    }

    public String getDisplayName() {
        return displayName.get();
    }

    public ReadOnlyObjectProperty<Role> roleProperty() {
        return role;
    }

    public Role getRole() {
        return role.get();
    }

    public ReadOnlyObjectProperty<UserLicense> currentLicenseProperty() {
        return currentLicense;
    }

    public UserLicense getCurrentLicense() {
        return currentLicense.get();
    }

    public String getMachineId() {
        return machineId.get();
    }

    public Instant getSessionStart() {
        return sessionStart;
    }

    public String getSessionId() {
        return sessionId;
    }

    /**
     * The per-user encryption key loaded at login (v2 preview). Null on
     * STABLE builds, or if personal-key bootstrap failed. Read-only from
     * outside — the bootstrap code calls {@link #setPersonalKey(byte[])}.
     */
    public byte[] getPersonalKey() {
        return personalKey;
    }

    /** Package-private-ish — only the login bootstrap should set this. */
    public void setPersonalKey(byte[] personalKey) {
        this.personalKey = personalKey;
    }

    /** The team-wide activity encryption key derived at login. Null on
     *  STABLE builds or when derivation failed. */
    public byte[] getTeamActivityKey() {
        return teamActivityKey;
    }

    /** Package-private-ish — only the login bootstrap should set this. */
    public void setTeamActivityKey(byte[] teamActivityKey) {
        this.teamActivityKey = teamActivityKey;
    }

    public ObservableList<AuditEntry> getAuditLog() {
        return auditLog;
    }

    /**
     * Get session duration in human-readable format.
     */
    public String getSessionDuration() {
        if (sessionStart == null) {
            return "No active session";
        }
        long seconds = Instant.now().getEpochSecond() - sessionStart.getEpochSecond();
        long hours = seconds / 3600;
        long minutes = (seconds % 3600) / 60;
        long secs = seconds % 60;

        if (hours > 0) {
            return String.format("%dh %dm %ds", hours, minutes, secs);
        } else if (minutes > 0) {
            return String.format("%dm %ds", minutes, secs);
        } else {
            return String.format("%ds", secs);
        }
    }

    /**
     * Audit action types.
     */
    public enum AuditAction {
        LOGIN("Login"),
        LOGOUT("Logout"),
        PERMISSION_DENIED("Permission Denied"),
        IP_ALLOCATE("IP Allocate"),
        IP_RELEASE("IP Release"),
        IP_RENEW("IP Renew"),
        PTR_SET("PTR Set"),
        PTR_REMOVE("PTR Remove"),
        DNS_UPDATE("DNS Update"),
        CREDENTIAL_ADD("Credential Add"),
        CREDENTIAL_UPDATE("Credential Update"),
        CREDENTIAL_REMOVE("Credential Remove"),
        SETTINGS_CHANGE("Settings Change"),
        LICENSE_CREATE("License Create"),
        LICENSE_REVOKE("License Revoke"),
        OPERATION_START("Operation Start"),
        OPERATION_COMPLETE("Operation Complete"),
        OPERATION_FAILED("Operation Failed"),
        OPERATION_CANCEL("Operation Cancel"),
        // Security audit actions
        VAULT_EXPORT("Vault Export"),
        VAULT_IMPORT("Vault Import"),
        VAULT_IMPORT_FAILED("Vault Import Failed"),
        SECURITY_VIOLATION("Security Violation"),
        SSH_HOST_KEY_MISMATCH("SSH Host Key Mismatch"),
        // Azure audit actions
        AZURE_AUTHORIZATION_DENIED("Azure Authorization Denied"),
        AZURE_SCOPE_VIOLATION("Azure Scope Violation"),
        AZURE_OPERATION_START("Azure Operation Start"),
        AZURE_OPERATION_COMPLETE("Azure Operation Complete"),
        AZURE_OPERATION_FAILED("Azure Operation Failed"),
        // Team Sync audit actions
        TEAM_SYNC_PUSH("Team Sync Push"),
        TEAM_SYNC_PULL("Team Sync Pull"),
        TEAM_SYNC_CONFLICT("Team Sync Conflict"),
        TEAM_SYNC_FORCE_PUSH("Team Sync Force Push"),
        TEAM_SYNC_ENABLED("Team Sync Enabled"),
        TEAM_SYNC_DISABLED("Team Sync Disabled"),
        TEAM_JOIN("Team Join"),
        LOGIN_FAILED("Login Failed"),
        // Destructive operation audit actions
        EC2_TERMINATE("EC2 Terminate"),
        EC2_LAUNCH("EC2 Launch"),
        EC2_START("EC2 Start"),
        EC2_STOP("EC2 Stop"),
        EC2_REBOOT("EC2 Reboot"),
        AZURE_VM_DELETE("Azure VM Delete"),
        MANUAL_SERVER_ADD("Manual Server Add"),
        MANUAL_SERVER_UPDATE("Manual Server Update"),
        MANUAL_SERVER_DELETE("Manual Server Delete"),
        DNS_RECORD_ADD("DNS Record Add"),
        DNS_RECORD_UPDATE("DNS Record Update"),
        DNS_RECORD_DELETE("DNS Record Delete"),
        DMARC_POLICY_SAVE("DMARC Policy Save"),
        // User management audit actions
        USER_CREATE("User Create"),
        USER_DELETE("User Delete"),
        USER_EDIT("User Edit"),
        USER_SUSPEND("User Suspend"),
        USER_REACTIVATE("User Reactivate"),
        USER_PASSWORD_RESET("User Password Reset"),
        PASSWORD_RESET("Password Reset"),
        // Admin oversight actions
        VIEW_TEAM("View Team Dashboard"),
        VIEW_OTHER_WORKSPACE("View Other's Workspace"),
        IMPERSONATION_START("Impersonation Start"),
        IMPERSONATION_END("Impersonation End"),
        IMPERSONATED_ACTION("Impersonated Action"),
        // Per-user workspace actions
        PRESET_SAVE("Preset Saved"),
        PRESET_LOAD("Preset Loaded"),
        PRESET_DELETE("Preset Deleted");

        private final String displayName;

        AuditAction(String displayName) {
            this.displayName = displayName;
        }

        public String getDisplayName() {
            return displayName;
        }
    }

    /**
     * Audit log entry.
     */
    public static class AuditEntry {
        private final Instant timestamp;
        private final String username;
        private final AuditAction action;
        private final String details;
        private final String machineId;

        public AuditEntry(Instant timestamp, String username, AuditAction action,
                          String details, String machineId) {
            this.timestamp = timestamp;
            this.username = username;
            this.action = action;
            this.details = details;
            this.machineId = machineId;
        }

        public Instant getTimestamp() {
            return timestamp;
        }

        public String getUsername() {
            return username;
        }

        public AuditAction getAction() {
            return action;
        }

        public String getDetails() {
            return details;
        }

        public String getMachineId() {
            return machineId;
        }

        public String getTimestampFormatted() {
            return java.time.LocalDateTime.ofInstant(timestamp, java.time.ZoneId.systemDefault())
                    .format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
        }

        @Override
        public String toString() {
            return String.format("[%s] %s - %s: %s",
                    getTimestampFormatted(), username, action.getDisplayName(), details);
        }
    }

    /**
     * Exception thrown when permission is denied.
     */
    public static class PermissionDeniedException extends SecurityException {
        private final Permission requiredPermission;

        public PermissionDeniedException(Permission permission) {
            super("Permission denied: " + permission.getDisplayName() +
                    " (" + permission.getCode() + ")");
            this.requiredPermission = permission;
        }

        public PermissionDeniedException(String message) {
            super(message);
            this.requiredPermission = null;
        }

        public Permission getRequiredPermission() {
            return requiredPermission;
        }
    }

    /**
     * Event fired when session is about to expire or has expired.
     */
    public static class SessionExpiryEvent {
        public enum Type {
            WARNING,      // Session will expire soon
            EXPIRED,      // Session has expired
            INACTIVITY    // Session ended due to inactivity
        }

        private final Type type;
        private final Duration timeRemaining;
        private final String message;

        public SessionExpiryEvent(Type type, Duration timeRemaining, String message) {
            this.type = type;
            this.timeRemaining = timeRemaining;
            this.message = message;
        }

        public Type getType() {
            return type;
        }

        public Duration getTimeRemaining() {
            return timeRemaining;
        }

        public String getMessage() {
            return message;
        }
    }
}
