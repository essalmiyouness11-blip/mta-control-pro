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
        /** How many groups to run at the same time. 1 = sequential (legacy).
         *  3 is a reasonable default for most DNS APIs; Cloudflare / DeSec can
         *  handle more but we keep it conservative to avoid rate limits. */
        public int maxConcurrent = 3;
    }

    public static class GroupResult {
        public String name;
        public String domain;
        public String provider;
        public String spfRecord;
        public String dmarcRecord;
        public boolean wipeRan;
        /** True when Wipe was attempted but threw — distinguishes failed from skipped. */
        public boolean wipeFailed;
        public int aRecordsAdded;
        /** True when A Records was attempted but threw — distinguishes failed from skipped. */
        public boolean aRecordsFailed;
        public boolean spfSuccess;
        /** True when SPF was attempted but threw / returned false. */
        public boolean spfFailed;
        public boolean dmarcSuccess;
        /** True when DMARC was attempted but threw / returned false. */
        public boolean dmarcFailed;
        /** True when this group had nothing enabled (no wipe, no A, no SPF, no DMARC). */
        public boolean skipped;
        public String error;

        /** Per-component fail messages so the row tooltip / log can explain *why*. */
        public String wipeError;
        public String aRecordsError;
        public String spfError;
        public String dmarcError;
    }

    public static class Result {
        public List<GroupResult> groups = new ArrayList<>();
        public int successCount;
        public int failedCount;
        public int skippedCount;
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

    // Per-target attribute keys — the rich target table below binds to these
    // via Bindings.valueAt so each cell updates live as work progresses.
    public static final String ATTR_PROVIDER    = "provider";
    public static final String ATTR_DOMAIN      = "domain";
    public static final String ATTR_HOST        = "host";
    public static final String ATTR_IPS         = "ipsCount";
    public static final String ATTR_A_RECORDS   = "aRecords";
    public static final String ATTR_WIPE        = "wipe";
    public static final String ATTR_SPF_VALUE   = "spfValue";
    public static final String ATTR_DMARC_VALUE = "dmarcValue";
    /** Live phase label — "Waiting", "Wiping", "A records 5/20", "SPF", "DMARC", "Done", "Failed". */
    public static final String ATTR_PHASE       = "phase";

    @Override
    public List<Target> getTargets(Input input) {
        if (input == null || input.groups == null || input.groups.isEmpty()) return List.of();
        List<Target> out = new ArrayList<>(input.groups.size());
        for (GroupRequest g : input.groups) {
            String subtitle = g.provider + " · " + g.domain + " · " + g.ips.size() + " IP(s)";
            Target t = Target.of(targetIdFor(g), labelFor(g), subtitle, g);
            t.putAttribute(ATTR_PROVIDER, g.provider);
            t.putAttribute(ATTR_DOMAIN, g.domain);
            t.putAttribute(ATTR_HOST, g.subdomain == null || g.subdomain.isBlank() ? "@" : g.subdomain);
            t.putAttribute(ATTR_IPS, String.valueOf(g.ips == null ? 0 : g.ips.size()));
            t.putAttribute(ATTR_A_RECORDS, "—");
            t.putAttribute(ATTR_WIPE, g.wipeExisting ? "pending" : "—");
            t.putAttribute(ATTR_SPF_VALUE, g.enableSpf ? "pending" : "—");
            t.putAttribute(ATTR_DMARC_VALUE, g.enableDmarc ? "pending" : "—");
            t.putAttribute(ATTR_PHASE, "Waiting");
            out.add(t);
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

        // Artifact assembly from multiple worker threads — must be synchronized.
        StringBuilder artifact = new StringBuilder();

        int concurrency = Math.max(1, Math.min(input.maxConcurrent, input.groups.size()));
        s.logInfo("Running " + input.groups.size() + " group(s) with up to "
                + concurrency + " in parallel");

        // Thread-safe counters — runGroup/worker threads hit them concurrently.
        java.util.concurrent.atomic.AtomicInteger doneCounter = new java.util.concurrent.atomic.AtomicInteger();
        java.util.List<GroupResult> groupResults = java.util.Collections.synchronizedList(new java.util.ArrayList<>());

        java.util.concurrent.ExecutorService exec = java.util.concurrent.Executors.newFixedThreadPool(
                concurrency,
                r -> {
                    Thread t = new Thread(r, "spf-dmarc-group");
                    t.setDaemon(true);
                    return t;
                });
        java.util.List<java.util.concurrent.CompletableFuture<Void>> futures = new java.util.ArrayList<>();

        try {
            for (GroupRequest g : input.groups) {
                ctx.awaitResume(); ctx.checkCancelled();
                Target t = s.findTarget(targetIdFor(g));

                boolean hasWork = g.wipeExisting
                        || (g.addARecords && g.ips != null && !g.ips.isEmpty())
                        || g.enableSpf
                        || g.enableDmarc;

                // Skip fast-path — done on the caller thread, no worker needed.
                if (!hasWork) {
                    GroupResult skip = new GroupResult();
                    skip.name = g.name; skip.domain = g.domain; skip.provider = g.provider;
                    skip.skipped = true;
                    groupResults.add(skip);
                    synchronized (result) { result.skippedCount++; }
                    if (t != null) {
                        t.putAttribute(ATTR_PHASE, "Skipped");
                        t.markSkipped("No actions enabled — nothing to do");
                    }
                    s.logWarn("[" + labelFor(g) + "] Skipped — no wipe, A records, SPF or DMARC enabled");
                    int done = doneCounter.incrementAndGet();
                    s.pushProgress(done, input.groups.size());
                    continue;
                }

                // Submit each active group to the bounded worker pool.
                java.util.concurrent.CompletableFuture<Void> future =
                        java.util.concurrent.CompletableFuture.runAsync(() -> {
                            try {
                                if (t != null) { t.putAttribute(ATTR_PHASE, "Starting"); t.markRunning("Starting…"); }
                                s.logInfo("───── " + labelFor(g) + " (" + g.provider + " · " + g.domain + ") ─────");

                                GroupResult gr = runGroup(s, ctx, g, t, artifact);
                                groupResults.add(gr);
                                synchronized (result) {
                                    boolean allOk = (gr.error == null)
                                            && (gr.spfSuccess || !g.enableSpf)
                                            && (gr.dmarcSuccess || !g.enableDmarc)
                                            && !gr.wipeFailed
                                            && !gr.aRecordsFailed;
                                    if (allOk) {
                                        result.successCount++;
                                        if (t != null) { t.putAttribute(ATTR_PHASE, "Done"); t.markSuccess(summarize(gr)); }
                                    } else {
                                        result.failedCount++;
                                        if (t != null) { t.putAttribute(ATTR_PHASE, "Failed"); t.markFailed(gr.error != null ? gr.error : "Partial failure"); }
                                    }
                                    // Per-component counter pills — one tick / cross / dash
                                    // for each enabled component so partial successes are
                                    // visible (e.g. SPF ✓ + A ✗ shows "1 ✓ · 1 ✗" not "0 ✓ · 1 ✗").
                                    incrementPerComponentStats(s, g, gr);
                                }
                                s.publishArtifact(ARTIFACT_RECORDS, snapshot(artifact));
                            } catch (Exception ex) {
                                GroupResult fail = new GroupResult();
                                fail.name = g.name; fail.domain = g.domain; fail.provider = g.provider;
                                fail.error = ex.getMessage();
                                groupResults.add(fail);
                                synchronized (result) { result.failedCount++; }
                                if (t != null) { t.putAttribute(ATTR_PHASE, "Failed"); t.markFailed(ex.getMessage()); }
                                s.incrementFailed();
                                s.logError("[" + labelFor(g) + "] Error: " + ex.getMessage());
                                s.addError(ex, "Group " + labelFor(g));
                            } finally {
                                int done = doneCounter.incrementAndGet();
                                s.pushProgress(done, input.groups.size());
                            }
                        }, exec);
                futures.add(future);
            }

            // Wait for every worker — the overall operation returns only when
            // every group has reached a terminal state. We still check
            // cancellation periodically so user-pressed cancel doesn't wait.
            while (!futures.stream().allMatch(java.util.concurrent.CompletableFuture::isDone)) {
                ctx.awaitResume();
                if (ctx.isCancelled()) {
                    // Force-terminate the pool so queued-but-unstarted tasks
                    // don't keep running after the user hit Cancel. Active
                    // tasks receive Thread.interrupt() from shutdownNow and
                    // should bail at the next checkCancelled() / blocking I/O.
                    exec.shutdownNow();
                    for (java.util.concurrent.CompletableFuture<Void> f : futures) {
                        if (!f.isDone()) f.cancel(true);
                    }
                    break;
                }
                try { Thread.sleep(200); } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    exec.shutdownNow();
                    break;
                }
            }
            // Join to surface any lingering exceptions (shouldn't — we catch in-task).
            for (java.util.concurrent.CompletableFuture<Void> f : futures) {
                try { f.get(); } catch (Exception ignored) {}
            }
        } finally {
            exec.shutdownNow();
        }

        // Copy results back to the main Result object in input order so the
        // result pane and artifact preview stay deterministic.
        result.groups.addAll(groupResults);

        // Adaptive completion message — title depends on what was actually
        // attempted. "SPF/DMARC complete" reads wrong if DMARC was disabled
        // across every group; "SPF + DMARC complete" reads wrong when only
        // SPF ran. The title is computed from the union of enabled toggles.
        String title = adaptiveCompletionTitle(input);
        StringBuilder done = new StringBuilder(title).append(": ")
                .append(result.successCount).append(" / ").append(input.groups.size());
        if (result.failedCount > 0) done.append(" · ").append(result.failedCount).append(" failed");
        if (result.skippedCount > 0) done.append(" · ").append(result.skippedCount).append(" skipped");
        s.logSuccess(done.toString());
        return result;
    }

    /**
     * Build a completion message that reflects what was actually requested.
     * Examples:
     *   "SPF complete"            (enableSpf only)
     *   "SPF + A records complete" (enableSpf + addARecords)
     *   "SPF + DMARC complete"   (both)
     *   "Wipe + SPF complete"   (wipeExisting + enableSpf)
     */
    private static String adaptiveCompletionTitle(Input input) {
        boolean anyWipe = false, anyA = false, anySpf = false, anyDmarc = false;
        if (input != null && input.groups != null) {
            for (GroupRequest g : input.groups) {
                if (g == null) continue;
                if (g.wipeExisting) anyWipe = true;
                if (g.addARecords && g.ips != null && !g.ips.isEmpty()) anyA = true;
                if (g.enableSpf) anySpf = true;
                if (g.enableDmarc) anyDmarc = true;
            }
        }
        java.util.List<String> parts = new java.util.ArrayList<>();
        if (anyWipe) parts.add("Wipe");
        if (anyA) parts.add("A records");
        if (anySpf) parts.add("SPF");
        if (anyDmarc) parts.add("DMARC");
        if (parts.isEmpty()) return "Run complete";
        return String.join(" + ", parts) + " complete";
    }

    /**
     * Increment the runner-view counter pills per component. Each enabled
     * component contributes one tick / cross / dash based on its outcome.
     * A group with SPF=ok + A=fail + DMARC=disabled produces 1 ✓ · 1 ✗ · 1 ⊘
     * — far more honest than the previous all-or-nothing whole-group counter.
     */
    private static void incrementPerComponentStats(ExecutionState s, GroupRequest g, GroupResult gr) {
        if (s == null || g == null || gr == null) return;
        // Wipe
        if (g.wipeExisting) {
            if (gr.wipeFailed) s.incrementFailed();
            else if (gr.wipeRan) s.incrementSuccess();
        } // not enabled = not counted; the phase stepper already shows it as SKIPPED

        // A Records
        if (g.addARecords && g.ips != null && !g.ips.isEmpty()) {
            if (gr.aRecordsFailed) s.incrementFailed();
            else if (gr.aRecordsAdded > 0) s.incrementSuccess();
        }

        // SPF
        if (g.enableSpf) {
            if (gr.spfFailed) s.incrementFailed();
            else if (gr.spfSuccess) s.incrementSuccess();
        }

        // DMARC
        if (g.enableDmarc) {
            if (gr.dmarcFailed) s.incrementFailed();
            else if (gr.dmarcSuccess) s.incrementSuccess();
        }
    }

    /** Thread-safe read of the artifact buffer for the progress publisher. */
    private static String snapshot(StringBuilder sb) {
        synchronized (sb) { return sb.toString(); }
    }

    private GroupResult runGroup(ExecutionState s, JobContext ctx, GroupRequest g,
                                   Target t, StringBuilder artifact) {
        GroupResult gr = new GroupResult();
        gr.name = g.name;
        gr.domain = g.domain;
        gr.provider = g.provider;

        SpfDmarcConfig cfg = buildConfig(g);

        // Compute which phases will be skipped up front so the stepper can
        // mark them with a distinct glyph instead of leaving them at PENDING
        // forever. Done once per group; running this multiple times for
        // parallel groups is harmless because skipPhase only fires when the
        // phase is still PENDING.
        if (!g.wipeExisting) s.skipPhase(0);
        if (!(g.addARecords && g.ips != null && !g.ips.isEmpty())) s.skipPhase(1);
        if (!g.enableSpf) s.skipPhase(2);
        if (!g.enableDmarc) s.skipPhase(3);

        try {
            // ---------- Phase: Wipe (optional) ----------
            if (g.wipeExisting) {
                s.setCurrentPhase(0);
                if (t != null) { t.putAttribute(ATTR_PHASE, "Wiping"); t.markRunning("Wiping existing records…"); }
                s.logInfo("[" + g.name + "] Wiping ALL existing records on " + g.domain
                        + " (A, AAAA, TXT, MX, CNAME, SRV)…");
                try {
                    SpfDmarcService.WipeResult wipe;
                    // Route through the type-aware wipe methods on SpfDmarcService
                    // for every supported provider so all types are deleted, not
                    // only A+TXT. The generic DnsProvider.deleteAllRecordsOnDomain
                    // fallback was missing MX/CNAME/SRV/AAAA.
                    if ("Cloudflare".equals(g.provider) && g.credentials instanceof Credentials.CloudflareCredentials cf) {
                        wipe = service.wipeExistingRecordsCloudflare(cf);
                    } else if ("DeSec".equals(g.provider) && g.credentials instanceof Credentials.DesecCredentials ds) {
                        wipe = service.wipeExistingRecordsDesec(ds, g.domain);
                    } else if ("GoDaddy".equals(g.provider) && g.credentials instanceof Credentials.GodaddyCredentials gd) {
                        wipe = service.wipeExistingRecordsGodaddy(gd, g.domain);
                    } else if ("Namecheap".equals(g.provider) && g.credentials instanceof Credentials.NamecheapCredentials nc) {
                        wipe = service.wipeExistingRecordsNamecheap(nc, g.domain);
                    } else {
                        DnsProvider dp = providerFactory.apply(g.provider, g.credentials);
                        if (dp != null) dp.deleteAllRecordsOnDomain();
                        wipe = null;
                    }
                    gr.wipeRan = true;
                    if (wipe != null) {
                        String wipeSummary = wipe.summary();
                        if (t != null) t.putAttribute(ATTR_WIPE, wipeSummary);
                        s.logSuccess("[" + g.name + "] Wipe: " + wipeSummary);
                    } else {
                        if (t != null) t.putAttribute(ATTR_WIPE, "ok");
                        s.logSuccess("[" + g.name + "] Wipe OK");
                    }
                } catch (Exception wipeEx) {
                    gr.wipeFailed = true;
                    gr.wipeError = wipeEx.getMessage();
                    if (t != null) t.putAttribute(ATTR_WIPE, "failed");
                    s.logError("[" + g.name + "] Wipe failed: " + wipeEx.getMessage());
                    s.addError(wipeEx, "Wipe for " + g.name);
                    // Non-fatal — continue with apply so user still gets SPF/DMARC
                }
            }
            // Honor pause/cancel between phases. checkCancelled alone only
            // catches cancel — pausing the runner did nothing because the
            // worker never blocked on the pause flag. awaitResume blocks
            // while paused and throws on cancel.
            ctx.awaitResume(); ctx.checkCancelled();

            // ---------- Phase: A Records (optional) ----------
            if (g.addARecords && g.ips != null && !g.ips.isEmpty()) {
                s.setCurrentPhase(1);
                if (t != null) { t.putAttribute(ATTR_PHASE, "Applying A records"); t.markRunning("Publishing A records…"); }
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
                    if (t != null) t.putAttribute(ATTR_A_RECORDS, String.valueOf(gr.aRecordsAdded));
                    s.logSuccess("[" + g.name + "] Added " + gr.aRecordsAdded + " A record(s)");
                } catch (Exception aEx) {
                    gr.aRecordsFailed = true;
                    gr.aRecordsError = aEx.getMessage();
                    if (t != null) t.putAttribute(ATTR_A_RECORDS, "failed");
                    s.logError("[" + g.name + "] A records failed: " + aEx.getMessage());
                    if (gr.error == null) gr.error = "A records: " + aEx.getMessage();
                }
            }
            ctx.awaitResume(); ctx.checkCancelled();

            // ---------- Phase: SPF TXT ----------
            if (g.enableSpf) {
                s.setCurrentPhase(2);
                if (t != null) { t.putAttribute(ATTR_PHASE, "Applying SPF"); t.markRunning("Publishing SPF TXT…"); }
                try {
                    gr.spfRecord = service.generateSpfRecord(g.ips, g.includeA, g.includeMx, g.spfPolicy);
                    if (t != null) t.putAttribute(ATTR_SPF_VALUE, gr.spfRecord);
                    s.logInfo("[" + g.name + "] SPF: " + gr.spfRecord);
                    gr.spfSuccess = applySpf(g, cfg);
                    if (gr.spfSuccess) {
                        s.logSuccess("[" + g.name + "] SPF published");
                    } else {
                        gr.spfFailed = true;
                        gr.spfError = "SPF apply returned false";
                        s.logError("[" + g.name + "] SPF failed");
                    }
                } catch (Exception spfEx) {
                    gr.spfFailed = true;
                    gr.spfError = spfEx.getMessage();
                    s.logError("[" + g.name + "] SPF error: " + spfEx.getMessage());
                    if (gr.error == null) gr.error = "SPF: " + spfEx.getMessage();
                }
            }
            ctx.awaitResume(); ctx.checkCancelled();

            // ---------- Phase: DMARC TXT ----------
            if (g.enableDmarc) {
                s.setCurrentPhase(3);
                if (t != null) { t.putAttribute(ATTR_PHASE, "Applying DMARC"); t.markRunning("Publishing DMARC TXT…"); }
                try {
                    gr.dmarcRecord = service.generateDmarcRecord(cfg.dmarcPolicy, cfg.ruaEmail,
                            cfg.rufEmail, cfg.dmarcPct, cfg.subdomainPolicy);
                    if (t != null) t.putAttribute(ATTR_DMARC_VALUE, gr.dmarcRecord);
                    s.logInfo("[" + g.name + "] DMARC: " + gr.dmarcRecord);
                    gr.dmarcSuccess = applyDmarc(g, cfg);
                    if (gr.dmarcSuccess) {
                        s.logSuccess("[" + g.name + "] DMARC published");
                    } else {
                        gr.dmarcFailed = true;
                        gr.dmarcError = "DMARC apply returned false";
                        s.logError("[" + g.name + "] DMARC failed");
                    }
                } catch (Exception dmEx) {
                    gr.dmarcFailed = true;
                    gr.dmarcError = dmEx.getMessage();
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
        // DMARC host derivation:
        //   - With a subdomain (e.g. "mail"):   _dmarc.mail  → per-group, unique
        //   - Without a subdomain (SPF at root): _dmarc        → shared apex record
        //
        // The old code always wrote to "_dmarc" for every group in the same
        // domain, so when the user created three groups on commerza.it.com
        // only the LAST group's DMARC survived — the previous two were
        // silently overwritten. Routing each group to _dmarc.<subdomain>
        // ensures each subdomain has its own DMARC policy.
        String dmarcValue = service.generateDmarcRecord(
                cfg.dmarcPolicy, cfg.ruaEmail, cfg.rufEmail, cfg.dmarcPct, cfg.subdomainPolicy);
        String dmarcHost = (cfg.spfHostname == null || cfg.spfHostname.isEmpty() || "@".equals(cfg.spfHostname))
                ? "_dmarc"
                : "_dmarc." + cfg.spfHostname;
        return switch (g.provider) {
            case "Cloudflare" -> service.setTxtRecordCloudflare(
                    (Credentials.CloudflareCredentials) g.credentials, dmarcHost, dmarcValue);
            case "GoDaddy" -> service.setTxtRecordGodaddy(
                    (Credentials.GodaddyCredentials) g.credentials, g.domain, dmarcHost, dmarcValue);
            case "Namecheap" -> service.setTxtRecordNamecheap(
                    (Credentials.NamecheapCredentials) g.credentials, g.domain, dmarcHost, dmarcValue);
            case "DeSec" -> {
                // DeSec's dedicated DMARC setter always writes to root `_dmarc`.
                // For per-subdomain DMARC we go through the underlying DesecDnsService
                // TXT setter directly.
                if ("_dmarc".equals(dmarcHost)) {
                    yield service.setDmarcRecordDesec(
                            (Credentials.DesecCredentials) g.credentials, g.domain,
                            cfg.dmarcPolicy, cfg.ruaEmail, cfg.rufEmail, cfg.dmarcPct, cfg.subdomainPolicy);
                }
                com.agency.mtacontrol.service.dns.DesecDnsService desec =
                        new com.agency.mtacontrol.service.dns.DesecDnsService(
                                ((Credentials.DesecCredentials) g.credentials).getApiToken(),
                                g.domain);
                yield desec.setTxtRecord(dmarcHost, dmarcValue, 3600);
            }
            default -> throw new IllegalArgumentException("Unsupported provider: " + g.provider);
        };
    }

    private void appendGroupArtifact(StringBuilder artifact, GroupRequest g, GroupResult gr) {
        // Workers from the group thread pool call this in parallel — guard
        // the shared StringBuilder so interleaved appends can't corrupt it.
        synchronized (artifact) {
            artifact.append("; ").append(labelFor(g)).append(" · ").append(g.provider)
                    .append(" · ").append(g.domain).append('\n');
            if (gr.spfRecord != null) {
                String host = g.subdomain == null || g.subdomain.isBlank() ? "@" : g.subdomain;
                artifact.append(host).append(" IN TXT \"").append(gr.spfRecord).append("\"\n");
            }
            if (gr.dmarcRecord != null) {
                String host = g.subdomain == null || g.subdomain.isBlank() ? "@" : g.subdomain;
                String dmarcHost = "@".equals(host) ? "_dmarc" : "_dmarc." + host;
                artifact.append(dmarcHost).append(" IN TXT \"").append(gr.dmarcRecord).append("\"\n");
            }
            artifact.append('\n');
        }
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
        StringBuilder counts = new StringBuilder("Applied: ").append(result.successCount);
        if (result.failedCount > 0) counts.append("   Failed: ").append(result.failedCount);
        if (result.skippedCount > 0) counts.append("   Skipped: ").append(result.skippedCount);
        Label countsLabel = new Label(counts.toString());
        countsLabel.getStyleClass().add("label-helper");
        card.getChildren().addAll(header, countsLabel);
        return card;
    }

    @Override
    public String renderSummary(Result result) {
        if (result == null) return "SPF/DMARC applied";
        int total = result.successCount + result.failedCount + result.skippedCount;
        StringBuilder sb = new StringBuilder("Applied ")
                .append(result.successCount).append(" / ").append(total).append(" group(s)");
        if (result.failedCount > 0) sb.append(" · ").append(result.failedCount).append(" failed");
        if (result.skippedCount > 0) sb.append(" · ").append(result.skippedCount).append(" skipped");
        return sb.toString();
    }

    @Override
    public boolean wantsLogInSplit() {
        // Full-width 10-column table; log moves to the bottom drawer.
        return false;
    }

    @Override
    public Node buildTargetTable(ExecutionState state) {
        if (state == null) return null;
        javafx.scene.control.TableView<Target> table = new javafx.scene.control.TableView<>(state.getTargets());
        // Unconstrained so long SPF values don't get squished; user gets
        // horizontal scroll instead.
        table.setColumnResizePolicy(javafx.scene.control.TableView.UNCONSTRAINED_RESIZE_POLICY);
        table.setPlaceholder(new Label("No groups"));
        table.getStyleClass().addAll("live-target-table", "spf-target-table");

        javafx.scene.control.TableColumn<Target, String> group = new javafx.scene.control.TableColumn<>("Group");
        group.setCellValueFactory(c -> new javafx.beans.property.SimpleStringProperty(c.getValue().getLabel()));
        group.setCellFactory(col -> com.agency.mtacontrol.service.operation.view.CellFactories.copyableCell());
        group.setPrefWidth(130);

        javafx.scene.control.TableColumn<Target, String> provider =
                attributeColumn("Provider", ATTR_PROVIDER, 110);
        javafx.scene.control.TableColumn<Target, String> domain =
                attributeColumn("Domain", ATTR_DOMAIN, 180);
        javafx.scene.control.TableColumn<Target, String> host =
                attributeColumn("Host", ATTR_HOST, 120);
        javafx.scene.control.TableColumn<Target, String> ips =
                attributeColumn("IPs", ATTR_IPS, 55);
        javafx.scene.control.TableColumn<Target, String> phase =
                attributeColumn("Phase", ATTR_PHASE, 140);
        javafx.scene.control.TableColumn<Target, String> aRecords =
                attributeColumn("A records", ATTR_A_RECORDS, 80);
        javafx.scene.control.TableColumn<Target, String> wipe =
                attributeColumn("Wipe", ATTR_WIPE, 160);
        javafx.scene.control.TableColumn<Target, String> spfValue =
                attributeColumn("SPF TXT", ATTR_SPF_VALUE, 280);
        javafx.scene.control.TableColumn<Target, String> dmarcValue =
                attributeColumn("DMARC TXT", ATTR_DMARC_VALUE, 260);

        javafx.scene.control.TableColumn<Target, Target.State> status = new javafx.scene.control.TableColumn<>("Status");
        status.setCellValueFactory(c -> c.getValue().stateProperty());
        status.setCellFactory(col -> com.agency.mtacontrol.service.operation.view.CellFactories.statusPillCell());
        status.setPrefWidth(95);

        table.getColumns().addAll(group, provider, domain, host, ips, phase, aRecords, wipe, spfValue, dmarcValue, status);
        return table;
    }

    @SuppressWarnings("unchecked")
    private static javafx.scene.control.TableColumn<Target, String> attributeColumn(String title, String key, int width) {
        javafx.scene.control.TableColumn<Target, String> col = new javafx.scene.control.TableColumn<>(title);
        col.setCellValueFactory(c -> {
            javafx.beans.binding.ObjectBinding<String> binding =
                    javafx.beans.binding.Bindings.valueAt(c.getValue().getAttributes(), key);
            return (javafx.beans.value.ObservableValue<String>) (javafx.beans.value.ObservableValue<?>) binding;
        });
        // Copyable cell so users can click-to-copy SPF/DMARC values.
        col.setCellFactory(c -> com.agency.mtacontrol.service.operation.view.CellFactories.copyableCell());
        col.setPrefWidth(width);
        return col;
    }
}
