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
import com.agency.mtacontrol.ui.components.LoginDialog;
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

    // Activation form fields
    private TextArea activationCodeArea;
    private TextField actUsernameField;
    private PasswordField actPasswordField;
    private Label actErrorLabel;
    private Button activateBtn;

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
        versionLabel.getStyleClass().add("label-version");
        BorderPane.setAlignment(versionLabel, Pos.CENTER);
        BorderPane.setMargin(versionLabel, new Insets(0, 0, 20, 0));
        root.setBottom(versionLabel);
    }

    private void buildSetupForm() {
        Label headerLabel = new Label("Initial Setup");
        headerLabel.getStyleClass().add("login-header");

        Label infoLabel = new Label(
                "This sets up your encrypted vault and creates your admin account. " +
                        "The vault password encrypts all data. Your admin password is your personal login credential.");
        infoLabel.setWrapText(true);
        infoLabel.getStyleClass().add("login-info");

        // --- Vault Encryption Section ---
        Label vaultSectionLabel = new Label("Vault Encryption");
        vaultSectionLabel.getStyleClass().add("login-section-header");

        Label vaultInfoLabel = new Label("This password encrypts all sensitive data. You won't need to enter it again.");
        vaultInfoLabel.setWrapText(true);
        vaultInfoLabel.getStyleClass().add("login-section-info");

        Label masterLabel = new Label("Vault Password");
        masterPasswordField = new PasswordField();
        masterPasswordField.setPromptText("Enter vault password (min 8 characters)");

        Label confirmMasterLabel = new Label("Confirm Vault Password");
        confirmPasswordField = new PasswordField();
        confirmPasswordField.setPromptText("Confirm vault password");

        // --- Admin Account Section ---
        Label adminSectionLabel = new Label("Admin Account");
        adminSectionLabel.getStyleClass().add("login-section-header");
        adminSectionLabel.setPadding(new Insets(8, 0, 0, 0));

        Label adminInfoLabel = new Label("This is your personal login. Team members will have their own credentials.");
        adminInfoLabel.setWrapText(true);
        adminInfoLabel.getStyleClass().add("login-section-info");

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
        errorLabel.getStyleClass().add("login-error");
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
            orSep.setPadding(new Insets(8, 0, 8, 0));

            Label orLabel = new Label("Already have a team?");
            orLabel.getStyleClass().add("login-section-info");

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

        // "Sign in with License" option
        if (appDataDir != null) {
            Separator licenseSep = new Separator();
            licenseSep.setPadding(new Insets(8, 0, 8, 0));

            Button licenseSignInBtn = new Button("Already have a license? Sign in");
            licenseSignInBtn.setStyle("-fx-background-color: transparent; -fx-text-fill: " + AppTheme.PRIMARY + "; " +
                    "-fx-font-size: 13px; -fx-font-weight: 600; -fx-cursor: hand; -fx-padding: 6 0; " +
                    "-fx-underline: false;");
            licenseSignInBtn.setOnMouseEntered(e -> licenseSignInBtn.setStyle(
                    "-fx-background-color: transparent; -fx-text-fill: " + AppTheme.PRIMARY + "; " +
                    "-fx-font-size: 13px; -fx-font-weight: 600; -fx-cursor: hand; -fx-padding: 6 0; " +
                    "-fx-underline: true;"));
            licenseSignInBtn.setOnMouseExited(e -> licenseSignInBtn.setStyle(
                    "-fx-background-color: transparent; -fx-text-fill: " + AppTheme.PRIMARY + "; " +
                    "-fx-font-size: 13px; -fx-font-weight: 600; -fx-cursor: hand; -fx-padding: 6 0; " +
                    "-fx-underline: false;"));
            licenseSignInBtn.setOnAction(e -> {
                UserSession session = LoginDialog.showLogin(
                        (javafx.stage.Stage) root.getScene().getWindow(), appDataDir);
                if (session != null) {
                    if (onLoginSuccess != null) onLoginSuccess.run();
                }
            });

            VBox licenseBox = new VBox(4);
            licenseBox.setAlignment(Pos.CENTER);
            licenseBox.getChildren().addAll(licenseSep, licenseSignInBtn);

            formBox.getChildren().add(licenseBox);
        }

        loginCard.getChildren().add(formBox);
    }

    private void buildLoginForm() {
        boolean needsMigration = !masterPasswordStore.exists();

        // ─── Mode toggle: Account | License ───
        HBox modeToggle = new HBox(0);
        modeToggle.setAlignment(Pos.CENTER);
        modeToggle.getStyleClass().add("tab-toggle-group");

        Button accountTab = new Button("Account");
        Button licenseTab = new Button("License File");

        Button activationTab = new Button("Activation");

        accountTab.getStyleClass().add("tab-toggle-btn");
        activationTab.getStyleClass().add("tab-toggle-btn");
        licenseTab.getStyleClass().add("tab-toggle-btn");
        accountTab.getStyleClass().add("active");
        modeToggle.getChildren().addAll(accountTab, activationTab, licenseTab);

        // ─── Account login form ───
        VBox accountForm = new VBox(12);

        Label usernameLabel = new Label("Username");
        usernameLabel.getStyleClass().add("login-field-label");
        usernameField = new TextField();
        usernameField.setPromptText("Enter your username");
        usernameField.setPrefWidth(300);

        Label passwordLabel = new Label("Password");
        passwordLabel.getStyleClass().add("login-field-label");
        passwordField = new PasswordField();
        passwordField.setPromptText("Enter your password");
        passwordField.setOnAction(e -> handleLogin());

        // Reset error styling on input
        usernameField.textProperty().addListener((o, old, n) -> usernameField.setStyle(""));
        passwordField.textProperty().addListener((o, old, n) -> passwordField.setStyle(""));

        accountForm.getChildren().addAll(usernameLabel, usernameField, passwordLabel, passwordField);

        if (needsMigration) {
            Label migrationInfo = new Label("Vault password required for first-time setup on this machine.");
            migrationInfo.setWrapText(true);
            migrationInfo.getStyleClass().add("login-section-info");
            Label masterLabel = new Label("Vault Password");
            masterLabel.getStyleClass().add("login-field-label");
            masterPasswordField = new PasswordField();
            masterPasswordField.setPromptText("Enter the vault master password");
            masterPasswordField.setOnAction(e -> handleLogin());
            accountForm.getChildren().addAll(masterLabel, masterPasswordField, migrationInfo);
        }

        errorLabel = new Label();
        errorLabel.getStyleClass().add("login-error");
        errorLabel.setVisible(false);

        loadingIndicator = new ProgressIndicator();
        loadingIndicator.setMaxSize(24, 24);
        loadingIndicator.setVisible(false);

        loginButton = new Button("Sign In");
        loginButton.getStyleClass().addAll("button", "button-primary");
        loginButton.setPrefWidth(300);
        loginButton.setOnAction(e -> handleLogin());

        accountForm.getChildren().addAll(errorLabel, new HBox(10, loginButton, loadingIndicator));

        // ─── License login form ───
        VBox licenseForm = new VBox(14);
        licenseForm.setVisible(false);
        licenseForm.setManaged(false);

        Label licFileLabel = new Label("License File");
        licFileLabel.getStyleClass().add("login-field-label");

        TextField licPathField = new TextField();
        licPathField.setPromptText("Select your .mtakey license file");
        licPathField.setEditable(false);
        licPathField.setPrefWidth(220);

        Button browseBtn = new Button("Browse");
        browseBtn.getStyleClass().addAll("button", "button-primary");
        browseBtn.setPrefHeight(34);

        HBox licFileRow = new HBox(8, licPathField, browseBtn);
        licFileRow.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(licPathField, Priority.ALWAYS);

        // License info display (hidden until file loaded)
        VBox licInfoBox = new VBox(8);
        licInfoBox.setVisible(false);
        licInfoBox.setManaged(false);
        licInfoBox.getStyleClass().add("login-info-box");

        Label licStatusLabel = new Label();
        Label licUserLabel = new Label();
        Label licRoleLabel = new Label();
        Label licExpiresLabel = new Label();
        licUserLabel.getStyleClass().add("login-section-info");
        licRoleLabel.getStyleClass().add("login-section-info");
        licExpiresLabel.getStyleClass().add("login-section-info");
        licInfoBox.getChildren().addAll(licStatusLabel, licUserLabel, licRoleLabel, licExpiresLabel);

        Label licErrorLabel = new Label();
        licErrorLabel.getStyleClass().add("login-error");
        licErrorLabel.setVisible(false);
        licErrorLabel.setWrapText(true);

        Button licSignInBtn = new Button("Sign In");
        licSignInBtn.getStyleClass().addAll("button", "button-primary");
        licSignInBtn.setPrefWidth(300);
        licSignInBtn.setDisable(true);

        // License file state
        final UserLicense[] loadedLicense = {null};

        browseBtn.setOnAction(e -> {
            javafx.stage.FileChooser fc = new javafx.stage.FileChooser();
            fc.setTitle("Select License File");
            fc.getExtensionFilters().add(new javafx.stage.FileChooser.ExtensionFilter("License Files", "*.mtakey"));
            java.io.File file = fc.showOpenDialog(root.getScene().getWindow());
            if (file != null) {
                licPathField.setText(file.getAbsolutePath());
                try {
                    com.agency.mtacontrol.security.LicenseManager lm =
                            com.agency.mtacontrol.security.LicenseManager.getInstance(appDataDir);
                    // Try to initialize keys for signature verification
                    try {
                        if (!lm.canVerify()) {
                            if (lm.hasKeys() && masterPasswordStore.exists()) {
                                char[] mp = masterPasswordStore.retrieve();
                                try { lm.initialize(new String(mp)); } finally { SecureMemory.wipe(mp); }
                            } else if (lm.hasPublicKeyOnly()) {
                                lm.loadPublicKeyOnly();
                            }
                        }
                    } catch (Exception keyEx) {
                        log.warn("Could not load signing keys for verification: {}", keyEx.getMessage());
                    }

                    loadedLicense[0] = lm.loadLicense(file.toPath());

                    // Validate license (signature + expiration + machine)
                    boolean signatureVerifiable = lm.canVerify();
                    com.agency.mtacontrol.security.LicenseManager.LicenseValidationResult result =
                            signatureVerifiable ? lm.validateLicense(loadedLicense[0]) : null;

                    // Check expiration (hard block)
                    boolean expired = loadedLicense[0].getExpiresAt() != null && loadedLicense[0].isExpired();
                    if (expired) {
                        licStatusLabel.setText("Expired");
                        licStatusLabel.setStyle("-fx-font-weight: 700; -fx-text-fill: " + AppTheme.DANGER + ";");
                        licErrorLabel.setText("License expired on " + loadedLicense[0].getExpiresAt());
                        licErrorLabel.setVisible(true);
                        licSignInBtn.setDisable(true);
                    } else if (result != null && result.isValid()) {
                        licStatusLabel.setText("Valid");
                        licStatusLabel.setStyle("-fx-font-weight: 700; -fx-text-fill: " + AppTheme.SUCCESS_DARK + ";");
                        licSignInBtn.setDisable(false);
                        licErrorLabel.setVisible(false);
                    } else {
                        // Signature verification failed or keys unavailable — allow with warning
                        licStatusLabel.setText("Trusted");
                        licStatusLabel.setStyle("-fx-font-weight: 700; -fx-text-fill: " + AppTheme.WARNING + ";");
                        String warning = !signatureVerifiable ? "Signing keys unavailable" :
                                "Signature not verified — re-generate license from admin for full security";
                        licErrorLabel.setText(warning);
                        licErrorLabel.setVisible(true);
                        licSignInBtn.setDisable(false);
                    }
                    licUserLabel.setText("User: " + loadedLicense[0].getUsername());
                    licRoleLabel.setText("Role: " + (loadedLicense[0].getRole() != null ? loadedLicense[0].getRole().getDisplayName() : "—"));
                    licExpiresLabel.setText("Expires: " + (loadedLicense[0].getExpiresAt() != null ? loadedLicense[0].getExpiresAt().toString().substring(0, 10) : "Never"));
                    licInfoBox.setVisible(true);
                    licInfoBox.setManaged(true);
                } catch (Exception ex) {
                    licErrorLabel.setText("Failed to load license: " + ex.getMessage());
                    licErrorLabel.setVisible(true);
                    licSignInBtn.setDisable(true);
                    loadedLicense[0] = null;
                }
            }
        });

        licSignInBtn.setOnAction(e -> {
            if (loadedLicense[0] == null) return;
            licSignInBtn.setDisable(true);
            licErrorLabel.setVisible(false);

            CompletableFuture.runAsync(() -> {
                char[] masterPwd = null;
                try {
                    // 1. Pull latest from S3 if Team Sync is configured
                    if (s3SyncService != null && s3SyncService.isInitialized()) {
                        try {
                            CompletableFuture.runAsync(() -> {
                                try {
                                    s3SyncService.pullVault();
                                    s3SyncService.pullUsersVault();
                                } catch (Exception ignored) {}
                            }).get(5, java.util.concurrent.TimeUnit.SECONDS);
                        } catch (Exception ignored) {}
                    }

                    // 2. Open vault with stored master password
                    if (vaultService.vaultExists() && masterPasswordStore.exists()) {
                        masterPwd = masterPasswordStore.retrieve();
                        vaultService.openVault(masterPwd);
                        userService.openUsersVault(masterPwd);
                    }

                    // 3. Start license session (trust license if we allowed sign-in)
                    loadedLicense[0].setSignatureValid(true);
                    UserSession.getInstance().startSession(loadedLicense[0]);

                    // 4. Connect PermissionBridge to legacy session manager
                    PermissionBridge.setSessionManager(sessionManager);

                    Platform.runLater(() -> {
                        if (onLoginSuccess != null) onLoginSuccess.run();
                    });
                } catch (Exception ex) {
                    log.error("License login failed", ex);
                    Platform.runLater(() -> {
                        licErrorLabel.setText("Failed to open vault: " + ex.getMessage());
                        licErrorLabel.setVisible(true);
                        licSignInBtn.setDisable(false);
                    });
                } finally {
                    if (masterPwd != null) SecureMemory.wipe(masterPwd);
                }
            });
        });

        licenseForm.getChildren().addAll(licFileLabel, licFileRow, licInfoBox, licErrorLabel, licSignInBtn);

        // ─── Activation form ───
        VBox activationForm = new VBox(12);
        activationForm.setVisible(false);
        activationForm.setManaged(false);

        Label actCodeLabel = new Label("Activation Code");
        actCodeLabel.getStyleClass().add("login-field-label");
        activationCodeArea = new TextArea();
        activationCodeArea.setPromptText("Paste your MTA:... activation code here");
        activationCodeArea.setPrefRowCount(3);
        activationCodeArea.setWrapText(true);

        Label actUserLabel = new Label("Username");
        actUserLabel.getStyleClass().add("login-field-label");
        actUsernameField = new TextField();
        actUsernameField.setPromptText("Enter your username");

        Label actPassLabel = new Label("Password");
        actPassLabel.getStyleClass().add("login-field-label");
        actPasswordField = new PasswordField();
        actPasswordField.setPromptText("Enter your password");

        actErrorLabel = new Label();
        actErrorLabel.getStyleClass().add("login-error");
        actErrorLabel.setVisible(false);
        actErrorLabel.setWrapText(true);

        activateBtn = new Button("Activate & Sign In");
        activateBtn.getStyleClass().addAll("button", "button-primary");
        activateBtn.setPrefWidth(300);
        activateBtn.setOnAction(e -> {
            activateBtn.setDisable(true);
            activateBtn.setText("Activating...");
            handleActivation();
        });

        activationForm.getChildren().addAll(actCodeLabel, activationCodeArea,
                actUserLabel, actUsernameField, actPassLabel, actPasswordField,
                actErrorLabel, activateBtn);

        // ─── Tab switching ───
        accountTab.setOnAction(e -> {
            accountTab.getStyleClass().add("active");
            activationTab.getStyleClass().remove("active");
            licenseTab.getStyleClass().remove("active");
            accountForm.setVisible(true); accountForm.setManaged(true);
            activationForm.setVisible(false); activationForm.setManaged(false);
            licenseForm.setVisible(false); licenseForm.setManaged(false);
        });
        activationTab.setOnAction(e -> {
            activationTab.getStyleClass().add("active");
            accountTab.getStyleClass().remove("active");
            licenseTab.getStyleClass().remove("active");
            activationForm.setVisible(true); activationForm.setManaged(true);
            accountForm.setVisible(false); accountForm.setManaged(false);
            licenseForm.setVisible(false); licenseForm.setManaged(false);
        });
        licenseTab.setOnAction(e -> {
            licenseTab.getStyleClass().add("active");
            accountTab.getStyleClass().remove("active");
            activationTab.getStyleClass().remove("active");
            licenseForm.setVisible(true); licenseForm.setManaged(true);
            accountForm.setVisible(false); accountForm.setManaged(false);
            activationForm.setVisible(false); activationForm.setManaged(false);
        });

        // ─── Assemble ───
        VBox formBox = new VBox(16);
        formBox.getChildren().addAll(modeToggle, accountForm, activationForm, licenseForm);

        // "Join Team" option
        if (syncConfigStore != null && appDataDir != null) {
            Separator orSep = new Separator();
            orSep.setPadding(new Insets(8, 0, 8, 0));
            Label orLabel = new Label("or");
            orLabel.getStyleClass().add("login-section-info");
            Button joinTeamBtn = new Button("Join Team");
            joinTeamBtn.setStyle("-fx-background-color: transparent; -fx-text-fill: " + AppTheme.PRIMARY + "; " +
                    "-fx-font-size: 13px; -fx-font-weight: 600; -fx-cursor: hand; -fx-padding: 6 0;");
            joinTeamBtn.setOnAction(e -> showJoinTeamDialog());
            VBox joinBox = new VBox(4);
            joinBox.setAlignment(Pos.CENTER);
            joinBox.getChildren().addAll(orSep, orLabel, joinTeamBtn);
            formBox.getChildren().add(joinBox);
        }

        loginCard.getChildren().add(formBox);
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
                    initializePermissionSystems(userOpt.get(), adminPassword, masterPassword);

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

    private void handleActivation() {
        String code = activationCodeArea.getText().trim();
        String username = actUsernameField.getText().trim();
        char[] password = actPasswordField.getText().toCharArray();

        if (code.isEmpty() || username.isEmpty() || password.length == 0) {
            actErrorLabel.setText("All fields are required");
            actErrorLabel.setVisible(true);
            return;
        }

        // Auto-prepend MTA: if missing
        if (!code.startsWith("MTA:")) {
            code = "MTA:" + code;
        }

        actErrorLabel.setText("Activating...");
        actErrorLabel.setStyle("-fx-text-fill: " + AppTheme.PRIMARY + "; -fx-font-weight: 500;");
        actErrorLabel.setVisible(true);

        final String finalCode = code;
        CompletableFuture.runAsync(() -> {
            char[] masterPwd = null;
            try {
                // 1. Decode activation code
                com.agency.mtacontrol.service.sync.ActivationCodeService.ActivationPayload payload =
                    com.agency.mtacontrol.service.sync.ActivationCodeService.decodeCode(finalCode);

                // 2. Check expiry
                if (com.agency.mtacontrol.service.sync.ActivationCodeService.isExpired(payload)) {
                    throw new SecurityException("Activation code has expired");
                }

                // 3. Extract master password from payload
                masterPwd = payload.masterPassword.toCharArray();

                // 4. Configure Team Sync
                TeamSyncConfig syncConfig =
                    com.agency.mtacontrol.service.sync.ActivationCodeService.toSyncConfig(payload);

                // 5. Pull vault from S3 (always pull to get latest shared data)
                S3SyncService tempSync = new S3SyncService(appDataDir, syncConfigStore);
                tempSync.initialize(syncConfig);
                try {
                    tempSync.pullVault();
                    tempSync.pullUsersVault();
                } catch (Exception pullEx) {
                    log.warn("S3 pull during activation: {}", pullEx.getMessage());
                }
                tempSync.shutdown();

                // 6. Save Team Sync config locally
                syncConfigStore.save(syncConfig);

                // 7. Open vaults with master password
                vaultService.openVault(masterPwd);
                try {
                    userService.openUsersVault(masterPwd);
                } catch (Exception usersEx) {
                    // Users vault might not exist yet — create it
                    userService.createUsersVault(masterPwd, "admin", "admin".toCharArray());
                }

                // 8. Create local user account (the activation code IS the authority)
                User.Role userRole = switch (payload.role) {
                    case "ADMIN" -> User.Role.ADMIN;
                    case "VIEWER" -> User.Role.VIEWER;
                    default -> User.Role.OPERATOR;
                };

                // Check if user already exists (re-activation case)
                Optional<User> existingUser = userService.authenticate(username, password);
                User user;
                if (existingUser.isPresent()) {
                    user = existingUser.get();
                } else {
                    // Create new local user with the operator's chosen password
                    user = userService.createUser(username, username, userRole, password);
                    log.info("Created local user '{}' with role {} via activation", username, userRole);
                }

                user.setActivated(true);
                userService.markActivated(user.getId());

                // 9. Store master password locally for future logins
                masterPasswordStore.store(masterPwd);

                // 10. Start session
                sessionManager.startSession(user);
                initializePermissionSystems(user, password, masterPwd);

                Platform.runLater(() -> {
                    if (onLoginSuccess != null) onLoginSuccess.run();
                });

            } catch (Exception ex) {
                log.error("Activation failed", ex);
                Platform.runLater(() -> {
                    activateBtn.setDisable(false);
                    activateBtn.setText("Activate & Sign In");
                    actErrorLabel.setStyle("-fx-text-fill: " + AppTheme.DANGER + "; -fx-font-weight: 500;");
                    actErrorLabel.setText("Activation failed: " + ex.getMessage());
                    actErrorLabel.setVisible(true);
                });
            } finally {
                if (masterPwd != null) SecureMemory.wipe(masterPwd);
                SecureMemory.wipe(password);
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
                    initializePermissionSystems(userOpt.get(), password, masterPassword);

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
                    initializePermissionSystems(userOpt.get(), password, masterPassword);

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
     * Overload that also runs the v2 per-user-key bootstrap after the
     * permission systems are up. Call this from login paths that have both
     * the user's login password and the master password in scope (i.e.
     * every non-license-file login flow).
     *
     * <p>On STABLE channel the bootstrap is a no-op; on PREVIEW it either
     * generates a fresh personal key for first-time login or unwraps the
     * existing one with the user's password. Failures are logged and login
     * continues — a missing personal key falls back to master-password
     * paths transparently.
     */
    private void initializePermissionSystems(User user, char[] userPassword, char[] masterPassword) {
        initializePermissionSystems(user);
        try {
            java.nio.file.Path vaultDir = vaultService.getVaultPath().getParent();
            com.agency.mtacontrol.security.PersonalKeyBootstrap.bootstrapForLogin(
                    vaultDir, user.getUsername(), userPassword, masterPassword);
        } catch (Exception e) {
            log.warn("Personal-key bootstrap failed for '{}': {}", user.getUsername(), e.getMessage());
        }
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

        // Create a UserLicense from the legacy user. Everything the admin
        // configured on the vault User that maps to a license field must be
        // copied here or the runtime ACL checks will see an empty license.
        UserLicense license = UserLicense.create(user.getUsername(), null, newRole);
        license.setDisplayName(user.getDisplayName() != null ? user.getDisplayName() : user.getUsername());
        license.setAllowedAccountIds(user.getAllowedAccountIds());
        license.setAllowedDnsDomains(user.getAllowedDnsDomains());
        if (user.getAdditionalPermissions() != null) {
            // Map legacy User.Permission → license Permission via PermissionBridge
            java.util.Set<com.agency.mtacontrol.security.Permission> adds =
                    java.util.EnumSet.noneOf(com.agency.mtacontrol.security.Permission.class);
            for (com.agency.mtacontrol.model.User.Permission p : user.getAdditionalPermissions()) {
                com.agency.mtacontrol.security.Permission mapped =
                        com.agency.mtacontrol.security.PermissionBridge.mapToNewPermission(p);
                if (mapped != null) adds.add(mapped);
            }
            license.setAdditionalPermissions(adds);
        }
        if (user.getRevokedPermissions() != null) {
            java.util.Set<com.agency.mtacontrol.security.Permission> revs =
                    java.util.EnumSet.noneOf(com.agency.mtacontrol.security.Permission.class);
            for (com.agency.mtacontrol.model.User.Permission p : user.getRevokedPermissions()) {
                com.agency.mtacontrol.security.Permission mapped =
                        com.agency.mtacontrol.security.PermissionBridge.mapToNewPermission(p);
                if (mapped != null) revs.add(mapped);
            }
            license.setRevokedPermissions(revs);
        }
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
        // Highlight login fields with error style
        if (usernameField != null) usernameField.setStyle(AppTheme.inputErrorStyle());
        if (passwordField != null) passwordField.setStyle(AppTheme.inputErrorStyle());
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
