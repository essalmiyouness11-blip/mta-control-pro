package com.agency.mtacontrol.service.pmta;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.*;

/**
 * Complete PowerMTA configuration model.
 *
 * Represents the full /etc/pmta/config structure including:
 * - Global settings (postmaster, ports, logging, accounting)
 * - VMTA definitions (IP bindings, SMTP source, DKIM)
 * - Pool definitions (routing patterns, VMTA assignments)
 * - Domain-level settings (retry, backoff, bounce handling)
 * - Accounting/logging configuration
 *
 * This model can be:
 * - Generated from scratch using PmtaConfigGenerator
 * - Parsed from existing configs on a remote server
 * - Serialized to valid PMTA config syntax
 * - Compared (diffed) against another model
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class PmtaConfigModel {

    // ==================== PMTA Version ====================

    /**
     * PowerMTA version family with directive compatibility flags.
     *
     * Key differences across versions:
     * - PMTA 3.x: dk-sign (DomainKeys, pre-DKIM), no pools, no TLS granular control
     * - PMTA 4.0-4.4: dkim-sign introduced, basic pool support, no record-fields in accounting
     * - PMTA 4.5+: domain-key directive, bounce-category-override, record-fields in accounting
     * - PMTA 5.x: domain-key-ehlo, pool-limit, smtp-server-tls-allow-tlsv1.x, pmtad --check,
     *             backoff-to-normal-after, generate-bounce-on-no-dsn
     */
    public enum PmtaVersion {
        V3(3, false, false, false, false, false, false, false),
        V4_0(40, true, true, false, false, false, false, false),
        V4_5(45, true, true, true, true, false, false, false),
        V5(5, true, true, true, true, true, true, true),
        UNKNOWN(0, true, true, true, true, true, true, true); // Default to most compatible

        private final int code;
        public final boolean supportsDkim;             // dkim-sign directive
        public final boolean supportsPools;            // <virtual-mta-pool>
        public final boolean supportsDomainKey;        // domain-key directive (global DKIM key registration)
        public final boolean supportsBounceOverride;   // bounce-category-override
        public final boolean supportsPoolLimit;        // pool-limit directive (for warmup)
        public final boolean supportsTlsGranular;      // smtp-server-tls-allow-tlsv1.x per-version control
        public final boolean supportsConfigCheck;      // pmtad --check syntax validation

        PmtaVersion(int code, boolean dkim, boolean pools, boolean domainKey,
                    boolean bounceOverride, boolean poolLimit, boolean tlsGranular, boolean configCheck) {
            this.code = code;
            this.supportsDkim = dkim;
            this.supportsPools = pools;
            this.supportsDomainKey = domainKey;
            this.supportsBounceOverride = bounceOverride;
            this.supportsPoolLimit = poolLimit;
            this.supportsTlsGranular = tlsGranular;
            this.supportsConfigCheck = configCheck;
        }

        public int getCode() { return code; }

        public boolean isLegacy() { return code <= 3; }

        /**
         * Parse a version string like "PowerMTA 5.0r12", "pmta-4.5.1", "5.0", "4.0.22" etc.
         */
        public static PmtaVersion fromVersionString(String versionStr) {
            if (versionStr == null || versionStr.isEmpty()) return UNKNOWN;

            // Extract major.minor from various formats
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d+)\\.(\\d+)")
                    .matcher(versionStr);
            if (!m.find()) return UNKNOWN;

            int major = Integer.parseInt(m.group(1));
            int minor = Integer.parseInt(m.group(2));

            if (major >= 5) return V5;
            if (major == 4 && minor >= 5) return V4_5;
            if (major == 4) return V4_0;
            if (major == 3) return V3;
            return UNKNOWN;
        }

        /**
         * Convert from legacy DkimService int code (5, 45, 40, 3).
         */
        public static PmtaVersion fromLegacyCode(int code) {
            return switch (code) {
                case 3 -> V3;
                case 40 -> V4_0;
                case 45 -> V4_5;
                case 5 -> V5;
                default -> UNKNOWN;
            };
        }

        @Override
        public String toString() {
            return switch (this) {
                case V3 -> "PowerMTA 3.x";
                case V4_0 -> "PowerMTA 4.0-4.4";
                case V4_5 -> "PowerMTA 4.5+";
                case V5 -> "PowerMTA 5.x";
                case UNKNOWN -> "PowerMTA (unknown version)";
            };
        }
    }

    // ==================== Global Settings ====================

    private PmtaVersion pmtaVersion = PmtaVersion.UNKNOWN;
    private String pmtaVersionRaw;                  // Raw version string from server (e.g., "5.0r12")

    private String postmaster = "postmaster@localhost";
    private int smtpListenerPort = 25;
    private String smtpListenerAddress = "0.0.0.0";
    private int httpMgmtPort = 8080;
    private String httpMgmtAddress = "127.0.0.1";
    private boolean httpMgmtAllow = true;

    // TLS settings
    private boolean tlsEnabled = true;
    private String tlsCertificate;
    private String tlsPrivateKey;

    // Logging
    private String logFile = "/var/log/pmta/pmta.log";
    private String logLevel = "info";           // debug, info, warn, error

    // Accounting
    private AccountingConfig accounting = new AccountingConfig();

    // Bounce processing
    private BounceConfig bounceProcessing = new BounceConfig();

    // Connection limits
    private int maxSmtpOut = 0;                 // 0 = unlimited
    private int maxSmtpIn = 20;
    private String runAs = "pmta";

    // VMTAs, pools, domains
    private List<VmtaConfig> vmtas = new ArrayList<>();
    private List<PoolConfig> pools = new ArrayList<>();
    private List<DomainConfig> domains = new ArrayList<>();

    // DKIM domain keys (global level)
    private List<DkimDomainKey> dkimDomainKeys = new ArrayList<>();

    // Extra raw directives (for anything not modeled explicitly)
    private List<String> extraDirectives = new ArrayList<>();

    // ==================== VMTA Configuration ====================

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class VmtaConfig {
        private String name;                    // VMTA name (e.g., "vmta-1.2.3.4")
        private String smtpSourceHost;          // Private IP to bind to
        private String publicIp;                // Corresponding public/elastic IP
        private int maxSmtpOut = 0;             // 0 = inherit global
        private int maxMsgRate = 0;             // Messages per minute, 0 = unlimited
        private int maxConnections = 0;         // Max simultaneous connections
        private int maxMsgPerConnection = 0;    // Messages per SMTP connection

        // VMTA-specific DKIM signing
        private String dkimSign;                // e.g., "yes"
        private String dkimSelector;
        private String dkimDomain;
        private String dkimKeyPath;

        // Retry settings (per-VMTA override)
        private String retryAfter;              // e.g., "10m, 30m, 1h, 4h, 8h"
        private String maxRetryTime;            // e.g., "4d 12h"
        private String backoffToNormal;         // e.g., "12h"

        // SMTP settings
        private String heloName;                // EHLO hostname
        private boolean smtpTlsEnabled = true;

        // Extra lines inside <virtual-mta> block
        private List<String> extraDirectives = new ArrayList<>();

        // Domain-level overrides inside VMTA
        private List<DomainConfig> domainOverrides = new ArrayList<>();

        public String getName() { return name; }
        public void setName(String name) { this.name = name; }
        public String getSmtpSourceHost() { return smtpSourceHost; }
        public void setSmtpSourceHost(String smtpSourceHost) { this.smtpSourceHost = smtpSourceHost; }
        public String getPublicIp() { return publicIp; }
        public void setPublicIp(String publicIp) { this.publicIp = publicIp; }
        public int getMaxSmtpOut() { return maxSmtpOut; }
        public void setMaxSmtpOut(int maxSmtpOut) { this.maxSmtpOut = maxSmtpOut; }
        public int getMaxMsgRate() { return maxMsgRate; }
        public void setMaxMsgRate(int maxMsgRate) { this.maxMsgRate = maxMsgRate; }
        public int getMaxConnections() { return maxConnections; }
        public void setMaxConnections(int maxConnections) { this.maxConnections = maxConnections; }
        public int getMaxMsgPerConnection() { return maxMsgPerConnection; }
        public void setMaxMsgPerConnection(int maxMsgPerConnection) { this.maxMsgPerConnection = maxMsgPerConnection; }
        public String getDkimSign() { return dkimSign; }
        public void setDkimSign(String dkimSign) { this.dkimSign = dkimSign; }
        public String getDkimSelector() { return dkimSelector; }
        public void setDkimSelector(String dkimSelector) { this.dkimSelector = dkimSelector; }
        public String getDkimDomain() { return dkimDomain; }
        public void setDkimDomain(String dkimDomain) { this.dkimDomain = dkimDomain; }
        public String getDkimKeyPath() { return dkimKeyPath; }
        public void setDkimKeyPath(String dkimKeyPath) { this.dkimKeyPath = dkimKeyPath; }
        public String getRetryAfter() { return retryAfter; }
        public void setRetryAfter(String retryAfter) { this.retryAfter = retryAfter; }
        public String getMaxRetryTime() { return maxRetryTime; }
        public void setMaxRetryTime(String maxRetryTime) { this.maxRetryTime = maxRetryTime; }
        public String getBackoffToNormal() { return backoffToNormal; }
        public void setBackoffToNormal(String backoffToNormal) { this.backoffToNormal = backoffToNormal; }
        public String getHeloName() { return heloName; }
        public void setHeloName(String heloName) { this.heloName = heloName; }
        public boolean isSmtpTlsEnabled() { return smtpTlsEnabled; }
        public void setSmtpTlsEnabled(boolean smtpTlsEnabled) { this.smtpTlsEnabled = smtpTlsEnabled; }
        public List<String> getExtraDirectives() { return extraDirectives; }
        public void setExtraDirectives(List<String> extraDirectives) { this.extraDirectives = extraDirectives; }
        public List<DomainConfig> getDomainOverrides() { return domainOverrides; }
        public void setDomainOverrides(List<DomainConfig> domainOverrides) { this.domainOverrides = domainOverrides; }
    }

    // ==================== Pool Configuration ====================

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class PoolConfig {
        private String name;                    // Pool name (e.g., "pool-warmup", "pool-main")
        private List<String> vmtaNames = new ArrayList<>();  // VMTAs in this pool
        private int maxMsgRate = 0;             // Pool-level rate limit
        private int poolLimit = 0;              // Max messages in pool queue (for warmup)

        // Pattern matching: which emails route to this pool
        private List<PatternConfig> patterns = new ArrayList<>();

        // Extra lines inside <virtual-mta-pool> block
        private List<String> extraDirectives = new ArrayList<>();

        // Domain-level overrides inside pool
        private List<DomainConfig> domainOverrides = new ArrayList<>();

        public String getName() { return name; }
        public void setName(String name) { this.name = name; }
        public List<String> getVmtaNames() { return vmtaNames; }
        public void setVmtaNames(List<String> vmtaNames) { this.vmtaNames = vmtaNames; }
        public int getMaxMsgRate() { return maxMsgRate; }
        public void setMaxMsgRate(int maxMsgRate) { this.maxMsgRate = maxMsgRate; }
        public int getPoolLimit() { return poolLimit; }
        public void setPoolLimit(int poolLimit) { this.poolLimit = poolLimit; }
        public List<PatternConfig> getPatterns() { return patterns; }
        public void setPatterns(List<PatternConfig> patterns) { this.patterns = patterns; }
        public List<String> getExtraDirectives() { return extraDirectives; }
        public void setExtraDirectives(List<String> extraDirectives) { this.extraDirectives = extraDirectives; }
        public List<DomainConfig> getDomainOverrides() { return domainOverrides; }
        public void setDomainOverrides(List<DomainConfig> domainOverrides) { this.domainOverrides = domainOverrides; }
    }

    // ==================== Pattern Configuration ====================

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class PatternConfig {
        private String type = "from";           // "from", "to", "header"
        private String pattern;                 // e.g., "/.*@example\\.com/"
        private String vmtaPool;                // Target pool name

        public PatternConfig() {}

        public PatternConfig(String type, String pattern, String vmtaPool) {
            this.type = type;
            this.pattern = pattern;
            this.vmtaPool = vmtaPool;
        }

        public String getType() { return type; }
        public void setType(String type) { this.type = type; }
        public String getPattern() { return pattern; }
        public void setPattern(String pattern) { this.pattern = pattern; }
        public String getVmtaPool() { return vmtaPool; }
        public void setVmtaPool(String vmtaPool) { this.vmtaPool = vmtaPool; }
    }

    // ==================== Domain Configuration ====================

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class DomainConfig {
        private String name;                    // Domain pattern (e.g., "gmail.com", "*")

        // Retry schedule
        private String retryAfter;              // e.g., "10m, 30m, 1h, 4h, 8h"
        private String maxRetryTime;            // e.g., "4d 12h"
        private String backoffToNormal;         // e.g., "12h"

        // Connection throttling
        private int maxSmtpOut = 0;             // Max concurrent connections to this domain
        private int maxMsgRate = 0;             // Messages per minute
        private int maxMsgPerConnection = 100;
        private int maxConnections = 0;

        // Bounce handling
        private String bounceAfter;             // e.g., "4d 12h"
        private String bounceCategoryOverride;  // Override bounce category for specific responses

        // DKIM
        private String dkimSign;
        private String dkimSelector;

        // Extra lines inside <domain> block
        private List<String> extraDirectives = new ArrayList<>();

        public String getName() { return name; }
        public void setName(String name) { this.name = name; }
        public String getRetryAfter() { return retryAfter; }
        public void setRetryAfter(String retryAfter) { this.retryAfter = retryAfter; }
        public String getMaxRetryTime() { return maxRetryTime; }
        public void setMaxRetryTime(String maxRetryTime) { this.maxRetryTime = maxRetryTime; }
        public String getBackoffToNormal() { return backoffToNormal; }
        public void setBackoffToNormal(String backoffToNormal) { this.backoffToNormal = backoffToNormal; }
        public int getMaxSmtpOut() { return maxSmtpOut; }
        public void setMaxSmtpOut(int maxSmtpOut) { this.maxSmtpOut = maxSmtpOut; }
        public int getMaxMsgRate() { return maxMsgRate; }
        public void setMaxMsgRate(int maxMsgRate) { this.maxMsgRate = maxMsgRate; }
        public int getMaxMsgPerConnection() { return maxMsgPerConnection; }
        public void setMaxMsgPerConnection(int maxMsgPerConnection) { this.maxMsgPerConnection = maxMsgPerConnection; }
        public int getMaxConnections() { return maxConnections; }
        public void setMaxConnections(int maxConnections) { this.maxConnections = maxConnections; }
        public String getBounceAfter() { return bounceAfter; }
        public void setBounceAfter(String bounceAfter) { this.bounceAfter = bounceAfter; }
        public String getBounceCategoryOverride() { return bounceCategoryOverride; }
        public void setBounceCategoryOverride(String bounceCategoryOverride) { this.bounceCategoryOverride = bounceCategoryOverride; }
        public String getDkimSign() { return dkimSign; }
        public void setDkimSign(String dkimSign) { this.dkimSign = dkimSign; }
        public String getDkimSelector() { return dkimSelector; }
        public void setDkimSelector(String dkimSelector) { this.dkimSelector = dkimSelector; }
        public List<String> getExtraDirectives() { return extraDirectives; }
        public void setExtraDirectives(List<String> extraDirectives) { this.extraDirectives = extraDirectives; }
    }

    // ==================== DKIM Domain Key ====================

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class DkimDomainKey {
        private String selector;
        private String domain;
        private String keyFilePath;             // e.g., "/etc/pmta/dkim/selector.domain.pem"

        public DkimDomainKey() {}

        public DkimDomainKey(String selector, String domain, String keyFilePath) {
            this.selector = selector;
            this.domain = domain;
            this.keyFilePath = keyFilePath;
        }

        public String getSelector() { return selector; }
        public void setSelector(String selector) { this.selector = selector; }
        public String getDomain() { return domain; }
        public void setDomain(String domain) { this.domain = domain; }
        public String getKeyFilePath() { return keyFilePath; }
        public void setKeyFilePath(String keyFilePath) { this.keyFilePath = keyFilePath; }
    }

    // ==================== Accounting Configuration ====================

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class AccountingConfig {
        private boolean enabled = true;
        private String file = "/var/log/pmta/acct/acct-%Y-%m-%d-%H%M.csv";
        private String recordType = "csv";      // "csv" or "pipe"
        private String rotateInterval = "1h";   // e.g., "10m", "1h"
        private boolean logDelivery = true;
        private boolean logBounce = true;
        private boolean logTransientFailure = false;

        // Fields to include in accounting records
        private List<String> fields = new ArrayList<>(Arrays.asList(
                "header_from", "header_to", "dlvSourceIp", "jobId",
                "rcpt", "dsnAction", "dsnStatus", "dsnDiag", "bounceCat", "vmta"
        ));

        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
        public String getFile() { return file; }
        public void setFile(String file) { this.file = file; }
        public String getRecordType() { return recordType; }
        public void setRecordType(String recordType) { this.recordType = recordType; }
        public String getRotateInterval() { return rotateInterval; }
        public void setRotateInterval(String rotateInterval) { this.rotateInterval = rotateInterval; }
        public boolean isLogDelivery() { return logDelivery; }
        public void setLogDelivery(boolean logDelivery) { this.logDelivery = logDelivery; }
        public boolean isLogBounce() { return logBounce; }
        public void setLogBounce(boolean logBounce) { this.logBounce = logBounce; }
        public boolean isLogTransientFailure() { return logTransientFailure; }
        public void setLogTransientFailure(boolean logTransientFailure) { this.logTransientFailure = logTransientFailure; }
        public List<String> getFields() { return fields; }
        public void setFields(List<String> fields) { this.fields = fields; }
    }

    // ==================== Bounce Configuration ====================

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class BounceConfig {
        private String bounceAfter = "4d 12h";
        private boolean generateDsn = true;
        private String dsnFrom;                 // e.g., "mailer-daemon@domain.com"
        private Map<String, String> categoryOverrides = new LinkedHashMap<>();

        public String getBounceAfter() { return bounceAfter; }
        public void setBounceAfter(String bounceAfter) { this.bounceAfter = bounceAfter; }
        public boolean isGenerateDsn() { return generateDsn; }
        public void setGenerateDsn(boolean generateDsn) { this.generateDsn = generateDsn; }
        public String getDsnFrom() { return dsnFrom; }
        public void setDsnFrom(String dsnFrom) { this.dsnFrom = dsnFrom; }
        public Map<String, String> getCategoryOverrides() { return categoryOverrides; }
        public void setCategoryOverrides(Map<String, String> categoryOverrides) { this.categoryOverrides = categoryOverrides; }
    }

    // ==================== ISP Presets ====================

    /**
     * Pre-built domain throttling profiles for major ISPs.
     * These limits are based on industry best practices for cold/warm IPs.
     */
    public enum IspPreset {
        GMAIL("gmail.com", 10, 100, 100, "10m, 30m, 1h, 4h, 8h", "4d 12h"),
        OUTLOOK("outlook.com", 5, 50, 50, "15m, 1h, 4h, 8h", "4d 12h"),
        YAHOO("yahoo.com", 5, 50, 100, "10m, 30m, 1h, 4h", "4d 12h"),
        AOL("aol.com", 5, 50, 100, "10m, 30m, 1h, 4h", "4d 12h"),
        HOTMAIL("hotmail.com", 5, 50, 50, "15m, 1h, 4h, 8h", "4d 12h"),
        COMCAST("comcast.net", 3, 30, 50, "15m, 1h, 4h", "3d"),
        ATT("att.net", 3, 30, 50, "15m, 1h, 4h", "3d"),
        APPLE("icloud.com", 5, 50, 100, "10m, 30m, 1h, 4h", "4d 12h");

        private final String domain;
        private final int maxConnections;
        private final int maxMsgRate;
        private final int maxMsgPerConnection;
        private final String retryAfter;
        private final String bounceAfter;

        IspPreset(String domain, int maxConn, int rate, int perConn, String retry, String bounce) {
            this.domain = domain;
            this.maxConnections = maxConn;
            this.maxMsgRate = rate;
            this.maxMsgPerConnection = perConn;
            this.retryAfter = retry;
            this.bounceAfter = bounce;
        }

        public DomainConfig toDomainConfig() {
            DomainConfig dc = new DomainConfig();
            dc.setName(domain);
            dc.setMaxConnections(maxConnections);
            dc.setMaxMsgRate(maxMsgRate);
            dc.setMaxMsgPerConnection(maxMsgPerConnection);
            dc.setRetryAfter(retryAfter);
            dc.setBounceAfter(bounceAfter);
            return dc;
        }

        public String getDomain() { return domain; }
    }

    // ==================== Root-level Getters/Setters ====================

    public PmtaVersion getPmtaVersion() { return pmtaVersion; }
    public void setPmtaVersion(PmtaVersion pmtaVersion) { this.pmtaVersion = pmtaVersion; }
    public String getPmtaVersionRaw() { return pmtaVersionRaw; }
    public void setPmtaVersionRaw(String pmtaVersionRaw) { this.pmtaVersionRaw = pmtaVersionRaw; }
    public String getPostmaster() { return postmaster; }
    public void setPostmaster(String postmaster) { this.postmaster = postmaster; }
    public int getSmtpListenerPort() { return smtpListenerPort; }
    public void setSmtpListenerPort(int smtpListenerPort) { this.smtpListenerPort = smtpListenerPort; }
    public String getSmtpListenerAddress() { return smtpListenerAddress; }
    public void setSmtpListenerAddress(String smtpListenerAddress) { this.smtpListenerAddress = smtpListenerAddress; }
    public int getHttpMgmtPort() { return httpMgmtPort; }
    public void setHttpMgmtPort(int httpMgmtPort) { this.httpMgmtPort = httpMgmtPort; }
    public String getHttpMgmtAddress() { return httpMgmtAddress; }
    public void setHttpMgmtAddress(String httpMgmtAddress) { this.httpMgmtAddress = httpMgmtAddress; }
    public boolean isHttpMgmtAllow() { return httpMgmtAllow; }
    public void setHttpMgmtAllow(boolean httpMgmtAllow) { this.httpMgmtAllow = httpMgmtAllow; }
    public boolean isTlsEnabled() { return tlsEnabled; }
    public void setTlsEnabled(boolean tlsEnabled) { this.tlsEnabled = tlsEnabled; }
    public String getTlsCertificate() { return tlsCertificate; }
    public void setTlsCertificate(String tlsCertificate) { this.tlsCertificate = tlsCertificate; }
    public String getTlsPrivateKey() { return tlsPrivateKey; }
    public void setTlsPrivateKey(String tlsPrivateKey) { this.tlsPrivateKey = tlsPrivateKey; }
    public String getLogFile() { return logFile; }
    public void setLogFile(String logFile) { this.logFile = logFile; }
    public String getLogLevel() { return logLevel; }
    public void setLogLevel(String logLevel) { this.logLevel = logLevel; }
    public AccountingConfig getAccounting() { return accounting; }
    public void setAccounting(AccountingConfig accounting) { this.accounting = accounting; }
    public BounceConfig getBounceProcessing() { return bounceProcessing; }
    public void setBounceProcessing(BounceConfig bounceProcessing) { this.bounceProcessing = bounceProcessing; }
    public int getMaxSmtpOut() { return maxSmtpOut; }
    public void setMaxSmtpOut(int maxSmtpOut) { this.maxSmtpOut = maxSmtpOut; }
    public int getMaxSmtpIn() { return maxSmtpIn; }
    public void setMaxSmtpIn(int maxSmtpIn) { this.maxSmtpIn = maxSmtpIn; }
    public String getRunAs() { return runAs; }
    public void setRunAs(String runAs) { this.runAs = runAs; }
    public List<VmtaConfig> getVmtas() { return vmtas; }
    public void setVmtas(List<VmtaConfig> vmtas) { this.vmtas = vmtas; }
    public List<PoolConfig> getPools() { return pools; }
    public void setPools(List<PoolConfig> pools) { this.pools = pools; }
    public List<DomainConfig> getDomains() { return domains; }
    public void setDomains(List<DomainConfig> domains) { this.domains = domains; }
    public List<DkimDomainKey> getDkimDomainKeys() { return dkimDomainKeys; }
    public void setDkimDomainKeys(List<DkimDomainKey> dkimDomainKeys) { this.dkimDomainKeys = dkimDomainKeys; }
    public List<String> getExtraDirectives() { return extraDirectives; }
    public void setExtraDirectives(List<String> extraDirectives) { this.extraDirectives = extraDirectives; }
}
