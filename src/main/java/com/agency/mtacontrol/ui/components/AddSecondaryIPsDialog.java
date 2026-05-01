package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.model.Server;
import com.agency.mtacontrol.service.cloud.AWSClientFactory;
import com.agency.mtacontrol.service.cloud.AWSInstanceTypeLimits;
import com.agency.mtacontrol.service.cloud.AWSNetworkService;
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

import com.agency.mtacontrol.ui.theme.AppTheme;
import java.util.*;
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
    private Label capacityBanner;

    // Buttons — execution surface lives in the runner (see openInRunner())
    private Button executeBtn;
    private Button closeBtn;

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
        // [AGENT-FIX] Responsive sizing
        javafx.geometry.Rectangle2D screenBounds = javafx.stage.Screen.getPrimary().getVisualBounds();
        dialogPane.setPrefWidth(Math.min(screenBounds.getWidth() * 0.55, screenBounds.getWidth() - 100));
        dialogPane.setPrefHeight(Math.min(screenBounds.getHeight() * 0.8, screenBounds.getHeight() - 80));
        dialogPane.setMinWidth(700);
        dialogPane.setMinHeight(550);
        dialogPane.getStyleClass().add("bg-surface");

        // Hide default close button - we use custom buttons
        Button defaultClose = (Button) dialogPane.lookupButton(ButtonType.CLOSE);
        defaultClose.setVisible(false);
        defaultClose.setManaged(false);

        javafx.scene.layout.VBox container = new javafx.scene.layout.VBox(0);
        container.getStyleClass().add("bg-surface");

        // Header
        container.getChildren().add(buildHeader());

        // Content
        container.getChildren().add(buildContent());

        dialogPane.setContent(container);
    }

    private javafx.scene.layout.HBox buildHeader() {
        javafx.scene.layout.HBox header = new javafx.scene.layout.HBox(12);
        header.setAlignment(Pos.CENTER_LEFT);
        header.setPadding(new Insets(16, 20, 16, 20));
        header.getStyleClass().add("dialog-header");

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
        titleLabel.getStyleClass().add("label-title");

        String subtitle = switch (mode) {
            case ADD_PRIVATE_IPS -> "Add secondary private IPs to selected instances";
            case ADD_PUBLIC_IPS -> "Allocate Elastic IPs and associate with private IPs";
            case RENEW_PRIVATE_IPS -> "Release and reallocate secondary private IPs";
        };
        Label subtitleLabel = new Label(subtitle);
        subtitleLabel.getStyleClass().add("label-caption");

        titleBox.getChildren().addAll(titleLabel, subtitleLabel);
        header.getChildren().addAll(iconBox, titleBox);

        return header;
    }

    private javafx.scene.layout.VBox buildContent() {
        javafx.scene.layout.VBox content = new javafx.scene.layout.VBox(16);
        content.setPadding(new Insets(20));
        javafx.scene.layout.VBox.setVgrow(content, javafx.scene.layout.Priority.ALWAYS);

        // Capacity banner — appears only when at least one selected instance is at max capacity.
        // Empty by default; refreshed by refreshCapacityBanner() after analyze and on every change.
        capacityBanner = new Label();
        capacityBanner.setWrapText(true);
        capacityBanner.setMaxWidth(Double.MAX_VALUE);
        capacityBanner.setVisible(false);
        capacityBanner.setManaged(false);
        capacityBanner.setStyle("-fx-padding: 10 14; -fx-background-radius: 6; -fx-border-radius: 6; "
                + "-fx-background-color: #FEF3C7; -fx-border-color: #F59E0B; -fx-border-width: 1; "
                + "-fx-text-fill: #92400E; -fx-font-weight: 600;");
        content.getChildren().add(capacityBanner);

        // Instance table
        content.getChildren().add(buildInstanceTable());

        // Configuration section
        content.getChildren().add(buildConfigSection());

        // Status label (was part of buildProgressSection; execution surface lives in the runner now)
        statusLabel = new Label("Ready to execute");
        statusLabel.getStyleClass().add("label-section-header");
        content.getChildren().add(statusLabel);

        // Buttons
        content.getChildren().add(buildButtonSection());

        return content;
    }

    private javafx.scene.layout.VBox buildInstanceTable() {
        javafx.scene.layout.VBox tableBox = new javafx.scene.layout.VBox(8);
        javafx.scene.layout.VBox.setVgrow(tableBox, javafx.scene.layout.Priority.ALWAYS);

        Label tableTitle = new Label("Selected Instances (" + selectedInstances.size() + ")");
        tableTitle.getStyleClass().add("label-section-header");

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

        com.agency.mtacontrol.ui.TableViewEnhancer<InstanceIPInfo> enhancer =
                new com.agency.mtacontrol.ui.TableViewEnhancer<>(instanceTable);
        javafx.scene.layout.HBox tableToolbar = enhancer.buildCompactToolbar();

        tableBox.getChildren().addAll(tableTitle, tableToolbar, instanceTable, selectBox);
        return tableBox;
    }

    private javafx.scene.layout.VBox buildConfigSection() {
        javafx.scene.layout.VBox configBox = new javafx.scene.layout.VBox(12);
        configBox.setPadding(new Insets(12));
        configBox.getStyleClass().add("section-box");

        Label configTitle = new Label("Configuration");
        configTitle.getStyleClass().add("label-form-field");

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
        totalOperationsLabel.getStyleClass().add("label-section-header");

        configBox.getChildren().addAll(configTitle, ipsBox, publicIpsBox, totalOperationsLabel);

        return configBox;
    }

    private javafx.scene.layout.HBox buildButtonSection() {
        javafx.scene.layout.HBox buttonBox = new javafx.scene.layout.HBox(10);
        buttonBox.setAlignment(Pos.CENTER_RIGHT);
        buttonBox.setPadding(new Insets(10, 0, 0, 0));

        executeBtn = new Button("Execute");
        executeBtn.getStyleClass().addAll("button", "button-success");
        FontIcon execIcon = new FontIcon(FontAwesomeSolid.PLAY);
        execIcon.setIconSize(14);
        execIcon.setIconColor(Color.WHITE);
        executeBtn.setGraphic(execIcon);
        executeBtn.setOnAction(e -> openInRunner());

        closeBtn = new Button("Close");
        closeBtn.getStyleClass().addAll("button", "button-ghost");
        closeBtn.setOnAction(e -> close());

        javafx.scene.layout.Region spacer = new javafx.scene.layout.Region();
        javafx.scene.layout.HBox.setHgrow(spacer, javafx.scene.layout.Priority.ALWAYS);

        // Stop / background controls are gone — they only made sense while the
        // dialog hosted execution. The runner owns pause/stop/background now.
        buttonBox.getChildren().addAll(closeBtn, spacer, executeBtn);
        return buttonBox;
    }

    /** Launches the add-secondary-IPs operation inside the unified OperationRunnerView. */
    private void openInRunner() {
        // Build distinct buckets so we can give an actionable error instead of "select something".
        List<InstanceIPInfo> selected = instanceData.stream()
                .filter(InstanceIPInfo::isSelected)
                .collect(Collectors.toList());
        if (selected.isEmpty()) {
            new Alert(Alert.AlertType.WARNING,
                    "No instances are selected. Tick the checkbox next to each instance you want to add IPs to.")
                    .showAndWait();
            return;
        }

        long atMax = selected.stream().filter(i -> i.getAvailableSlots() == 0).count();
        long withSlots = selected.stream().filter(i -> i.getAvailableSlots() > 0).count();
        long withWork = selected.stream().filter(i -> i.getIpsToAdd() > 0).count();

        if (withWork == 0) {
            String msg;
            if (atMax == selected.size()) {
                msg = "All " + selected.size() + " selected instance(s) are already at maximum IP capacity:\n\n"
                        + selected.stream().limit(5)
                                .map(i -> "  • " + i.getName() + " — " + i.getCurrentSecondaryIps()
                                        + "/" + i.getMaxSecondaryIps() + " secondary IPs in use")
                                .collect(Collectors.joining("\n"))
                        + (selected.size() > 5 ? "\n  • …" : "")
                        + "\n\nPick a larger instance type, or release existing secondary IPs first.";
            } else if (withSlots > 0) {
                msg = "Set 'IPs per instance' to at least 1 (currently 0), or tick 'Fill to maximum capacity'.";
            } else {
                msg = "No work to do — all rows resolve to 0 IPs to add.";
            }
            Alert a = new Alert(Alert.AlertType.WARNING, msg);
            a.setHeaderText("Cannot add IPs");
            a.showAndWait();
            return;
        }

        // Some have work, some don't — keep only those with work.
        selected = selected.stream().filter(i -> i.getIpsToAdd() > 0).collect(Collectors.toList());

        com.agency.mtacontrol.service.operation.impl.AddSecondaryIpsOperation.Input input =
                new com.agency.mtacontrol.service.operation.impl.AddSecondaryIpsOperation.Input();
        List<com.agency.mtacontrol.service.operation.impl.AddSecondaryIpsOperation.InstanceRequest> reqs = new ArrayList<>();
        for (InstanceIPInfo info : selected) {
            com.agency.mtacontrol.service.operation.impl.AddSecondaryIpsOperation.InstanceRequest r =
                    new com.agency.mtacontrol.service.operation.impl.AddSecondaryIpsOperation.InstanceRequest();
            r.instanceId = info.getInstanceId();
            r.name = info.getName();
            r.primaryEniId = info.getPrimaryEniId();
            r.ipsToAdd = info.getIpsToAdd();
            reqs.add(r);
        }
        input.instances = reqs;
        input.allocatePublicIps = allocatePublicIpsCheck.isSelected();

        AWSNetworkService networkService = new AWSNetworkService(clientFactory);
        com.agency.mtacontrol.service.operation.impl.AddSecondaryIpsOperation op =
                new com.agency.mtacontrol.service.operation.impl.AddSecondaryIpsOperation(networkService);

        com.agency.mtacontrol.service.operation.view.OperationLaunchSupport.launchAndExecute(executeBtn, op, input);
    }

    /**
     * Fallback log sink used by the still-live {@link #analyzeInstances()}
     * helper after the legacy execution panel was retired. Logs to SLF4J
     * only — the runner owns user-facing log output now.
     */
    private void appendLog(String message) {
        if (message == null || message.isBlank()) return;
        log.info(message);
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
            // Wire each row's selectedProperty so toggling the row checkbox updates
            // totals + banner live (previously only the spinner triggered updates).
            instanceData.forEach(info -> {
                info.setSelected(true);
                info.selectedProperty().addListener((o, was, now) -> updateTotals());
            });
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
            int avail = info.getAvailableSlots();
            int requested;
            if (fillToMaxCheck.isSelected()) {
                requested = avail;
            } else {
                requested = ipsPerInstanceSpinner.getValue();
            }
            int actual = Math.min(requested, avail);
            info.setIpsToAdd(actual);

            // Per-row status reflects WHY actual may be less than requested,
            // so the user understands the decision instead of seeing a silent zero.
            if (info.getStatus() != null && info.getStatus().startsWith("Error")) {
                // preserve analysis errors
            } else if (avail == 0) {
                info.setStatus("At max capacity (" + info.getCurrentSecondaryIps()
                        + "/" + info.getMaxSecondaryIps() + ")");
            } else if (actual < requested) {
                info.setStatus("Capped at " + actual + " (only " + avail + " slot(s) free)");
            } else {
                info.setStatus("Ready · will add " + actual);
            }
        }
        updateTotals();
        instanceTable.refresh();
    }

    /**
     * Show an actionable banner when one or more selected instances are already
     * at max secondary-IP capacity. Surfaces the count up-front so the user
     * understands "0 To Add" before clicking Execute.
     */
    private void refreshCapacityBanner() {
        if (capacityBanner == null) return;
        long selected = instanceData.stream().filter(InstanceIPInfo::isSelected).count();
        long atMax = instanceData.stream()
                .filter(InstanceIPInfo::isSelected)
                .filter(i -> i.getAvailableSlots() == 0)
                .count();
        if (atMax == 0 || selected == 0) {
            capacityBanner.setVisible(false);
            capacityBanner.setManaged(false);
            return;
        }
        String msg;
        if (atMax == selected) {
            msg = "⚠ All " + selected + " selected instance(s) are already at maximum secondary-IP capacity. "
                    + "Pick a larger instance type or release existing IPs first — or untick the affected rows.";
        } else {
            msg = "⚠ " + atMax + " of " + selected
                    + " selected instance(s) are at max capacity and will be skipped. "
                    + "The remaining " + (selected - atMax) + " will receive IPs.";
        }
        capacityBanner.setText(msg);
        capacityBanner.setVisible(true);
        capacityBanner.setManaged(true);
    }

    private void updateTotals() {
        int totalPrivate = instanceData.stream()
                .filter(InstanceIPInfo::isSelected)
                .mapToInt(InstanceIPInfo::getIpsToAdd)
                .sum();

        int totalPublic = allocatePublicIpsCheck.isSelected() ? totalPrivate : 0;

        totalOperationsLabel.setText(String.format("Total operations: %d private IPs, %d public IPs", totalPrivate, totalPublic));

        refreshCapacityBanner();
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
