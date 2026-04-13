package com.agency.mtacontrol.service.operation.impl;

import com.agency.mtacontrol.model.IpAllocation;
import com.agency.mtacontrol.model.Server;
import com.agency.mtacontrol.service.ReportExportService;
import com.agency.mtacontrol.service.job.JobContext;
import com.agency.mtacontrol.service.operation.ExecutionState;
import com.agency.mtacontrol.service.operation.Operation;
import com.agency.mtacontrol.service.operation.OperationMetadata;
import com.agency.mtacontrol.service.operation.Phase;
import com.agency.mtacontrol.service.operation.Plan;
import com.agency.mtacontrol.service.operation.Target;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;

import java.io.File;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Export infrastructure and/or audit reports to HTML files.
 * Demonstrates the simplest possible Operation — single phase, two targets
 * (infra report + audit report), file I/O only.
 */
public class ReportExportOperation
        implements Operation<ReportExportOperation.Input, ReportExportOperation.Result> {

    public static class Input {
        public File outputDir;
        public boolean exportInfrastructure = true;
        public boolean exportAudit = true;
        public int auditDaysBack = 7;
        public List<Server> servers;
        public List<IpAllocation> elasticIps;
    }

    public static class Result {
        public List<File> generatedFiles = new ArrayList<>();
        public int successCount;
        public int failedCount;
    }

    @Override
    public OperationMetadata getMetadata() {
        return OperationMetadata.builder()
                .title("Export reports")
                .description("Generate HTML infrastructure and audit reports.")
                .category("ops")
                .icon(FontAwesomeSolid.FILE_EXPORT)
                .danger(OperationMetadata.Danger.SAFE)
                .actionLabel("Export")
                .build();
    }

    @Override
    public List<Phase> getPhases() {
        return List.of(Phase.of("Generate", "Write report files", FontAwesomeSolid.FILE_EXPORT));
    }

    @Override
    public List<Target> getTargets(Input input) {
        List<Target> out = new ArrayList<>();
        if (input.exportInfrastructure) out.add(Target.of("infra", "Infrastructure Report"));
        if (input.exportAudit) out.add(Target.of("audit", "Audit Report"));
        return out;
    }

    @Override
    public Plan plan(Input input, JobContext ctx) {
        Plan.Builder b = Plan.builder()
                .summary("Export reports to " + (input.outputDir != null ? input.outputDir.getAbsolutePath() : "default location"))
                .estimatedTime(Duration.ofSeconds(5));
        if (input.exportInfrastructure) b.addItem("Infrastructure report (servers + Elastic IPs)");
        if (input.exportAudit) b.addItem("Audit report (last " + input.auditDaysBack + " days)");
        return b.build();
    }

    @Override
    public Result execute(Input input, JobContext ctx) throws Exception {
        ExecutionState s = ctx.getState();
        s.setCurrentPhase(0);
        Result result = new Result();

        File dir = input.outputDir != null ? input.outputDir : new File(System.getProperty("java.io.tmpdir"));
        if (!dir.exists()) dir.mkdirs();

        if (input.exportInfrastructure) {
            Target t = s.findTarget("infra");
            if (t != null) t.markRunning("Generating...");
            File file = new File(dir, "infrastructure-report.html");
            s.logInfo("Writing infrastructure report to " + file.getAbsolutePath());
            boolean ok = ReportExportService.exportInfrastructureReport(file, input.servers, input.elasticIps);
            if (ok) {
                result.generatedFiles.add(file);
                result.successCount++;
                if (t != null) t.markSuccess(file.getName());
                s.logSuccess("Infrastructure report written: " + file.getAbsolutePath());
            } else {
                result.failedCount++;
                if (t != null) t.markFailed("Write failed");
                s.logError("Failed to write infrastructure report");
            }
        }

        if (input.exportAudit) {
            Target t = s.findTarget("audit");
            if (t != null) t.markRunning("Generating...");
            File file = new File(dir, "audit-report.html");
            s.logInfo("Writing audit report to " + file.getAbsolutePath());
            LocalDateTime from = LocalDateTime.now().minusDays(input.auditDaysBack);
            boolean ok = ReportExportService.exportAuditReport(file, from, LocalDateTime.now());
            if (ok) {
                result.generatedFiles.add(file);
                result.successCount++;
                if (t != null) t.markSuccess(file.getName());
                s.logSuccess("Audit report written: " + file.getAbsolutePath());
            } else {
                result.failedCount++;
                if (t != null) t.markFailed("Write failed");
                s.logError("Failed to write audit report");
            }
        }

        s.logSuccess("Export complete: " + result.successCount + " report(s) generated");
        return result;
    }

    @Override
    public String renderSummary(Result result) {
        if (result == null) return "Export complete";
        return result.successCount + " report(s) exported"
                + (result.failedCount > 0 ? ", " + result.failedCount + " failed" : "");
    }
}
