package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.model.Server;
import com.agency.mtacontrol.model.Vault;
import com.agency.mtacontrol.security.VaultService;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import javafx.application.Platform;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.stage.Modality;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;
import com.agency.mtacontrol.ui.components.DialogStyler;
import com.agency.mtacontrol.ui.theme.AppTheme;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.xbill.DNS.*;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import com.agency.mtacontrol.service.ThreadPoolManager;
import java.util.stream.Collectors;

/**
 * SPF/DMARC Records Viewer Dialog.
 * Shows all configured SPF groups with expected vs actual DNS records.
 */
public class SpfRecordsViewerDialog extends Dialog<Void> {

    private static final Logger log = LoggerFactory.getLogger(SpfRecordsViewerDialog.class);

    private static final String COLOR_PRIMARY = AppTheme.PRIMARY;
    private static final String COLOR_SUCCESS = AppTheme.SUCCESS_DARK;
    private static final String COLOR_WARNING = AppTheme.WARNING;
    private static final String COLOR_DANGER = AppTheme.DANGER;
    private static final String COLOR_MUTED = AppTheme.NEUTRAL_DARK;

    private final VaultService vaultService;
    private final List<Server> servers;
    private final ObservableList<SpfGroupRow> groupRows = FXCollections.observableArrayList();
    private final ObservableList<SpfGroupRow> filteredRows = FXCollections.observableArrayList();
    private String activeFilter = "All";
    private TableView<SpfGroupRow> table;
    private Label statusLabel;
    private ProgressIndicator loadingIndicator;

    public SpfRecordsViewerDialog(VaultService vaultService, List<Server> servers) {
        this.vaultService = vaultService;
        this.servers = servers != null ? servers : Collections.emptyList();

        setTitle("SPF/DMARC Records Viewer");
        initModality(Modality.APPLICATION_MODAL);
        setResizable(true);

        DialogPane dialogPane = getDialogPane();
        // [AGENT-FIX] Responsive sizing — adapts to screen resolution
        javafx.geometry.Rectangle2D screenBounds = javafx.stage.Screen.getPrimary().getVisualBounds();
        dialogPane.setPrefWidth(Math.min(screenBounds.getWidth() * 0.7, screenBounds.getWidth() - 100));
        dialogPane.setPrefHeight(Math.min(screenBounds.getHeight() * 0.75, screenBounds.getHeight() - 80));
        dialogPane.setMinWidth(900);
        dialogPane.setMinHeight(550);
        dialogPane.getButtonTypes().addAll(ButtonType.CLOSE);
        dialogPane.setContent(buildContent());
        dialogPane.setStyle("-fx-background-color: " + AppTheme.surface() + ";");

        setOnShown(e -> loadSpfGroups());

        DialogStyler.applyStandardStyling(this);
    }

    private VBox buildContent() {
        VBox content = new VBox(16);
        content.setPadding(new Insets(20));

        // Header
        HBox header = new HBox(12);
        header.setAlignment(Pos.CENTER_LEFT);

        FontIcon icon = new FontIcon(FontAwesomeSolid.SHIELD_ALT);
        icon.setIconSize(24);
        icon.setIconColor(Color.web(COLOR_PRIMARY));

        Label title = new Label("SPF & DMARC Records");
        title.setStyle("-fx-font-size: 20px; -fx-font-weight: bold; -fx-text-fill: " + AppTheme.BG_DARK + ";");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        loadingIndicator = new ProgressIndicator();
        loadingIndicator.setPrefSize(20, 20);
        loadingIndicator.setVisible(false);

        Button refreshBtn = new Button("Refresh DNS");
        refreshBtn.setStyle("-fx-background-color: " + COLOR_PRIMARY + "; -fx-text-fill: white; " +
                "-fx-font-weight: 600; -fx-padding: 8 16; -fx-background-radius: 4; -fx-cursor: hand;");
        FontIcon refreshIcon = new FontIcon(FontAwesomeSolid.SYNC);
        refreshIcon.setIconSize(12);
        refreshIcon.setIconColor(Color.WHITE);
        refreshBtn.setGraphic(refreshIcon);
        refreshBtn.setOnAction(e -> refreshDnsRecords());

        header.getChildren().addAll(icon, title, spacer, loadingIndicator, refreshBtn);

        statusLabel = new Label("Loading SPF groups...");
        statusLabel.setStyle("-fx-font-size: 13px; -fx-text-fill: " + COLOR_MUTED + ";");

        // Filter buttons
        ToggleButton allFilter = new ToggleButton("All");
        ToggleButton matchFilter = new ToggleButton("Match");
        ToggleButton mismatchFilter = new ToggleButton("Mismatch");
        ToggleButton notSetFilter = new ToggleButton("Not Set");

        ToggleGroup filterGroup = new ToggleGroup();
        allFilter.setToggleGroup(filterGroup);
        matchFilter.setToggleGroup(filterGroup);
        mismatchFilter.setToggleGroup(filterGroup);
        notSetFilter.setToggleGroup(filterGroup);
        allFilter.setSelected(true);

        String filterBtnStyle = "-fx-background-color: " + AppTheme.surface() + "; -fx-border-color: " + AppTheme.border() +
            "; -fx-border-radius: 4; -fx-background-radius: 4; -fx-padding: 4 12; -fx-font-size: 12px; -fx-cursor: hand;";
        String filterBtnSelectedStyle = "-fx-background-color: " + AppTheme.PRIMARY + "; -fx-text-fill: white; " +
            "-fx-border-color: " + AppTheme.PRIMARY + "; -fx-border-radius: 4; -fx-background-radius: 4; -fx-padding: 4 12; -fx-font-size: 12px;";

        for (ToggleButton btn : new ToggleButton[]{allFilter, matchFilter, mismatchFilter, notSetFilter}) {
            btn.setStyle(filterBtnStyle);
            btn.selectedProperty().addListener((obs, old, sel) -> btn.setStyle(sel ? filterBtnSelectedStyle : filterBtnStyle));
        }

        allFilter.setOnAction(e -> applyFilter("All"));
        matchFilter.setOnAction(e -> applyFilter("Match"));
        mismatchFilter.setOnAction(e -> applyFilter("Mismatch"));
        notSetFilter.setOnAction(e -> applyFilter("Not Set"));

        // Prevent deselecting all buttons
        filterGroup.selectedToggleProperty().addListener((obs, oldToggle, newToggle) -> {
            if (newToggle == null) oldToggle.setSelected(true);
        });

        HBox filterBar = new HBox(4, allFilter, matchFilter, mismatchFilter, notSetFilter);
        filterBar.setAlignment(Pos.CENTER_LEFT);

        // Main table
        table = createTable();
        VBox.setVgrow(table, Priority.ALWAYS);

        // Legend
        HBox legend = createLegend();

        content.getChildren().addAll(header, statusLabel, filterBar, table, legend);
        return content;
    }

    private TableView<SpfGroupRow> createTable() {
        TableView<SpfGroupRow> tableView = new TableView<>(filteredRows);
        tableView.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        tableView.setPlaceholder(new Label("No SPF groups configured. Use the IP Renewal Wizard to create groups."));

        // Group Name column
        TableColumn<SpfGroupRow, String> nameCol = new TableColumn<>("Group");
        nameCol.setCellValueFactory(c -> c.getValue().groupNameProperty());
        nameCol.setPrefWidth(120);
        nameCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setGraphic(null);
                } else {
                    HBox box = new HBox(6);
                    box.setAlignment(Pos.CENTER_LEFT);
                    FontIcon groupIcon = new FontIcon(FontAwesomeSolid.LAYER_GROUP);
                    groupIcon.setIconSize(12);
                    groupIcon.setIconColor(Color.web(COLOR_PRIMARY));
                    Label label = new Label(item);
                    label.setStyle("-fx-font-weight: 600;");
                    box.getChildren().addAll(groupIcon, label);
                    setGraphic(box);
                }
            }
        });

        // Domain column
        TableColumn<SpfGroupRow, String> domainCol = new TableColumn<>("Domain");
        domainCol.setCellValueFactory(c -> c.getValue().domainProperty());
        domainCol.setPrefWidth(150);

        // Configured IPs column
        TableColumn<SpfGroupRow, String> ipsCol = new TableColumn<>("Configured IPs");
        ipsCol.setCellValueFactory(c -> c.getValue().configuredIpsProperty());
        ipsCol.setPrefWidth(180);
        ipsCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setTooltip(null);
                } else {
                    String display = item.length() > 30 ? item.substring(0, 27) + "..." : item;
                    setText(display);
                    setStyle("-fx-font-family: monospace; -fx-font-size: 11px;");
                    if (item.length() > 30) setTooltip(new Tooltip(item));
                }
            }
        });

        // Expected SPF column
        TableColumn<SpfGroupRow, String> expectedCol = new TableColumn<>("Expected SPF");
        expectedCol.setCellValueFactory(c -> c.getValue().expectedSpfProperty());
        expectedCol.setPrefWidth(200);
        expectedCol.setCellFactory(col -> createRecordCell());

        // Actual SPF column
        TableColumn<SpfGroupRow, String> actualCol = new TableColumn<>("Actual DNS");
        actualCol.setCellValueFactory(c -> c.getValue().actualSpfProperty());
        actualCol.setPrefWidth(200);
        actualCol.setCellFactory(col -> createRecordCell());

        // Match Status column
        TableColumn<SpfGroupRow, String> matchCol = new TableColumn<>("Status");
        matchCol.setCellValueFactory(c -> c.getValue().matchStatusProperty());
        matchCol.setPrefWidth(100);
        matchCol.setCellFactory(col -> createStatusCell());

        // Instances column
        TableColumn<SpfGroupRow, String> instancesCol = new TableColumn<>("Instances");
        instancesCol.setCellValueFactory(c -> c.getValue().instancesProperty());
        instancesCol.setPrefWidth(100);

        tableView.getColumns().addAll(nameCol, domainCol, ipsCol, expectedCol, actualCol, matchCol, instancesCol);

        // Context menu
        ContextMenu contextMenu = new ContextMenu();
        MenuItem copyExpected = new MenuItem("Copy Expected SPF");
        copyExpected.setOnAction(e -> {
            SpfGroupRow row = tableView.getSelectionModel().getSelectedItem();
            if (row != null) {
                copyToClipboard(row.expectedSpf.get());
                ToastNotification.success("Expected SPF copied");
            }
        });
        MenuItem copyActual = new MenuItem("Copy Actual SPF");
        copyActual.setOnAction(e -> {
            SpfGroupRow row = tableView.getSelectionModel().getSelectedItem();
            if (row != null) {
                copyToClipboard(row.actualSpf.get());
                ToastNotification.success("Actual SPF copied");
            }
        });
        MenuItem copyIps = new MenuItem("Copy IPs");
        copyIps.setOnAction(e -> {
            SpfGroupRow row = tableView.getSelectionModel().getSelectedItem();
            if (row != null) {
                copyToClipboard(row.configuredIps.get());
                ToastNotification.success("IPs copied");
            }
        });
        contextMenu.getItems().addAll(copyExpected, copyActual, copyIps);
        tableView.setContextMenu(contextMenu);

        // Double-click for details
        tableView.setRowFactory(tv -> {
            TableRow<SpfGroupRow> row = new TableRow<>();
            row.setOnMouseClicked(event -> {
                if (event.getClickCount() == 2 && !row.isEmpty()) {
                    showGroupDetails(row.getItem());
                }
            });
            return row;
        });

        return tableView;
    }

    private TableCell<SpfGroupRow, String> createRecordCell() {
        return new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setStyle("");
                    setTooltip(null);
                } else if (item.equals("Loading...") || item.equals("No IPs")) {
                    setText(item);
                    setStyle("-fx-text-fill: " + COLOR_MUTED + "; -fx-font-style: italic;");
                } else if (item.startsWith("Error:") || item.equals("Not found")) {
                    setText(item);
                    setStyle("-fx-text-fill: " + COLOR_DANGER + ";");
                } else {
                    String display = item.length() > 35 ? item.substring(0, 32) + "..." : item;
                    setText(display);
                    setStyle("-fx-font-family: monospace; -fx-font-size: 10px;");
                    setTooltip(new Tooltip(item));
                }
            }
        };
    }

    private TableCell<SpfGroupRow, String> createStatusCell() {
        return new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setGraphic(null);
                } else {
                    HBox box = new HBox(4);
                    box.setAlignment(Pos.CENTER_LEFT);
                    FontIcon icon;
                    String color;
                    switch (item) {
                        case "Match":
                            icon = new FontIcon(FontAwesomeSolid.CHECK_CIRCLE);
                            color = COLOR_SUCCESS;
                            break;
                        case "Mismatch":
                            icon = new FontIcon(FontAwesomeSolid.EXCLAMATION_TRIANGLE);
                            color = COLOR_WARNING;
                            break;
                        case "Not Set":
                            icon = new FontIcon(FontAwesomeSolid.TIMES_CIRCLE);
                            color = COLOR_DANGER;
                            break;
                        case "No IPs":
                            icon = new FontIcon(FontAwesomeSolid.QUESTION_CIRCLE);
                            color = COLOR_MUTED;
                            break;
                        default:
                            icon = new FontIcon(FontAwesomeSolid.SPINNER);
                            color = COLOR_MUTED;
                    }
                    icon.setIconSize(12);
                    icon.setIconColor(Color.web(color));
                    Label label = new Label(item);
                    label.setStyle("-fx-text-fill: " + color + "; -fx-font-size: 11px; -fx-font-weight: 600;");
                    box.getChildren().addAll(icon, label);
                    setGraphic(box);
                }
            }
        };
    }

    private HBox createLegend() {
        HBox legend = new HBox(20);
        legend.setAlignment(Pos.CENTER_LEFT);
        legend.setPadding(new Insets(12));
        legend.setStyle("-fx-background-color: " + AppTheme.bgSecondary() + "; -fx-background-radius: 6;");

        legend.getChildren().addAll(
                createLegendItem(FontAwesomeSolid.CHECK_CIRCLE, COLOR_SUCCESS, "Match — DNS matches expected"),
                createLegendItem(FontAwesomeSolid.EXCLAMATION_TRIANGLE, COLOR_WARNING, "Mismatch — DNS differs from expected"),
                createLegendItem(FontAwesomeSolid.TIMES_CIRCLE, COLOR_DANGER, "Not Set — No SPF record in DNS"),
                createLegendItem(FontAwesomeSolid.INFO_CIRCLE, COLOR_PRIMARY, "Double-click row for details")
        );

        return legend;
    }

    private HBox createLegendItem(FontAwesomeSolid iconType, String color, String text) {
        HBox item = new HBox(4);
        item.setAlignment(Pos.CENTER_LEFT);
        FontIcon icon = new FontIcon(iconType);
        icon.setIconSize(12);
        icon.setIconColor(Color.web(color));
        Label label = new Label(text);
        label.setStyle("-fx-font-size: 11px; -fx-text-fill: " + COLOR_MUTED + ";");
        item.getChildren().addAll(icon, label);
        return item;
    }

    private void loadSpfGroups() {
        groupRows.clear();
        filteredRows.clear();
        loadingIndicator.setVisible(true);
        statusLabel.setText("Loading SPF groups from vault...");

        CompletableFuture.runAsync(() -> {
            try {
                List<SpfGroupConfig> groups = loadSavedSpfGroups();

                Platform.runLater(() -> {
                    if (groups.isEmpty()) {
                        statusLabel.setText("No SPF groups configured.");
                        loadingIndicator.setVisible(false);
                        return;
                    }

                    // Create rows for each group
                    for (SpfGroupConfig group : groups) {
                        SpfGroupRow row = new SpfGroupRow();
                        row.config = group;
                        row.groupName.set(group.name != null ? group.name : "Unnamed");
                        row.domain.set(group.dnsDomain != null ? group.dnsDomain : group.subdomain);
                        row.instanceIds = group.instanceIds != null ? group.instanceIds : new ArrayList<>();
                        row.instanceNames = resolveInstanceNames(row.instanceIds);
                        row.instances.set(row.instanceNames.size() + " instance(s)");

                        // Get IPs for this group's instances
                        List<String> ips = getIpsForInstances(row.instanceIds);
                        row.ips = ips;
                        row.configuredIps.set(ips.isEmpty() ? "No IPs" : String.join(", ", ips));

                        // Build expected SPF
                        if (ips.isEmpty()) {
                            row.expectedSpf.set("No IPs");
                            row.matchStatus.set("No IPs");
                        } else {
                            String expectedSpf = buildSpfRecord(ips, group.spfPolicy);
                            row.expectedSpf.set(expectedSpf);
                            row.matchStatus.set("Loading");
                        }

                        row.actualSpf.set("Loading...");
                        groupRows.add(row);
                    }

                    statusLabel.setText(groups.size() + " SPF group(s) loaded. Fetching DNS records...");
                    applyFilter(activeFilter);
                    refreshDnsRecords();
                });

            } catch (Exception e) {
                log.error("Failed to load SPF groups", e);
                Platform.runLater(() -> {
                    statusLabel.setText("Error loading SPF groups: " + com.agency.mtacontrol.service.ErrorSuggestionEngine.friendly(e));
                    loadingIndicator.setVisible(false);
                });
            }
        }, ThreadPoolManager.get().ioPool(), ThreadPoolManager.get().ioPool(), ThreadPoolManager.get().ioPool())
    }

    private List<String> getIpsForInstances(List<String> instanceIds) {
        if (instanceIds == null || instanceIds.isEmpty()) return Collections.emptyList();

        List<String> ips = new ArrayList<>();
        for (Server server : servers) {
            if (instanceIds.contains(server.getId())) {
                // Add primary public IP
                if (server.getPrimaryPublicIp() != null && !server.getPrimaryPublicIp().isEmpty()) {
                    ips.add(server.getPrimaryPublicIp());
                }
            }
        }
        return ips;
    }

    private String buildSpfRecord(List<String> ips, String policy) {
        if (ips.isEmpty()) return "No IPs configured";
        StringBuilder sb = new StringBuilder("v=spf1");
        for (String ip : ips) {
            sb.append(" ip4:").append(ip);
        }
        sb.append(" ").append(policy != null ? policy : "-all");
        return sb.toString();
    }

    private void refreshDnsRecords() {
        if (groupRows.isEmpty()) {
            loadingIndicator.setVisible(false);
            return;
        }

        loadingIndicator.setVisible(true);
        statusLabel.setText("Querying DNS records...");

        CompletableFuture.runAsync(() -> {
            int completed = 0;
            for (SpfGroupRow row : groupRows) {
                if (row.ips == null || row.ips.isEmpty()) {
                    Platform.runLater(() -> {
                        row.actualSpf.set("N/A");
                        row.matchStatus.set("No IPs");
                    });
                    completed++;
                    continue;
                }

                String domain = row.domain.get();
                String subdomain = row.config != null ? row.config.subdomain : null;

                // Build full domain for SPF lookup
                String spfDomain = (subdomain != null && !subdomain.isEmpty()) ?
                        subdomain + "." + domain : domain;

                String actualSpf = lookupTxtRecord(spfDomain, "v=spf1");
                String matchStatus = determineMatchStatus(row.expectedSpf.get(), actualSpf);

                final String finalActual = actualSpf;
                final String finalMatch = matchStatus;
                final int count = ++completed;

                Platform.runLater(() -> {
                    row.actualSpf.set(finalActual);
                    row.matchStatus.set(finalMatch);
                    statusLabel.setText("Queried " + count + "/" + groupRows.size() + " domains...");
                });
            }

            Platform.runLater(() -> {
                loadingIndicator.setVisible(false);
                long matching = groupRows.stream().filter(r -> "Match".equals(r.matchStatus.get())).count();
                long notSet = groupRows.stream().filter(r -> "Not Set".equals(r.matchStatus.get())).count();
                statusLabel.setText(String.format("%d groups — %d matching, %d not set in DNS",
                        groupRows.size(), matching, notSet));
                applyFilter(activeFilter);
            });
        }, ThreadPoolManager.get().ioPool(), ThreadPoolManager.get().ioPool(), ThreadPoolManager.get().ioPool())
    }

    private String determineMatchStatus(String expected, String actual) {
        if (expected == null || expected.equals("No IPs")) return "No IPs";
        if (actual == null || actual.equals("Not found")) return "Not Set";
        if (actual.startsWith("Error:")) return "Error";

        // Normalize and compare (ignore whitespace differences)
        String normExpected = expected.replaceAll("\\s+", " ").trim().toLowerCase();
        String normActual = actual.replaceAll("\\s+", " ").trim().toLowerCase();

        if (normExpected.equals(normActual)) return "Match";

        // Check if all expected IPs are in the actual record
        Set<String> expectedIps = extractIps(expected);
        Set<String> actualIps = extractIps(actual);

        if (actualIps.containsAll(expectedIps)) return "Match";

        return "Mismatch";
    }

    private Set<String> extractIps(String spfRecord) {
        Set<String> ips = new HashSet<>();
        if (spfRecord == null) return ips;

        String[] parts = spfRecord.split("\\s+");
        for (String part : parts) {
            if (part.startsWith("ip4:")) {
                ips.add(part.substring(4));
            }
        }
        return ips;
    }

    private String lookupTxtRecord(String domain, String prefix) {
        try {
            Lookup lookup = new Lookup(domain, Type.TXT);
            lookup.setResolver(new SimpleResolver());
            lookup.run();

            if (lookup.getResult() == Lookup.SUCCESSFUL) {
                org.xbill.DNS.Record[] records = lookup.getAnswers();
                if (records != null) {
                    for (org.xbill.DNS.Record record : records) {
                        if (record instanceof TXTRecord) {
                            TXTRecord txt = (TXTRecord) record;
                            StringBuilder sb = new StringBuilder();
                            for (Object s : txt.getStrings()) {
                                sb.append(s.toString());
                            }
                            String value = sb.toString();
                            if (prefix == null || value.startsWith(prefix)) {
                                return value;
                            }
                        }
                    }
                }
            }
            return "Not found";
        } catch (Exception e) {
            log.warn("DNS lookup failed for {}: {}", domain, e.getMessage());
            return "Error: " + com.agency.mtacontrol.service.ErrorSuggestionEngine.friendly(e);
        }
    }

    private List<SpfGroupConfig> loadSavedSpfGroups() {
        List<SpfGroupConfig> groups = new ArrayList<>();
        if (vaultService == null) return groups;

        Vault vault = vaultService.getCurrentVault();
        if (vault == null) return groups;

        Vault.Settings settings = vault.getSettings();
        if (settings == null) return groups;

        String json = settings.getSavedSpfGroups();
        if (json == null || json.isEmpty()) return groups;

        try {
            ObjectMapper mapper = new ObjectMapper();
            return mapper.readValue(json, new TypeReference<List<SpfGroupConfig>>() {});
        } catch (Exception e) {
            log.error("Failed to parse saved SPF groups", e);
            return groups;
        }
    }

    private List<String> resolveInstanceNames(List<String> instanceIds) {
        if (instanceIds == null || instanceIds.isEmpty()) return Collections.emptyList();

        Map<String, String> idToName = servers.stream()
                .collect(Collectors.toMap(
                        Server::getId,
                        s -> s.getLabel() != null ? s.getLabel() : s.getId(),
                        (a, b) -> a
                ));

        return instanceIds.stream()
                .map(id -> idToName.getOrDefault(id, id))
                .collect(Collectors.toList());
    }

    private void applyFilter(String filter) {
        activeFilter = filter;
        filteredRows.clear();
        if ("All".equals(filter)) {
            filteredRows.addAll(groupRows);
        } else {
            for (SpfGroupRow row : groupRows) {
                if (filter.equals(row.matchStatus.get())) {
                    filteredRows.add(row);
                }
            }
        }
        table.refresh();
    }

    private void showGroupDetails(SpfGroupRow row) {
        Dialog<Void> detailDialog = new Dialog<>();
        detailDialog.setTitle("SPF Record Details");
        detailDialog.initOwner(getDialogPane().getScene().getWindow());

        VBox content = new VBox(12);
        content.setPadding(new Insets(20));
        content.setStyle("-fx-background-color: " + AppTheme.bgPrimary() + ";");

        // Header with group name and status badge
        HBox header = new HBox(12);
        header.setAlignment(Pos.CENTER_LEFT);
        Label titleLabel = new Label(row.groupName.get());
        titleLabel.setStyle("-fx-font-size: 18px; -fx-font-weight: 700; -fx-text-fill: " + AppTheme.textPrimary() + ";");

        Label statusBadge = new Label(row.matchStatus.get());
        String badgeColor = switch (row.matchStatus.get()) {
            case "Match" -> AppTheme.SUCCESS;
            case "Mismatch" -> AppTheme.WARNING;
            default -> AppTheme.DANGER;
        };
        statusBadge.setStyle("-fx-background-color: " + badgeColor + "; -fx-text-fill: white; " +
            "-fx-padding: 2 8; -fx-background-radius: 10; -fx-font-size: 11px; -fx-font-weight: bold;");
        header.getChildren().addAll(titleLabel, statusBadge);

        // Info rows
        VBox details = new VBox(8);
        details.getChildren().addAll(
            createDetailRow("Domain", row.domain.get()),
            createDetailRow("Configured IPs", row.configuredIps.get()),
            createDetailRow("Instances", row.instances.get())
        );

        // Expected vs Actual comparison
        Label expectedLabel = new Label("Expected SPF Record:");
        expectedLabel.setStyle("-fx-font-size: 12px; -fx-font-weight: 600; -fx-text-fill: " + AppTheme.textSecondary() + ";");
        TextArea expectedText = new TextArea(row.expectedSpf.get());
        expectedText.setEditable(false);
        expectedText.setWrapText(true);
        expectedText.setPrefRowCount(3);
        expectedText.setStyle("-fx-font-family: 'Monospace'; -fx-font-size: 12px; -fx-background-color: " + AppTheme.bgSecondary() + ";");

        Label actualLabel = new Label("Actual DNS Record:");
        actualLabel.setStyle("-fx-font-size: 12px; -fx-font-weight: 600; -fx-text-fill: " + AppTheme.textSecondary() + ";");
        TextArea actualText = new TextArea(row.actualSpf.get() != null ? row.actualSpf.get() : "No record found");
        actualText.setEditable(false);
        actualText.setWrapText(true);
        actualText.setPrefRowCount(3);
        actualText.setStyle("-fx-font-family: 'Monospace'; -fx-font-size: 12px; -fx-background-color: " + AppTheme.bgSecondary() + ";");

        content.getChildren().addAll(header, new Separator(), details,
            expectedLabel, expectedText, actualLabel, actualText);

        detailDialog.getDialogPane().setContent(content);
        detailDialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
        detailDialog.getDialogPane().setPrefWidth(600);
        detailDialog.showAndWait();
    }

    private HBox createDetailRow(String label, String value) {
        HBox row = new HBox(8);
        row.setAlignment(Pos.CENTER_LEFT);
        Label l = new Label(label + ":");
        l.setStyle("-fx-font-size: 13px; -fx-font-weight: 600; -fx-text-fill: " + AppTheme.textSecondary() + "; -fx-min-width: 120;");
        Label v = new Label(value);
        v.setStyle("-fx-font-size: 13px; -fx-text-fill: " + AppTheme.textPrimary() + ";");
        row.getChildren().addAll(l, v);
        return row;
    }

    private void copyToClipboard(String text) {
        if (text == null) return;
        ClipboardContent content = new ClipboardContent();
        content.putString(text);
        Clipboard.getSystemClipboard().setContent(content);
    }

    // Row data class
    private static class SpfGroupRow {
        SpfGroupConfig config;
        List<String> instanceIds = new ArrayList<>();
        List<String> instanceNames = new ArrayList<>();
        List<String> ips = new ArrayList<>();

        final SimpleStringProperty groupName = new SimpleStringProperty();
        final SimpleStringProperty domain = new SimpleStringProperty();
        final SimpleStringProperty configuredIps = new SimpleStringProperty();
        final SimpleStringProperty expectedSpf = new SimpleStringProperty();
        final SimpleStringProperty actualSpf = new SimpleStringProperty();
        final SimpleStringProperty matchStatus = new SimpleStringProperty();
        final SimpleStringProperty instances = new SimpleStringProperty();

        public SimpleStringProperty groupNameProperty() { return groupName; }
        public SimpleStringProperty domainProperty() { return domain; }
        public SimpleStringProperty configuredIpsProperty() { return configuredIps; }
        public SimpleStringProperty expectedSpfProperty() { return expectedSpf; }
        public SimpleStringProperty actualSpfProperty() { return actualSpf; }
        public SimpleStringProperty matchStatusProperty() { return matchStatus; }
        public SimpleStringProperty instancesProperty() { return instances; }
    }

    // Config class matching IPRenewalWizard.SpfGroupConfig
    public static class SpfGroupConfig {
        public String name;
        public String subdomain;
        public String spfPolicy = "-all";
        public String dmarcPolicy = "quarantine";
        public String dmarcEmail;
        public List<String> instanceIds = new ArrayList<>();
        public String dnsProvider = "DeSec";
        public String dnsAccount;
        public String dnsDomain;
    }
}
