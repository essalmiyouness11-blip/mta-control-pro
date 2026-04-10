package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * Reusable per-target progress grid for batch operations.
 *
 * Shows a scrollable list where each row represents one operation target
 * (server, IP, domain, etc.) with:
 * - Target label
 * - Status icon (pending/running/success/failed)
 * - Progress bar (0-100%)
 * - Status message
 * - Optional retry button on failures
 *
 * Top header shows aggregate stats: Total / Done / Failed / Running / Pending.
 *
 * Usage:
 *   BatchProgressGrid<String> grid = new BatchProgressGrid<>();
 *   grid.setTargets(List.of("server-01", "server-02", "server-03"));
 *
 *   // From background work:
 *   grid.update("server-01", BatchProgressGrid.Status.RUNNING, 50, "Connecting...");
 *   grid.update("server-01", BatchProgressGrid.Status.SUCCESS, 100, "Done");
 *   grid.update("server-02", BatchProgressGrid.Status.FAILED, 0, "Connection refused");
 *
 *   // Optional retry handler
 *   grid.setOnRetry(target -> retryOperation(target));
 *
 * Updates are automatically dispatched to the FX thread.
 */
public class BatchProgressGrid<T> extends VBox {

    public enum Status {
        PENDING(AppTheme.NEUTRAL, FontAwesomeSolid.CLOCK, "Pending"),
        RUNNING(AppTheme.PRIMARY, FontAwesomeSolid.SPINNER, "Running"),
        SUCCESS(AppTheme.SUCCESS, FontAwesomeSolid.CHECK_CIRCLE, "Success"),
        FAILED(AppTheme.DANGER, FontAwesomeSolid.TIMES_CIRCLE, "Failed"),
        SKIPPED(AppTheme.NEUTRAL, FontAwesomeSolid.MINUS_CIRCLE, "Skipped");

        public final String color;
        public final FontAwesomeSolid icon;
        public final String label;

        Status(String color, FontAwesomeSolid icon, String label) {
            this.color = color;
            this.icon = icon;
            this.label = label;
        }
    }

    private final Label totalLabel = new Label("0 total");
    private final Label doneLabel = new Label("0 done");
    private final Label failedLabel = new Label("0 failed");
    private final Label runningLabel = new Label("0 running");
    private final Label pendingLabel = new Label("0 pending");
    private final ProgressBar overallProgress = new ProgressBar(0);
    private final VBox rowsContainer;
    private final Map<T, Row> rows = new HashMap<>();
    private final AtomicInteger totalCount = new AtomicInteger(0);
    private final AtomicInteger doneCount = new AtomicInteger(0);
    private final AtomicInteger failedCount = new AtomicInteger(0);
    private final AtomicInteger runningCount = new AtomicInteger(0);
    private final AtomicInteger pendingCount = new AtomicInteger(0);

    private Consumer<T> onRetry;

    public BatchProgressGrid() {
        setSpacing(0);
        setFillWidth(true);
        getStyleClass().add("card-flat");

        // ===== Header with stats =====
        HBox header = new HBox(16);
        header.setPadding(new Insets(12, 16, 12, 16));
        header.setAlignment(Pos.CENTER_LEFT);
        header.getStyleClass().add("dialog-header");

        FontIcon headerIcon = new FontIcon(FontAwesomeSolid.TASKS);
        headerIcon.setIconSize(14);
        headerIcon.setIconColor(Color.web(AppTheme.PRIMARY));

        Label title = new Label("Batch Progress");
        title.getStyleClass().add("label-section-header");

        Region headerSpacer = new Region();
        HBox.setHgrow(headerSpacer, Priority.ALWAYS);

        // Stat chips
        totalLabel.getStyleClass().addAll("chip", "chip-primary");
        doneLabel.getStyleClass().addAll("chip", "chip-success");
        failedLabel.getStyleClass().addAll("chip", "chip-danger");
        runningLabel.getStyleClass().addAll("chip", "chip-warning");
        pendingLabel.getStyleClass().add("chip");

        HBox stats = new HBox(6, totalLabel, runningLabel, doneLabel, failedLabel, pendingLabel);
        stats.setAlignment(Pos.CENTER_RIGHT);

        header.getChildren().addAll(headerIcon, title, headerSpacer, stats);

        // ===== Overall progress bar =====
        overallProgress.setMaxWidth(Double.MAX_VALUE);
        overallProgress.setPrefHeight(6);
        VBox progressWrap = new VBox(overallProgress);
        progressWrap.setPadding(new Insets(0, 16, 8, 16));

        // ===== Rows container =====
        rowsContainer = new VBox(0);
        rowsContainer.setFillWidth(true);

        ScrollPane scroll = new ScrollPane(rowsContainer);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.getStyleClass().add("scroll-transparent");
        VBox.setVgrow(scroll, Priority.ALWAYS);
        scroll.setPrefHeight(300);

        getChildren().addAll(header, progressWrap, scroll);
    }

    /**
     * Initialize the grid with a list of targets. Each target starts in PENDING state.
     */
    public void setTargets(List<T> targets) {
        Platform.runLater(() -> {
            rowsContainer.getChildren().clear();
            rows.clear();
            totalCount.set(targets.size());
            doneCount.set(0);
            failedCount.set(0);
            runningCount.set(0);
            pendingCount.set(targets.size());

            for (T target : targets) {
                Row row = new Row(target);
                rows.put(target, row);
                rowsContainer.getChildren().add(row);
            }
            refreshStats();
        });
    }

    /**
     * Update a specific target's status, progress (0-100), and message.
     * Safe to call from any thread.
     */
    public void update(T target, Status status, int progressPercent, String message) {
        Platform.runLater(() -> {
            Row row = rows.get(target);
            if (row == null) return;

            Status oldStatus = row.currentStatus;
            row.update(status, progressPercent, message);

            // Update counters when status transitions
            if (oldStatus != status) {
                decrementCounter(oldStatus);
                incrementCounter(status);
                refreshStats();
            }
        });
    }

    /**
     * Set a handler invoked when the user clicks "Retry" on a failed row.
     */
    public void setOnRetry(Consumer<T> handler) {
        this.onRetry = handler;
    }

    public void clear() {
        Platform.runLater(() -> {
            rowsContainer.getChildren().clear();
            rows.clear();
            totalCount.set(0);
            doneCount.set(0);
            failedCount.set(0);
            runningCount.set(0);
            pendingCount.set(0);
            overallProgress.setProgress(0);
            refreshStats();
        });
    }

    // ==================== Internals ====================

    private void incrementCounter(Status s) {
        switch (s) {
            case SUCCESS, SKIPPED -> doneCount.incrementAndGet();
            case FAILED -> failedCount.incrementAndGet();
            case RUNNING -> runningCount.incrementAndGet();
            case PENDING -> pendingCount.incrementAndGet();
        }
    }

    private void decrementCounter(Status s) {
        switch (s) {
            case SUCCESS, SKIPPED -> doneCount.decrementAndGet();
            case FAILED -> failedCount.decrementAndGet();
            case RUNNING -> runningCount.decrementAndGet();
            case PENDING -> pendingCount.decrementAndGet();
        }
    }

    private void refreshStats() {
        int total = totalCount.get();
        int done = doneCount.get();
        int failed = failedCount.get();
        int running = runningCount.get();
        int pending = pendingCount.get();

        totalLabel.setText(total + " total");
        doneLabel.setText(done + " done");
        failedLabel.setText(failed + " failed");
        runningLabel.setText(running + " running");
        pendingLabel.setText(pending + " pending");

        if (total > 0) {
            double pct = (double) (done + failed) / total;
            overallProgress.setProgress(pct);
        } else {
            overallProgress.setProgress(0);
        }
    }

    /**
     * Single row representing one target.
     */
    private class Row extends HBox {
        private final T target;
        private Status currentStatus = Status.PENDING;
        private final FontIcon statusIcon;
        private final ProgressBar progressBar;
        private final Label messageLabel;
        private final Button retryBtn;

        Row(T target) {
            super(10);
            this.target = target;
            setPadding(new Insets(8, 16, 8, 16));
            setAlignment(Pos.CENTER_LEFT);
            setStyle("-fx-border-color: " + AppTheme.border() + "; -fx-border-width: 0 0 1 0;");

            // Status icon
            statusIcon = new FontIcon(Status.PENDING.icon);
            statusIcon.setIconSize(14);
            statusIcon.setIconColor(Color.web(Status.PENDING.color));
            StackPane iconWrap = new StackPane(statusIcon);
            iconWrap.setMinWidth(20);

            // Target label
            Label nameLabel = new Label(target.toString());
            nameLabel.getStyleClass().add("label-form-field");
            nameLabel.setMinWidth(140);
            nameLabel.setMaxWidth(180);

            // Progress bar
            progressBar = new ProgressBar(0);
            progressBar.setMaxWidth(Double.MAX_VALUE);
            progressBar.setPrefHeight(4);
            HBox.setHgrow(progressBar, Priority.ALWAYS);

            // Message label
            messageLabel = new Label("Waiting...");
            messageLabel.getStyleClass().add("label-helper");
            messageLabel.setMinWidth(150);
            messageLabel.setMaxWidth(220);

            // Retry button (hidden by default)
            retryBtn = new Button();
            FontIcon retryIcon = new FontIcon(FontAwesomeSolid.REDO);
            retryIcon.setIconSize(10);
            retryBtn.setGraphic(retryIcon);
            retryBtn.setTooltip(new Tooltip("Retry"));
            retryBtn.getStyleClass().addAll("button", "button-icon", "button-sm");
            retryBtn.setVisible(false);
            retryBtn.setManaged(false);
            retryBtn.setOnAction(e -> {
                if (onRetry != null) {
                    BatchProgressGrid.this.update(target, Status.PENDING, 0, "Retrying...");
                    onRetry.accept(target);
                }
            });

            getChildren().addAll(iconWrap, nameLabel, progressBar, messageLabel, retryBtn);
        }

        void update(Status status, int progressPercent, String message) {
            currentStatus = status;
            statusIcon.setIconCode(status.icon);
            statusIcon.setIconColor(Color.web(status.color));
            progressBar.setProgress(Math.max(0, Math.min(100, progressPercent)) / 100.0);
            if (message != null) {
                messageLabel.setText(message);
            }

            // Show retry button only for failed
            boolean isFailed = (status == Status.FAILED);
            retryBtn.setVisible(isFailed);
            retryBtn.setManaged(isFailed);

            // Spinner rotation effect for RUNNING status (visual cue)
            if (status == Status.RUNNING) {
                if (statusIcon.getRotate() == 0) {
                    javafx.animation.RotateTransition rt = new javafx.animation.RotateTransition(
                        javafx.util.Duration.millis(1000), statusIcon);
                    rt.setByAngle(360);
                    rt.setCycleCount(javafx.animation.Animation.INDEFINITE);
                    rt.setInterpolator(javafx.animation.Interpolator.LINEAR);
                    rt.play();
                    statusIcon.setUserData(rt);
                }
            } else {
                Object ud = statusIcon.getUserData();
                if (ud instanceof javafx.animation.RotateTransition rt) {
                    rt.stop();
                    statusIcon.setRotate(0);
                    statusIcon.setUserData(null);
                }
            }
        }
    }
}
