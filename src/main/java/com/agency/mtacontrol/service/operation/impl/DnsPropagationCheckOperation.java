package com.agency.mtacontrol.service.operation.impl;

import com.agency.mtacontrol.service.dns.DnsPropagationService;
import com.agency.mtacontrol.service.dns.DnsPropagationService.PropagationReport;
import com.agency.mtacontrol.service.dns.DnsPropagationService.ResolverResult;
import com.agency.mtacontrol.service.dns.DnsVerificationService;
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
import java.util.Map;

/**
 * Check DNS propagation across 20+ global resolvers. Each resolver is a
 * Target showing propagated/not-propagated + response time. The artifact
 * pane shows the overall propagation percentage.
 */
public class DnsPropagationCheckOperation
        implements Operation<DnsPropagationCheckOperation.Input, PropagationReport> {

    public static class Input {
        public String hostname;
        public DnsVerificationService.RecordType recordType = DnsVerificationService.RecordType.A;
        public String expectedValue;
    }

    private final DnsPropagationService service;

    public DnsPropagationCheckOperation(DnsPropagationService service) {
        this.service = service;
    }

    public DnsPropagationCheckOperation() {
        this(new DnsPropagationService());
    }

    @Override
    public OperationMetadata getMetadata() {
        return OperationMetadata.builder()
                .title("DNS Propagation Check")
                .description("Check DNS record propagation across 20+ global resolvers.")
                .category("dns")
                .icon(FontAwesomeSolid.GLOBE)
                .danger(OperationMetadata.Danger.SAFE)
                .actionLabel("Check")
                .build();
    }

    @Override
    public List<Phase> getPhases() {
        return List.of(Phase.of("Query Resolvers", "Check propagation across global DNS", FontAwesomeSolid.GLOBE));
    }

    @Override
    public List<Target> getTargets(Input input) {
        List<Target> out = new ArrayList<>();
        for (Map.Entry<String, DnsPropagationService.ResolverInfo> entry :
                DnsPropagationService.GLOBAL_RESOLVERS.entrySet()) {
            DnsPropagationService.ResolverInfo info = entry.getValue();
            out.add(Target.of(entry.getKey(),
                    info.getName(),
                    info.getCountry() + " (" + info.getRegion() + ")",
                    entry.getKey()));
        }
        return out;
    }

    @Override
    public Plan plan(Input input, JobContext ctx) {
        int resolvers = DnsPropagationService.GLOBAL_RESOLVERS.size();
        return Plan.builder()
                .summary("Check " + input.hostname + " (" + input.recordType + ") across " + resolvers + " resolvers"
                        + (input.expectedValue != null ? " for value: " + input.expectedValue : ""))
                .estimatedTime(Duration.ofSeconds(15))
                .build();
    }

    @Override
    public PropagationReport execute(Input input, JobContext ctx) throws Exception {
        ExecutionState s = ctx.getState();
        s.setCurrentPhase(0);
        s.logInfo("Checking propagation: " + input.hostname + " (" + input.recordType + ")");
        if (input.expectedValue != null) s.logInfo("Expected value: " + input.expectedValue);

        // Mark all targets as running
        for (Target t : s.getTargets()) t.markRunning("Querying...");

        // Run the check (internally parallel)
        PropagationReport report = service.checkPropagation(
                input.hostname, input.recordType, input.expectedValue);

        // Map results back to targets
        if (report.getResults() != null) {
            for (ResolverResult rr : report.getResults()) {
                Target t = s.findTarget(rr.getResolverIp());
                if (t == null) continue;

                t.putAttribute("responseTime", rr.getResponseTimeMs() + "ms");
                t.putAttribute("propagated", rr.isPropagated() ? "YES" : "NO");

                if (rr.isSuccess() && rr.isPropagated()) {
                    String records = rr.getRecords() != null ? String.join(", ", rr.getRecords()) : "";
                    t.markSuccess(rr.getResponseTimeMs() + "ms — " + records);
                } else if (rr.isSuccess()) {
                    t.markFailed("Not propagated (" + rr.getResponseTimeMs() + "ms)");
                } else {
                    t.markFailed(rr.getError() != null ? rr.getError() : "Query failed");
                }
            }
        }

        s.logSuccess(String.format("Propagation: %.0f%% (%d/%d resolvers)",
                report.getPropagationPercentage(),
                report.getPropagatedCount(),
                report.getTotalResolvers()));

        // Publish propagation percentage as artifact
        s.publishArtifact("dns.propagation",
                String.format("%.0f%% propagated (%d/%d resolvers)\nAvg response: %dms",
                        report.getPropagationPercentage(),
                        report.getPropagatedCount(),
                        report.getTotalResolvers(),
                        report.getAverageResponseTimeMs()));

        return report;
    }

    @Override
    public String renderSummary(PropagationReport report) {
        if (report == null) return "Check complete";
        return String.format("%.0f%% propagated (%d/%d) — avg %dms",
                report.getPropagationPercentage(),
                report.getPropagatedCount(),
                report.getTotalResolvers(),
                report.getAverageResponseTimeMs());
    }
}
