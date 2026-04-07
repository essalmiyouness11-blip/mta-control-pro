package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.model.Credentials;
import com.agency.mtacontrol.model.Server;
import com.agency.mtacontrol.model.Vault;
import com.agency.mtacontrol.security.VaultService;
import com.agency.mtacontrol.service.OperationManager;
import com.agency.mtacontrol.service.OperationManager.Operation;
import com.agency.mtacontrol.service.OperationManager.OperationResult;
import com.agency.mtacontrol.service.OperationManager.OperationType;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.scene.control.cell.CheckBoxTableCell;
import com.agency.mtacontrol.service.ssh.SshConnectionService;
import com.agency.mtacontrol.service.ssh.SshCredentialResolver;
import com.agency.mtacontrol.ui.theme.AppTheme;
import com.agency.mtacontrol.ui.theme.StyleUtils;
import com.agency.mtacontrol.service.ThreadPoolManager;

import javafx.application.Platform;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.*;
import com.agency.mtacontrol.service.ThreadPoolManager;

import javafx.stage.DirectoryChooser;
import javafx.scene.paint.Color;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.agency.mtacontrol.service.ThreadPoolManager;

import com.agency.mtacontrol.model.DkimKeyRecord;
import com.agency.mtacontrol.service.ThreadPoolManager;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import com.agency.mtacontrol.service.ThreadPoolManager;

/**
 * Standalone JavaFX VBox pane for managing DKIM keys and signing configuration
 * across PMTA servers. Scans servers via SSH to discover existing DKIM keys
 * and displays real data in a professional dashboard layout.
 */
public class PmtaDkimPane extends VBox {

    private static final Logger log = LoggerFactory.getLogger(PmtaDkimPane.class);

    private static final Pattern DOMAIN_KEY_PATTERN = Pattern.compile(
            "domain-key\\s+(\\S+)\\s*,\\s*(\\S+)\\s*,\\s*(\\S+)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern KEY_SIZE_PATTERN = Pattern.compile(
            "Private-Key:\\s*\\((\\d+)\\s*bit\\)", Pattern.CASE_INSENSITIVE);

    private final VaultService vaultService;
    private final SshConnectionService sshService;
    private final List<Server> allServers;  // mutable list – cleared/repopulated by refreshServers()

    // Data
    private final ConcurrentHashMap<String, List<DkimKeyInfo>> serverKeyMap = new ConcurrentHashMap<>();
    private final ObservableList<DkimKeyInfo> keyList = FXCollections.observableArrayList();

    // Summary cards
    private MetricCard totalKeysCard;
    private MetricCard serversCard;
    private MetricCard validCard;
    private MetricCard issuesCard;

    // Table
    private TableView<DkimKeyInfo> keysTable;

    // Details panel
    private VBox detailsPane;
    private TextArea publicKeyArea;
    private TextArea dnsRecordArea;
    private Button copyDnsButton;

    // Empty state container
    private StackPane contentContainer;

    // Loading state UI
    private HBox loadingBar;
    private Label scanLabel;

    // Scan state
    private volatile boolean scanning = false;

    public PmtaDkimPane(VaultService vaultService, List<Server> allServers) {
        super(AppTheme.SPACING_LG);
        this.vaultService = vaultService;
        this.allServers = new ArrayList<>(allServers != null ? allServers : Collections.emptyList());
        this.sshService = new SshConnectionService();

        setPadding(new Insets(0));
        setStyle("-fx-background-color: " + AppTheme.bgPrimary() + ";");

        buildUI();

        // Populate the table with all servers immediately (server-centric view)
        populateServerRows();
    }

    /**
     * Refresh the server list and repopulate the table.
     * Called by MainController when server discovery completes.
     */
    public void refreshServers(List<Server> updatedServers) {
        this.allServers.clear();
        this.allServers.addAll(updatedServers != null ? updatedServers : Collections.emptyList());
        Platform.runLater(() -> populateServerRows());
    }

    // ==================== UI Construction ====================

    private void buildUI() {
        VBox mainContent = new VBox(AppTheme.SPACING_LG);
        mainContent.setPadding(new Insets(AppTheme.SPACING_XXL));

        mainContent.getChildren().addAll(
                buildHeader(),
                buildMetricCardsRow(),
                buildToolbar(),
                buildContentArea()
        );

        ScrollPane scrollPane = new ScrollPane(mainContent);
        scrollPane.setFitToWidth(true);
        scrollPane.setFitToHeight(true);
        scrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scrollPane.setStyle("-fx-background-color: transparent;");
        getChildren().add(scrollPane);
        VBox.setVgrow(scrollPane, Priority.ALWAYS);
    }

    private VBox buildHeader() {
        VBox header = new VBox(AppTheme.SPACING_XS);

        Label title = new Label("DKIM & Signing");
        title.setStyle(String.format(
                "-fx-font-size: %.0fpx; -fx-font-weight: %s; -fx-text-fill: %s;",
                AppTheme.FONT_XXL, AppTheme.FONT_WEIGHT_BOLD, AppTheme.textPrimary()));

        Label subtitle = new Label("Manage DKIM keys and signing configuration across your PMTA servers");
        subtitle.setStyle(String.format(
                "-fx-font-size: %.0fpx; -fx-text-fill: %s;",
                AppTheme.FONT_MD, AppTheme.textSecondary()));

        header.getChildren().addAll(title, subtitle);
        return header;
    }

    private FlowPane buildMetricCardsRow() {
        totalKeysCard = new MetricCard("Total Keys", FontAwesomeSolid.KEY, "0", "Discovered DKIM keys");
        serversCard = new MetricCard("Servers Scanned", FontAwesomeSolid.SERVER, "0", "Servers checked");
        validCard = new MetricCard("Valid", FontAwesomeSolid.CHECK_CIRCLE, "0", "Keys with signing enabled");
        issuesCard = new MetricCard("Issues", FontAwesomeSolid.EXCLAMATION_TRIANGLE, "0", "Missing or not signing");

        totalKeysCard.setStatus(MetricCard.Status.INFO);
        serversCard.setStatus(MetricCard.Status.INFO);
        validCard.setStatus(MetricCard.Status.NORMAL);
        issuesCard.setStatus(MetricCard.Status.NEUTRAL);

        for (MetricCard card : new MetricCard[]{totalKeysCard, serversCard, validCard, issuesCard}) {
            card.setMinWidth(200);
            card.setPrefWidth(250);
            card.setMaxWidth(350);
        }

        FlowPane row = new FlowPane(AppTheme.SPACING_LG, AppTheme.SPACING_LG);
        row.getChildren().addAll(totalKeysCard, serversCard, validCard, issuesCard);
        return row;
    }

    private FlowPane buildToolbar() {
        FlowPane toolbar = new FlowPane(AppTheme.SPACING_SM, AppTheme.SPACING_SM);
        toolbar.setAlignment(Pos.CENTER_LEFT);
        toolbar.setPadding(new Insets(AppTheme.SPACING_SM, 0, AppTheme.SPACING_SM, 0));

        Button scanBtn = createToolbarButton("Scan Selected", FontAwesomeSolid.SYNC);
        StyleUtils.applyPrimaryButton(scanBtn);
        scanBtn.setOnAction(e -> {
            List<DkimKeyInfo> selected = keyList.stream()
                .filter(k -> k.selected.get())
                .collect(Collectors.toList());
            if (selected.isEmpty()) {
                // If none selected, prompt user
                ToastNotification.show("Select servers to scan, or use Select All checkbox",
                        ToastNotification.Type.INFO, 3000);
            } else {
                scanSelectedServers(selected);
            }
        });

        Button generateBtn = createToolbarButton("Generate DKIM Keys", FontAwesomeSolid.PLUS_CIRCLE);
        StyleUtils.applySuccessButton(generateBtn);
        generateBtn.setOnAction(e -> openGenerateDialog());

        Button checkDnsBtn = createToolbarButton("Check DNS", FontAwesomeSolid.GLOBE);
        StyleUtils.applySecondaryButton(checkDnsBtn);
        checkDnsBtn.setOnAction(e -> openDnsCheckerDialog());

        Button exportBtn = createToolbarButton("Export Keys", FontAwesomeSolid.FILE_EXPORT);
        StyleUtils.applySecondaryButton(exportBtn);
        exportBtn.setOnAction(e -> exportKeys());

        toolbar.getChildren().addAll(scanBtn, generateBtn, checkDnsBtn, exportBtn);
        return toolbar;
    }

    private Button createToolbarButton(String text, FontAwesomeSolid icon) {
        FontIcon fi = new FontIcon(icon);
        fi.setIconSize(14);
        Button btn = new Button(text);
        btn.setGraphic(fi);
        return btn;
    }

    private VBox buildContentArea() {
        VBox content = new VBox(AppTheme.SPACING_MD);
        VBox.setVgrow(content, Priority.ALWAYS);

        // Loading bar (shown during scan, above table)
        ProgressIndicator scanProgress = new ProgressIndicator();
        scanProgress.setMaxSize(20, 20);
        scanLabel = new Label("Scanning servers...");
        scanLabel.setStyle("-fx-font-size: 12px; -fx-text-fill: " + AppTheme.textSecondary() + ";");
        loadingBar = new HBox(8, scanProgress, scanLabel);
        loadingBar.setAlignment(Pos.CENTER_LEFT);
        loadingBar.setPadding(new Insets(4, 0, 4, 0));
        loadingBar.setVisible(false);
        loadingBar.setManaged(false);

        // Server table (ALWAYS visible, never replaced by empty state)
        keysTable = buildKeysTable();
        keysTable.setMinHeight(200);
        keysTable.setPrefHeight(350);
        VBox.setVgrow(keysTable, Priority.ALWAYS);

        // Scan log (collapsible, below table, only visible during/after operations)
        scanLogPane = buildScanLogPane();
        scanLogPane.setVisible(false);
        scanLogPane.setManaged(false);

        // Details pane (shown only when a specific server row is clicked)
        detailsPane = buildDetailsPane();
        detailsPane.setVisible(false);
        detailsPane.setManaged(false);

        // Dummy contentContainer for backward compatibility with hideEmptyState()
        contentContainer = new StackPane();
        contentContainer.setVisible(false);
        contentContainer.setManaged(false);

        content.getChildren().addAll(loadingBar, keysTable, scanLogPane, detailsPane, contentContainer);
        return content;
    }

    private VBox scanLogPane;
    private javafx.scene.control.TextArea scanLogArea;

    private VBox buildScanLogPane() {
        VBox pane = new VBox(4);
        pane.setPadding(new Insets(0));

        HBox header = new HBox(8);
        header.setAlignment(Pos.CENTER_LEFT);
        header.setPadding(new Insets(6, 10, 6, 10));
        header.setStyle("-fx-background-color: " + AppTheme.bgSecondary() + "; -fx-background-radius: 6 6 0 0; " +
                "-fx-border-color: " + AppTheme.border() + "; -fx-border-width: 1 1 0 1; -fx-border-radius: 6 6 0 0;");

        FontIcon logIcon = new FontIcon(FontAwesomeSolid.TERMINAL);
        logIcon.setIconSize(12);
        logIcon.setIconColor(Color.web(AppTheme.textTertiary()));
        Label logTitle = new Label("Scan Log");
        logTitle.setStyle("-fx-font-size: 11px; -fx-font-weight: 600; -fx-text-fill: " + AppTheme.textSecondary() + ";");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button closeLogBtn = new Button("Hide");
        closeLogBtn.setStyle("-fx-background-color: transparent; -fx-text-fill: " + AppTheme.textTertiary() +
                "; -fx-font-size: 10px; -fx-cursor: hand;");
        closeLogBtn.setOnAction(e -> { scanLogPane.setVisible(false); scanLogPane.setManaged(false); });

        header.getChildren().addAll(logIcon, logTitle, spacer, closeLogBtn);

        scanLogArea = new javafx.scene.control.TextArea();
        scanLogArea.setEditable(false);
        scanLogArea.setPrefRowCount(5);
        scanLogArea.setMaxHeight(150);
        scanLogArea.setStyle("-fx-font-family: 'Consolas', 'SF Mono', 'DejaVu Sans Mono', 'Liberation Mono', monospace; -fx-font-size: 11px; " +
                "-fx-background-color: #1E1E1E; -fx-text-fill: #D4D4D4; " +
                "-fx-border-color: " + AppTheme.border() + "; -fx-border-width: 0 1 1 1; -fx-border-radius: 0 0 6 6;");

        pane.getChildren().addAll(header, scanLogArea);
        return pane;
    }

    private void appendScanLog(String message) {
        String timestamp = java.time.LocalTime.now().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss"));
        Platform.runLater(() -> {
            scanLogArea.appendText("[" + timestamp + "] " + message + "\n");
            // Auto-show log pane on first message
            if (!scanLogPane.isVisible()) {
                scanLogPane.setVisible(true);
                scanLogPane.setManaged(true);
            }
        });
    }

    @SuppressWarnings("unchecked")
    private TableView<DkimKeyInfo> buildKeysTable() {
        TableView<DkimKeyInfo> table = new TableView<>();
        table.setItems(keyList);
        table.setEditable(true);
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_ALL_COLUMNS);
        // Placeholder only shown when zero servers are configured
        EmptyState noServersState = new EmptyState(
            "No Servers Configured",
            "Add servers to your configuration to manage DKIM keys.",
            FontAwesomeSolid.SERVER
        );
        table.setPlaceholder(noServersState.compact());
        table.setPrefHeight(400);
        VBox.setVgrow(table, Priority.ALWAYS);

        // Checkbox column for multi-select
        TableColumn<DkimKeyInfo, Boolean> selectCol = new TableColumn<>();
        selectCol.setPrefWidth(40);
        selectCol.setMaxWidth(40);
        selectCol.setMinWidth(40);
        selectCol.setSortable(false);

        // Select-all checkbox in header
        CheckBox selectAllCheck = new CheckBox();
        selectAllCheck.setOnAction(e -> {
            boolean sel = selectAllCheck.isSelected();
            keyList.forEach(item -> item.selected.set(sel));
        });
        selectCol.setGraphic(selectAllCheck);

        selectCol.setCellValueFactory(cellData -> cellData.getValue().selected);
        selectCol.setCellFactory(col -> new CheckBoxTableCell<>());

        // Server column
        TableColumn<DkimKeyInfo, String> serverCol = new TableColumn<>("Server");
        serverCol.setCellValueFactory(cd -> new SimpleStringProperty(cd.getValue().server));
        serverCol.prefWidthProperty().bind(table.widthProperty().multiply(0.14));
        serverCol.setMinWidth(90);

        // Domain column
        TableColumn<DkimKeyInfo, String> domainCol = new TableColumn<>("Domain");
        domainCol.setCellValueFactory(cd -> new SimpleStringProperty(cd.getValue().domain));
        domainCol.prefWidthProperty().bind(table.widthProperty().multiply(0.20));
        domainCol.setMinWidth(120);
        domainCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setStyle("");
                } else {
                    setText(item);
                    setStyle("-fx-font-weight: bold; -fx-font-family: monospace;");
                }
            }
        });

        // Selector column
        TableColumn<DkimKeyInfo, String> selectorCol = new TableColumn<>("Selector");
        selectorCol.setCellValueFactory(cd -> new SimpleStringProperty(cd.getValue().selector));
        selectorCol.prefWidthProperty().bind(table.widthProperty().multiply(0.12));
        selectorCol.setMinWidth(70);
        selectorCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setStyle("");
                } else {
                    setText(item);
                    setStyle("-fx-font-family: monospace;");
                }
            }
        });

        // Key Path column
        TableColumn<DkimKeyInfo, String> pathCol = new TableColumn<>("Key Path");
        pathCol.setCellValueFactory(cd -> new SimpleStringProperty(cd.getValue().keyPath));
        pathCol.prefWidthProperty().bind(table.widthProperty().multiply(0.24));
        pathCol.setMinWidth(120);
        pathCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setTooltip(null);
                    setStyle("");
                } else {
                    String display = item.length() > 35 ? "..." + item.substring(item.length() - 32) : item;
                    setText(display);
                    setTooltip(new Tooltip(item));
                    setStyle("-fx-font-family: monospace; -fx-font-size: 11px;");
                }
            }
        });

        // Key Size column
        TableColumn<DkimKeyInfo, Number> sizeCol = new TableColumn<>("Key Size");
        sizeCol.setCellValueFactory(cd -> new SimpleIntegerProperty(cd.getValue().keySize));
        sizeCol.prefWidthProperty().bind(table.widthProperty().multiply(0.12));
        sizeCol.setMinWidth(70);
        sizeCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(Number item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null || item.intValue() == 0) {
                    setText(null);
                    setGraphic(null);
                    setStyle("");
                } else {
                    int bits = item.intValue();
                    setText(bits + " bit");
                    setAlignment(Pos.CENTER_RIGHT);
                    String color;
                    if (bits >= 2048) {
                        color = AppTheme.SUCCESS;
                    } else if (bits >= 1024) {
                        color = AppTheme.WARNING;
                    } else {
                        color = AppTheme.DANGER;
                    }
                    setStyle("-fx-text-fill: " + color + "; -fx-font-weight: bold;");
                }
            }
        });

        // Status column
        TableColumn<DkimKeyInfo, String> statusCol = new TableColumn<>("Status");
        statusCol.setCellValueFactory(cd -> new SimpleStringProperty(cd.getValue().status));
        statusCol.prefWidthProperty().bind(table.widthProperty().multiply(0.15));
        statusCol.setMinWidth(100);
        statusCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setGraphic(null);
                } else {
                    StatusBadge badge = createStatusBadge(item);
                    setGraphic(badge);
                    setText(null);
                }
            }
        });

        table.getColumns().addAll(selectCol, serverCol, domainCol, selectorCol, pathCol, sizeCol, statusCol);

        // Row selection listener
        table.getSelectionModel().selectedItemProperty().addListener((obs, oldVal, newVal) -> {
            if (newVal != null) {
                showKeyDetails(newVal);
            } else {
                hideDetails();
            }
        });

        return table;
    }

    private StatusBadge createStatusBadge(String status) {
        return switch (status) {
            case "Valid", "ACTIVE" -> new StatusBadge("Valid", StatusBadge.Status.SUCCESS, StatusBadge.Style.DOT);
            case "Missing Key", "FAILED" -> new StatusBadge("Missing Key", StatusBadge.Status.DANGER, StatusBadge.Style.DOT);
            case "Not Signing", "PENDING_DNS" -> new StatusBadge("Not Signing", StatusBadge.Status.WARNING, StatusBadge.Style.DOT);
            case "Not Scanned" -> new StatusBadge("Not Scanned", StatusBadge.Status.NEUTRAL, StatusBadge.Style.DOT);
            case "No Keys" -> new StatusBadge("No Keys", StatusBadge.Status.WARNING, StatusBadge.Style.DOT);
            default -> new StatusBadge(status, StatusBadge.Status.NEUTRAL, StatusBadge.Style.DOT);
        };
    }

    private VBox buildDetailsPane() {
        VBox pane = new VBox(AppTheme.SPACING_MD);
        pane.setPadding(new Insets(AppTheme.SPACING_LG));
        pane.setStyle(String.format(
                "-fx-background-color: %s; -fx-background-radius: 8; -fx-border-color: %s; -fx-border-radius: 8;",
                AppTheme.surface(), AppTheme.border()));

        Label detailsTitle = new Label("Key Details");
        detailsTitle.setStyle(String.format(
                "-fx-font-size: %.0fpx; -fx-font-weight: %s; -fx-text-fill: %s;",
                AppTheme.FONT_LG, AppTheme.FONT_WEIGHT_SEMIBOLD, AppTheme.textPrimary()));

        // Public key content
        Label pubKeyLabel = new Label("DKIM Public Key");
        pubKeyLabel.setStyle(String.format(
                "-fx-font-size: %.0fpx; -fx-font-weight: %s; -fx-text-fill: %s;",
                AppTheme.FONT_SM, AppTheme.FONT_WEIGHT_SEMIBOLD, AppTheme.textSecondary()));

        publicKeyArea = new TextArea();
        publicKeyArea.setEditable(false);
        publicKeyArea.setPrefRowCount(4);
        publicKeyArea.setWrapText(true);
        publicKeyArea.setStyle("-fx-font-family: monospace; -fx-font-size: 11px;");

        // DNS record preview
        Label dnsLabel = new Label("Expected DNS TXT Record");
        dnsLabel.setStyle(String.format(
                "-fx-font-size: %.0fpx; -fx-font-weight: %s; -fx-text-fill: %s;",
                AppTheme.FONT_SM, AppTheme.FONT_WEIGHT_SEMIBOLD, AppTheme.textSecondary()));

        dnsRecordArea = new TextArea();
        dnsRecordArea.setEditable(false);
        dnsRecordArea.setPrefRowCount(3);
        dnsRecordArea.setWrapText(true);
        dnsRecordArea.setStyle("-fx-font-family: monospace; -fx-font-size: 11px;");

        copyDnsButton = new Button("Copy DNS Record");
        FontIcon copyIcon = new FontIcon(FontAwesomeSolid.COPY);
        copyIcon.setIconSize(12);
        copyDnsButton.setGraphic(copyIcon);
        StyleUtils.applySecondaryButton(copyDnsButton);
        copyDnsButton.setOnAction(e -> copyDnsRecord());

        HBox btnRow = new HBox(AppTheme.SPACING_SM);
        btnRow.setAlignment(Pos.CENTER_LEFT);
        btnRow.getChildren().add(copyDnsButton);

        pane.getChildren().addAll(detailsTitle, pubKeyLabel, publicKeyArea, dnsLabel, dnsRecordArea, btnRow);
        return pane;
    }

    // ==================== Server Scanning ====================

    private void scanAllServers() {
        scanServers(allServers);
    }

    /**
     * Scan a specific list of servers for DKIM keys.
     * Results update the corresponding table rows inline.
     */
    private void scanServers(List<Server> serversToScan) {
        if (scanning) {
            log.info("Scan already in progress, skipping");
            return;
        }
        if (serversToScan == null || serversToScan.isEmpty()) {
            ToastNotification.show("No servers selected to scan", ToastNotification.Type.WARNING, 3000);
            return;
        }
        scanning = true;

        // Show loading state and clear scan log
        Platform.runLater(() -> {
            loadingBar.setVisible(true);
            loadingBar.setManaged(true);
            scanLabel.setText("Scanning " + serversToScan.size() + " server(s)...");
            if (scanLogArea != null) scanLogArea.clear();
        });

        CompletableFuture.runAsync(() -> {
            try {
                Vault vault = vaultService.getCurrentVault();
                if (vault == null) {
                    scanning = false;
                    Platform.runLater(() -> {
                        loadingBar.setVisible(false);
                        loadingBar.setManaged(false);
                        scanLabel.setText("Vault not available");
                    });
                    return;
                }

                // Collect ONLY the specified servers that have SSH credentials
                List<ServerWithCreds> serversWithCreds = new ArrayList<>();
                for (Server server : serversToScan) {
                    Credentials.SshCredentials cred = findSshCredentials(server);
                    if (cred != null) {
                        serversWithCreds.add(new ServerWithCreds(server, cred));
                    }
                }

                if (serversWithCreds.isEmpty()) {
                    scanning = false;
                    Platform.runLater(() -> {
                        loadingBar.setVisible(false);
                        loadingBar.setManaged(false);

                        ToastNotification.show(
                                "No SSH credentials found for any server. Configure SSH credentials first.",
                                ToastNotification.Type.WARNING, 4000);
                    });
                    return;
                }

                int totalServers = serversWithCreds.size();
                AtomicInteger completed = new AtomicInteger(0);
                ConcurrentHashMap<String, List<DkimKeyInfo>> results = new ConcurrentHashMap<>();

                Platform.runLater(() -> scanLabel.setText("Scanning " + totalServers + " servers for DKIM keys..."));

                // Parallel scan via CompletableFuture
                List<CompletableFuture<Void>> futures = serversWithCreds.stream()
                        .map(swc -> CompletableFuture.runAsync(() -> {
                            try {
                                appendScanLog("Scanning " + swc.server.getDisplayName() + "...");
                                List<DkimKeyInfo> keys = scanServer(swc.server, swc.credentials);
                                results.put(swc.server.getDisplayName(), keys);
                                appendScanLog(swc.server.getDisplayName() + ": " +
                                        (keys.isEmpty() ? "No DKIM keys found" : keys.size() + " key(s) found"));
                            } catch (Exception ex) {
                                appendScanLog("ERROR: " + swc.server.getDisplayName() + " — " +
                                        com.agency.mtacontrol.service.ErrorSuggestionEngine.friendly(ex));
                                results.put(swc.server.getDisplayName(), Collections.emptyList());
                            } finally {
                                int done = completed.incrementAndGet();
                                Platform.runLater(() -> scanLabel.setText("Scanning " + done + "/" + totalServers + " servers..."));
                            }
                        }))
                        .collect(Collectors.toList());

                // Wait for all scans to complete
                CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).join();

                // Store results and update UI
                serverKeyMap.clear();
                serverKeyMap.putAll(results);

                List<DkimKeyInfo> allKeys = results.values().stream()
                        .flatMap(Collection::stream)
                        .collect(Collectors.toList());

                Platform.runLater(() -> {
                    // Hide loading bar
                    loadingBar.setVisible(false);
                    loadingBar.setManaged(false);

                    // Update existing server rows with scan results instead of replacing
                    for (DkimKeyInfo discovered : allKeys) {
                        for (DkimKeyInfo row : keyList) {
                            if (row.server.equals(discovered.server)) {
                                row.domain = discovered.domain;
                                row.selector = discovered.selector;
                                row.keySize = discovered.keySize;
                                row.keyPath = discovered.keyPath;
                                row.keyFileExists = discovered.keyFileExists;
                                row.signingEnabled = discovered.signingEnabled;
                                row.status = discovered.status;
                                row.errorMessage = discovered.errorMessage;
                                break;
                            }
                        }
                    }

                    // Mark servers that were scanned but had no keys
                    Set<String> scannedServerNames = results.keySet();
                    for (DkimKeyInfo row : keyList) {
                        if (scannedServerNames.contains(row.server) && "Not Scanned".equals(row.status)) {
                            row.status = "No Keys";
                        }
                    }

                    // Force table refresh
                    keysTable.refresh();
                    updateSummaryFromTable();

                    // Persist discovered keys to vault
                    saveScanResultsToVault();

                    ToastNotification.show(
                            "DKIM scan complete: " + allKeys.size() + " keys found across " + totalServers + " servers",
                            ToastNotification.Type.SUCCESS, 4000);
                });

            } catch (Exception ex) {
                log.error("DKIM scan failed", ex);
                Platform.runLater(() -> {
                    scanLabel.setText("Scan failed: " + ex.getMessage());
                    loadingBar.setVisible(false);
                    loadingBar.setManaged(false);
                });
            } finally {
                scanning = false;
            }
        }, ThreadPoolManager.get().ioPool(), ThreadPoolManager.get().ioPool(), ThreadPoolManager.get().ioPool())
    }

    private void scanSelectedServers(List<DkimKeyInfo> selected) {
        // Filter allServers to only those matching selected rows by name
        java.util.Set<String> selectedNames = selected.stream()
                .map(k -> k.server)
                .collect(Collectors.toSet());

        scanServers(allServers.stream()
                .filter(s -> selectedNames.contains(s.getDisplayName()))
                .collect(Collectors.toList()));
    }

    private List<DkimKeyInfo> scanServer(Server server, Credentials.SshCredentials credentials) {
        List<DkimKeyInfo> keys = new ArrayList<>();
        String serverName = server.getDisplayName();
        String serverIp = server.getPrimaryPublicIp() != null ? server.getPrimaryPublicIp() : "";
        String provider = server.getProvider() != null ? server.getProvider().name() : "Manual";

        // 1. Read PMTA config to find domain-key directives
        SshConnectionService.CommandResult configResult = sshService.executeCommand(
                credentials, "grep -i 'domain-key' /etc/pmta/config 2>/dev/null || echo ''");

        if (!configResult.isSuccess() || configResult.stdout == null || configResult.stdout.trim().isEmpty()) {
            log.debug("No domain-key directives found on {}", serverName);
            return keys;
        }

        // 2. Check if dkim-sign is enabled globally
        SshConnectionService.CommandResult signResult = sshService.executeCommand(
                credentials, "grep -i 'dkim-sign.*yes' /etc/pmta/config 2>/dev/null && echo 'SIGNING_ENABLED' || echo 'SIGNING_DISABLED'");
        boolean globalSigningEnabled = signResult.isSuccess()
                && signResult.stdout != null
                && signResult.stdout.contains("SIGNING_ENABLED");

        // 3. Parse each domain-key directive
        String[] lines = configResult.stdout.split("\\n");
        for (String line : lines) {
            line = line.trim();
            if (line.isEmpty() || line.startsWith("#")) continue;

            Matcher m = DOMAIN_KEY_PATTERN.matcher(line);
            if (!m.find()) continue;

            String domain = m.group(1);
            String selector = m.group(2);
            String keyPath = m.group(3);

            DkimKeyInfo info = new DkimKeyInfo();
            info.server = serverName;
            info.serverIp = serverIp;
            info.provider = provider;
            info.domain = domain;
            info.selector = selector;
            info.keyPath = keyPath;
            info.signingEnabled = globalSigningEnabled;

            // 4. Check if key file exists
            SshConnectionService.CommandResult existsResult = sshService.executeCommand(
                    credentials, "test -f " + keyPath + " && echo EXISTS || echo MISSING");
            info.keyFileExists = existsResult.isSuccess()
                    && existsResult.stdout != null
                    && existsResult.stdout.trim().contains("EXISTS");

            // 5. Get key size if file exists
            if (info.keyFileExists) {
                SshConnectionService.CommandResult sizeResult = sshService.executeCommand(
                        credentials, "openssl rsa -in " + keyPath + " -text -noout 2>/dev/null | head -1");
                if (sizeResult.isSuccess() && sizeResult.stdout != null) {
                    Matcher sizeMatcher = KEY_SIZE_PATTERN.matcher(sizeResult.stdout);
                    if (sizeMatcher.find()) {
                        try {
                            info.keySize = Integer.parseInt(sizeMatcher.group(1));
                        } catch (NumberFormatException ignored) {
                            info.keySize = 0;
                        }
                    }
                }
            }

            // Determine status
            if (!info.keyFileExists) {
                info.status = "Missing Key";
                info.errorMessage = "Key file not found at " + keyPath;
            } else if (!info.signingEnabled) {
                info.status = "Not Signing";
                info.errorMessage = "DKIM signing is not enabled in config";
            } else {
                info.status = "Valid";
                info.errorMessage = null;
            }

            keys.add(info);
        }

        return keys;
    }

    // ==================== Summary Cards ====================

    private void updateSummaryFromTable() {
        long total = keyList.stream().filter(k -> k.domain != null && !k.domain.isEmpty()).count();
        long valid = keyList.stream().filter(k -> "Valid".equals(k.status) || "ACTIVE".equals(k.status)).count();
        long issues = keyList.stream().filter(k -> k.status != null
                && ("Missing Key".equals(k.status) || "Not Signing".equals(k.status) || "FAILED".equals(k.status))).count();
        long scanned = keyList.stream().filter(k -> !"Not Scanned".equals(k.status)).count();

        Platform.runLater(() -> {
            totalKeysCard.setValue(String.valueOf(total));
            serversCard.setValue(String.valueOf(scanned));
            validCard.setValue(String.valueOf(valid));
            issuesCard.setValue(String.valueOf(issues));

            totalKeysCard.setStatus(total > 0 ? MetricCard.Status.INFO : MetricCard.Status.NEUTRAL);
            serversCard.setStatus(scanned > 0 ? MetricCard.Status.INFO : MetricCard.Status.NEUTRAL);
            validCard.setStatus(valid > 0 ? MetricCard.Status.NORMAL : MetricCard.Status.NEUTRAL);

            if (issues > 0) {
                issuesCard.setStatus(MetricCard.Status.CRITICAL);
            } else if (total > 0) {
                issuesCard.setStatus(MetricCard.Status.NORMAL);
            } else {
                issuesCard.setStatus(MetricCard.Status.NEUTRAL);
            }
        });
    }

    // ==================== Empty State ====================

    private void hideEmptyState() {
        contentContainer.getChildren().removeIf(n -> n instanceof EmptyState);
        keysTable.setVisible(true);
        keysTable.setManaged(true);
    }

    // ==================== Details Panel ====================

    private void showKeyDetails(DkimKeyInfo keyInfo) {
        detailsPane.setVisible(true);
        detailsPane.setManaged(true);

        // Load public key from server if key file exists
        if (keyInfo.keyFileExists) {
            CompletableFuture.runAsync(() -> {
                Credentials.SshCredentials cred = findSshCredentialsByServerName(keyInfo.server);
                if (cred != null) {
                    SshConnectionService.CommandResult pubKeyResult = sshService.executeCommand(
                            cred, "openssl rsa -in " + keyInfo.keyPath + " -pubout 2>/dev/null");
                    String pubKey = (pubKeyResult.isSuccess() && pubKeyResult.stdout != null)
                            ? pubKeyResult.stdout.trim() : "Unable to read public key";

                    Platform.runLater(() -> publicKeyArea.setText(pubKey));
                } else {
                    Platform.runLater(() -> publicKeyArea.setText("SSH credentials not available"));
                }
            }, ThreadPoolManager.get().ioPool(), ThreadPoolManager.get().ioPool(), ThreadPoolManager.get().ioPool())
        } else {
            publicKeyArea.setText("Key file does not exist at: " + keyInfo.keyPath);
        }

        // Build DNS TXT record preview
        String dnsRecord = buildDnsRecordPreview(keyInfo);
        dnsRecordArea.setText(dnsRecord);
    }

    private String buildDnsRecordPreview(DkimKeyInfo keyInfo) {
        StringBuilder sb = new StringBuilder();
        sb.append("Record Name: ").append(keyInfo.selector).append("._domainkey.").append(keyInfo.domain).append("\n");
        sb.append("Record Type: TXT\n");
        sb.append("Record Value: v=DKIM1; k=rsa; p=<BASE64_PUBLIC_KEY>\n");
        sb.append("\n");
        sb.append("Note: Replace <BASE64_PUBLIC_KEY> with the actual public key content (without headers/footers).");
        return sb.toString();
    }

    private void hideDetails() {
        detailsPane.setVisible(false);
        detailsPane.setManaged(false);
    }

    private void copyDnsRecord() {
        String content = dnsRecordArea.getText();
        if (content != null && !content.isEmpty()) {
            ClipboardContent cc = new ClipboardContent();
            cc.putString(content);
            Clipboard.getSystemClipboard().setContent(cc);
            ToastNotification.show("DNS record copied to clipboard", ToastNotification.Type.SUCCESS, 2000);
        }
    }

    // ==================== Dialog Openers ====================

    private void openGenerateDialog() {
        DkimConfigDialog dialog = new DkimConfigDialog(vaultService, allServers);
        dialog.showAndWait();
        // Refresh scan after dialog closes
        scanAllServers();
    }

    private void openDnsCheckerDialog() {
        DkimCheckerDialog dialog = new DkimCheckerDialog(vaultService, allServers);
        dialog.showAndWait();
        // Refresh table with DNS verification results after dialog closes
        Platform.runLater(() -> populateServerRows());
    }

    // ==================== Export Keys ====================

    private void exportKeys() {
        // Only export servers that actually have DKIM keys
        List<DkimKeyInfo> keysToExport = keyList.stream()
                .filter(k -> k.keyFileExists && k.domain != null && !k.domain.isEmpty())
                .collect(Collectors.toList());

        if (keysToExport.isEmpty()) {
            ToastNotification.show("No DKIM keys to export. Generate or scan keys first.",
                    ToastNotification.Type.WARNING, 3000);
            return;
        }

        DirectoryChooser chooser = new DirectoryChooser();
        chooser.setTitle("Select Export Directory");
        chooser.setInitialDirectory(new File(System.getProperty("user.home")));

        File outputDir = chooser.showDialog(getScene() != null ? getScene().getWindow() : null);
        if (outputDir == null) return;

        Path exportPath = outputDir.toPath();

        final Operation[] opHolder = new Operation[1];
        opHolder[0] = OperationManager.getInstance().submit("DKIM Key Export", OperationType.DKIM, () -> {
            Operation op = opHolder[0];
                    { int _r = 0; while (op == null && _r++ < 50) { try { Thread.sleep(10); } catch (InterruptedException ignored) {} op = opHolder[0]; } }
                    if (op == null) { log.error("Failed to obtain Operation reference"); return OperationResult.failure("Internal error"); }
            int totalKeys = keysToExport.size();
            AtomicInteger exported = new AtomicInteger(0);
            AtomicInteger failed = new AtomicInteger(0);

            op.logInfo("Exporting " + totalKeys + " DKIM key(s) to " + exportPath);

            for (DkimKeyInfo keyInfo : keysToExport) {
                if (op.isCancellationRequested()) break;

                if (!keyInfo.keyFileExists) {
                    op.logWarn("Skipping missing key: " + keyInfo.domain + " on " + keyInfo.server);
                    failed.incrementAndGet();
                    op.setItemProgress(exported.get() + failed.get(), totalKeys);
                    continue;
                }

                Credentials.SshCredentials cred = findSshCredentialsByServerName(keyInfo.server);
                if (cred == null) {
                    op.logWarn("No SSH credentials for server: " + keyInfo.server);
                    failed.incrementAndGet();
                    op.setItemProgress(exported.get() + failed.get(), totalKeys);
                    continue;
                }

                try {
                    SshConnectionService.CommandResult readResult = sshService.executeCommand(
                            cred, "cat " + keyInfo.keyPath + " 2>/dev/null");

                    if (readResult.isSuccess() && readResult.stdout != null && !readResult.stdout.trim().isEmpty()) {
                        String safeServer = keyInfo.server.replaceAll("[^a-zA-Z0-9_-]", "_");
                        String safeDomain = keyInfo.domain.replaceAll("[^a-zA-Z0-9._-]", "_");
                        String fileName = safeServer + "_" + safeDomain + "_" + keyInfo.selector + ".pem";
                        Path filePath = exportPath.resolve(fileName);
                        Files.writeString(filePath, readResult.stdout);
                        exported.incrementAndGet();
                        op.logSuccess("Exported: " + fileName);
                    } else {
                        failed.incrementAndGet();
                        op.logError("Failed to read key from " + keyInfo.server + ": " + keyInfo.keyPath);
                    }
                } catch (IOException ex) {
                    failed.incrementAndGet();
                    op.logError("IO error exporting key: " + ex.getMessage());
                }

                op.setItemProgress(exported.get() + failed.get(), totalKeys);
            }

            String msg = "Exported " + exported.get() + " keys" +
                    (failed.get() > 0 ? " (" + failed.get() + " failed)" : "");

            Platform.runLater(() -> ToastNotification.show(msg,
                    failed.get() > 0 ? ToastNotification.Type.WARNING : ToastNotification.Type.SUCCESS, 4000));

            return failed.get() > 0
                    ? OperationResult.failure(msg)
                    : OperationResult.success(msg);
        });
    }

    // ==================== SSH Credentials Lookup ====================

    private Credentials.SshCredentials findSshCredentials(Server server) {
        return SshCredentialResolver.resolveCredentials(vaultService.getCurrentVault(), server);
    }

    private Credentials.SshCredentials findSshCredentialsByServerName(String serverName) {
        for (Server server : allServers) {
            if (serverName.equals(server.getDisplayName())) {
                return findSshCredentials(server);
            }
        }
        return null;
    }

    // ==================== Server Row Population ====================

    /**
     * Populate the table with one row per server, enriching with vault data if available.
     * Called on initialization so the table is never empty (unless there are zero servers).
     */
    private void populateServerRows() {
        keyList.clear();

        // Track which servers are already added (by name) to avoid duplicates
        java.util.Set<String> addedServers = new java.util.HashSet<>();

        // Add all known servers from the passed-in server list
        for (Server server : allServers) {
            String name = server.getDisplayName();
            if (name == null || addedServers.contains(name)) continue;
            addedServers.add(name);

            DkimKeyInfo row = new DkimKeyInfo();
            row.server = name;
            row.serverIp = server.getPrimaryPublicIp() != null ? server.getPrimaryPublicIp() : "";
            row.provider = server.getProvider() != null ? server.getProvider().name() : "";
            row.status = "Not Scanned";

            // Check if vault has a saved DKIM key for this server
            DkimKeyRecord savedKey = findSavedKeyForServer(server);
            if (savedKey != null) {
                row.domain = savedKey.getDomain();
                row.selector = savedKey.getSelector();
                row.keyPath = savedKey.getPrivateKeyPath() != null ? savedKey.getPrivateKeyPath() : "";
                row.keySize = savedKey.getKeySize();
                row.keyFileExists = "ACTIVE".equals(savedKey.getStatus());
                row.signingEnabled = "ACTIVE".equals(savedKey.getStatus());
                row.status = "ACTIVE".equals(savedKey.getStatus()) ? "Valid" : savedKey.getStatus();
            }

            keyList.add(row);
        }

        // Also add servers from vault DKIM keys that aren't in the live server list
        // (e.g., servers from a previous scan that haven't been discovered yet)
        if (vaultService != null && vaultService.getCurrentVault() != null) {
            for (DkimKeyRecord savedKey : vaultService.getCurrentVault().getDkimKeys()) {
                String serverName = savedKey.getServerName();
                if (serverName != null && !addedServers.contains(serverName)) {
                    addedServers.add(serverName);
                    DkimKeyInfo row = new DkimKeyInfo();
                    row.server = serverName;
                    row.serverIp = "";
                    row.provider = "";
                    row.domain = savedKey.getDomain();
                    row.selector = savedKey.getSelector();
                    row.keyPath = savedKey.getPrivateKeyPath() != null ? savedKey.getPrivateKeyPath() : "";
                    row.keySize = savedKey.getKeySize();
                    row.keyFileExists = "ACTIVE".equals(savedKey.getStatus());
                    row.signingEnabled = "ACTIVE".equals(savedKey.getStatus());
                    row.status = "ACTIVE".equals(savedKey.getStatus()) ? "Valid" : savedKey.getStatus();
                    keyList.add(row);
                }
            }
        }

        // Always show table and hide any empty state overlays
        hideEmptyState();
        keysTable.setVisible(true);
        keysTable.setManaged(true);

        // Hide details panel until a server is selected
        if (detailsPane != null) {
            detailsPane.setVisible(false);
            detailsPane.setManaged(false);
        }

        updateSummaryFromTable();

        log.info("Populated DKIM table with {} server rows (from {} servers)", keyList.size(), allServers.size());
    }

    private DkimKeyRecord findSavedKeyForServer(Server server) {
        if (vaultService == null || vaultService.getCurrentVault() == null) return null;
        List<DkimKeyRecord> dkimKeys = vaultService.getCurrentVault().getDkimKeys();
        if (dkimKeys == null) return null;
        return dkimKeys.stream()
                .filter(k -> server.getDisplayName().equals(k.getServerName())
                        || (server.getId() != null && server.getId().equals(k.getServerId())))
                .findFirst().orElse(null);
    }

    // ==================== Vault Persistence ====================

    private void saveScanResultsToVault() {
        try {
            Vault vault = vaultService.getCurrentVault();
            if (vault == null) return;

            // Clear old scan results and replace with new
            vault.getDkimKeys().clear();
            for (DkimKeyInfo key : keyList) {
                DkimKeyRecord record = new DkimKeyRecord();
                record.setDomain(key.domain);
                record.setSelector(key.selector);
                record.setServerId(null); // server ID not available from scan
                record.setServerName(key.server);
                record.setKeySize(key.keySize);
                record.setPrivateKeyPath(key.keyPath);
                if (key.keyFileExists && key.signingEnabled) {
                    record.setStatus("ACTIVE");
                } else if (!key.keyFileExists) {
                    record.setStatus("FAILED");
                } else {
                    record.setStatus("PENDING_DNS");
                }
                vault.addDkimKey(record);
            }
            vaultService.saveCurrentVault();
        } catch (Exception ex) {
            log.warn("Failed to save DKIM scan results to vault", ex);
        }
    }

    // ==================== Inner Classes ====================

    private static class DkimKeyInfo {
        BooleanProperty selected = new SimpleBooleanProperty(false);
        String server;
        String serverIp;
        String provider;
        String domain;
        String selector;
        String keyPath;
        int keySize;        // 1024, 2048, etc.
        boolean keyFileExists;
        boolean signingEnabled;
        String status;      // "Valid", "Missing Key", "Not Signing", "Error"
        String errorMessage;
    }

    private static class ServerWithCreds {
        final Server server;
        final Credentials.SshCredentials credentials;

        ServerWithCreds(Server server, Credentials.SshCredentials credentials) {
            this.server = server;
            this.credentials = credentials;
        }
    }
}
