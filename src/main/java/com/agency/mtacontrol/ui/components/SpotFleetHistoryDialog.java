package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.service.cloud.AWSClientFactory;
import com.agency.mtacontrol.service.cloud.SpotInstanceService;
import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.application.Platform;
import javafx.beans.property.SimpleStringProperty;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;
import software.amazon.awssdk.services.ec2.model.HistoryRecord;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * Renders the AWS Spot Fleet event history for one fleet — same view as the
 * AWS Console "History" tab. Lets users diagnose "why did my instances die"
 * without leaving the app.
 *
 * <p>Each event row contains a timestamp, event type (e.g.
 * {@code instanceChange}, {@code fleetRequestChange}, {@code error}),
 * the status string, and the raw event-information message AWS returned.
 * The message often contains the exact reason an instance was terminated
 * or a fleet was cancelled.
 */
public class SpotFleetHistoryDialog extends Dialog<Void> {

    private final AWSClientFactory clientFactory;
    private final String fleetRequestId;
    private TableView<Row> table;
    private Label status;
    /** Holds the current in-flight load so a rapid Refresh can cancel the
     *  previous Task. Without this, double-clicking Refresh would leak two
     *  concurrent EC2 clients + threads and the UI would race on whichever
     *  finished last. */
    private Task<List<HistoryRecord>> currentTask;

    public SpotFleetHistoryDialog(AWSClientFactory clientFactory, String fleetRequestId,
                                   javafx.stage.Window owner) {
        this.clientFactory = clientFactory;
        this.fleetRequestId = fleetRequestId;
        setTitle("Fleet history — " + fleetRequestId);
        if (owner != null) initOwner(owner);
        initModality(javafx.stage.Modality.NONE);
        initStyle(javafx.stage.StageStyle.DECORATED);
        setResizable(true);

        DialogPane pane = getDialogPane();
        pane.setPrefWidth(900);
        pane.setPrefHeight(560);
        pane.getStyleClass().add("bg-surface");
        pane.getButtonTypes().add(ButtonType.CLOSE);

        pane.setContent(buildContent());
        setResultConverter(b -> null);

        refresh();
    }

    private VBox buildContent() {
        VBox root = new VBox(10);
        root.setPadding(new Insets(14));

        // Header
        FontIcon icon = new FontIcon(FontAwesomeSolid.HISTORY);
        icon.setIconSize(16);
        icon.setIconColor(javafx.scene.paint.Color.web(AppTheme.PRIMARY));

        Label title = new Label("Spot Fleet history");
        title.setStyle("-fx-font-size: 15px; -fx-font-weight: 700;");

        Label idLabel = new Label(fleetRequestId);
        idLabel.setStyle("-fx-font-family: monospace; -fx-font-size: 12px; -fx-text-fill: " + AppTheme.textSecondary() + ";");

        Button refreshBtn = new Button("Refresh");
        FontIcon refreshIcon = new FontIcon(FontAwesomeSolid.SYNC);
        refreshIcon.setIconSize(13);
        refreshBtn.setGraphic(refreshIcon);
        refreshBtn.getStyleClass().addAll("button", "button-ghost");
        refreshBtn.setOnAction(e -> refresh());

        javafx.scene.layout.Region spacer = new javafx.scene.layout.Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        HBox header = new HBox(10, icon, title, idLabel, spacer, refreshBtn);
        header.setAlignment(Pos.CENTER_LEFT);

        Label hint = new Label("Showing events from the last 24 hours, newest first. Look for "
                + "instanceChange / terminated rows + their messages to find why instances died.");
        hint.setWrapText(true);
        hint.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.textSecondary() + ";");

        // Table
        table = new TableView<>();
        table.setPlaceholder(new Label("Loading…"));
        VBox.setVgrow(table, Priority.ALWAYS);

        TableColumn<Row, String> tsCol = new TableColumn<>("Timestamp");
        tsCol.setCellValueFactory(p -> new SimpleStringProperty(p.getValue().timestamp));
        tsCol.setPrefWidth(150);

        TableColumn<Row, String> typeCol = new TableColumn<>("Event type");
        typeCol.setCellValueFactory(p -> new SimpleStringProperty(p.getValue().eventType));
        typeCol.setPrefWidth(160);

        TableColumn<Row, String> statusCol = new TableColumn<>("Status");
        statusCol.setCellValueFactory(p -> new SimpleStringProperty(p.getValue().status));
        statusCol.setPrefWidth(140);

        TableColumn<Row, String> descCol = new TableColumn<>("Description");
        descCol.setCellValueFactory(p -> new SimpleStringProperty(p.getValue().description));
        descCol.setPrefWidth(330);
        descCol.setCellFactory(c -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) { setText(null); setTooltip(null); return; }
                setText(item);
                Tooltip t = new Tooltip(item);
                t.setMaxWidth(700);
                t.setWrapText(true);
                setTooltip(t);
            }
        });

        TableColumn<Row, String> instCol = new TableColumn<>("Instance ID");
        instCol.setCellValueFactory(p -> new SimpleStringProperty(p.getValue().instanceId));
        instCol.setPrefWidth(160);

        table.getColumns().addAll(tsCol, typeCol, statusCol, descCol, instCol);

        status = new Label();
        status.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.textSecondary() + ";");

        root.getChildren().addAll(header, hint, table, status);
        return root;
    }

    private void refresh() {
        // Cancel any in-flight load so a rapid Refresh doesn't leak threads
        // or race two completions against the same TableView.
        if (currentTask != null && currentTask.isRunning()) {
            currentTask.cancel(true);
        }
        table.setPlaceholder(new Label("Loading…"));
        status.setText("");
        Task<List<HistoryRecord>> task = new Task<>() {
            @Override protected List<HistoryRecord> call() {
                try (var ec2 = clientFactory.createEc2Client()) {
                    SpotInstanceService svc = new SpotInstanceService(ec2);
                    return svc.describeSpotFleetRequestHistory(fleetRequestId, null);
                }
            }
        };
        currentTask = task;
        task.setOnSucceeded(e -> Platform.runLater(() -> {
            if (task != currentTask) return; // superseded by a newer refresh
            List<HistoryRecord> records = task.getValue();
            // Newest-first sort.
            records.sort((a, b) -> b.timestamp().compareTo(a.timestamp()));
            javafx.collections.ObservableList<Row> rows = javafx.collections.FXCollections.observableArrayList();
            DateTimeFormatter fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
            for (HistoryRecord r : records) {
                Row row = new Row();
                row.timestamp = r.timestamp() == null ? "—"
                        : fmt.format(r.timestamp().atZone(ZoneId.systemDefault()));
                row.eventType = r.eventTypeAsString();
                if (r.eventInformation() != null) {
                    row.status = r.eventInformation().eventSubType() != null
                            ? r.eventInformation().eventSubType() : "";
                    row.description = r.eventInformation().eventDescription() != null
                            ? r.eventInformation().eventDescription() : "";
                    row.instanceId = r.eventInformation().instanceId() != null
                            ? r.eventInformation().instanceId() : "";
                } else {
                    row.status = "";
                    row.description = "";
                    row.instanceId = "";
                }
                rows.add(row);
            }
            table.setItems(rows);
            table.setPlaceholder(new Label("No events in the last 24 hours."));
            status.setText(records.size() + " event(s)");
        }));
        task.setOnFailed(e -> Platform.runLater(() -> {
            if (task != currentTask) return; // superseded
            table.setPlaceholder(new Label("Failed to load: "
                    + (task.getException() != null ? task.getException().getMessage() : "unknown")));
        }));
        Thread t = new Thread(task, "spot-history-load");
        t.setDaemon(true);
        t.start();
    }

    private static final class Row {
        String timestamp;
        String eventType;
        String status;
        String description;
        String instanceId;
    }
}
