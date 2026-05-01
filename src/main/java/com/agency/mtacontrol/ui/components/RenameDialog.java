package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.service.rename.RenamePatternEngine;
import com.agency.mtacontrol.service.rename.RenamePatternEngine.PreviewRow;
import com.agency.mtacontrol.service.rename.RenameTarget;
import com.agency.mtacontrol.ui.theme.AppTheme;
import com.agency.mtacontrol.util.RandomNameGenerator;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Unified rename dialog used across EC2 / Spot Fleet child instances / Azure VMs / Manual Servers.
 *
 * Modes:
 * <ul>
 *   <li>Single — when {@code targets.size() == 1}: text field + 🎲 Random button.</li>
 *   <li>Bulk   — when {@code targets.size() >= 2}: pattern field with token expansion
 *       ({@code {n}}, {@code {i}}, {@code {az}}, {@code {rand}}, {@code {old}}) and a live
 *       preview table.</li>
 * </ul>
 *
 * Result: an ordered {@code Map<resourceId, newName>} on confirm, or {@code null} on cancel.
 */
public class RenameDialog extends BaseDialog<Map<String, String>> {

    private final List<RenameTarget> targets;
    private final String resourceTypeLabel;

    // Single-mode controls
    private TextField singleNameField;

    // Bulk-mode controls
    private TextField patternField;
    private TableView<PreviewRow> previewTable;
    private Label duplicateWarning;

    private Button renameBtn;
    private Label changeSummary;

    public RenameDialog(String resourceTypeLabel, List<RenameTarget> targets) {
        super(buildTitle(resourceTypeLabel, targets.size()),
                FontAwesomeSolid.PEN, DialogType.DEFAULT);
        this.targets = List.copyOf(targets);
        this.resourceTypeLabel = resourceTypeLabel;

        if (targets.isEmpty()) {
            throw new IllegalArgumentException("RenameDialog requires at least one target");
        }

        setHeaderDescription(targets.size() == 1
                ? "Set a new name for this " + resourceTypeLabel.toLowerCase() + "."
                : "Apply a name pattern to " + targets.size() + " "
                        + pluralize(resourceTypeLabel.toLowerCase())
                        + ". Use tokens like {n}, {az}, {rand}.");

        if (targets.size() == 1) {
            buildSingleMode();
            setDialogSizeConstraints(440, 480, 600, 280, 320, 400);
        } else {
            buildBulkMode();
            setResponsiveSize(0.55, 0.65, 640, 1100, 480, 800);
        }

        ButtonType renameType = new ButtonType("Rename", ButtonBar.ButtonData.OK_DONE);
        getDialogPane().getButtonTypes().setAll(renameType, ButtonType.CANCEL);

        renameBtn = (Button) getDialogPane().lookupButton(renameType);
        stylePrimaryButton(renameBtn);
        // Prevent text truncation ("Rena…") on narrow dialog — set explicit width.
        renameBtn.setMinWidth(110);
        renameBtn.setPrefWidth(110);
        renameBtn.addEventFilter(javafx.event.ActionEvent.ACTION, e -> {
            Map<String, String> result = collectResult();
            if (result == null) {
                e.consume();
                return;
            }
            setResult(result);
        });

        // Re-evaluate enable/disable now that the button exists.
        if (targets.size() > 1) refreshPreview();
    }

    private static String buildTitle(String resourceTypeLabel, int count) {
        if (count == 1) return "Rename " + resourceTypeLabel;
        return "Bulk Rename — " + count + " " + pluralize(resourceTypeLabel);
    }

    private static String pluralize(String label) {
        if (label == null || label.isEmpty()) return label;
        String lower = label.toLowerCase();
        if (lower.endsWith("s") || lower.endsWith("vm")) {
            // already-plural-ish (Azure VMs uses "VMs" upstream); just append s if not "s"
            return lower.endsWith("s") ? label : label + "s";
        }
        return label + "s";
    }

    // ============================== Single mode ==============================

    private void buildSingleMode() {
        RenameTarget t = targets.get(0);

        Label currentLabel = new Label("Current name");
        currentLabel.getStyleClass().add("label-field");
        Label currentValue = new Label(t.safeCurrentName().isEmpty() ? "(unnamed)" : t.safeCurrentName());
        currentValue.getStyleClass().add("font-mono");
        currentValue.setStyle("-fx-text-fill: " + AppTheme.textSecondary() + ";");

        Label idLabel = new Label("Resource ID");
        idLabel.getStyleClass().add("label-field");
        Label idValue = new Label(t.resourceId());
        idValue.getStyleClass().add("font-mono");
        idValue.setStyle("-fx-text-fill: " + AppTheme.textSecondary() + ";");

        Label newLabel = new Label("New name");
        newLabel.getStyleClass().add("label-field");

        singleNameField = createStyledTextField("e.g. mta-prod-mailer-01");
        singleNameField.setText(t.safeCurrentName());
        singleNameField.selectAll();

        Button randomBtn = new Button("Random");
        randomBtn.setGraphic(new FontIcon(FontAwesomeSolid.DICE));
        randomBtn.getStyleClass().addAll("button", "button-ghost");
        randomBtn.setTooltip(new Tooltip("Generate a random unique name"));
        randomBtn.setOnAction(e -> singleNameField.setText(RandomNameGenerator.getInstance().generate("RENAME")));

        HBox nameRow = new HBox(8, singleNameField, randomBtn);
        HBox.setHgrow(singleNameField, Priority.ALWAYS);

        VBox box = new VBox(12,
                row(currentLabel, currentValue),
                row(idLabel, idValue),
                createSeparator(),
                newLabel,
                nameRow);
        addContent(box);
    }

    private HBox row(Label key, Label value) {
        HBox h = new HBox(12, key, value);
        h.setAlignment(Pos.CENTER_LEFT);
        key.setMinWidth(100);
        return h;
    }

    // =============================== Bulk mode ===============================

    private void buildBulkMode() {
        // ----- Pattern input -----
        Label patternLabel = new Label("Name pattern");
        patternLabel.getStyleClass().add("label-field");

        patternField = createStyledTextField("e.g. mta-prod-{n}");
        patternField.setText("mta-{n}");

        // Quick-fill chips — clearly clickable buttons with a chip-like appearance.
        Label chipsLabel = new Label("Quick fill");
        chipsLabel.getStyleClass().add("label-helper");

        javafx.scene.layout.FlowPane chips = new javafx.scene.layout.FlowPane(8, 8);
        chips.setAlignment(Pos.CENTER_LEFT);
        chips.getChildren().addAll(
                quickChip("🎲 Random", "{rand}"),
                quickChip("Numbered", "host-{n}"),
                quickChip("Keep + suffix", "{old}-{n}"),
                quickChip("By zone", "mta-{az}-{n}"));

        // Token legend — wrap as chips so it reads naturally on narrow widths.
        javafx.scene.layout.FlowPane tokenLegend = new javafx.scene.layout.FlowPane(6, 4);
        tokenLegend.setAlignment(Pos.CENTER_LEFT);
        tokenLegend.getChildren().addAll(
                tokenChip("{n}", "01, 02, 03 (zero-padded)"),
                tokenChip("{i}", "1, 2, 3 (no padding)"),
                tokenChip("{az}", "availability zone"),
                tokenChip("{rand}", "random unique word"),
                tokenChip("{old}", "current name"));

        // ----- Preview table -----
        previewTable = new TableView<>();
        previewTable.setPlaceholder(new Label("Type a pattern to see the preview"));
        previewTable.getStyleClass().add("table-modern");

        TableColumn<PreviewRow, String> idCol = new TableColumn<>("Resource");
        idCol.setCellValueFactory(p -> new SimpleStringProperty(p.getValue().resourceId()));
        idCol.setPrefWidth(200);

        TableColumn<PreviewRow, String> oldCol = new TableColumn<>("Current");
        oldCol.setCellValueFactory(p -> new SimpleStringProperty(p.getValue().oldName()));
        oldCol.setPrefWidth(200);

        TableColumn<PreviewRow, String> newCol = new TableColumn<>("New");
        newCol.setCellValueFactory(p -> new SimpleStringProperty(p.getValue().newName()));
        newCol.setPrefWidth(240);

        previewTable.getColumns().addAll(idCol, oldCol, newCol);
        VBox.setVgrow(previewTable, Priority.ALWAYS);

        // Row styling: dim unchanged rows (so users can see at a glance which N
        // rows will actually be renamed).
        previewTable.setRowFactory(tv -> new TableRow<>() {
            @Override
            protected void updateItem(PreviewRow item, boolean empty) {
                super.updateItem(item, empty);
                getStyleClass().removeAll("rename-row-unchanged", "rename-row-changed");
                if (empty || item == null) return;
                if (java.util.Objects.equals(item.oldName(), item.newName())) {
                    getStyleClass().add("rename-row-unchanged");
                    setStyle("-fx-text-fill: " + AppTheme.textSecondary() + "; -fx-opacity: 0.55;");
                } else {
                    getStyleClass().add("rename-row-changed");
                    setStyle("-fx-font-weight: 600;");
                }
            }
        });

        // ----- Live status row -----
        changeSummary = new Label();
        changeSummary.getStyleClass().add("label-body");

        duplicateWarning = new Label();
        duplicateWarning.setStyle("-fx-text-fill: " + AppTheme.WARNING + "; -fx-font-weight: 600;");
        duplicateWarning.setVisible(false);
        duplicateWarning.setManaged(false);
        duplicateWarning.setWrapText(true);

        patternField.textProperty().addListener((o, a, b) -> refreshPreview());

        // Layout — preview is the focal point, fills the available space.
        VBox box = new VBox(10,
                patternLabel, patternField,
                chipsLabel, chips,
                tokenLegend,
                createSeparator(),
                new Label("Preview"), previewTable,
                changeSummary, duplicateWarning);
        VBox.setVgrow(box, Priority.ALWAYS);
        VBox.setVgrow(previewTable, Priority.ALWAYS);
        addContent(box);

        refreshPreview();
    }

    private Button quickChip(String label, String pattern) {
        Button b = new Button(label);
        b.getStyleClass().addAll("button", "button-ghost");
        b.setStyle("-fx-padding: 4 12; -fx-background-radius: 14; -fx-border-radius: 14;");
        b.setOnAction(e -> patternField.setText(pattern));
        return b;
    }

    /** Render a token like {@code {n}} as a small chip with a tooltip explaining it. */
    private Label tokenChip(String token, String tooltip) {
        Label l = new Label(token);
        l.getStyleClass().add("font-mono");
        l.setStyle("-fx-padding: 2 8; -fx-background-color: " + AppTheme.bgSecondary()
                + "; -fx-background-radius: 4; -fx-border-radius: 4; -fx-border-color: "
                + AppTheme.border() + "; -fx-border-width: 1; -fx-font-size: 11;");
        l.setTooltip(new Tooltip(tooltip));
        return l;
    }

    private void refreshPreview() {
        List<PreviewRow> rows = RenamePatternEngine.preview(patternField.getText(), targets);
        ObservableList<PreviewRow> data = FXCollections.observableArrayList(rows);
        previewTable.setItems(data);

        // Count actual changes vs no-ops, detect duplicates.
        int changed = 0, empty = 0;
        Set<String> seen = new HashSet<>();
        Set<String> dupes = new HashSet<>();
        for (PreviewRow r : rows) {
            if (r.newName() == null || r.newName().isEmpty()) {
                empty++;
                continue;
            }
            if (!seen.add(r.newName())) dupes.add(r.newName());
            if (!java.util.Objects.equals(r.newName(), r.oldName())) changed++;
        }

        // Update the summary line — color-coded.
        if (changed == 0) {
            changeSummary.setText("⚠ No changes — pattern produces names identical to current.");
            changeSummary.setStyle("-fx-text-fill: " + AppTheme.WARNING + ";");
        } else {
            int unchanged = rows.size() - changed - empty;
            String tail = unchanged > 0 ? "  •  " + unchanged + " unchanged" : "";
            changeSummary.setText("✓ " + changed + " of " + rows.size() + " will be renamed" + tail);
            changeSummary.setStyle("-fx-text-fill: " + AppTheme.SUCCESS + ";");
        }

        if (dupes.isEmpty()) {
            duplicateWarning.setVisible(false);
            duplicateWarning.setManaged(false);
        } else {
            duplicateWarning.setText("⚠ Duplicate name(s): " + String.join(", ", dupes)
                    + " — add {n} or {rand} to make each unique.");
            duplicateWarning.setVisible(true);
            duplicateWarning.setManaged(true);
        }

        // Disable the Rename button when there's nothing to do or duplicates exist.
        if (renameBtn != null) {
            renameBtn.setDisable(changed == 0 || !dupes.isEmpty() || empty > 0);
        }
    }

    // ================================ Submit ================================

    private Map<String, String> collectResult() {
        if (targets.size() == 1) {
            String typed = singleNameField.getText() == null ? "" : singleNameField.getText().trim();
            if (typed.isEmpty()) {
                ToastNotification.warning("Name cannot be empty");
                return null;
            }
            if (typed.equals(targets.get(0).safeCurrentName())) {
                ToastNotification.info("Name unchanged");
                return null;
            }
            Map<String, String> out = new LinkedHashMap<>();
            out.put(targets.get(0).resourceId(), typed);
            return out;
        }

        // Bulk
        String pattern = patternField.getText() == null ? "" : patternField.getText().trim();
        if (pattern.isEmpty()) {
            ToastNotification.warning("Pattern cannot be empty");
            return null;
        }
        Map<String, String> expanded = RenamePatternEngine.expand(pattern, targets);
        // Drop no-op entries (new == old)
        Map<String, String> changed = new LinkedHashMap<>();
        List<String> empties = new ArrayList<>();
        for (RenameTarget t : targets) {
            String n = expanded.get(t.resourceId());
            if (n == null || n.isEmpty()) {
                empties.add(t.resourceId());
                continue;
            }
            if (!n.equals(t.safeCurrentName())) {
                changed.put(t.resourceId(), n);
            }
        }
        if (!empties.isEmpty()) {
            ToastNotification.warning("Pattern produced empty names for " + empties.size() + " row(s)");
            return null;
        }
        if (changed.isEmpty()) {
            ToastNotification.info("All names already match the pattern — nothing to do");
            return null;
        }
        return changed;
    }
}
