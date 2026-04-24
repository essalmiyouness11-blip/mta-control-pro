package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.service.db.OperationRepository.OperationRecord;
import com.agency.mtacontrol.service.job.BackgroundJobManager;
import com.agency.mtacontrol.ui.ThemeManager;
import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Window;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * Recovery dialog shown on login if {@link BackgroundJobManager} finds any
 * persisted jobs that were still in {@code RUNNING} state at startup — i.e.,
 * they were interrupted by a crash / force-quit / OS kill.
 *
 * <p>The dialog does NOT auto-resume anything, because resume-across-restart
 * is unsafe in the general case (external systems may have drifted since
 * the crash). Instead, for each interrupted job it offers the user:
 * <ul>
 *   <li><b>Logs</b> — open a drill-down showing the last entries from the
 *       {@code operation_logs} table so the admin can see what the op was
 *       doing just before the crash</li>
 *   <li><b>Discard</b> — mark as INTERRUPTED in history, emit an
 *       {@code OPERATION_CANCEL} audit entry + activity-stream event so
 *       the team feed reflects the cleanup</li>
 * </ul>
 *
 * <p>Bulk Discard all is still available for "just clean up this whole list".
 */
public class InterruptedJobsDialog extends Dialog<Void> {

    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("MMM d HH:mm:ss");

    public InterruptedJobsDialog(Window owner, List<OperationRecord> interrupted) {
        setTitle("Interrupted operations");
        initOwner(owner);
        initModality(javafx.stage.Modality.APPLICATION_MODAL);

        VBox root = new VBox(AppTheme.SPACING_MD);
        root.setPadding(new Insets(AppTheme.SPACING_LG));
        root.setMinWidth(980);
        root.setMinHeight(480);

        // Header
        FontIcon headerIcon = new FontIcon(FontAwesomeSolid.EXCLAMATION_TRIANGLE);
        headerIcon.setIconSize(AppTheme.ICON_LG);
        headerIcon.setIconColor(AppTheme.color(AppTheme.WARNING));
        Label title = new Label("We found interrupted operations");
        title.getStyleClass().add("label-subtitle");
        HBox titleRow = new HBox(AppTheme.SPACING_SM, headerIcon, title);
        titleRow.setAlignment(Pos.CENTER_LEFT);

        Label subtitle = new Label(
                "These operations were running when the app stopped unexpectedly. "
                + "For safety we do NOT auto-resume — review each one and decide "
                + "whether to retry or discard. External state (AWS, DNS, servers) "
                + "may have drifted since the crash. Click \"Logs\" to see what the "
                + "operation was doing right before the interruption.");
        subtitle.setWrapText(true);
        subtitle.getStyleClass().add("label-helper");

        VBox headerBox = new VBox(AppTheme.SPACING_XS, titleRow, subtitle);

        // Table
        TableView<OperationRecord> table = new TableView<>(FXCollections.observableArrayList(interrupted));
        table.setFixedCellSize(AppTheme.HEIGHT_TABLE_ROW);
        VBox.setVgrow(table, Priority.ALWAYS);

        TableColumn<OperationRecord, String> nameCol = new TableColumn<>("Operation");
        nameCol.setCellValueFactory(cd -> new javafx.beans.property.SimpleStringProperty(
                cd.getValue().name != null ? cd.getValue().name : "(unnamed)"));
        nameCol.setPrefWidth(200);

        TableColumn<OperationRecord, String> typeCol = new TableColumn<>("Type");
        typeCol.setCellValueFactory(cd -> new javafx.beans.property.SimpleStringProperty(
                cd.getValue().type != null ? cd.getValue().type : ""));
        typeCol.setPrefWidth(100);

        TableColumn<OperationRecord, String> userCol = new TableColumn<>("User");
        userCol.setCellValueFactory(cd -> new javafx.beans.property.SimpleStringProperty(
                cd.getValue().username != null && !cd.getValue().username.isEmpty()
                        ? cd.getValue().username : "—"));
        userCol.setPrefWidth(120);

        TableColumn<OperationRecord, String> startedCol = new TableColumn<>("Started");
        startedCol.setCellValueFactory(cd -> new javafx.beans.property.SimpleStringProperty(
                cd.getValue().startTime != null ? cd.getValue().startTime.format(TIME_FMT) : ""));
        startedCol.setPrefWidth(130);

        TableColumn<OperationRecord, String> runtimeCol = new TableColumn<>("Running for");
        runtimeCol.setCellValueFactory(cd -> new javafx.beans.property.SimpleStringProperty(
                formatRuntime(cd.getValue().startTime)));
        runtimeCol.setPrefWidth(100);

        TableColumn<OperationRecord, String> progressCol = new TableColumn<>("Progress");
        progressCol.setCellValueFactory(cd -> new javafx.beans.property.SimpleStringProperty(
                cd.getValue().itemCount > 0
                        ? cd.getValue().successCount + "/" + cd.getValue().itemCount
                        : "—"));
        progressCol.setPrefWidth(80);

        TableColumn<OperationRecord, String> messageCol = new TableColumn<>("Last activity");
        messageCol.setCellValueFactory(cd -> new javafx.beans.property.SimpleStringProperty(
                cd.getValue().message != null && !cd.getValue().message.isEmpty()
                        ? cd.getValue().message : "—"));
        messageCol.setPrefWidth(220);
        messageCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) { setText(null); setTooltip(null); return; }
                setText(item);
                if (!"—".equals(item)) setTooltip(new Tooltip(item));
            }
        });

        TableColumn<OperationRecord, OperationRecord> actionsCol = new TableColumn<>("");
        actionsCol.setCellValueFactory(cd -> new javafx.beans.property.SimpleObjectProperty<>(cd.getValue()));
        actionsCol.setPrefWidth(170);
        actionsCol.setCellFactory(col -> new TableCell<>() {
            private final Button logsBtn = new Button("Logs");
            private final Button discardBtn = new Button("Discard");
            private final HBox box = new HBox(4, logsBtn, discardBtn);

            {
                logsBtn.getStyleClass().addAll("button", "button-ghost");
                FontIcon logsIcon = new FontIcon(FontAwesomeSolid.FILE_ALT);
                logsIcon.setIconSize(11);
                logsBtn.setGraphic(logsIcon);
                logsBtn.setOnAction(ev -> {
                    OperationRecord rec = getItem();
                    if (rec == null) return;
                    showLastLogs(rec);
                });

                discardBtn.getStyleClass().addAll("button", "button-ghost");
                FontIcon di = new FontIcon(FontAwesomeSolid.TRASH);
                di.setIconSize(11);
                discardBtn.setGraphic(di);
                discardBtn.setOnAction(ev -> {
                    OperationRecord rec = getItem();
                    if (rec == null) return;
                    BackgroundJobManager.getInstance().markInterrupted(rec.id);
                    emitDiscardAudit(rec);
                    table.getItems().remove(rec);
                    if (table.getItems().isEmpty()) {
                        setResult(null);
                        close();
                    }
                });
            }

            @Override
            protected void updateItem(OperationRecord item, boolean empty) {
                super.updateItem(item, empty);
                setGraphic(empty || item == null ? null : box);
            }
        });

        table.getColumns().add(nameCol);
        table.getColumns().add(typeCol);
        table.getColumns().add(userCol);
        table.getColumns().add(startedCol);
        table.getColumns().add(runtimeCol);
        table.getColumns().add(progressCol);
        table.getColumns().add(messageCol);
        table.getColumns().add(actionsCol);

        // Footer buttons — "Discard all" marks every listed job as INTERRUPTED.
        Button discardAllBtn = new Button("Discard all");
        FontIcon da = new FontIcon(FontAwesomeSolid.TRASH);
        da.setIconSize(11);
        discardAllBtn.setGraphic(da);
        discardAllBtn.getStyleClass().addAll("button", "button-danger");
        discardAllBtn.setOnAction(e -> {
            for (OperationRecord rec : new ArrayList<>(table.getItems())) {
                BackgroundJobManager.getInstance().markInterrupted(rec.id);
                emitDiscardAudit(rec);
            }
            table.getItems().clear();
            setResult(null);
            close();
        });

        Region footerSpacer = new Region();
        HBox.setHgrow(footerSpacer, Priority.ALWAYS);
        Label footerNote = new Label(interrupted.size() + " interrupted operation(s)");
        footerNote.getStyleClass().add("label-helper");

        HBox footer = new HBox(AppTheme.SPACING_SM, footerNote, footerSpacer, discardAllBtn);
        footer.setAlignment(Pos.CENTER_LEFT);

        root.getChildren().addAll(headerBox, table, footer);

        getDialogPane().setContent(root);
        getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
        getDialogPane().getStyleClass().add("bg-surface");

        try {
            Scene scene = getDialogPane().getScene();
            if (scene != null) ThemeManager.getInstance().applyThemeToScene(scene);
        } catch (Exception ignored) {}
    }

    /**
     * Emit an {@code OPERATION_CANCEL} audit entry + activity-stream event
     * so the team activity feed reflects the discard. Previously, crashed
     * operations were silently marked INTERRUPTED with no trace — admins
     * couldn't see that a cleanup happened.
     */
    private static void emitDiscardAudit(OperationRecord rec) {
        String detail = (rec.name == null ? "(unnamed)" : rec.name)
                + (rec.type == null ? "" : " [" + rec.type + "]")
                + " — discarded after crash recovery";
        try {
            com.agency.mtacontrol.security.UserSession.getInstance().audit(
                    com.agency.mtacontrol.security.UserSession.AuditAction.OPERATION_CANCEL,
                    detail);
        } catch (Throwable ignored) {}
        try {
            com.agency.mtacontrol.service.sync.ActivityStreamService.recordEvent(
                    "operation.discarded.after.crash",
                    rec.name == null ? "unnamed" : rec.name,
                    java.util.Map.of(
                            "id", rec.id == null ? "" : rec.id,
                            "type", rec.type == null ? "UNKNOWN" : rec.type,
                            "runtime_seconds", rec.startTime == null ? -1 :
                                    Duration.between(rec.startTime, LocalDateTime.now()).toSeconds()));
        } catch (Throwable ignored) {}
    }

    /**
     * Pull the last N log lines + errors from H2 for this operation and show
     * them in a read-only dialog. Gives the admin context on what the op was
     * doing right before the interruption so they can judge whether it's
     * safe to retry from scratch.
     */
    private void showLastLogs(OperationRecord rec) {
        // Reload from H2 to pick up logs + errors (the passed-in rec from
        // findByStatus() doesn't load them — that's a per-row join).
        OperationRecord full = null;
        try {
            var db = com.agency.mtacontrol.service.db.DatabaseService.getInstance();
            if (db != null && db.isInitialized()) {
                full = db.operations().findById(rec.id);
            }
        } catch (Exception ignored) {}
        if (full == null) full = rec;

        StringBuilder sb = new StringBuilder();
        sb.append("Operation: ").append(rec.name != null ? rec.name : "(unnamed)").append('\n');
        sb.append("ID: ").append(rec.id).append('\n');
        sb.append("Type: ").append(rec.type != null ? rec.type : "").append('\n');
        sb.append("User: ").append(rec.username != null ? rec.username : "—").append('\n');
        sb.append("Started: ").append(rec.startTime != null ? rec.startTime.format(TIME_FMT) : "").append('\n');
        sb.append("Progress: ").append(rec.itemCount > 0
                ? (rec.successCount + "/" + rec.itemCount + " ok, " + rec.errorCount + " errors")
                : "— (never recorded total)").append('\n');
        sb.append("Last message: ").append(rec.message != null ? rec.message : "—").append('\n');
        sb.append('\n');

        if (full.errors != null && !full.errors.isEmpty()) {
            sb.append("=== Errors (").append(full.errors.size()).append(") ===\n");
            int shown = 0;
            for (String err : full.errors) {
                sb.append("  ").append(err).append('\n');
                if (++shown >= 50) { sb.append("  … ").append(full.errors.size() - 50).append(" more\n"); break; }
            }
            sb.append('\n');
        }

        if (full.logs != null && !full.logs.isEmpty()) {
            sb.append("=== Last log lines (up to 50) ===\n");
            int start = Math.max(0, full.logs.size() - 50);
            for (int i = start; i < full.logs.size(); i++) {
                sb.append("  ").append(full.logs.get(i)).append('\n');
            }
        } else if (full.errors == null || full.errors.isEmpty()) {
            sb.append("(No logs or errors recorded for this operation. "
                    + "The heartbeat only persists counters + last message; "
                    + "detailed logs are only captured on terminal events.)\n");
        }

        TextArea area = new TextArea(sb.toString());
        area.setEditable(false);
        area.setWrapText(false);
        area.setPrefRowCount(25);
        area.setPrefColumnCount(90);
        area.setStyle("-fx-font-family: 'JetBrains Mono', 'monospace'; -fx-font-size: 11px;");

        Dialog<Void> details = new Dialog<>();
        details.setTitle("Crash context — " + (rec.name != null ? rec.name : rec.id));
        details.initOwner(getDialogPane().getScene().getWindow());
        details.initModality(javafx.stage.Modality.APPLICATION_MODAL);
        VBox wrap = new VBox(area);
        wrap.setPadding(new Insets(AppTheme.SPACING_MD));
        details.getDialogPane().setContent(wrap);
        details.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
        try {
            Scene scene = details.getDialogPane().getScene();
            if (scene != null) ThemeManager.getInstance().applyThemeToScene(scene);
        } catch (Exception ignored) {}
        details.showAndWait();
    }

    private static String formatRuntime(LocalDateTime startTime) {
        if (startTime == null) return "—";
        Duration d = Duration.between(startTime, LocalDateTime.now());
        long mins = d.toMinutes();
        if (mins < 1) return d.toSeconds() + "s";
        if (mins < 60) return mins + "m " + (d.toSeconds() % 60) + "s";
        return (mins / 60) + "h " + (mins % 60) + "m";
    }
}
