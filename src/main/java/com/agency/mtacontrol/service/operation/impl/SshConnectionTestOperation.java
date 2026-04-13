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
 * Test SSH connectivity to multiple servers in parallel. Each server is
 * a Target; result shows connected/failed + response time + OS info.
 */
public class SshConnectionTestOperation
        implements Operation<SshConnectionTestOperation.Input, SshConnectionTestOperation.Result> {

    public static class Input {
        public List<Server> servers = List.of();
        public java.util.function.Function<Server, Credentials.SshCredentials> credsResolver;
    }

    public static class Result {
        public int totalServers;
        public int connected;
        public int failed;
        public List<String> errors = new ArrayList<>();
    }

    private final SshConnectionService sshService;

    public SshConnectionTestOperation() {
        this.sshService = new SshConnectionService();
    }

    @Override
    public OperationMetadata getMetadata() {
        return OperationMetadata.builder()
                .title("SSH Connection Test")
                .description("Test SSH connectivity to servers in parallel.")
                .category("ops")
                .icon(FontAwesomeSolid.TERMINAL)
                .danger(OperationMetadata.Danger.SAFE)
                .actionLabel("Test")
                .build();
    }

    @Override
    public List<Phase> getPhases() {
        return List.of(Phase.of("Connect", "Test SSH connections", FontAwesomeSolid.TERMINAL));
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
                .summary("Test SSH to " + input.servers.size() + " server(s)")
                .estimatedTime(Duration.ofSeconds(Math.max(5, input.servers.size() * 2L)))
                .build();
    }

    @Override
    public Result execute(Input input, JobContext ctx) throws Exception {
        ExecutionState s = ctx.getState();
        s.setCurrentPhase(0);
        Result result = new Result();
        result.totalServers = input.servers.size();

        s.logInfo("Testing SSH connectivity to " + input.servers.size() + " server(s)");

        List<CompletableFuture<Void>> futures = new ArrayList<>();
        for (Server server : input.servers) {
            futures.add(CompletableFuture.runAsync(() -> {
                Target t = s.findTarget(server.getId());
                if (t != null) t.markRunning("Connecting...");

                Credentials.SshCredentials creds = input.credsResolver != null
                        ? input.credsResolver.apply(server) : null;
                if (creds == null) {
                    result.failed++;
                    result.errors.add(server.getDisplayName() + ": no credentials");
                    if (t != null) t.markFailed("No SSH credentials");
                    return;
                }

                long start = System.currentTimeMillis();
                try {
                    SshConnectionService.ConnectionInfo info = sshService.testConnection(creds);
                    long elapsed = System.currentTimeMillis() - start;

                    if (info.connected) {
                        result.connected++;
                        if (t != null) {
                            t.putAttribute("time", elapsed + "ms");
                            t.markSuccess("Connected (" + elapsed + "ms)");
                        }
                        s.logSuccess(server.getDisplayName() + ": connected in " + elapsed + "ms");
                    } else {
                        result.failed++;
                        String err = info.error != null ? info.error : "connection failed";
                        result.errors.add(server.getDisplayName() + ": " + err);
                        if (t != null) t.markFailed(err);
                        s.logError(server.getDisplayName() + ": " + err);
                    }
                } catch (Exception e) {
                    long elapsed = System.currentTimeMillis() - start;
                    result.failed++;
                    result.errors.add(server.getDisplayName() + ": " + e.getMessage());
                    if (t != null) t.markFailed(e.getMessage() + " (" + elapsed + "ms)");
                    s.logError(server.getDisplayName() + ": " + e.getMessage());
                }
            }));
        }

        try {
            CompletableFuture.allOf(futures.toArray(new CompletableFuture[0]))
                    .get(60, TimeUnit.SECONDS);
        } catch (Exception e) {
            s.logWarn("Some connection tests timed out");
        }

        s.logSuccess("SSH test: " + result.connected + " connected, " + result.failed + " failed");
        return result;
    }

    @Override
    public String renderSummary(Result result) {
        if (result == null) return "Test complete";
        return result.connected + " connected / " + result.failed + " failed (of " + result.totalServers + ")";
    }
}
