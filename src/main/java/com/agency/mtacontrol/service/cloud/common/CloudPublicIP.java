package com.agency.mtacontrol.service.cloud.common;

import com.agency.mtacontrol.service.cloud.CloudAccount;

/**
 * Unified model for public IP addresses across cloud providers.
 * Maps to AWS Elastic IP or Azure Public IP Address.
 */
public class CloudPublicIP {

    private final CloudAccount.Provider provider;
    private String allocationId;        // AWS: Allocation ID, Azure: Resource ID
    private String associationId;       // AWS: Association ID, Azure: IP Config ID
    private String publicIp;
    private String privateIp;           // Associated private IP (if any)
    private String serverId;            // Associated server/instance ID
    private String serverName;          // Associated server name
    private String networkInterfaceId;  // AWS: ENI ID, Azure: NIC ID
    private String region;
    private String resourceGroup;       // Azure only
    private String reverseDnsRecord;    // PTR record if configured
    private boolean isAssociated;
    private boolean isPrimary;          // Is this the primary IP of the server

    public CloudPublicIP(CloudAccount.Provider provider) {
        this.provider = provider;
    }

    // Builder pattern for fluent construction
    public CloudPublicIP withAllocationId(String allocationId) {
        this.allocationId = allocationId;
        return this;
    }

    public CloudPublicIP withAssociationId(String associationId) {
        this.associationId = associationId;
        return this;
    }

    public CloudPublicIP withPublicIp(String publicIp) {
        this.publicIp = publicIp;
        return this;
    }

    public CloudPublicIP withPrivateIp(String privateIp) {
        this.privateIp = privateIp;
        return this;
    }

    public CloudPublicIP withServerId(String serverId) {
        this.serverId = serverId;
        return this;
    }

    public CloudPublicIP withServerName(String serverName) {
        this.serverName = serverName;
        return this;
    }

    public CloudPublicIP withNetworkInterfaceId(String networkInterfaceId) {
        this.networkInterfaceId = networkInterfaceId;
        return this;
    }

    public CloudPublicIP withRegion(String region) {
        this.region = region;
        return this;
    }

    public CloudPublicIP withResourceGroup(String resourceGroup) {
        this.resourceGroup = resourceGroup;
        return this;
    }

    public CloudPublicIP withReverseDnsRecord(String reverseDnsRecord) {
        this.reverseDnsRecord = reverseDnsRecord;
        return this;
    }

    public CloudPublicIP withAssociated(boolean isAssociated) {
        this.isAssociated = isAssociated;
        return this;
    }

    public CloudPublicIP withPrimary(boolean isPrimary) {
        this.isPrimary = isPrimary;
        return this;
    }

    // Getters
    public CloudAccount.Provider getProvider() {
        return provider;
    }

    public String getAllocationId() {
        return allocationId;
    }

    public String getAssociationId() {
        return associationId;
    }

    public String getPublicIp() {
        return publicIp;
    }

    public String getPrivateIp() {
        return privateIp;
    }

    public String getServerId() {
        return serverId;
    }

    public String getServerName() {
        return serverName;
    }

    public String getNetworkInterfaceId() {
        return networkInterfaceId;
    }

    public String getRegion() {
        return region;
    }

    public String getResourceGroup() {
        return resourceGroup;
    }

    public String getReverseDnsRecord() {
        return reverseDnsRecord;
    }

    public boolean isAssociated() {
        return isAssociated;
    }

    public boolean isPrimary() {
        return isPrimary;
    }

    public boolean hasReverseDns() {
        return reverseDnsRecord != null && !reverseDnsRecord.isBlank();
    }

    /**
     * Get a display string for the association status.
     */
    public String getAssociationDisplay() {
        if (!isAssociated) {
            return "Not associated";
        }
        if (serverName != null && !serverName.isBlank()) {
            return serverName;
        }
        if (serverId != null) {
            return serverId;
        }
        return "Associated";
    }

    @Override
    public String toString() {
        return "CloudPublicIP{" +
                "provider=" + provider +
                ", publicIp='" + publicIp + '\'' +
                ", serverId='" + serverId + '\'' +
                ", isAssociated=" + isAssociated +
                '}';
    }
}
