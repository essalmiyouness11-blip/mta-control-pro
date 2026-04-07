package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.model.IpAllocation;
import com.agency.mtacontrol.model.Server;
import com.agency.mtacontrol.service.cloud.AWSClientFactory;
import com.agency.mtacontrol.service.cloud.AWSInstanceTypeLimits;
import com.agency.mtacontrol.service.cloud.AWSNetworkService;
import com.agency.mtacontrol.service.OperationManager;
import com.agency.mtacontrol.service.OperationManager.OperationType;
import com.agency.mtacontrol.service.OperationManager.OperationResult;
import javafx.application.Platform;
import javafx.beans.property.*;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.control.cell.CheckBoxTableCell;
import javafx.scene.paint.Color;
import javafx.stage.Modality;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.services.ec2.Ec2Client;
import software.amazon.awssdk.services.ec2.model.*;

import com.agency.mtacontrol.ui.components.execution.ExecutionPanel;
import com.agency.mtacontrol.ui.theme.AppTheme;
import java.util.*;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

/**
 * Dialog for adding/renewing secondary Private and Public IPs to EC2 instances.
 *
 * Features:
 * - Analyzes selected instances and shows current/max IP slots
 * - Adds secondary private IPs based on instance type limits
 * - Optionally allocates and associates Elastic IPs to new private IPs
 * - Supports run in background mode
 * - Shows real-time progress
 */
public class AddSecondaryIPsDialog extends Dialog<Void> {

    private static final Logger log = LoggerFactory.getLogger(AddSecondaryIPsDialog.class);

    // AWS Colors
    private static final String COLOR_HEADER = AppTheme.bgSecondary();
    private static final String COLOR_ACCENT = AppTheme.WARNING;
    private static final String COLOR_SUCCESS = AppTheme.SUCCESS_DARK;
    private static final String COLOR_ERROR = AppTheme.DANGER;
    private static final String COLOR_WARNING = "#ff9800";

    public enum Mode {
        ADD_PRIVATE_IPS("Add Secondary Private IPs"),
        ADD_PUBLIC_IPS("Add Secondary Public IPs"),
        RENEW_PRIVATE_IPS("Renew Secondary Private IPs");

        private final String displayName;

        Mode(String displayName) {
            this.displayName = displayName;
        }

        public String getDisplayName() {
            return displayName;
        }
    }

    private final AWSClientFactory clientFactory;
    private final List<Server> selectedInstances;
    private final Mode mode;

    // Instance table
    private TableView<InstanceIPInfo> instanceTable;
    private ObservableList<InstanceIPInfo> instanceData = FXCollections.observableArrayList();

    // Controls
    private Spinner<Integer> ipsPerInstanceSpinner;
    private CheckBox fillToMaxCheck;
    private CheckBox allocatePublicIpsCheck;
    private Label totalOperationsLabel;
    private Label statusLabel;

    // Progress
    private ExecutionPanel executionPanel;

    // Buttons
    private Button executeBtn;
    private Button backgroundBtn;
    private Button stopBtn;
    private Button closeBtn;

    // Resilience controller
    private com.agency.mtacontrol.service.resilience.ResilientOperationController<String> resilienceController;

    // State
    private AtomicBoolean isRunning = new AtomicBoolean(false);
    private AtomicBoolean stopRequested = new AtomicBoolean(false);

    public AddSecondaryIPsDialog(AWSClientFactory clientFactory, List<Server> selectedInstances, Mode mode) {
        this.clientFactory = clientFactory;
        this.selectedInstances = selectedInstances;
        this.mode = mode;

        setTitle(mode.getDisplayName());
        initModality(Modality.APPLICATION_MODAL);
        setHeaderText(null);
        setResizable(true);

        buildUI();
        analyzeInstances();
    }

    private void buildUI() {
        DialogPane dialogPane = getDialogPane();
        dialogPane.getButtonTypes().add(ButtonType.CLOSE);
        // [AGENT-FIX] Responsive sizing — adapts to screen resolution
        javafx.geometry.Rectangle2D screenBounds = javafx.stage.Screen.getPrimary().getVisualBounds();
        dialogPane.setPrefWidth(Math.min(screenBounds.getWidth() * 0.55, screenBounds.getWidth() - 100));
        dialogPane.setPrefHeight(Math.min(screenBounds.getHeight() * 0.8, screenBounds.getHeight() - 80));
        dialogPane.setMinWidth(700);
        dialogPane.setMinHeight(550);
        dialogPane.setStyle("-fx-background-color: " + AppTheme.surface() + ";");

        // Hide default close button - we use custom buttons
        Button defaultClose = (Button) dialogPane.lookupButton(ButtonType.CLOSE);
        defaultClose.setVisible(false);
        defaultClose.setManaged(false);

        // [AGENT-FIX] Use BorderPane for proper layout — header fixed, content scrolls
        javafx.scene.layout.BorderPane root = new javafx.scene.layout.BorderPane();
        root.setStyle("-fx-background-color: " + AppTheme.surface() + ";");

        // Header (fixed at top)
        root.setTop(buildHeader());

        // Content (scrollable center)
        javafx.scene.control.ScrollPane scrollPane = new javafx.scene.control.ScrollPane(buildContent());
        scrollPane.setFitToWidth(true);
        scrollPane.setStyle("-fx-background-color: transparent; -fx-background: transparent;");
        root.setCenter(scrollPane);

        dialogPane.setContent(root);
    }

    private javafx.scene.layout.HBox buildHeader() {
        javafx.scene.layout.HBox header = new javafx.scene.layout.HBox(12);
        header.setAlignment(Pos.CENTER_LEFT);
        header.setPadding(new Insets(16, 20, 16, 20));
        header.setStyle("-fx-background-color: " + COLOR_HEADER + ";");

        // Icon
        javafx.scene.layout.StackPane iconBox = new javafx.scene.layout.StackPane();
        iconBox.setPrefSize(40, 40);
        iconBox.setStyle("-fx-background-color: " + COLOR_ACCENT + "; -fx-background-radius: 20;");

        FontIcon icon = new FontIcon(mode == Mode.ADD_PUBLIC_IPS ? FontAwesomeSolid.GLOBE : FontAwesomeSolid.NETWORK_WIRED);
        icon.setIconSize(20);
        icon.setIconColor(Color.WHITE);
        iconBox.getChildren().add(icon);

        // Title
        javafx.scene.layout.VBox titleBox = new javafx.scene.layout.VBox(2);
        Label titleLabel = new Label(mode.getDisplayName());
        titleLabel.setStyle("-fx-font-size: 18px; -fx-font-weight: bold; -fx-text-fill: " + AppTheme.textPrimary() + ";");

        String subtitle = switch (mode) {
            case ADD_PRIVATE_IPS -> "Add secondary private IPs to selected instances";
            case ADD_PUBLIC_IPS -> "Allocate Elastic IPs and associate with private IPs";
            case RENEW_PRIVATE_IPS -> "Release and reallocate secondary private IPs";
        };
        Label subtitleLabel = new Label(subtitle);
        subtitleLabel.setStyle("-fx-font-size: 12px; -fx-text-fill: " + AppTheme.textSecondary() + ";");

        titleBox.getChildren().addAll(titleLabel, subtitleLabel);
        header.getChildren().addAll(iconBox, titleBox);

        return header;
    }

    private javafx.scene.layout.VBox buildContent() {
        javafx.scene.layout.VBox content = new javafx.scene.layout.VBox(16);
        content.setPadding(new Insets(20));
        javafx.scene.layout.VBox.setVgrow(content, javafx.scene.layout.Priority.ALWAYS);

        // Instance table
        content.getChildren().add(buildInstanceTable());

        // Configuration section
        content.getChildren().add(buildConfigSection());

        // Progress section
        content.getChildren().add(buildProgressSection());

        // Buttons
        content.getChildren().add(buildButtonSection());

        return content;
    }

    private javafx.scene.layout.VBox buildInstanceTable() {
        javafx.scene.layout.VBox tableBox = new javafx.scene.layout.VBox(8);
        javafx.scene.layout.VBox.setVgrow(tableBox, javafx.scene.layout.Priority.ALWAYS);

        Label tableTitle = new Label("Selected Instances (" + selectedInstances.size() + ")");
        tableTitle.setStyle("-fx-font-weight: bold; -fx-font-size: 14px;");

        instanceTable = new TableView<>();
        instanceTable.setItems(instanceData);
        instanceTable.setPrefHeight(200);
        instanceTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        javafx.scene.layout.VBox.setVgrow(instanceTable, javafx.scene.layout.Priority.ALWAYS);

        // Selection column
        TableColumn<InstanceIPInfo, Boolean> selectCol = new TableColumn<>("");
        selectCol.setCellValueFactory(data -> data.getValue().selectedProperty());
        selectCol.setCellFactory(CheckBoxTableCell.forTableColumn(selectCol));
        selectCol.setEditable(true);
        selectCol.setMaxWidth(45);
        selectCol.setMinWidth(45);
        instanceTable.setEditable(true);

        // Name column
        TableColumn<InstanceIPInfo, String> nameCol = new TableColumn<>("Instance");
        nameCol.setCellValueFactory(data -> new SimpleStringProperty(data.getValue().getName()));
        nameCol.prefWidthProperty().bind(instanceTable.widthProperty().multiply(0.18));

        // Type column
        TableColumn<InstanceIPInfo, String> typeCol = new TableColumn<>("Type");
        typeCol.setCellValueFactory(data -> new SimpleStringProperty(data.getValue().getInstanceType()));
        typeCol.prefWidthProperty().bind(instanceTable.widthProperty().multiply(0.12));

        // Current IPs column
        TableColumn<InstanceIPInfo, Integer> currentCol = new TableColumn<>("Current IPs");
        currentCol.setCellValueFactory(data -> new SimpleIntegerProperty(data.getValue().getCurrentSecondaryIps()).asObject());
        currentCol.prefWidthProperty().bind(instanceTable.widthProperty().multiply(0.10));

        // Max IPs column
        TableColumn<InstanceIPInfo, Integer> maxCol = new TableColumn<>("Max IPs");
        maxCol.setCellValueFactory(data -> new SimpleIntegerProperty(data.getValue().getMaxSecondaryIps()).asObject());
        maxCol.prefWidthProperty().bind(instanceTable.widthProperty().multiply(0.10));

        // Available slots column
        TableColumn<InstanceIPInfo, Integer> availCol = new TableColumn<>("Available");
        availCol.setCellValueFactory(data -> new SimpleIntegerProperty(data.getValue().getAvailableSlots()).asObject());
        availCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(Integer slots, boolean empty) {
                super.updateItem(slots, empty);
                if (empty || slots == null) {
                    setText(null);
                    setStyle("");
                } else {
                    setText(String.valueOf(slots));
                    if (slots == 0) {
                        setStyle("-fx-text-fill: " + COLOR_ERROR + "; -fx-font-weight: bold;");
                    } else if (slots < 5) {
                        setStyle("-fx-text-fill: " + COLOR_WARNING + "; -fx-font-weight: bold;");
                    } else {
                        setStyle("-fx-text-fill: " + COLOR_SUCCESS + "; -fx-font-weight: bold;");
                    }
                }
            }
        });
        availCol.prefWidthProperty().bind(instanceTable.widthProperty().multiply(0.10));

        // To Add column
        TableColumn<InstanceIPInfo, Integer> toAddCol = new TableColumn<>("To Add");
        toAddCol.setCellValueFactory(data -> data.getValue().ipsToAddProperty().asObject());
        toAddCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(Integer toAdd, boolean empty) {
                super.updateItem(toAdd, empty);
                if (empty || toAdd == null) {
                    setText(null);
                } else {
                    setText(String.valueOf(toAdd));
                    setStyle("-fx-font-weight: bold; -fx-text-fill: " + COLOR_ACCENT + ";");
                }
            }
        });
        toAddCol.prefWidthProperty().bind(instanceTable.widthProperty().multiply(0.10));

        // Status column
        TableColumn<InstanceIPInfo, String> statusCol = new TableColumn<>("Status");
        statusCol.setCellValueFactory(data -> data.getValue().statusProperty());
        statusCol.prefWidthProperty().bind(instanceTable.widthProperty().multiply(0.12));

        instanceTable.getColumns().addAll(selectCol, nameCol, typeCol, currentCol, maxCol, availCol, toAddCol, statusCol);

        // Select All checkbox
        CheckBox selectAllCheck = new CheckBox("Select All");
        selectAllCheck.setSelected(true);
        selectAllCheck.setOnAction(e -> {
            boolean selected = selectAllCheck.isSelected();
            instanceData.forEach(info -> info.setSelected(selected));
            updateTotals();
        });

        javafx.scene.layout.HBox selectBox = new javafx.scene.layout.HBox(10, selectAllCheck);
        selectBox.setAlignment(Pos.CENTER_LEFT);

        tableBox.getChildren().addAll(tableTitle, instanceTable, selectBox);
        return tableBox;
    }

    private javafx.scene.layout.VBox buildConfigSection() {
        javafx.scene.layout.VBox configBox = new javafx.scene.layout.VBox(12);
        configBox.setPadding(new Insets(12));
        configBox.setStyle("-fx-background-color: " + AppTheme.bgSecondary() + "; -fx-background-radius: 4;");

        Label configTitle = new Label("Configuration");
        configTitle.setStyle("-fx-font-weight: bold; -fx-font-size: 13px;");

        // IPs per instance
        javafx.scene.layout.HBox ipsBox = new javafx.scene.layout.HBox(10);
        ipsBox.setAlignment(Pos.CENTER_LEFT);

        Label ipsLabel = new Label("IPs per instance:");
        ipsPerInstanceSpinner = new Spinner<>(1, 50, 5);
        ipsPerInstanceSpinner.setPrefWidth(80);
        ipsPerInstanceSpinner.setEditable(true);
        ipsPerInstanceSpinner.valueProperty().addListener((obs, oldVal, newVal) -> updateIpsToAdd());

        fillToMaxCheck = new CheckBox("Fill to maximum capacity");
        fillToMaxCheck.setOnAction(e -> {
            ipsPerInstanceSpinner.setDisable(fillToMaxCheck.isSelected());
            updateIpsToAdd();
        });

        ipsBox.getChildren().addAll(ipsLabel, ipsPerInstanceSpinner, fillToMaxCheck);

        // Public IPs option (only for ADD_PRIVATE_IPS mode)
        javafx.scene.layout.HBox publicIpsBox = new javafx.scene.layout.HBox(10);
        publicIpsBox.setAlignment(Pos.CENTER_LEFT);

        allocatePublicIpsCheck = new CheckBox("Also allocate Elastic IPs for new private IPs");
        allocatePublicIpsCheck.setSelected(mode == Mode.ADD_PUBLIC_IPS);
        if (mode == Mode.ADD_PUBLIC_IPS) {
            allocatePublicIpsCheck.setDisable(true);
        }

        publicIpsBox.getChildren().add(allocatePublicIpsCheck);

        // Total operations label
        totalOperationsLabel = new Label("Total operations: 0 private IPs, 0 public IPs");
        totalOperationsLabel.setStyle("-fx-font-weight: bold; -fx-text-fill: " + AppTheme.textPrimary() + ";");

        configBox.getChildren().addAll(configTitle, ipsBox, publicIpsBox, totalOperationsLabel);

        return configBox;
    }

    private javafx.scene.layout.VBox buildProgressSection() {
        javafx.scene.layout.VBox progressBox = new javafx.scene.layout.VBox(8);

        statusLabel = new Label("Ready to execute");
        statusLabel.setStyle("-fx-font-weight: bold;");

        executionPanel = new ExecutionPanel("Private IPs", "Public IPs");
        executionPanel.enableResilienceBanner();
        executionPanel.setVisible(false);
        executionPanel.setManaged(false);
        javafx.scene.layout.VBox.setVgrow(executionPanel, javafx.scene.layout.Priority.ALWAYS);

        progressBox.getChildren().addAll(statusLabel, executionPanel);
        return progressBox;
    }

    private javafx.scene.layout.HBox buildButtonSection() {
        javafx.scene.layout.HBox buttonBox = new javafx.scene.layout.HBox(10);
        buttonBox.setAlignment(Pos.CENTER_RIGHT);
        buttonBox.setPadding(new Insets(10, 0, 0, 0));

        executeBtn = new Button("Execute");
        executeBtn.setStyle("-fx-background-color: " + COLOR_SUCCESS + "; -fx-text-fill: white; -fx-font-weight: bold; -fx-padding: 8 20;");
        FontIcon execIcon = new FontIcon(FontAwesomeSolid.PLAY);
        execIcon.setIconSize(14);
        execIcon.setIconColor(Color.WHITE);
        executeBtn.setGraphic(execIcon);
        executeBtn.setOnAction(e -> execute(false));

        backgroundBtn = new Button("Run in Background");
        backgroundBtn.setStyle("-fx-background-color: " + AppTheme.PRIMARY + "; -fx-text-fill: white; -fx-font-weight: bold; -fx-padding: 8 20;");
        FontIcon bgIcon = new FontIcon(FontAwesomeSolid.CLOCK);
        bgIcon.setIconSize(14);
        backgroundBtn.setGraphic(bgIcon);
        backgroundBtn.setOnAction(e -> execute(true));

        stopBtn = new Button("Stop");
        stopBtn.setStyle("-fx-background-color: " + COLOR_ERROR + "; -fx-text-fill: white; -fx-font-weight: bold; -fx-padding: 8 20;");
        FontIcon stopIcon = new FontIcon(FontAwesomeSolid.STOP);
        stopIcon.setIconSize(14);
        stopIcon.setIconColor(Color.WHITE);
        stopBtn.setGraphic(stopIcon);
        stopBtn.setDisable(true);
        stopBtn.setOnAction(e -> stopExecution());

        closeBtn = new Button("Close");
        closeBtn.setStyle("-fx-background-color: transparent; -fx-text-fill: " + AppTheme.textSecondary() + "; -fx-font-weight: bold; -fx-padding: 8 20; -fx-cursor: hand;");
        closeBtn.setOnAction(e -> close());

        javafx.scene.layout.Region spacer = new javafx.scene.layout.Region();
        javafx.scene.layout.HBox.setHgrow(spacer, javafx.scene.layout.Priority.ALWAYS);

        buttonBox.getChildren().addAll(closeBtn, spacer, stopBtn, backgroundBtn, executeBtn);
        return buttonBox;
    }

    private void analyzeInstances() {
        statusLabel.setText("Analyzing instances...");
        appendLog("Analyzing " + selectedInstances.size() + " instances...");

        Task<List<InstanceIPInfo>> analyzeTask = new Task<>() {
            @Override
            protected List<InstanceIPInfo> call() throws Exception {
                List<InstanceIPInfo> results = new ArrayList<>();

                Ec2Client ec2 = clientFactory.createEc2Client();
                    for (Server server : selectedInstances) {
                        InstanceIPInfo info = analyzeInstance(ec2, server);
                        results.add(info);
                        updateProgress(results.size(), selectedInstances.size());
                    }

                return results;
            }
        };

        analyzeTask.setOnSucceeded(e -> {
            instanceData.setAll(analyzeTask.getValue());
            instanceData.forEach(info -> info.setSelected(true));
            updateIpsToAdd();
            statusLabel.setText("Ready - " + instanceData.size() + " instances analyzed");
            appendLog("Analysis complete. Found " + instanceData.size() + " instances.");
        });

        analyzeTask.setOnFailed(e -> {
            Throwable ex = analyzeTask.getException();
            statusLabel.setText("Analysis failed: " + ex.getMessage());
            appendLog("ERROR: " + ex.getMessage());
            log.error("Instance analysis failed", ex);
        });

        new Thread(analyzeTask).start();
    }

    private InstanceIPInfo analyzeInstance(Ec2Client ec2, Server server) {
        InstanceIPInfo info = new InstanceIPInfo();
        info.setInstanceId(server.getId());
        info.setName(server.getLabel() != null ? server.getLabel() : server.getId());
        info.setInstanceType(server.getInstanceType());

        // Get limits from instance type
        AWSInstanceTypeLimits.InstanceLimits limits = AWSInstanceTypeLimits.getLimits(server.getInstanceType());
        info.setMaxSecondaryIps(limits.getMaxSecondaryPrivateIps());

        // Count current secondary IPs from network interfaces
        try {
            DescribeInstancesResponse response = ec2.describeInstances(
                    DescribeInstancesRequest.builder()
                            .instanceIds(server.getId())
                            .build());

            int secondaryCount = 0;
            String primaryEniId = null;

            for (Reservation reservation : response.reservations()) {
                for (Instance instance : reservation.instances()) {
                    for (InstanceNetworkInterface eni : instance.networkInterfaces()) {
                        if (eni.attachment() != null && eni.attachment().deviceIndex() == 0) {
                            primaryEniId = eni.networkInterfaceId();
                        }
                        for (InstancePrivateIpAddress privateIp : eni.privateIpAddresses()) {
                            if (!privateIp.primary()) {
                                secondaryCount++;
                            }
                        }
                    }
                }
            }

            info.setPrimaryEniId(primaryEniId);
            info.setCurrentSecondaryIps(secondaryCount);
            info.setStatus("Ready");

        } catch (Exception e) {
            log.error("Failed to analyze instance: {}", server.getId(), e);
            info.setStatus("Error: " + e.getMessage());
        }

        return info;
    }

    private void updateIpsToAdd() {
        for (InstanceIPInfo info : instanceData) {
            if (fillToMaxCheck.isSelected()) {
                info.setIpsToAdd(info.getAvailableSlots());
            } else {
                int requested = ipsPerInstanceSpinner.getValue();
                info.setIpsToAdd(Math.min(requested, info.getAvailableSlots()));
            }
        }
        updateTotals();
        instanceTable.refresh();
    }

    private void updateTotals() {
        int totalPrivate = instanceData.stream()
                .filter(InstanceIPInfo::isSelected)
                .mapToInt(InstanceIPInfo::getIpsToAdd)
                .sum();

        int totalPublic = allocatePublicIpsCheck.isSelected() ? totalPrivate : 0;

        totalOperationsLabel.setText(String.format("Total operations: %d private IPs, %d public IPs", totalPrivate, totalPublic));
    }

    private void execute(boolean runInBackground) {
        List<InstanceIPInfo> selectedForExecution = instanceData.stream()
                .filter(InstanceIPInfo::isSelected)
                .filter(info -> info.getIpsToAdd() > 0)
                .toList();

        if (selectedForExecution.isEmpty()) {
            ToastNotification.warning("No instances selected or no IPs to add");
            return;
        }

        isRunning.set(true);
        stopRequested.set(false);

        // Show and initialize execution panel
        executionPanel.reset();
        executionPanel.setVisible(true);
        executionPanel.setManaged(true);
        executionPanel.show();
        executionPanel.startTimer();

        resilienceController = new com.agency.mtacontrol.service.resilience.ResilientOperationController<>("Add Secondary IPs");
        resilienceController.setStatusCallback(msg -> javafx.application.Platform.runLater(() -> executionPanel.logInfo(msg)));
        if (executionPanel.getNetworkBanner() != null) {
            executionPanel.getNetworkBanner().bindToController(resilienceController);
            executionPanel.getNetworkBanner().showConnected();
        }
        resilienceController.addEventHandler(event -> javafx.application.Platform.runLater(() -> {
            // No pause button in this dialog — events handled by banner only
        }));
        resilienceController.start();
        int totalIpsToAdd = selectedForExecution.stream().mapToInt(InstanceIPInfo::getIpsToAdd).sum();
        executionPanel.setTotal(totalIpsToAdd);
        executionPanel.setPending(totalIpsToAdd);

        executeBtn.setDisable(true);
        backgroundBtn.setDisable(true);
        stopBtn.setDisable(false);
        closeBtn.setDisable(true);

        if (runInBackground) {
            // Submit to OperationManager for background execution
            int totalIps = selectedForExecution.stream().mapToInt(InstanceIPInfo::getIpsToAdd).sum();
            String description = totalIps + " IPs for " + selectedForExecution.size() + " instances";

            OperationManager.getInstance().submit(
                    mode.getDisplayName(),
                    OperationType.IP_RENEWAL,
                    () -> executeOperation(selectedForExecution));

            appendLog("Running in background - check Operation Center for progress");
            ToastNotification.info("Operation running in background");

            // Close dialog
            Platform.runLater(() -> close());
        } else {
            // Run in dialog with visible progress
            executeWithProgress(selectedForExecution);
        }
    }

    private OperationResult executeOperation(List<InstanceIPInfo> instances) {
        AWSNetworkService networkService = new AWSNetworkService(clientFactory);
        int total = instances.stream().mapToInt(InstanceIPInfo::getIpsToAdd).sum();
        AtomicInteger completed = new AtomicInteger(0);
        AtomicInteger failed = new AtomicInteger(0);
        List<String> errors = new ArrayList<>();

        for (InstanceIPInfo info : instances) {
            if (stopRequested.get()) {
                break;
            }

            // Network check before each instance
            if (!com.agency.mtacontrol.service.NetworkHealthCheck.isInternetAvailable()) {
                Platform.runLater(() -> { if (executionPanel != null) executionPanel.logWarning("Network unavailable — waiting for recovery..."); });
                if (!com.agency.mtacontrol.service.NetworkHealthCheck.waitForNetwork(120_000,
                        msg -> Platform.runLater(() -> { if (executionPanel != null) executionPanel.logInfo(msg); }))) {
                    Platform.runLater(() -> { if (executionPanel != null) executionPanel.logError("Network unavailable for 2 minutes — aborting"); });
                    break;
                }
                Platform.runLater(() -> { if (executionPanel != null) executionPanel.logSuccess("Network restored — continuing"); });
            }

            try {
                int toAdd = info.getIpsToAdd();
                if (toAdd > 0 && info.getPrimaryEniId() != null) {
                    // Add private IPs
                    List<String> newPrivateIps = networkService.assignSecondaryPrivateIps(
                            info.getPrimaryEniId(), toAdd);

                    completed.addAndGet(newPrivateIps.size());

                    // Allocate public IPs if requested
                    if (allocatePublicIpsCheck.isSelected()) {
                        for (String privateIp : newPrivateIps) {
                            if (stopRequested.get()) break;

                            IpAllocation eip = networkService.allocateElasticIp();
                            networkService.associateElasticIp(eip.getAllocationId(),
                                    info.getPrimaryEniId(), privateIp);
                        }
                    }
                }
            } catch (Exception e) {
                if (com.agency.mtacontrol.service.cloud.AWSNetworkService.isRetryableError(e)
                        && !com.agency.mtacontrol.service.NetworkHealthCheck.isInternetAvailable()) {
                    Platform.runLater(() -> { if (executionPanel != null) executionPanel.logWarning("Network error detected — pausing operation"); });
                    stopRequested.set(true);
                    break;
                }
                log.error("Failed to add IPs to {}", info.getInstanceId(), e);
                failed.incrementAndGet();
                errors.add(info.getName() + ": " + com.agency.mtacontrol.service.ErrorSuggestionEngine.friendly(e));
            }
        }

        if (failed.get() > 0) {
            return OperationResult.partial(completed.get() + " IPs added, " + failed.get() + " instances failed", errors);
        }
        return OperationResult.success(completed.get() + " IPs added successfully");
    }

    private void executeWithProgress(List<InstanceIPInfo> instances) {
        Task<Void> task = new Task<>() {
            @Override
            protected Void call() throws Exception {
                AWSNetworkService networkService = new AWSNetworkService(clientFactory);
                int totalOps = instances.stream().mapToInt(InstanceIPInfo::getIpsToAdd).sum();
                if (allocatePublicIpsCheck.isSelected()) {
                    totalOps *= 2; // Count public IP operations too
                }

                AtomicInteger completedOps = new AtomicInteger(0);
                int finalTotalOps = totalOps;

                for (InstanceIPInfo info : instances) {
                    if (stopRequested.get()) {
                        updateMessage(!com.agency.mtacontrol.service.NetworkHealthCheck.isInternetAvailable()
                                ? "Stopped: Network connection lost" : "Stopped by user");
                        break;
                    }

                    // Network check before each instance
                    if (!com.agency.mtacontrol.service.NetworkHealthCheck.isInternetAvailable()) {
                        Platform.runLater(() -> { if (executionPanel != null) executionPanel.logWarning("Network unavailable — waiting for recovery..."); });
                        if (!com.agency.mtacontrol.service.NetworkHealthCheck.waitForNetwork(120_000,
                                msg -> Platform.runLater(() -> { if (executionPanel != null) executionPanel.logInfo(msg); }))) {
                            Platform.runLater(() -> { if (executionPanel != null) executionPanel.logError("Network unavailable for 2 minutes — aborting"); });
                            break;
                        }
                        Platform.runLater(() -> { if (executionPanel != null) executionPanel.logSuccess("Network restored — continuing"); });
                    }

                    int toAdd = info.getIpsToAdd();
                    if (toAdd <= 0 || info.getPrimaryEniId() == null) {
                        Platform.runLater(() -> info.setStatus("Skipped"));
                        continue;
                    }

                    Platform.runLater(() -> {
                        info.setStatus("Adding " + toAdd + " private IPs...");
                        executionPanel.startPhase("Private IPs");
                        appendLog("[" + info.getName() + "] Adding " + toAdd + " secondary private IPs");
                    });

                    try {
                        // Add private IPs
                        List<String> newPrivateIps = networkService.assignSecondaryPrivateIps(
                                info.getPrimaryEniId(), toAdd);

                        completedOps.addAndGet(newPrivateIps.size());
                        updateProgress(completedOps.get(), finalTotalOps);

                        Platform.runLater(() -> appendLog("[" + info.getName() + "] Added " +
                                newPrivateIps.size() + " private IPs: " + String.join(", ", newPrivateIps)));

                        // Allocate and associate public IPs if requested
                        if (allocatePublicIpsCheck.isSelected()) {
                            Platform.runLater(() -> {
                                info.setStatus("Allocating Elastic IPs...");
                                executionPanel.completePhase(0);
                                executionPanel.startPhase("Public IPs");
                            });

                            for (String privateIp : newPrivateIps) {
                                if (stopRequested.get()) break;

                                IpAllocation eip = networkService.allocateElasticIp();
                                networkService.associateElasticIp(eip.getAllocationId(),
                                        info.getPrimaryEniId(), privateIp);

                                completedOps.incrementAndGet();
                                updateProgress(completedOps.get(), finalTotalOps);

                                Platform.runLater(() -> appendLog("[" + info.getName() + "] " +
                                        eip.getPublicIp() + " -> " + privateIp));
                            }
                        }

                        final int added = newPrivateIps.size();
                        Platform.runLater(() -> {
                            info.setCurrentSecondaryIps(info.getCurrentSecondaryIps() + added);
                            info.setIpsToAdd(0);
                            info.setStatus("Done - " + added + " IPs added");
                        });

                    } catch (Exception e) {
                        if (com.agency.mtacontrol.service.cloud.AWSNetworkService.isRetryableError(e)
                                && !com.agency.mtacontrol.service.NetworkHealthCheck.isInternetAvailable()) {
                            Platform.runLater(() -> { if (executionPanel != null) executionPanel.logWarning("Network error detected — pausing operation"); });
                            stopRequested.set(true);
                            break;
                        }
                        log.error("Failed to add IPs to {}", info.getInstanceId(), e);
                        String friendlyMsg = com.agency.mtacontrol.service.ErrorSuggestionEngine.friendly(e);
                        Platform.runLater(() -> {
                            info.setStatus("Error: " + friendlyMsg);
                            appendLog("[" + info.getName() + "] ERROR: " + friendlyMsg);
                        });
                    }
                }

                return null;
            }
        };

        task.progressProperty().addListener((obs, oldVal, newVal) -> {
            // Progress tracked via executionPanel stats
        });

        task.setOnSucceeded(e -> {
            if (stopRequested.get()) {
                boolean networkLost = !com.agency.mtacontrol.service.NetworkHealthCheck.isInternetAvailable();
                String networkInfo = networkLost ? "Network lost. " : "";
                long done = instances.stream().filter(i -> "Done".equals(i.getStatus().substring(0, Math.min(4, i.getStatus().length()))) || i.getStatus().startsWith("Done")).count();
                long pending = instances.size() - done;
                statusLabel.setText("Stopped — " + networkInfo + done + " done, " + pending + " pending");
                appendLog("=== STOPPED — " + networkInfo + done + " done, " + pending + " pending ===");
            } else {
                boolean hasErrors = instances.stream().anyMatch(i -> i.getStatus().startsWith("Error"));
                if (hasErrors) {
                    long errCount = instances.stream().filter(i -> i.getStatus().startsWith("Error")).count();
                    long doneCount = instances.stream().filter(i -> i.getStatus().startsWith("Done")).count();
                    statusLabel.setText("Completed — " + doneCount + " done, " + errCount + " failed");
                    appendLog("=== COMPLETED — " + doneCount + " done, " + errCount + " failed ===");
                } else {
                    statusLabel.setText("All " + instances.size() + " completed successfully");
                    appendLog("=== ALL COMPLETED SUCCESSFULLY ===");
                }
            }
            finishExecution();
        });

        task.setOnFailed(e -> {
            Throwable ex = task.getException();
            String friendlyMsg = com.agency.mtacontrol.service.ErrorSuggestionEngine.friendly(ex);
            statusLabel.setText("Failed: " + friendlyMsg);
            appendLog("=== FAILED: " + friendlyMsg + " ===");
            log.error("IP addition failed", ex);
            finishExecution();
        });

        task.setOnCancelled(e -> {
            statusLabel.setText("Cancelled");
            appendLog("=== CANCELLED ===");
            finishExecution();
        });

        new Thread(task).start();
    }

    private void finishExecution() {
        isRunning.set(false);
        if (resilienceController != null) resilienceController.dispose();
        executionPanel.stopTimer();
        executionPanel.completeAllPhases();
        executeBtn.setDisable(false);
        backgroundBtn.setDisable(false);
        stopBtn.setDisable(true);
        closeBtn.setDisable(false);
        instanceTable.refresh();
    }

    private void stopExecution() {
        if (resilienceController != null) resilienceController.gracefulStop();
        stopRequested.set(true);
        statusLabel.setText("Stopping...");
        appendLog("Stop requested - waiting for current operation to complete...");
    }

    private void appendLog(String message) {
        if (message == null || message.trim().isEmpty()) return;
        String msg = message.trim();
        Platform.runLater(() -> {
            if (executionPanel != null) {
                if (msg.contains("ERROR") || msg.contains("Failed")) {
                    executionPanel.logError(msg);
                } else if (msg.contains("COMPLETED") || msg.contains("Done") || msg.contains("Added") || msg.contains("->")) {
                    executionPanel.logSuccess(msg);
                } else if (msg.contains("CANCELLED") || msg.contains("Stop")) {
                    executionPanel.logWarning(msg);
                } else if (msg.contains("===")) {
                    executionPanel.logPhase(msg.replace("=", "").trim());
                } else {
                    executionPanel.logInfo(msg);
                }
            }
        });
    }

    /**
     * Data model for instance IP information.
     */
    public static class InstanceIPInfo {
        private String instanceId;
        private String name;
        private String instanceType;
        private String primaryEniId;
        private int currentSecondaryIps;
        private int maxSecondaryIps;
        private final BooleanProperty selected = new SimpleBooleanProperty(true);
        private final IntegerProperty ipsToAdd = new SimpleIntegerProperty(0);
        private final StringProperty status = new SimpleStringProperty("Pending");

        public String getInstanceId() { return instanceId; }
        public void setInstanceId(String instanceId) { this.instanceId = instanceId; }

        public String getName() { return name; }
        public void setName(String name) { this.name = name; }

        public String getInstanceType() { return instanceType; }
        public void setInstanceType(String instanceType) { this.instanceType = instanceType; }

        public String getPrimaryEniId() { return primaryEniId; }
        public void setPrimaryEniId(String primaryEniId) { this.primaryEniId = primaryEniId; }

        public int getCurrentSecondaryIps() { return currentSecondaryIps; }
        public void setCurrentSecondaryIps(int currentSecondaryIps) { this.currentSecondaryIps = currentSecondaryIps; }

        public int getMaxSecondaryIps() { return maxSecondaryIps; }
        public void setMaxSecondaryIps(int maxSecondaryIps) { this.maxSecondaryIps = maxSecondaryIps; }

        public int getAvailableSlots() { return Math.max(0, maxSecondaryIps - currentSecondaryIps); }

        public boolean isSelected() { return selected.get(); }
        public void setSelected(boolean selected) { this.selected.set(selected); }
        public BooleanProperty selectedProperty() { return selected; }

        public int getIpsToAdd() { return ipsToAdd.get(); }
        public void setIpsToAdd(int ipsToAdd) { this.ipsToAdd.set(ipsToAdd); }
        public IntegerProperty ipsToAddProperty() { return ipsToAdd; }

        public String getStatus() { return status.get(); }
        public void setStatus(String status) { this.status.set(status); }
        public StringProperty statusProperty() { return status; }
    }
}
