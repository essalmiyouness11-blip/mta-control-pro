package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Multi-select picker that displays selected items as removable chips and
 * provides a search/autocomplete TextField for adding new ones.
 *
 * Better than ComboBox-with-checkboxes for tag-style selections — users can
 * see all selected items at a glance and remove individual chips.
 *
 * Features:
 * - Selected items shown as removable chips with X buttons
 * - Search field below filters available options as user types
 * - Click an option from the dropdown to add it
 * - Enter on search field adds the top match
 * - Backspace on empty search field removes the last chip
 * - Optional toString function for custom display
 *
 * Usage:
 *   MultiSelectChipPicker<Server> picker = new MultiSelectChipPicker<>();
 *   picker.setAvailable(allServers);
 *   picker.setLabelFunction(Server::getDisplayName);
 *   picker.setOnChange(selected -> updatePreview(selected));
 *   container.getChildren().add(picker);
 */
public class MultiSelectChipPicker<T> extends VBox {

    private final FlowPane chipsArea;
    private final TextField searchField;
    private final Label placeholderLabel;
    private final ContextMenu suggestionMenu;
    private final ObservableList<T> available = FXCollections.observableArrayList();
    private final ObservableList<T> selected = FXCollections.observableArrayList();
    private Function<T, String> labelFunction = Object::toString;
    private Consumer<List<T>> onChange;

    public MultiSelectChipPicker() {
        setSpacing(6);

        // Chips area + search field combined into one bordered container
        VBox container = new VBox(6);
        container.setPadding(new Insets(6, 8, 6, 8));
        container.getStyleClass().add("styled-input");

        chipsArea = new FlowPane(6, 6);
        chipsArea.setAlignment(Pos.CENTER_LEFT);

        placeholderLabel = new Label("No items selected");
        placeholderLabel.getStyleClass().add("label-helper");

        searchField = new TextField();
        searchField.setPromptText("Type to search and add...");
        searchField.setStyle("-fx-background-color: transparent; -fx-border-color: transparent; -fx-padding: 2 0;");

        suggestionMenu = new ContextMenu();
        suggestionMenu.setAutoHide(true);

        container.getChildren().addAll(chipsArea, searchField);
        getChildren().add(container);

        // Listeners
        searchField.textProperty().addListener((obs, old, val) -> updateSuggestions(val));
        searchField.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ENTER) {
                acceptTopSuggestion();
                e.consume();
            } else if (e.getCode() == KeyCode.BACK_SPACE && searchField.getText().isEmpty() && !selected.isEmpty()) {
                T last = selected.get(selected.size() - 1);
                removeItem(last);
            } else if (e.getCode() == KeyCode.ESCAPE) {
                suggestionMenu.hide();
            }
        });
        searchField.focusedProperty().addListener((obs, was, isFocused) -> {
            if (isFocused) {
                updateSuggestions(searchField.getText());
            }
        });

        selected.addListener((javafx.collections.ListChangeListener<T>) c -> {
            rebuildChips();
            if (onChange != null) onChange.accept(new ArrayList<>(selected));
        });

        rebuildChips();
    }

    // ==================== Public API ====================

    public void setAvailable(Collection<T> items) {
        available.setAll(items);
    }

    public void setSelected(Collection<T> items) {
        selected.setAll(items);
    }

    public List<T> getSelected() {
        return new ArrayList<>(selected);
    }

    public MultiSelectChipPicker<T> setLabelFunction(Function<T, String> fn) {
        this.labelFunction = fn != null ? fn : Object::toString;
        rebuildChips();
        return this;
    }

    public MultiSelectChipPicker<T> setOnChange(Consumer<List<T>> handler) {
        this.onChange = handler;
        return this;
    }

    public void clear() {
        selected.clear();
    }

    public void addItem(T item) {
        if (item != null && !selected.contains(item)) {
            selected.add(item);
        }
    }

    public void removeItem(T item) {
        selected.remove(item);
    }

    // ==================== Internals ====================

    private void rebuildChips() {
        chipsArea.getChildren().clear();
        if (selected.isEmpty()) {
            chipsArea.getChildren().add(placeholderLabel);
            return;
        }
        for (T item : selected) {
            chipsArea.getChildren().add(buildChip(item));
        }
    }

    private HBox buildChip(T item) {
        HBox chip = new HBox(4);
        chip.setAlignment(Pos.CENTER_LEFT);
        chip.setPadding(new Insets(3, 4, 3, 8));
        chip.getStyleClass().addAll("chip", "chip-primary");

        Label label = new Label(labelFunction.apply(item));
        label.setStyle("-fx-text-fill: " + AppTheme.PRIMARY + "; -fx-font-size: 11px; -fx-font-weight: 600;");

        FontIcon removeIcon = new FontIcon(FontAwesomeSolid.TIMES);
        removeIcon.setIconSize(10);
        removeIcon.setIconColor(javafx.scene.paint.Color.web(AppTheme.PRIMARY));
        Label removeBtn = new Label();
        removeBtn.setGraphic(removeIcon);
        removeBtn.setCursor(javafx.scene.Cursor.HAND);
        removeBtn.setPadding(new Insets(0, 2, 0, 2));
        removeBtn.setOnMouseClicked(e -> removeItem(item));

        chip.getChildren().addAll(label, removeBtn);
        return chip;
    }

    private void updateSuggestions(String query) {
        suggestionMenu.getItems().clear();

        String q = query != null ? query.toLowerCase().trim() : "";
        int max = 8;
        int count = 0;

        for (T item : available) {
            if (selected.contains(item)) continue;
            String label = labelFunction.apply(item);
            if (label == null) continue;
            if (!q.isEmpty() && !label.toLowerCase().contains(q)) continue;

            MenuItem mi = new MenuItem(label);
            T finalItem = item;
            mi.setOnAction(e -> {
                addItem(finalItem);
                searchField.clear();
                searchField.requestFocus();
            });
            suggestionMenu.getItems().add(mi);

            count++;
            if (count >= max) break;
        }

        if (suggestionMenu.getItems().isEmpty()) {
            suggestionMenu.hide();
        } else {
            if (!suggestionMenu.isShowing()) {
                suggestionMenu.show(searchField,
                    searchField.localToScreen(0, searchField.getHeight()).getX(),
                    searchField.localToScreen(0, searchField.getHeight()).getY());
            }
        }
    }

    private void acceptTopSuggestion() {
        if (suggestionMenu.getItems().isEmpty()) return;
        MenuItem first = suggestionMenu.getItems().get(0);
        if (first.getOnAction() != null) {
            first.getOnAction().handle(null);
        }
    }
}
