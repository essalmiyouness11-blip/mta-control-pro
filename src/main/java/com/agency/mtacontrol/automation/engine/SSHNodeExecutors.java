package com.agency.mtacontrol.automation.engine;

import com.agency.mtacontrol.automation.model.WorkflowNode;
import com.agency.mtacontrol.model.Credentials;
import com.agency.mtacontrol.model.Server;
import com.agency.mtacontrol.model.Vault;
import com.agency.mtacontrol.security.VaultService;
import com.agency.mtacontrol.service.ssh.SshConnectionService;
import com.agency.mtacontrol.service.ssh.SshCredentialResolver;
import com.agency.mtacontrol.service.ssh.SshConnectionService.CommandResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;
import java.util.regex.Pattern;

/**
 * Node executors for SSH operations.
 * Supports command execution, file operations, and PMTA management.
 */
public class SSHNodeExecutors {

    private static final Logger log = LoggerFactory.getLogger(SSHNodeExecutors.class);

    private final VaultService vaultService;
    private final SshConnectionService sshService;

    // Security: Validation patterns for user-supplied parameters
    private static final Pattern VALID_QUEUE_NAME = Pattern.compile("^[a-zA-Z0-9_\\-./]+$");
    private static final Pattern VALID_HOSTNAME = Pattern.compile("^[a-zA-Z0-9][a-zA-Z0-9\\-.]+[a-zA-Z0-9]$");

    public SSHNodeExecutors(VaultService vaultService) {
        this.vaultService = vaultService;
        this.sshService = new SshConnectionService();
    }

    public SSHNodeExecutors(VaultService vaultService, SshConnectionService sshService) {
        this.vaultService = vaultService;
        this.sshService = sshService;
    }

    /**
     * Register all SSH node executors with the workflow executor.
     */
    public void registerExecutors(WorkflowExecutor executor) {
        executor.registerExecutor("ssh_execute_command", new ExecuteCommandExecutor());
        executor.registerExecutor("ssh_sudo_command", new SudoCommandExecutor());
        executor.registerExecutor("ssh_upload_file", new UploadFileExecutor());
        executor.registerExecutor("ssh_download_file", new DownloadFileExecutor());
        executor.registerExecutor("ssh_pmta_restart", new PmtaRestartExecutor());
        executor.registerExecutor("ssh_pmta_reload", new PmtaReloadExecutor());
        executor.registerExecutor("ssh_pmta_status", new PmtaStatusExecutor());
        executor.registerExecutor("ssh_pmta_flush", new PmtaFlushExecutor());
        executor.registerExecutor("ssh_rbl_check", new RblCheckExecutor());
        executor.registerExecutor("ssh_test_connection", new TestConnectionExecutor());

        log.info("Registered {} SSH node executors", 10);
    }

    // ==================== Execute Command ====================

    private class ExecuteCommandExecutor implements NodeExecutor<WorkflowNode> {
        @Override
        public NodeExecutionResult execute(WorkflowNode node, ExecutionContext context) {
            String server = resolveValue(node.getConfigValue("server", ""), context);
            String command = resolveValue(node.getConfigValue("command", ""), context);
            int timeout = node.getConfigValue("timeout", 60);

            if (server.isEmpty()) {
                return NodeExecutionResult.failure("Server is required");
            }
            if (command.isEmpty()) {
                return NodeExecutionResult.failure("Command is required");
            }

            log.info("Executing SSH command on {}: {}", server, command);

            Credentials.SshCredentials creds = getSshCredentials(server);
            if (creds == null) {
                return NodeExecutionResult.failure("SSH credentials not found for server: " + server);
            }

            CommandResult result = sshService.executeCommand(creds, command, timeout);

            Map<String, Object> output = new HashMap<>();
            output.put("server", server);
            output.put("command", command);
            output.put("exitCode", result.exitCode);
            output.put("stdout", result.stdout);
            output.put("stderr", result.stderr);
            output.put("executionTimeMs", result.executionTimeMs);

            if (result.isSuccess()) {
                return NodeExecutionResult.success(
                        "Command executed (exit " + result.exitCode + ")",
                        output
                );
            } else {
                return NodeExecutionResult.failure(
                        "Command failed: " + (result.error != null ? result.error : result.stderr)
                );
            }
        }
    }

    // ==================== Execute Sudo Command ====================

    private class SudoCommandExecutor implements NodeExecutor<WorkflowNode> {
        @Override
        public NodeExecutionResult execute(WorkflowNode node, ExecutionContext context) {
            String server = resolveValue(node.getConfigValue("server", ""), context);
            String command = resolveValue(node.getConfigValue("command", ""), context);

            if (server.isEmpty()) {
                return NodeExecutionResult.failure("Server is required");
            }
            if (command.isEmpty()) {
                return NodeExecutionResult.failure("Command is required");
            }

            log.info("Executing sudo command on {}: {}", server, command);

            Credentials.SshCredentials creds = getSshCredentials(server);
            if (creds == null) {
                return NodeExecutionResult.failure("SSH credentials not found for server: " + server);
            }

            CommandResult result = sshService.executeSudoCommand(creds, command);

            Map<String, Object> output = new HashMap<>();
            output.put("server", server);
            output.put("command", command);
            output.put("exitCode", result.exitCode);
            output.put("stdout", result.stdout);
            output.put("stderr", result.stderr);

            if (result.isSuccess()) {
                return NodeExecutionResult.success(
                        "Sudo command executed (exit " + result.exitCode + ")",
                        output
                );
            } else {
                return NodeExecutionResult.failure(
                        "Sudo command failed: " + (result.error != null ? result.error : result.stderr)
                );
            }
        }
    }

    // ==================== Upload File ====================

    private class UploadFileExecutor implements NodeExecutor<WorkflowNode> {
        @Override
        public NodeExecutionResult execute(WorkflowNode node, ExecutionContext context) {
            String server = resolveValue(node.getConfigValue("server", ""), context);
            String remotePath = resolveValue(node.getConfigValue("remotePath", ""), context);
            String content = resolveValue(node.getConfigValue("content", ""), context);
            boolean sudo = Boolean.TRUE.equals(node.getConfigValue("sudo", false));

            if (server.isEmpty()) {
                return NodeExecutionResult.failure("Server is required");
            }
            if (remotePath.isEmpty()) {
                return NodeExecutionResult.failure("Remote path is required");
            }
            if (content.isEmpty()) {
                return NodeExecutionResult.failure("Content is required");
            }

            log.info("Uploading file to {} on {}", remotePath, server);

            Credentials.SshCredentials creds = getSshCredentials(server);
            if (creds == null) {
                return NodeExecutionResult.failure("SSH credentials not found for server: " + server);
            }

            CommandResult result = sshService.writeFile(creds, remotePath, content, sudo);

            Map<String, Object> output = new HashMap<>();
            output.put("server", server);
            output.put("remotePath", remotePath);
            output.put("size", content.length());

            if (result.isSuccess()) {
                return NodeExecutionResult.success(
                        "File uploaded: " + remotePath,
                        output
                );
            } else {
                return NodeExecutionResult.failure(
                        "Upload failed: " + (result.error != null ? result.error : result.stderr)
                );
            }
        }
    }

    // ==================== Download File ====================

    private class DownloadFileExecutor implements NodeExecutor<WorkflowNode> {
        @Override
        public NodeExecutionResult execute(WorkflowNode node, ExecutionContext context) {
            String server = resolveValue(node.getConfigValue("server", ""), context);
            String remotePath = resolveValue(node.getConfigValue("remotePath", ""), context);
            boolean sudo = Boolean.TRUE.equals(node.getConfigValue("sudo", false));

            if (server.isEmpty()) {
                return NodeExecutionResult.failure("Server is required");
            }
            if (remotePath.isEmpty()) {
                return NodeExecutionResult.failure("Remote path is required");
            }

            log.info("Downloading file {} from {}", remotePath, server);

            Credentials.SshCredentials creds = getSshCredentials(server);
            if (creds == null) {
                return NodeExecutionResult.failure("SSH credentials not found for server: " + server);
            }

            CommandResult result = sshService.readFile(creds, remotePath, sudo);

            Map<String, Object> output = new HashMap<>();
            output.put("server", server);
            output.put("remotePath", remotePath);
            output.put("content", result.stdout);

            if (result.isSuccess()) {
                return NodeExecutionResult.success(
                        "File downloaded: " + remotePath,
                        output
                );
            } else {
                return NodeExecutionResult.failure(
                        "Download failed: " + (result.error != null ? result.error : result.stderr)
                );
            }
        }
    }

    // ==================== PMTA Restart ====================

    private class PmtaRestartExecutor implements NodeExecutor<WorkflowNode> {
        @Override
        public NodeExecutionResult execute(WorkflowNode node, ExecutionContext context) {
            String server = resolveValue(node.getConfigValue("server", ""), context);
            boolean waitForReady = Boolean.TRUE.equals(node.getConfigValue("waitForReady", true));

            if (server.isEmpty()) {
                return NodeExecutionResult.failure("Server is required");
            }

            log.info("Restarting PMTA on {}", server);

            Credentials.SshCredentials creds = getSshCredentials(server);
            if (creds == null) {
                return NodeExecutionResult.failure("SSH credentials not found for server: " + server);
            }

            // Restart PMTA (try systemctl first, then service)
            CommandResult result = sshService.executeSudoCommand(creds,
                    "systemctl restart pmta 2>/dev/null || service pmta restart");

            if (!result.isSuccess()) {
                return NodeExecutionResult.failure("PMTA restart failed: " +
                        (result.stderr != null && !result.stderr.isEmpty() ? result.stderr : result.error));
            }

            // Optionally wait for PMTA to be ready
            if (waitForReady) {
                try {
                    Thread.sleep(3000); // Wait 3 seconds
                    CommandResult statusResult = sshService.executeSudoCommand(creds,
                            "systemctl is-active pmta 2>/dev/null || pidof pmtad >/dev/null 2>&1 && echo active");
                    String output2 = statusResult.stdout != null ? statusResult.stdout.trim() : "";
                    if (!output2.contains("active")) {
                        return NodeExecutionResult.failure("PMTA did not start properly: " +
                                (statusResult.stderr != null ? statusResult.stderr : statusResult.stdout));
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return NodeExecutionResult.failure("Interrupted while waiting for PMTA");
                }
            }

            Map<String, Object> output = new HashMap<>();
            output.put("server", server);
            output.put("action", "restart");
            output.put("success", true);

            return NodeExecutionResult.success("PMTA restarted on " + server, output);
        }
    }

    // ==================== PMTA Reload ====================

    private class PmtaReloadExecutor implements NodeExecutor<WorkflowNode> {
        @Override
        public NodeExecutionResult execute(WorkflowNode node, ExecutionContext context) {
            String server = resolveValue(node.getConfigValue("server", ""), context);

            if (server.isEmpty()) {
                return NodeExecutionResult.failure("Server is required");
            }

            log.info("Reloading PMTA config on {}", server);

            Credentials.SshCredentials creds = getSshCredentials(server);
            if (creds == null) {
                return NodeExecutionResult.failure("SSH credentials not found for server: " + server);
            }

            // Try systemctl reload (SIGHUP) first, then SIGHUP directly, then restart
            CommandResult result = sshService.executeSudoCommand(creds, "systemctl reload pmta 2>&1");

            if (result.exitCode != 0) {
                // Fallback: send SIGHUP directly to pmtad
                result = sshService.executeSudoCommand(creds,
                        "kill -HUP $(pidof pmtad 2>/dev/null || cat /var/run/pmta.pid 2>/dev/null) 2>&1");
            }

            if (result.exitCode != 0) {
                // Last resort: full restart
                result = sshService.executeSudoCommand(creds,
                        "systemctl restart pmta 2>&1 || service pmta restart 2>&1");
            }

            Map<String, Object> output = new HashMap<>();
            output.put("server", server);
            output.put("action", "reload");
            output.put("stdout", result.stdout);

            if (result.exitCode == 0) {
                return NodeExecutionResult.success("PMTA reloaded on " + server, output);
            } else {
                String error = result.stderr != null && !result.stderr.isEmpty() ? result.stderr : result.stdout;
                return NodeExecutionResult.failure("PMTA reload failed: " + error);
            }
        }
    }

    // ==================== PMTA Status ====================

    private class PmtaStatusExecutor implements NodeExecutor<WorkflowNode> {
        @Override
        public NodeExecutionResult execute(WorkflowNode node, ExecutionContext context) {
            String server = resolveValue(node.getConfigValue("server", ""), context);

            if (server.isEmpty()) {
                return NodeExecutionResult.failure("Server is required");
            }

            log.info("Getting PMTA status on {}", server);

            Credentials.SshCredentials creds = getSshCredentials(server);
            if (creds == null) {
                return NodeExecutionResult.failure("SSH credentials not found for server: " + server);
            }

            CommandResult result = sshService.executeSudoCommand(creds, "pmta status");

            Map<String, Object> output = new HashMap<>();
            output.put("server", server);
            output.put("status", result.stdout);
            output.put("running", result.isSuccess());

            // Parse some basic stats from status output
            if (result.stdout != null) {
                output.put("statusDetails", parsepmtaStatus(result.stdout));
            }

            if (result.isSuccess()) {
                return NodeExecutionResult.success("PMTA running on " + server, output);
            } else {
                return NodeExecutionResult.success("PMTA not running on " + server, output, "stopped");
            }
        }

        private Map<String, String> parsepmtaStatus(String output) {
            Map<String, String> stats = new HashMap<>();
            for (String line : output.split("\n")) {
                if (line.contains(":")) {
                    String[] parts = line.split(":", 2);
                    if (parts.length == 2) {
                        stats.put(parts[0].trim(), parts[1].trim());
                    }
                }
            }
            return stats;
        }
    }

    // ==================== PMTA Flush Queue ====================

    private class PmtaFlushExecutor implements NodeExecutor<WorkflowNode> {
        @Override
        public NodeExecutionResult execute(WorkflowNode node, ExecutionContext context) {
            String server = resolveValue(node.getConfigValue("server", ""), context);
            String queue = resolveValue(node.getConfigValue("queue", "*"), context);

            if (server.isEmpty()) {
                return NodeExecutionResult.failure("Server is required");
            }

            log.info("Flushing PMTA queue {} on {}", queue, server);

            // Security: Validate queue name to prevent command injection
            if (!"*".equals(queue) && !VALID_QUEUE_NAME.matcher(queue).matches()) {
                return NodeExecutionResult.failure("Invalid queue name: " + queue + ". Only alphanumeric, hyphens, underscores, dots, and slashes are allowed.");
            }

            Credentials.SshCredentials creds = getSshCredentials(server);
            if (creds == null) {
                return NodeExecutionResult.failure("SSH credentials not found for server: " + server);
            }

            String command = queue.equals("*") ? "pmta flush" : "pmta flush " + queue;
            CommandResult result = sshService.executeSudoCommand(creds, command);

            Map<String, Object> output = new HashMap<>();
            output.put("server", server);
            output.put("queue", queue);
            output.put("stdout", result.stdout);

            if (result.isSuccess()) {
                return NodeExecutionResult.success("PMTA queue flushed on " + server, output);
            } else {
                return NodeExecutionResult.failure("PMTA flush failed: " + result.stderr);
            }
        }
    }

    // ==================== RBL Check ====================

    private class RblCheckExecutor implements NodeExecutor<WorkflowNode> {
        @Override
        public NodeExecutionResult execute(WorkflowNode node, ExecutionContext context) {
            String ipAddress = resolveValue(node.getConfigValue("ipAddress", ""), context);
            String rblServer = resolveValue(node.getConfigValue("rblServer", "zen.spamhaus.org"), context);

            // Try to get IP from previous node
            if (ipAddress.isEmpty()) {
                Map<String, Object> lastOutput = context.getLastOutput();
                if (lastOutput != null && lastOutput.containsKey("publicIp")) {
                    ipAddress = lastOutput.get("publicIp").toString();
                }
            }

            if (ipAddress.isEmpty()) {
                return NodeExecutionResult.failure("IP address is required");
            }

            log.info("Checking RBL status for {} on {}", ipAddress, rblServer);

            // Security: Validate RBL server hostname to prevent DNS injection
            if (!VALID_HOSTNAME.matcher(rblServer).matches()) {
                return NodeExecutionResult.failure("Invalid RBL server hostname: " + rblServer);
            }

            // Reverse the IP for RBL lookup
            String[] octets = ipAddress.split("\\.");
            if (octets.length != 4) {
                return NodeExecutionResult.failure("Invalid IP address format");
            }
            String reversedIp = octets[3] + "." + octets[2] + "." + octets[1] + "." + octets[0];
            String lookupHost = reversedIp + "." + rblServer;

            boolean isListed = false;
            String rblResult = "Clean";

            try {
                java.net.InetAddress[] addresses = java.net.InetAddress.getAllByName(lookupHost);
                if (addresses.length > 0) {
                    isListed = true;
                    rblResult = "Listed: " + addresses[0].getHostAddress();
                }
            } catch (java.net.UnknownHostException e) {
                // Not listed - this is the expected case for clean IPs
                isListed = false;
                rblResult = "Clean";
            }

            Map<String, Object> output = new HashMap<>();
            output.put("ipAddress", ipAddress);
            output.put("rblServer", rblServer);
            output.put("isListed", isListed);
            output.put("result", rblResult);

            if (isListed) {
                return NodeExecutionResult.success(
                        "IP " + ipAddress + " is LISTED on " + rblServer,
                        output,
                        "listed"
                );
            } else {
                return NodeExecutionResult.success(
                        "IP " + ipAddress + " is clean on " + rblServer,
                        output,
                        "clean"
                );
            }
        }
    }

    // ==================== Test SSH Connection ====================

    private class TestConnectionExecutor implements NodeExecutor<WorkflowNode> {
        @Override
        public NodeExecutionResult execute(WorkflowNode node, ExecutionContext context) {
            String server = resolveValue(node.getConfigValue("server", ""), context);

            if (server.isEmpty()) {
                return NodeExecutionResult.failure("Server is required");
            }

            log.info("Testing SSH connection to {}", server);

            Credentials.SshCredentials creds = getSshCredentials(server);
            if (creds == null) {
                return NodeExecutionResult.failure("SSH credentials not found for server: " + server);
            }

            // Simple test command
            CommandResult result = sshService.executeCommand(creds, "echo 'Connection OK' && hostname", 10);

            Map<String, Object> output = new HashMap<>();
            output.put("server", server);
            output.put("host", creds.getHost());
            output.put("connected", result.isSuccess());
            output.put("hostname", result.stdout != null ? result.stdout.trim() : "");

            if (result.isSuccess()) {
                return NodeExecutionResult.success("SSH connection OK: " + server, output);
            } else {
                return NodeExecutionResult.failure("SSH connection failed: " + result.error);
            }
        }
    }

    // ==================== Credential Helpers ====================

    private Credentials.SshCredentials getSshCredentials(String serverIdOrName) {
        try {
            Vault vault = vaultService.getCurrentVault();
            if (vault == null) {
                return null;
            }

            // Try to find a Server object by ID or label, then use the centralized resolver
            for (Server server : vault.getManualServers()) {
                if (serverIdOrName.equals(server.getId()) || serverIdOrName.equals(server.getLabel())) {
                    Credentials.SshCredentials resolved = SshCredentialResolver.resolveCredentials(vault, server);
                    if (resolved != null) return resolved;
                }
            }

            // Fallback: direct vault lookup by ID/name for string-based references
            Credentials.SshCredentials creds = vault.findSshCredentials(serverIdOrName);
            if (creds != null) {
                return creds;
            }

            // Try server labels map
            String instanceId = vault.getServerLabels().get(serverIdOrName);
            if (instanceId != null) {
                return vault.findSshCredentials(instanceId);
            }

        } catch (Exception e) {
            log.error("Failed to get SSH credentials for {}", serverIdOrName, e);
        }
        return null;
    }

    // ==================== Helper Methods ====================

    private String resolveValue(String value, ExecutionContext context) {
        if (value == null || value.isEmpty()) {
            return "";
        }

        String result = value;

        // Replace {{variable}} patterns with context variables
        for (Map.Entry<String, Object> entry : context.getVariables().entrySet()) {
            result = result.replace("{{" + entry.getKey() + "}}", String.valueOf(entry.getValue()));
        }

        // Replace {{input.field}} patterns with last output values
        if (context.getLastOutput() != null) {
            for (Map.Entry<String, Object> entry : context.getLastOutput().entrySet()) {
                result = result.replace("{{input." + entry.getKey() + "}}", String.valueOf(entry.getValue()));
            }
        }

        return result;
    }
}
