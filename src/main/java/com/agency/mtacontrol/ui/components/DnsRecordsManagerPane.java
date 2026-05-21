package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.security.VaultService;
import com.agency.mtacontrol.service.OperationManager;
import com.agency.mtacontrol.service.OperationManager.OperationType;
import com.agency.mtacontrol.service.dns.DnsAuditService;
import com.agency.mtacontrol.service.dns.DnsProviderCapability;
import com.agency.mtacontrol.service.dns.DnsRecordService;
import com.agency.mtacontrol.service.dns.UnifiedDnsRecord;
import com.agency.mtacontrol.ui.TableViewStyler;
import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.application.Platform;
import javafx.beans.property.SimpleBooleanProperty;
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
import javafx.scene.input.MouseButton;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.stage.FileChooser;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

/**
 * Professional DNS Records Manager pane with 3-panel layout:
 * - Left sidebar: providers grouped with collapsible domain sections and search
 * - Right panel: toolbar + search/filter + records table + status bar
 *
 * Replaces the old inline buildDnsRecordsPane() from MainController.
 */
public class DnsRecordsManagerPane extends VBox {

    private static final Logger log = LoggerFactory.getLogger(DnsRecordsManagerPane.class);

    // ==================== Inner Classes ====================

    static class ProviderGroup {
        String providerName;
        String iconColor;
        FontAwesomeSolid icon;
        List<DomainEntry> domains = new ArrayList<>();
        boolean expanded = true;
    }

    static class DomainEntry {
        DnsRecordService.ProviderInfo providerInfo;
        String domain;
        int recordCount;
        boolean loaded;

        DomainEntry(DnsRecordService.ProviderInfo providerInfo) {
            this.providerInfo = providerInfo;
            this.domain = providerInfo.domain != null ? providerInfo.domain : "(unresolved)";
        }
    }

    // ==================== Fields ====================

    private final DnsRecordService recordService;

    // Data
    private final List<ProviderGroup> providerGroups = new ArrayList<>();
    private DomainEntry selectedDomain;
    private final ObservableList<UnifiedDnsRecord> allRecords = FXCollections.observableArrayList();
    private final FilteredList<UnifiedDnsRecord> filteredRecords = new FilteredList<>(allRecords, r -> true);

    // Selection tracking (class-level so all handlers can access)
    private final Set<UnifiedDnsRecord> selectedRecords = new HashSet<>();

    // Sidebar
    private VBox sidebarContent;
    private TextField domainSearchField;

    // Records panel
    private StackPane recordsStack;
    private TableView<UnifiedDnsRecord> recordsTable;
    private Label statusLabel;
    private Button addBtn, deleteSelectedBtn;

    // Filter controls
    private ComboBox<String> typeFilter;
    private TextField searchField;

    // ==================== Constructor ====================

    public DnsRecordsManagerPane(VaultService vaultService) {
        this.recordService = new DnsRecordService(vaultService, new DnsAuditService());

        getStyleClass().add("bg-primary");
        setSpacing(0);

        buildUI();
        loadProviders();
    }

    // ==================== UI Construction ====================

    private void buildUI() {
        // Page header
        HBox header = buildPageHeader();

        // Separator
        Region sep = new Region();
        sep.setMinHeight(1);
        sep.setMaxHeight(1);
        sep.getStyleClass().add("separator-line");

        // Live progress strip — binds to the current user's active DNS-type
        // operations. Hidden when nothing's running (zero visual cost).
        VBox activeOpsStrip = buildActiveOperationsStrip();

        // SplitPane: sidebar | records panel
        SplitPane splitPane = new SplitPane();
        splitPane.getStyleClass().add("bg-primary");

        VBox sidebar = buildProviderSidebar();
        sidebar.setMinWidth(220);
        sidebar.setMaxWidth(320);

        VBox recordsPanel = buildRecordsPanel();

        splitPane.getItems().addAll(sidebar, recordsPanel);
        splitPane.setDividerPositions(0.22);
        SplitPane.setResizableWithParent(sidebar, false);
        VBox.setVgrow(splitPane, Priority.ALWAYS);

        getChildren().addAll(header, sep, activeOpsStrip, splitPane);

        // Staggered fade-in entrance
        com.agency.mtacontrol.ui.PageTransitions.staggerFadeIn(60, header, splitPane).play();
    }

    /**
     * Inline, per-user, DNS-scoped live progress strip. Binds to
     * {@link OperationManager#getOperationsForCurrentUser()} — already filtered
     * by the caller's role (operators see only their own, admins see all), so
     * ACL is inherited automatically. Rows show progress bar, counter, phase
     * message, ETA, and a Cancel button. The whole strip is hidden + unmanaged
     * when no DNS ops are active so it consumes zero vertical space.
     */
    private VBox buildActiveOperationsStrip() {
        VBox strip = new VBox(6);
        strip.setPadding(new Insets(8, 16, 4, 16));
        strip.getStyleClass().add("bg-primary");
        strip.setVisible(false);
        strip.setManaged(false);

        Label stripTitle = new Label("Active DNS operations");
        stripTitle.getStyleClass().add("label-caption");

        HBox titleRow = new HBox(8);
        titleRow.setAlignment(Pos.CENTER_LEFT);
        FontIcon spinnerIcon = new FontIcon(FontAwesomeSolid.SPINNER);
        spinnerIcon.setIconSize(12);
        spinnerIcon.setIconColor(Color.web(AppTheme.PRIMARY));
        Hyperlink openCenter = new Hyperlink("Open Operation Center");
        openCenter.setOnAction(e -> {
            try { OperationCenterPanel.expandPanel(); }
            catch (Exception ex) { log.debug("Failed to expand Operation Center: {}", ex.getMessage()); }
        });
        Region sp = new Region();
        HBox.setHgrow(sp, Priority.ALWAYS);
        titleRow.getChildren().addAll(spinnerIcon, stripTitle, sp, openCenter);

        VBox rowsBox = new VBox(4);

        // Source: user-scoped live list. ACL is enforced upstream.
        ObservableList<OperationManager.Operation> userOps =
                OperationManager.getInstance().getOperationsForCurrentUser();

        Runnable rebuild = () -> {
            rowsBox.getChildren().clear();
            int activeCount = 0;
            for (OperationManager.Operation op : userOps) {
                if (!isDnsOp(op)) continue;
                if (!isActive(op)) continue;
                rowsBox.getChildren().add(buildOpRow(op));
                activeCount++;
            }
            boolean show = activeCount > 0;
            strip.setVisible(show);
            strip.setManaged(show);
        };

        // Rebuild on any list or status change. Debounce with Platform.runLater
        // coalescing so burst updates from a 66-record delete don't thrash the UI.
        userOps.addListener((javafx.collections.ListChangeListener<OperationManager.Operation>) c ->
                Platform.runLater(rebuild));
        // Also rebuild whenever any op transitions state (an op going COMPLETED
        // should disappear from the strip even though the list itself hasn't changed).
        userOps.forEach(op -> op.statusProperty().addListener((o, a, b) -> Platform.runLater(rebuild)));
        userOps.addListener((javafx.collections.ListChangeListener<OperationManager.Operation>) c -> {
            while (c.next()) {
                if (c.wasAdded()) {
                    for (OperationManager.Operation op : c.getAddedSubList()) {
                        op.statusProperty().addListener((o, a, b) -> Platform.runLater(rebuild));
                    }
                }
            }
        });

        rebuild.run();

        strip.getChildren().addAll(titleRow, rowsBox);
        return strip;
    }

    private static boolean isDnsOp(OperationManager.Operation op) {
        if (op == null || op.getType() == null) return false;
        return switch (op.getType()) {
            case DNS_UPDATE, PTR_MANAGEMENT, DKIM, SPF_DMARC -> true;
            default -> false;
        };
    }

    private static boolean isActive(OperationManager.Operation op) {
        OperationManager.OperationStatus s = op.getStatus();
        return s == OperationManager.OperationStatus.RUNNING
                || s == OperationManager.OperationStatus.PENDING
                || s == OperationManager.OperationStatus.PAUSED;
    }

    private HBox buildOpRow(OperationManager.Operation op) {
        HBox row = new HBox(10);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(4, 8, 4, 8));
        row.getStyleClass().add("card-flat");

        FontIcon typeIcon = new FontIcon(FontAwesomeSolid.DATABASE);
        typeIcon.setIconSize(12);
        typeIcon.setIconColor(Color.web(op.getType().getColor()));

        Label name = new Label(op.getName());
        name.setMinWidth(220);
        name.setStyle("-fx-font-weight: 600;");

        ProgressBar bar = new ProgressBar();
        bar.setPrefWidth(200);
        bar.progressProperty().bind(op.progressProperty().divide(100.0));

        Label msg = new Label();
        msg.textProperty().bind(op.messageProperty());
        msg.getStyleClass().add("label-caption");
        HBox.setHgrow(msg, Priority.ALWAYS);
        msg.setMaxWidth(Double.MAX_VALUE);

        Button cancelBtn = new Button("Cancel");
        cancelBtn.getStyleClass().add("button-outline");
        cancelBtn.setOnAction(e -> OperationManager.getInstance().cancelOperation(op.getId()));

        row.getChildren().addAll(typeIcon, name, bar, msg, cancelBtn);
        return row;
    }

    private HBox buildPageHeader() {
        HBox header = new HBox(16);
        header.setAlignment(Pos.CENTER_LEFT);
        header.setPadding(new Insets(24, 24, 16, 24));

        FontIcon headerIcon = new FontIcon(FontAwesomeSolid.DATABASE);
        headerIcon.setIconSize(28);
        headerIcon.setIconColor(Color.web(AppTheme.PRIMARY));

        VBox headerText = new VBox(4);
        Label title = new Label("DNS Records Manager");
        title.getStyleClass().add("label-page-header");
        Label subtitle = new Label("Manage DNS records across all configured providers");
        subtitle.getStyleClass().add("label-caption");
        headerText.getChildren().addAll(title, subtitle);

        header.getChildren().addAll(headerIcon, headerText);
        return header;
    }

    // ==================== Sidebar ====================

    private VBox buildProviderSidebar() {
        VBox sidebar = new VBox(0);
        sidebar.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-border-color: " + AppTheme.border() + "; -fx-border-width: 0 1 0 0;");

        // Search field
        domainSearchField = new TextField();
        domainSearchField.setPromptText("Search domains...");
        domainSearchField.setStyle("-fx-font-size: 13px; -fx-padding: 8 12; -fx-background-color: " + AppTheme.bgSecondary() + "; " +
                "-fx-border-color: " + AppTheme.border() + "; -fx-border-radius: 4; -fx-background-radius: 4;");
        FontIcon searchIcon = new FontIcon(FontAwesomeSolid.SEARCH);
        searchIcon.setIconSize(12);
        searchIcon.setIconColor(Color.web(AppTheme.textTertiary()));

        HBox searchBox = new HBox(8);
        searchBox.setAlignment(Pos.CENTER_LEFT);
        searchBox.setPadding(new Insets(12, 12, 8, 12));
        HBox.setHgrow(domainSearchField, Priority.ALWAYS);
        searchBox.getChildren().addAll(searchIcon, domainSearchField);

        domainSearchField.textProperty().addListener((obs, o, v) -> rebuildSidebarContent());

        // Scrollable provider groups
        sidebarContent = new VBox(0);
        ScrollPane sidebarScroll = new ScrollPane(sidebarContent);
        sidebarScroll.setFitToWidth(true);
        sidebarScroll.getStyleClass().add("scroll-transparent");
        sidebarScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        VBox.setVgrow(sidebarScroll, Priority.ALWAYS);

        sidebar.getChildren().addAll(searchBox, sidebarScroll);
        return sidebar;
    }

    /**
     * Rebuild the sidebar with collapsible provider sections.
     * Each provider header is clickable to expand/collapse its domain list.
     */
    private void rebuildSidebarContent() {
        sidebarContent.getChildren().clear();

        String searchQuery = domainSearchField.getText() != null ? domainSearchField.getText().toLowerCase().trim() : "";
        boolean isSearching = !searchQuery.isEmpty();

        for (ProviderGroup group : providerGroups) {
            List<DomainEntry> visibleDomains = group.domains;
            if (isSearching) {
                visibleDomains = group.domains.stream()
                        .filter(d -> d.domain.toLowerCase().contains(searchQuery))
                        .collect(Collectors.toList());
                // Skip provider entirely if no matching domains during search
                if (visibleDomains.isEmpty()) continue;
            }

            // Provider header (clickable to expand/collapse)
            HBox providerHeader = new HBox(8);
            providerHeader.setAlignment(Pos.CENTER_LEFT);
            providerHeader.setPadding(new Insets(10, 12, 6, 12));
            providerHeader.setStyle("-fx-background-color: " + AppTheme.bgSecondary() + "; -fx-cursor: hand;");

            // Expand/collapse chevron
            boolean showExpanded = isSearching || group.expanded;
            FontIcon chevron = new FontIcon(showExpanded ? FontAwesomeSolid.CHEVRON_DOWN : FontAwesomeSolid.CHEVRON_RIGHT);
            chevron.setIconSize(10);
            chevron.setIconColor(Color.web(AppTheme.textTertiary()));

            FontIcon provIcon = new FontIcon(group.icon);
            provIcon.setIconSize(14);
            provIcon.setIconColor(Color.web(group.iconColor));

            Label provLabel = new Label(group.providerName);
            provLabel.setStyle("-fx-font-size: 11px; -fx-font-weight: bold; -fx-text-fill: " + AppTheme.textSecondary() + ";");

            Region spacer = new Region();
            HBox.setHgrow(spacer, Priority.ALWAYS);

            StatusBadge countBadge = StatusBadge.count(visibleDomains.size());

            providerHeader.getChildren().addAll(chevron, provIcon, provLabel, spacer, countBadge);

            // Toggle expand/collapse on click (skip during search — always expanded)
            if (!isSearching) {
                final List<DomainEntry> finalVisible = visibleDomains;
                providerHeader.setOnMouseClicked(e -> {
                    group.expanded = !group.expanded;
                    rebuildSidebarContent();
                });
                providerHeader.setOnMouseEntered(e ->
                        providerHeader.setStyle("-fx-background-color: " + AppTheme.BG_TERTIARY + "; -fx-cursor: hand;"));
                providerHeader.setOnMouseExited(e ->
                        providerHeader.setStyle("-fx-background-color: " + AppTheme.bgSecondary() + "; -fx-cursor: hand;"));
            }

            sidebarContent.getChildren().add(providerHeader);

            // Domain items (only if expanded or searching)
            if (showExpanded) {
                for (DomainEntry entry : visibleDomains) {
                    sidebarContent.getChildren().add(buildDomainRow(entry));
                }
            }
        }

        // Show empty state if no providers at all
        if (providerGroups.isEmpty()) {
            VBox emptyBox = new VBox(8);
            emptyBox.setAlignment(Pos.CENTER);
            emptyBox.setPadding(new Insets(40, 16, 40, 16));

            FontIcon emptyIcon = new FontIcon(FontAwesomeSolid.EXCLAMATION_CIRCLE);
            emptyIcon.setIconSize(32);
            emptyIcon.setIconColor(Color.web(AppTheme.textTertiary()));

            Label emptyLabel = new Label("No DNS providers configured");
            emptyLabel.setStyle("-fx-font-size: 13px; -fx-text-fill: " + AppTheme.textSecondary() + "; -fx-text-alignment: center;");
            emptyLabel.setWrapText(true);

            Label hintLabel = new Label("Add DNS credentials in the Vault to get started");
            hintLabel.setStyle("-fx-font-size: 12px; -fx-text-fill: " + AppTheme.textTertiary() + "; -fx-text-alignment: center;");
            hintLabel.setWrapText(true);

            emptyBox.getChildren().addAll(emptyIcon, emptyLabel, hintLabel);
            sidebarContent.getChildren().add(emptyBox);
        }
    }

    private HBox buildDomainRow(DomainEntry entry) {
        HBox domainRow = new HBox(8);
        domainRow.setAlignment(Pos.CENTER_LEFT);
        domainRow.setPadding(new Insets(6, 12, 6, 36));

        boolean isSelected = entry == selectedDomain;

        Label domainLabel = new Label(entry.domain);
        HBox.setHgrow(domainLabel, Priority.ALWAYS);
        domainLabel.setMaxWidth(Double.MAX_VALUE);

        if (isSelected) {
            domainRow.setStyle("-fx-cursor: hand; -fx-background-color: " + AppTheme.PRIMARY_SUBTLE + "; -fx-background-radius: 4;");
            domainLabel.setStyle("-fx-font-size: 13px; -fx-font-weight: bold; -fx-text-fill: " + AppTheme.PRIMARY + ";");
        } else {
            domainRow.setStyle("-fx-cursor: hand;");
            domainLabel.setStyle("-fx-font-size: 13px; -fx-text-fill: " + AppTheme.textPrimary() + ";");
            domainRow.setOnMouseEntered(e ->
                    domainRow.setStyle("-fx-cursor: hand; -fx-background-color: " + AppTheme.SURFACE_HOVER + "; -fx-background-radius: 4;"));
            domainRow.setOnMouseExited(e ->
                    domainRow.setStyle("-fx-cursor: hand;"));
        }

        domainRow.getChildren().add(domainLabel);

        // Record count badge if loaded
        if (entry.loaded && entry.recordCount > 0) {
            Label countLabel = new Label(String.valueOf(entry.recordCount));
            countLabel.setStyle("-fx-font-size: 10px; -fx-text-fill: " + AppTheme.textTertiary() + "; -fx-padding: 1 6; " +
                    "-fx-background-color: " + AppTheme.BG_TERTIARY + "; -fx-background-radius: 10;");
            domainRow.getChildren().add(countLabel);
        }

        domainRow.setOnMouseClicked(e -> selectDomain(entry));
        return domainRow;
    }

    // ==================== Records Panel ====================

    private VBox buildRecordsPanel() {
        VBox panel = new VBox(0);
        panel.getStyleClass().add("bg-primary");

        // Toolbar
        HBox toolbar = buildToolbar();

        // Search/Filter bar
        HBox filterBar = buildFilterBar();

        // Table + empty states stack
        recordsTable = buildRecordsTable();
        recordsStack = new StackPane();
        recordsStack.setMinHeight(300);
        VBox.setVgrow(recordsStack, Priority.ALWAYS);

        // Show initial empty state
        EmptyState initialEmpty = EmptyState.selectionRequired("a domain");
        recordsStack.getChildren().addAll(recordsTable, initialEmpty);
        recordsTable.setVisible(false);

        // Status bar
        HBox statusBar = buildStatusBar();

        // Enhanced table toolbar (column toggle + CSV export)
        HBox dnsRecordsTableToolbar = new com.agency.mtacontrol.ui.TableViewEnhancer<>(recordsTable).buildCompactToolbar();

        panel.getChildren().addAll(toolbar, filterBar, dnsRecordsTableToolbar, recordsStack, statusBar);
        VBox.setVgrow(panel, Priority.ALWAYS);
        return panel;
    }

    private HBox buildToolbar() {
        HBox toolbar = new HBox(8);
        toolbar.setAlignment(Pos.CENTER_LEFT);
        toolbar.setPadding(new Insets(12, 16, 8, 16));

        // Authorization: DNS_MANAGE gates every mutation (add/edit/delete/import).
        // Export is read-only (DNS_VIEW); explicit guard kept for symmetry.
        // Without these guards, a non-admin user with only DNS_VIEW could still
        // create/edit/delete records — the dialogs were doing the work without
        // ever asking the permission system.
        addBtn = createToolbarButton("Add Record", FontAwesomeSolid.PLUS, true);
        addBtn.setOnAction(e -> com.agency.mtacontrol.security.PermissionGuard.guard(
                addBtn, com.agency.mtacontrol.security.Permission.DNS_MANAGE,
                "add DNS record", this::handleAddRecord));

        Button importBtn = createToolbarButton("Import", FontAwesomeSolid.FILE_IMPORT, false);
        importBtn.setOnAction(e -> com.agency.mtacontrol.security.PermissionGuard.guard(
                importBtn, com.agency.mtacontrol.security.Permission.DNS_MANAGE,
                "import DNS records", this::handleImport));

        Button exportBtn = createToolbarButton("Export", FontAwesomeSolid.FILE_EXPORT, false);
        exportBtn.setOnAction(e -> com.agency.mtacontrol.security.PermissionGuard.guard(
                exportBtn, com.agency.mtacontrol.security.Permission.DNS_VIEW,
                "export DNS records", this::handleExport));

        // Separator
        Region toolSep = new Region();
        toolSep.setMinWidth(1);
        toolSep.setMaxWidth(1);
        toolSep.setMinHeight(24);
        toolSep.getStyleClass().add("bg-border-color");

        deleteSelectedBtn = createToolbarButton("Delete Selected", FontAwesomeSolid.TRASH_ALT, false);
        deleteSelectedBtn.setDisable(true);
        deleteSelectedBtn.setOnAction(e -> com.agency.mtacontrol.security.PermissionGuard.guard(
                deleteSelectedBtn, com.agency.mtacontrol.security.Permission.DNS_MANAGE,
                "delete DNS records", this::handleBulkDelete));

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button refreshBtn = createToolbarButton("Refresh", FontAwesomeSolid.SYNC_ALT, false);
        refreshBtn.setOnAction(e -> {
            if (selectedDomain != null) loadRecordsForDomain(selectedDomain);
            else ToastNotification.warning("Select a domain first");
        });

        toolbar.getChildren().addAll(addBtn, importBtn, exportBtn, toolSep, deleteSelectedBtn, spacer, refreshBtn);
        return toolbar;
    }

    private HBox buildFilterBar() {
        HBox filterBar = new HBox(8);
        filterBar.setAlignment(Pos.CENTER_LEFT);
        filterBar.setPadding(new Insets(0, 16, 8, 16));

        Label typeLabel = new Label("Type:");
        typeLabel.setStyle("-fx-font-size: 12px; -fx-font-weight: 600; -fx-text-fill: " + AppTheme.textPrimary() + ";");

        typeFilter = new ComboBox<>();
        typeFilter.getStyleClass().add("styled-combo");
        typeFilter.setPrefWidth(110);
        ObservableList<String> typeOpts = FXCollections.observableArrayList("All");
        for (UnifiedDnsRecord.RecordType rt : UnifiedDnsRecord.RecordType.values()) typeOpts.add(rt.name());
        typeFilter.setItems(typeOpts);
        typeFilter.setValue("All");
        typeFilter.setOnAction(e -> applyFilters());

        Region filterSpacer = new Region();
        HBox.setHgrow(filterSpacer, Priority.ALWAYS);

        searchField = new TextField();
        searchField.setPromptText("Search name or value...");
        searchField.setStyle("-fx-font-size: 13px; -fx-padding: 8 12; -fx-background-color: " + AppTheme.surface() + "; " +
                "-fx-border-color: " + AppTheme.border() + "; -fx-border-radius: 4; -fx-background-radius: 4;");
        searchField.setPrefWidth(280);
        searchField.textProperty().addListener((obs, o, v) -> applyFilters());

        filterBar.getChildren().addAll(typeLabel, typeFilter, filterSpacer, searchField);
        return filterBar;
    }

    private void applyFilters() {
        String tf = typeFilter.getValue();
        String st = searchField.getText() != null ? searchField.getText().toLowerCase().trim() : "";

        filteredRecords.setPredicate(r -> {
            // Type filter
            if (tf != null && !"All".equals(tf) && (r.getType() == null || !r.getType().name().equals(tf)))
                return false;
            // Text search
            if (!st.isEmpty()) {
                String n = r.getName() != null ? r.getName().toLowerCase() : "";
                String v = r.getDisplayValue().toLowerCase();
                String h = r.getHostname() != null ? r.getHostname().toLowerCase() : "";
                return n.contains(st) || v.contains(st) || h.contains(st);
            }
            return true;
        });

        updateStatusBar();
    }

    private Button createToolbarButton(String text, FontAwesomeSolid icon, boolean primary) {
        Button btn = new Button(text);
        FontIcon fi = new FontIcon(icon);
        fi.setIconSize(12);
        btn.setGraphic(fi);
        if (primary) {
            btn.getStyleClass().addAll("button", "button-primary");
        } else {
            btn.getStyleClass().add("button");
        }
        return btn;
    }

    // ==================== Records Table ====================

    @SuppressWarnings("unchecked")
    private TableView<UnifiedDnsRecord> buildRecordsTable() {
        TableView<UnifiedDnsRecord> table = new TableView<>();
        table.setItems(filteredRecords);
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        TableViewStyler.applyProfessionalStyle(table);

        // Checkbox column
        TableColumn<UnifiedDnsRecord, Boolean> checkCol = new TableColumn<>();
        checkCol.setPrefWidth(40);
        checkCol.setMinWidth(40);
        checkCol.setMaxWidth(40);
        checkCol.setSortable(false);

        // Select All checkbox in header
        CheckBox selectAll = new CheckBox();
        selectAll.getStyleClass().add("no-padding");
        checkCol.setGraphic(selectAll);

        checkCol.setCellValueFactory(p -> new SimpleBooleanProperty(selectedRecords.contains(p.getValue())));
        checkCol.setCellFactory(col -> new TableCell<>() {
            private final CheckBox cb = new CheckBox();
            {
                cb.setOnAction(e -> {
                    UnifiedDnsRecord item = getTableRow() != null ? getTableRow().getItem() : null;
                    if (item != null) {
                        if (cb.isSelected()) selectedRecords.add(item);
                        else selectedRecords.remove(item);
                        updateDeleteSelectedState();
                    }
                });
            }
            @Override
            protected void updateItem(Boolean item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || getTableRow() == null || getTableRow().getItem() == null) {
                    setGraphic(null);
                    return;
                }
                cb.setSelected(selectedRecords.contains(getTableRow().getItem()));
                setGraphic(cb);
                setAlignment(Pos.CENTER);
            }
        });

        selectAll.setOnAction(e -> {
            if (selectAll.isSelected()) {
                selectedRecords.addAll(filteredRecords);
            } else {
                selectedRecords.clear();
            }
            updateDeleteSelectedState();
            table.refresh();
        });

        // Type badge column
        TableColumn<UnifiedDnsRecord, UnifiedDnsRecord> typeCol = new TableColumn<>("Type");
        typeCol.setPrefWidth(80);
        typeCol.setMinWidth(70);
        typeCol.setMaxWidth(100);
        typeCol.setCellValueFactory(p -> new SimpleObjectProperty<>(p.getValue()));
        typeCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(UnifiedDnsRecord item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null || item.getType() == null) {
                    setGraphic(null);
                    setText(null);
                    return;
                }
                Label badge = new Label(item.getType().name());
                String c = getTypeColor(item.getType());
                badge.setStyle("-fx-background-color: " + c + "22; -fx-text-fill: " + c + "; " +
                        "-fx-padding: 2 8; -fx-background-radius: 4; -fx-font-size: 11px; -fx-font-weight: bold; -fx-font-family: monospace;");
                setGraphic(badge);
                setText(null);
                setAlignment(Pos.CENTER);
            }
        });

        // Name column (monospace)
        TableColumn<UnifiedDnsRecord, String> nameCol = new TableColumn<>("Name");
        nameCol.setPrefWidth(250);
        nameCol.setMinWidth(150);
        nameCol.setCellValueFactory(p -> new SimpleStringProperty(
                p.getValue().getName() != null ? p.getValue().getName() : ""));
        nameCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setTooltip(null);
                    return;
                }
                setText(item);
                setTooltip(new Tooltip(item));
                getStyleClass().add("mono-sm");
            }
        });

        // Value column (truncated + tooltip)
        TableColumn<UnifiedDnsRecord, String> valueCol = new TableColumn<>("Value");
        valueCol.setPrefWidth(300);
        valueCol.setMinWidth(150);
        valueCol.setCellValueFactory(p -> new SimpleStringProperty(p.getValue().getDisplayValue()));
        valueCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setTooltip(null);
                    return;
                }
                setText(item.length() > 80 ? item.substring(0, 77) + "..." : item);
                setTooltip(new Tooltip(item));
                getStyleClass().add("mono-sm");
            }
        });

        // TTL column
        TableColumn<UnifiedDnsRecord, String> ttlCol = new TableColumn<>("TTL");
        ttlCol.setPrefWidth(70);
        ttlCol.setMinWidth(60);
        ttlCol.setMaxWidth(90);
        ttlCol.setCellValueFactory(p -> new SimpleStringProperty(p.getValue().getDisplayTtl()));
        ttlCol.getStyleClass().add("align-center");

        // Actions column
        TableColumn<UnifiedDnsRecord, UnifiedDnsRecord> actionsCol = new TableColumn<>("Actions");
        actionsCol.setPrefWidth(100);
        actionsCol.setMinWidth(90);
        actionsCol.setMaxWidth(120);
        actionsCol.setSortable(false);
        actionsCol.setCellValueFactory(p -> new SimpleObjectProperty<>(p.getValue()));
        actionsCol.setCellFactory(col -> new TableCell<>() {
            private final Button editBtn = createMiniIconButton(FontAwesomeSolid.PEN, "Edit record");
            private final Button deleteBtn = createMiniIconButton(FontAwesomeSolid.TRASH_ALT, "Delete record");
            private final HBox box = new HBox(6, editBtn, deleteBtn);

            {
                box.setAlignment(Pos.CENTER);
            }

            @Override
            protected void updateItem(UnifiedDnsRecord item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setGraphic(null);
                    return;
                }
                editBtn.setDisable(!item.isEditable());
                deleteBtn.setDisable(!item.isDeletable());
                editBtn.setOnAction(e -> com.agency.mtacontrol.security.PermissionGuard.guard(
                        editBtn, com.agency.mtacontrol.security.Permission.DNS_MANAGE,
                        "edit DNS record", () -> handleEditRecord(item)));
                deleteBtn.setOnAction(e -> com.agency.mtacontrol.security.PermissionGuard.guard(
                        deleteBtn, com.agency.mtacontrol.security.Permission.DNS_MANAGE,
                        "delete DNS record", () -> handleDeleteRecord(item)));
                setGraphic(box);
            }
        });

        table.getColumns().addAll(checkCol, typeCol, nameCol, valueCol, ttlCol, actionsCol);

        // Context menu
        table.setRowFactory(tv -> {
            TableRow<UnifiedDnsRecord> row = new TableRow<>();
            row.setOnMouseClicked(event -> {
                if (event.getButton() == MouseButton.SECONDARY && !row.isEmpty()) {
                    buildRecordContextMenu(row.getItem()).show(row, event.getScreenX(), event.getScreenY());
                }
            });
            return row;
        });

        return table;
    }

    private ContextMenu buildRecordContextMenu(UnifiedDnsRecord record) {
        // Context-menu items run through PermissionGuard so right-click → Edit/
        // Delete is gated identically to the toolbar buttons (otherwise a
        // restricted user could bypass the visible buttons by right-clicking).
        boolean canMutate = com.agency.mtacontrol.security.UserSession.getInstance()
                .hasPermission(com.agency.mtacontrol.security.Permission.DNS_MANAGE);
        return com.agency.mtacontrol.ui.ContextMenuBuilder.create()
                .itemIf(record.isEditable() && canMutate, "Edit", FontAwesomeSolid.PEN, () -> handleEditRecord(record))
                .dangerIf(record.isDeletable() && canMutate, "Delete", FontAwesomeSolid.TRASH_ALT, () -> handleDeleteRecord(record))
                .separator()
                .item("Copy Name", FontAwesomeSolid.COPY, () -> copyToClipboard(record.getName()))
                .item("Copy Value", FontAwesomeSolid.CLIPBOARD, () -> copyToClipboard(record.getDisplayValue()))
                .item("Copy as Zone Line", FontAwesomeSolid.FILE_CODE, () -> {
                    String zoneLine = record.getHostname() + "\t" + record.getTtl() + "\tIN\t" +
                            record.getType().name() + "\t" + record.getDisplayValue();
                    copyToClipboard(zoneLine);
                })
                .build();
    }

    private FontIcon createMenuIcon(FontAwesomeSolid icon) {
        FontIcon fi = new FontIcon(icon);
        fi.setIconSize(12);
        fi.setIconColor(Color.web(AppTheme.NEUTRAL));
        return fi;
    }

    // ==================== Status Bar ====================

    private HBox buildStatusBar() {
        HBox statusBar = new HBox(16);
        statusBar.setAlignment(Pos.CENTER_LEFT);
        statusBar.setPadding(new Insets(8, 16, 8, 16));
        statusBar.setStyle("-fx-border-color: " + AppTheme.border() + "; -fx-border-width: 1 0 0 0; -fx-background-color: " + AppTheme.bgSecondary() + ";");

        statusLabel = new Label("Select a domain to view DNS records");
        statusLabel.getStyleClass().addAll("font-sm","text-neutral-dark");

        statusBar.getChildren().add(statusLabel);
        return statusBar;
    }

    private void updateStatusBar() {
        if (selectedDomain == null) {
            statusLabel.setText("Select a domain to view DNS records");
            return;
        }
        int total = allRecords.size();
        int shown = filteredRecords.size();
        String domainInfo = selectedDomain.providerInfo.providerName + " | " + selectedDomain.domain;

        String selInfo = selectedRecords.isEmpty() ? "" : " | " + selectedRecords.size() + " selected";

        if (total == shown) {
            statusLabel.setText(total + " records" + selInfo + " | " + domainInfo);
        } else {
            statusLabel.setText(shown + " of " + total + " records" + selInfo + " | " + domainInfo);
        }
    }

    private void updateDeleteSelectedState() {
        deleteSelectedBtn.setDisable(selectedRecords.isEmpty());
        if (!selectedRecords.isEmpty()) {
            deleteSelectedBtn.setText("Delete Selected (" + selectedRecords.size() + ")");
        } else {
            deleteSelectedBtn.setText("Delete Selected");
        }
        updateStatusBar();
    }

    // ==================== Data Loading ====================

    private void loadProviders() {
        // Show skeleton in sidebar while loading
        sidebarContent.getChildren().clear();
        VBox skeleton = SkeletonLoader.listSkeleton(6);
        skeleton.setPadding(new Insets(8, 12, 8, 12));
        sidebarContent.getChildren().add(skeleton);

        recordService.getConfiguredProvidersResolved().thenAccept(providers -> Platform.runLater(() -> {
            try {
                log.info("Providers resolved: {} providers", providers.size());
                SkeletonLoader.stopAllAnimations(sidebarContent);
                providerGroups.clear();

                // Group by provider name
                Map<String, ProviderGroup> groupMap = new LinkedHashMap<>();
                for (DnsRecordService.ProviderInfo pi : providers) {
                    log.debug("Provider: {} domain={} label={}", pi.providerName, pi.domain, pi.credentialLabel);
                    ProviderGroup group = groupMap.computeIfAbsent(pi.providerName, name -> {
                        ProviderGroup g = new ProviderGroup();
                        g.providerName = name;
                        g.icon = getProviderIcon(name);
                        g.iconColor = getProviderColor(name);
                        return g;
                    });
                    group.domains.add(new DomainEntry(pi));
                }

                // Sort domains within each group, auto-collapse large groups
                for (ProviderGroup group : groupMap.values()) {
                    group.domains.sort(Comparator.comparing(d -> d.domain));
                    if (group.domains.size() > 20) {
                        group.expanded = false;
                    }
                }

                providerGroups.addAll(groupMap.values());
                rebuildSidebarContent();

                if (providers.isEmpty()) {
                    ToastNotification.info("No DNS providers configured. Add credentials in the Vault.");
                } else {
                    ToastNotification.info("Loaded " + providers.size() + " domain(s) across " + groupMap.size() + " provider(s)");
                }
            } catch (Exception e) {
                log.error("Error processing providers", e);
                ToastNotification.error("Error loading providers: " + e.getMessage());
            }
        })).exceptionally(ex -> {
            Platform.runLater(() -> {
                SkeletonLoader.stopAllAnimations(sidebarContent);
                sidebarContent.getChildren().clear();
                EmptyState errorState = EmptyState.error("Failed to load providers", () -> loadProviders());
                errorState.compact();
                sidebarContent.getChildren().add(errorState);
                ToastNotification.error("Failed to load DNS providers: " + ex.getMessage());
                log.error("Failed to load DNS providers", ex);
            });
            return null;
        });
    }

    private void selectDomain(DomainEntry entry) {
        if (entry == selectedDomain) return;
        log.info("selectDomain: {} (provider={})", entry.domain, entry.providerInfo.providerName);
        selectedDomain = entry;
        selectedRecords.clear();
        updateDeleteSelectedState();
        rebuildSidebarContent();
        loadRecordsForDomain(entry);
    }

    private void loadRecordsForDomain(DomainEntry entry) {
        log.info("loadRecordsForDomain: {} (provider={}, domain={})",
                entry.domain, entry.providerInfo.providerName, entry.providerInfo.domain);

        if (entry.providerInfo.domain == null) {
            log.warn("Domain is null for provider {}", entry.providerInfo.providerName);
            showRecordsEmpty(EmptyState.error("Domain not resolved for this provider"));
            return;
        }

        // Show skeleton in records area
        showRecordsSkeleton();
        selectedRecords.clear();
        updateDeleteSelectedState();

        recordService.listRecords(entry.providerInfo).thenAccept(records -> Platform.runLater(() -> {
            try {
                log.info("Records received for {}: {} records", entry.domain, records.size());
                allRecords.setAll(records);
                entry.recordCount = records.size();
                entry.loaded = true;

                // Reset filters
                if (typeFilter != null) typeFilter.setValue("All");
                if (searchField != null) searchField.clear();

                // Refresh sidebar to show count
                rebuildSidebarContent();

                // Show table
                showRecordsTable();
                applyFilters();

                if (records.isEmpty()) {
                    showRecordsEmpty(EmptyState.emptyTable("DNS records", () -> handleAddRecord()));
                } else {
                    ToastNotification.success("Loaded " + records.size() + " records for " + entry.domain);
                }
            } catch (Exception e) {
                log.error("Error processing records for {}", entry.domain, e);
                showRecordsEmpty(EmptyState.error("Error displaying records: " + e.getMessage(),
                        () -> loadRecordsForDomain(entry)));
                ToastNotification.error("Error displaying records: " + e.getMessage());
            }
        })).exceptionally(ex -> {
            log.error("listRecords future failed for {}", entry.domain, ex);
            Platform.runLater(() -> {
                allRecords.clear();
                showRecordsEmpty(EmptyState.error("Failed to load records", () -> loadRecordsForDomain(entry)));
                ToastNotification.error("Failed to load records: " + ex.getMessage());
                updateStatusBar();
            });
            return null;
        });
    }

    private void showRecordsSkeleton() {
        recordsStack.getChildren().clear();
        VBox skeleton = SkeletonLoader.tableSkeleton(8, 5);
        skeleton.setPadding(new Insets(16));
        recordsStack.getChildren().add(skeleton);
    }

    private void showRecordsTable() {
        recordsStack.getChildren().clear();
        recordsTable.setVisible(true);
        recordsStack.getChildren().add(recordsTable);
    }

    private void showRecordsEmpty(EmptyState emptyState) {
        recordsStack.getChildren().clear();
        recordsStack.getChildren().add(emptyState);
    }

    // ==================== CRUD Operations ====================

    private void handleAddRecord() {
        try {
            if (selectedDomain == null || selectedDomain.providerInfo.domain == null) {
                ToastNotification.warning("Select a domain first");
                return;
            }

            DnsRecordService.ProviderInfo pi = selectedDomain.providerInfo;
            DnsRecordEditDialog editDialog = new DnsRecordEditDialog(
                    DnsRecordEditDialog.Mode.CREATE, pi.providerName, pi.domain, pi.capabilities, null);

            if (getScene() != null && getScene().getWindow() != null) {
                editDialog.initOwner(getScene().getWindow());
            }

            editDialog.showAndWait().ifPresent(record -> {
                ToastNotification.info("Creating record...");
                recordService.createRecord(pi, record).thenAccept(res -> Platform.runLater(() -> {
                    if (res.success) {
                        loadRecordsForDomain(selectedDomain);
                        ToastNotification.success("Record created successfully");
                        try {
                            com.agency.mtacontrol.security.UserSession.getInstance().audit(
                                    com.agency.mtacontrol.security.UserSession.AuditAction.DNS_RECORD_ADD,
                                    "DNS record added: " + pi.providerName + " " + pi.domain + " "
                                            + record.getType() + " " + record.getName());
                        } catch (Throwable ignored) {}
                    } else {
                        ToastNotification.error("Create failed: " + res.message);
                        if (res.errorDetail != null) {
                            DialogUtils.showError("Create Failed", res.message, res.errorDetail);
                        }
                    }
                })).exceptionally(ex -> {
                    Platform.runLater(() -> {
                        ToastNotification.error("Error creating record: " + ex.getMessage());
                        log.error("Error creating record", ex);
                    });
                    return null;
                });
            });
        } catch (Exception e) {
            log.error("Error in handleAddRecord", e);
            ToastNotification.error("Error: " + e.getMessage());
        }
    }

    private void handleEditRecord(UnifiedDnsRecord record) {
        try {
            if (selectedDomain == null) return;
            DnsRecordService.ProviderInfo pi = selectedDomain.providerInfo;

            // Two admins editing the same DNS record race at the provider
            // (last-write-wins). Lock the UI flow so they can at least see
            // each other before clicking Save. ResourceId is per-record so
            // different records under the same domain don't serialize.
            javafx.stage.Window lockOwner = getScene() != null ? getScene().getWindow() : null;
            String resourceId = "dns-record:" + pi.providerName + ":" + pi.domain + ":"
                    + (record != null && record.getName() != null ? record.getName() : "unknown")
                    + ":" + (record != null && record.getType() != null ? record.getType() : "?");
            com.agency.mtacontrol.service.sync.ResourceLockService.Lease lease = null;
            if (com.agency.mtacontrol.service.sync.PersonalFileSyncHook.isEnabled()) {
                lease = com.agency.mtacontrol.ui.components.diagnostics.LockedEditGuard
                        .acquireOrPrompt(lockOwner, resourceId, 300,
                                "DNS record " + (record != null ? record.getName() : "?"));
                if (lease == null) return;
            }
            final com.agency.mtacontrol.service.sync.ResourceLockService.Lease releaseMe = lease;

            DnsRecordEditDialog editDialog = new DnsRecordEditDialog(
                    DnsRecordEditDialog.Mode.EDIT, pi.providerName, pi.domain, pi.capabilities, record);

            if (getScene() != null && getScene().getWindow() != null) {
                editDialog.initOwner(getScene().getWindow());
            }

            editDialog.setOnHidden(e -> {
                if (releaseMe != null) releaseMe.release();
            });

            editDialog.showAndWait().ifPresent(updated -> {
                ToastNotification.info("Updating record...");
                recordService.updateRecord(pi, record, updated).thenAccept(res -> Platform.runLater(() -> {
                    if (res.success) {
                        loadRecordsForDomain(selectedDomain);
                        ToastNotification.success("Record updated successfully");
                        try {
                            com.agency.mtacontrol.security.UserSession.getInstance().audit(
                                    com.agency.mtacontrol.security.UserSession.AuditAction.DNS_RECORD_UPDATE,
                                    "DNS record updated: " + pi.providerName + " " + pi.domain + " "
                                            + (updated.getType() != null ? updated.getType() : record.getType())
                                            + " " + (updated.getName() != null ? updated.getName() : record.getName()));
                        } catch (Throwable ignored) {}
                    } else {
                        ToastNotification.error("Update failed: " + res.message);
                        if (res.errorDetail != null) {
                            DialogUtils.showError("Update Failed", res.message, res.errorDetail);
                        }
                    }
                })).exceptionally(ex -> {
                    Platform.runLater(() -> {
                        ToastNotification.error("Error updating record: " + ex.getMessage());
                        log.error("Error updating record", ex);
                    });
                    return null;
                });
            });
        } catch (Exception e) {
            log.error("Error in handleEditRecord", e);
            ToastNotification.error("Error: " + e.getMessage());
        }
    }

    private void handleDeleteRecord(UnifiedDnsRecord record) {
        try {
            if (selectedDomain == null) return;
            DnsRecordService.ProviderInfo pi = selectedDomain.providerInfo;

            boolean confirmed = DialogUtils.showDangerConfirmation("Delete DNS Record",
                    "Delete " + record.getType() + " record?",
                    record.getName() + " → " + record.getDisplayValue() + "\n\nThis action cannot be undone.",
                    "Delete Record",
                    getScene() != null ? getScene().getWindow() : null);

            if (!confirmed) return;

            ToastNotification.info("Deleting record...");
            recordService.deleteRecord(pi, record).thenAccept(res -> Platform.runLater(() -> {
                if (res.success) {
                    allRecords.remove(record);
                    selectedRecords.remove(record);
                    updateDeleteSelectedState();
                    updateStatusBar();
                    ToastNotification.success("Record deleted");
                    try {
                        com.agency.mtacontrol.security.UserSession.getInstance().audit(
                                com.agency.mtacontrol.security.UserSession.AuditAction.DNS_RECORD_DELETE,
                                "DNS record deleted: " + pi.providerName + " " + pi.domain + " "
                                        + record.getType() + " " + record.getName());
                    } catch (Throwable ignored) {}
                } else {
                    ToastNotification.error("Delete failed: " + res.message);
                    if (res.errorDetail != null) {
                        DialogUtils.showError("Delete Failed", res.message, res.errorDetail);
                    }
                }
            })).exceptionally(ex -> {
                Platform.runLater(() -> {
                    ToastNotification.error("Error deleting record: " + ex.getMessage());
                    log.error("Error deleting record", ex);
                });
                return null;
            });
        } catch (Exception e) {
            log.error("Error in handleDeleteRecord", e);
            ToastNotification.error("Error: " + e.getMessage());
        }
    }

    private void handleBulkDelete() {
        try {
            if (selectedDomain == null) return;
            DnsRecordService.ProviderInfo pi = selectedDomain.providerInfo;

            // Use the class-level selectedRecords set (properly tracked by checkboxes)
            List<UnifiedDnsRecord> toDelete = new ArrayList<>(selectedRecords);
            // Only keep actually deletable records
            toDelete.removeIf(r -> !r.isDeletable());

            if (toDelete.isEmpty()) {
                ToastNotification.warning("No deletable records selected");
                return;
            }

            boolean confirmed = DialogUtils.showDangerConfirmation("Bulk Delete",
                    "Delete " + toDelete.size() + " record(s)?",
                    "This will permanently delete the selected records from " + pi.providerName + " (" + pi.domain + ").\n\nThis action cannot be undone.",
                    "Delete " + toDelete.size() + " Records",
                    getScene() != null ? getScene().getWindow() : null);

            if (!confirmed) return;

            // Clear selection immediately so UI reflects the pending operation
            selectedRecords.clear();
            updateDeleteSelectedState();

            // Capture reference to current domain for reload after completion
            final DomainEntry domainToReload = selectedDomain;
            final int total = toDelete.size();

            // Create operation manually for full lifecycle control with progress tracking
            String opName = "Delete " + total + " DNS records (" + pi.domain + ")";
            OperationManager.Operation op = new OperationManager.Operation(opName, OperationType.DNS_UPDATE);
            op.setStatus(OperationManager.OperationStatus.RUNNING);
            op.setMessage("Starting...");
            OperationManager.getInstance().addOperation(op);

            // Run the actual deletion with per-record progress in a background thread
            CompletableFuture.runAsync(() -> {
                int successCount = 0;
                int failedCount = 0;
                List<String> errors = new ArrayList<>();

                op.setItemProgress(0, total);
                op.logPhase("Deleting " + total + " DNS records from " + pi.providerName + " (" + pi.domain + ")");

                for (int i = 0; i < total; i++) {
                    UnifiedDnsRecord record = toDelete.get(i);
                    String recordDesc = record.getType() + " " + record.getName();

                    try {
                        op.setMessage("Deleting " + recordDesc + " (" + (i + 1) + "/" + total + ")");
                        op.logInfo("Deleting " + recordDesc + "...");
                        DnsRecordService.OperationResult result = recordService.deleteRecord(pi, record).join();

                        if (result.success) {
                            successCount++;
                            op.logSuccess("Deleted " + recordDesc);
                        } else {
                            failedCount++;
                            String err = recordDesc + ": " + result.message;
                            errors.add(err);
                            op.logError("Failed: " + err);
                        }
                    } catch (Exception e) {
                        failedCount++;
                        String err = recordDesc + ": " + e.getMessage();
                        errors.add(err);
                        op.logError("Error: " + err);
                        log.error("Bulk delete error for {}: {}", recordDesc, e.getMessage());
                    }

                    op.setItemProgress(i + 1, total);
                }

                final int finalSuccess = successCount;
                final int finalFailed = failedCount;

                // Finalize operation status
                Platform.runLater(() -> {
                    op.setProgress(100);
                    op.setEndTime(java.time.LocalDateTime.now());

                    if (finalFailed == 0) {
                        op.setStatus(OperationManager.OperationStatus.COMPLETED);
                        op.setMessage("Deleted " + finalSuccess + "/" + total + " records");
                        ToastNotification.success("Deleted " + finalSuccess + " record(s)");
                    } else if (finalSuccess > 0) {
                        op.setStatus(OperationManager.OperationStatus.COMPLETED);
                        op.setMessage("Deleted " + finalSuccess + "/" + total + " (" + finalFailed + " failed)");
                        errors.forEach(op::addError);
                        ToastNotification.warning("Deleted " + finalSuccess + " of " + total + " (" + finalFailed + " failed)");
                    } else {
                        op.setStatus(OperationManager.OperationStatus.FAILED);
                        op.setMessage("All " + total + " deletions failed");
                        errors.forEach(op::addError);
                        ToastNotification.error("All " + total + " deletions failed");
                    }

                    // Reload records if still on the same domain
                    if (selectedDomain == domainToReload) {
                        loadRecordsForDomain(domainToReload);
                    }
                });
            });

            // Clickable toast — opens Operation Center when tapped. Inline
            // strip above also shows live progress without leaving this pane.
            ToastNotification.info(
                    "Deleting " + total + " records in background — click to open Operation Center",
                    5000,
                    () -> {
                        try { OperationCenterPanel.expandPanel(); }
                        catch (Exception ex) { log.debug("Failed to expand Operation Center: {}", ex.getMessage()); }
                    });
        } catch (Exception e) {
            log.error("Error in handleBulkDelete", e);
            ToastNotification.error("Error: " + e.getMessage());
        }
    }

    // ==================== Import / Export ====================

    private void handleExport() {
        try {
            if (selectedDomain == null || allRecords.isEmpty()) {
                ToastNotification.warning("Load records from a domain first");
                return;
            }

            FileChooser fc = new FileChooser();
            fc.setTitle("Export DNS Records");
            fc.setInitialFileName(selectedDomain.domain + ".zone");
            fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("Zone Files", "*.zone", "*.txt"));
            File file = fc.showSaveDialog(getScene() != null ? getScene().getWindow() : null);
            if (file == null) return;

            Files.writeString(file.toPath(),
                    recordService.exportAsZoneFile(new ArrayList<>(allRecords), selectedDomain.domain));
            ToastNotification.success("Exported " + allRecords.size() + " records to " + file.getName());
        } catch (Exception ex) {
            log.error("Export failed", ex);
            ToastNotification.error("Export failed: " + ex.getMessage());
        }
    }

    private void handleImport() {
        try {
            if (selectedDomain == null || selectedDomain.providerInfo.domain == null) {
                ToastNotification.warning("Select a domain first");
                return;
            }

            DnsRecordService.ProviderInfo pi = selectedDomain.providerInfo;

            FileChooser fc = new FileChooser();
            fc.setTitle("Import DNS Records");
            fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("Zone Files", "*.zone", "*.txt"));
            File file = fc.showOpenDialog(getScene() != null ? getScene().getWindow() : null);
            if (file == null) return;

            String content = Files.readString(file.toPath());
            List<UnifiedDnsRecord> parsed = recordService.parseZoneFile(content, pi.domain);

            if (parsed.isEmpty()) {
                ToastNotification.warning("No records found in file");
                return;
            }

            boolean confirmed = DialogUtils.showConfirmation("Import Records",
                    "Import " + parsed.size() + " record(s)?",
                    "Records will be created on " + pi.providerName + " (" + pi.domain + ")",
                    "Import", "Cancel",
                    getScene() != null ? getScene().getWindow() : null);

            if (!confirmed) return;

            ToastNotification.info("Importing " + parsed.size() + " records...");

            for (UnifiedDnsRecord r : parsed) {
                recordService.createRecord(pi, r).thenAccept(res -> {
                    if (!res.success) {
                        log.warn("Import failed for {}: {}", r.getName(), res.message);
                    }
                });
            }

            // Delay refresh to let async creates complete
            CompletableFuture.delayedExecutor(2, java.util.concurrent.TimeUnit.SECONDS)
                    .execute(() -> Platform.runLater(() -> {
                        loadRecordsForDomain(selectedDomain);
                        ToastNotification.success("Import complete");
                    }));
        } catch (Exception ex) {
            log.error("Import failed", ex);
            ToastNotification.error("Import failed: " + ex.getMessage());
        }
    }

    // ==================== Helpers ====================

    private Button createMiniIconButton(FontAwesomeSolid icon, String tooltip) {
        Button btn = new Button();
        FontIcon fi = new FontIcon(icon);
        fi.setIconSize(13);
        fi.setIconColor(Color.web(AppTheme.NEUTRAL));
        btn.setGraphic(fi);
        btn.setTooltip(new Tooltip(tooltip));
        btn.setStyle("-fx-background-color: transparent; -fx-padding: 4 6; -fx-cursor: hand;");
        btn.setOnMouseEntered(e -> btn.setStyle("-fx-background-color: " + AppTheme.bgSecondary() + "; -fx-padding: 4 6; -fx-cursor: hand; -fx-background-radius: 4;"));
        btn.setOnMouseExited(e -> btn.setStyle("-fx-background-color: transparent; -fx-padding: 4 6; -fx-cursor: hand;"));
        return btn;
    }

    private void copyToClipboard(String text) {
        if (text == null) return;
        ClipboardContent cc = new ClipboardContent();
        cc.putString(text);
        Clipboard.getSystemClipboard().setContent(cc);
        ToastNotification.info("Copied to clipboard");
    }

    private static String getTypeColor(UnifiedDnsRecord.RecordType type) {
        return switch (type) {
            case A -> "#0052CC";
            case AAAA -> "#0747A6";
            case TXT -> "#FF8B00";
            case MX -> "#36B37E";
            case CNAME -> "#6554C0";
            case NS -> "#6B778C";
            case SRV -> "#00B8D9";
            case CAA -> "#FF5630";
            case PTR -> "#42526E";
            case SOA -> "#97A0AF";
        };
    }

    private static FontAwesomeSolid getProviderIcon(String providerName) {
        return switch (providerName) {
            case "Cloudflare" -> FontAwesomeSolid.CLOUD;
            case "DeSec" -> FontAwesomeSolid.SHIELD_ALT;
            case "GoDaddy" -> FontAwesomeSolid.GLOBE;
            case "Namecheap" -> FontAwesomeSolid.TAG;
            default -> FontAwesomeSolid.SERVER;
        };
    }

    private static String getProviderColor(String providerName) {
        return switch (providerName) {
            case "Cloudflare" -> "#F48120";
            case "DeSec" -> "#36B37E";
            case "GoDaddy" -> "#0052CC";
            case "Namecheap" -> "#DE350B";
            default -> AppTheme.NEUTRAL;
        };
    }
}
