package com.agency.mtacontrol.security;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;

/**
 * User license containing identity, permissions, and cryptographic signature.
 * License files are JSON-based with Ed25519 signature for tamper detection.
 *
 * File format: .mtakey (JSON with embedded signature)
 */
public class UserLicense {

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    // License metadata
    @JsonProperty("version")
    private String version = "1.0";

    @JsonProperty("licenseId")
    private String licenseId;

    @JsonProperty("issuedAt")
    private Instant issuedAt;

    @JsonProperty("expiresAt")
    private Instant expiresAt;

    @JsonProperty("issuer")
    private String issuer;

    // User identity
    @JsonProperty("userId")
    private String userId;

    @JsonProperty("username")
    private String username;

    @JsonProperty("email")
    private String email;

    @JsonProperty("organization")
    private String organization;

    @JsonProperty("displayName")
    private String displayName;

    // Machine binding (optional)
    @JsonProperty("machineId")
    private String machineId;

    @JsonProperty("allowedMachines")
    private List<String> allowedMachines = new ArrayList<>();

    // Permissions
    @JsonProperty("role")
    private Role role = Role.VIEWER;

    @JsonProperty("additionalPermissions")
    private Set<Permission> additionalPermissions = EnumSet.noneOf(Permission.class);

    @JsonProperty("revokedPermissions")
    private Set<Permission> revokedPermissions = EnumSet.noneOf(Permission.class);

    // Restrictions
    @JsonProperty("allowedIpRanges")
    private List<String> allowedIpRanges = new ArrayList<>();

    @JsonProperty("maxConcurrentSessions")
    private int maxConcurrentSessions = 1;

    @JsonProperty("allowOfflineMode")
    private boolean allowOfflineMode = true;

    @JsonProperty("offlineGracePeriodDays")
    private int offlineGracePeriodDays = 7;

    // Cloud account access restriction (null = unrestricted)
    @JsonProperty("allowedAccountIds")
    private Set<String> allowedAccountIds;

    // DNS domain access restriction. Mirrors allowedAccountIds semantics:
    // admin / super_admin always unrestricted; non-admins with null or
    // empty set have NO access (safe default).
    @JsonProperty("allowedDnsDomains")
    private Set<String> allowedDnsDomains;

    // Resource scope restrictions for cloud operations
    @JsonProperty("resourceScopeRestriction")
    private ResourceScopeRestriction resourceScopeRestriction;

    // Signature (Base64 encoded)
    @JsonProperty("signature")
    private String signature;

    // Transient fields
    @JsonIgnore
    private boolean signatureValid = false;

    @JsonIgnore
    private String signatureError;

    public UserLicense() {
        this.licenseId = UUID.randomUUID().toString();
        this.issuedAt = Instant.now();
    }

    /**
     * Create a new license for a user.
     */
    public static UserLicense create(String username, String email, Role role) {
        UserLicense license = new UserLicense();
        license.userId = UUID.randomUUID().toString();
        license.username = username;
        license.email = email;
        license.role = role;
        license.displayName = username;
        return license;
    }

    /**
     * Load license from JSON string.
     */
    public static UserLicense fromJson(String json) throws IOException {
        return MAPPER.readValue(json, UserLicense.class);
    }

    /**
     * Load license from bytes.
     */
    public static UserLicense fromBytes(byte[] data) throws IOException {
        return fromJson(new String(data, StandardCharsets.UTF_8));
    }

    /**
     * Serialize to JSON string (for signing).
     */
    public String toJson() throws IOException {
        return MAPPER.writeValueAsString(this);
    }

    /**
     * Serialize to JSON bytes.
     */
    public byte[] toBytes() throws IOException {
        return toJson().getBytes(StandardCharsets.UTF_8);
    }

    /**
     * Get the data to be signed (excludes signature field).
     */
    @JsonIgnore
    public String getSignableData() throws IOException {
        // Create a copy without signature
        String savedSignature = this.signature;
        this.signature = null;
        String data = toJson();
        this.signature = savedSignature;
        return data;
    }

    /**
     * Check if license is expired.
     */
    @JsonIgnore
    public boolean isExpired() {
        if (expiresAt == null) {
            return false; // No expiration
        }
        return Instant.now().isAfter(expiresAt);
    }

    /**
     * Get days until expiration.
     */
    @JsonIgnore
    public long getDaysUntilExpiration() {
        if (expiresAt == null) {
            return Long.MAX_VALUE;
        }
        long seconds = expiresAt.getEpochSecond() - Instant.now().getEpochSecond();
        return seconds / (24 * 60 * 60);
    }

    /**
     * Check if license is valid for a specific machine.
     */
    public boolean isValidForMachine(String currentMachineId) {
        if (machineId != null && !machineId.isEmpty()) {
            if (!machineId.equals(currentMachineId)) {
                return false;
            }
        }
        if (!allowedMachines.isEmpty()) {
            return allowedMachines.contains(currentMachineId);
        }
        return true;
    }

    /**
     * Check if user has a specific permission.
     * Considers role, additional permissions, and revoked permissions.
     */
    public boolean hasPermission(Permission permission) {
        // Check if explicitly revoked
        if (revokedPermissions.contains(permission)) {
            return false;
        }
        // Check additional permissions first (overrides)
        if (additionalPermissions.contains(permission)) {
            return true;
        }
        for (Permission p : additionalPermissions) {
            if (p.implies(permission)) {
                return true;
            }
        }
        // Check role permissions
        return role.hasPermission(permission);
    }

    /**
     * Get all effective permissions for this license.
     */
    @JsonIgnore
    public Set<Permission> getEffectivePermissions() {
        Set<Permission> effective = EnumSet.noneOf(Permission.class);

        // Add role permissions
        effective.addAll(role.getPermissions());

        // Add additional permissions
        effective.addAll(additionalPermissions);

        // Remove revoked permissions
        effective.removeAll(revokedPermissions);

        return Collections.unmodifiableSet(effective);
    }

    /**
     * Get human-readable expiration info.
     */
    @JsonIgnore
    public String getExpirationInfo() {
        if (expiresAt == null) {
            return "Never expires";
        }
        if (isExpired()) {
            return "Expired on " + LocalDateTime.ofInstant(expiresAt, ZoneId.systemDefault());
        }
        long days = getDaysUntilExpiration();
        if (days <= 0) {
            return "Expires today";
        } else if (days == 1) {
            return "Expires tomorrow";
        } else if (days < 30) {
            return "Expires in " + days + " days";
        } else {
            return "Expires on " + LocalDateTime.ofInstant(expiresAt, ZoneId.systemDefault()).toLocalDate();
        }
    }

    // Getters and Setters

    public String getVersion() {
        return version;
    }

    public void setVersion(String version) {
        this.version = version;
    }

    public String getLicenseId() {
        return licenseId;
    }

    public void setLicenseId(String licenseId) {
        this.licenseId = licenseId;
    }

    public Instant getIssuedAt() {
        return issuedAt;
    }

    public void setIssuedAt(Instant issuedAt) {
        this.issuedAt = issuedAt;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public void setExpiresAt(Instant expiresAt) {
        this.expiresAt = expiresAt;
    }

    public String getIssuer() {
        return issuer;
    }

    public void setIssuer(String issuer) {
        this.issuer = issuer;
    }

    public String getUserId() {
        return userId;
    }

    public void setUserId(String userId) {
        this.userId = userId;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public String getOrganization() {
        return organization;
    }

    public void setOrganization(String organization) {
        this.organization = organization;
    }

    public String getDisplayName() {
        return displayName;
    }

    public void setDisplayName(String displayName) {
        this.displayName = displayName;
    }

    public String getMachineId() {
        return machineId;
    }

    public void setMachineId(String machineId) {
        this.machineId = machineId;
    }

    public List<String> getAllowedMachines() {
        return allowedMachines;
    }

    public void setAllowedMachines(List<String> allowedMachines) {
        this.allowedMachines = allowedMachines;
    }

    public Role getRole() {
        return role;
    }

    public void setRole(Role role) {
        this.role = role;
    }

    public Set<Permission> getAdditionalPermissions() {
        return additionalPermissions;
    }

    public void setAdditionalPermissions(Set<Permission> additionalPermissions) {
        this.additionalPermissions = additionalPermissions;
    }

    public Set<Permission> getRevokedPermissions() {
        return revokedPermissions;
    }

    public void setRevokedPermissions(Set<Permission> revokedPermissions) {
        this.revokedPermissions = revokedPermissions;
    }

    public List<String> getAllowedIpRanges() {
        return allowedIpRanges;
    }

    public void setAllowedIpRanges(List<String> allowedIpRanges) {
        this.allowedIpRanges = allowedIpRanges;
    }

    public int getMaxConcurrentSessions() {
        return maxConcurrentSessions;
    }

    public void setMaxConcurrentSessions(int maxConcurrentSessions) {
        this.maxConcurrentSessions = maxConcurrentSessions;
    }

    public boolean isAllowOfflineMode() {
        return allowOfflineMode;
    }

    public void setAllowOfflineMode(boolean allowOfflineMode) {
        this.allowOfflineMode = allowOfflineMode;
    }

    public int getOfflineGracePeriodDays() {
        return offlineGracePeriodDays;
    }

    public void setOfflineGracePeriodDays(int offlineGracePeriodDays) {
        this.offlineGracePeriodDays = offlineGracePeriodDays;
    }

    public Set<String> getAllowedAccountIds() {
        return allowedAccountIds;
    }

    public void setAllowedAccountIds(Set<String> allowedAccountIds) {
        this.allowedAccountIds = allowedAccountIds;
    }

    public Set<String> getAllowedDnsDomains() {
        return allowedDnsDomains;
    }

    public void setAllowedDnsDomains(Set<String> allowedDnsDomains) {
        this.allowedDnsDomains = allowedDnsDomains;
    }

    /**
     * Checks if this license allows access to a specific DNS zone / domain.
     * Admins / super-admins always true; non-admin users must have the
     * domain in the allowed set — null or empty set denies access.
     */
    @JsonIgnore
    public boolean canAccessDnsDomain(String domain) {
        if (role == Role.ADMIN || role == Role.SUPER_ADMIN) {
            return true;
        }
        if (domain == null || allowedDnsDomains == null || allowedDnsDomains.isEmpty()) {
            return false;
        }
        String needle = domain.toLowerCase(java.util.Locale.ROOT);
        for (String d : allowedDnsDomains) {
            if (d != null && d.toLowerCase(java.util.Locale.ROOT).equals(needle)) return true;
        }
        return false;
    }

    /**
     * Checks if this license allows access to a specific cloud account.
     * ADMIN/SUPER_ADMIN roles always have access. null/empty means unrestricted.
     */
    @JsonIgnore
    public boolean canAccessAccount(String accountId) {
        // Admins keep unrestricted access regardless of the allowed set.
        if (role == Role.ADMIN || role == Role.SUPER_ADMIN) {
            return true;
        }
        // Non-admin: null/empty now means NO access (safe default).
        // Previously null meant "unrestricted", which allowed operators
        // to see every cloud account whenever an admin forgot to tick a
        // specific one. Admins assigning a user to "only op_1" must now
        // explicitly include op_1 in the set; no accidental wide-open
        // fallback.
        if (allowedAccountIds == null || allowedAccountIds.isEmpty()) {
            return false;
        }
        return allowedAccountIds.contains(accountId);
    }

    public ResourceScopeRestriction getResourceScopeRestriction() {
        return resourceScopeRestriction;
    }

    public void setResourceScopeRestriction(ResourceScopeRestriction resourceScopeRestriction) {
        this.resourceScopeRestriction = resourceScopeRestriction;
    }

    public String getSignature() {
        return signature;
    }

    public void setSignature(String signature) {
        this.signature = signature;
    }

    @JsonIgnore
    public boolean isSignatureValid() {
        return signatureValid;
    }

    public void setSignatureValid(boolean signatureValid) {
        this.signatureValid = signatureValid;
    }

    @JsonIgnore
    public String getSignatureError() {
        return signatureError;
    }

    public void setSignatureError(String signatureError) {
        this.signatureError = signatureError;
    }

    @Override
    public String toString() {
        return "UserLicense{" +
                "licenseId='" + licenseId + '\'' +
                ", username='" + username + '\'' +
                ", role=" + role +
                ", expiresAt=" + expiresAt +
                ", signatureValid=" + signatureValid +
                '}';
    }
}
