package com.agency.mtacontrol.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.UUID;

/**
 * Represents an IAM role configuration within an AWS cloud account.
 * Supports multiple roles per account, each with its own MFA device.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class RoleConfig {

    private String id;
    private String name;              // Display name, e.g., "Admin Role"
    private String roleArn;           // arn:aws:iam::123456789:role/MyRole
    private String mfaSerialNumber;   // arn:aws:iam::123456789:mfa/username
    private String externalId;        // Optional external ID
    private int sessionDurationMinutes = 480; // Default 8 hours
    private boolean isDefault;

    public RoleConfig() {
        this.id = UUID.randomUUID().toString().substring(0, 8);
    }

    public RoleConfig(String name, String roleArn) {
        this();
        this.name = name;
        this.roleArn = roleArn;
    }

    public RoleConfig(String name, String roleArn, String mfaSerialNumber) {
        this(name, roleArn);
        this.mfaSerialNumber = mfaSerialNumber;
    }

    // Getters and setters

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getRoleArn() { return roleArn; }
    public void setRoleArn(String roleArn) { this.roleArn = roleArn; }

    public String getMfaSerialNumber() { return mfaSerialNumber; }
    public void setMfaSerialNumber(String mfaSerialNumber) { this.mfaSerialNumber = mfaSerialNumber; }

    public String getExternalId() { return externalId; }
    public void setExternalId(String externalId) { this.externalId = externalId; }

    public int getSessionDurationMinutes() { return sessionDurationMinutes; }
    public void setSessionDurationMinutes(int sessionDurationMinutes) { this.sessionDurationMinutes = sessionDurationMinutes; }

    public boolean isDefault() { return isDefault; }
    public void setDefault(boolean isDefault) { this.isDefault = isDefault; }

    public boolean hasMfa() {
        return mfaSerialNumber != null && !mfaSerialNumber.trim().isEmpty();
    }

    public String getDisplayName() {
        if (name != null && !name.isEmpty()) return name;
        if (roleArn != null) {
            // Extract role name from ARN: arn:aws:iam::123456789:role/MyRole -> MyRole
            int lastSlash = roleArn.lastIndexOf('/');
            if (lastSlash >= 0) return roleArn.substring(lastSlash + 1);
        }
        return "Unnamed Role";
    }

    @Override
    public String toString() {
        return getDisplayName() + (hasMfa() ? " (MFA)" : "");
    }
}
