package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.model.IpAllocation;
import com.agency.mtacontrol.service.OperationManager;
import com.agency.mtacontrol.service.OperationManager.Operation;
import com.agency.mtacontrol.service.OperationManager.OperationType;
import com.agency.mtacontrol.service.OperationManager.OperationStatus;
import com.agency.mtacontrol.service.cloud.AWSClientFactory;
import com.agency.mtacontrol.service.cloud.ElasticIPService;
import com.agency.mtacontrol.ui.theme.AppTheme;
import com.agency.mtacontrol.service.cloud.common.OperationResult;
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

import java.util.function.Supplier;
import com.agency.mtacontrol.service.ThreadPoolManager;

/**
 * Professional dialog for disassociating Elastic IPs from EC2 instances.
 * Clean, minimal design with dark theme and background operation support.
 */
public class ElasticIPDisassociateDialog extends Dialog<Void> {
    private static final Logger log = LoggerFactory.getLogger(ElasticIPDisassociateDialog.class);

    // Theme colors — delegated to AppTheme for consistency
    private static final String COLOR_WARNING = AppTheme.WARNING;
    private static final String COLOR_SUCCESS = AppTheme.SUCCESS;
    private static final String COLOR_DANGER = AppTheme.DANGER;
    private static final String COLOR_BG_DARK = AppTheme.bgPrimary();
    private static final String COLOR_BG_CARD = AppTheme.surface();
    private static final String COLOR_BORDER = AppTheme.border();
    private static final String COLOR_TEXT = AppTheme.textPrimary();
    private static final String COLOR_TEXT_MUTED = AppTheme.textSecondary();
    private static final String COLOR_ACCENT = AppTheme.PRIMARY_LIGHT;

    private final IpAllocation elasticIp;
    private final Supplier<AWSClientFactory> clientFactorySupplier;
    private final Runnable onSuccess;

    // UI components
    private VBox confirmContent;
    private VBox executionContent;
    private ProgressBar progressBar;
    private Label statusLabel;
    private Label detailsLabel;
    private Button disassociateBtn;
    private Button moveToBackgroundBtn;
    private Button closeBtn;

    // Execution state
    private Operation currentOperation;

    public ElasticIPDisassociateDialog(Window owner, IpAllocation elasticIp,
                                       Supplier<AWSClientFactory> clientFactorySupplier, Runnable onSuccess) {
        this.elasticIp = elasticIp;
        this.clientFactorySupplier = clientFactorySupplier;
        this.onSuccess = onSuccess;

        initOwner(owner);
        initModality(Modality.APPLICATION_MODAL);
        setTitle("Disassociate Elastic IP");
        setResizable(false);

        buildUI();
    }

    private void buildUI() {
        DialogPane dialogPane = getDialogPane();
        dialogPane.setPrefWidth(480);
        dialogPane.setStyle("-fx-background-color: " + COLOR_BG_DARK + ";");

        VBox mainContent = new VBox(0);
        mainContent.setStyle("-fx-background-color: " + COLOR_BG_DARK + ";");

        // Clean header
        HBox header = buildHeader();

        // Confirm content (shown initially)
        confirmContent = buildConfirmContent();

        // Execution content (hidden initially)
        executionContent = buildExecutionContent();
        executionContent.setVisible(false);
        executionContent.setManaged(false);

        mainContent.getChildren().addAll(header, confirmContent, executionContent);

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

        FontIcon headerIcon = new FontIcon(FontAwesomeSolid.UNLINK);
        headerIcon.setIconSize(22);
        headerIcon.setIconColor(Color.web(AppTheme.WARNING));

        VBox headerText = new VBox(3);
        Label titleLabel = new Label("Disassociate Elastic IP");
        titleLabel.setStyle("-fx-font-size: 15px; -fx-font-weight: 600; -fx-text-fill: " + AppTheme.textPrimary() + ";");
        Label subtitleLabel = new Label("Remove IP from instance");
        subtitleLabel.setStyle("-fx-font-size: 12px; -fx-text-fill: " + AppTheme.textSecondary() + ";");
        headerText.getChildren().addAll(titleLabel, subtitleLabel);

        header.getChildren().addAll(headerIcon, headerText);
        return header;
    }

    private VBox buildConfirmContent() {
        VBox content = new VBox(0);

        // Details card
        VBox detailsCard = new VBox(14);
        detailsCard.setPadding(new Insets(20, 24, 20, 24));
        detailsCard.setStyle("-fx-background-color: " + COLOR_BG_CARD + ";");

        // IP row with prominent styling
        HBox ipRow = new HBox(0);
        ipRow.setAlignment(Pos.CENTER_LEFT);

        VBox ipInfo = new VBox(2);
        Label ipLabel = new Label("Elastic IP");
        ipLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: " + COLOR_TEXT_MUTED + "; -fx-font-weight: bold;");
        Label ipValue = new Label(elasticIp.getPublicIp());
        ipValue.setStyle("-fx-font-size: 18px; -fx-font-weight: bold; -fx-text-fill: " + COLOR_ACCENT + "; -fx-font-family: 'JetBrains Mono', monospace;");
        ipInfo.getChildren().addAll(ipLabel, ipValue);

        ipRow.getChildren().add(ipInfo);

        // Separator
        Separator sep = new Separator();
        sep.setStyle("-fx-background-color: " + COLOR_BORDER + ";");
        VBox.setMargin(sep, new Insets(6, 0, 6, 0));

        // Instance info
        String instanceName = elasticIp.getInstanceName() != null ? elasticIp.getInstanceName() : "Unknown";
        String instanceId = elasticIp.getInstanceId() != null ? elasticIp.getInstanceId() : "";

        GridPane detailsGrid = new GridPane();
        detailsGrid.setHgap(16);
        detailsGrid.setVgap(10);

        addDetailRow(detailsGrid, 0, "Instance", instanceName, COLOR_TEXT);
        addDetailRow(detailsGrid, 1, "Instance ID", instanceId.isEmpty() ? "N/A" : instanceId, COLOR_TEXT_MUTED);
        addDetailRow(detailsGrid, 2, "Association ID",
                elasticIp.getAssociationId() != null ? elasticIp.getAssociationId() : "N/A", COLOR_TEXT_MUTED);

        detailsCard.getChildren().addAll(ipRow, sep, detailsGrid);

        // Warning section - minimal
        HBox warningBox = new HBox(12);
        warningBox.setPadding(new Insets(14, 24, 14, 24));
        warningBox.setAlignment(Pos.CENTER_LEFT);
        warningBox.setStyle("-fx-background-color: " + AppTheme.WARNING_BG + "; -fx-border-color: " + COLOR_BORDER + "; -fx-border-width: 1 0 0 0;");

        FontIcon warnIcon = new FontIcon(FontAwesomeSolid.EXCLAMATION_CIRCLE);
        warnIcon.setIconSize(14);
        warnIcon.setIconColor(Color.web(COLOR_WARNING));

        Label warnLabel = new Label("Instance may lose public connectivity after disassociation");
        warnLabel.setStyle("-fx-font-size: 12px; -fx-text-fill: " + AppTheme.WARNING_DARK + ";");
        warnLabel.setWrapText(true);
        HBox.setHgrow(warnLabel, Priority.ALWAYS);

        warningBox.getChildren().addAll(warnIcon, warnLabel);

        // Action row
        HBox actionRow = buildActionRow();

        content.getChildren().addAll(detailsCard, warningBox, actionRow);
        return content;
    }

    private void addDetailRow(GridPane grid, int row, String label, String value, String valueColor) {
        Label labelNode = new Label(label);
        labelNode.setStyle("-fx-font-size: 12px; -fx-text-fill: " + COLOR_TEXT_MUTED + ";");
        labelNode.setMinWidth(100);

        Label valueNode = new Label(value);
        valueNode.setStyle("-fx-font-size: 12px; -fx-text-fill: " + valueColor + "; -fx-font-family: 'JetBrains Mono', monospace;");

        grid.add(labelNode, 0, row);
        grid.add(valueNode, 1, row);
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
                "-fx-padding: 8 18; -fx-background-radius: 8; -fx-cursor: hand; " +
                "-fx-border-color: " + COLOR_BORDER + "; -fx-border-radius: 8;");
        cancelBtn.setOnAction(e -> close());

        disassociateBtn = new Button("Disassociate");
        FontIcon unlinkIcon = new FontIcon(FontAwesomeSolid.UNLINK);
        unlinkIcon.setIconSize(11);
        unlinkIcon.setIconColor(Color.WHITE);
        disassociateBtn.setGraphic(unlinkIcon);
        disassociateBtn.setStyle("-fx-background-color: " + COLOR_WARNING + "; -fx-text-fill: white; " +
                "-fx-padding: 8 18; -fx-background-radius: 8; -fx-font-weight: bold; -fx-cursor: hand;");
        disassociateBtn.setOnAction(e -> startExecution());

        actionRow.getChildren().addAll(spacer, cancelBtn, disassociateBtn);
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
        spinnerIcon.setIconColor(Color.web(COLOR_WARNING));

        // Status label
        statusLabel = new Label("Disassociating...");
        statusLabel.setStyle("-fx-font-size: 15px; -fx-font-weight: bold; -fx-text-fill: " + COLOR_TEXT + ";");

        // Progress bar
        progressBar = new ProgressBar(0);
        progressBar.setPrefWidth(320);
        progressBar.setPrefHeight(6);
        progressBar.setStyle("-fx-accent: " + COLOR_WARNING + ";");

        // Details label
        String instanceName = elasticIp.getInstanceName() != null ? elasticIp.getInstanceName() : elasticIp.getInstanceId();
        detailsLabel = new Label(elasticIp.getPublicIp() + " \u2192 " + instanceName);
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
                "-fx-padding: 8 16; -fx-background-radius: 8; -fx-cursor: hand;");
        moveToBackgroundBtn.setOnAction(e -> moveToBackground());

        closeBtn = new Button("Done");
        closeBtn.setStyle("-fx-background-color: " + COLOR_SUCCESS + "; -fx-text-fill: white; " +
                "-fx-padding: 8 18; -fx-background-radius: 8; -fx-font-weight: bold; -fx-cursor: hand;");
        closeBtn.setOnAction(e -> close());
        closeBtn.setVisible(false);
        closeBtn.setManaged(false);

        actionRow.getChildren().addAll(spacer, moveToBackgroundBtn, closeBtn);

        content.getChildren().addAll(progressSection, actionRow);
        return content;
    }

    private void startExecution() {
        String instanceName = elasticIp.getInstanceName() != null ? elasticIp.getInstanceName() : elasticIp.getInstanceId();

        boolean confirmed = DialogUtils.showConfirmation(
                "Confirm Disassociation",
                "Disassociate Elastic IP?",
                "This will disassociate " + elasticIp.getPublicIp() + " from " + instanceName +
                        ". The instance may lose public connectivity.",
                "Disassociate", "Cancel");
        if (!confirmed) return;

        // Switch to execution view
        confirmContent.setVisible(false);
        confirmContent.setManaged(false);
        executionContent.setVisible(true);
        executionContent.setManaged(true);

        // Create operation for tracking
        currentOperation = new Operation(
                "Disassociate: " + elasticIp.getPublicIp() + " from " + instanceName,
                OperationType.IP_DISASSOCIATION
        );
        currentOperation.setStatus(OperationStatus.RUNNING);
        currentOperation.setMessage("Starting disassociation...");
        currentOperation.setProgress(0);
        OperationManager.getInstance().addOperation(currentOperation);

        // Execute in background thread
        Thread thread = ThreadPoolManager.get().ioPool().submit(() -> {
            try {
                currentOperation.logInfo("Disassociating " + elasticIp.getPublicIp() + " from " + instanceName);
                updateProgress(30, "Connecting to AWS...");

                AWSClientFactory factory = clientFactorySupplier.get();
                ElasticIPService service = new ElasticIPService(factory);

                updateProgress(60, "Sending request...");

                OperationResult result = com.agency.mtacontrol.service.resilience.ResilientOperationController.withNetworkCheck(() -> service.disassociateAddress(elasticIp.getAssociationId()));

                updateProgress(100, null);
                currentOperation.setEndTime(java.time.LocalDateTime.now());

                if (result.isSuccess()) {
                    currentOperation.setStatus(OperationStatus.COMPLETED);
                    currentOperation.setMessage("Disassociated successfully");
                    currentOperation.logSuccess("Disassociation completed");
                    Platform.runLater(() -> {
                        onExecutionComplete(true, "Disassociated successfully");
                        ToastNotification.success("Disassociated " + elasticIp.getPublicIp());
                        if (onSuccess != null) onSuccess.run();
                    });
                } else {
                    currentOperation.setStatus(OperationStatus.FAILED);
                    currentOperation.setMessage(result.getMessage());
                    currentOperation.logError("Failed: " + result.getMessage());
                    currentOperation.addError(result.getMessage());
                    Platform.runLater(() -> {
                        onExecutionComplete(false, result.getMessage());
                        ToastNotification.error("Disassociation failed");
                    });
                }
            } catch (Exception e) {
                log.error("Disassociation failed", e);
                updateProgress(100, null);
                currentOperation.setEndTime(java.time.LocalDateTime.now());
                currentOperation.setStatus(OperationStatus.FAILED);
                String friendlyMsg = com.agency.mtacontrol.service.ErrorSuggestionEngine.friendly(e);
                currentOperation.setMessage("Error: " + friendlyMsg);
                currentOperation.logError("Exception: " + e.getMessage());
                currentOperation.addError(friendlyMsg);
                Platform.runLater(() -> {
                    onExecutionComplete(false, friendlyMsg);
                    ToastNotification.error("Disassociation failed");
                });
            }
        });
        thread.setDaemon(true);
        thread.setName("disassociate-ip-" + elasticIp.getPublicIp());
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
        statusLabel.setText(success ? "Disassociated Successfully" : "Disassociation Failed");
        statusLabel.setStyle("-fx-font-size: 15px; -fx-font-weight: bold; -fx-text-fill: " +
                (success ? COLOR_SUCCESS : COLOR_DANGER) + ";");

        detailsLabel.setText(success ? elasticIp.getPublicIp() + " is now unassociated" : message);
        detailsLabel.setStyle("-fx-font-size: 12px; -fx-text-fill: " + COLOR_TEXT_MUTED + ";");

        moveToBackgroundBtn.setVisible(false);
        moveToBackgroundBtn.setManaged(false);
        closeBtn.setVisible(true);
        closeBtn.setManaged(true);

        if (!success) {
            closeBtn.setStyle("-fx-background-color: " + COLOR_DANGER + "; -fx-text-fill: white; " +
                    "-fx-padding: 8 18; -fx-background-radius: 8; -fx-font-weight: bold; -fx-cursor: hand;");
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
