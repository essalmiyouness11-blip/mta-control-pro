package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.model.IpAllocation;
import com.agency.mtacontrol.service.cloud.AWSClientFactory;
import com.agency.mtacontrol.service.discovery.AWSDiscoveryService;
import com.agency.mtacontrol.workflow.BulkIPManagementWorkflow;
import javafx.application.Platform;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.control.cell.CheckBoxTableCell;
import javafx.scene.control.cell.PropertyValueFactory;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.stage.Modality;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import com.agency.mtacontrol.ui.theme.AppTheme;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * Enhanced Bulk IP Management Dialog - UI for BulkIPManagementWorkflow.
 * Features:
 * - Auto-loads all Elastic IPs with details
 * - Selection-based operations
 * - Release selected IPs with RDNS handling
 * - Filter by Instance Name and RDNS status
 * - Multi-value search (comma-separated)
 * - Context menu for copying column values
 * - Keyboard multi-select (Ctrl+Click, Shift+Click)
 */
public class BulkIPManagementDialog extends Dialog<Void> {

    private final AWSClientFactory clientFactory;
    private final BulkIPManagementWorkflow workflow;
    private final AWSDiscoveryService discoveryService;

    // UI Components
    private ComboBox<OperationType> operationCombo;
    private Button loadIpsButton;
    private Button selectAllButton;
    private Button deselectAllButton;
    private Button selectFilteredButton;
    private TableView<IPRow> ipsTable;
    private ObservableList<IPRow> ipsData;
    private FilteredList<IPRow> filteredData;
    private CheckBox verifyPtrCheckBox;
    private Spinner<Integer> maxAttemptsSpinner;
    private Spinner<Integer> delaySecondsSpinner;
    private VBox ptrOptionsSection;
    private ProgressBar progressBar;
    private Label progressLabel;
    private Label statusLabel;
    private TextArea resultArea;
    private Button executeButton;
    private Label selectionCountLabel;
    private ProgressDialog activeProgressDialog;

    // Filter components
    private TextField searchField;
    private TextField instanceNameFilter;
    private ComboBox<String> rdnsFilterCombo;
    private Button clearFiltersButton;

    // Multi-select tracking
    private int lastClickedIndex = -1;

    private enum OperationType {
        RESET_PTR("Reset PTR Records", "Reset PTR records for selected IPs"),
        DISASSOCIATE("Disassociate IPs", "Disassociate selected Elastic IPs from instances"),
        RELEASE_WITH_RDNS("Release IPs (With RDNS)", "Safe release with PTR reset & verification"),
        RELEASE_NO_RDNS("Release IPs (No RDNS)", "Quick release without PTR handling"),
        FILTER_BY_PTR("Filter by PTR", "Analyze selected IPs by PTR presence");

        private final String displayName;
        private final String description;

        OperationType(String displayName, String description) {
            this.displayName = displayName;
            this.description = description;
        }

        public String getDisplayName() {
            return displayName;
        }

        public String getDescription() {
            return description;
        }

        @Override
        public String toString() {
            return displayName;
        }
    }

    public static class IPRow {
        private final BooleanProperty selected;
        private final String publicIp;
        private final String allocationId;
        private final String associationId;
        private final String instanceId;
        private final String privateIp;
        private final boolean hasPTR;
        private final String reverseDnsRecord;
        private final String tags;

        public IPRow(IpAllocation ip) {
            this.selected = new SimpleBooleanProperty(false);
            this.publicIp = ip.getPublicIp();
            this.allocationId = ip.getAllocationId();
            this.associationId = ip.getAssociationId() != null ? ip.getAssociationId() : "N/A";
            this.instanceId = ip.getInstanceId() != null ? ip.getInstanceId() : "N/A";
            this.privateIp = ip.getPrivateIp() != null ? ip.getPrivateIp() : "N/A";
            this.reverseDnsRecord = ip.getReverseDnsRecord() != null ? ip.getReverseDnsRecord() : "";
            this.hasPTR = !this.reverseDnsRecord.isEmpty();
            this.tags = ip.getInstanceName() != null ? ip.getInstanceName() : "";
        }

        public BooleanProperty selectedProperty() {
            return selected;
        }

        public boolean isSelected() {
            return selected.get();
        }

        public void setSelected(boolean selected) {
            this.selected.set(selected);
        }

        public String getPublicIp() {
            return publicIp;
        }

        public String getAllocationId() {
            return allocationId;
        }

        public String getAssociationId() {
            return associationId;
        }

        public String getInstanceId() {
            return instanceId;
        }

        public String getPrivateIp() {
            return privateIp;
        }

        public String getHasPTR() {
            return hasPTR ? "Yes" : "No";
        }

        public boolean hasPTRRecord() {
            return hasPTR;
        }

        public String getReverseDnsRecord() {
            return reverseDnsRecord;
        }

        public String getTags() {
            return tags;
        }

        // For multi-value search - checks all searchable fields
        public boolean matchesSearch(List<String> searchTerms) {
            if (searchTerms.isEmpty()) return true;
            String lowerPublicIp = publicIp.toLowerCase();
            String lowerInstanceId = instanceId.toLowerCase();
            String lowerTags = tags.toLowerCase();
            String lowerAllocationId = allocationId.toLowerCase();
            String lowerRdns = reverseDnsRecord.toLowerCase();

            return searchTerms.stream().anyMatch(term ->
                lowerPublicIp.contains(term) ||
                lowerInstanceId.contains(term) ||
                lowerTags.contains(term) ||
                lowerAllocationId.contains(term) ||
                lowerRdns.contains(term)
            );
        }
    }

    public BulkIPManagementDialog(AWSClientFactory clientFactory) {
        this.clientFactory = clientFactory;
        this.workflow = new BulkIPManagementWorkflow(clientFactory);
        this.discoveryService = new AWSDiscoveryService(clientFactory);

        setTitle("Bulk IP Management");
        initModality(Modality.APPLICATION_MODAL);

        // Header with icon
        FontIcon headerIcon = new FontIcon(FontAwesomeSolid.NETWORK_WIRED);
        headerIcon.setIconSize(20);
        headerIcon.setIconColor(Color.web(AppTheme.PRIMARY));

        HBox headerBox = new HBox(8);
        headerBox.setAlignment(Pos.CENTER_LEFT);
        Label headerLabel = new Label("Bulk Operations for Elastic IPs");
        headerLabel.getStyleClass().add("label-section-header");
        headerBox.getChildren().addAll(headerIcon, headerLabel);

        getDialogPane().setHeader(headerBox);

        buildUI();
        setupBindings();

        // Auto-load IPs when dialog opens
        Platform.runLater(this::loadElasticIPs);
    }

    private void buildUI() {
        DialogPane dialogPane = getDialogPane();
        dialogPane.getButtonTypes().addAll(ButtonType.CLOSE);
        // [AGENT-FIX] Responsive sizing
        javafx.geometry.Rectangle2D screenBounds = javafx.stage.Screen.getPrimary().getVisualBounds();
        dialogPane.setPrefWidth(Math.min(screenBounds.getWidth() * 0.7, screenBounds.getWidth() - 100));
        dialogPane.setPrefHeight(Math.min(screenBounds.getHeight() * 0.85, screenBounds.getHeight() - 80));
        dialogPane.setMinWidth(900);
        dialogPane.setMinHeight(650);

        VBox content = new VBox(12);
        content.setPadding(new Insets(16));

        // Operation selection
        VBox operationSection = buildOperationSection();

        // Filter section
        VBox filterSection = buildFilterSection();

        // IP Table section with load/select buttons
        VBox tableSection = buildTableSection();

        // PTR options section
        ptrOptionsSection = buildPtrOptionsSection();
        ptrOptionsSection.setVisible(false);
        ptrOptionsSection.setManaged(false);

        // Execute section
        HBox executeSection = buildExecuteSection();

        // Progress section
        VBox progressSection = buildProgressSection();

        // Result section
        VBox resultSection = buildResultSection();

        ScrollPane scrollPane = new ScrollPane(content);
        scrollPane.setFitToWidth(true);
        scrollPane.setPrefViewportHeight(730);

        content.getChildren().addAll(
                operationSection,
                new Separator(),
                filterSection,
                tableSection,
                ptrOptionsSection,
                new Separator(),
                executeSection,
                progressSection,
                resultSection
        );

        dialogPane.setContent(scrollPane);
    }

    private VBox buildOperationSection() {
        VBox section = new VBox(8);

        Label label = new Label("Select Operation");
        label.getStyleClass().add("font-bold");

        operationCombo = new ComboBox<>();
        operationCombo.getItems().addAll(OperationType.values());
        operationCombo.setPromptText("Choose an operation...");
        operationCombo.setPrefWidth(400);

        Label descLabel = new Label();
        descLabel.getStyleClass().add("label-helper");
        descLabel.setWrapText(true);

        operationCombo.valueProperty().addListener((obs, oldVal, newVal) -> {
            if (newVal != null) {
                descLabel.setText(newVal.getDescription());
            } else {
                descLabel.setText("");
            }
        });

        section.getChildren().addAll(label, operationCombo, descLabel);
        return section;
    }

    private VBox buildFilterSection() {
        VBox section = new VBox(10);
        section.setPadding(new Insets(10));
        section.getStyleClass().add("section-box");

        Label titleLabel = new Label("Search & Filters");
        titleLabel.getStyleClass().add("label-field");

        // Search field with multi-value support
        HBox searchBox = new HBox(10);
        searchBox.setAlignment(Pos.CENTER_LEFT);

        Label searchLabel = new Label("Search:");
        searchLabel.setPrefWidth(100);

        searchField = new TextField();
        searchField.setPromptText("Search IPs, instances, tags... (comma-separated for multiple)");
        searchField.setPrefWidth(400);
        HBox.setHgrow(searchField, Priority.ALWAYS);

        FontIcon searchIcon = new FontIcon(FontAwesomeSolid.SEARCH);
        searchIcon.setIconSize(12);
        searchIcon.setIconColor(Color.web("#6c757d"));

        Label searchHint = new Label("Tip: Use commas for multiple values (e.g., ABS1,CBS2,NEXT)");
        searchHint.getStyleClass().add("label-helper");

        searchBox.getChildren().addAll(searchLabel, searchIcon, searchField);

        // Filter row
        HBox filterRow = new HBox(16);
        filterRow.setAlignment(Pos.CENTER_LEFT);

        // Instance name filter
        VBox instanceFilterBox = new VBox(4);
        Label instanceLabel = new Label("Instance Name:");
        instanceLabel.getStyleClass().add("text-xs");
        instanceNameFilter = new TextField();
        instanceNameFilter.setPromptText("Filter by name (comma-separated)");
        instanceNameFilter.setPrefWidth(200);
        instanceFilterBox.getChildren().addAll(instanceLabel, instanceNameFilter);

        // RDNS filter
        VBox rdnsFilterBox = new VBox(4);
        Label rdnsLabel = new Label("RDNS Status:");
        rdnsLabel.getStyleClass().add("text-xs");
        rdnsFilterCombo = new ComboBox<>();
        rdnsFilterCombo.getItems().addAll("All", "Has RDNS", "No RDNS");
        rdnsFilterCombo.setValue("All");
        rdnsFilterCombo.setPrefWidth(120);
        rdnsFilterBox.getChildren().addAll(rdnsLabel, rdnsFilterCombo);

        // Clear filters button
        clearFiltersButton = new Button("Clear Filters");
        FontIcon clearIcon = new FontIcon(FontAwesomeSolid.TIMES);
        clearIcon.setIconSize(12);
        clearFiltersButton.setGraphic(clearIcon);
        clearFiltersButton.getStyleClass().addAll("button", "button-secondary");
        clearFiltersButton.setOnAction(e -> clearFilters());

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        filterRow.getChildren().addAll(instanceFilterBox, rdnsFilterBox, spacer, clearFiltersButton);

        // Set up filter listeners
        searchField.textProperty().addListener((obs, oldVal, newVal) -> applyFilters());
        instanceNameFilter.textProperty().addListener((obs, oldVal, newVal) -> applyFilters());
        rdnsFilterCombo.valueProperty().addListener((obs, oldVal, newVal) -> applyFilters());

        section.getChildren().addAll(titleLabel, searchBox, searchHint, filterRow);
        return section;
    }

    private void clearFilters() {
        searchField.clear();
        instanceNameFilter.clear();
        rdnsFilterCombo.setValue("All");
    }

    private void applyFilters() {
        if (filteredData == null) return;

        filteredData.setPredicate(createFilterPredicate());
        updateSelectionCount();
    }

    private Predicate<IPRow> createFilterPredicate() {
        return row -> {
            // Multi-value search
            String searchText = searchField.getText();
            List<String> searchTerms = parseMultiValue(searchText);
            if (!searchTerms.isEmpty() && !row.matchesSearch(searchTerms)) {
                return false;
            }

            // Instance name filter
            String instanceFilter = instanceNameFilter.getText();
            List<String> instanceTerms = parseMultiValue(instanceFilter);
            if (!instanceTerms.isEmpty()) {
                String lowerTags = row.getTags().toLowerCase();
                boolean matchesInstance = instanceTerms.stream().anyMatch(lowerTags::contains);
                if (!matchesInstance) return false;
            }

            // RDNS filter
            String rdnsFilter = rdnsFilterCombo.getValue();
            if ("Has RDNS".equals(rdnsFilter) && !row.hasPTRRecord()) {
                return false;
            }
            if ("No RDNS".equals(rdnsFilter) && row.hasPTRRecord()) {
                return false;
            }

            return true;
        };
    }

    private List<String> parseMultiValue(String input) {
        if (input == null || input.trim().isEmpty()) {
            return List.of();
        }
        return Arrays.stream(input.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .map(String::toLowerCase)
                .collect(Collectors.toList());
    }

    private VBox buildTableSection() {
        VBox section = new VBox(8);

        // Header with buttons
        HBox header = new HBox(10);
        header.setAlignment(Pos.CENTER_LEFT);

        Label label = new Label("Elastic IPs");
        label.getStyleClass().add("label-form-field");

        loadIpsButton = new Button("Refresh");
        FontIcon refreshIcon = new FontIcon(FontAwesomeSolid.SYNC_ALT);
        refreshIcon.setIconSize(12);
        loadIpsButton.setGraphic(refreshIcon);
        loadIpsButton.getStyleClass().addAll("button", "button-primary");
        loadIpsButton.setOnAction(e -> loadElasticIPs());

        selectAllButton = new Button("Select All");
        selectAllButton.getStyleClass().addAll("button", "button-secondary");
        selectAllButton.setOnAction(e -> selectAll());

        selectFilteredButton = new Button("Select Filtered");
        selectFilteredButton.getStyleClass().addAll("button", "button-secondary");
        selectFilteredButton.setOnAction(e -> selectFiltered());

        deselectAllButton = new Button("Deselect All");
        deselectAllButton.getStyleClass().addAll("button", "button-secondary");
        deselectAllButton.setOnAction(e -> deselectAll());

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        selectionCountLabel = new Label("Selected: 0 / 0 (Showing: 0)");
        selectionCountLabel.setStyle("-fx-font-weight: bold; -fx-text-fill: " + AppTheme.PRIMARY + ";");

        header.getChildren().addAll(label, loadIpsButton, selectAllButton, selectFilteredButton, deselectAllButton, spacer, selectionCountLabel);

        // Table setup with filtered list
        ipsData = FXCollections.observableArrayList();
        filteredData = new FilteredList<>(ipsData, p -> true);
        ipsTable = new TableView<>(filteredData);
        ipsTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        ipsTable.setPrefHeight(280);
        ipsTable.setEditable(true);
        ipsTable.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);

        // Select column
        TableColumn<IPRow, Boolean> selectCol = new TableColumn<>("Select");
        selectCol.setCellValueFactory(cellData -> cellData.getValue().selectedProperty());
        selectCol.setCellFactory(CheckBoxTableCell.forTableColumn(selectCol));
        selectCol.setEditable(true);
        selectCol.setPrefWidth(60);
        selectCol.setMaxWidth(60);
        selectCol.setMinWidth(60);

        TableColumn<IPRow, String> publicIpCol = new TableColumn<>("Public IP");
        publicIpCol.setCellValueFactory(new PropertyValueFactory<>("publicIp"));
        publicIpCol.setPrefWidth(120);

        TableColumn<IPRow, String> allocationIdCol = new TableColumn<>("Allocation ID");
        allocationIdCol.setCellValueFactory(new PropertyValueFactory<>("allocationId"));
        allocationIdCol.setPrefWidth(180);

        TableColumn<IPRow, String> instanceIdCol = new TableColumn<>("Instance");
        instanceIdCol.setCellValueFactory(new PropertyValueFactory<>("instanceId"));
        instanceIdCol.setPrefWidth(150);

        TableColumn<IPRow, String> privateIpCol = new TableColumn<>("Private IP");
        privateIpCol.setCellValueFactory(new PropertyValueFactory<>("privateIp"));
        privateIpCol.setPrefWidth(110);

        TableColumn<IPRow, String> hasPTRCol = new TableColumn<>("Has PTR");
        hasPTRCol.setCellValueFactory(new PropertyValueFactory<>("hasPTR"));
        hasPTRCol.setPrefWidth(70);
        hasPTRCol.setMaxWidth(70);

        TableColumn<IPRow, String> tagsCol = new TableColumn<>("Instance Name");
        tagsCol.setCellValueFactory(new PropertyValueFactory<>("tags"));
        tagsCol.setPrefWidth(150);

        ipsTable.getColumns().addAll(selectCol, publicIpCol, allocationIdCol, instanceIdCol, privateIpCol, hasPTRCol, tagsCol);

        // Context menu for copying columns
        setupTableContextMenu();

        // Keyboard and mouse multi-select support
        setupMultiSelect();

        // Update selection count when selections change
        ipsData.addListener((javafx.collections.ListChangeListener<IPRow>) c -> {
            while (c.next()) {
                if (c.wasAdded()) {
                    c.getAddedSubList().forEach(row ->
                        row.selectedProperty().addListener((obs, old, selected) -> updateSelectionCount())
                    );
                }
            }
            updateSelectionCount();
        });

        // Keyboard hint
        Label keyboardHint = new Label("Tip: Ctrl+Click to toggle, Shift+Click to range select, Right-click to copy column values");
        keyboardHint.getStyleClass().add("label-helper");

        section.getChildren().addAll(header, ipsTable, keyboardHint);
        return section;
    }

    private void setupTableContextMenu() {
        ContextMenu contextMenu = com.agency.mtacontrol.ui.ContextMenuBuilder.create()
                .item("Copy Public IP(s)", org.kordamp.ikonli.fontawesome5.FontAwesomeSolid.COPY,
                        () -> copyColumnValues(IPRow::getPublicIp))
                .item("Copy Allocation ID(s)", org.kordamp.ikonli.fontawesome5.FontAwesomeSolid.HASHTAG,
                        () -> copyColumnValues(IPRow::getAllocationId))
                .item("Copy Instance ID(s)", org.kordamp.ikonli.fontawesome5.FontAwesomeSolid.SERVER,
                        () -> copyColumnValues(IPRow::getInstanceId))
                .item("Copy Private IP(s)", org.kordamp.ikonli.fontawesome5.FontAwesomeSolid.NETWORK_WIRED,
                        () -> copyColumnValues(IPRow::getPrivateIp))
                .item("Copy Instance Name(s)", org.kordamp.ikonli.fontawesome5.FontAwesomeSolid.TAG,
                        () -> copyColumnValues(IPRow::getTags))
                .item("Copy RDNS Record(s)", org.kordamp.ikonli.fontawesome5.FontAwesomeSolid.GLOBE,
                        () -> copyColumnValues(IPRow::getReverseDnsRecord))
                .separator()
                .item("Copy All Selected Rows", org.kordamp.ikonli.fontawesome5.FontAwesomeSolid.CLONE,
                        this::copyAllSelectedRows)
                .item("Toggle Selection", org.kordamp.ikonli.fontawesome5.FontAwesomeSolid.CHECK_SQUARE, () -> {
                    IPRow row = ipsTable.getSelectionModel().getSelectedItem();
                    if (row != null) {
                        row.setSelected(!row.isSelected());
                    }
                })
                .build();

        ipsTable.setContextMenu(contextMenu);
    }

    private void copyColumnValues(java.util.function.Function<IPRow, String> valueExtractor) {
        List<IPRow> selectedRows = getSelectedIPsForCopy();
        if (selectedRows.isEmpty()) {
            return;
        }

        String values = selectedRows.stream()
                .map(valueExtractor)
                .filter(v -> v != null && !v.isEmpty() && !v.equals("N/A"))
                .collect(Collectors.joining("\n"));

        copyToClipboard(values);
        statusLabel.setText("✓ Copied " + selectedRows.size() + " value(s) to clipboard");
        com.agency.mtacontrol.ui.theme.StyleUtils.applyBoldStatus(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.BoldStatus.SUCCESS);
    }

    private void copyAllSelectedRows() {
        List<IPRow> selectedRows = getSelectedIPsForCopy();
        if (selectedRows.isEmpty()) {
            return;
        }

        StringBuilder sb = new StringBuilder();
        sb.append("Public IP\tAllocation ID\tInstance ID\tPrivate IP\tHas PTR\tInstance Name\n");
        for (IPRow row : selectedRows) {
            sb.append(row.getPublicIp()).append("\t");
            sb.append(row.getAllocationId()).append("\t");
            sb.append(row.getInstanceId()).append("\t");
            sb.append(row.getPrivateIp()).append("\t");
            sb.append(row.getHasPTR()).append("\t");
            sb.append(row.getTags()).append("\n");
        }

        copyToClipboard(sb.toString());
        statusLabel.setText("✓ Copied " + selectedRows.size() + " row(s) to clipboard");
        com.agency.mtacontrol.ui.theme.StyleUtils.applyBoldStatus(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.BoldStatus.SUCCESS);
    }

    private List<IPRow> getSelectedIPsForCopy() {
        // First try table selection (highlighted rows)
        List<IPRow> tableSelected = new ArrayList<>(ipsTable.getSelectionModel().getSelectedItems());
        if (!tableSelected.isEmpty()) {
            return tableSelected;
        }
        // Fall back to checkbox-selected rows
        return getSelectedIPs();
    }

    private void copyToClipboard(String text) {
        if (text == null || text.isEmpty()) return;
        Clipboard clipboard = Clipboard.getSystemClipboard();
        ClipboardContent content = new ClipboardContent();
        content.putString(text);
        clipboard.setContent(content);
    }

    private void setupMultiSelect() {
        ipsTable.setOnMouseClicked(event -> {
            if (event.getButton() == MouseButton.PRIMARY) {
                int clickedIndex = ipsTable.getSelectionModel().getSelectedIndex();
                if (clickedIndex < 0) return;

                IPRow clickedRow = filteredData.get(clickedIndex);

                if (event.isControlDown()) {
                    // Ctrl+Click: Toggle the clicked row's selection
                    clickedRow.setSelected(!clickedRow.isSelected());
                } else if (event.isShiftDown() && lastClickedIndex >= 0) {
                    // Shift+Click: Select range
                    int start = Math.min(lastClickedIndex, clickedIndex);
                    int end = Math.max(lastClickedIndex, clickedIndex);
                    for (int i = start; i <= end; i++) {
                        if (i < filteredData.size()) {
                            filteredData.get(i).setSelected(true);
                        }
                    }
                }

                lastClickedIndex = clickedIndex;
                updateSelectionCount();
            }
        });

        // Keyboard support
        ipsTable.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.SPACE) {
                // Space toggles selection on highlighted rows
                ipsTable.getSelectionModel().getSelectedItems().forEach(row -> {
                    if (row != null) {
                        row.setSelected(!row.isSelected());
                    }
                });
                updateSelectionCount();
                event.consume();
            } else if (event.isControlDown() && event.getCode() == KeyCode.A) {
                // Ctrl+A selects all visible
                selectFiltered();
                event.consume();
            } else if (event.isControlDown() && event.getCode() == KeyCode.C) {
                // Ctrl+C copies selected
                copyColumnValues(IPRow::getPublicIp);
                event.consume();
            }
        });
    }

    private void selectFiltered() {
        filteredData.forEach(row -> row.setSelected(true));
        updateSelectionCount();
    }

    private VBox buildPtrOptionsSection() {
        VBox section = new VBox(12);
        section.setPadding(new Insets(12));
        section.getStyleClass().add("bg-secondary");

        Label titleLabel = new Label("PTR Verification Options");
        titleLabel.getStyleClass().add("font-bold");

        verifyPtrCheckBox = new CheckBox("Verify PTR removal after reset");
        verifyPtrCheckBox.setSelected(true);

        HBox spinnerBox = new HBox(16);
        spinnerBox.setAlignment(Pos.CENTER_LEFT);

        VBox maxAttemptsBox = new VBox(4);
        Label maxAttemptsLabel = new Label("Max Verification Attempts:");
        maxAttemptsLabel.getStyleClass().add("text-xs");
        maxAttemptsSpinner = new Spinner<>(1, 20, 5);
        maxAttemptsSpinner.setPrefWidth(80);
        maxAttemptsSpinner.setEditable(true);
        maxAttemptsBox.getChildren().addAll(maxAttemptsLabel, maxAttemptsSpinner);

        VBox delayBox = new VBox(4);
        Label delayLabel = new Label("Delay Between Attempts (s):");
        delayLabel.getStyleClass().add("text-xs");
        delaySecondsSpinner = new Spinner<>(1, 60, 10);
        delaySecondsSpinner.setPrefWidth(80);
        delaySecondsSpinner.setEditable(true);
        delayBox.getChildren().addAll(delayLabel, delaySecondsSpinner);

        spinnerBox.getChildren().addAll(maxAttemptsBox, delayBox);

        verifyPtrCheckBox.selectedProperty().addListener((obs, oldVal, newVal) -> {
            maxAttemptsSpinner.setDisable(!newVal);
            delaySecondsSpinner.setDisable(!newVal);
        });

        section.getChildren().addAll(titleLabel, verifyPtrCheckBox, spinnerBox);
        return section;
    }

    private HBox buildExecuteSection() {
        HBox section = new HBox(16);
        section.setAlignment(Pos.CENTER_LEFT);

        executeButton = new Button("Execute Operation");
        executeButton.getStyleClass().addAll("button", "button-primary");
        executeButton.setPrefWidth(180);
        executeButton.setDisable(true);
        executeButton.setOnAction(e -> executeOperation());

        statusLabel = new Label();
        statusLabel.getStyleClass().add("label-field");

        section.getChildren().addAll(executeButton, statusLabel);
        return section;
    }

    private VBox buildProgressSection() {
        VBox section = new VBox(8);

        progressBar = new ProgressBar(0);
        progressBar.setPrefWidth(Double.MAX_VALUE);
        progressBar.setVisible(false);

        progressLabel = new Label();
        progressLabel.getStyleClass().add("label-helper");
        progressLabel.setVisible(false);

        section.getChildren().addAll(progressBar, progressLabel);
        return section;
    }

    private VBox buildResultSection() {
        VBox section = new VBox(8);

        Label label = new Label("Results");
        label.getStyleClass().add("font-bold");

        resultArea = new TextArea();
        resultArea.setEditable(false);
        resultArea.setPrefRowCount(10);
        resultArea.setWrapText(true);
        resultArea.getStyleClass().addAll("styled-textarea", "mono");

        section.getChildren().addAll(label, resultArea);
        return section;
    }

    private void setupBindings() {
        // Enable execute button when operation is selected and IPs are selected
        operationCombo.valueProperty().addListener((obs, oldVal, newVal) -> {
            updateExecuteButtonState();
            updatePtrOptionsVisibility();
        });
    }

    private void updateExecuteButtonState() {
        OperationType operation = operationCombo.getValue();
        long selectedCount = getSelectedIPs().size();
        executeButton.setDisable(operation == null || selectedCount == 0);
    }

    private void updatePtrOptionsVisibility() {
        OperationType operation = operationCombo.getValue();
        boolean showPtrOptions = operation == OperationType.RESET_PTR || operation == OperationType.RELEASE_WITH_RDNS;
        ptrOptionsSection.setVisible(showPtrOptions);
        ptrOptionsSection.setManaged(showPtrOptions);
    }

    private void updateSelectionCount() {
        long selected = ipsData.stream().filter(IPRow::isSelected).count();
        int showing = filteredData != null ? filteredData.size() : ipsData.size();
        selectionCountLabel.setText(String.format("Selected: %d / %d (Showing: %d)", selected, ipsData.size(), showing));
        updateExecuteButtonState();
    }

    private void selectAll() {
        ipsData.forEach(row -> row.setSelected(true));
        updateSelectionCount();
    }

    private void deselectAll() {
        ipsData.forEach(row -> row.setSelected(false));
        updateSelectionCount();
    }

    private List<IPRow> getSelectedIPs() {
        return ipsData.stream()
                .filter(IPRow::isSelected)
                .collect(Collectors.toList());
    }

    private void loadElasticIPs() {
        loadIpsButton.setDisable(true);
        statusLabel.setText("Loading Elastic IPs...");
        statusLabel.getStyleClass().addAll("text-primary-color","text-bold");
        resultArea.clear();

        CompletableFuture.runAsync(() -> {
            List<IpAllocation> ips = discoveryService.discoverElasticIps();

            Platform.runLater(() -> {
                ipsData.clear();
                ips.forEach(ip -> ipsData.add(new IPRow(ip)));

                statusLabel.setText("✓ Loaded " + ips.size() + " Elastic IP(s)");
                com.agency.mtacontrol.ui.theme.StyleUtils.applyBoldStatus(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.BoldStatus.SUCCESS);
                resultArea.setText(String.format("Loaded %d Elastic IP(s)\nSelect IPs and choose an operation.", ips.size()));
                loadIpsButton.setDisable(false);
                updateSelectionCount();
            });
        }).exceptionally(ex -> {
            Platform.runLater(() -> {
                statusLabel.setText("✗ Failed to load IPs");
                com.agency.mtacontrol.ui.theme.StyleUtils.applyBoldStatus(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.BoldStatus.DANGER);
                resultArea.setText("Error loading IPs: " + ex.getMessage());
                loadIpsButton.setDisable(false);
            });
            return null;
        });
    }

    private void executeOperation() {
        OperationType operation = operationCombo.getValue();
        if (operation == null) {
            return;
        }

        List<IPRow> selectedIPs = getSelectedIPs();
        if (selectedIPs.isEmpty()) {
            showError("No IPs selected", "Please select at least one IP to perform the operation.");
            return;
        }

        // Show confirmation dialog for destructive operations BEFORE async execution
        if (operation == OperationType.RELEASE_WITH_RDNS) {
            boolean confirmed = DialogUtils.showDangerConfirmation(
                    "Confirm Release",
                    "Release " + selectedIPs.size() + " Elastic IP(s)?",
                    "This will RELEASE the selected Elastic IPs. PTR records will be reset and verified before release.",
                    "Release IPs");
            if (!confirmed) return;
        } else if (operation == OperationType.RELEASE_NO_RDNS) {
            boolean confirmed = DialogUtils.showDangerConfirmation(
                    "Confirm Release",
                    "Release " + selectedIPs.size() + " Elastic IP(s)?",
                    "This will RELEASE the selected Elastic IPs without RDNS handling. PTR records will NOT be reset.",
                    "Release IPs");
            if (!confirmed) return;
        } else if (operation == OperationType.DISASSOCIATE) {
            boolean confirmed = DialogUtils.showConfirmation(
                    "Confirm Disassociation",
                    "Disassociate " + selectedIPs.size() + " Elastic IP(s)?",
                    "This will disassociate the selected IPs from their instances. Instances may lose public connectivity.");
            if (!confirmed) return;
        }

        executeButton.setDisable(true);
        progressBar.setVisible(true);
        progressLabel.setVisible(true);
        progressBar.setProgress(0);
        statusLabel.setText("⚙ Processing...");
        statusLabel.getStyleClass().addAll("text-primary-color","text-bold");
        resultArea.clear();

        // Modal progress dialog with cancel + ETA, shown over the inline bar for visibility.
        javafx.stage.Stage owner = (javafx.stage.Stage) executeButton.getScene().getWindow();
        ProgressDialog progressDialog = new ProgressDialog(owner,
                operation.name().replace('_', ' ') + " — " + selectedIPs.size() + " IP(s)",
                "Starting...");
        activeProgressDialog = progressDialog;
        progressDialog.start();

        // Submit via BackgroundJobManager — the job is now visible in the
        // Operation Center, the task tray, and the recovery dialog on restart.
        // Even if the user closes this dialog, the work keeps running.
        com.agency.mtacontrol.service.job.BackgroundJobManager.getInstance().submit(
                com.agency.mtacontrol.service.job.JobSpec.of(
                        operation.name().replace('_', ' ') + " — " + selectedIPs.size() + " IP(s)")
                    .category("aws")
                    .type(com.agency.mtacontrol.service.OperationManager.OperationType.OTHER)
                    .persistent(true)
                    .timeout(java.time.Duration.ofMinutes(30))
                    .retryOnTransient(0)  // PTR/release ops are not retry-safe in aggregate
                    .work(ctx -> {
                        try {
                            ctx.setPhase(operation.name());
                            switch (operation) {
                                case RESET_PTR -> executeResetPTR(selectedIPs);
                                case DISASSOCIATE -> executeDisassociate(selectedIPs);
                                case RELEASE_WITH_RDNS -> executeReleaseWithRDNS(selectedIPs);
                                case RELEASE_NO_RDNS -> executeReleaseNoRDNS(selectedIPs);
                                case FILTER_BY_PTR -> executeFilterByPTR(selectedIPs);
                            }
                            return com.agency.mtacontrol.service.job.JobResult.success(operation.name() + " complete");
                        } catch (Exception ex) {
                            Platform.runLater(() -> {
                                statusLabel.setText("✗ Error");
                                com.agency.mtacontrol.ui.theme.StyleUtils.applyBoldStatus(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.BoldStatus.DANGER);
                                resultArea.setText("Error: " + com.agency.mtacontrol.service.ErrorSuggestionEngine.friendly(ex));
                            });
                            return com.agency.mtacontrol.service.job.JobResult.failure(ex.getMessage(), ex);
                        } finally {
                            Platform.runLater(() -> {
                                executeButton.setDisable(false);
                                progressBar.setVisible(false);
                                progressLabel.setVisible(false);
                                if (activeProgressDialog != null) {
                                    activeProgressDialog.setProgress(1.0);
                                    activeProgressDialog = null;
                                }
                            });
                        }
                    })
        );
    }

    private void executeResetPTR(List<IPRow> selectedIPs) {
        List<String> allocationIds = selectedIPs.stream()
                .map(IPRow::getAllocationId)
                .collect(Collectors.toList());

        boolean verify = verifyPtrCheckBox.isSelected();
        int maxAttempts = maxAttemptsSpinner.getValue();
        int delaySeconds = delaySecondsSpinner.getValue();

        BulkIPManagementWorkflow.PTROperationResult result = workflow.resetPtrRecords(
                allocationIds, verify, maxAttempts, delaySeconds, this::updateProgress
        );

        Platform.runLater(() -> {
            if (result.isFullySuccessful()) {
                statusLabel.setText("✓ PTR Reset Complete");
                com.agency.mtacontrol.ui.theme.StyleUtils.applyBoldStatus(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.BoldStatus.SUCCESS);
            } else {
                statusLabel.setText("⚠ PTR Reset — " + result.resetCount + " reset, " + (result.totalIps - result.resetCount) + " failed");
                com.agency.mtacontrol.ui.theme.StyleUtils.applyBoldStatus(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.BoldStatus.WARNING);
            }

            resultArea.setText(result.getSummary() + "\n\n" + result.resetMessage);
        });
    }

    private void executeDisassociate(List<IPRow> selectedIPs) {
        List<String> associationIds = selectedIPs.stream()
                .map(IPRow::getAssociationId)
                .filter(id -> !id.equals("N/A"))
                .collect(Collectors.toList());

        if (associationIds.isEmpty()) {
            Platform.runLater(() -> {
                statusLabel.setText("⚠ No Associated IPs");
                com.agency.mtacontrol.ui.theme.StyleUtils.applyBoldStatus(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.BoldStatus.WARNING);
                resultArea.setText("None of the selected IPs are currently associated with instances.");
            });
            return;
        }

        BulkIPManagementWorkflow.DisassociationOperationResult result = workflow.disassociateIps(
                associationIds, this::updateProgress
        );

        Platform.runLater(() -> {
            if (result.success) {
                statusLabel.setText("✓ Disassociation Complete");
                com.agency.mtacontrol.ui.theme.StyleUtils.applyBoldStatus(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.BoldStatus.SUCCESS);
            } else {
                statusLabel.setText("⚠ Disassociation — " + result.disassociatedCount + " done, " + (result.totalIps - result.disassociatedCount) + " failed");
                com.agency.mtacontrol.ui.theme.StyleUtils.applyBoldStatus(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.BoldStatus.WARNING);
            }

            resultArea.setText(result.getSummary() + "\n\n" + result.message);

            // Refresh IPs to show updated state
            Platform.runLater(this::loadElasticIPs);
        });
    }

    private void executeReleaseWithRDNS(List<IPRow> selectedIPs) {
        // Confirmation already handled in executeOperation() before async call
        List<String> allocationIds = selectedIPs.stream()
                .map(IPRow::getAllocationId)
                .collect(Collectors.toList());

        boolean verify = verifyPtrCheckBox.isSelected();
        int maxAttempts = maxAttemptsSpinner.getValue();
        int delaySeconds = delaySecondsSpinner.getValue();

        BulkIPManagementWorkflow.ReleaseOperationResult result = workflow.releaseIpsWithRDNS(
                allocationIds, verify, maxAttempts, delaySeconds, this::updateProgress
        );

        Platform.runLater(() -> {
            if (result.success) {
                statusLabel.setText("✓ Release Complete");
                com.agency.mtacontrol.ui.theme.StyleUtils.applyBoldStatus(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.BoldStatus.SUCCESS);
            } else {
                statusLabel.setText("⚠ Release — " + result.releasedCount + " released, " + (result.totalIps - result.releasedCount) + " failed");
                com.agency.mtacontrol.ui.theme.StyleUtils.applyBoldStatus(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.BoldStatus.WARNING);
            }

            resultArea.setText(result.getSummary() + "\n\n" + result.message);

            // Refresh IPs to show updated state
            Platform.runLater(this::loadElasticIPs);
        });
    }

    private void executeReleaseNoRDNS(List<IPRow> selectedIPs) {
        // Confirmation already handled in executeOperation() before async call
        List<String> allocationIds = selectedIPs.stream()
                .map(IPRow::getAllocationId)
                .collect(Collectors.toList());

        BulkIPManagementWorkflow.ReleaseOperationResult result = workflow.releaseIpsWithoutRDNS(
                allocationIds, this::updateProgress
        );

        Platform.runLater(() -> {
            if (result.success) {
                statusLabel.setText("✓ Release Complete");
                com.agency.mtacontrol.ui.theme.StyleUtils.applyBoldStatus(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.BoldStatus.SUCCESS);
            } else {
                statusLabel.setText("⚠ Release — " + result.releasedCount + " released, " + (result.totalIps - result.releasedCount) + " failed");
                com.agency.mtacontrol.ui.theme.StyleUtils.applyBoldStatus(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.BoldStatus.WARNING);
            }

            resultArea.setText(result.getSummary() + "\n\n" + result.message);

            // Refresh IPs to show updated state
            Platform.runLater(this::loadElasticIPs);
        });
    }

    private void executeFilterByPTR(List<IPRow> selectedIPs) {
        List<String> allocationIds = selectedIPs.stream()
                .map(IPRow::getAllocationId)
                .collect(Collectors.toList());

        BulkIPManagementWorkflow.PTRFilterResult result = workflow.filterByPtrPresence(allocationIds);

        Platform.runLater(() -> {
            statusLabel.setText("✓ Analysis Complete");
            com.agency.mtacontrol.ui.theme.StyleUtils.applyBoldStatus(statusLabel, com.agency.mtacontrol.ui.theme.StyleUtils.BoldStatus.SUCCESS);

            StringBuilder sb = new StringBuilder();
            sb.append(result.getSummary()).append("\n\n");

            if (!result.ipsWithPtr.isEmpty()) {
                sb.append("IPs WITH PTR:\n");
                result.ipsWithPtr.forEach(id -> sb.append("  - ").append(id).append("\n"));
                sb.append("\n");
            }

            if (!result.ipsWithoutPtr.isEmpty()) {
                sb.append("IPs WITHOUT PTR:\n");
                result.ipsWithoutPtr.forEach(id -> sb.append("  - ").append(id).append("\n"));
            }

            resultArea.setText(sb.toString());
        });
    }

    private void updateProgress(String message, int current, int total) {
        Platform.runLater(() -> {
            double progress = total > 0 ? (double) current / total : 0;
            progressBar.setProgress(progress);
            progressLabel.setText(message + " (" + current + "/" + total + ")");
            if (activeProgressDialog != null) {
                activeProgressDialog.setStatus(message + " (" + current + "/" + total + ")");
                // Keep modal dialog open until the finally block closes it,
                // so clamp determinate progress to just under 1.0 here.
                activeProgressDialog.setProgress(Math.min(progress, 0.99));
            }
        });
    }

    private void showError(String title, String message) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.setTitle(title);
        alert.setHeaderText(null);
        alert.setContentText(message);
        alert.showAndWait();
    }
}
