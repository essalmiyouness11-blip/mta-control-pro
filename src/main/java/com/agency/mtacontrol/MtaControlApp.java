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

    // Team Sync
    private S3SyncService s3SyncService;
    private TeamSyncConfigStore syncConfigStore;
    private Path appDataDir;

    private Stage primaryStage;

    @Override
    public void start(Stage stage) {
        this.primaryStage = stage;

        log.info("Starting {} v{}", APP_NAME, APP_VERSION);

        // Load bundled fonts (Inter, JetBrains Mono) — silently falls back to
        // system fonts if /fonts/ resources are not present
        com.agency.mtacontrol.ui.FontLoader.loadAll();

        // Start FX thread performance monitor
        com.agency.mtacontrol.service.FxThreadMonitor.start();

        // Global uncaught exception handler for non-FX threads
        Thread.setDefaultUncaughtExceptionHandler((thread, throwable) -> {
            log.error("Uncaught exception in thread {}: {}", thread.getName(), throwable.getMessage(), throwable);
            Platform.runLater(() -> {
                try {
                    ToastNotification.error("Unexpected error: " + throwable.getMessage());
                } catch (Exception ignored) {}
            });
        });

        try {
            // Phase 1: Minimal critical initialization — show login screen ASAP
            appDataDir = getAppDataDirectory();
            AuditLogger.getInstance(appDataDir);
            vaultService = new VaultService(appDataDir);
            userService = new UserService(appDataDir);
            masterPasswordStore = new MasterPasswordStore(appDataDir);
            sessionManager = new SessionManager(vaultService, DEFAULT_AUTO_LOCK_MINUTES);
            sessionManager.setOnSessionLocked(v -> showLoginScreen());
            syncConfigStore = new TeamSyncConfigStore(appDataDir);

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
                                log.info("Team sync initialized for team: {}", syncConfig.getTeamId());
                            }
                        } catch (Exception e) {
                            log.warn("Failed to initialize team sync, continuing in local mode", e);
                        }
                    } else {
                        s3SyncService = new S3SyncService(appDataDir, syncConfigStore);
                    }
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
            // Only show vault sync notifications to admin users
            if (UserSession.getInstance().isAuthenticated() &&
                (UserSession.getInstance().getRole() == Role.ADMIN ||
                 UserSession.getInstance().getRole() == Role.SUPER_ADMIN)) {
                ToastNotification.info("Vault updated by " + changedBy);
            }
            log.info("Remote sync detected — vaults reloaded (changed by: {})", changedBy);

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

        return baseDir.resolve("mta-control-center");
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
                        if (!result.isSuccess()) {
                            log.warn("Vault push after save: {}", result.message());
                        }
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
                        if (!result.isSuccess()) {
                            log.warn("Users vault push after save: {}", result.message());
                        }
                    } catch (Exception e) {
                        log.warn("Failed to push users vault after save", e);
                    }
                });
            }
        });

        log.info("Sync callbacks wired for vault and users save operations");
    }

    @Override
    public void stop() {
        if (!shuttingDown.compareAndSet(false, true)) {
            return; // Already shutting down
        }

        log.info("Application shutting down");

        // Stop FX thread monitor and log final stats
        com.agency.mtacontrol.service.FxThreadMonitor.stop();

        // Shutdown S3SyncService
        if (s3SyncService != null) {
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
