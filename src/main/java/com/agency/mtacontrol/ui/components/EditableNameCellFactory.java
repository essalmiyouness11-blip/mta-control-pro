package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.security.Permission;
import com.agency.mtacontrol.security.PermissionGuard;
import com.agency.mtacontrol.service.rename.RenameResult;
import com.agency.mtacontrol.service.rename.RenameService;
import javafx.application.Platform;
import javafx.beans.property.BooleanProperty;
import javafx.scene.control.*;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.util.Callback;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import java.util.function.BiConsumer;
import java.util.function.Function;

/**
 * Reusable inline-edit cell factory for an "Instance Name" column.
 *
 * Wires a {@link TableColumn} so that:
 * <ul>
 *   <li>Default render is a plain label.</li>
 *   <li>Double-click (when {@code editModeEnabled} is true AND user has
 *       {@link Permission#INSTANCE_RENAME}) swaps the cell to a {@link TextField}.</li>
 *   <li>Enter commits — calls {@link RenameService#rename(String, String)} async,
 *       optimistic UI applies the new name immediately, on AWS error reverts and
 *       flashes the cell red with a toast.</li>
 *   <li>Esc cancels.</li>
 * </ul>
 *
 * Surfaces own the toggle ({@code BooleanProperty}) and persist its state per-table.
 *
 * @param <T> the row item type
 */
public final class EditableNameCellFactory {

    private EditableNameCellFactory() {}

    /**
     * Install the inline-edit cell on {@code nameColumn}.
     *
     * @param nameColumn        the Name column to wire
     * @param editModeEnabled   toggle property — when false, cell is read-only
     * @param resourceIdGetter  extracts the rename target id (e.g. instance id) from a row
     * @param applyNewName      mutates the row item with the new name (optimistic UI);
     *                          called again with the old name on AWS failure to revert
     * @param service           backend rename service for this surface
     */
    public static <T> void install(
            TableColumn<T, String> nameColumn,
            BooleanProperty editModeEnabled,
            Function<T, String> resourceIdGetter,
            BiConsumer<T, String> applyNewName,
            RenameService service) {

        nameColumn.setCellFactory(buildFactory(editModeEnabled, resourceIdGetter, applyNewName, service));
    }

    public static <T> Callback<TableColumn<T, String>, TableCell<T, String>> buildFactory(
            BooleanProperty editModeEnabled,
            Function<T, String> resourceIdGetter,
            BiConsumer<T, String> applyNewName,
            RenameService service) {
        return col -> new InlineNameCell<>(editModeEnabled, resourceIdGetter, applyNewName, service);
    }

    // ----------------------------------------------------------------------

    private static final class InlineNameCell<T> extends TableCell<T, String> {

        private final BooleanProperty editModeEnabled;
        private final Function<T, String> resourceIdGetter;
        private final BiConsumer<T, String> applyNewName;
        private final RenameService service;

        private TextField editor;
        private boolean editing;
        private boolean pending;

        InlineNameCell(BooleanProperty editModeEnabled,
                       Function<T, String> resourceIdGetter,
                       BiConsumer<T, String> applyNewName,
                       RenameService service) {
            this.editModeEnabled = editModeEnabled;
            this.resourceIdGetter = resourceIdGetter;
            this.applyNewName = applyNewName;
            this.service = service;

            setOnMouseClicked(ev -> {
                if (ev.getClickCount() == 2 && !isEmpty() && !pending && canEdit()) {
                    startEdit();
                    ev.consume();
                }
            });
        }

        private boolean canEdit() {
            return editModeEnabled.get() && PermissionGuard.hasPermission(Permission.INSTANCE_RENAME).get();
        }

        @Override
        public void startEdit() {
            if (editing || isEmpty() || !canEdit()) return;
            editing = true;
            String current = getItem() == null ? "" : getItem();

            editor = new TextField(current);
            editor.getStyleClass().add("styled-input");
            editor.setOnKeyPressed(e -> {
                if (e.getCode() == KeyCode.ENTER) {
                    commit(editor.getText());
                    e.consume();
                } else if (e.getCode() == KeyCode.ESCAPE) {
                    cancel();
                    e.consume();
                } else if (e.getCode() == KeyCode.TAB) {
                    commit(editor.getText());
                    // JavaFX moves focus on TAB by default — let it propagate
                }
            });
            editor.focusedProperty().addListener((o, was, focused) -> {
                if (!focused && editing) commit(editor.getText());
            });

            setText(null);
            setGraphic(editor);
            Platform.runLater(() -> {
                editor.requestFocus();
                editor.selectAll();
            });
        }

        private void cancel() {
            editing = false;
            editor = null;
            setGraphic(null);
            setText(getItem());
        }

        private void commit(String typed) {
            if (!editing) return;
            editing = false;
            String newName = typed == null ? "" : typed.trim();
            String oldName = getItem() == null ? "" : getItem();

            if (newName.isEmpty() || newName.equals(oldName)) {
                cancel();
                return;
            }

            T row = getTableRow() == null ? null : getTableRow().getItem();
            if (row == null) {
                cancel();
                return;
            }
            String resourceId = resourceIdGetter.apply(row);
            if (resourceId == null || resourceId.isBlank()) {
                ToastNotification.error("Cannot rename: missing resource id");
                cancel();
                return;
            }

            // Optimistic UI: show new name immediately, then call service.
            setGraphic(spinnerWithText(newName));
            setText(null);
            applyNewName.accept(row, newName);
            pending = true;

            service.rename(resourceId, newName).whenComplete((res, err) -> Platform.runLater(() -> {
                pending = false;
                if (err != null) {
                    revert(row, oldName, err.getMessage());
                    return;
                }
                if (res == null || !res.success()) {
                    revert(row, oldName, res == null ? "Unknown error" : res.errorMessage());
                    return;
                }
                applySuccess(res);
            }));
        }

        private void revert(T row, String oldName, String error) {
            applyNewName.accept(row, oldName);
            setGraphic(null);
            setText(oldName);
            getTableView().refresh();
            ToastNotification.error("Rename failed: " + (error == null ? "AWS error" : error));
        }

        private void applySuccess(RenameResult res) {
            setGraphic(null);
            setText(res.newName());
            getTableView().refresh();
            ToastNotification.success("Renamed to " + res.newName());
        }

        private HBox spinnerWithText(String text) {
            ProgressIndicator spinner = new ProgressIndicator();
            spinner.setMaxSize(14, 14);
            spinner.setPrefSize(14, 14);
            Label l = new Label(text);
            HBox box = new HBox(6, spinner, l);
            HBox.setHgrow(l, Priority.ALWAYS);
            return box;
        }

        @Override
        protected void updateItem(String item, boolean empty) {
            super.updateItem(item, empty);
            if (editing) return; // don't clobber the editor mid-render
            if (empty || item == null) {
                setText(null);
                setGraphic(null);
                return;
            }
            setText(item);
            // Tiny pencil affordance when editor mode is on
            if (canEdit() && !pending) {
                FontIcon pencil = new FontIcon(FontAwesomeSolid.PEN);
                pencil.setIconSize(10);
                pencil.setOpacity(0.4);
                setGraphic(pencil);
                setContentDisplay(ContentDisplay.RIGHT);
            } else {
                setGraphic(null);
            }
        }
    }
}
