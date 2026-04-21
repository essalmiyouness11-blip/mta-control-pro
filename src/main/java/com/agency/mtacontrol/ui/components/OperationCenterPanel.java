package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.service.OperationManager;
import com.agency.mtacontrol.ui.theme.AppTheme;
import com.agency.mtacontrol.service.OperationManager.Operation;
import com.agency.mtacontrol.service.OperationManager.OperationStatus;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Unified Operation Center panel that shows all running operations.
 * Features: progress tracking, pause/resume/cancel, expandable details, logs, ETA.
 */
public class OperationCenterPanel extends VBox {

    private static final Logger log = LoggerFactory.getLogger(OperationCenterPanel.class);

    private static OperationCenterPanel instance;

    private final VBox operationsContainer;
    private final ScrollPane scrollPane;
    private final Label headerLabel;
    private final Button toggleBtn;
    private HBox internalHeader;
    private final Map<String, OperationRow> operationRows = new LinkedHashMap<>();
    private final Timeline refreshTimeline;

    private boolean expanded = true;
    private boolean minimized = false;

    public OperationCenterPanel() {
        super(0);
        instance = this;
        setFillWidth(true);
        getStyleClass().add("op-center-panel");

        // Header (hideable via setEmbedded() when this panel is wrapped
        // inside ActivityCenterPanel so we don't show two headers).
        HBox header = new HBox(10);
        internalHeader = header;
        header.setAlignment(Pos.CENTER_LEFT);
        header.setPadding(new Insets(10, 16, 10, 16));
        header.getStyleClass().add("op-center-header");

        FontIcon icon = new FontIcon(FontAwesomeSolid.TASKS);
        icon.setIconSize(16);
        icon.setIconColor(Color.web(AppTheme.PRIMARY));

        headerLabel = new Label("Operation Center");
        headerLabel.getStyleClass().add("op-center-header");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        // Toggle button
        toggleBtn = new Button();
        toggleBtn.setGraphic(createIcon(FontAwesomeSolid.CHEVRON_DOWN, 12, AppTheme.NEUTRAL));
        toggleBtn.getStyleClass().add("op-btn-toolbar");
        toggleBtn.setOnAction(e -> toggleExpanded());

        // Clear completed button
        Button clearBtn = new Button("Clear");
        clearBtn.getStyleClass().add("op-btn-clear");
        clearBtn.setTooltip(new Tooltip("Clear completed operations"));
        clearBtn.setOnAction(e -> {
            OperationManager.getInstance().clearCompleted();
            refreshOperationsFromManager();
        });

        // Stop all button
        Button stopAllBtn = new Button("Stop All");
        stopAllBtn.getStyleClass().add("op-btn-stop-all");
        stopAllBtn.setTooltip(new Tooltip("Stop all running operations"));
        stopAllBtn.setOnAction(e -> confirmStopAll());

        // View details button (opens full dialog)
        Button viewAllBtn = new Button();
        viewAllBtn.setGraphic(createIcon(FontAwesomeSolid.EXTERNAL_LINK_ALT, 12, AppTheme.PRIMARY));
        viewAllBtn.getStyleClass().add("op-btn-toolbar");
        viewAllBtn.setTooltip(new Tooltip("Open Operations Center dialog"));
        viewAllBtn.setOnAction(e -> openOperationsCenterDialog());

        // Minimize button
        Button minimizeBtn = new Button();
        minimizeBtn.setGraphic(createIcon(FontAwesomeSolid.MINUS, 12, AppTheme.NEUTRAL));
        minimizeBtn.getStyleClass().add("op-btn-toolbar");
        minimizeBtn.setTooltip(new Tooltip("Minimize"));
        minimizeBtn.setOnAction(e -> toggleMinimized());

        header.getChildren().addAll(icon, headerLabel, spacer, clearBtn, stopAllBtn, viewAllBtn, toggleBtn, minimizeBtn);
        header.setOnMouseClicked(e -> {
            if (e.getClickCount() == 2) toggleMinimized();
        });

        // Operations container
        operationsContainer = new VBox(4);
        operationsContainer.setPadding(new Insets(8, 16, 12, 16));
        operationsContainer.setFillWidth(true);

        // Empty state
        Label emptyLabel = new Label("No active operations");
        emptyLabel.getStyleClass().add("op-empty-label");
        operationsContainer.getChildren().add(emptyLabel);

        // Wrap in ScrollPane
        scrollPane = new ScrollPane(operationsContainer);
        scrollPane.setFitToWidth(true);
        scrollPane.setStyle("-fx-background: transparent; -fx-background-color: transparent; " +
                "-fx-padding: 0; -fx-border-width: 0;");
        scrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scrollPane.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        scrollPane.setMaxHeight(300);
        scrollPane.setMinHeight(60);
        VBox.setVgrow(scrollPane, Priority.ALWAYS);

        getChildren().addAll(header, scrollPane);

        // Listener-driven updates — we no longer poll every second. Rows
        // update themselves via property listeners on their backing Operation.
        // The only periodic work is (a) pruning stale completed rows after
        // 60s and (b) ticking the ETA label for running ops. We run that
        // every 10s which is enough for both purposes.
        OperationManager.getInstance().getOperationsForCurrentUser().addListener(
                (javafx.collections.ListChangeListener<Operation>) c -> handleOperationsChanged());
        handleOperationsChanged();

        refreshTimeline = new Timeline(new KeyFrame(javafx.util.Duration.seconds(10),
                e -> pruneAndRefreshTransient()));
        refreshTimeline.setCycleCount(Animation.INDEFINITE);
        refreshTimeline.play();

        // Stop refresh timeline when removed from scene to prevent leaks
        sceneProperty().addListener((obs, oldScene, newScene) -> {
            if (newScene == null) {
                refreshTimeline.stop();
            } else {
                refreshTimeline.play();
            }
        });
    }

    private FontIcon createIcon(FontAwesomeSolid iconType, int size, String color) {
        FontIcon fi = new FontIcon(iconType);
        fi.setIconSize(size);
        fi.setIconColor(Color.web(color));
        return fi;
    }

    private void toggleExpanded() {
        expanded = !expanded;
        toggleBtn.setGraphic(createIcon(
                expanded ? FontAwesomeSolid.CHEVRON_DOWN : FontAwesomeSolid.CHEVRON_UP,
                12, AppTheme.NEUTRAL));

        if (expanded) {
            // Show content first, then animate height from 0 to target
            scrollPane.setVisible(true);
            scrollPane.setManaged(true);
            scrollPane.setMaxHeight(0);
            scrollPane.setMinHeight(0);

            javafx.animation.Timeline timeline = new javafx.animation.Timeline(
                new javafx.animation.KeyFrame(javafx.util.Duration.millis(200),
                    new javafx.animation.KeyValue(scrollPane.maxHeightProperty(), 300, javafx.animation.Interpolator.EASE_BOTH),
                    new javafx.animation.KeyValue(scrollPane.minHeightProperty(), 60, javafx.animation.Interpolator.EASE_BOTH))
            );
            timeline.play();
        } else {
            // Animate height to 0, then hide
            javafx.animation.Timeline timeline = new javafx.animation.Timeline(
                new javafx.animation.KeyFrame(javafx.util.Duration.millis(200),
                    new javafx.animation.KeyValue(scrollPane.maxHeightProperty(), 0, javafx.animation.Interpolator.EASE_BOTH),
                    new javafx.animation.KeyValue(scrollPane.minHeightProperty(), 0, javafx.animation.Interpolator.EASE_BOTH))
            );
            timeline.setOnFinished(e -> {
                scrollPane.setVisible(false);
                scrollPane.setManaged(false);
            });
            timeline.play();
        }
    }

    private void toggleMinimized() {
        minimized = !minimized;
        if (minimized) {
            scrollPane.setVisible(false);
            scrollPane.setManaged(false);
            setPrefHeight(40);
            setMaxHeight(40);
        } else {
            scrollPane.setVisible(expanded);
            scrollPane.setManaged(expanded);
            setPrefHeight(USE_COMPUTED_SIZE);
            setMaxHeight(USE_COMPUTED_SIZE);
        }
    }

    private void refreshOperationsFromManager() {
        try {
            List<Operation> operations = new ArrayList<>(OperationManager.getInstance().getOperationsForCurrentUser());
            refreshOperations(operations);
        } catch (Exception e) {
            log.debug("Error refreshing operations panel", e);
        }
    }

    /** Called when the OperationManager list mutates (add/remove/reset). */
    private void handleOperationsChanged() {
        refreshOperationsFromManager();
    }

    /** Periodic tick: remove completed rows older than 60s and refresh ETA/duration
     *  text on any still-running rows. Much cheaper than a 1-second full rebuild. */
    private void pruneAndRefreshTransient() {
        try {
            List<Operation> operations = new ArrayList<>(OperationManager.getInstance().getOperationsForCurrentUser());
            boolean listChanged = false;
            java.util.Iterator<Map.Entry<String, OperationRow>> it = operationRows.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<String, OperationRow> entry = it.next();
                Operation op = operations.stream().filter(o -> o.getId().equals(entry.getKey())).findFirst().orElse(null);
                if (op == null) continue;
                if ((op.getStatus() == OperationStatus.COMPLETED
                        || op.getStatus() == OperationStatus.FAILED
                        || op.getStatus() == OperationStatus.CANCELLED)
                        && op.getEndTime() != null
                        && Duration.between(op.getEndTime(), LocalDateTime.now()).toSeconds() > 60) {
                    operationsContainer.getChildren().remove(entry.getValue());
                    it.remove();
                    listChanged = true;
                }
            }
            // Update duration/ETA labels on running rows without rebuilding.
            for (OperationRow row : operationRows.values()) row.tick();
            if (listChanged && operationRows.isEmpty()) {
                refreshOperationsFromManager(); // re-render empty state
            }
            // Always keep the header active-count fresh.
            long active = operations.stream()
                    .filter(op -> op.getStatus() == OperationStatus.RUNNING
                            || op.getStatus() == OperationStatus.PENDING)
                    .count();
            headerLabel.setText("Operation Center" + (active > 0 ? " (" + active + " active)" : ""));
        } catch (Exception ignored) {}
    }

    private void refreshOperations(List<Operation> operations) {
        // Update header count
        long activeCount = operations.stream()
                .filter(op -> op.getStatus() == OperationStatus.RUNNING || op.getStatus() == OperationStatus.PENDING)
                .count();
        headerLabel.setText("Operation Center" + (activeCount > 0 ? " (" + activeCount + " active)" : ""));

        // Remove rows for operations no longer in the list
        Set<String> currentIds = new HashSet<>();
        for (Operation op : operations) {
            currentIds.add(op.getId());
        }
        operationRows.entrySet().removeIf(entry -> {
            if (!currentIds.contains(entry.getKey())) {
                operationsContainer.getChildren().remove(entry.getValue());
                return true;
            }
            return false;
        });

        // Update or add rows
        boolean hasOperations = false;
        for (Operation op : operations) {
            // Skip completed operations older than 60 seconds
            if (op.getStatus() == OperationStatus.COMPLETED || op.getStatus() == OperationStatus.FAILED
                    || op.getStatus() == OperationStatus.CANCELLED) {
                if (op.getEndTime() != null) {
                    Duration age = Duration.between(op.getEndTime(), LocalDateTime.now());
                    if (age.toSeconds() > 60) continue;
                }
            }

            hasOperations = true;
            OperationRow row = operationRows.get(op.getId());
            if (row == null) {
                row = new OperationRow(op);
                operationRows.put(op.getId(), row);
                operationsContainer.getChildren().removeIf(n -> n instanceof Label &&
                        ((Label) n).getText().contains("No active"));
                operationsContainer.getChildren().add(row);
            } else {
                row.update(op);
            }
        }

        // Show empty state if no operations
        if (!hasOperations && operationsContainer.getChildren().isEmpty()) {
            Label emptyLabel = new Label("No active operations");
            emptyLabel.getStyleClass().add("op-empty-label");
            operationsContainer.getChildren().add(emptyLabel);
        }
    }

    public void shutdown() {
        refreshTimeline.stop();
    }

    private void confirmStopAll() {
        long running = OperationManager.getInstance().getRunningCount();
        if (running == 0) {
            ToastNotification.info("No operations running");
            return;
        }
        boolean confirmed = DialogUtils.showDangerConfirmation(
                "Stop All Operations",
                "Stop all " + running + " running operation" + (running != 1 ? "s" : "") + "?",
                "This will attempt to stop all currently running operations. Some operations may not stop immediately.",
                "Stop All");
        if (confirmed) {
            int cancelled = OperationManager.getInstance().cancelAllRunning();
            ToastNotification.info("Requested stop for " + cancelled + " operation(s)");
            refreshOperationsFromManager();
        }
    }

    private void openOperationsCenterDialog() {
        OperationsCenterDialog dialog = new OperationsCenterDialog();
        dialog.show();
    }

    public static boolean hasRunningOperations() {
        return OperationManager.getInstance().hasRunningOperations();
    }

    public static boolean confirmAppClose() {
        if (!hasRunningOperations()) return true;

        long running = OperationManager.getInstance().getRunningCount();
        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
        confirm.setTitle("Close Application");
        confirm.setHeaderText("Close with " + running + " running operation" + (running != 1 ? "s" : "") + "?");
        confirm.setContentText("There are active operations in progress. Closing will stop all operations.");

        ButtonType closeBtn = new ButtonType("Close Anyway", ButtonBar.ButtonData.OK_DONE);
        ButtonType stopThenClose = new ButtonType("Stop All & Close", ButtonBar.ButtonData.OTHER);
        ButtonType cancelBtn = new ButtonType("Cancel", ButtonBar.ButtonData.CANCEL_CLOSE);
        confirm.getButtonTypes().setAll(closeBtn, stopThenClose, cancelBtn);

        var result = confirm.showAndWait();
        if (result.isPresent()) {
            if (result.get() == closeBtn) return true;
            if (result.get() == stopThenClose) {
                OperationManager.getInstance().cancelAllRunning();
                return true;
            }
        }
        return false;
    }

    /**
     * Switch the panel to "embedded" mode, hiding its own header bar and
     * shrinking padding so it fits cleanly inside a parent container (e.g.
     * the ActivityCenterPanel's Active tab). The panel's content rendering
     * (operations list, progress, per-row actions) is unchanged.
     */
    public void setEmbedded(boolean embedded) {
        if (internalHeader != null) {
            internalHeader.setVisible(!embedded);
            internalHeader.setManaged(!embedded);
        }
        if (embedded) {
            // When embedded, always show the content area — the outer
            // panel owns expand/collapse semantics.
            scrollPane.setVisible(true);
            scrollPane.setManaged(true);
            scrollPane.setMaxHeight(Double.MAX_VALUE);
            scrollPane.setMinHeight(0);
            setMaxHeight(Double.MAX_VALUE);
            setPrefHeight(javafx.scene.layout.Region.USE_COMPUTED_SIZE);
            expanded = true;
            minimized = false;
        }
    }

    public static void expandPanel() {
        // Legacy entry point — now routes through ActivityCenterPanel so all
        // existing callers (IPRenewalWizard, ElasticIP dialogs, GlobalStatusBar,
        // etc.) open the unified dock on the Active tab automatically.
        try {
            ActivityCenterPanel.show("active");
        } catch (Exception ignored) {}

        // Also keep the legacy internal expand/minimize working in case the
        // panel is embedded somewhere outside the Activity Center.
        if (instance == null) return;
        Platform.runLater(() -> {
            if (instance.minimized) instance.toggleMinimized();
            if (!instance.expanded) instance.toggleExpanded();
        });
    }

    // ========================== OperationRow ==========================

    /**
     * Professional operation row with type badge, ETA, item progress, pause/resume.
     */
    private class OperationRow extends VBox {
        private final Operation op;
        private final Label nameLabel;
        private final Label messageLabel;
        private final Label statusLabel;
        private final Label etaLabel;
        private final Label itemsLabel;
        private final Label typeBadge;
        private final ProgressBar progressBar;
        private final Label progressText;
        private final Button cancelBtn;
        private final Button pauseBtn;
        private final Button resumeBtn;
        private final Button viewErrorsBtn;
        private final FontIcon statusIcon;

        private final VBox detailsBox;

        public OperationRow(Operation op) {
            super(4);
            this.op = op;
            getStyleClass().addAll("op-row", getStatusStyleClass(op.getStatus()));

            // === Top Row: status icon | name + type badge | progress | actions ===
            HBox topRow = new HBox(8);
            topRow.setAlignment(Pos.CENTER_LEFT);

            // Status icon
            statusIcon = new FontIcon(FontAwesomeSolid.SPINNER);
            statusIcon.setIconSize(14);
            statusIcon.setIconColor(Color.web(AppTheme.PRIMARY));

            // Info section: name, type badge, message
            VBox infoBox = new VBox(2);
            HBox.setHgrow(infoBox, Priority.ALWAYS);

            HBox nameRow = new HBox(8);
            nameRow.setAlignment(Pos.CENTER_LEFT);

            nameLabel = new Label(op.getName());
            nameLabel.getStyleClass().add("op-name");
            nameLabel.setMaxWidth(300);

            typeBadge = new Label(op.getType().getDisplayName());
            typeBadge.getStyleClass().add("op-type-badge");
            typeBadge.setStyle("-fx-background-color: " + op.getType().getColor() + ";");

            nameRow.getChildren().addAll(nameLabel, typeBadge);

            messageLabel = new Label("");
            messageLabel.getStyleClass().add("op-message");
            messageLabel.setWrapText(true);
            messageLabel.setMaxWidth(Double.MAX_VALUE);
            messageLabel.setVisible(false);
            messageLabel.setManaged(false);

            HBox statusRow = new HBox(8);
            statusRow.setAlignment(Pos.CENTER_LEFT);

            statusLabel = new Label(op.getStatus().toString());
            statusLabel.getStyleClass().add("op-status-text");

            etaLabel = new Label();
            etaLabel.getStyleClass().add("op-eta");
            etaLabel.setVisible(false);
            etaLabel.setManaged(false);

            statusRow.getChildren().addAll(statusLabel, etaLabel);

            infoBox.getChildren().addAll(nameRow, messageLabel, statusRow);

            // Progress section
            VBox progressBox = new VBox(2);
            progressBox.setAlignment(Pos.CENTER_RIGHT);
            progressBox.setMinWidth(140);

            progressBar = new ProgressBar(op.getProgress() / 100.0);
            progressBar.setPrefWidth(140);
            progressBar.setPrefHeight(8);
            progressBar.getStyleClass().add("op-progress-running");

            HBox progressInfoRow = new HBox(6);
            progressInfoRow.setAlignment(Pos.CENTER_RIGHT);

            itemsLabel = new Label();
            itemsLabel.getStyleClass().add("op-items-text");

            progressText = new Label(formatProgressText(op));
            progressText.getStyleClass().add("op-progress-text");

            progressInfoRow.getChildren().addAll(itemsLabel, progressText);

            progressBox.getChildren().addAll(progressBar, progressInfoRow);

            // View Errors button
            viewErrorsBtn = new Button("Errors");
            viewErrorsBtn.setGraphic(createIcon(FontAwesomeSolid.EXCLAMATION_TRIANGLE, 10, AppTheme.TEXT_INVERSE));
            viewErrorsBtn.setStyle("-fx-background-color: " + AppTheme.DANGER + "; -fx-text-fill: white; " +
                    "-fx-font-size: 10px; -fx-padding: 4 8; -fx-background-radius: 4; -fx-cursor: hand;");
            viewErrorsBtn.setTooltip(new Tooltip("View error details"));
            viewErrorsBtn.setVisible(false);
            viewErrorsBtn.setManaged(false);
            viewErrorsBtn.setOnAction(e -> OperationDetailsView.showErrors(op));

            // Action buttons
            HBox actionBtns = new HBox(2);
            actionBtns.setAlignment(Pos.CENTER);

            pauseBtn = new Button();
            pauseBtn.setGraphic(createIcon(FontAwesomeSolid.PAUSE, 10, AppTheme.WARNING));
            pauseBtn.getStyleClass().add("op-btn-action");
            pauseBtn.setTooltip(new Tooltip("Pause"));
            pauseBtn.setVisible(false);
            pauseBtn.setManaged(false);
            pauseBtn.setOnAction(e -> OperationManager.getInstance().pauseOperation(op.getId()));

            resumeBtn = new Button();
            resumeBtn.setGraphic(createIcon(FontAwesomeSolid.PLAY, 10, AppTheme.SUCCESS));
            resumeBtn.getStyleClass().add("op-btn-action");
            resumeBtn.setTooltip(new Tooltip("Resume"));
            resumeBtn.setVisible(false);
            resumeBtn.setManaged(false);
            resumeBtn.setOnAction(e -> OperationManager.getInstance().resumeOperation(op.getId()));

            cancelBtn = new Button();
            cancelBtn.setGraphic(createIcon(FontAwesomeSolid.TIMES, 10, AppTheme.DANGER));
            cancelBtn.getStyleClass().add("op-btn-action");
            cancelBtn.setTooltip(new Tooltip("Cancel"));
            cancelBtn.setOnAction(e -> {
                try {
                    OperationManager.getInstance().cancelOperation(op.getId());
                } catch (Exception ex) {
                    log.debug("Error cancelling operation", ex);
                }
            });

            actionBtns.getChildren().addAll(pauseBtn, resumeBtn, cancelBtn);

            topRow.getChildren().addAll(statusIcon, infoBox, progressBox, viewErrorsBtn, actionBtns);

            // Details box (initially hidden, shown on double-click)
            detailsBox = new VBox(4);
            detailsBox.setPadding(new Insets(8, 0, 0, 24));
            detailsBox.setVisible(false);
            detailsBox.setManaged(false);

            getChildren().addAll(topRow, detailsBox);

            // Double-click to open full details view
            topRow.setOnMouseClicked(e -> {
                if (e.getClickCount() == 2) {
                    OperationDetailsView.show(op);
                }
            });

            // Live property bindings — row reacts to status/progress/message/eta/errors
            // changes immediately instead of waiting for the outer panel to poll.
            javafx.beans.value.ChangeListener<Object> rerun = (obs, o, n) -> update(op);
            op.statusProperty().addListener(rerun);
            op.progressProperty().addListener(rerun);
            op.messageProperty().addListener(rerun);
            op.etaProperty().addListener(rerun);
            op.errorCountProperty().addListener(rerun);
            if (op.cancellableProperty() != null) op.cancellableProperty().addListener(rerun);

            update(op);
        }

        /** Cheap label refresh called every 10s for running ops — updates the
         *  "elapsed 1m 32s" duration text without touching progress/status. */
        public void tick() {
            if (op == null) return;
            if (op.isRunning() || op.getStatus() == OperationStatus.PENDING
                    || op.getStatus() == OperationStatus.PAUSED) {
                statusLabel.setText(formatStatus(op));
            }
        }

        public void update(Operation op) {
            nameLabel.setText(op.getName());
            statusLabel.setText(formatStatus(op));

            // Message/phase
            String msg = op.getMessage();
            if (msg != null && !msg.isEmpty()) {
                messageLabel.setText(msg);
                messageLabel.setVisible(true);
                messageLabel.setManaged(true);
            } else {
                messageLabel.setVisible(false);
                messageLabel.setManaged(false);
            }

            // Progress
            double progress = op.getProgress();
            progressBar.setProgress(progress >= 0 ? progress / 100.0 : -1);
            progressText.setText(formatProgressText(op));

            // Item progress (e.g., "36/60")
            if (op.getTotalItems() > 0) {
                itemsLabel.setText(op.getProcessedItems() + "/" + op.getTotalItems());
                itemsLabel.setVisible(true);
                itemsLabel.setManaged(true);
            } else {
                itemsLabel.setVisible(false);
                itemsLabel.setManaged(false);
            }

            // ETA
            String eta = op.getEta();
            if (eta != null && !eta.isEmpty() && op.isRunning()) {
                etaLabel.setText(eta);
                etaLabel.setVisible(true);
                etaLabel.setManaged(true);
            } else {
                etaLabel.setVisible(false);
                etaLabel.setManaged(false);
            }

            // Update status icon, progress bar color, and row style
            updateStatusVisuals(op);

            // Pause/Resume visibility
            pauseBtn.setVisible(op.canPause());
            pauseBtn.setManaged(op.canPause());
            resumeBtn.setVisible(op.canResume());
            resumeBtn.setManaged(op.canResume());

            // Cancel button visibility
            boolean canStop = op.canCancel() || op.canResume();
            cancelBtn.setVisible(canStop);
            cancelBtn.setManaged(canStop);

            // Error button
            boolean hasErrors = op.hasErrors();
            viewErrorsBtn.setVisible(hasErrors);
            viewErrorsBtn.setManaged(hasErrors);
            if (hasErrors) {
                viewErrorsBtn.setText(op.getErrorCount() + " Error" + (op.getErrorCount() > 1 ? "s" : ""));
            }
        }

        private void updateStatusVisuals(Operation op) {
            OperationStatus status = op.getStatus();

            // Update row border style class
            getStyleClass().removeIf(s -> s.startsWith("op-row-"));
            getStyleClass().add(getStatusStyleClass(status));

            // Update progress bar style class
            progressBar.getStyleClass().removeIf(s -> s.startsWith("op-progress-"));
            progressBar.getStyleClass().add("op-progress-" + status.name().toLowerCase());

            // Update status icon
            switch (status) {
                case RUNNING -> {
                    statusIcon.setIconCode(FontAwesomeSolid.SPINNER);
                    statusIcon.setIconColor(Color.web(AppTheme.PRIMARY));
                }
                case PENDING -> {
                    statusIcon.setIconCode(FontAwesomeSolid.CLOCK);
                    statusIcon.setIconColor(Color.web(AppTheme.NEUTRAL));
                }
                case PAUSED -> {
                    statusIcon.setIconCode(FontAwesomeSolid.PAUSE_CIRCLE);
                    statusIcon.setIconColor(Color.web(AppTheme.WARNING));
                }
                case COMPLETED -> {
                    statusIcon.setIconCode(FontAwesomeSolid.CHECK_CIRCLE);
                    statusIcon.setIconColor(Color.web(AppTheme.SUCCESS));
                }
                case FAILED -> {
                    statusIcon.setIconCode(FontAwesomeSolid.TIMES_CIRCLE);
                    statusIcon.setIconColor(Color.web(AppTheme.DANGER));
                }
                case CANCELLED -> {
                    statusIcon.setIconCode(FontAwesomeSolid.BAN);
                    statusIcon.setIconColor(Color.web(AppTheme.NEUTRAL));
                }
            }
        }

        private String getStatusStyleClass(OperationStatus status) {
            return "op-row-" + status.name().toLowerCase();
        }

        private String formatProgressText(Operation op) {
            double progress = op.getProgress();
            if (progress < 0) return "";
            return String.format("%.0f%%", progress);
        }

        private String formatStatus(Operation op) {
            StringBuilder sb = new StringBuilder(op.getStatus().getDisplayName());
            if (op.getStartTime() != null) {
                Duration elapsed = Duration.between(op.getStartTime(),
                        op.getEndTime() != null ? op.getEndTime() : LocalDateTime.now());
                sb.append(" \u2022 ").append(formatDuration(elapsed));
            }
            if (op.getErrorCount() > 0) {
                sb.append(" \u2022 ").append(op.getErrorCount()).append(" error(s)");
            }
            return sb.toString();
        }

        private String formatDuration(Duration duration) {
            long seconds = duration.getSeconds();
            if (seconds < 60) return seconds + "s";
            if (seconds < 3600) return (seconds / 60) + "m " + (seconds % 60) + "s";
            return (seconds / 3600) + "h " + ((seconds % 3600) / 60) + "m";
        }
    }
}
