package com.agency.mtacontrol.service.cloud.common;

import com.agency.mtacontrol.service.cloud.CloudAccount;

import java.util.HashMap;
import java.util.Map;

/**
 * Configuration for creating a new server/VM.
 * Supports both AWS EC2 and Azure VM creation parameters.
 */
public class ServerCreationConfig {

    public enum PurchaseType {
        ON_DEMAND("On-Demand"),
        SPOT("Spot");

        private final String displayName;
        PurchaseType(String displayName) { this.displayName = displayName; }
        public String getDisplayName() { return displayName; }
    }

    // Common fields
    private String name;
    private String region;
    private String instanceType;  // AWS instance type or Azure VM size
    private String imageId;       // AWS AMI ID or Azure image reference

    // Network configuration
    private String subnetId;
    private String securityGroupId;
    private boolean assignPublicIp = false;

    // Azure-specific fields
    private String resourceGroup;
    private String virtualNetworkName;
    private String adminUsername;
    private String adminPassword;
    private String sshPublicKey;

    // AWS-specific fields
    private String keyPairName;
    private String iamInstanceProfile;
    private PurchaseType purchaseType = PurchaseType.ON_DEMAND;
    private String spotMaxPrice;  // Max price per hour for Spot (e.g., "0.05"), null = market price
    private int instanceCount = 1;

    // Storage
    private int rootVolumeSizeGb = 30;
    private String rootVolumeType = "gp3";  // AWS: gp3, Azure: Premium_LRS

    // Tags
    private Map<String, String> tags = new HashMap<>();

    // Provider hint
    private CloudAccount.Provider provider;

    public ServerCreationConfig() {
    }

    // ==================== Builder Pattern ====================

    public static ServerCreationConfig builder() {
        return new ServerCreationConfig();
    }

    public ServerCreationConfig withName(String name) {
        this.name = name;
        return this;
    }

    public ServerCreationConfig withRegion(String region) {
        this.region = region;
        return this;
    }

    public ServerCreationConfig withInstanceType(String instanceType) {
        this.instanceType = instanceType;
        return this;
    }

    public ServerCreationConfig withImageId(String imageId) {
        this.imageId = imageId;
        return this;
    }

    public ServerCreationConfig withSubnetId(String subnetId) {
        this.subnetId = subnetId;
        return this;
    }

    public ServerCreationConfig withSecurityGroupId(String securityGroupId) {
        this.securityGroupId = securityGroupId;
        return this;
    }

    public ServerCreationConfig withAssignPublicIp(boolean assignPublicIp) {
        this.assignPublicIp = assignPublicIp;
        return this;
    }

    public ServerCreationConfig withResourceGroup(String resourceGroup) {
        this.resourceGroup = resourceGroup;
        return this;
    }

    public ServerCreationConfig withVirtualNetworkName(String virtualNetworkName) {
        this.virtualNetworkName = virtualNetworkName;
        return this;
    }

    public ServerCreationConfig withAdminUsername(String adminUsername) {
        this.adminUsername = adminUsername;
        return this;
    }

    public ServerCreationConfig withAdminPassword(String adminPassword) {
        this.adminPassword = adminPassword;
        return this;
    }

    public ServerCreationConfig withSshPublicKey(String sshPublicKey) {
        this.sshPublicKey = sshPublicKey;
        return this;
    }

    public ServerCreationConfig withKeyPairName(String keyPairName) {
        this.keyPairName = keyPairName;
        return this;
    }

    public ServerCreationConfig withIamInstanceProfile(String iamInstanceProfile) {
        this.iamInstanceProfile = iamInstanceProfile;
        return this;
    }

    public ServerCreationConfig withPurchaseType(PurchaseType purchaseType) {
        this.purchaseType = purchaseType;
        return this;
    }

    public ServerCreationConfig withSpotMaxPrice(String spotMaxPrice) {
        this.spotMaxPrice = spotMaxPrice;
        return this;
    }

    public ServerCreationConfig withInstanceCount(int instanceCount) {
        this.instanceCount = Math.max(1, Math.min(instanceCount, 50));
        return this;
    }

    public ServerCreationConfig withRootVolumeSizeGb(int rootVolumeSizeGb) {
        this.rootVolumeSizeGb = rootVolumeSizeGb;
        return this;
    }

    public ServerCreationConfig withRootVolumeType(String rootVolumeType) {
        this.rootVolumeType = rootVolumeType;
        return this;
    }

    public ServerCreationConfig withTag(String key, String value) {
        this.tags.put(key, value);
        return this;
    }

    public ServerCreationConfig withTags(Map<String, String> tags) {
        this.tags.putAll(tags);
        return this;
    }

    public ServerCreationConfig withProvider(CloudAccount.Provider provider) {
        this.provider = provider;
        return this;
    }

    // ==================== Getters ====================

    public String getName() {
        return name;
    }

    public String getRegion() {
        return region;
    }

    public String getInstanceType() {
        return instanceType;
    }

    public String getImageId() {
        return imageId;
    }

    public String getSubnetId() {
        return subnetId;
    }

    public String getSecurityGroupId() {
        return securityGroupId;
    }

    public boolean isAssignPublicIp() {
        return assignPublicIp;
    }

    public String getResourceGroup() {
        return resourceGroup;
    }

    public String getVirtualNetworkName() {
        return virtualNetworkName;
    }

    public String getAdminUsername() {
        return adminUsername;
    }

    public String getAdminPassword() {
        return adminPassword;
    }

    public String getSshPublicKey() {
        return sshPublicKey;
    }

    public String getKeyPairName() {
        return keyPairName;
    }

    public String getIamInstanceProfile() {
        return iamInstanceProfile;
    }

    public PurchaseType getPurchaseType() {
        return purchaseType;
    }

    public String getSpotMaxPrice() {
        return spotMaxPrice;
    }

    public int getInstanceCount() {
        return instanceCount;
    }

    public int getRootVolumeSizeGb() {
        return rootVolumeSizeGb;
    }

    public String getRootVolumeType() {
        return rootVolumeType;
    }

    public Map<String, String> getTags() {
        return tags;
    }

    public CloudAccount.Provider getProvider() {
        return provider;
    }

    // ==================== Setters ====================

    public void setName(String name) {
        this.name = name;
    }

    public void setRegion(String region) {
        this.region = region;
    }

    public void setInstanceType(String instanceType) {
        this.instanceType = instanceType;
    }

    public void setImageId(String imageId) {
        this.imageId = imageId;
    }

    public void setSubnetId(String subnetId) {
        this.subnetId = subnetId;
    }

    public void setSecurityGroupId(String securityGroupId) {
        this.securityGroupId = securityGroupId;
    }

    public void setAssignPublicIp(boolean assignPublicIp) {
        this.assignPublicIp = assignPublicIp;
    }

    public void setResourceGroup(String resourceGroup) {
        this.resourceGroup = resourceGroup;
    }

    public void setVirtualNetworkName(String virtualNetworkName) {
        this.virtualNetworkName = virtualNetworkName;
    }

    public void setAdminUsername(String adminUsername) {
        this.adminUsername = adminUsername;
    }

    public void setAdminPassword(String adminPassword) {
        this.adminPassword = adminPassword;
    }

    public void setSshPublicKey(String sshPublicKey) {
        this.sshPublicKey = sshPublicKey;
    }

    public void setKeyPairName(String keyPairName) {
        this.keyPairName = keyPairName;
    }

    public void setIamInstanceProfile(String iamInstanceProfile) {
        this.iamInstanceProfile = iamInstanceProfile;
    }

    public void setPurchaseType(PurchaseType purchaseType) {
        this.purchaseType = purchaseType;
    }

    public void setSpotMaxPrice(String spotMaxPrice) {
        this.spotMaxPrice = spotMaxPrice;
    }

    public void setInstanceCount(int instanceCount) {
        this.instanceCount = instanceCount;
    }

    public void setRootVolumeSizeGb(int rootVolumeSizeGb) {
        this.rootVolumeSizeGb = rootVolumeSizeGb;
    }

    public void setRootVolumeType(String rootVolumeType) {
        this.rootVolumeType = rootVolumeType;
    }

    public void setTags(Map<String, String> tags) {
        this.tags = tags;
    }

    public void setProvider(CloudAccount.Provider provider) {
        this.provider = provider;
    }

    // ==================== Validation ====================

    /**
     * Validate that required fields are set for the given provider.
     */
    public void validate() {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Server name is required");
        }
        if (instanceType == null || instanceType.isBlank()) {
            throw new IllegalArgumentException("Instance type/VM size is required");
        }
        if (imageId == null || imageId.isBlank()) {
            throw new IllegalArgumentException("Image ID is required");
        }

        if (provider == CloudAccount.Provider.AZURE) {
            if (resourceGroup == null || resourceGroup.isBlank()) {
                throw new IllegalArgumentException("Resource group is required for Azure");
            }
            if (adminUsername == null || adminUsername.isBlank()) {
                throw new IllegalArgumentException("Admin username is required for Azure");
            }
            if ((adminPassword == null || adminPassword.isBlank()) &&
                    (sshPublicKey == null || sshPublicKey.isBlank())) {
                throw new IllegalArgumentException("Either admin password or SSH public key is required for Azure");
            }
        }
    }

    @Override
    public String toString() {
        return "ServerCreationConfig{" +
                "name='" + name + '\'' +
                ", region='" + region + '\'' +
                ", instanceType='" + instanceType + '\'' +
                ", provider=" + provider +
                '}';
    }
}
