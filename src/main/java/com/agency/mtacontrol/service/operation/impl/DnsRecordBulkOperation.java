package com.agency.mtacontrol.service.operation.impl;

import com.agency.mtacontrol.service.dns.DnsProvider;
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
 * Bulk DNS record operations (create/update/delete) across any DNS provider.
 * Each record is a Target; supports A, TXT, and delete actions.
 */
public class DnsRecordBulkOperation
        implements Operation<DnsRecordBulkOperation.Input, DnsRecordBulkOperation.Result> {

    public enum Action { CREATE_A, CREATE_TXT, DELETE_A, DELETE_TXT }

    public static class RecordRequest {
        public String hostname;
        public String value;
        public int ttl = 3600;
        public Action action;

        public RecordRequest() {}
        public RecordRequest(Action action, String hostname, String value) {
            this.action = action;
            this.hostname = hostname;
            this.value = value;
        }
    }

    public static class Input {
        public DnsProvider dnsProvider;
        public String providerName;
        public String domain;
        public List<RecordRequest> records = List.of();
    }

    public static class Result {
        public int successCount;
        public int failedCount;
        public List<String> errors = new ArrayList<>();
    }

    @Override
    public OperationMetadata getMetadata() {
        return OperationMetadata.builder()
                .title("Bulk DNS Records")
                .description("Create, update, or delete DNS records in bulk.")
                .category("dns")
                .icon(FontAwesomeSolid.DATABASE)
                .danger(OperationMetadata.Danger.CAUTION)
                .actionLabel("Apply Records")
                .build();
    }

    @Override
    public List<Phase> getPhases() {
        return List.of(Phase.of("Apply", "Process DNS record changes", FontAwesomeSolid.DATABASE));
    }

    @Override
    public List<Target> getTargets(Input input) {
        List<Target> out = new ArrayList<>();
        for (int i = 0; i < input.records.size(); i++) {
            RecordRequest r = input.records.get(i);
            String label = r.action.name() + " " + r.hostname;
            String subtitle = r.value != null ? r.value : "";
            out.add(Target.of("rec-" + i, label, subtitle, r));
        }
        return out;
    }

    @Override
    public Plan plan(Input input, JobContext ctx) {
        Plan.Builder b = Plan.builder()
                .summary(input.records.size() + " DNS record change(s) on "
                        + (input.providerName != null ? input.providerName : "provider")
                        + " / " + (input.domain != null ? input.domain : "domain"))
                .estimatedTime(Duration.ofSeconds(Math.max(5, input.records.size() * 2L)));
        for (RecordRequest r : input.records) {
            b.addItem(r.action + " " + r.hostname + (r.value != null ? " = " + r.value : ""));
        }
        long deletes = input.records.stream().filter(r ->
                r.action == Action.DELETE_A || r.action == Action.DELETE_TXT).count();
        if (deletes > 0) b.addWarning(deletes + " record(s) will be DELETED");
        return b.build();
    }

    @Override
    public Result execute(Input input, JobContext ctx) throws Exception {
        ExecutionState s = ctx.getState();
        s.setCurrentPhase(0);
        Result result = new Result();
        DnsProvider provider = input.dnsProvider;

        if (provider == null) {
            s.logError("No DNS provider configured");
            throw new RuntimeException("DNS provider is null");
        }

        s.logInfo("Processing " + input.records.size() + " DNS record change(s)");

        for (int i = 0; i < input.records.size(); i++) {
            ctx.checkCancelled();
            RecordRequest r = input.records.get(i);
            Target t = s.findTarget("rec-" + i);
            if (t != null) t.markRunning(r.action.name() + "...");

            try {
                boolean ok = switch (r.action) {
                    case CREATE_A -> provider.setARecord(r.hostname, r.value, r.ttl);
                    case CREATE_TXT -> provider.setTxtRecord(r.hostname, r.value, r.ttl);
                    case DELETE_A -> provider.deleteARecord(r.hostname);
                    case DELETE_TXT -> provider.deleteTxtRecord(r.hostname);
                };

                if (ok) {
                    result.successCount++;
                    if (t != null) t.markSuccess(r.action.name());
                    s.logSuccess(r.action + " " + r.hostname + " ✓");
                } else {
                    result.failedCount++;
                    if (t != null) t.markFailed("Provider returned false");
                    s.logError(r.action + " " + r.hostname + " — failed");
                }
            } catch (Exception e) {
                result.failedCount++;
                result.errors.add(r.hostname + ": " + e.getMessage());
                if (t != null) t.markFailed(e.getMessage());
                s.logError(r.action + " " + r.hostname + " — " + e.getMessage());
            }

            s.pushProgress(i + 1, input.records.size());
        }

        s.logSuccess("DNS bulk: " + result.successCount + " succeeded, " + result.failedCount + " failed");
        return result;
    }

    @Override
    public String renderSummary(Result result) {
        if (result == null) return "Complete";
        return result.successCount + " succeeded" +
                (result.failedCount > 0 ? ", " + result.failedCount + " failed" : "");
    }
}
