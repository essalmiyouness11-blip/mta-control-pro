package com.agency.mtacontrol.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.ArrayList;
import java.util.List;

/**
 * A task group represents a logical collection of servers
 * that share common DNS configuration (for bulk operations).
 *
 * Example: NEXT_Servers group with ABS1-4 sharing oversystematicalnessa.dedyn.io
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class TaskGroup implements RevisionInfo {

    private String name;                        // e.g., "NEXT_Servers"
    private String cloudAccountId;              // null = shared/global (backward compatible)
    private List<String> serverLabels;          // e.g., ["ABS1", "ABS2", "ABS3", "ABS4"]
    private String lastModifiedBy;
    private java.time.Instant lastModifiedAt;
    private long revision = 0;

    // DeSec configuration
    private String desecDomain;                 // e.g., "oversystematicalnessa"
    private String desecTokenEnvVar;            // Environment variable name for token

    // CloudFlare configuration
    private String cloudflareRecordName;        // e.g., "axaadumbrates.yourdomain.com"

    // Reverse DNS
    private String rdnsDomain;                  // e.g., "oversystematicalnessa.dedyn.io"
    private String rdnsHostnamePattern;         // e.g., "{server}.{rdnsDomain}"

    // Statistics (populated during operations)
    private int totalIpsAllocated;
    private int acceptedByDns;
    private int rejectedByDns;
    private String lastOperationStatus;

    public TaskGroup() {
        this.serverLabels = new ArrayList<>();
    }

    public TaskGroup(String name) {
        this();
        this.name = name;
    }

    // Builder-style setters

    public TaskGroup withServers(List<String> servers) {
        this.serverLabels = servers;
        return this;
    }

    public TaskGroup withDesec(String domain, String tokenEnvVar) {
        this.desecDomain = domain;
        this.desecTokenEnvVar = tokenEnvVar;
        return this;
    }

    public TaskGroup withCloudflare(String recordName) {
        this.cloudflareRecordName = recordName;
        return this;
    }

    public TaskGroup withRdns(String domain) {
        this.rdnsDomain = domain;
        return this;
    }

    // Getters and setters

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getCloudAccountId() {
        return cloudAccountId;
    }

    public void setCloudAccountId(String cloudAccountId) {
        this.cloudAccountId = cloudAccountId;
    }

    public List<String> getServerLabels() {
        return serverLabels;
    }

    public void setServerLabels(List<String> serverLabels) {
        this.serverLabels = serverLabels;
    }

    public String getDesecDomain() {
        return desecDomain;
    }

    public void setDesecDomain(String desecDomain) {
        this.desecDomain = desecDomain;
    }

    public String getDesecTokenEnvVar() {
        return desecTokenEnvVar;
    }

    public void setDesecTokenEnvVar(String desecTokenEnvVar) {
        this.desecTokenEnvVar = desecTokenEnvVar;
    }

    public String getCloudflareRecordName() {
        return cloudflareRecordName;
    }

    public void setCloudflareRecordName(String cloudflareRecordName) {
        this.cloudflareRecordName = cloudflareRecordName;
    }

    public String getRdnsDomain() {
        return rdnsDomain;
    }

    public void setRdnsDomain(String rdnsDomain) {
        this.rdnsDomain = rdnsDomain;
    }

    public String getRdnsHostnamePattern() {
        return rdnsHostnamePattern;
    }

    public void setRdnsHostnamePattern(String rdnsHostnamePattern) {
        this.rdnsHostnamePattern = rdnsHostnamePattern;
    }

    public int getTotalIpsAllocated() {
        return totalIpsAllocated;
    }

    public void setTotalIpsAllocated(int totalIpsAllocated) {
        this.totalIpsAllocated = totalIpsAllocated;
    }

    public int getAcceptedByDns() {
        return acceptedByDns;
    }

    public void setAcceptedByDns(int acceptedByDns) {
        this.acceptedByDns = acceptedByDns;
    }

    public int getRejectedByDns() {
        return rejectedByDns;
    }

    public void setRejectedByDns(int rejectedByDns) {
        this.rejectedByDns = rejectedByDns;
    }

    public String getLastOperationStatus() {
        return lastOperationStatus;
    }

    public void setLastOperationStatus(String lastOperationStatus) {
        this.lastOperationStatus = lastOperationStatus;
    }

    /**
     * Returns the full DeSec domain with .dedyn.io suffix.
     */
    public String getFullDesecDomain() {
        return desecDomain + ".dedyn.io";
    }

    /**
     * Returns server count in this group.
     */
    public int getServerCount() {
        return serverLabels != null ? serverLabels.size() : 0;
    }

    @Override
    public String toString() {
        return "TaskGroup{" +
                "name='" + name + '\'' +
                ", servers=" + serverLabels.size() +
                ", desec='" + desecDomain + '\'' +
                '}';
    }

    // ==================== RevisionInfo ====================

    @Override public String getLastModifiedBy() { return lastModifiedBy; }
    @Override public void setLastModifiedBy(String lastModifiedBy) { this.lastModifiedBy = lastModifiedBy; }

    @Override public java.time.Instant getLastModifiedAt() { return lastModifiedAt; }
    @Override public void setLastModifiedAt(java.time.Instant lastModifiedAt) { this.lastModifiedAt = lastModifiedAt; }

    @Override public long getRevision() { return revision; }
    @Override public void setRevision(long revision) { this.revision = revision; }
}
