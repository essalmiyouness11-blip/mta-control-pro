package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.service.cloud.AWSClientFactory;
import com.agency.mtacontrol.workflow.PTRManagementWorkflow;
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

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

/**
 * PTR Management Dialog - UI for PTRManagementWorkflow.
 * Provides comprehensive PTR record configuration and management.
 */
public class PTRManagementDialog extends Dialog<Void> {

    private final AWSClientFactory clientFactory;
    private final PTRManagementWorkflow workflow;

    // UI Components
    private ComboBox<OperationType> operationCombo;
    private TextArea allocationIdsArea;
    private TableView<PTRMappingRow> ptrMappingsTable;
    private ObservableList<PTRMappingRow> ptrMappingsData;
    private TextField patternField;
    private TextField domainField;
    private Spinner<Integer> startIndexSpinner;
    private CheckBox verifyPtrCheckBox;
    private Spinner<Integer> maxAttemptsSpinner;
    private Spinner<Integer> delaySecondsSpinner;
    private VBox setSection;
    private VBox resetSection;
    private VBox generateSection;
    private VBox validateSection;
    private Button analyzeButton;
    private Button generateButton;
    private Button executeButton;
    private ProgressBar progressBar;
    private Label progressLabel;
    private Label statusLabel;
    private TextArea resultArea;

    private enum OperationType {
        ANALYZE("Analyze PTR Records", "Audit current PTR configuration"),
        SET("Set PTR Records", "Configure PTR records via AWS API"),
        RESET("Reset PTR Records", "Remove PTR records with verification"),
        GENERATE("Generate PTR Hostnames", "Generate PTR patterns automatically"),
        VALIDATE("Validate PTR Records", "Verify PTR configuration"),
        EXPORT("Export Configuration", "Backup current PTR settings");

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

    public static class PTRMappingRow {
        private String allocationId;
        private String publicIp;
        private String ptrRecord;

        public PTRMappingRow(String allocationId, String publicIp, String ptrRecord) {
            this.allocationId = allocationId;
            this.publicIp = publicIp;
            this.ptrRecord = ptrRecord != null ? ptrRecord : "";
        }

        public String getAllocationId() {
            return allocationId;
        }

        public void setAllocationId(String allocationId) {
            this.allocationId = allocationId;
        }

        public String getPublicIp() {
            return publicIp;
        }

        public void setPublicIp(String publicIp) {
            this.publicIp = publicIp;
        }

        public String getPtrRecord() {
            return ptrRecord;
        }

        public void setPtrRecord(String ptrRecord) {
            this.ptrRecord = ptrRecord;
        }
    }

    public PTRManagementDialog(AWSClientFactory clientFactory) {
        this.clientFactory = clientFactory;
        this.workflow = new PTRManagementWorkflow(clientFactory);

        setTitle("PTR Management");
        initModality(Modality.APPLICATION_MODAL);
        setHeaderText("Comprehensive PTR Record Configuration");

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

        // Operation selection
        VBox operationSection = buildOperationSection();

        // Input section
        VBox inputSection = buildInputSection();

        // Set section (for SET operation)
        setSection = buildSetSection();
        setSection.setVisible(false);
        setSection.setManaged(false);

        // Reset section (for RESET operation)
        resetSection = buildResetSection();
        resetSection.setVisible(false);
        resetSection.setManaged(false);

        // Generate section (for GENERATE operation)
        generateSection = buildGenerateSection();
        generateSection.setVisible(false);
        generateSection.setManaged(false);

        // Validate section (for VALIDATE operation)
        validateSection = buildValidateSection();
        validateSection.setVisible(false);
        validateSection.setManaged(false);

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
                setSection,
                resetSection,
                generateSection,
                validateSection,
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

        FontIcon icon = new FontIcon(FontAwesomeSolid.NETWORK_WIRED);
        icon.setIconSize(24);
        icon.setIconColor(Color.web(AppTheme.PRIMARY));

        VBox textBox = new VBox(4);
        Label titleLabel = new Label("PTR Record Management");
        titleLabel.getStyleClass().add("label-field");

        Label descLabel = new Label(
                "Configure and manage PTR (reverse DNS) records for Elastic IPs. " +
                "PTR records are essential for email deliverability and domain reputation."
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
                    name.getStyleClass().add("label-field");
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

        Label label = new Label("Allocation IDs (one per line or comma-separated)");
        label.getStyleClass().add("label-field");

        allocationIdsArea = new TextArea();
        allocationIdsArea.setPromptText("eipalloc-xxxxx\neipalloc-yyyyy\n...");
        allocationIdsArea.setPrefRowCount(5);
        allocationIdsArea.setPrefWidth(500);

        section.getChildren().addAll(label, allocationIdsArea);
        return section;
    }

    private VBox buildSetSection() {
        VBox section = new VBox(12);
        section.getStyleClass().addAll("bg-secondary", "form-section");

        Label sectionLabel = new Label("PTR Mappings");
        sectionLabel.getStyleClass().add("label-field");

        // Table for PTR mappings
        ptrMappingsTable = new TableView<>();
        ptrMappingsData = FXCollections.observableArrayList();
        ptrMappingsTable.setItems(ptrMappingsData);
        ptrMappingsTable.setPrefHeight(200);
        ptrMappingsTable.setEditable(true);

        TableColumn<PTRMappingRow, String> allocCol = new TableColumn<>("Allocation ID");
        allocCol.setCellValueFactory(new PropertyValueFactory<>("allocationId"));
        allocCol.setPrefWidth(200);

        TableColumn<PTRMappingRow, String> ipCol = new TableColumn<>("Public IP");
        ipCol.setCellValueFactory(new PropertyValueFactory<>("publicIp"));
        ipCol.setPrefWidth(150);

        TableColumn<PTRMappingRow, String> ptrCol = new TableColumn<>("PTR Record");
        ptrCol.setCellValueFactory(new PropertyValueFactory<>("ptrRecord"));
        ptrCol.setPrefWidth(300);
        ptrCol.setEditable(true);

        ptrMappingsTable.getColumns().addAll(allocCol, ipCol, ptrCol);
        ptrMappingsTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);

        HBox buttonBox = new HBox(8);
        buttonBox.setAlignment(Pos.CENTER_LEFT);

        analyzeButton = new Button("Load Current PTR Records");
        FontIcon loadIcon = new FontIcon(FontAwesomeSolid.DOWNLOAD);
        loadIcon.setIconSize(12);
        analyzeButton.setGraphic(loadIcon);

        buttonBox.getChildren().add(analyzeButton);

        HBox ptrTableToolbar = new com.agency.mtacontrol.ui.TableViewEnhancer<>(ptrMappingsTable).buildCompactToolbar();
        section.getChildren().addAll(sectionLabel, ptrTableToolbar, ptrMappingsTable, buttonBox);
        return section;
    }

    private VBox buildResetSection() {
        VBox section = new VBox(12);
        section.getStyleClass().addAll("bg-secondary", "form-section");

        Label optionsLabel = new Label("Reset Options");
        optionsLabel.getStyleClass().add("label-field");

        verifyPtrCheckBox = new CheckBox("Verify PTR Removal After Reset");
        verifyPtrCheckBox.setSelected(true);

        GridPane optionsGrid = new GridPane();
        optionsGrid.setHgap(12);
        optionsGrid.setVgap(8);

        Label attemptsLabel = new Label("Max Verification Attempts:");
        maxAttemptsSpinner = new Spinner<>(1, 10, 5);
        maxAttemptsSpinner.setPrefWidth(100);

        Label delayLabel = new Label("Delay Between Attempts (seconds):");
        delaySecondsSpinner = new Spinner<>(10, 120, 30);
        delaySecondsSpinner.setPrefWidth(100);

        optionsGrid.add(attemptsLabel, 0, 0);
        optionsGrid.add(maxAttemptsSpinner, 1, 0);
        optionsGrid.add(delayLabel, 0, 1);
        optionsGrid.add(delaySecondsSpinner, 1, 1);

        section.getChildren().addAll(optionsLabel, verifyPtrCheckBox, optionsGrid);
        return section;
    }

    private VBox buildGenerateSection() {
        VBox section = new VBox(12);
        section.getStyleClass().addAll("bg-secondary", "form-section");

        Label sectionLabel = new Label("PTR Generation Pattern");
        sectionLabel.getStyleClass().add("label-field");

        GridPane grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(8);

        Label patternLabel = new Label("Pattern:");
        patternField = new TextField();
        patternField.setPromptText("mail{n}.{domain}");
        patternField.setPrefWidth(300);

        Label domainLabel = new Label("Domain:");
        domainField = new TextField();
        domainField.setPromptText("example.com");
        domainField.setPrefWidth(300);

        Label startLabel = new Label("Start Index:");
        startIndexSpinner = new Spinner<>(1, 1000, 1);
        startIndexSpinner.setPrefWidth(100);

        grid.add(patternLabel, 0, 0);
        grid.add(patternField, 1, 0);
        grid.add(domainLabel, 0, 1);
        grid.add(domainField, 1, 1);
        grid.add(startLabel, 0, 2);
        grid.add(startIndexSpinner, 1, 2);

        Label hintLabel = new Label(
                "Patterns: {n} = sequential index, {ip} = IP with dashes, {domain} = base domain\n" +
                "Example: mail{n}.{domain} → mail1.example.com, mail2.example.com, ..."
        );
        hintLabel.setWrapText(true);
        hintLabel.getStyleClass().add("label-helper");

        generateButton = new Button("Generate PTR Hostnames");
        FontIcon genIcon = new FontIcon(FontAwesomeSolid.MAGIC);
        genIcon.setIconSize(12);
        generateButton.setGraphic(genIcon);

        section.getChildren().addAll(sectionLabel, grid, hintLabel, generateButton);
        return section;
    }

    private VBox buildValidateSection() {
        VBox section = new VBox(12);
        section.getStyleClass().addAll("bg-secondary", "form-section");

        Label sectionLabel = new Label("Expected PTR Mappings");
        sectionLabel.getStyleClass().add("label-field");

        Label hintLabel = new Label(
                "Load the current PTR configuration first, then execute validation to verify."
        );
        hintLabel.getStyleClass().add("label-helper");

        section.getChildren().addAll(sectionLabel, hintLabel);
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

        Button runnerButton = new Button("Run in Advanced View");
        runnerButton.setGraphic(new FontIcon(FontAwesomeSolid.ROCKET));
        runnerButton.getStyleClass().addAll("button", "button-secondary");
        runnerButton.setTooltip(new Tooltip(
                "Open the unified operation runner with plan preview, per-IP live status, and streaming logs. Supports SET and RESET."));
        runnerButton.setOnAction(e -> openInRunner());

        statusLabel = new Label();

        section.getChildren().addAll(executeButton, runnerButton, statusLabel);
        return section;
    }

    /**
     * Launches the SET or RESET PTR operation inside the new
     * {@link com.agency.mtacontrol.service.operation.view.OperationRunnerView}.
     * ANALYZE / GENERATE / VALIDATE / EXPORT remain on the legacy path —
     * those are read-only operations that don't benefit from the runner.
     */
    private void openInRunner() {
        OperationType opType = operationCombo.getValue();
        if (opType != OperationType.SET && opType != OperationType.RESET) {
            new Alert(Alert.AlertType.INFORMATION,
                    "Advanced runner is available for SET and RESET. "
                            + "ANALYZE / GENERATE / VALIDATE / EXPORT stay on the existing results view.")
                    .showAndWait();
            return;
        }

        com.agency.mtacontrol.service.operation.impl.PtrManagementOperation.Variant variant =
                opType == OperationType.SET
                        ? com.agency.mtacontrol.service.operation.impl.PtrManagementOperation.Variant.SET_PTR
                        : com.agency.mtacontrol.service.operation.impl.PtrManagementOperation.Variant.RESET_PTR;

        com.agency.mtacontrol.service.operation.impl.PtrManagementOperation.Input input =
                new com.agency.mtacontrol.service.operation.impl.PtrManagementOperation.Input();

        java.util.Map<String, String> labels = new java.util.HashMap<>();

        if (variant == com.agency.mtacontrol.service.operation.impl.PtrManagementOperation.Variant.SET_PTR) {
            if (ptrMappingsData.isEmpty()) {
                new Alert(Alert.AlertType.WARNING, "Please load or generate PTR mappings first.").showAndWait();
                return;
            }
            java.util.Map<String, String> mappings = new java.util.HashMap<>();
            for (PTRMappingRow row : ptrMappingsData) {
                if (row.getPtrRecord() != null && !row.getPtrRecord().trim().isEmpty()) {
                    mappings.put(row.getAllocationId(), row.getPtrRecord().trim());
                    labels.put(row.getAllocationId(),
                            row.getPublicIp() != null ? row.getPublicIp() : row.getAllocationId());
                }
            }
            if (mappings.isEmpty()) {
                new Alert(Alert.AlertType.WARNING, "No PTR records specified. Please fill in PTR values.").showAndWait();
                return;
            }
            input.ptrMappings = mappings;
        } else {
            List<String> allocationIds = parseIds(allocationIdsArea.getText());
            if (allocationIds.isEmpty()) {
                new Alert(Alert.AlertType.WARNING, "Please provide allocation IDs.").showAndWait();
                return;
            }
            input.allocationIds = allocationIds;
            for (String id : allocationIds) labels.put(id, id);
            input.verifyRemoval = verifyPtrCheckBox.isSelected();
            input.verificationAttempts = maxAttemptsSpinner.getValue();
            input.verificationDelaySeconds = delaySecondsSpinner.getValue();
        }

        input.labelsByAllocationId = labels;

        com.agency.mtacontrol.service.operation.impl.PtrManagementOperation op =
                new com.agency.mtacontrol.service.operation.impl.PtrManagementOperation(workflow, variant);
        com.agency.mtacontrol.service.operation.view.OperationLaunchSupport.launchAndExecute(executeButton, op, input);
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
        resultArea.setPrefRowCount(10);
        resultArea.setPrefWidth(500);
        resultArea.getStyleClass().add("mono");

        section.getChildren().addAll(label, resultArea);
        return section;
    }

    private void setupBindings() {
        // Show/hide sections based on operation type
        operationCombo.valueProperty().addListener((obs, oldVal, newVal) -> {
            boolean showSet = newVal == OperationType.SET;
            boolean showReset = newVal == OperationType.RESET;
            boolean showGenerate = newVal == OperationType.GENERATE;
            boolean showValidate = newVal == OperationType.VALIDATE;

            setSection.setVisible(showSet);
            setSection.setManaged(showSet);
            resetSection.setVisible(showReset);
            resetSection.setManaged(showReset);
            generateSection.setVisible(showGenerate);
            generateSection.setManaged(showGenerate);
            validateSection.setVisible(showValidate);
            validateSection.setManaged(showValidate);

            resultArea.clear();
        });

        // Analyze button action
        analyzeButton.setOnAction(e -> loadCurrentPtrRecords());

        // Generate button action
        generateButton.setOnAction(e -> generatePtrHostnames());

        // Execute button action
        executeButton.setOnAction(e -> executeOperation());
    }

    private void loadCurrentPtrRecords() {
        List<String> allocationIds = parseIds(allocationIdsArea.getText());
        if (allocationIds.isEmpty()) {
            showError("Please provide allocation IDs");
            return;
        }

        analyzeButton.setDisable(true);
        resultArea.setText("Loading current PTR records...");

        CompletableFuture.runAsync(() -> {
            PTRManagementWorkflow.PTRAnalysis analysis = workflow.analyzePtrRecords(allocationIds);

            Platform.runLater(() -> {
                ptrMappingsData.clear();

                for (var info : analysis.ptrInfos) {
                    ptrMappingsData.add(new PTRMappingRow(
                            info.allocationId,
                            info.publicIp,
                            info.ptrRecord
                    ));
                }

                resultArea.setText("Loaded " + ptrMappingsData.size() + " PTR record(s)");
                analyzeButton.setDisable(false);
            });
        });
    }

    private void generatePtrHostnames() {
        List<String> allocationIds = parseIds(allocationIdsArea.getText());
        if (allocationIds.isEmpty()) {
            showError("Please provide allocation IDs");
            return;
        }

        String pattern = patternField.getText().trim();
        String domain = domainField.getText().trim();

        if (pattern.isEmpty() || domain.isEmpty()) {
            showError("Please provide both pattern and domain");
            return;
        }

        generateButton.setDisable(true);
        resultArea.setText("Generating PTR hostnames...");

        CompletableFuture.runAsync(() -> {
            // Create IP mappings (allocationId -> allocationId for now)
            Map<String, String> ipMappings = allocationIds.stream()
                    .collect(Collectors.toMap(id -> id, id -> id));

            Map<String, String> generated = workflow.generatePtrHostnames(
                    ipMappings,
                    pattern,
                    domain,
                    startIndexSpinner.getValue()
            );

            Platform.runLater(() -> {
                ptrMappingsData.clear();

                for (Map.Entry<String, String> entry : generated.entrySet()) {
                    ptrMappingsData.add(new PTRMappingRow(
                            entry.getKey(),
                            "To be set",
                            entry.getValue()
                    ));
                }

                resultArea.setText("Generated " + generated.size() + " PTR hostname(s)");
                generateButton.setDisable(false);
            });
        });
    }

    /**
     * Dispatch the primary Execute button. SET and RESET route through the
     * unified operation runner (via {@link #openInRunner()}); the read-only
     * ANALYZE / VALIDATE / EXPORT flows stay on their inline helpers because
     * they populate the dialog's own result area rather than long-running
     * background work.
     */
    private void executeOperation() {
        OperationType operation = operationCombo.getValue();
        if (operation == OperationType.SET || operation == OperationType.RESET) {
            openInRunner();
            return;
        }

        executeButton.setDisable(true);
        progressBar.getParent().setVisible(true);
        progressBar.getParent().setManaged(true);
        statusLabel.setText("Executing...");
        com.agency.mtacontrol.ui.theme.StyleUtils.applyTextColor(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.TextColor.NEUTRAL_DARK);
        resultArea.clear();

        com.agency.mtacontrol.service.job.BackgroundJobManager.getInstance().submit(
                com.agency.mtacontrol.service.job.JobSpec.of(
                        "PTR " + operation.name() + " — " + ptrMappingsData.size() + " record(s)")
                    .category("dns")
                    .type(com.agency.mtacontrol.service.OperationManager.OperationType.OTHER)
                    .persistent(true)
                    .timeout(java.time.Duration.ofMinutes(15))
                    .work(ctx -> {
                        try {
                            ctx.setPhase(operation.name());
                            switch (operation) {
                                case ANALYZE:
                                    executeAnalyze();
                                    break;
                                case GENERATE:
                                    Platform.runLater(() -> {
                                        statusLabel.setText("ℹ Use Generate Button");
                                        com.agency.mtacontrol.ui.theme.StyleUtils.applyTextColor(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.TextColor.PRIMARY);
                                        resultArea.setText("Use the 'Generate PTR Hostnames' button above");
                                        executeButton.setDisable(false);
                                    });
                                    break;
                                case VALIDATE:
                                    executeValidate();
                                    break;
                                case EXPORT:
                                    executeExport();
                                    break;
                                default:
                                    // SET/RESET short-circuited above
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

    private void executeAnalyze() {
        List<String> allocationIds = parseIds(allocationIdsArea.getText());
        if (allocationIds.isEmpty()) {
            showError("Please provide allocation IDs");
            return;
        }

        PTRManagementWorkflow.PTRAnalysis analysis = workflow.analyzePtrRecords(allocationIds);

        Platform.runLater(() -> {
            statusLabel.setText("✓ Analysis Complete");
            com.agency.mtacontrol.ui.theme.StyleUtils.applyBoldStatus(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.BoldStatus.SUCCESS);

            StringBuilder sb = new StringBuilder();
            sb.append(analysis.getSummary()).append("\n\n");
            sb.append("PTR Records:\n");
            for (var info : analysis.ptrInfos) {
                sb.append(String.format("  %s → %s\n",
                        info.publicIp,
                        info.ptrRecord != null ? info.ptrRecord : "(No PTR)"));
            }

            resultArea.setText(sb.toString());
            executeButton.setDisable(false);
        });
    }


    private void executeValidate() {
        if (ptrMappingsData.isEmpty()) {
            showError("Please load PTR mappings first");
            return;
        }

        Map<String, String> expectedMappings = new HashMap<>();
        for (PTRMappingRow row : ptrMappingsData) {
            if (!row.getPtrRecord().isEmpty()) {
                expectedMappings.put(row.getAllocationId(), row.getPtrRecord());
            }
        }

        PTRManagementWorkflow.PTRValidationResult result = workflow.validatePtrRecords(
                expectedMappings,
                this::updateProgress
        );

        Platform.runLater(() -> {
            boolean allValid = (result.mismatchedCount == 0 && result.missingCount == 0 && result.errorCount == 0);
            if (allValid) {
                statusLabel.setText("✓ All Valid");
                com.agency.mtacontrol.ui.theme.StyleUtils.applyBoldStatus(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.BoldStatus.SUCCESS);
            } else {
                statusLabel.setText("⚠ Validation Issues");
                com.agency.mtacontrol.ui.theme.StyleUtils.applyBoldStatus(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.BoldStatus.WARNING);
            }

            StringBuilder sb = new StringBuilder();
            sb.append(result.getSummary()).append("\n\n");

            if (!result.mismatchedIps.isEmpty()) {
                sb.append("Mismatched IPs:\n");
                result.mismatchedIps.forEach((id, ptr) ->
                        sb.append(String.format("  %s → %s\n", id, ptr)));
            }

            if (!result.missingIps.isEmpty()) {
                sb.append("\nMissing IPs:\n");
                result.missingIps.forEach(id -> sb.append("  ").append(id).append("\n"));
            }

            resultArea.setText(sb.toString());
            executeButton.setDisable(false);
        });
    }

    private void executeExport() {
        List<String> allocationIds = parseIds(allocationIdsArea.getText());
        if (allocationIds.isEmpty()) {
            showError("Please provide allocation IDs");
            return;
        }

        Map<String, String> config = workflow.exportPtrConfiguration(allocationIds);

        Platform.runLater(() -> {
            statusLabel.setText("✓ Export Complete");
            com.agency.mtacontrol.ui.theme.StyleUtils.applyBoldStatus(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.BoldStatus.SUCCESS);

            StringBuilder sb = new StringBuilder();
            sb.append("Exported ").append(config.size()).append(" PTR record(s):\n\n");
            config.forEach((id, ptr) ->
                    sb.append(String.format("%s → %s\n", id, ptr)));

            resultArea.setText(sb.toString());
            executeButton.setDisable(false);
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
        Platform.runLater(() -> {
            statusLabel.setText("✗ Error");
            com.agency.mtacontrol.ui.theme.StyleUtils.applyBoldStatus(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.BoldStatus.DANGER);
            resultArea.setText("Error: " + message);
            executeButton.setDisable(false);
        });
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
