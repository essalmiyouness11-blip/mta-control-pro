package com.agency.mtacontrol.ui.components.diagnostics;

import com.agency.mtacontrol.security.export.ExportScheduleConfig;
import com.agency.mtacontrol.security.export.ScheduledAuditExporter;
import com.agency.mtacontrol.ui.components.ToastNotification;
import com.agency.mtacontrol.ui.theme.AppTheme;
import com.agency.mtacontrol.ui.theme.StyleUtils;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.Spinner;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.DirectoryChooser;
import javafx.stage.Modality;
import javafx.stage.Stage;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/**
 * Admin settings dialog for the {@link ScheduledAuditExporter}: enable,
 * target folder, run hour, range, retention. Includes an "Export now"
 * button for on-demand runs and a status display of the last successful run.
 */
public class ScheduledExportSettingsDialog {

    private static final DateTimeFormatter TIME_FMT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault());

    private final Stage stage;
    private final Label statusLabel;

    public ScheduledExportSettingsDialog(javafx.stage.Window owner) {
        stage = new Stage();
        stage.setTitle("Scheduled Audit Export");
        if (owner != null) stage.initOwner(owner);
        stage.initModality(Modality.NONE);

        ExportScheduleConfig config = ScheduledAuditExporter.get().getConfig();

        // Header
        FontIcon icon = new FontIcon(FontAwesomeSolid.FILE_EXPORT);
        icon.setIconSize(20);
        try { icon.setIconColor(javafx.scene.paint.Color.web(AppTheme.PRIMARY)); } catch (Exception ignored) {}
        Label title = new Label("Scheduled Audit Export");
        title.setStyle("-fx-font-size: 16px; -fx-font-weight: 700;");
        Label subtitle = new Label("Automatically drop a daily CSV of the audit log for compliance review.");
        subtitle.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.TEXT_SECONDARY + ";");
        VBox titleBox = new VBox(2, title, subtitle);
        HBox header = new HBox(AppTheme.SPACING_MD, icon, titleBox);
        header.setAlignment(Pos.CENTER_LEFT);

        // Enable toggle
        CheckBox enabled = new CheckBox("Enable scheduled daily exports");
        enabled.setSelected(config.isEnabled());
        enabled.setStyle("-fx-font-size: 12px; -fx-font-weight: 600;");

        // Target folder
        TextField folderField = new TextField(
                config.getTargetFolder() != null ? config.getTargetFolder() : "(default: app data / audit-exports)");
        folderField.setEditable(false);
        StyleUtils.applyTextField(folderField);
        HBox.setHgrow(folderField, Priority.ALWAYS);
        Button chooseFolder = new Button("Choose folder");
        chooseFolder.setGraphic(iconSmall(FontAwesomeSolid.FOLDER_OPEN));
        StyleUtils.applyGhostButton(chooseFolder);
        chooseFolder.setOnAction(e -> {
            DirectoryChooser dc = new DirectoryChooser();
            dc.setTitle("Choose audit export folder");
            java.io.File chosen = dc.showDialog(stage);
            if (chosen != null) folderField.setText(chosen.getAbsolutePath());
        });
        HBox folderRow = new HBox(AppTheme.SPACING_SM, folderField, chooseFolder);

        // Spinners
        Spinner<Integer> hourSpinner = new Spinner<>(0, 23, config.getRunAtHour());
        hourSpinner.setEditable(true);
        hourSpinner.setPrefWidth(80);
        Spinner<Integer> rangeSpinner = new Spinner<>(1, 365, config.getRangeDays());
        rangeSpinner.setEditable(true);
        rangeSpinner.setPrefWidth(100);
        Spinner<Integer> retentionSpinner = new Spinner<>(1, 3650, config.getRetentionDays());
        retentionSpinner.setEditable(true);
        retentionSpinner.setPrefWidth(100);

        HBox paramsRow = new HBox(AppTheme.SPACING_LG,
                paramGroup("Run at hour (0-23)", hourSpinner,
                        "Local time. Scheduler wakes every 15 min and runs once per day after this hour."),
                paramGroup("Include last N days", rangeSpinner,
                        "How many days of audit history to include in each export."),
                paramGroup("Keep exports for N days", retentionSpinner,
                        "Exports older than this are deleted automatically.")
        );

        // Save button
        Button saveBtn = new Button("Save");
        saveBtn.setGraphic(iconSmall(FontAwesomeSolid.SAVE));
        StyleUtils.applyPrimaryButton(saveBtn);
        saveBtn.setOnAction(e -> {
            ExportScheduleConfig updated = new ExportScheduleConfig();
            updated.setEnabled(enabled.isSelected());
            String folder = folderField.getText();
            if (folder != null && !folder.startsWith("(default")) {
                updated.setTargetFolder(folder);
            }
            updated.setRunAtHour(hourSpinner.getValue());
            updated.setRangeDays(rangeSpinner.getValue());
            updated.setRetentionDays(retentionSpinner.getValue());
            ScheduledAuditExporter.get().updateConfig(updated);
            ToastNotification.success("Scheduled export settings saved");
        });

        // Run-now button
        Button runNowBtn = new Button("Export now");
        runNowBtn.setGraphic(iconSmall(FontAwesomeSolid.DOWNLOAD));
        StyleUtils.applySecondaryButton(runNowBtn);
        runNowBtn.setTooltip(new Tooltip(
                "Write an export immediately, ignoring the schedule. Uses the currently-saved settings."));
        runNowBtn.setOnAction(e -> {
            try {
                Path file = ScheduledAuditExporter.get().exportNow();
                ToastNotification.success("Exported to " + file);
                refreshStatus();
            } catch (Exception ex) {
                ToastNotification.error("Export failed: " + ex.getMessage());
            }
        });

        HBox buttonRow = new HBox(AppTheme.SPACING_SM, saveBtn, runNowBtn);
        buttonRow.setAlignment(Pos.CENTER_LEFT);

        // Status
        statusLabel = new Label();
        statusLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.TEXT_TERTIARY + ";");
        refreshStatus();

        VBox root = new VBox(AppTheme.SPACING_LG,
                header,
                enabled,
                labeledSection("Destination", folderRow),
                paramsRow,
                buttonRow,
                new Region() {{ setPrefHeight(8); }},
                statusLabel);
        root.setPadding(new Insets(18));
        root.setStyle("-fx-background-color: " + AppTheme.BG_PRIMARY + ";");

        Scene scene = new Scene(root, 620, 420);
        try {
            String awsCss = getClass().getResource("/css/aws-theme.css") != null
                    ? getClass().getResource("/css/aws-theme.css").toExternalForm() : null;
            if (awsCss != null) scene.getStylesheets().add(awsCss);
        } catch (Exception ignored) {}
        stage.setScene(scene);
    }

    public void show() { stage.show(); }

    private void refreshStatus() {
        Instant lastRun = ScheduledAuditExporter.get().getLastRunAt();
        int rows = ScheduledAuditExporter.get().getLastRunRowCount();
        String err = ScheduledAuditExporter.get().getLastRunError();
        if (err != null) {
            statusLabel.setText("Last run FAILED: " + err);
            statusLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.DANGER + ";");
        } else if (lastRun != null) {
            statusLabel.setText("Last run: " + TIME_FMT.format(lastRun)
                    + "  (" + rows + " rows, " + formatRelative(lastRun) + ")");
            statusLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.TEXT_SECONDARY + ";");
        } else {
            statusLabel.setText("No exports have run yet.");
            statusLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.TEXT_TERTIARY + "; -fx-font-style: italic;");
        }
    }

    private VBox paramGroup(String label, Spinner<?> spinner, String tooltip) {
        Label lbl = new Label(label);
        lbl.setStyle("-fx-font-size: 11px; -fx-font-weight: 600; -fx-text-fill: " + AppTheme.TEXT_SECONDARY + ";");
        lbl.setTooltip(new Tooltip(tooltip));
        VBox box = new VBox(4, lbl, spinner);
        return box;
    }

    private VBox labeledSection(String label, javafx.scene.Node content) {
        Label lbl = new Label(label);
        lbl.setStyle("-fx-font-size: 11px; -fx-font-weight: 600; -fx-text-fill: " + AppTheme.TEXT_SECONDARY + ";");
        VBox box = new VBox(6, lbl, content);
        return box;
    }

    private static String formatRelative(Instant ts) {
        Duration d = Duration.between(ts, Instant.now());
        long sec = d.getSeconds();
        if (sec < 60) return sec + "s ago";
        if (sec < 3600) return (sec / 60) + "m ago";
        if (sec < 86400) return (sec / 3600) + "h ago";
        return (sec / 86400) + "d ago";
    }

    private FontIcon iconSmall(FontAwesomeSolid t) {
        FontIcon i = new FontIcon(t);
        i.setIconSize(10);
        return i;
    }
}
