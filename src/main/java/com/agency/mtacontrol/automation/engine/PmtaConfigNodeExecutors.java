package com.agency.mtacontrol.automation.engine;

import com.agency.mtacontrol.automation.model.WorkflowNode;
import com.agency.mtacontrol.model.Credentials;
import com.agency.mtacontrol.model.Server;
import com.agency.mtacontrol.model.Vault;
import com.agency.mtacontrol.security.VaultService;
import com.agency.mtacontrol.service.pmta.PmtaConfigGenerator;
import com.agency.mtacontrol.service.pmta.PmtaConfigManager;
import com.agency.mtacontrol.service.pmta.PmtaConfigModel;
import com.agency.mtacontrol.service.pmta.PmtaConfigModel.*;
import com.agency.mtacontrol.service.ssh.SshConnectionService;
import com.agency.mtacontrol.service.ssh.SshCredentialResolver;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;

/**
 * Workflow node executors for PowerMTA configuration management.
 *
 * Provides automation nodes for:
 * - Generating VMTA configs from IP lists
 * - Deploying configs with automatic backup/restore
 * - Adding ISP domain throttling presets
 * - Parsing and reading existing remote configs
 * - Validating config syntax
 * - Creating pool definitions with routing patterns
 */
public class PmtaConfigNodeExecutors {

    private static final Logger log = LoggerFactory.getLogger(PmtaConfigNodeExecutors.class);

    private final VaultService vaultService;
    private final SshConnectionService sshService;
    private final PmtaConfigManager configManager;

    public PmtaConfigNodeExecutors(VaultService vaultService) {
        this.vaultService = vaultService;
        this.sshService = new SshConnectionService();
        this.configManager = new PmtaConfigManager(sshService);
    }

    public PmtaConfigNodeExecutors(VaultService vaultService, SshConnectionService sshService) {
        this.vaultService = vaultService;
        this.sshService = sshService;
        this.configManager = new PmtaConfigManager(sshService);
    }

    /**
     * Register all PMTA config node executors.
     */
    public void registerExecutors(WorkflowExecutor executor) {
        executor.registerExecutor("pmta_generate_config", new GenerateConfigExecutor());
        executor.registerExecutor("pmta_deploy_config", new DeployConfigExecutor());
        executor.registerExecutor("pmta_add_vmta", new AddVmtaExecutor());
        executor.registerExecutor("pmta_add_pool", new AddPoolExecutor());
        executor.registerExecutor("pmta_add_isp_presets", new AddIspPresetsExecutor());
        executor.registerExecutor("pmta_read_config", new ReadConfigExecutor());
        executor.registerExecutor("pmta_validate_config", new ValidateConfigExecutor());
        executor.registerExecutor("pmta_backup_config", new BackupConfigExecutor());
        executor.registerExecutor("pmta_list_backups", new ListBackupsExecutor());
        executor.registerExecutor("pmta_diff_config", new DiffConfigExecutor());

        log.info("Registered {} PMTA config node executors", 10);
    }

    // ==================== Generate Config ====================

    /**
     * Generates a complete PMTA config from parameters.
     * Input: postmaster, domain, ips (comma-separated private IPs),
     *        publicIps (comma-separated), heloHostname, etc.
     * Output: configContent (the generated config text), vmtaCount
     */
    private class GenerateConfigExecutor implements NodeExecutor<WorkflowNode> {
        @Override
        public NodeExecutionResult execute(WorkflowNode node, ExecutionContext context) {
            String postmaster = resolveValue(node.getConfigValue("postmaster", "postmaster@localhost"), context);
            String privateIps = resolveValue(node.getConfigValue("privateIps", ""), context);
            String publicIps = resolveValue(node.getConfigValue("publicIps", ""), context);
            String heloHostname = resolveValue(node.getConfigValue("heloHostname", ""), context);
            String server = resolveValue(node.getConfigValue("server", ""), context);
            boolean addIspPresets = Boolean.TRUE.equals(node.getConfigValue("addIspPresets", true));

            if (privateIps.isEmpty()) {
                return NodeExecutionResult.failure("privateIps is required (comma-separated list)");
            }

            String[] privIps = privateIps.split(",");
            String[] pubIps = publicIps.isEmpty() ? privIps : publicIps.split(",");

            PmtaConfigModel model = new PmtaConfigModel();
            model.setPostmaster(postmaster);

            // Auto-detect PMTA version from server if available
            if (!server.isEmpty()) {
                Credentials.SshCredentials creds = getSshCredentials(server);
                if (creds != null) {
                    try {
                        configManager.detectAndSetVersion(creds, model);
                        log.info("Auto-detected PMTA version on {}: {}", server, model.getPmtaVersion());
                    } catch (Exception e) {
                        log.warn("Could not detect PMTA version on {}, using defaults", server, e);
                    }
                }
            }

            // Create VMTAs
            for (int i = 0; i < privIps.length; i++) {
                String privIp = privIps[i].trim();
                String pubIp = i < pubIps.length ? pubIps[i].trim() : privIp;
                String vmtaName = "vmta-" + pubIp.replace(".", "-");
                String helo = heloHostname.isEmpty() ? pubIp : heloHostname;

                VmtaConfig vmta = PmtaConfigGenerator.createVmta(vmtaName, privIp, pubIp, helo);
                model.getVmtas().add(vmta);
            }

            // Create a default pool with all VMTAs (skip for PMTA 3.x)
            if (model.getPmtaVersion().supportsPools) {
                PoolConfig defaultPool = new PoolConfig();
                defaultPool.setName("pool-default");
                for (VmtaConfig vmta : model.getVmtas()) {
                    defaultPool.getVmtaNames().add(vmta.getName());
                }
                model.getPools().add(defaultPool);
            }

            // Add ISP presets
            if (addIspPresets) {
                for (IspPreset preset : IspPreset.values()) {
                    model.getDomains().add(preset.toDomainConfig());
                }
            }

            String configContent = PmtaConfigGenerator.generate(model);

            Map<String, Object> output = new HashMap<>();
            output.put("configContent", configContent);
            output.put("vmtaCount", model.getVmtas().size());
            output.put("poolCount", model.getPools().size());
            output.put("domainCount", model.getDomains().size());
            output.put("pmtaVersion", model.getPmtaVersion().toString());

            return NodeExecutionResult.success(
                    "Generated PMTA config (" + model.getPmtaVersion() + ") with " + model.getVmtas().size() + " VMTAs",
                    output
            );
        }
    }

    // ==================== Deploy Config ====================

    /**
     * Deploys a PMTA config to a remote server.
     * Input: server (server ID/name), configContent (from generate node or manual),
     *        configPath (optional, defaults to /etc/pmta/config)
     * Output: backupPath, pmtaRunning, validationOutput
     */
    private class DeployConfigExecutor implements NodeExecutor<WorkflowNode> {
        @Override
        public NodeExecutionResult execute(WorkflowNode node, ExecutionContext context) {
            String server = resolveValue(node.getConfigValue("server", ""), context);
            String configContent = resolveValue(node.getConfigValue("configContent", ""), context);
            String configPath = resolveValue(node.getConfigValue("configPath", "/etc/pmta/config"), context);

            // Try to get configContent from previous node output
            if (configContent.isEmpty() && context.getLastOutput() != null) {
                Object prevConfig = context.getLastOutput().get("configContent");
                if (prevConfig != null) configContent = prevConfig.toString();
            }

            if (server.isEmpty()) return NodeExecutionResult.failure("Server is required");
            if (configContent.isEmpty()) return NodeExecutionResult.failure("configContent is required");

            Credentials.SshCredentials creds = getSshCredentials(server);
            if (creds == null) return NodeExecutionResult.failure("SSH credentials not found for: " + server);

            log.info("Deploying PMTA config to {} ({} lines)", server, configContent.lines().count());

            // Parse the content into a model so we can use the deploy workflow
            PmtaConfigModel model = configManager.parseConfig(configContent);

            // Auto-detect PMTA version and set on model before deploy
            try {
                configManager.detectAndSetVersion(creds, model);
                log.info("Deploy target PMTA version: {}", model.getPmtaVersion());
            } catch (Exception e) {
                log.warn("Could not detect PMTA version on {}, deploying with defaults", server, e);
            }

            PmtaConfigManager.DeployResult result = configManager.deploy(creds, model, configPath, null);

            Map<String, Object> output = new HashMap<>();
            output.put("server", server);
            output.put("backupPath", result.backupPath);
            output.put("pmtaRunning", result.pmtaRunning);
            output.put("pmtaReloaded", result.pmtaReloaded);
            output.put("validationOutput", result.validationOutput);
            output.put("warnings", result.warnings);
            output.put("errors", result.errors);

            if (result.success) {
                return NodeExecutionResult.success("Config deployed to " + server, output);
            } else {
                String errorMsg = result.errors.isEmpty() ? "Deployment failed" : String.join("; ", result.errors);
                return NodeExecutionResult.failure("Deploy failed: " + errorMsg);
            }
        }
    }

    // ==================== Add VMTA ====================

    /**
     * Adds a VMTA definition to an existing config on the server.
     * Input: server, vmtaName, privateIp, publicIp, heloName
     */
    private class AddVmtaExecutor implements NodeExecutor<WorkflowNode> {
        @Override
        public NodeExecutionResult execute(WorkflowNode node, ExecutionContext context) {
            String server = resolveValue(node.getConfigValue("server", ""), context);
            String vmtaName = resolveValue(node.getConfigValue("vmtaName", ""), context);
            String privateIp = resolveValue(node.getConfigValue("privateIp", ""), context);
            String publicIp = resolveValue(node.getConfigValue("publicIp", ""), context);
            String heloName = resolveValue(node.getConfigValue("heloName", ""), context);
            int maxMsgRate = node.getConfigValue("maxMsgRate", 0);

            if (server.isEmpty()) return NodeExecutionResult.failure("Server is required");
            if (privateIp.isEmpty()) return NodeExecutionResult.failure("privateIp is required");

            if (vmtaName.isEmpty()) vmtaName = "vmta-" + publicIp.replace(".", "-");
            if (publicIp.isEmpty()) publicIp = privateIp;
            if (heloName.isEmpty()) heloName = publicIp;

            Credentials.SshCredentials creds = getSshCredentials(server);
            if (creds == null) return NodeExecutionResult.failure("SSH credentials not found for: " + server);

            // Parse existing config
            PmtaConfigModel model = configManager.parseRemoteConfig(creds);
            if (model == null) return NodeExecutionResult.failure("Failed to read existing config");

            // Add new VMTA
            VmtaConfig vmta = PmtaConfigGenerator.createVmta(vmtaName, privateIp, publicIp, heloName);
            if (maxMsgRate > 0) vmta.setMaxMsgRate(maxMsgRate);
            model.getVmtas().add(vmta);

            // Redeploy
            PmtaConfigManager.DeployResult result = configManager.deploy(creds, model, null);

            Map<String, Object> output = new HashMap<>();
            output.put("server", server);
            output.put("vmtaName", vmtaName);
            output.put("privateIp", privateIp);
            output.put("publicIp", publicIp);
            output.put("totalVmtas", model.getVmtas().size());
            output.put("pmtaRunning", result.pmtaRunning);

            if (result.success) {
                return NodeExecutionResult.success("Added VMTA " + vmtaName + " to " + server, output);
            } else {
                return NodeExecutionResult.failure("Failed to add VMTA: " + String.join("; ", result.errors));
            }
        }
    }

    // ==================== Add Pool ====================

    /**
     * Adds a pool definition to an existing config.
     * Input: server, poolName, vmtaNames (comma-separated), maxMsgRate, poolLimit
     */
    private class AddPoolExecutor implements NodeExecutor<WorkflowNode> {
        @Override
        public NodeExecutionResult execute(WorkflowNode node, ExecutionContext context) {
            String server = resolveValue(node.getConfigValue("server", ""), context);
            String poolName = resolveValue(node.getConfigValue("poolName", ""), context);
            String vmtaNames = resolveValue(node.getConfigValue("vmtaNames", ""), context);
            int maxMsgRate = node.getConfigValue("maxMsgRate", 0);
            int poolLimit = node.getConfigValue("poolLimit", 0);

            if (server.isEmpty()) return NodeExecutionResult.failure("Server is required");
            if (poolName.isEmpty()) return NodeExecutionResult.failure("poolName is required");

            Credentials.SshCredentials creds = getSshCredentials(server);
            if (creds == null) return NodeExecutionResult.failure("SSH credentials not found for: " + server);

            PmtaConfigModel model = configManager.parseRemoteConfig(creds);
            if (model == null) return NodeExecutionResult.failure("Failed to read existing config");

            PoolConfig pool = new PoolConfig();
            pool.setName(poolName);
            pool.setMaxMsgRate(maxMsgRate);
            pool.setPoolLimit(poolLimit);

            if (vmtaNames.isEmpty()) {
                // Add all existing VMTAs to the pool
                for (VmtaConfig vmta : model.getVmtas()) {
                    pool.getVmtaNames().add(vmta.getName());
                }
            } else {
                for (String name : vmtaNames.split(",")) {
                    pool.getVmtaNames().add(name.trim());
                }
            }

            model.getPools().add(pool);

            PmtaConfigManager.DeployResult result = configManager.deploy(creds, model, null);

            Map<String, Object> output = new HashMap<>();
            output.put("server", server);
            output.put("poolName", poolName);
            output.put("vmtaCount", pool.getVmtaNames().size());
            output.put("pmtaRunning", result.pmtaRunning);

            if (result.success) {
                return NodeExecutionResult.success("Added pool " + poolName + " with " + pool.getVmtaNames().size() + " VMTAs", output);
            } else {
                return NodeExecutionResult.failure("Failed to add pool: " + String.join("; ", result.errors));
            }
        }
    }

    // ==================== Add ISP Presets ====================

    /**
     * Adds ISP-specific domain throttling presets to an existing config.
     * Input: server, presets (comma-separated: "GMAIL,OUTLOOK,YAHOO" or "ALL")
     */
    private class AddIspPresetsExecutor implements NodeExecutor<WorkflowNode> {
        @Override
        public NodeExecutionResult execute(WorkflowNode node, ExecutionContext context) {
            String server = resolveValue(node.getConfigValue("server", ""), context);
            String presets = resolveValue(node.getConfigValue("presets", "ALL"), context);

            if (server.isEmpty()) return NodeExecutionResult.failure("Server is required");

            Credentials.SshCredentials creds = getSshCredentials(server);
            if (creds == null) return NodeExecutionResult.failure("SSH credentials not found for: " + server);

            PmtaConfigModel model = configManager.parseRemoteConfig(creds);
            if (model == null) return NodeExecutionResult.failure("Failed to read existing config");

            // Collect existing domain names to avoid duplicates
            Set<String> existingDomains = new HashSet<>();
            for (DomainConfig dc : model.getDomains()) {
                existingDomains.add(dc.getName().toLowerCase());
            }

            int added = 0;
            if ("ALL".equalsIgnoreCase(presets)) {
                for (IspPreset preset : IspPreset.values()) {
                    if (!existingDomains.contains(preset.getDomain())) {
                        model.getDomains().add(preset.toDomainConfig());
                        added++;
                    }
                }
            } else {
                for (String presetName : presets.split(",")) {
                    try {
                        IspPreset preset = IspPreset.valueOf(presetName.trim().toUpperCase());
                        if (!existingDomains.contains(preset.getDomain())) {
                            model.getDomains().add(preset.toDomainConfig());
                            added++;
                        }
                    } catch (IllegalArgumentException e) {
                        log.warn("Unknown ISP preset: {}", presetName);
                    }
                }
            }

            if (added == 0) {
                Map<String, Object> output = new HashMap<>();
                output.put("server", server);
                output.put("added", 0);
                return NodeExecutionResult.success("All ISP presets already exist", output);
            }

            PmtaConfigManager.DeployResult result = configManager.deploy(creds, model, null);

            Map<String, Object> output = new HashMap<>();
            output.put("server", server);
            output.put("added", added);
            output.put("totalDomains", model.getDomains().size());
            output.put("pmtaRunning", result.pmtaRunning);

            if (result.success) {
                return NodeExecutionResult.success("Added " + added + " ISP presets", output);
            } else {
                return NodeExecutionResult.failure("Failed: " + String.join("; ", result.errors));
            }
        }
    }

    // ==================== Read Config ====================

    /**
     * Reads and parses the existing PMTA config from a server.
     * Output: vmtaCount, poolCount, domainCount, vmtaNames, configContent
     */
    private class ReadConfigExecutor implements NodeExecutor<WorkflowNode> {
        @Override
        public NodeExecutionResult execute(WorkflowNode node, ExecutionContext context) {
            String server = resolveValue(node.getConfigValue("server", ""), context);
            if (server.isEmpty()) return NodeExecutionResult.failure("Server is required");

            Credentials.SshCredentials creds = getSshCredentials(server);
            if (creds == null) return NodeExecutionResult.failure("SSH credentials not found for: " + server);

            // Read raw config
            SshConnectionService.CommandResult readResult = sshService.readFile(creds, "/etc/pmta/config", true);
            if (!readResult.isSuccess()) {
                return NodeExecutionResult.failure("Failed to read config: " + readResult.error);
            }

            // Parse it
            PmtaConfigModel model = configManager.parseConfig(readResult.stdout);

            List<String> vmtaNames = new ArrayList<>();
            for (VmtaConfig vmta : model.getVmtas()) {
                vmtaNames.add(vmta.getName());
            }

            Map<String, Object> output = new HashMap<>();
            output.put("server", server);
            output.put("configContent", readResult.stdout);
            output.put("vmtaCount", model.getVmtas().size());
            output.put("poolCount", model.getPools().size());
            output.put("domainCount", model.getDomains().size());
            output.put("dkimKeyCount", model.getDkimDomainKeys().size());
            output.put("vmtaNames", vmtaNames);
            output.put("postmaster", model.getPostmaster());

            return NodeExecutionResult.success(
                    "Read config from " + server + ": " + model.getVmtas().size() + " VMTAs, " +
                            model.getPools().size() + " pools, " + model.getDomains().size() + " domains",
                    output
            );
        }
    }

    // ==================== Validate Config ====================

    private class ValidateConfigExecutor implements NodeExecutor<WorkflowNode> {
        @Override
        public NodeExecutionResult execute(WorkflowNode node, ExecutionContext context) {
            String server = resolveValue(node.getConfigValue("server", ""), context);
            if (server.isEmpty()) return NodeExecutionResult.failure("Server is required");

            Credentials.SshCredentials creds = getSshCredentials(server);
            if (creds == null) return NodeExecutionResult.failure("SSH credentials not found for: " + server);

            String validationResult = configManager.validateConfig(creds, "/etc/pmta/config");
            boolean pmtaRunning = configManager.isPmtaRunning(creds);
            String version = configManager.getPmtaVersionRaw(creds);

            Map<String, Object> output = new HashMap<>();
            output.put("server", server);
            output.put("validationOutput", validationResult);
            output.put("pmtaRunning", pmtaRunning);
            output.put("pmtaVersion", version);

            return NodeExecutionResult.success(
                    "PMTA " + (pmtaRunning ? "running" : "stopped") +
                            (version != null ? " (" + version + ")" : ""),
                    output
            );
        }
    }

    // ==================== Backup Config ====================

    private class BackupConfigExecutor implements NodeExecutor<WorkflowNode> {
        @Override
        public NodeExecutionResult execute(WorkflowNode node, ExecutionContext context) {
            String server = resolveValue(node.getConfigValue("server", ""), context);
            if (server.isEmpty()) return NodeExecutionResult.failure("Server is required");

            Credentials.SshCredentials creds = getSshCredentials(server);
            if (creds == null) return NodeExecutionResult.failure("SSH credentials not found for: " + server);

            String backupPath = configManager.createBackup(creds, "/etc/pmta/config");

            Map<String, Object> output = new HashMap<>();
            output.put("server", server);
            output.put("backupPath", backupPath);

            if (backupPath != null) {
                return NodeExecutionResult.success("Backup created: " + backupPath, output);
            } else {
                return NodeExecutionResult.failure("Failed to create backup");
            }
        }
    }

    // ==================== List Backups ====================

    private class ListBackupsExecutor implements NodeExecutor<WorkflowNode> {
        @Override
        public NodeExecutionResult execute(WorkflowNode node, ExecutionContext context) {
            String server = resolveValue(node.getConfigValue("server", ""), context);
            if (server.isEmpty()) return NodeExecutionResult.failure("Server is required");

            Credentials.SshCredentials creds = getSshCredentials(server);
            if (creds == null) return NodeExecutionResult.failure("SSH credentials not found for: " + server);

            List<String> backups = configManager.listBackups(creds);

            Map<String, Object> output = new HashMap<>();
            output.put("server", server);
            output.put("backups", backups);
            output.put("backupCount", backups.size());

            return NodeExecutionResult.success(backups.size() + " backups found on " + server, output);
        }
    }

    // ==================== Diff Config ====================

    private class DiffConfigExecutor implements NodeExecutor<WorkflowNode> {
        @Override
        public NodeExecutionResult execute(WorkflowNode node, ExecutionContext context) {
            String server = resolveValue(node.getConfigValue("server", ""), context);
            String configContent = resolveValue(node.getConfigValue("configContent", ""), context);

            if (server.isEmpty()) return NodeExecutionResult.failure("Server is required");

            // Get configContent from previous node if not provided
            if (configContent.isEmpty() && context.getLastOutput() != null) {
                Object prevConfig = context.getLastOutput().get("configContent");
                if (prevConfig != null) configContent = prevConfig.toString();
            }

            if (configContent.isEmpty()) {
                return NodeExecutionResult.failure("configContent is required (or chain after a generate node)");
            }

            Credentials.SshCredentials creds = getSshCredentials(server);
            if (creds == null) return NodeExecutionResult.failure("SSH credentials not found for: " + server);

            PmtaConfigModel proposed = configManager.parseConfig(configContent);
            PmtaConfigManager.DiffResult diffResult = configManager.diff(creds, proposed);

            Map<String, Object> output = new HashMap<>();
            output.put("server", server);
            output.put("diff", diffResult.diff);
            output.put("linesAdded", diffResult.linesAdded);
            output.put("linesRemoved", diffResult.linesRemoved);
            output.put("hasChanges", diffResult.hasChanges());

            return NodeExecutionResult.success(
                    "Diff: +" + diffResult.linesAdded + " / -" + diffResult.linesRemoved + " lines",
                    output
            );
        }
    }

    // ==================== Helpers ====================

    private Credentials.SshCredentials getSshCredentials(String serverIdOrName) {
        try {
            Vault vault = vaultService.getCurrentVault();
            if (vault == null) return null;

            // Try to find a Server object by ID or label, then use the centralized resolver
            for (Server server : vault.getManualServers()) {
                if (serverIdOrName.equals(server.getId()) || serverIdOrName.equals(server.getLabel())) {
                    Credentials.SshCredentials resolved = SshCredentialResolver.resolveCredentials(vault, server);
                    if (resolved != null) return resolved;
                }
            }

            // Fallback: direct vault lookup by ID/name for string-based references
            Credentials.SshCredentials creds = vault.findSshCredentials(serverIdOrName);
            if (creds != null) return creds;

            // Try server labels map
            String instanceId = vault.getServerLabels().get(serverIdOrName);
            if (instanceId != null) return vault.findSshCredentials(instanceId);

        } catch (Exception e) {
            log.error("Failed to get SSH credentials for {}", serverIdOrName, e);
        }
        return null;
    }

    private String resolveValue(String value, ExecutionContext context) {
        if (value == null || value.isEmpty()) return "";
        String result = value;
        for (Map.Entry<String, Object> entry : context.getVariables().entrySet()) {
            result = result.replace("{{" + entry.getKey() + "}}", String.valueOf(entry.getValue()));
        }
        if (context.getLastOutput() != null) {
            for (Map.Entry<String, Object> entry : context.getLastOutput().entrySet()) {
                result = result.replace("{{input." + entry.getKey() + "}}", String.valueOf(entry.getValue()));
            }
        }
        return result;
    }
}
