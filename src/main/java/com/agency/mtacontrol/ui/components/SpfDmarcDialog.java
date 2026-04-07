package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.model.Credentials;
import com.agency.mtacontrol.model.IpAllocation;
import com.agency.mtacontrol.model.Vault;
import com.agency.mtacontrol.security.VaultService;
import com.agency.mtacontrol.service.ErrorSuggestionEngine;
import com.agency.mtacontrol.service.GroupingUtils;
import com.agency.mtacontrol.service.dns.CloudflareDnsService;
import com.agency.mtacontrol.service.dns.DnsProvider;
import com.agency.mtacontrol.service.dns.SpfDmarcService;
import com.agency.mtacontrol.service.OperationManager;
import com.agency.mtacontrol.service.OperationManager.OperationType;
import com.agency.mtacontrol.service.OperationManager.OperationResult;
import com.agency.mtacontrol.service.OperationManager.OperationStatus;
import com.agency.mtacontrol.util.RandomNameGenerator;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.stage.Modality;
import javafx.util.Duration;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;
import com.agency.mtacontrol.ui.components.execution.ExecutionPanel;
import com.agency.mtacontrol.ui.theme.AppTheme;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;
import java.util.concurrent.CompletableFuture;

/**
 * Professional SPF & DMARC Configuration Dialog with modern UI design.
 *
 * Features:
 * - Modern card-based UI design
 * - DNS provider selection with live connection status
 * - Real-time record preview with syntax highlighting
 * - OperationManager integration for background operations
 * - Progress tracking with detailed logs
 */
public class SpfDmarcDialog extends Dialog<Void> {

    private static final Logger log = LoggerFactory.getLogger(SpfDmarcDialog.class);

    // AWS-style colors
    private static final String COLOR_PRIMARY = AppTheme.PRIMARY;
    private static final String COLOR_SUCCESS = AppTheme.SUCCESS_DARK;
    private static final String COLOR_WARNING = AppTheme.WARNING;
    private static final String COLOR_DANGER = AppTheme.DANGER;
    private static final String COLOR_MUTED = AppTheme.NEUTRAL_DARK;
    private static final String COLOR_CARD_BG = AppTheme.bgPrimary();
    private static final String COLOR_CARD_BORDER = AppTheme.border();

    private final VaultService vaultService;
    private final List<String> publicIps;
    private final SpfDmarcService spfDmarcService;

    // DNS Provider selection
    private ComboBox<String> providerCombo;
    private ComboBox<String> accountCombo;
    private ComboBox<String> domainCombo;
    private Label connectionStatusIcon;
    private Label connectionStatusText;
    private CheckBox wipeExistingRecordsCheckbox;
    private CheckBox addARecordsCheckbox;

    // SPF Configuration
    private CheckBox enableSpfCheckbox;
    private TextField spfHostnameField;
    private CheckBox useRootCheckbox;
    private CheckBox includeACheckbox;
    private CheckBox includeMxCheckbox;
    private ComboBox<String> spfPolicyCombo;
    private Label spfPreviewLabel;

    // DMARC Configuration
    private CheckBox enableDmarcCheckbox;
    private ComboBox<String> dmarcPolicyCombo;
    private TextField ruaEmailField;
    private TextField rufEmailField;
    private Spinner<Integer> dmarcPctSpinner;
    private ComboBox<String> subdomainPolicyCombo;
    private Label dmarcPreviewLabel;

    // Action buttons and progress
    private Button applyButton;
    private Button backgroundButton;
    private Button copyRecordsButton;
    private ExecutionPanel executionPanel;
    private VBox progressSection;
    private VBox scrollContent;

    // Operation tracking
    private OperationManager.Operation currentOperation;
    private boolean isRunning = false;

    // Group mode
    private List<IpAllocation> ipAllocations;
    private CheckBox groupModeCheck;
    private CheckBox groupWipeCheck;
    private VBox singleModeContainer;
    private VBox groupsContainer;

    // Group persistence
    private static final ObjectMapper JSON = new ObjectMapper();
    private final PauseTransition autoSaveDebounce = new PauseTransition(Duration.millis(400));

    public SpfDmarcDialog(VaultService vaultService, List<String> publicIps) {
        this.vaultService = vaultService;
        this.publicIps = publicIps != null ? publicIps : new ArrayList<>();
        this.spfDmarcService = new SpfDmarcService();

        setTitle("SPF & DMARC Configuration");
        initModality(Modality.NONE);  // Non-modal for parallel operations
        setResizable(true);

        // Build modern UI
        DialogPane dialogPane = getDialogPane();
        dialogPane.setContent(buildContent());
        dialogPane.getButtonTypes().add(ButtonType.CLOSE);
        dialogPane.setPrefWidth(850);
        dialogPane.setPrefHeight(780);

        // Style dialog
        dialogPane.setStyle("-fx-background-color: " + AppTheme.surface() + ";");

        // Auto-save debounce wiring
        autoSaveDebounce.setOnFinished(e -> saveGroupsToVault());

        // Auto-populate SPF hostname with fresh name if empty or already used
        if (spfHostnameField != null) {
            String current = spfHostnameField.getText();
            if (current == null || current.isBlank() || RandomNameGenerator.getInstance().isUsed(current)) {
                spfHostnameField.setText(RandomNameGenerator.getInstance().generate("SPF"));
            }
        }

        // Initial state
        updatePreview();
    }

    private javafx.scene.layout.BorderPane buildContent() {
        // Use BorderPane: Top=header, Center=scroll, Bottom=action bar (always visible)
        javafx.scene.layout.BorderPane root = new javafx.scene.layout.BorderPane();
        root.setStyle("-fx-background-color: " + AppTheme.surface() + ";");

        // TOP: Header with gradient
        root.setTop(buildHeader());

        // CENTER: Scrollable content area
        ScrollPane scrollPane = new ScrollPane();
        scrollPane.setFitToWidth(true);
        scrollPane.setStyle("-fx-background-color: transparent; -fx-background: transparent;");

        scrollContent = new VBox(16);
        scrollContent.setPadding(new Insets(20));
        scrollContent.setStyle("-fx-background-color: " + AppTheme.surface() + ";");

        // Group mode toggle
        groupModeCheck = new CheckBox("Use Groups \u2014 split IPs into separate SPF/DMARC configurations");
        groupModeCheck.setStyle("-fx-font-size: " + (int)AppTheme.FONT_BASE + "px; -fx-font-weight: 600; -fx-text-fill: " + AppTheme.textPrimary() + ";");

        // Single mode container (existing cards)
        singleModeContainer = new VBox(16);
        singleModeContainer.getChildren().addAll(
                buildProviderCard(),
                buildSpfCard(),
                buildDmarcCard(),
                buildIpListCard()
        );

        // Group mode container
        groupsContainer = new VBox(16);
        groupsContainer.setVisible(false);
        groupsContainer.setManaged(false);

        // Toolbar for group management
        HBox groupToolbar = new HBox(8);
        groupToolbar.setAlignment(Pos.CENTER_LEFT);
        groupToolbar.setPadding(new Insets(4, 0, 4, 0));

        Button autoGroupBtn = new Button("Auto-Group");
        FontIcon autoGroupIcon = new FontIcon(FontAwesomeSolid.MAGIC);
        autoGroupIcon.setIconSize(14);
        autoGroupIcon.setIconColor(Color.WHITE);
        autoGroupBtn.setGraphic(autoGroupIcon);
        autoGroupBtn.setStyle(AppTheme.buttonStyle(AppTheme.PRIMARY, "white"));
        autoGroupBtn.setOnAction(e -> autoGroupSpf());

        Button addGroupBtn = new Button("+ Add Group");
        FontIcon addGroupIcon = new FontIcon(FontAwesomeSolid.PLUS);
        addGroupIcon.setIconSize(14);
        addGroupIcon.setIconColor(Color.WHITE);
        addGroupBtn.setGraphic(addGroupIcon);
        addGroupBtn.setStyle(AppTheme.buttonStyle(AppTheme.SUCCESS, "white"));
        addGroupBtn.setOnAction(e -> { addSpfGroup(); scheduleAutoSave(); });

        Region toolbarSpacer = new Region();
        HBox.setHgrow(toolbarSpacer, Priority.ALWAYS);

        groupWipeCheck = new CheckBox("Wipe existing records before apply");
        groupWipeCheck.setStyle("-fx-font-size: " + (int)AppTheme.FONT_SM + "px; -fx-text-fill: " + AppTheme.DANGER + "; -fx-font-weight: 600;");
        groupWipeCheck.setTooltip(new Tooltip("Delete ALL existing A and TXT records on each domain before applying new SPF/DMARC records"));

        groupToolbar.getChildren().addAll(autoGroupBtn, addGroupBtn, toolbarSpacer, groupWipeCheck);
        groupsContainer.getChildren().add(groupToolbar);

        // Toggle visibility + auto-load saved groups
        groupModeCheck.selectedProperty().addListener((obs, old, val) -> {
            singleModeContainer.setVisible(!val);
            singleModeContainer.setManaged(!val);
            groupsContainer.setVisible(val);
            groupsContainer.setManaged(val);
            if (val) loadGroupsFromVault();
        });

        scrollContent.getChildren().addAll(groupModeCheck, singleModeContainer, groupsContainer);

        // Progress Section (inside scroll — grows with log output)
        progressSection = buildProgressSection();
        progressSection.setVisible(false);
        progressSection.setManaged(false);
        scrollContent.getChildren().add(progressSection);

        scrollPane.setContent(scrollContent);
        root.setCenter(scrollPane);

        // BOTTOM: Action Bar — PINNED via BorderPane.setBottom(), always visible
        HBox actionBar = buildActionBar();
        actionBar.setPadding(new Insets(12, 20, 12, 20));
        actionBar.setStyle(actionBar.getStyle() + "; -fx-background-color: " + AppTheme.bgSecondary() +
                "; -fx-border-color: " + AppTheme.border() + "; -fx-border-width: 1 0 0 0;");
        root.setBottom(actionBar);

        return root;
    }

    private HBox buildHeader() {
        HBox header = new HBox(12);
        header.setAlignment(Pos.CENTER_LEFT);
        header.setPadding(new Insets(20, 24, 20, 24));
        header.setStyle("-fx-background-color: " + AppTheme.bgSecondary() + "; -fx-border-color: " + AppTheme.border() + "; -fx-border-width: 0 0 1 0; -fx-background-radius: 12 12 0 0;");

        FontIcon icon = new FontIcon(FontAwesomeSolid.SHIELD_ALT);
        icon.setIconSize(28);
        icon.setIconColor(Color.web(AppTheme.PRIMARY));

        VBox titleBox = new VBox(2);
        Label title = new Label("SPF & DMARC Configuration");
        title.setStyle("-fx-font-size: " + (int)AppTheme.FONT_XL + "px; -fx-font-weight: 600; -fx-text-fill: " + AppTheme.textPrimary() + ";");

        Label subtitle = new Label("Configure email authentication records for " + publicIps.size() + " IP address(es)");
        subtitle.setStyle("-fx-font-size: " + (int)AppTheme.FONT_SM + "px; -fx-text-fill: " + AppTheme.textSecondary() + ";");

        titleBox.getChildren().addAll(title, subtitle);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        // IP count badge
        Label ipBadge = new Label(publicIps.size() + " IPs");
        ipBadge.setStyle("-fx-background-color: " + COLOR_PRIMARY + "; -fx-text-fill: white; " +
                "-fx-padding: 4 12; -fx-background-radius: 12; -fx-font-size: " + (int)AppTheme.FONT_SM + "px; -fx-font-weight: bold;");

        header.getChildren().addAll(icon, titleBox, spacer, ipBadge);
        return header;
    }

    private VBox buildProviderCard() {
        VBox card = createCard("DNS Provider", FontAwesomeSolid.CLOUD);

        GridPane grid = new GridPane();
        grid.setHgap(16);
        grid.setVgap(12);

        // Row 0: Provider selection
        Label providerLabel = new Label("Provider");
        providerLabel.setStyle("-fx-font-weight: bold; -fx-text-fill: " + COLOR_MUTED + ";");
        grid.add(providerLabel, 0, 0);

        providerCombo = new ComboBox<>(FXCollections.observableArrayList("Cloudflare", "GoDaddy", "Namecheap", "DeSec"));
        providerCombo.setPromptText("Select DNS provider");
        providerCombo.setPrefWidth(180);
        providerCombo.setOnAction(e -> onProviderChanged());
        styleComboBox(providerCombo);
        grid.add(providerCombo, 1, 0);

        // Row 0: Account selection
        Label accountLabel = new Label("Account");
        accountLabel.setStyle("-fx-font-weight: bold; -fx-text-fill: " + COLOR_MUTED + ";");
        grid.add(accountLabel, 2, 0);

        accountCombo = new ComboBox<>();
        accountCombo.setPromptText("Select account");
        accountCombo.setPrefWidth(200);
        accountCombo.setOnAction(e -> onAccountChanged());
        styleComboBox(accountCombo);
        grid.add(accountCombo, 3, 0);

        // Row 1: Domain selection
        Label domainLabel = new Label("Domain");
        domainLabel.setStyle("-fx-font-weight: bold; -fx-text-fill: " + COLOR_MUTED + ";");
        grid.add(domainLabel, 0, 1);

        domainCombo = new ComboBox<>();
        domainCombo.setPromptText("Select domain");
        domainCombo.setPrefWidth(180);
        domainCombo.setOnAction(e -> updatePreview());
        styleComboBox(domainCombo);
        grid.add(domainCombo, 1, 1);

        // Connection status
        HBox statusBox = new HBox(6);
        statusBox.setAlignment(Pos.CENTER_LEFT);
        connectionStatusIcon = new Label();
        connectionStatusText = new Label("Select a provider to begin");
        connectionStatusText.setStyle("-fx-text-fill: " + COLOR_MUTED + "; -fx-font-size: " + (int)AppTheme.FONT_SM + "px;");
        statusBox.getChildren().addAll(connectionStatusIcon, connectionStatusText);
        grid.add(statusBox, 2, 1, 2, 1);

        // DNS provider options (shown for providers that support these features)
        VBox providerOptions = new VBox(8);
        providerOptions.setPadding(new Insets(12, 0, 0, 0));

        addARecordsCheckbox = new CheckBox("Add A records for all IPs with SPF hostname");
        addARecordsCheckbox.setSelected(true);
        styleCheckBox(addARecordsCheckbox, COLOR_SUCCESS);

        wipeExistingRecordsCheckbox = new CheckBox("Wipe existing A and TXT records before adding new ones");
        wipeExistingRecordsCheckbox.setSelected(false);
        wipeExistingRecordsCheckbox.setTooltip(new Tooltip("⚡ Uses parallel deletion for faster execution"));
        styleCheckBox(wipeExistingRecordsCheckbox, COLOR_DANGER);

        providerOptions.getChildren().addAll(addARecordsCheckbox, wipeExistingRecordsCheckbox);
        providerOptions.setVisible(false);
        providerOptions.setManaged(false);

        VBox cardContent = (VBox) card.getChildren().get(1);
        cardContent.getChildren().addAll(grid, providerOptions);

        return card;
    }

    private VBox buildSpfCard() {
        VBox card = createCard("SPF Record", FontAwesomeSolid.ENVELOPE);

        // Enable checkbox
        enableSpfCheckbox = new CheckBox("Enable SPF Record");
        enableSpfCheckbox.setSelected(true);
        enableSpfCheckbox.setStyle("-fx-font-size: " + (int)AppTheme.FONT_BASE + "px; -fx-font-weight: 600; -fx-text-fill: " + AppTheme.textPrimary() + ";");
        enableSpfCheckbox.setOnAction(e -> updatePreview());

        GridPane grid = new GridPane();
        grid.setHgap(16);
        grid.setVgap(12);
        grid.setPadding(new Insets(12, 0, 0, 0));

        // Hostname configuration
        Label hostnameLabel = new Label("Record Name");
        hostnameLabel.setStyle("-fx-font-weight: bold; -fx-text-fill: " + COLOR_MUTED + ";");
        grid.add(hostnameLabel, 0, 0);

        HBox hostnameBox = new HBox(8);
        hostnameBox.setAlignment(Pos.CENTER_LEFT);
        spfHostnameField = new TextField();
        spfHostnameField.setPromptText("mail, smtp, {random} or leave empty");
        spfHostnameField.setPrefWidth(180);
        styleTextField(spfHostnameField);
        com.agency.mtacontrol.util.DnsShortcodeProcessor.attach(spfHostnameField, "SPF");
        spfHostnameField.textProperty().addListener((obs, oldVal, newVal) -> {
            if (newVal != null && !newVal.isEmpty()) {
                useRootCheckbox.setSelected(false);
            }
            updatePreview();
        });

        useRootCheckbox = new CheckBox("Use @ (root)");
        useRootCheckbox.setStyle("-fx-font-size: " + (int)AppTheme.FONT_MD + "px; -fx-text-fill: " + AppTheme.textPrimary() + ";");
        useRootCheckbox.setSelected(true);
        useRootCheckbox.setOnAction(e -> {
            if (useRootCheckbox.isSelected()) spfHostnameField.setText("");
            updatePreview();
        });

        // Random generate button
        Button randomHostnameBtn = new Button("Random");
        FontIcon randomIcon = new FontIcon(FontAwesomeSolid.DICE);
        randomIcon.setIconSize(12);
        randomIcon.setIconColor(Color.WHITE);
        randomHostnameBtn.setGraphic(randomIcon);
        randomHostnameBtn.setStyle("-fx-background-color: " + COLOR_SUCCESS + "; -fx-text-fill: white; " +
                "-fx-font-size: " + (int)AppTheme.FONT_XS + "px; -fx-font-weight: 600; -fx-padding: 5 10; " +
                "-fx-background-radius: 4; -fx-cursor: hand;");
        randomHostnameBtn.setTooltip(new Tooltip("Generate random hostname"));
        randomHostnameBtn.setOnAction(e -> {
            com.agency.mtacontrol.util.DnsShortcodeProcessor.generateIntoField(spfHostnameField, "SPF");
            useRootCheckbox.setSelected(false);
        });

        // Regenerate button
        Button regenerateBtn = new Button();
        FontIcon refreshIcon = new FontIcon(FontAwesomeSolid.SYNC_ALT);
        refreshIcon.setIconSize(11);
        refreshIcon.setIconColor(Color.web(COLOR_PRIMARY));
        regenerateBtn.setGraphic(refreshIcon);
        regenerateBtn.setStyle("-fx-background-color: transparent; -fx-border-color: " + COLOR_PRIMARY + "; " +
                "-fx-border-radius: 4; -fx-background-radius: 4; -fx-padding: 4 6; -fx-cursor: hand;");
        regenerateBtn.setTooltip(new Tooltip("Generate new random name"));
        regenerateBtn.setOnAction(e -> {
            com.agency.mtacontrol.util.DnsShortcodeProcessor.generateIntoField(spfHostnameField, "SPF");
            useRootCheckbox.setSelected(false);
        });

        hostnameBox.getChildren().addAll(spfHostnameField, randomHostnameBtn, regenerateBtn, useRootCheckbox);
        grid.add(hostnameBox, 1, 0, 3, 1);

        // Options row
        Label optionsLabel = new Label("Include");
        optionsLabel.setStyle("-fx-font-weight: bold; -fx-text-fill: " + COLOR_MUTED + ";");
        grid.add(optionsLabel, 0, 1);

        HBox optionsBox = new HBox(20);
        optionsBox.setAlignment(Pos.CENTER_LEFT);

        includeACheckbox = new CheckBox("a (domain A record)");
        includeACheckbox.setStyle("-fx-font-size: " + (int)AppTheme.FONT_MD + "px; -fx-text-fill: " + AppTheme.textPrimary() + ";");
        includeACheckbox.setOnAction(e -> updatePreview());

        includeMxCheckbox = new CheckBox("mx (MX servers)");
        includeMxCheckbox.setStyle("-fx-font-size: " + (int)AppTheme.FONT_MD + "px; -fx-text-fill: " + AppTheme.textPrimary() + ";");
        includeMxCheckbox.setOnAction(e -> updatePreview());

        optionsBox.getChildren().addAll(includeACheckbox, includeMxCheckbox);
        grid.add(optionsBox, 1, 1, 2, 1);

        // Policy
        Label policyLabel = new Label("Policy");
        policyLabel.setStyle("-fx-font-weight: bold; -fx-text-fill: " + COLOR_MUTED + ";");
        grid.add(policyLabel, 0, 2);

        spfPolicyCombo = new ComboBox<>(FXCollections.observableArrayList(
                "-all (Fail - Strict)",
                "~all (SoftFail - Recommended)",
                "?all (Neutral)"
        ));
        spfPolicyCombo.setValue("~all (SoftFail - Recommended)");
        spfPolicyCombo.setPrefWidth(220);
        spfPolicyCombo.setOnAction(e -> updatePreview());
        styleComboBox(spfPolicyCombo);
        grid.add(spfPolicyCombo, 1, 2);

        // Preview
        VBox previewBox = new VBox(6);
        previewBox.setPadding(new Insets(12, 0, 0, 0));

        Label previewTitle = new Label("Record Preview");
        previewTitle.setStyle("-fx-font-weight: bold; -fx-text-fill: " + COLOR_MUTED + "; -fx-font-size: " + (int)AppTheme.FONT_XS + "px;");

        spfPreviewLabel = new Label();
        spfPreviewLabel.setWrapText(true);
        spfPreviewLabel.setStyle("-fx-background-color: " + AppTheme.DARK_BG + "; -fx-text-fill: " + AppTheme.DARK_PRIMARY + "; -fx-padding: 10; " +
                "-fx-background-radius: 4; -fx-font-family: 'Consolas', 'SF Mono', 'DejaVu Sans Mono', 'Liberation Mono', monospace; -fx-font-size: " + (int)AppTheme.FONT_SM + "px;");
        spfPreviewLabel.setMaxWidth(Double.MAX_VALUE);

        previewBox.getChildren().addAll(previewTitle, spfPreviewLabel);

        VBox cardContent = (VBox) card.getChildren().get(1);
        cardContent.getChildren().addAll(enableSpfCheckbox, grid, previewBox);

        return card;
    }

    private VBox buildDmarcCard() {
        VBox card = createCard("DMARC Record", FontAwesomeSolid.CHECK_DOUBLE);

        // Enable checkbox
        enableDmarcCheckbox = new CheckBox("Enable DMARC Record");
        enableDmarcCheckbox.setSelected(true);
        enableDmarcCheckbox.setStyle("-fx-font-size: " + (int)AppTheme.FONT_BASE + "px; -fx-font-weight: 600; -fx-text-fill: " + AppTheme.textPrimary() + ";");
        enableDmarcCheckbox.setOnAction(e -> updatePreview());

        GridPane grid = new GridPane();
        grid.setHgap(16);
        grid.setVgap(12);
        grid.setPadding(new Insets(12, 0, 0, 0));

        // Policy row
        Label policyLabel = new Label("Policy");
        policyLabel.setStyle("-fx-font-weight: bold; -fx-text-fill: " + COLOR_MUTED + ";");
        grid.add(policyLabel, 0, 0);

        dmarcPolicyCombo = new ComboBox<>(FXCollections.observableArrayList(
                "reject (Strict)",
                "quarantine (Medium)",
                "none (Monitor)"
        ));
        dmarcPolicyCombo.setValue("reject (Strict)");
        dmarcPolicyCombo.setPrefWidth(180);
        dmarcPolicyCombo.setOnAction(e -> updatePreview());
        styleComboBox(dmarcPolicyCombo);
        grid.add(dmarcPolicyCombo, 1, 0);

        Label pctLabel = new Label("Apply %");
        pctLabel.setStyle("-fx-font-weight: bold; -fx-text-fill: " + COLOR_MUTED + ";");
        grid.add(pctLabel, 2, 0);

        dmarcPctSpinner = new Spinner<>(0, 100, 100, 10);
        dmarcPctSpinner.setPrefWidth(80);
        dmarcPctSpinner.valueProperty().addListener((obs, oldVal, newVal) -> updatePreview());
        grid.add(dmarcPctSpinner, 3, 0);

        // Subdomain policy
        Label subLabel = new Label("Subdomain");
        subLabel.setStyle("-fx-font-weight: bold; -fx-text-fill: " + COLOR_MUTED + ";");
        grid.add(subLabel, 0, 1);

        subdomainPolicyCombo = new ComboBox<>(FXCollections.observableArrayList(
                "(inherit)", "reject", "quarantine", "none"
        ));
        subdomainPolicyCombo.setValue("(inherit)");
        subdomainPolicyCombo.setPrefWidth(180);
        subdomainPolicyCombo.setOnAction(e -> updatePreview());
        styleComboBox(subdomainPolicyCombo);
        grid.add(subdomainPolicyCombo, 1, 1);

        // Reports row
        Label ruaLabel = new Label("Aggregate Reports");
        ruaLabel.setStyle("-fx-font-weight: bold; -fx-text-fill: " + COLOR_MUTED + ";");
        grid.add(ruaLabel, 0, 2);

        ruaEmailField = new TextField();
        ruaEmailField.setPromptText("dmarc-reports@domain.com");
        ruaEmailField.setPrefWidth(250);
        ruaEmailField.textProperty().addListener((obs, oldVal, newVal) -> updatePreview());
        styleTextField(ruaEmailField);
        grid.add(ruaEmailField, 1, 2, 2, 1);

        Label rufLabel = new Label("Forensic Reports");
        rufLabel.setStyle("-fx-font-weight: bold; -fx-text-fill: " + COLOR_MUTED + ";");
        grid.add(rufLabel, 0, 3);

        rufEmailField = new TextField();
        rufEmailField.setPromptText("(optional)");
        rufEmailField.setPrefWidth(250);
        rufEmailField.textProperty().addListener((obs, oldVal, newVal) -> updatePreview());
        styleTextField(rufEmailField);
        grid.add(rufEmailField, 1, 3, 2, 1);

        // Preview
        VBox previewBox = new VBox(6);
        previewBox.setPadding(new Insets(12, 0, 0, 0));

        Label previewTitle = new Label("Record Preview (_dmarc TXT record)");
        previewTitle.setStyle("-fx-font-weight: bold; -fx-text-fill: " + COLOR_MUTED + "; -fx-font-size: " + (int)AppTheme.FONT_XS + "px;");

        dmarcPreviewLabel = new Label();
        dmarcPreviewLabel.setWrapText(true);
        dmarcPreviewLabel.setStyle("-fx-background-color: " + AppTheme.DARK_BG + "; -fx-text-fill: " + AppTheme.DARK_WARNING + "; -fx-padding: 10; " +
                "-fx-background-radius: 4; -fx-font-family: 'Consolas', 'SF Mono', 'DejaVu Sans Mono', 'Liberation Mono', monospace; -fx-font-size: " + (int)AppTheme.FONT_SM + "px;");
        dmarcPreviewLabel.setMaxWidth(Double.MAX_VALUE);

        previewBox.getChildren().addAll(previewTitle, dmarcPreviewLabel);

        VBox cardContent = (VBox) card.getChildren().get(1);
        cardContent.getChildren().addAll(enableDmarcCheckbox, grid, previewBox);

        return card;
    }

    private VBox buildIpListCard() {
        VBox card = createCard("IP Addresses (" + publicIps.size() + ")", FontAwesomeSolid.NETWORK_WIRED);

        // IP grid display
        FlowPane ipFlow = new FlowPane(8, 8);
        ipFlow.setPadding(new Insets(8, 0, 0, 0));

        for (String ip : publicIps) {
            Label ipBadge = new Label(ip);
            ipBadge.setStyle("-fx-background-color: " + AppTheme.BG_TERTIARY + "; -fx-text-fill: " + AppTheme.textPrimary() + "; " +
                    "-fx-padding: 4 8; -fx-background-radius: 4; -fx-font-family: monospace; -fx-font-size: " + (int)AppTheme.FONT_XS + "px;");
            ipFlow.getChildren().add(ipBadge);
        }

        if (publicIps.isEmpty()) {
            Label noIps = new Label("No IP addresses selected");
            noIps.setStyle("-fx-text-fill: " + COLOR_WARNING + ";");
            ipFlow.getChildren().add(noIps);
        }

        VBox cardContent = (VBox) card.getChildren().get(1);
        cardContent.getChildren().add(ipFlow);

        return card;
    }

    private HBox buildActionBar() {
        HBox actionBar = new HBox(12);
        actionBar.setAlignment(Pos.CENTER_RIGHT);
        actionBar.setPadding(new Insets(16, 0, 0, 0));

        // Copy Records button
        copyRecordsButton = new Button("Copy Records");
        FontIcon copyIcon = new FontIcon(FontAwesomeSolid.COPY);
        copyIcon.setIconSize(14);
        copyIcon.setIconColor(Color.web(AppTheme.textSecondary()));
        copyRecordsButton.setGraphic(copyIcon);
        copyRecordsButton.setStyle(AppTheme.buttonOutlineStyle(AppTheme.PRIMARY, AppTheme.PRIMARY));
        copyRecordsButton.setOnAction(e -> copyRecordsToClipboard());

        // Background button (only enabled during execution)
        backgroundButton = new Button("Move to Background");
        FontIcon bgIcon = new FontIcon(FontAwesomeSolid.WINDOW_MINIMIZE);
        bgIcon.setIconSize(14);
        bgIcon.setIconColor(Color.WHITE);
        backgroundButton.setGraphic(bgIcon);
        backgroundButton.setStyle("-fx-background-color: " + COLOR_MUTED + "; -fx-text-fill: white; " +
                "-fx-padding: 10 20; -fx-background-radius: 4; -fx-font-weight: bold;");
        backgroundButton.setDisable(true);
        backgroundButton.setOnAction(e -> handleRunInBackground());
        backgroundButton.setTooltip(new Tooltip("Minimize dialog and continue operation in background"));

        // Apply button
        applyButton = new Button("Apply Records");
        FontIcon applyIcon = new FontIcon(FontAwesomeSolid.CHECK);
        applyIcon.setIconSize(14);
        applyIcon.setIconColor(Color.WHITE);
        applyButton.setGraphic(applyIcon);
        applyButton.setStyle("-fx-background-color: " + COLOR_SUCCESS + "; -fx-text-fill: white; " +
                "-fx-padding: 10 24; -fx-background-radius: 4; -fx-font-weight: bold; -fx-font-size: " + (int)AppTheme.FONT_MD + "px;");
        applyButton.setOnAction(e -> applyRecordsAsync());

        // Regenerate All Names button
        Button regenAllBtn = new Button("Regenerate All Names");
        FontIcon regenIcon = new FontIcon(FontAwesomeSolid.SYNC_ALT);
        regenIcon.setIconSize(12);
        regenIcon.setIconColor(Color.WHITE);
        regenAllBtn.setGraphic(regenIcon);
        regenAllBtn.setStyle("-fx-background-color: " + AppTheme.ACCENT + "; -fx-text-fill: white; " +
                "-fx-padding: 10 18; -fx-background-radius: 4; -fx-font-weight: bold;");
        regenAllBtn.setTooltip(new Tooltip("Generate fresh unique names for ALL SPF subdomains"));
        regenAllBtn.setOnAction(e -> regenerateAllSpfNames());

        Region actionSpacer = new Region();
        HBox.setHgrow(actionSpacer, Priority.ALWAYS);

        actionBar.setAlignment(Pos.CENTER_LEFT);
        actionBar.getChildren().addAll(regenAllBtn, actionSpacer, copyRecordsButton, backgroundButton, applyButton);
        return actionBar;
    }

    private VBox buildProgressSection() {
        VBox section = new VBox(12);
        section.setPadding(new Insets(16, 0, 0, 0));

        executionPanel = new ExecutionPanel("Wipe", "A Records", "SPF TXT", "DMARC TXT");
        VBox.setVgrow(executionPanel, Priority.ALWAYS);

        section.getChildren().add(executionPanel);
        return section;
    }

    // Helper methods for creating styled components

    private VBox createCard(String title, FontAwesomeSolid iconCode) {
        VBox card = new VBox(0);
        card.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-border-color: " + COLOR_CARD_BORDER + "; " +
                "-fx-border-radius: 6; -fx-background-radius: 6;");

        // Card header
        HBox header = new HBox(8);
        header.setAlignment(Pos.CENTER_LEFT);
        header.setPadding(new Insets(12, 16, 12, 16));
        header.setStyle("-fx-background-color: " + COLOR_CARD_BG + "; -fx-background-radius: 6 6 0 0; " +
                "-fx-border-color: " + COLOR_CARD_BORDER + "; -fx-border-width: 0 0 1 0;");

        FontIcon icon = new FontIcon(iconCode);
        icon.setIconSize(16);
        icon.setIconColor(Color.web(COLOR_PRIMARY));

        Label titleLabel = new Label(title);
        titleLabel.setStyle("-fx-font-size: " + (int)AppTheme.FONT_BASE + "px; -fx-font-weight: bold; -fx-text-fill: " + AppTheme.BG_DARK + ";");

        header.getChildren().addAll(icon, titleLabel);

        // Card content
        VBox content = new VBox(8);
        content.setPadding(new Insets(16));

        card.getChildren().addAll(header, content);
        return card;
    }

    private void styleComboBox(ComboBox<?> combo) {
        combo.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-border-color: " + COLOR_CARD_BORDER + "; " +
                "-fx-border-radius: 4; -fx-background-radius: 4;");
    }

    private void styleTextField(TextField field) {
        field.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-border-color: " + COLOR_CARD_BORDER + "; " +
                "-fx-border-radius: 4; -fx-background-radius: 4;");
    }

    private void styleCheckBox(CheckBox cb, String color) {
        cb.setStyle("-fx-font-size: " + (int)AppTheme.FONT_MD + "px; -fx-text-fill: " + color + ";");
    }

    // Event handlers

    private void onProviderChanged() {
        String provider = providerCombo.getValue();
        if (provider == null) return;

        accountCombo.getItems().clear();
        domainCombo.getItems().clear();
        updateConnectionStatus("pending", "Select an account");

        // Show/hide provider options (Cloudflare and DeSec support wipe)
        boolean supportsWipe = provider != null && !provider.isEmpty();
        boolean supportsARecords = provider != null && !provider.isEmpty();

        VBox providerCard = (VBox) providerCombo.getParent().getParent().getParent();
        VBox cardContent = (VBox) providerCard.getChildren().get(1);
        if (cardContent.getChildren().size() > 1) {
            VBox providerOptions = (VBox) cardContent.getChildren().get(1);
            providerOptions.setVisible(supportsWipe);
            providerOptions.setManaged(supportsWipe);
        }

        // Configure checkboxes based on provider
        addARecordsCheckbox.setVisible(supportsARecords);
        addARecordsCheckbox.setManaged(supportsARecords);

        if (!supportsWipe) {
            wipeExistingRecordsCheckbox.setSelected(false);
        }
        if (!supportsARecords) {
            addARecordsCheckbox.setSelected(false);
        } else {
            addARecordsCheckbox.setSelected(true);
        }

        if (vaultService == null) return;

        Vault vault = vaultService.getCurrentVault();
        if (vault == null || vault.getVisibleCredentials() == null) return;

        for (Credentials cred : vault.getVisibleCredentials()) {
            boolean matches = switch (provider) {
                case "Cloudflare" -> cred instanceof Credentials.CloudflareCredentials;
                case "GoDaddy" -> cred instanceof Credentials.GodaddyCredentials;
                case "Namecheap" -> cred instanceof Credentials.NamecheapCredentials;
                case "DeSec" -> cred instanceof Credentials.DesecCredentials;
                default -> false;
            };

            if (matches && cred.getLabel() != null) {
                accountCombo.getItems().add(cred.getLabel());
            }
        }

        if (accountCombo.getItems().isEmpty()) {
            updateConnectionStatus("error", "No " + provider + " accounts configured");
        }
    }

    private void onAccountChanged() {
        String provider = providerCombo.getValue();
        String accountLabel = accountCombo.getValue();

        if (provider == null || accountLabel == null) return;

        domainCombo.getItems().clear();
        updateConnectionStatus("loading", "Loading domains...");

        CompletableFuture.runAsync(() -> {
            try {
                List<String> domains = loadDomainsForAccount(provider, accountLabel);
                Platform.runLater(() -> {
                    domainCombo.getItems().addAll(domains);
                    if (!domains.isEmpty()) {
                        domainCombo.setValue(domains.get(0));
                        updateConnectionStatus("success", "Connected - " + domains.size() + " domain(s)");
                    } else {
                        updateConnectionStatus("warning", "No domains found");
                    }
                });
            } catch (Exception e) {
                String friendlyMsg = ErrorSuggestionEngine.friendly(e);
                Platform.runLater(() -> updateConnectionStatus("error", "Error: " + friendlyMsg));
            }
        });
    }

    private void updateConnectionStatus(String type, String message) {
        FontIcon icon = new FontIcon();
        icon.setIconSize(12);

        switch (type) {
            case "success" -> {
                icon.setIconCode(FontAwesomeSolid.CHECK_CIRCLE);
                icon.setIconColor(Color.web(COLOR_SUCCESS));
                connectionStatusText.setStyle("-fx-text-fill: " + COLOR_SUCCESS + "; -fx-font-size: " + (int)AppTheme.FONT_SM + "px;");
            }
            case "error" -> {
                icon.setIconCode(FontAwesomeSolid.TIMES_CIRCLE);
                icon.setIconColor(Color.web(COLOR_DANGER));
                connectionStatusText.setStyle("-fx-text-fill: " + COLOR_DANGER + "; -fx-font-size: " + (int)AppTheme.FONT_SM + "px;");
            }
            case "warning" -> {
                icon.setIconCode(FontAwesomeSolid.EXCLAMATION_TRIANGLE);
                icon.setIconColor(Color.web(COLOR_WARNING));
                connectionStatusText.setStyle("-fx-text-fill: " + COLOR_WARNING + "; -fx-font-size: " + (int)AppTheme.FONT_SM + "px;");
            }
            case "loading" -> {
                icon.setIconCode(FontAwesomeSolid.SPINNER);
                icon.setIconColor(Color.web(COLOR_PRIMARY));
                connectionStatusText.setStyle("-fx-text-fill: " + COLOR_PRIMARY + "; -fx-font-size: " + (int)AppTheme.FONT_SM + "px;");
            }
            default -> {
                icon.setIconCode(FontAwesomeSolid.INFO_CIRCLE);
                icon.setIconColor(Color.web(COLOR_MUTED));
                connectionStatusText.setStyle("-fx-text-fill: " + COLOR_MUTED + "; -fx-font-size: " + (int)AppTheme.FONT_SM + "px;");
            }
        }

        connectionStatusIcon.setGraphic(icon);
        connectionStatusText.setText(message);
    }

    private List<String> loadDomainsForAccount(String provider, String accountLabel) throws Exception {
        List<String> domains = new ArrayList<>();

        Vault vault = vaultService.getCurrentVault();
        if (vault == null || vault.getVisibleCredentials() == null) return domains;

        for (Credentials cred : vault.getVisibleCredentials()) {
            if (!accountLabel.equals(cred.getLabel())) continue;

            switch (provider) {
                case "Cloudflare" -> {
                    if (cred instanceof Credentials.CloudflareCredentials cfCred) {
                        CloudflareDnsService cf = new CloudflareDnsService(cfCred.getApiToken(), null, null);
                        domains.addAll(cf.listDomains());
                    }
                }
                case "GoDaddy" -> {
                    if (cred instanceof Credentials.GodaddyCredentials gdCred) {
                        var gd = new com.agency.mtacontrol.service.dns.GodaddyDnsService(
                                gdCred.getApiKey(), gdCred.getApiSecret(), null);
                        domains.addAll(gd.listDomains());
                    }
                }
                case "Namecheap" -> {
                    if (cred instanceof Credentials.NamecheapCredentials ncCred) {
                        var nc = new com.agency.mtacontrol.service.dns.NamecheapDnsService(
                                ncCred.getApiUser(), ncCred.getApiKey(),
                                ncCred.getUsername(), ncCred.getClientIp(), null);
                        domains.addAll(nc.listDomains());
                    }
                }
                case "DeSec" -> {
                    if (cred instanceof Credentials.DesecCredentials dsCred) {
                        var ds = new com.agency.mtacontrol.service.dns.DesecDnsService(dsCred.getApiToken(), null);
                        domains.addAll(ds.listDomains());
                    }
                }
            }
            break;
        }

        return domains;
    }

    private void updatePreview() {
        // SPF preview
        if (enableSpfCheckbox.isSelected()) {
            String policy = getSpfPolicyValue();
            String spf = spfDmarcService.generateSpfRecord(publicIps, includeACheckbox.isSelected(),
                    includeMxCheckbox.isSelected(), policy);
            String hostname = getSpfHostname();
            String domain = domainCombo.getValue() != null ? domainCombo.getValue() : "example.com";
            String displayName = hostname.equals("@") ? domain : hostname + "." + domain;
            spfPreviewLabel.setText(displayName + " TXT \"" + spf + "\"");
        } else {
            spfPreviewLabel.setText("(SPF record disabled)");
            spfPreviewLabel.setStyle(spfPreviewLabel.getStyle().replace(AppTheme.DARK_PRIMARY, AppTheme.textSecondary()));
        }

        // DMARC preview
        if (enableDmarcCheckbox.isSelected()) {
            String policy = getDmarcPolicyValue();
            String subPolicy = getSubdomainPolicyValue();
            String dmarc = spfDmarcService.generateDmarcRecord(policy,
                    ruaEmailField.getText().trim().isEmpty() ? null : ruaEmailField.getText().trim(),
                    rufEmailField.getText().trim().isEmpty() ? null : rufEmailField.getText().trim(),
                    dmarcPctSpinner.getValue() < 100 ? dmarcPctSpinner.getValue() : null,
                    subPolicy);
            String domain = domainCombo.getValue() != null ? domainCombo.getValue() : "example.com";
            dmarcPreviewLabel.setText("_dmarc." + domain + " TXT \"" + dmarc + "\"");
        } else {
            dmarcPreviewLabel.setText("(DMARC record disabled)");
            dmarcPreviewLabel.setStyle(dmarcPreviewLabel.getStyle().replace(AppTheme.DARK_WARNING, AppTheme.textSecondary()));
        }
    }

    private String getSpfPolicyValue() {
        String selected = spfPolicyCombo.getValue();
        if (selected == null) return "-all";
        if (selected.contains("-all")) return "-all";
        if (selected.contains("~all")) return "~all";
        if (selected.contains("?all")) return "?all";
        return "-all";
    }

    private String getDmarcPolicyValue() {
        String selected = dmarcPolicyCombo.getValue();
        if (selected == null) return "reject";
        if (selected.contains("reject")) return "reject";
        if (selected.contains("quarantine")) return "quarantine";
        if (selected.contains("none")) return "none";
        return "reject";
    }

    private String getSubdomainPolicyValue() {
        String selected = subdomainPolicyCombo.getValue();
        if (selected == null || selected.contains("inherit")) return null;
        return selected;
    }

    private String getSpfHostname() {
        if (useRootCheckbox.isSelected() || spfHostnameField.getText().trim().isEmpty()) {
            return "@";
        }
        return spfHostnameField.getText().trim();
    }

    private void setControlsRunning(boolean running) {
        isRunning = running;
        applyButton.setDisable(running);
        backgroundButton.setDisable(!running);
        providerCombo.setDisable(running);
        accountCombo.setDisable(running);
        domainCombo.setDisable(running);
    }

    private void handleRunInBackground() {
        if (!isRunning || currentOperation == null) return;

        ToastNotification.info("SPF/DMARC configuration running in background");
        appendLog("↓ RUNNING IN BACKGROUND - Dialog will close, operation continues...");
        hide();
    }

    /**
     * Regenerate ALL SPF name fields — single-mode hostname + all group subdomains.
     */
    private void regenerateAllSpfNames() {
        var gen = com.agency.mtacontrol.util.RandomNameGenerator.getInstance();
        int count = 0;

        // Single-mode hostname field
        if (spfHostnameField != null) {
            com.agency.mtacontrol.util.DnsShortcodeProcessor.generateIntoField(spfHostnameField, "SPF");
            count++;
        }

        // Group subdomains — find all group panels and regenerate their subdomain fields
        if (groupsContainer != null) {
            for (javafx.scene.Node child : groupsContainer.getChildren()) {
                if (child instanceof VBox groupCard) {
                    // Find the subdomain TextField inside each group card
                    groupCard.lookupAll(".text-field").forEach(node -> {
                        if (node instanceof TextField tf && tf.getPrefHeight() == 34) {
                            // This is the subdomain field (identified by prefHeight set at creation)
                            tf.setText(gen.generate("SPF"));
                        }
                    });
                }
            }
        }

        ToastNotification.success("Regenerated SPF names");
        updatePreview();
        scheduleAutoSave();
    }

    private void applyRecordsAsync() {
        // [AGENT-FIX] In group mode, skip single-mode validation — each group validates independently
        boolean isGroupMode = groupModeCheck != null && groupModeCheck.isSelected();

        String provider = providerCombo.getValue();
        String accountLabel = accountCombo.getValue();
        String domain = domainCombo.getValue();

        if (!isGroupMode && (provider == null || accountLabel == null || domain == null)) {
            ToastNotification.warning("Please select a provider, account, and domain");
            return;
        }

        boolean confirmed = DialogUtils.showDangerConfirmation(
            "Confirm DNS Changes",
            "Apply SPF & DMARC records?",
            "This will create or update DNS TXT records at your DNS provider. Existing records with the same name will be overwritten.",
            "Apply Records"
        );
        if (!confirmed) return;

        // Confirm if wipe is enabled (destructive)
        if (wipeExistingRecordsCheckbox.isSelected()) {
            boolean wipeConfirmed = DialogUtils.showDangerConfirmation(
                    "Wipe DNS Records",
                    "Delete ALL existing A and TXT records?",
                    "This will permanently delete all existing A records and TXT records for " + domain +
                            " before creating new ones. This action cannot be undone.",
                    "Wipe & Apply");
            if (!wipeConfirmed) return;
        }

        // Show progress section
        progressSection.setVisible(true);
        progressSection.setManaged(true);
        setControlsRunning(true);

        executionPanel.reset();
        executionPanel.show();
        executionPanel.startTimer();
        executionPanel.setTotal(publicIps.size());

        executionPanel.logPhase("SPF & DMARC Configuration");

        // In group mode, collect group configs and execute each group
        if (isGroupMode) {
            executionPanel.logInfo("Group mode — processing " + groupsContainer.getChildren().size() + " groups");
            executeGroupMode();
            return;
        }

        executionPanel.logInfo("Provider: " + provider);
        executionPanel.logInfo("Account: " + accountLabel);
        executionPanel.logInfo("Domain: " + domain);
        executionPanel.logInfo("IPs: " + publicIps.size());

        // Register with OperationManager
        String operationName = "SPF/DMARC: " + domain;
        currentOperation = OperationManager.getInstance().submit(operationName, OperationType.SPF_DMARC, () -> {
            return OperationResult.success("Submitted");
        });

        final OperationManager.Operation trackedOperation = currentOperation;

        CompletableFuture.runAsync(() -> {
            try {
                SpfDmarcResult result = applyRecordsInternal(provider, accountLabel, domain);

                Platform.runLater(() -> {
                    setControlsRunning(false);
                    executionPanel.stopTimer();

                    if (result != null && result.isSuccess()) {
                        executionPanel.completeAllPhases();
                        executionPanel.logSuccess("Configuration complete!");
                        executionPanel.logSuccess("SPF: " + (result.spfSuccess ? "SUCCESS" : "SKIPPED"));
                        executionPanel.logSuccess("DMARC: " + (result.dmarcSuccess ? "SUCCESS" : "SKIPPED"));
                        executionPanel.setSuccess(publicIps.size());

                        if (trackedOperation != null) {
                            trackedOperation.setProgress(100);
                            trackedOperation.setEndTime(java.time.LocalDateTime.now());
                            trackedOperation.setStatus(OperationStatus.COMPLETED);
                            trackedOperation.setMessage("SPF: " + (result.spfSuccess ? "OK" : "-") +
                                    ", DMARC: " + (result.dmarcSuccess ? "OK" : "-"));
                        }

                        ToastNotification.success("SPF/DMARC configured for " + domain);

                        // Register in DNS Registry
                        try {
                            var dnsService = new com.agency.mtacontrol.service.dns.ServerDnsRecordService(vaultService);
                            String spfHost = result.spfHostname;
                            String spfPol = result.spfRecord;
                            for (String ip : publicIps) {
                                dnsService.registerSpfRecordByIp(ip, null, spfHost, domain,
                                        spfPol != null ? spfPol : "", result.dmarcRecord != null ? result.dmarcRecord : "");
                            }
                            dnsService.syncUsedNamesToVault();
                            log.info("Registered SPF/DMARC records in DNS Registry for {} IPs", publicIps.size());
                        } catch (Exception dnsEx) {
                            log.warn("Failed to register SPF in DNS Registry", dnsEx);
                        }

                        // Show completion card with applied records
                        showCompletionCard(result);

                        // Persist to H2 audit trail
                        persistDnsAudit(result);
                    } else {
                        executionPanel.logError("Configuration failed - check log for details");

                        if (trackedOperation != null) {
                            trackedOperation.setProgress(100);
                            trackedOperation.setEndTime(java.time.LocalDateTime.now());
                            trackedOperation.setStatus(OperationStatus.FAILED);
                            trackedOperation.setMessage("Configuration failed");
                        }

                        ToastNotification.error("SPF/DMARC configuration failed");
                    }
                });

            } catch (Exception e) {
                log.error("SPF/DMARC configuration failed", e);
                String friendlyMsg = ErrorSuggestionEngine.friendly(e);
                Platform.runLater(() -> {
                    setControlsRunning(false);
                    executionPanel.stopTimer();
                    executionPanel.logError("FATAL ERROR: " + friendlyMsg);

                    if (trackedOperation != null) {
                        trackedOperation.setProgress(100);
                        trackedOperation.setEndTime(java.time.LocalDateTime.now());
                        trackedOperation.setStatus(OperationStatus.FAILED);
                        trackedOperation.setMessage(friendlyMsg);
                    }
                });
            }
        });
    }

    /**
     * Execute SPF/DMARC in group mode — each group has its own provider/account/domain.
     */
    private void executeGroupMode() {
        // Collect group data from UI cards
        List<Map<String, String>> groupConfigs = new ArrayList<>();
        for (javafx.scene.Node child : groupsContainer.getChildren()) {
            if (!(child instanceof VBox card) || card.getUserData() == null) continue;

            // Extract provider, account, domain, subdomain from each card
            String gProvider = null, gAccount = null, gDomain = null, gSubdomain = null;
            String gSpfPolicy = null, gDmarcPolicy = null, gName = null;

            for (javafx.scene.Node node : card.lookupAll(".combo-box")) {
                if (node instanceof ComboBox<?> combo && combo.getValue() != null) {
                    String val = combo.getValue().toString();
                    if (gProvider == null && (val.equals("Cloudflare") || val.equals("DeSec") || val.equals("GoDaddy") || val.equals("Namecheap"))) {
                        gProvider = val;
                    } else if (gProvider != null && gAccount == null && !val.contains("all") && !val.equals("quarantine") && !val.equals("none") && !val.equals("reject")) {
                        gAccount = val;
                    } else if (gAccount != null && gDomain == null && val.contains(".")) {
                        gDomain = val;
                    }
                    if (val.contains("all")) gSpfPolicy = val;
                    if (val.equals("quarantine") || val.equals("none") || val.equals("reject")) gDmarcPolicy = val;
                }
            }
            for (javafx.scene.Node node : card.lookupAll(".text-field")) {
                if (node instanceof TextField tf) {
                    if (tf.getPrefWidth() >= 140) gName = tf.getText();
                    else if (tf.getPrefHeight() == 34) gSubdomain = tf.getText();
                }
            }

            if (gProvider != null && gAccount != null && gDomain != null) {
                Map<String, String> gc = new LinkedHashMap<>();
                gc.put("provider", gProvider);
                gc.put("account", gAccount);
                gc.put("domain", gDomain);
                gc.put("subdomain", gSubdomain != null ? gSubdomain : "default");
                gc.put("spfPolicy", gSpfPolicy);
                gc.put("dmarcPolicy", gDmarcPolicy);
                gc.put("name", gName != null ? gName : "Group");
                groupConfigs.add(gc);
            }
        }

        if (groupConfigs.isEmpty()) {
            ToastNotification.warning("No valid group configurations found. Select provider, account, and domain for each group.");
            setControlsRunning(false);
            executionPanel.stopTimer();
            return;
        }

        executionPanel.logInfo("Found " + groupConfigs.size() + " configured groups");

        String operationName = "SPF/DMARC: " + groupConfigs.size() + " groups";
        currentOperation = OperationManager.getInstance().submit(operationName, OperationType.SPF_DMARC, () -> OperationResult.success("Submitted"));
        final var trackedOp = currentOperation;

        CompletableFuture.runAsync(() -> {
            int successGroups = 0;
            int failedGroups = 0;

            for (Map<String, String> gc : groupConfigs) {
                String gName = gc.get("name");
                String gDomain = gc.get("domain");
                executionPanel.logPhase("Group: " + gName);
                executionPanel.logInfo("Provider: " + gc.get("provider") + " | Account: " + gc.get("account") + " | Domain: " + gDomain);

                try {
                    // Override the hostname/subdomain for this group
                    String savedHostname = spfHostnameField.getText();
                    spfHostnameField.setText(gc.get("subdomain"));

                    SpfDmarcResult result = applyRecordsInternal(gc.get("provider"), gc.get("account"), gDomain);

                    // Restore
                    Platform.runLater(() -> spfHostnameField.setText(savedHostname));

                    if (result != null && result.isSuccess()) {
                        successGroups++;
                        executionPanel.logSuccess(gName + ": SPF " + (result.spfSuccess ? "OK" : "-") +
                                ", DMARC " + (result.dmarcSuccess ? "OK" : "-"));

                        // Register in DNS Registry
                        try {
                            var dnsService = new com.agency.mtacontrol.service.dns.ServerDnsRecordService(vaultService);
                            for (String ip : publicIps) {
                                dnsService.registerSpfRecordByIp(ip, gName, gc.get("subdomain"), gDomain,
                                        gc.get("spfPolicy") != null ? gc.get("spfPolicy") : "",
                                        gc.get("dmarcPolicy") != null ? gc.get("dmarcPolicy") : "");
                            }
                            dnsService.syncUsedNamesToVault();
                        } catch (Exception dnsEx) {
                            log.warn("Failed to register SPF in DNS Registry for group {}", gName, dnsEx);
                        }
                    } else {
                        failedGroups++;
                        executionPanel.logError(gName + ": FAILED — " + (result != null ? (result.spfError != null ? result.spfError : result.dmarcError) : "unknown error"));
                    }
                } catch (Exception ex) {
                    failedGroups++;
                    executionPanel.logError(gName + ": ERROR — " + ex.getMessage());
                }
            }

            final int ok = successGroups;
            final int fail = failedGroups;
            Platform.runLater(() -> {
                setControlsRunning(false);
                executionPanel.stopTimer();
                if (fail == 0) {
                    executionPanel.completeAllPhases();
                    executionPanel.logSuccess("All " + ok + " groups configured successfully");
                    ToastNotification.success("SPF/DMARC configured for " + ok + " groups");
                } else {
                    executionPanel.logWarning(ok + " groups OK, " + fail + " failed");
                    ToastNotification.error("SPF/DMARC: " + fail + " group(s) failed");
                }
                if (trackedOp != null) {
                    trackedOp.setProgress(100);
                    trackedOp.setEndTime(java.time.LocalDateTime.now());
                    trackedOp.setStatus(fail == 0 ? OperationStatus.COMPLETED : OperationStatus.FAILED);
                    trackedOp.setMessage(ok + " OK, " + fail + " failed");
                }
            });
        });
    }

    private SpfDmarcResult applyRecordsInternal(String provider, String accountLabel, String domain) {
        SpfDmarcResult result = new SpfDmarcResult();
        result.domain = domain;
        result.provider = provider;

        try {
            Credentials credentials = getCredentials(provider, accountLabel);
            if (credentials == null) {
                appendLog("ERROR: Could not find credentials");
                return null;
            }

            // Build config
            SpfDmarcService.SpfDmarcConfig config = new SpfDmarcService.SpfDmarcConfig();
            config.spfHostname = getSpfHostname();
            result.spfHostname = config.spfHostname;
            config.includeA = includeACheckbox.isSelected();
            config.includeMx = includeMxCheckbox.isSelected();
            config.spfPolicy = getSpfPolicyValue();
            config.dmarcPolicy = getDmarcPolicyValue();
            config.ruaEmail = ruaEmailField.getText().trim().isEmpty() ? null : ruaEmailField.getText().trim();
            config.rufEmail = rufEmailField.getText().trim().isEmpty() ? null : rufEmailField.getText().trim();
            config.dmarcPct = dmarcPctSpinner.getValue();
            config.subdomainPolicy = getSubdomainPolicyValue();
            config.wipeExistingRecords = wipeExistingRecordsCheckbox.isSelected();

            boolean shouldAddARecords = addARecordsCheckbox.isSelected();

            // Wipe existing records if requested
            if (config.wipeExistingRecords) {
                executionPanel.startPhase("Wipe");
                appendLog("Wiping existing records...");
                try {
                    // Try provider-specific wipe first (more thorough), fall back to DnsProvider interface
                    SpfDmarcService.WipeResult wipeResult = null;
                    if ("Cloudflare".equals(provider) && credentials instanceof Credentials.CloudflareCredentials cfCred) {
                        wipeResult = spfDmarcService.wipeExistingRecordsCloudflare(cfCred);
                    } else if ("DeSec".equals(provider) && credentials instanceof Credentials.DesecCredentials dsCred) {
                        wipeResult = spfDmarcService.wipeExistingRecordsDesec(dsCred, domain);
                    } else {
                        // Use DnsProvider.deleteAllRecordsOnDomain() for other providers
                        DnsProvider dnsProvider = createDnsProvider(provider, credentials, domain);
                        if (dnsProvider != null) {
                            dnsProvider.deleteAllRecordsOnDomain();
                            appendLog("  ✓ Domain records wiped via " + provider);
                        } else {
                            appendLog("  ⚠ Wipe not supported for " + provider);
                        }
                    }
                    if (wipeResult != null) {
                        appendLog("  ✓ Deleted " + wipeResult.aRecordsDeleted + "/" + wipeResult.aRecordsFound + " A records");
                        appendLog("  ✓ Deleted " + wipeResult.txtRecordsDeleted + "/" + wipeResult.txtRecordsFound + " TXT records");
                    }
                } catch (Exception e) {
                    appendLog("  ⚠ Warning: " + ErrorSuggestionEngine.friendly(e));
                }
                appendLog("");
            }

            // Add A records if requested (using DnsProvider interface — works for all providers)
            if (shouldAddARecords) {
                executionPanel.startPhase("A Records");
                appendLog("Adding A records for " + publicIps.size() + " IPs via " + provider + "...");
                try {
                    DnsProvider dnsProvider = createDnsProvider(provider, credentials, domain);
                    if (dnsProvider == null) {
                        appendLog("  ✗ Failed to create DNS provider for " + provider);
                    } else {
                        String hostname = config.spfHostname != null && !config.spfHostname.isEmpty()
                                && !"@".equals(config.spfHostname) ? config.spfHostname : "";
                        // Build bulk map: hostname -> list of all IPs
                        java.util.Map<String, java.util.List<String>> bulkRecords = new java.util.LinkedHashMap<>();
                        bulkRecords.put(hostname, new ArrayList<>(publicIps));
                        dnsProvider.setARecordsBulk(bulkRecords, 3600);
                        appendLog("  ✓ Added " + publicIps.size() + " A records at " +
                                (hostname.isEmpty() ? domain : hostname + "." + domain));
                    }
                } catch (Exception e) {
                    appendLog("  ✗ A records failed: " + ErrorSuggestionEngine.friendly(e));
                    log.error("A record creation failed via {}", provider, e);
                }
                appendLog("");
            }

            // Apply SPF
            executionPanel.startPhase("SPF TXT");
            if (enableSpfCheckbox.isSelected()) {
                result.spfRecord = spfDmarcService.generateSpfRecord(publicIps, config.includeA, config.includeMx, config.spfPolicy);
                appendLog("Setting SPF record...");
                appendLog("  " + result.spfRecord);
                try {
                    result.spfSuccess = applySpfRecord(provider, credentials, domain, config);
                    appendLog(result.spfSuccess ? "  ✓ SPF record set successfully" : "  ✗ SPF record failed");
                } catch (Exception e) {
                    appendLog("  ✗ Error: " + ErrorSuggestionEngine.friendly(e));
                    result.spfError = ErrorSuggestionEngine.friendly(e);
                }
                appendLog("");
            }

            // Apply DMARC
            executionPanel.startPhase("DMARC TXT");
            if (enableDmarcCheckbox.isSelected()) {
                result.dmarcRecord = spfDmarcService.generateDmarcRecord(config.dmarcPolicy, config.ruaEmail,
                        config.rufEmail, config.dmarcPct, config.subdomainPolicy);
                appendLog("Setting DMARC record...");
                appendLog("  " + result.dmarcRecord);
                try {
                    result.dmarcSuccess = applyDmarcRecord(provider, credentials, domain, config);
                    appendLog(result.dmarcSuccess ? "  ✓ DMARC record set successfully" : "  ✗ DMARC record failed");
                } catch (Exception e) {
                    appendLog("  ✗ Error: " + ErrorSuggestionEngine.friendly(e));
                    result.dmarcError = ErrorSuggestionEngine.friendly(e);
                }
            }

            result.domain = domain;
            result.provider = provider;
            result.ipsProcessed = publicIps.size();

            return result;

        } catch (Exception e) {
            appendLog("ERROR: " + ErrorSuggestionEngine.friendly(e));
            log.error("SPF/DMARC apply failed", e);
            return null;
        }
    }

    private boolean applySpfRecord(String provider, Credentials credentials, String domain,
                                   SpfDmarcService.SpfDmarcConfig config) throws Exception {
        return switch (provider) {
            case "Cloudflare" -> spfDmarcService.setSpfRecordCloudflare(
                    (Credentials.CloudflareCredentials) credentials, domain, publicIps,
                    config.includeA, config.includeMx, config.spfPolicy, config.spfHostname);
            case "GoDaddy" -> spfDmarcService.setSpfRecordGodaddy(
                    (Credentials.GodaddyCredentials) credentials, domain, publicIps,
                    config.includeA, config.includeMx, config.spfPolicy, config.spfHostname);
            case "Namecheap" -> spfDmarcService.setSpfRecordNamecheap(
                    (Credentials.NamecheapCredentials) credentials, domain, publicIps,
                    config.includeA, config.includeMx, config.spfPolicy, config.spfHostname);
            case "DeSec" -> spfDmarcService.setSpfRecordDesec(
                    (Credentials.DesecCredentials) credentials, domain, publicIps,
                    config.includeA, config.includeMx, config.spfPolicy, config.spfHostname);
            default -> throw new Exception("Unsupported provider: " + provider);
        };
    }

    private boolean applyDmarcRecord(String provider, Credentials credentials, String domain,
                                     SpfDmarcService.SpfDmarcConfig config) throws Exception {
        return switch (provider) {
            case "Cloudflare" -> spfDmarcService.setDmarcRecordCloudflare(
                    (Credentials.CloudflareCredentials) credentials, config.dmarcPolicy, config.ruaEmail);
            case "GoDaddy" -> spfDmarcService.setDmarcRecordGodaddy(
                    (Credentials.GodaddyCredentials) credentials, domain, config.dmarcPolicy, config.ruaEmail);
            case "Namecheap" -> spfDmarcService.setDmarcRecordNamecheap(
                    (Credentials.NamecheapCredentials) credentials, domain, config.dmarcPolicy, config.ruaEmail);
            case "DeSec" -> spfDmarcService.setDmarcRecordDesec(
                    (Credentials.DesecCredentials) credentials, domain, config.dmarcPolicy, config.ruaEmail,
                    config.rufEmail, config.dmarcPct, config.subdomainPolicy);
            default -> throw new Exception("Unsupported provider: " + provider);
        };
    }

    private Credentials getCredentials(String provider, String accountLabel) {
        if (vaultService == null) return null;

        Vault vault = vaultService.getCurrentVault();
        if (vault == null || vault.getVisibleCredentials() == null) return null;

        for (Credentials cred : vault.getVisibleCredentials()) {
            if (accountLabel.equals(cred.getLabel())) {
                boolean matches = switch (provider) {
                    case "Cloudflare" -> cred instanceof Credentials.CloudflareCredentials;
                    case "GoDaddy" -> cred instanceof Credentials.GodaddyCredentials;
                    case "Namecheap" -> cred instanceof Credentials.NamecheapCredentials;
                    case "DeSec" -> cred instanceof Credentials.DesecCredentials;
                    default -> false;
                };
                if (matches) return cred;
            }
        }
        return null;
    }

    /**
     * Create a DnsProvider instance for the selected provider, credentials, and domain.
     */
    private DnsProvider createDnsProvider(String provider, Credentials credentials, String domain) {
        return switch (provider) {
            case "Cloudflare" -> {
                var cfCred = (Credentials.CloudflareCredentials) credentials;
                yield new CloudflareDnsService(cfCred.getApiToken(), cfCred.getZoneId(), cfCred.getZoneName());
            }
            case "DeSec" -> {
                var dsCred = (Credentials.DesecCredentials) credentials;
                yield new com.agency.mtacontrol.service.dns.DesecDnsService(dsCred.getApiToken(), domain);
            }
            case "GoDaddy" -> {
                var gdCred = (Credentials.GodaddyCredentials) credentials;
                yield new com.agency.mtacontrol.service.dns.GodaddyDnsService(gdCred.getApiKey(), gdCred.getApiSecret(), domain);
            }
            case "Namecheap" -> {
                var ncCred = (Credentials.NamecheapCredentials) credentials;
                yield new com.agency.mtacontrol.service.dns.NamecheapDnsService(
                        ncCred.getApiUser(), ncCred.getApiKey(), ncCred.getUsername(), ncCred.getClientIp(), domain);
            }
            default -> null;
        };
    }

    private void copyRecordsToClipboard() {
        StringBuilder sb = new StringBuilder();
        sb.append("=== SPF & DMARC Configuration ===\n\n");

        // SPF Record
        if (enableSpfCheckbox != null && enableSpfCheckbox.isSelected()) {
            sb.append("SPF Record:\n");
            if (spfPreviewLabel != null) {
                sb.append(spfPreviewLabel.getText()).append("\n\n");
            }
        }

        // DMARC Record
        if (enableDmarcCheckbox != null && enableDmarcCheckbox.isSelected()) {
            sb.append("DMARC Record:\n");
            if (dmarcPreviewLabel != null) {
                sb.append(dmarcPreviewLabel.getText()).append("\n\n");
            }
        }

        // IP list
        sb.append("IP Addresses (").append(publicIps.size()).append("):\n");
        for (String ip : publicIps) {
            sb.append("  ").append(ip).append("\n");
        }

        javafx.scene.input.Clipboard clipboard = javafx.scene.input.Clipboard.getSystemClipboard();
        javafx.scene.input.ClipboardContent cc = new javafx.scene.input.ClipboardContent();
        cc.putString(sb.toString());
        clipboard.setContent(cc);
        ToastNotification.info("SPF & DMARC records copied to clipboard");
    }

    private void showCompletionCard(SpfDmarcResult result) {
        VBox completionCard = new VBox(12);
        completionCard.setStyle("-fx-background-color: " + AppTheme.SUCCESS + "15; -fx-background-radius: 12; " +
                "-fx-padding: 16 20; -fx-border-color: " + AppTheme.SUCCESS + "30; -fx-border-radius: 12;");

        Label successTitle = new Label("Records Applied Successfully");
        successTitle.setStyle("-fx-font-size: 15px; -fx-font-weight: 600; -fx-text-fill: " + AppTheme.SUCCESS_DARK + ";");

        completionCard.getChildren().add(successTitle);

        if (result.spfSuccess && spfPreviewLabel != null) {
            Label spfApplied = new Label("SPF: " + spfPreviewLabel.getText());
            spfApplied.setWrapText(true);
            spfApplied.setStyle("-fx-font-size: " + (int)AppTheme.FONT_SM + "px; -fx-text-fill: " + AppTheme.textPrimary() + "; -fx-font-family: 'Monospace';");
            completionCard.getChildren().add(spfApplied);
        }

        if (result.dmarcSuccess && dmarcPreviewLabel != null) {
            Label dmarcApplied = new Label("DMARC: " + dmarcPreviewLabel.getText());
            dmarcApplied.setWrapText(true);
            dmarcApplied.setStyle("-fx-font-size: " + (int)AppTheme.FONT_SM + "px; -fx-text-fill: " + AppTheme.textPrimary() + "; -fx-font-family: 'Monospace';");
            completionCard.getChildren().add(dmarcApplied);
        }

        Button copyResultBtn = new Button("Copy Applied Records");
        copyResultBtn.setStyle(AppTheme.buttonOutlineStyle(AppTheme.PRIMARY, AppTheme.PRIMARY));
        copyResultBtn.setOnAction(ev -> copyRecordsToClipboard());
        completionCard.getChildren().add(copyResultBtn);

        scrollContent.getChildren().add(completionCard);
    }

    private void persistDnsAudit(SpfDmarcResult result) {
        try {
            com.agency.mtacontrol.service.db.DatabaseService dbService =
                    com.agency.mtacontrol.service.db.DatabaseService.getInstance();
            if (!dbService.isInitialized()) return;

            com.agency.mtacontrol.service.db.AuditRepository repo = dbService.audit();

            if (result.spfSuccess && result.spfRecord != null) {
                com.agency.mtacontrol.service.db.AuditRepository.DnsAuditEntry spfEntry =
                        new com.agency.mtacontrol.service.db.AuditRepository.DnsAuditEntry();
                spfEntry.domain = result.domain;
                spfEntry.recordType = "TXT";
                spfEntry.recordName = result.spfHostname != null && !result.spfHostname.isEmpty() ? result.spfHostname : "@";
                spfEntry.operation = "CREATE";
                spfEntry.newValue = result.spfRecord;
                spfEntry.provider = result.provider;
                spfEntry.success = true;
                spfEntry.timestamp = java.time.LocalDateTime.now();
                repo.saveDnsAudit(spfEntry);
            }

            if (result.dmarcSuccess && result.dmarcRecord != null) {
                com.agency.mtacontrol.service.db.AuditRepository.DnsAuditEntry dmarcEntry =
                        new com.agency.mtacontrol.service.db.AuditRepository.DnsAuditEntry();
                dmarcEntry.domain = result.domain;
                dmarcEntry.recordType = "TXT";
                dmarcEntry.recordName = "_dmarc";
                dmarcEntry.operation = "CREATE";
                dmarcEntry.newValue = result.dmarcRecord;
                dmarcEntry.provider = result.provider;
                dmarcEntry.success = true;
                dmarcEntry.timestamp = java.time.LocalDateTime.now();
                repo.saveDnsAudit(dmarcEntry);
            }
        } catch (Exception e) {
            log.warn("Failed to persist DNS audit for SPF/DMARC: {}", e.getMessage());
        }
    }

    // ===== Group Mode Methods =====

    /**
     * Set IP allocation data for smart auto-grouping.
     * Call this after construction to enable the Auto-Group feature.
     */
    public void setIpAllocations(List<IpAllocation> allocations) {
        this.ipAllocations = allocations;
    }

    /**
     * Check whether group mode is currently active.
     */
    public boolean isGroupMode() {
        return groupModeCheck != null && groupModeCheck.isSelected();
    }

    private void autoGroupSpf() {
        if (ipAllocations == null || ipAllocations.isEmpty()) {
            ToastNotification.warning("IP allocation data not available for smart grouping");
            return;
        }

        Map<String, List<IpAllocation>> groups = GroupingUtils.groupIpsByInstanceName(ipAllocations);
        String summary = GroupingUtils.generateGroupSummary(groups);

        if (!DialogUtils.showConfirmation("Auto-Group", summary, "Create these groups?")) return;

        // Clear existing group cards
        groupsContainer.getChildren().removeIf(n -> n instanceof VBox && n.getUserData() != null);

        // Create a card for each group
        for (Map.Entry<String, List<IpAllocation>> entry : groups.entrySet()) {
            addSpfGroupCard(entry.getKey(), entry.getValue().stream()
                    .map(IpAllocation::getPublicIp).filter(Objects::nonNull).toList());
        }
        scheduleAutoSave();
    }

    private void addSpfGroup() {
        addSpfGroupCard("Group " + (groupsContainer.getChildren().size()), List.of());
    }

    private void addSpfGroupCard(String name, List<String> ips) {
        addSpfGroupCard(name, ips, null);
    }

    private void addSpfGroupCard(String name, List<String> ips, SpfGroupData saved) {
        VBox card = new VBox(0);
        card.setUserData("spf-group");
        card.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-border-color: " + AppTheme.border() +
                "; -fx-border-radius: 12; -fx-background-radius: 12; -fx-effect: " + AppTheme.SHADOW_XS + ";");

        // ─── Header bar ───
        HBox header = new HBox(10);
        header.setAlignment(Pos.CENTER_LEFT);
        header.setPadding(new Insets(12, 16, 12, 16));
        header.setStyle("-fx-background-color: " + AppTheme.bgSecondary() + "; -fx-background-radius: 12 12 0 0; " +
                "-fx-border-color: " + AppTheme.border() + "; -fx-border-width: 0 0 1 0;");

        TextField nameField = new TextField(name);
        nameField.setStyle("-fx-font-size: 16px; -fx-font-weight: 800; -fx-background-color: transparent; -fx-border-color: transparent; -fx-padding: 0; -fx-text-fill: " + AppTheme.textPrimary() + ";");
        nameField.setPrefWidth(160);

        Label ipCount = new Label(ips.size() + " IPs");
        ipCount.setStyle("-fx-background-color: " + AppTheme.PRIMARY + "; -fx-text-fill: white; " +
                "-fx-padding: 2 10; -fx-background-radius: 10; -fx-font-size: " + (int)AppTheme.FONT_XS + "px; -fx-font-weight: 600;");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button copyBtn = new Button();
        FontIcon copyIcon = new FontIcon(FontAwesomeSolid.COPY);
        copyIcon.setIconSize(12);
        copyIcon.setIconColor(Color.web(AppTheme.textTertiary()));
        copyBtn.setGraphic(copyIcon);
        copyBtn.setStyle("-fx-background-color: transparent; -fx-cursor: hand; -fx-padding: 4;");
        copyBtn.setTooltip(new Tooltip("Copy group config"));

        Button removeBtn = new Button();
        FontIcon removeIcon = new FontIcon(FontAwesomeSolid.TIMES);
        removeIcon.setIconSize(14);
        removeIcon.setIconColor(Color.web(AppTheme.DANGER));
        removeBtn.setGraphic(removeIcon);
        removeBtn.setStyle("-fx-background-color: transparent; -fx-cursor: hand; -fx-padding: 4;");
        removeBtn.setOnAction(e -> { groupsContainer.getChildren().remove(card); scheduleAutoSave(); });

        header.getChildren().addAll(nameField, ipCount, spacer, copyBtn, removeBtn);

        // ─── Config section ───
        VBox configSection = new VBox(14);
        configSection.setPadding(new Insets(16, 20, 16, 20));

        // Row 1: Provider + Account + Domain + Subdomain (with Random)
        javafx.scene.layout.GridPane grid = new javafx.scene.layout.GridPane();
        grid.setHgap(14);
        grid.setVgap(8);

        String labelStyle = "-fx-font-size: " + (int)AppTheme.FONT_SM + "px; -fx-font-weight: 700; -fx-text-fill: " + AppTheme.textPrimary() + ";";

        Label provLabel = new Label("Provider");
        provLabel.setStyle(labelStyle);
        ComboBox<String> provCombo = new ComboBox<>();
        provCombo.getItems().addAll("Cloudflare", "DeSec", "GoDaddy", "Namecheap");
        provCombo.setPromptText("Select provider");
        provCombo.setMaxWidth(Double.MAX_VALUE);
        provCombo.setPrefHeight(34);

        Label acctLabel = new Label("Account");
        acctLabel.setStyle(labelStyle);
        ComboBox<String> acctCombo = new ComboBox<>();
        acctCombo.setPromptText("Select account");
        acctCombo.setMaxWidth(Double.MAX_VALUE);
        acctCombo.setPrefHeight(34);
        acctCombo.setDisable(true);

        Label domLabel = new Label("Domain");
        domLabel.setStyle(labelStyle);
        ComboBox<String> domCombo = new ComboBox<>();
        domCombo.setPromptText("Select domain");
        domCombo.setMaxWidth(Double.MAX_VALUE);
        domCombo.setPrefHeight(34);
        domCombo.setDisable(true);

        Label subLabel = new Label("Subdomain");
        subLabel.setStyle(labelStyle);
        TextField subField = new TextField(saved != null && saved.subdomain != null ? saved.subdomain : name.toLowerCase());
        subField.setPrefHeight(34);
        subField.setStyle("-fx-background-radius: 8; -fx-border-radius: 8; -fx-border-color: " + AppTheme.border() + ";");
        com.agency.mtacontrol.util.DnsShortcodeProcessor.attach(subField, "SPF");
        HBox.setHgrow(subField, Priority.ALWAYS);

        // Random name button
        Button randomBtn = new Button("Random");
        FontIcon diceIcon = new FontIcon(FontAwesomeSolid.DICE);
        diceIcon.setIconSize(11);
        diceIcon.setIconColor(Color.WHITE);
        randomBtn.setGraphic(diceIcon);
        randomBtn.setStyle("-fx-background-color: " + COLOR_SUCCESS + "; -fx-text-fill: white; " +
                "-fx-font-size: " + (int)AppTheme.FONT_XXS + "px; -fx-font-weight: 600; -fx-padding: 5 8; " +
                "-fx-background-radius: 6; -fx-cursor: hand;");
        randomBtn.setTooltip(new Tooltip("Generate random subdomain name"));
        randomBtn.setOnAction(e -> { subField.setText(RandomNameGenerator.getInstance().generate("SPF")); scheduleAutoSave(); });

        HBox subBox = new HBox(6, subField, randomBtn);
        subBox.setAlignment(Pos.CENTER_LEFT);

        // Provider → load accounts
        // [AGENT-FIX] Load accounts when provider changes — handles null labels
        Runnable loadAccounts = () -> {
            String prov = provCombo.getValue();
            acctCombo.getItems().clear();
            domCombo.getItems().clear();
            domCombo.setDisable(true);
            if (prov == null) { acctCombo.setDisable(true); return; }
            acctCombo.setDisable(false);
            if (vaultService != null && vaultService.getCurrentVault() != null) {
                for (Credentials cred : vaultService.getCurrentVault().getVisibleCredentials()) {
                    boolean matches = switch (prov) {
                        case "Cloudflare" -> cred instanceof Credentials.CloudflareCredentials;
                        case "GoDaddy" -> cred instanceof Credentials.GodaddyCredentials;
                        case "Namecheap" -> cred instanceof Credentials.NamecheapCredentials;
                        case "DeSec" -> cred instanceof Credentials.DesecCredentials;
                        default -> false;
                    };
                    if (matches) {
                        String label = cred.getLabel() != null ? cred.getLabel() :
                                (cred.getId() != null ? cred.getId().substring(0, Math.min(8, cred.getId().length())) : prov);
                        if (!acctCombo.getItems().contains(label)) acctCombo.getItems().add(label);
                    }
                }
                // Auto-select if only one account
                if (acctCombo.getItems().size() == 1) {
                    acctCombo.setValue(acctCombo.getItems().get(0));
                }
            }
        };
        provCombo.setOnAction(e -> { loadAccounts.run(); scheduleAutoSave(); });

        // Account → load domains async
        acctCombo.setOnAction(e -> {
            String prov = provCombo.getValue();
            String acct = acctCombo.getValue();
            domCombo.getItems().clear();
            if (prov == null || acct == null) { domCombo.setDisable(true); return; }
            domCombo.setDisable(false);
            domCombo.setPromptText("Loading...");
            CompletableFuture.runAsync(() -> {
                try {
                    List<String> domains = loadDomainsForAccount(prov, acct);
                    Platform.runLater(() -> {
                        domCombo.getItems().addAll(domains);
                        domCombo.setPromptText(domains.isEmpty() ? "No domains" : "Select domain");
                        if (saved != null && saved.domain != null && domains.contains(saved.domain)) {
                            domCombo.setValue(saved.domain);
                        } else if (domains.size() == 1) {
                            domCombo.setValue(domains.get(0));
                        }
                    });
                } catch (Exception ex) {
                    Platform.runLater(() -> domCombo.setPromptText("Error loading"));
                }
            });
            scheduleAutoSave();
        });

        // Domain change → auto-save
        domCombo.setOnAction(e -> scheduleAutoSave());

        grid.add(provLabel, 0, 0); grid.add(provCombo, 0, 1);
        grid.add(acctLabel, 1, 0); grid.add(acctCombo, 1, 1);
        grid.add(domLabel, 2, 0); grid.add(domCombo, 2, 1);
        grid.add(subLabel, 3, 0); grid.add(subBox, 3, 1);

        javafx.scene.layout.ColumnConstraints cc1 = new javafx.scene.layout.ColumnConstraints();
        cc1.setPercentWidth(22);
        javafx.scene.layout.ColumnConstraints cc2 = new javafx.scene.layout.ColumnConstraints();
        cc2.setPercentWidth(25);
        javafx.scene.layout.ColumnConstraints cc3 = new javafx.scene.layout.ColumnConstraints();
        cc3.setPercentWidth(30);
        javafx.scene.layout.ColumnConstraints cc4 = new javafx.scene.layout.ColumnConstraints();
        cc4.setPercentWidth(23);
        grid.getColumnConstraints().addAll(cc1, cc2, cc3, cc4);

        // Row 2: SPF + DMARC policies
        Separator policySep = new Separator();
        policySep.setStyle("-fx-background-color: " + AppTheme.border() + ";");

        HBox policyRow = new HBox(16);
        policyRow.setAlignment(Pos.CENTER_LEFT);

        VBox spfBox = new VBox(6);
        Label spfLabel = new Label("SPF Policy");
        spfLabel.setStyle("-fx-font-size: " + (int)AppTheme.FONT_SM + "px; -fx-font-weight: 700; -fx-text-fill: " + AppTheme.PRIMARY + ";");
        ComboBox<String> spfCombo = new ComboBox<>();
        spfCombo.getItems().addAll("~all (SoftFail)", "-all (Fail)", "?all (Neutral)");
        spfCombo.setValue(saved != null && saved.spfPolicy != null ? saved.spfPolicy : "~all (SoftFail)");
        spfCombo.setPrefHeight(34);
        spfCombo.setMaxWidth(Double.MAX_VALUE);
        spfCombo.setOnAction(e -> scheduleAutoSave());
        spfBox.getChildren().addAll(spfLabel, spfCombo);
        HBox.setHgrow(spfBox, Priority.ALWAYS);

        VBox dmarcBox = new VBox(6);
        Label dmarcLabel = new Label("DMARC Policy");
        dmarcLabel.setStyle("-fx-font-size: " + (int)AppTheme.FONT_SM + "px; -fx-font-weight: 700; -fx-text-fill: " + AppTheme.PRIMARY + ";");
        ComboBox<String> dmarcCombo = new ComboBox<>();
        dmarcCombo.getItems().addAll("none", "quarantine", "reject");
        dmarcCombo.setValue(saved != null && saved.dmarcPolicy != null ? saved.dmarcPolicy : "quarantine");
        dmarcCombo.setPrefHeight(34);
        dmarcCombo.setMaxWidth(Double.MAX_VALUE);
        dmarcCombo.setOnAction(e -> scheduleAutoSave());
        dmarcBox.getChildren().addAll(dmarcLabel, dmarcCombo);
        HBox.setHgrow(dmarcBox, Priority.ALWAYS);

        policyRow.getChildren().addAll(spfBox, dmarcBox);

        configSection.getChildren().addAll(grid, policySep, policyRow);

        // Auto-save on name/subdomain text changes
        nameField.textProperty().addListener((o, ov, nv) -> scheduleAutoSave());
        subField.textProperty().addListener((o, ov, nv) -> scheduleAutoSave());

        // ─── IP footer (collapsible) ───
        VBox ipFooterContainer = new VBox(0);
        ipFooterContainer.setStyle("-fx-background-color: " + AppTheme.bgSecondary() + "; -fx-background-radius: 0 0 12 12;");

        HBox ipFooter = new HBox(8);
        ipFooter.setAlignment(Pos.CENTER_LEFT);
        ipFooter.setPadding(new Insets(8, 16, 8, 16));

        FontIcon ipIcon = new FontIcon(FontAwesomeSolid.NETWORK_WIRED);
        ipIcon.setIconSize(12);
        ipIcon.setIconColor(Color.web(AppTheme.textTertiary()));

        Label ipSummary = new Label(ips.size() + " IP addresses assigned");
        ipSummary.setStyle("-fx-font-size: " + (int)AppTheme.FONT_XS + "px; -fx-text-fill: " + AppTheme.textSecondary() + ";");

        Region footerSpacer = new Region();
        HBox.setHgrow(footerSpacer, Priority.ALWAYS);

        FlowPane ipTags = new FlowPane(4, 4);
        ipTags.setVisible(false);
        ipTags.setManaged(false);
        ipTags.setPadding(new Insets(4, 16, 10, 16));
        for (String ip : ips) {
            Label tag = new Label(ip);
            tag.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-text-fill: " + AppTheme.textPrimary() +
                    "; -fx-padding: 2 8; -fx-background-radius: 4; -fx-font-size: " + (int)AppTheme.FONT_XXS + "px; -fx-font-family: 'Consolas', 'SF Mono', 'DejaVu Sans Mono', 'Liberation Mono', monospace; " +
                    "-fx-border-color: " + AppTheme.border() + "; -fx-border-radius: 4;");
            ipTags.getChildren().add(tag);
        }

        Button toggleBtn = new Button(ips.isEmpty() ? "No IPs" : "Show IPs");
        toggleBtn.setStyle("-fx-background-color: transparent; -fx-text-fill: " + AppTheme.PRIMARY +
                "; -fx-font-size: " + (int)AppTheme.FONT_XS + "px; -fx-cursor: hand; -fx-padding: 2 6;");
        toggleBtn.setOnAction(e -> {
            boolean show = !ipTags.isVisible();
            ipTags.setVisible(show);
            ipTags.setManaged(show);
            toggleBtn.setText(show ? "Hide IPs" : "Show IPs");
        });

        ipFooter.getChildren().addAll(ipIcon, ipSummary, footerSpacer, toggleBtn);
        ipFooterContainer.getChildren().addAll(ipFooter, ipTags);

        // Copy button wiring
        copyBtn.setOnAction(e -> {
            String sub = subField.getText().trim().isEmpty() ? "@" : subField.getText().trim();
            String domain = domCombo.getValue() != null ? domCombo.getValue() : "example.com";
            StringBuilder sb = new StringBuilder();
            sb.append("Group: ").append(nameField.getText()).append("\n");
            sb.append("Domain: ").append(domain).append("\n");
            sb.append("Subdomain: ").append(sub).append("\n");
            sb.append("IPs: ").append(String.join(", ", ips)).append("\n");
            String spfPolicy = spfCombo.getValue() != null ? spfCombo.getValue().split(" ")[0] : "~all";
            sb.append("SPF: v=spf1 ").append(ips.stream().map(ip -> "ip4:" + ip).collect(java.util.stream.Collectors.joining(" "))).append(" ").append(spfPolicy);
            javafx.scene.input.Clipboard.getSystemClipboard().setContent(
                    java.util.Collections.singletonMap(javafx.scene.input.DataFormat.PLAIN_TEXT, sb.toString()));
            ToastNotification.success("Group config copied to clipboard");
        });

        // Restore saved provider/account/domain — trigger account + domain loading
        if (saved != null && saved.provider != null) {
            provCombo.setValue(saved.provider);
            // Manually trigger account loading (setOnAction doesn't fire for setValue)
            loadAccounts.run();
            if (saved.account != null) {
                Platform.runLater(() -> {
                    if (acctCombo.getItems().contains(saved.account)) {
                        acctCombo.setValue(saved.account);
                    } else if (!acctCombo.getItems().isEmpty()) {
                        acctCombo.setValue(acctCombo.getItems().get(0));
                    }
                });
            }
        } else {
            // No saved config — auto-select Cloudflare if it's the default
            provCombo.setValue("Cloudflare");
            loadAccounts.run();
        }

        card.getChildren().addAll(header, configSection, ipFooterContainer);
        groupsContainer.getChildren().add(card);
    }

    // ─── Group persistence ───

    private void scheduleAutoSave() {
        autoSaveDebounce.playFromStart();
    }

    private void saveGroupsToVault() {
        if (vaultService == null || vaultService.getCurrentVault() == null) return;
        try {
            List<SpfGroupData> groups = new ArrayList<>();
            for (javafx.scene.Node node : groupsContainer.getChildren()) {
                if (!(node instanceof VBox card) || !"spf-group".equals(card.getUserData())) continue;
                SpfGroupData data = extractGroupData(card);
                if (data != null) groups.add(data);
            }
            String json = JSON.writeValueAsString(groups);
            vaultService.getCurrentVault().getSettings().setSavedSpfGroups(json);
            vaultService.saveCurrentVault();
            log.debug("Auto-saved {} SPF groups", groups.size());
        } catch (Exception e) {
            log.warn("Failed to auto-save SPF groups", e);
        }
    }

    private SpfGroupData extractGroupData(VBox card) {
        SpfGroupData data = new SpfGroupData();
        // Header → nameField is first child of header HBox
        if (card.getChildren().size() < 2) return null;
        HBox header = (HBox) card.getChildren().get(0);
        for (javafx.scene.Node n : header.getChildren()) {
            if (n instanceof TextField tf) { data.name = tf.getText(); break; }
        }
        // Config section
        VBox configSection = (VBox) card.getChildren().get(1);
        // Grid is first child of configSection
        javafx.scene.layout.GridPane grid = (javafx.scene.layout.GridPane) configSection.getChildren().get(0);
        for (javafx.scene.Node n : grid.getChildren()) {
            Integer col = javafx.scene.layout.GridPane.getColumnIndex(n);
            Integer row = javafx.scene.layout.GridPane.getRowIndex(n);
            if (col == null) col = 0;
            if (row == null) row = 0;
            if (row == 1) {
                if (col == 0 && n instanceof ComboBox<?> cb) data.provider = (String) cb.getValue();
                if (col == 1 && n instanceof ComboBox<?> cb) data.account = (String) cb.getValue();
                if (col == 2 && n instanceof ComboBox<?> cb) data.domain = (String) cb.getValue();
                if (col == 3 && n instanceof HBox subBox) {
                    for (javafx.scene.Node sn : subBox.getChildren()) {
                        if (sn instanceof TextField tf) { data.subdomain = tf.getText(); break; }
                    }
                }
            }
        }
        // Policy row is second child of configSection
        HBox policyRow = (HBox) configSection.getChildren().get(1);
        int comboIdx = 0;
        for (javafx.scene.Node pn : policyRow.getChildren()) {
            if (pn instanceof VBox vb) {
                for (javafx.scene.Node vbn : vb.getChildren()) {
                    if (vbn instanceof ComboBox<?> cb) {
                        if (comboIdx == 0) data.spfPolicy = (String) cb.getValue();
                        else if (comboIdx == 1) data.dmarcPolicy = (String) cb.getValue();
                        comboIdx++;
                    }
                }
            }
        }
        // IPs from footer tags
        data.ips = new ArrayList<>();
        if (card.getChildren().size() > 2) {
            VBox footer = (VBox) card.getChildren().get(2);
            for (javafx.scene.Node fn : footer.getChildren()) {
                if (fn instanceof FlowPane fp) {
                    for (javafx.scene.Node tag : fp.getChildren()) {
                        if (tag instanceof Label l) data.ips.add(l.getText());
                    }
                }
            }
        }
        return data;
    }

    private void loadGroupsFromVault() {
        if (vaultService == null || vaultService.getCurrentVault() == null) return;
        String json = vaultService.getCurrentVault().getSettings().getSavedSpfGroups();
        if (json == null || json.isBlank()) return;

        // Don't reload if groups already exist (e.g., from auto-group)
        boolean hasGroups = groupsContainer.getChildren().stream()
                .anyMatch(n -> n instanceof VBox && "spf-group".equals(n.getUserData()));
        if (hasGroups) return;

        try {
            List<SpfGroupData> groups = JSON.readValue(json, new TypeReference<List<SpfGroupData>>() {});
            for (SpfGroupData g : groups) {
                addSpfGroupCard(g.name, g.ips != null ? g.ips : List.of(), g);
            }
            log.debug("Loaded {} saved SPF groups", groups.size());
        } catch (Exception e) {
            log.warn("Failed to load saved SPF groups", e);
        }
    }

    /**
     * Serializable data for a single SPF group card.
     */
    public static class SpfGroupData {
        public String name;
        public String provider;
        public String account;
        public String domain;
        public String subdomain;
        public String spfPolicy;
        public String dmarcPolicy;
        public boolean wipeExisting;
        public List<String> ips;
    }

    private void appendLog(String message) {
        if (message == null || message.trim().isEmpty()) return;
        String msg = message.trim();
        // Route to appropriate log level based on content
        if (msg.contains("✗") || msg.startsWith("ERROR") || msg.startsWith("FATAL")) {
            executionPanel.logError(msg);
        } else if (msg.contains("✓") || msg.contains("SUCCESS")) {
            executionPanel.logSuccess(msg);
        } else if (msg.contains("⚠") || msg.startsWith("Warning")) {
            executionPanel.logWarning(msg);
        } else {
            executionPanel.logInfo(msg);
        }

        // Update operation message
        if (currentOperation != null && !msg.startsWith("═") && !msg.isEmpty()) {
            currentOperation.setMessage(msg);
        }
    }

    /**
     * Result of SPF/DMARC operation.
     */
    public static class SpfDmarcResult {
        public String provider;
        public String domain;
        public String spfHostname;  // The subdomain/hostname used for SPF record
        public int ipsProcessed;
        public boolean spfSuccess;
        public boolean dmarcSuccess;
        public String spfRecord;
        public String dmarcRecord;
        public String spfError;
        public String dmarcError;

        public boolean isSuccess() {
            return spfSuccess || dmarcSuccess;
        }
    }
}
