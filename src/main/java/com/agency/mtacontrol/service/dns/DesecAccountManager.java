package com.agency.mtacontrol.service.dns;

import com.agency.mtacontrol.model.Credentials;
import com.agency.mtacontrol.model.Vault;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import okhttp3.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * DeSec Account Manager for managing multiple DeSec API accounts.
 *
 * Features:
 * - Add/remove DeSec accounts using API tokens
 * - Check account status and quota
 * - Manage domains (free accounts only allow 1 domain)
 * - Auto-detect and handle domain conflicts
 *
 * DeSec Free Account Limitations:
 * - Only 1 domain per account
 * - Must delete old domain before creating new one
 */
public class DesecAccountManager {

    private static final Logger log = LoggerFactory.getLogger(DesecAccountManager.class);

    private static final String BASE_URL = "https://desec.io/api/v1";
    private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");

    private final OkHttpClient httpClient;
    private final ObjectMapper objectMapper;

    public DesecAccountManager() {
        this.objectMapper = new ObjectMapper();
        this.httpClient = new OkHttpClient.Builder()
                .connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                .build();
    }

    // ==================== Account Validation ====================

    /**
     * Validate an API token and get account info.
     * This should be called when adding a new account.
     *
     * Note: DeSec has two token types:
     * - Unrestricted tokens: Can access /auth/account/ and manage everything
     * - Restricted tokens (with policies): Can only manage domains, not access account info
     *
     * We validate by trying to list domains first (works for both token types),
     * then optionally try to get account info.
     */
    public AccountValidationResult validateToken(String apiToken) {
        log.info("Validating DeSec API token...");

        try {
            // First try to list domains - this works for both restricted and unrestricted tokens
            List<DomainInfo> domains = listDomains(apiToken);

            AccountValidationResult result = new AccountValidationResult();
            result.valid = true;
            result.existingDomains = domains;

            // Try to get account info (may fail for restricted tokens - that's OK)
            try {
                AccountInfo accountInfo = getAccountInfo(apiToken);
                result.accountInfo = accountInfo;
                result.message = "Token valid. Account: " + accountInfo.email;
            } catch (DesecApiException e) {
                // Restricted token - can't get account info, but token is still valid for domain management
                log.info("Token appears to be restricted (no account info access), but valid for domain management");
                result.message = "Token valid (restricted - domain management only)";
            }

            if (!domains.isEmpty()) {
                result.message += ". Has " + domains.size() + " existing domain(s): " +
                        domains.stream().map(d -> d.name).reduce((a, b) -> a + ", " + b).orElse("");
            }

            log.info("Token validated successfully: {}", result.message);
            return result;

        } catch (DesecApiException e) {
            log.error("Token validation failed: {}", e.getMessage());
            return AccountValidationResult.failure(e.getMessage());
        }
    }

    /**
     * Get account information using the API token.
     */
    public AccountInfo getAccountInfo(String apiToken) throws DesecApiException {
        Request request = new Request.Builder()
                .url(BASE_URL + "/auth/account/")
                .header("Authorization", "Token " + apiToken)
                .get()
                .build();

        try (Response response = httpClient.newCall(request).execute()) {
            String responseBody = response.body() != null ? response.body().string() : "";

            if (response.isSuccessful()) {
                return objectMapper.readValue(responseBody, AccountInfo.class);
            } else if (response.code() == 401) {
                throw new DesecApiException("Invalid API token");
            } else {
                throw new DesecApiException("API error " + response.code() + ": " + responseBody);
            }
        } catch (IOException e) {
            throw new DesecApiException("Connection error: " + e.getMessage(), e);
        }
    }

    // ==================== Domain Management ====================

    /**
     * List all domains for an account.
     */
    public List<DomainInfo> listDomains(String apiToken) throws DesecApiException {
        Request request = new Request.Builder()
                .url(BASE_URL + "/domains/")
                .header("Authorization", "Token " + apiToken)
                .get()
                .build();

        try (Response response = httpClient.newCall(request).execute()) {
            String responseBody = response.body() != null ? response.body().string() : "";

            if (response.isSuccessful()) {
                return objectMapper.readValue(responseBody, new TypeReference<List<DomainInfo>>() {});
            } else {
                throw new DesecApiException("Failed to list domains: " + response.code() + " - " + responseBody);
            }
        } catch (IOException e) {
            throw new DesecApiException("Connection error: " + e.getMessage(), e);
        }
    }

    /**
     * Get info for a specific domain.
     */
    public DomainInfo getDomainInfo(String apiToken, String domainName) throws DesecApiException {
        String fullDomain = ensureFullDomain(domainName);

        Request request = new Request.Builder()
                .url(BASE_URL + "/domains/" + fullDomain + "/")
                .header("Authorization", "Token " + apiToken)
                .get()
                .build();

        try (Response response = httpClient.newCall(request).execute()) {
            String responseBody = response.body() != null ? response.body().string() : "";

            if (response.isSuccessful()) {
                return objectMapper.readValue(responseBody, DomainInfo.class);
            } else if (response.code() == 404) {
                return null; // Domain doesn't exist
            } else {
                throw new DesecApiException("Failed to get domain info: " + response.code() + " - " + responseBody);
            }
        } catch (IOException e) {
            throw new DesecApiException("Connection error: " + e.getMessage(), e);
        }
    }

    /**
     * Create a new domain.
     * For free accounts, only one domain is allowed - must delete existing first.
     */
    public DomainCreationResult createDomain(String apiToken, String domainName) throws DesecApiException {
        String fullDomain = ensureFullDomain(domainName);
        log.info("Creating domain: {}", fullDomain);

        // Check existing domains first
        List<DomainInfo> existingDomains = listDomains(apiToken);

        // For free accounts, check if we need to delete an existing domain
        if (!existingDomains.isEmpty()) {
            // Check if the domain already exists
            for (DomainInfo existing : existingDomains) {
                if (existing.name.equalsIgnoreCase(fullDomain)) {
                    log.info("Domain {} already exists", fullDomain);
                    return DomainCreationResult.alreadyExists(existing);
                }
            }

            // Different domain exists - return info about conflict
            log.warn("Account already has domain(s): {}. Free accounts only allow 1 domain.",
                    existingDomains.stream().map(d -> d.name).reduce((a, b) -> a + ", " + b).orElse(""));

            return DomainCreationResult.conflict(existingDomains,
                    "Free account already has a domain. Delete '" + existingDomains.get(0).name +
                            "' first to create '" + fullDomain + "'");
        }

        // Create the domain
        String jsonBody = "{\"name\": \"" + fullDomain + "\"}";

        Request request = new Request.Builder()
                .url(BASE_URL + "/domains/")
                .header("Authorization", "Token " + apiToken)
                .header("Content-Type", "application/json")
                .post(RequestBody.create(jsonBody, JSON))
                .build();

        try (Response response = httpClient.newCall(request).execute()) {
            String responseBody = response.body() != null ? response.body().string() : "";

            if (response.isSuccessful() || response.code() == 201) {
                DomainInfo created = objectMapper.readValue(responseBody, DomainInfo.class);
                log.info("Domain created successfully: {}", created.name);
                return DomainCreationResult.success(created);
            } else if (response.code() == 400 && responseBody.contains("already exists")) {
                // Domain already exists (race condition or owned by another account)
                throw new DesecApiException("Domain already exists or is owned by another account");
            } else if (response.code() == 403) {
                throw new DesecApiException("Domain limit reached. Free accounts only allow 1 domain.");
            } else {
                throw new DesecApiException("Failed to create domain: " + response.code() + " - " + responseBody);
            }
        } catch (IOException e) {
            throw new DesecApiException("Connection error: " + e.getMessage(), e);
        }
    }

    /**
     * Delete a domain.
     * WARNING: This deletes all DNS records in the domain!
     */
    public boolean deleteDomain(String apiToken, String domainName) throws DesecApiException {
        String fullDomain = ensureFullDomain(domainName);
        log.info("Deleting domain: {}", fullDomain);

        Request request = new Request.Builder()
                .url(BASE_URL + "/domains/" + fullDomain + "/")
                .header("Authorization", "Token " + apiToken)
                .delete()
                .build();

        try (Response response = httpClient.newCall(request).execute()) {
            if (response.isSuccessful() || response.code() == 204) {
                log.info("Domain deleted: {}", fullDomain);
                return true;
            } else if (response.code() == 404) {
                log.info("Domain doesn't exist: {}", fullDomain);
                return true; // Already deleted
            } else {
                String responseBody = response.body() != null ? response.body().string() : "";
                throw new DesecApiException("Failed to delete domain: " + response.code() + " - " + responseBody);
            }
        } catch (IOException e) {
            throw new DesecApiException("Connection error: " + e.getMessage(), e);
        }
    }

    /**
     * Switch domain for an account - deletes old domain and creates new one.
     * This is needed for free accounts that can only have 1 domain.
     */
    public DomainSwitchResult switchDomain(String apiToken, String newDomainName) throws DesecApiException {
        String fullNewDomain = ensureFullDomain(newDomainName);
        log.info("Switching to domain: {}", fullNewDomain);

        // Get existing domains
        List<DomainInfo> existingDomains = listDomains(apiToken);

        // Check if new domain already exists
        for (DomainInfo existing : existingDomains) {
            if (existing.name.equalsIgnoreCase(fullNewDomain)) {
                log.info("Domain {} already exists, no switch needed", fullNewDomain);
                return DomainSwitchResult.success(null, existing, "Domain already configured");
            }
        }

        // Delete existing domains
        List<String> deletedDomains = new ArrayList<>();
        for (DomainInfo existing : existingDomains) {
            log.info("Deleting existing domain: {}", existing.name);
            deleteDomain(apiToken, existing.name);
            deletedDomains.add(existing.name);
        }

        // Create new domain
        DomainCreationResult createResult = createDomain(apiToken, fullNewDomain);

        if (createResult.success) {
            String message = deletedDomains.isEmpty() ?
                    "Created domain: " + fullNewDomain :
                    "Deleted " + String.join(", ", deletedDomains) + " and created " + fullNewDomain;
            return DomainSwitchResult.success(deletedDomains, createResult.domain, message);
        } else {
            return DomainSwitchResult.failure("Failed to create new domain: " + createResult.error);
        }
    }

    // ==================== Account Status ====================

    /**
     * Get comprehensive status for a DeSec account.
     * Works with both unrestricted and restricted tokens.
     */
    public AccountStatus getAccountStatus(String apiToken) {
        AccountStatus status = new AccountStatus();

        try {
            // First get domains - this works for all token types
            List<DomainInfo> domains = listDomains(apiToken);
            status.valid = true;
            status.domains = domains;
            status.domainCount = domains.size();

            if (!domains.isEmpty()) {
                status.currentDomain = domains.get(0).name;
            }

            // Try to get account info (may fail for restricted tokens)
            try {
                AccountInfo accountInfo = getAccountInfo(apiToken);
                status.email = accountInfo.email;
                status.created = accountInfo.created;
                status.limitDomains = accountInfo.limitDomains;
                status.canCreateDomain = domains.size() < accountInfo.limitDomains;

                status.message = "Account active" +
                        (domains.isEmpty() ? " (no domains)" : " with domain: " + status.currentDomain);
            } catch (DesecApiException e) {
                // Restricted token - can't get account info
                status.email = "(restricted token)";
                status.limitDomains = 1; // Assume free account limit
                status.canCreateDomain = domains.isEmpty();

                status.message = "Token valid (restricted)" +
                        (domains.isEmpty() ? " - no domains" : " - domain: " + status.currentDomain);
            }

        } catch (DesecApiException e) {
            status.valid = false;
            status.error = e.getMessage();
            status.message = "Error: " + e.getMessage();
        }

        return status;
    }

    /**
     * Check if a specific domain exists and is accessible.
     */
    public boolean checkDomainExists(String apiToken, String domainName) {
        try {
            DomainInfo info = getDomainInfo(apiToken, domainName);
            return info != null;
        } catch (DesecApiException e) {
            return false;
        }
    }

    // ==================== Credentials Helper ====================

    /**
     * Create DesecCredentials object for storing in vault.
     */
    public Credentials.DesecCredentials createCredentials(String name, String apiToken, String domain) {
        Credentials.DesecCredentials creds = new Credentials.DesecCredentials();
        creds.setLabel(name);
        creds.setApiToken(apiToken);
        creds.setDomain(domain);
        return creds;
    }

    /**
     * Update credentials with new domain after switch.
     */
    public void updateCredentialsDomain(Credentials.DesecCredentials credentials, String newDomain) {
        String fullDomain = newDomain.endsWith(".dedyn.io") ? newDomain : newDomain + ".dedyn.io";
        // Store without .dedyn.io suffix for consistency
        credentials.setDomain(newDomain.replace(".dedyn.io", ""));
    }

    // ==================== Helper Methods ====================

    private String ensureFullDomain(String domain) {
        if (domain == null || domain.isEmpty()) {
            return domain;
        }
        return domain.endsWith(".dedyn.io") ? domain : domain + ".dedyn.io";
    }

    // ==================== Data Classes ====================

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class AccountInfo {
        @JsonProperty("email")
        public String email;

        @JsonProperty("created")
        public String created;

        @JsonProperty("limit_domains")
        public int limitDomains;

        @JsonProperty("id")
        public String id;

        @Override
        public String toString() {
            return "AccountInfo{email='" + email + "', limitDomains=" + limitDomains + "}";
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class DomainInfo {
        @JsonProperty("name")
        public String name;

        @JsonProperty("created")
        public String created;

        @JsonProperty("touched")
        public String touched;

        @JsonProperty("minimum_ttl")
        public int minimumTtl;

        @JsonProperty("keys")
        public List<Object> keys;

        @Override
        public String toString() {
            return "DomainInfo{name='" + name + "'}";
        }
    }

    public static class AccountValidationResult {
        public boolean valid;
        public String message;
        public AccountInfo accountInfo;
        public List<DomainInfo> existingDomains = new ArrayList<>();

        public static AccountValidationResult failure(String message) {
            AccountValidationResult result = new AccountValidationResult();
            result.valid = false;
            result.message = message;
            return result;
        }
    }

    public static class DomainCreationResult {
        public boolean success;
        public boolean alreadyExists;
        public boolean hasConflict;
        public DomainInfo domain;
        public List<DomainInfo> conflictingDomains;
        public String error;

        public static DomainCreationResult success(DomainInfo domain) {
            DomainCreationResult result = new DomainCreationResult();
            result.success = true;
            result.domain = domain;
            return result;
        }

        public static DomainCreationResult alreadyExists(DomainInfo domain) {
            DomainCreationResult result = new DomainCreationResult();
            result.success = true;
            result.alreadyExists = true;
            result.domain = domain;
            return result;
        }

        public static DomainCreationResult conflict(List<DomainInfo> conflicting, String message) {
            DomainCreationResult result = new DomainCreationResult();
            result.success = false;
            result.hasConflict = true;
            result.conflictingDomains = conflicting;
            result.error = message;
            return result;
        }

        public static DomainCreationResult failure(String error) {
            DomainCreationResult result = new DomainCreationResult();
            result.success = false;
            result.error = error;
            return result;
        }
    }

    public static class DomainSwitchResult {
        public boolean success;
        public List<String> deletedDomains;
        public DomainInfo newDomain;
        public String message;
        public String error;

        public static DomainSwitchResult success(List<String> deleted, DomainInfo newDomain, String message) {
            DomainSwitchResult result = new DomainSwitchResult();
            result.success = true;
            result.deletedDomains = deleted != null ? deleted : new ArrayList<>();
            result.newDomain = newDomain;
            result.message = message;
            return result;
        }

        public static DomainSwitchResult failure(String error) {
            DomainSwitchResult result = new DomainSwitchResult();
            result.success = false;
            result.error = error;
            return result;
        }
    }

    public static class AccountStatus {
        public boolean valid;
        public String email;
        public String created;
        public int limitDomains;
        public int domainCount;
        public boolean canCreateDomain;
        public String currentDomain;
        public List<DomainInfo> domains = new ArrayList<>();
        public String message;
        public String error;
    }

    public static class DesecApiException extends Exception {
        public DesecApiException(String message) {
            super(message);
        }

        public DesecApiException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
