package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.model.Credentials;
import com.agency.mtacontrol.model.Server;
import com.agency.mtacontrol.model.Vault;
import com.agency.mtacontrol.security.VaultService;
import com.agency.mtacontrol.service.dkim.DkimService;
import com.agency.mtacontrol.service.dns.*;
import com.agency.mtacontrol.service.ssh.SshConnectionService;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.Modality;
import com.agency.mtacontrol.ui.components.execution.ExecutionPanel;
import com.agency.mtacontrol.ui.theme.AppTheme;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;
import java.util.concurrent.CompletableFuture;

/**
 * Dialog for configuring DKIM for PowerMTA servers.
 *
 * Features:
 * - SSH connection configuration (password or key auth)
 * - DKIM key generation settings
 * - PowerMTA VMTA configuration
 * - DNS record generation
 * - Progress tracking and error handling
 */
public class DkimConfigDialog extends Dialog<DkimConfigDialog.DkimConfigResult> {

    private static final Logger log = LoggerFactory.getLogger(DkimConfigDialog.class);

    private final VaultService vaultService;
    private final List<Server> servers;
    private final DkimService dkimService;
    private final SshConnectionService sshConnectionService;

    // Server selection
    private ListView<String> serverListView;

    // SSH Configuration
    private ComboBox<String> sshCredentialsCombo;
    private RadioButton passwordAuthRadio;
    private RadioButton keyAuthRadio;
    private TextField sshHostField;
    private TextField sshPortField;
    private TextField sshUsernameField;
    private PasswordField sshPasswordField;
    private TextArea sshPrivateKeyArea;
    private PasswordField sshPassphraseField;
    private Button testConnectionButton;
    private Label connectionStatusLabel;

    // DKIM Configuration
    private TextField domainField;
    private TextField selectorField;
    private CheckBox useIpBasedSelectorsCheckbox;
    private TextField selectorPrefixField;
    private ComboBox<Integer> keySizeCombo;
    private ComboBox<String> pmtaVersionCombo;
    private CheckBox backupConfigCheckbox;
    private CheckBox restartPmtaCheckbox;
    private TextField pmtaConfigPathField;

    // DNS Options
    private CheckBox addToDnsCheckbox;
    private ComboBox<String> dnsProviderCombo;
    private ComboBox<String> dnsAccountCombo;
    private ComboBox<String> dnsDomainCombo;
    private CheckBox useCustomDomainCheckbox;

    // Progress
    private ExecutionPanel executionPanel;
    private TextArea dnsRecordsArea;

    public DkimConfigDialog(VaultService vaultService, List<Server> servers) {
        log.info("DkimConfigDialog constructor started");
        this.vaultService = vaultService;
        this.servers = servers != null ? servers : new ArrayList<>();
        this.dkimService = new DkimService();
        this.sshConnectionService = new SshConnectionService();
        log.info("Services initialized");

        setTitle("DKIM Configuration for PowerMTA");
        setHeaderText("Configure DKIM signing for " + this.servers.size() + " server(s)");
        initModality(Modality.NONE);  // Non-modal to allow parallel operations
        setResizable(true);
        log.info("Dialog properties set");

        // Build UI with ScrollPane wrapper
        DialogPane dialogPane = getDialogPane();
        log.info("Building content...");

        // Wrap content in ScrollPane for scrollability
        ScrollPane scrollPane = new ScrollPane(buildContent());
        scrollPane.setFitToWidth(true);
        scrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scrollPane.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        log.info("ScrollPane created");

        dialogPane.setContent(scrollPane);
        dialogPane.getButtonTypes().addAll(ButtonType.APPLY, ButtonType.CANCEL);
        dialogPane.setPrefWidth(850);
        dialogPane.setPrefHeight(700);
        dialogPane.setMinHeight(500);
        log.info("DialogPane configured");

        // Style the Apply button
        Button applyButton = (Button) dialogPane.lookupButton(ButtonType.APPLY);
        applyButton.setText("Configure DKIM");
        applyButton.getStyleClass().add("button-primary");

        // Handle Apply button click with event filter to prevent dialog from closing
        applyButton.addEventFilter(javafx.event.ActionEvent.ACTION, event -> {
            // Consume the event to prevent dialog from closing
            event.consume();
            // Run the configuration
            applyConfiguration();
        });

        // Handle result - only close when Cancel is clicked
        setResultConverter(buttonType -> {
            // Return null for cancel, dialog was already closed
            return null;
        });

        // Load SSH credentials
        loadSshCredentials();
        log.info("DkimConfigDialog constructor completed");
    }

    private VBox buildContent() {
        VBox content = new VBox(16);
        content.setPadding(new Insets(16));

        try {
            log.info("Building server section...");
            // Server Selection Section
            content.getChildren().add(buildServerSection());

            // Separator
            content.getChildren().add(new Separator());

            log.info("Building SSH section...");
            // SSH Configuration Section
            content.getChildren().add(buildSshSection());

            // Separator
            content.getChildren().add(new Separator());

            log.info("Building DKIM section...");
            // DKIM Configuration Section
            content.getChildren().add(buildDkimSection());

            // Separator
            content.getChildren().add(new Separator());

            log.info("Building DNS section...");
            // DNS Options Section
            content.getChildren().add(buildDnsSection());

            // Separator
            content.getChildren().add(new Separator());

            log.info("Building progress section...");
            // Progress Section
            content.getChildren().add(buildProgressSection());

            log.info("All sections built successfully");
        } catch (Exception e) {
            log.error("Error building DKIM dialog content", e);
            content.getChildren().add(new Label("Error building dialog: " + e.getMessage()));
        }

        return content;
    }

    private VBox buildServerSection() {
        VBox section = new VBox(8);

        Label title = new Label("Target Servers");
        title.setStyle("-fx-font-size: 16px; -fx-font-weight: bold;");

        serverListView = new ListView<>();
        serverListView.setPrefHeight(100);
        serverListView.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);

        for (Server server : servers) {
            String display = server.getDisplayName() + " (" + server.getPrimaryPublicIp() + ")";
            if (server.getSecondaryIps() != null && !server.getSecondaryIps().isEmpty()) {
                display += " + " + server.getSecondaryIps().size() + " secondary IPs";
            }
            serverListView.getItems().add(display);
        }

        // Select all by default
        serverListView.getSelectionModel().selectAll();

        Label hint = new Label("Select servers to configure DKIM. Each server must have PowerMTA installed.");
        hint.setStyle("-fx-font-size: 11px; -fx-text-fill: #666;");

        section.getChildren().addAll(title, serverListView, hint);
        return section;
    }

    private VBox buildSshSection() {
        VBox section = new VBox(12);

        Label title = new Label("SSH Connection");
        title.setStyle("-fx-font-size: 16px; -fx-font-weight: bold;");

        // Saved credentials dropdown
        HBox credRow = new HBox(12);
        credRow.setAlignment(Pos.CENTER_LEFT);

        VBox credBox = new VBox(4);
        credBox.getChildren().add(new Label("Use Saved Credentials:"));
        sshCredentialsCombo = new ComboBox<>();
        sshCredentialsCombo.setPromptText("Select or enter manually below");
        sshCredentialsCombo.setPrefWidth(300);
        sshCredentialsCombo.setOnAction(e -> onSshCredentialSelected());
        credBox.getChildren().add(sshCredentialsCombo);

        testConnectionButton = new Button("Test Connection");
        testConnectionButton.setOnAction(e -> testSshConnection());

        connectionStatusLabel = new Label("");
        connectionStatusLabel.setStyle("-fx-font-size: 12px;");

        credRow.getChildren().addAll(credBox, testConnectionButton, connectionStatusLabel);

        // Auth type selection
        HBox authTypeRow = new HBox(24);
        authTypeRow.setAlignment(Pos.CENTER_LEFT);

        ToggleGroup authGroup = new ToggleGroup();
        passwordAuthRadio = new RadioButton("Password Authentication");
        passwordAuthRadio.setToggleGroup(authGroup);
        passwordAuthRadio.setSelected(true);
        passwordAuthRadio.setOnAction(e -> updateAuthFields());

        keyAuthRadio = new RadioButton("SSH Key Authentication");
        keyAuthRadio.setToggleGroup(authGroup);
        keyAuthRadio.setOnAction(e -> updateAuthFields());

        authTypeRow.getChildren().addAll(passwordAuthRadio, keyAuthRadio);

        // Note about server IPs
        Label sshHint = new Label("Note: SSH will connect to each server's public IP automatically. Configure authentication below.");
        sshHint.setStyle("-fx-font-size: 11px; -fx-text-fill: #0066cc; -fx-font-style: italic;");

        // SSH details row 1 (removed Host/IP - uses server's public IP)
        HBox sshRow1 = new HBox(16);
        sshRow1.setAlignment(Pos.CENTER_LEFT);

        // Hidden host field (will be set dynamically per server)
        sshHostField = new TextField();
        sshHostField.setVisible(false);
        sshHostField.setManaged(false);

        VBox portBox = new VBox(4);
        portBox.getChildren().add(new Label("SSH Port:"));
        sshPortField = new TextField("22");
        sshPortField.setPrefWidth(80);
        portBox.getChildren().add(sshPortField);

        VBox userBox = new VBox(4);
        userBox.getChildren().add(new Label("Username:"));
        sshUsernameField = new TextField();
        sshUsernameField.setPromptText("root");
        sshUsernameField.setPrefWidth(150);
        userBox.getChildren().add(sshUsernameField);

        sshRow1.getChildren().addAll(portBox, userBox);

        // Password auth fields
        VBox passwordBox = new VBox(4);
        passwordBox.getChildren().add(new Label("Password:"));
        sshPasswordField = new PasswordField();
        sshPasswordField.setPromptText("SSH password");
        sshPasswordField.setPrefWidth(300);
        passwordBox.getChildren().add(sshPasswordField);

        // Key auth fields
        VBox keyBox = new VBox(8);
        keyBox.setVisible(false);

        VBox keyContentBox = new VBox(4);
        keyContentBox.getChildren().add(new Label("Private Key (PEM format):"));
        sshPrivateKeyArea = new TextArea();
        sshPrivateKeyArea.setPromptText("-----BEGIN RSA PRIVATE KEY-----\n...\n-----END RSA PRIVATE KEY-----");
        sshPrivateKeyArea.setPrefHeight(100);
        sshPrivateKeyArea.setStyle("-fx-font-family: monospace; -fx-font-size: 11px;");
        keyContentBox.getChildren().add(sshPrivateKeyArea);

        HBox passphraseRow = new HBox(12);
        passphraseRow.setAlignment(Pos.CENTER_LEFT);
        passphraseRow.getChildren().add(new Label("Key Passphrase (if encrypted):"));
        sshPassphraseField = new PasswordField();
        sshPassphraseField.setPromptText("Leave empty if no passphrase");
        sshPassphraseField.setPrefWidth(200);
        passphraseRow.getChildren().add(sshPassphraseField);

        keyBox.getChildren().addAll(keyContentBox, passphraseRow);

        section.getChildren().addAll(title, credRow, sshHint, authTypeRow, sshRow1, passwordBox, keyBox);

        // Store reference to keyBox for visibility toggle
        keyBox.setId("keyAuthBox");
        passwordBox.setId("passwordAuthBox");

        return section;
    }

    private VBox buildDkimSection() {
        VBox section = new VBox(12);

        Label title = new Label("DKIM Configuration");
        title.setStyle("-fx-font-size: 16px; -fx-font-weight: bold;");

        // Row 1: Domain and Selector
        HBox row1 = new HBox(16);
        row1.setAlignment(Pos.CENTER_LEFT);

        VBox domainBox = new VBox(4);
        domainBox.getChildren().add(new Label("Signing Domain:"));
        domainField = new TextField();
        domainField.setPromptText("e.g., example.com");
        domainField.setPrefWidth(200);
        domainBox.getChildren().add(domainField);

        VBox selectorBox = new VBox(4);
        selectorBox.getChildren().add(new Label("DKIM Selector:"));
        selectorField = new TextField("mail");
        selectorField.setPromptText("e.g., mail, dkim2024");
        selectorField.setPrefWidth(150);
        selectorBox.getChildren().add(selectorField);

        VBox keySizeBox = new VBox(4);
        keySizeBox.getChildren().add(new Label("Key Size:"));
        keySizeCombo = new ComboBox<>(FXCollections.observableArrayList(1024, 2048, 4096));
        keySizeCombo.setValue(2048);
        keySizeCombo.setPrefWidth(100);
        keySizeBox.getChildren().add(keySizeCombo);

        VBox pmtaVersionBox = new VBox(4);
        pmtaVersionBox.getChildren().add(new Label("PowerMTA Version:"));
        pmtaVersionCombo = new ComboBox<>(FXCollections.observableArrayList(
                "5.x (Latest)",
                "4.5.x",
                "4.0.x",
                "3.x (Legacy)"
        ));
        pmtaVersionCombo.setValue("4.5.x");
        pmtaVersionCombo.setPrefWidth(130);
        pmtaVersionCombo.setOnAction(e -> updatePmtaVersionHint());
        pmtaVersionBox.getChildren().add(pmtaVersionCombo);

        row1.getChildren().addAll(domainBox, selectorBox, keySizeBox, pmtaVersionBox);

        // Row 2: IP-based selectors
        HBox row2 = new HBox(16);
        row2.setAlignment(Pos.CENTER_LEFT);

        useIpBasedSelectorsCheckbox = new CheckBox("Use unique selector per IP (recommended for multiple IPs)");
        useIpBasedSelectorsCheckbox.setOnAction(e -> {
            selectorPrefixField.setDisable(!useIpBasedSelectorsCheckbox.isSelected());
            selectorField.setDisable(useIpBasedSelectorsCheckbox.isSelected());
        });

        VBox prefixBox = new VBox(4);
        prefixBox.getChildren().add(new Label("Selector Prefix:"));
        selectorPrefixField = new TextField("dkim");
        selectorPrefixField.setPromptText("e.g., dkim -> dkim1, dkim2");
        selectorPrefixField.setPrefWidth(120);
        selectorPrefixField.setDisable(true);
        prefixBox.getChildren().add(selectorPrefixField);

        row2.getChildren().addAll(useIpBasedSelectorsCheckbox, prefixBox);

        // Row 3: Additional options
        HBox row3 = new HBox(24);
        row3.setAlignment(Pos.CENTER_LEFT);

        backupConfigCheckbox = new CheckBox("Backup existing PMTA config");
        backupConfigCheckbox.setSelected(true);

        restartPmtaCheckbox = new CheckBox("Restart PowerMTA after configuration");
        restartPmtaCheckbox.setSelected(true);

        row3.getChildren().addAll(backupConfigCheckbox, restartPmtaCheckbox);

        // Row 4: Custom PMTA config path
        HBox row4 = new HBox(12);
        row4.setAlignment(Pos.CENTER_LEFT);

        row4.getChildren().add(new Label("PMTA Config Path (optional):"));
        pmtaConfigPathField = new TextField();
        pmtaConfigPathField.setPromptText("/etc/pmta/config (default)");
        pmtaConfigPathField.setPrefWidth(300);
        row4.getChildren().add(pmtaConfigPathField);

        section.getChildren().addAll(title, row1, row2, row3, row4);
        return section;
    }

    private VBox buildDnsSection() {
        VBox section = new VBox(12);

        Label title = new Label("DNS Records (Optional)");
        title.setStyle("-fx-font-size: 16px; -fx-font-weight: bold;");

        addToDnsCheckbox = new CheckBox("Automatically add DKIM DNS TXT records");
        addToDnsCheckbox.setOnAction(e -> {
            boolean enabled = addToDnsCheckbox.isSelected();
            dnsProviderCombo.setDisable(!enabled);
            dnsAccountCombo.setDisable(!enabled);
            dnsDomainCombo.setDisable(!enabled);

            // If DNS is disabled, re-enable manual domain entry
            if (!enabled) {
                domainField.setDisable(false);
            } else if (dnsDomainCombo.getValue() != null) {
                // If DNS is enabled and domain is selected, use it
                if (useCustomDomainCheckbox == null || !useCustomDomainCheckbox.isSelected()) {
                    domainField.setText(dnsDomainCombo.getValue());
                    domainField.setDisable(true);
                }
            }
        });

        HBox dnsRow = new HBox(16);
        dnsRow.setAlignment(Pos.CENTER_LEFT);

        VBox providerBox = new VBox(4);
        providerBox.getChildren().add(new Label("DNS Provider:"));
        dnsProviderCombo = new ComboBox<>(FXCollections.observableArrayList("Cloudflare", "DeSec", "GoDaddy", "Namecheap"));
        dnsProviderCombo.setPromptText("Select provider");
        dnsProviderCombo.setPrefWidth(150);
        dnsProviderCombo.setDisable(true);
        dnsProviderCombo.setOnAction(e -> onDnsProviderChanged());
        providerBox.getChildren().add(dnsProviderCombo);

        VBox accountBox = new VBox(4);
        accountBox.getChildren().add(new Label("Account:"));
        dnsAccountCombo = new ComboBox<>();
        dnsAccountCombo.setPromptText("Select account");
        dnsAccountCombo.setPrefWidth(200);
        dnsAccountCombo.setDisable(true);
        dnsAccountCombo.setOnAction(e -> onDnsAccountChanged());
        accountBox.getChildren().add(dnsAccountCombo);

        VBox domainSelectBox = new VBox(4);
        domainSelectBox.getChildren().add(new Label("Domain:"));
        dnsDomainCombo = new ComboBox<>();
        dnsDomainCombo.setPromptText("Select domain");
        dnsDomainCombo.setPrefWidth(200);
        dnsDomainCombo.setDisable(true);
        // When DNS domain is selected, use it as the signing domain
        dnsDomainCombo.setOnAction(e -> onDnsDomainSelected());
        domainSelectBox.getChildren().add(dnsDomainCombo);

        dnsRow.getChildren().addAll(providerBox, accountBox, domainSelectBox);

        // Custom domain option
        HBox customDomainRow = new HBox(12);
        customDomainRow.setAlignment(Pos.CENTER_LEFT);

        useCustomDomainCheckbox = new CheckBox("Use custom signing domain instead of selected DNS domain");
        useCustomDomainCheckbox.setOnAction(e -> {
            // If unchecked and DNS domain is selected, use DNS domain
            if (!useCustomDomainCheckbox.isSelected() && dnsDomainCombo.getValue() != null && addToDnsCheckbox.isSelected()) {
                domainField.setText(dnsDomainCombo.getValue());
                domainField.setDisable(true);
            } else {
                domainField.setDisable(false);
            }
        });
        customDomainRow.getChildren().add(useCustomDomainCheckbox);

        Label dnsHint = new Label("When DNS is enabled, the selected domain will be used as the DKIM signing domain. Check the box above to use a custom domain instead.");
        dnsHint.setStyle("-fx-font-size: 11px; -fx-text-fill: #666;");
        dnsHint.setWrapText(true);

        section.getChildren().addAll(title, addToDnsCheckbox, dnsRow, customDomainRow, dnsHint);
        return section;
    }

    private VBox buildProgressSection() {
        VBox section = new VBox(8);

        executionPanel = new ExecutionPanel("SSH Test", "Generate Key", "Deploy", "DNS Records");
        executionPanel.hide();
        VBox.setVgrow(executionPanel, Priority.ALWAYS);

        Label dnsTitle = new Label("DKIM DNS TXT Records (copy these to your DNS provider):");
        dnsTitle.setStyle("-fx-font-size: 12px; -fx-font-weight: bold;");

        dnsRecordsArea = new TextArea();
        dnsRecordsArea.setEditable(false);
        dnsRecordsArea.setPrefHeight(100);
        dnsRecordsArea.setStyle("-fx-font-family: monospace; -fx-font-size: 11px;");
        dnsRecordsArea.setPromptText("DNS records will appear here after configuration...");

        section.getChildren().addAll(executionPanel, dnsTitle, dnsRecordsArea);
        return section;
    }

    private void loadSshCredentials() {
        sshCredentialsCombo.getItems().clear();
        sshCredentialsCombo.getItems().add("-- Enter manually --");

        if (vaultService == null) return;

        Vault vault = vaultService.getCurrentVault();
        if (vault == null || vault.getVisibleCredentials() == null) return;

        for (Credentials cred : vault.getVisibleCredentials()) {
            if (cred instanceof Credentials.SshCredentials sshCred) {
                String label = cred.getLabel() != null ? cred.getLabel() : sshCred.getHost();
                sshCredentialsCombo.getItems().add(label);
            }
        }

        // Auto-fill default username based on server provider
        if (!servers.isEmpty()) {
            Server firstServer = servers.get(0);
            // Default username for AWS EC2
            if (firstServer.getProvider() != null &&
                    firstServer.getProvider().name().toLowerCase().contains("aws")) {
                sshUsernameField.setText("ec2-user");
            } else {
                sshUsernameField.setText("root");
            }
        }
    }

    private void onSshCredentialSelected() {
        String selected = sshCredentialsCombo.getValue();
        if (selected == null || selected.equals("-- Enter manually --")) {
            return;
        }

        // Find and load the credential
        if (vaultService == null) return;

        Vault vault = vaultService.getCurrentVault();
        if (vault == null || vault.getVisibleCredentials() == null) return;

        for (Credentials cred : vault.getVisibleCredentials()) {
            if (cred instanceof Credentials.SshCredentials sshCred) {
                String label = cred.getLabel() != null ? cred.getLabel() : sshCred.getHost();
                if (label.equals(selected)) {
                    // Fill in the fields
                    sshHostField.setText(sshCred.getHost());
                    sshPortField.setText(String.valueOf(sshCred.getPort()));
                    sshUsernameField.setText(sshCred.getUsername());

                    if ("key".equals(sshCred.getAuthType())) {
                        keyAuthRadio.setSelected(true);
                        sshPrivateKeyArea.setText(sshCred.getPrivateKey());
                        sshPassphraseField.setText(sshCred.getPassphrase());
                    } else {
                        passwordAuthRadio.setSelected(true);
                        sshPasswordField.setText(sshCred.getPassword());
                    }

                    updateAuthFields();
                    break;
                }
            }
        }
    }

    private void updateAuthFields() {
        boolean useKey = keyAuthRadio.isSelected();

        // Find the auth boxes by ID and toggle visibility
        VBox parent = (VBox) sshPasswordField.getParent();
        if (parent != null) {
            parent.setVisible(!useKey);
            parent.setManaged(!useKey);
        }

        // Find key box
        for (javafx.scene.Node node : ((VBox) getDialogPane().getContent()).getChildren()) {
            if (node instanceof VBox vbox) {
                for (javafx.scene.Node child : vbox.getChildren()) {
                    if (child instanceof VBox innerBox && "keyAuthBox".equals(innerBox.getId())) {
                        innerBox.setVisible(useKey);
                        innerBox.setManaged(useKey);
                    }
                    if (child instanceof VBox innerBox && "passwordAuthBox".equals(innerBox.getId())) {
                        innerBox.setVisible(!useKey);
                        innerBox.setManaged(!useKey);
                    }
                }
            }
        }
    }

    private void testSshConnection() {
        connectionStatusLabel.setText("Testing connection...");
        connectionStatusLabel.setStyle("-fx-text-fill: #0066cc;");

        // Get the first selected server to test connection
        List<Integer> selectedIndices = serverListView.getSelectionModel().getSelectedIndices();
        if (selectedIndices.isEmpty() || servers.isEmpty()) {
            connectionStatusLabel.setText("No server selected to test");
            connectionStatusLabel.setStyle("-fx-text-fill: " + AppTheme.DANGER + ";");
            return;
        }

        int firstSelectedIndex = selectedIndices.get(0);
        if (firstSelectedIndex >= servers.size()) {
            connectionStatusLabel.setText("Invalid server selection");
            connectionStatusLabel.setStyle("-fx-text-fill: " + AppTheme.DANGER + ";");
            return;
        }

        Server testServer = servers.get(firstSelectedIndex);
        String testHost = testServer.getPrimaryPublicIp();

        if (testHost == null || testHost.isEmpty()) {
            connectionStatusLabel.setText("Server has no public IP");
            connectionStatusLabel.setStyle("-fx-text-fill: " + AppTheme.DANGER + ";");
            return;
        }

        Credentials.SshCredentials creds = buildSshCredentials();
        if (creds == null) {
            connectionStatusLabel.setText("Please fill in SSH details");
            connectionStatusLabel.setStyle("-fx-text-fill: " + AppTheme.DANGER + ";");
            return;
        }

        // Set the test server's IP for the connection test
        creds.setHost(testHost);

        connectionStatusLabel.setText("Testing connection to " + testHost + "...");

        CompletableFuture.runAsync(() -> {
            try {
                var result = sshConnectionService.testConnection(creds);
                Platform.runLater(() -> {
                    if (result.connected) {
                        connectionStatusLabel.setText("Connected to " + testHost + " successfully!");
                        connectionStatusLabel.setStyle("-fx-text-fill: " + AppTheme.SUCCESS + ";");
                    } else {
                        connectionStatusLabel.setText("Failed: " + result.error);
                        connectionStatusLabel.setStyle("-fx-text-fill: " + AppTheme.DANGER + ";");
                    }
                });
            } catch (Exception e) {
                Platform.runLater(() -> {
                    connectionStatusLabel.setText("Error: " + e.getMessage());
                    connectionStatusLabel.setStyle("-fx-text-fill: " + AppTheme.DANGER + ";");
                });
            }
        });
    }

    /**
     * Build SSH credentials template from the dialog fields.
     * Host is left empty as each server will use its own public IP.
     */
    private Credentials.SshCredentials buildSshCredentials() {
        String portStr = sshPortField.getText().trim();
        String username = sshUsernameField.getText().trim();

        // Username is required, host is not (will use server's public IP)
        if (username.isEmpty()) {
            return null;
        }

        // Validate password or key auth
        if (keyAuthRadio.isSelected()) {
            String privateKey = sshPrivateKeyArea.getText().trim();
            if (privateKey.isEmpty()) {
                return null; // Key auth requires a private key
            }
        } else {
            String password = sshPasswordField.getText();
            if (password.isEmpty()) {
                return null; // Password auth requires a password
            }
        }

        int port = 22;
        try {
            port = Integer.parseInt(portStr);
        } catch (NumberFormatException ignored) {}

        Credentials.SshCredentials creds = new Credentials.SshCredentials();
        creds.setHost(""); // Will be set per server
        creds.setPort(port);
        creds.setUsername(username);

        if (keyAuthRadio.isSelected()) {
            creds.setAuthType("key");
            creds.setPrivateKey(sshPrivateKeyArea.getText());
            creds.setPassphrase(sshPassphraseField.getText());
        } else {
            creds.setAuthType("password");
            creds.setPassword(sshPasswordField.getText());
        }

        return creds;
    }

    private void onDnsProviderChanged() {
        String provider = dnsProviderCombo.getValue();
        if (provider == null) return;

        dnsAccountCombo.getItems().clear();
        dnsDomainCombo.getItems().clear();

        if (vaultService == null) return;

        Vault vault = vaultService.getCurrentVault();
        if (vault == null || vault.getVisibleCredentials() == null) return;

        for (Credentials cred : vault.getVisibleCredentials()) {
            boolean matches = switch (provider) {
                case "Cloudflare" -> cred instanceof Credentials.CloudflareCredentials;
                case "DeSec" -> cred instanceof Credentials.DesecCredentials;
                case "GoDaddy" -> cred instanceof Credentials.GodaddyCredentials;
                case "Namecheap" -> cred instanceof Credentials.NamecheapCredentials;
                default -> false;
            };

            if (matches && cred.getLabel() != null) {
                dnsAccountCombo.getItems().add(cred.getLabel());
            }
        }
    }

    private void onDnsAccountChanged() {
        // Load domains for the selected account
        String provider = dnsProviderCombo.getValue();
        String accountLabel = dnsAccountCombo.getValue();

        if (provider == null || accountLabel == null) return;

        dnsDomainCombo.getItems().clear();
        log.info("Loading domains for {} account: {}", provider, accountLabel);

        // Load domains asynchronously
        CompletableFuture.runAsync(() -> {
            try {
                List<String> domains = loadDomainsForAccount(provider, accountLabel);
                Platform.runLater(() -> {
                    dnsDomainCombo.getItems().addAll(domains);
                    if (!domains.isEmpty()) {
                        // Select the first domain by default
                        dnsDomainCombo.setValue(domains.get(0));
                        // Trigger domain selection to update signing domain
                        onDnsDomainSelected();
                        appendLog("Loaded " + domains.size() + " domain(s) from " + provider);
                    } else {
                        appendLog("No domains found for account: " + accountLabel);
                    }
                });
            } catch (Exception e) {
                log.error("Error loading domains from {}", provider, e);
                Platform.runLater(() -> {
                    appendLog("Error loading domains: " + e.getMessage());
                });
            }
        });
    }

    /**
     * Called when a DNS domain is selected from the dropdown.
     * Sets the signing domain to match the selected DNS domain unless custom domain is enabled.
     */
    private void onDnsDomainSelected() {
        String selectedDomain = dnsDomainCombo.getValue();
        if (selectedDomain == null || selectedDomain.isEmpty()) {
            return;
        }

        // Check if custom domain checkbox is enabled
        if (useCustomDomainCheckbox == null || !useCustomDomainCheckbox.isSelected()) {
            // Use the selected DNS domain as the signing domain
            domainField.setText(selectedDomain);
            domainField.setDisable(true);
            log.info("Using DNS domain as signing domain: {}", selectedDomain);
        }
    }

    private List<String> loadDomainsForAccount(String provider, String accountLabel) throws Exception {
        List<String> domains = new ArrayList<>();

        if (vaultService == null) return domains;

        var vault = vaultService.getCurrentVault();
        if (vault == null || vault.getVisibleCredentials() == null) return domains;

        for (var cred : vault.getVisibleCredentials()) {
            if (!accountLabel.equals(cred.getLabel())) continue;

            switch (provider) {
                case "Cloudflare" -> {
                    if (cred instanceof Credentials.CloudflareCredentials cfCred) {
                        var cf = new CloudflareDnsService(cfCred.getApiToken(), null, null);
                        domains.addAll(cf.listDomains());
                    }
                }
                case "DeSec" -> {
                    if (cred instanceof Credentials.DesecCredentials desecCred) {
                        var desec = new DesecDnsService(desecCred.getApiToken(), null);
                        domains.addAll(desec.listDomains());
                    }
                }
                case "GoDaddy" -> {
                    if (cred instanceof Credentials.GodaddyCredentials gdCred) {
                        var gd = new GodaddyDnsService(gdCred.getApiKey(), gdCred.getApiSecret(), null);
                        domains.addAll(gd.listDomains());
                    }
                }
                case "Namecheap" -> {
                    if (cred instanceof Credentials.NamecheapCredentials ncCred) {
                        var nc = new NamecheapDnsService(ncCred.getApiUser(), ncCred.getApiKey(),
                                ncCred.getUsername(), ncCred.getClientIp(), null);
                        domains.addAll(nc.listDomains());
                    }
                }
            }
            break;
        }

        return domains;
    }

    private void applyConfiguration() {
        // Validate inputs first (on UI thread)
        String domain = domainField.getText().trim();
        if (domain.isEmpty()) {
            showError("Please enter a signing domain.");
            return;
        }

        Credentials.SshCredentials sshCreds = buildSshCredentials();
        if (sshCreds == null) {
            showError("Please fill in SSH authentication details:\n- Username is required\n- Password or SSH private key is required");
            return;
        }

        // Get selected servers
        List<Integer> selectedIndices = new ArrayList<>(serverListView.getSelectionModel().getSelectedIndices());
        if (selectedIndices.isEmpty()) {
            showError("Please select at least one server.");
            return;
        }

        // Get selected servers list
        List<Server> selectedServers = new ArrayList<>();
        for (int index : selectedIndices) {
            if (index < servers.size()) {
                selectedServers.add(servers.get(index));
            }
        }

        if (selectedServers.isEmpty()) {
            showError("No valid servers selected.");
            return;
        }

        // Show progress
        executionPanel.reset();
        executionPanel.show();
        executionPanel.startTimer();
        executionPanel.setTotal(selectedServers.size());
        dnsRecordsArea.clear();

        // Build DKIM config
        DkimService.DkimConfig dkimConfig = new DkimService.DkimConfig();
        dkimConfig.domain = domain;
        dkimConfig.selector = selectorField.getText().trim();
        dkimConfig.useIpBasedSelectors = useIpBasedSelectorsCheckbox.isSelected();
        dkimConfig.selectorPrefix = selectorPrefixField.getText().trim();
        dkimConfig.keySize = keySizeCombo.getValue();
        dkimConfig.pmtaVersion = getPmtaVersionNumber();
        dkimConfig.backupExisting = backupConfigCheckbox.isSelected();
        dkimConfig.restartPmta = restartPmtaCheckbox.isSelected();
        dkimConfig.pmtaConfigPath = pmtaConfigPathField.getText().trim().isEmpty() ?
                null : pmtaConfigPathField.getText().trim();

        // Check if DNS auto-addition is requested
        boolean addToDns = addToDnsCheckbox.isSelected() &&
                           dnsProviderCombo.getValue() != null &&
                           dnsAccountCombo.getValue() != null;

        appendLog("=== DKIM Bulk Configuration Started ===");
        appendLog("Servers to configure: " + selectedServers.size());
        appendLog("Domain: " + domain);
        appendLog("Selector: " + (dkimConfig.useIpBasedSelectors ?
                dkimConfig.selectorPrefix + "* (per IP)" : dkimConfig.selector));
        appendLog("Key Size: " + dkimConfig.keySize + " bits");
        appendLog("PowerMTA Version: " + pmtaVersionCombo.getValue());
        appendLog("DNS Auto-Addition: " + (addToDns ? "Yes" : "No"));
        appendLog("Parallel Processing: Yes");
        appendLog("");

        // Disable the Apply button during processing
        Button applyButton = (Button) getDialogPane().lookupButton(ButtonType.APPLY);
        applyButton.setDisable(true);

        // Create result object to track progress
        DkimConfigResult result = new DkimConfigResult();
        result.serverResults = Collections.synchronizedList(new ArrayList<>());

        // Run bulk configuration asynchronously with parallel processing
        CompletableFuture.runAsync(() -> {
            List<DkimService.DkimKeyInfo> allKeys = Collections.synchronizedList(new ArrayList<>());
            StringBuilder dnsRecords = new StringBuilder();
            int totalServers = selectedServers.size();
            java.util.concurrent.atomic.AtomicInteger completedCount = new java.util.concurrent.atomic.AtomicInteger(0);
            java.util.concurrent.atomic.AtomicInteger successCount = new java.util.concurrent.atomic.AtomicInteger(0);
            java.util.concurrent.atomic.AtomicInteger failedCount = new java.util.concurrent.atomic.AtomicInteger(0);

            // Phase 1: Test SSH connections to all servers in parallel
            appendLog("=== Phase 1: Testing SSH Connections ===");
            executionPanel.startPhase("SSH Test");

            Map<Server, Boolean> connectionResults = Collections.synchronizedMap(new HashMap<>());
            Map<Server, String> connectionErrors = Collections.synchronizedMap(new HashMap<>());

            List<CompletableFuture<Void>> connectionTests = new ArrayList<>();
            for (Server server : selectedServers) {
                CompletableFuture<Void> test = CompletableFuture.runAsync(() -> {
                    String serverIp = server.getPrimaryPublicIp();
                    appendLog("  Testing connection to " + server.getDisplayName() + " (" + serverIp + ")...");

                    // Create SSH credentials for this specific server using its public IP
                    Credentials.SshCredentials serverCreds = createServerSshCredentials(sshCreds, serverIp);

                    try {
                        var testResult = sshConnectionService.testConnection(serverCreds);
                        if (testResult.connected) {
                            connectionResults.put(server, true);
                            appendLog("    ✓ Connected successfully");
                        } else {
                            connectionResults.put(server, false);
                            connectionErrors.put(server, testResult.error);
                            appendLog("    ✗ Connection failed: " + testResult.error);
                        }
                    } catch (Exception e) {
                        connectionResults.put(server, false);
                        connectionErrors.put(server, e.getMessage());
                        appendLog("    ✗ Connection error: " + e.getMessage());
                    }
                });
                connectionTests.add(test);
            }

            // Wait for all connection tests to complete
            try {
                CompletableFuture.allOf(connectionTests.toArray(new CompletableFuture[0])).join();
            } catch (Exception e) {
                appendLog("Error during connection tests: " + e.getMessage());
            }

            // Filter servers with successful connections
            List<Server> connectableServers = selectedServers.stream()
                    .filter(s -> connectionResults.getOrDefault(s, false))
                    .toList();

            appendLog("");
            appendLog("Connection test results: " + connectableServers.size() + "/" + totalServers + " servers reachable");

            if (connectableServers.isEmpty()) {
                appendLog("");
                appendLog("ERROR: No servers are reachable. Please check SSH credentials and network connectivity.");
                executionPanel.failPhase(0);
                executionPanel.stopTimer();
                Platform.runLater(() -> applyButton.setDisable(false));
                return;
            }

            // Phase 2: Generate ONE shared DKIM key
            appendLog("");
            appendLog("=== Phase 2: Generating Shared DKIM Key ===");
            appendLog("Generating ONE shared DKIM key for all " + connectableServers.size() + " servers...");

            executionPanel.completePhase(0); // SSH Test done
            executionPanel.startPhase("Generate Key");

            // Generate a single shared DKIM key
            DkimService.DkimKeyInfo sharedKey;
            try {
                sharedKey = dkimService.generateDkimKey(domain, dkimConfig.selector, dkimConfig.keySize);
                appendLog("✓ Shared DKIM key generated successfully");
                appendLog("  Domain: " + sharedKey.domain);
                appendLog("  Selector: " + sharedKey.selector);
                appendLog("  Key Size: " + dkimConfig.keySize + " bits");
                allKeys.add(sharedKey);
                result.totalKeysGenerated = 1;

                // Store DNS record
                dnsRecords.append("# SHARED DKIM KEY FOR ALL SERVERS\n");
                dnsRecords.append("# Domain: ").append(domain).append("\n");
                dnsRecords.append("# Selector: ").append(sharedKey.selector).append("\n");
                dnsRecords.append("# Servers: ").append(connectableServers.size()).append("\n\n");
                dnsRecords.append(sharedKey.dnsRecord).append("\n");

                Platform.runLater(() -> dnsRecordsArea.setText(dnsRecords.toString()));

            } catch (Exception e) {
                appendLog("✗ Failed to generate DKIM key: " + e.getMessage());
                executionPanel.failPhase(1);
                executionPanel.stopTimer();
                Platform.runLater(() -> applyButton.setDisable(false));
                return;
            }

            // Phase 3: Deploy shared key to all servers in parallel
            appendLog("");
            appendLog("=== Phase 3: Deploying Shared Key to All Servers (Parallel) ===");
            appendLog("Deploying the same DKIM key to " + connectableServers.size() + " server(s)...");
            appendLog("");

            executionPanel.completePhase(1); // Key generation done
            executionPanel.startPhase("Deploy");

            // Create a CompletableFuture for each server
            List<CompletableFuture<Void>> serverFutures = new ArrayList<>();
            final DkimService.DkimKeyInfo finalSharedKey = sharedKey;

            for (Server server : connectableServers) {
                CompletableFuture<Void> serverFuture = CompletableFuture.runAsync(() -> {
                    String serverIp = server.getPrimaryPublicIp();
                    String serverName = server.getDisplayName();

                    appendLog("[" + serverName + "] Deploying shared DKIM key...");

                    // Create SSH credentials for this specific server using its public IP
                    Credentials.SshCredentials serverCreds = createServerSshCredentials(sshCreds, serverIp);

                    // Deploy the shared DKIM key to this server
                    DkimService.DkimResult dkimResult = dkimService.deploySharedDkimKey(
                            serverCreds, server, finalSharedKey, dkimConfig,
                            new DkimService.DkimProgressCallback() {
                                @Override
                                public void onProgress(String message, boolean success) {
                                    appendLog("[" + serverName + "] " + message);
                                }

                                @Override
                                public void onError(String message, Exception e) {
                                    appendLog("[" + serverName + "] ERROR: " + message);
                                    if (e != null) {
                                        appendLog("[" + serverName + "]   Details: " + e.getMessage());
                                    }
                                }

                                @Override
                                public void onComplete(DkimService.DkimResult r) {
                                    appendLog("[" + serverName + "] Result: " + (r.success ? "SUCCESS" : "FAILED") +
                                            " - VMTAs configured: " + r.vmtasConfigured);
                                }
                            });

                    result.serverResults.add(dkimResult);

                    // Update counters atomically
                    synchronized (result) {
                        result.totalVmtasConfigured += dkimResult.vmtasConfigured;
                    }

                    if (dkimResult.success) {
                        successCount.incrementAndGet();
                    } else {
                        failedCount.incrementAndGet();
                    }

                    int completed = completedCount.incrementAndGet();

                    // Update stats
                    Platform.runLater(() -> {
                        executionPanel.setSuccess(successCount.get());
                        executionPanel.setFailed(failedCount.get());
                        executionPanel.setPending(connectableServers.size() - completed);
                    });
                });

                serverFutures.add(serverFuture);
            }

            // Wait for all server deployments to complete
            try {
                CompletableFuture.allOf(serverFutures.toArray(new CompletableFuture[0])).join();
            } catch (Exception e) {
                appendLog("Error during parallel deployment: " + e.getMessage());
            }

            // Phase 4: Add ONE DNS record if requested
            if (addToDns && !allKeys.isEmpty()) {
                appendLog("");
                appendLog("=== Phase 4: Adding Shared DKIM DNS Record ===");
                appendLog("Adding ONE DNS TXT record for all servers...");

                executionPanel.completePhase(2); // Deploy done
                executionPanel.startPhase("DNS Records");

                DnsProvider dnsProvider = createDnsProvider();
                if (dnsProvider != null) {
                    DkimService.DnsAdditionResult dnsResult = dkimService.addDkimDnsRecords(
                            dnsProvider, allKeys,
                            new DkimService.DkimProgressCallback() {
                                @Override
                                public void onProgress(String message, boolean success) {
                                    appendLog(message);
                                }

                                @Override
                                public void onError(String message, Exception e) {
                                    appendLog("DNS ERROR: " + message);
                                }

                                @Override
                                public void onComplete(DkimService.DkimResult r) {
                                    // Not used for DNS addition
                                }
                            });

                    result.dnsRecordsAdded = dnsResult.successCount;
                    if (dnsResult.isSuccess()) {
                        appendLog("✓ DKIM DNS record added successfully!");
                        appendLog("  Record: " + sharedKey.selector + "._domainkey." + domain);
                    } else {
                        appendLog("✗ Failed to add DNS record. Please add it manually using the value above.");
                    }
                } else {
                    appendLog("Could not create DNS provider. Please add the record manually.");
                }
            }

            // Final summary
            appendLog("");
            appendLog("╔══════════════════════════════════════════════════════════════╗");
            appendLog("║              BULK CONFIGURATION COMPLETE                      ║");
            appendLog("╠══════════════════════════════════════════════════════════════╣");
            appendLog("║  Total Servers Selected:    " + String.format("%-32d", totalServers) + "║");
            appendLog("║  Servers Reachable:         " + String.format("%-32d", connectableServers.size()) + "║");
            appendLog("║  Servers Configured:        " + String.format("%-32d", successCount.get()) + "║");
            appendLog("║  Servers Failed:            " + String.format("%-32d", failedCount.get()) + "║");
            appendLog("║  Total Keys Generated:      " + String.format("%-32d", result.totalKeysGenerated) + "║");
            appendLog("║  Total VMTAs Configured:    " + String.format("%-32d", result.totalVmtasConfigured) + "║");
            if (addToDns) {
                appendLog("║  DNS Records Added:         " + String.format("%-32d", result.dnsRecordsAdded) + "║");
            }
            appendLog("╚══════════════════════════════════════════════════════════════╝");
            appendLog("");

            if (!addToDns && result.totalKeysGenerated > 0) {
                appendLog("IMPORTANT: Add the DNS TXT records shown below to your DNS provider");
                appendLog("for DKIM to work properly!");
            }

            // List unreachable servers
            if (connectableServers.size() < totalServers) {
                appendLog("");
                appendLog("UNREACHABLE SERVERS:");
                for (Server server : selectedServers) {
                    if (!connectionResults.getOrDefault(server, false)) {
                        String error = connectionErrors.getOrDefault(server, "Unknown error");
                        appendLog("  - " + server.getDisplayName() + " (" + server.getPrimaryPublicIp() + "): " + error);
                    }
                }
            }

            result.success = result.totalKeysGenerated > 0;
            result.dnsRecords = dnsRecords.toString();

            // Update UI on completion
            executionPanel.completeAllPhases();
            executionPanel.stopTimer();
            executionPanel.logSuccess("Complete! " + successCount.get() + "/" + connectableServers.size() +
                    " servers configured, " + result.totalKeysGenerated + " keys generated");
            Platform.runLater(() -> applyButton.setDisable(false));

        }).exceptionally(ex -> {
            log.error("Bulk DKIM configuration failed", ex);
            executionPanel.logError("FATAL ERROR: " + ex.getMessage());
            executionPanel.stopTimer();
            Platform.runLater(() -> applyButton.setDisable(false));
            return null;
        });

        // Dialog stays open - user can close manually when done viewing results
    }

    private void appendLog(String message) {
        if (message == null || message.trim().isEmpty()) return;
        String msg = message.trim();
        if (msg.contains("✗") || msg.contains("ERROR") || msg.contains("FATAL") || msg.contains("failed")) {
            executionPanel.logError(msg);
        } else if (msg.contains("✓") || msg.contains("SUCCESS") || msg.contains("success")) {
            executionPanel.logSuccess(msg);
        } else if (msg.contains("⚠") || msg.contains("Warning")) {
            executionPanel.logWarning(msg);
        } else if (msg.startsWith("===") || msg.startsWith("---")) {
            executionPanel.logPhase(msg.replace("=", "").replace("-", "").trim());
        } else {
            executionPanel.logInfo(msg);
        }
    }

    private void updatePmtaVersionHint() {
        String version = pmtaVersionCombo.getValue();
        String hint = switch (version) {
            case "5.x (Latest)" -> "Uses: domain-key + dkim-sign yes (simple)";
            case "4.5.x" -> "Uses: domain-key + dkim-sign yes, selector, domain";
            case "4.0.x" -> "Uses: domain-key + dkim-sign yes, selector, domain";
            case "3.x (Legacy)" -> "Uses: dk-sign directive (legacy DomainKeys)";
            default -> "";
        };
        appendLog("PowerMTA Version: " + version + " - " + hint);
    }

    private int getPmtaVersionNumber() {
        String version = pmtaVersionCombo.getValue();
        return switch (version) {
            case "5.x (Latest)" -> 5;
            case "4.5.x" -> 45;
            case "4.0.x" -> 40;
            case "3.x (Legacy)" -> 3;
            default -> 5;
        };
    }

    private void showError(String message) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.setTitle("Validation Error");
        alert.setHeaderText(null);
        alert.setContentText(message);
        alert.showAndWait();
    }

    /**
     * Create SSH credentials for a specific server using its public IP.
     * Copies auth settings from template credentials but uses the server's IP as host.
     */
    private Credentials.SshCredentials createServerSshCredentials(Credentials.SshCredentials template, String serverIp) {
        Credentials.SshCredentials serverCreds = new Credentials.SshCredentials();
        serverCreds.setHost(serverIp);
        serverCreds.setPort(template.getPort());
        serverCreds.setUsername(template.getUsername());
        serverCreds.setAuthType(template.getAuthType());
        serverCreds.setPassword(template.getPassword());
        serverCreds.setPrivateKey(template.getPrivateKey());
        serverCreds.setPassphrase(template.getPassphrase());
        return serverCreds;
    }

    /**
     * Create a DNS provider based on the selected provider and account.
     */
    private DnsProvider createDnsProvider() {
        String provider = dnsProviderCombo.getValue();
        String accountLabel = dnsAccountCombo.getValue();
        String domain = domainField.getText().trim();

        if (provider == null || accountLabel == null || domain.isEmpty()) {
            return null;
        }

        if (vaultService == null) return null;

        Vault vault = vaultService.getCurrentVault();
        if (vault == null || vault.getVisibleCredentials() == null) return null;

        // Find the matching credentials
        for (Credentials cred : vault.getVisibleCredentials()) {
            String label = cred.getLabel();
            if (label == null || !label.equals(accountLabel)) continue;

            try {
                return switch (provider) {
                    case "Cloudflare" -> {
                        if (cred instanceof Credentials.CloudflareCredentials cf) {
                            yield new CloudflareDnsService(cf);
                        }
                        yield null;
                    }
                    case "DeSec" -> {
                        if (cred instanceof Credentials.DesecCredentials desec) {
                            yield new DesecDnsService(desec);
                        }
                        yield null;
                    }
                    case "GoDaddy" -> {
                        if (cred instanceof Credentials.GodaddyCredentials gd) {
                            yield new GodaddyDnsService(gd, domain);
                        }
                        yield null;
                    }
                    case "Namecheap" -> {
                        if (cred instanceof Credentials.NamecheapCredentials nc) {
                            yield new NamecheapDnsService(nc, domain);
                        }
                        yield null;
                    }
                    default -> null;
                };
            } catch (Exception e) {
                log.error("Failed to create DNS provider: {}", e.getMessage());
                return null;
            }
        }

        return null;
    }

    /**
     * Result of DKIM configuration operation.
     */
    public static class DkimConfigResult {
        public boolean success;
        public int totalKeysGenerated;
        public int totalVmtasConfigured;
        public int dnsRecordsAdded;
        public List<DkimService.DkimResult> serverResults;
        public String dnsRecords;
        public List<String> errors = new ArrayList<>();

        public boolean isSuccess() {
            return success;
        }
    }
}
