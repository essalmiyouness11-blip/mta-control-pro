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
import javafx.collections.transformation.FilteredList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.util.Duration;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.text.NumberFormat;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import com.agency.mtacontrol.service.ThreadPoolManager;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Standalone JavaFX VBox pane for real-time PMTA queue monitoring.
 * Connects to servers via SSH, runs {@code pmta show queues} and {@code pmta show counters},
 * and displays live queue data with operation tracking.
 */
public class PmtaQueueViewerPane extends VBox {

    private static final Logger log = LoggerFactory.getLogger(PmtaQueueViewerPane.class);
    private static final DateTimeFormatter TIME_FORMATTER = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final NumberFormat NUMBER_FORMAT = NumberFormat.getIntegerInstance();

    // Parsing patterns for pmta show queues output (supports PMTA 4.x and 5.x)
    private static final Pattern QUEUE_LINE_PATTERN = Pattern.compile(
            "^\\s*(?<vmtadomain>\\S+/\\S+)\\s+" +
            "(?:queued|q)=(?<queued>\\d+)\\s+" +
            "(?:active|act|a)=(?<active>\\d+)\\s+" +
            "(?:deferred|def|d)=(?<deferred>\\d+)" +
            "(?:\\s+(?:rate|r)=(?<rate>[\\d,]+)/h)?" +
            "(?:\\s+(?:status|st)=(?<status>\\S+))?" +
            "(?:\\s+(?:lastAttempt|last)=(?<last>\\S+))?" +
            "(?:\\s+(?:retryAfter|retry)=(?<retry>\\S+))?",
            Pattern.CASE_INSENSITIVE
    );

    // Alternative pattern for tabular format
    private static final Pattern QUEUE_TAB_PATTERN = Pattern.compile(
            "^\\s*(?<vmta>[\\w.-]+)\\s+(?<domain>[\\w.-]+)\\s+" +
            "(?<queued>\\d+)\\s+(?<active>\\d+)\\s+(?<deferred>\\d+)" +
            "(?:\\s+(?<rate>[\\d,]+))?" +
            "(?:\\s+(?<status>\\w+))?",
            Pattern.CASE_INSENSITIVE
    );

    // Counter parsing
    private static final Pattern RATE_PATTERN = Pattern.compile(
            "(?:deliveries|delivered|rcpt)\\s*[=:]\\s*(?<count>[\\d,]+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern BOUNCE_PATTERN = Pattern.compile(
            "(?:bounces?|bnc)\\s*[=:]\\s*(?<count>[\\d,]+)", Pattern.CASE_INSENSITIVE);

    private static final int AUTO_REFRESH_SECONDS = 15;

    private final VaultService vaultService;
    private final List<Server> allServers;
    private final SshConnectionService sshConnectionService;

    // Queue data
    private final ObservableList<QueueRecord> allQueueRecords = FXCollections.observableArrayList();
    private final FilteredList<QueueRecord> filteredRecords = new FilteredList<>(allQueueRecords, p -> true);

    // Summary metrics
    private MetricCard totalQueuedCard;
    private MetricCard activeConnsCard;
    private MetricCard deliveryRateCard;
    private MetricCard deferredCard;
    private MetricCard bouncedCard;
    private MetricCard serversCheckedCard;

    // Table
    private TableView<QueueRecord> queueTable;

    // Toolbar
    private ComboBox<String> serverFilterCombo;
    private ToggleButton autoRefreshToggle;
    private Button refreshButton;
    private Button flushButton;
    private Button pauseButton;
    private Button resumeButton;

    // Status bar
    private Label lastRefreshLabel;
    private Label statusLabel;
    private LocalDateTime lastRefreshTime;

    // Auto-refresh
    private Timeline autoRefreshTimeline;
    private Timeline countdownTimeline;
    private int countdownSeconds;

    // Content container for swap with empty state
    private VBox contentContainer;
    private StackPane mainStack;

    public PmtaQueueViewerPane(VaultService vaultService, List<Server> allServers) {
        super(AppTheme.SPACING_LG);
        this.vaultService = vaultService;
        this.allServers = allServers != null ? new ArrayList<>(allServers) : new ArrayList<>();
        this.sshConnectionService = new SshConnectionService();

        setPadding(new Insets(0));
        setStyle("-fx-background-color: " + AppTheme.bgPrimary() + ";");

        VBox outerContent = new VBox(AppTheme.SPACING_LG);
        outerContent.setPadding(new Insets(AppTheme.SPACING_XXL));

        buildHeader();
        buildSummaryCards();
        buildToolbar();
        // Move header, cards, toolbar from getChildren() into outerContent
        outerContent.getChildren().addAll(getChildren());
        getChildren().clear();

        mainStack = new StackPane();
        VBox.setVgrow(mainStack, Priority.ALWAYS);

        contentContainer = new VBox(AppTheme.SPACING_MD);
        VBox.setVgrow(contentContainer, Priority.ALWAYS);

        buildQueueTable();
        buildStatusBar();

        mainStack.getChildren().add(contentContainer);
        outerContent.getChildren().add(mainStack);

        ScrollPane scrollPane = new ScrollPane(outerContent);
        scrollPane.setFitToWidth(true);
        scrollPane.setFitToHeight(true);
        scrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scrollPane.setStyle("-fx-background-color: transparent;");
        getChildren().add(scrollPane);
        VBox.setVgrow(scrollPane, Priority.ALWAYS);

        // Initial refresh
        refreshQueues();
    }

    // ==================== Layout Building ====================

    private void buildHeader() {
        VBox headerBox = new VBox(AppTheme.SPACING_XS);
        headerBox.setPadding(new Insets(0, 0, AppTheme.SPACING_SM, 0));

        HBox titleRow = new HBox(AppTheme.SPACING_MD);
        titleRow.setAlignment(Pos.CENTER_LEFT);

        FontIcon icon = new FontIcon(FontAwesomeSolid.LAYER_GROUP);
        icon.setIconSize(AppTheme.ICON_XL);
        icon.setIconColor(Color.web(AppTheme.PRIMARY));

        Label titleLabel = new Label("PMTA Queue Viewer");
        titleLabel.setStyle(String.format(
                "-fx-font-size: %.0fpx; -fx-font-weight: %s; -fx-text-fill: %s;",
                AppTheme.FONT_XXXL, AppTheme.FONT_WEIGHT_BOLD, AppTheme.textPrimary()));

        titleRow.getChildren().addAll(icon, titleLabel);

        Label subtitleLabel = new Label("Real-time mail queue monitoring across all PMTA servers");
        subtitleLabel.setStyle(String.format(
                "-fx-font-size: %.0fpx; -fx-text-fill: %s;",
                AppTheme.FONT_BASE, AppTheme.textSecondary()));

        headerBox.getChildren().addAll(titleRow, subtitleLabel);
        getChildren().add(headerBox);
    }

    private void buildSummaryCards() {
        FlowPane cardsRow = new FlowPane(AppTheme.SPACING_MD, AppTheme.SPACING_MD);
        cardsRow.setAlignment(Pos.CENTER_LEFT);

        totalQueuedCard = new MetricCard("Total Queued", FontAwesomeSolid.ENVELOPE, "--", "across all servers");
        activeConnsCard = new MetricCard("Active Conns", FontAwesomeSolid.EXCHANGE_ALT, "--", "live connections");
        deliveryRateCard = new MetricCard("Delivery Rate", FontAwesomeSolid.TACHOMETER_ALT, "--", "messages/hour");
        deferredCard = new MetricCard("Deferred", FontAwesomeSolid.CLOCK, "--", "awaiting retry");
        bouncedCard = new MetricCard("Bounced 24h", FontAwesomeSolid.EXCLAMATION_TRIANGLE, "--", "last 24 hours");
        serversCheckedCard = new MetricCard("Servers Checked", FontAwesomeSolid.SERVER, "--", "reachable");

        for (MetricCard card : new MetricCard[]{totalQueuedCard, activeConnsCard, deliveryRateCard,
                deferredCard, bouncedCard, serversCheckedCard}) {
            card.setMinWidth(180);
            card.setPrefWidth(220);
            card.setMaxWidth(300);
        }

        cardsRow.getChildren().addAll(
                totalQueuedCard, activeConnsCard, deliveryRateCard,
                deferredCard, bouncedCard, serversCheckedCard);

        getChildren().add(cardsRow);
    }

    private void buildToolbar() {
        FlowPane toolbar = new FlowPane(AppTheme.SPACING_SM, AppTheme.SPACING_SM);
        toolbar.setAlignment(Pos.CENTER_LEFT);
        toolbar.setPadding(new Insets(AppTheme.SPACING_SM, AppTheme.SPACING_LG, AppTheme.SPACING_SM, AppTheme.SPACING_LG));
        toolbar.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-background-radius: " +
                AppTheme.RADIUS_XL + "; -fx-effect: " + AppTheme.SHADOW_SM + ";");

        // Server filter
        Label filterLabel = new Label("Server:");
        filterLabel.setStyle(String.format("-fx-font-size: %.0fpx; -fx-text-fill: %s; -fx-font-weight: %s;",
                AppTheme.FONT_SM, AppTheme.textSecondary(), AppTheme.FONT_WEIGHT_MEDIUM));

        serverFilterCombo = new ComboBox<>();
        serverFilterCombo.setPrefWidth(180);
        serverFilterCombo.getItems().add("All Servers");
        for (Server server : allServers) {
            serverFilterCombo.getItems().add(server.getDisplayName());
        }
        serverFilterCombo.getSelectionModel().selectFirst();
        serverFilterCombo.setOnAction(e -> applyServerFilter());

        // Refresh button
        refreshButton = new Button("Refresh");
        refreshButton.setGraphic(createIcon(FontAwesomeSolid.SYNC_ALT, AppTheme.ICON_SM));
        StyleUtils.applySecondaryButton(refreshButton);
        refreshButton.setOnAction(e -> refreshQueues());

        // Auto-refresh toggle
        autoRefreshToggle = new ToggleButton("Auto-refresh " + AUTO_REFRESH_SECONDS + "s");
        autoRefreshToggle.setGraphic(createIcon(FontAwesomeSolid.REDO, AppTheme.ICON_SM));
        autoRefreshToggle.getStyleClass().add("button");
        autoRefreshToggle.setOnAction(e -> toggleAutoRefresh());

        // Action buttons
        flushButton = new Button("Flush Domain");
        flushButton.setGraphic(createIcon(FontAwesomeSolid.TRASH_ALT, AppTheme.ICON_SM));
        StyleUtils.applyDangerButton(flushButton);
        flushButton.setOnAction(e -> flushSelectedDomain());
        flushButton.setDisable(true);

        pauseButton = new Button("Pause Domain");
        pauseButton.setGraphic(createIcon(FontAwesomeSolid.PAUSE, AppTheme.ICON_SM));
        StyleUtils.applySecondaryButton(pauseButton);
        pauseButton.setOnAction(e -> pauseSelectedDomain());
        pauseButton.setDisable(true);

        resumeButton = new Button("Resume Domain");
        resumeButton.setGraphic(createIcon(FontAwesomeSolid.PLAY, AppTheme.ICON_SM));
        StyleUtils.applySecondaryButton(resumeButton);
        resumeButton.setOnAction(e -> resumeSelectedDomain());
        resumeButton.setDisable(true);

        toolbar.getChildren().addAll(
                filterLabel, serverFilterCombo,
                refreshButton, autoRefreshToggle,
                flushButton, pauseButton, resumeButton);

        getChildren().add(toolbar);
    }

    private void buildQueueTable() {
        queueTable = new TableView<>(filteredRecords);
        queueTable.setPlaceholder(new Label("No queue data available"));
        queueTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_ALL_COLUMNS);
        VBox.setVgrow(queueTable, Priority.ALWAYS);
        queueTable.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-background-radius: " +
                AppTheme.RADIUS_XL + ";");

        // Server column
        TableColumn<QueueRecord, String> serverCol = new TableColumn<>("Server");
        serverCol.setCellValueFactory(data -> new SimpleStringProperty(data.getValue().server));
        serverCol.prefWidthProperty().bind(queueTable.widthProperty().multiply(0.12));

        // VMTA column
        TableColumn<QueueRecord, String> vmtaCol = new TableColumn<>("VMTA");
        vmtaCol.setCellValueFactory(data -> new SimpleStringProperty(data.getValue().vmta));
        vmtaCol.prefWidthProperty().bind(queueTable.widthProperty().multiply(0.12));

        // Domain column
        TableColumn<QueueRecord, String> domainCol = new TableColumn<>("Domain");
        domainCol.setCellValueFactory(data -> new SimpleStringProperty(data.getValue().domain));
        domainCol.prefWidthProperty().bind(queueTable.widthProperty().multiply(0.15));

        // Queued column with coloring
        TableColumn<QueueRecord, String> queuedCol = new TableColumn<>("Queued");
        queuedCol.setCellValueFactory(data -> new SimpleStringProperty(NUMBER_FORMAT.format(data.getValue().queued)));
        queuedCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setStyle("");
                } else {
                    setText(item);
                    QueueRecord record = getTableView().getItems().get(getIndex());
                    String color;
                    if (record.queued > 10000) {
                        color = AppTheme.DANGER;
                    } else if (record.queued > 1000) {
                        color = AppTheme.WARNING_DARK;
                    } else {
                        color = AppTheme.SUCCESS_DARK;
                    }
                    setStyle("-fx-text-fill: " + color + "; -fx-font-weight: bold; -fx-alignment: CENTER-RIGHT;");
                }
            }
        });
        queuedCol.prefWidthProperty().bind(queueTable.widthProperty().multiply(0.09));
        queuedCol.setComparator(Comparator.comparingInt(s -> parseFormattedInt(s)));

        // Active column
        TableColumn<QueueRecord, String> activeCol = new TableColumn<>("Active");
        activeCol.setCellValueFactory(data -> new SimpleStringProperty(NUMBER_FORMAT.format(data.getValue().active)));
        activeCol.prefWidthProperty().bind(queueTable.widthProperty().multiply(0.08));
        activeCol.setStyle("-fx-alignment: CENTER-RIGHT;");
        activeCol.setComparator(Comparator.comparingInt(s -> parseFormattedInt(s)));

        // Deferred column
        TableColumn<QueueRecord, String> deferredCol = new TableColumn<>("Deferred");
        deferredCol.setCellValueFactory(data -> new SimpleStringProperty(NUMBER_FORMAT.format(data.getValue().deferred)));
        deferredCol.prefWidthProperty().bind(queueTable.widthProperty().multiply(0.09));
        deferredCol.setStyle("-fx-alignment: CENTER-RIGHT;");
        deferredCol.setComparator(Comparator.comparingInt(s -> parseFormattedInt(s)));

        // Rate/hr column
        TableColumn<QueueRecord, String> rateCol = new TableColumn<>("Rate/hr");
        rateCol.setCellValueFactory(data -> new SimpleStringProperty(
                data.getValue().ratePerHour != null ? data.getValue().ratePerHour : "-"));
        rateCol.prefWidthProperty().bind(queueTable.widthProperty().multiply(0.08));
        rateCol.setStyle("-fx-alignment: CENTER-RIGHT;");

        // Status column with StatusBadge
        TableColumn<QueueRecord, String> statusCol = new TableColumn<>("Status");
        statusCol.setCellValueFactory(data -> new SimpleStringProperty(
                data.getValue().status != null ? data.getValue().status : "unknown"));
        statusCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setGraphic(null);
                    setText(null);
                } else {
                    StatusBadge badge = createStatusBadge(item);
                    setGraphic(badge);
                    setText(null);
                }
            }
        });
        statusCol.prefWidthProperty().bind(queueTable.widthProperty().multiply(0.09));

        // Last Attempt column
        TableColumn<QueueRecord, String> lastAttemptCol = new TableColumn<>("Last Attempt");
        lastAttemptCol.setCellValueFactory(data -> new SimpleStringProperty(
                data.getValue().lastAttempt != null ? data.getValue().lastAttempt : "-"));
        lastAttemptCol.prefWidthProperty().bind(queueTable.widthProperty().multiply(0.10));

        // Retry After column
        TableColumn<QueueRecord, String> retryCol = new TableColumn<>("Retry After");
        retryCol.setCellValueFactory(data -> new SimpleStringProperty(
                data.getValue().retryAfter != null ? data.getValue().retryAfter : "-"));
        retryCol.prefWidthProperty().bind(queueTable.widthProperty().multiply(0.09));

        queueTable.getColumns().addAll(
                serverCol, vmtaCol, domainCol, queuedCol,
                activeCol, deferredCol, rateCol, statusCol,
                lastAttemptCol, retryCol);

        // Selection listener to enable/disable action buttons
        queueTable.getSelectionModel().selectedItemProperty().addListener((obs, oldVal, newVal) -> {
            boolean hasSelection = newVal != null;
            flushButton.setDisable(!hasSelection);
            pauseButton.setDisable(!hasSelection);
            resumeButton.setDisable(!hasSelection);
        });

        // Right-click context menu
        ContextMenu contextMenu = new ContextMenu();

        MenuItem flushItem = new MenuItem("Flush Queue");
        flushItem.setGraphic(createIcon(FontAwesomeSolid.TRASH_ALT, AppTheme.ICON_SM));
        flushItem.setOnAction(e -> flushSelectedDomain());

        MenuItem pauseItem = new MenuItem("Pause Domain");
        pauseItem.setGraphic(createIcon(FontAwesomeSolid.PAUSE, AppTheme.ICON_SM));
        pauseItem.setOnAction(e -> pauseSelectedDomain());

        MenuItem resumeItem = new MenuItem("Resume Domain");
        resumeItem.setGraphic(createIcon(FontAwesomeSolid.PLAY, AppTheme.ICON_SM));
        resumeItem.setOnAction(e -> resumeSelectedDomain());

        MenuItem copyDomainItem = new MenuItem("Copy Domain");
        copyDomainItem.setGraphic(createIcon(FontAwesomeSolid.COPY, AppTheme.ICON_SM));
        copyDomainItem.setOnAction(e -> {
            QueueRecord selected = queueTable.getSelectionModel().getSelectedItem();
            if (selected != null) {
                ClipboardContent content = new ClipboardContent();
                content.putString(selected.domain);
                Clipboard.getSystemClipboard().setContent(content);
                ToastNotification.success("Domain copied: " + selected.domain);
            }
        });

        contextMenu.getItems().addAll(flushItem, pauseItem, resumeItem,
                new SeparatorMenuItem(), copyDomainItem);
        queueTable.setContextMenu(contextMenu);

        contentContainer.getChildren().add(queueTable);
    }

    private void buildStatusBar() {
        HBox statusBar = new HBox(AppTheme.SPACING_MD);
        statusBar.setAlignment(Pos.CENTER_LEFT);
        statusBar.setPadding(new Insets(AppTheme.SPACING_SM, AppTheme.SPACING_LG, AppTheme.SPACING_SM, AppTheme.SPACING_LG));
        statusBar.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-background-radius: " +
                AppTheme.RADIUS_LG + "; -fx-border-color: " + AppTheme.BORDER_LIGHT +
                "; -fx-border-radius: " + AppTheme.RADIUS_LG + "; -fx-border-width: 1;");

        FontIcon statusIcon = new FontIcon(FontAwesomeSolid.INFO_CIRCLE);
        statusIcon.setIconSize(AppTheme.ICON_SM);
        statusIcon.setIconColor(Color.web(AppTheme.textTertiary()));

        lastRefreshLabel = new Label("Last refreshed: never");
        lastRefreshLabel.setStyle(String.format("-fx-font-size: %.0fpx; -fx-text-fill: %s;",
                AppTheme.FONT_SM, AppTheme.textTertiary()));

        Separator sep = new Separator();
        sep.setOrientation(javafx.geometry.Orientation.VERTICAL);
        sep.setPrefHeight(16);

        statusLabel = new Label("Ready");
        statusLabel.setStyle(String.format("-fx-font-size: %.0fpx; -fx-text-fill: %s;",
                AppTheme.FONT_SM, AppTheme.textTertiary()));

        statusBar.getChildren().addAll(statusIcon, lastRefreshLabel, sep, statusLabel);
        contentContainer.getChildren().add(statusBar);

        // Timer to update "last refreshed" text
        Timeline refreshLabelTimer = new Timeline(new KeyFrame(Duration.seconds(1), e -> updateLastRefreshLabel()));
        refreshLabelTimer.setCycleCount(Timeline.INDEFINITE);
        refreshLabelTimer.play();
    }

    // ==================== Data Loading ====================

    private void refreshQueues() {
        refreshButton.setDisable(true);

        Vault vault = vaultService.getCurrentVault();
        if (vault == null) {
            showEmptyState("No vault available", "Please unlock or create a vault to scan PMTA queues.");
            refreshButton.setDisable(false);
            return;
        }

        List<ServerCredPair> serverCreds = new ArrayList<>();
        for (Server server : allServers) {
            Credentials.SshCredentials creds = findSshCredentials(server, vault);
            if (creds != null) {
                serverCreds.add(new ServerCredPair(server, creds));
            }
        }

        if (serverCreds.isEmpty()) {
            showEmptyState("No SSH credentials found",
                    "Add SSH credentials for your servers to enable queue monitoring.");
            refreshButton.setDisable(false);
            return;
        }

        hideEmptyState();

        int totalServers = serverCreds.size();
        AtomicInteger completed = new AtomicInteger(0);
        AtomicInteger reachableCount = new AtomicInteger(0);

        // Use holder to allow the lambda to reference the operation it belongs to
        final Operation[] opHolder = new Operation[1];

        opHolder[0] = OperationManager.getInstance().submit(
                "PMTA Queue Scan", OperationType.OTHER, () -> {
                    List<QueueRecord> allRecords = Collections.synchronizedList(new ArrayList<>());
                    Map<String, long[]> countersByServer = new ConcurrentHashMap<>();
                    Operation op = opHolder[0];
                    { int _r = 0; while (op == null && _r++ < 50) { try { Thread.sleep(10); } catch (InterruptedException ignored) {} op = opHolder[0]; } }
                    if (op == null) { log.error("Failed to obtain Operation reference"); return OperationResult.failure("Internal error"); }
                    final Operation operation = op;

                    List<CompletableFuture<Void>> futures = serverCreds.stream()
                            .map(pair -> CompletableFuture.runAsync(() -> {
                                try {
                                    String serverName = pair.server.getDisplayName();

                                    // Run pmta show queues
                                    SshConnectionService.CommandResult queuesResult =
                                            sshConnectionService.executeCommand(pair.credentials, "pmta show queues");

                                    if (queuesResult.isSuccess()) {
                                        List<QueueRecord> records = parseQueueOutput(queuesResult.stdout, serverName);
                                        allRecords.addAll(records);
                                        reachableCount.incrementAndGet();
                                        operation.logInfo("Loaded " + records.size() + " queue entries from " + serverName);
                                    } else {
                                        // Server unreachable or command failed
                                        QueueRecord unreachable = new QueueRecord();
                                        unreachable.server = serverName;
                                        unreachable.vmta = "-";
                                        unreachable.domain = "-";
                                        unreachable.status = "unreachable";
                                        allRecords.add(unreachable);
                                        operation.logInfo("Server unreachable: " + serverName);
                                    }

                                    // Run pmta show counters
                                    SshConnectionService.CommandResult countersResult =
                                            sshConnectionService.executeCommand(pair.credentials, "pmta show counters");

                                    if (countersResult.isSuccess()) {
                                        long[] counters = parseCounterOutput(countersResult.stdout);
                                        countersByServer.put(serverName, counters);
                                    }

                                } catch (Exception ex) {
                                    log.error("Failed to query PMTA on {}: {}", pair.server.getDisplayName(), ex.getMessage());
                                    QueueRecord errRecord = new QueueRecord();
                                    errRecord.server = pair.server.getDisplayName();
                                    errRecord.vmta = "-";
                                    errRecord.domain = "-";
                                    errRecord.status = "unreachable";
                                    allRecords.add(errRecord);
                                } finally {
                                    int done = completed.incrementAndGet();
                                    operation.setItemProgress(done, totalServers);
                                }
                            }, ThreadPoolManager.get().ioPool(), ThreadPoolManager.get().ioPool(), ThreadPoolManager.get().ioPool())
                            .collect(Collectors.toList());

                    CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).join();

                    // Update UI on FX thread
                    int reachable = reachableCount.get();
                    Platform.runLater(() -> {
                        allQueueRecords.setAll(allRecords);
                        updateSummaryCards(allRecords, countersByServer, reachable, totalServers);
                        lastRefreshTime = LocalDateTime.now();
                        updateLastRefreshLabel();
                        statusLabel.setText(reachable + " of " + totalServers + " servers checked");
                        refreshButton.setDisable(false);
                    });

                    return OperationResult.success(
                            "Scanned " + totalServers + " servers, " + allRecords.size() + " queue entries found");
                });

        Platform.runLater(() ->
                ToastNotification.info("Queue scan started for " + totalServers + " servers"));
    }

    // ==================== Parsing ====================

    private List<QueueRecord> parseQueueOutput(String output, String serverName) {
        List<QueueRecord> records = new ArrayList<>();
        if (output == null || output.isBlank()) {
            return records;
        }

        for (String line : output.split("\\R")) {
            line = line.trim();
            if (line.isEmpty() || line.startsWith("#") || line.startsWith("--") ||
                    line.toLowerCase().startsWith("vmta") || line.toLowerCase().startsWith("name")) {
                continue; // Skip headers and comments
            }

            QueueRecord record = tryParseSlashFormat(line, serverName);
            if (record == null) {
                record = tryParseTabFormat(line, serverName);
            }
            if (record != null) {
                records.add(record);
            }
        }
        return records;
    }

    private QueueRecord tryParseSlashFormat(String line, String serverName) {
        Matcher m = QUEUE_LINE_PATTERN.matcher(line);
        if (!m.find()) return null;

        QueueRecord record = new QueueRecord();
        record.server = serverName;

        String vmtaDomain = m.group("vmtadomain");
        int slashIdx = vmtaDomain.indexOf('/');
        if (slashIdx > 0) {
            record.vmta = vmtaDomain.substring(0, slashIdx);
            record.domain = vmtaDomain.substring(slashIdx + 1);
        } else {
            record.vmta = vmtaDomain;
            record.domain = "unknown";
        }

        record.queued = safeParseInt(m.group("queued"));
        record.active = safeParseInt(m.group("active"));
        record.deferred = safeParseInt(m.group("deferred"));
        record.ratePerHour = m.group("rate") != null ? m.group("rate") + "/h" : null;
        record.status = m.group("status") != null ? m.group("status").toLowerCase() : inferStatus(record);
        record.lastAttempt = m.group("last");
        record.retryAfter = m.group("retry");

        return record;
    }

    private QueueRecord tryParseTabFormat(String line, String serverName) {
        Matcher m = QUEUE_TAB_PATTERN.matcher(line);
        if (!m.find()) return null;

        QueueRecord record = new QueueRecord();
        record.server = serverName;
        record.vmta = m.group("vmta");
        record.domain = m.group("domain");
        record.queued = safeParseInt(m.group("queued"));
        record.active = safeParseInt(m.group("active"));
        record.deferred = safeParseInt(m.group("deferred"));
        record.ratePerHour = m.group("rate") != null ? m.group("rate") + "/h" : null;
        record.status = m.group("status") != null ? m.group("status").toLowerCase() : inferStatus(record);

        return record;
    }

    private long[] parseCounterOutput(String output) {
        long deliveryRate = 0;
        long bounceCount = 0;

        if (output == null || output.isBlank()) {
            return new long[]{deliveryRate, bounceCount};
        }

        Matcher rateMatcher = RATE_PATTERN.matcher(output);
        if (rateMatcher.find()) {
            deliveryRate = safeParseLong(rateMatcher.group("count"));
        }

        Matcher bounceMatcher = BOUNCE_PATTERN.matcher(output);
        if (bounceMatcher.find()) {
            bounceCount = safeParseLong(bounceMatcher.group("count"));
        }

        return new long[]{deliveryRate, bounceCount};
    }

    private String inferStatus(QueueRecord record) {
        if (record.deferred > 0 && record.active == 0) return "backoff";
        if (record.active > 0) return "active";
        if (record.queued == 0 && record.active == 0 && record.deferred == 0) return "idle";
        return "active";
    }

    // ==================== Summary Cards ====================

    private void updateSummaryCards(List<QueueRecord> records, Map<String, long[]> countersByServer,
                                    int reachable, int total) {
        long totalQueued = 0;
        long totalActive = 0;
        long totalDeferred = 0;

        for (QueueRecord r : records) {
            if (!"unreachable".equals(r.status)) {
                totalQueued += r.queued;
                totalActive += r.active;
                totalDeferred += r.deferred;
            }
        }

        long totalRate = 0;
        long totalBounced = 0;
        for (long[] counters : countersByServer.values()) {
            totalRate += counters[0];
            totalBounced += counters[1];
        }

        // Total Queued
        totalQueuedCard.setValue(NUMBER_FORMAT.format(totalQueued));
        if (totalQueued > 100000) {
            totalQueuedCard.setStatus(MetricCard.Status.CRITICAL);
        } else if (totalQueued > 10000) {
            totalQueuedCard.setStatus(MetricCard.Status.WARNING);
        } else {
            totalQueuedCard.setStatus(MetricCard.Status.NORMAL);
        }

        // Active Connections
        activeConnsCard.setValue(NUMBER_FORMAT.format(totalActive));
        activeConnsCard.setStatus(totalActive > 0 ? MetricCard.Status.NORMAL : MetricCard.Status.NEUTRAL);

        // Delivery Rate
        deliveryRateCard.setValue(NUMBER_FORMAT.format(totalRate) + "/hr");
        deliveryRateCard.setStatus(totalRate > 0 ? MetricCard.Status.NORMAL : MetricCard.Status.NEUTRAL);

        // Deferred
        deferredCard.setValue(NUMBER_FORMAT.format(totalDeferred));
        if (totalDeferred > 5000) {
            deferredCard.setStatus(MetricCard.Status.CRITICAL);
        } else if (totalDeferred > 0) {
            deferredCard.setStatus(MetricCard.Status.WARNING);
        } else {
            deferredCard.setStatus(MetricCard.Status.NORMAL);
        }

        // Bounced
        bouncedCard.setValue(NUMBER_FORMAT.format(totalBounced));
        if (totalBounced > 1000) {
            bouncedCard.setStatus(MetricCard.Status.CRITICAL);
        } else if (totalBounced > 100) {
            bouncedCard.setStatus(MetricCard.Status.WARNING);
        } else {
            bouncedCard.setStatus(MetricCard.Status.NORMAL);
        }

        // Servers Checked
        serversCheckedCard.setValue(reachable + "/" + total);
        if (reachable == total) {
            serversCheckedCard.setStatus(MetricCard.Status.NORMAL);
        } else if (reachable > 0) {
            serversCheckedCard.setStatus(MetricCard.Status.WARNING);
        } else {
            serversCheckedCard.setStatus(MetricCard.Status.CRITICAL);
        }
    }

    // ==================== Actions ====================

    private void flushSelectedDomain() {
        QueueRecord selected = queueTable.getSelectionModel().getSelectedItem();
        if (selected == null || "unreachable".equals(selected.status)) return;

        String target = selected.vmta + "/" + selected.domain;
        boolean confirmed = DialogUtils.showDangerConfirmation(
                "Flush Queue",
                "Flush all queued messages for " + selected.domain + "?",
                "This will permanently delete all " + NUMBER_FORMAT.format(selected.queued) +
                        " queued messages for " + target + " on server " + selected.server + ".",
                "Flush Queue");

        if (!confirmed) return;

        Server targetServer = findServerByName(selected.server);
        if (targetServer == null) return;

        Credentials.SshCredentials creds = findSshCredentials(targetServer, vaultService.getCurrentVault());
        if (creds == null) {
            ToastNotification.error("No SSH credentials for " + selected.server);
            return;
        }

        OperationManager.getInstance().submit("Flush Queue: " + target, OperationType.OTHER, () -> {
            SshConnectionService.CommandResult result =
                    sshConnectionService.executeCommand(creds, "pmta delete --queue=" + target);

            Platform.runLater(() -> {
                if (result.isSuccess()) {
                    ToastNotification.success("Queue flushed: " + target);
                    refreshQueues();
                } else {
                    ToastNotification.error("Failed to flush queue: " +
                            (result.error != null ? result.error : result.stderr));
                }
            });

            return result.isSuccess()
                    ? OperationResult.success("Flushed queue: " + target)
                    : OperationResult.failure("Failed to flush: " + target);
        });
    }

    private void pauseSelectedDomain() {
        QueueRecord selected = queueTable.getSelectionModel().getSelectedItem();
        if (selected == null || "unreachable".equals(selected.status)) return;

        Server targetServer = findServerByName(selected.server);
        if (targetServer == null) return;

        Credentials.SshCredentials creds = findSshCredentials(targetServer, vaultService.getCurrentVault());
        if (creds == null) {
            ToastNotification.error("No SSH credentials for " + selected.server);
            return;
        }

        String domain = selected.domain;
        OperationManager.getInstance().submit("Pause Domain: " + domain, OperationType.OTHER, () -> {
            SshConnectionService.CommandResult result =
                    sshConnectionService.executeCommand(creds, "pmta pause domain " + domain);

            Platform.runLater(() -> {
                if (result.isSuccess()) {
                    ToastNotification.success("Domain paused: " + domain);
                    refreshQueues();
                } else {
                    ToastNotification.error("Failed to pause domain: " +
                            (result.error != null ? result.error : result.stderr));
                }
            });

            return result.isSuccess()
                    ? OperationResult.success("Paused domain: " + domain)
                    : OperationResult.failure("Failed to pause: " + domain);
        });
    }

    private void resumeSelectedDomain() {
        QueueRecord selected = queueTable.getSelectionModel().getSelectedItem();
        if (selected == null || "unreachable".equals(selected.status)) return;

        Server targetServer = findServerByName(selected.server);
        if (targetServer == null) return;

        Credentials.SshCredentials creds = findSshCredentials(targetServer, vaultService.getCurrentVault());
        if (creds == null) {
            ToastNotification.error("No SSH credentials for " + selected.server);
            return;
        }

        String domain = selected.domain;
        OperationManager.getInstance().submit("Resume Domain: " + domain, OperationType.OTHER, () -> {
            SshConnectionService.CommandResult result =
                    sshConnectionService.executeCommand(creds, "pmta resume domain " + domain);

            Platform.runLater(() -> {
                if (result.isSuccess()) {
                    ToastNotification.success("Domain resumed: " + domain);
                    refreshQueues();
                } else {
                    ToastNotification.error("Failed to resume domain: " +
                            (result.error != null ? result.error : result.stderr));
                }
            });

            return result.isSuccess()
                    ? OperationResult.success("Resumed domain: " + domain)
                    : OperationResult.failure("Failed to resume: " + domain);
        });
    }

    // ==================== Auto-refresh ====================

    private void toggleAutoRefresh() {
        if (autoRefreshToggle.isSelected()) {
            startAutoRefresh();
        } else {
            stopAutoRefresh();
        }
    }

    private void startAutoRefresh() {
        stopAutoRefresh();

        countdownSeconds = AUTO_REFRESH_SECONDS;
        autoRefreshToggle.setText("Auto-refresh " + countdownSeconds + "s");

        // Countdown timer updates the button text every second
        countdownTimeline = new Timeline(new KeyFrame(Duration.seconds(1), e -> {
            countdownSeconds--;
            if (countdownSeconds <= 0) {
                countdownSeconds = AUTO_REFRESH_SECONDS;
            }
            autoRefreshToggle.setText("Auto-refresh " + countdownSeconds + "s");
        }));
        countdownTimeline.setCycleCount(Timeline.INDEFINITE);
        countdownTimeline.play();

        // Actual refresh timer
        autoRefreshTimeline = new Timeline(new KeyFrame(Duration.seconds(AUTO_REFRESH_SECONDS), e -> {
            refreshQueues();
            countdownSeconds = AUTO_REFRESH_SECONDS;
        }));
        autoRefreshTimeline.setCycleCount(Timeline.INDEFINITE);
        autoRefreshTimeline.play();
    }

    private void stopAutoRefresh() {
        if (autoRefreshTimeline != null) {
            autoRefreshTimeline.stop();
            autoRefreshTimeline = null;
        }
        if (countdownTimeline != null) {
            countdownTimeline.stop();
            countdownTimeline = null;
        }
        autoRefreshToggle.setText("Auto-refresh " + AUTO_REFRESH_SECONDS + "s");
    }

    // ==================== Filtering ====================

    private void applyServerFilter() {
        String selected = serverFilterCombo.getSelectionModel().getSelectedItem();
        if (selected == null || "All Servers".equals(selected)) {
            filteredRecords.setPredicate(r -> true);
        } else {
            filteredRecords.setPredicate(r -> selected.equals(r.server));
        }
    }

    // ==================== Credential Lookup ====================

    private Credentials.SshCredentials findSshCredentials(Server server, Vault vault) {
        return SshCredentialResolver.resolveCredentials(vault, server);
    }

    // ==================== Empty State ====================

    private void showEmptyState(String title, String description) {
        Platform.runLater(() -> {
            mainStack.getChildren().clear();
            EmptyState emptyState = new EmptyState(title, description, FontAwesomeSolid.INBOX);
            emptyState.setIconColor(AppTheme.WARNING);
            emptyState.addPrimaryAction("Refresh", this::refreshQueues);
            mainStack.getChildren().add(emptyState);
        });
    }

    private void hideEmptyState() {
        Platform.runLater(() -> {
            mainStack.getChildren().clear();
            mainStack.getChildren().add(contentContainer);
        });
    }

    // ==================== Status Bar Updates ====================

    private void updateLastRefreshLabel() {
        if (lastRefreshTime == null) {
            lastRefreshLabel.setText("Last refreshed: never");
            return;
        }
        long seconds = ChronoUnit.SECONDS.between(lastRefreshTime, LocalDateTime.now());
        String ago;
        if (seconds < 5) {
            ago = "just now";
        } else if (seconds < 60) {
            ago = seconds + "s ago";
        } else if (seconds < 3600) {
            ago = (seconds / 60) + "m ago";
        } else {
            ago = lastRefreshTime.format(TIME_FORMATTER);
        }
        lastRefreshLabel.setText("Last refreshed: " + ago);
    }

    // ==================== Helpers ====================

    private Server findServerByName(String displayName) {
        return allServers.stream()
                .filter(s -> displayName.equals(s.getDisplayName()))
                .findFirst()
                .orElse(null);
    }

    private StatusBadge createStatusBadge(String status) {
        return switch (status.toLowerCase()) {
            case "active" -> new StatusBadge("Active", StatusBadge.Status.SUCCESS, StatusBadge.Style.DOT);
            case "backoff" -> new StatusBadge("Backoff", StatusBadge.Status.WARNING, StatusBadge.Style.DOT);
            case "paused" -> new StatusBadge("Paused", StatusBadge.Status.DANGER, StatusBadge.Style.DOT);
            case "idle" -> new StatusBadge("Idle", StatusBadge.Status.NEUTRAL, StatusBadge.Style.DOT);
            case "unreachable" -> new StatusBadge("Unreachable", StatusBadge.Status.ERROR, StatusBadge.Style.DOT);
            default -> new StatusBadge(status, StatusBadge.Status.NEUTRAL, StatusBadge.Style.DOT);
        };
    }

    private FontIcon createIcon(FontAwesomeSolid icon, int size) {
        FontIcon fi = new FontIcon(icon);
        fi.setIconSize(size);
        return fi;
    }

    private static int safeParseInt(String s) {
        if (s == null || s.isBlank()) return 0;
        try {
            return Integer.parseInt(s.replace(",", "").trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static long safeParseLong(String s) {
        if (s == null || s.isBlank()) return 0;
        try {
            return Long.parseLong(s.replace(",", "").trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static int parseFormattedInt(String s) {
        if (s == null || s.isBlank() || "-".equals(s)) return 0;
        try {
            return Integer.parseInt(s.replace(",", "").trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    // ==================== Inner Classes ====================

    /**
     * Represents a single queue entry from a PMTA server.
     */
    private static class QueueRecord {
        String server;
        String vmta;
        String domain;
        int queued;
        int active;
        int deferred;
        String ratePerHour;
        String status;       // "active", "paused", "backoff", "idle", "unreachable"
        String lastAttempt;
        String retryAfter;
    }

    /**
     * Pairs a server with its SSH credentials for batch processing.
     */
    private static class ServerCredPair {
        final Server server;
        final Credentials.SshCredentials credentials;

        ServerCredPair(Server server, Credentials.SshCredentials credentials) {
            this.server = server;
            this.credentials = credentials;
        }
    }
}
