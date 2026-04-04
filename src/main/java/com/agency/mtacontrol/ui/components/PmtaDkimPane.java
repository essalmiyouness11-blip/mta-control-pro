package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.model.Credentials;
import com.agency.mtacontrol.model.Server;
import com.agency.mtacontrol.model.Vault;
import com.agency.mtacontrol.security.VaultService;
import com.agency.mtacontrol.service.OperationManager;
import com.agency.mtacontrol.service.OperationManager.Operation;
import com.agency.mtacontrol.service.OperationManager.OperationResult;
import com.agency.mtacontrol.service.OperationManager.OperationType;
import com.agency.mtacontrol.service.ssh.SshConnectionService;
import com.agency.mtacontrol.service.ssh.SshCredentialResolver;
import com.agency.mtacontrol.ui.theme.AppTheme;
import com.agency.mtacontrol.ui.theme.StyleUtils;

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

import javafx.stage.DirectoryChooser;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.agency.mtacontrol.model.DkimKeyRecord;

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
    private final List<Server> allServers;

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

        // Load previously saved DKIM keys from vault
        loadSavedDkimKeys();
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

        Button scanBtn = createToolbarButton("Scan All Servers", FontAwesomeSolid.SYNC);
        StyleUtils.applyPrimaryButton(scanBtn);
        scanBtn.setOnAction(e -> scanAllServers());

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
        VBox content = new VBox(AppTheme.SPACING_LG);
        VBox.setVgrow(content, Priority.ALWAYS);

        contentContainer = new StackPane();
        VBox.setVgrow(contentContainer, Priority.ALWAYS);

        // Build loading bar (hidden initially)
        ProgressIndicator scanProgress = new ProgressIndicator();
        scanProgress.setMaxSize(30, 30);
        scanLabel = new Label("Scanning servers...");
        scanLabel.setStyle("-fx-font-size: 13px; -fx-text-fill: " + AppTheme.textSecondary() + ";");
        loadingBar = new HBox(12, scanProgress, scanLabel);
        loadingBar.setAlignment(Pos.CENTER_LEFT);
        loadingBar.setPadding(new Insets(8, 0, 8, 0));
        loadingBar.setVisible(false);
        loadingBar.setManaged(false);

        // Build table
        keysTable = buildKeysTable();
        VBox.setVgrow(keysTable, Priority.ALWAYS);

        // Build details pane
        detailsPane = buildDetailsPane();
        detailsPane.setVisible(false);
        detailsPane.setManaged(false);

        VBox tableAndDetails = new VBox(AppTheme.SPACING_MD);
        VBox.setVgrow(tableAndDetails, Priority.ALWAYS);
        tableAndDetails.getChildren().addAll(loadingBar, keysTable, detailsPane);

        contentContainer.getChildren().add(tableAndDetails);

        content.getChildren().add(contentContainer);
        return content;
    }

    @SuppressWarnings("unchecked")
    private TableView<DkimKeyInfo> buildKeysTable() {
        TableView<DkimKeyInfo> table = new TableView<>();
        table.setItems(keyList);
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_ALL_COLUMNS);
        // Initial state (no scan yet)
        EmptyState initialState = new EmptyState(
            "No DKIM Keys Discovered",
            "Click 'Scan All Servers' to check DKIM configuration on your servers.",
            FontAwesomeSolid.KEY
        );
        initialState.addPrimaryAction("Scan All Servers", () -> scanAllServers());
        table.setPlaceholder(initialState.compact());
        table.setPrefHeight(400);
        VBox.setVgrow(table, Priority.ALWAYS);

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

        table.getColumns().addAll(serverCol, domainCol, selectorCol, pathCol, sizeCol, statusCol);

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
            case "Valid" -> new StatusBadge("Valid", StatusBadge.Status.SUCCESS, StatusBadge.Style.DOT);
            case "Missing Key" -> new StatusBadge("Missing Key", StatusBadge.Status.DANGER, StatusBadge.Style.DOT);
            case "Not Signing" -> new StatusBadge("Not Signing", StatusBadge.Status.WARNING, StatusBadge.Style.DOT);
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
        if (scanning) {
            log.info("Scan already in progress, skipping");
            return;
        }
        scanning = true;

        // Show loading state
        Platform.runLater(() -> {
            loadingBar.setVisible(true);
            loadingBar.setManaged(true);
            scanLabel.setText("Scanning servers...");

            // Set scanning placeholder on table
            VBox scanningPlaceholder = new VBox(12);
            scanningPlaceholder.setAlignment(Pos.CENTER);
            ProgressIndicator pi = new ProgressIndicator();
            pi.setMaxSize(40, 40);
            Label scanningLabel = new Label("Scanning servers...");
            scanningLabel.setStyle("-fx-font-size: 14px; -fx-text-fill: " + AppTheme.textSecondary() + ";");
            scanningPlaceholder.getChildren().addAll(pi, scanningLabel);
            keysTable.setPlaceholder(scanningPlaceholder);
        });

        final Operation[] opHolder = new Operation[1];
        opHolder[0] = OperationManager.getInstance().submit("DKIM Key Scan", OperationType.DKIM, () -> {
            Operation op;
            { int _r = 0; op = opHolder[0]; while (op == null && _r++ < 50) { try { Thread.sleep(10); } catch (InterruptedException ignored) {} op = opHolder[0]; } }
            if (op == null) { log.error("Failed to obtain Operation reference"); return OperationResult.failure("Internal error"); }
            final Operation operation = op;
            try {
                Vault vault = vaultService.getCurrentVault();
                if (vault == null) {
                    scanning = false;
                    return OperationResult.failure("Vault not available");
                }

                // Collect servers with SSH credentials
                List<ServerWithCreds> serversWithCreds = new ArrayList<>();
                for (Server server : allServers) {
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
                        keyList.clear();
                        serverKeyMap.clear();
                        updateSummaryCards();

                        // Show helpful message about configuring SSH
                        EmptyState noSshState = new EmptyState(
                                "SSH Credentials Required",
                                "No SSH credentials found for any server.\nConfigure SSH credentials first to scan DKIM keys.",
                                FontAwesomeSolid.KEY
                        );
                        noSshState.addPrimaryAction("Open SSH Manager", () -> {
                            try {
                                new SshCredentialManagerDialog(vaultService, allServers).showAndWait();
                                // After SSH manager closes, retry scan
                                scanAllServers();
                            } catch (Exception ex) {
                                ToastNotification.error("Failed to open SSH Manager: " + ex.getMessage());
                            }
                        });
                        noSshState.addSecondaryAction("Scan Again", () -> scanAllServers());
                        keysTable.setVisible(false);
                        keysTable.setManaged(false);
                        contentContainer.getChildren().removeIf(n -> n instanceof EmptyState);
                        contentContainer.getChildren().add(noSshState);
                    });
                    return OperationResult.success("No servers with SSH credentials found — configure SSH credentials first");
                }

                int totalServers = serversWithCreds.size();
                AtomicInteger completed = new AtomicInteger(0);
                ConcurrentHashMap<String, List<DkimKeyInfo>> results = new ConcurrentHashMap<>();

                op.logInfo("Scanning " + totalServers + " servers for DKIM keys...");

                // Parallel scan via CompletableFuture
                List<CompletableFuture<Void>> futures = serversWithCreds.stream()
                        .map(swc -> CompletableFuture.runAsync(() -> {
                            try {
                                List<DkimKeyInfo> keys = scanServer(swc.server, swc.credentials, operation);
                                results.put(swc.server.getDisplayName(), keys);
                                operation.logInfo("Found " + keys.size() + " DKIM keys on " + swc.server.getDisplayName());
                            } catch (Exception ex) {
                                log.error("Error scanning server {}: {}", swc.server.getDisplayName(), ex.getMessage());
                                operation.logError("Failed to scan " + swc.server.getDisplayName() + ": " + ex.getMessage());
                                results.put(swc.server.getDisplayName(), Collections.emptyList());
                            } finally {
                                int done = completed.incrementAndGet();
                                operation.setItemProgress(done, totalServers);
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

                    // Restore initial placeholder for future empty states
                    EmptyState postScanEmpty = new EmptyState(
                        "No DKIM Keys Discovered",
                        "Click 'Scan All Servers' to check DKIM configuration on your servers.",
                        FontAwesomeSolid.KEY
                    );
                    postScanEmpty.addPrimaryAction("Scan All Servers", () -> scanAllServers());
                    keysTable.setPlaceholder(postScanEmpty.compact());

                    keyList.setAll(allKeys);
                    updateSummaryCards();

                    if (allKeys.isEmpty()) {
                        showEmptyState();
                    } else {
                        hideEmptyState();
                    }

                    // Persist discovered keys to vault
                    saveScanResultsToVault();

                    ToastNotification.show(
                            "DKIM scan complete: " + allKeys.size() + " keys found across " + totalServers + " servers",
                            ToastNotification.Type.SUCCESS, 4000);
                });

                scanning = false;
                return OperationResult.success("Scan complete: " + allKeys.size() + " keys found on " + totalServers + " servers");

            } catch (Exception ex) {
                scanning = false;
                Platform.runLater(() -> {
                    loadingBar.setVisible(false);
                    loadingBar.setManaged(false);
                });
                log.error("DKIM scan failed", ex);
                return OperationResult.failure("Scan failed: " + ex.getMessage());
            }
        });
    }

    private List<DkimKeyInfo> scanServer(Server server, Credentials.SshCredentials credentials, Operation operation) {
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

    private void updateSummaryCards() {
        int total = keyList.size();
        int scanned = serverKeyMap.size();
        long valid = keyList.stream().filter(k -> k.keyFileExists && k.signingEnabled).count();
        long issues = keyList.stream().filter(k -> !k.keyFileExists || !k.signingEnabled).count();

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
    }

    // ==================== Empty State ====================

    private void showEmptyState() {
        EmptyState emptyState = new EmptyState(
                "No DKIM Keys Found",
                "No DKIM keys were discovered on your servers. Generate new keys to enable DKIM signing.",
                FontAwesomeSolid.KEY
        );
        emptyState.setIconColor(AppTheme.WARNING);
        emptyState.addPrimaryAction("Generate DKIM Keys", this::openGenerateDialog);
        emptyState.addSecondaryAction("Scan Again", this::scanAllServers);

        // Replace table content with empty state
        if (!contentContainer.getChildren().contains(emptyState)) {
            keysTable.setVisible(false);
            keysTable.setManaged(false);
            detailsPane.setVisible(false);
            detailsPane.setManaged(false);
            // Remove any previous empty state
            contentContainer.getChildren().removeIf(n -> n instanceof EmptyState);
            contentContainer.getChildren().add(emptyState);
        }
    }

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
            });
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
    }

    // ==================== Export Keys ====================

    private void exportKeys() {
        if (keyList.isEmpty()) {
            ToastNotification.show("No keys to export. Run a scan first.", ToastNotification.Type.WARNING, 3000);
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
            int totalKeys = keyList.size();
            AtomicInteger exported = new AtomicInteger(0);
            AtomicInteger failed = new AtomicInteger(0);

            op.logInfo("Exporting " + totalKeys + " DKIM keys to " + exportPath);

            for (DkimKeyInfo keyInfo : keyList) {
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

    // ==================== Vault Persistence ====================

    private void loadSavedDkimKeys() {
        if (vaultService == null || vaultService.getCurrentVault() == null) return;
        List<DkimKeyRecord> savedKeys = vaultService.getCurrentVault().getDkimKeys();
        if (savedKeys != null && !savedKeys.isEmpty()) {
            // Populate keyList from saved records so the table shows data before a scan
            List<DkimKeyInfo> restored = new ArrayList<>();
            for (DkimKeyRecord rec : savedKeys) {
                DkimKeyInfo info = new DkimKeyInfo();
                info.server = rec.getServerName() != null ? rec.getServerName() : "";
                info.serverIp = "";
                info.provider = "";
                info.domain = rec.getDomain() != null ? rec.getDomain() : "";
                info.selector = rec.getSelector() != null ? rec.getSelector() : "";
                info.keyPath = rec.getPrivateKeyPath() != null ? rec.getPrivateKeyPath() : "";
                info.keySize = rec.getKeySize();
                info.keyFileExists = "ACTIVE".equals(rec.getStatus());
                info.signingEnabled = "ACTIVE".equals(rec.getStatus());
                info.status = "ACTIVE".equals(rec.getStatus()) ? "Valid" : rec.getStatus();
                info.errorMessage = null;
                restored.add(info);
            }
            Platform.runLater(() -> {
                keyList.setAll(restored);
                updateSummaryCards();
                if (!restored.isEmpty()) {
                    hideEmptyState();
                }
            });
        }
    }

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
