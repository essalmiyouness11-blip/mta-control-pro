package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.service.cloud.AWSClientFactory;
import com.agency.mtacontrol.workflow.BulkInstanceManagementWorkflow;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.control.cell.PropertyValueFactory;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.stage.Modality;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import com.agency.mtacontrol.ui.theme.AppTheme;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

/**
 * Bulk Instance Management Dialog - UI for BulkInstanceManagementWorkflow.
 * Provides bulk operations for managing EC2 instances.
 */
public class BulkInstanceManagementDialog extends Dialog<Void> {

    private final AWSClientFactory clientFactory;
    private final BulkInstanceManagementWorkflow workflow;

    // UI Components
    private ComboBox<OperationType> operationCombo;
    private TextArea instanceIdsArea;
    private CheckBox forceStopCheckBox;
    private VBox forceStopSection;
    private Button analyzeButton;
    private Button executeButton;
    private TableView<InstanceRow> instancesTable;
    private ObservableList<InstanceRow> instancesData;
    private ProgressBar progressBar;
    private Label progressLabel;
    private Label statusLabel;
    private TextArea resultArea;

    private enum OperationType {
        ANALYZE("Analyze Instances", "View current state of instances"),
        START("Start Instances", "Start stopped instances"),
        STOP("Stop Instances", "Stop running instances gracefully"),
        REBOOT("Reboot Instances", "Reboot running instances"),
        TERMINATE("Terminate Instances", "⚠️ Permanently delete instances");

        private final String displayName;
        private final String description;

        OperationType(String displayName, String description) {
            this.displayName = displayName;
            this.description = description;
        }

        public String getDisplayName() {
            return displayName;
        }

        public String getDescription() {
            return description;
        }
    }

    public static class InstanceRow {
        private final String instanceId;
        private final String name;
        private final String state;
        private final String instanceType;
        private final String publicIp;
        private final String privateIp;

        public InstanceRow(String instanceId, String name, String state, String instanceType,
                           String publicIp, String privateIp) {
            this.instanceId = instanceId;
            this.name = name;
            this.state = state;
            this.instanceType = instanceType;
            this.publicIp = publicIp != null ? publicIp : "N/A";
            this.privateIp = privateIp != null ? privateIp : "N/A";
        }

        public String getInstanceId() {
            return instanceId;
        }

        public String getName() {
            return name;
        }

        public String getState() {
            return state;
        }

        public String getInstanceType() {
            return instanceType;
        }

        public String getPublicIp() {
            return publicIp;
        }

        public String getPrivateIp() {
            return privateIp;
        }
    }

    public BulkInstanceManagementDialog(AWSClientFactory clientFactory) {
        this.clientFactory = clientFactory;
        this.workflow = new BulkInstanceManagementWorkflow(clientFactory);

        setTitle("Bulk Instance Management");
        initModality(Modality.APPLICATION_MODAL);
        setHeaderText("Bulk Operations for EC2 Instances");

        buildUI();
        setupBindings();
    }

    private void buildUI() {
        DialogPane dialogPane = getDialogPane();
        dialogPane.getButtonTypes().addAll(ButtonType.CLOSE);
        dialogPane.setPrefWidth(950);
        dialogPane.setPrefHeight(800);

        VBox content = new VBox(16);
        content.setPadding(new Insets(16));

        // Info box
        HBox infoBox = buildInfoBox();

        // Operation selection
        VBox operationSection = buildOperationSection();

        // Input section
        VBox inputSection = buildInputSection();

        // Force stop section (hidden by default)
        forceStopSection = buildForceStopSection();
        forceStopSection.setVisible(false);
        forceStopSection.setManaged(false);

        // Analysis section
        VBox analysisSection = buildAnalysisSection();

        // Action section
        HBox actionSection = buildActionSection();

        // Progress section
        VBox progressSection = buildProgressSection();

        // Result section
        VBox resultSection = buildResultSection();

        ScrollPane scrollPane = new ScrollPane(content);
        scrollPane.setFitToWidth(true);
        scrollPane.setPrefViewportHeight(700);

        content.getChildren().addAll(
                infoBox,
                new Separator(),
                operationSection,
                inputSection,
                forceStopSection,
                new Separator(),
                analysisSection,
                new Separator(),
                actionSection,
                progressSection,
                resultSection
        );

        dialogPane.setContent(scrollPane);
    }

    private HBox buildInfoBox() {
        HBox info = new HBox(12);
        info.setAlignment(Pos.CENTER_LEFT);
        info.getStyleClass().addAll("alert-box", "alert-box-info");

        FontIcon icon = new FontIcon(FontAwesomeSolid.SERVER);
        icon.setIconSize(24);
        icon.setIconColor(Color.web(AppTheme.PRIMARY));

        VBox textBox = new VBox(4);
        Label titleLabel = new Label("Bulk Instance Operations");
        titleLabel.getStyleClass().add("font-bold");
        com.agency.mtacontrol.ui.theme.StyleUtils.applyTextColor(titleLabel, com.agency.mtacontrol.ui.theme.StyleUtils.TextColor.PRIMARY);

        Label descLabel = new Label(
                "Manage multiple EC2 instances simultaneously. Operations are processed in parallel for performance."
        );
        descLabel.setWrapText(true);
        descLabel.getStyleClass().add("label-body");

        textBox.getChildren().addAll(titleLabel, descLabel);
        HBox.setHgrow(textBox, Priority.ALWAYS);

        info.getChildren().addAll(icon, textBox);
        return info;
    }

    private VBox buildOperationSection() {
        VBox section = new VBox(8);

        Label label = new Label("Select Operation");
        label.getStyleClass().add("label-section-header");

        operationCombo = new ComboBox<>();
        operationCombo.getItems().addAll(OperationType.values());
        operationCombo.setValue(OperationType.ANALYZE);
        operationCombo.setPrefWidth(500);

        // Custom cell factory
        operationCombo.setCellFactory(lv -> new ListCell<>() {
            @Override
            protected void updateItem(OperationType item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setGraphic(null);
                } else {
                    VBox box = new VBox(2);
                    Label name = new Label(item.getDisplayName());
                    name.getStyleClass().add("font-bold");
                    Label desc = new Label(item.getDescription());
                    desc.getStyleClass().add("label-helper");
                    box.getChildren().addAll(name, desc);
                    setGraphic(box);
                }
            }
        });

        operationCombo.setButtonCell(new ListCell<>() {
            @Override
            protected void updateItem(OperationType item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                } else {
                    setText(item.getDisplayName());
                }
            }
        });

        section.getChildren().addAll(label, operationCombo);
        return section;
    }

    private VBox buildInputSection() {
        VBox section = new VBox(8);

        Label label = new Label("Instance IDs (one per line or comma-separated)");
        label.getStyleClass().add("font-bold");

        instanceIdsArea = new TextArea();
        instanceIdsArea.setPromptText("i-xxxxxxxxxxxxx\ni-yyyyyyyyyyy\n...");
        instanceIdsArea.setPrefRowCount(5);
        instanceIdsArea.setPrefWidth(500);

        section.getChildren().addAll(label, instanceIdsArea);
        return section;
    }

    private VBox buildForceStopSection() {
        VBox section = new VBox(8);
        section.getStyleClass().addAll("alert-box", "alert-box-warning");

        Label titleLabel = new Label("Stop Options");
        titleLabel.getStyleClass().add("font-bold");
        com.agency.mtacontrol.ui.theme.StyleUtils.applyTextColor(titleLabel, com.agency.mtacontrol.ui.theme.StyleUtils.TextColor.WARNING_DARK);

        forceStopCheckBox = new CheckBox("Force Stop (No Graceful Shutdown)");
        forceStopCheckBox.getStyleClass().add("text-warning-dark");

        Label hintLabel = new Label(
                "Force stop immediately terminates the instance without graceful shutdown. " +
                "Use for unresponsive instances only."
        );
        hintLabel.setWrapText(true);
        hintLabel.getStyleClass().add("label-helper");
        hintLabel.getStyleClass().add("text-warning-dark");

        section.getChildren().addAll(titleLabel, forceStopCheckBox, hintLabel);
        return section;
    }

    private VBox buildAnalysisSection() {
        VBox section = new VBox(12);

        HBox headerBox = new HBox(12);
        headerBox.setAlignment(Pos.CENTER_LEFT);

        Label label = new Label("Instance Analysis");
        label.getStyleClass().add("label-section-header");

        analyzeButton = new Button("Analyze Instances");
        FontIcon analyzeIcon = new FontIcon(FontAwesomeSolid.SEARCH);
        analyzeIcon.setIconSize(12);
        analyzeButton.setGraphic(analyzeIcon);

        headerBox.getChildren().addAll(label, analyzeButton);

        // Table
        instancesTable = new TableView<>();
        instancesData = FXCollections.observableArrayList();
        instancesTable.setItems(instancesData);
        instancesTable.setPrefHeight(200);
        instancesTable.setPlaceholder(new Label("No instances analyzed"));

        TableColumn<InstanceRow, String> idCol = new TableColumn<>("Instance ID");
        idCol.setCellValueFactory(new PropertyValueFactory<>("instanceId"));
        idCol.setPrefWidth(150);

        TableColumn<InstanceRow, String> nameCol = new TableColumn<>("Name");
        nameCol.setCellValueFactory(new PropertyValueFactory<>("name"));
        nameCol.setPrefWidth(120);

        TableColumn<InstanceRow, String> stateCol = new TableColumn<>("State");
        stateCol.setCellValueFactory(new PropertyValueFactory<>("state"));
        stateCol.setPrefWidth(100);

        TableColumn<InstanceRow, String> typeCol = new TableColumn<>("Type");
        typeCol.setCellValueFactory(new PropertyValueFactory<>("instanceType"));
        typeCol.setPrefWidth(100);

        TableColumn<InstanceRow, String> publicIpCol = new TableColumn<>("Public IP");
        publicIpCol.setCellValueFactory(new PropertyValueFactory<>("publicIp"));
        publicIpCol.setPrefWidth(130);

        TableColumn<InstanceRow, String> privateIpCol = new TableColumn<>("Private IP");
        privateIpCol.setCellValueFactory(new PropertyValueFactory<>("privateIp"));
        privateIpCol.setPrefWidth(130);

        instancesTable.getColumns().addAll(idCol, nameCol, stateCol, typeCol, publicIpCol, privateIpCol);
        instancesTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);

        com.agency.mtacontrol.ui.TableViewEnhancer<InstanceRow> enhancer =
                new com.agency.mtacontrol.ui.TableViewEnhancer<>(instancesTable);
        javafx.scene.layout.HBox tableToolbar = enhancer.buildCompactToolbar();

        section.getChildren().addAll(headerBox, tableToolbar, instancesTable);
        return section;
    }

    private HBox buildActionSection() {
        HBox section = new HBox(12);
        section.setAlignment(Pos.CENTER_LEFT);

        executeButton = new Button("Execute Operation");
        executeButton.getStyleClass().addAll("button", "button-primary");

        FontIcon executeIcon = new FontIcon(FontAwesomeSolid.PLAY);
        executeIcon.setIconSize(14);
        executeIcon.setIconColor(Color.WHITE);
        executeButton.setGraphic(executeIcon);

        statusLabel = new Label();

        section.getChildren().addAll(executeButton, statusLabel);
        return section;
    }

    private VBox buildProgressSection() {
        VBox section = new VBox(8);
        section.setVisible(false);
        section.setManaged(false);

        progressBar = new ProgressBar(0);
        progressBar.setPrefWidth(500);

        progressLabel = new Label();
        progressLabel.getStyleClass().add("label-caption");

        section.getChildren().addAll(progressBar, progressLabel);
        return section;
    }

    private VBox buildResultSection() {
        VBox section = new VBox(8);

        Label label = new Label("Results");
        label.getStyleClass().add("font-bold");

        resultArea = new TextArea();
        resultArea.setEditable(false);
        resultArea.setPrefRowCount(6);
        resultArea.setPrefWidth(500);
        resultArea.getStyleClass().add("mono");

        section.getChildren().addAll(label, resultArea);
        return section;
    }

    private void setupBindings() {
        // Show/hide force stop section for STOP operation
        operationCombo.valueProperty().addListener((obs, oldVal, newVal) -> {
            boolean isStop = newVal == OperationType.STOP;
            forceStopSection.setVisible(isStop);
            forceStopSection.setManaged(isStop);

            // Change execute button color for destructive operations
            if (newVal == OperationType.TERMINATE) {
                executeButton.getStyleClass().clear();
                executeButton.getStyleClass().addAll("button", "button-danger");
            } else {
                executeButton.getStyleClass().clear();
                executeButton.getStyleClass().addAll("button", "button-primary");
            }

            resultArea.clear();
        });

        // Analyze button action
        analyzeButton.setOnAction(e -> analyzeInstances());

        // Execute button action
        executeButton.setOnAction(e -> executeOperation());
    }

    private void analyzeInstances() {
        List<String> instanceIds = parseIds(instanceIdsArea.getText());
        if (instanceIds.isEmpty()) {
            showError("Please provide instance IDs");
            return;
        }

        analyzeButton.setDisable(true);
        statusLabel.setText("Analyzing...");
        com.agency.mtacontrol.ui.theme.StyleUtils.applyTextColor(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.TextColor.NEUTRAL_DARK);
        instancesData.clear();
        resultArea.clear();

        CompletableFuture.supplyAsync(() -> workflow.analyzeInstances(instanceIds))
                .thenAccept(analysis -> Platform.runLater(() -> {
                    if (analysis.error != null) {
                        statusLabel.setText("✗ Analysis Failed");
                        com.agency.mtacontrol.ui.theme.StyleUtils.applyBoldStatus(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.BoldStatus.DANGER);
                        resultArea.setText("Error: " + analysis.error);
                    } else {
                        statusLabel.setText("✓ Analysis Complete");
                        com.agency.mtacontrol.ui.theme.StyleUtils.applyBoldStatus(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.BoldStatus.SUCCESS);
                        resultArea.setText(analysis.getSummary());

                        // Populate table
                        for (var info : analysis.instances) {
                            instancesData.add(new InstanceRow(
                                    info.instanceId,
                                    info.name,
                                    info.state,
                                    info.instanceType,
                                    info.publicIp,
                                    info.privateIp
                            ));
                        }
                    }

                    analyzeButton.setDisable(false);
                }));
    }

    private void executeOperation() {
        OperationType operation = operationCombo.getValue();

        // Confirmation for destructive operations
        if (operation == OperationType.TERMINATE) {
            boolean confirmed = DialogUtils.showDangerConfirmation(
                    "Confirm Termination",
                    "Permanently Delete Instances?",
                    "This will PERMANENTLY DELETE the selected instances. This action CANNOT be undone!",
                    "Terminate Instances");
            if (!confirmed) return;
        } else if (operation == OperationType.STOP) {
            boolean confirmed = DialogUtils.showConfirmation(
                    "Confirm Stop",
                    "Stop Selected Instances?",
                    "This will stop the selected instances. They can be restarted later.");
            if (!confirmed) return;
        } else if (operation == OperationType.REBOOT) {
            boolean confirmed = DialogUtils.showConfirmation(
                    "Confirm Reboot",
                    "Reboot Selected Instances?",
                    "This will reboot the selected instances. They will be temporarily unavailable.");
            if (!confirmed) return;
        }

        List<String> instanceIds = parseIds(instanceIdsArea.getText());
        if (instanceIds.isEmpty()) {
            showError("Please provide instance IDs");
            return;
        }

        executeButton.setDisable(true);
        progressBar.getParent().setVisible(true);
        progressBar.getParent().setManaged(true);
        statusLabel.setText("Executing...");
        com.agency.mtacontrol.ui.theme.StyleUtils.applyTextColor(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.TextColor.NEUTRAL_DARK);
        resultArea.clear();

        // Run through BackgroundJobManager — visible in Operation Center + tray,
        // survives dialog close, persists for crash recovery.
        com.agency.mtacontrol.service.job.BackgroundJobManager.getInstance().submit(
                com.agency.mtacontrol.service.job.JobSpec.of(
                        "Bulk Instance " + operation.name() + " — " + instanceIds.size() + " instance(s)")
                    .category("aws")
                    .type(com.agency.mtacontrol.service.OperationManager.OperationType.OTHER)
                    .persistent(true)
                    .timeout(java.time.Duration.ofMinutes(15))
                    .work(ctx -> {
                        try {
                            ctx.setPhase(operation.name());
                            switch (operation) {
                                case ANALYZE:
                                    Platform.runLater(() -> {
                                        statusLabel.setText("ℹ Use Analyze Button");
                                        com.agency.mtacontrol.ui.theme.StyleUtils.applyTextColor(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.TextColor.PRIMARY);
                                        resultArea.setText("Use the 'Analyze Instances' button above");
                                        executeButton.setDisable(false);
                                    });
                                    break;
                                case START:
                                    executeStart(instanceIds);
                                    break;
                                case STOP:
                                    executeStop(instanceIds);
                                    break;
                                case REBOOT:
                                    executeReboot(instanceIds);
                                    break;
                                case TERMINATE:
                                    executeTerminate(instanceIds);
                                    break;
                            }
                            return com.agency.mtacontrol.service.job.JobResult.success(operation.name() + " complete");
                        } catch (Exception ex) {
                            Platform.runLater(() -> {
                                statusLabel.setText("✗ Error");
                                com.agency.mtacontrol.ui.theme.StyleUtils.applyBoldStatus(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.BoldStatus.DANGER);
                                resultArea.setText("Error: " + ex.getMessage());
                                executeButton.setDisable(false);
                            });
                            return com.agency.mtacontrol.service.job.JobResult.failure(ex.getMessage(), ex);
                        }
                    })
        );
    }

    private void executeStart(List<String> instanceIds) {
        BulkInstanceManagementWorkflow.InstanceOperationResult result =
                workflow.startInstances(instanceIds, this::updateProgress);

        displayResult(result);
    }

    private void executeStop(List<String> instanceIds) {
        boolean force = forceStopCheckBox.isSelected();
        BulkInstanceManagementWorkflow.InstanceOperationResult result =
                workflow.stopInstances(instanceIds, force, this::updateProgress);

        displayResult(result);
    }

    private void executeReboot(List<String> instanceIds) {
        BulkInstanceManagementWorkflow.InstanceOperationResult result =
                workflow.rebootInstances(instanceIds, this::updateProgress);

        displayResult(result);
    }

    private void executeTerminate(List<String> instanceIds) {
        BulkInstanceManagementWorkflow.InstanceOperationResult result =
                workflow.terminateInstances(instanceIds, this::updateProgress);

        displayResult(result);
    }

    private void displayResult(BulkInstanceManagementWorkflow.InstanceOperationResult result) {
        Platform.runLater(() -> {
            if (result.success) {
                statusLabel.setText("✓ Success");
                com.agency.mtacontrol.ui.theme.StyleUtils.applyBoldStatus(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.BoldStatus.SUCCESS);
            } else {
                statusLabel.setText("✗ Failed");
                com.agency.mtacontrol.ui.theme.StyleUtils.applyBoldStatus(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.BoldStatus.DANGER);
            }

            resultArea.setText(result.getSummary() + "\n\n" + result.message +
                    (result.details != null ? "\n\n" + result.details : ""));

            executeButton.setDisable(false);

            // Suggest re-analysis
            if (result.success) {
                resultArea.appendText("\n\nTip: Click 'Analyze Instances' to see updated state.");
            }
        });
    }

    private void updateProgress(String message, int current, int total) {
        Platform.runLater(() -> {
            double progress = total > 0 ? (double) current / total : 0;
            progressBar.setProgress(progress);
            progressLabel.setText(message + " (" + current + "/" + total + ")");
        });
    }

    private void showError(String message) {
        statusLabel.setText("✗ Error");
        com.agency.mtacontrol.ui.theme.StyleUtils.applyBoldStatus(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.BoldStatus.DANGER);
        resultArea.setText("Error: " + message);
    }

    private List<String> parseIds(String text) {
        if (text == null || text.trim().isEmpty()) {
            return List.of();
        }

        return Arrays.stream(text.split("[,\\n\\r]+"))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toList());
    }
}
