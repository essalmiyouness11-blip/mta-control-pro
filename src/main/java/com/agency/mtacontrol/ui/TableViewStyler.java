package com.agency.mtacontrol.ui;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import org.kordamp.ikonli.Ikon;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import com.agency.mtacontrol.ui.theme.AppTheme;

import java.util.function.Function;

/**
 * Professional table styling utility for consistent, modern look across the application.
 * Provides standardized cell factories, column configurations, and row styling.
 */
public class TableViewStyler {

    // ==================== Color Palette (from AppTheme) ====================
    // Primary Colors
    public static final String COLOR_PRIMARY = AppTheme.PRIMARY;
    public static final String COLOR_PRIMARY_HOVER = AppTheme.PRIMARY_HOVER;
    public static final String COLOR_PRIMARY_BG = AppTheme.PRIMARY_SUBTLE;

    // Text Colors
    public static final String COLOR_TEXT_PRIMARY = AppTheme.TEXT_PRIMARY;
    public static final String COLOR_TEXT_SECONDARY = AppTheme.TEXT_SECONDARY;
    public static final String COLOR_TEXT_MUTED = AppTheme.TEXT_MUTED;
    public static final String COLOR_TEXT_LINK = AppTheme.TEXT_LINK;

    // Status Colors
    public static final String COLOR_SUCCESS = AppTheme.SUCCESS;
    public static final String COLOR_SUCCESS_BG = AppTheme.SUCCESS_BG;
    public static final String COLOR_WARNING = AppTheme.WARNING;
    public static final String COLOR_WARNING_BG = AppTheme.WARNING_BG;
    public static final String COLOR_DANGER = AppTheme.DANGER;
    public static final String COLOR_DANGER_BG = AppTheme.DANGER_BG;
    public static final String COLOR_INFO = AppTheme.INFO;
    public static final String COLOR_INFO_BG = AppTheme.INFO_BG;
    public static final String COLOR_NEUTRAL = AppTheme.NEUTRAL;
    public static final String COLOR_NEUTRAL_BG = AppTheme.NEUTRAL_BG;

    // Row Colors
    public static final String COLOR_ROW_HOVER = AppTheme.SURFACE_HOVER;
    public static final String COLOR_ROW_SELECTED = AppTheme.PRIMARY_SUBTLE;
    public static final String COLOR_BORDER = AppTheme.BORDER;

    // ==================== Table Styling ====================

    /**
     * Apply professional styling to any TableView.
     */
    public static <T> void applyProfessionalStyle(TableView<T> table) {
        String cssPath = TableViewStyler.class.getResource("/css/table-styles.css").toExternalForm();
        if (!table.getStylesheets().contains(cssPath)) {
            table.getStylesheets().add(cssPath);
        }

        if (!table.getStyleClass().contains("professional-table")) {
            table.getStyleClass().add("professional-table");
        }

        Label placeholder = createEmptyStatePlaceholder("No data to display", null);
        table.setPlaceholder(placeholder);

        table.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        table.setColumnResizePolicy(TableView.UNCONSTRAINED_RESIZE_POLICY);
    }

    /**
     * Apply striped table style.
     */
    public static <T> void applyStripedStyle(TableView<T> table) {
        applyProfessionalStyle(table);
        table.getStyleClass().add("striped-table");
    }

    /**
     * Apply compact style to table.
     */
    public static <T> void applyCompactStyle(TableView<T> table) {
        applyProfessionalStyle(table);
        table.getStyleClass().add("compact-table");
        table.setFixedCellSize(40);
    }

    /**
     * Create empty state placeholder.
     */
    public static Label createEmptyStatePlaceholder(String title, String description) {
        String text = title + (description != null ? "\n" + description : "");
        Label placeholder = new Label(text);
        placeholder.setWrapText(true);
        placeholder.setStyle(
            "-fx-text-fill: " + COLOR_TEXT_MUTED + "; " +
            "-fx-font-size: 14px; " +
            "-fx-text-alignment: center; " +
            "-fx-padding: 40px;"
        );
        return placeholder;
    }

    // ==================== Column Configuration ====================

    /**
     * Configure checkbox column with consistent styling.
     */
    public static <T> void configureCheckboxColumn(TableColumn<T, Boolean> column) {
        column.setPrefWidth(48);
        column.setMinWidth(48);
        column.setMaxWidth(48);
        column.setSortable(false);
        column.setResizable(false);
        column.setStyle("-fx-alignment: CENTER;");
    }

    /**
     * Configure a standard column with optimal width.
     */
    public static <T, S> void configureColumn(TableColumn<T, S> column, int prefWidth, int minWidth) {
        column.setPrefWidth(prefWidth);
        column.setMinWidth(minWidth);
    }

    // ==================== Cell Factories ====================

    /**
     * Create a copyable text cell — shows a small copy icon on hover.
     * Clicking the icon copies the cell value to clipboard.
     */
    public static <T> TableCell<T, String> createCopyableCell(String textStyle) {
        return new TableCell<>() {
            private final FontIcon copyIcon = new FontIcon(FontAwesomeSolid.COPY);
            private final HBox container = new HBox(6);
            private final Label textLabel = new Label();

            {
                copyIcon.setIconSize(11);
                copyIcon.setIconColor(Color.web(AppTheme.TEXT_TERTIARY));
                copyIcon.setCursor(javafx.scene.Cursor.HAND);
                copyIcon.setVisible(false);
                copyIcon.setOnMouseClicked(e -> {
                    String val = getItem();
                    if (val != null && !val.isEmpty()) {
                        javafx.scene.input.Clipboard clipboard = javafx.scene.input.Clipboard.getSystemClipboard();
                        javafx.scene.input.ClipboardContent cc = new javafx.scene.input.ClipboardContent();
                        cc.putString(val);
                        clipboard.setContent(cc);
                        // Brief visual feedback
                        copyIcon.setIconColor(Color.web(AppTheme.SUCCESS));
                        javafx.animation.PauseTransition reset = new javafx.animation.PauseTransition(javafx.util.Duration.millis(800));
                        reset.setOnFinished(ev -> copyIcon.setIconColor(Color.web(AppTheme.TEXT_TERTIARY)));
                        reset.play();
                    }
                    e.consume();
                });

                copyIcon.setOnMouseEntered(e -> copyIcon.setIconColor(Color.web(AppTheme.PRIMARY)));
                copyIcon.setOnMouseExited(e -> copyIcon.setIconColor(Color.web(AppTheme.TEXT_TERTIARY)));

                container.setAlignment(Pos.CENTER_LEFT);
                container.getChildren().addAll(textLabel, copyIcon);

                setOnMouseEntered(e -> { if (getItem() != null && !getItem().isEmpty() && !getItem().equals("—")) copyIcon.setVisible(true); });
                setOnMouseExited(e -> copyIcon.setVisible(false));
            }

            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null || item.equals("-") || item.equals("—")) {
                    setText(null);
                    setGraphic(null);
                    setTooltip(null);
                } else {
                    textLabel.setText(item);
                    textLabel.setStyle(textStyle);
                    copyIcon.setVisible(false);
                    setText(null);
                    setGraphic(container);
                    setTooltip(item.length() > 20 ? new Tooltip(item) : null);
                }
            }
        };
    }

    /**
     * Create a primary text cell (bold, dark text for names/titles) with copy icon.
     */
    public static <T> TableCell<T, String> createPrimaryTextCell() {
        return createCopyableCell(
            "-fx-text-fill: " + COLOR_TEXT_PRIMARY + "; -fx-font-size: 13px; -fx-font-weight: 600;"
        );
    }

    /**
     * Create a secondary text cell (normal weight, muted for empty).
     */
    public static <T> TableCell<T, String> createSecondaryTextCell() {
        return createCopyableCell(
            "-fx-text-fill: " + COLOR_TEXT_SECONDARY + "; -fx-font-size: 13px;"
        );
    }

    public static <T> TableCell<T, String> createSecondaryTextCellLegacy() {
        return new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null || item.equals("-")) {
                    setText(empty ? null : "—");
                    setStyle("-fx-text-fill: " + COLOR_TEXT_MUTED + "; -fx-font-size: 13px;");
                    setTooltip(null);
                } else {
                    setText(item);
                    setStyle("-fx-text-fill: " + COLOR_TEXT_SECONDARY + "; -fx-font-size: 13px;");
                    setTooltip(item.isEmpty() ? null : new Tooltip(item));
                }
            }
        };
    }

    /**
     * Create a link-style cell (blue, clickable appearance).
     */
    public static <T> TableCell<T, String> createLinkCell() {
        return new TableCell<>() {
            {
                getStyleClass().add("mono");
            }
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null || item.equals("-")) {
                    setText(empty ? null : "—");
                    setStyle("-fx-text-fill: " + COLOR_TEXT_MUTED + "; -fx-font-size: 13px;");
                    setCursor(javafx.scene.Cursor.DEFAULT);
                    setTooltip(null);
                } else {
                    setText(item);
                    setStyle(
                        "-fx-text-fill: " + COLOR_TEXT_LINK + "; " +
                        "-fx-font-size: 13px; " +
                        "-fx-font-weight: 500;"
                    );
                    setCursor(javafx.scene.Cursor.HAND);
                    setTooltip(item.isEmpty() ? null : new Tooltip(item));
                }
            }
        };
    }

    /**
     * Create a monospace cell for IDs, codes, and technical values.
     */
    public static <T> TableCell<T, String> createMonospaceCell() {
        return new TableCell<>() {
            {
                getStyleClass().add("mono");
            }
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null || item.equals("-")) {
                    setText(empty ? null : "—");
                    setStyle("-fx-text-fill: " + COLOR_TEXT_MUTED + "; -fx-font-size: 12px;");
                    setTooltip(null);
                } else {
                    setText(item);
                    setStyle(
                        "-fx-text-fill: " + COLOR_TEXT_SECONDARY + "; " +
                        "-fx-font-size: 12px; " +
                        "-fx-font-family: 'SF Mono', 'Consolas', 'Monaco', monospace;"
                    );
                    setTooltip(item.isEmpty() ? null : new Tooltip(item));
                }
            }
        };
    }

    /**
     * Create an IP address cell (monospace, bold for values).
     */
    public static <T> TableCell<T, String> createIPCell() {
        return new TableCell<>() {
            {
                getStyleClass().add("mono");
            }
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null || item.equals("-") || item.isBlank()) {
                    setText(empty ? null : "—");
                    setStyle("-fx-text-fill: " + COLOR_TEXT_MUTED + "; -fx-font-size: 13px;");
                    setTooltip(null);
                } else {
                    setText(item);
                    setStyle(
                        "-fx-text-fill: " + COLOR_TEXT_PRIMARY + "; " +
                        "-fx-font-size: 13px; " +
                        "-fx-font-weight: 500; " +
                        "-fx-font-family: 'SF Mono', 'Consolas', 'Monaco', monospace;"
                    );
                    setTooltip(item.isEmpty() ? null : new Tooltip(item));
                }
            }
        };
    }

    /**
     * Create a status badge cell with dot indicator.
     */
    public static <T> TableCell<T, String> createStatusBadgeCell() {
        return new TableCell<>() {
            private final HBox container = new HBox(8);
            private final Circle dot = new Circle(5);
            private final Label label = new Label();

            {
                container.setAlignment(Pos.CENTER_LEFT);
                container.setPadding(new Insets(4, 12, 4, 12));
                label.setStyle("-fx-font-size: 12px; -fx-font-weight: 600;");
                container.getChildren().addAll(dot, label);
            }

            @Override
            protected void updateItem(String status, boolean empty) {
                super.updateItem(status, empty);
                if (empty || status == null) {
                    setGraphic(null);
                    setText(null);
                } else {
                    StatusStyle style = getStatusStyle(status);

                    container.setStyle(
                        "-fx-background-color: " + style.bgColor + "; " +
                        "-fx-background-radius: 16;"
                    );
                    dot.setFill(Color.web(style.dotColor));
                    label.setText(capitalizeFirst(status));
                    label.setStyle(
                        "-fx-font-size: 11px; " +
                        "-fx-font-weight: 600; " +
                        "-fx-text-fill: " + style.textColor + ";"
                    );
                    setGraphic(container);
                    setText(null);
                }
            }
        };
    }

    /**
     * Create a minimal status cell with just dot and text.
     */
    public static <T> TableCell<T, String> createMinimalStatusCell() {
        return new TableCell<>() {
            private final HBox container = new HBox(8);
            private final Region dot = new Region();
            private final Label label = new Label();

            {
                container.setAlignment(Pos.CENTER_LEFT);
                dot.setPrefSize(8, 8);
                dot.setMaxSize(8, 8);
                dot.setMinSize(8, 8);
                dot.setStyle("-fx-background-radius: 4;");
                label.setStyle("-fx-font-size: 13px;");
                container.getChildren().addAll(dot, label);
            }

            @Override
            protected void updateItem(String status, boolean empty) {
                super.updateItem(status, empty);
                if (empty || status == null) {
                    setGraphic(null);
                } else {
                    StatusStyle style = getStatusStyle(status);
                    dot.setStyle("-fx-background-radius: 4; -fx-background-color: " + style.dotColor + ";");
                    label.setText(status.toLowerCase());
                    label.setStyle("-fx-font-size: 13px; -fx-text-fill: " + style.textColor + ";");
                    setGraphic(container);
                }
            }
        };
    }

    /**
     * Create a cell with icon prefix.
     */
    public static <T> TableCell<T, String> createIconTextCell(Ikon icon, String iconColor) {
        return new TableCell<>() {
            private final HBox container = new HBox(8);
            private final FontIcon fontIcon = new FontIcon(icon);
            private final Label label = new Label();

            {
                container.setAlignment(Pos.CENTER_LEFT);
                fontIcon.setIconSize(14);
                fontIcon.setIconColor(Color.web(iconColor));
                label.setStyle("-fx-font-size: 13px; -fx-text-fill: " + COLOR_TEXT_SECONDARY + ";");
                container.getChildren().addAll(fontIcon, label);
            }

            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null || item.equals("-")) {
                    setGraphic(null);
                    setText(empty ? null : "—");
                    setStyle("-fx-text-fill: " + COLOR_TEXT_MUTED + ";");
                } else {
                    label.setText(item);
                    setGraphic(container);
                    setText(null);
                }
            }
        };
    }

    /**
     * Create a zone/region cell with map icon.
     */
    public static <T> TableCell<T, String> createZoneCell() {
        return createIconTextCell(FontAwesomeSolid.MAP_MARKER_ALT, COLOR_TEXT_MUTED);
    }

    /**
     * Create an instance type chip cell.
     */
    public static <T> TableCell<T, String> createChipCell() {
        return new TableCell<>() {
            private final Label chip = new Label();

            {
                chip.setStyle(
                    "-fx-background-color: " + COLOR_NEUTRAL_BG + "; " +
                    "-fx-background-radius: 4; " +
                    "-fx-padding: 4 10; " +
                    "-fx-font-size: 11px; " +
                    "-fx-font-family: 'SF Mono', 'Consolas', monospace; " +
                    "-fx-text-fill: " + COLOR_TEXT_SECONDARY + ";"
                );
            }

            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null || item.equals("-")) {
                    setGraphic(null);
                    setText(empty ? null : "—");
                    setStyle("-fx-text-fill: " + COLOR_TEXT_MUTED + ";");
                } else {
                    chip.setText(item);
                    setGraphic(chip);
                    setText(null);
                }
            }
        };
    }

    /**
     * Create a PTR record cell with check icon for set records.
     */
    public static <T> TableCell<T, String> createPtrRecordCell() {
        return new TableCell<>() {
            private final HBox container = new HBox(8);
            private final FontIcon checkIcon = new FontIcon(FontAwesomeSolid.CHECK_CIRCLE);
            private final Label label = new Label();

            {
                container.setAlignment(Pos.CENTER_LEFT);
                checkIcon.setIconSize(14);
                checkIcon.setIconColor(Color.web(COLOR_SUCCESS));
                label.setStyle("-fx-font-size: 13px;");
                container.getChildren().addAll(checkIcon, label);
            }

            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null || item.equals("-") || item.isBlank()) {
                    setGraphic(null);
                    setText("Not set");
                    setStyle("-fx-text-fill: " + AppTheme.TEXT_TERTIARY + "; -fx-font-size: 13px; -fx-font-style: italic;");
                } else {
                    label.setText("\u2713 " + item);
                    label.setStyle("-fx-font-size: 13px; -fx-text-fill: " + AppTheme.SUCCESS + ";");
                    checkIcon.setIconColor(Color.web(AppTheme.SUCCESS));
                    setGraphic(container);
                    setText(null);
                    setStyle("");
                }
            }
        };
    }

    /**
     * Create a conditional text cell (different style based on value).
     */
    public static <T> TableCell<T, String> createConditionalCell(String emptyText, String emptyStyle) {
        return new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setStyle("");
                    setTooltip(null);
                } else if (item.equals("-") || item.equals(emptyText) || item.isBlank()) {
                    setText(emptyText != null ? emptyText : "—");
                    setStyle("-fx-text-fill: " + COLOR_TEXT_MUTED + "; -fx-font-size: 13px; " +
                            (emptyStyle != null ? emptyStyle : ""));
                    setTooltip(null);
                } else {
                    setText(item);
                    setStyle("-fx-text-fill: " + COLOR_TEXT_PRIMARY + "; -fx-font-size: 13px;");
                    setTooltip(item.isEmpty() ? null : new Tooltip(item));
                }
            }
        };
    }

    // ==================== Row Styling ====================

    /**
     * Row status for conditional styling.
     */
    public enum RowStatus {
        HEALTHY, WARNING, ERROR, INFO, NEUTRAL
    }

    /**
     * Apply conditional row styling based on item status.
     */
    public static <T> void applyConditionalRowStyle(TableView<T> table, Function<T, RowStatus> statusFunction) {
        table.setRowFactory(tv -> new TableRow<>() {
            @Override
            protected void updateItem(T item, boolean empty) {
                super.updateItem(item, empty);
                getStyleClass().removeAll("row-healthy", "row-warning", "row-error", "row-info", "row-neutral",
                        "row-running", "row-stopped", "row-pending");
                setStyle("");

                if (item == null || empty) return;

                RowStatus status = statusFunction.apply(item);
                if (status != null && status != RowStatus.NEUTRAL) {
                    getStyleClass().add("row-" + status.name().toLowerCase());
                }
            }
        });
    }

    /**
     * Apply instance state row styling.
     */
    public static <T> void applyInstanceStateRowStyle(TableView<T> table, Function<T, String> stateFunction) {
        table.setRowFactory(tv -> new TableRow<>() {
            @Override
            protected void updateItem(T item, boolean empty) {
                super.updateItem(item, empty);
                getStyleClass().removeAll("row-running", "row-stopped", "row-pending");
                setStyle("");

                if (item == null || empty) return;

                String state = stateFunction.apply(item);
                if (state != null) {
                    switch (state.toUpperCase()) {
                        case "RUNNING" -> getStyleClass().add("row-running");
                        case "STOPPED", "TERMINATED" -> getStyleClass().add("row-stopped");
                        case "PENDING", "STOPPING", "STARTING" -> getStyleClass().add("row-pending");
                    }
                }
            }
        });
    }

    /**
     * Apply IP health row styling.
     */
    public static <T> void applyIPHealthRowStyle(TableView<T> table,
            Function<T, Boolean> hasPtr,
            Function<T, Boolean> isBlacklisted) {
        applyConditionalRowStyle(table, item -> {
            Boolean blacklisted = isBlacklisted.apply(item);
            Boolean ptr = hasPtr.apply(item);

            if (blacklisted != null && blacklisted) return RowStatus.ERROR;
            if (ptr != null && !ptr) return RowStatus.WARNING;
            if (ptr != null && ptr) return RowStatus.HEALTHY;
            return RowStatus.NEUTRAL;
        });
    }

    // ==================== Helper Classes ====================

    private static class StatusStyle {
        String bgColor;
        String textColor;
        String dotColor;

        StatusStyle(String bg, String text, String dot) {
            this.bgColor = bg;
            this.textColor = text;
            this.dotColor = dot;
        }
    }

    private static StatusStyle getStatusStyle(String status) {
        return switch (status.toUpperCase()) {
            case "RUNNING", "ACTIVE", "HEALTHY", "AVAILABLE", "SUCCESS", "CONNECTED" ->
                new StatusStyle(COLOR_SUCCESS_BG, COLOR_SUCCESS, COLOR_SUCCESS);
            case "STOPPED", "TERMINATED", "ERROR", "FAILED", "BLACKLISTED", "DISCONNECTED" ->
                new StatusStyle(COLOR_DANGER_BG, COLOR_DANGER, COLOR_DANGER);
            case "PENDING", "STOPPING", "STARTING", "WARNING", "INITIALIZING" ->
                new StatusStyle(COLOR_WARNING_BG, COLOR_WARNING, COLOR_WARNING);
            case "IN-PROGRESS", "PROCESSING", "IN-USE", "INFO" ->
                new StatusStyle(COLOR_INFO_BG, COLOR_INFO, COLOR_INFO);
            default ->
                new StatusStyle(COLOR_NEUTRAL_BG, COLOR_NEUTRAL, COLOR_NEUTRAL);
        };
    }

    private static String capitalizeFirst(String str) {
        if (str == null || str.isEmpty()) return str;
        return str.substring(0, 1).toUpperCase() + str.substring(1).toLowerCase();
    }
}
