package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.model.Credentials;
import com.agency.mtacontrol.model.Server;
import com.agency.mtacontrol.model.Vault;
import com.agency.mtacontrol.security.VaultService;
import com.agency.mtacontrol.service.OperationManager;
import com.agency.mtacontrol.service.OperationManager.Operation;
import com.agency.mtacontrol.service.OperationManager.OperationResult;
import com.agency.mtacontrol.service.OperationManager.OperationType;
import com.agency.mtacontrol.service.ssh.SshConnectionService;
import com.agency.mtacontrol.service.ssh.SshCredentialResolver;
import com.agency.mtacontrol.ui.theme.AppTheme;
import com.agency.mtacontrol.ui.theme.StyleUtils;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.util.Duration;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.agency.mtacontrol.service.ThreadPoolManager;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import com.agency.mtacontrol.service.ThreadPoolManager;

/**
 * Standalone JavaFX VBox pane that shows real-time PMTA service status across all servers.
 * Connects to servers via SSH, runs commands in parallel, and shows live results
 * with operation tracking via OperationManager.
 */
public class PmtaServiceStatusPane extends VBox {

    private static final Logger log = LoggerFactory.getLogger(PmtaServiceStatusPane.class);

    private static final int AUTO_REFRESH_INTERVAL_SECONDS = 30;

    // Dependencies
    private final VaultService vaultService;
    private final List<Server> allServers;
    private final SshConnectionService sshService;

    // Data
    private final ConcurrentHashMap<String, ServerPmtaStatus> statusMap = new ConcurrentHashMap<>();
    private final ObservableList<ServerPmtaStatus> tableData = FXCollections.observableArrayList();

    // UI Components — Summary Cards
    private MetricCard totalCard;
    private MetricCard runningCard;
    private MetricCard stoppedCard;
    private MetricCard uptimeCard;

    // UI Components — Table & Details
    private TableView<ServerPmtaStatus> statusTable;
    private VBox detailsSection;
    private Label detailConfigPathLabel;
    private Label detailPidLabel;
    private Label detailMemoryLabel;
    private TextArea detailLogTailArea;

    // UI Components — Toolbar
    private Button refreshAllBtn;
    private Button restartAllBtn;
    private Button reloadAllBtn;
    private ToggleButton autoRefreshToggle;

    // Auto-refresh
    private Timeline autoRefreshTimeline;

    // Empty state placeholder
    private StackPane contentStack;

    /**
     * Constructs the PMTA Service Status pane.
     *
     * @param vaultService the vault service for credential lookup
     * @param allServers   the combined list of all servers (cloud + manual)
     */
    public PmtaServiceStatusPane(VaultService vaultService, List<Server> allServers) {
        super(AppTheme.SPACING_LG);
        this.vaultService = vaultService;
        this.allServers = allServers != null ? allServers : new ArrayList<>();
        this.sshService = new SshConnectionService();

        setPadding(new Insets(0));
        setStyle("-fx-background-color: " + AppTheme.bgPrimary() + ";");

        buildUI();

        // Cleanup auto-refresh when removed from scene
        sceneProperty().addListener((obs, oldScene, newScene) -> {
            if (newScene == null) {
                stopAutoRefresh();
            }
        });

        // Initial data load
        refreshAll();
    }

    // ==================== UI Construction ====================

    private void buildUI() {
        // Page header
        VBox header = buildPageHeader();

        // Summary cards row
        FlowPane summaryCards = buildSummaryCards();

        // Toolbar
        FlowPane toolbar = buildToolbar();

        // Content area (table or empty state)
        contentStack = new StackPane();
        VBox.setVgrow(contentStack, Priority.ALWAYS);

        // Build the table
        statusTable = buildStatusTable();
        VBox.setVgrow(statusTable, Priority.ALWAYS);

        // Details section (hidden by default)
        detailsSection = buildDetailsSection();
        detailsSection.setVisible(false);
        detailsSection.setManaged(false);

        // Add all to content stack
        VBox innerContent = new VBox(AppTheme.SPACING_MD);
        VBox.setVgrow(innerContent, Priority.ALWAYS);
        innerContent.getChildren().addAll(statusTable, detailsSection);

        contentStack.getChildren().add(innerContent);

        VBox mainContent = new VBox(AppTheme.SPACING_LG);
        mainContent.setPadding(new Insets(AppTheme.SPACING_XXL));
        mainContent.getChildren().addAll(header, summaryCards, toolbar, contentStack);

        ScrollPane scrollPane = new ScrollPane(mainContent);
        scrollPane.setFitToWidth(true);
        scrollPane.setFitToHeight(true);
        scrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scrollPane.setStyle("-fx-background-color: transparent;");
        getChildren().add(scrollPane);
        VBox.setVgrow(scrollPane, Priority.ALWAYS);
    }

    private VBox buildPageHeader() {
        VBox header = new VBox(AppTheme.SPACING_XS);
        header.setPadding(new Insets(0, 0, AppTheme.SPACING_MD, 0));

        Label titleLabel = new Label("PMTA Service Status");
        titleLabel.setStyle(String.format(
            "-fx-font-size: %.0fpx; -fx-font-weight: %s; -fx-text-fill: %s;",
            AppTheme.FONT_XXXL, AppTheme.FONT_WEIGHT_BOLD, AppTheme.textPrimary()
        ));

        FontIcon titleIcon = new FontIcon(FontAwesomeSolid.HEARTBEAT);
        titleIcon.setIconSize(AppTheme.ICON_XL);
        titleIcon.setIconColor(Color.web(AppTheme.PRIMARY));

        HBox titleRow = new HBox(AppTheme.SPACING_MD);
        titleRow.setAlignment(Pos.CENTER_LEFT);
        titleRow.getChildren().addAll(titleIcon, titleLabel);

        Label subtitleLabel = new Label("Real-time PowerMTA service health across all managed servers");
        subtitleLabel.setStyle(String.format(
            "-fx-font-size: %.0fpx; -fx-text-fill: %s;",
            AppTheme.FONT_BASE, AppTheme.textSecondary()
        ));

        header.getChildren().addAll(titleRow, subtitleLabel);
        return header;
    }

    private FlowPane buildSummaryCards() {
        FlowPane row = new FlowPane(AppTheme.SPACING_LG, AppTheme.SPACING_LG);
        row.setAlignment(Pos.CENTER_LEFT);

        totalCard = new MetricCard("Total Servers", FontAwesomeSolid.SERVER, "0", "All managed servers");
        totalCard.setStatus(MetricCard.Status.INFO);

        runningCard = new MetricCard("Running", FontAwesomeSolid.PLAY_CIRCLE, "0", "PMTA active");
        runningCard.setStatus(MetricCard.Status.NORMAL);

        stoppedCard = new MetricCard("Stopped", FontAwesomeSolid.STOP_CIRCLE, "0", "PMTA inactive");
        stoppedCard.setStatus(MetricCard.Status.CRITICAL);

        uptimeCard = new MetricCard("Avg Uptime", FontAwesomeSolid.CLOCK, "-", "Average server uptime");
        uptimeCard.setStatus(MetricCard.Status.NEUTRAL);

        for (MetricCard card : new MetricCard[]{totalCard, runningCard, stoppedCard, uptimeCard}) {
            card.setMinWidth(200);
            card.setPrefWidth(250);
            card.setMaxWidth(350);
        }

        row.getChildren().addAll(totalCard, runningCard, stoppedCard, uptimeCard);
        return row;
    }

    private FlowPane buildToolbar() {
        FlowPane toolbar = new FlowPane(AppTheme.SPACING_MD, AppTheme.SPACING_SM);
        toolbar.setAlignment(Pos.CENTER_LEFT);
        toolbar.setPadding(new Insets(AppTheme.SPACING_MD, 0, AppTheme.SPACING_SM, 0));

        // Refresh All
        refreshAllBtn = new Button("Refresh All");
        FontIcon refreshIcon = new FontIcon(FontAwesomeSolid.SYNC_ALT);
        refreshIcon.setIconSize(14);
        refreshIcon.setIconColor(Color.WHITE);
        refreshAllBtn.setGraphic(refreshIcon);
        StyleUtils.applyPrimaryButton(refreshAllBtn);
        refreshAllBtn.setOnAction(e -> refreshAll());

        // Restart All PMTA
        restartAllBtn = new Button("Restart All PMTA");
        FontIcon restartIcon = new FontIcon(FontAwesomeSolid.REDO);
        restartIcon.setIconSize(14);
        restartIcon.setIconColor(Color.WHITE);
        restartAllBtn.setGraphic(restartIcon);
        StyleUtils.applyDangerButton(restartAllBtn);
        restartAllBtn.setOnAction(e -> restartAllPmta());

        // Reload All Configs
        reloadAllBtn = new Button("Reload All Configs");
        FontIcon reloadIcon = new FontIcon(FontAwesomeSolid.FILE_ALT);
        reloadIcon.setIconSize(14);
        reloadIcon.setIconColor(Color.web(AppTheme.textPrimary()));
        reloadAllBtn.setGraphic(reloadIcon);
        StyleUtils.applySecondaryButton(reloadAllBtn);
        reloadAllBtn.setOnAction(e -> reloadAllConfigs());

        // Auto-refresh toggle
        autoRefreshToggle = new ToggleButton("Auto-refresh 30s");
        FontIcon timerIcon = new FontIcon(FontAwesomeSolid.STOPWATCH);
        timerIcon.setIconSize(14);
        autoRefreshToggle.setGraphic(timerIcon);
        autoRefreshToggle.setStyle(
            "-fx-font-size: 13px; -fx-padding: 6 14; -fx-background-radius: 4; " +
            "-fx-border-radius: 4; -fx-border-color: " + AppTheme.border() + "; " +
            "-fx-background-color: " + AppTheme.surface() + "; -fx-cursor: hand;"
        );
        autoRefreshToggle.selectedProperty().addListener((obs, oldVal, newVal) -> {
            if (newVal) {
                startAutoRefresh();
                autoRefreshToggle.setStyle(
                    "-fx-font-size: 13px; -fx-padding: 6 14; -fx-background-radius: 4; " +
                    "-fx-border-radius: 4; -fx-border-color: " + AppTheme.SUCCESS + "; " +
                    "-fx-background-color: " + AppTheme.SUCCESS_BG + "; " +
                    "-fx-text-fill: " + AppTheme.SUCCESS_DARK + "; -fx-cursor: hand;"
                );
            } else {
                stopAutoRefresh();
                autoRefreshToggle.setStyle(
                    "-fx-font-size: 13px; -fx-padding: 6 14; -fx-background-radius: 4; " +
                    "-fx-border-radius: 4; -fx-border-color: " + AppTheme.border() + "; " +
                    "-fx-background-color: " + AppTheme.surface() + "; -fx-cursor: hand;"
                );
            }
        });

        toolbar.getChildren().addAll(refreshAllBtn, restartAllBtn, reloadAllBtn, autoRefreshToggle);
        return toolbar;
    }

    @SuppressWarnings("unchecked")
    private TableView<ServerPmtaStatus> buildStatusTable() {
        TableView<ServerPmtaStatus> table = new TableView<>();
        table.setItems(tableData);
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_ALL_COLUMNS);
        table.setPlaceholder(new Label("No server data available. Click Refresh All to check servers."));
        table.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-border-color: " + AppTheme.border() + "; " +
                       "-fx-border-radius: 8; -fx-background-radius: 8;");
        table.setFixedCellSize(AppTheme.HEIGHT_TABLE_ROW);

        // Server column
        TableColumn<ServerPmtaStatus, String> serverCol = new TableColumn<>("Server");
        serverCol.setCellValueFactory(data -> new SimpleStringProperty(data.getValue().serverName));
        serverCol.prefWidthProperty().bind(table.widthProperty().multiply(0.16));
        serverCol.setMinWidth(100);

        // Provider column
        TableColumn<ServerPmtaStatus, String> providerCol = new TableColumn<>("Provider");
        providerCol.setCellValueFactory(data -> new SimpleStringProperty(
            data.getValue().provider != null ? data.getValue().provider : "Unknown"
        ));
        providerCol.prefWidthProperty().bind(table.widthProperty().multiply(0.12));
        providerCol.setMinWidth(90);
        providerCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setGraphic(null);
                    setText(null);
                } else {
                    StatusBadge.Status badgeStatus = switch (item.toUpperCase()) {
                        case "AWS", "AMAZON WEB SERVICES" -> StatusBadge.Status.INFO;
                        case "AZURE", "MICROSOFT AZURE" -> StatusBadge.Status.ACTIVE;
                        case "GCP", "GOOGLE CLOUD PLATFORM" -> StatusBadge.Status.WARNING;
                        default -> StatusBadge.Status.NEUTRAL;
                    };
                    StatusBadge badge = new StatusBadge(item, badgeStatus, StatusBadge.Style.PILL);
                    setGraphic(badge);
                    setText(null);
                }
            }
        });

        // IP column (monospace)
        TableColumn<ServerPmtaStatus, String> ipCol = new TableColumn<>("IP Address");
        ipCol.setCellValueFactory(data -> new SimpleStringProperty(
            data.getValue().ip != null ? data.getValue().ip : "-"
        ));
        ipCol.prefWidthProperty().bind(table.widthProperty().multiply(0.14));
        ipCol.setMinWidth(110);
        ipCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setStyle("");
                } else {
                    setText(item);
                    setStyle("-fx-font-family: 'Courier New', monospace; -fx-font-size: 12px;");
                }
            }
        });

        // Status column (StatusBadge DOT style)
        TableColumn<ServerPmtaStatus, String> statusCol = new TableColumn<>("Status");
        statusCol.setCellValueFactory(data -> {
            ServerPmtaStatus s = data.getValue();
            if (!s.connected) return new SimpleStringProperty("Unreachable");
            if (s.running) return new SimpleStringProperty("Running");
            return new SimpleStringProperty("Stopped");
        });
        statusCol.prefWidthProperty().bind(table.widthProperty().multiply(0.12));
        statusCol.setMinWidth(100);
        statusCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setGraphic(null);
                    setText(null);
                    setTooltip(null);
                } else {
                    StatusBadge.Status badgeStatus = switch (item) {
                        case "Running" -> StatusBadge.Status.SUCCESS;
                        case "Stopped" -> StatusBadge.Status.DANGER;
                        case "Unreachable" -> StatusBadge.Status.WARNING;
                        default -> StatusBadge.Status.NEUTRAL;
                    };
                    StatusBadge badge = new StatusBadge(item, badgeStatus, StatusBadge.Style.DOT);

                    // Add tooltip for unreachable servers showing error
                    ServerPmtaStatus rowData = getTableRow() != null ? getTableRow().getItem() : null;
                    if ("Unreachable".equals(item) && rowData != null && rowData.errorMessage != null) {
                        badge.setTooltipText(rowData.errorMessage);
                    }

                    setGraphic(badge);
                    setText(null);
                }
            }
        });

        // Version column
        TableColumn<ServerPmtaStatus, String> versionCol = new TableColumn<>("Version");
        versionCol.setCellValueFactory(data -> new SimpleStringProperty(
            data.getValue().version != null ? data.getValue().version : "-"
        ));
        versionCol.prefWidthProperty().bind(table.widthProperty().multiply(0.10));
        versionCol.setMinWidth(80);

        // Uptime column
        TableColumn<ServerPmtaStatus, String> uptimeCol = new TableColumn<>("Uptime");
        uptimeCol.setCellValueFactory(data -> new SimpleStringProperty(
            data.getValue().uptime != null ? data.getValue().uptime : "-"
        ));
        uptimeCol.prefWidthProperty().bind(table.widthProperty().multiply(0.14));
        uptimeCol.setMinWidth(80);

        // Queue column (right-aligned)
        TableColumn<ServerPmtaStatus, String> queueCol = new TableColumn<>("Queue");
        queueCol.setCellValueFactory(data -> new SimpleStringProperty(
            data.getValue().queueCount != null ? data.getValue().queueCount : "-"
        ));
        queueCol.prefWidthProperty().bind(table.widthProperty().multiply(0.10));
        queueCol.setMinWidth(60);
        queueCol.setStyle("-fx-alignment: CENTER-RIGHT;");
        queueCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                } else {
                    setText(formatNumber(item));
                    setStyle("-fx-alignment: CENTER-RIGHT; -fx-font-family: 'Courier New', monospace; -fx-font-size: 12px;");
                }
            }
        });

        // Connections column (right-aligned)
        TableColumn<ServerPmtaStatus, String> connsCol = new TableColumn<>("Conns");
        connsCol.setCellValueFactory(data -> new SimpleStringProperty(
            data.getValue().connectionCount != null ? data.getValue().connectionCount : "-"
        ));
        connsCol.prefWidthProperty().bind(table.widthProperty().multiply(0.08));
        connsCol.setMinWidth(50);
        connsCol.setStyle("-fx-alignment: CENTER-RIGHT;");
        connsCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                } else {
                    setText(item);
                    setStyle("-fx-alignment: CENTER-RIGHT; -fx-font-family: 'Courier New', monospace; -fx-font-size: 12px;");
                }
            }
        });

        table.getColumns().addAll(serverCol, providerCol, ipCol, statusCol, versionCol, uptimeCol, queueCol, connsCol);

        // Row selection listener — show details
        table.getSelectionModel().selectedItemProperty().addListener((obs, oldVal, newVal) -> {
            if (newVal != null) {
                showDetailsSection(newVal);
            } else {
                hideDetailsSection();
            }
        });

        return table;
    }

    private VBox buildDetailsSection() {
        VBox details = new VBox(AppTheme.SPACING_MD);
        details.setPadding(new Insets(AppTheme.SPACING_LG));
        details.setStyle(
            "-fx-background-color: " + AppTheme.surface() + "; " +
            "-fx-border-color: " + AppTheme.border() + "; " +
            "-fx-border-radius: 8; -fx-background-radius: 8; " +
            "-fx-border-width: 1; -fx-effect: " + AppTheme.SHADOW_SM + ";"
        );
        details.setMaxHeight(280);

        // Header row
        Label detailsTitle = new Label("Server Details");
        detailsTitle.setStyle(String.format(
            "-fx-font-size: %.0fpx; -fx-font-weight: %s; -fx-text-fill: %s;",
            AppTheme.FONT_LG, AppTheme.FONT_WEIGHT_SEMIBOLD, AppTheme.textPrimary()
        ));

        Button closeDetailsBtn = new Button();
        FontIcon closeIcon = new FontIcon(FontAwesomeSolid.TIMES);
        closeIcon.setIconSize(14);
        closeIcon.setIconColor(Color.web(AppTheme.textSecondary()));
        closeDetailsBtn.setGraphic(closeIcon);
        closeDetailsBtn.setStyle("-fx-background-color: transparent; -fx-cursor: hand; -fx-padding: 4;");
        closeDetailsBtn.setOnAction(e -> {
            statusTable.getSelectionModel().clearSelection();
            hideDetailsSection();
        });

        HBox detailHeaderRow = new HBox(AppTheme.SPACING_MD);
        detailHeaderRow.setAlignment(Pos.CENTER_LEFT);
        Region detailSpacer = new Region();
        HBox.setHgrow(detailSpacer, Priority.ALWAYS);
        detailHeaderRow.getChildren().addAll(detailsTitle, detailSpacer, closeDetailsBtn);

        // Info grid
        GridPane infoGrid = new GridPane();
        infoGrid.setHgap(AppTheme.SPACING_XL);
        infoGrid.setVgap(AppTheme.SPACING_SM);

        Label configLabel = createDetailLabel("Config Path:");
        detailConfigPathLabel = createDetailValue("-");
        Label pidLabel = createDetailLabel("PID:");
        detailPidLabel = createDetailValue("-");
        Label memLabel = createDetailLabel("Memory:");
        detailMemoryLabel = createDetailValue("-");

        infoGrid.add(configLabel, 0, 0);
        infoGrid.add(detailConfigPathLabel, 1, 0);
        infoGrid.add(pidLabel, 2, 0);
        infoGrid.add(detailPidLabel, 3, 0);
        infoGrid.add(memLabel, 4, 0);
        infoGrid.add(detailMemoryLabel, 5, 0);

        // Log tail area
        Label logLabel = createDetailLabel("Recent PMTA Log:");

        detailLogTailArea = new TextArea();
        detailLogTailArea.setEditable(false);
        detailLogTailArea.setPrefRowCount(6);
        detailLogTailArea.setMaxHeight(140);
        detailLogTailArea.setWrapText(true);
        detailLogTailArea.setStyle(
            "-fx-font-family: 'Courier New', monospace; -fx-font-size: 11px; " +
            "-fx-background-color: " + AppTheme.BG_DARK + "; " +
            "-fx-text-fill: " + AppTheme.DARK_TEXT + "; " +
            "-fx-control-inner-background: " + AppTheme.BG_DARK + ";"
        );
        VBox.setVgrow(detailLogTailArea, Priority.ALWAYS);

        details.getChildren().addAll(detailHeaderRow, infoGrid, logLabel, detailLogTailArea);
        return details;
    }

    private Label createDetailLabel(String text) {
        Label label = new Label(text);
        label.setStyle(String.format(
            "-fx-font-size: %.0fpx; -fx-font-weight: %s; -fx-text-fill: %s;",
            AppTheme.FONT_SM, AppTheme.FONT_WEIGHT_SEMIBOLD, AppTheme.textSecondary()
        ));
        return label;
    }

    private Label createDetailValue(String text) {
        Label label = new Label(text);
        label.setStyle(String.format(
            "-fx-font-size: %.0fpx; -fx-text-fill: %s; -fx-font-family: 'Courier New', monospace;",
            AppTheme.FONT_SM, AppTheme.textPrimary()
        ));
        return label;
    }

    // ==================== Details Section ====================

    private void showDetailsSection(ServerPmtaStatus status) {
        detailConfigPathLabel.setText(status.configPath != null ? status.configPath : "-");
        detailPidLabel.setText(status.pid != null ? status.pid : "-");
        String memText = status.memoryUsage != null ? status.memoryUsage : "-";
        if (status.checkTimeMs > 0) {
            memText += "  (checked in " + status.checkTimeMs + "ms)";
        }
        detailMemoryLabel.setText(memText);

        if (!status.connected) {
            detailLogTailArea.setText("Cannot retrieve logs: server unreachable\n" +
                (status.errorMessage != null ? "Error: " + status.errorMessage : ""));
        } else {
            detailLogTailArea.setText("Loading log tail...");
            fetchLogTailAsync(status);
        }

        detailsSection.setVisible(true);
        detailsSection.setManaged(true);
    }

    private void hideDetailsSection() {
        detailsSection.setVisible(false);
        detailsSection.setManaged(false);
    }

    private void fetchLogTailAsync(ServerPmtaStatus status) {
        CompletableFuture.supplyAsync(() -> {
            Credentials.SshCredentials creds = findSshCredentials(findServerByName(status.serverName));
            if (creds == null) return "No SSH credentials available";

            SshConnectionService.CommandResult result = sshService.executeSudoCommand(creds,
                "tail -10 /var/log/pmta/pmta.log 2>/dev/null || tail -10 /var/log/pmta.log 2>/dev/null || echo 'Log file not found'");
            return result.isSuccess() ? result.stdout.trim() : "Failed to read log: " + result.error;
        }, ThreadPoolManager.get().ioPool(), ThreadPoolManager.get().ioPool()).thenAccept(logText -> Platform.runLater(() -> detailLogTailArea.setText(logText)));
    }

    // ==================== Core Operations ====================

    /**
     * Refresh PMTA status on all servers in parallel.
     * Creates a tracked operation via OperationManager.
     */
    public void refreshAll() {
        Vault vault = vaultService.getCurrentVault();
        if (vault == null) {
            showEmptyState("No vault loaded", "Open a vault to view server statuses.");
            return;
        }

        // Build the combined server list
        List<Server> combinedServers = buildCombinedServerList(vault);

        // Find servers with SSH credentials
        List<ServerWithCreds> serversWithCreds = new ArrayList<>();
        for (Server server : combinedServers) {
            Credentials.SshCredentials creds = findSshCredentials(server);
            if (creds != null) {
                serversWithCreds.add(new ServerWithCreds(server, creds));
            }
        }

        if (serversWithCreds.isEmpty()) {
            showEmptyState("No servers with SSH credentials configured",
                "Add SSH credentials to your servers to monitor PMTA status.");
            return;
        }

        // Clear empty state if shown
        clearEmptyState();

        // Disable refresh button while running
        refreshAllBtn.setDisable(true);

        int totalServers = serversWithCreds.size();
        AtomicInteger completed = new AtomicInteger(0);

        OperationManager.getInstance().submit("PMTA Status Check", OperationType.OTHER, () -> {
            Operation operation = findLatestOperation("PMTA Status Check");

            List<CompletableFuture<ServerPmtaStatus>> futures = new ArrayList<>();

            for (ServerWithCreds swc : serversWithCreds) {
                CompletableFuture<ServerPmtaStatus> future = CompletableFuture.supplyAsync(() -> {
                    ServerPmtaStatus status = checkServerPmtaStatus(swc.server, swc.creds);
                    int done = completed.incrementAndGet();

                    if (operation != null) {
                        operation.setItemProgress(done, totalServers);
                        if (status.connected) {
                            String stateText = status.running ? "Running" : "Stopped";
                            operation.logInfo("Checked server: " + status.serverName + " - " + stateText);
                        } else {
                            operation.logWarn("Failed to connect to " + status.serverName +
                                (status.errorMessage != null ? ": " + status.errorMessage : ""));
                        }
                    }

                    // Store result
                    statusMap.put(status.serverName, status);
                    return status;
                }, ThreadPoolManager.get().ioPool(), ThreadPoolManager.get().ioPool(), ThreadPoolManager.get().ioPool())
                futures.add(future);
            }

            // Wait for all to complete
            CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).join();

            // Update UI on FX thread
            Platform.runLater(() -> {
                updateTableData();
                updateSummaryCards();
                refreshAllBtn.setDisable(false);
                ToastNotification.success("PMTA status checked on " + totalServers + " servers");
            });

            return OperationResult.success("PMTA status check completed for " + totalServers + " servers");
        });
    }

    /**
     * Restart PMTA on all connected servers.
     * Requires danger confirmation before proceeding.
     */
    private void restartAllPmta() {
        boolean confirmed = DialogUtils.showDangerConfirmation(
            "Restart PMTA",
            "Restart PowerMTA on all servers?",
            "This will briefly interrupt email delivery on all servers.",
            "Restart All"
        );
        if (!confirmed) return;

        Vault vault = vaultService.getCurrentVault();
        if (vault == null) return;

        List<ServerWithCreds> serversWithCreds = getConnectedServersWithCreds(vault);
        if (serversWithCreds.isEmpty()) {
            ToastNotification.warning("No servers available for restart");
            return;
        }

        int totalServers = serversWithCreds.size();
        AtomicInteger completed = new AtomicInteger(0);
        AtomicInteger successCount = new AtomicInteger(0);

        restartAllBtn.setDisable(true);

        OperationManager.getInstance().submit("Restart PMTA (All Servers)", OperationType.OTHER, () -> {
            Operation operation = findLatestOperation("Restart PMTA (All Servers)");

            List<CompletableFuture<Void>> futures = serversWithCreds.stream()
                .map(swc -> CompletableFuture.runAsync(() -> {
                    try {
                        String serverName = swc.server.getDisplayName();
                        if (operation != null) {
                            operation.logInfo("Restarting PMTA on " + serverName + "...");
                        }

                        SshConnectionService.CommandResult result = sshService.executeSudoCommand(swc.creds,
                            "systemctl restart pmta 2>/dev/null || service pmta restart 2>/dev/null");

                        if (result.isSuccess()) {
                            successCount.incrementAndGet();
                            if (operation != null) {
                                operation.logSuccess("PMTA restarted on " + serverName);
                            }
                        } else {
                            if (operation != null) {
                                operation.logError("Failed to restart PMTA on " + serverName + ": " +
                                    (result.error != null ? result.error : result.stderr));
                            }
                        }
                    } catch (Exception e) {
                        if (operation != null) {
                            operation.logError("Error restarting PMTA on " + swc.server.getDisplayName() + ": " + e.getMessage());
                        }
                    }

                    int done = completed.incrementAndGet();
                    if (operation != null) {
                        operation.setItemProgress(done, totalServers);
                    }
                }, ThreadPoolManager.get().ioPool(), ThreadPoolManager.get().ioPool(), ThreadPoolManager.get().ioPool())
                .collect(Collectors.toList());
            CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).join();

            Platform.runLater(() -> {
                restartAllBtn.setDisable(false);
                int success = successCount.get();
                if (success == totalServers) {
                    ToastNotification.success("PMTA restarted on all " + totalServers + " servers");
                } else {
                    ToastNotification.warning("PMTA restarted on " + success + "/" + totalServers + " servers");
                }
                // Refresh status after restart
                refreshAll();
            });

            int success = successCount.get();
            if (success == totalServers) {
                return OperationResult.success("PMTA restarted on all " + totalServers + " servers");
            } else {
                return OperationResult.failure("PMTA restart failed on " + (totalServers - success) + " servers");
            }
        });
    }

    /**
     * Reload PMTA configuration on all connected servers.
     * Non-destructive operation — no danger confirmation needed.
     */
    private void reloadAllConfigs() {
        Vault vault = vaultService.getCurrentVault();
        if (vault == null) return;

        List<ServerWithCreds> serversWithCreds = getConnectedServersWithCreds(vault);
        if (serversWithCreds.isEmpty()) {
            ToastNotification.warning("No servers available for config reload");
            return;
        }

        int totalServers = serversWithCreds.size();
        AtomicInteger completed = new AtomicInteger(0);
        AtomicInteger successCount = new AtomicInteger(0);

        reloadAllBtn.setDisable(true);

        OperationManager.getInstance().submit("Reload PMTA Config (All Servers)", OperationType.OTHER, () -> {
            Operation operation = findLatestOperation("Reload PMTA Config (All Servers)");

            List<CompletableFuture<Void>> futures = serversWithCreds.stream()
                .map(swc -> CompletableFuture.runAsync(() -> {
                    try {
                        String serverName = swc.server.getDisplayName();
                        if (operation != null) {
                            operation.logInfo("Reloading PMTA config on " + serverName + "...");
                        }

                        SshConnectionService.CommandResult result = sshService.executeSudoCommand(swc.creds,
                            "pmta reload 2>/dev/null || systemctl reload pmta 2>/dev/null");

                        if (result.isSuccess()) {
                            successCount.incrementAndGet();
                            if (operation != null) {
                                operation.logSuccess("PMTA config reloaded on " + serverName);
                            }
                        } else {
                            if (operation != null) {
                                operation.logError("Failed to reload PMTA config on " + serverName + ": " +
                                    (result.error != null ? result.error : result.stderr));
                            }
                        }
                    } catch (Exception e) {
                        if (operation != null) {
                            operation.logError("Error reloading config on " + swc.server.getDisplayName() + ": " + e.getMessage());
                        }
                    }

                    int done = completed.incrementAndGet();
                    if (operation != null) {
                        operation.setItemProgress(done, totalServers);
                    }
                }, ThreadPoolManager.get().ioPool(), ThreadPoolManager.get().ioPool(), ThreadPoolManager.get().ioPool())
                .collect(Collectors.toList());
            CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).join();

            Platform.runLater(() -> {
                reloadAllBtn.setDisable(false);
                int success = successCount.get();
                if (success == totalServers) {
                    ToastNotification.success("PMTA config reloaded on all " + totalServers + " servers");
                } else {
                    ToastNotification.warning("PMTA config reloaded on " + success + "/" + totalServers + " servers");
                }
            });

            int success = successCount.get();
            if (success == totalServers) {
                return OperationResult.success("Config reloaded on all " + totalServers + " servers");
            } else {
                return OperationResult.failure("Config reload failed on " + (totalServers - success) + " servers");
            }
        });
    }

    // ==================== SSH Status Check ====================

    /**
     * Check PMTA status on a single server via SSH.
     * Runs multiple commands and parses the output.
     */
    private ServerPmtaStatus checkServerPmtaStatus(Server server, Credentials.SshCredentials creds) {
        ServerPmtaStatus status = new ServerPmtaStatus();
        status.serverName = server.getDisplayName();
        status.provider = server.getProvider() != null ? server.getProvider().getDisplayName() : "Manual";
        status.ip = server.getPrimaryPublicIp() != null ? server.getPrimaryPublicIp() :
                    (server.getSshHost() != null ? server.getSshHost() : creds.getHost());

        long startTime = System.currentTimeMillis();

        try {
            // 1. Check PMTA status
            SshConnectionService.CommandResult statusResult = sshService.executeSudoCommand(creds,
                "pmta status 2>/dev/null || systemctl status pmta 2>/dev/null");

            if (!statusResult.success) {
                status.connected = false;
                status.errorMessage = statusResult.error != null ? statusResult.error : "SSH connection failed";
                status.checkTimeMs = System.currentTimeMillis() - startTime;
                return status;
            }

            status.connected = true;
            String statusOutput = statusResult.stdout != null ? statusResult.stdout.toLowerCase() : "";
            status.running = statusOutput.contains("running") || statusOutput.contains("active (running)");

            // 2. Get PMTA version
            SshConnectionService.CommandResult versionResult = sshService.executeSudoCommand(creds,
                "pmta show version 2>/dev/null || pmta version 2>/dev/null || pmta --version 2>/dev/null");
            if (versionResult.isSuccess() && versionResult.stdout != null) {
                status.version = parseVersion(versionResult.stdout.trim());
            }

            // 3. Get queue count
            SshConnectionService.CommandResult queueResult = sshService.executeSudoCommand(creds,
                "pmta show counters 2>/dev/null || pmta show counts 2>/dev/null");
            if (queueResult.isSuccess() && queueResult.stdout != null) {
                status.queueCount = parseQueueCount(queueResult.stdout.trim());
            }

            // 4. Get uptime
            SshConnectionService.CommandResult uptimeResult = sshService.executeCommand(creds,
                "uptime -p 2>/dev/null || uptime");
            if (uptimeResult.isSuccess() && uptimeResult.stdout != null) {
                status.uptime = parseUptime(uptimeResult.stdout.trim());
            }

            // 5. Get connection count
            SshConnectionService.CommandResult connResult = sshService.executeCommand(creds,
                "ss -tlnp 2>/dev/null | grep -i pmta | wc -l || netstat -tlnp 2>/dev/null | grep -i pmta | wc -l");
            if (connResult.isSuccess() && connResult.stdout != null) {
                String count = connResult.stdout.trim();
                status.connectionCount = count.isEmpty() ? "0" : count;
            }

            // 6. Get config path and PID
            SshConnectionService.CommandResult configResult = sshService.executeSudoCommand(creds,
                "pmta show config 2>/dev/null | head -5");
            if (configResult.isSuccess() && configResult.stdout != null) {
                status.configPath = parseConfigPath(configResult.stdout.trim());
            }

            // Get PID
            SshConnectionService.CommandResult pidResult = sshService.executeCommand(creds,
                "pgrep -f pmtad 2>/dev/null || pgrep pmta 2>/dev/null");
            if (pidResult.isSuccess() && pidResult.stdout != null) {
                status.pid = pidResult.stdout.trim().split("\\n")[0];
            }

            // Get memory usage
            if (status.pid != null && !status.pid.isEmpty()) {
                SshConnectionService.CommandResult memResult = sshService.executeCommand(creds,
                    "ps -p " + status.pid.split("\\n")[0] + " -o rss= 2>/dev/null");
                if (memResult.isSuccess() && memResult.stdout != null) {
                    status.memoryUsage = formatMemory(memResult.stdout.trim());
                }
            }

        } catch (Exception e) {
            log.error("Error checking PMTA status on {}: {}", server.getDisplayName(), e.getMessage());
            status.connected = false;
            status.errorMessage = e.getMessage();
        }

        status.checkTimeMs = System.currentTimeMillis() - startTime;
        return status;
    }

    // ==================== Parsing Helpers ====================

    private String parseVersion(String output) {
        if (output == null || output.isEmpty()) return null;
        // Look for version pattern like "PowerMTA 5.0r3" or "version 5.0"
        for (String line : output.split("\\n")) {
            line = line.trim();
            if (line.toLowerCase().contains("version") || line.toLowerCase().contains("powermta")) {
                // Extract version number
                String cleaned = line.replaceAll("(?i).*?(\\d+\\.\\d+[\\w.-]*?)\\s*$", "$1");
                if (!cleaned.isEmpty() && Character.isDigit(cleaned.charAt(0))) {
                    return cleaned;
                }
                return line.length() > 50 ? line.substring(0, 50) : line;
            }
        }
        String firstLine = output.split("\\n")[0].trim();
        return firstLine.length() > 50 ? firstLine.substring(0, 50) : firstLine;
    }

    private String parseQueueCount(String output) {
        if (output == null || output.isEmpty()) return "0";
        // Look for queue/count numbers in the output
        long totalQueued = 0;
        for (String line : output.split("\\n")) {
            line = line.trim();
            // Try to find numeric values - common patterns: "queued: 123" or just numbers
            if (line.toLowerCase().contains("queue") || line.toLowerCase().contains("recip")) {
                String[] parts = line.split("[:\\s]+");
                for (String part : parts) {
                    try {
                        long val = Long.parseLong(part.replaceAll("[^0-9]", ""));
                        totalQueued += val;
                    } catch (NumberFormatException ignored) {
                        // Not a number, skip
                    }
                }
            }
        }
        return String.valueOf(totalQueued);
    }

    private String parseUptime(String output) {
        if (output == null || output.isEmpty()) return null;
        // "up 15 days, 3 hours, 22 minutes" -> simplify
        String firstLine = output.split("\\n")[0].trim();
        if (firstLine.startsWith("up ")) {
            return firstLine.substring(3).trim();
        }
        // Fallback: extract uptime from standard uptime output
        int upIdx = firstLine.indexOf("up ");
        if (upIdx >= 0) {
            String after = firstLine.substring(upIdx + 3);
            int commaCount = 0;
            int endIdx = after.length();
            for (int i = 0; i < after.length(); i++) {
                if (after.charAt(i) == ',') {
                    commaCount++;
                    if (commaCount >= 2) {
                        endIdx = i;
                        break;
                    }
                }
            }
            return after.substring(0, endIdx).trim();
        }
        return firstLine.length() > 40 ? firstLine.substring(0, 40) : firstLine;
    }

    private String parseConfigPath(String output) {
        if (output == null || output.isEmpty()) return null;
        for (String line : output.split("\\n")) {
            line = line.trim();
            if (line.contains("/") && (line.endsWith(".conf") || line.endsWith(".cfg") || line.contains("config"))) {
                // Extract path
                String[] parts = line.split("\\s+");
                for (String part : parts) {
                    if (part.startsWith("/")) {
                        return part;
                    }
                }
            }
        }
        // Fallback: return first line
        String firstLine = output.split("\\n")[0].trim();
        return firstLine.isEmpty() ? "/etc/pmta/config" : firstLine;
    }

    private String formatMemory(String rssKb) {
        if (rssKb == null || rssKb.isEmpty()) return null;
        try {
            long kb = Long.parseLong(rssKb.trim());
            if (kb > 1048576) {
                return String.format("%.1f GB", kb / 1048576.0);
            } else if (kb > 1024) {
                return String.format("%.1f MB", kb / 1024.0);
            } else {
                return kb + " KB";
            }
        } catch (NumberFormatException e) {
            return rssKb;
        }
    }

    private String formatNumber(String value) {
        if (value == null || value.equals("-")) return value;
        try {
            long num = Long.parseLong(value.replaceAll("[^0-9]", ""));
            if (num >= 1_000_000) {
                return String.format("%.1fM", num / 1_000_000.0);
            } else if (num >= 1_000) {
                return String.format("%.1fK", num / 1_000.0);
            }
            return String.valueOf(num);
        } catch (NumberFormatException e) {
            return value;
        }
    }

    // ==================== Credential Lookup ====================

    /**
     * Find SSH credentials for a server, following the same lookup pattern
     * as PmtaConfigManagerPane: by serverId, by label in server labels map,
     * then by host/IP fallback.
     */
    private Credentials.SshCredentials findSshCredentials(Server server) {
        return SshCredentialResolver.resolveCredentials(vaultService.getCurrentVault(), server);
    }

    // ==================== Server List Helpers ====================

    private List<Server> buildCombinedServerList(Vault vault) {
        List<Server> combined = new ArrayList<>(allServers);
        if (vault.getManualServers() != null) {
            for (Server s : vault.getManualServers()) {
                boolean exists = combined.stream().anyMatch(a ->
                    a.getId() != null && a.getId().equals(s.getId()));
                if (!exists) {
                    combined.add(s);
                }
            }
        }
        return combined;
    }

    private List<ServerWithCreds> getConnectedServersWithCreds(Vault vault) {
        List<Server> combinedServers = buildCombinedServerList(vault);
        List<ServerWithCreds> result = new ArrayList<>();
        for (Server server : combinedServers) {
            Credentials.SshCredentials creds = findSshCredentials(server);
            if (creds != null) {
                result.add(new ServerWithCreds(server, creds));
            }
        }
        return result;
    }

    private Server findServerByName(String name) {
        if (name == null) return null;
        Vault vault = vaultService.getCurrentVault();
        if (vault == null) return null;

        List<Server> combined = buildCombinedServerList(vault);
        for (Server s : combined) {
            if (name.equals(s.getDisplayName())) {
                return s;
            }
        }
        return null;
    }

    // ==================== UI Update Helpers ====================

    private void updateTableData() {
        tableData.setAll(new ArrayList<>(statusMap.values()));
        statusTable.sort();
    }

    private void updateSummaryCards() {
        int total = statusMap.size();
        int running = 0;
        int stopped = 0;
        int uptimeDays = 0;
        int uptimeCount = 0;

        for (ServerPmtaStatus status : statusMap.values()) {
            if (!status.connected) {
                stopped++;
                continue;
            }
            if (status.running) {
                running++;
            } else {
                stopped++;
            }
            if (status.uptime != null) {
                int days = extractDaysFromUptime(status.uptime);
                if (days >= 0) {
                    uptimeDays += days;
                    uptimeCount++;
                }
            }
        }

        totalCard.setValue(String.valueOf(total));
        runningCard.setValue(String.valueOf(running));
        stoppedCard.setValue(String.valueOf(stopped));

        if (running == total && total > 0) {
            runningCard.setStatus(MetricCard.Status.NORMAL);
        } else if (running > 0) {
            runningCard.setStatus(MetricCard.Status.WARNING);
        }

        if (stopped > 0) {
            stoppedCard.setStatus(MetricCard.Status.CRITICAL);
        } else {
            stoppedCard.setStatus(MetricCard.Status.NORMAL);
        }

        if (uptimeCount > 0) {
            int avgDays = uptimeDays / uptimeCount;
            uptimeCard.setValue(avgDays + "d");
            uptimeCard.setSubtitle("Average across " + uptimeCount + " servers");
        } else {
            uptimeCard.setValue("-");
        }
    }

    private int extractDaysFromUptime(String uptime) {
        if (uptime == null) return -1;
        // Try to extract days from strings like "15 days, 3 hours"
        String lower = uptime.toLowerCase();
        try {
            int dayIdx = lower.indexOf("day");
            if (dayIdx > 0) {
                String before = lower.substring(0, dayIdx).trim();
                String[] parts = before.split("[,\\s]+");
                return Integer.parseInt(parts[parts.length - 1]);
            }
            // No "day" found — likely less than a day
            if (lower.contains("hour") || lower.contains("min")) {
                return 0;
            }
        } catch (NumberFormatException ignored) {
            // Cannot parse
        }
        return -1;
    }

    // ==================== Empty State ====================

    private void showEmptyState(String title, String description) {
        Platform.runLater(() -> {
            contentStack.getChildren().clear();
            EmptyState emptyState = EmptyState.error(description)
                .setTitle(title);
            contentStack.getChildren().add(emptyState);
        });
    }

    private void clearEmptyState() {
        Platform.runLater(() -> {
            contentStack.getChildren().clear();
            VBox mainContent = new VBox(AppTheme.SPACING_MD);
            VBox.setVgrow(mainContent, Priority.ALWAYS);
            mainContent.getChildren().addAll(statusTable, detailsSection);
            contentStack.getChildren().add(mainContent);
        });
    }

    // ==================== Auto-Refresh ====================

    private void startAutoRefresh() {
        stopAutoRefresh();
        autoRefreshTimeline = new Timeline(
            new KeyFrame(Duration.seconds(AUTO_REFRESH_INTERVAL_SECONDS), e -> refreshAll())
        );
        autoRefreshTimeline.setCycleCount(Timeline.INDEFINITE);
        autoRefreshTimeline.play();
        log.info("Auto-refresh started (every {}s)", AUTO_REFRESH_INTERVAL_SECONDS);
    }

    private void stopAutoRefresh() {
        if (autoRefreshTimeline != null) {
            autoRefreshTimeline.stop();
            autoRefreshTimeline = null;
            log.info("Auto-refresh stopped");
        }
    }

    // ==================== Operation Lookup ====================

    /**
     * Find the latest operation with the given name from the OperationManager.
     * Used to attach progress and log entries to the current operation.
     */
    private Operation findLatestOperation(String name) {
        List<Operation> ops = OperationManager.getInstance().getOperations();
        for (int i = ops.size() - 1; i >= 0; i--) {
            Operation op = ops.get(i);
            if (name.equals(op.getName()) && op.isRunning()) {
                return op;
            }
        }
        return null;
    }

    // ==================== Inner Classes ====================

    /**
     * Holds the PMTA status information for a single server.
     */
    private static class ServerPmtaStatus {
        String serverName;
        String provider;
        String ip;
        boolean running;
        boolean connected;
        String version;
        String uptime;
        String queueCount;
        String connectionCount;
        String configPath;
        String pid;
        String memoryUsage;
        String errorMessage;
        long checkTimeMs;
    }

    /**
     * Simple pairing of a Server with its resolved SSH credentials.
     */
    private record ServerWithCreds(Server server, Credentials.SshCredentials creds) {}
}
