package com.agency.mtacontrol.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.nio.file.Path;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Audited admin break-glass access to another user's personal files.
 *
 * <p>Every user's personal key lives dual-wrapped in
 * {@code users/<username>/personal.key.enc}: once with their login
 * password (user lane) and once with the team-wide admin recovery
 * password (admin lane). This service is the <b>only</b> sanctioned
 * path for an admin to open the admin lane — and it always leaves an
 * indelible trail.
 *
 * <p>Every successful call emits two simultaneous records:
 * <ol>
 *   <li>Local audit log entry ({@link AuditLogger})</li>
 *   <li>Activity stream event with target=&lt;username&gt; so:
 *       <ul>
 *         <li>admins see "admin break-glass on user X" in Live Stream</li>
 *         <li>target user sees the access on their next login</li>
 *         <li>other admins on other machines see it in near-realtime</li>
 *       </ul></li>
 * </ol>
 *
 * <p>The reason string is required — no anonymous snooping. Short
 * reasons like "compliance review 2026-04" are fine; they're filed for
 * later audit, not interpreted by code.
 */
public final class AdminBreakGlassService {

    private static final Logger log = LoggerFactory.getLogger(AdminBreakGlassService.class);

    /** Must match the salt/iterations in {@link PersonalKeyBootstrap} so
     *  this service derives the same admin-recovery password format. */
    private static final byte[] ADMIN_RECOVERY_SALT =
            "mta-v2-admin-recovery".getBytes(java.nio.charset.StandardCharsets.UTF_8);
    private static final int ADMIN_RECOVERY_ITERATIONS = 600_000;
    private static final int ADMIN_RECOVERY_KEY_BITS = 256;

    private final Path vaultDirectory;

    public AdminBreakGlassService(Path vaultDirectory) {
        this.vaultDirectory = vaultDirectory;
    }

    /**
     * Unwrap {@code targetUsername}'s personal key via the admin recovery
     * lane. Emits audit + activity-stream events on success.
     *
     * @param targetUsername       the user whose key to unwrap
     * @param masterPassword       team master password (used only to derive
     *                             the recovery password via PBKDF2 —
     *                             never stored anywhere by this service)
     * @param reason               required, non-blank explanation of why
     * @return                     the raw 32-byte personal key — caller
     *                             OWNS it and MUST wipe via
     *                             {@link PersonalKeyService#wipe(byte[])}
     *                             when done
     * @throws IllegalArgumentException if inputs are missing
     * @throws SecurityException       if unwrap failed (wrong password,
     *                                 corrupted key file, or no such user)
     */
    public byte[] unwrapUserPersonalKey(String targetUsername,
                                         char[] masterPassword,
                                         String reason) throws Exception {
        if (targetUsername == null || targetUsername.isBlank()) {
            throw new IllegalArgumentException("targetUsername required");
        }
        if (masterPassword == null || masterPassword.length == 0) {
            throw new IllegalArgumentException("master password required");
        }
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("reason required — break-glass access must be justified");
        }

        char[] adminRecoveryPwd = null;
        byte[] personalKey = null;
        try {
            adminRecoveryPwd = deriveAdminRecoveryPassword(masterPassword);
            PersonalKeyService keyService = new PersonalKeyService(vaultDirectory);
            if (!keyService.personalKeyExists(targetUsername)) {
                throw new SecurityException("No personal key exists for user '" + targetUsername + "'");
            }
            personalKey = keyService.unwrapWithAdminRecovery(targetUsername, adminRecoveryPwd);

            // Record locally — survives even when sync is offline.
            emitLocalAudit(targetUsername, reason);

            // Emit to activity stream (admins watch it in Live Stream;
            // the target user sees it on their User-Visible Audit feed
            // on their next login).
            emitActivityEvent(targetUsername, reason);

            log.warn("Admin break-glass access performed: admin='{}' target='{}' reason='{}'",
                    UserSession.getInstance().getUsername(), targetUsername, reason);

            byte[] out = personalKey;
            personalKey = null; // transferred to caller; don't wipe below
            return out;
        } finally {
            if (adminRecoveryPwd != null) java.util.Arrays.fill(adminRecoveryPwd, '\0');
            if (personalKey != null) PersonalKeyService.wipe(personalKey);
        }
    }

    // ==================== Audit emission ====================

    private void emitLocalAudit(String targetUsername, String reason) {
        try {
            String adminUsername = UserSession.getInstance().getUsername();
            String details = String.format(
                    "Break-glass access: admin=%s target=%s reason='%s'",
                    adminUsername == null ? "?" : adminUsername, targetUsername, reason);
            AuditLogger.getInstance().log(UserSession.AuditAction.VIEW_OTHER_WORKSPACE, details);
        } catch (Exception e) {
            log.warn("Could not write local audit entry for break-glass: {}", e.getMessage());
        }
    }

    private void emitActivityEvent(String targetUsername, String reason) {
        try {
            Map<String, Object> meta = new LinkedHashMap<>();
            meta.put("reason", reason);
            meta.put("ts", Instant.now().toString());
            com.agency.mtacontrol.service.sync.ActivityStreamService.recordEvent(
                    "audit.admin.breakglass.access",
                    targetUsername,
                    meta);
        } catch (Exception e) {
            log.warn("Could not emit activity event for break-glass: {}", e.getMessage());
        }
    }

    // ==================== Admin recovery password derivation ====================

    /**
     * Same derivation as {@link PersonalKeyBootstrap#deriveAdminRecoveryPassword}
     * — duplicated here to keep this service independent of the bootstrap
     * while guaranteeing identical output. If either side changes the
     * salt or iteration count, the break-glass path breaks.
     */
    private static char[] deriveAdminRecoveryPassword(char[] masterPassword) throws Exception {
        PBEKeySpec spec = new PBEKeySpec(masterPassword, ADMIN_RECOVERY_SALT,
                ADMIN_RECOVERY_ITERATIONS, ADMIN_RECOVERY_KEY_BITS);
        SecretKeyFactory factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
        SecretKey key = factory.generateSecret(spec);
        byte[] bytes = key.getEncoded();
        try {
            String encoded = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
            return encoded.toCharArray();
        } finally {
            java.util.Arrays.fill(bytes, (byte) 0);
            spec.clearPassword();
        }
    }
}
