package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.model.CloudProvider;
import com.agency.mtacontrol.model.Credentials;
import com.agency.mtacontrol.model.Server;
import com.agency.mtacontrol.model.SshCredentialProfile;
import com.agency.mtacontrol.model.Vault;
import com.agency.mtacontrol.security.VaultService;
import com.agency.mtacontrol.service.ssh.SshConnectionService;
import com.agency.mtacontrol.ui.components.DialogStyler;
import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.stage.FileChooser;
import javafx.stage.Modality;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import java.io.File;
import java.nio.file.Files;
import java.util.UUID;

/**
 * Dialog for adding or editing a manual VPS server.
 * Supports password and SSH key authentication.
 */
public class AddManualServerDialog extends Dialog<Server> {

    private static final String COLOR_HEADER = AppTheme.bgSecondary();
    private static final String COLOR_ACCENT = AppTheme.PRIMARY;

    private final VaultService vaultService;
    private final Server existingServer;
    private final boolean isEditMode;

    // Form fields
    private TextField labelField;
    private TextField hostField;
    private TextField portField;
    private TextField usernameField;
    private ComboBox<String> authTypeCombo;
    private PasswordField passwordField;
    private TextArea privateKeyArea;
    private PasswordField passphraseField;
    private Button browseKeyBtn;
    private Button testConnectionBtn;
    private Label statusLabel;

    // Containers for conditional visibility
    private VBox passwordContainer;
    private VBox keyContainer;

    public AddManualServerDialog(VaultService vaultService, Server existingServer) {
        this.vaultService = vaultService;
        this.existingServer = existingServer;
        this.isEditMode = existingServer != null;

        setTitle(isEditMode ? "Edit Manual Server" : "Add Manual Server");
        initModality(Modality.APPLICATION_MODAL);
        setHeaderText(null);
        setResizable(false);

        buildUI();
        setupResultConverter();
        setupAuthTypeSwitch();

        if (isEditMode) {
            populateFields();
        }

        DialogStyler.applyStandardStyling(this);
    }

    private void buildUI() {
        DialogPane dialogPane = getDialogPane();
        dialogPane.getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        dialogPane.setPrefWidth(500);
        dialogPane.setStyle("-fx-background-color: " + AppTheme.surface() + ";");

        // Style buttons
        Button okButton = (Button) dialogPane.lookupButton(ButtonType.OK);
        okButton.setText(isEditMode ? "Save" : "Add Server");
        okButton.setStyle("-fx-background-color: " + COLOR_ACCENT + "; -fx-text-fill: " + AppTheme.TEXT_INVERSE + "; " +
                "-fx-font-weight: bold; -fx-padding: 8 24; -fx-background-radius: 8;");

        // Main container
        VBox container = new VBox(0);
        container.setStyle("-fx-background-color: " + AppTheme.surface() + ";");

        // Header
        container.getChildren().add(buildHeader());

        // Form content
        container.getChildren().add(buildForm());

        dialogPane.setContent(container);
    }

    private HBox buildHeader() {
        HBox headerBox = new HBox(12);
        headerBox.setAlignment(Pos.CENTER_LEFT);
        headerBox.setPadding(new Insets(16, 20, 16, 20));
        headerBox.setStyle("-fx-background-color: " + COLOR_HEADER + "; -fx-border-color: " + AppTheme.border() + "; -fx-border-width: 0 0 1 0;");

        // Icon
        StackPane iconBox = new StackPane();
        iconBox.setPrefSize(40, 40);
        iconBox.setStyle("-fx-background-color: " + COLOR_ACCENT + "; -fx-background-radius: 20;");

        FontIcon icon = new FontIcon(FontAwesomeSolid.SERVER);
        icon.setIconSize(20);
        icon.setIconColor(Color.WHITE);
        iconBox.getChildren().add(icon);

        // Title
        Label titleLabel = new Label(isEditMode ? "Edit VPS Server" : "Add VPS Server");
        titleLabel.setStyle("-fx-font-size: 18px; -fx-font-weight: 600; -fx-text-fill: " + AppTheme.textPrimary() + ";");

        Label subtitleLabel = new Label("Configure SSH connection to your server");
        subtitleLabel.setStyle("-fx-font-size: 12px; -fx-text-fill: " + AppTheme.textSecondary() + ";");

        VBox titleBox = new VBox(2, titleLabel, subtitleLabel);

        headerBox.getChildren().addAll(iconBox, titleBox);
        return headerBox;
    }

    private VBox buildForm() {
        VBox form = new VBox(16);
        form.setPadding(new Insets(20));
        form.setStyle("-fx-background-color: " + AppTheme.surface() + ";");

        // Server Label
        labelField = new TextField();
        labelField.setPromptText("My Production Server");
        form.getChildren().add(createFormField("Server Label *", labelField,
                "A friendly name to identify this server"));

        // SSH Host
        hostField = new TextField();
        hostField.setPromptText("192.168.1.100 or example.com");
        form.getChildren().add(createFormField("SSH Host *", hostField,
                "IP address or hostname"));

        // SSH Port
        portField = new TextField("22");
        portField.setPrefWidth(80);
        form.getChildren().add(createFormField("SSH Port", portField,
                "Default is 22"));

        // Username
        usernameField = new TextField();
        usernameField.setPromptText("root");
        form.getChildren().add(createFormField("Username", usernameField,
                "SSH username for authentication"));

        // Load from SSH Profile
        ComboBox<String> profileCombo = new ComboBox<>();
        profileCombo.getItems().add("-- Enter manually --");
        if (vaultService != null && vaultService.getCurrentVault() != null) {
            Vault vault = vaultService.getCurrentVault();
            for (var profile : vault.getSshProfiles()) {
                if (profile.isConfigured()) {
                    String scopeLabel = switch (profile.getScope()) {
                        case GLOBAL -> "[Global]";
                        case PROVIDER -> "[" + (profile.getScopeProvider() != null ? profile.getScopeProvider() : "Provider") + "]";
                        case CUSTOM -> "[Custom]";
                    };
                    profileCombo.getItems().add(scopeLabel + " " + profile.getName() + " (" + profile.getUsername() + ")");
                }
            }
        }
        profileCombo.setValue("-- Enter manually --");
        profileCombo.setMaxWidth(Double.MAX_VALUE);
        profileCombo.setOnAction(ev -> {
            String sel = profileCombo.getValue();
            if (sel == null || sel.equals("-- Enter manually --")) return;
            if (vaultService == null || vaultService.getCurrentVault() == null) return;
            for (var profile : vaultService.getCurrentVault().getSshProfiles()) {
                String scopeLabel = switch (profile.getScope()) {
                    case GLOBAL -> "[Global]";
                    case PROVIDER -> "[" + (profile.getScopeProvider() != null ? profile.getScopeProvider() : "Provider") + "]";
                    case CUSTOM -> "[Custom]";
                };
                String display = scopeLabel + " " + profile.getName() + " (" + profile.getUsername() + ")";
                if (display.equals(sel) && profile.isConfigured()) {
                    usernameField.setText(profile.getUsername());
                    portField.setText(String.valueOf(profile.getPort()));
                    if ("key".equals(profile.getAuthType())) {
                        authTypeCombo.setValue("SSH Key");
                        privateKeyArea.setText(profile.getPrivateKey() != null ? profile.getPrivateKey() : "");
                        passphraseField.setText(profile.getPassphrase() != null ? profile.getPassphrase() : "");
                    } else {
                        authTypeCombo.setValue("Password");
                        passwordField.setText(profile.getPassword() != null ? profile.getPassword() : "");
                    }
                    break;
                }
            }
        });
        form.getChildren().add(createFormField("Load from SSH Profile", profileCombo,
                "Populate credentials from a saved SSH profile"));

        // Auth Type
        authTypeCombo = new ComboBox<>();
        authTypeCombo.getItems().addAll("SSH Key", "Password");
        authTypeCombo.setValue("SSH Key");
        authTypeCombo.setMaxWidth(Double.MAX_VALUE);
        form.getChildren().add(createFormField("Authentication", authTypeCombo,
                "Choose your authentication method"));

        // Password fields (hidden by default)
        passwordContainer = new VBox(8);
        passwordField = new PasswordField();
        passwordField.setPromptText("Enter password");
        passwordContainer.getChildren().add(createFormField("Password", passwordField, null));
        passwordContainer.setVisible(false);
        passwordContainer.setManaged(false);
        form.getChildren().add(passwordContainer);

        // SSH Key fields (visible by default)
        keyContainer = new VBox(8);

        // Private key text area with browse button
        privateKeyArea = new TextArea();
        privateKeyArea.setPromptText("-----BEGIN OPENSSH PRIVATE KEY-----\n...\n-----END OPENSSH PRIVATE KEY-----");
        privateKeyArea.setPrefRowCount(6);
        privateKeyArea.setWrapText(true);
        privateKeyArea.setStyle("-fx-font-family: monospace; -fx-font-size: 11px;");

        browseKeyBtn = new Button("Browse...");
        browseKeyBtn.setOnAction(e -> browsePrivateKey());

        VBox keyFieldBox = createFormField("Private Key", privateKeyArea,
                "Paste your private key or browse to select a file");
        HBox browseBox = new HBox(10);
        browseBox.setAlignment(Pos.CENTER_RIGHT);
        browseBox.getChildren().add(browseKeyBtn);
        keyFieldBox.getChildren().add(browseBox);
        keyContainer.getChildren().add(keyFieldBox);

        // Passphrase
        passphraseField = new PasswordField();
        passphraseField.setPromptText("Leave empty if key is not encrypted");
        keyContainer.getChildren().add(createFormField("Key Passphrase", passphraseField,
                "Optional: Only if your key is encrypted"));

        form.getChildren().add(keyContainer);

        // Test Connection button
        HBox testBox = new HBox(10);
        testBox.setAlignment(Pos.CENTER_LEFT);

        testConnectionBtn = new Button("Test Connection");
        testConnectionBtn.setStyle("-fx-background-color: " + AppTheme.SUCCESS + "; -fx-text-fill: " + AppTheme.TEXT_INVERSE + "; " +
                "-fx-padding: 8 16; -fx-background-radius: 8;");
        FontIcon testIcon = new FontIcon(FontAwesomeSolid.PLUG);
        testIcon.setIconSize(14);
        testIcon.setIconColor(Color.WHITE);
        testConnectionBtn.setGraphic(testIcon);
        testConnectionBtn.setOnAction(e -> testConnection());

        statusLabel = new Label();
        statusLabel.setWrapText(true);

        testBox.getChildren().addAll(testConnectionBtn, statusLabel);

        Separator separator = new Separator();
        form.getChildren().addAll(separator, testBox);

        return form;
    }

    private VBox createFormField(String label, Control field, String hint) {
        VBox container = new VBox(4);

        Label lbl = new Label(label);
        lbl.setStyle("-fx-font-weight: 600; -fx-font-size: 13px; -fx-text-fill: " + AppTheme.textPrimary() + ";");

        container.getChildren().add(lbl);
        container.getChildren().add(field);

        if (hint != null) {
            Label hintLbl = new Label(hint);
            hintLbl.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.textSecondary() + ";");
            container.getChildren().add(hintLbl);
        }

        if (field instanceof TextField) {
            ((TextField) field).setStyle("-fx-padding: 8; -fx-border-color: " + AppTheme.border() + "; -fx-border-radius: 8; -fx-background-radius: 8;");
            ((TextField) field).setPrefHeight(40);
        } else if (field instanceof TextArea) {
            ((TextArea) field).setStyle("-fx-padding: 8; -fx-border-color: " + AppTheme.border() + "; -fx-border-radius: 8; -fx-background-radius: 8;");
        } else if (field instanceof ComboBox) {
            ((ComboBox<?>) field).setStyle("-fx-padding: 4; -fx-border-color: " + AppTheme.border() + "; -fx-border-radius: 8; -fx-background-radius: 8;");
        }

        return container;
    }

    private void setupAuthTypeSwitch() {
        authTypeCombo.valueProperty().addListener((obs, oldVal, newVal) -> {
            boolean isPassword = "Password".equals(newVal);
            passwordContainer.setVisible(isPassword);
            passwordContainer.setManaged(isPassword);
            keyContainer.setVisible(!isPassword);
            keyContainer.setManaged(!isPassword);
        });
    }

    private void setupResultConverter() {
        setResultConverter(buttonType -> {
            if (buttonType == ButtonType.OK) {
                return createServer();
            }
            return null;
        });

        // Validate before closing
        Button okButton = (Button) getDialogPane().lookupButton(ButtonType.OK);
        okButton.addEventFilter(javafx.event.ActionEvent.ACTION, event -> {
            if (!validateForm()) {
                event.consume();
            }
        });
    }

    private boolean validateForm() {
        StringBuilder errors = new StringBuilder();

        if (labelField.getText().isBlank()) {
            errors.append("• Server label is required\n");
        }
        if (hostField.getText().isBlank()) {
            errors.append("• SSH host is required\n");
        }
        if (usernameField.getText().isBlank()) {
            errors.append("• Username is required\n");
        }

        try {
            int port = Integer.parseInt(portField.getText());
            if (port < 1 || port > 65535) {
                errors.append("• Port must be between 1 and 65535\n");
            }
        } catch (NumberFormatException e) {
            errors.append("• Invalid port number\n");
        }

        if ("Password".equals(authTypeCombo.getValue())) {
            if (passwordField.getText().isBlank()) {
                errors.append("• Password is required\n");
            }
        } else {
            if (privateKeyArea.getText().isBlank()) {
                errors.append("• Private key is required\n");
            }
        }

        if (errors.length() > 0) {
            Alert alert = new Alert(Alert.AlertType.ERROR);
            alert.setTitle("Validation Error");
            alert.setHeaderText("Please fix the following errors:");
            alert.setContentText(errors.toString());
            alert.initOwner(getDialogPane().getScene().getWindow());
            alert.showAndWait();
            return false;
        }

        return true;
    }

    private Server createServer() {
        Server server = isEditMode ? existingServer : new Server();

        if (!isEditMode) {
            server.setId(UUID.randomUUID().toString());
        }

        server.setLabel(labelField.getText().trim());
        server.setSshHost(hostField.getText().trim());
        server.setSshPort(Integer.parseInt(portField.getText().trim()));
        server.setSshUsername(usernameField.getText().trim());
        server.setSshAuthType("Password".equals(authTypeCombo.getValue()) ? "password" : "key");
        server.setProvider(CloudProvider.MANUAL);
        server.setPrimaryPublicIp(hostField.getText().trim());

        // Save credentials to vault
        saveCredentials(server);

        return server;
    }

    private void saveCredentials(Server server) {
        Vault vault = vaultService.getCurrentVault();
        if (vault == null) return;

        // Find or create credentials for this server
        Credentials.SshCredentials creds = vault.getVisibleCredentials().stream()
                .filter(c -> c instanceof Credentials.SshCredentials)
                .map(c -> (Credentials.SshCredentials) c)
                .filter(c -> server.getId().equals(c.getServerId()))
                .findFirst()
                .orElse(null);

        if (creds == null) {
            creds = new Credentials.SshCredentials();
            creds.setId(UUID.randomUUID().toString());
            creds.setServerId(server.getId());
            vault.addCredential(creds);
        }

        creds.setLabel(server.getLabel() + " SSH");
        creds.setHost(hostField.getText().trim());
        creds.setPort(Integer.parseInt(portField.getText().trim()));
        creds.setUsername(usernameField.getText().trim());

        if ("Password".equals(authTypeCombo.getValue())) {
            creds.setAuthType("password");
            creds.setPassword(passwordField.getText());
            creds.setPrivateKey(null);
            creds.setPassphrase(null);
        } else {
            creds.setAuthType("key");
            creds.setPassword(null);
            creds.setPrivateKey(privateKeyArea.getText());
            creds.setPassphrase(passphraseField.getText().isBlank() ? null : passphraseField.getText());
        }
    }

    private void populateFields() {
        if (existingServer == null) return;

        labelField.setText(existingServer.getLabel() != null ? existingServer.getLabel() : "");
        hostField.setText(existingServer.getSshHost() != null ? existingServer.getSshHost() : "");
        portField.setText(String.valueOf(existingServer.getSshPort()));
        usernameField.setText(existingServer.getSshUsername() != null ? existingServer.getSshUsername() : "");

        String authType = existingServer.getSshAuthType();
        authTypeCombo.setValue("password".equalsIgnoreCase(authType) ? "Password" : "SSH Key");

        // Load credentials from vault
        Vault vault = vaultService.getCurrentVault();
        if (vault != null) {
            vault.getVisibleCredentials().stream()
                    .filter(c -> c instanceof Credentials.SshCredentials)
                    .map(c -> (Credentials.SshCredentials) c)
                    .filter(c -> existingServer.getId().equals(c.getServerId()))
                    .findFirst()
                    .ifPresent(creds -> {
                        if ("password".equals(creds.getAuthType())) {
                            passwordField.setText(creds.getPassword() != null ? creds.getPassword() : "");
                        } else {
                            privateKeyArea.setText(creds.getPrivateKey() != null ? creds.getPrivateKey() : "");
                            passphraseField.setText(creds.getPassphrase() != null ? creds.getPassphrase() : "");
                        }
                    });
        }
    }

    private void browsePrivateKey() {
        FileChooser fileChooser = new FileChooser();
        fileChooser.setTitle("Select Private Key File");
        fileChooser.setInitialDirectory(new File(System.getProperty("user.home") + "/.ssh"));
        fileChooser.getExtensionFilters().addAll(
                new FileChooser.ExtensionFilter("All Files", "*"),
                new FileChooser.ExtensionFilter("PEM Files", "*.pem"),
                new FileChooser.ExtensionFilter("Key Files", "id_rsa", "id_ed25519", "id_ecdsa")
        );

        File file = fileChooser.showOpenDialog(getDialogPane().getScene().getWindow());
        if (file != null) {
            try {
                String keyContent = Files.readString(file.toPath());
                privateKeyArea.setText(keyContent);
            } catch (Exception e) {
                Alert alert = new Alert(Alert.AlertType.ERROR);
                alert.setTitle("Error");
                alert.setHeaderText("Failed to read key file");
                alert.setContentText(e.getMessage());
                alert.showAndWait();
            }
        }
    }

    private void testConnection() {
        // Validate required fields first
        if (hostField.getText().isBlank() || usernameField.getText().isBlank()) {
            statusLabel.setText("Please fill in host and username");
            statusLabel.setStyle("-fx-text-fill: " + AppTheme.DANGER + ";");
            return;
        }

        testConnectionBtn.setDisable(true);
        statusLabel.setText("Testing connection...");
        statusLabel.setStyle("-fx-text-fill: " + AppTheme.PRIMARY + ";");

        // Create credentials for test
        Credentials.SshCredentials testCreds = new Credentials.SshCredentials();
        testCreds.setHost(hostField.getText().trim());
        try {
            testCreds.setPort(Integer.parseInt(portField.getText().trim()));
        } catch (NumberFormatException e) {
            testCreds.setPort(22);
        }
        testCreds.setUsername(usernameField.getText().trim());

        if ("Password".equals(authTypeCombo.getValue())) {
            testCreds.setAuthType("password");
            testCreds.setPassword(passwordField.getText());
        } else {
            testCreds.setAuthType("key");
            testCreds.setPrivateKey(privateKeyArea.getText());
            testCreds.setPassphrase(passphraseField.getText().isBlank() ? null : passphraseField.getText());
        }

        Task<SshConnectionService.ConnectionInfo> testTask = new Task<>() {
            @Override
            protected SshConnectionService.ConnectionInfo call() {
                SshConnectionService sshService = new SshConnectionService();
                return sshService.testConnection(testCreds);
            }
        };

        testTask.setOnSucceeded(event -> {
            testConnectionBtn.setDisable(false);
            SshConnectionService.ConnectionInfo result = testTask.getValue();
            if (result.connected) {
                statusLabel.setText("✓ Connection successful!");
                statusLabel.setStyle("-fx-text-fill: " + AppTheme.SUCCESS + "; -fx-font-weight: bold;");
            } else {
                statusLabel.setText("✗ Failed: " + (result.error != null ? result.error : "Unknown error"));
                statusLabel.setStyle("-fx-text-fill: " + AppTheme.DANGER + ";");
            }
        });

        testTask.setOnFailed(event -> {
            testConnectionBtn.setDisable(false);
            Throwable ex = testTask.getException();
            statusLabel.setText("✗ Error: " + (ex != null ? ex.getMessage() : "Unknown error"));
            statusLabel.setStyle("-fx-text-fill: " + AppTheme.DANGER + ";");
        });

        new Thread(testTask).start();
    }
}
