package com.agency.mtacontrol.security;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * Defines scope restrictions for users regarding which Azure resources they can access.
 * Supports restriction at subscription, resource group, or individual resource level.
 */
public class ResourceScopeRestriction {

    /**
     * Type of scope restriction applied.
     */
    public enum ScopeType {
        /**
         * User can access all resources (no restrictions).
         */
        UNRESTRICTED,

        /**
         * User limited to specific subscriptions.
         */
        SUBSCRIPTION,

        /**
         * User limited to specific resource groups within allowed subscriptions.
         */
        RESOURCE_GROUP,

        /**
         * User limited to specific resources (most restrictive).
         */
        RESOURCE
    }

    @JsonProperty("scopeType")
    private ScopeType scopeType = ScopeType.UNRESTRICTED;

    @JsonProperty("allowedSubscriptions")
    private Set<String> allowedSubscriptions = new HashSet<>();

    @JsonProperty("allowedResourceGroups")
    private Set<String> allowedResourceGroups = new HashSet<>();

    @JsonProperty("allowedResourceIds")
    private Set<String> allowedResourceIds = new HashSet<>();

    public ResourceScopeRestriction() {
    }

    private ResourceScopeRestriction(ScopeType scopeType) {
        this.scopeType = scopeType;
    }

    // ==================== Factory Methods ====================

    /**
     * Create an unrestricted scope (full access).
     */
    public static ResourceScopeRestriction unrestricted() {
        return new ResourceScopeRestriction(ScopeType.UNRESTRICTED);
    }

    /**
     * Create a subscription-level restriction.
     */
    public static ResourceScopeRestriction subscriptionOnly(String... subscriptionIds) {
        ResourceScopeRestriction restriction = new ResourceScopeRestriction(ScopeType.SUBSCRIPTION);
        Collections.addAll(restriction.allowedSubscriptions, subscriptionIds);
        return restriction;
    }

    /**
     * Create a resource group-level restriction.
     */
    public static ResourceScopeRestriction resourceGroupOnly(String... resourceGroups) {
        ResourceScopeRestriction restriction = new ResourceScopeRestriction(ScopeType.RESOURCE_GROUP);
        Collections.addAll(restriction.allowedResourceGroups, resourceGroups);
        return restriction;
    }

    /**
     * Create a resource-level restriction (most specific).
     */
    public static ResourceScopeRestriction resourceOnly(String... resourceIds) {
        ResourceScopeRestriction restriction = new ResourceScopeRestriction(ScopeType.RESOURCE);
        Collections.addAll(restriction.allowedResourceIds, resourceIds);
        return restriction;
    }

    // ==================== Authorization Checks ====================

    /**
     * Check if a resource is allowed based on this scope restriction.
     *
     * @param subscriptionId The subscription ID of the resource
     * @param resourceGroup  The resource group of the resource
     * @param resourceId     The full resource ID (optional)
     * @return true if access is allowed
     */
    public boolean isResourceAllowed(String subscriptionId, String resourceGroup, String resourceId) {
        switch (scopeType) {
            case UNRESTRICTED:
                return true;

            case SUBSCRIPTION:
                return subscriptionId != null && allowedSubscriptions.contains(subscriptionId);

            case RESOURCE_GROUP:
                // Must be in allowed resource group
                if (resourceGroup == null) {
                    return false;
                }
                // Check if resource group is allowed (case-insensitive)
                return allowedResourceGroups.stream()
                        .anyMatch(rg -> rg.equalsIgnoreCase(resourceGroup));

            case RESOURCE:
                // Must match specific resource ID
                return resourceId != null && allowedResourceIds.contains(resourceId);

            default:
                return false;
        }
    }

    /**
     * Check if a subscription is allowed.
     */
    public boolean isSubscriptionAllowed(String subscriptionId) {
        if (scopeType == ScopeType.UNRESTRICTED) {
            return true;
        }
        if (scopeType == ScopeType.SUBSCRIPTION && subscriptionId != null) {
            return allowedSubscriptions.contains(subscriptionId);
        }
        // For more restrictive scopes, subscription alone doesn't grant access
        return false;
    }

    /**
     * Check if a resource group is allowed.
     */
    public boolean isResourceGroupAllowed(String resourceGroup) {
        if (scopeType == ScopeType.UNRESTRICTED) {
            return true;
        }
        if (resourceGroup == null) {
            return false;
        }
        if (scopeType == ScopeType.RESOURCE_GROUP || scopeType == ScopeType.SUBSCRIPTION) {
            // For SUBSCRIPTION scope, any resource group in allowed subscriptions is OK
            if (scopeType == ScopeType.SUBSCRIPTION) {
                return true; // Would need to check subscription of the RG
            }
            return allowedResourceGroups.stream()
                    .anyMatch(rg -> rg.equalsIgnoreCase(resourceGroup));
        }
        return false;
    }

    /**
     * Check if this restriction is unrestricted (full access).
     */
    @JsonIgnore
    public boolean isUnrestricted() {
        return scopeType == ScopeType.UNRESTRICTED;
    }

    // ==================== Builder-style Methods ====================

    /**
     * Add allowed subscription.
     */
    public ResourceScopeRestriction addSubscription(String subscriptionId) {
        this.allowedSubscriptions.add(subscriptionId);
        if (this.scopeType == ScopeType.UNRESTRICTED) {
            this.scopeType = ScopeType.SUBSCRIPTION;
        }
        return this;
    }

    /**
     * Add allowed resource group.
     */
    public ResourceScopeRestriction addResourceGroup(String resourceGroup) {
        this.allowedResourceGroups.add(resourceGroup);
        if (this.scopeType == ScopeType.UNRESTRICTED || this.scopeType == ScopeType.SUBSCRIPTION) {
            this.scopeType = ScopeType.RESOURCE_GROUP;
        }
        return this;
    }

    /**
     * Add allowed resource ID.
     */
    public ResourceScopeRestriction addResourceId(String resourceId) {
        this.allowedResourceIds.add(resourceId);
        this.scopeType = ScopeType.RESOURCE;
        return this;
    }

    // ==================== Getters/Setters ====================

    public ScopeType getScopeType() {
        return scopeType;
    }

    public void setScopeType(ScopeType scopeType) {
        this.scopeType = scopeType;
    }

    public Set<String> getAllowedSubscriptions() {
        return Collections.unmodifiableSet(allowedSubscriptions);
    }

    public void setAllowedSubscriptions(Set<String> allowedSubscriptions) {
        this.allowedSubscriptions = new HashSet<>(allowedSubscriptions);
    }

    public Set<String> getAllowedResourceGroups() {
        return Collections.unmodifiableSet(allowedResourceGroups);
    }

    public void setAllowedResourceGroups(Set<String> allowedResourceGroups) {
        this.allowedResourceGroups = new HashSet<>(allowedResourceGroups);
    }

    public Set<String> getAllowedResourceIds() {
        return Collections.unmodifiableSet(allowedResourceIds);
    }

    public void setAllowedResourceIds(Set<String> allowedResourceIds) {
        this.allowedResourceIds = new HashSet<>(allowedResourceIds);
    }

    @Override
    public String toString() {
        switch (scopeType) {
            case UNRESTRICTED:
                return "Unrestricted (full access)";
            case SUBSCRIPTION:
                return "Subscriptions: " + allowedSubscriptions;
            case RESOURCE_GROUP:
                return "Resource Groups: " + allowedResourceGroups;
            case RESOURCE:
                return "Resources: " + allowedResourceIds.size() + " specific resources";
            default:
                return "Unknown scope";
        }
    }
}
