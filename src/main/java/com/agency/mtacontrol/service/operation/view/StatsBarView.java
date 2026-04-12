package com.agency.mtacontrol.service.operation.view;

import com.agency.mtacontrol.service.operation.ExecutionState;
import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.beans.value.ChangeListener;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.util.Duration;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

/**
 * Compact stats strip bound to {@link ExecutionState} — shows the overall
 * progress bar, live counters (success/failed/skipped), elapsed time, and
 * ETA. Everything updates automatically via property bindings.
 *
 * <p>Layout:
 * <pre>
 * [ ━━━━━━━━━━━━━━━━ 42% ] ✓ 142   ✗ 3   ⊘ 0   ⏱ 4m 12s   ~1m left
 * </pre>
 */
public class StatsBarView extends VBox {

    private final ProgressBar progressBar;
    private final Label progressLabel;
    private final Label successLabel;
    private final Label failedLabel;
    private final Label skippedLabel;
    private final Label elapsedLabel;
    private final Label etaLabel;

    private ExecutionState boundState;
    private Timeline elapsedTicker;
    private final java.util.List<Runnable> unsubscribers = new java.util.ArrayList<>();

    public StatsBarView() {
        getStyleClass().add("stats-bar");
        setSpacing(6);
        setPadding(new Insets(10, 14, 10, 14));

        // ===== Progress row =====
        HBox progressRow = new HBox(10);
        progressRow.setAlignment(Pos.CENTER_LEFT);

        progressBar = new ProgressBar(0);
        progressBar.setPrefHeight(10);
        HBox.setHgrow(progressBar, Priority.ALWAYS);
        progressBar.setMaxWidth(Double.MAX_VALUE);
        progressBar.getStyleClass().add("stats-bar-progress");

        progressLabel = new Label("0%");
        progressLabel.getStyleClass().add("stats-bar-percent");
        progressLabel.setMinWidth(44);

        progressRow.getChildren().addAll(progressBar, progressLabel);

        // ===== Counter row =====
        HBox counterRow = new HBox(14);
        counterRow.setAlignment(Pos.CENTER_LEFT);

        successLabel = makeCounter(FontAwesomeSolid.CHECK_CIRCLE, AppTheme.SUCCESS);
        failedLabel = makeCounter(FontAwesomeSolid.TIMES_CIRCLE, AppTheme.DANGER);
        skippedLabel = makeCounter(FontAwesomeSolid.MINUS_CIRCLE, AppTheme.NEUTRAL);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        elapsedLabel = new Label("0s");
        elapsedLabel.getStyleClass().add("stats-bar-time");
        FontIcon clockIcon = new FontIcon(FontAwesomeSolid.CLOCK);
        clockIcon.setIconSize(11);
        HBox elapsedBox = new HBox(4, clockIcon, elapsedLabel);
        elapsedBox.setAlignment(Pos.CENTER_LEFT);

        etaLabel = new Label("");
        etaLabel.getStyleClass().add("stats-bar-eta");
        etaLabel.setVisible(false);
        etaLabel.setManaged(false);

        counterRow.getChildren().addAll(successLabel, failedLabel, skippedLabel, spacer, elapsedBox, etaLabel);

        getChildren().addAll(progressRow, counterRow);
    }

    // ==================== Binding ====================

    public void bind(ExecutionState state) {
        unbind();
        if (state == null) return;
        boundState = state;

        // Overall progress → bar + %
        ChangeListener<Number> progressListener = (obs, oldV, newV) -> {
            double p = newV.doubleValue();
            if (p < 0) {
                progressBar.setProgress(-1);
                progressLabel.setText("");
            } else {
                progressBar.setProgress(p);
                progressLabel.setText(((int) Math.round(p * 100)) + "%");
            }
        };
        state.overallProgressProperty().addListener(progressListener);
        unsubscribers.add(() -> state.overallProgressProperty().removeListener(progressListener));
        progressListener.changed(null, 0, state.overallProgressProperty().get());

        // Counters
        bindCounter(state.successItemsProperty(), successLabel);
        bindCounter(state.failedItemsProperty(), failedLabel);
        bindCounter(state.skippedItemsProperty(), skippedLabel);

        // Elapsed ticker — runs once a second while the job is active.
        elapsedTicker = new Timeline(new KeyFrame(Duration.seconds(1), e -> refreshElapsed()));
        elapsedTicker.setCycleCount(Animation.INDEFINITE);
        elapsedTicker.play();
        refreshElapsed();

        // ETA
        ChangeListener<Number> etaListener = (obs, oldV, newV) -> {
            long ms = newV.longValue();
            if (ms > 0) {
                etaLabel.setText("~" + formatDuration(ms) + " left");
                etaLabel.setVisible(true);
                etaLabel.setManaged(true);
            } else {
                etaLabel.setVisible(false);
                etaLabel.setManaged(false);
            }
        };
        state.etaMsProperty().addListener(etaListener);
        unsubscribers.add(() -> state.etaMsProperty().removeListener(etaListener));
    }

    public void unbind() {
        for (Runnable r : unsubscribers) {
            try { r.run(); } catch (Exception ignored) {}
        }
        unsubscribers.clear();
        if (elapsedTicker != null) {
            elapsedTicker.stop();
            elapsedTicker = null;
        }
        boundState = null;
        progressBar.setProgress(0);
        progressLabel.setText("0%");
        successLabel.setText("0");
        failedLabel.setText("0");
        skippedLabel.setText("0");
        elapsedLabel.setText("0s");
        etaLabel.setText("");
    }

    // ==================== Helpers ====================

    private Label makeCounter(FontAwesomeSolid icon, String color) {
        Label lbl = new Label("0");
        FontIcon fi = new FontIcon(icon);
        fi.setIconSize(12);
        fi.setIconColor(Color.web(color));
        lbl.setGraphic(fi);
        lbl.setContentDisplay(javafx.scene.control.ContentDisplay.LEFT);
        lbl.setGraphicTextGap(4);
        lbl.getStyleClass().add("stats-bar-counter");
        lbl.setStyle("-fx-font-weight: 700; -fx-text-fill: " + color + ";");
        return lbl;
    }

    private void bindCounter(javafx.beans.property.IntegerProperty prop, Label label) {
        ChangeListener<Number> listener = (obs, oldV, newV) -> label.setText(String.valueOf(newV));
        prop.addListener(listener);
        unsubscribers.add(() -> prop.removeListener(listener));
        label.setText(String.valueOf(prop.get()));
    }

    private void refreshElapsed() {
        if (boundState == null) return;
        long ms = boundState.getElapsedMs();
        elapsedLabel.setText(formatDuration(ms));
    }

    private static String formatDuration(long ms) {
        if (ms < 1000) return "0s";
        long s = ms / 1000;
        if (s < 60) return s + "s";
        long m = s / 60;
        if (m < 60) return m + "m " + (s % 60) + "s";
        long h = m / 60;
        return h + "h " + (m % 60) + "m";
    }
}
