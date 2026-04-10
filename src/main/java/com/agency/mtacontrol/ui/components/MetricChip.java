package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.paint.Color;
import org.kordamp.ikonli.Ikon;
import org.kordamp.ikonli.javafx.FontIcon;

/**
 * Compact stat chip for inline metric display.
 *
 * Shows: optional icon → label → value (e.g. "Servers: 12" or "Errors: 3")
 *
 * Designed for status bars, breadcrumbs, counter strips — situations where
 * you want a small inline metric without the visual weight of a MetricCard.
 *
 * Usage:
 *   MetricChip serverCount = new MetricChip("Servers", FontAwesomeSolid.SERVER);
 *   serverCount.setValue("12");
 *   serverCount.setStatus(MetricChip.Status.SUCCESS);
 *
 *   MetricChip errors = new MetricChip("Errors", FontAwesomeSolid.EXCLAMATION_TRIANGLE)
 *       .withValue("3")
 *       .withStatus(MetricChip.Status.DANGER);
 */
public class MetricChip extends HBox {

    public enum Status {
        DEFAULT(AppTheme.NEUTRAL, "chip"),
        PRIMARY(AppTheme.PRIMARY, "chip-primary"),
        SUCCESS(AppTheme.SUCCESS, "chip-success"),
        WARNING(AppTheme.WARNING, "chip-warning"),
        DANGER(AppTheme.DANGER, "chip-danger");

        public final String color;
        public final String cssClass;

        Status(String color, String cssClass) {
            this.color = color;
            this.cssClass = cssClass;
        }
    }

    private final FontIcon icon;
    private final Label labelNode;
    private final Label valueNode;
    private Status currentStatus = Status.DEFAULT;

    public MetricChip(String label) {
        this(label, null);
    }

    public MetricChip(String label, Ikon iconType) {
        super(6);
        setAlignment(Pos.CENTER_LEFT);
        setPadding(new Insets(4, 10, 4, 10));
        getStyleClass().add("chip");

        if (iconType != null) {
            icon = new FontIcon(iconType);
            icon.setIconSize(11);
            icon.setIconColor(Color.web(AppTheme.NEUTRAL));
            getChildren().add(icon);
        } else {
            icon = null;
        }

        labelNode = new Label(label + ":");
        labelNode.getStyleClass().add("label-helper");

        valueNode = new Label("—");
        valueNode.getStyleClass().add("label-field");

        getChildren().addAll(labelNode, valueNode);
    }

    public MetricChip setValue(String value) {
        valueNode.setText(value != null ? value : "—");
        return this;
    }

    public MetricChip setValue(int value) {
        return setValue(String.valueOf(value));
    }

    public MetricChip setValue(long value) {
        return setValue(String.valueOf(value));
    }

    public MetricChip setStatus(Status status) {
        if (status == null) status = Status.DEFAULT;
        // Remove all chip variant classes, then add the new one
        getStyleClass().removeAll("chip", "chip-primary", "chip-success", "chip-warning", "chip-danger");
        getStyleClass().add(status.cssClass);
        if (icon != null) {
            icon.setIconColor(Color.web(status.color));
        }
        this.currentStatus = status;
        return this;
    }

    public MetricChip setTooltipText(String text) {
        if (text != null) {
            Tooltip.install(this, new Tooltip(text));
        }
        return this;
    }

    /** Fluent: set the value and return self for chaining. */
    public MetricChip withValue(String value) { return setValue(value); }
    public MetricChip withValue(int value) { return setValue(value); }
    public MetricChip withValue(long value) { return setValue(value); }

    /** Fluent: set the status and return self for chaining. */
    public MetricChip withStatus(Status status) { return setStatus(status); }

    /** Fluent: set tooltip and return self for chaining. */
    public MetricChip withTooltip(String text) { return setTooltipText(text); }

    public Status getStatus() {
        return currentStatus;
    }

    public String getValue() {
        return valueNode.getText();
    }
}
