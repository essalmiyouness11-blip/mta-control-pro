package com.agency.mtacontrol.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.Instant;

/**
 * Per-user wizard state and personal preferences. Stored in a separate
 * encrypted file per user ({@code users/&lt;username&gt;/workspace.enc}) so that
 * concurrent admins never overwrite each other's drafts.
 *
 * <p>This holds ONLY data that is personal to a user. Org-level resources
 * (AWS accounts, DNS credentials, server registries) remain in the main
 * {@link Vault}.
 *
 * <p>Fields mirror the wizard-state portion of {@link Vault.Settings} and
 * are serialized as YAML/JSON — no behavior, just data.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class UserWorkspace {

    /** Schema version for forward compatibility. */
    private int version = 1;

    /** User this workspace belongs to (redundant with filename, used for safety checks). */
    private String username;

    /** Monotonic version counter bumped on every save; reserved for future OCC sync. */
    private long revision = 0;

    private Instant createdAt = Instant.now();
    private Instant lastModifiedAt = Instant.now();

    // ==================== Wizard saved state ====================

    /** JSON-serialized List&lt;RdnsGroupConfig&gt;. */
    private String savedRdnsGroups;

    /** JSON-serialized List&lt;SpfGroupConfig&gt;. */
    private String savedSpfGroups;

    /** JSON-serialized List&lt;PtrGroupConfig&gt; — reserved for future PTR wizard. */
    private String savedPtrGroups;

    /** Named presets: user-named snapshots of groups they can recall later.
     *  Key = preset name, Value = JSON-serialized List&lt;...GroupConfig&gt;. */
    private java.util.Map<String, String> spfGroupPresets = new java.util.LinkedHashMap<>();
    private java.util.Map<String, String> rdnsGroupPresets = new java.util.LinkedHashMap<>();

    /** Named presets for the stand-alone SPF/DMARC dialog. Previously in
     *  shared Vault.Settings, moved here so presets are per-user. */
    private java.util.Map<String, String> spfDmarcDialogPresets = new java.util.LinkedHashMap<>();

    // SPF/DMARC wizard "last used" selections — personal state, not team policy.
    // Previously stored on Vault.Settings (shared), which caused two users running
    // the wizard at the same time to overwrite each other's provider/account/domain
    // choices via S3 sync. Team-level fields (dmarcPolicy, dmarcEmail, enabled,
    // autoCreate) stay on Vault.Settings — those are intentional team policies.
    private String spfDnsProvider;
    private String spfDnsAccount;
    private String spfDnsDomain;

    /**
     * Tracks one-time migrations from the legacy shared Vault.Settings location
     * to this user's workspace. Without this, every user with an empty workspace
     * keeps falling back to the shared legacy data and sees groups other users
     * created in older app versions. Once a user has been through the migration
     * (either by importing the legacy data or explicitly skipping it), we never
     * read the shared fallback again for that user.
     *
     * Keys: "ptrGroups", "spfGroups", "spfDmarcDialogPresets" etc.
     */
    private java.util.Set<String> legacyMigrationsCompleted = new java.util.HashSet<>();

    /**
     * This user's preferred cloud account ID — remembered across logins so the
     * app reopens on the same account they were working on last time. Was
     * previously implicit via the shared {@code CloudAccount.isDefault} flag,
     * which caused other users' "default" markings to silently override this
     * user's selection on every vault pull. Now per-user.
     */
    private String preferredCloudAccountId;

    /**
     * User's saved Spot Fleet templates — JSON-serialized
     * {@code SpotFleetTemplate} keyed by template name. Lets the user pick a
     * saved config and only set instance count + click Launch instead of
     * walking the 5-step wizard every time.
     */
    private java.util.Map<String, String> spotFleetTemplates = new java.util.LinkedHashMap<>();

    /** Name of the last template the user picked, used to preselect the dropdown. */
    private String lastUsedSpotTemplate;

    // ==================== Personal timing defaults ====================

    private int renewalMaxConcurrentOps = 3;
    private int renewalBatchDelaySeconds = 5;
    private int renewalReleaseWaitSeconds = 30;
    private int renewalDnsPropagationSeconds = 30;
    private int renewalRetryAttempts = 3;
    private int renewalRetryDelaySeconds = 10;

    // ==================== Getters / setters ====================

    public int getVersion() { return version; }
    public void setVersion(int version) { this.version = version; }

    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }

    public long getRevision() { return revision; }
    public void setRevision(long revision) { this.revision = revision; }

    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }

    public Instant getLastModifiedAt() { return lastModifiedAt; }
    public void setLastModifiedAt(Instant lastModifiedAt) { this.lastModifiedAt = lastModifiedAt; }

    public String getSavedRdnsGroups() { return savedRdnsGroups; }
    public void setSavedRdnsGroups(String savedRdnsGroups) { this.savedRdnsGroups = savedRdnsGroups; }

    public String getSavedSpfGroups() { return savedSpfGroups; }
    public void setSavedSpfGroups(String savedSpfGroups) { this.savedSpfGroups = savedSpfGroups; }

    public String getSavedPtrGroups() { return savedPtrGroups; }
    public void setSavedPtrGroups(String savedPtrGroups) { this.savedPtrGroups = savedPtrGroups; }

    public String getSpfDnsProvider() { return spfDnsProvider; }
    public void setSpfDnsProvider(String spfDnsProvider) { this.spfDnsProvider = spfDnsProvider; }

    public String getSpfDnsAccount() { return spfDnsAccount; }
    public void setSpfDnsAccount(String spfDnsAccount) { this.spfDnsAccount = spfDnsAccount; }

    public String getSpfDnsDomain() { return spfDnsDomain; }
    public void setSpfDnsDomain(String spfDnsDomain) { this.spfDnsDomain = spfDnsDomain; }

    public java.util.Set<String> getLegacyMigrationsCompleted() {
        if (legacyMigrationsCompleted == null) legacyMigrationsCompleted = new java.util.HashSet<>();
        return legacyMigrationsCompleted;
    }
    public void setLegacyMigrationsCompleted(java.util.Set<String> s) { this.legacyMigrationsCompleted = s; }

    /** Convenience: true once this user has been through the named migration once. */
    public boolean isLegacyMigrated(String key) {
        return legacyMigrationsCompleted != null && legacyMigrationsCompleted.contains(key);
    }

    /** Mark a one-time legacy migration as completed for this user. */
    public void markLegacyMigrated(String key) {
        if (legacyMigrationsCompleted == null) legacyMigrationsCompleted = new java.util.HashSet<>();
        legacyMigrationsCompleted.add(key);
    }

    public String getPreferredCloudAccountId() { return preferredCloudAccountId; }
    public void setPreferredCloudAccountId(String id) { this.preferredCloudAccountId = id; }

    public java.util.Map<String, String> getSpotFleetTemplates() {
        if (spotFleetTemplates == null) spotFleetTemplates = new java.util.LinkedHashMap<>();
        return spotFleetTemplates;
    }
    public void setSpotFleetTemplates(java.util.Map<String, String> m) { this.spotFleetTemplates = m; }

    public String getLastUsedSpotTemplate() { return lastUsedSpotTemplate; }
    public void setLastUsedSpotTemplate(String s) { this.lastUsedSpotTemplate = s; }

    public java.util.Map<String, String> getSpfGroupPresets() {
        if (spfGroupPresets == null) spfGroupPresets = new java.util.LinkedHashMap<>();
        return spfGroupPresets;
    }
    public void setSpfGroupPresets(java.util.Map<String, String> m) { this.spfGroupPresets = m; }

    public java.util.Map<String, String> getRdnsGroupPresets() {
        if (rdnsGroupPresets == null) rdnsGroupPresets = new java.util.LinkedHashMap<>();
        return rdnsGroupPresets;
    }
    public void setRdnsGroupPresets(java.util.Map<String, String> m) { this.rdnsGroupPresets = m; }

    public java.util.Map<String, String> getSpfDmarcDialogPresets() {
        if (spfDmarcDialogPresets == null) spfDmarcDialogPresets = new java.util.LinkedHashMap<>();
        return spfDmarcDialogPresets;
    }
    public void setSpfDmarcDialogPresets(java.util.Map<String, String> m) { this.spfDmarcDialogPresets = m; }

    public int getRenewalMaxConcurrentOps() { return renewalMaxConcurrentOps; }
    public void setRenewalMaxConcurrentOps(int v) { this.renewalMaxConcurrentOps = v; }

    public int getRenewalBatchDelaySeconds() { return renewalBatchDelaySeconds; }
    public void setRenewalBatchDelaySeconds(int v) { this.renewalBatchDelaySeconds = v; }

    public int getRenewalReleaseWaitSeconds() { return renewalReleaseWaitSeconds; }
    public void setRenewalReleaseWaitSeconds(int v) { this.renewalReleaseWaitSeconds = v; }

    public int getRenewalDnsPropagationSeconds() { return renewalDnsPropagationSeconds; }
    public void setRenewalDnsPropagationSeconds(int v) { this.renewalDnsPropagationSeconds = v; }

    public int getRenewalRetryAttempts() { return renewalRetryAttempts; }
    public void setRenewalRetryAttempts(int v) { this.renewalRetryAttempts = v; }

    public int getRenewalRetryDelaySeconds() { return renewalRetryDelaySeconds; }
    public void setRenewalRetryDelaySeconds(int v) { this.renewalRetryDelaySeconds = v; }

    /** Mark modified — called automatically on save. */
    public void markModified() {
        this.lastModifiedAt = Instant.now();
        this.revision++;
    }
}
