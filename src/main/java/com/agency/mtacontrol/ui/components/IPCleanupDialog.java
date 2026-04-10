package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.service.cloud.AWSClientFactory;
import com.agency.mtacontrol.workflow.IPCleanupWorkflow;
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
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

/**
 * IP Cleanup Dialog - UI for IPCleanupWorkflow.
 * Provides cleanup operations for unused and orphaned Elastic IPs.
 */
public class IPCleanupDialog extends Dialog<Void> {

    private final AWSClientFactory clientFactory;
    private final IPCleanupWorkflow workflow;

    // UI Components
    private ComboBox<CleanupType> cleanupTypeCombo;
    private TableView<OrphanedIPRow> orphanedIpsTable;
    private ObservableList<OrphanedIPRow> orphanedIpsData;
    private TextArea whitelistArea;
    private CheckBox resetPtrCheckBox;
    private CheckBox dryRunCheckBox;
    private TextField ptrPatternField;
    private VBox orphanedIpSection;
    private VBox ptrPatternSection;
    private Button scanButton;
    private Button cleanupButton;
    private ProgressBar progressBar;
    private Label progressLabel;
    private Label statusLabel;
    private TextArea resultArea;

    private enum CleanupType {
        ORPHANED("Orphaned IPs", "Remove unassociated (unused) Elastic IPs"),
        PTR_PATTERN("IPs by PTR Pattern", "Remove IPs with specific PTR records");

        private final String displayName;
        private final String description;

        CleanupType(String displayName, String description) {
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

    public static class OrphanedIPRow {
        private final String publicIp;
        private final String allocationId;
        private final String hasPtrRecord;
        private final String tags;

        public OrphanedIPRow(String publicIp, String allocationId, boolean hasPtrRecord, String tags) {
            this.publicIp = publicIp;
            this.allocationId = allocationId;
            this.hasPtrRecord = hasPtrRecord ? "Yes" : "No";
            this.tags = tags;
        }

        public String getPublicIp() {
            return publicIp;
        }

        public String getAllocationId() {
            return allocationId;
        }

        public String getHasPtrRecord() {
            return hasPtrRecord;
        }

        public String getTags() {
            return tags;
        }
    }

    public IPCleanupDialog(AWSClientFactory clientFactory) {
        this.clientFactory = clientFactory;
        this.workflow = new IPCleanupWorkflow(clientFactory);

        setTitle("IP Cleanup");
        initModality(Modality.APPLICATION_MODAL);
        setHeaderText("Remove Unused and Orphaned Elastic IPs");

        buildUI();
        setupBindings();
    }

    private void buildUI() {
        DialogPane dialogPane = getDialogPane();
        dialogPane.getButtonTypes().addAll(ButtonType.CLOSE);
        // [AGENT-FIX] Responsive sizing
        javafx.geometry.Rectangle2D screenBounds = javafx.stage.Screen.getPrimary().getVisualBounds();
        dialogPane.setPrefWidth(Math.min(screenBounds.getWidth() * 0.6, screenBounds.getWidth() - 100));
        dialogPane.setPrefHeight(Math.min(screenBounds.getHeight() * 0.8, screenBounds.getHeight() - 80));
        dialogPane.setMinWidth(800);
        dialogPane.setMinHeight(600);

        VBox content = new VBox(16);
        content.setPadding(new Insets(16));

        // Safety warning
        HBox warningBox = buildWarningBox();

        // Cleanup type selection
        VBox typeSection = buildCleanupTypeSection();

        // Orphaned IP section
        orphanedIpSection = buildOrphanedIpSection();

        // PTR pattern section
        ptrPatternSection = buildPtrPatternSection();
        ptrPatternSection.setVisible(false);
        ptrPatternSection.setManaged(false);

        // Options section
        VBox optionsSection = buildOptionsSection();

        // Action section
        HBox actionSection = buildActionSection();

        // Progress section
        VBox progressSection = buildProgressSection();

        // Result section
        VBox resultSection = buildResultSection();

        ScrollPane scrollPane = new ScrollPane(content);
        scrollPane.setFitToWidth(true);
        scrollPane.setPrefViewportHeight(650);

        content.getChildren().addAll(
                warningBox,
                new Separator(),
                typeSection,
                orphanedIpSection,
                ptrPatternSection,
                new Separator(),
                optionsSection,
                new Separator(),
                actionSection,
                progressSection,
                resultSection
        );

        dialogPane.setContent(scrollPane);
    }

    private HBox buildWarningBox() {
        HBox warning = new HBox(12);
        warning.setAlignment(Pos.CENTER_LEFT);
        warning.getStyleClass().add("alert-box-warning");

        FontIcon warnIcon = new FontIcon(FontAwesomeSolid.EXCLAMATION_TRIANGLE);
        warnIcon.setIconSize(24);
        warnIcon.setIconColor(Color.web(AppTheme.WARNING_DARK));

        VBox textBox = new VBox(4);
        Label titleLabel = new Label("Cleanup Warning");
        titleLabel.getStyleClass().add("label-field");

        Label descLabel = new Label(
                "IP cleanup operations are destructive and irreversible. " +
                "Use dry-run mode to preview changes. Always verify your whitelist before executing."
        );
        descLabel.setWrapText(true);
        descLabel.getStyleClass().add("label-body");

        textBox.getChildren().addAll(titleLabel, descLabel);
        HBox.setHgrow(textBox, Priority.ALWAYS);

        warning.getChildren().addAll(warnIcon, textBox);
        return warning;
    }

    private VBox buildCleanupTypeSection() {
        VBox section = new VBox(8);

        Label label = new Label("Cleanup Type");
        label.getStyleClass().add("label-section-header");

        cleanupTypeCombo = new ComboBox<>();
        cleanupTypeCombo.getItems().addAll(CleanupType.values());
        cleanupTypeCombo.setValue(CleanupType.ORPHANED);
        cleanupTypeCombo.setPrefWidth(500);

        // Custom cell factory
        cleanupTypeCombo.setCellFactory(lv -> new ListCell<>() {
            @Override
            protected void updateItem(CleanupType item, boolean empty) {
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

        cleanupTypeCombo.setButtonCell(new ListCell<>() {
            @Override
            protected void updateItem(CleanupType item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                } else {
                    setText(item.getDisplayName());
                }
            }
        });

        section.getChildren().addAll(label, cleanupTypeCombo);
        return section;
    }

    private VBox buildOrphanedIpSection() {
        VBox section = new VBox(12);

        HBox headerBox = new HBox(12);
        headerBox.setAlignment(Pos.CENTER_LEFT);

        Label label = new Label("Orphaned Elastic IPs");
        label.getStyleClass().add("label-field");

        scanButton = new Button("Scan for Orphaned IPs");
        FontIcon scanIcon = new FontIcon(FontAwesomeSolid.SEARCH);
        scanIcon.setIconSize(12);
        scanButton.setGraphic(scanIcon);

        headerBox.getChildren().addAll(label, scanButton);

        // Table
        orphanedIpsTable = new TableView<>();
        orphanedIpsData = FXCollections.observableArrayList();
        orphanedIpsTable.setItems(orphanedIpsData);
        orphanedIpsTable.setPrefHeight(200);

        TableColumn<OrphanedIPRow, String> ipCol = new TableColumn<>("Public IP");
        ipCol.setCellValueFactory(new PropertyValueFactory<>("publicIp"));
        ipCol.setPrefWidth(150);

        TableColumn<OrphanedIPRow, String> allocCol = new TableColumn<>("Allocation ID");
        allocCol.setCellValueFactory(new PropertyValueFactory<>("allocationId"));
        allocCol.setPrefWidth(200);

        TableColumn<OrphanedIPRow, String> ptrCol = new TableColumn<>("Has PTR");
        ptrCol.setCellValueFactory(new PropertyValueFactory<>("hasPtrRecord"));
        ptrCol.setPrefWidth(80);

        TableColumn<OrphanedIPRow, String> tagsCol = new TableColumn<>("Tags");
        tagsCol.setCellValueFactory(new PropertyValueFactory<>("tags"));
        tagsCol.setPrefWidth(300);

        orphanedIpsTable.getColumns().addAll(ipCol, allocCol, ptrCol, tagsCol);
        orphanedIpsTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);

        HBox orphanTableToolbar = new com.agency.mtacontrol.ui.TableViewEnhancer<>(orphanedIpsTable).buildCompactToolbar();
        section.getChildren().addAll(headerBox, orphanTableToolbar, orphanedIpsTable);
        return section;
    }

    private VBox buildPtrPatternSection() {
        VBox section = new VBox(8);

        Label label = new Label("PTR Pattern (supports wildcards)");
        label.getStyleClass().add("label-field");

        ptrPatternField = new TextField();
        ptrPatternField.setPromptText("*.olddomain.com");
        ptrPatternField.setPrefWidth(500);

        Label hintLabel = new Label("Examples: *.example.com, mail*.domain.com");
        hintLabel.getStyleClass().add("label-helper");

        section.getChildren().addAll(label, ptrPatternField, hintLabel);
        return section;
    }

    private VBox buildOptionsSection() {
        VBox section = new VBox(12);
        section.getStyleClass().addAll("bg-secondary", "form-section");

        Label optionsLabel = new Label("Cleanup Options");
        optionsLabel.getStyleClass().add("label-field");

        // Whitelist
        Label whitelistLabel = new Label("Whitelist (IPs to protect, one per line)");
        whitelistLabel.getStyleClass().add("label-caption");

        whitelistArea = new TextArea();
        whitelistArea.setPromptText("1.2.3.4\n5.6.7.8\n...");
        whitelistArea.setPrefRowCount(3);
        whitelistArea.setPrefWidth(500);

        // Checkboxes
        resetPtrCheckBox = new CheckBox("Reset PTR Records Before Release");
        resetPtrCheckBox.setSelected(true);

        dryRunCheckBox = new CheckBox("Dry Run (Preview Only - No Changes Made)");
        dryRunCheckBox.setSelected(true);
        dryRunCheckBox.getStyleClass().add("label-field");

        section.getChildren().addAll(
                optionsLabel,
                whitelistLabel,
                whitelistArea,
                resetPtrCheckBox,
                dryRunCheckBox
        );
        return section;
    }

    private HBox buildActionSection() {
        HBox section = new HBox(12);
        section.setAlignment(Pos.CENTER_LEFT);

        cleanupButton = new Button("Execute Cleanup");
        cleanupButton.getStyleClass().addAll("button", "button-primary");

        FontIcon cleanupIcon = new FontIcon(FontAwesomeSolid.TRASH_ALT);
        cleanupIcon.setIconSize(14);
        cleanupIcon.setIconColor(Color.WHITE);
        cleanupButton.setGraphic(cleanupIcon);

        statusLabel = new Label();

        section.getChildren().addAll(cleanupButton, statusLabel);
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
        resultArea.setPrefRowCount(8);
        resultArea.setPrefWidth(500);
        resultArea.getStyleClass().add("mono");

        section.getChildren().addAll(label, resultArea);
        return section;
    }

    private void setupBindings() {
        // Show/hide sections based on cleanup type
        cleanupTypeCombo.valueProperty().addListener((obs, oldVal, newVal) -> {
            boolean isOrphaned = newVal == CleanupType.ORPHANED;

            orphanedIpSection.setVisible(isOrphaned);
            orphanedIpSection.setManaged(isOrphaned);
            ptrPatternSection.setVisible(!isOrphaned);
            ptrPatternSection.setManaged(!isOrphaned);

            resultArea.clear();
            orphanedIpsData.clear();
        });

        // Scan button action
        scanButton.setOnAction(e -> scanOrphanedIps());

        // Cleanup button action
        cleanupButton.setOnAction(e -> executeCleanup());
    }

    private void scanOrphanedIps() {
        scanButton.setDisable(true);
        statusLabel.setText("Scanning...");
        com.agency.mtacontrol.ui.theme.StyleUtils.applyTextColor(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.TextColor.NEUTRAL_DARK);
        orphanedIpsData.clear();
        resultArea.clear();

        CompletableFuture.supplyAsync(() -> workflow.analyzeOrphanedIps())
                .thenAccept(analysis -> Platform.runLater(() -> {
                    if (analysis.error != null) {
                        statusLabel.setText("✗ Scan Failed");
                        com.agency.mtacontrol.ui.theme.StyleUtils.applyBoldStatus(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.BoldStatus.DANGER);
                        resultArea.setText("Error: " + analysis.error);
                    } else {
                        statusLabel.setText("✓ Scan Complete");
                        com.agency.mtacontrol.ui.theme.StyleUtils.applyBoldStatus(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.BoldStatus.SUCCESS);
                        resultArea.setText(analysis.getSummary());

                        // Populate table
                        for (IPCleanupWorkflow.OrphanedIpInfo ipInfo : analysis.orphanedIps) {
                            String tags = ipInfo.tags.isEmpty() ? "None" :
                                    ipInfo.tags.entrySet().stream()
                                            .map(e -> e.getKey() + "=" + e.getValue())
                                            .collect(Collectors.joining(", "));

                            orphanedIpsData.add(new OrphanedIPRow(
                                    ipInfo.publicIp,
                                    ipInfo.allocationId,
                                    ipInfo.hasPtrRecord,
                                    tags
                            ));
                        }
                    }

                    scanButton.setDisable(false);
                }));
    }

    private void executeCleanup() {
        CleanupType type = cleanupTypeCombo.getValue();
        cleanupButton.setDisable(true);
        progressBar.getParent().setVisible(true);
        progressBar.getParent().setManaged(true);
        statusLabel.setText("Executing...");
        com.agency.mtacontrol.ui.theme.StyleUtils.applyTextColor(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.TextColor.NEUTRAL_DARK);
        resultArea.clear();

        // Run through BackgroundJobManager so the operation appears in the
        // Operation Center + task tray, survives dialog close, and is
        // persisted for crash recovery.
        com.agency.mtacontrol.service.job.BackgroundJobManager.getInstance().submit(
                com.agency.mtacontrol.service.job.JobSpec.of(
                        "IP Cleanup — " + (type == CleanupType.ORPHANED ? "Orphaned IPs" : "PTR Pattern"))
                    .category("aws")
                    .type(com.agency.mtacontrol.service.OperationManager.OperationType.OTHER)
                    .persistent(true)
                    .timeout(java.time.Duration.ofMinutes(20))
                    .work(ctx -> {
                        try {
                            ctx.setPhase("Running cleanup");
                            if (type == CleanupType.ORPHANED) {
                                executeOrphanedCleanup();
                            } else {
                                executePtrPatternCleanup();
                            }
                            return com.agency.mtacontrol.service.job.JobResult.success("Cleanup complete");
                        } catch (Exception ex) {
                            Platform.runLater(() -> {
                                statusLabel.setText("✗ Error");
                                com.agency.mtacontrol.ui.theme.StyleUtils.applyBoldStatus(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.BoldStatus.DANGER);
                                resultArea.setText("Error: " + ex.getMessage());
                                cleanupButton.setDisable(false);
                            });
                            return com.agency.mtacontrol.service.job.JobResult.failure(ex.getMessage(), ex);
                        }
                    })
        );
    }

    private void executeOrphanedCleanup() {
        Set<String> whitelist = parseWhitelist(whitelistArea.getText());

        IPCleanupWorkflow.CleanupResult result = workflow.cleanupOrphanedIps(
                whitelist,
                resetPtrCheckBox.isSelected(),
                dryRunCheckBox.isSelected(),
                this::updateProgress
        );

        Platform.runLater(() -> {
            if (result.dryRun) {
                statusLabel.setText("ℹ Dry Run Complete");
                statusLabel.getStyleClass().addAll("text-primary-color","text-bold");

                StringBuilder sb = new StringBuilder();
                sb.append(result.getSummary()).append("\n\n");
                sb.append("IPs that would be cleaned up:\n");
                for (IPCleanupWorkflow.OrphanedIpInfo ipInfo : result.ipsToClean) {
                    sb.append("  - ").append(ipInfo.publicIp)
                      .append(" (").append(ipInfo.allocationId).append(")\n");
                }
                resultArea.setText(sb.toString());

            } else if (result.success) {
                statusLabel.setText("✓ Success");
                com.agency.mtacontrol.ui.theme.StyleUtils.applyBoldStatus(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.BoldStatus.SUCCESS);
                resultArea.setText(result.getSummary() + "\n\n" + result.message);

                // Refresh table
                scanOrphanedIps();

            } else {
                statusLabel.setText("✗ Failed");
                com.agency.mtacontrol.ui.theme.StyleUtils.applyBoldStatus(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.BoldStatus.DANGER);
                resultArea.setText(result.getSummary() + "\n\n" +
                        (result.error != null ? result.error : result.message));
            }

            cleanupButton.setDisable(false);
        });
    }

    private void executePtrPatternCleanup() {
        String pattern = ptrPatternField.getText().trim();
        if (pattern.isEmpty()) {
            showError("Please provide a PTR pattern");
            return;
        }

        IPCleanupWorkflow.CleanupResult result = workflow.cleanupByPtrPattern(
                pattern,
                dryRunCheckBox.isSelected(),
                this::updateProgress
        );

        Platform.runLater(() -> {
            if (result.dryRun) {
                statusLabel.setText("ℹ Dry Run Complete");
                statusLabel.getStyleClass().addAll("text-primary-color","text-bold");
            } else if (result.success) {
                statusLabel.setText("✓ Success");
                com.agency.mtacontrol.ui.theme.StyleUtils.applyBoldStatus(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.BoldStatus.SUCCESS);
            } else {
                statusLabel.setText("✗ Failed");
                com.agency.mtacontrol.ui.theme.StyleUtils.applyBoldStatus(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.BoldStatus.DANGER);
            }

            resultArea.setText(result.message + "\n\nDetails:\n" +
                    (result.details != null ? result.details : ""));
            cleanupButton.setDisable(false);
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
            cleanupButton.setDisable(false);
        });
    }

    private Set<String> parseWhitelist(String text) {
        if (text == null || text.trim().isEmpty()) {
            return Set.of();
        }

        return Arrays.stream(text.split("[,\\n\\r]+"))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toSet());
    }
}
