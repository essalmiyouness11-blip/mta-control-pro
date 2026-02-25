package com.agency.mtacontrol.ui.components;

import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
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
    private boolean selected = false;
    private EventHandler<ActionEvent> onAction;

    // Jira/Atlassian color palette (from AppTheme)
    private static final String COLOR_ICON_DEFAULT = AppTheme.NEUTRAL;
    private static final String COLOR_ICON_HOVER = AppTheme.NEUTRAL_DARK;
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

        getChildren().addAll(icon, label);

        // Hover effects
        setOnMouseEntered(e -> {
            if (!selected) {
                icon.setIconColor(Color.web(COLOR_ICON_HOVER));
            }
        });

        setOnMouseExited(e -> {
            if (!selected) {
                icon.setIconColor(Color.web(COLOR_ICON_DEFAULT));
            }
        });

        setOnMouseClicked(e -> {
            if (onAction != null) {
                onAction.handle(new ActionEvent(this, null));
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
            setStyle("-fx-border-width: 0 0 0 3; -fx-border-color: " + AppTheme.PRIMARY +
                    "; -fx-background-color: " + AppTheme.PRIMARY_SUBTLE + "; -fx-background-radius: 0 6 6 0;");
        } else {
            getStyleClass().remove("selected");
            icon.setIconColor(Color.web(COLOR_ICON_DEFAULT));
            setStyle("");
        }
    }

    public boolean isSelected() {
        return selected;
    }

    public void setOnAction(EventHandler<ActionEvent> handler) {
        this.onAction = handler;
    }

    /**
     * Set collapsed sidebar mode. In this mode, only the icon is shown.
     */
    public void setCollapsedMode(boolean collapsed) {
        label.setVisible(!collapsed);
        label.setManaged(!collapsed);
        if (collapsed) {
            setAlignment(Pos.CENTER);
        } else {
            setAlignment(Pos.CENTER_LEFT);
        }
    }
}
