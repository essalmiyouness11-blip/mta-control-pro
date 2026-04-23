package com.agency.mtacontrol.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.nio.file.Path;
import java.util.Base64;

/**
 * Per-user key bootstrap for v2. Called once per successful login.
 *
 * <p>Behaviour:
 * <ul>
 *   <li><b>STABLE channel</b> — no-op. Stable builds keep using the master
 *       password for workspace + personal vault encryption.</li>
 *   <li><b>PREVIEW channel, first login</b> — generate a fresh 256-bit
 *       personal key, dual-wrap it with the user's login password AND the
 *       derived admin-recovery password, save to users/&lt;username&gt;/personal.key.enc.</li>
 *   <li><b>PREVIEW channel, existing user</b> — unwrap the personal key
 *       using the user's login password and hand it to the session.</li>
 * </ul>
 *
 * <p>If anything fails, the bootstrap logs a warning and returns null.
 * Login continues without a personal key — v2 code paths fall back to the
 * master-password path. No-op graceful degradation; never brick login on a
 * crypto hiccup.
 *
 * <h2>Admin recovery password (v2.0 placeholder)</h2>
 *
 * <p>The dual-wrap requires a second, admin-only password. For v2.0-dev we
 * derive it deterministically from the master password via a fixed salt:
 * <pre>
 *   adminRecoveryPassword = PBKDF2(masterPassword, "mta-v2-admin-recovery",
 *                                   600_000 iterations, 32 bytes)
 * </pre>
 * Every install that shares the same master password gets the same admin
 * recovery password — one password per team, not per user. In step 3d this
 * will be replaced with an admin-set standalone password plus proper
 * rotation, but the placeholder is sufficient to stand up the dual-wrap
 * architecture and start testing.
 */
public final class PersonalKeyBootstrap {

    private static final Logger log = LoggerFactory.getLogger(PersonalKeyBootstrap.class);

    /** Fixed salt for deriving the placeholder admin-recovery password from
     *  the master password. Must stay constant across v2 preview builds. */
    private static final byte[] ADMIN_RECOVERY_SALT =
            "mta-v2-admin-recovery".getBytes(java.nio.charset.StandardCharsets.UTF_8);
    private static final int ADMIN_RECOVERY_PBKDF2_ITERATIONS = 600_000;
    private static final int ADMIN_RECOVERY_KEY_BITS = 256;

    /** Fixed salt for deriving the team-wide activity stream AES key. Every
     *  teammate with the same master password derives the same key, so
     *  activity blobs are encrypted under one team key that anyone with
     *  the master password can decrypt. */
    private static final byte[] TEAM_ACTIVITY_SALT =
            "mta-v2-team-activity".getBytes(java.nio.charset.StandardCharsets.UTF_8);
    private static final int TEAM_ACTIVITY_PBKDF2_ITERATIONS = 600_000;
    private static final int TEAM_ACTIVITY_KEY_BITS = 256;

    private PersonalKeyBootstrap() {}

    /**
     * Run the bootstrap and populate {@link UserSession#setPersonalKey}.
     * Safe no-op on STABLE channel.
     *
     * @param vaultDirectory  app data dir (contains users/&lt;username&gt;/)
     * @param username        logged-in user
     * @param userPassword    user's login password (not master — their own)
     * @param masterPassword  team master password (used to derive admin recovery
     *                        password for the placeholder v2.0-dev implementation)
     */
    public static void bootstrapForLogin(Path vaultDirectory,
                                          String username,
                                          char[] userPassword,
                                          char[] masterPassword) {
        if (com.agency.mtacontrol.BuildChannel.isStable()) {
            return; // v1 stable keeps master-password encryption for personal files
        }
        if (username == null || userPassword == null || masterPassword == null) {
            log.warn("PersonalKey bootstrap skipped — missing username/password inputs");
            return;
        }

        char[] adminRecoveryPwd = null;
        byte[] personalKey = null;
        PersonalKeyService service = new PersonalKeyService(vaultDirectory);

        try {
            adminRecoveryPwd = deriveAdminRecoveryPassword(masterPassword);

            // If local has no key, try pulling from S3 first — the user may
            // have logged in before on another machine. Only then fall
            // through to generating a fresh key. This is what lets a user
            // bring their workspace with them to a second laptop.
            if (!service.personalKeyExists(username)) {
                tryPullPersonalKeyFromS3(service, username);
            }

            if (service.personalKeyExists(username)) {
                // Existing user — unwrap and hand to session.
                personalKey = service.unwrapWithUserPassword(username, userPassword);
                log.info("Personal key loaded for user '{}'", username);
            } else {
                // First login for this user on this machine/preview install.
                personalKey = service.generatePersonalKey();
                service.savePersonalKey(username, personalKey, userPassword, adminRecoveryPwd);
                log.info("Personal key generated + dual-wrapped for user '{}'", username);
            }
            UserSession.getInstance().setPersonalKey(personalKey);
            // Zeroed out by endSession(); do not wipe here.
            personalKey = null;

            // Derive the team-wide activity encryption key and hand to
            // session. Failures are non-fatal — activity stream degrades
            // to no-op without it, but login continues.
            try {
                byte[] activityKey = deriveTeamActivityKey(masterPassword);
                UserSession.getInstance().setTeamActivityKey(activityKey);
            } catch (Exception e) {
                log.warn("Team activity key derivation failed for '{}': {}", username, e.getMessage());
            }
        } catch (SecurityException se) {
            // Most common cause: user changed their login password out-of-band
            // and the existing personal.key.enc's user-wrap no longer matches.
            // Swallowing here keeps login usable; v2 just falls back to
            // master-password paths until the key is re-wrapped.
            log.warn("Personal key unwrap failed for '{}' — falling back to master-password path: {}",
                    username, se.getMessage());
        } catch (Exception e) {
            log.warn("Personal key bootstrap failed for '{}' — continuing without: {}",
                    username, e.getMessage());
        } finally {
            // Only wipe buffers we OWN — personalKey was either transferred
            // to the session (set to null above) or null on failure.
            if (personalKey != null) PersonalKeyService.wipe(personalKey);
            if (adminRecoveryPwd != null) java.util.Arrays.fill(adminRecoveryPwd, '\0');
        }
    }

    /**
     * Derive the placeholder admin-recovery password from the team master
     * password. Returns a 43-character base64url string wrapped as a
     * {@code char[]} (so the CryptoEngine password-derivation path accepts
     * it uniformly with real passwords).
     */
    // Package-private for test determinism checks. DO NOT call from
    // outside the security package — the only legitimate caller in
    // production is bootstrapForLogin above.
    static char[] deriveAdminRecoveryPassword(char[] masterPassword) throws Exception {
        PBEKeySpec spec = new PBEKeySpec(
                masterPassword, ADMIN_RECOVERY_SALT,
                ADMIN_RECOVERY_PBKDF2_ITERATIONS, ADMIN_RECOVERY_KEY_BITS);
        SecretKeyFactory factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
        SecretKey key = factory.generateSecret(spec);
        byte[] bytes = key.getEncoded();
        try {
            // Use base64-url (no padding) for stable char[] representation.
            String encoded = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
            return encoded.toCharArray();
        } finally {
            java.util.Arrays.fill(bytes, (byte) 0);
            spec.clearPassword();
        }
    }

    /**
     * Derive the 256-bit team activity encryption key from the master
     * password. Returns the raw byte[] (caller owns; gets transferred to
     * session which wipes it on endSession).
     */
    // Package-private for test determinism checks. DO NOT call from
    // outside the security package.
    static byte[] deriveTeamActivityKey(char[] masterPassword) throws Exception {
        PBEKeySpec spec = new PBEKeySpec(
                masterPassword, TEAM_ACTIVITY_SALT,
                TEAM_ACTIVITY_PBKDF2_ITERATIONS, TEAM_ACTIVITY_KEY_BITS);
        SecretKeyFactory factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
        SecretKey key = factory.generateSecret(spec);
        try {
            return key.getEncoded();
        } finally {
            spec.clearPassword();
        }
    }

    /**
     * Attempt to pull {@code personal.key.enc} from S3 for a user who has
     * no local copy. This is the multi-machine onboarding path: user logs
     * into a fresh laptop, their key already exists on S3 from another
     * machine, we pull it before attempting unwrap.
     *
     * <p>All failures are silent — if pull doesn't work (no sync configured,
     * network down, key never pushed), the caller falls through to
     * generating a fresh key. No need to block login on this.
     *
     * <p>Writes the pulled ETag side-car so the next local save pushes
     * with If-Match instead of unconditionally creating.
     */
    private static void tryPullPersonalKeyFromS3(PersonalKeyService service, String username) {
        try {
            if (!com.agency.mtacontrol.service.sync.PersonalFileSyncHook.isEnabled()) {
                return;
            }
            com.agency.mtacontrol.service.sync.S3SyncService s3 =
                    com.agency.mtacontrol.service.sync.PersonalFileSyncHook.currentService();
            if (s3 == null) return;
            if (!s3.personalFileExistsRemotely(username, "personal.key.enc")) return;

            com.agency.mtacontrol.service.sync.S3SyncService.PersonalSyncResult result =
                    s3.pullPersonalFile(username, "personal.key.enc");
            if (!result.isSuccess() || result.bytes() == null) return;

            java.nio.file.Path path = service.getPersonalKeyPath(username);
            java.nio.file.Files.createDirectories(path.getParent());
            java.nio.file.Path tmp = path.resolveSibling(path.getFileName() + ".pull-tmp");
            java.nio.file.Files.write(tmp, result.bytes(),
                    java.nio.file.StandardOpenOption.CREATE,
                    java.nio.file.StandardOpenOption.TRUNCATE_EXISTING,
                    java.nio.file.StandardOpenOption.SYNC);
            java.nio.file.Files.move(tmp, path,
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            com.agency.mtacontrol.service.sync.PersonalFileETagStore.write(path, result.eTag());
            log.info("Pulled personal.key.enc from S3 for user '{}' (new machine onboarding)", username);
        } catch (Exception e) {
            log.debug("Non-fatal: could not pull personal.key.enc from S3 for '{}': {}",
                    username, e.getMessage());
        }
    }
}
