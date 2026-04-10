package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.util.Duration;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Reusable modal progress dialog with title, status message, progress bar,
 * cancel button, and live time-elapsed / ETA labels.
 *
 * Use cases:
 * - Long-running batch operations (IP renewal, bulk DKIM, etc.)
 * - File downloads / uploads
 * - SSH/network operations with multiple steps
 *
 * Features:
 * - Determinate (0..1 progress) or indeterminate (-1) modes
 * - Optional cancel button (sets cancelled flag for the worker to check)
 * - Live elapsed time + ETA based on progress rate
 * - Auto-closes when progress reaches 1.0 (configurable)
 * - Updates are thread-safe (auto-dispatched to FX thread)
 *
 * Usage:
 *   ProgressDialog progress = new ProgressDialog(owner, "Renewing IPs",
 *       "Releasing old addresses...");
 *   progress.start();
 *
 *   // From background thread:
 *   progress.setStatus("Allocating new addresses...");
 *   progress.setProgress(0.5);
 *
 *   if (progress.isCancelled()) return;
 *
 *   progress.setStatus("Verifying DNS propagation...");
 *   progress.setProgress(1.0); // auto-closes
 */
public class ProgressDialog extends Stage {

    private final Label titleLabel;
    private final Label statusLabel;
    private final ProgressBar progressBar;
    private final Label percentLabel;
    private final Label elapsedLabel;
    private final Label etaLabel;
    private final Button cancelBtn;
    private final AtomicBoolean cancelled = new AtomicBoolean(false);
    private LocalDateTime startTime;
    private Timeline elapsedTimer;
    private boolean autoCloseOnComplete = true;
    private double currentProgress = 0;

    public ProgressDialog(Stage owner, String title, String initialStatus) {
        if (owner != null) initOwner(owner);
        initModality(Modality.APPLICATION_MODAL);
        initStyle(StageStyle.TRANSPARENT);
        setTitle(title);
        setResizable(false);

        // Card layout
        VBox card = new VBox(0);
        card.setMinWidth(440);
        card.setMaxWidth(440);
        card.getStyleClass().add("bg-surface");
        card.setStyle("-fx-background-radius: 12; -fx-effect: dropshadow(gaussian, rgba(0,0,0,0.4), 30, 0, 0, 6);");

        // ===== Header =====
        HBox header = new HBox(12);
        header.setPadding(new Insets(20, 24, 12, 24));
        header.setAlignment(Pos.CENTER_LEFT);

        FontIcon icon = new FontIcon(FontAwesomeSolid.SPINNER);
        icon.setIconSize(20);
        icon.setIconColor(Color.web(AppTheme.PRIMARY));
        // Spin the icon while running
        javafx.animation.RotateTransition spin = new javafx.animation.RotateTransition(Duration.millis(1500), icon);
        spin.setByAngle(360);
        spin.setCycleCount(Animation.INDEFINITE);
        spin.setInterpolator(javafx.animation.Interpolator.LINEAR);
        spin.play();

        titleLabel = new Label(title);
        titleLabel.getStyleClass().add("label-subtitle");

        header.getChildren().addAll(icon, titleLabel);

        // ===== Body =====
        VBox body = new VBox(10);
        body.setPadding(new Insets(0, 24, 12, 24));

        statusLabel = new Label(initialStatus != null ? initialStatus : "Working...");
        statusLabel.getStyleClass().add("label-body");
        statusLabel.setWrapText(true);
        statusLabel.setMaxWidth(380);

        progressBar = new ProgressBar(0);
        progressBar.setMaxWidth(Double.MAX_VALUE);
        progressBar.setPrefHeight(8);

        HBox metaRow = new HBox(8);
        metaRow.setAlignment(Pos.CENTER_LEFT);

        elapsedLabel = new Label("Elapsed 0s");
        elapsedLabel.getStyleClass().add("label-helper");

        Region metaSpacer = new Region();
        HBox.setHgrow(metaSpacer, Priority.ALWAYS);

        percentLabel = new Label("0%");
        percentLabel.getStyleClass().add("label-helper");

        etaLabel = new Label("");
        etaLabel.getStyleClass().add("label-helper");
        etaLabel.setVisible(false);
        etaLabel.setManaged(false);

        metaRow.getChildren().addAll(elapsedLabel, etaLabel, metaSpacer, percentLabel);

        body.getChildren().addAll(statusLabel, progressBar, metaRow);

        // ===== Footer =====
        HBox footer = new HBox();
        footer.setPadding(new Insets(8, 24, 20, 24));
        footer.setAlignment(Pos.CENTER_RIGHT);

        cancelBtn = new Button("Cancel");
        cancelBtn.getStyleClass().addAll("button", "button-ghost");
        cancelBtn.setOnAction(e -> {
            cancelled.set(true);
            cancelBtn.setText("Cancelling...");
            cancelBtn.setDisable(true);
            statusLabel.setText("Cancelling...");
        });

        footer.getChildren().add(cancelBtn);

        card.getChildren().addAll(header, body, footer);

        // Wrap in scrim
        StackPane scrim = new StackPane(card);
        scrim.setStyle("-fx-background-color: rgba(0, 0, 0, 0.5);");
        scrim.setPrefSize(640, 360);

        Scene scene = new Scene(scrim, 640, 360);
        scene.setFill(Color.TRANSPARENT);

        try {
            com.agency.mtacontrol.ui.ThemeManager.getInstance().applyThemeToScene(scene);
        } catch (Exception ignored) {}

        setScene(scene);
        sizeToScene();
    }

    /**
     * Show the dialog and start the elapsed-time counter.
     * Use this instead of calling show() directly.
     */
    public void start() {
        startTime = LocalDateTime.now();

        // Start elapsed timer
        elapsedTimer = new Timeline(new KeyFrame(Duration.seconds(1), e -> updateElapsed()));
        elapsedTimer.setCycleCount(Animation.INDEFINITE);
        elapsedTimer.play();

        // Stop timer automatically when the window is hidden (any path)
        setOnHidden(e -> {
            if (elapsedTimer != null) {
                elapsedTimer.stop();
                elapsedTimer = null;
            }
        });

        show();
        if (getOwner() != null) {
            centerOnScreen();
        }
    }

    /**
     * Update the status message. Safe to call from any thread.
     */
    public void setStatus(String message) {
        Platform.runLater(() -> statusLabel.setText(message != null ? message : ""));
    }

    /**
     * Update the progress (0..1 for determinate, -1 for indeterminate).
     * Safe to call from any thread.
     */
    public void setProgress(double progress) {
        Platform.runLater(() -> {
            currentProgress = progress;
            progressBar.setProgress(progress);
            if (progress < 0) {
                percentLabel.setText("");
            } else {
                int pct = (int) Math.round(progress * 100);
                percentLabel.setText(pct + "%");
                updateEta();
            }
            if (progress >= 1.0 && autoCloseOnComplete) {
                close();
            }
        });
    }

    /**
     * Set whether the dialog auto-closes when progress reaches 1.0. Default true.
     */
    public ProgressDialog setAutoCloseOnComplete(boolean autoClose) {
        this.autoCloseOnComplete = autoClose;
        return this;
    }

    /**
     * Hide the cancel button (e.g., for non-cancellable operations).
     */
    public ProgressDialog hideCancelButton() {
        cancelBtn.setVisible(false);
        cancelBtn.setManaged(false);
        return this;
    }

    /**
     * Check if the user clicked Cancel. Background workers should poll this.
     */
    public boolean isCancelled() {
        return cancelled.get();
    }

    private void updateElapsed() {
        if (startTime == null) return;
        long seconds = ChronoUnit.SECONDS.between(startTime, LocalDateTime.now());
        elapsedLabel.setText("Elapsed " + formatDuration(seconds));
    }

    private void updateEta() {
        if (startTime == null || currentProgress <= 0 || currentProgress >= 1.0) {
            etaLabel.setVisible(false);
            etaLabel.setManaged(false);
            return;
        }
        long elapsed = ChronoUnit.SECONDS.between(startTime, LocalDateTime.now());
        if (elapsed < 2) return; // Need a few seconds before estimating
        double rate = currentProgress / elapsed; // progress per second
        if (rate <= 0) return;
        double remaining = (1.0 - currentProgress) / rate;
        etaLabel.setText("• ETA " + formatDuration((long) remaining));
        etaLabel.setVisible(true);
        etaLabel.setManaged(true);
    }

    private static String formatDuration(long seconds) {
        if (seconds < 60) return seconds + "s";
        if (seconds < 3600) return (seconds / 60) + "m " + (seconds % 60) + "s";
        return (seconds / 3600) + "h " + ((seconds % 3600) / 60) + "m";
    }
}
