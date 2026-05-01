package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.model.Server;
import com.agency.mtacontrol.security.Permission;
import com.agency.mtacontrol.security.PermissionGuard;
import com.agency.mtacontrol.service.rename.RenameResult;
import com.agency.mtacontrol.service.rename.RenameService;
import com.agency.mtacontrol.service.rename.RenameTarget;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.scene.control.*;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One-stop wiring helper for the rename feature on a {@code TableView<Server>}.
 *
 * Surfaces (EC2 / Azure VMs / Manual Servers) call {@link #install} to add:
 * <ul>
 *   <li>Inline-edit on the supplied Name column — double-click to rename. Always on
 *       when the user has {@link Permission#INSTANCE_RENAME}; otherwise read-only.</li>
 *   <li>Context-menu items: <b>Rename…</b>, <b>Bulk Rename…</b>, <b>Copy Name</b>, <b>Copy Name(s)</b>.</li>
 * </ul>
 */
public final class RenameTableIntegration {

    private RenameTableIntegration() {}

    /**
     * Wire a Server-row table for renaming.
     *
     * @param table       the table to enrich
     * @param nameColumn  the existing Name column (its cell factory will be replaced)
     * @param service     surface-specific {@link RenameService}
     */
    public static void install(TableView<Server> table,
                               TableColumn<Server, String> nameColumn,
                               RenameService service) {
        // Always-on (gated only by permission). The cell factory checks the permission
        // each render, so a permission revoke takes effect immediately.
        BooleanProperty editEnabled = new SimpleBooleanProperty(true);
        editEnabled.bind(Bindings.createBooleanBinding(() -> true));

        // Inline-edit cell
        EditableNameCellFactory.install(
                nameColumn,
                editEnabled,
                Server::getId,
                Server::setLabel,
                service);

        // Context-menu items
        ContextMenu menu = table.getContextMenu();
        if (menu == null) {
            menu = new ContextMenu();
            table.setContextMenu(menu);
        }

        MenuItem renameItem = new MenuItem("Rename…");
        FontIcon renameIcon = new FontIcon(FontAwesomeSolid.PEN);
        renameIcon.setIconSize(13);
        renameItem.setGraphic(renameIcon);
        renameItem.setOnAction(e -> openRename(table, service, /*forceBulk=*/ false));

        MenuItem bulkRenameItem = new MenuItem("Bulk Rename…");
        FontIcon bulkIcon = new FontIcon(FontAwesomeSolid.LAYER_GROUP);
        bulkIcon.setIconSize(13);
        bulkRenameItem.setGraphic(bulkIcon);
        bulkRenameItem.setOnAction(e -> openRename(table, service, /*forceBulk=*/ true));

        MenuItem copyName = new MenuItem("Copy Name");
        FontIcon copyOneIcon = new FontIcon(FontAwesomeSolid.COPY);
        copyOneIcon.setIconSize(13);
        copyName.setGraphic(copyOneIcon);
        copyName.setOnAction(e -> {
            Server s = table.getSelectionModel().getSelectedItem();
            if (s != null && s.getLabel() != null) {
                copy(s.getLabel());
                ToastNotification.info("Copied " + s.getLabel());
            }
        });

        MenuItem copyNames = new MenuItem("Copy Name(s)");
        FontIcon copyManyIcon = new FontIcon(FontAwesomeSolid.COPY);
        copyManyIcon.setIconSize(13);
        copyNames.setGraphic(copyManyIcon);
        copyNames.setOnAction(e -> {
            List<Server> sel = new ArrayList<>(table.getSelectionModel().getSelectedItems());
            if (sel.isEmpty()) return;
            StringBuilder sb = new StringBuilder();
            for (Server s : sel) {
                if (s.getLabel() != null) sb.append(s.getLabel()).append('\n');
            }
            if (sb.length() > 0) {
                copy(sb.toString().trim());
                ToastNotification.info("Copied " + sel.size() + " name(s)");
            }
        });

        SeparatorMenuItem sep = new SeparatorMenuItem();

        // Insert at the top of the menu so they're easy to discover
        menu.getItems().addAll(0, List.of(renameItem, bulkRenameItem, copyName, copyNames, sep));

        // Permission-gate menu items
        renameItem.disableProperty().bind(PermissionGuard.hasPermission(Permission.INSTANCE_RENAME).not());
        bulkRenameItem.disableProperty().bind(PermissionGuard.hasPermission(Permission.INSTANCE_RENAME).not());

        // Adjust visibility on selection size — bulk only when 2+ rows selected.
        // Chain with any pre-existing onShowing handler so the surface's own
        // selection-aware logic (e.g. enable/disable Start/Stop) still runs.
        ContextMenu finalMenu = menu;
        javafx.event.EventHandler<javafx.stage.WindowEvent> prior = finalMenu.getOnShowing();
        finalMenu.setOnShowing(e -> {
            if (prior != null) prior.handle(e);
            int n = table.getSelectionModel().getSelectedItems().size();
            renameItem.setVisible(n == 1);
            bulkRenameItem.setVisible(n >= 2);
            copyName.setVisible(n == 1);
            copyNames.setVisible(n >= 2);
        });
    }

    // ------------------------------------------------------------------------

    private static void openRename(TableView<Server> table, RenameService service, boolean forceBulk) {
        if (!PermissionGuard.hasPermission(Permission.INSTANCE_RENAME).get()) {
            ToastNotification.warning("You don't have permission to rename instances");
            return;
        }
        List<Server> selection = new ArrayList<>(table.getSelectionModel().getSelectedItems());
        if (selection.isEmpty()) {
            ToastNotification.info("Select one or more rows to rename");
            return;
        }
        if (forceBulk && selection.size() == 1) {
            ToastNotification.info("Bulk Rename needs 2+ selected rows");
            return;
        }

        List<RenameTarget> targets = new ArrayList<>(selection.size());
        for (Server s : selection) {
            if (s.getId() == null || s.getId().isBlank()) continue;
            targets.add(new RenameTarget(s.getId(), s.getLabel(),
                    s.getAvailabilityZone() != null ? s.getAvailabilityZone() : s.getRegion()));
        }
        if (targets.isEmpty()) {
            ToastNotification.warning("Selected rows have no resource ID — cannot rename");
            return;
        }

        RenameDialog dialog = new RenameDialog(service.getResourceTypeLabel(), targets);
        dialog.initOwner(table.getScene() != null ? table.getScene().getWindow() : null);
        dialog.showAndWait().ifPresent(result -> submit(table, service, selection, result));
    }

    private static void submit(TableView<Server> table, RenameService service,
                               List<Server> rows, Map<String, String> renames) {
        if (renames.isEmpty()) return;

        // Snapshot old names for revert and toast
        Map<String, String> oldNames = new LinkedHashMap<>();
        for (Server s : rows) {
            if (renames.containsKey(s.getId())) {
                oldNames.put(s.getId(), s.getLabel() == null ? "" : s.getLabel());
                s.setLabel(renames.get(s.getId())); // optimistic
            }
        }
        table.refresh();

        service.renameBulk(renames).whenComplete((results, err) -> Platform.runLater(() -> {
            if (err != null) {
                revertAll(table, rows, oldNames);
                ToastNotification.error("Rename failed: " + err.getMessage());
                return;
            }
            int ok = 0, failed = 0;
            for (RenameResult r : results) {
                if (r.success()) {
                    ok++;
                } else {
                    failed++;
                    // Revert just the failures
                    String old = oldNames.get(r.resourceId());
                    if (old != null) {
                        for (Server s : rows) {
                            if (r.resourceId().equals(s.getId())) {
                                s.setLabel(old);
                                break;
                            }
                        }
                    }
                }
            }
            table.refresh();
            if (failed == 0) {
                ToastNotification.success("Renamed " + ok + " resource(s)");
            } else if (ok == 0) {
                ToastNotification.error("All " + failed + " renames failed");
            } else {
                ToastNotification.warning(ok + " renamed, " + failed + " failed — check audit log");
            }
        }));
    }

    private static void revertAll(TableView<Server> table, List<Server> rows, Map<String, String> oldNames) {
        for (Server s : rows) {
            String old = oldNames.get(s.getId());
            if (old != null) s.setLabel(old);
        }
        table.refresh();
    }

    private static void copy(String text) {
        ClipboardContent cc = new ClipboardContent();
        cc.putString(text);
        Clipboard.getSystemClipboard().setContent(cc);
    }
}
