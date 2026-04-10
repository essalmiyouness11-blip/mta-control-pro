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
    private final Region accentBar;
    private boolean selected = false;
    private EventHandler<ActionEvent> onAction;

    /** Optional category accent color inherited from the parent section.
     *  When set, the icon (when selected) and the leading accent bar use it. */
    private String categoryColor;

    // Jira/Atlassian color palette (from AppTheme)
    private static final String COLOR_ICON_DEFAULT = AppTheme.NEUTRAL;
    private static final String COLOR_ICON_SELECTED = AppTheme.PRIMARY;

    public NavigationItem(String text, Ikon iconType) {
        super(10);
        setAlignment(Pos.CENTER_LEFT);
        getStyleClass().add("nav-item");
        setCursor(Cursor.HAND);

        // Leading accent bar — invisible until the item is selected, then it
        // shows the parent section's category color.
        accentBar = new Region();
        accentBar.setMinWidth(3);
        accentBar.setPrefWidth(3);
        accentBar.setMaxWidth(3);
        accentBar.setMinHeight(18);
        accentBar.setVisible(false);
        accentBar.setManaged(true);
        accentBar.setStyle("-fx-background-color: transparent; -fx-background-radius: 2;");

        icon = new FontIcon(iconType);
        icon.setIconSize(18);
        icon.getStyleClass().add("icon");
        icon.setIconColor(Color.web(COLOR_ICON_DEFAULT));

        label = new Label(text);
        label.setStyle("-fx-font-weight: 500;");

        Tooltip tooltip = new Tooltip(text);
        tooltip.getStyleClass().add("font-sm");
        Tooltip.install(this, tooltip);

        badgeLabel = new Label();
        badgeLabel.setStyle("-fx-background-color: " + AppTheme.DANGER + "; -fx-text-fill: white; -fx-font-size: 10px; " +
            "-fx-padding: 1 6; -fx-background-radius: 10; -fx-font-weight: bold;");
        badgeLabel.setVisible(false);
        badgeLabel.setManaged(false);

        spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        getChildren().addAll(accentBar, icon, label, spacer, badgeLabel);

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
        String accent = categoryColor != null ? categoryColor : COLOR_ICON_SELECTED;
        if (selected) {
            if (!getStyleClass().contains("selected")) {
                getStyleClass().add("selected");
            }
            icon.setIconColor(Color.web(accent));
            accentBar.setStyle("-fx-background-color: " + accent + "; -fx-background-radius: 2;");
            accentBar.setVisible(true);
        } else {
            getStyleClass().remove("selected");
            icon.setIconColor(Color.web(COLOR_ICON_DEFAULT));
            accentBar.setVisible(false);
        }
    }

    /** Set the category accent color inherited from the parent CollapsibleNavSection. */
    public void setCategoryColor(String hex) {
        this.categoryColor = hex;
        // If already selected, re-apply styling so the new color takes effect.
        if (selected) setSelected(true);
    }

    /** Returns this item's category accent color (or null). */
    public String getCategoryColor() {
        return categoryColor;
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
