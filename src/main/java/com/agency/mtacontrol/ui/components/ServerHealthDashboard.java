package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.model.Credentials;
import com.agency.mtacontrol.model.Server;
import com.agency.mtacontrol.model.Vault;
import com.agency.mtacontrol.security.VaultService;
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

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import com.agency.mtacontrol.service.ThreadPoolManager;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Full-page dashboard pane that shows real-time health metrics for selected servers.
 * Displays PMTA status, CPU/memory/disk usage, queue sizes, and uptime
 * with auto-refresh capability.
 */
public class ServerHealthDashboard extends VBox {

    private static final Logger log = LoggerFactory.getLogger(ServerHealthDashboard.class);
    private static final DateTimeFormatter TIME_FORMATTER = DateTimeFormatter.ofPattern("HH:mm:ss");

    private final VaultService vaultService;
    private final List<Server> servers;
    private final SshConnectionService sshConnectionService;

    // Selected servers tracking
    private final Set<Server> selectedServers = new LinkedHashSet<>();
    private final Map<String, Label> serverPillLabels = new HashMap<>();

    // Metric cards (keyed by server ID + metric name)
    private final Map<String, MetricCard> metricCards = new ConcurrentHashMap<>();

    // Server details table
    private final ObservableList<ServerHealthRow> tableData = FXCollections.observableArrayList();
    private TableView<ServerHealthRow> detailsTable;

    // Auto-refresh
    private Timeline autoRefreshTimeline;
    private CheckBox autoRefreshCheckBox;
    private ComboBox<String> intervalCombo;

    // Layout containers
    private FlowPane metricsGrid;
    private HBox serverPillsContainer;
    private Label subtitleLabel;
    private Label lastRefreshLabel;

    public ServerHealthDashboard(VaultService vaultService, List<Server> servers) {
        super(AppTheme.SPACING_LG);
        this.vaultService = vaultService;
        this.servers = servers != null ? new ArrayList<>(servers) : new ArrayList<>();
        this.sshConnectionService = new SshConnectionService();

        setPadding(new Insets(AppTheme.SPACING_XXL));
        setStyle("-fx-background-color: " + AppTheme.bgPrimary() + ";");

        buildTopBar();
        buildServerSelector();
        buildMetricsGrid();
        buildDetailsTable();

        // Select all servers by default
        for (Server server : this.servers) {
            selectedServers.add(server);
        }
        updateServerPillStyles();
        updateSubtitle();
    }

    // ==================== Layout Building ====================

    private void buildTopBar() {
        HBox topBar = new HBox(AppTheme.SPACING_MD);
        topBar.setAlignment(Pos.CENTER_LEFT);
        topBar.setPadding(new Insets(AppTheme.SPACING_MD, AppTheme.SPACING_LG, AppTheme.SPACING_MD, AppTheme.SPACING_LG));
        topBar.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-background-radius: " +
                AppTheme.RADIUS_XL + "; -fx-effect: " + AppTheme.SHADOW_SM + ";");

        // Title with icon
        FontIcon heartbeatIcon = new FontIcon(FontAwesomeSolid.HEARTBEAT);
        heartbeatIcon.setIconSize(AppTheme.ICON_XL);
        heartbeatIcon.setIconColor(Color.web(AppTheme.PRIMARY));

        VBox titleBox = new VBox(AppTheme.SPACING_XXS);
        Label titleLabel = new Label("Server Health Monitor");
        titleLabel.setStyle(AppTheme.labelStyle(AppTheme.LabelType.TITLE));

        subtitleLabel = new Label("0 servers selected");
        subtitleLabel.setStyle(AppTheme.labelStyle(AppTheme.LabelType.CAPTION));

        titleBox.getChildren().addAll(titleLabel, subtitleLabel);

        Region spacer = StyleUtils.createHSpacer();

        // Last refresh label
        lastRefreshLabel = new Label("");
        lastRefreshLabel.setStyle(AppTheme.labelStyle(AppTheme.LabelType.MUTED));

        // Refresh button
        Button refreshAllBtn = new Button("Refresh All");
        FontIcon syncIcon = new FontIcon(FontAwesomeSolid.SYNC);
        syncIcon.setIconSize(AppTheme.ICON_SM);
        syncIcon.setIconColor(Color.web(AppTheme.TEXT_INVERSE));
        refreshAllBtn.setGraphic(syncIcon);
        StyleUtils.applyPrimaryButton(refreshAllBtn);
        refreshAllBtn.setOnAction(e -> refreshAll());

        // Auto-refresh controls
        autoRefreshCheckBox = new CheckBox("Auto-refresh");
        autoRefreshCheckBox.setStyle("-fx-font-size: " + AppTheme.FONT_SM + "px; -fx-text-fill: " +
                AppTheme.textSecondary() + ";");
        autoRefreshCheckBox.selectedProperty().addListener((obs, oldVal, newVal) -> {
            if (newVal) {
                startAutoRefresh();
            } else {
                stopAutoRefresh();
            }
        });

        intervalCombo = new ComboBox<>(FXCollections.observableArrayList("15s", "30s", "60s", "5m"));
        intervalCombo.setValue("30s");
        intervalCombo.setPrefWidth(80);
        StyleUtils.applyComboBox(intervalCombo);
        intervalCombo.valueProperty().addListener((obs, oldVal, newVal) -> {
            if (autoRefreshCheckBox.isSelected()) {
                stopAutoRefresh();
                startAutoRefresh();
            }
        });

        topBar.getChildren().addAll(heartbeatIcon, titleBox, spacer, lastRefreshLabel,
                refreshAllBtn, autoRefreshCheckBox, intervalCombo);

        getChildren().add(topBar);
    }

    private void buildServerSelector() {
        VBox selectorSection = new VBox(AppTheme.SPACING_SM);

        Label selectorLabel = new Label("SELECT SERVERS");
        selectorLabel.setStyle("-fx-font-size: " + AppTheme.FONT_XS + "px; -fx-font-weight: " +
                AppTheme.FONT_WEIGHT_SEMIBOLD + "; -fx-text-fill: " + AppTheme.textTertiary() +
                "; -fx-letter-spacing: 0.5;");

        ScrollPane scrollPane = new ScrollPane();
        scrollPane.setFitToHeight(true);
        scrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        scrollPane.setVbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scrollPane.setStyle("-fx-background-color: transparent; -fx-background: transparent;");
        scrollPane.setPrefHeight(44);
        scrollPane.setMaxHeight(44);

        serverPillsContainer = new HBox(AppTheme.SPACING_SM);
        serverPillsContainer.setAlignment(Pos.CENTER_LEFT);
        serverPillsContainer.setPadding(new Insets(AppTheme.SPACING_XS));

        for (Server server : servers) {
            HBox pill = createServerPill(server);
            serverPillsContainer.getChildren().add(pill);
        }

        scrollPane.setContent(serverPillsContainer);
        selectorSection.getChildren().addAll(selectorLabel, scrollPane);
        getChildren().add(selectorSection);
    }

    private HBox createServerPill(Server server) {
        HBox pill = new HBox(AppTheme.SPACING_XS);
        pill.setAlignment(Pos.CENTER);
        pill.setPadding(new Insets(AppTheme.SPACING_XS, AppTheme.SPACING_MD, AppTheme.SPACING_XS, AppTheme.SPACING_MD));
        pill.setCursor(javafx.scene.Cursor.HAND);

        FontIcon serverIcon = new FontIcon(FontAwesomeSolid.SERVER);
        serverIcon.setIconSize(AppTheme.ICON_SM);

        Label pillLabel = new Label(server.getDisplayName());
        pillLabel.setStyle("-fx-font-size: " + AppTheme.FONT_SM + "px; -fx-font-weight: " +
                AppTheme.FONT_WEIGHT_MEDIUM + ";");

        serverPillLabels.put(server.getId(), pillLabel);

        pill.getChildren().addAll(serverIcon, pillLabel);

        // Apply unselected style initially
        applyPillStyle(pill, serverIcon, pillLabel, false);

        pill.setOnMouseClicked(e -> {
            if (selectedServers.contains(server)) {
                selectedServers.remove(server);
            } else {
                selectedServers.add(server);
            }
            updateServerPillStyles();
            updateSubtitle();
            rebuildMetricsGrid();
        });

        // Store server reference on the pill for lookup
        pill.setUserData(server);

        return pill;
    }

    private void applyPillStyle(HBox pill, FontIcon icon, Label label, boolean selected) {
        if (selected) {
            pill.setStyle("-fx-background-color: " + AppTheme.PRIMARY + "; -fx-background-radius: " +
                    AppTheme.RADIUS_FULL + "; -fx-cursor: hand;");
            icon.setIconColor(Color.web(AppTheme.TEXT_INVERSE));
            label.setStyle("-fx-font-size: " + AppTheme.FONT_SM + "px; -fx-font-weight: " +
                    AppTheme.FONT_WEIGHT_MEDIUM + "; -fx-text-fill: " + AppTheme.TEXT_INVERSE + ";");
        } else {
            pill.setStyle("-fx-background-color: " + AppTheme.BG_TERTIARY + "; -fx-background-radius: " +
                    AppTheme.RADIUS_FULL + "; -fx-cursor: hand;");
            icon.setIconColor(Color.web(AppTheme.textSecondary()));
            label.setStyle("-fx-font-size: " + AppTheme.FONT_SM + "px; -fx-font-weight: " +
                    AppTheme.FONT_WEIGHT_MEDIUM + "; -fx-text-fill: " + AppTheme.textSecondary() + ";");
        }
    }

    private void updateServerPillStyles() {
        for (javafx.scene.Node node : serverPillsContainer.getChildren()) {
            if (node instanceof HBox pill && pill.getUserData() instanceof Server server) {
                boolean selected = selectedServers.contains(server);
                if (pill.getChildren().size() >= 2
                        && pill.getChildren().get(0) instanceof FontIcon icon
                        && pill.getChildren().get(1) instanceof Label label) {
                    applyPillStyle(pill, icon, label, selected);
                }
            }
        }
    }

    private void updateSubtitle() {
        subtitleLabel.setText(selectedServers.size() + " server" +
                (selectedServers.size() != 1 ? "s" : "") + " selected");
    }

    private void buildMetricsGrid() {
        metricsGrid = new FlowPane(AppTheme.SPACING_LG, AppTheme.SPACING_LG);
        metricsGrid.setPadding(new Insets(AppTheme.SPACING_SM, 0, AppTheme.SPACING_SM, 0));

        ScrollPane metricsScroll = new ScrollPane(metricsGrid);
        metricsScroll.setFitToWidth(true);
        metricsScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        metricsScroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        metricsScroll.setStyle("-fx-background-color: transparent; -fx-background: transparent;");
        metricsScroll.setPrefHeight(280);

        getChildren().add(metricsScroll);
    }

    private void rebuildMetricsGrid() {
        metricsGrid.getChildren().clear();
        metricCards.clear();

        for (Server server : selectedServers) {
            String sid = server.getId();
            String prefix = server.getDisplayName() + " - ";

            MetricCard pmtaCard = new MetricCard(prefix + "PMTA Status", FontAwesomeSolid.COG, "--", "Service status");
            MetricCard queueCard = new MetricCard(prefix + "Queue Size", FontAwesomeSolid.INBOX, "--", "Messages in queue");
            MetricCard cpuCard = new MetricCard(prefix + "CPU Usage", FontAwesomeSolid.MICROCHIP, "--", "Processor load");
            MetricCard memCard = new MetricCard(prefix + "Memory", FontAwesomeSolid.MEMORY, "--", "RAM utilization");
            MetricCard diskCard = new MetricCard(prefix + "Disk Usage", FontAwesomeSolid.HDD, "--", "Root partition");
            MetricCard uptimeCard = new MetricCard(prefix + "Uptime", FontAwesomeSolid.CLOCK, "--", "System uptime");

            metricCards.put(sid + ":pmta", pmtaCard);
            metricCards.put(sid + ":queue", queueCard);
            metricCards.put(sid + ":cpu", cpuCard);
            metricCards.put(sid + ":mem", memCard);
            metricCards.put(sid + ":disk", diskCard);
            metricCards.put(sid + ":uptime", uptimeCard);

            metricsGrid.getChildren().addAll(pmtaCard, queueCard, cpuCard, memCard, diskCard, uptimeCard);
        }
    }

    private void buildDetailsTable() {
        Label tableTitle = new Label("SERVER DETAILS");
        tableTitle.setStyle("-fx-font-size: " + AppTheme.FONT_XS + "px; -fx-font-weight: " +
                AppTheme.FONT_WEIGHT_SEMIBOLD + "; -fx-text-fill: " + AppTheme.textTertiary() +
                "; -fx-letter-spacing: 0.5;");

        detailsTable = new TableView<>(tableData);
        detailsTable.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-border-color: " +
                AppTheme.border() + "; -fx-border-radius: " + AppTheme.RADIUS_XL + ";");
        detailsTable.setFixedCellSize(AppTheme.HEIGHT_TABLE_ROW);
        detailsTable.setPlaceholder(new Label("No server data available. Click 'Refresh All' to fetch metrics."));
        VBox.setVgrow(detailsTable, Priority.ALWAYS);
        detailsTable.setMinHeight(200);

        TableColumn<ServerHealthRow, String> nameCol = new TableColumn<>("Server Name");
        nameCol.setCellValueFactory(cd -> new SimpleStringProperty(cd.getValue().serverName));
        nameCol.setPrefWidth(140);

        TableColumn<ServerHealthRow, String> ipCol = new TableColumn<>("IP Address");
        ipCol.setCellValueFactory(cd -> new SimpleStringProperty(cd.getValue().ipAddress));
        ipCol.setPrefWidth(140);

        TableColumn<ServerHealthRow, String> versionCol = new TableColumn<>("PMTA Version");
        versionCol.setCellValueFactory(cd -> new SimpleStringProperty(cd.getValue().pmtaVersion));
        versionCol.setPrefWidth(130);

        TableColumn<ServerHealthRow, String> statusCol = new TableColumn<>("Status");
        statusCol.setCellValueFactory(cd -> new SimpleStringProperty(cd.getValue().status));
        statusCol.setPrefWidth(100);
        statusCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setGraphic(null);
                    setStyle("");
                } else {
                    Label badge = new Label(item);
                    if ("Online".equals(item)) {
                        badge.setStyle(AppTheme.statusBadgeStyle(AppTheme.StatusType.SUCCESS));
                    } else {
                        badge.setStyle(AppTheme.statusBadgeStyle(AppTheme.StatusType.DANGER));
                    }
                    setGraphic(badge);
                    setText(null);
                }
            }
        });

        TableColumn<ServerHealthRow, String> queueCol = new TableColumn<>("Queue Count");
        queueCol.setCellValueFactory(cd -> new SimpleStringProperty(cd.getValue().queueCount));
        queueCol.setPrefWidth(110);

        TableColumn<ServerHealthRow, String> lastCheckedCol = new TableColumn<>("Last Checked");
        lastCheckedCol.setCellValueFactory(cd -> new SimpleStringProperty(cd.getValue().lastChecked));
        lastCheckedCol.setPrefWidth(120);

        detailsTable.getColumns().addAll(List.of(nameCol, ipCol, versionCol, statusCol, queueCol, lastCheckedCol));
        detailsTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_ALL_COLUMNS);

        VBox tableSection = new VBox(AppTheme.SPACING_SM);
        tableSection.getChildren().addAll(tableTitle, detailsTable);
        VBox.setVgrow(tableSection, Priority.ALWAYS);

        getChildren().add(tableSection);
    }

    // ==================== Refresh Logic ====================

    /**
     * Refresh health metrics for all selected servers in parallel.
     */
    public void refreshAll() {
        if (selectedServers.isEmpty()) {
            return;
        }

        rebuildMetricsGrid();

        List<CompletableFuture<Void>> futures = new ArrayList<>();
        for (Server server : selectedServers) {
            futures.add(CompletableFuture.supplyAsync(() -> {
                refreshServer(server);
                return null;
            }, ThreadPoolManager.get().ioPool());
        }

        CompletableFuture.allOf(futures.toArray(new CompletableFuture[0]))
                .whenComplete((result, ex) -> Platform.runLater(() -> {
                    lastRefreshLabel.setText("Last refresh: " + LocalDateTime.now().format(TIME_FORMATTER));
                    if (ex != null) {
                        log.error("Error during refresh", ex);
                    }
                }));
    }

    /**
     * Refresh health metrics for a single server via SSH.
     */
    public void refreshServer(Server server) {
        String sid = server.getId();
        Credentials.SshCredentials creds = resolveSshCredentials(server);

        if (creds == null) {
            Platform.runLater(() -> {
                setCardError(sid, "pmta", "N/A", "No SSH credentials found");
                setCardError(sid, "queue", "N/A", "No SSH credentials found");
                setCardError(sid, "cpu", "N/A", "No SSH credentials found");
                setCardError(sid, "mem", "N/A", "No SSH credentials found");
                setCardError(sid, "disk", "N/A", "No SSH credentials found");
                setCardError(sid, "uptime", "N/A", "No SSH credentials found");
                updateTableRow(server, "Offline", "N/A", "N/A", "No credentials");
            });
            return;
        }

        // PMTA Status
        String pmtaStatus = "Stopped";
        MetricCard.Status pmtaMetricStatus = MetricCard.Status.CRITICAL;
        try {
            SshConnectionService.CommandResult pmtaResult = sshConnectionService.executeSudoCommand(creds, "pmta status");
            if (pmtaResult.isSuccess() && pmtaResult.stdout != null &&
                    pmtaResult.stdout.toLowerCase().contains("running")) {
                pmtaStatus = "Running";
                pmtaMetricStatus = MetricCard.Status.NORMAL;
            }
        } catch (Exception e) {
            log.warn("Failed to get PMTA status for {}: {}", server.getDisplayName(), e.getMessage());
        }
        String finalPmtaStatus = pmtaStatus;
        MetricCard.Status finalPmtaMetricStatus = pmtaMetricStatus;

        // Queue Size
        String queueValue = "0";
        MetricCard.Status queueMetricStatus = MetricCard.Status.NORMAL;
        try {
            SshConnectionService.CommandResult queueResult = sshConnectionService.executeSudoCommand(creds, "pmta show counts");
            if (queueResult.isSuccess() && queueResult.stdout != null) {
                long queueCount = parseQueueCount(queueResult.stdout);
                queueValue = String.valueOf(queueCount);
                if (queueCount > 1000) {
                    queueMetricStatus = MetricCard.Status.CRITICAL;
                } else if (queueCount >= 100) {
                    queueMetricStatus = MetricCard.Status.WARNING;
                }
            }
        } catch (Exception e) {
            log.warn("Failed to get queue size for {}: {}", server.getDisplayName(), e.getMessage());
            queueValue = "Error";
            queueMetricStatus = MetricCard.Status.CRITICAL;
        }
        String finalQueueValue = queueValue;
        MetricCard.Status finalQueueStatus = queueMetricStatus;

        // CPU Usage
        String cpuValue = "--";
        MetricCard.Status cpuMetricStatus = MetricCard.Status.NORMAL;
        try {
            SshConnectionService.CommandResult cpuResult = sshConnectionService.executeCommand(creds,
                    "top -bn1 | grep 'Cpu(s)'");
            if (cpuResult.isSuccess() && cpuResult.stdout != null) {
                double cpuUsage = parseCpuUsage(cpuResult.stdout);
                cpuValue = String.format("%.1f%%", cpuUsage);
                if (cpuUsage > 90) {
                    cpuMetricStatus = MetricCard.Status.CRITICAL;
                } else if (cpuUsage >= 70) {
                    cpuMetricStatus = MetricCard.Status.WARNING;
                }
            }
        } catch (Exception e) {
            log.warn("Failed to get CPU usage for {}: {}", server.getDisplayName(), e.getMessage());
            cpuValue = "Error";
            cpuMetricStatus = MetricCard.Status.CRITICAL;
        }
        String finalCpuValue = cpuValue;
        MetricCard.Status finalCpuStatus = cpuMetricStatus;

        // Memory Usage
        String memValue = "--";
        MetricCard.Status memMetricStatus = MetricCard.Status.NORMAL;
        try {
            SshConnectionService.CommandResult memResult = sshConnectionService.executeCommand(creds, "free -m");
            if (memResult.isSuccess() && memResult.stdout != null) {
                double memUsage = parseMemoryUsage(memResult.stdout);
                memValue = String.format("%.1f%%", memUsage);
                if (memUsage > 90) {
                    memMetricStatus = MetricCard.Status.CRITICAL;
                } else if (memUsage >= 80) {
                    memMetricStatus = MetricCard.Status.WARNING;
                }
            }
        } catch (Exception e) {
            log.warn("Failed to get memory usage for {}: {}", server.getDisplayName(), e.getMessage());
            memValue = "Error";
            memMetricStatus = MetricCard.Status.CRITICAL;
        }
        String finalMemValue = memValue;
        MetricCard.Status finalMemStatus = memMetricStatus;

        // Disk Usage
        String diskValue = "--";
        MetricCard.Status diskMetricStatus = MetricCard.Status.NORMAL;
        try {
            SshConnectionService.CommandResult diskResult = sshConnectionService.executeCommand(creds, "df -h /");
            if (diskResult.isSuccess() && diskResult.stdout != null) {
                double diskUsage = parseDiskUsage(diskResult.stdout);
                diskValue = String.format("%.1f%%", diskUsage);
                if (diskUsage > 90) {
                    diskMetricStatus = MetricCard.Status.CRITICAL;
                } else if (diskUsage >= 80) {
                    diskMetricStatus = MetricCard.Status.WARNING;
                }
            }
        } catch (Exception e) {
            log.warn("Failed to get disk usage for {}: {}", server.getDisplayName(), e.getMessage());
            diskValue = "Error";
            diskMetricStatus = MetricCard.Status.CRITICAL;
        }
        String finalDiskValue = diskValue;
        MetricCard.Status finalDiskStatus = diskMetricStatus;

        // Uptime
        String uptimeValue = "--";
        try {
            SshConnectionService.CommandResult uptimeResult = sshConnectionService.executeCommand(creds, "uptime -p");
            if (uptimeResult.isSuccess() && uptimeResult.stdout != null) {
                uptimeValue = uptimeResult.stdout.trim();
                if (uptimeValue.startsWith("up ")) {
                    uptimeValue = uptimeValue.substring(3);
                }
            }
        } catch (Exception e) {
            log.warn("Failed to get uptime for {}: {}", server.getDisplayName(), e.getMessage());
            uptimeValue = "Error";
        }
        String finalUptimeValue = uptimeValue;

        // PMTA Version
        String pmtaVersion = "N/A";
        try {
            SshConnectionService.CommandResult versionResult = sshConnectionService.executeSudoCommand(creds, "pmta version");
            if (versionResult.isSuccess() && versionResult.stdout != null) {
                pmtaVersion = parsePmtaVersion(versionResult.stdout);
            }
        } catch (Exception e) {
            log.warn("Failed to get PMTA version for {}: {}", server.getDisplayName(), e.getMessage());
        }
        String finalPmtaVersion = pmtaVersion;

        // Determine online status
        boolean isOnline = "Running".equals(finalPmtaStatus) ||
                (finalPmtaMetricStatus != MetricCard.Status.CRITICAL && !"Error".equals(finalCpuValue));
        String onlineStatus = isOnline ? "Online" : "Offline";

        // Update UI on FX thread
        Platform.runLater(() -> {
            updateCard(sid, "pmta", finalPmtaStatus, finalPmtaMetricStatus, null);
            updateCard(sid, "queue", finalQueueValue, finalQueueStatus, null);
            updateCard(sid, "cpu", finalCpuValue, finalCpuStatus, null);
            updateCard(sid, "mem", finalMemValue, finalMemStatus, null);
            updateCard(sid, "disk", finalDiskValue, finalDiskStatus, null);
            updateCard(sid, "uptime", finalUptimeValue, MetricCard.Status.INFO, null);
            updateTableRow(server, onlineStatus, finalPmtaVersion, finalQueueValue, null);
        });
    }

    // ==================== SSH Credential Resolution ====================

    /**
     * Resolve SSH credentials for a server using the centralized resolver.
     */
    private Credentials.SshCredentials resolveSshCredentials(Server server) {
        return SshCredentialResolver.resolveCredentials(vaultService.getCurrentVault(), server);
    }

    private String resolveServerHost(Server server) {
        if (server.getSshHost() != null && !server.getSshHost().isBlank()) {
            return server.getSshHost();
        }
        if (server.getPrimaryPublicIp() != null && !server.getPrimaryPublicIp().isBlank()) {
            return server.getPrimaryPublicIp();
        }
        return server.getPublicDnsName();
    }

    // ==================== Parsing Methods ====================

    /**
     * Parse total queue count from `pmta show counts` output.
     * Looks for numeric values in the output representing total queued messages.
     */
    long parseQueueCount(String output) {
        if (output == null || output.isBlank()) return 0;
        long total = 0;
        for (String line : output.split("\n")) {
            String trimmed = line.trim();
            // Try to find lines with numeric counts (skip header lines)
            if (trimmed.isEmpty() || trimmed.startsWith("-") || trimmed.toLowerCase().contains("domain")) {
                continue;
            }
            String[] parts = trimmed.split("\\s+");
            for (int i = 1; i < parts.length; i++) {
                try {
                    long val = Long.parseLong(parts[i].replace(",", ""));
                    total += val;
                    break; // take the first numeric column per line
                } catch (NumberFormatException ignored) {
                    // not a number, keep scanning
                }
            }
        }
        return total;
    }

    /**
     * Parse CPU usage percentage from `top -bn1 | grep "Cpu(s)"` output.
     * Example: %Cpu(s):  3.1 us,  1.0 sy,  0.0 ni, 95.5 id, ...
     * CPU usage = 100 - idle
     */
    double parseCpuUsage(String output) {
        if (output == null || output.isBlank()) return 0;
        // Look for the idle percentage (before "id")
        String[] parts = output.split(",");
        for (String part : parts) {
            String trimmed = part.trim();
            if (trimmed.contains("id")) {
                String[] tokens = trimmed.split("\\s+");
                for (String token : tokens) {
                    try {
                        double idle = Double.parseDouble(token);
                        return 100.0 - idle;
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
        }
        return 0;
    }

    /**
     * Parse memory usage percentage from `free -m` output.
     * Example:
     *               total        used        free      shared  buff/cache   available
     * Mem:           7856        3500        1200         100        3156        4000
     */
    double parseMemoryUsage(String output) {
        if (output == null || output.isBlank()) return 0;
        for (String line : output.split("\n")) {
            if (line.trim().toLowerCase().startsWith("mem:")) {
                String[] parts = line.trim().split("\\s+");
                if (parts.length >= 3) {
                    try {
                        double total = Double.parseDouble(parts[1]);
                        double used = Double.parseDouble(parts[2]);
                        if (total > 0) {
                            return (used / total) * 100.0;
                        }
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
        }
        return 0;
    }

    /**
     * Parse disk usage percentage from `df -h /` output.
     * Example:
     * Filesystem      Size  Used Avail Use% Mounted on
     * /dev/sda1        50G   20G   28G  42% /
     */
    double parseDiskUsage(String output) {
        if (output == null || output.isBlank()) return 0;
        String[] lines = output.split("\n");
        for (int i = 1; i < lines.length; i++) {
            String line = lines[i].trim();
            if (line.isEmpty()) continue;
            String[] parts = line.split("\\s+");
            for (String part : parts) {
                if (part.endsWith("%")) {
                    try {
                        return Double.parseDouble(part.replace("%", ""));
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
        }
        return 0;
    }

    /**
     * Parse PMTA version string from `pmta version` output.
     */
    String parsePmtaVersion(String output) {
        if (output == null || output.isBlank()) return "N/A";
        String trimmed = output.trim();
        // Try to extract version number (e.g., "PowerMTA(TM) v5.0")
        for (String line : trimmed.split("\n")) {
            String lower = line.toLowerCase();
            if (lower.contains("powermta") || lower.contains("pmta") || lower.contains("version")) {
                return line.trim();
            }
        }
        // If single line, return it directly
        if (!trimmed.contains("\n")) {
            return trimmed;
        }
        return trimmed.split("\n")[0].trim();
    }

    // ==================== UI Update Helpers ====================

    private void updateCard(String serverId, String metric, String value,
                            MetricCard.Status status, String tooltipText) {
        MetricCard card = metricCards.get(serverId + ":" + metric);
        if (card != null) {
            card.setValue(value);
            card.setStatus(status);
            if (tooltipText != null) {
                card.setCardTooltip(tooltipText);
            }
        }
    }

    private void setCardError(String serverId, String metric, String value, String errorMessage) {
        MetricCard card = metricCards.get(serverId + ":" + metric);
        if (card != null) {
            card.setValue(value);
            card.setStatus(MetricCard.Status.CRITICAL);
            card.setCardTooltip(errorMessage);
        }
    }

    private void updateTableRow(Server server, String status, String pmtaVersion,
                                String queueCount, String errorMessage) {
        String timestamp = LocalDateTime.now().format(TIME_FORMATTER);
        String ip = resolveServerHost(server);
        if (ip == null) ip = "N/A";

        ServerHealthRow row = new ServerHealthRow(
                server.getDisplayName(),
                ip,
                pmtaVersion != null ? pmtaVersion : "N/A",
                status,
                queueCount != null ? queueCount : "N/A",
                timestamp
        );

        // Update existing row or add new
        boolean found = false;
        for (int i = 0; i < tableData.size(); i++) {
            if (tableData.get(i).serverName.equals(server.getDisplayName())) {
                tableData.set(i, row);
                found = true;
                break;
            }
        }
        if (!found) {
            tableData.add(row);
        }
    }

    // ==================== Auto-Refresh ====================

    private void startAutoRefresh() {
        stopAutoRefresh();
        double intervalSeconds = parseInterval(intervalCombo.getValue());
        autoRefreshTimeline = new Timeline(new KeyFrame(Duration.seconds(intervalSeconds), e -> refreshAll()));
        autoRefreshTimeline.setCycleCount(Timeline.INDEFINITE);
        autoRefreshTimeline.play();
        log.info("Auto-refresh started with interval: {}s", intervalSeconds);
    }

    private void stopAutoRefresh() {
        if (autoRefreshTimeline != null) {
            autoRefreshTimeline.stop();
            autoRefreshTimeline = null;
            log.info("Auto-refresh stopped");
        }
    }

    private double parseInterval(String intervalStr) {
        if (intervalStr == null) return 30;
        return switch (intervalStr) {
            case "15s" -> 15;
            case "30s" -> 30;
            case "60s" -> 60;
            case "5m" -> 300;
            default -> 30;
        };
    }

    // ==================== Data Model ====================

    /**
     * Row data for the server details table.
     */
    public static class ServerHealthRow {
        public final String serverName;
        public final String ipAddress;
        public final String pmtaVersion;
        public final String status;
        public final String queueCount;
        public final String lastChecked;

        public ServerHealthRow(String serverName, String ipAddress, String pmtaVersion,
                               String status, String queueCount, String lastChecked) {
            this.serverName = serverName;
            this.ipAddress = ipAddress;
            this.pmtaVersion = pmtaVersion;
            this.status = status;
            this.queueCount = queueCount;
            this.lastChecked = lastChecked;
        }
    }
}
