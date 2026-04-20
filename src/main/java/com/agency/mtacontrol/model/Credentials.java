package com.agency.mtacontrol.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

/**
 * Base class for credentials stored in the vault.
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
@JsonSubTypes({
    @JsonSubTypes.Type(value = Credentials.AwsCredentials.class, name = "aws"),
    @JsonSubTypes.Type(value = Credentials.AzureCredentials.class, name = "azure"),
    @JsonSubTypes.Type(value = Credentials.CloudflareCredentials.class, name = "cloudflare"),
    @JsonSubTypes.Type(value = Credentials.DesecCredentials.class, name = "desec"),
    @JsonSubTypes.Type(value = Credentials.NamecheapCredentials.class, name = "namecheap"),
    @JsonSubTypes.Type(value = Credentials.GodaddyCredentials.class, name = "godaddy"),
    @JsonSubTypes.Type(value = Credentials.SshCredentials.class, name = "ssh")
})
@JsonIgnoreProperties(ignoreUnknown = true)
public abstract class Credentials implements RevisionInfo {

    private String id;
    private String label;
    private String description;
    private String cloudAccountId;  // null = shared/global (backward compatible)
    private String lastModifiedBy;
    private java.time.Instant lastModifiedAt;
    private long revision = 0;

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getLabel() {
        return label;
    }

    public void setLabel(String label) {
        this.label = label;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public String getCloudAccountId() {
        return cloudAccountId;
    }

    public void setCloudAccountId(String cloudAccountId) {
        this.cloudAccountId = cloudAccountId;
    }

    // ==================== RevisionInfo ====================

    @Override public String getLastModifiedBy() { return lastModifiedBy; }
    @Override public void setLastModifiedBy(String lastModifiedBy) { this.lastModifiedBy = lastModifiedBy; }

    @Override public java.time.Instant getLastModifiedAt() { return lastModifiedAt; }
    @Override public void setLastModifiedAt(java.time.Instant lastModifiedAt) { this.lastModifiedAt = lastModifiedAt; }

    @Override public long getRevision() { return revision; }
    @Override public void setRevision(long revision) { this.revision = revision; }

    /**
     * AWS IAM credentials.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class AwsCredentials extends Credentials {
        private String accessKeyId;
        private String secretAccessKey;
        private String region;
        private String accountAlias;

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

        public String getRegion() {
            return region;
        }

        public void setRegion(String region) {
            this.region = region;
        }

        public String getAccountAlias() {
            return accountAlias;
        }

        public void setAccountAlias(String accountAlias) {
            this.accountAlias = accountAlias;
        }
    }

    /**
     * Azure Service Principal credentials.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class AzureCredentials extends Credentials {
        private String tenantId;
        private String clientId;
        private String clientSecret;
        private String subscriptionId;
        private String region;

        public String getTenantId() {
            return tenantId;
        }

        public void setTenantId(String tenantId) {
            this.tenantId = tenantId;
        }

        public String getClientId() {
            return clientId;
        }

        public void setClientId(String clientId) {
            this.clientId = clientId;
        }

        public String getClientSecret() {
            return clientSecret;
        }

        public void setClientSecret(String clientSecret) {
            this.clientSecret = clientSecret;
        }

        public String getSubscriptionId() {
            return subscriptionId;
        }

        public void setSubscriptionId(String subscriptionId) {
            this.subscriptionId = subscriptionId;
        }

        public String getRegion() {
            return region;
        }

        public void setRegion(String region) {
            this.region = region;
        }
    }

    /**
     * Cloudflare API credentials.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class CloudflareCredentials extends Credentials {
        private String apiToken;
        private String zoneId;
        private String zoneName;

        public String getApiToken() {
            return apiToken;
        }

        public void setApiToken(String apiToken) {
            this.apiToken = apiToken;
        }

        public String getZoneId() {
            return zoneId;
        }

        public void setZoneId(String zoneId) {
            this.zoneId = zoneId;
        }

        public String getZoneName() {
            return zoneName;
        }

        public void setZoneName(String zoneName) {
            this.zoneName = zoneName;
        }
    }

    /**
     * DeSec API credentials.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class DesecCredentials extends Credentials {
        private String apiToken;
        private String domain;

        public String getApiToken() {
            return apiToken;
        }

        public void setApiToken(String apiToken) {
            this.apiToken = apiToken;
        }

        public String getDomain() {
            return domain;
        }

        public void setDomain(String domain) {
            this.domain = domain;
        }
    }

    /**
     * Namecheap API credentials.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class NamecheapCredentials extends Credentials {
        private String apiUser;
        private String apiKey;
        private String username;
        private String clientIp;

        public String getApiUser() {
            return apiUser;
        }

        public void setApiUser(String apiUser) {
            this.apiUser = apiUser;
        }

        public String getApiKey() {
            return apiKey;
        }

        public void setApiKey(String apiKey) {
            this.apiKey = apiKey;
        }

        public String getUsername() {
            return username;
        }

        public void setUsername(String username) {
            this.username = username;
        }

        public String getClientIp() {
            return clientIp;
        }

        public void setClientIp(String clientIp) {
            this.clientIp = clientIp;
        }
    }

    /**
     * GoDaddy API credentials.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class GodaddyCredentials extends Credentials {
        private String apiKey;
        private String apiSecret;
        private String domain;

        public String getApiKey() {
            return apiKey;
        }

        public void setApiKey(String apiKey) {
            this.apiKey = apiKey;
        }

        public String getApiSecret() {
            return apiSecret;
        }

        public void setApiSecret(String apiSecret) {
            this.apiSecret = apiSecret;
        }

        public String getDomain() {
            return domain;
        }

        public void setDomain(String domain) {
            this.domain = domain;
        }
    }

    /**
     * SSH credentials for manual VPS.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class SshCredentials extends Credentials {
        private String serverId;          // Links to Server.id
        private String host;
        private int port = 22;
        private String username;
        private String authType;          // "password" or "key"
        private String password;          // If authType = "password"
        private String privateKey;        // If authType = "key" (PEM content)
        private String passphrase;        // Key passphrase if encrypted

        public String getServerId() {
            return serverId;
        }

        public void setServerId(String serverId) {
            this.serverId = serverId;
        }

        public String getHost() {
            return host;
        }

        public void setHost(String host) {
            this.host = host;
        }

        public int getPort() {
            return port;
        }

        public void setPort(int port) {
            this.port = port;
        }

        public String getUsername() {
            return username;
        }

        public void setUsername(String username) {
            this.username = username;
        }

        public String getAuthType() {
            return authType;
        }

        public void setAuthType(String authType) {
            this.authType = authType;
        }

        public String getPassword() {
            return password;
        }

        public void setPassword(String password) {
            this.password = password;
        }

        public String getPrivateKey() {
            return privateKey;
        }

        public void setPrivateKey(String privateKey) {
            this.privateKey = privateKey;
        }

        public String getPassphrase() {
            return passphrase;
        }

        public void setPassphrase(String passphrase) {
            this.passphrase = passphrase;
        }
    }
}
