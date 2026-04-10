package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;

import java.util.ArrayList;
import java.util.List;

/**
 * Side-by-side or unified diff viewer for two pieces of text.
 *
 * Modes:
 * - SIDE_BY_SIDE: two columns showing left and right with line numbers and
 *   colored backgrounds for added/removed lines
 * - UNIFIED: single column with -/+ prefixes and inline highlighting
 *
 * Uses a simple line-by-line diff (no LCS) — sufficient for config files
 * where most changes are line-level edits, additions, or removals.
 *
 * Stats footer shows: lines added, lines removed, lines unchanged.
 *
 * Usage:
 *   DiffViewer diff = new DiffViewer();
 *   diff.setLeftLabel("Server config");
 *   diff.setRightLabel("Local config");
 *   diff.setContent(serverConfigText, localConfigText);
 *   container.getChildren().add(diff);
 */
public class DiffViewer extends VBox {

    public enum Mode { SIDE_BY_SIDE, UNIFIED }

    private static final Font FONT_MONO = Font.font("JetBrains Mono", 12);

    // Line backgrounds (subtle)
    private static final String COLOR_ADDED_BG = "rgba(34, 197, 94, 0.12)";
    private static final String COLOR_REMOVED_BG = "rgba(239, 68, 68, 0.12)";
    private static final String COLOR_GUTTER = "#94A3B8";

    private final Label leftHeaderLabel;
    private final Label rightHeaderLabel;
    private final Label statsLabel;
    private final ScrollPane scrollPane;
    private final HBox contentRow;
    private final VBox leftPane;
    private final VBox rightPane;
    private String leftText = "";
    private String rightText = "";

    public DiffViewer() {
        setSpacing(0);
        setFillWidth(true);
        getStyleClass().add("card-flat");

        // Header bar
        HBox header = new HBox(0);
        header.setPadding(new Insets(0));
        header.getStyleClass().add("dialog-header");

        leftHeaderLabel = new Label("Original");
        leftHeaderLabel.getStyleClass().add("label-field");
        leftHeaderLabel.setPadding(new Insets(10, 16, 10, 16));
        leftHeaderLabel.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(leftHeaderLabel, Priority.ALWAYS);

        Region headerSep = new Region();
        headerSep.setMinWidth(1);
        headerSep.setStyle("-fx-background-color: " + AppTheme.border() + ";");

        rightHeaderLabel = new Label("Modified");
        rightHeaderLabel.getStyleClass().add("label-field");
        rightHeaderLabel.setPadding(new Insets(10, 16, 10, 16));
        rightHeaderLabel.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(rightHeaderLabel, Priority.ALWAYS);

        header.getChildren().addAll(leftHeaderLabel, headerSep, rightHeaderLabel);

        // Content rows
        leftPane = new VBox(0);
        leftPane.setFillWidth(true);
        rightPane = new VBox(0);
        rightPane.setFillWidth(true);

        Region paneSep = new Region();
        paneSep.setMinWidth(1);
        paneSep.setStyle("-fx-background-color: " + AppTheme.border() + ";");

        contentRow = new HBox(0);
        HBox.setHgrow(leftPane, Priority.ALWAYS);
        HBox.setHgrow(rightPane, Priority.ALWAYS);
        contentRow.getChildren().addAll(leftPane, paneSep, rightPane);

        scrollPane = new ScrollPane(contentRow);
        scrollPane.setFitToWidth(true);
        scrollPane.getStyleClass().add("scroll-transparent");
        scrollPane.setPrefHeight(360);
        VBox.setVgrow(scrollPane, Priority.ALWAYS);

        // Footer with stats
        HBox footer = new HBox();
        footer.setPadding(new Insets(8, 16, 8, 16));
        footer.setAlignment(Pos.CENTER_LEFT);
        footer.getStyleClass().add("toolbar-container");
        footer.setStyle("-fx-border-width: 1 0 0 0;");

        statsLabel = new Label("");
        statsLabel.getStyleClass().add("label-helper");
        footer.getChildren().add(statsLabel);

        getChildren().addAll(header, scrollPane, footer);
    }

    /**
     * Set the diff content. Both texts may be null (treated as empty).
     */
    public void setContent(String left, String right) {
        this.leftText = left != null ? left : "";
        this.rightText = right != null ? right : "";
        rebuild();
    }

    public void setLeftLabel(String label) {
        leftHeaderLabel.setText(label != null ? label : "Original");
    }

    public void setRightLabel(String label) {
        rightHeaderLabel.setText(label != null ? label : "Modified");
    }

    /**
     * Mode is reserved for future UNIFIED layout support — currently
     * the viewer always renders SIDE_BY_SIDE. Calling this is a no-op.
     */
    public void setMode(Mode mode) {
        rebuild();
    }

    private void rebuild() {
        leftPane.getChildren().clear();
        rightPane.getChildren().clear();

        List<DiffLine> diff = computeDiff(leftText, rightText);

        int added = 0, removed = 0, unchanged = 0;
        int leftLineNum = 0, rightLineNum = 0;

        for (DiffLine line : diff) {
            switch (line.type) {
                case UNCHANGED -> {
                    leftLineNum++;
                    rightLineNum++;
                    leftPane.getChildren().add(buildLineRow(leftLineNum, line.left, null));
                    rightPane.getChildren().add(buildLineRow(rightLineNum, line.right, null));
                    unchanged++;
                }
                case ADDED -> {
                    rightLineNum++;
                    leftPane.getChildren().add(buildLineRow(0, "", COLOR_REMOVED_BG)); // empty placeholder
                    rightPane.getChildren().add(buildLineRow(rightLineNum, line.right, COLOR_ADDED_BG));
                    added++;
                }
                case REMOVED -> {
                    leftLineNum++;
                    leftPane.getChildren().add(buildLineRow(leftLineNum, line.left, COLOR_REMOVED_BG));
                    rightPane.getChildren().add(buildLineRow(0, "", COLOR_ADDED_BG)); // empty placeholder
                    removed++;
                }
            }
        }

        statsLabel.setText(String.format("+%d added • -%d removed • %d unchanged", added, removed, unchanged));
    }

    private HBox buildLineRow(int lineNum, String text, String bgColor) {
        HBox row = new HBox(8);
        row.setPadding(new Insets(2, 8, 2, 8));
        row.setAlignment(Pos.CENTER_LEFT);
        if (bgColor != null) {
            row.setStyle("-fx-background-color: " + bgColor + ";");
        }

        Label gutter = new Label(lineNum > 0 ? String.valueOf(lineNum) : "");
        gutter.setMinWidth(36);
        gutter.setMaxWidth(36);
        gutter.setStyle("-fx-text-fill: " + COLOR_GUTTER + "; -fx-font-family: 'JetBrains Mono', monospace; -fx-font-size: 11px;");

        TextFlow flow = new TextFlow();
        Text content = new Text(text);
        content.setFont(FONT_MONO);
        content.setFill(Color.web(AppTheme.textPrimary()));
        flow.getChildren().add(content);
        HBox.setHgrow(flow, Priority.ALWAYS);

        row.getChildren().addAll(gutter, flow);
        return row;
    }

    /**
     * Simple line-by-line diff. For each line in the longer file:
     *   - If both have a line at the same index and they match → UNCHANGED
     *   - If left has the line but right doesn't → REMOVED
     *   - If right has the line but left doesn't → ADDED
     *
     * This is O(n) but doesn't handle insertions/deletions in the middle
     * gracefully — for proper LCS-based diff, drop in a library like
     * java-diff-utils.
     */
    private static List<DiffLine> computeDiff(String left, String right) {
        String[] leftLines = left.split("\n", -1);
        String[] rightLines = right.split("\n", -1);
        List<DiffLine> result = new ArrayList<>();

        int i = 0, j = 0;
        while (i < leftLines.length || j < rightLines.length) {
            String l = i < leftLines.length ? leftLines[i] : null;
            String r = j < rightLines.length ? rightLines[j] : null;

            if (l != null && r != null && l.equals(r)) {
                result.add(new DiffLine(DiffType.UNCHANGED, l, r));
                i++;
                j++;
            } else if (l != null && (r == null || !leftHasMatchAhead(rightLines, j, l))) {
                result.add(new DiffLine(DiffType.REMOVED, l, ""));
                i++;
            } else if (r != null) {
                result.add(new DiffLine(DiffType.ADDED, "", r));
                j++;
            } else {
                break;
            }
        }
        return result;
    }

    private static boolean leftHasMatchAhead(String[] rightLines, int from, String leftLine) {
        // Look ahead up to 3 lines for a match — small heuristic to avoid
        // marking everything as removed when right has a few extra lines
        int max = Math.min(rightLines.length, from + 3);
        for (int i = from; i < max; i++) {
            if (leftLine.equals(rightLines[i])) return true;
        }
        return false;
    }

    private enum DiffType { UNCHANGED, ADDED, REMOVED }

    private static class DiffLine {
        final DiffType type;
        final String left;
        final String right;
        DiffLine(DiffType type, String left, String right) {
            this.type = type;
            this.left = left;
            this.right = right;
        }
    }
}
