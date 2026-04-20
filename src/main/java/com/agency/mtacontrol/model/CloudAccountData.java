package com.agency.mtacontrol.model;

import com.agency.mtacontrol.service.cloud.CloudAccount;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import software.amazon.awssdk.regions.Region;

import java.util.List;

/**
 * Serializable DTO for persisting cloud account configuration in the encrypted vault.
 * Converts to/from the runtime CloudAccount object.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class CloudAccountData implements RevisionInfo {

    private String id;
    private String alias;
    private String provider;       // "AWS", "AZURE", "GCP"
    private String lastModifiedBy;
    private java.time.Instant lastModifiedAt;
    private long revision = 0;
    private String accountId;
    private String region;         // AWS region string (e.g., "eu-west-1")
    private String roleArn;
    private String mfaSerialNumber;
    private String externalId;
    private String awsProfile;
    private int sessionDurationMinutes = 60;
    @JsonProperty("isDefault")
    private boolean isDefault;

    // Credential mode: "profile" or "vault"
    private String credentialMode = "profile";
    private String vaultAccessKeyId;
    private String vaultSecretAccessKey;

    // Multi-role support
    private List<RoleConfig> roles;
    private String activeRoleId;

    // Azure-specific
    private String azureTenantId;
    private String azureClientId;
    private String azureSubscriptionId;
    private String azureRegion;
    private String azureResourceGroup;
    private String azureAuthMethod;

    public CloudAccountData() {
    }

    /**
     * Create a DTO from a runtime CloudAccount.
     */
    public static CloudAccountData fromCloudAccount(CloudAccount account) {
        CloudAccountData data = new CloudAccountData();
        data.id = account.getId();
        data.alias = account.getAlias();
        data.provider = account.getProvider().name();
        data.accountId = account.getAccountId();
        data.region = account.getRegion() != null ? account.getRegion().id() : null;
        data.roleArn = account.getRoleArn();
        data.mfaSerialNumber = account.getMfaSerialNumber();
        data.externalId = account.getExternalId();
        data.awsProfile = account.getAwsProfile();
        data.sessionDurationMinutes = account.getSessionDurationMinutes();
        data.isDefault = account.isDefault();
        data.azureTenantId = account.getAzureTenantId();
        data.azureClientId = account.getAzureClientId();
        data.azureSubscriptionId = account.getAzureSubscriptionId();
        data.azureRegion = account.getAzureRegion();
        data.azureResourceGroup = account.getAzureResourceGroup();
        data.azureAuthMethod = account.getAzureAuthMethod();
        data.credentialMode = account.getCredentialMode();
        data.vaultAccessKeyId = account.getVaultAccessKeyId();
        data.vaultSecretAccessKey = account.getVaultSecretAccessKey();
        data.roles = account.getRoles();
        data.activeRoleId = account.getActiveRoleId();
        return data;
    }

    /**
     * Convert this DTO to a runtime CloudAccount.
     */
    public CloudAccount toCloudAccount() {
        CloudAccount account = new CloudAccount();
        if (id != null) {
            account.setId(id);
        }
        account.setAlias(alias);
        account.setProvider(provider != null ? CloudAccount.Provider.valueOf(provider) : CloudAccount.Provider.AWS);
        account.setAccountId(accountId);
        if (region != null) {
            account.setRegion(Region.of(region));
        }
        account.setRoleArn(roleArn);
        account.setMfaSerialNumber(mfaSerialNumber);
        account.setExternalId(externalId);
        account.setAwsProfile(awsProfile);
        account.setSessionDurationMinutes(sessionDurationMinutes);
        account.setDefault(isDefault);
        account.setAzureTenantId(azureTenantId);
        account.setAzureClientId(azureClientId);
        account.setAzureSubscriptionId(azureSubscriptionId);
        account.setAzureRegion(azureRegion);
        account.setAzureResourceGroup(azureResourceGroup);
        account.setAzureAuthMethod(azureAuthMethod);
        account.setCredentialMode(credentialMode);
        account.setVaultAccessKeyId(vaultAccessKeyId);
        account.setVaultSecretAccessKey(vaultSecretAccessKey);
        if (roles != null) account.setRoles(roles);
        if (activeRoleId != null) account.setActiveRoleId(activeRoleId);
        account.migrateToMultiRole();
        return account;
    }

    // Getters and Setters

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getAlias() { return alias; }
    public void setAlias(String alias) { this.alias = alias; }

    public String getProvider() { return provider; }
    public void setProvider(String provider) { this.provider = provider; }

    public String getAccountId() { return accountId; }
    public void setAccountId(String accountId) { this.accountId = accountId; }

    public String getRegion() { return region; }
    public void setRegion(String region) { this.region = region; }

    public String getRoleArn() { return roleArn; }
    public void setRoleArn(String roleArn) { this.roleArn = roleArn; }

    public String getMfaSerialNumber() { return mfaSerialNumber; }
    public void setMfaSerialNumber(String mfaSerialNumber) { this.mfaSerialNumber = mfaSerialNumber; }

    public String getExternalId() { return externalId; }
    public void setExternalId(String externalId) { this.externalId = externalId; }

    public String getAwsProfile() { return awsProfile; }
    public void setAwsProfile(String awsProfile) { this.awsProfile = awsProfile; }

    public int getSessionDurationMinutes() { return sessionDurationMinutes; }
    public void setSessionDurationMinutes(int sessionDurationMinutes) { this.sessionDurationMinutes = sessionDurationMinutes; }

    @JsonProperty("isDefault")
    public boolean isDefault() { return isDefault; }
    @JsonProperty("isDefault")
    public void setDefault(boolean isDefault) { this.isDefault = isDefault; }

    public String getAzureTenantId() { return azureTenantId; }
    public void setAzureTenantId(String azureTenantId) { this.azureTenantId = azureTenantId; }

    public String getAzureClientId() { return azureClientId; }
    public void setAzureClientId(String azureClientId) { this.azureClientId = azureClientId; }

    public String getAzureSubscriptionId() { return azureSubscriptionId; }
    public void setAzureSubscriptionId(String azureSubscriptionId) { this.azureSubscriptionId = azureSubscriptionId; }

    public String getAzureRegion() { return azureRegion; }
    public void setAzureRegion(String azureRegion) { this.azureRegion = azureRegion; }

    public String getAzureResourceGroup() { return azureResourceGroup; }
    public void setAzureResourceGroup(String azureResourceGroup) { this.azureResourceGroup = azureResourceGroup; }

    public String getAzureAuthMethod() { return azureAuthMethod; }
    public void setAzureAuthMethod(String azureAuthMethod) { this.azureAuthMethod = azureAuthMethod; }

    public String getCredentialMode() { return credentialMode; }
    public void setCredentialMode(String credentialMode) { this.credentialMode = credentialMode; }

    public String getVaultAccessKeyId() { return vaultAccessKeyId; }
    public void setVaultAccessKeyId(String vaultAccessKeyId) { this.vaultAccessKeyId = vaultAccessKeyId; }

    public String getVaultSecretAccessKey() { return vaultSecretAccessKey; }
    public void setVaultSecretAccessKey(String vaultSecretAccessKey) { this.vaultSecretAccessKey = vaultSecretAccessKey; }

    public List<RoleConfig> getRoles() { return roles; }
    public void setRoles(List<RoleConfig> roles) { this.roles = roles; }

    public String getActiveRoleId() { return activeRoleId; }
    public void setActiveRoleId(String activeRoleId) { this.activeRoleId = activeRoleId; }

    // ==================== RevisionInfo ====================

    @Override public String getLastModifiedBy() { return lastModifiedBy; }
    @Override public void setLastModifiedBy(String lastModifiedBy) { this.lastModifiedBy = lastModifiedBy; }

    @Override public java.time.Instant getLastModifiedAt() { return lastModifiedAt; }
    @Override public void setLastModifiedAt(java.time.Instant lastModifiedAt) { this.lastModifiedAt = lastModifiedAt; }

    @Override public long getRevision() { return revision; }
    @Override public void setRevision(long revision) { this.revision = revision; }
}
