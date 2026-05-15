package com.agency.mtacontrol.service.cloud;

import com.agency.mtacontrol.model.CloudAccountData;
import com.agency.mtacontrol.model.Vault;
import com.agency.mtacontrol.security.VaultService;
import com.agency.mtacontrol.service.cloud.azure.AuthorizedAzureCloudService;
import com.agency.mtacontrol.service.cloud.azure.AzureCloudService;
import com.agency.mtacontrol.service.cloud.azure.AzureCredentialsManager;
import com.agency.mtacontrol.service.cloud.azure.AzureRBACValidator;
import com.agency.mtacontrol.service.cloud.common.CloudService;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.agency.mtacontrol.security.UserLicense;
import com.agency.mtacontrol.security.UserSession;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Registry for managing multiple cloud accounts and their sessions.
 * Supports multiple AWS and Azure accounts with isolated session management.
 */
public class CloudAccountRegistry {

    private static final Logger log = LoggerFactory.getLogger(CloudAccountRegistry.class);

    // Singleton instance for global access
    private static CloudAccountRegistry instance;

    // All configured accounts
    private final ObservableList<CloudAccount> accounts = FXCollections.observableArrayList();

    // AWS Session managers per account (keyed by account ID)
    private final Map<String, AWSSessionManager> sessionManagers = new ConcurrentHashMap<>();

    // Azure Credentials managers per account (keyed by account ID)
    private final Map<String, AzureCredentialsManager> azureCredentialsManagers = new ConcurrentHashMap<>();

    // Azure Cloud Service instances per account (keyed by account ID)
    private final Map<String, AzureCloudService> azureCloudServices = new ConcurrentHashMap<>();

    // Authorized Azure Cloud Service instances (with authorization checks)
    private final Map<String, AuthorizedAzureCloudService> authorizedAzureCloudServices = new ConcurrentHashMap<>();

    // Currently selected/active account for operations
    private final ObjectProperty<CloudAccount> activeAccount = new SimpleObjectProperty<>();

    // Reference to vault service for persistence
    private VaultService vaultService;
    private boolean loading = false; // Suppress auto-save during loadAccounts()

    // Session cache for persisting AWS sessions across app restarts
    private SessionCacheService sessionCacheService;

    public CloudAccountRegistry() {
        // Set as singleton instance when created
        if (instance == null) {
            instance = this;
        }
    }

    /**
     * Set the vault service for cloud account persistence.
     */
    public void setVaultService(VaultService vaultService) {
        this.vaultService = vaultService;
    }

    /**
     * Set the session cache service for persisting AWS sessions across app restarts.
     */
    public void setSessionCacheService(SessionCacheService sessionCacheService) {
        this.sessionCacheService = sessionCacheService;
    }

    /**
     * Get the singleton instance of the registry.
     * Returns null if no registry has been created yet.
     */
    public static CloudAccountRegistry getInstance() {
        return instance;
    }

    /**
     * Adds a new cloud account to the registry.
     */
    public void addAccount(CloudAccount account) {
        if (account == null) {
            throw new IllegalArgumentException("Account cannot be null");
        }

        // Create session manager for AWS accounts
        if (account.getProvider() == CloudAccount.Provider.AWS) {
            AWSSessionManager sessionManager = new AWSSessionManager();
            // Use multi-role if available, fallback to legacy fields
            account.migrateToMultiRole();
            com.agency.mtacontrol.model.RoleConfig defaultRole = account.getDefaultRole();
            if (defaultRole != null) {
                sessionManager.configureFromRole(defaultRole, account.getRegion());
            } else {
                sessionManager.configure(
                    account.getRoleArn(),
                    account.getMfaSerialNumber(),
                    account.getExternalId(),
                    account.getRegion()
                );
            }

            // Set credentials based on mode
            if (account.isVaultCredentialMode()
                    && account.getVaultAccessKeyId() != null
                    && account.getVaultSecretAccessKey() != null) {
                sessionManager.setBaseCredentialsFromKeys(
                        account.getVaultAccessKeyId(),
                        account.getVaultSecretAccessKey());
            } else if (account.getAwsProfile() != null) {
                sessionManager.setBaseCredentialsFromProfile(account.getAwsProfile());
            }

            // Session duration is set by configureFromRole() from the role's config
            // Only override if no roles exist (legacy mode)
            if (defaultRole == null && account.getSessionDurationMinutes() > 0) {
                sessionManager.setSessionDuration(
                        java.time.Duration.ofMinutes(account.getSessionDurationMinutes()));
            }

            sessionManagers.put(account.getId(), sessionManager);

            // Enable session caching and attempt restore from disk
            if (sessionCacheService != null) {
                sessionManager.setSessionCache(sessionCacheService, account.getId());
                if (sessionManager.restoreCachedSession()) {
                    log.info("Restored cached AWS session for account: {}", account.getAlias());
                }
            }
        }
        // Azure accounts: do NOT pre-create the credentials manager / cloud service
        // at add-time. The Azure SDK is heavy (~30 MB heap + ~10 Netty threads); for
        // AWS-only teams that's pure waste. We build them lazily on first access
        // via getAzureCredentialsManager() / getAzureCloudService().

        accounts.add(account);

        // Only auto-set active if the user has nothing selected yet (first load).
        // We intentionally do NOT auto-switch to "isDefault" accounts on subsequent
        // adds, because addAccount() is called for every account during loadAccounts(),
        // which runs on every team-sync pull. Honoring isDefault there would silently
        // flip the current user's account selection to whatever another teammate
        // marked as default in the shared vault — that's the bug behind "I'm
        // suddenly looking at someone else's EIPs" reports.
        if (getActiveAccount() == null) {
            setActiveAccount(account);
        }

        log.info("Added cloud account: {} ({})", account.getAlias(), account.getProvider());
        saveAccounts();
    }

    /**
     * Removes an account from the registry.
     */
    public void removeAccount(CloudAccount account) {
        if (account == null) return;

        // End AWS session if active
        AWSSessionManager sessionManager = sessionManagers.remove(account.getId());
        if (sessionManager != null && sessionManager.hasActiveSession()) {
            sessionManager.endSession();
        }

        // Clear Azure credentials if present
        AzureCredentialsManager azureManager = azureCredentialsManagers.remove(account.getId());
        if (azureManager != null) {
            azureManager.clearCredentials();
        }
        azureCloudServices.remove(account.getId());
        authorizedAzureCloudServices.remove(account.getId());

        accounts.remove(account);

        // If removed account was active, select another
        if (account.equals(activeAccount.get())) {
            if (!accounts.isEmpty()) {
                setActiveAccount(accounts.get(0));
            } else {
                activeAccount.set(null);
            }
        }

        log.info("Removed cloud account: {}", account.getAlias());
        saveAccounts();
    }

    /**
     * Updates an existing account configuration.
     */
    public void updateAccount(CloudAccount account) {
        if (account.getProvider() == CloudAccount.Provider.AWS) {
            AWSSessionManager sessionManager = sessionManagers.get(account.getId());
            if (sessionManager != null) {
                // Use multi-role if available, fallback to legacy
                account.migrateToMultiRole();
                com.agency.mtacontrol.model.RoleConfig defaultRole = account.getDefaultRole();
                if (defaultRole != null) {
                    sessionManager.configureFromRole(defaultRole, account.getRegion());
                } else {
                    sessionManager.configure(
                        account.getRoleArn(),
                        account.getMfaSerialNumber(),
                        account.getExternalId(),
                        account.getRegion()
                    );
                }

                // Set credentials based on mode
                if (account.isVaultCredentialMode()
                        && account.getVaultAccessKeyId() != null
                        && account.getVaultSecretAccessKey() != null) {
                    sessionManager.setBaseCredentialsFromKeys(
                            account.getVaultAccessKeyId(),
                            account.getVaultSecretAccessKey());
                } else if (account.getAwsProfile() != null) {
                    sessionManager.setBaseCredentialsFromProfile(account.getAwsProfile());
                }

                // Session duration is set by configureFromRole() from the role's config
                if (defaultRole == null && account.getSessionDurationMinutes() > 0) {
                    sessionManager.setSessionDuration(
                            java.time.Duration.ofMinutes(account.getSessionDurationMinutes()));
                }
            }
        } else if (account.getProvider() == CloudAccount.Provider.AZURE) {
            // If the Azure manager has already been lazily instantiated, reconfigure
            // it in place. If not, we don't force-create it — it'll pick up the
            // latest CloudAccount config the next time someone calls
            // getAzureCredentialsManager().
            AzureCredentialsManager credentialsManager = azureCredentialsManagers.get(account.getId());
            if (credentialsManager != null) {
                credentialsManager.configureFromAccount(account);
            }
        }

        log.info("Updated cloud account: {}", account.getAlias());
        saveAccounts();
    }

    /**
     * Gets all registered accounts.
     */
    public ObservableList<CloudAccount> getAccounts() {
        return accounts;
    }

    /**
     * Gets an account by ID.
     */
    public Optional<CloudAccount> getAccount(String id) {
        return accounts.stream()
                .filter(a -> a.getId().equals(id))
                .findFirst();
    }

    /**
     * Gets an account by alias.
     */
    public Optional<CloudAccount> getAccountByAlias(String alias) {
        return accounts.stream()
                .filter(a -> alias.equals(a.getAlias()))
                .findFirst();
    }

    /**
     * Gets the currently active account.
     */
    public CloudAccount getActiveAccount() {
        return activeAccount.get();
    }

    /**
     * Sets the active account for operations.
     * Rejects if the current user does not have access to the account.
     *
     * @return true if the active account changed, false if blocked by ACL
     */
    public boolean setActiveAccount(CloudAccount account) {
        if (account != null) {
            UserLicense license = getCurrentLicense();
            if (license != null && !license.canAccessAccount(account.getId())) {
                log.warn("User {} denied access to account: {}", license.getUsername(), account.getAlias());
                // Show a toast so the user knows the click did nothing —
                // silent rejection used to look like the dropdown was frozen.
                try {
                    javafx.application.Platform.runLater(() ->
                            com.agency.mtacontrol.ui.components.ToastNotification.warning(
                                    "Access denied to '" + account.getAlias()
                                  + "' — your account is not authorized for this cloud account."));
                } catch (Throwable ignored) { /* headless tests, etc. */ }
                return false;
            }
        }
        activeAccount.set(account);
        if (account != null) {
            account.setLastUsed(Instant.now());
            log.info("Active account set to: {}", account.getAlias());
        }
        return true;
    }

    /**
     * Gets the active account property (for binding).
     */
    public ObjectProperty<CloudAccount> activeAccountProperty() {
        return activeAccount;
    }

    /**
     * Gets the AWS session manager for a specific account.
     */
    public AWSSessionManager getSessionManager(CloudAccount account) {
        if (account == null) return null;
        return sessionManagers.get(account.getId());
    }

    /**
     * Gets the AWS session manager for the active account.
     */
    public AWSSessionManager getActiveSessionManager() {
        CloudAccount active = activeAccount.get();
        return active != null ? sessionManagers.get(active.getId()) : null;
    }

    /**
     * Gets (lazily creating if needed) the Azure credentials manager for a specific account.
     * The Azure SDK is heavy — we only pay the cost when the user actually touches Azure.
     */
    public AzureCredentialsManager getAzureCredentialsManager(CloudAccount account) {
        if (account == null) return null;
        if (account.getProvider() != CloudAccount.Provider.AZURE) return null;
        return azureCredentialsManagers.computeIfAbsent(account.getId(), id -> {
            log.info("Lazily creating Azure credentials manager for account: {}", account.getAlias());
            AzureCredentialsManager cm = new AzureCredentialsManager();
            cm.configureFromAccount(account);
            return cm;
        });
    }

    /**
     * Gets the Azure credentials manager for the active account (lazy).
     */
    public AzureCredentialsManager getActiveAzureCredentialsManager() {
        CloudAccount active = activeAccount.get();
        return active != null ? getAzureCredentialsManager(active) : null;
    }

    /**
     * Gets (lazily creating if needed) the Azure cloud service for a specific account.
     */
    public AzureCloudService getAzureCloudService(CloudAccount account) {
        if (account == null) return null;
        if (account.getProvider() != CloudAccount.Provider.AZURE) return null;
        return azureCloudServices.computeIfAbsent(account.getId(), id -> {
            AzureCredentialsManager cm = getAzureCredentialsManager(account);
            return cm != null ? new AzureCloudService(cm) : null;
        });
    }

    /**
     * Gets the Azure cloud service for the active account (lazy).
     */
    public AzureCloudService getActiveAzureCloudService() {
        CloudAccount active = activeAccount.get();
        return active != null ? getAzureCloudService(active) : null;
    }

    /**
     * Gets the authorized Azure cloud service for a specific account.
     * This service includes authorization checks for all operations at two levels:
     * 1. Application-level (user permissions in MTA Control Center)
     * 2. Azure-level (Azure RBAC for the connected credentials)
     */
    public AuthorizedAzureCloudService getAuthorizedAzureCloudService(CloudAccount account) {
        if (account == null) return null;

        return authorizedAzureCloudServices.computeIfAbsent(account.getId(), id -> {
            AzureCloudService baseService = azureCloudServices.get(id);
            if (baseService == null) return null;

            AzureCredentialsManager credentialsManager = azureCredentialsManagers.get(id);

            AuthorizedAzureCloudService authorizedService = new AuthorizedAzureCloudService(
                    baseService,
                    account.getAzureSubscriptionId(),
                    account.getAzureResourceGroup()
            );

            // Set up Azure RBAC validator for Azure-level permission checks
            if (credentialsManager != null) {
                AzureRBACValidator rbacValidator = new AzureRBACValidator(credentialsManager);
                authorizedService.setAzureRbacValidator(rbacValidator);
            }

            return authorizedService;
        });
    }

    /**
     * Enable or disable Azure RBAC enforcement for an account.
     */
    public void setEnforceAzureRbac(CloudAccount account, boolean enforce) {
        AuthorizedAzureCloudService service = authorizedAzureCloudServices.get(account.getId());
        if (service != null) {
            service.setEnforceAzureRbac(enforce);
        }
    }

    /**
     * Get Azure permission summary for an account's credentials.
     */
    public AzureRBACValidator.AzurePermissionSummary getAzurePermissionSummary(CloudAccount account) {
        AuthorizedAzureCloudService service = authorizedAzureCloudServices.get(account.getId());
        if (service != null) {
            return service.getAzurePermissionSummary();
        }
        return null;
    }

    /**
     * Gets the authorized Azure cloud service for the active account.
     * This service includes authorization checks for all operations.
     */
    public AuthorizedAzureCloudService getActiveAuthorizedAzureCloudService() {
        CloudAccount active = activeAccount.get();
        return active != null ? getAuthorizedAzureCloudService(active) : null;
    }

    /**
     * Sets the client secret for an Azure account.
     */
    public void setAzureClientSecret(CloudAccount account, String clientSecret) {
        AzureCredentialsManager manager = azureCredentialsManagers.get(account.getId());
        if (manager != null) {
            manager.setClientSecret(clientSecret);
        }
    }

    /**
     * Checks if the active account has an active session/connection.
     */
    public boolean hasActiveSession() {
        CloudAccount active = activeAccount.get();
        if (active == null) return false;

        if (active.getProvider() == CloudAccount.Provider.AWS) {
            AWSSessionManager manager = sessionManagers.get(active.getId());
            return manager != null && manager.hasActiveSession();
        } else if (active.getProvider() == CloudAccount.Provider.AZURE) {
            AzureCredentialsManager manager = azureCredentialsManagers.get(active.getId());
            return manager != null && manager.isConfigured();
        }
        return false;
    }

    /**
     * Checks if a specific account has an active session/connection.
     */
    public boolean hasActiveSession(CloudAccount account) {
        if (account == null) return false;

        if (account.getProvider() == CloudAccount.Provider.AWS) {
            AWSSessionManager manager = sessionManagers.get(account.getId());
            return manager != null && manager.hasActiveSession();
        } else if (account.getProvider() == CloudAccount.Provider.AZURE) {
            AzureCredentialsManager manager = azureCredentialsManagers.get(account.getId());
            return manager != null && manager.isConfigured();
        }
        return false;
    }

    /**
     * Checks if any account has an active session/connection.
     */
    public boolean hasAnyActiveSession() {
        // Check AWS sessions
        boolean hasAwsSession = sessionManagers.values().stream()
                .anyMatch(AWSSessionManager::hasActiveSession);
        // Check Azure connections
        boolean hasAzureSession = azureCredentialsManagers.values().stream()
                .anyMatch(AzureCredentialsManager::isConfigured);
        return hasAwsSession || hasAzureSession;
    }

    /**
     * Gets all accounts with active sessions/connections.
     */
    public ObservableList<CloudAccount> getAccountsWithActiveSessions() {
        ObservableList<CloudAccount> active = FXCollections.observableArrayList();
        for (CloudAccount account : accounts) {
            if (hasActiveSession(account)) {
                active.add(account);
            }
        }
        return active;
    }

    /**
     * Gets the number of accounts with active sessions/connections.
     */
    public int getActiveSessionCount() {
        int count = 0;
        // Count AWS active sessions
        count += (int) sessionManagers.values().stream()
                .filter(AWSSessionManager::hasActiveSession)
                .count();
        // Count Azure configured connections
        count += (int) azureCredentialsManagers.values().stream()
                .filter(AzureCredentialsManager::isConfigured)
                .count();
        return count;
    }

    /**
     * Clears all session credentials from memory on app shutdown.
     * Preserves encrypted session cache on disk so sessions survive restarts.
     */
    public void endAllSessions() {
        // Clear AWS sessions from memory (preserve disk cache for restart)
        sessionManagers.values().forEach(manager -> {
            if (manager.hasActiveSession()) {
                manager.clearFromMemory();
            }
        });
        // Clear Azure credentials
        azureCredentialsManagers.values().forEach(AzureCredentialsManager::clearCredentials);
        log.info("All cloud sessions cleared from memory (caches preserved)");
    }

    /**
     * Gets session info summary for display.
     */
    public String getSessionSummary() {
        int total = accounts.size();
        int active = getActiveSessionCount();

        if (total == 0) {
            return "No accounts configured";
        } else if (active == 0) {
            return total + " account" + (total > 1 ? "s" : "") + " • Not connected";
        } else {
            return active + "/" + total + " connected";
        }
    }

    /**
     * Checks if any account is configured.
     */
    public boolean hasConfiguredAccounts() {
        return accounts.stream().anyMatch(CloudAccount::isConfigured);
    }

    /**
     * Gets the remaining session time for the active account.
     * For Azure accounts, returns a large duration since they don't have session expiration.
     */
    public Duration getActiveSessionRemainingTime() {
        CloudAccount active = activeAccount.get();
        if (active == null) return Duration.ZERO;

        if (active.getProvider() == CloudAccount.Provider.AWS) {
            AWSSessionManager manager = sessionManagers.get(active.getId());
            return manager != null ? manager.getRemainingSessionTime() : Duration.ZERO;
        } else if (active.getProvider() == CloudAccount.Provider.AZURE) {
            // Azure Service Principal tokens don't expire in the same way
            AzureCredentialsManager manager = azureCredentialsManagers.get(active.getId());
            return manager != null && manager.isConfigured() ? Duration.ofHours(24) : Duration.ZERO;
        }
        return Duration.ZERO;
    }

    /**
     * Gets the cloud service for an account (works with any provider).
     */
    public CloudService getCloudService(CloudAccount account) {
        if (account == null) return null;

        if (account.getProvider() == CloudAccount.Provider.AZURE) {
            return azureCloudServices.get(account.getId());
        }
        // For AWS, the cloud service is managed differently through EC2ClientFactory
        return null;
    }

    /**
     * Gets the cloud service for the active account.
     */
    public CloudService getActiveCloudService() {
        return getCloudService(activeAccount.get());
    }

    /**
     * Gets all AWS accounts.
     */
    public ObservableList<CloudAccount> getAwsAccounts() {
        ObservableList<CloudAccount> awsAccounts = FXCollections.observableArrayList();
        for (CloudAccount account : accounts) {
            if (account.getProvider() == CloudAccount.Provider.AWS) {
                awsAccounts.add(account);
            }
        }
        return awsAccounts;
    }

    /**
     * Gets all Azure accounts.
     */
    public ObservableList<CloudAccount> getAzureAccounts() {
        ObservableList<CloudAccount> azureAccounts = FXCollections.observableArrayList();
        for (CloudAccount account : accounts) {
            if (account.getProvider() == CloudAccount.Provider.AZURE) {
                azureAccounts.add(account);
            }
        }
        return azureAccounts;
    }

    // ==================== User-Scoped Access ====================

    /**
     * Gets the current user's license from the active session, or null if none.
     */
    private UserLicense getCurrentLicense() {
        UserSession session = UserSession.getInstance();
        return session != null && session.isAuthenticated() ? session.getCurrentLicense() : null;
    }

    /**
     * Gets accounts visible to the current user.
     * ADMIN/SUPER_ADMIN see all. Non-admin users see only the accounts
     * in their allowedAccountIds set. Null/empty set = no visible accounts.
     * (The previous behaviour — null meant "unrestricted" — was the root
     * cause of operators seeing every account when admins forgot to tick
     * specific ones.)
     */
    public ObservableList<CloudAccount> getVisibleAccounts() {
        UserLicense license = getCurrentLicense();
        if (license == null) return FXCollections.observableArrayList();
        // Admin shortcut: return the full backing list for live updates.
        if (license.getRole() == com.agency.mtacontrol.security.Role.ADMIN
                || license.getRole() == com.agency.mtacontrol.security.Role.SUPER_ADMIN) {
            return accounts;
        }
        // Non-admin: always filter via canAccessAccount — which now
        // returns false on null/empty set, matching UserLicense's safe
        // default.
        ObservableList<CloudAccount> visible = FXCollections.observableArrayList();
        for (CloudAccount account : accounts) {
            if (license.canAccessAccount(account.getId())) {
                visible.add(account);
            }
        }
        return visible;
    }

    /**
     * Enforce account access: if the active account is not accessible to the current user,
     * switch to the first visible account. Called after login/user switch.
     */
    public void enforceAccountAccess() {
        CloudAccount active = activeAccount.get();
        ObservableList<CloudAccount> visible = getVisibleAccounts();
        UserLicense license = getCurrentLicense();

        log.info("Enforcing account access — total: {}, visible: {}, role: {}, allowedIds: {}",
                accounts.size(), visible.size(),
                license != null ? license.getRole() : "none",
                license != null ? license.getAllowedAccountIds() : "null");

        if (active != null && !visible.contains(active)) {
            // Current user can't access the active account — switch
            if (!visible.isEmpty()) {
                setActiveAccount(visible.get(0));
                log.info("Switched to accessible account: {}", visible.get(0).getAlias());
            } else {
                activeAccount.set(null);
                log.info("No accessible accounts for current user");
            }
        } else if (active == null && !visible.isEmpty()) {
            setActiveAccount(visible.get(0));
        }
    }

    /**
     * Check if the current user can access the currently active account.
     * Delegates to {@link UserLicense#canAccessAccount} which now treats
     * null/empty allowed-ids as "no access" for non-admin users.
     */
    public boolean canCurrentUserAccessActiveAccount() {
        CloudAccount active = activeAccount.get();
        if (active == null) return false;
        UserLicense license = getCurrentLicense();
        if (license == null) return false;
        return license.canAccessAccount(active.getId());
    }

    /**
     * Gets AWS accounts visible to the current user.
     */
    public ObservableList<CloudAccount> getVisibleAwsAccounts() {
        ObservableList<CloudAccount> result = FXCollections.observableArrayList();
        for (CloudAccount account : getVisibleAccounts()) {
            if (account.getProvider() == CloudAccount.Provider.AWS) {
                result.add(account);
            }
        }
        return result;
    }

    /**
     * Gets Azure accounts visible to the current user.
     */
    public ObservableList<CloudAccount> getVisibleAzureAccounts() {
        ObservableList<CloudAccount> result = FXCollections.observableArrayList();
        for (CloudAccount account : getVisibleAccounts()) {
            if (account.getProvider() == CloudAccount.Provider.AZURE) {
                result.add(account);
            }
        }
        return result;
    }

    // ==================== Persistence ====================

    /**
     * Save all cloud accounts to the encrypted vault.
     */
    public void saveAccounts() {
        if (loading) return;
        if (vaultService == null || !vaultService.isUnlocked()) {
            log.warn("Cannot save cloud accounts: vault not available");
            return;
        }
        try {
            Vault vault = vaultService.getCurrentVault();
            if (vault == null) return;

            List<CloudAccountData> dataList = new ArrayList<>();
            for (CloudAccount account : accounts) {
                dataList.add(CloudAccountData.fromCloudAccount(account));
            }
            vault.setCloudAccounts(dataList);
            vaultService.saveCurrentVaultAsync();
            log.info("Saved {} cloud accounts to vault", dataList.size());
        } catch (Exception e) {
            log.error("Failed to save cloud accounts to vault", e);
        }
    }

    /**
     * Load cloud accounts from the encrypted vault.
     * Skips accounts that already exist in the registry (e.g., legacy default account).
     */
    public void loadAccounts() {
        if (vaultService == null || !vaultService.isUnlocked()) {
            log.warn("Cannot load cloud accounts: vault not available");
            return;
        }
        try {
            Vault vault = vaultService.getCurrentVault();
            if (vault == null) return;

            List<CloudAccountData> dataList = vault.getCloudAccounts();
            if (dataList == null || dataList.isEmpty()) {
                log.debug("No cloud accounts found in vault");
                return;
            }

            loading = true;
            int loaded = 0;
            try {
                for (CloudAccountData data : dataList) {
                    // Skip if an account with same alias and provider already exists
                    boolean exists = accounts.stream().anyMatch(a ->
                            a.getAlias() != null && a.getAlias().equals(data.getAlias())
                            && a.getProvider().name().equals(data.getProvider()));
                    if (exists) {
                        log.debug("Skipping duplicate cloud account: {}", data.getAlias());
                        continue;
                    }

                    CloudAccount account = data.toCloudAccount();
                    addAccount(account);
                    loaded++;
                }
            } finally {
                loading = false;
            }
            log.info("Loaded {} cloud accounts from vault", loaded);
        } catch (Exception e) {
            log.error("Failed to load cloud accounts from vault", e);
        }
    }
}
