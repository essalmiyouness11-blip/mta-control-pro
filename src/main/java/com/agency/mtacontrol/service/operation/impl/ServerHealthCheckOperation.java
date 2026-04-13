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
import com.agency.mtacontrol.service.ssh.ServerStatsFetcher;
import com.agency.mtacontrol.ui.components.ServerStatsWidget;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * Fetch live CPU, memory, and disk usage from servers via SSH in parallel.
 * Each server is a Target with attributes: cpu, memory, disk (as percentages).
 */
public class ServerHealthCheckOperation
        implements Operation<ServerHealthCheckOperation.Input, ServerHealthCheckOperation.Result> {

    public static class Input {
        public List<Server> servers = List.of();
        public java.util.function.Function<Server, Credentials.SshCredentials> credsResolver;
    }

    public static class ServerHealth {
        public String serverId;
        public String serverName;
        public double cpu;
        public double memory;
        public double disk;
        public boolean reachable;
        public String error;
    }

    public static class Result {
        public int totalServers;
        public int reachable;
        public int critical; // any metric > 90%
        public List<ServerHealth> stats = new ArrayList<>();
    }

    @Override
    public OperationMetadata getMetadata() {
        return OperationMetadata.builder()
                .title("Server Health Check")
                .description("Fetch live CPU, memory, and disk usage from servers via SSH.")
                .category("ops")
                .icon(FontAwesomeSolid.HEARTBEAT)
                .danger(OperationMetadata.Danger.SAFE)
                .actionLabel("Check Health")
                .build();
    }

    @Override
    public List<Phase> getPhases() {
        return List.of(Phase.of("Fetch Stats", "Query servers via SSH", FontAwesomeSolid.HEARTBEAT));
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
                .summary("Check health on " + input.servers.size() + " server(s)")
                .estimatedTime(Duration.ofSeconds(Math.max(5, input.servers.size() * 2L)))
                .build();
    }

    @Override
    public Result execute(Input input, JobContext ctx) throws Exception {
        ExecutionState s = ctx.getState();
        s.setCurrentPhase(0);
        Result result = new Result();
        result.totalServers = input.servers.size();

        s.logInfo("Checking health on " + input.servers.size() + " server(s)");

        List<CompletableFuture<Void>> futures = new ArrayList<>();
        for (Server server : input.servers) {
            futures.add(CompletableFuture.runAsync(() -> {
                Target t = s.findTarget(server.getId());
                if (t != null) t.markRunning("Connecting...");

                ServerHealth health = new ServerHealth();
                health.serverId = server.getId();
                health.serverName = server.getDisplayName();

                Credentials.SshCredentials creds = input.credsResolver != null
                        ? input.credsResolver.apply(server) : null;
                if (creds == null) {
                    health.error = "No SSH credentials";
                    if (t != null) t.markFailed("No credentials");
                    result.stats.add(health);
                    return;
                }

                try {
                    if (t != null) t.markRunning("Fetching stats...");
                    ServerStatsWidget.Stats stats = ServerStatsFetcher.fetch(creds);

                    if (stats != null) {
                        health.reachable = true;
                        health.cpu = stats.cpuPercent;
                        health.memory = stats.memoryPercent;
                        health.disk = stats.diskPercent;
                        result.reachable++;

                        boolean isCritical = health.cpu > 90 || health.memory > 90 || health.disk > 90;
                        if (isCritical) result.critical++;

                        if (t != null) {
                            t.putAttribute("cpu", String.format("%.0f%%", health.cpu));
                            t.putAttribute("memory", String.format("%.0f%%", health.memory));
                            t.putAttribute("disk", String.format("%.0f%%", health.disk));

                            String msg = String.format("CPU %.0f%% | Mem %.0f%% | Disk %.0f%%",
                                    health.cpu, health.memory, health.disk);
                            if (isCritical) t.markFailed(msg + " ⚠");
                            else t.markSuccess(msg);
                        }

                        s.logInfo(String.format("%s: CPU %.0f%% | Mem %.0f%% | Disk %.0f%%%s",
                                server.getDisplayName(), health.cpu, health.memory, health.disk,
                                isCritical ? " ⚠ CRITICAL" : ""));
                    } else {
                        health.error = "No stats returned";
                        if (t != null) t.markFailed("No response");
                        s.logWarn(server.getDisplayName() + ": No stats returned");
                    }
                } catch (Exception e) {
                    health.error = e.getMessage();
                    if (t != null) t.markFailed(e.getMessage());
                    s.logError(server.getDisplayName() + ": " + e.getMessage());
                }
                result.stats.add(health);
            }));
        }

        try {
            CompletableFuture.allOf(futures.toArray(new CompletableFuture[0]))
                    .get(60, TimeUnit.SECONDS);
        } catch (Exception e) {
            s.logWarn("Some health checks timed out");
        }

        s.logSuccess("Health check: " + result.reachable + "/" + result.totalServers + " reachable"
                + (result.critical > 0 ? ", " + result.critical + " CRITICAL" : ""));
        return result;
    }

    @Override
    public String renderSummary(Result result) {
        if (result == null) return "Check complete";
        return result.reachable + "/" + result.totalServers + " reachable"
                + (result.critical > 0 ? " — " + result.critical + " CRITICAL" : " — all healthy");
    }
}
