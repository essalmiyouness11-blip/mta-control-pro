package com.agency.mtacontrol.service.operation.impl;

import com.agency.mtacontrol.model.IpAllocation;
import com.agency.mtacontrol.service.cloud.AWSNetworkService;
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
 * Add secondary private (and optionally Elastic) IP addresses to EC2 instances.
 * Each input instance becomes a Target; the operation runs Private IP + Public
 * IP phases and reports per-instance success/failure counts.
 */
public class AddSecondaryIpsOperation
        implements Operation<AddSecondaryIpsOperation.Input, AddSecondaryIpsOperation.Result> {

    /** One row per instance to add IPs to. */
    public static class InstanceRequest {
        public String instanceId;
        public String name;
        public String primaryEniId;
        public int ipsToAdd;
    }

    public static class Input {
        public List<InstanceRequest> instances = List.of();
        public boolean allocatePublicIps = false;
    }

    public static class Result {
        public int privateIpsAdded;
        public int publicIpsAllocated;
        public int failedInstances;
        public List<String> errors = new ArrayList<>();
    }

    private final AWSNetworkService networkService;

    public AddSecondaryIpsOperation(AWSNetworkService networkService) {
        this.networkService = networkService;
    }

    @Override
    public OperationMetadata getMetadata() {
        return OperationMetadata.builder()
                .title("Add secondary IPs")
                .description("Assign secondary private IPs (and optionally Elastic IPs) to EC2 instances.")
                .category("aws")
                .icon(FontAwesomeSolid.PLUS_CIRCLE)
                .danger(OperationMetadata.Danger.NORMAL)
                .actionLabel("Add IPs")
                .build();
    }

    @Override
    public List<Phase> getPhases() {
        return List.of(
                Phase.of("Private IPs", "Assign secondary private IPs", FontAwesomeSolid.NETWORK_WIRED),
                Phase.of("Public IPs", "Allocate + associate Elastic IPs", FontAwesomeSolid.GLOBE));
    }

    @Override
    public List<Target> getTargets(Input input) {
        if (input.instances == null || input.instances.isEmpty()) return List.of();
        List<Target> out = new ArrayList<>(input.instances.size());
        for (InstanceRequest r : input.instances) {
            String label = (r.name != null && !r.name.isEmpty() ? r.name : r.instanceId);
            out.add(Target.of(r.instanceId, label, "+" + r.ipsToAdd + " IP(s)", r));
        }
        return out;
    }

    @Override
    public Plan plan(Input input, JobContext ctx) {
        int totalPriv = 0;
        int instances = 0;
        if (input.instances != null) {
            for (InstanceRequest r : input.instances) {
                if (r.ipsToAdd > 0 && r.primaryEniId != null) {
                    totalPriv += r.ipsToAdd;
                    instances++;
                }
            }
        }
        int totalOps = input.allocatePublicIps ? totalPriv * 2 : totalPriv;
        Plan.Builder b = Plan.builder()
                .summary("Add " + totalPriv + " private IP(s) to " + instances + " instance(s)"
                        + (input.allocatePublicIps ? " (+ Elastic IPs)" : ""))
                .estimatedTime(Duration.ofSeconds(Math.max(10, totalOps * 3L)));
        if (input.allocatePublicIps && totalPriv > 5) {
            b.addWarning("Allocating " + totalPriv + " Elastic IPs may exceed AWS default per-region quota (5)");
        }
        if (input.instances != null) {
            for (InstanceRequest r : input.instances) {
                if (r.ipsToAdd <= 0) continue;
                String label = r.name != null && !r.name.isEmpty() ? r.name : r.instanceId;
                b.addItem("Add " + r.ipsToAdd + " IP(s) to " + label
                        + (r.primaryEniId == null ? " [no ENI — will skip]" : ""));
            }
        }
        return b.build();
    }

    @Override
    public Result execute(Input input, JobContext ctx) throws Exception {
        ExecutionState s = ctx.getState();
        Result result = new Result();
        s.setCurrentPhase(0);

        int totalPriv = 0;
        if (input.instances != null) {
            for (InstanceRequest r : input.instances) if (r.ipsToAdd > 0) totalPriv += r.ipsToAdd;
        }
        int totalOps = input.allocatePublicIps ? totalPriv * 2 : totalPriv;
        int completed = 0;

        if (input.instances != null) {
            for (InstanceRequest r : input.instances) {
                ctx.checkCancelled();
                Target t = s.findTarget(r.instanceId);
                if (r.ipsToAdd <= 0 || r.primaryEniId == null) {
                    if (t != null) t.markSkipped("no ENI or 0 IPs");
                    continue;
                }
                if (t != null) t.markRunning("Assigning " + r.ipsToAdd + " private IP(s)");
                s.logInfo("[" + r.name + "] Adding " + r.ipsToAdd + " private IP(s)");

                try {
                    List<String> newPrivate = networkService.assignSecondaryPrivateIps(r.primaryEniId, r.ipsToAdd);
                    result.privateIpsAdded += newPrivate.size();
                    completed += newPrivate.size();
                    if (totalOps > 0) s.pushProgress(completed, totalOps);
                    s.logSuccess("[" + r.name + "] Added " + newPrivate.size()
                            + " private IP(s): " + String.join(", ", newPrivate));

                    if (input.allocatePublicIps) {
                        s.setCurrentPhase(1);
                        if (t != null) t.markRunning("Allocating Elastic IPs…");
                        for (String privateIp : newPrivate) {
                            ctx.checkCancelled();
                            try {
                                IpAllocation eip = networkService.allocateElasticIp();
                                networkService.associateElasticIp(eip.getAllocationId(), r.primaryEniId, privateIp);
                                result.publicIpsAllocated++;
                                completed++;
                                if (totalOps > 0) s.pushProgress(completed, totalOps);
                                s.logSuccess("[" + r.name + "] " + eip.getPublicIp() + " → " + privateIp);
                            } catch (Exception eipEx) {
                                result.errors.add(r.name + ": EIP " + eipEx.getMessage());
                                s.logError("[" + r.name + "] EIP error: " + eipEx.getMessage());
                            }
                        }
                    }
                    if (t != null) t.markSuccess("+" + newPrivate.size() + " private"
                            + (input.allocatePublicIps ? " / +public" : ""));
                } catch (Exception e) {
                    result.failedInstances++;
                    result.errors.add(r.name + ": " + e.getMessage());
                    s.logError("[" + r.name + "] " + e.getMessage());
                    if (t != null) t.markFailed(e.getMessage());
                }
            }
        }

        s.logSuccess("Completed: +" + result.privateIpsAdded + " private"
                + (input.allocatePublicIps ? ", +" + result.publicIpsAllocated + " public" : "")
                + (result.failedInstances > 0 ? " (" + result.failedInstances + " instance(s) failed)" : ""));
        return result;
    }

    @Override
    public String renderSummary(Result result) {
        if (result == null) return "Completed";
        StringBuilder sb = new StringBuilder();
        sb.append("+").append(result.privateIpsAdded).append(" private");
        if (result.publicIpsAllocated > 0) sb.append(", +").append(result.publicIpsAllocated).append(" public");
        if (result.failedInstances > 0) sb.append(" — ").append(result.failedInstances).append(" failed");
        return sb.toString();
    }
}
