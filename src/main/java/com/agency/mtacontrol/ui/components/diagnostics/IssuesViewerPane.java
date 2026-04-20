package com.agency.mtacontrol.ui.components.diagnostics;

import com.agency.mtacontrol.service.diagnostics.IssueRecord;
import com.agency.mtacontrol.service.diagnostics.IssueTracker;
import com.agency.mtacontrol.ui.components.ToastNotification;
import com.agency.mtacontrol.ui.theme.AppTheme;
import com.agency.mtacontrol.ui.theme.StyleUtils;
import javafx.beans.binding.Bindings;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.collections.transformation.SortedList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/**
 * In-app diagnostics panel — shows captured warnings, errors, and uncaught
 * exceptions in a sortable, filterable table with an expandable detail pane
 * for stack traces. Embedded in the Activity Center as the "Issues" tab.
 *
 * <p>Reads from {@link IssueTracker}'s observable list — updates are live.
 */
public class IssuesViewerPane extends VBox {

    private static final DateTimeFormatter TIME_FMT =
            DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault());

    private final FilteredList<IssueRecord> filtered;
    private final TextArea detailArea;

    public IssuesViewerPane() {
        super(AppTheme.SPACING_SM);
        setPadding(new Insets(8));
        setStyle("-fx-background-color: " + AppTheme.SURFACE + ";");

        IssueTracker tracker = IssueTracker.get();
        ObservableList<IssueRecord> source = tracker.issues();

        // ── Filter state — default to ERROR+FATAL only (most operators want signal, not noise) ──
        SimpleStringProperty searchText = new SimpleStringProperty("");
        SimpleStringProperty severityFilter = new SimpleStringProperty("Errors only");
        boolean[] hideAcknowledged = { false };

        filtered = new FilteredList<>(source, r -> true);
        Runnable refilter = () -> filtered.setPredicate(r -> {
            if (hideAcknowledged[0] && r.isAcknowledged()) return false;
            String sev = severityFilter.get();
            if (sev != null && !"All".equals(sev)) {
                if ("Errors only".equals(sev)) {
                    if (r.getSeverity() == IssueRecord.Severity.WARNING) return false;
                } else if (!r.getSeverity().name().equalsIgnoreCase(sev)) {
                    return false;
                }
            }
            String q = searchText.get();
            if (q != null && !q.isBlank()) {
                String needle = q.toLowerCase();
                if (!(r.getMessage().toLowerCase().contains(needle)
                        || r.getSource().toLowerCase().contains(needle)
                        || (r.getExceptionType() != null && r.getExceptionType().toLowerCase().contains(needle))))
                    return false;
            }
            return true;
        });
        searchText.addListener((o, a, b) -> refilter.run());
        severityFilter.addListener((o, a, b) -> refilter.run());
        // Apply the initial "Errors only" filter
        refilter.run();

        // ── Toolbar ──
        getChildren().add(buildToolbar(searchText, severityFilter, hideAcknowledged, refilter, tracker));

        // ── Split: table on top, details on bottom ──
        SplitPane split = new SplitPane();
        split.setOrientation(javafx.geometry.Orientation.VERTICAL);
        VBox.setVgrow(split, Priority.ALWAYS);

        TableView<IssueRecord> table = buildTable();
        SortedList<IssueRecord> sorted = new SortedList<>(filtered);
        sorted.comparatorProperty().bind(table.comparatorProperty());
        table.setItems(sorted);

        detailArea = new TextArea();
        detailArea.setEditable(false);
        detailArea.setWrapText(false);
        detailArea.setStyle("-fx-font-family: monospace; -fx-font-size: 11px;");
        detailArea.setPromptText("Select an issue to view details and stack trace");

        table.getSelectionModel().selectedItemProperty().addListener((obs, o, n) -> {
            if (n == null) {
                detailArea.clear();
                return;
            }
            StringBuilder sb = new StringBuilder()
                    .append("Time:        ").append(n.getTimestamp()).append('\n')
                    .append("Severity:    ").append(n.getSeverity()).append('\n')
                    .append("Source:      ").append(n.getSource()).append('\n')
                    .append("Thread:      ").append(n.getThreadName()).append('\n')
                    .append("User:        ").append(n.getUsername() != null ? n.getUsername() : "—").append('\n')
                    .append("Message:     ").append(n.getMessage()).append('\n');
            if (n.getExceptionType() != null) {
                sb.append("Exception:   ").append(n.getExceptionType()).append('\n');
            }
            if (n.getContext() != null && !n.getContext().isBlank()) {
                sb.append("Context:     ").append(n.getContext()).append('\n');
            }
            if (n.getStackTrace() != null && !n.getStackTrace().isBlank()) {
                sb.append("\nStack trace:\n").append(n.getStackTrace());
            }
            detailArea.setText(sb.toString());
            // Auto-acknowledge when viewed
            if (!n.isAcknowledged()) tracker.acknowledge(n);
        });

        VBox tableBox = new VBox(table);
        VBox.setVgrow(table, Priority.ALWAYS);

        VBox detailBox = new VBox(8);
        detailBox.setPadding(new Insets(6, 0, 0, 0));
        Label detailHeader = new Label("Details");
        detailHeader.setStyle("-fx-font-size: 11px; -fx-font-weight: 600; -fx-text-fill: " + AppTheme.TEXT_SECONDARY + ";");

        Button copyDetailBtn = new Button("Copy");
        copyDetailBtn.setGraphic(icon(FontAwesomeSolid.COPY, 10));
        StyleUtils.applyGhostButton(copyDetailBtn);
        copyDetailBtn.setOnAction(e -> {
            String txt = detailArea.getText();
            if (txt != null && !txt.isBlank()) {
                ClipboardContent cc = new ClipboardContent();
                cc.putString(txt);
                Clipboard.getSystemClipboard().setContent(cc);
                ToastNotification.success("Issue details copied");
            }
        });

        HBox detailHeaderRow = new HBox(AppTheme.SPACING_SM, detailHeader);
        detailHeaderRow.setAlignment(Pos.CENTER_LEFT);
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        detailHeaderRow.getChildren().addAll(spacer, copyDetailBtn);

        detailBox.getChildren().addAll(detailHeaderRow, detailArea);
        VBox.setVgrow(detailArea, Priority.ALWAYS);

        split.getItems().addAll(tableBox, detailBox);
        // Collapse details to 0 height when nothing selected; expand to ~40% on selection
        split.setDividerPositions(1.0);
        table.getSelectionModel().selectedItemProperty().addListener((obs, o, n) -> {
            if (n == null) {
                split.setDividerPositions(1.0);
            } else if (split.getDividerPositions().length > 0 && split.getDividerPositions()[0] > 0.95) {
                split.setDividerPositions(0.62);
            }
        });
        getChildren().add(split);

        // Footer: count summary
        Label countLabel = new Label();
        countLabel.setStyle("-fx-font-size: 10px; -fx-text-fill: " + AppTheme.TEXT_TERTIARY + ";");
        countLabel.textProperty().bind(Bindings.createStringBinding(
                () -> filtered.size() + " of " + source.size() + " shown",
                filtered, source));
        getChildren().add(countLabel);
    }

    private HBox buildToolbar(SimpleStringProperty searchText,
                               SimpleStringProperty severityFilter,
                               boolean[] hideAcknowledged,
                               Runnable refilter,
                               IssueTracker tracker) {
        HBox toolbar = new HBox(AppTheme.SPACING_SM);
        toolbar.setAlignment(Pos.CENTER_LEFT);

        TextField search = new TextField();
        search.setPromptText("Filter by message / source / exception");
        StyleUtils.applyTextField(search);
        HBox.setHgrow(search, Priority.ALWAYS);
        search.textProperty().addListener((o, a, b) -> searchText.set(b));

        ComboBox<String> severity = new ComboBox<>(FXCollections.observableArrayList(
                "Errors only", "All", "WARNING", "ERROR", "FATAL"));
        severity.setValue(severityFilter.get());
        StyleUtils.applyComboBox(severity);
        severity.setPrefWidth(130);
        severity.valueProperty().addListener((o, a, b) -> { if (b != null) severityFilter.set(b); });

        CheckBox hideAck = new CheckBox("Hide acknowledged");
        hideAck.setStyle("-fx-font-size: 11px;");
        hideAck.selectedProperty().addListener((o, a, b) -> { hideAcknowledged[0] = b; refilter.run(); });

        Button ackAll = new Button("Mark all read");
        ackAll.setGraphic(icon(FontAwesomeSolid.CHECK, 10));
        StyleUtils.applyGhostButton(ackAll);
        ackAll.setOnAction(e -> tracker.acknowledgeAll());

        Button clear = new Button("Clear");
        clear.setGraphic(icon(FontAwesomeSolid.TRASH_ALT, 10));
        StyleUtils.applyGhostButton(clear);
        clear.setOnAction(e -> tracker.clearAll());

        Button openLog = new Button("Open log file");
        openLog.setGraphic(icon(FontAwesomeSolid.EXTERNAL_LINK_ALT, 10));
        StyleUtils.applyGhostButton(openLog);
        openLog.setOnAction(e -> {
            try {
                java.awt.Desktop.getDesktop().open(tracker.getIssuesFilePath().toFile());
            } catch (Exception ex) {
                ToastNotification.warning("Cannot open file: " + ex.getMessage());
            }
        });

        Button copyAll = new Button("Copy all");
        copyAll.setGraphic(icon(FontAwesomeSolid.COPY, 10));
        copyAll.setTooltip(new javafx.scene.control.Tooltip("Copy every visible issue to the clipboard"));
        StyleUtils.applyGhostButton(copyAll);
        copyAll.setOnAction(e -> copyAllFiltered());

        Button exportCsv = new Button("Export CSV");
        exportCsv.setGraphic(icon(FontAwesomeSolid.FILE_EXPORT, 10));
        exportCsv.setTooltip(new javafx.scene.control.Tooltip("Export every visible issue to a CSV file"));
        StyleUtils.applyGhostButton(exportCsv);
        exportCsv.setOnAction(e -> exportFilteredCsv());

        Button popOut = new Button("Pop out");
        popOut.setGraphic(icon(FontAwesomeSolid.WINDOW_RESTORE, 10));
        popOut.setTooltip(new javafx.scene.control.Tooltip("Open Issues in a separate window"));
        StyleUtils.applyGhostButton(popOut);
        popOut.setOnAction(e -> openWindow());

        toolbar.getChildren().addAll(search, severity, hideAck, ackAll, clear, copyAll, exportCsv, openLog, popOut);
        return toolbar;
    }

    private void copyAllFiltered() {
        if (filtered == null || filtered.isEmpty()) {
            ToastNotification.info("No issues to copy");
            return;
        }
        StringBuilder sb = new StringBuilder();
        for (IssueRecord r : filtered) {
            sb.append('[').append(r.getTimestamp()).append("] ")
              .append(r.getSeverity()).append(" · ")
              .append(r.getSource()).append(" · ")
              .append(r.getMessage()).append('\n');
            if (r.getExceptionType() != null) {
                sb.append("    Exception: ").append(r.getExceptionType()).append('\n');
            }
            if (r.getContext() != null && !r.getContext().isBlank()) {
                sb.append("    Context:   ").append(r.getContext()).append('\n');
            }
        }
        ClipboardContent cc = new ClipboardContent();
        cc.putString(sb.toString());
        Clipboard.getSystemClipboard().setContent(cc);
        ToastNotification.success("Copied " + filtered.size() + " issue(s)");
    }

    private void exportFilteredCsv() {
        if (filtered == null || filtered.isEmpty()) {
            ToastNotification.info("No issues to export");
            return;
        }
        javafx.stage.FileChooser fc = new javafx.stage.FileChooser();
        fc.setTitle("Export Issues");
        fc.setInitialFileName("issues-" + java.time.LocalDate.now() + ".csv");
        fc.getExtensionFilters().add(new javafx.stage.FileChooser.ExtensionFilter("CSV", "*.csv"));
        java.io.File out = fc.showSaveDialog(getScene() != null ? getScene().getWindow() : null);
        if (out == null) return;
        try (java.io.PrintWriter pw = new java.io.PrintWriter(
                new java.io.OutputStreamWriter(new java.io.FileOutputStream(out), java.nio.charset.StandardCharsets.UTF_8))) {
            pw.println("timestamp,severity,source,thread,user,message,exception,context");
            for (IssueRecord r : filtered) {
                pw.println(csv(String.valueOf(r.getTimestamp()))
                        + ',' + csv(r.getSeverity().name())
                        + ',' + csv(r.getSource())
                        + ',' + csv(r.getThreadName())
                        + ',' + csv(r.getUsername())
                        + ',' + csv(r.getMessage())
                        + ',' + csv(r.getExceptionType())
                        + ',' + csv(r.getContext()));
            }
            ToastNotification.success("Exported " + filtered.size() + " issue(s) to " + out.getName());
        } catch (Exception ex) {
            ToastNotification.error("Export failed: " + ex.getMessage());
        }
    }

    private static String csv(String s) {
        if (s == null) return "";
        boolean needsQuote = s.indexOf(',') >= 0 || s.indexOf('"') >= 0
                || s.indexOf('\n') >= 0 || s.indexOf('\r') >= 0;
        String escaped = s.replace("\"", "\"\"");
        return needsQuote ? '"' + escaped + '"' : escaped;
    }

    private TableView<IssueRecord> buildTable() {
        TableView<IssueRecord> table = new TableView<>();
        table.setStyle("-fx-font-size: 11px;");
        // Friendly empty state — icon + reassuring message
        VBox emptyState = new VBox(AppTheme.SPACING_SM);
        emptyState.setAlignment(Pos.CENTER);
        emptyState.setPadding(new Insets(40));
        FontIcon checkIcon = new FontIcon(FontAwesomeSolid.CHECK_CIRCLE);
        checkIcon.setIconSize(28);
        try { checkIcon.setIconColor(javafx.scene.paint.Color.web(AppTheme.SUCCESS)); } catch (Exception ignored) {}
        Label headline = new Label("All clear");
        headline.setStyle("-fx-font-size: 14px; -fx-font-weight: 700; -fx-text-fill: " + AppTheme.TEXT_PRIMARY + ";");
        Label sub = new Label("No errors detected. The app is running cleanly.");
        sub.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.TEXT_SECONDARY + ";");
        Label hint = new Label("Tip: change filter to 'All' to see warnings too.");
        hint.setStyle("-fx-font-size: 10px; -fx-text-fill: " + AppTheme.TEXT_TERTIARY + "; -fx-font-style: italic;");
        emptyState.getChildren().addAll(checkIcon, headline, sub, hint);
        table.setPlaceholder(emptyState);

        TableColumn<IssueRecord, String> sevCol = new TableColumn<>("");
        sevCol.setCellValueFactory(cd -> new SimpleStringProperty(cd.getValue().getSeverity().name()));
        sevCol.setPrefWidth(36);
        sevCol.setCellFactory(c -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) { setGraphic(null); setText(null); return; }
                FontIcon i = switch (item) {
                    case "WARNING" -> new FontIcon(FontAwesomeSolid.EXCLAMATION_TRIANGLE);
                    case "FATAL" -> new FontIcon(FontAwesomeSolid.SKULL);
                    default -> new FontIcon(FontAwesomeSolid.EXCLAMATION_CIRCLE);
                };
                i.setIconSize(13);
                String color = switch (item) {
                    case "WARNING" -> AppTheme.WARNING;
                    case "FATAL" -> AppTheme.DANGER_DARK;
                    default -> AppTheme.DANGER;
                };
                try { i.setIconColor(javafx.scene.paint.Color.web(color)); } catch (Exception ignored) {}
                setGraphic(i); setText(null);
            }
        });

        TableColumn<IssueRecord, String> timeCol = new TableColumn<>("Time");
        timeCol.setCellValueFactory(cd -> new SimpleStringProperty(formatRelative(cd.getValue().getTimestamp())));
        timeCol.setPrefWidth(80);

        TableColumn<IssueRecord, String> sourceCol = new TableColumn<>("Source");
        sourceCol.setCellValueFactory(cd -> new SimpleStringProperty(cd.getValue().getSource()));
        sourceCol.setPrefWidth(160);

        TableColumn<IssueRecord, String> msgCol = new TableColumn<>("Message");
        msgCol.setCellValueFactory(cd -> new SimpleStringProperty(cd.getValue().getMessage()));
        msgCol.setPrefWidth(440);
        msgCol.setCellFactory(c -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) { setText(null); setStyle(""); return; }
                setText(item);
                IssueRecord row = (IssueRecord) getTableRow().getItem();
                if (row != null && !row.isAcknowledged()) {
                    setStyle("-fx-font-weight: 600;");
                } else {
                    setStyle("-fx-text-fill: " + AppTheme.TEXT_SECONDARY + ";");
                }
            }
        });

        TableColumn<IssueRecord, String> threadCol = new TableColumn<>("Thread");
        threadCol.setCellValueFactory(cd -> new SimpleStringProperty(cd.getValue().getThreadName()));
        threadCol.setPrefWidth(120);
        threadCol.setStyle("-fx-text-fill: " + AppTheme.TEXT_TERTIARY + ";");

        table.getColumns().add(sevCol);
        table.getColumns().add(timeCol);
        table.getColumns().add(sourceCol);
        table.getColumns().add(msgCol);
        table.getColumns().add(threadCol);

        return table;
    }

    /** Format as "5s ago" / "3m ago" / absolute time if older than 1 hour. */
    private static String formatRelative(Instant ts) {
        if (ts == null) return "";
        Duration d = Duration.between(ts, Instant.now());
        long sec = d.getSeconds();
        if (sec < 60) return sec + "s ago";
        if (sec < 3600) return (sec / 60) + "m ago";
        return TIME_FMT.format(ts);
    }

    private static FontIcon icon(FontAwesomeSolid type, int size) {
        FontIcon i = new FontIcon(type);
        i.setIconSize(size);
        return i;
    }

    /** Convenience: open the viewer in a standalone window. */
    public static void openWindow() {
        javafx.stage.Stage stage = new javafx.stage.Stage();
        stage.setTitle("Issues & Errors");
        IssuesViewerPane pane = new IssuesViewerPane();
        pane.setPrefSize(900, 600);
        javafx.scene.Scene scene = new javafx.scene.Scene(pane);
        try {
            String awsCss = IssuesViewerPane.class.getResource("/css/aws-theme.css") != null
                    ? IssuesViewerPane.class.getResource("/css/aws-theme.css").toExternalForm() : null;
            String darkCss = IssuesViewerPane.class.getResource("/css/dark-theme.css") != null
                    ? IssuesViewerPane.class.getResource("/css/dark-theme.css").toExternalForm() : null;
            if (awsCss != null) scene.getStylesheets().add(awsCss);
            if (darkCss != null) scene.getStylesheets().add(darkCss);
        } catch (Exception ignored) {}
        stage.setScene(scene);
        stage.show();
    }

    /** Wrap as a Node for embedding in a tab. */
    public Node asNode() { return this; }
}
