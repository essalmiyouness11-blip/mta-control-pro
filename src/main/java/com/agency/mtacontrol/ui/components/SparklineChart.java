package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.beans.value.ChangeListener;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.layout.Pane;
import javafx.scene.paint.Color;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.shape.StrokeLineJoin;

import java.util.ArrayList;
import java.util.List;

/**
 * Compact inline trend chart (sparkline) — a small line graph showing a series
 * of values without axes, labels, or legend. Designed to fit inside metric cards
 * or table cells.
 *
 * Features:
 * - Configurable color (auto-derives from trend direction)
 * - Optional area fill under the line
 * - Optional last-point dot indicator
 * - Min/max value range auto-detected
 * - Bounded data buffer (drops oldest when full)
 * - Auto-redraws on resize and data change
 *
 * Usage:
 *   SparklineChart spark = new SparklineChart();
 *   spark.setData(List.of(45.0, 47.0, 46.0, 49.0, 52.0, 51.0, 55.0));
 *   spark.setLineColor(AppTheme.SUCCESS);
 *   metricCard.getChildren().add(spark);
 *
 *   // Or push individual points:
 *   spark.addPoint(58.0);
 */
public class SparklineChart extends Pane {

    private final Canvas canvas;
    private final List<Double> data = new ArrayList<>();
    private int maxPoints = 30;
    private Color lineColor = Color.web(AppTheme.PRIMARY);
    private Color fillColor = null; // auto from line color if not set
    private double lineWidth = 1.5;
    private boolean showFill = true;
    private boolean showDot = true;
    private boolean autoColorByTrend = false;

    public SparklineChart() {
        this(120, 32);
    }

    public SparklineChart(double width, double height) {
        canvas = new Canvas(width, height);
        getChildren().add(canvas);
        setMinSize(width, height);
        setPrefSize(width, height);

        // Redraw on resize
        ChangeListener<Number> resizeListener = (obs, oldVal, newVal) -> {
            canvas.setWidth(getWidth());
            canvas.setHeight(getHeight());
            redraw();
        };
        widthProperty().addListener(resizeListener);
        heightProperty().addListener(resizeListener);
    }

    /**
     * Replace all data points with the given list. Older points beyond maxPoints
     * are dropped from the front.
     */
    public void setData(List<Double> values) {
        data.clear();
        if (values != null) {
            int start = Math.max(0, values.size() - maxPoints);
            data.addAll(values.subList(start, values.size()));
        }
        redraw();
    }

    /**
     * Append a single data point. If the buffer is full, the oldest point is dropped.
     */
    public void addPoint(double value) {
        data.add(value);
        if (data.size() > maxPoints) {
            data.remove(0);
        }
        redraw();
    }

    public void clear() {
        data.clear();
        redraw();
    }

    public SparklineChart setLineColor(String hex) {
        this.lineColor = Color.web(hex);
        redraw();
        return this;
    }

    public SparklineChart setFillEnabled(boolean enabled) {
        this.showFill = enabled;
        redraw();
        return this;
    }

    public SparklineChart setDotEnabled(boolean enabled) {
        this.showDot = enabled;
        redraw();
        return this;
    }

    public SparklineChart setMaxPoints(int max) {
        this.maxPoints = Math.max(2, max);
        while (data.size() > this.maxPoints) {
            data.remove(0);
        }
        redraw();
        return this;
    }

    /**
     * When enabled, the line color is automatically derived from the trend:
     * - rising → success green
     * - falling → danger red
     * - flat → neutral
     */
    public SparklineChart setAutoColorByTrend(boolean enabled) {
        this.autoColorByTrend = enabled;
        redraw();
        return this;
    }

    private void redraw() {
        GraphicsContext g = canvas.getGraphicsContext2D();
        double w = canvas.getWidth();
        double h = canvas.getHeight();

        g.clearRect(0, 0, w, h);

        if (data.size() < 2 || w <= 0 || h <= 0) return;

        // Determine color (trend-based or fixed)
        Color drawColor = lineColor;
        if (autoColorByTrend) {
            double first = data.get(0);
            double last = data.get(data.size() - 1);
            if (last > first * 1.02) {
                drawColor = Color.web(AppTheme.SUCCESS);
            } else if (last < first * 0.98) {
                drawColor = Color.web(AppTheme.DANGER);
            } else {
                drawColor = Color.web(AppTheme.NEUTRAL);
            }
        }

        // Find min/max for normalization
        double min = data.get(0), max = data.get(0);
        for (double v : data) {
            if (v < min) min = v;
            if (v > max) max = v;
        }
        double range = max - min;
        if (range == 0) range = 1;

        // Padding inside the canvas
        double padding = 3;
        double drawW = w - 2 * padding;
        double drawH = h - 2 * padding;

        // Build x/y arrays
        int n = data.size();
        double[] xs = new double[n];
        double[] ys = new double[n];
        for (int i = 0; i < n; i++) {
            double v = data.get(i);
            double normalized = (v - min) / range; // 0..1
            xs[i] = padding + (i / (double) (n - 1)) * drawW;
            ys[i] = padding + (1 - normalized) * drawH; // invert: top=high
        }

        // Draw filled area under the line
        if (showFill) {
            Color fill = fillColor != null
                ? fillColor
                : new Color(drawColor.getRed(), drawColor.getGreen(), drawColor.getBlue(), 0.18);
            g.setFill(fill);
            g.beginPath();
            g.moveTo(xs[0], h - padding);
            for (int i = 0; i < n; i++) {
                g.lineTo(xs[i], ys[i]);
            }
            g.lineTo(xs[n - 1], h - padding);
            g.closePath();
            g.fill();
        }

        // Draw the line
        g.setStroke(drawColor);
        g.setLineWidth(lineWidth);
        g.setLineCap(StrokeLineCap.ROUND);
        g.setLineJoin(StrokeLineJoin.ROUND);
        g.beginPath();
        g.moveTo(xs[0], ys[0]);
        for (int i = 1; i < n; i++) {
            g.lineTo(xs[i], ys[i]);
        }
        g.stroke();

        // Draw the last-point dot
        if (showDot) {
            g.setFill(drawColor);
            double dotR = 2.5;
            g.fillOval(xs[n - 1] - dotR, ys[n - 1] - dotR, dotR * 2, dotR * 2);
        }
    }

    public List<Double> getData() {
        return new ArrayList<>(data);
    }
}
