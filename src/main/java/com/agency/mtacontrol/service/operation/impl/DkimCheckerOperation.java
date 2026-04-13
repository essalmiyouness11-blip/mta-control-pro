package com.agency.mtacontrol.service.operation.impl;

import com.agency.mtacontrol.model.Credentials;
import com.agency.mtacontrol.model.Server;
import com.agency.mtacontrol.service.dkim.DkimService;
import com.agency.mtacontrol.service.dkim.DkimService.DkimStatusResult;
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
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * Check DKIM configuration status across multiple servers in parallel via SSH.
 * Each server is a Target; the status (PASS/PARTIAL/FAIL) and details
 * (key file, VMTA count, DNS match) are set as target attributes so a
 * custom table or the default target table renders them live.
 */
public class DkimCheckerOperation
        implements Operation<DkimCheckerOperation.Input, DkimCheckerOperation.Result> {

    public static class Input {
        public List<Server> servers = List.of();
        public String domain;
        public String selector = "mail";
        /** Resolves SSH credentials per server. */
        public java.util.function.Function<Server, Credentials.SshCredentials> credsResolver;
    }

    public static class Result {
        public int totalServers;
        public int passCount;
        public int partialCount;
        public int failCount;
        public List<DkimStatusResult> results = new ArrayList<>();
    }

    private final DkimService dkimService;

    public DkimCheckerOperation(DkimService dkimService) {
        this.dkimService = dkimService;
    }

    public DkimCheckerOperation() {
        this(new DkimService());
    }

    @Override
    public OperationMetadata getMetadata() {
        return OperationMetadata.builder()
                .title("Check DKIM status")
                .description("Verify DKIM configuration across servers via SSH.")
                .category("pmta")
                .icon(FontAwesomeSolid.STETHOSCOPE)
                .danger(OperationMetadata.Danger.SAFE)
                .actionLabel("Check")
                .build();
    }

    @Override
    public List<Phase> getPhases() {
        return List.of(
                Phase.of("SSH Connect", "Test connectivity", FontAwesomeSolid.NETWORK_WIRED),
                Phase.of("Check DKIM", "Verify key + config + DNS", FontAwesomeSolid.STETHOSCOPE));
    }

    @Override
    public List<Target> getTargets(Input input) {
        if (input == null || input.servers == null) return List.of();
        List<Target> out = new ArrayList<>(input.servers.size());
        for (Server s : input.servers) {
            String ip = s.getPrimaryPublicIp();
            Target t = Target.of(s.getId(), s.getDisplayName(), ip != null ? ip : "—", s);
            out.add(t);
        }
        return out;
    }

    @Override
    public Plan plan(Input input, JobContext ctx) {
        int n = input.servers != null ? input.servers.size() : 0;
        Plan.Builder b = Plan.builder()
                .summary("Check DKIM on " + n + " server(s) for domain " + input.domain
                        + " (selector: " + input.selector + ")")
                .estimatedTime(Duration.ofSeconds(Math.max(10, n * 5L)));
        for (Server s : input.servers) {
            b.addItem("→ " + s.getDisplayName() + " (" + s.getPrimaryPublicIp() + ")");
        }
        return b.build();
    }

    @Override
    public Result execute(Input input, JobContext ctx) throws Exception {
        ExecutionState s = ctx.getState();
        Result result = new Result();
        result.totalServers = input.servers.size();

        s.setCurrentPhase(0);
        s.logInfo("Checking DKIM status on " + input.servers.size() + " server(s)");
        s.logInfo("Domain: " + input.domain + " | Selector: " + input.selector);

        // Phase 1+2: Check in parallel
        s.setCurrentPhase(1);
        List<CompletableFuture<Void>> futures = new ArrayList<>();

        for (Server server : input.servers) {
            futures.add(CompletableFuture.runAsync(() -> {
                Target t = s.findTarget(server.getId());
                if (t != null) t.markRunning("Connecting...");

                Credentials.SshCredentials creds = input.credsResolver != null
                        ? input.credsResolver.apply(server) : null;
                if (creds == null) {
                    if (t != null) t.markFailed("No SSH credentials");
                    s.logError(server.getDisplayName() + ": no SSH credentials");
                    result.failCount++;
                    return;
                }

                try {
                    if (t != null) t.markRunning("Checking DKIM...");
                    DkimStatusResult status = dkimService.checkDkimStatus(creds, input.domain,
                            input.selector, null);
                    status.serverLabel = server.getDisplayName();
                    result.results.add(status);

                    // Set target attributes for rich display
                    if (t != null) {
                        t.putAttribute("status", status.getStatusLabel());
                        t.putAttribute("keyFile", status.keyFileExists ? "exists" : "missing");
                        t.putAttribute("vmtas", status.vmtasWithDkim + "/" + status.vmtasTotal);
                        t.putAttribute("dns", status.dnsRecordFound ? "found" : "missing");
                        t.putAttribute("match", status.dnsKeyMatchesServer ? "yes" : "no");

                        if (status.isFullyConfigured()) {
                            t.markSuccess("PASS — " + status.vmtasWithDkim + " VMTAs");
                            result.passCount++;
                        } else if (status.keyFileExists && status.dnsRecordFound) {
                            t.markSuccess("PARTIAL — " + String.join(", ", status.issues));
                            result.partialCount++;
                        } else {
                            t.markFailed("FAIL — " + String.join(", ", status.issues));
                            result.failCount++;
                        }
                    }

                    s.logInfo(server.getDisplayName() + ": " + status.getStatusLabel()
                            + " (key=" + (status.keyFileExists ? "✓" : "✗")
                            + " vmtas=" + status.vmtasWithDkim + "/" + status.vmtasTotal
                            + " dns=" + (status.dnsRecordFound ? "✓" : "✗") + ")");

                } catch (Exception e) {
                    if (t != null) t.markFailed(e.getMessage());
                    s.logError(server.getDisplayName() + ": " + e.getMessage());
                    result.failCount++;
                }
            }));
        }

        try {
            CompletableFuture.allOf(futures.toArray(new CompletableFuture[0]))
                    .get(120, TimeUnit.SECONDS);
        } catch (Exception e) {
            s.logError("Some checks timed out: " + e.getMessage());
        }

        s.logSuccess("DKIM check complete: " + result.passCount + " PASS, "
                + result.partialCount + " PARTIAL, " + result.failCount + " FAIL");
        return result;
    }

    @Override
    public String renderSummary(Result result) {
        if (result == null) return "Check complete";
        return result.passCount + " PASS / " + result.partialCount + " PARTIAL / "
                + result.failCount + " FAIL (of " + result.totalServers + ")";
    }
}
