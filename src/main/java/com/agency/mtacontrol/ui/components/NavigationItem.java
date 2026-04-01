package com.agency.mtacontrol.ui.components;

import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import com.agency.mtacontrol.ui.theme.AppTheme;
import org.kordamp.ikonli.Ikon;
import org.kordamp.ikonli.javafx.FontIcon;

/**
 * Navigation item component for the sidebar.
 * Professional IT theme with modern styling.
 */
public class NavigationItem extends HBox {

    private final Label label;
    private final FontIcon icon;
    private final Label badgeLabel;
    private final Region spacer;
    private boolean selected = false;
    private EventHandler<ActionEvent> onAction;

    // Jira/Atlassian color palette (from AppTheme)
    private static final String COLOR_ICON_DEFAULT = AppTheme.NEUTRAL;
    private static final String COLOR_ICON_SELECTED = AppTheme.PRIMARY;

    public NavigationItem(String text, Ikon iconType) {
        super(12);
        setAlignment(Pos.CENTER_LEFT);
        getStyleClass().add("nav-item");
        setCursor(Cursor.HAND);

        icon = new FontIcon(iconType);
        icon.setIconSize(18);
        icon.getStyleClass().add("icon");
        icon.setIconColor(Color.web(COLOR_ICON_DEFAULT));

        label = new Label(text);
        label.setStyle("-fx-font-weight: 500;");

        Tooltip tooltip = new Tooltip(text);
        tooltip.setStyle("-fx-font-size: 12px;");
        Tooltip.install(this, tooltip);

        badgeLabel = new Label();
        badgeLabel.setStyle("-fx-background-color: " + AppTheme.DANGER + "; -fx-text-fill: white; -fx-font-size: 10px; " +
            "-fx-padding: 1 6; -fx-background-radius: 10; -fx-font-weight: bold;");
        badgeLabel.setVisible(false);
        badgeLabel.setManaged(false);

        spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        getChildren().addAll(icon, label, spacer, badgeLabel);

        // Click handler — hover effects handled by CSS (.side-nav .nav-item:hover)
        setOnMouseClicked(e -> {
            if (onAction != null) {
                onAction.handle(new ActionEvent(this, null));
            }
        });

        // Keyboard accessibility
        setFocusTraversable(true);
        setOnKeyPressed(e -> {
            if (e.getCode() == javafx.scene.input.KeyCode.ENTER || e.getCode() == javafx.scene.input.KeyCode.SPACE) {
                if (onAction != null) onAction.handle(new ActionEvent(this, null));
                e.consume();
            }
        });
    }

    public void setSelected(boolean selected) {
        this.selected = selected;
        if (selected) {
            if (!getStyleClass().contains("selected")) {
                getStyleClass().add("selected");
            }
            icon.setIconColor(Color.web(COLOR_ICON_SELECTED));
        } else {
            getStyleClass().remove("selected");
            icon.setIconColor(Color.web(COLOR_ICON_DEFAULT));
        }
    }

    public boolean isSelected() {
        return selected;
    }

    public void setOnAction(EventHandler<ActionEvent> handler) {
        this.onAction = handler;
    }

    /**
     * Set badge count. Hidden when count <= 0.
     */
    public void setBadge(int count) {
        if (count <= 0) {
            badgeLabel.setVisible(false);
            badgeLabel.setManaged(false);
        } else {
            badgeLabel.setText(String.valueOf(count));
            badgeLabel.setVisible(true);
            badgeLabel.setManaged(true);
        }
    }

    /**
     * Set badge with custom text and color.
     */
    public void setBadge(String text, String color) {
        if (text == null || text.isEmpty()) {
            badgeLabel.setVisible(false);
            badgeLabel.setManaged(false);
        } else {
            badgeLabel.setText(text);
            badgeLabel.setStyle("-fx-background-color: " + color + "; -fx-text-fill: white; -fx-font-size: 10px; " +
                "-fx-padding: 1 6; -fx-background-radius: 10; -fx-font-weight: bold;");
            badgeLabel.setVisible(true);
            badgeLabel.setManaged(true);
        }
    }

    /**
     * Clear the badge.
     */
    public void clearBadge() {
        badgeLabel.setVisible(false);
        badgeLabel.setManaged(false);
    }

    /**
     * Set collapsed sidebar mode. In this mode, only the icon is shown.
     */
    public void setCollapsedMode(boolean collapsed) {
        label.setVisible(!collapsed);
        label.setManaged(!collapsed);
        spacer.setVisible(!collapsed);
        spacer.setManaged(!collapsed);
        if (badgeLabel != null) {
            badgeLabel.setVisible(!collapsed && badgeLabel.getText() != null && !badgeLabel.getText().isEmpty());
            badgeLabel.setManaged(!collapsed && badgeLabel.getText() != null && !badgeLabel.getText().isEmpty());
        }
        if (collapsed) {
            setAlignment(Pos.CENTER);
        } else {
            setAlignment(Pos.CENTER_LEFT);
        }
    }
}
