package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.ForkJoinPool;
import java.util.function.Supplier;

/**
 * Real-time server resource widget — shows live CPU, memory, and disk usage
 * with mini sparklines below each metric.
 *
 * Designed to be embedded in a server detail panel, dashboard, or floating
 * monitoring dialog. Polls a user-supplied stats supplier on a background
 * thread at a configurable interval (default 5s) and updates the UI on the
 * FX thread.
 *
 * Usage:
 *   ServerStatsWidget widget = new ServerStatsWidget("mail-server-01");
 *   widget.setStatsSupplier(() -> {
 *       // SSH into server, parse top/free/df, return Stats
 *       return new ServerStatsWidget.Stats(45.2, 62.8, 38.5);
 *   });
 *   widget.start(); // begins polling
 *
 *   // Later, when widget is removed from scene:
 *   widget.stop(); // stops the timer
 *
 * The supplier is called on a background thread (ForkJoinPool by default),
 * so SSH/network calls won't block the UI. Returning null from the supplier
 * leaves the previous values visible.
 */
public class ServerStatsWidget extends VBox {

    private static final Logger log = LoggerFactory.getLogger(ServerStatsWidget.class);

    /**
     * Snapshot of resource usage. All values are 0-100 percentages.
     */
    public static class Stats {
        public final double cpuPercent;
        public final double memoryPercent;
        public final double diskPercent;

        public Stats(double cpuPercent, double memoryPercent, double diskPercent) {
            this.cpuPercent = cpuPercent;
            this.memoryPercent = memoryPercent;
            this.diskPercent = diskPercent;
        }
    }

    private final Label titleLabel;
    private final Label statusLabel;

    private final ProgressBar cpuBar;
    private final Label cpuValue;
    private final SparklineChart cpuSpark;

    private final ProgressBar memBar;
    private final Label memValue;
    private final SparklineChart memSpark;

    private final ProgressBar diskBar;
    private final Label diskValue;
    private final SparklineChart diskSpark;

    private Supplier<Stats> statsSupplier;
    private Executor backgroundExecutor = ForkJoinPool.commonPool();
    private Timeline pollTimer;
    private int intervalSeconds = 5;
    private boolean running = false;

    public ServerStatsWidget(String serverName) {
        setSpacing(8);
        setPadding(new Insets(12));
        getStyleClass().add("card-flat");

        // Header row
        HBox header = new HBox(8);
        header.setAlignment(Pos.CENTER_LEFT);

        FontIcon serverIcon = new FontIcon(FontAwesomeSolid.SERVER);
        serverIcon.setIconSize(13);
        serverIcon.setIconColor(Color.web(AppTheme.PRIMARY));

        titleLabel = new Label(serverName);
        titleLabel.getStyleClass().add("label-section-header");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        statusLabel = new Label("Idle");
        statusLabel.getStyleClass().add("label-helper");

        header.getChildren().addAll(serverIcon, titleLabel, spacer, statusLabel);

        // CPU row
        cpuBar = newBar(AppTheme.PRIMARY);
        cpuValue = newValueLabel("—");
        cpuSpark = newSpark(AppTheme.PRIMARY);
        VBox cpuBox = buildMetricBox("CPU", FontAwesomeSolid.MICROCHIP, cpuBar, cpuValue, cpuSpark);

        // Memory row
        memBar = newBar(AppTheme.PRIMARY);
        memValue = newValueLabel("—");
        memSpark = newSpark(AppTheme.PRIMARY);
        VBox memBox = buildMetricBox("Memory", FontAwesomeSolid.MEMORY, memBar, memValue, memSpark);

        // Disk row
        diskBar = newBar(AppTheme.PRIMARY);
        diskValue = newValueLabel("—");
        diskSpark = newSpark(AppTheme.PRIMARY);
        VBox diskBox = buildMetricBox("Disk", FontAwesomeSolid.HDD, diskBar, diskValue, diskSpark);

        getChildren().addAll(header, cpuBox, memBox, diskBox);

        // Auto-stop timer when removed from scene
        sceneProperty().addListener((obs, old, scene) -> {
            if (scene == null) stop();
        });
    }

    private VBox buildMetricBox(String label, org.kordamp.ikonli.Ikon icon,
                                 ProgressBar bar, Label value, SparklineChart spark) {
        VBox box = new VBox(2);

        HBox topRow = new HBox(6);
        topRow.setAlignment(Pos.CENTER_LEFT);
        FontIcon ic = new FontIcon(icon);
        ic.setIconSize(11);
        ic.setIconColor(Color.web(AppTheme.NEUTRAL));
        Label nameLbl = new Label(label);
        nameLbl.getStyleClass().add("label-helper");
        Region s = new Region();
        HBox.setHgrow(s, Priority.ALWAYS);
        topRow.getChildren().addAll(ic, nameLbl, s, value);

        bar.setMaxWidth(Double.MAX_VALUE);
        bar.setPrefHeight(4);

        box.getChildren().addAll(topRow, bar, spark);
        return box;
    }

    private ProgressBar newBar(String color) {
        ProgressBar bar = new ProgressBar(0);
        bar.setStyle("-fx-accent: " + color + ";");
        return bar;
    }

    private Label newValueLabel(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("label-field");
        return l;
    }

    private SparklineChart newSpark(String color) {
        SparklineChart s = new SparklineChart(180, 20);
        s.setLineColor(color);
        s.setMaxPoints(30);
        s.setFillEnabled(true);
        s.setDotEnabled(false);
        return s;
    }

    /**
     * Set the supplier that fetches stats. Called on a background thread.
     */
    public ServerStatsWidget setStatsSupplier(Supplier<Stats> supplier) {
        this.statsSupplier = supplier;
        return this;
    }

    /**
     * Set the executor used to run the supplier. Default: ForkJoinPool.commonPool().
     */
    public ServerStatsWidget setBackgroundExecutor(Executor executor) {
        this.backgroundExecutor = executor != null ? executor : ForkJoinPool.commonPool();
        return this;
    }

    /**
     * Set the polling interval in seconds. Default: 5s.
     */
    public ServerStatsWidget setIntervalSeconds(int seconds) {
        this.intervalSeconds = Math.max(1, seconds);
        return this;
    }

    /**
     * Start polling. Safe to call multiple times.
     */
    public void start() {
        if (running) return;
        if (statsSupplier == null) {
            log.warn("ServerStatsWidget.start() called but no statsSupplier set");
            return;
        }
        running = true;
        statusLabel.setText("Polling every " + intervalSeconds + "s");

        pollTimer = new Timeline(
            new KeyFrame(Duration.ZERO, e -> fetchAndUpdate()),
            new KeyFrame(Duration.seconds(intervalSeconds))
        );
        pollTimer.setCycleCount(Animation.INDEFINITE);
        pollTimer.play();
    }

    /**
     * Stop polling and release resources.
     */
    public void stop() {
        if (pollTimer != null) {
            pollTimer.stop();
            pollTimer = null;
        }
        running = false;
        statusLabel.setText("Stopped");
    }

    /**
     * Manually trigger a single update. Doesn't affect polling state.
     */
    public void refresh() {
        fetchAndUpdate();
    }

    private void fetchAndUpdate() {
        if (statsSupplier == null) return;
        CompletableFuture.supplyAsync(() -> {
            try {
                return statsSupplier.get();
            } catch (Exception ex) {
                log.warn("Stats supplier failed: {}", ex.getMessage());
                return null;
            }
        }, backgroundExecutor).thenAccept(stats -> {
            if (stats == null) return;
            Platform.runLater(() -> applyStats(stats));
        });
    }

    private void applyStats(Stats stats) {
        // CPU
        double cpu = clamp(stats.cpuPercent);
        cpuBar.setProgress(cpu / 100.0);
        cpuValue.setText(String.format("%.1f%%", cpu));
        cpuSpark.addPoint(cpu);
        applyColorByThreshold(cpuBar, cpu);

        // Memory
        double mem = clamp(stats.memoryPercent);
        memBar.setProgress(mem / 100.0);
        memValue.setText(String.format("%.1f%%", mem));
        memSpark.addPoint(mem);
        applyColorByThreshold(memBar, mem);

        // Disk
        double disk = clamp(stats.diskPercent);
        diskBar.setProgress(disk / 100.0);
        diskValue.setText(String.format("%.1f%%", disk));
        diskSpark.addPoint(disk);
        applyColorByThreshold(diskBar, disk);

        statusLabel.setText("Updated " + java.time.LocalTime.now()
            .format(java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss")));
    }

    private static double clamp(double value) {
        if (value < 0) return 0;
        if (value > 100) return 100;
        return value;
    }

    private static void applyColorByThreshold(ProgressBar bar, double percent) {
        String color;
        if (percent >= 90) color = AppTheme.DANGER;
        else if (percent >= 75) color = AppTheme.WARNING;
        else color = AppTheme.SUCCESS;
        bar.setStyle("-fx-accent: " + color + ";");
    }
}
