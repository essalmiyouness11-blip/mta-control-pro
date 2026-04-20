package com.agency.mtacontrol.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * The encrypted vault structure.
 * Contains all sensitive configuration and credentials.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class Vault {

    // Metadata
    private String version = "1.0";
    private Instant createdAt;
    private Instant lastModifiedAt;
    /** Monotonic revision counter — bumped on every save. Used for in-app OCC. */
    private long revisionNumber = 0;
    /** User who last saved the vault. */
    private String lastModifiedBy;

    // Credentials (all types)
    private List<Credentials> credentials = new ArrayList<>();

    // Manual servers (cloud servers come from live discovery)
    private List<Server> manualServers = new ArrayList<>();

    // Task groups configuration
    private List<TaskGroup> taskGroups = new ArrayList<>();

    // Server label to instance ID mapping (for cloud discovery)
    private Map<String, String> serverLabels = new HashMap<>();

    // Global SSH default credentials (template: username + key, applied to all servers unless overridden)
    private Credentials.SshCredentials globalSshCredentials;

    // Per-provider SSH defaults (e.g., all AWS servers use ec2-user + key)
    private Map<CloudProvider, Credentials.SshCredentials> providerSshDefaults = new HashMap<>();

    // Global settings
    private Settings settings = new Settings();

    // AWS IAM Configuration
    private AWSConfig awsConfig = new AWSConfig();

    // Cloud accounts (AWS, Azure, GCP)
    private List<CloudAccountData> cloudAccounts = new ArrayList<>();

    // DKIM key records
    private List<DkimKeyRecord> dkimKeys = new ArrayList<>();

    // SSH credential profiles (named, reusable credential sets)
    private List<SshCredentialProfile> sshProfiles = new ArrayList<>();
    // Server → profile assignment: serverId → profileId
    private java.util.Map<String, String> serverProfileAssignments = new java.util.HashMap<>();

    // Server DNS record registry (persistent server-to-DNS-record mapping)
    private List<ServerDnsRecord> serverDnsRecords = new ArrayList<>();
    // Used name registry (prevents duplicate random DNS names across sessions)
    private UsedNameRegistry usedNameRegistry;

    public Vault() {
        this.createdAt = Instant.now();
        this.lastModifiedAt = Instant.now();
    }

    // Getters and setters

    public String getVersion() {
        return version;
    }

    public void setVersion(String version) {
        this.version = version;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public Instant getLastModifiedAt() {
        return lastModifiedAt;
    }

    public void setLastModifiedAt(Instant lastModifiedAt) {
        this.lastModifiedAt = lastModifiedAt;
    }

    public List<Credentials> getCredentials() {
        return Collections.unmodifiableList(credentials);
    }

    public void setCredentials(List<Credentials> credentials) {
        this.credentials = credentials;
    }

    public List<Server> getManualServers() {
        return Collections.unmodifiableList(manualServers);
    }

    public void setManualServers(List<Server> manualServers) {
        this.manualServers = manualServers;
    }

    public List<TaskGroup> getTaskGroups() {
        return Collections.unmodifiableList(taskGroups);
    }

    public void setTaskGroups(List<TaskGroup> taskGroups) {
        this.taskGroups = taskGroups;
    }

    public Map<String, String> getServerLabels() {
        return Collections.unmodifiableMap(serverLabels);
    }

    public void setServerLabels(Map<String, String> serverLabels) {
        this.serverLabels = serverLabels;
    }

    public Settings getSettings() {
        return settings;
    }

    public void setSettings(Settings settings) {
        this.settings = settings;
    }

    public AWSConfig getAwsConfig() {
        if (awsConfig == null) {
            awsConfig = new AWSConfig();
        }
        return awsConfig;
    }

    public void setAwsConfig(AWSConfig awsConfig) {
        this.awsConfig = awsConfig;
        markModified();
    }

    public List<CloudAccountData> getCloudAccounts() {
        if (cloudAccounts == null) {
            cloudAccounts = new ArrayList<>();
        }
        return cloudAccounts;
    }

    public void setCloudAccounts(List<CloudAccountData> cloudAccounts) {
        this.cloudAccounts = cloudAccounts;
        markModified();
    }

    public List<DkimKeyRecord> getDkimKeys() {
        if (dkimKeys == null) dkimKeys = new ArrayList<>();
        return dkimKeys;
    }

    public void setDkimKeys(List<DkimKeyRecord> dkimKeys) {
        this.dkimKeys = dkimKeys;
        markModified();
    }

    public void addDkimKey(DkimKeyRecord key) {
        getDkimKeys().add(key);
        markModified();
    }

    public void removeDkimKey(String keyId) {
        getDkimKeys().removeIf(k -> k.getId().equals(keyId));
        markModified();
    }

    // SSH Profiles

    public List<SshCredentialProfile> getSshProfiles() {
        if (sshProfiles == null) sshProfiles = new ArrayList<>();
        return sshProfiles;
    }

    public void setSshProfiles(List<SshCredentialProfile> profiles) {
        this.sshProfiles = profiles;
        markModified();
    }

    public void addSshProfile(SshCredentialProfile profile) {
        getSshProfiles().add(profile);
        markModified();
    }

    public void removeSshProfile(String profileId) {
        getSshProfiles().removeIf(p -> p.getId().equals(profileId));
        // Also remove assignments for this profile
        getServerProfileAssignments().values().removeIf(pid -> pid.equals(profileId));
        markModified();
    }

    public SshCredentialProfile findSshProfile(String profileId) {
        if (profileId == null) return null;
        return getSshProfiles().stream()
                .filter(p -> profileId.equals(p.getId()))
                .findFirst().orElse(null);
    }

    /** Get all profiles with the given scope, ordered by priority. */
    public List<SshCredentialProfile> getProfilesByScope(SshCredentialProfile.ProfileScope scope) {
        return getSshProfiles().stream()
                .filter(p -> scope.equals(p.getScope()))
                .sorted(java.util.Comparator.comparingInt(SshCredentialProfile::getPriority))
                .collect(Collectors.toList());
    }

    /** Get provider-scoped profiles for a specific cloud provider, ordered by priority. */
    public List<SshCredentialProfile> getProviderProfiles(CloudProvider provider) {
        if (provider == null) return List.of();
        String provName = provider.name();
        return getSshProfiles().stream()
                .filter(p -> SshCredentialProfile.ProfileScope.PROVIDER.equals(p.getScope())
                        && provName.equalsIgnoreCase(p.getScopeProvider()))
                .sorted(java.util.Comparator.comparingInt(SshCredentialProfile::getPriority))
                .collect(Collectors.toList());
    }

    /** Get global-scoped profiles ordered by priority. */
    public List<SshCredentialProfile> getGlobalProfiles() {
        return getProfilesByScope(SshCredentialProfile.ProfileScope.GLOBAL);
    }

    /** Get custom-scoped profiles ordered by priority. */
    public List<SshCredentialProfile> getCustomProfiles() {
        return getProfilesByScope(SshCredentialProfile.ProfileScope.CUSTOM);
    }

    // Server DNS Record Registry

    public List<ServerDnsRecord> getServerDnsRecords() {
        if (serverDnsRecords == null) serverDnsRecords = new ArrayList<>();
        return serverDnsRecords;
    }

    public void setServerDnsRecords(List<ServerDnsRecord> records) {
        this.serverDnsRecords = records;
        markModified();
    }

    public void addServerDnsRecord(ServerDnsRecord record) {
        getServerDnsRecords().add(record);
        markModified();
    }

    public void removeServerDnsRecord(String recordId) {
        getServerDnsRecords().removeIf(r -> r.getId().equals(recordId));
        markModified();
    }

    public ServerDnsRecord findDnsRecordByIp(String publicIp) {
        if (publicIp == null) return null;
        return getServerDnsRecords().stream()
                .filter(r -> publicIp.equals(r.getPublicIp()) && r.getStatus() == ServerDnsRecord.DnsRecordStatus.ACTIVE)
                .findFirst().orElse(null);
    }

    /**
     * @deprecated Use {@link #findDnsRecordsByServerIps(java.util.Collection)} instead.
     * This method fails when records were created by IP without serverId.
     */
    @Deprecated
    public List<ServerDnsRecord> findDnsRecordsByServer(String serverId) {
        if (serverId == null) return List.of();
        return getServerDnsRecords().stream()
                .filter(r -> serverId.equals(r.getServerId()))
                .collect(Collectors.toList());
    }

    /**
     * Find all ACTIVE DNS records for a server by matching against its known IPs.
     * This is the preferred lookup method since records may lack serverId.
     */
    public List<ServerDnsRecord> findDnsRecordsByServerIps(java.util.Collection<String> serverIps) {
        if (serverIps == null || serverIps.isEmpty()) return List.of();
        java.util.Set<String> ipSet = new java.util.HashSet<>(serverIps);
        return getServerDnsRecords().stream()
                .filter(r -> r.getPublicIp() != null && ipSet.contains(r.getPublicIp()))
                .filter(r -> r.getStatus() == ServerDnsRecord.DnsRecordStatus.ACTIVE)
                .collect(Collectors.toList());
    }

    public List<ServerDnsRecord> getActiveDnsRecords() {
        return getServerDnsRecords().stream()
                .filter(r -> r.getStatus() == ServerDnsRecord.DnsRecordStatus.ACTIVE)
                .collect(Collectors.toList());
    }

    // Used Name Registry

    public UsedNameRegistry getUsedNameRegistry() {
        if (usedNameRegistry == null) usedNameRegistry = new UsedNameRegistry();
        return usedNameRegistry;
    }

    public void setUsedNameRegistry(UsedNameRegistry registry) {
        this.usedNameRegistry = registry;
        markModified();
    }

    public java.util.Map<String, String> getServerProfileAssignments() {
        if (serverProfileAssignments == null) serverProfileAssignments = new java.util.HashMap<>();
        return serverProfileAssignments;
    }

    public void setServerProfileAssignments(java.util.Map<String, String> assignments) {
        this.serverProfileAssignments = assignments;
        markModified();
    }

    public void assignProfileToServer(String serverId, String profileId) {
        getServerProfileAssignments().put(serverId, profileId);
        markModified();
    }

    public void removeProfileAssignment(String serverId) {
        getServerProfileAssignments().remove(serverId);
        markModified();
    }

    public String getAssignedProfileId(String serverId) {
        return getServerProfileAssignments().get(serverId);
    }

    // Helper methods

    public void addCredential(Credentials cred) {
        if (credentials == null) {
            credentials = new ArrayList<>();
        }
        if (cred.getCloudAccountId() == null) {
            cred.setCloudAccountId(AccountScope.getActiveCloudAccountId());
        }
        credentials.add(cred);
        markModified();
    }

    public boolean removeCredential(Credentials cred) {
        if (credentials != null && credentials.remove(cred)) {
            markModified();
            return true;
        }
        return false;
    }

    public boolean removeCredentialsIf(java.util.function.Predicate<Credentials> filter) {
        if (credentials != null && credentials.removeIf(filter)) {
            markModified();
            return true;
        }
        return false;
    }

    public void addManualServer(Server server) {
        if (manualServers == null) {
            manualServers = new ArrayList<>();
        }
        if (server.getCloudAccountId() == null) {
            server.setCloudAccountId(AccountScope.getActiveCloudAccountId());
        }
        manualServers.add(server);
        markModified();
    }

    public void addTaskGroup(TaskGroup group) {
        if (taskGroups == null) {
            taskGroups = new ArrayList<>();
        }
        if (group.getCloudAccountId() == null) {
            group.setCloudAccountId(AccountScope.getActiveCloudAccountId());
        }
        taskGroups.add(group);
        markModified();
    }

    // Global SSH credential accessors

    @JsonTypeInfo(use = JsonTypeInfo.Id.NONE)
    public Credentials.SshCredentials getGlobalSshCredentials() {
        return globalSshCredentials;
    }

    @JsonTypeInfo(use = JsonTypeInfo.Id.NONE)
    public void setGlobalSshCredentials(Credentials.SshCredentials globalSshCredentials) {
        this.globalSshCredentials = globalSshCredentials;
        markModified();
    }

    @JsonTypeInfo(use = JsonTypeInfo.Id.NONE)
    public Map<CloudProvider, Credentials.SshCredentials> getProviderSshDefaults() {
        if (providerSshDefaults == null) {
            providerSshDefaults = new HashMap<>();
        }
        return providerSshDefaults;
    }

    @JsonTypeInfo(use = JsonTypeInfo.Id.NONE)
    public void setProviderSshDefaults(Map<CloudProvider, Credentials.SshCredentials> providerSshDefaults) {
        this.providerSshDefaults = providerSshDefaults;
        markModified();
    }

    public Credentials.SshCredentials getProviderSshDefault(CloudProvider provider) {
        if (providerSshDefaults == null) return null;
        return providerSshDefaults.get(provider);
    }

    public void setProviderSshDefault(CloudProvider provider, Credentials.SshCredentials creds) {
        if (providerSshDefaults == null) {
            providerSshDefaults = new HashMap<>();
        }
        if (creds == null) {
            providerSshDefaults.remove(provider);
        } else {
            providerSshDefaults.put(provider, creds);
        }
        markModified();
    }

    public void setServerLabel(String label, String instanceId) {
        if (serverLabels == null) {
            serverLabels = new HashMap<>();
        }
        serverLabels.put(label, instanceId);
        markModified();
    }

    public void markModified() {
        this.lastModifiedAt = Instant.now();
        this.revisionNumber++;
    }

    public long getRevisionNumber() { return revisionNumber; }
    public void setRevisionNumber(long revisionNumber) { this.revisionNumber = revisionNumber; }

    public String getLastModifiedBy() { return lastModifiedBy; }
    public void setLastModifiedBy(String lastModifiedBy) { this.lastModifiedBy = lastModifiedBy; }

    /**
     * Finds AWS credentials.
     */
    public Credentials.AwsCredentials findAwsCredentials() {
        return credentials.stream()
                .filter(c -> c instanceof Credentials.AwsCredentials)
                .map(c -> (Credentials.AwsCredentials) c)
                .findFirst()
                .orElse(null);
    }

    /**
     * Finds Cloudflare credentials.
     */
    public Credentials.CloudflareCredentials findCloudflareCredentials() {
        return credentials.stream()
                .filter(c -> c instanceof Credentials.CloudflareCredentials)
                .map(c -> (Credentials.CloudflareCredentials) c)
                .findFirst()
                .orElse(null);
    }

    /**
     * Finds DeSec credentials by domain.
     */
    public Credentials.DesecCredentials findDesecCredentials(String domain) {
        return credentials.stream()
                .filter(c -> c instanceof Credentials.DesecCredentials)
                .map(c -> (Credentials.DesecCredentials) c)
                .filter(c -> domain == null || domain.equals(c.getDomain()))
                .findFirst()
                .orElse(null);
    }

    /**
     * Finds SSH credentials for a server.
     */
    public Credentials.SshCredentials findSshCredentials(String serverId) {
        return credentials.stream()
                .filter(c -> c instanceof Credentials.SshCredentials)
                .map(c -> (Credentials.SshCredentials) c)
                .filter(c -> serverId.equals(c.getServerId()))
                .findFirst()
                .orElse(null);
    }

    // ==================== Account-Scoped Accessors ====================

    /**
     * Get credentials visible to the current user's account scope.
     * Entities with null cloudAccountId (shared/global) are always included.
     */
    public List<Credentials> getVisibleCredentials() {
        return AccountScope.filterCredentials(credentials);
    }

    /**
     * Get manual servers visible to the current user's account scope.
     */
    public List<Server> getVisibleManualServers() {
        return AccountScope.filterServers(manualServers);
    }

    /**
     * Get task groups visible to the current user's account scope.
     */
    public List<TaskGroup> getVisibleTaskGroups() {
        return AccountScope.filterTaskGroups(taskGroups);
    }

    /**
     * Find AWS credentials scoped to visible accounts.
     */
    public Credentials.AwsCredentials findVisibleAwsCredentials() {
        return getVisibleCredentials().stream()
                .filter(c -> c instanceof Credentials.AwsCredentials)
                .map(c -> (Credentials.AwsCredentials) c)
                .findFirst()
                .orElse(null);
    }

    /**
     * Find Cloudflare credentials scoped to visible accounts.
     */
    public Credentials.CloudflareCredentials findVisibleCloudflareCredentials() {
        return getVisibleCredentials().stream()
                .filter(c -> c instanceof Credentials.CloudflareCredentials)
                .map(c -> (Credentials.CloudflareCredentials) c)
                .findFirst()
                .orElse(null);
    }

    /**
     * Find DeSec credentials by domain, scoped to visible accounts.
     */
    public Credentials.DesecCredentials findVisibleDesecCredentials(String domain) {
        return getVisibleCredentials().stream()
                .filter(c -> c instanceof Credentials.DesecCredentials)
                .map(c -> (Credentials.DesecCredentials) c)
                .filter(c -> domain == null || domain.equals(c.getDomain()))
                .findFirst()
                .orElse(null);
    }

    /**
     * Find SSH credentials for a server, scoped to visible accounts.
     */
    public Credentials.SshCredentials findVisibleSshCredentials(String serverId) {
        return getVisibleCredentials().stream()
                .filter(c -> c instanceof Credentials.SshCredentials)
                .map(c -> (Credentials.SshCredentials) c)
                .filter(c -> serverId.equals(c.getServerId()))
                .findFirst()
                .orElse(null);
    }

    /**
     * Global settings.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Settings {
        private int autoLockMinutes = 30; // 30 minutes
        private String defaultRegion = "eu-west-1";
        private boolean enableRblCheck = true;
        private String rblServer = "zen.spamhaus.org";
        private int maxRetries = 10;
        private int apiRateLimitMs = 100;

        // IP Renewal Timing Settings (defaults - optimized for speed + safety)
        private int renewalMaxConcurrentOps = 5;
        private int renewalBatchDelaySeconds = 2;
        private int renewalReleaseWaitSeconds = 30;
        private int renewalDnsPropagationSeconds = 5;
        private int renewalRetryAttempts = 3;
        private int renewalRetryDelaySeconds = 5;
        private int globalMaxConcurrentAwsCalls = 15;  // Shared rate limiter across all instances

        // SPF Configuration Settings (defaults)
        private boolean spfEnabled = false;
        private boolean spfAutoCreate = true;
        private String spfDnsProvider = "";
        private String spfDnsAccount = "";
        private String spfDnsDomain = "";
        private String spfDmarcPolicy = "none";
        private String spfDmarcEmail = "";
        private int spfDefaultTtl = 300;

        // Saved SPF Group configurations (JSON string for persistence)
        private String savedSpfGroups = "";

        // Saved RDNS Group configurations (JSON string for persistence)
        private String savedRdnsGroups = "";

        // Saved PTR Group configurations for Set PTR dialog (JSON string)
        private String savedPtrGroups = "";

        // Named presets for SpfDmarcDialog (legacy). Key = preset name,
        // Value = JSON-serialized List<SpfGroupData>.
        private java.util.Map<String, String> spfDmarcDialogPresets = new java.util.LinkedHashMap<>();

        // License revocation
        private String revokedLicenseIds = "[]";

        public int getAutoLockMinutes() {
            return autoLockMinutes;
        }

        public void setAutoLockMinutes(int autoLockMinutes) {
            this.autoLockMinutes = autoLockMinutes;
        }

        public String getDefaultRegion() {
            return defaultRegion;
        }

        public void setDefaultRegion(String defaultRegion) {
            this.defaultRegion = defaultRegion;
        }

        public boolean isEnableRblCheck() {
            return enableRblCheck;
        }

        public void setEnableRblCheck(boolean enableRblCheck) {
            this.enableRblCheck = enableRblCheck;
        }

        public String getRblServer() {
            return rblServer;
        }

        public void setRblServer(String rblServer) {
            this.rblServer = rblServer;
        }

        public int getMaxRetries() {
            return maxRetries;
        }

        public void setMaxRetries(int maxRetries) {
            this.maxRetries = maxRetries;
        }

        public int getApiRateLimitMs() {
            return apiRateLimitMs;
        }

        public void setApiRateLimitMs(int apiRateLimitMs) {
            this.apiRateLimitMs = apiRateLimitMs;
        }

        // IP Renewal Timing getters/setters
        public int getRenewalMaxConcurrentOps() {
            return renewalMaxConcurrentOps;
        }

        public void setRenewalMaxConcurrentOps(int renewalMaxConcurrentOps) {
            this.renewalMaxConcurrentOps = renewalMaxConcurrentOps;
        }

        public int getRenewalBatchDelaySeconds() {
            return renewalBatchDelaySeconds;
        }

        public void setRenewalBatchDelaySeconds(int renewalBatchDelaySeconds) {
            this.renewalBatchDelaySeconds = renewalBatchDelaySeconds;
        }

        public int getRenewalReleaseWaitSeconds() {
            return renewalReleaseWaitSeconds;
        }

        public void setRenewalReleaseWaitSeconds(int renewalReleaseWaitSeconds) {
            this.renewalReleaseWaitSeconds = renewalReleaseWaitSeconds;
        }

        public int getRenewalDnsPropagationSeconds() {
            return renewalDnsPropagationSeconds;
        }

        public void setRenewalDnsPropagationSeconds(int renewalDnsPropagationSeconds) {
            this.renewalDnsPropagationSeconds = renewalDnsPropagationSeconds;
        }

        public int getRenewalRetryAttempts() {
            return renewalRetryAttempts;
        }

        public void setRenewalRetryAttempts(int renewalRetryAttempts) {
            this.renewalRetryAttempts = renewalRetryAttempts;
        }

        public int getRenewalRetryDelaySeconds() {
            return renewalRetryDelaySeconds;
        }

        public void setRenewalRetryDelaySeconds(int renewalRetryDelaySeconds) {
            this.renewalRetryDelaySeconds = renewalRetryDelaySeconds;
        }

        public int getGlobalMaxConcurrentAwsCalls() {
            return globalMaxConcurrentAwsCalls;
        }

        public void setGlobalMaxConcurrentAwsCalls(int v) {
            this.globalMaxConcurrentAwsCalls = Math.max(1, Math.min(v, 30));
        }

        // SPF Configuration getters/setters
        public boolean isSpfEnabled() {
            return spfEnabled;
        }

        public void setSpfEnabled(boolean spfEnabled) {
            this.spfEnabled = spfEnabled;
        }

        public boolean isSpfAutoCreate() {
            return spfAutoCreate;
        }

        public void setSpfAutoCreate(boolean spfAutoCreate) {
            this.spfAutoCreate = spfAutoCreate;
        }

        public String getSpfDnsProvider() {
            return spfDnsProvider;
        }

        public void setSpfDnsProvider(String spfDnsProvider) {
            this.spfDnsProvider = spfDnsProvider;
        }

        public String getSpfDnsAccount() {
            return spfDnsAccount;
        }

        public void setSpfDnsAccount(String spfDnsAccount) {
            this.spfDnsAccount = spfDnsAccount;
        }

        public String getSpfDnsDomain() {
            return spfDnsDomain;
        }

        public void setSpfDnsDomain(String spfDnsDomain) {
            this.spfDnsDomain = spfDnsDomain;
        }

        public String getSpfDmarcPolicy() {
            return spfDmarcPolicy;
        }

        public void setSpfDmarcPolicy(String spfDmarcPolicy) {
            this.spfDmarcPolicy = spfDmarcPolicy;
        }

        public String getSpfDmarcEmail() {
            return spfDmarcEmail;
        }

        public void setSpfDmarcEmail(String spfDmarcEmail) {
            this.spfDmarcEmail = spfDmarcEmail;
        }

        public int getSpfDefaultTtl() {
            return spfDefaultTtl;
        }

        public void setSpfDefaultTtl(int spfDefaultTtl) {
            this.spfDefaultTtl = spfDefaultTtl;
        }

        public String getSavedSpfGroups() {
            return savedSpfGroups;
        }

        public void setSavedSpfGroups(String savedSpfGroups) {
            this.savedSpfGroups = savedSpfGroups;
        }

        public String getSavedRdnsGroups() {
            return savedRdnsGroups;
        }

        public void setSavedRdnsGroups(String savedRdnsGroups) {
            this.savedRdnsGroups = savedRdnsGroups;
        }

        public String getSavedPtrGroups() {
            return savedPtrGroups;
        }

        public void setSavedPtrGroups(String savedPtrGroups) {
            this.savedPtrGroups = savedPtrGroups;
        }

        /** @deprecated Presets are now stored per-user in {@link UserWorkspace#getSpfDmarcDialogPresets()}.
         *  This field is retained only so SpfDmarcDialog can one-time migrate
         *  legacy entries to the active user's workspace on first access. */
        @Deprecated
        public java.util.Map<String, String> getSpfDmarcDialogPresets() {
            if (spfDmarcDialogPresets == null) spfDmarcDialogPresets = new java.util.LinkedHashMap<>();
            return spfDmarcDialogPresets;
        }

        @Deprecated
        public void setSpfDmarcDialogPresets(java.util.Map<String, String> m) {
            this.spfDmarcDialogPresets = m;
        }

        public String getRevokedLicenseIds() {
            return revokedLicenseIds;
        }

        public void setRevokedLicenseIds(String revokedLicenseIds) {
            this.revokedLicenseIds = revokedLicenseIds;
        }
    }
}
