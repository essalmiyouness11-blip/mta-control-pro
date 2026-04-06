package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.model.Credentials;
import com.agency.mtacontrol.model.Server;
import com.agency.mtacontrol.model.Vault;
import com.agency.mtacontrol.security.VaultService;
import com.agency.mtacontrol.service.dkim.DkimService;
import com.agency.mtacontrol.service.ssh.SshCredentialResolver;
import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import com.agency.mtacontrol.service.ThreadPoolManager;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Standalone DKIM status checker dialog.
 * Checks if DKIM is properly configured and passing on selected servers.
 *
 * Checks per server:
 * - Private key file exists
 * - PMTA main config has domain-key + dkim-sign
 * - VMTAs have dkim-sign enabled
 * - DNS DKIM record exists and key matches server
 */
public class DkimCheckerDialog extends BaseDialog<Void> {

    private static final Logger log = LoggerFactory.getLogger(DkimCheckerDialog.class);

    private final VaultService vaultService;
    private final List<Server> servers;
    private final DkimService dkimService;

    // SSH fields
    private ComboBox<String> sshCredentialsCombo;
    private TextField sshPortField;
    private TextField sshUsernameField;
    private PasswordField sshPasswordField;
    private RadioButton passwordAuthRadio;
    private RadioButton keyAuthRadio;
    private TextArea sshPrivateKeyArea;
    private PasswordField sshPassphraseField;

    // DKIM fields
    private TextField domainField;
    private TextField selectorField;

    // Server selection
    private ListView<String> serverListView;

    // Output
    private TextArea outputArea;
    private Button checkButton;
    private volatile boolean stopRequested = false;
    private Button stopBtn;
    private Button copyLogBtn;
    private Label elapsedLabel;
    private javafx.animation.Timeline elapsedTimer;
    private java.time.LocalDateTime startTime;

    public DkimCheckerDialog(VaultService vaultService, List<Server> servers) {
        super("DKIM Status Checker", FontAwesomeSolid.SHIELD_ALT, DialogType.INFO);

        this.vaultService = vaultService;
        this.servers = servers != null ? servers : new ArrayList<>();
        this.dkimService = new DkimService();

        setHeaderDescription("Check DKIM configuration status on " + this.servers.size() + " server(s)");

        buildContent();

        // Footer buttons
        checkButton = new Button("Run Check");
        stylePrimaryButton(checkButton);
        checkButton.setOnAction(e -> runCheck());

        stopBtn = new Button("Stop");
        stopBtn.setStyle("-fx-background-color: " + AppTheme.DANGER + "; -fx-text-fill: white; -fx-background-radius: 8; -fx-padding: 6 16; -fx-cursor: hand;");
        stopBtn.setVisible(false);
        stopBtn.setManaged(false);
        stopBtn.setOnAction(e -> { stopRequested = true; stopBtn.setDisable(true); stopBtn.setText("Stopping..."); });

        copyLogBtn = new Button("Copy Log");
        copyLogBtn.setStyle("-fx-background-color: " + AppTheme.bgSecondary() + "; -fx-text-fill: " + AppTheme.textSecondary() +
            "; -fx-background-radius: 8; -fx-padding: 6 16; -fx-cursor: hand;");
        copyLogBtn.setOnAction(e -> {
            javafx.scene.input.Clipboard clipboard = javafx.scene.input.Clipboard.getSystemClipboard();
            javafx.scene.input.ClipboardContent cc = new javafx.scene.input.ClipboardContent();
            cc.putString(outputArea.getText());
            clipboard.setContent(cc);
            ToastNotification.info("Log copied to clipboard");
        });

        Button closeButton = new Button("Close");
        styleSecondaryButton(closeButton);
        closeButton.setOnAction(e -> close());

        setFooterButtons(closeButton, copyLogBtn, stopBtn, checkButton);

        // Responsive sizing
        setResponsiveSize(0.55, 0.80, 700, 950, 550, 800);

        // Wrap content in scroll pane since it can overflow
        wrapContentInScrollPane();

        loadSshCredentials();
    }

    private void buildContent() {
        // --- DKIM Configuration Card ---
        domainField = createStyledTextField("e.g., example.com");
        selectorField = createStyledTextField("e.g., mail");
        selectorField.setText("mail");

        VBox dkimCard = createCard("DKIM Configuration",
                createFormRow("Domain:", domainField),
                createFormRow("Selector:", selectorField)
        );

        // --- SSH Configuration Card ---
        sshCredentialsCombo = createStyledComboBox();
        sshCredentialsCombo.setOnAction(e -> onSshCredentialSelected());

        sshUsernameField = createStyledTextField("Username");
        sshPortField = createStyledTextField("22");
        sshPortField.setText("22");

        // Auth toggle
        ToggleGroup authGroup = new ToggleGroup();
        passwordAuthRadio = new RadioButton("Password");
        passwordAuthRadio.setToggleGroup(authGroup);
        passwordAuthRadio.setSelected(true);
        passwordAuthRadio.setStyle("-fx-font-size: " + AppTheme.FONT_MD + "px; -fx-text-fill: " + AppTheme.textPrimary() + ";");

        keyAuthRadio = new RadioButton("Key");
        keyAuthRadio.setToggleGroup(authGroup);
        keyAuthRadio.setStyle("-fx-font-size: " + AppTheme.FONT_MD + "px; -fx-text-fill: " + AppTheme.textPrimary() + ";");

        HBox authToggleRow = new HBox(AppTheme.SPACING_LG);
        authToggleRow.setAlignment(Pos.CENTER_LEFT);
        authToggleRow.getChildren().addAll(passwordAuthRadio, keyAuthRadio);

        sshPasswordField = new PasswordField();
        sshPasswordField.setPromptText("Password");
        sshPasswordField.setStyle("-fx-font-size: " + AppTheme.FONT_MD + "px; -fx-padding: 8 12; " +
                "-fx-background-color: " + AppTheme.surface() + "; -fx-border-color: " + AppTheme.border() + "; " +
                "-fx-border-radius: " + AppTheme.RADIUS_MD + "; -fx-background-radius: " + AppTheme.RADIUS_MD + ";");
        sshPasswordField.setPrefHeight(AppTheme.HEIGHT_INPUT);

        sshPrivateKeyArea = createStyledTextArea("Paste SSH private key", 3);
        sshPrivateKeyArea.setVisible(false);
        sshPrivateKeyArea.setManaged(false);

        sshPassphraseField = new PasswordField();
        sshPassphraseField.setPromptText("Key passphrase (optional)");
        sshPassphraseField.setStyle("-fx-font-size: " + AppTheme.FONT_MD + "px; -fx-padding: 8 12; " +
                "-fx-background-color: " + AppTheme.surface() + "; -fx-border-color: " + AppTheme.border() + "; " +
                "-fx-border-radius: " + AppTheme.RADIUS_MD + "; -fx-background-radius: " + AppTheme.RADIUS_MD + ";");
        sshPassphraseField.setPrefHeight(AppTheme.HEIGHT_INPUT);
        sshPassphraseField.setVisible(false);
        sshPassphraseField.setManaged(false);

        // Auth toggle listeners
        passwordAuthRadio.setOnAction(e -> {
            sshPasswordField.setVisible(true);
            sshPasswordField.setManaged(true);
            sshPrivateKeyArea.setVisible(false);
            sshPrivateKeyArea.setManaged(false);
            sshPassphraseField.setVisible(false);
            sshPassphraseField.setManaged(false);
        });
        keyAuthRadio.setOnAction(e -> {
            sshPasswordField.setVisible(false);
            sshPasswordField.setManaged(false);
            sshPrivateKeyArea.setVisible(true);
            sshPrivateKeyArea.setManaged(true);
            sshPassphraseField.setVisible(true);
            sshPassphraseField.setManaged(true);
        });

        VBox sshCard = createCard("SSH Configuration",
                createFormRow("Credentials:", sshCredentialsCombo),
                createFormRow("Username:", sshUsernameField),
                createFormRow("Port:", sshPortField),
                createFormRow("Auth Type:", authToggleRow),
                createFormRow("Password:", sshPasswordField),
                createFormRow("Private Key:", sshPrivateKeyArea),
                createFormRow("Passphrase:", sshPassphraseField)
        );

        // --- Server Selection Card ---
        serverListView = new ListView<>();
        serverListView.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        serverListView.setPrefHeight(120);
        serverListView.setMaxHeight(150);

        for (Server server : servers) {
            String label = server.getDisplayName() + " (" + server.getPrimaryPublicIp() + ")";
            serverListView.getItems().add(label);
        }
        serverListView.getSelectionModel().selectAll();

        Button selectAllBtn = new Button("Select All");
        styleSecondaryButton(selectAllBtn);
        selectAllBtn.setOnAction(e -> serverListView.getSelectionModel().selectAll());

        HBox serverActions = new HBox(AppTheme.SPACING_SM);
        serverActions.setAlignment(Pos.CENTER_LEFT);
        serverActions.getChildren().add(selectAllBtn);

        VBox serverCard = createCard("Server Selection (" + servers.size() + ")",
                serverActions,
                serverListView
        );

        // --- Output Card (terminal-style) ---
        outputArea = new TextArea();
        outputArea.setEditable(false);
        outputArea.setWrapText(true);
        outputArea.setPrefRowCount(12);
        outputArea.setStyle(
                "-fx-font-family: 'Monospace'; " +
                "-fx-font-size: " + AppTheme.FONT_SM + "px; " +
                "-fx-control-inner-background: " + AppTheme.BG_DARK + "; " +
                "-fx-text-fill: " + AppTheme.DARK_TEXT + ";");
        VBox.setVgrow(outputArea, Priority.ALWAYS);

        elapsedLabel = new Label();
        elapsedLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.textTertiary() + ";");
        elapsedLabel.setVisible(false);

        VBox outputCard = createCard("Check Results", outputArea, elapsedLabel);
        VBox.setVgrow(outputCard, Priority.ALWAYS);

        addContent(dkimCard, sshCard, serverCard, outputCard);
    }

    private void runCheck() {
        String domain = domainField.getText().trim();
        if (domain.isEmpty()) {
            appendOutput("ERROR: Please enter a signing domain.\n");
            return;
        }

        Credentials.SshCredentials sshCreds = buildSshCredentials();
        if (sshCreds == null) {
            appendOutput("ERROR: Please fill in SSH credentials.\n");
            return;
        }

        List<Integer> selectedIndices = new ArrayList<>(serverListView.getSelectionModel().getSelectedIndices());
        if (selectedIndices.isEmpty()) {
            appendOutput("ERROR: Please select at least one server.\n");
            return;
        }

        String selector = selectorField.getText().trim();
        if (selector.isEmpty()) selector = "mail";
        final String finalSelector = selector;

        List<Server> selectedServers = new ArrayList<>();
        for (int idx : selectedIndices) {
            selectedServers.add(servers.get(idx));
        }

        stopRequested = false;
        checkButton.setDisable(true);
        stopBtn.setVisible(true);
        stopBtn.setManaged(true);
        stopBtn.setDisable(false);
        stopBtn.setText("Stop");
        outputArea.clear();

        // Start elapsed timer
        startTime = java.time.LocalDateTime.now();
        elapsedLabel.setVisible(true);
        elapsedTimer = new javafx.animation.Timeline(
            new javafx.animation.KeyFrame(javafx.util.Duration.seconds(1), ev -> {
                long secs = java.time.Duration.between(startTime, java.time.LocalDateTime.now()).getSeconds();
                elapsedLabel.setText("Elapsed: " + secs + "s");
            }));
        elapsedTimer.setCycleCount(javafx.animation.Animation.INDEFINITE);
        elapsedTimer.play();

        appendOutput("╔══════════════════════════════════════════════════════════╗");
        appendOutput("║                  DKIM STATUS CHECK                        ║");
        appendOutput("╚══════════════════════════════════════════════════════════╝");
        appendOutput("Domain: " + domain + "  |  Selector: " + finalSelector);
        appendOutput("Servers: " + selectedServers.size() + " (parallel execution)");
        appendOutput("");

        // Parallel execution
        java.util.concurrent.ExecutorService executor = java.util.concurrent.Executors.newFixedThreadPool(
            Math.min(5, selectedServers.size()), r -> { Thread t = new Thread(r); t.setDaemon(true); return t; });

        AtomicInteger passCount = new AtomicInteger(0);
        AtomicInteger failCount = new AtomicInteger(0);
        AtomicInteger completed = new AtomicInteger(0);

        List<CompletableFuture<Void>> futures = new ArrayList<>();
        for (int i = 0; i < selectedServers.size(); i++) {
            final int idx = i;
            final Server server = selectedServers.get(i);
            futures.add(CompletableFuture.runAsync(() -> {
                if (stopRequested) return;
                String serverIp = server.getPrimaryPublicIp();
                String serverName = server.getDisplayName();

                // Try vault-resolved per-server credentials first, fall back to manual template
                Credentials.SshCredentials serverCreds = null;
                if (vaultService != null && vaultService.getCurrentVault() != null) {
                    try {
                        serverCreds = SshCredentialResolver.resolveCredentials(vaultService.getCurrentVault(), server);
                    } catch (Exception ignored) {}
                }
                if (serverCreds == null) {
                    serverCreds = createServerSshCredentials(sshCreds, serverIp);
                }

                appendOutput("━━━ [" + (idx + 1) + "/" + selectedServers.size() + "] " + serverName + " (" + serverIp + ") ━━━");

                if (stopRequested) return;

                try {
                    DkimService.DkimStatusResult status = dkimService.checkDkimStatus(
                            serverCreds, domain, finalSelector,
                            new DkimService.DkimProgressCallback() {
                                @Override public void onProgress(String message, boolean success) { appendOutput(message); }
                                @Override public void onError(String message, Exception e) { appendOutput("ERROR: " + message); }
                                @Override public void onComplete(DkimService.DkimResult r) { }
                            });

                    if (status.isFullyConfigured()) passCount.incrementAndGet();
                    else failCount.incrementAndGet();
                } catch (Exception e) {
                    appendOutput("  Connection failed: " + com.agency.mtacontrol.service.ErrorSuggestionEngine.friendly(e) + " ✗");
                    failCount.incrementAndGet();
                }
                int done = completed.incrementAndGet();
                appendOutput("[" + done + "/" + selectedServers.size() + " completed]");
                appendOutput("");
            }, executor, ThreadPoolManager.get().ioPool(), ThreadPoolManager.get().ioPool()));
        }

        CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).whenComplete((v, ex) -> {
            executor.shutdown();
            long elapsed = java.time.Duration.between(startTime, java.time.LocalDateTime.now()).getSeconds();
            Platform.runLater(() -> {
                if (elapsedTimer != null) elapsedTimer.stop();
                elapsedLabel.setText("Completed in " + elapsed + "s");

                if (stopRequested) {
                    boolean networkLost = !com.agency.mtacontrol.service.NetworkHealthCheck.isInternetAvailable();
                    String stopMsg = networkLost
                            ? "--- Check stopped: Network connection lost ---"
                            : "--- Check stopped by user ---";
                    appendOutput(stopMsg);
                }

                int pending = selectedServers.size() - completed.get();
                appendOutput("╔══════════════════════════════════════════════════════════╗");
                appendOutput("║                    RESULTS SUMMARY                        ║");
                appendOutput("╠══════════════════════════════════════════════════════════╣");
                appendOutput("║  Servers checked: " + String.format("%-38d", completed.get()) + "║");
                appendOutput("║  PASS:            " + String.format("%-38d", passCount.get()) + "║");
                if (stopRequested && pending > 0) {
                    appendOutput("║  FAIL:            " + String.format("%-38d", failCount.get()) + "║");
                    appendOutput("║  PENDING:         " + String.format("%-38d", pending) + "║");
                } else {
                    appendOutput("║  FAIL:            " + String.format("%-38d", failCount.get()) + "║");
                }
                appendOutput("║  Elapsed:         " + String.format("%-38s", elapsed + "s") + "║");
                appendOutput("╚══════════════════════════════════════════════════════════╝");

                checkButton.setDisable(false);
                stopBtn.setVisible(false);
                stopBtn.setManaged(false);
            });
        });
    }

    private void appendOutput(String text) {
        Platform.runLater(() -> outputArea.appendText(text + "\n"));
    }

    private Credentials.SshCredentials buildSshCredentials() {
        String username = sshUsernameField.getText().trim();
        if (username.isEmpty()) return null;

        if (keyAuthRadio.isSelected()) {
            if (sshPrivateKeyArea.getText().trim().isEmpty()) return null;
        } else {
            if (sshPasswordField.getText().isEmpty()) return null;
        }

        int port = 22;
        try {
            port = Integer.parseInt(sshPortField.getText().trim());
        } catch (NumberFormatException ignored) {}

        Credentials.SshCredentials creds = new Credentials.SshCredentials();
        creds.setHost("");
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

    private void loadSshCredentials() {
        sshCredentialsCombo.getItems().clear();
        sshCredentialsCombo.getItems().add("-- Enter manually --");

        if (vaultService == null) return;

        Vault vault = vaultService.getCurrentVault();
        if (vault == null) return;

        // Auto-populate from SshCredentialResolver
        if (!servers.isEmpty()) {
            Server firstServer = servers.get(0);
            SshCredentialResolver.ResolvedCredentials resolved =
                    SshCredentialResolver.resolve(vault, firstServer);
            if (resolved != null) {
                Credentials.SshCredentials creds = resolved.getCredentials();
                if (creds.getUsername() != null) sshUsernameField.setText(creds.getUsername());
                if (creds.getPort() > 0) sshPortField.setText(String.valueOf(creds.getPort()));

                if ("key".equals(creds.getAuthType())) {
                    keyAuthRadio.setSelected(true);
                    if (keyAuthRadio.getOnAction() != null) keyAuthRadio.getOnAction().handle(null);
                    if (creds.getPrivateKey() != null) sshPrivateKeyArea.setText(creds.getPrivateKey());
                    if (creds.getPassphrase() != null) sshPassphraseField.setText(creds.getPassphrase());
                } else if ("password".equals(creds.getAuthType())) {
                    passwordAuthRadio.setSelected(true);
                    if (passwordAuthRadio.getOnAction() != null) passwordAuthRadio.getOnAction().handle(null);
                    if (creds.getPassword() != null) sshPasswordField.setText(creds.getPassword());
                }

                String sourceLabel = "Auto-resolved (" + resolved.getSource().getDisplayName() + ")";
                sshCredentialsCombo.getItems().add(1, sourceLabel);
                sshCredentialsCombo.setValue(sourceLabel);
            }
        }

        // Add SSH profiles grouped by scope
        var globalProfiles = vault.getGlobalProfiles();
        if (!globalProfiles.isEmpty()) {
            sshCredentialsCombo.getItems().add("--- Global Profiles ---");
            for (var profile : globalProfiles) {
                if (profile.isConfigured()) {
                    sshCredentialsCombo.getItems().add("\u2731 " + profile.getName() + " (" + profile.getUsername() + ")");
                }
            }
        }

        if (!servers.isEmpty() && servers.get(0).getProvider() != null) {
            var providerProfiles = vault.getProviderProfiles(servers.get(0).getProvider());
            if (!providerProfiles.isEmpty()) {
                sshCredentialsCombo.getItems().add("--- " + servers.get(0).getProvider().getDisplayName() + " Profiles ---");
                for (var profile : providerProfiles) {
                    if (profile.isConfigured()) {
                        sshCredentialsCombo.getItems().add("\u2731 " + profile.getName() + " (" + profile.getUsername() + ")");
                    }
                }
            }
        }

        var customProfiles = vault.getCustomProfiles();
        if (!customProfiles.isEmpty()) {
            sshCredentialsCombo.getItems().add("--- Custom Profiles ---");
            for (var profile : customProfiles) {
                if (profile.isConfigured()) {
                    sshCredentialsCombo.getItems().add("\u2731 " + profile.getName() + " (" + profile.getUsername() + ")");
                }
            }
        }

        // Add per-server saved credentials
        if (vault.getVisibleCredentials() != null) {
            boolean headerAdded = false;
            for (Credentials cred : vault.getVisibleCredentials()) {
                if (cred instanceof Credentials.SshCredentials sshCred) {
                    if (!headerAdded) {
                        sshCredentialsCombo.getItems().add("--- Per-Server Credentials ---");
                        headerAdded = true;
                    }
                    String label = cred.getLabel() != null ? cred.getLabel() : sshCred.getHost();
                    sshCredentialsCombo.getItems().add(label);
                }
            }
        }

        if (sshCredentialsCombo.getValue() == null) {
            sshCredentialsCombo.getSelectionModel().selectFirst();
        }
    }

    private void onSshCredentialSelected() {
        String selected = sshCredentialsCombo.getValue();
        if (selected == null || selected.equals("-- Enter manually --") || selected.startsWith("---")) return;

        // Skip auto-resolved entries
        if (selected.startsWith("Auto-resolved")) return;

        if (vaultService == null) return;
        Vault vault = vaultService.getCurrentVault();
        if (vault == null) return;

        // Check if it's a profile selection (marked with ✱)
        if (selected.startsWith("\u2731 ")) {
            String profileDisplay = selected.substring(2);
            for (var profile : vault.getSshProfiles()) {
                String display = profile.getName() + " (" + profile.getUsername() + ")";
                if (display.equals(profileDisplay) && profile.isConfigured()) {
                    sshPortField.setText(String.valueOf(profile.getPort()));
                    sshUsernameField.setText(profile.getUsername());
                    if ("key".equals(profile.getAuthType())) {
                        keyAuthRadio.setSelected(true);
                        if (keyAuthRadio.getOnAction() != null) keyAuthRadio.getOnAction().handle(null);
                        sshPrivateKeyArea.setText(profile.getPrivateKey() != null ? profile.getPrivateKey() : "");
                        sshPassphraseField.setText(profile.getPassphrase() != null ? profile.getPassphrase() : "");
                    } else {
                        passwordAuthRadio.setSelected(true);
                        if (passwordAuthRadio.getOnAction() != null) passwordAuthRadio.getOnAction().handle(null);
                        sshPasswordField.setText(profile.getPassword() != null ? profile.getPassword() : "");
                    }
                    return;
                }
            }
        }

        // Per-server credential lookup
        if (vault.getVisibleCredentials() != null) {
            for (Credentials cred : vault.getVisibleCredentials()) {
                if (cred instanceof Credentials.SshCredentials sshCred &&
                    (cred.getLabel() != null && cred.getLabel().equals(selected))) {
                    sshUsernameField.setText(sshCred.getUsername() != null ? sshCred.getUsername() : "");
                    sshPortField.setText(String.valueOf(sshCred.getPort() > 0 ? sshCred.getPort() : 22));

                    if ("key".equals(sshCred.getAuthType())) {
                        keyAuthRadio.setSelected(true);
                        if (keyAuthRadio.getOnAction() != null) keyAuthRadio.getOnAction().handle(null);
                        sshPrivateKeyArea.setText(sshCred.getPrivateKey() != null ? sshCred.getPrivateKey() : "");
                        sshPassphraseField.setText(sshCred.getPassphrase() != null ? sshCred.getPassphrase() : "");
                    } else {
                        passwordAuthRadio.setSelected(true);
                        if (passwordAuthRadio.getOnAction() != null) passwordAuthRadio.getOnAction().handle(null);
                        sshPasswordField.setText(sshCred.getPassword() != null ? sshCred.getPassword() : "");
                    }
                    break;
                }
            }
        }
    }
}
