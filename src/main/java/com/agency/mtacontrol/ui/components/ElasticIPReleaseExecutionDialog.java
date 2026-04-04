package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.model.Vault;
import com.agency.mtacontrol.service.OperationManager;
import com.agency.mtacontrol.service.OperationManager.Operation;
import com.agency.mtacontrol.service.OperationManager.OperationStatus;
import com.agency.mtacontrol.service.OperationManager.OperationType;
import com.agency.mtacontrol.service.cloud.AWSClientFactory;
import com.agency.mtacontrol.service.cloud.AWSNetworkService;
import com.agency.mtacontrol.service.cloud.ElasticIPReleaseWorkflow;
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
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

/**
 * Professional execution dialog for Release Elastic IP operations.
 * Shows per-IP progress, live logs, pause/resume/stop, and move-to-background support.
 * Follows the same pattern as IPOperationDialog and SetPtrExecutionDialog.
 */
public class ElasticIPReleaseExecutionDialog extends Stage {

    private static final Logger log = LoggerFactory.getLogger(ElasticIPReleaseExecutionDialog.class);

    private static final int MAX_PTR_CHECK_ATTEMPTS = 5;

    // ==================== Release Phase ====================

    public enum ReleasePhase {
        QUEUED("Queued", AppTheme.NEUTRAL),
        PTR_RESET("PTR Reset", AppTheme.INFO),
        DISASSOCIATING("Disassociating", AppTheme.WARNING),
        WAITING_PTR("Waiting PTR", AppTheme.ACCENT),
        RELEASING("Releasing", AppTheme.PRIMARY),
        COMPLETED("Completed", AppTheme.SUCCESS),
        FAILED("Failed", AppTheme.DANGER);

        final String label;
        final String color;

        ReleasePhase(String label, String color) {
            this.label = label;
            this.color = color;
        }
    }

    // ==================== IP Queue Entry ====================

    public static class IpQueueEntry {
        private final ElasticIPReleaseWorkflow.IpReleaseInfo info;

        private final ObjectProperty<ReleasePhase> status = new SimpleObjectProperty<>(ReleasePhase.QUEUED);
        private final StringProperty phase = new SimpleStringProperty("Waiting");

        public IpQueueEntry(ElasticIPReleaseWorkflow.IpReleaseInfo info) {
            this.info = info;
        }

        public ElasticIPReleaseWorkflow.IpReleaseInfo getInfo() { return info; }
        public String getPublicIp() { return info.publicIp; }
        public String getAllocationId() { return info.allocationId; }
        public boolean isAssociated() { return info.isAssociated; }
        public String getPtrValue() { return info.ptrValue; }

        public ReleasePhase getStatus() { return status.get(); }
        public ObjectProperty<ReleasePhase> statusProperty() { return status; }
        public void setStatus(ReleasePhase s) { Platform.runLater(() -> status.set(s)); }

        public String getPhase() { return phase.get(); }
        public StringProperty phaseProperty() { return phase; }
        public void setPhase(String p) { Platform.runLater(() -> phase.set(p)); }
    }

    // ==================== Fields ====================

    private final AWSClientFactory clientFactory;
    private final Vault.Settings settings;
    private final int ptrCheckDelaySeconds;
    private final Runnable refreshAction;
    private final Semaphore awsRateLimiter;

    private final ObservableList<IpQueueEntry> ipQueue = FXCollections.observableArrayList();

    // Resilience controller
    private com.agency.mtacontrol.service.resilience.ResilientOperationController<String> resilienceController;

    // Execution state
    private volatile boolean isRunning = false;
    private volatile boolean isPaused = false;
    private volatile boolean stopRequested = false;
    private Thread orchestratorThread;
    private final Object pauseLock = new Object();

    // UI components
    private TableView<IpQueueEntry> ipTable;
    private ProgressBar overallProgressBar;
    private Label overallStatsLabel;
    private ExecutionConsole executionConsole;
    private ErrorSummaryPanel errorSummaryPanel;
    private Button pauseBtn, stopBtn, moveToBackgroundBtn, closeBtn;
    private Button retryFailedBtn, copyResultsBtn;
    private HBox runtimeButtons, completionButtons;
    private VBox completionSummary;

    // Aggregate tracking
    private final AtomicInteger completedCount = new AtomicInteger(0);
    private final AtomicInteger failedCount = new AtomicInteger(0);
    private final AtomicInteger disassociatedCount = new AtomicInteger(0);
    private final AtomicInteger ptrClearedCount = new AtomicInteger(0);
    private volatile int currentPhaseIndex = 0; // 0=not started, 1=PTR reset done, 2=disassoc done, 3=release done
    private long startTimeMs;

    // Background operation
    private volatile Operation backgroundOperation;
    private javafx.animation.Timeline elapsedTimer;

    // ==================== Constructor ====================

    public ElasticIPReleaseExecutionDialog(List<ElasticIPReleaseWorkflow.IpReleaseInfo> ips,
                                            AWSClientFactory clientFactory,
                                            Vault.Settings settings,
                                            int ptrCheckDelaySeconds,
                                            Runnable refreshAction) {
        this.clientFactory = clientFactory;
        this.settings = settings;
        this.ptrCheckDelaySeconds = ptrCheckDelaySeconds;
        this.refreshAction = refreshAction;

        int maxConcurrent = (settings != null) ? settings.getGlobalMaxConcurrentAwsCalls() : 15;
        this.awsRateLimiter = new Semaphore(maxConcurrent);

        for (ElasticIPReleaseWorkflow.IpReleaseInfo ip : ips) {
            ipQueue.add(new IpQueueEntry(ip));
        }

        initModality(Modality.NONE);
        setTitle("Release Elastic IPs");
        setMinWidth(950);
        setMinHeight(680);
        setWidth(1050);
        setHeight(750);

        buildUI();

        setOnCloseRequest(e -> {
            if (isRunning) {
                e.consume();
                handleCloseWhileRunning();
            } else {
                stopElapsedTimer();
            }
        });

        Platform.runLater(this::startExecution);
    }

    // ==================== UI Construction ====================

    private void buildUI() {
        BorderPane root = new BorderPane();
        root.setStyle("-fx-background-color: " + AppTheme.bgPrimary() + ";");

        root.setTop(buildHeader());

        SplitPane splitPane = new SplitPane();
        splitPane.setOrientation(javafx.geometry.Orientation.VERTICAL);
        splitPane.setDividerPositions(0.4);

        VBox topSection = new VBox(8);
        topSection.setPadding(new Insets(8, 16, 8, 16));

        ipTable = buildIpTable();
        VBox.setVgrow(ipTable, Priority.ALWAYS);
        ipTable.setPrefHeight(200);

        HBox overallProgressBox = buildOverallProgress();
        topSection.getChildren().addAll(ipTable, overallProgressBox);

        VBox bottomSection = new VBox(0);
        executionConsole = new ExecutionConsole(250);
        VBox.setVgrow(executionConsole, Priority.ALWAYS);
        errorSummaryPanel = new ErrorSummaryPanel();

        bottomSection.getChildren().addAll(executionConsole, errorSummaryPanel);
        VBox.setVgrow(bottomSection, Priority.ALWAYS);

        splitPane.getItems().addAll(topSection, bottomSection);
        root.setCenter(splitPane);

        root.setBottom(buildActionButtons());

        Scene scene = new Scene(root);
        setScene(scene);
    }

    private HBox buildHeader() {
        int total = ipQueue.size();
        int associated = (int) ipQueue.stream().filter(IpQueueEntry::isAssociated).count();
        int withPtr = (int) ipQueue.stream().filter(e ->
                e.getPtrValue() != null && !e.getPtrValue().isEmpty()).count();

        String title = "Releasing " + total + " Elastic IP(s)";

        FontIcon icon = new FontIcon(FontAwesomeSolid.TRASH_ALT);
        icon.setIconSize(18);
        icon.setIconColor(javafx.scene.paint.Color.web(AppTheme.DANGER));

        Label titleLabel = new Label(title);
        titleLabel.setStyle("-fx-font-size: 16px; -fx-font-weight: 600; -fx-text-fill: " + AppTheme.textPrimary() + ";");

        int maxConcurrent = (settings != null) ? settings.getGlobalMaxConcurrentAwsCalls() : 15;
        StringBuilder subtitleText = new StringBuilder(
                "Parallel processing | Max " + maxConcurrent + " concurrent AWS calls");
        if (associated > 0) subtitleText.append(" | ").append(associated).append(" associated");
        if (withPtr > 0) subtitleText.append(" | ").append(withPtr).append(" with PTR");

        Label subtitleLabel = new Label(subtitleText.toString());
        subtitleLabel.setStyle("-fx-font-size: 12px; -fx-text-fill: " + AppTheme.textSecondary() + ";");

        VBox titleBox = new VBox(2, titleLabel, subtitleLabel);

        HBox header = new HBox(12, icon, titleBox);
        header.setAlignment(Pos.CENTER_LEFT);
        header.setPadding(new Insets(14, 20, 14, 20));
        header.setStyle("-fx-background-color: " + AppTheme.bgSecondary() + "; -fx-border-color: " + AppTheme.border() + "; -fx-border-width: 0 0 1 0;");

        return header;
    }

    @SuppressWarnings("unchecked")
    private TableView<IpQueueEntry> buildIpTable() {
        TableView<IpQueueEntry> table = new TableView<>(ipQueue);
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setStyle("-fx-font-size: 12px;");

        // # column
        TableColumn<IpQueueEntry, Number> numCol = new TableColumn<>("#");
        numCol.setCellValueFactory(cd -> new SimpleIntegerProperty(ipQueue.indexOf(cd.getValue()) + 1));
        numCol.setPrefWidth(40);
        numCol.setMaxWidth(50);
        numCol.setStyle("-fx-alignment: CENTER;");

        // IP Address column
        TableColumn<IpQueueEntry, String> ipCol = new TableColumn<>("IP Address");
        ipCol.setCellValueFactory(cd -> new SimpleStringProperty(cd.getValue().getPublicIp()));
        ipCol.setPrefWidth(130);
        ipCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setStyle("");
                } else {
                    setText(item);
                    setStyle("-fx-font-family: monospace; -fx-font-size: 12px;");
                }
            }
        });

        // Allocation ID column
        TableColumn<IpQueueEntry, String> allocCol = new TableColumn<>("Allocation ID");
        allocCol.setCellValueFactory(cd -> {
            String allocId = cd.getValue().getAllocationId();
            String display = allocId != null && allocId.length() > 22
                    ? allocId.substring(0, 22) + "..." : allocId;
            return new SimpleStringProperty(display);
        });
        allocCol.setPrefWidth(170);
        allocCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setStyle("");
                } else {
                    setText(item);
                    setStyle("-fx-font-size: 10px; -fx-text-fill: " + AppTheme.textSecondary() + ";");
                }
            }
        });

        // Association column
        TableColumn<IpQueueEntry, String> assocCol = new TableColumn<>("Association");
        assocCol.setCellValueFactory(cd -> {
            IpQueueEntry e = cd.getValue();
            if (e.isAssociated()) {
                String display = e.getInfo().instanceId != null ? e.getInfo().instanceId : "Associated";
                return new SimpleStringProperty(display);
            }
            return new SimpleStringProperty("—");
        });
        assocCol.setPrefWidth(130);

        // Status column
        TableColumn<IpQueueEntry, ReleasePhase> statusCol = new TableColumn<>("Status");
        statusCol.setCellValueFactory(cd -> cd.getValue().statusProperty());
        statusCol.setPrefWidth(120);
        statusCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(ReleasePhase item, boolean empty) {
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
        TableColumn<IpQueueEntry, String> phaseCol = new TableColumn<>("Phase");
        phaseCol.setCellValueFactory(cd -> cd.getValue().phaseProperty());
        phaseCol.setPrefWidth(160);

        table.getColumns().addAll(numCol, ipCol, allocCol, assocCol, statusCol, phaseCol);
        return table;
    }

    private HBox buildOverallProgress() {
        overallProgressBar = new ProgressBar(0);
        overallProgressBar.setPrefHeight(22);
        overallProgressBar.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(overallProgressBar, Priority.ALWAYS);
        overallProgressBar.setStyle("-fx-accent: " + AppTheme.DANGER + ";");

        overallStatsLabel = new Label("0% | 0/" + ipQueue.size() + " IPs | Elapsed: 0:00");
        overallStatsLabel.setStyle("-fx-font-size: 12px; -fx-text-fill: " + AppTheme.textSecondary() +
                "; -fx-min-width: 360;");

        HBox box = new HBox(12, overallProgressBar, overallStatsLabel);
        box.setAlignment(Pos.CENTER_LEFT);
        box.setPadding(new Insets(4, 0, 4, 0));
        return box;
    }

    private VBox buildActionButtons() {
        pauseBtn = createActionButton("Pause", FontAwesomeSolid.PAUSE, AppTheme.WARNING);
        pauseBtn.setOnAction(e -> togglePause());

        stopBtn = createActionButton("Stop", FontAwesomeSolid.STOP, AppTheme.DANGER);
        stopBtn.setOnAction(e -> confirmStop());

        moveToBackgroundBtn = createActionButton("Move to Background",
                FontAwesomeSolid.WINDOW_MINIMIZE, AppTheme.INFO);
        moveToBackgroundBtn.setOnAction(e -> moveToBackground());

        runtimeButtons = new HBox(8, pauseBtn, stopBtn, moveToBackgroundBtn);
        runtimeButtons.setAlignment(Pos.CENTER_LEFT);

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
        closeBtn.setOnAction(e -> {
            if (resilienceController != null) resilienceController.dispose();
            stopElapsedTimer();
            close();
            if (refreshAction != null) {
                javafx.animation.Timeline autoRefresh = new javafx.animation.Timeline(
                        new javafx.animation.KeyFrame(javafx.util.Duration.seconds(0.5),
                                ev -> refreshAction.run()));
                autoRefresh.play();
            }
        });

        completionButtons = new HBox(8, copyResultsBtn, retryFailedBtn, closeBtn);
        completionButtons.setAlignment(Pos.CENTER_RIGHT);
        completionButtons.setVisible(false);
        completionButtons.setManaged(false);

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
        currentPhaseIndex = 0;
        startTimeMs = System.currentTimeMillis();
        startElapsedTimer();

        resilienceController = new com.agency.mtacontrol.service.resilience.ResilientOperationController<>("EIP Release");
        resilienceController.setStatusCallback(msg -> Platform.runLater(() -> executionConsole.appendInfo(msg)));
        resilienceController.addEventHandler(event -> Platform.runLater(() -> {
            if (event == com.agency.mtacontrol.service.resilience.ResilientOperationController.ExecutionEvent.NETWORK_DOWN
                    || event == com.agency.mtacontrol.service.resilience.ResilientOperationController.ExecutionEvent.PAUSED) {
                isPaused = true;
                pauseBtn.setText("Resume");
                ((FontIcon) pauseBtn.getGraphic()).setIconCode(FontAwesomeSolid.PLAY);
            } else if (event == com.agency.mtacontrol.service.resilience.ResilientOperationController.ExecutionEvent.NETWORK_RESTORED
                    || event == com.agency.mtacontrol.service.resilience.ResilientOperationController.ExecutionEvent.RESUMED) {
                isPaused = false;
                pauseBtn.setText("Pause");
                ((FontIcon) pauseBtn.getGraphic()).setIconCode(FontAwesomeSolid.PAUSE);
            }
        }));
        resilienceController.start();

        executionConsole.appendPhase("Starting release workflow for " + ipQueue.size() + " Elastic IP(s)");

        orchestratorThread = new Thread(() -> {
            try {
                AWSNetworkService networkService = new AWSNetworkService(clientFactory);

                // Phase 1: Reset PTR for all IPs
                phase1ResetPtr(networkService);
                if (!stopRequested) { currentPhaseIndex = 1; Platform.runLater(this::updateOverallProgress); }

                // Phase 2: Disassociate associated IPs
                if (!stopRequested) phase2Disassociate(networkService);
                if (!stopRequested) { currentPhaseIndex = 2; Platform.runLater(this::updateOverallProgress); }

                // Phase 3: Wait for PTR clear & release incrementally
                if (!stopRequested) phase3ReleaseIps(networkService);

            } catch (Exception ex) {
                log.error("Release orchestrator error", ex);
                Platform.runLater(() ->
                        executionConsole.appendError("Orchestrator error: " + ex.getMessage()));
            } finally {
                isRunning = false;
                Platform.runLater(this::showCompletionState);
            }
        }, "release-elastic-ips-orchestrator");
        orchestratorThread.setDaemon(true);
        orchestratorThread.start();
    }

    // ===== Phase 1: Reset PTR =====

    private void phase1ResetPtr(AWSNetworkService networkService) {
        // Network check before phase
        if (!ensureNetworkAvailable()) { stopRequested = true; return; }

        Platform.runLater(() ->
                executionConsole.appendPhase("Phase 1/3: Resetting PTR records for all " +
                        ipQueue.size() + " IP(s)..."));

        ExecutorService executor = Executors.newFixedThreadPool(Math.min(ipQueue.size(), 10));
        List<Future<?>> futures = new ArrayList<>();

        for (IpQueueEntry entry : ipQueue) {
            futures.add(executor.submit(() -> {
                if (stopRequested) return;
                checkPause();
                if (stopRequested) return;

                entry.setStatus(ReleasePhase.PTR_RESET);
                entry.setPhase("Resetting PTR...");

                try {
                    if (!com.agency.mtacontrol.service.NetworkHealthCheck.isInternetAvailable()) {
                        stopRequested = true; return;
                    }
                    awsRateLimiter.acquire();
                    try {
                        networkService.resetReverseDns(entry.getAllocationId());
                        entry.getInfo().ptrCleared = true;
                        ptrClearedCount.incrementAndGet();

                        entry.setPhase("PTR reset initiated");
                        Platform.runLater(() ->
                                executionConsole.appendInfo(
                                        entry.getPublicIp() + " — PTR reset initiated"));
                        logToBackground(entry.getPublicIp() + ": PTR reset", false);
                    } finally {
                        awsRateLimiter.release();
                    }
                } catch (Exception e) {
                    // Network error — pause instead of marking all as failed
                    if (com.agency.mtacontrol.service.cloud.AWSNetworkService.isRetryableError(e)
                            && !com.agency.mtacontrol.service.NetworkHealthCheck.isInternetAvailable()) {
                        Platform.runLater(() -> executionConsole.appendWarning(
                                "Network error detected during PTR reset — pausing operation"));
                        stopRequested = true;
                        return;
                    }
                    // PTR reset failure is non-critical — continue with release
                    String msg = e.getMessage() != null ? e.getMessage() : "";
                    String friendlyMsg = com.agency.mtacontrol.service.ErrorSuggestionEngine.friendly(e);
                    if (msg.contains("does not have") || msg.contains("not associated")
                            || msg.contains("rDNS reset failed")) {
                        entry.setPhase("No PTR to reset");
                        Platform.runLater(() ->
                                executionConsole.appendInfo(
                                        entry.getPublicIp() + " — No PTR to reset"));
                    } else {
                        entry.setPhase("PTR reset skipped");
                        Platform.runLater(() ->
                                executionConsole.appendWarning(
                                        entry.getPublicIp() + " — PTR reset failed (non-critical): " +
                                                friendlyMsg));
                    }
                    logToBackground(entry.getPublicIp() +
                            ": PTR reset skipped: " + friendlyMsg, false);
                }
            }));
        }

        for (Future<?> f : futures) {
            try { f.get(); } catch (Exception ex) { /* logged above */ }
        }
        executor.shutdown();

        Platform.runLater(() -> {
            executionConsole.appendSuccess(
                    "Phase 1 complete: PTR reset initiated for " + ptrClearedCount.get() + " IP(s)");
            updateOverallProgress();
        });
    }

    // ===== Phase 2: Disassociate =====

    private void phase2Disassociate(AWSNetworkService networkService) {
        // Network check before phase
        if (!ensureNetworkAvailable()) { stopRequested = true; return; }

        List<IpQueueEntry> associated = ipQueue.stream()
                .filter(e -> e.isAssociated() && e.getInfo().error == null)
                .collect(Collectors.toList());

        if (associated.isEmpty()) {
            Platform.runLater(() ->
                    executionConsole.appendInfo("Phase 2/3: No IPs to disassociate — skipping"));

            // Set all non-failed IPs to WAITING_PTR
            for (IpQueueEntry entry : ipQueue) {
                if (entry.getStatus() != ReleasePhase.FAILED) {
                    entry.setStatus(ReleasePhase.WAITING_PTR);
                    entry.setPhase("Ready for release");
                }
            }
            return;
        }

        Platform.runLater(() ->
                executionConsole.appendPhase(
                        "Phase 2/3: Disassociating " + associated.size() + " IP(s)..."));

        ExecutorService executor = Executors.newFixedThreadPool(Math.min(associated.size(), 10));
        List<Future<?>> futures = new ArrayList<>();

        for (IpQueueEntry entry : associated) {
            futures.add(executor.submit(() -> {
                if (stopRequested) return;
                checkPause();
                if (stopRequested) return;

                entry.setStatus(ReleasePhase.DISASSOCIATING);
                entry.setPhase("Disassociating...");

                try {
                    if (!com.agency.mtacontrol.service.NetworkHealthCheck.isInternetAvailable()) {
                        stopRequested = true; return;
                    }
                    awsRateLimiter.acquire();
                    try {
                        networkService.disassociateElasticIp(entry.getInfo().associationId);
                        entry.getInfo().isAssociated = false;
                        entry.getInfo().disassociateSuccess = true;
                        disassociatedCount.incrementAndGet();

                        entry.setStatus(ReleasePhase.WAITING_PTR);
                        entry.setPhase("Disassociated");
                        Platform.runLater(() ->
                                executionConsole.appendSuccess(
                                        entry.getPublicIp() + " — Disassociated from " +
                                                entry.getInfo().instanceId));
                        logToBackground(entry.getPublicIp() + ": Disassociated", false);
                    } finally {
                        awsRateLimiter.release();
                    }
                } catch (Exception e) {
                    // Network error — pause instead of marking all as failed
                    if (com.agency.mtacontrol.service.cloud.AWSNetworkService.isRetryableError(e)
                            && !com.agency.mtacontrol.service.NetworkHealthCheck.isInternetAvailable()) {
                        Platform.runLater(() -> executionConsole.appendWarning(
                                "Network error detected during disassociate — pausing operation"));
                        stopRequested = true;
                        return;
                    }
                    String friendlyMsg = com.agency.mtacontrol.service.ErrorSuggestionEngine.friendly(e);
                    entry.getInfo().error = "Disassociate failed: " + friendlyMsg;
                    entry.setStatus(ReleasePhase.FAILED);
                    entry.setPhase("Disassociate failed");
                    failedCount.incrementAndGet();

                    Platform.runLater(() -> {
                        executionConsole.appendError(
                                entry.getPublicIp() + " — Disassociate failed: " + friendlyMsg);
                        errorSummaryPanel.addError(
                                "Disassociate failed: " + friendlyMsg, entry.getPublicIp());
                    });
                    logToBackground(entry.getPublicIp() +
                            ": Disassociate failed: " + friendlyMsg, true);
                }
            }));
        }

        for (Future<?> f : futures) {
            try { f.get(); } catch (Exception ex) { /* logged above */ }
        }
        executor.shutdown();

        // Update non-associated, non-failed IPs to WAITING_PTR
        for (IpQueueEntry entry : ipQueue) {
            if (entry.getStatus() != ReleasePhase.FAILED
                    && entry.getStatus() != ReleasePhase.WAITING_PTR) {
                entry.setStatus(ReleasePhase.WAITING_PTR);
                entry.setPhase("Ready for release");
            }
        }

        Platform.runLater(() -> {
            executionConsole.appendSuccess(
                    "Phase 2 complete: " + disassociatedCount.get() + " IP(s) disassociated");
            updateOverallProgress();
        });

        // Brief wait for AWS to process disassociations
        try { Thread.sleep(1000); } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    // ===== Phase 3: Release IPs =====

    private void phase3ReleaseIps(AWSNetworkService networkService) {
        // Network check before phase
        if (!ensureNetworkAvailable()) { stopRequested = true; return; }

        List<IpQueueEntry> allPending = ipQueue.stream()
                .filter(e -> e.getStatus() != ReleasePhase.FAILED
                        && e.getStatus() != ReleasePhase.COMPLETED)
                .collect(Collectors.toList());

        if (allPending.isEmpty()) {
            Platform.runLater(() ->
                    executionConsole.appendInfo("Phase 3/3: No IPs to release"));
            return;
        }

        // Split: IPs that had PTR reset initiated need to wait for PTR to clear,
        // IPs without PTR can be released immediately
        List<IpQueueEntry> noPtrRelease = new ArrayList<>();
        List<IpQueueEntry> ptrPendingRelease = new ArrayList<>();

        for (IpQueueEntry entry : allPending) {
            if (entry.getInfo().ptrCleared) {
                ptrPendingRelease.add(entry);
            } else {
                noPtrRelease.add(entry);
            }
        }

        // --- Release IPs with no PTR immediately ---
        if (!noPtrRelease.isEmpty() && !stopRequested) {
            final int count = noPtrRelease.size();
            Platform.runLater(() ->
                    executionConsole.appendPhase(
                            "Phase 3/3: Releasing " + count + " IP(s) (no PTR blocking)..."));

            releaseIpsBatch(noPtrRelease, networkService);
        }

        // --- For IPs with PTR reset, check & release incrementally ---
        if (!ptrPendingRelease.isEmpty() && !stopRequested) {
            final int ptrCount = ptrPendingRelease.size();
            Platform.runLater(() ->
                    executionConsole.appendPhase(
                            "Phase 3/3: Waiting for PTR to clear on " + ptrCount +
                                    " IP(s) before releasing..."));

            List<IpQueueEntry> pendingRelease = new ArrayList<>(ptrPendingRelease);
            int attempt = 0;

            while (!pendingRelease.isEmpty() && attempt < MAX_PTR_CHECK_ATTEMPTS && !stopRequested) {
                attempt++;
                checkPause();
                if (stopRequested) break;

                // Batch check PTR status
                List<String> pendingAllocationIds = pendingRelease.stream()
                        .map(IpQueueEntry::getAllocationId)
                        .collect(Collectors.toList());

                Map<String, Optional<String>> ptrStatus =
                        networkService.batchGetReverseDns(pendingAllocationIds);

                // Partition: ready (PTR cleared) vs still pending
                List<IpQueueEntry> readyNow = new ArrayList<>();
                List<IpQueueEntry> stillPending = new ArrayList<>();

                for (IpQueueEntry entry : pendingRelease) {
                    Optional<String> ptr = ptrStatus.getOrDefault(
                            entry.getAllocationId(), Optional.empty());
                    if (ptr.isEmpty()) {
                        readyNow.add(entry);
                    } else {
                        entry.setPhase("PTR pending: " + ptr.get());
                        stillPending.add(entry);
                    }
                }

                // Release IPs that are ready NOW
                if (!readyNow.isEmpty()) {
                    final int readySize = readyNow.size();
                    Platform.runLater(() ->
                            executionConsole.appendInfo(
                                    "Releasing " + readySize + " IP(s) with cleared PTR..."));
                    releaseIpsBatch(readyNow, networkService);
                }

                pendingRelease = stillPending;

                // Wait and retry if still pending
                if (!pendingRelease.isEmpty() && attempt < MAX_PTR_CHECK_ATTEMPTS && !stopRequested) {
                    if (ptrCheckDelaySeconds > 0) {
                        final int att = attempt;
                        final int pending = stillPending.size();
                        Platform.runLater(() ->
                                executionConsole.appendInfo(
                                        "Waiting " + ptrCheckDelaySeconds + "s for " + pending +
                                                " IP(s) with pending PTR (attempt " + att + "/" +
                                                MAX_PTR_CHECK_ATTEMPTS + ")..."));

                        // Countdown with pause support
                        final List<IpQueueEntry> countdownEntries = stillPending;
                        for (int i = ptrCheckDelaySeconds; i > 0 && !stopRequested; i--) {
                            checkPause();
                            if (stopRequested) break;
                            final int remaining = i;
                            for (IpQueueEntry entry : countdownEntries) {
                                entry.setPhase("PTR wait: " + remaining + "s");
                            }
                            Platform.runLater(this::updateOverallProgress);
                            try { Thread.sleep(1000); } catch (InterruptedException e) {
                                Thread.currentThread().interrupt();
                                return;
                            }
                        }
                    } else {
                        // No delay — force release remaining
                        break;
                    }
                }
            }

            // Force-release remaining IPs with pending PTR (don't fail, just try)
            if (!pendingRelease.isEmpty() && !stopRequested) {
                final int remaining = pendingRelease.size();
                Platform.runLater(() ->
                        executionConsole.appendWarning(
                                "Force-releasing " + remaining +
                                        " IP(s) despite pending PTR..."));
                releaseIpsBatch(pendingRelease, networkService);
            }
        }

        Platform.runLater(this::updateOverallProgress);
    }

    private void releaseIpsBatch(List<IpQueueEntry> entries, AWSNetworkService networkService) {
        // Network check before batch
        if (!ensureNetworkAvailable()) { stopRequested = true; return; }

        ExecutorService executor = Executors.newFixedThreadPool(Math.min(entries.size(), 10));
        List<Future<?>> futures = new ArrayList<>();

        for (IpQueueEntry entry : entries) {
            futures.add(executor.submit(() -> {
                if (stopRequested) return;
                checkPause();
                if (stopRequested) return;

                entry.setStatus(ReleasePhase.RELEASING);
                entry.setPhase("Releasing...");

                try {
                    // Check network BEFORE making API call — prevents doomed calls
                    if (!com.agency.mtacontrol.service.NetworkHealthCheck.isInternetAvailable()) {
                        Platform.runLater(() -> executionConsole.appendWarning(
                                entry.getPublicIp() + " — Network down, skipping (will retry)"));
                        stopRequested = true;
                        return;
                    }
                    awsRateLimiter.acquire();
                    try {
                        if (stopRequested) return; // Re-check after acquiring semaphore
                        networkService.releaseElasticIp(entry.getAllocationId());
                        entry.getInfo().released = true;
                        entry.setStatus(ReleasePhase.COMPLETED);
                        entry.setPhase("Released");
                        completedCount.incrementAndGet();

                        Platform.runLater(() -> {
                            executionConsole.appendSuccess(
                                    entry.getPublicIp() + " — Released successfully");
                            updateOverallProgress();
                        });
                        logToBackground(entry.getPublicIp() + ": Released", false);
                    } finally {
                        awsRateLimiter.release();
                    }
                } catch (Exception e) {
                    // Get the REAL error cause (unwrap RuntimeException wrappers)
                    String rootCause = com.agency.mtacontrol.service.cloud.AWSNetworkService.getFriendlyErrorMessage(e);
                    boolean isNetworkError = com.agency.mtacontrol.service.cloud.AWSNetworkService.isRetryableError(e);

                    // Network error — stop immediately, don't flood with errors
                    if (isNetworkError) {
                        if (!stopRequested) {
                            Platform.runLater(() ->
                                executionConsole.appendWarning(
                                        "⚠ Network/AWS error: " + rootCause + " — stopping operation"));
                        }
                        stopRequested = true;
                        return;
                    }
                    entry.getInfo().error = rootCause;
                    entry.setStatus(ReleasePhase.FAILED);
                    entry.setPhase("Release failed");
                    failedCount.incrementAndGet();

                    Platform.runLater(() -> {
                        executionConsole.appendError(
                                entry.getPublicIp() + " — " + rootCause);
                        errorSummaryPanel.addError(rootCause, entry.getPublicIp());
                        updateOverallProgress();
                    });
                    logToBackground(entry.getPublicIp() + ": " + rootCause, true);
                }
            }));
        }

        for (Future<?> f : futures) {
            try { f.get(); } catch (Exception ex) { /* logged above */ }
        }
        executor.shutdown();
    }

    // ==================== Progress ====================

    private void updateOverallProgress() {
        int total = ipQueue.size();
        int completed = completedCount.get();
        int failed = failedCount.get();
        int processed = completed + failed;
        double itemPct = total > 0 ? (double) processed / total * 100 : 0;
        // Phase-based minimum progress: phases 1-3 each contribute 33%
        double phasePct = currentPhaseIndex * 33.0;
        double pct = Math.max(itemPct, phasePct);

        long elapsedMs = System.currentTimeMillis() - startTimeMs;
        String elapsed = formatDuration(elapsedMs / 1000);
        String eta = pct > 5
                ? formatDuration((long) ((elapsedMs / pct) * (100 - pct) / 1000))
                : "--:--";

        overallProgressBar.setProgress(pct / 100.0);
        overallStatsLabel.setText(String.format(
                "%.0f%% | %d/%d IPs | Disassoc: %d | PTR Reset: %d | Elapsed: %s | ETA: %s",
                pct, processed, total, disassociatedCount.get(),
                ptrClearedCount.get(), elapsed, eta));

        if (backgroundOperation != null) {
            backgroundOperation.setProgress(pct);
        }

        ipTable.refresh();
    }

    // ==================== Pause/Resume/Stop ====================

    private void togglePause() {
        if (resilienceController != null) {
            if (resilienceController.isPaused()) resilienceController.resume();
            else resilienceController.pause();
        }
        if (isPaused) {
            isPaused = false;
            synchronized (pauseLock) { pauseLock.notifyAll(); }
            pauseBtn.setText("Pause");
            ((FontIcon) pauseBtn.getGraphic()).setIconCode(FontAwesomeSolid.PAUSE);
            pauseBtn.setStyle(pauseBtn.getStyle().replace(AppTheme.SUCCESS, AppTheme.WARNING));
            executionConsole.appendInfo("Resumed");

            if (backgroundOperation != null) backgroundOperation.requestResume();
        } else {
            isPaused = true;
            pauseBtn.setText("Resume");
            ((FontIcon) pauseBtn.getGraphic()).setIconCode(FontAwesomeSolid.PLAY);
            pauseBtn.setStyle(pauseBtn.getStyle().replace(AppTheme.WARNING, AppTheme.SUCCESS));
            executionConsole.appendWarning("Paused — click Resume to continue");

            if (backgroundOperation != null) backgroundOperation.requestPause();
        }
    }

    private void confirmStop() {
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION,
                "Stop the release operation? IPs already released cannot be recovered.",
                ButtonType.YES, ButtonType.NO);
        alert.setTitle("Confirm Stop");
        alert.setHeaderText("Stop Release?");
        alert.showAndWait().ifPresent(bt -> {
            if (bt == ButtonType.YES) {
                if (resilienceController != null) resilienceController.gracefulStop();
                stopRequested = true;
                isPaused = false;
                synchronized (pauseLock) { pauseLock.notifyAll(); }
                if (orchestratorThread != null) orchestratorThread.interrupt();
                String stopReason = (resilienceController != null && resilienceController.isNetworkPaused())
                        ? "Operation stopped: Network connection lost"
                        : "Operation stopped by user";
                executionConsole.appendWarning(stopReason);
            }
        });
    }

    private void checkPause() {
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

        String opName = "Release " + ipQueue.size() + " Elastic IP(s)";
        Operation operation = new Operation(opName, OperationType.IP_RELEASE);
        operation.setStatus(OperationStatus.RUNNING);

        long done = ipQueue.stream().filter(e ->
                e.getStatus() == ReleasePhase.COMPLETED
                        || e.getStatus() == ReleasePhase.FAILED).count();
        operation.setMessage("Moved to background — " + done + "/" +
                ipQueue.size() + " IPs processed");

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
            if (orchestratorThread != null) orchestratorThread.interrupt();
        });
        operation.setOnPause(() -> { isPaused = true; });
        operation.setOnResume(() -> {
            isPaused = false;
            synchronized (pauseLock) { pauseLock.notifyAll(); }
        });

        this.backgroundOperation = operation;
        OperationManager.getInstance().addOperation(operation);
        OperationCenterPanel.expandPanel();

        stopElapsedTimer();
        close();

        ToastNotification.info("Release operation moved to background — see Operation Center",
                5000, () -> OperationCenterPanel.expandPanel());
    }

    // ==================== Completion ====================

    private void showCompletionState() {
        stopElapsedTimer();

        // Mark in-progress items as "Pending" when stopped
        if (stopRequested) {
            for (IpQueueEntry entry : ipQueue) {
                ReleasePhase s = entry.getStatus();
                if (s != ReleasePhase.COMPLETED && s != ReleasePhase.FAILED) {
                    entry.setPhase("Pending");
                    entry.setStatus(ReleasePhase.QUEUED);
                }
            }
        }

        runtimeButtons.setVisible(false);
        runtimeButtons.setManaged(false);
        completionButtons.setVisible(true);
        completionButtons.setManaged(true);

        int total = ipQueue.size();
        int completed = completedCount.get();
        int failed = failedCount.get();
        int pending = stopRequested ? (total - completed - failed) : 0;
        int retryable = failed + pending;
        retryFailedBtn.setVisible(retryable > 0);
        retryFailedBtn.setManaged(retryable > 0);
        if (retryable > 0) {
            retryFailedBtn.setText(pending > 0
                    ? "Retry " + retryable + " Pending"
                    : "Retry " + retryable + " Failed");
        }
        long elapsed = (System.currentTimeMillis() - startTimeMs) / 1000;

        boolean allSuccess = failed == 0 && !stopRequested && completed > 0;

        completionSummary.getChildren().clear();

        String statusText;
        if (allSuccess) {
            statusText = "All " + completed + " IP(s) released successfully";
        } else if (stopRequested) {
            int notProcessed = total - completed - failed;
            boolean networkLost = !com.agency.mtacontrol.service.NetworkHealthCheck.isInternetAvailable();
            statusText = "Stopped — " + (networkLost ? "Network connection lost. " : "")
                    + completed + " released, " + notProcessed + " pending";
        } else {
            statusText = "Completed — " + completed + " released, " + failed + " failed";
        }
        String statusColor = allSuccess ? AppTheme.SUCCESS : stopRequested ? AppTheme.WARNING : AppTheme.DANGER;

        Label summaryHeader = new Label(statusText);
        summaryHeader.setStyle("-fx-font-size: 14px; -fx-font-weight: bold; -fx-text-fill: " +
                statusColor + ";");

        Label statsLabel = new Label(String.format(
                "Total: %d | Released: %d | Failed: %d | Disassociated: %d | PTR Cleared: %d | Duration: %s",
                total, completed, failed, disassociatedCount.get(),
                ptrClearedCount.get(), formatDuration(elapsed)));
        statsLabel.setStyle("-fx-font-size: 12px; -fx-text-fill: " + AppTheme.textSecondary() + ";");

        completionSummary.getChildren().addAll(summaryHeader, statsLabel);
        completionSummary.setPadding(new Insets(8, 16, 0, 16));
        completionSummary.setVisible(true);
        completionSummary.setManaged(true);

        if (allSuccess) {
            executionConsole.appendSuccess("All IPs released: " + completed + "/" + total +
                    " in " + formatDuration(elapsed));
            if (backgroundOperation == null) {
                ToastNotification.success("Released " + completed + " Elastic IP(s)");
            }
        } else if (stopRequested) {
            boolean networkLost = !com.agency.mtacontrol.service.NetworkHealthCheck.isInternetAvailable();
            executionConsole.appendWarning("Stopped" + (networkLost ? " (network lost)" : "") + ": "
                    + completed + " released, " + (total - completed - failed) + " pending");
        } else {
            executionConsole.appendError("Completed with errors: " + completed + " released, " +
                    failed + " failed in " + formatDuration(elapsed));
            if (backgroundOperation == null) {
                ToastNotification.warning("Released " + completed + " IPs, " + failed + " failed");
            }
        }

        if (backgroundOperation != null) {
            backgroundOperation.setProgress(100);
            backgroundOperation.setEndTime(LocalDateTime.now());
            if (allSuccess) {
                backgroundOperation.setStatus(OperationStatus.COMPLETED);
                backgroundOperation.setMessage(
                        "Released " + completed + "/" + total + " IPs");
            } else if (stopRequested) {
                backgroundOperation.setStatus(OperationStatus.CANCELLED);
                backgroundOperation.setMessage(
                        "Stopped: " + completed + " released, " + failed + " failed");
            } else {
                backgroundOperation.setStatus(OperationStatus.FAILED);
                backgroundOperation.setMessage(
                        "Completed: " + completed + " released, " + failed + " failed");
            }
        }

        updateOverallProgress();
        overallProgressBar.setStyle(
                "-fx-accent: " + (allSuccess ? AppTheme.SUCCESS : AppTheme.DANGER) + ";");
    }

    // ==================== Close Interception ====================

    private void handleCloseWhileRunning() {
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION);
        alert.setTitle("Operation in Progress");
        alert.setHeaderText("The release operation is still running");
        alert.setContentText("What would you like to do?");

        ButtonType bgBtn = new ButtonType("Move to Background");
        ButtonType stopBtnType = new ButtonType("Stop & Close");
        ButtonType cancelBtn = new ButtonType("Cancel", ButtonBar.ButtonData.CANCEL_CLOSE);

        alert.getButtonTypes().setAll(bgBtn, stopBtnType, cancelBtn);
        alert.showAndWait().ifPresent(bt -> {
            if (bt == bgBtn) {
                moveToBackground();
            } else if (bt == stopBtnType) {
                if (resilienceController != null) resilienceController.gracefulStop();
                stopRequested = true;
                isPaused = false;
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
        List<IpQueueEntry> failedEntries = ipQueue.stream()
                .filter(e -> e.getStatus() == ReleasePhase.FAILED
                        || (e.getStatus() != ReleasePhase.COMPLETED && e.getStatus() != ReleasePhase.FAILED))
                .filter(e -> e.getStatus() != ReleasePhase.COMPLETED)
                .collect(Collectors.toList());

        if (failedEntries.isEmpty()) {
            ToastNotification.info("No pending or failed IPs to retry");
            return;
        }

        // Reset entries for retry
        for (IpQueueEntry e : failedEntries) {
            e.setStatus(ReleasePhase.QUEUED);
            e.setPhase("Retry pending");
            e.getInfo().error = null;
            e.getInfo().released = false;
        }

        failedCount.set(0);

        completionSummary.setVisible(false);
        completionSummary.setManaged(false);
        completionButtons.setVisible(false);
        completionButtons.setManaged(false);
        runtimeButtons.setVisible(true);
        runtimeButtons.setManaged(true);

        isPaused = false;
        pauseBtn.setText("Pause");
        ((FontIcon) pauseBtn.getGraphic()).setIconCode(FontAwesomeSolid.PAUSE);

        executionConsole.appendPhase("Retrying " + failedEntries.size() + " failed IP(s)");

        isRunning = true;
        stopRequested = false;
        startTimeMs = System.currentTimeMillis();
        startElapsedTimer();

        orchestratorThread = new Thread(() -> {
            try {
                AWSNetworkService networkService = new AWSNetworkService(clientFactory);

                // Network check before retry
                if (!ensureNetworkAvailable()) { stopRequested = true; return; }

                // Retry disassociation for IPs that failed at that stage
                List<IpQueueEntry> needDisassociate = failedEntries.stream()
                        .filter(e -> e.getInfo().isAssociated)
                        .collect(Collectors.toList());

                if (!needDisassociate.isEmpty() && !stopRequested) {
                    ExecutorService executor = Executors.newFixedThreadPool(
                            Math.min(needDisassociate.size(), 10));
                    List<Future<?>> futures = new ArrayList<>();

                    for (IpQueueEntry entry : needDisassociate) {
                        futures.add(executor.submit(() -> {
                            if (stopRequested) return;
                            checkPause();

                            entry.setStatus(ReleasePhase.DISASSOCIATING);
                            entry.setPhase("Retrying disassociate...");

                            try {
                                awsRateLimiter.acquire();
                                try {
                                    networkService.disassociateElasticIp(
                                            entry.getInfo().associationId);
                                    entry.getInfo().isAssociated = false;
                                    entry.getInfo().disassociateSuccess = true;
                                    disassociatedCount.incrementAndGet();

                                    entry.setStatus(ReleasePhase.WAITING_PTR);
                                    entry.setPhase("Disassociated");
                                } finally {
                                    awsRateLimiter.release();
                                }
                            } catch (Exception e) {
                                if (com.agency.mtacontrol.service.cloud.AWSNetworkService.isRetryableError(e)
                                        && !com.agency.mtacontrol.service.NetworkHealthCheck.isInternetAvailable()) {
                                    Platform.runLater(() -> executionConsole.appendWarning(
                                            "Network error detected during retry disassociate — pausing"));
                                    stopRequested = true;
                                    return;
                                }
                                entry.getInfo().error =
                                        "Disassociate retry failed: " + com.agency.mtacontrol.service.ErrorSuggestionEngine.friendly(e);
                                entry.setStatus(ReleasePhase.FAILED);
                                entry.setPhase("Disassociate retry failed");
                                failedCount.incrementAndGet();
                            }
                        }));
                    }

                    for (Future<?> f : futures) {
                        try { f.get(); } catch (Exception ex) { /* logged */ }
                    }
                    executor.shutdown();
                }

                // Release all retry entries that are not failed
                List<IpQueueEntry> readyToRelease = failedEntries.stream()
                        .filter(e -> e.getStatus() != ReleasePhase.FAILED)
                        .collect(Collectors.toList());

                if (!readyToRelease.isEmpty() && !stopRequested) {
                    for (IpQueueEntry entry : readyToRelease) {
                        entry.setStatus(ReleasePhase.WAITING_PTR);
                        entry.setPhase("Ready for release");
                    }
                    releaseIpsBatch(readyToRelease, networkService);
                }

            } catch (Exception ex) {
                log.error("Retry orchestrator error", ex);
            } finally {
                isRunning = false;
                Platform.runLater(this::showCompletionState);
            }
        }, "release-elastic-ips-retry");
        orchestratorThread.setDaemon(true);
        orchestratorThread.start();
    }

    // ==================== Copy Results ====================

    private void copyResults() {
        StringBuilder sb = new StringBuilder();
        sb.append("IP Address\tAllocation ID\tStatus\tPhase\tAssociation\tError\n");

        for (IpQueueEntry e : ipQueue) {
            sb.append(e.getPublicIp()).append("\t");
            sb.append(e.getAllocationId()).append("\t");
            sb.append(e.getStatus().label).append("\t");
            sb.append(e.getPhase()).append("\t");
            sb.append(e.isAssociated() ? e.getInfo().instanceId : "—").append("\t");
            sb.append(e.getInfo().error != null ? e.getInfo().error : "—");
            sb.append("\n");
        }

        ClipboardContent content = new ClipboardContent();
        content.putString(sb.toString());
        Clipboard.getSystemClipboard().setContent(content);
        ToastNotification.success("Results copied to clipboard");
    }

    // ==================== Helpers ====================

    private void logToBackground(String msg, boolean isError) {
        if (backgroundOperation != null) {
            if (isError) backgroundOperation.addError(msg);
            else backgroundOperation.addLog(msg);
        }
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
                new javafx.animation.KeyFrame(javafx.util.Duration.seconds(1),
                        e -> updateOverallProgress())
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
