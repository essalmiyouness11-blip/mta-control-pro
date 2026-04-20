package com.agency.mtacontrol.ui.components.iprenewal;

import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.beans.property.BooleanProperty;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

/**
 * Shared UI helpers used by both {@link RdnsGroupPanelView} and
 * {@link SpfGroupPanelView}: status pills, collapse chevrons, instance chips,
 * and themed field labels. Centralizing these keeps the two panel views in
 * visual sync and avoids style drift.
 */
public final class GroupCardHelpers {

    private GroupCardHelpers() {}

    /** Resolve an instance ID to its friendly name. Shows name + short-ID for clarity.
     *  Always consults {@code instancesData} first (live session data wins) and
     *  falls back to the persisted label cache passed by the group config so
     *  groups restored from a preset — or ones whose AWS session hasn't
     *  finished enumerating yet — still render their server names. */
    static String resolveInstanceLabel(IPRenewalModel model, String instanceId) {
        return resolveInstanceLabel(model, instanceId, null);
    }

    static String resolveInstanceLabel(IPRenewalModel model, String instanceId,
                                       java.util.Map<String, String> cachedLabels) {
        if (instanceId == null || instanceId.isBlank()) return "—";
        // Exact match on instanceId first.
        for (IPRenewalModel.InstanceRowData row : model.instancesData()) {
            if (instanceId.equals(row.getInstanceId())) {
                String name = row.getInstanceName();
                if (name != null && !name.isBlank()) return name;
                // Row exists but has no name yet — fall through to cache lookup.
                break;
            }
        }
        // Prefix/suffix match — handles format drift between a restored preset's
        // stored IDs and the current session's discovered IDs (e.g. truncated
        // vs full). Prefer the matched row's name over any partial id fallback.
        for (IPRenewalModel.InstanceRowData row : model.instancesData()) {
            String rowId = row.getInstanceId();
            if (rowId == null) continue;
            if (rowId.endsWith(instanceId) || instanceId.endsWith(rowId)
                    || rowId.startsWith(instanceId) || instanceId.startsWith(rowId)) {
                String name = row.getInstanceName();
                if (name != null && !name.isBlank()) return name;
                break;
            }
        }
        // Cached label (from the persisted group config) — this is the whole
        // point of SpfGroupConfig.instanceLabels / RdnsGroupConfig.instanceLabels:
        // preserve the name the user saw at save time, even if this session
        // hasn't loaded that instance yet (or ever).
        if (cachedLabels != null) {
            String cached = cachedLabels.get(instanceId);
            if (cached != null && !cached.isBlank()) return cached;
        }
        // Not matched in current data and no cache — return the full id. "…e7286b"
        // looks like noise; the full "i-0e7a9b33cfef5e7286b" is at least recognizable.
        return instanceId;
    }

    /** Status pill for a group card header. Green=ready, amber=incomplete, red=invalid. */
    static Label createStatusPill() {
        Label pill = new Label();
        pill.setStyle(pillStyle(AppTheme.SUCCESS_BG, AppTheme.SUCCESS_DARK));
        return pill;
    }

    /** Update status pill appearance based on validation state. */
    static void updateStatusPill(Label pill, boolean valid, String errorText, boolean hasContent) {
        if (!hasContent) {
            pill.setText("● Empty");
            pill.setStyle(pillStyle(AppTheme.NEUTRAL_BG, AppTheme.NEUTRAL_DARK));
            pill.setTooltip(new Tooltip("This group has no instances or domain configured"));
        } else if (valid) {
            pill.setText("● Ready");
            pill.setStyle(pillStyle(AppTheme.SUCCESS_BG, AppTheme.SUCCESS_DARK));
            pill.setTooltip(new Tooltip("Group is fully configured"));
        } else {
            pill.setText("⚠ Needs attention");
            pill.setStyle(pillStyle(AppTheme.WARNING_BG, AppTheme.WARNING_DARK));
            pill.setTooltip(new Tooltip(errorText != null && !errorText.isBlank()
                    ? errorText : "Complete required fields"));
        }
    }

    private static String pillStyle(String bg, String fg) {
        return "-fx-background-color: " + bg + "; -fx-text-fill: " + fg + "; "
                + "-fx-background-radius: 10; -fx-padding: 2 8; "
                + "-fx-font-size: 10px; -fx-font-weight: 600;";
    }

    /** Chevron button for collapsible card body. Rotates 90° when expanded. */
    static Button createCollapseChevron(BooleanProperty expandedProperty) {
        Button btn = new Button();
        FontIcon chevron = new FontIcon(FontAwesomeSolid.CHEVRON_RIGHT);
        chevron.setIconSize(10);
        try { chevron.setIconColor(javafx.scene.paint.Color.web(AppTheme.TEXT_SECONDARY)); } catch (Exception ignored) {}
        btn.setGraphic(chevron);
        btn.setStyle("-fx-background-color: transparent; -fx-cursor: hand; -fx-padding: 4 6;");
        btn.setTooltip(new Tooltip("Collapse/expand this group"));
        // Rotate chevron when expanded
        expandedProperty.addListener((obs, o, n) -> chevron.setRotate(n ? 90 : 0));
        chevron.setRotate(expandedProperty.get() ? 90 : 0);
        btn.setOnAction(e -> expandedProperty.set(!expandedProperty.get()));
        return btn;
    }

    /** Build a compact themed field label. */
    static Label fieldLabel(String text) {
        Label lbl = new Label(text);
        lbl.setStyle("-fx-font-size: 12px; -fx-font-weight: 600; -fx-text-fill: " + AppTheme.TEXT_SECONDARY + ";");
        return lbl;
    }

    /** Build a themed form row with a label minWidth of 90px. */
    static HBox formRow(String labelText, double labelWidth) {
        HBox row = new HBox(AppTheme.SPACING_SM);
        row.setAlignment(Pos.CENTER_LEFT);
        Label lbl = fieldLabel(labelText);
        lbl.setMinWidth(labelWidth);
        row.getChildren().add(lbl);
        return row;
    }

    /** Create a removable instance chip — used by both RDNS and SPF panels. */
    static HBox createInstanceChip(IPRenewalModel model, String instanceId,
                                    String bgColor, Runnable onRemove) {
        return createInstanceChip(model, instanceId, bgColor, onRemove, null);
    }

    /** Overload with a persisted-label cache for restored groups. */
    static HBox createInstanceChip(IPRenewalModel model, String instanceId,
                                    String bgColor, Runnable onRemove,
                                    java.util.Map<String, String> cachedLabels) {
        String name = resolveInstanceLabel(model, instanceId, cachedLabels);
        HBox chip = new HBox(3);
        chip.setAlignment(Pos.CENTER);
        chip.setPadding(new Insets(2, 6, 2, 8));
        chip.setStyle("-fx-background-color: " + bgColor + "; "
                + "-fx-background-radius: 12; "
                + "-fx-border-color: " + AppTheme.BORDER + "; "
                + "-fx-border-radius: 12;");

        Label label = new Label(name);
        label.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.TEXT_PRIMARY + ";");
        label.setTooltip(new Tooltip(instanceId));

        Button removeChip = new Button();
        FontIcon x = new FontIcon(FontAwesomeSolid.TIMES);
        x.setIconSize(8);
        try { x.setIconColor(javafx.scene.paint.Color.web(AppTheme.TEXT_SECONDARY)); } catch (Exception ignored) {}
        removeChip.setGraphic(x);
        removeChip.setStyle("-fx-background-color: transparent; -fx-cursor: hand; -fx-padding: 0 2;");
        removeChip.setOnAction(e -> onRemove.run());
        removeChip.setOnMouseEntered(ev -> {
            try { x.setIconColor(javafx.scene.paint.Color.web(AppTheme.DANGER)); } catch (Exception ignored) {}
        });
        removeChip.setOnMouseExited(ev -> {
            try { x.setIconColor(javafx.scene.paint.Color.web(AppTheme.TEXT_SECONDARY)); } catch (Exception ignored) {}
        });

        chip.getChildren().addAll(label, removeChip);
        return chip;
    }

    /** Empty-state label for chip flow pane. */
    static Label createEmptyChipsLabel(String text) {
        Label empty = new Label(text);
        empty.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.TEXT_TERTIARY + "; -fx-font-style: italic;");
        return empty;
    }

    /** Themed card background + border + shadow for group panels. */
    static String cardStyle() {
        return "-fx-background-color: " + AppTheme.SURFACE + "; "
                + "-fx-background-radius: " + AppTheme.RADIUS_LG + "; "
                + "-fx-border-color: " + AppTheme.BORDER + "; "
                + "-fx-border-radius: " + AppTheme.RADIUS_LG + "; "
                + "-fx-border-width: 1; "
                + "-fx-effect: " + AppTheme.SHADOW_SM + ";";
    }

    /** Invalid-state border override (amber warning border). */
    static String cardWarningStyle() {
        return "-fx-background-color: " + AppTheme.SURFACE + "; "
                + "-fx-background-radius: " + AppTheme.RADIUS_LG + "; "
                + "-fx-border-color: " + AppTheme.WARNING + "; "
                + "-fx-border-radius: " + AppTheme.RADIUS_LG + "; "
                + "-fx-border-width: 1.5; "
                + "-fx-effect: " + AppTheme.SHADOW_SM + ";";
    }

    static VBox createBodyWrapper(double spacing) {
        VBox body = new VBox(spacing);
        return body;
    }

    /**
     * Diff-based chip rebuild. Only removes chips whose IDs disappeared and
     * adds chips for newly-present IDs — avoids rebuilding the whole FlowPane
     * on every list mutation. Chip identity is tracked via {@code setUserData}.
     */
    static void syncChips(javafx.scene.layout.FlowPane chipPane,
                           java.util.List<String> desiredIds,
                           IPRenewalModel model,
                           String bgColor,
                           java.util.function.Consumer<String> onRemove,
                           String emptyText) {
        syncChips(chipPane, desiredIds, model, bgColor, onRemove, emptyText, null);
    }

    /** Overload that takes a persisted label cache (from SpfGroupConfig /
     *  RdnsGroupConfig) so restored presets render server names even before
     *  instancesData() has loaded. */
    static void syncChips(javafx.scene.layout.FlowPane chipPane,
                           java.util.List<String> desiredIds,
                           IPRenewalModel model,
                           String bgColor,
                           java.util.function.Consumer<String> onRemove,
                           String emptyText,
                           java.util.Map<String, String> cachedLabels) {
        // Empty state
        if (desiredIds.isEmpty()) {
            chipPane.getChildren().clear();
            chipPane.getChildren().add(createEmptyChipsLabel(emptyText));
            return;
        }
        // Remove the empty-state label if present
        chipPane.getChildren().removeIf(n -> n instanceof Label);

        // Always rebuild rather than diff so a newly-arrived InstanceRowData
        // (instancesData() listener fire) actually refreshes chip labels from
        // id → name. Chip count is small (per-group), so this is cheap.
        chipPane.getChildren().clear();
        for (String id : desiredIds) {
            HBox chip = createInstanceChip(model, id, bgColor, () -> onRemove.accept(id), cachedLabels);
            chip.setUserData(id);
            chipPane.getChildren().add(chip);
        }
    }

    /**
     * Attach a debounced listener to a TextField. The callback runs after the
     * user stops typing for {@code delayMs} milliseconds. Avoids rebuilding
     * filtered lists on every keystroke.
     */
    static void debouncedTextListener(javafx.scene.control.TextField field,
                                       int delayMs,
                                       java.util.function.Consumer<String> onChange) {
        javafx.animation.PauseTransition pause =
                new javafx.animation.PauseTransition(javafx.util.Duration.millis(delayMs));
        pause.setOnFinished(e -> onChange.accept(field.getText() == null ? "" : field.getText()));
        field.textProperty().addListener((obs, o, n) -> pause.playFromStart());
    }

    /**
     * Show a confirm dialog for destructive operations. When {@code confirmPhrase}
     * is null or blank, renders a plain OK/Cancel confirm. When provided, adds a
     * GitHub-style type-to-confirm text field that gates the OK button.
     * Returns true if confirmed, false otherwise.
     */
    public static boolean confirmDestructive(String title, String warningMessage, String confirmPhrase) {
        boolean requireTyping = confirmPhrase != null && !confirmPhrase.isBlank();
        javafx.scene.control.Dialog<Boolean> dialog = new javafx.scene.control.Dialog<>();
        dialog.setTitle(title);
        dialog.setHeaderText(null);
        dialog.getDialogPane().getButtonTypes().addAll(
                javafx.scene.control.ButtonType.CANCEL,
                new javafx.scene.control.ButtonType("Confirm", javafx.scene.control.ButtonBar.ButtonData.OK_DONE));
        dialog.getDialogPane().setPrefWidth(480);

        // Apply theme
        try {
            String awsCss = GroupCardHelpers.class.getResource("/css/aws-theme.css") != null
                    ? GroupCardHelpers.class.getResource("/css/aws-theme.css").toExternalForm() : null;
            String darkCss = GroupCardHelpers.class.getResource("/css/dark-theme.css") != null
                    ? GroupCardHelpers.class.getResource("/css/dark-theme.css").toExternalForm() : null;
            if (awsCss != null) dialog.getDialogPane().getStylesheets().add(awsCss);
            if (darkCss != null) dialog.getDialogPane().getStylesheets().add(darkCss);
            dialog.getDialogPane().getStyleClass().add("bg-surface");
        } catch (Exception ignored) {}

        // Warning banner
        FontIcon warnIcon = new FontIcon(FontAwesomeSolid.EXCLAMATION_TRIANGLE);
        warnIcon.setIconSize(18);
        try { warnIcon.setIconColor(javafx.scene.paint.Color.web(AppTheme.DANGER)); } catch (Exception ignored) {}

        Label titleLabel = new Label("This action cannot be undone");
        titleLabel.setStyle("-fx-font-size: 14px; -fx-font-weight: 700; -fx-text-fill: " + AppTheme.DANGER + ";");

        Label msgLabel = new Label(warningMessage);
        msgLabel.setWrapText(true);
        msgLabel.setStyle("-fx-font-size: 12px; -fx-text-fill: " + AppTheme.TEXT_PRIMARY + ";");

        HBox header = new HBox(AppTheme.SPACING_SM, warnIcon, titleLabel);
        header.setAlignment(javafx.geometry.Pos.CENTER_LEFT);

        VBox content = new VBox(AppTheme.SPACING_SM, header, msgLabel);
        content.setPadding(new javafx.geometry.Insets(8));

        javafx.scene.Node okBtn = dialog.getDialogPane().lookupButton(
                dialog.getDialogPane().getButtonTypes().stream()
                        .filter(bt -> bt.getButtonData() == javafx.scene.control.ButtonBar.ButtonData.OK_DONE)
                        .findFirst().orElseThrow());

        if (requireTyping) {
            Label instructionLabel = new Label("To confirm, type: " + confirmPhrase);
            instructionLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.TEXT_SECONDARY + "; -fx-padding: 8 0 0 0;");
            javafx.scene.control.TextField confirmInput = new javafx.scene.control.TextField();
            confirmInput.setPromptText(confirmPhrase);
            com.agency.mtacontrol.ui.theme.StyleUtils.applyTextField(confirmInput);
            content.getChildren().addAll(instructionLabel, confirmInput);
            okBtn.setDisable(true);
            confirmInput.textProperty().addListener((obs, o, n) ->
                    okBtn.setDisable(n == null || !n.equals(confirmPhrase)));
        }

        dialog.getDialogPane().setContent(content);

        dialog.setResultConverter(btn ->
                btn != null && btn.getButtonData() == javafx.scene.control.ButtonBar.ButtonData.OK_DONE);

        return dialog.showAndWait().orElse(false);
    }

    /**
     * Apply a subtle shimmer "skeleton" style to a ComboBox to indicate loading.
     * Removes it when loading finishes.
     */
    static void bindSkeletonToLoading(javafx.scene.control.ComboBox<?> combo,
                                       javafx.beans.property.BooleanProperty loadingProperty) {
        Runnable update = () -> {
            if (loadingProperty.get()) {
                combo.setStyle(combo.getStyle()
                        + "-fx-background-color: linear-gradient(to right, "
                        + AppTheme.BG_SECONDARY + ", " + AppTheme.SURFACE_HOVER + ", "
                        + AppTheme.BG_SECONDARY + "); -fx-opacity: 0.75;");
                combo.setDisable(true);
            } else {
                combo.setStyle("");
                com.agency.mtacontrol.ui.theme.StyleUtils.applyComboBox(combo);
                combo.setDisable(false);
            }
        };
        update.run();
        loadingProperty.addListener((o, a, b) -> update.run());
    }
}
