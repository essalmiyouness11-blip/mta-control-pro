package com.agency.mtacontrol.ui.components.diagnostics;

import com.agency.mtacontrol.security.alerts.AlertRule;
import com.agency.mtacontrol.security.alerts.AlertRuleEngine;
import com.agency.mtacontrol.ui.components.ToastNotification;
import com.agency.mtacontrol.ui.theme.AppTheme;
import com.agency.mtacontrol.ui.theme.StyleUtils;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.Spinner;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

/**
 * Admin editor for {@link AlertRule}s. Lists all configured rules with
 * enable/disable toggle, severity, threshold, window, and cooldown.
 * Persists changes immediately via {@link AlertRuleEngine#updateRule}.
 *
 * <p>The rule <em>type</em> is not editable — each default rule has a
 * specific semantic meaning tied to its code path. Admins tune the
 * thresholds, not what the rules evaluate.
 */
public class AlertRuleEditorDialog {

    private final Stage stage;
    private final VBox rulesContainer;

    public AlertRuleEditorDialog(javafx.stage.Window owner) {
        stage = new Stage();
        stage.setTitle("Alert Rules");
        if (owner != null) stage.initOwner(owner);
        stage.initModality(Modality.NONE);

        VBox root = new VBox(AppTheme.SPACING_MD);
        root.setPadding(new Insets(14));
        root.setStyle("-fx-background-color: " + AppTheme.BG_PRIMARY + ";");

        root.getChildren().add(buildHeader());

        rulesContainer = new VBox(AppTheme.SPACING_MD);
        javafx.scene.control.ScrollPane sp = new javafx.scene.control.ScrollPane(rulesContainer);
        sp.setFitToWidth(true);
        sp.setStyle("-fx-background-color: transparent; -fx-background: transparent;");
        VBox.setVgrow(sp, Priority.ALWAYS);
        root.getChildren().add(sp);

        root.getChildren().add(buildFooter());

        renderRules();

        Scene scene = new Scene(root, 720, 620);
        try {
            String awsCss = getClass().getResource("/css/aws-theme.css") != null
                    ? getClass().getResource("/css/aws-theme.css").toExternalForm() : null;
            String darkCss = getClass().getResource("/css/dark-theme.css") != null
                    ? getClass().getResource("/css/dark-theme.css").toExternalForm() : null;
            if (awsCss != null) scene.getStylesheets().add(awsCss);
            if (darkCss != null) scene.getStylesheets().add(darkCss);
        } catch (Exception ignored) {}
        stage.setScene(scene);
    }

    public void show() {
        // Alert rules are team-wide — one rules file, edited by any admin.
        // Serialize concurrent edits so two admins aren't silently writing
        // over each other's new rules. Lock releases when the stage hides.
        final com.agency.mtacontrol.service.sync.ResourceLockService.Lease lease;
        if (com.agency.mtacontrol.service.sync.PersonalFileSyncHook.isEnabled()) {
            lease = LockedEditGuard.acquireOrPrompt(
                    stage.getOwner(), "alert-rules", 300, "Alert Rules");
            if (lease == null) return; // admin cancelled the conflict
        } else {
            lease = null;
        }
        stage.setOnHidden(e -> {
            if (lease != null) lease.release();
        });
        stage.show();
    }

    // ──────────────── UI construction ────────────────

    private HBox buildHeader() {
        FontIcon icon = new FontIcon(FontAwesomeSolid.BELL);
        icon.setIconSize(20);
        try { icon.setIconColor(javafx.scene.paint.Color.web(AppTheme.PRIMARY)); } catch (Exception ignored) {}

        Label title = new Label("Alert Rules");
        title.setStyle("-fx-font-size: 16px; -fx-font-weight: 700;");

        Label subtitle = new Label("Rules run every 30s against the audit log. Matching events fire notifications to all admins.");
        subtitle.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.TEXT_SECONDARY + ";");

        VBox titleBox = new VBox(2, title, subtitle);
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        HBox header = new HBox(AppTheme.SPACING_MD, icon, titleBox, spacer);
        header.setAlignment(Pos.CENTER_LEFT);
        return header;
    }

    private HBox buildFooter() {
        Button resetBtn = new Button("Restore defaults");
        resetBtn.setGraphic(iconSmall(FontAwesomeSolid.UNDO));
        StyleUtils.applyGhostButton(resetBtn);
        resetBtn.setTooltip(new Tooltip("Replace all rules with the factory defaults. Cooldown state is cleared."));
        resetBtn.setOnAction(e -> {
            Alert confirm = new Alert(Alert.AlertType.CONFIRMATION,
                    "Replace the current rules with the factory defaults?\n\n"
                    + "Your customizations will be lost. Cooldown history will be cleared.",
                    javafx.scene.control.ButtonType.CANCEL,
                    new javafx.scene.control.ButtonType("Restore",
                            javafx.scene.control.ButtonBar.ButtonData.YES));
            confirm.setTitle("Restore default rules");
            confirm.setHeaderText(null);
            confirm.showAndWait().ifPresent(bt -> {
                if (bt.getButtonData() == javafx.scene.control.ButtonBar.ButtonData.YES) {
                    AlertRuleEngine.get().resetToDefaults();
                    renderRules();
                    ToastNotification.success("Default rules restored");
                }
            });
        });

        Button closeBtn = new Button("Close");
        StyleUtils.applySecondaryButton(closeBtn);
        closeBtn.setOnAction(e -> stage.close());

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        HBox footer = new HBox(AppTheme.SPACING_SM, resetBtn, spacer, closeBtn);
        footer.setAlignment(Pos.CENTER_LEFT);
        footer.setPadding(new Insets(10, 0, 0, 0));
        return footer;
    }

    private void renderRules() {
        rulesContainer.getChildren().clear();
        for (AlertRule rule : AlertRuleEngine.get().getRules()) {
            rulesContainer.getChildren().add(buildRuleCard(rule));
        }
    }

    private VBox buildRuleCard(AlertRule rule) {
        // Header row: enable toggle + name + severity + type badge
        CheckBox enabled = new CheckBox();
        enabled.setSelected(rule.isEnabled());
        enabled.selectedProperty().addListener((o, a, b) -> {
            rule.setEnabled(b);
            AlertRuleEngine.get().updateRule(rule);
        });

        Label name = new Label(rule.getName());
        name.setStyle("-fx-font-size: 13px; -fx-font-weight: 700; -fx-text-fill: " + AppTheme.TEXT_PRIMARY + ";");

        Label typeBadge = new Label(rule.getType().name().replace('_', ' ').toLowerCase());
        typeBadge.setStyle("-fx-font-size: 9px; -fx-background-color: " + AppTheme.NEUTRAL_BG + "; "
                + "-fx-text-fill: " + AppTheme.NEUTRAL_DARK + "; "
                + "-fx-background-radius: 8; -fx-padding: 1 6; -fx-font-weight: 700;");

        ComboBox<AlertRule.Severity> severityCombo = new ComboBox<>(
                javafx.collections.FXCollections.observableArrayList(AlertRule.Severity.values()));
        severityCombo.setValue(rule.getSeverity());
        severityCombo.setPrefWidth(110);
        StyleUtils.applyComboBox(severityCombo);
        severityCombo.valueProperty().addListener((o, a, b) -> {
            if (b != null) {
                rule.setSeverity(b);
                AlertRuleEngine.get().updateRule(rule);
            }
        });

        Region headerSpacer = new Region();
        HBox.setHgrow(headerSpacer, Priority.ALWAYS);

        HBox headerRow = new HBox(AppTheme.SPACING_SM, enabled, name, typeBadge, headerSpacer, severityCombo);
        headerRow.setAlignment(Pos.CENTER_LEFT);

        // Description
        Label desc = new Label(rule.getDescription() != null ? rule.getDescription() : "");
        desc.setWrapText(true);
        desc.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.TEXT_SECONDARY + ";");

        // Parameters — different per rule type
        HBox paramsRow = new HBox(AppTheme.SPACING_LG);
        paramsRow.setAlignment(Pos.CENTER_LEFT);

        if (rule.getType() == AlertRule.Type.FAILED_LOGIN_SPIKE
                || rule.getType() == AlertRule.Type.USER_RATE_ANOMALY) {
            paramsRow.getChildren().addAll(
                    buildSpinnerField("Threshold", rule.getThreshold(), 1, 1000,
                            v -> { rule.setThreshold(v); AlertRuleEngine.get().updateRule(rule); }),
                    buildSpinnerField("Window (min)", rule.getWindowMinutes(), 1, 1440,
                            v -> { rule.setWindowMinutes(v); AlertRuleEngine.get().updateRule(rule); })
            );
        } else if (rule.getType() == AlertRule.Type.AFTER_HOURS_DESTRUCTIVE) {
            paramsRow.getChildren().addAll(
                    buildSpinnerField("Start hour", rule.getBusinessStartHour(), 0, 23,
                            v -> { rule.setBusinessStartHour(v); AlertRuleEngine.get().updateRule(rule); }),
                    buildSpinnerField("End hour", rule.getBusinessEndHour(), 0, 23,
                            v -> { rule.setBusinessEndHour(v); AlertRuleEngine.get().updateRule(rule); })
            );
        }

        paramsRow.getChildren().add(
                buildSpinnerField("Cooldown (min)", rule.getCooldownMinutes(), 0, 1440,
                        v -> { rule.setCooldownMinutes(v); AlertRuleEngine.get().updateRule(rule); })
        );

        VBox card = new VBox(AppTheme.SPACING_SM, headerRow, desc, paramsRow);
        card.setPadding(new Insets(14, 16, 14, 16));
        card.setStyle("-fx-background-color: " + AppTheme.SURFACE + "; "
                + "-fx-border-color: " + AppTheme.BORDER + "; "
                + "-fx-border-radius: " + AppTheme.RADIUS_MD + "; "
                + "-fx-background-radius: " + AppTheme.RADIUS_MD + ";");
        return card;
    }

    private VBox buildSpinnerField(String label, int value, int min, int max,
                                    java.util.function.IntConsumer onChange) {
        Label lbl = new Label(label);
        lbl.setStyle("-fx-font-size: 10px; -fx-font-weight: 600; -fx-text-fill: " + AppTheme.TEXT_TERTIARY + ";");

        Spinner<Integer> spinner = new Spinner<>(min, max, value);
        spinner.setPrefWidth(110);
        spinner.setEditable(true);
        spinner.valueProperty().addListener((o, a, b) -> {
            if (b != null) onChange.accept(b);
        });

        VBox box = new VBox(2, lbl, spinner);
        return box;
    }

    private FontIcon iconSmall(FontAwesomeSolid t) {
        FontIcon i = new FontIcon(t);
        i.setIconSize(10);
        return i;
    }
}
