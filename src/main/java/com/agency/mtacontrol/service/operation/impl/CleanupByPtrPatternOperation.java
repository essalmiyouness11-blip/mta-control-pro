package com.agency.mtacontrol.service.operation.impl;

import com.agency.mtacontrol.service.job.JobContext;
import com.agency.mtacontrol.service.operation.ExecutionState;
import com.agency.mtacontrol.service.operation.Operation;
import com.agency.mtacontrol.service.operation.OperationMetadata;
import com.agency.mtacontrol.service.operation.Phase;
import com.agency.mtacontrol.service.operation.Plan;
import com.agency.mtacontrol.service.operation.Target;
import com.agency.mtacontrol.workflow.IPCleanupWorkflow;
import com.agency.mtacontrol.workflow.IPCleanupWorkflow.CleanupResult;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;

import java.time.Duration;
import java.util.List;

/**
 * Release Elastic IPs whose PTR records match a pattern (e.g. "*.olddomain.com").
 * Supports dry-run. Unlike orphan cleanup, this operation filters by PTR text
 * rather than association state, so it cannot enumerate targets upfront — the
 * runner table fills in as the workflow reports progress.
 */
public class CleanupByPtrPatternOperation
        implements Operation<CleanupByPtrPatternOperation.Input, CleanupResult> {

    public static class Input {
        public String ptrPattern;
        public boolean dryRun = true;
    }

    private final IPCleanupWorkflow workflow;

    public CleanupByPtrPatternOperation(IPCleanupWorkflow workflow) {
        this.workflow = workflow;
    }

    @Override
    public OperationMetadata getMetadata() {
        return OperationMetadata.builder()
                .title("Clean up IPs by PTR pattern")
                .description("Release Elastic IPs whose PTR records match a wildcard pattern.")
                .category("aws")
                .icon(FontAwesomeSolid.FILTER)
                .danger(OperationMetadata.Danger.DESTRUCTIVE)
                .actionLabel("Clean Up")
                .planLabel("Preview")
                .build();
    }

    @Override
    public List<Phase> getPhases() {
        return List.of(
                Phase.of("Scan", "Describe Elastic IPs", FontAwesomeSolid.SEARCH),
                Phase.of("Match", "Filter by PTR pattern", FontAwesomeSolid.FILTER),
                Phase.of("Release", "Release matching IPs", FontAwesomeSolid.TRASH_ALT));
    }

    @Override
    public List<Target> getTargets(Input input) {
        // Match candidates are not known until the workflow scans — runner table
        // will populate dynamically via message correlation during execute().
        return List.of();
    }

    @Override
    public Plan plan(Input input, JobContext ctx) {
        Plan.Builder b = Plan.builder()
                .summary("Release Elastic IPs matching PTR pattern: "
                        + (input.ptrPattern == null ? "<not set>" : input.ptrPattern))
                .estimatedTime(Duration.ofSeconds(30));
        if (input.ptrPattern == null || input.ptrPattern.isBlank()) {
            b.addWarning("PTR pattern is empty — no IPs will match");
        }
        if (!input.dryRun) {
            b.addWarning("Live mode — matching IPs will be permanently released");
        } else {
            b.addItem("Dry run: scan and report matches without releasing anything");
        }
        b.addItem("Pattern: " + (input.ptrPattern == null ? "" : input.ptrPattern));
        return b.build();
    }

    @Override
    public CleanupResult execute(Input input, JobContext ctx) throws Exception {
        ExecutionState s = ctx.getState();
        s.setCurrentPhase(0);
        s.logInfo("Scanning Elastic IPs for PTR pattern: " + input.ptrPattern);

        IPCleanupWorkflow.ProgressCallback bridge = (message, current, total) -> {
            if (total > 0) s.pushProgress(current, total);
            s.logInfo(message);
            String lower = message.toLowerCase();
            if (lower.contains("scan") || lower.contains("describe")) s.setCurrentPhase(0);
            else if (lower.contains("match") || lower.contains("filter")) s.setCurrentPhase(1);
            else if (lower.contains("releas")) s.setCurrentPhase(2);
        };

        CleanupResult r = workflow.cleanupByPtrPattern(input.ptrPattern, input.dryRun, bridge);

        s.setCurrentPhase(2);
        if (r == null) {
            s.logError("Cleanup returned null result");
            throw new RuntimeException("cleanupByPtrPattern returned null");
        }
        if (r.error != null) s.logError("Cleanup error: " + r.error);
        s.logSuccess("Scanned: " + r.totalScanned
                + ", Matched: " + r.targetedForCleanup
                + ", Cleaned: " + r.cleanedCount
                + (r.dryRun ? " (dry-run)" : ""));
        return r;
    }

    @Override
    public String renderSummary(CleanupResult result) {
        if (result == null) return "Completed";
        if (result.dryRun) {
            return "DRY RUN — matched " + result.targetedForCleanup + " / scanned " + result.totalScanned;
        }
        return "Cleaned " + result.cleanedCount + " / matched " + result.targetedForCleanup
                + " (scanned " + result.totalScanned + ")";
    }
}
