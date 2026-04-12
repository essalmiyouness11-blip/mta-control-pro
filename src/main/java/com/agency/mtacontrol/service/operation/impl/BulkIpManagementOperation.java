package com.agency.mtacontrol.service.operation.impl;

import com.agency.mtacontrol.service.job.JobContext;
import com.agency.mtacontrol.service.operation.ExecutionState;
import com.agency.mtacontrol.service.operation.Operation;
import com.agency.mtacontrol.service.operation.OperationMetadata;
import com.agency.mtacontrol.service.operation.Phase;
import com.agency.mtacontrol.service.operation.Plan;
import com.agency.mtacontrol.service.operation.Target;
import com.agency.mtacontrol.workflow.BulkIPManagementWorkflow;
import com.agency.mtacontrol.workflow.BulkIPManagementWorkflow.DisassociationOperationResult;
import com.agency.mtacontrol.workflow.BulkIPManagementWorkflow.PTRFilterResult;
import com.agency.mtacontrol.workflow.BulkIPManagementWorkflow.PTROperationResult;
import com.agency.mtacontrol.workflow.BulkIPManagementWorkflow.ReleaseOperationResult;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;

import java.time.Duration;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Unified bulk Elastic IP operation. Replaces the ad-hoc async blocks in
 * {@code BulkIPManagementDialog} for all five variants (reset PTR,
 * disassociate, release with RDNS, release without RDNS, filter by PTR).
 *
 * <p>One class with a variant enum is cleaner than five separate classes
 * because the input schema and target list are identical — only the
 * {@code execute()} dispatch differs.
 */
public class BulkIpManagementOperation
        implements Operation<BulkIpManagementOperation.Input, Object> {

    public enum Variant {
        RESET_PTR("Reset PTR records", "Clear PTR records on selected Elastic IPs",
                OperationMetadata.Danger.NORMAL, FontAwesomeSolid.ERASER),
        DISASSOCIATE("Disassociate IPs", "Detach Elastic IPs from their instances",
                OperationMetadata.Danger.CAUTION, FontAwesomeSolid.UNLINK),
        RELEASE_WITH_RDNS("Release IPs (RDNS verified)", "Reset PTR then release selected Elastic IPs",
                OperationMetadata.Danger.DESTRUCTIVE, FontAwesomeSolid.TRASH_ALT),
        RELEASE_NO_RDNS("Release IPs (no RDNS)", "Release selected Elastic IPs without resetting PTR",
                OperationMetadata.Danger.DESTRUCTIVE, FontAwesomeSolid.TRASH),
        FILTER_BY_PTR("Filter by PTR presence", "Partition selected IPs into with-PTR / without-PTR",
                OperationMetadata.Danger.SAFE, FontAwesomeSolid.FILTER);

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

    /** Input bundle for any variant — extra fields ignored where not applicable. */
    public static class Input {
        public List<String> allocationIds = List.of();
        public List<String> associationIds = List.of(); // used by DISASSOCIATE
        /** Display label for each allocation — used to populate Target.label. */
        public java.util.Map<String, String> labelsByAllocationId = java.util.Map.of();

        // PTR options (RESET_PTR + RELEASE_WITH_RDNS)
        public boolean verifyPtr = true;
        public int maxVerifyAttempts = 5;
        public int verifyDelaySeconds = 10;
    }

    private final BulkIPManagementWorkflow workflow;
    private final Variant variant;

    public BulkIpManagementOperation(BulkIPManagementWorkflow workflow, Variant variant) {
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
                .actionLabel(variant == Variant.FILTER_BY_PTR ? "Run Filter" : variant.title)
                .build();
    }

    @Override
    public List<Phase> getPhases() {
        return switch (variant) {
            case RESET_PTR -> List.of(
                    Phase.of("Reset PTR", FontAwesomeSolid.ERASER),
                    Phase.of("Verify", FontAwesomeSolid.CHECK_DOUBLE));
            case DISASSOCIATE -> List.of(
                    Phase.of("Disassociate", FontAwesomeSolid.UNLINK));
            case RELEASE_WITH_RDNS -> List.of(
                    Phase.of("Reset PTR", FontAwesomeSolid.ERASER),
                    Phase.of("Release", FontAwesomeSolid.TRASH_ALT),
                    Phase.of("Verify", FontAwesomeSolid.CHECK_DOUBLE));
            case RELEASE_NO_RDNS -> List.of(
                    Phase.of("Release", FontAwesomeSolid.TRASH));
            case FILTER_BY_PTR -> List.of(
                    Phase.of("Query PTR", FontAwesomeSolid.SEARCH));
        };
    }

    @Override
    public List<Target> getTargets(Input input) {
        if (input.allocationIds == null || input.allocationIds.isEmpty()) return List.of();
        return input.allocationIds.stream()
                .map(id -> Target.of(id,
                        input.labelsByAllocationId.getOrDefault(id, id),
                        variant.name(),
                        id))
                .collect(Collectors.toList());
    }

    @Override
    public Plan plan(Input input, JobContext ctx) {
        int n = input.allocationIds.size();
        Plan.Builder b = Plan.builder()
                .summary(variant.title + " on " + n + " Elastic IP(s)")
                .estimatedTime(Duration.ofSeconds(Math.max(5, n * 3L)));
        if (variant == Variant.RELEASE_WITH_RDNS || variant == Variant.RELEASE_NO_RDNS) {
            b.addWarning("IPs are permanently released — can't be undone");
        }
        if (n > 50) b.addWarning("Large batch (" + n + ") — consider splitting");
        for (String id : input.allocationIds) {
            String label = input.labelsByAllocationId.getOrDefault(id, id);
            b.addItem(variant.title + " → " + label);
        }
        return b.build();
    }

    @Override
    public Object execute(Input input, JobContext ctx) throws Exception {
        ExecutionState s = ctx.getState();
        BulkIPManagementWorkflow.ProgressCallback progressBridge = (message, current, total) -> {
            if (total > 0) s.pushProgress(current, total);
            s.logInfo(message);
            // Best-effort target correlation — if the progress message contains
            // a target's allocation id, mark that target as running/success/failed.
            for (String id : input.allocationIds) {
                if (id != null && message.contains(id)) {
                    Target t = s.findTarget(id);
                    if (t != null) {
                        String lower = message.toLowerCase();
                        if (lower.contains("success") || lower.contains("released")
                                || lower.contains("reset") || lower.contains("disassociated")) {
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
            case RESET_PTR -> {
                s.setCurrentPhase(0);
                PTROperationResult r = workflow.resetPtrRecords(
                        input.allocationIds, input.verifyPtr,
                        input.maxVerifyAttempts, input.verifyDelaySeconds, progressBridge);
                s.setCurrentPhase(1);
                s.logSuccess("Reset: " + r.resetCount + " / " + r.totalIps);
                // Any target still RUNNING gets marked SUCCESS optimistically;
                // the workflow callback may not emit per-id messages.
                markRemainingSuccess(s, input.allocationIds);
                return r;
            }
            case DISASSOCIATE -> {
                s.setCurrentPhase(0);
                DisassociationOperationResult r = workflow.disassociateIps(
                        input.associationIds.isEmpty() ? input.allocationIds : input.associationIds,
                        progressBridge);
                s.logSuccess("Disassociated: " + r.disassociatedCount + " / " + r.totalIps);
                markRemainingSuccess(s, input.allocationIds);
                return r;
            }
            case RELEASE_WITH_RDNS -> {
                s.setCurrentPhase(0);
                ReleaseOperationResult r = workflow.releaseIpsWithRDNS(
                        input.allocationIds, input.verifyPtr,
                        input.maxVerifyAttempts, input.verifyDelaySeconds, progressBridge);
                s.setCurrentPhase(1);
                s.logSuccess("Released: " + r.releasedCount + " / " + r.totalIps);
                s.setCurrentPhase(2);
                markRemainingSuccess(s, input.allocationIds);
                return r;
            }
            case RELEASE_NO_RDNS -> {
                s.setCurrentPhase(0);
                ReleaseOperationResult r = workflow.releaseIpsWithoutRDNS(input.allocationIds, progressBridge);
                s.logSuccess("Released: " + r.releasedCount + " / " + r.totalIps);
                markRemainingSuccess(s, input.allocationIds);
                return r;
            }
            case FILTER_BY_PTR -> {
                s.setCurrentPhase(0);
                PTRFilterResult r = workflow.filterByPtrPresence(input.allocationIds);
                s.logSuccess("With PTR: " + (r.ipsWithPtr != null ? r.ipsWithPtr.size() : 0)
                        + "; Without PTR: " + (r.ipsWithoutPtr != null ? r.ipsWithoutPtr.size() : 0));
                // Mark the partition directly on targets.
                if (r.ipsWithPtr != null) {
                    for (String id : r.ipsWithPtr) {
                        Target t = s.findTarget(id);
                        if (t != null) t.markSuccess("has PTR");
                    }
                }
                if (r.ipsWithoutPtr != null) {
                    for (String id : r.ipsWithoutPtr) {
                        Target t = s.findTarget(id);
                        if (t != null) t.markSkipped("no PTR");
                    }
                }
                return r;
            }
        }
        return null;
    }

    private void markRemainingSuccess(ExecutionState s, List<String> ids) {
        for (String id : ids) {
            Target t = s.findTarget(id);
            if (t != null && t.getState() == Target.State.QUEUED) {
                t.markSuccess("done");
            } else if (t != null && t.getState() == Target.State.RUNNING) {
                t.markSuccess(t.getMessage());
            }
        }
    }

    @Override
    public String renderSummary(Object result) {
        if (result == null) return variant.title + " complete";
        if (result instanceof PTROperationResult r)
            return "Reset PTR: " + r.resetCount + " / " + r.totalIps;
        if (result instanceof DisassociationOperationResult r)
            return "Disassociated: " + r.disassociatedCount + " / " + r.totalIps;
        if (result instanceof ReleaseOperationResult r)
            return "Released: " + r.releasedCount + " / " + r.totalIps;
        if (result instanceof PTRFilterResult r)
            return "With PTR: " + (r.ipsWithPtr != null ? r.ipsWithPtr.size() : 0)
                    + " / Without PTR: " + (r.ipsWithoutPtr != null ? r.ipsWithoutPtr.size() : 0);
        return variant.title + " complete";
    }
}
