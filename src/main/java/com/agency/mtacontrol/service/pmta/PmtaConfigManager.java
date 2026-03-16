package com.agency.mtacontrol.service.pmta;

import com.agency.mtacontrol.model.Credentials;
import com.agency.mtacontrol.service.pmta.PmtaConfigModel.*;
import com.agency.mtacontrol.service.ssh.SshConnectionService;
import com.agency.mtacontrol.service.ssh.SshConnectionService.CommandResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Manages PowerMTA configuration lifecycle on remote servers.
 *
 * Capabilities:
 * - Deploy generated configs via SSH (with automatic backup)
 * - Parse existing PMTA config from remote server
 * - Diff current vs proposed config before applying
 * - Validate config syntax via pmtad --check (PMTA 5.x+)
 * - Backup and restore configurations
 * - Reload PMTA after config changes (graceful SIGHUP or restart)
 *
 * All operations use {@link SshConnectionService} which now benefits from
 * connection pooling — multiple config operations to the same server
 * reuse the same SSH session.
 */
public class PmtaConfigManager {

    private static final Logger log = LoggerFactory.getLogger(PmtaConfigManager.class);

    private static final String DEFAULT_CONFIG_PATH = "/etc/pmta/config";
    private static final String[] CONFIG_SEARCH_PATHS = {
            "/etc/pmta/config",
            "/opt/pmta/etc/config",
            "/usr/local/etc/pmta/config",
            "/etc/pmta/pmta.conf"
    };
    private static final String BACKUP_DIR = "/etc/pmta/backups";
    private static final Pattern INCLUDE_PATTERN = Pattern.compile("^\\s*include\\s+(.+)$", Pattern.CASE_INSENSITIVE);
    // Patterns for parsing existing config
    private static final Pattern VMTA_BLOCK_START = Pattern.compile("<virtual-mta\\s+(.+?)>", Pattern.CASE_INSENSITIVE);
    private static final Pattern VMTA_BLOCK_END = Pattern.compile("</virtual-mta>", Pattern.CASE_INSENSITIVE);
    private static final Pattern POOL_BLOCK_START = Pattern.compile("<virtual-mta-pool\\s+(.+?)>", Pattern.CASE_INSENSITIVE);
    private static final Pattern POOL_BLOCK_END = Pattern.compile("</virtual-mta-pool>", Pattern.CASE_INSENSITIVE);
    private static final Pattern DOMAIN_BLOCK_START = Pattern.compile("<domain\\s+(.+?)>", Pattern.CASE_INSENSITIVE);
    private static final Pattern DOMAIN_BLOCK_END = Pattern.compile("</domain>", Pattern.CASE_INSENSITIVE);
    private static final Pattern DOMAIN_KEY = Pattern.compile("domain-key\\s+(.+),\\s*(.+),\\s*(.+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern KEY_VALUE = Pattern.compile("^\\s*(\\S+)\\s+(.+)$");

    private final SshConnectionService sshService;

    public PmtaConfigManager() {
        this.sshService = new SshConnectionService();
    }

    public PmtaConfigManager(SshConnectionService sshService) {
        this.sshService = sshService;
    }

    /**
     * Progress callback for config operations.
     */
    public interface ConfigProgressCallback {
        void onProgress(String message, boolean success);
        void onError(String message, Exception e);
    }

    /**
     * Result of a config deployment operation.
     */
    public static class DeployResult {
        public boolean success;
        public String backupPath;
        public String configPath;
        public boolean pmtaReloaded;
        public boolean pmtaRunning;
        public List<String> warnings = new ArrayList<>();
        public List<String> errors = new ArrayList<>();
        public String validationOutput;
        public long executionTimeMs;

        public boolean hasErrors() {
            return !errors.isEmpty();
        }
    }

    /**
     * Result of a config diff operation.
     */
    public static class DiffResult {
        public boolean success;
        public String currentConfig;
        public String proposedConfig;
        public String diff;
        public int linesAdded;
        public int linesRemoved;
        public int linesChanged;

        public boolean hasChanges() {
            return linesAdded > 0 || linesRemoved > 0 || linesChanged > 0;
        }
    }

    // ==================== Deploy ====================

    /**
     * Deploy a generated PMTA config to a remote server.
     *
     * Steps:
     * 1. Create backup of current config
     * 2. Write new config file
     * 3. Validate syntax (if PMTA supports it)
     * 4. Reload PMTA
     * 5. Verify PMTA is running
     * 6. Auto-restore from backup if PMTA fails
     *
     * @param credentials SSH credentials
     * @param model Config model to deploy
     * @param callback Progress callback (nullable)
     * @return DeployResult with operation status
     */
    public DeployResult deploy(Credentials.SshCredentials credentials, PmtaConfigModel model,
                                ConfigProgressCallback callback) {
        return deploy(credentials, model, DEFAULT_CONFIG_PATH, callback);
    }

    /**
     * Deploy config to a custom path.
     */
    public DeployResult deploy(Credentials.SshCredentials credentials, PmtaConfigModel model,
                                String configPath, ConfigProgressCallback callback) {
        DeployResult result = new DeployResult();
        result.configPath = configPath;
        long startTime = System.currentTimeMillis();

        try {
            // Step 1: Test connection
            notify(callback, "Testing SSH connection...", true);
            CommandResult testResult = sshService.executeCommand(credentials, "echo OK", 10);
            if (!testResult.isSuccess()) {
                result.errors.add("SSH connection failed: " + testResult.error);
                notifyError(callback, "SSH connection failed", null);
                return result;
            }
            notify(callback, "  Connected to " + credentials.getHost() + " OK", true);

            // Step 1b: Auto-detect PMTA version
            notify(callback, "Detecting PowerMTA version...", true);
            detectAndSetVersion(credentials, model);
            if (model.getPmtaVersionRaw() != null) {
                notify(callback, "  Detected: " + model.getPmtaVersion() + " (" + model.getPmtaVersionRaw() + ")", true);
            } else {
                notify(callback, "  Version unknown — using safest compatible output", false);
            }

            // Step 2: Backup current config
            notify(callback, "Creating backup of current config...", true);
            result.backupPath = createBackup(credentials, configPath);
            if (result.backupPath != null) {
                notify(callback, "  Backup: " + result.backupPath, true);
            } else {
                notify(callback, "  No existing config to backup", true);
            }

            // Step 3: Generate config
            notify(callback, "Generating configuration...", true);
            String configContent = PmtaConfigGenerator.generate(model);
            notify(callback, "  Generated " + configContent.lines().count() + " lines", true);

            // Step 4: Write config
            notify(callback, "Deploying config to " + configPath + "...", true);
            CommandResult writeResult = sshService.writeFile(credentials, configPath, configContent, true);
            if (!writeResult.isSuccess()) {
                result.errors.add("Failed to write config: " + writeResult.error);
                notifyError(callback, "Write failed", null);
                return result;
            }
            sshService.setPermissions(credentials, configPath, "644", true);
            sshService.setOwnership(credentials, configPath, "pmta:pmta");
            notify(callback, "  Config written successfully", true);

            // Step 5: Validate syntax
            notify(callback, "Validating config syntax...", true);
            result.validationOutput = validateConfig(credentials, configPath);
            if (result.validationOutput != null && result.validationOutput.contains("error")) {
                result.warnings.add("Config validation warnings: " + result.validationOutput);
                notify(callback, "  Validation warning: " + result.validationOutput, false);
            } else {
                notify(callback, "  Config syntax OK", true);
            }

            // Step 6: Reload PMTA
            notify(callback, "Reloading PowerMTA...", true);
            result.pmtaReloaded = reloadPmta(credentials);

            // Step 7: Verify running
            try { Thread.sleep(2000); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            result.pmtaRunning = isPmtaRunning(credentials);

            if (result.pmtaRunning) {
                notify(callback, "  PowerMTA running with new config OK", true);
            } else {
                // Auto-restore from backup
                notify(callback, "  PowerMTA failed! Restoring from backup...", false);
                if (result.backupPath != null) {
                    restoreBackup(credentials, result.backupPath, configPath);
                    reloadPmta(credentials);
                    try { Thread.sleep(2000); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                    result.pmtaRunning = isPmtaRunning(credentials);
                    if (result.pmtaRunning) {
                        result.errors.add("New config caused PMTA failure — restored backup");
                        notify(callback, "  Restored backup, PMTA running with previous config", false);
                    } else {
                        result.errors.add("PMTA still not running after backup restore");
                        notifyError(callback, "CRITICAL: PMTA not running", null);
                    }
                } else {
                    result.errors.add("PMTA not running and no backup to restore");
                    notifyError(callback, "CRITICAL: PMTA not running, no backup", null);
                }
            }

            result.success = result.pmtaRunning && result.errors.isEmpty();

        } catch (Exception e) {
            result.errors.add("Deployment error: " + e.getMessage());
            notifyError(callback, "Deployment error", e);
            log.error("Config deployment failed on {}: {}", credentials.getHost(), e.getMessage(), e);
        }

        result.executionTimeMs = System.currentTimeMillis() - startTime;
        return result;
    }

    // ==================== Diff ====================

    /**
     * Compare the current config on the server with a proposed new config.
     */
    public DiffResult diff(Credentials.SshCredentials credentials, PmtaConfigModel proposedModel) {
        return diff(credentials, proposedModel, DEFAULT_CONFIG_PATH);
    }

    public DiffResult diff(Credentials.SshCredentials credentials, PmtaConfigModel proposedModel, String configPath) {
        DiffResult result = new DiffResult();

        // Read current config from server
        CommandResult readResult = sshService.readFile(credentials, configPath, true);
        if (!readResult.isSuccess()) {
            result.success = false;
            return result;
        }

        result.currentConfig = readResult.stdout;
        result.proposedConfig = PmtaConfigGenerator.generate(proposedModel);

        // Simple line-by-line diff
        String[] currentLines = result.currentConfig.split("\n");
        String[] proposedLines = result.proposedConfig.split("\n");

        Set<String> currentSet = new LinkedHashSet<>(Arrays.asList(currentLines));
        Set<String> proposedSet = new LinkedHashSet<>(Arrays.asList(proposedLines));

        StringBuilder diffOutput = new StringBuilder();

        // Lines removed (in current but not in proposed)
        for (String line : currentLines) {
            if (!proposedSet.contains(line) && !line.trim().isEmpty() && !line.trim().startsWith("#")) {
                diffOutput.append("- ").append(line).append("\n");
                result.linesRemoved++;
            }
        }

        // Lines added (in proposed but not in current)
        for (String line : proposedLines) {
            if (!currentSet.contains(line) && !line.trim().isEmpty() && !line.trim().startsWith("#")) {
                diffOutput.append("+ ").append(line).append("\n");
                result.linesAdded++;
            }
        }

        result.diff = diffOutput.toString();
        result.linesChanged = result.linesAdded + result.linesRemoved;
        result.success = true;

        return result;
    }

    // ==================== Parse Existing Config ====================

    /**
     * Parse the current PMTA config from a remote server into a model.
     * Finds config path and resolves include directives in a single pass.
     */
    public PmtaConfigModel parseRemoteConfig(Credentials.SshCredentials credentials) {
        // Single SSH command to find config path — checks default first, then alternatives
        String configPath = findConfigPath(credentials);
        if (configPath != null) {
            log.info("Found PMTA config at: {}", configPath);
            return parseRemoteConfig(credentials, configPath);
        }

        log.error("No PMTA config file found on {}", credentials.getHost());
        return null;
    }

    /**
     * Find the PMTA config path with a single SSH command.
     */
    private String findConfigPath(Credentials.SshCredentials credentials) {
        // Single command: check all paths at once, return the first that exists
        StringBuilder cmd = new StringBuilder();
        for (int i = 0; i < CONFIG_SEARCH_PATHS.length; i++) {
            if (i > 0) cmd.append(" || ");
            cmd.append("(test -f '").append(CONFIG_SEARCH_PATHS[i]).append("' && echo '").append(CONFIG_SEARCH_PATHS[i]).append("')");
        }

        CommandResult result = sshService.executeSudoCommand(credentials, cmd.toString());
        if (result.isSuccess() && result.stdout != null && !result.stdout.isBlank()) {
            String path = result.stdout.trim().split("\n")[0].trim();
            if (!path.isEmpty()) {
                return path;
            }
        }
        return null;
    }

    public PmtaConfigModel parseRemoteConfig(Credentials.SshCredentials credentials, String configPath) {
        // Read the main config file
        String fullConfig = readConfigWithIncludes(credentials, configPath, new HashSet<>());
        if (fullConfig == null || fullConfig.isBlank()) {
            log.error("Failed to read PMTA config from {}: empty or unreadable", credentials.getHost());
            return null;
        }

        log.info("Read {} bytes of PMTA config (with includes resolved) from {}",
                fullConfig.length(), credentials.getHost());

        PmtaConfigModel model = parseConfig(fullConfig);

        // Auto-detect version and attach to model
        detectAndSetVersion(credentials, model);

        return model;
    }

    /**
     * Recursively reads a config file and resolves all include directives.
     * Prevents infinite loops via the visited set.
     */
    private String readConfigWithIncludes(Credentials.SshCredentials credentials, String configPath, Set<String> visited) {
        if (visited.contains(configPath)) {
            log.warn("Circular include detected for: {}", configPath);
            return "";
        }
        visited.add(configPath);

        CommandResult readResult = sshService.readFile(credentials, configPath, true);
        if (!readResult.isSuccess() || readResult.stdout == null || readResult.stdout.isBlank()) {
            log.warn("Could not read config file: {} ({})", configPath,
                    readResult.error != null ? readResult.error : "empty");
            return null;
        }

        StringBuilder resolved = new StringBuilder();
        String[] lines = readResult.stdout.split("\n");

        for (String line : lines) {
            Matcher includeMatcher = INCLUDE_PATTERN.matcher(line);
            if (includeMatcher.matches()) {
                String includePath = includeMatcher.group(1).trim();
                // Remove surrounding quotes if present
                if ((includePath.startsWith("\"") && includePath.endsWith("\"")) ||
                    (includePath.startsWith("'") && includePath.endsWith("'"))) {
                    includePath = includePath.substring(1, includePath.length() - 1);
                }

                // Handle wildcards with glob expansion
                if (includePath.contains("*") || includePath.contains("?")) {
                    CommandResult globResult = sshService.executeSudoCommand(credentials,
                            "ls -1 " + includePath + " 2>/dev/null");
                    if (globResult.isSuccess() && globResult.stdout != null && !globResult.stdout.isBlank()) {
                        for (String file : globResult.stdout.trim().split("\n")) {
                            file = file.trim();
                            if (!file.isEmpty()) {
                                log.debug("Including config file: {}", file);
                                String included = readConfigWithIncludes(credentials, file, visited);
                                if (included != null) {
                                    resolved.append("# --- included from: ").append(file).append(" ---\n");
                                    resolved.append(included).append("\n");
                                }
                            }
                        }
                    }
                } else {
                    // Direct include
                    log.debug("Including config file: {}", includePath);
                    String included = readConfigWithIncludes(credentials, includePath, visited);
                    if (included != null) {
                        resolved.append("# --- included from: ").append(includePath).append(" ---\n");
                        resolved.append(included).append("\n");
                    }
                }
            } else {
                resolved.append(line).append("\n");
            }
        }

        return resolved.toString();
    }

    /**
     * Parse a PMTA config string into a model.
     */
    public PmtaConfigModel parseConfig(String configContent) {
        PmtaConfigModel model = new PmtaConfigModel();
        String[] lines = configContent.split("\n");

        int i = 0;
        while (i < lines.length) {
            String line = lines[i].trim();

            // Skip comments and empty lines
            if (line.isEmpty() || line.startsWith("#")) {
                i++;
                continue;
            }

            // Parse virtual-mta blocks
            Matcher vmtaMatcher = VMTA_BLOCK_START.matcher(line);
            if (vmtaMatcher.find()) {
                VmtaConfig vmta = new VmtaConfig();
                vmta.setName(vmtaMatcher.group(1).trim());
                i = parseVmtaBlock(lines, i + 1, vmta);
                model.getVmtas().add(vmta);
                continue;
            }

            // Parse virtual-mta-pool blocks
            Matcher poolMatcher = POOL_BLOCK_START.matcher(line);
            if (poolMatcher.find()) {
                PoolConfig pool = new PoolConfig();
                pool.setName(poolMatcher.group(1).trim());
                i = parsePoolBlock(lines, i + 1, pool);
                model.getPools().add(pool);
                continue;
            }

            // Parse domain blocks
            Matcher domainMatcher = DOMAIN_BLOCK_START.matcher(line);
            if (domainMatcher.find()) {
                DomainConfig domain = new DomainConfig();
                domain.setName(domainMatcher.group(1).trim());
                i = parseDomainBlock(lines, i + 1, domain);
                model.getDomains().add(domain);
                continue;
            }

            // Parse domain-key directives
            Matcher dkMatcher = DOMAIN_KEY.matcher(line);
            if (dkMatcher.find()) {
                model.getDkimDomainKeys().add(new DkimDomainKey(
                        dkMatcher.group(1).trim(),
                        dkMatcher.group(2).trim(),
                        dkMatcher.group(3).trim()
                ));
                i++;
                continue;
            }

            // Parse global directives
            parseGlobalDirective(line, model);
            i++;
        }

        log.info("Parsed PMTA config: {} VMTAs, {} pools, {} domains, {} DKIM keys",
                model.getVmtas().size(), model.getPools().size(),
                model.getDomains().size(), model.getDkimDomainKeys().size());

        return model;
    }

    // ==================== Backup & Restore ====================

    /**
     * Create a timestamped backup of the current config.
     *
     * @return Backup file path, or null if no config to backup
     */
    public String createBackup(Credentials.SshCredentials credentials, String configPath) {
        // Ensure backup directory exists
        sshService.createDirectory(credentials, BACKUP_DIR, true);

        // Check if config exists
        if (!sshService.fileExists(credentials, configPath)) {
            return null;
        }

        String timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
        String backupPath = BACKUP_DIR + "/config.backup." + timestamp;

        CommandResult result = sshService.executeSudoCommand(credentials,
                "cp '" + configPath + "' '" + backupPath + "'");

        if (result.isSuccess()) {
            log.info("Created PMTA config backup: {}", backupPath);
            return backupPath;
        } else {
            log.error("Failed to create backup: {}", result.error);
            return null;
        }
    }

    /**
     * Restore config from a backup file.
     */
    public boolean restoreBackup(Credentials.SshCredentials credentials, String backupPath, String configPath) {
        CommandResult result = sshService.executeSudoCommand(credentials,
                "cp '" + backupPath + "' '" + configPath + "'");
        return result.isSuccess();
    }

    /**
     * List available backups on the server.
     */
    public List<String> listBackups(Credentials.SshCredentials credentials) {
        CommandResult result = sshService.executeSudoCommand(credentials,
                "ls -1t " + BACKUP_DIR + "/config.backup.* 2>/dev/null");
        if (result.isSuccess() && result.stdout != null && !result.stdout.trim().isEmpty()) {
            return Arrays.asList(result.stdout.trim().split("\n"));
        }
        return Collections.emptyList();
    }

    // ==================== Validate & Reload ====================

    /**
     * Validate PMTA config syntax.
     * Uses version-appropriate validation command:
     * - PMTA 5.x: `pmtad --check`
     * - PMTA 4.x: `pmtad -f ... --dry-run`
     * - PMTA 3.x: no syntax check available
     */
    public String validateConfig(Credentials.SshCredentials credentials, String configPath) {
        PmtaConfigModel.PmtaVersion version = detectVersion(credentials);

        if (version.supportsConfigCheck) {
            // PMTA 5.x: built-in syntax check
            CommandResult result = sshService.executeSudoCommand(credentials,
                    "pmtad --check '" + configPath + "' 2>&1");
            if (result.exitCode != 127) { // 127 = command not found
                return result.stdout;
            }
        }

        // PMTA 4.x fallback: dry-run start
        CommandResult result = sshService.executeSudoCommand(credentials,
                "pmtad -f '" + configPath + "' --dry-run 2>&1");
        if (result.exitCode != 127) {
            return result.stdout;
        }

        log.info("Config validation not available for {} on {}", version, credentials.getHost());
        return null; // Validation not available for this version
    }

    /**
     * Reload PMTA to apply config changes.
     * Tries graceful reload (SIGHUP) first, falls back to restart.
     */
    public boolean reloadPmta(Credentials.SshCredentials credentials) {
        // Try systemctl reload first
        CommandResult result = sshService.executeSudoCommand(credentials,
                "systemctl reload pmta 2>&1");
        if (result.exitCode == 0) {
            log.info("PMTA reloaded via systemctl");
            return true;
        }

        // Try SIGHUP
        result = sshService.executeSudoCommand(credentials,
                "kill -HUP $(pidof pmtad 2>/dev/null || cat /var/run/pmta.pid 2>/dev/null) 2>&1");
        if (result.exitCode == 0) {
            log.info("PMTA reloaded via SIGHUP");
            return true;
        }

        // Full restart as last resort
        result = sshService.executeSudoCommand(credentials,
                "systemctl restart pmta 2>&1 || service pmta restart 2>&1");
        if (result.exitCode == 0) {
            log.info("PMTA restarted");
            return true;
        }

        log.error("Failed to reload/restart PMTA: {}", result.stderr);
        return false;
    }

    /**
     * Check if PMTA is currently running.
     */
    public boolean isPmtaRunning(Credentials.SshCredentials credentials) {
        CommandResult result = sshService.executeSudoCommand(credentials,
                "systemctl is-active pmta 2>/dev/null || pidof pmtad >/dev/null 2>&1 && echo active");
        return result.isSuccess() && result.stdout != null && result.stdout.trim().contains("active");
    }

    /**
     * Get raw PMTA version string from the server.
     */
    public String getPmtaVersionRaw(Credentials.SshCredentials credentials) {
        // Try multiple methods to detect the version
        String[] commands = {
                "pmta version 2>&1",
                "pmtad --version 2>&1",
                "rpm -q powermta 2>/dev/null",
                "dpkg -s powermta 2>/dev/null | grep Version",
                "pmta show version 2>&1"
        };

        for (String cmd : commands) {
            CommandResult result = sshService.executeSudoCommand(credentials, cmd);
            if (result.isSuccess() && result.stdout != null && !result.stdout.trim().isEmpty()) {
                String output = result.stdout.trim();
                // Filter out error/noise lines
                if (!output.contains("not found") && !output.contains("No such file")) {
                    log.debug("PMTA version detected via '{}': {}", cmd, output);
                    return output;
                }
            }
        }

        log.warn("Could not detect PMTA version on {}", credentials.getHost());
        return null;
    }

    /**
     * Auto-detect the installed PMTA version and return a structured enum.
     *
     * Tries multiple detection methods:
     * 1. `pmta version` (PMTA 5.x)
     * 2. `pmtad --version` (PMTA 4.x/5.x)
     * 3. `rpm -q powermta` (RPM-based systems)
     * 4. `dpkg -s powermta` (Debian-based systems)
     * 5. `pmta show version` (legacy PMTA)
     *
     * @param credentials SSH credentials for the server
     * @return Detected PmtaVersion, or UNKNOWN if detection fails
     */
    public PmtaConfigModel.PmtaVersion detectVersion(Credentials.SshCredentials credentials) {
        String raw = getPmtaVersionRaw(credentials);
        if (raw == null) return PmtaConfigModel.PmtaVersion.UNKNOWN;

        PmtaConfigModel.PmtaVersion version = PmtaConfigModel.PmtaVersion.fromVersionString(raw);
        log.info("Detected {} on {} (raw: {})", version, credentials.getHost(), raw);
        return version;
    }

    /**
     * Auto-detect version and populate a config model with version info.
     */
    public void detectAndSetVersion(Credentials.SshCredentials credentials, PmtaConfigModel model) {
        String raw = getPmtaVersionRaw(credentials);
        PmtaConfigModel.PmtaVersion version = (raw != null)
                ? PmtaConfigModel.PmtaVersion.fromVersionString(raw)
                : PmtaConfigModel.PmtaVersion.UNKNOWN;
        model.setPmtaVersion(version);
        model.setPmtaVersionRaw(raw);
        log.info("Set model PMTA version: {} (raw: {})", version, raw);
    }

    // ==================== Parsing Helpers ====================

    private int parseVmtaBlock(String[] lines, int start, VmtaConfig vmta) {
        int i = start;
        while (i < lines.length) {
            String line = lines[i].trim();

            if (VMTA_BLOCK_END.matcher(line).find()) {
                return i + 1;
            }

            // Nested domain block
            Matcher domainMatcher = DOMAIN_BLOCK_START.matcher(line);
            if (domainMatcher.find()) {
                DomainConfig domain = new DomainConfig();
                domain.setName(domainMatcher.group(1).trim());
                i = parseDomainBlock(lines, i + 1, domain);
                vmta.getDomainOverrides().add(domain);
                continue;
            }

            if (line.isEmpty() || line.startsWith("#")) { i++; continue; }

            Matcher kv = KEY_VALUE.matcher(line);
            if (kv.find()) {
                String key = kv.group(1).toLowerCase();
                String value = kv.group(2).trim();
                // Strip inline comments
                int commentIdx = value.indexOf('#');
                if (commentIdx > 0) value = value.substring(0, commentIdx).trim();

                switch (key) {
                    case "smtp-source-host" -> vmta.setSmtpSourceHost(value);
                    case "max-smtp-out" -> vmta.setMaxSmtpOut(parseIntSafe(value));
                    case "max-msg-rate" -> vmta.setMaxMsgRate(parseRateValue(value));
                    case "max-connect" -> vmta.setMaxConnections(parseIntSafe(value));
                    case "max-msg-per-connection" -> vmta.setMaxMsgPerConnection(parseIntSafe(value));
                    case "retry-after" -> vmta.setRetryAfter(value);
                    case "max-retry-time" -> vmta.setMaxRetryTime(value);
                    case "backoff-to-normal-after" -> vmta.setBackoffToNormal(value);
                    case "domain-key-ehlo" -> vmta.setHeloName(value);
                    case "use-starttls" -> vmta.setSmtpTlsEnabled("yes".equalsIgnoreCase(value));
                    case "dkim-sign" -> vmta.setDkimSign(value);
                    default -> vmta.getExtraDirectives().add(line);
                }
            }
            i++;
        }
        return i;
    }

    private int parsePoolBlock(String[] lines, int start, PoolConfig pool) {
        int i = start;
        while (i < lines.length) {
            String line = lines[i].trim();

            if (POOL_BLOCK_END.matcher(line).find()) {
                return i + 1;
            }

            // Nested domain block
            Matcher domainMatcher = DOMAIN_BLOCK_START.matcher(line);
            if (domainMatcher.find()) {
                DomainConfig domain = new DomainConfig();
                domain.setName(domainMatcher.group(1).trim());
                i = parseDomainBlock(lines, i + 1, domain);
                pool.getDomainOverrides().add(domain);
                continue;
            }

            if (line.isEmpty() || line.startsWith("#")) { i++; continue; }

            Matcher kv = KEY_VALUE.matcher(line);
            if (kv.find()) {
                String key = kv.group(1).toLowerCase();
                String value = kv.group(2).trim();

                switch (key) {
                    case "virtual-mta" -> pool.getVmtaNames().add(value);
                    case "max-msg-rate" -> pool.setMaxMsgRate(parseRateValue(value));
                    case "pool-limit" -> pool.setPoolLimit(parseIntSafe(value));
                    default -> pool.getExtraDirectives().add(line);
                }
            }
            i++;
        }
        return i;
    }

    private int parseDomainBlock(String[] lines, int start, DomainConfig domain) {
        int i = start;
        while (i < lines.length) {
            String line = lines[i].trim();

            if (DOMAIN_BLOCK_END.matcher(line).find()) {
                return i + 1;
            }

            if (line.isEmpty() || line.startsWith("#")) { i++; continue; }

            Matcher kv = KEY_VALUE.matcher(line);
            if (kv.find()) {
                String key = kv.group(1).toLowerCase();
                String value = kv.group(2).trim();

                switch (key) {
                    case "max-smtp-out" -> domain.setMaxSmtpOut(parseIntSafe(value));
                    case "max-msg-rate" -> domain.setMaxMsgRate(parseRateValue(value));
                    case "max-connect" -> domain.setMaxConnections(parseIntSafe(value));
                    case "max-msg-per-connection" -> domain.setMaxMsgPerConnection(parseIntSafe(value));
                    case "retry-after" -> domain.setRetryAfter(value);
                    case "max-retry-time" -> domain.setMaxRetryTime(value);
                    case "backoff-to-normal-after" -> domain.setBackoffToNormal(value);
                    case "bounce-after" -> domain.setBounceAfter(value);
                    case "bounce-category-override" -> domain.setBounceCategoryOverride(value);
                    case "dkim-sign" -> domain.setDkimSign(value);
                    case "dkim-selector" -> domain.setDkimSelector(value);
                    default -> domain.getExtraDirectives().add(line);
                }
            }
            i++;
        }
        return i;
    }

    private void parseGlobalDirective(String line, PmtaConfigModel model) {
        Matcher kv = KEY_VALUE.matcher(line);
        if (!kv.find()) return;

        String key = kv.group(1).toLowerCase();
        String value = kv.group(2).trim();

        switch (key) {
            case "postmaster" -> model.setPostmaster(value);
            case "run-as-user" -> model.setRunAs(value);
            case "smtp-listener" -> {
                String[] parts = value.split(":");
                if (parts.length == 2) {
                    model.setSmtpListenerAddress(parts[0]);
                    model.setSmtpListenerPort(parseIntSafe(parts[1]));
                }
            }
            case "http-mgmt-port" -> model.setHttpMgmtPort(parseIntSafe(value));
            case "max-smtp-out" -> model.setMaxSmtpOut(parseIntSafe(value));
            case "max-smtp-in" -> model.setMaxSmtpIn(parseIntSafe(value));
            case "log-file" -> model.setLogFile(value);
            case "bounce-after" -> model.getBounceProcessing().setBounceAfter(value);
            default -> model.getExtraDirectives().add(line);
        }
    }

    private int parseIntSafe(String value) {
        try {
            // Strip non-numeric suffixes like "/min"
            String clean = value.replaceAll("[^0-9]", "");
            return clean.isEmpty() ? 0 : Integer.parseInt(clean);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private int parseRateValue(String value) {
        // Handle "100/min", "50/h", or plain "100"
        return parseIntSafe(value.split("/")[0]);
    }

    private void notify(ConfigProgressCallback callback, String message, boolean success) {
        if (callback != null) callback.onProgress(message, success);
    }

    private void notifyError(ConfigProgressCallback callback, String message, Exception e) {
        if (callback != null) callback.onError(message, e);
    }
}
