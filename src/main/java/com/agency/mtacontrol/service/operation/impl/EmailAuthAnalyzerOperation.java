package com.agency.mtacontrol.service.operation.impl;

import com.agency.mtacontrol.service.dns.EmailAuthAnalyzerService;
import com.agency.mtacontrol.service.dns.EmailAuthAnalyzerService.EmailAuthReport;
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
 * Comprehensive email authentication analysis — SPF, DKIM, DMARC, MX records
 * with scoring and recommendations. Each check type is a Target; the final
 * score + recommendations are published as an artifact.
 */
public class EmailAuthAnalyzerOperation
        implements Operation<EmailAuthAnalyzerOperation.Input, EmailAuthReport> {

    public static class Input {
        public String domain;
        public List<String> dkimSelectors;
    }

    private final EmailAuthAnalyzerService service;

    public EmailAuthAnalyzerOperation(EmailAuthAnalyzerService service) {
        this.service = service;
    }

    public EmailAuthAnalyzerOperation() {
        this(new EmailAuthAnalyzerService());
    }

    @Override
    public OperationMetadata getMetadata() {
        return OperationMetadata.builder()
                .title("Email Auth Analysis")
                .description("Analyze SPF, DKIM, DMARC configuration and score email authentication.")
                .category("dns")
                .icon(FontAwesomeSolid.CERTIFICATE)
                .danger(OperationMetadata.Danger.SAFE)
                .actionLabel("Analyze")
                .build();
    }

    @Override
    public List<Phase> getPhases() {
        return List.of(
                Phase.of("SPF", "Analyze SPF record", FontAwesomeSolid.ENVELOPE),
                Phase.of("DKIM", "Check DKIM selectors", FontAwesomeSolid.KEY),
                Phase.of("DMARC", "Analyze DMARC policy", FontAwesomeSolid.SHIELD_ALT),
                Phase.of("Score", "Calculate overall score", FontAwesomeSolid.STAR));
    }

    @Override
    public List<Target> getTargets(Input input) {
        return List.of(
                Target.of("spf", "SPF Record", "TXT at " + input.domain),
                Target.of("dkim", "DKIM Records", "selector._domainkey." + input.domain),
                Target.of("dmarc", "DMARC Policy", "_dmarc." + input.domain),
                Target.of("mx", "MX Records", input.domain));
    }

    @Override
    public Plan plan(Input input, JobContext ctx) {
        return Plan.builder()
                .summary("Analyze email authentication for " + input.domain)
                .estimatedTime(Duration.ofSeconds(15))
                .addItem("SPF record lookup + policy analysis")
                .addItem("DKIM selector check" + (input.dkimSelectors != null
                        ? " (" + String.join(", ", input.dkimSelectors) + ")"
                        : " (common selectors)"))
                .addItem("DMARC policy analysis")
                .addItem("MX record check + overall scoring")
                .build();
    }

    @Override
    public EmailAuthReport execute(Input input, JobContext ctx) throws Exception {
        ExecutionState s = ctx.getState();

        // SPF
        s.setCurrentPhase(0);
        Target spfT = s.findTarget("spf");
        if (spfT != null) spfT.markRunning("Checking SPF...");
        s.logInfo("Analyzing SPF for " + input.domain);

        // DKIM
        s.setCurrentPhase(1);
        Target dkimT = s.findTarget("dkim");
        if (dkimT != null) dkimT.markRunning("Checking DKIM selectors...");

        // DMARC
        s.setCurrentPhase(2);
        Target dmarcT = s.findTarget("dmarc");
        if (dmarcT != null) dmarcT.markRunning("Checking DMARC...");

        // Run the full analysis (internally sequential but fast — DNS lookups)
        EmailAuthReport report = service.analyzeEmailAuth(input.domain, input.dkimSelectors);

        // Map results to targets
        if (report.getSpfAnalysis() != null) {
            var spf = report.getSpfAnalysis();
            if (spfT != null) {
                spfT.putAttribute("record", spf.getRawRecord() != null ? spf.getRawRecord() : "none");
                spfT.putAttribute("policy", spf.getPolicy() != null ? spf.getPolicy().name() : "—");
                if (spf.isValid()) spfT.markSuccess("Valid — " + spf.getPolicy());
                else spfT.markFailed(spf.isRecordFound() ? "Issues found" : "No SPF record");
            }
        }

        if (report.getDkimAnalyses() != null && !report.getDkimAnalyses().isEmpty()) {
            if (dkimT != null) {
                dkimT.putAttribute("selectors", String.valueOf(report.getDkimAnalyses().size()));
                dkimT.markSuccess(report.getDkimAnalyses().size() + " selector(s) found");
            }
        } else {
            if (dkimT != null) dkimT.markFailed("No DKIM selectors found");
        }

        if (report.getDmarcAnalysis() != null) {
            var dmarc = report.getDmarcAnalysis();
            if (dmarcT != null) {
                dmarcT.putAttribute("policy", dmarc.getPolicy() != null ? dmarc.getPolicy() : "—");
                if (dmarc.isRecordFound()) dmarcT.markSuccess("Policy: " + dmarc.getPolicy());
                else dmarcT.markFailed("No DMARC record");
            }
        }

        Target mxT = s.findTarget("mx");
        if (mxT != null) {
            int mxCount = report.getMxRecords() != null ? report.getMxRecords().size() : 0;
            if (mxCount > 0) mxT.markSuccess(mxCount + " MX record(s)");
            else mxT.markFailed("No MX records");
        }

        // Score
        s.setCurrentPhase(3);
        s.logSuccess("Score: " + report.getOverallScore() + "/100 for " + input.domain);

        // Publish artifact
        StringBuilder artifact = new StringBuilder();
        artifact.append("Domain: ").append(input.domain).append('\n');
        artifact.append("Score: ").append(report.getOverallScore()).append("/100\n\n");
        if (report.getRecommendations() != null) {
            artifact.append("Recommendations:\n");
            for (String rec : report.getRecommendations()) {
                artifact.append("• ").append(rec).append('\n');
            }
        }
        s.publishArtifact("email.auth.report", artifact.toString());

        return report;
    }

    @Override
    public String renderSummary(EmailAuthReport report) {
        if (report == null) return "Analysis complete";
        return report.getDomain() + ": " + report.getOverallScore() + "/100";
    }
}
