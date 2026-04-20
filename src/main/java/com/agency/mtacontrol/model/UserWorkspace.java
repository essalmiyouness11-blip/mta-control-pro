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
