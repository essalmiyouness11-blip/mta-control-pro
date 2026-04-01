package com.agency.mtacontrol.controller;

import com.agency.mtacontrol.MtaControlApp;
import com.agency.mtacontrol.model.TeamSyncConfig;
import com.agency.mtacontrol.model.User;
import com.agency.mtacontrol.security.MasterPasswordStore;
import com.agency.mtacontrol.security.PermissionBridge;
import com.agency.mtacontrol.security.Role;
import com.agency.mtacontrol.security.SecureMemory;
import com.agency.mtacontrol.security.SessionManager;
import com.agency.mtacontrol.security.UserLicense;
import com.agency.mtacontrol.security.UserService;
import com.agency.mtacontrol.security.UserSession;
import com.agency.mtacontrol.security.VaultService;
import com.agency.mtacontrol.service.sync.S3SyncService;
import com.agency.mtacontrol.service.sync.SyncResult;
import com.agency.mtacontrol.service.sync.TeamSyncConfigStore;
import com.agency.mtacontrol.ui.components.TeamJoinDialog;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import com.agency.mtacontrol.ui.theme.AppTheme;
import com.agency.mtacontrol.ui.components.ToastNotification;
import com.agency.mtacontrol.security.AuditLogger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/**
 * Login screen controller with support for:
 * - Initial vault setup (master password + admin password)
 * - User authentication (independent of master password)
 * - Backward-compatible migration from old single-password flow
 * - Session management
 */
public class LoginController {

    private static final Logger log = LoggerFactory.getLogger(LoginController.class);

    private final VaultService vaultService;
    private final UserService userService;
    private final SessionManager sessionManager;
    private final MasterPasswordStore masterPasswordStore;
    private final Runnable onLoginSuccess;
    private final S3SyncService s3SyncService;
    private final TeamSyncConfigStore syncConfigStore;
    private final Path appDataDir;

    private BorderPane root;
    private VBox loginCard;
    private TextField usernameField;
    private PasswordField passwordField;
    private PasswordField masterPasswordField;
    private PasswordField confirmPasswordField;
    private PasswordField adminPasswordField;
    private PasswordField adminConfirmPasswordField;
    private Button loginButton;
    private Label errorLabel;
    private ProgressIndicator loadingIndicator;

    private boolean isSetupMode;

    // Brute-force protection
    private static final int MAX_FAILED_ATTEMPTS = 5;
    private static final long LOCKOUT_DURATION_MS = 30000; // 30 seconds
    private int failedAttempts = 0;
    private long lockoutUntil = 0;

    public LoginController(VaultService vaultService, UserService userService,
                           SessionManager sessionManager, MasterPasswordStore masterPasswordStore,
                           Runnable onLoginSuccess) {
        this(vaultService, userService, sessionManager, masterPasswordStore, onLoginSuccess,
                null, null, null);
    }

    public LoginController(VaultService vaultService, UserService userService,
                           SessionManager sessionManager, MasterPasswordStore masterPasswordStore,
                           Runnable onLoginSuccess, S3SyncService s3SyncService,
                           TeamSyncConfigStore syncConfigStore, Path appDataDir) {
        this.vaultService = vaultService;
        this.userService = userService;
        this.sessionManager = sessionManager;
        this.masterPasswordStore = masterPasswordStore;
        this.onLoginSuccess = onLoginSuccess;
        this.s3SyncService = s3SyncService;
        this.syncConfigStore = syncConfigStore;
        this.appDataDir = appDataDir;

        this.isSetupMode = !vaultService.vaultExists();

        buildUI();
    }

    public Pane getView() {
        return root;
    }

    private void buildUI() {
        root = new BorderPane();
        root.getStyleClass().add("login-container");

        // Center content
        VBox centerBox = new VBox(28);
        centerBox.setAlignment(Pos.CENTER);

        // Logo/Title area
        VBox titleBox = new VBox(12);
        titleBox.setAlignment(Pos.CENTER);

        // Modern logo with gradient effect
        Label logoLabel = new Label("\u26A1");
        logoLabel.setFont(Font.font("System", FontWeight.BOLD, 56));
        logoLabel.setTextFill(Color.web(AppTheme.WARNING));
        logoLabel.setStyle("-fx-effect: dropshadow(gaussian, rgba(255,171,0,0.4), 12, 0, 0, 2);");

        Label titleLabel = new Label(MtaControlApp.APP_NAME);
        titleLabel.getStyleClass().add("login-title");

        Label subtitleLabel = new Label(isSetupMode ?
                "Initial Setup - Create your vault and admin account" :
                "Sign in to your account");
        subtitleLabel.getStyleClass().add("login-subtitle");

        titleBox.getChildren().addAll(logoLabel, titleLabel, subtitleLabel);

        // Login card
        loginCard = new VBox(16);
        loginCard.getStyleClass().add("login-card");
        loginCard.setAlignment(Pos.CENTER_LEFT);

        if (isSetupMode) {
            buildSetupForm();
        } else {
            buildLoginForm();
        }

        centerBox.getChildren().addAll(titleBox, loginCard);
        root.setCenter(centerBox);

        // Footer with modern styling
        Label versionLabel = new Label("Version " + MtaControlApp.APP_VERSION);
        versionLabel.setStyle("-fx-text-fill: " + AppTheme.TEXT_TERTIARY + "; -fx-font-size: 13px; -fx-font-weight: 500;");
        BorderPane.setAlignment(versionLabel, Pos.CENTER);
        BorderPane.setMargin(versionLabel, new Insets(0, 0, 20, 0));
        root.setBottom(versionLabel);
    }

    private void buildSetupForm() {
        Label headerLabel = new Label("Initial Setup");
        headerLabel.setStyle("-fx-font-size: 20px; -fx-font-weight: 700; -fx-text-fill: " + AppTheme.TEXT_PRIMARY + ";");

        Label infoLabel = new Label(
                "This sets up your encrypted vault and creates your admin account. " +
                        "The vault password encrypts all data. Your admin password is your personal login credential.");
        infoLabel.setWrapText(true);
        infoLabel.setStyle("-fx-text-fill: " + AppTheme.TEXT_SECONDARY + "; -fx-font-size: 14px;");

        // --- Vault Encryption Section ---
        Label vaultSectionLabel = new Label("Vault Encryption");
        vaultSectionLabel.setStyle("-fx-font-size: 15px; -fx-font-weight: 600; -fx-text-fill: " + AppTheme.TEXT_PRIMARY + ";");

        Label vaultInfoLabel = new Label("This password encrypts all sensitive data. You won't need to enter it again.");
        vaultInfoLabel.setWrapText(true);
        vaultInfoLabel.setStyle("-fx-text-fill: " + AppTheme.TEXT_TERTIARY + "; -fx-font-size: 12px;");

        Label masterLabel = new Label("Vault Password");
        masterPasswordField = new PasswordField();
        masterPasswordField.setPromptText("Enter vault password (min 8 characters)");

        Label confirmMasterLabel = new Label("Confirm Vault Password");
        confirmPasswordField = new PasswordField();
        confirmPasswordField.setPromptText("Confirm vault password");

        // --- Admin Account Section ---
        Label adminSectionLabel = new Label("Admin Account");
        adminSectionLabel.setStyle("-fx-font-size: 15px; -fx-font-weight: 600; -fx-text-fill: " + AppTheme.TEXT_PRIMARY + "; -fx-padding: 8 0 0 0;");

        Label adminInfoLabel = new Label("This is your personal login. Team members will have their own credentials.");
        adminInfoLabel.setWrapText(true);
        adminInfoLabel.setStyle("-fx-text-fill: " + AppTheme.TEXT_TERTIARY + "; -fx-font-size: 12px;");

        Label usernameLabel = new Label("Admin Username");
        usernameField = new TextField();
        usernameField.setPromptText("Enter admin username");
        usernameField.setPrefWidth(300);

        Label adminPassLabel = new Label("Admin Password");
        adminPasswordField = new PasswordField();
        adminPasswordField.setPromptText("Enter your login password (min 8 characters)");

        Label adminConfirmLabel = new Label("Confirm Admin Password");
        adminConfirmPasswordField = new PasswordField();
        adminConfirmPasswordField.setPromptText("Confirm your login password");
        adminConfirmPasswordField.setOnAction(e -> handleSetup());

        // Error label with modern styling
        errorLabel = new Label();
        errorLabel.setStyle("-fx-text-fill: " + AppTheme.DANGER + "; -fx-font-weight: 500;");
        errorLabel.setVisible(false);

        // Loading indicator
        loadingIndicator = new ProgressIndicator();
        loadingIndicator.setMaxSize(24, 24);
        loadingIndicator.setVisible(false);

        // Setup button
        loginButton = new Button("Create Vault & Continue");
        loginButton.getStyleClass().addAll("button", "button-orange");
        loginButton.setPrefWidth(300);
        loginButton.setOnAction(e -> handleSetup());

        // Layout
        VBox formBox = new VBox(10);
        formBox.getChildren().addAll(
                headerLabel,
                infoLabel,
                new Separator(),
                vaultSectionLabel,
                vaultInfoLabel,
                masterLabel, masterPasswordField,
                confirmMasterLabel, confirmPasswordField,
                new Separator(),
                adminSectionLabel,
                adminInfoLabel,
                usernameLabel, usernameField,
                adminPassLabel, adminPasswordField,
                adminConfirmLabel, adminConfirmPasswordField,
                errorLabel,
                new HBox(10, loginButton, loadingIndicator)
        );

        // "Join Team" option for operators joining an existing team
        if (syncConfigStore != null && appDataDir != null) {
            Separator orSep = new Separator();
            orSep.setStyle("-fx-padding: 8 0;");

            Label orLabel = new Label("Already have a team?");
            orLabel.setStyle("-fx-text-fill: " + AppTheme.TEXT_TERTIARY + "; -fx-font-size: 12px;");

            Button joinTeamBtn = new Button("Join Existing Team");
            joinTeamBtn.getStyleClass().addAll("button");
            joinTeamBtn.setStyle("-fx-background-color: transparent; -fx-text-fill: " + AppTheme.PRIMARY + "; " +
                    "-fx-font-size: 13px; -fx-font-weight: 600; -fx-cursor: hand; -fx-padding: 6 0;");
            joinTeamBtn.setOnAction(e -> showJoinTeamDialog());

            VBox joinBox = new VBox(4);
            joinBox.setAlignment(Pos.CENTER);
            joinBox.getChildren().addAll(orSep, orLabel, joinTeamBtn);

            formBox.getChildren().add(joinBox);
        }

        loginCard.getChildren().add(formBox);
    }

    private void buildLoginForm() {
        boolean needsMigration = !masterPasswordStore.exists();

        Label headerLabel = new Label("Sign In");
        headerLabel.setStyle("-fx-font-size: 20px; -fx-font-weight: 700; -fx-text-fill: " + AppTheme.TEXT_PRIMARY + ";");

        // Username
        Label usernameLabel = new Label("Username");
        usernameField = new TextField();
        usernameField.setPromptText("Enter your username");
        usernameField.setPrefWidth(300);

        // Password
        Label passwordLabel = new Label("Password");
        passwordField = new PasswordField();
        passwordField.setPromptText("Enter your password");
        passwordField.setOnAction(e -> handleLogin());

        // Error label with modern styling
        errorLabel = new Label();
        errorLabel.setStyle("-fx-text-fill: " + AppTheme.DANGER + "; -fx-font-weight: 500;");
        errorLabel.setVisible(false);

        // Loading indicator
        loadingIndicator = new ProgressIndicator();
        loadingIndicator.setMaxSize(24, 24);
        loadingIndicator.setVisible(false);

        // Login button
        loginButton = new Button("Sign In");
        loginButton.getStyleClass().addAll("button", "button-primary");
        loginButton.setPrefWidth(300);
        loginButton.setOnAction(e -> handleLogin());

        // Layout
        VBox formBox = new VBox(12);
        formBox.getChildren().addAll(
                headerLabel,
                new Separator(),
                usernameLabel, usernameField,
                passwordLabel, passwordField
        );

        // Show master password field if master.pwd.enc is missing (first-time or migration)
        if (needsMigration) {
            Label migrationInfo = new Label("Vault password required for first-time setup on this machine.");
            migrationInfo.setWrapText(true);
            migrationInfo.setStyle("-fx-text-fill: " + AppTheme.TEXT_TERTIARY + "; -fx-font-size: 12px;");

            Label masterLabel = new Label("Vault Password");
            masterPasswordField = new PasswordField();
            masterPasswordField.setPromptText("Enter the vault master password");
            masterPasswordField.setOnAction(e -> handleLogin());

            formBox.getChildren().addAll(masterLabel, masterPasswordField, migrationInfo);
        }

        formBox.getChildren().addAll(
                errorLabel,
                new HBox(10, loginButton, loadingIndicator)
        );

        // "Join Team" option (only shown when setup is possible)
        if (syncConfigStore != null && appDataDir != null) {
            Separator orSep = new Separator();
            orSep.setStyle("-fx-padding: 8 0;");

            Label orLabel = new Label("or");
            orLabel.setStyle("-fx-text-fill: " + AppTheme.TEXT_TERTIARY + "; -fx-font-size: 12px;");

            Button joinTeamBtn = new Button("Join Team");
            joinTeamBtn.getStyleClass().addAll("button");
            joinTeamBtn.setStyle("-fx-background-color: transparent; -fx-text-fill: " + AppTheme.PRIMARY + "; " +
                    "-fx-font-size: 13px; -fx-font-weight: 600; -fx-cursor: hand; -fx-padding: 6 0;");
            joinTeamBtn.setOnAction(e -> showJoinTeamDialog());

            VBox joinBox = new VBox(4);
            joinBox.setAlignment(Pos.CENTER);
            joinBox.getChildren().addAll(orSep, orLabel, joinTeamBtn);

            formBox.getChildren().add(joinBox);
        }

        loginCard.getChildren().add(formBox);

        // Focus username field
        Platform.runLater(() -> usernameField.requestFocus());
    }

    private void showJoinTeamDialog() {
        TeamJoinDialog dialog = new TeamJoinDialog(appDataDir, syncConfigStore);
        Optional<TeamSyncConfig> result = dialog.showAndWait();
        if (result.isPresent()) {
            // Vault files downloaded, config saved — rebuild UI
            this.isSetupMode = !vaultService.vaultExists();
            loginCard.getChildren().clear();
            if (isSetupMode) {
                buildSetupForm();
            } else {
                buildLoginForm();
            }
            showError(""); // Clear
            errorLabel.setVisible(false);

            // Show success info
            Label infoLabel = new Label("Team vault downloaded. Enter your credentials to sign in.");
            infoLabel.setWrapText(true);
            infoLabel.setStyle("-fx-text-fill: " + AppTheme.SUCCESS + "; -fx-font-weight: 500; -fx-font-size: 13px;");
            loginCard.getChildren().add(0, infoLabel);
        }
    }

    private void handleSetup() {
        String username = usernameField.getText().trim();
        char[] masterPassword = masterPasswordField.getText().toCharArray();
        char[] confirmMaster = confirmPasswordField.getText().toCharArray();
        char[] adminPassword = adminPasswordField.getText().toCharArray();
        char[] confirmAdmin = adminConfirmPasswordField.getText().toCharArray();

        // Validation
        if (username.isEmpty()) {
            showError("Please enter an admin username");
            return;
        }

        if (masterPassword.length < 8) {
            showError("Vault password must be at least 8 characters");
            return;
        }

        if (!Arrays.equals(masterPassword, confirmMaster)) {
            showError("Vault passwords do not match");
            return;
        }

        if (adminPassword.length < 8) {
            showError("Admin password must be at least 8 characters");
            return;
        }

        if (!Arrays.equals(adminPassword, confirmAdmin)) {
            showError("Admin passwords do not match");
            return;
        }

        setLoading(true);
        clearError();

        CompletableFuture.runAsync(() -> {
            try {
                // Create main vault with master password
                vaultService.createVault(masterPassword);
                log.info("Main vault created");

                // Create users vault with master password, admin user gets admin password
                userService.createUsersVault(masterPassword, username, adminPassword);
                log.info("Users vault created with admin: {}", username);

                // Store master password for future auto-retrieval
                masterPasswordStore.store(masterPassword);
                log.info("Master password stored for auto-retrieval");

                // Authenticate admin user with admin password
                Optional<User> userOpt = userService.authenticate(username, adminPassword);
                if (userOpt.isPresent()) {
                    sessionManager.startSession(userOpt.get());
                    initializePermissionSystems(userOpt.get());

                    Platform.runLater(() -> {
                        setLoading(false);
                        clearPasswordFields();
                        onLoginSuccess.run();
                    });
                } else {
                    throw new RuntimeException("Failed to authenticate new admin user");
                }

            } catch (Exception e) {
                log.error("Setup failed", e);
                Platform.runLater(() -> {
                    setLoading(false);
                    clearPasswordFields();
                    showError("Setup failed: " + e.getMessage());
                });
            } finally {
                SecureMemory.wipe(masterPassword);
                SecureMemory.wipe(confirmMaster);
                SecureMemory.wipe(adminPassword);
                SecureMemory.wipe(confirmAdmin);
            }
        });
    }

    private void handleLogin() {
        // Brute-force lockout check
        if (System.currentTimeMillis() < lockoutUntil) {
            long remaining = (lockoutUntil - System.currentTimeMillis()) / 1000;
            ToastNotification.warning("Account locked. Try again in " + remaining + " seconds.");
            showError("Account locked. Try again in " + remaining + " seconds.");
            return;
        }

        String username = usernameField.getText().trim();
        char[] password = passwordField.getText().toCharArray();

        if (username.isEmpty()) {
            showError("Please enter your username");
            return;
        }

        if (password.length == 0) {
            showError("Please enter your password");
            return;
        }

        setLoading(true);
        clearError();

        if (masterPasswordStore.exists()) {
            // Normal flow: auto-retrieve master password, authenticate user independently
            handleLoginWithStoredMasterPassword(username, password);
        } else {
            // Migration flow: old installation without master.pwd.enc
            handleLoginMigration(username, password);
        }
    }

    /**
     * Normal login flow: retrieves stored master password to open vaults,
     * then authenticates the user with their own password.
     */
    private void handleLoginWithStoredMasterPassword(String username, char[] password) {
        CompletableFuture.runAsync(() -> {
            char[] masterPassword = null;
            try {
                // Pull latest from S3 before opening local vaults (with 5s timeout)
                if (s3SyncService != null && s3SyncService.isInitialized()) {
                    try {
                        CompletableFuture.runAsync(() -> {
                            try {
                                SyncResult vaultPull = s3SyncService.pullVault();
                                SyncResult usersPull = s3SyncService.pullUsersVault();
                                if (vaultPull.outcome() == SyncResult.SyncOutcome.SUCCESS) {
                                    log.info("Vault updated from remote before login");
                                }
                                if (usersPull.outcome() == SyncResult.SyncOutcome.SUCCESS) {
                                    log.info("Users vault updated from remote before login");
                                }
                            } catch (Exception e) {
                                log.warn("Sync pull failed: {}", e.getMessage());
                            }
                        }).get(5, java.util.concurrent.TimeUnit.SECONDS);
                    } catch (Exception syncEx) {
                        log.warn("Could not sync from remote (timeout or error), using local vault");
                    }
                }

                // Retrieve stored master password
                masterPassword = masterPasswordStore.retrieve();

                // Open vaults with master password
                vaultService.openVault(masterPassword);
                userService.openUsersVault(masterPassword);

                // Authenticate user with THEIR OWN password
                Optional<User> userOpt = userService.authenticate(username, password);
                if (userOpt.isPresent()) {
                    sessionManager.startSession(userOpt.get());
                    initializePermissionSystems(userOpt.get());

                    Platform.runLater(() -> {
                        failedAttempts = 0;
                        lockoutUntil = 0;
                        setLoading(false);
                        clearPasswordFields();
                        onLoginSuccess.run();
                    });
                } else {
                    // Close vaults on auth failure
                    vaultService.lockVault();
                    userService.lock();

                    Platform.runLater(() -> {
                        failedAttempts++;
                        AuditLogger.getInstance().log(
                                UserSession.AuditAction.LOGIN_FAILED,
                                "Failed login attempt #" + failedAttempts);
                        if (failedAttempts >= MAX_FAILED_ATTEMPTS) {
                            long lockoutMs = LOCKOUT_DURATION_MS * (long) Math.pow(2, (failedAttempts / MAX_FAILED_ATTEMPTS) - 1);
                            lockoutUntil = System.currentTimeMillis() + lockoutMs;
                            ToastNotification.error("Too many failed attempts. Locked for " + (lockoutMs / 1000) + " seconds.");
                            log.warn("Login lockout triggered after {} failed attempts", failedAttempts);
                        }
                        setLoading(false);
                        clearPasswordFields();
                        showError("Invalid username or password");
                    });
                }

            } catch (Exception e) {
                log.error("Login failed", e);
                // If master password retrieval failed, try migration flow
                if (masterPassword == null) {
                    log.info("Master password retrieval failed, vault may be corrupted");
                }
                Platform.runLater(() -> {
                    setLoading(false);
                    clearPasswordFields();
                    showError("Login failed: " + (e.getMessage() != null ? e.getMessage() : "Invalid credentials"));
                });
            } finally {
                if (masterPassword != null) SecureMemory.wipe(masterPassword);
                SecureMemory.wipe(password);
            }
        });
    }

    /**
     * Migration flow for installations without master.pwd.enc.
     * Uses the separate master password field to open vaults,
     * authenticates user with their own password, then stores the
     * master password for future auto-retrieval.
     */
    private void handleLoginMigration(String username, char[] password) {
        // Get master password from the dedicated field
        char[] masterPassword = (masterPasswordField != null && masterPasswordField.getText() != null)
                ? masterPasswordField.getText().toCharArray()
                : password; // Fallback: try user password as master (old single-password installs)

        CompletableFuture.runAsync(() -> {
            try {
                // Open vaults with master password
                vaultService.openVault(masterPassword);
                userService.openUsersVault(masterPassword);

                // Authenticate user with their own password
                Optional<User> userOpt = userService.authenticate(username, password);
                if (userOpt.isPresent()) {
                    // Store the master password for future auto-retrieval
                    try {
                        masterPasswordStore.store(masterPassword);
                        log.info("Migration complete: master password stored for auto-retrieval");
                    } catch (Exception storeEx) {
                        log.warn("Could not store master password during migration", storeEx);
                    }

                    sessionManager.startSession(userOpt.get());
                    initializePermissionSystems(userOpt.get());

                    Platform.runLater(() -> {
                        failedAttempts = 0;
                        lockoutUntil = 0;
                        setLoading(false);
                        clearPasswordFields();
                        onLoginSuccess.run();
                    });
                } else {
                    // Close vaults on auth failure
                    vaultService.lockVault();
                    userService.lock();

                    Platform.runLater(() -> {
                        failedAttempts++;
                        AuditLogger.getInstance().log(
                                UserSession.AuditAction.LOGIN_FAILED,
                                "Failed login attempt #" + failedAttempts);
                        if (failedAttempts >= MAX_FAILED_ATTEMPTS) {
                            long lockoutMs = LOCKOUT_DURATION_MS * (long) Math.pow(2, (failedAttempts / MAX_FAILED_ATTEMPTS) - 1);
                            lockoutUntil = System.currentTimeMillis() + lockoutMs;
                            ToastNotification.error("Too many failed attempts. Locked for " + (lockoutMs / 1000) + " seconds.");
                            log.warn("Login lockout triggered after {} failed attempts", failedAttempts);
                        }
                        setLoading(false);
                        clearPasswordFields();
                        showError("Invalid username or password");
                    });
                }

            } catch (Exception e) {
                log.error("Login failed", e);
                Platform.runLater(() -> {
                    setLoading(false);
                    clearPasswordFields();
                    showError("Login failed: Invalid credentials or corrupted vault");
                });
            } finally {
                if (masterPassword != password) SecureMemory.wipe(masterPassword);
                SecureMemory.wipe(password);
            }
        });
    }

    /**
     * Initialize both permission systems after successful login.
     * Connects the PermissionBridge to SessionManager and creates a UserLicense
     * from the legacy User so the new UserSession permission system also works.
     */
    private void initializePermissionSystems(User user) {
        // Connect bridge to legacy session manager
        PermissionBridge.setSessionManager(sessionManager);

        // Map legacy role to new role
        Role newRole = switch (user.getRole()) {
            case ADMIN -> Role.ADMIN;
            case OPERATOR -> Role.OPERATOR;
            case VIEWER -> Role.VIEWER;
        };

        // Create a UserLicense from the legacy user
        UserLicense license = UserLicense.create(user.getUsername(), null, newRole);
        license.setDisplayName(user.getDisplayName() != null ? user.getDisplayName() : user.getUsername());
        license.setAllowedAccountIds(user.getAllowedAccountIds());
        license.setSignatureValid(true); // Internal trust — created from authenticated user

        // Start the new permission session
        UserSession.getInstance().startSession(license);
        log.info("Permission systems initialized for user: {} with role: {}", user.getUsername(), newRole);
    }

    /**
     * Clears all password fields to remove sensitive data from UI memory.
     */
    private void clearPasswordFields() {
        if (passwordField != null) passwordField.clear();
        if (masterPasswordField != null) masterPasswordField.clear();
        if (confirmPasswordField != null) confirmPasswordField.clear();
        if (adminPasswordField != null) adminPasswordField.clear();
        if (adminConfirmPasswordField != null) adminConfirmPasswordField.clear();
    }

    private void showError(String message) {
        errorLabel.setText(message);
        errorLabel.setVisible(true);
    }

    private void clearError() {
        errorLabel.setVisible(false);
    }

    private void setLoading(boolean loading) {
        loadingIndicator.setVisible(loading);
        loginButton.setDisable(loading);
        usernameField.setDisable(loading);
        if (passwordField != null) passwordField.setDisable(loading);
        if (masterPasswordField != null) masterPasswordField.setDisable(loading);
        if (confirmPasswordField != null) confirmPasswordField.setDisable(loading);
        if (adminPasswordField != null) adminPasswordField.setDisable(loading);
        if (adminConfirmPasswordField != null) adminConfirmPasswordField.setDisable(loading);
    }
}
