package com.agency.mtacontrol.ui.components;

import javafx.animation.FadeTransition;
import javafx.animation.Interpolator;
import javafx.animation.ScaleTransition;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.util.Duration;
import com.agency.mtacontrol.ui.theme.AppTheme;
import org.kordamp.ikonli.Ikon;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

/**
 * Enhanced metric card component for dashboard displays.
 * Features: animated value changes, trend indicators, status colors.
 */
public class MetricCard extends VBox {

    public enum Status {
        NORMAL, WARNING, CRITICAL, INFO, NEUTRAL
    }

    public enum TrendDirection {
        UP, DOWN, STABLE
    }

    private final Label titleLabel;
    private final Label valueLabel;
    private final Label subtitleLabel;
    private final Label trendLabel;
    private final FontIcon statusIcon;
    private final FontIcon trendIcon;
    private final HBox trendBox;
    private final StackPane iconCircle;

    private Status currentStatus = Status.NEUTRAL;
    private String currentValue = "-";
    private String accentColor = AppTheme.NEUTRAL;
    private Runnable onAction;

    public MetricCard(String title, Ikon icon) {
        this(title, icon, "-", null);
    }

    public MetricCard(String title, Ikon icon, String initialValue, String subtitle) {
        super(10);
        setPadding(new Insets(20));
        setMinWidth(180);
        setPrefWidth(220);
        setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(this, Priority.ALWAYS);
        getStyleClass().add("metric-card");

        // Default styling — left accent border + shadow, no top/right/bottom border
        applyBaseStyle();

        // Top row: Icon and trend
        HBox topRow = new HBox();
        topRow.setAlignment(Pos.CENTER_LEFT);

        // Circular icon container (40x40)
        iconCircle = new StackPane();
        iconCircle.setMinSize(40, 40);
        iconCircle.setMaxSize(40, 40);
        iconCircle.getStyleClass().add("metric-icon-circle");

        statusIcon = new FontIcon(icon);
        statusIcon.setIconSize(20);
        statusIcon.setIconColor(Color.web(AppTheme.NEUTRAL));
        iconCircle.getChildren().add(statusIcon);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        // Trend indicator
        trendBox = new HBox(4);
        trendBox.setAlignment(Pos.CENTER_RIGHT);
        trendBox.setPadding(new Insets(4, 8, 4, 8));
        trendBox.setVisible(false);

        trendIcon = new FontIcon(FontAwesomeSolid.ARROW_UP);
        trendIcon.setIconSize(10);

        trendLabel = new Label();
        trendLabel.getStyleClass().add("metric-trend");

        trendBox.getChildren().addAll(trendIcon, trendLabel);

        topRow.getChildren().addAll(iconCircle, spacer, trendBox);

        // Title
        titleLabel = new Label(title.toUpperCase());
        titleLabel.getStyleClass().addAll("title", "metric-title");

        // Value
        String displayValue = (initialValue == null || initialValue.equals("-")) ? "--" : initialValue;
        valueLabel = new Label(displayValue);
        valueLabel.getStyleClass().addAll("value", "metric-value", "label-display");
        this.currentValue = initialValue != null ? initialValue : "-";

        // Subtitle
        subtitleLabel = new Label(subtitle != null ? subtitle : "");
        subtitleLabel.getStyleClass().add("metric-subtitle");
        subtitleLabel.setVisible(subtitle != null && !subtitle.isEmpty());
        subtitleLabel.setManaged(subtitle != null && !subtitle.isEmpty());

        getChildren().addAll(topRow, titleLabel, valueLabel, subtitleLabel);

        // Click support
        setOnMouseClicked(e -> {
            if (onAction != null) onAction.run();
        });

        // Hover effect — elevated shadow + subtle scale
        ScaleTransition scaleUp = new ScaleTransition(Duration.millis(AppTheme.ANIM_FAST), this);
        scaleUp.setToX(1.02);
        scaleUp.setToY(1.02);
        scaleUp.setInterpolator(Interpolator.EASE_OUT);

        ScaleTransition scaleDown = new ScaleTransition(Duration.millis(AppTheme.ANIM_FAST), this);
        scaleDown.setToX(1.0);
        scaleDown.setToY(1.0);
        scaleDown.setInterpolator(Interpolator.EASE_OUT);

        setOnMouseEntered(e -> {
            scaleDown.stop();
            scaleUp.playFromStart();
        });
        setOnMouseExited(e -> {
            scaleUp.stop();
            scaleDown.playFromStart();
        });

        // Stop animations when removed from scene to prevent leaks
        sceneProperty().addListener((obs, oldScene, newScene) -> {
            if (newScene == null) {
                scaleUp.stop();
                scaleDown.stop();
            }
        });
    }

    /**
     * Update the displayed value with optional animation.
     */
    public void setValue(String value) {
        setValue(value, true);
    }

    public void setValue(String value, boolean animate) {
        if (value == null) value = "-";
        String displayValue = value.equals("-") ? "--" : value;
        boolean isEmpty = displayValue.equals("--");

        if (animate && !value.equals(currentValue)) {
            FadeTransition fadeOut = new FadeTransition(Duration.millis(100), valueLabel);
            fadeOut.setFromValue(1.0);
            fadeOut.setToValue(0.5);

            fadeOut.setOnFinished(e -> {
                valueLabel.setText(displayValue);
                updateValueStyle(isEmpty);
                FadeTransition fadeIn = new FadeTransition(Duration.millis(100), valueLabel);
                fadeIn.setFromValue(0.5);
                fadeIn.setToValue(1.0);
                fadeIn.play();
            });
            fadeOut.play();
        } else {
            valueLabel.setText(displayValue);
            updateValueStyle(isEmpty);
        }
        this.currentValue = value;
    }

    private void updateValueStyle(boolean isEmpty) {
        valueLabel.getStyleClass().removeAll("label-display", "label-caption");
        valueLabel.getStyleClass().add(isEmpty ? "label-caption" : "label-display");
    }

    /**
     * Set the status color of the card.
     */
    public void setStatus(Status status) {
        this.currentStatus = status;
        this.accentColor = getStatusColor(status);
        statusIcon.setIconColor(Color.web(status == Status.NEUTRAL ? AppTheme.NEUTRAL : accentColor));

        // Update icon circle CSS class
        iconCircle.getStyleClass().removeAll("success", "warning", "danger", "primary");
        String iconClass = switch (status) {
            case NORMAL -> "success";
            case WARNING -> "warning";
            case CRITICAL -> "danger";
            case INFO -> "primary";
            case NEUTRAL -> null;
        };
        if (iconClass != null) {
            iconCircle.getStyleClass().add(iconClass);
        }
        applyBaseStyle();
    }

    /**
     * Set trend indicator (e.g., +5%, -2%).
     */
    public void setTrend(TrendDirection direction, String trendText) {
        trendBox.setVisible(true);
        trendLabel.setText(trendText);

        trendLabel.getStyleClass().removeAll("metric-trend-up", "metric-trend-down", "metric-trend-stable");
        switch (direction) {
            case UP -> {
                trendIcon.setIconCode(FontAwesomeSolid.ARROW_UP);
                trendIcon.setIconColor(Color.web(AppTheme.SUCCESS));
                trendLabel.getStyleClass().add("metric-trend-up");
            }
            case DOWN -> {
                trendIcon.setIconCode(FontAwesomeSolid.ARROW_DOWN);
                trendIcon.setIconColor(Color.web(AppTheme.DANGER));
                trendLabel.getStyleClass().add("metric-trend-down");
            }
            case STABLE -> {
                trendIcon.setIconCode(FontAwesomeSolid.MINUS);
                trendIcon.setIconColor(Color.web(AppTheme.NEUTRAL));
                trendLabel.getStyleClass().add("metric-trend-stable");
            }
        }
    }

    /**
     * Hide trend indicator.
     */
    public void hideTrend() {
        trendBox.setVisible(false);
    }

    /**
     * Set subtitle text.
     */
    public void setSubtitle(String subtitle) {
        subtitleLabel.setText(subtitle != null ? subtitle : "");
        subtitleLabel.setVisible(subtitle != null && !subtitle.isEmpty());
        subtitleLabel.setManaged(subtitle != null && !subtitle.isEmpty());
    }

    /**
     * Set tooltip for the card.
     */
    public void setCardTooltip(String text) {
        Tooltip tooltip = new Tooltip(text);
        tooltip.getStyleClass().add("font-sm");
        Tooltip.install(this, tooltip);
    }

    /**
     * Set click action for the card.
     */
    public void setOnAction(Runnable action) {
        this.onAction = action;
        setCursor(javafx.scene.Cursor.HAND);
    }

    /**
     * Fluent API for setting click action.
     */
    public MetricCard clickable(Runnable action) {
        setOnAction(action);
        return this;
    }

    /**
     * Get the value label for external updates.
     */
    public Label getValueLabel() {
        return valueLabel;
    }

    private void applyBaseStyle() {
        // Top accent border in the status color.
        setStyle("-fx-border-color: " + accentColor + ";");

        // Also apply a tinted icon-circle background class so the icon is
        // visually anchored in the same status hue. Guarded because
        // applyBaseStyle() is called from the constructor *before* iconCircle
        // has been initialized — the initial tint is applied automatically
        // when setStatus() fires later.
        if (iconCircle == null) return;
        String[] variants = {"success", "warning", "danger", "primary", "info", "neutral"};
        for (String v : variants) iconCircle.getStyleClass().remove(v);
        iconCircle.getStyleClass().add(switch (currentStatus) {
            case NORMAL -> "success";
            case WARNING -> "warning";
            case CRITICAL -> "danger";
            case INFO -> "info";
            case NEUTRAL -> "primary";
        });
    }

    private String getStatusColor(Status status) {
        return switch (status) {
            case NORMAL -> AppTheme.SUCCESS;
            case WARNING -> AppTheme.WARNING;
            case CRITICAL -> AppTheme.DANGER;
            case INFO -> AppTheme.INFO;
            case NEUTRAL -> AppTheme.NEUTRAL;
        };
    }

    private String getStatusBackground(Status status) {
        return switch (status) {
            case NORMAL -> AppTheme.SUCCESS_BG;
            case WARNING -> AppTheme.WARNING_BG;
            case CRITICAL -> AppTheme.DANGER_BG;
            case INFO -> AppTheme.INFO_BG;
            case NEUTRAL -> AppTheme.NEUTRAL_BG;
        };
    }
}
