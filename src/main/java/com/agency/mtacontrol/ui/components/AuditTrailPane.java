package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.service.db.*;
import com.agency.mtacontrol.service.db.AuditRepository.CloudAuditEntry;
import com.agency.mtacontrol.service.db.AuditRepository.DnsAuditEntry;
import com.agency.mtacontrol.service.db.AuditRepository.SecurityAuditEntry;
import com.agency.mtacontrol.service.db.IpEventRepository.IpEvent;
import com.agency.mtacontrol.service.db.OperationRepository.OperationRecord;
import com.agency.mtacontrol.security.Role;
import com.agency.mtacontrol.security.UserSession;
import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.agency.mtacontrol.service.ThreadPoolManager;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.io.PrintWriter;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;
import com.agency.mtacontrol.service.ThreadPoolManager;

/**
 * Unified Audit Trail viewer that queries H2 database.
 * Shows operations, IP events, DNS changes, security and cloud audit entries.
 */
public class AuditTrailPane extends VBox {

    private static final Logger log = LoggerFactory.getLogger(AuditTrailPane.class);
    private static final int MAX_EVENTS = 500;
    private static final DateTimeFormatter TABLE_FMT = DateTimeFormatter.ofPattern("HH:mm:ss dd/MM");
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");

    // --- UI components ---
    private final ComboBox<String> typeFilter;
    private final DatePicker fromDate;
    private final DatePicker toDate;
    private final TextField searchField;
    private final TableView<AuditEvent> table;
    private final Label subtitleLabel;
    private final Label statusLabel;
    private final Label refreshedLabel;

    // --- Data ---
    private final ObservableList<AuditEvent> displayedEvents = FXCollections.observableArrayList();
    private List<AuditEvent> allEvents = new ArrayList<>();

    // ==================== Unified Event Model ====================

    public static class AuditEvent {
        public LocalDateTime timestamp;
        public String type;      // "Operation", "IP Event", "DNS", "Security", "Cloud"
        public String event;     // The action/operation name
        public String details;   // Description/message
        public String user;
        public boolean success;
        public String typeColor;
    }

    // ==================== Constructor ====================

    public AuditTrailPane() {
        setSpacing(0);
        setStyle("-fx-background-color: " + AppTheme.bgPrimary() + ";");

        // --- Header ---
        Label titleLabel = new Label("Activity Log");
        titleLabel.setStyle(AppTheme.labelStyle(AppTheme.LabelType.TITLE));
        FontIcon headerIcon = new FontIcon(FontAwesomeSolid.HISTORY);
        headerIcon.setIconSize(AppTheme.ICON_LG);
        headerIcon.setIconColor(AppTheme.color(AppTheme.PRIMARY));

        subtitleLabel = new Label("Loading...");
        subtitleLabel.setStyle(AppTheme.labelStyle(AppTheme.LabelType.CAPTION));

        HBox titleRow = new HBox(AppTheme.SPACING_SM, headerIcon, titleLabel);
        titleRow.setAlignment(Pos.CENTER_LEFT);
        VBox headerBox = new VBox(AppTheme.SPACING_XXS, titleRow, subtitleLabel);
        headerBox.setPadding(new Insets(AppTheme.SPACING_LG, AppTheme.SPACING_XL, AppTheme.SPACING_MD, AppTheme.SPACING_XL));
        headerBox.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-border-color: " + AppTheme.border() + "; -fx-border-width: 0 0 1 0;");

        // --- Filter bar ---
        typeFilter = new ComboBox<>(FXCollections.observableArrayList(
                "All", "Operations", "IP Events", "DNS Changes", "Security", "Cloud"));
        typeFilter.setValue("All");
        typeFilter.setStyle(AppTheme.inputStyle());
        typeFilter.setPrefWidth(140);

        fromDate = new DatePicker(LocalDate.now().minusDays(7));
        fromDate.setStyle(AppTheme.inputStyle());
        fromDate.setPrefWidth(130);

        toDate = new DatePicker(LocalDate.now());
        toDate.setStyle(AppTheme.inputStyle());
        toDate.setPrefWidth(130);

        searchField = new TextField();
        searchField.setPromptText("Search events...");
        searchField.setStyle(AppTheme.inputStyle());
        searchField.setPrefWidth(200);
        FontIcon searchIcon = new FontIcon(FontAwesomeSolid.SEARCH);
        searchIcon.setIconSize(AppTheme.ICON_SM);
        searchIcon.setIconColor(AppTheme.color(AppTheme.textTertiary()));

        Button refreshBtn = new Button("Refresh");
        FontIcon refreshIcon = new FontIcon(FontAwesomeSolid.SYNC_ALT);
        refreshIcon.setIconSize(AppTheme.ICON_SM);
        refreshIcon.setIconColor(Color.WHITE);
        refreshBtn.setGraphic(refreshIcon);
        AppTheme.styleButton(refreshBtn, AppTheme.ButtonType.PRIMARY);

        Button exportBtn = new Button("Export CSV");
        FontIcon exportIcon = new FontIcon(FontAwesomeSolid.FILE_EXPORT);
        exportIcon.setIconSize(AppTheme.ICON_SM);
        exportIcon.setIconColor(AppTheme.color(AppTheme.textPrimary()));
        exportBtn.setGraphic(exportIcon);
        AppTheme.styleButton(exportBtn, AppTheme.ButtonType.SECONDARY);

        Label fromLabel = new Label("From");
        fromLabel.setStyle(AppTheme.labelStyle(AppTheme.LabelType.LABEL));
        Label toLabel = new Label("To");
        toLabel.setStyle(AppTheme.labelStyle(AppTheme.LabelType.LABEL));

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        HBox filterBar = new HBox(AppTheme.SPACING_SM,
                typeFilter, fromLabel, fromDate, toLabel, toDate,
                searchField, spacer, refreshBtn, exportBtn);
        filterBar.setAlignment(Pos.CENTER_LEFT);
        filterBar.setPadding(new Insets(AppTheme.SPACING_MD, AppTheme.SPACING_XL, AppTheme.SPACING_MD, AppTheme.SPACING_XL));
        filterBar.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-border-color: " + AppTheme.border() + "; -fx-border-width: 0 0 1 0;");

        // --- Table ---
        table = new TableView<>(displayedEvents);
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        table.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-border-color: " + AppTheme.border() + ";");
        table.setFixedCellSize(AppTheme.HEIGHT_TABLE_ROW_COMPACT);
        table.setPlaceholder(new Label("No events found"));
        buildColumns();
        VBox.setVgrow(table, Priority.ALWAYS);

        // --- Status bar ---
        statusLabel = new Label("Showing 0 of 0 events");
        statusLabel.setStyle(AppTheme.labelStyle(AppTheme.LabelType.CAPTION));
        refreshedLabel = new Label("Last refreshed: --:--:--");
        refreshedLabel.setStyle(AppTheme.labelStyle(AppTheme.LabelType.MUTED));
        Region statusSpacer = new Region();
        HBox.setHgrow(statusSpacer, Priority.ALWAYS);
        HBox statusBar = new HBox(AppTheme.SPACING_SM, statusLabel, statusSpacer, refreshedLabel);
        statusBar.setAlignment(Pos.CENTER_LEFT);
        statusBar.setPadding(new Insets(AppTheme.SPACING_SM, AppTheme.SPACING_XL, AppTheme.SPACING_SM, AppTheme.SPACING_XL));
        statusBar.setStyle("-fx-background-color: " + AppTheme.bgSecondary() + "; -fx-border-color: " + AppTheme.border() + "; -fx-border-width: 1 0 0 0;");

        getChildren().addAll(headerBox, filterBar, table, statusBar);

        // --- Listeners ---
        refreshBtn.setOnAction(e -> loadData());
        exportBtn.setOnAction(e -> exportCsv());
        typeFilter.setOnAction(e -> applyFilters());
        searchField.textProperty().addListener((obs, o, n) -> applyFilters());
        fromDate.valueProperty().addListener((obs, o, n) -> loadData());
        toDate.valueProperty().addListener((obs, o, n) -> loadData());

        // Initial load
        loadData();
    }

    // ==================== Table Columns ====================

    @SuppressWarnings("unchecked")
    private void buildColumns() {
        // Timestamp
        TableColumn<AuditEvent, String> tsCol = new TableColumn<>("Timestamp");
        tsCol.setCellValueFactory(cd -> new javafx.beans.property.SimpleStringProperty(
                cd.getValue().timestamp != null ? cd.getValue().timestamp.format(TABLE_FMT) : ""));
        tsCol.setPrefWidth(120);
        tsCol.setMinWidth(100);

        // Type (colored badge)
        TableColumn<AuditEvent, AuditEvent> typeCol = new TableColumn<>("Type");
        typeCol.setCellValueFactory(cd -> new javafx.beans.property.SimpleObjectProperty<>(cd.getValue()));
        typeCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(AuditEvent item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setGraphic(null);
                    return;
                }
                Label badge = new Label(item.type);
                badge.setStyle(String.format(
                        "-fx-background-color: %s; -fx-text-fill: white; " +
                        "-fx-background-radius: 12; -fx-padding: 2 10; " +
                        "-fx-font-size: %.0fpx; -fx-font-weight: %s;",
                        item.typeColor, AppTheme.FONT_XS, AppTheme.FONT_WEIGHT_SEMIBOLD));
                setGraphic(badge);
            }
        });
        typeCol.setPrefWidth(100);
        typeCol.setMinWidth(80);

        // Event
        TableColumn<AuditEvent, String> eventCol = new TableColumn<>("Event");
        eventCol.setCellValueFactory(cd -> new javafx.beans.property.SimpleStringProperty(
                cd.getValue().event != null ? cd.getValue().event : ""));
        eventCol.setPrefWidth(180);
        eventCol.setMinWidth(120);

        // Details
        TableColumn<AuditEvent, String> detailsCol = new TableColumn<>("Details");
        detailsCol.setCellValueFactory(cd -> new javafx.beans.property.SimpleStringProperty(
                cd.getValue().details != null ? cd.getValue().details : ""));
        detailsCol.setPrefWidth(300);
        detailsCol.setMinWidth(150);

        // User
        TableColumn<AuditEvent, String> userCol = new TableColumn<>("User");
        userCol.setCellValueFactory(cd -> new javafx.beans.property.SimpleStringProperty(
                cd.getValue().user != null ? cd.getValue().user : ""));
        userCol.setPrefWidth(100);
        userCol.setMinWidth(70);

        // Status icon
        TableColumn<AuditEvent, AuditEvent> statusCol = new TableColumn<>("Status");
        statusCol.setCellValueFactory(cd -> new javafx.beans.property.SimpleObjectProperty<>(cd.getValue()));
        statusCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(AuditEvent item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setGraphic(null);
                    return;
                }
                FontIcon icon;
                if (item.success) {
                    icon = new FontIcon(FontAwesomeSolid.CHECK_CIRCLE);
                    icon.setIconColor(AppTheme.color(AppTheme.SUCCESS));
                } else {
                    icon = new FontIcon(FontAwesomeSolid.TIMES_CIRCLE);
                    icon.setIconColor(AppTheme.color(AppTheme.DANGER));
                }
                icon.setIconSize(AppTheme.ICON_BASE);
                setGraphic(icon);
                setAlignment(Pos.CENTER);
            }
        });
        statusCol.setPrefWidth(60);
        statusCol.setMinWidth(50);
        statusCol.setMaxWidth(70);

        table.getColumns().addAll(tsCol, typeCol, eventCol, detailsCol, userCol, statusCol);
    }

    // ==================== Data Loading ====================

    private void loadData() {
        DatabaseService db = DatabaseService.getInstance();
        if (!db.isInitialized()) {
            Platform.runLater(() -> subtitleLabel.setText("Database not initialized"));
            return;
        }

        LocalDateTime from = fromDate.getValue() != null
                ? fromDate.getValue().atStartOfDay() : LocalDate.now().minusDays(7).atStartOfDay();
        LocalDateTime to = toDate.getValue() != null
                ? toDate.getValue().atTime(LocalTime.MAX) : LocalDate.now().atTime(LocalTime.MAX);

        CompletableFuture<List<OperationRecord>> opsFuture = CompletableFuture.supplyAsync(
                () -> db.operations().findByDateRange(from, to));

        CompletableFuture<List<IpEvent>> ipFuture = CompletableFuture.supplyAsync(
                () -> db.ipEvents().findByDateRange(from, to));

        CompletableFuture<List<DnsAuditEntry>> dnsFuture = CompletableFuture.supplyAsync(
                () -> db.audit().findDnsAuditRecent(MAX_EVENTS));

        CompletableFuture<List<SecurityAuditEntry>> secFuture = CompletableFuture.supplyAsync(
                () -> db.audit().findSecurityAuditRecent(MAX_EVENTS));

        CompletableFuture<List<CloudAuditEntry>> cloudFuture = CompletableFuture.supplyAsync(
                () -> db.audit().findCloudAuditRecent(MAX_EVENTS));

        CompletableFuture.allOf(opsFuture, ipFuture, dnsFuture, secFuture, cloudFuture)
                .thenRun(() -> {
                    try {
                        List<AuditEvent> merged = new ArrayList<>();
                        mapOperations(opsFuture.join(), merged);
                        mapIpEvents(ipFuture.join(), merged);
                        mapDnsEntries(dnsFuture.join(), merged, from, to);
                        mapSecurityEntries(secFuture.join(), merged, from, to);
                        mapCloudEntries(cloudFuture.join(), merged, from, to);

                        // Filter by current user for non-admins
                        UserSession session = UserSession.getInstance();
                        if (session.isAuthenticated() && session.getRole() != Role.ADMIN && session.getRole() != Role.SUPER_ADMIN) {
                            String currentUser = session.getUsername();
                            merged.removeIf(event -> event.user != null && !event.user.equals(currentUser) && !event.user.isEmpty());
                        }

                        merged.sort(Comparator.comparing(
                                (AuditEvent e) -> e.timestamp != null ? e.timestamp : LocalDateTime.MIN).reversed());

                        if (merged.size() > MAX_EVENTS) {
                            merged = merged.subList(0, MAX_EVENTS);
                        }

                        List<AuditEvent> finalMerged = merged;
                        Platform.runLater(() -> {
                            allEvents = finalMerged;
                            applyFilters();
                            refreshedLabel.setText("Last refreshed: " + LocalDateTime.now().format(TIME_FMT));
                        });
                    } catch (Exception ex) {
                        log.error("Failed to load audit trail data", ex);
                        Platform.runLater(() -> subtitleLabel.setText("Error loading data"));
                    }
                })
                .exceptionally(ex -> {
                    log.error("Audit trail query failed", ex);
                    Platform.runLater(() -> subtitleLabel.setText("Error loading data"));
                    return null;
                });
    }

    // ==================== Mapping Helpers ====================

    private void mapOperations(List<OperationRecord> records, List<AuditEvent> out) {
        for (OperationRecord r : records) {
            AuditEvent e = new AuditEvent();
            e.timestamp = r.startTime;
            e.type = "Operation";
            e.event = r.name;
            e.details = r.message != null ? r.message : r.status;
            e.user = r.username;
            e.success = "COMPLETED".equalsIgnoreCase(r.status) || "SUCCESS".equalsIgnoreCase(r.status);
            e.typeColor = AppTheme.PRIMARY;
            out.add(e);
        }
    }

    private void mapIpEvents(List<IpEvent> events, List<AuditEvent> out) {
        for (IpEvent ip : events) {
            AuditEvent e = new AuditEvent();
            e.timestamp = ip.timestamp;
            e.type = "IP Event";
            e.event = ip.eventType;
            e.details = ip.details != null ? ip.details : ip.publicIp;
            e.user = ip.username;
            e.success = !"BLACKLISTED".equalsIgnoreCase(ip.eventType);
            e.typeColor = AppTheme.WARNING_DARK;
            out.add(e);
        }
    }

    private void mapDnsEntries(List<DnsAuditEntry> entries, List<AuditEvent> out,
                               LocalDateTime from, LocalDateTime to) {
        for (DnsAuditEntry d : entries) {
            if (d.timestamp != null && (d.timestamp.isBefore(from) || d.timestamp.isAfter(to))) continue;
            AuditEvent e = new AuditEvent();
            e.timestamp = d.timestamp;
            e.type = "DNS";
            e.event = d.operation + " " + (d.recordType != null ? d.recordType : "");
            e.details = d.domain + (d.recordName != null ? " / " + d.recordName : "")
                    + (d.errorMessage != null ? " - " + d.errorMessage : "");
            e.user = d.username;
            e.success = d.success;
            e.typeColor = AppTheme.SUCCESS_DARK;
            out.add(e);
        }
    }

    private void mapSecurityEntries(List<SecurityAuditEntry> entries, List<AuditEvent> out,
                                    LocalDateTime from, LocalDateTime to) {
        for (SecurityAuditEntry s : entries) {
            if (s.timestamp != null && (s.timestamp.isBefore(from) || s.timestamp.isAfter(to))) continue;
            AuditEvent e = new AuditEvent();
            e.timestamp = s.timestamp;
            e.type = "Security";
            e.event = s.action;
            e.details = s.details;
            e.user = s.username;
            e.success = true; // security entries are informational by default
            e.typeColor = AppTheme.DANGER;
            out.add(e);
        }
    }

    private void mapCloudEntries(List<CloudAuditEntry> entries, List<AuditEvent> out,
                                 LocalDateTime from, LocalDateTime to) {
        for (CloudAuditEntry c : entries) {
            if (c.timestamp != null && (c.timestamp.isBefore(from) || c.timestamp.isAfter(to))) continue;
            AuditEvent e = new AuditEvent();
            e.timestamp = c.timestamp;
            e.type = "Cloud";
            e.event = c.operation;
            e.details = (c.provider != null ? c.provider + " " : "")
                    + (c.resourceType != null ? c.resourceType : "")
                    + (c.errorMessage != null ? " - " + c.errorMessage : "");
            e.user = c.username;
            e.success = c.success;
            e.typeColor = AppTheme.ACCENT;
            out.add(e);
        }
    }

    // ==================== Filtering ====================

    private void applyFilters() {
        String selectedType = typeFilter.getValue();
        String search = searchField.getText() != null ? searchField.getText().toLowerCase().trim() : "";

        List<AuditEvent> filtered = allEvents.stream()
                .filter(e -> {
                    if (!"All".equals(selectedType)) {
                        String mapped = switch (selectedType) {
                            case "Operations" -> "Operation";
                            case "IP Events" -> "IP Event";
                            case "DNS Changes" -> "DNS";
                            default -> selectedType;
                        };
                        if (!mapped.equals(e.type)) return false;
                    }
                    if (!search.isEmpty()) {
                        String haystack = ((e.event != null ? e.event : "") + " "
                                + (e.details != null ? e.details : "") + " "
                                + (e.user != null ? e.user : "")).toLowerCase();
                        return haystack.contains(search);
                    }
                    return true;
                })
                .collect(Collectors.toList());

        displayedEvents.setAll(filtered);
        subtitleLabel.setText(allEvents.size() + " records loaded");
        statusLabel.setText("Showing " + filtered.size() + " of " + allEvents.size() + " events");
    }

    // ==================== CSV Export ====================

    private void exportCsv() {
        javafx.stage.FileChooser chooser = new javafx.stage.FileChooser();
        chooser.setTitle("Export Audit Trail");
        chooser.setInitialFileName("audit_trail_" + LocalDate.now() + ".csv");
        chooser.getExtensionFilters().add(
                new javafx.stage.FileChooser.ExtensionFilter("CSV Files", "*.csv"));

        File file = chooser.showSaveDialog(getScene() != null ? getScene().getWindow() : null);
        if (file == null) return;

        try (PrintWriter pw = new PrintWriter(new FileWriter(file))) {
            pw.println("Timestamp,Type,Event,Details,User,Success");
            for (AuditEvent e : displayedEvents) {
                pw.printf("%s,%s,%s,%s,%s,%s%n",
                        csvEscape(e.timestamp != null ? e.timestamp.format(TABLE_FMT) : ""),
                        csvEscape(e.type),
                        csvEscape(e.event),
                        csvEscape(e.details),
                        csvEscape(e.user),
                        e.success ? "Yes" : "No");
            }
            log.info("Exported {} audit events to {}", displayedEvents.size(), file.getAbsolutePath());
        } catch (IOException ex) {
            log.error("Failed to export CSV", ex);
        }
    }

    private String csvEscape(String value) {
        if (value == null) return "";
        if (value.contains(",") || value.contains("\"") || value.contains("\n")) {
            return "\"" + value.replace("\"", "\"\"") + "\"";
        }
        return value;
    }
}
