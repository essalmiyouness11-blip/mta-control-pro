package com.agency.mtacontrol.service.cloud.common;

import com.agency.mtacontrol.service.cloud.CloudAccount;

/**
 * Unified model for secondary/additional private IP addresses.
 * Maps to AWS Secondary Private IP or Azure Secondary IP Configuration.
 */
public class CloudSecondaryIP {

    private final CloudAccount.Provider provider;
    private String privateIp;
    private String publicIp;            // Associated public IP (if any)
    private String serverId;
    private String networkInterfaceId;  // AWS: ENI ID, Azure: NIC ID
    private String ipConfigurationId;   // Azure: IP Configuration resource ID
    private String allocationId;        // AWS: Elastic IP allocation ID (if associated)
    private boolean isPrimary;
    private boolean hasPublicIp;

    public CloudSecondaryIP(CloudAccount.Provider provider) {
        this.provider = provider;
    }

    // Builder pattern
    public CloudSecondaryIP withPrivateIp(String privateIp) {
        this.privateIp = privateIp;
        return this;
    }

    public CloudSecondaryIP withPublicIp(String publicIp) {
        this.publicIp = publicIp;
        this.hasPublicIp = publicIp != null && !publicIp.isBlank();
        return this;
    }

    public CloudSecondaryIP withServerId(String serverId) {
        this.serverId = serverId;
        return this;
    }

    public CloudSecondaryIP withNetworkInterfaceId(String networkInterfaceId) {
        this.networkInterfaceId = networkInterfaceId;
        return this;
    }

    public CloudSecondaryIP withIpConfigurationId(String ipConfigurationId) {
        this.ipConfigurationId = ipConfigurationId;
        return this;
    }

    public CloudSecondaryIP withAllocationId(String allocationId) {
        this.allocationId = allocationId;
        return this;
    }

    public CloudSecondaryIP withPrimary(boolean isPrimary) {
        this.isPrimary = isPrimary;
        return this;
    }

    // Getters
    public CloudAccount.Provider getProvider() {
        return provider;
    }

    public String getPrivateIp() {
        return privateIp;
    }

    public String getPublicIp() {
        return publicIp;
    }

    public String getServerId() {
        return serverId;
    }

    public String getNetworkInterfaceId() {
        return networkInterfaceId;
    }

    public String getIpConfigurationId() {
        return ipConfigurationId;
    }

    public String getAllocationId() {
        return allocationId;
    }

    public boolean isPrimary() {
        return isPrimary;
    }

    public boolean hasPublicIp() {
        return hasPublicIp;
    }

    @Override
    public String toString() {
        return "CloudSecondaryIP{" +
                "provider=" + provider +
                ", privateIp='" + privateIp + '\'' +
                ", publicIp='" + publicIp + '\'' +
                ", isPrimary=" + isPrimary +
                '}';
    }
}
