package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.model.Credentials;
import com.agency.mtacontrol.model.Server;
import com.agency.mtacontrol.model.Vault;
import com.agency.mtacontrol.security.VaultService;
import com.agency.mtacontrol.service.OperationManager;
import com.agency.mtacontrol.service.OperationManager.Operation;
import com.agency.mtacontrol.service.OperationManager.OperationResult;
import com.agency.mtacontrol.service.OperationManager.OperationType;
import com.agency.mtacontrol.service.pmta.PmtaConfigGenerator;
import com.agency.mtacontrol.service.pmta.PmtaConfigManager;
import com.agency.mtacontrol.service.pmta.PmtaConfigModel;
import com.agency.mtacontrol.service.pmta.PmtaConfigModel.*;
import com.agency.mtacontrol.service.ssh.SshConnectionService;
import com.agency.mtacontrol.service.ssh.SshCredentialResolver;
import com.agency.mtacontrol.ui.theme.AppTheme;
import com.agency.mtacontrol.ui.theme.AppTheme.LabelType;
import com.agency.mtacontrol.ui.theme.StyleUtils;

import javafx.application.Platform;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * JavaFX pane for managing PowerMTA configurations on remote servers.
 * Provides a professional AWS-console-style interface for VMTA, pool,
 * domain, and ISP preset management with live config preview.
 */
public class PmtaConfigManagerPane extends VBox {

    private static final Logger log = LoggerFactory.getLogger(PmtaConfigManagerPane.class);

    private final VaultService vaultService;
    private final SshConnectionService sshService;
    private final PmtaConfigManager configManager;
    private final OperationManager operationManager;

    // State
    private PmtaConfigModel currentModel;
    private Credentials.SshCredentials selectedCredentials;
    private String selectedServerLabel;

    // Metric cards
    private MetricCard serversCard;
    private MetricCard vmtasCard;
    private MetricCard poolsCard;
    private MetricCard dkimCard;

    // Toolbar
    private ComboBox<String> serverSelector;
    private StatusBadge versionBadge;

    // Tables
    private TableView<VmtaConfig> vmtaTable;
    private TableView<PoolConfig> poolTable;
    private TableView<DomainConfig> domainTable;

    // Observable lists backing the tables
    private final ObservableList<VmtaConfig> vmtaList = FXCollections.observableArrayList();
    private final ObservableList<PoolConfig> poolList = FXCollections.observableArrayList();
    private final ObservableList<DomainConfig> domainList = FXCollections.observableArrayList();

    // ISP presets
    private final List<ToggleButton> presetToggles = new ArrayList<>();

    // Config preview
    private TextArea configPreview;
    private TitledPane previewPane;

    // Tab pane
    private TabPane tabPane;

    // Skeleton loading overlay for tab area
    private StackPane tabContainer;
    private VBox skeletonOverlay;

    // All servers from all sources (AWS, Azure, Manual)
    private final List<Server> allServers;

    public PmtaConfigManagerPane(VaultService vaultService) {
        this(vaultService, new ArrayList<>());
    }

    public PmtaConfigManagerPane(VaultService vaultService, List<Server> allServers) {
        super(AppTheme.SPACING_LG);
        this.vaultService = vaultService;
        this.allServers = new ArrayList<>(allServers);
        this.sshService = new SshConnectionService();
        this.configManager = new PmtaConfigManager(sshService);
        this.operationManager = OperationManager.getInstance();
        this.currentModel = new PmtaConfigModel();

        setPadding(new Insets(0));
        setStyle("-fx-background-color: " + AppTheme.bgPrimary() + ";");

        buildUI();
    }

    // ==================== UI Construction ====================

    private void buildUI() {
        VBox mainContent = new VBox(AppTheme.SPACING_LG);
        mainContent.setPadding(new Insets(AppTheme.SPACING_XXL));

        mainContent.getChildren().addAll(
                buildHeader(),
                buildMetricCardsRow(),
                buildToolbar(),
                buildMainContent(),
                buildConfigPreview()
        );

        ScrollPane scrollPane = new ScrollPane(mainContent);
        scrollPane.setFitToWidth(true);
        scrollPane.setFitToHeight(true);
        scrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scrollPane.setStyle("-fx-background-color: transparent;");
        getChildren().add(scrollPane);
        VBox.setVgrow(scrollPane, Priority.ALWAYS);
    }

    private VBox buildHeader() {
        VBox header = new VBox(AppTheme.SPACING_XS);

        Label title = new Label("PMTA Config Manager");
        title.setStyle(String.format(
                "-fx-font-size: %.0fpx; -fx-font-weight: %s; -fx-text-fill: %s;",
                AppTheme.FONT_XXL, AppTheme.FONT_WEIGHT_BOLD, AppTheme.textPrimary()));

        Label subtitle = new Label("Manage PowerMTA configurations, VMTAs, pools, and domain throttling across your servers");
        subtitle.setStyle(String.format(
                "-fx-font-size: %.0fpx; -fx-text-fill: %s;",
                AppTheme.FONT_MD, AppTheme.textSecondary()));

        header.getChildren().addAll(title, subtitle);
        return header;
    }

    private FlowPane buildMetricCardsRow() {
        serversCard = new MetricCard("Servers", FontAwesomeSolid.SERVER, "0", "Available servers");
        vmtasCard = new MetricCard("VMTAs", FontAwesomeSolid.NETWORK_WIRED, "0", "Virtual MTAs configured");
        poolsCard = new MetricCard("Pools", FontAwesomeSolid.LAYER_GROUP, "0", "VMTA pools");
        dkimCard = new MetricCard("DKIM Keys", FontAwesomeSolid.KEY, "0", "Domain keys registered");

        serversCard.setStatus(MetricCard.Status.NORMAL);
        vmtasCard.setStatus(MetricCard.Status.NORMAL);
        poolsCard.setStatus(MetricCard.Status.NORMAL);
        dkimCard.setStatus(MetricCard.Status.NORMAL);

        for (MetricCard card : new MetricCard[]{serversCard, vmtasCard, poolsCard, dkimCard}) {
            card.setMinWidth(200);
            card.setPrefWidth(250);
            card.setMaxWidth(350);
        }

        FlowPane row = new FlowPane(AppTheme.SPACING_LG, AppTheme.SPACING_LG);
        row.getChildren().addAll(serversCard, vmtasCard, poolsCard, dkimCard);

        updateServerCount();

        return row;
    }

    private FlowPane buildToolbar() {
        FlowPane toolbar = new FlowPane(AppTheme.SPACING_SM, AppTheme.SPACING_SM);
        toolbar.setAlignment(Pos.CENTER_LEFT);
        toolbar.setPadding(new Insets(AppTheme.SPACING_MD, AppTheme.SPACING_LG, AppTheme.SPACING_MD, AppTheme.SPACING_LG));

        // Server selector
        serverSelector = new ComboBox<>();
        serverSelector.setPromptText("Select Server...");
        serverSelector.setPrefWidth(220);
        StyleUtils.applyComboBox(serverSelector);
        populateServerSelector();
        serverSelector.setOnAction(e -> onServerSelected());

        // Version badge
        versionBadge = new StatusBadge("No server", StatusBadge.Status.NEUTRAL);

        // Action buttons
        Button generateBtn = createToolbarButton("Generate Config", FontAwesomeSolid.COG);
        StyleUtils.applyPrimaryButton(generateBtn);
        generateBtn.setOnAction(e -> onGenerateConfig());

        Button deployBtn = createToolbarButton("Deploy", FontAwesomeSolid.UPLOAD);
        StyleUtils.applyDangerButton(deployBtn);
        deployBtn.setOnAction(e -> onDeploy());

        Button backupBtn = createToolbarButton("Backup", FontAwesomeSolid.SAVE);
        StyleUtils.applySecondaryButton(backupBtn);
        backupBtn.setOnAction(e -> onBackup());

        Button validateBtn = createToolbarButton("Validate", FontAwesomeSolid.CHECK_DOUBLE);
        StyleUtils.applySecondaryButton(validateBtn);
        validateBtn.setOnAction(e -> onValidate());

        Button diffBtn = createToolbarButton("Diff", FontAwesomeSolid.EXCHANGE_ALT);
        StyleUtils.applySecondaryButton(diffBtn);
        diffBtn.setOnAction(e -> onDiff());

        Button viewRawBtn = createToolbarButton("View Raw", FontAwesomeSolid.FILE_CODE);
        StyleUtils.applySecondaryButton(viewRawBtn);
        viewRawBtn.setOnAction(e -> onViewRaw());

        toolbar.getChildren().addAll(
                serverSelector, versionBadge,
                generateBtn, deployBtn,
                backupBtn, validateBtn,
                diffBtn, viewRawBtn
        );

        return toolbar;
    }

    private Button createToolbarButton(String text, FontAwesomeSolid icon) {
        Button btn = new Button(text);
        FontIcon fi = new FontIcon(icon);
        fi.setIconSize(AppTheme.ICON_SM);
        btn.setGraphic(fi);
        return btn;
    }

    private VBox buildMainContent() {
        VBox content = new VBox();
        VBox.setVgrow(content, Priority.ALWAYS);

        tabPane = new TabPane();
        tabPane.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        tabPane.getStyleClass().add("floating");
        VBox.setVgrow(tabPane, Priority.ALWAYS);

        Tab vmtaTab = new Tab("VMTAs");
        vmtaTab.setGraphic(createTabIcon(FontAwesomeSolid.NETWORK_WIRED));
        vmtaTab.setContent(buildVmtaTab());

        Tab poolTab = new Tab("Pools");
        poolTab.setGraphic(createTabIcon(FontAwesomeSolid.LAYER_GROUP));
        poolTab.setContent(buildPoolTab());

        Tab domainTab = new Tab("Domains");
        domainTab.setGraphic(createTabIcon(FontAwesomeSolid.GLOBE));
        domainTab.setContent(buildDomainTab());

        Tab ispTab = new Tab("ISP Presets");
        ispTab.setGraphic(createTabIcon(FontAwesomeSolid.SLIDERS_H));
        ispTab.setContent(buildIspPresetsTab());

        tabPane.getTabs().addAll(vmtaTab, poolTab, domainTab, ispTab);

        // Wrap tabPane in StackPane for skeleton overlay
        skeletonOverlay = buildSkeletonOverlay();
        skeletonOverlay.setVisible(false);
        skeletonOverlay.setManaged(false);

        tabContainer = new StackPane(tabPane, skeletonOverlay);
        VBox.setVgrow(tabContainer, Priority.ALWAYS);

        content.getChildren().add(tabContainer);
        return content;
    }

    private VBox buildSkeletonOverlay() {
        VBox overlay = new VBox(AppTheme.SPACING_MD);
        overlay.setAlignment(Pos.CENTER);
        overlay.setPadding(new Insets(AppTheme.SPACING_XXL));
        overlay.setStyle(String.format(
                "-fx-background-color: %s; -fx-background-radius: %.0f;",
                AppTheme.bgPrimary(), AppTheme.RADIUS_LG));

        ProgressIndicator spinner = new ProgressIndicator();
        spinner.setPrefSize(48, 48);

        Label loadingLabel = new Label("Loading configuration from server...");
        loadingLabel.setStyle(String.format(
                "-fx-font-size: %.0fpx; -fx-font-weight: %s; -fx-text-fill: %s;",
                AppTheme.FONT_LG, AppTheme.FONT_WEIGHT_SEMIBOLD, AppTheme.textSecondary()));

        Label detailLabel = new Label("Detecting PMTA version, reading config, parsing directives...");
        detailLabel.setStyle(String.format(
                "-fx-font-size: %.0fpx; -fx-text-fill: %s;",
                AppTheme.FONT_SM, AppTheme.textSecondary()));

        // Skeleton bars
        VBox skeletonBars = new VBox(AppTheme.SPACING_SM);
        skeletonBars.setMaxWidth(500);
        for (int i = 0; i < 5; i++) {
            Region bar = new Region();
            bar.setPrefHeight(12);
            bar.setMaxWidth(300 + (i % 3) * 80);
            bar.setStyle(String.format(
                    "-fx-background-color: %s; -fx-background-radius: 4;",
                    AppTheme.border()));
            skeletonBars.getChildren().add(bar);
        }

        overlay.getChildren().addAll(spinner, loadingLabel, detailLabel, skeletonBars);
        return overlay;
    }

    private void showSkeletonLoading(boolean show) {
        Platform.runLater(() -> {
            skeletonOverlay.setVisible(show);
            skeletonOverlay.setManaged(show);
            tabPane.setDisable(show);
        });
    }

    private FontIcon createTabIcon(FontAwesomeSolid icon) {
        FontIcon fi = new FontIcon(icon);
        fi.setIconSize(AppTheme.ICON_SM);
        fi.setIconColor(Color.web(AppTheme.textSecondary()));
        return fi;
    }

    // ==================== VMTA Tab ====================

    @SuppressWarnings("unchecked")
    private VBox buildVmtaTab() {
        VBox container = new VBox(AppTheme.SPACING_MD);
        container.setPadding(new Insets(AppTheme.SPACING_MD));

        vmtaTable = new TableView<>(vmtaList);
        vmtaTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_ALL_COLUMNS);
        vmtaTable.setPlaceholder(EmptyState.emptyTable("VMTAs", this::showAddVmtaDialog));
        VBox.setVgrow(vmtaTable, Priority.ALWAYS);
        vmtaTable.setPrefHeight(300);

        TableColumn<VmtaConfig, String> nameCol = new TableColumn<>("Name");
        nameCol.setCellValueFactory(cd -> new SimpleStringProperty(cd.getValue().getName()));
        nameCol.prefWidthProperty().bind(vmtaTable.widthProperty().multiply(0.18));

        TableColumn<VmtaConfig, String> privateIpCol = new TableColumn<>("Private IP");
        privateIpCol.setCellValueFactory(cd -> new SimpleStringProperty(cd.getValue().getSmtpSourceHost()));
        privateIpCol.prefWidthProperty().bind(vmtaTable.widthProperty().multiply(0.15));

        TableColumn<VmtaConfig, String> publicIpCol = new TableColumn<>("Public IP");
        publicIpCol.setCellValueFactory(cd -> new SimpleStringProperty(
                cd.getValue().getPublicIp() != null ? cd.getValue().getPublicIp() : "-"));
        publicIpCol.prefWidthProperty().bind(vmtaTable.widthProperty().multiply(0.15));

        TableColumn<VmtaConfig, String> heloCol = new TableColumn<>("HELO");
        heloCol.setCellValueFactory(cd -> new SimpleStringProperty(
                cd.getValue().getHeloName() != null ? cd.getValue().getHeloName() : "-"));
        heloCol.prefWidthProperty().bind(vmtaTable.widthProperty().multiply(0.20));

        TableColumn<VmtaConfig, Number> rateCol = new TableColumn<>("Max Rate");
        rateCol.setCellValueFactory(cd -> new SimpleIntegerProperty(cd.getValue().getMaxMsgRate()));
        rateCol.prefWidthProperty().bind(vmtaTable.widthProperty().multiply(0.12));

        TableColumn<VmtaConfig, Number> connCol = new TableColumn<>("Max Conn");
        connCol.setCellValueFactory(cd -> new SimpleIntegerProperty(cd.getValue().getMaxConnections()));
        connCol.prefWidthProperty().bind(vmtaTable.widthProperty().multiply(0.12));

        TableColumn<VmtaConfig, String> dkimCol = new TableColumn<>("DKIM");
        dkimCol.setCellValueFactory(cd -> new SimpleStringProperty(
                cd.getValue().getDkimSign() != null ? cd.getValue().getDkimSign() : "-"));
        dkimCol.prefWidthProperty().bind(vmtaTable.widthProperty().multiply(0.08));

        vmtaTable.getColumns().addAll(nameCol, privateIpCol, publicIpCol, heloCol, rateCol, connCol, dkimCol);

        HBox actions = buildTableActions(
                "Add VMTA", this::showAddVmtaDialog,
                "Edit", this::showEditVmtaDialog,
                "Remove", this::removeSelectedVmta
        );

        container.getChildren().addAll(vmtaTable, actions);
        return container;
    }

    // ==================== Pool Tab ====================

    @SuppressWarnings("unchecked")
    private VBox buildPoolTab() {
        VBox container = new VBox(AppTheme.SPACING_MD);
        container.setPadding(new Insets(AppTheme.SPACING_MD));

        poolTable = new TableView<>(poolList);
        poolTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_ALL_COLUMNS);
        poolTable.setPlaceholder(EmptyState.emptyTable("Pools", this::showAddPoolDialog));
        VBox.setVgrow(poolTable, Priority.ALWAYS);
        poolTable.setPrefHeight(300);

        TableColumn<PoolConfig, String> nameCol = new TableColumn<>("Name");
        nameCol.setCellValueFactory(cd -> new SimpleStringProperty(cd.getValue().getName()));
        nameCol.prefWidthProperty().bind(poolTable.widthProperty().multiply(0.18));

        TableColumn<PoolConfig, String> vmtasCol = new TableColumn<>("VMTAs");
        vmtasCol.setCellValueFactory(cd -> new SimpleStringProperty(
                String.join(", ", cd.getValue().getVmtaNames())));
        vmtasCol.prefWidthProperty().bind(poolTable.widthProperty().multiply(0.30));

        TableColumn<PoolConfig, Number> rateCol = new TableColumn<>("Max Rate");
        rateCol.setCellValueFactory(cd -> new SimpleIntegerProperty(cd.getValue().getMaxMsgRate()));
        rateCol.prefWidthProperty().bind(poolTable.widthProperty().multiply(0.14));

        TableColumn<PoolConfig, Number> limitCol = new TableColumn<>("Pool Limit");
        limitCol.setCellValueFactory(cd -> new SimpleIntegerProperty(cd.getValue().getPoolLimit()));
        limitCol.prefWidthProperty().bind(poolTable.widthProperty().multiply(0.14));

        TableColumn<PoolConfig, String> patternsCol = new TableColumn<>("Patterns");
        patternsCol.setCellValueFactory(cd -> new SimpleStringProperty(
                cd.getValue().getPatterns().stream()
                        .map(PatternConfig::getPattern)
                        .collect(Collectors.joining(", "))));
        patternsCol.prefWidthProperty().bind(poolTable.widthProperty().multiply(0.24));

        poolTable.getColumns().addAll(nameCol, vmtasCol, rateCol, limitCol, patternsCol);

        HBox actions = buildTableActions(
                "Add Pool", this::showAddPoolDialog,
                "Edit", this::showEditPoolDialog,
                "Remove", this::removeSelectedPool
        );

        container.getChildren().addAll(poolTable, actions);
        return container;
    }

    // ==================== Domain Tab ====================

    @SuppressWarnings("unchecked")
    private VBox buildDomainTab() {
        VBox container = new VBox(AppTheme.SPACING_MD);
        container.setPadding(new Insets(AppTheme.SPACING_MD));

        domainTable = new TableView<>(domainList);
        domainTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_ALL_COLUMNS);
        domainTable.setPlaceholder(EmptyState.emptyTable("Domains", this::showAddDomainDialog));
        VBox.setVgrow(domainTable, Priority.ALWAYS);
        domainTable.setPrefHeight(300);

        TableColumn<DomainConfig, String> nameCol = new TableColumn<>("Domain");
        nameCol.setCellValueFactory(cd -> new SimpleStringProperty(cd.getValue().getName()));
        nameCol.prefWidthProperty().bind(domainTable.widthProperty().multiply(0.20));

        TableColumn<DomainConfig, Number> smtpOutCol = new TableColumn<>("Max SMTP Out");
        smtpOutCol.setCellValueFactory(cd -> new SimpleIntegerProperty(cd.getValue().getMaxSmtpOut()));
        smtpOutCol.prefWidthProperty().bind(domainTable.widthProperty().multiply(0.15));

        TableColumn<DomainConfig, Number> rateCol = new TableColumn<>("Max Rate");
        rateCol.setCellValueFactory(cd -> new SimpleIntegerProperty(cd.getValue().getMaxMsgRate()));
        rateCol.prefWidthProperty().bind(domainTable.widthProperty().multiply(0.14));

        TableColumn<DomainConfig, Number> connCol = new TableColumn<>("Max Conn");
        connCol.setCellValueFactory(cd -> new SimpleIntegerProperty(cd.getValue().getMaxConnections()));
        connCol.prefWidthProperty().bind(domainTable.widthProperty().multiply(0.14));

        TableColumn<DomainConfig, String> retryCol = new TableColumn<>("Retry After");
        retryCol.setCellValueFactory(cd -> new SimpleStringProperty(
                cd.getValue().getRetryAfter() != null ? cd.getValue().getRetryAfter() : "-"));
        retryCol.prefWidthProperty().bind(domainTable.widthProperty().multiply(0.20));

        TableColumn<DomainConfig, String> bounceCol = new TableColumn<>("Bounce After");
        bounceCol.setCellValueFactory(cd -> new SimpleStringProperty(
                cd.getValue().getBounceAfter() != null ? cd.getValue().getBounceAfter() : "-"));
        bounceCol.prefWidthProperty().bind(domainTable.widthProperty().multiply(0.17));

        domainTable.getColumns().addAll(nameCol, smtpOutCol, rateCol, connCol, retryCol, bounceCol);

        HBox actions = buildTableActions(
                "Add Domain", this::showAddDomainDialog,
                "Edit", this::showEditDomainDialog,
                "Remove", this::removeSelectedDomain
        );

        container.getChildren().addAll(domainTable, actions);
        return container;
    }

    // ==================== ISP Presets Tab ====================

    private VBox buildIspPresetsTab() {
        VBox container = new VBox(AppTheme.SPACING_LG);
        container.setPadding(new Insets(AppTheme.SPACING_LG));

        Label info = new Label("Toggle ISP presets to add optimized domain throttling rules. " +
                "These presets include connection limits and retry schedules based on industry best practices.");
        info.setWrapText(true);
        info.setStyle(String.format("-fx-font-size: %.0fpx; -fx-text-fill: %s;",
                AppTheme.FONT_MD, AppTheme.textSecondary()));

        GridPane grid = new GridPane();
        grid.setHgap(AppTheme.SPACING_MD);
        grid.setVgap(AppTheme.SPACING_MD);

        IspPreset[] presets = IspPreset.values();
        int col = 0;
        int row = 0;
        for (IspPreset preset : presets) {
            ToggleButton toggle = createPresetToggle(preset);
            presetToggles.add(toggle);
            grid.add(toggle, col, row);
            col++;
            if (col >= 4) {
                col = 0;
                row++;
            }
        }

        Button applyBtn = new Button("Apply Selected Presets");
        FontIcon applyIcon = new FontIcon(FontAwesomeSolid.CHECK);
        applyIcon.setIconSize(AppTheme.ICON_SM);
        applyBtn.setGraphic(applyIcon);
        StyleUtils.applyPrimaryButton(applyBtn);
        applyBtn.setOnAction(e -> applySelectedPresets());

        container.getChildren().addAll(info, grid, applyBtn);
        return container;
    }

    private ToggleButton createPresetToggle(IspPreset preset) {
        ToggleButton toggle = new ToggleButton();
        toggle.setUserData(preset);
        toggle.setPrefWidth(180);
        toggle.setPrefHeight(60);

        VBox content = new VBox(AppTheme.SPACING_XXS);
        content.setAlignment(Pos.CENTER);

        Label nameLabel = new Label(preset.name());
        nameLabel.setStyle(String.format("-fx-font-size: %.0fpx; -fx-font-weight: %s; -fx-text-fill: %s;",
                AppTheme.FONT_MD, AppTheme.FONT_WEIGHT_SEMIBOLD, AppTheme.textPrimary()));

        Label domainLabel = new Label(preset.getDomain());
        domainLabel.setStyle(String.format("-fx-font-size: %.0fpx; -fx-text-fill: %s;",
                AppTheme.FONT_XS, AppTheme.textSecondary()));

        content.getChildren().addAll(nameLabel, domainLabel);
        toggle.setGraphic(content);
        toggle.setText(null);

        toggle.setStyle(String.format(
                "-fx-background-color: %s; -fx-border-color: %s; -fx-border-radius: %.0f; -fx-background-radius: %.0f;",
                AppTheme.surface(), AppTheme.border(), AppTheme.RADIUS_LG, AppTheme.RADIUS_LG));

        toggle.selectedProperty().addListener((obs, wasSelected, isSelected) -> {
            if (isSelected) {
                toggle.setStyle(String.format(
                        "-fx-background-color: %s; -fx-border-color: %s; -fx-border-radius: %.0f; " +
                                "-fx-background-radius: %.0f; -fx-border-width: 2;",
                        AppTheme.PRIMARY_SUBTLE, AppTheme.PRIMARY, AppTheme.RADIUS_LG, AppTheme.RADIUS_LG));
            } else {
                toggle.setStyle(String.format(
                        "-fx-background-color: %s; -fx-border-color: %s; -fx-border-radius: %.0f; -fx-background-radius: %.0f;",
                        AppTheme.surface(), AppTheme.border(), AppTheme.RADIUS_LG, AppTheme.RADIUS_LG));
            }
        });

        // Check if the preset domain already exists in the model
        for (DomainConfig dc : currentModel.getDomains()) {
            if (dc.getName() != null && dc.getName().equals(preset.getDomain())) {
                toggle.setSelected(true);
                break;
            }
        }

        return toggle;
    }

    private void applySelectedPresets() {
        // Remove existing preset domains, then add selected ones
        IspPreset[] allPresets = IspPreset.values();
        for (IspPreset preset : allPresets) {
            domainList.removeIf(dc -> dc.getName() != null && dc.getName().equals(preset.getDomain()));
            currentModel.getDomains().removeIf(dc -> dc.getName() != null && dc.getName().equals(preset.getDomain()));
        }

        int selectedCount = 0;
        for (ToggleButton toggle : presetToggles) {
            if (toggle.isSelected()) {
                IspPreset preset = (IspPreset) toggle.getUserData();
                DomainConfig dc = preset.toDomainConfig();
                domainList.add(dc);
                currentModel.getDomains().add(dc);
                selectedCount++;
            }
        }

        updateMetricCards();
        refreshConfigPreview();
        ToastNotification.success("ISP presets applied (" + selectedCount + " selected)");
    }

    // ==================== Config Preview ====================

    private TitledPane buildConfigPreview() {
        VBox previewContainer = new VBox(AppTheme.SPACING_SM);
        previewContainer.setPadding(new Insets(AppTheme.SPACING_MD));

        HBox previewHeader = new HBox(AppTheme.SPACING_SM);
        previewHeader.setAlignment(Pos.CENTER_LEFT);

        Button copyBtn = new Button("Copy to Clipboard");
        FontIcon copyIcon = new FontIcon(FontAwesomeSolid.COPY);
        copyIcon.setIconSize(AppTheme.ICON_SM);
        copyBtn.setGraphic(copyIcon);
        StyleUtils.applySecondaryButton(copyBtn);
        copyBtn.setOnAction(e -> {
            ClipboardContent cc = new ClipboardContent();
            cc.putString(configPreview.getText());
            Clipboard.getSystemClipboard().setContent(cc);
            ToastNotification.success("Config copied to clipboard");
        });

        previewHeader.getChildren().add(copyBtn);

        configPreview = new TextArea();
        configPreview.setEditable(false);
        configPreview.setWrapText(false);
        configPreview.setPrefHeight(250);
        configPreview.setStyle("-fx-font-family: 'Consolas', 'SF Mono', 'DejaVu Sans Mono', 'Liberation Mono', monospace, monospace; " +
                "-fx-font-size: 12px; -fx-control-inner-background: " + AppTheme.bgSecondary() + ";");
        VBox.setVgrow(configPreview, Priority.ALWAYS);

        previewContainer.getChildren().addAll(previewHeader, configPreview);

        previewPane = new TitledPane("Config Preview", previewContainer);
        previewPane.setExpanded(false);
        previewPane.setAnimated(true);
        previewPane.setStyle(String.format(
                "-fx-background-color: %s; -fx-border-color: %s; -fx-border-radius: %.0f;",
                AppTheme.surface(), AppTheme.border(), AppTheme.RADIUS_LG));

        return previewPane;
    }

    // ==================== Table Action Buttons ====================

    private HBox buildTableActions(String addLabel, Runnable addAction,
                                   String editLabel, Runnable editAction,
                                   String removeLabel, Runnable removeAction) {
        HBox actions = new HBox(AppTheme.SPACING_SM);
        actions.setAlignment(Pos.CENTER_LEFT);
        actions.setPadding(new Insets(AppTheme.SPACING_SM, 0, 0, 0));

        Button addBtn = new Button(addLabel);
        FontIcon addIcon = new FontIcon(FontAwesomeSolid.PLUS);
        addIcon.setIconSize(AppTheme.ICON_SM);
        addBtn.setGraphic(addIcon);
        StyleUtils.applyPrimaryButton(addBtn);
        addBtn.setOnAction(e -> addAction.run());

        Button editBtn = new Button(editLabel);
        FontIcon editIcon = new FontIcon(FontAwesomeSolid.EDIT);
        editIcon.setIconSize(AppTheme.ICON_SM);
        editBtn.setGraphic(editIcon);
        StyleUtils.applySecondaryButton(editBtn);
        editBtn.setOnAction(e -> editAction.run());

        Button removeBtn = new Button(removeLabel);
        FontIcon removeIcon = new FontIcon(FontAwesomeSolid.TRASH_ALT);
        removeIcon.setIconSize(AppTheme.ICON_SM);
        removeBtn.setGraphic(removeIcon);
        StyleUtils.applyDangerButton(removeBtn);
        removeBtn.setOnAction(e -> removeAction.run());

        actions.getChildren().addAll(addBtn, editBtn, removeBtn);
        return actions;
    }

    // ==================== Server Selection ====================

    private void populateServerSelector() {
        serverSelector.getItems().clear();
        Vault vault = vaultService.getCurrentVault();

        // Add all servers from all sources (AWS, Azure, Manual)
        for (Server server : allServers) {
            serverSelector.getItems().add(formatServerDisplay(server));
        }

        // Also add manual servers from vault if not already present
        if (vault != null) {
            for (Server server : vault.getManualServers()) {
                String display = formatServerDisplay(server);
                if (!serverSelector.getItems().contains(display)) {
                    serverSelector.getItems().add(display);
                }
            }
        }

        // Count for metric card
        updateServerCount();
    }

    private String formatServerDisplay(Server server) {
        String label = server.getLabel() != null ? server.getLabel() : server.getId();
        String ip = server.getPrimaryPublicIp() != null ? server.getPrimaryPublicIp()
                : (server.getSshHost() != null ? server.getSshHost() : "");
        String provider = server.getProvider() != null ? server.getProvider().getCode().toUpperCase() : "VPS";
        return label + " [" + provider + "] (" + ip + ")";
    }

    private void updateServerCount() {
        int count = allServers.size();
        Vault vault = vaultService.getCurrentVault();
        if (vault != null) {
            // Add manual servers not already in allServers
            for (Server s : vault.getManualServers()) {
                String display = formatServerDisplay(s);
                boolean found = allServers.stream().anyMatch(a -> formatServerDisplay(a).equals(display));
                if (!found) count++;
            }
        }
        serversCard.setValue(String.valueOf(count));
    }

    private void onServerSelected() {
        String selected = serverSelector.getValue();
        if (selected == null || selected.isEmpty()) return;

        selectedServerLabel = selected;
        selectedCredentials = findCredentialsForServer(selected);

        if (selectedCredentials == null) {
            ToastNotification.warning("No SSH credentials found for selected server");
            versionBadge = new StatusBadge("No credentials", StatusBadge.Status.WARNING);
            updateToolbarVersionBadge();
            log.warn("No SSH credentials found for server: {}", selected);
            return;
        }

        // Show skeleton loading in the tab area
        showSkeletonLoading(true);

        // Detect PMTA version in background
        versionBadge = new StatusBadge("Detecting...", StatusBadge.Status.PENDING);
        updateToolbarVersionBadge();

        // Track with OperationManager
        operationManager.submit(
                "Loading PMTA config from " + selectedServerLabel,
                OperationType.OTHER,
                () -> {
                    Operation op = findLatestOperation("Loading PMTA config from " + selectedServerLabel);

                    try {
                        if (op != null) op.logInfo("Connecting to server via SSH...");

                        if (op != null) op.logInfo("Detecting PMTA version...");
                        PmtaConfigModel parsed = configManager.parseRemoteConfig(selectedCredentials);

                        if (parsed != null) {
                            if (op != null) op.logInfo("Reading configuration file...");
                            if (op != null) op.logInfo("Parsing VMTA, pool, and domain directives...");

                            String versionText = parsed.getPmtaVersion() != null
                                    ? parsed.getPmtaVersion().toString() : "Unknown";

                            int vmtaCount = parsed.getVmtas().size();
                            int poolCount = parsed.getPools().size();
                            int domainCount = parsed.getDomains().size();
                            int dkimCount = parsed.getDkimDomainKeys().size();

                            if (op != null) {
                                op.logInfo("Detected PMTA version: " + versionText);
                                op.logInfo("Found " + vmtaCount + " VMTAs, " + poolCount +
                                        " pools, " + domainCount + " domains, " + dkimCount + " DKIM keys");
                                op.logSuccess("Configuration loaded successfully");
                            }

                            Platform.runLater(() -> {
                                currentModel = parsed;
                                loadModelIntoTabs();
                                updateMetricCards();
                                refreshConfigPreview();

                                versionBadge = new StatusBadge(versionText, StatusBadge.Status.SUCCESS);
                                updateToolbarVersionBadge();
                                showSkeletonLoading(false);

                                ToastNotification.success("Loaded config from " + selectedServerLabel +
                                        " (" + vmtaCount + " VMTAs, " + poolCount + " pools, " +
                                        domainCount + " domains)");
                            });

                            return OperationResult.success("Loaded PMTA config: " + vmtaCount +
                                    " VMTAs, " + poolCount + " pools, " + domainCount + " domains");
                        } else {
                            if (op != null) op.logWarn("No PMTA configuration found on server");

                            Platform.runLater(() -> {
                                versionBadge = new StatusBadge("No config found", StatusBadge.Status.WARNING);
                                updateToolbarVersionBadge();
                                showSkeletonLoading(false);
                                ToastNotification.warning("No PMTA config found on server");
                            });

                            return OperationResult.failure("No PMTA config found on server");
                        }
                    } catch (Exception ex) {
                        log.error("Failed to load PMTA config from {}", selectedServerLabel, ex);
                        if (op != null) op.logError("Failed to load config: " + ex.getMessage());

                        Platform.runLater(() -> {
                            versionBadge = new StatusBadge("Error", StatusBadge.Status.DANGER);
                            updateToolbarVersionBadge();
                            showSkeletonLoading(false);
                            ToastNotification.error("Failed to load config: " + ex.getMessage());
                        });

                        return OperationResult.failure("Failed to load config: " + ex.getMessage());
                    }
                }
        );
    }

    private void updateToolbarVersionBadge() {
        // Replace version badge in toolbar
        HBox toolbar = (HBox) serverSelector.getParent();
        if (toolbar != null) {
            int idx = -1;
            for (int i = 0; i < toolbar.getChildren().size(); i++) {
                if (toolbar.getChildren().get(i) instanceof StatusBadge) {
                    idx = i;
                    break;
                }
            }
            if (idx >= 0) {
                toolbar.getChildren().set(idx, versionBadge);
            }
        }
    }

    private Credentials.SshCredentials findCredentialsForServer(String serverDisplayName) {
        Vault vault = vaultService.getCurrentVault();
        if (vault == null) return null;

        // Build combined server list: allServers + vault manual servers
        List<Server> combined = new ArrayList<>(allServers);
        if (vault.getManualServers() != null) {
            for (Server s : vault.getManualServers()) {
                String display = formatServerDisplay(s);
                boolean found = combined.stream().anyMatch(a -> formatServerDisplay(a).equals(display));
                if (!found) combined.add(s);
            }
        }

        // Find the matching server
        for (Server server : combined) {
            if (formatServerDisplay(server).equals(serverDisplayName)) {
                return findSshCredsForServer(vault, server);
            }
        }

        return null;
    }

    private Credentials.SshCredentials findSshCredsForServer(Vault vault, Server server) {
        return SshCredentialResolver.resolveCredentials(vault, server);
    }

    // ==================== Model <-> Tab Synchronization ====================

    private void loadModelIntoTabs() {
        vmtaList.setAll(currentModel.getVmtas());
        poolList.setAll(currentModel.getPools());
        domainList.setAll(currentModel.getDomains());
        syncPresetToggles();
    }

    private void syncModelFromTabs() {
        currentModel.setVmtas(new ArrayList<>(vmtaList));
        currentModel.setPools(new ArrayList<>(poolList));
        currentModel.setDomains(new ArrayList<>(domainList));
    }

    private void syncPresetToggles() {
        for (ToggleButton toggle : presetToggles) {
            IspPreset preset = (IspPreset) toggle.getUserData();
            boolean found = domainList.stream()
                    .anyMatch(dc -> dc.getName() != null && dc.getName().equals(preset.getDomain()));
            toggle.setSelected(found);
        }
    }

    private void updateMetricCards() {
        vmtasCard.setValue(String.valueOf(vmtaList.size()));
        poolsCard.setValue(String.valueOf(poolList.size()));
        dkimCard.setValue(String.valueOf(currentModel.getDkimDomainKeys().size()));
    }

    private void refreshConfigPreview() {
        syncModelFromTabs();
        try {
            String config = PmtaConfigGenerator.generate(currentModel);
            configPreview.setText(config);
        } catch (Exception e) {
            log.error("Error generating config preview", e);
            configPreview.setText("# Error generating config: " + e.getMessage());
        }
    }

    // ==================== VMTA CRUD ====================

    private void showAddVmtaDialog() {
        Dialog<VmtaConfig> dialog = new Dialog<>();
        dialog.setTitle("Add VMTA");
        dialog.initModality(javafx.stage.Modality.APPLICATION_MODAL);

        VBox form = new VBox(AppTheme.SPACING_MD);
        form.setPadding(new Insets(AppTheme.SPACING_XL));
        form.setMinWidth(450);

        TextField nameField = new TextField();
        nameField.setPromptText("e.g., vmta-10.0.0.1");
        StyleUtils.applyTextField(nameField);

        TextField privateIpField = new TextField();
        privateIpField.setPromptText("e.g., 10.0.0.1");
        StyleUtils.applyTextField(privateIpField);

        TextField publicIpField = new TextField();
        publicIpField.setPromptText("e.g., 54.x.x.x (optional)");
        StyleUtils.applyTextField(publicIpField);

        TextField heloField = new TextField();
        heloField.setPromptText("e.g., mail.example.com");
        StyleUtils.applyTextField(heloField);

        TextField maxRateField = new TextField("0");
        maxRateField.setPromptText("Messages/min (0 = unlimited)");
        StyleUtils.applyTextField(maxRateField);

        TextField maxConnField = new TextField("0");
        maxConnField.setPromptText("Max connections (0 = unlimited)");
        StyleUtils.applyTextField(maxConnField);

        form.getChildren().addAll(
                StyleUtils.createFormRow("Name:", nameField),
                StyleUtils.createFormRow("Private IP:", privateIpField),
                StyleUtils.createFormRow("Public IP:", publicIpField),
                StyleUtils.createFormRow("HELO Name:", heloField),
                StyleUtils.createFormRow("Max Rate:", maxRateField),
                StyleUtils.createFormRow("Max Connections:", maxConnField)
        );

        dialog.getDialogPane().setContent(form);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        dialog.getDialogPane().setStyle("-fx-background-color: " + AppTheme.surface() + ";");

        dialog.setResultConverter(bt -> {
            if (bt == ButtonType.OK) {
                String name = nameField.getText().trim();
                String privateIp = privateIpField.getText().trim();
                if (name.isEmpty() || privateIp.isEmpty()) {
                    ToastNotification.warning("Name and Private IP are required");
                    return null;
                }
                VmtaConfig vmta = new VmtaConfig();
                vmta.setName(name);
                vmta.setSmtpSourceHost(privateIp);
                vmta.setPublicIp(publicIpField.getText().trim().isEmpty() ? null : publicIpField.getText().trim());
                vmta.setHeloName(heloField.getText().trim().isEmpty() ? null : heloField.getText().trim());
                vmta.setMaxMsgRate(parseIntSafe(maxRateField.getText()));
                vmta.setMaxConnections(parseIntSafe(maxConnField.getText()));
                return vmta;
            }
            return null;
        });

        Optional<VmtaConfig> result = dialog.showAndWait();
        result.ifPresent(vmta -> {
            vmtaList.add(vmta);
            currentModel.getVmtas().add(vmta);
            updateMetricCards();
            refreshConfigPreview();
            ToastNotification.success("Added VMTA " + vmta.getName());
        });
    }

    private void showEditVmtaDialog() {
        VmtaConfig selected = vmtaTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            ToastNotification.warning("Select a VMTA to edit");
            return;
        }

        Dialog<VmtaConfig> dialog = new Dialog<>();
        dialog.setTitle("Edit VMTA");
        dialog.initModality(javafx.stage.Modality.APPLICATION_MODAL);

        VBox form = new VBox(AppTheme.SPACING_MD);
        form.setPadding(new Insets(AppTheme.SPACING_XL));
        form.setMinWidth(450);

        TextField nameField = new TextField(selected.getName());
        StyleUtils.applyTextField(nameField);

        TextField privateIpField = new TextField(selected.getSmtpSourceHost());
        StyleUtils.applyTextField(privateIpField);

        TextField publicIpField = new TextField(selected.getPublicIp() != null ? selected.getPublicIp() : "");
        StyleUtils.applyTextField(publicIpField);

        TextField heloField = new TextField(selected.getHeloName() != null ? selected.getHeloName() : "");
        StyleUtils.applyTextField(heloField);

        TextField maxRateField = new TextField(String.valueOf(selected.getMaxMsgRate()));
        StyleUtils.applyTextField(maxRateField);

        TextField maxConnField = new TextField(String.valueOf(selected.getMaxConnections()));
        StyleUtils.applyTextField(maxConnField);

        form.getChildren().addAll(
                StyleUtils.createFormRow("Name:", nameField),
                StyleUtils.createFormRow("Private IP:", privateIpField),
                StyleUtils.createFormRow("Public IP:", publicIpField),
                StyleUtils.createFormRow("HELO Name:", heloField),
                StyleUtils.createFormRow("Max Rate:", maxRateField),
                StyleUtils.createFormRow("Max Connections:", maxConnField)
        );

        dialog.getDialogPane().setContent(form);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        dialog.getDialogPane().setStyle("-fx-background-color: " + AppTheme.surface() + ";");

        dialog.setResultConverter(bt -> {
            if (bt == ButtonType.OK) {
                String name = nameField.getText().trim();
                String privateIp = privateIpField.getText().trim();
                if (name.isEmpty() || privateIp.isEmpty()) {
                    ToastNotification.warning("Name and Private IP are required");
                    return null;
                }
                selected.setName(name);
                selected.setSmtpSourceHost(privateIp);
                selected.setPublicIp(publicIpField.getText().trim().isEmpty() ? null : publicIpField.getText().trim());
                selected.setHeloName(heloField.getText().trim().isEmpty() ? null : heloField.getText().trim());
                selected.setMaxMsgRate(parseIntSafe(maxRateField.getText()));
                selected.setMaxConnections(parseIntSafe(maxConnField.getText()));
                return selected;
            }
            return null;
        });

        Optional<VmtaConfig> result = dialog.showAndWait();
        result.ifPresent(vmta -> {
            vmtaTable.refresh();
            refreshConfigPreview();
            ToastNotification.success("Updated VMTA " + vmta.getName());
        });
    }

    private void removeSelectedVmta() {
        VmtaConfig selected = vmtaTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            ToastNotification.warning("Select a VMTA to remove");
            return;
        }
        boolean confirmed = DialogUtils.showDangerConfirmation(
                "Remove VMTA", "Remove VMTA: " + selected.getName() + "?",
                "This VMTA will be removed from the configuration.", "Remove");
        if (confirmed) {
            String removedName = selected.getName();
            vmtaList.remove(selected);
            currentModel.getVmtas().remove(selected);
            updateMetricCards();
            refreshConfigPreview();
            ToastNotification.success("Removed VMTA " + removedName);
        }
    }

    // ==================== Pool CRUD ====================

    private void showAddPoolDialog() {
        Dialog<PoolConfig> dialog = new Dialog<>();
        dialog.setTitle("Add Pool");
        dialog.initModality(javafx.stage.Modality.APPLICATION_MODAL);

        VBox form = new VBox(AppTheme.SPACING_MD);
        form.setPadding(new Insets(AppTheme.SPACING_XL));
        form.setMinWidth(500);

        TextField nameField = new TextField();
        nameField.setPromptText("e.g., pool-main");
        StyleUtils.applyTextField(nameField);

        // Multi-select list of available VMTAs
        ListView<String> vmtaListView = new ListView<>();
        vmtaListView.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        vmtaListView.setPrefHeight(150);
        for (VmtaConfig vmta : vmtaList) {
            vmtaListView.getItems().add(vmta.getName());
        }

        TextField maxRateField = new TextField("0");
        StyleUtils.applyTextField(maxRateField);

        TextField poolLimitField = new TextField("0");
        StyleUtils.applyTextField(poolLimitField);

        Label vmtaLabel = StyleUtils.createLabel("VMTAs:", LabelType.LABEL);
        vmtaLabel.setMinWidth(120);
        vmtaLabel.setPrefWidth(140);

        form.getChildren().addAll(
                StyleUtils.createFormRow("Name:", nameField),
                new HBox(AppTheme.SPACING_MD, vmtaLabel, vmtaListView),
                StyleUtils.createFormRow("Max Rate:", maxRateField),
                StyleUtils.createFormRow("Pool Limit:", poolLimitField)
        );

        dialog.getDialogPane().setContent(form);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        dialog.getDialogPane().setStyle("-fx-background-color: " + AppTheme.surface() + ";");

        dialog.setResultConverter(bt -> {
            if (bt == ButtonType.OK) {
                String name = nameField.getText().trim();
                if (name.isEmpty()) {
                    ToastNotification.warning("Pool name is required");
                    return null;
                }
                PoolConfig pool = new PoolConfig();
                pool.setName(name);
                pool.setVmtaNames(new ArrayList<>(vmtaListView.getSelectionModel().getSelectedItems()));
                pool.setMaxMsgRate(parseIntSafe(maxRateField.getText()));
                pool.setPoolLimit(parseIntSafe(poolLimitField.getText()));
                return pool;
            }
            return null;
        });

        Optional<PoolConfig> result = dialog.showAndWait();
        result.ifPresent(pool -> {
            poolList.add(pool);
            currentModel.getPools().add(pool);
            updateMetricCards();
            refreshConfigPreview();
            ToastNotification.success("Added pool " + pool.getName());
        });
    }

    private void showEditPoolDialog() {
        PoolConfig selected = poolTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            ToastNotification.warning("Select a pool to edit");
            return;
        }

        Dialog<PoolConfig> dialog = new Dialog<>();
        dialog.setTitle("Edit Pool");
        dialog.initModality(javafx.stage.Modality.APPLICATION_MODAL);

        VBox form = new VBox(AppTheme.SPACING_MD);
        form.setPadding(new Insets(AppTheme.SPACING_XL));
        form.setMinWidth(500);

        TextField nameField = new TextField(selected.getName());
        StyleUtils.applyTextField(nameField);

        ListView<String> vmtaListView = new ListView<>();
        vmtaListView.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        vmtaListView.setPrefHeight(150);
        for (VmtaConfig vmta : vmtaList) {
            vmtaListView.getItems().add(vmta.getName());
        }
        // Pre-select existing VMTAs
        for (String vmtaName : selected.getVmtaNames()) {
            int idx = vmtaListView.getItems().indexOf(vmtaName);
            if (idx >= 0) {
                vmtaListView.getSelectionModel().select(idx);
            }
        }

        TextField maxRateField = new TextField(String.valueOf(selected.getMaxMsgRate()));
        StyleUtils.applyTextField(maxRateField);

        TextField poolLimitField = new TextField(String.valueOf(selected.getPoolLimit()));
        StyleUtils.applyTextField(poolLimitField);

        Label vmtaLabel = StyleUtils.createLabel("VMTAs:", LabelType.LABEL);
        vmtaLabel.setMinWidth(120);
        vmtaLabel.setPrefWidth(140);

        form.getChildren().addAll(
                StyleUtils.createFormRow("Name:", nameField),
                new HBox(AppTheme.SPACING_MD, vmtaLabel, vmtaListView),
                StyleUtils.createFormRow("Max Rate:", maxRateField),
                StyleUtils.createFormRow("Pool Limit:", poolLimitField)
        );

        dialog.getDialogPane().setContent(form);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        dialog.getDialogPane().setStyle("-fx-background-color: " + AppTheme.surface() + ";");

        dialog.setResultConverter(bt -> {
            if (bt == ButtonType.OK) {
                selected.setName(nameField.getText().trim());
                selected.setVmtaNames(new ArrayList<>(vmtaListView.getSelectionModel().getSelectedItems()));
                selected.setMaxMsgRate(parseIntSafe(maxRateField.getText()));
                selected.setPoolLimit(parseIntSafe(poolLimitField.getText()));
                return selected;
            }
            return null;
        });

        Optional<PoolConfig> result = dialog.showAndWait();
        result.ifPresent(pool -> {
            poolTable.refresh();
            refreshConfigPreview();
            ToastNotification.success("Updated pool " + pool.getName());
        });
    }

    private void removeSelectedPool() {
        PoolConfig selected = poolTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            ToastNotification.warning("Select a pool to remove");
            return;
        }
        boolean confirmed = DialogUtils.showDangerConfirmation(
                "Remove Pool", "Remove pool: " + selected.getName() + "?",
                "This pool will be removed from the configuration.", "Remove");
        if (confirmed) {
            String removedName = selected.getName();
            poolList.remove(selected);
            currentModel.getPools().remove(selected);
            updateMetricCards();
            refreshConfigPreview();
            ToastNotification.success("Removed pool " + removedName);
        }
    }

    // ==================== Domain CRUD ====================

    private void showAddDomainDialog() {
        Dialog<DomainConfig> dialog = new Dialog<>();
        dialog.setTitle("Add Domain");
        dialog.initModality(javafx.stage.Modality.APPLICATION_MODAL);

        VBox form = new VBox(AppTheme.SPACING_MD);
        form.setPadding(new Insets(AppTheme.SPACING_XL));
        form.setMinWidth(500);

        TextField domainField = new TextField();
        domainField.setPromptText("e.g., gmail.com or * for wildcard");
        StyleUtils.applyTextField(domainField);

        TextField maxSmtpOutField = new TextField("0");
        StyleUtils.applyTextField(maxSmtpOutField);

        TextField maxRateField = new TextField("0");
        StyleUtils.applyTextField(maxRateField);

        TextField maxConnField = new TextField("0");
        StyleUtils.applyTextField(maxConnField);

        TextField retryAfterField = new TextField();
        retryAfterField.setPromptText("e.g., 10m, 30m, 1h, 4h");
        StyleUtils.applyTextField(retryAfterField);

        TextField maxRetryTimeField = new TextField();
        maxRetryTimeField.setPromptText("e.g., 4d 12h");
        StyleUtils.applyTextField(maxRetryTimeField);

        TextField bounceAfterField = new TextField();
        bounceAfterField.setPromptText("e.g., 4d 12h");
        StyleUtils.applyTextField(bounceAfterField);

        form.getChildren().addAll(
                StyleUtils.createFormRow("Domain:", domainField),
                StyleUtils.createFormRow("Max SMTP Out:", maxSmtpOutField),
                StyleUtils.createFormRow("Max Rate:", maxRateField),
                StyleUtils.createFormRow("Max Connections:", maxConnField),
                StyleUtils.createFormRow("Retry After:", retryAfterField),
                StyleUtils.createFormRow("Max Retry Time:", maxRetryTimeField),
                StyleUtils.createFormRow("Bounce After:", bounceAfterField)
        );

        dialog.getDialogPane().setContent(form);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        dialog.getDialogPane().setStyle("-fx-background-color: " + AppTheme.surface() + ";");

        dialog.setResultConverter(bt -> {
            if (bt == ButtonType.OK) {
                String domain = domainField.getText().trim();
                if (domain.isEmpty()) {
                    ToastNotification.warning("Domain name is required");
                    return null;
                }
                DomainConfig dc = new DomainConfig();
                dc.setName(domain);
                dc.setMaxSmtpOut(parseIntSafe(maxSmtpOutField.getText()));
                dc.setMaxMsgRate(parseIntSafe(maxRateField.getText()));
                dc.setMaxConnections(parseIntSafe(maxConnField.getText()));
                dc.setRetryAfter(retryAfterField.getText().trim().isEmpty() ? null : retryAfterField.getText().trim());
                dc.setMaxRetryTime(maxRetryTimeField.getText().trim().isEmpty() ? null : maxRetryTimeField.getText().trim());
                dc.setBounceAfter(bounceAfterField.getText().trim().isEmpty() ? null : bounceAfterField.getText().trim());
                return dc;
            }
            return null;
        });

        Optional<DomainConfig> result = dialog.showAndWait();
        result.ifPresent(dc -> {
            domainList.add(dc);
            currentModel.getDomains().add(dc);
            updateMetricCards();
            refreshConfigPreview();
            syncPresetToggles();
            ToastNotification.success("Added domain " + dc.getName());
        });
    }

    private void showEditDomainDialog() {
        DomainConfig selected = domainTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            ToastNotification.warning("Select a domain to edit");
            return;
        }

        Dialog<DomainConfig> dialog = new Dialog<>();
        dialog.setTitle("Edit Domain");
        dialog.initModality(javafx.stage.Modality.APPLICATION_MODAL);

        VBox form = new VBox(AppTheme.SPACING_MD);
        form.setPadding(new Insets(AppTheme.SPACING_XL));
        form.setMinWidth(500);

        TextField domainField = new TextField(selected.getName());
        StyleUtils.applyTextField(domainField);

        TextField maxSmtpOutField = new TextField(String.valueOf(selected.getMaxSmtpOut()));
        StyleUtils.applyTextField(maxSmtpOutField);

        TextField maxRateField = new TextField(String.valueOf(selected.getMaxMsgRate()));
        StyleUtils.applyTextField(maxRateField);

        TextField maxConnField = new TextField(String.valueOf(selected.getMaxConnections()));
        StyleUtils.applyTextField(maxConnField);

        TextField retryAfterField = new TextField(selected.getRetryAfter() != null ? selected.getRetryAfter() : "");
        StyleUtils.applyTextField(retryAfterField);

        TextField maxRetryTimeField = new TextField(selected.getMaxRetryTime() != null ? selected.getMaxRetryTime() : "");
        StyleUtils.applyTextField(maxRetryTimeField);

        TextField bounceAfterField = new TextField(selected.getBounceAfter() != null ? selected.getBounceAfter() : "");
        StyleUtils.applyTextField(bounceAfterField);

        form.getChildren().addAll(
                StyleUtils.createFormRow("Domain:", domainField),
                StyleUtils.createFormRow("Max SMTP Out:", maxSmtpOutField),
                StyleUtils.createFormRow("Max Rate:", maxRateField),
                StyleUtils.createFormRow("Max Connections:", maxConnField),
                StyleUtils.createFormRow("Retry After:", retryAfterField),
                StyleUtils.createFormRow("Max Retry Time:", maxRetryTimeField),
                StyleUtils.createFormRow("Bounce After:", bounceAfterField)
        );

        dialog.getDialogPane().setContent(form);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        dialog.getDialogPane().setStyle("-fx-background-color: " + AppTheme.surface() + ";");

        dialog.setResultConverter(bt -> {
            if (bt == ButtonType.OK) {
                selected.setName(domainField.getText().trim());
                selected.setMaxSmtpOut(parseIntSafe(maxSmtpOutField.getText()));
                selected.setMaxMsgRate(parseIntSafe(maxRateField.getText()));
                selected.setMaxConnections(parseIntSafe(maxConnField.getText()));
                selected.setRetryAfter(retryAfterField.getText().trim().isEmpty() ? null : retryAfterField.getText().trim());
                selected.setMaxRetryTime(maxRetryTimeField.getText().trim().isEmpty() ? null : maxRetryTimeField.getText().trim());
                selected.setBounceAfter(bounceAfterField.getText().trim().isEmpty() ? null : bounceAfterField.getText().trim());
                return selected;
            }
            return null;
        });

        Optional<DomainConfig> result = dialog.showAndWait();
        result.ifPresent(dc -> {
            domainTable.refresh();
            refreshConfigPreview();
            syncPresetToggles();
            ToastNotification.success("Updated domain " + dc.getName());
        });
    }

    private void removeSelectedDomain() {
        DomainConfig selected = domainTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            ToastNotification.warning("Select a domain to remove");
            return;
        }
        boolean confirmed = DialogUtils.showDangerConfirmation(
                "Remove Domain", "Remove domain: " + selected.getName() + "?",
                "This domain rule will be removed from the configuration.", "Remove");
        if (confirmed) {
            String removedName = selected.getName();
            domainList.remove(selected);
            currentModel.getDomains().remove(selected);
            updateMetricCards();
            refreshConfigPreview();
            syncPresetToggles();
            ToastNotification.success("Removed domain " + removedName);
        }
    }

    // ==================== Toolbar Actions ====================

    private void onGenerateConfig() {
        syncModelFromTabs();

        // Auto-detect version display when server is selected
        String versionInfo = "";
        if (selectedCredentials != null && currentModel.getPmtaVersion() != null) {
            versionInfo = " (PMTA " + currentModel.getPmtaVersion() + ")";
        }

        refreshConfigPreview();
        updateMetricCards();
        previewPane.setExpanded(true);

        ToastNotification.success("Config generated" + versionInfo + " (" + vmtaList.size() + " VMTAs, " +
                poolList.size() + " pools, " + domainList.size() + " domains)");
    }

    private void onDeploy() {
        if (selectedCredentials == null) {
            ToastNotification.warning("Select a server first");
            return;
        }

        boolean confirmed = DialogUtils.showDangerConfirmation(
                "Deploy Configuration",
                "Deploy config to " + selectedServerLabel + "?",
                "This will overwrite the current PMTA configuration on the server. " +
                        "A backup will be created automatically before deployment.",
                "Deploy Now");

        if (!confirmed) return;

        syncModelFromTabs();

        String serverLabel = selectedServerLabel;
        Credentials.SshCredentials creds = selectedCredentials;

        operationManager.submit(
                "Deploying PMTA config to " + serverLabel,
                OperationType.OTHER,
                () -> {
                    Operation op = findLatestOperation("Deploying PMTA config to " + serverLabel);

                    try {
                        // Phase 1: Backing up
                        if (op != null) {
                            op.setCurrentPhase("Backing up");
                            op.setItemProgress(0, 4);
                            op.logPhase("Phase 1/4: Creating backup of current config...");
                        }

                        // Phase 2: Writing config
                        if (op != null) {
                            op.setCurrentPhase("Writing config");
                            op.setItemProgress(1, 4);
                            op.logPhase("Phase 2/4: Writing new configuration...");
                        }

                        PmtaConfigManager.DeployResult result = configManager.deploy(creds, currentModel, null);

                        // Phase 3: Validating
                        if (op != null) {
                            op.setCurrentPhase("Validating");
                            op.setItemProgress(2, 4);
                            op.logPhase("Phase 3/4: Validating deployed config...");
                        }

                        // Phase 4: Reloading PMTA
                        if (op != null) {
                            op.setCurrentPhase("Reloading PMTA");
                            op.setItemProgress(3, 4);
                            op.logPhase("Phase 4/4: Reloading PMTA service...");
                        }

                        if (result.success) {
                            if (op != null) {
                                op.setItemProgress(4, 4);
                                op.logSuccess("Deployment completed successfully");
                                if (result.backupPath != null) {
                                    op.logInfo("Backup saved to: " + result.backupPath);
                                }
                                if (!result.warnings.isEmpty()) {
                                    result.warnings.forEach(op::logWarn);
                                }
                            }

                            Platform.runLater(() -> {
                                ToastNotification.success("Config deployed successfully to " + serverLabel);

                                // Show deployment result details
                                StringBuilder details = new StringBuilder();
                                details.append("Deployment completed successfully.\n\n");
                                if (result.backupPath != null) {
                                    details.append("Backup: ").append(result.backupPath).append("\n");
                                }
                                if (!result.warnings.isEmpty()) {
                                    details.append("\nWarnings:\n");
                                    result.warnings.forEach(w -> details.append("  - ").append(w).append("\n"));
                                }
                                DialogUtils.showSuccess("Deployment Result",
                                        "Config deployed to " + serverLabel, details.toString());
                            });

                            return OperationResult.success("Deployed to " + serverLabel);
                        } else {
                            String errors = String.join("; ", result.errors);
                            if (op != null) {
                                op.logError("Deployment failed: " + errors);
                                result.errors.forEach(op::addError);
                                result.warnings.forEach(op::logWarn);
                            }

                            Platform.runLater(() -> {
                                ToastNotification.error("Deployment failed: " + errors);

                                StringBuilder details = new StringBuilder();
                                details.append("Deployment failed.\n\nErrors:\n");
                                result.errors.forEach(err -> details.append("  - ").append(err).append("\n"));
                                if (!result.warnings.isEmpty()) {
                                    details.append("\nWarnings:\n");
                                    result.warnings.forEach(w -> details.append("  - ").append(w).append("\n"));
                                }
                                DialogUtils.showWarning("Deployment Failed",
                                        "Deployment to " + serverLabel + " failed", details.toString());
                            });

                            return OperationResult.failure("Deployment failed: " + errors, result.errors);
                        }
                    } catch (Exception ex) {
                        log.error("Deployment error for {}", serverLabel, ex);
                        if (op != null) {
                            op.logError("Deployment error: " + ex.getMessage());
                            op.addError(ex.getMessage());
                        }

                        Platform.runLater(() ->
                                ToastNotification.error("Deployment error: " + ex.getMessage()));

                        return OperationResult.failure("Deployment error: " + ex.getMessage());
                    }
                }
        );
    }

    private void onBackup() {
        if (selectedCredentials == null) {
            ToastNotification.warning("Select a server first");
            return;
        }

        String serverLabel = selectedServerLabel;
        Credentials.SshCredentials creds = selectedCredentials;

        operationManager.submit(
                "Creating PMTA backup on " + serverLabel,
                OperationType.OTHER,
                () -> {
                    Operation op = findLatestOperation("Creating PMTA backup on " + serverLabel);

                    try {
                        if (op != null) op.logInfo("Creating backup of /etc/pmta/config...");

                        String backupPath = configManager.createBackup(creds, "/etc/pmta/config");

                        if (backupPath != null) {
                            if (op != null) op.logSuccess("Backup created: " + backupPath);

                            Platform.runLater(() -> {
                                ToastNotification.success("Backup created: " + backupPath);
                                DialogUtils.showSuccess("Backup Complete",
                                        "Backup created successfully",
                                        "Backup saved to:\n" + backupPath);
                            });

                            return OperationResult.success("Backup created: " + backupPath);
                        } else {
                            if (op != null) op.logWarn("No config found to backup on server");

                            Platform.runLater(() ->
                                    ToastNotification.warning("No config found to backup on server"));

                            return OperationResult.failure("No config found to backup");
                        }
                    } catch (Exception ex) {
                        log.error("Backup failed for {}", serverLabel, ex);
                        if (op != null) {
                            op.logError("Backup failed: " + ex.getMessage());
                            op.addError(ex.getMessage());
                        }

                        Platform.runLater(() ->
                                ToastNotification.error("Backup failed: " + ex.getMessage()));

                        return OperationResult.failure("Backup failed: " + ex.getMessage());
                    }
                }
        );
    }

    private void onValidate() {
        if (selectedCredentials == null) {
            ToastNotification.warning("Select a server first");
            return;
        }

        String serverLabel = selectedServerLabel;
        Credentials.SshCredentials creds = selectedCredentials;

        operationManager.submit(
                "Validating PMTA config on " + serverLabel,
                OperationType.OTHER,
                () -> {
                    Operation op = findLatestOperation("Validating PMTA config on " + serverLabel);

                    try {
                        if (op != null) op.logInfo("Running config validation on /etc/pmta/config...");

                        String result = configManager.validateConfig(creds, "/etc/pmta/config");

                        if (result == null) {
                            if (op != null) op.logWarn("Syntax validation not available for this PMTA version");

                            Platform.runLater(() -> {
                                ToastNotification.info("Syntax validation is not available for this PMTA version");
                                DialogUtils.showInfo("Validation", "Config Validation",
                                        "Syntax validation is not available for this PMTA version.");
                            });

                            return OperationResult.success("Validation not available");

                        } else if (result.toLowerCase().contains("error")) {
                            if (op != null) {
                                op.logError("Validation found issues");
                                op.logInfo("Output: " + result);
                            }

                            Platform.runLater(() -> {
                                ToastNotification.warning("Config validation found issues");

                                // Show validation output in scrollable dialog
                                Dialog<Void> validationDialog = new Dialog<>();
                                validationDialog.setTitle("Validation Result - FAILED");
                                validationDialog.initModality(javafx.stage.Modality.APPLICATION_MODAL);

                                VBox content = new VBox(AppTheme.SPACING_MD);
                                content.setPadding(new Insets(AppTheme.SPACING_LG));
                                content.setMinWidth(600);
                                content.setMinHeight(400);

                                Label statusLabel = new Label("VALIDATION FAILED");
                                statusLabel.setStyle(String.format(
                                        "-fx-font-size: %.0fpx; -fx-font-weight: %s; -fx-text-fill: %s;",
                                        AppTheme.FONT_LG, AppTheme.FONT_WEIGHT_BOLD, AppTheme.DANGER));

                                TextArea outputArea = new TextArea(result);
                                outputArea.setEditable(false);
                                outputArea.setWrapText(true);
                                outputArea.setStyle("-fx-font-family: 'Consolas', 'SF Mono', 'DejaVu Sans Mono', 'Liberation Mono', monospace, monospace; " +
                                        "-fx-font-size: 12px; -fx-control-inner-background: " + AppTheme.bgSecondary() + ";");
                                VBox.setVgrow(outputArea, Priority.ALWAYS);

                                content.getChildren().addAll(statusLabel, outputArea);
                                validationDialog.getDialogPane().setContent(content);
                                validationDialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
                                validationDialog.getDialogPane().setStyle("-fx-background-color: " + AppTheme.surface() + ";");
                                validationDialog.showAndWait();
                            });

                            return OperationResult.failure("Validation failed: " + result);

                        } else {
                            if (op != null) {
                                op.logSuccess("Config is valid");
                                op.logInfo("Output: " + result);
                            }

                            Platform.runLater(() -> {
                                ToastNotification.success("Config validation passed");

                                Dialog<Void> validationDialog = new Dialog<>();
                                validationDialog.setTitle("Validation Result - PASSED");
                                validationDialog.initModality(javafx.stage.Modality.APPLICATION_MODAL);

                                VBox content = new VBox(AppTheme.SPACING_MD);
                                content.setPadding(new Insets(AppTheme.SPACING_LG));
                                content.setMinWidth(600);
                                content.setMinHeight(400);

                                Label statusLabel = new Label("VALIDATION PASSED");
                                statusLabel.setStyle(String.format(
                                        "-fx-font-size: %.0fpx; -fx-font-weight: %s; -fx-text-fill: %s;",
                                        AppTheme.FONT_LG, AppTheme.FONT_WEIGHT_BOLD, AppTheme.SUCCESS));

                                TextArea outputArea = new TextArea(result);
                                outputArea.setEditable(false);
                                outputArea.setWrapText(true);
                                outputArea.setStyle("-fx-font-family: 'Consolas', 'SF Mono', 'DejaVu Sans Mono', 'Liberation Mono', monospace, monospace; " +
                                        "-fx-font-size: 12px; -fx-control-inner-background: " + AppTheme.bgSecondary() + ";");
                                VBox.setVgrow(outputArea, Priority.ALWAYS);

                                content.getChildren().addAll(statusLabel, outputArea);
                                validationDialog.getDialogPane().setContent(content);
                                validationDialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
                                validationDialog.getDialogPane().setStyle("-fx-background-color: " + AppTheme.surface() + ";");
                                validationDialog.showAndWait();
                            });

                            return OperationResult.success("Config is valid");
                        }
                    } catch (Exception ex) {
                        log.error("Validation failed for {}", serverLabel, ex);
                        if (op != null) {
                            op.logError("Validation failed: " + ex.getMessage());
                            op.addError(ex.getMessage());
                        }

                        Platform.runLater(() ->
                                ToastNotification.error("Validation failed: " + ex.getMessage()));

                        return OperationResult.failure("Validation failed: " + ex.getMessage());
                    }
                }
        );
    }

    private void onDiff() {
        if (selectedCredentials == null) {
            ToastNotification.warning("Select a server first");
            return;
        }

        syncModelFromTabs();

        String serverLabel = selectedServerLabel;
        Credentials.SshCredentials creds = selectedCredentials;

        operationManager.submit(
                "Comparing config with " + serverLabel,
                OperationType.OTHER,
                () -> {
                    Operation op = findLatestOperation("Comparing config with " + serverLabel);

                    try {
                        if (op != null) op.logInfo("Reading current config from server...");

                        PmtaConfigManager.DiffResult result = configManager.diff(creds, currentModel);

                        if (!result.success) {
                            if (op != null) op.logError("Failed to read current config from server for diff");

                            Platform.runLater(() ->
                                    ToastNotification.error("Failed to read current config from server for diff"));

                            return OperationResult.failure("Failed to read server config for diff");
                        }

                        if (!result.hasChanges()) {
                            if (op != null) op.logSuccess("No changes detected - configs match");

                            Platform.runLater(() -> {
                                ToastNotification.info("No changes detected");
                                DialogUtils.showInfo("Config Diff", "No Changes",
                                        "The proposed configuration matches the server's current configuration.");
                            });

                            return OperationResult.success("No changes detected");
                        }

                        if (op != null) {
                            op.logInfo("Changes found: +" + result.linesAdded + " lines added, -" +
                                    result.linesRemoved + " lines removed");
                            op.logSuccess("Diff completed");
                        }

                        Platform.runLater(() -> {
                            ToastNotification.info("Diff: +" + result.linesAdded + " added, -" +
                                    result.linesRemoved + " removed");

                            // Show side-by-side diff in a dialog
                            Dialog<Void> diffDialog = new Dialog<>();
                            diffDialog.setTitle("Config Diff - " + serverLabel);
                            diffDialog.initModality(javafx.stage.Modality.APPLICATION_MODAL);

                            VBox diffContent = new VBox(AppTheme.SPACING_MD);
                            diffContent.setPadding(new Insets(AppTheme.SPACING_LG));
                            diffContent.setMinWidth(900);
                            diffContent.setMinHeight(600);

                            Label summary = new Label(String.format(
                                    "Changes: +%d lines added, -%d lines removed",
                                    result.linesAdded, result.linesRemoved));
                            summary.setStyle(String.format("-fx-font-size: %.0fpx; -fx-font-weight: %s; -fx-text-fill: %s;",
                                    AppTheme.FONT_MD, AppTheme.FONT_WEIGHT_SEMIBOLD, AppTheme.textPrimary()));

                            // Side-by-side layout
                            HBox sideBySide = new HBox(AppTheme.SPACING_MD);
                            HBox.setHgrow(sideBySide, Priority.ALWAYS);
                            VBox.setVgrow(sideBySide, Priority.ALWAYS);

                            // Server (current) side
                            VBox serverSide = new VBox(AppTheme.SPACING_XS);
                            Label serverHeader = new Label("Server (Current)");
                            serverHeader.setStyle(String.format("-fx-font-size: %.0fpx; -fx-font-weight: %s; -fx-text-fill: %s;",
                                    AppTheme.FONT_SM, AppTheme.FONT_WEIGHT_SEMIBOLD, AppTheme.textSecondary()));
                            TextArea serverArea = new TextArea(result.currentConfig != null ? result.currentConfig : "");
                            serverArea.setEditable(false);
                            serverArea.setWrapText(false);
                            serverArea.setStyle("-fx-font-family: 'Consolas', 'SF Mono', 'DejaVu Sans Mono', 'Liberation Mono', monospace, monospace; " +
                                    "-fx-font-size: 12px; -fx-control-inner-background: " + AppTheme.bgSecondary() + ";");
                            VBox.setVgrow(serverArea, Priority.ALWAYS);
                            HBox.setHgrow(serverSide, Priority.ALWAYS);
                            serverSide.getChildren().addAll(serverHeader, serverArea);

                            // Local (proposed) side
                            VBox localSide = new VBox(AppTheme.SPACING_XS);
                            Label localHeader = new Label("Local (Proposed)");
                            localHeader.setStyle(String.format("-fx-font-size: %.0fpx; -fx-font-weight: %s; -fx-text-fill: %s;",
                                    AppTheme.FONT_SM, AppTheme.FONT_WEIGHT_SEMIBOLD, AppTheme.textSecondary()));
                            TextArea localArea = new TextArea(result.proposedConfig != null ? result.proposedConfig : "");
                            localArea.setEditable(false);
                            localArea.setWrapText(false);
                            localArea.setStyle("-fx-font-family: 'Consolas', 'SF Mono', 'DejaVu Sans Mono', 'Liberation Mono', monospace, monospace; " +
                                    "-fx-font-size: 12px; -fx-control-inner-background: " + AppTheme.bgSecondary() + ";");
                            VBox.setVgrow(localArea, Priority.ALWAYS);
                            HBox.setHgrow(localSide, Priority.ALWAYS);
                            localSide.getChildren().addAll(localHeader, localArea);

                            sideBySide.getChildren().addAll(serverSide, localSide);

                            // Unified diff area below
                            TitledPane unifiedDiff = new TitledPane();
                            unifiedDiff.setText("Unified Diff");
                            unifiedDiff.setExpanded(false);
                            TextArea diffArea = new TextArea(result.diff);
                            diffArea.setEditable(false);
                            diffArea.setWrapText(false);
                            diffArea.setPrefHeight(200);
                            diffArea.setStyle("-fx-font-family: 'Consolas', 'SF Mono', 'DejaVu Sans Mono', 'Liberation Mono', monospace, monospace; " +
                                    "-fx-font-size: 12px; -fx-control-inner-background: " + AppTheme.bgSecondary() + ";");
                            unifiedDiff.setContent(diffArea);

                            diffContent.getChildren().addAll(summary, sideBySide, unifiedDiff);

                            diffDialog.getDialogPane().setContent(diffContent);
                            diffDialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
                            diffDialog.getDialogPane().setStyle("-fx-background-color: " + AppTheme.surface() + ";");
                            diffDialog.showAndWait();
                        });

                        return OperationResult.success("Diff complete: +" + result.linesAdded +
                                " added, -" + result.linesRemoved + " removed");

                    } catch (Exception ex) {
                        log.error("Diff failed for {}", serverLabel, ex);
                        if (op != null) {
                            op.logError("Diff failed: " + ex.getMessage());
                            op.addError(ex.getMessage());
                        }

                        Platform.runLater(() ->
                                ToastNotification.error("Diff failed: " + ex.getMessage()));

                        return OperationResult.failure("Diff failed: " + ex.getMessage());
                    }
                }
        );
    }

    private void onViewRaw() {
        if (selectedCredentials == null) {
            ToastNotification.warning("Select a server first");
            return;
        }

        String serverLabel = selectedServerLabel;
        Credentials.SshCredentials creds = selectedCredentials;

        operationManager.submit(
                "Reading raw config from " + serverLabel,
                OperationType.OTHER,
                () -> {
                    Operation op = findLatestOperation("Reading raw config from " + serverLabel);

                    try {
                        if (op != null) op.logInfo("Reading /etc/pmta/config from server...");

                        SshConnectionService.CommandResult cmdResult = sshService.readFile(
                                creds, "/etc/pmta/config", true);

                        if (!cmdResult.isSuccess()) {
                            String errorMsg = cmdResult.error != null ? cmdResult.error : cmdResult.stderr;
                            if (op != null) op.logError("Failed to read config: " + errorMsg);

                            Platform.runLater(() ->
                                    ToastNotification.error("Failed to read raw config: " + errorMsg));

                            return OperationResult.failure("Failed to read config: " + errorMsg);
                        }

                        String rawConfig = cmdResult.stdout;
                        int lineCount = rawConfig != null ? rawConfig.split("\n").length : 0;

                        if (op != null) {
                            op.logInfo("Read " + lineCount + " lines from config file");
                            op.logSuccess("Raw config loaded successfully");
                        }

                        Platform.runLater(() -> {
                            ToastNotification.success("Raw config loaded (" + lineCount + " lines)");

                            Dialog<Void> rawDialog = new Dialog<>();
                            rawDialog.setTitle("Raw Config - " + serverLabel);
                            rawDialog.initModality(javafx.stage.Modality.APPLICATION_MODAL);

                            VBox rawContent = new VBox(AppTheme.SPACING_MD);
                            rawContent.setPadding(new Insets(AppTheme.SPACING_LG));
                            rawContent.setMinWidth(700);
                            rawContent.setMinHeight(500);

                            HBox headerRow = new HBox(AppTheme.SPACING_SM);
                            headerRow.setAlignment(Pos.CENTER_LEFT);

                            Label pathLabel = new Label("/etc/pmta/config");
                            pathLabel.setStyle(String.format("-fx-font-size: %.0fpx; -fx-font-weight: %s; -fx-text-fill: %s;",
                                    AppTheme.FONT_MD, AppTheme.FONT_WEIGHT_SEMIBOLD, AppTheme.textPrimary()));

                            Label lineCountLabel = new Label("(" + lineCount + " lines)");
                            lineCountLabel.setStyle(String.format("-fx-font-size: %.0fpx; -fx-text-fill: %s;",
                                    AppTheme.FONT_SM, AppTheme.textSecondary()));

                            Button copyRawBtn = new Button("Copy");
                            FontIcon copyIcon = new FontIcon(FontAwesomeSolid.COPY);
                            copyIcon.setIconSize(AppTheme.ICON_SM);
                            copyRawBtn.setGraphic(copyIcon);
                            StyleUtils.applySecondaryButton(copyRawBtn);
                            copyRawBtn.setOnAction(ev -> {
                                ClipboardContent cc = new ClipboardContent();
                                cc.putString(rawConfig);
                                Clipboard.getSystemClipboard().setContent(cc);
                                ToastNotification.success("Raw config copied to clipboard");
                            });

                            Region spacer = StyleUtils.createHSpacer();
                            headerRow.getChildren().addAll(pathLabel, lineCountLabel, spacer, copyRawBtn);

                            TextArea rawArea = new TextArea(rawConfig);
                            rawArea.setEditable(false);
                            rawArea.setWrapText(false);
                            rawArea.setStyle("-fx-font-family: 'Consolas', 'SF Mono', 'DejaVu Sans Mono', 'Liberation Mono', monospace, monospace; " +
                                    "-fx-font-size: 12px; -fx-control-inner-background: " + AppTheme.bgSecondary() + ";");
                            VBox.setVgrow(rawArea, Priority.ALWAYS);

                            rawContent.getChildren().addAll(headerRow, rawArea);

                            rawDialog.getDialogPane().setContent(rawContent);
                            rawDialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
                            rawDialog.getDialogPane().setStyle("-fx-background-color: " + AppTheme.surface() + ";");
                            rawDialog.showAndWait();
                        });

                        return OperationResult.success("Raw config loaded: " + lineCount + " lines");

                    } catch (Exception ex) {
                        log.error("Failed to read raw config from {}", serverLabel, ex);
                        if (op != null) {
                            op.logError("Failed to read raw config: " + ex.getMessage());
                            op.addError(ex.getMessage());
                        }

                        Platform.runLater(() ->
                                ToastNotification.error("Failed to read raw config: " + ex.getMessage()));

                        return OperationResult.failure("Failed to read raw config: " + ex.getMessage());
                    }
                }
        );
    }

    // ==================== Utility ====================

    /**
     * Find the latest operation with the given name from the operation manager.
     * Used to get a reference to the Operation object from inside the Callable.
     */
    private Operation findLatestOperation(String operationName) {
        List<Operation> ops = operationManager.getOperations();
        for (int i = ops.size() - 1; i >= 0; i--) {
            Operation op = ops.get(i);
            if (op.getName().equals(operationName)) {
                return op;
            }
        }
        return null;
    }

    private int parseIntSafe(String value) {
        if (value == null || value.trim().isEmpty()) return 0;
        try {
            return Integer.parseInt(value.trim().replaceAll("[^0-9]", ""));
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
