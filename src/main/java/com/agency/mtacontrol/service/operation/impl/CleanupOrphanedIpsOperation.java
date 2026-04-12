package com.agency.mtacontrol.service.operation.impl;

import com.agency.mtacontrol.service.job.JobContext;
import com.agency.mtacontrol.service.operation.ExecutionState;
import com.agency.mtacontrol.service.operation.Operation;
import com.agency.mtacontrol.service.operation.OperationMetadata;
import com.agency.mtacontrol.service.operation.Phase;
import com.agency.mtacontrol.service.operation.Plan;
import com.agency.mtacontrol.service.operation.Target;
import com.agency.mtacontrol.workflow.IPCleanupWorkflow;
import com.agency.mtacontrol.workflow.IPCleanupWorkflow.CleanupAnalysis;
import com.agency.mtacontrol.workflow.IPCleanupWorkflow.CleanupResult;
import com.agency.mtacontrol.workflow.IPCleanupWorkflow.OrphanedIpInfo;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;

import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Reference implementation of the new {@link Operation} contract — cleans
 * up orphaned Elastic IPs. This replaces the equivalent logic that used to
 * live inline in {@code IPCleanupDialog} and demonstrates how any workflow
 * folds into the pattern:
 *
 * <ol>
 *   <li><b>Metadata</b> → header chrome, category color, danger badge</li>
 *   <li><b>Phases</b> → 3-step stepper (Analyze → Release → Verify)</li>
 *   <li><b>Targets</b> → one per orphaned IP, so users see the per-item table</li>
 *   <li><b>Plan</b> → dry-run preview listing the IPs that would be released</li>
 *   <li><b>Execute</b> → pushes live progress into ExecutionState as each IP
 *       is released, accumulating success/fail counts</li>
 * </ol>
 *
 * <p>The dialog that hosts this operation is now a 10-line wrapper around
 * {@code OperationRunnerView} — all execution UI lives in the runner.
 */
public class CleanupOrphanedIpsOperation
        implements Operation<CleanupOrphanedIpsOperation.Input, CleanupResult> {

    /** Configuration the runner view collects before execute(). */
    public static class Input {
        public Set<String> whitelist = Set.of();
        public boolean resetPtrFirst = false;
        public boolean dryRun = true;
    }

    private final IPCleanupWorkflow workflow;

    public CleanupOrphanedIpsOperation(IPCleanupWorkflow workflow) {
        this.workflow = workflow;
    }

    @Override
    public OperationMetadata getMetadata() {
        return OperationMetadata.builder()
                .title("Clean up orphaned Elastic IPs")
                .description("Find and release Elastic IPs that are not associated with any instance.")
                .category("aws")
                .icon(FontAwesomeSolid.BROOM)
                .danger(OperationMetadata.Danger.DESTRUCTIVE)
                .actionLabel("Release Orphaned IPs")
                .planLabel("Preview")
                .build();
    }

    @Override
    public List<Phase> getPhases() {
        return List.of(
                Phase.of("Analyze", "Query AWS for Elastic IPs", FontAwesomeSolid.SEARCH),
                Phase.of("Release", "Release orphaned IPs", FontAwesomeSolid.UNLINK),
                Phase.of("Verify", "Confirm state after cleanup", FontAwesomeSolid.CHECK_DOUBLE));
    }

    @Override
    public List<Target> getTargets(Input input) {
        // Enumerate orphaned IPs upfront so the runner table shows every
        // candidate in QUEUED state before execute() starts. The work
        // function then transitions each one to RUNNING/SUCCESS/FAILED
        // as the release calls complete.
        try {
            CleanupAnalysis analysis = workflow.analyzeOrphanedIps();
            if (analysis == null || analysis.orphanedIps == null) return List.of();
            return analysis.orphanedIps.stream()
                    .filter(ip -> input.whitelist == null || !input.whitelist.contains(ip.publicIp))
                    .map(ip -> Target.of(
                            ip.allocationId,
                            ip.publicIp,
                            ip.hasPtrRecord ? "has PTR record" : "no PTR",
                            ip))
                    .collect(Collectors.toList());
        } catch (Exception e) {
            return List.of();
        }
    }

    @Override
    public Plan plan(Input input, JobContext ctx) {
        CleanupAnalysis analysis = workflow.analyzeOrphanedIps();
        if (analysis == null) {
            return Plan.ofSummary("Unable to analyze IPs");
        }

        List<OrphanedIpInfo> candidates = analysis.orphanedIps == null
                ? List.of()
                : analysis.orphanedIps.stream()
                        .filter(ip -> input.whitelist == null || !input.whitelist.contains(ip.publicIp))
                        .collect(Collectors.toList());

        Plan.Builder b = Plan.builder()
                .summary("Will release " + candidates.size() + " orphaned IP(s) out of "
                        + analysis.totalIps + " scanned")
                .estimatedTime(Duration.ofSeconds(Math.max(5, candidates.size() * 3L)));

        if (analysis.error != null) {
            b.addWarning("Analysis error: " + analysis.error);
        }
        if (candidates.size() > 100) {
            b.addWarning("Large batch (" + candidates.size()
                    + " IPs) — recommend staging in smaller chunks");
        }
        if (input.resetPtrFirst) {
            b.addWarning("PTR records will be reset before release");
        }
        for (OrphanedIpInfo ip : candidates) {
            b.addItem("Release " + ip.publicIp + " (" + ip.allocationId + ")"
                    + (ip.hasPtrRecord ? " [has PTR]" : ""));
        }
        return b.build();
    }

    @Override
    public CleanupResult execute(Input input, JobContext ctx) throws Exception {
        ExecutionState s = ctx.getState();

        // ===== Phase 1: Analyze =====
        s.setCurrentPhase(0);
        s.logInfo("Analyzing Elastic IPs for orphaned entries…");
        CleanupAnalysis analysis = workflow.analyzeOrphanedIps();
        if (analysis == null || analysis.error != null) {
            s.logError("Analysis failed: " + (analysis == null ? "null" : analysis.error));
            throw new RuntimeException("Analyze failed: "
                    + (analysis == null ? "null" : analysis.error));
        }
        s.logSuccess("Found " + analysis.orphanedCount + " orphaned / "
                + analysis.totalIps + " total IPs");
        ctx.checkCancelled();

        // ===== Phase 2: Release (delegate to workflow with progress bridge) =====
        s.setCurrentPhase(1);
        CleanupResult result = workflow.cleanupOrphanedIps(
                input.whitelist,
                input.resetPtrFirst,
                input.dryRun,
                (message, current, total) -> {
                    // Bridge the workflow's progress callback → ExecutionState.
                    // We push log lines + update the overall progress bar.
                    s.logInfo(message);
                    if (total > 0) s.pushProgress(current, total);
                    // Fan-out to target status — best-effort by correlating the
                    // message text with known allocation IDs.
                    if (analysis.orphanedIps != null) {
                        for (OrphanedIpInfo ip : analysis.orphanedIps) {
                            if (ip.allocationId != null && message.contains(ip.allocationId)) {
                                Target t = s.findTarget(ip.allocationId);
                                if (t != null) {
                                    if (message.toLowerCase().contains("success")
                                            || message.toLowerCase().contains("released")) {
                                        t.markSuccess(message);
                                    } else if (message.toLowerCase().contains("fail")
                                            || message.toLowerCase().contains("error")) {
                                        t.markFailed(message);
                                    } else {
                                        t.markRunning(message);
                                    }
                                }
                            }
                        }
                    }
                });

        // ===== Phase 3: Verify =====
        s.setCurrentPhase(2);
        if (result == null) {
            s.logError("Cleanup returned null result");
            throw new RuntimeException("Cleanup failed: null result");
        }
        if (result.error != null) {
            s.logError("Cleanup error: " + result.error);
        }
        s.logSuccess("Cleaned " + result.cleanedCount + "/" + result.targetedForCleanup
                + " IP(s)" + (input.dryRun ? " (dry-run)" : ""));
        s.pushProgress(1.0);
        return result;
    }

    @Override
    public String renderSummary(CleanupResult result) {
        if (result == null) return "Completed";
        StringBuilder sb = new StringBuilder();
        sb.append("Scanned: ").append(result.totalScanned).append("  ")
          .append("Orphaned: ").append(result.orphanedFound).append("  ")
          .append("Whitelisted: ").append(result.whitelistedCount).append("  ")
          .append("Cleaned: ").append(result.cleanedCount);
        if (result.dryRun) sb.append("  (dry-run)");
        return sb.toString();
    }
}
