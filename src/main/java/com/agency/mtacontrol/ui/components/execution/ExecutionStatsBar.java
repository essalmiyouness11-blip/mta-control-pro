package com.agency.mtacontrol.ui.components.execution;

import com.agency.mtacontrol.service.OperationManager;
import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.layout.*;
import javafx.util.Duration;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Live statistics bar showing execution metrics in a horizontal row of cards.
 * Updates in real-time during execution.
 */
public class ExecutionStatsBar extends VBox {

    private static final String KEY_TOTAL = "total";
    private static final String KEY_SUCCESS = "success";
    private static final String KEY_FAILED = "failed";
    private static final String KEY_PENDING = "pending";
    private static final String KEY_ELAPSED = "elapsed";
    private static final String KEY_ETA = "eta";

    private final Map<String, StatCard> cards = new LinkedHashMap<>();
    private final HBox cardsRow = new HBox(8);
    private final HBox progressBar = new HBox(0);
    private final Region successSegment = new Region();
    private final Region failedSegment = new Region();
    private final Region pendingSegment = new Region();
    private final Label percentLabel = new Label("");
    private Timeline elapsedTimer;
    private LocalDateTime startTime;
    private int trackedTotal = 0;
    private int trackedCompleted = 0;
    private int trackedFailed = 0;

    public ExecutionStatsBar() {
        getStyleClass().add("execution-stats-bar");
        setSpacing(6);
        setAlignment(Pos.CENTER_LEFT);
        setPadding(new Insets(8, 0, 4, 0));

        cardsRow.setAlignment(Pos.CENTER_LEFT);

        // Segmented progress bar (green + red + grey)
        successSegment.setStyle("-fx-background-color: " + AppTheme.SUCCESS + "; -fx-background-radius: 4 0 0 4;");
        successSegment.setMinHeight(6);
        successSegment.setMaxHeight(6);
        successSegment.setPrefWidth(0);

        failedSegment.setStyle("-fx-background-color: " + AppTheme.DANGER + ";");
        failedSegment.setMinHeight(6);
        failedSegment.setMaxHeight(6);
        failedSegment.setPrefWidth(0);

        pendingSegment.setStyle("-fx-background-color: " + AppTheme.border() + "; -fx-background-radius: 0 4 4 0;");
        pendingSegment.setMinHeight(6);
        pendingSegment.setMaxHeight(6);
        HBox.setHgrow(pendingSegment, Priority.ALWAYS);

        progressBar.getChildren().addAll(successSegment, failedSegment, pendingSegment);
        progressBar.setStyle("-fx-background-color: " + AppTheme.bgSecondary() + "; -fx-background-radius: 4;");
        progressBar.setMinHeight(6);
        progressBar.setMaxHeight(6);

        percentLabel.setStyle("-fx-font-size: 10px; -fx-text-fill: " + AppTheme.textTertiary() + "; -fx-font-weight: 600;");

        HBox progressRow = new HBox(8, progressBar, percentLabel);
        progressRow.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(progressBar, Priority.ALWAYS);

        getChildren().addAll(cardsRow, progressRow);
    }

    /**
     * Create a standard execution stats bar with: Total, Success, Failed, Pending, Elapsed, ETA.
     */
    public static ExecutionStatsBar createStandard() {
        ExecutionStatsBar bar = new ExecutionStatsBar();
        bar.addStat(KEY_TOTAL, "Total", "0", AppTheme.PRIMARY);
        bar.addStat(KEY_SUCCESS, "Success", "0", AppTheme.SUCCESS);
        bar.addStat(KEY_FAILED, "Failed", "0", AppTheme.DANGER);
        bar.addStat(KEY_PENDING, "Pending", "0", AppTheme.NEUTRAL);
        bar.addStat(KEY_ELAPSED, "Elapsed", "0:00", AppTheme.INFO);
        bar.addStat(KEY_ETA, "ETA", "--", AppTheme.WARNING);
        return bar;
    }

    /**
     * Add a stat card to the bar.
     */
    public void addStat(String key, String label, String initialValue, String color) {
        StatCard card = new StatCard(label, initialValue, color);
        cards.put(key, card);
        HBox.setHgrow(card, Priority.ALWAYS);
        cardsRow.getChildren().add(card);
    }

    // --- Update API ---

    public void updateStat(String key, String value) {
        StatCard card = cards.get(key);
        if (card != null) {
            Platform.runLater(() -> card.setValue(value));
        }
    }

    public void updateStat(String key, int value) {
        updateStat(key, String.valueOf(value));
    }

    public void setTotal(int total) { this.trackedTotal = total; updateStat(KEY_TOTAL, total); updateProgressBar(); }
    public void setSuccess(int success) { this.trackedCompleted = success; updateStat(KEY_SUCCESS, success); updateProgressBar(); }
    public void setFailed(int failed) { this.trackedFailed = failed; updateStat(KEY_FAILED, failed); updateProgressBar(); }
    public void setPending(int pending) { updateStat(KEY_PENDING, pending); updateProgressBar(); }

    private void updateProgressBar() {
        Platform.runLater(() -> {
            if (trackedTotal <= 0) {
                percentLabel.setText("");
                return;
            }
            double successPct = (double) trackedCompleted / trackedTotal;
            double failedPct = (double) trackedFailed / trackedTotal;
            double totalWidth = progressBar.getWidth() > 0 ? progressBar.getWidth() : 400;

            successSegment.setPrefWidth(totalWidth * successPct);
            failedSegment.setPrefWidth(totalWidth * failedPct);

            int pct = (int) ((trackedCompleted + trackedFailed) * 100.0 / trackedTotal);
            percentLabel.setText(pct + "%");
        });
    }
    public void setElapsed(String elapsed) { updateStat(KEY_ELAPSED, elapsed); }
    public void setEta(String eta) { updateStat(KEY_ETA, eta); }

    /**
     * Start the elapsed time timer.
     */
    public void startTimer() {
        startTime = LocalDateTime.now();
        if (elapsedTimer != null) elapsedTimer.stop();
        elapsedTimer = new Timeline(new KeyFrame(Duration.seconds(1), e -> {
            if (startTime != null) {
                long elapsedSeconds = ChronoUnit.SECONDS.between(startTime, LocalDateTime.now());
                setElapsed(formatTime(elapsedSeconds));

                // Calculate ETA based on completion rate
                if (trackedCompleted > 0 && trackedTotal > trackedCompleted) {
                    double rate = (double) trackedCompleted / elapsedSeconds;
                    long remainingItems = trackedTotal - trackedCompleted;
                    long etaSeconds = (long) (remainingItems / rate);
                    setEta(formatTime(etaSeconds));
                } else if (trackedTotal > 0 && trackedCompleted == 0) {
                    setEta("calculating...");
                }
            }
        }));
        elapsedTimer.setCycleCount(Timeline.INDEFINITE);
        elapsedTimer.play();
    }

    /**
     * Stop the elapsed time timer.
     */
    public void stopTimer() {
        if (elapsedTimer != null) {
            elapsedTimer.stop();
            elapsedTimer = null;
        }
    }

    /**
     * Reset all stats to initial values.
     */
    public void reset() {
        stopTimer();
        startTime = null;
        trackedTotal = 0;
        trackedCompleted = 0;
        setTotal(0);
        setSuccess(0);
        setFailed(0);
        setPending(0);
        setElapsed("0:00");
        setEta("--");
    }

    /**
     * Bind to an OperationManager.Operation for automatic updates.
     */
    public void bindToOperation(OperationManager.Operation operation) {
        if (operation == null) return;

        operation.progressProperty().addListener((obs, old, val) -> {
            String eta = operation.getEta();
            if (eta != null && !eta.isEmpty()) {
                setEta(eta);
            }
        });

        operation.errorCountProperty().addListener((obs, old, val) -> {
            setFailed(val.intValue());
        });
    }

    private static String formatTime(long totalSeconds) {
        long hours = totalSeconds / 3600;
        long minutes = (totalSeconds % 3600) / 60;
        long seconds = totalSeconds % 60;
        if (hours > 0) {
            return String.format("%d:%02d:%02d", hours, minutes, seconds);
        }
        return String.format("%d:%02d", minutes, seconds);
    }

    // --- StatCard ---

    private static class StatCard extends VBox {
        private final Label valueLabel;
        private final Label titleLabel;

        StatCard(String title, String initialValue, String accentColor) {
            getStyleClass().add("exec-stat-card");
            setAlignment(Pos.CENTER);
            setPadding(new Insets(8, 12, 8, 12));
            setMinWidth(70);
            setStyle(
                "-fx-background-color: " + AppTheme.surface() + ";" +
                "-fx-border-color: " + AppTheme.border() + ";" +
                "-fx-border-radius: 8;" +
                "-fx-background-radius: 8;" +
                "-fx-border-width: 1;" +
                "-fx-border-style: solid none solid solid;" + // left border accent
                "-fx-effect: " + AppTheme.SHADOW_SM + ";"
            );

            // Left accent border
            setStyle(getStyle() + "-fx-border-color: " + accentColor + " " + AppTheme.border() + " " + AppTheme.border() + " " + accentColor + ";" +
                     "-fx-border-width: 1 1 1 3;");

            valueLabel = new Label(initialValue);
            valueLabel.setStyle(
                "-fx-font-size: 18px;" +
                "-fx-font-weight: 600;" +
                "-fx-text-fill: " + AppTheme.textPrimary() + ";"
            );

            titleLabel = new Label(title);
            titleLabel.setStyle(
                "-fx-font-size: 10px;" +
                "-fx-text-fill: " + AppTheme.textSecondary() + ";" +
                "-fx-font-weight: normal;"
            );

            getChildren().addAll(valueLabel, titleLabel);
        }

        void setValue(String value) {
            valueLabel.setText(value);
        }
    }
}
