package com.agency.mtacontrol.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Represents a server (EC2 instance or manual VPS).
 * For cloud instances, most data comes from live discovery.
 * For manual VPS, data is stored in the vault.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class Server implements RevisionInfo {

    // Attribution — see RevisionInfo
    private String lastModifiedBy;
    private Instant lastModifiedAt;
    private long revision = 0;

    public enum Status {
        RUNNING,      // Green - all healthy
        PENDING,      // Yellow - starting/configuring
        STOPPED,      // Gray - stopped
        UNREACHABLE,  // Red - SSH failed
        UNKNOWN       // Gray - state unknown
    }

    public enum HealthStatus {
        HEALTHY,          // Green - Cloud, DNS, PMTA all in sync
        NEEDS_ATTENTION,  // Orange - Some records missing
        CRITICAL          // Red - Unreachable or major issues
    }

    // Identity
    private String id;                    // Instance ID or UUID for manual
    private String label;                 // User-friendly name (e.g., "ABS1")
    private String cloudAccountId;        // null = shared/global (backward compatible)
    private CloudProvider provider;

    // Network
    private String primaryPublicIp;
    private String primaryPrivateIp;
    private String publicDnsName;
    private List<IpAllocation> secondaryIps = new ArrayList<>();

    // Cloud-specific (from live discovery)
    private String instanceType;          // e.g., "t2.medium"
    private String availabilityZone;      // e.g., "eu-west-1c"
    private String region;                // e.g., "eu-west-1"
    private Status instanceState;
    private String vpcId;                 // e.g., "vpc-0a1b2c3d"
    private String subnetId;              // e.g., "subnet-0a1b2c3d"
    private String securityGroups;        // Comma-separated list
    private String iamRole;               // IAM instance profile
    private String imageId;               // AMI ID (e.g., "ami-0a1b2c3d")
    private String platform;              // "Linux" or "Windows"
    private String architecture;          // "x86_64" or "arm64"
    private String keyName;               // SSH key pair name
    private Boolean monitoring;           // Detailed CloudWatch monitoring enabled
    private String tenancy;               // "default", "dedicated", or "host"

    // Manual VPS specific (stored in vault)
    private String sshHost;
    private int sshPort = 22;
    private String sshUsername;
    private String sshAuthType;           // "password" or "key"
    // Actual credentials stored separately in vault

    // PMTA Status (from SSH audit)
    private boolean pmtaInstalled;
    private String pmtaVersion;
    private String pmtaConfigPath;
    private Instant lastPmtaCheck;

    // Health
    private HealthStatus healthStatus = HealthStatus.HEALTHY;
    private String healthMessage;
    private Instant lastHealthCheck;

    // Timestamps
    private Instant launchTime;
    private Instant addedAt;

    public Server() {
        this.addedAt = Instant.now();
    }

    // Builder-style setters for fluent API

    public Server withId(String id) {
        this.id = id;
        return this;
    }

    public Server withLabel(String label) {
        this.label = label;
        return this;
    }

    public Server withProvider(CloudProvider provider) {
        this.provider = provider;
        return this;
    }

    // Standard getters and setters

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getLabel() {
        return label;
    }

    public void setLabel(String label) {
        this.label = label;
    }

    public String getCloudAccountId() {
        return cloudAccountId;
    }

    public void setCloudAccountId(String cloudAccountId) {
        this.cloudAccountId = cloudAccountId;
    }

    public CloudProvider getProvider() {
        return provider;
    }

    public void setProvider(CloudProvider provider) {
        this.provider = provider;
    }

    public String getPrimaryPublicIp() {
        return primaryPublicIp;
    }

    public void setPrimaryPublicIp(String primaryPublicIp) {
        this.primaryPublicIp = primaryPublicIp;
    }

    public String getPrimaryPrivateIp() {
        return primaryPrivateIp;
    }

    public void setPrimaryPrivateIp(String primaryPrivateIp) {
        this.primaryPrivateIp = primaryPrivateIp;
    }

    public String getPublicDnsName() {
        return publicDnsName;
    }

    public void setPublicDnsName(String publicDnsName) {
        this.publicDnsName = publicDnsName;
    }

    public List<IpAllocation> getSecondaryIps() {
        return secondaryIps;
    }

    public void setSecondaryIps(List<IpAllocation> secondaryIps) {
        this.secondaryIps = secondaryIps;
    }

    public String getInstanceType() {
        return instanceType;
    }

    public void setInstanceType(String instanceType) {
        this.instanceType = instanceType;
    }

    public String getAvailabilityZone() {
        return availabilityZone;
    }

    public void setAvailabilityZone(String availabilityZone) {
        this.availabilityZone = availabilityZone;
    }

    public String getRegion() {
        return region;
    }

    public void setRegion(String region) {
        this.region = region;
    }

    public Status getInstanceState() {
        return instanceState;
    }

    public void setInstanceState(Status instanceState) {
        this.instanceState = instanceState;
    }

    public String getSshHost() {
        return sshHost;
    }

    public void setSshHost(String sshHost) {
        this.sshHost = sshHost;
    }

    public int getSshPort() {
        return sshPort;
    }

    public void setSshPort(int sshPort) {
        this.sshPort = sshPort;
    }

    public String getSshUsername() {
        return sshUsername;
    }

    public void setSshUsername(String sshUsername) {
        this.sshUsername = sshUsername;
    }

    public String getSshAuthType() {
        return sshAuthType;
    }

    public void setSshAuthType(String sshAuthType) {
        this.sshAuthType = sshAuthType;
    }

    public boolean isPmtaInstalled() {
        return pmtaInstalled;
    }

    public void setPmtaInstalled(boolean pmtaInstalled) {
        this.pmtaInstalled = pmtaInstalled;
    }

    public String getPmtaVersion() {
        return pmtaVersion;
    }

    public void setPmtaVersion(String pmtaVersion) {
        this.pmtaVersion = pmtaVersion;
    }

    public String getPmtaConfigPath() {
        return pmtaConfigPath;
    }

    public void setPmtaConfigPath(String pmtaConfigPath) {
        this.pmtaConfigPath = pmtaConfigPath;
    }

    public Instant getLastPmtaCheck() {
        return lastPmtaCheck;
    }

    public void setLastPmtaCheck(Instant lastPmtaCheck) {
        this.lastPmtaCheck = lastPmtaCheck;
    }

    public HealthStatus getHealthStatus() {
        return healthStatus;
    }

    public void setHealthStatus(HealthStatus healthStatus) {
        this.healthStatus = healthStatus;
    }

    public String getHealthMessage() {
        return healthMessage;
    }

    public void setHealthMessage(String healthMessage) {
        this.healthMessage = healthMessage;
    }

    public Instant getLastHealthCheck() {
        return lastHealthCheck;
    }

    public void setLastHealthCheck(Instant lastHealthCheck) {
        this.lastHealthCheck = lastHealthCheck;
    }

    public Instant getLaunchTime() {
        return launchTime;
    }

    public void setLaunchTime(Instant launchTime) {
        this.launchTime = launchTime;
    }

    public Instant getAddedAt() {
        return addedAt;
    }

    public void setAddedAt(Instant addedAt) {
        this.addedAt = addedAt;
    }

    public String getVpcId() {
        return vpcId;
    }

    public void setVpcId(String vpcId) {
        this.vpcId = vpcId;
    }

    public String getSubnetId() {
        return subnetId;
    }

    public void setSubnetId(String subnetId) {
        this.subnetId = subnetId;
    }

    public String getSecurityGroups() {
        return securityGroups;
    }

    public void setSecurityGroups(String securityGroups) {
        this.securityGroups = securityGroups;
    }

    public String getIamRole() {
        return iamRole;
    }

    public void setIamRole(String iamRole) {
        this.iamRole = iamRole;
    }

    public String getImageId() {
        return imageId;
    }

    public void setImageId(String imageId) {
        this.imageId = imageId;
    }

    public String getPlatform() {
        return platform;
    }

    public void setPlatform(String platform) {
        this.platform = platform;
    }

    public String getArchitecture() {
        return architecture;
    }

    public void setArchitecture(String architecture) {
        this.architecture = architecture;
    }

    public String getKeyName() {
        return keyName;
    }

    public void setKeyName(String keyName) {
        this.keyName = keyName;
    }

    public Boolean getMonitoring() {
        return monitoring;
    }

    public void setMonitoring(Boolean monitoring) {
        this.monitoring = monitoring;
    }

    public String getTenancy() {
        return tenancy;
    }

    public void setTenancy(String tenancy) {
        this.tenancy = tenancy;
    }

    /**
     * Returns total IP count (primary + secondary).
     */
    public int getTotalIpCount() {
        return 1 + (secondaryIps != null ? secondaryIps.size() : 0);
    }

    /**
     * Returns all public IPs for this server (primary + all secondaries).
     * Used for IP-based DNS record lookups in the vault.
     */
    public List<String> getAllPublicIps() {
        List<String> ips = new ArrayList<>();
        if (primaryPublicIp != null && !primaryPublicIp.isBlank()) {
            ips.add(primaryPublicIp);
        }
        if (secondaryIps != null) {
            for (IpAllocation alloc : secondaryIps) {
                if (alloc.getPublicIp() != null && !alloc.getPublicIp().isBlank()) {
                    ips.add(alloc.getPublicIp());
                }
            }
        }
        return ips;
    }

    /**
     * Returns display name (label if set, otherwise ID).
     */
    public String getDisplayName() {
        return label != null && !label.isBlank() ? label : id;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        Server server = (Server) o;
        return Objects.equals(id, server.id);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id);
    }

    @Override
    public String toString() {
        return "Server{" +
                "label='" + label + '\'' +
                ", id='" + id + '\'' +
                ", provider=" + provider +
                ", state=" + instanceState +
                ", ips=" + getTotalIpCount() +
                '}';
    }

    // ==================== RevisionInfo ====================

    @Override public String getLastModifiedBy() { return lastModifiedBy; }
    @Override public void setLastModifiedBy(String lastModifiedBy) { this.lastModifiedBy = lastModifiedBy; }

    @Override public Instant getLastModifiedAt() { return lastModifiedAt; }
    @Override public void setLastModifiedAt(Instant lastModifiedAt) { this.lastModifiedAt = lastModifiedAt; }

    @Override public long getRevision() { return revision; }
    @Override public void setRevision(long revision) { this.revision = revision; }
}
