package com.agency.mtacontrol.service.operation.impl;

import com.agency.mtacontrol.service.job.JobContext;
import com.agency.mtacontrol.service.operation.ExecutionState;
import com.agency.mtacontrol.service.operation.Operation;
import com.agency.mtacontrol.service.operation.OperationMetadata;
import com.agency.mtacontrol.service.operation.Phase;
import com.agency.mtacontrol.service.operation.Plan;
import com.agency.mtacontrol.service.operation.Target;
import com.agency.mtacontrol.workflow.InstanceIPMigrationWorkflow;
import com.agency.mtacontrol.workflow.InstanceIPMigrationWorkflow.MigrationAnalysis;
import com.agency.mtacontrol.workflow.InstanceIPMigrationWorkflow.MigrationResult;
import com.agency.mtacontrol.workflow.InstanceIPMigrationWorkflow.SecondaryIpInfo;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Migrate secondary Elastic IPs between EC2 instances — supports both
 * "migrate all" and "migrate specific" variants. The flow is disassociate
 * from source → (preserve PTR) → associate to target → restore PTR.
 */
public class InstanceIpMigrationOperation
        implements Operation<InstanceIpMigrationOperation.Input, MigrationResult> {

    public enum Variant {
        ALL_SECONDARIES("Migrate all secondary IPs",
                "Move every secondary Elastic IP from a source instance to a target instance"),
        SPECIFIC_IPS("Migrate specific IPs",
                "Move a chosen set of Elastic IPs onto a target instance");

        public final String title;
        public final String description;

        Variant(String title, String description) {
            this.title = title;
            this.description = description;
        }
    }

    public static class Input {
        public String sourceInstanceId;
        public String targetInstanceId;
        public List<String> allocationIds = List.of(); // used by SPECIFIC_IPS
        public boolean preservePtrRecords = true;
    }

    private final InstanceIPMigrationWorkflow workflow;
    private final Variant variant;

    public InstanceIpMigrationOperation(InstanceIPMigrationWorkflow workflow, Variant variant) {
        this.workflow = workflow;
        this.variant = variant;
    }

    @Override
    public OperationMetadata getMetadata() {
        return OperationMetadata.builder()
                .title(variant.title)
                .description(variant.description)
                .category("aws")
                .icon(FontAwesomeSolid.EXCHANGE_ALT)
                .danger(OperationMetadata.Danger.CAUTION)
                .actionLabel(variant.title)
                .build();
    }

    @Override
    public List<Phase> getPhases() {
        return List.of(
                Phase.of("Analyze", "Validate source and target instances", FontAwesomeSolid.SEARCH),
                Phase.of("Disassociate", "Detach IPs from source", FontAwesomeSolid.UNLINK),
                Phase.of("Associate", "Attach IPs to target", FontAwesomeSolid.LINK),
                Phase.of("Restore PTR", "Re-apply preserved PTR records", FontAwesomeSolid.UNDO));
    }

    @Override
    public List<Target> getTargets(Input input) {
        if (variant == Variant.SPECIFIC_IPS) {
            if (input.allocationIds == null || input.allocationIds.isEmpty()) return List.of();
            List<Target> out = new ArrayList<>();
            for (String id : input.allocationIds) {
                out.add(Target.of(id, id, "→ " + input.targetInstanceId, id));
            }
            return out;
        }
        // ALL_SECONDARIES — best-effort upfront enumeration.
        try {
            MigrationAnalysis analysis = workflow.analyzeMigration(input.sourceInstanceId, input.targetInstanceId);
            if (analysis == null || analysis.sourceInfo == null || analysis.sourceInfo.secondaryIps == null) {
                return List.of();
            }
            List<Target> out = new ArrayList<>();
            for (SecondaryIpInfo ip : analysis.sourceInfo.secondaryIps) {
                out.add(Target.of(
                        ip.allocationId != null ? ip.allocationId : ip.publicIp,
                        ip.publicIp,
                        "→ " + input.targetInstanceId,
                        ip));
            }
            return out;
        } catch (Exception e) {
            return List.of();
        }
    }

    @Override
    public Plan plan(Input input, JobContext ctx) {
        MigrationAnalysis analysis = workflow.analyzeMigration(input.sourceInstanceId, input.targetInstanceId);
        Plan.Builder b = Plan.builder()
                .estimatedTime(Duration.ofSeconds(Math.max(15, estimateCount(input, analysis) * 4L)));

        if (analysis == null) {
            return Plan.ofSummary("Unable to analyze migration");
        }
        if (!analysis.canMigrate) {
            b.addWarning("Validation failed: " + analysis.validationError);
        }
        int count = estimateCount(input, analysis);
        b.summary("Migrate " + count + " IP(s) from " + input.sourceInstanceId
                + " → " + input.targetInstanceId);
        if (input.preservePtrRecords) {
            b.addWarning("PTR records will be preserved and re-applied after migration");
        } else {
            b.addWarning("PTR records will NOT be preserved — targets may see default AWS rDNS");
        }
        if (variant == Variant.SPECIFIC_IPS) {
            for (String id : input.allocationIds) {
                b.addItem("Migrate " + id + " → " + input.targetInstanceId);
            }
        } else if (analysis.sourceInfo != null && analysis.sourceInfo.secondaryIps != null) {
            for (SecondaryIpInfo ip : analysis.sourceInfo.secondaryIps) {
                b.addItem("Migrate " + ip.publicIp + " (" + ip.allocationId + ") → " + input.targetInstanceId);
            }
        }
        return b.build();
    }

    private int estimateCount(Input input, MigrationAnalysis analysis) {
        if (variant == Variant.SPECIFIC_IPS) return input.allocationIds.size();
        if (analysis != null && analysis.sourceInfo != null && analysis.sourceInfo.secondaryIps != null) {
            return analysis.sourceInfo.secondaryIps.size();
        }
        return 0;
    }

    @Override
    public MigrationResult execute(Input input, JobContext ctx) throws Exception {
        ExecutionState s = ctx.getState();

        s.setCurrentPhase(0);
        s.logInfo("Analyzing " + input.sourceInstanceId + " → " + input.targetInstanceId);

        InstanceIPMigrationWorkflow.ProgressCallback bridge = (message, current, total) -> {
            if (total > 0) s.pushProgress(current, total);
            s.logInfo(message);
            String lower = message.toLowerCase();
            // Swap phase as workflow reports progress.
            if (lower.contains("disassociat")) s.setCurrentPhase(1);
            else if (lower.contains("associating") || lower.contains("migrating")) s.setCurrentPhase(2);
            else if (lower.contains("restoring ptr")) s.setCurrentPhase(3);

            for (Target t : s.getTargets()) {
                String id = t.getId();
                String label = t.getLabel();
                if ((id != null && message.contains(id)) || (label != null && message.contains(label))) {
                    if (lower.contains("success") || lower.contains("migrated")) {
                        t.markSuccess(message);
                    } else if (lower.contains("fail") || lower.contains("error")) {
                        t.markFailed(message);
                    } else {
                        t.markRunning(message);
                    }
                }
            }
        };

        MigrationResult r = switch (variant) {
            case ALL_SECONDARIES -> workflow.migrateSecondaryIps(
                    input.sourceInstanceId, input.targetInstanceId, input.preservePtrRecords, bridge);
            case SPECIFIC_IPS -> workflow.migrateSpecificIps(
                    input.allocationIds, input.targetInstanceId, input.preservePtrRecords, bridge);
        };

        s.setCurrentPhase(3);
        if (r != null) {
            if (r.migratedIps != null) {
                for (String ip : r.migratedIps) {
                    for (Target t : s.getTargets()) {
                        if (ip.equals(t.getLabel()) && t.getState() != Target.State.SUCCESS) {
                            t.markSuccess("migrated");
                        }
                    }
                }
            }
            if (r.failedIps != null) {
                for (String ip : r.failedIps) {
                    for (Target t : s.getTargets()) {
                        if (ip.equals(t.getLabel()) && t.getState() != Target.State.FAILED) {
                            t.markFailed("failed");
                        }
                    }
                }
            }
            s.logSuccess("Migrated: " + r.migratedCount + " / " + r.totalIpsToMigrate
                    + (r.failedCount > 0 ? " (" + r.failedCount + " failed)" : ""));
            if (r.ptrRecordsRestored > 0) s.logSuccess("PTR records restored: " + r.ptrRecordsRestored);
            if (r.error != null) s.logError(r.error);
        }
        return r;
    }

    @Override
    public String renderSummary(MigrationResult result) {
        if (result == null) return variant.title + " complete";
        return "Migrated " + result.migratedCount + " / " + result.totalIpsToMigrate
                + (result.ptrRecordsRestored > 0 ? " (PTR restored: " + result.ptrRecordsRestored + ")" : "")
                + (result.failedCount > 0 ? " — " + result.failedCount + " failed" : "");
    }
}
