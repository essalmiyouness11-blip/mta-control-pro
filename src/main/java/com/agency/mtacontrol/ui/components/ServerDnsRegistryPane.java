package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.model.ServerDnsRecord;
import com.agency.mtacontrol.model.ServerDnsRecord.DnsRecordStatus;
import com.agency.mtacontrol.model.Vault;
import com.agency.mtacontrol.security.Permission;
import com.agency.mtacontrol.security.PermissionGuard;
import com.agency.mtacontrol.security.UserSession;
import com.agency.mtacontrol.security.VaultService;
import com.agency.mtacontrol.ui.TableViewEnhancer;
import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.application.Platform;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Dashboard pane that displays all server DNS records (PTR, SPF, DKIM) from the vault.
 * Provides filtering, summary statistics, group coverage, and context-menu actions.
 */
public class ServerDnsRegistryPane extends VBox {

    private static final Logger log = LoggerFactory.getLogger(ServerDnsRegistryPane.class);
    private static final DateTimeFormatter TABLE_FMT = DateTimeFormatter.ofPattern("HH:mm dd/MM/yy")
            .withZone(ZoneId.systemDefault());

    // --- Dependencies ---
    private final VaultService vaultService;
    private List<com.agency.mtacontrol.model.IpAllocation> elasticIps;
    private List<com.agency.mtacontrol.model.Server> servers;

    // --- UI Components ---
    private final TableView<ServerDnsRecord> table;
    private final ObservableList<ServerDnsRecord> masterList = FXCollections.observableArrayList();
    private final FilteredList<ServerDnsRecord> filteredList = new FilteredList<>(masterList, r -> true);
    private final TextField searchField;
    private final ComboBox<String> statusFilter;
    private final MultiSelectChipPicker<String> domainFilter = new MultiSelectChipPicker<>();
    private Label subtitleLabel;

    // Stat card labels
    private final Label totalRecordsValue = new Label("0");
    private final Label activePtrValue = new Label("0");
    private final Label activeSpfValue = new Label("0");
    private final Label activeDkimValue = new Label("0");
    private final Label staleRecordsValue = new Label("0");

    // Group summary
    private final FlowPane groupSummaryFlow = new FlowPane();

    // ==================== Constructor ====================

    public ServerDnsRegistryPane(VaultService vaultService) {
        this(vaultService, null, null);
    }

    public ServerDnsRegistryPane(VaultService vaultService,
                                  List<com.agency.mtacontrol.model.IpAllocation> elasticIps,
                                  List<com.agency.mtacontrol.model.Server> servers) {
        this.vaultService = Objects.requireNonNull(vaultService, "vaultService must not be null");
        this.elasticIps = elasticIps != null ? new ArrayList<>(elasticIps) : new ArrayList<>();
        this.servers = servers != null ? new ArrayList<>(servers) : new ArrayList<>();

        setSpacing(0);
        getStyleClass().add("bg-primary");

        // --- Header ---
        HBox header = buildHeader();

        // --- Summary stat cards ---
        FlowPane statsPane = buildStatCards();

        // --- Filter bar ---
        searchField = new TextField();
        statusFilter = new ComboBox<>();
        HBox filterBar = buildFilterBar();

        // --- Table ---
        table = new TableView<>(filteredList);
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        table.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-border-color: " + AppTheme.border() + ";");
        table.setFixedCellSize(AppTheme.HEIGHT_TABLE_ROW_COMPACT);
        table.setPlaceholder(buildEmptyPlaceholder());
        buildColumns();
        buildContextMenu();
        VBox.setVgrow(table, Priority.ALWAYS);

        // --- Enhanced table toolbar (column toggle + CSV export + row count) ---
        TableViewEnhancer<ServerDnsRecord> tableEnhancer = new TableViewEnhancer<>(table);
        HBox tableToolbar = tableEnhancer.buildToolbar();

        // --- Group summary ---
        VBox groupSection = buildGroupSummarySection();

        // --- Batch operations toolbar (shown when multiple rows selected) ---
        HBox batchToolbar = buildBatchToolbar();
        batchToolbar.setVisible(false);
        batchToolbar.setManaged(false);
        table.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        table.getSelectionModel().getSelectedItems().addListener(
                (javafx.collections.ListChangeListener<ServerDnsRecord>) c -> {
                    int sel = table.getSelectionModel().getSelectedItems().size();
                    batchToolbar.setVisible(sel > 1);
                    batchToolbar.setManaged(sel > 1);
                });

        getChildren().addAll(header, statsPane, filterBar, batchToolbar, tableToolbar, table, groupSection);

        // Staggered fade-in entrance
        com.agency.mtacontrol.ui.PageTransitions.staggerFadeIn(50, header, statsPane, filterBar, table, groupSection).play();

        // --- Listeners ---
        searchField.textProperty().addListener((obs, o, n) -> applyFilters());
        statusFilter.setOnAction(e -> applyFilters());

        // --- Keyboard shortcuts ---
        setOnKeyPressed(event -> {
            if (event.isControlDown()) {
                switch (event.getCode()) {
                    case C -> { // Ctrl+C: copy selected IP
                        ServerDnsRecord sel = getSelectedRecord();
                        if (sel != null && sel.getPublicIp() != null) {
                            copyText(sel.getPublicIp(), "IP");
                            ToastNotification.info("Copied IP: " + sel.getPublicIp());
                        }
                    }
                    case F -> { searchField.requestFocus(); event.consume(); } // Ctrl+F: focus search
                    default -> {}
                }
            } else {
                switch (event.getCode()) {
                    case F5 -> refresh(); // F5: refresh
                    case DELETE -> { // Delete: mark stale
                        ServerDnsRecord sel = getSelectedRecord();
                        if (sel != null) {
                            sel.setStatus(DnsRecordStatus.STALE);
                            sel.setLastUpdatedAt(Instant.now());
                            saveAndRefresh();
                            ToastNotification.info("Marked as stale: " + safe(sel.getServerName()));
                        }
                    }
                    case ENTER -> showRecordDetails() // Enter: view details
                    ;
                    default -> {}
                }
            }
        });
        setFocusTraversable(true);

        // Initial load
        refresh();
    }

    private HBox buildBatchToolbar() {
        HBox toolbar = new HBox(AppTheme.SPACING_SM);
        toolbar.setAlignment(Pos.CENTER_LEFT);
        toolbar.setPadding(new Insets(AppTheme.SPACING_SM, AppTheme.SPACING_XL, AppTheme.SPACING_SM, AppTheme.SPACING_XL));
        toolbar.setStyle("-fx-background-color: " + AppTheme.PRIMARY + "15; -fx-border-color: " + AppTheme.PRIMARY + "44; -fx-border-width: 1 0;");

        Label selLabel = new Label("Batch:");
        selLabel.setStyle(String.format("-fx-font-size: %.0fpx; -fx-font-weight: 600; -fx-text-fill: %s;",
                AppTheme.FONT_SM, AppTheme.PRIMARY));

        Button copyAllIps = new Button("Copy IPs");
        copyAllIps.setStyle("-fx-background-color: " + AppTheme.PRIMARY + "; -fx-text-fill: white; " +
                "-fx-font-size: 11px; -fx-padding: 4 10; -fx-background-radius: 4; -fx-cursor: hand;");
        copyAllIps.setOnAction(e -> {
            String ips = table.getSelectionModel().getSelectedItems().stream()
                    .map(r -> r.getPublicIp() != null ? r.getPublicIp() : "")
                    .filter(ip -> !ip.isEmpty())
                    .collect(Collectors.joining("\n"));
            copyText(ips, "IPs");
            ToastNotification.success("Copied " + table.getSelectionModel().getSelectedItems().size() + " IPs");
        });

        Button copyAllPtrs = new Button("Copy PTR Hostnames");
        copyAllPtrs.setStyle("-fx-background-color: " + AppTheme.SUCCESS + "; -fx-text-fill: white; " +
                "-fx-font-size: 11px; -fx-padding: 4 10; -fx-background-radius: 4; -fx-cursor: hand;");
        copyAllPtrs.setOnAction(e -> {
            String ptrs = table.getSelectionModel().getSelectedItems().stream()
                    .filter(ServerDnsRecord::hasPtr)
                    .map(ServerDnsRecord::getPtrHostname)
                    .collect(Collectors.joining("\n"));
            if (!ptrs.isEmpty()) { copyText(ptrs, "PTR hostnames"); ToastNotification.success("Copied PTR hostnames"); }
        });

        Button markAllStale = new Button("Mark Stale");
        markAllStale.setStyle("-fx-background-color: " + AppTheme.WARNING + "; -fx-text-fill: white; " +
                "-fx-font-size: 11px; -fx-padding: 4 10; -fx-background-radius: 4; -fx-cursor: hand;");
        PermissionGuard.guard(markAllStale, Permission.DNS_MANAGE, "mark DNS records stale", () -> {
            int count = 0;
            for (ServerDnsRecord r : table.getSelectionModel().getSelectedItems()) {
                r.setStatus(DnsRecordStatus.STALE);
                r.setLastUpdatedAt(Instant.now());
                count++;
            }
            saveAndRefresh();
            ToastNotification.info("Marked " + count + " records as stale");
        });

        Button deleteAll = new Button("Delete Selected");
        deleteAll.setStyle("-fx-background-color: " + AppTheme.DANGER + "; -fx-text-fill: white; " +
                "-fx-font-size: 11px; -fx-padding: 4 10; -fx-background-radius: 4; -fx-cursor: hand;");
        deleteAll.setOnAction(e -> {
            int count = table.getSelectionModel().getSelectedItems().size();
            Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
            confirm.setTitle("Delete Records");
            confirm.setHeaderText("Delete " + count + " record(s)?");
            confirm.showAndWait().ifPresent(r -> {
                if (r == ButtonType.OK) {
                    for (ServerDnsRecord rec : new ArrayList<>(table.getSelectionModel().getSelectedItems())) {
                        rec.setStatus(DnsRecordStatus.REMOVED);
                        rec.setLastUpdatedAt(Instant.now());
                    }
                    saveAndRefresh();
                    ToastNotification.info("Deleted " + count + " records");
                }
            });
        });

        toolbar.getChildren().addAll(selLabel, copyAllIps, copyAllPtrs, markAllStale, deleteAll);
        return toolbar;
    }

    // ==================== Header ====================

    private HBox buildHeader() {
        FontIcon headerIcon = new FontIcon(FontAwesomeSolid.GLOBE);
        headerIcon.setIconSize(AppTheme.ICON_LG);
        headerIcon.setIconColor(AppTheme.color(AppTheme.PRIMARY));

        Label titleLabel = new Label("Server DNS Registry");
        titleLabel.getStyleClass().add("label-title");

        subtitleLabel = new Label("Track DNS records across all servers");
        subtitleLabel.getStyleClass().add("label-caption");

        HBox titleRow = new HBox(AppTheme.SPACING_SM, headerIcon, titleLabel);
        titleRow.setAlignment(Pos.CENTER_LEFT);

        VBox headerText = new VBox(AppTheme.SPACING_XXS, titleRow, subtitleLabel);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button scanAwsBtn = new Button("Scan from AWS");
        FontIcon scanIcon = new FontIcon(FontAwesomeSolid.CLOUD_DOWNLOAD_ALT);
        scanIcon.setIconSize(AppTheme.ICON_SM);
        scanIcon.setIconColor(Color.WHITE);
        scanAwsBtn.setGraphic(scanIcon);
        scanAwsBtn.getStyleClass().addAll("button", "button-warning");
        scanAwsBtn.setTooltip(new Tooltip("Import existing PTR records from AWS Elastic IPs"));
        PermissionGuard.guard(scanAwsBtn, Permission.DNS_MANAGE, "scan AWS PTR records", () -> scanFromAws());

        Button nameGenBtn = new Button("Name Generator");
        FontIcon nameGenIcon = new FontIcon(FontAwesomeSolid.DICE);
        nameGenIcon.setIconSize(AppTheme.ICON_SM);
        nameGenIcon.setIconColor(Color.WHITE);
        nameGenBtn.setGraphic(nameGenIcon);
        nameGenBtn.getStyleClass().addAll("button", "button-accent");
        nameGenBtn.setOnAction(e -> {
            new RandomNameGeneratorDialog(vaultService).showAndWait();
            refresh(); // Refresh in case registry changed
        });

        Button exportBtn = new Button("Export CSV");
        FontIcon exportIcon = new FontIcon(FontAwesomeSolid.FILE_EXPORT);
        exportIcon.setIconSize(AppTheme.ICON_SM);
        exportIcon.setIconColor(Color.WHITE);
        exportBtn.setGraphic(exportIcon);
        AppTheme.styleButton(exportBtn, AppTheme.ButtonType.SECONDARY);
        PermissionGuard.guard(exportBtn, Permission.CREDENTIALS_EXPORT, "export DNS records", () -> exportToCsv());

        Button refreshBtn = new Button("Refresh");
        FontIcon refreshIcon = new FontIcon(FontAwesomeSolid.SYNC_ALT);
        refreshIcon.setIconSize(AppTheme.ICON_SM);
        refreshIcon.setIconColor(Color.WHITE);
        refreshBtn.setGraphic(refreshIcon);
        AppTheme.styleButton(refreshBtn, AppTheme.ButtonType.PRIMARY);
        refreshBtn.setOnAction(e -> refresh());

        HBox header = new HBox(AppTheme.SPACING_SM, headerText, spacer, scanAwsBtn, nameGenBtn, exportBtn, refreshBtn);
        header.setAlignment(Pos.CENTER_LEFT);
        header.setPadding(new Insets(AppTheme.SPACING_LG, AppTheme.SPACING_XL, AppTheme.SPACING_MD, AppTheme.SPACING_XL));
        header.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-border-color: " + AppTheme.border() + "; -fx-border-width: 0 0 1 0;");
        return header;
    }

    // ==================== Stat Cards ====================

    private FlowPane buildStatCards() {
        FlowPane flow = new FlowPane();
        flow.setHgap(AppTheme.SPACING_MD);
        flow.setVgap(AppTheme.SPACING_MD);
        flow.setPadding(new Insets(AppTheme.SPACING_LG, AppTheme.SPACING_XL, AppTheme.SPACING_MD, AppTheme.SPACING_XL));
        flow.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-border-color: " + AppTheme.border() + "; -fx-border-width: 0 0 1 0;");

        flow.getChildren().addAll(
                buildStatCard("Total Records", totalRecordsValue, FontAwesomeSolid.DATABASE, AppTheme.PRIMARY),
                buildStatCard("Active PTR", activePtrValue, FontAwesomeSolid.MAP_MARKER_ALT, AppTheme.SUCCESS),
                buildStatCard("Active SPF", activeSpfValue, FontAwesomeSolid.SHIELD_ALT, AppTheme.INFO),
                buildStatCard("Active DKIM", activeDkimValue, FontAwesomeSolid.KEY, AppTheme.ACCENT),
                buildStatCard("Stale Records", staleRecordsValue, FontAwesomeSolid.EXCLAMATION_TRIANGLE, AppTheme.WARNING)
        );
        return flow;
    }

    private VBox buildStatCard(String title, Label valueLabel, FontAwesomeSolid icon, String accentColor) {
        FontIcon cardIcon = new FontIcon(icon);
        cardIcon.setIconSize(AppTheme.ICON_LG);
        cardIcon.setIconColor(AppTheme.color(accentColor));

        valueLabel.setStyle(String.format(
                "-fx-font-size: %.0fpx; -fx-font-weight: %s; -fx-text-fill: %s;",
                AppTheme.FONT_XXL, AppTheme.FONT_WEIGHT_BOLD, AppTheme.textPrimary()));

        Label titleLabel = new Label(title);
        titleLabel.getStyleClass().add("label-caption");

        VBox textBox = new VBox(AppTheme.SPACING_XXS, valueLabel, titleLabel);

        HBox content = new HBox(AppTheme.SPACING_MD, cardIcon, textBox);
        content.setAlignment(Pos.CENTER_LEFT);

        VBox card = new VBox(content);
        card.setPadding(new Insets(AppTheme.SPACING_MD, AppTheme.SPACING_LG, AppTheme.SPACING_MD, AppTheme.SPACING_LG));
        card.setStyle(String.format(
                "-fx-background-color: %s; -fx-background-radius: %.0fpx; " +
                "-fx-border-color: %s; -fx-border-radius: %.0fpx; -fx-effect: %s;",
                AppTheme.surface(), AppTheme.RADIUS_LG,
                AppTheme.border(), AppTheme.RADIUS_LG, AppTheme.SHADOW_XS));
        card.setPrefWidth(180);
        card.setMinWidth(160);
        return card;
    }

    // ==================== Filter Bar ====================

    private HBox buildFilterBar() {
        FontIcon searchIcon = new FontIcon(FontAwesomeSolid.SEARCH);
        searchIcon.setIconSize(AppTheme.ICON_SM);
        searchIcon.setIconColor(AppTheme.color(AppTheme.textTertiary()));

        searchField.setPromptText("Search by server, IP, hostname...");
        searchField.getStyleClass().add("styled-input");
        searchField.setPrefWidth(280);

        statusFilter.setItems(FXCollections.observableArrayList("All", "Active", "Stale", "Pending"));
        statusFilter.setValue("All");
        statusFilter.getStyleClass().add("styled-input");
        statusFilter.setPrefWidth(120);

        Label filterLabel = new Label("Status");
        filterLabel.getStyleClass().add("label-field");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Label countLabel = new Label();
        countLabel.getStyleClass().add("label-caption");
        filteredList.addListener((javafx.collections.ListChangeListener<ServerDnsRecord>) c ->
                countLabel.setText("Showing " + filteredList.size() + " of " + masterList.size() + " records"));

        // Domain chip picker — lets users narrow the table to one or more PTR domains.
        // Available domains are populated from masterList after each load.
        domainFilter.setPrefWidth(260);
        domainFilter.setOnChange(selected -> applyFilters());
        Label domainLbl = new Label("Domains");
        domainLbl.getStyleClass().add("label-field");

        HBox bar = new HBox(AppTheme.SPACING_SM,
                searchIcon, searchField, filterLabel, statusFilter,
                domainLbl, domainFilter, spacer, countLabel);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.setPadding(new Insets(AppTheme.SPACING_MD, AppTheme.SPACING_XL, AppTheme.SPACING_MD, AppTheme.SPACING_XL));
        bar.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-border-color: " + AppTheme.border() + "; -fx-border-width: 0 0 1 0;");
        return bar;
    }

    // ==================== Table Columns ====================

    @SuppressWarnings("unchecked")
    private void buildColumns() {
        // Server Name (bold)
        TableColumn<ServerDnsRecord, ServerDnsRecord> nameCol = new TableColumn<>("Server Name");
        nameCol.setCellValueFactory(cd -> new SimpleObjectProperty<>(cd.getValue()));
        nameCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(ServerDnsRecord item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) { setGraphic(null); return; }
                Label label = new Label(safe(item.getServerName()));
                label.setStyle(String.format("-fx-font-size: %.0fpx; -fx-font-weight: %s; -fx-text-fill: %s;",
                        AppTheme.FONT_MD, AppTheme.FONT_WEIGHT_SEMIBOLD, AppTheme.textPrimary()));
                setGraphic(label);
            }
        });
        nameCol.setPrefWidth(140);
        nameCol.setMinWidth(100);

        // Public IP (monospace)
        TableColumn<ServerDnsRecord, ServerDnsRecord> ipCol = new TableColumn<>("Public IP");
        ipCol.setCellValueFactory(cd -> new SimpleObjectProperty<>(cd.getValue()));
        ipCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(ServerDnsRecord item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) { setGraphic(null); return; }
                Label label = new Label(safe(item.getPublicIp()));
                label.setStyle(String.format(
                        "-fx-font-family: 'Consolas', 'SF Mono', 'DejaVu Sans Mono', 'Liberation Mono', monospace; -fx-font-size: %.0fpx; -fx-text-fill: %s;",
                        AppTheme.FONT_SM, AppTheme.textSecondary()));
                setGraphic(label);
            }
        });
        ipCol.setPrefWidth(130);
        ipCol.setMinWidth(100);

        // PTR Hostname (with colored dot)
        TableColumn<ServerDnsRecord, ServerDnsRecord> ptrCol = new TableColumn<>("PTR Hostname");
        ptrCol.setCellValueFactory(cd -> new SimpleObjectProperty<>(cd.getValue()));
        ptrCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(ServerDnsRecord item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) { setGraphic(null); return; }
                FontIcon dot = new FontIcon(FontAwesomeSolid.CIRCLE);
                dot.setIconSize(8);
                dot.setIconColor(item.hasPtr()
                        ? AppTheme.color(AppTheme.SUCCESS)
                        : AppTheme.color(AppTheme.NEUTRAL_LIGHT));
                Label label = new Label(item.hasPtr() ? item.getPtrHostname() : "--");
                label.setStyle(String.format("-fx-font-size: %.0fpx; -fx-text-fill: %s;",
                        AppTheme.FONT_SM, item.hasPtr() ? AppTheme.textPrimary() : AppTheme.textTertiary()));
                HBox box = new HBox(AppTheme.SPACING_XS, dot, label);
                box.setAlignment(Pos.CENTER_LEFT);
                setGraphic(box);
            }
        });
        ptrCol.setPrefWidth(180);
        ptrCol.setMinWidth(120);

        // PTR Domain
        TableColumn<ServerDnsRecord, String> ptrDomainCol = new TableColumn<>("PTR Domain");
        ptrDomainCol.setCellValueFactory(cd -> new SimpleStringProperty(safe(cd.getValue().getPtrDomain())));
        ptrDomainCol.setPrefWidth(140);
        ptrDomainCol.setMinWidth(90);

        // SPF Group
        TableColumn<ServerDnsRecord, String> spfGroupCol = new TableColumn<>("SPF Group");
        spfGroupCol.setCellValueFactory(cd -> new SimpleStringProperty(safe(cd.getValue().getSpfGroupName())));
        spfGroupCol.setPrefWidth(80);
        spfGroupCol.setMinWidth(60);

        // SPF Subdomain (the unique record name)
        TableColumn<ServerDnsRecord, String> spfSubCol = new TableColumn<>("SPF Record");
        spfSubCol.setCellValueFactory(cd -> new SimpleStringProperty(safe(cd.getValue().getSpfSubdomain())));
        spfSubCol.setPrefWidth(140);
        spfSubCol.setMinWidth(100);

        // SPF Domain (the full domain where TXT records live)
        TableColumn<ServerDnsRecord, ServerDnsRecord> spfDomainCol = new TableColumn<>("SPF Domain");
        spfDomainCol.setCellValueFactory(cd -> new SimpleObjectProperty<>(cd.getValue()));
        spfDomainCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(ServerDnsRecord item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null || item.getSpfDomain() == null || item.getSpfDomain().isBlank()) {
                    setGraphic(null); return;
                }
                // Show full SPF FQDN: subdomain.domain
                String fqdn = item.getSpfSubdomain() != null && !item.getSpfSubdomain().isBlank()
                        ? item.getSpfSubdomain() + "." + item.getSpfDomain()
                        : item.getSpfDomain();
                Label label = new Label(fqdn);
                label.setStyle(String.format(
                        "-fx-font-family: 'Consolas', 'SF Mono', 'DejaVu Sans Mono', 'Liberation Mono', monospace; -fx-font-size: %.0fpx; -fx-text-fill: %s;",
                        AppTheme.FONT_XS, AppTheme.INFO));
                label.setTooltip(new Tooltip("SPF TXT: " + fqdn + "\nDMARC: _dmarc." + fqdn +
                        "\nPolicy: " + safe(item.getSpfPolicy())));
                setGraphic(label);
            }
        });
        spfDomainCol.setPrefWidth(180);
        spfDomainCol.setMinWidth(120);

        // DNS Provider (for RDNS)
        TableColumn<ServerDnsRecord, String> dnsProviderCol = new TableColumn<>("DNS Provider");
        dnsProviderCol.setCellValueFactory(cd -> new SimpleStringProperty(safe(cd.getValue().getRdnsDnsProvider())));
        dnsProviderCol.setPrefWidth(90);
        dnsProviderCol.setMinWidth(70);

        // DKIM Selector + Domain
        TableColumn<ServerDnsRecord, ServerDnsRecord> dkimCol = new TableColumn<>("DKIM");
        dkimCol.setCellValueFactory(cd -> new SimpleObjectProperty<>(cd.getValue()));
        dkimCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(ServerDnsRecord item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null || !item.hasDkim()) {
                    setGraphic(null); setText("--");
                    setStyle("-fx-text-fill: " + AppTheme.textTertiary() + ";");
                    return;
                }
                String text = item.getDkimSelector();
                if (item.getDkimDomain() != null && !item.getDkimDomain().isBlank()) {
                    text += "._domainkey." + item.getDkimDomain();
                }
                Label label = new Label(text);
                label.setStyle(String.format("-fx-font-size: %.0fpx; -fx-text-fill: %s;",
                        AppTheme.FONT_XS, AppTheme.ACCENT));
                label.setTooltip(new Tooltip("DKIM: " + text));
                setGraphic(label);
                setText(null);
            }
        });
        dkimCol.setPrefWidth(160);
        dkimCol.setMinWidth(80);

        // Status (colored badge)
        TableColumn<ServerDnsRecord, ServerDnsRecord> statusCol = new TableColumn<>("Status");
        statusCol.setCellValueFactory(cd -> new SimpleObjectProperty<>(cd.getValue()));
        statusCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(ServerDnsRecord item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) { setGraphic(null); return; }
                DnsRecordStatus status = item.getStatus();
                String text = status.name();
                String badgeStyle = switch (status) {
                    case ACTIVE -> AppTheme.statusBadgeStyle(AppTheme.StatusType.SUCCESS);
                    case STALE -> AppTheme.statusBadgeStyle(AppTheme.StatusType.WARNING);
                    case PENDING -> AppTheme.statusBadgeStyle(AppTheme.StatusType.INFO);
                    case REMOVED -> AppTheme.statusBadgeStyle(AppTheme.StatusType.NEUTRAL);
                };
                Label badge = new Label(text);
                badge.setStyle(badgeStyle);
                setGraphic(badge);
            }
        });
        statusCol.setPrefWidth(90);
        statusCol.setMinWidth(70);

        // Last Updated
        TableColumn<ServerDnsRecord, String> updatedCol = new TableColumn<>("Last Updated");
        updatedCol.setCellValueFactory(cd -> {
            Instant ts = cd.getValue().getLastUpdatedAt();
            return new SimpleStringProperty(ts != null ? TABLE_FMT.format(ts) : "--");
        });
        updatedCol.setPrefWidth(120);
        updatedCol.setMinWidth(90);

        table.getColumns().addAll(nameCol, ipCol, ptrCol, ptrDomainCol, dnsProviderCol, spfGroupCol, spfSubCol, spfDomainCol, dkimCol, statusCol, updatedCol);

        // Enable sorting on all columns, default sort by Server Name
        for (var col : table.getColumns()) {
            col.setSortable(true);
        }
        table.getSortOrder().add(nameCol);
    }

    // ==================== Context Menu ====================

    private void buildContextMenu() {
        ContextMenu ctx = new ContextMenu();

        // Copy submenu with all fields
        Menu copyMenu = new Menu("Copy");
        copyMenu.setGraphic(createMenuIcon(FontAwesomeSolid.COPY));

        MenuItem copyIp = new MenuItem("Public IP");
        copyIp.setOnAction(e -> copyField(ServerDnsRecord::getPublicIp, "IP"));
        MenuItem copyPtr = new MenuItem("PTR Hostname");
        copyPtr.setOnAction(e -> copyField(ServerDnsRecord::getPtrHostname, "PTR hostname"));
        MenuItem copyPtrDomain = new MenuItem("PTR Domain");
        copyPtrDomain.setOnAction(e -> copyField(ServerDnsRecord::getPtrDomain, "PTR domain"));
        MenuItem copySpfRecord = new MenuItem("SPF Record Name");
        copySpfRecord.setOnAction(e -> copyField(ServerDnsRecord::getSpfSubdomain, "SPF record"));
        MenuItem copySpfDomain = new MenuItem("SPF Domain");
        copySpfDomain.setOnAction(e -> copyField(ServerDnsRecord::getSpfDomain, "SPF domain"));
        MenuItem copySpfFqdn = new MenuItem("SPF Full Domain (subdomain.domain)");
        copySpfFqdn.setOnAction(e -> {
            ServerDnsRecord r = getSelectedRecord();
            if (r != null && r.getSpfSubdomain() != null && r.getSpfDomain() != null) {
                copyText(r.getSpfSubdomain() + "." + r.getSpfDomain(), "SPF FQDN");
            }
        });
        MenuItem copyDkim = new MenuItem("DKIM Record");
        copyDkim.setOnAction(e -> {
            ServerDnsRecord r = getSelectedRecord();
            if (r != null && r.getDkimSelector() != null) {
                String dkim = r.getDkimSelector();
                if (r.getDkimDomain() != null) dkim += "._domainkey." + r.getDkimDomain();
                copyText(dkim, "DKIM record");
            }
        });
        MenuItem copyAllFields = new MenuItem("All Record Info");
        copyAllFields.setOnAction(e -> copyRecordSummary());

        copyMenu.getItems().addAll(copyIp, copyPtr, copyPtrDomain, new SeparatorMenuItem(),
                copySpfRecord, copySpfDomain, copySpfFqdn, new SeparatorMenuItem(),
                copyDkim, new SeparatorMenuItem(), copyAllFields);

        // View details
        MenuItem viewDetails = new MenuItem("View Details");
        viewDetails.setGraphic(createMenuIcon(FontAwesomeSolid.INFO_CIRCLE));
        viewDetails.setOnAction(e -> showRecordDetails());

        // Copy all visible records (bulk)
        MenuItem copyAllVisible = new MenuItem("Copy All Visible Records");
        copyAllVisible.setGraphic(createMenuIcon(FontAwesomeSolid.LIST));
        copyAllVisible.setOnAction(e -> copyAllVisibleRecords());

        // Mark stale / remove
        MenuItem markStale = new MenuItem("Mark as Stale");
        markStale.setGraphic(createMenuIcon(FontAwesomeSolid.EXCLAMATION_TRIANGLE));
        markStale.setOnAction(e -> {
            ServerDnsRecord r = getSelectedRecord();
            if (r != null) {
                r.setStatus(DnsRecordStatus.STALE);
                r.setLastUpdatedAt(Instant.now());
                saveAndRefresh();
            }
        });

        MenuItem removeRecord = com.agency.mtacontrol.ui.ContextMenuBuilder.makeDangerItem(
            "Remove Record", FontAwesomeSolid.TRASH_ALT, null);
        PermissionGuard.guard(removeRecord, Permission.DNS_MANAGE, "remove DNS record", () -> removeSelectedRecord());

        ctx.getItems().addAll(copyMenu, viewDetails, new SeparatorMenuItem(),
                copyAllVisible, new SeparatorMenuItem(), markStale, removeRecord);

        table.setContextMenu(ctx);

        // Double-click to show details
        table.setRowFactory(tv -> {
            TableRow<ServerDnsRecord> row = new TableRow<>();
            row.setOnMouseClicked(event -> {
                if (event.getClickCount() == 2 && !row.isEmpty()) {
                    showRecordDetails();
                }
            });
            return row;
        });
    }

    private FontIcon createMenuIcon(FontAwesomeSolid icon) {
        FontIcon fi = new FontIcon(icon);
        fi.setIconSize(AppTheme.ICON_SM);
        return fi;
    }

    private void copyField(java.util.function.Function<ServerDnsRecord, String> extractor, String fieldName) {
        ServerDnsRecord r = getSelectedRecord();
        if (r == null) return;
        String value = extractor.apply(r);
        if (value != null && !value.isBlank()) {
            copyText(value, fieldName);
        }
    }

    private void copyText(String text, String label) {
        ClipboardContent content = new ClipboardContent();
        content.putString(text);
        Clipboard.getSystemClipboard().setContent(content);
        ToastNotification.info("Copied " + label);
    }

    private void copyRecordSummary() {
        ServerDnsRecord r = getSelectedRecord();
        if (r == null) return;
        StringBuilder sb = new StringBuilder();
        sb.append("Server: ").append(safe(r.getServerName())).append("\n");
        sb.append("Public IP: ").append(safe(r.getPublicIp())).append("\n");
        if (r.hasPtr()) {
            sb.append("PTR Hostname: ").append(r.getPtrHostname()).append("\n");
            sb.append("PTR Domain: ").append(safe(r.getPtrDomain())).append("\n");
        }
        if (r.hasSpf()) {
            sb.append("SPF Group: ").append(safe(r.getSpfGroupName())).append("\n");
            sb.append("SPF Record: ").append(safe(r.getSpfSubdomain())).append("\n");
            sb.append("SPF Domain: ").append(safe(r.getSpfDomain())).append("\n");
            if (r.getSpfSubdomain() != null && r.getSpfDomain() != null) {
                sb.append("SPF FQDN: ").append(r.getSpfSubdomain()).append(".").append(r.getSpfDomain()).append("\n");
            }
            sb.append("SPF Policy: ").append(safe(r.getSpfPolicy())).append("\n");
            sb.append("DMARC Policy: ").append(safe(r.getDmarcPolicy())).append("\n");
        }
        if (r.hasDkim()) {
            sb.append("DKIM Selector: ").append(safe(r.getDkimSelector())).append("\n");
            sb.append("DKIM Domain: ").append(safe(r.getDkimDomain())).append("\n");
        }
        sb.append("DNS Provider: ").append(safe(r.getRdnsDnsProvider())).append("\n");
        sb.append("Status: ").append(r.getStatus().name()).append("\n");
        copyText(sb.toString(), "record summary");
    }

    private void copyAllVisibleRecords() {
        if (filteredList.isEmpty()) return;
        StringBuilder sb = new StringBuilder();
        sb.append("Server\tIP\tPTR Hostname\tPTR Domain\tSPF Group\tSPF Record\tSPF Domain\tDKIM\tStatus\n");
        for (ServerDnsRecord r : filteredList) {
            String spfFqdn = "";
            if (r.getSpfSubdomain() != null && r.getSpfDomain() != null) {
                spfFqdn = r.getSpfSubdomain() + "." + r.getSpfDomain();
            }
            sb.append(safe(r.getServerName())).append("\t");
            sb.append(safe(r.getPublicIp())).append("\t");
            sb.append(safe(r.getPtrHostname())).append("\t");
            sb.append(safe(r.getPtrDomain())).append("\t");
            sb.append(safe(r.getSpfGroupName())).append("\t");
            sb.append(safe(r.getSpfSubdomain())).append("\t");
            sb.append(spfFqdn).append("\t");
            sb.append(r.hasDkim() ? r.getDkimSelector() : "--").append("\t");
            sb.append(r.getStatus().name()).append("\n");
        }
        copyText(sb.toString(), filteredList.size() + " records");
    }

    private void showRecordDetails() {
        ServerDnsRecord r = getSelectedRecord();
        if (r == null) return;

        VBox content = new VBox(AppTheme.SPACING_SM);
        content.setPadding(new Insets(AppTheme.SPACING_MD));

        // Build detail rows
        addDetailRow(content, "Server", r.getServerName(), FontAwesomeSolid.SERVER);
        addDetailRow(content, "Public IP", r.getPublicIp(), FontAwesomeSolid.GLOBE);
        addDetailRow(content, "Private IP", r.getPrivateIp(), FontAwesomeSolid.LOCK);

        if (r.hasPtr()) {
            content.getChildren().add(buildSectionDivider("PTR / RDNS"));
            addDetailRow(content, "PTR Hostname", r.getPtrHostname(), FontAwesomeSolid.MAP_MARKER_ALT);
            addDetailRow(content, "PTR Domain", r.getPtrDomain(), FontAwesomeSolid.GLOBE_AMERICAS);
            addDetailRow(content, "PTR Pattern", r.getPtrPattern(), FontAwesomeSolid.CODE);
            addDetailRow(content, "RDNS Group", r.getRdnsGroupName(), FontAwesomeSolid.LAYER_GROUP);
        }

        if (r.hasSpf()) {
            content.getChildren().add(buildSectionDivider("SPF / DMARC"));
            addDetailRow(content, "SPF Group", r.getSpfGroupName(), FontAwesomeSolid.LAYER_GROUP);
            addDetailRow(content, "SPF Record", r.getSpfSubdomain(), FontAwesomeSolid.FILE_ALT);
            addDetailRow(content, "SPF Domain", r.getSpfDomain(), FontAwesomeSolid.GLOBE_AMERICAS);
            if (r.getSpfSubdomain() != null && r.getSpfDomain() != null) {
                addDetailRow(content, "SPF FQDN", r.getSpfSubdomain() + "." + r.getSpfDomain(), FontAwesomeSolid.LINK);
            }
            addDetailRow(content, "SPF Policy", r.getSpfPolicy(), FontAwesomeSolid.SHIELD_ALT);
            addDetailRow(content, "DMARC Policy", r.getDmarcPolicy(), FontAwesomeSolid.SHIELD_ALT);
        }

        if (r.hasDkim()) {
            content.getChildren().add(buildSectionDivider("DKIM"));
            addDetailRow(content, "DKIM Selector", r.getDkimSelector(), FontAwesomeSolid.KEY);
            addDetailRow(content, "DKIM Domain", r.getDkimDomain(), FontAwesomeSolid.GLOBE_AMERICAS);
        }

        content.getChildren().add(buildSectionDivider("Metadata"));
        addDetailRow(content, "DNS Provider", r.getRdnsDnsProvider(), FontAwesomeSolid.CLOUD);
        addDetailRow(content, "Status", r.getStatus().name(), FontAwesomeSolid.INFO_CIRCLE);
        addDetailRow(content, "Last Updated", r.getLastUpdatedAt() != null ? TABLE_FMT.format(r.getLastUpdatedAt()) : "--", FontAwesomeSolid.CLOCK);
        addDetailRow(content, "Created", r.getCreatedAt() != null ? TABLE_FMT.format(r.getCreatedAt()) : "--", FontAwesomeSolid.CALENDAR);

        // Copy All button
        Button copyAllBtn = new Button("Copy All Info");
        FontIcon copyIcon = new FontIcon(FontAwesomeSolid.CLIPBOARD);
        copyIcon.setIconSize(AppTheme.ICON_SM);
        copyIcon.setIconColor(Color.WHITE);
        copyAllBtn.setGraphic(copyIcon);
        AppTheme.styleButton(copyAllBtn, AppTheme.ButtonType.PRIMARY);
        copyAllBtn.setOnAction(ev -> copyRecordSummary());
        HBox btnRow = new HBox(copyAllBtn);
        btnRow.setAlignment(Pos.CENTER_LEFT);
        btnRow.setPadding(new Insets(AppTheme.SPACING_MD, 0, 0, 0));
        content.getChildren().add(btnRow);

        ScrollPane scroll = new ScrollPane(content);
        scroll.setFitToWidth(true);
        scroll.setPrefHeight(450);
        scroll.getStyleClass().add("scroll-transparent");

        Alert details = new Alert(Alert.AlertType.INFORMATION);
        details.setTitle("DNS Record Details");
        details.setHeaderText(safe(r.getServerName()) + " — " + safe(r.getPublicIp()));
        details.getDialogPane().setContent(scroll);
        details.getDialogPane().setPrefWidth(550);
        details.initOwner(getScene() != null ? getScene().getWindow() : null);
        details.showAndWait();
    }

    private void addDetailRow(VBox parent, String label, String value, FontAwesomeSolid icon) {
        if (value == null || value.isBlank()) return;

        FontIcon fi = new FontIcon(icon);
        fi.setIconSize(12);
        fi.setIconColor(AppTheme.color(AppTheme.textTertiary()));

        Label lbl = new Label(label + ":");
        lbl.setStyle(String.format("-fx-font-size: %.0fpx; -fx-text-fill: %s; -fx-font-weight: 600; -fx-min-width: 110;",
                AppTheme.FONT_SM, AppTheme.textSecondary()));

        Label val = new Label(value);
        val.setStyle(String.format("-fx-font-size: %.0fpx; -fx-text-fill: %s; -fx-font-family: monospace;",
                AppTheme.FONT_SM, AppTheme.textPrimary()));
        val.setWrapText(true);

        // Click to copy
        Button copyBtn = new Button();
        FontIcon cpIcon = new FontIcon(FontAwesomeSolid.COPY);
        cpIcon.setIconSize(10);
        cpIcon.setIconColor(AppTheme.color(AppTheme.textTertiary()));
        copyBtn.setGraphic(cpIcon);
        copyBtn.setStyle("-fx-background-color: transparent; -fx-cursor: hand; -fx-padding: 2;");
        copyBtn.setTooltip(new Tooltip("Copy " + label));
        copyBtn.setOnAction(ev -> copyText(value, label));

        HBox row = new HBox(AppTheme.SPACING_SM, fi, lbl, val, copyBtn);
        row.setAlignment(Pos.CENTER_LEFT);
        parent.getChildren().add(row);
    }

    private HBox buildSectionDivider(String title) {
        Label lbl = new Label(title);
        lbl.setStyle(String.format("-fx-font-size: %.0fpx; -fx-font-weight: 700; -fx-text-fill: %s;",
                AppTheme.FONT_SM, AppTheme.PRIMARY));
        Separator sep = new Separator();
        HBox.setHgrow(sep, Priority.ALWAYS);
        HBox divider = new HBox(AppTheme.SPACING_SM, lbl, sep);
        divider.setAlignment(Pos.CENTER_LEFT);
        divider.setPadding(new Insets(AppTheme.SPACING_SM, 0, 0, 0));
        return divider;
    }

    private void saveAndRefresh() {
        vaultService.saveCurrentVaultAsync();
        refresh();
    }

    // ==================== Group Summary Section ====================

    private VBox buildGroupSummarySection() {
        Label sectionTitle = new Label("Group Coverage Summary");
        sectionTitle.getStyleClass().add("label-subtitle");

        FontIcon groupIcon = new FontIcon(FontAwesomeSolid.LAYER_GROUP);
        groupIcon.setIconSize(AppTheme.ICON_BASE);
        groupIcon.setIconColor(AppTheme.color(AppTheme.ACCENT));

        HBox titleRow = new HBox(AppTheme.SPACING_SM, groupIcon, sectionTitle);
        titleRow.setAlignment(Pos.CENTER_LEFT);

        groupSummaryFlow.setHgap(AppTheme.SPACING_MD);
        groupSummaryFlow.setVgap(AppTheme.SPACING_MD);

        VBox section = new VBox(AppTheme.SPACING_MD, titleRow, groupSummaryFlow);
        section.setPadding(new Insets(AppTheme.SPACING_LG, AppTheme.SPACING_XL, AppTheme.SPACING_LG, AppTheme.SPACING_XL));
        section.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-border-color: " + AppTheme.border() + "; -fx-border-width: 1 0 0 0;");
        return section;
    }

    private VBox buildGroupCard(String groupName, long ptrCount, long spfCount, long dkimCount, long totalInGroup,
                                String ptrDomain, String spfDomain, String spfSubdomain, String dnsProvider) {
        Label nameLabel = new Label(groupName);
        nameLabel.setStyle(String.format("-fx-font-size: %.0fpx; -fx-font-weight: %s; -fx-text-fill: %s;",
                AppTheme.FONT_LG, AppTheme.FONT_WEIGHT_BOLD, AppTheme.textPrimary()));

        Label totalLabel = new Label(totalInGroup + " server" + (totalInGroup != 1 ? "s" : ""));
        totalLabel.getStyleClass().add("label-caption");

        HBox ptrRow = buildCoverageRow("PTR", ptrCount, totalInGroup, AppTheme.SUCCESS);
        HBox spfRow = buildCoverageRow("SPF", spfCount, totalInGroup, AppTheme.INFO);
        HBox dkimRow = buildCoverageRow("DKIM", dkimCount, totalInGroup, AppTheme.ACCENT);

        // Domain info labels
        VBox domainInfo = new VBox(2);
        if (ptrDomain != null) {
            Label ptrDomLabel = new Label("PTR: " + ptrDomain);
            ptrDomLabel.setStyle(String.format("-fx-font-size: %.0fpx; -fx-text-fill: %s; -fx-font-family: monospace;",
                    9.0, AppTheme.textTertiary()));
            domainInfo.getChildren().add(ptrDomLabel);
        }
        if (spfDomain != null) {
            String spfFull = spfSubdomain != null ? spfSubdomain + "." + spfDomain : spfDomain;
            Label spfDomLabel = new Label("SPF: " + spfFull);
            spfDomLabel.setStyle(String.format("-fx-font-size: %.0fpx; -fx-text-fill: %s; -fx-font-family: monospace;",
                    9.0, AppTheme.textTertiary()));
            domainInfo.getChildren().add(spfDomLabel);
        }
        if (dnsProvider != null) {
            Label provLabel = new Label("via " + dnsProvider);
            provLabel.setStyle(String.format("-fx-font-size: %.0fpx; -fx-text-fill: %s; -fx-font-style: italic;",
                    9.0, AppTheme.textTertiary()));
            domainInfo.getChildren().add(provLabel);
        }

        VBox card = new VBox(AppTheme.SPACING_SM, nameLabel, totalLabel, ptrRow, spfRow, dkimRow);
        if (!domainInfo.getChildren().isEmpty()) {
            card.getChildren().add(domainInfo);
        }
        card.setPadding(new Insets(AppTheme.SPACING_MD, AppTheme.SPACING_LG, AppTheme.SPACING_MD, AppTheme.SPACING_LG));
        card.setStyle(String.format(
                "-fx-background-color: %s; -fx-background-radius: %.0fpx; " +
                "-fx-border-color: %s; -fx-border-radius: %.0fpx; -fx-effect: %s;",
                AppTheme.surface(), AppTheme.RADIUS_LG,
                AppTheme.border(), AppTheme.RADIUS_LG, AppTheme.SHADOW_XS));
        card.setPrefWidth(200);
        card.setMinWidth(170);
        return card;
    }

    private HBox buildCoverageRow(String label, long count, long total, String color) {
        FontIcon dot = new FontIcon(FontAwesomeSolid.CIRCLE);
        dot.setIconSize(8);
        dot.setIconColor(count > 0 ? AppTheme.color(color) : AppTheme.color(AppTheme.NEUTRAL_LIGHT));

        Label text = new Label(String.format("%s: %d/%d", label, count, total));
        text.setStyle(String.format("-fx-font-size: %.0fpx; -fx-text-fill: %s;",
                AppTheme.FONT_SM, AppTheme.textSecondary()));

        HBox row = new HBox(AppTheme.SPACING_XS, dot, text);
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    // ==================== Empty Placeholder ====================

    private VBox buildEmptyPlaceholder() {
        FontIcon icon = new FontIcon(FontAwesomeSolid.GLOBE);
        icon.setIconSize(AppTheme.ICON_XXL);
        icon.setIconColor(AppTheme.color(AppTheme.textTertiary()));

        Label title = new Label("No DNS Records");
        title.getStyleClass().add("label-subtitle");

        Label desc = new Label("DNS records will appear here after running auto-config or adding servers.");
        desc.getStyleClass().add("label-caption");
        desc.setWrapText(true);

        VBox box = new VBox(AppTheme.SPACING_SM, icon, title, desc);
        box.setAlignment(Pos.CENTER);
        box.setPadding(new Insets(AppTheme.SPACING_XXXL));
        return box;
    }

    // ==================== Data Loading ====================

    /**
     * Reloads all DNS records from the vault and refreshes the UI.
     */
    public void refresh() {
        Vault vault = vaultService.getCurrentVault();
        if (vault == null) {
            Platform.runLater(() -> {
                masterList.clear();
                updateStats(Collections.emptyList());
                updateGroupSummary(Collections.emptyList());
                subtitleLabel.setText("No vault loaded");
            });
            return;
        }

        List<ServerDnsRecord> records = vault.getServerDnsRecords();
        if (records == null) {
            records = Collections.emptyList();
        }

        List<ServerDnsRecord> finalRecords = new ArrayList<>(records);
        Platform.runLater(() -> {
            masterList.setAll(finalRecords);
            updateStats(finalRecords);
            updateGroupSummary(finalRecords);
            subtitleLabel.setText("Track DNS records across all servers (" + finalRecords.size() + " total)");

            // Repopulate available domains for the chip picker from the current dataset.
            List<String> domains = finalRecords.stream()
                    .map(ServerDnsRecord::getPtrDomain)
                    .filter(d -> d != null && !d.isBlank())
                    .distinct()
                    .sorted()
                    .toList();
            domainFilter.setAvailable(domains);
        });
    }

    // ==================== Filtering ====================

    private void applyFilters() {
        String query = searchField.getText() != null ? searchField.getText().trim().toLowerCase() : "";
        String statusVal = statusFilter.getValue();
        java.util.Set<String> selectedDomains = new java.util.HashSet<>(domainFilter.getSelected());

        filteredList.setPredicate(record -> {
            if (record == null) return false;

            // Status filter
            if (statusVal != null && !"All".equals(statusVal)) {
                DnsRecordStatus required = switch (statusVal) {
                    case "Active" -> DnsRecordStatus.ACTIVE;
                    case "Stale" -> DnsRecordStatus.STALE;
                    case "Pending" -> DnsRecordStatus.PENDING;
                    default -> null;
                };
                if (required != null && record.getStatus() != required) {
                    return false;
                }
            }

            // Domain chip filter (OR across selected domains; empty set = no filter)
            if (!selectedDomains.isEmpty()) {
                if (record.getPtrDomain() == null || !selectedDomains.contains(record.getPtrDomain())) {
                    return false;
                }
            }

            // Search filter
            if (!query.isEmpty()) {
                return matchesSearch(record, query);
            }

            return true;
        });
    }

    private boolean matchesSearch(ServerDnsRecord record, String query) {
        return contains(record.getServerName(), query)
                || contains(record.getPublicIp(), query)
                || contains(record.getPtrHostname(), query)
                || contains(record.getPtrDomain(), query)
                || contains(record.getSpfGroupName(), query)
                || contains(record.getSpfSubdomain(), query)
                || contains(record.getDkimSelector(), query)
                || contains(record.getRdnsGroupName(), query);
    }

    private boolean contains(String value, String query) {
        return value != null && value.toLowerCase().contains(query);
    }

    // ==================== Stats ====================

    private void updateStats(List<ServerDnsRecord> records) {
        long total = records.size();
        long activePtr = records.stream().filter(r -> r.getStatus() == DnsRecordStatus.ACTIVE && r.hasPtr()).count();
        long activeSpf = records.stream().filter(r -> r.getStatus() == DnsRecordStatus.ACTIVE && r.hasSpf()).count();
        long activeDkim = records.stream().filter(r -> r.getStatus() == DnsRecordStatus.ACTIVE && r.hasDkim()).count();
        long stale = records.stream().filter(r -> r.getStatus() == DnsRecordStatus.STALE).count();

        totalRecordsValue.setText(String.valueOf(total));
        activePtrValue.setText(String.valueOf(activePtr));
        activeSpfValue.setText(String.valueOf(activeSpf));
        activeDkimValue.setText(String.valueOf(activeDkim));
        staleRecordsValue.setText(String.valueOf(stale));
    }

    // ==================== Group Summary ====================

    private void updateGroupSummary(List<ServerDnsRecord> records) {
        groupSummaryFlow.getChildren().clear();

        // Group by RDNS group name (or SPF group name as fallback)
        Map<String, List<ServerDnsRecord>> groups = records.stream()
                .filter(r -> r.getStatus() == DnsRecordStatus.ACTIVE)
                .collect(Collectors.groupingBy(r -> {
                    String group = r.getRdnsGroupName();
                    if (group == null || group.isBlank()) {
                        group = r.getSpfGroupName();
                    }
                    return group != null && !group.isBlank() ? group : "Ungrouped";
                }, TreeMap::new, Collectors.toList()));

        if (groups.isEmpty()) {
            Label empty = new Label("No active groups to display");
            empty.getStyleClass().add("label-caption");
            groupSummaryFlow.getChildren().add(empty);
            return;
        }

        for (Map.Entry<String, List<ServerDnsRecord>> entry : groups.entrySet()) {
            List<ServerDnsRecord> groupRecords = entry.getValue();
            long ptrCount = groupRecords.stream().filter(ServerDnsRecord::hasPtr).count();
            long spfCount = groupRecords.stream().filter(ServerDnsRecord::hasSpf).count();
            long dkimCount = groupRecords.stream().filter(ServerDnsRecord::hasDkim).count();

            // Find the domain used by this group
            String ptrDomain = groupRecords.stream().map(ServerDnsRecord::getPtrDomain)
                    .filter(d -> d != null && !d.isBlank()).findFirst().orElse(null);
            String spfDomain = groupRecords.stream().map(ServerDnsRecord::getSpfDomain)
                    .filter(d -> d != null && !d.isBlank()).findFirst().orElse(null);
            String spfSub = groupRecords.stream().map(ServerDnsRecord::getSpfSubdomain)
                    .filter(d -> d != null && !d.isBlank()).findFirst().orElse(null);
            String dnsProvider = groupRecords.stream().map(ServerDnsRecord::getRdnsDnsProvider)
                    .filter(d -> d != null && !d.isBlank()).findFirst().orElse(null);

            groupSummaryFlow.getChildren().add(
                    buildGroupCard(entry.getKey(), ptrCount, spfCount, dkimCount, groupRecords.size(),
                            ptrDomain, spfDomain, spfSub, dnsProvider));
        }
    }

    // ==================== Actions ====================

    private ServerDnsRecord getSelectedRecord() {
        return table.getSelectionModel().getSelectedItem();
    }

    private void removeSelectedRecord() {
        ServerDnsRecord record = getSelectedRecord();
        if (record == null) return;

        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
        confirm.setTitle("Remove DNS Record");
        confirm.setHeaderText("Remove record for " + safe(record.getServerName()) + "?");
        confirm.setContentText("This will mark the record as REMOVED. Public IP: " + safe(record.getPublicIp()));

        confirm.showAndWait().ifPresent(response -> {
            if (response == ButtonType.OK) {
                Vault vault = vaultService.getCurrentVault();
                if (vault == null) return;

                record.setStatus(DnsRecordStatus.REMOVED);
                record.setLastUpdatedAt(Instant.now());

                try {
                    vaultService.saveCurrentVaultAsync();
                    log.info("Removed DNS record for server={} ip={}", record.getServerName(), record.getPublicIp());
                } catch (Exception ex) {
                    log.error("Failed to save vault after removing DNS record", ex);
                }

                refresh();
            }
        });
    }

    // ==================== Scan from AWS ====================

    /**
     * Scan existing Elastic IPs from AWS and import their PTR records into the DNS Registry.
     * Uses cached elastic IPs and servers passed from MainController.
     */
    private void scanFromAws() {
        if (elasticIps == null || elasticIps.isEmpty()) {
            ToastNotification.warning("No Elastic IPs available. Refresh EC2 instances first.");
            return;
        }

        // Count IPs with existing PTR records
        long withPtr = elasticIps.stream()
                .filter(ip -> ip.getReverseDnsRecord() != null && !ip.getReverseDnsRecord().isEmpty())
                .count();

        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
        confirm.setTitle("Scan from AWS");
        confirm.setHeaderText("Import " + elasticIps.size() + " Elastic IPs (" + withPtr + " with PTR records)?");
        confirm.setContentText("This will create DNS Registry entries for all Elastic IPs.\n" +
                "Existing registry entries will be updated, not duplicated.");
        confirm.initOwner(getScene() != null ? getScene().getWindow() : null);
        confirm.showAndWait().ifPresent(r -> {
            if (r != ButtonType.OK) return;

            com.agency.mtacontrol.model.Vault vault = vaultService.getCurrentVault();
            if (vault == null) return;

            int imported = 0;
            int updated = 0;

            for (com.agency.mtacontrol.model.IpAllocation ip : elasticIps) {
                if (ip.getPublicIp() == null) continue;

                // Find which server owns this IP
                String serverId = ip.getInstanceId();
                String serverName = null;
                if (servers != null && serverId != null) {
                    for (com.agency.mtacontrol.model.Server s : servers) {
                        if (serverId.equals(s.getId())) {
                            serverName = s.getDisplayName();
                            break;
                        }
                    }
                }

                // Check if registry entry already exists
                ServerDnsRecord existing = vault.findDnsRecordByIp(ip.getPublicIp());
                if (existing != null) {
                    // Update PTR if AWS has one and record doesn't
                    String awsPtr = ip.getReverseDnsRecord();
                    if (awsPtr != null && !awsPtr.isEmpty() && !existing.hasPtr()) {
                        existing.setPtrHostname(awsPtr);
                        int dot = awsPtr.indexOf('.');
                        if (dot > 0) existing.setPtrDomain(awsPtr.substring(dot + 1));
                        existing.setLastUpdatedAt(Instant.now());
                        updated++;
                    }
                    // Update server name if missing
                    if (existing.getServerName() == null && serverName != null) {
                        existing.setServerName(serverName);
                    }
                    if (existing.getServerId() == null && serverId != null) {
                        existing.setServerId(serverId);
                    }
                } else {
                    // Create new entry
                    ServerDnsRecord record = new ServerDnsRecord(serverId, serverName, ip.getPublicIp(), null);
                    String awsPtr = ip.getReverseDnsRecord();
                    if (awsPtr != null && !awsPtr.isEmpty()) {
                        record.setPtrHostname(awsPtr);
                        int dot = awsPtr.indexOf('.');
                        if (dot > 0) record.setPtrDomain(awsPtr.substring(dot + 1));
                    }
                    record.setStatus(ServerDnsRecord.DnsRecordStatus.ACTIVE);
                    vault.addServerDnsRecord(record);
                    imported++;
                }
            }

            try {
                vaultService.saveCurrentVaultAsync();
            } catch (Exception ex) {
                log.error("Failed to save vault after AWS scan", ex);
                ToastNotification.error("Failed to save: " + ex.getMessage());
                return;
            }

            refresh();
            ToastNotification.success("AWS scan complete — " + imported + " imported, " + updated + " updated");
            log.info("AWS scan: {} imported, {} updated from {} Elastic IPs", imported, updated, elasticIps.size());
        });
    }

    // ==================== Export ====================

    private void exportToCsv() {
        if (filteredList.isEmpty()) return;

        javafx.stage.FileChooser fc = new javafx.stage.FileChooser();
        fc.setTitle("Export DNS Registry");
        fc.setInitialFileName("dns-registry-" +
                java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")) + ".csv");
        fc.getExtensionFilters().add(new javafx.stage.FileChooser.ExtensionFilter("CSV Files", "*.csv"));

        java.io.File file = fc.showSaveDialog(getScene() != null ? getScene().getWindow() : null);
        if (file == null) return;

        try (java.io.PrintWriter writer = new java.io.PrintWriter(new java.io.FileWriter(file))) {
            writer.println("Server Name,Public IP,PTR Hostname,PTR Domain,DNS Provider,SPF Group,SPF Subdomain,SPF Domain,SPF FQDN,SPF Policy,DMARC Policy,DKIM Selector,DKIM Domain,Status,Last Updated");
            for (ServerDnsRecord r : filteredList) {
                String spfFqdn = "";
                if (r.getSpfSubdomain() != null && r.getSpfDomain() != null) {
                    spfFqdn = r.getSpfSubdomain() + "." + r.getSpfDomain();
                }
                writer.println(String.join(",",
                        csvEsc(r.getServerName()), csvEsc(r.getPublicIp()),
                        csvEsc(r.getPtrHostname()), csvEsc(r.getPtrDomain()), csvEsc(r.getRdnsDnsProvider()),
                        csvEsc(r.getSpfGroupName()), csvEsc(r.getSpfSubdomain()), csvEsc(r.getSpfDomain()),
                        csvEsc(spfFqdn), csvEsc(r.getSpfPolicy()), csvEsc(r.getDmarcPolicy()),
                        csvEsc(r.getDkimSelector()), csvEsc(r.getDkimDomain()),
                        r.getStatus().name(),
                        r.getLastUpdatedAt() != null ? TABLE_FMT.format(r.getLastUpdatedAt()) : ""));
            }
            log.info("Exported {} DNS records to {}", filteredList.size(), file.getName());
        } catch (Exception ex) {
            log.error("Failed to export DNS registry", ex);
        }
    }

    private String csvEsc(String v) {
        if (v == null) return "";
        if (v.contains(",") || v.contains("\"") || v.contains("\n")) return "\"" + v.replace("\"", "\"\"") + "\"";
        return v;
    }

    // ==================== Utilities ====================

    private static String safe(String value) {
        return value != null ? value : "--";
    }
}
