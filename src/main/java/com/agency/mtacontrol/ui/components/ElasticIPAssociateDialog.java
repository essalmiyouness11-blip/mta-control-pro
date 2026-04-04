package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.model.IpAllocation;
import com.agency.mtacontrol.model.Server;
import com.agency.mtacontrol.service.OperationManager;
import com.agency.mtacontrol.service.OperationManager.Operation;
import com.agency.mtacontrol.service.OperationManager.OperationType;
import com.agency.mtacontrol.service.OperationManager.OperationStatus;
import com.agency.mtacontrol.service.cloud.AWSClientFactory;
import com.agency.mtacontrol.service.cloud.ElasticIPService;
import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.stage.Modality;
import javafx.stage.Window;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.function.Supplier;

/**
 * Professional dialog for associating Elastic IPs to EC2 instances.
 * Clean, minimal design with dropdown selector and background operation support.
 */
public class ElasticIPAssociateDialog extends Dialog<Void> {
    private static final Logger log = LoggerFactory.getLogger(ElasticIPAssociateDialog.class);

    // Theme colors — delegated to AppTheme for consistency
    private static final String COLOR_PRIMARY = AppTheme.SUCCESS;
    private static final String COLOR_SUCCESS = AppTheme.SUCCESS;
    private static final String COLOR_DANGER = AppTheme.DANGER;
    private static final String COLOR_BG_DARK = AppTheme.bgPrimary();
    private static final String COLOR_BG_CARD = AppTheme.surface();
    private static final String COLOR_BORDER = AppTheme.border();
    private static final String COLOR_TEXT = AppTheme.textPrimary();
    private static final String COLOR_TEXT_MUTED = AppTheme.textSecondary();
    private static final String COLOR_ACCENT = AppTheme.PRIMARY_LIGHT;

    private final IpAllocation elasticIp;
    private final List<Server> availableInstances;
    private final Supplier<AWSClientFactory> clientFactorySupplier;
    private final Runnable onSuccess;

    // UI Components
    private ComboBox<Server> instanceComboBox;
    private VBox selectionContent;
    private VBox executionContent;
    private ProgressBar progressBar;
    private Label statusLabel;
    private Label detailsLabel;
    private Button associateBtn;
    private Button moveToBackgroundBtn;
    private Button closeBtn;

    // Execution state
    private Operation currentOperation;

    public ElasticIPAssociateDialog(Window owner, IpAllocation elasticIp, List<Server> instances,
                                    Supplier<AWSClientFactory> clientFactorySupplier, Runnable onSuccess) {
        this.elasticIp = elasticIp;
        this.availableInstances = instances;
        this.clientFactorySupplier = clientFactorySupplier;
        this.onSuccess = onSuccess;

        initOwner(owner);
        initModality(Modality.APPLICATION_MODAL);
        setTitle("Associate Elastic IP");
        setResizable(true);

        buildUI();
    }

    private void buildUI() {
        DialogPane dialogPane = getDialogPane();
        dialogPane.setMinWidth(480);
        dialogPane.setPrefWidth(480);
        dialogPane.setStyle("-fx-background-color: " + COLOR_BG_DARK + ";");

        VBox mainContent = new VBox(0);
        mainContent.setStyle("-fx-background-color: " + COLOR_BG_DARK + ";");

        // Clean header
        HBox header = buildHeader();

        // Selection content (shown initially)
        selectionContent = buildSelectionContent();

        // Execution content (hidden initially)
        executionContent = buildExecutionContent();
        executionContent.setVisible(false);
        executionContent.setManaged(false);

        mainContent.getChildren().addAll(header, selectionContent, executionContent);

        dialogPane.setContent(mainContent);
        dialogPane.getButtonTypes().add(ButtonType.CLOSE);

        setOnShowing(event -> {
            Button defaultCloseBtn = (Button) dialogPane.lookupButton(ButtonType.CLOSE);
            if (defaultCloseBtn != null) {
                defaultCloseBtn.setVisible(false);
                defaultCloseBtn.setManaged(false);
            }
        });
    }

    private HBox buildHeader() {
        HBox header = new HBox(14);
        header.setPadding(new Insets(20, 24, 20, 24));
        header.setAlignment(Pos.CENTER_LEFT);
        header.setStyle("-fx-background-color: " + AppTheme.bgSecondary() + "; -fx-border-color: " + AppTheme.border() + "; -fx-border-width: 0 0 1 0;");

        FontIcon headerIcon = new FontIcon(FontAwesomeSolid.LINK);
        headerIcon.setIconSize(22);
        headerIcon.setIconColor(Color.web(AppTheme.SUCCESS));

        VBox headerText = new VBox(3);
        Label titleLabel = new Label("Associate Elastic IP");
        titleLabel.setStyle("-fx-font-size: 15px; -fx-font-weight: 600; -fx-text-fill: " + AppTheme.textPrimary() + ";");
        Label subtitleLabel = new Label("Link IP to an EC2 instance");
        subtitleLabel.setStyle("-fx-font-size: 12px; -fx-text-fill: " + AppTheme.textSecondary() + ";");
        headerText.getChildren().addAll(titleLabel, subtitleLabel);

        header.getChildren().addAll(headerIcon, headerText);
        return header;
    }

    private VBox buildSelectionContent() {
        VBox content = new VBox(0);

        // IP Info Card
        VBox ipCard = new VBox(14);
        ipCard.setPadding(new Insets(20, 24, 20, 24));
        ipCard.setStyle("-fx-background-color: " + COLOR_BG_CARD + ";");

        // IP Address display
        VBox ipInfo = new VBox(2);
        Label ipLabel = new Label("Elastic IP");
        ipLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: " + COLOR_TEXT_MUTED + "; -fx-font-weight: bold;");
        Label ipValue = new Label(elasticIp.getPublicIp());
        ipValue.setStyle("-fx-font-size: 18px; -fx-font-weight: bold; -fx-text-fill: " + COLOR_ACCENT + "; -fx-font-family: 'JetBrains Mono', monospace;");
        ipInfo.getChildren().addAll(ipLabel, ipValue);

        // Allocation ID
        Label allocLabel = new Label("Allocation: " + (elasticIp.getAllocationId() != null ? elasticIp.getAllocationId() : "N/A"));
        allocLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: " + COLOR_TEXT_MUTED + "; -fx-font-family: 'JetBrains Mono', monospace;");

        ipCard.getChildren().addAll(ipInfo, allocLabel);

        // Instance Selection Section
        VBox selectionSection = new VBox(12);
        selectionSection.setPadding(new Insets(20, 24, 20, 24));
        selectionSection.setStyle("-fx-background-color: " + COLOR_BG_DARK + "; -fx-border-color: " + COLOR_BORDER + "; -fx-border-width: 1 0 0 0;");

        Label sectionLabel = new Label("Target Instance");
        sectionLabel.setStyle("-fx-font-size: 12px; -fx-font-weight: bold; -fx-text-fill: " + COLOR_TEXT + ";");

        // Instance dropdown (searchable)
        javafx.collections.ObservableList<Server> instanceItems = javafx.collections.FXCollections.observableArrayList(availableInstances);
        instanceComboBox = new ComboBox<>();
        instanceComboBox.setMaxWidth(Double.MAX_VALUE);
        instanceComboBox.setPromptText("Select an instance...");
        instanceComboBox.setEditable(true);
        instanceComboBox.setStyle(
                "-fx-background-color: " + AppTheme.bgSecondary() + "; " +
                "-fx-border-color: " + COLOR_BORDER + "; " +
                "-fx-border-radius: 4; " +
                "-fx-background-radius: 4;"
        );

        // Add filtering
        javafx.collections.transformation.FilteredList<Server> filteredInstances =
            new javafx.collections.transformation.FilteredList<>(instanceItems, p -> true);
        instanceComboBox.setItems(filteredInstances);

        instanceComboBox.getEditor().textProperty().addListener((obs, oldVal, newVal) -> {
            final Object selected = instanceComboBox.getSelectionModel().getSelectedItem();
            Platform.runLater(() -> {
                if (selected == null || !selected.toString().equals(newVal)) {
                    filteredInstances.setPredicate(item -> {
                        if (newVal == null || newVal.isEmpty()) return true;
                        return item.toString().toLowerCase().contains(newVal.toLowerCase());
                    });
                }
            });
        });

        // Custom cell factory for dropdown items
        instanceComboBox.setCellFactory(lv -> new ListCell<>() {
            @Override
            protected void updateItem(Server server, boolean empty) {
                super.updateItem(server, empty);
                if (empty || server == null) {
                    setGraphic(null);
                    setText(null);
                } else {
                    VBox cellContent = new VBox(2);
                    cellContent.setPadding(new Insets(6, 10, 6, 10));

                    String name = server.getLabel() != null ? server.getLabel() : "Unnamed";
                    Label nameLabel = new Label(name);
                    nameLabel.setStyle("-fx-font-size: 13px; -fx-font-weight: bold; -fx-text-fill: " + COLOR_TEXT + ";");

                    HBox detailsRow = new HBox(8);
                    detailsRow.setAlignment(Pos.CENTER_LEFT);

                    Label idLabel = new Label(server.getId());
                    idLabel.setStyle("-fx-font-size: 10px; -fx-text-fill: " + COLOR_TEXT_MUTED + "; -fx-font-family: 'JetBrains Mono', monospace;");

                    String ip = server.getPrimaryPublicIp() != null ? server.getPrimaryPublicIp() : "No IP";
                    Label ipInfoLabel = new Label("\u2022 " + ip);
                    ipInfoLabel.setStyle("-fx-font-size: 10px; -fx-text-fill: " + COLOR_ACCENT + ";");

                    detailsRow.getChildren().addAll(idLabel, ipInfoLabel);
                    cellContent.getChildren().addAll(nameLabel, detailsRow);

                    setGraphic(cellContent);
                    setText(null);

                    setStyle("-fx-background-color: transparent;");
                    setOnMouseEntered(e -> setStyle("-fx-background-color: " + AppTheme.SUCCESS_BG + ";"));
                    setOnMouseExited(e -> setStyle("-fx-background-color: transparent;"));
                }
            }
        });

        // Button cell (selected value display)
        instanceComboBox.setButtonCell(new ListCell<>() {
            @Override
            protected void updateItem(Server server, boolean empty) {
                super.updateItem(server, empty);
                if (empty || server == null) {
                    setText("Select an instance...");
                    setStyle("-fx-text-fill: " + COLOR_TEXT_MUTED + "; -fx-font-size: 13px;");
                } else {
                    String name = server.getLabel() != null ? server.getLabel() : "Unnamed";
                    setText(name + "  \u2022  " + server.getId());
                    setStyle("-fx-text-fill: " + COLOR_TEXT + "; -fx-font-size: 13px;");
                }
            }
        });

        // Instance count hint
        Label countHint = new Label(availableInstances.size() + " running instance" + (availableInstances.size() != 1 ? "s" : "") + " available");
        countHint.setStyle("-fx-font-size: 11px; -fx-text-fill: " + COLOR_TEXT_MUTED + ";");

        selectionSection.getChildren().addAll(sectionLabel, instanceComboBox, countHint);

        // Warning note - minimal
        HBox warningBox = new HBox(12);
        warningBox.setPadding(new Insets(14, 24, 14, 24));
        warningBox.setAlignment(Pos.CENTER_LEFT);
        warningBox.setStyle("-fx-background-color: " + AppTheme.WARNING_BG + "; -fx-border-color: " + COLOR_BORDER + "; -fx-border-width: 1 0 0 0;");

        FontIcon warnIcon = new FontIcon(FontAwesomeSolid.EXCLAMATION_CIRCLE);
        warnIcon.setIconSize(14);
        warnIcon.setIconColor(Color.web(AppTheme.WARNING_DARK));

        Label warnLabel = new Label("Existing Elastic IP on instance will be replaced");
        warnLabel.setStyle("-fx-font-size: 12px; -fx-text-fill: " + AppTheme.WARNING_DARK + ";");

        warningBox.getChildren().addAll(warnIcon, warnLabel);

        // Action row
        HBox actionRow = buildActionRow();

        content.getChildren().addAll(ipCard, selectionSection, warningBox, actionRow);
        return content;
    }

    private HBox buildActionRow() {
        HBox actionRow = new HBox(10);
        actionRow.setPadding(new Insets(16, 24, 16, 24));
        actionRow.setAlignment(Pos.CENTER_RIGHT);
        actionRow.setStyle("-fx-background-color: " + COLOR_BG_CARD + "; -fx-border-color: " + COLOR_BORDER + "; -fx-border-width: 1 0 0 0;");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button cancelBtn = new Button("Cancel");
        cancelBtn.setStyle("-fx-background-color: transparent; -fx-text-fill: " + COLOR_TEXT_MUTED + "; " +
                "-fx-padding: 8 18; -fx-background-radius: 4; -fx-cursor: hand; " +
                "-fx-border-color: " + COLOR_BORDER + "; -fx-border-radius: 4;");
        cancelBtn.setOnAction(e -> close());

        associateBtn = new Button("Associate");
        FontIcon linkIcon = new FontIcon(FontAwesomeSolid.LINK);
        linkIcon.setIconSize(11);
        linkIcon.setIconColor(Color.WHITE);
        associateBtn.setGraphic(linkIcon);
        associateBtn.setStyle("-fx-background-color: " + COLOR_PRIMARY + "; -fx-text-fill: white; " +
                "-fx-padding: 8 18; -fx-background-radius: 4; -fx-font-weight: bold; -fx-cursor: hand;");
        associateBtn.setDisable(true);
        associateBtn.setOnAction(e -> startExecution());

        // Enable button when instance selected
        instanceComboBox.valueProperty().addListener((obs, oldVal, newVal) -> {
            associateBtn.setDisable(newVal == null);
        });

        actionRow.getChildren().addAll(spacer, cancelBtn, associateBtn);
        return actionRow;
    }

    private VBox buildExecutionContent() {
        VBox content = new VBox(0);
        VBox.setVgrow(content, Priority.ALWAYS);

        // Progress section
        VBox progressSection = new VBox(20);
        progressSection.setPadding(new Insets(50, 24, 50, 24));
        progressSection.setAlignment(Pos.CENTER);
        progressSection.setStyle("-fx-background-color: " + COLOR_BG_CARD + ";");
        VBox.setVgrow(progressSection, Priority.ALWAYS);

        // Status icon
        FontIcon spinnerIcon = new FontIcon(FontAwesomeSolid.CIRCLE_NOTCH);
        spinnerIcon.setIconSize(36);
        spinnerIcon.setIconColor(Color.web(COLOR_PRIMARY));

        // Status label
        statusLabel = new Label("Associating...");
        statusLabel.setStyle("-fx-font-size: 15px; -fx-font-weight: bold; -fx-text-fill: " + COLOR_TEXT + ";");

        // Progress bar
        progressBar = new ProgressBar(0);
        progressBar.setPrefWidth(320);
        progressBar.setPrefHeight(6);
        progressBar.setStyle("-fx-accent: " + COLOR_PRIMARY + ";");

        // Details label
        detailsLabel = new Label("");
        detailsLabel.setStyle("-fx-font-size: 12px; -fx-text-fill: " + COLOR_TEXT_MUTED + "; -fx-font-family: 'JetBrains Mono', monospace;");

        progressSection.getChildren().addAll(spinnerIcon, statusLabel, progressBar, detailsLabel);

        // Execution action row
        HBox actionRow = new HBox(10);
        actionRow.setPadding(new Insets(16, 24, 16, 24));
        actionRow.setAlignment(Pos.CENTER_RIGHT);
        actionRow.setStyle("-fx-background-color: " + COLOR_BG_CARD + "; -fx-border-color: " + COLOR_BORDER + "; -fx-border-width: 1 0 0 0;");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        moveToBackgroundBtn = new Button("Move to Background");
        FontIcon bgIcon = new FontIcon(FontAwesomeSolid.WINDOW_MINIMIZE);
        bgIcon.setIconSize(11);
        bgIcon.setIconColor(Color.WHITE);
        moveToBackgroundBtn.setGraphic(bgIcon);
        moveToBackgroundBtn.setStyle("-fx-background-color: " + AppTheme.NEUTRAL_DARK + "; -fx-text-fill: white; " +
                "-fx-padding: 8 16; -fx-background-radius: 4; -fx-cursor: hand;");
        moveToBackgroundBtn.setOnAction(e -> moveToBackground());

        closeBtn = new Button("Done");
        closeBtn.setStyle("-fx-background-color: " + COLOR_SUCCESS + "; -fx-text-fill: white; " +
                "-fx-padding: 8 18; -fx-background-radius: 4; -fx-font-weight: bold; -fx-cursor: hand;");
        closeBtn.setOnAction(e -> close());
        closeBtn.setVisible(false);
        closeBtn.setManaged(false);

        actionRow.getChildren().addAll(spacer, moveToBackgroundBtn, closeBtn);

        content.getChildren().addAll(progressSection, actionRow);
        return content;
    }

    private void startExecution() {
        Server selectedInstance = instanceComboBox.getValue();
        if (selectedInstance == null) return;

        String instanceId = selectedInstance.getId();
        String instanceName = selectedInstance.getLabel() != null ? selectedInstance.getLabel() : instanceId;

        boolean confirmed = DialogUtils.showConfirmation(
                "Confirm Association",
                "Associate Elastic IP?",
                "This will associate " + elasticIp.getPublicIp() + " to " + instanceName +
                        ". Any existing Elastic IP on the instance may be replaced.");
        if (!confirmed) return;

        // Switch to execution view
        selectionContent.setVisible(false);
        selectionContent.setManaged(false);
        executionContent.setVisible(true);
        executionContent.setManaged(true);

        detailsLabel.setText(elasticIp.getPublicIp() + " \u2192 " + instanceName);

        // Create operation for tracking
        currentOperation = new Operation(
                "Associate: " + elasticIp.getPublicIp() + " \u2192 " + instanceName,
                OperationType.IP_ASSOCIATION
        );
        currentOperation.setStatus(OperationStatus.RUNNING);
        currentOperation.setMessage("Starting association...");
        currentOperation.setProgress(0);
        OperationManager.getInstance().addOperation(currentOperation);

        // Execute in background thread
        Thread thread = new Thread(() -> {
            try {
                currentOperation.logInfo("Associating " + elasticIp.getPublicIp() + " with " + instanceName);
                updateProgress(30, "Connecting to AWS...");

                AWSClientFactory factory = clientFactorySupplier.get();
                ElasticIPService service = new ElasticIPService(factory);

                updateProgress(60, "Sending request...");

                ElasticIPService.AssociationResult result = com.agency.mtacontrol.service.resilience.ResilientOperationController.withNetworkCheck(() -> service.associateAddress(
                        elasticIp.getAllocationId(), instanceId));

                updateProgress(100, null);
                currentOperation.setEndTime(java.time.LocalDateTime.now());

                if (result.isSuccess()) {
                    currentOperation.setStatus(OperationStatus.COMPLETED);
                    currentOperation.setMessage("Associated successfully");
                    currentOperation.logSuccess("Association completed");
                    Platform.runLater(() -> {
                        onExecutionComplete(true, "Associated successfully");
                        ToastNotification.success("Associated " + elasticIp.getPublicIp() + " with " + instanceName);
                        if (onSuccess != null) onSuccess.run();
                    });
                } else {
                    currentOperation.setStatus(OperationStatus.FAILED);
                    currentOperation.setMessage(result.getMessage());
                    currentOperation.logError("Failed: " + result.getMessage());
                    currentOperation.addError(result.getMessage());
                    Platform.runLater(() -> {
                        onExecutionComplete(false, result.getMessage());
                        ToastNotification.error("Association failed");
                    });
                }
            } catch (Exception e) {
                log.error("Association failed", e);
                updateProgress(100, null);
                currentOperation.setEndTime(java.time.LocalDateTime.now());
                currentOperation.setStatus(OperationStatus.FAILED);
                String friendlyMsg = com.agency.mtacontrol.service.ErrorSuggestionEngine.friendly(e);
                currentOperation.setMessage("Error: " + friendlyMsg);
                currentOperation.logError("Exception: " + e.getMessage());
                currentOperation.addError(friendlyMsg);
                Platform.runLater(() -> {
                    onExecutionComplete(false, friendlyMsg);
                    ToastNotification.error("Association failed");
                });
            }
        });
        thread.setDaemon(true);
        thread.setName("associate-ip-" + elasticIp.getPublicIp());
        thread.start();
    }

    private void updateProgress(int percent, String message) {
        Platform.runLater(() -> {
            progressBar.setProgress(percent / 100.0);
            if (message != null) {
                statusLabel.setText(message);
            }
            if (currentOperation != null) {
                currentOperation.setProgress(percent);
                if (message != null) {
                    currentOperation.setMessage(message);
                }
            }
        });
    }

    private void onExecutionComplete(boolean success, String message) {
        statusLabel.setText(success ? "Associated Successfully" : "Association Failed");
        statusLabel.setStyle("-fx-font-size: 15px; -fx-font-weight: bold; -fx-text-fill: " +
                (success ? COLOR_SUCCESS : COLOR_DANGER) + ";");

        if (!success) {
            detailsLabel.setText(message);
        }

        moveToBackgroundBtn.setVisible(false);
        moveToBackgroundBtn.setManaged(false);
        closeBtn.setVisible(true);
        closeBtn.setManaged(true);

        if (!success) {
            closeBtn.setStyle("-fx-background-color: " + COLOR_DANGER + "; -fx-text-fill: white; " +
                    "-fx-padding: 8 18; -fx-background-radius: 4; -fx-font-weight: bold; -fx-cursor: hand;");
            closeBtn.setText("Close");
        }
    }

    private void moveToBackground() {
        if (currentOperation != null) {
            currentOperation.setMessage("Running in background...");
            ToastNotification.info("Moved to background", 3000);
        }
        OperationCenterPanel.expandPanel();
        close();
    }
}
