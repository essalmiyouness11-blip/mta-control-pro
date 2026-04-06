package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.model.Credentials;
import com.agency.mtacontrol.model.RenewalHistory;
import com.agency.mtacontrol.model.Vault;
import com.agency.mtacontrol.security.VaultService;
import com.agency.mtacontrol.service.OperationManager;
import com.agency.mtacontrol.service.OperationManager.*;
import com.agency.mtacontrol.service.cloud.AWSClientFactory;
import com.agency.mtacontrol.service.cloud.SecondaryIPRenewalService;
import com.agency.mtacontrol.service.cloud.SecondaryIPRenewalService.*;
import com.agency.mtacontrol.service.dns.CloudflareDnsService;
import com.agency.mtacontrol.service.dns.DesecAccountManager;
import com.agency.mtacontrol.service.dns.DesecDnsService;
import com.agency.mtacontrol.service.dns.DnsProvider;
import com.agency.mtacontrol.service.dns.GodaddyDnsService;
import com.agency.mtacontrol.service.dns.NamecheapDnsService;
import com.agency.mtacontrol.service.dns.SpfDmarcService;
import com.agency.mtacontrol.service.GroupingUtils;
import com.agency.mtacontrol.util.RandomNameGenerator;
import javafx.application.Platform;
import javafx.beans.property.*;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.control.cell.CheckBoxTableCell;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.animation.Timeline;
import javafx.animation.KeyFrame;
import javafx.util.Duration;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;
import com.agency.mtacontrol.ui.components.execution.ExecutionPanel;
import com.agency.mtacontrol.service.resilience.ResilientOperationController;
import com.agency.mtacontrol.ui.theme.AppTheme;
import com.agency.mtacontrol.ui.theme.StyleUtils;
import com.agency.mtacontrol.service.ThreadPoolManager;

import java.io.*;
import java.nio.file.*;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;
import com.agency.mtacontrol.service.ThreadPoolManager;

/**
 * Wizard-based IP Renewal dialog for a professional, step-by-step user experience.
 *
 * Steps:
 * 1. Select Instances - Choose which servers to renew
 * 2. RDNS Configuration - Set PTR record patterns
 * 3. SPF/DMARC Settings - Configure DNS authentication per-group
 * 4. Timing & Options - Set delays, concurrency
 * 5. Review & Execute - Summary before starting
 */
public class IPRenewalWizard extends WizardDialog {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(IPRenewalWizard.class);

    // Colors
    private static final String COLOR_PRIMARY = AppTheme.PRIMARY;
    private static final String COLOR_SUCCESS = AppTheme.SUCCESS;
    private static final String COLOR_WARNING = AppTheme.WARNING;
    private static final String COLOR_DANGER = AppTheme.DANGER;
    private static final String COLOR_TEXT = AppTheme.textPrimary();
    private static final String COLOR_TEXT_SUBTLE = AppTheme.NEUTRAL;
    private static final String COLOR_BORDER = AppTheme.border();
    private static final String COLOR_BACKGROUND = AppTheme.surface();
    private static final String COLOR_BACKGROUND_SUBTLE = AppTheme.bgSecondary();

    private final AWSClientFactory clientFactory;
    private final SecondaryIPRenewalService renewalService;
    private final VaultService vaultService;
    private final SpfDmarcService spfDmarcService = new SpfDmarcService();
    private final com.agency.mtacontrol.service.dns.DnsAutoConfigService dnsAutoConfigService;

    // Data
    private ObservableList<InstanceRowData> instancesData = FXCollections.observableArrayList();
    private Map<String, List<SecondaryIPInfo>> ipsByInstance = new LinkedHashMap<>();

    // Configuration state
    private RdnsConfig rdnsConfig = new RdnsConfig();
    private TimingConfig timingConfig = new TimingConfig();
    private SpfConfig spfConfig = new SpfConfig();

    // UI Components for each step
    private TableView<InstanceRowData> instancesTable;
    private Label selectionSummaryLabel;
    private TextField instanceSearchField;
    private FilteredList<InstanceRowData> filteredInstancesData;

    // Step 2 - RDNS (grouped)
    private CheckBox rdnsEnabledCheck;
    private VBox rdnsGroupsContainer;
    private List<RdnsGroupPanel> rdnsGroupPanels = new ArrayList<>();

    // Step 3 - SPF/DMARC
    private CheckBox spfEnabledCheck;
    private CheckBox spfSequentialCheck;
    private CheckBox spfWipeRecordsCheck;
    private VBox spfGroupsContainer;
    private List<SpfGroupPanel> spfGroupPanels = new ArrayList<>();

    // Step 4 - Timing
    private Spinner<Integer> concurrencySpinner;
    private Spinner<Integer> batchDelaySpinner;
    private Spinner<Integer> releaseWaitSpinner;
    private Spinner<Integer> dnsPropagationSpinner;
    private Spinner<Integer> retryAttemptsSpinner;
    private Spinner<Integer> retryDelaySpinner;

    // Step 5 - Review
    private VBox reviewContent;
    private TextArea operationPreview;
    private Label estimatedTimeLabel;
    private ExecutionPanel executionPanel;
    private ResilientOperationController<String> resilienceController;

    // Per-instance progress tracking
    private FlowPane instanceProgressPanel;
    private final Map<String, Label> instanceStatusLabels = new LinkedHashMap<>();

    // Step toolbar buttons (pinned above footer, set per step via WizardDialog.setStepToolbar)
    private javafx.scene.Node[] rdnsToolbarButtons;
    private javafx.scene.Node[] spfToolbarButtons;

    // Live results table (shown during/after execution)
    private TableView<OperationManager.ResultEntry> liveResultsTable;
    private javafx.collections.ObservableList<OperationManager.ResultEntry> liveResultsData;
    private VBox liveResultsContainer;
    private Timeline liveResultsRefresh;

    public IPRenewalWizard(AWSClientFactory clientFactory, VaultService vaultService) {
        super("IP Renewal Wizard");
        this.clientFactory = clientFactory;
        this.vaultService = vaultService;
        this.renewalService = new SecondaryIPRenewalService(clientFactory);
        this.dnsAutoConfigService = new com.agency.mtacontrol.service.dns.DnsAutoConfigService(vaultService);

        // RandomNameGenerator no longer resets — used names are persisted across sessions
        loadDefaults();
        buildWizardSteps();

        // Auto-rotate any previously-used names in restored groups
        autoRotateNames();

        // Hide Next button on last step - we have our own execution controls
        setHideNextOnLastStep(true);

        // Set close interceptor to handle close during execution
        setCloseInterceptor(this::handleCloseRequest);

        // Auto-load instances
        Platform.runLater(this::loadInstances);
    }

    private void loadDefaults() {
        if (vaultService == null) return;

        Vault vault = vaultService.getCurrentVault();
        if (vault == null || vault.getSettings() == null) return;

        Vault.Settings settings = vault.getSettings();
        timingConfig.maxConcurrent = settings.getRenewalMaxConcurrentOps();
        timingConfig.batchDelay = settings.getRenewalBatchDelaySeconds();
        timingConfig.releaseWait = settings.getRenewalReleaseWaitSeconds();
        timingConfig.dnsPropagation = settings.getRenewalDnsPropagationSeconds();
        timingConfig.retryAttempts = settings.getRenewalRetryAttempts();
        timingConfig.retryDelay = settings.getRenewalRetryDelaySeconds();
    }

    private void buildWizardSteps() {
        // Step 1: Select Instances
        addStep("Select Instances",
                "Choose which EC2 instances to renew secondary IPs for",
                FontAwesomeSolid.SERVER,
                buildStep1SelectInstances(),
                this::validateStep1);

        // Step 2: RDNS Configuration
        addStep("RDNS Configuration",
                "Configure PTR record settings for renewed IPs",
                FontAwesomeSolid.GLOBE,
                buildStep2RdnsConfig(),
                this::validateStep2);

        // Step 3: SPF/DMARC Settings
        addStep("SPF & DMARC",
                "Configure email authentication records per group",
                FontAwesomeSolid.CERTIFICATE,
                buildStep3SpfDmarc(),
                () -> true);

        // Step 4: Timing & Options
        addStep("Timing & Options",
                "Set operation delays and concurrency settings",
                FontAwesomeSolid.CLOCK,
                buildStep4Timing(),
                () -> true);

        // Step 5: Review & Execute
        addStep("Review & Execute",
                "Review your configuration and start the renewal process",
                FontAwesomeSolid.CHECK_DOUBLE,
                buildStep5Review(),
                () -> true);

        // Set step-specific toolbars when each step is shown
        getSteps().get(0).setOnShow(() -> clearStepToolbar()); // Step 1: no toolbar
        getSteps().get(1).setOnShow(() -> {
            if (rdnsToolbarButtons != null) setStepToolbar(rdnsToolbarButtons);
        });
        getSteps().get(2).setOnShow(() -> {
            if (spfToolbarButtons != null) setStepToolbar(spfToolbarButtons);
        });
        getSteps().get(3).setOnShow(() -> clearStepToolbar()); // Step 4: no toolbar

        // Update review every time Step 5 is shown — show pre-execution buttons in toolbar
        getSteps().get(4).setOnShow(() -> {
            updateReview();
            // Show pre-execution controls in pinned step toolbar
            if (!isRunning) {
                previewBtn.setVisible(true); previewBtn.setManaged(true);
                startExecutionBtn.setVisible(true); startExecutionBtn.setManaged(true);
                renewPerInstanceBtn.setVisible(true); renewPerInstanceBtn.setManaged(true);
                releaseIpsBtn.setVisible(true); releaseIpsBtn.setManaged(true);
                setStepToolbar(previewBtn, startExecutionBtn, renewPerInstanceBtn, releaseIpsBtn);
            }
        });
    }

    // ==================== STEP 1: SELECT INSTANCES ====================

    private Node buildStep1SelectInstances() {
        VBox content = new VBox(16);
        content.setFillWidth(true);

        // Info banner
        HBox infoBanner = createInfoBanner(
                "Select the instances you want to renew secondary IPs for. All secondary public IPs on selected instances will be released and replaced with new ones.",
                COLOR_PRIMARY, "#DEEBFF");
        content.getChildren().add(infoBanner);

        // Search field (#5)
        instanceSearchField = new TextField();
        instanceSearchField.setPromptText("Search instances by name or ID...");
        instanceSearchField.setStyle("-fx-font-size: " + (int)AppTheme.FONT_MD + "px; -fx-padding: 8 12; " +
                "-fx-background-color: " + AppTheme.surface() + "; -fx-border-color: " + COLOR_BORDER + "; " +
                "-fx-border-radius: 4; -fx-background-radius: 4;");
        FontIcon searchIcon = new FontIcon(FontAwesomeSolid.SEARCH);
        searchIcon.setIconSize(14);
        searchIcon.setIconColor(Color.web(COLOR_TEXT_SUBTLE));

        // Create FilteredList wrapping the data
        filteredInstancesData = new FilteredList<>(instancesData, p -> true);
        instanceSearchField.textProperty().addListener((obs, old, val) -> {
            filteredInstancesData.setPredicate(instance -> {
                if (val == null || val.isEmpty()) return true;
                String lower = val.toLowerCase();
                return instance.getInstanceName().toLowerCase().contains(lower) ||
                       instance.getInstanceId().toLowerCase().contains(lower);
            });
            updateSelectionSummary();
        });

        content.getChildren().add(instanceSearchField);

        // Selection controls
        FlowPane controls = new FlowPane(8, 8);
        controls.setAlignment(Pos.CENTER_LEFT);

        Button selectAllBtn = createSmallButton("Select All", FontAwesomeSolid.CHECK_DOUBLE);
        selectAllBtn.setOnAction(e -> filteredInstancesData.forEach(i -> i.setSelected(true)));

        Button deselectAllBtn = createSmallButton("Deselect All", FontAwesomeSolid.SQUARE);
        deselectAllBtn.setOnAction(e -> filteredInstancesData.forEach(i -> i.setSelected(false)));

        Button refreshBtn = createSmallButton("Refresh", FontAwesomeSolid.SYNC);
        refreshBtn.setOnAction(e -> loadInstances());

        // History button (#6)
        historyBtn = createSmallButton("History", FontAwesomeSolid.HISTORY);
        historyBtn.setOnAction(e -> showHistoryDialog());

        // Copy IPs & RDNS button
        Button copyIpsRdnsBtn = createSmallButton("Copy IPs & RDNS", FontAwesomeSolid.CLIPBOARD_LIST);
        copyIpsRdnsBtn.setOnAction(e -> fetchAndShowIpsWithRdns());

        selectionSummaryLabel = new Label("Loading instances...");
        selectionSummaryLabel.setStyle("-fx-font-size: " + (int)AppTheme.FONT_MD + "px; -fx-font-weight: bold; -fx-text-fill: " + COLOR_PRIMARY + ";");

        controls.getChildren().addAll(selectAllBtn, deselectAllBtn, refreshBtn, historyBtn, copyIpsRdnsBtn, selectionSummaryLabel);
        content.getChildren().add(controls);

        // Instances table - use FilteredList
        instancesTable = new TableView<>(filteredInstancesData);
        instancesTable.setEditable(true);
        instancesTable.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-border-color: " + COLOR_BORDER + "; -fx-border-radius: 4;");
        instancesTable.setPrefHeight(350);

        // Checkbox column
        TableColumn<InstanceRowData, Boolean> selectCol = new TableColumn<>("");
        selectCol.setCellValueFactory(cd -> cd.getValue().selectedProperty());
        selectCol.setCellFactory(CheckBoxTableCell.forTableColumn(selectCol));
        selectCol.setEditable(true);
        selectCol.prefWidthProperty().bind(instancesTable.widthProperty().multiply(0.04));

        // Name column
        TableColumn<InstanceRowData, String> nameCol = new TableColumn<>("Instance Name");
        nameCol.setCellValueFactory(cd -> cd.getValue().instanceNameProperty());
        nameCol.prefWidthProperty().bind(instancesTable.widthProperty().multiply(0.18));

        // Instance ID column
        TableColumn<InstanceRowData, String> idCol = new TableColumn<>("Instance ID");
        idCol.setCellValueFactory(cd -> cd.getValue().instanceIdProperty());
        idCol.prefWidthProperty().bind(instancesTable.widthProperty().multiply(0.20));

        // Secondary IPs column
        TableColumn<InstanceRowData, Number> ipCountCol = new TableColumn<>("Secondary IPs");
        ipCountCol.setCellValueFactory(cd -> cd.getValue().ipCountProperty());
        ipCountCol.prefWidthProperty().bind(instancesTable.widthProperty().multiply(0.10));
        ipCountCol.setStyle("-fx-alignment: CENTER;");

        // Public IPs column - show with color coding
        TableColumn<InstanceRowData, String> publicIpsCol = new TableColumn<>("Public IP Status");
        publicIpsCol.setCellValueFactory(cd -> cd.getValue().ipsPreviewProperty());
        publicIpsCol.prefWidthProperty().bind(instancesTable.widthProperty().multiply(0.35));
        publicIpsCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setStyle("");
                } else {
                    setText(item);
                    if (item.contains("no public IPs")) {
                        setStyle("-fx-text-fill: " + COLOR_DANGER + "; -fx-font-style: italic;");
                    } else if (item.contains("w/o public IP")) {
                        setStyle("-fx-text-fill: " + COLOR_WARNING + ";");
                    } else {
                        setStyle("-fx-text-fill: " + COLOR_SUCCESS + ";");
                    }
                }
            }
        });

        // With RDNS column
        TableColumn<InstanceRowData, Number> rdnsCol = new TableColumn<>("With RDNS");
        rdnsCol.setCellValueFactory(cd -> cd.getValue().rdnsCountProperty());
        rdnsCol.prefWidthProperty().bind(instancesTable.widthProperty().multiply(0.10));
        rdnsCol.setStyle("-fx-alignment: CENTER;");

        instancesTable.getColumns().addAll(selectCol, nameCol, idCol, ipCountCol, publicIpsCol, rdnsCol);
        instancesTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);

        // Update selection count when checkbox changes
        instancesData.addListener((javafx.collections.ListChangeListener<InstanceRowData>) c -> updateSelectionSummary());

        VBox.setVgrow(instancesTable, Priority.ALWAYS);
        content.getChildren().add(instancesTable);

        // Tip
        Label tip = new Label("Tip: Double-click an instance to view its secondary IP details");
        tip.setStyle("-fx-font-size: " + (int)AppTheme.FONT_XS + "px; -fx-text-fill: " + COLOR_TEXT_SUBTLE + "; -fx-font-style: italic;");
        content.getChildren().add(tip);

        return content;
    }

    private void loadInstances() {
        selectionSummaryLabel.setText("Loading instances...");

        new Thread(() -> {
            try {
                List<SecondaryIPInfo> allIps = renewalService.discoverAllSecondaryIPs();

                // Group by instance
                ipsByInstance = allIps.stream()
                        .collect(Collectors.groupingBy(ip -> ip.instanceId, LinkedHashMap::new, Collectors.toList()));

                // Create row data
                List<InstanceRowData> rows = new ArrayList<>();
                for (var entry : ipsByInstance.entrySet()) {
                    rows.add(new InstanceRowData(entry.getValue()));
                }

                Platform.runLater(() -> {
                    instancesData.setAll(rows);
                    updateSelectionSummary();

                    // Add listeners for selection changes
                    for (InstanceRowData row : instancesData) {
                        row.selectedProperty().addListener((obs, old, val) -> updateSelectionSummary());
                    }
                });

            } catch (Exception e) {
                log.error("Failed to load instances", e);
                Platform.runLater(() -> {
                    selectionSummaryLabel.setText("Error loading instances: " + e.getMessage());
                    selectionSummaryLabel.setStyle("-fx-font-size: " + (int)AppTheme.FONT_MD + "px; -fx-font-weight: bold; -fx-text-fill: " + COLOR_DANGER + ";");
                });
            }
        }).start();
    }

    private void updateSelectionSummary() {
        long selectedInstances = instancesData.stream().filter(InstanceRowData::isSelected).count();
        long totalIps = instancesData.stream()
                .filter(InstanceRowData::isSelected)
                .mapToLong(InstanceRowData::getIpCount)
                .sum();

        String filterInfo = "";
        if (filteredInstancesData != null && filteredInstancesData.size() < instancesData.size()) {
            filterInfo = " (showing " + filteredInstancesData.size() + " of " + instancesData.size() + ")";
        }

        selectionSummaryLabel.setText(String.format("Selected: %d instance(s) with %d secondary IP(s)%s",
                selectedInstances, totalIps, filterInfo));
        selectionSummaryLabel.setStyle("-fx-font-size: " + (int)AppTheme.FONT_MD + "px; -fx-font-weight: bold; -fx-text-fill: " +
                (selectedInstances > 0 ? COLOR_SUCCESS : COLOR_TEXT_SUBTLE) + ";");
    }

    private boolean validateStep1() {
        long selected = instancesData.stream().filter(InstanceRowData::isSelected).count();
        if (selected == 0) {
            showValidationError("No Instances Selected", "Please select at least one instance to continue.");
            return false;
        }
        return true;
    }

    // ==================== STEP 2: RDNS CONFIGURATION ====================

    private Node buildStep2RdnsConfig() {
        VBox content = new VBox(20);
        content.setFillWidth(true);

        // Enable RDNS checkbox - OFF by default, user must opt-in
        rdnsEnabledCheck = new CheckBox("Enable RDNS (PTR Records)");
        rdnsEnabledCheck.setStyle("-fx-font-size: " + (int)AppTheme.FONT_BASE + "px; -fx-font-weight: bold;");
        rdnsEnabledCheck.setSelected(false);
        rdnsConfig.enabled = false;

        VBox rdnsSettings = new VBox(16);
        rdnsSettings.setVisible(false);
        rdnsSettings.setManaged(false);
        rdnsSettings.setManaged(true);

        rdnsEnabledCheck.selectedProperty().addListener((obs, old, val) -> {
            rdnsSettings.setVisible(val);
            rdnsSettings.setManaged(val);
            rdnsConfig.enabled = val;
        });

        content.getChildren().addAll(rdnsEnabledCheck, rdnsSettings);

        // Info banner
        HBox infoBanner = createInfoBanner(
                "Create RDNS groups to organize instances. Each group gets its own DNS domain and hostname pattern for PTR records.",
                COLOR_PRIMARY, "#DEEBFF");
        rdnsSettings.getChildren().add(infoBanner);

        // Variables info
        HBox variablesInfo = createInfoBanner(
                "Hostname variables: {ip_last} = last octet of IP, {index} = sequential number, {random} = random word",
                COLOR_TEXT_SUBTLE, "#F4F5F7");
        rdnsSettings.getChildren().add(variablesInfo);

        // Groups container
        rdnsGroupsContainer = new VBox(12);

        // Add group button + save all button
        Button addGroupBtn = new Button("Add RDNS Group");
        addGroupBtn.setGraphic(createIcon(FontAwesomeSolid.PLUS, 12, COLOR_SUCCESS));
        addGroupBtn.setStyle("-fx-background-color: " + COLOR_SUCCESS + "; -fx-text-fill: white; " +
                "-fx-font-weight: bold; -fx-padding: 8 16; -fx-background-radius: 4;");
        addGroupBtn.setOnAction(e -> addRdnsGroup());

        Button saveAllBtn = new Button("Save Changes");
        saveAllBtn.setGraphic(createIcon(FontAwesomeSolid.SAVE, 12, "white"));
        saveAllBtn.setStyle("-fx-background-color: " + COLOR_PRIMARY + "; -fx-text-fill: white; " +
                "-fx-font-weight: bold; -fx-padding: 8 16; -fx-background-radius: 4;");
        saveAllBtn.setOnAction(e -> {
            autoSaveAllRdnsGroups();
            DialogUtils.showInfo("Saved", "RDNS Configurations Saved",
                    "All RDNS group configurations have been saved to vault.");
        });

        Button autoGroupRdnsBtn = new Button("Auto-group");
        autoGroupRdnsBtn.setGraphic(createIcon(FontAwesomeSolid.MAGIC, 12, "white"));
        autoGroupRdnsBtn.setStyle("-fx-background-color: " + COLOR_WARNING + "; -fx-text-fill: white; " +
                "-fx-font-weight: bold; -fx-padding: 8 16; -fx-background-radius: 4;");
        autoGroupRdnsBtn.setTooltip(new Tooltip("Auto-create groups by instance name pattern"));
        autoGroupRdnsBtn.setOnAction(e -> autoGroupRdns());

        Button regenRdnsBtn = new Button("Regenerate Names");
        regenRdnsBtn.setGraphic(createIcon(FontAwesomeSolid.SYNC_ALT, 12, "white"));
        regenRdnsBtn.setStyle("-fx-background-color: " + COLOR_PRIMARY + "; -fx-text-fill: white; " +
                "-fx-font-weight: bold; -fx-padding: 8 16; -fx-background-radius: 4;");
        regenRdnsBtn.setTooltip(new Tooltip("Generate fresh random names for ALL hostname patterns"));
        regenRdnsBtn.setOnAction(e -> regenerateAllRdnsNames());

        Region btnSpacer = new Region();
        HBox.setHgrow(btnSpacer, Priority.ALWAYS);

        HBox addGroupRow = new HBox(8, addGroupBtn, autoGroupRdnsBtn, regenRdnsBtn, btnSpacer, saveAllBtn);
        addGroupRow.setAlignment(Pos.CENTER_LEFT);

        rdnsSettings.getChildren().add(rdnsGroupsContainer);
        // Action buttons moved to step toolbar (pinned above footer)
        this.rdnsToolbarButtons = new javafx.scene.Node[]{addGroupBtn, autoGroupRdnsBtn, regenRdnsBtn, btnSpacer, saveAllBtn};

        // Auto-load saved RDNS groups from vault
        restoreSavedRdnsGroups();

        return content;
    }

    // ==================== Shared DNS account/domain loading ====================

    /**
     * Load DNS accounts for a given provider into the target combo box.
     * Shared by Step 2 RDNS combos and per-group SPF combos.
     */
    private void loadDnsAccountsInto(String provider, ComboBox<String> accountCombo) {
        accountCombo.getItems().clear();
        if (provider == null || vaultService == null) return;

        try {
            Vault vault = vaultService.getCurrentVault();
            if (vault == null) return;

            List<String> accounts;
            switch (provider) {
                case "DeSec":
                    accounts = vault.getVisibleCredentials().stream()
                            .filter(c -> c instanceof Credentials.DesecCredentials)
                            .map(c -> c.getLabel() != null ? c.getLabel() : ((Credentials.DesecCredentials) c).getDomain())
                            .filter(Objects::nonNull)
                            .collect(Collectors.toList());
                    break;
                case "Cloudflare":
                    accounts = vault.getVisibleCredentials().stream()
                            .filter(c -> c instanceof Credentials.CloudflareCredentials)
                            .map(c -> c.getLabel() != null ? c.getLabel() : ((Credentials.CloudflareCredentials) c).getZoneName())
                            .filter(Objects::nonNull)
                            .collect(Collectors.toList());
                    break;
                case "Namecheap":
                    accounts = vault.getVisibleCredentials().stream()
                            .filter(c -> c instanceof Credentials.NamecheapCredentials)
                            .map(c -> c.getLabel() != null ? c.getLabel() : ((Credentials.NamecheapCredentials) c).getUsername())
                            .filter(Objects::nonNull)
                            .collect(Collectors.toList());
                    break;
                case "GoDaddy":
                    accounts = vault.getVisibleCredentials().stream()
                            .filter(c -> c instanceof Credentials.GodaddyCredentials)
                            .map(c -> c.getLabel() != null ? c.getLabel() : "GoDaddy Account")
                            .filter(Objects::nonNull)
                            .collect(Collectors.toList());
                    break;
                default:
                    accounts = Collections.emptyList();
            }

            accountCombo.getItems().addAll(accounts);
            if (!accounts.isEmpty()) {
                accountCombo.setValue(accounts.get(0));
            }
        } catch (Exception e) {
            log.warn("Failed to load DNS accounts for provider {}", provider, e);
        }
    }

    /**
     * Load DNS domains for a given provider/account into the target combo box.
     * Shared by Step 2 RDNS combos and per-group SPF combos.
     */
    private void loadDnsDomainsInto(String provider, String account, ComboBox<String> domainCombo, String targetDomain) {
        domainCombo.getItems().clear();
        if (account == null || account.isEmpty() || provider == null || vaultService == null) return;

        try {
            Vault vault = vaultService.getCurrentVault();
            if (vault == null) return;

            switch (provider) {
                case "DeSec": {
                    Credentials.DesecCredentials creds = vault.getVisibleCredentials().stream()
                            .filter(c -> c instanceof Credentials.DesecCredentials)
                            .map(c -> (Credentials.DesecCredentials) c)
                            .filter(c -> account.equals(c.getLabel()) || account.equals(c.getDomain()) ||
                                    (c.getLabel() != null && c.getLabel().equalsIgnoreCase(account)))
                            .findFirst().orElse(null);
                    if (creds != null) {
                        domainCombo.setPromptText("Loading domains...");
                        new Thread(() -> {
                            try {
                                DesecAccountManager accountManager = new DesecAccountManager();
                                List<DesecAccountManager.DomainInfo> domainInfos =
                                        accountManager.listDomains(creds.getApiToken());
                                List<String> domains = domainInfos.stream()
                                        .map(d -> d.name)
                                        .collect(Collectors.toList());
                                Platform.runLater(() -> {
                                    domainCombo.setPromptText("Select domain");
                                    domainCombo.getItems().addAll(domains);
                                    if (targetDomain != null && domains.contains(targetDomain)) {
                                        domainCombo.setValue(targetDomain);
                                    } else if (!domains.isEmpty()) {
                                        domainCombo.setValue(domains.get(0));
                                    }
                                });
                            } catch (Exception e) {
                                log.warn("Failed to list DeSec domains via API, falling back to credential", e);
                                Platform.runLater(() -> {
                                    domainCombo.setPromptText("Select domain");
                                    // Fallback: use the domain from the credential
                                    if (creds.getDomain() != null) {
                                        String domain = creds.getDomain();
                                        if (!domain.contains(".")) domain = domain + ".dedyn.io";
                                        domainCombo.getItems().add(domain);
                                        domainCombo.setValue(domain);
                                    }
                                });
                            }
                        }).start();
                    }
                    break;
                }
                case "Cloudflare": {
                    Credentials.CloudflareCredentials creds = vault.getVisibleCredentials().stream()
                            .filter(c -> c instanceof Credentials.CloudflareCredentials)
                            .map(c -> (Credentials.CloudflareCredentials) c)
                            .filter(c -> account.equals(c.getLabel()) || account.equals(c.getZoneName()) ||
                                    (c.getLabel() != null && c.getLabel().equalsIgnoreCase(account)))
                            .findFirst().orElse(null);
                    if (creds != null) {
                        domainCombo.setPromptText("Loading domains...");
                        new Thread(() -> {
                            try {
                                CloudflareDnsService svc = new CloudflareDnsService(creds);
                                List<String> domains = svc.listDomains();
                                Platform.runLater(() -> {
                                    domainCombo.setPromptText("Select domain");
                                    domainCombo.getItems().addAll(domains);
                                    if (targetDomain != null && domains.contains(targetDomain)) {
                                        domainCombo.setValue(targetDomain);
                                    } else if (!domains.isEmpty()) {
                                        domainCombo.setValue(domains.get(0));
                                    }
                                });
                            } catch (Exception e) {
                                log.warn("Failed to list Cloudflare domains via API, falling back to credential", e);
                                Platform.runLater(() -> {
                                    domainCombo.setPromptText("Select domain");
                                    // Fallback: use zoneName from credential
                                    if (creds.getZoneName() != null) {
                                        domainCombo.getItems().add(creds.getZoneName());
                                        domainCombo.setValue(creds.getZoneName());
                                    }
                                });
                            }
                        }).start();
                    }
                    break;
                }
                case "Namecheap": {
                    Credentials.NamecheapCredentials creds = vault.getVisibleCredentials().stream()
                            .filter(c -> c instanceof Credentials.NamecheapCredentials)
                            .map(c -> (Credentials.NamecheapCredentials) c)
                            .filter(c -> account.equals(c.getLabel()) || account.equals(c.getUsername()) ||
                                    (c.getLabel() != null && c.getLabel().equalsIgnoreCase(account)))
                            .findFirst().orElse(null);
                    if (creds != null) {
                        domainCombo.setPromptText("Loading domains...");
                        new Thread(() -> {
                            try {
                                NamecheapDnsService svc = new NamecheapDnsService(creds, "temp.com");
                                List<String> domains = svc.listDomains();
                                Platform.runLater(() -> {
                                    domainCombo.setPromptText("Select domain");
                                    domainCombo.getItems().addAll(domains);
                                    if (targetDomain != null && domains.contains(targetDomain)) {
                                        domainCombo.setValue(targetDomain);
                                    } else if (!domains.isEmpty()) {
                                        domainCombo.setValue(domains.get(0));
                                    }
                                });
                            } catch (Exception e) {
                                log.warn("Failed to list Namecheap domains", e);
                                Platform.runLater(() -> domainCombo.setPromptText("Failed to load"));
                            }
                        }).start();
                    }
                    break;
                }
                case "GoDaddy": {
                    Credentials.GodaddyCredentials creds = vault.getVisibleCredentials().stream()
                            .filter(c -> c instanceof Credentials.GodaddyCredentials)
                            .map(c -> (Credentials.GodaddyCredentials) c)
                            .filter(c -> account.equals(c.getLabel()) || "GoDaddy Account".equals(account) ||
                                    (c.getLabel() != null && c.getLabel().equalsIgnoreCase(account)))
                            .findFirst().orElse(null);
                    if (creds != null) {
                        domainCombo.setPromptText("Loading domains...");
                        new Thread(() -> {
                            try {
                                GodaddyDnsService svc = new GodaddyDnsService(creds, "temp.com");
                                List<String> domains = svc.listDomains();
                                Platform.runLater(() -> {
                                    domainCombo.setPromptText("Select domain");
                                    domainCombo.getItems().addAll(domains);
                                    if (targetDomain != null && domains.contains(targetDomain)) {
                                        domainCombo.setValue(targetDomain);
                                    } else if (!domains.isEmpty()) {
                                        domainCombo.setValue(domains.get(0));
                                    }
                                });
                            } catch (Exception e) {
                                log.warn("Failed to list GoDaddy domains", e);
                                Platform.runLater(() -> domainCombo.setPromptText("Failed to load"));
                            }
                        }).start();
                    }
                    break;
                }
            }
        } catch (Exception e) {
            log.warn("Failed to load domains for {} / {}", provider, account, e);
        }
    }

    private boolean validateStep2() {
        if (!rdnsEnabledCheck.isSelected()) return true;

        if (rdnsGroupPanels.isEmpty()) {
            showValidationError("No RDNS Groups", "Please add at least one RDNS group.");
            return false;
        }

        for (RdnsGroupPanel panel : rdnsGroupPanels) {
            String pattern = panel.getHostnamePattern();
            if (pattern == null || pattern.isEmpty()) {
                showValidationError("Invalid Pattern", "Hostname pattern cannot be empty in group '" + panel.getGroupName() + "'.");
                return false;
            }

            // RFC 1123 hostname validation — check the static portion of the pattern
            // (placeholders like {ip_last}, {index}, {random} are replaced at runtime)
            String testHostname = pattern
                    .replace("{ip_last}", "1")
                    .replace("{index}", "1")
                    .replace("{random}", "abc")
                    .replace("{instance}", "test")
                    .replace("{ip}", "1-2-3-4");
            if (!isValidRfc1123Hostname(testHostname)) {
                showValidationError("Invalid Hostname Pattern",
                        "Pattern '" + pattern + "' in group '" + panel.getGroupName() +
                        "' produces invalid hostnames.\n\n" +
                        "RFC 1123 rules:\n" +
                        "- Only letters (a-z), digits (0-9), and hyphens (-)\n" +
                        "- Cannot start or end with a hyphen\n" +
                        "- Each label max 63 characters\n" +
                        "- No spaces or special characters");
                return false;
            }

            if (panel.isCreateNewDomain()) {
                String newDomain = panel.getNewDomainName();
                if (newDomain == null || newDomain.trim().isEmpty()) {
                    showValidationError("New Domain Required", "Please enter a new domain name in group '" + panel.getGroupName() + "'.");
                    return false;
                }
            } else {
                String domain = panel.getDnsDomain();
                if (domain == null || domain.isEmpty()) {
                    showValidationError("DNS Domain Required", "Please select a DNS domain in group '" + panel.getGroupName() + "'.");
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * Validate a hostname label against RFC 1123.
     * Allows letters, digits, hyphens. Cannot start/end with hyphen. Max 63 chars per label.
     */
    private boolean isValidRfc1123Hostname(String hostname) {
        if (hostname == null || hostname.isEmpty()) return false;
        // Split by dots to validate each label independently
        String[] labels = hostname.split("\\.");
        for (String label : labels) {
            if (label.isEmpty() || label.length() > 63) return false;
            if (label.startsWith("-") || label.endsWith("-")) return false;
            if (!label.matches("[a-zA-Z0-9-]+")) return false;
        }
        return true;
    }

    // ==================== STEP 3: SPF/DMARC ====================

    private Node buildStep3SpfDmarc() {
        VBox content = new VBox(20);
        content.setFillWidth(true);

        // Enable SPF checkbox
        spfEnabledCheck = new CheckBox("Enable SPF & DMARC Records");
        spfEnabledCheck.setStyle("-fx-font-size: " + (int)AppTheme.FONT_BASE + "px; -fx-font-weight: bold;");
        spfEnabledCheck.setSelected(false);

        VBox spfSettings = new VBox(16);
        spfSettings.setVisible(false);
        spfSettings.setManaged(false);

        spfEnabledCheck.selectedProperty().addListener((obs, old, val) -> {
            spfSettings.setVisible(val);
            spfSettings.setManaged(val);
            spfConfig.enabled = val;
        });

        content.getChildren().addAll(spfEnabledCheck, spfSettings);

        // Info banner
        HBox infoBanner = createInfoBanner(
                "Create SPF groups to organize instances. Each group gets its own SPF and DMARC record with a unique subdomain.",
                COLOR_PRIMARY, "#DEEBFF");
        spfSettings.getChildren().add(infoBanner);

        // Sequential processing checkbox (#13)
        spfSequentialCheck = new CheckBox("Process groups sequentially (run RDNS + SPF per group before next)");
        spfSequentialCheck.setStyle("-fx-font-size: " + (int)AppTheme.FONT_SM + "px; -fx-text-fill: " + COLOR_TEXT + ";");
        spfSettings.getChildren().add(spfSequentialCheck);

        // Global wipe old records checkbox
        spfWipeRecordsCheck = new CheckBox("Delete ALL existing records on selected domains before creating new ones");
        spfWipeRecordsCheck.setStyle("-fx-font-size: " + (int)AppTheme.FONT_SM + "px; -fx-text-fill: " + COLOR_DANGER + ";");
        spfWipeRecordsCheck.setTooltip(new Tooltip("Delete ALL existing A, AAAA, and TXT records on the entire domain before adding new SPF/DMARC/A records. Cleans the domain completely for a fresh start."));
        spfSettings.getChildren().add(spfWipeRecordsCheck);

        // Groups container
        spfGroupsContainer = new VBox(12);

        // Add group button
        Button addGroupBtn = new Button("Add SPF Group");
        addGroupBtn.setGraphic(createIcon(FontAwesomeSolid.PLUS, 12, COLOR_SUCCESS));
        addGroupBtn.setStyle("-fx-background-color: " + COLOR_SUCCESS + "; -fx-text-fill: white; " +
                "-fx-font-weight: bold; -fx-padding: 8 16; -fx-background-radius: 4;");
        addGroupBtn.setOnAction(e -> addSpfGroup());

        Button saveAllBtn = new Button("Save Changes");
        saveAllBtn.setGraphic(createIcon(FontAwesomeSolid.SAVE, 12, "white"));
        saveAllBtn.setStyle("-fx-background-color: " + COLOR_PRIMARY + "; -fx-text-fill: white; " +
                "-fx-font-weight: bold; -fx-padding: 8 16; -fx-background-radius: 4;");
        saveAllBtn.setOnAction(e -> {
            autoSaveAllSpfGroups();
            DialogUtils.showInfo("Saved", "SPF Configurations Saved",
                    "All SPF group configurations have been saved to vault.");
        });

        Button autoGroupSpfBtn = new Button("Auto-group");
        autoGroupSpfBtn.setGraphic(createIcon(FontAwesomeSolid.MAGIC, 12, "white"));
        autoGroupSpfBtn.setStyle("-fx-background-color: " + COLOR_WARNING + "; -fx-text-fill: white; " +
                "-fx-font-weight: bold; -fx-padding: 8 16; -fx-background-radius: 4;");
        autoGroupSpfBtn.setTooltip(new Tooltip("Auto-create groups by instance name pattern"));
        autoGroupSpfBtn.setOnAction(e -> autoGroupSpf());

        Button regenSpfBtn = new Button("Regenerate Names");
        regenSpfBtn.setGraphic(createIcon(FontAwesomeSolid.SYNC_ALT, 12, "white"));
        regenSpfBtn.setStyle("-fx-background-color: " + COLOR_PRIMARY + "; -fx-text-fill: white; " +
                "-fx-font-weight: bold; -fx-padding: 8 16; -fx-background-radius: 4;");
        regenSpfBtn.setTooltip(new Tooltip("Generate fresh random names for ALL SPF subdomains"));
        regenSpfBtn.setOnAction(e -> regenerateAllSpfNames());

        Region btnSpacer = new Region();
        HBox.setHgrow(btnSpacer, Priority.ALWAYS);

        spfSettings.getChildren().add(spfGroupsContainer);
        // Action buttons moved to step toolbar (pinned above footer)
        this.spfToolbarButtons = new javafx.scene.Node[]{addGroupBtn, autoGroupSpfBtn, regenSpfBtn, btnSpacer, saveAllBtn};

        // Auto-load saved SPF groups from vault
        restoreSavedSpfGroups();

        return content;
    }

    /**
     * Restore previously saved SPF groups from vault on wizard open.
     */
    private void restoreSavedSpfGroups() {
        if (vaultService == null) return;
        Vault vault = vaultService.getCurrentVault();
        if (vault == null || vault.getSettings() == null) return;

        List<SpfGroupConfig> savedGroups = loadSavedSpfGroups(vault.getSettings());
        if (savedGroups.isEmpty()) return;

        for (SpfGroupConfig config : savedGroups) {
            SpfGroupPanel panel = new SpfGroupPanel(config.name, config.subdomain, instancesData);
            panel.setOnRemove(() -> {
                spfGroupPanels.remove(panel);
                spfGroupsContainer.getChildren().remove(panel);
            });
            panel.applyConfig(config);
            spfGroupPanels.add(panel);
            spfGroupsContainer.getChildren().add(panel);
        }

        // DON'T auto-enable SPF — user must explicitly check the box
        // Saved groups are loaded and ready, but SPF stays off until user enables it

        // Restore global wipe setting from saved groups
        boolean anyWipe = savedGroups.stream().anyMatch(g -> g.wipeOldRecords);
        spfWipeRecordsCheck.setSelected(anyWipe);

        log.info("Restored {} saved SPF groups from vault", savedGroups.size());
    }

    /**
     * Auto-save all current SPF groups to vault.
     */
    private void autoSaveAllSpfGroups() {
        if (vaultService == null) return;
        Vault vault = vaultService.getCurrentVault();
        if (vault == null) return;

        Vault.Settings settings = vault.getSettings();
        if (settings == null) {
            settings = new Vault.Settings();
            vault.setSettings(settings);
        }

        try {
            List<SpfGroupConfig> groups = collectSpfGroupConfigs();
            com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
            settings.setSavedSpfGroups(mapper.writeValueAsString(groups));
            vaultService.saveCurrentVault();
            log.info("Auto-saved {} SPF groups to vault", groups.size());
        } catch (Exception e) {
            log.warn("Failed to auto-save SPF groups", e);
        }
    }

    private void addSpfGroup() {
        String groupName = "Group " + (spfGroupPanels.size() + 1);
        String subdomain = generateRandomWord();

        SpfGroupPanel panel = new SpfGroupPanel(groupName, subdomain, instancesData);
        panel.setOnRemove(() -> {
            spfGroupPanels.remove(panel);
            spfGroupsContainer.getChildren().remove(panel);
        });

        spfGroupPanels.add(panel);
        spfGroupsContainer.getChildren().add(panel);
    }

    // ==================== RDNS GROUP HELPERS ====================

    private void addRdnsGroup() {
        String groupName = "RDNS Group " + (rdnsGroupPanels.size() + 1);

        RdnsGroupPanel panel = new RdnsGroupPanel(groupName, instancesData);
        panel.setOnRemove(() -> {
            rdnsGroupPanels.remove(panel);
            rdnsGroupsContainer.getChildren().remove(panel);
        });

        rdnsGroupPanels.add(panel);
        rdnsGroupsContainer.getChildren().add(panel);
    }

    private void autoGroupRdns() {
        // Collect selected instances from step 1
        List<InstanceRowData> selected = new ArrayList<>();
        for (InstanceRowData row : instancesData) {
            if (row.isSelected()) selected.add(row);
        }
        if (selected.isEmpty()) {
            DialogUtils.showInfo("No Instances", "No instances selected",
                    "Please select instances in Step 1 first.");
            return;
        }

        // Group by name pattern using GroupingUtils
        Map<String, List<InstanceRowData>> detectedGroups = new LinkedHashMap<>();
        for (InstanceRowData inst : selected) {
            String baseName = GroupingUtils.extractBaseName(inst.getInstanceName());
            detectedGroups.computeIfAbsent(baseName, k -> new ArrayList<>()).add(inst);
        }
        String summary = GroupingUtils.generateGroupSummary(detectedGroups);

        boolean confirmed = DialogUtils.showConfirmation(
                "Smart Auto-Group",
                "Auto-group RDNS by instance name pattern",
                summary + "\n\nThis will replace existing RDNS groups. Continue?"
        );
        if (!confirmed) return;

        rdnsGroupPanels.clear();
        rdnsGroupsContainer.getChildren().clear();

        int autoFilled = 0;
        for (Map.Entry<String, List<InstanceRowData>> entry : detectedGroups.entrySet()) {
            String groupName = entry.getKey();
            List<InstanceRowData> groupInstances = entry.getValue();

            RdnsGroupPanel panel = new RdnsGroupPanel(groupName, instancesData);
            panel.setOnRemove(() -> {
                rdnsGroupPanels.remove(panel);
                rdnsGroupsContainer.getChildren().remove(panel);
            });

            // Pre-select instances in this group
            List<String> instanceIds = new ArrayList<>();
            for (InstanceRowData inst : groupInstances) {
                instanceIds.add(inst.getInstanceId());
            }
            panel.addInstanceIds(instanceIds);

            // Auto-fill from DNS Registry patterns
            var suggestion = dnsAutoConfigService.suggestRdnsConfig(groupName);
            if (suggestion != null) {
                RdnsGroupConfig config = new RdnsGroupConfig();
                config.name = suggestion.groupName != null ? suggestion.groupName : groupName;
                if (suggestion.pattern != null) config.hostnamePattern = suggestion.pattern;
                if (suggestion.dnsProvider != null) config.dnsProvider = suggestion.dnsProvider;
                if (suggestion.domain != null) config.dnsDomain = suggestion.domain;
                config.instanceIds = instanceIds;
                panel.applyConfig(config);
                autoFilled++;
            }

            rdnsGroupPanels.add(panel);
            rdnsGroupsContainer.getChildren().add(panel);
        }
        if (autoFilled > 0) {
            ToastNotification.success(autoFilled + " group(s) auto-configured from DNS Registry");
        }
    }

    private void autoGroupSpf() {
        // Collect selected instances from step 1
        List<InstanceRowData> selected = new ArrayList<>();
        for (InstanceRowData row : instancesData) {
            if (row.isSelected()) selected.add(row);
        }
        if (selected.isEmpty()) {
            DialogUtils.showInfo("No Instances", "No instances selected",
                    "Please select instances in Step 1 first.");
            return;
        }

        // Group by name pattern using GroupingUtils
        Map<String, List<InstanceRowData>> detectedGroups = new LinkedHashMap<>();
        for (InstanceRowData inst : selected) {
            String baseName = GroupingUtils.extractBaseName(inst.getInstanceName());
            detectedGroups.computeIfAbsent(baseName, k -> new ArrayList<>()).add(inst);
        }
        String summary = GroupingUtils.generateGroupSummary(detectedGroups);

        boolean confirmed = DialogUtils.showConfirmation(
                "Smart Auto-Group",
                "Auto-group SPF by instance name pattern",
                summary + "\n\nThis will replace existing SPF groups. Continue?"
        );
        if (!confirmed) return;

        spfGroupPanels.clear();
        spfGroupsContainer.getChildren().clear();

        int autoFilled = 0;
        for (Map.Entry<String, List<InstanceRowData>> entry : detectedGroups.entrySet()) {
            String groupName = entry.getKey();
            List<InstanceRowData> groupInstances = entry.getValue();

            // Try auto-config from DNS Registry first, fall back to random name
            var suggestion = dnsAutoConfigService.suggestSpfConfig(groupName);
            String subdomain = (suggestion != null && suggestion.subdomain != null)
                    ? suggestion.subdomain : generateRandomWord();

            SpfGroupPanel panel = new SpfGroupPanel(groupName, subdomain, instancesData);
            panel.setOnRemove(() -> {
                spfGroupPanels.remove(panel);
                spfGroupsContainer.getChildren().remove(panel);
            });

            // Pre-select instances in this group
            List<String> instanceIds = new ArrayList<>();
            for (InstanceRowData inst : groupInstances) {
                instanceIds.add(inst.getInstanceId());
            }
            panel.addInstanceIds(instanceIds);

            // Apply full suggestion if available
            if (suggestion != null) {
                SpfGroupConfig config = new SpfGroupConfig();
                config.name = groupName;
                config.subdomain = subdomain;
                if (suggestion.domain != null) config.dnsDomain = suggestion.domain;
                if (suggestion.spfPolicy != null) config.spfPolicy = suggestion.spfPolicy;
                if (suggestion.dmarcPolicy != null) config.dmarcPolicy = suggestion.dmarcPolicy;
                config.instanceIds = instanceIds;
                panel.applyConfig(config);
                autoFilled++;
            }

            spfGroupPanels.add(panel);
            spfGroupsContainer.getChildren().add(panel);
        }
        if (autoFilled > 0) {
            ToastNotification.success(autoFilled + " SPF group(s) auto-configured from DNS Registry");
        }
    }

    private List<RdnsGroupConfig> collectRdnsGroupConfigs() {
        List<RdnsGroupConfig> configs = new ArrayList<>();
        for (RdnsGroupPanel panel : rdnsGroupPanels) {
            RdnsGroupConfig config = new RdnsGroupConfig();
            config.name = panel.getGroupName();
            config.hostnamePattern = panel.getHostnamePattern();
            config.startIndex = panel.getStartIndex();
            config.instanceIds = panel.getSelectedInstanceIds();
            config.dnsProvider = panel.getDnsProvider();
            config.dnsAccount = panel.getDnsAccount();
            config.dnsDomain = panel.getDnsDomain();
            config.createNewDomain = panel.isCreateNewDomain();
            config.newDomainName = panel.getNewDomainName();
            config.useWildcard = panel.isUseWildcard();
            config.manualDomain = panel.isManualDomain();
            config.manualDomainValue = panel.getManualDomainValue();
            configs.add(config);
        }
        return configs;
    }

    private void autoSaveAllRdnsGroups() {
        if (vaultService == null) return;
        Vault vault = vaultService.getCurrentVault();
        if (vault == null) return;

        Vault.Settings settings = vault.getSettings();
        if (settings == null) {
            settings = new Vault.Settings();
            vault.setSettings(settings);
        }

        try {
            List<RdnsGroupConfig> groups = collectRdnsGroupConfigs();
            com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
            settings.setSavedRdnsGroups(mapper.writeValueAsString(groups));
            vaultService.saveCurrentVault();
            log.info("Auto-saved {} RDNS groups to vault", groups.size());
        } catch (Exception e) {
            log.warn("Failed to auto-save RDNS groups", e);
        }
    }

    private void restoreSavedRdnsGroups() {
        if (vaultService == null) return;
        Vault vault = vaultService.getCurrentVault();
        if (vault == null || vault.getSettings() == null) return;

        List<RdnsGroupConfig> savedGroups = loadSavedRdnsGroups(vault.getSettings());
        if (savedGroups.isEmpty()) return;

        for (RdnsGroupConfig config : savedGroups) {
            RdnsGroupPanel panel = new RdnsGroupPanel(config.name, instancesData);
            panel.setOnRemove(() -> {
                rdnsGroupPanels.remove(panel);
                rdnsGroupsContainer.getChildren().remove(panel);
            });
            panel.applyConfig(config);
            rdnsGroupPanels.add(panel);
            rdnsGroupsContainer.getChildren().add(panel);
        }

        // DON'T auto-enable RDNS — user must explicitly check the box
        // Saved groups are loaded and ready, but RDNS stays off until user enables it

        log.info("Restored {} saved RDNS groups from vault", savedGroups.size());
    }

    /**
     * Build service-level RDNS group configurations from wizard-level configs.
     */
    private List<SecondaryIPRenewalService.RdnsGroupConfiguration> buildRdnsGroupConfigs(
            List<RdnsGroupConfig> wizardConfigs) {
        List<SecondaryIPRenewalService.RdnsGroupConfiguration> serviceConfigs = new ArrayList<>();

        for (RdnsGroupConfig wc : wizardConfigs) {
            SecondaryIPRenewalService.RdnsGroupConfiguration sc = new SecondaryIPRenewalService.RdnsGroupConfiguration();
            sc.name = wc.name;
            sc.pattern = wc.hostnamePattern;
            sc.startIndex = wc.startIndex;
            sc.instanceIds = new ArrayList<>(wc.instanceIds);
            sc.dnsPropagationSeconds = dnsPropagationSpinner.getValue();
            sc.useWildcard = wc.useWildcard;
            sc.manualDomain = wc.manualDomain;

            if (wc.manualDomain) {
                // Manual domain: user manages DNS externally, no provider needed
                sc.domain = wc.manualDomainValue;
            } else if (wc.createNewDomain) {
                sc.domain = wc.newDomainName + ".dedyn.io";
                sc.desecNewDomain = wc.newDomainName;
                sc.desecCreateNew = true;
            } else {
                sc.domain = wc.dnsDomain;
            }

            // Create forward DNS provider (only for non-manual groups)
            if (!wc.manualDomain) {
                try {
                    String domainForProvider = sc.domain;
                    DnsProvider forwardProvider = createDnsProvider(wc.dnsProvider, wc.dnsAccount, domainForProvider);
                    if (forwardProvider != null) {
                        sc.forwardDnsProvider = forwardProvider;
                    }

                    // DeSec-specific: store API token
                    if ("DeSec".equals(wc.dnsProvider) && vaultService != null) {
                        Vault vault = vaultService.getCurrentVault();
                        if (vault != null) {
                            Credentials.DesecCredentials creds = vault.getVisibleCredentials().stream()
                                    .filter(c -> c instanceof Credentials.DesecCredentials)
                                    .map(c -> (Credentials.DesecCredentials) c)
                                    .filter(c -> wc.dnsAccount.equals(c.getLabel()) || wc.dnsAccount.equals(c.getDomain()))
                                    .findFirst().orElse(null);
                            if (creds != null) {
                                sc.desecApiToken = creds.getApiToken();
                            }
                        }
                    }
                } catch (Exception e) {
                    log.warn("Failed to create RDNS DNS provider for group {}: {}/{}", wc.name, wc.dnsProvider, wc.dnsAccount, e);
                }
            }

            serviceConfigs.add(sc);
        }

        return serviceConfigs;
    }

    /**
     * Build service-level SPF group configurations from wizard-level configs.
     */
    private List<SecondaryIPRenewalService.SpfGroupConfiguration> buildSpfGroupConfigs(
            List<SpfGroupConfig> wizardConfigs) {
        List<SecondaryIPRenewalService.SpfGroupConfiguration> serviceConfigs = new ArrayList<>();

        for (SpfGroupConfig wc : wizardConfigs) {
            SecondaryIPRenewalService.SpfGroupConfiguration sc = new SecondaryIPRenewalService.SpfGroupConfiguration();
            sc.name = wc.name;
            sc.subdomain = wc.subdomain;
            sc.spfPolicy = wc.spfPolicy;
            sc.dmarcPolicy = wc.dmarcPolicy;
            sc.dmarcEmail = wc.dmarcEmail;
            sc.instanceIds = new ArrayList<>(wc.instanceIds);
            sc.wipeOldRecords = wc.wipeOldRecords;

            try {
                DnsProvider provider = createDnsProviderForGroup(wc, msg -> log.debug(msg));
                sc.dnsProvider = provider;
            } catch (Exception e) {
                log.warn("Failed to create SPF DNS provider for group {}: {}", wc.name, e.getMessage());
            }

            serviceConfigs.add(sc);
        }

        return serviceConfigs;
    }

    // ==================== STEP 4: TIMING ====================

    private Node buildStep4Timing() {
        VBox content = new VBox(20);
        content.setFillWidth(true);

        // Concurrency section
        VBox concurrencySection = createFormSection("Concurrency");

        concurrencySpinner = new Spinner<>(1, 20, timingConfig.maxConcurrent);
        concurrencySpinner.setEditable(true);
        concurrencySpinner.setPrefWidth(100);

        batchDelaySpinner = new Spinner<>(0, 60, timingConfig.batchDelay);
        batchDelaySpinner.setEditable(true);
        batchDelaySpinner.setPrefWidth(100);

        concurrencySection.getChildren().addAll(
                createFormFieldWithUnit("Max Concurrent Operations", concurrencySpinner, "parallel"),
                createFormFieldWithUnit("Delay Between Batches", batchDelaySpinner, "seconds")
        );

        // Timing section
        VBox timingSection = createFormSection("Operation Timing");

        releaseWaitSpinner = new Spinner<>(0, 300, timingConfig.releaseWait);
        releaseWaitSpinner.setEditable(true);
        releaseWaitSpinner.setPrefWidth(100);

        dnsPropagationSpinner = new Spinner<>(0, 300, timingConfig.dnsPropagation);
        dnsPropagationSpinner.setEditable(true);
        dnsPropagationSpinner.setPrefWidth(100);

        timingSection.getChildren().addAll(
                createFormFieldWithUnit("Wait After IP Release", releaseWaitSpinner, "seconds"),
                createFormFieldWithUnit("DNS Propagation Wait", dnsPropagationSpinner, "seconds")
        );

        // Retry section
        VBox retrySection = createFormSection("Error Handling");

        retryAttemptsSpinner = new Spinner<>(0, 10, timingConfig.retryAttempts);
        retryAttemptsSpinner.setEditable(true);
        retryAttemptsSpinner.setPrefWidth(100);

        retryDelaySpinner = new Spinner<>(0, 120, timingConfig.retryDelay);
        retryDelaySpinner.setEditable(true);
        retryDelaySpinner.setPrefWidth(100);

        retrySection.getChildren().addAll(
                createFormFieldWithUnit("Retry Attempts", retryAttemptsSpinner, "times"),
                createFormFieldWithUnit("Retry Delay", retryDelaySpinner, "seconds")
        );

        // Save as default button
        Button saveDefaultsBtn = new Button("Save as Defaults");
        saveDefaultsBtn.setGraphic(createIcon(FontAwesomeSolid.SAVE, 12, COLOR_PRIMARY));
        saveDefaultsBtn.setOnAction(e -> saveTimingDefaults());

        HBox saveRow = new HBox(saveDefaultsBtn);
        saveRow.setAlignment(Pos.CENTER_RIGHT);

        content.getChildren().addAll(concurrencySection, timingSection, retrySection, saveRow);

        return content;
    }

    private void saveTimingDefaults() {
        if (vaultService == null) return;

        Vault vault = vaultService.getCurrentVault();
        if (vault == null) return;

        Vault.Settings settings = vault.getSettings();
        if (settings == null) {
            settings = new Vault.Settings();
            vault.setSettings(settings);
        }

        settings.setRenewalMaxConcurrentOps(concurrencySpinner.getValue());
        settings.setRenewalBatchDelaySeconds(batchDelaySpinner.getValue());
        settings.setRenewalReleaseWaitSeconds(releaseWaitSpinner.getValue());
        settings.setRenewalDnsPropagationSeconds(dnsPropagationSpinner.getValue());
        settings.setRenewalRetryAttempts(retryAttemptsSpinner.getValue());
        settings.setRenewalRetryDelaySeconds(retryDelaySpinner.getValue());

        try {
            vaultService.saveCurrentVault();
            DialogUtils.showSuccess("Saved", "Timing Settings Saved", "Settings saved as defaults successfully.");
        } catch (Exception e) {
            log.error("Failed to save timing defaults", e);
            DialogUtils.showError("Error", "Save Failed", e.getMessage());
        }
    }

    // ==================== STEP 5: REVIEW & EXECUTE ====================

    // Review sections (hidden during execution)
    private VBox operationPreviewSection;
    private VBox estimatedTimeSection;
    private Node warningBanner;

    // Execution UI components
    private Button startExecutionBtn;
    private Button runInBackgroundBtn;
    private Button moveToBackgroundBtn;
    private Button stopExecutionBtn;
    private Button pauseResumeBtn;
    private Button previewBtn;
    private Button exportResultsBtn;
    private Button retryFailedBtn;
    private Button closeWizardBtn;
    private Button renewPerInstanceBtn;
    private Button releaseIpsBtn;
    private Button historyBtn;
    // executionPanel replaces old executionProgressSection
    private HBox executionToolbar;
    private HBox statusBanner;
    private Label statusBannerLabel;
    private FontIcon statusBannerIcon;
    private volatile boolean isRunning = false;
    private volatile boolean isPaused = false;
    private volatile boolean stopRequested = false;
    private Thread executionThread;

    // Track the current background operation (for move-to-background scenario)
    private Operation currentOperation;

    // Post-execution state
    private RenewalResult lastResult;
    private List<SecondaryIPInfo> lastIpsToRenew;
    private List<SecondaryIPInfo> lastFailedIps;

    private Node buildStep5Review() {
        VBox content = new VBox(16);
        content.setFillWidth(true);

        // ── Status Banner (hidden initially, shown during/after execution) ──
        statusBanner = new HBox(10);
        statusBanner.setAlignment(Pos.CENTER_LEFT);
        statusBanner.setPadding(new Insets(12, 16, 12, 16));
        statusBanner.setStyle("-fx-background-color: #DEEBFF; -fx-background-radius: 8;");
        statusBanner.setVisible(false);
        statusBanner.setManaged(false);
        statusBannerIcon = new FontIcon(FontAwesomeSolid.INFO_CIRCLE);
        statusBannerIcon.setIconSize(16);
        statusBannerIcon.setIconColor(Color.web(COLOR_PRIMARY));
        statusBannerLabel = new Label("Ready");
        statusBannerLabel.setStyle("-fx-font-size: " + (int)AppTheme.FONT_MD + "px; -fx-font-weight: bold; -fx-text-fill: " + COLOR_TEXT + ";");
        statusBanner.getChildren().addAll(statusBannerIcon, statusBannerLabel);
        content.getChildren().add(statusBanner);

        // ── Review Summary Cards ──
        reviewContent = new VBox(12);
        content.getChildren().add(reviewContent);

        // ── Operation Preview ──
        operationPreviewSection = createFormSection("Operation Preview");
        operationPreview = new TextArea();
        operationPreview.setEditable(false);
        operationPreview.setPrefRowCount(5);
        operationPreview.setStyle("-fx-font-family: 'Monospace'; -fx-font-size: " + (int)AppTheme.FONT_SM + "px; " +
                "-fx-control-inner-background: #FAFBFC; -fx-border-color: " + COLOR_BORDER + "; -fx-border-radius: 4;");
        operationPreviewSection.getChildren().add(operationPreview);
        content.getChildren().add(operationPreviewSection);

        // ── Time Estimation Card (pre-execution) ──
        estimatedTimeSection = new VBox(8);
        estimatedTimeSection.setPadding(new Insets(14, 16, 14, 16));
        estimatedTimeSection.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-background-radius: 8; " +
                "-fx-border-color: " + COLOR_BORDER + "; -fx-border-radius: 8;");

        HBox timeRow = new HBox(32);
        timeRow.setAlignment(Pos.CENTER_LEFT);

        VBox estimatedBox = new VBox(2);
        Label estLabel = new Label("ESTIMATED TIME");
        estLabel.setStyle("-fx-font-size: 10px; -fx-font-weight: bold; -fx-text-fill: " + COLOR_TEXT_SUBTLE + "; -fx-letter-spacing: 0.5;");
        estimatedTimeLabel = new Label("Calculating...");
        estimatedTimeLabel.setStyle("-fx-font-size: 18px; -fx-font-weight: bold; -fx-text-fill: " + COLOR_PRIMARY + ";");
        estimatedBox.getChildren().addAll(estLabel, estimatedTimeLabel);

        timeRow.getChildren().add(estimatedBox);
        estimatedTimeSection.getChildren().add(timeRow);
        content.getChildren().add(estimatedTimeSection);

        // ── Warning Banner ──
        warningBanner = createInfoBanner(
                "This operation will RELEASE existing secondary IPs and allocate NEW ones. Make sure you have saved any important IP information.",
                COLOR_WARNING, "#FFFAE6");
        content.getChildren().add(warningBanner);

        // ── Execution Panel (hidden until execution starts) ──
        executionPanel = new ExecutionPanel(
                "Release", "Wait", "Allocate", "Associate + DNS", "Propagation", "PTR + SPF");
        executionPanel.hide();
        executionPanel.enableResilienceBanner();
        VBox.setVgrow(executionPanel, Priority.ALWAYS);

        // Network status indicator
        HBox networkStatusBox = new HBox(6);
        networkStatusBox.setAlignment(Pos.CENTER_LEFT);
        networkStatusBox.setPadding(new Insets(4, 8, 4, 8));
        Circle networkDot = new Circle(5);
        networkDot.setFill(Color.web(AppTheme.SUCCESS));
        Label networkLabel = new Label("Connected");
        networkLabel.setStyle("-fx-font-size: " + (int)AppTheme.FONT_XS + "px; -fx-text-fill: #4CAF50;");
        networkStatusBox.getChildren().addAll(networkDot, networkLabel);
        networkStatusBox.visibleProperty().bind(executionPanel.visibleProperty());
        networkStatusBox.managedProperty().bind(executionPanel.managedProperty());

        Timeline networkCheck = new Timeline(new KeyFrame(Duration.seconds(3), evt -> {
            boolean online = com.agency.mtacontrol.service.NetworkHealthCheck.isInternetAvailable();
            networkDot.setFill(online ? Color.web(AppTheme.SUCCESS) : Color.web(AppTheme.DANGER));
            networkLabel.setText(online ? "Connected" : "Network Down");
            networkLabel.setStyle("-fx-font-size: " + (int)AppTheme.FONT_XS + "px; -fx-text-fill: " + (online ? AppTheme.SUCCESS : AppTheme.DANGER) + ";");
        }));
        networkCheck.setCycleCount(Timeline.INDEFINITE);
        networkCheck.play();

        // ── Live Results Table (shown during/after execution) ──
        liveResultsData = javafx.collections.FXCollections.observableArrayList();
        liveResultsContainer = buildLiveResultsPanel();
        liveResultsContainer.setVisible(false);
        liveResultsContainer.setManaged(false);

        content.getChildren().addAll(networkStatusBox, executionPanel, liveResultsContainer);

        // ── Action Toolbar ──
        executionToolbar = new HBox(10);
        executionToolbar.setAlignment(Pos.CENTER_LEFT);
        executionToolbar.setPadding(new Insets(14, 16, 14, 16));
        executionToolbar.setStyle("-fx-background-color: " + COLOR_BACKGROUND_SUBTLE + "; " +
                "-fx-background-radius: 8; -fx-border-color: " + COLOR_BORDER + "; -fx-border-radius: 8;");

        // ---- Pre-execution buttons ----
        previewBtn = createToolbarButton("Preview", FontAwesomeSolid.EYE, "#5243AA");
        previewBtn.setOnAction(e -> executeDryRun());

        startExecutionBtn = createToolbarButton("Start Execution", FontAwesomeSolid.PLAY, COLOR_SUCCESS);
        startExecutionBtn.setOnAction(e -> confirmAndExecute(false));

        runInBackgroundBtn = createToolbarButton("Run in Background", FontAwesomeSolid.CLOUD_UPLOAD_ALT, COLOR_PRIMARY);
        runInBackgroundBtn.setOnAction(e -> confirmAndExecute(true));
        setNodeVisible(runInBackgroundBtn, false); // Hidden initially, shown only during execution

        // ---- Per-instance buttons ----
        renewPerInstanceBtn = createToolbarButton("Renew IPs", FontAwesomeSolid.SYNC, COLOR_PRIMARY);
        renewPerInstanceBtn.setOnAction(e -> confirmPerInstanceRenewal());

        releaseIpsBtn = createToolbarButton("Release IPs", FontAwesomeSolid.TRASH_ALT, COLOR_DANGER);
        releaseIpsBtn.setOnAction(e -> confirmPerInstanceRelease());

        // ---- Runtime control buttons (hidden until running) ----
        pauseResumeBtn = createToolbarButton("Pause", FontAwesomeSolid.PAUSE, COLOR_WARNING);
        pauseResumeBtn.setOnAction(e -> togglePauseResume());
        setNodeVisible(pauseResumeBtn, false);

        stopExecutionBtn = createToolbarButton("Stop", FontAwesomeSolid.STOP, COLOR_DANGER);
        stopExecutionBtn.setOnAction(e -> confirmAndStop());
        setNodeVisible(stopExecutionBtn, false);

        moveToBackgroundBtn = createToolbarButton("Move to Background", FontAwesomeSolid.CLOUD_UPLOAD_ALT, COLOR_PRIMARY);
        moveToBackgroundBtn.setOnAction(e -> {
            moveToBackground();
            closeWithSuccess();
        });
        setNodeVisible(moveToBackgroundBtn, false);

        // ---- Post-execution buttons (hidden until execution completes) ----
        closeWizardBtn = createToolbarButton("Done", FontAwesomeSolid.CHECK_CIRCLE, COLOR_SUCCESS);
        closeWizardBtn.setOnAction(e -> {
            autoSaveAllSpfGroups();
            closeWithSuccess();
        });
        setNodeVisible(closeWizardBtn, false);

        retryFailedBtn = createToolbarButton("Retry Failed", FontAwesomeSolid.REDO, COLOR_WARNING);
        retryFailedBtn.setOnAction(e -> retryFailedIps());
        setNodeVisible(retryFailedBtn, false);

        exportResultsBtn = createToolbarButton("Export CSV", FontAwesomeSolid.FILE_EXPORT, "#5243AA");
        exportResultsBtn.setOnAction(e -> exportResultsToCsv());
        setNodeVisible(exportResultsBtn, false);

        // Spacer pushes secondary actions to the right
        Region toolbarSpacer = new Region();
        HBox.setHgrow(toolbarSpacer, Priority.ALWAYS);

        executionToolbar.getChildren().addAll(
                previewBtn, startExecutionBtn, renewPerInstanceBtn, releaseIpsBtn, runInBackgroundBtn,
                pauseResumeBtn, stopExecutionBtn, moveToBackgroundBtn,
                closeWizardBtn, retryFailedBtn,
                toolbarSpacer, exportResultsBtn
        );
        content.getChildren().add(executionToolbar);

        return content;
    }

    /**
     * Create a styled toolbar button with icon and color.
     */
    private Button createToolbarButton(String text, FontAwesomeSolid iconType, String bgColor) {
        Button btn = new Button(text);
        FontIcon icon = new FontIcon(iconType);
        icon.setIconSize(13);
        icon.setIconColor(Color.WHITE);
        btn.setGraphic(icon);
        btn.setStyle("-fx-background-color: " + bgColor + "; -fx-text-fill: white; " +
                "-fx-font-size: " + (int)AppTheme.FONT_MD + "px; -fx-font-weight: 600; -fx-padding: 8 18; " +
                "-fx-background-radius: 6; -fx-cursor: hand;");
        btn.setOnMouseEntered(e -> {
            if (!btn.isDisabled()) btn.setOpacity(0.85);
        });
        btn.setOnMouseExited(e -> btn.setOpacity(1.0));
        return btn;
    }

    /**
     * Helper to set both visible and managed on a node.
     */
    private void setNodeVisible(Node node, boolean visible) {
        node.setVisible(visible);
        node.setManaged(visible);
    }

    /**
     * Update the status banner display.
     */
    private void setStatusBanner(String text, String bgColor, String iconColor, FontAwesomeSolid iconType) {
        statusBanner.setStyle("-fx-background-color: " + bgColor + "; -fx-background-radius: 8;");
        statusBannerIcon.setIconCode(iconType);
        statusBannerIcon.setIconColor(Color.web(iconColor));
        statusBannerLabel.setText(text);
        setNodeVisible(statusBanner, true);
    }

    /**
     * Handle close request during execution - show confirmation dialog.
     */
    private boolean handleCloseRequest() {
        if (!isRunning) {
            if (resilienceController != null) {
                resilienceController.dispose();
            }
            autoSaveAllSpfGroups();
            return true; // Allow close when not running
        }

        // Show confirmation dialog with options
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION);
        alert.initOwner(getStage());
        alert.setTitle("Execution In Progress");
        alert.setHeaderText("IP renewal is currently running");
        alert.setContentText("What would you like to do?");

        ButtonType stopAndClose = new ButtonType("Stop & Close", ButtonBar.ButtonData.OK_DONE);
        ButtonType continueInBg = new ButtonType("Continue in Background", ButtonBar.ButtonData.LEFT);
        ButtonType stayOpen = new ButtonType("Stay Here", ButtonBar.ButtonData.CANCEL_CLOSE);

        alert.getButtonTypes().setAll(stopAndClose, continueInBg, stayOpen);

        var result = alert.showAndWait();
        if (result.isPresent()) {
            if (result.get() == stopAndClose) {
                // Stop execution and close
                stopExecution();
                ToastNotification.warning(!com.agency.mtacontrol.service.NetworkHealthCheck.isInternetAvailable()
                        ? "IP renewal stopped: Network lost" : "IP renewal stopped by user");
                return true;
            } else if (result.get() == continueInBg) {
                // Move to background — operation appears in the docked Operation Center panel
                moveToBackground();
                return true;
            }
        }
        return false; // Stay open
    }

    /**
     * Move the current foreground execution to background tracking.
     */
    private void moveToBackground() {
        if (!isRunning) return;

        long totalIps = instancesData.stream()
                .filter(InstanceRowData::isSelected)
                .mapToLong(InstanceRowData::getIpCount)
                .sum();
        long selectedCount = instancesData.stream().filter(InstanceRowData::isSelected).count();

        // Create an Operation and register it with OperationManager
        String name = "IP Renewal (" + totalIps + " IPs, " + selectedCount + " instances)";
        Operation operation = new Operation(name, OperationType.IP_RENEWAL);
        operation.setStatus(OperationStatus.RUNNING);
        operation.setMessage("Moved to background — execution in progress");

        // Copy existing logs from the execution panel to the Operation
        String existingLogs = executionPanel.getConsole().getPlainText();
        if (existingLogs != null && !existingLogs.isEmpty()) {
            for (String line : existingLogs.split("\n")) {
                if (!line.trim().isEmpty()) {
                    operation.addLog(line.trim());
                }
            }
        }

        // Set cancel action to stop the renewal service and interrupt the thread
        operation.setOnCancel(() -> {
            renewalService.requestStop();
            if (executionThread != null) {
                executionThread.interrupt();
            }
        });

        currentOperation = operation;
        OperationManager.getInstance().addOperation(operation);

        // Expand the Operation Center panel so the user sees the operation
        OperationCenterPanel.expandPanel();

        ToastNotification.info("IP renewal moved to background — see Operation Center", 5000,
                () -> OperationCenterPanel.expandPanel());
    }

    /**
     * Show confirmation dialog and then execute.
     */
    private void confirmAndExecute(boolean inBackground) {
        long selectedInstances = instancesData.stream().filter(InstanceRowData::isSelected).count();
        long totalIps = instancesData.stream()
                .filter(InstanceRowData::isSelected)
                .mapToLong(InstanceRowData::getIpCount)
                .sum();

        // Batch size warning (#9)
        String batchWarning = "";
        if (totalIps > 50) {
            int concurrency = concurrencySpinner.getValue();
            batchWarning = "\n\nWARNING: Large batch (" + totalIps + " IPs). AWS rate limits may cause delays.\n" +
                    "Current concurrency: " + concurrency + " parallel. Consider reducing to 3 or less for large batches.";
        }

        String content = String.format(
                "This will renew %d secondary IP(s) on %d instance(s). " +
                "Existing secondary public IPs will be RELEASED and replaced with new ones. " +
                "Mode: %s%s",
                totalIps, selectedInstances,
                inBackground ? "Run in Background" : "Run in Foreground",
                batchWarning);

        boolean confirmed = DialogUtils.showConfirmation(
                "Confirm IP Renewal",
                "Start IP Renewal?",
                content,
                "Start", "Cancel", getStage());
        if (confirmed) {
            runPreFlightChecks(inBackground);
        }
    }

    /**
     * Pre-flight validation checks (#12).
     */
    private void runPreFlightChecks(boolean inBackground) {
        // Show progress dialog
        Dialog<Boolean> preflightDialog = new Dialog<>();
        preflightDialog.initOwner(getStage());
        preflightDialog.setTitle("Pre-Flight Checks");
        preflightDialog.setHeaderText("Running pre-flight validation...");

        VBox checkList = new VBox(8);
        checkList.setPadding(new Insets(16));

        Label awsCheck = new Label("Checking AWS credentials...");
        awsCheck.setGraphic(createIcon(FontAwesomeSolid.SPINNER, 14, COLOR_PRIMARY));
        Label eipCheck = new Label("Checking Elastic IP limits...");
        eipCheck.setGraphic(createIcon(FontAwesomeSolid.SPINNER, 14, COLOR_PRIMARY));
        Label dnsCheck = new Label("Checking DNS provider...");
        dnsCheck.setGraphic(createIcon(FontAwesomeSolid.SPINNER, 14, COLOR_PRIMARY));

        checkList.getChildren().addAll(awsCheck, eipCheck, dnsCheck);
        preflightDialog.getDialogPane().setContent(checkList);
        preflightDialog.getDialogPane().getButtonTypes().add(ButtonType.CANCEL);
        preflightDialog.getDialogPane().setPrefWidth(400);

        preflightDialog.show();

        new Thread(() -> {
            boolean allPassed = true;
            List<String> warnings = new ArrayList<>();

            // Check 1: AWS credentials (with granular error categorization)
            try {
                renewalService.discoverAllSecondaryIPs();
                Platform.runLater(() -> {
                    awsCheck.setText("AWS credentials: OK");
                    awsCheck.setGraphic(createIcon(FontAwesomeSolid.CHECK_CIRCLE, 14, COLOR_SUCCESS));
                });
            } catch (Exception e) {
                allPassed = false;
                String errorMsg = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                String category;
                String advice;
                // Categorize the error type
                if (errorMsg.contains("credentials") || errorMsg.contains("security token")
                        || errorMsg.contains("SignatureDoesNotMatch") || errorMsg.contains("InvalidClientTokenId")) {
                    category = "CREDENTIALS";
                    advice = "Check your AWS Access Key and Secret Key in the vault.";
                } else if (errorMsg.contains("AccessDenied") || errorMsg.contains("UnauthorizedAccess")
                        || errorMsg.contains("not authorized") || errorMsg.contains("permission")) {
                    category = "PERMISSIONS";
                    advice = "Your IAM user/role lacks EC2 permissions (ec2:DescribeInstances, ec2:DescribeAddresses).";
                } else if (errorMsg.contains("timeout") || errorMsg.contains("connect")
                        || errorMsg.contains("UnknownHost") || errorMsg.contains("Network")) {
                    category = "NETWORK";
                    advice = "Cannot reach AWS API. Check your internet connection and proxy settings.";
                } else if (errorMsg.contains("Region") || errorMsg.contains("endpoint")) {
                    category = "CONFIGURATION";
                    advice = "AWS region may be misconfigured. Check your session region.";
                } else {
                    category = "UNKNOWN";
                    advice = "Unexpected error. See details below.";
                }
                String displayError = "[" + category + "] " + advice + "\nDetail: " + errorMsg;
                warnings.add("AWS check: " + displayError);
                Platform.runLater(() -> {
                    awsCheck.setText("AWS credentials: FAILED [" + category + "]");
                    awsCheck.setTooltip(new Tooltip(displayError));
                    awsCheck.setGraphic(createIcon(FontAwesomeSolid.TIMES_CIRCLE, 14, COLOR_DANGER));
                });
            }

            // Check 2: EIP count (basic check)
            long totalIps = instancesData.stream()
                    .filter(InstanceRowData::isSelected)
                    .mapToLong(InstanceRowData::getIpCount)
                    .sum();
            Platform.runLater(() -> {
                eipCheck.setText("Elastic IPs needed: " + totalIps);
                eipCheck.setGraphic(createIcon(FontAwesomeSolid.CHECK_CIRCLE, 14, COLOR_SUCCESS));
            });

            // Check 3: DNS provider (if RDNS enabled)
            if (rdnsEnabledCheck.isSelected() && !rdnsGroupPanels.isEmpty()) {
                int configuredGroups = (int) rdnsGroupPanels.stream()
                        .filter(p -> p.getDnsAccount() != null && !p.getDnsAccount().isEmpty())
                        .count();
                if (configuredGroups == rdnsGroupPanels.size()) {
                    Platform.runLater(() -> {
                        dnsCheck.setText("DNS provider: " + rdnsGroupPanels.size() + " RDNS group(s) configured");
                        dnsCheck.setGraphic(createIcon(FontAwesomeSolid.CHECK_CIRCLE, 14, COLOR_SUCCESS));
                    });
                } else {
                    warnings.add("Some RDNS groups missing DNS account");
                    Platform.runLater(() -> {
                        dnsCheck.setText("DNS provider: " + configuredGroups + "/" + rdnsGroupPanels.size() + " groups configured");
                        dnsCheck.setGraphic(createIcon(FontAwesomeSolid.EXCLAMATION_TRIANGLE, 14, COLOR_WARNING));
                    });
                }
            } else {
                Platform.runLater(() -> {
                    dnsCheck.setText("DNS provider: Skipped (RDNS disabled)");
                    dnsCheck.setGraphic(createIcon(FontAwesomeSolid.MINUS_CIRCLE, 14, COLOR_TEXT_SUBTLE));
                });
            }

            final boolean passed = allPassed;
            final List<String> finalWarnings = warnings;
            Platform.runLater(() -> {
                preflightDialog.close();

                if (!passed || !finalWarnings.isEmpty()) {
                    Alert warningAlert = new Alert(Alert.AlertType.WARNING);
                    warningAlert.initOwner(getStage());
                    warningAlert.setTitle("Pre-Flight Results");
                    warningAlert.setHeaderText(passed ? "Checks passed with warnings" : "Some checks failed");
                    warningAlert.setContentText(String.join("\n", finalWarnings) +
                            "\n\nDo you want to proceed anyway?");
                    warningAlert.getButtonTypes().setAll(
                            new ButtonType("Proceed Anyway", ButtonBar.ButtonData.OK_DONE),
                            new ButtonType("Cancel", ButtonBar.ButtonData.CANCEL_CLOSE)
                    );
                    warningAlert.showAndWait().ifPresent(r -> {
                        if (r.getButtonData() == ButtonBar.ButtonData.OK_DONE) {
                            executeRenewal(inBackground);
                        }
                    });
                } else {
                    executeRenewal(inBackground);
                }
            });
        }).start();
    }

    /**
     * Show confirmation dialog and then stop execution.
     */
    private void confirmAndStop() {
        Alert confirm = new Alert(Alert.AlertType.WARNING);
        confirm.initOwner(getStage());
        confirm.setTitle("Stop Execution");
        confirm.setHeaderText("Stop IP Renewal?");
        confirm.setContentText(
                "This will stop the IP renewal process.\n\n" +
                "IPs that have already been renewed will keep their new addresses.\n" +
                "IPs not yet processed will remain unchanged.\n\n" +
                "Are you sure you want to stop?");

        confirm.getButtonTypes().setAll(
                new ButtonType("Stop Execution", ButtonBar.ButtonData.OK_DONE),
                new ButtonType("Continue", ButtonBar.ButtonData.CANCEL_CLOSE)
        );

        confirm.showAndWait().ifPresent(result -> {
            if (result.getButtonData() == ButtonBar.ButtonData.OK_DONE) {
                stopExecution();
            }
        });
    }

    /**
     * Stop the running execution.
     */
    private void stopExecution() {
        if (resilienceController != null) {
            resilienceController.gracefulStop();
        }
        stopRequested = true;
        renewalService.requestStop();
        if (executionThread != null) {
            executionThread.interrupt();
        }
        executionPanel.logWarning(!com.agency.mtacontrol.service.NetworkHealthCheck.isInternetAvailable()
                ? "Execution stopped: Network connection lost."
                : "Execution stop requested by user.");

        if (currentOperation != null) {
            OperationManager.getInstance().cancelOperation(currentOperation);
            currentOperation = null;
        }

        Platform.runLater(() -> {
            isRunning = false;
            isPaused = false;
            executionPanel.stopTimer();
            setNodeVisible(stopExecutionBtn, false);
            setNodeVisible(pauseResumeBtn, false);
            setNodeVisible(moveToBackgroundBtn, false);
            setNodeVisible(previewBtn, true);
            setNodeVisible(startExecutionBtn, true);
            setNodeVisible(runInBackgroundBtn, false); // Keep hidden - use "Move to Background" during execution
            setNodeVisible(renewPerInstanceBtn, true);
            setNodeVisible(releaseIpsBtn, true);
            setNodeVisible(closeWizardBtn, true);
            closeWizardBtn.setText("Close");
            setStatusBanner(!com.agency.mtacontrol.service.NetworkHealthCheck.isInternetAvailable()
                    ? "Execution stopped: Network connection lost"
                    : "Execution stopped by user", "#FFFAE6", COLOR_WARNING, FontAwesomeSolid.HAND_PAPER);
            backBtn.setDisable(false);
            cancelBtn.setDisable(false);
            ToastNotification.warning("IP renewal stopped");
        });
    }

    /**
     * Toggle pause/resume execution (#11).
     */
    private void togglePauseResume() {
        if (resilienceController != null) {
            if (resilienceController.isPaused()) {
                resilienceController.resume();
            } else {
                resilienceController.pause();
            }
        }
        if (isPaused) {
            isPaused = false;
            renewalService.requestResume();
            executionPanel.logSuccess("Execution resumed by user.");
            Platform.runLater(() -> {
                pauseResumeBtn.setText("Pause");
                FontIcon pauseIcon = new FontIcon(FontAwesomeSolid.PAUSE);
                pauseIcon.setIconSize(13);
                pauseIcon.setIconColor(Color.WHITE);
                pauseResumeBtn.setGraphic(pauseIcon);
                pauseResumeBtn.setStyle("-fx-background-color: " + COLOR_WARNING + "; -fx-text-fill: white; " +
                        "-fx-font-size: " + (int)AppTheme.FONT_MD + "px; -fx-font-weight: 600; -fx-padding: 8 18; " +
                        "-fx-background-radius: 6; -fx-cursor: hand;");
                setStatusBanner("Execution in progress...", "#DEEBFF", COLOR_PRIMARY, FontAwesomeSolid.SPINNER);
            });
        } else {
            isPaused = true;
            renewalService.requestPause();
            executionPanel.logWarning("Execution paused by user.");
            Platform.runLater(() -> {
                pauseResumeBtn.setText("Resume");
                FontIcon resumeIcon = new FontIcon(FontAwesomeSolid.PLAY);
                resumeIcon.setIconSize(13);
                resumeIcon.setIconColor(Color.WHITE);
                pauseResumeBtn.setGraphic(resumeIcon);
                pauseResumeBtn.setStyle("-fx-background-color: " + COLOR_SUCCESS + "; -fx-text-fill: white; " +
                        "-fx-font-size: " + (int)AppTheme.FONT_MD + "px; -fx-font-weight: 600; -fx-padding: 8 18; " +
                        "-fx-background-radius: 6; -fx-cursor: hand;");
                setStatusBanner("Execution paused", "#FFFAE6", COLOR_WARNING, FontAwesomeSolid.PAUSE_CIRCLE);
            });
        }
    }

    /**
     * Execute the IP renewal operation.
     */
    private void executeRenewal(boolean runInBackground) {
        if (isRunning) return;

        // Auto-save groups before execution
        autoSaveAllSpfGroups();
        autoSaveAllRdnsGroups();

        // Capture configuration
        final List<String> selectedInstanceIds = instancesData.stream()
                .filter(InstanceRowData::isSelected)
                .map(InstanceRowData::getInstanceId)
                .collect(Collectors.toList());
        final boolean rdnsEnabled = rdnsEnabledCheck.isSelected();
        final List<RdnsGroupConfig> rdnsGroups = rdnsEnabled ? collectRdnsGroupConfigs() : Collections.emptyList();
        final boolean spfEnabled = spfEnabledCheck.isSelected();
        final List<SpfGroupConfig> spfGroups = spfEnabled ? collectSpfGroupConfigs() : Collections.emptyList();
        final boolean spfSequential = spfSequentialCheck != null && spfSequentialCheck.isSelected();

        long totalIps = instancesData.stream()
                .filter(InstanceRowData::isSelected)
                .mapToLong(InstanceRowData::getIpCount)
                .sum();

        if (runInBackground) {
            executeInBackground(selectedInstanceIds, totalIps, rdnsGroups,
                    spfEnabled, spfGroups, spfSequential);
        } else {
            executeInForeground(selectedInstanceIds, rdnsGroups,
                    spfEnabled, spfGroups, spfSequential);
        }
    }

    /**
     * Execute IP renewal in background mode - close wizard immediately and track via OperationManager.
     * The operation appears in the docked Operation Center panel at the bottom of the main window.
     */
    private void executeInBackground(List<String> selectedInstanceIds, long totalIps,
                                     List<RdnsGroupConfig> rdnsGroups,
                                     boolean spfEnabled, List<SpfGroupConfig> spfGroups, boolean spfSequential) {

        // Configure timing and reset service control flags
        configureServiceTiming();
        renewalService.resetControlFlags();

        // Create Operation and register with OperationManager
        String name = "IP Renewal (" + totalIps + " IPs, " + selectedInstanceIds.size() + " instances)";
        Operation operation = new Operation(name, OperationType.IP_RENEWAL);
        operation.setStatus(OperationStatus.RUNNING);
        operation.setMessage("Starting IP renewal...");
        operation.setProgress(0);

        // Close wizard immediately
        closeWithSuccess();

        // Register operation and expand the Operation Center panel
        OperationManager.getInstance().addOperation(operation);
        OperationCenterPanel.expandPanel();

        ToastNotification.info("IP renewal running in background — see Operation Center", 5000,
                () -> OperationCenterPanel.expandPanel());

        // Build service-level RDNS and SPF group configs
        List<SecondaryIPRenewalService.RdnsGroupConfiguration> serviceRdnsGroups = buildRdnsGroupConfigs(rdnsGroups);
        List<SecondaryIPRenewalService.SpfGroupConfiguration> serviceSpfGroups =
                (spfEnabled && !spfGroups.isEmpty()) ? buildSpfGroupConfigs(spfGroups) : Collections.emptyList();

        // Start execution in background thread
        Thread bgThread = new Thread(() -> {
            try {
                operation.setMessage("Discovering secondary IPs...");

                List<SecondaryIPInfo> ipsToRenew = renewalService.discoverSecondaryIPs(selectedInstanceIds);
                int totalIpsCount = ipsToRenew.size();

                if (totalIpsCount == 0) {
                    operation.setProgress(100);
                    operation.setMessage("No secondary IPs found to renew");
                    operation.setStatus(OperationStatus.COMPLETED);
                    operation.setEndTime(java.time.LocalDateTime.now());
                    Platform.runLater(() -> ToastNotification.warning("No secondary IPs found to renew"));
                    return;
                }

                operation.setMessage("Found " + totalIpsCount + " IPs — starting renewal...");

                if (operation.isCancellationRequested()) {
                    handleOperationCancelled(operation);
                    return;
                }

                SecondaryIPRenewalService.ProgressCallback callback = (percentage, message) -> {
                    boolean statusOnly = message.startsWith("\r");
                    String displayMessage = statusOnly ? message.substring(1) : message;
                    operation.setProgress(percentage);
                    operation.setMessage(displayMessage);
                    if (!statusOnly) {
                        operation.addLog(displayMessage);
                    }
                    if (operation.isCancellationRequested()) {
                        renewalService.requestStop();
                    }
                };

                operation.addLog("Starting IP renewal for " + ipsToRenew.size() + " IPs...");
                SecondaryIPRenewalService.RenewalResult result = renewalService.renewSecondaryIPs(
                        ipsToRenew, serviceRdnsGroups, serviceSpfGroups, spfDmarcService, callback);

                if (operation.isCancellationRequested()) {
                    handleOperationCancelled(operation);
                    return;
                }

                // Log details and populate structured results for live viewing
                if (result.details != null) {
                    for (SecondaryIPRenewalService.IPRenewalDetail detail : result.details) {
                        if (!detail.success) {
                            operation.addError(detail.instanceName + " (" + detail.privateIp + "): " + detail.error);
                        }
                        // Add structured result for the Operation Center detail panel
                        var resultEntry = new OperationManager.ResultEntry(
                                detail.instanceName, detail.newPublicIp, detail.privateIp, detail.success);
                        if (detail.newRdns != null) {
                            resultEntry.setPtrHostname(detail.newRdns);
                            int dot = detail.newRdns.indexOf('.');
                            if (dot > 0) resultEntry.setPtrDomain(detail.newRdns.substring(dot + 1));
                        }
                        resultEntry.setSpfSubdomain(detail.spfSubdomain);
                        resultEntry.setSpfDomain(detail.spfDomain);
                        resultEntry.setPhase(detail.phase);
                        if (detail.error != null) resultEntry.setError(detail.error);

                        // Enrich from DNS Registry if this renewal didn't set PTR/SPF
                        // (shows previous config so user knows what WAS configured)
                        if (vaultService != null && vaultService.getCurrentVault() != null) {
                            var dnsRecords = vaultService.getCurrentVault().findDnsRecordsByServer(detail.instanceId);
                            for (var dr : dnsRecords) {
                                if (resultEntry.getPtrHostname() == null && dr.hasPtr()) {
                                    resultEntry.setPtrHostname("(prev) " + dr.getPtrHostname());
                                    resultEntry.setPtrDomain(dr.getPtrDomain());
                                }
                                if (resultEntry.getSpfSubdomain() == null && dr.hasSpf()) {
                                    resultEntry.setSpfSubdomain(dr.getSpfSubdomain());
                                    resultEntry.setSpfDomain(dr.getSpfDomain());
                                }
                                break;
                            }
                        }

                        operation.addResult(resultEntry);
                    }
                }

                // Save history
                saveRenewalHistory(result, selectedInstanceIds);

                // Register DNS records in persistent registry
                registerDnsRecords(result, rdnsGroups, spfGroups);
                syncUsedNames();

                // Complete or fail the operation
                String summary = "Renewed " + result.successCount + " IPs" +
                        (result.failedCount > 0 ? ", " + result.failedCount + " failed" : "");
                fireCompletionNotifications(result.success, summary);

                operation.setProgress(100);
                operation.setEndTime(java.time.LocalDateTime.now());
                if (result.success) {
                    operation.setStatus(OperationStatus.COMPLETED);
                    operation.setMessage(summary);
                    operation.addLog("Completed: " + summary);
                    Platform.runLater(() -> ToastNotification.success("IP renewal completed: " + summary));
                } else {
                    operation.setStatus(OperationStatus.FAILED);
                    operation.setMessage("Failed: " + result.message);
                    operation.addLog("Failed: " + result.message);
                    Platform.runLater(() -> ToastNotification.error("IP renewal failed: " + result.message));
                }

            } catch (Exception e) {
                if (operation.isCancellationRequested()) {
                    handleOperationCancelled(operation);
                    return;
                }
                log.error("Background IP Renewal failed", e);
                String bgFriendlyMsg = com.agency.mtacontrol.service.ErrorSuggestionEngine.friendly(e);
                operation.setEndTime(java.time.LocalDateTime.now());
                operation.setStatus(OperationStatus.FAILED);
                operation.setMessage("Error: " + bgFriendlyMsg);
                operation.addError(bgFriendlyMsg);
                operation.addLog("Error: " + bgFriendlyMsg);
                Platform.runLater(() -> ToastNotification.error("IP renewal error: " + bgFriendlyMsg));
            }
        });
        bgThread.setDaemon(true);
        bgThread.setName("ip-renewal-background");
        executionThread = bgThread;

        // Set cancel action so the Operation Center cancel button stops the service and interrupts the thread
        operation.setOnCancel(() -> {
            renewalService.requestStop();
            bgThread.interrupt();
        });

        bgThread.start();
    }

    private void handleOperationCancelled(Operation operation) {
        operation.setEndTime(java.time.LocalDateTime.now());
        operation.setStatus(OperationStatus.CANCELLED);
        operation.setMessage("Cancelled by user");
        Platform.runLater(() -> ToastNotification.warning("IP renewal cancelled"));
    }

    // ==================== Per-Instance Independent Operations ====================

    /**
     * Confirm and launch per-instance renewal (each instance gets its own Operation).
     */
    private void confirmPerInstanceRenewal() {
        List<InstanceRowData> selected = instancesData.stream()
                .filter(InstanceRowData::isSelected).collect(Collectors.toList());
        if (selected.isEmpty()) {
            ToastNotification.warning("No instances selected");
            return;
        }

        long totalIps = selected.stream().mapToLong(InstanceRowData::getIpCount).sum();

        String msg = String.format(
                "This will launch %d independent renewal operations (one per instance). " +
                "Total: %d IPs across %d instances.",
                selected.size(), totalIps, selected.size());

        boolean confirmed = DialogUtils.showConfirmation(
                "Confirm Per-Instance Renewal",
                "Renew IPs Independently?",
                msg,
                "Renew All", "Cancel", getStage());
        if (confirmed) {
            executePerInstanceRenewal(selected);
        }
    }

    /**
     * Confirm and launch per-instance IP release (with warning).
     */
    private void confirmPerInstanceRelease() {
        List<InstanceRowData> selected = instancesData.stream()
                .filter(InstanceRowData::isSelected).collect(Collectors.toList());
        if (selected.isEmpty()) {
            ToastNotification.warning("No instances selected");
            return;
        }

        long totalIps = selected.stream().mapToLong(InstanceRowData::getIpCount).sum();

        String msg = String.format(
                "This will RELEASE all %d Elastic IPs from %d instance(s). " +
                "The instances will lose public connectivity. This action cannot be undone.",
                totalIps, selected.size());

        boolean confirmed = DialogUtils.showDangerConfirmation(
                "Release Elastic IPs",
                "Release ALL Elastic IPs?",
                msg,
                "Release IPs", getStage());
        if (confirmed) {
            executePerInstanceRelease(selected);
        }
    }

    /**
     * Create a new SecondaryIPRenewalService instance configured with wizard timing settings.
     */
    private SecondaryIPRenewalService createPerInstanceService() {
        return new SecondaryIPRenewalService(clientFactory)
                .withMaxConcurrentOperations(concurrencySpinner.getValue())
                .withBatchDelaySeconds(batchDelaySpinner.getValue())
                .withReleaseWaitSeconds(releaseWaitSpinner.getValue())
                .withPropagationDelaySeconds(dnsPropagationSpinner.getValue())
                .withRetryAttempts(retryAttemptsSpinner.getValue())
                .withRetryDelaySeconds(retryDelaySpinner.getValue());
    }

    /**
     * Launch independent renewal operations for each selected instance.
     * Each instance gets its own service and Operation.
     */
    private void executePerInstanceRenewal(List<InstanceRowData> selectedInstances) {
        autoSaveAllSpfGroups();
        autoSaveAllRdnsGroups();

        // Capture RDNS group configuration from wizard
        final boolean rdnsEnabled = rdnsEnabledCheck.isSelected();
        final List<RdnsGroupConfig> rdnsGroups = rdnsEnabled ? collectRdnsGroupConfigs() : Collections.emptyList();
        final List<SecondaryIPRenewalService.RdnsGroupConfiguration> serviceRdnsGroups = buildRdnsGroupConfigs(rdnsGroups);
        final boolean spfEnabled = spfEnabledCheck.isSelected();
        final List<SpfGroupConfig> spfGroups = spfEnabled ? collectSpfGroupConfigs() : Collections.emptyList();

        // Close wizard and expand Operation Center
        closeWithSuccess();
        OperationCenterPanel.expandPanel();

        List<Operation> instanceOperations = new ArrayList<>();
        List<Thread> threads = new ArrayList<>();

        for (InstanceRowData instance : selectedInstances) {
            String instanceId = instance.getInstanceId();
            String instanceName = instance.getInstanceName();
            int ipCount = instance.getIpCount();

            // Each instance gets its own service (isolated stopRequested flag)
            SecondaryIPRenewalService service = createPerInstanceService();

            String opName = "Renew — " + instanceName + " (" + ipCount + " IPs)";
            Operation operation = new Operation(opName, OperationType.IP_RENEWAL);
            operation.setStatus(OperationStatus.RUNNING);
            operation.setMessage("Starting...");
            operation.setProgress(0);
            OperationManager.getInstance().addOperation(operation);
            instanceOperations.add(operation);

            Thread thread = new Thread(() -> {
                try {
                    operation.setMessage("Discovering secondary IPs...");
                    List<SecondaryIPInfo> ips = service.discoverSecondaryIPs(List.of(instanceId));

                    if (ips.isEmpty()) {
                        operation.setProgress(100);
                        operation.setMessage("No secondary IPs found");
                        operation.setStatus(OperationStatus.COMPLETED);
                        operation.setEndTime(java.time.LocalDateTime.now());
                        return;
                    }

                    if (operation.isCancellationRequested()) {
                        handleOperationCancelled(operation);
                        return;
                    }

                    operation.setMessage("Found " + ips.size() + " IPs — renewing...");
                    operation.addLog("Found " + ips.size() + " IPs to renew");

                    // Filter RDNS groups to those containing this instance
                    List<SecondaryIPRenewalService.RdnsGroupConfiguration> instanceGroups = serviceRdnsGroups.stream()
                            .filter(g -> g.instanceIds.contains(instanceId))
                            .collect(Collectors.toList());

                    ProgressCallback callback = (percentage, message) -> {
                        boolean statusOnly = message.startsWith("\r");
                        String msg = statusOnly ? message.substring(1) : message;
                        operation.setProgress(percentage);
                        operation.setMessage(msg);

                        // Log non-status-only messages
                        if (!statusOnly) {
                            operation.addLog(msg);
                        }

                        if (operation.isCancellationRequested()) {
                            service.requestStop();
                        }
                    };

                    // Per-instance mode: don't pass SPF groups here (SPF coordinator handles it
                    // after all instances complete, to avoid A record overwrites between instances)
                    RenewalResult result = service.renewSecondaryIPs(ips, instanceGroups, callback);

                    if (operation.isCancellationRequested()) {
                        handleOperationCancelled(operation);
                        return;
                    }

                    if (result.details != null) {
                        for (IPRenewalDetail detail : result.details) {
                            if (!detail.success) {
                                operation.addError(detail.privateIp + ": " + detail.error);
                            }
                        }
                    }

                    saveRenewalHistory(result, List.of(instanceId));
                    registerDnsRecords(result, rdnsGroups, spfGroups);
                    syncUsedNames();

                    operation.setProgress(100);
                    operation.setEndTime(java.time.LocalDateTime.now());
                    if (result.success) {
                        String summary = "Renewed " + result.successCount + "/" + result.totalIps + " IPs";
                        operation.setStatus(OperationStatus.COMPLETED);
                        operation.setMessage(summary);
                        operation.addLog("Completed: " + summary);
                    } else {
                        operation.setStatus(OperationStatus.FAILED);
                        operation.setMessage(result.message);
                        operation.addLog("Failed: " + result.message);
                    }

                } catch (Exception e) {
                    if (operation.isCancellationRequested()) {
                        handleOperationCancelled(operation);
                        return;
                    }
                    log.error("Per-instance renewal failed for {}", instanceName, e);
                    String perInstFriendlyMsg = com.agency.mtacontrol.service.ErrorSuggestionEngine.friendly(e);
                    operation.setEndTime(java.time.LocalDateTime.now());
                    operation.setStatus(OperationStatus.FAILED);
                    operation.setMessage("Error: " + perInstFriendlyMsg);
                    operation.addError(perInstFriendlyMsg);
                    operation.addLog("Error: " + perInstFriendlyMsg);
                }
            });
            thread.setDaemon(true);
            thread.setName("renew-" + instanceId);

            operation.setOnCancel(() -> {
                service.requestStop();
                thread.interrupt();
            });

            threads.add(thread);
        }

        // Start all instance threads
        threads.forEach(Thread::start);

        // SPF/DMARC coordinator: wait for all operations to finish, then run SPF/DMARC
        if (spfEnabled && !spfGroups.isEmpty()) {
            Operation spfOp = new Operation("SPF/DMARC Configuration", OperationType.SPF_DMARC);
            spfOp.setStatus(OperationStatus.PENDING);
            spfOp.setMessage("Waiting for all renewals to complete...");
            spfOp.setProgress(0);
            OperationManager.getInstance().addOperation(spfOp);

            Thread spfThread = new Thread(() -> {
                try {
                    // Wait for all instance operations to finish
                    for (Thread t : threads) {
                        t.join();
                    }

                    if (spfOp.isCancellationRequested()) {
                        handleOperationCancelled(spfOp);
                        return;
                    }

                    // Collect combined results
                    boolean anySuccess = instanceOperations.stream()
                            .anyMatch(op -> op.getStatus() == OperationStatus.COMPLETED);

                    if (!anySuccess) {
                        spfOp.setEndTime(java.time.LocalDateTime.now());
                        spfOp.setStatus(OperationStatus.CANCELLED);
                        spfOp.setMessage("Skipped — no successful renewals");
                        return;
                    }

                    spfOp.setStatus(OperationStatus.RUNNING);
                    spfOp.setMessage("Configuring SPF/DMARC records...");
                    spfOp.setProgress(10);

                    // Build a combined result from all instance discoveries
                    // (SPF/DMARC needs the new IPs from renewal results)
                    // Re-discover IPs to get current state after renewal
                    SecondaryIPRenewalService discoveryService = new SecondaryIPRenewalService(clientFactory);
                    List<String> successfulInstanceIds = new ArrayList<>();
                    for (int i = 0; i < selectedInstances.size(); i++) {
                        if (instanceOperations.get(i).getStatus() == OperationStatus.COMPLETED) {
                            successfulInstanceIds.add(selectedInstances.get(i).getInstanceId());
                        }
                    }

                    List<SecondaryIPInfo> currentIps = discoveryService.discoverSecondaryIPs(successfulInstanceIds);
                    RenewalResult combinedResult = new RenewalResult();
                    combinedResult.totalIps = currentIps.size();
                    combinedResult.successCount = currentIps.size();
                    combinedResult.success = true;
                    combinedResult.details = new ArrayList<>();
                    for (SecondaryIPInfo ip : currentIps) {
                        IPRenewalDetail detail = new IPRenewalDetail();
                        detail.instanceId = ip.instanceId;
                        detail.instanceName = ip.instanceName;
                        detail.privateIp = ip.privateIp;
                        detail.newPublicIp = ip.publicIp;
                        detail.success = true;
                        combinedResult.details.add(detail);
                    }

                    executeSpfDmarcPhase(spfGroups, combinedResult, msg -> {
                        spfOp.setMessage(msg);
                        spfOp.setProgress(50);
                    });

                    spfOp.setProgress(100);
                    spfOp.setEndTime(java.time.LocalDateTime.now());
                    spfOp.setStatus(OperationStatus.COMPLETED);
                    spfOp.setMessage("SPF/DMARC configuration completed");
                    Platform.runLater(() -> ToastNotification.success("SPF/DMARC configuration completed"));

                } catch (Exception e) {
                    if (spfOp.isCancellationRequested()) {
                        handleOperationCancelled(spfOp);
                        return;
                    }
                    log.error("SPF/DMARC coordinator failed", e);
                    spfOp.setEndTime(java.time.LocalDateTime.now());
                    spfOp.setStatus(OperationStatus.FAILED);
                    spfOp.setMessage("Error: " + e.getMessage());
                    spfOp.addError(e.getMessage());
                }
            });
            spfThread.setDaemon(true);
            spfThread.setName("spf-dmarc-coordinator");
            spfOp.setOnCancel(spfThread::interrupt);
            spfThread.start();
        }

        int count = selectedInstances.size();
        ToastNotification.info(count + " renewal operation" + (count > 1 ? "s" : "") +
                " running — see Operation Center", 5000, () -> OperationCenterPanel.expandPanel());
    }

    /**
     * Launch independent release operations for each selected instance.
     */
    private void executePerInstanceRelease(List<InstanceRowData> selectedInstances) {
        // Close wizard and expand Operation Center
        closeWithSuccess();
        OperationCenterPanel.expandPanel();

        // RDNS config not needed for release (PTR removal uses IP-based lookup)

        for (InstanceRowData instance : selectedInstances) {
            String instanceId = instance.getInstanceId();
            String instanceName = instance.getInstanceName();
            int ipCount = instance.getIpCount();

            SecondaryIPRenewalService service = createPerInstanceService();

            String opName = "Release IPs — " + instanceName + " (" + ipCount + " IPs)";
            Operation operation = new Operation(opName, OperationType.IP_RELEASE);
            operation.setStatus(OperationStatus.RUNNING);
            operation.setMessage("Starting...");
            operation.setProgress(0);
            OperationManager.getInstance().addOperation(operation);

            Thread thread = new Thread(() -> {
                try {
                    operation.setMessage("Discovering secondary IPs...");
                    List<SecondaryIPInfo> ips = service.discoverSecondaryIPs(List.of(instanceId));

                    if (ips.isEmpty()) {
                        operation.setProgress(100);
                        operation.setMessage("No secondary IPs found");
                        operation.setStatus(OperationStatus.COMPLETED);
                        operation.setEndTime(java.time.LocalDateTime.now());
                        return;
                    }

                    if (operation.isCancellationRequested()) {
                        handleOperationCancelled(operation);
                        return;
                    }

                    operation.setMessage("Found " + ips.size() + " IPs — releasing...");
                    operation.addLog("Found " + ips.size() + " IPs to release");

                    ProgressCallback callback = (percentage, message) -> {
                        boolean statusOnly = message.startsWith("\r");
                        String msg = statusOnly ? message.substring(1) : message;
                        operation.setProgress(percentage);
                        operation.setMessage(msg);

                        // Log non-status-only messages
                        if (!statusOnly) {
                            operation.addLog(msg);
                        }

                        if (operation.isCancellationRequested()) {
                            service.requestStop();
                        }
                    };

                    RenewalResult result = service.releaseSecondaryIPs(ips, null, callback);

                    if (operation.isCancellationRequested()) {
                        handleOperationCancelled(operation);
                        return;
                    }

                    if (result.details != null) {
                        for (IPRenewalDetail detail : result.details) {
                            if (!detail.success) {
                                operation.addError(detail.privateIp + ": " + detail.error);
                            }
                        }
                    }

                    operation.setProgress(100);
                    operation.setEndTime(java.time.LocalDateTime.now());
                    if (result.success) {
                        String summary = "Released " + result.successCount + "/" + result.totalIps + " IPs";
                        operation.setStatus(OperationStatus.COMPLETED);
                        operation.setMessage(summary);
                        operation.addLog("Completed: " + summary);
                    } else {
                        operation.setStatus(OperationStatus.FAILED);
                        operation.setMessage(result.message);
                        operation.addLog("Failed: " + result.message);
                    }

                } catch (Exception e) {
                    if (operation.isCancellationRequested()) {
                        handleOperationCancelled(operation);
                        return;
                    }
                    log.error("Per-instance release failed for {}", instanceName, e);
                    operation.setEndTime(java.time.LocalDateTime.now());
                    operation.setStatus(OperationStatus.FAILED);
                    operation.setMessage("Error: " + e.getMessage());
                    operation.addError(e.getMessage());
                }
            });
            thread.setDaemon(true);
            thread.setName("release-" + instanceId);

            operation.setOnCancel(() -> {
                service.requestStop();
                thread.interrupt();
            });

            thread.start();
        }

        int count = selectedInstances.size();
        ToastNotification.info(count + " release operation" + (count > 1 ? "s" : "") +
                " running — see Operation Center", 5000, () -> OperationCenterPanel.expandPanel());
    }

    /**
     * Execute IP renewal in foreground mode - show progress in wizard.
     */
    private void executeInForeground(List<String> selectedInstanceIds,
                                     List<RdnsGroupConfig> rdnsGroups,
                                     boolean spfEnabled, List<SpfGroupConfig> spfGroups, boolean spfSequential) {

        isRunning = true;
        stopRequested = false;
        isPaused = false;
        currentOperation = null;

        // Configure timing and reset service control flags
        configureServiceTiming();
        renewalService.resetControlFlags();

        // Switch to execution state UI
        setNodeVisible(reviewContent, false);
        setNodeVisible(operationPreviewSection, false);
        setNodeVisible(warningBanner, false);

        // Toolbar: hide ALL in-content buttons, move runtime buttons to pinned step toolbar
        setNodeVisible(previewBtn, false);
        setNodeVisible(startExecutionBtn, false);
        setNodeVisible(runInBackgroundBtn, false);
        setNodeVisible(renewPerInstanceBtn, false);
        setNodeVisible(releaseIpsBtn, false);
        setNodeVisible(pauseResumeBtn, false);
        setNodeVisible(stopExecutionBtn, false);
        setNodeVisible(moveToBackgroundBtn, false);
        setNodeVisible(closeWizardBtn, false);
        setNodeVisible(retryFailedBtn, false);
        setNodeVisible(exportResultsBtn, false);

        // Move runtime controls to the PINNED step toolbar (always visible above footer)
        setStepToolbar(pauseResumeBtn, stopExecutionBtn, moveToBackgroundBtn);
        pauseResumeBtn.setVisible(true); pauseResumeBtn.setManaged(true);
        stopExecutionBtn.setVisible(true); stopExecutionBtn.setManaged(true);
        moveToBackgroundBtn.setVisible(true); moveToBackgroundBtn.setManaged(true);

        // Disable Back during execution
        backBtn.setDisable(true);
        cancelBtn.setDisable(false);

        // Show execution panel and status banner
        executionPanel.reset();
        executionPanel.show();
        setNodeVisible(estimatedTimeSection, false);
        setStatusBanner("Execution in progress...", "#DEEBFF", COLOR_PRIMARY, FontAwesomeSolid.SPINNER);

        // Build per-instance progress tracker
        instanceStatusLabels.clear();
        if (instanceProgressPanel == null) {
            instanceProgressPanel = new FlowPane(6, 6);
            instanceProgressPanel.setPadding(new Insets(8));
            instanceProgressPanel.setStyle("-fx-background-color: " + AppTheme.bgSecondary() + "; -fx-background-radius: 6;");
        }
        instanceProgressPanel.getChildren().clear();
        for (InstanceRowData inst : instancesData) {
            if (inst.isSelected()) {
                Label chip = new Label(inst.getInstanceName());
                chip.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-text-fill: " + AppTheme.textSecondary() +
                    "; -fx-padding: 3 8; -fx-background-radius: 10; -fx-font-size: 10px; -fx-border-color: " +
                    AppTheme.border() + "; -fx-border-radius: 10;");
                chip.setTooltip(new Tooltip(inst.getInstanceName() + " — Pending"));
                instanceStatusLabels.put(inst.getInstanceName(), chip);
                instanceProgressPanel.getChildren().add(chip);
            }
        }
        // Insert the instance tracker above the execution panel
        VBox stepContent = (VBox) executionPanel.getParent();
        if (stepContent != null && !stepContent.getChildren().contains(instanceProgressPanel)) {
            int execIdx = stepContent.getChildren().indexOf(executionPanel);
            if (execIdx >= 0) {
                stepContent.getChildren().add(execIdx, instanceProgressPanel);
            }
        }
        instanceProgressPanel.setVisible(true);
        instanceProgressPanel.setManaged(true);

        // Initialize resilience controller
        resilienceController = new ResilientOperationController<>("IP Renewal");
        resilienceController.setStatusCallback(msg -> Platform.runLater(() -> executionPanel.logInfo(msg)));
        if (executionPanel.getNetworkBanner() != null) {
            executionPanel.getNetworkBanner().bindToController(resilienceController);
            executionPanel.getNetworkBanner().showConnected();
        }
        resilienceController.addEventHandler(event -> Platform.runLater(() -> {
            if (event == ResilientOperationController.ExecutionEvent.NETWORK_DOWN
                    || event == ResilientOperationController.ExecutionEvent.PAUSED) {
                isPaused = true;
                pauseResumeBtn.setText("Resume");
                ((FontIcon) pauseResumeBtn.getGraphic()).setIconCode(FontAwesomeSolid.PLAY);
            } else if (event == ResilientOperationController.ExecutionEvent.NETWORK_RESTORED
                    || event == ResilientOperationController.ExecutionEvent.RESUMED) {
                isPaused = false;
                pauseResumeBtn.setText("Pause");
                ((FontIcon) pauseResumeBtn.getGraphic()).setIconCode(FontAwesomeSolid.PAUSE);
            }
        }));
        resilienceController.start();

        executionPanel.startTimer();
        startLiveResultsRefresh();

        // Run in worker thread
        executionThread = new Thread(() -> {
            try {
                executionPanel.logPhase("IP Renewal");
                executionPanel.logInfo("Starting IP Renewal for " + selectedInstanceIds.size() + " instances...");

                if (stopRequested) { handleStopDuringExecution(); return; }

                List<SecondaryIPInfo> ipsToRenew = renewalService.discoverSecondaryIPs(selectedInstanceIds);
                int totalIps = ipsToRenew.size();
                executionPanel.logInfo("Found " + totalIps + " secondary IPs to renew.");
                Platform.runLater(() -> executionPanel.setTotal(totalIps));

                if (totalIps == 0) {
                    executionPanel.logWarning("No secondary IPs found to renew.");
                    Platform.runLater(() -> {
                        isRunning = false;
                        executionPanel.stopTimer();
                        showCompletionControls(false, "No IPs found");
                        ToastNotification.warning("No secondary IPs found to renew");
                    });
                    return;
                }

                if (stopRequested) { handleStopDuringExecution(); return; }

                List<SecondaryIPRenewalService.RdnsGroupConfiguration> serviceRdnsGroups = buildRdnsGroupConfigs(rdnsGroups);
                List<SecondaryIPRenewalService.SpfGroupConfiguration> serviceSpfGroups =
                        (spfEnabled && !spfGroups.isEmpty()) ? buildSpfGroupConfigs(spfGroups) : Collections.emptyList();

                SecondaryIPRenewalService.ProgressCallback callback = (percentage, message) -> {
                    // Messages prefixed with \r are status-bar-only updates (countdown ticks)
                    boolean statusOnly = message.startsWith("\r");
                    String displayMessage = statusOnly ? message.substring(1) : message;

                    // Auto-detect phase transitions from message content
                    detectAndUpdatePhase(displayMessage);

                    // Update per-instance chips during live execution
                    if (!statusOnly && !instanceStatusLabels.isEmpty()) {
                        updateInstanceChipFromMessage(displayMessage);
                    }

                    // Parse live results from log messages (Allocated, Associated, PTR set)
                    if (!statusOnly) {
                        parseLiveResultFromMessage(displayMessage);
                        appendLog(displayMessage);
                    }

                    // Also update the Operation if execution was moved to background
                    if (currentOperation != null) {
                        currentOperation.setProgress(percentage);
                        currentOperation.setMessage(displayMessage);
                        if (!statusOnly) {
                            currentOperation.addLog(displayMessage);
                        }
                        if (currentOperation.isCancellationRequested()) {
                            renewalService.requestStop();
                        }
                    }
                };

                SecondaryIPRenewalService.RenewalResult result = renewalService.renewSecondaryIPs(
                        ipsToRenew, serviceRdnsGroups, serviceSpfGroups, spfDmarcService, callback);

                // Store result for export/retry
                lastResult = result;
                lastIpsToRenew = ipsToRenew;
                lastFailedIps = new ArrayList<>();
                if (result.details != null) {
                    Set<String> failedPrivateIps = result.details.stream()
                            .filter(d -> !d.success)
                            .map(d -> d.privateIp)
                            .collect(Collectors.toSet());
                    lastFailedIps = ipsToRenew.stream()
                            .filter(ip -> failedPrivateIps.contains(ip.privateIp))
                            .collect(Collectors.toList());
                }

                boolean executionSucceeded = false;
                if (result.success) {
                    executionPanel.logSuccess("IP Renewal completed successfully!");
                    executionPanel.logSuccess("Renewed: " + result.successCount + " IPs");
                    if (result.failedCount > 0) {
                        executionPanel.logWarning("Failed: " + result.failedCount + " IPs");
                    }
                    executionPanel.completeAllPhases();
                    executionSucceeded = true;
                } else {
                    executionPanel.logError("IP Renewal completed with errors.");
                    executionPanel.logError(result.message);
                }

                // Update stats
                Platform.runLater(() -> {
                    executionPanel.setSuccess(result.successCount);
                    executionPanel.setFailed(result.failedCount);
                });

                if (result.details != null && !result.details.isEmpty()) {
                    executionPanel.logPhase("Details");

                    // Populate live results table
                    Platform.runLater(() -> populateLiveResultsFromDetails(result.details));

                    // Aggregate per-instance success/failure counts for progress chips
                    Map<String, int[]> instanceCounts = new LinkedHashMap<>(); // [success, failed]
                    for (SecondaryIPRenewalService.IPRenewalDetail detail : result.details) {
                        instanceCounts.computeIfAbsent(detail.instanceName, k -> new int[]{0, 0});
                        if (detail.success) {
                            instanceCounts.get(detail.instanceName)[0]++;
                            executionPanel.logSuccess("OK: " + detail.instanceName + " (" + detail.privateIp + "): " +
                                    (detail.oldPublicIp != null ? detail.oldPublicIp : "none") + " -> " + detail.newPublicIp);
                        } else {
                            instanceCounts.get(detail.instanceName)[1]++;
                            String errMsg = detail.error != null ? detail.error : "Unknown error (phase: " + detail.phase + ")";
                            executionPanel.logError("ERR: " + detail.instanceName + " (" + detail.privateIp + "): " + errMsg, detail.instanceName);
                        }
                    }

                    // Update per-instance progress chips with final status
                    Platform.runLater(() -> {
                        for (Map.Entry<String, int[]> entry : instanceCounts.entrySet()) {
                            Label chip = instanceStatusLabels.get(entry.getKey());
                            if (chip == null) continue;
                            int ok = entry.getValue()[0];
                            int fail = entry.getValue()[1];
                            if (fail == 0) {
                                chip.setText(entry.getKey() + " \u2714 " + ok);
                                chip.setStyle("-fx-background-color: " + AppTheme.SUCCESS + "22; -fx-text-fill: " + AppTheme.SUCCESS +
                                    "; -fx-padding: 3 8; -fx-background-radius: 10; -fx-font-size: 10px; -fx-font-weight: 600;" +
                                    " -fx-border-color: " + AppTheme.SUCCESS + "44; -fx-border-radius: 10;");
                                chip.setTooltip(new Tooltip(entry.getKey() + " — " + ok + " IPs renewed successfully"));
                            } else if (ok == 0) {
                                chip.setText(entry.getKey() + " \u2718 " + fail);
                                chip.setStyle("-fx-background-color: " + AppTheme.DANGER + "22; -fx-text-fill: " + AppTheme.DANGER +
                                    "; -fx-padding: 3 8; -fx-background-radius: 10; -fx-font-size: 10px; -fx-font-weight: 600;" +
                                    " -fx-border-color: " + AppTheme.DANGER + "44; -fx-border-radius: 10;");
                                chip.setTooltip(new Tooltip(entry.getKey() + " — " + fail + " IPs failed"));
                            } else {
                                chip.setText(entry.getKey() + " " + ok + "/" + (ok + fail));
                                chip.setStyle("-fx-background-color: " + AppTheme.WARNING + "22; -fx-text-fill: " + AppTheme.WARNING +
                                    "; -fx-padding: 3 8; -fx-background-radius: 10; -fx-font-size: 10px; -fx-font-weight: 600;" +
                                    " -fx-border-color: " + AppTheme.WARNING + "44; -fx-border-radius: 10;");
                                chip.setTooltip(new Tooltip(entry.getKey() + " — " + ok + " ok, " + fail + " failed"));
                            }
                        }
                    });
                }

                // Save history (#6)
                saveRenewalHistory(result, selectedInstanceIds);

                // Register DNS records in persistent registry
                registerDnsRecords(result, rdnsGroups, spfGroups);

                // Sync used names to vault
                syncUsedNames();

                // Update the Operation if execution was moved to background
                if (currentOperation != null) {
                    currentOperation.setProgress(100);
                    currentOperation.setEndTime(java.time.LocalDateTime.now());
                    if (result.success) {
                        String opSummary = "Renewed " + result.successCount + " IPs" +
                                (result.failedCount > 0 ? ", " + result.failedCount + " failed" : "");
                        currentOperation.setStatus(OperationStatus.COMPLETED);
                        currentOperation.setMessage(opSummary);
                    } else {
                        currentOperation.setStatus(OperationStatus.FAILED);
                        currentOperation.setMessage("Failed: " + result.message);
                        currentOperation.addError(result.message);
                    }
                    if (result.details != null) {
                        for (SecondaryIPRenewalService.IPRenewalDetail detail : result.details) {
                            if (!detail.success) {
                                currentOperation.addError(detail.instanceName + ": " + detail.error);
                            }
                            // Add structured result for Operation Center live viewing
                            var re = new OperationManager.ResultEntry(
                                    detail.instanceName, detail.newPublicIp, detail.privateIp, detail.success);
                            if (detail.newRdns != null) {
                                re.setPtrHostname(detail.newRdns);
                                int dot = detail.newRdns.indexOf('.');
                                if (dot > 0) re.setPtrDomain(detail.newRdns.substring(dot + 1));
                            }
                            re.setSpfSubdomain(detail.spfSubdomain);
                            re.setSpfDomain(detail.spfDomain);
                            re.setPhase(detail.phase);
                            if (detail.error != null) re.setError(detail.error);

                            // Enrich from DNS Registry if PTR/SPF weren't set in this renewal
                            if (vaultService != null && vaultService.getCurrentVault() != null) {
                                var dnsRecs = vaultService.getCurrentVault().findDnsRecordsByServer(detail.instanceId);
                                for (var dr : dnsRecs) {
                                    if (re.getPtrHostname() == null && dr.hasPtr()) {
                                        re.setPtrHostname("(prev) " + dr.getPtrHostname());
                                        re.setPtrDomain(dr.getPtrDomain());
                                    }
                                    if (re.getSpfSubdomain() == null && dr.hasSpf()) {
                                        re.setSpfSubdomain(dr.getSpfSubdomain());
                                        re.setSpfDomain(dr.getSpfDomain());
                                    }
                                    break;
                                }
                            }

                            currentOperation.addResult(re);
                        }
                    }
                }

                final boolean success = executionSucceeded;
                final String summary = success
                        ? "Renewed " + result.successCount + " IPs" + (result.failedCount > 0 ? ", " + result.failedCount + " failed" : "")
                        : result.message;
                Platform.runLater(() -> {
                    isRunning = false;
                    executionPanel.stopTimer();
                    showCompletionControls(success, summary);
                    fireCompletionNotifications(success, summary);
                    if (success) {
                        ToastNotification.success("IP renewal completed: " + summary);
                    } else {
                        ToastNotification.error("IP renewal finished with errors: " + summary);
                    }
                });

            } catch (Exception e) {
                // Check if this was a stop/interrupt request
                if (stopRequested || Thread.currentThread().isInterrupted()) {
                    executionPanel.logWarning("Execution was interrupted.");
                    Platform.runLater(() -> handleStopDuringExecution());
                    return;
                }
                executionPanel.logError("Error: " + com.agency.mtacontrol.service.ErrorSuggestionEngine.friendly(e));
                log.error("IP Renewal failed", e);

                String friendlyMsg = com.agency.mtacontrol.service.ErrorSuggestionEngine.friendly(e);
                if (currentOperation != null) {
                    currentOperation.setProgress(100);
                    currentOperation.setEndTime(java.time.LocalDateTime.now());
                    currentOperation.setStatus(OperationStatus.FAILED);
                    currentOperation.setMessage("Error: " + friendlyMsg);
                    currentOperation.addError(friendlyMsg);
                }

                Platform.runLater(() -> {
                    isRunning = false;
                    executionPanel.stopTimer();
                    showCompletionControls(false, friendlyMsg);
                    ToastNotification.error("IP renewal failed: " + friendlyMsg);
                });
            }
        });
        executionThread.setDaemon(true);
        executionThread.setName("ip-renewal-execution");
        executionThread.start();
    }

    /**
     * Handle stop during execution - update UI.
     */
    private void handleStopDuringExecution() {
        isRunning = false;
        isPaused = false;
        executionPanel.stopTimer();

        // Restore review sections
        setNodeVisible(reviewContent, true);
        setNodeVisible(operationPreviewSection, true);
        setNodeVisible(warningBanner, true);

        // Move restart/close controls to pinned step toolbar
        closeWizardBtn.setText("Close");
        closeWizardBtn.setVisible(true); closeWizardBtn.setManaged(true);
        startExecutionBtn.setVisible(true); startExecutionBtn.setManaged(true);
        previewBtn.setVisible(true); previewBtn.setManaged(true);
        setStepToolbar(previewBtn, startExecutionBtn, closeWizardBtn);

        setStatusBanner("Execution interrupted", "#FFFAE6", COLOR_WARNING, FontAwesomeSolid.HAND_PAPER);
        backBtn.setDisable(false);
    }

    /**
     * Show completion controls after execution finishes.
     */
    private void showCompletionControls(boolean success, String summary) {
        if (resilienceController != null) {
            resilienceController.dispose();
        }
        stopLiveResultsRefresh();

        // Set status banner
        if (success) {
            closeWizardBtn.setText("Done");
            closeWizardBtn.setStyle("-fx-background-color: " + COLOR_SUCCESS + "; -fx-text-fill: white; " +
                    "-fx-font-size: " + (int)AppTheme.FONT_MD + "px; -fx-font-weight: 600; -fx-padding: 8 18; " +
                    "-fx-background-radius: 6; -fx-cursor: hand;");
            setStatusBanner("Execution completed successfully - " + summary,
                    "#E3FCEF", COLOR_SUCCESS, FontAwesomeSolid.CHECK_CIRCLE);
        } else {
            closeWizardBtn.setText("Close");
            closeWizardBtn.setStyle("-fx-background-color: " + COLOR_WARNING + "; -fx-text-fill: white; " +
                    "-fx-font-size: " + (int)AppTheme.FONT_MD + "px; -fx-font-weight: 600; -fx-padding: 8 18; " +
                    "-fx-background-radius: 6; -fx-cursor: hand;");
            setStatusBanner("Completed with errors - " + summary,
                    "#FFEBE6", COLOR_DANGER, FontAwesomeSolid.EXCLAMATION_TRIANGLE);
        }

        // Build completion toolbar buttons
        java.util.List<javafx.scene.Node> toolbarItems = new java.util.ArrayList<>();

        // Retry button (if failures)
        if (lastFailedIps != null && !lastFailedIps.isEmpty()) {
            retryFailedBtn.setText("Retry " + lastFailedIps.size() + " Failed");
            retryFailedBtn.setVisible(true); retryFailedBtn.setManaged(true);
            toolbarItems.add(retryFailedBtn);
        }

        // Export button (if results)
        if (lastResult != null) {
            exportResultsBtn.setVisible(true); exportResultsBtn.setManaged(true);
            toolbarItems.add(exportResultsBtn);
        }

        // Close/Done button
        closeWizardBtn.setVisible(true); closeWizardBtn.setManaged(true);
        toolbarItems.add(closeWizardBtn);

        // Move to pinned step toolbar
        setStepToolbar(toolbarItems.toArray(new javafx.scene.Node[0]));

        backBtn.setDisable(false);
        cancelBtn.setDisable(false);
    }

    /**
     * Configure service timing parameters from UI spinners.
     * Fixes #3: Wizard timing settings were previously ignored.
     */
    private void configureServiceTiming() {
        renewalService
                .withMaxConcurrentOperations(concurrencySpinner.getValue())
                .withBatchDelaySeconds(batchDelaySpinner.getValue())
                .withReleaseWaitSeconds(releaseWaitSpinner.getValue())
                .withPropagationDelaySeconds(dnsPropagationSpinner.getValue())
                .withRetryAttempts(retryAttemptsSpinner.getValue())
                .withRetryDelaySeconds(retryDelaySpinner.getValue());
    }

    /**
     * Execute a dry-run preview - discover IPs and show what would happen (#1).
     */
    private void executeDryRun() {
        if (isRunning) return;

        isRunning = true;
        stopRequested = false;

        // Show execution panel for dry-run output
        executionPanel.reset();
        executionPanel.show();
        executionPanel.logInfo("Running dry-run preview...");
        previewBtn.setDisable(true);
        startExecutionBtn.setDisable(true);

        new Thread(() -> {
            try {
                List<String> selectedInstanceIds = instancesData.stream()
                        .filter(InstanceRowData::isSelected)
                        .map(InstanceRowData::getInstanceId)
                        .collect(Collectors.toList());

                appendLog("=== DRY-RUN PREVIEW ===\n\n");
                appendLog("Discovering secondary IPs for " + selectedInstanceIds.size() + " instance(s)...\n\n");

                List<SecondaryIPInfo> ipsToRenew = renewalService.discoverSecondaryIPs(selectedInstanceIds);
                appendLog("Found " + ipsToRenew.size() + " secondary IPs.\n\n");

                if (ipsToRenew.isEmpty()) {
                    appendLog("No secondary IPs to renew.\n");
                } else {
                    // Group by instance
                    Map<String, List<SecondaryIPInfo>> byInstance = ipsToRenew.stream()
                            .collect(Collectors.groupingBy(ip -> ip.instanceName, LinkedHashMap::new, Collectors.toList()));

                    for (Map.Entry<String, List<SecondaryIPInfo>> entry : byInstance.entrySet()) {
                        appendLog("Instance: " + entry.getKey() + "\n");
                        for (SecondaryIPInfo ip : entry.getValue()) {
                            String publicInfo = ip.hasPublicIp ? ip.publicIp : "(no public IP)";
                            String rdnsInfo = ip.hasRdns ? " [RDNS: " + ip.currentRdns + "]" : "";
                            appendLog("  - Private: " + ip.privateIp + " | Public: " + publicInfo + rdnsInfo + " -> WILL BE RELEASED\n");
                        }
                        appendLog("\n");
                    }

                    // RDNS preview (per-group)
                    if (rdnsEnabledCheck.isSelected() && !rdnsGroupPanels.isEmpty()) {
                        appendLog("--- RDNS Preview ---\n");
                        for (RdnsGroupPanel panel : rdnsGroupPanels) {
                            String pattern = panel.getHostnamePattern();
                            String domain;
                            if (panel.isCreateNewDomain()) {
                                domain = panel.getNewDomainName() + ".dedyn.io";
                            } else {
                                domain = panel.getDnsDomain();
                            }
                            if (domain == null || domain.isEmpty()) domain = "example.dedyn.io";
                            appendLog("  Group: " + panel.getGroupName() + "\n");
                            appendLog("  Domain: " + domain + " | Provider: " + panel.getDnsProvider() + "\n");
                            appendLog("  Pattern: " + pattern + " | Start Index: " + panel.getStartIndex() + "\n");
                            appendLog("  Instances: " + panel.getSelectedInstanceIds().size() + "\n");

                            int idx = panel.getStartIndex();
                            Set<String> groupInstanceIds = new HashSet<>(panel.getSelectedInstanceIds());
                            for (SecondaryIPInfo ip : ipsToRenew) {
                                if (groupInstanceIds.contains(ip.instanceId)) {
                                    String hostname = pattern
                                            .replace("{ip_last}", ip.privateIp.substring(ip.privateIp.lastIndexOf('.') + 1))
                                            .replace("{index}", String.valueOf(idx++))
                                            .replace("{random}", "randomword");
                                    appendLog("    " + ip.privateIp + " -> " + hostname + "." + domain + "\n");
                                }
                            }
                            appendLog("\n");
                        }
                    }

                    // SPF/DMARC preview
                    if (spfEnabledCheck.isSelected() && !spfGroupPanels.isEmpty()) {
                        appendLog("--- SPF/DMARC Preview ---\n");
                        for (SpfGroupPanel panel : spfGroupPanels) {
                            String dnsDomain = panel.getDnsDomain() != null ? panel.getDnsDomain() : "(not set)";
                            String dnsProviderName = panel.getDnsProvider() != null ? panel.getDnsProvider() : "none";
                            appendLog("  Group: " + panel.getGroupName() + " (subdomain: " + panel.getSubdomain() + ")\n");
                            appendLog("  DNS Provider: " + dnsProviderName + " / Domain: " + dnsDomain + "\n");
                            appendLog("  SPF policy: " + panel.getSpfPolicy() + "\n");
                            appendLog("  DMARC policy: " + panel.getDmarcPolicy() + "\n");
                            appendLog("  Instances: " + panel.getSelectedInstanceIds().size() + "\n");
                            appendLog("  -> SPF TXT at: " + panel.getSubdomain() + "." + dnsDomain + "\n");
                            appendLog("  -> DMARC TXT at: _dmarc." + panel.getSubdomain() + "." + dnsDomain + "\n\n");
                        }
                    }

                    // Timing estimate
                    appendLog("--- Timing Estimate ---\n");
                    appendLog("  Concurrency: " + concurrencySpinner.getValue() + " parallel\n");
                    appendLog("  Release wait: " + releaseWaitSpinner.getValue() + "s\n");
                    appendLog("  DNS propagation: " + dnsPropagationSpinner.getValue() + "s\n");
                    appendLog("  Total IPs: " + ipsToRenew.size() + "\n");
                }

                appendLog("\n=== END DRY-RUN PREVIEW (no changes made) ===\n");

            } catch (Exception e) {
                executionPanel.logError("ERROR during dry-run: " + e.getMessage());
                log.error("Dry-run failed", e);
            } finally {
                Platform.runLater(() -> {
                    isRunning = false;
                    executionPanel.logInfo("Dry-run complete. No changes were made.");
                    previewBtn.setDisable(false);
                    startExecutionBtn.setDisable(false);
                });
            }
        }).start();
    }

    /**
     * Export results to CSV file (#10).
     */
    private void exportResultsToCsv() {
        if (lastResult == null || lastResult.details == null) {
            ToastNotification.warning("No results to export");
            return;
        }

        javafx.stage.FileChooser fileChooser = new javafx.stage.FileChooser();
        fileChooser.setTitle("Export Renewal Results");
        fileChooser.setInitialFileName("ip-renewal-" +
                LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")) + ".csv");
        fileChooser.getExtensionFilters().add(
                new javafx.stage.FileChooser.ExtensionFilter("CSV Files", "*.csv"));

        java.io.File file = fileChooser.showSaveDialog(getStage());
        if (file == null) return;

        try (PrintWriter writer = new PrintWriter(new FileWriter(file))) {
            // Header
            writer.println("# IP Renewal Results - " + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
            writer.println("# Total: " + lastResult.totalIps + " | Success: " + lastResult.successCount +
                    " | Failed: " + lastResult.failedCount);
            writer.println("Instance Name,Instance ID,Private IP,Old Public IP,New Public IP,RDNS,Status,Error");

            for (IPRenewalDetail detail : lastResult.details) {
                writer.println(String.join(",",
                        csvEscape(detail.instanceName),
                        csvEscape(detail.instanceId),
                        csvEscape(detail.privateIp),
                        csvEscape(detail.oldPublicIp),
                        csvEscape(detail.newPublicIp),
                        csvEscape(detail.newRdns),
                        detail.success ? "SUCCESS" : "FAILED",
                        csvEscape(detail.error)
                ));
            }

            ToastNotification.success("Results exported to " + file.getName());
        } catch (Exception e) {
            log.error("Failed to export results", e);
            ToastNotification.error("Export failed: " + e.getMessage());
        }
    }

    private String csvEscape(String value) {
        if (value == null) return "";
        if (value.contains(",") || value.contains("\"") || value.contains("\n")) {
            return "\"" + value.replace("\"", "\"\"") + "\"";
        }
        return value;
    }

    /**
     * Retry failed IPs (#7).
     */
    private void retryFailedIps() {
        if (lastFailedIps == null || lastFailedIps.isEmpty()) {
            ToastNotification.info("No failed IPs to retry");
            return;
        }

        // Count IPs by their last phase
        String breakdownText = "";
        if (lastResult != null && lastResult.details != null) {
            Map<String, Long> phaseCounts = lastResult.details.stream()
                .filter(d -> !d.success)
                .collect(Collectors.groupingBy(d -> d.phase != null ? d.phase : "PENDING", Collectors.counting()));

            StringBuilder breakdown = new StringBuilder("Phase breakdown:\n");
            for (Map.Entry<String, Long> entry : phaseCounts.entrySet()) {
                String resumeFrom = getResumePhaseDescription(entry.getKey());
                breakdown.append("  • ").append(entry.getValue()).append(" IPs at ").append(entry.getKey())
                         .append(" → ").append(resumeFrom).append("\n");
            }
            breakdownText = breakdown.toString();
        }

        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
        confirm.initOwner(getStage());
        confirm.setTitle("Retry Failed IPs");
        confirm.setHeaderText("Retry " + lastFailedIps.size() + " failed IP(s)?");
        confirm.setContentText("This will attempt to renew only the IPs that failed in the previous execution.\n\n" + breakdownText);
        confirm.getButtonTypes().setAll(
                new ButtonType("Retry", ButtonBar.ButtonData.OK_DONE),
                new ButtonType("Cancel", ButtonBar.ButtonData.CANCEL_CLOSE)
        );

        confirm.showAndWait().ifPresent(result -> {
            if (result.getButtonData() == ButtonBar.ButtonData.OK_DONE) {
                // Reset state for retry
                isRunning = true;
                stopRequested = false;
                isPaused = false;
                configureServiceTiming();
                renewalService.resetControlFlags();

                // Update UI
                previewBtn.setVisible(false);
                previewBtn.setManaged(false);
                startExecutionBtn.setVisible(false);
                startExecutionBtn.setManaged(false);
                runInBackgroundBtn.setVisible(false);
                runInBackgroundBtn.setManaged(false);
                retryFailedBtn.setVisible(false);
                retryFailedBtn.setManaged(false);
                exportResultsBtn.setVisible(false);
                exportResultsBtn.setManaged(false);
                closeWizardBtn.setVisible(false);
                closeWizardBtn.setManaged(false);
                stopExecutionBtn.setVisible(true);
                stopExecutionBtn.setManaged(true);
                pauseResumeBtn.setVisible(true);
                pauseResumeBtn.setManaged(true);
                backBtn.setDisable(true);

                executionPanel.startTimer();
                executionPanel.logPhase("Retry");

                final List<SecondaryIPInfo> retryIps = new ArrayList<>(lastFailedIps);
                final List<RdnsGroupConfig> rdnsGroups = rdnsEnabledCheck.isSelected() ? collectRdnsGroupConfigs() : Collections.emptyList();
                final List<SecondaryIPRenewalService.RdnsGroupConfiguration> serviceRdnsGroups = buildRdnsGroupConfigs(rdnsGroups);
                final boolean retrySpfEnabled = spfEnabledCheck.isSelected();
                final List<SpfGroupConfig> retrySpfGroups = retrySpfEnabled ? collectSpfGroupConfigs() : Collections.emptyList();
                final List<SecondaryIPRenewalService.SpfGroupConfiguration> retryServiceSpfGroups =
                        (retrySpfEnabled && !retrySpfGroups.isEmpty()) ? buildSpfGroupConfigs(retrySpfGroups) : Collections.emptyList();

                executionThread = new Thread(() -> {
                    try {
                        executionPanel.logInfo("Retrying " + retryIps.size() + " failed IPs...");

                        SecondaryIPRenewalService.ProgressCallback callback = (percentage, message) -> {
                            boolean statusOnly = message.startsWith("\r");
                            String displayMessage = statusOnly ? message.substring(1) : message;
                            detectAndUpdatePhase(displayMessage);
                            if (!statusOnly) {
                                appendLog(displayMessage);
                            }
                        };

                        RenewalResult retryResult = renewalService.renewSecondaryIPs(
                                retryIps, serviceRdnsGroups, retryServiceSpfGroups, spfDmarcService, callback);

                        lastResult = retryResult;
                        lastFailedIps = new ArrayList<>();
                        if (retryResult.details != null) {
                            Set<String> failedPrivateIps = retryResult.details.stream()
                                    .filter(d -> !d.success)
                                    .map(d -> d.privateIp)
                                    .collect(Collectors.toSet());
                            lastFailedIps = retryIps.stream()
                                    .filter(ip -> failedPrivateIps.contains(ip.privateIp))
                                    .collect(Collectors.toList());
                        }

                        executionPanel.logSuccess("Retry complete - Success: " + retryResult.successCount);
                        if (retryResult.failedCount > 0) {
                            executionPanel.logWarning("Still failed: " + retryResult.failedCount);
                        }

                        final boolean success = retryResult.success;
                        final String summary = "Retry: " + retryResult.successCount + " renewed" +
                                (retryResult.failedCount > 0 ? ", " + retryResult.failedCount + " still failed" : "");
                        Platform.runLater(() -> {
                            isRunning = false;
                            executionPanel.stopTimer();
                            showCompletionControls(success, summary);
                            if (success) {
                                ToastNotification.success("Retry completed: " + summary);
                            } else {
                                ToastNotification.warning("Retry completed with errors: " + summary);
                            }
                        });

                    } catch (Exception e) {
                        if (stopRequested || Thread.currentThread().isInterrupted()) {
                            Platform.runLater(() -> handleStopDuringExecution());
                            return;
                        }
                        String retryFriendlyMsg = com.agency.mtacontrol.service.ErrorSuggestionEngine.friendly(e);
                        executionPanel.logError("Retry Error: " + retryFriendlyMsg);
                        Platform.runLater(() -> {
                            isRunning = false;
                            executionPanel.stopTimer();
                            showCompletionControls(false, retryFriendlyMsg);
                            ToastNotification.error("Retry failed: " + retryFriendlyMsg);
                        });
                    }
                });
                executionThread.setDaemon(true);
                executionThread.setName("ip-renewal-retry");
                executionThread.start();
            }
        });
    }

    private String getResumePhaseDescription(String phase) {
        return switch (phase) {
            case "PENDING", "REMOVING_RDNS" -> "will restart from Phase 1 (RDNS removal)";
            case "DISASSOCIATING", "RELEASING", "RELEASE_FAILED" -> "will restart from Phase 2 (Release)";
            case "RELEASED" -> "will resume from Phase 3 (Allocate)";
            case "ALLOCATING", "ALLOCATE_FAILED" -> "will resume from Phase 3 (Allocate)";
            case "ALLOCATED" -> "will resume from Phase 4 (Associate)";
            case "ASSOCIATING", "ASSOCIATE_FAILED" -> "will resume from Phase 4 (Associate)";
            case "ASSOCIATED" -> "will resume from Phase 6 (PTR + SPF)";
            case "SETTING_PTR", "RDNS_FAILED" -> "will resume from Phase 6 (PTR + SPF)";
            default -> "will restart from beginning";
        };
    }

    /**
     * Collect SPF group configurations from UI panels (#2).
     */
    private List<SpfGroupConfig> collectSpfGroupConfigs() {
        List<SpfGroupConfig> configs = new ArrayList<>();
        for (SpfGroupPanel panel : spfGroupPanels) {
            SpfGroupConfig config = new SpfGroupConfig();
            config.name = panel.getGroupName();
            config.subdomain = panel.getSubdomain();
            config.spfPolicy = panel.getSpfPolicy();
            config.dmarcPolicy = panel.getDmarcPolicy();
            config.dmarcEmail = panel.getDmarcEmail();
            config.instanceIds = panel.getSelectedInstanceIds();
            config.dnsProvider = panel.getDnsProvider();
            config.dnsAccount = panel.getDnsAccount();
            config.dnsDomain = panel.getDnsDomain();
            config.wipeOldRecords = spfWipeRecordsCheck.isSelected();
            configs.add(config);
        }
        return configs;
    }

    /**
     * Execute SPF/DMARC phase after IP renewal.
     * Each group uses its own DNS provider (independent from RDNS).
     */
    private void executeSpfDmarcPhase(List<SpfGroupConfig> groups,
                                       SecondaryIPRenewalService.RenewalResult result,
                                       java.util.function.Consumer<String> logger) {
        if (groups == null || groups.isEmpty()) return;

        logger.accept("\n========================================");
        logger.accept("SPF/DMARC PHASE - Setting TXT records for " + groups.size() + " group(s)...");

        // Build a map of instanceId -> new public IPs from the result details
        // Use newPublicIp != null (IP was allocated) regardless of PTR/RDNS success,
        // so SPF/DMARC records are created even if AWS rejects the PTR record
        Map<String, List<String>> newIpsByInstance = new HashMap<>();
        if (result != null && result.details != null) {
            for (SecondaryIPRenewalService.IPRenewalDetail detail : result.details) {
                if (detail.newPublicIp != null) {
                    newIpsByInstance.computeIfAbsent(detail.instanceId, k -> new ArrayList<>())
                            .add(detail.newPublicIp);
                }
            }
        }

        // Track domains already wiped to avoid wiping same domain twice across groups
        Set<String> wipedDomains = new HashSet<>();

        for (SpfGroupConfig group : groups) {
            logger.accept("\nGroup: " + group.name + " (subdomain: " + group.subdomain + ")");

            // Create DNS provider for THIS group using its own configuration
            DnsProvider txtDnsProvider = createDnsProviderForGroup(group, logger);
            if (txtDnsProvider == null) {
                logger.accept("  WARNING: No DNS provider configured for group '" + group.name + "'. Skipping.");
                logger.accept("  Hint: Select a DNS provider, account, and domain in the group's DNS settings (Step 3).");
                continue;
            }

            logger.accept("  DNS Provider: " + txtDnsProvider.getProviderName() + " (domain: " + txtDnsProvider.getDomain() + ")");

            // Wipe ALL records on the entire domain if enabled (once per domain)
            if (group.wipeOldRecords) {
                String domainKey = txtDnsProvider.getProviderName() + ":" + txtDnsProvider.getDomain();
                if (!wipedDomains.contains(domainKey)) {
                    logger.accept("  Deleting ALL existing A/AAAA/TXT records on " + txtDnsProvider.getDomain() + "...");
                    try {
                        boolean wiped = txtDnsProvider.deleteAllRecordsOnDomain();
                        wipedDomains.add(domainKey);
                        if (wiped) {
                            logger.accept("  All records on domain deleted successfully");
                        } else {
                            logger.accept("  WARNING: Some records on domain could not be deleted");
                        }
                    } catch (Exception e) {
                        logger.accept("  WARNING: Failed to delete records on domain: " + e.getMessage());
                        log.warn("Domain wipe failed for group {}", group.name, e);
                    }
                } else {
                    logger.accept("  Domain " + txtDnsProvider.getDomain() + " already wiped (shared with another group)");
                }
            }

            // Collect IPs for this group
            List<String> groupIps = new ArrayList<>();
            for (String instanceId : group.instanceIds) {
                List<String> ips = newIpsByInstance.get(instanceId);
                if (ips != null) {
                    groupIps.addAll(ips);
                }
            }

            if (groupIps.isEmpty()) {
                logger.accept("  No new IPs found for this group. Skipping.");
                continue;
            }

            logger.accept("  IPs for SPF: " + groupIps.size());

            try {
                // Generate SPF record
                String spfRecord = spfDmarcService.generateSpfRecord(groupIps, false, false, group.spfPolicy);
                logger.accept("  SPF record: " + spfRecord);

                // Set SPF TXT record
                txtDnsProvider.setTxtRecord(group.subdomain, spfRecord, 3600);
                logger.accept("  SPF TXT record set at: " + group.subdomain + "." + txtDnsProvider.getDomain());

                // Generate DMARC record
                String dmarcRecord = spfDmarcService.generateDmarcRecord(
                        group.dmarcPolicy, group.dmarcEmail, null, null, null);
                logger.accept("  DMARC record: " + dmarcRecord);

                // Set DMARC TXT record
                txtDnsProvider.setTxtRecord("_dmarc." + group.subdomain, dmarcRecord, 3600);
                logger.accept("  DMARC TXT record set at: _dmarc." + group.subdomain + "." + txtDnsProvider.getDomain());

                // Create A records for all IPs in the group using batch operation
                logger.accept("  Creating " + groupIps.size() + " A records at " + group.subdomain + "." + txtDnsProvider.getDomain());
                txtDnsProvider.setARecords(group.subdomain, groupIps, 3600);
                logger.accept("  OK: " + groupIps.size() + " A records created for group " + group.name);

                logger.accept("  OK: SPF/DMARC records and A records set for group " + group.name);
            } catch (Exception e) {
                logger.accept("  ERROR: Failed to set SPF/DMARC for group " + group.name + ": " + e.getMessage());
                log.error("SPF/DMARC failed for group {}", group.name, e);
            }
        }

        logger.accept("\nSPF/DMARC phase complete.");
    }

    /**
     * Create a DNS provider for a specific SPF group using the group's own DNS configuration.
     */
    private DnsProvider createDnsProviderForGroup(SpfGroupConfig group,
                                                   java.util.function.Consumer<String> logger) {
        if (group.dnsProvider == null || group.dnsProvider.isEmpty()) {
            logger.accept("  ERROR: No DNS provider selected for group '" + group.name + "'");
            return null;
        }
        if (group.dnsAccount == null || group.dnsAccount.isEmpty()) {
            logger.accept("  ERROR: No DNS account selected for group '" + group.name +
                           "' (provider: " + group.dnsProvider + ")");
            return null;
        }
        try {
            DnsProvider provider = createDnsProvider(group.dnsProvider, group.dnsAccount, group.dnsDomain);
            if (provider == null) {
                logger.accept("  ERROR: Could not find credentials for " + group.dnsProvider +
                               " account '" + group.dnsAccount + "' in vault. Check that the account exists.");
                log.error("DNS provider creation returned null for group {} - provider={}, account={}, domain={}",
                        group.name, group.dnsProvider, group.dnsAccount, group.dnsDomain);
            }
            return provider;
        } catch (Exception e) {
            logger.accept("  ERROR: Failed to create DNS provider for group '" +
                           group.name + "': " + e.getMessage());
            log.error("Failed to create DNS provider for SPF group {} - provider={}, account={}, domain={}",
                    group.name, group.dnsProvider, group.dnsAccount, group.dnsDomain, e);
            return null;
        }
    }

    /**
     * Get credentials object for a DNS provider.
     * Used for wipe operations that need the raw credentials object.
     */
    private Object getCredentialsForProvider(String providerName, String accountLabel) {
        if (providerName == null || accountLabel == null || vaultService == null) {
            return null;
        }
        Vault vault = vaultService.getCurrentVault();
        if (vault == null || vault.getVisibleCredentials() == null) {
            return null;
        }

        return switch (providerName) {
            case "DeSec" -> vault.getVisibleCredentials().stream()
                    .filter(c -> c instanceof Credentials.DesecCredentials)
                    .map(c -> (Credentials.DesecCredentials) c)
                    .filter(c -> accountLabel.equals(c.getLabel()))
                    .findFirst()
                    .orElse(null);
            case "Cloudflare" -> vault.getVisibleCredentials().stream()
                    .filter(c -> c instanceof Credentials.CloudflareCredentials)
                    .map(c -> (Credentials.CloudflareCredentials) c)
                    .filter(c -> accountLabel.equals(c.getLabel()))
                    .findFirst()
                    .orElse(null);
            case "GoDaddy" -> vault.getVisibleCredentials().stream()
                    .filter(c -> c instanceof Credentials.GodaddyCredentials)
                    .map(c -> (Credentials.GodaddyCredentials) c)
                    .filter(c -> accountLabel.equals(c.getLabel()))
                    .findFirst()
                    .orElse(null);
            case "Namecheap" -> vault.getVisibleCredentials().stream()
                    .filter(c -> c instanceof Credentials.NamecheapCredentials)
                    .map(c -> (Credentials.NamecheapCredentials) c)
                    .filter(c -> accountLabel.equals(c.getLabel()))
                    .findFirst()
                    .orElse(null);
            default -> null;
        };
    }

    /**
     * Create a DnsProvider instance for any supported provider.
     * Shared by RDNS (buildRdnsConfig) and SPF (createDnsProviderForGroup).
     *
     * @param providerName "DeSec", "Cloudflare", "Namecheap", or "GoDaddy"
     * @param accountLabel The vault credential label or identifier
     * @param domain       The target domain (may be null to use credential's default)
     */
    private DnsProvider createDnsProvider(String providerName, String accountLabel, String domain) {
        if (providerName == null || accountLabel == null || vaultService == null) {
            log.warn("createDnsProvider: missing params - provider={}, account={}, vaultService={}",
                    providerName, accountLabel, vaultService != null ? "present" : "null");
            return null;
        }

        Vault vault = vaultService.getCurrentVault();
        if (vault == null) {
            log.warn("createDnsProvider: vault is null");
            return null;
        }

        log.info("createDnsProvider: looking up provider={}, account='{}', domain='{}'", providerName, accountLabel, domain);

        switch (providerName) {
            case "DeSec": {
                Credentials.DesecCredentials creds = vault.getVisibleCredentials().stream()
                        .filter(c -> c instanceof Credentials.DesecCredentials)
                        .map(c -> (Credentials.DesecCredentials) c)
                        .filter(c -> accountLabel.equals(c.getLabel()) || accountLabel.equals(c.getDomain()))
                        .findFirst().orElse(null);
                if (creds == null) {
                    // Try looser match: label or domain contains the search term
                    creds = vault.getVisibleCredentials().stream()
                            .filter(c -> c instanceof Credentials.DesecCredentials)
                            .map(c -> (Credentials.DesecCredentials) c)
                            .filter(c -> {
                                String label = c.getLabel();
                                String dom = c.getDomain();
                                return (label != null && label.equalsIgnoreCase(accountLabel)) ||
                                       (dom != null && dom.equalsIgnoreCase(accountLabel));
                            })
                            .findFirst().orElse(null);
                }
                if (creds != null) {
                    String d = domain != null ? domain : creds.getDomain();
                    log.info("createDnsProvider: DeSec matched - label='{}', domain='{}', using domain='{}'",
                            creds.getLabel(), creds.getDomain(), d);
                    return new DesecDnsService(creds.getApiToken(), d);
                }
                log.warn("createDnsProvider: No DeSec credential matched account='{}'. Available: {}",
                        accountLabel, vault.getVisibleCredentials().stream()
                                .filter(c -> c instanceof Credentials.DesecCredentials)
                                .map(c -> "label=" + c.getLabel() + ",domain=" + ((Credentials.DesecCredentials) c).getDomain())
                                .collect(Collectors.joining("; ")));
                break;
            }
            case "Cloudflare": {
                Credentials.CloudflareCredentials creds = vault.getVisibleCredentials().stream()
                        .filter(c -> c instanceof Credentials.CloudflareCredentials)
                        .map(c -> (Credentials.CloudflareCredentials) c)
                        .filter(c -> {
                            String label = c.getLabel();
                            String zone = c.getZoneName();
                            return accountLabel.equals(label) || accountLabel.equals(zone) ||
                                   (label != null && label.equalsIgnoreCase(accountLabel)) ||
                                   (zone != null && zone.equalsIgnoreCase(accountLabel));
                        })
                        .findFirst().orElse(null);
                if (creds != null) {
                    log.info("createDnsProvider: Cloudflare matched - label='{}', zone='{}'",
                            creds.getLabel(), creds.getZoneName());
                    return new CloudflareDnsService(creds);
                }
                log.warn("createDnsProvider: No Cloudflare credential matched account='{}'", accountLabel);
                break;
            }
            case "Namecheap": {
                Credentials.NamecheapCredentials creds = vault.getVisibleCredentials().stream()
                        .filter(c -> c instanceof Credentials.NamecheapCredentials)
                        .map(c -> (Credentials.NamecheapCredentials) c)
                        .filter(c -> {
                            String label = c.getLabel();
                            String user = c.getUsername();
                            return accountLabel.equals(label) || accountLabel.equals(user) ||
                                   (label != null && label.equalsIgnoreCase(accountLabel)) ||
                                   (user != null && user.equalsIgnoreCase(accountLabel));
                        })
                        .findFirst().orElse(null);
                if (creds != null && domain != null) {
                    log.info("createDnsProvider: Namecheap matched - label='{}', user='{}'",
                            creds.getLabel(), creds.getUsername());
                    return new NamecheapDnsService(creds, domain);
                }
                if (creds != null) {
                    log.warn("createDnsProvider: Namecheap matched but domain is null");
                } else {
                    log.warn("createDnsProvider: No Namecheap credential matched account='{}'", accountLabel);
                }
                break;
            }
            case "GoDaddy": {
                Credentials.GodaddyCredentials creds = vault.getVisibleCredentials().stream()
                        .filter(c -> c instanceof Credentials.GodaddyCredentials)
                        .map(c -> (Credentials.GodaddyCredentials) c)
                        .filter(c -> {
                            String label = c.getLabel();
                            return accountLabel.equals(label) || "GoDaddy Account".equals(accountLabel) ||
                                   (label != null && label.equalsIgnoreCase(accountLabel));
                        })
                        .findFirst().orElse(null);
                if (creds != null && domain != null) {
                    log.info("createDnsProvider: GoDaddy matched - label='{}'", creds.getLabel());
                    return new GodaddyDnsService(creds, domain);
                }
                if (creds != null) {
                    log.warn("createDnsProvider: GoDaddy matched but domain is null");
                } else {
                    log.warn("createDnsProvider: No GoDaddy credential matched account='{}'", accountLabel);
                }
                break;
            }
        }
        return null;
    }

    private void appendLog(String message) {
        if (message == null || message.trim().isEmpty()) return;
        String msg = message.replaceAll("\\n+$", ""); // strip trailing newlines
        executionPanel.getConsole().appendRaw(msg);
    }

    /**
     * Detect phase transitions from progress messages and update the phase bar.
     */
    private void detectAndUpdatePhase(String message) {
        if (message == null) return;
        String lower = message.toLowerCase();
        if (lower.contains("releasing") || lower.contains("release")) {
            executionPanel.startPhase("Release");
        } else if (lower.contains("waiting") && (lower.contains("cooldown") || lower.contains("release"))) {
            executionPanel.completePhase(0); // Release done
            executionPanel.startPhase("Wait");
        } else if (lower.contains("allocat")) {
            executionPanel.completePhase(1); // Wait done
            executionPanel.startPhase("Allocate");
        } else if (lower.contains("associat") || lower.contains("a record")) {
            executionPanel.completePhase(2); // Allocate done
            executionPanel.startPhase("Associate + DNS");
        } else if (lower.contains("propagation") || lower.contains("dns wait")) {
            executionPanel.completePhase(3); // Associate done
            executionPanel.startPhase("Propagation");
        } else if (lower.contains("ptr") || lower.contains("spf") || lower.contains("dmarc")) {
            executionPanel.completePhase(4); // Propagation done
            executionPanel.startPhase("PTR + SPF");
        }
    }

    /**
     * Update per-instance progress chips from live execution messages.
     * Parses messages like "[InstanceName] Released ..." or "  ✅ InstanceName: ..." to update chips.
     */
    private void updateInstanceChipFromMessage(String message) {
        if (message == null) return;
        for (Map.Entry<String, Label> entry : instanceStatusLabels.entrySet()) {
            String instanceName = entry.getKey();
            if (message.contains(instanceName)) {
                Platform.runLater(() -> {
                    Label chip = entry.getValue();
                    String lower = message.toLowerCase();
                    if (lower.contains("releasing") || lower.contains("disassociat")) {
                        chip.setStyle("-fx-background-color: " + AppTheme.WARNING + "22; -fx-text-fill: " + AppTheme.WARNING +
                            "; -fx-padding: 3 8; -fx-background-radius: 10; -fx-font-size: 10px; -fx-font-weight: 600;" +
                            " -fx-border-color: " + AppTheme.WARNING + "44; -fx-border-radius: 10;");
                        chip.setTooltip(new Tooltip(instanceName + " — Releasing..."));
                    } else if (lower.contains("allocat")) {
                        chip.setStyle("-fx-background-color: " + AppTheme.INFO + "22; -fx-text-fill: " + AppTheme.INFO +
                            "; -fx-padding: 3 8; -fx-background-radius: 10; -fx-font-size: 10px; -fx-font-weight: 600;" +
                            " -fx-border-color: " + AppTheme.INFO + "44; -fx-border-radius: 10;");
                        chip.setTooltip(new Tooltip(instanceName + " — Allocating..."));
                    } else if (lower.contains("associat") || lower.contains("a record")) {
                        chip.setStyle("-fx-background-color: " + AppTheme.PRIMARY + "22; -fx-text-fill: " + AppTheme.PRIMARY +
                            "; -fx-padding: 3 8; -fx-background-radius: 10; -fx-font-size: 10px; -fx-font-weight: 600;" +
                            " -fx-border-color: " + AppTheme.PRIMARY + "44; -fx-border-radius: 10;");
                        chip.setTooltip(new Tooltip(instanceName + " — Associating..."));
                    } else if (lower.contains("ptr") || lower.contains("rdns")) {
                        chip.setStyle("-fx-background-color: " + AppTheme.ACCENT + "22; -fx-text-fill: " + AppTheme.ACCENT +
                            "; -fx-padding: 3 8; -fx-background-radius: 10; -fx-font-size: 10px; -fx-font-weight: 600;" +
                            " -fx-border-color: " + AppTheme.ACCENT + "44; -fx-border-radius: 10;");
                        chip.setTooltip(new Tooltip(instanceName + " — Setting PTR..."));
                    }
                });
                break; // Only update the first matching instance per message
            }
        }
    }

    /**
     * Save renewal history to JSON file (#6).
     */
    private void saveRenewalHistory(RenewalResult result, List<String> instanceIds) {
        if (result == null) return;

        try {
            RenewalHistory history = new RenewalHistory();
            history.setId(java.util.UUID.randomUUID().toString());
            history.setTimestamp(java.time.Instant.now());
            history.setInstanceIds(instanceIds);
            history.setTotalIps(result.totalIps);
            history.setSuccessCount(result.successCount);
            history.setFailedCount(result.failedCount);
            history.setSuccess(result.success);
            history.setMessage(result.message);

            List<RenewalHistory.Entry> entries = new ArrayList<>();
            if (result.details != null) {
                for (IPRenewalDetail detail : result.details) {
                    RenewalHistory.Entry entry = new RenewalHistory.Entry();
                    entry.setInstanceName(detail.instanceName);
                    entry.setInstanceId(detail.instanceId);
                    entry.setPrivateIp(detail.privateIp);
                    entry.setOldPublicIp(detail.oldPublicIp);
                    entry.setNewPublicIp(detail.newPublicIp);
                    entry.setRdns(detail.newRdns);
                    entry.setSuccess(detail.success);
                    entry.setError(detail.error);
                    entries.add(entry);
                }
            }
            history.setEntries(entries);

            // Save to file
            Path historyDir = Paths.get(System.getProperty("user.home"), ".config", "mta-control-center", "history");
            Files.createDirectories(historyDir);
            String filename = "renewal-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")) + ".json";
            Path historyFile = historyDir.resolve(filename);

            com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
            mapper.findAndRegisterModules();
            mapper.writeValue(historyFile.toFile(), history);

            log.info("Renewal history saved to {}", historyFile);
        } catch (Exception e) {
            log.warn("Failed to save renewal history", e);
        }
    }

    /**
     * Register DNS records from renewal results into the persistent ServerDnsRecord registry.
     */
    private void registerDnsRecords(RenewalResult result,
                                     List<RdnsGroupConfig> rdnsGroups,
                                     List<SpfGroupConfig> spfGroups) {
        if (result == null || result.details == null || vaultService == null) return;
        try {
            var dnsService = new com.agency.mtacontrol.service.dns.ServerDnsRecordService(vaultService);

            // Build RDNS group map: instanceId -> group info
            Map<String, com.agency.mtacontrol.service.dns.ServerDnsRecordService.RdnsGroupInfo> rdnsMap = new HashMap<>();
            if (rdnsGroups != null) {
                for (RdnsGroupConfig g : rdnsGroups) {
                    var info = new com.agency.mtacontrol.service.dns.ServerDnsRecordService.RdnsGroupInfo();
                    info.groupName = g.name;
                    info.pattern = g.hostnamePattern;
                    info.domain = g.dnsDomain;
                    info.dnsProvider = g.dnsProvider;
                    if (g.instanceIds != null) {
                        for (String id : g.instanceIds) {
                            rdnsMap.put(id, info);
                        }
                    }
                }
            }

            // Build SPF group map: instanceId -> group info
            Map<String, com.agency.mtacontrol.service.dns.ServerDnsRecordService.SpfGroupInfo> spfMap = new HashMap<>();
            if (spfGroups != null) {
                for (SpfGroupConfig g : spfGroups) {
                    var info = new com.agency.mtacontrol.service.dns.ServerDnsRecordService.SpfGroupInfo();
                    info.groupName = g.name;
                    info.subdomain = g.subdomain;
                    info.domain = g.dnsDomain;
                    info.spfPolicy = g.spfPolicy;
                    info.dmarcPolicy = g.dmarcPolicy;
                    if (g.instanceIds != null) {
                        for (String id : g.instanceIds) {
                            spfMap.put(id, info);
                        }
                    }
                }
            }

            String operationId = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
            dnsService.registerRenewalResults(result.details, operationId, rdnsMap, spfMap);
            log.info("DNS records registered for {} IPs", result.successCount);
        } catch (Exception e) {
            log.warn("Failed to register DNS records", e);
        }
    }

    /**
     * Sync RandomNameGenerator's used names to the vault's UsedNameRegistry.
     */
    private void syncUsedNames() {
        if (vaultService == null) return;
        try {
            var dnsService = new com.agency.mtacontrol.service.dns.ServerDnsRecordService(vaultService);
            dnsService.syncUsedNamesToVault();
        } catch (Exception e) {
            log.warn("Failed to sync used names", e);
        }
    }

    /**
     * Show history dialog with past renewal operations (#6).
     */
    private void showHistoryDialog() {
        Dialog<Void> dialog = new Dialog<>();
        dialog.initOwner(getStage());
        dialog.setTitle("IP Renewal History");
        dialog.setHeaderText("Past renewal operations");
        dialog.initModality(javafx.stage.Modality.APPLICATION_MODAL);

        VBox content = new VBox(12);
        content.setPadding(new Insets(16));
        content.setPrefWidth(600);
        content.setPrefHeight(400);

        ListView<String> historyList = new ListView<>();
        historyList.setPrefHeight(300);

        TextArea detailsArea = new TextArea();
        detailsArea.setEditable(false);
        detailsArea.setPrefRowCount(6);
        detailsArea.setStyle("-fx-font-family: monospace; -fx-font-size: " + (int)AppTheme.FONT_XS + "px;");

        // Load history files
        List<RenewalHistory> histories = loadHistories();
        if (histories.isEmpty()) {
            historyList.getItems().add("No renewal history found");
        } else {
            com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
            mapper.findAndRegisterModules();
            for (RenewalHistory h : histories) {
                String label = (h.getTimestamp() != null ?
                        java.time.LocalDateTime.ofInstant(h.getTimestamp(), java.time.ZoneId.systemDefault())
                                .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")) : "unknown") +
                        " | " + h.getTotalIps() + " IPs | " +
                        (h.isSuccess() ? "OK" : "FAILED") +
                        " (" + h.getSuccessCount() + " ok, " + h.getFailedCount() + " fail)";
                historyList.getItems().add(label);
            }

            historyList.getSelectionModel().selectedIndexProperty().addListener((obs, old, val) -> {
                int idx = val.intValue();
                if (idx >= 0 && idx < histories.size()) {
                    RenewalHistory h = histories.get(idx);
                    StringBuilder sb = new StringBuilder();
                    sb.append("Instances: ").append(h.getInstanceIds().size()).append("\n");
                    sb.append("Total IPs: ").append(h.getTotalIps()).append("\n");
                    sb.append("Success: ").append(h.getSuccessCount()).append("\n");
                    sb.append("Failed: ").append(h.getFailedCount()).append("\n\n");
                    for (RenewalHistory.Entry entry : h.getEntries()) {
                        sb.append(entry.getInstanceName()).append(" (").append(entry.getPrivateIp()).append("): ");
                        if (entry.isSuccess()) {
                            sb.append(entry.getOldPublicIp() != null ? entry.getOldPublicIp() : "none")
                              .append(" -> ").append(entry.getNewPublicIp());
                            if (entry.getRdns() != null) sb.append(" [").append(entry.getRdns()).append("]");
                        } else {
                            sb.append("FAILED: ").append(entry.getError());
                        }
                        sb.append("\n");
                    }
                    detailsArea.setText(sb.toString());
                }
            });
        }

        content.getChildren().addAll(new Label("Select an entry to see details:"), historyList, detailsArea);

        dialog.getDialogPane().setContent(content);
        dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
        dialog.showAndWait();
    }

    /**
     * Fetch secondary private IPs with their RDNS for selected instances and show in a copyable dialog.
     * Format: privateIP|rdns
     */
    private void fetchAndShowIpsWithRdns() {
        List<InstanceRowData> selected = instancesData.stream()
                .filter(InstanceRowData::isSelected)
                .collect(Collectors.toList());

        if (selected.isEmpty()) {
            ToastNotification.warning("No instances selected");
            return;
        }

        // Show loading dialog
        Dialog<Void> loadingDialog = new Dialog<>();
        loadingDialog.initOwner(getStage());
        loadingDialog.setTitle("Fetching IPs & RDNS");
        loadingDialog.setHeaderText("Loading secondary IPs with RDNS...");
        loadingDialog.initModality(javafx.stage.Modality.APPLICATION_MODAL);

        ProgressIndicator spinner = new ProgressIndicator();
        spinner.setProgress(-1);
        spinner.setPrefSize(50, 50);

        VBox loadingContent = new VBox(16);
        loadingContent.setAlignment(Pos.CENTER);
        loadingContent.setPadding(new Insets(24));
        loadingContent.getChildren().addAll(spinner, new Label("Discovering IPs from " + selected.size() + " instance(s)..."));

        loadingDialog.getDialogPane().setContent(loadingContent);
        loadingDialog.getDialogPane().getButtonTypes().add(ButtonType.CANCEL);

        // Fetch in background
        new Thread(() -> {
            try {
                List<String> instanceIds = selected.stream()
                        .map(InstanceRowData::getInstanceId)
                        .collect(Collectors.toList());

                List<SecondaryIPInfo> ips = renewalService.discoverSecondaryIPs(instanceIds);

                // Build the formatted string: privateIP|rdns
                StringBuilder sb = new StringBuilder();
                int countWithRdns = 0;
                int countTotal = 0;

                for (SecondaryIPInfo ip : ips) {
                    countTotal++;
                    String rdns = (ip.hasRdns && ip.currentRdns != null && !ip.currentRdns.isEmpty())
                            ? ip.currentRdns : "(no RDNS)";
                    if (ip.hasRdns && ip.currentRdns != null && !ip.currentRdns.isEmpty()) {
                        countWithRdns++;
                    }
                    sb.append(ip.privateIp).append("|").append(rdns).append("\n");
                }

                String result = sb.toString().trim();
                int finalCountWithRdns = countWithRdns;
                int finalCountTotal = countTotal;

                Platform.runLater(() -> {
                    loadingDialog.close();

                    if (ips.isEmpty()) {
                        ToastNotification.warning("No secondary IPs found for selected instances");
                        return;
                    }

                    // Show result dialog with copy functionality
                    Dialog<Void> resultDialog = new Dialog<>();
                    resultDialog.initOwner(getStage());
                    resultDialog.setTitle("Secondary IPs & RDNS");
                    resultDialog.setHeaderText(finalCountTotal + " IPs found (" + finalCountWithRdns + " with RDNS)");
                    resultDialog.initModality(javafx.stage.Modality.APPLICATION_MODAL);

                    VBox content = new VBox(12);
                    content.setPadding(new Insets(16));
                    content.setPrefWidth(550);
                    content.setPrefHeight(400);

                    Label formatLabel = new Label("Format: privateIP|rdns");
                    formatLabel.setStyle("-fx-font-size: " + (int)AppTheme.FONT_XS + "px; -fx-text-fill: " + COLOR_TEXT_SUBTLE + ";");

                    TextArea textArea = new TextArea(result);
                    textArea.setEditable(false);
                    textArea.setStyle("-fx-font-family: 'Monospace'; -fx-font-size: " + (int)AppTheme.FONT_SM + "px; " +
                            "-fx-control-inner-background: #1E1E2E; -fx-text-fill: #CDD6F4;");
                    VBox.setVgrow(textArea, Priority.ALWAYS);

                    // Copy button
                    Button copyBtn = new Button("Copy to Clipboard");
                    FontIcon copyIcon = new FontIcon(FontAwesomeSolid.COPY);
                    copyIcon.setIconSize(13);
                    copyIcon.setIconColor(Color.WHITE);
                    copyBtn.setGraphic(copyIcon);
                    copyBtn.setStyle("-fx-background-color: " + COLOR_PRIMARY + "; -fx-text-fill: white; " +
                            "-fx-font-size: " + (int)AppTheme.FONT_MD + "px; -fx-font-weight: 600; -fx-padding: 8 18; " +
                            "-fx-background-radius: 6; -fx-cursor: hand;");
                    copyBtn.setOnAction(ev -> {
                        javafx.scene.input.Clipboard clipboard = javafx.scene.input.Clipboard.getSystemClipboard();
                        javafx.scene.input.ClipboardContent cc = new javafx.scene.input.ClipboardContent();
                        cc.putString(result);
                        clipboard.setContent(cc);
                        ToastNotification.success("Copied " + finalCountTotal + " IPs to clipboard");
                    });

                    HBox btnBox = new HBox(copyBtn);
                    btnBox.setAlignment(Pos.CENTER_RIGHT);

                    content.getChildren().addAll(formatLabel, textArea, btnBox);

                    resultDialog.getDialogPane().setContent(content);
                    resultDialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
                    resultDialog.showAndWait();
                });

            } catch (Exception e) {
                log.error("Failed to fetch IPs with RDNS", e);
                Platform.runLater(() -> {
                    loadingDialog.close();
                    ToastNotification.error("Failed to fetch IPs: " + e.getMessage());
                });
            }
        }).start();

        loadingDialog.showAndWait();
    }

    private List<RenewalHistory> loadHistories() {
        List<RenewalHistory> histories = new ArrayList<>();
        try {
            Path historyDir = Paths.get(System.getProperty("user.home"), ".config", "mta-control-center", "history");
            if (!Files.exists(historyDir)) return histories;

            com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
            mapper.findAndRegisterModules();

            try (var stream = Files.list(historyDir)) {
                List<Path> files = stream
                        .filter(p -> p.getFileName().toString().startsWith("renewal-") && p.getFileName().toString().endsWith(".json"))
                        .sorted(Comparator.reverseOrder())
                        .limit(50)
                        .collect(Collectors.toList());

                for (Path file : files) {
                    try {
                        RenewalHistory h = mapper.readValue(file.toFile(), RenewalHistory.class);
                        histories.add(h);
                    } catch (Exception e) {
                        log.warn("Failed to load history file {}", file, e);
                    }
                }
            }
        } catch (Exception e) {
            log.warn("Failed to load renewal histories", e);
        }
        return histories;
    }

    /**
     * Fire notification hooks after completion (#14).
     */
    private void fireCompletionNotifications(boolean success, String summary) {
        // Audio beep
        try {
            java.awt.Toolkit.getDefaultToolkit().beep();
        } catch (Exception e) {
            // Ignore if headless or unavailable
        }

        // System tray notification
        try {
            if (java.awt.SystemTray.isSupported()) {
                java.awt.SystemTray tray = java.awt.SystemTray.getSystemTray();
                java.awt.Image image = java.awt.Toolkit.getDefaultToolkit().createImage(new byte[0]);
                java.awt.TrayIcon trayIcon = new java.awt.TrayIcon(image, "MTA Control Center");
                trayIcon.setImageAutoSize(true);
                tray.add(trayIcon);
                trayIcon.displayMessage(
                        success ? "IP Renewal Complete" : "IP Renewal Failed",
                        summary,
                        success ? java.awt.TrayIcon.MessageType.INFO : java.awt.TrayIcon.MessageType.ERROR
                );
                // Remove after showing
                new Thread(() -> {
                    try { Thread.sleep(5000); } catch (InterruptedException ignored) {}
                    tray.remove(trayIcon);
                }).start();
            }
        } catch (Exception e) {
            log.debug("System tray notification not available", e);
        }

        // Focus the window
        Platform.runLater(() -> {
            try {
                javafx.stage.Stage stg = getStage();
                if (stg != null) {
                    stg.toFront();
                    stg.requestFocus();
                }
            } catch (Exception e) {
                // Ignore
            }
        });
    }

    /**
     * Open the wizard and wait for user to complete or cancel.
     * Call this method instead of showAndWait() directly.
     */
    public java.util.Optional<Boolean> openWizard() {
        return showAndWait();
    }

    private void updateReview() {
        reviewContent.getChildren().clear();

        // Instances summary
        long selectedInstances = instancesData.stream().filter(InstanceRowData::isSelected).count();
        long totalIps = instancesData.stream()
                .filter(InstanceRowData::isSelected)
                .mapToLong(InstanceRowData::getIpCount)
                .sum();

        reviewContent.getChildren().add(createSummaryCard("Instances",
                selectedInstances + " instances selected",
                totalIps + " secondary IPs to renew",
                FontAwesomeSolid.SERVER, COLOR_PRIMARY));

        // RDNS summary - show per-group details
        if (rdnsEnabledCheck.isSelected() && !rdnsGroupPanels.isEmpty()) {
            StringBuilder rdnsSummary = new StringBuilder();
            rdnsSummary.append(rdnsGroupPanels.size()).append(" group(s) configured\n");
            for (RdnsGroupPanel panel : rdnsGroupPanels) {
                String domain;
                if (panel.isCreateNewDomain()) {
                    String newDom = panel.getNewDomainName();
                    domain = (newDom != null && !newDom.isEmpty()) ? newDom + ".dedyn.io (new)" : "(not set)";
                } else {
                    String existing = panel.getDnsDomain();
                    domain = (existing != null && !existing.isEmpty()) ? existing : "(not set)";
                }
                String provider = panel.getDnsProvider() != null ? panel.getDnsProvider() : "none";
                rdnsSummary.append("  ").append(panel.getGroupName())
                        .append(": ").append(panel.getHostnamePattern())
                        .append(" -> ").append(provider)
                        .append(" / ").append(domain)
                        .append(" (").append(panel.getSelectedInstanceIds().size()).append(" instances)\n");
            }
            reviewContent.getChildren().add(createSummaryCard("RDNS Configuration",
                    rdnsSummary.toString().trim(),
                    "Wildcard A records + PTR records per-group after renewal",
                    FontAwesomeSolid.GLOBE, COLOR_SUCCESS));
        } else {
            reviewContent.getChildren().add(createSummaryCard("RDNS Configuration",
                    "Disabled", "PTR records will not be set",
                    FontAwesomeSolid.GLOBE, COLOR_TEXT_SUBTLE));
        }

        // SPF summary - show per-group DNS provider details
        if (spfEnabledCheck.isSelected() && !spfGroupPanels.isEmpty()) {
            StringBuilder groupsSummary = new StringBuilder();
            groupsSummary.append(spfGroupPanels.size()).append(" group(s) configured\n");
            for (SpfGroupPanel panel : spfGroupPanels) {
                String domain = panel.getDnsDomain() != null ? panel.getDnsDomain() : "not set";
                String provider = panel.getDnsProvider() != null ? panel.getDnsProvider() : "none";
                groupsSummary.append("  ").append(panel.getGroupName())
                        .append(" -> ").append(provider)
                        .append(" / ").append(domain).append("\n");
            }
            reviewContent.getChildren().add(createSummaryCard("SPF/DMARC",
                    groupsSummary.toString().trim(),
                    "TXT records created per-group after renewal",
                    FontAwesomeSolid.CERTIFICATE, COLOR_SUCCESS));
        } else {
            reviewContent.getChildren().add(createSummaryCard("SPF/DMARC",
                    "Disabled", "No SPF/DMARC records will be created",
                    FontAwesomeSolid.CERTIFICATE, COLOR_TEXT_SUBTLE));
        }

        // Timing summary
        reviewContent.getChildren().add(createSummaryCard("Timing",
                "Concurrency: " + concurrencySpinner.getValue() + " parallel",
                "Release wait: " + releaseWaitSpinner.getValue() + "s, Retry: " + retryAttemptsSpinner.getValue() + "x",
                FontAwesomeSolid.CLOCK, COLOR_PRIMARY));

        // Build operation preview
        StringBuilder preview = new StringBuilder();
        preview.append("=== IP RENEWAL OPERATION ===\n\n");
        preview.append("Instances to process:\n");

        for (InstanceRowData instance : instancesData) {
            if (instance.isSelected()) {
                preview.append("  - ").append(instance.getInstanceName())
                       .append(" (").append(instance.getIpCount()).append(" IPs)\n");
            }
        }

        preview.append("\nOperations per IP:\n");
        preview.append("  1. Release existing public IP\n");
        preview.append("  2. Wait ").append(releaseWaitSpinner.getValue()).append(" seconds\n");
        preview.append("  3. Allocate new Elastic IP\n");
        preview.append("  4. Associate to instance\n");
        if (rdnsEnabledCheck.isSelected()) {
            preview.append("  5. Set PTR record\n");
        }
        if (spfEnabledCheck.isSelected()) {
            preview.append("  6. Update SPF/DMARC records\n");
        }

        operationPreview.setText(preview.toString());

        // Calculate estimated execution time
        calculateEstimatedTime(totalIps);
    }

    private void calculateEstimatedTime(long totalIps) {
        if (totalIps == 0) {
            estimatedTimeLabel.setText("No IPs selected");
            return;
        }

        int concurrency = concurrencySpinner.getValue();
        int releaseWait = releaseWaitSpinner.getValue();
        int batchDelay = batchDelaySpinner.getValue();
        int dnsPropagation = dnsPropagationSpinner.getValue();

        // Phases run in parallel batches. Each batch = ceil(totalIps / concurrency) rounds.
        long batches = (totalIps + concurrency - 1) / concurrency;
        int apiCallPerIp = 3; // ~3s per IP for API calls (disassociate + release/allocate/associate)

        // Phase 1: RDNS removal (parallel) + DNS propagation wait (once)
        long phase1 = 0;
        if (rdnsEnabledCheck.isSelected()) {
            phase1 = batches * (apiCallPerIp + batchDelay) + dnsPropagation;
        }

        // Phase 2: Release (parallel)
        long phase2 = batches * (apiCallPerIp + batchDelay);

        // Phase 3: Wait (once, between release and allocate)
        long phase3 = releaseWait;

        // Phase 4: Allocate + A records (parallel) + DNS propagation wait for A records
        long phase4 = batches * (apiCallPerIp + batchDelay);
        if (rdnsEnabledCheck.isSelected()) {
            phase4 += dnsPropagation; // A-record DNS propagation wait (same spinner value)
        }

        // Phase 5: Associate new IPs (parallel)
        long phase5 = batches * (apiCallPerIp + batchDelay);

        // Phase 6: RDNS PTR set (parallel)
        long phase6 = rdnsEnabledCheck.isSelected() ? batches * (apiCallPerIp + batchDelay) : 0;

        long totalSeconds = phase1 + phase2 + phase3 + phase4 + phase5 + phase6;

        String timeStr = formatDuration(totalSeconds);
        estimatedTimeLabel.setText(timeStr);
    }

    private String formatDuration(long totalSeconds) {
        long hours = totalSeconds / 3600;
        long minutes = (totalSeconds % 3600) / 60;
        long seconds = totalSeconds % 60;

        if (hours > 0) {
            return String.format("%dh %02dm %02ds", hours, minutes, seconds);
        } else if (minutes > 0) {
            return String.format("%dm %02ds", minutes, seconds);
        } else {
            return String.format("%ds", seconds);
        }
    }

    // ==================== HELPER METHODS ====================

    private HBox createInfoBanner(String message, String iconColor, String bgColor) {
        HBox banner = new HBox(12);
        banner.setAlignment(Pos.CENTER_LEFT);
        banner.setPadding(new Insets(12, 16, 12, 16));
        banner.setStyle("-fx-background-color: " + bgColor + "; -fx-background-radius: 6;");

        FontIcon icon = new FontIcon(FontAwesomeSolid.INFO_CIRCLE);
        icon.setIconSize(16);
        icon.setIconColor(Color.web(iconColor));

        Label label = new Label(message);
        label.setStyle("-fx-font-size: " + (int)AppTheme.FONT_SM + "px; -fx-text-fill: " + COLOR_TEXT + ";");
        label.setWrapText(true);
        HBox.setHgrow(label, Priority.ALWAYS);

        banner.getChildren().addAll(icon, label);
        return banner;
    }

    private VBox createFormSection(String title) {
        VBox section = new VBox(12);
        section.setPadding(new Insets(16));
        section.setStyle("-fx-background-color: " + COLOR_BACKGROUND_SUBTLE + "; " +
                "-fx-background-radius: 8; -fx-border-color: " + COLOR_BORDER + "; -fx-border-radius: 8;");

        Label header = new Label(title);
        header.setStyle("-fx-font-size: " + (int)AppTheme.FONT_BASE + "px; -fx-font-weight: bold; -fx-text-fill: " + COLOR_TEXT + ";");

        section.getChildren().add(header);
        return section;
    }

    private VBox createLabeledField(String label, Node control) {
        VBox field = new VBox(6);

        Label labelNode = new Label(label);
        labelNode.setStyle("-fx-font-size: " + (int)AppTheme.FONT_SM + "px; -fx-font-weight: 600; -fx-text-fill: " + COLOR_TEXT + ";");

        field.getChildren().addAll(labelNode, control);
        return field;
    }

    private HBox createFormFieldWithUnit(String label, Node control, String unit) {
        HBox row = new HBox(12);
        row.setAlignment(Pos.CENTER_LEFT);

        Label labelNode = new Label(label);
        labelNode.setStyle("-fx-font-size: " + (int)AppTheme.FONT_SM + "px; -fx-font-weight: 600; -fx-text-fill: " + COLOR_TEXT + ";");
        labelNode.setMinWidth(180);

        Label unitLabel = new Label(unit);
        unitLabel.setStyle("-fx-font-size: " + (int)AppTheme.FONT_SM + "px; -fx-text-fill: " + COLOR_TEXT_SUBTLE + ";");

        row.getChildren().addAll(labelNode, control, unitLabel);
        return row;
    }

    private void styleTextField(TextField field) {
        field.setStyle("-fx-font-size: " + (int)AppTheme.FONT_MD + "px; -fx-padding: 8 12; " +
                "-fx-background-color: " + AppTheme.surface() + "; -fx-border-color: " + COLOR_BORDER + "; " +
                "-fx-border-radius: 4; -fx-background-radius: 4;");
        field.setPrefHeight(36);
    }

    private Button createSmallButton(String text, FontAwesomeSolid icon) {
        Button btn = new Button(text);
        btn.setGraphic(createIcon(icon, 12, COLOR_TEXT_SUBTLE));
        btn.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-text-fill: " + COLOR_TEXT + "; " +
                "-fx-font-size: " + (int)AppTheme.FONT_SM + "px; -fx-padding: 6 12; -fx-background-radius: 4; " +
                "-fx-border-color: " + COLOR_BORDER + "; -fx-border-radius: 4;");
        btn.setMinWidth(Region.USE_PREF_SIZE);
        return btn;
    }

    private FontIcon createIcon(FontAwesomeSolid iconType, int size, String color) {
        FontIcon icon = new FontIcon(iconType);
        icon.setIconSize(size);
        icon.setIconColor(Color.web(color));
        return icon;
    }

    private VBox createSummaryCard(String title, String line1, String line2, FontAwesomeSolid icon, String color) {
        VBox card = new VBox(8);
        card.setPadding(new Insets(16));
        card.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-background-radius: 8; " +
                "-fx-border-color: " + COLOR_BORDER + "; -fx-border-radius: 8;");

        HBox header = new HBox(10);
        header.setAlignment(Pos.CENTER_LEFT);

        FontIcon cardIcon = new FontIcon(icon);
        cardIcon.setIconSize(18);
        cardIcon.setIconColor(Color.web(color));

        Label titleLabel = new Label(title);
        titleLabel.setStyle("-fx-font-size: " + (int)AppTheme.FONT_BASE + "px; -fx-font-weight: bold; -fx-text-fill: " + COLOR_TEXT + ";");

        header.getChildren().addAll(cardIcon, titleLabel);

        Label line1Label = new Label(line1);
        line1Label.setStyle("-fx-font-size: " + (int)AppTheme.FONT_MD + "px; -fx-text-fill: " + COLOR_TEXT + ";");

        Label line2Label = new Label(line2);
        line2Label.setStyle("-fx-font-size: " + (int)AppTheme.FONT_SM + "px; -fx-text-fill: " + COLOR_TEXT_SUBTLE + ";");

        card.getChildren().addAll(header, line1Label, line2Label);
        return card;
    }

    private void showValidationError(String title, String message) {
        DialogUtils.showWarning("Validation", title, message);
    }

    /**
     * Build the live results panel with a table showing per-IP status during execution.
     * Includes click-to-copy on cells, right-click context menu, and copy buttons.
     */
    private VBox buildLiveResultsPanel() {
        VBox panel = new VBox(0);
        panel.setStyle("-fx-background-color: " + COLOR_BACKGROUND + "; -fx-border-color: " + COLOR_BORDER +
                "; -fx-border-radius: 8; -fx-background-radius: 8;");

        // Header with title and copy buttons
        HBox header = new HBox(8);
        header.setAlignment(Pos.CENTER_LEFT);
        header.setPadding(new Insets(8, 12, 8, 12));
        header.setStyle("-fx-background-color: " + COLOR_BACKGROUND_SUBTLE +
                "; -fx-border-color: " + COLOR_BORDER + "; -fx-border-width: 0 0 1 0;" +
                " -fx-background-radius: 8 8 0 0;");

        FontIcon tableIcon = new FontIcon(FontAwesomeSolid.TABLE);
        tableIcon.setIconSize(12);
        tableIcon.setIconColor(Color.web(COLOR_PRIMARY));
        Label titleLabel = new Label("Live Results");
        titleLabel.setId("live-results-title");
        titleLabel.setStyle("-fx-font-size: " + (int)AppTheme.FONT_SM + "px; -fx-font-weight: bold; -fx-text-fill: " + COLOR_TEXT + ";");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button copyIpsBtn = new Button("Copy IPs");
        copyIpsBtn.setStyle("-fx-background-color: " + COLOR_BACKGROUND_SUBTLE + "; -fx-text-fill: " + COLOR_TEXT +
                "; -fx-font-size: " + (int)AppTheme.FONT_XXS + "px; -fx-padding: 3 8; -fx-background-radius: 4; -fx-cursor: hand;" +
                " -fx-border-color: " + COLOR_BORDER + "; -fx-border-radius: 4;");
        copyIpsBtn.setOnAction(e -> {
            String ips = liveResultsData.stream()
                    .filter(r -> r.getPublicIp() != null)
                    .map(OperationManager.ResultEntry::getPublicIp)
                    .collect(Collectors.joining("\n"));
            if (!ips.isEmpty()) copyToClipboardWithToast(ips, liveResultsData.size() + " IPs");
        });

        Button copyPtrsBtn = new Button("Copy PTRs");
        copyPtrsBtn.setStyle(copyIpsBtn.getStyle());
        copyPtrsBtn.setOnAction(e -> {
            String ptrs = liveResultsData.stream()
                    .filter(r -> r.getPtrHostname() != null && !r.getPtrHostname().startsWith("("))
                    .map(OperationManager.ResultEntry::getPtrHostname)
                    .collect(Collectors.joining("\n"));
            if (!ptrs.isEmpty()) copyToClipboardWithToast(ptrs, "PTR hostnames");
            else ToastNotification.info("No PTR records to copy");
        });

        Button copyAllBtn = new Button("Copy All");
        copyAllBtn.setStyle("-fx-background-color: " + COLOR_PRIMARY + "; -fx-text-fill: white;" +
                " -fx-font-size: " + (int)AppTheme.FONT_XXS + "px; -fx-padding: 3 8; -fx-background-radius: 4; -fx-cursor: hand;");
        copyAllBtn.setOnAction(e -> {
            StringBuilder sb = new StringBuilder();
            sb.append("Server\tPublic IP\tPrivate IP\tPTR Hostname\tSPF Domain\tPhase\tStatus\n");
            for (var r : liveResultsData) {
                sb.append(r.toCopyString()).append("\n");
            }
            copyToClipboardWithToast(sb.toString(), "all results");
        });

        // Collapse toggle for table
        Button collapseBtn = new Button("\u25bc");
        collapseBtn.setStyle("-fx-background-color: transparent; -fx-text-fill: " + COLOR_TEXT_SUBTLE +
                "; -fx-font-size: " + (int)AppTheme.FONT_SM + "px; -fx-cursor: hand; -fx-padding: 2 4;");

        header.getChildren().addAll(tableIcon, titleLabel, spacer, copyIpsBtn, copyPtrsBtn, copyAllBtn, collapseBtn);

        // Table
        liveResultsTable = new TableView<>(liveResultsData);
        liveResultsTable.setStyle("-fx-background-color: " + COLOR_BACKGROUND + ";");
        liveResultsTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        liveResultsTable.setPrefHeight(180);
        liveResultsTable.setMinHeight(100);
        liveResultsTable.getSelectionModel().setSelectionMode(javafx.scene.control.SelectionMode.MULTIPLE);

        // Click-to-copy cell factory
        javafx.util.Callback<TableColumn<OperationManager.ResultEntry, String>,
                TableCell<OperationManager.ResultEntry, String>> copyCell = col -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null || "--".equals(item)) {
                    setText(item); setStyle("-fx-text-fill: " + COLOR_TEXT_SUBTLE + "; -fx-font-size: " + (int)AppTheme.FONT_XS + "px;");
                    setOnMouseClicked(null); setCursor(null);
                } else {
                    setText(item);
                    setStyle("-fx-text-fill: " + COLOR_TEXT + "; -fx-font-size: " + (int)AppTheme.FONT_XS + "px; -fx-cursor: hand;");
                    setTooltip(new Tooltip("Click to copy: " + item));
                    setOnMouseClicked(ev -> copyToClipboardWithToast(item, "value"));
                }
            }
        };

        TableColumn<OperationManager.ResultEntry, String> srvCol = new TableColumn<>("Server");
        srvCol.setCellValueFactory(cd -> new SimpleStringProperty(cd.getValue().getServerName() != null ? cd.getValue().getServerName() : "--"));
        srvCol.setCellFactory(copyCell); srvCol.setPrefWidth(70);

        TableColumn<OperationManager.ResultEntry, String> newIpCol = new TableColumn<>("New IP");
        newIpCol.setCellValueFactory(cd -> new SimpleStringProperty(cd.getValue().getPublicIp() != null ? cd.getValue().getPublicIp() : "(pending)"));
        newIpCol.setCellFactory(copyCell); newIpCol.setPrefWidth(110);

        TableColumn<OperationManager.ResultEntry, String> privCol = new TableColumn<>("Private IP");
        privCol.setCellValueFactory(cd -> new SimpleStringProperty(cd.getValue().getPrivateIp() != null ? cd.getValue().getPrivateIp() : "--"));
        privCol.setCellFactory(copyCell); privCol.setPrefWidth(100);

        TableColumn<OperationManager.ResultEntry, String> ptrCol = new TableColumn<>("PTR Hostname");
        ptrCol.setCellValueFactory(cd -> new SimpleStringProperty(cd.getValue().getPtrHostname() != null ? cd.getValue().getPtrHostname() : "--"));
        ptrCol.setCellFactory(copyCell); ptrCol.setPrefWidth(150);

        TableColumn<OperationManager.ResultEntry, String> spfCol = new TableColumn<>("SPF Domain");
        spfCol.setCellValueFactory(cd -> {
            var r = cd.getValue();
            String spf = "";
            if (r.getSpfSubdomain() != null && r.getSpfDomain() != null)
                spf = r.getSpfSubdomain() + "." + r.getSpfDomain();
            else if (r.getSpfDomain() != null) spf = r.getSpfDomain();
            return new SimpleStringProperty(spf.isEmpty() ? "--" : spf);
        });
        spfCol.setCellFactory(copyCell); spfCol.setPrefWidth(140);

        TableColumn<OperationManager.ResultEntry, String> phaseCol = new TableColumn<>("Phase");
        phaseCol.setCellValueFactory(cd -> new SimpleStringProperty(cd.getValue().getPhase() != null ? cd.getValue().getPhase() : "..."));
        phaseCol.setPrefWidth(70);

        TableColumn<OperationManager.ResultEntry, String> statCol = new TableColumn<>("Status");
        statCol.setCellValueFactory(cd -> new SimpleStringProperty(cd.getValue().isSuccess() ? "OK" : (cd.getValue().getError() != null ? "FAILED" : "...")));
        statCol.setCellFactory(col -> new TableCell<>() {
            @Override protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) { setText(null); return; }
                setText(item);
                setStyle("-fx-font-weight: bold; -fx-font-size: " + (int)AppTheme.FONT_XS + "px; -fx-text-fill: " +
                        ("OK".equals(item) ? COLOR_SUCCESS : "FAILED".equals(item) ? AppTheme.DANGER : COLOR_TEXT_SUBTLE) + ";");
            }
        });
        statCol.setPrefWidth(50);

        liveResultsTable.getColumns().addAll(srvCol, newIpCol, privCol, ptrCol, spfCol, phaseCol, statCol);

        // Right-click context menu
        ContextMenu ctx = new ContextMenu();
        MenuItem copySelIp = new MenuItem("Copy Selected IP(s)");
        copySelIp.setOnAction(e -> {
            String ips = liveResultsTable.getSelectionModel().getSelectedItems().stream()
                    .filter(r -> r.getPublicIp() != null).map(OperationManager.ResultEntry::getPublicIp)
                    .collect(Collectors.joining("\n"));
            if (!ips.isEmpty()) copyToClipboardWithToast(ips, "selected IPs");
        });
        MenuItem copySelRow = new MenuItem("Copy Selected Row(s)");
        copySelRow.setOnAction(e -> {
            StringBuilder sb = new StringBuilder();
            for (var r : liveResultsTable.getSelectionModel().getSelectedItems()) {
                sb.append(r.toCopyString()).append("\n");
            }
            if (!sb.isEmpty()) copyToClipboardWithToast(sb.toString(), "selected rows");
        });
        ctx.getItems().addAll(copySelIp, copySelRow);
        liveResultsTable.setContextMenu(ctx);

        // Collapse toggle behavior
        collapseBtn.setOnAction(e -> {
            liveResultsTable.setVisible(!liveResultsTable.isVisible());
            liveResultsTable.setManaged(!liveResultsTable.isManaged());
            collapseBtn.setText(liveResultsTable.isVisible() ? "\u25bc" : "\u25b6");
        });

        panel.getChildren().addAll(header, liveResultsTable);
        return panel;
    }

    /**
     * Parse live execution log messages and add/update entries in the live results table.
     * Recognizes patterns like:
     *   "Allocated | ✓ 23/60 | 172.31.32.68 → 52.211.33.134"
     *   "Associated | ✓ 1/60 | 52.30.169.100 → 172.31.37.173"
     *   "PTR Set | ✓ 1/60 | mail-42.example.com → 52.211.33.134"
     */
    private void parseLiveResultFromMessage(String message) {
        if (message == null) return;

        // Pattern: "Allocated | ✓ N/M | privateIP → publicIP"
        if (message.contains("Allocated") && message.contains("\u2192")) {
            try {
                String[] parts = message.split("\\|");
                if (parts.length >= 3) {
                    String ipPart = parts[parts.length - 1].trim();
                    String[] ips = ipPart.split("\u2192|→");
                    if (ips.length == 2) {
                        String privateIp = ips[0].trim();
                        String publicIp = ips[1].trim();

                        // Find instance name from the message (e.g., "[ABS1]")
                        String serverName = extractInstanceFromMessage(message);

                        Platform.runLater(() -> {
                            var entry = new OperationManager.ResultEntry(serverName, publicIp, privateIp, true);
                            entry.setPhase("ALLOCATED");
                            liveResultsData.add(entry);
                            updateLiveResultsTitle();
                        });
                    }
                }
            } catch (Exception ignored) {}
        }
        // Pattern: "Associated | ✓ N/M | publicIP → privateIP"
        else if (message.contains("Associated") && message.contains("\u2192")) {
            try {
                String[] parts = message.split("\\|");
                if (parts.length >= 3) {
                    String ipPart = parts[parts.length - 1].trim();
                    String[] ips = ipPart.split("\u2192|→");
                    if (ips.length == 2) {
                        String publicIp = ips[0].trim();
                        String privateIp = ips[1].trim();

                        // Update existing entry if allocated already, or add new
                        Platform.runLater(() -> {
                            for (var existing : liveResultsData) {
                                if (publicIp.equals(existing.getPublicIp()) || privateIp.equals(existing.getPrivateIp())) {
                                    existing.setPhase("ASSOCIATED");
                                    liveResultsTable.refresh();
                                    updateLiveResultsTitle();
                                    return;
                                }
                            }
                            // New entry if not found
                            String serverName = extractInstanceFromMessage(message);
                            var entry = new OperationManager.ResultEntry(serverName, publicIp, privateIp, true);
                            entry.setPhase("ASSOCIATED");
                            liveResultsData.add(entry);
                            updateLiveResultsTitle();
                        });
                    }
                }
            } catch (Exception ignored) {}
        }
    }

    /**
     * Extract instance name from log message. Looks for [InstanceName] pattern.
     */
    private String extractInstanceFromMessage(String message) {
        if (message == null) return null;
        int start = message.indexOf('[');
        int end = message.indexOf(']');
        if (start >= 0 && end > start) {
            String candidate = message.substring(start + 1, end);
            // Filter out log level tags like INFO, WARN
            if (!candidate.equals("INFO") && !candidate.equals("WARN") && !candidate.equals("ERROR")) {
                return candidate;
            }
            // Try second bracket pair
            int start2 = message.indexOf('[', end + 1);
            int end2 = message.indexOf(']', start2 + 1);
            if (start2 >= 0 && end2 > start2) {
                candidate = message.substring(start2 + 1, end2);
                if (!candidate.equals("INFO") && !candidate.equals("WARN") && !candidate.equals("ERROR")) {
                    return candidate;
                }
            }
        }
        return null;
    }

    private void copyToClipboardWithToast(String text, String label) {
        javafx.scene.input.ClipboardContent cc = new javafx.scene.input.ClipboardContent();
        cc.putString(text);
        javafx.scene.input.Clipboard.getSystemClipboard().setContent(cc);
        ToastNotification.info("Copied " + label);
    }

    /**
     * Start the live results refresh timer. Call when execution begins.
     */
    private void startLiveResultsRefresh() {
        liveResultsData.clear();
        liveResultsContainer.setVisible(true);
        liveResultsContainer.setManaged(true);

        if (liveResultsRefresh != null) liveResultsRefresh.stop();
        liveResultsRefresh = new Timeline(new KeyFrame(Duration.millis(500), e -> {
            // Pull results from the running operation (background) or lastResult (foreground)
            if (currentOperation != null && currentOperation.hasResults()) {
                List<OperationManager.ResultEntry> current = currentOperation.getResults();
                if (current.size() != liveResultsData.size()) {
                    liveResultsData.setAll(current);
                    updateLiveResultsTitle();
                }
            }
        }));
        liveResultsRefresh.setCycleCount(Timeline.INDEFINITE);
        liveResultsRefresh.play();
    }

    private void stopLiveResultsRefresh() {
        if (liveResultsRefresh != null) liveResultsRefresh.stop();
    }

    private void updateLiveResultsTitle() {
        Label title = (Label) liveResultsContainer.lookup("#live-results-title");
        if (title != null) {
            long ok = liveResultsData.stream().filter(OperationManager.ResultEntry::isSuccess).count();
            long fail = liveResultsData.stream().filter(r -> r.getError() != null).count();
            long pending = liveResultsData.size() - ok - fail;
            title.setText("Live Results (" + liveResultsData.size() + " — " + ok + " ok" +
                    (fail > 0 ? ", " + fail + " failed" : "") +
                    (pending > 0 ? ", " + pending + " pending" : "") + ")");
        }
    }

    /**
     * Populate live results from foreground execution results (when not using background operation).
     */
    private void populateLiveResultsFromDetails(List<SecondaryIPRenewalService.IPRenewalDetail> details) {
        if (details == null) return;
        liveResultsData.clear();
        for (var detail : details) {
            var entry = new OperationManager.ResultEntry(
                    detail.instanceName, detail.newPublicIp, detail.privateIp, detail.success);
            if (detail.newRdns != null) {
                entry.setPtrHostname(detail.newRdns);
                int dot = detail.newRdns.indexOf('.');
                if (dot > 0) entry.setPtrDomain(detail.newRdns.substring(dot + 1));
            }
            entry.setSpfSubdomain(detail.spfSubdomain);
            entry.setSpfDomain(detail.spfDomain);
            entry.setPhase(detail.phase);
            if (detail.error != null) entry.setError(detail.error);

            // Enrich from DNS Registry
            if (vaultService != null && vaultService.getCurrentVault() != null) {
                var dnsRecords = vaultService.getCurrentVault().findDnsRecordsByServer(detail.instanceId);
                for (var dr : dnsRecords) {
                    if (entry.getPtrHostname() == null && dr.hasPtr()) {
                        entry.setPtrHostname("(prev) " + dr.getPtrHostname());
                        entry.setPtrDomain(dr.getPtrDomain());
                    }
                    if (entry.getSpfSubdomain() == null && dr.hasSpf()) {
                        entry.setSpfSubdomain(dr.getSpfSubdomain());
                        entry.setSpfDomain(dr.getSpfDomain());
                    }
                    break;
                }
            }

            liveResultsData.add(entry);
        }
        updateLiveResultsTitle();
    }

    private String generateRandomWord() {
        return RandomNameGenerator.getInstance().generate("SPF");
    }

    /**
     * Regenerate ALL hostname patterns across all existing RDNS groups.
     * Each group gets a fresh unique random word in its pattern field.
     */
    private void regenerateAllRdnsNames() {
        if (rdnsGroupPanels.isEmpty()) {
            ToastNotification.warning("No RDNS groups to regenerate");
            return;
        }
        int count = 0;
        for (RdnsGroupPanel panel : rdnsGroupPanels) {
            String fresh = RandomNameGenerator.getInstance().generate("RDNS:" + panel.getGroupName());
            // Preserve {ip_last}, {index} structure if present
            String current = panel.getHostnamePattern();
            if (current != null && current.contains("{ip_last}")) {
                panel.setHostnamePattern(fresh + "-{ip_last}");
            } else if (current != null && current.contains("{index}")) {
                panel.setHostnamePattern(fresh + "-{index}");
            } else {
                panel.setHostnamePattern(fresh);
            }
            // Flash feedback on the field
            com.agency.mtacontrol.util.DnsShortcodeProcessor.generateIntoField(
                    panel.getHostnamePatternField(), "RDNS");
            // Restore the pattern (generateIntoField sets a plain name, we want the pattern)
            if (current != null && current.contains("{ip_last}")) {
                panel.setHostnamePattern(fresh + "-{ip_last}");
            } else if (current != null && current.contains("{index}")) {
                panel.setHostnamePattern(fresh + "-{index}");
            }
            count++;
        }
        ToastNotification.success("Regenerated " + count + " RDNS hostname pattern(s)");
    }

    /**
     * Regenerate ALL SPF subdomain/record names across all existing SPF groups.
     * Each group gets a fresh unique random word.
     */
    private void regenerateAllSpfNames() {
        if (spfGroupPanels.isEmpty()) {
            ToastNotification.warning("No SPF groups to regenerate");
            return;
        }
        int count = 0;
        for (SpfGroupPanel panel : spfGroupPanels) {
            String fresh = RandomNameGenerator.getInstance().generate("SPF:" + panel.getGroupName());
            panel.setSubdomain(fresh);
            count++;
        }
        ToastNotification.success("Regenerated " + count + " SPF subdomain(s)");
    }

    /**
     * Auto-rotate all random name fields to fresh unique values.
     * Only rotates values that are empty or already in the used-names set.
     * Does NOT override values from DNS Registry suggestions.
     */
    private void autoRotateNames() {
        RandomNameGenerator gen = RandomNameGenerator.getInstance();

        // Rotate SPF subdomains
        for (SpfGroupPanel panel : spfGroupPanels) {
            String current = panel.getSubdomain();
            if (current == null || current.isBlank() || gen.isUsed(current)) {
                panel.setSubdomain(gen.generate("SPF:" + panel.getGroupName()));
            }
        }
    }

    /**
     * Creates a MenuButton dropdown with random pattern templates for hostname generation.
     */
    private MenuButton createRandomPatternMenuButton(TextField targetField) {
        FontIcon diceIcon = new FontIcon(FontAwesomeSolid.DICE);
        diceIcon.setIconSize(12);
        diceIcon.setIconColor(Color.WHITE);
        MenuButton menuBtn = new MenuButton("Random", diceIcon);
        menuBtn.setStyle("-fx-background-color: " + COLOR_SUCCESS + "; -fx-text-fill: white; " +
                "-fx-font-size: " + (int)AppTheme.FONT_XS + "px; -fx-font-weight: 600; -fx-padding: 4 10; " +
                "-fx-background-radius: 4; -fx-cursor: hand;");

        // Track last used template for regeneration
        final String[] lastTemplate = {"{random}-{ip_last}"};

        String[][] templates = {
                {"{random}-{ip_last}", "random + IP last octet"},
                {"mail-{random}", "mail- prefix + random"},
                {"{random}-{index}", "random + sequential index"},
                {"{random}", "random word only"},
                {"mail-{ip_last}", "mail- + IP last octet"},
                {"srv-{index}", "srv- + sequential index"},
                {"out-{random}", "out- prefix + random"},
                {"smtp-{random}", "smtp- prefix + random"},
                {"{random}-mx", "random + -mx suffix"},
                {"mx{index}-{random}", "mx + index + random"},
                {"{random}{ip_last}", "random + IP (no separator)"},
                {"relay-{random}", "relay- prefix + random"}
        };

        for (String[] tmpl : templates) {
            MenuItem item = new MenuItem(tmpl[0] + "  —  " + tmpl[1]);
            final String pattern = tmpl[0];
            item.setOnAction(e -> {
                lastTemplate[0] = pattern;
                String word = generateRandomWord();
                targetField.setText(pattern.replace("{random}", word));
            });
            menuBtn.getItems().add(item);
        }

        menuBtn.getItems().add(new SeparatorMenuItem());

        MenuItem regenerate = new MenuItem("Regenerate");
        FontIcon refreshIcon = new FontIcon(FontAwesomeSolid.SYNC_ALT);
        refreshIcon.setIconSize(12);
        regenerate.setGraphic(refreshIcon);
        regenerate.setOnAction(e -> {
            String word = generateRandomWord();
            targetField.setText(lastTemplate[0].replace("{random}", word));
        });
        menuBtn.getItems().add(regenerate);

        return menuBtn;
    }

    // ==================== DATA CLASSES ====================

    private static class RdnsConfig {
        boolean enabled = false;
        String pattern = "mail-{ip_last}";
        String domain;
        String provider = "DeSec";
        String account;
        int startIndex = 1;
    }

    private static class TimingConfig {
        int maxConcurrent = 10;
        int batchDelay = 1;
        int releaseWait = 15;
        int dnsPropagation = 5;
        int retryAttempts = 3;
        int retryDelay = 2;
    }

    private static class SpfConfig {
        boolean enabled = false;
        List<SpfGroupConfig> groups = new ArrayList<>();
    }

    public static class SpfGroupConfig {
        public String name;
        public String subdomain;
        public String spfPolicy = "-all";
        public String dmarcPolicy = "quarantine";
        public String dmarcEmail;
        public List<String> instanceIds = new ArrayList<>();
        // Per-group DNS provider for SPF/DMARC TXT records (independent from RDNS)
        public String dnsProvider = "DeSec";
        public String dnsAccount;
        public String dnsDomain;
        // Wipe existing A and TXT records from domain before creating new ones
        public boolean wipeOldRecords = false;
    }

    public static class RdnsGroupConfig {
        public String name;
        public String hostnamePattern = "mail-{ip_last}";
        public int startIndex = 1;
        public List<String> instanceIds = new ArrayList<>();
        public String dnsProvider = "DeSec";
        public String dnsAccount;
        public String dnsDomain;
        public boolean createNewDomain = false;
        public String newDomainName;
        public boolean useWildcard = false;
        public boolean manualDomain = false;
        public String manualDomainValue = "";
    }

    /**
     * Load saved SPF groups from vault settings.
     */
    private List<SpfGroupConfig> loadSavedSpfGroups(Vault.Settings settings) {
        List<SpfGroupConfig> groups = new ArrayList<>();
        if (settings == null) return groups;

        String json = settings.getSavedSpfGroups();
        if (json == null || json.isEmpty()) return groups;

        try {
            com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
            com.fasterxml.jackson.core.type.TypeReference<List<SpfGroupConfig>> typeRef =
                    new com.fasterxml.jackson.core.type.TypeReference<>() {};
            groups = mapper.readValue(json, typeRef);
        } catch (Exception e) {
            log.warn("Failed to load saved SPF groups", e);
        }
        return groups;
    }

    private List<RdnsGroupConfig> loadSavedRdnsGroups(Vault.Settings settings) {
        List<RdnsGroupConfig> groups = new ArrayList<>();
        if (settings == null) return groups;

        String json = settings.getSavedRdnsGroups();
        if (json == null || json.isEmpty()) return groups;

        try {
            com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
            com.fasterxml.jackson.core.type.TypeReference<List<RdnsGroupConfig>> typeRef =
                    new com.fasterxml.jackson.core.type.TypeReference<>() {};
            groups = mapper.readValue(json, typeRef);
        } catch (Exception e) {
            log.warn("Failed to load saved RDNS groups", e);
        }
        return groups;
    }

    /**
     * Instance row data for the selection table.
     */
    public static class InstanceRowData {
        private final BooleanProperty selected = new SimpleBooleanProperty(false);
        private final SimpleStringProperty instanceId;
        private final SimpleStringProperty instanceName;
        private final SimpleIntegerProperty ipCount;
        private final SimpleIntegerProperty rdnsCount;
        private final SimpleStringProperty ipsPreview;
        private final List<SecondaryIPInfo> ips;

        public InstanceRowData(List<SecondaryIPInfo> ips) {
            this.ips = ips;
            SecondaryIPInfo first = ips.get(0);
            this.instanceId = new SimpleStringProperty(first.instanceId);
            this.instanceName = new SimpleStringProperty(first.instanceName);
            this.ipCount = new SimpleIntegerProperty(ips.size());
            this.rdnsCount = new SimpleIntegerProperty((int) ips.stream().filter(ip -> ip.hasRdns).count());

            long withPublicIp = ips.stream().filter(ip -> ip.hasPublicIp).count();
            long withoutPublicIp = ips.size() - withPublicIp;

            // Build detailed preview showing all public IPs
            StringBuilder previewBuilder = new StringBuilder();

            if (withPublicIp > 0) {
                // Show up to 4 public IPs
                List<String> publicIps = ips.stream()
                        .filter(ip -> ip.hasPublicIp)
                        .map(ip -> ip.publicIp)
                        .limit(4)
                        .collect(Collectors.toList());

                previewBuilder.append(String.join(", ", publicIps));
                if (withPublicIp > 4) {
                    previewBuilder.append(" (+").append(withPublicIp - 4).append(" more)");
                }
            }

            if (withoutPublicIp > 0) {
                if (previewBuilder.length() > 0) {
                    previewBuilder.append(" | ");
                }
                previewBuilder.append(withoutPublicIp).append(" w/o public IP");
            }

            if (previewBuilder.length() == 0) {
                previewBuilder.append("(no public IPs attached)");
            }

            this.ipsPreview = new SimpleStringProperty(previewBuilder.toString());
        }

        public BooleanProperty selectedProperty() { return selected; }
        public boolean isSelected() { return selected.get(); }
        public void setSelected(boolean value) { selected.set(value); }

        public SimpleStringProperty instanceIdProperty() { return instanceId; }
        public String getInstanceId() { return instanceId.get(); }

        public SimpleStringProperty instanceNameProperty() { return instanceName; }
        public String getInstanceName() { return instanceName.get(); }

        public SimpleIntegerProperty ipCountProperty() { return ipCount; }
        public int getIpCount() { return ipCount.get(); }

        public SimpleIntegerProperty rdnsCountProperty() { return rdnsCount; }
        public int getRdnsCount() { return rdnsCount.get(); }

        public SimpleStringProperty ipsPreviewProperty() { return ipsPreview; }
        public String getIpsPreview() { return ipsPreview.get(); }

        public List<SecondaryIPInfo> getIps() { return ips; }
    }

    /**
     * Panel for configuring an RDNS group with DNS provider, hostname pattern, and instance list.
     */
    private class RdnsGroupPanel extends VBox {
        private Runnable onRemove;
        private TextField groupNameField;
        private TextField hostnamePatternField;
        private Spinner<Integer> startIndexSpinner;
        private Label rdnsPreviewLabel;
        private Label hostnameValidationLabel;
        private ComboBox<String> groupDnsProviderCombo;
        private ComboBox<String> groupDnsAccountCombo;
        private ComboBox<String> groupDnsDomainCombo;
        private RadioButton useExistingDomainRb;
        private RadioButton createNewDomainRb;
        private TextField newDomainField;
        private RadioButton manualDomainRb;
        private TextField manualDomainField;
        private CheckBox wildcardCheck;
        private VBox dnsProviderSection;
        private ListView<String> instanceListView;
        private ObservableList<String> selectedInstanceIds;
        private Label countLabel;

        public RdnsGroupPanel(String groupName, ObservableList<InstanceRowData> allInstances) {
            super(AppTheme.SPACING_MD);
            setPadding(new Insets(AppTheme.SPACING_LG));
            setStyle(String.format("-fx-background-color: %s; -fx-background-radius: %.0f; -fx-border-color: %s; -fx-border-radius: %.0f;",
                    AppTheme.surface(), AppTheme.RADIUS_XL, AppTheme.border(), AppTheme.RADIUS_XL));

            selectedInstanceIds = FXCollections.observableArrayList();

            // ── HEADER ──────────────────────────────────────────────
            HBox header = new HBox(AppTheme.SPACING_MD);
            header.setAlignment(Pos.CENTER_LEFT);

            Label groupLabel = new Label("Group:");
            groupLabel.setStyle(String.format("-fx-font-size: %.0fpx; -fx-font-weight: %s; -fx-text-fill: %s;",
                    AppTheme.FONT_SM, AppTheme.FONT_WEIGHT_SEMIBOLD, AppTheme.textPrimary()));

            groupNameField = new TextField(groupName);
            groupNameField.setStyle(String.format("-fx-font-size: %.0fpx; -fx-font-weight: %s;",
                    AppTheme.FONT_BASE, AppTheme.FONT_WEIGHT_BOLD));
            groupNameField.setPrefWidth(200);

            Region headerSpacer = new Region();
            HBox.setHgrow(headerSpacer, Priority.ALWAYS);

            Button saveGroupBtn = new Button();
            saveGroupBtn.setGraphic(createIcon(FontAwesomeSolid.SAVE, 12, AppTheme.PRIMARY));
            saveGroupBtn.setStyle("-fx-background-color: transparent; -fx-cursor: hand;");
            saveGroupBtn.setTooltip(new Tooltip("Save this group configuration"));
            saveGroupBtn.setOnAction(e -> saveGroupConfig());

            Button loadGroupBtn = new Button();
            loadGroupBtn.setGraphic(createIcon(FontAwesomeSolid.FOLDER_OPEN, 12, AppTheme.textSecondary()));
            loadGroupBtn.setStyle("-fx-background-color: transparent; -fx-cursor: hand;");
            loadGroupBtn.setTooltip(new Tooltip("Load saved group configuration"));
            loadGroupBtn.setOnAction(e -> loadGroupConfig(allInstances));

            Button removeBtn = new Button();
            removeBtn.setGraphic(createIcon(FontAwesomeSolid.TIMES, 14, AppTheme.DANGER));
            removeBtn.setStyle("-fx-background-color: transparent; -fx-cursor: hand;");
            removeBtn.setTooltip(new Tooltip("Remove this group"));
            removeBtn.setOnAction(e -> { if (onRemove != null) onRemove.run(); });

            header.getChildren().addAll(groupLabel, groupNameField, headerSpacer, saveGroupBtn, loadGroupBtn, removeBtn);

            // ── DNS PROVIDER SECTION ────────────────────────────────
            VBox dnsSection = StyleUtils.createSectionBox("DNS Provider", FontAwesomeSolid.GLOBE);

            // Provider + Account row (hidden when manual domain)
            dnsProviderSection = new VBox(AppTheme.SPACING_SM);

            HBox providerRow = new HBox(AppTheme.SPACING_MD);
            providerRow.setAlignment(Pos.CENTER_LEFT);

            Label provLabel = new Label("Provider:");
            provLabel.setMinWidth(100);
            provLabel.setStyle(String.format("-fx-font-size: %.0fpx; -fx-text-fill: %s;",
                    AppTheme.FONT_SM, AppTheme.textPrimary()));

            groupDnsProviderCombo = new ComboBox<>();
            groupDnsProviderCombo.getItems().addAll("DeSec", "Cloudflare", "Namecheap", "GoDaddy");
            groupDnsProviderCombo.setValue("DeSec");
            groupDnsProviderCombo.setPrefWidth(160);
            groupDnsProviderCombo.setStyle(String.format("-fx-font-size: %.0fpx;", AppTheme.FONT_SM));
            groupDnsProviderCombo.setOnAction(e -> {
                loadDnsAccountsInto(groupDnsProviderCombo.getValue(), groupDnsAccountCombo);
                groupDnsDomainCombo.getItems().clear();
                updatePreview();
            });

            Label accLabel = new Label("Account:");
            accLabel.setStyle(String.format("-fx-font-size: %.0fpx; -fx-text-fill: %s;",
                    AppTheme.FONT_SM, AppTheme.textPrimary()));

            groupDnsAccountCombo = new ComboBox<>();
            groupDnsAccountCombo.setPromptText("Select account");
            groupDnsAccountCombo.setPrefWidth(200);
            groupDnsAccountCombo.setStyle(String.format("-fx-font-size: %.0fpx;", AppTheme.FONT_SM));
            groupDnsAccountCombo.setOnAction(e -> {
                loadDnsDomainsInto(groupDnsProviderCombo.getValue(), groupDnsAccountCombo.getValue(), groupDnsDomainCombo, null);
                updatePreview();
            });

            providerRow.getChildren().addAll(provLabel, groupDnsProviderCombo, accLabel, groupDnsAccountCombo);
            dnsProviderSection.getChildren().add(providerRow);

            // Separator between provider and domain selection
            Region dnsSep = StyleUtils.createSeparator();

            // Domain selection label
            Label domainLabel = new Label("Domain Selection");
            domainLabel.setStyle(String.format("-fx-font-size: %.0fpx; -fx-font-weight: %s; -fx-text-fill: %s;",
                    AppTheme.FONT_SM, AppTheme.FONT_WEIGHT_SEMIBOLD, AppTheme.textPrimary()));

            // Domain toggle group
            ToggleGroup domainToggle = new ToggleGroup();

            // Existing domain row
            HBox existingRow = new HBox(AppTheme.SPACING_SM);
            existingRow.setAlignment(Pos.CENTER_LEFT);

            useExistingDomainRb = new RadioButton("Use existing domain");
            useExistingDomainRb.setToggleGroup(domainToggle);
            useExistingDomainRb.setSelected(true);
            useExistingDomainRb.setStyle(String.format("-fx-font-size: %.0fpx; -fx-text-fill: %s;", AppTheme.FONT_SM, AppTheme.textPrimary()));
            useExistingDomainRb.setMinWidth(160);

            groupDnsDomainCombo = new ComboBox<>();
            groupDnsDomainCombo.setPromptText("Select domain");
            groupDnsDomainCombo.setPrefWidth(260);
            groupDnsDomainCombo.setStyle(String.format("-fx-font-size: %.0fpx;", AppTheme.FONT_SM));
            groupDnsDomainCombo.setOnAction(e -> updatePreview());

            existingRow.getChildren().addAll(useExistingDomainRb, groupDnsDomainCombo);

            // Create new domain row
            HBox newRow = new HBox(AppTheme.SPACING_SM);
            newRow.setAlignment(Pos.CENTER_LEFT);

            createNewDomainRb = new RadioButton("Create new domain");
            createNewDomainRb.setToggleGroup(domainToggle);
            createNewDomainRb.setStyle(String.format("-fx-font-size: %.0fpx; -fx-text-fill: %s;", AppTheme.FONT_SM, AppTheme.textPrimary()));
            createNewDomainRb.setMinWidth(160);

            newDomainField = new TextField();
            com.agency.mtacontrol.util.DnsShortcodeProcessor.attach(newDomainField, "DOMAIN");
            newDomainField.setPromptText("new-domain-name");
            newDomainField.setPrefWidth(180);
            newDomainField.setDisable(true);

            Button randomNewDomainBtn = new Button();
            FontIcon randomNewDomainIcon = new FontIcon(FontAwesomeSolid.DICE);
            randomNewDomainIcon.setIconSize(11);
            randomNewDomainIcon.setIconColor(Color.WHITE);
            randomNewDomainBtn.setGraphic(randomNewDomainIcon);
            randomNewDomainBtn.setStyle("-fx-background-color: " + AppTheme.SUCCESS + "; -fx-text-fill: white; " +
                    "-fx-font-size: 10px; -fx-padding: 4 8; -fx-background-radius: 4; -fx-cursor: hand;");
            randomNewDomainBtn.setTooltip(new Tooltip("Generate random domain name"));
            randomNewDomainBtn.setDisable(true);
            randomNewDomainBtn.setOnAction(e -> newDomainField.setText(RandomNameGenerator.getInstance().generate()));
            newDomainField.disabledProperty().addListener((obs, wasDisabled, isDisabled) -> randomNewDomainBtn.setDisable(isDisabled));

            Label dedynSuffix = new Label(".dedyn.io");
            dedynSuffix.setStyle(String.format("-fx-font-size: %.0fpx; -fx-text-fill: %s;",
                    AppTheme.FONT_SM, AppTheme.textSecondary()));

            newRow.getChildren().addAll(createNewDomainRb, newDomainField, randomNewDomainBtn, dedynSuffix);

            // Manual domain row
            HBox manualRow = new HBox(AppTheme.SPACING_SM);
            manualRow.setAlignment(Pos.CENTER_LEFT);

            manualDomainRb = new RadioButton("Manual domain");
            manualDomainRb.setToggleGroup(domainToggle);
            manualDomainRb.setStyle(String.format("-fx-font-size: %.0fpx; -fx-text-fill: %s;", AppTheme.FONT_SM, AppTheme.textPrimary()));
            manualDomainRb.setMinWidth(160);

            manualDomainField = new TextField();
            manualDomainField.setPromptText("mail.example.com");
            manualDomainField.setPrefWidth(260);
            manualDomainField.setStyle(String.format("-fx-font-size: %.0fpx;", AppTheme.FONT_SM));
            manualDomainField.setDisable(true);
            manualDomainField.textProperty().addListener((obs, old, val) -> updatePreview());

            Button randomManualDomainBtn = new Button();
            FontIcon randomManualIcon = new FontIcon(FontAwesomeSolid.DICE);
            randomManualIcon.setIconSize(11);
            randomManualIcon.setIconColor(Color.WHITE);
            randomManualDomainBtn.setGraphic(randomManualIcon);
            randomManualDomainBtn.setStyle("-fx-background-color: " + AppTheme.SUCCESS + "; -fx-text-fill: white; " +
                    "-fx-font-size: 10px; -fx-padding: 4 8; -fx-background-radius: 4; -fx-cursor: hand;");
            randomManualDomainBtn.setTooltip(new Tooltip("Generate random domain name"));
            randomManualDomainBtn.setDisable(true);
            randomManualDomainBtn.setOnAction(e -> manualDomainField.setText(RandomNameGenerator.getInstance().generateFullDomain()));
            manualDomainField.disabledProperty().addListener((obs, wasDisabled, isDisabled) -> randomManualDomainBtn.setDisable(isDisabled));

            Label manualHint = new Label("(DNS managed externally)");
            manualHint.setStyle(String.format("-fx-font-size: %.0fpx; -fx-text-fill: %s;",
                    AppTheme.FONT_XXS, AppTheme.textTertiary()));

            manualRow.getChildren().addAll(manualDomainRb, manualDomainField, randomManualDomainBtn, manualHint);

            // Domain toggle listeners
            useExistingDomainRb.selectedProperty().addListener((obs, old, val) -> {
                groupDnsDomainCombo.setDisable(!val);
                newDomainField.setDisable(true);
                manualDomainField.setDisable(true);
                dnsProviderSection.setVisible(true);
                dnsProviderSection.setManaged(true);
                updatePreview();
            });
            createNewDomainRb.selectedProperty().addListener((obs, old, val) -> {
                groupDnsDomainCombo.setDisable(true);
                newDomainField.setDisable(!val);
                manualDomainField.setDisable(true);
                dnsProviderSection.setVisible(true);
                dnsProviderSection.setManaged(true);
                updatePreview();
            });
            manualDomainRb.selectedProperty().addListener((obs, old, val) -> {
                groupDnsDomainCombo.setDisable(true);
                newDomainField.setDisable(true);
                manualDomainField.setDisable(!val);
                dnsProviderSection.setVisible(!val);
                dnsProviderSection.setManaged(!val);
                updatePreview();
            });

            // Wildcard checkbox
            wildcardCheck = new CheckBox("Use wildcard A record (*.domain)");
            wildcardCheck.setStyle(String.format("-fx-font-size: %.0fpx; -fx-text-fill: %s;", AppTheme.FONT_XS, AppTheme.textPrimary()));
            wildcardCheck.setSelected(false);
            wildcardCheck.setTooltip(new Tooltip("Batch all IPs into a single wildcard record.\nDisable for providers that don't support batch A records."));

            // Assemble DNS section
            dnsSection.getChildren().addAll(dnsProviderSection, dnsSep, domainLabel, existingRow, newRow, manualRow, wildcardCheck);

            // Auto-load accounts for the default provider
            Platform.runLater(() -> loadDnsAccountsInto(groupDnsProviderCombo.getValue(), groupDnsAccountCombo));

            // ── HOSTNAME PATTERN SECTION ────────────────────────────
            VBox patternSection = StyleUtils.createSectionBox("Hostname Pattern", FontAwesomeSolid.EDIT);

            HBox patternRow = new HBox(AppTheme.SPACING_SM);
            patternRow.setAlignment(Pos.CENTER_LEFT);

            Label patLabel = new Label("Pattern:");
            patLabel.setMinWidth(70);
            patLabel.setStyle(String.format("-fx-font-size: %.0fpx; -fx-text-fill: %s;",
                    AppTheme.FONT_SM, AppTheme.textPrimary()));

            // Auto-fill with fresh random name + {ip_last} pattern
            String autoPattern = RandomNameGenerator.getInstance().generate("RDNS") + "-{ip_last}";
            hostnamePatternField = new TextField(autoPattern);
            hostnamePatternField.setPrefWidth(220);
            hostnamePatternField.setStyle(String.format("-fx-font-size: %.0fpx;", AppTheme.FONT_SM));
            com.agency.mtacontrol.util.DnsShortcodeProcessor.attach(hostnamePatternField, "RDNS");
            hostnamePatternField.textProperty().addListener((obs, old, val) -> {
                validatePattern(val);
                updatePreview();
            });

            MenuButton randomBtn = createRandomPatternMenuButton(hostnamePatternField);

            Label startIdxLabel = new Label("Start Index:");
            startIdxLabel.setStyle(String.format("-fx-font-size: %.0fpx; -fx-text-fill: %s;",
                    AppTheme.FONT_SM, AppTheme.textPrimary()));

            startIndexSpinner = new Spinner<>(1, 10000, 1);
            startIndexSpinner.setEditable(true);
            startIndexSpinner.setPrefWidth(80);

            patternRow.getChildren().addAll(patLabel, hostnamePatternField, randomBtn, startIdxLabel, startIndexSpinner);

            rdnsPreviewLabel = new Label("Preview: mail-123.example.dedyn.io");
            rdnsPreviewLabel.setStyle(String.format("-fx-font-size: %.0fpx; -fx-font-style: italic; -fx-text-fill: %s;",
                    AppTheme.FONT_XS, AppTheme.textSecondary()));

            hostnameValidationLabel = new Label();
            hostnameValidationLabel.setVisible(false);
            hostnameValidationLabel.setManaged(false);

            Label patternDesc = new Label("Variables: {ip_last} = last octet, {index} = sequential number, {random} = random word");
            patternDesc.setStyle(String.format("-fx-font-size: %.0fpx; -fx-text-fill: %s;",
                    AppTheme.FONT_XXS, AppTheme.textTertiary()));

            patternSection.getChildren().addAll(patternRow, rdnsPreviewLabel, hostnameValidationLabel, patternDesc);

            // ── INSTANCES SECTION ───────────────────────────────────
            VBox instanceSection = StyleUtils.createSectionBox("Instances", FontAwesomeSolid.SERVER);

            HBox instanceContent = new HBox(AppTheme.SPACING_MD);

            instanceListView = new ListView<>(selectedInstanceIds);
            instanceListView.setPrefHeight(120);
            instanceListView.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
            instanceListView.setCellFactory(lv -> new ListCell<>() {
                @Override
                protected void updateItem(String instanceId, boolean empty) {
                    super.updateItem(instanceId, empty);
                    if (empty || instanceId == null) {
                        setText(null);
                    } else {
                        InstanceRowData inst = allInstances.stream()
                                .filter(i -> i.getInstanceId().equals(instanceId))
                                .findFirst().orElse(null);
                        if (inst != null) {
                            setText(inst.getInstanceName() + " (" + inst.getIpCount() + " IPs)");
                        } else {
                            setText(instanceId);
                        }
                    }
                }
            });
            HBox.setHgrow(instanceListView, Priority.ALWAYS);

            VBox buttonBox = new VBox(AppTheme.SPACING_XS);
            buttonBox.setAlignment(Pos.TOP_CENTER);
            buttonBox.setPrefWidth(90);

            Button addInstanceBtn = new Button("\u2190 Add");
            addInstanceBtn.setStyle(String.format("-fx-font-size: %.0fpx; -fx-padding: 4 10;", AppTheme.FONT_XS));
            addInstanceBtn.setMaxWidth(Double.MAX_VALUE);
            addInstanceBtn.setTooltip(new Tooltip("Add instances to this group"));
            addInstanceBtn.setOnAction(e -> showAddInstanceDialog(allInstances));

            Button removeInstanceBtn = new Button("Remove \u2192");
            removeInstanceBtn.setStyle(String.format("-fx-font-size: %.0fpx; -fx-padding: 4 10;", AppTheme.FONT_XS));
            removeInstanceBtn.setMaxWidth(Double.MAX_VALUE);
            removeInstanceBtn.setTooltip(new Tooltip("Remove selected instances"));
            removeInstanceBtn.setOnAction(e -> {
                List<String> selected = new ArrayList<>(instanceListView.getSelectionModel().getSelectedItems());
                selectedInstanceIds.removeAll(selected);
            });

            Button moveToBtn = new Button("Move to...");
            moveToBtn.setStyle(String.format("-fx-font-size: %.0fpx; -fx-padding: 4 10;", AppTheme.FONT_XS));
            moveToBtn.setMaxWidth(Double.MAX_VALUE);
            moveToBtn.setTooltip(new Tooltip("Move selected instances to another RDNS group"));
            moveToBtn.setOnAction(e -> showMoveToDialog());

            Button addAllBtn = new Button("Add All");
            addAllBtn.setStyle(String.format("-fx-font-size: %.0fpx; -fx-padding: 4 10;", AppTheme.FONT_XS));
            addAllBtn.setMaxWidth(Double.MAX_VALUE);
            addAllBtn.setTooltip(new Tooltip("Add all selected instances from step 1"));
            addAllBtn.setOnAction(e -> {
                for (InstanceRowData inst : allInstances) {
                    if (inst.isSelected() && !selectedInstanceIds.contains(inst.getInstanceId())) {
                        selectedInstanceIds.add(inst.getInstanceId());
                    }
                }
            });

            buttonBox.getChildren().addAll(addInstanceBtn, removeInstanceBtn, moveToBtn, new Separator(), addAllBtn);

            instanceContent.getChildren().addAll(instanceListView, buttonBox);

            countLabel = new Label("0 instance(s)");
            countLabel.setStyle(String.format("-fx-font-size: %.0fpx; -fx-text-fill: %s;",
                    AppTheme.FONT_XS, AppTheme.textTertiary()));
            selectedInstanceIds.addListener((javafx.collections.ListChangeListener<String>) c ->
                    countLabel.setText(selectedInstanceIds.size() + " instance(s)"));

            instanceSection.getChildren().addAll(instanceContent, countLabel);

            getChildren().addAll(header, dnsSection, patternSection, instanceSection);
        }

        private void updatePreview() {
            String pattern = hostnamePatternField.getText();
            String domain;
            if (createNewDomainRb.isSelected()) {
                String nd = newDomainField.getText();
                domain = (nd != null && !nd.isEmpty()) ? nd + ".dedyn.io" : "example.dedyn.io";
            } else {
                domain = groupDnsDomainCombo.getValue();
            }
            if (domain == null || domain.isEmpty()) domain = "example.dedyn.io";

            String preview = pattern
                    .replace("{ip_last}", "123")
                    .replace("{index}", String.valueOf(startIndexSpinner.getValue()))
                    .replace("{random}", "fluxwolf");
            rdnsPreviewLabel.setText("Preview: " + preview + "." + domain);
        }

        private void validatePattern(String pattern) {
            if (pattern == null || pattern.isEmpty()) {
                hostnameValidationLabel.setText("Pattern cannot be empty");
                hostnameValidationLabel.setStyle(String.format("-fx-font-size: %.0fpx; -fx-text-fill: %s; -fx-font-weight: %s;",
                        AppTheme.FONT_XS, AppTheme.DANGER, AppTheme.FONT_WEIGHT_BOLD));
                hostnameValidationLabel.setVisible(true);
                hostnameValidationLabel.setManaged(true);
                return;
            }

            String stripped = pattern.replaceAll("\\{[^}]+\\}", "");
            if (!stripped.matches("[a-zA-Z0-9\\-_.]*")) {
                hostnameValidationLabel.setText("Invalid characters. Use: a-z, 0-9, hyphens, underscores, dots");
                hostnameValidationLabel.setStyle(String.format("-fx-font-size: %.0fpx; -fx-text-fill: %s; -fx-font-weight: %s;",
                        AppTheme.FONT_XS, AppTheme.DANGER, AppTheme.FONT_WEIGHT_BOLD));
                hostnameValidationLabel.setVisible(true);
                hostnameValidationLabel.setManaged(true);
                return;
            }

            boolean hasPlaceholder = pattern.contains("{ip}") || pattern.contains("{ip_last}") ||
                    pattern.contains("{index}") || pattern.contains("{n}") || pattern.contains("{random}");
            if (!hasPlaceholder) {
                hostnameValidationLabel.setText("Tip: Add {ip_last}, {index}, or {random} to make hostnames unique.");
                hostnameValidationLabel.setStyle(String.format("-fx-font-size: %.0fpx; -fx-text-fill: %s;",
                        AppTheme.FONT_XS, AppTheme.WARNING));
                hostnameValidationLabel.setVisible(true);
                hostnameValidationLabel.setManaged(true);
                return;
            }

            hostnameValidationLabel.setVisible(false);
            hostnameValidationLabel.setManaged(false);
        }

        private void saveGroupConfig() {
            if (vaultService == null) {
                DialogUtils.showWarning("Not Available", "Vault Required", "Please unlock a vault to save group configurations.");
                return;
            }

            Vault vault = vaultService.getCurrentVault();
            if (vault == null) return;

            RdnsGroupConfig config = new RdnsGroupConfig();
            config.name = groupNameField.getText();
            config.hostnamePattern = hostnamePatternField.getText();
            config.startIndex = startIndexSpinner.getValue();
            config.instanceIds = new ArrayList<>(selectedInstanceIds);
            config.dnsProvider = getDnsProvider();
            config.dnsAccount = getDnsAccount();
            config.dnsDomain = getDnsDomain();
            config.createNewDomain = createNewDomainRb.isSelected();
            config.newDomainName = newDomainField.getText();

            Vault.Settings settings = vault.getSettings();
            if (settings == null) {
                settings = new Vault.Settings();
                vault.setSettings(settings);
            }

            try {
                List<RdnsGroupConfig> savedGroups = loadSavedRdnsGroups(settings);
                savedGroups.removeIf(g -> g.name.equals(config.name));
                savedGroups.add(config);

                com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
                settings.setSavedRdnsGroups(mapper.writeValueAsString(savedGroups));
                vaultService.saveCurrentVault();

                DialogUtils.showSuccess("Saved", "Group Configuration Saved",
                        "RDNS group '" + config.name + "' saved with " + config.instanceIds.size() + " instances.");
            } catch (Exception e) {
                log.error("Failed to save RDNS group config", e);
                DialogUtils.showError("Error", "Save Failed", e.getMessage());
            }
        }

        private void loadGroupConfig(ObservableList<InstanceRowData> allInstances) {
            if (vaultService == null) {
                DialogUtils.showWarning("Not Available", "Vault Required", "Please unlock a vault to load group configurations.");
                return;
            }

            Vault vault = vaultService.getCurrentVault();
            if (vault == null || vault.getSettings() == null) return;

            List<RdnsGroupConfig> savedGroups = loadSavedRdnsGroups(vault.getSettings());
            if (savedGroups.isEmpty()) {
                DialogUtils.showInfo("No Saved Groups", "Nothing to Load", "No saved RDNS group configurations found.");
                return;
            }

            ChoiceDialog<String> dialog = new ChoiceDialog<>();
            dialog.setTitle("Load RDNS Group");
            dialog.setHeaderText("Select a saved group configuration to load");
            dialog.setContentText("Saved groups:");

            for (RdnsGroupConfig config : savedGroups) {
                dialog.getItems().add(config.name + " (" + config.instanceIds.size() + " instances)");
            }
            if (!dialog.getItems().isEmpty()) {
                dialog.setSelectedItem(dialog.getItems().get(0));
            }

            dialog.showAndWait().ifPresent(selection -> {
                String selectedName = selection.split(" \\(")[0];
                RdnsGroupConfig config = savedGroups.stream()
                        .filter(g -> g.name.equals(selectedName))
                        .findFirst().orElse(null);

                if (config != null) {
                    applyConfig(config);
                    DialogUtils.showSuccess("Loaded", "Group Configuration Loaded",
                            "Loaded '" + config.name + "' with " + selectedInstanceIds.size() + " matching instances.");
                }
            });
        }

        private void showAddInstanceDialog(ObservableList<InstanceRowData> allInstances) {
            Set<String> usedIds = new HashSet<>();
            for (RdnsGroupPanel panel : rdnsGroupPanels) {
                usedIds.addAll(panel.selectedInstanceIds);
            }

            List<InstanceRowData> available = allInstances.stream()
                    .filter(i -> i.isSelected() && !usedIds.contains(i.getInstanceId()))
                    .collect(Collectors.toList());

            if (available.isEmpty()) {
                DialogUtils.showInfo("No Available Instances", "All Assigned",
                        "All selected instances are already assigned to RDNS groups.\n" +
                        "Select more instances in Step 1 or remove from other groups.");
                return;
            }

            Dialog<List<String>> dialog = new Dialog<>();
            dialog.initOwner(getStage());
            dialog.setTitle("Add Instances to " + groupNameField.getText());
            dialog.initModality(javafx.stage.Modality.APPLICATION_MODAL);

            ListView<InstanceRowData> listView = new ListView<>(FXCollections.observableArrayList(available));
            listView.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
            listView.setPrefHeight(200);
            listView.setCellFactory(lv -> new ListCell<>() {
                @Override
                protected void updateItem(InstanceRowData item, boolean empty) {
                    super.updateItem(item, empty);
                    if (empty || item == null) {
                        setText(null);
                    } else {
                        setText(item.getInstanceName() + " (" + item.getIpCount() + " IPs)");
                    }
                }
            });

            VBox content = new VBox(10);
            content.setPadding(new Insets(10));
            content.getChildren().addAll(
                    new Label("Select instances to add (showing unassigned instances):"),
                    listView
            );

            dialog.getDialogPane().setContent(content);
            dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
            dialog.getDialogPane().setPrefWidth(400);

            dialog.setResultConverter(bt -> {
                if (bt == ButtonType.OK) {
                    return listView.getSelectionModel().getSelectedItems().stream()
                            .map(InstanceRowData::getInstanceId)
                            .collect(Collectors.toList());
                }
                return null;
            });

            dialog.showAndWait().ifPresent(ids -> selectedInstanceIds.addAll(ids));
        }

        private void showMoveToDialog() {
            List<String> selected = new ArrayList<>(instanceListView.getSelectionModel().getSelectedItems());
            if (selected.isEmpty()) {
                DialogUtils.showInfo("No Selection", "Select Instances", "Please select instances to move.");
                return;
            }

            List<RdnsGroupPanel> otherPanels = rdnsGroupPanels.stream()
                    .filter(p -> p != this)
                    .collect(Collectors.toList());

            if (otherPanels.isEmpty()) {
                DialogUtils.showInfo("No Other Groups", "Create Group First", "Create another RDNS group first to move instances.");
                return;
            }

            ChoiceDialog<String> dialog = new ChoiceDialog<>();
            dialog.setTitle("Move Instances");
            dialog.setHeaderText("Move " + selected.size() + " instance(s) to another RDNS group");
            dialog.setContentText("Select target group:");

            for (RdnsGroupPanel panel : otherPanels) {
                dialog.getItems().add(panel.groupNameField.getText());
            }
            if (!dialog.getItems().isEmpty()) {
                dialog.setSelectedItem(dialog.getItems().get(0));
            }

            dialog.showAndWait().ifPresent(targetName -> {
                RdnsGroupPanel target = otherPanels.stream()
                        .filter(p -> p.groupNameField.getText().equals(targetName))
                        .findFirst().orElse(null);
                if (target != null) {
                    selectedInstanceIds.removeAll(selected);
                    target.selectedInstanceIds.addAll(selected);
                }
            });
        }

        public void setOnRemove(Runnable callback) {
            this.onRemove = callback;
        }

        public List<String> getSelectedInstanceIds() {
            return new ArrayList<>(selectedInstanceIds);
        }

        public void addInstanceIds(List<String> ids) {
            for (String id : ids) {
                if (!selectedInstanceIds.contains(id)) {
                    selectedInstanceIds.add(id);
                }
            }
        }

        public String getGroupName() {
            return groupNameField.getText();
        }

        public String getHostnamePattern() {
            return hostnamePatternField.getText();
        }

        public void setHostnamePattern(String pattern) {
            hostnamePatternField.setText(pattern);
        }

        public TextField getHostnamePatternField() {
            return hostnamePatternField;
        }

        public int getStartIndex() {
            return startIndexSpinner.getValue();
        }

        public String getDnsProvider() {
            return groupDnsProviderCombo.getValue();
        }

        public String getDnsAccount() {
            return groupDnsAccountCombo.getValue();
        }

        public String getDnsDomain() {
            if (manualDomainRb.isSelected()) return manualDomainField.getText().trim();
            return groupDnsDomainCombo.getValue();
        }

        public boolean isCreateNewDomain() {
            return createNewDomainRb.isSelected();
        }

        public String getNewDomainName() {
            return newDomainField.getText();
        }

        public boolean isUseWildcard() {
            return wildcardCheck.isSelected();
        }

        public boolean isManualDomain() {
            return manualDomainRb.isSelected();
        }

        public String getManualDomainValue() {
            return manualDomainField.getText().trim();
        }

        /**
         * Apply a saved RdnsGroupConfig to this panel (for auto-restore).
         */
        public void applyConfig(RdnsGroupConfig config) {
            groupNameField.setText(config.name);
            hostnamePatternField.setText(config.hostnamePattern != null ? config.hostnamePattern : "mail-{ip_last}");
            startIndexSpinner.getValueFactory().setValue(config.startIndex > 0 ? config.startIndex : 1);

            // Restore instance IDs
            selectedInstanceIds.clear();
            if (config.instanceIds != null) {
                selectedInstanceIds.addAll(config.instanceIds);
            }

            // Restore domain selection
            if (config.manualDomain) {
                manualDomainRb.setSelected(true);
                manualDomainField.setText(config.manualDomainValue != null ? config.manualDomainValue : "");
            } else if (config.createNewDomain) {
                createNewDomainRb.setSelected(true);
                newDomainField.setText(config.newDomainName != null ? config.newDomainName : "");
            } else {
                useExistingDomainRb.setSelected(true);
            }

            // Restore wildcard option
            wildcardCheck.setSelected(config.useWildcard);

            // Restore per-group DNS provider configuration
            if (!config.manualDomain && config.dnsProvider != null) {
                groupDnsProviderCombo.setValue(config.dnsProvider);
                loadDnsAccountsInto(config.dnsProvider, groupDnsAccountCombo);
                if (config.dnsAccount != null) {
                    groupDnsAccountCombo.setValue(config.dnsAccount);
                    loadDnsDomainsInto(config.dnsProvider, config.dnsAccount, groupDnsDomainCombo, config.dnsDomain);
                }
            }

            updatePreview();
        }
    }

    /**
     * Panel for configuring an SPF group with server list and management buttons.
     */
    private class SpfGroupPanel extends VBox {
        private Runnable onRemove;
        private TextField groupNameField;
        private TextField subdomainField;
        private ComboBox<String> spfPolicyCombo;
        private ComboBox<String> dmarcPolicyCombo;
        private TextField dmarcEmailField;
        private ComboBox<String> groupDnsProviderCombo;
        private ComboBox<String> groupDnsAccountCombo;
        private ComboBox<String> groupDnsDomainCombo;
        private ListView<String> instanceListView;
        private ObservableList<String> selectedInstanceIds;
        private Label countLabel;

        public SpfGroupPanel(String groupName, String subdomain, ObservableList<InstanceRowData> allInstances) {
            super(12);
            setPadding(new Insets(16));
            setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-background-radius: 8; " +
                    "-fx-border-color: " + COLOR_BORDER + "; -fx-border-radius: 8;");

            selectedInstanceIds = FXCollections.observableArrayList();

            // Header with group name, save button, and remove button
            HBox header = new HBox(12);
            header.setAlignment(Pos.CENTER_LEFT);

            Label groupLabel = new Label("Group:");
            groupLabel.setStyle("-fx-font-size: " + (int)AppTheme.FONT_SM + "px; -fx-font-weight: bold; -fx-text-fill: " + COLOR_TEXT + ";");

            groupNameField = new TextField(groupName);
            groupNameField.setStyle("-fx-font-size: " + (int)AppTheme.FONT_BASE + "px; -fx-font-weight: bold;");
            groupNameField.setPrefWidth(120);

            Region headerSpacer = new Region();
            HBox.setHgrow(headerSpacer, Priority.ALWAYS);

            Button saveGroupBtn = new Button();
            saveGroupBtn.setGraphic(createIcon(FontAwesomeSolid.SAVE, 12, COLOR_PRIMARY));
            saveGroupBtn.setStyle("-fx-background-color: transparent; -fx-cursor: hand;");
            saveGroupBtn.setTooltip(new Tooltip("Save this group configuration"));
            saveGroupBtn.setOnAction(e -> saveGroupConfig());

            Button loadGroupBtn = new Button();
            loadGroupBtn.setGraphic(createIcon(FontAwesomeSolid.FOLDER_OPEN, 12, COLOR_TEXT_SUBTLE));
            loadGroupBtn.setStyle("-fx-background-color: transparent; -fx-cursor: hand;");
            loadGroupBtn.setTooltip(new Tooltip("Load saved group configuration"));
            loadGroupBtn.setOnAction(e -> loadGroupConfig(allInstances));

            Button removeBtn = new Button();
            removeBtn.setGraphic(createIcon(FontAwesomeSolid.TIMES, 14, COLOR_DANGER));
            removeBtn.setStyle("-fx-background-color: transparent; -fx-cursor: hand;");
            removeBtn.setTooltip(new Tooltip("Remove this group"));
            removeBtn.setOnAction(e -> { if (onRemove != null) onRemove.run(); });

            header.getChildren().addAll(groupLabel, groupNameField, headerSpacer, saveGroupBtn, loadGroupBtn, removeBtn);

            // Subdomain row with random button
            HBox subdomainRow = new HBox(8);
            subdomainRow.setAlignment(Pos.CENTER_LEFT);

            Label subdomainLabel = new Label("Record Name:");
            subdomainLabel.setStyle("-fx-font-size: " + (int)AppTheme.FONT_SM + "px; -fx-font-weight: 600; -fx-text-fill: " + COLOR_TEXT + ";");
            subdomainLabel.setMinWidth(100);

            subdomainField = new TextField(subdomain);
            subdomainField.setPrefWidth(150);
            com.agency.mtacontrol.util.DnsShortcodeProcessor.attach(subdomainField, "SPF");

            Button randomSubdomainBtn = new Button();
            randomSubdomainBtn.setGraphic(createIcon(FontAwesomeSolid.RANDOM, 12, COLOR_TEXT_SUBTLE));
            randomSubdomainBtn.setStyle("-fx-background-color: transparent; -fx-cursor: hand;");
            randomSubdomainBtn.setTooltip(new Tooltip("Generate random name"));
            randomSubdomainBtn.setOnAction(e -> com.agency.mtacontrol.util.DnsShortcodeProcessor.generateIntoField(subdomainField, "SPF"));

            subdomainRow.getChildren().addAll(subdomainLabel, subdomainField, randomSubdomainBtn);

            // DNS Provider section - independent provider for this SPF group's TXT records
            VBox dnsSection = new VBox(6);
            dnsSection.setPadding(new Insets(10));
            dnsSection.setStyle("-fx-background-color: " + COLOR_BACKGROUND_SUBTLE + "; -fx-background-radius: 4;");

            Label dnsHeader = new Label("DNS Provider (for SPF/DMARC TXT records)");
            dnsHeader.setStyle("-fx-font-size: " + (int)AppTheme.FONT_MD + "px; -fx-font-weight: bold; -fx-text-fill: " + COLOR_PRIMARY + ";");

            HBox dnsRow = new HBox(8);
            dnsRow.setAlignment(Pos.CENTER_LEFT);

            groupDnsProviderCombo = new ComboBox<>();
            groupDnsProviderCombo.getItems().addAll("DeSec", "Cloudflare", "Namecheap", "GoDaddy");
            groupDnsProviderCombo.setValue("DeSec");
            groupDnsProviderCombo.setPrefWidth(120);
            groupDnsProviderCombo.setStyle("-fx-font-size: " + (int)AppTheme.FONT_SM + "px;");
            groupDnsProviderCombo.setOnAction(e -> {
                loadDnsAccountsInto(groupDnsProviderCombo.getValue(), groupDnsAccountCombo);
                groupDnsDomainCombo.getItems().clear();
            });

            Label accLabel = new Label("Account:");
            accLabel.setStyle("-fx-font-size: " + (int)AppTheme.FONT_XS + "px; -fx-text-fill: " + COLOR_TEXT + ";");

            groupDnsAccountCombo = new ComboBox<>();
            groupDnsAccountCombo.setPromptText("Select account");
            groupDnsAccountCombo.setPrefWidth(160);
            groupDnsAccountCombo.setStyle("-fx-font-size: " + (int)AppTheme.FONT_SM + "px;");
            groupDnsAccountCombo.setOnAction(e ->
                    loadDnsDomainsInto(groupDnsProviderCombo.getValue(), groupDnsAccountCombo.getValue(), groupDnsDomainCombo, null));

            Label domLabel = new Label("Domain:");
            domLabel.setStyle("-fx-font-size: " + (int)AppTheme.FONT_XS + "px; -fx-text-fill: " + COLOR_TEXT + ";");

            groupDnsDomainCombo = new ComboBox<>();
            groupDnsDomainCombo.setPromptText("Select domain");
            groupDnsDomainCombo.setPrefWidth(200);
            groupDnsDomainCombo.setStyle("-fx-font-size: " + (int)AppTheme.FONT_SM + "px;");

            dnsRow.getChildren().addAll(groupDnsProviderCombo, accLabel, groupDnsAccountCombo, domLabel, groupDnsDomainCombo);

            Label dnsDesc = new Label("Choose where SPF/DMARC TXT records for this group will be created");
            dnsDesc.setStyle("-fx-font-size: 10px; -fx-text-fill: " + COLOR_TEXT_SUBTLE + ";");

            dnsSection.getChildren().addAll(dnsHeader, dnsRow, dnsDesc);

            // Auto-load accounts for the default provider
            Platform.runLater(() -> loadDnsAccountsInto(groupDnsProviderCombo.getValue(), groupDnsAccountCombo));

            // SPF Policy section - clearly labeled
            VBox spfSection = new VBox(6);
            spfSection.setPadding(new Insets(10));
            spfSection.setStyle("-fx-background-color: " + COLOR_BACKGROUND_SUBTLE + "; -fx-background-radius: 4;");

            Label spfHeader = new Label("SPF Policy");
            spfHeader.setStyle("-fx-font-size: " + (int)AppTheme.FONT_MD + "px; -fx-font-weight: bold; -fx-text-fill: " + COLOR_PRIMARY + ";");

            spfPolicyCombo = new ComboBox<>();
            spfPolicyCombo.getItems().addAll("-all (Strict - Reject)", "~all (SoftFail - Flag)", "?all (Neutral - Allow)");
            spfPolicyCombo.setValue("-all (Strict - Reject)");
            spfPolicyCombo.setPrefWidth(200);
            spfPolicyCombo.setStyle("-fx-font-size: " + (int)AppTheme.FONT_SM + "px;");

            Label spfDesc = new Label("Controls how receiving servers handle emails not from authorized IPs");
            spfDesc.setStyle("-fx-font-size: 10px; -fx-text-fill: " + COLOR_TEXT_SUBTLE + ";");

            spfSection.getChildren().addAll(spfHeader, spfPolicyCombo, spfDesc);

            // DMARC Policy section - clearly labeled
            VBox dmarcSection = new VBox(6);
            dmarcSection.setPadding(new Insets(10));
            dmarcSection.setStyle("-fx-background-color: " + COLOR_BACKGROUND_SUBTLE + "; -fx-background-radius: 4;");

            Label dmarcHeader = new Label("DMARC Policy");
            dmarcHeader.setStyle("-fx-font-size: " + (int)AppTheme.FONT_MD + "px; -fx-font-weight: bold; -fx-text-fill: " + COLOR_SUCCESS + ";");

            HBox dmarcRow = new HBox(12);
            dmarcRow.setAlignment(Pos.CENTER_LEFT);

            dmarcPolicyCombo = new ComboBox<>();
            dmarcPolicyCombo.getItems().addAll("none (Monitor only)", "quarantine (Send to spam)", "reject (Block email)");
            dmarcPolicyCombo.setValue("quarantine (Send to spam)");
            dmarcPolicyCombo.setPrefWidth(180);
            dmarcPolicyCombo.setStyle("-fx-font-size: " + (int)AppTheme.FONT_SM + "px;");

            Label emailLabel = new Label("Reports to:");
            emailLabel.setStyle("-fx-font-size: " + (int)AppTheme.FONT_XS + "px; -fx-text-fill: " + COLOR_TEXT + ";");

            dmarcEmailField = new TextField();
            dmarcEmailField.setPromptText("dmarc-reports@example.com");
            dmarcEmailField.setPrefWidth(200);

            dmarcRow.getChildren().addAll(dmarcPolicyCombo, emailLabel, dmarcEmailField);

            Label dmarcDesc = new Label("DMARC enforces SPF and DKIM alignment for email authentication");
            dmarcDesc.setStyle("-fx-font-size: 10px; -fx-text-fill: " + COLOR_TEXT_SUBTLE + ";");

            dmarcSection.getChildren().addAll(dmarcHeader, dmarcRow, dmarcDesc);

            // Policies container - horizontal layout
            HBox policiesContainer = new HBox(12);
            HBox.setHgrow(spfSection, Priority.ALWAYS);
            HBox.setHgrow(dmarcSection, Priority.ALWAYS);
            policiesContainer.getChildren().addAll(spfSection, dmarcSection);

            // Instance list section
            VBox instanceSection = new VBox(8);
            instanceSection.setStyle("-fx-background-color: " + COLOR_BACKGROUND_SUBTLE + "; -fx-padding: 10; -fx-background-radius: 4;");

            Label instanceLabel = new Label("Instances (primary + secondary IPs will be included in SPF):");
            instanceLabel.setStyle("-fx-font-size: " + (int)AppTheme.FONT_XS + "px; -fx-text-fill: " + COLOR_TEXT_SUBTLE + ";");

            HBox instanceContent = new HBox(10);

            // List view for instances
            instanceListView = new ListView<>(selectedInstanceIds);
            instanceListView.setPrefHeight(100);
            instanceListView.setPrefWidth(300);
            instanceListView.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
            instanceListView.setCellFactory(lv -> new ListCell<>() {
                @Override
                protected void updateItem(String instanceId, boolean empty) {
                    super.updateItem(instanceId, empty);
                    if (empty || instanceId == null) {
                        setText(null);
                    } else {
                        InstanceRowData inst = allInstances.stream()
                                .filter(i -> i.getInstanceId().equals(instanceId))
                                .findFirst().orElse(null);
                        if (inst != null) {
                            setText(inst.getInstanceName() + " (" + (inst.getIpCount() + 1) + " IPs)");
                        } else {
                            setText(instanceId);
                        }
                    }
                }
            });
            HBox.setHgrow(instanceListView, Priority.ALWAYS);

            // Buttons for managing instances
            VBox buttonBox = new VBox(6);
            buttonBox.setAlignment(Pos.TOP_CENTER);

            Button addInstanceBtn = new Button("← Add");
            addInstanceBtn.setStyle("-fx-font-size: " + (int)AppTheme.FONT_XS + "px; -fx-padding: 4 10;");
            addInstanceBtn.setMaxWidth(Double.MAX_VALUE);
            addInstanceBtn.setTooltip(new Tooltip("Add instances to this group"));
            addInstanceBtn.setOnAction(e -> showAddInstanceDialog(allInstances));

            Button removeInstanceBtn = new Button("Remove →");
            removeInstanceBtn.setStyle("-fx-font-size: " + (int)AppTheme.FONT_XS + "px; -fx-padding: 4 10;");
            removeInstanceBtn.setMaxWidth(Double.MAX_VALUE);
            removeInstanceBtn.setTooltip(new Tooltip("Remove selected instances"));
            removeInstanceBtn.setOnAction(e -> {
                List<String> selected = new ArrayList<>(instanceListView.getSelectionModel().getSelectedItems());
                selectedInstanceIds.removeAll(selected);
            });

            Button moveToBtn = new Button("Move to...");
            moveToBtn.setStyle("-fx-font-size: " + (int)AppTheme.FONT_XS + "px; -fx-padding: 4 10;");
            moveToBtn.setMaxWidth(Double.MAX_VALUE);
            moveToBtn.setTooltip(new Tooltip("Move selected instances to another group"));
            moveToBtn.setOnAction(e -> showMoveToDialog());

            Button addAllBtn = new Button("Add All");
            addAllBtn.setStyle("-fx-font-size: " + (int)AppTheme.FONT_XS + "px; -fx-padding: 4 10;");
            addAllBtn.setMaxWidth(Double.MAX_VALUE);
            addAllBtn.setTooltip(new Tooltip("Add all selected instances from step 1"));
            addAllBtn.setOnAction(e -> {
                for (InstanceRowData inst : allInstances) {
                    if (inst.isSelected() && !selectedInstanceIds.contains(inst.getInstanceId())) {
                        selectedInstanceIds.add(inst.getInstanceId());
                    }
                }
            });

            buttonBox.getChildren().addAll(addInstanceBtn, removeInstanceBtn, moveToBtn, new Separator(), addAllBtn);
            buttonBox.setPrefWidth(80);

            instanceContent.getChildren().addAll(instanceListView, buttonBox);

            // Count label
            countLabel = new Label("0 instance(s)");
            countLabel.setStyle("-fx-text-fill: " + COLOR_TEXT_SUBTLE + "; -fx-font-size: " + (int)AppTheme.FONT_XS + "px;");
            selectedInstanceIds.addListener((javafx.collections.ListChangeListener<String>) c ->
                    countLabel.setText(selectedInstanceIds.size() + " instance(s)"));

            instanceSection.getChildren().addAll(instanceLabel, instanceContent, countLabel);

            getChildren().addAll(header, subdomainRow, dnsSection, policiesContainer, instanceSection);
        }

        private void saveGroupConfig() {
            if (vaultService == null) {
                DialogUtils.showWarning("Not Available", "Vault Required", "Please unlock a vault to save group configurations.");
                return;
            }

            Vault vault = vaultService.getCurrentVault();
            if (vault == null) return;

            // Build group config data
            SpfGroupConfig config = new SpfGroupConfig();
            config.name = groupNameField.getText();
            config.subdomain = subdomainField.getText();
            config.spfPolicy = getSpfPolicy();
            config.dmarcPolicy = getDmarcPolicy();
            config.dmarcEmail = dmarcEmailField.getText();
            config.instanceIds = new ArrayList<>(selectedInstanceIds);
            config.dnsProvider = getDnsProvider();
            config.dnsAccount = getDnsAccount();
            config.dnsDomain = getDnsDomain();

            // Get or create saved groups list
            Vault.Settings settings = vault.getSettings();
            if (settings == null) {
                settings = new Vault.Settings();
                vault.setSettings(settings);
            }

            // Save to vault settings as JSON string
            try {
                List<SpfGroupConfig> savedGroups = loadSavedSpfGroups(settings);
                // Remove existing with same name
                savedGroups.removeIf(g -> g.name.equals(config.name));
                savedGroups.add(config);

                // Serialize and save
                com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
                settings.setSavedSpfGroups(mapper.writeValueAsString(savedGroups));
                vaultService.saveCurrentVault();

                DialogUtils.showSuccess("Saved", "Group Configuration Saved",
                        "SPF group '" + config.name + "' saved with " + config.instanceIds.size() + " instances.");
            } catch (Exception e) {
                log.error("Failed to save SPF group config", e);
                DialogUtils.showError("Error", "Save Failed", e.getMessage());
            }
        }

        private void loadGroupConfig(ObservableList<InstanceRowData> allInstances) {
            if (vaultService == null) {
                DialogUtils.showWarning("Not Available", "Vault Required", "Please unlock a vault to load group configurations.");
                return;
            }

            Vault vault = vaultService.getCurrentVault();
            if (vault == null || vault.getSettings() == null) return;

            List<SpfGroupConfig> savedGroups = loadSavedSpfGroups(vault.getSettings());
            if (savedGroups.isEmpty()) {
                DialogUtils.showInfo("No Saved Groups", "Nothing to Load", "No saved SPF group configurations found.");
                return;
            }

            // Show selection dialog
            ChoiceDialog<String> dialog = new ChoiceDialog<>();
            dialog.setTitle("Load SPF Group");
            dialog.setHeaderText("Select a saved group configuration to load");
            dialog.setContentText("Saved groups:");

            for (SpfGroupConfig config : savedGroups) {
                dialog.getItems().add(config.name + " (" + config.instanceIds.size() + " instances)");
            }
            if (!dialog.getItems().isEmpty()) {
                dialog.setSelectedItem(dialog.getItems().get(0));
            }

            dialog.showAndWait().ifPresent(selection -> {
                String selectedName = selection.split(" \\(")[0];
                SpfGroupConfig config = savedGroups.stream()
                        .filter(g -> g.name.equals(selectedName))
                        .findFirst().orElse(null);

                if (config != null) {
                    // Apply configuration
                    groupNameField.setText(config.name);
                    subdomainField.setText(config.subdomain);

                    // Set SPF policy
                    for (String item : spfPolicyCombo.getItems()) {
                        if (item.contains(config.spfPolicy.replace("-all", "Strict").replace("~all", "SoftFail").replace("?all", "Neutral"))) {
                            spfPolicyCombo.setValue(item);
                            break;
                        }
                    }

                    // Set DMARC policy
                    for (String item : dmarcPolicyCombo.getItems()) {
                        if (item.startsWith(config.dmarcPolicy)) {
                            dmarcPolicyCombo.setValue(item);
                            break;
                        }
                    }

                    dmarcEmailField.setText(config.dmarcEmail != null ? config.dmarcEmail : "");

                    // Load instances - only those that exist and are selected
                    selectedInstanceIds.clear();
                    Set<String> availableIds = allInstances.stream()
                            .filter(InstanceRowData::isSelected)
                            .map(InstanceRowData::getInstanceId)
                            .collect(Collectors.toSet());

                    for (String id : config.instanceIds) {
                        if (availableIds.contains(id)) {
                            selectedInstanceIds.add(id);
                        }
                    }

                    // Restore per-group DNS provider configuration
                    if (config.dnsProvider != null) {
                        groupDnsProviderCombo.setValue(config.dnsProvider);
                        loadDnsAccountsInto(config.dnsProvider, groupDnsAccountCombo);
                        if (config.dnsAccount != null) {
                            groupDnsAccountCombo.setValue(config.dnsAccount);
                            loadDnsDomainsInto(config.dnsProvider, config.dnsAccount, groupDnsDomainCombo, config.dnsDomain);
                        }
                    }

                    DialogUtils.showSuccess("Loaded", "Group Configuration Loaded",
                            "Loaded '" + config.name + "' with " + selectedInstanceIds.size() + " matching instances.");
                }
            });
        }

        private void showAddInstanceDialog(ObservableList<InstanceRowData> allInstances) {
            // Get instances not in any group
            Set<String> usedIds = new HashSet<>();
            for (SpfGroupPanel panel : spfGroupPanels) {
                usedIds.addAll(panel.selectedInstanceIds);
            }

            List<InstanceRowData> available = allInstances.stream()
                    .filter(i -> i.isSelected() && !usedIds.contains(i.getInstanceId()))
                    .collect(Collectors.toList());

            if (available.isEmpty()) {
                DialogUtils.showInfo("No Available Instances", "All Assigned",
                        "All selected instances are already assigned to groups.\n" +
                        "Select more instances in Step 1 or remove from other groups.");
                return;
            }

            Dialog<List<String>> dialog = new Dialog<>();
            dialog.initOwner(getStage());
            dialog.setTitle("Add Instances to " + groupNameField.getText());
            dialog.initModality(javafx.stage.Modality.APPLICATION_MODAL);

            ListView<InstanceRowData> listView = new ListView<>(FXCollections.observableArrayList(available));
            listView.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
            listView.setPrefHeight(200);
            listView.setCellFactory(lv -> new ListCell<>() {
                @Override
                protected void updateItem(InstanceRowData item, boolean empty) {
                    super.updateItem(item, empty);
                    if (empty || item == null) {
                        setText(null);
                    } else {
                        setText(item.getInstanceName() + " (" + (item.getIpCount() + 1) + " IPs)");
                    }
                }
            });

            VBox content = new VBox(10);
            content.setPadding(new Insets(10));
            content.getChildren().addAll(
                    new Label("Select instances to add (showing unassigned instances):"),
                    listView
            );

            dialog.getDialogPane().setContent(content);
            dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
            dialog.getDialogPane().setPrefWidth(400);

            dialog.setResultConverter(bt -> {
                if (bt == ButtonType.OK) {
                    return listView.getSelectionModel().getSelectedItems().stream()
                            .map(InstanceRowData::getInstanceId)
                            .collect(Collectors.toList());
                }
                return null;
            });

            dialog.showAndWait().ifPresent(ids -> selectedInstanceIds.addAll(ids));
        }

        private void showMoveToDialog() {
            List<String> selected = new ArrayList<>(instanceListView.getSelectionModel().getSelectedItems());
            if (selected.isEmpty()) {
                DialogUtils.showInfo("No Selection", "Select Instances", "Please select instances to move.");
                return;
            }

            List<SpfGroupPanel> otherPanels = spfGroupPanels.stream()
                    .filter(p -> p != this)
                    .collect(Collectors.toList());

            if (otherPanels.isEmpty()) {
                DialogUtils.showInfo("No Other Groups", "Create Group First", "Create another group first to move instances.");
                return;
            }

            ChoiceDialog<String> dialog = new ChoiceDialog<>();
            dialog.setTitle("Move Instances");
            dialog.setHeaderText("Move " + selected.size() + " instance(s) to another group");
            dialog.setContentText("Select target group:");

            for (SpfGroupPanel panel : otherPanels) {
                dialog.getItems().add(panel.groupNameField.getText());
            }
            if (!dialog.getItems().isEmpty()) {
                dialog.setSelectedItem(dialog.getItems().get(0));
            }

            dialog.showAndWait().ifPresent(targetName -> {
                SpfGroupPanel target = otherPanels.stream()
                        .filter(p -> p.groupNameField.getText().equals(targetName))
                        .findFirst().orElse(null);
                if (target != null) {
                    selectedInstanceIds.removeAll(selected);
                    target.selectedInstanceIds.addAll(selected);
                }
            });
        }

        public void setOnRemove(Runnable callback) {
            this.onRemove = callback;
        }

        public List<String> getSelectedInstanceIds() {
            return new ArrayList<>(selectedInstanceIds);
        }

        public void addInstanceIds(List<String> ids) {
            for (String id : ids) {
                if (!selectedInstanceIds.contains(id)) {
                    selectedInstanceIds.add(id);
                }
            }
        }

        public String getGroupName() {
            return groupNameField.getText();
        }

        public String getSubdomain() {
            return subdomainField.getText();
        }

        public void setSubdomain(String subdomain) {
            subdomainField.setText(subdomain);
        }

        public String getSpfPolicy() {
            String policy = spfPolicyCombo.getValue();
            if (policy == null) return "-all";
            if (policy.contains("Strict")) return "-all";
            if (policy.contains("SoftFail")) return "~all";
            return "?all";
        }

        public String getDmarcPolicy() {
            String policy = dmarcPolicyCombo.getValue();
            if (policy == null) return "quarantine";
            if (policy.startsWith("none")) return "none";
            if (policy.startsWith("quarantine")) return "quarantine";
            if (policy.startsWith("reject")) return "reject";
            return "quarantine";
        }

        public String getDmarcEmail() {
            return dmarcEmailField.getText();
        }

        public String getDnsProvider() {
            return groupDnsProviderCombo.getValue();
        }

        public String getDnsAccount() {
            return groupDnsAccountCombo.getValue();
        }

        public String getDnsDomain() {
            return groupDnsDomainCombo.getValue();
        }

        /**
         * Apply a saved SpfGroupConfig to this panel (for auto-restore).
         */
        public void applyConfig(SpfGroupConfig config) {
            groupNameField.setText(config.name);
            subdomainField.setText(config.subdomain);

            // Set SPF policy
            for (String item : spfPolicyCombo.getItems()) {
                if (item.contains(config.spfPolicy.replace("-all", "Strict").replace("~all", "SoftFail").replace("?all", "Neutral"))) {
                    spfPolicyCombo.setValue(item);
                    break;
                }
            }

            // Set DMARC policy
            for (String item : dmarcPolicyCombo.getItems()) {
                if (item.startsWith(config.dmarcPolicy)) {
                    dmarcPolicyCombo.setValue(item);
                    break;
                }
            }

            dmarcEmailField.setText(config.dmarcEmail != null ? config.dmarcEmail : "");

            // Restore instance IDs (only ones that exist in current data)
            selectedInstanceIds.clear();
            if (config.instanceIds != null) {
                selectedInstanceIds.addAll(config.instanceIds);
            }

            // Restore per-group DNS provider configuration
            if (config.dnsProvider != null) {
                groupDnsProviderCombo.setValue(config.dnsProvider);
                loadDnsAccountsInto(config.dnsProvider, groupDnsAccountCombo);
                if (config.dnsAccount != null) {
                    groupDnsAccountCombo.setValue(config.dnsAccount);
                    loadDnsDomainsInto(config.dnsProvider, config.dnsAccount, groupDnsDomainCombo, config.dnsDomain);
                }
            }

        }
    }
}
