package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.model.Server;
import com.agency.mtacontrol.model.Vault;
import com.agency.mtacontrol.service.OperationManager;
import com.agency.mtacontrol.service.OperationManager.Operation;
import com.agency.mtacontrol.service.OperationManager.OperationStatus;
import com.agency.mtacontrol.service.OperationManager.OperationType;
import com.agency.mtacontrol.service.cloud.AWSClientFactory;
import com.agency.mtacontrol.service.cloud.SecondaryIPRenewalService;
import com.agency.mtacontrol.ui.components.execution.ExecutionConsole;
import com.agency.mtacontrol.ui.components.execution.ErrorSummaryPanel;
import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.application.Platform;
import javafx.beans.property.*;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.*;
import javafx.stage.Modality;
import javafx.stage.Stage;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Professional execution dialog for Renew/Release IP operations.
 * Shows per-instance progress, live logs, pause/resume/stop, and move-to-background support.
 */
public class IPOperationDialog extends Stage {

    private static final Logger log = LoggerFactory.getLogger(IPOperationDialog.class);

    // ==================== Mode ====================

    public enum Mode { RENEW, RELEASE }

    // ==================== Instance Status ====================

    public enum InstanceStatus {
        QUEUED("Queued", AppTheme.NEUTRAL),
        DISCOVERING("Discovering", AppTheme.INFO),
        RUNNING("Running", AppTheme.PRIMARY),
        COMPLETED("Completed", AppTheme.SUCCESS),
        FAILED("Failed", AppTheme.DANGER),
        SKIPPED("Skipped", AppTheme.NEUTRAL_LIGHT);

        final String label;
        final String color;

        InstanceStatus(String label, String color) {
            this.label = label;
            this.color = color;
        }
    }

    // ==================== Instance Queue Entry ====================

    public static class InstanceQueueEntry {
        private final Server server;
        private final String instanceId;
        private final String instanceName;

        private final ObjectProperty<InstanceStatus> status = new SimpleObjectProperty<>(InstanceStatus.QUEUED);
        private final StringProperty phase = new SimpleStringProperty("Waiting");
        private final DoubleProperty progress = new SimpleDoubleProperty(0);
        private final IntegerProperty totalIPs = new SimpleIntegerProperty(0);
        private final IntegerProperty completedIPs = new SimpleIntegerProperty(0);
        private final IntegerProperty errorCount = new SimpleIntegerProperty(0);

        private SecondaryIPRenewalService.RenewalResult result;
        private List<SecondaryIPRenewalService.SecondaryIPInfo> discoveredIPs;

        public InstanceQueueEntry(Server server) {
            this.server = server;
            this.instanceId = server.getId();
            this.instanceName = server.getDisplayName() != null && !server.getDisplayName().isEmpty()
                    ? server.getDisplayName() : server.getId();
        }

        public Server getServer() { return server; }
        public String getInstanceId() { return instanceId; }
        public String getInstanceName() { return instanceName; }

        public InstanceStatus getStatus() { return status.get(); }
        public ObjectProperty<InstanceStatus> statusProperty() { return status; }
        public void setStatus(InstanceStatus s) { Platform.runLater(() -> status.set(s)); }

        public String getPhase() { return phase.get(); }
        public StringProperty phaseProperty() { return phase; }
        public void setPhase(String p) { Platform.runLater(() -> phase.set(p)); }

        public double getProgress() { return progress.get(); }
        public DoubleProperty progressProperty() { return progress; }
        public void setProgress(double p) { Platform.runLater(() -> progress.set(p)); }

        public int getTotalIPs() { return totalIPs.get(); }
        public IntegerProperty totalIPsProperty() { return totalIPs; }
        public void setTotalIPs(int n) { Platform.runLater(() -> totalIPs.set(n)); }

        public int getCompletedIPs() { return completedIPs.get(); }
        public IntegerProperty completedIPsProperty() { return completedIPs; }
        public void setCompletedIPs(int n) { Platform.runLater(() -> completedIPs.set(n)); }

        public int getErrorCount() { return errorCount.get(); }
        public IntegerProperty errorCountProperty() { return errorCount; }
        public void setErrorCount(int n) { Platform.runLater(() -> errorCount.set(n)); }
    }

    // ==================== Fields ====================

    private final Mode mode;
    private final AWSClientFactory clientFactory;
    private final Vault.Settings settings;
    private final Semaphore globalRateLimiter;

    private final ObservableList<InstanceQueueEntry> instanceQueue = FXCollections.observableArrayList();

    // Resilience controller
    private com.agency.mtacontrol.service.resilience.ResilientOperationController<String> resilienceController;

    // Execution state
    private volatile boolean isRunning = false;
    private volatile boolean isPaused = false;
    private volatile boolean stopRequested = false;
    private Thread orchestratorThread;
    private final java.util.concurrent.ConcurrentHashMap<String, SecondaryIPRenewalService> activeServices = new java.util.concurrent.ConcurrentHashMap<>();
    private final Object pauseLock = new Object();

    // UI components
    private TableView<InstanceQueueEntry> instanceTable;
    private ProgressBar overallProgressBar;
    private Label overallStatsLabel;
    private ExecutionConsole executionConsole;
    private ErrorSummaryPanel errorSummaryPanel;
    private Button pauseBtn, stopBtn, moveToBackgroundBtn, closeBtn;
    private Button retryFailedBtn, copyResultsBtn;
    private HBox runtimeButtons, completionButtons;
    private VBox completionSummary;

    // Aggregate tracking
    private final AtomicInteger totalIPsAll = new AtomicInteger(0);
    private final AtomicInteger completedIPsAll = new AtomicInteger(0);
    private final AtomicInteger failedIPsAll = new AtomicInteger(0);
    private long startTimeMs;

    // Background operation reference (set when moved to background)
    private volatile Operation backgroundOperation;

    // Elapsed time tracker
    private javafx.animation.Timeline elapsedTimer;

    // ==================== Constructor ====================

    public IPOperationDialog(Mode mode, List<Server> selectedServers,
                             AWSClientFactory clientFactory, Vault.Settings settings) {
        this.mode = mode;
        this.clientFactory = clientFactory;
        this.settings = settings;

        int maxConcurrent = (settings != null) ? settings.getGlobalMaxConcurrentAwsCalls() : 15;
        this.globalRateLimiter = new Semaphore(maxConcurrent);

        for (Server s : selectedServers) {
            instanceQueue.add(new InstanceQueueEntry(s));
        }

        initModality(Modality.NONE);
        setTitle(mode == Mode.RENEW ? "Renew IPs" : "Release IPs");
        setMinWidth(900);
        setMinHeight(650);
        setWidth(1000);
        setHeight(720);

        buildUI();

        // Intercept close during execution
        setOnCloseRequest(e -> {
            if (isRunning) {
                e.consume();
                handleCloseWhileRunning();
            } else {
                stopElapsedTimer();
            }
        });

        // Start execution automatically
        Platform.runLater(this::startExecution);
    }

    // ==================== UI Construction ====================

    private void buildUI() {
        BorderPane root = new BorderPane();
        root.setStyle("-fx-background-color: " + AppTheme.bgPrimary() + ";");

        // --- Header ---
        root.setTop(buildHeader());

        // --- Center: SplitPane with table + console ---
        SplitPane splitPane = new SplitPane();
        splitPane.setOrientation(javafx.geometry.Orientation.VERTICAL);
        splitPane.setDividerPositions(0.4);

        VBox topSection = new VBox(8);
        topSection.setPadding(new Insets(8, 16, 8, 16));

        instanceTable = buildInstanceTable();
        VBox.setVgrow(instanceTable, Priority.ALWAYS);
        instanceTable.setPrefHeight(200);

        HBox overallProgressBox = buildOverallProgress();

        topSection.getChildren().addAll(instanceTable, overallProgressBox);

        VBox bottomSection = new VBox(0);
        executionConsole = new ExecutionConsole(250);
        VBox.setVgrow(executionConsole, Priority.ALWAYS);
        errorSummaryPanel = new ErrorSummaryPanel();

        bottomSection.getChildren().addAll(executionConsole, errorSummaryPanel);
        VBox.setVgrow(bottomSection, Priority.ALWAYS);

        splitPane.getItems().addAll(topSection, bottomSection);
        root.setCenter(splitPane);

        // --- Bottom: Action Buttons ---
        root.setBottom(buildActionButtons());

        Scene scene = new Scene(root);
        setScene(scene);
    }

    private HBox buildHeader() {
        String title = mode == Mode.RENEW
                ? "Renewing IPs for " + instanceQueue.size() + " instance(s)"
                : "Releasing IPs for " + instanceQueue.size() + " instance(s)";

        FontIcon icon = new FontIcon(mode == Mode.RENEW ? FontAwesomeSolid.SYNC_ALT : FontAwesomeSolid.TRASH_ALT);
        icon.setIconSize(18);
        icon.setIconColor(javafx.scene.paint.Color.web(AppTheme.PRIMARY));

        Label titleLabel = new Label(title);
        titleLabel.setStyle("-fx-font-size: 16px; -fx-font-weight: 600; -fx-text-fill: " + AppTheme.textPrimary() + ";");

        int maxConcurrent = (settings != null) ? settings.getGlobalMaxConcurrentAwsCalls() : 15;
        Label subtitleLabel = new Label("Parallel processing | Max " + maxConcurrent + " concurrent AWS calls");
        subtitleLabel.setStyle("-fx-font-size: 12px; -fx-text-fill: " + AppTheme.textSecondary() + ";");

        VBox titleBox = new VBox(2, titleLabel, subtitleLabel);

        HBox header = new HBox(12, icon, titleBox);
        header.setAlignment(Pos.CENTER_LEFT);
        header.setStyle("-fx-background-color: " + AppTheme.bgSecondary() + "; -fx-border-color: " + AppTheme.border() + "; -fx-border-width: 0 0 1 0; -fx-padding: 16 24;");

        return header;
    }

    @SuppressWarnings("unchecked")
    private TableView<InstanceQueueEntry> buildInstanceTable() {
        TableView<InstanceQueueEntry> table = new TableView<>(instanceQueue);
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setStyle("-fx-font-size: 12px;");

        // # column
        TableColumn<InstanceQueueEntry, Number> numCol = new TableColumn<>("#");
        numCol.setCellValueFactory(cd -> new SimpleIntegerProperty(instanceQueue.indexOf(cd.getValue()) + 1));
        numCol.setPrefWidth(40);
        numCol.setMaxWidth(50);
        numCol.setStyle("-fx-alignment: CENTER;");

        // Instance column
        TableColumn<InstanceQueueEntry, String> nameCol = new TableColumn<>("Instance");
        nameCol.setCellValueFactory(cd -> new SimpleStringProperty(cd.getValue().getInstanceName()));
        nameCol.setPrefWidth(180);
        nameCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setGraphic(null);
                } else {
                    InstanceQueueEntry entry = getTableView().getItems().get(getIndex());
                    Label name = new Label(item);
                    name.setStyle("-fx-font-weight: bold; -fx-font-size: 12px;");
                    Label id = new Label(entry.getInstanceId());
                    id.setStyle("-fx-font-size: 10px; -fx-text-fill: " + AppTheme.textSecondary() + ";");
                    VBox box = new VBox(1, name, id);
                    setGraphic(box);
                }
            }
        });

        // Status column
        TableColumn<InstanceQueueEntry, InstanceStatus> statusCol = new TableColumn<>("Status");
        statusCol.setCellValueFactory(cd -> cd.getValue().statusProperty());
        statusCol.setPrefWidth(100);
        statusCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(InstanceStatus item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setGraphic(null);
                    setText(null);
                } else {
                    Label badge = new Label(item.label);
                    badge.setStyle(
                        "-fx-background-color: " + item.color + "22;" +
                        "-fx-text-fill: " + item.color + ";" +
                        "-fx-padding: 2 8 2 8;" +
                        "-fx-background-radius: 10;" +
                        "-fx-font-size: 11px; -fx-font-weight: bold;"
                    );
                    setGraphic(badge);
                }
            }
        });

        // Phase column
        TableColumn<InstanceQueueEntry, String> phaseCol = new TableColumn<>("Phase");
        phaseCol.setCellValueFactory(cd -> cd.getValue().phaseProperty());
        phaseCol.setPrefWidth(120);

        // Progress column
        TableColumn<InstanceQueueEntry, Number> progressCol = new TableColumn<>("Progress");
        progressCol.setCellValueFactory(cd -> cd.getValue().progressProperty());
        progressCol.setPrefWidth(140);
        progressCol.setCellFactory(col -> new TableCell<>() {
            private final ProgressBar bar = new ProgressBar(0);
            private final Label pctLabel = new Label("0%");
            private final StackPane stack = new StackPane(bar, pctLabel);
            {
                bar.setMaxWidth(Double.MAX_VALUE);
                bar.setPrefHeight(18);
                pctLabel.setStyle("-fx-font-size: 10px; -fx-font-weight: bold;");
                HBox.setHgrow(bar, Priority.ALWAYS);
                stack.setAlignment(Pos.CENTER);
            }

            @Override
            protected void updateItem(Number item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setGraphic(null);
                } else {
                    double val = item.doubleValue();
                    bar.setProgress(val / 100.0);
                    pctLabel.setText(String.format("%.0f%%", val));

                    InstanceQueueEntry entry = getTableView().getItems().get(getIndex());
                    String barColor;
                    switch (entry.getStatus()) {
                        case COMPLETED -> barColor = AppTheme.SUCCESS;
                        case FAILED -> barColor = AppTheme.DANGER;
                        case RUNNING -> barColor = AppTheme.PRIMARY;
                        default -> barColor = AppTheme.NEUTRAL_LIGHT;
                    }
                    bar.setStyle("-fx-accent: " + barColor + ";");
                    setGraphic(stack);
                }
            }
        });

        // IPs column
        TableColumn<InstanceQueueEntry, String> ipsCol = new TableColumn<>("IPs");
        ipsCol.setCellValueFactory(cd -> {
            InstanceQueueEntry e = cd.getValue();
            return javafx.beans.binding.Bindings.createStringBinding(
                () -> e.getCompletedIPs() + "/" + e.getTotalIPs(),
                e.completedIPsProperty(), e.totalIPsProperty()
            );
        });
        ipsCol.setPrefWidth(60);
        ipsCol.setStyle("-fx-alignment: CENTER;");

        // Errors column
        TableColumn<InstanceQueueEntry, Number> errCol = new TableColumn<>("Errors");
        errCol.setCellValueFactory(cd -> cd.getValue().errorCountProperty());
        errCol.setPrefWidth(60);
        errCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(Number item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setStyle("");
                } else {
                    int val = item.intValue();
                    setText(String.valueOf(val));
                    setStyle("-fx-alignment: CENTER; " +
                        (val > 0 ? "-fx-text-fill: " + AppTheme.DANGER + "; -fx-font-weight: bold;" : ""));
                }
            }
        });

        table.getColumns().addAll(numCol, nameCol, statusCol, phaseCol, progressCol, ipsCol, errCol);
        return table;
    }

    private HBox buildOverallProgress() {
        overallProgressBar = new ProgressBar(0);
        overallProgressBar.setPrefHeight(22);
        overallProgressBar.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(overallProgressBar, Priority.ALWAYS);
        overallProgressBar.setStyle("-fx-accent: " + AppTheme.PRIMARY + ";");

        overallStatsLabel = new Label("0% | 0/0 IPs | Elapsed: 0:00");
        overallStatsLabel.setStyle("-fx-font-size: 12px; -fx-text-fill: " + AppTheme.textSecondary() + "; -fx-min-width: 280;");

        HBox box = new HBox(12, overallProgressBar, overallStatsLabel);
        box.setAlignment(Pos.CENTER_LEFT);
        box.setPadding(new Insets(4, 0, 4, 0));
        return box;
    }

    private VBox buildActionButtons() {
        // Runtime buttons
        pauseBtn = createActionButton("Pause", FontAwesomeSolid.PAUSE, AppTheme.WARNING);
        pauseBtn.setOnAction(e -> togglePause());

        stopBtn = createActionButton("Stop", FontAwesomeSolid.STOP, AppTheme.DANGER);
        stopBtn.setOnAction(e -> confirmStop());

        moveToBackgroundBtn = createActionButton("Move to Background", FontAwesomeSolid.WINDOW_MINIMIZE, AppTheme.INFO);
        moveToBackgroundBtn.setOnAction(e -> moveToBackground());

        runtimeButtons = new HBox(8, pauseBtn, stopBtn, moveToBackgroundBtn);
        runtimeButtons.setAlignment(Pos.CENTER_LEFT);

        // Completion buttons
        copyResultsBtn = createActionButton("Copy Results", FontAwesomeSolid.COPY, AppTheme.NEUTRAL);
        copyResultsBtn.setOnAction(e -> copyResults());

        retryFailedBtn = createActionButton("Retry Failed", FontAwesomeSolid.REDO, AppTheme.WARNING);
        retryFailedBtn.setOnAction(e -> retryFailed());

        closeBtn = createActionButton("Close", FontAwesomeSolid.TIMES, AppTheme.NEUTRAL_DARK);
        closeBtn.setStyle(
            "-fx-background-color: transparent;" +
            "-fx-text-fill: " + AppTheme.textSecondary() + ";" +
            "-fx-font-size: 12px; -fx-font-weight: bold;" +
            "-fx-padding: 6 14 6 14;" +
            "-fx-background-radius: 4;" +
            "-fx-cursor: hand;"
        );
        ((FontIcon) closeBtn.getGraphic()).setIconColor(javafx.scene.paint.Color.web(AppTheme.textSecondary()));
        closeBtn.setOnAction(e -> { if (resilienceController != null) resilienceController.dispose(); stopElapsedTimer(); close(); });

        completionButtons = new HBox(8, copyResultsBtn, retryFailedBtn, closeBtn);
        completionButtons.setAlignment(Pos.CENTER_RIGHT);
        completionButtons.setVisible(false);
        completionButtons.setManaged(false);

        // Completion summary (hidden initially)
        completionSummary = new VBox(8);
        completionSummary.setVisible(false);
        completionSummary.setManaged(false);
        completionSummary.setPadding(new Insets(8, 0, 0, 0));

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        HBox buttonBar = new HBox(8, runtimeButtons, spacer, completionButtons);
        buttonBar.setAlignment(Pos.CENTER);
        buttonBar.setPadding(new Insets(12, 16, 12, 16));
        buttonBar.setStyle("-fx-background-color: " + AppTheme.bgSecondary() + "; " +
                "-fx-border-color: " + AppTheme.border() + "; -fx-border-width: 1 0 0 0;");

        VBox bottom = new VBox(0, completionSummary, buttonBar);
        return bottom;
    }

    private Button createActionButton(String text, FontAwesomeSolid iconType, String color) {
        FontIcon icon = new FontIcon(iconType);
        icon.setIconSize(14);
        Button btn = new Button(text, icon);
        btn.setStyle(
            "-fx-background-color: " + color + ";" +
            "-fx-text-fill: white;" +
            "-fx-font-size: 12px; -fx-font-weight: bold;" +
            "-fx-padding: 6 14 6 14;" +
            "-fx-background-radius: 4;" +
            "-fx-cursor: hand;"
        );
        btn.setOnMouseEntered(e -> btn.setOpacity(0.85));
        btn.setOnMouseExited(e -> btn.setOpacity(1.0));
        return btn;
    }

    // ==================== Execution ====================

    private void startExecution() {
        isRunning = true;
        stopRequested = false;
        startTimeMs = System.currentTimeMillis();
        startElapsedTimer();

        resilienceController = new com.agency.mtacontrol.service.resilience.ResilientOperationController<>("IP Operation");
        resilienceController.setStatusCallback(msg -> Platform.runLater(() -> executionConsole.appendInfo(msg)));
        resilienceController.addEventHandler(event -> Platform.runLater(() -> {
            if (event == com.agency.mtacontrol.service.resilience.ResilientOperationController.ExecutionEvent.NETWORK_DOWN
                    || event == com.agency.mtacontrol.service.resilience.ResilientOperationController.ExecutionEvent.PAUSED) {
                // Auto-paused — update button to show "Resume"
                isPaused = true;
                pauseBtn.setText("Resume");
                ((FontIcon) pauseBtn.getGraphic()).setIconCode(FontAwesomeSolid.PLAY);
            } else if (event == com.agency.mtacontrol.service.resilience.ResilientOperationController.ExecutionEvent.NETWORK_RESTORED
                    || event == com.agency.mtacontrol.service.resilience.ResilientOperationController.ExecutionEvent.RESUMED) {
                // Auto-resumed — update button back to "Pause"
                isPaused = false;
                pauseBtn.setText("Pause");
                ((FontIcon) pauseBtn.getGraphic()).setIconCode(FontAwesomeSolid.PAUSE);
            }
        }));
        resilienceController.start();

        String modeLabel = mode == Mode.RENEW ? "renewal" : "release";
        executionConsole.appendPhase("Starting parallel IP " + modeLabel + " for " + instanceQueue.size() + " instance(s)");

        orchestratorThread = new Thread(() -> {
            try {
                // Network check before starting
                if (!ensureNetworkAvailable()) { stopRequested = true; return; }

                // Run ALL instances in parallel — the global semaphore controls AWS rate limiting
                java.util.concurrent.ExecutorService executor =
                        java.util.concurrent.Executors.newFixedThreadPool(Math.min(instanceQueue.size(), 10));
                List<java.util.concurrent.Future<?>> futures = new ArrayList<>();

                for (int i = 0; i < instanceQueue.size(); i++) {
                    final InstanceQueueEntry entry = instanceQueue.get(i);
                    futures.add(executor.submit(() -> {
                        try {
                            if (stopRequested) return;
                            checkPauseBetweenInstances();
                            if (stopRequested) return;
                            processInstance(entry);
                        } catch (Exception ex) {
                            log.error("Instance {} error", entry.getInstanceName(), ex);
                            entry.setStatus(InstanceStatus.FAILED);
                            entry.setPhase("Error");
                            Platform.runLater(() -> executionConsole.appendError(
                                    "[" + entry.getInstanceName() + "] " + ex.getMessage()));
                        }
                    }));
                }

                // Wait for all instances to complete
                for (java.util.concurrent.Future<?> f : futures) {
                    try {
                        f.get();
                    } catch (Exception ex) {
                        log.error("Future error", ex);
                    }
                }

                executor.shutdown();
            } catch (Exception ex) {
                log.error("Orchestrator error", ex);
                Platform.runLater(() -> executionConsole.appendError("Orchestrator error: " + ex.getMessage()));
            } finally {
                isRunning = false;
                Platform.runLater(this::showCompletionState);
            }
        }, "ip-operation-orchestrator");
        orchestratorThread.setDaemon(true);
        orchestratorThread.start();
    }

    private void processInstance(InstanceQueueEntry entry) {
        String name = entry.getInstanceName();
        Platform.runLater(() -> executionConsole.appendPhase("Instance: " + name + " (" + entry.getInstanceId() + ")"));

        // Phase 1: Discover IPs
        entry.setStatus(InstanceStatus.DISCOVERING);
        entry.setPhase("Discovering...");

        SecondaryIPRenewalService service = new SecondaryIPRenewalService(clientFactory);
        service.withExternalRateLimiter(globalRateLimiter);

        if (settings != null) {
            service.withMaxConcurrentOperations(settings.getRenewalMaxConcurrentOps())
                   .withBatchDelaySeconds(settings.getRenewalBatchDelaySeconds())
                   .withReleaseWaitSeconds(settings.getRenewalReleaseWaitSeconds())
                   .withPropagationDelaySeconds(settings.getRenewalDnsPropagationSeconds())
                   .withRetryAttempts(settings.getRenewalRetryAttempts())
                   .withRetryDelaySeconds(settings.getRenewalRetryDelaySeconds())
                   .withExponentialBackoff(true);
        }

        activeServices.put(entry.getInstanceId(), service);

        try {
            List<SecondaryIPRenewalService.SecondaryIPInfo> ips =
                    service.discoverSecondaryIPs(List.of(entry.getInstanceId()));

            if (ips.isEmpty()) {
                entry.setStatus(InstanceStatus.SKIPPED);
                entry.setPhase("No IPs found");
                Platform.runLater(() -> executionConsole.appendWarning("[" + name + "] No secondary IPs found — skipping"));
                return;
            }

            entry.discoveredIPs = ips;
            entry.setTotalIPs(ips.size());
            totalIPsAll.addAndGet(ips.size());

            Platform.runLater(() -> {
                executionConsole.appendInfo("[" + name + "] Discovered " + ips.size() + " secondary IP(s)");
                updateOverallProgress();
            });

            // Phase 2: Execute operation
            entry.setStatus(InstanceStatus.RUNNING);
            entry.setPhase("Starting...");

            SecondaryIPRenewalService.ProgressCallback callback = (pct, msg) -> {
                boolean statusOnly = msg.startsWith("\r");
                String display = statusOnly ? msg.substring(1) : msg;

                // Update entry progress
                if (pct >= 0) entry.setProgress(pct);
                entry.setPhase(extractPhase(display));

                // Log to console (prefixed with instance name)
                if (!statusOnly) {
                    Platform.runLater(() -> executionConsole.appendInfo("[" + name + "] " + display));
                }

                // Update background operation if moved to background
                if (backgroundOperation != null) {
                    double overall = calculateOverallProgress(entry, pct);
                    backgroundOperation.setProgress(overall);
                    backgroundOperation.setMessage("[" + name + "] " + display);
                    if (!statusOnly) {
                        backgroundOperation.addLog("[" + name + "] " + display);
                    }
                    if (backgroundOperation.isCancellationRequested()) {
                        stopRequested = true;
                        service.requestStop();
                    }
                }

                // Update overall progress
                Platform.runLater(this::updateOverallProgress);

                // Check for stop
                if (stopRequested) {
                    service.requestStop();
                }
            };

            if (stopRequested) {
                entry.setStatus(InstanceStatus.SKIPPED);
                entry.setPhase("Stopped");
                return;
            }

            SecondaryIPRenewalService.RenewalResult result;
            if (mode == Mode.RENEW) {
                result = service.renewSecondaryIPs(ips, (SecondaryIPRenewalService.RdnsConfiguration) null, callback);
            } else {
                result = service.releaseSecondaryIPs(ips, (SecondaryIPRenewalService.RdnsConfiguration) null, callback);
            }

            entry.result = result;

            // Update counts
            if (result != null) {
                entry.setCompletedIPs(result.successCount);
                completedIPsAll.addAndGet(result.successCount);

                int failed = result.failedCount;
                if (failed > 0) {
                    entry.setErrorCount(failed);
                    failedIPsAll.addAndGet(failed);
                }

                // Log per-IP errors
                if (result.details != null) {
                    for (SecondaryIPRenewalService.IPRenewalDetail detail : result.details) {
                        if (!detail.success && detail.error != null) {
                            String errMsg = "[" + name + "] " + detail.privateIp + ": " + detail.error;
                            Platform.runLater(() -> {
                                executionConsole.appendError(errMsg);
                                errorSummaryPanel.addError(detail.error, name + " / " + detail.privateIp);
                            });
                            if (backgroundOperation != null) {
                                backgroundOperation.addError(errMsg);
                            }
                        }
                    }
                }

                if (result.success) {
                    entry.setStatus(InstanceStatus.COMPLETED);
                    entry.setPhase("Complete");
                    entry.setProgress(100);
                    String summary = name + ": " + (mode == Mode.RENEW ? "Renewed " : "Released ") +
                            result.successCount + "/" + result.totalIps + " IPs";
                    Platform.runLater(() -> executionConsole.appendSuccess(summary));
                } else {
                    entry.setStatus(result.stopped ? InstanceStatus.SKIPPED : InstanceStatus.FAILED);
                    entry.setPhase(result.stopped ? "Stopped" : "Failed");
                    String summary = name + ": " + result.message;
                    Platform.runLater(() -> {
                        if (result.stopped) {
                            executionConsole.appendWarning(summary);
                        } else {
                            executionConsole.appendError(summary);
                        }
                    });
                }
            }

        } catch (Exception ex) {
            // Network error — pause instead of marking as failed
            if (com.agency.mtacontrol.service.cloud.AWSNetworkService.isRetryableError(ex)
                    && !com.agency.mtacontrol.service.NetworkHealthCheck.isInternetAvailable()) {
                Platform.runLater(() -> executionConsole.appendWarning(
                        "Network error detected for " + name + " — pausing operation"));
                stopRequested = true;
            } else {
                log.error("Processing failed for {}", name, ex);
                entry.setStatus(InstanceStatus.FAILED);
                entry.setPhase("Error");
                String errMsg = "[" + name + "] Error: " + ex.getMessage();
                Platform.runLater(() -> {
                    executionConsole.appendError(errMsg);
                    errorSummaryPanel.addError(ex.getMessage(), name);
                });
                if (backgroundOperation != null) {
                    backgroundOperation.addError(errMsg);
                }
            }
        } finally {
            activeServices.remove(entry.getInstanceId());
            Platform.runLater(this::updateOverallProgress);
        }
    }

    // ==================== Progress ====================

    private double calculateOverallProgress(InstanceQueueEntry currentEntry, int currentPct) {
        double progressSum = 0;
        int ipSum = 0;
        for (InstanceQueueEntry e : instanceQueue) {
            int ips = e.getTotalIPs();
            ipSum += ips;
            if (e == currentEntry) {
                progressSum += ips * (Math.max(0, currentPct) / 100.0);
            } else if (e.getStatus() == InstanceStatus.COMPLETED || e.getStatus() == InstanceStatus.FAILED || e.getStatus() == InstanceStatus.SKIPPED) {
                progressSum += ips;
            } else if (e.getStatus() == InstanceStatus.RUNNING) {
                progressSum += ips * (e.getProgress() / 100.0);
            }
        }
        return ipSum > 0 ? (progressSum / ipSum) * 100 : 0;
    }

    private void updateOverallProgress() {
        int total = totalIPsAll.get();
        int completed = completedIPsAll.get();
        int failed = failedIPsAll.get();

        // Calculate progress from instance entries
        double progressSum = 0;
        int ipSum = 0;
        for (InstanceQueueEntry e : instanceQueue) {
            int ips = e.getTotalIPs();
            ipSum += ips;
            if (e.getStatus() == InstanceStatus.COMPLETED || e.getStatus() == InstanceStatus.FAILED || e.getStatus() == InstanceStatus.SKIPPED) {
                progressSum += ips;
            } else if (e.getStatus() == InstanceStatus.RUNNING) {
                progressSum += ips * (e.getProgress() / 100.0);
            }
        }

        double overallPct = ipSum > 0 ? (progressSum / ipSum) * 100 : 0;

        long elapsedMs = System.currentTimeMillis() - startTimeMs;
        String elapsed = formatDuration(elapsedMs / 1000);
        String eta = overallPct > 5
                ? formatDuration((long) ((elapsedMs / overallPct) * (100 - overallPct) / 1000))
                : "--:--";

        overallProgressBar.setProgress(overallPct / 100.0);
        overallStatsLabel.setText(String.format("%.0f%% | %d/%d IPs | Elapsed: %s | ETA: %s",
                overallPct, completed + failed, total, elapsed, eta));

        // Refresh table cells (status changes trigger cell updates via properties)
        instanceTable.refresh();
    }

    // ==================== Pause/Resume/Stop ====================

    private void togglePause() {
        if (resilienceController != null) {
            if (resilienceController.isPaused()) resilienceController.resume();
            else resilienceController.pause();
        }
        if (isPaused) {
            // Resume
            isPaused = false;
            activeServices.values().forEach(SecondaryIPRenewalService::requestResume);
            synchronized (pauseLock) { pauseLock.notifyAll(); }
            pauseBtn.setText("Pause");
            ((FontIcon) pauseBtn.getGraphic()).setIconCode(FontAwesomeSolid.PAUSE);
            pauseBtn.setStyle(pauseBtn.getStyle().replace(AppTheme.SUCCESS, AppTheme.WARNING));
            executionConsole.appendInfo("Resumed all instances");

            if (backgroundOperation != null) {
                backgroundOperation.requestResume();
            }
        } else {
            // Pause
            isPaused = true;
            activeServices.values().forEach(SecondaryIPRenewalService::requestPause);
            pauseBtn.setText("Resume");
            ((FontIcon) pauseBtn.getGraphic()).setIconCode(FontAwesomeSolid.PLAY);
            pauseBtn.setStyle(pauseBtn.getStyle().replace(AppTheme.WARNING, AppTheme.SUCCESS));
            executionConsole.appendWarning("Paused — click Resume to continue");

            if (backgroundOperation != null) {
                backgroundOperation.requestPause();
            }
        }
    }

    private void confirmStop() {
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION,
                "Stop the current operation? Instances already processed will keep their changes.",
                ButtonType.YES, ButtonType.NO);
        alert.setTitle("Confirm Stop");
        alert.setHeaderText("Stop " + (mode == Mode.RENEW ? "IP Renewal" : "IP Release") + "?");
        alert.showAndWait().ifPresent(bt -> {
            if (bt == ButtonType.YES) {
                if (resilienceController != null) resilienceController.gracefulStop();
                stopRequested = true;
                isPaused = false;
                activeServices.values().forEach(SecondaryIPRenewalService::requestStop);
                synchronized (pauseLock) { pauseLock.notifyAll(); }
                if (orchestratorThread != null) orchestratorThread.interrupt();
                String stopReason = (resilienceController != null && resilienceController.isNetworkPaused())
                        ? "Operation stopped: Network connection lost — "
                        : "Operation stopped by user — ";
                executionConsole.appendWarning(stopReason + activeServices.size() + " active instance(s) stopping");
            }
        });
    }

    private void checkPauseBetweenInstances() {
        synchronized (pauseLock) {
            while (isPaused && !stopRequested) {
                try {
                    pauseLock.wait(1000);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
    }

    /**
     * Check network availability before starting a phase/batch.
     * If network is down, waits up to 2 minutes for recovery.
     * @return true if network is available and execution should continue, false to abort
     */
    private boolean ensureNetworkAvailable() {
        if (!com.agency.mtacontrol.service.NetworkHealthCheck.isInternetAvailable()) {
            Platform.runLater(() -> executionConsole.appendWarning("Network unavailable — waiting for recovery..."));
            if (!com.agency.mtacontrol.service.NetworkHealthCheck.waitForNetwork(120_000,
                    msg -> Platform.runLater(() -> executionConsole.appendInfo(msg)))) {
                Platform.runLater(() -> executionConsole.appendError("Network unavailable for 2 minutes — aborting"));
                return false;
            }
            Platform.runLater(() -> executionConsole.appendSuccess("Network restored — continuing"));
        }
        return true;
    }

    // ==================== Move to Background ====================

    private void moveToBackground() {
        if (!isRunning) return;

        String opName = (mode == Mode.RENEW ? "Renew" : "Release") + " IPs (" +
                totalIPsAll.get() + " IPs, " + instanceQueue.size() + " instances)";
        OperationType opType = (mode == Mode.RENEW) ? OperationType.IP_RENEWAL : OperationType.IP_RELEASE;

        Operation operation = new Operation(opName, opType);
        operation.setStatus(OperationStatus.RUNNING);
        long completedCount = instanceQueue.stream().filter(e ->
                e.getStatus() == InstanceStatus.COMPLETED || e.getStatus() == InstanceStatus.FAILED || e.getStatus() == InstanceStatus.SKIPPED).count();
        operation.setMessage("Moved to background — " + completedCount + "/" +
                instanceQueue.size() + " instances done, " + activeServices.size() + " running");

        // Copy existing logs
        String existingLogs = executionConsole.getPlainText();
        if (existingLogs != null && !existingLogs.isEmpty()) {
            for (String line : existingLogs.split("\n")) {
                if (!line.trim().isEmpty()) {
                    operation.addLog(line.trim());
                }
            }
        }

        // Set control callbacks
        operation.setOnCancel(() -> {
            stopRequested = true;
            activeServices.values().forEach(SecondaryIPRenewalService::requestStop);
            if (orchestratorThread != null) orchestratorThread.interrupt();
        });
        operation.setOnPause(() -> {
            isPaused = true;
            activeServices.values().forEach(SecondaryIPRenewalService::requestPause);
        });
        operation.setOnResume(() -> {
            isPaused = false;
            activeServices.values().forEach(SecondaryIPRenewalService::requestResume);
            synchronized (pauseLock) { pauseLock.notifyAll(); }
        });

        this.backgroundOperation = operation;
        OperationManager.getInstance().addOperation(operation);
        OperationCenterPanel.expandPanel();

        stopElapsedTimer();
        close();

        ToastNotification.info(
                (mode == Mode.RENEW ? "IP renewal" : "IP release") +
                " moved to background — see Operation Center",
                5000, () -> OperationCenterPanel.expandPanel());
    }

    // ==================== Completion ====================

    private void showCompletionState() {
        stopElapsedTimer();

        // Mark in-progress items as "Pending" when stopped
        if (stopRequested) {
            for (InstanceQueueEntry entry : instanceQueue) {
                InstanceStatus s = entry.getStatus();
                if (s != InstanceStatus.COMPLETED && s != InstanceStatus.FAILED && s != InstanceStatus.SKIPPED) {
                    entry.setPhase("Pending");
                    entry.setStatus(InstanceStatus.QUEUED);
                }
            }
        }

        // Hide runtime buttons, show completion buttons
        runtimeButtons.setVisible(false);
        runtimeButtons.setManaged(false);
        completionButtons.setVisible(true);
        completionButtons.setManaged(true);

        // Only show Retry Failed for renew mode with failures
        int pendingInstances = stopRequested ? (int) instanceQueue.stream()
                .filter(e -> e.getStatus() != InstanceStatus.COMPLETED && e.getStatus() != InstanceStatus.FAILED && e.getStatus() != InstanceStatus.SKIPPED)
                .count() : 0;
        int failedInstances = (int) instanceQueue.stream()
                .filter(e -> e.getStatus() == InstanceStatus.FAILED).count();
        int retryableCount = failedInstances + pendingInstances;
        retryFailedBtn.setVisible(mode == Mode.RENEW && retryableCount > 0);
        retryFailedBtn.setManaged(mode == Mode.RENEW && retryableCount > 0);
        if (retryableCount > 0) {
            retryFailedBtn.setText(pendingInstances > 0
                    ? "Retry " + retryableCount + " Pending"
                    : "Retry " + retryableCount + " Failed");
        }

        // Build summary
        int total = totalIPsAll.get();
        int completed = completedIPsAll.get();
        int failed = failedIPsAll.get();
        long elapsed = (System.currentTimeMillis() - startTimeMs) / 1000;

        boolean allSuccess = failed == 0 && !stopRequested;

        completionSummary.getChildren().clear();

        // Summary header
        String statusText;
        if (allSuccess) {
            statusText = "All operations completed successfully";
        } else if (stopRequested) {
            int notProcessed = total - completed - failed;
            boolean networkLost = !com.agency.mtacontrol.service.NetworkHealthCheck.isInternetAvailable();
            statusText = "Stopped — " + (networkLost ? "Network connection lost. " : "")
                    + completed + " completed, " + notProcessed + " pending";
        } else {
            statusText = "Completed — " + completed + " success, " + failed + " failed";
        }

        String cardColor = allSuccess ? AppTheme.SUCCESS : stopRequested ? AppTheme.WARNING : AppTheme.DANGER;
        String titleColor = allSuccess ? AppTheme.SUCCESS_DARK : stopRequested ? AppTheme.WARNING_DARK : AppTheme.DANGER_DARK;

        VBox summaryCard = new VBox(8);
        summaryCard.setStyle("-fx-background-color: " + cardColor + "15; -fx-background-radius: 12; " +
                "-fx-border-color: " + cardColor + "30; -fx-border-radius: 12; -fx-padding: 16 20;");

        FontIcon statusIcon = new FontIcon(allSuccess ? FontAwesomeSolid.CHECK_CIRCLE
                : stopRequested ? FontAwesomeSolid.EXCLAMATION_TRIANGLE : FontAwesomeSolid.EXCLAMATION_CIRCLE);
        statusIcon.setIconSize(24);
        statusIcon.setIconColor(javafx.scene.paint.Color.web(cardColor));

        Label summaryTitle = new Label(statusText);
        summaryTitle.setStyle("-fx-font-size: 16px; -fx-font-weight: 600; -fx-text-fill: " + titleColor + ";");

        HBox titleRow = new HBox(12, statusIcon, summaryTitle);
        titleRow.setAlignment(Pos.CENTER_LEFT);

        Label statsLabel = new Label(String.format(
                "Total IPs: %d | Success: %d | Failed: %d | Duration: %s",
                total, completed, failed, formatDuration(elapsed)));
        statsLabel.setStyle("-fx-font-size: 13px; -fx-text-fill: " + AppTheme.textSecondary() + ";");

        summaryCard.getChildren().addAll(titleRow, statsLabel);

        completionSummary.getChildren().add(summaryCard);
        completionSummary.setPadding(new Insets(8, 16, 0, 16));
        completionSummary.setVisible(true);
        completionSummary.setManaged(true);

        // Final console entry
        if (allSuccess) {
            executionConsole.appendSuccess("All operations completed: " + completed + "/" + total + " IPs in " + formatDuration(elapsed));
        } else if (stopRequested) {
            int notProcessed = total - completed - failed;
            boolean networkLost = !com.agency.mtacontrol.service.NetworkHealthCheck.isInternetAvailable();
            executionConsole.appendWarning("Stopped" + (networkLost ? " (network lost)" : "") + ": "
                    + completed + " success, " + notProcessed + " pending in " + formatDuration(elapsed));
        } else {
            executionConsole.appendError("Completed with errors: " + completed + " success, " + failed + " failed in " + formatDuration(elapsed));
        }

        // Finalize background operation if exists
        if (backgroundOperation != null) {
            backgroundOperation.setProgress(100);
            backgroundOperation.setEndTime(LocalDateTime.now());
            if (allSuccess) {
                backgroundOperation.setStatus(OperationStatus.COMPLETED);
                backgroundOperation.setMessage("Completed: " + completed + "/" + total + " IPs");
            } else if (stopRequested) {
                backgroundOperation.setStatus(OperationStatus.CANCELLED);
                backgroundOperation.setMessage("Stopped: " + completed + " completed, " + failed + " failed");
            } else {
                backgroundOperation.setStatus(OperationStatus.FAILED);
                backgroundOperation.setMessage("Completed: " + completed + " OK, " + failed + " failed");
            }
        }

        // Update overall progress bar to final state
        updateOverallProgress();
        overallProgressBar.setStyle("-fx-accent: " + (allSuccess ? AppTheme.SUCCESS : AppTheme.DANGER) + ";");
    }

    // ==================== Close Interception ====================

    private void handleCloseWhileRunning() {
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION);
        alert.setTitle("Operation in Progress");
        alert.setHeaderText("The operation is still running");
        alert.setContentText("What would you like to do?");

        ButtonType bgBtn = new ButtonType("Move to Background");
        ButtonType stopBtn = new ButtonType("Stop & Close");
        ButtonType cancelBtn = new ButtonType("Cancel", ButtonBar.ButtonData.CANCEL_CLOSE);

        alert.getButtonTypes().setAll(bgBtn, stopBtn, cancelBtn);
        alert.showAndWait().ifPresent(bt -> {
            if (bt == bgBtn) {
                moveToBackground();
            } else if (bt == stopBtn) {
                if (resilienceController != null) resilienceController.gracefulStop();
                stopRequested = true;
                isPaused = false;
                activeServices.values().forEach(SecondaryIPRenewalService::requestStop);
                synchronized (pauseLock) { pauseLock.notifyAll(); }
                if (orchestratorThread != null) orchestratorThread.interrupt();
                stopElapsedTimer();
                if (resilienceController != null) resilienceController.dispose();
                close();
            }
        });
    }

    // ==================== Retry Failed ====================

    private void retryFailed() {
        List<InstanceQueueEntry> failedEntries = new ArrayList<>();
        for (InstanceQueueEntry e : instanceQueue) {
            if (e.getStatus() == InstanceStatus.FAILED
                    || (e.getStatus() != InstanceStatus.COMPLETED && e.getStatus() != InstanceStatus.SKIPPED)) {
                failedEntries.add(e);
            }
        }

        if (failedEntries.isEmpty()) {
            ToastNotification.info("No pending or failed instances to retry");
            return;
        }

        // Reset entries for retry
        for (InstanceQueueEntry e : failedEntries) {
            e.setStatus(InstanceStatus.QUEUED);
            e.setPhase("Retry pending");
            e.setProgress(0);
            e.setCompletedIPs(0);
            e.setErrorCount(0);
            e.result = null;
        }

        // Reset failed counter
        failedIPsAll.set(0);

        // Hide completion, show runtime buttons
        completionSummary.setVisible(false);
        completionSummary.setManaged(false);
        completionButtons.setVisible(false);
        completionButtons.setManaged(false);
        runtimeButtons.setVisible(true);
        runtimeButtons.setManaged(true);

        // Reset pause button
        isPaused = false;
        pauseBtn.setText("Pause");
        ((FontIcon) pauseBtn.getGraphic()).setIconCode(FontAwesomeSolid.PAUSE);

        executionConsole.appendPhase("Retrying " + failedEntries.size() + " failed instance(s)");

        isRunning = true;
        stopRequested = false;

        orchestratorThread = new Thread(() -> {
            try {
                // Network check before retry
                if (!ensureNetworkAvailable()) { stopRequested = true; return; }

                for (InstanceQueueEntry entry : failedEntries) {
                    if (stopRequested) break;
                    checkPauseBetweenInstances();
                    if (stopRequested) break;

                    processInstance(entry);
                }
            } catch (Exception ex) {
                log.error("Retry orchestrator error", ex);
            } finally {
                isRunning = false;
                Platform.runLater(this::showCompletionState);
            }
        }, "ip-operation-retry");
        orchestratorThread.setDaemon(true);
        orchestratorThread.start();
    }

    // ==================== Copy Results ====================

    private void copyResults() {
        StringBuilder sb = new StringBuilder();
        sb.append("Instance\tStatus\tTotal IPs\tSuccess\tFailed\tDetails\n");

        for (InstanceQueueEntry e : instanceQueue) {
            sb.append(e.getInstanceName()).append("\t");
            sb.append(e.getStatus().label).append("\t");
            sb.append(e.getTotalIPs()).append("\t");
            sb.append(e.getCompletedIPs()).append("\t");
            sb.append(e.getErrorCount()).append("\t");

            if (e.result != null && e.result.details != null) {
                List<String> newIps = new ArrayList<>();
                for (SecondaryIPRenewalService.IPRenewalDetail d : e.result.details) {
                    if (d.newPublicIp != null) {
                        newIps.add(d.privateIp + "=" + d.newPublicIp);
                    }
                }
                sb.append(String.join(", ", newIps));
            }
            sb.append("\n");
        }

        ClipboardContent content = new ClipboardContent();
        content.putString(sb.toString());
        Clipboard.getSystemClipboard().setContent(content);
        ToastNotification.success("Results copied to clipboard");
    }

    // ==================== Helpers ====================

    private String extractPhase(String message) {
        if (message == null) return "";
        // Extract phase info from service messages like "PHASE 1/6 | ..."
        if (message.contains("PHASE")) {
            int idx = message.indexOf("PHASE");
            int end = message.indexOf("|", idx);
            if (end > idx) return message.substring(idx, end).trim();
            return message.substring(idx, Math.min(idx + 12, message.length())).trim();
        }
        if (message.contains("WAIT PHASE")) return "Wait Phase";
        if (message.contains("COMPLETE")) return "Complete";
        if (message.contains("Discovering")) return "Discovering";
        // Truncate long messages for phase column
        if (message.length() > 25) return message.substring(0, 22) + "...";
        return message;
    }

    private String formatDuration(long seconds) {
        if (seconds < 0) return "0:00";
        long mins = seconds / 60;
        long secs = seconds % 60;
        if (mins >= 60) {
            long hours = mins / 60;
            mins = mins % 60;
            return String.format("%d:%02d:%02d", hours, mins, secs);
        }
        return String.format("%d:%02d", mins, secs);
    }

    private void startElapsedTimer() {
        elapsedTimer = new javafx.animation.Timeline(
            new javafx.animation.KeyFrame(javafx.util.Duration.seconds(1), e -> updateOverallProgress())
        );
        elapsedTimer.setCycleCount(javafx.animation.Animation.INDEFINITE);
        elapsedTimer.play();
    }

    private void stopElapsedTimer() {
        if (elapsedTimer != null) {
            elapsedTimer.stop();
            elapsedTimer = null;
        }
    }
}
