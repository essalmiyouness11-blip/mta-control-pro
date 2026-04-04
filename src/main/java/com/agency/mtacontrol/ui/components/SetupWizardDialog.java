package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.security.*;
import com.agency.mtacontrol.ui.components.DialogStyler;
import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Setup wizard for first-time installation.
 * Handles master key generation or public key import.
 */
public class SetupWizardDialog extends Dialog<SetupWizardDialog.SetupResult> {

    private static final Logger log = LoggerFactory.getLogger(SetupWizardDialog.class);

    private static final String COLOR_PRIMARY = "#0073bb";
    private static final String COLOR_SUCCESS = "#28a745";

    private final Path dataDirectory;

    // Wizard pages
    private StackPane contentPane;
    private int currentPage = 0;

    // Setup mode
    private SetupMode setupMode = SetupMode.ADMIN;

    // Admin setup fields
    private PasswordField masterPasswordField;
    private PasswordField confirmPasswordField;
    private TextField adminUsernameField;
    private TextField adminEmailField;

    // Client setup fields
    private TextArea publicKeyArea;

    // Result
    private SetupResult result;

    public enum SetupMode {
        ADMIN,  // First-time admin setup - generate keys
        CLIENT  // Client machine - import public key only
    }

    public SetupWizardDialog(Stage owner, Path dataDirectory) {
        this.dataDirectory = dataDirectory;

        initOwner(owner);
        setTitle("MTA Control Center - Setup Wizard");
        getDialogPane().setPrefWidth(600);
        getDialogPane().setPrefHeight(500);
        getDialogPane().setStyle("-fx-background-color: #f5f7fa;");

        setHeaderText(null);
        setGraphic(null);

        VBox content = new VBox(0);
        content.setStyle("-fx-background-color: #f5f7fa;");

        // Header
        content.getChildren().add(createHeader());

        // Content pane (switched for each page)
        contentPane = new StackPane();
        contentPane.setPadding(new Insets(24));
        VBox.setVgrow(contentPane, Priority.ALWAYS);
        content.getChildren().add(contentPane);

        // Navigation buttons
        content.getChildren().add(createNavigationBar());

        getDialogPane().setContent(content);
        getDialogPane().getButtonTypes().add(ButtonType.CANCEL);

        // Hide default cancel button
        getDialogPane().lookupButton(ButtonType.CANCEL).setVisible(false);

        // Show first page
        showPage(0);

        DialogStyler.applyStandardStyling(this);
    }

    private HBox createHeader() {
        HBox header = new HBox(16);
        header.setAlignment(Pos.CENTER_LEFT);
        header.setPadding(new Insets(20, 24, 20, 24));
        header.setStyle("-fx-background-color: " + AppTheme.bgSecondary() + "; -fx-border-color: " + AppTheme.border() + "; -fx-border-width: 0 0 1 0;");

        FontIcon icon = new FontIcon(FontAwesomeSolid.MAGIC);
        icon.setIconSize(28);
        icon.setIconColor(Color.web(AppTheme.PRIMARY));

        VBox headerText = new VBox(4);
        Label title = new Label("Setup Wizard");
        title.setStyle("-fx-font-size: 20px; -fx-font-weight: 600; -fx-text-fill: " + AppTheme.textPrimary() + ";");
        Label subtitle = new Label("Configure MTA Control Center for first use");
        subtitle.setStyle("-fx-font-size: 12px; -fx-text-fill: " + AppTheme.textSecondary() + ";");
        headerText.getChildren().addAll(title, subtitle);

        header.getChildren().addAll(icon, headerText);
        return header;
    }

    private HBox createNavigationBar() {
        HBox navBar = new HBox(16);
        navBar.setAlignment(Pos.CENTER_RIGHT);
        navBar.setPadding(new Insets(16, 24, 16, 24));
        navBar.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-border-color: #dee2e6; -fx-border-width: 1 0 0 0;");

        Button backBtn = new Button("Back");
        backBtn.setStyle("-fx-background-color: #f8f9fa; -fx-border-color: #dee2e6; " +
                "-fx-border-radius: 6; -fx-background-radius: 6; -fx-padding: 10 20;");
        backBtn.setOnAction(e -> showPage(currentPage - 1));

        Button nextBtn = new Button("Next");
        nextBtn.setStyle("-fx-background-color: " + COLOR_PRIMARY + "; -fx-text-fill: white; " +
                "-fx-background-radius: 6; -fx-padding: 10 20;");
        nextBtn.setOnAction(e -> {
            if (validateCurrentPage()) {
                if (currentPage == getTotalPages() - 1) {
                    finishSetup();
                } else {
                    showPage(currentPage + 1);
                }
            }
        });

        Button cancelBtn = new Button("Cancel");
        cancelBtn.setStyle("-fx-background-color: transparent; -fx-text-fill: #6c757d;");
        cancelBtn.setOnAction(e -> {
            setResult(null);
            close();
        });

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        navBar.getChildren().addAll(cancelBtn, spacer, backBtn, nextBtn);

        // Store references for updating
        navBar.setUserData(new Button[]{backBtn, nextBtn});

        return navBar;
    }

    private void updateNavigationButtons() {
        HBox navBar = (HBox) ((VBox) getDialogPane().getContent()).getChildren().get(2);
        Button[] buttons = (Button[]) navBar.getUserData();
        Button backBtn = buttons[0];
        Button nextBtn = buttons[1];

        backBtn.setDisable(currentPage == 0);

        if (currentPage == getTotalPages() - 1) {
            nextBtn.setText("Finish");
            nextBtn.setStyle("-fx-background-color: " + COLOR_SUCCESS + "; -fx-text-fill: white; " +
                    "-fx-background-radius: 6; -fx-padding: 10 20;");
        } else {
            nextBtn.setText("Next");
            nextBtn.setStyle("-fx-background-color: " + COLOR_PRIMARY + "; -fx-text-fill: white; " +
                    "-fx-background-radius: 6; -fx-padding: 10 20;");
        }
    }

    private int getTotalPages() {
        return setupMode == SetupMode.ADMIN ? 3 : 2;
    }

    private void showPage(int page) {
        if (page < 0 || page >= getTotalPages()) return;

        currentPage = page;
        contentPane.getChildren().clear();

        switch (page) {
            case 0 -> contentPane.getChildren().add(createWelcomePage());
            case 1 -> {
                if (setupMode == SetupMode.ADMIN) {
                    contentPane.getChildren().add(createAdminSetupPage());
                } else {
                    contentPane.getChildren().add(createClientSetupPage());
                }
            }
            case 2 -> {
                if (setupMode == SetupMode.ADMIN) {
                    contentPane.getChildren().add(createAdminLicensePage());
                }
            }
        }

        updateNavigationButtons();
    }

    private VBox createWelcomePage() {
        VBox page = new VBox(24);
        page.setAlignment(Pos.TOP_CENTER);

        Label welcomeLabel = new Label("Welcome to MTA Control Center");
        welcomeLabel.setStyle("-fx-font-size: 18px; -fx-font-weight: bold;");

        Label descLabel = new Label("This wizard will help you set up the application.\n" +
                "Please select your setup type:");
        descLabel.setStyle("-fx-text-fill: #6c757d;");
        descLabel.setWrapText(true);

        // Setup mode selection
        VBox modeSelection = new VBox(16);
        modeSelection.setAlignment(Pos.CENTER);
        modeSelection.setPadding(new Insets(20));

        ToggleGroup modeGroup = new ToggleGroup();

        RadioButton adminMode = new RadioButton();
        adminMode.setToggleGroup(modeGroup);
        adminMode.setSelected(true);

        VBox adminCard = createModeCard(
                "Administrator Setup",
                "Set up as the administrator who will create and manage user licenses.\n" +
                        "This will generate the master signing key.",
                FontAwesomeSolid.USER_SHIELD,
                adminMode
        );

        RadioButton clientMode = new RadioButton();
        clientMode.setToggleGroup(modeGroup);

        VBox clientCard = createModeCard(
                "Client Setup",
                "Set up as a client machine that will use licenses created by an administrator.\n" +
                        "You will need to import the public key.",
                FontAwesomeSolid.USER,
                clientMode
        );

        modeGroup.selectedToggleProperty().addListener((obs, old, val) -> {
            setupMode = val == adminMode ? SetupMode.ADMIN : SetupMode.CLIENT;
        });

        modeSelection.getChildren().addAll(adminCard, clientCard);

        page.getChildren().addAll(welcomeLabel, descLabel, modeSelection);
        return page;
    }

    private VBox createModeCard(String title, String description, FontAwesomeSolid icon, RadioButton radioButton) {
        VBox card = new VBox(8);
        card.setPadding(new Insets(16));
        card.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-background-radius: 8; " +
                "-fx-border-color: #dee2e6; -fx-border-radius: 8; -fx-cursor: hand;");
        card.setMaxWidth(450);

        HBox header = new HBox(12);
        header.setAlignment(Pos.CENTER_LEFT);

        FontIcon cardIcon = new FontIcon(icon);
        cardIcon.setIconSize(24);
        cardIcon.setIconColor(Color.web(COLOR_PRIMARY));

        Label titleLabel = new Label(title);
        titleLabel.setStyle("-fx-font-size: 14px; -fx-font-weight: bold;");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        header.getChildren().addAll(cardIcon, titleLabel, spacer, radioButton);

        Label descLabel = new Label(description);
        descLabel.setStyle("-fx-text-fill: #6c757d; -fx-font-size: 12px;");
        descLabel.setWrapText(true);

        card.getChildren().addAll(header, descLabel);

        // Click anywhere to select
        card.setOnMouseClicked(e -> radioButton.setSelected(true));

        // Highlight when selected
        radioButton.selectedProperty().addListener((obs, old, selected) -> {
            if (selected) {
                card.setStyle("-fx-background-color: #e8f4fd; -fx-background-radius: 8; " +
                        "-fx-border-color: " + COLOR_PRIMARY + "; -fx-border-radius: 8; -fx-cursor: hand;");
            } else {
                card.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-background-radius: 8; " +
                        "-fx-border-color: #dee2e6; -fx-border-radius: 8; -fx-cursor: hand;");
            }
        });

        // Initial state
        if (radioButton.isSelected()) {
            card.setStyle("-fx-background-color: #e8f4fd; -fx-background-radius: 8; " +
                    "-fx-border-color: " + COLOR_PRIMARY + "; -fx-border-radius: 8; -fx-cursor: hand;");
        }

        return card;
    }

    private VBox createAdminSetupPage() {
        VBox page = new VBox(20);

        Label titleLabel = new Label("Create Master Password");
        titleLabel.setStyle("-fx-font-size: 16px; -fx-font-weight: bold;");

        Label descLabel = new Label("This password protects the master signing key.\n" +
                "Keep it secure - you'll need it to generate new licenses.");
        descLabel.setStyle("-fx-text-fill: #6c757d; -fx-font-size: 12px;");
        descLabel.setWrapText(true);

        GridPane grid = new GridPane();
        grid.setHgap(16);
        grid.setVgap(12);
        grid.setPadding(new Insets(20));
        grid.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-background-radius: 8;");

        int row = 0;

        Label pwdLabel = new Label("Master Password:");
        pwdLabel.setStyle("-fx-font-weight: bold;");
        masterPasswordField = new PasswordField();
        masterPasswordField.setPromptText("Enter a strong password");
        masterPasswordField.setPrefWidth(300);
        grid.add(pwdLabel, 0, row);
        grid.add(masterPasswordField, 1, row++);

        Label confirmLabel = new Label("Confirm Password:");
        confirmLabel.setStyle("-fx-font-weight: bold;");
        confirmPasswordField = new PasswordField();
        confirmPasswordField.setPromptText("Confirm your password");
        grid.add(confirmLabel, 0, row);
        grid.add(confirmPasswordField, 1, row++);

        // Password strength indicator
        Label strengthLabel = new Label("Password strength: ");
        Label strengthValue = new Label("—");
        masterPasswordField.textProperty().addListener((obs, old, val) -> {
            int strength = calculatePasswordStrength(val);
            if (strength < 2) {
                strengthValue.setText("Weak");
                strengthValue.setStyle("-fx-text-fill: " + AppTheme.DANGER + ";");
            } else if (strength < 4) {
                strengthValue.setText("Medium");
                strengthValue.setStyle("-fx-text-fill: #ffc107;");
            } else {
                strengthValue.setText("Strong");
                strengthValue.setStyle("-fx-text-fill: " + AppTheme.SUCCESS + ";");
            }
        });

        HBox strengthBox = new HBox(4, strengthLabel, strengthValue);
        grid.add(strengthBox, 1, row++);

        page.getChildren().addAll(titleLabel, descLabel, grid);
        return page;
    }

    private VBox createAdminLicensePage() {
        VBox page = new VBox(20);

        Label titleLabel = new Label("Create Your Admin License");
        titleLabel.setStyle("-fx-font-size: 16px; -fx-font-weight: bold;");

        Label descLabel = new Label("Create the first administrator license for yourself.");
        descLabel.setStyle("-fx-text-fill: #6c757d; -fx-font-size: 12px;");

        GridPane grid = new GridPane();
        grid.setHgap(16);
        grid.setVgap(12);
        grid.setPadding(new Insets(20));
        grid.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-background-radius: 8;");

        int row = 0;

        Label usernameLabel = new Label("Username:");
        usernameLabel.setStyle("-fx-font-weight: bold;");
        adminUsernameField = new TextField();
        adminUsernameField.setPromptText("e.g., admin");
        adminUsernameField.setPrefWidth(300);
        grid.add(usernameLabel, 0, row);
        grid.add(adminUsernameField, 1, row++);

        Label emailLabel = new Label("Email:");
        emailLabel.setStyle("-fx-font-weight: bold;");
        adminEmailField = new TextField();
        adminEmailField.setPromptText("e.g., admin@example.com");
        grid.add(emailLabel, 0, row);
        grid.add(adminEmailField, 1, row++);

        Label roleLabel = new Label("Role:");
        Label roleValue = new Label("Super Administrator");
        roleValue.setStyle("-fx-font-weight: bold; -fx-text-fill: " + COLOR_PRIMARY + ";");
        grid.add(roleLabel, 0, row);
        grid.add(roleValue, 1, row++);

        page.getChildren().addAll(titleLabel, descLabel, grid);
        return page;
    }

    private VBox createClientSetupPage() {
        VBox page = new VBox(20);

        Label titleLabel = new Label("Import Public Key");
        titleLabel.setStyle("-fx-font-size: 16px; -fx-font-weight: bold;");

        Label descLabel = new Label("Paste the public key provided by your administrator.\n" +
                "This allows the application to verify license files.");
        descLabel.setStyle("-fx-text-fill: #6c757d; -fx-font-size: 12px;");
        descLabel.setWrapText(true);

        publicKeyArea = new TextArea();
        publicKeyArea.setPromptText("Paste the public key here (Base64 encoded)...");
        publicKeyArea.setPrefHeight(150);
        publicKeyArea.setStyle("-fx-font-family: monospace;");

        Button importFileBtn = new Button("Import from File");
        importFileBtn.setOnAction(e -> importPublicKeyFile());

        page.getChildren().addAll(titleLabel, descLabel, publicKeyArea, importFileBtn);
        return page;
    }

    private void importPublicKeyFile() {
        FileChooser fileChooser = new FileChooser();
        fileChooser.setTitle("Import Public Key");
        fileChooser.getExtensionFilters().addAll(
                new FileChooser.ExtensionFilter("Key Files", "*.key", "*.pub", "*.pem"),
                new FileChooser.ExtensionFilter("All Files", "*.*")
        );

        File file = fileChooser.showOpenDialog(getOwner());
        if (file != null) {
            try {
                String content = Files.readString(file.toPath());
                publicKeyArea.setText(content.trim());
            } catch (Exception e) {
                showError("Failed to read file: " + e.getMessage());
            }
        }
    }

    private boolean validateCurrentPage() {
        switch (currentPage) {
            case 0 -> {
                return true; // Welcome page always valid
            }
            case 1 -> {
                if (setupMode == SetupMode.ADMIN) {
                    // Validate password
                    String pwd = masterPasswordField.getText();
                    String confirm = confirmPasswordField.getText();

                    if (pwd.isEmpty()) {
                        showError("Please enter a master password");
                        return false;
                    }
                    if (pwd.length() < 8) {
                        showError("Password must be at least 8 characters");
                        return false;
                    }
                    if (!pwd.equals(confirm)) {
                        showError("Passwords do not match");
                        return false;
                    }
                    return true;
                } else {
                    // Validate public key
                    String key = publicKeyArea.getText().trim();
                    if (key.isEmpty()) {
                        showError("Please enter or import the public key");
                        return false;
                    }
                    // Try to validate it's valid Base64
                    try {
                        java.util.Base64.getDecoder().decode(key);
                    } catch (Exception e) {
                        showError("Invalid public key format. Must be Base64 encoded.");
                        return false;
                    }
                    return true;
                }
            }
            case 2 -> {
                if (setupMode == SetupMode.ADMIN) {
                    // Validate admin info
                    if (adminUsernameField.getText().trim().isEmpty()) {
                        showError("Please enter a username");
                        return false;
                    }
                    if (adminEmailField.getText().trim().isEmpty()) {
                        showError("Please enter an email");
                        return false;
                    }
                    if (!adminEmailField.getText().matches("^[A-Za-z0-9+_.-]+@(.+)$")) {
                        showError("Invalid email format");
                        return false;
                    }
                    return true;
                }
            }
        }
        return true;
    }

    private void finishSetup() {
        try {
            LicenseManager licenseManager = LicenseManager.getInstance(dataDirectory);

            if (setupMode == SetupMode.ADMIN) {
                // Initialize with master password (generates key pair)
                licenseManager.initialize(masterPasswordField.getText());

                // Create admin license
                UserLicense adminLicense = licenseManager.createLicense(
                        adminUsernameField.getText().trim(),
                        adminEmailField.getText().trim(),
                        Role.SUPER_ADMIN,
                        "System",
                        0 // No expiration for super admin
                );

                // Save admin license
                Path licensePath = dataDirectory.resolve("admin" + LicenseManager.LICENSE_EXTENSION);
                licenseManager.saveLicense(adminLicense, licensePath);

                // Get public key for distribution
                String publicKey = licenseManager.exportPublicKey();

                result = new SetupResult(true, adminLicense, licensePath, publicKey);

                log.info("Admin setup complete. License saved to: {}", licensePath);

                // Show success with public key
                showAdminSetupComplete(publicKey, licensePath);

            } else {
                // Import public key
                licenseManager.importPublicKey(publicKeyArea.getText().trim());

                result = new SetupResult(true, null, null, null);

                log.info("Client setup complete. Public key imported.");

                ToastNotification.success("Setup complete! You can now login with a license file.");
                close();
            }

        } catch (Exception e) {
            log.error("Setup failed", e);
            showError("Setup failed: " + e.getMessage());
        }
    }

    private void showAdminSetupComplete(String publicKey, Path licensePath) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION);
        alert.setTitle("Setup Complete");
        alert.setHeaderText("Administrator setup successful!");

        VBox content = new VBox(12);
        content.setPadding(new Insets(10));

        Label info1 = new Label("Your admin license has been created at:");
        TextField pathField = new TextField(licensePath.toString());
        pathField.setEditable(false);
        pathField.setStyle("-fx-font-family: monospace; -fx-font-size: 11px;");

        Label info2 = new Label("\nPublic key for client machines:");
        TextArea keyArea = new TextArea(publicKey);
        keyArea.setEditable(false);
        keyArea.setPrefHeight(80);
        keyArea.setStyle("-fx-font-family: monospace; -fx-font-size: 10px;");

        Button copyBtn = new Button("Copy Public Key");
        copyBtn.setOnAction(e -> {
            javafx.scene.input.ClipboardContent clipContent = new javafx.scene.input.ClipboardContent();
            clipContent.putString(publicKey);
            javafx.scene.input.Clipboard.getSystemClipboard().setContent(clipContent);
            ToastNotification.success("Public key copied to clipboard");
        });

        Label info3 = new Label("\nDistribute this public key to client machines during their setup.");
        info3.setStyle("-fx-text-fill: #6c757d; -fx-font-size: 11px;");
        info3.setWrapText(true);

        content.getChildren().addAll(info1, pathField, info2, keyArea, copyBtn, info3);

        alert.getDialogPane().setContent(content);
        alert.getDialogPane().setPrefWidth(500);
        alert.initOwner(getOwner());
        alert.showAndWait();

        setResult(result);
        close();
    }

    private int calculatePasswordStrength(String password) {
        int strength = 0;
        if (password.length() >= 8) strength++;
        if (password.length() >= 12) strength++;
        if (password.matches(".*[A-Z].*")) strength++;
        if (password.matches(".*[a-z].*")) strength++;
        if (password.matches(".*[0-9].*")) strength++;
        if (password.matches(".*[!@#$%^&*()_+\\-=\\[\\]{};':\"\\\\|,.<>/?].*")) strength++;
        return strength;
    }

    private void showError(String message) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.setTitle("Error");
        alert.setHeaderText(null);
        alert.setContentText(message);
        alert.initOwner(getOwner());
        alert.showAndWait();
    }

    /**
     * Result of the setup wizard.
     */
    public static class SetupResult {
        private final boolean success;
        private final UserLicense adminLicense;
        private final Path licensePath;
        private final String publicKey;

        public SetupResult(boolean success, UserLicense adminLicense, Path licensePath, String publicKey) {
            this.success = success;
            this.adminLicense = adminLicense;
            this.licensePath = licensePath;
            this.publicKey = publicKey;
        }

        public boolean isSuccess() {
            return success;
        }

        public UserLicense getAdminLicense() {
            return adminLicense;
        }

        public Path getLicensePath() {
            return licensePath;
        }

        public String getPublicKey() {
            return publicKey;
        }
    }

    /**
     * Show the setup wizard.
     */
    public static SetupResult showWizard(Stage owner, Path dataDirectory) {
        SetupWizardDialog dialog = new SetupWizardDialog(owner, dataDirectory);
        return dialog.showAndWait().orElse(null);
    }
}
