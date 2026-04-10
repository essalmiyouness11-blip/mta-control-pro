package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Compact health visualization grid — displays a colored cell per item where
 * the color represents the item's health status. Inspired by GitHub's contribution
 * graph and Datadog's host health views.
 *
 * Each cell:
 * - Color-coded by health status (HEALTHY/WARNING/CRITICAL/UNKNOWN)
 * - Hover tooltip with the item label and status
 * - Optional click handler
 *
 * The grid auto-flows to fill the available width.
 *
 * Usage:
 *   HealthHeatmap<Server> heatmap = new HealthHeatmap<>();
 *   heatmap.setItems(servers,
 *       Server::getDisplayName,
 *       s -> {
 *           if (s.getHealthStatus() == HEALTHY) return Status.HEALTHY;
 *           if (s.getHealthStatus() == NEEDS_ATTENTION) return Status.WARNING;
 *           return Status.CRITICAL;
 *       });
 *   heatmap.setOnCellClick(s -> showServerDetails(s));
 */
public class HealthHeatmap<T> extends VBox {

    public enum Status {
        HEALTHY(AppTheme.SUCCESS),
        WARNING(AppTheme.WARNING),
        CRITICAL(AppTheme.DANGER),
        UNKNOWN(AppTheme.NEUTRAL),
        IDLE(AppTheme.NEUTRAL_LIGHT);

        public final String color;
        Status(String color) { this.color = color; }
    }

    private final FlowPane grid;
    private final HBox legend;
    private final Label titleLabel;
    private final Label statsLabel;
    private double cellSize = 16;
    private double cellSpacing = 4;
    private Consumer<T> onCellClick;

    public HealthHeatmap() {
        setSpacing(12);
        setFillWidth(true);

        // Header row with title + stats
        titleLabel = new Label("Server Health");
        titleLabel.getStyleClass().add("label-section-header");

        statsLabel = new Label();
        statsLabel.getStyleClass().add("label-helper");

        Region headerSpacer = new Region();
        HBox.setHgrow(headerSpacer, Priority.ALWAYS);

        HBox header = new HBox(8, titleLabel, headerSpacer, statsLabel);
        header.setAlignment(Pos.CENTER_LEFT);

        // Grid of cells
        grid = new FlowPane();
        grid.setHgap(cellSpacing);
        grid.setVgap(cellSpacing);
        grid.setPadding(new Insets(0));

        // Legend
        legend = buildLegend();

        getChildren().addAll(header, grid, legend);
    }

    /**
     * Set heatmap title.
     */
    public void setTitle(String title) {
        titleLabel.setText(title);
    }

    /**
     * Set the items and how to derive label and status for each.
     */
    public void setItems(List<T> items, Function<T, String> labelFn, Function<T, Status> statusFn) {
        grid.getChildren().clear();
        if (items == null || items.isEmpty()) {
            // Show empty state
            FontIcon emptyIcon = new FontIcon(FontAwesomeSolid.SERVER);
            emptyIcon.setIconSize(24);
            emptyIcon.setIconColor(Color.web(AppTheme.textTertiary()));
            Label empty = new Label("No items to display");
            empty.getStyleClass().add("label-caption");
            VBox emptyBox = new VBox(8, emptyIcon, empty);
            emptyBox.setAlignment(Pos.CENTER);
            emptyBox.setPadding(new Insets(20));
            grid.getChildren().add(emptyBox);
            statsLabel.setText("0 items");
            return;
        }

        int healthy = 0, warning = 0, critical = 0, unknown = 0;
        for (T item : items) {
            Status status = statusFn.apply(item);
            String label = labelFn.apply(item);

            Region cell = buildCell(item, label, status);
            grid.getChildren().add(cell);

            switch (status) {
                case HEALTHY -> healthy++;
                case WARNING -> warning++;
                case CRITICAL -> critical++;
                case UNKNOWN -> unknown++;
                case IDLE -> { /* not counted in summary */ }
            }
        }

        // Update stats summary
        StringBuilder sb = new StringBuilder();
        sb.append(items.size()).append(" total");
        if (healthy > 0) sb.append(" • ").append(healthy).append(" healthy");
        if (warning > 0) sb.append(" • ").append(warning).append(" warning");
        if (critical > 0) sb.append(" • ").append(critical).append(" critical");
        if (unknown > 0) sb.append(" • ").append(unknown).append(" unknown");
        statsLabel.setText(sb.toString());
    }

    /**
     * Cell click handler — receives the underlying item.
     */
    public void setOnCellClick(Consumer<T> handler) {
        this.onCellClick = handler;
    }

    public void setCellSize(double size) {
        this.cellSize = size;
    }

    public void setShowLegend(boolean show) {
        legend.setVisible(show);
        legend.setManaged(show);
    }

    private Region buildCell(T item, String label, Status status) {
        Region cell = new Region();
        cell.setMinSize(cellSize, cellSize);
        cell.setMaxSize(cellSize, cellSize);
        cell.setStyle("-fx-background-color: " + status.color + "; -fx-background-radius: 3;");
        cell.setCursor(javafx.scene.Cursor.HAND);

        Tooltip tip = new Tooltip(label + " — " + status.name().toLowerCase());
        tip.setShowDelay(javafx.util.Duration.millis(200));
        Tooltip.install(cell, tip);

        // Hover effect — slight scale + brighter
        cell.setOnMouseEntered(e -> {
            cell.setScaleX(1.15);
            cell.setScaleY(1.15);
        });
        cell.setOnMouseExited(e -> {
            cell.setScaleX(1.0);
            cell.setScaleY(1.0);
        });

        if (onCellClick != null) {
            cell.setOnMouseClicked(e -> onCellClick.accept(item));
        }

        return cell;
    }

    private HBox buildLegend() {
        HBox box = new HBox(12);
        box.setAlignment(Pos.CENTER_LEFT);

        box.getChildren().addAll(
            buildLegendItem(Status.HEALTHY, "Healthy"),
            buildLegendItem(Status.WARNING, "Warning"),
            buildLegendItem(Status.CRITICAL, "Critical"),
            buildLegendItem(Status.UNKNOWN, "Unknown")
        );
        return box;
    }

    private HBox buildLegendItem(Status status, String label) {
        Region dot = new Region();
        dot.setMinSize(10, 10);
        dot.setMaxSize(10, 10);
        dot.setStyle("-fx-background-color: " + status.color + "; -fx-background-radius: 5;");

        Label text = new Label(label);
        text.getStyleClass().add("label-helper");

        HBox item = new HBox(4, dot, text);
        item.setAlignment(Pos.CENTER_LEFT);
        return item;
    }
}
