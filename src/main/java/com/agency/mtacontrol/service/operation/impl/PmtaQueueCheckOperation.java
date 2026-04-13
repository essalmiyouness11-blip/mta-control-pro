package com.agency.mtacontrol.service.operation.impl;

import com.agency.mtacontrol.model.Credentials;
import com.agency.mtacontrol.model.Server;
import com.agency.mtacontrol.service.job.JobContext;
import com.agency.mtacontrol.service.operation.ExecutionState;
import com.agency.mtacontrol.service.operation.Operation;
import com.agency.mtacontrol.service.operation.OperationMetadata;
import com.agency.mtacontrol.service.operation.Phase;
import com.agency.mtacontrol.service.operation.Plan;
import com.agency.mtacontrol.service.operation.Target;
import com.agency.mtacontrol.service.ssh.SshConnectionService;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetch PMTA queue statistics from multiple servers via SSH in parallel.
 * Each server is a Target with attributes: totalQueues, totalRecipients, status.
 */
public class PmtaQueueCheckOperation
        implements Operation<PmtaQueueCheckOperation.Input, PmtaQueueCheckOperation.Result> {

    private static final Pattern QUEUE_LINE = Pattern.compile(
            "^\\s*(\\S+)\\s+(\\S+)\\s+(\\d+)\\s+(\\d+)\\s+.*$", Pattern.MULTILINE);

    public static class Input {
        public List<Server> servers = List.of();
        public java.util.function.Function<Server, Credentials.SshCredentials> credsResolver;
    }

    public static class ServerQueueStats {
        public String serverId;
        public String serverName;
        public int totalQueues;
        public long totalRecipients;
        public String error;
    }

    public static class Result {
        public int totalServers;
        public int reachable;
        public long totalRecipients;
        public List<ServerQueueStats> stats = new ArrayList<>();
    }

    private final SshConnectionService sshService;

    public PmtaQueueCheckOperation() {
        this.sshService = new SshConnectionService();
    }

    @Override
    public OperationMetadata getMetadata() {
        return OperationMetadata.builder()
                .title("PMTA Queue Stats")
                .description("Fetch queue statistics from PowerMTA servers via SSH.")
                .category("pmta")
                .icon(FontAwesomeSolid.INBOX)
                .danger(OperationMetadata.Danger.SAFE)
                .actionLabel("Fetch Queues")
                .build();
    }

    @Override
    public List<Phase> getPhases() {
        return List.of(Phase.of("Fetch", "Query pmta show queues via SSH", FontAwesomeSolid.INBOX));
    }

    @Override
    public List<Target> getTargets(Input input) {
        List<Target> out = new ArrayList<>();
        for (Server s : input.servers) {
            out.add(Target.of(s.getId(), s.getDisplayName(),
                    s.getPrimaryPublicIp() != null ? s.getPrimaryPublicIp() : "—", s));
        }
        return out;
    }

    @Override
    public Plan plan(Input input, JobContext ctx) {
        return Plan.builder()
                .summary("Fetch queue stats from " + input.servers.size() + " server(s)")
                .estimatedTime(Duration.ofSeconds(Math.max(5, input.servers.size() * 3L)))
                .build();
    }

    @Override
    public Result execute(Input input, JobContext ctx) throws Exception {
        ExecutionState s = ctx.getState();
        s.setCurrentPhase(0);
        Result result = new Result();
        result.totalServers = input.servers.size();

        s.logInfo("Fetching queue stats from " + input.servers.size() + " server(s)");

        List<CompletableFuture<Void>> futures = new ArrayList<>();
        for (Server server : input.servers) {
            futures.add(CompletableFuture.runAsync(() -> {
                Target t = s.findTarget(server.getId());
                if (t != null) t.markRunning("Connecting...");

                ServerQueueStats stats = new ServerQueueStats();
                stats.serverId = server.getId();
                stats.serverName = server.getDisplayName();

                Credentials.SshCredentials creds = input.credsResolver != null
                        ? input.credsResolver.apply(server) : null;
                if (creds == null) {
                    stats.error = "No SSH credentials";
                    if (t != null) t.markFailed("No credentials");
                    result.stats.add(stats);
                    return;
                }

                try {
                    if (t != null) t.markRunning("Querying queues...");
                    SshConnectionService.CommandResult cmd = sshService.executeCommand(creds, "pmta show queues");

                    if (cmd != null && cmd.isSuccess() && cmd.stdout != null) {
                        // Count queues and total recipients from output
                        Matcher m = QUEUE_LINE.matcher(cmd.stdout);
                        int queues = 0;
                        long recipients = 0;
                        while (m.find()) {
                            queues++;
                            try { recipients += Long.parseLong(m.group(3)); } catch (NumberFormatException ignored) {}
                        }
                        stats.totalQueues = queues;
                        stats.totalRecipients = recipients;
                        result.reachable++;
                        result.totalRecipients += recipients;

                        if (t != null) {
                            t.putAttribute("queues", String.valueOf(queues));
                            t.putAttribute("recipients", String.valueOf(recipients));
                            t.markSuccess(queues + " queues, " + recipients + " recipients");
                        }
                        s.logInfo(server.getDisplayName() + ": " + queues + " queues, " + recipients + " recipients");
                    } else {
                        stats.error = "Command failed";
                        if (t != null) t.markFailed("PMTA not responding");
                        s.logWarn(server.getDisplayName() + ": PMTA not responding");
                    }
                } catch (Exception e) {
                    stats.error = e.getMessage();
                    if (t != null) t.markFailed(e.getMessage());
                    s.logError(server.getDisplayName() + ": " + e.getMessage());
                }
                result.stats.add(stats);
            }));
        }

        try {
            CompletableFuture.allOf(futures.toArray(new CompletableFuture[0]))
                    .get(120, TimeUnit.SECONDS);
        } catch (Exception e) {
            s.logWarn("Some queue checks timed out");
        }

        s.logSuccess("Queue check: " + result.reachable + "/" + result.totalServers
                + " reachable, " + result.totalRecipients + " total recipients");
        return result;
    }

    @Override
    public String renderSummary(Result result) {
        if (result == null) return "Check complete";
        return result.reachable + "/" + result.totalServers + " servers, "
                + result.totalRecipients + " total recipients";
    }
}
