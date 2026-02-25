package com.agency.mtacontrol.service.cloud;

import software.amazon.awssdk.regions.Region;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Represents a cloud account configuration.
 * Supports AWS accounts with potential for Azure/GCP in the future.
 */
public class CloudAccount {

    public enum Provider {
        AWS("Amazon Web Services", "#FF9900"),
        AZURE("Microsoft Azure", "#0078D4"),
        GCP("Google Cloud Platform", "#4285F4");

        private final String displayName;
        private final String color;

        Provider(String displayName, String color) {
            this.displayName = displayName;
            this.color = color;
        }

        public String getDisplayName() {
            return displayName;
        }

        public String getColor() {
            return color;
        }
    }

    private String id;
    private String alias;           // User-friendly name (e.g., "Production", "Staging")
    private Provider provider;
    private String accountId;       // AWS Account ID or Azure Subscription ID
    private Region region;          // AWS Region (null for Azure, use azureRegion)
    private String roleArn;
    private String mfaSerialNumber;
    private String externalId;
    private String awsProfile;
    private int sessionDurationMinutes = 60;
    private boolean isDefault;

    // Credential mode: "profile" or "vault"
    private String credentialMode = "profile";
    private String vaultAccessKeyId;
    private String vaultSecretAccessKey;
    private Instant lastUsed;

    // Azure-specific fields
    private String azureTenantId;       // Azure AD Tenant ID
    private String azureClientId;       // Azure Service Principal Client ID
    private String azureSubscriptionId; // Azure Subscription ID
    private String azureRegion;         // Azure Region (e.g., "eastus", "westeurope")
    private String azureResourceGroup;  // Default Resource Group for operations
    private String azureAuthMethod;     // Auth method: SERVICE_PRINCIPAL, DEVICE_CODE, INTERACTIVE_BROWSER, AZURE_CLI

    public CloudAccount() {
        this.id = UUID.randomUUID().toString();
        this.provider = Provider.AWS;
        this.region = Region.EU_WEST_1;
        this.awsProfile = "default";
        this.isDefault = false;
    }

    public CloudAccount(String alias, Provider provider) {
        this();
        this.alias = alias;
        this.provider = provider;
    }

    // Getters and Setters

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getAlias() {
        return alias;
    }

    public void setAlias(String alias) {
        this.alias = alias;
    }

    public Provider getProvider() {
        return provider;
    }

    public void setProvider(Provider provider) {
        this.provider = provider;
    }

    public String getAccountId() {
        return accountId;
    }

    public void setAccountId(String accountId) {
        this.accountId = accountId;
    }

    public Region getRegion() {
        return region;
    }

    public void setRegion(Region region) {
        this.region = region;
    }

    public String getRoleArn() {
        return roleArn;
    }

    public void setRoleArn(String roleArn) {
        this.roleArn = roleArn;
    }

    public String getMfaSerialNumber() {
        return mfaSerialNumber;
    }

    public void setMfaSerialNumber(String mfaSerialNumber) {
        this.mfaSerialNumber = mfaSerialNumber;
    }

    public String getExternalId() {
        return externalId;
    }

    public void setExternalId(String externalId) {
        this.externalId = externalId;
    }

    public String getAwsProfile() {
        return awsProfile;
    }

    public void setAwsProfile(String awsProfile) {
        this.awsProfile = awsProfile;
    }

    public int getSessionDurationMinutes() {
        return sessionDurationMinutes;
    }

    public void setSessionDurationMinutes(int sessionDurationMinutes) {
        this.sessionDurationMinutes = sessionDurationMinutes;
    }

    public boolean isDefault() {
        return isDefault;
    }

    public void setDefault(boolean isDefault) {
        this.isDefault = isDefault;
    }

    public String getCredentialMode() {
        return credentialMode;
    }

    public void setCredentialMode(String credentialMode) {
        this.credentialMode = credentialMode;
    }

    public String getVaultAccessKeyId() {
        return vaultAccessKeyId;
    }

    public void setVaultAccessKeyId(String vaultAccessKeyId) {
        this.vaultAccessKeyId = vaultAccessKeyId;
    }

    public String getVaultSecretAccessKey() {
        return vaultSecretAccessKey;
    }

    public void setVaultSecretAccessKey(String vaultSecretAccessKey) {
        this.vaultSecretAccessKey = vaultSecretAccessKey;
    }

    public boolean isVaultCredentialMode() {
        return "vault".equals(credentialMode);
    }

    public Instant getLastUsed() {
        return lastUsed;
    }

    public void setLastUsed(Instant lastUsed) {
        this.lastUsed = lastUsed;
    }

    // Azure-specific getters and setters

    public String getAzureTenantId() {
        return azureTenantId;
    }

    public void setAzureTenantId(String azureTenantId) {
        this.azureTenantId = azureTenantId;
    }

    public String getAzureClientId() {
        return azureClientId;
    }

    public void setAzureClientId(String azureClientId) {
        this.azureClientId = azureClientId;
    }

    public String getAzureSubscriptionId() {
        return azureSubscriptionId;
    }

    public void setAzureSubscriptionId(String azureSubscriptionId) {
        this.azureSubscriptionId = azureSubscriptionId;
    }

    public String getAzureRegion() {
        return azureRegion;
    }

    public void setAzureRegion(String azureRegion) {
        this.azureRegion = azureRegion;
    }

    public String getAzureResourceGroup() {
        return azureResourceGroup;
    }

    public void setAzureResourceGroup(String azureResourceGroup) {
        this.azureResourceGroup = azureResourceGroup;
    }

    public String getAzureAuthMethod() {
        return azureAuthMethod;
    }

    public void setAzureAuthMethod(String azureAuthMethod) {
        this.azureAuthMethod = azureAuthMethod;
    }

    public boolean isConfigured() {
        if (provider == Provider.AWS) {
            return roleArn != null && !roleArn.isBlank();
        } else if (provider == Provider.AZURE) {
            // For Azure, subscription ID is always required
            // Tenant ID is required for most auth methods except Azure CLI
            if (azureSubscriptionId == null || azureSubscriptionId.isBlank()) {
                return false;
            }
            // Azure CLI auth only needs subscription ID
            if ("AZURE_CLI".equals(azureAuthMethod)) {
                return true;
            }
            // Other methods need at least tenant ID
            return azureTenantId != null && !azureTenantId.isBlank();
        }
        return false;
    }

    /**
     * Gets a display string for the account.
     */
    public String getDisplayName() {
        if (alias != null && !alias.isBlank()) {
            return alias;
        }
        if (accountId != null && !accountId.isBlank()) {
            return maskAccountId(accountId);
        }
        return "Unconfigured Account";
    }

    /**
     * Gets a short description of the account.
     */
    public String getDescription() {
        StringBuilder sb = new StringBuilder();
        sb.append(provider.getDisplayName());
        if (provider == Provider.AWS && region != null) {
            sb.append(" • ").append(region.id());
        } else if (provider == Provider.AZURE && azureRegion != null) {
            sb.append(" • ").append(azureRegion);
        }
        return sb.toString();
    }

    /**
     * Gets the region string regardless of provider.
     */
    public String getRegionString() {
        if (provider == Provider.AWS && region != null) {
            return region.id();
        } else if (provider == Provider.AZURE && azureRegion != null) {
            return azureRegion;
        }
        return null;
    }

    private String maskAccountId(String accountId) {
        if (accountId == null || accountId.length() < 4) {
            return "****";
        }
        return "****" + accountId.substring(accountId.length() - 4);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        CloudAccount that = (CloudAccount) o;
        return Objects.equals(id, that.id);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id);
    }

    @Override
    public String toString() {
        return "CloudAccount{" +
                "id='" + id + '\'' +
                ", alias='" + alias + '\'' +
                ", provider=" + provider +
                ", region=" + region +
                ", isDefault=" + isDefault +
                '}';
    }
}
