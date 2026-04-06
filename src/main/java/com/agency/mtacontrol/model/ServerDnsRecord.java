package com.agency.mtacontrol.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.Instant;
import java.util.UUID;

/**
 * Persistent DNS record assignment for a server/IP.
 * Links servers to their current PTR hostnames, SPF groups, and DKIM selectors.
 * Stored in the Vault for cross-session persistence.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class ServerDnsRecord {

    public enum DnsRecordStatus {
        ACTIVE,     // Record is live and verified
        PENDING,    // Record was created but not yet verified
        STALE,      // IP was released, record may be outdated
        REMOVED     // Record was explicitly removed
    }

    private String id;
    private String serverId;
    private String serverName;
    private String publicIp;
    private String privateIp;

    // PTR / RDNS
    private String ptrHostname;     // e.g., "mail-42.example.dedyn.io"
    private String ptrDomain;       // e.g., "example.dedyn.io"
    private String ptrPattern;      // e.g., "mail-{ip_last}"
    private String rdnsGroupName;   // e.g., "ABS"
    private String rdnsDnsProvider; // e.g., "Cloudflare", "DeSec"

    // SPF
    private String spfSubdomain;    // e.g., "nobleyuwatmarusar"
    private String spfDomain;       // e.g., "commerza.it.com"
    private String spfGroupName;    // e.g., "ABS"
    private String spfPolicy;       // e.g., "~all"
    private String dmarcPolicy;     // e.g., "none"

    // DKIM
    private String dkimKeyId;       // links to DkimKeyRecord.id
    private String dkimSelector;    // e.g., "mail"
    private String dkimDomain;      // e.g., "example.com"

    // Metadata
    private Instant createdAt;
    private Instant lastUpdatedAt;
    private String createdByOperation; // renewal history ID
    private DnsRecordStatus status;

    public ServerDnsRecord() {
        this.id = UUID.randomUUID().toString();
        this.createdAt = Instant.now();
        this.lastUpdatedAt = Instant.now();
        this.status = DnsRecordStatus.ACTIVE;
    }

    public ServerDnsRecord(String serverId, String serverName, String publicIp, String privateIp) {
        this();
        this.serverId = serverId;
        this.serverName = serverName;
        this.publicIp = publicIp;
        this.privateIp = privateIp;
    }

    // Getters and Setters

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getServerId() { return serverId; }
    public void setServerId(String serverId) { this.serverId = serverId; }

    public String getServerName() { return serverName; }
    public void setServerName(String serverName) { this.serverName = serverName; }

    public String getPublicIp() { return publicIp; }
    public void setPublicIp(String publicIp) { this.publicIp = publicIp; }

    public String getPrivateIp() { return privateIp; }
    public void setPrivateIp(String privateIp) { this.privateIp = privateIp; }

    public String getPtrHostname() { return ptrHostname; }
    public void setPtrHostname(String ptrHostname) { this.ptrHostname = ptrHostname; }

    public String getPtrDomain() { return ptrDomain; }
    public void setPtrDomain(String ptrDomain) { this.ptrDomain = ptrDomain; }

    public String getPtrPattern() { return ptrPattern; }
    public void setPtrPattern(String ptrPattern) { this.ptrPattern = ptrPattern; }

    public String getRdnsGroupName() { return rdnsGroupName; }
    public void setRdnsGroupName(String rdnsGroupName) { this.rdnsGroupName = rdnsGroupName; }

    public String getRdnsDnsProvider() { return rdnsDnsProvider; }
    public void setRdnsDnsProvider(String rdnsDnsProvider) { this.rdnsDnsProvider = rdnsDnsProvider; }

    public String getSpfSubdomain() { return spfSubdomain; }
    public void setSpfSubdomain(String spfSubdomain) { this.spfSubdomain = spfSubdomain; }

    public String getSpfDomain() { return spfDomain; }
    public void setSpfDomain(String spfDomain) { this.spfDomain = spfDomain; }

    public String getSpfGroupName() { return spfGroupName; }
    public void setSpfGroupName(String spfGroupName) { this.spfGroupName = spfGroupName; }

    public String getSpfPolicy() { return spfPolicy; }
    public void setSpfPolicy(String spfPolicy) { this.spfPolicy = spfPolicy; }

    public String getDmarcPolicy() { return dmarcPolicy; }
    public void setDmarcPolicy(String dmarcPolicy) { this.dmarcPolicy = dmarcPolicy; }

    public String getDkimKeyId() { return dkimKeyId; }
    public void setDkimKeyId(String dkimKeyId) { this.dkimKeyId = dkimKeyId; }

    public String getDkimSelector() { return dkimSelector; }
    public void setDkimSelector(String dkimSelector) { this.dkimSelector = dkimSelector; }

    public String getDkimDomain() { return dkimDomain; }
    public void setDkimDomain(String dkimDomain) { this.dkimDomain = dkimDomain; }

    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }

    public Instant getLastUpdatedAt() { return lastUpdatedAt; }
    public void setLastUpdatedAt(Instant lastUpdatedAt) { this.lastUpdatedAt = lastUpdatedAt; }

    public String getCreatedByOperation() { return createdByOperation; }
    public void setCreatedByOperation(String createdByOperation) { this.createdByOperation = createdByOperation; }

    public DnsRecordStatus getStatus() { return status != null ? status : DnsRecordStatus.ACTIVE; }
    public void setStatus(DnsRecordStatus status) { this.status = status; }

    public boolean hasPtr() { return ptrHostname != null && !ptrHostname.isBlank(); }
    public boolean hasSpf() { return spfSubdomain != null && !spfSubdomain.isBlank(); }
    public boolean hasDkim() { return dkimKeyId != null && !dkimKeyId.isBlank(); }

    @Override
    public String toString() {
        return serverName + " (" + publicIp + ") - PTR: " + (ptrHostname != null ? ptrHostname : "none") +
               " | SPF: " + (spfGroupName != null ? spfGroupName : "none");
    }
}
