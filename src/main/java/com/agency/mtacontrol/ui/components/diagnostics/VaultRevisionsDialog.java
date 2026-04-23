package com.agency.mtacontrol.ui.components.diagnostics;

import com.agency.mtacontrol.service.sync.PersonalFileSyncHook;
import com.agency.mtacontrol.service.sync.S3SyncService;
import com.agency.mtacontrol.ui.components.BaseDialog;
import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.application.Platform;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.scene.control.*;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * Admin view of the team-vault version history. Lists every past version
 * from S3 (versioning must be enabled — Item 1 auto-enables on preview
 * and warns otherwise), and lets an admin roll back to any of them with
 * a single click.
 *
 * <p>Restore is server-side (CopyObject with sourceVersionId) so it's
 * fast even for large vault files and doesn't need to download + decrypt
 * the old version locally.
 *
 * <p>This replaces nothing — the regular save path still writes new
 * versions. Restore is for "undo a mistake someone just made" and for
 * admin-level recovery. A concurrent save lands as a new version; it
 * doesn't conflict with a restore.
 */
public class VaultRevisionsDialog extends BaseDialog<Void> {

    private static final DateTimeFormatter DT_FMT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault());

    private final String filename;
    private final ObservableList<Row> rows = FXCollections.observableArrayList();
    private final Label statusLabel = new Label();

    public VaultRevisionsDialog(Window owner, String filename, String displayName) {
        this.filename = filename;
        initOwner(owner);
        setTitle(displayName + " — Revisions");
        setResizable(true);

        Label title = new Label(displayName + " Revisions");
        title.setStyle("-fx-font-size: 14px; -fx-font-weight: 700; -fx-text-fill: "
                + AppTheme.TEXT_PRIMARY + ";");

        Label subtitle = new Label(
                "Every save creates a new S3 version. Select one to roll the current object back to it.");
        subtitle.setWrapText(true);
        subtitle.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.TEXT_SECONDARY + ";");

        TableView<Row> table = new TableView<>(rows);
        table.setPlaceholder(new Label("No versions found. Is bucket versioning enabled?"));
        VBox.setVgrow(table, Priority.ALWAYS);

        table.getColumns().add(col("When", 180, r -> r.when));
        table.getColumns().add(col("Size", 90, r -> r.size));
        table.getColumns().add(col("ETag", 320, r -> r.etag));
        table.getColumns().add(col("Latest", 70, r -> r.latest));
        table.getColumns().add(col("Version ID", 260, r -> r.versionId));

        Button refreshBtn = new Button("Refresh");
        refreshBtn.setOnAction(e -> reload());

        Button restoreBtn = new Button("Restore Selected");
        restoreBtn.setDisable(true);
        table.getSelectionModel().selectedItemProperty().addListener(
                (o, a, b) -> restoreBtn.setDisable(b == null || b.latest.equals("yes")));
        restoreBtn.setOnAction(e -> {
            Row selected = table.getSelectionModel().getSelectedItem();
            if (selected == null) return;
            confirmAndRestore(selected);
        });

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox btnRow = new HBox(AppTheme.SPACING_SM, refreshBtn, spacer, restoreBtn);
        btnRow.setPadding(new Insets(8, 0, 0, 0));

        statusLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.TEXT_TERTIARY + ";");

        VBox root = new VBox(AppTheme.SPACING_SM, title, subtitle, table, btnRow, statusLabel);
        root.setPadding(new Insets(14));
        root.setPrefSize(1000, 520);
        getDialogPane().setContent(root);

        getDialogPane().getButtonTypes().setAll(ButtonType.CLOSE);

        reload();
    }

    private void reload() {
        statusLabel.setText("Loading…");
        com.agency.mtacontrol.service.ThreadPoolManager.get().ioPool().execute(() -> {
            S3SyncService sync = PersonalFileSyncHook.currentService();
            if (sync == null || !sync.isInitialized()) {
                Platform.runLater(() -> statusLabel.setText("Sync not active — cannot list versions."));
                return;
            }
            List<S3SyncService.VersionEntry> versions = sync.listVersions(filename);
            List<Row> newRows = versions.stream().map(Row::from).toList();
            Platform.runLater(() -> {
                rows.setAll(newRows);
                statusLabel.setText(rows.size() + " versions");
            });
        });
    }

    private void confirmAndRestore(Row selected) {
        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
        confirm.setTitle("Restore version");
        confirm.setHeaderText("Restore " + filename + " to the version from " + selected.when + "?");
        confirm.setContentText(
                "This copies the chosen historical version over the current one. "
                + "The previous current version stays available in history — nothing is lost. "
                + "Active editors on other machines may see a CONFLICT on their next save "
                + "and will need to reload.");
        confirm.initOwner(getOwner());
        var choice = confirm.showAndWait();
        if (choice.isEmpty() || choice.get() != ButtonType.OK) return;

        statusLabel.setText("Restoring…");
        com.agency.mtacontrol.service.ThreadPoolManager.get().ioPool().execute(() -> {
            S3SyncService sync = PersonalFileSyncHook.currentService();
            if (sync == null) {
                Platform.runLater(() -> statusLabel.setText("Sync not active."));
                return;
            }
            S3SyncService.PersonalSyncResult res = sync.restoreVersion(filename, selected.versionId, null);
            Platform.runLater(() -> {
                if (res.isSuccess()) {
                    statusLabel.setText("Restored to version " + selected.versionId
                            + " — new ETag " + res.eTag());
                    // Emit an activity-stream event so the rest of the team knows.
                    try {
                        com.agency.mtacontrol.service.sync.ActivityStreamService.recordEvent(
                                "audit.admin.vault.restore",
                                filename,
                                java.util.Map.of("versionId", selected.versionId,
                                        "versionWhen", selected.when));
                    } catch (Throwable ignored) {}
                    reload();
                } else {
                    statusLabel.setText("Restore failed: " + res.message());
                    Alert err = new Alert(Alert.AlertType.ERROR);
                    err.setTitle("Restore failed");
                    err.setHeaderText("Could not restore " + filename);
                    err.setContentText(res.message());
                    err.initOwner(getOwner());
                    err.showAndWait();
                }
            });
        });
    }

    private static <T> TableColumn<Row, String> col(String title, double width,
                                                      java.util.function.Function<Row, String> extractor) {
        TableColumn<Row, String> c = new TableColumn<>(title);
        c.setPrefWidth(width);
        c.setCellValueFactory(cd -> new SimpleStringProperty(extractor.apply(cd.getValue())));
        return c;
    }

    /** Table row — flattened VersionEntry for display. */
    private record Row(String when, String size, String etag, String latest,
                       String versionId) {
        static Row from(S3SyncService.VersionEntry v) {
            String when = v.lastModified == null ? "?" : DT_FMT.format(v.lastModified);
            String size = v.size == null ? "?" : humanSize(v.size);
            return new Row(when, size, v.eTag == null ? "" : v.eTag,
                    v.isLatest ? "yes" : "",
                    v.versionId == null ? "" : v.versionId);
        }
        static String humanSize(long b) {
            if (b < 1024) return b + " B";
            if (b < 1024 * 1024) return String.format("%.1f KB", b / 1024.0);
            return String.format("%.2f MB", b / (1024.0 * 1024.0));
        }
    }
}
