package com.agency.mtacontrol.model;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * A user-saved Spot Fleet configuration that captures every wizard step except
 * instance count. Stored per-user in {@code UserWorkspace.spotFleetTemplates};
 * relaunching just needs name + count.
 *
 * <p>Why per-user: templates are personal workflows (your AMI, your subnet, your
 * key pair) — sharing them would be confusing and easy to misuse. Other team
 * members can build their own.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public class SpotFleetTemplate {

    private String name;
    private String description;
    private Instant createdAt = Instant.now();
    private Instant lastUsedAt;

    // === Step 1: Instance Type ===
    private String instanceType;

    // === Step 2: AMI ===
    /** "list" or "manual" — preserves which radio was selected. */
    private String amiSource;
    /** "quickstart" | "myamis" | "community" — which tab inside the catalog the AMI came from. */
    private String amiTab;
    private String amiId;
    private String amiName;        // human-friendly snapshot, for display when AMI still exists
    private String amiArchitecture; // for round-trip display

    // === Step 3: Network ===
    private String vpcId;
    private String subnetId;
    private List<String> securityGroupIds = new ArrayList<>();
    private boolean autoAssignPublicIp = true;
    private String keyName;
    private Integer secondaryPrivateIpCount;

    // === Step 4: Storage ===
    private int volumeSize = 8;
    private String volumeType = "gp3";
    private boolean deleteOnTermination = true;

    // === Step 5: Spot options ===
    private String maxPrice;
    private String requestType = "one-time";
    private String interruptionBehavior = "terminate";
    private String availabilityZone;
    private String iamFleetRole;
    /**
     * How many instances to request by default. The user can still override
     * this on every launch — it's the only thing they ever need to adjust.
     */
    private int instanceCount = 1;

    public SpotFleetTemplate() {}

    // ============ Getters / Setters ============

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }

    public Instant getLastUsedAt() { return lastUsedAt; }
    public void setLastUsedAt(Instant lastUsedAt) { this.lastUsedAt = lastUsedAt; }

    public String getInstanceType() { return instanceType; }
    public void setInstanceType(String s) { this.instanceType = s; }

    public String getAmiSource() { return amiSource; }
    public void setAmiSource(String s) { this.amiSource = s; }

    public String getAmiTab() { return amiTab; }
    public void setAmiTab(String s) { this.amiTab = s; }

    public String getAmiId() { return amiId; }
    public void setAmiId(String s) { this.amiId = s; }

    public String getAmiName() { return amiName; }
    public void setAmiName(String s) { this.amiName = s; }

    public String getAmiArchitecture() { return amiArchitecture; }
    public void setAmiArchitecture(String s) { this.amiArchitecture = s; }

    public String getVpcId() { return vpcId; }
    public void setVpcId(String s) { this.vpcId = s; }

    public String getSubnetId() { return subnetId; }
    public void setSubnetId(String s) { this.subnetId = s; }

    public List<String> getSecurityGroupIds() {
        if (securityGroupIds == null) securityGroupIds = new ArrayList<>();
        return securityGroupIds;
    }
    public void setSecurityGroupIds(List<String> ids) { this.securityGroupIds = ids; }

    public boolean isAutoAssignPublicIp() { return autoAssignPublicIp; }
    public void setAutoAssignPublicIp(boolean b) { this.autoAssignPublicIp = b; }

    public String getKeyName() { return keyName; }
    public void setKeyName(String s) { this.keyName = s; }

    public Integer getSecondaryPrivateIpCount() { return secondaryPrivateIpCount; }
    public void setSecondaryPrivateIpCount(Integer n) { this.secondaryPrivateIpCount = n; }

    public int getVolumeSize() { return volumeSize; }
    public void setVolumeSize(int n) { this.volumeSize = n; }

    public String getVolumeType() { return volumeType; }
    public void setVolumeType(String s) { this.volumeType = s; }

    public boolean isDeleteOnTermination() { return deleteOnTermination; }
    public void setDeleteOnTermination(boolean b) { this.deleteOnTermination = b; }

    public String getMaxPrice() { return maxPrice; }
    public void setMaxPrice(String s) { this.maxPrice = s; }

    public String getRequestType() { return requestType; }
    public void setRequestType(String s) { this.requestType = s; }

    public String getInterruptionBehavior() { return interruptionBehavior; }
    public void setInterruptionBehavior(String s) { this.interruptionBehavior = s; }

    public String getAvailabilityZone() { return availabilityZone; }
    public void setAvailabilityZone(String s) { this.availabilityZone = s; }

    public String getIamFleetRole() { return iamFleetRole; }
    public void setIamFleetRole(String s) { this.iamFleetRole = s; }

    public int getInstanceCount() { return instanceCount; }
    public void setInstanceCount(int n) { this.instanceCount = Math.max(1, n); }

    /** Short one-line summary suitable for dropdown rendering. */
    public String summary() {
        StringBuilder sb = new StringBuilder();
        if (instanceType != null) sb.append(instanceType);
        if (amiName != null && !amiName.isBlank()) sb.append(" · ").append(amiName);
        else if (amiId != null) sb.append(" · ").append(amiId);
        if (subnetId != null && !subnetId.isBlank()) sb.append(" · ").append(subnetId);
        return sb.toString();
    }
}
