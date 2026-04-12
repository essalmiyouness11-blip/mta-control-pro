package com.agency.mtacontrol.service.operation.impl;

import com.agency.mtacontrol.service.cloud.ElasticIPService;
import com.agency.mtacontrol.service.cloud.common.OperationResult;
import com.agency.mtacontrol.service.job.JobContext;
import com.agency.mtacontrol.service.operation.ExecutionState;
import com.agency.mtacontrol.service.operation.Operation;
import com.agency.mtacontrol.service.operation.OperationMetadata;
import com.agency.mtacontrol.service.operation.Phase;
import com.agency.mtacontrol.service.operation.Plan;
import com.agency.mtacontrol.service.operation.Target;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;

import java.time.Duration;
import java.util.List;

/**
 * Disassociate a single Elastic IP from its current instance.
 */
public class ElasticIpDisassociateOperation
        implements Operation<ElasticIpDisassociateOperation.Input, OperationResult> {

    public static class Input {
        public String associationId;
        public String allocationId;
        public String publicIp;
        public String currentInstanceId;
    }

    private final ElasticIPService service;

    public ElasticIpDisassociateOperation(ElasticIPService service) {
        this.service = service;
    }

    @Override
    public OperationMetadata getMetadata() {
        return OperationMetadata.builder()
                .title("Disassociate Elastic IP")
                .description("Detach an Elastic IP from its current instance.")
                .category("aws")
                .icon(FontAwesomeSolid.UNLINK)
                .danger(OperationMetadata.Danger.CAUTION)
                .actionLabel("Disassociate")
                .build();
    }

    @Override
    public List<Phase> getPhases() {
        return List.of(Phase.of("Disassociate", FontAwesomeSolid.UNLINK));
    }

    @Override
    public List<Target> getTargets(Input input) {
        String id = input.allocationId != null ? input.allocationId : input.publicIp;
        if (id == null) return List.of();
        return List.of(Target.of(id,
                input.publicIp != null ? input.publicIp : id,
                input.currentInstanceId != null ? "from " + input.currentInstanceId : "",
                null));
    }

    @Override
    public Plan plan(Input input, JobContext ctx) {
        Plan.Builder b = Plan.builder()
                .summary("Disassociate " + input.publicIp
                        + (input.currentInstanceId != null ? " from " + input.currentInstanceId : ""))
                .estimatedTime(Duration.ofSeconds(5));
        b.addWarning("The instance will lose this public IP");
        b.addItem("Disassociate " + (input.associationId != null ? input.associationId : input.allocationId));
        return b.build();
    }

    @Override
    public OperationResult execute(Input input, JobContext ctx) throws Exception {
        ExecutionState s = ctx.getState();
        s.setCurrentPhase(0);
        s.logInfo("Disassociating " + input.publicIp);

        String targetId = input.allocationId != null ? input.allocationId : input.publicIp;
        Target t = s.findTarget(targetId);
        if (t != null) t.markRunning("Disassociating...");

        OperationResult r = service.disassociateAddress(input.associationId);
        if (r != null && r.isSuccess()) {
            if (t != null) t.markSuccess("disassociated");
            s.logSuccess("Disassociated " + input.publicIp);
        } else {
            String msg = r != null ? r.getMessage() : "null result";
            if (t != null) t.markFailed(msg);
            s.logError("Disassociate failed: " + msg);
        }
        return r;
    }

    @Override
    public String renderSummary(OperationResult result) {
        if (result == null) return "Completed";
        return result.isSuccess() ? "Disassociated successfully" : "Failed: " + result.getMessage();
    }
}
