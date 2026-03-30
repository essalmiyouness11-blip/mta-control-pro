package com.agency.mtacontrol.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import software.amazon.awssdk.regions.Region;

import java.util.ArrayList;
import java.util.List;

/**
 * AWS IAM Configuration stored in encrypted vault.
 * Contains Role ARN, MFA serial, and session settings.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class AWSConfig {

    private String roleArn;
    private String mfaSerialNumber;
    private String externalId;
    private String region;
    private String awsProfile;
    private int sessionDurationMinutes;

    // Credential mode: "profile" (use ~/.aws/credentials) or "vault" (stored in encrypted vault)
    private String credentialMode = "profile";
    // Encrypted in vault — only present when credentialMode is "vault"
    private String accessKeyId;
    private String secretAccessKey;

    // Multi-role support: list of role configurations per account
    private List<RoleConfig> roles = new ArrayList<>();

    public AWSConfig() {
        this.region = "eu-west-1";
        this.awsProfile = "default";
        this.sessionDurationMinutes = 60;
    }

    // Getters and Setters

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

    public String getRegion() {
        return region;
    }

    public void setRegion(String region) {
        this.region = region;
    }

    public Region getAwsRegion() {
        return Region.of(region != null ? region : "eu-west-1");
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

    public String getCredentialMode() {
        return credentialMode;
    }

    public void setCredentialMode(String credentialMode) {
        this.credentialMode = credentialMode;
    }

    public String getAccessKeyId() {
        return accessKeyId;
    }

    public void setAccessKeyId(String accessKeyId) {
        this.accessKeyId = accessKeyId;
    }

    public String getSecretAccessKey() {
        return secretAccessKey;
    }

    public void setSecretAccessKey(String secretAccessKey) {
        this.secretAccessKey = secretAccessKey;
    }

    public List<RoleConfig> getRoles() { return roles; }
    public void setRoles(List<RoleConfig> roles) { this.roles = roles != null ? roles : new ArrayList<>(); }

    /**
     * Migrate from single-role format to multi-role format.
     * Called after vault deserialization to ensure backward compatibility.
     */
    public void migrateToMultiRole() {
        if (roles.isEmpty() && roleArn != null && !roleArn.trim().isEmpty()) {
            RoleConfig defaultRole = new RoleConfig();
            defaultRole.setName("Default");
            defaultRole.setRoleArn(roleArn);
            defaultRole.setMfaSerialNumber(mfaSerialNumber);
            defaultRole.setExternalId(externalId);
            defaultRole.setSessionDurationMinutes(sessionDurationMinutes);
            defaultRole.setDefault(true);
            roles.add(defaultRole);
        }
    }

    /**
     * Get the default role config, or the first one, or null.
     */
    public RoleConfig getDefaultRole() {
        if (roles.isEmpty()) return null;
        return roles.stream()
            .filter(RoleConfig::isDefault)
            .findFirst()
            .orElse(roles.get(0));
    }

    public boolean isVaultCredentialMode() {
        return "vault".equals(credentialMode);
    }

    public boolean isConfigured() {
        return roleArn != null && !roleArn.isBlank();
    }

    @Override
    public String toString() {
        return "AWSConfig{" +
                "roleArn='" + (roleArn != null ? roleArn.substring(0, Math.min(30, roleArn.length())) + "..." : "null") + '\'' +
                ", region='" + region + '\'' +
                ", hasMfa=" + (mfaSerialNumber != null && !mfaSerialNumber.isBlank()) +
                '}';
    }
}
