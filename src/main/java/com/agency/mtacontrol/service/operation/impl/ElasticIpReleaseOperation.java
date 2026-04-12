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
    }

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
            out.add(Target.of(
                    ip.allocationId != null ? ip.allocationId : ip.publicIp,
                    ip.publicIp,
                    subtitle,
                    ip));
        }
        return out;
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

        ElasticIPReleaseWorkflow.ProgressCallback bridge = (message, current, total) -> {
            if (total > 0) s.pushProgress(current, total);
            s.logInfo(message);
            String lower = message.toLowerCase();
            if (lower.contains("disassoc")) s.setCurrentPhase(0);
            else if (lower.contains("ptr") || lower.contains("reset")) s.setCurrentPhase(1);
            else if (lower.contains("releas")) s.setCurrentPhase(2);

            if (input.ips != null) {
                for (IpReleaseInfo ip : input.ips) {
                    String id = ip.allocationId;
                    String pub = ip.publicIp;
                    if ((id != null && message.contains(id)) || (pub != null && message.contains(pub))) {
                        Target t = s.findTarget(id != null ? id : pub);
                        if (t == null) continue;
                        if (lower.contains("released")) {
                            t.markSuccess("released");
                        } else if (lower.contains("fail") || lower.contains("error")) {
                            t.markFailed(message);
                        } else {
                            t.markRunning(message);
                        }
                    }
                }
            }
        };

        ReleaseResult r = workflow.executeRelease(input.ips, bridge, input.ptrCheckDelaySeconds);

        s.setCurrentPhase(2);
        if (r != null) {
            if (input.ips != null) {
                for (IpReleaseInfo ip : input.ips) {
                    Target t = s.findTarget(ip.allocationId != null ? ip.allocationId : ip.publicIp);
                    if (t == null) continue;
                    if (ip.released) {
                        if (t.getState() != Target.State.SUCCESS) t.markSuccess("released");
                    } else if (ip.error != null) {
                        t.markFailed(ip.error);
                    } else if (t.getState() == Target.State.QUEUED || t.getState() == Target.State.RUNNING) {
                        t.markFailed("not released");
                    }
                }
            }
            s.logSuccess("Released: " + r.releasedCount + " / " + r.totalProcessed
                    + (r.failedCount > 0 ? " (" + r.failedCount + " failed)" : ""));
            if (r.errors != null) {
                for (String err : r.errors) s.logError(err);
            }
        }
        return r;
    }

    @Override
    public String renderSummary(ReleaseResult result) {
        if (result == null) return "Release complete";
        return "Released " + result.releasedCount + " / " + result.totalProcessed
                + (result.failedCount > 0 ? " — " + result.failedCount + " failed" : "");
    }
}
