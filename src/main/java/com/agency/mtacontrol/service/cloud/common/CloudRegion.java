package com.agency.mtacontrol.service.cloud.common;

import com.agency.mtacontrol.service.cloud.CloudAccount;

import java.util.Objects;

/**
 * Unified model for cloud regions across providers.
 */
public class CloudRegion {

    private final CloudAccount.Provider provider;
    private final String id;            // Region identifier (e.g., "us-east-1", "eastus")
    private final String displayName;   // Human-readable name
    private final String geographicArea; // Geographic location (e.g., "US East", "West Europe")

    public CloudRegion(CloudAccount.Provider provider, String id, String displayName, String geographicArea) {
        this.provider = provider;
        this.id = id;
        this.displayName = displayName;
        this.geographicArea = geographicArea;
    }

    public CloudRegion(CloudAccount.Provider provider, String id, String displayName) {
        this(provider, id, displayName, null);
    }

    public CloudAccount.Provider getProvider() {
        return provider;
    }

    public String getId() {
        return id;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getGeographicArea() {
        return geographicArea;
    }

    /**
     * Get a formatted display string for UI.
     */
    public String getFormattedDisplay() {
        if (geographicArea != null) {
            return String.format("%s (%s)", displayName, id);
        }
        return String.format("%s (%s)", displayName, id);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        CloudRegion that = (CloudRegion) o;
        return provider == that.provider && Objects.equals(id, that.id);
    }

    @Override
    public int hashCode() {
        return Objects.hash(provider, id);
    }

    @Override
    public String toString() {
        return "CloudRegion{" +
                "provider=" + provider +
                ", id='" + id + '\'' +
                ", displayName='" + displayName + '\'' +
                '}';
    }
}
