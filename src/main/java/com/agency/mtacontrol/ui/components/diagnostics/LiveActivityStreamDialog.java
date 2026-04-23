package com.agency.mtacontrol.ui.components.diagnostics;

import com.agency.mtacontrol.service.sync.ActivityStreamReader;
import com.agency.mtacontrol.service.sync.PersonalFileSyncHook;
import com.agency.mtacontrol.ui.components.BaseDialog;
import com.agency.mtacontrol.ui.theme.AppTheme;
import com.fasterxml.jackson.databind.ObjectMapper;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Window;
import javafx.util.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * Admin-facing "watch the team work" window. Polls the activity stream
 * every 5 seconds and renders new events as they arrive.
 *
 * <p>Deliberately simple: no filtering, no export, no grouping — those
 * belong in {@link TeamActivityDashboard}. This dialog answers one
 * question: "what is everyone doing right now?"
 */
public class LiveActivityStreamDialog extends BaseDialog<Void> {

    private static final Logger log = LoggerFactory.getLogger(LiveActivityStreamDialog.class);

    private static final DateTimeFormatter TIME_FMT =
            DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault());

    private static final ObjectMapper JSON_COMPACT = new ObjectMapper();

    private static final int MAX_ROWS = 500;

    private final ObservableList<Row> rows = FXCollections.observableArrayList();
    private final Timeline poller;
    private final Label statusLabel = new Label("Idle");
    private final ToggleButton pauseBtn = new ToggleButton("Pause");

    /** Cursor = last seen S3 key. Empty string on first poll. */
    private volatile String cursor = "";

    public LiveActivityStreamDialog(Window owner) {
        initOwner(owner);
        setTitle("Live Team Activity");
        setResizable(true);

        // ── Table ──
        TableView<Row> table = new TableView<>(rows);
        table.setPlaceholder(new Label(
                "Waiting for activity events…\n"
                        + "Events appear here as teammates act."));

        TableColumn<Row, String> tsCol = col("Time", 90, r -> r.time);
        TableColumn<Row, String> actorCol = col("Actor", 140, r -> r.actor);
        TableColumn<Row, String> machineCol = col("Machine", 130, r -> r.machine);
        TableColumn<Row, String> actionCol = col("Action", 180, r -> r.action);
        TableColumn<Row, String> targetCol = col("Target", 160, r -> r.target);
        TableColumn<Row, String> metaCol = col("Metadata", 300, r -> r.metadata);
        metaCol.setMaxWidth(Double.MAX_VALUE);
        table.getColumns().addAll(tsCol, actorCol, machineCol, actionCol, targetCol, metaCol);
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_ALL_COLUMNS);
        VBox.setVgrow(table, Priority.ALWAYS);

        // ── Top bar ──
        Label title = new Label("Live Team Activity");
        title.setStyle("-fx-font-size: 14px; -fx-font-weight: 700; -fx-text-fill: " + AppTheme.TEXT_PRIMARY + ";");

        Label hint = new Label("Polls every 5 seconds. Max " + MAX_ROWS + " rows in view.");
        hint.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.TEXT_SECONDARY + ";");

        VBox titleBox = new VBox(2, title, hint);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        // Construct the timer first so the pause action can close over a
        // fully-initialized reference.
        poller = new Timeline(new KeyFrame(Duration.seconds(5), e -> pollOnce()));
        poller.setCycleCount(Timeline.INDEFINITE);

        pauseBtn.setOnAction(e -> {
            if (pauseBtn.isSelected()) {
                poller.pause();
                pauseBtn.setText("Resume");
                statusLabel.setText("Paused");
            } else {
                poller.play();
                pauseBtn.setText("Pause");
                statusLabel.setText("Polling…");
            }
        });

        Button clearBtn = new Button("Clear");
        clearBtn.setOnAction(e -> rows.clear());

        HBox topBar = new HBox(AppTheme.SPACING_SM, titleBox, spacer, pauseBtn, clearBtn);
        topBar.setAlignment(Pos.CENTER_LEFT);
        topBar.setPadding(new Insets(0, 0, 8, 0));

        // ── Footer ──
        statusLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.TEXT_TERTIARY + ";");
        Region footerSpacer = new Region();
        HBox.setHgrow(footerSpacer, Priority.ALWAYS);
        Label countLabel = new Label();
        rows.addListener((javafx.collections.ListChangeListener<Row>) c ->
                countLabel.setText(rows.size() + " events"));
        HBox footer = new HBox(AppTheme.SPACING_SM, statusLabel, footerSpacer, countLabel);
        footer.setPadding(new Insets(6, 0, 0, 0));

        VBox root = new VBox(topBar, table, footer);
        root.setPadding(new Insets(12));
        root.setPrefSize(1100, 600);
        getDialogPane().setContent(root);

        getDialogPane().getButtonTypes().setAll(ButtonType.CLOSE);

        // First poll immediately; then let timer take over.
        pollOnce();

        setOnShown(e -> poller.play());
        setOnCloseRequest(e -> poller.stop());
        setOnHidden(e -> poller.stop());

        if (!PersonalFileSyncHook.isEnabled()) {
            statusLabel.setText("Team sync not active — no events available");
        }
    }

    private void pollOnce() {
        com.agency.mtacontrol.service.ThreadPoolManager.get().ioPool().execute(() -> {
            try {
                ActivityStreamReader.PollResult result =
                        ActivityStreamReader.poll(cursor);
                this.cursor = result.cursor();
                if (!result.events().isEmpty()) {
                    List<Row> newRows = result.events().stream()
                            .map(Row::from).toList();
                    Platform.runLater(() -> {
                        rows.addAll(newRows);
                        // Trim to bound
                        while (rows.size() > MAX_ROWS) rows.remove(0);
                        if (!pauseBtn.isSelected()) {
                            statusLabel.setText("Last poll: "
                                    + TIME_FMT.format(java.time.Instant.now())
                                    + " — " + newRows.size() + " new");
                        }
                    });
                } else {
                    Platform.runLater(() -> {
                        if (!pauseBtn.isSelected()) {
                            statusLabel.setText("Last poll: "
                                    + TIME_FMT.format(java.time.Instant.now())
                                    + " — no new events");
                        }
                    });
                }
            } catch (Exception ex) {
                log.debug("Activity poll failed: {}", ex.getMessage());
                Platform.runLater(() -> statusLabel.setText("Poll error: " + ex.getMessage()));
            }
        });
    }

    private static <T> TableColumn<Row, String> col(String title, double width,
                                                      java.util.function.Function<Row, String> extractor) {
        TableColumn<Row, String> c = new TableColumn<>(title);
        c.setPrefWidth(width);
        c.setCellValueFactory(cd -> new SimpleStringProperty(extractor.apply(cd.getValue())));
        return c;
    }

    /** Flattened row for the table — each event becomes one row. */
    private record Row(String time, String actor, String machine, String action,
                       String target, String metadata) {
        static Row from(ActivityStreamReader.Event e) {
            String time = e.timestamp() == null ? "" : TIME_FMT.format(e.timestamp());
            String metadata = "";
            if (e.metadata() != null && !e.metadata().isEmpty()) {
                try {
                    metadata = JSON_COMPACT.writeValueAsString(e.metadata());
                } catch (Exception ignored) {
                    metadata = String.valueOf(e.metadata());
                }
            }
            return new Row(time,
                    e.actor() == null ? "" : e.actor(),
                    e.machineId() == null ? "" : e.machineId(),
                    e.action() == null ? "" : e.action(),
                    e.target() == null ? "" : e.target(),
                    metadata);
        }
    }
}
