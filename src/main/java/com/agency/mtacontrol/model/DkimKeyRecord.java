package com.agency.mtacontrol.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.Instant;
import java.util.UUID;

/**
 * Persistent DKIM key record stored in the vault.
 * Tracks DKIM keys across servers with their deployment status.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class DkimKeyRecord implements RevisionInfo {

    // Attribution — see RevisionInfo
    private String lastModifiedBy;
    private Instant lastModifiedAt;
    private long revision = 0;

    private String id;
    private String domain;
    private String selector;
    private String serverId;
    private String serverName;
    private int keySize;
    private String publicKey;
    private String dnsRecord;
    private String privateKeyPath;
    private String status; // ACTIVE, PENDING_DNS, FAILED, REVOKED
    private Instant createdAt;
    private Instant lastVerifiedAt;
    private boolean dnsVerified;

    public DkimKeyRecord() {
        this.id = UUID.randomUUID().toString();
        this.createdAt = Instant.now();
        this.status = "PENDING_DNS";
    }

    public DkimKeyRecord(String domain, String selector, String serverId, String serverName) {
        this();
        this.domain = domain;
        this.selector = selector;
        this.serverId = serverId;
        this.serverName = serverName;
    }

    // Getters and Setters

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getDomain() { return domain; }
    public void setDomain(String domain) { this.domain = domain; }

    public String getSelector() { return selector; }
    public void setSelector(String selector) { this.selector = selector; }

    public String getServerId() { return serverId; }
    public void setServerId(String serverId) { this.serverId = serverId; }

    public String getServerName() { return serverName; }
    public void setServerName(String serverName) { this.serverName = serverName; }

    public int getKeySize() { return keySize; }
    public void setKeySize(int keySize) { this.keySize = keySize; }

    public String getPublicKey() { return publicKey; }
    public void setPublicKey(String publicKey) { this.publicKey = publicKey; }

    public String getDnsRecord() { return dnsRecord; }
    public void setDnsRecord(String dnsRecord) { this.dnsRecord = dnsRecord; }

    public String getPrivateKeyPath() { return privateKeyPath; }
    public void setPrivateKeyPath(String privateKeyPath) { this.privateKeyPath = privateKeyPath; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }

    public Instant getLastVerifiedAt() { return lastVerifiedAt; }
    public void setLastVerifiedAt(Instant lastVerifiedAt) { this.lastVerifiedAt = lastVerifiedAt; }

    public boolean isDnsVerified() { return dnsVerified; }
    public void setDnsVerified(boolean dnsVerified) { this.dnsVerified = dnsVerified; }

    /**
     * Get the DNS TXT record name: selector._domainkey.domain
     */
    public String getDnsRecordName() {
        return selector + "._domainkey." + domain;
    }

    /**
     * Check if this key is active and verified.
     */
    public boolean isActiveAndVerified() {
        return "ACTIVE".equals(status) && dnsVerified;
    }

    @Override
    public String toString() {
        return String.format("DkimKey[%s._domainkey.%s on %s, status=%s]",
                selector, domain, serverName, status);
    }

    // ==================== RevisionInfo ====================

    @Override public String getLastModifiedBy() { return lastModifiedBy; }
    @Override public void setLastModifiedBy(String lastModifiedBy) { this.lastModifiedBy = lastModifiedBy; }

    @Override public Instant getLastModifiedAt() { return lastModifiedAt; }
    @Override public void setLastModifiedAt(Instant lastModifiedAt) { this.lastModifiedAt = lastModifiedAt; }

    @Override public long getRevision() { return revision; }
    @Override public void setRevision(long revision) { this.revision = revision; }
}
