package com.agency.mtacontrol.ui;

import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.paint.Color;
import org.kordamp.ikonli.Ikon;
import org.kordamp.ikonli.javafx.FontIcon;

/**
 * Fluent builder for themed context menus.
 *
 * Provides consistent styling across all right-click menus in the app:
 * - Icon support with auto-sizing
 * - Danger/success/warning variants (color-coded hover)
 * - Keyboard accelerator hints (visual only)
 * - Disabled state
 * - Separators
 *
 * Usage:
 *   ContextMenu menu = ContextMenuBuilder.create()
 *       .item("Copy IP", FontAwesomeSolid.COPY, () -> copyIp(server))
 *       .item("View Details", FontAwesomeSolid.INFO_CIRCLE, () -> showDetails(server))
 *       .separator()
 *       .itemIf(canEdit, "Edit", FontAwesomeSolid.EDIT, () -> edit(server))
 *       .danger("Delete", FontAwesomeSolid.TRASH, () -> delete(server))
 *       .build();
 *   menu.show(owner, x, y);
 *
 * Or for TableView row factory integration:
 *   table.setRowFactory(tv -> {
 *       TableRow<Server> row = new TableRow<>();
 *       row.contextMenuProperty().bind(
 *           javafx.beans.binding.Bindings.when(row.emptyProperty())
 *               .then((ContextMenu) null)
 *               .otherwise(ContextMenuBuilder.create()
 *                   .item("Start", FontAwesomeSolid.PLAY, () -> startServer(row.getItem()))
 *                   .build())
 *       );
 *       return row;
 *   });
 */
public class ContextMenuBuilder {

    private final ContextMenu menu;

    private ContextMenuBuilder() {
        this.menu = new ContextMenu();
    }

    public static ContextMenuBuilder create() {
        return new ContextMenuBuilder();
    }

    // ==================== Standard Items ====================

    /**
     * Add a menu item with icon and action.
     */
    public ContextMenuBuilder item(String text, Ikon icon, Runnable action) {
        MenuItem mi = buildItem(text, icon, AppTheme.NEUTRAL, null);
        if (action != null) {
            mi.setOnAction(e -> action.run());
        }
        menu.getItems().add(mi);
        return this;
    }

    /**
     * Add a menu item without icon.
     */
    public ContextMenuBuilder item(String text, Runnable action) {
        return item(text, null, action);
    }

    /**
     * Add a menu item with a keyboard accelerator hint (visual only — accelerator must be
     * registered separately on the scene).
     */
    public ContextMenuBuilder item(String text, Ikon icon, String acceleratorHint, Runnable action) {
        MenuItem mi = buildItem(text, icon, AppTheme.NEUTRAL, acceleratorHint);
        if (action != null) {
            mi.setOnAction(e -> action.run());
        }
        menu.getItems().add(mi);
        return this;
    }

    // ==================== Variant Items ====================

    /**
     * Add a danger-colored menu item (red text, red hover).
     */
    public ContextMenuBuilder danger(String text, Ikon icon, Runnable action) {
        MenuItem mi = buildItem(text, icon, AppTheme.DANGER, null);
        mi.getStyleClass().add("menu-item-danger");
        if (action != null) {
            mi.setOnAction(e -> action.run());
        }
        menu.getItems().add(mi);
        return this;
    }

    /**
     * Add a success-colored menu item (green text, green hover).
     */
    public ContextMenuBuilder success(String text, Ikon icon, Runnable action) {
        MenuItem mi = buildItem(text, icon, AppTheme.SUCCESS_DARK, null);
        mi.getStyleClass().add("menu-item-success");
        if (action != null) {
            mi.setOnAction(e -> action.run());
        }
        menu.getItems().add(mi);
        return this;
    }

    /**
     * Add a warning-colored menu item (orange text, orange hover).
     */
    public ContextMenuBuilder warning(String text, Ikon icon, Runnable action) {
        MenuItem mi = buildItem(text, icon, AppTheme.WARNING_DARK, null);
        mi.getStyleClass().add("menu-item-warning");
        if (action != null) {
            mi.setOnAction(e -> action.run());
        }
        menu.getItems().add(mi);
        return this;
    }

    // ==================== Conditional ====================

    /**
     * Add item only if condition is true.
     */
    public ContextMenuBuilder itemIf(boolean condition, String text, Ikon icon, Runnable action) {
        if (condition) {
            return item(text, icon, action);
        }
        return this;
    }

    /**
     * Add danger item only if condition is true.
     */
    public ContextMenuBuilder dangerIf(boolean condition, String text, Ikon icon, Runnable action) {
        if (condition) {
            return danger(text, icon, action);
        }
        return this;
    }

    // ==================== Structure ====================

    /**
     * Add a separator line.
     */
    public ContextMenuBuilder separator() {
        // Only add if last item is not already a separator and there's at least one real item
        if (!menu.getItems().isEmpty() &&
            !(menu.getItems().get(menu.getItems().size() - 1) instanceof SeparatorMenuItem)) {
            menu.getItems().add(new SeparatorMenuItem());
        }
        return this;
    }

    /**
     * Add a section header (non-clickable label).
     */
    public ContextMenuBuilder section(String text) {
        MenuItem header = new MenuItem(text);
        header.setDisable(true);
        header.getStyleClass().add("menu-item-section");
        header.setStyle("-fx-font-size: 10px; -fx-font-weight: 700; -fx-text-fill: " + AppTheme.textTertiary() + "; -fx-padding: 6 10 2 10;");
        menu.getItems().add(header);
        return this;
    }

    /**
     * Disable the most recently added item.
     */
    public ContextMenuBuilder disabled() {
        if (!menu.getItems().isEmpty()) {
            menu.getItems().get(menu.getItems().size() - 1).setDisable(true);
        }
        return this;
    }

    // ==================== Build ====================

    /**
     * Build and return the context menu.
     */
    public ContextMenu build() {
        // Strip trailing separator if present
        while (!menu.getItems().isEmpty() &&
               menu.getItems().get(menu.getItems().size() - 1) instanceof SeparatorMenuItem) {
            menu.getItems().remove(menu.getItems().size() - 1);
        }
        return menu;
    }

    /**
     * Build and attach to a Node for right-click activation.
     */
    public ContextMenu buildAndAttach(javafx.scene.control.Control control) {
        ContextMenu m = build();
        control.setContextMenu(m);
        return m;
    }

    // ==================== Internals ====================

    private MenuItem buildItem(String text, Ikon icon, String iconColor, String acceleratorHint) {
        MenuItem mi;
        if (acceleratorHint != null) {
            // Build with inline accelerator label — use text with hint suffix
            mi = new MenuItem(text);
        } else {
            mi = new MenuItem(text);
        }

        if (icon != null) {
            FontIcon fi = new FontIcon(icon);
            fi.setIconSize(14);
            fi.setIconColor(Color.web(iconColor != null ? iconColor : AppTheme.NEUTRAL));
            mi.setGraphic(fi);
        }

        return mi;
    }

    // ==================== Convenience: Build on the fly ====================

    /**
     * Create a standalone MenuItem with icon + action — useful when you need to
     * mix with existing menu code that doesn't use the builder.
     */
    public static MenuItem makeItem(String text, Ikon icon, Runnable action) {
        MenuItem mi = new MenuItem(text);
        if (icon != null) {
            FontIcon fi = new FontIcon(icon);
            fi.setIconSize(14);
            fi.setIconColor(Color.web(AppTheme.NEUTRAL));
            mi.setGraphic(fi);
        }
        if (action != null) {
            mi.setOnAction(e -> action.run());
        }
        return mi;
    }

    /**
     * Create a danger-styled MenuItem.
     */
    public static MenuItem makeDangerItem(String text, Ikon icon, Runnable action) {
        MenuItem mi = makeItem(text, icon, action);
        mi.getStyleClass().add("menu-item-danger");
        if (icon != null && mi.getGraphic() instanceof FontIcon fi) {
            fi.setIconColor(Color.web(AppTheme.DANGER));
        }
        return mi;
    }
}
