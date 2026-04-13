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

/**
 * Check PowerMTA service status across multiple servers in parallel via SSH.
 * Each server is a Target with attributes: running, version, uptime, queues, connections.
 */
public class PmtaStatusCheckOperation
        implements Operation<PmtaStatusCheckOperation.Input, PmtaStatusCheckOperation.Result> {

    public static class Input {
        public List<Server> servers = List.of();
        public java.util.function.Function<Server, Credentials.SshCredentials> credsResolver;
    }

    public static class ServerStatus {
        public String serverId;
        public String serverName;
        public boolean connected;
        public boolean running;
        public String version;
        public String uptime;
        public String queueCount;
        public String connectionCount;
        public String error;
    }

    public static class Result {
        public int totalServers;
        public int runningCount;
        public int downCount;
        public int unreachableCount;
        public List<ServerStatus> statuses = new ArrayList<>();
    }

    private final SshConnectionService sshService;

    public PmtaStatusCheckOperation() {
        this.sshService = new SshConnectionService();
    }

    @Override
    public OperationMetadata getMetadata() {
        return OperationMetadata.builder()
                .title("PMTA Status Check")
                .description("Check PowerMTA service status across servers via SSH.")
                .category("pmta")
                .icon(FontAwesomeSolid.HEARTBEAT)
                .danger(OperationMetadata.Danger.SAFE)
                .actionLabel("Check Status")
                .build();
    }

    @Override
    public List<Phase> getPhases() {
        return List.of(Phase.of("Check", "Query PMTA status via SSH", FontAwesomeSolid.HEARTBEAT));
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
                .summary("Check PMTA status on " + input.servers.size() + " server(s)")
                .estimatedTime(Duration.ofSeconds(Math.max(5, input.servers.size() * 3L)))
                .build();
    }

    @Override
    public Result execute(Input input, JobContext ctx) throws Exception {
        ExecutionState s = ctx.getState();
        s.setCurrentPhase(0);
        Result result = new Result();
        result.totalServers = input.servers.size();

        s.logInfo("Checking PMTA status on " + input.servers.size() + " server(s)");

        List<CompletableFuture<Void>> futures = new ArrayList<>();
        for (Server server : input.servers) {
            futures.add(CompletableFuture.runAsync(() -> {
                Target t = s.findTarget(server.getId());
                if (t != null) t.markRunning("Connecting...");

                ServerStatus status = new ServerStatus();
                status.serverId = server.getId();
                status.serverName = server.getDisplayName();

                Credentials.SshCredentials creds = input.credsResolver != null
                        ? input.credsResolver.apply(server) : null;
                if (creds == null) {
                    status.error = "No SSH credentials";
                    result.unreachableCount++;
                    if (t != null) t.markFailed("No credentials");
                    result.statuses.add(status);
                    return;
                }

                try {
                    if (t != null) t.markRunning("Querying PMTA...");

                    // Check if PMTA is running + get version/uptime/queues
                    SshConnectionService.CommandResult cmd = sshService.executeSudoCommand(creds,
                            "pmta show status 2>/dev/null && echo '---PMTA_RUNNING---' || echo '---PMTA_DOWN---'");

                    status.connected = true;
                    String output = cmd.stdout != null ? cmd.stdout : "";

                    if (output.contains("---PMTA_RUNNING---")) {
                        status.running = true;
                        result.runningCount++;

                        // Parse version
                        java.util.regex.Matcher vMatcher = java.util.regex.Pattern
                                .compile("version\\s+([\\d.]+)").matcher(output);
                        if (vMatcher.find()) status.version = vMatcher.group(1);

                        // Parse uptime
                        java.util.regex.Matcher uMatcher = java.util.regex.Pattern
                                .compile("uptime\\s+(.+)").matcher(output);
                        if (uMatcher.find()) status.uptime = uMatcher.group(1).trim();

                        if (t != null) {
                            t.putAttribute("status", "RUNNING");
                            t.putAttribute("version", status.version != null ? status.version : "—");
                            t.putAttribute("uptime", status.uptime != null ? status.uptime : "—");
                            t.markSuccess("Running" + (status.version != null ? " v" + status.version : ""));
                        }
                    } else {
                        status.running = false;
                        result.downCount++;
                        if (t != null) {
                            t.putAttribute("status", "DOWN");
                            t.markFailed("PMTA not running");
                        }
                    }

                    s.logInfo(server.getDisplayName() + ": "
                            + (status.running ? "RUNNING" : "DOWN")
                            + (status.version != null ? " v" + status.version : ""));

                } catch (Exception e) {
                    status.error = e.getMessage();
                    result.unreachableCount++;
                    if (t != null) t.markFailed(e.getMessage());
                    s.logError(server.getDisplayName() + ": " + e.getMessage());
                }

                result.statuses.add(status);
            }));
        }

        try {
            CompletableFuture.allOf(futures.toArray(new CompletableFuture[0]))
                    .get(60, TimeUnit.SECONDS);
        } catch (Exception e) {
            s.logWarn("Some checks timed out");
        }

        s.logSuccess("PMTA check: " + result.runningCount + " running, "
                + result.downCount + " down, " + result.unreachableCount + " unreachable");
        return result;
    }

    @Override
    public String renderSummary(Result result) {
        if (result == null) return "Check complete";
        return result.runningCount + " running / " + result.downCount + " down / "
                + result.unreachableCount + " unreachable (of " + result.totalServers + ")";
    }
}
