package com.agency.mtacontrol.ui.components.diagnostics;

import com.agency.mtacontrol.security.UserSession;
import com.agency.mtacontrol.service.sync.UserBreakGlassAuditFeed;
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

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * User-facing view of every admin break-glass access that targeted
 * this user. Complements the login toast from Item 5: the toast
 * nudges "something happened, look," this dialog shows the full list.
 *
 * <p>Every user can open this without any admin permission — it's
 * their own data, they deserve to see it. The feed is pulled from the
 * activity stream by {@link UserBreakGlassAuditFeed}, which itself
 * checks that the current session's user matches the event target.
 *
 * <p>The dialog is read-only by design. If a user disputes an access,
 * the resolution happens out-of-band (team chat, HR, whatever the
 * org does for access disputes) — we're the authoritative record,
 * not the dispute venue.
 */
public class MyAccessHistoryDialog extends BaseDialog<Void> {

    private static final DateTimeFormatter DT_FMT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault());

    private final ObservableList<Row> rows = FXCollections.observableArrayList();
    private final Label statusLabel = new Label();

    public MyAccessHistoryDialog(Window owner) {
        initOwner(owner);
        setTitle("Admin Access History");
        setResizable(true);

        String me = UserSession.getInstance().getUsername();
        Label title = new Label("Admin Access History");
        title.setStyle("-fx-font-size: 14px; -fx-font-weight: 700; -fx-text-fill: "
                + AppTheme.TEXT_PRIMARY + ";");

        Label subtitle = new Label(
                "Every time an admin opened your personal files via the "
                        + "break-glass lane, a record was written to the team activity "
                        + "stream. This is the filtered view for '" + (me == null ? "?" : me) + "' — "
                        + "48 hours of history.");
        subtitle.setWrapText(true);
        subtitle.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.TEXT_SECONDARY + ";");

        TableView<Row> table = new TableView<>(rows);
        table.setPlaceholder(new Label(
                "No admin break-glass accesses on record for the last 48 hours."));
        VBox.setVgrow(table, Priority.ALWAYS);

        table.getColumns().add(col("When", 180, r -> r.when));
        table.getColumns().add(col("Ago", 90, r -> r.ago));
        table.getColumns().add(col("Admin", 140, r -> r.admin));
        table.getColumns().add(col("Machine", 140, r -> r.machine));
        TableColumn<Row, String> reasonCol = col("Reason", 420, r -> r.reason);
        reasonCol.setMaxWidth(Double.MAX_VALUE);
        table.getColumns().add(reasonCol);

        Button refreshBtn = new Button("Refresh");
        refreshBtn.setOnAction(e -> reload());

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox btnRow = new HBox(AppTheme.SPACING_SM, refreshBtn, spacer);
        btnRow.setPadding(new Insets(8, 0, 0, 0));

        statusLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.TEXT_TERTIARY + ";");

        VBox root = new VBox(AppTheme.SPACING_SM, title, subtitle, table, btnRow, statusLabel);
        root.setPadding(new Insets(14));
        root.setPrefSize(1000, 500);
        getDialogPane().setContent(root);

        getDialogPane().getButtonTypes().setAll(ButtonType.CLOSE);

        reload();
    }

    private void reload() {
        statusLabel.setText("Loading…");
        com.agency.mtacontrol.service.ThreadPoolManager.get().ioPool().execute(() -> {
            List<UserBreakGlassAuditFeed.BreakGlassEntry> entries =
                    UserBreakGlassAuditFeed.forCurrentUser();
            List<Row> newRows = entries.stream().map(Row::from).toList();
            Platform.runLater(() -> {
                rows.setAll(newRows);
                if (newRows.isEmpty()) {
                    statusLabel.setText("No break-glass accesses in the last 48 hours.");
                } else {
                    statusLabel.setText(newRows.size() + " access"
                            + (newRows.size() == 1 ? "" : "es") + " shown.");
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

    /** Flattened BreakGlassEntry for the table. */
    private record Row(String when, String ago, String admin, String machine, String reason) {
        static Row from(UserBreakGlassAuditFeed.BreakGlassEntry e) {
            String when = e.timestamp == null ? "?" : DT_FMT.format(e.timestamp);
            String ago = e.timestamp == null ? "?" : humanAgo(Duration.between(e.timestamp, Instant.now()));
            return new Row(when, ago,
                    e.admin == null || e.admin.isBlank() ? "(unknown)" : e.admin,
                    e.machineId == null || e.machineId.isBlank() ? "?" : e.machineId,
                    e.reason == null || e.reason.isBlank() ? "(no reason given)" : e.reason);
        }
        static String humanAgo(Duration d) {
            long h = d.toHours();
            if (h >= 24) return (h / 24) + "d " + (h % 24) + "h ago";
            if (h > 0) return h + "h " + (d.toMinutes() % 60) + "m ago";
            long m = d.toMinutes();
            if (m > 0) return m + "m ago";
            return Math.max(0, d.getSeconds()) + "s ago";
        }
    }
}
