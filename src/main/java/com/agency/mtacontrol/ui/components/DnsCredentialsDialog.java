package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.model.Credentials;
import com.agency.mtacontrol.model.Vault;
import com.agency.mtacontrol.security.VaultService;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.stage.Modality;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;
import com.agency.mtacontrol.ui.components.DialogStyler;
import com.agency.mtacontrol.ui.theme.AppTheme;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Professional DNS Provider Credentials Configuration Dialog.
 * Supports Cloudflare, DeSec, Namecheap, and GoDaddy.
 * Follows AWS-style design patterns.
 */
public class DnsCredentialsDialog extends Dialog<Boolean> {

    private static final Logger log = LoggerFactory.getLogger(DnsCredentialsDialog.class);

    // AWS-style colors
    private static final String COLOR_PRIMARY = AppTheme.WARNING;
    private static final String COLOR_HEADER = AppTheme.bgSecondary();
    private static final String COLOR_TEXT = AppTheme.textPrimary();
    private static final String COLOR_TEXT_MUTED = AppTheme.NEUTRAL_DARK;
    private static final String COLOR_BORDER = AppTheme.border();
    private static final String COLOR_SUCCESS = AppTheme.SUCCESS_DARK;
    private static final String COLOR_DANGER = AppTheme.DANGER;
    private static final String COLOR_INFO_BG = AppTheme.INFO_BG;
    private static final String COLOR_INFO_BORDER = AppTheme.PRIMARY;

    public enum DnsProvider {
        CLOUDFLARE("Cloudflare", "Configure Cloudflare DNS API", FontAwesomeSolid.CLOUD),
        DESEC("DeSec", "Configure DeSec DNS API", FontAwesomeSolid.SHIELD_ALT),
        NAMECHEAP("Namecheap", "Configure Namecheap DNS API", FontAwesomeSolid.GLOBE),
        GODADDY("GoDaddy", "Configure GoDaddy DNS API", FontAwesomeSolid.SERVER);

        private final String displayName;
        private final String description;
        private final FontAwesomeSolid icon;

        DnsProvider(String displayName, String description, FontAwesomeSolid icon) {
            this.displayName = displayName;
            this.description = description;
            this.icon = icon;
        }

        public String getDisplayName() { return displayName; }
        public String getDescription() { return description; }
        public FontAwesomeSolid getIcon() { return icon; }
    }

    private final DnsProvider provider;
    private final VaultService vaultService;

    // Common fields
    private PasswordField apiTokenField;
    private TextField domainField;

    // Cloudflare specific
    private TextField zoneIdField;
    private TextField zoneNameField;

    // Namecheap specific
    private TextField apiUserField;
    private TextField usernameField;
    private TextField clientIpField;

    // GoDaddy specific
    private TextField apiKeyField;
    private PasswordField apiSecretField;

    // Status indicators
    private Label statusLabel;
    private boolean isConfigured = false;

    public DnsCredentialsDialog(DnsProvider provider, VaultService vaultService) {
        this.provider = provider;
        this.vaultService = vaultService;

        setTitle(provider.getDisplayName() + " Configuration");
        initModality(Modality.APPLICATION_MODAL);
        setHeaderText(null);
        setResizable(true);

        buildUI();
        loadExistingCredentials();

        DialogStyler.applyStandardStyling(this);
    }

    private void buildUI() {
        DialogPane dialogPane = getDialogPane();
        dialogPane.getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        dialogPane.setMinWidth(480);
        dialogPane.setPrefWidth(550);
        dialogPane.setMaxWidth(720);
        dialogPane.setMinHeight(400);
        dialogPane.setPrefHeight(600);
        dialogPane.setMaxHeight(900);
        dialogPane.setStyle("-fx-padding: 0; -fx-background-color: " + AppTheme.surface() + ";");

        VBox container = new VBox(0);
        container.setStyle("-fx-background-color: " + AppTheme.surface() + ";");

        // Header stays outside scroll area (always visible)
        container.getChildren().add(buildHeader());

        // Scrollable form content
        VBox scrollContent = new VBox(0);
        scrollContent.getChildren().addAll(buildAdminNotice(), buildFormContent(), buildHelpSection());

        ScrollPane scrollPane = new ScrollPane(scrollContent);
        scrollPane.setFitToWidth(true);
        scrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scrollPane.setStyle("-fx-background-color: transparent; -fx-background: transparent; -fx-padding: 0;");
        VBox.setVgrow(scrollPane, Priority.ALWAYS);

        container.getChildren().add(scrollPane);

        dialogPane.setContent(container);

        // Style buttons
        Button okBtn = (Button) dialogPane.lookupButton(ButtonType.OK);
        okBtn.setText("Save");
        okBtn.setStyle("-fx-background-color: " + COLOR_PRIMARY + "; -fx-text-fill: " + AppTheme.textPrimary() + "; " +
                "-fx-font-weight: bold; -fx-padding: 8 24; -fx-background-radius: 8; -fx-cursor: hand;");

        Button cancelBtn = (Button) dialogPane.lookupButton(ButtonType.CANCEL);
        cancelBtn.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-text-fill: " + COLOR_TEXT + "; " +
                "-fx-border-color: " + COLOR_BORDER + "; -fx-border-radius: 8; " +
                "-fx-padding: 8 24; -fx-background-radius: 8; -fx-cursor: hand;");

        // Validation
        okBtn.addEventFilter(javafx.event.ActionEvent.ACTION, event -> {
            String error = validateFields();
            if (error != null) {
                event.consume();
                showError(error);
            }
        });

        setResultConverter(buttonType -> {
            if (buttonType == ButtonType.OK) {
                return saveCredentials();
            }
            return false;
        });
    }

    private HBox buildHeader() {
        HBox header = new HBox(12);
        header.setAlignment(Pos.CENTER_LEFT);
        header.setPadding(new Insets(16, 20, 16, 20));
        header.setStyle("-fx-background-color: " + COLOR_HEADER + "; -fx-border-color: " + AppTheme.border() + "; -fx-border-width: 0 0 1 0;");

        // Icon
        StackPane iconBox = new StackPane();
        iconBox.setStyle("-fx-background-color: " + COLOR_PRIMARY + "; -fx-background-radius: 8;");
        iconBox.setMinSize(40, 40);
        iconBox.setMaxSize(40, 40);

        FontIcon providerIcon = new FontIcon(provider.getIcon());
        providerIcon.setIconSize(20);
        providerIcon.setIconColor(Color.web(AppTheme.TEXT_INVERSE));
        iconBox.getChildren().add(providerIcon);

        // Title
        VBox titleBox = new VBox(2);
        Label titleLabel = new Label(provider.getDisplayName() + " Configuration");
        titleLabel.setStyle("-fx-font-size: 18px; -fx-font-weight: 600; -fx-text-fill: " + AppTheme.textPrimary() + ";");

        Label subtitleLabel = new Label(provider.getDescription());
        subtitleLabel.setStyle("-fx-font-size: 12px; -fx-text-fill: " + AppTheme.textTertiary() + ";");

        titleBox.getChildren().addAll(titleLabel, subtitleLabel);
        header.getChildren().addAll(iconBox, titleBox);

        return header;
    }

    private HBox buildAdminNotice() {
        HBox notice = new HBox(12);
        notice.setAlignment(Pos.CENTER_LEFT);
        notice.setPadding(new Insets(12, 20, 12, 20));
        notice.setStyle("-fx-background-color: #FFF4E5; -fx-border-color: " + AppTheme.WARNING + "; -fx-border-width: 0 0 0 4;");

        FontIcon warnIcon = new FontIcon(FontAwesomeSolid.EXCLAMATION_TRIANGLE);
        warnIcon.setIconSize(16);
        warnIcon.setIconColor(Color.web(AppTheme.WARNING));

        VBox textBox = new VBox(2);
        Label titleLbl = new Label("Administrator Access Only");
        titleLbl.setStyle("-fx-font-size: 13px; -fx-font-weight: bold; -fx-text-fill: " + AppTheme.WARNING_DARK + ";");

        Label descLbl = new Label("This configuration is stored encrypted and accessible only to administrators.");
        descLbl.setStyle("-fx-font-size: 12px; -fx-text-fill: " + AppTheme.WARNING_DARK + ";");
        descLbl.setWrapText(true);

        textBox.getChildren().addAll(titleLbl, descLbl);
        HBox.setHgrow(textBox, Priority.ALWAYS);

        notice.getChildren().addAll(warnIcon, textBox);
        return notice;
    }

    private VBox buildFormContent() {
        VBox content = new VBox(16);
        content.setPadding(new Insets(20));

        switch (provider) {
            case CLOUDFLARE -> buildCloudflareForm(content);
            case DESEC -> buildDesecForm(content);
            case NAMECHEAP -> buildNamecheapForm(content);
            case GODADDY -> buildGodaddyForm(content);
        }

        // Status label
        statusLabel = new Label();
        statusLabel.setStyle("-fx-font-size: 12px;");
        content.getChildren().add(statusLabel);

        return content;
    }

    private void buildCloudflareForm(VBox content) {
        // API Token
        content.getChildren().add(createSectionHeader("API Configuration"));

        apiTokenField = new PasswordField();
        apiTokenField.setPromptText("Enter your Cloudflare API Token");
        content.getChildren().add(createFormField("API Token *", apiTokenField,
                "API token with DNS edit permissions. Create one at Cloudflare Dashboard > API Tokens."));

        // Zone Configuration
        content.getChildren().add(createSectionHeader("Zone Configuration"));

        zoneIdField = createTextField("Zone ID (auto-detected if empty)");
        content.getChildren().add(createFormField("Zone ID", zoneIdField,
                "Optional. If not provided, it will be auto-detected from the domain."));

        zoneNameField = createTextField("example.com");
        content.getChildren().add(createFormField("Zone Name (Domain)", zoneNameField,
                "The domain name managed by Cloudflare."));
    }

    private void buildDesecForm(VBox content) {
        content.getChildren().add(createSectionHeader("API Configuration"));

        apiTokenField = new PasswordField();
        apiTokenField.setPromptText("Enter your DeSec API Token");
        content.getChildren().add(createFormField("API Token *", apiTokenField,
                "API token from your DeSec account at desec.io."));

        domainField = createTextField("example.dedyn.io");
        content.getChildren().add(createFormField("Domain *", domainField,
                "The domain managed by DeSec (e.g., example.dedyn.io)."));
    }

    private void buildNamecheapForm(VBox content) {
        content.getChildren().add(createSectionHeader("API Configuration"));

        apiUserField = createTextField("API Username");
        content.getChildren().add(createFormField("API User *", apiUserField,
                "Your Namecheap API username."));

        apiTokenField = new PasswordField();
        apiTokenField.setPromptText("Enter your Namecheap API Key");
        content.getChildren().add(createFormField("API Key *", apiTokenField,
                "API key from Namecheap dashboard."));

        content.getChildren().add(createSectionHeader("Account Configuration"));

        usernameField = createTextField("Namecheap Username");
        content.getChildren().add(createFormField("Username *", usernameField,
                "Your Namecheap account username."));

        clientIpField = createTextField("Your whitelisted IP address");
        content.getChildren().add(createFormField("Client IP *", clientIpField,
                "Your IP address (must be whitelisted in Namecheap)."));
    }

    private void buildGodaddyForm(VBox content) {
        content.getChildren().add(createSectionHeader("API Configuration"));

        apiKeyField = createTextField("API Key");
        content.getChildren().add(createFormField("API Key *", apiKeyField,
                "API key from GoDaddy Developer Portal."));

        apiSecretField = new PasswordField();
        apiSecretField.setPromptText("Enter your GoDaddy API Secret");
        content.getChildren().add(createFormField("API Secret *", apiSecretField,
                "API secret from GoDaddy Developer Portal."));

        domainField = createTextField("example.com");
        content.getChildren().add(createFormField("Domain", domainField,
                "Primary domain for DNS operations (optional)."));
    }

    private VBox buildHelpSection() {
        VBox helpBox = new VBox(8);
        helpBox.setPadding(new Insets(16, 20, 20, 20));
        helpBox.setStyle("-fx-background-color: " + COLOR_INFO_BG + "; " +
                "-fx-border-color: " + COLOR_INFO_BORDER + "; -fx-border-width: 1 0 0 0;");

        Label helpTitle = new Label("Getting Your API Credentials");
        helpTitle.setStyle("-fx-font-size: 13px; -fx-font-weight: bold; -fx-text-fill: " + COLOR_TEXT + ";");

        String helpText = switch (provider) {
            case CLOUDFLARE -> "1. Log in to Cloudflare Dashboard\n" +
                    "2. Go to My Profile > API Tokens\n" +
                    "3. Create a token with 'Edit DNS' permissions\n" +
                    "4. Copy the token and paste it above";
            case DESEC -> "1. Log in to desec.io\n" +
                    "2. Go to Token Management\n" +
                    "3. Create a new token\n" +
                    "4. Copy the token and paste it above";
            case NAMECHEAP -> "1. Log in to Namecheap\n" +
                    "2. Go to Profile > Tools > API Access\n" +
                    "3. Enable API access and whitelist your IP\n" +
                    "4. Copy the API key and user details";
            case GODADDY -> "1. Go to developer.godaddy.com\n" +
                    "2. Create or manage API keys\n" +
                    "3. Generate a Production key\n" +
                    "4. Copy the key and secret";
        };

        Label helpContent = new Label(helpText);
        helpContent.setStyle("-fx-font-size: 12px; -fx-text-fill: " + COLOR_TEXT_MUTED + ";");
        helpContent.setWrapText(true);

        helpBox.getChildren().addAll(helpTitle, helpContent);
        return helpBox;
    }

    private Label createSectionHeader(String text) {
        Label label = new Label(text);
        label.setStyle("-fx-font-size: 14px; -fx-font-weight: bold; -fx-text-fill: " + COLOR_TEXT + ";");
        label.setPadding(new Insets(8, 0, 0, 0));
        return label;
    }

    private TextField createTextField(String prompt) {
        TextField field = new TextField();
        field.setPromptText(prompt);
        field.setStyle("-fx-font-size: 13px; -fx-padding: 8 12; " +
                "-fx-background-color: " + AppTheme.surface() + "; -fx-border-color: " + COLOR_BORDER + "; " +
                "-fx-border-radius: 8; -fx-background-radius: 8; " +
                "-fx-prompt-text-fill: " + AppTheme.TEXT_PLACEHOLDER + ";");
        field.setPrefHeight(40);
        return field;
    }

    private VBox createFormField(String labelText, Control field, String helpText) {
        VBox container = new VBox(4);

        Label label = new Label(labelText);
        label.setStyle("-fx-font-size: 12px; -fx-font-weight: 600; -fx-text-fill: " + COLOR_TEXT + ";");

        if (field instanceof PasswordField) {
            ((PasswordField) field).setStyle("-fx-font-size: 13px; -fx-padding: 8 12; " +
                    "-fx-background-color: " + AppTheme.surface() + "; -fx-border-color: " + COLOR_BORDER + "; " +
                    "-fx-border-radius: 8; -fx-background-radius: 8; " +
                    "-fx-prompt-text-fill: " + AppTheme.TEXT_PLACEHOLDER + ";");
            ((PasswordField) field).setPrefHeight(40);
        }

        Label help = new Label(helpText);
        help.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.textSecondary() + ";");
        help.setWrapText(true);

        container.getChildren().addAll(label, field, help);
        return container;
    }

    private void loadExistingCredentials() {
        try {
            Vault vault = vaultService.getCurrentVault();
            if (vault == null) return;

            switch (provider) {
                case CLOUDFLARE -> {
                    var creds = vault.findVisibleCloudflareCredentials();
                    if (creds != null) {
                        apiTokenField.setText(creds.getApiToken());
                        if (zoneIdField != null) zoneIdField.setText(creds.getZoneId());
                        if (zoneNameField != null) zoneNameField.setText(creds.getZoneName());
                        isConfigured = true;
                    }
                }
                case DESEC -> {
                    var creds = vault.findVisibleDesecCredentials(null);
                    if (creds != null) {
                        apiTokenField.setText(creds.getApiToken());
                        if (domainField != null) domainField.setText(creds.getDomain());
                        isConfigured = true;
                    }
                }
                case NAMECHEAP -> {
                    // Find Namecheap credentials
                    var creds = vault.getVisibleCredentials().stream()
                            .filter(c -> c instanceof Credentials.NamecheapCredentials)
                            .map(c -> (Credentials.NamecheapCredentials) c)
                            .findFirst().orElse(null);
                    if (creds != null) {
                        if (apiUserField != null) apiUserField.setText(creds.getApiUser());
                        if (apiTokenField != null) apiTokenField.setText(creds.getApiKey());
                        if (usernameField != null) usernameField.setText(creds.getUsername());
                        if (clientIpField != null) clientIpField.setText(creds.getClientIp());
                        isConfigured = true;
                    }
                }
                case GODADDY -> {
                    // Find GoDaddy credentials
                    var creds = vault.getVisibleCredentials().stream()
                            .filter(c -> c instanceof Credentials.GodaddyCredentials)
                            .map(c -> (Credentials.GodaddyCredentials) c)
                            .findFirst().orElse(null);
                    if (creds != null) {
                        if (apiKeyField != null) apiKeyField.setText(creds.getApiKey());
                        if (apiSecretField != null) apiSecretField.setText(creds.getApiSecret());
                        if (domainField != null) domainField.setText(creds.getDomain());
                        isConfigured = true;
                    }
                }
            }

            if (isConfigured) {
                statusLabel.setText("Configured");
                statusLabel.setStyle("-fx-font-size: 12px; -fx-text-fill: " + COLOR_SUCCESS + "; -fx-font-weight: bold;");
            }
        } catch (Exception e) {
            log.error("Failed to load existing credentials", e);
        }
    }

    private String validateFields() {
        return switch (provider) {
            case CLOUDFLARE -> {
                if (apiTokenField.getText().trim().isEmpty()) {
                    yield "API Token is required";
                }
                yield null;
            }
            case DESEC -> {
                if (apiTokenField.getText().trim().isEmpty()) {
                    yield "API Token is required";
                }
                if (domainField.getText().trim().isEmpty()) {
                    yield "Domain is required";
                }
                yield null;
            }
            case NAMECHEAP -> {
                if (apiUserField.getText().trim().isEmpty()) {
                    yield "API User is required";
                }
                if (apiTokenField.getText().trim().isEmpty()) {
                    yield "API Key is required";
                }
                if (usernameField.getText().trim().isEmpty()) {
                    yield "Username is required";
                }
                if (clientIpField.getText().trim().isEmpty()) {
                    yield "Client IP is required";
                }
                yield null;
            }
            case GODADDY -> {
                if (apiKeyField.getText().trim().isEmpty()) {
                    yield "API Key is required";
                }
                if (apiSecretField.getText().trim().isEmpty()) {
                    yield "API Secret is required";
                }
                yield null;
            }
        };
    }

    private boolean saveCredentials() {
        try {
            Vault vault = vaultService.getCurrentVault();
            if (vault == null) {
                showError("No vault available");
                return false;
            }

            // Remove existing credentials of this type (scoped to active account)
            String activeAccountId = com.agency.mtacontrol.model.AccountScope.getActiveCloudAccountId();
            vault.removeCredentialsIf(c -> {
                boolean typeMatch = switch (provider) {
                    case CLOUDFLARE -> c instanceof Credentials.CloudflareCredentials;
                    case DESEC -> c instanceof Credentials.DesecCredentials;
                    case NAMECHEAP -> c instanceof Credentials.NamecheapCredentials;
                    case GODADDY -> c instanceof Credentials.GodaddyCredentials;
                };
                return typeMatch && java.util.Objects.equals(c.getCloudAccountId(), activeAccountId);
            });

            // Add new credentials
            switch (provider) {
                case CLOUDFLARE -> {
                    Credentials.CloudflareCredentials creds = new Credentials.CloudflareCredentials();
                    creds.setLabel("Cloudflare");
                    creds.setApiToken(apiTokenField.getText().trim());
                    creds.setZoneId(zoneIdField.getText().trim());
                    creds.setZoneName(zoneNameField.getText().trim());
                    vault.addCredential(creds);
                }
                case DESEC -> {
                    Credentials.DesecCredentials creds = new Credentials.DesecCredentials();
                    creds.setLabel("DeSec");
                    creds.setApiToken(apiTokenField.getText().trim());
                    creds.setDomain(domainField.getText().trim());
                    vault.addCredential(creds);
                }
                case NAMECHEAP -> {
                    Credentials.NamecheapCredentials creds = new Credentials.NamecheapCredentials();
                    creds.setLabel("Namecheap");
                    creds.setApiUser(apiUserField.getText().trim());
                    creds.setApiKey(apiTokenField.getText().trim());
                    creds.setUsername(usernameField.getText().trim());
                    creds.setClientIp(clientIpField.getText().trim());
                    vault.addCredential(creds);
                }
                case GODADDY -> {
                    Credentials.GodaddyCredentials creds = new Credentials.GodaddyCredentials();
                    creds.setLabel("GoDaddy");
                    creds.setApiKey(apiKeyField.getText().trim());
                    creds.setApiSecret(apiSecretField.getText().trim());
                    creds.setDomain(domainField.getText().trim());
                    vault.addCredential(creds);
                }
            }

            vaultService.saveCurrentVault();
            log.info("{} credentials saved successfully", provider.getDisplayName());
            return true;

        } catch (Exception e) {
            log.error("Failed to save credentials", e);
            showError("Failed to save: " + e.getMessage());
            return false;
        }
    }

    private void showError(String message) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.setTitle("Validation Error");
        alert.setHeaderText(null);
        alert.setContentText(message);
        alert.showAndWait();
    }

    /**
     * Static helper to show the dialog.
     */
    public static boolean show(DnsProvider provider, VaultService vaultService) {
        DnsCredentialsDialog dialog = new DnsCredentialsDialog(provider, vaultService);
        return dialog.showAndWait().orElse(false);
    }
}
