package com.agency.mtacontrol.model;

/**
 * Supported cloud providers.
 */
public enum CloudProvider {
    AWS("Amazon Web Services", "aws"),
    AZURE("Microsoft Azure", "azure"),
    GCP("Google Cloud Platform", "gcp"),
    MANUAL("Manual VPS", "manual");

    private final String displayName;
    private final String code;

    CloudProvider(String displayName, String code) {
        this.displayName = displayName;
        this.code = code;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getCode() {
        return code;
    }
}
