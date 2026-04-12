package com.agency.mtacontrol.service.operation.impl;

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
import java.util.List;

/**
 * Associate a single Elastic IP to an EC2 instance. Thin wrapper over
 * {@link ElasticIPService#associateAddress(String, String)}.
 */
public class ElasticIpAssociateOperation
        implements Operation<ElasticIpAssociateOperation.Input, ElasticIPService.AssociationResult> {

    public static class Input {
        public String allocationId;
        public String publicIp;
        public String instanceId;
        public String instanceLabel;
    }

    private final ElasticIPService service;

    public ElasticIpAssociateOperation(ElasticIPService service) {
        this.service = service;
    }

    @Override
    public OperationMetadata getMetadata() {
        return OperationMetadata.builder()
                .title("Associate Elastic IP")
                .description("Attach an Elastic IP to an EC2 instance.")
                .category("aws")
                .icon(FontAwesomeSolid.LINK)
                .danger(OperationMetadata.Danger.NORMAL)
                .actionLabel("Associate")
                .build();
    }

    @Override
    public List<Phase> getPhases() {
        return List.of(Phase.of("Associate", FontAwesomeSolid.LINK));
    }

    @Override
    public List<Target> getTargets(Input input) {
        String id = input.allocationId != null ? input.allocationId : input.publicIp;
        if (id == null) return List.of();
        return List.of(Target.of(id,
                input.publicIp != null ? input.publicIp : id,
                "→ " + (input.instanceLabel != null ? input.instanceLabel : input.instanceId),
                null));
    }

    @Override
    public Plan plan(Input input, JobContext ctx) {
        Plan.Builder b = Plan.builder()
                .summary("Associate " + input.publicIp + " → " + input.instanceId)
                .estimatedTime(Duration.ofSeconds(5));
        b.addItem("Associate " + (input.allocationId != null ? input.allocationId : input.publicIp)
                + " with " + input.instanceId);
        return b.build();
    }

    @Override
    public ElasticIPService.AssociationResult execute(Input input, JobContext ctx) throws Exception {
        ExecutionState s = ctx.getState();
        s.setCurrentPhase(0);
        s.logInfo("Associating " + input.publicIp + " → " + input.instanceId);

        String targetId = input.allocationId != null ? input.allocationId : input.publicIp;
        Target t = s.findTarget(targetId);
        if (t != null) t.markRunning("Associating...");

        ElasticIPService.AssociationResult r = service.associateAddress(input.allocationId, input.instanceId);
        if (r != null && r.isSuccess()) {
            if (t != null) t.markSuccess("associated");
            s.logSuccess("Associated " + input.publicIp + " → " + input.instanceId);
        } else {
            String msg = r != null ? r.getMessage() : "null result";
            if (t != null) t.markFailed(msg);
            s.logError("Associate failed: " + msg);
        }
        return r;
    }

    @Override
    public String renderSummary(ElasticIPService.AssociationResult result) {
        if (result == null) return "Completed";
        return result.isSuccess() ? "Associated successfully" : "Failed: " + result.getMessage();
    }
}
