package com.agency.mtacontrol.service.operation.impl;

import com.agency.mtacontrol.service.job.JobContext;
import com.agency.mtacontrol.service.operation.ExecutionState;
import com.agency.mtacontrol.service.operation.Operation;
import com.agency.mtacontrol.service.operation.OperationMetadata;
import com.agency.mtacontrol.service.operation.Phase;
import com.agency.mtacontrol.service.operation.Plan;
import com.agency.mtacontrol.service.operation.Target;
import com.agency.mtacontrol.workflow.BulkInstanceManagementWorkflow;
import com.agency.mtacontrol.workflow.BulkInstanceManagementWorkflow.InstanceOperationResult;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Unified bulk EC2 instance state operation — one class with a variant
 * enum covers all four state transitions (start / stop / reboot / terminate).
 * Mirrors the pattern used by {@link BulkIpManagementOperation}.
 */
public class BulkInstanceStateOperation
        implements Operation<BulkInstanceStateOperation.Input, InstanceOperationResult> {

    public enum Variant {
        START("Start instances", "Start selected EC2 instances",
                OperationMetadata.Danger.NORMAL, FontAwesomeSolid.PLAY),
        STOP("Stop instances", "Stop selected EC2 instances",
                OperationMetadata.Danger.CAUTION, FontAwesomeSolid.STOP),
        REBOOT("Reboot instances", "Reboot selected EC2 instances",
                OperationMetadata.Danger.CAUTION, FontAwesomeSolid.REDO),
        TERMINATE("Terminate instances", "Permanently terminate selected EC2 instances",
                OperationMetadata.Danger.DESTRUCTIVE, FontAwesomeSolid.TRASH);

        public final String title;
        public final String description;
        public final OperationMetadata.Danger danger;
        public final FontAwesomeSolid icon;

        Variant(String title, String description, OperationMetadata.Danger danger, FontAwesomeSolid icon) {
            this.title = title;
            this.description = description;
            this.danger = danger;
            this.icon = icon;
        }
    }

    public static class Input {
        public List<String> instanceIds = List.of();
        /** Display label per instance id (usually Name tag or Name → IP). */
        public Map<String, String> labelsByInstanceId = Map.of();
        /** Optional force flag — only wired through for STOP via parallel variants in the future. */
        public boolean force = false;
    }

    private final BulkInstanceManagementWorkflow workflow;
    private final Variant variant;

    public BulkInstanceStateOperation(BulkInstanceManagementWorkflow workflow, Variant variant) {
        this.workflow = workflow;
        this.variant = variant;
    }

    @Override
    public OperationMetadata getMetadata() {
        return OperationMetadata.builder()
                .title(variant.title)
                .description(variant.description)
                .category("aws")
                .icon(variant.icon)
                .danger(variant.danger)
                .actionLabel(variant.title)
                .build();
    }

    @Override
    public List<Phase> getPhases() {
        return switch (variant) {
            case START -> List.of(Phase.of("Start", FontAwesomeSolid.PLAY));
            case STOP -> List.of(Phase.of("Stop", FontAwesomeSolid.STOP));
            case REBOOT -> List.of(Phase.of("Reboot", FontAwesomeSolid.REDO));
            case TERMINATE -> List.of(
                    Phase.of("Terminate", FontAwesomeSolid.TRASH),
                    Phase.of("Verify", FontAwesomeSolid.CHECK_DOUBLE));
        };
    }

    @Override
    public List<Target> getTargets(Input input) {
        if (input.instanceIds == null || input.instanceIds.isEmpty()) return List.of();
        return input.instanceIds.stream()
                .map(id -> Target.of(id,
                        input.labelsByInstanceId.getOrDefault(id, id),
                        variant.name(),
                        id))
                .collect(Collectors.toList());
    }

    @Override
    public Plan plan(Input input, JobContext ctx) {
        int n = input.instanceIds == null ? 0 : input.instanceIds.size();
        Plan.Builder b = Plan.builder()
                .summary(variant.title + " on " + n + " instance(s)")
                .estimatedTime(Duration.ofSeconds(Math.max(5, n * 4L)));
        if (variant == Variant.TERMINATE) {
            b.addWarning("TERMINATE is permanent — terminated instances cannot be recovered");
        }
        if (variant == Variant.STOP || variant == Variant.REBOOT) {
            b.addWarning(variant.title + " will interrupt running workloads on these instances");
        }
        if (n > 50) b.addWarning("Large batch (" + n + ") — consider splitting");
        if (input.instanceIds != null) {
            for (String id : input.instanceIds) {
                String label = input.labelsByInstanceId.getOrDefault(id, id);
                b.addItem(variant.title + " → " + label + " (" + id + ")");
            }
        }
        return b.build();
    }

    @Override
    public InstanceOperationResult execute(Input input, JobContext ctx) throws Exception {
        ExecutionState s = ctx.getState();
        s.setCurrentPhase(0);
        long startedAt = System.currentTimeMillis();

        BulkInstanceManagementWorkflow.ProgressCallback progressBridge = (message, current, total) -> {
            try { ctx.awaitResume(); ctx.checkCancelled(); }
            catch (com.agency.mtacontrol.service.job.CancelledException ce) { throw ce; }
            if (total > 0) s.pushProgress(current, total);
            s.logInfo(message);
            if (input.instanceIds == null) return;
            for (String id : input.instanceIds) {
                if (id != null && message.contains(id)) {
                    Target t = s.findTarget(id);
                    if (t != null) {
                        String lower = message.toLowerCase();
                        if (lower.contains("success") || lower.contains("started")
                                || lower.contains("stopped") || lower.contains("rebooted")
                                || lower.contains("terminated")) {
                            t.markSuccess(message);
                        } else if (lower.contains("fail") || lower.contains("error")) {
                            t.markFailed(message);
                        } else {
                            t.markRunning(message);
                        }
                    }
                }
            }
        };

        InstanceOperationResult r = switch (variant) {
            case START -> workflow.startInstances(input.instanceIds, progressBridge);
            case STOP -> workflow.stopInstances(input.instanceIds, input.force, progressBridge);
            case REBOOT -> workflow.rebootInstances(input.instanceIds, progressBridge);
            case TERMINATE -> workflow.terminateInstances(input.instanceIds, progressBridge);
        };

        if (variant == Variant.TERMINATE) {
            s.setCurrentPhase(1);
        }

        if (r != null) {
            s.logSuccess(variant.title + ": " + r.successCount + " / " + r.totalInstances
                    + (r.failedCount > 0 ? " (" + r.failedCount + " failed)" : ""));
        }
        markRemaining(s, input.instanceIds, r);
        writeOperationAudit(input, r, startedAt);
        return r;
    }

    /** Record instance state change (terminate/stop/start/reboot) in OperationAuditLog
     *  with target instance IDs so the team dashboard and resource drill-down can find it. */
    private void writeOperationAudit(Input input, InstanceOperationResult r, long startedAt) {
        try {
            java.util.List<String> instances = input != null && input.instanceIds != null
                    ? new java.util.ArrayList<>(input.instanceIds) : new java.util.ArrayList<>();
            long duration = System.currentTimeMillis() - startedAt;
            String status = r == null ? "FAILURE"
                    : (r.successCount == 0 && r.failedCount > 0) ? "FAILURE"
                    : (r.failedCount > 0) ? "PARTIAL"
                    : "SUCCESS";
            String summary = r == null ? "no result"
                    : variant.title + " " + r.successCount + "/" + r.totalInstances
                            + (r.failedCount > 0 ? " (" + r.failedCount + " failed)" : "");
            java.util.Map<String, Object> params = new java.util.HashMap<>();
            params.put("variant", variant.name());
            if (input != null) params.put("force", input.force);
            com.agency.mtacontrol.service.OperationAuditLog.getInstance().log(
                    "EC2 " + variant.title,
                    variant.title + " " + instances.size() + " instance(s)",
                    status, duration,
                    instances, null, params, summary, null);
        } catch (Exception ignored) { /* audit must not break op */ }
    }

    private void markRemaining(ExecutionState s, List<String> ids, InstanceOperationResult r) {
        if (ids == null) return;
        boolean success = r != null && r.success;
        for (String id : ids) {
            Target t = s.findTarget(id);
            if (t == null) continue;
            if (t.getState() == Target.State.QUEUED || t.getState() == Target.State.RUNNING) {
                if (success) t.markSuccess("done");
                else t.markFailed(r != null && r.message != null ? r.message : "Operation reported failure");
            }
        }
    }

    @Override
    public String renderSummary(InstanceOperationResult result) {
        if (result == null) return variant.title + " complete";
        return variant.title + ": " + result.successCount + " / " + result.totalInstances
                + (result.failedCount > 0 ? " (" + result.failedCount + " failed)" : "");
    }
}
