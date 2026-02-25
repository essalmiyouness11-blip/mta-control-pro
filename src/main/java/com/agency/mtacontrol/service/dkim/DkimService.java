package com.agency.mtacontrol.service.dkim;

import com.agency.mtacontrol.model.Credentials;
import com.agency.mtacontrol.model.IpAllocation;
import com.agency.mtacontrol.model.Server;
import com.agency.mtacontrol.service.dns.DnsProvider;
import com.agency.mtacontrol.service.ssh.SshConnectionService;
import org.bouncycastle.openssl.jcajce.JcaPEMWriter;
import org.bouncycastle.openssl.jcajce.JcaPKCS8Generator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.StringWriter;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Service for managing DKIM configurations in PowerMTA.
 *
 * Handles:
 * - DKIM RSA key pair generation
 * - PowerMTA DKIM configuration per VMTA
 * - DNS TXT record generation for DKIM public keys
 * - Configuration backup and restoration
 */
public class DkimService {

    private static final Logger log = LoggerFactory.getLogger(DkimService.class);

    // PowerMTA paths
    private static final String PMTA_CONFIG_DIR = "/etc/pmta";
    private static final String PMTA_DEFAULT_CONFIG = "/etc/pmta/config";
    private static final String DKIM_KEYS_DIR = "/etc/pmta/dkim";

    // Key settings
    private static final int DEFAULT_KEY_SIZE = 2048;

    private final SshConnectionService sshService;

    public DkimService() {
        this.sshService = new SshConnectionService();
    }

    public DkimService(SshConnectionService sshService) {
        this.sshService = sshService;
    }

    /**
     * Callback interface for tracking DKIM operation progress.
     */
    public interface DkimProgressCallback {
        void onProgress(String message, boolean success);
        void onError(String message, Exception e);
        void onComplete(DkimResult result);
    }

    /**
     * Result of DKIM configuration operation.
     */
    public static class DkimResult {
        public boolean success;
        public String serverId;
        public String serverLabel;
        public int keysGenerated;
        public int vmtasConfigured;
        public int dnsRecordsGenerated;
        public List<DkimKeyInfo> keys = new ArrayList<>();
        public List<String> errors = new ArrayList<>();
        public List<String> warnings = new ArrayList<>();
        public long executionTimeMs;

        public boolean hasErrors() {
            return !errors.isEmpty();
        }
    }

    /**
     * Information about a generated DKIM key.
     */
    public static class DkimKeyInfo {
        public String selector;
        public String domain;
        public String publicIp;
        public String privateKeyPath;
        public String privateKeyPem;      // PEM content for shared key deployment
        public String publicKeyBase64;
        public String dnsRecord;
        public String dnsTxtValue;
        public boolean configured;

        public String getDnsTxtHostname() {
            return selector + "._domainkey";
        }

        public String getFullDnsHostname(String baseDomain) {
            return selector + "._domainkey." + baseDomain;
        }
    }

    /**
     * Configuration for DKIM setup.
     */
    public static class DkimConfig {
        public String domain;               // Signing domain (e.g., "example.com")
        public String selector;             // DKIM selector (e.g., "mail", "dkim2024")
        public boolean useIpBasedSelectors; // Generate unique selector per IP
        public String selectorPrefix;       // Prefix for IP-based selectors (e.g., "ip" -> ip1, ip2)
        public int keySize = DEFAULT_KEY_SIZE;
        public boolean backupExisting = true;
        public boolean restartPmta = true;
        public String pmtaConfigPath;       // Custom PMTA config path (null = default)
        public int pmtaVersion = 5;         // PowerMTA version: 5=5.x, 45=4.5.x, 40=4.0.x, 3=3.x

        // VMTA configuration options
        public boolean configureAllVmtas = true;  // Configure DKIM for all VMTAs
        public List<String> vmtaNames;            // Specific VMTAs to configure (if not configureAllVmtas)

        public boolean isLegacyVersion() {
            return pmtaVersion <= 3;
        }
    }

    /**
     * VMTA information extracted from PowerMTA config.
     */
    public static class VmtaInfo {
        public String name;
        public String sourceIp;        // Private IP from smtp-source-host
        public String publicIp;         // Mapped public IP
        public String configFilePath;   // Path to the VMTA config file
        public int configStartLine;
        public int configEndLine;
        public boolean hasDkim;
        public String existingSelector;
        public String existingDomain;
    }

    // ==================== Main Operations ====================

    /**
     * Configure DKIM for a server with all its IPs.
     *
     * @param credentials SSH credentials for the server
     * @param server Server information
     * @param config DKIM configuration
     * @param callback Progress callback (can be null)
     * @return DkimResult with operation status
     */
    public DkimResult configureDkim(Credentials.SshCredentials credentials, Server server,
                                     DkimConfig config, DkimProgressCallback callback) {
        DkimResult result = new DkimResult();
        result.serverId = server.getId();
        result.serverLabel = server.getLabel();
        long startTime = System.currentTimeMillis();

        try {
            // Step 1: Test connection
            notifyProgress(callback, "Testing SSH connection to " + server.getDisplayName() + "...", true);
            SshConnectionService.ConnectionInfo connInfo = sshService.testConnection(credentials);
            if (!connInfo.connected) {
                result.errors.add("SSH connection failed: " + connInfo.error);
                notifyError(callback, "SSH connection failed", new Exception(connInfo.error));
                return result;
            }
            notifyProgress(callback, "  Connected to " + credentials.getHost() + " ✓", true);

            // Step 2: Check PowerMTA installation
            notifyProgress(callback, "Checking PowerMTA installation...", true);
            if (!checkPmtaInstalled(credentials)) {
                result.errors.add("PowerMTA is not installed or not accessible");
                notifyError(callback, "PowerMTA not found", null);
                return result;
            }
            notifyProgress(callback, "  PowerMTA found ✓", true);

            // Step 3: Create DKIM keys directory
            notifyProgress(callback, "Creating DKIM keys directory...", true);
            if (!ensureDkimDirectory(credentials)) {
                result.errors.add("Failed to create DKIM keys directory");
                notifyError(callback, "Failed to create DKIM directory", null);
                return result;
            }
            notifyProgress(callback, "  Directory " + DKIM_KEYS_DIR + " ready ✓", true);

            // Step 4: Backup existing config if requested
            if (config.backupExisting) {
                notifyProgress(callback, "Backing up existing configuration...", true);
                String backupPath = backupPmtaConfig(credentials, config);
                if (backupPath != null) {
                    notifyProgress(callback, "  Backup created: " + backupPath + " ✓", true);
                } else {
                    result.warnings.add("Could not create backup (continuing anyway)");
                    notifyProgress(callback, "  Backup skipped (file may not exist) ⚠", false);
                }
            }

            // Step 5: Collect all IPs for this server
            List<String> allIps = collectServerIps(server);
            notifyProgress(callback, "Found " + allIps.size() + " IP(s) to configure", true);

            // Step 6: Parse existing VMTA configurations
            notifyProgress(callback, "Analyzing PowerMTA VMTA configurations...", true);
            String pmtaConfigPath = config.pmtaConfigPath != null ? config.pmtaConfigPath : PMTA_DEFAULT_CONFIG;
            List<VmtaInfo> vmtas = parseVmtaConfigurations(credentials, pmtaConfigPath);

            if (vmtas.isEmpty()) {
                result.warnings.add("No VMTAs found on server - will generate keys but cannot configure VMTAs");
                notifyProgress(callback, "  No VMTAs found ⚠", false);
            } else {
                notifyProgress(callback, "  Found " + vmtas.size() + " VMTA(s) ✓", true);
            }

            // Step 7: Generate DKIM keys and configure VMTAs
            // Strategy: Generate one key per VMTA (not per public IP)
            notifyProgress(callback, "Generating DKIM keys and configuring VMTAs...", true);

            if (!vmtas.isEmpty()) {
                // Configure each VMTA with DKIM
                int vmtaIndex = 0;
                for (VmtaInfo vmta : vmtas) {
                    vmtaIndex++;
                    String selector = generateSelectorForVmta(config, vmta, vmtaIndex);
                    String vmtaIp = vmta.sourceIp != null ? vmta.sourceIp : "unknown";

                    notifyProgress(callback, "  [" + vmtaIndex + "/" + vmtas.size() + "] Processing VMTA: " + vmta.name + " (" + vmtaIp + ")", true);

                    try {
                        // Generate key pair for this VMTA
                        DkimKeyInfo keyInfo = generateDkimKey(credentials, selector, config.domain, vmtaIp, config.keySize);
                        result.keys.add(keyInfo);
                        result.keysGenerated++;
                        notifyProgress(callback, "    Generated key: " + selector + " ✓", true);

                        // Configure VMTA with DKIM
                        boolean configured = configureDkimForVmta(credentials, pmtaConfigPath, vmta, keyInfo, config);
                        if (configured) {
                            keyInfo.configured = true;
                            result.vmtasConfigured++;
                            notifyProgress(callback, "    Configured VMTA: " + vmta.name + " (" + vmta.configFilePath + ") ✓", true);
                        } else {
                            result.warnings.add("Could not configure VMTA " + vmta.name);
                            notifyProgress(callback, "    VMTA configuration failed ✗", false);
                        }

                        result.dnsRecordsGenerated++;

                    } catch (Exception e) {
                        result.errors.add("Failed to configure DKIM for VMTA " + vmta.name + ": " + e.getMessage());
                        notifyProgress(callback, "    Error: " + e.getMessage() + " ✗", false);
                        log.error("DKIM configuration failed for VMTA {}: {}", vmta.name, e.getMessage(), e);
                    }
                }
            } else {
                // No VMTAs found - generate keys based on public IPs for DNS records only
                notifyProgress(callback, "  Generating DKIM keys based on public IPs (no VMTA configuration)...", true);
                int keyIndex = 0;
                for (String ip : allIps) {
                    keyIndex++;
                    String selector = generateSelector(config, ip, keyIndex);

                    notifyProgress(callback, "  [" + keyIndex + "/" + allIps.size() + "] Generating key for IP: " + ip, true);

                    try {
                        DkimKeyInfo keyInfo = generateDkimKey(credentials, selector, config.domain, ip, config.keySize);
                        result.keys.add(keyInfo);
                        result.keysGenerated++;
                        result.dnsRecordsGenerated++;
                        notifyProgress(callback, "    Generated key: " + selector + " ✓", true);
                    } catch (Exception e) {
                        result.errors.add("Failed to generate DKIM key for IP " + ip + ": " + e.getMessage());
                        notifyProgress(callback, "    Error: " + e.getMessage() + " ✗", false);
                    }
                }
            }

            // Step 8: Restart PowerMTA if requested
            if (config.restartPmta && result.vmtasConfigured > 0) {
                notifyProgress(callback, "Restarting PowerMTA...", true);
                if (restartPmta(credentials)) {
                    notifyProgress(callback, "  PowerMTA restarted ✓", true);
                } else {
                    result.warnings.add("Failed to restart PowerMTA - manual restart may be required");
                    notifyProgress(callback, "  PowerMTA restart failed ⚠", false);
                }
            }

            result.success = result.keysGenerated > 0 && result.errors.isEmpty();

        } catch (Exception e) {
            result.errors.add("Unexpected error: " + e.getMessage());
            notifyError(callback, "Unexpected error", e);
            log.error("DKIM configuration failed for server {}: {}", server.getDisplayName(), e.getMessage(), e);
        }

        result.executionTimeMs = System.currentTimeMillis() - startTime;

        if (callback != null) {
            callback.onComplete(result);
        }

        return result;
    }

    /**
     * Generate DKIM key pair and save to server.
     *
     * @param credentials SSH credentials
     * @param selector DKIM selector
     * @param domain Signing domain
     * @param ip Associated IP address
     * @param keySize RSA key size
     * @return DkimKeyInfo with key details
     */
    public DkimKeyInfo generateDkimKey(Credentials.SshCredentials credentials, String selector,
                                        String domain, String ip, int keySize) throws Exception {
        DkimKeyInfo keyInfo = new DkimKeyInfo();
        keyInfo.selector = selector;
        keyInfo.domain = domain;
        keyInfo.publicIp = ip;

        // Generate RSA key pair
        KeyPairGenerator keyGen = KeyPairGenerator.getInstance("RSA");
        keyGen.initialize(keySize);
        KeyPair keyPair = keyGen.generateKeyPair();

        // Get private key in PEM format
        String privateKeyPem = getPrivateKeyPem(keyPair);

        // Get public key in base64 for DNS
        RSAPublicKey publicKey = (RSAPublicKey) keyPair.getPublic();
        keyInfo.publicKeyBase64 = Base64.getEncoder().encodeToString(publicKey.getEncoded());

        // Generate DNS TXT record value
        keyInfo.dnsTxtValue = "v=DKIM1; k=rsa; p=" + keyInfo.publicKeyBase64;
        keyInfo.dnsRecord = selector + "._domainkey." + domain + " TXT \"" + keyInfo.dnsTxtValue + "\"";

        // Save private key to server
        String keyFileName = selector + "." + domain + ".pem";
        keyInfo.privateKeyPath = DKIM_KEYS_DIR + "/" + keyFileName;

        SshConnectionService.CommandResult writeResult = sshService.writeFile(
                credentials, keyInfo.privateKeyPath, privateKeyPem, true);

        if (!writeResult.isSuccess()) {
            throw new Exception("Failed to write private key: " + writeResult.error);
        }

        // Set proper permissions (readable only by root/pmta)
        sshService.setPermissions(credentials, keyInfo.privateKeyPath, "600", true);
        sshService.setOwnership(credentials, keyInfo.privateKeyPath, "pmta:pmta");

        log.info("Generated DKIM key: selector={}, domain={}, ip={}, path={}",
                selector, domain, ip, keyInfo.privateKeyPath);

        return keyInfo;
    }

    /**
     * Generate a DKIM key pair locally without deploying to any server.
     * Used for generating a shared key that will be deployed to multiple servers.
     *
     * @param domain Signing domain
     * @param selector DKIM selector
     * @param keySize RSA key size (1024, 2048, or 4096)
     * @return DkimKeyInfo with key details (privateKeyPem is included for deployment)
     */
    public DkimKeyInfo generateDkimKey(String domain, String selector, int keySize) throws Exception {
        DkimKeyInfo keyInfo = new DkimKeyInfo();
        keyInfo.selector = selector;
        keyInfo.domain = domain;

        // Generate RSA key pair
        KeyPairGenerator keyGen = KeyPairGenerator.getInstance("RSA");
        keyGen.initialize(keySize);
        KeyPair keyPair = keyGen.generateKeyPair();

        // Get private key in PEM format
        keyInfo.privateKeyPem = getPrivateKeyPem(keyPair);

        // Get public key in base64 for DNS
        RSAPublicKey publicKey = (RSAPublicKey) keyPair.getPublic();
        keyInfo.publicKeyBase64 = Base64.getEncoder().encodeToString(publicKey.getEncoded());

        // Generate DNS TXT record value
        keyInfo.dnsTxtValue = "v=DKIM1; k=rsa; p=" + keyInfo.publicKeyBase64;
        keyInfo.dnsRecord = selector + "._domainkey." + domain + " TXT \"" + keyInfo.dnsTxtValue + "\"";

        // Set the expected key path (will be created when deployed)
        String keyFileName = selector + "." + domain + ".pem";
        keyInfo.privateKeyPath = DKIM_KEYS_DIR + "/" + keyFileName;

        log.info("Generated shared DKIM key locally: selector={}, domain={}, keySize={}",
                selector, domain, keySize);

        return keyInfo;
    }

    /**
     * Deploy a pre-generated shared DKIM key to a server and configure all VMTAs.
     *
     * @param credentials SSH credentials for the server
     * @param server Server information
     * @param sharedKey Pre-generated DKIM key info
     * @param config DKIM configuration
     * @param callback Progress callback (can be null)
     * @return DkimResult with operation status
     */
    public DkimResult deploySharedDkimKey(Credentials.SshCredentials credentials, Server server,
                                           DkimKeyInfo sharedKey, DkimConfig config, DkimProgressCallback callback) {
        DkimResult result = new DkimResult();
        result.serverId = server.getId();
        result.serverLabel = server.getLabel();
        long startTime = System.currentTimeMillis();

        try {
            // Step 1: Check PowerMTA installation
            notifyProgress(callback, "Checking PowerMTA installation...", true);
            if (!checkPmtaInstalled(credentials)) {
                result.errors.add("PowerMTA is not installed or not accessible");
                notifyError(callback, "PowerMTA not found", null);
                return result;
            }
            notifyProgress(callback, "  PowerMTA found ✓", true);

            // Step 2: Create DKIM keys directory
            notifyProgress(callback, "Creating DKIM keys directory...", true);
            if (!ensureDkimDirectory(credentials)) {
                result.errors.add("Failed to create DKIM keys directory");
                notifyError(callback, "Failed to create DKIM directory", null);
                return result;
            }
            notifyProgress(callback, "  Directory " + DKIM_KEYS_DIR + " ready ✓", true);

            // Step 3: Backup existing config if requested
            if (config.backupExisting) {
                notifyProgress(callback, "Backing up existing configuration...", true);
                String backupPath = backupPmtaConfig(credentials, config);
                if (backupPath != null) {
                    notifyProgress(callback, "  Backup created: " + backupPath + " ✓", true);
                } else {
                    result.warnings.add("Could not create backup (continuing anyway)");
                    notifyProgress(callback, "  Backup skipped ⚠", false);
                }
            }

            // Step 4: Deploy the shared private key to this server
            notifyProgress(callback, "Deploying shared DKIM private key...", true);
            SshConnectionService.CommandResult writeResult = sshService.writeFile(
                    credentials, sharedKey.privateKeyPath, sharedKey.privateKeyPem, true);

            if (!writeResult.isSuccess()) {
                result.errors.add("Failed to write private key: " + writeResult.error);
                notifyError(callback, "Failed to deploy private key", new Exception(writeResult.error));
                return result;
            }

            // Set proper permissions (readable only by root/pmta)
            sshService.setPermissions(credentials, sharedKey.privateKeyPath, "600", true);
            sshService.setOwnership(credentials, sharedKey.privateKeyPath, "pmta:pmta");
            notifyProgress(callback, "  Private key deployed to " + sharedKey.privateKeyPath + " ✓", true);

            // Step 5: Add domain-key directive to main PMTA config (only for PMTA 4.x/5.x)
            if (!config.isLegacyVersion()) {
                notifyProgress(callback, "Adding domain-key to main PowerMTA config...", true);
                boolean domainKeyAdded = addDomainKeyToMainConfig(credentials, sharedKey);
                if (domainKeyAdded) {
                    notifyProgress(callback, "  domain-key directive added to /etc/pmta/config ✓", true);
                } else {
                    result.warnings.add("Could not add domain-key to main config");
                    notifyProgress(callback, "  Warning: Could not add domain-key ⚠", false);
                }
            } else {
                notifyProgress(callback, "Skipping domain-key (legacy PowerMTA 3.x uses dk-sign)", true);
            }

            // Step 6: Scan for VMTAs and configure them
            notifyProgress(callback, "Scanning for VMTAs...", true);
            String configPath = config.pmtaConfigPath != null ? config.pmtaConfigPath : PMTA_DEFAULT_CONFIG;
            List<VmtaInfo> vmtas = parseVmtaConfigurations(credentials, configPath);
            notifyProgress(callback, "  Found " + vmtas.size() + " VMTA(s)", true);

            if (vmtas.isEmpty()) {
                result.warnings.add("No VMTAs found to configure");
                notifyProgress(callback, "  Warning: No VMTAs found ⚠", false);
            } else {
                // Step 7: Configure DKIM for each VMTA (add dkim-sign yes)
                notifyProgress(callback, "Configuring VMTAs with dkim-sign...", true);
                for (VmtaInfo vmta : vmtas) {
                    boolean configured = configureDkimForVmta(credentials, config.pmtaConfigPath, vmta, sharedKey, config);
                    if (configured) {
                        result.vmtasConfigured++;
                        notifyProgress(callback, "  Configured VMTA: " + vmta.name + " ✓", true);
                    } else {
                        result.warnings.add("Failed to configure VMTA: " + vmta.name);
                        notifyProgress(callback, "  Failed to configure VMTA: " + vmta.name + " ✗", false);
                    }
                }
            }

            // Step 7: Restart PowerMTA if requested
            if (config.restartPmta) {
                notifyProgress(callback, "Restarting PowerMTA...", true);
                boolean restarted = restartPmta(credentials);
                if (restarted) {
                    notifyProgress(callback, "  PowerMTA restarted successfully ✓", true);
                } else {
                    result.warnings.add("Failed to restart PowerMTA - manual restart required");
                    notifyProgress(callback, "  PowerMTA restart failed ⚠", false);
                }
            }

            // Mark success if we configured at least one VMTA
            result.success = result.vmtasConfigured > 0;
            result.keysGenerated = 0; // Key was pre-generated, not generated here
            result.keys.add(sharedKey); // Reference the shared key

        } catch (Exception e) {
            result.errors.add("Unexpected error: " + e.getMessage());
            notifyError(callback, "Unexpected error", e);
            log.error("Error deploying shared DKIM key to server", e);
        }

        result.executionTimeMs = System.currentTimeMillis() - startTime;
        if (callback != null) {
            callback.onComplete(result);
        }
        return result;
    }

    /**
     * Get DNS TXT records for all generated DKIM keys.
     * These need to be added to DNS for DKIM to work.
     *
     * @param result DkimResult from configureDkim
     * @return List of DNS TXT record strings
     */
    public List<String> getDnsRecords(DkimResult result) {
        List<String> records = new ArrayList<>();
        for (DkimKeyInfo key : result.keys) {
            records.add(key.dnsRecord);
        }
        return records;
    }

    /**
     * Verify DKIM configuration on server by checking if keys exist and PMTA config is correct.
     *
     * @param credentials SSH credentials
     * @param config DKIM configuration
     * @return Map of verification results per selector
     */
    public Map<String, Boolean> verifyDkimConfiguration(Credentials.SshCredentials credentials, DkimConfig config) {
        Map<String, Boolean> results = new HashMap<>();

        // Get PMTA config
        String configPath = config.pmtaConfigPath != null ? config.pmtaConfigPath : PMTA_DEFAULT_CONFIG;
        SshConnectionService.CommandResult readResult = sshService.readFile(credentials, configPath, true);

        if (!readResult.isSuccess()) {
            log.warn("Could not read PMTA config for verification");
            return results;
        }

        String configContent = readResult.stdout;

        // Check for DKIM domain-key entries (PowerMTA format: domain-key selector,domain,keyfile)
        Pattern dkimPattern = Pattern.compile("domain-key\\s+([\\w.-]+),([\\w.-]+),(.+)");
        Matcher matcher = dkimPattern.matcher(configContent);

        while (matcher.find()) {
            String selector = matcher.group(1);
            String domain = matcher.group(2);
            String keyPath = matcher.group(3).trim();

            // Check if key file exists
            boolean keyExists = sshService.fileExists(credentials, keyPath);
            results.put(selector + "._domainkey." + domain, keyExists);
        }

        return results;
    }

    // ==================== Helper Methods ====================

    /**
     * Check if PowerMTA is installed.
     */
    private boolean checkPmtaInstalled(Credentials.SshCredentials credentials) {
        // Check for pmta binary
        SshConnectionService.CommandResult result = sshService.executeCommand(credentials, "which pmta || which /usr/sbin/pmta");
        if (result.isSuccess() && !result.stdout.trim().isEmpty()) {
            return true;
        }

        // Check for config directory
        return sshService.directoryExists(credentials, PMTA_CONFIG_DIR);
    }

    /**
     * Ensure DKIM keys directory exists.
     */
    private boolean ensureDkimDirectory(Credentials.SshCredentials credentials) {
        if (sshService.directoryExists(credentials, DKIM_KEYS_DIR)) {
            return true;
        }

        SshConnectionService.CommandResult result = sshService.createDirectory(credentials, DKIM_KEYS_DIR, true);
        if (result.isSuccess()) {
            // Set ownership
            sshService.setOwnership(credentials, DKIM_KEYS_DIR, "pmta:pmta");
            sshService.setPermissions(credentials, DKIM_KEYS_DIR, "700", true);
            return true;
        }

        return false;
    }

    /**
     * Backup PowerMTA configuration.
     */
    private String backupPmtaConfig(Credentials.SshCredentials credentials, DkimConfig config) {
        String configPath = config.pmtaConfigPath != null ? config.pmtaConfigPath : PMTA_DEFAULT_CONFIG;

        if (!sshService.fileExists(credentials, configPath)) {
            return null;
        }

        String timestamp = String.valueOf(Instant.now().getEpochSecond());
        String backupPath = configPath + ".backup." + timestamp;

        SshConnectionService.CommandResult result = sshService.executeSudoCommand(
                credentials, "cp '" + configPath + "' '" + backupPath + "'");

        return result.isSuccess() ? backupPath : null;
    }

    /**
     * Collect all public IPs for a server (primary + secondary).
     */
    private List<String> collectServerIps(Server server) {
        List<String> ips = new ArrayList<>();

        if (server.getPrimaryPublicIp() != null && !server.getPrimaryPublicIp().isEmpty()) {
            ips.add(server.getPrimaryPublicIp());
        }

        if (server.getSecondaryIps() != null) {
            for (IpAllocation alloc : server.getSecondaryIps()) {
                if (alloc.getPublicIp() != null && !alloc.getPublicIp().isEmpty()) {
                    ips.add(alloc.getPublicIp());
                }
            }
        }

        return ips;
    }

    /**
     * Generate DKIM selector based on config.
     */
    private String generateSelector(DkimConfig config, String ip, int index) {
        if (!config.useIpBasedSelectors) {
            return config.selector;
        }

        String prefix = config.selectorPrefix != null ? config.selectorPrefix : "dkim";

        // Use last octet of IP or index
        if (ip != null && ip.contains(".")) {
            String lastOctet = ip.substring(ip.lastIndexOf('.') + 1);
            return prefix + lastOctet;
        }

        return prefix + index;
    }

    /**
     * Generate DKIM selector for a VMTA.
     */
    private String generateSelectorForVmta(DkimConfig config, VmtaInfo vmta, int index) {
        if (!config.useIpBasedSelectors) {
            return config.selector;
        }

        String prefix = config.selectorPrefix != null ? config.selectorPrefix : "dkim";

        // Use VMTA name or last octet of private IP
        if (vmta.sourceIp != null && vmta.sourceIp.contains(".")) {
            String lastOctet = vmta.sourceIp.substring(vmta.sourceIp.lastIndexOf('.') + 1);
            return prefix + lastOctet;
        }

        // Fallback to index
        return prefix + index;
    }

    /**
     * Parse VMTA configurations from PowerMTA config files.
     * Scans both the main config and /etc/pmta/vmtas/*.conf directory.
     */
    private List<VmtaInfo> parseVmtaConfigurations(Credentials.SshCredentials credentials, String configPath) {
        List<VmtaInfo> vmtas = new ArrayList<>();

        // First, scan the /etc/pmta/vmtas/ directory for individual VMTA files
        String vmtasDir = PMTA_CONFIG_DIR + "/vmtas";
        SshConnectionService.CommandResult listResult = sshService.executeCommand(
                credentials, "ls -1 " + vmtasDir + "/*.conf 2>/dev/null || echo ''");

        if (listResult.isSuccess() && !listResult.stdout.trim().isEmpty()) {
            String[] vmtaFiles = listResult.stdout.trim().split("\n");
            for (String vmtaFile : vmtaFiles) {
                if (vmtaFile.trim().isEmpty() || !vmtaFile.endsWith(".conf")) continue;

                List<VmtaInfo> fileVmtas = parseVmtaFile(credentials, vmtaFile.trim());
                vmtas.addAll(fileVmtas);
            }
            log.info("Found {} VMTAs in {} directory", vmtas.size(), vmtasDir);
        }

        // If no VMTAs found in directory, try parsing the main config file
        if (vmtas.isEmpty()) {
            log.info("No VMTAs in vmtas directory, checking main config: {}", configPath);
            vmtas = parseVmtaFile(credentials, configPath);
        }

        return vmtas;
    }

    /**
     * Parse VMTAs from a single config file.
     */
    private List<VmtaInfo> parseVmtaFile(Credentials.SshCredentials credentials, String filePath) {
        List<VmtaInfo> vmtas = new ArrayList<>();

        SshConnectionService.CommandResult result = sshService.readFile(credentials, filePath, true);
        if (!result.isSuccess()) {
            log.warn("Could not read PMTA config file {}: {}", filePath, result.error);
            return vmtas;
        }

        String[] lines = result.stdout.split("\n");
        VmtaInfo currentVmta = null;
        int lineNum = 0;

        for (String line : lines) {
            lineNum++;
            String trimmed = line.trim();

            // Start of VMTA block
            if (trimmed.startsWith("<virtual-mta ") || trimmed.startsWith("<virtual-mta>")) {
                // Extract VMTA name
                Pattern namePattern = Pattern.compile("<virtual-mta\\s+([^>]+)>");
                Matcher matcher = namePattern.matcher(trimmed);
                if (matcher.find()) {
                    currentVmta = new VmtaInfo();
                    currentVmta.name = matcher.group(1).trim();
                    currentVmta.configFilePath = filePath;
                    currentVmta.configStartLine = lineNum;
                }
            }
            // End of VMTA block
            else if (trimmed.equals("</virtual-mta>") && currentVmta != null) {
                currentVmta.configEndLine = lineNum;
                vmtas.add(currentVmta);
                currentVmta = null;
            }
            // VMTA properties
            else if (currentVmta != null) {
                // Check for source IP
                if (trimmed.startsWith("smtp-source-host")) {
                    String[] parts = trimmed.split("\\s+");
                    if (parts.length >= 2) {
                        // Extract IP (may have hostname after it)
                        String sourceHost = parts[1];
                        // If it's an IP, use it directly
                        if (sourceHost.matches("\\d+\\.\\d+\\.\\d+\\.\\d+.*")) {
                            currentVmta.sourceIp = sourceHost;
                        }
                    }
                }
                // Check for existing DKIM (dkim-sign yes enables signing)
                else if (trimmed.startsWith("dkim-sign")) {
                    currentVmta.hasDkim = trimmed.contains("yes");
                }
                // Check for domain-key directive (PowerMTA format: domain-key selector,domain,keyfile)
                else if (trimmed.startsWith("domain-key")) {
                    Pattern domainKeyPattern = Pattern.compile("domain-key\\s+([\\w.-]+),([\\w.-]+),(.+)");
                    Matcher matcher = domainKeyPattern.matcher(trimmed);
                    if (matcher.find()) {
                        currentVmta.existingSelector = matcher.group(1);
                        currentVmta.existingDomain = matcher.group(2);
                        currentVmta.hasDkim = true;
                    }
                }
            }
        }

        return vmtas;
    }

    /**
     * Find VMTA configuration for a specific IP.
     */
    private VmtaInfo findVmtaForIp(List<VmtaInfo> vmtas, String ip) {
        for (VmtaInfo vmta : vmtas) {
            if (ip.equals(vmta.sourceIp)) {
                return vmta;
            }
        }

        // Try partial match (IP at start of source-host value)
        for (VmtaInfo vmta : vmtas) {
            if (vmta.sourceIp != null && vmta.sourceIp.startsWith(ip)) {
                return vmta;
            }
        }

        return null;
    }

    /**
     * Configure DKIM for a specific VMTA.
     * Uses the VMTA's own config file path if available.
     */
    private boolean configureDkimForVmta(Credentials.SshCredentials credentials, String defaultConfigPath,
                                          VmtaInfo vmta, DkimKeyInfo keyInfo, DkimConfig config) {
        // Use VMTA's own config file if available, otherwise use default
        String configPath = vmta.configFilePath != null ? vmta.configFilePath : defaultConfigPath;

        // Read current config
        SshConnectionService.CommandResult readResult = sshService.readFile(credentials, configPath, true);
        if (!readResult.isSuccess()) {
            log.error("Could not read VMTA config file: {}", configPath);
            return false;
        }

        String[] lines = readResult.stdout.split("\n");
        StringBuilder newConfig = new StringBuilder();
        boolean inTargetVmta = false;
        boolean dkimAdded = false;
        int lineNum = 0;

        for (String line : lines) {
            lineNum++;

            // Check if entering target VMTA
            if (lineNum == vmta.configStartLine) {
                inTargetVmta = true;
            }

            // If in target VMTA and about to close, add DKIM signing directive
            if (inTargetVmta && line.trim().equals("</virtual-mta>") && !dkimAdded) {
                if (config.isLegacyVersion()) {
                    // PowerMTA 3.x uses dk-sign directive (legacy DomainKeys)
                    newConfig.append("    dk-sign yes\n");
                } else if (config.pmtaVersion >= 5) {
                    // PowerMTA 5.x: simple dkim-sign yes (auto-references domain-key)
                    newConfig.append("    dkim-sign yes\n");
                } else {
                    // PowerMTA 4.x: must specify selector and domain
                    // Format: dkim-sign yes, <selector>, <domain>
                    newConfig.append("    dkim-sign yes, ").append(keyInfo.selector)
                             .append(", ").append(keyInfo.domain).append("\n");
                }
                dkimAdded = true;
            }

            // Skip existing dkim-sign, dk-sign, or domain-key lines if replacing
            if (inTargetVmta && (line.trim().startsWith("dkim-sign") ||
                                 line.trim().startsWith("dk-sign") ||
                                 line.trim().startsWith("domain-key"))) {
                newConfig.append("    # Previous: ").append(line.trim()).append("\n");
                continue;
            }

            newConfig.append(line).append("\n");

            // Check if exiting target VMTA
            if (lineNum == vmta.configEndLine) {
                inTargetVmta = false;
            }
        }

        // Write updated config
        SshConnectionService.CommandResult writeResult = sshService.writeFile(
                credentials, configPath, newConfig.toString(), true);

        if (writeResult.isSuccess()) {
            log.info("Updated VMTA config: {} with DKIM for selector {}", configPath, keyInfo.selector);
        } else {
            log.error("Failed to write VMTA config: {}", configPath);
        }

        return writeResult.isSuccess();
    }

    /**
     * Add domain-key directive to main PowerMTA config file.
     * The domain-key must be at the global level, not inside a virtual-mta block.
     */
    private boolean addDomainKeyToMainConfig(Credentials.SshCredentials credentials, DkimKeyInfo keyInfo) {
        // Read current main config
        SshConnectionService.CommandResult readResult = sshService.readFile(credentials, PMTA_DEFAULT_CONFIG, true);
        if (!readResult.isSuccess()) {
            log.error("Could not read main PMTA config: {}", PMTA_DEFAULT_CONFIG);
            return false;
        }

        String content = readResult.stdout;
        String domainKeyLine = "domain-key " + keyInfo.selector + "," + keyInfo.domain + "," + keyInfo.privateKeyPath;

        // Check if this domain-key already exists
        if (content.contains("domain-key " + keyInfo.selector + "," + keyInfo.domain + ",")) {
            // Remove old domain-key line for this selector/domain
            String[] lines = content.split("\n");
            StringBuilder newContent = new StringBuilder();
            for (String line : lines) {
                if (line.trim().startsWith("domain-key " + keyInfo.selector + "," + keyInfo.domain + ",")) {
                    newContent.append("# Previous: ").append(line.trim()).append("\n");
                } else {
                    newContent.append(line).append("\n");
                }
            }
            content = newContent.toString();
        }

        // Find the right place to add domain-key (before any virtual-mta blocks)
        StringBuilder newConfig = new StringBuilder();
        String[] lines = content.split("\n");
        boolean domainKeyAdded = false;

        for (String line : lines) {
            // Add domain-key before first virtual-mta or include directive for vmtas
            if (!domainKeyAdded && (line.trim().startsWith("<virtual-mta") ||
                                    line.trim().startsWith("include") ||
                                    line.trim().startsWith("<source"))) {
                newConfig.append("\n# DKIM domain key for ").append(keyInfo.domain).append("\n");
                newConfig.append(domainKeyLine).append("\n\n");
                domainKeyAdded = true;
            }
            newConfig.append(line).append("\n");
        }

        // If no virtual-mta found, add at the end
        if (!domainKeyAdded) {
            newConfig.append("\n# DKIM domain key for ").append(keyInfo.domain).append("\n");
            newConfig.append(domainKeyLine).append("\n");
        }

        // Write updated config
        SshConnectionService.CommandResult writeResult = sshService.writeFile(
                credentials, PMTA_DEFAULT_CONFIG, newConfig.toString(), true);

        if (writeResult.isSuccess()) {
            log.info("Added domain-key to main config: {}", domainKeyLine);
        } else {
            log.error("Failed to write main PMTA config");
        }

        return writeResult.isSuccess();
    }

    /**
     * Restart PowerMTA service.
     */
    private boolean restartPmta(Credentials.SshCredentials credentials) {
        // Try systemctl first, then service command
        SshConnectionService.CommandResult result = sshService.executeSudoCommand(
                credentials, "systemctl restart pmta 2>/dev/null || service pmta restart");
        return result.exitCode == 0;
    }

    /**
     * Get private key in PEM format.
     */
    private String getPrivateKeyPem(KeyPair keyPair) throws Exception {
        StringWriter sw = new StringWriter();
        try (JcaPEMWriter pemWriter = new JcaPEMWriter(sw)) {
            pemWriter.writeObject(new JcaPKCS8Generator(keyPair.getPrivate(), null));
        }
        return sw.toString();
    }

    /**
     * Notify progress callback.
     */
    private void notifyProgress(DkimProgressCallback callback, String message, boolean success) {
        if (callback != null) {
            callback.onProgress(message, success);
        }
        log.info("DKIM Progress: {}", message);
    }

    /**
     * Notify error callback.
     */
    private void notifyError(DkimProgressCallback callback, String message, Exception e) {
        if (callback != null) {
            callback.onError(message, e);
        }
        if (e != null) {
            log.error("DKIM Error: {} - {}", message, e.getMessage());
        } else {
            log.error("DKIM Error: {}", message);
        }
    }

    // ==================== DNS Record Generation ====================

    /**
     * Generate Cloudflare-ready DKIM TXT record value.
     * Cloudflare requires quotes around TXT values.
     */
    public String generateCloudflareDkimValue(DkimKeyInfo keyInfo) {
        return "\"" + keyInfo.dnsTxtValue + "\"";
    }

    /**
     * Generate DKIM DNS TXT records for all keys in a result.
     * Returns a map of hostname -> value for DNS API calls.
     */
    public Map<String, String> generateDnsRecordMap(DkimResult result) {
        Map<String, String> records = new HashMap<>();
        for (DkimKeyInfo key : result.keys) {
            String hostname = key.getDnsTxtHostname();
            records.put(hostname, key.dnsTxtValue);
        }
        return records;
    }

    // ==================== DNS Record Addition ====================

    /**
     * Result of adding DKIM DNS records.
     */
    public static class DnsAdditionResult {
        public int totalRecords;
        public int successCount;
        public int failedCount;
        public List<String> successfulRecords = new ArrayList<>();
        public Map<String, String> failedRecords = new HashMap<>();
        public String message;

        public boolean isSuccess() {
            return failedCount == 0 && successCount > 0;
        }

        public boolean isPartialSuccess() {
            return successCount > 0 && failedCount > 0;
        }
    }

    /**
     * Add DKIM DNS TXT records using a DNS provider.
     *
     * @param dnsProvider The DNS provider to use for adding records
     * @param keys List of DKIM keys with DNS record information
     * @param ttl TTL for DNS records (default 3600)
     * @param callback Optional progress callback
     * @return DnsAdditionResult with operation status
     */
    public DnsAdditionResult addDkimDnsRecords(DnsProvider dnsProvider, List<DkimKeyInfo> keys,
                                                int ttl, DkimProgressCallback callback) {
        DnsAdditionResult result = new DnsAdditionResult();
        result.totalRecords = keys.size();

        if (keys.isEmpty()) {
            result.message = "No DKIM keys to add DNS records for";
            return result;
        }

        notifyProgress(callback, "Updating " + keys.size() + " DKIM DNS TXT record(s) on " +
                dnsProvider.getProviderName() + "...", true);

        for (DkimKeyInfo key : keys) {
            String hostname = key.getDnsTxtHostname();
            String value = key.dnsTxtValue;
            String fullHostname = hostname + "." + key.domain;

            try {
                // Step 1: Delete existing DKIM record if it exists
                notifyProgress(callback, "  Checking for existing record: " + fullHostname, true);
                try {
                    boolean deleted = dnsProvider.deleteTxtRecord(hostname);
                    if (deleted) {
                        notifyProgress(callback, "    Deleted old DKIM record ✓", true);
                    } else {
                        notifyProgress(callback, "    No existing record found (OK)", true);
                    }
                } catch (DnsProvider.DnsException deleteEx) {
                    // Record might not exist, that's OK - continue with adding
                    notifyProgress(callback, "    No existing record to delete (OK)", true);
                    log.debug("No existing DKIM record to delete for {}: {}", hostname, deleteEx.getMessage());
                }

                // Step 2: Add the new DKIM record
                notifyProgress(callback, "  Adding new record: " + fullHostname, true);

                boolean success = dnsProvider.setTxtRecord(hostname, value, ttl);

                if (success) {
                    result.successCount++;
                    result.successfulRecords.add(fullHostname);
                    notifyProgress(callback, "    Added successfully ✓", true);
                } else {
                    result.failedCount++;
                    result.failedRecords.put(fullHostname, "Unknown error");
                    notifyProgress(callback, "    Failed to add ✗", false);
                }

            } catch (DnsProvider.DnsException e) {
                result.failedCount++;
                result.failedRecords.put(fullHostname, e.getMessage());
                notifyProgress(callback, "    Error: " + e.getMessage() + " ✗", false);
                log.error("Failed to add DKIM DNS record for {}: {}", hostname, e.getMessage());
            }
        }

        // Build result message
        if (result.isSuccess()) {
            result.message = "All " + result.successCount + " DKIM DNS records added successfully";
        } else if (result.isPartialSuccess()) {
            result.message = result.successCount + " of " + result.totalRecords +
                    " DKIM DNS records added (" + result.failedCount + " failed)";
        } else {
            result.message = "Failed to add DKIM DNS records: " + result.failedCount + " failures";
        }

        notifyProgress(callback, result.message, result.isSuccess());

        return result;
    }

    /**
     * Add DKIM DNS TXT records with default TTL (3600).
     */
    public DnsAdditionResult addDkimDnsRecords(DnsProvider dnsProvider, List<DkimKeyInfo> keys,
                                                DkimProgressCallback callback) {
        return addDkimDnsRecords(dnsProvider, keys, 3600, callback);
    }

    /**
     * Add DKIM DNS records from a DkimResult.
     */
    public DnsAdditionResult addDkimDnsRecords(DnsProvider dnsProvider, DkimResult dkimResult,
                                                DkimProgressCallback callback) {
        return addDkimDnsRecords(dnsProvider, dkimResult.keys, 3600, callback);
    }
}
