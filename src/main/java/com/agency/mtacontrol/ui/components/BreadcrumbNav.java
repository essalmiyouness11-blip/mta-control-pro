package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.paint.Color;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import java.util.ArrayList;
import java.util.List;

/**
 * Breadcrumb navigation component for showing current location in the app.
 * Displays a clickable path like: Dashboard > AWS Cloud > EC2 Instances
 */
public class BreadcrumbNav extends HBox {

    private final List<BreadcrumbItem> items = new ArrayList<>();

    public BreadcrumbNav() {
        super(6);
        setAlignment(Pos.CENTER_LEFT);
        setStyle("-fx-padding: 8 16;");
    }

    /**
     * Set the breadcrumb path.
     */
    public void setPath(String... segments) {
        setPath(null, segments);
    }

    /**
     * Set the breadcrumb path with a click handler for the non-final segments.
     */
    public void setPath(Runnable onHomeClick, String... segments) {
        getChildren().clear();
        items.clear();

        // Home icon
        FontIcon homeIcon = new FontIcon(FontAwesomeSolid.HOME);
        homeIcon.setIconSize(12);
        homeIcon.setIconColor(Color.web(AppTheme.NEUTRAL));
        Label homeLabel = new Label();
        homeLabel.setGraphic(homeIcon);
        homeLabel.setCursor(Cursor.HAND);
        homeLabel.getStyleClass().add("breadcrumb-link");
        if (onHomeClick != null) {
            homeLabel.setOnMouseClicked(e -> onHomeClick.run());
        }
        getChildren().add(homeLabel);

        for (int i = 0; i < segments.length; i++) {
            // Separator chevron
            FontIcon chevron = new FontIcon(FontAwesomeSolid.CHEVRON_RIGHT);
            chevron.setIconSize(8);
            chevron.setIconColor(Color.web(AppTheme.NEUTRAL_LIGHT));
            getChildren().add(chevron);

            boolean isLast = (i == segments.length - 1);
            Label segmentLabel = new Label(segments[i]);

            if (isLast) {
                // Current page - not clickable, bold
                segmentLabel.getStyleClass().add("breadcrumb-current");
            } else {
                // Clickable ancestor — hover handled by CSS (.breadcrumb-link:hover)
                segmentLabel.getStyleClass().add("breadcrumb-link");
                segmentLabel.setCursor(Cursor.HAND);
            }

            BreadcrumbItem item = new BreadcrumbItem(segments[i], segmentLabel);
            items.add(item);
            getChildren().add(segmentLabel);
        }
    }

    /**
     * Set click handler for a specific breadcrumb segment (by index, 0-based).
     */
    public void setSegmentAction(int index, Runnable action) {
        if (index >= 0 && index < items.size()) {
            items.get(index).label().setOnMouseClicked(e -> action.run());
        }
    }

    private record BreadcrumbItem(String text, Label label) {}
}
