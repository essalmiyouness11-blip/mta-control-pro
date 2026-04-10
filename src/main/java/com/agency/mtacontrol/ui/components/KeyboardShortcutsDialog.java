package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.ui.KeyboardShortcutManager;
import com.agency.mtacontrol.ui.ThemeManager;
import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Window;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import java.util.Map;

/**
 * Modal dialog that lets users view and rebind keyboard shortcuts.
 *
 * Click a shortcut cell to enter capture mode, then press any key (with
 * modifiers) to rebind. Conflicts with existing shortcuts are reported inline.
 */
public class KeyboardShortcutsDialog extends Dialog<Void> {

    private final KeyboardShortcutManager mgr = KeyboardShortcutManager.getInstance();
    private final ObservableList<Row> rows = FXCollections.observableArrayList();
    private final Label statusLabel = new Label();

    public static class Row {
        public final String actionKey;
        public final String label;
        public String shortcut;

        Row(String actionKey, String label, String shortcut) {
            this.actionKey = actionKey;
            this.label = label;
            this.shortcut = shortcut;
        }
    }

    public KeyboardShortcutsDialog(Window owner) {
        setTitle("Keyboard Shortcuts");
        initOwner(owner);
        initModality(Modality.APPLICATION_MODAL);

        VBox root = new VBox(AppTheme.SPACING_MD);
        root.setPadding(new Insets(AppTheme.SPACING_LG));
        root.setMinWidth(620);
        root.setMinHeight(480);

        FontIcon headerIcon = new FontIcon(FontAwesomeSolid.KEYBOARD);
        headerIcon.setIconSize(AppTheme.ICON_LG);
        headerIcon.setIconColor(AppTheme.color(AppTheme.PRIMARY));
        Label title = new Label("Customize Shortcuts");
        title.getStyleClass().add("label-subtitle");
        Label subtitle = new Label("Click a shortcut and press any key combination to rebind. Press Esc to cancel.");
        subtitle.getStyleClass().add("label-helper");
        HBox titleRow = new HBox(AppTheme.SPACING_SM, headerIcon, title);
        titleRow.setAlignment(Pos.CENTER_LEFT);
        VBox headerBox = new VBox(AppTheme.SPACING_XXS, titleRow, subtitle);

        TableView<Row> table = new TableView<>(rows);
        table.setFixedCellSize(AppTheme.HEIGHT_TABLE_ROW);
        table.getStyleClass().add("card-flat");
        VBox.setVgrow(table, Priority.ALWAYS);

        TableColumn<Row, String> actionCol = new TableColumn<>("Action");
        actionCol.setCellValueFactory(cd -> new javafx.beans.property.SimpleStringProperty(cd.getValue().label));
        actionCol.setPrefWidth(260);

        TableColumn<Row, Row> shortcutCol = new TableColumn<>("Shortcut");
        shortcutCol.setCellValueFactory(cd -> new javafx.beans.property.SimpleObjectProperty<>(cd.getValue()));
        shortcutCol.setPrefWidth(260);
        shortcutCol.setCellFactory(col -> new ShortcutCell());
        table.getColumns().add(actionCol);
        table.getColumns().add(shortcutCol);

        statusLabel.getStyleClass().add("label-helper");

        Button resetBtn = new Button("Reset to Defaults");
        FontIcon resetIcon = new FontIcon(FontAwesomeSolid.UNDO);
        resetIcon.setIconSize(AppTheme.ICON_SM);
        resetBtn.setGraphic(resetIcon);
        resetBtn.getStyleClass().addAll("button", "button-ghost");
        resetBtn.setOnAction(e -> {
            mgr.resetToDefaults();
            reload();
            statusLabel.setText("Shortcuts reset to defaults");
        });

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox footer = new HBox(AppTheme.SPACING_SM, resetBtn, spacer, statusLabel);
        footer.setAlignment(Pos.CENTER_LEFT);

        root.getChildren().addAll(headerBox, table, footer);

        getDialogPane().setContent(root);
        getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
        getDialogPane().getStyleClass().add("bg-surface");

        try {
            Scene scene = getDialogPane().getScene();
            if (scene != null) ThemeManager.getInstance().applyThemeToScene(scene);
        } catch (Exception ignored) {}

        reload();
    }

    private void reload() {
        rows.clear();
        Map<String, KeyCombination> bindings = mgr.getBindings();
        for (String actionKey : bindings.keySet()) {
            String label = labelFor(actionKey);
            if (label == null) continue;
            KeyCombination kc = bindings.get(actionKey);
            rows.add(new Row(actionKey, label, kc != null ? kc.getDisplayText() : ""));
        }
    }

    private static String labelFor(String actionKey) {
        return switch (actionKey) {
            case KeyboardShortcutManager.ACTION_REFRESH -> "Refresh current view";
            case KeyboardShortcutManager.ACTION_RELEASE_SELECTED -> "Release selected IPs";
            case KeyboardShortcutManager.ACTION_COPY -> "Copy selection";
            case KeyboardShortcutManager.ACTION_SEARCH -> "Focus search";
            case KeyboardShortcutManager.ACTION_TOGGLE_DARK_MODE -> "Toggle dark mode";
            case KeyboardShortcutManager.ACTION_SELECT_ALL -> "Select all";
            case KeyboardShortcutManager.ACTION_ESCAPE -> "Cancel / close";
            case KeyboardShortcutManager.ACTION_NEW -> "New item";
            case KeyboardShortcutManager.ACTION_SAVE -> "Save";
            case KeyboardShortcutManager.ACTION_UNDO -> "Undo";
            case KeyboardShortcutManager.ACTION_REDO -> "Redo";
            case KeyboardShortcutManager.ACTION_HELP -> "Help";
            case KeyboardShortcutManager.ACTION_SWITCH_ACCOUNT -> "Switch cloud account";
            default -> null;
        };
    }

    private class ShortcutCell extends TableCell<Row, Row> {
        private final Label badge = new Label();
        private boolean capturing = false;

        ShortcutCell() {
            badge.getStyleClass().add("kbd-badge");
            badge.setStyle("-fx-background-color: " + AppTheme.bgSecondary() + "; "
                    + "-fx-padding: 3 10; -fx-background-radius: 6; -fx-font-family: 'JetBrains Mono', monospace;");
            setOnMouseClicked(ev -> {
                if (getItem() == null) return;
                if (!capturing) startCapture();
            });
        }

        @Override
        protected void updateItem(Row item, boolean empty) {
            super.updateItem(item, empty);
            if (empty || item == null) {
                setGraphic(null);
                return;
            }
            badge.setText(item.shortcut == null || item.shortcut.isEmpty() ? "(unbound)" : item.shortcut);
            setGraphic(badge);
        }

        private void startCapture() {
            capturing = true;
            badge.setText("Press keys…");
            badge.setStyle("-fx-background-color: " + AppTheme.PRIMARY + "20; "
                    + "-fx-text-fill: " + AppTheme.PRIMARY + "; "
                    + "-fx-padding: 3 10; -fx-background-radius: 6; -fx-font-family: 'JetBrains Mono', monospace;");
            requestFocus();
            setFocusTraversable(true);
            getScene().addEventFilter(KeyEvent.KEY_PRESSED, captureHandler);
        }

        private final javafx.event.EventHandler<KeyEvent> captureHandler = e -> {
            if (!capturing) return;
            e.consume();
            KeyCode code = e.getCode();
            if (code == KeyCode.ESCAPE) {
                cancelCapture();
                return;
            }
            if (code.isModifierKey()) return; // wait for non-modifier

            KeyCombination combo = new KeyCodeCombination(code,
                    e.isShiftDown() ? KeyCombination.ModifierValue.DOWN : KeyCombination.ModifierValue.UP,
                    e.isControlDown() ? KeyCombination.ModifierValue.DOWN : KeyCombination.ModifierValue.UP,
                    e.isAltDown() ? KeyCombination.ModifierValue.DOWN : KeyCombination.ModifierValue.UP,
                    KeyCombination.ModifierValue.UP, KeyCombination.ModifierValue.UP);

            Row row = getItem();
            boolean ok = mgr.rebind(row.actionKey, combo);
            if (!ok) {
                statusLabel.setText("'" + combo.getDisplayText() + "' is already bound — try another.");
            } else {
                row.shortcut = combo.getDisplayText();
                statusLabel.setText("Rebound " + row.label + " → " + combo.getDisplayText());
            }
            cancelCapture();
            reload();
        };

        private void cancelCapture() {
            capturing = false;
            if (getScene() != null) {
                getScene().removeEventFilter(KeyEvent.KEY_PRESSED, captureHandler);
            }
            badge.setStyle("-fx-background-color: " + AppTheme.bgSecondary() + "; "
                    + "-fx-padding: 3 10; -fx-background-radius: 6; -fx-font-family: 'JetBrains Mono', monospace;");
            Row r = getItem();
            if (r != null) badge.setText(r.shortcut);
        }
    }
}
