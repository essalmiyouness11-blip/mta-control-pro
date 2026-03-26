package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.security.*;
import com.agency.mtacontrol.ui.components.DialogStyler;
import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.animation.*;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.effect.DropShadow;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.LinearGradient;
import javafx.scene.paint.Stop;
import javafx.scene.shape.Rectangle;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.util.Duration;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.prefs.Preferences;

/**
 * Modern login dialog for user authentication via license files.
 * Supports license file selection, validation, and session initialization.
 */
public class LoginDialog extends Dialog<UserSession> {

    private static final Logger log = LoggerFactory.getLogger(LoginDialog.class);

    // Colors - using AppTheme constants
    private static final String COLOR_PRIMARY = AppTheme.PRIMARY;
    private static final String COLOR_SUCCESS = AppTheme.SUCCESS;
    private static final String COLOR_ERROR = AppTheme.DANGER;
    private static final String COLOR_WARNING = AppTheme.WARNING;

    // Preferences keys for remembering last license
    private static final String PREF_LAST_LICENSE_PATH = "lastLicensePath";
    private static final Preferences prefs = Preferences.userNodeForPackage(LoginDialog.class);

    private final LicenseManager licenseManager;

    // UI Components
    private TextField licensePathField;
    private Label statusLabel;
    private VBox licenseInfoBox;
    private Button loginButton;
    private ProgressIndicator loadingIndicator;

    // State
    private UserLicense loadedLicense;
    private boolean loginSuccessful = false;

    public LoginDialog(Stage owner, Path dataDirectory) {
        this.licenseManager = LicenseManager.getInstance(dataDirectory);

        initOwner(owner);
        initStyle(StageStyle.UNDECORATED);
        setTitle("MTA Control Center - Login");

        // Build the UI
        getDialogPane().setContent(buildContent());
        getDialogPane().getButtonTypes().add(ButtonType.CANCEL);
        getDialogPane().setStyle("-fx-background-color: transparent;");

        // Style the dialog pane
        getDialogPane().setPrefWidth(500);
        getDialogPane().setPrefHeight(550);

        // Hide the default button bar (we have custom buttons)
        getDialogPane().lookupButton(ButtonType.CANCEL).setVisible(false);
        getDialogPane().lookupButton(ButtonType.CANCEL).setManaged(false);

        // Initialize license manager with public key only (for verification)
        initializeLicenseManager();

        // Try to load last used license
        loadLastLicense();

        // Result converter
        setResultConverter(buttonType -> {
            if (loginSuccessful) {
                return UserSession.getInstance();
            }
            return null;
        });

        DialogStyler.applyStandardStyling(this);
    }

    private VBox buildContent() {
        VBox root = new VBox(0);
        root.setStyle("-fx-background-color: " + AppTheme.SURFACE + "; -fx-background-radius: 12;");
        root.setEffect(new DropShadow(20, Color.rgb(0, 0, 0, 0.3)));

        // Header with gradient
        root.getChildren().add(buildHeader());

        // Main content
        VBox content = new VBox(20);
        content.setPadding(new Insets(30));
        content.setAlignment(Pos.TOP_CENTER);

        // License file selection
        content.getChildren().add(buildLicenseSection());

        // License info display
        licenseInfoBox = buildLicenseInfoBox();
        licenseInfoBox.setVisible(false);
        licenseInfoBox.setManaged(false);
        content.getChildren().add(licenseInfoBox);

        // Status label
        statusLabel = new Label();
        statusLabel.setStyle("-fx-font-size: 12px;");
        statusLabel.setWrapText(true);
        statusLabel.setMaxWidth(400);
        content.getChildren().add(statusLabel);

        // Action buttons
        content.getChildren().add(buildActionButtons());

        // Footer
        content.getChildren().add(buildFooter());

        root.getChildren().add(content);
        return root;
    }

    private StackPane buildHeader() {
        StackPane header = new StackPane();
        header.setPrefHeight(140);
        header.setMinHeight(140);

        // Gradient background
        Rectangle bg = new Rectangle();
        bg.widthProperty().bind(header.widthProperty());
        bg.heightProperty().bind(header.heightProperty());
        bg.setFill(new LinearGradient(0, 0, 1, 1, true, CycleMethod.NO_CYCLE,
                new Stop(0, Color.web(AppTheme.BG_DARK)),
                new Stop(1, Color.web(AppTheme.NEUTRAL_DARK))));

        // Content
        VBox headerContent = new VBox(8);
        headerContent.setAlignment(Pos.CENTER);
        headerContent.setPadding(new Insets(20));

        // Logo icon
        FontIcon logo = new FontIcon(FontAwesomeSolid.ENVELOPE_OPEN_TEXT);
        logo.setIconSize(40);
        logo.setIconColor(Color.WHITE);

        // Title
        Label title = new Label("MTA Control Center");
        title.setStyle("-fx-font-size: 24px; -fx-font-weight: bold; -fx-text-fill: white;");

        // Subtitle
        Label subtitle = new Label("Sign in with your license file");
        subtitle.setStyle("-fx-font-size: 13px; -fx-text-fill: " + AppTheme.TEXT_MUTED + ";");

        headerContent.getChildren().addAll(logo, title, subtitle);

        // Close button
        Button closeBtn = new Button();
        FontIcon closeIcon = new FontIcon(FontAwesomeSolid.TIMES);
        closeIcon.setIconSize(16);
        closeIcon.setIconColor(Color.web(AppTheme.TEXT_MUTED));
        closeBtn.setGraphic(closeIcon);
        closeBtn.setStyle("-fx-background-color: transparent; -fx-cursor: hand;");
        closeBtn.setOnMouseEntered(e -> closeIcon.setIconColor(Color.WHITE));
        closeBtn.setOnMouseExited(e -> closeIcon.setIconColor(Color.web(AppTheme.TEXT_MUTED)));
        closeBtn.setOnAction(e -> {
            setResult(null);
            close();
        });

        StackPane.setAlignment(closeBtn, Pos.TOP_RIGHT);
        StackPane.setMargin(closeBtn, new Insets(10));

        header.getChildren().addAll(bg, headerContent, closeBtn);
        return header;
    }

    private VBox buildLicenseSection() {
        VBox section = new VBox(12);

        Label label = new Label("License File");
        label.setStyle("-fx-font-weight: bold; -fx-font-size: 13px;");

        HBox fileBox = new HBox(10);
        fileBox.setAlignment(Pos.CENTER_LEFT);

        licensePathField = new TextField();
        licensePathField.setPromptText("Select your .mtakey license file");
        licensePathField.setPrefWidth(320);
        licensePathField.setEditable(false);
        licensePathField.setStyle("-fx-background-color: " + AppTheme.BG_PRIMARY + "; -fx-border-color: " + AppTheme.BORDER + "; " +
                "-fx-border-radius: 6; -fx-background-radius: 6; -fx-padding: 10;");

        Button browseBtn = new Button("Browse");
        FontIcon browseIcon = new FontIcon(FontAwesomeSolid.FOLDER_OPEN);
        browseIcon.setIconSize(14);
        browseBtn.setGraphic(browseIcon);
        browseBtn.setStyle("-fx-background-color: " + COLOR_PRIMARY + "; -fx-text-fill: white; " +
                "-fx-background-radius: 6; -fx-padding: 10 20; -fx-cursor: hand;");
        browseBtn.setOnMouseEntered(e -> browseBtn.setStyle("-fx-background-color: " + AppTheme.PRIMARY_HOVER + "; -fx-text-fill: white; " +
                "-fx-background-radius: 6; -fx-padding: 10 20; -fx-cursor: hand;"));
        browseBtn.setOnMouseExited(e -> browseBtn.setStyle("-fx-background-color: " + COLOR_PRIMARY + "; -fx-text-fill: white; " +
                "-fx-background-radius: 6; -fx-padding: 10 20; -fx-cursor: hand;"));
        browseBtn.setOnAction(e -> browseLicenseFile());

        fileBox.getChildren().addAll(licensePathField, browseBtn);

        // Loading indicator
        loadingIndicator = new ProgressIndicator();
        loadingIndicator.setPrefSize(20, 20);
        loadingIndicator.setVisible(false);

        section.getChildren().addAll(label, fileBox);
        return section;
    }

    private VBox buildLicenseInfoBox() {
        VBox box = new VBox(12);
        box.setPadding(new Insets(16));
        box.setStyle("-fx-background-color: " + AppTheme.BG_PRIMARY + "; -fx-background-radius: 8; " +
                "-fx-border-color: " + AppTheme.BORDER + "; -fx-border-radius: 8;");
        return box;
    }

    private void updateLicenseInfoBox(UserLicense license) {
        licenseInfoBox.getChildren().clear();

        if (license == null) {
            licenseInfoBox.setVisible(false);
            licenseInfoBox.setManaged(false);
            return;
        }

        // Header with status
        HBox header = new HBox(12);
        header.setAlignment(Pos.CENTER_LEFT);

        FontIcon statusIcon;
        String statusText;
        String statusColor;

        if (!license.isSignatureValid()) {
            statusIcon = new FontIcon(FontAwesomeSolid.EXCLAMATION_TRIANGLE);
            statusText = "Invalid Signature";
            statusColor = COLOR_ERROR;
        } else if (license.isExpired()) {
            statusIcon = new FontIcon(FontAwesomeSolid.CLOCK);
            statusText = "Expired";
            statusColor = COLOR_ERROR;
        } else if (license.getDaysUntilExpiration() <= 30) {
            statusIcon = new FontIcon(FontAwesomeSolid.EXCLAMATION_CIRCLE);
            statusText = "Expiring Soon";
            statusColor = COLOR_WARNING;
        } else {
            statusIcon = new FontIcon(FontAwesomeSolid.CHECK_CIRCLE);
            statusText = "Valid";
            statusColor = COLOR_SUCCESS;
        }

        statusIcon.setIconSize(20);
        statusIcon.setIconColor(Color.web(statusColor));

        Label statusLabel = new Label(statusText);
        statusLabel.setStyle("-fx-font-weight: bold; -fx-font-size: 14px; -fx-text-fill: " + statusColor + ";");

        header.getChildren().addAll(statusIcon, statusLabel);

        // User info grid
        GridPane grid = new GridPane();
        grid.setHgap(20);
        grid.setVgap(8);

        int row = 0;
        addInfoRow(grid, row++, "User:", license.getUsername());
        addInfoRow(grid, row++, "Email:", license.getEmail());
        addInfoRow(grid, row++, "Role:", license.getRole().getDisplayName());
        addInfoRow(grid, row++, "Organization:",
                license.getOrganization() != null ? license.getOrganization() : "—");
        addInfoRow(grid, row++, "Expires:", license.getExpirationInfo());

        if (license.getMachineId() != null && !license.getMachineId().isEmpty()) {
            String machineStatus = license.getMachineId().equals(LicenseManager.getMachineId()) ?
                    "✓ This machine" : "✗ Different machine";
            addInfoRow(grid, row++, "Machine:", machineStatus);
        }

        licenseInfoBox.getChildren().addAll(header, grid);
        licenseInfoBox.setVisible(true);
        licenseInfoBox.setManaged(true);

        // Animate appearance
        FadeTransition fade = new FadeTransition(Duration.millis(300), licenseInfoBox);
        fade.setFromValue(0);
        fade.setToValue(1);
        fade.play();
    }

    private void addInfoRow(GridPane grid, int row, String label, String value) {
        Label labelNode = new Label(label);
        labelNode.setStyle("-fx-text-fill: " + AppTheme.TEXT_SECONDARY + "; -fx-font-size: 12px;");

        Label valueNode = new Label(value != null ? value : "—");
        valueNode.setStyle("-fx-font-size: 12px; -fx-font-weight: bold;");

        grid.add(labelNode, 0, row);
        grid.add(valueNode, 1, row);
    }

    private HBox buildActionButtons() {
        HBox buttons = new HBox(16);
        buttons.setAlignment(Pos.CENTER);
        buttons.setPadding(new Insets(10, 0, 0, 0));

        loginButton = new Button("Sign In");
        loginButton.setPrefWidth(200);
        loginButton.setPrefHeight(45);
        loginButton.setDisable(true);
        FontIcon loginIcon = new FontIcon(FontAwesomeSolid.SIGN_IN_ALT);
        loginIcon.setIconColor(Color.WHITE);
        loginButton.setGraphic(loginIcon);
        loginButton.setStyle("-fx-background-color: " + COLOR_SUCCESS + "; -fx-text-fill: white; " +
                "-fx-font-size: 14px; -fx-font-weight: bold; -fx-background-radius: 8; -fx-cursor: hand;");
        loginButton.setOnMouseEntered(e -> {
            if (!loginButton.isDisabled()) {
                loginButton.setStyle("-fx-background-color: " + AppTheme.SUCCESS_DARK + "; -fx-text-fill: white; " +
                        "-fx-font-size: 14px; -fx-font-weight: bold; -fx-background-radius: 8; -fx-cursor: hand;");
            }
        });
        loginButton.setOnMouseExited(e -> {
            if (!loginButton.isDisabled()) {
                loginButton.setStyle("-fx-background-color: " + COLOR_SUCCESS + "; -fx-text-fill: white; " +
                        "-fx-font-size: 14px; -fx-font-weight: bold; -fx-background-radius: 8; -fx-cursor: hand;");
            }
        });
        loginButton.setOnAction(e -> performLogin());

        buttons.getChildren().add(loginButton);
        return buttons;
    }

    private VBox buildFooter() {
        VBox footer = new VBox(8);
        footer.setAlignment(Pos.CENTER);
        footer.setPadding(new Insets(20, 0, 0, 0));

        Separator sep = new Separator();

        Label helpLabel = new Label("Don't have a license? Contact your administrator.");
        helpLabel.setStyle("-fx-text-fill: " + AppTheme.TEXT_SECONDARY + "; -fx-font-size: 11px;");

        // Machine ID info (for admin reference)
        HBox machineInfo = new HBox(8);
        machineInfo.setAlignment(Pos.CENTER);

        Label machineLabel = new Label("Machine ID:");
        machineLabel.setStyle("-fx-text-fill: " + AppTheme.TEXT_MUTED + "; -fx-font-size: 10px;");

        Label machineValue = new Label(LicenseManager.getMachineId());
        machineValue.setStyle("-fx-text-fill: " + AppTheme.TEXT_SECONDARY + "; -fx-font-size: 10px; -fx-font-family: monospace;");

        Button copyBtn = new Button();
        FontIcon copyIcon = new FontIcon(FontAwesomeSolid.COPY);
        copyIcon.setIconSize(10);
        copyIcon.setIconColor(Color.web(AppTheme.TEXT_SECONDARY));
        copyBtn.setGraphic(copyIcon);
        copyBtn.setStyle("-fx-background-color: transparent; -fx-cursor: hand; -fx-padding: 2;");
        copyBtn.setTooltip(new Tooltip("Copy Machine ID"));
        copyBtn.setOnAction(e -> {
            javafx.scene.input.ClipboardContent content = new javafx.scene.input.ClipboardContent();
            content.putString(LicenseManager.getMachineId());
            javafx.scene.input.Clipboard.getSystemClipboard().setContent(content);
            ToastNotification.success("Machine ID copied to clipboard");
        });

        machineInfo.getChildren().addAll(machineLabel, machineValue, copyBtn);

        footer.getChildren().addAll(sep, helpLabel, machineInfo);
        return footer;
    }

    private void initializeLicenseManager() {
        try {
            if (licenseManager.hasPublicKeyOnly() || licenseManager.hasKeys()) {
                if (!licenseManager.canVerify()) {
                    licenseManager.loadPublicKeyOnly();
                }
            } else {
                // No keys at all - first-time setup
                setStatus("First-time setup: Please import the public key or use Setup Wizard.", COLOR_WARNING);
            }
        } catch (Exception e) {
            log.error("Failed to initialize license manager", e);
            setStatus("Error initializing security: " + e.getMessage(), COLOR_ERROR);
        }
    }

    private void loadLastLicense() {
        String lastPath = prefs.get(PREF_LAST_LICENSE_PATH, null);
        if (lastPath != null && Files.exists(Path.of(lastPath))) {
            licensePathField.setText(lastPath);
            loadLicenseFile(Path.of(lastPath));
        }
    }

    private void browseLicenseFile() {
        FileChooser fileChooser = new FileChooser();
        fileChooser.setTitle("Select License File");
        fileChooser.getExtensionFilters().addAll(
                new FileChooser.ExtensionFilter("MTA License Files", "*" + LicenseManager.LICENSE_EXTENSION),
                new FileChooser.ExtensionFilter("All Files", "*.*")
        );

        // Start in last directory if available
        String lastPath = prefs.get(PREF_LAST_LICENSE_PATH, null);
        if (lastPath != null) {
            File lastFile = new File(lastPath);
            if (lastFile.getParentFile() != null && lastFile.getParentFile().exists()) {
                fileChooser.setInitialDirectory(lastFile.getParentFile());
            }
        }

        File file = fileChooser.showOpenDialog(getOwner());
        if (file != null) {
            licensePathField.setText(file.getAbsolutePath());
            loadLicenseFile(file.toPath());
        }
    }

    private void loadLicenseFile(Path path) {
        loadedLicense = null;
        loginButton.setDisable(true);
        setStatus("Loading license...", COLOR_PRIMARY);

        try {
            if (!licenseManager.canVerify()) {
                setStatus("Cannot verify licenses - public key not loaded", COLOR_ERROR);
                return;
            }

            loadedLicense = licenseManager.loadLicense(path);
            updateLicenseInfoBox(loadedLicense);

            // Validate
            LicenseManager.LicenseValidationResult result = licenseManager.validateLicense(loadedLicense);

            if (result.isValid()) {
                setStatus("License valid - Click Sign In to continue", COLOR_SUCCESS);
                loginButton.setDisable(false);

                // Save path for next time
                prefs.put(PREF_LAST_LICENSE_PATH, path.toString());

                // Show warnings
                if (result.hasWarnings()) {
                    for (String warning : result.getWarnings()) {
                        log.warn("License warning: {}", warning);
                    }
                }
            } else {
                setStatus("License invalid: " + result.getError(), COLOR_ERROR);
                loginButton.setDisable(true);
            }

        } catch (Exception e) {
            log.error("Failed to load license file", e);
            setStatus("Error loading license: " + e.getMessage(), COLOR_ERROR);
            updateLicenseInfoBox(null);
        }
    }

    private void performLogin() {
        if (loadedLicense == null || !loadedLicense.isSignatureValid()) {
            setStatus("Please select a valid license file", COLOR_ERROR);
            return;
        }

        try {
            // Start session
            UserSession session = UserSession.getInstance();
            session.startSession(loadedLicense);

            loginSuccessful = true;
            setResult(session);

            log.info("User {} logged in successfully with role {}",
                    loadedLicense.getUsername(), loadedLicense.getRole());

            close();

        } catch (Exception e) {
            log.error("Login failed", e);
            setStatus("Login failed: " + e.getMessage(), COLOR_ERROR);
        }
    }

    private void setStatus(String message, String color) {
        statusLabel.setText(message);
        statusLabel.setStyle("-fx-font-size: 12px; -fx-text-fill: " + color + ";");
    }

    /**
     * Show the login dialog and return the session if successful.
     */
    public static UserSession showLogin(Stage owner, Path dataDirectory) {
        LoginDialog dialog = new LoginDialog(owner, dataDirectory);
        return dialog.showAndWait().orElse(null);
    }
}
