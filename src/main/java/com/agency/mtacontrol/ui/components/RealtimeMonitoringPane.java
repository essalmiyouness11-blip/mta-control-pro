package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.model.Server;
import com.agency.mtacontrol.service.OperationManager;
import com.agency.mtacontrol.service.ThresholdAlertService;
import com.agency.mtacontrol.ui.PageTransitions;
import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.util.Duration;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import java.util.List;
import java.util.function.Supplier;

/**
 * Unified real-time monitoring page that combines a fleet-wide
 * {@link HealthHeatmap}, stat chips, operations timeline and live sparklines
 * so operators can see the state of the infrastructure at a glance.
 *
 * All widgets share a single 5-second polling timer that pulls from suppliers
 * provided at construction time (injected from the main controller so this
 * pane stays free of direct service lookups).
 */
public class RealtimeMonitoringPane extends VBox {

    private final Supplier<List<Server>> serversSupplier;
    private final HealthHeatmap<Server> heatmap;
    private final SparklineChart runningOpsSpark;
    private final SparklineChart completedOpsSpark;
    private final SparklineChart failedOpsSpark;
    private final MetricChip serversChip;
    private final MetricChip healthyChip;
    private final MetricChip activeOpsChip;
    private final MetricChip alertsChip;
    private final TimelineView recentActivity;
    private final Label lastUpdated;
    private Timeline poller;

    public RealtimeMonitoringPane(Supplier<List<Server>> serversSupplier) {
        this.serversSupplier = serversSupplier != null ? serversSupplier : java.util.Collections::emptyList;
        setSpacing(AppTheme.SPACING_LG);
        setPadding(new Insets(AppTheme.SPACING_LG));
        getStyleClass().add("bg-primary");

        // ===== Header =====
        FontIcon headerIcon = new FontIcon(FontAwesomeSolid.HEARTBEAT);
        headerIcon.setIconSize(AppTheme.ICON_LG);
        headerIcon.setIconColor(AppTheme.color(AppTheme.DANGER));
        Label title = new Label("Real-Time Monitoring");
        title.getStyleClass().add("label-title");
        Label subtitle = new Label("Live fleet health, operations throughput, and active alerts — refreshed every 5 seconds.");
        subtitle.getStyleClass().add("label-caption");

        HBox titleRow = new HBox(AppTheme.SPACING_SM, headerIcon, title);
        titleRow.setAlignment(Pos.CENTER_LEFT);

        lastUpdated = new Label();
        lastUpdated.getStyleClass().add("label-helper");

        Region headerSpacer = new Region();
        HBox.setHgrow(headerSpacer, Priority.ALWAYS);

        HBox header = new HBox(AppTheme.SPACING_SM, titleRow, headerSpacer, lastUpdated);
        header.setAlignment(Pos.CENTER_LEFT);

        VBox headerBox = new VBox(AppTheme.SPACING_XXS, header, subtitle);

        // ===== Metric chips row =====
        serversChip = new MetricChip("Servers", FontAwesomeSolid.SERVER);
        healthyChip = new MetricChip("Healthy", FontAwesomeSolid.HEART);
        activeOpsChip = new MetricChip("Running Ops", FontAwesomeSolid.COGS);
        alertsChip = new MetricChip("Active Alerts", FontAwesomeSolid.BELL);

        HBox chipsRow = new HBox(AppTheme.SPACING_SM,
                serversChip, healthyChip, activeOpsChip, alertsChip);
        chipsRow.setAlignment(Pos.CENTER_LEFT);

        // ===== Sparklines row =====
        runningOpsSpark = buildLabeledSpark("Running operations", AppTheme.PRIMARY);
        completedOpsSpark = buildLabeledSpark("Completed", AppTheme.SUCCESS);
        failedOpsSpark = buildLabeledSpark("Failed", AppTheme.DANGER);

        VBox runBox = wrapSparkline("Running operations", runningOpsSpark);
        VBox okBox = wrapSparkline("Completed", completedOpsSpark);
        VBox failBox = wrapSparkline("Failed", failedOpsSpark);
        HBox.setHgrow(runBox, Priority.ALWAYS);
        HBox.setHgrow(okBox, Priority.ALWAYS);
        HBox.setHgrow(failBox, Priority.ALWAYS);

        HBox sparksRow = new HBox(AppTheme.SPACING_MD, runBox, okBox, failBox);

        // ===== Heatmap =====
        Label heatmapLabel = new Label("Fleet Health");
        heatmapLabel.getStyleClass().add("label-section-header");
        heatmap = new HealthHeatmap<>();
        VBox heatmapBox = new VBox(AppTheme.SPACING_SM, heatmapLabel, heatmap);
        heatmapBox.getStyleClass().add("card-flat");
        heatmapBox.setPadding(new Insets(AppTheme.SPACING_MD));

        // ===== Recent activity timeline =====
        Label activityLabel = new Label("Recent Activity");
        activityLabel.getStyleClass().add("label-section-header");
        recentActivity = new TimelineView();
        VBox activityBox = new VBox(AppTheme.SPACING_SM, activityLabel, recentActivity);
        activityBox.getStyleClass().add("card-flat");
        activityBox.setPadding(new Insets(AppTheme.SPACING_MD));
        VBox.setVgrow(activityBox, Priority.ALWAYS);

        // Bottom row — heatmap + activity side by side
        HBox bottomRow = new HBox(AppTheme.SPACING_MD, heatmapBox, activityBox);
        HBox.setHgrow(heatmapBox, Priority.ALWAYS);
        HBox.setHgrow(activityBox, Priority.ALWAYS);
        VBox.setVgrow(bottomRow, Priority.ALWAYS);

        getChildren().addAll(headerBox, chipsRow, sparksRow, bottomRow);

        // Entrance animation
        PageTransitions.staggerFadeIn(60, headerBox, chipsRow, sparksRow, bottomRow).play();

        // Stop polling when removed from scene
        sceneProperty().addListener((obs, old, scene) -> {
            if (scene == null) stop();
            else start();
        });
    }

    // ==================== Lifecycle ====================

    public void start() {
        if (poller != null) return;
        refresh();
        poller = new Timeline(new KeyFrame(Duration.seconds(5), e -> refresh()));
        poller.setCycleCount(Animation.INDEFINITE);
        poller.play();
    }

    public void stop() {
        if (poller != null) {
            poller.stop();
            poller = null;
        }
    }

    // ==================== Refresh ====================

    private void refresh() {
        Platform.runLater(() -> {
            try {
                List<Server> servers = serversSupplier.get();
                if (servers == null) servers = java.util.Collections.emptyList();

                long total = servers.size();
                long healthy = servers.stream()
                        .filter(s -> s.getHealthStatus() == Server.HealthStatus.HEALTHY)
                        .count();

                serversChip.setValue(String.valueOf(total));
                healthyChip.setValue(String.valueOf(healthy));
                healthyChip.setStatus(total == 0 || healthy == total
                        ? MetricChip.Status.SUCCESS
                        : (healthy * 2 >= total ? MetricChip.Status.WARNING : MetricChip.Status.DANGER));
                serversChip.setStatus(MetricChip.Status.DEFAULT);

                OperationManager om = OperationManager.getInstance();
                long running = om != null ? om.getRunningCount() : 0;
                long completed = om != null ? om.getCompletedCount() : 0;
                long failed = om != null ? om.getFailedCount() : 0;
                activeOpsChip.setValue(String.valueOf(running));
                activeOpsChip.setStatus(running == 0 ? MetricChip.Status.DEFAULT : MetricChip.Status.SUCCESS);

                long activeAlerts = ThresholdAlertService.getInstance().getActiveAlertCount();
                alertsChip.setValue(String.valueOf(activeAlerts));
                alertsChip.setStatus(activeAlerts == 0 ? MetricChip.Status.SUCCESS : MetricChip.Status.DANGER);

                runningOpsSpark.addPoint((double) running);
                completedOpsSpark.addPoint((double) completed);
                failedOpsSpark.addPoint((double) failed);

                // Rebind heatmap
                heatmap.setItems(servers,
                        s -> s.getDisplayName() != null ? s.getDisplayName()
                                : (s.getId() != null ? s.getId() : "server"),
                        s -> switch (s.getHealthStatus() == null ? Server.HealthStatus.CRITICAL : s.getHealthStatus()) {
                            case HEALTHY -> HealthHeatmap.Status.HEALTHY;
                            case NEEDS_ATTENTION -> HealthHeatmap.Status.WARNING;
                            case CRITICAL -> HealthHeatmap.Status.CRITICAL;
                        });

                // Rebuild recent activity timeline from OperationManager
                if (om != null) {
                    recentActivity.clear();
                    int shown = 0;
                    for (var op : om.getOperationsForCurrentUser()) {
                        if (shown++ >= 8) break;
                        TimelineView.Type type = switch (op.getStatus()) {
                            case COMPLETED -> TimelineView.Type.SUCCESS;
                            case FAILED -> TimelineView.Type.ERROR;
                            case RUNNING -> TimelineView.Type.INFO;
                            case PAUSED -> TimelineView.Type.WARNING;
                            default -> TimelineView.Type.NEUTRAL;
                        };
                        String desc = op.getMessage() != null ? op.getMessage() : op.getStatus().name();
                        recentActivity.append(new TimelineView.Entry(
                                op.getName(), desc,
                                op.getStartTime() != null ? op.getStartTime() : java.time.LocalDateTime.now(),
                                type));
                    }
                }

                lastUpdated.setText("Updated " + java.time.LocalTime.now()
                        .format(java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss")));
            } catch (Exception ignored) {
                // defensive — keep polling even if one tick fails
            }
        });
    }

    // ==================== Helpers ====================

    private SparklineChart buildLabeledSpark(String label, String color) {
        SparklineChart s = new SparklineChart(220, 50);
        s.setLineColor(color);
        s.setFillEnabled(true);
        return s;
    }

    private VBox wrapSparkline(String label, SparklineChart spark) {
        Label lbl = new Label(label);
        lbl.getStyleClass().add("label-field");
        VBox box = new VBox(AppTheme.SPACING_XXS, lbl, spark);
        box.getStyleClass().add("card-flat");
        box.setPadding(new Insets(AppTheme.SPACING_MD));
        return box;
    }
}
