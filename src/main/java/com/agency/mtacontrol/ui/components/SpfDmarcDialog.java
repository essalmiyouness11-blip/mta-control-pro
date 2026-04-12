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
import com.agency.mtacontrol.ui.theme.AppTheme;
import com.agency.mtacontrol.ui.theme.StyleUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;
import java.util.concurrent.CompletableFuture;

/**
 * Professional SPF & DMARC Configuration Dialog with modern UI design.
 *
 * Features:
 * - Modern card-based UI design with StyleUtils integration
 * - DNS provider selection with live connection status
 * - Real-time record preview with syntax highlighting
 * - OperationManager integration for background operations
 * - Progress tracking with detailed logs
 */
public class SpfDmarcDialog extends Dialog<Void> {

    private static final Logger log = LoggerFactory.getLogger(SpfDmarcDialog.class);

    // Design tokens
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
    private Button copyRecordsButton;
    private VBox scrollContent;

    // Operation tracking

    // Group mode
    private List<IpAllocation> ipAllocations;
    private CheckBox groupModeCheck;
    private CheckBox groupWipeCheck;
    private VBox singleModeContainer;
    private VBox groupsContainer;

    // Group persistence -- model-backed (not DOM-extracted)
    private static final ObjectMapper JSON = new ObjectMapper();
    private final List<SpfGroupData> groupConfigModels = new ArrayList<>();
    private final PauseTransition autoSaveDebounce = new PauseTransition(Duration.millis(400));
    // Track active futures for cancellation on close
    private final List<java.util.concurrent.Future<?>> activeFutures = new java.util.concurrent.CopyOnWriteArrayList<>();
    private volatile boolean dialogClosed = false;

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
        dialogPane.setPrefWidth(920);
        dialogPane.setPrefHeight(820);

        // Style dialog
        dialogPane.getStyleClass().add("bg-surface");

        // Auto-save: immediate save on every change (no debounce — vault save is fast)
        autoSaveDebounce.setOnFinished(e -> saveGroupsToVault());

        // Save on dialog close + cancel running operations
        setResultConverter(buttonType -> {
            cleanupOnClose();
            return null;
        });

        // Also cleanup when dialog window is hidden (covers X button, ESC, etc.)
        dialogPane.sceneProperty().addListener((obs, oldScene, newScene) -> {
            if (newScene != null) {
                newScene.windowProperty().addListener((wobs, oldW, newW) -> {
                    if (newW != null) {
                        newW.setOnHidden(we -> cleanupOnClose());
                    }
                });
            }
        });

        // Defer heavy initialization to after dialog is shown (avoids blocking FX thread)
        Platform.runLater(() -> {
            // Auto-populate SPF hostname with fresh name if empty or already used
            if (spfHostnameField != null) {
                String current = spfHostnameField.getText();
                if (current == null || current.isBlank() || RandomNameGenerator.getInstance().isUsed(current)) {
                    spfHostnameField.setText(RandomNameGenerator.getInstance().generate("SPF"));
                }
            }
            // Initial preview
            updatePreview();
        });
    }

    // =========================================================================
    // UI Construction
    // =========================================================================

    private BorderPane buildContent() {
        BorderPane root = new BorderPane();
        root.getStyleClass().add("bg-surface");

        // TOP: Modern header with stat cards
        root.setTop(buildHeader());

        // CENTER: Scrollable content area
        ScrollPane scrollPane = new ScrollPane();
        scrollPane.setFitToWidth(true);
        scrollPane.getStyleClass().add("scroll-transparent");

        scrollContent = new VBox(AppTheme.SPACING_LG);
        scrollContent.setPadding(new Insets(AppTheme.SPACING_XL));
        scrollContent.getStyleClass().add("bg-surface");

        // Toolbar section
        HBox toolbar = buildToolbar();

        // Single mode container
        singleModeContainer = new VBox(AppTheme.SPACING_LG);
        singleModeContainer.getChildren().addAll(
                buildProviderCard(),
                buildSpfCard(),
                buildDmarcCard(),
                buildARecordsCard(),
                buildRecordPreview(),
                buildIpListCard()
        );

        // Group mode container
        groupsContainer = new VBox(AppTheme.SPACING_LG);
        groupsContainer.setVisible(false);
        groupsContainer.setManaged(false);

        // Group toolbar (inside groupsContainer)
        HBox groupToolbar = buildGroupToolbar();
        groupsContainer.getChildren().add(groupToolbar);

        // Toggle visibility + auto-load saved groups
        groupModeCheck.selectedProperty().addListener((obs, old, val) -> {
            singleModeContainer.setVisible(!val);
            singleModeContainer.setManaged(!val);
            groupsContainer.setVisible(val);
            groupsContainer.setManaged(val);
            if (val) loadGroupsFromVault();
        });

        scrollContent.getChildren().addAll(toolbar, singleModeContainer, groupsContainer);

        scrollPane.setContent(scrollContent);
        root.setCenter(scrollPane);

        // BOTTOM: Pinned action bar
        root.setBottom(buildActionBar());

        return root;
    }

    private VBox buildHeader() {
        VBox headerContainer = new VBox(0);
        headerContainer.getStyleClass().add("dialog-header");

        // Top row: icon + title + badge
        HBox titleRow = new HBox(AppTheme.SPACING_MD);
        titleRow.setAlignment(Pos.CENTER_LEFT);
        titleRow.setPadding(new Insets(AppTheme.SPACING_XL, AppTheme.SPACING_XXL, AppTheme.SPACING_SM, AppTheme.SPACING_XXL));

        // Left accent bar
        Region accent = new Region();
        accent.setMinWidth(4);
        accent.setMaxWidth(4);
        accent.setMinHeight(40);
        accent.setStyle("-fx-background-color: " + COLOR_PRIMARY + "; -fx-background-radius: 2;");

        FontIcon icon = new FontIcon(FontAwesomeSolid.SHIELD_ALT);
        icon.setIconSize(26);
        icon.setIconColor(Color.web(COLOR_PRIMARY));

        VBox titleBox = new VBox(2);
        Label title = new Label("SPF & DMARC Configuration");
        title.getStyleClass().add("label-title");

        Label subtitle = new Label("Configure email authentication records for your infrastructure");
        subtitle.getStyleClass().add("label-caption");
        titleBox.getChildren().addAll(title, subtitle);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Label ipBadge = new Label(publicIps.size() + " IPs");
        ipBadge.setStyle(
                "-fx-background-color: " + COLOR_PRIMARY + "; -fx-text-fill: white;" +
                "-fx-padding: 6 14; -fx-background-radius: 16;" +
                "-fx-font-size: " + (int) AppTheme.FONT_SM + "px; -fx-font-weight: 700;");

        titleRow.getChildren().addAll(accent, icon, titleBox, spacer, ipBadge);

        // Stat mini-cards row
        HBox statsRow = new HBox(AppTheme.SPACING_MD);
        statsRow.setAlignment(Pos.CENTER_LEFT);
        statsRow.setPadding(new Insets(AppTheme.SPACING_SM, AppTheme.SPACING_XXL, AppTheme.SPACING_LG, AppTheme.SPACING_XXL));

        statsRow.getChildren().addAll(
                buildStatCard(String.valueOf(publicIps.size()), "IPs", FontAwesomeSolid.SERVER, COLOR_PRIMARY),
                buildStatCard(String.valueOf(countGroups()), "Groups", FontAwesomeSolid.LAYER_GROUP, AppTheme.ACCENT),
                buildStatCard(String.valueOf(countDomains()), "Domains", FontAwesomeSolid.GLOBE, COLOR_SUCCESS),
                buildStatCard("Ready", "Status", FontAwesomeSolid.CHECK_CIRCLE, COLOR_SUCCESS)
        );

        headerContainer.getChildren().addAll(titleRow, statsRow);
        return headerContainer;
    }

    private VBox buildStatCard(String value, String label, FontAwesomeSolid iconCode, String color) {
        VBox card = new VBox(2);
        card.setAlignment(Pos.CENTER);
        card.setPadding(new Insets(AppTheme.SPACING_SM, AppTheme.SPACING_LG, AppTheme.SPACING_SM, AppTheme.SPACING_LG));
        card.getStyleClass().add("card-interactive");
        card.setMinWidth(90);

        FontIcon statIcon = new FontIcon(iconCode);
        statIcon.setIconSize(14);
        statIcon.setIconColor(Color.web(color));

        Label valueLabel = new Label(value);
        valueLabel.getStyleClass().add("label-subtitle");

        Label nameLabel = new Label(label);
        nameLabel.getStyleClass().add("label-helper");

        card.getChildren().addAll(statIcon, valueLabel, nameLabel);

        return card;
    }

    private HBox buildToolbar() {
        HBox toolbar = new HBox(AppTheme.SPACING_MD);
        toolbar.setAlignment(Pos.CENTER_LEFT);
        toolbar.setPadding(new Insets(AppTheme.SPACING_MD, AppTheme.SPACING_LG, AppTheme.SPACING_MD, AppTheme.SPACING_LG));
        toolbar.getStyleClass().add("section-box");

        // Group mode toggle
        groupModeCheck = new CheckBox("Group Mode");
        groupModeCheck.getStyleClass().add("styled-checkbox");
        groupModeCheck.setTooltip(new Tooltip("Split IPs into separate SPF/DMARC configurations per group"));

        // Vertical divider
        Separator divider = new Separator(javafx.geometry.Orientation.VERTICAL);
        divider.getStyleClass().add("separator-line-vertical");
        divider.setPrefHeight(24);

        Label modeHint = new Label("Configure all IPs under a single SPF/DMARC record, or split into groups");
        modeHint.getStyleClass().add("label-helper");

        toolbar.getChildren().addAll(groupModeCheck, divider, modeHint);
        return toolbar;
    }

    private HBox buildGroupToolbar() {
        HBox toolbar = new HBox(AppTheme.SPACING_SM);
        toolbar.setAlignment(Pos.CENTER_LEFT);
        toolbar.setPadding(new Insets(AppTheme.SPACING_SM, 0, AppTheme.SPACING_SM, 0));

        Button autoGroupBtn = new Button("Auto-Group");
        FontIcon autoGroupIcon = new FontIcon(FontAwesomeSolid.MAGIC);
        autoGroupIcon.setIconSize(13);
        autoGroupBtn.setGraphic(autoGroupIcon);
        StyleUtils.applyAccentButton(autoGroupBtn);
        autoGroupBtn.setOnAction(e -> autoGroupSpf());

        Button addGroupBtn = new Button("Add Group");
        FontIcon addGroupIcon = new FontIcon(FontAwesomeSolid.PLUS);
        addGroupIcon.setIconSize(13);
        addGroupBtn.setGraphic(addGroupIcon);
        StyleUtils.applySuccessButton(addGroupBtn);
        addGroupBtn.setOnAction(e -> { addSpfGroup(); scheduleAutoSave(); });

        Separator divider = new Separator(javafx.geometry.Orientation.VERTICAL);
        divider.getStyleClass().add("separator-line-vertical");
        divider.setPrefHeight(24);

        groupWipeCheck = new CheckBox("Wipe existing records before apply");
        groupWipeCheck.getStyleClass().addAll("styled-checkbox", "label-error");
        groupWipeCheck.setTooltip(new Tooltip("Delete ALL existing A and TXT records on each domain before applying new SPF/DMARC records"));

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        toolbar.getChildren().addAll(autoGroupBtn, addGroupBtn, divider, groupWipeCheck, spacer);
        return toolbar;
    }

    private VBox buildProviderCard() {
        VBox section = StyleUtils.createSectionBox("DNS Provider", FontAwesomeSolid.CLOUD);

        // Provider + Account row
        providerCombo = new ComboBox<>(FXCollections.observableArrayList("Cloudflare", "GoDaddy", "Namecheap", "DeSec"));
        providerCombo.setPromptText("Select DNS provider");
        providerCombo.setMaxWidth(Double.MAX_VALUE);
        providerCombo.setOnAction(e -> onProviderChanged());
        StyleUtils.applyComboBox(providerCombo);

        accountCombo = new ComboBox<>();
        accountCombo.setPromptText("Select account");
        accountCombo.setMaxWidth(Double.MAX_VALUE);
        accountCombo.setOnAction(e -> onAccountChanged());
        StyleUtils.applyComboBox(accountCombo);

        HBox providerRow = new HBox(AppTheme.SPACING_MD);
        providerRow.setAlignment(Pos.CENTER_LEFT);

        VBox provBox = new VBox(4);
        Label provLabel = new Label("Provider");
        provLabel.getStyleClass().add("label-field");
        provBox.getChildren().addAll(provLabel, providerCombo);
        HBox.setHgrow(provBox, Priority.ALWAYS);

        VBox acctBox = new VBox(4);
        Label acctLabel = new Label("Account");
        acctLabel.getStyleClass().add("label-field");
        acctBox.getChildren().addAll(acctLabel, accountCombo);
        HBox.setHgrow(acctBox, Priority.ALWAYS);

        providerRow.getChildren().addAll(provBox, acctBox);

        // Domain row + connection status
        domainCombo = new ComboBox<>();
        domainCombo.setPromptText("Select domain");
        domainCombo.setMaxWidth(Double.MAX_VALUE);
        domainCombo.setOnAction(e -> updatePreview());
        StyleUtils.applyComboBox(domainCombo);

        VBox domBox = new VBox(4);
        Label domLabel = new Label("Domain");
        domLabel.getStyleClass().add("label-field");
        domBox.getChildren().addAll(domLabel, domainCombo);

        HBox statusBox = new HBox(6);
        statusBox.setAlignment(Pos.CENTER_LEFT);
        statusBox.setPadding(new Insets(AppTheme.SPACING_SM, 0, 0, 0));
        connectionStatusIcon = new Label();
        connectionStatusText = new Label("Select a provider to begin");
        connectionStatusText.getStyleClass().add("label-caption");
        statusBox.getChildren().addAll(connectionStatusIcon, connectionStatusText);

        HBox domainRow = new HBox(AppTheme.SPACING_MD);
        domainRow.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(domBox, Priority.ALWAYS);
        domainRow.getChildren().addAll(domBox, statusBox);

        section.getChildren().addAll(providerRow, domainRow);
        return section;
    }

    private VBox buildSpfCard() {
        VBox section = StyleUtils.createSectionBox("SPF Record", FontAwesomeSolid.ENVELOPE);

        // Enable toggle
        enableSpfCheckbox = new CheckBox("Enable SPF Record");
        enableSpfCheckbox.setSelected(true);
        enableSpfCheckbox.getStyleClass().add("styled-checkbox");
        enableSpfCheckbox.setOnAction(e -> updatePreview());

        // Hostname row
        HBox hostnameRow = new HBox(AppTheme.SPACING_SM);
        hostnameRow.setAlignment(Pos.CENTER_LEFT);

        VBox hostnameBox = new VBox(4);
        Label hostnameLabel = new Label("Record Name");
        hostnameLabel.getStyleClass().add("label-field");

        spfHostnameField = new TextField();
        spfHostnameField.setPromptText("mail, smtp, or leave empty");
        spfHostnameField.setPrefWidth(180);
        StyleUtils.applyTextField(spfHostnameField);
        com.agency.mtacontrol.util.DnsShortcodeProcessor.attach(spfHostnameField, "SPF");
        spfHostnameField.textProperty().addListener((obs, oldVal, newVal) -> {
            if (newVal != null && !newVal.isEmpty()) {
                useRootCheckbox.setSelected(false);
            }
            updatePreview();
        });

        hostnameBox.getChildren().addAll(hostnameLabel, spfHostnameField);

        useRootCheckbox = new CheckBox("Use @ (root)");
        useRootCheckbox.getStyleClass().add("styled-checkbox");
        useRootCheckbox.setSelected(true);
        useRootCheckbox.setOnAction(e -> {
            if (useRootCheckbox.isSelected()) spfHostnameField.setText("");
            updatePreview();
        });

        Button randomHostnameBtn = new Button("Random");
        FontIcon randomIcon = new FontIcon(FontAwesomeSolid.DICE);
        randomIcon.setIconSize(12);
        randomHostnameBtn.setGraphic(randomIcon);
        StyleUtils.applySuccessButton(randomHostnameBtn);
        randomHostnameBtn.setTooltip(new Tooltip("Generate random hostname"));
        randomHostnameBtn.setOnAction(e -> {
            com.agency.mtacontrol.util.DnsShortcodeProcessor.generateIntoField(spfHostnameField, "SPF");
            useRootCheckbox.setSelected(false);
        });

        Button regenerateBtn = new Button();
        FontIcon refreshIcon = new FontIcon(FontAwesomeSolid.SYNC_ALT);
        refreshIcon.setIconSize(12);
        regenerateBtn.setGraphic(refreshIcon);
        StyleUtils.applyGhostButton(regenerateBtn);
        regenerateBtn.setTooltip(new Tooltip("Generate new random name"));
        regenerateBtn.setOnAction(e -> {
            com.agency.mtacontrol.util.DnsShortcodeProcessor.generateIntoField(spfHostnameField, "SPF");
            useRootCheckbox.setSelected(false);
        });

        hostnameRow.getChildren().addAll(hostnameBox, randomHostnameBtn, regenerateBtn, useRootCheckbox);

        // Include options
        HBox optionsRow = new HBox(AppTheme.SPACING_XL);
        optionsRow.setAlignment(Pos.CENTER_LEFT);
        optionsRow.setPadding(new Insets(AppTheme.SPACING_SM, 0, 0, 0));

        includeACheckbox = new CheckBox("Include A record");
        includeACheckbox.getStyleClass().add("styled-checkbox");
        includeACheckbox.setOnAction(e -> updatePreview());

        includeMxCheckbox = new CheckBox("Include MX servers");
        includeMxCheckbox.getStyleClass().add("styled-checkbox");
        includeMxCheckbox.setOnAction(e -> updatePreview());

        optionsRow.getChildren().addAll(includeACheckbox, includeMxCheckbox);

        // Policy
        HBox policyRow = new HBox(AppTheme.SPACING_MD);
        policyRow.setAlignment(Pos.CENTER_LEFT);

        VBox policyBox = new VBox(4);
        Label policyLabel = new Label("SPF Policy");
        policyLabel.getStyleClass().add("label-field");

        spfPolicyCombo = new ComboBox<>(FXCollections.observableArrayList(
                "-all (Fail - Strict)",
                "~all (SoftFail - Recommended)",
                "?all (Neutral)"
        ));
        spfPolicyCombo.setValue("~all (SoftFail - Recommended)");
        spfPolicyCombo.setMaxWidth(Double.MAX_VALUE);
        spfPolicyCombo.setOnAction(e -> updatePreview());
        StyleUtils.applyComboBox(spfPolicyCombo);
        policyBox.getChildren().addAll(policyLabel, spfPolicyCombo);
        HBox.setHgrow(policyBox, Priority.ALWAYS);

        policyRow.getChildren().add(policyBox);

        section.getChildren().addAll(enableSpfCheckbox, hostnameRow, optionsRow, policyRow);
        return section;
    }

    private VBox buildDmarcCard() {
        VBox section = StyleUtils.createSectionBox("DMARC Record", FontAwesomeSolid.CHECK_DOUBLE);

        // Enable toggle
        enableDmarcCheckbox = new CheckBox("Enable DMARC Record");
        enableDmarcCheckbox.setSelected(true);
        enableDmarcCheckbox.getStyleClass().add("styled-checkbox");
        enableDmarcCheckbox.setOnAction(e -> updatePreview());

        // Policy + Percentage row
        HBox policyRow = new HBox(AppTheme.SPACING_MD);
        policyRow.setAlignment(Pos.CENTER_LEFT);

        VBox policyBox = new VBox(4);
        Label policyLabel = new Label("DMARC Policy");
        policyLabel.getStyleClass().add("label-field");
        dmarcPolicyCombo = new ComboBox<>(FXCollections.observableArrayList(
                "reject (Strict)", "quarantine (Medium)", "none (Monitor)"
        ));
        dmarcPolicyCombo.setValue("reject (Strict)");
        dmarcPolicyCombo.setMaxWidth(Double.MAX_VALUE);
        dmarcPolicyCombo.setOnAction(e -> updatePreview());
        StyleUtils.applyComboBox(dmarcPolicyCombo);
        policyBox.getChildren().addAll(policyLabel, dmarcPolicyCombo);
        HBox.setHgrow(policyBox, Priority.ALWAYS);

        VBox pctBox = new VBox(4);
        Label pctLabel = new Label("Apply %");
        pctLabel.getStyleClass().add("label-field");
        dmarcPctSpinner = new Spinner<>(0, 100, 100, 10);
        dmarcPctSpinner.setPrefWidth(90);
        dmarcPctSpinner.valueProperty().addListener((obs, oldVal, newVal) -> updatePreview());
        pctBox.getChildren().addAll(pctLabel, dmarcPctSpinner);

        VBox subBox = new VBox(4);
        Label subLabel = new Label("Subdomain Policy");
        subLabel.getStyleClass().add("label-field");
        subdomainPolicyCombo = new ComboBox<>(FXCollections.observableArrayList(
                "(inherit)", "reject", "quarantine", "none"
        ));
        subdomainPolicyCombo.setValue("(inherit)");
        subdomainPolicyCombo.setMaxWidth(Double.MAX_VALUE);
        subdomainPolicyCombo.setOnAction(e -> updatePreview());
        StyleUtils.applyComboBox(subdomainPolicyCombo);
        subBox.getChildren().addAll(subLabel, subdomainPolicyCombo);
        HBox.setHgrow(subBox, Priority.ALWAYS);

        policyRow.getChildren().addAll(policyBox, pctBox, subBox);

        // Reports row
        HBox reportsRow = new HBox(AppTheme.SPACING_MD);
        reportsRow.setAlignment(Pos.CENTER_LEFT);

        VBox ruaBox = new VBox(4);
        Label ruaLabel = new Label("Aggregate Reports (rua)");
        ruaLabel.getStyleClass().add("label-field");
        ruaEmailField = new TextField();
        ruaEmailField.setPromptText("dmarc-reports@domain.com");
        ruaEmailField.setMaxWidth(Double.MAX_VALUE);
        ruaEmailField.textProperty().addListener((obs, oldVal, newVal) -> updatePreview());
        StyleUtils.applyTextField(ruaEmailField);
        ruaBox.getChildren().addAll(ruaLabel, ruaEmailField);
        HBox.setHgrow(ruaBox, Priority.ALWAYS);

        VBox rufBox = new VBox(4);
        Label rufLabel = new Label("Forensic Reports (ruf)");
        rufLabel.getStyleClass().add("label-field");
        rufEmailField = new TextField();
        rufEmailField.setPromptText("(optional)");
        rufEmailField.setMaxWidth(Double.MAX_VALUE);
        rufEmailField.textProperty().addListener((obs, oldVal, newVal) -> updatePreview());
        StyleUtils.applyTextField(rufEmailField);
        rufBox.getChildren().addAll(rufLabel, rufEmailField);
        HBox.setHgrow(rufBox, Priority.ALWAYS);

        reportsRow.getChildren().addAll(ruaBox, rufBox);

        section.getChildren().addAll(enableDmarcCheckbox, policyRow, reportsRow);
        return section;
    }

    private VBox buildRecordPreview() {
        VBox previewCard = new VBox(AppTheme.SPACING_SM);
        previewCard.setPadding(new Insets(AppTheme.SPACING_LG));
        previewCard.setStyle(
                "-fx-background-color: " + AppTheme.DARK_BG + ";" +
                "-fx-border-color: " + AppTheme.DARK_BG_TERTIARY + ";");
        previewCard.getStyleClass().add("card-flat");

        Label previewTitle = new Label("Record Preview");
        previewTitle.setStyle("-fx-text-fill: " + AppTheme.DARK_ACCENT + ";");
        previewTitle.getStyleClass().add("label-field");

        spfPreviewLabel = new Label();
        spfPreviewLabel.setWrapText(true);
        spfPreviewLabel.setStyle("-fx-text-fill: " + AppTheme.DARK_PRIMARY + "; -fx-padding: 6 0 2 0;");
        spfPreviewLabel.getStyleClass().add("mono");
        spfPreviewLabel.setMaxWidth(Double.MAX_VALUE);

        Separator sep = new Separator();
        sep.getStyleClass().add("separator-line");

        dmarcPreviewLabel = new Label();
        dmarcPreviewLabel.setWrapText(true);
        dmarcPreviewLabel.setStyle("-fx-text-fill: " + AppTheme.DARK_WARNING + "; -fx-padding: 2 0 4 0;");
        dmarcPreviewLabel.getStyleClass().add("mono");
        dmarcPreviewLabel.setMaxWidth(Double.MAX_VALUE);

        previewCard.getChildren().addAll(previewTitle, spfPreviewLabel, sep, dmarcPreviewLabel);
        return previewCard;
    }

    private VBox buildARecordsCard() {
        VBox section = StyleUtils.createSectionBox("A Records & Options", FontAwesomeSolid.SERVER);

        // Wipe checkbox (was in provider card before)
        wipeExistingRecordsCheckbox = new CheckBox("Wipe existing A and TXT records before apply");
        wipeExistingRecordsCheckbox.setSelected(false);
        wipeExistingRecordsCheckbox.setTooltip(new Tooltip("Delete ALL existing records on the domain before creating new ones"));
        wipeExistingRecordsCheckbox.getStyleClass().addAll("styled-checkbox", "label-error");

        HBox aRecordRow = new HBox(AppTheme.SPACING_MD);
        aRecordRow.setAlignment(Pos.CENTER_LEFT);

        addARecordsCheckbox = new CheckBox("Add A records");
        addARecordsCheckbox.setSelected(true);
        addARecordsCheckbox.getStyleClass().add("styled-checkbox");

        ComboBox<String> aRecordModeCombo = new ComboBox<>();
        aRecordModeCombo.getItems().addAll("All IPs", "Custom count");
        aRecordModeCombo.setValue("All IPs");
        StyleUtils.applyComboBox(aRecordModeCombo);

        Spinner<Integer> aRecordCountSpinner = new Spinner<>(1, Math.max(1, publicIps.size()), publicIps.size());
        aRecordCountSpinner.setPrefWidth(90);
        aRecordCountSpinner.setEditable(true);
        aRecordCountSpinner.setVisible(false);
        aRecordCountSpinner.setManaged(false);

        Label aRecordInfo = new Label(publicIps.size() + " A records");
        aRecordInfo.getStyleClass().add("label-caption");

        aRecordModeCombo.setOnAction(e -> {
            boolean custom = "Custom count".equals(aRecordModeCombo.getValue());
            aRecordCountSpinner.setVisible(custom);
            aRecordCountSpinner.setManaged(custom);
            aRecordInfo.setText(custom ? aRecordCountSpinner.getValue() + " of " + publicIps.size() + " IPs" : publicIps.size() + " A records");
        });

        aRecordCountSpinner.valueProperty().addListener((o, ov, nv) ->
            aRecordInfo.setText(nv + " of " + publicIps.size() + " IPs"));

        addARecordsCheckbox.selectedProperty().addListener((o, ov, nv) -> {
            aRecordModeCombo.setDisable(!nv);
            aRecordInfo.setText(nv ? publicIps.size() + " A records" : "Disabled");
        });

        aRecordRow.getChildren().addAll(addARecordsCheckbox, aRecordModeCombo, aRecordCountSpinner, aRecordInfo);
        section.getChildren().addAll(aRecordRow, wipeExistingRecordsCheckbox);
        return section;
    }

    private VBox buildIpListCard() {
        VBox section = StyleUtils.createSectionBox("IP Addresses (" + publicIps.size() + ")", FontAwesomeSolid.NETWORK_WIRED);

        // Collapsible IP list — hidden by default (72 labels is heavy)
        FlowPane ipFlow = new FlowPane(6, 6);
        ipFlow.setPadding(new Insets(AppTheme.SPACING_SM, 0, 0, 0));
        ipFlow.setVisible(false);
        ipFlow.setManaged(false);

        Button toggleBtn = new Button("Show IPs");
        FontIcon eyeIcon = new FontIcon(FontAwesomeSolid.EYE);
        eyeIcon.setIconSize(12);
        toggleBtn.setGraphic(eyeIcon);
        StyleUtils.applySecondaryButton(toggleBtn);
        toggleBtn.setOnAction(e -> {
            boolean show = !ipFlow.isVisible();
            ipFlow.setVisible(show);
            ipFlow.setManaged(show);
            toggleBtn.setText(show ? "Hide IPs" : "Show IPs");
            // Lazy-load IP badges on first expand
            if (show && ipFlow.getChildren().isEmpty()) {
                for (String ip : publicIps) {
                    Label ipBadge = new Label(ip);
                    ipBadge.getStyleClass().addAll("chip", "mono");
                    ipFlow.getChildren().add(ipBadge);
                }
            }
        });

        Label countLabel = new Label(publicIps.size() + " IP addresses assigned");
        countLabel.getStyleClass().add("label-caption");

        HBox headerRow = new HBox(AppTheme.SPACING_MD);
        headerRow.setAlignment(Pos.CENTER_LEFT);
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        headerRow.getChildren().addAll(countLabel, spacer, toggleBtn);

        section.getChildren().addAll(headerRow, ipFlow);
        return section;
    }

    private HBox buildActionBar() {
        HBox actionBar = new HBox(AppTheme.SPACING_SM);
        actionBar.setAlignment(Pos.CENTER_LEFT);
        actionBar.setPadding(new Insets(AppTheme.SPACING_MD, AppTheme.SPACING_XL, AppTheme.SPACING_MD, AppTheme.SPACING_XL));
        actionBar.getStyleClass().add("dialog-footer");

        // Regenerate All Names
        Button regenAllBtn = new Button("Regenerate Names");
        FontIcon regenIcon = new FontIcon(FontAwesomeSolid.SYNC_ALT);
        regenIcon.setIconSize(12);
        regenAllBtn.setGraphic(regenIcon);
        StyleUtils.applyAccentButton(regenAllBtn);
        regenAllBtn.setTooltip(new Tooltip("Generate fresh unique names for ALL SPF subdomains"));
        regenAllBtn.setOnAction(e -> regenerateAllSpfNames());

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        // Copy Records
        copyRecordsButton = new Button("Copy Records");
        FontIcon copyIcon = new FontIcon(FontAwesomeSolid.COPY);
        copyIcon.setIconSize(13);
        copyRecordsButton.setGraphic(copyIcon);
        StyleUtils.applySecondaryButton(copyRecordsButton);
        copyRecordsButton.setOnAction(e -> copyRecordsToClipboard());

        // Apply button — routes straight through the unified runner. The
        // legacy in-dialog execution panel + background/pause controls have
        // been retired; the runner owns pause/stop/retry for every operation.
        applyButton = new Button("Apply Records");
        FontIcon applyIcon = new FontIcon(FontAwesomeSolid.CHECK);
        applyIcon.setIconSize(13);
        applyButton.setGraphic(applyIcon);
        StyleUtils.applyPrimaryButton(applyButton);
        applyButton.setOnAction(e -> launchInAdvancedRunner());

        actionBar.getChildren().addAll(regenAllBtn, spacer, copyRecordsButton, applyButton);
        return actionBar;
    }

    /**
     * Build a {@link SpfDmarcOperation.Input} from the current form state
     * (supports both single mode and group mode) and launch the unified
     * {@link com.agency.mtacontrol.service.operation.view.OperationRunnerView}.
     * Closes this dialog once the runner takes over.
     */
    private void launchInAdvancedRunner() {
        boolean isGroupMode = groupModeCheck != null && groupModeCheck.isSelected();
        List<com.agency.mtacontrol.service.operation.impl.SpfDmarcOperation.GroupRequest> groups = new ArrayList<>();

        if (isGroupMode) {
            List<SpfGroupData> validGroups = groupConfigModels.stream()
                    .filter(g -> g.provider != null && g.account != null && g.domain != null)
                    .toList();
            if (validGroups.isEmpty()) {
                ToastNotification.warning("No valid group configurations found.");
                return;
            }
            for (SpfGroupData gc : validGroups) {
                Credentials creds = getCredentials(gc.provider, gc.account);
                if (creds == null) continue;
                com.agency.mtacontrol.service.operation.impl.SpfDmarcOperation.GroupRequest r =
                        new com.agency.mtacontrol.service.operation.impl.SpfDmarcOperation.GroupRequest();
                r.name = gc.name != null ? gc.name : "Group";
                r.provider = gc.provider;
                r.credentials = creds;
                r.domain = gc.domain;
                r.subdomain = gc.subdomain != null && !gc.subdomain.isBlank()
                        ? gc.subdomain : r.name.toLowerCase();
                r.ips = gc.ips != null && !gc.ips.isEmpty() ? new ArrayList<>(gc.ips) : new ArrayList<>(publicIps);
                r.addARecords = gc.addARecords;
                r.aRecordLimit = gc.addARecords && !gc.allIpsForARecords ? gc.aRecordCount : Integer.MAX_VALUE;
                r.wipeExisting = gc.wipeExisting;
                fillSharedOptions(r);
                groups.add(r);
            }
        } else {
            String provider = providerCombo.getValue();
            String accountLabel = accountCombo.getValue();
            String domain = domainCombo.getValue();
            if (provider == null || accountLabel == null || domain == null) {
                ToastNotification.warning("Please select a provider, account, and domain");
                return;
            }
            Credentials creds = getCredentials(provider, accountLabel);
            if (creds == null) {
                ToastNotification.warning("Could not find credentials for " + accountLabel);
                return;
            }
            com.agency.mtacontrol.service.operation.impl.SpfDmarcOperation.GroupRequest r =
                    new com.agency.mtacontrol.service.operation.impl.SpfDmarcOperation.GroupRequest();
            r.name = domain;
            r.provider = provider;
            r.credentials = creds;
            r.domain = domain;
            r.subdomain = getSpfHostname();
            r.ips = new ArrayList<>(publicIps);
            r.addARecords = addARecordsCheckbox.isSelected();
            r.wipeExisting = wipeExistingRecordsCheckbox.isSelected();
            fillSharedOptions(r);
            groups.add(r);
        }

        if (groups.isEmpty()) {
            ToastNotification.warning("No groups with valid credentials to apply");
            return;
        }

        com.agency.mtacontrol.service.operation.impl.SpfDmarcOperation.Input input =
                new com.agency.mtacontrol.service.operation.impl.SpfDmarcOperation.Input();
        input.groups = groups;

        com.agency.mtacontrol.service.operation.impl.SpfDmarcOperation op =
                new com.agency.mtacontrol.service.operation.impl.SpfDmarcOperation(
                        spfDmarcService,
                        (provider, creds) -> createDnsProvider(provider, creds,
                                groups.stream().filter(g -> g.provider.equals(provider))
                                        .findFirst().map(g -> g.domain).orElse("")));

        javafx.scene.Node owner = getDialogPane();
        com.agency.mtacontrol.service.operation.view.OperationLaunchSupport.launch(owner, op, input);
        close();
    }

    /** Copy the global SPF/DMARC form options into a group request. */
    private void fillSharedOptions(com.agency.mtacontrol.service.operation.impl.SpfDmarcOperation.GroupRequest r) {
        r.enableSpf = enableSpfCheckbox.isSelected();
        r.enableDmarc = enableDmarcCheckbox.isSelected();
        r.includeA = includeACheckbox.isSelected();
        r.includeMx = includeMxCheckbox.isSelected();
        r.spfPolicy = getSpfPolicyValue();
        r.dmarcPolicy = getDmarcPolicyValue();
        r.ruaEmail = ruaEmailField.getText().trim().isEmpty() ? null : ruaEmailField.getText().trim();
        r.rufEmail = rufEmailField.getText().trim().isEmpty() ? null : rufEmailField.getText().trim();
        r.dmarcPct = dmarcPctSpinner.getValue();
        r.subdomainPolicy = getSubdomainPolicyValue();
    }

    // =========================================================================
    // Helper stat methods for header
    // =========================================================================

    private int countGroups() {
        return groupConfigModels.size();
    }

    private int countDomains() {
        Set<String> domains = new HashSet<>();
        for (SpfGroupData g : groupConfigModels) {
            if (g.domain != null) domains.add(g.domain);
        }
        return Math.max(domains.size(), domainCombo != null && domainCombo.getValue() != null ? 1 : 0);
    }

    // =========================================================================
    // Event handlers (unchanged business logic)
    // =========================================================================

    private void onProviderChanged() {
        String provider = providerCombo.getValue();
        if (provider == null) return;

        accountCombo.getItems().clear();
        domainCombo.getItems().clear();
        updateConnectionStatus("pending", "Select an account");

        // A-records and wipe are always available (in their own card now)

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
                connectionStatusText.getStyleClass().add("text-success");
            }
            case "error" -> {
                icon.setIconCode(FontAwesomeSolid.TIMES_CIRCLE);
                icon.setIconColor(Color.web(COLOR_DANGER));
                connectionStatusText.getStyleClass().add("text-danger");
            }
            case "warning" -> {
                icon.setIconCode(FontAwesomeSolid.EXCLAMATION_TRIANGLE);
                icon.setIconColor(Color.web(COLOR_WARNING));
                connectionStatusText.getStyleClass().add("text-warning");
            }
            case "loading" -> {
                icon.setIconCode(FontAwesomeSolid.SPINNER);
                icon.setIconColor(Color.web(COLOR_PRIMARY));
                connectionStatusText.getStyleClass().add("text-primary-color");
            }
            default -> {
                icon.setIconCode(FontAwesomeSolid.INFO_CIRCLE);
                icon.setIconColor(Color.web(COLOR_MUTED));
                connectionStatusText.setStyle("-fx-text-fill: " + COLOR_MUTED + ";");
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
            spfPreviewLabel.setStyle("-fx-text-fill: " + AppTheme.DARK_PRIMARY + "; -fx-padding: 6 0 2 0;");
        } else {
            spfPreviewLabel.setText("(SPF record disabled)");
            spfPreviewLabel.setStyle("-fx-text-fill: " + AppTheme.textSecondary() + "; -fx-padding: 6 0 2 0;");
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
            dmarcPreviewLabel.setStyle("-fx-text-fill: " + AppTheme.DARK_WARNING + "; -fx-padding: 2 0 4 0;");
        } else {
            dmarcPreviewLabel.setText("(DMARC record disabled)");
            dmarcPreviewLabel.setStyle("-fx-text-fill: " + AppTheme.textSecondary() + "; -fx-padding: 2 0 4 0;");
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

    /**
     * Regenerate ALL SPF name fields -- single-mode hostname + all group subdomains.
     */
    private volatile boolean suppressAutoSave = false;

    private void regenerateAllSpfNames() {
        // Suppress auto-save during batch update to avoid N vault writes
        suppressAutoSave = true;

        CompletableFuture.supplyAsync(() -> {
            // Generate all names on background thread (synchronized RandomNameGenerator)
            var gen = com.agency.mtacontrol.util.RandomNameGenerator.getInstance();
            Map<SpfGroupData, String> newNames = new LinkedHashMap<>();
            String singleName = gen.generate("SPF");
            for (SpfGroupData model : groupConfigModels) {
                newNames.put(model, gen.generate("SPF"));
            }
            return Map.entry(singleName, newNames);
        }).thenAcceptAsync(result -> {
            // Apply to UI on FX thread (single batch update)
            String singleName = result.getKey();
            Map<SpfGroupData, String> groupNames = result.getValue();

            // Single-mode hostname
            if (spfHostnameField != null) {
                spfHostnameField.setText(singleName);
            }

            // Group subdomains — update model + UI
            for (var entry : groupNames.entrySet()) {
                entry.getKey().subdomain = entry.getValue();
            }
            if (groupsContainer != null) {
                for (javafx.scene.Node child : groupsContainer.getChildren()) {
                    if (child instanceof VBox groupCard && groupCard.getUserData() instanceof SpfGroupData cardModel) {
                        String newName = groupNames.get(cardModel);
                        if (newName != null) {
                            groupCard.lookupAll(".text-field").forEach(node -> {
                                if (node instanceof TextField tf && "spf-subdomain".equals(tf.getUserData())) {
                                    tf.setText(newName);
                                }
                            });
                        }
                    }
                }
            }

            // Re-enable auto-save + single save at the end
            suppressAutoSave = false;
            saveGroupsToVault();
            updatePreview();

            int count = 1 + groupNames.size();
            ToastNotification.success("Regenerated " + count + " SPF names");
        }, Platform::runLater);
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

        // Clear existing group cards and model
        groupsContainer.getChildren().removeIf(n -> n instanceof VBox && n.getUserData() != null);
        groupConfigModels.clear();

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
        // Create or reuse model
        SpfGroupData model = saved != null ? saved : new SpfGroupData();
        if (saved == null) {
            model.name = name;
            model.ips = new ArrayList<>(ips);
            model.subdomain = name.toLowerCase();
            model.addARecords = true;
            model.allIpsForARecords = true;
            model.aRecordCount = Math.max(1, ips.size());
        }
        groupConfigModels.add(model);

        // Outer card with elevated style
        VBox card = new VBox(0);
        card.setUserData(model);
        StyleUtils.applyElevatedCard(card);

        // ─── Card Header ───
        HBox header = new HBox(AppTheme.SPACING_SM);
        header.setAlignment(Pos.CENTER_LEFT);
        header.setPadding(new Insets(AppTheme.SPACING_MD, AppTheme.SPACING_LG, AppTheme.SPACING_MD, AppTheme.SPACING_LG));
        header.getStyleClass().add("dialog-header");

        // Color accent dot
        Region dot = new Region();
        dot.setMinSize(10, 10);
        dot.setMaxSize(10, 10);
        dot.setStyle("-fx-background-color: " + COLOR_PRIMARY + "; -fx-background-radius: 5;");

        TextField nameField = new TextField(name);
        nameField.setStyle("-fx-background-color: transparent; -fx-border-color: transparent; -fx-padding: 0;");
        nameField.getStyleClass().add("label-subtitle");
        nameField.setPrefWidth(180);

        Label ipCount = new Label(ips.size() + " IPs");
        ipCount.setStyle(
                "-fx-background-color: " + COLOR_PRIMARY + "20; -fx-text-fill: " + COLOR_PRIMARY + ";" +
                "-fx-padding: 3 10; -fx-background-radius: 10;" +
                "-fx-font-size: " + (int) AppTheme.FONT_XS + "px; -fx-font-weight: 700;");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button copyBtn = new Button();
        FontIcon copyIcon = new FontIcon(FontAwesomeSolid.COPY);
        copyIcon.setIconSize(12);
        copyBtn.setGraphic(copyIcon);
        StyleUtils.applyIconButton(copyBtn);
        copyBtn.setTooltip(new Tooltip("Copy group config"));

        Button removeBtn = new Button();
        FontIcon removeIcon = new FontIcon(FontAwesomeSolid.TIMES);
        removeIcon.setIconSize(13);
        removeIcon.setIconColor(Color.web(AppTheme.DANGER));
        removeBtn.setGraphic(removeIcon);
        StyleUtils.applyIconButton(removeBtn);
        removeBtn.setOnAction(e -> { groupsContainer.getChildren().remove(card); groupConfigModels.remove(model); scheduleAutoSave(); });

        header.getChildren().addAll(dot, nameField, ipCount, spacer, copyBtn, removeBtn);

        // ─── Config section ───
        VBox configSection = new VBox(AppTheme.SPACING_MD);
        configSection.setPadding(new Insets(AppTheme.SPACING_LG, AppTheme.SPACING_XL, AppTheme.SPACING_LG, AppTheme.SPACING_XL));

        // DNS Provider section box
        VBox dnsSection = StyleUtils.createSectionBox("DNS Provider", FontAwesomeSolid.CLOUD);

        GridPane grid = new GridPane();
        grid.setHgap(AppTheme.SPACING_MD);
        grid.setVgap(AppTheme.SPACING_SM);

        Label provLabel = new Label("Provider");
        provLabel.getStyleClass().add("label-field");
        ComboBox<String> provCombo = new ComboBox<>();
        provCombo.getItems().addAll("Cloudflare", "DeSec", "GoDaddy", "Namecheap");
        provCombo.setPromptText("Select provider");
        provCombo.setMaxWidth(Double.MAX_VALUE);
        provCombo.setPrefHeight(34);
        StyleUtils.applyComboBox(provCombo);

        Label acctLabel = new Label("Account");
        acctLabel.getStyleClass().add("label-field");
        ComboBox<String> acctCombo = new ComboBox<>();
        acctCombo.setPromptText("Select account");
        acctCombo.setMaxWidth(Double.MAX_VALUE);
        acctCombo.setPrefHeight(34);
        acctCombo.setDisable(true);
        StyleUtils.applyComboBox(acctCombo);

        Label domLabel = new Label("Domain");
        domLabel.getStyleClass().add("label-field");
        ComboBox<String> domCombo = new ComboBox<>();
        domCombo.setPromptText("Select domain");
        domCombo.setMaxWidth(Double.MAX_VALUE);
        domCombo.setPrefHeight(34);
        domCombo.setDisable(true);
        StyleUtils.applyComboBox(domCombo);

        Label subLabel = new Label("Subdomain");
        subLabel.getStyleClass().add("label-field");
        TextField subField = new TextField(saved != null && saved.subdomain != null ? saved.subdomain : name.toLowerCase());
        subField.setPrefHeight(34);
        subField.setUserData("spf-subdomain"); // Tag for regenerateAllSpfNames() lookup
        StyleUtils.applyTextField(subField);
        com.agency.mtacontrol.util.DnsShortcodeProcessor.attach(subField, "SPF");
        HBox.setHgrow(subField, Priority.ALWAYS);

        // Random name button
        Button randomBtn = new Button("Regen");
        FontIcon diceIcon = new FontIcon(FontAwesomeSolid.DICE);
        diceIcon.setIconSize(11);
        randomBtn.setGraphic(diceIcon);
        StyleUtils.applySuccessButton(randomBtn);
        randomBtn.setTooltip(new Tooltip("Generate random subdomain name"));
        randomBtn.setOnAction(e -> { subField.setText(RandomNameGenerator.getInstance().generate("SPF")); scheduleAutoSave(); });

        HBox subBox = new HBox(6, subField, randomBtn);
        subBox.setAlignment(Pos.CENTER_LEFT);

        // Provider -> load accounts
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
        provCombo.setOnAction(e -> { model.provider = provCombo.getValue(); loadAccounts.run(); scheduleAutoSave(); });

        // Account -> sync model + load domains async
        acctCombo.setOnAction(e -> {
            model.account = acctCombo.getValue() != null ? acctCombo.getValue().toString() : null;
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

        // Domain change -> update model + auto-save
        domCombo.setOnAction(e -> { model.domain = domCombo.getValue() != null ? domCombo.getValue().toString() : null; scheduleAutoSave(); });

        grid.add(provLabel, 0, 0); grid.add(provCombo, 0, 1);
        grid.add(acctLabel, 1, 0); grid.add(acctCombo, 1, 1);
        grid.add(domLabel, 2, 0); grid.add(domCombo, 2, 1);
        grid.add(subLabel, 3, 0); grid.add(subBox, 3, 1);

        ColumnConstraints cc1 = new ColumnConstraints();
        cc1.setPercentWidth(22);
        ColumnConstraints cc2 = new ColumnConstraints();
        cc2.setPercentWidth(25);
        ColumnConstraints cc3 = new ColumnConstraints();
        cc3.setPercentWidth(30);
        ColumnConstraints cc4 = new ColumnConstraints();
        cc4.setPercentWidth(23);
        grid.getColumnConstraints().addAll(cc1, cc2, cc3, cc4);

        dnsSection.getChildren().add(grid);

        // Policies section box
        VBox policiesSection = StyleUtils.createSectionBox("Policies", FontAwesomeSolid.SLIDERS_H);

        HBox policyRow = new HBox(AppTheme.SPACING_LG);
        policyRow.setAlignment(Pos.CENTER_LEFT);

        VBox spfBox = new VBox(4);
        Label spfLabel = new Label("SPF Policy");
        spfLabel.getStyleClass().add("text-primary-color");
        spfLabel.getStyleClass().add("label-field");
        ComboBox<String> spfCombo = new ComboBox<>();
        spfCombo.getItems().addAll("~all (SoftFail)", "-all (Fail)", "?all (Neutral)");
        spfCombo.setValue(saved != null && saved.spfPolicy != null ? saved.spfPolicy : "~all (SoftFail)");
        spfCombo.setPrefHeight(34);
        spfCombo.setMaxWidth(Double.MAX_VALUE);
        StyleUtils.applyComboBox(spfCombo);
        spfBox.getChildren().addAll(spfLabel, spfCombo);
        HBox.setHgrow(spfBox, Priority.ALWAYS);

        VBox dmarcBox = new VBox(4);
        Label dmarcLabel = new Label("DMARC Policy");
        dmarcLabel.getStyleClass().add("text-primary-color");
        dmarcLabel.getStyleClass().add("label-field");
        ComboBox<String> dmarcCombo = new ComboBox<>();
        dmarcCombo.getItems().addAll("none", "quarantine", "reject");
        dmarcCombo.setValue(saved != null && saved.dmarcPolicy != null ? saved.dmarcPolicy : "quarantine");
        dmarcCombo.setPrefHeight(34);
        dmarcCombo.setMaxWidth(Double.MAX_VALUE);
        StyleUtils.applyComboBox(dmarcCombo);
        dmarcBox.getChildren().addAll(dmarcLabel, dmarcCombo);
        HBox.setHgrow(dmarcBox, Priority.ALWAYS);

        policyRow.getChildren().addAll(spfBox, dmarcBox);
        policiesSection.getChildren().add(policyRow);

        // A Records section box
        VBox aRecordsSection = StyleUtils.createSectionBox("A Records", FontAwesomeSolid.SERVER);

        HBox aRecordRow = new HBox(AppTheme.SPACING_MD);
        aRecordRow.setAlignment(Pos.CENTER_LEFT);

        CheckBox addARecordsCheck = new CheckBox("Add A records");
        addARecordsCheck.setSelected(model.addARecords);
        addARecordsCheck.getStyleClass().add("styled-checkbox");

        ComboBox<String> aRecordModeCombo = new ComboBox<>();
        aRecordModeCombo.getItems().addAll("All IPs", "Custom count");
        aRecordModeCombo.setValue(model.allIpsForARecords ? "All IPs" : "Custom count");
        aRecordModeCombo.setPrefHeight(30);
        aRecordModeCombo.setDisable(!model.addARecords);
        StyleUtils.applyComboBox(aRecordModeCombo);

        Spinner<Integer> aRecordCountSpinner = new Spinner<>(1, Math.max(1, ips.size()), model.aRecordCount);
        aRecordCountSpinner.setPrefWidth(80);
        aRecordCountSpinner.setPrefHeight(30);
        aRecordCountSpinner.setEditable(true);
        aRecordCountSpinner.setVisible(!model.allIpsForARecords && model.addARecords);
        aRecordCountSpinner.setManaged(!model.allIpsForARecords && model.addARecords);

        Label aRecordInfo = new Label(model.allIpsForARecords ?
                ips.size() + " A records" :
                model.aRecordCount + " of " + ips.size() + " IPs");
        aRecordInfo.getStyleClass().add("label-caption");

        // Bind A-record controls to model
        addARecordsCheck.selectedProperty().addListener((o, ov, nv) -> {
            model.addARecords = nv;
            aRecordModeCombo.setDisable(!nv);
            aRecordCountSpinner.setVisible(nv && !model.allIpsForARecords);
            aRecordCountSpinner.setManaged(nv && !model.allIpsForARecords);
            aRecordInfo.setText(nv ? (model.allIpsForARecords ? ips.size() + " A records" : model.aRecordCount + " of " + ips.size() + " IPs") : "No A records");
            scheduleAutoSave();
        });

        aRecordModeCombo.setOnAction(e -> {
            boolean allIps = "All IPs".equals(aRecordModeCombo.getValue());
            model.allIpsForARecords = allIps;
            aRecordCountSpinner.setVisible(!allIps && model.addARecords);
            aRecordCountSpinner.setManaged(!allIps && model.addARecords);
            aRecordInfo.setText(allIps ? ips.size() + " A records" : model.aRecordCount + " of " + ips.size() + " IPs");
            scheduleAutoSave();
        });

        aRecordCountSpinner.valueProperty().addListener((o, ov, nv) -> {
            model.aRecordCount = nv;
            aRecordInfo.setText(nv + " of " + ips.size() + " IPs");
            scheduleAutoSave();
        });

        aRecordRow.getChildren().addAll(addARecordsCheck, aRecordModeCombo, aRecordCountSpinner, aRecordInfo);
        aRecordsSection.getChildren().add(aRecordRow);

        configSection.getChildren().addAll(dnsSection, policiesSection, aRecordsSection);

        // Sync UI -> model on every change, then auto-save
        nameField.textProperty().addListener((o, ov, nv) -> { model.name = nv; scheduleAutoSave(); });
        subField.textProperty().addListener((o, ov, nv) -> { model.subdomain = nv; scheduleAutoSave(); });
        spfCombo.setOnAction(e -> { model.spfPolicy = spfCombo.getValue(); scheduleAutoSave(); });
        dmarcCombo.setOnAction(e -> { model.dmarcPolicy = dmarcCombo.getValue(); scheduleAutoSave(); });

        // ─── IP footer (collapsible) ───
        VBox ipFooterContainer = new VBox(0);
        ipFooterContainer.getStyleClass().add("bg-secondary");

        HBox ipFooter = new HBox(AppTheme.SPACING_SM);
        ipFooter.setAlignment(Pos.CENTER_LEFT);
        ipFooter.setPadding(new Insets(AppTheme.SPACING_SM, AppTheme.SPACING_LG, AppTheme.SPACING_SM, AppTheme.SPACING_LG));

        FontIcon ipIcon = new FontIcon(FontAwesomeSolid.NETWORK_WIRED);
        ipIcon.setIconSize(12);
        ipIcon.setIconColor(Color.web(AppTheme.textTertiary()));

        Label ipSummary = new Label(ips.size() + " IP addresses assigned");
        ipSummary.getStyleClass().add("label-caption");

        Region footerSpacer = new Region();
        HBox.setHgrow(footerSpacer, Priority.ALWAYS);

        FlowPane ipTags = new FlowPane(4, 4);
        ipTags.setVisible(false);
        ipTags.setManaged(false);
        ipTags.setPadding(new Insets(4, AppTheme.SPACING_LG, AppTheme.SPACING_SM, AppTheme.SPACING_LG));
        // IP tags are lazy-loaded on first expand (see toggleBtn below)
        Button toggleBtn = new Button(ips.isEmpty() ? "No IPs" : "Show IPs");
        StyleUtils.applyLinkButton(toggleBtn);
        toggleBtn.setOnAction(e -> {
            boolean show = !ipTags.isVisible();
            ipTags.setVisible(show);
            ipTags.setManaged(show);
            toggleBtn.setText(show ? "Hide IPs" : "Show IPs");
            // Lazy-load IP tags on first expand
            if (show && ipTags.getChildren().isEmpty()) {
                for (String ip : ips) {
                    Label tag = new Label(ip);
                    tag.getStyleClass().addAll("chip", "mono");
                    ipTags.getChildren().add(tag);
                }
            }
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

        // Restore saved provider/account/domain -- trigger account + domain loading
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
            // No saved config -- auto-select Cloudflare if it's the default
            provCombo.setValue("Cloudflare");
            loadAccounts.run();
        }

        card.getChildren().addAll(header, configSection, ipFooterContainer);
        groupsContainer.getChildren().add(card);
    }

    // ─── Group persistence ───

    /**
     * Cleanup on dialog close: save state, cancel running operations, stop timers.
     */
    private void cleanupOnClose() {
        if (dialogClosed) return; // Prevent double-cleanup
        dialogClosed = true;

        // Stop timers
        autoSaveDebounce.stop();

        // Save groups immediately (sync — dialog is closing anyway)
        saveGroupsToVault();

        // Cancel all running background futures
        for (java.util.concurrent.Future<?> f : activeFutures) {
            if (!f.isDone()) f.cancel(true);
        }
        activeFutures.clear();

    }

    private void scheduleAutoSave() {
        if (suppressAutoSave) return; // Skip during batch operations (e.g., regenerate all names)
        // Use short debounce to coalesce rapid changes (e.g., typing in subdomain field)
        autoSaveDebounce.playFromStart();
    }

    private void saveGroupsToVault() {
        if (vaultService == null || vaultService.getCurrentVault() == null) return;
        try {
            // Use the model list directly -- no DOM extraction needed
            String json = JSON.writeValueAsString(groupConfigModels);
            vaultService.getCurrentVault().getSettings().setSavedSpfGroups(json);
            // Async save — doesn't block FX thread
            vaultService.saveCurrentVaultAsync();
            log.debug("Auto-saved {} SPF groups", groupConfigModels.size());
        } catch (Exception e) {
            log.warn("Failed to auto-save SPF groups", e);
        }
    }

    private SpfGroupData extractGroupData(VBox card) {
        SpfGroupData data = new SpfGroupData();
        // Header -> nameField is first child of header HBox
        if (card.getChildren().size() < 2) return null;
        HBox header = (HBox) card.getChildren().get(0);
        for (javafx.scene.Node n : header.getChildren()) {
            if (n instanceof TextField tf) { data.name = tf.getText(); break; }
        }
        // Config section
        VBox configSection = (VBox) card.getChildren().get(1);
        // Grid is first child of configSection
        GridPane grid = (GridPane) configSection.getChildren().get(0);
        for (javafx.scene.Node n : grid.getChildren()) {
            Integer col = GridPane.getColumnIndex(n);
            Integer row = GridPane.getRowIndex(n);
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
        if (!groupConfigModels.isEmpty()) return;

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
        public boolean addARecords = true;
        public boolean allIpsForARecords = true;  // true = all group IPs, false = custom count
        public int aRecordCount = 1;              // used when allIpsForARecords is false (min 1)
        public List<String> ips;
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
