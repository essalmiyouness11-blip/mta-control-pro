package com.agency.mtacontrol.service.operation.impl;

import com.agency.mtacontrol.service.cloud.ElasticIPReleaseWorkflow;
import com.agency.mtacontrol.service.cloud.ElasticIPReleaseWorkflow.IpReleaseInfo;
import com.agency.mtacontrol.service.cloud.ElasticIPReleaseWorkflow.PreReleaseAnalysis;
import com.agency.mtacontrol.service.cloud.ElasticIPReleaseWorkflow.ReleaseResult;
import com.agency.mtacontrol.service.job.JobContext;
import com.agency.mtacontrol.service.operation.ExecutionState;
import com.agency.mtacontrol.service.operation.Operation;
import com.agency.mtacontrol.service.operation.OperationMetadata;
import com.agency.mtacontrol.service.operation.Phase;
import com.agency.mtacontrol.service.operation.Plan;
import com.agency.mtacontrol.service.operation.Target;
import com.agency.mtacontrol.service.operation.view.CellFactories;
import javafx.beans.binding.Bindings;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Release Elastic IPs with the full disassociate → reset-PTR → release pipeline.
 * Wraps {@link ElasticIPReleaseWorkflow#executeRelease(List, ElasticIPReleaseWorkflow.ProgressCallback, int)}.
 */
public class ElasticIpReleaseOperation
        implements Operation<ElasticIpReleaseOperation.Input, ReleaseResult> {

    public static class Input {
        public List<IpReleaseInfo> ips = List.of();
        public int ptrCheckDelaySeconds = 30;
        public boolean dryRun = false;
    }

    public static final String ATTR_PUBLIC_IP = "publicIp";
    public static final String ATTR_ALLOCATION = "allocation";
    public static final String ATTR_INSTANCE = "instance";
    public static final String ATTR_PTR = "ptr";
    public static final String ATTR_PHASE = "phase";

    private final ElasticIPReleaseWorkflow workflow;

    public ElasticIpReleaseOperation(ElasticIPReleaseWorkflow workflow) {
        this.workflow = workflow;
    }

    @Override
    public OperationMetadata getMetadata() {
        return OperationMetadata.builder()
                .title("Release Elastic IPs")
                .description("Disassociate, reset PTR and release selected Elastic IPs.")
                .category("aws")
                .icon(FontAwesomeSolid.TRASH_ALT)
                .danger(OperationMetadata.Danger.DESTRUCTIVE)
                .actionLabel("Release")
                .planLabel("Preview")
                .build();
    }

    @Override
    public List<Phase> getPhases() {
        return List.of(
                Phase.of("Disassociate", "Detach from instances", FontAwesomeSolid.UNLINK),
                Phase.of("Reset PTR", "Clear PTR records", FontAwesomeSolid.ERASER),
                Phase.of("Release", "Release Elastic IPs", FontAwesomeSolid.TRASH_ALT));
    }

    @Override
    public List<Target> getTargets(Input input) {
        if (input.ips == null || input.ips.isEmpty()) return List.of();
        List<Target> out = new ArrayList<>(input.ips.size());
        for (IpReleaseInfo ip : input.ips) {
            String subtitle = (ip.isAssociated ? "associated" : "free")
                    + (ip.hasPtrRecord ? " · has PTR" : "");
            Target t = Target.of(
                    ip.allocationId != null ? ip.allocationId : ip.publicIp,
                    ip.publicIp,
                    subtitle,
                    ip);
            t.putAttribute(ATTR_PUBLIC_IP, ip.publicIp != null ? ip.publicIp : "—");
            t.putAttribute(ATTR_ALLOCATION, ip.allocationId != null ? ip.allocationId : "—");
            t.putAttribute(ATTR_INSTANCE, ip.instanceId != null ? ip.instanceId : "—");
            t.putAttribute(ATTR_PTR, ip.hasPtrRecord
                    ? (ip.ptrValue != null && !ip.ptrValue.isBlank() ? ip.ptrValue : "(has PTR)")
                    : "—");
            t.putAttribute(ATTR_PHASE, "Pending");
            out.add(t);
        }
        return out;
    }

    @Override
    public boolean wantsLogInSplit() {
        return false;
    }

    @Override
    public Node buildTargetTable(ExecutionState state) {
        if (state == null) return null;
        TableView<Target> table = new TableView<>(state.getTargets());
        table.setColumnResizePolicy(TableView.UNCONSTRAINED_RESIZE_POLICY);
        table.setPlaceholder(new Label("No targets"));
        table.getStyleClass().addAll("live-target-table", "eip-release-target-table");

        TableColumn<Target, String> publicIp = attributeColumn("Public IP", ATTR_PUBLIC_IP);
        publicIp.setCellFactory(col -> CellFactories.copyableCell());
        publicIp.setPrefWidth(130);

        TableColumn<Target, String> allocation = attributeColumn("Allocation ID", ATTR_ALLOCATION);
        allocation.setCellFactory(col -> CellFactories.copyableCell());
        allocation.setPrefWidth(180);

        TableColumn<Target, String> instance = attributeColumn("Instance", ATTR_INSTANCE);
        instance.setCellFactory(col -> CellFactories.copyableCell());
        instance.setPrefWidth(150);

        TableColumn<Target, String> ptr = attributeColumn("PTR", ATTR_PTR);
        ptr.setCellFactory(col -> CellFactories.copyableCell());
        ptr.setPrefWidth(180);

        TableColumn<Target, String> phase = attributeColumn("Phase", ATTR_PHASE);
        phase.setPrefWidth(120);

        TableColumn<Target, Target.State> status = new TableColumn<>("Status");
        status.setCellValueFactory(c -> c.getValue().stateProperty());
        status.setCellFactory(col -> CellFactories.statusPillCell());
        status.setPrefWidth(110);

        table.getColumns().addAll(publicIp, allocation, instance, ptr, phase, status);
        return table;
    }

    @SuppressWarnings("unchecked")
    private static TableColumn<Target, String> attributeColumn(String title, String key) {
        TableColumn<Target, String> col = new TableColumn<>(title);
        col.setCellValueFactory(c -> {
            javafx.beans.binding.ObjectBinding<String> binding =
                    Bindings.valueAt(c.getValue().getAttributes(), key);
            return (javafx.beans.value.ObservableValue<String>) (javafx.beans.value.ObservableValue<?>) binding;
        });
        return col;
    }

    @Override
    public Plan plan(Input input, JobContext ctx) {
        int n = input.ips == null ? 0 : input.ips.size();
        Plan.Builder b = Plan.builder()
                .summary("Release " + n + " Elastic IP(s)")
                .estimatedTime(Duration.ofSeconds(Math.max(10, n * 6L)));
        b.addWarning("Permanent — released IPs cannot be recovered");
        if (n > 20) b.addWarning("Large batch (" + n + ") — consider splitting");

        // Use the workflow's own analyzer when possible to surface real issues.
        try {
            PreReleaseAnalysis analysis = workflow.analyzeForRelease(
                    toAllocations(input.ips));
            if (analysis != null) {
                if (analysis.associatedCount > 0) {
                    b.addWarning(analysis.associatedCount + " IP(s) are currently associated and will be disassociated first");
                }
                if (analysis.withPtrCount > 0) {
                    b.addWarning(analysis.withPtrCount + " IP(s) have PTR records that will be reset before release");
                }
            }
        } catch (Exception ignored) {}

        if (input.ips != null) {
            for (IpReleaseInfo ip : input.ips) {
                b.addItem("Release " + ip.publicIp + " (" + ip.allocationId + ")"
                        + (ip.isAssociated ? " [associated]" : "")
                        + (ip.hasPtrRecord ? " [has PTR]" : ""));
            }
        }
        return b.build();
    }

    /**
     * The workflow's analyzer accepts {@code IpAllocation}s, not {@code IpReleaseInfo}s —
     * only convert if both types are available. If this proves awkward we can add a
     * direct overload on the workflow; for now, return an empty list which causes
     * {@link #plan} to skip the pre-analysis warnings rather than crash.
     */
    private List<com.agency.mtacontrol.model.IpAllocation> toAllocations(List<IpReleaseInfo> ips) {
        return List.of();
    }

    @Override
    public ReleaseResult execute(Input input, JobContext ctx) throws Exception {
        ExecutionState s = ctx.getState();
        s.setCurrentPhase(0);
        long startedAt = System.currentTimeMillis();

        if (input.dryRun) {
            ReleaseResult dr = executeDryRun(input, s, ctx);
            writeOperationAudit(input, dr, startedAt, true);
            return dr;
        }

        ElasticIPReleaseWorkflow.ProgressCallback bridge = (message, current, total) -> {
            if (total > 0) s.pushProgress(current, total);
            String lower = message.toLowerCase();
            boolean isError = lower.contains("failed") || lower.startsWith("error");
            boolean isBenign = lower.contains("skipped") || lower.contains("no ptr")
                    || lower.contains("external ptr");
            if (isError) s.logError(message);
            else s.logInfo(message);

            String phaseLabel = null;
            if (lower.startsWith("disassociating") || lower.startsWith("failed to disassociate")) {
                s.setCurrentPhase(0); phaseLabel = "Disassociating";
            } else if (lower.startsWith("disassociated")) {
                s.setCurrentPhase(1); phaseLabel = "Disassociated";
            } else if (lower.startsWith("resetting ptr") || lower.startsWith("ptr reset")) {
                s.setCurrentPhase(1); phaseLabel = "Reset PTR";
            } else if (lower.startsWith("releasing")) {
                s.setCurrentPhase(2); phaseLabel = "Releasing";
            } else if (lower.startsWith("released")) {
                s.setCurrentPhase(2); phaseLabel = "Released";
            } else if (lower.startsWith("failed to release")) {
                s.setCurrentPhase(2); phaseLabel = "Failed";
            } else if (lower.contains("disassoc")) {
                s.setCurrentPhase(0);
            } else if (lower.contains("ptr") || lower.contains("reset")) {
                s.setCurrentPhase(1);
            } else if (lower.contains("releas")) {
                s.setCurrentPhase(2);
            }

            if (input.ips != null) {
                for (IpReleaseInfo ip : input.ips) {
                    String id = ip.allocationId;
                    String pub = ip.publicIp;
                    boolean matches = (id != null && message.contains(id))
                            || (pub != null && message.contains(pub));
                    if (!matches) continue;
                    Target t = s.findTarget(id != null ? id : pub);
                    if (t == null) continue;
                    if (phaseLabel != null) t.putAttribute(ATTR_PHASE, phaseLabel);
                    if (lower.startsWith("released ")) {
                        t.putAttribute(ATTR_PHASE, "Released");
                        t.markSuccess("released");
                    } else if (isError) {
                        t.putAttribute(ATTR_PHASE, "Failed");
                        t.markFailed(message);
                    } else if (isBenign) {
                        t.markRunning(message);
                    } else {
                        t.markRunning(message);
                    }
                }
            }
        };

        // Cooperation hook — blocks on pause, throws on cancel. Called before
        // each per-IP action by the workflow so pause is responsive.
        Runnable coop = () -> { ctx.awaitResume(); ctx.checkCancelled(); };
        ReleaseResult r = workflow.executeRelease(input.ips, bridge, input.ptrCheckDelaySeconds, coop);

        s.setCurrentPhase(2);
        if (r != null) {
            if (input.ips != null) {
                for (IpReleaseInfo ip : input.ips) {
                    Target t = s.findTarget(ip.allocationId != null ? ip.allocationId : ip.publicIp);
                    if (t == null) continue;
                    if (ip.released) {
                        if (t.getState() != Target.State.SUCCESS) t.markSuccess("released");
                        // Increment the runner-view counter pill so the dialog's
                        // "0 ✓ · 0 ✗" stops contradicting the footer's "Released: N/M".
                        s.incrementSuccess();
                    } else if (ip.error != null) {
                        t.markFailed(ip.error);
                        s.incrementFailed();
                    } else if (t.getState() == Target.State.QUEUED || t.getState() == Target.State.RUNNING) {
                        t.markFailed("not released");
                        s.incrementFailed();
                    }
                }
            }
            s.logSuccess("Released: " + r.releasedCount + " / " + r.totalProcessed
                    + (r.failedCount > 0 ? " (" + r.failedCount + " failed)" : ""));
            if (r.errors != null) {
                for (String err : r.errors) s.logError(err);
            }
        } else if (input.ips != null) {
            // Workflow threw before returning a result (e.g. UnknownHostException
            // mid-Disassociate). Mark all still-queued/running targets as failed
            // so the table doesn't leave 20 rows stuck on "Reset PTR" / RUNNING.
            for (IpReleaseInfo ip : input.ips) {
                Target t = s.findTarget(ip.allocationId != null ? ip.allocationId : ip.publicIp);
                if (t == null) continue;
                Target.State st = t.getState();
                if (st == Target.State.QUEUED || st == Target.State.RUNNING) {
                    t.markFailed("Workflow aborted before completion");
                    s.incrementFailed();
                }
            }
        }
        writeOperationAudit(input, r, startedAt, false);
        return r;
    }

    /** Record the release in {@link com.agency.mtacontrol.service.OperationAuditLog} so it
     *  shows up in the team activity feed and is queryable by resource (IP / allocation).
     *  Populates targetIps with public IPs and targetServers with instance IDs. */
    private void writeOperationAudit(Input input, ReleaseResult r, long startedAt, boolean dryRun) {
        try {
            java.util.List<String> ips = new java.util.ArrayList<>();
            java.util.Set<String> instances = new java.util.LinkedHashSet<>();
            java.util.List<String> allocs = new java.util.ArrayList<>();
            if (input.ips != null) {
                for (IpReleaseInfo ip : input.ips) {
                    if (ip.publicIp != null) ips.add(ip.publicIp);
                    if (ip.allocationId != null) allocs.add(ip.allocationId);
                    if (ip.instanceId != null && !ip.instanceId.isBlank()) instances.add(ip.instanceId);
                }
            }
            long duration = System.currentTimeMillis() - startedAt;
            String status = r == null ? "FAILURE"
                    : (r.failedCount > 0 && r.releasedCount == 0) ? "FAILURE"
                    : (r.failedCount > 0) ? "PARTIAL"
                    : "SUCCESS";
            String result = r == null ? "no result"
                    : (dryRun ? "[dry-run] would release " : "Released ")
                            + r.releasedCount + "/" + r.totalProcessed
                            + (r.failedCount > 0 ? " (" + r.failedCount + " failed)" : "");
            java.util.Map<String, Object> params = new java.util.HashMap<>();
            params.put("ptrCheckDelaySeconds", input.ptrCheckDelaySeconds);
            params.put("dryRun", dryRun);
            params.put("allocations", allocs);
            com.agency.mtacontrol.service.OperationAuditLog.getInstance().log(
                    dryRun ? "Release Elastic IPs (dry-run)" : "Release Elastic IPs",
                    "Release " + (input.ips == null ? 0 : input.ips.size()) + " EIP(s)",
                    status, duration,
                    new java.util.ArrayList<>(instances),
                    ips, params, result,
                    r != null ? r.errors : null);
        } catch (Exception ignored) { /* audit must not break the operation */ }
    }

    @Override
    public String renderSummary(ReleaseResult result) {
        if (result == null) return "Release complete";
        return "Released " + result.releasedCount + " / " + result.totalProcessed
                + (result.failedCount > 0 ? " — " + result.failedCount + " failed" : "");
    }

    private ReleaseResult executeDryRun(Input input, ExecutionState s, JobContext ctx) throws InterruptedException {
        ReleaseResult r = new ReleaseResult();
        int total = input.ips == null ? 0 : input.ips.size();
        r.totalProcessed = total;
        s.logWarn("DRY RUN — no AWS changes will be made");

        s.setCurrentPhase(0);
        for (int i = 0; i < total; i++) {
            ctx.awaitResume(); ctx.checkCancelled();
            IpReleaseInfo ip = input.ips.get(i);
            Target t = s.findTarget(ip.allocationId != null ? ip.allocationId : ip.publicIp);
            if (t != null) {
                t.putAttribute(ATTR_PHASE, "Disassociating");
                t.markRunning("disassociate (dry-run)");
            }
            s.logInfo("[dry-run] Would disassociate " + ip.publicIp);
            Thread.sleep(80);
            if (ip.isAssociated) r.disassociatedCount++;
        }

        s.setCurrentPhase(1);
        for (IpReleaseInfo ip : input.ips) {
            ctx.awaitResume(); ctx.checkCancelled();
            Target t = s.findTarget(ip.allocationId != null ? ip.allocationId : ip.publicIp);
            if (t != null) {
                t.putAttribute(ATTR_PHASE, "Reset PTR");
                t.markRunning("reset PTR (dry-run)");
            }
            s.logInfo("[dry-run] Would reset PTR for " + ip.publicIp);
            Thread.sleep(80);
            if (ip.hasPtrRecord) r.ptrClearedCount++;
        }
        if (input.ptrCheckDelaySeconds > 0) {
            s.logInfo("[dry-run] Would wait " + input.ptrCheckDelaySeconds + "s for PTR propagation");
        }

        s.setCurrentPhase(2);
        for (IpReleaseInfo ip : input.ips) {
            ctx.awaitResume(); ctx.checkCancelled();
            Target t = s.findTarget(ip.allocationId != null ? ip.allocationId : ip.publicIp);
            s.logInfo("[dry-run] Would release " + ip.publicIp);
            Thread.sleep(80);
            if (t != null) {
                t.putAttribute(ATTR_PHASE, "Released");
                t.markSuccess("would release");
            }
            r.releasedCount++;
        }
        s.logSuccess("Dry run complete: " + r.releasedCount + "/" + r.totalProcessed + " IPs would be released");
        return r;
    }
}
