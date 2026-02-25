package com.agency.mtacontrol.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.Instant;

/**
 * Metadata stored alongside vault files in S3.
 * Provides human-readable context about the vault state.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class SyncMetadata {

    private long versionCounter;
    private String lastModifiedBy;
    private Instant lastModifiedAt;
    private String vaultChecksum;
    private String usersChecksum;
    private String appVersion;

    public SyncMetadata() {}

    public long getVersionCounter() {
        return versionCounter;
    }

    public void setVersionCounter(long versionCounter) {
        this.versionCounter = versionCounter;
    }

    public String getLastModifiedBy() {
        return lastModifiedBy;
    }

    public void setLastModifiedBy(String lastModifiedBy) {
        this.lastModifiedBy = lastModifiedBy;
    }

    public Instant getLastModifiedAt() {
        return lastModifiedAt;
    }

    public void setLastModifiedAt(Instant lastModifiedAt) {
        this.lastModifiedAt = lastModifiedAt;
    }

    public String getVaultChecksum() {
        return vaultChecksum;
    }

    public void setVaultChecksum(String vaultChecksum) {
        this.vaultChecksum = vaultChecksum;
    }

    public String getUsersChecksum() {
        return usersChecksum;
    }

    public void setUsersChecksum(String usersChecksum) {
        this.usersChecksum = usersChecksum;
    }

    public String getAppVersion() {
        return appVersion;
    }

    public void setAppVersion(String appVersion) {
        this.appVersion = appVersion;
    }
}
