package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.service.OperationManager;
import com.agency.mtacontrol.service.ThreadPoolManager;
import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

/**
 * Lightweight live performance overlay — heap, threads, FX pulse, ops.
 *
 * <p>Toggle with <b>Ctrl+Shift+M</b> anywhere in the main window. Costs near
 * nothing when hidden (Timeline stopped, nodes detached). When shown, it
 * polls every 1s which is fine for human-readable metrics but wouldn't add
 * noticeable load even if left on all day.
 *
 * <p>Modeled after IntelliJ's memory indicator and Chrome's task manager — the
 * point is to give a quick eyeball: are we leaking? are threads piling up?
 */
public class DebugOverlay {

    private static final KeyCombination TOGGLE_KEYS = new KeyCodeCombination(
            KeyCode.M, KeyCombination.CONTROL_DOWN, KeyCombination.SHIFT_DOWN);

    private final VBox box;
    private final Label heapLabel;
    private final Label threadsLabel;
    private final Label opsLabel;
    private final Label poolLabel;
    private final Label fxLabel;
    private final Timeline refresher;
    private boolean attached = false;

    private long lastPulseAt = System.nanoTime();
    private int pulseCount = 0;
    private double fxHz = 0;

    public DebugOverlay() {
        heapLabel = row("heap");
        threadsLabel = row("threads");
        opsLabel = row("ops");
        poolLabel = row("pool");
        fxLabel = row("fx");

        box = new VBox(2, heapLabel, threadsLabel, opsLabel, poolLabel, fxLabel);
        box.setPadding(new Insets(6, 10, 6, 10));
        box.setStyle(
                "-fx-background-color: rgba(13, 17, 23, 0.92);"
                + "-fx-border-color: " + AppTheme.border() + ";"
                + "-fx-border-width: 1;"
                + "-fx-background-radius: 6;"
                + "-fx-border-radius: 6;");
        box.setMouseTransparent(true);   // Never intercepts clicks
        box.setVisible(false);
        box.setManaged(false);
        StackPane.setAlignment(box, Pos.TOP_RIGHT);
        StackPane.setMargin(box, new Insets(12, 12, 0, 0));

        refresher = new Timeline(new KeyFrame(Duration.seconds(1), e -> refresh()));
        refresher.setCycleCount(Timeline.INDEFINITE);

        // Crude FX pulse counter — fires once per layout pulse. Ratio of
        // pulses/s during the last second gives the effective render rate.
        javafx.animation.AnimationTimer pulseCounter = new javafx.animation.AnimationTimer() {
            @Override public void handle(long nowNs) {
                pulseCount++;
                double dt = (nowNs - lastPulseAt) / 1e9;
                if (dt >= 1.0) {
                    fxHz = pulseCount / dt;
                    pulseCount = 0;
                    lastPulseAt = nowNs;
                }
            }
        };
        pulseCounter.start();
    }

    /** Attach to the given scene's root and hook the keyboard shortcut. Idempotent. */
    public void attachTo(Scene scene) {
        if (scene == null || attached) return;
        Node root = scene.getRoot();
        javafx.scene.layout.Pane parent;
        if (root instanceof javafx.scene.layout.Pane p) {
            parent = p;
        } else {
            // Wrap in a StackPane so we always have a layer to overlay on.
            StackPane wrapped = new StackPane(root);
            scene.setRoot(wrapped);
            parent = wrapped;
        }
        if (!parent.getChildren().contains(box)) {
            parent.getChildren().add(box);
        }
        scene.getAccelerators().put(TOGGLE_KEYS, this::toggle);
        attached = true;
    }

    public void toggle() {
        boolean becomingVisible = !box.isVisible();
        box.setVisible(becomingVisible);
        box.setManaged(becomingVisible);
        if (becomingVisible) {
            refresh();
            refresher.play();
        } else {
            refresher.stop();
        }
    }

    private void refresh() {
        Platform.runLater(() -> {
            // Use Runtime (always available, no extra JDK module) instead of
            // ManagementFactory which lives in java.management — not included
            // in the jpackage runtime image by default.
            Runtime rt = Runtime.getRuntime();
            long usedMb = (rt.totalMemory() - rt.freeMemory()) / (1024 * 1024);
            long maxMb = rt.maxMemory() / (1024 * 1024);
            double pct = maxMb > 0 ? (usedMb * 100.0 / maxMb) : 0;
            String heapColor = pct > 80 ? AppTheme.DANGER : pct > 60 ? AppTheme.WARNING : "#9be189";
            setLine(heapLabel, "heap", String.format("%dM / %dM  (%.0f%%)", usedMb, maxMb, pct), heapColor);

            int threadCount = Thread.activeCount();
            String threadColor = threadCount > 200 ? AppTheme.DANGER
                    : threadCount > 100 ? AppTheme.WARNING : "#9be189";
            setLine(threadsLabel, "threads", String.valueOf(threadCount), threadColor);

            long running = 0, total = 0;
            try {
                total = OperationManager.getInstance().getOperations().size();
                for (OperationManager.Operation op : OperationManager.getInstance().getOperations()) {
                    if (op.getStatus() == OperationManager.OperationStatus.RUNNING) running++;
                }
            } catch (Exception ignored) {}
            setLine(opsLabel, "ops", running + " running / " + total + " tracked", "#d0d6e0");

            try {
                setLine(poolLabel, "pool", ThreadPoolManager.get().getStats(), "#d0d6e0");
            } catch (Exception ignored) {}

            String fxColor = fxHz < 30 ? AppTheme.WARNING : "#9be189";
            setLine(fxLabel, "fx", String.format("%.0f Hz", fxHz), fxColor);
        });
    }

    private Label row(String tag) {
        Label l = new Label(tag + ": —");
        l.setStyle("-fx-font-family: 'Monaco', 'Menlo', 'Courier New', monospace;"
                + "-fx-font-size: 10px;"
                + "-fx-text-fill: #d0d6e0;");
        return l;
    }

    private void setLine(Label l, String tag, String value, String valueColor) {
        l.setText(String.format("%-8s %s", tag + ":", value));
        l.setStyle("-fx-font-family: 'Monaco', 'Menlo', 'Courier New', monospace;"
                + "-fx-font-size: 10px;"
                + "-fx-text-fill: " + valueColor + ";");
    }
}
