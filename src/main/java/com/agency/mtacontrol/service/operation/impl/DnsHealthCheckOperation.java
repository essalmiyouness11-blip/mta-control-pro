package com.agency.mtacontrol.service.operation.impl;

import com.agency.mtacontrol.service.dns.BlacklistMonitorService;
import com.agency.mtacontrol.service.dns.EmailDeliverabilityService;
import com.agency.mtacontrol.service.dns.EmailDeliverabilityService.FCrDNSResult;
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
 * Comprehensive DNS health check for a list of IPs: FCrDNS verification +
 * blacklist check per IP. Each IP is a Target with attributes showing
 * FCrDNS status (confirmed/failed), PTR hostname, and blacklist status.
 */
public class DnsHealthCheckOperation
        implements Operation<DnsHealthCheckOperation.Input, DnsHealthCheckOperation.Result> {

    public static class Input {
        public List<String> ips = List.of();
        public boolean checkBlacklists = true;
    }

    public static class IpHealth {
        public String ip;
        public boolean fcrdnsConfirmed;
        public String ptrHostname;
        public boolean blacklistClean;
        public int blacklistCount;
        public String error;
    }

    public static class Result {
        public int totalIps;
        public int fcrdnsPass;
        public int fcrdnsFail;
        public int blacklistClean;
        public int blacklistListed;
        public List<IpHealth> details = new ArrayList<>();
    }

    private final EmailDeliverabilityService deliverabilityService;
    private final BlacklistMonitorService blacklistService;

    public DnsHealthCheckOperation() {
        this.deliverabilityService = new EmailDeliverabilityService();
        this.blacklistService = new BlacklistMonitorService();
    }

    @Override
    public OperationMetadata getMetadata() {
        return OperationMetadata.builder()
                .title("DNS Health Check")
                .description("FCrDNS verification + blacklist check for each IP.")
                .category("dns")
                .icon(FontAwesomeSolid.HEARTBEAT)
                .danger(OperationMetadata.Danger.SAFE)
                .actionLabel("Check Health")
                .build();
    }

    @Override
    public List<Phase> getPhases() {
        return List.of(
                Phase.of("FCrDNS", "Forward-confirmed reverse DNS", FontAwesomeSolid.EXCHANGE_ALT),
                Phase.of("Blacklists", "RBL blacklist checks", FontAwesomeSolid.SHIELD_ALT));
    }

    @Override
    public List<Target> getTargets(Input input) {
        List<Target> out = new ArrayList<>();
        for (String ip : input.ips) out.add(Target.of(ip, ip, "pending"));
        return out;
    }

    @Override
    public Plan plan(Input input, JobContext ctx) {
        return Plan.builder()
                .summary("DNS health check on " + input.ips.size() + " IP(s)")
                .estimatedTime(Duration.ofSeconds(Math.max(10, input.ips.size() * 5L)))
                .addItem("FCrDNS: verify PTR → A record roundtrip for each IP")
                .addItem(input.checkBlacklists
                        ? "Blacklist: check each IP against 10+ RBLs"
                        : "Blacklist: skipped")
                .build();
    }

    @Override
    public Result execute(Input input, JobContext ctx) throws Exception {
        ExecutionState s = ctx.getState();
        Result result = new Result();
        result.totalIps = input.ips.size();

        // Phase 1: FCrDNS
        s.setCurrentPhase(0);
        s.logInfo("Checking FCrDNS for " + input.ips.size() + " IP(s)");

        List<FCrDNSResult> fcResults = deliverabilityService.checkFCrDNSBatch(input.ips);
        for (int i = 0; i < fcResults.size() && i < input.ips.size(); i++) {
            FCrDNSResult fc = fcResults.get(i);
            String ip = input.ips.get(i);
            Target t = s.findTarget(ip);

            IpHealth health = new IpHealth();
            health.ip = ip;
            health.fcrdnsConfirmed = fc.confirmed;
            health.ptrHostname = fc.ptrHostname;

            if (t != null) {
                t.putAttribute("fcrdns", fc.confirmed ? "PASS" : "FAIL");
                t.putAttribute("ptr", fc.ptrHostname != null ? fc.ptrHostname : "none");
                t.markRunning(fc.confirmed ? "FCrDNS ✓" : "FCrDNS ✗");
            }

            if (fc.confirmed) result.fcrdnsPass++;
            else result.fcrdnsFail++;

            s.logInfo(ip + ": FCrDNS " + fc.getStatus()
                    + (fc.ptrHostname != null ? " (PTR: " + fc.ptrHostname + ")" : ""));

            result.details.add(health);
            s.pushProgress(i + 1, input.ips.size() * (input.checkBlacklists ? 2 : 1));
        }

        // Phase 2: Blacklists
        if (input.checkBlacklists) {
            s.setCurrentPhase(1);
            s.logInfo("Checking blacklists...");

            for (int i = 0; i < input.ips.size(); i++) {
                ctx.checkCancelled();
                String ip = input.ips.get(i);
                Target t = s.findTarget(ip);
                IpHealth health = i < result.details.size() ? result.details.get(i) : new IpHealth();

                try {
                    var blResult = blacklistService.checkIp(ip);
                    health.blacklistClean = blResult.clean;
                    health.blacklistCount = blResult.listedOn.size();

                    if (t != null) {
                        t.putAttribute("blacklist", blResult.clean ? "CLEAN" : "LISTED(" + blResult.listedOn.size() + ")");
                        boolean allGood = health.fcrdnsConfirmed && health.blacklistClean;
                        if (allGood) t.markSuccess("FCrDNS ✓ | Clean");
                        else if (health.fcrdnsConfirmed) t.markFailed("FCrDNS ✓ | LISTED on " + blResult.listedOn.size());
                        else if (health.blacklistClean) t.markFailed("FCrDNS ✗ | Clean");
                        else t.markFailed("FCrDNS ✗ | LISTED on " + blResult.listedOn.size());
                    }

                    if (blResult.clean) result.blacklistClean++;
                    else result.blacklistListed++;

                } catch (Exception e) {
                    health.error = e.getMessage();
                    if (t != null) t.markFailed("Blacklist check error: " + e.getMessage());
                }

                s.pushProgress(input.ips.size() + i + 1, input.ips.size() * 2);
            }
        } else {
            // Skip blacklist — mark all targets final based on FCrDNS only
            for (String ip : input.ips) {
                Target t = s.findTarget(ip);
                if (t != null && t.getState() != Target.State.SUCCESS && t.getState() != Target.State.FAILED) {
                    boolean fc = "PASS".equals(t.getAttribute("fcrdns"));
                    if (fc) t.markSuccess("FCrDNS ✓");
                    else t.markFailed("FCrDNS ✗");
                }
            }
        }

        s.logSuccess("DNS Health: FCrDNS " + result.fcrdnsPass + "/" + result.totalIps + " pass"
                + (input.checkBlacklists ? ", Blacklists " + result.blacklistClean + "/" + result.totalIps + " clean" : ""));
        return result;
    }

    @Override
    public String renderSummary(Result result) {
        if (result == null) return "Check complete";
        return "FCrDNS: " + result.fcrdnsPass + "/" + result.totalIps
                + " | Blacklist: " + result.blacklistClean + "/" + result.totalIps;
    }
}
