package com.agency.mtacontrol.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Represents an IP allocation (Elastic IP in AWS terms).
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class IpAllocation {

    // AWS identifiers
    private String allocationId;           // e.g., "eipalloc-0c4d03681a8192292"
    private String associationId;          // e.g., "eipassoc-0b327769050f7f089"

    // IP addresses
    private String publicIp;               // e.g., "54.229.53.8"
    private String privateIp;              // e.g., "172.31.32.123"

    // Network interface
    private String networkInterfaceId;     // e.g., "eni-01bdee0c5e20fadf9"

    // Attached instance information
    private String instanceId;             // e.g., "i-0d3e2f5a1b2c3d4e5"
    private String instanceName;           // e.g., "ABS1" - friendly name from tags

    // Reverse DNS
    private String reverseDnsRecord;       // e.g., "barquantine.pitmirkadjusted.dedyn.io"
    private boolean reverseDnsConfigured;

    // Status
    private boolean isPrimary;
    private boolean rblClean;              // Passed spam blacklist check
    private String rblStatus;

    public IpAllocation() {
    }

    public IpAllocation(String publicIp, String privateIp) {
        this.publicIp = publicIp;
        this.privateIp = privateIp;
    }

    // Getters and setters

    public String getAllocationId() {
        return allocationId;
    }

    public void setAllocationId(String allocationId) {
        this.allocationId = allocationId;
    }

    public String getAssociationId() {
        return associationId;
    }

    public void setAssociationId(String associationId) {
        this.associationId = associationId;
    }

    public String getPublicIp() {
        return publicIp;
    }

    public void setPublicIp(String publicIp) {
        this.publicIp = publicIp;
    }

    public String getPrivateIp() {
        return privateIp;
    }

    public void setPrivateIp(String privateIp) {
        this.privateIp = privateIp;
    }

    public String getNetworkInterfaceId() {
        return networkInterfaceId;
    }

    public void setNetworkInterfaceId(String networkInterfaceId) {
        this.networkInterfaceId = networkInterfaceId;
    }

    public String getInstanceId() {
        return instanceId;
    }

    public void setInstanceId(String instanceId) {
        this.instanceId = instanceId;
    }

    public String getInstanceName() {
        return instanceName;
    }

    public void setInstanceName(String instanceName) {
        this.instanceName = instanceName;
    }

    public String getReverseDnsRecord() {
        return reverseDnsRecord;
    }

    public void setReverseDnsRecord(String reverseDnsRecord) {
        this.reverseDnsRecord = reverseDnsRecord;
    }

    public boolean isReverseDnsConfigured() {
        return reverseDnsConfigured;
    }

    public void setReverseDnsConfigured(boolean reverseDnsConfigured) {
        this.reverseDnsConfigured = reverseDnsConfigured;
    }

    public boolean isPrimary() {
        return isPrimary;
    }

    public void setPrimary(boolean primary) {
        isPrimary = primary;
    }

    public boolean isRblClean() {
        return rblClean;
    }

    public void setRblClean(boolean rblClean) {
        this.rblClean = rblClean;
    }

    public String getRblStatus() {
        return rblStatus;
    }

    public void setRblStatus(String rblStatus) {
        this.rblStatus = rblStatus;
    }

    @Override
    public String toString() {
        return "IpAllocation{" +
                "publicIp='" + publicIp + '\'' +
                ", privateIp='" + privateIp + '\'' +
                ", rdns='" + reverseDnsRecord + '\'' +
                '}';
    }
}
