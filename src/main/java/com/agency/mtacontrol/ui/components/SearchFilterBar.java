package com.agency.mtacontrol.ui.components;

import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import com.agency.mtacontrol.ui.theme.AppTheme;

import javafx.animation.PauseTransition;
import javafx.collections.ListChangeListener;
import javafx.util.Duration;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiPredicate;

/**
 * AWS-style search and filter bar component.
 * Supports attribute-based filtering like AWS Console.
 *
 * Usage:
 *   SearchFilterBar<Server> searchBar = new SearchFilterBar<>();
 *   searchBar.addFilterAttribute("Name", server -> server.getLabel());
 *   searchBar.addFilterAttribute("Instance ID", server -> server.getId());
 *   searchBar.setItems(allItems, filteredItems);
 */
public class SearchFilterBar<T> extends VBox {

    private final ComboBox<FilterAttribute<T>> attributeCombo;
    private final TextField searchField;
    private final HBox activeFiltersBox;
    private final ObservableList<ActiveFilter<T>> activeFilters = FXCollections.observableArrayList();
    private final List<FilterAttribute<T>> filterAttributes = new ArrayList<>();

    private ObservableList<T> sourceItems;
    private ObservableList<T> filteredItems;
    private ListChangeListener<T> sourceItemsListener;
    private PauseTransition debounce;
    private Button clearAllBtn;

    // Custom filter predicate for "All attributes" search
    private BiPredicate<T, String> allAttributesMatcher;

    public SearchFilterBar() {
        setSpacing(8);

        // Main search bar
        HBox searchBox = new HBox(8);
        searchBox.setAlignment(Pos.CENTER_LEFT);
        searchBox.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-border-color: " + AppTheme.border() + "; -fx-border-radius: 4; -fx-background-radius: 4; -fx-padding: 4 8;");

        // Filter icon
        FontIcon filterIcon = new FontIcon(FontAwesomeSolid.FILTER);
        filterIcon.setIconSize(14);
        filterIcon.setIconColor(Color.web(AppTheme.NEUTRAL_DARK));

        // Attribute selector combo
        attributeCombo = new ComboBox<>();
        attributeCombo.setPromptText("Filter by");
        attributeCombo.setPrefWidth(150);
        attributeCombo.setStyle("-fx-background-color: transparent; -fx-border-color: transparent;");

        // Custom cell factory for displaying attribute names
        attributeCombo.setCellFactory(lv -> new ListCell<>() {
            @Override
            protected void updateItem(FilterAttribute<T> item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : item.displayName());
            }
        });
        attributeCombo.setButtonCell(new ListCell<>() {
            @Override
            protected void updateItem(FilterAttribute<T> item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? "All attributes" : item.displayName());
            }
        });

        // Separator
        Label separator = new Label("|");
        separator.setStyle("-fx-text-fill: " + AppTheme.border() + ";");

        // Search field
        searchField = new TextField();
        searchField.setPromptText("Search...");
        searchField.setStyle("-fx-background-color: transparent; -fx-border-color: transparent;");
        HBox.setHgrow(searchField, Priority.ALWAYS);

        // Search icon
        FontIcon searchIcon = new FontIcon(FontAwesomeSolid.SEARCH);
        searchIcon.setIconSize(14);
        searchIcon.setIconColor(Color.web(AppTheme.NEUTRAL_LIGHT));

        // Clear button
        Button clearBtn = new Button();
        FontIcon clearIcon = new FontIcon(FontAwesomeSolid.TIMES);
        clearIcon.setIconSize(12);
        clearIcon.setIconColor(Color.web(AppTheme.NEUTRAL_LIGHT));
        clearBtn.setGraphic(clearIcon);
        clearBtn.setStyle("-fx-background-color: transparent; -fx-padding: 2;");
        clearBtn.setVisible(false);
        clearBtn.setOnAction(e -> {
            searchField.clear();
            clearBtn.setVisible(false);
        });

        // Debounced search: wait 250ms after last keystroke before filtering
        debounce = new PauseTransition(Duration.millis(250));
        debounce.setOnFinished(e -> applyFilters());

        // Show/hide clear button based on text
        searchField.textProperty().addListener((obs, oldVal, newVal) -> {
            clearBtn.setVisible(newVal != null && !newVal.isEmpty());
            debounce.playFromStart();
        });

        // Add filter on Enter key
        searchField.setOnAction(e -> {
            String text = searchField.getText().trim();
            if (!text.isEmpty()) {
                addActiveFilter(attributeCombo.getValue(), text);
                searchField.clear();
            }
        });

        searchBox.getChildren().addAll(filterIcon, attributeCombo, separator, searchField, searchIcon, clearBtn);

        // Active filters display
        activeFiltersBox = new HBox(8);
        activeFiltersBox.setAlignment(Pos.CENTER_LEFT);
        activeFiltersBox.setVisible(false);
        activeFiltersBox.setManaged(false);

        // Clear all button
        clearAllBtn = new Button("Clear filters");
        clearAllBtn.setStyle("-fx-background-color: transparent; -fx-text-fill: " + AppTheme.PRIMARY + "; -fx-font-size: 12px; -fx-cursor: hand;");
        clearAllBtn.setOnAction(e -> clearAllFilters());

        getChildren().addAll(searchBox, activeFiltersBox);

        // Clean up source items listener when removed from scene
        sceneProperty().addListener((obs, oldScene, newScene) -> {
            if (newScene == null && sourceItems != null && sourceItemsListener != null) {
                sourceItems.removeListener(sourceItemsListener);
            }
        });
    }

    /**
     * Add a filter attribute option.
     */
    public void addFilterAttribute(String displayName, java.util.function.Function<T, String> valueExtractor) {
        FilterAttribute<T> attr = new FilterAttribute<>(displayName, valueExtractor);
        filterAttributes.add(attr);
        attributeCombo.getItems().add(attr);
    }

    /**
     * Set the source and filtered items lists.
     */
    public void setItems(ObservableList<T> source, ObservableList<T> filtered) {
        // Remove previous listener if any
        if (this.sourceItems != null && this.sourceItemsListener != null) {
            this.sourceItems.removeListener(this.sourceItemsListener);
        }

        this.sourceItems = source;
        this.filteredItems = filtered;

        // Listen for source changes
        this.sourceItemsListener = c -> applyFilters();
        source.addListener(this.sourceItemsListener);
    }

    /**
     * Set custom matcher for "All attributes" search.
     */
    public void setAllAttributesMatcher(BiPredicate<T, String> matcher) {
        this.allAttributesMatcher = matcher;
    }

    /**
     * Add an active filter chip.
     */
    private void addActiveFilter(FilterAttribute<T> attribute, String value) {
        ActiveFilter<T> filter = new ActiveFilter<>(attribute, value);
        activeFilters.add(filter);

        // Create filter chip
        HBox chip = createFilterChip(filter);
        activeFiltersBox.getChildren().add(chip);

        // Add "Clear filters" button if not already present
        if (!activeFiltersBox.getChildren().contains(clearAllBtn)) {
            activeFiltersBox.getChildren().add(clearAllBtn);
        }

        // Show filters row
        activeFiltersBox.setVisible(true);
        activeFiltersBox.setManaged(true);

        applyFilters();
    }

    /**
     * Create a visual filter chip.
     */
    private HBox createFilterChip(ActiveFilter<T> filter) {
        HBox chip = new HBox(4);
        chip.setAlignment(Pos.CENTER_LEFT);
        chip.setStyle("-fx-background-color: " + AppTheme.PRIMARY_SUBTLE + "; -fx-background-radius: 4; -fx-padding: 4 8;");

        String attrName = filter.attribute() != null ? filter.attribute().displayName() : "All";
        Label label = new Label(attrName + " = " + filter.value());
        label.setStyle("-fx-font-size: 12px; -fx-text-fill: " + AppTheme.PRIMARY + ";");

        Button removeBtn = new Button();
        FontIcon removeIcon = new FontIcon(FontAwesomeSolid.TIMES);
        removeIcon.setIconSize(10);
        removeIcon.setIconColor(Color.web(AppTheme.PRIMARY));
        removeBtn.setGraphic(removeIcon);
        removeBtn.setStyle("-fx-background-color: transparent; -fx-padding: 0;");
        removeBtn.setOnAction(e -> removeFilter(filter, chip));

        chip.getChildren().addAll(label, removeBtn);
        return chip;
    }

    /**
     * Remove a filter.
     */
    private void removeFilter(ActiveFilter<T> filter, HBox chip) {
        activeFilters.remove(filter);
        activeFiltersBox.getChildren().remove(chip);

        if (activeFilters.isEmpty()) {
            activeFiltersBox.setVisible(false);
            activeFiltersBox.setManaged(false);
        }

        applyFilters();
    }

    /**
     * Clear all filters.
     */
    public void clearAllFilters() {
        activeFilters.clear();
        activeFiltersBox.getChildren().clear();
        activeFiltersBox.setVisible(false);
        activeFiltersBox.setManaged(false);
        searchField.clear();
        applyFilters();
    }

    /**
     * Apply all active filters and live search.
     */
    private void applyFilters() {
        if (sourceItems == null || filteredItems == null) return;

        String liveSearch = searchField.getText() != null ? searchField.getText().toLowerCase().trim() : "";
        FilterAttribute<T> selectedAttr = attributeCombo.getValue();

        List<T> result = sourceItems.stream()
                .filter(item -> matchesActiveFilters(item))
                .filter(item -> matchesLiveSearch(item, liveSearch, selectedAttr))
                .toList();

        filteredItems.setAll(result);
    }

    /**
     * Check if item matches all active filter chips.
     */
    private boolean matchesActiveFilters(T item) {
        for (ActiveFilter<T> filter : activeFilters) {
            if (!matchesFilter(item, filter)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Check if item matches a single filter.
     */
    private boolean matchesFilter(T item, ActiveFilter<T> filter) {
        String searchValue = filter.value().toLowerCase();

        if (filter.attribute() == null) {
            // Search all attributes
            return matchesAnyAttribute(item, searchValue);
        } else {
            // Search specific attribute
            String attrValue = filter.attribute().valueExtractor().apply(item);
            return attrValue != null && attrValue.toLowerCase().contains(searchValue);
        }
    }

    /**
     * Check if item matches live search text.
     */
    private boolean matchesLiveSearch(T item, String searchText, FilterAttribute<T> selectedAttr) {
        if (searchText.isEmpty()) return true;

        if (selectedAttr == null) {
            // Search all attributes
            return matchesAnyAttribute(item, searchText);
        } else {
            // Search specific attribute
            String attrValue = selectedAttr.valueExtractor().apply(item);
            return attrValue != null && attrValue.toLowerCase().contains(searchText);
        }
    }

    /**
     * Check if item matches any attribute.
     */
    private boolean matchesAnyAttribute(T item, String searchText) {
        // Use custom matcher if provided
        if (allAttributesMatcher != null) {
            return allAttributesMatcher.test(item, searchText);
        }

        // Otherwise search all registered attributes
        for (FilterAttribute<T> attr : filterAttributes) {
            String value = attr.valueExtractor().apply(item);
            if (value != null && value.toLowerCase().contains(searchText)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Get the search text property for external binding.
     */
    public StringProperty searchTextProperty() {
        return searchField.textProperty();
    }

    /**
     * Get number of active filters.
     */
    public int getActiveFilterCount() {
        return activeFilters.size();
    }

    // Record classes for filter data
    private record FilterAttribute<T>(String displayName, java.util.function.Function<T, String> valueExtractor) {}
    private record ActiveFilter<T>(FilterAttribute<T> attribute, String value) {}
}
