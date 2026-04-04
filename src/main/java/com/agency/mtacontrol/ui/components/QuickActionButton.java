package com.agency.mtacontrol.ui.components;

import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import com.agency.mtacontrol.ui.theme.AppTheme;
import org.kordamp.ikonli.Ikon;
import org.kordamp.ikonli.javafx.FontIcon;

/**
 * Standardized quick action button for dashboard and toolbars.
 * Features: circular icon background, label, color variants, hover effects.
 */
public class QuickActionButton extends VBox {

    public enum Style {
        PRIMARY, SUCCESS, WARNING, DANGER, SECONDARY, PURPLE
    }

    private final FontIcon icon;
    private final StackPane iconCircle;
    private final Label label;
    private EventHandler<ActionEvent> onAction;

    private final Style buttonStyle;
    private String hoverBg;

    public QuickActionButton(String text, Ikon iconType) {
        this(text, iconType, Style.SECONDARY);
    }

    public QuickActionButton(String text, Ikon iconType, Style style) {
        super(8);
        this.buttonStyle = style;
        setAlignment(Pos.CENTER);
        setPadding(new Insets(14));
        setMinWidth(100);
        setPrefWidth(110);
        setCursor(Cursor.HAND);

        // Circular icon background (44x44)
        iconCircle = new StackPane();
        iconCircle.setMinSize(44, 44);
        iconCircle.setMaxSize(44, 44);
        iconCircle.setStyle("-fx-background-color: " + getHoverBg(style) + "; -fx-background-radius: 22;");

        icon = new FontIcon(iconType);
        icon.setIconSize(22);
        icon.setIconColor(Color.web(getIconColor(style)));
        iconCircle.getChildren().add(icon);

        // Label
        label = new Label(text);
        label.setStyle("-fx-font-size: 12px; -fx-font-weight: 600; -fx-text-fill: " + AppTheme.textPrimary() + ";");
        label.setWrapText(true);
        label.setAlignment(Pos.CENTER);

        getChildren().addAll(iconCircle, label);

        // Apply base styling — no border, clean look
        hoverBg = getHoverBg(style);
        applyBaseStyle();

        // Hover effects — shadow + bg tint
        setOnMouseEntered(e -> {
            setStyle("-fx-background-color: " + hoverBg + "; -fx-background-radius: 12; " +
                    "-fx-effect: " + AppTheme.SHADOW_SM + ";");
            icon.setIconColor(Color.web(getIconColor(style)));
        });

        setOnMouseExited(e -> applyBaseStyle());

        // Click handler
        setOnMouseClicked(e -> {
            if (onAction != null) {
                onAction.handle(new ActionEvent(this, null));
            }
        });

        // Press effect — smoother scale
        setOnMousePressed(e -> {
            setScaleX(0.97);
            setScaleY(0.97);
        });
        setOnMouseReleased(e -> {
            setScaleX(1.0);
            setScaleY(1.0);
        });
    }

    private void applyBaseStyle() {
        setStyle("-fx-background-color: transparent; -fx-background-radius: 12;");
    }

    private String getIconColor(Style style) {
        return switch (style) {
            case PRIMARY -> AppTheme.PRIMARY;
            case SUCCESS -> AppTheme.SUCCESS;
            case WARNING -> AppTheme.WARNING;
            case DANGER -> AppTheme.DANGER;
            case SECONDARY -> AppTheme.NEUTRAL;
            case PURPLE -> AppTheme.ACCENT;
        };
    }

    private String getHoverBg(Style style) {
        return switch (style) {
            case PRIMARY -> AppTheme.PRIMARY_SUBTLE;
            case SUCCESS -> AppTheme.SUCCESS_BG;
            case WARNING -> AppTheme.WARNING_BG;
            case DANGER -> AppTheme.DANGER_BG;
            case SECONDARY -> AppTheme.NEUTRAL_BG;
            case PURPLE -> AppTheme.ACCENT_LIGHT;
        };
    }

    /**
     * Set click action handler.
     */
    public void setOnAction(EventHandler<ActionEvent> handler) {
        this.onAction = handler;
    }

    /**
     * Set tooltip text.
     */
    public void setTooltipText(String text) {
        Tooltip tooltip = new Tooltip(text);
        tooltip.setStyle("-fx-font-size: 12px;");
        Tooltip.install(this, tooltip);
    }

    /**
     * Set enabled/disabled state.
     */
    public void setActionEnabled(boolean enabled) {
        setDisable(!enabled);
        setOpacity(enabled ? 1.0 : 0.5);
        setCursor(enabled ? Cursor.HAND : Cursor.DEFAULT);
    }

    /**
     * Update label text.
     */
    public void setText(String text) {
        label.setText(text);
    }

    /**
     * Update icon.
     */
    public void setIcon(Ikon iconType) {
        icon.setIconCode(iconType);
    }

    /**
     * Create a compact version (smaller padding).
     */
    public static QuickActionButton compact(String text, Ikon iconType, Style style) {
        QuickActionButton btn = new QuickActionButton(text, iconType, style);
        btn.setPadding(new Insets(8));
        btn.setMinWidth(80);
        btn.setPrefWidth(90);
        btn.iconCircle.setMinSize(36, 36);
        btn.iconCircle.setMaxSize(36, 36);
        btn.iconCircle.setStyle("-fx-background-color: " + btn.getHoverBg(style) + "; -fx-background-radius: 18;");
        btn.icon.setIconSize(18);
        btn.label.setStyle("-fx-font-size: 10px; -fx-font-weight: 600; -fx-text-fill: " + AppTheme.textPrimary() + ";");
        return btn;
    }
}
