package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import org.kordamp.ikonli.Ikon;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

/**
 * Reusable status badge component for displaying status indicators.
 * Supports multiple visual styles: pill, dot, outline, and minimal.
 */
public class StatusBadge extends HBox {

    public enum Style {
        PILL,       // Colored background with text
        DOT,        // Dot indicator with text
        OUTLINE,    // Outlined with colored border
        MINIMAL,    // Just text with color
        ICON        // Icon with text
    }

    public enum Status {
        SUCCESS(AppTheme.SUCCESS, AppTheme.SUCCESS_BG, AppTheme.SUCCESS_DARK, FontAwesomeSolid.CHECK_CIRCLE),
        WARNING(AppTheme.WARNING, AppTheme.WARNING_BG, AppTheme.WARNING_DARK, FontAwesomeSolid.EXCLAMATION_TRIANGLE),
        DANGER(AppTheme.DANGER, AppTheme.DANGER_BG, AppTheme.DANGER_DARK, FontAwesomeSolid.TIMES_CIRCLE),
        INFO(AppTheme.PRIMARY, AppTheme.INFO_BG, AppTheme.PRIMARY_HOVER, FontAwesomeSolid.INFO_CIRCLE),
        NEUTRAL(AppTheme.NEUTRAL, AppTheme.NEUTRAL_BG, AppTheme.NEUTRAL_DARK, FontAwesomeSolid.CIRCLE),
        ACTIVE(AppTheme.SUCCESS, AppTheme.SUCCESS_BG, AppTheme.SUCCESS_DARK, FontAwesomeSolid.CIRCLE),
        INACTIVE(AppTheme.NEUTRAL, AppTheme.NEUTRAL_BG, AppTheme.NEUTRAL_DARK, FontAwesomeSolid.CIRCLE),
        PENDING(AppTheme.WARNING, AppTheme.WARNING_BG, AppTheme.WARNING_DARK, FontAwesomeSolid.CLOCK),
        RUNNING(AppTheme.SUCCESS, AppTheme.SUCCESS_BG, AppTheme.SUCCESS_DARK, FontAwesomeSolid.PLAY),
        STOPPED(AppTheme.NEUTRAL, AppTheme.NEUTRAL_BG, AppTheme.NEUTRAL_DARK, FontAwesomeSolid.STOP),
        ERROR(AppTheme.DANGER, AppTheme.DANGER_BG, AppTheme.DANGER_DARK, FontAwesomeSolid.EXCLAMATION_CIRCLE);

        private final String color;
        private final String bgColor;
        private final String textColor;
        private final Ikon icon;

        Status(String color, String bgColor, String textColor, Ikon icon) {
            this.color = color;
            this.bgColor = bgColor;
            this.textColor = textColor;
            this.icon = icon;
        }

        public String getColor() { return color; }
        public String getBgColor() { return bgColor; }
        public String getTextColor() { return textColor; }
        public Ikon getIcon() { return icon; }
    }

    private final Label textLabel;
    private Region dot;
    private FontIcon iconElement;
    private Status currentStatus;
    private Style currentStyle;

    /**
     * Create a status badge with default pill style.
     */
    public StatusBadge(String text, Status status) {
        this(text, status, Style.PILL);
    }

    /**
     * Create a status badge with specified style.
     */
    public StatusBadge(String text, Status status, Style style) {
        super(AppTheme.SPACING_XS);
        setAlignment(Pos.CENTER_LEFT);

        textLabel = new Label(text);
        currentStatus = status;
        currentStyle = style;

        applyStyle(status, style);
    }

    // ==================== Styling ====================

    private static final java.util.List<String> ALL_STYLE_CLASSES = java.util.List.of(
        "badge-pill", "badge-dot", "badge-outline", "badge-minimal", "badge-icon-style",
        "badge-status-success", "badge-status-warning", "badge-status-danger", "badge-status-info",
        "badge-status-neutral", "badge-status-active", "badge-status-inactive", "badge-status-pending",
        "badge-status-running", "badge-status-stopped", "badge-status-error"
    );

    private String getStatusCssClass(Status status) {
        return switch (status) {
            case SUCCESS -> "badge-status-success";
            case WARNING -> "badge-status-warning";
            case DANGER -> "badge-status-danger";
            case INFO -> "badge-status-info";
            case NEUTRAL -> "badge-status-neutral";
            case ACTIVE -> "badge-status-active";
            case INACTIVE -> "badge-status-inactive";
            case PENDING -> "badge-status-pending";
            case RUNNING -> "badge-status-running";
            case STOPPED -> "badge-status-stopped";
            case ERROR -> "badge-status-error";
        };
    }

    private void applyStyle(Status status, Style style) {
        getChildren().clear();
        setStyle("");
        getStyleClass().removeAll(ALL_STYLE_CLASSES);
        String statusClass = getStatusCssClass(status);

        switch (style) {
            case PILL -> applyPillStyle(status, statusClass);
            case DOT -> applyDotStyle(status, statusClass);
            case OUTLINE -> applyOutlineStyle(status, statusClass);
            case MINIMAL -> applyMinimalStyle(status, statusClass);
            case ICON -> applyIconStyle(status, statusClass);
        }
    }

    private void applyPillStyle(Status status, String statusClass) {
        setPadding(new Insets(4, 12, 4, 12));
        getStyleClass().addAll("badge-pill", statusClass);
        getChildren().add(textLabel);
    }

    private void applyDotStyle(Status status, String statusClass) {
        setPadding(new Insets(4, 10, 4, 10));
        setSpacing(AppTheme.SPACING_SM);
        getStyleClass().addAll("badge-pill", statusClass);

        dot = new Region();
        dot.setMinSize(8, 8);
        dot.setMaxSize(8, 8);
        dot.getStyleClass().add("badge-dot");

        getChildren().addAll(dot, textLabel);
    }

    private void applyOutlineStyle(Status status, String statusClass) {
        setPadding(new Insets(4, 12, 4, 12));
        getStyleClass().addAll("badge-outline", statusClass);
        getChildren().add(textLabel);
    }

    private void applyMinimalStyle(Status status, String statusClass) {
        setPadding(new Insets(0));
        setSpacing(AppTheme.SPACING_XS);
        getStyleClass().addAll("badge-minimal", statusClass);

        dot = new Region();
        dot.setMinSize(6, 6);
        dot.setMaxSize(6, 6);
        dot.getStyleClass().add("badge-dot");

        getChildren().addAll(dot, textLabel);
    }

    private void applyIconStyle(Status status, String statusClass) {
        setPadding(new Insets(4, 12, 4, 10));
        setSpacing(AppTheme.SPACING_SM);
        getStyleClass().addAll("badge-icon-style", statusClass);

        iconElement = new FontIcon(status.getIcon());
        iconElement.setIconSize(12);
        iconElement.setIconColor(Color.web(status.getColor()));

        getChildren().addAll(iconElement, textLabel);
    }

    // ==================== Updates ====================

    /**
     * Update the status.
     */
    public StatusBadge setStatus(Status status) {
        this.currentStatus = status;
        applyStyle(status, currentStyle);
        return this;
    }

    /**
     * Update the style.
     */
    public StatusBadge setBadgeStyle(Style style) {
        this.currentStyle = style;
        applyStyle(currentStatus, style);
        return this;
    }

    /**
     * Update the text.
     */
    public StatusBadge setText(String text) {
        textLabel.setText(text);
        return this;
    }

    /**
     * Set a tooltip.
     */
    public StatusBadge setTooltipText(String tooltip) {
        Tooltip.install(this, new Tooltip(tooltip));
        return this;
    }

    /**
     * Get the current status.
     */
    public Status getStatus() {
        return currentStatus;
    }

    /**
     * Get the current style.
     */
    public Style getBadgeStyle() {
        return currentStyle;
    }

    /**
     * Get the current text.
     */
    public String getText() {
        return textLabel.getText();
    }

    // ==================== Static Factory Methods ====================

    /**
     * Create a badge from a status string.
     */
    public static StatusBadge fromString(String statusText) {
        return fromString(statusText, Style.PILL);
    }

    /**
     * Create a badge from a status string with specified style.
     */
    public static StatusBadge fromString(String statusText, Style style) {
        Status status = parseStatus(statusText);
        return new StatusBadge(capitalizeFirst(statusText), status, style);
    }

    /**
     * Create a running status badge.
     */
    public static StatusBadge running() {
        return new StatusBadge("Running", Status.RUNNING, Style.DOT);
    }

    /**
     * Create a stopped status badge.
     */
    public static StatusBadge stopped() {
        return new StatusBadge("Stopped", Status.STOPPED, Style.DOT);
    }

    /**
     * Create a pending status badge.
     */
    public static StatusBadge pending() {
        return new StatusBadge("Pending", Status.PENDING, Style.DOT);
    }

    /**
     * Create an active status badge.
     */
    public static StatusBadge active() {
        return new StatusBadge("Active", Status.ACTIVE, Style.DOT);
    }

    /**
     * Create an inactive status badge.
     */
    public static StatusBadge inactive() {
        return new StatusBadge("Inactive", Status.INACTIVE, Style.DOT);
    }

    /**
     * Create a success status badge.
     */
    public static StatusBadge success(String text) {
        return new StatusBadge(text, Status.SUCCESS, Style.PILL);
    }

    /**
     * Create a warning status badge.
     */
    public static StatusBadge warning(String text) {
        return new StatusBadge(text, Status.WARNING, Style.PILL);
    }

    /**
     * Create an error status badge.
     */
    public static StatusBadge error(String text) {
        return new StatusBadge(text, Status.ERROR, Style.PILL);
    }

    /**
     * Create an info status badge.
     */
    public static StatusBadge info(String text) {
        return new StatusBadge(text, Status.INFO, Style.PILL);
    }

    /**
     * Create a count badge.
     */
    public static StatusBadge count(int count) {
        Status status = count > 0 ? Status.INFO : Status.NEUTRAL;
        return new StatusBadge(String.valueOf(count), status, Style.PILL);
    }

    /**
     * Create a health status badge.
     */
    public static StatusBadge health(boolean healthy) {
        return healthy
            ? new StatusBadge("Healthy", Status.SUCCESS, Style.ICON)
            : new StatusBadge("Unhealthy", Status.DANGER, Style.ICON);
    }

    /**
     * Create a connection status badge.
     */
    public static StatusBadge connected(boolean connected) {
        return connected
            ? new StatusBadge("Connected", Status.SUCCESS, Style.DOT)
            : new StatusBadge("Disconnected", Status.DANGER, Style.DOT);
    }

    // ==================== Helpers ====================

    private static Status parseStatus(String statusText) {
        if (statusText == null) return Status.NEUTRAL;

        return switch (statusText.toUpperCase()) {
            case "RUNNING", "ACTIVE", "HEALTHY", "AVAILABLE", "CONNECTED", "SUCCESS", "OK", "UP" ->
                Status.SUCCESS;
            case "STOPPED", "TERMINATED", "INACTIVE", "DISCONNECTED", "DOWN" ->
                Status.INACTIVE;
            case "PENDING", "STARTING", "STOPPING", "INITIALIZING", "LOADING" ->
                Status.PENDING;
            case "ERROR", "FAILED", "UNHEALTHY", "CRITICAL" ->
                Status.ERROR;
            case "WARNING", "DEGRADED" ->
                Status.WARNING;
            case "INFO" ->
                Status.INFO;
            default -> Status.NEUTRAL;
        };
    }

    private static String capitalizeFirst(String str) {
        if (str == null || str.isEmpty()) return str;
        return str.substring(0, 1).toUpperCase() + str.substring(1).toLowerCase();
    }
}
