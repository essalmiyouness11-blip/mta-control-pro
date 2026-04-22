package com.agency.mtacontrol.ui.components.diagnostics;

import com.agency.mtacontrol.security.AuditLogger;
import com.agency.mtacontrol.ui.components.ToastNotification;
import com.agency.mtacontrol.ui.theme.AppTheme;
import com.agency.mtacontrol.ui.theme.StyleUtils;
import javafx.application.Platform;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.collections.transformation.SortedList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Modality;
import javafx.stage.Stage;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import java.io.BufferedWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Full-screen audit log viewer — table with filters (user, action, date
 * range, free-text) and CSV export. Opened from the Activity Center's
 * Recent Team Changes widget or the admin menu.
 *
 * <p>Data source: {@link AuditLogger#readEntries(LocalDateTime, LocalDateTime)}
 * for the selected date range. Filters run client-side on the loaded set.
 */
public class AuditLogViewerDialog {

    private static final DateTimeFormatter TIME_FMT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault());

    private final Stage stage;
    private final ObservableList<AuditLogger.AuditEntry> source = FXCollections.observableArrayList();
    private final FilteredList<AuditLogger.AuditEntry> filtered = new FilteredList<>(source, e -> true);
    private final TableView<AuditLogger.AuditEntry> table;
    private final Label statusLabel;

    private final SimpleStringProperty searchText = new SimpleStringProperty("");
    private final SimpleStringProperty userFilter = new SimpleStringProperty("All users");
    private final SimpleStringProperty actionFilter = new SimpleStringProperty("All actions");
    private final SimpleObjectProperty<LocalDate> fromDate = new SimpleObjectProperty<>();
    private final SimpleObjectProperty<LocalDate> toDate = new SimpleObjectProperty<>();

    /** Single-slot loader — rapid filter changes just supersede each other
     *  instead of spawning a thread per event. Stale results check this
     *  counter before posting to the FX thread. */
    private final java.util.concurrent.ExecutorService loader =
            java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "audit-log-viewer-loader");
                t.setDaemon(true);
                return t;
            });
    private final java.util.concurrent.atomic.AtomicLong loadSeq = new java.util.concurrent.atomic.AtomicLong();

    public AuditLogViewerDialog(javafx.stage.Window owner) {
        this(owner, null);
    }

    /**
     * Open the viewer pre-filtered to a specific user — used from the Team
     * Dashboard's "View all operations" button. The filter dropdown stays
     * editable so admins can clear it later.
     */
    public AuditLogViewerDialog(javafx.stage.Window owner, String preFilterUsername) {
        stage = new Stage();
        stage.setTitle(preFilterUsername != null
                ? "Audit Log — " + preFilterUsername
                : "Audit Log");
        if (owner != null) stage.initOwner(owner);
        stage.initModality(Modality.NONE);

        if (preFilterUsername != null && !preFilterUsername.isBlank()) {
            userFilter.set(preFilterUsername);
        }

        table = buildTable();

        VBox root = new VBox(AppTheme.SPACING_SM);
        root.setPadding(new Insets(12));
        root.setStyle("-fx-background-color: " + AppTheme.BG_PRIMARY + ";");
        root.getChildren().addAll(
                buildHeader(),
                buildFilterBar(),
                table,
                statusLabel = buildStatusLabel()
        );
        VBox.setVgrow(table, Priority.ALWAYS);

        Scene scene = new Scene(root, 1000, 620);
        try {
            String awsCss = getClass().getResource("/css/aws-theme.css") != null
                    ? getClass().getResource("/css/aws-theme.css").toExternalForm() : null;
            String darkCss = getClass().getResource("/css/dark-theme.css") != null
                    ? getClass().getResource("/css/dark-theme.css").toExternalForm() : null;
            if (awsCss != null) scene.getStylesheets().add(awsCss);
            if (darkCss != null) scene.getStylesheets().add(darkCss);
        } catch (Exception ignored) {}
        stage.setScene(scene);
        // Shut down the loader cleanly when the dialog closes
        stage.setOnHiding(ev -> loader.shutdownNow());

        // Default: last 30 days — covers most admin review windows and reduces
        // "empty log" confusion when a user just hasn't been active in a week.
        // When pre-filtered to a specific user, open wider (90 days) so the
        // viewer shows their history instead of looking broken.
        int defaultWindowDays = (preFilterUsername != null && !preFilterUsername.isBlank()) ? 90 : 30;
        fromDate.set(LocalDate.now().minusDays(defaultWindowDays));
        toDate.set(LocalDate.now());

        wireFilters();
        loadEntries();
    }

    public void show() { stage.show(); }

    // ──────────────── UI construction ────────────────

    private HBox buildHeader() {
        FontIcon icon = new FontIcon(FontAwesomeSolid.CLIPBOARD_LIST);
        icon.setIconSize(20);
        try { icon.setIconColor(javafx.scene.paint.Color.web(AppTheme.PRIMARY)); } catch (Exception ignored) {}

        Label title = new Label("Audit Log");
        title.setStyle("-fx-font-size: 16px; -fx-font-weight: 700;");

        Label subtitle = new Label("Every admin action, timestamped and attributed.");
        subtitle.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.TEXT_SECONDARY + ";");

        VBox titleBox = new VBox(2, title, subtitle);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button refresh = new Button("Refresh");
        refresh.setGraphic(icon(FontAwesomeSolid.SYNC, 10));
        StyleUtils.applyGhostButton(refresh);
        refresh.setOnAction(e -> loadEntries());

        Button verify = new Button("Verify integrity");
        verify.setGraphic(icon(FontAwesomeSolid.SHIELD_ALT, 10));
        verify.setTooltip(new javafx.scene.control.Tooltip(
                "Walk the audit chain and check for tampering"));
        StyleUtils.applyGhostButton(verify);
        verify.setOnAction(e -> runIntegrityCheck(verify));

        Button witness = new Button("Export witness");
        witness.setGraphic(icon(FontAwesomeSolid.COPY, 10));
        witness.setTooltip(new javafx.scene.control.Tooltip(
                "Copy the current chain tip to clipboard — paste into a channel or git commit for external witness"));
        StyleUtils.applyGhostButton(witness);
        witness.setOnAction(e -> exportWitness());

        Button export = new Button("Export CSV");
        export.setGraphic(icon(FontAwesomeSolid.DOWNLOAD, 10));
        StyleUtils.applySecondaryButton(export);
        export.setOnAction(e -> exportToCsv());

        HBox header = new HBox(AppTheme.SPACING_MD, icon, titleBox, spacer, verify, witness, refresh, export);
        header.setAlignment(Pos.CENTER_LEFT);
        header.setPadding(new Insets(0, 0, 8, 0));
        return header;
    }

    private HBox buildFilterBar() {
        TextField search = new TextField();
        search.setPromptText("Filter by user / action / details");
        StyleUtils.applyTextField(search);
        HBox.setHgrow(search, Priority.ALWAYS);
        search.textProperty().addListener((o, a, b) -> searchText.set(b));

        ComboBox<String> userCombo = new ComboBox<>();
        userCombo.setPrefWidth(140);
        StyleUtils.applyComboBox(userCombo);
        userCombo.getItems().add("All users");
        // Respect pre-filter if one was set in the constructor
        String initialUser = userFilter.get();
        userCombo.setValue(initialUser != null ? initialUser : "All users");
        userCombo.valueProperty().addListener((o, a, b) -> { if (b != null) userFilter.set(b); });

        ComboBox<String> actionCombo = new ComboBox<>();
        actionCombo.setPrefWidth(160);
        StyleUtils.applyComboBox(actionCombo);
        actionCombo.getItems().add("All actions");
        actionCombo.setValue("All actions");
        actionCombo.valueProperty().addListener((o, a, b) -> { if (b != null) actionFilter.set(b); });

        DatePicker from = new DatePicker();
        from.setPrefWidth(130);
        from.valueProperty().bindBidirectional(fromDate);

        DatePicker to = new DatePicker();
        to.setPrefWidth(130);
        to.valueProperty().bindBidirectional(toDate);

        // Reload when date range changes (need fresh data from disk)
        fromDate.addListener((o, a, b) -> loadEntries());
        toDate.addListener((o, a, b) -> loadEntries());

        // Populate user/action combos whenever source refreshes
        source.addListener((javafx.collections.ListChangeListener<AuditLogger.AuditEntry>) c -> {
            String currentUser = userCombo.getValue();
            String currentAction = actionCombo.getValue();

            List<String> users = source.stream()
                    .map(AuditLogger.AuditEntry::getUsername)
                    .filter(u -> u != null && !u.isBlank())
                    .distinct().sorted().collect(Collectors.toList());
            List<String> actions = source.stream()
                    .map(AuditLogger.AuditEntry::getAction)
                    .filter(a -> a != null && !a.isBlank())
                    .distinct().sorted().collect(Collectors.toList());

            userCombo.getItems().setAll("All users");
            userCombo.getItems().addAll(users);
            // Preserve a pre-filter username even if it has no entries in the current range,
            // so opening from the Team Dashboard doesn't silently reset to "All users".
            if (currentUser != null && !"All users".equals(currentUser) && !users.contains(currentUser)) {
                userCombo.getItems().add(currentUser);
            }
            actionCombo.getItems().setAll("All actions");
            actionCombo.getItems().addAll(actions);

            userCombo.setValue(currentUser != null ? currentUser : "All users");
            actionCombo.setValue(actions.contains(currentAction) ? currentAction : "All actions");
        });

        HBox bar = new HBox(AppTheme.SPACING_SM, search, userCombo, actionCombo,
                fieldLabel("From"), from, fieldLabel("To"), to);
        bar.setAlignment(Pos.CENTER_LEFT);
        return bar;
    }

    private TableView<AuditLogger.AuditEntry> buildTable() {
        TableView<AuditLogger.AuditEntry> t = new TableView<>();
        t.setStyle("-fx-font-size: 11px;");
        // Friendlier empty state — helps admins realize they may need to widen filters
        VBox emptyBox = new VBox(AppTheme.SPACING_SM);
        emptyBox.setAlignment(Pos.CENTER);
        emptyBox.setPadding(new Insets(40));
        FontIcon emptyIcon = new FontIcon(FontAwesomeSolid.CLIPBOARD);
        emptyIcon.setIconSize(28);
        try { emptyIcon.setIconColor(javafx.scene.paint.Color.web(AppTheme.TEXT_TERTIARY)); } catch (Exception ignored) {}
        Label emptyTitle = new Label("No audit entries for the selected range");
        emptyTitle.setStyle("-fx-font-size: 13px; -fx-font-weight: 700; -fx-text-fill: " + AppTheme.TEXT_PRIMARY + ";");
        Label emptyHint = new Label("Try expanding the date range, clearing filters, or checking that the user was active.");
        emptyHint.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.TEXT_SECONDARY + "; -fx-font-style: italic;");
        emptyHint.setWrapText(true);
        emptyBox.getChildren().addAll(emptyIcon, emptyTitle, emptyHint);
        t.setPlaceholder(emptyBox);

        TableColumn<AuditLogger.AuditEntry, String> timeCol = new TableColumn<>("Timestamp");
        timeCol.setCellValueFactory(cd -> new SimpleStringProperty(
                cd.getValue().getTimestamp() != null ? TIME_FMT.format(cd.getValue().getTimestamp()) : ""));
        timeCol.setPrefWidth(160);

        TableColumn<AuditLogger.AuditEntry, String> userCol = new TableColumn<>("User");
        userCol.setCellValueFactory(cd -> new SimpleStringProperty(
                cd.getValue().getUsername() != null ? cd.getValue().getUsername() : "—"));
        userCol.setPrefWidth(110);
        userCol.setCellFactory(c -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) { setGraphic(null); setText(null); return; }
                HBox box = new HBox(6);
                box.setAlignment(Pos.CENTER_LEFT);
                Label avatar = new Label(item.substring(0, 1).toUpperCase());
                avatar.setStyle("-fx-background-color: " + userColor(item) + "; -fx-text-fill: white; "
                        + "-fx-font-size: 9px; -fx-font-weight: 700; "
                        + "-fx-min-width: 16; -fx-min-height: 16; -fx-max-width: 16; -fx-max-height: 16; "
                        + "-fx-alignment: center; -fx-background-radius: 8;");
                Label name = new Label(item);
                name.setStyle("-fx-font-size: 11px;");
                box.getChildren().addAll(avatar, name);
                setGraphic(box);
                setText(null);
            }
        });

        TableColumn<AuditLogger.AuditEntry, String> actionCol = new TableColumn<>("Action");
        actionCol.setCellValueFactory(cd -> new SimpleStringProperty(
                cd.getValue().getAction() != null ? cd.getValue().getAction() : ""));
        actionCol.setPrefWidth(160);
        actionCol.setCellFactory(c -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) { setText(null); setStyle(""); return; }
                setText(item.replace('_', ' '));
                setStyle("-fx-font-weight: 600; -fx-text-fill: " + actionColor(item) + ";");
            }
        });

        TableColumn<AuditLogger.AuditEntry, String> detailsCol = new TableColumn<>("Details");
        detailsCol.setCellValueFactory(cd -> new SimpleStringProperty(
                cd.getValue().getDetails() != null ? cd.getValue().getDetails() : ""));
        detailsCol.setPrefWidth(380);

        TableColumn<AuditLogger.AuditEntry, String> machineCol = new TableColumn<>("Source");
        machineCol.setCellValueFactory(cd -> new SimpleStringProperty(
                cd.getValue().getMachineId() != null ? shortMachineId(cd.getValue().getMachineId()) : ""));
        machineCol.setPrefWidth(110);
        machineCol.setStyle("-fx-text-fill: " + AppTheme.TEXT_TERTIARY + ";");

        TableColumn<AuditLogger.AuditEntry, String> ageCol = new TableColumn<>("Age");
        ageCol.setCellValueFactory(cd -> new SimpleStringProperty(formatAge(cd.getValue().getTimestamp())));
        ageCol.setPrefWidth(80);
        ageCol.setStyle("-fx-text-fill: " + AppTheme.TEXT_TERTIARY + ";");

        t.getColumns().add(timeCol);
        t.getColumns().add(userCol);
        t.getColumns().add(actionCol);
        t.getColumns().add(detailsCol);
        t.getColumns().add(machineCol);
        t.getColumns().add(ageCol);

        // Sorted by timestamp desc by default
        SortedList<AuditLogger.AuditEntry> sorted = new SortedList<>(filtered);
        sorted.comparatorProperty().bind(t.comparatorProperty());
        t.setItems(sorted);
        timeCol.setSortType(TableColumn.SortType.DESCENDING);
        t.getSortOrder().add(timeCol);

        return t;
    }

    private Label buildStatusLabel() {
        Label l = new Label();
        l.setStyle("-fx-font-size: 10px; -fx-text-fill: " + AppTheme.TEXT_TERTIARY + ";");
        return l;
    }

    // ──────────────── Data loading ────────────────

    private void wireFilters() {
        Runnable refilter = () -> filtered.setPredicate(e -> {
            if (!"All users".equals(userFilter.get())
                    && !userFilter.get().equals(e.getUsername())) return false;
            if (!"All actions".equals(actionFilter.get())
                    && !actionFilter.get().equals(e.getAction())) return false;
            String q = searchText.get();
            if (q != null && !q.isBlank()) {
                String needle = q.toLowerCase();
                if (!(nullSafe(e.getUsername()).contains(needle)
                        || nullSafe(e.getAction()).contains(needle)
                        || nullSafe(e.getDetails()).contains(needle)
                        || nullSafe(e.getAdditionalData()).contains(needle)))
                    return false;
            }
            return true;
        });
        searchText.addListener((o, a, b) -> { refilter.run(); updateStatus(); });
        userFilter.addListener((o, a, b) -> { refilter.run(); updateStatus(); });
        actionFilter.addListener((o, a, b) -> { refilter.run(); updateStatus(); });
    }

    private void loadEntries() {
        LocalDate from = fromDate.get();
        LocalDate to = toDate.get();
        if (from == null || to == null) return;
        LocalDateTime fromDt = from.atStartOfDay();
        LocalDateTime toDt = to.atTime(23, 59, 59);

        // Rapid filter/date changes just supersede each other — we track the
        // sequence number so stale results (from an older query) don't clobber
        // the UI when a newer query has already completed.
        final long seq = loadSeq.incrementAndGet();
        loader.execute(() -> {
            final List<AuditLogger.AuditEntry> entries;
            try {
                List<AuditLogger.AuditEntry> raw = AuditLogger.getInstance().readEntries(fromDt, toDt);
                entries = com.agency.mtacontrol.security.AuditVisibility.scope(raw);
            } catch (Exception e) {
                if (seq != loadSeq.get()) return;
                Platform.runLater(() -> {
                    if (seq != loadSeq.get()) return;
                    statusLabel.setText("Failed to load: " + e.getMessage());
                    source.clear();
                });
                return;
            }
            if (seq != loadSeq.get()) return; // superseded
            Platform.runLater(() -> {
                if (seq != loadSeq.get()) return;
                source.setAll(entries);
                updateStatus();
            });
        });
    }

    private void updateStatus() {
        statusLabel.setText(filtered.size() + " of " + source.size() + " entries · "
                + fromDate.get() + " to " + toDate.get());
    }

    // ──────────────── CSV export ────────────────

    private void exportToCsv() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Export Audit Log to CSV");
        chooser.setInitialFileName("audit-log-" + LocalDate.now() + ".csv");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("CSV", "*.csv"));
        java.io.File file = chooser.showSaveDialog(stage);
        if (file == null) return;

        try (BufferedWriter bw = Files.newBufferedWriter(file.toPath(), StandardCharsets.UTF_8)) {
            bw.write("timestamp,user,action,details,machine,role");
            bw.newLine();
            for (AuditLogger.AuditEntry e : filtered) {
                bw.write(csvEscape(e.getTimestamp() != null ? TIME_FMT.format(e.getTimestamp()) : ""));
                bw.write(',');
                bw.write(csvEscape(e.getUsername()));
                bw.write(',');
                bw.write(csvEscape(e.getAction()));
                bw.write(',');
                bw.write(csvEscape(e.getDetails()));
                bw.write(',');
                bw.write(csvEscape(e.getMachineId()));
                bw.write(',');
                bw.write(csvEscape(e.getRole()));
                bw.newLine();
            }
            ToastNotification.success("Exported " + filtered.size() + " entries to " + file.getName());
        } catch (Exception e) {
            ToastNotification.error("Export failed: " + e.getMessage());
        }
    }

    // ──────────────── Integrity check ────────────────

    /**
     * Run the HMAC-chain verifier on a background thread. Updates the status
     * label with a green OK message or a prominent red warning. On failure,
     * also fires a FATAL into the Issue Tracker so it surfaces even if the
     * user closes this dialog.
     */
    private void runIntegrityCheck(Button verifyBtn) {
        verifyBtn.setDisable(true);
        String original = statusLabel.getText();
        statusLabel.setText("Verifying audit chain…");

        new Thread(() -> {
            com.agency.mtacontrol.security.AuditChainVerifier.Result result;
            try {
                result = com.agency.mtacontrol.security.AuditLogger.getInstance()
                        .createVerifier().verifyAll();
            } catch (Exception ex) {
                result = null;
            }
            final var r = result;
            Platform.runLater(() -> {
                verifyBtn.setDisable(false);
                if (r == null) {
                    statusLabel.setText(original);
                    ToastNotification.error("Integrity check could not run");
                    return;
                }
                if (r.ok) {
                    statusLabel.setText(r.summary());
                    statusLabel.setStyle("-fx-font-size: 11px; -fx-font-weight: 600; "
                            + "-fx-text-fill: " + AppTheme.SUCCESS_DARK + ";");
                    ToastNotification.success(r.summary());
                } else {
                    statusLabel.setText(r.summary());
                    statusLabel.setStyle("-fx-font-size: 11px; -fx-font-weight: 700; "
                            + "-fx-text-fill: " + AppTheme.DANGER + ";");
                    ToastNotification.error(r.summary());
                    // Surface as a fatal issue so admins notice even after closing this dialog
                    com.agency.mtacontrol.service.diagnostics.IssueTracker.get().fatal(
                            "AuditChainVerifier", r.summary(), null);
                }
            });
        }, "audit-chain-verify").start();
    }

    /**
     * Capture a witness snapshot and copy it to the clipboard — admin can
     * paste into a Slack channel, email, or git commit as an external
     * tamper-evidence point independent of this app's files.
     */
    private void exportWitness() {
        new Thread(() -> {
            try {
                var machineId = com.agency.mtacontrol.security.UserSession.getInstance().getMachineId();
                var recorder = new com.agency.mtacontrol.security.AuditTipRecorder(
                        java.nio.file.Paths.get(System.getProperty("user.home"),
                                ".config", "mta-control-center-preview"),
                        com.agency.mtacontrol.security.AuditLogger.getInstance().createVerifier(),
                        machineId != null ? machineId : "unknown");
                var snap = recorder.capture("manual");
                if (snap == null) {
                    Platform.runLater(() -> ToastNotification.error("Witness capture failed"));
                    return;
                }
                String witness = "audit-witness "
                        + snap.witness()
                        + " machine=" + snap.getMachineId()
                        + (snap.getUsername() != null ? " user=" + snap.getUsername() : "");
                Platform.runLater(() -> {
                    javafx.scene.input.ClipboardContent cc = new javafx.scene.input.ClipboardContent();
                    cc.putString(witness);
                    javafx.scene.input.Clipboard.getSystemClipboard().setContent(cc);
                    ToastNotification.success("Witness copied to clipboard");
                });
            } catch (Exception ex) {
                Platform.runLater(() -> ToastNotification.error("Witness failed: " + ex.getMessage()));
            }
        }, "audit-witness-export").start();
    }

    // ──────────────── Helpers ────────────────

    private static String csvEscape(String s) {
        if (s == null) return "";
        if (s.contains(",") || s.contains("\"") || s.contains("\n")) {
            return "\"" + s.replace("\"", "\"\"") + "\"";
        }
        return s;
    }

    private static String nullSafe(String s) { return s == null ? "" : s.toLowerCase(); }

    private static String formatAge(Instant ts) {
        if (ts == null) return "";
        Duration d = Duration.between(ts, Instant.now());
        long sec = d.getSeconds();
        if (sec < 60) return sec + "s";
        if (sec < 3600) return (sec / 60) + "m";
        if (sec < 86400) return (sec / 3600) + "h";
        return (sec / 86400) + "d";
    }

    private static String shortMachineId(String m) {
        if (m == null || m.length() < 8) return m;
        return m.substring(0, 8);
    }

    private static String userColor(String username) {
        if (username == null) return AppTheme.NEUTRAL;
        String[] palette = { AppTheme.PRIMARY, AppTheme.SUCCESS, AppTheme.WARNING,
                AppTheme.INFO, AppTheme.ACCENT, AppTheme.TEAL };
        return palette[Math.abs(username.hashCode()) % palette.length];
    }

    /** Colour-code common action types by intent. Green=create, red=delete, etc. */
    private static String actionColor(String action) {
        if (action == null) return AppTheme.TEXT_PRIMARY;
        String a = action.toUpperCase();
        if (a.contains("DELETE") || a.contains("REMOVE") || a.contains("REVOKE")) return AppTheme.DANGER;
        if (a.contains("ADD") || a.contains("CREATE")) return AppTheme.SUCCESS_DARK;
        if (a.contains("LOGIN") || a.contains("LOGOUT") || a.contains("AUTH")) return AppTheme.PRIMARY;
        if (a.contains("MODIFY") || a.contains("UPDATE") || a.contains("EDIT")) return AppTheme.WARNING_DARK;
        return AppTheme.TEXT_PRIMARY;
    }

    private static Label fieldLabel(String text) {
        Label l = new Label(text);
        l.setStyle("-fx-font-size: 11px; -fx-font-weight: 600; -fx-text-fill: " + AppTheme.TEXT_SECONDARY + ";");
        return l;
    }

    private static FontIcon icon(FontAwesomeSolid type, int size) {
        FontIcon i = new FontIcon(type);
        i.setIconSize(size);
        return i;
    }
}
