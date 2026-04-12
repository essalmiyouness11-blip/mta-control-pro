package com.agency.mtacontrol.service.operation.impl;

import com.agency.mtacontrol.service.job.JobContext;
import com.agency.mtacontrol.service.operation.ExecutionState;
import com.agency.mtacontrol.service.operation.Operation;
import com.agency.mtacontrol.service.operation.OperationMetadata;
import com.agency.mtacontrol.service.operation.Phase;
import com.agency.mtacontrol.service.operation.Plan;
import com.agency.mtacontrol.service.operation.Target;
import com.agency.mtacontrol.workflow.PTRManagementWorkflow;
import com.agency.mtacontrol.workflow.PTRManagementWorkflow.PTRResetResult;
import com.agency.mtacontrol.workflow.PTRManagementWorkflow.PTRSetResult;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Unified PTR record management operation — SET or RESET via a variant enum,
 * mirroring the patterns used by {@link BulkIpManagementOperation} and
 * {@link BulkInstanceStateOperation}.
 */
public class PtrManagementOperation
        implements Operation<PtrManagementOperation.Input, Object> {

    public enum Variant {
        SET_PTR("Set PTR records", "Configure PTR records on selected Elastic IPs",
                OperationMetadata.Danger.NORMAL, FontAwesomeSolid.EDIT),
        RESET_PTR("Reset PTR records", "Clear PTR records on selected Elastic IPs",
                OperationMetadata.Danger.NORMAL, FontAwesomeSolid.ERASER);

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
        /** For RESET_PTR: list of allocation IDs. */
        public List<String> allocationIds = List.of();
        /** For SET_PTR: allocationId -> hostname mapping. */
        public Map<String, String> ptrMappings = Map.of();
        /** Label per allocation id for display. */
        public Map<String, String> labelsByAllocationId = Map.of();

        /** RESET_PTR: verify PTR removal after reset. */
        public boolean verifyRemoval = true;
        public int verificationAttempts = 5;
        public int verificationDelaySeconds = 10;
    }

    private final PTRManagementWorkflow workflow;
    private final Variant variant;

    public PtrManagementOperation(PTRManagementWorkflow workflow, Variant variant) {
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
            case SET_PTR -> List.of(
                    Phase.of("Configure PTR", FontAwesomeSolid.EDIT));
            case RESET_PTR -> List.of(
                    Phase.of("Reset PTR", FontAwesomeSolid.ERASER),
                    Phase.of("Verify", FontAwesomeSolid.CHECK_DOUBLE));
        };
    }

    @Override
    public List<Target> getTargets(Input input) {
        List<String> ids = variant == Variant.SET_PTR
                ? List.copyOf(input.ptrMappings.keySet())
                : input.allocationIds;
        if (ids == null || ids.isEmpty()) return List.of();
        return ids.stream()
                .map(id -> {
                    String label = input.labelsByAllocationId.getOrDefault(id, id);
                    String subtitle = variant == Variant.SET_PTR
                            ? input.ptrMappings.get(id)
                            : variant.name();
                    return Target.of(id, label, subtitle, id);
                })
                .collect(Collectors.toList());
    }

    @Override
    public Plan plan(Input input, JobContext ctx) {
        int n = variant == Variant.SET_PTR ? input.ptrMappings.size() : input.allocationIds.size();
        Plan.Builder b = Plan.builder()
                .summary(variant.title + " on " + n + " Elastic IP(s)")
                .estimatedTime(Duration.ofSeconds(Math.max(5, n * 2L)));
        if (n > 50) b.addWarning("Large batch (" + n + ") — consider splitting");
        if (variant == Variant.SET_PTR) {
            for (Map.Entry<String, String> e : input.ptrMappings.entrySet()) {
                String label = input.labelsByAllocationId.getOrDefault(e.getKey(), e.getKey());
                b.addItem("Set " + label + " → " + e.getValue());
            }
        } else {
            for (String id : input.allocationIds) {
                String label = input.labelsByAllocationId.getOrDefault(id, id);
                b.addItem("Reset PTR on " + label);
            }
        }
        return b.build();
    }

    @Override
    public Object execute(Input input, JobContext ctx) throws Exception {
        ExecutionState s = ctx.getState();
        PTRManagementWorkflow.ProgressCallback bridge = (message, current, total) -> {
            if (total > 0) s.pushProgress(current, total);
            s.logInfo(message);
            List<String> ids = variant == Variant.SET_PTR
                    ? List.copyOf(input.ptrMappings.keySet())
                    : input.allocationIds;
            for (String id : ids) {
                if (id != null && message.contains(id)) {
                    Target t = s.findTarget(id);
                    if (t != null) {
                        String lower = message.toLowerCase();
                        if (lower.contains("success") || lower.contains("set")
                                || lower.contains("reset") || lower.contains("verified")) {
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

        switch (variant) {
            case SET_PTR -> {
                s.setCurrentPhase(0);
                PTRSetResult r = workflow.setPtrRecords(input.ptrMappings, bridge);
                applySetResult(s, r);
                return r;
            }
            case RESET_PTR -> {
                s.setCurrentPhase(0);
                PTRResetResult r = workflow.resetPtrRecords(
                        input.allocationIds,
                        input.verifyRemoval,
                        input.verificationAttempts,
                        input.verificationDelaySeconds,
                        bridge);
                if (input.verifyRemoval) s.setCurrentPhase(1);
                applyResetResult(s, r, input.allocationIds);
                return r;
            }
        }
        return null;
    }

    private void applySetResult(ExecutionState s, PTRSetResult r) {
        if (r == null) return;
        if (r.successfulIps != null) {
            for (String id : r.successfulIps) {
                Target t = s.findTarget(id);
                if (t != null && t.getState() != Target.State.SUCCESS) t.markSuccess("PTR set");
            }
        }
        if (r.failedIps != null) {
            for (Map.Entry<String, String> e : r.failedIps.entrySet()) {
                Target t = s.findTarget(e.getKey());
                if (t != null) t.markFailed(e.getValue());
            }
        }
        s.logSuccess("Set PTR: " + r.successCount + " / " + r.totalIps
                + (r.failedCount > 0 ? " (" + r.failedCount + " failed)" : ""));
    }

    private void applyResetResult(ExecutionState s, PTRResetResult r, List<String> allocationIds) {
        if (r == null) return;
        // Mark still-queued/running as success if the overall reset succeeded.
        for (String id : allocationIds) {
            Target t = s.findTarget(id);
            if (t == null) continue;
            if (t.getState() == Target.State.QUEUED || t.getState() == Target.State.RUNNING) {
                if (r.resetSuccess) t.markSuccess("PTR reset");
                else t.markFailed(r.resetMessage != null ? r.resetMessage : "Reset failed");
            }
        }
        if (r.pendingAllocationIds != null) {
            for (String id : r.pendingAllocationIds) {
                Target t = s.findTarget(id);
                if (t != null) t.markFailed("Verification still pending after "
                        + r.verificationAttempts + " attempts");
            }
        }
        s.logSuccess("Reset: " + r.resetCount + " / " + r.totalIps
                + (r.verifiedCount > 0 ? ", verified " + r.verifiedCount : "")
                + (r.pendingCount > 0 ? ", pending " + r.pendingCount : ""));
    }

    @Override
    public String renderSummary(Object result) {
        if (result == null) return variant.title + " complete";
        if (result instanceof PTRSetResult r)
            return "Set PTR: " + r.successCount + " / " + r.totalIps;
        if (result instanceof PTRResetResult r)
            return "Reset: " + r.resetCount + " / " + r.totalIps
                    + (r.verifiedCount > 0 ? " (verified " + r.verifiedCount + ")" : "");
        return variant.title + " complete";
    }
}
