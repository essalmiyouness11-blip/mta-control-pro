package com.agency.mtacontrol.ui.components.diagnostics;

import com.agency.mtacontrol.service.OperationAuditLog;
import com.agency.mtacontrol.service.OperationAuditLog.AuditEntry;
import com.agency.mtacontrol.ui.theme.AppTheme;
import com.agency.mtacontrol.ui.theme.StyleUtils;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.stage.Modality;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;

/**
 * "Who touched this?" drill-down dialog. Queries {@link OperationAuditLog}
 * for every audit entry whose targetIps or targetServers contain the given
 * resource and shows a sortable timeline of who did what and when.
 */
public class ResourceActivityDialog extends Dialog<Void> {

    private static final DateTimeFormatter TIME_FMT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final String resource;
    private final int daysBack;

    public ResourceActivityDialog(String resource) {
        this(resource, 90);
    }

    public ResourceActivityDialog(String resource, int daysBack) {
        this.resource = resource;
        this.daysBack = daysBack;

        initModality(Modality.APPLICATION_MODAL);
        setTitle("Activity for " + resource);
        setResizable(true);

        getDialogPane().setContent(buildContent());
        getDialogPane().setPrefWidth(880);
        getDialogPane().setPrefHeight(560);
        getDialogPane().setMinHeight(360);
        getDialogPane().getStyleClass().add("bg-surface");
        try {
            String awsCss = ResourceActivityDialog.class.getResource("/css/aws-theme.css") != null
                    ? ResourceActivityDialog.class.getResource("/css/aws-theme.css").toExternalForm() : null;
            String darkCss = ResourceActivityDialog.class.getResource("/css/dark-theme.css") != null
                    ? ResourceActivityDialog.class.getResource("/css/dark-theme.css").toExternalForm() : null;
            if (awsCss != null) getDialogPane().getStylesheets().add(awsCss);
            if (darkCss != null) getDialogPane().getStylesheets().add(darkCss);
        } catch (Exception ignored) {}

        ButtonType close = new ButtonType("Close", ButtonBar.ButtonData.CANCEL_CLOSE);
        getDialogPane().getButtonTypes().add(close);
    }

    private VBox buildContent() {
        VBox root = new VBox(AppTheme.SPACING_LG);
        root.setPadding(new Insets(AppTheme.SPACING_XL));

        root.getChildren().addAll(buildHeader(), buildTable());
        return root;
    }

    private HBox buildHeader() {
        HBox header = new HBox(AppTheme.SPACING_MD);
        header.setAlignment(Pos.CENTER_LEFT);

        FontIcon icon = new FontIcon(FontAwesomeSolid.HISTORY);
        icon.setIconSize(22);
        icon.setIconColor(Color.web(AppTheme.PRIMARY));

        VBox textBox = new VBox(2);
        Label title = new Label("Resource activity");
        title.getStyleClass().add("label-title");
        Label subtitle = new Label("Operations that touched " + resource + " in the last " + daysBack + " days");
        subtitle.getStyleClass().add("label-caption");
        textBox.getChildren().addAll(title, subtitle);

        header.getChildren().addAll(icon, textBox);
        return header;
    }

    private VBox buildTable() {
        VBox section = StyleUtils.createSectionBox("Audit timeline", FontAwesomeSolid.STREAM);

        List<AuditEntry> entries = List.of();
        try {
            entries = OperationAuditLog.getInstance().getEntriesForResource(resource, daysBack);
            entries = com.agency.mtacontrol.security.AuditVisibility.scopeOps(entries);
        } catch (Exception ignored) {}

        ObservableList<AuditEntry> data = FXCollections.observableArrayList(entries);
        TableView<AuditEntry> table = new TableView<>(data);
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_SUBSEQUENT_COLUMNS);
        table.setPlaceholder(new Label("No activity recorded for this resource yet."));

        TableColumn<AuditEntry, LocalDateTime> timeCol = new TableColumn<>("When");
        timeCol.setCellValueFactory(c -> new SimpleObjectProperty<>(c.getValue().getTimestamp()));
        timeCol.setCellFactory(col -> new TableCell<>() {
            @Override protected void updateItem(LocalDateTime ts, boolean empty) {
                super.updateItem(ts, empty);
                if (empty || ts == null) { setText(null); setTooltip(null); return; }
                setText(relative(ts));
                setTooltip(new Tooltip(ts.format(TIME_FMT)));
            }
        });
        timeCol.setComparator(Comparator.nullsLast(Comparator.naturalOrder()));
        timeCol.setPrefWidth(110);

        TableColumn<AuditEntry, String> userCol = new TableColumn<>("User");
        userCol.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().getUsername() != null ? c.getValue().getUsername() : "—"));
        userCol.setPrefWidth(140);

        TableColumn<AuditEntry, String> opCol = new TableColumn<>("Operation");
        opCol.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().getOperationType() != null ? c.getValue().getOperationType() : "—"));
        opCol.setPrefWidth(170);

        TableColumn<AuditEntry, String> statusCol = new TableColumn<>("Status");
        statusCol.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().getStatus() != null ? c.getValue().getStatus() : "—"));
        statusCol.setPrefWidth(90);
        statusCol.setCellFactory(col -> new TableCell<>() {
            @Override protected void updateItem(String v, boolean empty) {
                super.updateItem(v, empty);
                if (empty || v == null) { setText(null); setStyle(""); return; }
                setText(v);
                String color = switch (v) {
                    case "SUCCESS" -> AppTheme.SUCCESS_DARK;
                    case "PARTIAL" -> AppTheme.WARNING;
                    case "FAILURE" -> AppTheme.DANGER;
                    case "CANCELLED" -> AppTheme.NEUTRAL_DARK;
                    default -> AppTheme.TEXT_SECONDARY;
                };
                setStyle("-fx-text-fill: " + color + "; -fx-font-weight: 700;");
            }
        });

        TableColumn<AuditEntry, String> durationCol = new TableColumn<>("Duration");
        durationCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getDurationFormatted()));
        durationCol.setPrefWidth(80);

        TableColumn<AuditEntry, String> resultCol = new TableColumn<>("Result");
        resultCol.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().getResult() != null ? c.getValue().getResult() : ""));
        resultCol.setPrefWidth(280);
        resultCol.setCellFactory(col -> new TableCell<>() {
            @Override protected void updateItem(String v, boolean empty) {
                super.updateItem(v, empty);
                if (empty || v == null) { setText(null); setTooltip(null); return; }
                setText(v);
                setTooltip(new Tooltip(v));
            }
        });

        table.getColumns().addAll(timeCol, userCol, opCol, statusCol, durationCol, resultCol);
        table.getSortOrder().add(timeCol);
        timeCol.setSortType(TableColumn.SortType.DESCENDING);

        Label summary = new Label(entries.size() + " entr" + (entries.size() == 1 ? "y" : "ies"));
        summary.getStyleClass().add("label-caption");

        VBox.setVgrow(table, Priority.ALWAYS);
        section.getChildren().addAll(table, summary);
        return section;
    }

    private static String relative(LocalDateTime ldt) {
        if (ldt == null) return "";
        Instant ts = ldt.atZone(ZoneId.systemDefault()).toInstant();
        Duration d = Duration.between(ts, Instant.now());
        long sec = d.getSeconds();
        if (sec < 60) return sec + "s ago";
        if (sec < 3600) return (sec / 60) + "m ago";
        if (sec < 86400) return (sec / 3600) + "h ago";
        if (sec < 86400L * 30) return (sec / 86400) + "d ago";
        return ldt.format(TIME_FMT);
    }
}
