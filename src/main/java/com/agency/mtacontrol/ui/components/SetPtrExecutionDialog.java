package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.model.Credentials;
import com.agency.mtacontrol.model.IpAllocation;
import com.agency.mtacontrol.model.Vault;
import com.agency.mtacontrol.security.VaultService;
import com.agency.mtacontrol.service.OperationManager;
import com.agency.mtacontrol.service.OperationManager.Operation;
import com.agency.mtacontrol.service.OperationManager.OperationStatus;
import com.agency.mtacontrol.service.OperationManager.OperationType;
import com.agency.mtacontrol.service.cloud.AWSClientFactory;
import com.agency.mtacontrol.service.cloud.AWSNetworkService;
import com.agency.mtacontrol.service.cloud.AWSSessionManager;
import com.agency.mtacontrol.service.dns.CloudflareDnsService;
import com.agency.mtacontrol.service.dns.DesecAccountManager;
import com.agency.mtacontrol.service.dns.DesecDnsService;
import com.agency.mtacontrol.service.dns.DnsProvider;
import com.agency.mtacontrol.service.dns.DnsVerificationService;
import com.agency.mtacontrol.service.dns.GodaddyDnsService;
import com.agency.mtacontrol.service.dns.NamecheapDnsService;
import com.agency.mtacontrol.ui.components.execution.ExecutionConsole;
import com.agency.mtacontrol.ui.components.execution.ErrorSummaryPanel;
import com.agency.mtacontrol.ui.components.execution.PhaseProgressBar;
import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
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
 * Professional execution dialog for Set PTR operations.
 * Shows per-group progress, live logs, pause/resume/stop, and move-to-background support.
 * Follows the same pattern as IPOperationDialog.
 */
public class SetPtrExecutionDialog extends Stage {

    private static final Logger log = LoggerFactory.getLogger(SetPtrExecutionDialog.class);

    // ==================== Group Status ====================

    public enum GroupStatus {
        QUEUED("Queued", AppTheme.NEUTRAL),
        DNS_SETUP("DNS Setup", AppTheme.INFO),
        DNS_RECORDS("Creating A Records", AppTheme.INFO),
        PROPAGATING("Propagating", AppTheme.WARNING),
        VERIFYING_DNS("Verifying DNS", AppTheme.ACCENT),
        SETTING_PTR("Setting PTR", AppTheme.PRIMARY),
        COMPLETED("Completed", AppTheme.SUCCESS),
        FAILED("Failed", AppTheme.DANGER),
        SKIPPED("Skipped", AppTheme.NEUTRAL_LIGHT);

        final String label;
        final String color;

        GroupStatus(String label, String color) {
            this.label = label;
            this.color = color;
        }
    }

    // ==================== Per-IP Status Enums ====================

    public enum DnsStatus {
        PENDING("Pending"), CREATED("Created"), FAILED("Failed"), SKIPPED("Skipped");
        final String label;
        DnsStatus(String label) { this.label = label; }
    }

    public enum PtrStatus {
        PENDING("Pending"), SET("Set"), FAILED("Failed"), SKIPPED("Skipped");
        final String label;
        PtrStatus(String label) { this.label = label; }
    }

    // ==================== Group Queue Entry ====================

    public static class GroupQueueEntry {
        private final SetPtrDialog.PtrGroupConfig config;
        private final String groupName;
        private final String domain;
        private final int ipCount;

        private final ObjectProperty<GroupStatus> status = new SimpleObjectProperty<>(GroupStatus.QUEUED);
        private final StringProperty phase = new SimpleStringProperty("Waiting");
        private final DoubleProperty progress = new SimpleDoubleProperty(0);
        private final IntegerProperty completedIPs = new SimpleIntegerProperty(0);
        private final IntegerProperty errorCount = new SimpleIntegerProperty(0);

        private final ObservableList<IpResult> ipResults = FXCollections.synchronizedObservableList(
                FXCollections.observableArrayList());
        private final PhaseProgressBar phaseProgressBar = new PhaseProgressBar(
                "DNS Setup", "A Records", "Propagation", "Verify DNS", "Set PTR");

        public GroupQueueEntry(SetPtrDialog.PtrGroupConfig config) {
            this.config = config;
            this.groupName = config.name;
            if (config.manualDomain) {
                this.domain = config.manualDomainValue;
            } else if (config.createNewDomain) {
                // .dedyn.io suffix only for DeSec domains
                if ("DESEC".equals(config.providerType)) {
                    this.domain = config.newDomainName.endsWith(".dedyn.io")
                            ? config.newDomainName : config.newDomainName + ".dedyn.io";
                } else {
                    this.domain = config.newDomainName;
                }
            } else {
                this.domain = config.dnsDomain;
            }
            this.ipCount = config.ips.size();
        }

        public SetPtrDialog.PtrGroupConfig getConfig() { return config; }
        public String getGroupName() { return groupName; }
        public String getDomain() { return domain; }
        public int getIpCount() { return ipCount; }
        public ObservableList<IpResult> getIpResults() { return ipResults; }
        public PhaseProgressBar getPhaseProgressBar() { return phaseProgressBar; }

        public GroupStatus getStatus() { return status.get(); }
        public ObjectProperty<GroupStatus> statusProperty() { return status; }
        public void setStatus(GroupStatus s) { Platform.runLater(() -> status.set(s)); }

        public String getPhase() { return phase.get(); }
        public StringProperty phaseProperty() { return phase; }
        public void setPhase(String p) { Platform.runLater(() -> phase.set(p)); }

        public double getProgress() { return progress.get(); }
        public DoubleProperty progressProperty() { return progress; }
        public void setProgress(double p) { Platform.runLater(() -> progress.set(p)); }

        public int getCompletedIPs() { return completedIPs.get(); }
        public IntegerProperty completedIPsProperty() { return completedIPs; }
        public void setCompletedIPs(int n) { Platform.runLater(() -> completedIPs.set(n)); }

        public int getErrorCount() { return errorCount.get(); }
        public IntegerProperty errorCountProperty() { return errorCount; }
        public void setErrorCount(int n) { Platform.runLater(() -> errorCount.set(n)); }
    }

    // ==================== IP Result ====================

    public static class IpResult {
        public final String publicIp;
        public final String allocationId;
        public final String hostname;
        public final String instanceName;

        private final ObjectProperty<DnsStatus> dnsStatus = new SimpleObjectProperty<>(DnsStatus.PENDING);
        private final ObjectProperty<PtrStatus> ptrStatus = new SimpleObjectProperty<>(PtrStatus.PENDING);
        private final StringProperty errorMessage = new SimpleStringProperty();

        public IpResult(IpAllocation ip, String hostname) {
            this.publicIp = ip.getPublicIp();
            this.allocationId = ip.getAllocationId();
            this.hostname = hostname;
            this.instanceName = ip.getInstanceName() != null ? ip.getInstanceName() :
                    (ip.getInstanceId() != null ? ip.getInstanceId() : "unknown");
        }

        public DnsStatus getDnsStatus() { return dnsStatus.get(); }
        public ObjectProperty<DnsStatus> dnsStatusProperty() { return dnsStatus; }
        public void setDnsStatus(DnsStatus s) { Platform.runLater(() -> dnsStatus.set(s)); }

        public PtrStatus getPtrStatus() { return ptrStatus.get(); }
        public ObjectProperty<PtrStatus> ptrStatusProperty() { return ptrStatus; }
        public void setPtrStatus(PtrStatus s) { Platform.runLater(() -> ptrStatus.set(s)); }

        public String getErrorMessage() { return errorMessage.get(); }
        public StringProperty errorMessageProperty() { return errorMessage; }
        public void setErrorMessage(String msg) { Platform.runLater(() -> errorMessage.set(msg)); }

        // Backward-compatible accessors
        public boolean isPtrSuccess() { return ptrStatus.get() == PtrStatus.SET; }
        public String getError() { return errorMessage.get(); }
    }

    // ==================== Fields ====================

    private final VaultService vaultService;
    private final AWSSessionManager awsSessionManager;
    private final Vault.Settings settings;
    private final int propagationDelay;
    private final Runnable onComplete;
    private final Semaphore awsRateLimiter;
    // Limits concurrent DeSec API calls across all groups to prevent mass 429 throttling
    private final Semaphore dnsRateLimiter = new Semaphore(3);

    private final ObservableList<GroupQueueEntry> groupQueue = FXCollections.observableArrayList();

    // Resilience controller
    private com.agency.mtacontrol.service.resilience.ResilientOperationController<String> resilienceController;

    // Execution state
    private volatile boolean isRunning = false;
    private volatile boolean isPaused = false;
    private volatile boolean stopRequested = false;
    private Thread orchestratorThread;
    private final Object pauseLock = new Object();

    // UI components
    private TableView<GroupQueueEntry> groupTable;
    private TableView<IpResult> ipDetailTable;
    private StackPane phaseProgressBarContainer;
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

    // Background operation
    private volatile Operation backgroundOperation;
    private javafx.animation.Timeline elapsedTimer;

    // ==================== Constructor ====================

    public SetPtrExecutionDialog(List<SetPtrDialog.PtrGroupConfig> groups,
                                  VaultService vaultService,
                                  AWSSessionManager awsSessionManager,
                                  Vault.Settings settings,
                                  int propagationDelay,
                                  Runnable onComplete) {
        this.vaultService = vaultService;
        this.awsSessionManager = awsSessionManager;
        this.settings = settings;
        this.propagationDelay = propagationDelay;
        this.onComplete = onComplete;

        int maxConcurrent = (settings != null) ? settings.getGlobalMaxConcurrentAwsCalls() : 15;
        this.awsRateLimiter = new Semaphore(maxConcurrent);

        int totalIps = 0;
        for (SetPtrDialog.PtrGroupConfig g : groups) {
            groupQueue.add(new GroupQueueEntry(g));
            totalIps += g.ips.size();
        }
        totalIPsAll.set(totalIps);

        initModality(Modality.NONE);
        setTitle("Set PTR Records");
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

        groupTable = buildGroupTable();
        groupTable.setPrefHeight(160);

        phaseProgressBarContainer = new StackPane();
        phaseProgressBarContainer.setVisible(false);
        phaseProgressBarContainer.setManaged(false);

        ipDetailTable = buildIpDetailTable();
        VBox.setVgrow(ipDetailTable, Priority.ALWAYS);
        ipDetailTable.setPrefHeight(180);
        ipDetailTable.setVisible(false);
        ipDetailTable.setManaged(false);

        // Wire group table selection → show IP detail + phase bar for selected group
        groupTable.getSelectionModel().selectedItemProperty().addListener((obs, oldVal, newVal) -> {
            if (newVal != null) {
                ipDetailTable.setItems(newVal.getIpResults());
                ipDetailTable.setVisible(true);
                ipDetailTable.setManaged(true);

                phaseProgressBarContainer.getChildren().setAll(newVal.getPhaseProgressBar());
                phaseProgressBarContainer.setVisible(true);
                phaseProgressBarContainer.setManaged(true);
            } else {
                ipDetailTable.setVisible(false);
                ipDetailTable.setManaged(false);
                phaseProgressBarContainer.setVisible(false);
                phaseProgressBarContainer.setManaged(false);
            }
        });

        HBox overallProgressBox = buildOverallProgress();
        topSection.getChildren().addAll(groupTable, phaseProgressBarContainer, ipDetailTable, overallProgressBox);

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
        int totalIps = totalIPsAll.get();
        String title = "Setting PTR for " + totalIps + " IP(s) across " + groupQueue.size() + " group(s)";

        FontIcon icon = new FontIcon(FontAwesomeSolid.NETWORK_WIRED);
        icon.setIconSize(18);
        icon.setIconColor(javafx.scene.paint.Color.web(AppTheme.PRIMARY));

        Label titleLabel = new Label(title);
        titleLabel.setStyle("-fx-font-size: 16px; -fx-font-weight: 600; -fx-text-fill: " + AppTheme.textPrimary() + ";");

        int maxConcurrent = (settings != null) ? settings.getGlobalMaxConcurrentAwsCalls() : 15;
        Label subtitleLabel = new Label("Parallel groups | Max " + maxConcurrent + " concurrent AWS calls");
        subtitleLabel.setStyle("-fx-font-size: 12px; -fx-text-fill: " + AppTheme.textSecondary() + ";");

        VBox titleBox = new VBox(2, titleLabel, subtitleLabel);

        HBox header = new HBox(12, icon, titleBox);
        header.setAlignment(Pos.CENTER_LEFT);
        header.setStyle("-fx-background-color: " + AppTheme.bgSecondary() + "; -fx-border-color: " + AppTheme.border() + "; -fx-border-width: 0 0 1 0; -fx-padding: 16 24;");

        return header;
    }

    @SuppressWarnings("unchecked")
    private TableView<GroupQueueEntry> buildGroupTable() {
        TableView<GroupQueueEntry> table = new TableView<>(groupQueue);
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setStyle("-fx-font-size: 12px;");

        // # column
        TableColumn<GroupQueueEntry, Number> numCol = new TableColumn<>("#");
        numCol.setCellValueFactory(cd -> new SimpleIntegerProperty(groupQueue.indexOf(cd.getValue()) + 1));
        numCol.setPrefWidth(40);
        numCol.setMaxWidth(50);
        numCol.setStyle("-fx-alignment: CENTER;");

        // Group column (name + domain)
        TableColumn<GroupQueueEntry, String> nameCol = new TableColumn<>("Group");
        nameCol.setCellValueFactory(cd -> new SimpleStringProperty(cd.getValue().getGroupName()));
        nameCol.setPrefWidth(200);
        nameCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setGraphic(null);
                } else {
                    GroupQueueEntry entry = getTableView().getItems().get(getIndex());
                    Label name = new Label(item);
                    name.setStyle("-fx-font-weight: bold; -fx-font-size: 12px;");
                    Label domain = new Label(entry.getDomain());
                    domain.setStyle("-fx-font-size: 10px; -fx-text-fill: " + AppTheme.textSecondary() + ";");
                    VBox box = new VBox(1, name, domain);
                    setGraphic(box);
                }
            }
        });

        // Status column
        TableColumn<GroupQueueEntry, GroupStatus> statusCol = new TableColumn<>("Status");
        statusCol.setCellValueFactory(cd -> cd.getValue().statusProperty());
        statusCol.setPrefWidth(120);
        statusCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(GroupStatus item, boolean empty) {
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
        TableColumn<GroupQueueEntry, String> phaseCol = new TableColumn<>("Phase");
        phaseCol.setCellValueFactory(cd -> cd.getValue().phaseProperty());
        phaseCol.setPrefWidth(130);

        // Progress column
        TableColumn<GroupQueueEntry, Number> progressCol = new TableColumn<>("Progress");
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

                    GroupQueueEntry entry = getTableView().getItems().get(getIndex());
                    String barColor;
                    switch (entry.getStatus()) {
                        case COMPLETED -> barColor = AppTheme.SUCCESS;
                        case FAILED -> barColor = AppTheme.DANGER;
                        case SETTING_PTR -> barColor = AppTheme.PRIMARY;
                        default -> barColor = AppTheme.NEUTRAL_LIGHT;
                    }
                    bar.setStyle("-fx-accent: " + barColor + ";");
                    setGraphic(stack);
                }
            }
        });

        // IPs column
        TableColumn<GroupQueueEntry, String> ipsCol = new TableColumn<>("IPs");
        ipsCol.setCellValueFactory(cd -> {
            GroupQueueEntry e = cd.getValue();
            return Bindings.createStringBinding(
                    () -> e.getCompletedIPs() + "/" + e.getIpCount(),
                    e.completedIPsProperty()
            );
        });
        ipsCol.setPrefWidth(70);
        ipsCol.setStyle("-fx-alignment: CENTER;");

        // Errors column
        TableColumn<GroupQueueEntry, Number> errCol = new TableColumn<>("Errors");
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

    @SuppressWarnings("unchecked")
    private TableView<IpResult> buildIpDetailTable() {
        TableView<IpResult> table = new TableView<>();
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setStyle("-fx-font-size: 11px;");
        table.setPlaceholder(new Label("Select a group to see per-IP details"));

        // IP Address column
        TableColumn<IpResult, String> ipCol = new TableColumn<>("IP Address");
        ipCol.setCellValueFactory(cd -> new SimpleStringProperty(cd.getValue().publicIp));
        ipCol.setPrefWidth(130);
        ipCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) { setText(null); setStyle(""); }
                else {
                    setText(item);
                    setStyle("-fx-font-family: 'Consolas', 'SF Mono', 'DejaVu Sans Mono', 'Liberation Mono', monospace; -fx-font-size: 11px;");
                }
            }
        });

        // Instance column
        TableColumn<IpResult, String> instCol = new TableColumn<>("Instance");
        instCol.setCellValueFactory(cd -> new SimpleStringProperty(cd.getValue().instanceName));
        instCol.setPrefWidth(100);

        // Hostname column
        TableColumn<IpResult, String> hostCol = new TableColumn<>("Hostname");
        hostCol.setCellValueFactory(cd -> new SimpleStringProperty(cd.getValue().hostname));
        hostCol.setPrefWidth(200);
        hostCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) { setText(null); setGraphic(null); setTooltip(null); }
                else {
                    setText(item);
                    setStyle("-fx-font-family: 'Consolas', 'SF Mono', 'DejaVu Sans Mono', 'Liberation Mono', monospace; -fx-font-size: 11px;");
                    setTooltip(new Tooltip(item));
                }
            }
        });

        // DNS Status column
        TableColumn<IpResult, DnsStatus> dnsCol = new TableColumn<>("DNS");
        dnsCol.setCellValueFactory(cd -> cd.getValue().dnsStatusProperty());
        dnsCol.setPrefWidth(85);
        dnsCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(DnsStatus item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) { setGraphic(null); }
                else {
                    StatusBadge badge = switch (item) {
                        case PENDING -> new StatusBadge("Pending", StatusBadge.Status.PENDING, StatusBadge.Style.PILL);
                        case CREATED -> new StatusBadge("Created", StatusBadge.Status.SUCCESS, StatusBadge.Style.PILL);
                        case FAILED -> new StatusBadge("Failed", StatusBadge.Status.ERROR, StatusBadge.Style.PILL);
                        case SKIPPED -> new StatusBadge("Skipped", StatusBadge.Status.NEUTRAL, StatusBadge.Style.PILL);
                    };
                    setGraphic(badge);
                }
            }
        });

        // PTR Status column
        TableColumn<IpResult, PtrStatus> ptrCol = new TableColumn<>("PTR");
        ptrCol.setCellValueFactory(cd -> cd.getValue().ptrStatusProperty());
        ptrCol.setPrefWidth(85);
        ptrCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(PtrStatus item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) { setGraphic(null); }
                else {
                    StatusBadge badge = switch (item) {
                        case PENDING -> new StatusBadge("Pending", StatusBadge.Status.PENDING, StatusBadge.Style.PILL);
                        case SET -> new StatusBadge("Set", StatusBadge.Status.SUCCESS, StatusBadge.Style.PILL);
                        case FAILED -> new StatusBadge("Failed", StatusBadge.Status.ERROR, StatusBadge.Style.PILL);
                        case SKIPPED -> new StatusBadge("Skipped", StatusBadge.Status.NEUTRAL, StatusBadge.Style.PILL);
                    };
                    setGraphic(badge);
                }
            }
        });

        // Error column
        TableColumn<IpResult, String> errCol = new TableColumn<>("Error");
        errCol.setCellValueFactory(cd -> cd.getValue().errorMessageProperty());
        errCol.setPrefWidth(150);
        errCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null || item.isBlank()) {
                    setText(null); setTooltip(null); setStyle("");
                } else {
                    setText(item);
                    setStyle("-fx-text-fill: " + AppTheme.DANGER + "; -fx-font-size: 10px;");
                    setTooltip(new Tooltip(item));
                }
            }
        });

        table.getColumns().addAll(ipCol, instCol, hostCol, dnsCol, ptrCol, errCol);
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
        pauseBtn = createActionButton("Pause", FontAwesomeSolid.PAUSE, AppTheme.WARNING);
        pauseBtn.setOnAction(e -> togglePause());

        stopBtn = createActionButton("Stop", FontAwesomeSolid.STOP, AppTheme.DANGER);
        stopBtn.setOnAction(e -> confirmStop());

        moveToBackgroundBtn = createActionButton("Move to Background", FontAwesomeSolid.WINDOW_MINIMIZE, AppTheme.INFO);
        moveToBackgroundBtn.setOnAction(e -> moveToBackground());

        runtimeButtons = new HBox(8, pauseBtn, stopBtn, moveToBackgroundBtn);
        runtimeButtons.setAlignment(Pos.CENTER_LEFT);

        copyResultsBtn = createActionButton("Copy Results", FontAwesomeSolid.COPY, AppTheme.NEUTRAL);
        copyResultsBtn.setOnAction(e -> copyResults());

        retryFailedBtn = createActionButton("Retry Failed", FontAwesomeSolid.REDO, AppTheme.WARNING);
        retryFailedBtn.setOnAction(e -> retryFailed());

        closeBtn = createActionButton("Close", FontAwesomeSolid.TIMES, AppTheme.NEUTRAL_DARK);
        closeBtn.setOnAction(e -> { if (resilienceController != null) resilienceController.dispose(); stopElapsedTimer(); close(); });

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
        startTimeMs = System.currentTimeMillis();
        startElapsedTimer();

        resilienceController = new com.agency.mtacontrol.service.resilience.ResilientOperationController<>("Set PTR");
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

        executionConsole.appendPhase("Starting PTR setup for " + groupQueue.size() +
                " group(s), " + totalIPsAll.get() + " IP(s)");

        orchestratorThread = new Thread(() -> {
            try {
                // ─── PHASE A: DNS for ALL groups in parallel ───
                // Network check before DNS phase
                if (!ensureNetworkAvailable()) { stopRequested = true; return; }

                Platform.runLater(() -> executionConsole.appendPhase(
                        "Phase 1: DNS setup for all groups in parallel"));

                ExecutorService dnsExecutor = Executors.newFixedThreadPool(
                        Math.min(groupQueue.size(), 8));
                List<Future<?>> dnsFutures = new ArrayList<>();

                for (GroupQueueEntry entry : groupQueue) {
                    dnsFutures.add(dnsExecutor.submit(() -> {
                        if (stopRequested) return;
                        checkPause();
                        if (stopRequested) return;
                        processGroupDns(entry);
                    }));
                }

                for (Future<?> f : dnsFutures) {
                    try { f.get(); } catch (Exception ex) { log.error("DNS phase error", ex); }
                }
                dnsExecutor.shutdown();

                if (stopRequested) return;

                // ─── PHASE B: PTR for ALL groups in parallel (safe AWS calls) ───
                // Network check before PTR phase
                if (!ensureNetworkAvailable()) { stopRequested = true; return; }

                Platform.runLater(() -> executionConsole.appendPhase(
                        "Phase 2: Setting PTR records on AWS for all groups"));

                AWSClientFactory factory = new AWSClientFactory(awsSessionManager);
                AWSNetworkService networkService = new AWSNetworkService(factory);

                ExecutorService ptrGroupExecutor = Executors.newFixedThreadPool(
                        Math.min(groupQueue.size(), 4));
                List<Future<?>> ptrFutures = new ArrayList<>();

                for (GroupQueueEntry entry : groupQueue) {
                    if (entry.getStatus() == GroupStatus.FAILED) continue;
                    ptrFutures.add(ptrGroupExecutor.submit(() -> {
                        if (stopRequested) return;
                        checkPause();
                        if (stopRequested) return;
                        processGroupPtr(entry, networkService);
                    }));
                }

                for (Future<?> f : ptrFutures) {
                    try { f.get(); } catch (Exception ex) { log.error("PTR phase error", ex); }
                }
                ptrGroupExecutor.shutdown();

            } catch (Exception ex) {
                log.error("Orchestrator error", ex);
                Platform.runLater(() -> executionConsole.appendError("Orchestrator error: " + ex.getMessage()));
            } finally {
                isRunning = false;
                Platform.runLater(() -> {
                    showCompletionState();
                    if (onComplete != null) onComplete.run();
                });
            }
        }, "ptr-execution-orchestrator");
        orchestratorThread.setDaemon(true);
        orchestratorThread.start();
    }

    /**
     * Create a DnsProvider for the given group configuration.
     */
    private DnsProvider createDnsProvider(SetPtrDialog.PtrGroupConfig group, String fullDomain) {
        Credentials cred = group.credentials;
        if (cred == null) return null;
        return switch (group.providerType) {
            case "DESEC" -> {
                Credentials.DesecCredentials dc = (Credentials.DesecCredentials) cred;
                String domainName = fullDomain.replace(".dedyn.io", "");
                yield new DesecDnsService(dc.getApiToken(), domainName);
            }
            case "CLOUDFLARE" -> new CloudflareDnsService((Credentials.CloudflareCredentials) cred);
            case "NAMECHEAP" -> new NamecheapDnsService((Credentials.NamecheapCredentials) cred, fullDomain);
            case "GODADDY" -> new GodaddyDnsService((Credentials.GodaddyCredentials) cred, fullDomain);
            default -> null;
        };
    }

    /**
     * DNS phase: domain setup, A records, propagation, verification.
     * Runs in parallel for all groups.
     */
    private void processGroupDns(GroupQueueEntry entry) {
        SetPtrDialog.PtrGroupConfig group = entry.getConfig();
        String name = entry.getGroupName();
        String fullDomain = entry.getDomain();
        PhaseProgressBar phases = entry.getPhaseProgressBar();

        // ─── Populate IpResults early so the detail table shows all IPs immediately ───
        entry.getIpResults().clear();
        for (int i = 0; i < group.ips.size(); i++) {
            IpAllocation ip = group.ips.get(i);
            String hostname = SetPtrDialog.generateHostname(ip.getPublicIp(), group.pattern,
                    fullDomain, group.startIndex + i);
            entry.getIpResults().add(new IpResult(ip, hostname));
        }

        // Log group details
        Map<String, List<IpAllocation>> instanceIps = new LinkedHashMap<>();
        for (IpAllocation ip : group.ips) {
            String instName = ip.getInstanceName() != null ? ip.getInstanceName() :
                    (ip.getInstanceId() != null ? ip.getInstanceId() : "unknown");
            instanceIps.computeIfAbsent(instName, k -> new ArrayList<>()).add(ip);
        }
        String instanceSummary = instanceIps.entrySet().stream()
                .map(e -> e.getKey() + " (" + e.getValue().size() + " IPs)")
                .collect(Collectors.joining(", "));

        Platform.runLater(() -> {
            executionConsole.appendPhase(
                    "Group: " + name + " — " + group.ips.size() + " IPs on " + fullDomain);
            executionConsole.appendInfo(
                    "[" + name + "] Instances: " + instanceSummary);
        });

        try {
            // ─── DNS Setup (skip for manual domains) ───
            if (!group.manualDomain && group.credentials != null) {

                // Phase 1: Domain setup
                phases.startPhase(0);
                entry.setStatus(GroupStatus.DNS_SETUP);
                entry.setPhase("Domain setup");

                DnsProvider dnsProvider = createDnsProvider(group, fullDomain);
                if (dnsProvider == null) {
                    phases.failPhase(0);
                    entry.setStatus(GroupStatus.FAILED);
                    entry.setPhase("Unsupported DNS provider: " + group.providerType);
                    Platform.runLater(() -> executionConsole.appendError(
                            "[" + name + "] Unsupported DNS provider: " + group.providerType));
                    return;
                }

                try {
                    boolean connected = dnsProvider.testConnection();
                    if (connected) {
                        Platform.runLater(() -> executionConsole.appendInfo(
                                "[" + name + "] DNS provider connection verified"));
                    } else {
                        Platform.runLater(() -> executionConsole.appendWarning(
                                "[" + name + "] DNS provider connection test returned false — will attempt anyway"));
                    }
                } catch (Exception e) {
                    String friendlyMsg = com.agency.mtacontrol.service.ErrorSuggestionEngine.friendly(e);
                    Platform.runLater(() -> executionConsole.appendWarning(
                            "[" + name + "] DNS pre-flight check skipped: " + friendlyMsg));
                }

                // Domain creation — DeSec-only
                if (group.createNewDomain && "DESEC".equals(group.providerType)) {
                    if (stopRequested) { markStopped(entry); return; }
                    entry.setPhase("Creating domain " + fullDomain);
                    Platform.runLater(() -> executionConsole.appendInfo(
                            "[" + name + "] Creating domain: " + fullDomain));

                    Credentials.DesecCredentials dc = (Credentials.DesecCredentials) group.credentials;
                    DesecAccountManager manager = new DesecAccountManager();
                    DesecAccountManager.DomainSwitchResult switchResult =
                            manager.switchDomain(dc.getApiToken(), group.newDomainName);

                    if (!switchResult.success) {
                        phases.failPhase(0);
                        entry.setStatus(GroupStatus.FAILED);
                        entry.setPhase("Domain creation failed");
                        String err = "Failed to create domain: " + switchResult.error;
                        Platform.runLater(() -> {
                            executionConsole.appendError("[" + name + "] " + err);
                            errorSummaryPanel.addError(err, name);
                        });
                        logToBackground("[" + name + "] " + err, true);
                        return;
                    }

                    Platform.runLater(() -> executionConsole.appendSuccess(
                            "[" + name + "] Domain created: " + fullDomain));

                    String domainName = fullDomain.replace(".dedyn.io", "");
                    dc.setDomain(domainName);
                    if (vaultService != null) vaultService.saveCurrentVault();
                    dnsProvider = createDnsProvider(group, fullDomain);
                    Thread.sleep(2000);
                } else {
                    Platform.runLater(() -> executionConsole.appendInfo(
                            "[" + name + "] Using existing domain: " + fullDomain));
                }
                phases.completePhase(0);
                entry.setProgress(10);

                // Phase 2: DNS A Records
                phases.startPhase(1);
                entry.setStatus(GroupStatus.DNS_RECORDS);
                entry.setPhase("Creating A records");

                boolean dnsCreated;
                if (group.useWildcard) {
                    dnsCreated = createWildcardRecords(entry, dnsProvider, fullDomain, group);
                } else {
                    dnsCreated = createIndividualRecords(entry, dnsProvider, fullDomain, group);
                }

                if (dnsCreated) {
                    phases.completePhase(1);
                } else {
                    phases.failPhase(1);
                }
                entry.setProgress(35);

                // Phase 3: Propagation + Verification
                if (propagationDelay > 0 && dnsCreated) {
                    phases.startPhase(2);
                    entry.setStatus(GroupStatus.PROPAGATING);
                    for (int remaining = propagationDelay; remaining > 0; remaining--) {
                        if (stopRequested) { markStopped(entry); return; }
                        checkPause();
                        int mins = remaining / 60;
                        int secs = remaining % 60;
                        entry.setPhase(String.format("Propagation %d:%02d", mins, secs));
                        entry.setProgress(35.0 + (10.0 * (1.0 - (double) remaining / propagationDelay)));
                        Thread.sleep(1000);
                    }
                    phases.completePhase(2);

                    phases.startPhase(3);
                    entry.setStatus(GroupStatus.VERIFYING_DNS);
                    entry.setPhase("Verifying DNS");
                    verifyDnsPropagation(entry, group, fullDomain);
                    phases.completePhase(3);
                } else if (!dnsCreated) {
                    phases.skipPhase(2);
                    phases.skipPhase(3);
                } else {
                    phases.completePhase(2);
                    phases.completePhase(3);
                }
                entry.setProgress(50);
                entry.setPhase("DNS done — waiting for PTR");

            } else {
                Platform.runLater(() -> executionConsole.appendInfo(
                        "[" + name + "] Manual domain — skipping DNS setup"));
                for (IpResult r : entry.getIpResults()) {
                    r.setDnsStatus(DnsStatus.SKIPPED);
                }
                phases.skipPhase(0);
                phases.skipPhase(1);
                phases.skipPhase(2);
                phases.skipPhase(3);
                entry.setProgress(50);
            }

        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            entry.setStatus(GroupStatus.FAILED);
            entry.setPhase("Interrupted");
        } catch (Exception ex) {
            log.error("Group {} DNS failed", name, ex);
            entry.setStatus(GroupStatus.FAILED);
            entry.setPhase("DNS Error");
            Platform.runLater(() -> {
                executionConsole.appendError("[" + name + "] " + ex.getMessage());
                errorSummaryPanel.addError(ex.getMessage(), name);
            });
        } finally {
            Platform.runLater(this::updateOverallProgress);
        }
    }

    /**
     * PTR phase: set reverse DNS on AWS.
     * Runs after ALL groups finish DNS, keeping AWS calls safe.
     */
    private void processGroupPtr(GroupQueueEntry entry, AWSNetworkService networkService) {
        String name = entry.getGroupName();
        String fullDomain = entry.getDomain();
        PhaseProgressBar phases = entry.getPhaseProgressBar();

        try {
            if (stopRequested) { markStopped(entry); return; }
            phases.startPhase(4);
            entry.setStatus(GroupStatus.SETTING_PTR);
            entry.setPhase("Setting PTR records");
            setPtrRecords(entry, networkService, fullDomain);

            if (entry.getErrorCount() == 0) {
                phases.completePhase(4);
                entry.setStatus(GroupStatus.COMPLETED);
                entry.setPhase("Complete");
                entry.setProgress(100);
                Platform.runLater(() -> executionConsole.appendSuccess(
                        "[" + name + "] All " + entry.getIpCount() + " PTR records set"));
            } else if (entry.getCompletedIPs() > entry.getErrorCount()) {
                phases.completePhase(4);
                entry.setStatus(GroupStatus.COMPLETED);
                entry.setPhase("Partial: " + (entry.getCompletedIPs() - entry.getErrorCount()) + "/" + entry.getIpCount());
                entry.setProgress(100);
            } else {
                phases.failPhase(4);
                entry.setStatus(GroupStatus.FAILED);
                entry.setPhase("PTR Failed");
            }
        } catch (Exception ex) {
            log.error("Group {} PTR failed", name, ex);
            phases.failPhase(4);
            entry.setStatus(GroupStatus.FAILED);
            entry.setPhase("PTR Error");
            Platform.runLater(() -> {
                executionConsole.appendError("[" + name + "] PTR: " + ex.getMessage());
                errorSummaryPanel.addError("PTR: " + ex.getMessage(), name);
            });
        } finally {
            Platform.runLater(this::updateOverallProgress);
        }
    }

    // ==================== Phase 2: DNS A Records ====================

    private boolean createWildcardRecords(GroupQueueEntry entry, DnsProvider dnsProvider,
                                           String fullDomain, SetPtrDialog.PtrGroupConfig group) {
        String name = entry.getGroupName();
        List<IpResult> ipResults = entry.getIpResults();
        List<String> groupIps = ipResults.stream()
                .map(r -> r.publicIp).collect(Collectors.toList());

        // Delete old wildcard
        try { dnsProvider.deleteARecord("*"); } catch (Exception e) { /* ok */ }

        // Always try bulk first
        entry.setPhase("Creating wildcard *." + fullDomain);
        Platform.runLater(() -> executionConsole.appendInfo(
                "[" + name + "] Creating wildcard *." + fullDomain + " with " + groupIps.size() + " IPs"));
        try {
            dnsProvider.setARecords("*", groupIps, 3600);
            // Mark all IPs as DNS created
            for (IpResult r : ipResults) { r.setDnsStatus(DnsStatus.CREATED); }
            Platform.runLater(() -> executionConsole.appendSuccess(
                    "[" + name + "] Wildcard *." + fullDomain + " created with " + groupIps.size() + " IPs"));
            logToBackground("[" + name + "] Wildcard *." + fullDomain + ": " + groupIps.size() + " IPs", false);
            return true;
        } catch (Exception e) {
            // Mark all as failed
            String friendlyMsg = com.agency.mtacontrol.service.ErrorSuggestionEngine.friendly(e);
            for (IpResult r : ipResults) {
                r.setDnsStatus(DnsStatus.FAILED);
                r.setErrorMessage("Wildcard failed: " + friendlyMsg);
            }
            Platform.runLater(() -> {
                executionConsole.appendError("[" + name + "] Wildcard batch failed: " + friendlyMsg);
                errorSummaryPanel.addError("Wildcard failed: " + friendlyMsg, name);
            });
            logToBackground("[" + name + "] Wildcard failed: " + friendlyMsg, true);
        }
        return false;
    }

    private boolean createIndividualRecords(GroupQueueEntry entry, DnsProvider dnsProvider,
                                             String fullDomain, SetPtrDialog.PtrGroupConfig group) {
        String name = entry.getGroupName();
        List<IpResult> ipResults = entry.getIpResults();
        boolean isDeSec = dnsProvider instanceof DesecDnsService;

        // Build per-IP record info linked to IpResult
        record IpRecord(String subdomain, IpResult result) {}
        List<IpRecord> allRecords = new ArrayList<>();
        for (IpResult r : ipResults) {
            String subdomain = extractSubdomain(r.hostname, fullDomain);
            allRecords.add(new IpRecord(subdomain, r));
        }

        int totalRecords = allRecords.size();
        AtomicInteger totalCreated = new AtomicInteger(0);
        AtomicInteger totalFailed = new AtomicInteger(0);

        // ─── Tier 1: Full bulk (single API call for all records) ───
        Map<String, List<String>> batchRecords = new LinkedHashMap<>();
        for (IpRecord rec : allRecords) {
            batchRecords.computeIfAbsent(rec.subdomain(), k -> new ArrayList<>()).add(rec.result().publicIp);
        }
        entry.setPhase("Batch creating " + totalRecords + " A records");
        Platform.runLater(() -> executionConsole.appendInfo(
                "[" + name + "] Trying bulk creation of " + totalRecords + " A records"));
        try {
            dnsProvider.setARecordsBulk(batchRecords, 3600);
            for (IpResult r : ipResults) { r.setDnsStatus(DnsStatus.CREATED); }
            Platform.runLater(() -> executionConsole.appendSuccess(
                    "[" + name + "] Bulk created " + totalRecords + " A records"));
            logToBackground("[" + name + "] Bulk created " + totalRecords + " A records", false);
            return true;
        } catch (Exception batchErr) {
            Platform.runLater(() -> executionConsole.appendWarning(
                    "[" + name + "] Bulk failed: " + batchErr.getMessage()));
        }

        // ─── Tier 2: Chunked batches (5 records per chunk, in parallel) ───
        int chunkSize = 5;
        List<List<IpRecord>> chunks = new ArrayList<>();
        for (int i = 0; i < allRecords.size(); i += chunkSize) {
            chunks.add(allRecords.subList(i, Math.min(i + chunkSize, allRecords.size())));
        }

        List<IpRecord> failedFromChunks = Collections.synchronizedList(new ArrayList<>());

        Platform.runLater(() -> executionConsole.appendInfo(
                "[" + name + "] Trying " + chunks.size() + " chunked batches (" + chunkSize + " records each)"));
        entry.setPhase("Chunked batches 0/" + chunks.size());

        AtomicInteger chunksCompleted = new AtomicInteger(0);
        ExecutorService chunkExecutor = Executors.newFixedThreadPool(Math.min(chunks.size(), 8));
        List<Future<?>> chunkFutures = new ArrayList<>();

        for (List<IpRecord> chunk : chunks) {
            chunkFutures.add(chunkExecutor.submit(() -> {
                if (stopRequested) return;

                // Rate-limit concurrent DeSec API calls to avoid mass 429 throttling
                if (isDeSec) {
                    try { dnsRateLimiter.acquire(); } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt(); return;
                    }
                }

                Map<String, List<String>> chunkBatch = new LinkedHashMap<>();
                for (IpRecord rec : chunk) {
                    chunkBatch.computeIfAbsent(rec.subdomain(), k -> new ArrayList<>()).add(rec.result().publicIp);
                }

                try {
                    dnsProvider.setARecordsBulk(chunkBatch, 3600);
                    // Chunk succeeded — mark all as created
                    for (IpRecord rec : chunk) {
                        rec.result().setDnsStatus(DnsStatus.CREATED);
                        totalCreated.incrementAndGet();
                    }
                    int done = chunksCompleted.incrementAndGet();
                    entry.setPhase("Chunked batches " + done + "/" + chunks.size());
                    Platform.runLater(() -> executionConsole.appendInfo(
                            "[" + name + "] Chunk OK: " + chunk.size() + " records"));
                } catch (Exception e) {
                    // Chunk failed — queue for individual fallback
                    failedFromChunks.addAll(chunk);
                    int done = chunksCompleted.incrementAndGet();
                    entry.setPhase("Chunked batches " + done + "/" + chunks.size());
                    String friendlyMsg = com.agency.mtacontrol.service.ErrorSuggestionEngine.friendly(e);
                    Platform.runLater(() -> executionConsole.appendWarning(
                            "[" + name + "] Chunk failed (" + chunk.size() + " records): " + friendlyMsg));
                } finally {
                    if (isDeSec) dnsRateLimiter.release();
                }
            }));
        }

        for (Future<?> f : chunkFutures) {
            try { f.get(); } catch (Exception e) { log.warn("Chunk thread error", e); }
        }
        chunkExecutor.shutdown();

        // ─── Tier 3: Individual fallback (only for records from failed chunks) ───
        if (!failedFromChunks.isEmpty()) {
            Platform.runLater(() -> executionConsole.appendInfo(
                    "[" + name + "] Creating " + failedFromChunks.size() + " remaining records individually"));
            entry.setPhase("Individual " + totalCreated.get() + "/" + totalRecords);

            ExecutorService individualExecutor = Executors.newFixedThreadPool(
                    Math.min(failedFromChunks.size(), 10));
            List<Future<?>> indFutures = new ArrayList<>();

            for (IpRecord rec : failedFromChunks) {
                indFutures.add(individualExecutor.submit(() -> {
                    if (stopRequested) return;
                    checkPause();

                    // Rate-limit concurrent DeSec API calls to avoid mass 429 throttling
                    if (isDeSec) {
                        try { dnsRateLimiter.acquire(); } catch (InterruptedException ie) {
                            Thread.currentThread().interrupt(); return;
                        }
                    }

                    try {
                        dnsProvider.setARecord(rec.subdomain(), rec.result().publicIp, 3600);
                        rec.result().setDnsStatus(DnsStatus.CREATED);
                        int done = totalCreated.incrementAndGet();
                        entry.setPhase("A records " + (done + totalFailed.get()) + "/" + totalRecords);
                        Platform.runLater(() -> executionConsole.appendInfo(
                                "[" + name + "] " + rec.subdomain() + "." + fullDomain + " -> " + rec.result().publicIp));
                    } catch (Exception e) {
                        String errMsg = e.getMessage();
                        String friendlyMsg = com.agency.mtacontrol.service.ErrorSuggestionEngine.friendly(e);
                        boolean ipNotAllowed = isDeSec && errMsg != null && errMsg.contains("not allowed");
                        rec.result().setDnsStatus(ipNotAllowed ? DnsStatus.SKIPPED : DnsStatus.FAILED);
                        rec.result().setErrorMessage(ipNotAllowed ? "IP not allowed by DeSec" : "DNS: " + friendlyMsg);
                        totalFailed.incrementAndGet();
                        int done = totalCreated.get() + totalFailed.get();
                        entry.setPhase("A records " + done + "/" + totalRecords);
                        Platform.runLater(() -> executionConsole.appendWarning(
                                "[" + name + "] " + (ipNotAllowed ? "Skipped (IP not allowed): " : "Failed: ") +
                                rec.subdomain() + " (" + rec.result().publicIp + ")" +
                                (ipNotAllowed ? "" : " — " + friendlyMsg)));
                    } finally {
                        if (isDeSec) dnsRateLimiter.release();
                    }
                    // Minimal delay between submissions
                    try { Thread.sleep(isDeSec ? 100 : 50); } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                    }
                }));
            }

            for (Future<?> f : indFutures) {
                try { f.get(); } catch (Exception e) { log.warn("Individual DNS thread error", e); }
            }
            individualExecutor.shutdown();
        }

        int created = totalCreated.get();
        int failed = totalFailed.get();
        if (created > 0) {
            Platform.runLater(() -> executionConsole.appendSuccess(
                    "[" + name + "] Created " + created + "/" + totalRecords + " A records"
                    + (failed > 0 ? " (" + failed + " skipped/failed)" : "")));
            logToBackground("[" + name + "] Created " + created + "/" + totalRecords + " A records", false);
            return true;
        }
        return false;
    }

    // ==================== Phase 3.5: DNS Verification ====================

    private void verifyDnsPropagation(GroupQueueEntry entry, SetPtrDialog.PtrGroupConfig group,
                                       String fullDomain) {
        DnsVerificationService dnsVerifier = new DnsVerificationService();
        try {
            // Pick first IP to verify
            String sampleIp = group.ips.stream()
                    .map(IpAllocation::getPublicIp)
                    .findFirst().orElse(null);
            if (sampleIp == null) return;

            String sampleHostname;
            if (group.useWildcard) {
                sampleHostname = "verify-check." + fullDomain;
            } else {
                sampleHostname = SetPtrDialog.generateHostname(sampleIp, group.pattern,
                        fullDomain, group.startIndex);
            }

            entry.setPhase("Verifying: " + sampleHostname);
            DnsVerificationService.PropagationStatus status =
                    dnsVerifier.checkPropagation(sampleHostname,
                            DnsVerificationService.RecordType.A, sampleIp);

            String verifyMsg = String.format("DNS verification: %d/%d resolvers confirmed (%s)",
                    status.getPropagatedCount(), status.getTotalResolvers(),
                    status.isFullyPropagated() ? "fully propagated" : "partial");

            Platform.runLater(() -> executionConsole.appendInfo(
                    "[" + entry.getGroupName() + "] " + verifyMsg));
            logToBackground("[" + entry.getGroupName() + "] " + verifyMsg, false);

            if (status.getPropagatedCount() == 0) {
                Platform.runLater(() -> executionConsole.appendWarning(
                        "[" + entry.getGroupName() + "] DNS not yet propagated — PTR may fail"));
            }
        } catch (Exception e) {
            String friendlyMsg = com.agency.mtacontrol.service.ErrorSuggestionEngine.friendly(e);
            Platform.runLater(() -> executionConsole.appendWarning(
                    "[" + entry.getGroupName() + "] DNS verification failed: " + friendlyMsg));
        } finally {
            dnsVerifier.shutdown();
        }
    }

    // ==================== Phase 4: Set PTR on AWS ====================

    private void setPtrRecords(GroupQueueEntry entry, AWSNetworkService networkService,
                                String fullDomain) {
        String name = entry.getGroupName();
        List<IpResult> ipResults = entry.getIpResults();
        int total = ipResults.size();
        AtomicInteger processed = new AtomicInteger(0);
        AtomicInteger errors = new AtomicInteger(0);

        // Process in parallel with semaphore rate limiting
        ExecutorService ptrExecutor = Executors.newFixedThreadPool(Math.min(total, 10));
        List<Future<?>> futures = new ArrayList<>();

        for (IpResult ipResult : ipResults) {
            futures.add(ptrExecutor.submit(() -> {
                if (stopRequested) return;
                checkPause();
                if (stopRequested) return;

                // Skip non-Elastic IPs — only Elastic IPs support PTR
                if (ipResult.allocationId == null || ipResult.allocationId.isBlank()) {
                    ipResult.setPtrStatus(PtrStatus.SKIPPED);
                    Platform.runLater(() -> executionConsole.appendWarning(
                            "[" + name + "] Skipping PTR for " + ipResult.publicIp + " (no Elastic IP allocation)"));
                    int done = processed.incrementAndGet();
                    completedIPsAll.incrementAndGet();
                    entry.setCompletedIPs(done);
                    entry.setProgress(50.0 + (50.0 * done / total));
                    Platform.runLater(this::updateOverallProgress);
                    return;
                }

                try {
                    awsRateLimiter.acquire();
                    try {
                        networkService.setReverseDnsWithRetry(
                                ipResult.allocationId, ipResult.hostname, 3);
                        ipResult.setPtrStatus(PtrStatus.SET);
                        int done = processed.incrementAndGet();
                        completedIPsAll.incrementAndGet();
                        entry.setCompletedIPs(done);

                        double pct = 50.0 + (50.0 * done / total);
                        entry.setProgress(pct);
                        entry.setPhase("PTR " + done + "/" + total);

                        Platform.runLater(this::updateOverallProgress);
                        logToBackground("[" + name + "] PTR set: " + ipResult.publicIp + " -> " + ipResult.hostname, false);
                    } finally {
                        awsRateLimiter.release();
                    }
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                } catch (Exception e) {
                    // Network error — pause instead of marking all as failed
                    if (com.agency.mtacontrol.service.cloud.AWSNetworkService.isRetryableError(e)
                            && !com.agency.mtacontrol.service.NetworkHealthCheck.isInternetAvailable()) {
                        Platform.runLater(() -> executionConsole.appendWarning(
                                "Network error detected during PTR set — pausing operation"));
                        stopRequested = true;
                        return;
                    }
                    String friendlyMsg = com.agency.mtacontrol.service.ErrorSuggestionEngine.friendly(e);
                    ipResult.setPtrStatus(PtrStatus.FAILED);
                    ipResult.setErrorMessage(friendlyMsg);
                    int errCount = errors.incrementAndGet();
                    failedIPsAll.incrementAndGet();
                    entry.setErrorCount(errCount);

                    int done = processed.incrementAndGet();
                    entry.setCompletedIPs(done);
                    entry.setProgress(50.0 + (50.0 * done / total));

                    Platform.runLater(() -> {
                        executionConsole.appendError("[" + name + "] " + ipResult.publicIp + ": " + friendlyMsg);
                        errorSummaryPanel.addError(friendlyMsg, name + " / " + ipResult.publicIp);
                    });
                    logToBackground("[" + name + "] " + ipResult.publicIp + ": " + friendlyMsg, true);
                }
            }));
        }

        for (Future<?> f : futures) {
            try { f.get(); } catch (Exception ex) { /* logged above */ }
        }
        ptrExecutor.shutdown();
    }

    // ==================== Progress ====================

    private void updateOverallProgress() {
        int total = totalIPsAll.get();
        int completed = completedIPsAll.get();
        int failed = failedIPsAll.get();

        double progressSum = 0;
        int ipSum = 0;
        int remainingPropagationSecs = 0;
        for (GroupQueueEntry e : groupQueue) {
            int ips = e.getIpCount();
            ipSum += ips;
            if (e.getStatus() == GroupStatus.COMPLETED || e.getStatus() == GroupStatus.FAILED || e.getStatus() == GroupStatus.SKIPPED) {
                progressSum += ips;
            } else if (e.getProgress() > 0) {
                progressSum += ips * (e.getProgress() / 100.0);
            }
            // Track remaining propagation time for smarter ETA
            if (e.getStatus() == GroupStatus.PROPAGATING) {
                String phase = e.getPhase();
                if (phase != null && phase.startsWith("Propagation ")) {
                    String timeStr = phase.substring("Propagation ".length());
                    String[] parts = timeStr.split(":");
                    if (parts.length == 2) {
                        try {
                            remainingPropagationSecs = Integer.parseInt(parts[0]) * 60 + Integer.parseInt(parts[1]);
                        } catch (NumberFormatException ignored) {}
                    }
                }
            }
        }

        double overallPct = ipSum > 0 ? (progressSum / ipSum) * 100 : 0;

        long elapsedMs = System.currentTimeMillis() - startTimeMs;
        String elapsed = formatDuration(elapsedMs / 1000);

        // Smarter ETA: account for known fixed-time phases (propagation)
        String eta;
        if (overallPct > 5) {
            long linearEtaSecs = (long) ((elapsedMs / overallPct) * (100 - overallPct) / 1000);
            long etaSecs = Math.max(linearEtaSecs, remainingPropagationSecs);
            eta = formatDuration(etaSecs);
        } else {
            eta = "--:--";
        }

        overallProgressBar.setProgress(overallPct / 100.0);
        overallStatsLabel.setText(String.format("%.0f%% | %d/%d IPs | Elapsed: %s | ETA: %s",
                overallPct, completed + failed, total, elapsed, eta));

        if (backgroundOperation != null) {
            backgroundOperation.setProgress(overallPct);
        }

        groupTable.refresh();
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
                "Stop the current operation? Groups already processed will keep their changes.",
                ButtonType.YES, ButtonType.NO);
        alert.setTitle("Confirm Stop");
        alert.setHeaderText("Stop PTR Setup?");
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

        String opName = "Set PTR: " + totalIPsAll.get() + " IPs in " +
                groupQueue.size() + " groups";

        Operation operation = new Operation(opName, OperationType.PTR_MANAGEMENT);
        operation.setStatus(OperationStatus.RUNNING);

        long completedCount = groupQueue.stream().filter(e ->
                e.getStatus() == GroupStatus.COMPLETED || e.getStatus() == GroupStatus.FAILED
                        || e.getStatus() == GroupStatus.SKIPPED).count();
        operation.setMessage("Moved to background — " + completedCount + "/" +
                groupQueue.size() + " groups done");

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

        ToastNotification.info("PTR operation moved to background — see Operation Center",
                5000, () -> OperationCenterPanel.expandPanel());
    }

    // ==================== Completion ====================

    private void showCompletionState() {
        stopElapsedTimer();

        // Mark in-progress groups as "Pending" when stopped (instead of keeping running status)
        if (stopRequested) {
            for (GroupQueueEntry entry : groupQueue) {
                GroupStatus s = entry.getStatus();
                if (s != GroupStatus.COMPLETED && s != GroupStatus.FAILED && s != GroupStatus.SKIPPED) {
                    entry.setPhase("Pending");
                    entry.setStatus(GroupStatus.QUEUED);
                }
            }
        }

        runtimeButtons.setVisible(false);
        runtimeButtons.setManaged(false);
        completionButtons.setVisible(true);
        completionButtons.setManaged(true);

        int total = totalIPsAll.get();
        int completed = completedIPsAll.get();
        int failed = failedIPsAll.get();
        long elapsed = (System.currentTimeMillis() - startTimeMs) / 1000;

        // Check if any groups failed (DNS phase or PTR phase)
        long failedGroups = groupQueue.stream()
                .filter(e -> e.getStatus() == GroupStatus.FAILED).count();
        boolean allSuccess = failed == 0 && failedGroups == 0 && !stopRequested;

        // Show retry button if any groups failed or pending (stopped)
        long pendingGroups = stopRequested ? groupQueue.stream()
                .filter(e -> e.getStatus() != GroupStatus.COMPLETED && e.getStatus() != GroupStatus.FAILED && e.getStatus() != GroupStatus.SKIPPED)
                .count() : 0;
        long retryable = failedGroups + pendingGroups + (failed > 0 ? 1 : 0);
        retryFailedBtn.setVisible(retryable > 0);
        retryFailedBtn.setManaged(retryable > 0);
        if (retryable > 0) {
            retryFailedBtn.setText(pendingGroups > 0
                    ? "Retry " + (failedGroups + pendingGroups) + " Pending"
                    : "Retry " + failedGroups + " Failed");
        }

        completionSummary.getChildren().clear();

        String statusText;
        if (allSuccess) {
            statusText = "All PTR records set successfully";
        } else if (stopRequested) {
            int notProcessed = total - completed;
            boolean networkLost = !com.agency.mtacontrol.service.NetworkHealthCheck.isInternetAvailable();
            statusText = "Stopped — " + (networkLost ? "Network connection lost. " : "")
                    + (completed - failed) + " set, " + notProcessed + " pending";
        } else if (failedGroups > 0 && completed == 0) {
            statusText = failedGroups + " group(s) failed — no PTR records set";
        } else {
            statusText = "Completed — " + (completed - failed) + " set, " + (failed + failedGroups) + " failed";
        }

        // Register successful PTR records in DNS Registry
        if (vaultService != null && completed > 0) {
            try {
                var dnsService = new com.agency.mtacontrol.service.dns.ServerDnsRecordService(vaultService);
                for (GroupQueueEntry entry : groupQueue) {
                    if (entry.getStatus() == GroupStatus.COMPLETED || entry.getCompletedIPs() > 0) {
                        for (IpResult ipResult : entry.getIpResults()) {
                            if (ipResult.getPtrStatus() == PtrStatus.SET && ipResult.publicIp != null) {
                                String instanceId = null;
                                String instanceName = ipResult.instanceName;
                                // Try to find instance ID from the config's IP allocations
                                for (com.agency.mtacontrol.model.IpAllocation ip : entry.getConfig().ips) {
                                    if (ipResult.publicIp.equals(ip.getPublicIp())) {
                                        instanceId = ip.getInstanceId();
                                        break;
                                    }
                                }
                                // [AGENT-FIX] Don't double-append domain if hostname already contains it
                                String fullHostname = ipResult.hostname;
                                if (!fullHostname.endsWith("." + entry.getDomain())) {
                                    fullHostname = fullHostname + "." + entry.getDomain();
                                }
                                dnsService.registerPtrRecord(instanceId, instanceName, ipResult.publicIp,
                                        fullHostname, entry.getDomain(), entry.getConfig().providerType);
                            }
                        }
                    }
                }
                dnsService.syncUsedNamesToVault();
                log.info("Registered PTR records in DNS Registry");
            } catch (Exception ex) {
                log.warn("Failed to register PTR records in DNS Registry", ex);
            }
        }

        String cardColor = allSuccess ? AppTheme.SUCCESS : AppTheme.DANGER;
        String titleColor = allSuccess ? AppTheme.SUCCESS_DARK : AppTheme.DANGER_DARK;

        VBox summaryCard = new VBox(8);
        summaryCard.setStyle("-fx-background-color: " + cardColor + "15; -fx-background-radius: 12; " +
                "-fx-border-color: " + cardColor + "30; -fx-border-radius: 12; -fx-padding: 16 20;");

        FontIcon statusIcon = new FontIcon(allSuccess ? FontAwesomeSolid.CHECK_CIRCLE : FontAwesomeSolid.EXCLAMATION_CIRCLE);
        statusIcon.setIconSize(24);
        statusIcon.setIconColor(javafx.scene.paint.Color.web(cardColor));

        Label summaryTitle = new Label(statusText);
        summaryTitle.setStyle("-fx-font-size: 16px; -fx-font-weight: 600; -fx-text-fill: " + titleColor + ";");

        HBox titleRow = new HBox(12, statusIcon, summaryTitle);
        titleRow.setAlignment(Pos.CENTER_LEFT);

        Label statsLabel = new Label(String.format(
                "Total IPs: %d | Success: %d | Failed: %d | Duration: %s",
                total, completed - failed, failed, formatDuration(elapsed)));
        statsLabel.setStyle("-fx-font-size: 13px; -fx-text-fill: " + AppTheme.textSecondary() + ";");

        summaryCard.getChildren().addAll(titleRow, statsLabel);

        completionSummary.getChildren().add(summaryCard);
        completionSummary.setPadding(new Insets(8, 16, 0, 16));
        completionSummary.setVisible(true);
        completionSummary.setManaged(true);

        if (allSuccess) {
            executionConsole.appendSuccess("All PTR records set: " + (completed - failed) + "/" + total +
                    " IPs in " + formatDuration(elapsed));
        } else if (stopRequested) {
            int notProcessed = total - completed;
            boolean networkLost = !com.agency.mtacontrol.service.NetworkHealthCheck.isInternetAvailable();
            executionConsole.appendWarning("Stopped" + (networkLost ? " (network lost)" : "") + ": "
                    + (completed - failed) + " set, " + notProcessed + " pending in " + formatDuration(elapsed));
        } else {
            executionConsole.appendError("Completed with errors: " + (completed - failed) + " success, " +
                    failed + " failed in " + formatDuration(elapsed));
        }

        if (backgroundOperation != null) {
            backgroundOperation.setProgress(100);
            backgroundOperation.setEndTime(LocalDateTime.now());
            if (allSuccess) {
                backgroundOperation.setStatus(OperationStatus.COMPLETED);
                backgroundOperation.setMessage("Completed: " + (completed - failed) + "/" + total + " PTR records set");
            } else if (stopRequested) {
                backgroundOperation.setStatus(OperationStatus.CANCELLED);
                backgroundOperation.setMessage("Stopped: " + (completed - failed) + " completed, " + failed + " failed");
            } else {
                backgroundOperation.setStatus(OperationStatus.FAILED);
                backgroundOperation.setMessage("Completed: " + (completed - failed) + " OK, " + failed + " failed");
            }
        }

        updateOverallProgress();
        overallProgressBar.setStyle("-fx-accent: " + (allSuccess ? AppTheme.SUCCESS : AppTheme.DANGER) + ";");
    }

    // ==================== Close Interception ====================

    private void handleCloseWhileRunning() {
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION);
        alert.setTitle("Operation in Progress");
        alert.setHeaderText("The PTR operation is still running");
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
        List<GroupQueueEntry> failedEntries = new ArrayList<>();
        for (GroupQueueEntry e : groupQueue) {
            if (e.getStatus() == GroupStatus.FAILED
                    || (e.getStatus() != GroupStatus.COMPLETED && e.getStatus() != GroupStatus.SKIPPED)) {
                failedEntries.add(e);
            }
        }

        if (failedEntries.isEmpty()) {
            ToastNotification.info("No pending or failed groups to retry");
            return;
        }

        // Reset entries for retry
        for (GroupQueueEntry e : failedEntries) {
            e.setStatus(GroupStatus.QUEUED);
            e.setPhase("Retry pending");
            e.setProgress(0);
            e.setCompletedIPs(0);
            e.setErrorCount(0);
            e.getIpResults().clear();
            e.getPhaseProgressBar().reset();
        }

        failedIPsAll.set(0);

        completionSummary.setVisible(false);
        completionSummary.setManaged(false);
        completionButtons.setVisible(false);
        completionButtons.setManaged(false);
        runtimeButtons.setVisible(true);
        runtimeButtons.setManaged(true);

        isPaused = false;
        pauseBtn.setText("Pause");
        ((FontIcon) pauseBtn.getGraphic()).setIconCode(FontAwesomeSolid.PAUSE);

        executionConsole.appendPhase("Retrying " + failedEntries.size() + " failed group(s)");

        isRunning = true;
        stopRequested = false;
        startTimeMs = System.currentTimeMillis();
        startElapsedTimer();

        orchestratorThread = new Thread(() -> {
            try {
                // Network check before retry
                if (!ensureNetworkAvailable()) { stopRequested = true; return; }

                // DNS phase for all failed groups in parallel
                ExecutorService dnsExec = Executors.newFixedThreadPool(Math.min(failedEntries.size(), 8));
                List<Future<?>> dnsFutures = new ArrayList<>();
                for (GroupQueueEntry entry : failedEntries) {
                    dnsFutures.add(dnsExec.submit(() -> {
                        if (stopRequested) return;
                        processGroupDns(entry);
                    }));
                }
                for (Future<?> f : dnsFutures) {
                    try { f.get(); } catch (Exception ex) { log.warn("Retry DNS error", ex); }
                }
                dnsExec.shutdown();

                if (!stopRequested) {
                    // Network check before retry PTR phase
                    if (!ensureNetworkAvailable()) { stopRequested = true; return; }

                    // PTR phase for all groups that passed DNS
                    AWSClientFactory factory = new AWSClientFactory(awsSessionManager);
                    AWSNetworkService networkService = new AWSNetworkService(factory);
                    ExecutorService ptrExec = Executors.newFixedThreadPool(Math.min(failedEntries.size(), 4));
                    List<Future<?>> ptrFutures = new ArrayList<>();
                    for (GroupQueueEntry entry : failedEntries) {
                        if (entry.getStatus() == GroupStatus.FAILED) continue;
                        ptrFutures.add(ptrExec.submit(() -> {
                            if (stopRequested) return;
                            processGroupPtr(entry, networkService);
                        }));
                    }
                    for (Future<?> f : ptrFutures) {
                        try { f.get(); } catch (Exception ex) { log.warn("Retry PTR error", ex); }
                    }
                    ptrExec.shutdown();
                }
            } catch (Exception ex) {
                log.error("Retry orchestrator error", ex);
            } finally {
                isRunning = false;
                Platform.runLater(this::showCompletionState);
            }
        }, "ptr-execution-retry");
        orchestratorThread.setDaemon(true);
        orchestratorThread.start();
    }

    // ==================== Copy Results ====================

    private void copyResults() {
        StringBuilder sb = new StringBuilder();
        sb.append("Group\tDomain\tStatus\tTotal IPs\tSuccess\tFailed\tDetails\n");

        for (GroupQueueEntry e : groupQueue) {
            sb.append(e.getGroupName()).append("\t");
            sb.append(e.getDomain()).append("\t");
            sb.append(e.getStatus().label).append("\t");
            sb.append(e.getIpCount()).append("\t");
            sb.append(e.getCompletedIPs() - e.getErrorCount()).append("\t");
            sb.append(e.getErrorCount()).append("\t");

            List<String> details = new ArrayList<>();
            for (IpResult r : e.getIpResults()) {
                if (r.isPtrSuccess()) {
                    details.add(r.publicIp + "=" + r.hostname);
                } else if (r.getError() != null) {
                    details.add(r.publicIp + " FAILED: " + r.getError());
                } else if (r.getPtrStatus() == PtrStatus.SKIPPED) {
                    details.add(r.publicIp + " SKIPPED");
                }
            }
            sb.append(String.join(", ", details));
            sb.append("\n");
        }

        ClipboardContent content = new ClipboardContent();
        content.putString(sb.toString());
        Clipboard.getSystemClipboard().setContent(content);
        ToastNotification.success("Results copied to clipboard");
    }

    // ==================== Helpers ====================

    private void markStopped(GroupQueueEntry entry) {
        entry.setStatus(GroupStatus.FAILED);
        entry.setPhase("Stopped");
    }

    private static String extractSubdomain(String hostname, String fullDomain) {
        if (hostname.endsWith("." + fullDomain)) {
            return hostname.substring(0, hostname.length() - fullDomain.length() - 1);
        } else if (hostname.contains(".")) {
            return hostname.split("\\.")[0];
        }
        return hostname;
    }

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
