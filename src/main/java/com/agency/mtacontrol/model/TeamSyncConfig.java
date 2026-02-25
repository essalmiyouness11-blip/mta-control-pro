package com.agency.mtacontrol.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.Instant;

/**
 * Configuration for S3-based team vault synchronization.
 * Persisted locally as team-sync.json in the app data directory.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class TeamSyncConfig {

    private boolean enabled;
    private String teamId;
    private String bucket;
    private String region;
    private String prefix;
    private String accessKeyId;
    private String secretAccessKey;
    private int version = 1;
    private String lastSyncedVaultETag;
    private String lastSyncedUsersETag;
    private Instant lastSyncAt;
    private String lastSyncedBy;

    public TeamSyncConfig() {}

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getTeamId() {
        return teamId;
    }

    public void setTeamId(String teamId) {
        this.teamId = teamId;
    }

    public String getBucket() {
        return bucket;
    }

    public void setBucket(String bucket) {
        this.bucket = bucket;
    }

    public String getRegion() {
        return region;
    }

    public void setRegion(String region) {
        this.region = region;
    }

    public String getPrefix() {
        return prefix;
    }

    public void setPrefix(String prefix) {
        this.prefix = prefix;
    }

    public String getAccessKeyId() {
        return accessKeyId;
    }

    public void setAccessKeyId(String accessKeyId) {
        this.accessKeyId = accessKeyId;
    }

    public String getSecretAccessKey() {
        return secretAccessKey;
    }

    public void setSecretAccessKey(String secretAccessKey) {
        this.secretAccessKey = secretAccessKey;
    }

    public int getVersion() {
        return version;
    }

    public void setVersion(int version) {
        this.version = version;
    }

    public String getLastSyncedVaultETag() {
        return lastSyncedVaultETag;
    }

    public void setLastSyncedVaultETag(String lastSyncedVaultETag) {
        this.lastSyncedVaultETag = lastSyncedVaultETag;
    }

    public String getLastSyncedUsersETag() {
        return lastSyncedUsersETag;
    }

    public void setLastSyncedUsersETag(String lastSyncedUsersETag) {
        this.lastSyncedUsersETag = lastSyncedUsersETag;
    }

    public Instant getLastSyncAt() {
        return lastSyncAt;
    }

    public void setLastSyncAt(Instant lastSyncAt) {
        this.lastSyncAt = lastSyncAt;
    }

    public String getLastSyncedBy() {
        return lastSyncedBy;
    }

    public void setLastSyncedBy(String lastSyncedBy) {
        this.lastSyncedBy = lastSyncedBy;
    }

    public boolean isConfigured() {
        return bucket != null && !bucket.isBlank()
                && region != null && !region.isBlank()
                && prefix != null && !prefix.isBlank()
                && accessKeyId != null && !accessKeyId.isBlank()
                && secretAccessKey != null && !secretAccessKey.isBlank();
    }
}
