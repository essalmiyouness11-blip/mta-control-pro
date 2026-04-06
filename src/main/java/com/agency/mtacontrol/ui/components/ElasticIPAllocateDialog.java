package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.service.ErrorSuggestionEngine;
import com.agency.mtacontrol.service.OperationManager;
import com.agency.mtacontrol.service.OperationManager.Operation;
import com.agency.mtacontrol.service.OperationManager.OperationType;
import com.agency.mtacontrol.service.OperationManager.OperationStatus;
import com.agency.mtacontrol.service.cloud.AWSClientFactory;
import com.agency.mtacontrol.service.cloud.ElasticIPService;
import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.stage.Modality;
import javafx.stage.Window;
import javafx.util.Duration;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.LocalDateTime;
import java.util.function.Supplier;
import com.agency.mtacontrol.service.ThreadPoolManager;

/**
 * Professional dialog for allocating new Elastic IP addresses.
 * Clean, minimal design with dark theme and background operation support.
 */
public class ElasticIPAllocateDialog extends Dialog<Void> {
    private static final Logger log = LoggerFactory.getLogger(ElasticIPAllocateDialog.class);

    // Theme colors — delegated to AppTheme for consistency
    private static final String COLOR_PRIMARY = AppTheme.PRIMARY;
    private static final String COLOR_SUCCESS = AppTheme.SUCCESS;
    private static final String COLOR_DANGER = AppTheme.DANGER;
    private static final String COLOR_BG_DARK = AppTheme.bgPrimary();
    private static final String COLOR_BG_CARD = AppTheme.surface();
    private static final String COLOR_BORDER = AppTheme.border();
    private static final String COLOR_TEXT = AppTheme.textPrimary();
    private static final String COLOR_TEXT_MUTED = AppTheme.textSecondary();
    private static final String COLOR_ACCENT = AppTheme.PRIMARY_LIGHT;

    private final Supplier<AWSClientFactory> clientFactorySupplier;
    private final Runnable onSuccess;

    // UI components
    private VBox configContent;
    private VBox executionContent;
    private Spinner<Integer> countSpinner;
    private ProgressBar progressBar;
    private Label statusLabel;
    private Label resultLabel;
    private Button allocateBtn;
    private Button moveToBackgroundBtn;
    private Button retryBtn;
    private Button closeBtn;
    private Label elapsedLabel;

    // Execution state
    private Operation currentOperation;
    private int allocateCount;
    private Timeline elapsedTimer;
    private LocalDateTime executionStartTime;

    public ElasticIPAllocateDialog(Window owner, Supplier<AWSClientFactory> clientFactorySupplier, Runnable onSuccess) {
        this.clientFactorySupplier = clientFactorySupplier;
        this.onSuccess = onSuccess;

        initOwner(owner);
        initModality(Modality.APPLICATION_MODAL);
        setTitle("Allocate Elastic IP");
        setResizable(true);

        buildUI();
    }

    private void buildUI() {
        DialogPane dialogPane = getDialogPane();
        dialogPane.setMinWidth(440);
        dialogPane.setPrefWidth(440);
        dialogPane.setStyle("-fx-background-color: " + COLOR_BG_DARK + ";");

        VBox mainContent = new VBox(0);
        mainContent.setStyle("-fx-background-color: " + COLOR_BG_DARK + ";");

        // Clean header
        HBox header = buildHeader();

        // Config content (shown initially)
        configContent = buildConfigContent();

        // Execution content (hidden initially)
        executionContent = buildExecutionContent();
        executionContent.setVisible(false);
        executionContent.setManaged(false);

        mainContent.getChildren().addAll(header, configContent, executionContent);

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
        header.setStyle("-fx-background-color: " + AppTheme.bgSecondary() + "; -fx-border-color: " + AppTheme.border() + "; -fx-border-width: 0 0 1 0; -fx-background-radius: 12 12 0 0;");

        FontIcon headerIcon = new FontIcon(FontAwesomeSolid.PLUS_CIRCLE);
        headerIcon.setIconSize(22);
        headerIcon.setIconColor(Color.web(AppTheme.PRIMARY));

        VBox headerText = new VBox(3);
        Label titleLabel = new Label("Allocate Elastic IP");
        titleLabel.setStyle("-fx-font-size: 15px; -fx-font-weight: 600; -fx-text-fill: " + AppTheme.textPrimary() + ";");
        Label subtitleLabel = new Label("Request new static IP addresses");
        subtitleLabel.setStyle("-fx-font-size: 12px; -fx-text-fill: " + AppTheme.textSecondary() + ";");
        headerText.getChildren().addAll(titleLabel, subtitleLabel);

        header.getChildren().addAll(headerIcon, headerText);
        return header;
    }

    private VBox buildConfigContent() {
        VBox content = new VBox(0);

        // Configuration card
        VBox configCard = new VBox(20);
        configCard.setPadding(new Insets(24));
        configCard.setStyle("-fx-background-color: " + COLOR_BG_CARD + ";");

        // Count selection row
        VBox countSection = new VBox(10);

        Label sectionLabel = new Label("Number of IPs");
        sectionLabel.setStyle("-fx-font-size: 12px; -fx-font-weight: bold; -fx-text-fill: " + COLOR_TEXT + ";");

        HBox countRow = new HBox(12);
        countRow.setAlignment(Pos.CENTER_LEFT);

        countSpinner = new Spinner<>(1, 10, 1);
        countSpinner.setEditable(true);
        countSpinner.setPrefWidth(90);
        countSpinner.getStyleClass().add("split-arrows-horizontal");
        countSpinner.setStyle(
                "-fx-background-color: " + AppTheme.bgSecondary() + "; " +
                "-fx-border-color: " + COLOR_BORDER + "; " +
                "-fx-border-radius: 4; " +
                "-fx-background-radius: 4;"
        );

        Label hintLabel = new Label("Max 10 per request");
        hintLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: " + COLOR_TEXT_MUTED + ";");

        countRow.getChildren().addAll(countSpinner, hintLabel);
        countSection.getChildren().addAll(sectionLabel, countRow);

        configCard.getChildren().add(countSection);

        // Info section - minimal
        HBox infoBox = new HBox(12);
        infoBox.setPadding(new Insets(16, 24, 16, 24));
        infoBox.setAlignment(Pos.TOP_LEFT);
        infoBox.setStyle("-fx-background-color: " + AppTheme.INFO_BG + "; -fx-border-color: " + COLOR_BORDER + "; -fx-border-width: 1 0 0 0;");

        FontIcon infoIcon = new FontIcon(FontAwesomeSolid.INFO_CIRCLE);
        infoIcon.setIconSize(14);
        infoIcon.setIconColor(Color.web(COLOR_ACCENT));

        VBox infoContent = new VBox(6);
        Label infoText = new Label(
                "Elastic IPs are static public IPv4 addresses.\n" +
                "Unassociated IPs incur hourly charges.\n" +
                "Default limit: 5 per region."
        );
        infoText.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.textSecondary() + "; -fx-line-spacing: 2;");
        infoText.setWrapText(true);
        infoContent.getChildren().add(infoText);

        infoBox.getChildren().addAll(infoIcon, infoContent);
        HBox.setHgrow(infoContent, Priority.ALWAYS);

        // Action row
        HBox actionRow = buildActionRow();

        content.getChildren().addAll(configCard, infoBox, actionRow);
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

        allocateBtn = new Button("Allocate");
        FontIcon plusIcon = new FontIcon(FontAwesomeSolid.PLUS);
        plusIcon.setIconSize(11);
        plusIcon.setIconColor(Color.WHITE);
        allocateBtn.setGraphic(plusIcon);
        allocateBtn.setStyle("-fx-background-color: " + COLOR_PRIMARY + "; -fx-text-fill: white; " +
                "-fx-padding: 8 18; -fx-background-radius: 4; -fx-font-weight: bold; -fx-cursor: hand;");
        allocateBtn.setOnAction(e -> startExecution());

        actionRow.getChildren().addAll(spacer, cancelBtn, allocateBtn);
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
        statusLabel = new Label("Allocating...");
        statusLabel.setStyle("-fx-font-size: 15px; -fx-font-weight: bold; -fx-text-fill: " + COLOR_TEXT + ";");

        // Progress bar
        progressBar = new ProgressBar(0);
        progressBar.setPrefWidth(300);
        progressBar.setPrefHeight(6);
        progressBar.setStyle("-fx-accent: " + COLOR_PRIMARY + ";");

        // Result label (shows allocated IPs)
        resultLabel = new Label("");
        resultLabel.setStyle("-fx-font-size: 12px; -fx-text-fill: " + COLOR_ACCENT + "; -fx-font-family: 'JetBrains Mono', monospace;");
        resultLabel.setWrapText(true);
        resultLabel.setAlignment(Pos.CENTER);

        // Elapsed time label
        elapsedLabel = new Label("Elapsed: 0s");
        elapsedLabel.setStyle("-fx-font-size: 12px; -fx-text-fill: " + COLOR_TEXT_MUTED + ";");

        progressSection.getChildren().addAll(spinnerIcon, statusLabel, progressBar, elapsedLabel, resultLabel);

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

        retryBtn = new Button("Retry");
        FontIcon retryIcon = new FontIcon(FontAwesomeSolid.REDO);
        retryIcon.setIconSize(11);
        retryIcon.setIconColor(Color.WHITE);
        retryBtn.setGraphic(retryIcon);
        retryBtn.setStyle("-fx-background-color: " + AppTheme.WARNING + "; -fx-text-fill: white; " +
                "-fx-padding: 8 16; -fx-background-radius: 4; -fx-font-weight: bold; -fx-cursor: hand;");
        retryBtn.setOnAction(e -> retryExecution());
        retryBtn.setVisible(false);
        retryBtn.setManaged(false);

        closeBtn = new Button("Done");
        closeBtn.setStyle("-fx-background-color: " + COLOR_SUCCESS + "; -fx-text-fill: white; " +
                "-fx-padding: 8 18; -fx-background-radius: 4; -fx-font-weight: bold; -fx-cursor: hand;");
        closeBtn.setOnAction(e -> close());
        closeBtn.setVisible(false);
        closeBtn.setManaged(false);

        actionRow.getChildren().addAll(spacer, moveToBackgroundBtn, retryBtn, closeBtn);

        content.getChildren().addAll(progressSection, actionRow);
        return content;
    }

    private void retryExecution() {
        // Reset UI for a fresh execution attempt
        statusLabel.setText("Allocating...");
        statusLabel.setStyle("-fx-font-size: 15px; -fx-font-weight: bold; -fx-text-fill: " + COLOR_TEXT + ";");
        resultLabel.setText("");
        resultLabel.setStyle("-fx-font-size: 12px; -fx-text-fill: " + COLOR_ACCENT + "; -fx-font-family: 'JetBrains Mono', monospace;");
        progressBar.setProgress(0);
        elapsedLabel.setText("Elapsed: 0s");

        retryBtn.setVisible(false);
        retryBtn.setManaged(false);
        closeBtn.setVisible(false);
        closeBtn.setManaged(false);
        moveToBackgroundBtn.setVisible(true);
        moveToBackgroundBtn.setManaged(true);

        runAllocation();
    }

    private void startExecution() {
        allocateCount = countSpinner.getValue();

        boolean confirmed = DialogUtils.showDangerConfirmation(
            "Confirm Allocation",
            "Allocate " + allocateCount + " Elastic IP(s)?",
            "This will allocate new Elastic IPs from the AWS pool. Each IP counts toward your account limit.",
            "Allocate"
        );
        if (!confirmed) return;

        // Switch to execution view
        configContent.setVisible(false);
        configContent.setManaged(false);
        executionContent.setVisible(true);
        executionContent.setManaged(true);

        runAllocation();
    }

    private void runAllocation() {
        // Start elapsed timer
        executionStartTime = LocalDateTime.now();
        elapsedLabel.setText("Elapsed: 0s");
        if (elapsedTimer != null) {
            elapsedTimer.stop();
        }
        elapsedTimer = new Timeline(new KeyFrame(Duration.seconds(1), e -> {
            long seconds = java.time.Duration.between(executionStartTime, LocalDateTime.now()).getSeconds();
            elapsedLabel.setText("Elapsed: " + seconds + "s");
        }));
        elapsedTimer.setCycleCount(Timeline.INDEFINITE);
        elapsedTimer.play();

        // Create operation for tracking
        currentOperation = new Operation(
                "Allocate " + allocateCount + " Elastic IP" + (allocateCount > 1 ? "s" : ""),
                OperationType.IP_ASSOCIATION
        );
        currentOperation.setStatus(OperationStatus.RUNNING);
        currentOperation.setMessage("Starting allocation...");
        currentOperation.setProgress(0);
        OperationManager.getInstance().addOperation(currentOperation);

        // Execute in background thread
        Thread thread = ThreadPoolManager.get().ioPool().submit(() -> {
            try {
                AWSClientFactory factory = clientFactorySupplier.get();
                ElasticIPService service = new ElasticIPService(factory);

                int successCount = 0;
                int failedCount = 0;
                StringBuilder allocatedIps = new StringBuilder();

                for (int i = 0; i < allocateCount; i++) {
                    if (Thread.currentThread().isInterrupted()) {
                        currentOperation.logWarn("Cancelled by user");
                        break;
                    }

                    int current = i + 1;
                    updateProgress((int) ((current - 0.5) / allocateCount * 100),
                            "Allocating " + current + " of " + allocateCount + "...");
                    currentOperation.logInfo("Allocating IP " + current + "/" + allocateCount);

                    ElasticIPService.AllocationResult result = com.agency.mtacontrol.service.resilience.ResilientOperationController.withNetworkCheck(() -> service.allocateAddress());

                    if (result.isSuccess()) {
                        successCount++;
                        String ip = result.getAllocation().getPublicIp();
                        if (!allocatedIps.isEmpty()) allocatedIps.append("\n");
                        allocatedIps.append(ip);
                        currentOperation.logSuccess("Allocated: " + ip);

                        final String currentIps = allocatedIps.toString();
                        Platform.runLater(() -> resultLabel.setText(currentIps));
                    } else {
                        failedCount++;
                        currentOperation.logError("Failed: " + result.getMessage());
                        currentOperation.addError(result.getMessage());
                    }

                    updateProgress((int) ((double) current / allocateCount * 100), null);

                    if (i < allocateCount - 1) {
                        Thread.sleep(300);
                    }
                }

                currentOperation.setProgress(100);
                currentOperation.setEndTime(java.time.LocalDateTime.now());
                final int finalSuccess = successCount;
                final int finalFailed = failedCount;

                if (failedCount == 0 && successCount > 0) {
                    currentOperation.setStatus(OperationStatus.COMPLETED);
                    currentOperation.setMessage("Allocated " + successCount + " IP(s)");
                    Platform.runLater(() -> {
                        onExecutionComplete(true, "Allocated " + finalSuccess + " IP" + (finalSuccess > 1 ? "s" : ""));
                        ToastNotification.success("Allocated " + finalSuccess + " Elastic IP" + (finalSuccess > 1 ? "s" : ""));
                        if (onSuccess != null) onSuccess.run();
                    });
                } else if (successCount > 0) {
                    currentOperation.setStatus(OperationStatus.COMPLETED);
                    currentOperation.setMessage("Allocated " + successCount + "/" + allocateCount);
                    Platform.runLater(() -> {
                        onExecutionComplete(true, finalSuccess + " allocated, " + finalFailed + " failed");
                        ToastNotification.warning(finalSuccess + " allocated, " + finalFailed + " failed");
                        if (onSuccess != null) onSuccess.run();
                    });
                } else {
                    currentOperation.setStatus(OperationStatus.FAILED);
                    currentOperation.setMessage("All allocations failed");
                    Platform.runLater(() -> {
                        onExecutionComplete(false, "Allocation failed");
                        ToastNotification.error("Failed to allocate Elastic IPs");
                    });
                }

            } catch (Exception e) {
                log.error("Allocation failed", e);
                String friendlyMsg = ErrorSuggestionEngine.friendly(e);
                currentOperation.setProgress(100);
                currentOperation.setEndTime(java.time.LocalDateTime.now());
                currentOperation.setStatus(OperationStatus.FAILED);
                currentOperation.setMessage("Error: " + friendlyMsg);
                currentOperation.logError("Exception: " + friendlyMsg);
                currentOperation.addError(friendlyMsg);
                Platform.runLater(() -> {
                    onExecutionComplete(false, friendlyMsg);
                    ToastNotification.error("Allocation failed");
                });
            }
        });
        thread.setDaemon(true);
        thread.setName("allocate-elastic-ips");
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
        // Stop elapsed timer
        if (elapsedTimer != null) {
            elapsedTimer.stop();
        }

        statusLabel.setText(success ? "Allocation Complete" : "Allocation Failed");
        statusLabel.setStyle("-fx-font-size: 15px; -fx-font-weight: bold; -fx-text-fill: " +
                (success ? COLOR_SUCCESS : COLOR_DANGER) + ";");

        if (!success) {
            resultLabel.setText(message);
            resultLabel.setStyle("-fx-font-size: 12px; -fx-text-fill: " + COLOR_TEXT_MUTED + ";");
        }

        moveToBackgroundBtn.setVisible(false);
        moveToBackgroundBtn.setManaged(false);
        closeBtn.setVisible(true);
        closeBtn.setManaged(true);

        if (!success) {
            closeBtn.setStyle("-fx-background-color: " + COLOR_DANGER + "; -fx-text-fill: white; " +
                    "-fx-padding: 8 18; -fx-background-radius: 4; -fx-font-weight: bold; -fx-cursor: hand;");
            closeBtn.setText("Close");

            // Show retry button on failure
            retryBtn.setVisible(true);
            retryBtn.setManaged(true);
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
