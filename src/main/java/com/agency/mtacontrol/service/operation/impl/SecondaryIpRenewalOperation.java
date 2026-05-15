package com.agency.mtacontrol.service.operation.impl;

import com.agency.mtacontrol.service.cloud.SecondaryIPRenewalService;
import com.agency.mtacontrol.service.cloud.SecondaryIPRenewalService.IPRenewalDetail;
import com.agency.mtacontrol.service.cloud.SecondaryIPRenewalService.RdnsGroupConfiguration;
import com.agency.mtacontrol.service.cloud.SecondaryIPRenewalService.RenewalResult;
import com.agency.mtacontrol.service.cloud.SecondaryIPRenewalService.SecondaryIPInfo;
import com.agency.mtacontrol.service.cloud.SecondaryIPRenewalService.SpfGroupConfiguration;
import com.agency.mtacontrol.service.dns.SpfDmarcService;
import com.agency.mtacontrol.service.job.JobContext;
import com.agency.mtacontrol.service.operation.ExecutionState;
import com.agency.mtacontrol.service.operation.Operation;
import com.agency.mtacontrol.service.operation.OperationMetadata;
import com.agency.mtacontrol.service.operation.Phase;
import com.agency.mtacontrol.service.operation.Plan;
import com.agency.mtacontrol.service.operation.Target;
import javafx.application.Platform;
import javafx.collections.MapChangeListener;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Renew secondary private IPs by releasing their current Elastic IPs and
 * allocating fresh ones, optionally rebuilding RDNS + SPF/DMARC along the way.
 * This is the first operation that exercises {@link Operation#buildTargetTable}
 * — the left side of the runner renders a before/after table bound to each
 * target's {@link Target#getAttributes()} map so users watch each IP flip
 * from old to new in real time.
 *
 * <p>Heavy lifting is delegated to {@link SecondaryIPRenewalService}; this
 * class is responsible for wiring the service's progress callback into the
 * {@link ExecutionState}, seeding target attributes from the initial
 * {@code SecondaryIPInfo} list, and updating those attributes from the
 * {@link RenewalResult} details when the service reports progress.
 */
public class SecondaryIpRenewalOperation
        implements Operation<SecondaryIpRenewalOperation.Input, RenewalResult> {

    public static class Input {
        public List<SecondaryIPInfo> ips = List.of();
        public List<RdnsGroupConfiguration> rdnsGroups = List.of();
        public List<SpfGroupConfiguration> spfGroups = List.of();
        public SpfDmarcService spfDmarcService;
    }

    // Target attribute keys the custom table binds to.
    public static final String ATTR_OLD_IP = "oldIp";
    public static final String ATTR_NEW_IP = "newIp";
    public static final String ATTR_RDNS = "rdns";
    public static final String ATTR_PHASE = "phase";
    /** Per-IP failure reason — surfaced in a dedicated table column so users
     *  can see *why* a row failed instead of just "FAILED" with no context. */
    public static final String ATTR_ERROR = "error";

    private final SecondaryIPRenewalService service;

    /** Set in {@link #getTargets(Input)} from the current run's input so
     *  {@link #buildTargetTable(ExecutionState)} can hide the RDNS/PTR/SPF/DMARC
     *  columns when the user is running the quick "IPs only" renewal (no
     *  RDNS/SPF groups). Keeps the runner table focused on what's actually
     *  being done instead of showing four permanently-empty columns. */
    private volatile boolean includeRdnsColumn;
    private volatile boolean includeSpfColumn;

    public SecondaryIpRenewalOperation(SecondaryIPRenewalService service) {
        this.service = service;
    }

    // ==================== Metadata / phases / targets ====================

    @Override
    public OperationMetadata getMetadata() {
        return OperationMetadata.builder()
                .title("Renew secondary IPs")
                .description("Release each secondary IP and allocate a fresh one, rebuilding RDNS and SPF/DMARC.")
                .category("aws")
                .icon(FontAwesomeSolid.SYNC_ALT)
                .danger(OperationMetadata.Danger.DESTRUCTIVE)
                .actionLabel("Renew")
                .planLabel("Preview")
                .build();
    }

    @Override
    public List<Phase> getPhases() {
        // Mirror the service's internal phase names so the progress callback's
        // phase text can be matched to stepper state via setCurrentPhase(name).
        return List.of(
                Phase.of("Remove RDNS", "Delete old PTR records",            FontAwesomeSolid.ERASER),
                Phase.of("Release",     "Release old Elastic IPs",            FontAwesomeSolid.UNLINK),
                Phase.of("Allocate",    "Allocate fresh Elastic IPs",         FontAwesomeSolid.PLUS_CIRCLE),
                Phase.of("Associate",   "Associate + forward DNS",            FontAwesomeSolid.LINK),
                Phase.of("Propagate",   "Wait for DNS propagation",           FontAwesomeSolid.HOURGLASS_HALF),
                Phase.of("RDNS + SPF",  "Set PTR + SPF/DMARC TXT records",    FontAwesomeSolid.SHIELD_ALT));
    }

    @Override
    public List<Target> getTargets(Input input) {
        if (input == null || input.ips == null || input.ips.isEmpty()) return List.of();
        // Capture whether this run includes DNS work so buildTargetTable can
        // drop the irrelevant columns.
        includeRdnsColumn = input.rdnsGroups != null && !input.rdnsGroups.isEmpty();
        includeSpfColumn = input.spfGroups != null && !input.spfGroups.isEmpty();
        List<Target> out = new ArrayList<>(input.ips.size());
        for (SecondaryIPInfo ip : input.ips) {
            String id = targetIdFor(ip);
            String label = ip.instanceName != null && !ip.instanceName.isBlank()
                    ? ip.instanceName : ip.instanceId;
            Target t = Target.of(id, label, ip.privateIp, ip);
            // Seed before/after attributes up front so the custom table shows
            // them the instant the runner appears.
            t.putAttribute(ATTR_OLD_IP, ip.publicIp != null ? ip.publicIp : "—");
            t.putAttribute(ATTR_NEW_IP, "pending");
            t.putAttribute(ATTR_RDNS, ip.currentRdns != null ? ip.currentRdns : "");
            t.putAttribute(ATTR_PHASE, "PENDING");
            out.add(t);
        }
        return out;
    }

    private static String targetIdFor(SecondaryIPInfo ip) {
        return ip.instanceId + "::" + ip.privateIp;
    }

    @Override
    public Plan plan(Input input, JobContext ctx) {
        int n = input.ips.size();
        Plan.Builder b = Plan.builder()
                .summary("Renew " + n + " secondary IP(s)")
                .estimatedTime(Duration.ofSeconds(Math.max(30, n * 15L)));
        b.addWarning("Old public IPs will be released permanently and replaced with freshly-allocated ones");
        if (!input.rdnsGroups.isEmpty()) {
            b.addItem("RDNS groups: " + input.rdnsGroups.size());
        }
        if (!input.spfGroups.isEmpty()) {
            b.addItem("SPF/DMARC groups: " + input.spfGroups.size());
        }
        for (SecondaryIPInfo ip : input.ips) {
            b.addItem(ip.instanceName + " · " + ip.privateIp + " · " + ip.publicIp
                    + (ip.hasRdns ? " (RDNS: " + ip.currentRdns + ")" : ""));
        }
        return b.build();
    }

    // ==================== Execute ====================

    @Override
    public RenewalResult execute(Input input, JobContext ctx) throws Exception {
        ExecutionState s = ctx.getState();
        s.setCurrentPhase(0);
        long startedAt = System.currentTimeMillis();

        // Build a privateIp → target lookup so we can update targets live
        // from text-based progress messages. The renewal service emits well-
        // formatted progress lines like
        //   "🗑️ RDNS Remove | ✓ 3 | 5/12 | 1.2.3.4"
        //   "🔗 Disassociated | 1.2.3.4 from 10.0.0.5"
        //   "🆕 Allocated | 5.6.7.8 → 10.0.0.5"
        // We scan every message for known IPs (both public-old and private)
        // and flip the matched target's state + attributes in real time so
        // the before/after table comes alive during execution instead of
        // only when the service returns.
        final java.util.Map<String, Target> byPrivateIp = new java.util.HashMap<>();
        final java.util.Map<String, Target> byOldPublicIp = new java.util.HashMap<>();
        for (SecondaryIPInfo ip : input.ips) {
            Target t = s.findTarget(targetIdFor(ip));
            if (t == null) continue;
            if (ip.privateIp != null) byPrivateIp.put(ip.privateIp, t);
            if (ip.publicIp != null) byOldPublicIp.put(ip.publicIp, t);
        }

        SecondaryIPRenewalService.ProgressCallback bridge = new SecondaryIPRenewalService.ProgressCallback() {
            @Override
            public void onProgress(int pct, String message) {
                // Cooperative pause/cancel at every progress tick — the service calls
                // the callback between natural boundaries (each IP, each phase) so
                // blocking here blocks the service worker without mid-API-call
                // interruption.
                try { ctx.awaitResume(); ctx.checkCancelled(); }
                catch (com.agency.mtacontrol.service.job.CancelledException ce) { throw ce; }
                if (message != null) {
                    // Phase advancement via message-text sniffing. The service's
                    // own phase markers are tagged "📋 PHASE N/M" so we match those
                    // first and fall back to softer keyword matches.
                    if (message.contains("PHASE 1")) s.setCurrentPhase(0);
                    else if (message.contains("PHASE 2")) s.setCurrentPhase(1);
                    else if (message.contains("PHASE 3")) s.setCurrentPhase(2);
                    else if (message.contains("PHASE 4")) s.setCurrentPhase(3);
                    else if (message.contains("PHASE 5") || message.contains("Propagation")) s.setCurrentPhase(4);
                    else if (message.contains("PHASE 6") || message.contains("PTR") || message.contains("SPF")) s.setCurrentPhase(5);

                    s.logInfo(message);

                    // Per-target live update from message text — kept as a
                    // belt-and-suspenders fallback for any milestone the
                    // service emits without a structured detail (e.g. RDNS
                    // delete log lines). The structured onIpDetail hook below
                    // handles allocation authoritatively.
                    applyMessageToTargets(message, byPrivateIp, byOldPublicIp);
                }
                if (pct >= 0) s.pushProgress(pct / 100.0);
            }

            @Override
            public void onIpDetail(SecondaryIPRenewalService.IPRenewalDetail detail) {
                // Authoritative per-IP update direct from the service. No
                // text parsing — match by privateIp and copy the fields that
                // are present on the detail.
                if (detail == null || detail.privateIp == null) return;
                Target t = byPrivateIp.get(detail.privateIp);
                if (t == null) return;
                if (detail.newPublicIp != null) {
                    t.putAttribute(ATTR_NEW_IP, detail.newPublicIp);
                }
                if (detail.newRdns != null && !detail.newRdns.isBlank()) {
                    t.putAttribute(ATTR_RDNS, detail.newRdns);
                }
                if (detail.phase != null) {
                    t.putAttribute(ATTR_PHASE, detail.phase);
                }
                t.markRunning();
            }
        };

        RenewalResult result = service.renewSecondaryIPs(
                input.ips,
                input.rdnsGroups,
                input.spfGroups,
                input.spfDmarcService,
                bridge);

        // Final pass: fan the authoritative per-IP result from the service
        // back onto the targets so any target that the text parser missed
        // lands on the correct terminal state + attributes.
        applyDetails(s, result);
        writeOperationAudit(input, result, startedAt);
        return result;
    }

    /**
     * Re-run the renewal on the IPs whose targets ended in FAILED. The 6-phase
     * workflow is destructive (Release → Allocate → Associate → DNS) and not
     * safe to "resume from the failing phase" — IPs in different states
     * shouldn't share a phase pass. So retry rebuilds a smaller {@link Input}
     * containing only the failed IPs and re-runs {@link #execute} on it.
     */
    @Override
    public RenewalResult retry(Input input, java.util.List<Target> failedOnly,
                                JobContext ctx) throws Exception {
        if (input == null || input.ips == null || failedOnly == null || failedOnly.isEmpty()) {
            return new RenewalResult();
        }
        // Failed Target IDs are encoded as "<instanceId>::<privateIp>" in
        // getTargets(). Match each failed target back to its SecondaryIPInfo.
        java.util.Set<String> failedIds = new java.util.HashSet<>();
        for (Target t : failedOnly) {
            if (t != null && t.getId() != null) failedIds.add(t.getId());
        }
        java.util.List<com.agency.mtacontrol.service.cloud.SecondaryIPRenewalService.SecondaryIPInfo> retryIps =
                new java.util.ArrayList<>();
        for (var ip : input.ips) {
            if (ip == null) continue;
            String id = ip.instanceId + "::" + ip.privateIp;
            if (failedIds.contains(id)) retryIps.add(ip);
        }
        if (retryIps.isEmpty()) return new RenewalResult();

        Input retryInput = new Input();
        retryInput.ips = retryIps;
        retryInput.rdnsGroups = input.rdnsGroups;
        retryInput.spfGroups = input.spfGroups;
        retryInput.spfDmarcService = input.spfDmarcService;

        // Seed targets in the fresh job state — execute() looks them up via
        // findTarget() and won't update any row that isn't registered.
        ctx.getState().setTargets(getTargets(retryInput));
        ctx.getState().logInfo("Retrying " + retryIps.size() + " failed IP(s)…");
        return execute(retryInput, ctx);
    }

    /** Record this renewal in OperationAuditLog with target IPs + instances so
     *  admins can query "who renewed IP X" via the resource-level index. */
    private void writeOperationAudit(Input input, RenewalResult result, long startedAt) {
        try {
            java.util.List<String> ips = new java.util.ArrayList<>();
            java.util.Set<String> instances = new java.util.LinkedHashSet<>();
            if (input != null && input.ips != null) {
                for (SecondaryIPInfo ip : input.ips) {
                    if (ip.publicIp != null) ips.add(ip.publicIp);
                    if (ip.privateIp != null) ips.add(ip.privateIp);
                    if (ip.instanceId != null && !ip.instanceId.isBlank()) instances.add(ip.instanceId);
                }
            }
            long duration = System.currentTimeMillis() - startedAt;
            String status = result == null ? "FAILURE"
                    : (result.successCount == 0 && result.failedCount > 0) ? "FAILURE"
                    : (result.failedCount > 0) ? "PARTIAL"
                    : "SUCCESS";
            String summary = result == null ? "no result"
                    : "Renewed " + result.successCount + "/" + result.totalIps
                            + (result.failedCount > 0 ? " (" + result.failedCount + " failed)" : "");
            java.util.Map<String, Object> params = new java.util.HashMap<>();
            if (input != null) {
                params.put("rdnsGroups", input.rdnsGroups == null ? 0 : input.rdnsGroups.size());
                params.put("spfGroups", input.spfGroups == null ? 0 : input.spfGroups.size());
            }
            java.util.List<String> errors = new java.util.ArrayList<>();
            if (result != null && result.details != null) {
                for (com.agency.mtacontrol.service.cloud.SecondaryIPRenewalService.IPRenewalDetail d : result.details) {
                    if (d != null && d.error != null && !d.error.isBlank()) {
                        errors.add((d.privateIp != null ? d.privateIp : "(ip)") + ": " + d.error);
                    }
                }
            }
            com.agency.mtacontrol.service.OperationAuditLog.getInstance().log(
                    "Renew Secondary IPs",
                    "Renew " + ips.size() + " IP(s) across " + instances.size() + " instance(s)",
                    status, duration,
                    new java.util.ArrayList<>(instances), ips, params, summary,
                    errors);
        } catch (Exception ignored) { /* audit must not break the op */ }
    }

    /**
     * Best-effort live-update from a single progress message. Scans the
     * message for known IPs, resolves the matching target, and applies:
     * <ul>
     *   <li>{@link Target#markRunning} + {@code ATTR_PHASE} on any hit</li>
     *   <li>{@code ATTR_NEW_IP} update when the message looks like an allocation</li>
     *   <li>{@code ATTR_RDNS} update when the message looks like a PTR set</li>
     * </ul>
     * The final per-IP status transition happens in {@link #applyDetails} —
     * this function only makes intermediate phases visible.
     */
    private static void applyMessageToTargets(String message,
                                               java.util.Map<String, Target> byPrivateIp,
                                               java.util.Map<String, Target> byOldPublicIp) {
        if (message == null || message.isEmpty()) return;
        // Extract every IPv4 substring once so the per-map scan is O(1).
        java.util.List<String> ips = extractIpv4s(message);
        if (ips.isEmpty()) return;

        java.util.Set<Target> touched = new java.util.HashSet<>();
        for (String ip : ips) {
            Target t = byPrivateIp.get(ip);
            if (t != null) { touched.add(t); continue; }
            t = byOldPublicIp.get(ip);
            if (t != null) touched.add(t);
        }
        if (touched.isEmpty()) return;

        String phaseLabel = inferPhase(message);
        boolean isAllocation = message.contains("Allocated") || message.contains("🆕");
        boolean isPtrSet = message.contains("PTR") && (message.contains("Set") || message.contains("✓"));
        boolean isRdnsRemove = message.contains("RDNS Remove") || message.contains("🗑️");

        for (Target t : touched) {
            if (t.getState() == Target.State.QUEUED || t.getState() == Target.State.RUNNING) {
                t.markRunning(phaseLabel != null ? phaseLabel : message);
            }
            if (phaseLabel != null) t.putAttribute(ATTR_PHASE, phaseLabel);

            if (isAllocation) {
                // The new public IP is usually the last IPv4 in the message
                // (format: "Allocated | <new> → <private>"). Fall back to
                // the first non-private IP otherwise.
                String newIp = null;
                for (String ip : ips) {
                    if (byPrivateIp.containsKey(ip)) continue;
                    if (byOldPublicIp.containsKey(ip)) continue;
                    newIp = ip;
                    break;
                }
                if (newIp != null) t.putAttribute(ATTR_NEW_IP, newIp);
            }
            if (isPtrSet) {
                // Pull the hostname token after "→" if present — best effort.
                int arrow = message.indexOf('→');
                if (arrow >= 0 && arrow + 1 < message.length()) {
                    String tail = message.substring(arrow + 1).trim();
                    int space = tail.indexOf(' ');
                    String host = space > 0 ? tail.substring(0, space) : tail;
                    if (!host.isBlank()) t.putAttribute(ATTR_RDNS, host);
                }
            }
            if (isRdnsRemove && t.getAttribute(ATTR_PHASE) == null) {
                t.putAttribute(ATTR_PHASE, "REMOVING_RDNS");
            }
        }
    }

    /** Extract every IPv4 dotted-quad from a message, in order. */
    static java.util.List<String> extractIpv4s(String s) {
        java.util.List<String> out = new java.util.ArrayList<>(4);
        int i = 0;
        while (i < s.length()) {
            int start = i;
            while (i < s.length() && (Character.isDigit(s.charAt(i)) || s.charAt(i) == '.')) i++;
            if (i > start) {
                String token = s.substring(start, i);
                if (isIpv4(token)) out.add(token);
            }
            i++;
        }
        return out;
    }

    static boolean isIpv4(String token) {
        if (token == null || token.isEmpty()) return false;
        String[] parts = token.split("\\.");
        if (parts.length != 4) return false;
        for (String p : parts) {
            if (p.isEmpty() || p.length() > 3) return false;
            try {
                int v = Integer.parseInt(p);
                if (v < 0 || v > 255) return false;
            } catch (NumberFormatException e) { return false; }
        }
        return true;
    }

    /** Map the service's emoji-tagged messages to a short phase label. */
    static String inferPhase(String message) {
        if (message == null) return null;
        if (message.contains("RDNS Remove") || message.contains("🗑️ RDNS")) return "REMOVING_RDNS";
        if (message.contains("Disassociat"))     return "DISASSOCIATING";
        if (message.contains("Released"))        return "RELEASED";
        if (message.contains("Allocated"))       return "ALLOCATED";
        if (message.contains("Associat"))        return "ASSOCIATING";
        if (message.contains("Propagation"))     return "PROPAGATING";
        if (message.contains("A record"))        return "DNS_A_RECORD";
        if (message.contains("PTR"))             return "SETTING_PTR";
        if (message.contains("SPF") || message.contains("DMARC")) return "SETTING_SPF";
        return null;
    }

    // Additional attribute keys for DNS status columns
    public static final String ATTR_PTR_STATUS = "ptrStatus";
    public static final String ATTR_SPF_STATUS = "spfStatus";
    public static final String ATTR_DMARC_STATUS = "dmarcStatus";
    public static final String ATTR_DOMAIN = "domain";

    private void applyDetails(ExecutionState s, RenewalResult result) {
        if (result == null || result.details == null) return;
        for (IPRenewalDetail d : result.details) {
            Target t = s.findTarget(d.instanceId + "::" + d.privateIp);
            if (t == null) continue;
            t.putAttribute(ATTR_OLD_IP, d.oldPublicIp != null ? d.oldPublicIp : "—");
            t.putAttribute(ATTR_NEW_IP, d.newPublicIp != null ? d.newPublicIp : "—");
            if (d.newRdns != null) t.putAttribute(ATTR_RDNS, d.newRdns);
            if (d.phase != null) t.putAttribute(ATTR_PHASE, d.phase);

            // DNS status columns — populated from the detail's fields
            t.putAttribute(ATTR_PTR_STATUS, d.rdnsSet ? "SET" : (d.success ? "PENDING" : "FAILED"));
            t.putAttribute(ATTR_SPF_STATUS,
                    d.spfGroupName != null ? "SET" : (d.success ? "—" : "FAILED"));
            t.putAttribute(ATTR_DMARC_STATUS,
                    d.spfGroupName != null ? "SET" : (d.success ? "—" : "FAILED"));
            if (d.spfDomain != null) t.putAttribute(ATTR_DOMAIN, d.spfDomain);

            // Per-IP outcome → counter pill + row state + visible error string.
            if (d.success) {
                t.putAttribute(ATTR_ERROR, "");
                t.markSuccess(d.newPublicIp != null ? "→ " + d.newPublicIp : "done");
                s.incrementSuccess();
            } else if (d.error != null) {
                t.putAttribute(ATTR_ERROR, d.error);
                t.markFailed(d.error);
                s.incrementFailed();
            } else if (t.getState() == Target.State.QUEUED) {
                // Workflow returned d.success=false but no error message — historically
                // shown as a useless "Not processed". Surface the most specific reason
                // we have so users can act on it.
                String reason = "Renewal workflow returned no result for this IP. "
                        + "Likely cause: the IP was released externally during the run, "
                        + "or AWS rate limits dropped it. Re-run the operation on just this IP.";
                t.putAttribute(ATTR_ERROR, reason);
                t.markFailed(reason);
                s.incrementFailed();
            }
        }
    }

    // ==================== Custom before/after target table ====================

    @Override
    public boolean wantsLogInSplit() {
        // Full-width 9-column table; log moves to the bottom drawer.
        return false;
    }

    @Override
    public Node buildTargetTable(ExecutionState state) {
        if (state == null) return null;
        TableView<Target> table = new TableView<>(state.getTargets());
        // UNCONSTRAINED so columns keep their pref widths even when the pane
        // is narrow — users get horizontal scrollbar instead of 9 columns
        // squished down to "..." ellipses they can't read or copy.
        table.setColumnResizePolicy(TableView.UNCONSTRAINED_RESIZE_POLICY);
        table.setPlaceholder(new Label("No targets"));
        table.getStyleClass().addAll("live-target-table", "renewal-target-table");

        // Instance + IPs — copyable
        TableColumn<Target, String> instance = new TableColumn<>("Instance");
        instance.setCellValueFactory(c -> new javafx.beans.property.SimpleStringProperty(c.getValue().getLabel()));
        instance.setCellFactory(col -> com.agency.mtacontrol.service.operation.view.CellFactories.copyableCell());
        instance.setPrefWidth(150);

        TableColumn<Target, String> privateIp = new TableColumn<>("Private IP");
        privateIp.setCellValueFactory(c -> new javafx.beans.property.SimpleStringProperty(c.getValue().getSubtitle()));
        privateIp.setCellFactory(col -> com.agency.mtacontrol.service.operation.view.CellFactories.copyableCell());
        privateIp.setPrefWidth(110);

        TableColumn<Target, String> oldIp = attributeColumn("Old IP", ATTR_OLD_IP);
        oldIp.setCellFactory(col -> com.agency.mtacontrol.service.operation.view.CellFactories.copyableCell());
        oldIp.setPrefWidth(125);

        TableColumn<Target, String> newIp = attributeColumn("New IP", ATTR_NEW_IP);
        newIp.setCellFactory(col -> com.agency.mtacontrol.service.operation.view.CellFactories.copyableCell());
        newIp.setPrefWidth(125);

        // Status pill (always shown)
        TableColumn<Target, Target.State> status = new TableColumn<>("Status");
        status.setCellValueFactory(c -> c.getValue().stateProperty());
        status.setCellFactory(col -> com.agency.mtacontrol.service.operation.view.CellFactories.statusPillCell());
        status.setPrefWidth(95);

        // Base columns every renewal shows.
        table.getColumns().addAll(instance, privateIp, oldIp, newIp);

        // RDNS/PTR columns only when this run includes RDNS groups.
        if (includeRdnsColumn) {
            TableColumn<Target, String> rdns = attributeColumn("RDNS", ATTR_RDNS);
            rdns.setCellFactory(col -> com.agency.mtacontrol.service.operation.view.CellFactories.copyableCell());
            rdns.setPrefWidth(180);

            TableColumn<Target, String> ptrStatus = attributeColumn("PTR", ATTR_PTR_STATUS);
            ptrStatus.setCellFactory(col -> com.agency.mtacontrol.service.operation.view.CellFactories.dnsPillCell());
            ptrStatus.setPrefWidth(70);

            table.getColumns().addAll(rdns, ptrStatus);
        }

        // SPF + DMARC columns only when this run includes SPF groups.
        if (includeSpfColumn) {
            TableColumn<Target, String> spfStatus = attributeColumn("SPF", ATTR_SPF_STATUS);
            spfStatus.setCellFactory(col -> com.agency.mtacontrol.service.operation.view.CellFactories.dnsPillCell());
            spfStatus.setPrefWidth(70);

            TableColumn<Target, String> dmarcStatus = attributeColumn("DMARC", ATTR_DMARC_STATUS);
            dmarcStatus.setCellFactory(col -> com.agency.mtacontrol.service.operation.view.CellFactories.dnsPillCell());
            dmarcStatus.setPrefWidth(70);

            table.getColumns().addAll(spfStatus, dmarcStatus);
        }

        table.getColumns().add(status);

        // Error column — shows the per-IP failure reason for FAILED rows.
        // Hidden-as-empty for SUCCESS rows; copyable so users can paste the
        // message into a ticket. Always added (last column) so a user can
        // immediately see *why* something failed without opening the log.
        TableColumn<Target, String> errorCol = attributeColumn("Error", ATTR_ERROR);
        errorCol.setCellFactory(col -> com.agency.mtacontrol.service.operation.view.CellFactories.copyableCell());
        errorCol.setPrefWidth(280);
        table.getColumns().add(errorCol);

        return table;
    }

    /**
     * Build a TableColumn whose value is pulled from the target's attribute
     * map under {@code key}. Uses JavaFX's built-in {@link javafx.beans.binding.Bindings#valueAt}
     * which binds directly to the observable map with no per-row listener
     * bookkeeping — critical for the Stage-open freeze when the runner shows
     * a 60-row × 9-column table (the old custom-listener approach stalled
     * the FX thread ~1s during Stage.show()).
     */
    @SuppressWarnings("unchecked")
    private static TableColumn<Target, String> attributeColumn(String title, String key) {
        TableColumn<Target, String> col = new TableColumn<>(title);
        col.setCellValueFactory(c -> {
            javafx.beans.binding.ObjectBinding<String> binding =
                    javafx.beans.binding.Bindings.valueAt(c.getValue().getAttributes(), key);
            return (javafx.beans.value.ObservableValue<String>) (javafx.beans.value.ObservableValue<?>) binding;
        });
        return col;
    }

    // ==================== Summary panes ====================

    @Override
    public Node buildInputPane(Input initialInput, java.util.function.Consumer<Input> onInputChanged) {
        if (initialInput == null || initialInput.ips == null || initialInput.ips.isEmpty()) return null;
        VBox card = new VBox(4);
        card.setPadding(new Insets(0));
        Label title = new Label("Renewal plan");
        title.setStyle("-fx-font-weight: 700;");
        Label summary = new Label(initialInput.ips.size() + " secondary IP(s) · "
                + initialInput.rdnsGroups.size() + " RDNS group(s) · "
                + initialInput.spfGroups.size() + " SPF group(s)");
        summary.getStyleClass().add("label-helper");
        card.getChildren().addAll(title, summary);
        return card;
    }

    @Override
    public Node buildResultPane(RenewalResult result) {
        if (result == null) return null;
        VBox card = new VBox(4);
        Label header = new Label(result.success ? "Renewal complete" : "Renewal partial");
        header.setStyle("-fx-font-weight: 700; -fx-font-size: 13px; -fx-text-fill: "
                + (result.success ? "#166534" : "#B45309") + ";");
        Label counts = new Label(result.successCount + " / " + result.totalIps
                + " succeeded"
                + (result.failedCount > 0 ? "   " + result.failedCount + " failed" : ""));
        counts.getStyleClass().add("label-helper");
        card.getChildren().addAll(header, counts);
        return card;
    }

    @Override
    public String renderSummary(RenewalResult result) {
        if (result == null) return "Renewal complete";
        return "Renewed " + result.successCount + " / " + result.totalIps
                + (result.failedCount > 0 ? " (" + result.failedCount + " failed)" : "");
    }
}
