package com.agency.mtacontrol.ui;

import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.Side;
import javafx.scene.control.*;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import org.kordamp.ikonli.Ikon;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import java.io.File;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * Enhances any TableView with professional features:
 * - Column visibility toggle (dropdown menu to show/hide columns)
 * - Export to CSV/clipboard
 * - Row count display
 * - Search/filter integration
 * - Right-click context menu
 *
 * Usage:
 *   var enhancer = new TableViewEnhancer<>(tableView);
 *   toolbar.getChildren().add(enhancer.buildToolbar());
 *   enhancer.attachContextMenu(item -> "Copy IP", item -> copyToClipboard(item.getIp()));
 */
public class TableViewEnhancer<T> {

    private final TableView<T> table;
    private final Label rowCountLabel;
    private final Label selectionCountLabel;
    private ContextMenu columnVisibilityMenu;

    public TableViewEnhancer(TableView<T> table) {
        this.table = table;
        this.rowCountLabel = new Label("0 rows");
        this.rowCountLabel.getStyleClass().add("label-helper");
        this.selectionCountLabel = new Label();
        this.selectionCountLabel.getStyleClass().add("label-helper");
        this.selectionCountLabel.setVisible(false);
        this.selectionCountLabel.setManaged(false);

        // Auto-update row count
        table.getItems().addListener((javafx.collections.ListChangeListener<T>) c -> updateRowCount());
        updateRowCount();

        // Selection count
        table.getSelectionModel().getSelectedItems().addListener(
            (javafx.collections.ListChangeListener<T>) c -> updateSelectionCount());

        // Ctrl+C to copy selected rows
        table.setOnKeyPressed(e -> {
            if (e.isControlDown() && e.getCode() == KeyCode.C) {
                copySelectedToClipboard();
                e.consume();
            }
        });
    }

    /**
     * Build a toolbar HBox with column visibility toggle, export button, and row count.
     * Add this above your TableView.
     */
    public HBox buildToolbar() {
        HBox toolbar = new HBox(8);
        toolbar.setAlignment(Pos.CENTER_LEFT);
        toolbar.setPadding(new Insets(8, 12, 8, 12));
        toolbar.getStyleClass().add("toolbar-container");

        // Column visibility button
        Button columnsBtn = new Button("Columns");
        FontIcon columnsIcon = new FontIcon(FontAwesomeSolid.COLUMNS);
        columnsIcon.setIconSize(12);
        columnsBtn.setGraphic(columnsIcon);
        columnsBtn.getStyleClass().addAll("button", "button-sm");
        columnsBtn.setOnAction(e -> showColumnVisibilityMenu(columnsBtn));

        // Export button
        MenuButton exportBtn = new MenuButton("Export");
        FontIcon exportIcon = new FontIcon(FontAwesomeSolid.DOWNLOAD);
        exportIcon.setIconSize(12);
        exportBtn.setGraphic(exportIcon);
        exportBtn.getStyleClass().addAll("button", "button-sm");

        MenuItem exportCsv = new MenuItem("Export to CSV");
        FontIcon csvIcon = new FontIcon(FontAwesomeSolid.FILE_CSV);
        csvIcon.setIconSize(14);
        exportCsv.setGraphic(csvIcon);
        exportCsv.setOnAction(e -> exportToCsv());

        MenuItem copyAll = new MenuItem("Copy All to Clipboard");
        FontIcon copyIcon = new FontIcon(FontAwesomeSolid.CLIPBOARD);
        copyIcon.setIconSize(14);
        copyAll.setGraphic(copyIcon);
        copyAll.setOnAction(e -> copyAllToClipboard());

        MenuItem copySelected = new MenuItem("Copy Selected");
        FontIcon copySelIcon = new FontIcon(FontAwesomeSolid.CHECK_SQUARE);
        copySelIcon.setIconSize(14);
        copySelected.setGraphic(copySelIcon);
        copySelected.setOnAction(e -> copySelectedToClipboard());

        exportBtn.getItems().addAll(exportCsv, copyAll, copySelected);

        // Spacer
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        // Row count + selection count
        HBox countBox = new HBox(8, selectionCountLabel, rowCountLabel);
        countBox.setAlignment(Pos.CENTER_RIGHT);

        toolbar.getChildren().addAll(columnsBtn, exportBtn, spacer, countBox);
        return toolbar;
    }

    /**
     * Build a compact toolbar with just the essentials (columns + export icon buttons).
     */
    public HBox buildCompactToolbar() {
        HBox toolbar = new HBox(4);
        toolbar.setAlignment(Pos.CENTER_RIGHT);
        toolbar.setPadding(new Insets(4, 8, 4, 8));

        Button columnsBtn = new Button();
        FontIcon columnsIcon = new FontIcon(FontAwesomeSolid.COLUMNS);
        columnsIcon.setIconSize(14);
        columnsBtn.setGraphic(columnsIcon);
        columnsBtn.getStyleClass().addAll("button", "button-icon");
        columnsBtn.setTooltip(new Tooltip("Toggle columns"));
        columnsBtn.setOnAction(e -> showColumnVisibilityMenu(columnsBtn));

        Button exportBtn = new Button();
        FontIcon exportIcon = new FontIcon(FontAwesomeSolid.DOWNLOAD);
        exportIcon.setIconSize(14);
        exportBtn.setGraphic(exportIcon);
        exportBtn.getStyleClass().addAll("button", "button-icon");
        exportBtn.setTooltip(new Tooltip("Export to CSV"));
        exportBtn.setOnAction(e -> exportToCsv());

        Button copyBtn = new Button();
        FontIcon copyIcon = new FontIcon(FontAwesomeSolid.CLIPBOARD);
        copyIcon.setIconSize(14);
        copyBtn.setGraphic(copyIcon);
        copyBtn.getStyleClass().addAll("button", "button-icon");
        copyBtn.setTooltip(new Tooltip("Copy all to clipboard"));
        copyBtn.setOnAction(e -> copyAllToClipboard());

        toolbar.getChildren().addAll(rowCountLabel, columnsBtn, exportBtn, copyBtn);
        return toolbar;
    }

    /**
     * Attach a right-click context menu to the table.
     * Provide menu item builders that receive the clicked row item.
     */
    @SafeVarargs
    public final void attachContextMenu(ContextMenuItemBuilder<T>... builders) {
        table.setRowFactory(tv -> {
            TableRow<T> row = new TableRow<>();
            ContextMenu contextMenu = new ContextMenu();

            row.setOnContextMenuRequested(e -> {
                if (row.isEmpty()) return;
                T item = row.getItem();
                contextMenu.getItems().clear();

                for (ContextMenuItemBuilder<T> builder : builders) {
                    MenuItem menuItem = builder.build(item);
                    if (menuItem != null) {
                        contextMenu.getItems().add(menuItem);
                    }
                }

                // Add separator + standard items
                if (!contextMenu.getItems().isEmpty()) {
                    contextMenu.getItems().add(new SeparatorMenuItem());
                }

                MenuItem copyRow = new MenuItem("Copy Row");
                FontIcon copyIcon = new FontIcon(FontAwesomeSolid.COPY);
                copyIcon.setIconSize(14);
                copyRow.setGraphic(copyIcon);
                copyRow.setOnAction(ev -> copyRowToClipboard(item));
                contextMenu.getItems().add(copyRow);

                contextMenu.show(row, e.getScreenX(), e.getScreenY());
                e.consume();
            });

            return row;
        });
    }

    // ==================== Column Visibility ====================

    private void showColumnVisibilityMenu(Button anchor) {
        if (columnVisibilityMenu == null) {
            columnVisibilityMenu = new ContextMenu();
        }
        columnVisibilityMenu.getItems().clear();

        // "Show All" item
        MenuItem showAll = new MenuItem("Show All Columns");
        showAll.setOnAction(e -> {
            for (TableColumn<T, ?> col : table.getColumns()) {
                col.setVisible(true);
            }
        });
        columnVisibilityMenu.getItems().add(showAll);
        columnVisibilityMenu.getItems().add(new SeparatorMenuItem());

        // One checkbox per column
        for (TableColumn<T, ?> col : table.getColumns()) {
            CheckMenuItem checkItem = new CheckMenuItem(col.getText());
            checkItem.setSelected(col.isVisible());
            checkItem.setOnAction(e -> col.setVisible(checkItem.isSelected()));
            columnVisibilityMenu.getItems().add(checkItem);
        }

        columnVisibilityMenu.show(anchor, Side.BOTTOM, 0, 0);
    }

    // ==================== Export ====================

    /**
     * Export table data to CSV file.
     */
    public void exportToCsv() {
        FileChooser fileChooser = new FileChooser();
        fileChooser.setTitle("Export Table to CSV");
        fileChooser.setInitialFileName("export.csv");
        fileChooser.getExtensionFilters().add(
            new FileChooser.ExtensionFilter("CSV Files", "*.csv"));

        File file = fileChooser.showSaveDialog(table.getScene().getWindow());
        if (file == null) return;

        try (PrintWriter writer = new PrintWriter(file)) {
            // Header row
            writer.println(buildCsvHeader());

            // Data rows
            for (T item : table.getItems()) {
                writer.println(buildCsvRow(item));
            }

            com.agency.mtacontrol.ui.components.ToastNotification.success(
                "Exported " + table.getItems().size() + " rows to " + file.getName());
        } catch (Exception e) {
            com.agency.mtacontrol.ui.components.ToastNotification.error(
                "Export failed: " + e.getMessage());
        }
    }

    /**
     * Copy all table data to clipboard as tab-separated text.
     */
    public void copyAllToClipboard() {
        StringBuilder sb = new StringBuilder();
        sb.append(buildTsvHeader()).append("\n");
        for (T item : table.getItems()) {
            sb.append(buildTsvRow(item)).append("\n");
        }
        copyToClipboard(sb.toString());
        com.agency.mtacontrol.ui.components.ToastNotification.success(
            "Copied " + table.getItems().size() + " rows to clipboard");
    }

    /**
     * Copy selected rows to clipboard.
     */
    public void copySelectedToClipboard() {
        ObservableList<T> selected = table.getSelectionModel().getSelectedItems();
        if (selected.isEmpty()) {
            com.agency.mtacontrol.ui.components.ToastNotification.warning("No rows selected");
            return;
        }
        StringBuilder sb = new StringBuilder();
        sb.append(buildTsvHeader()).append("\n");
        for (T item : selected) {
            sb.append(buildTsvRow(item)).append("\n");
        }
        copyToClipboard(sb.toString());
        com.agency.mtacontrol.ui.components.ToastNotification.success(
            "Copied " + selected.size() + " rows to clipboard");
    }

    private void copyRowToClipboard(T item) {
        copyToClipboard(buildTsvRow(item));
        com.agency.mtacontrol.ui.components.ToastNotification.success("Row copied to clipboard");
    }

    // ==================== Helpers ====================

    private String buildCsvHeader() {
        List<String> headers = new ArrayList<>();
        for (TableColumn<T, ?> col : table.getColumns()) {
            if (col.isVisible()) {
                headers.add(escapeCsv(col.getText()));
            }
        }
        return String.join(",", headers);
    }

    private String buildCsvRow(T item) {
        List<String> values = new ArrayList<>();
        for (TableColumn<T, ?> col : table.getColumns()) {
            if (col.isVisible()) {
                values.add(escapeCsv(getCellText(col, item)));
            }
        }
        return String.join(",", values);
    }

    private String buildTsvHeader() {
        List<String> headers = new ArrayList<>();
        for (TableColumn<T, ?> col : table.getColumns()) {
            if (col.isVisible()) {
                headers.add(col.getText());
            }
        }
        return String.join("\t", headers);
    }

    private String buildTsvRow(T item) {
        List<String> values = new ArrayList<>();
        for (TableColumn<T, ?> col : table.getColumns()) {
            if (col.isVisible()) {
                values.add(getCellText(col, item));
            }
        }
        return String.join("\t", values);
    }

    @SuppressWarnings("unchecked")
    private String getCellText(TableColumn<T, ?> col, T item) {
        try {
            if (col.getCellValueFactory() == null) return "";
            var features = new TableColumn.CellDataFeatures<>(table, col, item);
            var value = ((TableColumn<T, Object>) col).getCellValueFactory().call(
                (TableColumn.CellDataFeatures<T, Object>) features);
            if (value == null || value.getValue() == null) return "";
            return value.getValue().toString();
        } catch (Exception e) {
            return "";
        }
    }

    private String escapeCsv(String value) {
        if (value == null) return "";
        if (value.contains(",") || value.contains("\"") || value.contains("\n")) {
            return "\"" + value.replace("\"", "\"\"") + "\"";
        }
        return value;
    }

    private void copyToClipboard(String text) {
        ClipboardContent content = new ClipboardContent();
        content.putString(text);
        Clipboard.getSystemClipboard().setContent(content);
    }

    private void updateRowCount() {
        int count = table.getItems().size();
        rowCountLabel.setText(count + (count == 1 ? " row" : " rows"));
    }

    private void updateSelectionCount() {
        int count = table.getSelectionModel().getSelectedItems().size();
        if (count > 1) {
            selectionCountLabel.setText(count + " selected");
            selectionCountLabel.setVisible(true);
            selectionCountLabel.setManaged(true);
            selectionCountLabel.setStyle("-fx-text-fill: " + AppTheme.PRIMARY + "; -fx-font-weight: 600;");
        } else {
            selectionCountLabel.setVisible(false);
            selectionCountLabel.setManaged(false);
        }
    }

    /**
     * Functional interface for building context menu items per row.
     */
    @FunctionalInterface
    public interface ContextMenuItemBuilder<T> {
        MenuItem build(T item);
    }

    /**
     * Convenience: create a simple context menu item.
     */
    public static <T> ContextMenuItemBuilder<T> menuItem(String text, Ikon icon, java.util.function.Consumer<T> action) {
        return item -> {
            MenuItem mi = new MenuItem(text);
            if (icon != null) {
                FontIcon fi = new FontIcon(icon);
                fi.setIconSize(14);
                mi.setGraphic(fi);
            }
            mi.setOnAction(e -> action.accept(item));
            return mi;
        };
    }

    /**
     * Convenience: create a danger-colored context menu item.
     */
    public static <T> ContextMenuItemBuilder<T> dangerMenuItem(String text, Ikon icon, java.util.function.Consumer<T> action) {
        return item -> {
            MenuItem mi = new MenuItem(text);
            mi.setStyle("-fx-text-fill: " + AppTheme.DANGER + ";");
            if (icon != null) {
                FontIcon fi = new FontIcon(icon);
                fi.setIconSize(14);
                fi.setIconColor(javafx.scene.paint.Color.web(AppTheme.DANGER));
                mi.setGraphic(fi);
            }
            mi.setOnAction(e -> action.accept(item));
            return mi;
        };
    }
}
