package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.service.cloud.AWSClientFactory;
import com.agency.mtacontrol.workflow.InstanceIPMigrationWorkflow;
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
 * Instance IP Migration Dialog - UI for InstanceIPMigrationWorkflow.
 * Provides IP migration operations between EC2 instances.
 */
public class InstanceIPMigrationDialog extends Dialog<Void> {

    private final AWSClientFactory clientFactory;
    private final InstanceIPMigrationWorkflow workflow;

    // UI Components
    private ComboBox<MigrationType> migrationTypeCombo;
    private TextField sourceInstanceField;
    private TextField targetInstanceField;
    private TextArea allocationIdsArea;
    private CheckBox preservePtrCheckBox;
    private VBox allocationIdsSection;
    private Button analyzeButton;
    private Button migrateButton;
    private Label sourceStatusLabel;
    private Label targetStatusLabel;
    private TableView<IPInfoRow> sourceIpsTable;
    private ObservableList<IPInfoRow> sourceIpsData;
    private TableView<IPInfoRow> targetIpsTable;
    private ObservableList<IPInfoRow> targetIpsData;
    private ProgressBar progressBar;
    private Label progressLabel;
    private Label statusLabel;
    private TextArea resultArea;

    private InstanceIPMigrationWorkflow.MigrationAnalysis currentAnalysis;

    private enum MigrationType {
        ALL_SECONDARY("Migrate All Secondary IPs", "Move all secondary IPs from source to target"),
        SPECIFIC_IPS("Migrate Specific IPs", "Move selected IPs to target instance");

        private final String displayName;
        private final String description;

        MigrationType(String displayName, String description) {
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

    public static class IPInfoRow {
        private final String publicIp;
        private final String privateIp;
        private final String allocationId;
        private final String hasPtrRecord;

        public IPInfoRow(String publicIp, String privateIp, String allocationId, boolean hasPtrRecord) {
            this.publicIp = publicIp;
            this.privateIp = privateIp;
            this.allocationId = allocationId;
            this.hasPtrRecord = hasPtrRecord ? "Yes" : "No";
        }

        public String getPublicIp() {
            return publicIp;
        }

        public String getPrivateIp() {
            return privateIp;
        }

        public String getAllocationId() {
            return allocationId;
        }

        public String getHasPtrRecord() {
            return hasPtrRecord;
        }
    }

    public InstanceIPMigrationDialog(AWSClientFactory clientFactory) {
        this.clientFactory = clientFactory;
        this.workflow = new InstanceIPMigrationWorkflow(clientFactory);

        setTitle("Instance IP Migration");
        initModality(Modality.APPLICATION_MODAL);
        setHeaderText("Transfer Elastic IPs Between Instances");

        buildUI();
        setupBindings();
    }

    private void buildUI() {
        DialogPane dialogPane = getDialogPane();
        dialogPane.getButtonTypes().addAll(ButtonType.CLOSE);
        // [AGENT-FIX] Responsive sizing
        javafx.geometry.Rectangle2D screenBounds = javafx.stage.Screen.getPrimary().getVisualBounds();
        dialogPane.setPrefWidth(Math.min(screenBounds.getWidth() * 0.6, screenBounds.getWidth() - 100));
        dialogPane.setPrefHeight(Math.min(screenBounds.getHeight() * 0.85, screenBounds.getHeight() - 80));
        dialogPane.setMinWidth(800);
        dialogPane.setMinHeight(650);

        VBox content = new VBox(16);
        content.setPadding(new Insets(16));

        // Info box
        HBox infoBox = buildInfoBox();

        // Migration type selection
        VBox typeSection = buildMigrationTypeSection();

        // Instance selection
        VBox instanceSection = buildInstanceSection();

        // Allocation IDs section (for specific IPs mode)
        allocationIdsSection = buildAllocationIdsSection();
        allocationIdsSection.setVisible(false);
        allocationIdsSection.setManaged(false);

        // Options section
        VBox optionsSection = buildOptionsSection();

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
                typeSection,
                instanceSection,
                allocationIdsSection,
                new Separator(),
                optionsSection,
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
        info.getStyleClass().add("alert-box-info");

        FontIcon icon = new FontIcon(FontAwesomeSolid.INFO_CIRCLE);
        icon.setIconSize(24);
        icon.setIconColor(Color.web(AppTheme.PRIMARY));

        VBox textBox = new VBox(4);
        Label titleLabel = new Label("IP Migration");
        titleLabel.getStyleClass().add("label-field");

        Label descLabel = new Label(
                "Transfer Elastic IPs between EC2 instances. PTR records can be preserved during migration. " +
                "Always analyze migration feasibility before executing."
        );
        descLabel.setWrapText(true);
        descLabel.getStyleClass().add("label-body");

        textBox.getChildren().addAll(titleLabel, descLabel);
        HBox.setHgrow(textBox, Priority.ALWAYS);

        info.getChildren().addAll(icon, textBox);
        return info;
    }

    private VBox buildMigrationTypeSection() {
        VBox section = new VBox(8);

        Label label = new Label("Migration Type");
        label.getStyleClass().add("label-section-header");

        migrationTypeCombo = new ComboBox<>();
        migrationTypeCombo.getItems().addAll(MigrationType.values());
        migrationTypeCombo.setValue(MigrationType.ALL_SECONDARY);
        migrationTypeCombo.setPrefWidth(500);

        // Custom cell factory
        migrationTypeCombo.setCellFactory(lv -> new ListCell<>() {
            @Override
            protected void updateItem(MigrationType item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setGraphic(null);
                } else {
                    VBox box = new VBox(2);
                    Label name = new Label(item.getDisplayName());
                    name.getStyleClass().add("label-field");
                    Label desc = new Label(item.getDescription());
                    desc.getStyleClass().add("label-helper");
                    box.getChildren().addAll(name, desc);
                    setGraphic(box);
                }
            }
        });

        migrationTypeCombo.setButtonCell(new ListCell<>() {
            @Override
            protected void updateItem(MigrationType item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                } else {
                    setText(item.getDisplayName());
                }
            }
        });

        section.getChildren().addAll(label, migrationTypeCombo);
        return section;
    }

    private VBox buildInstanceSection() {
        VBox section = new VBox(12);

        GridPane grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(8);

        // Source instance
        Label sourceLabel = new Label("Source Instance ID:");
        sourceLabel.getStyleClass().add("label-field");
        sourceInstanceField = new TextField();
        sourceInstanceField.setPromptText("i-xxxxxxxxxxxxx");
        sourceInstanceField.setPrefWidth(200);

        // Target instance
        Label targetLabel = new Label("Target Instance ID:");
        targetLabel.getStyleClass().add("label-field");
        targetInstanceField = new TextField();
        targetInstanceField.setPromptText("i-yyyyyyyyyyy");
        targetInstanceField.setPrefWidth(200);

        grid.add(sourceLabel, 0, 0);
        grid.add(sourceInstanceField, 1, 0);
        grid.add(targetLabel, 0, 1);
        grid.add(targetInstanceField, 1, 1);

        section.getChildren().add(grid);
        return section;
    }

    private VBox buildAllocationIdsSection() {
        VBox section = new VBox(8);

        Label label = new Label("Allocation IDs to Migrate (one per line or comma-separated)");
        label.getStyleClass().add("label-field");

        allocationIdsArea = new TextArea();
        allocationIdsArea.setPromptText("eipalloc-xxxxx\neipalloc-yyyyy\n...");
        allocationIdsArea.setPrefRowCount(4);
        allocationIdsArea.setPrefWidth(500);

        section.getChildren().addAll(label, allocationIdsArea);
        return section;
    }

    private VBox buildOptionsSection() {
        VBox section = new VBox(8);

        preservePtrCheckBox = new CheckBox("Preserve PTR Records During Migration");
        preservePtrCheckBox.setSelected(true);
        preservePtrCheckBox.getStyleClass().add("label-field");

        Label hintLabel = new Label(
                "PTR records will be backed up before migration and restored on the target instance"
        );
        hintLabel.getStyleClass().add("label-helper");

        section.getChildren().addAll(preservePtrCheckBox, hintLabel);
        return section;
    }

    private VBox buildAnalysisSection() {
        VBox section = new VBox(12);

        HBox headerBox = new HBox(12);
        headerBox.setAlignment(Pos.CENTER_LEFT);

        Label label = new Label("Migration Analysis");
        label.getStyleClass().add("label-section-header");

        analyzeButton = new Button("Analyze Feasibility");
        FontIcon analyzeIcon = new FontIcon(FontAwesomeSolid.SEARCH);
        analyzeIcon.setIconSize(12);
        analyzeButton.setGraphic(analyzeIcon);

        headerBox.getChildren().addAll(label, analyzeButton);

        // Source instance info
        VBox sourceBox = new VBox(8);
        Label sourceTitle = new Label("Source Instance");
        sourceTitle.getStyleClass().add("label-field");
        sourceStatusLabel = new Label("Not analyzed");
        sourceStatusLabel.getStyleClass().add("label-caption");

        sourceIpsTable = new TableView<>();
        sourceIpsData = FXCollections.observableArrayList();
        sourceIpsTable.setItems(sourceIpsData);
        sourceIpsTable.setPrefHeight(120);
        sourceIpsTable.setPlaceholder(new Label("No analysis performed"));

        TableColumn<IPInfoRow, String> srcIpCol = new TableColumn<>("Public IP");
        srcIpCol.setCellValueFactory(new PropertyValueFactory<>("publicIp"));
        srcIpCol.setPrefWidth(150);

        TableColumn<IPInfoRow, String> srcPrivateCol = new TableColumn<>("Private IP");
        srcPrivateCol.setCellValueFactory(new PropertyValueFactory<>("privateIp"));
        srcPrivateCol.setPrefWidth(130);

        TableColumn<IPInfoRow, String> srcAllocCol = new TableColumn<>("Allocation ID");
        srcAllocCol.setCellValueFactory(new PropertyValueFactory<>("allocationId"));
        srcAllocCol.setPrefWidth(180);

        TableColumn<IPInfoRow, String> srcPtrCol = new TableColumn<>("Has PTR");
        srcPtrCol.setCellValueFactory(new PropertyValueFactory<>("hasPtrRecord"));
        srcPtrCol.setPrefWidth(80);

        sourceIpsTable.getColumns().addAll(srcIpCol, srcPrivateCol, srcAllocCol, srcPtrCol);
        sourceIpsTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        HBox srcTableToolbar = new com.agency.mtacontrol.ui.TableViewEnhancer<>(sourceIpsTable).buildCompactToolbar();
        sourceBox.getChildren().addAll(sourceTitle, sourceStatusLabel, srcTableToolbar, sourceIpsTable);

        // Target instance info
        VBox targetBox = new VBox(8);
        Label targetTitle = new Label("Target Instance");
        targetTitle.getStyleClass().add("label-field");
        targetStatusLabel = new Label("Not analyzed");
        targetStatusLabel.getStyleClass().add("label-caption");

        targetIpsTable = new TableView<>();
        targetIpsData = FXCollections.observableArrayList();
        targetIpsTable.setItems(targetIpsData);
        targetIpsTable.setPrefHeight(120);
        targetIpsTable.setPlaceholder(new Label("No analysis performed"));

        TableColumn<IPInfoRow, String> tgtIpCol = new TableColumn<>("Public IP");
        tgtIpCol.setCellValueFactory(new PropertyValueFactory<>("publicIp"));
        tgtIpCol.setPrefWidth(150);

        TableColumn<IPInfoRow, String> tgtPrivateCol = new TableColumn<>("Private IP");
        tgtPrivateCol.setCellValueFactory(new PropertyValueFactory<>("privateIp"));
        tgtPrivateCol.setPrefWidth(130);

        TableColumn<IPInfoRow, String> tgtAllocCol = new TableColumn<>("Allocation ID");
        tgtAllocCol.setCellValueFactory(new PropertyValueFactory<>("allocationId"));
        tgtAllocCol.setPrefWidth(180);

        TableColumn<IPInfoRow, String> tgtPtrCol = new TableColumn<>("Has PTR");
        tgtPtrCol.setCellValueFactory(new PropertyValueFactory<>("hasPtrRecord"));
        tgtPtrCol.setPrefWidth(80);

        targetIpsTable.getColumns().addAll(tgtIpCol, tgtPrivateCol, tgtAllocCol, tgtPtrCol);
        targetIpsTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        HBox tgtTableToolbar = new com.agency.mtacontrol.ui.TableViewEnhancer<>(targetIpsTable).buildCompactToolbar();
        targetBox.getChildren().addAll(targetTitle, targetStatusLabel, tgtTableToolbar, targetIpsTable);

        section.getChildren().addAll(headerBox, sourceBox, targetBox);
        return section;
    }

    private HBox buildActionSection() {
        HBox section = new HBox(12);
        section.setAlignment(Pos.CENTER_LEFT);

        migrateButton = new Button("Execute Migration");
        migrateButton.getStyleClass().addAll("button", "button-primary");
        migrateButton.setDisable(true);

        FontIcon migrateIcon = new FontIcon(FontAwesomeSolid.EXCHANGE_ALT);
        migrateIcon.setIconSize(14);
        migrateIcon.setIconColor(Color.WHITE);
        migrateButton.setGraphic(migrateIcon);

        statusLabel = new Label();

        section.getChildren().addAll(migrateButton, statusLabel);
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
        label.getStyleClass().add("label-field");

        resultArea = new TextArea();
        resultArea.setEditable(false);
        resultArea.setPrefRowCount(6);
        resultArea.setPrefWidth(500);
        resultArea.getStyleClass().add("mono");

        section.getChildren().addAll(label, resultArea);
        return section;
    }

    private void setupBindings() {
        // Show/hide allocation IDs section based on migration type
        migrationTypeCombo.valueProperty().addListener((obs, oldVal, newVal) -> {
            boolean showAllocationIds = newVal == MigrationType.SPECIFIC_IPS;
            allocationIdsSection.setVisible(showAllocationIds);
            allocationIdsSection.setManaged(showAllocationIds);

            currentAnalysis = null;
            migrateButton.setDisable(true);
            resultArea.clear();
        });

        // Analyze button action
        analyzeButton.setOnAction(e -> analyzeMigration());

        // Migrate button action
        migrateButton.setOnAction(e -> executeMigration());
    }

    private void analyzeMigration() {
        String sourceId = sourceInstanceField.getText().trim();
        String targetId = targetInstanceField.getText().trim();

        if (sourceId.isEmpty() || targetId.isEmpty()) {
            showError("Please provide both source and target instance IDs");
            return;
        }

        analyzeButton.setDisable(true);
        statusLabel.setText("Analyzing...");
        com.agency.mtacontrol.ui.theme.StyleUtils.applyTextColor(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.TextColor.NEUTRAL_DARK);
        resultArea.clear();
        sourceIpsData.clear();
        targetIpsData.clear();
        migrateButton.setDisable(true);

        CompletableFuture.supplyAsync(() -> workflow.analyzeMigration(sourceId, targetId))
                .thenAccept(analysis -> Platform.runLater(() -> {
                    currentAnalysis = analysis;

                    if (analysis.error != null) {
                        statusLabel.setText("✗ Analysis Failed");
                        com.agency.mtacontrol.ui.theme.StyleUtils.applyBoldStatus(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.BoldStatus.DANGER);
                        resultArea.setText("Error: " + analysis.error);

                    } else if (!analysis.canMigrate) {
                        statusLabel.setText("✗ Migration Not Feasible");
                        com.agency.mtacontrol.ui.theme.StyleUtils.applyBoldStatus(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.BoldStatus.WARNING);
                        resultArea.setText("Validation Error: " + analysis.validationError);

                        // Still show instance info
                        populateInstanceInfo(analysis);

                    } else {
                        statusLabel.setText("✓ Migration Feasible");
                        com.agency.mtacontrol.ui.theme.StyleUtils.applyBoldStatus(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.BoldStatus.SUCCESS);
                        resultArea.setText("Migration is feasible. Ready to proceed.");

                        populateInstanceInfo(analysis);
                        migrateButton.setDisable(false);
                    }

                    analyzeButton.setDisable(false);
                }));
    }

    private void populateInstanceInfo(InstanceIPMigrationWorkflow.MigrationAnalysis analysis) {
        // Source instance
        if (analysis.sourceInfo != null) {
            sourceStatusLabel.setText(String.format("%s (%s) - %d secondary IP(s)",
                    analysis.sourceInfo.instanceId,
                    analysis.sourceInfo.state,
                    analysis.sourceInfo.secondaryIps.size()));

            for (var ipInfo : analysis.sourceInfo.secondaryIps) {
                sourceIpsData.add(new IPInfoRow(
                        ipInfo.publicIp != null ? ipInfo.publicIp : "N/A",
                        ipInfo.privateIp,
                        ipInfo.allocationId != null ? ipInfo.allocationId : "N/A",
                        false  // hasPtrRecord not available in SecondaryIpInfo
                ));
            }
        }

        // Target instance
        if (analysis.targetInfo != null) {
            targetStatusLabel.setText(String.format("%s (%s) - %d IP(s)",
                    analysis.targetInfo.instanceId,
                    analysis.targetInfo.state,
                    analysis.targetInfo.secondaryIps.size()));

            for (var ipInfo : analysis.targetInfo.secondaryIps) {
                targetIpsData.add(new IPInfoRow(
                        ipInfo.publicIp != null ? ipInfo.publicIp : "N/A",
                        ipInfo.privateIp,
                        ipInfo.allocationId != null ? ipInfo.allocationId : "N/A",
                        false  // hasPtrRecord not available in SecondaryIpInfo
                ));
            }
        }
    }

    private void executeMigration() {
        if (currentAnalysis == null || !currentAnalysis.canMigrate) {
            showError("Please analyze migration feasibility first");
            return;
        }

        MigrationType type = migrationTypeCombo.getValue();

        boolean confirmed = DialogUtils.showConfirmation(
                "Confirm IP Migration",
                "Migrate IPs Between Instances?",
                "This will migrate " + (type == MigrationType.ALL_SECONDARY ? "all secondary" : "selected") +
                        " IPs from source to target instance. IPs will be temporarily disassociated during migration.",
                "Migrate", "Cancel");
        if (!confirmed) return;

        migrateButton.setDisable(true);
        analyzeButton.setDisable(true);
        progressBar.getParent().setVisible(true);
        progressBar.getParent().setManaged(true);
        statusLabel.setText("Migrating...");
        com.agency.mtacontrol.ui.theme.StyleUtils.applyTextColor(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.TextColor.NEUTRAL_DARK);
        resultArea.clear();

        com.agency.mtacontrol.service.job.BackgroundJobManager.getInstance().submit(
                com.agency.mtacontrol.service.job.JobSpec.of(
                        "Instance IP Migration — " + type.name())
                    .category("aws")
                    .type(com.agency.mtacontrol.service.OperationManager.OperationType.OTHER)
                    .persistent(true)
                    .timeout(java.time.Duration.ofMinutes(20))
                    .work(ctx -> {
                        try {
                            ctx.setPhase("Migrating IPs");
                            if (type == MigrationType.ALL_SECONDARY) {
                                executeMigrateAllSecondary();
                            } else {
                                executeMigrateSpecificIps();
                            }
                            return com.agency.mtacontrol.service.job.JobResult.success("Migration complete");
                        } catch (Exception ex) {
                            Platform.runLater(() -> {
                                statusLabel.setText("✗ Error");
                                com.agency.mtacontrol.ui.theme.StyleUtils.applyBoldStatus(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.BoldStatus.DANGER);
                                resultArea.setText("Error: " + ex.getMessage());
                                migrateButton.setDisable(false);
                                analyzeButton.setDisable(false);
                            });
                            return com.agency.mtacontrol.service.job.JobResult.failure(ex.getMessage(), ex);
                        }
                    })
        );
    }

    private void executeMigrateAllSecondary() {
        InstanceIPMigrationWorkflow.MigrationResult result = workflow.migrateSecondaryIps(
                currentAnalysis.sourceInstanceId,
                currentAnalysis.targetInstanceId,
                preservePtrCheckBox.isSelected(),
                this::updateProgress
        );

        Platform.runLater(() -> displayMigrationResult(result));
    }

    private void executeMigrateSpecificIps() {
        List<String> allocationIds = parseIds(allocationIdsArea.getText());
        if (allocationIds.isEmpty()) {
            showError("Please provide allocation IDs to migrate");
            return;
        }

        InstanceIPMigrationWorkflow.MigrationResult result = workflow.migrateSpecificIps(
                allocationIds,
                currentAnalysis.targetInstanceId,
                preservePtrCheckBox.isSelected(),
                this::updateProgress
        );

        Platform.runLater(() -> displayMigrationResult(result));
    }

    private void displayMigrationResult(InstanceIPMigrationWorkflow.MigrationResult result) {
        if (result.success) {
            statusLabel.setText("✓ Migration Complete");
            com.agency.mtacontrol.ui.theme.StyleUtils.applyBoldStatus(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.BoldStatus.SUCCESS);
        } else {
            statusLabel.setText("✗ Migration Failed");
            com.agency.mtacontrol.ui.theme.StyleUtils.applyBoldStatus(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.BoldStatus.DANGER);
        }

        StringBuilder details = new StringBuilder();
        details.append(result.getSummary()).append("\n\n").append(result.message);

        if (!result.migratedIps.isEmpty()) {
            details.append("\n\nMigrated IPs:\n");
            result.migratedIps.forEach(ip -> details.append("  - ").append(ip).append("\n"));
        }

        if (!result.failedIps.isEmpty()) {
            details.append("\nFailed IPs:\n");
            result.failedIps.forEach(ip -> details.append("  - ").append(ip).append("\n"));
        }

        if (result.error != null) {
            details.append("\n\nError: ").append(result.error);
        }

        resultArea.setText(details.toString());

        migrateButton.setDisable(false);
        analyzeButton.setDisable(false);

        // Suggest re-analysis
        if (result.success) {
            resultArea.appendText("\n\nTip: Run 'Analyze Feasibility' again to see updated state.");
        }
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
