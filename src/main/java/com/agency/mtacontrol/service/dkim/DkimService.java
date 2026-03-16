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

        // Optional DKIM identity (dkim-identity @domain) — if set, overrides the default signing identity
        public String dkimIdentity;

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

            // Step 4: Backup existing config (always, for auto-restore if PMTA fails)
            notifyProgress(callback, "Backing up existing configuration...", true);
            String mainBackupPath = backupPmtaConfig(credentials, config);
            if (mainBackupPath != null) {
                notifyProgress(callback, "  Backup created: " + mainBackupPath + " ✓", true);
            } else {
                notifyProgress(callback, "  Backup skipped (file may not exist) ⚠", false);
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

                        // Add domain-key + <domain> block to main PMTA config
                        // DKIM signing is configured at global level, NOT inside <virtual-mta> blocks
                        if (!config.isLegacyVersion()) {
                            boolean domainKeyAdded = addDomainKeyToMainConfig(credentials, keyInfo);
                            if (domainKeyAdded) {
                                keyInfo.configured = true;
                                result.vmtasConfigured++;
                                notifyProgress(callback, "    Added domain-key + dkim-sign to main config ✓", true);
                            } else {
                                result.warnings.add("Could not add domain-key for " + keyInfo.selector + " to main config");
                                notifyProgress(callback, "    Warning: Could not add domain-key to main config ⚠", false);
                            }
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

            // Step 8: Reload PowerMTA to apply new DKIM configuration
            if (config.restartPmta && result.vmtasConfigured > 0) {
                // Validate config if possible (non-blocking — most PMTA versions lack a check command)
                validatePmtaConfig(credentials, callback);

                // Reload PMTA: tries systemctl reload → SIGHUP → restart (with recovery)
                boolean reloaded = reloadPmta(credentials, callback);
                if (!reloaded || !isPmtaRunning(credentials)) {
                    // PMTA failed to start — auto-restore from backup
                    if (mainBackupPath != null) {
                        notifyProgress(callback, "  PMTA failed! Restoring config from backup...", false);
                        restoreConfigFromBackup(credentials, mainBackupPath, config);
                        sshService.executeSudoCommand(credentials, "systemctl restart pmta 2>&1");
                        try { Thread.sleep(2000); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
                        if (isPmtaRunning(credentials)) {
                            notifyProgress(callback, "  Config restored, PMTA running with previous config ✓", true);
                            result.warnings.add("DKIM config caused PMTA failure — restored previous config. Check server logs.");
                        } else {
                            result.errors.add("PMTA could not be started even after config restore");
                            notifyProgress(callback, "  CRITICAL: PMTA still not running after restore ✗", false);
                        }
                    } else {
                        result.errors.add("Failed to reload PowerMTA and no backup available for restore");
                    }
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

        // Convert key from PKCS#8 (BEGIN PRIVATE KEY) to PKCS#1 (BEGIN RSA PRIVATE KEY)
        // PowerMTA requires PKCS#1 traditional RSA format — PKCS#8 causes startup failures
        convertKeyToPkcs1(credentials, keyInfo.privateKeyPath);

        // Set proper permissions (readable only by root/pmta)
        sshService.setPermissions(credentials, keyInfo.privateKeyPath, "600", true);
        sshService.setOwnership(credentials, keyInfo.privateKeyPath, "pmta:pmta");

        log.info("Generated DKIM key: selector={}, domain={}, ip={}, path={}",
                selector, domain, ip, keyInfo.privateKeyPath);

        return keyInfo;
    }

    /**
     * Clean up ALL existing DKIM keys and configuration for a domain on a server.
     * Removes key files, strips DKIM config from main config and all VMTA blocks.
     * This ensures a clean slate before deploying a new key.
     *
     * @param credentials SSH credentials for the server
     * @param domain Domain to clean up DKIM for
     * @param callback Progress callback (may be null)
     * @return true if cleanup succeeded
     */
    public boolean cleanupDkimForDomain(Credentials.SshCredentials credentials, String domain,
                                         DkimProgressCallback callback) {
        notifyProgress(callback, "Cleaning up old DKIM keys and config for " + domain + "...", true);

        // 1. Remove ALL old DKIM key files for this domain
        String removeCmd = "rm -f " + DKIM_KEYS_DIR + "/*." + domain + ".pem 2>/dev/null; echo OK";
        SshConnectionService.CommandResult removeResult = sshService.executeSudoCommand(credentials, removeCmd);
        if (removeResult.isSuccess()) {
            notifyProgress(callback, "  Removed old DKIM key files ✓", true);
        } else {
            notifyProgress(callback, "  Warning: Could not remove old key files", false);
        }

        // 2. Strip all DKIM config from main /etc/pmta/config
        SshConnectionService.CommandResult readResult = sshService.readFile(credentials, PMTA_DEFAULT_CONFIG, true);
        if (readResult.isSuccess() && readResult.stdout != null) {
            String cleanedConfig = stripDkimFromConfig(readResult.stdout);
            sshService.writeFile(credentials, PMTA_DEFAULT_CONFIG, cleanedConfig, true);
            notifyProgress(callback, "  Stripped DKIM config from main config ✓", true);
        }

        // 3. Strip DKIM config (domain-key, dkim-sign, <domain *> blocks) from all VMTA config files
        // We read each VMTA file individually to properly handle multi-line <domain> blocks
        SshConnectionService.CommandResult lsResult = sshService.executeSudoCommand(credentials,
                "ls " + PMTA_CONFIG_DIR + "/vmtas/*.conf 2>/dev/null");
        if (lsResult.isSuccess() && lsResult.stdout != null && !lsResult.stdout.trim().isEmpty()) {
            String[] vmtaFiles = lsResult.stdout.trim().split("\n");
            int cleaned = 0;
            for (String vmtaFile : vmtaFiles) {
                vmtaFile = vmtaFile.trim();
                if (vmtaFile.isEmpty()) continue;
                SshConnectionService.CommandResult vmtaRead = sshService.readFile(credentials, vmtaFile, true);
                if (vmtaRead.isSuccess() && vmtaRead.stdout != null) {
                    String original = vmtaRead.stdout;
                    String cleanedContent = stripDkimFromVmtaContent(original);
                    if (!cleanedContent.equals(original)) {
                        sshService.writeFile(credentials, vmtaFile, cleanedContent, true);
                        cleaned++;
                    }
                }
            }
            notifyProgress(callback, "  Stripped DKIM from " + cleaned + " VMTA config files ✓", true);
        }

        log.info("Cleaned up DKIM for domain {} on server {}", domain, credentials.getHost());
        return true;
    }

    /**
     * Strip DKIM config from a VMTA config file content.
     * Removes: domain-key lines, dkim-sign lines, <domain *> blocks, DKIM comments.
     */
    private String stripDkimFromVmtaContent(String content) {
        String[] rawLines = content.split("\n");
        StringBuilder cleaned = new StringBuilder();
        boolean inDomainBlock = false;

        for (String line : rawLines) {
            String trimmed = line.trim();

            // Skip domain-key, dkim-sign, dk-sign lines
            if (trimmed.startsWith("domain-key ") ||
                trimmed.startsWith("dkim-sign") ||
                trimmed.startsWith("dk-sign") ||
                trimmed.startsWith("# Previous: domain-key") ||
                trimmed.startsWith("# Previous: dkim-sign") ||
                trimmed.startsWith("# Previous: dk-sign") ||
                trimmed.startsWith("# DKIM domain key") ||
                trimmed.startsWith("# DKIM signing")) {
                continue;
            }

            // Skip <domain *> blocks entirely
            if (trimmed.equals("<domain *>")) {
                inDomainBlock = true;
                continue;
            }
            if (inDomainBlock) {
                if (trimmed.equals("</domain>")) {
                    inDomainBlock = false;
                }
                continue;
            }

            cleaned.append(line).append("\n");
        }
        return cleaned.toString();
    }

    /**
     * Strip ALL DKIM-related lines and blocks from a PMTA config string.
     * Removes: domain-key directives, <domain *> blocks, DKIM comments.
     */
    private String stripDkimFromConfig(String content) {
        String[] rawLines = content.split("\n");
        StringBuilder cleaned = new StringBuilder();
        boolean inDkimDomainBlock = false;

        for (String line : rawLines) {
            String trimmed = line.trim();

            // Skip DKIM domain-key directives and comments
            if (trimmed.startsWith("domain-key ") ||
                trimmed.startsWith("# Previous: domain-key") ||
                trimmed.startsWith("# DKIM domain key for") ||
                trimmed.startsWith("# DKIM signing for") ||
                trimmed.startsWith("# DKIM signing enabled")) {
                continue;
            }

            // Skip <domain *> blocks (used for DKIM signing)
            if (trimmed.equals("<domain *>")) {
                inDkimDomainBlock = true;
                continue;
            }
            if (inDkimDomainBlock) {
                if (trimmed.equals("</domain>")) {
                    inDkimDomainBlock = false;
                }
                continue;
            }

            cleaned.append(line).append("\n");
        }
        return cleaned.toString();
    }

    /**
     * Strip dkim-sign and dk-sign directives from inside all VMTA blocks in a config string.
     */
    private String stripDkimFromVmtaBlocks(String content) {
        String[] lines = content.split("\n");
        StringBuilder cleaned = new StringBuilder();
        boolean inVmta = false;

        for (String line : lines) {
            String trimmed = line.trim();

            if (trimmed.startsWith("<virtual-mta")) {
                inVmta = true;
            } else if (trimmed.equals("</virtual-mta>")) {
                inVmta = false;
            }

            // Skip DKIM-related lines inside VMTA blocks
            if (inVmta && (trimmed.startsWith("dkim-sign") ||
                           trimmed.startsWith("dk-sign") ||
                           trimmed.startsWith("domain-key") ||
                           trimmed.startsWith("# Previous: dkim-sign") ||
                           trimmed.startsWith("# Previous: dk-sign") ||
                           trimmed.startsWith("# Previous: domain-key"))) {
                continue;
            }

            cleaned.append(line).append("\n");
        }
        return cleaned.toString();
    }

    // ==================== DKIM Status Checker ====================

    /**
     * Result of a DKIM status check for a single server.
     */
    public static class DkimStatusResult {
        public String serverIp;
        public String serverLabel;
        public boolean keyFileExists;
        public String keyFilePath;
        public boolean mainConfigHasDomainKey;
        public boolean mainConfigHasDkimSign;
        public int vmtasTotal;
        public int vmtasWithDkim;
        public boolean dnsRecordFound;
        public boolean dnsKeyMatchesServer;
        public String serverPublicKey;     // first 40 chars for display
        public String dnsPublicKey;        // first 40 chars for display
        public List<String> issues = new ArrayList<>();

        public boolean isFullyConfigured() {
            return keyFileExists && vmtasWithDkim == vmtasTotal && vmtasTotal > 0
                    && dnsRecordFound && dnsKeyMatchesServer;
        }

        public String getStatusLabel() {
            if (isFullyConfigured()) return "PASS";
            if (keyFileExists && dnsRecordFound && dnsKeyMatchesServer) return "PARTIAL";
            return "FAIL";
        }
    }

    /**
     * Check the DKIM configuration status on a server.
     * Verifies: key file exists, PMTA config correct, VMTAs configured, DNS record matches.
     *
     * @param credentials SSH credentials
     * @param domain Domain to check
     * @param selector DKIM selector
     * @param callback Progress callback
     * @return DkimStatusResult with detailed status
     */
    public DkimStatusResult checkDkimStatus(Credentials.SshCredentials credentials, String domain,
                                             String selector, DkimProgressCallback callback) {
        DkimStatusResult status = new DkimStatusResult();
        status.serverIp = credentials.getHost();

        notifyProgress(callback, "Checking DKIM status...", true);

        // 1. Check if private key file exists
        String keyPath = DKIM_KEYS_DIR + "/" + selector + "." + domain + ".pem";
        status.keyFilePath = keyPath;
        SshConnectionService.CommandResult keyCheck = sshService.executeSudoCommand(
                credentials, "test -f '" + keyPath + "' && echo EXISTS || echo MISSING");
        status.keyFileExists = keyCheck.stdout != null && keyCheck.stdout.trim().contains("EXISTS");
        if (status.keyFileExists) {
            notifyProgress(callback, "  Key file: " + keyPath + " ✓", true);
        } else {
            status.issues.add("Private key file not found at " + keyPath);
            notifyProgress(callback, "  Key file: NOT FOUND ✗", false);
        }

        // 2. Check VMTAs for domain-key + <domain *> dkim-sign yes (correct location)
        List<VmtaInfo> vmtas = parseVmtaConfigurations(credentials, PMTA_DEFAULT_CONFIG);
        status.vmtasTotal = vmtas.size();
        int dkimVmtas = 0;
        for (VmtaInfo vmta : vmtas) {
            if (vmta.hasDkim) dkimVmtas++;
        }
        status.vmtasWithDkim = dkimVmtas;
        // For backward compat with status fields
        status.mainConfigHasDomainKey = dkimVmtas > 0;
        status.mainConfigHasDkimSign = dkimVmtas > 0;

        if (vmtas.isEmpty()) {
            notifyProgress(callback, "  VMTAs: none found", true);
        } else if (dkimVmtas == vmtas.size()) {
            notifyProgress(callback, "  VMTAs: " + dkimVmtas + "/" + vmtas.size() + " have DKIM ✓", true);
        } else {
            status.issues.add(dkimVmtas + "/" + vmtas.size() + " VMTAs have DKIM configured");
            notifyProgress(callback, "  VMTAs: " + dkimVmtas + "/" + vmtas.size() + " have DKIM ✗", false);
        }

        // 4. Check DNS: DKIM record + key match
        String dkimHostname = selector + "._domainkey." + domain;
        String dkimTxt = queryDnsTxt(credentials, dkimHostname);
        if (dkimTxt != null && dkimTxt.contains("v=DKIM1")) {
            status.dnsRecordFound = true;
            String dnsPubKey = extractPValueFromDkim(dkimTxt);
            status.dnsPublicKey = dnsPubKey != null ? dnsPubKey.substring(0, Math.min(40, dnsPubKey.length())) + "..." : null;

            // Extract server's public key and compare
            if (status.keyFileExists) {
                String serverPubKey = extractPublicKeyFromServer(credentials, keyPath);
                status.serverPublicKey = serverPubKey != null ? serverPubKey.substring(0, Math.min(40, serverPubKey.length())) + "..." : null;

                if (serverPubKey != null && dnsPubKey != null && dnsPubKey.equals(serverPubKey)) {
                    status.dnsKeyMatchesServer = true;
                    notifyProgress(callback, "  DNS DKIM: record found, key MATCHES server ✓", true);
                } else {
                    status.dnsKeyMatchesServer = false;
                    status.issues.add("DNS public key does NOT match server key!");
                    notifyProgress(callback, "  DNS DKIM: record found, key MISMATCH ✗", false);
                    notifyProgress(callback, "    Server: " + (status.serverPublicKey != null ? status.serverPublicKey : "N/A"), false);
                    notifyProgress(callback, "    DNS:    " + (status.dnsPublicKey != null ? status.dnsPublicKey : "N/A"), false);
                }
            } else {
                notifyProgress(callback, "  DNS DKIM: record found (can't compare — no key file)", true);
            }
        } else {
            status.dnsRecordFound = false;
            status.issues.add("DKIM DNS record not found at " + dkimHostname);
            notifyProgress(callback, "  DNS DKIM: NOT FOUND at " + dkimHostname + " ✗", false);
        }

        // Summary
        notifyProgress(callback, "", true);
        String statusLabel = status.getStatusLabel();
        if ("PASS".equals(statusLabel)) {
            notifyProgress(callback, "  Status: PASS — DKIM fully configured and DNS aligned ✓", true);
        } else if ("PARTIAL".equals(statusLabel)) {
            notifyProgress(callback, "  Status: PARTIAL — key + DNS OK, but PMTA config incomplete ⚠", false);
        } else {
            notifyProgress(callback, "  Status: FAIL — " + status.issues.size() + " issue(s) found ✗", false);
            for (String issue : status.issues) {
                notifyProgress(callback, "    • " + issue, false);
            }
        }

        return status;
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

            // Step 3: Backup existing config (always, for auto-restore if PMTA fails)
            notifyProgress(callback, "Backing up existing configuration...", true);
            String mainBackupPath = backupPmtaConfig(credentials, config);
            if (mainBackupPath != null) {
                notifyProgress(callback, "  Backup created: " + mainBackupPath + " ✓", true);
            } else {
                notifyProgress(callback, "  Backup skipped (file may not exist) ⚠", false);
            }

            // Step 4: Clean up old DKIM keys and config for this domain
            cleanupDkimForDomain(credentials, sharedKey.domain, callback);

            // Step 5: Deploy the shared private key to this server
            notifyProgress(callback, "Deploying shared DKIM private key...", true);
            SshConnectionService.CommandResult writeResult = sshService.writeFile(
                    credentials, sharedKey.privateKeyPath, sharedKey.privateKeyPem, true);

            if (!writeResult.isSuccess()) {
                result.errors.add("Failed to write private key: " + writeResult.error);
                notifyError(callback, "Failed to deploy private key", new Exception(writeResult.error));
                return result;
            }

            // Convert key from PKCS#8 to PKCS#1 for PMTA compatibility
            convertKeyToPkcs1(credentials, sharedKey.privateKeyPath);

            // Set proper permissions (readable only by root/pmta)
            sshService.setPermissions(credentials, sharedKey.privateKeyPath, "600", true);
            sshService.setOwnership(credentials, sharedKey.privateKeyPath, "pmta:pmta");
            notifyProgress(callback, "  Private key deployed to " + sharedKey.privateKeyPath + " ✓", true);

            // Step 6: Configure DKIM inside each VMTA block
            // PowerMTA requires domain-key + <domain *> with dkim-sign yes INSIDE each <virtual-mta> block.
            // Correct format:
            //   <virtual-mta name>
            //       smtp-source-host ...
            //       domain-key selector,domain,/path/to/key.pem
            //       <domain *>
            //           dkim-sign yes
            //       </domain>
            //   </virtual-mta>
            String configPath = config.pmtaConfigPath != null ? config.pmtaConfigPath : PMTA_DEFAULT_CONFIG;
            List<VmtaInfo> vmtas = parseVmtaConfigurations(credentials, configPath);
            if (!vmtas.isEmpty()) {
                notifyProgress(callback, "Configuring DKIM in " + vmtas.size() + " VMTAs...", true);
                int successCount = 0;
                for (VmtaInfo vmta : vmtas) {
                    boolean ok = configureDkimForVmta(credentials, configPath, vmta, sharedKey, config);
                    if (ok) {
                        successCount++;
                        notifyProgress(callback, "  VMTA " + vmta.name + " — DKIM configured ✓", true);
                    } else {
                        result.warnings.add("Failed to configure DKIM for VMTA: " + vmta.name);
                        notifyProgress(callback, "  VMTA " + vmta.name + " — DKIM failed ✗", false);
                    }
                }
                result.vmtasConfigured = successCount;
                notifyProgress(callback, "  " + successCount + "/" + vmtas.size() + " VMTAs configured ✓", true);
            } else {
                // No VMTAs found — add domain-key at global config level
                notifyProgress(callback, "  No VMTAs found — adding DKIM at global config level...", true);
                boolean globalAdded = addDomainKeyToMainConfig(credentials, sharedKey);
                if (globalAdded) {
                    result.vmtasConfigured = 1; // Count as 1 configured (global)
                    notifyProgress(callback, "  Global domain-key added ✓", true);
                } else {
                    result.vmtasConfigured = 0;
                    result.warnings.add("No VMTAs found and failed to add global domain-key");
                    notifyProgress(callback, "  Failed to add global domain-key ✗", false);
                }
            }

            // Step 8: Validate and Reload PowerMTA
            if (config.restartPmta && result.vmtasConfigured > 0) {
                boolean configValid = validatePmtaConfig(credentials, callback);

                if (!configValid) {
                    // Config validation failed — restore from backup before attempting restart
                    notifyProgress(callback, "  Config invalid! Restoring from backup...", false);
                    if (mainBackupPath != null) {
                        restoreConfigFromBackup(credentials, mainBackupPath, config);
                        notifyProgress(callback, "  Config restored from backup ✓", true);
                        result.errors.add("DKIM config caused parse errors — restored previous config. Check pmtad --debug on server.");
                    } else {
                        result.errors.add("Config validation failed and no backup available");
                    }
                    // Still try to restart with whatever config is there
                    reloadPmta(credentials, callback);
                } else {
                    // Config valid — proceed with reload
                    boolean reloaded = reloadPmta(credentials, callback);
                    if (!reloaded || !isPmtaRunning(credentials)) {
                        // PMTA failed to start — auto-restore from backup
                        if (mainBackupPath != null) {
                            notifyProgress(callback, "  PMTA failed! Restoring config from backup...", false);
                            restoreConfigFromBackup(credentials, mainBackupPath, config);
                            sshService.executeSudoCommand(credentials, "systemctl restart pmta 2>&1");
                            try { Thread.sleep(2000); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
                            if (isPmtaRunning(credentials)) {
                                notifyProgress(callback, "  Config restored, PMTA running with previous config ✓", true);
                                result.warnings.add("DKIM config caused PMTA failure — restored previous config.");
                            } else {
                                result.errors.add("PMTA could not be started even after config restore");
                                notifyProgress(callback, "  CRITICAL: PMTA still not running after restore ✗", false);
                            }
                        } else {
                            result.errors.add("Failed to reload PowerMTA and no backup available for restore");
                        }
                    }
                }
            }

            // Mark success if we configured at least one VMTA and PMTA is running
            result.success = result.vmtasConfigured > 0 && result.errors.isEmpty();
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

        // Check for DKIM domain-key entries (PowerMTA format: domain-key selector, domain, keyfile)
        Pattern dkimPattern = Pattern.compile("domain-key\\s+([\\w.-]+)\\s*,\\s*([\\w.-]+)\\s*,\\s*(.+)");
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

    // ==================== PMTA Command Methods ====================

    /**
     * Detected PMTA installation info.
     */
    public static class PmtaInstallInfo {
        public boolean installed;
        public String binaryPath;       // Full path to pmta binary (e.g., /usr/sbin/pmta)
        public String detectedVersion;  // Raw version string (e.g., "5.0r1")
        public int versionNumber;       // Parsed version: 5, 45, 40, or 3
        public String error;
    }

    /**
     * Check if PowerMTA is installed and detect its binary path and version.
     */
    private boolean checkPmtaInstalled(Credentials.SshCredentials credentials) {
        PmtaInstallInfo info = detectPmtaInstallation(credentials);
        return info.installed;
    }

    /**
     * Detect PowerMTA installation: binary path, version, and availability.
     */
    public PmtaInstallInfo detectPmtaInstallation(Credentials.SshCredentials credentials) {
        PmtaInstallInfo info = new PmtaInstallInfo();

        // Find pmta binary - check common paths
        SshConnectionService.CommandResult findResult = sshService.executeSudoCommand(
                credentials, "which pmta 2>/dev/null || " +
                        "test -x /usr/sbin/pmta && echo /usr/sbin/pmta || " +
                        "test -x /usr/local/sbin/pmta && echo /usr/local/sbin/pmta || " +
                        "test -x /opt/pmta/bin/pmta && echo /opt/pmta/bin/pmta || echo ''");

        String binaryPath = findResult.stdout != null ? findResult.stdout.trim() : "";
        // Take first non-empty line (in case of multi-line output)
        if (binaryPath.contains("\n")) {
            binaryPath = binaryPath.split("\n")[0].trim();
        }

        if (binaryPath.isEmpty()) {
            // Fallback: check if config directory exists (PMTA might be installed but binary not in path)
            if (sshService.directoryExists(credentials, PMTA_CONFIG_DIR)) {
                info.installed = true;
                info.binaryPath = "pmta"; // hope PATH is set at runtime
                info.versionNumber = 5;   // assume latest
                log.warn("PMTA config dir exists but binary not found in common paths; assuming 'pmta' is available");
            } else {
                info.installed = false;
                info.error = "PowerMTA binary not found and /etc/pmta does not exist";
            }
            return info;
        }

        info.installed = true;
        info.binaryPath = binaryPath;

        // Detect version via `pmta version` or `pmta --version`
        SshConnectionService.CommandResult versionResult = sshService.executeSudoCommand(
                credentials, binaryPath + " version 2>/dev/null || " + binaryPath + " --version 2>/dev/null || echo ''");

        String versionOutput = versionResult.stdout != null ? versionResult.stdout.trim() : "";
        info.detectedVersion = versionOutput;
        info.versionNumber = parseVersionNumber(versionOutput);

        log.info("Detected PMTA: binary={}, version='{}', parsed={}", binaryPath, versionOutput, info.versionNumber);
        return info;
    }

    /**
     * Parse a PMTA version string into a version number (5, 45, 40, or 3).
     * Examples: "PowerMTA 5.0r1" -> 5, "PowerMTA (TM) v4.5r5" -> 45, "4.0r9" -> 40, "3.5" -> 3
     */
    private int parseVersionNumber(String versionOutput) {
        if (versionOutput == null || versionOutput.isEmpty()) {
            return 5; // Default to latest if detection fails
        }

        // Look for version pattern: X.Y or vX.Y
        Pattern versionPattern = Pattern.compile("(?:v|version\\s+)?([3-5])\\.([0-9]+)");
        Matcher matcher = versionPattern.matcher(versionOutput.toLowerCase());
        if (matcher.find()) {
            int major = Integer.parseInt(matcher.group(1));
            int minor = Integer.parseInt(matcher.group(2));

            if (major >= 5) return 5;
            if (major == 4 && minor >= 5) return 45;
            if (major == 4) return 40;
            return 3; // 3.x
        }

        return 5; // Default to latest
    }

    /**
     * Pause all PMTA queues to safely apply configuration changes.
     * Uses queue-based iteration which is compatible with all PMTA versions.
     *
     * @return true if pause succeeded
     */
    public boolean pausePmtaQueues(Credentials.SshCredentials credentials, DkimProgressCallback callback) {
        notifyProgress(callback, "Pausing PMTA delivery queues...", true);

        // Use queue-based pause — iterate over all queues from 'pmta show queues'
        // This is the most reliable approach across all PMTA versions
        SshConnectionService.CommandResult result = sshService.executeSudoCommand(credentials,
                "QUEUES=$(pmta show queues 2>/dev/null | awk 'NR>1 && $1!=\"\" {print $1}'); " +
                "if [ -z \"$QUEUES\" ]; then echo 'NO_QUEUES'; " +
                "else for q in $QUEUES; do pmta pause \"$q\" 2>/dev/null; done; echo 'PAUSED'; fi");

        String output = result.stdout != null ? result.stdout.trim() : "";
        if (output.contains("PAUSED")) {
            notifyProgress(callback, "  Queues paused ✓", true);
            return true;
        } else if (output.contains("NO_QUEUES")) {
            notifyProgress(callback, "  No active queues to pause", true);
            return true;
        }

        // Non-critical — continue even if pause fails
        notifyProgress(callback, "  Could not pause queues (continuing anyway) ⚠", false);
        log.warn("Failed to pause PMTA queues: stdout={}, stderr={}", result.stdout, result.stderr);
        return false;
    }

    /**
     * Resume all PMTA queues after configuration changes.
     * Uses queue-based iteration which is compatible with all PMTA versions.
     *
     * @return true if resume succeeded
     */
    public boolean resumePmtaQueues(Credentials.SshCredentials credentials, DkimProgressCallback callback) {
        notifyProgress(callback, "Resuming PMTA delivery queues...", true);

        SshConnectionService.CommandResult result = sshService.executeSudoCommand(credentials,
                "QUEUES=$(pmta show queues 2>/dev/null | awk 'NR>1 && $1!=\"\" {print $1}'); " +
                "if [ -z \"$QUEUES\" ]; then echo 'NO_QUEUES'; " +
                "else for q in $QUEUES; do pmta resume \"$q\" 2>/dev/null; done; echo 'RESUMED'; fi");

        String output = result.stdout != null ? result.stdout.trim() : "";
        if (output.contains("RESUMED")) {
            notifyProgress(callback, "  Queues resumed ✓", true);
            return true;
        } else if (output.contains("NO_QUEUES")) {
            notifyProgress(callback, "  No queues to resume", true);
            return true;
        }

        notifyProgress(callback, "  Could not resume queues ⚠", false);
        log.warn("Failed to resume PMTA queues: stdout={}, stderr={}", result.stdout, result.stderr);
        return false;
    }

    /**
     * Delete/clean all messages from PMTA queues.
     * Use with caution — this permanently removes queued messages.
     *
     * @return true if delete succeeded
     */
    public boolean cleanPmtaQueues(Credentials.SshCredentials credentials, DkimProgressCallback callback) {
        notifyProgress(callback, "Cleaning PMTA delivery queues...", true);

        SshConnectionService.CommandResult result = sshService.executeSudoCommand(credentials,
                "QUEUES=$(pmta show queues 2>/dev/null | awk 'NR>1 && $1!=\"\" {print $1}'); " +
                "if [ -z \"$QUEUES\" ]; then echo 'NO_QUEUES'; " +
                "else for q in $QUEUES; do pmta delete \"$q\" 2>/dev/null; done; echo 'CLEANED'; fi");

        String output = result.stdout != null ? result.stdout.trim() : "";
        if (output.contains("CLEANED")) {
            notifyProgress(callback, "  Queues cleaned ✓", true);
            return true;
        } else if (output.contains("NO_QUEUES")) {
            notifyProgress(callback, "  No queues to clean", true);
            return true;
        }

        notifyProgress(callback, "  Could not clean queues ⚠", false);
        log.warn("Failed to clean PMTA queues: stdout={}, stderr={}", result.stdout, result.stderr);
        return false;
    }

    /**
     * Check if PowerMTA is currently running.
     *
     * @return true if PMTA service is active/running
     */
    public boolean isPmtaRunning(Credentials.SshCredentials credentials) {
        SshConnectionService.CommandResult result = sshService.executeSudoCommand(credentials,
                "if systemctl is-active pmta >/dev/null 2>&1; then echo PMTA_RUNNING; " +
                "elif pidof pmtad >/dev/null 2>&1; then echo PMTA_RUNNING; " +
                "elif service pmta status >/dev/null 2>&1; then echo PMTA_RUNNING; " +
                "else echo PMTA_STOPPED; fi");
        String output = result.stdout != null ? result.stdout.trim() : "";
        return output.contains("PMTA_RUNNING");
    }

    /**
     * Ensure PMTA is running. If not, attempt to start it.
     *
     * @return true if PMTA is running after this call
     */
    private boolean ensurePmtaRunning(Credentials.SshCredentials credentials, DkimProgressCallback callback) {
        if (isPmtaRunning(credentials)) {
            return true;
        }

        notifyProgress(callback, "  PMTA is not running! Attempting to start...", false);
        SshConnectionService.CommandResult result = sshService.executeSudoCommand(credentials,
                "systemctl start pmta 2>&1 || service pmta start 2>&1");

        // Give PMTA a moment to start
        try { Thread.sleep(2000); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }

        if (isPmtaRunning(credentials)) {
            notifyProgress(callback, "  PowerMTA started successfully ✓", true);
            return true;
        }

        // Get detailed error from PMTA logs
        String startError = getCommandOutput(result);
        String pmtaLogs = getPmtaStartupError(credentials);
        notifyProgress(callback, "  CRITICAL: PowerMTA could not be started! ✗", false);
        if (!startError.isEmpty()) {
            notifyProgress(callback, "  Start error: " + startError, false);
        }
        if (!pmtaLogs.isEmpty() && !pmtaLogs.equals("No PMTA logs available")) {
            notifyProgress(callback, "  PMTA logs: " + pmtaLogs, false);
        }
        log.error("Failed to start PMTA. Command output: {} | Logs: {}", startError, pmtaLogs);
        return false;
    }

    /**
     * Validate PMTA configuration by attempting a dry-run of the PMTA daemon.
     * Since there's no universal 'pmta check' command across versions,
     * we try multiple approaches and default to skipping if none work.
     *
     * @return true if config is valid (or validation not available), false if errors found
     */
    public boolean validatePmtaConfig(Credentials.SshCredentials credentials, DkimProgressCallback callback) {
        notifyProgress(callback, "Validating PowerMTA configuration...", true);

        // Strategy: Stop PMTA, run pmtad --debug briefly to catch config parse errors,
        // then check the output for errors. pmtad --debug runs in foreground and exits
        // immediately on config errors, or starts listening (which we kill after timeout).
        SshConnectionService.CommandResult result = sshService.executeSudoCommand(credentials,
                "# Stop PMTA first so pmtad --debug can bind to ports\n" +
                "systemctl stop pmta 2>/dev/null; sleep 1\n" +
                "# Run pmtad --debug with a 5-second timeout, capture ALL output\n" +
                "CONFIG_OUTPUT=$(timeout 5 pmtad --debug 2>&1; true)\n" +
                "# Kill any leftover pmtad from our debug run\n" +
                "pkill -f 'pmtad' 2>/dev/null; sleep 1\n" +
                "echo \"---VALIDATION_OUTPUT---\"\n" +
                "echo \"$CONFIG_OUTPUT\"");

        String output = result.stdout != null ? result.stdout : "";
        String stderr = result.stderr != null ? result.stderr : "";

        // Extract just the validation output after our marker
        String validationOutput = output;
        int markerIdx = output.indexOf("---VALIDATION_OUTPUT---");
        if (markerIdx >= 0) {
            validationOutput = output.substring(markerIdx + "---VALIDATION_OUTPUT---".length()).trim();
        }

        String fullOutput = (validationOutput + " " + stderr).trim();
        log.info("PMTA config validation output: {}", fullOutput.length() > 500 ? fullOutput.substring(0, 500) : fullOutput);

        // Check for startup/parse errors
        boolean hasErrors = fullOutput.contains("Startup error") ||
                            fullOutput.contains("Parse error") ||
                            fullOutput.contains("unknown directive") ||
                            fullOutput.contains("syntax error") ||
                            fullOutput.toLowerCase().contains("fatal error");

        if (hasErrors) {
            notifyProgress(callback, "  Configuration validation FAILED ✗", false);
            // Extract the most relevant error line
            for (String line : fullOutput.split("\n")) {
                String trimLine = line.trim();
                if (trimLine.contains("error") || trimLine.contains("Error") ||
                    trimLine.contains("unknown directive") || trimLine.contains("Parse error")) {
                    notifyProgress(callback, "  " + trimLine, false);
                }
            }
            log.error("PMTA config validation failed: {}", fullOutput);
            return false;
        }

        notifyProgress(callback, "  Configuration valid ✓", true);
        return true;
    }

    /**
     * Reload PMTA configuration using the correct system commands.
     *
     * Strategy (in order):
     * 1. systemctl reload pmta — sends SIGHUP, graceful config reload
     * 2. kill -HUP pmtad — direct SIGHUP to daemon process
     * 3. systemctl restart pmta — full restart (last resort, drops connections)
     *
     * After each attempt, verifies PMTA is still running.
     * If PMTA dies during restart, attempts to start it back up.
     *
     * @return true if PMTA is running with new config
     */
    public boolean reloadPmta(Credentials.SshCredentials credentials, DkimProgressCallback callback) {
        notifyProgress(callback, "Reloading PowerMTA configuration...", true);

        // Attempt 1: systemctl reload (sends SIGHUP — graceful config reload)
        SshConnectionService.CommandResult result = sshService.executeSudoCommand(
                credentials, "systemctl reload pmta 2>&1");

        if (result.exitCode == 0) {
            notifyProgress(callback, "  PowerMTA configuration reloaded ✓", true);
            return true;
        }
        String reloadError = getCommandOutput(result);
        log.info("systemctl reload pmta failed (exit {}): {}", result.exitCode, reloadError);

        // Attempt 2: Send SIGHUP directly to pmtad process
        notifyProgress(callback, "  systemctl reload not available, sending SIGHUP to pmtad...", false);
        result = sshService.executeSudoCommand(credentials,
                "PMTA_PID=$(pidof pmtad 2>/dev/null || cat /var/run/pmta.pid 2>/dev/null || cat /run/pmta/pmta.pid 2>/dev/null); " +
                "if [ -n \"$PMTA_PID\" ]; then kill -HUP $PMTA_PID 2>&1 && echo 'SIGHUP_SENT'; " +
                "else echo 'NO_PID_FOUND'; fi");

        String sighupOutput = result.stdout != null ? result.stdout.trim() : "";
        if (sighupOutput.contains("SIGHUP_SENT")) {
            // Give PMTA a moment to reload config
            try { Thread.sleep(1500); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }

            if (isPmtaRunning(credentials)) {
                notifyProgress(callback, "  PowerMTA configuration reloaded via SIGHUP ✓", true);
                return true;
            }
        }
        log.info("SIGHUP reload result: {}", sighupOutput);

        // Attempt 3: Full restart (last resort — this drops active connections)
        notifyProgress(callback, "  Reload not possible, performing full restart...", false);
        result = sshService.executeSudoCommand(credentials,
                "systemctl restart pmta 2>&1 || service pmta restart 2>&1");

        // Give PMTA a moment to start
        try { Thread.sleep(2000); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }

        if (isPmtaRunning(credentials)) {
            notifyProgress(callback, "  PowerMTA restarted ✓", true);
            return true;
        }

        // PMTA is dead after restart — try to start it
        String restartError = getCommandOutput(result);
        log.error("PMTA restart failed: {}", restartError);
        notifyProgress(callback, "  Restart failed: " + restartError, false);

        // Final recovery: try to start PMTA
        return ensurePmtaRunning(credentials, callback);
    }

    /**
     * Extract combined stdout+stderr output from a command result for error reporting.
     */
    private String getCommandOutput(SshConnectionService.CommandResult result) {
        StringBuilder sb = new StringBuilder();
        if (result.stdout != null && !result.stdout.trim().isEmpty()) {
            sb.append(result.stdout.trim());
        }
        if (result.stderr != null && !result.stderr.trim().isEmpty()) {
            if (sb.length() > 0) sb.append(" | ");
            sb.append(result.stderr.trim());
        }
        if (result.error != null && !result.error.trim().isEmpty()) {
            if (sb.length() > 0) sb.append(" | ");
            sb.append(result.error.trim());
        }
        // Truncate to avoid flooding the UI
        String output = sb.toString();
        return output.length() > 300 ? output.substring(0, 300) + "..." : output;
    }

    /**
     * Convert a PKCS#8 PEM key (BEGIN PRIVATE KEY) to PKCS#1 RSA format (BEGIN RSA PRIVATE KEY).
     * PowerMTA requires traditional RSA PKCS#1 format — PKCS#8 causes startup/parse failures.
     * Uses openssl on the remote server to perform the conversion.
     */
    private void convertKeyToPkcs1(Credentials.SshCredentials credentials, String keyPath) {
        SshConnectionService.CommandResult result = sshService.executeSudoCommand(credentials,
                "if head -1 '" + keyPath + "' | grep -q 'BEGIN PRIVATE KEY'; then " +
                "openssl rsa -in '" + keyPath + "' -out '" + keyPath + ".tmp' 2>/dev/null && " +
                "mv '" + keyPath + ".tmp' '" + keyPath + "' && echo 'CONVERTED'; " +
                "else echo 'ALREADY_PKCS1'; fi");
        String output = result.stdout != null ? result.stdout.trim() : "";
        if (output.contains("CONVERTED")) {
            log.info("Converted key to PKCS#1 RSA format: {}", keyPath);
        } else if (output.contains("ALREADY_PKCS1")) {
            log.debug("Key already in PKCS#1 format: {}", keyPath);
        } else {
            log.warn("Key format conversion may have failed for {}: {}", keyPath, output);
        }
    }

    /**
     * Get PMTA startup error details from system logs.
     * Checks journalctl and PMTA's own log file for recent errors.
     */
    private String getPmtaStartupError(Credentials.SshCredentials credentials) {
        SshConnectionService.CommandResult result = sshService.executeSudoCommand(credentials,
                "journalctl -u pmta --no-pager -n 15 2>/dev/null || " +
                "tail -20 /var/log/pmta/pmta.log 2>/dev/null || " +
                "tail -20 /var/log/pmta.log 2>/dev/null || " +
                "echo 'No PMTA logs available'");
        String output = result.stdout != null ? result.stdout.trim() : "";
        // Truncate for UI display
        return output.length() > 500 ? output.substring(0, 500) + "..." : output;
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
        // Backup the ENTIRE /etc/pmta directory (main config + VMTA files + includes)
        // This ensures a complete rollback if DKIM changes cause PMTA to fail
        if (!sshService.fileExists(credentials, PMTA_CONFIG_DIR + "/config")) {
            return null;
        }

        String timestamp = String.valueOf(Instant.now().getEpochSecond());
        String backupDir = PMTA_CONFIG_DIR + ".dkim-backup." + timestamp;

        SshConnectionService.CommandResult result = sshService.executeSudoCommand(
                credentials, "cp -a '" + PMTA_CONFIG_DIR + "' '" + backupDir + "'");

        return result.isSuccess() ? backupDir : null;
    }

    /**
     * Restore PowerMTA main config from a backup file.
     * Used when DKIM config changes cause PMTA to fail.
     */
    private void restoreConfigFromBackup(Credentials.SshCredentials credentials, String backupPath, DkimConfig config) {
        // backupPath is a full directory backup of /etc/pmta (e.g. /etc/pmta.dkim-backup.1234567890)
        // Restore the entire directory to roll back ALL changes (main config + VMTA files)
        String restoreCmd = "rm -rf '" + PMTA_CONFIG_DIR + "' && cp -a '" + backupPath + "' '" + PMTA_CONFIG_DIR + "'";
        SshConnectionService.CommandResult result = sshService.executeSudoCommand(credentials, restoreCmd);
        if (result.isSuccess()) {
            log.info("Restored entire PMTA config directory from backup: {} -> {}", backupPath, PMTA_CONFIG_DIR);
            // Clean up the backup directory after successful restore
            sshService.executeSudoCommand(credentials, "rm -rf '" + backupPath + "'");
        } else {
            log.error("Failed to restore PMTA config directory from backup: {} — error: {}", backupPath, result.error);
        }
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
                // Check for domain-key directive (PowerMTA format: domain-key selector, domain, keyfile)
                else if (trimmed.startsWith("domain-key")) {
                    Pattern domainKeyPattern = Pattern.compile("domain-key\\s+([\\w.-]+)\\s*,\\s*([\\w.-]+)\\s*,\\s*(.+)");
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
     * Configure DKIM for a specific VMTA.
     * Adds domain-key directive and a nested &lt;domain *&gt; block with dkim-sign yes
     * INSIDE the &lt;virtual-mta&gt; block. This matches the correct PowerMTA format:
     *
     * &lt;virtual-mta name&gt;
     *     smtp-source-host ...
     *     domain-key selector,domain,/path/to/key.pem
     *     &lt;domain *&gt;
     *         dkim-sign yes
     *     &lt;/domain&gt;
     * &lt;/virtual-mta&gt;
     */
    private boolean configureDkimForVmta(Credentials.SshCredentials credentials, String defaultConfigPath,
                                          VmtaInfo vmta, DkimKeyInfo keyInfo, DkimConfig config) {
        String configPath = vmta.configFilePath != null ? vmta.configFilePath : defaultConfigPath;

        SshConnectionService.CommandResult readResult = sshService.readFile(credentials, configPath, true);
        if (!readResult.isSuccess()) {
            log.error("Could not read VMTA config file: {}", configPath);
            return false;
        }

        String[] lines = readResult.stdout.split("\n");
        StringBuilder newConfig = new StringBuilder();
        boolean inTargetVmta = false;
        boolean dkimAdded = false;
        boolean inExistingDomainBlock = false;
        boolean existingDomainBlockKept = false;

        for (String line : lines) {
            String trimmed = line.trim();

            // NAME-BASED matching: detect the target VMTA by its name
            if (!inTargetVmta && trimmed.startsWith("<virtual-mta ")) {
                Pattern namePattern = Pattern.compile("<virtual-mta\\s+([^>]+)>");
                Matcher matcher = namePattern.matcher(trimmed);
                if (matcher.find() && matcher.group(1).trim().equals(vmta.name)) {
                    inTargetVmta = true;
                }
            }

            if (inTargetVmta) {
                // Remove old standalone dkim-sign/dk-sign/domain-key lines (outside <domain> blocks)
                if (!inExistingDomainBlock && (trimmed.startsWith("dkim-sign") ||
                                                trimmed.startsWith("dk-sign") ||
                                                trimmed.startsWith("domain-key") ||
                                                trimmed.startsWith("# Previous: dkim-sign") ||
                                                trimmed.startsWith("# Previous: dk-sign") ||
                                                trimmed.startsWith("# Previous: domain-key") ||
                                                trimmed.startsWith("# DKIM domain key") ||
                                                trimmed.startsWith("# DKIM signing"))) {
                    continue;
                }

                // Track existing <domain *> blocks — remove old ones so we can add a clean one
                if (trimmed.equals("<domain *>")) {
                    inExistingDomainBlock = true;
                    continue;
                }
                if (inExistingDomainBlock) {
                    if (trimmed.equals("</domain>")) {
                        inExistingDomainBlock = false;
                    }
                    continue;
                }

                // Before closing the VMTA block, insert the DKIM config
                if (trimmed.equals("</virtual-mta>") && !dkimAdded) {
                    String domainKeyLine = "    domain-key " + keyInfo.selector + "," +
                            keyInfo.domain + "," + keyInfo.privateKeyPath;
                    newConfig.append(domainKeyLine).append("\n");
                    newConfig.append("     <domain *>\n");
                    newConfig.append("\t    dkim-sign yes\n");
                    // Optional dkim-identity to override signing identity
                    if (config.dkimIdentity != null && !config.dkimIdentity.isEmpty()) {
                        String identity = config.dkimIdentity.startsWith("@") ?
                                config.dkimIdentity : "@" + config.dkimIdentity;
                        newConfig.append("\t    dkim-identity ").append(identity).append("\n");
                    }
                    newConfig.append("      </domain>\n");
                    dkimAdded = true;
                }
            }

            newConfig.append(line).append("\n");
        }

        if (!dkimAdded) {
            log.warn("Could not find VMTA '{}' in config file: {}", vmta.name, configPath);
            return false;
        }

        SshConnectionService.CommandResult writeResult = sshService.writeFile(
                credentials, configPath, newConfig.toString(), true);

        if (writeResult.isSuccess()) {
            log.info("Updated VMTA config: {} with DKIM for VMTA '{}', selector '{}'",
                    configPath, vmta.name, keyInfo.selector);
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
        String domainKeyLine = "domain-key " + keyInfo.selector + ", " + keyInfo.domain + ", " + keyInfo.privateKeyPath;

        // First: strip ALL previous DKIM-related lines and blocks from the main config
        String[] rawLines = content.split("\n");
        StringBuilder cleaned = new StringBuilder();
        boolean inOurDomainBlock = false;
        for (String line : rawLines) {
            String trimmed = line.trim();

            // Skip DKIM domain-key directives and comments we added
            if (trimmed.startsWith("domain-key ") ||
                trimmed.startsWith("# Previous: domain-key") ||
                trimmed.startsWith("# DKIM domain key for") ||
                trimmed.startsWith("# DKIM signing for") ||
                trimmed.startsWith("# DKIM signing enabled")) {
                continue;
            }

            // Skip <domain *> block that WE added for DKIM signing
            // Also strip old <domain specific-domain> blocks from previous runs
            if (trimmed.equals("<domain *>") || trimmed.equals("<domain " + keyInfo.domain + ">")) {
                inOurDomainBlock = true;
                continue;
            }
            if (inOurDomainBlock) {
                if (trimmed.equals("</domain>")) {
                    inOurDomainBlock = false;
                }
                continue;
            }

            cleaned.append(line).append("\n");
        }
        content = cleaned.toString();

        // Build the DKIM config block: domain-key + <domain *> with dkim-sign yes
        // NOTE: <domain *> means "for ALL recipient domains, enable DKIM signing"
        // The domain-key directive selects the correct key based on SENDER domain
        String dkimBlock = "\n# DKIM domain key for " + keyInfo.domain + "\n" +
                domainKeyLine + "\n\n" +
                "# DKIM signing for all outgoing mail\n" +
                "<domain *>\n" +
                "    dkim-sign yes\n" +
                "    dkim-canonicalize relaxed/relaxed\n" +
                "</domain>\n\n";

        // Find the right place to insert (before first <virtual-mta> or <source> block)
        StringBuilder newConfig = new StringBuilder();
        String[] lines = content.split("\n");
        boolean dkimAdded = false;

        for (String line : lines) {
            if (!dkimAdded && (line.trim().startsWith("<virtual-mta") ||
                                    line.trim().startsWith("<source"))) {
                newConfig.append(dkimBlock);
                dkimAdded = true;
            }
            newConfig.append(line).append("\n");
        }

        // If no virtual-mta block found, add at the end
        if (!dkimAdded) {
            newConfig.append(dkimBlock);
        }

        // Write updated config
        SshConnectionService.CommandResult writeResult = sshService.writeFile(
                credentials, PMTA_DEFAULT_CONFIG, newConfig.toString(), true);

        if (writeResult.isSuccess()) {
            log.info("Added domain-key + <domain> block to main config: {}", domainKeyLine);
        } else {
            log.error("Failed to write main PMTA config");
        }

        return writeResult.isSuccess();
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

    // ==================== DNS Verification ====================

    /**
     * Result of DNS verification for DKIM/SPF/DMARC.
     */
    public static class DnsVerificationResult {
        public boolean dkimRecordFound;
        public boolean dkimKeyMatches;
        public String dkimRecordValue;
        public boolean spfRecordFound;
        public String spfRecordValue;
        public boolean dmarcRecordFound;
        public String dmarcRecordValue;
        public List<String> issues = new ArrayList<>();
        public List<String> warnings = new ArrayList<>();

        public boolean isFullyConfigured() {
            // DMARC passes if DKIM passes with alignment — SPF on the same domain is optional
            // (SPF can be on a different domain, e.g., Return-Path domain)
            return dkimRecordFound && dkimKeyMatches && dmarcRecordFound;
        }
    }

    /**
     * Verify DKIM, SPF, and DMARC DNS records for the configured domain.
     * Uses dig on the server to perform DNS lookups.
     *
     * @param credentials SSH credentials for the server
     * @param keyInfo DKIM key info to verify against
     * @param callback Optional progress callback
     * @return DnsVerificationResult with check results
     */
    public DnsVerificationResult verifyDnsRecords(Credentials.SshCredentials credentials,
                                                   DkimKeyInfo keyInfo, DkimProgressCallback callback) {
        DnsVerificationResult result = new DnsVerificationResult();
        String domain = keyInfo.domain;
        String selector = keyInfo.selector;

        notifyProgress(callback, "", true);
        notifyProgress(callback, "=== DNS Record Verification ===", true);

        // 1. Check DKIM TXT record: selector._domainkey.domain
        String dkimHostname = selector + "._domainkey." + domain;
        notifyProgress(callback, "Checking DKIM record: " + dkimHostname + " ...", true);
        String dkimTxt = queryDnsTxt(credentials, dkimHostname);

        // Also extract the actual public key from the server's private key for comparison
        String serverPubKey = extractPublicKeyFromServer(credentials, keyInfo.privateKeyPath);

        if (dkimTxt != null && !dkimTxt.isEmpty()) {
            result.dkimRecordFound = true;
            result.dkimRecordValue = dkimTxt;
            notifyProgress(callback, "  DKIM TXT record found ✓", true);

            // Extract the p= value from DNS for comparison
            String dnsPubKey = extractPValueFromDkim(dkimTxt);

            // Compare: prefer server-derived public key (ground truth) over in-memory key
            String expectedKey = serverPubKey != null ? serverPubKey : keyInfo.publicKeyBase64;
            if (expectedKey != null && dnsPubKey != null && dnsPubKey.equals(expectedKey)) {
                result.dkimKeyMatches = true;
                notifyProgress(callback, "  DKIM public key matches server key ✓", true);
            } else if (keyInfo.publicKeyBase64 != null && dkimTxt.contains(keyInfo.publicKeyBase64)) {
                result.dkimKeyMatches = true;
                notifyProgress(callback, "  DKIM public key matches deployed key ✓", true);
            } else {
                result.dkimKeyMatches = false;
                result.issues.add("DKIM public key in DNS does NOT match the key on server! "
                        + "Update the DNS TXT record for " + dkimHostname);
                notifyProgress(callback, "  ✗ DKIM public key MISMATCH — DNS key differs from server key!", false);
                if (serverPubKey != null) {
                    notifyProgress(callback, "    Server key (first 40 chars): " + serverPubKey.substring(0, Math.min(40, serverPubKey.length())) + "...", false);
                }
                if (dnsPubKey != null) {
                    notifyProgress(callback, "    DNS key (first 40 chars):    " + dnsPubKey.substring(0, Math.min(40, dnsPubKey.length())) + "...", false);
                }
                notifyProgress(callback, "    Update the DNS TXT record with the correct public key", false);
            }
        } else {
            result.dkimRecordFound = false;
            result.dkimKeyMatches = false;
            result.issues.add("DKIM TXT record NOT found at " + dkimHostname
                    + " — add: v=DKIM1; k=rsa; p=<public-key>");
            notifyProgress(callback, "  ✗ DKIM TXT record NOT FOUND at " + dkimHostname, false);
            notifyProgress(callback, "    Add TXT record: " + dkimHostname, false);
            notifyProgress(callback, "    Value: " + keyInfo.dnsTxtValue, false);
        }

        // 2. Check SPF record: domain TXT (informational — DKIM alone satisfies DMARC)
        // SPF may be on a different domain (e.g., Return-Path domain), which is valid
        notifyProgress(callback, "Checking SPF record: " + domain + " ...", true);
        String spfTxt = queryDnsTxt(credentials, domain);
        if (spfTxt != null && spfTxt.contains("v=spf1")) {
            result.spfRecordFound = true;
            result.spfRecordValue = spfTxt;
            notifyProgress(callback, "  SPF record found ✓", true);

            // Check if the server IP is included
            String serverIp = credentials.getHost();
            if (spfTxt.contains(serverIp) || spfTxt.contains("include:") || spfTxt.contains("+all")) {
                notifyProgress(callback, "  SPF appears to authorize this server ✓", true);
            } else {
                result.warnings.add("SPF record on " + domain + " may not include server IP " + serverIp
                        + ". This is OK if SPF is on a different domain (Return-Path).");
                notifyProgress(callback, "  ⚠ SPF record may not include server IP " + serverIp, false);
            }
        } else {
            result.spfRecordFound = false;
            result.warnings.add("No SPF record on " + domain
                    + ". This is OK if SPF is configured on a different domain (Return-Path). "
                    + "DKIM alone can satisfy DMARC.");
            notifyProgress(callback, "  ⚠ No SPF record on " + domain + " (OK if SPF is on Return-Path domain)", false);
            notifyProgress(callback, "    DKIM alone is sufficient for DMARC alignment", true);
        }

        // 3. Check DMARC record: _dmarc.domain TXT
        String dmarcHostname = "_dmarc." + domain;
        notifyProgress(callback, "Checking DMARC record: " + dmarcHostname + " ...", true);
        String dmarcTxt = queryDnsTxt(credentials, dmarcHostname);
        if (dmarcTxt != null && dmarcTxt.contains("v=DMARC1")) {
            result.dmarcRecordFound = true;
            result.dmarcRecordValue = dmarcTxt;
            notifyProgress(callback, "  DMARC record found ✓", true);

            // Warn if policy is reject and DKIM/SPF are not set up
            if (dmarcTxt.contains("p=reject") && !result.dkimRecordFound) {
                result.issues.add("DMARC policy is 'reject' but DKIM record is missing! "
                        + "All emails will be rejected. Set up DKIM DNS record first, or change to p=none.");
                notifyProgress(callback, "  ⚠ WARNING: DMARC policy=reject but DKIM is not configured in DNS!", false);
            }
        } else {
            result.dmarcRecordFound = false;
            result.issues.add("DMARC record NOT found at " + dmarcHostname
                    + " — add TXT: v=DMARC1; p=none; rua=mailto:dmarc@" + domain);
            notifyProgress(callback, "  ✗ DMARC record NOT FOUND at " + dmarcHostname, false);
            notifyProgress(callback, "    Add TXT record on " + dmarcHostname + ": v=DMARC1; p=none; rua=mailto:dmarc@" + domain, false);
        }

        // Summary
        notifyProgress(callback, "", true);
        if (result.isFullyConfigured()) {
            notifyProgress(callback, "✓ DKIM + DMARC are properly configured — DMARC will pass via DKIM alignment!", true);
            if (!result.spfRecordFound) {
                notifyProgress(callback, "  (SPF is not on this domain — that's OK, DKIM handles DMARC)", true);
            }
        } else {
            notifyProgress(callback, "✗ DNS ISSUES FOUND — DMARC will fail until these are fixed:", false);
            for (String issue : result.issues) {
                notifyProgress(callback, "  • " + issue, false);
            }
        }
        // Always show warnings (informational)
        for (String warning : result.warnings) {
            notifyProgress(callback, "  ⚠ " + warning, false);
        }

        return result;
    }

    /**
     * Query a DNS TXT record using dig on the remote server.
     * Returns the concatenated TXT record values, or null if not found.
     */
    /**
     * Query a DNS TXT record using Java's built-in DNS resolver (JNDI).
     * No SSH needed — performs the lookup directly from the application.
     * Tries Google DNS (8.8.8.8) first, then Cloudflare (1.1.1.1), then system default.
     */
    private String queryDnsTxt(Credentials.SshCredentials credentials, String hostname) {
        String[] dnsServers = {"8.8.8.8", "1.1.1.1", null}; // null = system default

        for (String dnsServer : dnsServers) {
            try {
                java.util.Hashtable<String, String> env = new java.util.Hashtable<>();
                env.put("java.naming.factory.initial", "com.sun.jndi.dns.DnsContextFactory");
                if (dnsServer != null) {
                    env.put("java.naming.provider.url", "dns://" + dnsServer);
                }
                env.put("com.sun.jndi.dns.timeout.initial", "5000");
                env.put("com.sun.jndi.dns.timeout.retries", "2");

                javax.naming.directory.DirContext ctx = new javax.naming.directory.InitialDirContext(env);
                javax.naming.directory.Attributes attrs = ctx.getAttributes(hostname, new String[]{"TXT"});
                javax.naming.directory.Attribute txtAttr = attrs.get("TXT");
                ctx.close();

                if (txtAttr != null && txtAttr.size() > 0) {
                    StringBuilder sb = new StringBuilder();
                    for (int i = 0; i < txtAttr.size(); i++) {
                        String val = txtAttr.get(i).toString();
                        // Remove surrounding quotes if present
                        val = val.replace("\"", "");
                        sb.append(val);
                    }
                    String result = sb.toString().trim();
                    if (!result.isEmpty()) {
                        log.debug("DNS TXT lookup for {} succeeded via {}: {}", hostname,
                                dnsServer != null ? dnsServer : "system DNS",
                                result.substring(0, Math.min(80, result.length())) + "...");
                        return result;
                    }
                }
            } catch (javax.naming.NameNotFoundException e) {
                log.debug("DNS TXT record not found for {} via {}", hostname,
                        dnsServer != null ? dnsServer : "system DNS");
            } catch (Exception e) {
                log.debug("DNS TXT lookup failed for {} via {}: {}", hostname,
                        dnsServer != null ? dnsServer : "system DNS", e.getMessage());
            }
        }

        log.warn("DNS TXT record not found for {} across all resolvers", hostname);
        return null;
    }

    /**
     * Extract the public key (base64, SubjectPublicKeyInfo DER) from the server's private key file.
     * Runs: openssl rsa -in keyfile -pubout -outform DER | base64 -w0
     * This gives us the ground truth of what key PMTA is actually using for signing.
     */
    private String extractPublicKeyFromServer(Credentials.SshCredentials credentials, String privateKeyPath) {
        try {
            SshConnectionService.CommandResult result = sshService.executeSudoCommand(credentials,
                    "openssl rsa -in '" + privateKeyPath + "' -pubout -outform DER 2>/dev/null | base64 -w0");
            if (result.isSuccess() && result.stdout != null && !result.stdout.trim().isEmpty()) {
                String pubKey = result.stdout.trim();
                if (pubKey.length() > 100) { // sanity check — a real key is 200+ chars
                    return pubKey;
                }
            }
        } catch (Exception e) {
            log.warn("Could not extract public key from server: {}", e.getMessage());
        }
        return null;
    }

    /**
     * Extract the p= value (public key base64) from a DKIM TXT record string.
     * Input: "v=DKIM1; k=rsa; p=MIIBIjAN..."  →  Output: "MIIBIjAN..."
     */
    private String extractPValueFromDkim(String dkimTxt) {
        if (dkimTxt == null) return null;
        int pIdx = dkimTxt.indexOf("p=");
        if (pIdx < 0) return null;
        String afterP = dkimTxt.substring(pIdx + 2).trim();
        // The p= value ends at the next semicolon or end of string
        int semiIdx = afterP.indexOf(';');
        if (semiIdx >= 0) {
            afterP = afterP.substring(0, semiIdx);
        }
        // Remove any whitespace that DNS providers may insert
        return afterP.replaceAll("\\s+", "");
    }

    /**
     * Ensure a DMARC record exists for the domain. If missing, create one via DNS provider.
     *
     * @param dnsProvider DNS provider for record management
     * @param domain Domain to check/create DMARC for
     * @param callback Progress callback
     * @return true if DMARC record exists (or was created)
     */
    public boolean ensureDmarcRecord(DnsProvider dnsProvider, String domain, DkimProgressCallback callback) {
        notifyProgress(callback, "Ensuring DMARC record exists for " + domain + "...", true);

        try {
            // Check if DMARC record already exists via DNS provider
            String dmarcHostname = "_dmarc";
            String dmarcValue = "v=DMARC1; p=none; rua=mailto:dmarc@" + domain;

            // Try to create/update the DMARC record
            // setTxtRecord will handle existing records (delete old + create new)
            boolean created = dnsProvider.setTxtRecord(dmarcHostname, dmarcValue, 3600);
            if (created) {
                notifyProgress(callback, "  DMARC record set: _dmarc." + domain + " ✓", true);
                return true;
            } else {
                notifyProgress(callback, "  Could not set DMARC record ⚠", false);
                return false;
            }
        } catch (DnsProvider.DnsException e) {
            notifyProgress(callback, "  DMARC record error: " + e.getMessage() + " ⚠", false);
            log.warn("Failed to ensure DMARC record for {}: {}", domain, e.getMessage());
            return false;
        }
    }

    /**
     * Wait for DNS propagation by polling until the DKIM record matches the expected key.
     * Polls every 5 seconds, up to maxWaitSeconds.
     *
     * @param credentials SSH credentials (for querying DNS from server)
     * @param keyInfo DKIM key info with expected public key
     * @param maxWaitSeconds Maximum wait time in seconds
     * @param callback Progress callback
     * @return true if DNS record matches before timeout
     */
    public boolean waitForDnsPropagation(Credentials.SshCredentials credentials, DkimKeyInfo keyInfo,
                                          int maxWaitSeconds, DkimProgressCallback callback) {
        String dkimHostname = keyInfo.selector + "._domainkey." + keyInfo.domain;
        notifyProgress(callback, "Waiting for DNS propagation at " + dkimHostname + "...", true);

        int pollIntervalMs = 5000;
        int elapsed = 0;

        while (elapsed < maxWaitSeconds * 1000) {
            String dkimTxt = queryDnsTxt(credentials, dkimHostname);
            if (dkimTxt != null && !dkimTxt.isEmpty()) {
                String dnsPubKey = extractPValueFromDkim(dkimTxt);
                if (dnsPubKey != null && dnsPubKey.equals(keyInfo.publicKeyBase64)) {
                    notifyProgress(callback, "  DNS propagated — DKIM key matches ✓ (" + (elapsed / 1000) + "s)", true);
                    return true;
                } else if (dnsPubKey != null) {
                    notifyProgress(callback, "  DNS record found but key doesn't match yet (old record)... " + (elapsed / 1000) + "s", true);
                }
            } else {
                notifyProgress(callback, "  DNS record not found yet... " + (elapsed / 1000) + "s", true);
            }

            try {
                Thread.sleep(pollIntervalMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
            elapsed += pollIntervalMs;
        }

        notifyProgress(callback, "  DNS propagation timeout (" + maxWaitSeconds + "s) — record may take longer to propagate ⚠", false);
        return false;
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
