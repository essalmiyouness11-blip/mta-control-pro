package com.agency.mtacontrol.ui.theme;

import javafx.scene.control.TableCell;
import javafx.scene.control.Tooltip;
import javafx.scene.control.OverrunStyle;

/**
 * Utility for creating professional table cell factories with truncation and tooltips.
 */
public final class CellUtils {
    private CellUtils() {}

    /**
     * Create a table cell that truncates long text with "..." and shows full text in a tooltip.
     */
    public static <S> javafx.util.Callback<javafx.scene.control.TableColumn<S, String>, TableCell<S, String>> truncatedCell() {
        return col -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setTooltip(null);
                } else {
                    setText(item);
                    setTextOverrun(OverrunStyle.ELLIPSIS);
                    if (item.length() > 30) {
                        setTooltip(new Tooltip(item));
                    } else {
                        setTooltip(null);
                    }
                }
            }
        };
    }

    /**
     * Create a cell that shows relative time with full timestamp tooltip.
     */
    public static <S> javafx.util.Callback<javafx.scene.control.TableColumn<S, String>, TableCell<S, String>> relativeTimeCell() {
        return col -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setTooltip(null);
                } else {
                    // item is the full timestamp string — show as-is but add tooltip
                    setText(item);
                    setTooltip(new Tooltip(item));
                }
            }
        };
    }

    /**
     * Create a cell with colored status badge.
     */
    public static <S> javafx.util.Callback<javafx.scene.control.TableColumn<S, String>, TableCell<S, String>> statusCell() {
        return col -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setGraphic(null);
                    setStyle("");
                } else {
                    setText(item);
                    String color = switch (item.toLowerCase()) {
                        case "running", "success", "completed", "active", "ok", "clean" -> AppTheme.SUCCESS_DARK;
                        case "stopped", "failed", "error", "danger" -> AppTheme.DANGER;
                        case "pending", "warning", "starting" -> AppTheme.WARNING_DARK;
                        case "terminated", "cancelled" -> AppTheme.NEUTRAL;
                        default -> AppTheme.textPrimary();
                    };
                    setStyle("-fx-text-fill: " + color + "; -fx-font-weight: 600;");
                }
            }
        };
    }

    /**
     * Format a number with commas (e.g., 1234567 -> "1,234,567").
     */
    public static String formatNumber(long number) {
        return java.text.NumberFormat.getIntegerInstance().format(number);
    }

    /**
     * Format bytes to human readable (e.g., 1024 -> "1 KB").
     */
    public static String formatBytes(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format("%.1f KB", bytes / 1024.0);
        if (bytes < 1024 * 1024 * 1024) return String.format("%.1f MB", bytes / (1024.0 * 1024));
        return String.format("%.1f GB", bytes / (1024.0 * 1024 * 1024));
    }
}
