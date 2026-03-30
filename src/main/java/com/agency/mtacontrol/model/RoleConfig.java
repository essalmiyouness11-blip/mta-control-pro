package com.agency.mtacontrol.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Represents an IAM role configuration within an AWS cloud account.
 * Supports multiple roles per account, each with multiple MFA devices.
 * Multiple MFA devices allow different users to authenticate the same role
 * using their own MFA device.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class RoleConfig {

    private String id;
    private String name;              // Display name, e.g., "Admin Role"
    private String roleArn;           // arn:aws:iam::123456789:role/MyRole
    private String mfaSerialNumber;   // Primary MFA (backward compat)
    private List<MfaDevice> mfaDevices = new ArrayList<>(); // Multiple MFA devices
    private String externalId;        // Optional external ID
    private int sessionDurationMinutes = 480; // Default 8 hours
    private boolean isDefault;

    /**
     * Represents an MFA device that can authenticate this role.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class MfaDevice {
        private String label;         // e.g., "Youness Phone", "Ahmed Yubikey"
        private String serialNumber;  // arn:aws:iam::123456789:mfa/username

        public MfaDevice() {}
        public MfaDevice(String label, String serialNumber) {
            this.label = label;
            this.serialNumber = serialNumber;
        }

        public String getLabel() { return label; }
        public void setLabel(String label) { this.label = label; }
        public String getSerialNumber() { return serialNumber; }
        public void setSerialNumber(String serialNumber) { this.serialNumber = serialNumber; }

        @JsonIgnore
        public String getDisplayName() {
            if (label != null && !label.isEmpty()) return label;
            if (serialNumber != null) {
                int lastSlash = serialNumber.lastIndexOf('/');
                if (lastSlash >= 0) return serialNumber.substring(lastSlash + 1);
            }
            return "MFA Device";
        }

        @Override
        public String toString() { return getDisplayName(); }
    }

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

    public List<MfaDevice> getMfaDevices() { return mfaDevices; }
    public void setMfaDevices(List<MfaDevice> mfaDevices) { this.mfaDevices = mfaDevices != null ? mfaDevices : new ArrayList<>(); }

    public void addMfaDevice(String label, String serialNumber) {
        mfaDevices.add(new MfaDevice(label, serialNumber));
    }

    /**
     * Get all available MFA serial numbers (combines legacy single + multi-device list).
     */
    @JsonIgnore
    public List<MfaDevice> getAllMfaDevices() {
        List<MfaDevice> all = new ArrayList<>(mfaDevices);
        // Include legacy single MFA if not already in the list
        if (mfaSerialNumber != null && !mfaSerialNumber.trim().isEmpty()) {
            boolean exists = all.stream().anyMatch(d -> mfaSerialNumber.equals(d.getSerialNumber()));
            if (!exists) {
                all.add(0, new MfaDevice("Default", mfaSerialNumber));
            }
        }
        return all;
    }

    @JsonIgnore
    public boolean hasMultipleMfa() { return getAllMfaDevices().size() > 1; }

    public String getExternalId() { return externalId; }
    public void setExternalId(String externalId) { this.externalId = externalId; }

    public int getSessionDurationMinutes() { return sessionDurationMinutes; }
    public void setSessionDurationMinutes(int sessionDurationMinutes) { this.sessionDurationMinutes = sessionDurationMinutes; }

    public boolean isDefault() { return isDefault; }
    public void setDefault(boolean isDefault) { this.isDefault = isDefault; }

    @JsonIgnore
    public boolean hasMfa() {
        return !getAllMfaDevices().isEmpty();
    }

    @JsonIgnore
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
