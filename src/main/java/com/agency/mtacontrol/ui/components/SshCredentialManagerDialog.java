package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.model.CloudProvider;
import com.agency.mtacontrol.model.Credentials;
import com.agency.mtacontrol.model.Server;
import com.agency.mtacontrol.model.Vault;
import com.agency.mtacontrol.security.VaultService;
import com.agency.mtacontrol.service.ErrorSuggestionEngine;
import com.agency.mtacontrol.service.ssh.SshConnectionService;
import com.agency.mtacontrol.service.ssh.SshCredentialResolver;
import com.agency.mtacontrol.service.ssh.SshCredentialResolver.ResolvedCredentials;
import com.agency.mtacontrol.service.ssh.SshCredentialResolver.ResolutionSource;
import com.agency.mtacontrol.ui.theme.AppTheme;
import com.agency.mtacontrol.ui.theme.StyleUtils;
import javafx.application.Platform;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.stage.FileChooser;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/**
 * Professional SSH credential management dialog for the MTA Control Center.
 * Provides a 3-tab interface for managing SSH credentials at global, provider,
 * and per-server levels with hierarchical credential resolution.
 */
public class SshCredentialManagerDialog extends BaseDialog<Void> {

    private static final Logger log = LoggerFactory.getLogger(SshCredentialManagerDialog.class);

    private final VaultService vaultService;
    private final List<Server> allServers;

    // Tab 1 - Global Default
    private TextField globalUsernameField;
    private TextField globalPortField;
    private ComboBox<String> globalAuthTypeCombo;
    private TextArea globalKeyArea;
    private PasswordField globalPassphraseField;
    private PasswordField globalPasswordField;
    private VBox globalKeyFields;
    private VBox globalPasswordFields;

    // Tab 3 - Per-Server
    private TableView<Server> serverTable;
    private ObservableList<Server> serverData;
    private FilteredList<Server> filteredServers;
    private VBox serverDetailPanel;
    private TextField serverSearchField;

    // Detail panel fields for selected server
    private Label detailResolutionLabel;
    private TextField detailHostField;
    private TextField detailUsernameField;
    private TextField detailPortField;
    private ComboBox<String> detailAuthTypeCombo;
    private TextArea detailKeyArea;
    private PasswordField detailPassphraseField;
    private PasswordField detailPasswordField;
    private VBox detailKeyFields;
    private VBox detailPasswordFields;
    private Server selectedServer;

    public SshCredentialManagerDialog(VaultService vaultService, List<Server> allServers) {
        super("SSH Credential Manager", FontAwesomeSolid.KEY, DialogType.DEFAULT);
        this.vaultService = vaultService;
        this.allServers = allServers != null ? allServers : new ArrayList<>();

        setHeaderDescription("Configure SSH access for all your servers");
        setResponsiveSize(0.65, 0.8, 800, 1200, 550, 850);
        setResultConverter(btn -> null);

        // Build and add content
        Node content = buildContent();
        addContent(content);
        VBox.setVgrow(content, Priority.ALWAYS);
        wrapContentInScrollPane();

        // Footer close button
        Button closeBtn = new Button("Close");
        styleSecondaryButton(closeBtn);
        closeBtn.setOnAction(e -> close());
        setFooterButtons(closeBtn);
    }

    private Node buildContent() {
        TabPane tabPane = new TabPane();
        tabPane.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        tabPane.setStyle("-fx-background-color: transparent;");
        VBox.setVgrow(tabPane, Priority.ALWAYS);

        Tab globalTab = new Tab();
        globalTab.setGraphic(createTabLabel("Global Default", FontAwesomeSolid.GLOBE));
        globalTab.setContent(buildGlobalTab());

        Tab providerTab = new Tab();
        providerTab.setGraphic(createTabLabel("Provider Defaults", FontAwesomeSolid.CLOUD));
        providerTab.setContent(buildProviderTab());

        Tab serverTab = new Tab();
        serverTab.setGraphic(createTabLabel("Servers", FontAwesomeSolid.SERVER));
        serverTab.setContent(buildServerTab());

        tabPane.getTabs().addAll(globalTab, providerTab, serverTab);

        return tabPane;
    }

    private HBox createTabLabel(String text, FontAwesomeSolid icon) {
        HBox box = new HBox(6);
        box.setAlignment(Pos.CENTER);
        FontIcon fi = new FontIcon(icon);
        fi.setIconSize(14);
        fi.setIconColor(Color.web(AppTheme.textSecondary()));
        Label label = new Label(text);
        label.setStyle("-fx-font-size: 12px; -fx-text-fill: " + AppTheme.textPrimary() + ";");
        box.getChildren().addAll(fi, label);
        return box;
    }

    // ==================== Tab 1: Global Default ====================

    private VBox buildGlobalTab() {
        VBox tab = new VBox(16);
        tab.setPadding(new Insets(16));

        // Info banner
        HBox infoBanner = DialogStyler.createInfoBox(
                "Global credentials apply to all servers unless overridden by provider or per-server settings.",
                "info"
        );
        tab.getChildren().add(infoBanner);

        // Global SSH Profile card
        globalUsernameField = createStyledTextField("root");
        globalPortField = createStyledTextField("22");
        addNumericValidation(globalPortField);

        globalAuthTypeCombo = createStyledComboBox();
        globalAuthTypeCombo.getItems().addAll("SSH Key", "Password");
        globalAuthTypeCombo.setValue("SSH Key");

        globalKeyArea = createStyledTextArea("Paste private key content (PEM format)", 6);
        globalPassphraseField = new PasswordField();
        globalPassphraseField.setPromptText("Key passphrase (optional)");
        stylePasswordField(globalPassphraseField);

        globalPasswordField = new PasswordField();
        globalPasswordField.setPromptText("SSH password");
        stylePasswordField(globalPasswordField);

        Button browseBtn = createIconButton(FontAwesomeSolid.FOLDER_OPEN, "Browse for private key file");
        browseBtn.setOnAction(e -> browsePrivateKey(globalKeyArea));

        globalKeyFields = new VBox(8);
        globalKeyFields.getChildren().addAll(
                createFormRowWithAction("Private Key:", globalKeyArea, browseBtn),
                createFormRow("Passphrase:", globalPassphraseField)
        );

        globalPasswordFields = new VBox(8);
        globalPasswordFields.getChildren().addAll(
                createFormRow("Password:", globalPasswordField)
        );
        globalPasswordFields.setVisible(false);
        globalPasswordFields.setManaged(false);

        globalAuthTypeCombo.setOnAction(e -> toggleAuthFields(
                globalAuthTypeCombo, globalKeyFields, globalPasswordFields));

        VBox formContent = new VBox(10);
        formContent.getChildren().addAll(
                createFormRow("Username:", globalUsernameField),
                createFormRow("Port:", globalPortField),
                createFormRow("Auth Type:", globalAuthTypeCombo),
                globalKeyFields,
                globalPasswordFields
        );

        // Buttons
        Button saveBtn = new Button("Save Global Profile");
        saveBtn.setGraphic(createSmallIcon(FontAwesomeSolid.SAVE));
        stylePrimaryButton(saveBtn);
        saveBtn.setOnAction(e -> saveGlobalCredentials());

        Button testBtn = new Button("Test Connection...");
        testBtn.setGraphic(createSmallIcon(FontAwesomeSolid.PLUG));
        styleSecondaryButton(testBtn);
        testBtn.setOnAction(e -> testGlobalConnection());

        HBox buttonBar = new HBox(10, saveBtn, testBtn);
        buttonBar.setAlignment(Pos.CENTER_LEFT);

        VBox card = createCard("Global SSH Profile", formContent, buttonBar);
        tab.getChildren().add(card);

        // Load existing data
        loadGlobalCredentials();

        return tab;
    }

    private void loadGlobalCredentials() {
        Vault vault = vaultService.getCurrentVault();
        if (vault == null) {
            log.warn("loadGlobalCredentials: vault is null");
            return;
        }

        Credentials.SshCredentials global = vault.getGlobalSshCredentials();
        log.info("loadGlobalCredentials: global={}, username={}, authType={}",
                global != null, global != null ? global.getUsername() : "null",
                global != null ? global.getAuthType() : "null");
        if (global != null) {
            if (global.getUsername() != null) globalUsernameField.setText(global.getUsername());
            if (global.getPort() > 0) globalPortField.setText(String.valueOf(global.getPort()));
            if ("password".equals(global.getAuthType())) {
                globalAuthTypeCombo.setValue("Password");
                if (global.getPassword() != null) globalPasswordField.setText(global.getPassword());
                toggleAuthFields(globalAuthTypeCombo, globalKeyFields, globalPasswordFields);
            } else {
                globalAuthTypeCombo.setValue("SSH Key");
                if (global.getPrivateKey() != null) globalKeyArea.setText(global.getPrivateKey());
                if (global.getPassphrase() != null) globalPassphraseField.setText(global.getPassphrase());
            }
        }
    }

    private void saveGlobalCredentials() {
        if (!com.agency.mtacontrol.ui.components.diagnostics.VaultConflictPrompt
                .checkAndWarnIfStale(vaultService, "save global SSH credentials")) return;

        Credentials.SshCredentials creds = new Credentials.SshCredentials();
        creds.setUsername(globalUsernameField.getText().trim());
        creds.setPort(parsePort(globalPortField.getText()));

        if ("Password".equals(globalAuthTypeCombo.getValue())) {
            creds.setAuthType("password");
            creds.setPassword(globalPasswordField.getText());
        } else {
            creds.setAuthType("key");
            creds.setPrivateKey(globalKeyArea.getText());
            creds.setPassphrase(globalPassphraseField.getText());
        }

        try {
            Vault vault = vaultService.getCurrentVault();
            vault.setGlobalSshCredentials(creds);
            vaultService.saveCurrentVaultAsync();
            log.info("Saved global SSH: username={}, authType={}, hasKey={}, hasPassword={}",
                    creds.getUsername(), creds.getAuthType(),
                    creds.getPrivateKey() != null && !creds.getPrivateKey().isBlank(),
                    creds.getPassword() != null && !creds.getPassword().isBlank());
            // Verify it persisted
            Credentials.SshCredentials verify = vault.getGlobalSshCredentials();
            log.info("Verify after save: username={}, authType={}",
                    verify != null ? verify.getUsername() : "null",
                    verify != null ? verify.getAuthType() : "null");
            ToastNotification.success("Global SSH profile saved successfully");
        } catch (Exception ex) {
            log.error("Failed to save global SSH credentials", ex);
            ToastNotification.error("Failed to save: " + ex.getMessage());
        }
    }

    private void testGlobalConnection() {
        Optional<String> hostOpt = DialogUtils.showTextInput(
                "Test Connection", "Enter a test host",
                "Host or IP address to test against:", "");
        if (hostOpt.isEmpty() || hostOpt.get().isBlank()) return;

        String testHost = hostOpt.get().trim();
        Credentials.SshCredentials creds = new Credentials.SshCredentials();
        creds.setHost(testHost);
        creds.setPort(parsePort(globalPortField.getText()));
        creds.setUsername(globalUsernameField.getText().trim());

        if ("Password".equals(globalAuthTypeCombo.getValue())) {
            creds.setAuthType("password");
            creds.setPassword(globalPasswordField.getText());
        } else {
            creds.setAuthType("key");
            creds.setPrivateKey(globalKeyArea.getText());
            creds.setPassphrase(globalPassphraseField.getText());
        }

        runConnectionTest(creds, "Global profile");
    }

    // ==================== Tab 2: Provider Defaults ====================

    private ScrollPane buildProviderTab() {
        VBox tab = new VBox(16);
        tab.setPadding(new Insets(16));

        HBox infoBanner = DialogStyler.createInfoBox(
                "Set default SSH credentials per cloud provider. Overrides global defaults.",
                "info"
        );
        tab.getChildren().add(infoBanner);

        // Cards for each provider (skip GCP)
        for (CloudProvider provider : new CloudProvider[]{CloudProvider.AWS, CloudProvider.AZURE, CloudProvider.MANUAL}) {
            tab.getChildren().add(buildProviderCard(provider));
        }

        ScrollPane scroll = new ScrollPane(tab);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.getStyleClass().add("scroll-pane-transparent");
        return scroll;
    }

    private VBox buildProviderCard(CloudProvider provider) {
        String defaultUsername = switch (provider) {
            case AWS -> "ec2-user";
            case AZURE -> "azureuser";
            default -> "root";
        };

        FontAwesomeSolid providerIcon = switch (provider) {
            case AWS -> FontAwesomeSolid.CLOUD;
            case AZURE -> FontAwesomeSolid.CLOUD;
            default -> FontAwesomeSolid.SERVER;
        };

        TextField usernameField = createStyledTextField(defaultUsername);
        TextField portField = createStyledTextField("22");
        addNumericValidation(portField);

        ComboBox<String> authTypeCombo = createStyledComboBox();
        authTypeCombo.getItems().addAll("SSH Key", "Password");
        authTypeCombo.setValue("SSH Key");

        TextArea keyArea = createStyledTextArea("Paste private key content (PEM format)", 4);
        PasswordField passphraseField = new PasswordField();
        passphraseField.setPromptText("Key passphrase (optional)");
        stylePasswordField(passphraseField);

        PasswordField passwordField = new PasswordField();
        passwordField.setPromptText("SSH password");
        stylePasswordField(passwordField);

        Button browseBtn = createIconButton(FontAwesomeSolid.FOLDER_OPEN, "Browse for private key file");
        browseBtn.setOnAction(e -> browsePrivateKey(keyArea));

        VBox keyFields = new VBox(8);
        keyFields.getChildren().addAll(
                createFormRowWithAction("Private Key:", keyArea, browseBtn),
                createFormRow("Passphrase:", passphraseField)
        );

        VBox passwordFields = new VBox(8);
        passwordFields.getChildren().addAll(
                createFormRow("Password:", passwordField)
        );
        passwordFields.setVisible(false);
        passwordFields.setManaged(false);

        authTypeCombo.setOnAction(e -> toggleAuthFields(authTypeCombo, keyFields, passwordFields));

        // Load existing provider default
        Vault vault = vaultService.getCurrentVault();
        if (vault != null) {
            Credentials.SshCredentials existing = vault.getProviderSshDefault(provider);
            if (existing != null) {
                if (existing.getUsername() != null) usernameField.setText(existing.getUsername());
                if (existing.getPort() > 0) portField.setText(String.valueOf(existing.getPort()));
                if ("password".equals(existing.getAuthType())) {
                    authTypeCombo.setValue("Password");
                    if (existing.getPassword() != null) passwordField.setText(existing.getPassword());
                    toggleAuthFields(authTypeCombo, keyFields, passwordFields);
                } else {
                    if (existing.getPrivateKey() != null) keyArea.setText(existing.getPrivateKey());
                    if (existing.getPassphrase() != null) passphraseField.setText(existing.getPassphrase());
                }
            }
        }

        VBox formContent = new VBox(10);
        formContent.getChildren().addAll(
                createFormRow("Username:", usernameField),
                createFormRow("Port:", portField),
                createFormRow("Auth Type:", authTypeCombo),
                keyFields,
                passwordFields
        );

        Button saveBtn = new Button("Save " + provider.getCode().toUpperCase() + " Default");
        stylePrimaryButton(saveBtn);
        saveBtn.setOnAction(e -> saveProviderDefault(provider, usernameField, portField,
                authTypeCombo, keyArea, passphraseField, passwordField));

        Button testBtn = new Button("Test Connection...");
        testBtn.setGraphic(createSmallIcon(FontAwesomeSolid.PLUG));
        styleSecondaryButton(testBtn);
        testBtn.setOnAction(e -> testProviderConnection(provider, usernameField, portField,
                authTypeCombo, keyArea, passphraseField, passwordField));

        Button clearBtn = new Button("Clear");
        styleDangerButton(clearBtn);
        clearBtn.setOnAction(e -> clearProviderDefault(provider, usernameField, portField,
                authTypeCombo, keyArea, passphraseField, passwordField));

        HBox buttonBar = new HBox(10, saveBtn, testBtn, clearBtn);
        buttonBar.setAlignment(Pos.CENTER_LEFT);

        VBox card = createCard(provider.getDisplayName(), formContent, buttonBar);

        // Add provider icon to card title
        if (!card.getChildren().isEmpty() && card.getChildren().get(0) instanceof Label titleLabel) {
            FontIcon icon = new FontIcon(providerIcon);
            icon.setIconSize(16);
            icon.setIconColor(Color.web(AppTheme.PRIMARY));
            titleLabel.setGraphic(icon);
        }

        return card;
    }

    private void saveProviderDefault(CloudProvider provider, TextField usernameField, TextField portField,
                                     ComboBox<String> authTypeCombo, TextArea keyArea,
                                     PasswordField passphraseField, PasswordField passwordField) {
        if (!com.agency.mtacontrol.ui.components.diagnostics.VaultConflictPrompt
                .checkAndWarnIfStale(vaultService, "save provider SSH defaults")) return;

        Credentials.SshCredentials creds = new Credentials.SshCredentials();
        creds.setUsername(usernameField.getText().trim());
        creds.setPort(parsePort(portField.getText()));

        if ("Password".equals(authTypeCombo.getValue())) {
            creds.setAuthType("password");
            creds.setPassword(passwordField.getText());
        } else {
            creds.setAuthType("key");
            creds.setPrivateKey(keyArea.getText());
            creds.setPassphrase(passphraseField.getText());
        }

        try {
            Vault vault = vaultService.getCurrentVault();
            vault.setProviderSshDefault(provider, creds);
            vaultService.saveCurrentVaultAsync();
            ToastNotification.success(provider.getDisplayName() + " SSH default saved");
        } catch (Exception ex) {
            log.error("Failed to save provider SSH default for {}", provider, ex);
            ToastNotification.error("Failed to save: " + ex.getMessage());
        }
    }

    private void clearProviderDefault(CloudProvider provider, TextField usernameField, TextField portField,
                                      ComboBox<String> authTypeCombo, TextArea keyArea,
                                      PasswordField passphraseField, PasswordField passwordField) {
        boolean confirmed = DialogUtils.showDangerConfirmation(
                "Clear Provider Default",
                "Clear " + provider.getDisplayName() + " SSH default?",
                "Servers using this provider default will fall back to the global default.",
                "Clear"
        );
        if (!confirmed) return;

        try {
            Vault vault = vaultService.getCurrentVault();
            vault.setProviderSshDefault(provider, null);
            vaultService.saveCurrentVaultAsync();

            usernameField.clear();
            portField.setText("22");
            authTypeCombo.setValue("SSH Key");
            keyArea.clear();
            passphraseField.clear();
            passwordField.clear();
            toggleAuthFields(authTypeCombo,
                    (VBox) keyArea.getParent().getParent(),
                    (VBox) passwordField.getParent().getParent());

            ToastNotification.info(provider.getDisplayName() + " SSH default cleared");
        } catch (Exception ex) {
            log.error("Failed to clear provider SSH default for {}", provider, ex);
            ToastNotification.error("Failed to clear: " + ex.getMessage());
        }
    }

    private void testProviderConnection(CloudProvider provider, TextField usernameField, TextField portField,
                                         ComboBox<String> authTypeCombo, TextArea keyArea,
                                         PasswordField passphraseField, PasswordField passwordField) {
        Optional<String> hostOpt = DialogUtils.showTextInput(
                "Test Connection", "Enter a test host",
                "Host or IP address to test " + provider.getDisplayName() + " credentials against:", "");
        if (hostOpt.isEmpty() || hostOpt.get().isBlank()) return;

        String testHost = hostOpt.get().trim();
        Credentials.SshCredentials creds = new Credentials.SshCredentials();
        creds.setHost(testHost);
        creds.setPort(parsePort(portField.getText()));
        creds.setUsername(usernameField.getText().trim());

        if ("Password".equals(authTypeCombo.getValue())) {
            creds.setAuthType("password");
            creds.setPassword(passwordField.getText());
        } else {
            creds.setAuthType("key");
            creds.setPrivateKey(keyArea.getText());
            creds.setPassphrase(passphraseField.getText());
        }

        runConnectionTest(creds, provider.getDisplayName() + " default");
    }

    // ==================== Tab 3: Per-Server Credentials ====================

    private VBox buildServerTab() {
        VBox tab = new VBox(12);
        tab.setPadding(new Insets(16));
        VBox.setVgrow(tab, Priority.ALWAYS);

        // Toolbar
        HBox toolbar = new HBox(10);
        toolbar.setAlignment(Pos.CENTER_LEFT);

        serverSearchField = createStyledTextField("Search by label or IP...");
        serverSearchField.setPrefWidth(250);
        HBox.setHgrow(serverSearchField, Priority.ALWAYS);

        Button bulkAssignBtn = new Button("Bulk Assign");
        bulkAssignBtn.setGraphic(createSmallIcon(FontAwesomeSolid.LAYER_GROUP));
        StyleUtils.applySecondaryButton(bulkAssignBtn);
        bulkAssignBtn.setOnAction(e -> showBulkAssignDialog());

        Button refreshBtn = new Button("Refresh");
        refreshBtn.setGraphic(createSmallIcon(FontAwesomeSolid.SYNC));
        StyleUtils.applySecondaryButton(refreshBtn);
        refreshBtn.setOnAction(e -> refreshServerTable());

        toolbar.getChildren().addAll(serverSearchField, bulkAssignBtn, refreshBtn);

        // Table
        serverTable = new TableView<>();
        serverTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        serverTable.setPrefHeight(250);
        serverTable.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-border-color: " + AppTheme.border() + "; " +
                "-fx-border-radius: 4; -fx-background-radius: 4;");
        VBox.setVgrow(serverTable, Priority.ALWAYS);

        TableColumn<Server, String> labelCol = new TableColumn<>("Server Label");
        labelCol.setCellValueFactory(data -> new SimpleStringProperty(
                data.getValue().getLabel() != null ? data.getValue().getLabel() : data.getValue().getId()));
        labelCol.setPrefWidth(140);

        TableColumn<Server, String> ipCol = new TableColumn<>("IP Address");
        ipCol.setCellValueFactory(data -> new SimpleStringProperty(
                data.getValue().getPrimaryPublicIp() != null ? data.getValue().getPrimaryPublicIp() : "--"));
        ipCol.setPrefWidth(130);

        TableColumn<Server, String> providerCol = new TableColumn<>("Provider");
        providerCol.setCellValueFactory(data -> new SimpleStringProperty(
                data.getValue().getProvider() != null ? data.getValue().getProvider().getCode().toUpperCase() : "--"));
        providerCol.setPrefWidth(80);

        TableColumn<Server, String> statusCol = new TableColumn<>("Status");
        statusCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || getTableRow() == null || getTableRow().getItem() == null) {
                    setGraphic(null);
                    return;
                }
                Server server = getTableRow().getItem();
                ResolvedCredentials resolved = resolveForServer(server);
                StatusBadge badge;
                if (resolved != null && resolved.getSource() == ResolutionSource.SERVER_ID) {
                    badge = StatusBadge.fromString("OK", StatusBadge.Style.DOT);
                } else if (resolved != null) {
                    badge = StatusBadge.fromString("Inherited", StatusBadge.Style.DOT);
                } else {
                    badge = StatusBadge.fromString("None", StatusBadge.Style.DOT);
                }
                setGraphic(badge);
            }
        });
        statusCol.setCellValueFactory(data -> new SimpleStringProperty(""));
        statusCol.setPrefWidth(90);

        TableColumn<Server, String> sourceCol = new TableColumn<>("Source");
        sourceCol.setCellValueFactory(data -> {
            ResolvedCredentials resolved = resolveForServer(data.getValue());
            if (resolved != null) {
                return new SimpleStringProperty(resolved.getSource().getDisplayName());
            }
            return new SimpleStringProperty("--");
        });
        sourceCol.setPrefWidth(110);

        serverTable.getColumns().addAll(labelCol, ipCol, providerCol, statusCol, sourceCol);

        // Data
        serverData = FXCollections.observableArrayList(allServers);
        filteredServers = new FilteredList<>(serverData, s -> true);
        serverTable.setItems(filteredServers);

        serverSearchField.textProperty().addListener((obs, oldVal, newVal) -> {
            String filter = newVal != null ? newVal.toLowerCase().trim() : "";
            filteredServers.setPredicate(server -> {
                if (filter.isEmpty()) return true;
                String label = server.getLabel() != null ? server.getLabel().toLowerCase() : "";
                String ip = server.getPrimaryPublicIp() != null ? server.getPrimaryPublicIp().toLowerCase() : "";
                return label.contains(filter) || ip.contains(filter);
            });
        });

        // Empty state placeholder
        serverTable.setPlaceholder(EmptyState.emptyTable("servers"));

        // Detail panel
        serverDetailPanel = buildServerDetailPanel();
        serverDetailPanel.setVisible(false);
        serverDetailPanel.setManaged(false);

        serverTable.getSelectionModel().selectedItemProperty().addListener((obs, oldSel, newSel) -> {
            selectedServer = newSel;
            if (newSel != null) {
                serverDetailPanel.setVisible(true);
                serverDetailPanel.setManaged(true);
                populateServerDetail(newSel);
            } else {
                serverDetailPanel.setVisible(false);
                serverDetailPanel.setManaged(false);
            }
        });

        HBox sshTableToolbar = new com.agency.mtacontrol.ui.TableViewEnhancer<>(serverTable).buildCompactToolbar();
        tab.getChildren().addAll(toolbar, sshTableToolbar, serverTable, serverDetailPanel);
        return tab;
    }

    private VBox buildServerDetailPanel() {
        detailResolutionLabel = new Label();
        detailResolutionLabel.getStyleClass().addAll("font-sm","text-neutral-dark");

        detailHostField = createStyledTextField("Host or IP");
        detailUsernameField = createStyledTextField("Username");
        detailPortField = createStyledTextField("22");
        addNumericValidation(detailPortField);

        detailAuthTypeCombo = createStyledComboBox();
        detailAuthTypeCombo.getItems().addAll("SSH Key", "Password");
        detailAuthTypeCombo.setValue("SSH Key");

        detailKeyArea = createStyledTextArea("Paste private key content (PEM format)", 4);
        detailPassphraseField = new PasswordField();
        detailPassphraseField.setPromptText("Key passphrase (optional)");
        stylePasswordField(detailPassphraseField);

        detailPasswordField = new PasswordField();
        detailPasswordField.setPromptText("SSH password");
        stylePasswordField(detailPasswordField);

        Button browseBtn = createIconButton(FontAwesomeSolid.FOLDER_OPEN, "Browse for private key file");
        browseBtn.setOnAction(e -> browsePrivateKey(detailKeyArea));

        detailKeyFields = new VBox(8);
        detailKeyFields.getChildren().addAll(
                createFormRowWithAction("Private Key:", detailKeyArea, browseBtn),
                createFormRow("Passphrase:", detailPassphraseField)
        );

        detailPasswordFields = new VBox(8);
        detailPasswordFields.getChildren().addAll(
                createFormRow("Password:", detailPasswordField)
        );
        detailPasswordFields.setVisible(false);
        detailPasswordFields.setManaged(false);

        detailAuthTypeCombo.setOnAction(e -> toggleAuthFields(
                detailAuthTypeCombo, detailKeyFields, detailPasswordFields));

        VBox formContent = new VBox(10);
        formContent.getChildren().addAll(
                detailResolutionLabel,
                createFormRow("Host:", detailHostField),
                createFormRow("Username:", detailUsernameField),
                createFormRow("Port:", detailPortField),
                createFormRow("Auth Type:", detailAuthTypeCombo),
                detailKeyFields,
                detailPasswordFields
        );

        Button saveOverrideBtn = new Button("Save Override");
        saveOverrideBtn.setGraphic(createSmallIcon(FontAwesomeSolid.SAVE));
        stylePrimaryButton(saveOverrideBtn);
        saveOverrideBtn.setOnAction(e -> saveServerOverride());

        Button testBtn = new Button("Test Connection");
        testBtn.setGraphic(createSmallIcon(FontAwesomeSolid.PLUG));
        styleSecondaryButton(testBtn);
        testBtn.setOnAction(e -> testServerConnection());

        Button removeBtn = new Button("Remove Override");
        removeBtn.setGraphic(createSmallIcon(FontAwesomeSolid.TRASH));
        styleDangerButton(removeBtn);
        removeBtn.setOnAction(e -> removeServerOverride());

        HBox buttonBar = new HBox(10, saveOverrideBtn, testBtn, removeBtn);
        buttonBar.setAlignment(Pos.CENTER_LEFT);

        VBox card = createCard("Credential Details", formContent, buttonBar);
        return card;
    }

    private void populateServerDetail(Server server) {
        Vault vault = vaultService.getCurrentVault();
        if (vault == null) return;

        // Update card title
        if (!serverDetailPanel.getChildren().isEmpty() && serverDetailPanel.getChildren().get(0) instanceof Label titleLabel) {
            String name = server.getLabel() != null ? server.getLabel() : server.getId();
            titleLabel.setText(name + " -- Credential Details");
        }

        ResolvedCredentials resolved = resolveForServer(server);
        if (resolved != null) {
            detailResolutionLabel.setText("Resolved from: " + resolved.getSource().getDisplayName());
            Credentials.SshCredentials creds = resolved.getCredentials();

            detailHostField.setText(creds.getHost() != null ? creds.getHost() : "");
            detailUsernameField.setText(creds.getUsername() != null ? creds.getUsername() : "");
            detailPortField.setText(String.valueOf(creds.getPort() > 0 ? creds.getPort() : 22));

            if ("password".equals(creds.getAuthType())) {
                detailAuthTypeCombo.setValue("Password");
                detailPasswordField.setText(creds.getPassword() != null ? creds.getPassword() : "");
                detailKeyArea.clear();
                detailPassphraseField.clear();
                toggleAuthFields(detailAuthTypeCombo, detailKeyFields, detailPasswordFields);
            } else {
                detailAuthTypeCombo.setValue("SSH Key");
                detailKeyArea.setText(creds.getPrivateKey() != null ? creds.getPrivateKey() : "");
                detailPassphraseField.setText(creds.getPassphrase() != null ? creds.getPassphrase() : "");
                detailPasswordField.clear();
                toggleAuthFields(detailAuthTypeCombo, detailKeyFields, detailPasswordFields);
            }
        } else {
            detailResolutionLabel.setText("No credentials configured");
            String host = SshCredentialResolver.resolveHost(server);
            detailHostField.setText(host != null ? host : "");
            detailUsernameField.clear();
            detailPortField.setText(String.valueOf(server.getSshPort() > 0 ? server.getSshPort() : 22));
            detailAuthTypeCombo.setValue("SSH Key");
            detailKeyArea.clear();
            detailPassphraseField.clear();
            detailPasswordField.clear();
            toggleAuthFields(detailAuthTypeCombo, detailKeyFields, detailPasswordFields);
        }
    }

    private void saveServerOverride() {
        if (selectedServer == null) return;
        if (!com.agency.mtacontrol.ui.components.diagnostics.VaultConflictPrompt
                .checkAndWarnIfStale(vaultService, "save server-specific SSH credentials")) return;

        Credentials.SshCredentials creds = new Credentials.SshCredentials();
        creds.setServerId(selectedServer.getId());
        creds.setHost(detailHostField.getText().trim());
        creds.setUsername(detailUsernameField.getText().trim());
        creds.setPort(parsePort(detailPortField.getText()));

        if ("Password".equals(detailAuthTypeCombo.getValue())) {
            creds.setAuthType("password");
            creds.setPassword(detailPasswordField.getText());
        } else {
            creds.setAuthType("key");
            creds.setPrivateKey(detailKeyArea.getText());
            creds.setPassphrase(detailPassphraseField.getText());
        }

        try {
            Vault vault = vaultService.getCurrentVault();

            // Remove existing per-server cred if any
            String sId = selectedServer.getId();
            if (sId != null) {
                vault.removeCredentialsIf(c ->
                        c instanceof Credentials.SshCredentials ssh
                                && sId.equals(ssh.getServerId()));
            }

            vault.addCredential(creds);
            vaultService.saveCurrentVaultAsync();

            refreshServerTable();
            ToastNotification.success("SSH override saved for " +
                    (selectedServer.getLabel() != null ? selectedServer.getLabel() : selectedServer.getId()));
        } catch (Exception ex) {
            log.error("Failed to save server SSH override", ex);
            ToastNotification.error("Failed to save: " + ex.getMessage());
        }
    }

    private void removeServerOverride() {
        if (selectedServer == null) return;

        String name = selectedServer.getLabel() != null ? selectedServer.getLabel() : selectedServer.getId();
        boolean confirmed = DialogUtils.showDangerConfirmation(
                "Remove Override",
                "Remove SSH override for " + name + "?",
                "This server will fall back to provider or global default credentials.",
                "Remove"
        );
        if (!confirmed) return;

        try {
            Vault vault = vaultService.getCurrentVault();
            String sId = selectedServer.getId();
            if (sId != null) {
                vault.removeCredentialsIf(c ->
                        c instanceof Credentials.SshCredentials ssh
                                && sId.equals(ssh.getServerId()));
            }
            vaultService.saveCurrentVaultAsync();

            refreshServerTable();
            populateServerDetail(selectedServer);
            ToastNotification.info("SSH override removed for " + name);
        } catch (Exception ex) {
            log.error("Failed to remove server SSH override", ex);
            ToastNotification.error("Failed to remove: " + ex.getMessage());
        }
    }

    private void testServerConnection() {
        if (selectedServer == null) return;

        Credentials.SshCredentials creds = new Credentials.SshCredentials();
        creds.setHost(detailHostField.getText().trim());
        creds.setPort(parsePort(detailPortField.getText()));
        creds.setUsername(detailUsernameField.getText().trim());

        if ("Password".equals(detailAuthTypeCombo.getValue())) {
            creds.setAuthType("password");
            creds.setPassword(detailPasswordField.getText());
        } else {
            creds.setAuthType("key");
            creds.setPrivateKey(detailKeyArea.getText());
            creds.setPassphrase(detailPassphraseField.getText());
        }

        String name = selectedServer.getLabel() != null ? selectedServer.getLabel() : selectedServer.getId();
        runConnectionTest(creds, name);
    }

    private void refreshServerTable() {
        serverData.setAll(allServers);
        serverTable.refresh();
    }

    // ==================== Bulk Assign ====================

    private void showBulkAssignDialog() {
        Dialog<Void> dialog = new Dialog<>();
        dialog.setTitle("Bulk Assign SSH Credentials");
        dialog.initModality(javafx.stage.Modality.APPLICATION_MODAL);
        DialogStyler.applyStandardStyling(dialog);

        VBox content = new VBox(12);
        content.setPadding(new Insets(16));

        Label desc = new Label("Select servers and provide SSH credentials to assign to all selected servers.");
        desc.setWrapText(true);
        desc.getStyleClass().addAll("font-sm","text-neutral-dark");

        // Server checklist
        ListView<Server> serverListView = new ListView<>(FXCollections.observableArrayList(allServers));
        serverListView.setPrefHeight(150);
        serverListView.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        serverListView.setCellFactory(lv -> new ListCell<>() {
            @Override
            protected void updateItem(Server server, boolean empty) {
                super.updateItem(server, empty);
                if (empty || server == null) {
                    setText(null);
                } else {
                    String label = server.getLabel() != null ? server.getLabel() : server.getId();
                    String ip = server.getPrimaryPublicIp() != null ? " (" + server.getPrimaryPublicIp() + ")" : "";
                    setText(label + ip);
                }
            }
        });

        TextField bulkUsernameField = new TextField();
        bulkUsernameField.setPromptText("Username (e.g., root)");

        TextField bulkPortField = new TextField("22");
        bulkPortField.setPromptText("SSH Port");
        bulkPortField.setPrefWidth(80);
        addNumericValidation(bulkPortField);

        ComboBox<String> bulkAuthCombo = new ComboBox<>();
        bulkAuthCombo.getItems().addAll("SSH Key", "Password");
        bulkAuthCombo.setValue("SSH Key");

        TextArea bulkKeyArea = new TextArea();
        bulkKeyArea.setPromptText("Paste private key content");
        bulkKeyArea.setPrefRowCount(4);
        bulkKeyArea.getStyleClass().add("mono");

        Button bulkBrowseBtn = createIconButton(FontAwesomeSolid.FOLDER_OPEN, "Browse for key file");
        bulkBrowseBtn.setOnAction(e -> browsePrivateKey(bulkKeyArea));

        PasswordField bulkPassphraseField = new PasswordField();
        bulkPassphraseField.setPromptText("Key passphrase (optional)");

        PasswordField bulkPasswordField = new PasswordField();
        bulkPasswordField.setPromptText("SSH password");
        bulkPasswordField.setVisible(false);
        bulkPasswordField.setManaged(false);

        VBox bulkKeyFields = new VBox(8);
        HBox keyRow = new HBox(8, bulkKeyArea, bulkBrowseBtn);
        keyRow.setAlignment(Pos.TOP_LEFT);
        HBox.setHgrow(bulkKeyArea, Priority.ALWAYS);
        bulkKeyFields.getChildren().addAll(keyRow, bulkPassphraseField);

        bulkAuthCombo.setOnAction(e -> {
            boolean isKey = "SSH Key".equals(bulkAuthCombo.getValue());
            bulkKeyFields.setVisible(isKey);
            bulkKeyFields.setManaged(isKey);
            bulkPasswordField.setVisible(!isKey);
            bulkPasswordField.setManaged(!isKey);
        });

        HBox userPortRow = new HBox(12);
        userPortRow.setAlignment(Pos.CENTER_LEFT);
        VBox userBox = new VBox(4, new Label("Username:"), bulkUsernameField);
        HBox.setHgrow(userBox, Priority.ALWAYS);
        VBox portBox = new VBox(4, new Label("Port:"), bulkPortField);
        userPortRow.getChildren().addAll(userBox, portBox);

        content.getChildren().addAll(desc,
                new Label("Servers:"), serverListView,
                userPortRow,
                new Label("Auth Type:"), bulkAuthCombo,
                bulkKeyFields, bulkPasswordField);

        DialogPane dialogPane = dialog.getDialogPane();
        dialogPane.setContent(content);
        dialogPane.getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        dialogPane.setMinWidth(500);
        dialogPane.setMinHeight(500);

        Button okBtn = (Button) dialogPane.lookupButton(ButtonType.OK);
        okBtn.setText("Assign to Selected");
        DialogStyler.stylePrimaryButton(okBtn);

        Button cancelBtn = (Button) dialogPane.lookupButton(ButtonType.CANCEL);
        DialogStyler.styleSecondaryButton(cancelBtn);

        dialog.setResultConverter(bt -> {
            if (bt == ButtonType.OK) {
                List<Server> selected = new ArrayList<>(serverListView.getSelectionModel().getSelectedItems());
                if (selected.isEmpty()) {
                    ToastNotification.error("No servers selected");
                    return null;
                }

                String username = bulkUsernameField.getText().trim();
                if (username.isEmpty()) {
                    ToastNotification.error("Username is required");
                    return null;
                }

                try {
                    Vault vault = vaultService.getCurrentVault();
                    int port = parsePort(bulkPortField.getText());
                    for (Server server : selected) {
                        String serverId = server.getId();
                        // Remove existing per-server cred if server has an ID
                        if (serverId != null) {
                            vault.removeCredentialsIf(c ->
                                    c instanceof Credentials.SshCredentials ssh
                                            && serverId.equals(ssh.getServerId()));
                        }

                        Credentials.SshCredentials creds = new Credentials.SshCredentials();
                        creds.setServerId(serverId);
                        creds.setHost(SshCredentialResolver.resolveHost(server));
                        creds.setPort(port);
                        creds.setUsername(username);

                        if ("Password".equals(bulkAuthCombo.getValue())) {
                            creds.setAuthType("password");
                            creds.setPassword(bulkPasswordField.getText());
                        } else {
                            creds.setAuthType("key");
                            creds.setPrivateKey(bulkKeyArea.getText());
                            creds.setPassphrase(bulkPassphraseField.getText());
                        }

                        vault.addCredential(creds);
                    }
                    vaultService.saveCurrentVaultAsync();
                    refreshServerTable();
                    ToastNotification.success("SSH credentials assigned to " + selected.size() + " server(s)");
                } catch (Exception ex) {
                    log.error("Failed bulk assign", ex);
                    ToastNotification.error("Bulk assign failed: " + ex.getMessage());
                }
            }
            return null;
        });

        dialog.showAndWait();
    }

    // ==================== Shared Utilities ====================

    private ResolvedCredentials resolveForServer(Server server) {
        Vault vault = vaultService.getCurrentVault();
        if (vault == null) return null;
        return SshCredentialResolver.resolve(vault, server);
    }

    private void runConnectionTest(Credentials.SshCredentials creds, String label) {
        if (creds.getHost() == null || creds.getHost().isBlank()) {
            ToastNotification.error("Host is required for connection test");
            return;
        }
        if (creds.getUsername() == null || creds.getUsername().isBlank()) {
            ToastNotification.error("Username is required for connection test");
            return;
        }

        ToastNotification.info("Testing connection to " + creds.getHost() + "...");

        CompletableFuture.supplyAsync(() -> {
            SshConnectionService sshService = new SshConnectionService(false);
            return sshService.testConnection(creds);
        }).thenAcceptAsync(info -> {
            Platform.runLater(() -> {
                if (info.connected) {
                    ToastNotification.success("Connection to " + label + " (" + creds.getHost() + ") successful");
                } else {
                    ToastNotification.error("Connection to " + label + " failed: " +
                            (info.error != null ? info.error : "Unknown error"));
                }
            });
        }).exceptionally(ex -> {
            Platform.runLater(() -> {
                String friendlyMsg = ErrorSuggestionEngine.friendly(ex);
                ToastNotification.error("Connection test error: " + friendlyMsg);
            });
            return null;
        });
    }

    private void toggleAuthFields(ComboBox<String> authCombo, VBox keyFields, VBox passwordFields) {
        boolean isKey = "SSH Key".equals(authCombo.getValue());
        keyFields.setVisible(isKey);
        keyFields.setManaged(isKey);
        passwordFields.setVisible(!isKey);
        passwordFields.setManaged(!isKey);
    }

    private void browsePrivateKey(TextArea keyArea) {
        FileChooser fileChooser = new FileChooser();
        fileChooser.setTitle("Select Private Key File");
        fileChooser.getExtensionFilters().addAll(
                new FileChooser.ExtensionFilter("PEM Files", "*.pem"),
                new FileChooser.ExtensionFilter("All Key Files", "*.pem", "*.key", "*.ppk", "id_rsa", "id_ed25519"),
                new FileChooser.ExtensionFilter("All Files", "*.*")
        );

        File file = fileChooser.showOpenDialog(getDialogPane().getScene().getWindow());
        if (file != null) {
            try {
                String content = Files.readString(file.toPath(), StandardCharsets.UTF_8);
                keyArea.setText(content);
                ToastNotification.success("Key file loaded: " + file.getName());
            } catch (IOException ex) {
                log.error("Failed to read key file", ex);
                ToastNotification.error("Failed to read key file: " + ex.getMessage());
            }
        }
    }

    private void stylePasswordField(PasswordField field) {
        field.setStyle("-fx-font-size: 13px; -fx-padding: 8 12; " +
                "-fx-background-color: " + AppTheme.surface() + "; -fx-border-color: " + COLOR_BORDER + "; " +
                "-fx-border-radius: 4; -fx-background-radius: 4;");
        field.setPrefHeight(36);
    }

    private void addNumericValidation(TextField field) {
        field.textProperty().addListener((obs, oldVal, newVal) -> {
            if (newVal != null && !newVal.matches("\\d*")) {
                field.setText(oldVal);
            }
        });
    }

    private int parsePort(String text) {
        try {
            int port = Integer.parseInt(text.trim());
            return port > 0 && port <= 65535 ? port : 22;
        } catch (NumberFormatException e) {
            return 22;
        }
    }

    private FontIcon createSmallIcon(FontAwesomeSolid icon) {
        FontIcon fi = new FontIcon(icon);
        fi.setIconSize(12);
        fi.setIconColor(Color.web(AppTheme.textSecondary()));
        return fi;
    }
}
