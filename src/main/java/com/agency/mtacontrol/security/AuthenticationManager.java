package com.agency.mtacontrol.security;

import com.agency.mtacontrol.ui.components.LoginDialog;
import com.agency.mtacontrol.ui.components.SetupWizardDialog;
import com.agency.mtacontrol.ui.components.ToastNotification;
import javafx.stage.Stage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Central authentication manager that handles the complete login flow.
 *
 * Usage in main application:
 * <pre>
 * AuthenticationManager authManager = new AuthenticationManager(dataDirectory);
 *
 * // In Application.start():
 * if (!authManager.authenticate(primaryStage)) {
 *     // User cancelled or failed to authenticate
 *     Platform.exit();
 *     return;
 * }
 *
 * // User is now authenticated, proceed with main UI
 * </pre>
 */
public class AuthenticationManager {

    private static final Logger log = LoggerFactory.getLogger(AuthenticationManager.class);

    private final Path dataDirectory;
    private final LicenseManager licenseManager;
    private AuditLogger auditLogger;

    private boolean initialized = false;
    private boolean authenticated = false;

    public AuthenticationManager(Path dataDirectory) {
        this.dataDirectory = dataDirectory;
        this.licenseManager = LicenseManager.getInstance(dataDirectory);
    }

    /**
     * Perform the full authentication flow.
     *
     * This method handles:
     * 1. First-time setup (if no keys exist)
     * 2. Login dialog
     * 3. Session initialization
     *
     * @param owner The primary stage for dialog ownership
     * @return true if authentication succeeded, false if cancelled or failed
     */
    public boolean authenticate(Stage owner) {
        try {
            // Initialize audit logger
            this.auditLogger = AuditLogger.getInstance(dataDirectory);

            // Check if this is first-time setup
            if (!licenseManager.hasKeys() && !licenseManager.hasPublicKeyOnly()) {
                log.info("No security keys found - starting setup wizard");

                SetupWizardDialog.SetupResult result = SetupWizardDialog.showWizard(owner, dataDirectory);

                if (result == null || !result.isSuccess()) {
                    log.info("Setup wizard cancelled or failed");
                    return false;
                }

                // If admin setup, auto-login with the generated license
                if (result.getAdminLicense() != null) {
                    try {
                        UserSession.getInstance().startSession(result.getAdminLicense());
                        authenticated = true;
                        initialized = true;
                        log.info("Auto-login successful after admin setup");
                        return true;
                    } catch (Exception e) {
                        log.error("Auto-login failed after setup", e);
                        // Fall through to normal login
                    }
                }
            }

            // Initialize license manager for verification
            if (!licenseManager.canVerify()) {
                try {
                    licenseManager.loadPublicKeyOnly();
                } catch (Exception e) {
                    log.error("Failed to load public key", e);
                    ToastNotification.error("Security initialization failed: " + e.getMessage());
                    return false;
                }
            }

            initialized = true;

            // Show login dialog
            UserSession session = LoginDialog.showLogin(owner, dataDirectory);

            if (session != null && session.isAuthenticated()) {
                authenticated = true;

                // Log to persistent audit
                auditLogger.log(UserSession.AuditAction.LOGIN,
                        "User logged in: " + session.getUsername());

                log.info("User {} authenticated successfully", session.getUsername());
                return true;
            }

            log.info("Login cancelled or failed");
            return false;

        } catch (Exception e) {
            log.error("Authentication error", e);
            ToastNotification.error("Authentication failed: " + e.getMessage());
            return false;
        }
    }

    /**
     * Check if authentication is required.
     * Security: Dev mode is DISABLED in production builds.
     */
    public boolean isAuthenticationRequired() {
        // Security: Dev mode is only available with explicit environment variable
        // AND system property - dual factor to prevent accidental activation
        String devMode = System.getProperty("mta.devMode", "false");
        String envDevMode = System.getenv("MTA_DEV_MODE");

        if ("true".equalsIgnoreCase(devMode) && "ENABLED".equals(envDevMode)) {
            // Additional security: Only allow in IDE debug sessions
            boolean isDebug = java.lang.management.ManagementFactory.getRuntimeMXBean()
                    .getInputArguments().toString().contains("-agentlib:jdwp");

            if (isDebug) {
                log.warn("SECURITY: Development mode active - authentication bypassed (DEBUG SESSION ONLY)");
                return false;
            } else {
                log.error("SECURITY: Dev mode attempted outside debug session - BLOCKED");
            }
        }

        // Authentication is always required in production
        return true;
    }

    /**
     * Logout the current user.
     */
    public void logout() {
        if (authenticated && UserSession.getInstance().isAuthenticated()) {
            String username = UserSession.getInstance().getUsername();

            // Log to persistent audit
            if (auditLogger != null) {
                auditLogger.log(UserSession.AuditAction.LOGOUT,
                        "User logged out: " + username);
            }

            UserSession.getInstance().endSession();
            authenticated = false;

            log.info("User {} logged out", username);
        }
    }

    /**
     * Re-authenticate (e.g., after session timeout).
     */
    public boolean reauthenticate(Stage owner) {
        logout();
        return authenticate(owner);
    }

    /**
     * Check if user is currently authenticated.
     */
    public boolean isAuthenticated() {
        return authenticated && UserSession.getInstance().isAuthenticated();
    }

    /**
     * Get the current user session.
     */
    public UserSession getSession() {
        return UserSession.getInstance();
    }

    /**
     * Get the license manager.
     */
    public LicenseManager getLicenseManager() {
        return licenseManager;
    }

    /**
     * Get the audit logger.
     */
    public AuditLogger getAuditLogger() {
        return auditLogger;
    }

    /**
     * Get the data directory.
     */
    public Path getDataDirectory() {
        return dataDirectory;
    }

    /**
     * Check if the system has been initialized (keys exist).
     */
    public boolean isInitialized() {
        return initialized;
    }

    /**
     * Shutdown - cleanup resources.
     */
    public void shutdown() {
        if (auditLogger != null) {
            auditLogger.shutdown();
        }
        logout();
    }

    /**
     * Log an audit event.
     */
    public void audit(UserSession.AuditAction action, String details) {
        // Log to session (in-memory)
        UserSession.getInstance().audit(action, details);

        // Log to persistent storage
        if (auditLogger != null) {
            auditLogger.log(action, details);
        }
    }

    /**
     * Create a development session for testing (skips authentication).
     * Security: Requires TRIPLE factor authentication:
     * 1. System property mta.devMode=true
     * 2. Environment variable MTA_DEV_MODE=ENABLED
     * 3. Running in a debug session (JVM debug agent attached)
     */
    public void createDevSession() {
        String devMode = System.getProperty("mta.devMode", "false");
        String envDevMode = System.getenv("MTA_DEV_MODE");
        boolean isDebug = java.lang.management.ManagementFactory.getRuntimeMXBean()
                .getInputArguments().toString().contains("-agentlib:jdwp");

        if (!("true".equalsIgnoreCase(devMode) && "ENABLED".equals(envDevMode) && isDebug)) {
            log.error("SECURITY: Unauthorized dev session creation attempt blocked");
            throw new SecurityException("Dev sessions require: mta.devMode=true + MTA_DEV_MODE=ENABLED + debug session");
        }

        log.warn("SECURITY: Creating development session - DEBUG MODE ONLY");

        // Create a limited-privilege dev license (not SUPER_ADMIN)
        UserLicense devLicense = UserLicense.create("developer", "dev@localhost", Role.ADMIN);
        devLicense.setDisplayName("Developer (Dev Mode - Limited)");
        devLicense.setSignatureValid(true);

        UserSession.getInstance().startSession(devLicense);
        authenticated = true;
        initialized = true;

        // Audit log the dev session creation
        if (auditLogger != null) {
            auditLogger.log(UserSession.AuditAction.SECURITY_VIOLATION,
                    "Dev session created - DEBUG MODE");
        }
    }
}
