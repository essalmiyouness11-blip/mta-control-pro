package com.agency.mtacontrol;

import com.agency.mtacontrol.controller.LoginController;
import com.agency.mtacontrol.controller.MainController;
import com.agency.mtacontrol.security.AuditLogger;
import com.agency.mtacontrol.security.MasterPasswordStore;
import com.agency.mtacontrol.security.SessionManager;
import com.agency.mtacontrol.security.UserService;
import com.agency.mtacontrol.security.VaultService;
import com.agency.mtacontrol.service.IPHistoryService;
import com.agency.mtacontrol.service.db.DatabaseService;
import com.agency.mtacontrol.service.NotificationService;
import com.agency.mtacontrol.service.UserPreferencesService;
import com.agency.mtacontrol.model.SyncMetadata;
import com.agency.mtacontrol.service.sync.S3SyncService;
import com.agency.mtacontrol.service.sync.SyncResult;
import com.agency.mtacontrol.service.sync.TeamSyncConfigStore;
import com.agency.mtacontrol.security.Role;
import com.agency.mtacontrol.security.UserSession;
import com.agency.mtacontrol.ui.components.ToastNotification;
import com.agency.mtacontrol.ui.KeyboardShortcutManager;
import com.agency.mtacontrol.ui.ThemeManager;
import com.agency.mtacontrol.ui.components.OperationCenterPanel;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.image.Image;
import javafx.stage.Stage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.concurrent.CompletableFuture;

/**
 * MTA Control Center - Main Application Entry Point
 *
 * A secure desktop application for managing email infrastructure:
 * - AWS EC2 instances with PowerMTA
 * - DNS management (Cloudflare, DeSec, Namecheap, GoDaddy)
 * - IP allocation and rotation
 * - DKIM/SPF/DMARC configuration
 */
public class MtaControlApp extends Application {

    private static final Logger log = LoggerFactory.getLogger(MtaControlApp.class);
    private static final java.util.concurrent.atomic.AtomicBoolean shuttingDown = new java.util.concurrent.atomic.AtomicBoolean(false);

    public static final String APP_NAME = "MTA Control Center";
    public static final String APP_VERSION = "1.4.3";

    private static final int DEFAULT_AUTO_LOCK_MINUTES = 480; // 8 hours

    private VaultService vaultService;
    private UserService userService;
    private SessionManager sessionManager;
    private MasterPasswordStore masterPasswordStore;
    private MainController mainController;
    private com.agency.mtacontrol.security.AuditTipRecorder auditTipRecorder;
    /** Exposed for UI components that show witness status (Team Activity Dashboard). */
    private static volatile com.agency.mtacontrol.security.AuditTipRecorder auditTipRecorderGlobal;
    public static com.agency.mtacontrol.security.AuditTipRecorder getAuditTipRecorder() {
        return auditTipRecorderGlobal;
    }

    // Team Sync
    private S3SyncService s3SyncService;
    private TeamSyncConfigStore syncConfigStore;
    private Path appDataDir;

    /** Process-wide snapshot of the app data dir, mirrored from the
     *  {@code appDataDir} field so late-binding UI code that doesn't
     *  hold an app reference (admin dialogs, diagnostic widgets) can
     *  reach it. Assigned once during startup; null before then. */
    private static volatile Path appDataDirGlobal;
    public static Path getAppDataDir() {
        return appDataDirGlobal;
    }

    private Stage primaryStage;

    @Override
    public void start(Stage stage) {
        this.primaryStage = stage;

        // Wire the idle-mode signal to the primary stage early so any
        // scheduler that spins up during init can respect it. Listeners
        // are attached directly to stage.focusedProperty / iconifiedProperty,
        // so no additional polling runs because of this.
        com.agency.mtacontrol.service.IdleModeService.get().attach(stage);

        log.info("Starting {} v{} — build channel: {}",
                APP_NAME, APP_VERSION, BuildChannel.current());

        // Load bundled fonts (Inter, JetBrains Mono) — silently falls back to
        // system fonts if /fonts/ resources are not present
        com.agency.mtacontrol.ui.FontLoader.loadAll();

        // Start FX thread performance monitor
        com.agency.mtacontrol.service.FxThreadMonitor.start();

        // Global uncaught exception handler for non-FX threads.
        // Routes to the in-app Issue Tracker (via the SLF4J ERROR log) AND a toast,
        // so the user sees a banner now AND can review the full stack later.
        Thread.setDefaultUncaughtExceptionHandler((thread, throwable) -> {
            log.error("Uncaught exception in thread {}: {}", thread.getName(), throwable.getMessage(), throwable);
            com.agency.mtacontrol.service.diagnostics.IssueTracker.get().fatal(
                    "UncaughtException", "Uncaught in " + thread.getName() + ": " + throwable.getMessage(), throwable);
            Platform.runLater(() -> {
                try {
                    ToastNotification.error("Unexpected error: " + throwable.getMessage());
                } catch (Exception ignored) {}
            });
        });

        // JavaFX Application Thread uncaught handler — set on the FX thread itself.
        // Without this, an unhandled error inside an event handler is logged but
        // doesn't reach the IssueTracker (Logback ERROR catches the log call,
        // but only if the framework actually logs it — JavaFX sometimes doesn't).
        Platform.runLater(() -> Thread.currentThread().setUncaughtExceptionHandler((t, ex) -> {
            log.error("Uncaught exception on FX thread: {}", ex.getMessage(), ex);
            com.agency.mtacontrol.service.diagnostics.IssueTracker.get().fatal(
                    "FxThread", "Uncaught on FX thread: " + ex.getMessage(), ex);
            try {
                ToastNotification.error("UI error: " + ex.getMessage());
            } catch (Exception ignored) {}
        }));

        try {
            // Phase 1: Minimal critical initialization — show login screen ASAP
            appDataDir = getAppDataDirectory();
            appDataDirGlobal = appDataDir;
            AuditLogger.getInstance(appDataDir);

            // Background: verify audit chain integrity + check for trailing
            // deletion via tip snapshots. Any anomaly fires a FATAL into the
            // Issue Tracker, visible in the Activity Center's Issues tab.
            // Cheap (~200ms per 10k entries), daemon thread.
            Thread verifyThread = new Thread(() -> {
                try {
                    var verifier = AuditLogger.getInstance(appDataDir).createVerifier();

                    // Part 1: HMAC chain integrity (modifications + link breaks)
                    var r = verifier.verifyAll();
                    if (!r.ok) {
                        log.error("Audit chain integrity check FAILED: {}", r.summary());
                        com.agency.mtacontrol.service.diagnostics.IssueTracker.get().fatal(
                                "AuditChainVerifier", r.summary(), null);
                    } else {
                        log.info("Audit chain integrity OK: {} entries verified", r.verifiedEntries);
                    }

                    // Part 2: trailing-deletion check via tip snapshots
                    String machineId = com.agency.mtacontrol.security.UserSession.getInstance().getMachineId();
                    auditTipRecorder = new com.agency.mtacontrol.security.AuditTipRecorder(
                            appDataDir, verifier, machineId != null ? machineId : "unknown");
                    auditTipRecorderGlobal = auditTipRecorder;
                    String truncation = auditTipRecorder.checkForTruncation();
                    if (truncation != null) {
                        log.error("Audit truncation detected: {}", truncation);
                        com.agency.mtacontrol.service.diagnostics.IssueTracker.get().fatal(
                                "AuditTipRecorder", truncation, null);
                    }

                    // Part 3: capture startup snapshot + begin periodic recording
                    auditTipRecorder.capture("startup");
                    auditTipRecorder.start();
                } catch (Exception e) {
                    log.warn("Audit chain verify failed to run: {}", e.getMessage());
                }
            }, "audit-chain-startup-verify");
            verifyThread.setDaemon(true);
            verifyThread.start();

            vaultService = new VaultService(appDataDir);
            userService = new UserService(appDataDir);
            masterPasswordStore = new MasterPasswordStore(appDataDir);
            sessionManager = new SessionManager(vaultService, DEFAULT_AUTO_LOCK_MINUTES);
            sessionManager.setOnSessionLocked(v -> showLoginScreen());
            syncConfigStore = new TeamSyncConfigStore(appDataDir);

            // Initialize UserPreferencesService synchronously — it's a small
            // YAML read, and Settings UI (plus density/theme listeners)
            // requires it before any view opens. Doing this async caused NPEs
            // when the user opened Settings before background init completed.
            com.agency.mtacontrol.service.UserPreferencesService.initialize(appDataDir);
            // Per-user notification inbox — needed before any admin action
            // can generate notifications for an affected user.
            com.agency.mtacontrol.service.notifications.UserNotificationService.initialize(appDataDir);

            // Setup stage
            stage.setTitle(APP_NAME);
            stage.setMinWidth(1200);
            stage.setMinHeight(800);
            try {
                stage.getIcons().add(new Image(
                        getClass().getResourceAsStream("/images/app-icon.png")));
            } catch (Exception e) {
                log.debug("App icon not found, using default");
            }

            // Show login screen immediately — before heavy initialization
            showLoginScreen();
            stage.show();

            // Phase 2: Deferred initialization — heavy I/O runs off FX thread
            CompletableFuture.runAsync(() -> {
                try {
                    // Initialize H2 database for audit/history persistence
                    DatabaseService.getInstance().initialize(appDataDir);
                    DatabaseService.getInstance().cleanupOldRecords(90);

                    UserPreferencesService.initialize(appDataDir);
                    IPHistoryService.initialize(appDataDir);

                    if (syncConfigStore.exists()) {
                        try {
                            var syncConfig = syncConfigStore.load();
                            if (syncConfig != null && syncConfig.isEnabled()) {
                                s3SyncService = new S3SyncService(appDataDir, syncConfigStore);
                                s3SyncService.initialize(syncConfig);
                                wireSyncCallbacks();
                                // Register the per-user file sync hook so VaultService
                                // and PersonalKeyService local saves fan out to S3.
                                com.agency.mtacontrol.service.sync.PersonalFileSyncHook
                                        .setService(s3SyncService);
                                log.info("Team sync initialized for team: {}", syncConfig.getTeamId());

                                // Start cross-machine audit sync — pushes our audit
                                // entries to S3 and pulls remote ones so the Team
                                // Activity Dashboard shows activity across all machines.
                                com.agency.mtacontrol.security.CrossMachineAuditSync.get()
                                        .start(s3SyncService);

                                // Start cross-machine notification sync so admin
                                // actions on users propagate to those users' inboxes
                                // even when they work on a different machine.
                                com.agency.mtacontrol.service.notifications.CrossMachineNotificationSync
                                        .get().start(s3SyncService);

                                // Attach S3 sync to the audit tip recorder — each
                                // local snapshot is now also pushed to S3 as an
                                // external witness. Detects local tampering even
                                // when the attacker wipes both local audit + tip files.
                                if (auditTipRecorder != null) {
                                    auditTipRecorder.setS3SyncService(s3SyncService);
                                    // Check: does local chain match the last external witness?
                                    String tamperSignal = auditTipRecorder.checkAgainstRemoteWitness();
                                    if (tamperSignal != null) {
                                        log.error(tamperSignal);
                                        com.agency.mtacontrol.service.diagnostics.IssueTracker.get()
                                                .fatal("AuditTipRecorder", tamperSignal, null);
                                    }
                                }
                            }
                        } catch (Exception e) {
                            log.warn("Failed to initialize team sync, continuing in local mode", e);
                        }
                    } else {
                        s3SyncService = new S3SyncService(appDataDir, syncConfigStore);
                    }
                    // Start alert rule engine — evaluates audit log every 30s and
                    // fires admin notifications on anomalies (failed-login spikes,
                    // after-hours destructive actions, user rate anomalies).
                    com.agency.mtacontrol.security.alerts.AlertRuleEngine.get()
                            .start(appDataDir, userService);

                    // Start scheduled audit exporter — daily CSV drop for compliance.
                    // Disabled by default; admins enable via the settings dialog.
                    com.agency.mtacontrol.security.export.ScheduledAuditExporter.get()
                            .start(appDataDir);

                    // Start global network health monitor
                    com.agency.mtacontrol.service.NetworkHealthMonitor.getInstance().start();

                } catch (Exception e) {
                    log.error("Phase 2 initialization failed", e);
                }
            });

            // JVM shutdown hook
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                if (shuttingDown.compareAndSet(false, true)) {
                    try {
                        if (mainController != null) mainController.cleanup();
                        if (vaultService != null && vaultService.isUnlocked()) vaultService.lockVault();
                        DatabaseService.getInstance().shutdown();
                    } catch (Exception e) {
                        log.debug("Shutdown cleanup error: {}", e.getMessage());
                    }
                }
            }, "credential-cleanup"));

            log.info("Application started successfully");

        } catch (Exception e) {
            log.error("Failed to start application", e);
            Platform.exit();
        }
    }

    /**
     * Shows the login screen.
     */
    public void showLoginScreen() {
        try {
            // Stop sync polling when returning to login
            if (s3SyncService != null) {
                s3SyncService.stopPolling();
            }

            LoginController loginController = new LoginController(
                    vaultService, userService, sessionManager, masterPasswordStore, this::showMainScreen,
                    s3SyncService, syncConfigStore, appDataDir);

            Scene scene = new Scene(loginController.getView(), 1200, 800);
            scene.getStylesheets().add(
                    getClass().getResource("/css/aws-theme.css").toExternalForm());

            primaryStage.setScene(scene);

        } catch (Exception e) {
            log.error("Failed to show login screen", e);
        }
    }

    /**
     * Shows the main application screen after successful login.
     */
    public void showMainScreen() {
        try {
            // Initialize RandomNameGenerator from persisted UsedNameRegistry
            if (vaultService.getCurrentVault() != null) {
                var registry = vaultService.getCurrentVault().getUsedNameRegistry();
                var gen = com.agency.mtacontrol.util.RandomNameGenerator.getInstance();
                gen.initialize(registry.getAllNames());
                log.info("RandomNameGenerator initialized with {} persisted names", registry.size());

                // Load custom word list if configured
                try {
                    String customPath = java.util.prefs.Preferences.userNodeForPackage(MtaControlApp.class)
                            .get("randomNames.customWordListPath", null);
                    if (customPath != null && !customPath.isBlank()) {
                        java.nio.file.Path path = java.nio.file.Path.of(customPath);
                        if (java.nio.file.Files.exists(path)) {
                            gen.loadCustomWordList(path);
                            log.info("Loaded custom word list from {}", path);
                        }
                    }
                } catch (Exception e) {
                    log.warn("Failed to load custom word list", e);
                }
            }

            log.info("Creating MainController...");
            this.mainController = new MainController(
                    vaultService, userService, sessionManager, this::showLoginScreen,
                    s3SyncService, syncConfigStore);

            log.info("MainController created, getting view...");
            Scene scene = new Scene(mainController.getView(), 1400, 900);
            scene.getStylesheets().add(
                    getClass().getResource("/css/aws-theme.css").toExternalForm());

            // Initialize ThemeManager with the scene
            ThemeManager themeManager = ThemeManager.getInstance();
            themeManager.setMainScene(scene);
            log.info("ThemeManager initialized, dark mode: {}", themeManager.isDarkMode());

            // Initialize KeyboardShortcutManager
            KeyboardShortcutManager shortcutManager = KeyboardShortcutManager.getInstance();
            shortcutManager.initialize(scene);

            // Setup dark mode toggle shortcut (Ctrl+D)
            shortcutManager.setToggleDarkModeAction(() -> {
                themeManager.toggleDarkMode();
                log.debug("Dark mode toggled via keyboard shortcut");
            });
            log.info("KeyboardShortcutManager initialized");

            // Initialize NotificationService
            NotificationService.getInstance();
            log.info("NotificationService initialized");

            // Debug overlay — Ctrl+Shift+M toggles a corner-mounted panel with
            // heap / threads / ops / FX pulse rate. Costs nothing when hidden.
            com.agency.mtacontrol.ui.components.DebugOverlay debugOverlay =
                    new com.agency.mtacontrol.ui.components.DebugOverlay();
            debugOverlay.attachTo(scene);

            // Track activity for auto-lock
            scene.setOnMouseMoved(e -> sessionManager.recordActivity());
            scene.setOnKeyPressed(e -> sessionManager.recordActivity());

            log.info("Setting scene on primary stage...");
            primaryStage.setScene(scene);

            // Use visual bounds (excludes system taskbar/panel) to avoid overlapping
            javafx.geometry.Rectangle2D screenBounds = javafx.stage.Screen.getPrimary().getVisualBounds();
            primaryStage.setX(screenBounds.getMinX());
            primaryStage.setY(screenBounds.getMinY());
            primaryStage.setWidth(screenBounds.getWidth());
            primaryStage.setHeight(screenBounds.getHeight());
            primaryStage.setMaximized(true);

            // Add close confirmation for running operations
            primaryStage.setOnCloseRequest(event -> {
                if (OperationCenterPanel.hasRunningOperations()) {
                    if (!OperationCenterPanel.confirmAppClose()) {
                        event.consume(); // Cancel close if user didn't confirm
                    }
                }
            });

            // Start background sync polling after successful login
            if (s3SyncService != null && s3SyncService.isSyncEnabled()) {
                s3SyncService.setOnRemoteChangeDetected(this::handleRemoteChange);
                s3SyncService.startPolling();
            }

            log.info("Main screen shown successfully");

        } catch (Exception e) {
            log.error("Failed to show main screen", e);
        }
    }

    /**
     * Called on the JavaFX thread when background polling detects remote changes.
     * Reloads vaults from disk (already pulled by the poll cycle) and notifies the user.
     */
    private void handleRemoteChange(SyncMetadata metadata) {
        try {
            // Reload vaults in memory from the updated files on disk
            vaultService.reloadFromDisk();
            userService.reloadFromDisk();

            String changedBy = metadata != null && metadata.getLastModifiedBy() != null
                    ? metadata.getLastModifiedBy() : "a team member";

            // Suppress the toast when the change was authored by the current
            // local user. Background saves (session heartbeat, audit writes,
            // activity stamps, etc.) trigger vault pushes the user did not
            // consciously perform; without this guard those self-authored
            // pushes loop back as "Vault updated by yourself" notifications,
            // which is confusing and noisy. We still want admins to see what
            // teammates change, so we only suppress when author == local.
            String localUser = UserSession.getInstance().isAuthenticated()
                    ? UserSession.getInstance().getUsername() : null;
            boolean isSelf = localUser != null && localUser.equalsIgnoreCase(changedBy);

            // Only show vault sync notifications to admin users, and only for
            // changes that did not originate from this same user.
            if (!isSelf
                    && UserSession.getInstance().isAuthenticated()
                    && (UserSession.getInstance().getRole() == Role.ADMIN
                        || UserSession.getInstance().getRole() == Role.SUPER_ADMIN)) {
                ToastNotification.info("Vault updated by " + changedBy);
            }
            log.info("Remote sync detected — vaults reloaded (changed by: {}, self={})",
                    changedBy, isSelf);

            // Notify MainController to refresh if needed
            if (mainController != null) {
                mainController.onVaultReloaded();
            }
        } catch (Exception e) {
            log.warn("Failed to handle remote change notification", e);
        }
    }

    /**
     * Returns the application data directory.
     * In portable mode (portable.marker exists next to the app), data is stored
     * in a ./data/ directory relative to the application. Otherwise, uses OS-specific paths.
     */
    private Path getAppDataDirectory() {
        // Check for portable mode
        Path portableMarker = getApplicationDirectory().resolve("portable.marker");
        if (Files.exists(portableMarker)) {
            Path portableData = getApplicationDirectory().resolve("data");
            log.info("Portable mode detected — data directory: {}", portableData);
            return portableData;
        }

        String os = System.getProperty("os.name").toLowerCase();
        Path baseDir;

        if (os.contains("win")) {
            baseDir = Paths.get(System.getenv("APPDATA"));
        } else if (os.contains("mac")) {
            baseDir = Paths.get(System.getProperty("user.home"), "Library", "Application Support");
        } else {
            // Linux and others
            baseDir = Paths.get(System.getProperty("user.home"), ".config");
        }

        return baseDir.resolve("mta-control-center-preview");
    }

    /**
     * Returns the directory where the application JAR/exe is located.
     */
    private Path getApplicationDirectory() {
        try {
            Path jarPath = Paths.get(MtaControlApp.class.getProtectionDomain()
                    .getCodeSource().getLocation().toURI());
            // If running from a JAR, get its parent directory
            return Files.isDirectory(jarPath) ? jarPath : jarPath.getParent();
        } catch (Exception e) {
            log.debug("Could not determine application directory, using working dir", e);
            return Paths.get(System.getProperty("user.dir"));
        }
    }

    /**
     * Wire vault/user save callbacks to push changes to S3 asynchronously.
     */
    private void wireSyncCallbacks() {
        if (s3SyncService == null) return;

        vaultService.setOnSaveCallback(() -> {
            if (s3SyncService.isSyncEnabled()) {
                java.util.concurrent.CompletableFuture.runAsync(() -> {
                    try {
                        byte[] vaultBytes = vaultService.getEncryptedVaultBytes();
                        String username = sessionManager.getCurrentUser() != null
                                ? sessionManager.getCurrentUser().getUsername() : "unknown";
                        SyncResult result = s3SyncService.pushVault(vaultBytes, username);
                        handleAutoPushResult("vault", result);
                    } catch (Exception e) {
                        log.warn("Failed to push vault after save", e);
                    }
                });
            }
        });

        userService.setOnSaveCallback(() -> {
            if (s3SyncService.isSyncEnabled()) {
                java.util.concurrent.CompletableFuture.runAsync(() -> {
                    try {
                        byte[] usersBytes = userService.getEncryptedUsersVaultBytes();
                        String username = sessionManager.getCurrentUser() != null
                                ? sessionManager.getCurrentUser().getUsername() : "unknown";
                        SyncResult result = s3SyncService.pushUsersVault(usersBytes, username);
                        handleAutoPushResult("users vault", result);
                    } catch (Exception e) {
                        log.warn("Failed to push users vault after save", e);
                    }
                });
            }
        });

        log.info("Sync callbacks wired for vault and users save operations");
    }

    /**
     * Throttle source for repeated CONFLICT toasts — when a user keeps editing
     * after a conflict, every save tries again and fails 412. One toast per
     * CONFLICT window is informative; ten in a row is noise. Re-armed each
     * time a save succeeds or the sync state transitions out of CONFLICT.
     */
    private final java.util.concurrent.atomic.AtomicBoolean conflictToastShown =
            new java.util.concurrent.atomic.AtomicBoolean(false);

    /**
     * Surface a vault/users-vault push result to the user. Previously these
     * failures were only logged — silent data loss when another user pushed
     * concurrently (412 Precondition Failed from S3's If-Match check). Now
     * we toast the user so they can click the sync indicator and reconcile.
     */
    private void handleAutoPushResult(String label, SyncResult result) {
        if (result == null) return;
        if (result.isSuccess()) {
            conflictToastShown.set(false); // re-arm for next conflict window
            return;
        }
        log.warn("{} push after save: {} (outcome={})", label, result.message(), result.outcome());

        switch (result.outcome()) {
            case CONFLICT -> {
                // Show once per conflict window so the user sees it without
                // getting spammed on every subsequent local edit.
                if (conflictToastShown.compareAndSet(false, true)) {
                    javafx.application.Platform.runLater(() ->
                            ToastNotification.warning(
                                    "Another user just updated the " + label + ". "
                                            + "Your latest change is saved locally but not on the team store. "
                                            + "Click the sync indicator to merge.", 12000));
                }
            }
            case ACCESS_DENIED -> javafx.application.Platform.runLater(() ->
                    ToastNotification.error("Sync access denied — check S3 IAM permissions"));
            case NETWORK_ERROR -> {
                // Network blips are common — log only, don't spam toasts.
                log.debug("{} push: network error, will retry on next save", label);
            }
            default -> javafx.application.Platform.runLater(() ->
                    ToastNotification.warning("Sync " + label + ": " + result.message()));
        }
    }

    @Override
    public void stop() {
        if (!shuttingDown.compareAndSet(false, true)) {
            return; // Already shutting down
        }

        log.info("Application shutting down");

        // Capture a final audit tip snapshot before exit — acts as a witness
        // that the chain was intact at shutdown. Detection of truncation
        // between shutdown and next startup becomes possible.
        if (auditTipRecorder != null) {
            try {
                auditTipRecorder.capture("shutdown");
                auditTipRecorder.stop();
            } catch (Exception e) {
                log.debug("AuditTipRecorder shutdown: {}", e.getMessage());
            }
        }

        // Stop cross-machine audit sync — flushes any pending push on a best-effort basis
        try {
            com.agency.mtacontrol.security.CrossMachineAuditSync.get().stop();
        } catch (Exception e) {
            log.debug("CrossMachineAuditSync shutdown: {}", e.getMessage());
        }

        // Stop cross-machine notification sync similarly
        try {
            com.agency.mtacontrol.service.notifications.CrossMachineNotificationSync.get().stop();
        } catch (Exception e) {
            log.debug("CrossMachineNotificationSync shutdown: {}", e.getMessage());
        }

        // Stop alert rule engine
        try {
            com.agency.mtacontrol.security.alerts.AlertRuleEngine.get().stop();
        } catch (Exception e) {
            log.debug("AlertRuleEngine shutdown: {}", e.getMessage());
        }

        // Stop scheduled audit exporter
        try {
            com.agency.mtacontrol.security.export.ScheduledAuditExporter.get().stop();
        } catch (Exception e) {
            log.debug("ScheduledAuditExporter shutdown: {}", e.getMessage());
        }

        // Stop FX thread monitor and log final stats
        com.agency.mtacontrol.service.FxThreadMonitor.stop();

        // Shutdown S3SyncService
        if (s3SyncService != null) {
            // Clear the per-user sync hook BEFORE closing the S3 client, so
            // late-firing background saves don't race against a closed client.
            com.agency.mtacontrol.service.sync.PersonalFileSyncHook.setService(null);
            try {
                s3SyncService.shutdown();
            } catch (Exception e) {
                log.debug("S3SyncService shutdown: {}", e.getMessage());
            }
        }

        // Shutdown NotificationService
        try {
            NotificationService.getInstance().shutdown();
        } catch (Exception e) {
            log.debug("NotificationService shutdown: {}", e.getMessage());
        }

        // End all cloud sessions and wipe credentials
        if (mainController != null) {
            mainController.cleanup();
        }

        // End user session monitor (prevents lingering threads)
        try {
            com.agency.mtacontrol.security.UserSession.getInstance().endSession();
        } catch (Exception e) {
            log.debug("UserSession shutdown: {}", e.getMessage());
        }

        // Shutdown SSH connection pool
        try {
            com.agency.mtacontrol.service.ssh.SshConnectionPool.getInstance().shutdown();
        } catch (Exception e) {
            log.debug("SSH pool shutdown: {}", e.getMessage());
        }

        // Lock vault on exit — clear the callback first to avoid triggering showLoginScreen
        if (sessionManager != null) {
            sessionManager.setOnSessionLocked(null);
            sessionManager.lockSession();
        }
        if (userService != null) {
            userService.lock();
        }

        // Shutdown OperationManager
        try { com.agency.mtacontrol.service.OperationManager.getInstance().shutdown(); } catch (Exception e) {}

        // Shutdown AuditLogger
        try { com.agency.mtacontrol.security.AuditLogger.getInstance().shutdown(); } catch (Exception e) {}

        // Force JVM exit to kill any lingering non-daemon threads (SSH, HTTP clients, etc.)
        log.info("Application shutdown complete, forcing JVM exit");
        System.exit(0);
    }

    public static void main(String[] args) {
        launch(args);
    }
}
