package com.agency.mtacontrol.service.operation.impl;

import com.agency.mtacontrol.model.Credentials;
import com.agency.mtacontrol.model.Server;
import com.agency.mtacontrol.service.dkim.DkimService;
import com.agency.mtacontrol.service.dkim.DkimService.DkimConfig;
import com.agency.mtacontrol.service.dkim.DkimService.DkimKeyInfo;
import com.agency.mtacontrol.service.dkim.DkimService.DkimResult;
import com.agency.mtacontrol.service.dkim.DkimService.DnsAdditionResult;
import com.agency.mtacontrol.service.dns.DnsProvider;
import com.agency.mtacontrol.service.job.JobContext;
import com.agency.mtacontrol.service.operation.ExecutionState;
import com.agency.mtacontrol.service.operation.Operation;
import com.agency.mtacontrol.service.operation.OperationMetadata;
import com.agency.mtacontrol.service.operation.Phase;
import com.agency.mtacontrol.service.operation.Plan;
import com.agency.mtacontrol.service.operation.Target;
import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.application.Platform;
import javafx.collections.MapChangeListener;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * First-class {@link Operation} replacement for the monolithic
 * {@code DkimConfigDialog}. Demonstrates the Phase-1 slot mechanism:
 *
 * <ul>
 *   <li><b>Input pane</b> — summary card showing the target servers and DKIM
 *       config. (Full editable form lift is a follow-up; the existing dialog
 *       collects input before launching the runner.)</li>
 *   <li><b>Artifact pane</b> — DNS TXT records output that reveals itself
 *       after Phase 2 via {@code state.publishArtifact("dkim.dnsRecords",...)}.
 *       Includes a copy-to-clipboard affordance.</li>
 *   <li><b>Result pane</b> — completion card with per-server success counts.</li>
 * </ul>
 *
 * <h2>Phases</h2>
 * <ol>
 *   <li>Test SSH connections in parallel (per-server target transitions)</li>
 *   <li>Generate shared DKIM key (one-shot) + publish DNS records artifact</li>
 *   <li>Deploy shared key to reachable servers in parallel</li>
 *   <li>Publish DNS records via provider (conditional, skipped if no provider)</li>
 * </ol>
 */
public class DkimConfigOperation
        implements Operation<DkimConfigOperation.Input, DkimConfigOperation.Result> {

    /** Everything the operation needs; produced by the legacy or new config dialog. */
    public static class Input {
        public List<Server> servers = List.of();
        /**
         * Function that resolves credentials per server. The SSH credential
         * system supports per-server override + global/provider/custom profiles,
         * so the operation stays agnostic of resolution policy.
         */
        public java.util.function.Function<Server, Credentials.SshCredentials> credsResolver;
        public DkimConfig config;
        public boolean addToDns = false;
        public DnsProvider dnsProvider;
    }

    /** Structured result: one entry per server plus the shared key + DNS publish outcome. */
    public static class Result {
        public DkimKeyInfo sharedKey;
        public List<DkimResult> perServer = new ArrayList<>();
        public DnsAdditionResult dnsAddition;
        public int successCount;
        public int failedCount;
    }

    // ARTIFACT KEYS — bound by custom panes via MapChangeListener
    public static final String ARTIFACT_DNS_RECORDS = "dkim.dnsRecords";

    private final DkimService dkimService;

    public DkimConfigOperation(DkimService dkimService) {
        this.dkimService = dkimService;
    }

    public DkimConfigOperation() {
        this(new DkimService());
    }

    // ==================== Metadata / phases / targets ====================

    @Override
    public OperationMetadata getMetadata() {
        return OperationMetadata.builder()
                .title("Configure DKIM")
                .description("Generate a shared DKIM key, deploy it to PowerMTA servers and publish DNS records.")
                .category("pmta")
                .icon(FontAwesomeSolid.KEY)
                .danger(OperationMetadata.Danger.CAUTION)
                .actionLabel("Configure DKIM")
                .planLabel("Preview")
                .build();
    }

    @Override
    public List<Phase> getPhases() {
        return List.of(
                Phase.of("SSH Test", "Verify connectivity to target servers", FontAwesomeSolid.NETWORK_WIRED),
                Phase.of("Generate Key", "Generate shared DKIM RSA key pair", FontAwesomeSolid.KEY),
                Phase.of("Deploy", "Deploy key + configure VMTAs per server", FontAwesomeSolid.UPLOAD),
                Phase.of("Publish DNS", "Write DKIM TXT records to DNS provider", FontAwesomeSolid.GLOBE));
    }

    @Override
    public List<Target> getTargets(Input input) {
        if (input == null || input.servers == null || input.servers.isEmpty()) return List.of();
        List<Target> out = new ArrayList<>(input.servers.size());
        for (Server s : input.servers) {
            String ip = s.getPrimaryPublicIp();
            out.add(Target.of(
                    s.getId(),
                    s.getDisplayName(),
                    ip != null ? ip : "—",
                    s));
        }
        return out;
    }

    @Override
    public Plan plan(Input input, JobContext ctx) {
        Plan.Builder b = Plan.builder()
                .summary("Configure DKIM on " + input.servers.size() + " server(s) for "
                        + input.config.domain)
                .estimatedTime(Duration.ofSeconds(Math.max(20, input.servers.size() * 10L)));

        b.addItem("Domain: " + input.config.domain);
        b.addItem("Selector: " + input.config.selector);
        b.addItem("Key size: " + input.config.keySize + " bits");
        b.addItem("PowerMTA version: " + input.config.pmtaVersion);
        b.addItem("Backup existing config: " + (input.config.backupExisting ? "yes" : "no"));
        b.addItem("Restart PowerMTA: " + (input.config.restartPmta ? "yes" : "no"));

        for (Server s : input.servers) {
            b.addItem("→ " + s.getDisplayName() + " (" + s.getPrimaryPublicIp() + ")");
        }

        if (input.addToDns && input.dnsProvider != null) {
            b.addItem("Publish DNS record to " + input.dnsProvider.getProviderName());
        } else {
            b.addWarning("DNS records will be generated but NOT published — copy them manually");
        }
        if (input.config.restartPmta) {
            b.addWarning("PowerMTA will be reloaded on each server after config changes");
        }
        return b.build();
    }

    // ==================== Execute ====================

    @Override
    public Result execute(Input input, JobContext ctx) throws Exception {
        ExecutionState s = ctx.getState();
        Result result = new Result();
        long startedAt = System.currentTimeMillis();

        // ---------- Phase 1: SSH test (parallel) ----------
        s.setCurrentPhase(0);
        s.logInfo("Testing SSH connectivity to " + input.servers.size() + " server(s)…");

        java.util.Map<Server, Credentials.SshCredentials> creds = new ConcurrentHashMap<>();
        List<Server> reachable = testSshInParallel(input, s, ctx, creds);

        if (reachable.isEmpty()) {
            String msg = "No servers reachable — aborting DKIM configuration";
            s.logError(msg);
            throw new RuntimeException(msg);
        }
        s.logSuccess("Reachable: " + reachable.size() + " / " + input.servers.size());
        ctx.awaitResume(); ctx.checkCancelled();

        // ---------- Phase 2: Generate shared DKIM key ----------
        s.setCurrentPhase(1);
        s.logInfo("Generating shared DKIM key (domain=" + input.config.domain
                + ", selector=" + input.config.selector
                + ", bits=" + input.config.keySize + ")");

        DkimKeyInfo sharedKey = dkimService.generateDkimKey(
                input.config.domain, input.config.selector, input.config.keySize);
        result.sharedKey = sharedKey;
        s.logSuccess("Key generated: " + sharedKey.getFullDnsHostname(input.config.domain));

        // Publish DNS record artifact so the custom pane reveals itself
        // mid-execution. This is the keystone of the Phase-1 slot mechanism
        // — domain output surfaced live without coupling the runner to DKIM.
        s.publishArtifact(ARTIFACT_DNS_RECORDS, renderDnsRecords(sharedKey, input.config.domain));
        ctx.awaitResume(); ctx.checkCancelled();

        // ---------- Phase 3: Deploy to reachable servers in parallel ----------
        s.setCurrentPhase(2);
        s.logInfo("Deploying DKIM key to " + reachable.size() + " server(s)…");
        deployInParallel(input, s, ctx, reachable, creds, sharedKey, result);

        // ---------- Phase 4: Publish DNS records (optional) ----------
        if (input.addToDns && input.dnsProvider != null) {
            s.setCurrentPhase(3);
            s.logInfo("Publishing DKIM TXT record to " + input.dnsProvider.getProviderName() + "…");
            try {
                DnsAdditionResult dns = dkimService.addDkimDnsRecords(
                        input.dnsProvider, List.of(sharedKey),
                        bridgeCallback(s, null));
                result.dnsAddition = dns;
                if (dns.isSuccess()) {
                    s.logSuccess("DNS record published: " + dns.message);
                } else if (dns.isPartialSuccess()) {
                    s.logWarn("DNS publish partial: " + dns.message);
                } else {
                    s.logError("DNS publish failed: " + dns.message);
                }
            } catch (Exception e) {
                s.logError("DNS publish error: " + e.getMessage());
                s.addError(e, "DNS publish");
            }
        } else {
            // Mark Phase 4 skipped by advancing past it — the stepper handles
            // the transition. Phase.skip isn't exposed here so we just leave
            // it uncompleted; the runner shows it as "pending" which is
            // truthful for a conditional phase.
            s.logInfo("Skipping DNS publish (no provider configured)");
        }

        s.logSuccess("DKIM configuration complete: " + result.successCount + " / "
                + reachable.size() + " server(s) deployed"
                + (result.failedCount > 0 ? " (" + result.failedCount + " failed)" : ""));
        writeOperationAudit(input, result, startedAt);
        return result;
    }

    /** Record DKIM config in OperationAuditLog with target servers + domain for search. */
    private void writeOperationAudit(Input input, Result result, long startedAt) {
        try {
            java.util.List<String> instances = new java.util.ArrayList<>();
            if (input != null && input.servers != null) {
                for (com.agency.mtacontrol.model.Server sv : input.servers) {
                    if (sv != null && sv.getId() != null) instances.add(sv.getId());
                }
            }
            long duration = System.currentTimeMillis() - startedAt;
            String status = result == null ? "FAILURE"
                    : (result.successCount == 0 && result.failedCount > 0) ? "FAILURE"
                    : (result.failedCount > 0) ? "PARTIAL"
                    : "SUCCESS";
            String summary = result == null ? "no result"
                    : "Deployed DKIM to " + result.successCount + "/" + instances.size() + " server(s)"
                            + (result.failedCount > 0 ? " (" + result.failedCount + " failed)" : "");
            java.util.Map<String, Object> params = new java.util.HashMap<>();
            if (input != null && input.config != null) {
                params.put("domain", input.config.domain);
                params.put("selector", input.config.selector);
                params.put("keySize", input.config.keySize);
            }
            com.agency.mtacontrol.service.OperationAuditLog.getInstance().log(
                    "DKIM Configure",
                    "DKIM " + (input != null && input.config != null ? input.config.domain : "")
                            + " → " + instances.size() + " server(s)",
                    status, duration,
                    instances, null, params, summary, null);
        } catch (Exception ignored) { /* audit must not break op */ }
    }

    // ==================== Phase helpers ====================

    private List<Server> testSshInParallel(Input input, ExecutionState s, JobContext ctx,
                                            java.util.Map<Server, Credentials.SshCredentials> credsOut) {
        com.agency.mtacontrol.service.ssh.SshConnectionService ssh =
                new com.agency.mtacontrol.service.ssh.SshConnectionService();
        java.util.List<java.util.concurrent.CompletableFuture<Boolean>> futures = new ArrayList<>();
        java.util.List<Server> reachable = java.util.Collections.synchronizedList(new ArrayList<>());

        for (Server server : input.servers) {
            Target t = s.findTarget(server.getId());
            if (t != null) t.markRunning("Testing SSH…");

            futures.add(java.util.concurrent.CompletableFuture.supplyAsync(() -> {
                Credentials.SshCredentials c = input.credsResolver != null
                        ? input.credsResolver.apply(server) : null;
                if (c == null) {
                    if (t != null) t.markFailed("No SSH credentials");
                    s.logError(server.getDisplayName() + ": no SSH credentials");
                    return false;
                }
                try {
                    var info = ssh.testConnection(c);
                    if (info.connected) {
                        credsOut.put(server, c);
                        reachable.add(server);
                        if (t != null) t.markRunning("Connected");
                        s.logSuccess(server.getDisplayName() + ": connected");
                        return true;
                    } else {
                        if (t != null) t.markFailed(info.error);
                        s.logError(server.getDisplayName() + ": " + info.error);
                        return false;
                    }
                } catch (Exception e) {
                    if (t != null) t.markFailed(e.getMessage());
                    s.logError(server.getDisplayName() + ": " + e.getMessage());
                    return false;
                }
            }));
        }

        try {
            java.util.concurrent.CompletableFuture.allOf(
                    futures.toArray(new java.util.concurrent.CompletableFuture[0]))
                    .get(60, TimeUnit.SECONDS);
        } catch (Exception e) {
            s.logError("SSH connectivity test exceeded 60s or failed: " + e.getMessage());
        }
        return reachable;
    }

    private void deployInParallel(Input input, ExecutionState s, JobContext ctx,
                                   List<Server> reachable,
                                   java.util.Map<Server, Credentials.SshCredentials> creds,
                                   DkimKeyInfo sharedKey, Result result) {
        ExecutorService pool = Executors.newFixedThreadPool(Math.min(8, Math.max(1, reachable.size())));
        java.util.List<java.util.concurrent.Future<DkimResult>> futures = new ArrayList<>();
        try {
            for (Server server : reachable) {
                futures.add(pool.submit(() -> {
                    Target t = s.findTarget(server.getId());
                    if (t != null) t.markRunning("Deploying…");
                    try {
                        DkimResult r = dkimService.deploySharedDkimKey(
                                creds.get(server), server, sharedKey, input.config,
                                bridgeCallback(s, t));
                        if (r != null && r.success) {
                            if (t != null) t.markSuccess(
                                    r.vmtasConfigured + " VMTA(s) configured");
                        } else {
                            String err = r != null && !r.errors.isEmpty()
                                    ? r.errors.get(0) : "deploy failed";
                            if (t != null) t.markFailed(err);
                        }
                        return r;
                    } catch (Exception e) {
                        if (t != null) t.markFailed(e.getMessage());
                        s.logError(server.getDisplayName() + ": " + e.getMessage());
                        return null;
                    }
                }));
            }
            for (java.util.concurrent.Future<DkimResult> f : futures) {
                try {
                    DkimResult r = f.get();
                    if (r != null) {
                        result.perServer.add(r);
                        if (r.success) result.successCount++;
                        else result.failedCount++;
                    } else {
                        result.failedCount++;
                    }
                } catch (Exception e) {
                    result.failedCount++;
                    s.logError("Deploy task failed: " + e.getMessage());
                }
            }
        } finally {
            pool.shutdown();
            try { pool.awaitTermination(30, TimeUnit.SECONDS); } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /**
     * Bridge {@link DkimService.DkimProgressCallback} into {@link ExecutionState}.
     * Optional per-server {@link Target} argument — when non-null the bridge
     * additionally updates the target's running-message on every progress line.
     */
    private static DkimService.DkimProgressCallback bridgeCallback(ExecutionState state, Target scopedTarget) {
        return new DkimService.DkimProgressCallback() {
            @Override public void onProgress(String message, boolean success) {
                if (success) state.logInfo(message);
                else state.logWarn(message);
                if (scopedTarget != null) scopedTarget.markRunning(message);
            }
            @Override public void onError(String message, Exception e) {
                state.logError(message);
                state.addError(e != null ? e : new RuntimeException(message), message);
            }
            @Override public void onComplete(DkimResult result) {
                // Terminal state is handled by the caller on the future result —
                // we don't double-count here.
            }
        };
    }

    // ==================== Artifact rendering ====================

    /** Pretty-prints a BIND-style DNS zone snippet for the DKIM record. */
    private static String renderDnsRecords(DkimKeyInfo key, String domain) {
        StringBuilder sb = new StringBuilder();
        sb.append("; DKIM TXT record for ").append(domain).append('\n');
        sb.append("; Selector: ").append(key.selector).append('\n');
        sb.append("; Host:     ").append(key.getFullDnsHostname(domain)).append('\n');
        sb.append('\n');
        sb.append(key.getDnsTxtHostname()).append(" IN TXT \"").append(key.dnsTxtValue).append("\"\n");
        return sb.toString();
    }

    // ==================== Slot panes ====================

    @Override
    public Node buildInputPane(Input initialInput, Consumer<Input> onInputChanged) {
        // v1 of the pilot keeps input collection in the legacy dialog and
        // just renders a read-only summary card above the stepper. A full
        // form lift (domain field, selector, key-size chooser, SSH creds
        // picker, DNS provider picker) is a follow-up.
        if (initialInput == null || initialInput.config == null) return null;

        VBox card = new VBox(4);
        card.getStyleClass().add("runner-input-summary");
        Label title = new Label("DKIM configuration");
        title.setStyle("-fx-font-weight: 700; -fx-text-fill: " + AppTheme.textPrimary() + ";");

        Label domain = new Label("Domain: " + initialInput.config.domain
                + "    Selector: " + initialInput.config.selector
                + "    Key size: " + initialInput.config.keySize + " bits"
                + "    PMTA v" + initialInput.config.pmtaVersion);
        domain.getStyleClass().add("label-helper");

        Label servers = new Label(initialInput.servers.size() + " server(s) selected"
                + (initialInput.addToDns && initialInput.dnsProvider != null
                        ? "  ·  DNS provider: " + initialInput.dnsProvider.getProviderName()
                        : "  ·  DNS publish: manual"));
        servers.getStyleClass().add("label-helper");

        card.getChildren().addAll(title, domain, servers);
        return card;
    }

    @Override
    public Node buildArtifactPane(ExecutionState state) {
        // DKIM DNS records artifact: invisible until Phase 2 publishes.
        VBox pane = new VBox(6);
        pane.setPadding(new Insets(0));
        pane.setVisible(false);
        pane.setManaged(false);

        HBox header = new HBox(8);
        header.setAlignment(Pos.CENTER_LEFT);
        FontIcon icon = new FontIcon(FontAwesomeSolid.GLOBE);
        icon.setIconSize(14);
        Label title = new Label("DKIM DNS Record");
        title.setStyle("-fx-font-weight: 700; -fx-font-size: 12px;");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Button copyBtn = new Button("Copy");
        FontIcon copyIcon = new FontIcon(FontAwesomeSolid.COPY);
        copyIcon.setIconSize(11);
        copyBtn.setGraphic(copyIcon);
        copyBtn.getStyleClass().addAll("button", "button-ghost");
        header.getChildren().addAll(icon, title, spacer, copyBtn);

        TextArea area = new TextArea();
        area.setEditable(false);
        area.setWrapText(false);
        area.setPrefRowCount(4);
        area.getStyleClass().addAll("mono", "styled-textarea");

        copyBtn.setOnAction(e -> {
            ClipboardContent content = new ClipboardContent();
            content.putString(area.getText());
            Clipboard.getSystemClipboard().setContent(content);
        });

        pane.getChildren().addAll(header, area);

        // React to artifact publishes. Reveal the pane when the key appears.
        state.getArtifacts().addListener((MapChangeListener<String, Object>) change -> {
            if (!ARTIFACT_DNS_RECORDS.equals(change.getKey())) return;
            Platform.runLater(() -> {
                if (change.wasAdded()) {
                    Object value = change.getValueAdded();
                    area.setText(value != null ? value.toString() : "");
                    pane.setVisible(true);
                    pane.setManaged(true);
                } else if (change.wasRemoved() && !change.wasAdded()) {
                    area.clear();
                    pane.setVisible(false);
                    pane.setManaged(false);
                }
            });
        });

        return pane;
    }

    @Override
    public Node buildResultPane(Result result) {
        if (result == null) return null;
        VBox card = new VBox(6);
        Label header = new Label("DKIM configuration complete");
        header.setStyle("-fx-font-weight: 700; -fx-font-size: 13px; -fx-text-fill: #166534;");
        Label detail = new Label("Deployed: " + result.successCount
                + (result.failedCount > 0 ? "   Failed: " + result.failedCount : "")
                + (result.dnsAddition != null
                        ? "   DNS: " + (result.dnsAddition.isSuccess() ? "published" : "partial/failed")
                        : "   DNS: manual"));
        detail.getStyleClass().add("label-helper");
        card.getChildren().addAll(header, detail);

        if (result.sharedKey != null) {
            Label selector = new Label("Shared selector: " + result.sharedKey.selector
                    + "._domainkey." + result.sharedKey.domain);
            selector.getStyleClass().addAll("label-helper", "mono");
            card.getChildren().add(selector);
        }
        return card;
    }

    @Override
    public String renderSummary(Result result) {
        if (result == null) return "DKIM configured";
        StringBuilder sb = new StringBuilder();
        sb.append("Deployed: ").append(result.successCount);
        if (result.failedCount > 0) sb.append(" (").append(result.failedCount).append(" failed)");
        if (result.dnsAddition != null) {
            sb.append(", DNS: ").append(result.dnsAddition.isSuccess() ? "published" : "check errors");
        }
        return sb.toString();
    }
}
