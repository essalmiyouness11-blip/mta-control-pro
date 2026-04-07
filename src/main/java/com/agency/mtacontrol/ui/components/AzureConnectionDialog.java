package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.service.cloud.CloudAccount;
import com.agency.mtacontrol.service.cloud.azure.AzureCredentialsManager;
import com.agency.mtacontrol.service.cloud.azure.AzureCredentialsManager.AuthMethod;
import com.agency.mtacontrol.ui.components.DialogStyler;
import com.agency.mtacontrol.ui.theme.AppTheme;
import com.agency.mtacontrol.service.cloud.common.ConnectionTestResult;
import com.azure.identity.DeviceCodeInfo;
import javafx.animation.FadeTransition;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.stage.FileChooser;
import javafx.stage.Modality;
import javafx.util.Duration;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import java.awt.Desktop;
import java.io.File;
import java.net.URI;
import java.util.concurrent.CompletableFuture;
import com.agency.mtacontrol.service.ThreadPoolManager;

/**
 * Professional Azure Connection Dialog with MFA support.
 * Supports multiple authentication methods:
 * - Device Code Flow (MFA) - User gets a code to enter at microsoft.com/devicelogin
 * - Interactive Browser (MFA) - Opens browser for authentication
 * - Azure CLI (MFA) - Uses existing 'az login' session
 * - Service Principal - Client ID + Secret (no MFA)
 */
public class AzureConnectionDialog extends Dialog<ConnectionTestResult> {

    // Azure Colors
    private static final String COLOR_HEADER = AppTheme.PRIMARY;
    private static final String COLOR_AZURE_BLUE = AppTheme.PRIMARY;
    private static final String COLOR_AZURE_HOVER = "#106EBE";
    private static final String COLOR_SUCCESS = AppTheme.SUCCESS;
    private static final String COLOR_DANGER = AppTheme.DANGER;
    private static final String COLOR_WARNING = AppTheme.WARNING;
    private static final String COLOR_TEXT_PRIMARY = AppTheme.SURFACE;
    private static final String COLOR_TEXT_SECONDARY = AppTheme.TEXT_SECONDARY;
    private static final String COLOR_CARD_BG = AppTheme.BG_PRIMARY;

    private final AzureCredentialsManager credentialsManager;
    private final CloudAccount account;

    // UI Components
    private VBox mainContent;
    private ComboBox<AuthMethod> authMethodCombo;
    private PasswordField clientSecretField;
    private Button actionButton;
    private ProgressIndicator progressIndicator;
    private Label statusLabel;
    private ConnectionTestResult lastSuccessfulResult;

    // Device code UI components
    private VBox deviceCodeCard;
    private Label deviceCodeLabel;
    private Label verificationUrlLabel;
    private Button copyCodeButton;
    private Button openBrowserButton;

    // Certificate UI components
    private VBox certificateCard;
    private TextField certificatePathField;
    private PasswordField certificatePasswordField;
    private Button certificateBrowseButton;

    // Managed Identity UI components
    private VBox managedIdentityCard;
    private TextField managedIdentityClientIdField;
    private Label managedIdentityStatusLabel;

    public AzureConnectionDialog(AzureCredentialsManager credentialsManager, CloudAccount account) {
        this.credentialsManager = credentialsManager;
        this.account = account;

        setTitle("Azure Connection");
        initModality(Modality.APPLICATION_MODAL);
        setHeaderText(null);
        setResizable(true);

        // Set up device code callback
        credentialsManager.setDeviceCodeCallback(this::handleDeviceCode);

        buildUI();

        setResultConverter(buttonType -> lastSuccessfulResult);

        DialogStyler.applyStandardStyling(this);
    }

    private void buildUI() {
        DialogPane dialogPane = getDialogPane();
        dialogPane.getButtonTypes().add(ButtonType.CLOSE);
        dialogPane.setMinWidth(440);
        dialogPane.setPrefWidth(520);
        dialogPane.setMaxWidth(700);
        dialogPane.setMinHeight(400);
        dialogPane.setPrefHeight(650);
        dialogPane.setMaxHeight(900);
        dialogPane.setStyle("-fx-padding: 0; -fx-background-color: " + AppTheme.surface() + "; -fx-background-radius: 8;");

        // Hide default close button
        Button closeBtn = (Button) dialogPane.lookupButton(ButtonType.CLOSE);
        closeBtn.setVisible(false);
        closeBtn.setManaged(false);

        // Main container
        VBox container = new VBox(0);
        container.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-background-radius: 8;");

        // Header stays outside scroll area (always visible)
        container.getChildren().add(buildHeader());

        // Main content
        mainContent = new VBox(0);
        mainContent.setStyle("-fx-background-color: " + AppTheme.surface() + ";");

        if (credentialsManager.hasActiveSession()) {
            mainContent.getChildren().add(buildConnectedContent());
        } else {
            mainContent.getChildren().add(buildLoginContent());
        }

        // Wrap mainContent in ScrollPane for responsiveness
        ScrollPane scrollPane = new ScrollPane(mainContent);
        scrollPane.setFitToWidth(true);
        scrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scrollPane.setStyle("-fx-background-color: transparent; -fx-background: transparent; -fx-padding: 0;");
        VBox.setVgrow(scrollPane, Priority.ALWAYS);

        container.getChildren().add(scrollPane);
        dialogPane.setContent(container);
    }

    private VBox buildHeader() {
        VBox header = new VBox(0);
        header.setStyle("-fx-background-color: " + COLOR_HEADER + ";");

        // Top section with logo and title
        HBox topSection = new HBox(12);
        topSection.setAlignment(Pos.CENTER_LEFT);
        topSection.setPadding(new Insets(16, 20, 16, 20));

        // Azure icon box
        StackPane iconBox = new StackPane();
        iconBox.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-background-radius: 6;");
        iconBox.setMinSize(40, 40);
        iconBox.setMaxSize(40, 40);

        FontIcon cloudIcon = new FontIcon(FontAwesomeSolid.CLOUD);
        cloudIcon.setIconSize(20);
        cloudIcon.setIconColor(Color.web(COLOR_AZURE_BLUE));
        iconBox.getChildren().add(cloudIcon);

        // Title section
        VBox titleSection = new VBox(2);
        titleSection.setAlignment(Pos.CENTER_LEFT);

        boolean isConnected = credentialsManager.hasActiveSession();

        Label title = new Label(isConnected ? "Connected to Azure" : "Azure Authentication");
        title.setStyle("-fx-font-size: 16px; -fx-font-weight: bold; -fx-text-fill: " + COLOR_TEXT_PRIMARY + ";");

        String subtitleText = isConnected ?
                "Subscription: " + maskId(account.getAzureSubscriptionId()) :
                "Multi-Factor Authentication Supported";
        Label subtitle = new Label(subtitleText);
        subtitle.setStyle("-fx-font-size: 11px; -fx-text-fill: " + COLOR_TEXT_SECONDARY + ";");

        titleSection.getChildren().addAll(title, subtitle);

        // Spacer
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        // Close button
        Button closeButton = new Button();
        closeButton.setStyle("-fx-background-color: transparent; -fx-padding: 8; -fx-cursor: hand;");
        FontIcon closeIcon = new FontIcon(FontAwesomeSolid.TIMES);
        closeIcon.setIconSize(14);
        closeIcon.setIconColor(Color.web(COLOR_TEXT_SECONDARY));
        closeButton.setGraphic(closeIcon);
        closeButton.setOnAction(e -> close());
        closeButton.setOnMouseEntered(e -> closeIcon.setIconColor(Color.WHITE));
        closeButton.setOnMouseExited(e -> closeIcon.setIconColor(Color.web(COLOR_TEXT_SECONDARY)));

        topSection.getChildren().addAll(iconBox, titleSection, spacer, closeButton);

        // Status section (for connected state)
        if (isConnected) {
            HBox statusSection = new HBox(8);
            statusSection.setAlignment(Pos.CENTER_LEFT);
            statusSection.setPadding(new Insets(0, 20, 12, 20));

            Circle statusDot = new Circle(4);
            statusDot.setFill(Color.web(COLOR_SUCCESS));

            // Pulse animation for status dot
            FadeTransition pulse = new FadeTransition(Duration.millis(1000), statusDot);
            pulse.setFromValue(1.0);
            pulse.setToValue(0.4);
            pulse.setCycleCount(Timeline.INDEFINITE);
            pulse.setAutoReverse(true);
            pulse.play();

            Label statusLbl = new Label(credentialsManager.getAuthMethod().getDisplayName() + " authenticated");
            statusLbl.setStyle("-fx-font-size: 12px; -fx-text-fill: " + COLOR_SUCCESS + "; -fx-font-weight: bold;");

            statusSection.getChildren().addAll(statusDot, statusLbl);
            header.getChildren().addAll(topSection, statusSection);
        } else {
            header.getChildren().add(topSection);
        }

        return header;
    }

    private VBox buildLoginContent() {
        VBox content = new VBox(16);
        content.setPadding(new Insets(24));
        content.setAlignment(Pos.CENTER);

        // Auth method selector card
        VBox authMethodCard = new VBox(12);
        authMethodCard.setStyle("-fx-background-color: " + COLOR_CARD_BG + "; -fx-background-radius: 8; -fx-padding: 16;");
        authMethodCard.setMaxWidth(Double.MAX_VALUE);

        Label authMethodTitle = new Label("Authentication Method");
        authMethodTitle.setStyle("-fx-font-size: 12px; -fx-font-weight: bold; -fx-text-fill: #666666;");

        authMethodCombo = new ComboBox<>();
        authMethodCombo.getItems().addAll(AuthMethod.values());
        authMethodCombo.setValue(credentialsManager.getAuthMethod());
        authMethodCombo.setMaxWidth(Double.MAX_VALUE);
        authMethodCombo.setStyle("-fx-font-size: 13px;");

        // Custom cell factory for better display
        authMethodCombo.setCellFactory(lv -> new ListCell<AuthMethod>() {
            @Override
            protected void updateItem(AuthMethod item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setGraphic(null);
                } else {
                    VBox box = new VBox(2);
                    Label name = new Label(item.getDisplayName());
                    name.setStyle("-fx-font-weight: bold; -fx-font-size: 12px;");
                    Label desc = new Label(item.getDescription());
                    desc.setStyle("-fx-text-fill: #5E6C84; -fx-font-size: 10px;");

                    // MFA badge
                    if (item.supportsMfa()) {
                        HBox nameRow = new HBox(6);
                        nameRow.setAlignment(Pos.CENTER_LEFT);
                        Label mfaBadge = new Label("MFA");
                        mfaBadge.setStyle("-fx-background-color: #4CAF50; -fx-text-fill: white; " +
                                "-fx-padding: 1 4; -fx-background-radius: 3; -fx-font-size: 9px;");
                        nameRow.getChildren().addAll(name, mfaBadge);
                        box.getChildren().addAll(nameRow, desc);
                    } else {
                        box.getChildren().addAll(name, desc);
                    }

                    setGraphic(box);
                }
            }
        });

        authMethodCombo.setButtonCell(new ListCell<AuthMethod>() {
            @Override
            protected void updateItem(AuthMethod item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                } else {
                    setText(item.getDisplayName() + (item.supportsMfa() ? " (MFA)" : ""));
                }
            }
        });

        authMethodCombo.setOnAction(e -> {
            AuthMethod selected = authMethodCombo.getValue();
            credentialsManager.setAuthMethod(selected);
            updateAuthMethodUI(selected);
        });

        authMethodCard.getChildren().addAll(authMethodTitle, authMethodCombo);

        // Connection info card
        VBox connectionCard = new VBox(12);
        connectionCard.setStyle("-fx-background-color: " + COLOR_CARD_BG + "; -fx-background-radius: 8; -fx-padding: 16;");
        connectionCard.setMaxWidth(Double.MAX_VALUE);

        Label connectionTitle = new Label("Connection Details");
        connectionTitle.setStyle("-fx-font-size: 12px; -fx-font-weight: bold; -fx-text-fill: #666666;");

        GridPane connectionGrid = new GridPane();
        connectionGrid.setHgap(12);
        connectionGrid.setVgap(8);

        if (account.getAzureTenantId() != null) {
            addInfoRow(connectionGrid, 0, "Tenant ID", maskId(account.getAzureTenantId()), FontAwesomeSolid.BUILDING);
        }
        if (account.getAzureClientId() != null) {
            addInfoRow(connectionGrid, 1, "Client ID", maskId(account.getAzureClientId()), FontAwesomeSolid.ID_CARD);
        }
        addInfoRow(connectionGrid, 2, "Subscription", maskId(account.getAzureSubscriptionId()), FontAwesomeSolid.LAYER_GROUP);

        connectionCard.getChildren().addAll(connectionTitle, connectionGrid);

        // Device code card (hidden initially, shown during device code flow)
        deviceCodeCard = buildDeviceCodeCard();
        deviceCodeCard.setVisible(false);
        deviceCodeCard.setManaged(false);

        // Client Secret input card (for Service Principal)
        VBox secretCard = buildSecretInputCard();

        // Certificate input card (for Certificate auth)
        VBox certCard = buildCertificateInputCard();
        certCard.setVisible(false);
        certCard.setManaged(false);

        // Managed Identity card
        VBox miCard = buildManagedIdentityCard();
        miCard.setVisible(false);
        miCard.setManaged(false);

        // Status label
        statusLabel = new Label();
        statusLabel.setStyle("-fx-font-size: 12px;");
        statusLabel.setVisible(false);
        statusLabel.setManaged(false);
        statusLabel.setWrapText(true);
        statusLabel.setMaxWidth(400);
        statusLabel.setAlignment(Pos.CENTER);

        // Progress indicator
        progressIndicator = new ProgressIndicator();
        progressIndicator.setMaxSize(24, 24);
        progressIndicator.setVisible(false);

        // Action button
        actionButton = new Button("Connect");
        actionButton.setPrefWidth(200);
        actionButton.setMaxWidth(200);
        actionButton.setPrefHeight(44);
        updateActionButtonStyle(false);

        FontIcon lockIcon = new FontIcon(FontAwesomeSolid.LOCK);
        lockIcon.setIconSize(12);
        lockIcon.setIconColor(Color.WHITE);
        actionButton.setGraphic(lockIcon);
        actionButton.setGraphicTextGap(8);

        actionButton.setOnAction(e -> connect());

        // Update UI based on current auth method
        updateAuthMethodUI(credentialsManager.getAuthMethod());

        content.getChildren().addAll(authMethodCard, connectionCard, deviceCodeCard, secretCard, certCard, miCard, statusLabel, actionButton);
        return content;
    }

    private VBox buildSecretInputCard() {
        VBox secretCard = new VBox(16);
        secretCard.setAlignment(Pos.CENTER);
        secretCard.setStyle("-fx-background-color: " + AppTheme.bgPrimary() + "; -fx-background-radius: 8; -fx-padding: 24; " +
                "-fx-border-color: #E0E0E0; -fx-border-radius: 8; -fx-border-width: 1;");
        secretCard.setMaxWidth(Double.MAX_VALUE);

        Label secretTitle = new Label("Enter Client Secret");
        secretTitle.setStyle("-fx-font-size: 14px; -fx-font-weight: bold; -fx-text-fill: #333333;");

        Label secretHint = new Label("Service Principal client secret for authentication");
        secretHint.setStyle("-fx-font-size: 11px; -fx-text-fill: #5E6C84;");

        clientSecretField = new PasswordField();
        clientSecretField.setPromptText("Enter client secret");
        clientSecretField.setPrefWidth(300);
        clientSecretField.setMaxWidth(300);
        clientSecretField.setStyle("-fx-font-size: 14px; " +
                "-fx-background-color: " + AppTheme.surface() + "; -fx-background-radius: 6; " +
                "-fx-border-color: #DDDDDD; -fx-border-radius: 6; -fx-border-width: 1; " +
                "-fx-padding: 12; -fx-prompt-text-fill: " + AppTheme.TEXT_PLACEHOLDER + ";");

        clientSecretField.focusedProperty().addListener((obs, wasFocused, isFocused) -> {
            if (isFocused) {
                clientSecretField.setStyle("-fx-font-size: 14px; " +
                        "-fx-background-color: " + AppTheme.surface() + "; -fx-background-radius: 6; " +
                        "-fx-border-color: " + COLOR_AZURE_BLUE + "; -fx-border-radius: 6; -fx-border-width: 2; " +
                        "-fx-padding: 12; -fx-prompt-text-fill: " + AppTheme.TEXT_PLACEHOLDER + ";");
            } else {
                clientSecretField.setStyle("-fx-font-size: 14px; " +
                        "-fx-background-color: " + AppTheme.surface() + "; -fx-background-radius: 6; " +
                        "-fx-border-color: #DDDDDD; -fx-border-radius: 6; -fx-border-width: 1; " +
                        "-fx-padding: 12; -fx-prompt-text-fill: " + AppTheme.TEXT_PLACEHOLDER + ";");
            }
        });

        clientSecretField.textProperty().addListener((obs, oldVal, newVal) -> {
            if (actionButton != null && credentialsManager.getAuthMethod() == AuthMethod.SERVICE_PRINCIPAL) {
                actionButton.setDisable(newVal == null || newVal.trim().isEmpty());
            }
        });

        clientSecretField.setOnAction(e -> {
            if (!actionButton.isDisabled()) {
                connect();
            }
        });

        secretCard.getChildren().addAll(secretTitle, secretHint, clientSecretField);
        return secretCard;
    }

    private VBox buildCertificateInputCard() {
        VBox certCard = new VBox(16);
        certCard.setAlignment(Pos.CENTER);
        certCard.setStyle("-fx-background-color: " + AppTheme.bgPrimary() + "; -fx-background-radius: 8; -fx-padding: 24; " +
                "-fx-border-color: #E0E0E0; -fx-border-radius: 8; -fx-border-width: 1;");
        certCard.setMaxWidth(Double.MAX_VALUE);

        // Title with security badge
        HBox titleRow = new HBox(8);
        titleRow.setAlignment(Pos.CENTER);
        Label certTitle = new Label("Certificate Authentication");
        certTitle.setStyle("-fx-font-size: 14px; -fx-font-weight: bold; -fx-text-fill: #333333;");
        Label securityBadge = new Label("HIGH SECURITY");
        securityBadge.setStyle("-fx-background-color: #4CAF50; -fx-text-fill: white; " +
                "-fx-padding: 2 6; -fx-background-radius: 3; -fx-font-size: 9px; -fx-font-weight: bold;");
        titleRow.getChildren().addAll(certTitle, securityBadge);

        Label certHint = new Label("Select PEM or PFX/P12 certificate file");
        certHint.setStyle("-fx-font-size: 11px; -fx-text-fill: #5E6C84;");

        // Certificate file selection
        HBox fileRow = new HBox(8);
        fileRow.setAlignment(Pos.CENTER);

        certificatePathField = new TextField();
        certificatePathField.setPromptText("Select certificate file...");
        certificatePathField.setPrefWidth(250);
        certificatePathField.setEditable(false);
        certificatePathField.setStyle("-fx-font-size: 12px; " +
                "-fx-background-color: " + AppTheme.surface() + "; -fx-background-radius: 6; " +
                "-fx-border-color: #DDDDDD; -fx-border-radius: 6; -fx-border-width: 1; " +
                "-fx-padding: 10; -fx-prompt-text-fill: " + AppTheme.TEXT_PLACEHOLDER + ";");

        certificateBrowseButton = new Button("Browse");
        certificateBrowseButton.setStyle("-fx-background-color: " + COLOR_AZURE_BLUE + "; -fx-text-fill: white; " +
                "-fx-font-size: 12px; -fx-padding: 10 16; -fx-background-radius: 6;");
        FontIcon folderIcon = new FontIcon(FontAwesomeSolid.FOLDER_OPEN);
        folderIcon.setIconSize(12);
        folderIcon.setIconColor(Color.WHITE);
        certificateBrowseButton.setGraphic(folderIcon);
        certificateBrowseButton.setOnAction(e -> browseCertificateFile());

        fileRow.getChildren().addAll(certificatePathField, certificateBrowseButton);

        // Certificate password (for PFX/P12)
        Label passwordLabel = new Label("Certificate Password (for PFX/P12)");
        passwordLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: #666666;");

        certificatePasswordField = new PasswordField();
        certificatePasswordField.setPromptText("Enter certificate password (if required)");
        certificatePasswordField.setPrefWidth(300);
        certificatePasswordField.setMaxWidth(300);
        certificatePasswordField.setStyle("-fx-font-size: 12px; " +
                "-fx-background-color: " + AppTheme.surface() + "; -fx-background-radius: 6; " +
                "-fx-border-color: #DDDDDD; -fx-border-radius: 6; -fx-border-width: 1; " +
                "-fx-padding: 10; -fx-prompt-text-fill: " + AppTheme.TEXT_PLACEHOLDER + ";");

        // Info text
        Label infoText = new Label("PEM files require the private key in the same file.\n" +
                "PFX/P12 files require the password used to protect the certificate.");
        infoText.setStyle("-fx-font-size: 10px; -fx-text-fill: #5E6C84; -fx-text-alignment: center;");
        infoText.setWrapText(true);

        certCard.getChildren().addAll(titleRow, certHint, fileRow, passwordLabel, certificatePasswordField, infoText);
        certificateCard = certCard;
        return certCard;
    }

    private void browseCertificateFile() {
        FileChooser fileChooser = new FileChooser();
        fileChooser.setTitle("Select Certificate File");
        fileChooser.getExtensionFilters().addAll(
                new FileChooser.ExtensionFilter("Certificate Files", "*.pem", "*.pfx", "*.p12"),
                new FileChooser.ExtensionFilter("PEM Files", "*.pem"),
                new FileChooser.ExtensionFilter("PFX/P12 Files", "*.pfx", "*.p12"),
                new FileChooser.ExtensionFilter("All Files", "*.*")
        );

        File file = fileChooser.showOpenDialog(getDialogPane().getScene().getWindow());
        if (file != null) {
            certificatePathField.setText(file.getAbsolutePath());
            // Update action button state
            if (actionButton != null && credentialsManager.getAuthMethod() == AuthMethod.CERTIFICATE) {
                actionButton.setDisable(false);
            }
        }
    }

    private VBox buildManagedIdentityCard() {
        VBox miCard = new VBox(16);
        miCard.setAlignment(Pos.CENTER);
        miCard.setStyle("-fx-background-color: #E3F2FD; -fx-background-radius: 8; -fx-padding: 24; " +
                "-fx-border-color: #90CAF9; -fx-border-radius: 8; -fx-border-width: 1;");
        miCard.setMaxWidth(Double.MAX_VALUE);

        // Title with security badge
        HBox titleRow = new HBox(8);
        titleRow.setAlignment(Pos.CENTER);
        Label miTitle = new Label("Managed Identity");
        miTitle.setStyle("-fx-font-size: 14px; -fx-font-weight: bold; -fx-text-fill: #333333;");
        Label securityBadge = new Label("MOST SECURE");
        securityBadge.setStyle("-fx-background-color: #1976D2; -fx-text-fill: white; " +
                "-fx-padding: 2 6; -fx-background-radius: 3; -fx-font-size: 9px; -fx-font-weight: bold;");
        titleRow.getChildren().addAll(miTitle, securityBadge);

        // Status indicator
        HBox statusRow = new HBox(8);
        statusRow.setAlignment(Pos.CENTER);

        Circle statusDot = new Circle(5);
        boolean available = AzureCredentialsManager.isManagedIdentityAvailable();
        statusDot.setFill(Color.web(available ? COLOR_SUCCESS : COLOR_WARNING));

        managedIdentityStatusLabel = new Label(available ?
                "Managed Identity detected on this VM" :
                "Managed Identity not detected (only works on Azure VMs)");
        managedIdentityStatusLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: " +
                (available ? "#2E7D32" : "#E65100") + ";");

        statusRow.getChildren().addAll(statusDot, managedIdentityStatusLabel);

        // Optional: User-assigned managed identity client ID
        Label clientIdLabel = new Label("User-Assigned Identity Client ID (Optional)");
        clientIdLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: #666666;");

        managedIdentityClientIdField = new TextField();
        managedIdentityClientIdField.setPromptText("Leave empty for system-assigned identity");
        managedIdentityClientIdField.setPrefWidth(300);
        managedIdentityClientIdField.setMaxWidth(300);
        managedIdentityClientIdField.setStyle("-fx-font-size: 12px; " +
                "-fx-background-color: " + AppTheme.surface() + "; -fx-background-radius: 6; " +
                "-fx-border-color: #DDDDDD; -fx-border-radius: 6; -fx-border-width: 1; " +
                "-fx-padding: 10; -fx-prompt-text-fill: " + AppTheme.TEXT_PLACEHOLDER + ";");

        // Info text
        Label infoText = new Label("Managed Identity provides passwordless authentication.\n" +
                "No credentials are stored - Azure handles identity automatically.\n" +
                "Works only when running on Azure VMs, App Services, or AKS.");
        infoText.setStyle("-fx-font-size: 10px; -fx-text-fill: #666666; -fx-text-alignment: center;");
        infoText.setWrapText(true);

        miCard.getChildren().addAll(titleRow, statusRow, clientIdLabel, managedIdentityClientIdField, infoText);
        managedIdentityCard = miCard;
        return miCard;
    }

    private VBox buildDeviceCodeCard() {
        VBox card = new VBox(16);
        card.setAlignment(Pos.CENTER);
        card.setStyle("-fx-background-color: #FFF8E1; -fx-background-radius: 8; -fx-padding: 24; " +
                "-fx-border-color: #FFE082; -fx-border-radius: 8; -fx-border-width: 1;");
        card.setMaxWidth(Double.MAX_VALUE);

        Label title = new Label("Enter Code in Browser");
        title.setStyle("-fx-font-size: 14px; -fx-font-weight: bold; -fx-text-fill: #333333;");

        // Device code display
        deviceCodeLabel = new Label("--------");
        deviceCodeLabel.setStyle("-fx-font-size: 28px; -fx-font-weight: bold; -fx-font-family: 'Consolas', 'SF Mono', 'DejaVu Sans Mono', 'Liberation Mono', monospace; " +
                "-fx-text-fill: " + COLOR_AZURE_BLUE + "; -fx-background-color: " + AppTheme.surface() + "; " +
                "-fx-padding: 12 24; -fx-background-radius: 6; -fx-border-color: #DDDDDD; -fx-border-radius: 6;");

        // Verification URL
        verificationUrlLabel = new Label("https://microsoft.com/devicelogin");
        verificationUrlLabel.setStyle("-fx-font-size: 12px; -fx-text-fill: #666666;");

        // Button row
        HBox buttonRow = new HBox(12);
        buttonRow.setAlignment(Pos.CENTER);

        copyCodeButton = new Button("Copy Code");
        copyCodeButton.setStyle("-fx-background-color: transparent; -fx-text-fill: " + COLOR_AZURE_BLUE + "; " +
                "-fx-font-size: 12px; -fx-padding: 8 16; " +
                "-fx-border-color: " + COLOR_AZURE_BLUE + "; -fx-border-radius: 4; -fx-background-radius: 4;");
        FontIcon copyIcon = new FontIcon(FontAwesomeSolid.COPY);
        copyIcon.setIconSize(12);
        copyIcon.setIconColor(Color.web(COLOR_AZURE_BLUE));
        copyCodeButton.setGraphic(copyIcon);
        copyCodeButton.setOnAction(e -> copyDeviceCode());

        openBrowserButton = new Button("Open Browser");
        openBrowserButton.setStyle("-fx-background-color: " + COLOR_AZURE_BLUE + "; -fx-text-fill: white; " +
                "-fx-font-size: 12px; -fx-padding: 8 16; -fx-background-radius: 4;");
        FontIcon browserIcon = new FontIcon(FontAwesomeSolid.EXTERNAL_LINK_ALT);
        browserIcon.setIconSize(12);
        browserIcon.setIconColor(Color.WHITE);
        openBrowserButton.setGraphic(browserIcon);
        openBrowserButton.setOnAction(e -> openDeviceLoginPage());

        buttonRow.getChildren().addAll(copyCodeButton, openBrowserButton);

        Label instructions = new Label("1. Click 'Open Browser' or go to the URL above\n" +
                "2. Enter the code shown above\n" +
                "3. Sign in with your Azure account (MFA if enabled)\n" +
                "4. Return here after authentication completes");
        instructions.setStyle("-fx-font-size: 11px; -fx-text-fill: #666666; -fx-text-alignment: center;");
        instructions.setWrapText(true);

        card.getChildren().addAll(title, deviceCodeLabel, verificationUrlLabel, buttonRow, instructions);
        return card;
    }

    private VBox buildConnectedContent() {
        VBox content = new VBox(20);
        content.setPadding(new Insets(24));
        content.setAlignment(Pos.TOP_LEFT);

        // Session info card
        VBox sessionCard = new VBox(12);
        sessionCard.setStyle("-fx-background-color: #E8F5E9; -fx-background-radius: 8; -fx-padding: 16;");
        sessionCard.setMaxWidth(Double.MAX_VALUE);

        HBox statusRow = new HBox(10);
        statusRow.setAlignment(Pos.CENTER_LEFT);

        Circle statusDot = new Circle(5);
        statusDot.setFill(Color.web(COLOR_SUCCESS));

        Label statusText = new Label("Connected & Authenticated");
        statusText.setStyle("-fx-font-size: 13px; -fx-font-weight: bold; -fx-text-fill: #2E7D32;");

        statusRow.getChildren().addAll(statusDot, statusText);

        HBox authRow = new HBox(8);
        authRow.setAlignment(Pos.CENTER_LEFT);

        Label authMethodLabel = new Label("Auth: " + credentialsManager.getAuthMethod().getDisplayName());
        authMethodLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: #388E3C;");

        // Add security level badge for high-security methods
        String securityLevel = credentialsManager.getSecurityLevel();
        if ("HIGH".equals(securityLevel) || "MAXIMUM".equals(securityLevel)) {
            Label securityBadge = new Label(securityLevel);
            String badgeColor = "MAXIMUM".equals(securityLevel) ? "#1976D2" : "#4CAF50";
            securityBadge.setStyle("-fx-background-color: " + badgeColor + "; -fx-text-fill: white; " +
                    "-fx-padding: 1 4; -fx-background-radius: 3; -fx-font-size: 9px; -fx-font-weight: bold;");
            authRow.getChildren().addAll(authMethodLabel, securityBadge);
        } else {
            authRow.getChildren().add(authMethodLabel);
        }

        sessionCard.getChildren().addAll(statusRow, authRow);

        // Connection details card
        VBox detailsCard = new VBox(12);
        detailsCard.setStyle("-fx-background-color: " + COLOR_CARD_BG + "; -fx-background-radius: 8; -fx-padding: 16;");
        detailsCard.setMaxWidth(Double.MAX_VALUE);

        Label detailsTitle = new Label("Connection Details");
        detailsTitle.setStyle("-fx-font-size: 12px; -fx-font-weight: bold; -fx-text-fill: #666666;");

        GridPane detailsGrid = new GridPane();
        detailsGrid.setHgap(12);
        detailsGrid.setVgap(8);

        if (account.getAzureTenantId() != null) {
            addInfoRow(detailsGrid, 0, "Tenant ID", maskId(account.getAzureTenantId()), FontAwesomeSolid.BUILDING);
        }
        addInfoRow(detailsGrid, 1, "Subscription", maskId(account.getAzureSubscriptionId()), FontAwesomeSolid.LAYER_GROUP);
        addInfoRow(detailsGrid, 2, "Auth Method", credentialsManager.getAuthMethod().getDisplayName(), FontAwesomeSolid.SHIELD_ALT);

        detailsCard.getChildren().addAll(detailsTitle, detailsGrid);

        // Action buttons
        HBox buttonBox = new HBox(12);
        buttonBox.setAlignment(Pos.CENTER_RIGHT);

        Button disconnectBtn = new Button("Disconnect");
        disconnectBtn.setStyle("-fx-background-color: transparent; -fx-text-fill: " + COLOR_DANGER + "; " +
                "-fx-font-size: 12px; -fx-font-weight: bold; -fx-padding: 10 20; " +
                "-fx-border-color: " + COLOR_DANGER + "; -fx-border-radius: 6; -fx-background-radius: 6; -fx-cursor: hand;");

        disconnectBtn.setOnMouseEntered(e -> disconnectBtn.setStyle("-fx-background-color: " + COLOR_DANGER + "; " +
                "-fx-text-fill: white; -fx-font-size: 12px; -fx-font-weight: bold; -fx-padding: 10 20; " +
                "-fx-border-color: " + COLOR_DANGER + "; -fx-border-radius: 6; -fx-background-radius: 6; -fx-cursor: hand;"));
        disconnectBtn.setOnMouseExited(e -> disconnectBtn.setStyle("-fx-background-color: transparent; -fx-text-fill: " + COLOR_DANGER + "; " +
                "-fx-font-size: 12px; -fx-font-weight: bold; -fx-padding: 10 20; " +
                "-fx-border-color: " + COLOR_DANGER + "; -fx-border-radius: 6; -fx-background-radius: 6; -fx-cursor: hand;"));

        disconnectBtn.setOnAction(e -> {
            credentialsManager.endSession();
            close();
        });

        Button continueBtn = new Button("Continue");
        continueBtn.setStyle("-fx-background-color: " + COLOR_AZURE_BLUE + "; -fx-text-fill: white; " +
                "-fx-font-size: 12px; -fx-font-weight: bold; -fx-padding: 10 24; " +
                "-fx-background-radius: 6; -fx-cursor: hand;");

        continueBtn.setOnMouseEntered(e -> continueBtn.setStyle("-fx-background-color: " + COLOR_AZURE_HOVER + "; " +
                "-fx-text-fill: white; -fx-font-size: 12px; -fx-font-weight: bold; -fx-padding: 10 24; " +
                "-fx-background-radius: 6; -fx-cursor: hand;"));
        continueBtn.setOnMouseExited(e -> continueBtn.setStyle("-fx-background-color: " + COLOR_AZURE_BLUE + "; " +
                "-fx-text-fill: white; -fx-font-size: 12px; -fx-font-weight: bold; -fx-padding: 10 24; " +
                "-fx-background-radius: 6; -fx-cursor: hand;"));

        continueBtn.setOnAction(e -> {
            if (credentialsManager.hasActiveSession() && lastSuccessfulResult == null) {
                lastSuccessfulResult = ConnectionTestResult.success(
                        account.getAzureSubscriptionId(),
                        account.getAlias(),
                        account.getAzureRegion() != null ? account.getAzureRegion() : "Global"
                );
            }
            setResult(lastSuccessfulResult);
            close();
        });

        buttonBox.getChildren().addAll(disconnectBtn, continueBtn);

        content.getChildren().addAll(sessionCard, detailsCard, buttonBox);
        return content;
    }

    private void updateAuthMethodUI(AuthMethod method) {
        // Find the secret card in the content
        VBox loginContent = (VBox) mainContent.getChildren().get(0);

        // Show/hide device code card
        if (deviceCodeCard != null) {
            deviceCodeCard.setVisible(false);
            deviceCodeCard.setManaged(false);
        }

        // Hide all input cards first, then show the relevant one
        boolean showSecret = (method == AuthMethod.SERVICE_PRINCIPAL);
        boolean showCertificate = (method == AuthMethod.CERTIFICATE);
        boolean showManagedIdentity = (method == AuthMethod.MANAGED_IDENTITY);

        // Find and update card visibility
        for (int i = 0; i < loginContent.getChildren().size(); i++) {
            if (loginContent.getChildren().get(i) instanceof VBox) {
                VBox card = (VBox) loginContent.getChildren().get(i);

                // Check card type by reference
                if (card == certificateCard) {
                    card.setVisible(showCertificate);
                    card.setManaged(showCertificate);
                } else if (card == managedIdentityCard) {
                    card.setVisible(showManagedIdentity);
                    card.setManaged(showManagedIdentity);
                } else {
                    // Check if this is the secret input card (has PasswordField directly as child)
                    boolean isSecretCard = card.getChildren().stream()
                            .anyMatch(n -> n instanceof PasswordField && n == clientSecretField);
                    if (isSecretCard) {
                        card.setVisible(showSecret);
                        card.setManaged(showSecret);
                    }
                }
            }
        }

        // Update action button text and state
        switch (method) {
            case SERVICE_PRINCIPAL:
                actionButton.setText("Connect with Secret");
                actionButton.setDisable(clientSecretField.getText() == null || clientSecretField.getText().trim().isEmpty());
                break;
            case DEVICE_CODE:
                actionButton.setText("Start Device Code Login");
                actionButton.setDisable(false);
                break;
            case INTERACTIVE_BROWSER:
                actionButton.setText("Open Browser Login");
                actionButton.setDisable(false);
                break;
            case AZURE_CLI:
                actionButton.setText("Connect via Azure CLI");
                actionButton.setDisable(false);
                break;
            case DEFAULT_CREDENTIAL:
                actionButton.setText("Auto-detect & Connect");
                actionButton.setDisable(false);
                break;
            case CERTIFICATE:
                actionButton.setText("Connect with Certificate");
                actionButton.setDisable(certificatePathField == null ||
                        certificatePathField.getText() == null ||
                        certificatePathField.getText().trim().isEmpty());
                break;
            case MANAGED_IDENTITY:
                actionButton.setText("Connect with Managed Identity");
                actionButton.setDisable(false);
                break;
        }
    }

    private void addInfoRow(GridPane grid, int row, String label, String value, FontAwesomeSolid icon) {
        FontIcon rowIcon = new FontIcon(icon);
        rowIcon.setIconSize(12);
        rowIcon.setIconColor(Color.web("#888888"));

        Label labelNode = new Label(label);
        labelNode.setStyle("-fx-font-size: 12px; -fx-text-fill: #5E6C84;");
        labelNode.setMinWidth(80);

        Label valueNode = new Label(value);
        valueNode.setStyle("-fx-font-size: 12px; -fx-font-weight: bold; -fx-text-fill: #333333;");

        HBox labelBox = new HBox(8);
        labelBox.setAlignment(Pos.CENTER_LEFT);
        labelBox.getChildren().addAll(rowIcon, labelNode);

        grid.add(labelBox, 0, row);
        grid.add(valueNode, 1, row);
    }

    private void connect() {
        AuthMethod method = credentialsManager.getAuthMethod();
        setLoading(true);

        if (method == AuthMethod.SERVICE_PRINCIPAL) {
            String clientSecret = clientSecretField.getText().trim();
            if (clientSecret.isEmpty()) {
                showStatus("Please enter the client secret", false);
                setLoading(false);
                return;
            }
            credentialsManager.setClientSecret(clientSecret);
        }

        // Handle Certificate authentication
        if (method == AuthMethod.CERTIFICATE) {
            String certPath = certificatePathField.getText();
            if (certPath == null || certPath.trim().isEmpty()) {
                showStatus("Please select a certificate file", false);
                setLoading(false);
                return;
            }
            String certPassword = certificatePasswordField.getText();
            credentialsManager.configureCertificate(
                    account.getAzureTenantId(),
                    account.getAzureClientId(),
                    certPath.trim(),
                    certPassword != null && !certPassword.isEmpty() ? certPassword : null,
                    account.getAzureSubscriptionId());
        }

        // Handle Managed Identity authentication
        if (method == AuthMethod.MANAGED_IDENTITY) {
            String clientId = managedIdentityClientIdField.getText();
            credentialsManager.configureManagedIdentity(
                    clientId != null && !clientId.trim().isEmpty() ? clientId.trim() : null);
        }

        // For device code, show the device code UI
        if (method == AuthMethod.DEVICE_CODE) {
            deviceCodeCard.setVisible(true);
            deviceCodeCard.setManaged(true);
            showStatus("Waiting for browser authentication...", true);
        }

        CompletableFuture.supplyAsync(() -> credentialsManager.testConnection(), ThreadPoolManager.get().ioPool())
                .thenAccept(result -> Platform.runLater(() -> handleResult(result)));
    }

    private void handleDeviceCode(DeviceCodeInfo deviceCodeInfo) {
        Platform.runLater(() -> {
            deviceCodeLabel.setText(deviceCodeInfo.getUserCode());
            verificationUrlLabel.setText(deviceCodeInfo.getVerificationUrl());
            deviceCodeCard.setVisible(true);
            deviceCodeCard.setManaged(true);
        });
    }

    private void copyDeviceCode() {
        com.agency.mtacontrol.security.SecureClipboard.copyWithAutoClear(deviceCodeLabel.getText(), 60);

        // Show feedback
        copyCodeButton.setText("Copied! (clears in 60s)");
        Timeline reset = new Timeline(new KeyFrame(Duration.seconds(3), e -> copyCodeButton.setText("Copy Code")));
        reset.play();
    }

    private void openDeviceLoginPage() {
        try {
            String url = verificationUrlLabel.getText();
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(new URI(url));
            }
        } catch (Exception e) {
            showStatus("Failed to open browser: " + e.getMessage(), false);
        }
    }

    private void handleResult(ConnectionTestResult result) {
        setLoading(false);

        if (result.isSuccess()) {
            lastSuccessfulResult = result;
            showStatus("Authentication successful!", true);

            // Hide all input cards
            deviceCodeCard.setVisible(false);
            deviceCodeCard.setManaged(false);
            if (certificateCard != null) {
                certificateCard.setVisible(false);
                certificateCard.setManaged(false);
            }
            if (managedIdentityCard != null) {
                managedIdentityCard.setVisible(false);
                managedIdentityCard.setManaged(false);
            }

            // Rebuild UI for connected state
            Timeline delay = new Timeline(new KeyFrame(Duration.millis(600), e -> {
                mainContent.getChildren().clear();
                mainContent.getChildren().add(buildConnectedContent());

                // Rebuild header
                VBox container = (VBox) getDialogPane().getContent();
                container.getChildren().set(0, buildHeader());
            }));
            delay.play();
        } else {
            showStatus(result.getMessage(), false);
            if (credentialsManager.getAuthMethod() == AuthMethod.SERVICE_PRINCIPAL) {
                clientSecretField.clear();
                clientSecretField.requestFocus();
            }
        }
    }

    private void showStatus(String message, boolean success) {
        statusLabel.setText(message);
        String bgColor = success ? "#E8F5E9" : "#FFEBEE";
        String textColor = success ? COLOR_SUCCESS : COLOR_DANGER;
        statusLabel.setStyle("-fx-font-size: 12px; -fx-text-fill: " + textColor + "; " +
                "-fx-padding: 8; -fx-background-color: " + bgColor + "; " +
                "-fx-background-radius: 4;");
        statusLabel.setVisible(true);
        statusLabel.setManaged(true);
    }

    private void setLoading(boolean loading) {
        progressIndicator.setVisible(loading);
        actionButton.setDisable(loading);
        if (clientSecretField != null) {
            clientSecretField.setDisable(loading);
        }
        if (authMethodCombo != null) {
            authMethodCombo.setDisable(loading);
        }

        if (loading) {
            actionButton.setText("Connecting...");
            FontIcon spinner = new FontIcon(FontAwesomeSolid.SPINNER);
            spinner.setIconSize(12);
            spinner.setIconColor(Color.WHITE);
            actionButton.setGraphic(spinner);
        } else {
            updateAuthMethodUI(credentialsManager.getAuthMethod());
            FontIcon lockIcon = new FontIcon(FontAwesomeSolid.LOCK);
            lockIcon.setIconSize(12);
            lockIcon.setIconColor(Color.WHITE);
            actionButton.setGraphic(lockIcon);
        }
    }

    private void updateActionButtonStyle(boolean disabled) {
        if (disabled) {
            actionButton.setStyle("-fx-background-color: #CCCCCC; -fx-text-fill: #666666; " +
                    "-fx-font-size: 13px; -fx-font-weight: bold; -fx-background-radius: 6;");
        } else {
            actionButton.setStyle("-fx-background-color: " + COLOR_AZURE_BLUE + "; -fx-text-fill: white; " +
                    "-fx-font-size: 13px; -fx-font-weight: bold; -fx-background-radius: 6; -fx-cursor: hand;");
        }
    }

    private String maskId(String id) {
        if (id == null || id.isEmpty()) return "Not configured";

        if (id.length() > 8) {
            return id.substring(0, 4) + "..." + id.substring(id.length() - 4);
        }
        return "****";
    }
}
