package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.service.OperationManager;
import com.agency.mtacontrol.service.OperationManager.*;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.collections.ListChangeListener;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.stage.Modality;
import javafx.stage.StageStyle;
import javafx.util.Duration;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import com.agency.mtacontrol.ui.theme.AppTheme;

import java.util.Optional;

/**
 * Operations Center Dialog - Shows all background operations with progress and controls.
 * Provides ability to view details, stop individual operations, or stop all operations.
 */
public class OperationsCenterDialog extends Dialog<Void> {

    private static final String COLOR_PRIMARY = AppTheme.PRIMARY;
    private static final String COLOR_SUCCESS = AppTheme.SUCCESS_DARK;
    private static final String COLOR_WARNING = AppTheme.WARNING;
    private static final String COLOR_DANGER = AppTheme.DANGER;
    private static final String COLOR_MUTED = AppTheme.NEUTRAL_DARK;
    private static final String COLOR_BG = AppTheme.bgPrimary();

    private final OperationManager operationManager;
    private final VBox operationsContainer;
    private final Label summaryLabel;
    private final Button stopAllBtn;
    private final Button clearCompletedBtn;
    private Timeline refreshTimeline;
    private ListChangeListener<Operation> operationListener;
    private boolean closeConfirmed = false;

    public OperationsCenterDialog() {
        this.operationManager = OperationManager.getInstance();

        setTitle("Operations Center");
        initModality(Modality.NONE);
        setResizable(true);
        initStyle(StageStyle.DECORATED);

        DialogPane dialogPane = getDialogPane();
        // [AGENT-FIX] Responsive sizing — adapts to screen resolution
        javafx.geometry.Rectangle2D screenBounds = javafx.stage.Screen.getPrimary().getVisualBounds();
        dialogPane.setPrefWidth(Math.min(screenBounds.getWidth() * 0.5, screenBounds.getWidth() - 100));
        dialogPane.setPrefHeight(Math.min(screenBounds.getHeight() * 0.65, screenBounds.getHeight() - 80));
        dialogPane.setMinWidth(600);
        dialogPane.setMinHeight(450);
        dialogPane.getButtonTypes().add(ButtonType.CLOSE);
        dialogPane.setStyle("-fx-background-color: " + AppTheme.surface() + ";");

        // Main content
        VBox content = new VBox(12);
        content.setPadding(new Insets(16));

        // Header
        HBox header = createHeader();

        // Summary bar
        HBox summaryBar = new HBox(16);
        summaryBar.setAlignment(Pos.CENTER_LEFT);
        summaryBar.setPadding(new Insets(12));
        summaryBar.setStyle("-fx-background-color: " + COLOR_BG + "; -fx-background-radius: 6;");

        summaryLabel = new Label("No operations");
        summaryLabel.setStyle("-fx-font-size: 13px;");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        clearCompletedBtn = new Button("Clear Completed");
        clearCompletedBtn.getStyleClass().add("op-btn-clear");
        clearCompletedBtn.setStyle("-fx-text-fill: " + COLOR_PRIMARY + "; -fx-font-size: 12px; -fx-cursor: hand; -fx-padding: 4 8;");
        clearCompletedBtn.setOnAction(e -> {
            operationManager.clearCompleted();
            refreshOperations();
        });

        stopAllBtn = new Button("Stop All");
        stopAllBtn.getStyleClass().add("op-btn-stop-all");
        FontIcon stopIcon = new FontIcon(FontAwesomeSolid.STOP);
        stopIcon.setIconSize(12);
        stopIcon.setIconColor(Color.WHITE);
        stopAllBtn.setGraphic(stopIcon);
        stopAllBtn.setOnAction(e -> confirmStopAll());

        summaryBar.getChildren().addAll(summaryLabel, spacer, clearCompletedBtn, stopAllBtn);

        // Operations list
        operationsContainer = new VBox(8);
        operationsContainer.setPadding(new Insets(4));

        ScrollPane scrollPane = new ScrollPane(operationsContainer);
        scrollPane.setFitToWidth(true);
        scrollPane.setStyle("-fx-background: " + AppTheme.surface() + "; -fx-background-color: " + AppTheme.surface() + ";");
        VBox.setVgrow(scrollPane, Priority.ALWAYS);

        // Legend
        HBox legend = createLegend();

        content.getChildren().addAll(header, summaryBar, scrollPane, legend);
        dialogPane.setContent(content);

        // Listen for operation changes (store reference for cleanup)
        operationListener = c -> Platform.runLater(this::refreshOperations);
        operationManager.getOperations().addListener(operationListener);

        // Initial load
        refreshOperations();

        // Auto-refresh for duration updates
        startAutoRefresh();

        // Handle close with confirmation
        setOnCloseRequest(event -> {
            if (closeConfirmed) {
                cleanup();
                return;
            }
            if (operationManager.hasRunningOperations()) {
                event.consume();
                confirmClose();
            } else {
                cleanup();
            }
        });

        // Button handler for close button
        dialogPane.lookupButton(ButtonType.CLOSE).addEventFilter(javafx.event.ActionEvent.ACTION, event -> {
            if (closeConfirmed) {
                cleanup();
                return;
            }
            if (operationManager.hasRunningOperations()) {
                event.consume();
                confirmClose();
            } else {
                cleanup();
            }
        });
    }

    /**
     * Cleanup listeners and timelines to prevent memory leaks.
     */
    private void cleanup() {
        stopAutoRefresh();
        if (operationListener != null) {
            operationManager.getOperations().removeListener(operationListener);
            operationListener = null;
        }
    }

    private HBox createHeader() {
        HBox header = new HBox(12);
        header.setAlignment(Pos.CENTER_LEFT);

        FontIcon icon = new FontIcon(FontAwesomeSolid.TASKS);
        icon.setIconSize(24);
        icon.setIconColor(Color.web(COLOR_PRIMARY));

        Label title = new Label("Operations Center");
        title.setStyle("-fx-font-size: 20px; -fx-font-weight: bold; -fx-text-fill: " + AppTheme.BG_DARK + ";");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button refreshBtn = new Button();
        refreshBtn.getStyleClass().add("op-btn-action");
        FontIcon refreshIcon = new FontIcon(FontAwesomeSolid.SYNC);
        refreshIcon.setIconSize(14);
        refreshIcon.setIconColor(Color.web(COLOR_PRIMARY));
        refreshBtn.setGraphic(refreshIcon);
        refreshBtn.setTooltip(new Tooltip("Refresh"));
        refreshBtn.setOnAction(e -> refreshOperations());

        header.getChildren().addAll(icon, title, spacer, refreshBtn);
        return header;
    }

    private HBox createLegend() {
        HBox legend = new HBox(20);
        legend.setAlignment(Pos.CENTER_LEFT);
        legend.setPadding(new Insets(12));
        legend.setStyle("-fx-background-color: " + COLOR_BG + "; -fx-background-radius: 6;");

        legend.getChildren().addAll(
                createLegendItem(FontAwesomeSolid.SPINNER, "#007bff", "Running"),
                createLegendItem(FontAwesomeSolid.PAUSE_CIRCLE, COLOR_WARNING, "Paused"),
                createLegendItem(FontAwesomeSolid.CHECK_CIRCLE, COLOR_SUCCESS, "Completed"),
                createLegendItem(FontAwesomeSolid.TIMES_CIRCLE, COLOR_DANGER, "Failed"),
                createLegendItem(FontAwesomeSolid.BAN, "#6c757d", "Cancelled")
        );

        return legend;
    }

    private HBox createLegendItem(FontAwesomeSolid iconType, String color, String text) {
        HBox item = new HBox(4);
        item.setAlignment(Pos.CENTER_LEFT);
        FontIcon icon = new FontIcon(iconType);
        icon.setIconSize(12);
        icon.setIconColor(Color.web(color));
        Label label = new Label(text);
        label.setStyle("-fx-font-size: 11px; -fx-text-fill: " + COLOR_MUTED + ";");
        item.getChildren().addAll(icon, label);
        return item;
    }

    private void refreshOperations() {
        operationsContainer.getChildren().clear();

        var operations = operationManager.getOperations();

        if (operations.isEmpty()) {
            Label empty = new Label("No operations in progress");
            empty.setStyle("-fx-text-fill: " + COLOR_MUTED + "; -fx-font-size: 14px; -fx-padding: 40;");
            empty.setAlignment(Pos.CENTER);
            operationsContainer.setAlignment(Pos.CENTER);
            operationsContainer.getChildren().add(empty);
            updateSummary();
            return;
        }

        operationsContainer.setAlignment(Pos.TOP_LEFT);

        // Sort: running first, then by start time descending
        var sorted = operations.stream()
                .sorted((a, b) -> {
                    if (a.isRunning() && !b.isRunning()) return -1;
                    if (!a.isRunning() && b.isRunning()) return 1;
                    return b.getStartTime().compareTo(a.getStartTime());
                })
                .toList();

        for (Operation op : sorted) {
            operationsContainer.getChildren().add(createOperationCard(op));
        }

        updateSummary();
    }

    private VBox createOperationCard(Operation operation) {
        VBox card = new VBox(8);
        card.setPadding(new Insets(12));
        card.getStyleClass().add("op-row");
        updateCardStyle(card, operation.getStatus());

        // Top row: icon, name, type badge, duration, action buttons
        HBox topRow = new HBox(10);
        topRow.setAlignment(Pos.CENTER_LEFT);

        FontIcon statusIcon = getStatusIcon(operation.getStatus());

        Label nameLabel = new Label(operation.getName());
        nameLabel.getStyleClass().add("op-name");
        nameLabel.setStyle("-fx-font-weight: 600; -fx-font-size: 13px;");
        nameLabel.setMaxWidth(280);
        nameLabel.setWrapText(true);

        Label typeBadge = new Label(operation.getType().getDisplayName());
        typeBadge.getStyleClass().add("op-type-badge");
        typeBadge.setStyle("-fx-background-color: " + operation.getType().getColor() + "; " +
                "-fx-text-fill: white; -fx-padding: 2 8; -fx-background-radius: 10; -fx-font-size: 10px;");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        // Duration + ETA
        VBox timeBox = new VBox(1);
        timeBox.setAlignment(Pos.CENTER_RIGHT);

        Label durationLabel = new Label(operation.getDuration());
        durationLabel.setStyle("-fx-text-fill: " + COLOR_MUTED + "; -fx-font-size: 11px;");

        Label etaLabel = new Label();
        etaLabel.getStyleClass().add("op-eta");
        String eta = operation.getEta();
        if (eta != null && !eta.isEmpty() && operation.isRunning()) {
            etaLabel.setText(eta);
        }

        timeBox.getChildren().addAll(durationLabel, etaLabel);

        // Action buttons
        HBox actionButtons = new HBox(4);
        actionButtons.setAlignment(Pos.CENTER_RIGHT);

        Button pauseBtn = new Button();
        pauseBtn.getStyleClass().add("op-btn-action");
        FontIcon pauseIcon = new FontIcon(FontAwesomeSolid.PAUSE);
        pauseIcon.setIconSize(12);
        pauseIcon.setIconColor(Color.web(COLOR_WARNING));
        pauseBtn.setGraphic(pauseIcon);
        pauseBtn.setTooltip(new Tooltip("Pause operation"));
        pauseBtn.setVisible(operation.canPause());
        pauseBtn.setManaged(operation.canPause());
        pauseBtn.setOnAction(e -> {
            operationManager.pauseOperation(operation.getId());
            refreshOperations();
        });

        Button resumeBtn = new Button();
        resumeBtn.getStyleClass().add("op-btn-action");
        FontIcon resumeIcon = new FontIcon(FontAwesomeSolid.PLAY);
        resumeIcon.setIconSize(12);
        resumeIcon.setIconColor(Color.web(COLOR_SUCCESS));
        resumeBtn.setGraphic(resumeIcon);
        resumeBtn.setTooltip(new Tooltip("Resume operation"));
        resumeBtn.setVisible(operation.canResume());
        resumeBtn.setManaged(operation.canResume());
        resumeBtn.setOnAction(e -> {
            operationManager.resumeOperation(operation.getId());
            refreshOperations();
        });

        Button stopBtn = new Button();
        stopBtn.getStyleClass().add("op-btn-action");
        FontIcon stopBtnIcon = new FontIcon(FontAwesomeSolid.STOP);
        stopBtnIcon.setIconSize(12);
        stopBtnIcon.setIconColor(Color.web(COLOR_DANGER));
        stopBtn.setGraphic(stopBtnIcon);
        stopBtn.setTooltip(new Tooltip("Stop operation"));
        boolean canStop = operation.canCancel() || operation.canResume();
        stopBtn.setVisible(canStop);
        stopBtn.setManaged(canStop);
        stopBtn.setOnAction(e -> confirmStopOperation(operation));

        // View details button - opens shared OperationDetailsView
        Button detailsBtn = new Button();
        detailsBtn.getStyleClass().add("op-btn-action");
        FontIcon detailsIcon = new FontIcon(FontAwesomeSolid.INFO_CIRCLE);
        detailsIcon.setIconSize(12);
        detailsIcon.setIconColor(Color.web(COLOR_PRIMARY));
        detailsBtn.setGraphic(detailsIcon);
        detailsBtn.setTooltip(new Tooltip("View details"));
        detailsBtn.setOnAction(e -> OperationDetailsView.show(operation));

        actionButtons.getChildren().addAll(pauseBtn, resumeBtn, stopBtn, detailsBtn);

        topRow.getChildren().addAll(statusIcon, nameLabel, typeBadge, spacer, timeBox, actionButtons);

        // Message
        Label messageLabel = new Label();
        messageLabel.textProperty().bind(operation.messageProperty());
        messageLabel.getStyleClass().add("op-message");
        messageLabel.setWrapText(true);

        // Progress section
        VBox progressSection = new VBox(4);

        ProgressBar progressBar = new ProgressBar();
        progressBar.progressProperty().bind(Bindings.createDoubleBinding(() -> {
            double p = operation.getProgress();
            return p >= 0 ? p / 100.0 : -1;
        }, operation.progressProperty()));
        progressBar.setPrefWidth(Double.MAX_VALUE);
        progressBar.setPrefHeight(8);
        progressBar.getStyleClass().add("op-progress-running");

        // Progress info row
        HBox progressInfoRow = new HBox(12);
        progressInfoRow.setAlignment(Pos.CENTER_LEFT);

        Label progressLabel = new Label();
        progressLabel.textProperty().bind(Bindings.createStringBinding(() -> {
            double p = operation.getProgress();
            if (p < 0) return "";
            return String.format("%.0f%%", p);
        }, operation.progressProperty()));
        progressLabel.setStyle("-fx-text-fill: " + COLOR_PRIMARY + "; -fx-font-size: 12px; -fx-font-weight: bold;");

        Label itemsLabel = new Label();
        itemsLabel.getStyleClass().add("op-items-text");
        if (operation.getTotalItems() > 0) {
            itemsLabel.setText(operation.getProcessedItems() + "/" + operation.getTotalItems() + " items");
        }

        Label phaseLabel = new Label();
        phaseLabel.setStyle("-fx-text-fill: " + COLOR_MUTED + "; -fx-font-size: 11px; -fx-font-style: italic;");
        String phase = operation.getCurrentPhase();
        if (phase != null && !phase.isEmpty()) {
            phaseLabel.setText(phase);
        }

        progressInfoRow.getChildren().addAll(progressLabel, itemsLabel, phaseLabel);

        progressSection.getChildren().addAll(progressBar, progressInfoRow);

        boolean showProgress = (operation.isRunning() || operation.isPaused()) && operation.getProgress() >= 0;
        progressSection.setVisible(showProgress);
        progressSection.setManaged(showProgress);

        card.getChildren().addAll(topRow, messageLabel, progressSection);

        // Error/warning info
        if (operation.hasErrors() || operation.hasWarnings()) {
            HBox infoRow = new HBox(12);
            infoRow.setAlignment(Pos.CENTER_LEFT);
            infoRow.setPadding(new Insets(4, 0, 0, 0));

            if (operation.hasErrors()) {
                HBox errorBox = new HBox(4);
                errorBox.setAlignment(Pos.CENTER_LEFT);
                errorBox.setStyle("-fx-cursor: hand;");
                FontIcon errorIcon = new FontIcon(FontAwesomeSolid.EXCLAMATION_CIRCLE);
                errorIcon.setIconSize(12);
                errorIcon.setIconColor(Color.web(COLOR_DANGER));
                Label errorLabel = new Label(operation.getErrorCount() + " error(s)");
                errorLabel.setStyle("-fx-text-fill: " + COLOR_DANGER + "; -fx-font-size: 11px;");
                errorBox.getChildren().addAll(errorIcon, errorLabel);
                errorBox.setOnMouseClicked(e -> OperationDetailsView.showErrors(operation));
                infoRow.getChildren().add(errorBox);
            }

            if (operation.hasWarnings()) {
                HBox warnBox = new HBox(4);
                warnBox.setAlignment(Pos.CENTER_LEFT);
                FontIcon warnIcon = new FontIcon(FontAwesomeSolid.EXCLAMATION_TRIANGLE);
                warnIcon.setIconSize(12);
                warnIcon.setIconColor(Color.web(COLOR_WARNING));
                Label warnLabel = new Label(operation.getWarnings().size() + " warning(s)");
                warnLabel.setStyle("-fx-text-fill: " + COLOR_WARNING + "; -fx-font-size: 11px;");
                warnBox.getChildren().addAll(warnIcon, warnLabel);
                infoRow.getChildren().add(warnBox);
            }

            card.getChildren().add(infoRow);
        }

        // Listen for status changes
        operation.statusProperty().addListener((obs, oldStatus, newStatus) -> {
            Platform.runLater(() -> {
                updateCardStyle(card, newStatus);

                pauseBtn.setVisible(operation.canPause());
                pauseBtn.setManaged(operation.canPause());
                resumeBtn.setVisible(operation.canResume());
                resumeBtn.setManaged(operation.canResume());
                boolean canStopNow = operation.canCancel() || operation.canResume();
                stopBtn.setVisible(canStopNow);
                stopBtn.setManaged(canStopNow);

                durationLabel.setText(operation.getDuration());

                // Update ETA
                String newEta = operation.getEta();
                if (newEta != null && !newEta.isEmpty() && operation.isRunning()) {
                    etaLabel.setText(newEta);
                } else {
                    etaLabel.setText("");
                }

                boolean showProg = (operation.isRunning() || operation.isPaused()) && operation.getProgress() >= 0;
                progressSection.setVisible(showProg);
                progressSection.setManaged(showProg);

                // Update progress bar style
                progressBar.getStyleClass().removeIf(s -> s.startsWith("op-progress-"));
                progressBar.getStyleClass().add("op-progress-" + newStatus.name().toLowerCase());

                topRow.getChildren().set(0, getStatusIcon(newStatus));
            });
        });

        return card;
    }

    private FontIcon getStatusIcon(OperationStatus status) {
        FontIcon icon;
        String color;
        switch (status) {
            case RUNNING:
                icon = new FontIcon(FontAwesomeSolid.SPINNER);
                color = "#007bff";
                break;
            case PAUSED:
                icon = new FontIcon(FontAwesomeSolid.PAUSE_CIRCLE);
                color = COLOR_WARNING;
                break;
            case COMPLETED:
                icon = new FontIcon(FontAwesomeSolid.CHECK_CIRCLE);
                color = COLOR_SUCCESS;
                break;
            case FAILED:
                icon = new FontIcon(FontAwesomeSolid.TIMES_CIRCLE);
                color = COLOR_DANGER;
                break;
            case CANCELLED:
                icon = new FontIcon(FontAwesomeSolid.BAN);
                color = COLOR_WARNING;
                break;
            default:
                icon = new FontIcon(FontAwesomeSolid.CLOCK);
                color = COLOR_MUTED;
        }
        icon.setIconSize(16);
        icon.setIconColor(Color.web(color));
        return icon;
    }

    private void updateCardStyle(VBox card, OperationStatus status) {
        card.getStyleClass().removeIf(s -> s.startsWith("op-row-"));
        card.getStyleClass().add("op-row-" + status.name().toLowerCase());
    }

    private void updateSummary() {
        long running = operationManager.getRunningCount();
        long completed = operationManager.getCompletedCount();
        long failed = operationManager.getFailedCount();
        long total = operationManager.getOperations().size();

        StringBuilder sb = new StringBuilder();
        if (total == 0) {
            sb.append("No operations");
        } else {
            sb.append(total).append(" operation").append(total != 1 ? "s" : "");
            if (running > 0) sb.append(" \u2022 ").append(running).append(" running");
            if (completed > 0) sb.append(" \u2022 ").append(completed).append(" completed");
            if (failed > 0) sb.append(" \u2022 ").append(failed).append(" failed");
        }
        summaryLabel.setText(sb.toString());

        stopAllBtn.setDisable(running == 0);
        clearCompletedBtn.setDisable(completed == 0 && failed == 0);
    }

    private void confirmStopOperation(Operation operation) {
        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
        confirm.setTitle("Stop Operation");
        confirm.setHeaderText("Stop \"" + operation.getName() + "\"?");
        confirm.setContentText("This operation is currently running. Are you sure you want to stop it?");

        confirm.showAndWait().ifPresent(result -> {
            if (result == ButtonType.OK) {
                operationManager.cancelOperation(operation);
                refreshOperations();
            }
        });
    }

    private void confirmStopAll() {
        long running = operationManager.getRunningCount();
        if (running == 0) return;

        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
        confirm.setTitle("Stop All Operations");
        confirm.setHeaderText("Stop all " + running + " running operation" + (running != 1 ? "s" : "") + "?");
        confirm.setContentText("This will attempt to stop all currently running operations. Some operations may not stop immediately.");

        confirm.showAndWait().ifPresent(result -> {
            if (result == ButtonType.OK) {
                int cancelled = operationManager.cancelAllRunning();
                ToastNotification.info("Requested stop for " + cancelled + " operation(s)");
                refreshOperations();
            }
        });
    }

    private void confirmClose() {
        long running = operationManager.getRunningCount();

        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
        confirm.setTitle("Close Operations Center");
        confirm.setHeaderText("Close with " + running + " running operation" + (running != 1 ? "s" : "") + "?");
        confirm.setContentText("Operations will continue running in the background. You can reopen the Operations Center anytime.");

        ButtonType closeBtn = new ButtonType("Close", ButtonBar.ButtonData.OK_DONE);
        ButtonType stopAllCloseBtn = new ButtonType("Stop All & Close", ButtonBar.ButtonData.OTHER);
        ButtonType cancelBtn = new ButtonType("Cancel", ButtonBar.ButtonData.CANCEL_CLOSE);

        confirm.getButtonTypes().setAll(closeBtn, stopAllCloseBtn, cancelBtn);

        Optional<ButtonType> result = confirm.showAndWait();
        if (result.isPresent()) {
            if (result.get() == closeBtn) {
                closeConfirmed = true;
                cleanup();
                setResult(null);
                close();
            } else if (result.get() == stopAllCloseBtn) {
                closeConfirmed = true;
                operationManager.cancelAllRunning();
                cleanup();
                setResult(null);
                close();
            }
        }
    }

    private void startAutoRefresh() {
        refreshTimeline = new Timeline(new KeyFrame(Duration.seconds(1), e -> {
            refreshOperations();
        }));
        refreshTimeline.setCycleCount(Timeline.INDEFINITE);
        refreshTimeline.play();
    }

    private void stopAutoRefresh() {
        if (refreshTimeline != null) {
            refreshTimeline.stop();
        }
    }
}
