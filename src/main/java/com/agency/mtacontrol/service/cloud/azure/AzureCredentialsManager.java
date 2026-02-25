package com.agency.mtacontrol.service.cloud.azure;

import com.agency.mtacontrol.service.cloud.CloudAccount;
import com.agency.mtacontrol.service.cloud.common.ConnectionTestResult;
import com.azure.core.credential.TokenCredential;
import com.azure.core.management.AzureEnvironment;
import com.azure.core.management.profile.AzureProfile;
import com.azure.identity.AzureCliCredentialBuilder;
import com.azure.identity.ClientCertificateCredentialBuilder;
import com.azure.identity.ClientSecretCredentialBuilder;
import com.azure.identity.DefaultAzureCredentialBuilder;
import com.azure.identity.DeviceCodeCredentialBuilder;
import com.azure.identity.DeviceCodeInfo;
import com.azure.identity.InteractiveBrowserCredentialBuilder;
import com.azure.identity.ManagedIdentityCredentialBuilder;
import com.azure.resourcemanager.AzureResourceManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.time.Instant;
import java.util.function.Consumer;

/**
 * Manages Azure credentials and authentication.
 * Supports multiple authentication methods including MFA-enabled options:
 * - Service Principal (Client ID/Secret) - No MFA, for automation
 * - Device Code Flow - MFA supported, user authenticates in browser
 * - Interactive Browser - MFA supported, opens browser automatically
 * - Azure CLI - MFA supported if user logged in with MFA via 'az login'
 */
public class AzureCredentialsManager {

    private static final Logger logger = LoggerFactory.getLogger(AzureCredentialsManager.class);

    // Default Azure AD app for device code flow (Microsoft Azure CLI)
    private static final String AZURE_CLI_CLIENT_ID = "04b07795-8ddb-461a-bbee-02f9e1bf7b46";

    public enum AuthMethod {
        // Most secure - no credentials needed
        MANAGED_IDENTITY("Managed Identity (Most Secure)", "Auto-detect when running in Azure VM/App Service", true),

        // Certificate-based - more secure than secrets
        CERTIFICATE("Certificate Auth (High Security)", "X.509 certificate for Service Principal", false),

        // Interactive with MFA
        DEVICE_CODE("Device Code Flow (MFA)", "Authenticate via browser with MFA support", true),
        INTERACTIVE_BROWSER("Interactive Browser (MFA)", "Opens browser for authentication", true),
        AZURE_CLI("Azure CLI (MFA)", "Uses existing 'az login' session", true),

        // Secret-based (less secure)
        SERVICE_PRINCIPAL("Service Principal (Secret)", "Client ID + Secret for automation", false),

        // Auto-detect
        DEFAULT_CREDENTIAL("Auto-detect", "Tries multiple methods automatically", true);

        private final String displayName;
        private final String description;
        private final boolean supportsMfa;

        AuthMethod(String displayName, String description, boolean supportsMfa) {
            this.displayName = displayName;
            this.description = description;
            this.supportsMfa = supportsMfa;
        }

        public String getDisplayName() {
            return displayName;
        }

        public String getDescription() {
            return description;
        }

        public boolean supportsMfa() {
            return supportsMfa;
        }
    }

    private String tenantId;
    private String clientId;
    private String clientSecret;
    private String subscriptionId;
    private AuthMethod authMethod = AuthMethod.DEVICE_CODE; // Default to MFA-enabled method

    // Certificate-based authentication fields
    private String certificatePath;
    private String certificatePassword;

    // Managed Identity fields
    private String managedIdentityClientId; // Optional - for user-assigned managed identity

    private TokenCredential credential;
    private AzureProfile profile;
    private AzureResourceManager azureResourceManager;

    // Session tracking
    private Instant sessionStartTime;
    private Instant sessionExpiryTime;
    private boolean authenticated = false;

    // Device code callback for UI integration
    private Consumer<DeviceCodeInfo> deviceCodeCallback;

    public AzureCredentialsManager() {
    }

    /**
     * Configure with Managed Identity (most secure - for apps running in Azure).
     * Uses system-assigned managed identity by default.
     */
    public void configureManagedIdentity(String subscriptionId) {
        this.subscriptionId = subscriptionId;
        this.managedIdentityClientId = null; // System-assigned
        this.authMethod = AuthMethod.MANAGED_IDENTITY;
        clearCachedClients();
    }

    /**
     * Configure with User-Assigned Managed Identity.
     */
    public void configureManagedIdentity(String subscriptionId, String clientId) {
        this.subscriptionId = subscriptionId;
        this.managedIdentityClientId = clientId;
        this.authMethod = AuthMethod.MANAGED_IDENTITY;
        clearCachedClients();
    }

    /**
     * Configure with Certificate-based authentication (high security).
     */
    public void configureCertificate(String tenantId, String clientId, String certificatePath,
                                      String certificatePassword, String subscriptionId) {
        this.tenantId = tenantId;
        this.clientId = clientId;
        this.certificatePath = certificatePath;
        this.certificatePassword = certificatePassword;
        this.subscriptionId = subscriptionId;
        this.authMethod = AuthMethod.CERTIFICATE;
        clearCachedClients();
    }

    /**
     * Configure with Service Principal credentials (secret-based).
     */
    public void configureServicePrincipal(String tenantId, String clientId, String clientSecret, String subscriptionId) {
        this.tenantId = tenantId;
        this.clientId = clientId;
        this.clientSecret = clientSecret;
        this.subscriptionId = subscriptionId;
        this.authMethod = AuthMethod.SERVICE_PRINCIPAL;
        clearCachedClients();
    }

    /**
     * Configure for Device Code Flow (MFA supported).
     */
    public void configureDeviceCode(String tenantId, String subscriptionId) {
        this.tenantId = tenantId;
        this.subscriptionId = subscriptionId;
        this.authMethod = AuthMethod.DEVICE_CODE;
        clearCachedClients();
    }

    /**
     * Configure for Interactive Browser authentication (MFA supported).
     */
    public void configureInteractiveBrowser(String tenantId, String subscriptionId) {
        this.tenantId = tenantId;
        this.subscriptionId = subscriptionId;
        this.authMethod = AuthMethod.INTERACTIVE_BROWSER;
        clearCachedClients();
    }

    /**
     * Configure to use Azure CLI authentication (MFA if logged in with MFA).
     */
    public void configureAzureCli(String subscriptionId) {
        this.subscriptionId = subscriptionId;
        this.authMethod = AuthMethod.AZURE_CLI;
        clearCachedClients();
    }

    /**
     * Configure with Default Azure Credential (auto-detect).
     */
    public void configureDefaultCredential(String subscriptionId) {
        this.subscriptionId = subscriptionId;
        this.authMethod = AuthMethod.DEFAULT_CREDENTIAL;
        clearCachedClients();
    }

    /**
     * Configure from a CloudAccount.
     */
    public void configureFromAccount(CloudAccount account) {
        if (account.getProvider() != CloudAccount.Provider.AZURE) {
            throw new IllegalArgumentException("Account must be an Azure account");
        }

        this.tenantId = account.getAzureTenantId();
        this.clientId = account.getAzureClientId();
        this.subscriptionId = account.getAzureSubscriptionId();

        // Determine auth method based on what's configured
        String authMethodStr = account.getAzureAuthMethod();
        if (authMethodStr != null) {
            try {
                this.authMethod = AuthMethod.valueOf(authMethodStr);
            } catch (IllegalArgumentException e) {
                // Default based on available credentials
                this.authMethod = determineAuthMethod();
            }
        } else {
            this.authMethod = determineAuthMethod();
        }

        clearCachedClients();
    }

    private AuthMethod determineAuthMethod() {
        // If client ID and tenant are set but no secret, assume device code
        if (tenantId != null && clientId != null && clientSecret == null) {
            return AuthMethod.DEVICE_CODE;
        }
        // If only tenant is set, use device code
        if (tenantId != null && clientId == null) {
            return AuthMethod.DEVICE_CODE;
        }
        // If client secret is available, use service principal
        if (tenantId != null && clientId != null && clientSecret != null) {
            return AuthMethod.SERVICE_PRINCIPAL;
        }
        // Default to Azure CLI if nothing else
        return AuthMethod.AZURE_CLI;
    }

    /**
     * Set callback for device code display (called when user needs to enter code).
     */
    public void setDeviceCodeCallback(Consumer<DeviceCodeInfo> callback) {
        this.deviceCodeCallback = callback;
    }

    /**
     * Set the client secret (for Service Principal auth).
     */
    public void setClientSecret(String clientSecret) {
        this.clientSecret = clientSecret;
        clearCachedClients();
    }

    /**
     * Set the auth method.
     */
    public void setAuthMethod(AuthMethod authMethod) {
        this.authMethod = authMethod;
        clearCachedClients();
    }

    /**
     * Get the Azure token credential.
     */
    public TokenCredential getCredential() {
        if (credential == null) {
            credential = createCredential();
        }
        return credential;
    }

    /**
     * Get the Azure profile.
     */
    public AzureProfile getProfile() {
        if (profile == null) {
            profile = new AzureProfile(tenantId, subscriptionId, AzureEnvironment.AZURE);
        }
        return profile;
    }

    /**
     * Get the Azure Resource Manager client.
     */
    public AzureResourceManager getAzureResourceManager() {
        if (azureResourceManager == null) {
            azureResourceManager = AzureResourceManager
                    .authenticate(getCredential(), getProfile())
                    .withSubscription(subscriptionId);
        }
        return azureResourceManager;
    }

    /**
     * Test the connection to Azure and authenticate.
     */
    public ConnectionTestResult testConnection() {
        try {
            logger.info("Testing Azure connection with auth method: {}", authMethod);

            AzureResourceManager azure = getAzureResourceManager();

            // Try to get subscription info as a test
            String subId = azure.subscriptionId();
            String subName = azure.getCurrentSubscription().displayName();

            // Mark as authenticated
            authenticated = true;
            sessionStartTime = Instant.now();
            // Azure tokens typically last 1 hour, but can be refreshed automatically
            sessionExpiryTime = sessionStartTime.plus(Duration.ofHours(1));

            logger.info("Azure connection successful. Subscription: {} ({})", subName, subId);

            return ConnectionTestResult.success(subId, subName, "Global");

        } catch (Exception e) {
            logger.error("Azure connection test failed", e);
            authenticated = false;
            return ConnectionTestResult.failure("Azure connection failed: " + e.getMessage(), e);
        }
    }

    /**
     * Verify permissions by checking if we can list resource groups.
     */
    public ConnectionTestResult verifyPermissions() {
        try {
            logger.info("Verifying Azure permissions...");

            AzureResourceManager azure = getAzureResourceManager();

            // Try to list resource groups (requires Reader permission at minimum)
            long count = azure.resourceGroups().list().stream().count();

            logger.info("Permission check passed. Found {} resource groups.", count);

            return ConnectionTestResult.successWithMessage(
                    subscriptionId,
                    "Global",
                    String.format("Verified access to %d resource groups", count)
            );

        } catch (Exception e) {
            logger.error("Azure permission verification failed", e);
            return ConnectionTestResult.failure("Permission verification failed: " + e.getMessage(), e);
        }
    }

    private TokenCredential createCredential() {
        switch (authMethod) {
            case MANAGED_IDENTITY:
                return createManagedIdentityCredential();

            case CERTIFICATE:
                return createCertificateCredential();

            case SERVICE_PRINCIPAL:
                return createServicePrincipalCredential();

            case DEVICE_CODE:
                return createDeviceCodeCredential();

            case INTERACTIVE_BROWSER:
                return createInteractiveBrowserCredential();

            case AZURE_CLI:
                return createAzureCliCredential();

            case DEFAULT_CREDENTIAL:
            default:
                return createDefaultCredential();
        }
    }

    private TokenCredential createManagedIdentityCredential() {
        logger.info("Creating Managed Identity credential (most secure method)");

        ManagedIdentityCredentialBuilder builder = new ManagedIdentityCredentialBuilder();

        // If client ID is specified, use user-assigned managed identity
        if (managedIdentityClientId != null && !managedIdentityClientId.isEmpty()) {
            builder.clientId(managedIdentityClientId);
            logger.debug("Using user-assigned managed identity: {}", managedIdentityClientId);
        } else {
            logger.debug("Using system-assigned managed identity");
        }

        return builder.build();
    }

    private TokenCredential createCertificateCredential() {
        if (tenantId == null || clientId == null || certificatePath == null) {
            throw new IllegalStateException("Certificate auth requires tenantId, clientId, and certificatePath");
        }

        logger.info("Creating Certificate credential for tenant: {} (high security)", tenantId);

        ClientCertificateCredentialBuilder builder = new ClientCertificateCredentialBuilder()
                .tenantId(tenantId)
                .clientId(clientId);

        // Check if it's a PFX/P12 file (with password) or PEM file (no password)
        if (certificatePath.toLowerCase().endsWith(".pem")) {
            builder.pemCertificate(certificatePath);
        } else {
            // PFX/P12 format
            if (certificatePassword != null && !certificatePassword.isEmpty()) {
                builder.pfxCertificate(certificatePath, certificatePassword);
            } else {
                builder.pfxCertificate(certificatePath);
            }
        }

        return builder.build();
    }

    private TokenCredential createServicePrincipalCredential() {
        if (tenantId == null || clientId == null || clientSecret == null) {
            throw new IllegalStateException("Service Principal requires tenantId, clientId, and clientSecret");
        }

        logger.debug("Creating Service Principal credential for tenant: {}", tenantId);

        return new ClientSecretCredentialBuilder()
                .tenantId(tenantId)
                .clientId(clientId)
                .clientSecret(clientSecret)
                .build();
    }

    private TokenCredential createDeviceCodeCredential() {
        logger.debug("Creating Device Code credential for tenant: {}", tenantId);

        DeviceCodeCredentialBuilder builder = new DeviceCodeCredentialBuilder()
                .clientId(AZURE_CLI_CLIENT_ID); // Use Azure CLI client ID for broad access

        if (tenantId != null) {
            builder.tenantId(tenantId);
        }

        // Set up the device code challenge callback
        builder.challengeConsumer(deviceCodeInfo -> {
            logger.info("Device code authentication required:");
            logger.info("  Message: {}", deviceCodeInfo.getMessage());
            logger.info("  User code: {}", deviceCodeInfo.getUserCode());
            logger.info("  Verification URL: {}", deviceCodeInfo.getVerificationUrl());

            // Call the UI callback if set
            if (deviceCodeCallback != null) {
                deviceCodeCallback.accept(deviceCodeInfo);
            }
        });

        return builder.build();
    }

    private TokenCredential createInteractiveBrowserCredential() {
        logger.debug("Creating Interactive Browser credential for tenant: {}", tenantId);

        InteractiveBrowserCredentialBuilder builder = new InteractiveBrowserCredentialBuilder()
                .clientId(AZURE_CLI_CLIENT_ID);

        if (tenantId != null) {
            builder.tenantId(tenantId);
        }

        return builder.build();
    }

    private TokenCredential createAzureCliCredential() {
        logger.debug("Creating Azure CLI credential");

        AzureCliCredentialBuilder builder = new AzureCliCredentialBuilder();

        if (tenantId != null) {
            builder.tenantId(tenantId);
        }

        return builder.build();
    }

    private TokenCredential createDefaultCredential() {
        logger.debug("Creating Default Azure credential");

        DefaultAzureCredentialBuilder builder = new DefaultAzureCredentialBuilder();

        if (tenantId != null) {
            builder.tenantId(tenantId);
        }

        return builder.build();
    }

    private void clearCachedClients() {
        this.credential = null;
        this.profile = null;
        this.azureResourceManager = null;
        this.authenticated = false;
    }

    // Getters

    public String getTenantId() {
        return tenantId;
    }

    public void setTenantId(String tenantId) {
        this.tenantId = tenantId;
        clearCachedClients();
    }

    public String getClientId() {
        return clientId;
    }

    public void setClientId(String clientId) {
        this.clientId = clientId;
        clearCachedClients();
    }

    public String getSubscriptionId() {
        return subscriptionId;
    }

    public void setSubscriptionId(String subscriptionId) {
        this.subscriptionId = subscriptionId;
        clearCachedClients();
    }

    public AuthMethod getAuthMethod() {
        return authMethod;
    }

    public boolean isAuthenticated() {
        return authenticated;
    }

    public boolean isConfigured() {
        switch (authMethod) {
            case MANAGED_IDENTITY:
                return subscriptionId != null;
            case CERTIFICATE:
                return tenantId != null && clientId != null && certificatePath != null && subscriptionId != null;
            case SERVICE_PRINCIPAL:
                return tenantId != null && clientId != null && clientSecret != null && subscriptionId != null;
            case DEVICE_CODE:
            case INTERACTIVE_BROWSER:
                return subscriptionId != null && authenticated;
            case AZURE_CLI:
            case DEFAULT_CREDENTIAL:
                return subscriptionId != null;
            default:
                return false;
        }
    }

    // Certificate and Managed Identity getters/setters

    public String getCertificatePath() {
        return certificatePath;
    }

    public void setCertificatePath(String certificatePath) {
        this.certificatePath = certificatePath;
        clearCachedClients();
    }

    public String getCertificatePassword() {
        return certificatePassword;
    }

    public void setCertificatePassword(String certificatePassword) {
        this.certificatePassword = certificatePassword;
        clearCachedClients();
    }

    public String getManagedIdentityClientId() {
        return managedIdentityClientId;
    }

    public void setManagedIdentityClientId(String managedIdentityClientId) {
        this.managedIdentityClientId = managedIdentityClientId;
        clearCachedClients();
    }

    /**
     * Check if the current environment supports Managed Identity.
     * Returns true if running in Azure VM, App Service, or other Azure compute.
     */
    public static boolean isManagedIdentityAvailable() {
        // Check for Azure IMDS (Instance Metadata Service) endpoint
        // This is available on Azure VMs, App Service, etc.
        String imdsEndpoint = System.getenv("IDENTITY_ENDPOINT");
        String msiEndpoint = System.getenv("MSI_ENDPOINT");
        String azureVm = System.getenv("WEBSITE_INSTANCE_ID"); // App Service

        return imdsEndpoint != null || msiEndpoint != null || azureVm != null ||
                isAzureImdsReachable();
    }

    private static boolean isAzureImdsReachable() {
        try {
            // Try to reach Azure IMDS endpoint (only accessible from within Azure)
            java.net.URL url = new java.net.URL("http://169.254.169.254/metadata/instance?api-version=2021-02-01");
            java.net.HttpURLConnection conn = (java.net.HttpURLConnection) url.openConnection();
            conn.setRequestMethod("GET");
            conn.setRequestProperty("Metadata", "true");
            conn.setConnectTimeout(1000);
            conn.setReadTimeout(1000);
            int responseCode = conn.getResponseCode();
            return responseCode == 200;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Get the security level of the current auth method.
     */
    public String getSecurityLevel() {
        switch (authMethod) {
            case MANAGED_IDENTITY:
                return "Highest - No credentials stored";
            case CERTIFICATE:
                return "High - Certificate-based";
            case DEVICE_CODE:
            case INTERACTIVE_BROWSER:
            case AZURE_CLI:
                return "High - MFA supported";
            case SERVICE_PRINCIPAL:
                return "Medium - Secret-based";
            case DEFAULT_CREDENTIAL:
                return "Varies - Auto-detected";
            default:
                return "Unknown";
        }
    }

    /**
     * Check if authentication requires user interaction.
     */
    public boolean requiresInteraction() {
        return authMethod == AuthMethod.DEVICE_CODE || authMethod == AuthMethod.INTERACTIVE_BROWSER;
    }

    /**
     * Get remaining session time.
     */
    public Duration getRemainingSessionTime() {
        if (!authenticated || sessionExpiryTime == null) {
            return Duration.ZERO;
        }
        Duration remaining = Duration.between(Instant.now(), sessionExpiryTime);
        return remaining.isNegative() ? Duration.ZERO : remaining;
    }

    /**
     * Check if session is active.
     */
    public boolean hasActiveSession() {
        return authenticated && getRemainingSessionTime().toMinutes() > 0;
    }

    /**
     * End the current session.
     */
    public void endSession() {
        authenticated = false;
        sessionStartTime = null;
        sessionExpiryTime = null;
        clearCachedClients();
        logger.info("Azure session ended");
    }

    /**
     * Clear all credentials from memory.
     */
    public void clearCredentials() {
        this.clientSecret = null;
        this.authenticated = false;
        this.sessionStartTime = null;
        this.sessionExpiryTime = null;
        clearCachedClients();
    }
}
