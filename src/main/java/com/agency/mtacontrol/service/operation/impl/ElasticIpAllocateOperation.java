package com.agency.mtacontrol.service.operation.impl;

import com.agency.mtacontrol.model.IpAllocation;
import com.agency.mtacontrol.service.cloud.ElasticIPService;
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
 * Allocate N new Elastic IP addresses. Each allocation is a target so the
 * runner table shows a row per IP slot, transitioning to SUCCESS / FAILED
 * as the underlying service call returns.
 */
public class ElasticIpAllocateOperation
        implements Operation<ElasticIpAllocateOperation.Input, ElasticIpAllocateOperation.Result> {

    public static class Input {
        public int count = 1;
    }

    public static class Result {
        public int successCount;
        public int failedCount;
        public List<String> allocatedIps = new ArrayList<>();
        public List<String> errors = new ArrayList<>();
    }

    private final ElasticIPService service;

    public ElasticIpAllocateOperation(ElasticIPService service) {
        this.service = service;
    }

    @Override
    public OperationMetadata getMetadata() {
        return OperationMetadata.builder()
                .title("Allocate Elastic IPs")
                .description("Allocate one or more new Elastic IP addresses from AWS.")
                .category("aws")
                .icon(FontAwesomeSolid.PLUS_CIRCLE)
                .danger(OperationMetadata.Danger.NORMAL)
                .actionLabel("Allocate")
                .build();
    }

    @Override
    public List<Phase> getPhases() {
        return List.of(Phase.of("Allocate", FontAwesomeSolid.PLUS_CIRCLE));
    }

    @Override
    public List<Target> getTargets(Input input) {
        int n = Math.max(1, input.count);
        List<Target> out = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            int idx = i + 1;
            out.add(Target.of("slot-" + idx, "IP #" + idx, "pending", null));
        }
        return out;
    }

    @Override
    public Plan plan(Input input, JobContext ctx) {
        int n = Math.max(1, input.count);
        Plan.Builder b = Plan.builder()
                .summary("Allocate " + n + " new Elastic IP(s)")
                .estimatedTime(Duration.ofSeconds(Math.max(3, n * 2L)));
        if (n > 5) b.addWarning("AWS default quota is 5 Elastic IPs per region — request may partially fail");
        for (int i = 0; i < n; i++) {
            b.addItem("Allocate Elastic IP #" + (i + 1));
        }
        return b.build();
    }

    @Override
    public Result execute(Input input, JobContext ctx) throws Exception {
        ExecutionState s = ctx.getState();
        s.setCurrentPhase(0);

        int n = Math.max(1, input.count);
        Result r = new Result();

        for (int i = 0; i < n; i++) {
            ctx.checkCancelled();
            int idx = i + 1;
            String targetId = "slot-" + idx;
            Target t = s.findTarget(targetId);
            if (t != null) t.markRunning("Requesting...");
            s.logInfo("Allocating IP " + idx + "/" + n);

            try {
                ElasticIPService.AllocationResult result = service.allocateAddress();
                if (result != null && result.isSuccess()) {
                    IpAllocation alloc = result.getAllocation();
                    String ip = alloc != null ? alloc.getPublicIp() : "(unknown)";
                    r.successCount++;
                    r.allocatedIps.add(ip);
                    if (t != null) t.markSuccess(ip);
                    s.logSuccess("Allocated: " + ip);
                } else {
                    String msg = result != null ? result.getMessage() : "null result";
                    r.failedCount++;
                    r.errors.add(msg);
                    if (t != null) t.markFailed(msg);
                    s.logError("Failed: " + msg);
                }
            } catch (Exception e) {
                r.failedCount++;
                r.errors.add(e.getMessage());
                if (t != null) t.markFailed(e.getMessage());
                s.logError("Error: " + e.getMessage());
            }

            s.pushProgress(idx, n);
            if (i < n - 1) Thread.sleep(300);
        }

        s.logSuccess("Allocated: " + r.successCount + " / " + n
                + (r.failedCount > 0 ? " (" + r.failedCount + " failed)" : ""));
        return r;
    }

    @Override
    public String renderSummary(Result result) {
        if (result == null) return "Allocation complete";
        return "Allocated " + result.successCount + (result.failedCount > 0
                ? " — " + result.failedCount + " failed" : "");
    }
}
