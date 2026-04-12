package com.agency.mtacontrol.service.operation.impl;

import com.agency.mtacontrol.service.cloud.common.ServerCreationConfig;
import com.agency.mtacontrol.service.cloud.EC2InstanceService;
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
import java.util.ArrayList;
import java.util.List;

/**
 * Launch N new EC2 instances using {@link EC2InstanceService#launchInstances}.
 * Unlike bulk state operations the launch call itself is atomic (one RunInstances
 * API call for all N), so the operation is modeled as a single "Launch" phase
 * with one Target representing the whole batch request.
 */
public class LaunchEc2InstancesOperation
        implements Operation<LaunchEc2InstancesOperation.Input, OperationResult> {

    public static class Input {
        public ServerCreationConfig config;
    }

    private final EC2InstanceService service;

    public LaunchEc2InstancesOperation(EC2InstanceService service) {
        this.service = service;
    }

    @Override
    public OperationMetadata getMetadata() {
        return OperationMetadata.builder()
                .title("Launch EC2 instances")
                .description("Request new EC2 instances from AWS using the supplied configuration.")
                .category("aws")
                .icon(FontAwesomeSolid.ROCKET)
                .danger(OperationMetadata.Danger.NORMAL)
                .actionLabel("Launch")
                .planLabel("Preview")
                .build();
    }

    @Override
    public List<Phase> getPhases() {
        return List.of(
                Phase.of("Validate", "Validate configuration", FontAwesomeSolid.CHECK),
                Phase.of("Launch", "Submit RunInstances request", FontAwesomeSolid.ROCKET));
    }

    @Override
    public List<Target> getTargets(Input input) {
        if (input == null || input.config == null) return List.of();
        int n = Math.max(1, input.config.getInstanceCount());
        List<Target> out = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            out.add(Target.of("instance-" + (i + 1),
                    input.config.getName() + " #" + (i + 1),
                    input.config.getInstanceType() + " · " + input.config.getPurchaseType().getDisplayName(),
                    null));
        }
        return out;
    }

    @Override
    public Plan plan(Input input, JobContext ctx) {
        ServerCreationConfig c = input.config;
        int n = Math.max(1, c.getInstanceCount());
        Plan.Builder b = Plan.builder()
                .summary("Launch " + n + " " + c.getInstanceType() + " instance(s) ("
                        + c.getPurchaseType().getDisplayName() + ")")
                .estimatedTime(Duration.ofSeconds(Math.max(10, n * 5L)));

        b.addItem("AMI: " + c.getImageId());
        b.addItem("Type: " + c.getInstanceType());
        b.addItem("Count: " + n);
        if (c.getKeyPairName() != null) b.addItem("Key pair: " + c.getKeyPairName());
        if (c.getSecurityGroupId() != null) b.addItem("Security group: " + c.getSecurityGroupId());
        if (c.getSubnetId() != null) b.addItem("Subnet: " + c.getSubnetId());
        b.addItem("Storage: " + c.getRootVolumeSizeGb() + " GB " + c.getRootVolumeType());
        b.addItem("Public IP: " + (c.isAssignPublicIp() ? "yes" : "no"));

        if (c.getPurchaseType() == ServerCreationConfig.PurchaseType.SPOT) {
            b.addWarning("Spot instances can be interrupted by AWS at any time");
            if (c.getSpotMaxPrice() != null && !c.getSpotMaxPrice().isBlank()) {
                b.addItem("Spot max price: $" + c.getSpotMaxPrice());
            }
        }
        if (n > 10) b.addWarning("Large batch (" + n + ") — verify account quotas first");
        return b.build();
    }

    @Override
    public OperationResult execute(Input input, JobContext ctx) throws Exception {
        ExecutionState s = ctx.getState();

        s.setCurrentPhase(0);
        s.logInfo("Validating configuration");
        try {
            input.config.validate();
        } catch (Exception ex) {
            s.logError("Validation failed: " + ex.getMessage());
            markAllFailed(s, ex.getMessage());
            throw ex;
        }
        s.logSuccess("Configuration valid");

        s.setCurrentPhase(1);
        markAllRunning(s);
        s.logInfo("Submitting RunInstances request…");
        s.pushProgress(0.0);

        OperationResult result = service.launchInstances(input.config);

        if (result != null && result.isSuccess()) {
            markAllSuccess(s, result.getMessage());
            s.logSuccess(result.getMessage());
            s.pushProgress(1.0);
        } else {
            String msg = result != null ? result.getMessage() : "null result";
            markAllFailed(s, msg);
            s.logError("Launch failed: " + msg);
        }
        return result;
    }

    private void markAllRunning(ExecutionState s) {
        for (Target t : s.getTargets()) {
            if (t.getState() == Target.State.QUEUED) t.markRunning("launching…");
        }
    }

    private void markAllSuccess(ExecutionState s, String msg) {
        for (Target t : s.getTargets()) {
            if (t.getState() != Target.State.SUCCESS) t.markSuccess(msg != null ? msg : "launched");
        }
    }

    private void markAllFailed(ExecutionState s, String msg) {
        for (Target t : s.getTargets()) {
            if (t.getState() != Target.State.FAILED) t.markFailed(msg);
        }
    }

    @Override
    public String renderSummary(OperationResult result) {
        if (result == null) return "Launch complete";
        return result.isSuccess() ? result.getMessage() : "Failed: " + result.getMessage();
    }
}
