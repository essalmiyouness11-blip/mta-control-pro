package com.agency.mtacontrol.service.operation.impl;

import com.agency.mtacontrol.service.dns.BlacklistMonitorService;
import com.agency.mtacontrol.service.dns.BlacklistMonitorService.BlacklistCheckResult;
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
 * Check multiple IPs against 10+ RBL blacklists in parallel.
 * Each IP is a Target; status shows CLEAN or LISTED + which lists.
 * Per-IP attributes: {@code "status"} (CLEAN/LISTED), {@code "lists"}
 * (comma-separated blacklist names), {@code "count"} (N/total).
 */
public class BlacklistCheckOperation
        implements Operation<BlacklistCheckOperation.Input, BlacklistCheckOperation.Result> {

    public static class Input {
        public List<String> ips = List.of();
    }

    public static class Result {
        public int totalIps;
        public int cleanCount;
        public int listedCount;
        public List<BlacklistCheckResult> results = new ArrayList<>();
    }

    private final BlacklistMonitorService service;

    public BlacklistCheckOperation(BlacklistMonitorService service) {
        this.service = service;
    }

    public BlacklistCheckOperation() {
        this(new BlacklistMonitorService());
    }

    @Override
    public OperationMetadata getMetadata() {
        return OperationMetadata.builder()
                .title("Blacklist check")
                .description("Check IPs against " + BlacklistMonitorService.getBlacklists().length + " RBL blacklists.")
                .category("dns")
                .icon(FontAwesomeSolid.SHIELD_ALT)
                .danger(OperationMetadata.Danger.SAFE)
                .actionLabel("Check")
                .build();
    }

    @Override
    public List<Phase> getPhases() {
        return List.of(Phase.of("Check RBLs", "Query blacklists for each IP", FontAwesomeSolid.SHIELD_ALT));
    }

    @Override
    public List<Target> getTargets(Input input) {
        if (input == null || input.ips == null) return List.of();
        List<Target> out = new ArrayList<>(input.ips.size());
        for (String ip : input.ips) {
            out.add(Target.of(ip, ip, "pending", null));
        }
        return out;
    }

    @Override
    public Plan plan(Input input, JobContext ctx) {
        int n = input.ips != null ? input.ips.size() : 0;
        int lists = BlacklistMonitorService.getBlacklists().length;
        return Plan.builder()
                .summary("Check " + n + " IP(s) against " + lists + " blacklists")
                .estimatedTime(Duration.ofSeconds(Math.max(5, n * 3L)))
                .build();
    }

    @Override
    public Result execute(Input input, JobContext ctx) throws Exception {
        ExecutionState s = ctx.getState();
        s.setCurrentPhase(0);
        Result result = new Result();
        result.totalIps = input.ips.size();

        s.logInfo("Checking " + input.ips.size() + " IP(s) against "
                + BlacklistMonitorService.getBlacklists().length + " blacklists");

        List<CompletableFuture<Void>> futures = new ArrayList<>();
        for (String ip : input.ips) {
            futures.add(CompletableFuture.runAsync(() -> {
                Target t = s.findTarget(ip);
                if (t != null) t.markRunning("Querying RBLs...");

                try {
                    BlacklistCheckResult check = service.checkIp(ip);
                    result.results.add(check);

                    if (t != null) {
                        t.putAttribute("status", check.clean ? "CLEAN" : "LISTED");
                        t.putAttribute("lists", check.clean ? "—"
                                : String.join(", ", check.listedOn));
                        t.putAttribute("count", check.listedOn.size() + "/" + check.totalChecked);

                        if (check.clean) {
                            t.markSuccess("CLEAN (" + check.totalChecked + " lists)");
                            result.cleanCount++;
                        } else {
                            t.markFailed("LISTED on " + check.listedOn.size() + " list(s)");
                            result.listedCount++;
                        }
                    }

                    s.logInfo(ip + ": " + check.getStatusText());
                } catch (Exception e) {
                    if (t != null) t.markFailed(e.getMessage());
                    s.logError(ip + ": " + e.getMessage());
                    result.listedCount++;
                }
            }));
        }

        try {
            CompletableFuture.allOf(futures.toArray(new CompletableFuture[0]))
                    .get(120, TimeUnit.SECONDS);
        } catch (Exception e) {
            s.logWarn("Some checks timed out: " + e.getMessage());
        }

        s.pushProgress(1.0);
        s.logSuccess("Blacklist check complete: " + result.cleanCount + " clean, "
                + result.listedCount + " listed (of " + result.totalIps + ")");
        return result;
    }

    @Override
    public String renderSummary(Result result) {
        if (result == null) return "Check complete";
        return result.cleanCount + " clean / " + result.listedCount + " listed (of " + result.totalIps + ")";
    }
}
