package com.agency.mtacontrol.service.cloud;

import com.agency.mtacontrol.model.RoleConfig;
import com.agency.mtacontrol.security.SecureMemory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.auth.credentials.*;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.ec2.Ec2Client;
import software.amazon.awssdk.services.sts.StsClient;
import software.amazon.awssdk.services.sts.model.*;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;

/**
 * AWS Session Manager with MFA Support.
 *
 * Security Model:
 * - Uses IAM Role assumption with MFA for temporary credentials
 * - Credentials are session-based (configurable duration, default 1 hour)
 * - Automatic session refresh before expiration
 * - Credentials stored only in memory, never persisted
 *
 * Flow:
 * 1. Admin configures IAM Role ARN and MFA Serial
 * 2. User enters MFA code to start session
 * 3. STS AssumeRole returns temporary credentials
 * 4. Credentials auto-refresh when nearing expiration
 */
public class AWSSessionManager {

    private static final Logger log = LoggerFactory.getLogger(AWSSessionManager.class);

    // Session configuration
    private static final Duration DEFAULT_SESSION_DURATION = Duration.ofHours(1);
    private static final Duration MAX_SESSION_DURATION = Duration.ofHours(12);  // AWS STS maximum
    private static final Duration MIN_SESSION_DURATION = Duration.ofMinutes(15); // AWS STS minimum
    private static final Duration SESSION_REFRESH_THRESHOLD = Duration.ofMinutes(10);

    // IAM Configuration (stored encrypted in vault - ADMIN only)
    private String roleArn;              // e.g., arn:aws:iam::123456789012:role/MtaControlRole
    private String mfaSerialNumber;      // e.g., arn:aws:iam::123456789012:mfa/admin-user
    private String externalId;           // Optional external ID for additional security
    private Region region = Region.EU_WEST_1;
    private Duration sessionDuration = DEFAULT_SESSION_DURATION;
    private String awsProfile = "default";

    // Active role tracking (multi-role support)
    private String activeRoleId;
    private String activeRoleName;

    // Base credentials for assuming role (can be profile or explicit)
    private AwsCredentialsProvider baseCredentialsProvider;

    // Current session
    private final AtomicReference<SessionCredentials> currentSession = new AtomicReference<>();

    // Optional session cache for persisting sessions across app restarts
    private SessionCacheService sessionCache;
    private String accountId;

    public AWSSessionManager() {
    }

    /**
     * Enables session caching for this manager.
     * When set, sessions are automatically saved to disk after successful
     * authentication and deleted on disconnect.
     */
    public void setSessionCache(SessionCacheService cache, String accountId) {
        this.sessionCache = cache;
        this.accountId = accountId;
    }

    /**
     * Attempts to restore a cached session from disk.
     * Returns true if a valid (non-expired) session was restored.
     */
    public boolean restoreCachedSession() {
        if (sessionCache == null || accountId == null) {
            return false;
        }

        SessionCredentials cached = sessionCache.loadSession(accountId);
        if (cached == null) {
            return false;
        }

        // Verify the session hasn't expired
        if (cached.getExpiration() != null && Instant.now().isBefore(cached.getExpiration())) {
            currentSession.set(cached);
            log.info("Restored cached AWS session for account {}, expires: {}",
                    accountId, cached.getExpiration());
            return true;
        } else {
            cached.wipe();
            sessionCache.deleteSession(accountId);
            return false;
        }
    }

    /**
     * Configures the session manager with IAM role details.
     * This should only be accessible to ADMIN users.
     */
    public void configure(String roleArn, String mfaSerialNumber, String externalId, Region region) {
        this.roleArn = roleArn;
        this.mfaSerialNumber = mfaSerialNumber;
        this.externalId = externalId;
        this.region = region;

        log.info("AWS Session Manager configured: role={}, mfa={}, region={}",
                roleArn, mfaSerialNumber, region);
    }

    /**
     * Configures the session manager from a RoleConfig object (multi-role support).
     * Delegates to configure() for the core IAM settings, then applies role-specific overrides.
     */
    public void configureFromRole(RoleConfig role, Region region) {
        if (role == null) return;
        this.activeRoleId = role.getId();
        this.activeRoleName = role.getDisplayName();
        // Use first available MFA device from the full list (legacy + multi-device)
        java.util.List<RoleConfig.MfaDevice> allDevices = role.getAllMfaDevices();
        String mfaSerial = allDevices.isEmpty() ? null : allDevices.get(0).getSerialNumber();
        configure(role.getRoleArn(), mfaSerial, role.getExternalId(), region);
        if (role.getSessionDurationMinutes() > 0) {
            this.sessionDuration = Duration.ofMinutes(role.getSessionDurationMinutes());
        }
    }

    public String getActiveRoleId() { return activeRoleId; }
    public String getActiveRoleName() { return activeRoleName; }

    /**
     * Sets the base credentials provider for assuming the role.
     * Can be AWS Profile, Environment, or explicit credentials.
     */
    public void setBaseCredentials(AwsCredentialsProvider provider) {
        this.baseCredentialsProvider = provider;
    }

    /**
     * Sets base credentials from AWS Profile (~/.aws/credentials).
     */
    public void setBaseCredentialsFromProfile(String profileName) {
        this.awsProfile = profileName;
        this.baseCredentialsProvider = ProfileCredentialsProvider.builder()
                .profileName(profileName)
                .build();
    }

    /**
     * Sets base credentials from explicit access key and secret key.
     * Keys are held in memory only — never written to disk.
     */
    public void setBaseCredentialsFromKeys(String accessKeyId, String secretAccessKey) {
        this.baseCredentialsProvider = StaticCredentialsProvider.create(
                AwsBasicCredentials.create(accessKeyId, secretAccessKey));
        log.info("Base credentials set from in-memory keys (vault mode)");
    }

    /**
     * Starts a new session with MFA authentication.
     * Returns session info on success.
     */
    public SessionResult startSession(char[] mfaCode) {
        SessionResult result = new SessionResult();

        if (roleArn == null || roleArn.isBlank()) {
            result.setSuccess(false);
            result.setErrorMessage("IAM Role ARN not configured");
            return result;
        }

        if (mfaSerialNumber != null && !mfaSerialNumber.isBlank() &&
            (mfaCode == null || mfaCode.length == 0)) {
            result.setSuccess(false);
            result.setErrorMessage("MFA code required");
            return result;
        }

        try (StsClient stsClient = createBaseStsClient()) {
            // Diagnostic: identify which IAM user the base credentials belong to
            try {
                GetCallerIdentityResponse callerIdentity = stsClient.getCallerIdentity();
                log.info("Base credentials identity: account={}, arn={}, userId={}",
                        callerIdentity.account(), callerIdentity.arn(), callerIdentity.userId());
            } catch (Exception diagEx) {
                log.warn("Could not verify base credentials identity: {}", diagEx.getMessage());
            }

            // Build AssumeRole request
            AssumeRoleRequest.Builder requestBuilder = AssumeRoleRequest.builder()
                    .roleArn(roleArn)
                    .roleSessionName("MtaControlSession-" + System.currentTimeMillis())
                    .durationSeconds((int) sessionDuration.toSeconds());

            // Add MFA token if configured
            if (mfaSerialNumber != null && !mfaSerialNumber.isBlank() && mfaCode != null) {
                requestBuilder
                        .serialNumber(mfaSerialNumber)
                        .tokenCode(new String(mfaCode));
            }

            // Add external ID if configured
            if (externalId != null && !externalId.isBlank()) {
                requestBuilder.externalId(externalId);
            }

            // Log what we're sending (without sensitive data)
            log.info("Attempting AssumeRole: roleArn={}, region={}, mfaSerial={}, hasMfaCode={}",
                    roleArn, region.id(), mfaSerialNumber, (mfaCode != null && mfaCode.length > 0));

            // Assume role
            AssumeRoleResponse response = stsClient.assumeRole(requestBuilder.build());
            Credentials tempCreds = response.credentials();

            // Store session credentials
            SessionCredentials session = new SessionCredentials();
            session.setAccessKeyId(tempCreds.accessKeyId());
            session.setSecretAccessKey(tempCreds.secretAccessKey());
            session.setSessionToken(tempCreds.sessionToken());
            session.setExpiration(tempCreds.expiration());
            session.setAssumedRoleArn(response.assumedRoleUser().arn());
            session.setAssumedRoleId(response.assumedRoleUser().assumedRoleId());

            currentSession.set(session);

            result.setSuccess(true);
            result.setAccountId(extractAccountId(response.assumedRoleUser().arn()));
            result.setAssumedRoleArn(response.assumedRoleUser().arn());
            result.setExpiration(tempCreds.expiration());
            result.setSessionDuration(sessionDuration);

            log.info("AWS session started successfully: role={}, expires={}",
                    response.assumedRoleUser().arn(), tempCreds.expiration());

            // Persist session to encrypted cache for restart resilience
            if (sessionCache != null && accountId != null) {
                sessionCache.saveSession(accountId, session);
            }

        } catch (StsException e) {
            result.setSuccess(false);
            result.setErrorMessage(parseSTSError(e));
            log.error("Failed to start AWS session - STS Error: {}", e.getMessage(), e);
        } catch (software.amazon.awssdk.core.exception.SdkClientException e) {
            result.setSuccess(false);
            String msg = "AWS SDK Error: " + e.getMessage();
            if (e.getMessage().contains("Unable to load credentials")) {
                msg = "Cannot find AWS credentials.\n\n" +
                      "Make sure you have configured ~/.aws/credentials with the correct profile.\n" +
                      "Selected profile: " + (baseCredentialsProvider != null ? "custom" : "default") + "\n\n" +
                      "Error: " + e.getMessage();
            }
            result.setErrorMessage(msg);
            log.error("Failed to start AWS session - SDK Error: {}", e.getMessage(), e);
        } catch (Throwable e) {
            result.setSuccess(false);
            result.setErrorMessage("Unexpected error: " + e.getClass().getSimpleName() + "\n" + e.getMessage());
            log.error("Failed to start AWS session - Unexpected Error", e);
        } finally {
            // Wipe MFA code from memory
            if (mfaCode != null) {
                SecureMemory.wipe(mfaCode);
            }
        }

        return result;
    }

    /**
     * Refreshes the session if it's close to expiration.
     * Note: Refresh requires MFA again if MFA is configured.
     */
    public boolean isSessionValid() {
        SessionCredentials session = currentSession.get();
        if (session == null) {
            return false;
        }

        Instant expiration = session.getExpiration();
        Instant now = Instant.now();

        return now.isBefore(expiration);
    }

    /**
     * Checks if session needs refresh (within threshold of expiration).
     */
    public boolean needsRefresh() {
        SessionCredentials session = currentSession.get();
        if (session == null) {
            return true;
        }

        Instant expiration = session.getExpiration();
        Instant refreshTime = expiration.minus(SESSION_REFRESH_THRESHOLD);

        return Instant.now().isAfter(refreshTime);
    }

    /**
     * Returns remaining session time.
     */
    public Duration getRemainingSessionTime() {
        SessionCredentials session = currentSession.get();
        if (session == null) {
            return Duration.ZERO;
        }

        Duration remaining = Duration.between(Instant.now(), session.getExpiration());
        return remaining.isNegative() ? Duration.ZERO : remaining;
    }

    /**
     * Ends the current session: clears credentials from memory AND deletes the cache file.
     * Use this when the user explicitly ends a session (UI action).
     */
    public void endSession() {
        SessionCredentials session = currentSession.getAndSet(null);
        if (session != null) {
            session.wipe();
            log.info("AWS session ended and credentials wiped");
        }

        // Delete cached session file
        if (sessionCache != null && accountId != null) {
            sessionCache.deleteSession(accountId);
        }
    }

    /**
     * Clears session credentials from memory only, preserving the encrypted cache on disk.
     * Use this on app shutdown so the session can be restored on next startup.
     */
    public void clearFromMemory() {
        SessionCredentials session = currentSession.getAndSet(null);
        if (session != null) {
            session.wipe();
            log.debug("AWS session credentials cleared from memory (cache preserved)");
        }
    }

    /**
     * Creates an EC2 client using session credentials.
     */
    public Ec2Client createEc2Client() {
        AwsCredentialsProvider provider = getSessionCredentialsProvider();
        if (provider == null) {
            throw new IllegalStateException("No active session");
        }

        return Ec2Client.builder()
                .region(region)
                .credentialsProvider(provider)
                .build();
    }

    /**
     * Creates an STS client using session credentials.
     */
    public StsClient createStsClient() {
        AwsCredentialsProvider provider = getSessionCredentialsProvider();
        if (provider == null) {
            throw new IllegalStateException("No active session");
        }

        return StsClient.builder()
                .region(region)
                .credentialsProvider(provider)
                .build();
    }

    /**
     * Returns the session credentials provider.
     */
    public AwsCredentialsProvider getSessionCredentialsProvider() {
        SessionCredentials session = currentSession.get();
        if (session == null || !isSessionValid()) {
            return null;
        }

        return StaticCredentialsProvider.create(
                AwsSessionCredentials.create(
                        session.getAccessKeyId(),
                        session.getSecretAccessKey(),
                        session.getSessionToken()
                )
        );
    }

    /**
     * Tests current session by calling GetCallerIdentity.
     */
    public SessionResult testSession() {
        SessionResult result = new SessionResult();

        if (!isSessionValid()) {
            result.setSuccess(false);
            result.setErrorMessage("No active session or session expired");
            return result;
        }

        try (StsClient stsClient = createStsClient()) {
            GetCallerIdentityResponse identity = stsClient.getCallerIdentity();

            result.setSuccess(true);
            result.setAccountId(identity.account());
            result.setAssumedRoleArn(identity.arn());

            log.debug("Session test successful: {}", identity.arn());

        } catch (Exception e) {
            result.setSuccess(false);
            result.setErrorMessage(e.getMessage());
        }

        return result;
    }

    // Getters for configuration (read-only)

    public String getRoleArn() {
        return roleArn;
    }

    public String getMfaSerialNumber() {
        return mfaSerialNumber;
    }

    public void setMfaSerialNumber(String mfaSerialNumber) {
        this.mfaSerialNumber = mfaSerialNumber;
    }

    public Region getRegion() {
        return region;
    }

    public boolean isConfigured() {
        return roleArn != null && !roleArn.isBlank();
    }

    public boolean isMfaRequired() {
        return mfaSerialNumber != null && !mfaSerialNumber.isBlank();
    }

    public boolean hasActiveSession() {
        return isSessionValid();
    }

    public Duration getSessionDuration() {
        return sessionDuration;
    }

    public String getExternalId() {
        return externalId;
    }

    public String getAwsProfile() {
        return awsProfile;
    }

    public void setSessionDuration(Duration duration) {
        // Validate duration is within AWS limits
        if (duration.compareTo(MIN_SESSION_DURATION) < 0) {
            log.warn("Session duration {} is below minimum (15 min), using minimum", duration);
            this.sessionDuration = MIN_SESSION_DURATION;
        } else if (duration.compareTo(MAX_SESSION_DURATION) > 0) {
            log.warn("Session duration {} exceeds maximum (12 hours), using maximum", duration);
            this.sessionDuration = MAX_SESSION_DURATION;
        } else {
            this.sessionDuration = duration;
        }
    }

    /**
     * Validates if the requested session duration is supported.
     * Note: The actual limit depends on the IAM Role's MaxSessionDuration setting.
     *
     * @return null if valid, or an error message if invalid
     */
    public String validateSessionDuration() {
        if (sessionDuration.compareTo(MIN_SESSION_DURATION) < 0) {
            return "Session duration must be at least 15 minutes.";
        }
        if (sessionDuration.compareTo(MAX_SESSION_DURATION) > 0) {
            return "Session duration cannot exceed 12 hours.";
        }
        if (sessionDuration.toHours() > 1) {
            return "WARNING: Session durations over 1 hour require the IAM Role's " +
                   "MaxSessionDuration to be configured accordingly in AWS.\n\n" +
                   "To enable " + sessionDuration.toHours() + "-hour sessions:\n" +
                   "1. Go to AWS Console > IAM > Roles\n" +
                   "2. Select your role: " + (roleArn != null ? roleArn : "[not configured]") + "\n" +
                   "3. Click 'Edit' > Set 'Maximum session duration' to " + sessionDuration.toHours() + " hours\n" +
                   "4. Save changes";
        }
        return null;
    }

    // Private helpers

    private StsClient createBaseStsClient() {
        var builder = StsClient.builder().region(region);

        if (baseCredentialsProvider != null) {
            builder.credentialsProvider(baseCredentialsProvider);
        }

        return builder.build();
    }

    private String extractAccountId(String arn) {
        // arn:aws:sts::123456789012:assumed-role/...
        String[] parts = arn.split(":");
        return parts.length >= 5 ? parts[4] : "unknown";
    }

    private String parseSTSError(StsException e) {
        String code = e.awsErrorDetails().errorCode();
        String message = e.awsErrorDetails().errorMessage();

        log.error("AWS STS Error - Code: {}, Message: {}", code, message);

        // Check for duration-related errors
        if (message != null && (message.contains("DurationSeconds") ||
                message.contains("duration") || message.contains("exceeds"))) {
            return "Session Duration Error\n\n" +
                    "The requested session duration (" + sessionDuration.toHours() + " hours) " +
                    "exceeds the IAM Role's MaxSessionDuration setting.\n\n" +
                    "To fix this:\n" +
                    "1. Go to AWS Console > IAM > Roles\n" +
                    "2. Select your role\n" +
                    "3. Click 'Edit' under 'Summary'\n" +
                    "4. Set 'Maximum session duration' to at least " + sessionDuration.toHours() + " hours\n" +
                    "5. Save and try again\n\n" +
                    "Or reduce the session duration in this app to 1 hour (default).\n\n" +
                    "AWS Message: " + message;
        }

        return switch (code) {
            case "AccessDenied" -> "Access denied. Check:\n" +
                    "1. IAM User has sts:AssumeRole permission for this role\n" +
                    "2. Role trust policy allows your user to assume it\n" +
                    "3. MFA serial number is correct\n\n" +
                    "AWS Message: " + message;
            case "ExpiredTokenException" -> "MFA token expired. Please try again with a fresh code.";
            case "InvalidIdentityToken" -> "Invalid MFA code. Please check and try again.";
            case "MalformedPolicyDocument" -> "Role policy error. Contact administrator.\n" + message;
            case "RegionDisabledException" -> "AWS region is disabled for this account.";
            case "AccessDeniedException" -> "Access denied to assume role.\n" +
                    "Make sure the role's trust policy includes your IAM user.\n\n" +
                    "AWS Message: " + message;
            case "ValidationError" -> {
                if (message != null && message.contains("durationSeconds")) {
                    yield "Invalid session duration. Must be between 15 minutes and 12 hours.\n" +
                          "Also ensure the IAM Role's MaxSessionDuration allows this duration.\n\n" +
                          "AWS Message: " + message;
                }
                yield "Validation error: " + message;
            }
            default -> "Error [" + code + "]: " + message;
        };
    }

    // ===== Inner Classes =====

    /**
     * Session credentials (stored in memory only).
     * Uses char[] for secret fields so they can be reliably zeroed from memory,
     * unlike String which is immutable and lingers in the JVM string pool.
     */
    public static class SessionCredentials {
        private char[] accessKeyId;
        private char[] secretAccessKey;
        private char[] sessionToken;
        private Instant expiration;
        private String assumedRoleArn;   // Non-secret metadata
        private String assumedRoleId;    // Non-secret metadata

        // Setters accept String (AWS SDK returns String) and store as char[]
        public void setAccessKeyId(String val) {
            this.accessKeyId = val != null ? val.toCharArray() : null;
        }
        public void setSecretAccessKey(String val) {
            this.secretAccessKey = val != null ? val.toCharArray() : null;
        }
        public void setSessionToken(String val) {
            this.sessionToken = val != null ? val.toCharArray() : null;
        }

        // Getters return new String for AWS SDK compatibility
        public String getAccessKeyId() {
            return accessKeyId != null ? new String(accessKeyId) : null;
        }
        public String getSecretAccessKey() {
            return secretAccessKey != null ? new String(secretAccessKey) : null;
        }
        public String getSessionToken() {
            return sessionToken != null ? new String(sessionToken) : null;
        }

        public Instant getExpiration() { return expiration; }
        public void setExpiration(Instant expiration) { this.expiration = expiration; }

        public String getAssumedRoleArn() { return assumedRoleArn; }
        public void setAssumedRoleArn(String assumedRoleArn) { this.assumedRoleArn = assumedRoleArn; }

        public String getAssumedRoleId() { return assumedRoleId; }
        public void setAssumedRoleId(String assumedRoleId) { this.assumedRoleId = assumedRoleId; }

        /**
         * Securely wipes all sensitive credential data from memory.
         * Overwrites char[] contents with zeros before releasing references.
         */
        public void wipe() {
            SecureMemory.wipe(accessKeyId);
            SecureMemory.wipe(secretAccessKey);
            SecureMemory.wipe(sessionToken);
            accessKeyId = null;
            secretAccessKey = null;
            sessionToken = null;
        }
    }

    /**
     * Result of session operations.
     */
    public static class SessionResult {
        private boolean success;
        private String accountId;
        private String assumedRoleArn;
        private Instant expiration;
        private Duration sessionDuration;
        private String errorMessage;

        public boolean isSuccess() {
            return success;
        }

        public void setSuccess(boolean success) {
            this.success = success;
        }

        public String getAccountId() {
            return accountId;
        }

        public void setAccountId(String accountId) {
            this.accountId = accountId;
        }

        public String getAssumedRoleArn() {
            return assumedRoleArn;
        }

        public void setAssumedRoleArn(String assumedRoleArn) {
            this.assumedRoleArn = assumedRoleArn;
        }

        public Instant getExpiration() {
            return expiration;
        }

        public void setExpiration(Instant expiration) {
            this.expiration = expiration;
        }

        public Duration getSessionDuration() {
            return sessionDuration;
        }

        public void setSessionDuration(Duration sessionDuration) {
            this.sessionDuration = sessionDuration;
        }

        public String getErrorMessage() {
            return errorMessage;
        }

        public void setErrorMessage(String errorMessage) {
            this.errorMessage = errorMessage;
        }
    }
}
