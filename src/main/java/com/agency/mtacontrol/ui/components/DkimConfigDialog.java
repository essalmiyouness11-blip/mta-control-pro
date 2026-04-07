package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.model.Credentials;
import com.agency.mtacontrol.model.DkimKeyRecord;
import com.agency.mtacontrol.model.Server;
import com.agency.mtacontrol.model.Vault;
import com.agency.mtacontrol.security.VaultService;
import com.agency.mtacontrol.service.ErrorSuggestionEngine;
import com.agency.mtacontrol.service.OperationManager;
import com.agency.mtacontrol.service.OperationManager.Operation;
import com.agency.mtacontrol.service.OperationManager.OperationType;
import com.agency.mtacontrol.service.dkim.DkimService;
import com.agency.mtacontrol.service.dns.*;
import com.agency.mtacontrol.service.ssh.SshConnectionService;
import com.agency.mtacontrol.service.ssh.SshCredentialResolver;
import javafx.application.Platform;
import java.util.prefs.Preferences;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.Modality;
import com.agency.mtacontrol.ui.components.execution.ExecutionPanel;
import com.agency.mtacontrol.ui.theme.AppTheme;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.agency.mtacontrol.service.ThreadPoolManager;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import com.agency.mtacontrol.service.ThreadPoolManager;

/**
 * Professional DKIM configuration dialog for PowerMTA servers.
 *
 * Features:
 * - Auto-resolved SSH credentials via SshCredentialResolver hierarchy
 * - OperationManager-tracked background execution
 * - Parallel deployment across servers with per-server progress
 * - Danger confirmation before destructive operations
 * - DNS record auto-addition via configured providers
 * - Per-IP DKIM selector support
 * - Version-aware PMTA configuration
 */
public class DkimConfigDialog extends Dialog<DkimConfigDialog.DkimConfigResult> {

    private static final Logger log = LoggerFactory.getLogger(DkimConfigDialog.class);

    private final VaultService vaultService;
    private final List<Server> servers;
    private final DkimService dkimService;
    private final SshConnectionService sshConnectionService;
    private final AtomicBoolean operationRunning = new AtomicBoolean(false);

    // Server selection
    private ListView<String> serverListView;

    // SSH Resolution
    private Label sshResolutionStatus;
    private CheckBox overrideSshCheckbox;
    private VBox manualSshBox;

    // SSH manual override fields
    private ComboBox<String> sshCredentialsCombo;
    private RadioButton passwordAuthRadio;
    private RadioButton keyAuthRadio;
    private TextField sshHostField;
    private TextField sshPortField;
    private TextField sshUsernameField;
    private PasswordField sshPasswordField;
    private TextArea sshPrivateKeyArea;
    private PasswordField sshPassphraseField;

    // DKIM Configuration
    private static final Preferences prefs = Preferences.userNodeForPackage(DkimConfigDialog.class);
    private TextField domainField;
    private TextField selectorField;
    private CheckBox useIpBasedSelectorsCheckbox;
    private TextField selectorPrefixField;
    private ComboBox<Integer> keySizeCombo;
    private ComboBox<String> pmtaVersionCombo;
    private CheckBox backupConfigCheckbox;
    private CheckBox restartPmtaCheckbox;
    private TextField pmtaConfigPathField;
    private TextField dkimIdentityField;

    // DNS Options
    private CheckBox addToDnsCheckbox;
    private ComboBox<String> dnsProviderCombo;
    private ComboBox<String> dnsAccountCombo;
    private ComboBox<String> dnsDomainCombo;
    private CheckBox useCustomDomainCheckbox;

    // SSH auth visibility toggle
    private VBox passwordAuthBox;
    private VBox keyAuthBox;

    // Progress
    private ExecutionPanel executionPanel;
    private TextArea dnsRecordsArea;

    public DkimConfigDialog(VaultService vaultService, List<Server> servers) {
        this.vaultService = vaultService;
        this.servers = servers != null ? servers : new ArrayList<>();
        this.dkimService = new DkimService();
        this.sshConnectionService = new SshConnectionService();

        setTitle("DKIM Configuration for PowerMTA");
        setHeaderText(null);
        initModality(Modality.NONE);
        setResizable(true);

        DialogPane dialogPane = getDialogPane();
        dialogPane.setStyle("-fx-background-color: " + AppTheme.bgPrimary() + ";");

        // Custom flat header
        VBox headerBox = new VBox(4);
        headerBox.setStyle("-fx-background-color: " + AppTheme.bgSecondary() + "; -fx-padding: 20 24 16 24; -fx-border-color: " + AppTheme.border() + "; -fx-border-width: 0 0 1 0;");
        Label headerTitleLabel = new Label("DKIM Configuration for PowerMTA");
        headerTitleLabel.setStyle("-fx-font-size: 18px; -fx-font-weight: 600; -fx-text-fill: " + AppTheme.textPrimary() + ";");
        Label headerSubtitleLabel = new Label("Configure DKIM signing for " + this.servers.size() + " server(s)");
        headerSubtitleLabel.setStyle("-fx-font-size: 13px; -fx-text-fill: " + AppTheme.textSecondary() + ";");
        headerBox.getChildren().addAll(headerTitleLabel, headerSubtitleLabel);
        dialogPane.setHeader(headerBox);

        ScrollPane scrollPane = new ScrollPane(buildContent());
        scrollPane.setFitToWidth(true);
        scrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scrollPane.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        scrollPane.setStyle("-fx-background-color: transparent; -fx-background: transparent;");

        dialogPane.setContent(scrollPane);
        dialogPane.getButtonTypes().addAll(ButtonType.APPLY, ButtonType.CANCEL);
        // [AGENT-FIX] Responsive sizing — adapts to screen resolution
        javafx.geometry.Rectangle2D screenBounds = javafx.stage.Screen.getPrimary().getVisualBounds();
        dialogPane.setPrefWidth(Math.min(screenBounds.getWidth() * 0.6, screenBounds.getWidth() - 100));
        dialogPane.setPrefHeight(Math.min(screenBounds.getHeight() * 0.8, screenBounds.getHeight() - 80));
        dialogPane.setMinWidth(800);
        dialogPane.setMinHeight(600);
        dialogPane.setMinHeight(500);

        Button applyButton = (Button) dialogPane.lookupButton(ButtonType.APPLY);
        applyButton.setText("Configure DKIM");
        applyButton.getStyleClass().add("button-primary");

        applyButton.addEventFilter(javafx.event.ActionEvent.ACTION, event -> {
            event.consume();
            confirmAndApply();
        });

        Node cancelBtn = dialogPane.lookupButton(ButtonType.CANCEL);
        if (cancelBtn != null) cancelBtn.getStyleClass().add("button-ghost");

        setResultConverter(buttonType -> null);

        // Handle close while operation is running
        setOnCloseRequest(event -> {
            if (operationRunning.get()) {
                DialogUtils.showInfo("Background Operation",
                        "DKIM configuration is running in the background",
                        "You can monitor progress in the Operation Center.");
            }
        });

        updateSshResolutionStatus();
    }

    private VBox buildContent() {
        VBox content = new VBox(20);
        content.setPadding(new Insets(AppTheme.SPACING_LG));

        try {
            content.getChildren().add(wrapInCard("Target Servers", buildServerSection()));
            content.getChildren().add(wrapInCard("SSH Connection", buildSshSection()));
            content.getChildren().add(wrapInCard("DKIM Configuration", buildDkimSection()));
            content.getChildren().add(wrapInCard("DNS Records (Optional)", buildDnsSection()));
            content.getChildren().add(wrapInCard("Execution", buildProgressSection()));
        } catch (Exception e) {
            log.error("Error building DKIM dialog content", e);
            content.getChildren().add(new Label("Error building dialog: " + ErrorSuggestionEngine.friendly(e)));
        }

        return content;
    }

    private VBox wrapInCard(String title, VBox content) {
        VBox card = new VBox(AppTheme.SPACING_SM);
        card.setPadding(new Insets(AppTheme.SPACING_LG));
        card.setStyle(AppTheme.cardStyle());

        Label titleLabel = new Label(title);
        titleLabel.setStyle("-fx-font-size: " + AppTheme.FONT_MD + "px; -fx-font-weight: " +
                AppTheme.FONT_WEIGHT_BOLD + "; -fx-text-fill: " + AppTheme.textPrimary() + ";");

        card.getChildren().add(titleLabel);
        card.getChildren().addAll(content.getChildren());
        return card;
    }

    private VBox buildServerSection() {
        VBox section = new VBox(AppTheme.SPACING_SM);

        serverListView = new ListView<>();
        serverListView.setPrefHeight(Math.min(servers.size() * 28 + 8, 120));
        serverListView.setMaxHeight(120);
        serverListView.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);

        for (Server server : servers) {
            String provider = server.getProvider() != null ? " [" + server.getProvider().name() + "]" : "";
            String display = server.getDisplayName() + provider + " (" + server.getPrimaryPublicIp() + ")";
            if (server.getSecondaryIps() != null && !server.getSecondaryIps().isEmpty()) {
                display += " + " + server.getSecondaryIps().size() + " IPs";
            }
            serverListView.getItems().add(display);
        }

        serverListView.getSelectionModel().selectAll();
        serverListView.getSelectionModel().selectedItemProperty().addListener(
                (obs, oldVal, newVal) -> updateSshResolutionStatus());

        Label hint = new Label("Select servers to configure DKIM. Each server must have PowerMTA installed.");
        hint.setStyle("-fx-font-size: " + AppTheme.FONT_XS + "px; -fx-text-fill: " + AppTheme.textSecondary() + ";");

        section.getChildren().addAll(serverListView, hint);
        return section;
    }

    private VBox buildSshSection() {
        VBox section = new VBox(AppTheme.SPACING_SM);

        // Auto-resolution status
        sshResolutionStatus = new Label();
        sshResolutionStatus.setWrapText(true);
        sshResolutionStatus.setStyle("-fx-font-size: " + AppTheme.FONT_SM + "px; -fx-text-fill: " +
                AppTheme.textPrimary() + ";");

        HBox resolutionRow = new HBox(AppTheme.SPACING_MD);
        resolutionRow.setAlignment(Pos.CENTER_LEFT);

        Button viewResolutionBtn = new Button("View Resolution Details");
        viewResolutionBtn.setOnAction(e -> showResolutionDetails());
        viewResolutionBtn.getStyleClass().add("button-secondary");

        resolutionRow.getChildren().addAll(sshResolutionStatus, viewResolutionBtn);
        HBox.setHgrow(sshResolutionStatus, Priority.ALWAYS);

        // Override checkbox
        overrideSshCheckbox = new CheckBox("Override auto-resolved credentials (enter manually)");
        overrideSshCheckbox.setStyle("-fx-font-size: " + AppTheme.FONT_SM + "px; -fx-text-fill: " +
                AppTheme.textSecondary() + ";");
        overrideSshCheckbox.setOnAction(e -> {
            manualSshBox.setVisible(overrideSshCheckbox.isSelected());
            manualSshBox.setManaged(overrideSshCheckbox.isSelected());
            if (overrideSshCheckbox.isSelected()) {
                loadSshCredentials();
            }
        });

        // Manual SSH fields (hidden by default)
        manualSshBox = buildManualSshFields();
        manualSshBox.setVisible(false);
        manualSshBox.setManaged(false);

        section.getChildren().addAll(resolutionRow, overrideSshCheckbox, manualSshBox);
        return section;
    }

    private VBox buildManualSshFields() {
        VBox box = new VBox(AppTheme.SPACING_SM);
        box.setPadding(new Insets(AppTheme.SPACING_SM, 0, 0, AppTheme.SPACING_LG));
        box.setStyle("-fx-border-color: " + AppTheme.border() + "; -fx-border-width: 0 0 0 3; -fx-padding: 10;");

        // Saved credentials dropdown
        HBox credRow = new HBox(AppTheme.SPACING_MD);
        credRow.setAlignment(Pos.CENTER_LEFT);

        VBox credBox = new VBox(AppTheme.SPACING_XS);
        Label credLabel = new Label("Saved Credentials:");
        credLabel.setStyle("-fx-font-size: " + AppTheme.FONT_SM + "px; -fx-text-fill: " + AppTheme.textPrimary() + ";");
        sshCredentialsCombo = new ComboBox<>();
        sshCredentialsCombo.setPromptText("Select or enter manually");
        sshCredentialsCombo.setPrefWidth(300);
        sshCredentialsCombo.setOnAction(e -> onSshCredentialSelected());
        credBox.getChildren().addAll(credLabel, sshCredentialsCombo);

        credRow.getChildren().add(credBox);

        // Auth type
        HBox authTypeRow = new HBox(AppTheme.SPACING_XXL);
        authTypeRow.setAlignment(Pos.CENTER_LEFT);

        ToggleGroup authGroup = new ToggleGroup();
        passwordAuthRadio = new RadioButton("Password");
        passwordAuthRadio.setStyle("-fx-font-size: " + AppTheme.FONT_SM + "px; -fx-text-fill: " + AppTheme.textPrimary() + ";");
        passwordAuthRadio.setToggleGroup(authGroup);
        passwordAuthRadio.setSelected(true);
        passwordAuthRadio.setOnAction(e -> updateAuthFields());

        keyAuthRadio = new RadioButton("SSH Key");
        keyAuthRadio.setStyle("-fx-font-size: " + AppTheme.FONT_SM + "px; -fx-text-fill: " + AppTheme.textPrimary() + ";");
        keyAuthRadio.setToggleGroup(authGroup);
        keyAuthRadio.setOnAction(e -> updateAuthFields());

        authTypeRow.getChildren().addAll(passwordAuthRadio, keyAuthRadio);

        sshHostField = new TextField();
        sshHostField.setVisible(false);
        sshHostField.setManaged(false);

        HBox sshRow1 = new HBox(AppTheme.SPACING_LG);
        sshRow1.setAlignment(Pos.CENTER_LEFT);

        VBox portBox = new VBox(AppTheme.SPACING_XS);
        Label portLabel = new Label("Port:");
        portLabel.setStyle("-fx-font-size: " + AppTheme.FONT_SM + "px; -fx-text-fill: " + AppTheme.textPrimary() + ";");
        sshPortField = new TextField("22");
        sshPortField.setPrefWidth(80);
        portBox.getChildren().addAll(portLabel, sshPortField);

        VBox userBox = new VBox(AppTheme.SPACING_XS);
        Label userLabel = new Label("Username:");
        userLabel.setStyle("-fx-font-size: " + AppTheme.FONT_SM + "px; -fx-text-fill: " + AppTheme.textPrimary() + ";");
        sshUsernameField = new TextField();
        sshUsernameField.setPromptText("root");
        sshUsernameField.setPrefWidth(150);
        userBox.getChildren().addAll(userLabel, sshUsernameField);

        sshRow1.getChildren().addAll(portBox, userBox);

        // Password auth
        passwordAuthBox = new VBox(AppTheme.SPACING_XS);
        Label pwLabel = new Label("Password:");
        pwLabel.setStyle("-fx-font-size: " + AppTheme.FONT_SM + "px; -fx-text-fill: " + AppTheme.textPrimary() + ";");
        sshPasswordField = new PasswordField();
        sshPasswordField.setPromptText("SSH password");
        sshPasswordField.setPrefWidth(300);
        passwordAuthBox.getChildren().addAll(pwLabel, sshPasswordField);

        // Key auth
        keyAuthBox = new VBox(AppTheme.SPACING_SM);
        keyAuthBox.setVisible(false);
        keyAuthBox.setManaged(false);

        Label keyLabel = new Label("Private Key (PEM):");
        keyLabel.setStyle("-fx-font-size: " + AppTheme.FONT_SM + "px; -fx-text-fill: " + AppTheme.textPrimary() + ";");
        sshPrivateKeyArea = new TextArea();
        sshPrivateKeyArea.setPromptText("-----BEGIN RSA PRIVATE KEY-----\n...\n-----END RSA PRIVATE KEY-----");
        sshPrivateKeyArea.setPrefHeight(80);
        sshPrivateKeyArea.setStyle("-fx-font-family: monospace; -fx-font-size: " + AppTheme.FONT_XS + "px;");

        HBox passphraseRow = new HBox(AppTheme.SPACING_MD);
        passphraseRow.setAlignment(Pos.CENTER_LEFT);
        Label passphraseLabel = new Label("Passphrase:");
        passphraseLabel.setStyle("-fx-font-size: " + AppTheme.FONT_SM + "px; -fx-text-fill: " + AppTheme.textPrimary() + ";");
        sshPassphraseField = new PasswordField();
        sshPassphraseField.setPromptText("Optional");
        sshPassphraseField.setPrefWidth(200);
        passphraseRow.getChildren().addAll(passphraseLabel, sshPassphraseField);

        keyAuthBox.getChildren().addAll(keyLabel, sshPrivateKeyArea, passphraseRow);

        box.getChildren().addAll(credRow, authTypeRow, sshRow1, passwordAuthBox, keyAuthBox);
        return box;
    }

    private VBox buildDkimSection() {
        VBox section = new VBox(AppTheme.SPACING_SM);

        // Row 1: Domain, Selector, Key Size, PMTA Version
        FlowPane row1 = new FlowPane(AppTheme.SPACING_LG, AppTheme.SPACING_SM);
        row1.setAlignment(Pos.CENTER_LEFT);

        VBox domainBox = new VBox(AppTheme.SPACING_XS);
        Label domainLabel = new Label("Signing Domain:");
        domainLabel.setStyle("-fx-font-size: " + AppTheme.FONT_SM + "px; -fx-text-fill: " + AppTheme.textPrimary() + ";");
        domainField = new TextField(prefs.get("dkim.domain", ""));
        domainField.setPromptText("e.g., example.com");
        domainField.setPrefWidth(200);
        Label domainHelp = new Label("The domain used for DKIM signing (e.g., example.com)");
        domainHelp.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.textTertiary() + ";");
        domainBox.getChildren().addAll(domainLabel, domainField, domainHelp);

        VBox selectorBox = new VBox(AppTheme.SPACING_XS);
        Label selectorLabel = new Label("DKIM Selector:");
        selectorLabel.setStyle("-fx-font-size: " + AppTheme.FONT_SM + "px; -fx-text-fill: " + AppTheme.textPrimary() + ";");
        selectorField = new TextField(prefs.get("dkim.selector", "mail"));
        selectorField.setPromptText("e.g., mail, dkim2024");
        selectorField.setPrefWidth(150);
        Label selectorHelp = new Label("DNS selector prefix for the DKIM key (default: mail)");
        selectorHelp.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.textTertiary() + ";");
        selectorBox.getChildren().addAll(selectorLabel, selectorField, selectorHelp);

        VBox keySizeBox = new VBox(AppTheme.SPACING_XS);
        Label keySizeLabel = new Label("Key Size:");
        keySizeLabel.setStyle("-fx-font-size: " + AppTheme.FONT_SM + "px; -fx-text-fill: " + AppTheme.textPrimary() + ";");
        keySizeCombo = new ComboBox<>(FXCollections.observableArrayList(1024, 2048, 4096));
        keySizeCombo.setValue(2048);
        keySizeCombo.setPrefWidth(100);
        keySizeBox.getChildren().addAll(keySizeLabel, keySizeCombo);

        VBox pmtaVersionBox = new VBox(AppTheme.SPACING_XS);
        Label pmtaLabel = new Label("PowerMTA Version:");
        pmtaLabel.setStyle("-fx-font-size: " + AppTheme.FONT_SM + "px; -fx-text-fill: " + AppTheme.textPrimary() + ";");
        pmtaVersionCombo = new ComboBox<>(FXCollections.observableArrayList(
                "5.x (Latest)", "4.5.x", "4.0.x", "3.x (Legacy)"));
        pmtaVersionCombo.setValue("4.5.x");
        pmtaVersionCombo.setPrefWidth(130);
        pmtaVersionBox.getChildren().addAll(pmtaLabel, pmtaVersionCombo);

        row1.getChildren().addAll(domainBox, selectorBox, keySizeBox, pmtaVersionBox);

        // Row 2: IP-based selectors
        HBox row2 = new HBox(AppTheme.SPACING_LG);
        row2.setAlignment(Pos.CENTER_LEFT);
        useIpBasedSelectorsCheckbox = new CheckBox("Use unique selector per IP (recommended for multiple IPs)");
        useIpBasedSelectorsCheckbox.setStyle("-fx-font-size: " + AppTheme.FONT_SM + "px; -fx-font-weight: 600; -fx-text-fill: " + AppTheme.textPrimary() + ";");
        useIpBasedSelectorsCheckbox.setOnAction(e -> {
            selectorPrefixField.setDisable(!useIpBasedSelectorsCheckbox.isSelected());
            selectorField.setDisable(useIpBasedSelectorsCheckbox.isSelected());
        });

        VBox prefixBox = new VBox(AppTheme.SPACING_XS);
        Label prefixLabel = new Label("Selector Prefix:");
        prefixLabel.setStyle("-fx-font-size: " + AppTheme.FONT_SM + "px; -fx-text-fill: " + AppTheme.textPrimary() + ";");
        selectorPrefixField = new TextField("dkim");
        selectorPrefixField.setPrefWidth(120);
        selectorPrefixField.setDisable(true);
        prefixBox.getChildren().addAll(prefixLabel, selectorPrefixField);

        row2.getChildren().addAll(useIpBasedSelectorsCheckbox, prefixBox);

        // Row 3: Options
        FlowPane row3 = new FlowPane(AppTheme.SPACING_XXL, AppTheme.SPACING_SM);
        row3.setAlignment(Pos.CENTER_LEFT);

        backupConfigCheckbox = new CheckBox("Backup existing config");
        backupConfigCheckbox.setStyle("-fx-font-size: 13px; -fx-text-fill: " + AppTheme.textPrimary() + ";");
        backupConfigCheckbox.setSelected(true);

        restartPmtaCheckbox = new CheckBox("Restart PowerMTA after configuration");
        restartPmtaCheckbox.setStyle("-fx-font-size: 13px; -fx-text-fill: " + AppTheme.textPrimary() + ";");
        restartPmtaCheckbox.setSelected(true);

        row3.getChildren().addAll(backupConfigCheckbox, restartPmtaCheckbox);

        // Row 4: Config path (label above)
        VBox row4 = new VBox(4);
        Label configPathLabel = new Label("Config Path");
        configPathLabel.setStyle("-fx-font-size: 13px; -fx-font-weight: 500; -fx-text-fill: " + AppTheme.textPrimary() + ";");
        pmtaConfigPathField = new TextField();
        pmtaConfigPathField.setPromptText("/etc/pmta/config (default)");
        pmtaConfigPathField.setPrefWidth(250);
        row4.getChildren().addAll(configPathLabel, pmtaConfigPathField);

        // Row 5: DKIM Identity (label above)
        VBox row5 = new VBox(4);
        Label identityLabel = new Label("DKIM Identity");
        identityLabel.setStyle("-fx-font-size: 13px; -fx-font-weight: 500; -fx-text-fill: " + AppTheme.textPrimary() + ";");
        dkimIdentityField = new TextField();
        dkimIdentityField.setPromptText("e.g., @mailupdates.org (optional)");
        dkimIdentityField.setPrefWidth(250);
        row5.getChildren().addAll(identityLabel, dkimIdentityField);

        section.getChildren().addAll(row1, row2, row3, row4, row5);
        return section;
    }

    private VBox buildDnsSection() {
        VBox section = new VBox(AppTheme.SPACING_SM);

        addToDnsCheckbox = new CheckBox("Automatically add DKIM DNS TXT records");
        addToDnsCheckbox.setStyle("-fx-font-size: 13px; -fx-font-weight: 600; -fx-text-fill: " + AppTheme.textPrimary() + ";");
        addToDnsCheckbox.setOnAction(e -> {
            boolean enabled = addToDnsCheckbox.isSelected();
            dnsProviderCombo.setDisable(!enabled);
            dnsAccountCombo.setDisable(!enabled);
            dnsDomainCombo.setDisable(!enabled);
            if (!enabled) {
                domainField.setDisable(false);
            } else if (dnsDomainCombo.getValue() != null) {
                if (useCustomDomainCheckbox == null || !useCustomDomainCheckbox.isSelected()) {
                    domainField.setText(dnsDomainCombo.getValue());
                    domainField.setDisable(true);
                }
            }
        });

        FlowPane dnsRow = new FlowPane(AppTheme.SPACING_LG, AppTheme.SPACING_SM);
        dnsRow.setAlignment(Pos.CENTER_LEFT);

        VBox providerBox = new VBox(AppTheme.SPACING_XS);
        Label providerLabel = new Label("DNS Provider:");
        providerLabel.setStyle("-fx-font-size: " + AppTheme.FONT_SM + "px; -fx-text-fill: " + AppTheme.textPrimary() + ";");
        dnsProviderCombo = new ComboBox<>(FXCollections.observableArrayList("Cloudflare", "DeSec", "GoDaddy", "Namecheap"));
        dnsProviderCombo.setPromptText("Select provider");
        dnsProviderCombo.setPrefWidth(150);
        dnsProviderCombo.setDisable(true);
        dnsProviderCombo.setOnAction(e -> onDnsProviderChanged());
        providerBox.getChildren().addAll(providerLabel, dnsProviderCombo);

        VBox accountBox = new VBox(AppTheme.SPACING_XS);
        Label accountLabel = new Label("Account:");
        accountLabel.setStyle("-fx-font-size: " + AppTheme.FONT_SM + "px; -fx-text-fill: " + AppTheme.textPrimary() + ";");
        dnsAccountCombo = new ComboBox<>();
        dnsAccountCombo.setPromptText("Select account");
        dnsAccountCombo.setPrefWidth(200);
        dnsAccountCombo.setDisable(true);
        dnsAccountCombo.setOnAction(e -> onDnsAccountChanged());
        accountBox.getChildren().addAll(accountLabel, dnsAccountCombo);

        VBox domainSelectBox = new VBox(AppTheme.SPACING_XS);
        Label domainSelectLabel = new Label("Domain:");
        domainSelectLabel.setStyle("-fx-font-size: " + AppTheme.FONT_SM + "px; -fx-text-fill: " + AppTheme.textPrimary() + ";");
        dnsDomainCombo = new ComboBox<>();
        dnsDomainCombo.setPromptText("Select domain");
        dnsDomainCombo.setPrefWidth(200);
        dnsDomainCombo.setDisable(true);
        dnsDomainCombo.setOnAction(e -> onDnsDomainSelected());
        domainSelectBox.getChildren().addAll(domainSelectLabel, dnsDomainCombo);

        dnsRow.getChildren().addAll(providerBox, accountBox, domainSelectBox);

        section.getChildren().addAll(addToDnsCheckbox, dnsRow);
        return section;
    }

    private VBox buildProgressSection() {
        VBox section = new VBox(AppTheme.SPACING_SM);

        executionPanel = new ExecutionPanel();
        executionPanel.setVisible(false);
        executionPanel.setManaged(false);

        Label dnsTitle = new Label("DNS Records:");
        dnsTitle.setStyle("-fx-font-size: " + AppTheme.FONT_SM + "px; -fx-font-weight: " +
                AppTheme.FONT_WEIGHT_BOLD + "; -fx-text-fill: " + AppTheme.textPrimary() + ";");
        dnsTitle.setVisible(false);
        dnsTitle.setManaged(false);

        dnsRecordsArea = new TextArea();
        dnsRecordsArea.setEditable(false);
        dnsRecordsArea.setPrefHeight(100);
        dnsRecordsArea.setStyle("-fx-font-family: monospace; -fx-font-size: " + AppTheme.FONT_XS + "px;");
        dnsRecordsArea.setPromptText("DNS records will appear here after configuration...");
        dnsRecordsArea.setVisible(false);
        dnsRecordsArea.setManaged(false);

        section.getChildren().addAll(executionPanel, dnsTitle, dnsRecordsArea);
        return section;
    }

    // ========== SSH Resolution ==========

    private void updateSshResolutionStatus() {
        if (sshResolutionStatus == null) return;
        Vault vault = vaultService != null ? vaultService.getCurrentVault() : null;
        if (vault == null) {
            sshResolutionStatus.setText("No vault available. Use manual override.");
            sshResolutionStatus.setStyle("-fx-font-size: " + AppTheme.FONT_SM + "px; -fx-text-fill: " + AppTheme.DANGER + ";");
            return;
        }

        List<Integer> selected = serverListView != null ?
                new ArrayList<>(serverListView.getSelectionModel().getSelectedIndices()) : List.of();

        int resolved = 0;
        int unresolved = 0;
        for (int idx : selected) {
            if (idx < servers.size()) {
                SshCredentialResolver.ResolvedCredentials creds =
                        SshCredentialResolver.resolve(vault, servers.get(idx));
                if (creds != null) resolved++;
                else unresolved++;
            }
        }

        if (unresolved == 0 && resolved > 0) {
            sshResolutionStatus.setText("All " + resolved + " selected server(s) have SSH credentials auto-resolved.");
            sshResolutionStatus.setStyle("-fx-font-size: " + AppTheme.FONT_SM + "px; -fx-text-fill: " + AppTheme.SUCCESS + "; -fx-font-weight: bold;");
        } else if (unresolved > 0 && resolved > 0) {
            sshResolutionStatus.setText(resolved + " server(s) resolved, " + unresolved +
                    " need credentials. Set up via SSH Credentials Manager or use manual override.");
            sshResolutionStatus.setStyle("-fx-font-size: " + AppTheme.FONT_SM + "px; -fx-text-fill: " + AppTheme.WARNING + ";");
        } else if (resolved == 0) {
            sshResolutionStatus.setText("No SSH credentials found. Set up via SSH Credentials Manager or use manual override below.");
            sshResolutionStatus.setStyle("-fx-font-size: " + AppTheme.FONT_SM + "px; -fx-text-fill: " + AppTheme.DANGER + ";");
        }
    }

    private void showResolutionDetails() {
        Vault vault = vaultService != null ? vaultService.getCurrentVault() : null;
        if (vault == null) return;

        VBox content = new VBox(AppTheme.SPACING_SM);
        content.setPadding(new Insets(AppTheme.SPACING_MD));

        for (int i = 0; i < servers.size(); i++) {
            Server server = servers.get(i);
            SshCredentialResolver.ResolvedCredentials resolved =
                    SshCredentialResolver.resolve(vault, server);

            HBox row = new HBox(AppTheme.SPACING_MD);
            row.setAlignment(Pos.CENTER_LEFT);

            String provider = server.getProvider() != null ? " [" + server.getProvider().name() + "]" : "";
            Label serverLabel = new Label(server.getDisplayName() + provider);
            serverLabel.setStyle("-fx-font-weight: bold; -fx-font-size: " + AppTheme.FONT_SM + "px;");
            serverLabel.setMinWidth(150);

            Label ipLabel = new Label(server.getPrimaryPublicIp());
            ipLabel.setStyle("-fx-font-family: monospace; -fx-font-size: " + AppTheme.FONT_SM + "px;");
            ipLabel.setMinWidth(120);

            Label statusLabel;
            if (resolved != null) {
                Credentials.SshCredentials creds = resolved.getCredentials();
                statusLabel = new Label(creds.getUsername() + "@" +
                        (creds.getPort() > 0 ? creds.getPort() : 22) +
                        " via " + resolved.getSource().getDisplayName());
                statusLabel.setStyle("-fx-text-fill: " + AppTheme.SUCCESS + "; -fx-font-size: " + AppTheme.FONT_SM + "px;");
            } else {
                statusLabel = new Label("No credentials");
                statusLabel.setStyle("-fx-text-fill: " + AppTheme.DANGER + "; -fx-font-size: " + AppTheme.FONT_SM + "px;");
            }

            row.getChildren().addAll(serverLabel, ipLabel, statusLabel);
            content.getChildren().add(row);
        }

        ScrollPane scroll = new ScrollPane(content);
        scroll.setFitToWidth(true);
        scroll.setPrefHeight(300);
        scroll.setStyle("-fx-background-color: transparent;");

        Alert details = new Alert(Alert.AlertType.INFORMATION);
        details.setTitle("SSH Credential Resolution");
        details.setHeaderText("Per-server SSH credential resolution status");
        details.getDialogPane().setContent(scroll);
        details.getDialogPane().setPrefWidth(650);
        details.initOwner(getDialogPane().getScene() != null ? getDialogPane().getScene().getWindow() : null);
        details.showAndWait();
    }

    // ========== SSH Credentials (manual override) ==========

    private void loadSshCredentials() {
        sshCredentialsCombo.getItems().clear();
        sshCredentialsCombo.getItems().add("-- Enter manually --");

        if (vaultService == null) return;
        Vault vault = vaultService.getCurrentVault();
        if (vault == null) return;

        // Add SSH profiles grouped by scope (Global > Provider > Custom)
        var globalProfiles = vault.getGlobalProfiles();
        if (!globalProfiles.isEmpty()) {
            sshCredentialsCombo.getItems().add("--- Global Profiles ---");
            for (var profile : globalProfiles) {
                if (profile.isConfigured()) {
                    sshCredentialsCombo.getItems().add("\u2731 " + profile.getName() + " (" + profile.getUsername() + ")");
                }
            }
        }

        // Provider profiles matching the first selected server's provider
        if (!servers.isEmpty() && servers.get(0).getProvider() != null) {
            var providerProfiles = vault.getProviderProfiles(servers.get(0).getProvider());
            if (!providerProfiles.isEmpty()) {
                sshCredentialsCombo.getItems().add("--- " + servers.get(0).getProvider().getDisplayName() + " Profiles ---");
                for (var profile : providerProfiles) {
                    if (profile.isConfigured()) {
                        sshCredentialsCombo.getItems().add("\u2731 " + profile.getName() + " (" + profile.getUsername() + ")");
                    }
                }
            }
        }

        var customProfiles = vault.getCustomProfiles();
        if (!customProfiles.isEmpty()) {
            sshCredentialsCombo.getItems().add("--- Custom Profiles ---");
            for (var profile : customProfiles) {
                if (profile.isConfigured()) {
                    sshCredentialsCombo.getItems().add("\u2731 " + profile.getName() + " (" + profile.getUsername() + ")");
                }
            }
        }

        // Add per-server saved credentials
        if (vault.getVisibleCredentials() != null) {
            boolean headerAdded = false;
            for (Credentials cred : vault.getVisibleCredentials()) {
                if (cred instanceof Credentials.SshCredentials sshCred) {
                    if (!headerAdded) {
                        sshCredentialsCombo.getItems().add("--- Per-Server Credentials ---");
                        headerAdded = true;
                    }
                    String label = cred.getLabel() != null ? cred.getLabel() : sshCred.getHost();
                    sshCredentialsCombo.getItems().add(label);
                }
            }
        }

        // Auto-fill default username
        if (!servers.isEmpty()) {
            Server firstServer = servers.get(0);
            if (firstServer.getProvider() != null &&
                    firstServer.getProvider().name().toLowerCase().contains("aws")) {
                sshUsernameField.setText("ec2-user");
            } else {
                sshUsernameField.setText("root");
            }
        }
    }

    private void onSshCredentialSelected() {
        String selected = sshCredentialsCombo.getValue();
        if (selected == null || selected.equals("-- Enter manually --") || selected.startsWith("---")) return;

        if (vaultService == null) return;
        Vault vault = vaultService.getCurrentVault();
        if (vault == null) return;

        // Check if it's a profile selection (marked with ✱)
        if (selected.startsWith("\u2731 ")) {
            String profileDisplay = selected.substring(2); // Remove "✱ "
            for (var profile : vault.getSshProfiles()) {
                String display = profile.getName() + " (" + profile.getUsername() + ")";
                if (display.equals(profileDisplay) && profile.isConfigured()) {
                    sshPortField.setText(String.valueOf(profile.getPort()));
                    sshUsernameField.setText(profile.getUsername());
                    if ("key".equals(profile.getAuthType())) {
                        keyAuthRadio.setSelected(true);
                        sshPrivateKeyArea.setText(profile.getPrivateKey() != null ? profile.getPrivateKey() : "");
                        sshPassphraseField.setText(profile.getPassphrase() != null ? profile.getPassphrase() : "");
                    } else {
                        passwordAuthRadio.setSelected(true);
                        sshPasswordField.setText(profile.getPassword() != null ? profile.getPassword() : "");
                    }
                    updateAuthFields();
                    return;
                }
            }
        }

        // Otherwise it's a per-server credential
        if (vault.getVisibleCredentials() != null) {
            for (Credentials cred : vault.getVisibleCredentials()) {
                if (cred instanceof Credentials.SshCredentials sshCred) {
                    String label = cred.getLabel() != null ? cred.getLabel() : sshCred.getHost();
                    if (label.equals(selected)) {
                        sshHostField.setText(sshCred.getHost());
                        sshPortField.setText(String.valueOf(sshCred.getPort()));
                        sshUsernameField.setText(sshCred.getUsername());
                        if ("key".equals(sshCred.getAuthType())) {
                            keyAuthRadio.setSelected(true);
                            sshPrivateKeyArea.setText(sshCred.getPrivateKey());
                            sshPassphraseField.setText(sshCred.getPassphrase());
                        } else {
                            passwordAuthRadio.setSelected(true);
                            sshPasswordField.setText(sshCred.getPassword());
                        }
                        updateAuthFields();
                        return;
                    }
                }
            }
        }
    }

    private void updateAuthFields() {
        boolean useKey = keyAuthRadio.isSelected();
        if (passwordAuthBox != null) {
            passwordAuthBox.setVisible(!useKey);
            passwordAuthBox.setManaged(!useKey);
        }
        if (keyAuthBox != null) {
            keyAuthBox.setVisible(useKey);
            keyAuthBox.setManaged(useKey);
        }
    }

    private Credentials.SshCredentials buildSshCredentials() {
        String portStr = sshPortField.getText().trim();
        String username = sshUsernameField.getText().trim();
        if (username.isEmpty()) return null;

        if (keyAuthRadio.isSelected()) {
            if (sshPrivateKeyArea.getText().trim().isEmpty()) return null;
        } else {
            if (sshPasswordField.getText().isEmpty()) return null;
        }

        int port = 22;
        try { port = Integer.parseInt(portStr); } catch (NumberFormatException ignored) {}

        Credentials.SshCredentials creds = new Credentials.SshCredentials();
        creds.setHost("");
        creds.setPort(port);
        creds.setUsername(username);

        if (keyAuthRadio.isSelected()) {
            creds.setAuthType("key");
            creds.setPrivateKey(sshPrivateKeyArea.getText());
            creds.setPassphrase(sshPassphraseField.getText());
        } else {
            creds.setAuthType("password");
            creds.setPassword(sshPasswordField.getText());
        }
        return creds;
    }

    private Credentials.SshCredentials createServerSshCredentials(Credentials.SshCredentials template, String serverIp) {
        Credentials.SshCredentials creds = new Credentials.SshCredentials();
        creds.setHost(serverIp);
        creds.setPort(template.getPort());
        creds.setUsername(template.getUsername());
        creds.setAuthType(template.getAuthType());
        creds.setPassword(template.getPassword());
        creds.setPrivateKey(template.getPrivateKey());
        creds.setPassphrase(template.getPassphrase());
        return creds;
    }

    /**
     * Resolve SSH credentials for a server.
     * Uses manual override if checked, otherwise auto-resolves via SshCredentialResolver.
     */
    private Credentials.SshCredentials resolveCredsForServer(Server server, Credentials.SshCredentials manualCreds) {
        if (overrideSshCheckbox.isSelected() && manualCreds != null) {
            return createServerSshCredentials(manualCreds, server.getPrimaryPublicIp());
        }

        Vault vault = vaultService != null ? vaultService.getCurrentVault() : null;
        if (vault != null) {
            SshCredentialResolver.ResolvedCredentials resolved =
                    SshCredentialResolver.resolve(vault, server);
            if (resolved != null) {
                Credentials.SshCredentials creds = resolved.getCredentials();
                creds.setHost(server.getPrimaryPublicIp());
                return creds;
            }
        }

        // Fallback to manual if available
        if (manualCreds != null) {
            return createServerSshCredentials(manualCreds, server.getPrimaryPublicIp());
        }
        return null;
    }

    // ========== DNS ==========

    private void onDnsProviderChanged() {
        String provider = dnsProviderCombo.getValue();
        if (provider == null) return;

        dnsAccountCombo.getItems().clear();
        dnsDomainCombo.getItems().clear();

        if (vaultService == null) return;
        Vault vault = vaultService.getCurrentVault();
        if (vault == null || vault.getVisibleCredentials() == null) return;

        for (Credentials cred : vault.getVisibleCredentials()) {
            boolean matches = switch (provider) {
                case "Cloudflare" -> cred instanceof Credentials.CloudflareCredentials;
                case "DeSec" -> cred instanceof Credentials.DesecCredentials;
                case "GoDaddy" -> cred instanceof Credentials.GodaddyCredentials;
                case "Namecheap" -> cred instanceof Credentials.NamecheapCredentials;
                default -> false;
            };
            if (matches && cred.getLabel() != null) {
                dnsAccountCombo.getItems().add(cred.getLabel());
            }
        }
    }

    private void onDnsAccountChanged() {
        String provider = dnsProviderCombo.getValue();
        String accountLabel = dnsAccountCombo.getValue();
        if (provider == null || accountLabel == null) return;

        dnsDomainCombo.getItems().clear();

        CompletableFuture.runAsync(() -> {
            try {
                List<String> domains = loadDomainsForAccount(provider, accountLabel);
                Platform.runLater(() -> {
                    dnsDomainCombo.getItems().addAll(domains);
                    if (!domains.isEmpty()) {
                        dnsDomainCombo.setValue(domains.get(0));
                        onDnsDomainSelected();
                    }
                });
            } catch (Exception e) {
                log.error("Error loading domains from {}", provider, e);
            }
        }, ThreadPoolManager.get().ioPool(), ThreadPoolManager.get().ioPool(), ThreadPoolManager.get().ioPool())
    }

    private void onDnsDomainSelected() {
        String selectedDomain = dnsDomainCombo.getValue();
        if (selectedDomain == null || selectedDomain.isEmpty()) return;
        if (useCustomDomainCheckbox == null || !useCustomDomainCheckbox.isSelected()) {
            domainField.setText(selectedDomain);
            domainField.setDisable(true);
        }
    }

    private List<String> loadDomainsForAccount(String provider, String accountLabel) throws Exception {
        List<String> domains = new ArrayList<>();
        if (vaultService == null) return domains;
        var vault = vaultService.getCurrentVault();
        if (vault == null || vault.getVisibleCredentials() == null) return domains;

        for (var cred : vault.getVisibleCredentials()) {
            if (!accountLabel.equals(cred.getLabel())) continue;
            switch (provider) {
                case "Cloudflare" -> {
                    if (cred instanceof Credentials.CloudflareCredentials cfCred) {
                        var cf = new CloudflareDnsService(cfCred.getApiToken(), null, null);
                        domains.addAll(cf.listDomains());
                    }
                }
                case "DeSec" -> {
                    if (cred instanceof Credentials.DesecCredentials desecCred) {
                        var desec = new DesecDnsService(desecCred.getApiToken(), null);
                        domains.addAll(desec.listDomains());
                    }
                }
                case "GoDaddy" -> {
                    if (cred instanceof Credentials.GodaddyCredentials gdCred) {
                        var gd = new GodaddyDnsService(gdCred.getApiKey(), gdCred.getApiSecret(), null);
                        domains.addAll(gd.listDomains());
                    }
                }
                case "Namecheap" -> {
                    if (cred instanceof Credentials.NamecheapCredentials ncCred) {
                        var nc = new NamecheapDnsService(ncCred.getApiUser(), ncCred.getApiKey(),
                                ncCred.getUsername(), ncCred.getClientIp(), null);
                        domains.addAll(nc.listDomains());
                    }
                }
            }
            break;
        }
        return domains;
    }

    private DnsProvider createDnsProvider() {
        String provider = dnsProviderCombo.getValue();
        String accountLabel = dnsAccountCombo.getValue();
        String domain = domainField.getText().trim();
        if (provider == null || accountLabel == null || domain.isEmpty()) return null;
        if (vaultService == null) return null;

        Vault vault = vaultService.getCurrentVault();
        if (vault == null || vault.getVisibleCredentials() == null) return null;

        for (Credentials cred : vault.getVisibleCredentials()) {
            String label = cred.getLabel();
            if (label == null || !label.equals(accountLabel)) continue;
            try {
                return switch (provider) {
                    case "Cloudflare" -> {
                        if (cred instanceof Credentials.CloudflareCredentials cf)
                            yield new CloudflareDnsService(cf);
                        yield null;
                    }
                    case "DeSec" -> {
                        if (cred instanceof Credentials.DesecCredentials desec)
                            yield new DesecDnsService(desec);
                        yield null;
                    }
                    case "GoDaddy" -> {
                        if (cred instanceof Credentials.GodaddyCredentials gd)
                            yield new GodaddyDnsService(gd, domain);
                        yield null;
                    }
                    case "Namecheap" -> {
                        if (cred instanceof Credentials.NamecheapCredentials nc)
                            yield new NamecheapDnsService(nc, domain);
                        yield null;
                    }
                    default -> null;
                };
            } catch (Exception e) {
                log.error("Failed to create DNS provider: {}", e.getMessage());
                return null;
            }
        }
        return null;
    }

    // ========== Confirmation & Execution ==========

    private void confirmAndApply() {
        // Validate inputs
        String domain = domainField.getText().trim();
        if (domain.isEmpty()) {
            showError("Please enter a signing domain.");
            return;
        }

        // Persist last-used values
        prefs.put("dkim.domain", domain);
        prefs.put("dkim.selector", selectorField.getText().trim());

        List<Integer> selectedIndices = new ArrayList<>(serverListView.getSelectionModel().getSelectedIndices());
        if (selectedIndices.isEmpty()) {
            showError("Please select at least one server.");
            return;
        }

        List<Server> selectedServers = new ArrayList<>();
        for (int index : selectedIndices) {
            if (index < servers.size()) selectedServers.add(servers.get(index));
        }
        if (selectedServers.isEmpty()) {
            showError("No valid servers selected.");
            return;
        }

        // Check SSH credentials availability
        Credentials.SshCredentials manualCreds = overrideSshCheckbox.isSelected() ? buildSshCredentials() : null;
        if (overrideSshCheckbox.isSelected() && manualCreds == null) {
            showError("Manual override is enabled but SSH credentials are incomplete.\n" +
                    "Username and password/key are required.");
            return;
        }

        // Verify all servers have credentials
        List<Server> serversWithCreds = new ArrayList<>();
        List<Server> serversWithoutCreds = new ArrayList<>();
        for (Server server : selectedServers) {
            Credentials.SshCredentials creds = resolveCredsForServer(server, manualCreds);
            if (creds != null) serversWithCreds.add(server);
            else serversWithoutCreds.add(server);
        }

        if (serversWithCreds.isEmpty()) {
            showError("None of the selected servers have SSH credentials.\n" +
                    "Configure credentials via SSH Credentials Manager or enable manual override.");
            return;
        }

        // Build confirmation message
        String serverList = serversWithCreds.stream()
                .map(s -> s.getDisplayName() + " (" + s.getPrimaryPublicIp() + ")")
                .collect(Collectors.joining(", "));

        StringBuilder confirmMsg = new StringBuilder();
        confirmMsg.append("This will generate and deploy DKIM keys to ")
                .append(serversWithCreds.size()).append(" server(s).\n\n");
        confirmMsg.append("Servers: ").append(serverList).append("\n");
        confirmMsg.append("Domain: ").append(domain).append("\n");
        confirmMsg.append("Key Size: ").append(keySizeCombo.getValue()).append(" bits\n");
        confirmMsg.append("PMTA Version: ").append(pmtaVersionCombo.getValue()).append("\n");
        if (restartPmtaCheckbox.isSelected()) {
            confirmMsg.append("\nPowerMTA will be RESTARTED on each server.\n");
        }
        if (!serversWithoutCreds.isEmpty()) {
            confirmMsg.append("\nSkipping ").append(serversWithoutCreds.size())
                    .append(" server(s) without credentials: ");
            confirmMsg.append(serversWithoutCreds.stream()
                    .map(Server::getDisplayName).collect(Collectors.joining(", ")));
            confirmMsg.append("\n");
        }
        confirmMsg.append("\nThis operation will run in the background. You can close this dialog and monitor progress in the Operation Center.");

        boolean confirmed = DialogUtils.showDangerConfirmation(
                "Confirm DKIM Configuration",
                "Deploy DKIM keys to " + serversWithCreds.size() + " server(s)?",
                confirmMsg.toString(),
                "Configure DKIM");

        if (!confirmed) return;

        applyConfiguration(serversWithCreds, manualCreds);
    }

    private void applyConfiguration(List<Server> selectedServers, Credentials.SshCredentials manualCreds) {
        String domain = domainField.getText().trim();

        // Show execution panel
        executionPanel.setVisible(true);
        executionPanel.setManaged(true);
        executionPanel.reset();
        executionPanel.show();
        executionPanel.startTimer();
        executionPanel.setTotal(selectedServers.size());
        dnsRecordsArea.clear();

        // Build DKIM config
        DkimService.DkimConfig dkimConfig = new DkimService.DkimConfig();
        dkimConfig.domain = domain;
        dkimConfig.selector = selectorField.getText().trim();
        dkimConfig.useIpBasedSelectors = useIpBasedSelectorsCheckbox.isSelected();
        dkimConfig.selectorPrefix = selectorPrefixField.getText().trim();
        dkimConfig.keySize = keySizeCombo.getValue();
        dkimConfig.pmtaVersion = getPmtaVersionNumber();
        dkimConfig.backupExisting = backupConfigCheckbox.isSelected();
        dkimConfig.restartPmta = restartPmtaCheckbox.isSelected();
        dkimConfig.pmtaConfigPath = pmtaConfigPathField.getText().trim().isEmpty() ?
                null : pmtaConfigPathField.getText().trim();
        dkimConfig.dkimIdentity = dkimIdentityField.getText().trim().isEmpty() ?
                null : dkimIdentityField.getText().trim();

        boolean addToDns = addToDnsCheckbox.isSelected() &&
                dnsProviderCombo.getValue() != null &&
                dnsAccountCombo.getValue() != null;

        // Disable Apply button
        Button applyButton = (Button) getDialogPane().lookupButton(ButtonType.APPLY);
        applyButton.setDisable(true);
        operationRunning.set(true);

        DkimConfigResult result = new DkimConfigResult();
        result.serverResults = Collections.synchronizedList(new ArrayList<>());

        // Submit to OperationManager for background tracking
        // Use CountDownLatch to ensure opHolder is assigned before the task reads it
        java.util.concurrent.CountDownLatch opReady = new java.util.concurrent.CountDownLatch(1);
        Operation[] opHolder = new Operation[1];
        opHolder[0] = OperationManager.getInstance().submit(
                "DKIM Config: " + domain + " (" + selectedServers.size() + " servers)",
                OperationType.DKIM,
                () -> {
                    // Wait for opHolder assignment
                    try { opReady.await(5, java.util.concurrent.TimeUnit.SECONDS); } catch (InterruptedException ignored) {}
                    Operation op = opHolder[0];
                    if (op == null) {
                        log.error("Failed to obtain Operation reference");
                        return;
                    }
                    op.setItemProgress(0, selectedServers.size());

                    List<DkimService.DkimKeyInfo> allKeys = Collections.synchronizedList(new ArrayList<>());
                    StringBuilder dnsRecords = new StringBuilder();
                    int totalServers = selectedServers.size();
                    AtomicInteger completedCount = new AtomicInteger(0);
                    AtomicInteger successCount = new AtomicInteger(0);
                    AtomicInteger failedCount = new AtomicInteger(0);

                    // Phase 1: Test SSH connections in parallel
                    op.logPhase("Phase 1: Testing SSH Connections");
                    appendLog("=== Phase 1: Testing SSH Connections ===");
                    executionPanel.startPhase("SSH Test");

                    Map<Server, Boolean> connectionResults = new ConcurrentHashMap<>();
                    Map<Server, String> connectionErrors = new ConcurrentHashMap<>();
                    Map<Server, Credentials.SshCredentials> serverCredsMap = new ConcurrentHashMap<>();

                    List<CompletableFuture<Void>> connectionTests = selectedServers.stream()
                            .map(server -> CompletableFuture.runAsync(() -> {
                                String serverIp = server.getPrimaryPublicIp();
                                Credentials.SshCredentials serverCreds = resolveCredsForServer(server, manualCreds);

                                if (serverCreds == null) {
                                    connectionResults.put(server, false);
                                    connectionErrors.put(server, "No SSH credentials available");
                                    op.logError(server.getDisplayName() + ": No SSH credentials");
                                    appendLog("  " + server.getDisplayName() + " (" + serverIp + "): No credentials");
                                    return;
                                }

                                try {
                                    var testResult = sshConnectionService.testConnection(serverCreds);
                                    if (testResult.connected) {
                                        connectionResults.put(server, true);
                                        serverCredsMap.put(server, serverCreds);
                                        op.logInfo(server.getDisplayName() + ": Connected");
                                        appendLog("  " + server.getDisplayName() + " (" + serverIp + "): Connected");
                                    } else {
                                        connectionResults.put(server, false);
                                        connectionErrors.put(server, testResult.error);
                                        op.logError(server.getDisplayName() + ": " + testResult.error);
                                        appendLog("  " + server.getDisplayName() + " (" + serverIp + "): Failed - " + testResult.error);
                                    }
                                } catch (Exception e) {
                                    connectionResults.put(server, false);
                                    String friendlyMsg = ErrorSuggestionEngine.friendly(e);
                                    connectionErrors.put(server, friendlyMsg);
                                    op.logError(server.getDisplayName() + ": " + friendlyMsg);
                                    appendLog("  " + server.getDisplayName() + " (" + serverIp + "): Error - " + friendlyMsg);
                                }
                            }, ThreadPoolManager.get().ioPool(), ThreadPoolManager.get().ioPool(), ThreadPoolManager.get().ioPool()).toList();

                    try {
                        CompletableFuture.allOf(connectionTests.toArray(new CompletableFuture[0])).join();
                    } catch (Exception e) {
                        op.logError("Connection test error: " + ErrorSuggestionEngine.friendly(e));
                    }

                    List<Server> connectableServers = selectedServers.stream()
                            .filter(s -> connectionResults.getOrDefault(s, false))
                            .toList();

                    op.logInfo("Reachable: " + connectableServers.size() + "/" + totalServers);
                    appendLog("");
                    appendLog("Reachable: " + connectableServers.size() + "/" + totalServers + " servers");

                    if (connectableServers.isEmpty()) {
                        op.logError("No servers reachable. Aborting.");
                        appendLog("ERROR: No servers reachable. Check SSH credentials and connectivity.");
                        executionPanel.failPhase(0);
                        executionPanel.stopTimer();
                        operationRunning.set(false);
                        Platform.runLater(() -> applyButton.setDisable(false));
                        return;
                    }

                    // Phase 2: Generate shared DKIM key
                    op.logPhase("Phase 2: Generating DKIM Key");
                    appendLog("");
                    appendLog("=== Phase 2: Generating Shared DKIM Key ===");
                    executionPanel.completePhase(0);
                    executionPanel.startPhase("Generate Key");

                    DkimService.DkimKeyInfo sharedKey;
                    try {
                        sharedKey = dkimService.generateDkimKey(domain, dkimConfig.selector, dkimConfig.keySize);
                        op.logSuccess("DKIM key generated: " + sharedKey.selector + "._domainkey." + domain);
                        appendLog("Key generated: " + dkimConfig.keySize + " bits, selector: " + sharedKey.selector);
                        allKeys.add(sharedKey);
                        result.totalKeysGenerated = 1;

                        dnsRecords.append("# SHARED DKIM KEY\n");
                        dnsRecords.append("# Domain: ").append(domain).append("\n");
                        dnsRecords.append("# Selector: ").append(sharedKey.selector).append("\n\n");
                        dnsRecords.append(sharedKey.dnsRecord).append("\n");

                        Platform.runLater(() -> {
                            dnsRecordsArea.setText(dnsRecords.toString());
                            dnsRecordsArea.setVisible(true);
                            dnsRecordsArea.setManaged(true);
                        });

                    } catch (Exception e) {
                        String friendlyMsg = ErrorSuggestionEngine.friendly(e);
                        op.logError("Key generation failed: " + friendlyMsg);
                        appendLog("FAILED: " + friendlyMsg);
                        executionPanel.failPhase(1);
                        executionPanel.stopTimer();
                        operationRunning.set(false);
                        Platform.runLater(() -> applyButton.setDisable(false));
                        return;
                    }

                    // Phase 3: Deploy to all servers in parallel
                    op.logPhase("Phase 3: Deploying to " + connectableServers.size() + " servers");
                    appendLog("");
                    appendLog("=== Phase 3: Deploying to " + connectableServers.size() + " Servers (Parallel) ===");
                    executionPanel.completePhase(1);
                    executionPanel.startPhase("Deploy");

                    final DkimService.DkimKeyInfo finalSharedKey = sharedKey;
                    List<CompletableFuture<Void>> deployFutures = connectableServers.stream()
                            .map(server -> CompletableFuture.runAsync(() -> {
                                String serverName = server.getDisplayName();
                                Credentials.SshCredentials serverCreds = serverCredsMap.get(server);

                                appendLog("[" + serverName + "] Deploying...");

                                DkimService.DkimResult dkimResult = dkimService.deploySharedDkimKey(
                                        serverCreds, server, finalSharedKey, dkimConfig,
                                        new DkimService.DkimProgressCallback() {
                                            @Override
                                            public void onProgress(String message, boolean success) {
                                                appendLog("[" + serverName + "] " + message);
                                            }
                                            @Override
                                            public void onError(String message, Exception e) {
                                                appendLog("[" + serverName + "] ERROR: " + message);
                                                op.logError(serverName + ": " + message);
                                            }
                                            @Override
                                            public void onComplete(DkimService.DkimResult r) {
                                                appendLog("[" + serverName + "] " +
                                                        (r.success ? "SUCCESS" : "FAILED") +
                                                        " - VMTAs: " + r.vmtasConfigured);
                                            }
                                        });

                                result.serverResults.add(dkimResult);
                                synchronized (result) {
                                    result.totalVmtasConfigured += dkimResult.vmtasConfigured;
                                }

                                if (dkimResult.success) {
                                    successCount.incrementAndGet();
                                    op.logSuccess(serverName + ": configured (" + dkimResult.vmtasConfigured + " VMTAs)");

                                    // Save generated key to vault
                                    try {
                                        DkimKeyRecord record = new DkimKeyRecord();
                                        record.setDomain(domain);
                                        record.setSelector(finalSharedKey.selector);
                                        record.setServerId(server.getId());
                                        record.setServerName(serverName);
                                        record.setKeySize(dkimConfig.keySize);
                                        record.setPublicKey(finalSharedKey.publicKeyBase64);
                                        record.setPrivateKeyPath(finalSharedKey.privateKeyPath);
                                        record.setDnsRecord(finalSharedKey.dnsRecord);
                                        record.setStatus("ACTIVE");

                                        Vault vault = vaultService.getCurrentVault();
                                        if (vault != null) {
                                            vault.addDkimKey(record);
                                        }
                                        // Register in DNS Registry
                                        try {
                                            new com.agency.mtacontrol.service.dns.ServerDnsRecordService(vaultService)
                                                .linkDkimKey(server.getId(), serverName, record.getId(),
                                                    finalSharedKey.selector, domain);
                                        } catch (Exception dnsEx) {
                                            log.warn("Failed to register DKIM in DNS registry for {}", serverName, dnsEx);
                                        }
                                    } catch (Exception ex) {
                                        log.warn("Failed to save DKIM key record for {}", serverName, ex);
                                    }
                                } else {
                                    failedCount.incrementAndGet();
                                    op.logError(serverName + ": deployment failed");
                                }

                                int completed = completedCount.incrementAndGet();
                                op.setItemProgress(completed, connectableServers.size());

                                Platform.runLater(() -> {
                                    executionPanel.setSuccess(successCount.get());
                                    executionPanel.setFailed(failedCount.get());
                                    executionPanel.setPending(connectableServers.size() - completed);
                                });
                            }, ThreadPoolManager.get().ioPool(), ThreadPoolManager.get().ioPool(), ThreadPoolManager.get().ioPool()).toList();

                    try {
                        CompletableFuture.allOf(deployFutures.toArray(new CompletableFuture[0])).join();
                    } catch (Exception e) {
                        op.logError("Deployment error: " + ErrorSuggestionEngine.friendly(e));
                    }

                    // Persist all accumulated DKIM key records to vault
                    try { vaultService.saveCurrentVault(); } catch (Exception ex) { log.warn("Vault save failed after DKIM deployment", ex); }

                    // Phase 4: DNS records
                    if (addToDns && !allKeys.isEmpty()) {
                        op.logPhase("Phase 4: Adding DNS Records");
                        appendLog("");
                        appendLog("=== Phase 4: Adding DNS Records ===");
                        executionPanel.completePhase(2);
                        executionPanel.startPhase("DNS Records");

                        DnsProvider dnsProvider = createDnsProvider();
                        if (dnsProvider != null) {
                            DkimService.DnsAdditionResult dnsResult = dkimService.addDkimDnsRecords(
                                    dnsProvider, allKeys,
                                    new DkimService.DkimProgressCallback() {
                                        @Override
                                        public void onProgress(String msg, boolean success) { appendLog(msg); }
                                        @Override
                                        public void onError(String msg, Exception e) { appendLog("DNS ERROR: " + msg); }
                                        @Override
                                        public void onComplete(DkimService.DkimResult r) {}
                                    });

                            result.dnsRecordsAdded = dnsResult.successCount;
                            if (dnsResult.isSuccess()) {
                                op.logSuccess("DNS record added: " + finalSharedKey.selector + "._domainkey." + domain);
                                appendLog("DNS record added successfully!");
                            } else {
                                op.logWarn("DNS record failed. Add manually.");
                                appendLog("DNS record failed. Please add manually.");
                            }
                        }
                    }

                    // Summary
                    appendLog("");
                    appendLog("=== CONFIGURATION COMPLETE ===");
                    appendLog("Servers configured: " + successCount.get() + "/" + connectableServers.size());
                    appendLog("Servers failed: " + failedCount.get());
                    appendLog("Keys generated: " + result.totalKeysGenerated);
                    appendLog("VMTAs configured: " + result.totalVmtasConfigured);

                    if (connectableServers.size() < totalServers) {
                        appendLog("");
                        appendLog("Unreachable servers:");
                        for (Server server : selectedServers) {
                            if (!connectionResults.getOrDefault(server, false)) {
                                String error = connectionErrors.getOrDefault(server, "Unknown");
                                appendLog("  - " + server.getDisplayName() + ": " + error);
                            }
                        }
                    }

                    result.success = result.totalKeysGenerated > 0;
                    result.dnsRecords = dnsRecords.toString();

                    op.logSuccess("Complete: " + successCount.get() + "/" + connectableServers.size() +
                            " servers, " + result.totalVmtasConfigured + " VMTAs");

                    executionPanel.completeAllPhases();
                    executionPanel.stopTimer();
                    executionPanel.logSuccess("Complete! " + successCount.get() + "/" + connectableServers.size() +
                            " servers configured, " + result.totalKeysGenerated + " keys generated");

                    operationRunning.set(false);
                    Platform.runLater(() -> applyButton.setDisable(false));
                });
        opReady.countDown();
    }

    private void appendLog(String message) {
        if (message == null || message.trim().isEmpty()) return;
        String msg = message.trim();
        // Use prefix-based detection to avoid false positives like "Servers failed: 0"
        if (msg.startsWith("ERROR") || msg.startsWith("FATAL") || msg.startsWith("FAILED") ||
                msg.contains("] ERROR:") || msg.contains("] FAILED")) {
            executionPanel.logError(msg);
        } else if (msg.startsWith("===") || msg.startsWith("---")) {
            executionPanel.logPhase(msg.replace("=", "").replace("-", "").trim());
        } else if (msg.contains("Warning") || msg.contains("Skipping") || msg.contains("Unreachable")) {
            executionPanel.logWarning(msg);
        } else if (msg.contains("SUCCESS") || msg.contains("successfully") || msg.contains("Complete!")) {
            executionPanel.logSuccess(msg);
        } else {
            executionPanel.logInfo(msg);
        }
    }

    private int getPmtaVersionNumber() {
        String version = pmtaVersionCombo.getValue();
        return switch (version) {
            case "5.x (Latest)" -> 5;
            case "4.5.x" -> 45;
            case "4.0.x" -> 40;
            case "3.x (Legacy)" -> 3;
            default -> 5;
        };
    }

    private void showError(String message) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.setTitle("Validation Error");
        alert.setHeaderText(null);
        alert.setContentText(message);
        alert.initOwner(getDialogPane().getScene() != null ? getDialogPane().getScene().getWindow() : null);
        alert.showAndWait();
    }

    /**
     * Result of DKIM configuration operation.
     */
    public static class DkimConfigResult {
        public boolean success;
        public int totalKeysGenerated;
        public int totalVmtasConfigured;
        public int dnsRecordsAdded;
        public List<DkimService.DkimResult> serverResults;
        public String dnsRecords;
        public List<String> errors = new ArrayList<>();

        public boolean isSuccess() {
            return success;
        }
    }
}
