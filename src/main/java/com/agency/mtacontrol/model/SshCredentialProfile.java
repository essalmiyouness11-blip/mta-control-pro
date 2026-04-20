package com.agency.mtacontrol.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.Instant;
import java.util.UUID;

/**
 * Named SSH credential profile that can be assigned to multiple servers.
 * Users can create profiles like "Production Key", "Dev Key", "Client Key"
 * and assign them to servers instead of configuring credentials per-server.
 *
 * Profiles have a scope that determines where they apply:
 * - GLOBAL: applies to all servers as a fallback
 * - PROVIDER: applies to all servers of a specific cloud provider
 * - CUSTOM: manually assigned to specific servers
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class SshCredentialProfile implements RevisionInfo {

    // Attribution — see RevisionInfo
    private String lastModifiedBy;
    private Instant lastModifiedAt;
    private long revision = 0;

    /** Determines the scope at which a profile applies. */
    public enum ProfileScope {
        GLOBAL("Global"),
        PROVIDER("Provider"),
        CUSTOM("Custom");

        private final String displayName;
        ProfileScope(String displayName) { this.displayName = displayName; }
        public String getDisplayName() { return displayName; }
    }

    private String id;
    private String name;
    private String description;
    private String username;
    private int port = 22;
    private String authType = "key"; // "key" or "password"
    private String privateKey;
    private String passphrase;
    private String password;
    private Instant createdAt;
    private Instant lastUsedAt;
    private String color; // For UI badge color
    private ProfileScope scope = ProfileScope.CUSTOM; // default to custom for backward compat
    private String scopeProvider; // CloudProvider name when scope=PROVIDER (e.g. "AWS", "AZURE", "MANUAL")
    private int priority = 0; // ordering within the same scope level (lower = higher priority)

    public SshCredentialProfile() {
        this.id = UUID.randomUUID().toString();
        this.createdAt = Instant.now();
    }

    public SshCredentialProfile(String name, String username) {
        this();
        this.name = name;
        this.username = username;
    }

    public SshCredentialProfile(String name, String username, ProfileScope scope) {
        this(name, username);
        this.scope = scope;
    }

    /**
     * Convert this profile to SshCredentials for a specific server host.
     */
    public Credentials.SshCredentials toCredentials(String host) {
        Credentials.SshCredentials creds = new Credentials.SshCredentials();
        creds.setHost(host);
        creds.setPort(port);
        creds.setUsername(username);
        creds.setAuthType(authType);
        if ("key".equals(authType)) {
            creds.setPrivateKey(privateKey);
            creds.setPassphrase(passphrase);
        } else {
            creds.setPassword(password);
        }
        return creds;
    }

    /**
     * Check if this profile has valid credentials configured.
     */
    public boolean isConfigured() {
        if (username == null || username.isBlank()) return false;
        if ("key".equals(authType)) return privateKey != null && !privateKey.isBlank();
        return password != null && !password.isBlank();
    }

    // Getters and Setters

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }

    public int getPort() { return port; }
    public void setPort(int port) { this.port = port; }

    public String getAuthType() { return authType; }
    public void setAuthType(String authType) { this.authType = authType; }

    public String getPrivateKey() { return privateKey; }
    public void setPrivateKey(String privateKey) { this.privateKey = privateKey; }

    public String getPassphrase() { return passphrase; }
    public void setPassphrase(String passphrase) { this.passphrase = passphrase; }

    public String getPassword() { return password; }
    public void setPassword(String password) { this.password = password; }

    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }

    public Instant getLastUsedAt() { return lastUsedAt; }
    public void setLastUsedAt(Instant lastUsedAt) { this.lastUsedAt = lastUsedAt; }

    public String getColor() { return color; }
    public void setColor(String color) { this.color = color; }

    public ProfileScope getScope() { return scope != null ? scope : ProfileScope.CUSTOM; }
    public void setScope(ProfileScope scope) { this.scope = scope; }

    public String getScopeProvider() { return scopeProvider; }
    public void setScopeProvider(String scopeProvider) { this.scopeProvider = scopeProvider; }

    public int getPriority() { return priority; }
    public void setPriority(int priority) { this.priority = priority; }

    @Override
    public String toString() {
        return name != null ? name : "Unnamed Profile";
    }

    // ==================== RevisionInfo ====================

    @Override public String getLastModifiedBy() { return lastModifiedBy; }
    @Override public void setLastModifiedBy(String lastModifiedBy) { this.lastModifiedBy = lastModifiedBy; }

    @Override public Instant getLastModifiedAt() { return lastModifiedAt; }
    @Override public void setLastModifiedAt(Instant lastModifiedAt) { this.lastModifiedAt = lastModifiedAt; }

    @Override public long getRevision() { return revision; }
    @Override public void setRevision(long revision) { this.revision = revision; }
}
