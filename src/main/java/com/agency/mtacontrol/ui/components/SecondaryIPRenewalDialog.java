package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.model.Credentials;
import com.agency.mtacontrol.model.Vault;
import com.agency.mtacontrol.security.VaultService;
import com.agency.mtacontrol.service.cloud.AWSClientFactory;
import com.agency.mtacontrol.service.cloud.SecondaryIPRenewalService;
import com.agency.mtacontrol.service.cloud.SecondaryIPRenewalService.*;
import com.agency.mtacontrol.service.dns.DesecAccountManager;
import com.agency.mtacontrol.service.dns.DesecDnsService;
import com.agency.mtacontrol.service.dns.CloudflareDnsService;
import com.agency.mtacontrol.service.dns.NamecheapDnsService;
import com.agency.mtacontrol.service.dns.GodaddyDnsService;
import com.agency.mtacontrol.service.dns.DnsProvider;
import com.agency.mtacontrol.util.RandomNameGenerator;
import javafx.application.Platform;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.control.cell.CheckBoxTableCell;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.stage.Modality;
import javafx.stage.Stage;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;


import com.agency.mtacontrol.ui.theme.AppTheme;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

/**
 * Instance IP Renewal Dialog - Automated IP renewal for EC2 instances.
 *
 * Instance-centric approach:
 * - Shows list of instances with their secondary IP counts
 * - Select instances to renew ALL their secondary public IPs
 * - Full automation: Release → Wait → Allocate → Associate → Set RDNS
 */
public class SecondaryIPRenewalDialog extends Dialog<Void> {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(SecondaryIPRenewalDialog.class);

    private final AWSClientFactory clientFactory;
    private final SecondaryIPRenewalService renewalService;
    private final VaultService vaultService;

    // Instance Table (main view)
    private TableView<InstanceRowData> instancesTable;
    private ObservableList<InstanceRowData> instancesData;

    // All discovered IPs grouped by instance
    private Map<String, List<SecondaryIPInfo>> ipsByInstance = new LinkedHashMap<>();

    private Label selectionCountLabel;
    private Label statusLabel;

    // Configuration state (set via popup dialogs)
    private RdnsConfiguration rdnsConfig = new RdnsConfiguration();
    private DnsProviderConfig dnsProviderConfig = new DnsProviderConfig();
    private DelayConfig delayConfig = new DelayConfig();
    private SpfConfiguration spfConfig = new SpfConfiguration();

    // Progress and Results
    private TextArea resultArea;       // Detailed results summary

    // Control buttons for Stop/Pause/Resume
    private Button renewBtn;
    private com.agency.mtacontrol.service.resilience.ResilientOperationController<String> resilienceController;

    public SecondaryIPRenewalDialog(AWSClientFactory clientFactory) {
        this(clientFactory, null);
    }

    public SecondaryIPRenewalDialog(AWSClientFactory clientFactory, VaultService vaultService) {
        this.clientFactory = clientFactory;
        this.vaultService = vaultService;
        this.renewalService = new SecondaryIPRenewalService(clientFactory);

        // Initialize default configs
        rdnsConfig.enabled = false;  // Start disabled, user must configure
        rdnsConfig.pattern = "mail-{ip_last}";
        rdnsConfig.startIndex = 1;

        // Load timing defaults from vault settings if available
        loadTimingDefaults();

        setTitle("Instance IP Renewal");
        initModality(Modality.NONE);  // Non-modal to allow parallel operations

        // Header
        FontIcon headerIcon = new FontIcon(FontAwesomeSolid.SERVER);
        headerIcon.setIconSize(20);
        headerIcon.setIconColor(Color.web(AppTheme.PRIMARY));

        HBox headerBox = new HBox(8);
        headerBox.setAlignment(Pos.CENTER_LEFT);
        Label headerLabel = new Label("Automated Secondary IP Renewal for EC2 Instances");
        headerLabel.getStyleClass().add("label-section-header");
        headerBox.getChildren().addAll(headerIcon, headerLabel);

        getDialogPane().setHeader(headerBox);

        buildUI();

        // Auto-load all instances when dialog opens
        Platform.runLater(this::autoLoadInstances);
    }

    private void buildUI() {
        DialogPane dialogPane = getDialogPane();
        dialogPane.getButtonTypes().addAll(ButtonType.CLOSE);
        dialogPane.setPrefWidth(1000);
        dialogPane.setPrefHeight(750);

        // Use BorderPane: Center=scrollable config+table, Bottom=action buttons (always visible)
        javafx.scene.layout.BorderPane root = new javafx.scene.layout.BorderPane();

        // CENTER: Scrollable config + table area
        VBox upperContent = new VBox(12);
        upperContent.setPadding(new Insets(16));

        // Row 1: Configuration buttons
        HBox configRow = buildConfigurationRow();

        // Row 2: Instance Table
        VBox tableSection = buildInstanceTableSection();
        VBox.setVgrow(tableSection, Priority.ALWAYS);

        upperContent.getChildren().addAll(configRow, tableSection);
        root.setCenter(upperContent);

        // BOTTOM: Action buttons + progress + results — PINNED via BorderPane.setBottom()
        VBox bottomSection = new VBox(0);

        // Action buttons bar
        HBox actionRow = buildActionRow();
        actionRow.setPadding(new Insets(10, 16, 10, 16));
        actionRow.getStyleClass().add("dialog-footer");

        // Results panel (loading status / instance counts — populated by autoLoadInstances)
        VBox resultSection = buildResultSection();
        resultSection.setPadding(new Insets(0, 16, 8, 16));

        bottomSection.getChildren().addAll(actionRow, resultSection);
        root.setBottom(bottomSection);

        dialogPane.setContent(root);
    }

    private HBox buildConfigurationRow() {
        HBox row = new HBox(12);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(8));
        row.getStyleClass().add("card-flat");

        Label configLabel = new Label("Configuration:");
        configLabel.getStyleClass().add("label-field");

        // RDNS Enabled checkbox
        CheckBox rdnsEnabledCheckbox = new CheckBox("Enable RDNS");
        rdnsEnabledCheckbox.setSelected(rdnsConfig.enabled);
        rdnsEnabledCheckbox.selectedProperty().addListener((obs, old, val) -> {
            rdnsConfig.enabled = val;
        });

        // RDNS Config button
        Button rdnsConfigBtn = new Button("RDNS Settings");
        rdnsConfigBtn.setGraphic(createIcon(FontAwesomeSolid.COG));
        rdnsConfigBtn.setOnAction(e -> showRdnsConfigDialog());

        // Delay Config button
        Button delayConfigBtn = new Button("Timing");
        delayConfigBtn.setGraphic(createIcon(FontAwesomeSolid.CLOCK));
        delayConfigBtn.setOnAction(e -> showDelayConfigDialog());

        // SPF Config button
        Button spfConfigBtn = new Button("SPF Groups");
        spfConfigBtn.setGraphic(createIcon(FontAwesomeSolid.LAYER_GROUP));
        spfConfigBtn.getStyleClass().addAll("button", "button-primary");
        spfConfigBtn.setOnAction(e -> showSpfConfigDialog());

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        // Refresh button
        Button refreshBtn = new Button("Refresh");
        refreshBtn.setGraphic(createIcon(FontAwesomeSolid.SYNC));
        refreshBtn.setOnAction(e -> autoLoadInstances());

        row.getChildren().addAll(configLabel, rdnsEnabledCheckbox, rdnsConfigBtn, delayConfigBtn, spfConfigBtn, spacer, refreshBtn);
        return row;
    }

    private VBox buildInstanceTableSection() {
        VBox section = new VBox(8);

        // Header with selection buttons
        HBox header = new HBox(10);
        header.setAlignment(Pos.CENTER_LEFT);

        Button selectAllBtn = new Button("Select All");
        selectAllBtn.setOnAction(e -> selectAll());

        Button deselectAllBtn = new Button("Deselect All");
        deselectAllBtn.setOnAction(e -> deselectAll());

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        selectionCountLabel = new Label("Selected: 0 instances (0 IPs)");
        selectionCountLabel.getStyleClass().add("label-field");

        header.getChildren().addAll(selectAllBtn, deselectAllBtn, spacer, selectionCountLabel);

        // Instance Table
        instancesData = FXCollections.observableArrayList();
        instancesTable = new TableView<>(instancesData);
        instancesTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        instancesTable.setPrefHeight(280);
        instancesTable.setEditable(true);
        instancesTable.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        VBox.setVgrow(instancesTable, Priority.ALWAYS);

        // Columns
        TableColumn<InstanceRowData, Boolean> selectCol = new TableColumn<>("Select");
        selectCol.setCellValueFactory(cellData -> cellData.getValue().selectedProperty());
        selectCol.setCellFactory(CheckBoxTableCell.forTableColumn(selectCol));
        selectCol.setEditable(true);
        selectCol.setPrefWidth(60);
        selectCol.setMaxWidth(60);

        TableColumn<InstanceRowData, String> instanceNameCol = new TableColumn<>("Instance Name");
        instanceNameCol.setCellValueFactory(cellData -> cellData.getValue().instanceNameProperty());
        instanceNameCol.setPrefWidth(200);

        TableColumn<InstanceRowData, String> instanceIdCol = new TableColumn<>("Instance ID");
        instanceIdCol.setCellValueFactory(cellData -> cellData.getValue().instanceIdProperty());
        instanceIdCol.setPrefWidth(150);

        TableColumn<InstanceRowData, Number> ipCountCol = new TableColumn<>("Secondary IPs");
        ipCountCol.setCellValueFactory(cellData -> cellData.getValue().ipCountProperty());
        ipCountCol.setPrefWidth(100);
        ipCountCol.getStyleClass().add("align-center");

        TableColumn<InstanceRowData, String> ipsPreviewCol = new TableColumn<>("Public IPs");
        ipsPreviewCol.setCellValueFactory(cellData -> cellData.getValue().ipsPreviewProperty());
        ipsPreviewCol.setPrefWidth(250);

        TableColumn<InstanceRowData, Number> rdnsCountCol = new TableColumn<>("With RDNS");
        rdnsCountCol.setCellValueFactory(cellData -> cellData.getValue().rdnsCountProperty());
        rdnsCountCol.setPrefWidth(80);
        rdnsCountCol.getStyleClass().add("align-center");

        instancesTable.getColumns().addAll(selectCol, instanceNameCol, instanceIdCol, ipCountCol, ipsPreviewCol, rdnsCountCol);

        // Selection listener
        instancesData.addListener((javafx.collections.ListChangeListener<InstanceRowData>) c -> {
            while (c.next()) {
                if (c.wasAdded()) {
                    c.getAddedSubList().forEach(row ->
                            row.selectedProperty().addListener((obs, old, val) -> updateSelectionCount())
                    );
                }
            }
            updateSelectionCount();
        });

        // Double-click to show IP details
        instancesTable.setRowFactory(tv -> {
            TableRow<InstanceRowData> row = new TableRow<>();
            row.setOnMouseClicked(event -> {
                if (event.getClickCount() == 2 && !row.isEmpty()) {
                    showInstanceIPsDialog(row.getItem());
                }
            });
            return row;
        });

        // Context menu
        setupTableContextMenu();

        Label hint = new Label("Double-click an instance to view its secondary IPs. Select instances to renew ALL their secondary public IPs.");
        hint.getStyleClass().add("label-helper");

        com.agency.mtacontrol.ui.TableViewEnhancer<InstanceRowData> enhancer =
                new com.agency.mtacontrol.ui.TableViewEnhancer<>(instancesTable);
        javafx.scene.layout.HBox tableToolbar = enhancer.buildCompactToolbar();

        section.getChildren().addAll(header, tableToolbar, instancesTable, hint);
        return section;
    }

    private void setupTableContextMenu() {
        ContextMenu contextMenu = new ContextMenu();
        MenuItem viewIPs = new MenuItem("View Instance IPs");
        viewIPs.setOnAction(e -> {
            InstanceRowData selected = instancesTable.getSelectionModel().getSelectedItem();
            if (selected != null) {
                showInstanceIPsDialog(selected);
            }
        });
        MenuItem copyInstanceId = new MenuItem("Copy Instance ID");
        copyInstanceId.setOnAction(e -> {
            InstanceRowData selected = instancesTable.getSelectionModel().getSelectedItem();
            if (selected != null) {
                copyToClipboard(selected.getInstanceId());
            }
        });
        MenuItem copyIPs = new MenuItem("Copy Public IPs");
        copyIPs.setOnAction(e -> {
            InstanceRowData selected = instancesTable.getSelectionModel().getSelectedItem();
            if (selected != null) {
                List<SecondaryIPInfo> ips = ipsByInstance.get(selected.getInstanceId());
                if (ips != null) {
                    String ipList = ips.stream()
                            .filter(ip -> ip.hasPublicIp && ip.publicIp != null)
                            .map(ip -> ip.publicIp)
                            .collect(Collectors.joining("\n"));
                    if (!ipList.isEmpty()) {
                        copyToClipboard(ipList);
                    }
                }
            }
        });
        contextMenu.getItems().addAll(viewIPs, new SeparatorMenuItem(), copyInstanceId, copyIPs);
        instancesTable.setContextMenu(contextMenu);
    }

    private void showInstanceIPsDialog(InstanceRowData instance) {
        List<SecondaryIPInfo> ips = ipsByInstance.get(instance.getInstanceId());
        if (ips == null || ips.isEmpty()) {
            showInfo("No IPs", "No secondary IPs found for this instance.");
            return;
        }

        Dialog<Void> dialog = new Dialog<>();
        dialog.setTitle("Instance IPs - " + instance.getInstanceName());
        dialog.initModality(Modality.APPLICATION_MODAL);

        VBox content = new VBox(10);
        content.setPadding(new Insets(16));
        content.setPrefWidth(600);

        Label header = new Label("Secondary Public IPs for " + instance.getInstanceName());
        header.getStyleClass().add("label-subtitle");

        TableView<SecondaryIPInfo> ipTable = new TableView<>(FXCollections.observableArrayList(ips));
        ipTable.setPrefHeight(200);

        TableColumn<SecondaryIPInfo, String> privateIpCol = new TableColumn<>("Private IP");
        privateIpCol.setCellValueFactory(cell -> new SimpleStringProperty(cell.getValue().privateIp));

        TableColumn<SecondaryIPInfo, String> publicIpCol = new TableColumn<>("Public IP");
        publicIpCol.setCellValueFactory(cell -> new SimpleStringProperty(
                cell.getValue().hasPublicIp ? cell.getValue().publicIp : "(none)"));

        TableColumn<SecondaryIPInfo, String> hasPublicIpCol = new TableColumn<>("Has Public IP");
        hasPublicIpCol.setCellValueFactory(cell -> new SimpleStringProperty(cell.getValue().hasPublicIp ? "Yes" : "No"));
        hasPublicIpCol.setPrefWidth(90);

        TableColumn<SecondaryIPInfo, String> rdnsCol = new TableColumn<>("Current RDNS");
        rdnsCol.setCellValueFactory(cell -> new SimpleStringProperty(
                cell.getValue().currentRdns != null ? cell.getValue().currentRdns : "-"));

        TableColumn<SecondaryIPInfo, String> hasRdnsCol = new TableColumn<>("Has RDNS");
        hasRdnsCol.setCellValueFactory(cell -> new SimpleStringProperty(cell.getValue().hasRdns ? "Yes" : "No"));
        hasRdnsCol.setPrefWidth(70);

        ipTable.getColumns().addAll(privateIpCol, publicIpCol, hasPublicIpCol, rdnsCol, hasRdnsCol);
        ipTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);

        content.getChildren().addAll(header, ipTable);

        dialog.getDialogPane().setContent(content);
        dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
        dialog.showAndWait();
    }

    private HBox buildActionRow() {
        HBox row = new HBox(12);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(8, 0, 8, 0));

        // Full renewal button
        renewBtn = new Button("▶ Start Renewal");
        renewBtn.getStyleClass().addAll("button", "button-success", "button-lg");
        renewBtn.setGraphic(createIcon(FontAwesomeSolid.PLAY));
        // The legacy in-dialog executeRenewal() orchestrator has been
        // retired; both the primary button and the Advanced View now route
        // through SecondaryIpRenewalOperation via the unified runner.
        renewBtn.setOnAction(e -> launchInAdvancedRunner());

        // Advanced View — route the same renewal flow through the unified
        // runner with before/after per-instance table and streaming logs.
        Button advancedBtn = new Button("Advanced View");
        advancedBtn.getStyleClass().addAll("button", "button-secondary");
        advancedBtn.setGraphic(createIcon(FontAwesomeSolid.ROCKET));
        advancedBtn.setTooltip(new Tooltip(
                "Open the unified runner: phase stepper, live before/after IP columns, streaming logs."));
        advancedBtn.setOnAction(e -> launchInAdvancedRunner());

        // Stop/pause/resume/background buttons have been removed. They only
        // made sense when the dialog hosted execution itself — the legacy
        // executeRenewal() path owned them. Now that the primary button
        // routes straight to the unified runner (which closes the dialog),
        // the runtime-control buttons are unreachable and have been deleted.
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        statusLabel = new Label("Ready");
        statusLabel.getStyleClass().add("label-field");

        row.getChildren().addAll(renewBtn, advancedBtn, spacer, statusLabel);
        return row;
    }

    /**
     * Build the results panel used by {@link #autoLoadInstances()} to show
     * loading status and instance counts. The full execution phase stepper
     * that used to live here has been retired — the runner owns it now.
     */
    private VBox buildResultSection() {
        VBox section = new VBox(8);

        Label resultLabel = new Label("Instances");
        resultLabel.getStyleClass().add("label-field");

        resultArea = new TextArea();
        resultArea.setEditable(false);
        resultArea.setPrefHeight(100);
        resultArea.setWrapText(true);
        resultArea.getStyleClass().add("mono");
        resultArea.setPromptText("Select instances and click 'Start Renewal' to begin...");

        section.getChildren().addAll(resultLabel, resultArea);
        return section;
    }

    // ==================== Configuration Popup Dialogs ====================

    private void showRdnsConfigDialog() {
        Dialog<RdnsConfiguration> dialog = new Dialog<>();
        dialog.setTitle("RDNS Settings");
        dialog.setHeaderText("Configure reverse DNS (PTR) for renewed Elastic IPs");
        dialog.initModality(Modality.APPLICATION_MODAL);
        dialog.setResizable(true);

        // Make dialog responsive
        dialog.getDialogPane().setMinWidth(600);
        dialog.getDialogPane().setMinHeight(500);
        dialog.getDialogPane().setPrefWidth(700);
        dialog.getDialogPane().setPrefHeight(600);
        dialog.getDialogPane().setMaxWidth(Double.MAX_VALUE);
        dialog.getDialogPane().setMaxHeight(Double.MAX_VALUE);

        // Dialog content with responsive sizing
        VBox content = new VBox(12);
        content.setPadding(new Insets(16));
        content.setMaxWidth(Double.MAX_VALUE);
        VBox.setVgrow(content, Priority.ALWAYS);

        // ============ DNS Provider Selection ============
        HBox providerBox = new HBox(12);
        providerBox.setAlignment(Pos.CENTER_LEFT);
        Label providerLabel = new Label("DNS Provider:");
        providerLabel.setMinWidth(110);
        ComboBox<String> providerCombo = new ComboBox<>();
        providerCombo.getItems().addAll("DeSec", "Cloudflare", "Namecheap", "GoDaddy");
        providerCombo.setValue(rdnsConfig.dnsProvider != null ? rdnsConfig.dnsProvider : "DeSec");
        providerCombo.setPrefWidth(200);
        providerBox.getChildren().addAll(providerLabel, providerCombo);

        // ============ Account Selection ============
        HBox accountBox = new HBox(12);
        accountBox.setAlignment(Pos.CENTER_LEFT);
        accountBox.setMaxWidth(Double.MAX_VALUE);
        Label accountLabel = new Label("Account:");
        accountLabel.setMinWidth(110);
        ComboBox<String> accountCombo = new ComboBox<>();
        accountCombo.setMaxWidth(Double.MAX_VALUE);
        accountCombo.setPromptText("Select an account");
        HBox.setHgrow(accountCombo, Priority.ALWAYS);
        accountBox.getChildren().addAll(accountLabel, accountCombo);

        // ============ Domain Selection (for DeSec) ============
        VBox domainSection = new VBox(8);

        HBox domainTypeBox = new HBox(12);
        domainTypeBox.setAlignment(Pos.CENTER_LEFT);
        Label domainTypeLabel = new Label("Domain:");
        domainTypeLabel.setMinWidth(110);
        ToggleGroup domainToggle = new ToggleGroup();
        RadioButton useExistingRb = new RadioButton("Use existing domain");
        useExistingRb.setToggleGroup(domainToggle);
        useExistingRb.setSelected(!rdnsConfig.desecCreateNew);
        RadioButton createNewRb = new RadioButton("Create new domain");
        createNewRb.setToggleGroup(domainToggle);
        createNewRb.setSelected(rdnsConfig.desecCreateNew);
        domainTypeBox.getChildren().addAll(domainTypeLabel, useExistingRb, createNewRb);

        // Existing domain combo (responsive)
        HBox existingDomainBox = new HBox(12);
        existingDomainBox.setAlignment(Pos.CENTER_LEFT);
        existingDomainBox.setMaxWidth(Double.MAX_VALUE);
        Label existingDomainLabel = new Label("");
        existingDomainLabel.setMinWidth(110);
        ComboBox<String> existingDomainCombo = new ComboBox<>();
        existingDomainCombo.setMaxWidth(Double.MAX_VALUE);
        existingDomainCombo.setPromptText("Select existing domain");
        HBox.setHgrow(existingDomainCombo, Priority.ALWAYS);
        existingDomainBox.getChildren().addAll(existingDomainLabel, existingDomainCombo);

        // New domain text field (responsive) with random word generator
        HBox newDomainBox = new HBox(8);
        newDomainBox.setAlignment(Pos.CENTER_LEFT);
        newDomainBox.setMaxWidth(Double.MAX_VALUE);
        Label newDomainLabel = new Label("");
        newDomainLabel.setMinWidth(110);
        TextField newDomainField = new TextField(rdnsConfig.desecNewDomain != null ? rdnsConfig.desecNewDomain : "{random}");
        newDomainField.setPromptText("{random} or custom name");
        newDomainField.setMaxWidth(Double.MAX_VALUE);
        newDomainField.setDisable(true);
        com.agency.mtacontrol.util.DnsShortcodeProcessor.attach(newDomainField, "DOMAIN");
        HBox.setHgrow(newDomainField, Priority.ALWAYS);

        Button genDomainBtn = new Button("🎲 Generate");
        genDomainBtn.getStyleClass().addAll("button", "button-sm");
        genDomainBtn.setTooltip(new Tooltip("Generate random domain name"));
        genDomainBtn.setOnAction(e -> newDomainField.setText(generateRandomWords()));
        genDomainBtn.setDisable(true);

        newDomainBox.getChildren().addAll(newDomainLabel, newDomainField, genDomainBtn);

        Label domainNote = new Label("Note: Free DeSec accounts allow only 1 domain. Creating a new domain will delete the existing one.");
        domainNote.getStyleClass().add("label-error");
        domainNote.setWrapText(true);
        domainNote.setVisible(false);
        domainNote.setManaged(false);

        domainSection.getChildren().addAll(domainTypeBox, existingDomainBox, newDomainBox, domainNote);

        // Toggle between existing and new domain
        useExistingRb.selectedProperty().addListener((obs, old, val) -> {
            existingDomainCombo.setDisable(!val);
            newDomainField.setDisable(val);
            genDomainBtn.setDisable(val);
            domainNote.setVisible(!val && !existingDomainCombo.getItems().isEmpty());
            domainNote.setManaged(!val && !existingDomainCombo.getItems().isEmpty());
        });

        // ============ Hostname Pattern ============
        HBox patternBox = new HBox(8);
        patternBox.setAlignment(Pos.CENTER_LEFT);
        patternBox.setMaxWidth(Double.MAX_VALUE);
        Label patternLabel = new Label("Hostname Pattern:");
        patternLabel.setMinWidth(110);
        TextField patternField = new TextField(rdnsConfig.pattern != null ? rdnsConfig.pattern : "{random}-{ip_last}");
        patternField.setPromptText("{random}-{ip_last} or mail-{index}");
        com.agency.mtacontrol.util.DnsShortcodeProcessor.attach(patternField, "PTR");
        patternField.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(patternField, Priority.ALWAYS);

        Button genPatternBtn = new Button("🎲 Generate");
        genPatternBtn.getStyleClass().addAll("button", "button-sm");
        genPatternBtn.setTooltip(new Tooltip("Generate random hostname"));
        genPatternBtn.setOnAction(e -> patternField.setText(generateRandomWords()));

        patternBox.getChildren().addAll(patternLabel, patternField, genPatternBtn);

        // Pattern help text
        Label patternHelp = new Label("Patterns: {random_unique_word} = random word, {ip} = full IP (1-2-3-4), {ip_last} = last octet, {index} = sequence number");
        patternHelp.getStyleClass().add("label-caption");
        patternHelp.setWrapText(true);
        patternHelp.setMaxWidth(Double.MAX_VALUE);

        // ============ IPs to add to DNS ============
        HBox ipCountBox = new HBox(12);
        ipCountBox.setAlignment(Pos.CENTER_LEFT);
        Label ipCountLabel = new Label("IPs to add to DNS:");
        ipCountLabel.setMinWidth(110);
        Spinner<Integer> ipCountSpinner = new Spinner<>(1, 100, rdnsConfig.ipsToAddToDns > 0 ? rdnsConfig.ipsToAddToDns : 3, 1);
        ipCountSpinner.setEditable(true);
        ipCountSpinner.setPrefWidth(100);
        ipCountSpinner.getEditor().textProperty().addListener((obs, oldVal, newVal) -> {
            if (!newVal.matches("\\d*")) {
                ipCountSpinner.getEditor().setText(oldVal);
            }
        });
        Label ipCountUnit = new Label("IP(s)");
        ipCountUnit.getStyleClass().add("label-caption");
        ipCountBox.getChildren().addAll(ipCountLabel, ipCountSpinner, ipCountUnit);

        Label ipCountHelp = new Label("(Number of A records to add to domain - AWS requires A record before setting PTR)");
        ipCountHelp.getStyleClass().add("label-helper");
        ipCountHelp.setWrapText(true);
        ipCountHelp.setMaxWidth(Double.MAX_VALUE);

        // ============ DNS Propagation Delay ============
        HBox propagationBox = new HBox(12);
        propagationBox.setAlignment(Pos.CENTER_LEFT);
        Label propagationLabel = new Label("DNS Propagation:");
        propagationLabel.setMinWidth(110);
        Spinner<Integer> propagationSpinner = new Spinner<>(0, 300, rdnsConfig.dnsPropagationSeconds > 0 ? rdnsConfig.dnsPropagationSeconds : 100, 10);
        propagationSpinner.setEditable(true);
        propagationSpinner.setPrefWidth(100);
        propagationSpinner.getEditor().textProperty().addListener((obs, oldVal, newVal) -> {
            if (!newVal.matches("\\d*")) {
                propagationSpinner.getEditor().setText(oldVal);
            }
        });
        Label propagationUnit = new Label("seconds");
        propagationUnit.getStyleClass().add("label-caption");
        propagationBox.getChildren().addAll(propagationLabel, propagationSpinner, propagationUnit);

        Label propagationHelp = new Label("(Wait time after adding A records before setting PTR on AWS)");
        propagationHelp.getStyleClass().add("label-helper");
        propagationHelp.setWrapText(true);

        // Store selected credentials
        final Credentials[] selectedCredentials = {null};
        final String[] selectedDomain = {""};

        // Load accounts based on provider
        Runnable loadAccounts = () -> {
            accountCombo.getItems().clear();
            existingDomainCombo.getItems().clear();
            selectedCredentials[0] = null;
            String provider = providerCombo.getValue();

            if (vaultService != null) {
                Vault vault = vaultService.getCurrentVault();
                if (vault != null && vault.getVisibleCredentials() != null) {
                    for (Credentials cred : vault.getVisibleCredentials()) {
                        boolean matches = switch (provider) {
                            case "DeSec" -> cred instanceof Credentials.DesecCredentials;
                            case "Cloudflare" -> cred instanceof Credentials.CloudflareCredentials;
                            case "Namecheap" -> cred instanceof Credentials.NamecheapCredentials;
                            case "GoDaddy" -> cred instanceof Credentials.GodaddyCredentials;
                            default -> false;
                        };
                        if (matches) {
                            accountCombo.getItems().add(cred.getLabel());
                        }
                    }
                }
            }

            // Show/hide DeSec domain section
            boolean isDesec = "DeSec".equals(provider);
            domainSection.setVisible(isDesec);
            domainSection.setManaged(isDesec);

            if (accountCombo.getItems().isEmpty()) {
                accountCombo.setPromptText("No " + provider + " accounts configured");
            } else {
                accountCombo.setPromptText("Select an account");
                if (rdnsConfig.dnsAccountLabel != null && accountCombo.getItems().contains(rdnsConfig.dnsAccountLabel)) {
                    accountCombo.setValue(rdnsConfig.dnsAccountLabel);
                } else if (accountCombo.getItems().size() == 1) {
                    accountCombo.getSelectionModel().selectFirst();
                }
            }
        };

        // Load domains when account is selected
        accountCombo.valueProperty().addListener((obs, old, val) -> {
            if (val == null) return;
            existingDomainCombo.getItems().clear();
            selectedCredentials[0] = null;

            String provider = providerCombo.getValue();
            if (vaultService != null) {
                Vault vault = vaultService.getCurrentVault();
                if (vault != null && vault.getVisibleCredentials() != null) {
                    for (Credentials cred : vault.getVisibleCredentials()) {
                        if (val.equals(cred.getLabel())) {
                            selectedCredentials[0] = cred;

                            if ("DeSec".equals(provider) && cred instanceof Credentials.DesecCredentials desecCred) {
                                // Load domains from DeSec API
                                loadDesecDomains(desecCred.getApiToken(), existingDomainCombo, domainNote);
                            }
                            break;
                        }
                    }
                }
            }
        });

        providerCombo.valueProperty().addListener((obs, old, val) -> loadAccounts.run());

        // Initial load
        loadAccounts.run();

        content.getChildren().addAll(providerBox, accountBox, domainSection, patternBox, patternHelp,
                ipCountBox, ipCountHelp, propagationBox, propagationHelp);

        // Buttons
        ButtonType saveBtn = new ButtonType("Save Settings", ButtonBar.ButtonData.OK_DONE);
        ButtonType cancelBtn = new ButtonType("Cancel", ButtonBar.ButtonData.CANCEL_CLOSE);
        dialog.getDialogPane().getButtonTypes().addAll(saveBtn, cancelBtn);
        dialog.getDialogPane().setContent(content);

        dialog.setResultConverter(buttonType -> {
            if (buttonType == saveBtn) {
                RdnsConfiguration config = new RdnsConfiguration();
                config.enabled = true;
                config.dnsProvider = providerCombo.getValue();
                config.dnsAccountLabel = accountCombo.getValue();

                // Domain settings
                if ("DeSec".equals(providerCombo.getValue())) {
                    config.desecCreateNew = createNewRb.isSelected();
                    if (config.desecCreateNew) {
                        config.desecNewDomain = newDomainField.getText().trim();
                        String newDom = config.desecNewDomain;
                        config.dnsDomain = newDom.endsWith(".dedyn.io") ? newDom : newDom + ".dedyn.io";
                    } else {
                        config.dnsDomain = existingDomainCombo.getValue();
                    }
                }

                // Pattern settings
                config.pattern = patternField.getText().trim();
                config.ipsToAddToDns = ipCountSpinner.getValue();
                config.dnsPropagationSeconds = propagationSpinner.getValue();

                // Extract domain from pattern if needed
                if (config.dnsDomain != null && !config.dnsDomain.isEmpty()) {
                    config.domain = config.dnsDomain;
                }

                return config;
            }
            return null;
        });

        Optional<RdnsConfiguration> result = dialog.showAndWait();
        result.ifPresent(config -> {
            this.rdnsConfig = config;
            // Also update dnsProviderConfig for backwards compatibility
            this.dnsProviderConfig.enabled = config.enabled;
            this.dnsProviderConfig.provider = config.dnsProvider;
            this.dnsProviderConfig.accountLabel = config.dnsAccountLabel;
            this.dnsProviderConfig.domain = config.dnsDomain;
            showInfo("RDNS Settings", "RDNS settings updated successfully.");
        });
    }

    /**
     * Load DeSec domains asynchronously.
     */
    private void loadDesecDomains(String apiToken, ComboBox<String> domainCombo, Label warningLabel) {
        CompletableFuture.runAsync(() -> {
            try {
                DesecAccountManager mgr = new DesecAccountManager();
                List<DesecAccountManager.DomainInfo> domains = mgr.listDomains(apiToken);
                Platform.runLater(() -> {
                    domainCombo.getItems().clear();
                    for (DesecAccountManager.DomainInfo d : domains) {
                        domainCombo.getItems().add(d.name);
                    }
                    if (!domains.isEmpty()) {
                        if (rdnsConfig.dnsDomain != null && domainCombo.getItems().contains(rdnsConfig.dnsDomain)) {
                            domainCombo.setValue(rdnsConfig.dnsDomain);
                        } else {
                            domainCombo.getSelectionModel().selectFirst();
                        }
                        warningLabel.setVisible(false);
                        warningLabel.setManaged(false);
                    }
                });
            } catch (Exception e) {
                log.error("Failed to load DeSec domains: {}", e.getMessage());
                Platform.runLater(() -> {
                    domainCombo.setPromptText("Error loading domains");
                });
            }
        });
    }

    /**
     * Generate hostname from pattern using IP and index.
     * Supports: {random_unique_word}, {ip}, {ip_last}, {index}
     */
    private String generateHostnameFromPattern(String publicIp, String pattern, String domain, int index) {
        String hostname = pattern;

        // Process {random_unique_word} shortcode - each occurrence gets a unique word
        while (hostname.contains("{random_unique_word}")) {
            hostname = hostname.replaceFirst("\\{random_unique_word\\}", generateRandomWords());
        }

        hostname = hostname.replace("{ip}", publicIp.replace(".", "-"));

        String[] octets = publicIp.split("\\.");
        if (octets.length == 4) {
            hostname = hostname.replace("{ip_last}", octets[3]);
        }
        hostname = hostname.replace("{index}", String.valueOf(index));

        if (!hostname.contains(".")) {
            hostname = hostname + "." + domain;
        }

        return hostname;
    }

    private List<String> loadDomainsForAccount(String provider, String accountLabel) throws Exception {
        if (vaultService == null) return new ArrayList<>();

        Vault vault = vaultService.getCurrentVault();
        if (vault == null || vault.getVisibleCredentials() == null) return new ArrayList<>();

        for (Credentials cred : vault.getVisibleCredentials()) {
            if (!accountLabel.equals(cred.getLabel())) continue;

            return switch (provider) {
                case "DeSec" -> {
                    if (cred instanceof Credentials.DesecCredentials desecCred) {
                        DesecAccountManager mgr = new DesecAccountManager();
                        List<DesecAccountManager.DomainInfo> domains = mgr.listDomains(desecCred.getApiToken());
                        yield domains.stream().map(d -> d.name).collect(Collectors.toList());
                    }
                    yield new ArrayList<String>();
                }
                case "Cloudflare" -> {
                    if (cred instanceof Credentials.CloudflareCredentials cfCred) {
                        CloudflareDnsService cf = new CloudflareDnsService(cfCred.getApiToken(), null, null);
                        yield cf.listDomains();
                    }
                    yield new ArrayList<String>();
                }
                case "Namecheap" -> {
                    if (cred instanceof Credentials.NamecheapCredentials ncCred) {
                        NamecheapDnsService nc = new NamecheapDnsService(
                                ncCred.getApiUser(), ncCred.getApiKey(),
                                ncCred.getUsername(), ncCred.getClientIp(), null);
                        yield nc.listDomains();
                    }
                    yield new ArrayList<String>();
                }
                case "GoDaddy" -> {
                    if (cred instanceof Credentials.GodaddyCredentials gdCred) {
                        GodaddyDnsService gd = new GodaddyDnsService(gdCred.getApiKey(), gdCred.getApiSecret(), null);
                        yield gd.listDomains();
                    }
                    yield new ArrayList<String>();
                }
                default -> new ArrayList<String>();
            };
        }
        return new ArrayList<>();
    }

    private void showAddDnsAccountDialog(String provider, ComboBox<String> accountCombo) {
        Dialog<Void> dialog = new Dialog<>();
        dialog.setTitle("Add " + provider + " Account");
        dialog.initModality(Modality.APPLICATION_MODAL);

        VBox content = new VBox(12);
        content.setPadding(new Insets(16));
        content.setPrefWidth(400);

        TextField labelField = new TextField();
        labelField.setPromptText("Account label (e.g., My " + provider + ")");

        content.getChildren().addAll(new Label("Label:"), labelField);

        // Provider-specific fields
        switch (provider) {
            case "DeSec" -> {
                PasswordField tokenField = new PasswordField();
                tokenField.setPromptText("API Token");
                content.getChildren().addAll(new Label("API Token:"), tokenField);

                dialog.setResultConverter(buttonType -> {
                    if (buttonType == ButtonType.OK && vaultService != null) {
                        Credentials.DesecCredentials cred = new Credentials.DesecCredentials();
                        cred.setLabel(labelField.getText().trim());
                        cred.setApiToken(tokenField.getText().trim());
                        saveCredential(cred, accountCombo);
                    }
                    return null;
                });
            }
            case "Cloudflare" -> {
                PasswordField tokenField = new PasswordField();
                tokenField.setPromptText("API Token");
                content.getChildren().addAll(new Label("API Token:"), tokenField);

                dialog.setResultConverter(buttonType -> {
                    if (buttonType == ButtonType.OK && vaultService != null) {
                        Credentials.CloudflareCredentials cred = new Credentials.CloudflareCredentials();
                        cred.setLabel(labelField.getText().trim());
                        cred.setApiToken(tokenField.getText().trim());
                        saveCredential(cred, accountCombo);
                    }
                    return null;
                });
            }
            case "Namecheap" -> {
                TextField apiUserField = new TextField();
                apiUserField.setPromptText("API User");
                PasswordField apiKeyField = new PasswordField();
                apiKeyField.setPromptText("API Key");
                TextField usernameField = new TextField();
                usernameField.setPromptText("Username");
                TextField clientIpField = new TextField();
                clientIpField.setPromptText("Whitelisted Client IP");

                content.getChildren().addAll(
                        new Label("API User:"), apiUserField,
                        new Label("API Key:"), apiKeyField,
                        new Label("Username:"), usernameField,
                        new Label("Client IP:"), clientIpField
                );

                dialog.setResultConverter(buttonType -> {
                    if (buttonType == ButtonType.OK && vaultService != null) {
                        Credentials.NamecheapCredentials cred = new Credentials.NamecheapCredentials();
                        cred.setLabel(labelField.getText().trim());
                        cred.setApiUser(apiUserField.getText().trim());
                        cred.setApiKey(apiKeyField.getText().trim());
                        cred.setUsername(usernameField.getText().trim());
                        cred.setClientIp(clientIpField.getText().trim());
                        saveCredential(cred, accountCombo);
                    }
                    return null;
                });
            }
            case "GoDaddy" -> {
                PasswordField apiKeyField = new PasswordField();
                apiKeyField.setPromptText("API Key");
                PasswordField apiSecretField = new PasswordField();
                apiSecretField.setPromptText("API Secret");

                content.getChildren().addAll(
                        new Label("API Key:"), apiKeyField,
                        new Label("API Secret:"), apiSecretField
                );

                dialog.setResultConverter(buttonType -> {
                    if (buttonType == ButtonType.OK && vaultService != null) {
                        Credentials.GodaddyCredentials cred = new Credentials.GodaddyCredentials();
                        cred.setLabel(labelField.getText().trim());
                        cred.setApiKey(apiKeyField.getText().trim());
                        cred.setApiSecret(apiSecretField.getText().trim());
                        saveCredential(cred, accountCombo);
                    }
                    return null;
                });
            }
        }

        dialog.getDialogPane().setContent(content);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        dialog.showAndWait();
    }

    private void saveCredential(Credentials cred, ComboBox<String> accountCombo) {
        if (vaultService == null) return;

        Vault vault = vaultService.getCurrentVault();
        if (vault != null) {
            vault.addCredential(cred);
            vaultService.saveCurrentVaultAsync();
            accountCombo.getItems().add(cred.getLabel());
            accountCombo.setValue(cred.getLabel());
            showInfo("Account Added", cred.getLabel() + " account added successfully.");
        }
    }

    /**
     * Create DNS provider instance based on provider type and account credentials.
     */
    private DnsProvider createDnsProvider(String provider, String accountLabel, String domain) {
        if (vaultService == null || provider == null || accountLabel == null || domain == null) {
            return null;
        }

        Vault vault = vaultService.getCurrentVault();
        if (vault == null || vault.getVisibleCredentials() == null) {
            return null;
        }

        for (Credentials cred : vault.getVisibleCredentials()) {
            if (!accountLabel.equals(cred.getLabel())) continue;

            try {
                return switch (provider) {
                    case "DeSec" -> {
                        if (cred instanceof Credentials.DesecCredentials desecCred) {
                            yield new DesecDnsService(desecCred.getApiToken(), domain);
                        }
                        yield null;
                    }
                    case "Cloudflare" -> {
                        if (cred instanceof Credentials.CloudflareCredentials cfCred) {
                            // For Cloudflare, we need to get the zone ID from the domain
                            CloudflareDnsService cf = new CloudflareDnsService(cfCred.getApiToken(), null, null);
                            CloudflareDnsService.ZoneInfo zoneInfo = cf.getZoneByName(domain);
                            if (zoneInfo != null) {
                                yield new CloudflareDnsService(cfCred.getApiToken(), zoneInfo.id, domain);
                            }
                        }
                        yield null;
                    }
                    case "Namecheap" -> {
                        if (cred instanceof Credentials.NamecheapCredentials ncCred) {
                            yield new NamecheapDnsService(ncCred.getApiUser(), ncCred.getApiKey(),
                                    ncCred.getUsername(), ncCred.getClientIp(), domain);
                        }
                        yield null;
                    }
                    case "GoDaddy" -> {
                        if (cred instanceof Credentials.GodaddyCredentials gdCred) {
                            yield new GodaddyDnsService(gdCred.getApiKey(), gdCred.getApiSecret(), domain);
                        }
                        yield null;
                    }
                    default -> null;
                };
            } catch (Exception e) {
                log.error("Failed to create DNS provider {}: {}", provider, e.getMessage());
                return null;
            }
        }
        return null;
    }

    /**
     * Get the DeSec API token for a specific account label.
     */
    private String getDesecApiToken(String accountLabel) {
        if (vaultService == null || accountLabel == null) {
            return null;
        }

        Vault vault = vaultService.getCurrentVault();
        if (vault == null || vault.getVisibleCredentials() == null) {
            return null;
        }

        for (Credentials cred : vault.getVisibleCredentials()) {
            if (accountLabel.equals(cred.getLabel()) && cred instanceof Credentials.DesecCredentials desecCred) {
                return desecCred.getApiToken();
            }
        }
        return null;
    }

    private void showDnsProviderDialog() {
        Dialog<DnsProviderConfig> dialog = new Dialog<>();
        dialog.setTitle("DNS Provider Configuration");
        dialog.initModality(Modality.APPLICATION_MODAL);

        VBox content = new VBox(12);
        content.setPadding(new Insets(16));
        content.setPrefWidth(500);

        CheckBox enableDns = new CheckBox("Enable Forward DNS (A records)");
        enableDns.setSelected(dnsProviderConfig.enabled);
        enableDns.getStyleClass().add("label-field");

        VBox configSection = new VBox(12);
        configSection.setPadding(new Insets(10, 0, 0, 20));

        // Provider
        Label providerLabel = new Label("DNS Provider:");
        ComboBox<String> providerCombo = new ComboBox<>();
        providerCombo.getItems().add("DeSec");
        providerCombo.setValue("DeSec");

        // Account
        Label accountLabel = new Label("Account:");
        ComboBox<String> accountCombo = new ComboBox<>();
        accountCombo.setPromptText("Select account");
        accountCombo.setPrefWidth(250);

        // Load accounts from vault
        if (vaultService != null) {
            Vault vault = vaultService.getCurrentVault();
            if (vault != null && vault.getVisibleCredentials() != null) {
                for (Credentials cred : vault.getVisibleCredentials()) {
                    if (cred instanceof Credentials.DesecCredentials) {
                        accountCombo.getItems().add(cred.getLabel());
                    }
                }
            }
        }

        if (dnsProviderConfig.accountLabel != null) {
            accountCombo.setValue(dnsProviderConfig.accountLabel);
        }

        Button addAccountBtn = new Button("Add Account");
        addAccountBtn.setOnAction(e -> {
            showAddAccountDialog();
            // Refresh accounts
            accountCombo.getItems().clear();
            if (vaultService != null) {
                Vault vault = vaultService.getCurrentVault();
                if (vault != null && vault.getVisibleCredentials() != null) {
                    for (Credentials cred : vault.getVisibleCredentials()) {
                        if (cred instanceof Credentials.DesecCredentials) {
                            accountCombo.getItems().add(cred.getLabel());
                        }
                    }
                }
            }
        });

        // Domain
        Label domainLabel = new Label("Domain:");
        ComboBox<String> domainCombo = new ComboBox<>();
        domainCombo.setPromptText("Select domain");
        domainCombo.setPrefWidth(250);

        Button refreshDomainsBtn = new Button();
        refreshDomainsBtn.setGraphic(createIcon(FontAwesomeSolid.SYNC));
        refreshDomainsBtn.setTooltip(new Tooltip("Refresh domains"));

        Label statusLabel = new Label("");
        statusLabel.getStyleClass().add("label-caption");

        // Load domains when account selected
        accountCombo.valueProperty().addListener((obs, old, val) -> {
            if (val == null) return;
            domainCombo.getItems().clear();
            statusLabel.setText("Loading domains...");
            com.agency.mtacontrol.ui.theme.StyleUtils.applyTextColor(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.TextColor.PRIMARY); // dynamic color

            CompletableFuture.runAsync(() -> {
                try {
                    Credentials.DesecCredentials creds = findDesecCredentials(val);
                    if (creds != null) {
                        DesecAccountManager mgr = new DesecAccountManager();
                        List<DesecAccountManager.DomainInfo> domains = mgr.listDomains(creds.getApiToken());
                        Platform.runLater(() -> {
                            for (DesecAccountManager.DomainInfo d : domains) {
                                domainCombo.getItems().add(d.name);
                            }
                            if (!domains.isEmpty()) {
                                domainCombo.getSelectionModel().selectFirst();
                                statusLabel.setText("Found " + domains.size() + " domain(s)");
                                com.agency.mtacontrol.ui.theme.StyleUtils.applyTextColor(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.TextColor.SUCCESS_DARK);
                            } else {
                                statusLabel.setText("No domains found");
                                com.agency.mtacontrol.ui.theme.StyleUtils.applyTextColor(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.TextColor.WARNING);
                            }
                        });
                    }
                } catch (Exception ex) {
                    Platform.runLater(() -> {
                        statusLabel.setText("Error: " + ex.getMessage());
                        com.agency.mtacontrol.ui.theme.StyleUtils.applyTextColor(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.TextColor.DANGER);
                    });
                }
            });
        });

        refreshDomainsBtn.setOnAction(e -> {
            String val = accountCombo.getValue();
            if (val != null) {
                accountCombo.setValue(null);
                accountCombo.setValue(val);
            }
        });

        if (dnsProviderConfig.domain != null) {
            domainCombo.setValue(dnsProviderConfig.domain);
        }

        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(10);
        grid.add(providerLabel, 0, 0);
        grid.add(providerCombo, 1, 0);
        grid.add(accountLabel, 0, 1);
        HBox accountRow = new HBox(8, accountCombo, addAccountBtn);
        grid.add(accountRow, 1, 1);
        grid.add(domainLabel, 0, 2);
        HBox domainRow = new HBox(8, domainCombo, refreshDomainsBtn);
        grid.add(domainRow, 1, 2);
        grid.add(statusLabel, 1, 3);

        configSection.getChildren().add(grid);
        configSection.disableProperty().bind(enableDns.selectedProperty().not());

        content.getChildren().addAll(enableDns, configSection);

        dialog.getDialogPane().setContent(content);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);

        dialog.setResultConverter(buttonType -> {
            if (buttonType == ButtonType.OK) {
                DnsProviderConfig config = new DnsProviderConfig();
                config.enabled = enableDns.isSelected();
                config.provider = providerCombo.getValue();
                config.accountLabel = accountCombo.getValue();
                config.domain = domainCombo.getValue();
                return config;
            }
            return null;
        });

        Optional<DnsProviderConfig> result = dialog.showAndWait();
        result.ifPresent(config -> {
            this.dnsProviderConfig = config;
            showInfo("DNS Provider", "DNS provider settings updated successfully.");
        });
    }

    private void showDelayConfigDialog() {
        Dialog<DelayConfig> dialog = new Dialog<>();
        dialog.setTitle("Timing & Parallel Configuration");
        dialog.initModality(Modality.APPLICATION_MODAL);

        VBox content = new VBox(12);
        content.setPadding(new Insets(16));
        content.setPrefWidth(600);

        // Info section
        VBox infoSection = new VBox(4);
        Label titleLabel = new Label("Instance IP Renewal - Timing & Parallel Configuration");
        titleLabel.getStyleClass().add("label-section-header");
        Label infoLabel = new Label(
                "Flow: Remove RDNS → Release ALL IPs → WAIT → Allocate new IPs → Set RDNS\n" +
                "Operations run in PARALLEL with controlled concurrency for speed + AWS rate limit safety.");
        infoLabel.getStyleClass().add("label-caption");
        infoLabel.setWrapText(true);
        infoSection.getChildren().addAll(titleLabel, infoLabel);

        GridPane grid = new GridPane();
        grid.setHgap(15);
        grid.setVgap(10);
        grid.setPadding(new Insets(10, 0, 0, 0));

        int row = 0;

        // === PARALLEL PROCESSING SECTION ===
        Label parallelHeader = new Label("⚡ Parallel Processing");
        parallelHeader.getStyleClass().add("label-section-header");
        grid.add(parallelHeader, 0, row, 3, 1);
        row++;

        // Max concurrent operations
        Label concurrentLabel = new Label("Max Concurrent Operations:");
        concurrentLabel.getStyleClass().add("label-field");
        Spinner<Integer> concurrentSpinner = new Spinner<>(1, 10, delayConfig.maxConcurrentOperations);
        concurrentSpinner.setEditable(true);
        concurrentSpinner.setPrefWidth(100);
        Label concurrentHint = new Label("⚡ Parallel threads (1-10, higher = faster but more AWS load)");
        concurrentHint.getStyleClass().add("label-helper");

        grid.add(concurrentLabel, 0, row);
        grid.add(concurrentSpinner, 1, row);
        grid.add(concurrentHint, 2, row);
        row++;

        // Batch delay (between parallel operations)
        Label batchDelayLabel = new Label("Batch Delay (seconds):");
        Spinner<Integer> batchDelaySpinner = new Spinner<>(0, 10, delayConfig.batchDelaySeconds);
        batchDelaySpinner.setEditable(true);
        batchDelaySpinner.setPrefWidth(100);
        Label batchDelayHint = new Label("Stagger delay between parallel requests (AWS rate limit)");
        batchDelayHint.getStyleClass().add("label-helper");

        grid.add(batchDelayLabel, 0, row);
        grid.add(batchDelaySpinner, 1, row);
        grid.add(batchDelayHint, 2, row);
        row++;

        grid.add(new Separator(), 0, row, 3, 1);
        row++;

        // === RELEASE WAIT SECTION ===
        Label releaseWaitLabel = new Label("Release Wait (seconds):");
        releaseWaitLabel.getStyleClass().add("label-field");
        Spinner<Integer> releaseWaitSpinner = new Spinner<>(0, 300, delayConfig.releaseWaitSeconds, 10);
        releaseWaitSpinner.setEditable(true);
        releaseWaitSpinner.setPrefWidth(100);
        Label releaseWaitHint = new Label("⏳ Wait after ALL IPs released before allocating new ones");
        releaseWaitHint.getStyleClass().add("label-helper");

        grid.add(releaseWaitLabel, 0, row);
        grid.add(releaseWaitSpinner, 1, row);
        grid.add(releaseWaitHint, 2, row);
        row++;

        grid.add(new Separator(), 0, row, 3, 1);
        row++;

        // === OTHER TIMING SETTINGS ===
        Label otherHeader = new Label("Other Timing Settings");
        otherHeader.getStyleClass().add("label-field");
        grid.add(otherHeader, 0, row, 3, 1);
        row++;

        // Propagation delay (seconds)
        Label propagationDelayLabel = new Label("DNS Propagation (seconds):");
        Spinner<Integer> propagationDelaySpinner = new Spinner<>(0, 60, delayConfig.propagationDelaySeconds, 1);
        propagationDelaySpinner.setEditable(true);
        propagationDelaySpinner.setPrefWidth(100);
        Label propagationDelayHint = new Label("Wait after RDNS removal for propagation");
        propagationDelayHint.getStyleClass().add("label-helper");

        grid.add(propagationDelayLabel, 0, row);
        grid.add(propagationDelaySpinner, 1, row);
        grid.add(propagationDelayHint, 2, row);
        row++;

        // Retry attempts
        Label retryAttemptsLabel = new Label("Retry Attempts:");
        Spinner<Integer> retryAttemptsSpinner = new Spinner<>(1, 10, delayConfig.retryAttempts);
        retryAttemptsSpinner.setEditable(true);
        retryAttemptsSpinner.setPrefWidth(100);
        Label retryAttemptsHint = new Label("Max retries on failure (with exponential backoff)");
        retryAttemptsHint.getStyleClass().add("label-helper");

        grid.add(retryAttemptsLabel, 0, row);
        grid.add(retryAttemptsSpinner, 1, row);
        grid.add(retryAttemptsHint, 2, row);
        row++;

        // Retry delay (seconds)
        Label retryDelayLabel = new Label("Retry Delay (seconds):");
        Spinner<Integer> retryDelaySpinner = new Spinner<>(1, 30, delayConfig.retryDelaySeconds, 1);
        retryDelaySpinner.setEditable(true);
        retryDelaySpinner.setPrefWidth(100);
        Label retryDelayHint = new Label("Base delay between retries (doubles each retry)");
        retryDelayHint.getStyleClass().add("label-helper");

        grid.add(retryDelayLabel, 0, row);
        grid.add(retryDelaySpinner, 1, row);
        grid.add(retryDelayHint, 2, row);
        row++;

        grid.add(new Separator(), 0, row, 3, 1);
        row++;

        // Estimated time display
        Label estimatedTimeLabel = new Label("Estimated Time:");
        Label estimatedTimeValue = new Label();
        estimatedTimeValue.getStyleClass().add("label-field");

        Runnable updateEstimate = () -> {
            int concurrent = concurrentSpinner.getValue();
            int batchDelay = batchDelaySpinner.getValue();
            int prop = propagationDelaySpinner.getValue();
            int releaseWait = releaseWaitSpinner.getValue();
            int totalIps = getSelectedIPCount();
            if (totalIps == 0) totalIps = 1;

            // With parallel processing: ~6 phases, each phase processes all IPs in parallel batches
            // Time per phase = (totalIps / concurrent) * batchDelay
            int phases = 6;  // Remove RDNS, Release, Allocate, Associate, Set RDNS (some may be skipped)
            int batchesPerPhase = (int) Math.ceil((double) totalIps / concurrent);
            int phaseTime = batchesPerPhase * batchDelay;
            int totalSeconds = (phases * phaseTime) + prop + releaseWait;

            int minutes = totalSeconds / 60;
            int seconds = totalSeconds % 60;
            int selectedInstances = (int) instancesData.stream().filter(InstanceRowData::isSelected).count();
            estimatedTimeValue.setText(String.format("~%dm %ds for %d instance(s) / %d IP(s) @ %d parallel",
                    minutes, seconds, selectedInstances > 0 ? selectedInstances : 1, totalIps, concurrent));
        };

        concurrentSpinner.valueProperty().addListener((obs, old, val) -> updateEstimate.run());
        batchDelaySpinner.valueProperty().addListener((obs, old, val) -> updateEstimate.run());
        propagationDelaySpinner.valueProperty().addListener((obs, old, val) -> updateEstimate.run());
        releaseWaitSpinner.valueProperty().addListener((obs, old, val) -> updateEstimate.run());
        updateEstimate.run();

        grid.add(estimatedTimeLabel, 0, row);
        grid.add(estimatedTimeValue, 1, row, 2, 1);
        row++;

        // === SAVE AS DEFAULT SECTION ===
        grid.add(new Separator(), 0, row, 3, 1);
        row++;

        // Save as default checkbox with icon
        HBox saveDefaultBox = new HBox(8);
        saveDefaultBox.setAlignment(Pos.CENTER_LEFT);

        CheckBox saveAsDefaultCheckbox = new CheckBox("Save as default settings");
        saveAsDefaultCheckbox.getStyleClass().add("label-field");

        FontIcon saveIcon = new FontIcon(FontAwesomeSolid.SAVE);
        saveIcon.setIconSize(14);
        saveIcon.setIconColor(Color.web(AppTheme.PRIMARY));

        Label saveHint = new Label("(These settings will be loaded automatically next time)");
        saveHint.getStyleClass().add("label-helper");

        saveDefaultBox.getChildren().addAll(saveIcon, saveAsDefaultCheckbox, saveHint);
        grid.add(saveDefaultBox, 0, row, 3, 1);

        content.getChildren().addAll(infoSection, grid);

        dialog.getDialogPane().setContent(content);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);

        // Track checkbox state for result
        final boolean[] shouldSaveDefault = {false};
        saveAsDefaultCheckbox.selectedProperty().addListener((obs, old, val) -> shouldSaveDefault[0] = val);

        dialog.setResultConverter(buttonType -> {
            if (buttonType == ButtonType.OK) {
                DelayConfig config = new DelayConfig();
                config.maxConcurrentOperations = concurrentSpinner.getValue();
                config.batchDelaySeconds = batchDelaySpinner.getValue();
                config.retryAttempts = retryAttemptsSpinner.getValue();
                config.retryDelaySeconds = retryDelaySpinner.getValue();
                config.propagationDelaySeconds = propagationDelaySpinner.getValue();
                config.releaseWaitSeconds = releaseWaitSpinner.getValue();
                return config;
            }
            return null;
        });

        Optional<DelayConfig> result = dialog.showAndWait();
        result.ifPresent(config -> {
            this.delayConfig = config;

            // Save as default if checkbox was selected
            if (shouldSaveDefault[0]) {
                saveTimingDefaults();
            } else {
                showInfo("Timing Configuration", "Timing & parallel settings updated for this session.");
            }
        });
    }

    private void showAddAccountDialog() {
        Dialog<Void> dialog = new Dialog<>();
        dialog.setTitle("Add DeSec Account");
        dialog.initModality(Modality.APPLICATION_MODAL);

        VBox content = new VBox(12);
        content.setPadding(new Insets(16));

        TextField labelField = new TextField();
        labelField.setPromptText("Account label (e.g., My DeSec)");

        PasswordField tokenField = new PasswordField();
        tokenField.setPromptText("API Token");

        content.getChildren().addAll(
                new Label("Label:"), labelField,
                new Label("API Token:"), tokenField
        );

        dialog.getDialogPane().setContent(content);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);

        dialog.setResultConverter(buttonType -> {
            if (buttonType == ButtonType.OK) {
                String label = labelField.getText().trim();
                String token = tokenField.getText().trim();

                if (!label.isEmpty() && !token.isEmpty() && vaultService != null) {
                    Credentials.DesecCredentials creds = new Credentials.DesecCredentials();
                    creds.setLabel(label);
                    creds.setApiToken(token);

                    Vault vault = vaultService.getCurrentVault();
                    if (vault != null) {
                        vault.addCredential(creds);
                        vaultService.saveCurrentVaultAsync();
                        showInfo("Account Added", "DeSec account '" + label + "' added successfully.");
                    }
                }
            }
            return null;
        });

        dialog.showAndWait();
    }

    // ==================== SPF Configuration Dialog ====================

    /**
     * Generate a unique random word combination (e.g., "swifthawk", "bluestorm").
     * Uses DataFaker for thousands of unique combinations.
     */
    private String generateRandomWords() {
        return RandomNameGenerator.getInstance().generate("RDNS");
    }

    /**
     * Generate a random subdomain name for SPF groups using memorable words.
     */
    private String generateSpfSubdomain(int groupNum) {
        return RandomNameGenerator.getInstance().generate("SPF:Group" + groupNum);
    }

    /**
     * Generate a random DeSec domain name using memorable words.
     */
    private String generateDesecDomainName() {
        return generateRandomWords();
    }

    /**
     * Clear used random names to allow regeneration (called on each dialog open).
     */
    private void resetRandomNames() {
        // RandomNameGenerator no longer resets — used names are persisted across sessions
    }

    /**
     * Load SPF configuration. Personal "last used" picks (provider/account/domain)
     * come from the per-user {@code UserWorkspace}; team-policy fields
     * (dmarcPolicy, dmarcEmail, enabled, autoCreate) stay on shared Vault.Settings.
     */
    private void loadSpfConfigFromSettings() {
        if (vaultService == null) return;
        Vault vault = vaultService.getCurrentVault();
        if (vault == null || vault.getSettings() == null) return;

        Vault.Settings settings = vault.getSettings();

        // Per-user picks: workspace only. Legacy shared fallback is one-time
        // per user; after first migration we never fall back to the shared
        // field for this user, so picks from other users don't leak.
        String username = com.agency.mtacontrol.security.UserSession.getInstance().getUsername();
        com.agency.mtacontrol.model.UserWorkspace ws = (username != null)
                ? vaultService.loadUserWorkspace(username) : null;

        String wsProvider = ws != null ? ws.getSpfDnsProvider() : null;
        String wsAccount  = ws != null ? ws.getSpfDnsAccount()  : null;
        String wsDomain   = ws != null ? ws.getSpfDnsDomain()   : null;
        boolean workspaceEmpty = (wsProvider == null || wsProvider.isBlank())
                && (wsAccount == null || wsAccount.isBlank())
                && (wsDomain == null || wsDomain.isBlank());

        if (ws != null && workspaceEmpty && !ws.isLegacyMigrated("spfDnsPicks")) {
            // One-time migration from shared fields to per-user workspace.
            wsProvider = settings.getSpfDnsProvider();
            wsAccount  = settings.getSpfDnsAccount();
            wsDomain   = settings.getSpfDnsDomain();
            if (wsProvider != null) ws.setSpfDnsProvider(wsProvider);
            if (wsAccount != null)  ws.setSpfDnsAccount(wsAccount);
            if (wsDomain != null)   ws.setSpfDnsDomain(wsDomain);
            ws.markLegacyMigrated("spfDnsPicks");
            vaultService.saveUserWorkspaceAsync(username, ws);
            log.info("One-time legacy SPF picks migration for user '{}'", username);
        }

        spfConfig.dnsProvider = wsProvider;
        spfConfig.dnsAccountLabel = wsAccount;
        spfConfig.dnsDomain = wsDomain;

        // Team-policy fields stay on Vault.Settings (intentionally shared).
        if (settings.getSpfDmarcPolicy() != null) {
            spfConfig.dmarcPolicy = settings.getSpfDmarcPolicy();
        }
        if (settings.getSpfDmarcEmail() != null) {
            spfConfig.dmarcEmail = settings.getSpfDmarcEmail();
        }
        spfConfig.enabled = settings.isSpfEnabled();
        spfConfig.autoCreateAfterRenewal = settings.isSpfAutoCreate();

        log.debug("Loaded SPF config: provider={}, domain={} (user={})", spfConfig.dnsProvider, spfConfig.dnsDomain, username);
    }

    /**
     * Save SPF configuration. Personal picks go to UserWorkspace (per-user file);
     * team-policy fields go to the shared Vault.Settings.
     */
    private void saveSpfConfigToSettings() {
        if (vaultService == null) return;
        Vault vault = vaultService.getCurrentVault();
        if (vault == null) return;

        Vault.Settings settings = vault.getSettings();
        if (settings == null) {
            settings = new Vault.Settings();
            vault.setSettings(settings);
        }

        // Per-user picks → UserWorkspace
        String username = com.agency.mtacontrol.security.UserSession.getInstance().getUsername();
        if (username != null) {
            com.agency.mtacontrol.model.UserWorkspace ws = vaultService.loadUserWorkspace(username);
            if (ws != null) {
                ws.setSpfDnsProvider(spfConfig.dnsProvider);
                ws.setSpfDnsAccount(spfConfig.dnsAccountLabel);
                ws.setSpfDnsDomain(spfConfig.dnsDomain);
                vaultService.saveUserWorkspaceAsync(username, ws);
            }
        }

        // Team policy → Vault.Settings (intentionally shared)
        settings.setSpfDmarcPolicy(spfConfig.dmarcPolicy);
        settings.setSpfDmarcEmail(spfConfig.dmarcEmail);
        settings.setSpfEnabled(spfConfig.enabled);
        settings.setSpfAutoCreate(spfConfig.autoCreateAfterRenewal);

        try {
            vaultService.saveCurrentVaultAsync();
            log.info("SPF configuration saved to vault settings");
        } catch (Exception e) {
            log.error("Failed to save SPF settings", e);
        }
    }

    private void showSpfConfigDialog() {
        // Reset random names for fresh generation on each dialog open
        resetRandomNames();

        // Load saved config first
        loadSpfConfigFromSettings();

        // Get selected instances for auto-loading
        List<InstanceRowData> selectedInstances = getSelectedInstances();

        Dialog<SpfConfiguration> dialog = new Dialog<>();
        dialog.setTitle("SPF & DMARC Configuration");
        dialog.initModality(Modality.APPLICATION_MODAL);
        dialog.setResizable(true);

        // Custom header
        HBox headerBox = new HBox(10);
        headerBox.setAlignment(Pos.CENTER_LEFT);
        headerBox.setPadding(new Insets(10));
        headerBox.getStyleClass().add("dialog-header");

        FontIcon headerIcon = new FontIcon(FontAwesomeSolid.SHIELD_ALT);
        headerIcon.setIconSize(24);
        headerIcon.setIconColor(Color.web(AppTheme.PRIMARY));

        VBox headerText = new VBox(2);
        Label titleLabel = new Label("SPF & DMARC Configuration");
        titleLabel.getStyleClass().add("label-title");
        Label subtitleLabel = new Label("Configure email authentication records for your instances");
        subtitleLabel.getStyleClass().add("label-caption");
        headerText.getChildren().addAll(titleLabel, subtitleLabel);

        headerBox.getChildren().addAll(headerIcon, headerText);
        dialog.getDialogPane().setHeader(headerBox);

        DialogPane dialogPane = dialog.getDialogPane();
        dialogPane.setMinWidth(900);
        dialogPane.setMinHeight(650);
        dialogPane.setPrefWidth(950);
        dialogPane.setPrefHeight(700);

        // Use TabPane for organization
        TabPane tabPane = new TabPane();
        tabPane.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);

        // ========== TAB 1: DNS & Settings ==========
        Tab settingsTab = new Tab("DNS & Settings");
        settingsTab.setGraphic(createTabIcon(FontAwesomeSolid.COG));

        VBox settingsContent = new VBox(16);
        settingsContent.setPadding(new Insets(16));

        // Enable Section
        VBox enableSection = createSection("SPF Settings", FontAwesomeSolid.TOGGLE_ON);
        HBox enableRow = new HBox(20);
        enableRow.setAlignment(Pos.CENTER_LEFT);

        CheckBox enableSpfCheckbox = new CheckBox("Enable SPF Record Creation");
        enableSpfCheckbox.setSelected(spfConfig.enabled);
        enableSpfCheckbox.getStyleClass().add("label-field");

        CheckBox autoCreateCheckbox = new CheckBox("Auto-create after successful IP renewal");
        autoCreateCheckbox.setSelected(spfConfig.autoCreateAfterRenewal);

        CheckBox saveAsDefaultCheckbox = new CheckBox("Save as default settings");
        saveAsDefaultCheckbox.setSelected(true);
        saveAsDefaultCheckbox.getStyleClass().add("label-caption");

        enableRow.getChildren().addAll(enableSpfCheckbox, autoCreateCheckbox, saveAsDefaultCheckbox);
        enableSection.getChildren().add(enableRow);
        settingsContent.getChildren().add(enableSection);

        // DNS Provider Section
        VBox dnsSection = createSection("DNS Provider", FontAwesomeSolid.CLOUD);

        GridPane dnsGrid = new GridPane();
        dnsGrid.setHgap(12);
        dnsGrid.setVgap(10);

        ComboBox<String> providerCombo = new ComboBox<>();
        providerCombo.getItems().addAll("DeSec", "Cloudflare", "GoDaddy", "Namecheap");
        providerCombo.setValue(spfConfig.dnsProvider != null ? spfConfig.dnsProvider : "DeSec");
        providerCombo.setPrefWidth(150);
        styleComboBox(providerCombo);

        ComboBox<String> accountCombo = new ComboBox<>();
        accountCombo.setPromptText("Select Account");
        accountCombo.setPrefWidth(200);
        styleComboBox(accountCombo);

        ComboBox<String> domainCombo = new ComboBox<>();
        domainCombo.setPromptText("Select Domain");
        domainCombo.setPrefWidth(220);
        domainCombo.setEditable(true);
        styleComboBox(domainCombo);

        Button refreshBtn = new Button("Refresh");
        refreshBtn.setGraphic(createSmallIcon(FontAwesomeSolid.SYNC));
        refreshBtn.getStyleClass().addAll("button", "button-ghost");

        dnsGrid.add(createFieldLabel("Provider:"), 0, 0);
        dnsGrid.add(providerCombo, 1, 0);
        dnsGrid.add(createFieldLabel("Account:"), 2, 0);
        dnsGrid.add(accountCombo, 3, 0);
        dnsGrid.add(createFieldLabel("Domain:"), 0, 1);
        dnsGrid.add(domainCombo, 1, 1);
        dnsGrid.add(refreshBtn, 2, 1);

        // Populate accounts when provider changes
        providerCombo.setOnAction(e -> loadSpfAccounts(providerCombo.getValue(), accountCombo));
        accountCombo.setOnAction(e -> loadSpfDomains(providerCombo.getValue(), accountCombo.getValue(), domainCombo));
        refreshBtn.setOnAction(e -> loadSpfDomains(providerCombo.getValue(), accountCombo.getValue(), domainCombo));

        // Initial load
        loadSpfAccounts(providerCombo.getValue(), accountCombo);
        if (spfConfig.dnsAccountLabel != null) {
            accountCombo.setValue(spfConfig.dnsAccountLabel);
            loadSpfDomains(providerCombo.getValue(), spfConfig.dnsAccountLabel, domainCombo);
            if (spfConfig.dnsDomain != null) {
                domainCombo.setValue(spfConfig.dnsDomain);
            }
        }

        dnsSection.getChildren().add(dnsGrid);
        settingsContent.getChildren().add(dnsSection);

        // DMARC Section
        VBox dmarcSection = createSection("DMARC Configuration", FontAwesomeSolid.ENVELOPE_OPEN_TEXT);

        GridPane dmarcGrid = new GridPane();
        dmarcGrid.setHgap(12);
        dmarcGrid.setVgap(10);

        ComboBox<String> dmarcPolicyCombo = new ComboBox<>();
        dmarcPolicyCombo.getItems().addAll("none (Monitor)", "quarantine (Spam)", "reject (Block)");
        String savedPolicy = spfConfig.dmarcPolicy != null ? spfConfig.dmarcPolicy : "reject";
        dmarcPolicyCombo.setValue(savedPolicy.equals("quarantine") ? "quarantine (Spam)" :
                savedPolicy.equals("none") ? "none (Monitor)" : "reject (Block)");
        dmarcPolicyCombo.setPrefWidth(180);
        styleComboBox(dmarcPolicyCombo);

        TextField dmarcEmailField = new TextField(spfConfig.dmarcEmail != null ? spfConfig.dmarcEmail : "");
        dmarcEmailField.setPromptText("dmarc-reports@yourdomain.com");
        dmarcEmailField.setPrefWidth(280);
        styleTextField(dmarcEmailField);

        Button generateEmailBtn = new Button("Generate");
        generateEmailBtn.setGraphic(createSmallIcon(FontAwesomeSolid.MAGIC));
        generateEmailBtn.getStyleClass().addAll("button", "button-primary");
        generateEmailBtn.setOnAction(e -> {
            String domain = domainCombo.getValue();
            if (domain != null && !domain.isEmpty()) {
                dmarcEmailField.setText("dmarc-" + generateRandomWords() + "@" + domain);
            }
        });

        dmarcGrid.add(createFieldLabel("Policy:"), 0, 0);
        dmarcGrid.add(dmarcPolicyCombo, 1, 0);
        dmarcGrid.add(createFieldLabel("Report Email:"), 0, 1);
        dmarcGrid.add(dmarcEmailField, 1, 1);
        dmarcGrid.add(generateEmailBtn, 2, 1);

        Label dmarcHint = new Label("Policy: none=just monitor, quarantine=send to spam, reject=block messages that fail");
        dmarcHint.getStyleClass().add("label-helper");

        dmarcSection.getChildren().addAll(dmarcGrid, dmarcHint);
        settingsContent.getChildren().add(dmarcSection);

        settingsTab.setContent(new ScrollPane(settingsContent) {{
            setFitToWidth(true);
            getStyleClass().add("scroll-transparent");
        }});

        // ========== TAB 2: Instance Groups ==========
        Tab groupsTab = new Tab("Instance Groups");
        groupsTab.setGraphic(createTabIcon(FontAwesomeSolid.LAYER_GROUP));

        VBox groupsContent = new VBox(12);
        groupsContent.setPadding(new Insets(16));

        // Selected instances info
        int selectedCount = selectedInstances.size();
        int totalIPs = selectedInstances.stream().mapToInt(InstanceRowData::getIpCount).sum();

        HBox selectedInfo = new HBox(8);
        selectedInfo.setPadding(new Insets(10));
        selectedInfo.getStyleClass().addAll("alert-box", "alert-box-success");
        selectedInfo.setAlignment(Pos.CENTER_LEFT);

        FontIcon checkIcon = new FontIcon(FontAwesomeSolid.CHECK_CIRCLE);
        checkIcon.setIconSize(16);
        checkIcon.setIconColor(Color.web(AppTheme.SUCCESS));

        Label selectedLabel = new Label(String.format("Selected: %d instance(s) with %d IP(s) ready for grouping", selectedCount, totalIPs));
        selectedLabel.getStyleClass().add("label-field");

        selectedInfo.getChildren().addAll(checkIcon, selectedLabel);
        groupsContent.getChildren().add(selectedInfo);

        // Group controls
        HBox groupControls = new HBox(12);
        groupControls.setAlignment(Pos.CENTER_LEFT);

        Label groupSizeLabel = new Label("IPs per group:");
        groupSizeLabel.getStyleClass().add("label-body");

        Spinner<Integer> groupSizeSpinner = new Spinner<>(1, 20, 4);
        groupSizeSpinner.setPrefWidth(80);
        groupSizeSpinner.setEditable(true);

        Button autoGroupBtn = new Button("Auto-Group Selected");
        autoGroupBtn.setGraphic(createSmallIcon(FontAwesomeSolid.MAGIC));
        autoGroupBtn.getStyleClass().addAll("button", "button-primary");

        Button addGroupBtn = new Button("Add Empty Group");
        addGroupBtn.setGraphic(createSmallIcon(FontAwesomeSolid.PLUS));
        addGroupBtn.getStyleClass().addAll("button", "button-success");

        Button randomizeNamesBtn = new Button("Randomize Names");
        randomizeNamesBtn.setGraphic(createSmallIcon(FontAwesomeSolid.RANDOM));
        randomizeNamesBtn.getStyleClass().addAll("button", "button-primary");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        groupControls.getChildren().addAll(groupSizeLabel, groupSizeSpinner, autoGroupBtn, addGroupBtn, randomizeNamesBtn);
        groupsContent.getChildren().add(groupControls);

        // Groups container
        VBox groupsContainer = new VBox(10);
        ScrollPane groupsScroll = new ScrollPane(groupsContainer);
        groupsScroll.setFitToWidth(true);
        groupsScroll.getStyleClass().add("scroll-transparent");
        VBox.setVgrow(groupsScroll, Priority.ALWAYS);
        groupsScroll.setPrefHeight(350);

        // List to track group panels
        List<SpfGroupPanel> groupPanels = new ArrayList<>();

        // Auto-load selected instances if no existing groups
        if (spfConfig.groups.isEmpty() && !selectedInstances.isEmpty()) {
            // Create a single group with all selected instances
            SpfGroupConfig defaultGroup = new SpfGroupConfig("Group 1", generateSpfSubdomain(1));
            for (InstanceRowData inst : selectedInstances) {
                defaultGroup.instanceIds.add(inst.getInstanceId());
            }
            spfConfig.groups.add(defaultGroup);
        } else if (spfConfig.groups.isEmpty()) {
            // Add empty default group
            SpfGroupConfig defaultGroup = new SpfGroupConfig("Group 1", generateSpfSubdomain(1));
            spfConfig.groups.add(defaultGroup);
        }

        // Create panels for existing groups
        for (SpfGroupConfig group : spfConfig.groups) {
            SpfGroupPanel panel = new SpfGroupPanel(group, instancesData, groupPanels, groupsContainer);
            groupPanels.add(panel);
            groupsContainer.getChildren().add(panel);
        }

        // Button actions
        addGroupBtn.setOnAction(e -> {
            int nextNum = groupPanels.size() + 1;
            SpfGroupConfig newGroup = new SpfGroupConfig("Group " + nextNum, generateSpfSubdomain(nextNum));
            SpfGroupPanel panel = new SpfGroupPanel(newGroup, instancesData, groupPanels, groupsContainer);
            groupPanels.add(panel);
            groupsContainer.getChildren().add(panel);
        });

        autoGroupBtn.setOnAction(e -> {
            int groupSize = groupSizeSpinner.getValue();
            autoGroupSelectedInstances(groupSize, groupPanels, groupsContainer, selectedInstances);
        });

        randomizeNamesBtn.setOnAction(e -> {
            int num = 1;
            for (SpfGroupPanel panel : groupPanels) {
                panel.setSubdomain(generateSpfSubdomain(num++));
            }
            ToastNotification.success("Regenerated " + groupPanels.size() + " SPF subdomain(s)");
        });

        groupsContent.getChildren().add(groupsScroll);
        groupsTab.setContent(groupsContent);

        tabPane.getTabs().addAll(settingsTab, groupsTab);

        dialogPane.setContent(tabPane);
        dialogPane.getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);

        // Style OK button
        Button okButton = (Button) dialogPane.lookupButton(ButtonType.OK);
        okButton.setText("Apply Configuration");
        okButton.getStyleClass().addAll("button", "button-primary");

        dialog.setResultConverter(buttonType -> {
            if (buttonType == ButtonType.OK) {
                SpfConfiguration config = new SpfConfiguration();
                config.enabled = enableSpfCheckbox.isSelected();
                config.autoCreateAfterRenewal = autoCreateCheckbox.isSelected();
                config.dnsProvider = providerCombo.getValue();
                config.dnsAccountLabel = accountCombo.getValue();
                config.dnsDomain = domainCombo.getValue();

                // Extract DMARC policy
                String policyText = dmarcPolicyCombo.getValue();
                if (policyText.startsWith("none")) config.dmarcPolicy = "none";
                else if (policyText.startsWith("quarantine")) config.dmarcPolicy = "quarantine";
                else config.dmarcPolicy = "reject";

                config.dmarcEmail = dmarcEmailField.getText().trim();

                // Collect groups from panels
                config.groups = new ArrayList<>();
                for (SpfGroupPanel panel : groupPanels) {
                    SpfGroupConfig groupConfig = panel.toConfig();
                    if (!groupConfig.instanceIds.isEmpty()) {
                        config.groups.add(groupConfig);
                    }
                }

                return config;
            }
            return null;
        });

        Optional<SpfConfiguration> result = dialog.showAndWait();
        result.ifPresent(config -> {
            this.spfConfig = config;

            // Save to settings if checkbox is selected
            if (saveAsDefaultCheckbox.isSelected()) {
                saveSpfConfigToSettings();
            }

            if (config.enabled && !config.groups.isEmpty()) {
                int totalInstanceCount = config.groups.stream().mapToInt(g -> g.instanceIds.size()).sum();
                showInfo("SPF Configuration Saved", String.format(
                        "Configuration applied:\n\n" +
                        "• Groups: %d\n" +
                        "• Instances: %d\n" +
                        "• Domain: %s\n" +
                        "• DMARC Policy: %s\n" +
                        "• Auto-create: %s\n\n" +
                        "SPF records will be created %s.",
                        config.groups.size(), totalInstanceCount, config.dnsDomain,
                        config.dmarcPolicy, config.autoCreateAfterRenewal ? "Yes" : "No",
                        config.autoCreateAfterRenewal ? "automatically after renewal" : "manually"));
            }
        });
    }

    private VBox createSection(String title, FontAwesomeSolid icon) {
        VBox section = new VBox(10);
        section.setPadding(new Insets(12));
        section.getStyleClass().add("card-flat");

        HBox header = new HBox(8);
        header.setAlignment(Pos.CENTER_LEFT);

        FontIcon sectionIcon = new FontIcon(icon);
        sectionIcon.setIconSize(14);
        sectionIcon.setIconColor(Color.web(AppTheme.ACCENT));

        Label titleLabel = new Label(title);
        titleLabel.getStyleClass().add("label-subtitle");

        header.getChildren().addAll(sectionIcon, titleLabel);
        section.getChildren().add(header);

        return section;
    }

    private FontIcon createTabIcon(FontAwesomeSolid icon) {
        FontIcon tabIcon = new FontIcon(icon);
        tabIcon.setIconSize(14);
        tabIcon.setIconColor(Color.web(AppTheme.ACCENT));
        return tabIcon;
    }

    private FontIcon createSmallIcon(FontAwesomeSolid icon) {
        FontIcon smallIcon = new FontIcon(icon);
        smallIcon.setIconSize(12);
        return smallIcon;
    }

    private Label createFieldLabel(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("label-form-field");
        label.setMinWidth(80);
        return label;
    }

    private void styleComboBox(ComboBox<?> combo) {
        combo.getStyleClass().add("styled-combo");
    }

    private void styleTextField(TextField tf) {
        tf.getStyleClass().add("styled-input");
    }

    private void autoGroupSelectedInstances(int groupSize, List<SpfGroupPanel> groupPanels, VBox groupsContainer, List<InstanceRowData> selectedInstances) {
        // Clear existing groups
        groupPanels.clear();
        groupsContainer.getChildren().clear();

        if (selectedInstances.isEmpty()) {
            showInfo("No Selection", "No instances selected. Please select instances in the main table first.");
            return;
        }

        int groupNum = 1;
        for (int i = 0; i < selectedInstances.size(); i += groupSize) {
            int end = Math.min(i + groupSize, selectedInstances.size());
            List<InstanceRowData> groupInstances = selectedInstances.subList(i, end);

            SpfGroupConfig config = new SpfGroupConfig("Group " + groupNum, generateSpfSubdomain(groupNum));
            for (InstanceRowData inst : groupInstances) {
                config.instanceIds.add(inst.getInstanceId());
            }

            SpfGroupPanel panel = new SpfGroupPanel(config, instancesData, groupPanels, groupsContainer);
            groupPanels.add(panel);
            groupsContainer.getChildren().add(panel);
            groupNum++;
        }

        showInfo("Auto-Group Complete", String.format(
                "Created %d groups from %d selected instances.\n" +
                "Each group has up to %d instances.",
                groupPanels.size(), selectedInstances.size(), groupSize));
    }

    private void loadSpfAccounts(String provider, ComboBox<String> accountCombo) {
        accountCombo.getItems().clear();
        if (vaultService == null) return;

        Vault vault = vaultService.getCurrentVault();
        if (vault == null || vault.getVisibleCredentials() == null) return;

        for (Credentials cred : vault.getVisibleCredentials()) {
            boolean matches = switch (provider) {
                case "DeSec" -> cred instanceof Credentials.DesecCredentials;
                case "Cloudflare" -> cred instanceof Credentials.CloudflareCredentials;
                case "GoDaddy" -> cred instanceof Credentials.GodaddyCredentials;
                case "Namecheap" -> cred instanceof Credentials.NamecheapCredentials;
                default -> false;
            };
            if (matches) {
                accountCombo.getItems().add(cred.getLabel());
            }
        }

        if (!accountCombo.getItems().isEmpty()) {
            accountCombo.setValue(accountCombo.getItems().get(0));
        }
    }

    private void loadSpfDomains(String provider, String accountLabel, ComboBox<String> domainCombo) {
        domainCombo.getItems().clear();
        if (vaultService == null || accountLabel == null) return;

        Vault vault = vaultService.getCurrentVault();
        if (vault == null || vault.getVisibleCredentials() == null) return;

        CompletableFuture.runAsync(() -> {
            List<String> domains = new ArrayList<>();

            try {
                for (Credentials cred : vault.getVisibleCredentials()) {
                    if (!accountLabel.equals(cred.getLabel())) continue;

                    switch (provider) {
                        case "DeSec" -> {
                            if (cred instanceof Credentials.DesecCredentials desecCred) {
                                DesecAccountManager manager = new DesecAccountManager();
                                var domainList = manager.listDomains(desecCred.getApiToken());
                                if (domainList != null) {
                                    domains.addAll(domainList.stream().map(d -> d.name).toList());
                                }
                            }
                        }
                        case "Cloudflare" -> {
                            if (cred instanceof Credentials.CloudflareCredentials cfCred) {
                                CloudflareDnsService service = new CloudflareDnsService(cfCred);
                                domains.addAll(service.listDomains());
                            }
                        }
                        case "GoDaddy" -> {
                            if (cred instanceof Credentials.GodaddyCredentials gdCred) {
                                GodaddyDnsService service = new GodaddyDnsService(gdCred.getApiKey(), gdCred.getApiSecret(), null);
                                domains.addAll(service.listDomains());
                            }
                        }
                        case "Namecheap" -> {
                            if (cred instanceof Credentials.NamecheapCredentials ncCred) {
                                NamecheapDnsService service = new NamecheapDnsService(
                                        ncCred.getApiUser(), ncCred.getApiKey(),
                                        ncCred.getUsername(), ncCred.getClientIp(), null);
                                domains.addAll(service.listDomains());
                            }
                        }
                    }
                    break;
                }
            } catch (Exception e) {
                log.warn("Failed to load domains for {}: {}", provider, e.getMessage());
            }

            Platform.runLater(() -> {
                domainCombo.getItems().addAll(domains);
                if (!domains.isEmpty()) {
                    domainCombo.setValue(domains.get(0));
                }
            });
        });
    }

    private void autoGroupInstances(int groupSize, List<SpfGroupPanel> groupPanels, VBox groupsContainer, ObservableList<InstanceRowData> instances) {
        // Clear existing groups
        groupPanels.clear();
        groupsContainer.getChildren().clear();

        List<InstanceRowData> allInstances = new ArrayList<>(instances);
        int groupNum = 1;

        for (int i = 0; i < allInstances.size(); i += groupSize) {
            int end = Math.min(i + groupSize, allInstances.size());
            List<InstanceRowData> groupInstances = allInstances.subList(i, end);

            SpfGroupConfig config = new SpfGroupConfig("Group " + groupNum, "spf" + groupNum);
            for (InstanceRowData inst : groupInstances) {
                config.instanceIds.add(inst.getInstanceId());
            }

            SpfGroupPanel panel = new SpfGroupPanel(config, instances, groupPanels, groupsContainer);
            groupPanels.add(panel);
            groupsContainer.getChildren().add(panel);
            groupNum++;
        }

        showInfo("Auto-Group", String.format("Created %d groups with up to %d instances each.", groupPanels.size(), groupSize));
    }

    /**
     * Inner class for SPF Group panel in the configuration dialog.
     * Each group has its own SPF and DMARC records.
     */
    private class SpfGroupPanel extends VBox {
        private final TextField groupNameField;
        private final TextField subdomainField;
        private final ComboBox<String> policyCombo;
        private final CheckBox includeACheckbox;
        private final CheckBox includeMxCheckbox;
        private final ListView<String> instanceListView;
        private final ObservableList<String> selectedInstanceIds;
        private final SpfGroupConfig config;

        // Per-group DMARC settings
        private final ComboBox<String> dmarcPolicyCombo;
        private final TextField dmarcEmailField;

        public SpfGroupPanel(SpfGroupConfig config, ObservableList<InstanceRowData> allInstances,
                             List<SpfGroupPanel> allPanels, VBox container) {
            this.config = config;
            this.selectedInstanceIds = FXCollections.observableArrayList(config.instanceIds);

            setSpacing(8);
            setPadding(new Insets(12));
            getStyleClass().add("card-flat");

            // Header with remove button
            HBox header = new HBox(8);
            header.setAlignment(Pos.CENTER_LEFT);

            groupNameField = new TextField(config.groupName);
            groupNameField.getStyleClass().add("styled-input");
            groupNameField.setPrefWidth(100);

            // Record name field with generate button
            HBox subdomainBox = new HBox(4);
            subdomainBox.setAlignment(Pos.CENTER_LEFT);
            subdomainField = new TextField(config.subdomain);
            subdomainField.setPromptText("{random_unique_word}");
            subdomainField.setPrefWidth(120);

            Button genSubdomainBtn = new Button("🎲");
            genSubdomainBtn.getStyleClass().addAll("button", "button-sm");
            genSubdomainBtn.setTooltip(new Tooltip("Generate random word"));
            genSubdomainBtn.setOnAction(e -> subdomainField.setText(generateRandomWords()));
            subdomainBox.getChildren().addAll(subdomainField, genSubdomainBtn);

            policyCombo = new ComboBox<>();
            policyCombo.getItems().addAll("-all", "~all", "?all");
            policyCombo.setValue(config.spfPolicy);
            policyCombo.setPrefWidth(70);

            includeACheckbox = new CheckBox("a");
            includeACheckbox.setSelected(config.includeA);
            includeACheckbox.getStyleClass().add("label-caption");

            includeMxCheckbox = new CheckBox("mx");
            includeMxCheckbox.setSelected(config.includeMx);
            includeMxCheckbox.getStyleClass().add("label-caption");

            Region spacer = new Region();
            HBox.setHgrow(spacer, Priority.ALWAYS);

            Button removeBtn = new Button("✕");
            removeBtn.getStyleClass().addAll("button", "button-icon", "button-danger");
            removeBtn.setTooltip(new Tooltip("Remove this group"));
            removeBtn.setOnAction(e -> {
                allPanels.remove(this);
                container.getChildren().remove(this);
            });

            header.getChildren().addAll(
                    new Label("Name:"), groupNameField,
                    new Label("Record:"), subdomainBox,
                    new Label("SPF:"), policyCombo,
                    includeACheckbox, includeMxCheckbox,
                    spacer, removeBtn
            );
            getChildren().add(header);

            // DMARC settings row for this group
            HBox dmarcRow = new HBox(8);
            dmarcRow.setAlignment(Pos.CENTER_LEFT);
            dmarcRow.getStyleClass().add("bg-secondary");
            dmarcRow.setPadding(new Insets(6));

            Label dmarcLabel = new Label("DMARC:");
            dmarcLabel.getStyleClass().add("label-field");

            dmarcPolicyCombo = new ComboBox<>();
            dmarcPolicyCombo.getItems().addAll("none", "quarantine", "reject");
            dmarcPolicyCombo.setValue(config.dmarcPolicy != null ? config.dmarcPolicy : "quarantine");
            dmarcPolicyCombo.setPrefWidth(90);
            dmarcPolicyCombo.getStyleClass().add("styled-combo");

            dmarcEmailField = new TextField(config.dmarcEmail != null ? config.dmarcEmail : "");
            dmarcEmailField.setPromptText("report@domain.com");
            dmarcEmailField.setPrefWidth(180);
            dmarcEmailField.getStyleClass().add("styled-input");

            Button genEmailBtn = new Button("🎲");
            genEmailBtn.getStyleClass().addAll("button", "button-sm");
            genEmailBtn.setTooltip(new Tooltip("Generate random email"));
            genEmailBtn.setOnAction(e -> {
                String domain = spfConfig.dnsDomain;
                if (domain != null && !domain.isEmpty()) {
                    dmarcEmailField.setText("dmarc-" + generateRandomWords() + "@" + domain);
                }
            });

            dmarcRow.getChildren().addAll(dmarcLabel, dmarcPolicyCombo, new Label("Email:"), dmarcEmailField, genEmailBtn);
            getChildren().add(dmarcRow);

            // Instance list with add/remove buttons
            HBox instanceSection = new HBox(8);
            instanceSection.setAlignment(Pos.TOP_LEFT);

            VBox listBox = new VBox(4);
            Label instanceLabel = new Label("Instances (primary + secondary IPs will be included):");
            instanceLabel.getStyleClass().add("label-caption");

            instanceListView = new ListView<>(selectedInstanceIds);
            instanceListView.setPrefHeight(80);
            instanceListView.setPrefWidth(350);
            instanceListView.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
            instanceListView.setCellFactory(lv -> new ListCell<>() {
                @Override
                protected void updateItem(String instanceId, boolean empty) {
                    super.updateItem(instanceId, empty);
                    if (empty || instanceId == null) {
                        setText(null);
                    } else {
                        // Find instance name and IP count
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

            listBox.getChildren().addAll(instanceLabel, instanceListView);

            // Buttons
            VBox buttonBox = new VBox(4);
            buttonBox.setAlignment(Pos.TOP_CENTER);
            buttonBox.setPadding(new Insets(15, 0, 0, 0));

            Button addInstanceBtn = new Button("← Add");
            addInstanceBtn.getStyleClass().addAll("button", "button-sm");
            addInstanceBtn.setOnAction(e -> showAddInstanceDialog(allInstances, allPanels));

            Button removeInstanceBtn = new Button("Remove →");
            removeInstanceBtn.getStyleClass().addAll("button", "button-sm");
            removeInstanceBtn.setOnAction(e -> {
                List<String> selected = new ArrayList<>(instanceListView.getSelectionModel().getSelectedItems());
                selectedInstanceIds.removeAll(selected);
            });

            Button moveToBtn = new Button("Move to...");
            moveToBtn.getStyleClass().addAll("button", "button-sm");
            moveToBtn.setOnAction(e -> showMoveToDialog(allPanels));

            buttonBox.getChildren().addAll(addInstanceBtn, removeInstanceBtn, moveToBtn);

            instanceSection.getChildren().addAll(listBox, buttonBox);
            getChildren().add(instanceSection);

            // Count label
            Label countLabel = new Label(selectedInstanceIds.size() + " instance(s)");
            countLabel.getStyleClass().add("label-helper");
            selectedInstanceIds.addListener((javafx.collections.ListChangeListener<String>) c ->
                    countLabel.setText(selectedInstanceIds.size() + " instance(s)"));
            getChildren().add(countLabel);
        }

        private void showAddInstanceDialog(ObservableList<InstanceRowData> allInstances, List<SpfGroupPanel> allPanels) {
            // Get instances not in any group
            Set<String> usedIds = new HashSet<>();
            for (SpfGroupPanel panel : allPanels) {
                usedIds.addAll(panel.selectedInstanceIds);
            }

            List<InstanceRowData> available = allInstances.stream()
                    .filter(i -> !usedIds.contains(i.getInstanceId()))
                    .collect(Collectors.toList());

            if (available.isEmpty()) {
                showInfo("No Available Instances", "All instances are already assigned to groups.");
                return;
            }

            Dialog<List<String>> dialog = new Dialog<>();
            dialog.setTitle("Add Instances to " + groupNameField.getText());
            dialog.initModality(Modality.APPLICATION_MODAL);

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

            VBox content = new VBox(8);
            content.setPadding(new Insets(12));
            content.getChildren().addAll(new Label("Select instances to add:"), listView);

            dialog.getDialogPane().setContent(content);
            dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);

            dialog.setResultConverter(btn -> {
                if (btn == ButtonType.OK) {
                    return listView.getSelectionModel().getSelectedItems().stream()
                            .map(InstanceRowData::getInstanceId)
                            .collect(Collectors.toList());
                }
                return null;
            });

            dialog.showAndWait().ifPresent(ids -> selectedInstanceIds.addAll(ids));
        }

        private void showMoveToDialog(List<SpfGroupPanel> allPanels) {
            List<String> selected = new ArrayList<>(instanceListView.getSelectionModel().getSelectedItems());
            if (selected.isEmpty()) {
                showInfo("No Selection", "Please select instances to move.");
                return;
            }

            List<SpfGroupPanel> otherPanels = allPanels.stream()
                    .filter(p -> p != this)
                    .collect(Collectors.toList());

            if (otherPanels.isEmpty()) {
                showInfo("No Other Groups", "Create another group first to move instances.");
                return;
            }

            ChoiceDialog<String> dialog = new ChoiceDialog<>();
            dialog.setTitle("Move Instances");
            dialog.setHeaderText("Move " + selected.size() + " instance(s) to:");
            dialog.getItems().addAll(otherPanels.stream().map(p -> p.groupNameField.getText()).collect(Collectors.toList()));
            if (!dialog.getItems().isEmpty()) {
                dialog.setSelectedItem(dialog.getItems().get(0));
            }

            dialog.showAndWait().ifPresent(targetName -> {
                SpfGroupPanel targetPanel = otherPanels.stream()
                        .filter(p -> p.groupNameField.getText().equals(targetName))
                        .findFirst().orElse(null);
                if (targetPanel != null) {
                    selectedInstanceIds.removeAll(selected);
                    targetPanel.selectedInstanceIds.addAll(selected);
                }
            });
        }

        public SpfGroupConfig toConfig() {
            SpfGroupConfig cfg = new SpfGroupConfig();
            cfg.groupName = groupNameField.getText();
            // Process shortcode if present
            cfg.subdomain = processShortcode(subdomainField.getText());
            cfg.includeA = includeACheckbox.isSelected();
            cfg.includeMx = includeMxCheckbox.isSelected();
            cfg.spfPolicy = policyCombo.getValue();

            // DMARC settings
            cfg.dmarcPolicy = dmarcPolicyCombo.getValue();
            cfg.dmarcEmail = processShortcode(dmarcEmailField.getText());

            cfg.instanceIds = new ArrayList<>(selectedInstanceIds);
            return cfg;
        }

        public void setSubdomain(String subdomain) {
            subdomainField.setText(subdomain);
        }

        public String getSubdomain() {
            return subdomainField.getText();
        }

        public void setDmarcEmail(String email) {
            dmarcEmailField.setText(email);
        }

        public String getDmarcEmail() {
            return dmarcEmailField.getText();
        }
    }

    /**
     * Process shortcode {random_unique_word} in a string, replacing with actual random words.
     */
    private String processShortcode(String input) {
        if (input == null) return null;
        String result = input;
        while (result.contains("{random_unique_word}")) {
            result = result.replaceFirst("\\{random_unique_word\\}", generateRandomWords());
        }
        return result;
    }

    // ==================== Discovery Methods ====================

    private void autoLoadInstances() {
        statusLabel.setText("Loading instances...");
        com.agency.mtacontrol.ui.theme.StyleUtils.applyTextColor(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.TextColor.PRIMARY);
        resultArea.clear();

        CompletableFuture.runAsync(() -> {
            try {
                List<SecondaryIPInfo> allIPs = renewalService.discoverAllSecondaryIPs();

                // Group by instance
                Map<String, List<SecondaryIPInfo>> grouped = new LinkedHashMap<>();
                for (SecondaryIPInfo ip : allIPs) {
                    grouped.computeIfAbsent(ip.instanceId, k -> new ArrayList<>()).add(ip);
                }

                Platform.runLater(() -> {
                    ipsByInstance = grouped;
                    instancesData.clear();

                    for (Map.Entry<String, List<SecondaryIPInfo>> entry : grouped.entrySet()) {
                        List<SecondaryIPInfo> ips = entry.getValue();
                        if (!ips.isEmpty()) {
                            instancesData.add(new InstanceRowData(ips));
                        }
                    }

                    int totalIPs = allIPs.size();
                    int totalInstances = grouped.size();

                    if (totalInstances == 0) {
                        statusLabel.setText("No instances with secondary IPs found");
                        com.agency.mtacontrol.ui.theme.StyleUtils.applyTextColor(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.TextColor.WARNING);
                        resultArea.setText("No running instances with secondary public IPs found.\n\n" +
                                "Note: Only secondary private IPs with attached Elastic IPs are shown.\n" +
                                "Primary IPs are excluded from renewal.");
                    } else {
                        statusLabel.setText(String.format("Found %d instance(s) with %d secondary IP(s)", totalInstances, totalIPs));
                        com.agency.mtacontrol.ui.theme.StyleUtils.applyTextColor(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.TextColor.SUCCESS_DARK);
                        resultArea.setText(String.format("Loaded %d instance(s) with %d secondary IP(s).\n\n" +
                                "1. Configure RDNS Settings (pattern for new PTR records)\n" +
                                "2. Configure DNS Provider (for forward A records)\n" +
                                "3. Configure Timing (release wait, delays)\n" +
                                "4. Select instances and click 'Renew Selected Instances' IPs'\n\n" +
                                "Double-click an instance to view its IPs.", totalInstances, totalIPs));
                    }

                    updateSelectionCount();
                });

            } catch (Exception e) {
                Platform.runLater(() -> {
                    statusLabel.setText("Load failed");
                    com.agency.mtacontrol.ui.theme.StyleUtils.applyTextColor(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.TextColor.DANGER);
                    resultArea.setText("Error loading instances: " + com.agency.mtacontrol.service.ErrorSuggestionEngine.friendly(e));
                });
            }
        });
    }

    // ==================== Execution ====================

    /**
     * Build a {@link com.agency.mtacontrol.service.operation.impl.SecondaryIpRenewalOperation.Input}
     * from the current form state and hand off to the unified runner. Uses
     * the same validation rules as {@link #executeRenewal()} so the two paths
     * are interchangeable. The renewal service's heavy orchestration still
     * runs — the operation is just a wrapper that exposes progress to the
     * runner's phase stepper + per-IP before/after table + streaming log.
     */
    private void launchInAdvancedRunner() {
        // Permission gate: this is a destructive bulk operation. Even though
        // the parent route already gates entry, the dialog should refuse to
        // launch if the session lost permission since open (e.g., admin
        // demoted the user).
        if (!com.agency.mtacontrol.security.PermissionBridge.hasPermission(
                com.agency.mtacontrol.model.User.Permission.EXECUTE_BULK_OPERATIONS)
            && !com.agency.mtacontrol.security.PermissionBridge.hasPermission(
                com.agency.mtacontrol.model.User.Permission.EXECUTE_IP_OPERATIONS)) {
            showError("Permission denied",
                    "Your account is not authorized to renew secondary IPs. "
                  + "Ask an admin to grant EXECUTE_IP_OPERATIONS or EXECUTE_BULK_OPERATIONS.");
            return;
        }

        List<InstanceRowData> selectedInstances = getSelectedInstances();
        if (selectedInstances.isEmpty()) {
            showError("No Selection", "Please select at least one instance to renew.");
            return;
        }
        // Account ACL: the dialog operates on whatever cloud account is
        // active in CloudAccountRegistry. If somehow a user reached this
        // dialog while the active account is outside their allowed set
        // (e.g. admin revoked access mid-session), block the launch.
        com.agency.mtacontrol.service.cloud.CloudAccountRegistry registry =
                com.agency.mtacontrol.service.cloud.CloudAccountRegistry.getInstance();
        if (registry != null && !registry.canCurrentUserAccessActiveAccount()) {
            com.agency.mtacontrol.service.cloud.CloudAccount active = registry.getActiveAccount();
            showError("Account access denied",
                    "You no longer have access to "
                  + (active != null ? active.getDisplayName() : "this cloud account")
                  + ". Switch to an allowed account or ask an admin.");
            return;
        }
        List<SecondaryIPInfo> ipsToRenew = new ArrayList<>();
        for (InstanceRowData instance : selectedInstances) {
            List<SecondaryIPInfo> instanceIPs = ipsByInstance.get(instance.getInstanceId());
            if (instanceIPs != null) ipsToRenew.addAll(instanceIPs);
        }
        if (ipsToRenew.isEmpty()) {
            showError("No IPs", "Selected instances have no secondary IPs to renew.");
            return;
        }

        // Configure the service the same way executeRenewal() does — the new
        // operation just delegates straight to this service instance.
        renewalService
                .withRetryAttempts(delayConfig.retryAttempts)
                .withRetryDelaySeconds(delayConfig.retryDelaySeconds)
                .withPropagationDelaySeconds(delayConfig.propagationDelaySeconds)
                .withOperationDelaySeconds(delayConfig.operationDelaySeconds)
                .withReleaseWaitSeconds(delayConfig.releaseWaitSeconds)
                .withMaxConcurrentOperations(delayConfig.maxConcurrentOperations)
                .withBatchDelaySeconds(delayConfig.batchDelaySeconds);

        // Build single-group RDNS config if RDNS is enabled. The operation
        // accepts RdnsGroupConfiguration directly; the legacy single-config
        // variant is only a convenience wrapper that this dialog doesn't need
        // when routing through the operation.
        List<SecondaryIPRenewalService.RdnsGroupConfiguration> rdnsGroups = new ArrayList<>();
        if (rdnsConfig.enabled && rdnsConfig.dnsAccountLabel != null
                && rdnsConfig.dnsDomain != null && rdnsConfig.pattern != null) {
            SecondaryIPRenewalService.RdnsGroupConfiguration g =
                    new SecondaryIPRenewalService.RdnsGroupConfiguration();
            g.name = "Default";
            g.pattern = rdnsConfig.pattern;
            g.domain = rdnsConfig.dnsDomain;
            g.startIndex = rdnsConfig.startIndex;
            g.dnsPropagationSeconds = rdnsConfig.dnsPropagationSeconds;
            DnsProvider dnsProvider = createDnsProvider(rdnsConfig.dnsProvider, rdnsConfig.dnsAccountLabel, rdnsConfig.dnsDomain);
            if (dnsProvider != null) g.forwardDnsProvider = dnsProvider;
            if ("DeSec".equals(rdnsConfig.dnsProvider)) {
                g.desecCreateNew = rdnsConfig.desecCreateNew;
                g.desecNewDomain = rdnsConfig.desecNewDomain;
                g.desecApiToken = getDesecApiToken(rdnsConfig.dnsAccountLabel);
            }
            g.instanceIds = ipsToRenew.stream().map(ip -> ip.instanceId).distinct().toList();
            rdnsGroups.add(g);
        }

        com.agency.mtacontrol.service.operation.impl.SecondaryIpRenewalOperation.Input input =
                new com.agency.mtacontrol.service.operation.impl.SecondaryIpRenewalOperation.Input();
        input.ips = ipsToRenew;
        input.rdnsGroups = rdnsGroups;
        input.spfGroups = java.util.Collections.emptyList(); // SPF groups stay on legacy flow for now
        input.spfDmarcService = new com.agency.mtacontrol.service.dns.SpfDmarcService();

        com.agency.mtacontrol.service.operation.impl.SecondaryIpRenewalOperation op =
                new com.agency.mtacontrol.service.operation.impl.SecondaryIpRenewalOperation(renewalService);

        javafx.scene.Node owner = getDialogPane();
        com.agency.mtacontrol.service.operation.view.OperationLaunchSupport.launchAndExecute(owner, op, input);
        javafx.application.Platform.runLater(this::close);
    }

    // ==================== Helper Methods ====================

    private Credentials.DesecCredentials findDesecCredentials(String label) {
        if (vaultService == null || label == null) return null;
        Vault vault = vaultService.getCurrentVault();
        if (vault == null || vault.getVisibleCredentials() == null) return null;

        for (Credentials cred : vault.getVisibleCredentials()) {
            if (cred instanceof Credentials.DesecCredentials && label.equals(cred.getLabel())) {
                return (Credentials.DesecCredentials) cred;
            }
        }
        return null;
    }

    private List<InstanceRowData> getSelectedInstances() {
        return instancesData.stream()
                .filter(InstanceRowData::isSelected)
                .collect(Collectors.toList());
    }

    private int getSelectedIPCount() {
        int count = 0;
        for (InstanceRowData instance : instancesData) {
            if (instance.isSelected()) {
                count += instance.getIpCount();
            }
        }
        return count;
    }

    private void selectAll() {
        instancesData.forEach(row -> row.setSelected(true));
    }

    private void deselectAll() {
        instancesData.forEach(row -> row.setSelected(false));
    }

    private void updateSelectionCount() {
        int selectedInstances = (int) instancesData.stream().filter(InstanceRowData::isSelected).count();
        int selectedIPs = getSelectedIPCount();
        selectionCountLabel.setText(String.format("Selected: %d instance(s) (%d IPs)", selectedInstances, selectedIPs));
    }

    private void copyToClipboard(String text) {
        ClipboardContent content = new ClipboardContent();
        content.putString(text);
        Clipboard.getSystemClipboard().setContent(content);
    }

    private FontIcon createIcon(FontAwesomeSolid icon) {
        FontIcon fontIcon = new FontIcon(icon);
        fontIcon.setIconSize(12);
        return fontIcon;
    }

    private void showError(String title, String message) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.setTitle(title);
        alert.setHeaderText(null);
        alert.setContentText(message);
        alert.showAndWait();
    }

    private void showInfo(String title, String message) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION);
        alert.setTitle(title);
        alert.setHeaderText(null);
        alert.setContentText(message);
        alert.showAndWait();
    }

    // ==================== Configuration Classes ====================

    /**
     * UI configuration for RDNS settings - matches the Set PTR dialog pattern.
     */
    private static class RdnsConfiguration {
        boolean enabled = false;
        String pattern = "mail-{ip_last}";   // e.g., "mail-{ip_last}" or "server{index}"
        String domain;                        // e.g., "example.dedyn.io"
        int startIndex = 1;

        // DNS Provider configuration
        String dnsProvider = "DeSec";
        String dnsAccountLabel;
        String dnsDomain;

        // DeSec specific options
        boolean desecCreateNew = false;
        String desecNewDomain;

        // PTR settings
        int ipsToAddToDns = 3;              // Number of IPs to add to DNS before setting PTR
        int dnsPropagationSeconds = 100;    // Wait time for DNS propagation before setting PTR (default 100s)
    }

    private static class DnsProviderConfig {
        boolean enabled = false;
        String provider = "DeSec";
        String accountLabel;
        String domain;
    }

    private static class DelayConfig {
        int retryAttempts = 3;
        int retryDelaySeconds = 30;
        int propagationDelaySeconds = 60;
        int operationDelaySeconds = 1;
        int releaseWaitSeconds = 60;
        int maxConcurrentOperations = 5;  // Parallel threads
        int batchDelaySeconds = 6;        // Delay between parallel batches
    }

    /**
     * SPF Configuration - allows grouping instances for SPF records.
     */
    private static class SpfConfiguration {
        boolean enabled = false;
        boolean autoCreateAfterRenewal = true;  // Create SPF records after successful renewal
        String dnsProvider = "DeSec";
        String dnsAccountLabel;
        String dnsDomain;
        List<SpfGroupConfig> groups = new ArrayList<>();

        // DMARC settings (shared across groups or per-group)
        String dmarcPolicy = "reject";  // none, quarantine, reject
        String dmarcEmail;              // rua/ruf email for reports
    }

    /**
     * SPF Group Configuration - instances grouped for shared SPF/DMARC records.
     * Each group has its own SPF and DMARC record with the same subdomain name.
     */
    private static class SpfGroupConfig {
        String groupName;
        String subdomain;       // Record name (e.g., "fluxwolf" for fluxwolf.domain.com)
        String spfPolicy = "-all";  // SPF policy: -all, ~all, ?all
        boolean includeA = true;
        boolean includeMx = false;
        List<String> instanceIds = new ArrayList<>();

        // Per-group DMARC settings
        String dmarcPolicy = "quarantine";  // none, quarantine, reject
        String dmarcEmail = "";             // Report email for this group

        // Generated at runtime based on renewed IPs (includes both primary and secondary)
        List<String> ips = new ArrayList<>();
        List<String> primaryIps = new ArrayList<>();  // Primary IPs of instances

        public SpfGroupConfig() {
        }

        public SpfGroupConfig(String groupName, String subdomain) {
            this.groupName = groupName;
            this.subdomain = subdomain;
        }

        public String buildSpfRecord() {
            StringBuilder spf = new StringBuilder("v=spf1");
            if (includeA) spf.append(" a");
            if (includeMx) spf.append(" mx");
            // Include all IPs (primary + secondary)
            Set<String> allIps = new LinkedHashSet<>();
            allIps.addAll(primaryIps);
            allIps.addAll(ips);
            for (String ip : allIps) {
                if (ip != null && !ip.isEmpty()) {
                    spf.append(" ip4:").append(ip);
                }
            }
            spf.append(" ").append(spfPolicy);
            return spf.toString();
        }

        public String buildDmarcRecord() {
            // DMARC record for this specific group
            StringBuilder dmarc = new StringBuilder("v=DMARC1; p=").append(dmarcPolicy);
            if (dmarcEmail != null && !dmarcEmail.isEmpty()) {
                dmarc.append("; rua=mailto:").append(dmarcEmail);
                dmarc.append("; ruf=mailto:").append(dmarcEmail);
            }
            dmarc.append("; pct=100");
            return dmarc.toString();
        }

        public int getTotalIpCount() {
            Set<String> allIps = new LinkedHashSet<>();
            allIps.addAll(primaryIps);
            allIps.addAll(ips);
            return (int) allIps.stream().filter(ip -> ip != null && !ip.isEmpty()).count();
        }
    }

    /**
     * Load timing defaults from vault settings.
     */
    private void loadTimingDefaults() {
        if (vaultService == null) return;

        Vault vault = vaultService.getCurrentVault();
        if (vault == null || vault.getSettings() == null) return;

        Vault.Settings settings = vault.getSettings();
        delayConfig.maxConcurrentOperations = settings.getRenewalMaxConcurrentOps();
        delayConfig.batchDelaySeconds = settings.getRenewalBatchDelaySeconds();
        delayConfig.releaseWaitSeconds = settings.getRenewalReleaseWaitSeconds();
        delayConfig.propagationDelaySeconds = settings.getRenewalDnsPropagationSeconds();
        delayConfig.retryAttempts = settings.getRenewalRetryAttempts();
        delayConfig.retryDelaySeconds = settings.getRenewalRetryDelaySeconds();

        log.debug("Loaded timing defaults from settings: concurrent={}, batchDelay={}, releaseWait={}",
                delayConfig.maxConcurrentOperations, delayConfig.batchDelaySeconds, delayConfig.releaseWaitSeconds);
    }

    /**
     * Save current timing settings as defaults to vault.
     */
    private void saveTimingDefaults() {
        if (vaultService == null) {
            showError("Cannot Save", "Vault service not available.");
            return;
        }

        Vault vault = vaultService.getCurrentVault();
        if (vault == null) {
            showError("Cannot Save", "No vault is currently loaded.");
            return;
        }

        Vault.Settings settings = vault.getSettings();
        if (settings == null) {
            settings = new Vault.Settings();
            vault.setSettings(settings);
        }

        settings.setRenewalMaxConcurrentOps(delayConfig.maxConcurrentOperations);
        settings.setRenewalBatchDelaySeconds(delayConfig.batchDelaySeconds);
        settings.setRenewalReleaseWaitSeconds(delayConfig.releaseWaitSeconds);
        settings.setRenewalDnsPropagationSeconds(delayConfig.propagationDelaySeconds);
        settings.setRenewalRetryAttempts(delayConfig.retryAttempts);
        settings.setRenewalRetryDelaySeconds(delayConfig.retryDelaySeconds);

        try {
            vaultService.saveCurrentVaultAsync();
            showInfo("Settings Saved", "Timing settings saved as defaults.");
            log.info("Saved timing defaults: concurrent={}, batchDelay={}, releaseWait={}",
                    delayConfig.maxConcurrentOperations, delayConfig.batchDelaySeconds, delayConfig.releaseWaitSeconds);
        } catch (Exception e) {
            log.error("Failed to save timing defaults", e);
            showError("Save Failed", "Could not save settings: " + com.agency.mtacontrol.service.ErrorSuggestionEngine.friendly(e));
        }
    }

    // ==================== Data Classes ====================

    /**
     * Row data for the Instance table - represents one EC2 instance with its secondary IPs.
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

            // Create preview of IPs (show which have public IPs)
            long withPublicIp = ips.stream().filter(ip -> ip.hasPublicIp).count();
            long withoutPublicIp = ips.size() - withPublicIp;

            String preview = ips.stream()
                    .filter(ip -> ip.hasPublicIp)
                    .map(ip -> ip.publicIp)
                    .limit(3)
                    .collect(Collectors.joining(", "));
            if (withPublicIp > 3) {
                preview += " ...+" + (withPublicIp - 3);
            }
            if (withoutPublicIp > 0) {
                preview += (preview.isEmpty() ? "" : " | ") + withoutPublicIp + " w/o public IP";
            }
            if (preview.isEmpty()) {
                preview = "(no public IPs attached)";
            }
            this.ipsPreview = new SimpleStringProperty(preview);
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
}
