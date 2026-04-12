package com.agency.mtacontrol.service.operation.impl;

import com.agency.mtacontrol.model.Credentials;
import com.agency.mtacontrol.service.dns.DnsProvider;
import com.agency.mtacontrol.service.dns.SpfDmarcService;
import com.agency.mtacontrol.service.dns.SpfDmarcService.SpfDmarcConfig;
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
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * First-class {@link Operation} replacement for {@code SpfDmarcDialog}.
 * Accepts N "groups", each with its own provider / domain / subdomain / IPs /
 * options, and runs the Wipe → A Records → SPF TXT → DMARC TXT pipeline per
 * group. Single-mode dialogs pass a list of one {@link GroupRequest}.
 *
 * <p>Artifact pane: renders the generated SPF + DMARC TXT records after each
 * group completes, via {@code state.publishArtifact("spfdmarc.records", …)}.
 */
public class SpfDmarcOperation
        implements Operation<SpfDmarcOperation.Input, SpfDmarcOperation.Result> {

    /** Per-group payload. Mirrors the dialog's {@code SpfGroupData} plus the shared options. */
    public static class GroupRequest {
        public String name;
        public String provider;          // "Cloudflare" | "GoDaddy" | "Namecheap" | "DeSec"
        public Credentials credentials;  // already resolved from vault
        public String domain;
        public String subdomain = "@";   // SPF hostname prefix
        public List<String> ips = List.of();

        public boolean enableSpf = true;
        public boolean enableDmarc = true;
        public boolean addARecords = false;
        public int aRecordLimit = Integer.MAX_VALUE; // 0 or max = all
        public boolean wipeExisting = false;

        // SPF options
        public boolean includeA = false;
        public boolean includeMx = false;
        public String spfPolicy = "-all";

        // DMARC options
        public String dmarcPolicy = "reject";
        public String ruaEmail;
        public String rufEmail;
        public Integer dmarcPct = 100;
        public String subdomainPolicy;
    }

    public static class Input {
        public List<GroupRequest> groups = List.of();
    }

    public static class GroupResult {
        public String name;
        public String domain;
        public String provider;
        public String spfRecord;
        public String dmarcRecord;
        public boolean wipeRan;
        public int aRecordsAdded;
        public boolean spfSuccess;
        public boolean dmarcSuccess;
        public String error;
    }

    public static class Result {
        public List<GroupResult> groups = new ArrayList<>();
        public int successCount;
        public int failedCount;
    }

    public static final String ARTIFACT_RECORDS = "spfdmarc.records";

    private final SpfDmarcService service;
    private final java.util.function.BiFunction<String, Credentials, DnsProvider> providerFactory;

    public SpfDmarcOperation(SpfDmarcService service,
                              java.util.function.BiFunction<String, Credentials, DnsProvider> providerFactory) {
        this.service = service;
        this.providerFactory = providerFactory;
    }

    // ==================== Metadata / phases / targets ====================

    @Override
    public OperationMetadata getMetadata() {
        return OperationMetadata.builder()
                .title("Apply SPF & DMARC")
                .description("Generate and publish SPF/DMARC TXT records (and optionally A records) across DNS providers.")
                .category("dns")
                .icon(FontAwesomeSolid.SHIELD_ALT)
                .danger(OperationMetadata.Danger.CAUTION)
                .actionLabel("Apply Records")
                .planLabel("Preview")
                .build();
    }

    @Override
    public List<Phase> getPhases() {
        // Declared up front; per-group loops advance across them.
        return List.of(
                Phase.of("Wipe",      "Delete existing records (optional)", FontAwesomeSolid.ERASER),
                Phase.of("A Records", "Publish A records (optional)",        FontAwesomeSolid.SERVER),
                Phase.of("SPF TXT",   "Publish SPF TXT",                     FontAwesomeSolid.ENVELOPE),
                Phase.of("DMARC TXT", "Publish DMARC TXT",                   FontAwesomeSolid.SHIELD_ALT));
    }

    @Override
    public List<Target> getTargets(Input input) {
        if (input == null || input.groups == null || input.groups.isEmpty()) return List.of();
        List<Target> out = new ArrayList<>(input.groups.size());
        for (GroupRequest g : input.groups) {
            String subtitle = g.provider + " · " + g.domain + " · " + g.ips.size() + " IP(s)";
            out.add(Target.of(targetIdFor(g), labelFor(g), subtitle, g));
        }
        return out;
    }

    private String targetIdFor(GroupRequest g) {
        return (g.name != null ? g.name : "group") + "::" + g.domain;
    }

    private String labelFor(GroupRequest g) {
        return (g.name != null && !g.name.isBlank() ? g.name : g.domain);
    }

    @Override
    public Plan plan(Input input, JobContext ctx) {
        int ipTotal = input.groups.stream().mapToInt(g -> g.ips != null ? g.ips.size() : 0).sum();
        Plan.Builder b = Plan.builder()
                .summary("Apply SPF/DMARC to " + input.groups.size() + " group(s) · " + ipTotal + " IP(s) total")
                .estimatedTime(Duration.ofSeconds(Math.max(10, input.groups.size() * 8L)));

        for (GroupRequest g : input.groups) {
            b.addItem(labelFor(g) + "  →  " + g.provider + " / " + g.domain
                    + "  (" + g.ips.size() + " IP(s)"
                    + (g.addARecords ? ", A records" : "")
                    + (g.wipeExisting ? ", WIPE" : "")
                    + ")");
            if (g.wipeExisting) {
                b.addWarning(g.name + ": will WIPE existing records on " + g.domain + " before apply");
            }
        }
        return b.build();
    }

    // ==================== Execute ====================

    @Override
    public Result execute(Input input, JobContext ctx) throws Exception {
        ExecutionState s = ctx.getState();
        Result result = new Result();

        StringBuilder artifact = new StringBuilder();

        for (GroupRequest g : input.groups) {
            ctx.checkCancelled();
            Target t = s.findTarget(targetIdFor(g));
            if (t != null) t.markRunning("Starting…");
            s.logInfo("───── " + labelFor(g) + " (" + g.provider + " · " + g.domain + ") ─────");

            GroupResult gr = runGroup(s, ctx, g, t, artifact);
            result.groups.add(gr);
            if (gr.error == null && (gr.spfSuccess || !g.enableSpf) && (gr.dmarcSuccess || !g.enableDmarc)) {
                result.successCount++;
                if (t != null) t.markSuccess(summarize(gr));
            } else {
                result.failedCount++;
                if (t != null) t.markFailed(gr.error != null ? gr.error : "Partial failure");
            }

            // Publish accumulating artifact after each group so the pane
            // reveals the records live.
            s.publishArtifact(ARTIFACT_RECORDS, artifact.toString());
            s.pushProgress(result.groups.size(), input.groups.size());
        }

        s.logSuccess("SPF/DMARC complete: " + result.successCount + " / " + input.groups.size()
                + (result.failedCount > 0 ? " (" + result.failedCount + " failed)" : ""));
        return result;
    }

    private GroupResult runGroup(ExecutionState s, JobContext ctx, GroupRequest g,
                                   Target t, StringBuilder artifact) {
        GroupResult gr = new GroupResult();
        gr.name = g.name;
        gr.domain = g.domain;
        gr.provider = g.provider;

        SpfDmarcConfig cfg = buildConfig(g);

        try {
            // ---------- Phase: Wipe (optional) ----------
            if (g.wipeExisting) {
                s.setCurrentPhase(0);
                if (t != null) t.markRunning("Wiping existing records…");
                s.logInfo("[" + g.name + "] Wiping existing records on " + g.domain + "…");
                try {
                    SpfDmarcService.WipeResult wipe = null;
                    if ("Cloudflare".equals(g.provider) && g.credentials instanceof Credentials.CloudflareCredentials cf) {
                        wipe = service.wipeExistingRecordsCloudflare(cf);
                    } else if ("DeSec".equals(g.provider) && g.credentials instanceof Credentials.DesecCredentials ds) {
                        wipe = service.wipeExistingRecordsDesec(ds, g.domain);
                    } else {
                        DnsProvider dp = providerFactory.apply(g.provider, g.credentials);
                        if (dp != null) dp.deleteAllRecordsOnDomain();
                    }
                    gr.wipeRan = true;
                    if (wipe != null) {
                        s.logSuccess("[" + g.name + "] Wiped " + wipe.aRecordsDeleted + " A + "
                                + wipe.txtRecordsDeleted + " TXT records");
                    } else {
                        s.logSuccess("[" + g.name + "] Wipe OK");
                    }
                } catch (Exception wipeEx) {
                    s.logWarn("[" + g.name + "] Wipe failed: " + wipeEx.getMessage());
                    // Non-fatal — continue with apply
                }
            }
            ctx.checkCancelled();

            // ---------- Phase: A Records (optional) ----------
            if (g.addARecords && g.ips != null && !g.ips.isEmpty()) {
                s.setCurrentPhase(1);
                if (t != null) t.markRunning("Publishing A records…");
                int limit = g.aRecordLimit > 0 ? Math.min(g.aRecordLimit, g.ips.size()) : g.ips.size();
                List<String> ipsForA = g.ips.subList(0, limit);
                try {
                    DnsProvider dp = providerFactory.apply(g.provider, g.credentials);
                    if (dp == null) throw new RuntimeException("Unsupported provider: " + g.provider);
                    String hostname = (cfg.spfHostname != null && !cfg.spfHostname.isEmpty() && !"@".equals(cfg.spfHostname))
                            ? cfg.spfHostname : "";
                    Map<String, List<String>> bulk = new LinkedHashMap<>();
                    bulk.put(hostname, new ArrayList<>(ipsForA));
                    dp.setARecordsBulk(bulk, 3600);
                    gr.aRecordsAdded = ipsForA.size();
                    s.logSuccess("[" + g.name + "] Added " + gr.aRecordsAdded + " A record(s)");
                } catch (Exception aEx) {
                    s.logError("[" + g.name + "] A records failed: " + aEx.getMessage());
                    gr.error = "A records: " + aEx.getMessage();
                }
            }
            ctx.checkCancelled();

            // ---------- Phase: SPF TXT ----------
            if (g.enableSpf) {
                s.setCurrentPhase(2);
                if (t != null) t.markRunning("Publishing SPF TXT…");
                try {
                    gr.spfRecord = service.generateSpfRecord(g.ips, g.includeA, g.includeMx, g.spfPolicy);
                    s.logInfo("[" + g.name + "] SPF: " + gr.spfRecord);
                    gr.spfSuccess = applySpf(g, cfg);
                    if (gr.spfSuccess) s.logSuccess("[" + g.name + "] SPF published");
                    else s.logError("[" + g.name + "] SPF failed");
                } catch (Exception spfEx) {
                    s.logError("[" + g.name + "] SPF error: " + spfEx.getMessage());
                    gr.error = "SPF: " + spfEx.getMessage();
                }
            }
            ctx.checkCancelled();

            // ---------- Phase: DMARC TXT ----------
            if (g.enableDmarc) {
                s.setCurrentPhase(3);
                if (t != null) t.markRunning("Publishing DMARC TXT…");
                try {
                    gr.dmarcRecord = service.generateDmarcRecord(cfg.dmarcPolicy, cfg.ruaEmail,
                            cfg.rufEmail, cfg.dmarcPct, cfg.subdomainPolicy);
                    s.logInfo("[" + g.name + "] DMARC: " + gr.dmarcRecord);
                    gr.dmarcSuccess = applyDmarc(g, cfg);
                    if (gr.dmarcSuccess) s.logSuccess("[" + g.name + "] DMARC published");
                    else s.logError("[" + g.name + "] DMARC failed");
                } catch (Exception dmEx) {
                    s.logError("[" + g.name + "] DMARC error: " + dmEx.getMessage());
                    if (gr.error == null) gr.error = "DMARC: " + dmEx.getMessage();
                }
            }

            // Accumulate artifact lines for the preview pane.
            appendGroupArtifact(artifact, g, gr);

        } catch (Exception e) {
            gr.error = e.getMessage();
            s.logError("[" + g.name + "] Fatal: " + e.getMessage());
        }
        return gr;
    }

    private SpfDmarcConfig buildConfig(GroupRequest g) {
        SpfDmarcConfig c = new SpfDmarcConfig();
        c.spfHostname = g.subdomain == null || g.subdomain.isBlank() ? "@" : g.subdomain;
        c.includeA = g.includeA;
        c.includeMx = g.includeMx;
        c.spfPolicy = g.spfPolicy;
        c.dmarcPolicy = g.dmarcPolicy;
        c.ruaEmail = g.ruaEmail;
        c.rufEmail = g.rufEmail;
        c.dmarcPct = g.dmarcPct;
        c.subdomainPolicy = g.subdomainPolicy;
        c.wipeExistingRecords = g.wipeExisting;
        return c;
    }

    private boolean applySpf(GroupRequest g, SpfDmarcConfig cfg) throws Exception {
        return switch (g.provider) {
            case "Cloudflare" -> service.setSpfRecordCloudflare(
                    (Credentials.CloudflareCredentials) g.credentials, g.domain, g.ips,
                    cfg.includeA, cfg.includeMx, cfg.spfPolicy, cfg.spfHostname);
            case "GoDaddy" -> service.setSpfRecordGodaddy(
                    (Credentials.GodaddyCredentials) g.credentials, g.domain, g.ips,
                    cfg.includeA, cfg.includeMx, cfg.spfPolicy, cfg.spfHostname);
            case "Namecheap" -> service.setSpfRecordNamecheap(
                    (Credentials.NamecheapCredentials) g.credentials, g.domain, g.ips,
                    cfg.includeA, cfg.includeMx, cfg.spfPolicy, cfg.spfHostname);
            case "DeSec" -> service.setSpfRecordDesec(
                    (Credentials.DesecCredentials) g.credentials, g.domain, g.ips,
                    cfg.includeA, cfg.includeMx, cfg.spfPolicy, cfg.spfHostname);
            default -> throw new IllegalArgumentException("Unsupported provider: " + g.provider);
        };
    }

    private boolean applyDmarc(GroupRequest g, SpfDmarcConfig cfg) throws Exception {
        // Cloudflare/GoDaddy/Namecheap's setDmarcRecord*() helpers accept only
        // (policy, rua) and drop the rua/ruf/pct/subdomainPolicy options, so
        // we bypass them and push the fully-composed value through each
        // provider's generic setTxtRecord*() under the "_dmarc" hostname.
        // DeSec has a full-options DMARC setter so we use it directly.
        String dmarcValue = service.generateDmarcRecord(
                cfg.dmarcPolicy, cfg.ruaEmail, cfg.rufEmail, cfg.dmarcPct, cfg.subdomainPolicy);
        return switch (g.provider) {
            case "Cloudflare" -> service.setTxtRecordCloudflare(
                    (Credentials.CloudflareCredentials) g.credentials, "_dmarc", dmarcValue);
            case "GoDaddy" -> service.setTxtRecordGodaddy(
                    (Credentials.GodaddyCredentials) g.credentials, g.domain, "_dmarc", dmarcValue);
            case "Namecheap" -> service.setTxtRecordNamecheap(
                    (Credentials.NamecheapCredentials) g.credentials, g.domain, "_dmarc", dmarcValue);
            case "DeSec" -> service.setDmarcRecordDesec(
                    (Credentials.DesecCredentials) g.credentials, g.domain,
                    cfg.dmarcPolicy, cfg.ruaEmail, cfg.rufEmail, cfg.dmarcPct, cfg.subdomainPolicy);
            default -> throw new IllegalArgumentException("Unsupported provider: " + g.provider);
        };
    }

    private void appendGroupArtifact(StringBuilder artifact, GroupRequest g, GroupResult gr) {
        artifact.append("; ").append(labelFor(g)).append(" · ").append(g.provider)
                .append(" · ").append(g.domain).append('\n');
        if (gr.spfRecord != null) {
            String host = g.subdomain == null || g.subdomain.isBlank() ? "@" : g.subdomain;
            artifact.append(host).append(" IN TXT \"").append(gr.spfRecord).append("\"\n");
        }
        if (gr.dmarcRecord != null) {
            artifact.append("_dmarc IN TXT \"").append(gr.dmarcRecord).append("\"\n");
        }
        artifact.append('\n');
    }

    private String summarize(GroupResult gr) {
        StringBuilder sb = new StringBuilder();
        if (gr.spfSuccess) sb.append("SPF ✓");
        if (gr.dmarcSuccess) { if (sb.length() > 0) sb.append("  "); sb.append("DMARC ✓"); }
        if (gr.aRecordsAdded > 0) { if (sb.length() > 0) sb.append("  "); sb.append("A×").append(gr.aRecordsAdded); }
        if (sb.length() == 0) sb.append("done");
        return sb.toString();
    }

    // ==================== Slot panes ====================

    @Override
    public Node buildInputPane(Input initialInput, java.util.function.Consumer<Input> onInputChanged) {
        if (initialInput == null || initialInput.groups == null || initialInput.groups.isEmpty()) return null;
        VBox card = new VBox(4);
        Label title = new Label("SPF/DMARC plan");
        title.setStyle("-fx-font-weight: 700; -fx-text-fill: " + AppTheme.textPrimary() + ";");
        int ips = initialInput.groups.stream().mapToInt(g -> g.ips != null ? g.ips.size() : 0).sum();
        Label summary = new Label(initialInput.groups.size() + " group(s) · " + ips + " IP(s) total");
        summary.getStyleClass().add("label-helper");
        card.getChildren().addAll(title, summary);
        return card;
    }

    @Override
    public Node buildArtifactPane(ExecutionState state) {
        VBox pane = new VBox(6);
        pane.setVisible(false);
        pane.setManaged(false);

        HBox header = new HBox(8);
        header.setAlignment(Pos.CENTER_LEFT);
        FontIcon icon = new FontIcon(FontAwesomeSolid.FILE_CODE);
        icon.setIconSize(14);
        Label title = new Label("Applied SPF / DMARC TXT records");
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
        area.setPrefRowCount(6);
        area.getStyleClass().addAll("mono", "styled-textarea");

        copyBtn.setOnAction(e -> {
            ClipboardContent cc = new ClipboardContent();
            cc.putString(area.getText());
            Clipboard.getSystemClipboard().setContent(cc);
        });

        pane.getChildren().addAll(header, area);

        state.getArtifacts().addListener((MapChangeListener<String, Object>) change -> {
            if (!ARTIFACT_RECORDS.equals(change.getKey())) return;
            Platform.runLater(() -> {
                if (change.wasAdded()) {
                    Object v = change.getValueAdded();
                    area.setText(v != null ? v.toString() : "");
                    pane.setVisible(true);
                    pane.setManaged(true);
                }
            });
        });

        return pane;
    }

    @Override
    public Node buildResultPane(Result result) {
        if (result == null) return null;
        VBox card = new VBox(4);
        Label header = new Label("SPF/DMARC complete");
        header.setStyle("-fx-font-weight: 700; -fx-font-size: 13px; -fx-text-fill: #166534;");
        Label counts = new Label("Applied: " + result.successCount
                + (result.failedCount > 0 ? "   Failed: " + result.failedCount : ""));
        counts.getStyleClass().add("label-helper");
        card.getChildren().addAll(header, counts);
        return card;
    }

    @Override
    public String renderSummary(Result result) {
        if (result == null) return "SPF/DMARC applied";
        return "Applied " + result.successCount + " / " + (result.successCount + result.failedCount) + " group(s)";
    }
}
