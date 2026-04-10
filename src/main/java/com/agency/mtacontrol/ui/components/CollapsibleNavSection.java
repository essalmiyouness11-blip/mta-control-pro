package com.agency.mtacontrol.ui.components;

import javafx.animation.RotateTransition;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.util.Duration;
import com.agency.mtacontrol.ui.theme.AppTheme;
import org.kordamp.ikonli.Ikon;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

/**
 * Collapsible navigation section with header and expandable content.
 * Used for workflow-based sidebar organization.
 */
public class CollapsibleNavSection extends VBox {

    private final HBox header;
    private final VBox content;
    private final FontIcon chevronIcon;
    private final FontIcon sectionIcon;
    private final Label titleLabel;
    private final Label badgeLabel;
    private final String title;

    private boolean expanded = true;
    private boolean collapsible = true;
    private javafx.scene.control.Tooltip collapsedTooltip;

    // Colors (from AppTheme)
    private static final String COLOR_ICON = AppTheme.textTertiary();
    private static final String COLOR_ICON_ACTIVE = AppTheme.PRIMARY;
    private static final String COLOR_TEXT = AppTheme.textTertiary();
    private static final String COLOR_BADGE = AppTheme.PRIMARY;

    /** Optional per-section category accent color (e.g. AppTheme.CAT_AWS).
     *  When set, the section icon and a leading accent bar use this color,
     *  and all child NavigationItems inherit it via {@link #getCategoryColor()}.
     */
    private String categoryColor;

    public CollapsibleNavSection(String title, Ikon icon) {
        this(title, icon, true, null);
    }

    public CollapsibleNavSection(String title, Ikon icon, boolean collapsible) {
        this(title, icon, collapsible, null);
    }

    public CollapsibleNavSection(String title, Ikon icon, String categoryColor) {
        this(title, icon, true, categoryColor);
    }

    public CollapsibleNavSection(String title, Ikon icon, boolean collapsible, String categoryColor) {
        super(0);
        this.collapsible = collapsible;
        this.title = title;
        this.categoryColor = categoryColor;
        setFillWidth(true);

        // Header
        header = new HBox(10);
        header.setAlignment(Pos.CENTER_LEFT);
        header.setPadding(new Insets(10, 12, 10, 12));
        header.getStyleClass().add("collapsible-header");

        if (collapsible) {
            header.setCursor(Cursor.HAND);
        }

        // Leading category accent bar (4px colored stripe on the left edge)
        if (categoryColor != null) {
            Region accentBar = new Region();
            accentBar.setMinWidth(3);
            accentBar.setPrefWidth(3);
            accentBar.setMaxWidth(3);
            accentBar.setMinHeight(18);
            accentBar.setStyle("-fx-background-color: " + categoryColor + "; -fx-background-radius: 2;");
            header.getChildren().add(accentBar);
        }

        // Section icon — colored if a category accent is set
        sectionIcon = new FontIcon(icon);
        sectionIcon.setIconSize(14);
        sectionIcon.setIconColor(Color.web(categoryColor != null ? categoryColor : COLOR_ICON));

        // Title — uppercase with letter-spacing for modern look
        titleLabel = new Label(title.toUpperCase());
        titleLabel.setStyle("-fx-font-size: 11px; -fx-font-weight: 700; -fx-text-fill: " + COLOR_TEXT + ";");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        // Badge (optional, for counts)
        badgeLabel = new Label();
        badgeLabel.setStyle("-fx-font-size: 10px; -fx-font-weight: bold; -fx-text-fill: white; " +
                "-fx-background-color: " + COLOR_BADGE + "; -fx-padding: 2 6; -fx-background-radius: 10;");
        badgeLabel.setVisible(false);
        badgeLabel.setManaged(false);

        // Chevron icon for collapse indicator
        chevronIcon = new FontIcon(FontAwesomeSolid.CHEVRON_DOWN);
        chevronIcon.setIconSize(10);
        chevronIcon.setIconColor(Color.web(COLOR_ICON));
        chevronIcon.setVisible(collapsible);
        chevronIcon.setManaged(collapsible);

        header.getChildren().addAll(sectionIcon, titleLabel, spacer, badgeLabel, chevronIcon);

        // Content area
        content = new VBox(2);
        content.setPadding(new Insets(4, 0, 8, 0));
        content.setFillWidth(true);

        getChildren().addAll(header, content);

        // Click to toggle — hover effects handled by CSS (.collapsible-header:hover)
        if (collapsible) {
            header.setOnMouseClicked(e -> toggle());
        }
    }

    /** Returns this section's category accent color (or null if not themed). */
    public String getCategoryColor() {
        return categoryColor;
    }

    /**
     * Add a navigation item to the section. If the section has a category
     * color, the item inherits it so its active-state accent bar matches.
     */
    public void addNavItem(NavigationItem item) {
        if (categoryColor != null) {
            item.setCategoryColor(categoryColor);
        }
        content.getChildren().add(item);
    }

    /**
     * Add any node to the section content.
     */
    public void addContent(Node node) {
        content.getChildren().add(node);
    }

    /**
     * Clear all content.
     */
    public void clearContent() {
        content.getChildren().clear();
    }

    /**
     * Toggle expanded/collapsed state.
     */
    public void toggle() {
        if (!collapsible) return;

        expanded = !expanded;
        content.setVisible(expanded);
        content.setManaged(expanded);

        // Animate chevron rotation
        RotateTransition rotate = new RotateTransition(Duration.millis(150), chevronIcon);
        rotate.setToAngle(expanded ? 0 : -90);
        rotate.play();
    }

    /**
     * Set expanded state directly.
     */
    public void setExpanded(boolean expanded) {
        if (this.expanded != expanded) {
            toggle();
        }
    }

    /**
     * Check if section is expanded.
     */
    public boolean isExpanded() {
        return expanded;
    }

    /**
     * Set badge count (e.g., "3" for alerts).
     */
    public void setBadge(int count) {
        if (count > 0) {
            badgeLabel.setText(String.valueOf(count > 99 ? "99+" : count));
            badgeLabel.setVisible(true);
            badgeLabel.setManaged(true);
        } else {
            badgeLabel.setVisible(false);
            badgeLabel.setManaged(false);
        }
    }

    /**
     * Set badge text directly.
     */
    public void setBadge(String text) {
        if (text != null && !text.isEmpty()) {
            badgeLabel.setText(text);
            badgeLabel.setVisible(true);
            badgeLabel.setManaged(true);
        } else {
            badgeLabel.setVisible(false);
            badgeLabel.setManaged(false);
        }
    }

    /**
     * Set badge color.
     */
    public void setBadgeColor(String color) {
        badgeLabel.setStyle("-fx-font-size: 10px; -fx-font-weight: bold; -fx-text-fill: white; " +
                "-fx-background-color: " + color + "; -fx-padding: 2 6; -fx-background-radius: 10;");
    }

    /**
     * Highlight section (e.g., when an item inside is active).
     */
    public void setActive(boolean active) {
        if (active) {
            sectionIcon.setIconColor(Color.web(COLOR_ICON_ACTIVE));
            titleLabel.setStyle("-fx-font-size: 11px; -fx-font-weight: 700; -fx-text-fill: " + COLOR_ICON_ACTIVE + ";");
        } else {
            sectionIcon.setIconColor(Color.web(COLOR_ICON));
            titleLabel.setStyle("-fx-font-size: 11px; -fx-font-weight: 700; -fx-text-fill: " + COLOR_TEXT + ";");
        }
    }

    /**
     * Get the content VBox for direct manipulation.
     */
    public VBox getContent() {
        return content;
    }

    /**
     * Set collapsed sidebar mode. In this mode, only icons are shown
     * and the title/badge/chevron are hidden.
     */
    public void setCollapsedMode(boolean collapsed) {
        titleLabel.setVisible(!collapsed);
        titleLabel.setManaged(!collapsed);
        badgeLabel.setVisible(!collapsed && badgeLabel.getText() != null && !badgeLabel.getText().isEmpty());
        badgeLabel.setManaged(!collapsed && badgeLabel.getText() != null && !badgeLabel.getText().isEmpty());
        chevronIcon.setVisible(!collapsed && collapsible);
        chevronIcon.setManaged(!collapsed && collapsible);
        content.setVisible(!collapsed && expanded);
        content.setManaged(!collapsed && expanded);

        if (collapsed) {
            header.setPadding(new Insets(10, 0, 10, 0));
            header.setAlignment(Pos.CENTER);

            // Add tooltip showing section name
            collapsedTooltip = new javafx.scene.control.Tooltip(title);
            collapsedTooltip.getStyleClass().add("font-sm");
            javafx.scene.control.Tooltip.install(this, collapsedTooltip);

            // Add thin separator at bottom
            if (lookup(".collapsed-separator") == null) {
                Region sep = new Region();
                sep.setMaxHeight(1);
                sep.setStyle("-fx-background-color: " + AppTheme.border() + "; -fx-max-height: 1;");
                sep.getStyleClass().add("collapsed-separator");
                getChildren().add(sep);
            }
        } else {
            if (collapsedTooltip != null) {
                javafx.scene.control.Tooltip.uninstall(this, collapsedTooltip);
                collapsedTooltip = null;
            }
            // Remove separator
            getChildren().removeIf(node -> node.getStyleClass().contains("collapsed-separator"));

            header.setPadding(new Insets(10, 12, 10, 12));
            header.setAlignment(Pos.CENTER_LEFT);
        }
    }
}
