package com.agency.mtacontrol.security;

import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Instant;

/**
 * Singleton state for "act-as-user" impersonation mode. When an admin enters
 * impersonation, the {@code impersonatedUsername} property is set to the
 * target user — all mutations (vault saves, workspace loads, operation
 * invocations) consult this to decide:
 *
 * <ul>
 *   <li>Which user's private workspace to load (RDNS/SPF drafts, timing defaults)</li>
 *   <li>How to tag audit entries: both {@code actor} (admin) and
 *       {@code subject} (impersonated user) are recorded</li>
 *   <li>Which UI banner to show so the admin never forgets they're acting as someone else</li>
 * </ul>
 *
 * <p>Impersonation is admin-only, cannot target yourself, and is itself
 * fully audited via {@link UserSession.AuditAction#IMPERSONATION_START}
 * and {@link UserSession.AuditAction#IMPERSONATION_END}.
 */
public final class ImpersonationContext {

    private static final Logger log = LoggerFactory.getLogger(ImpersonationContext.class);

    private static final ImpersonationContext INSTANCE = new ImpersonationContext();

    /** Username currently being impersonated, or null when not impersonating. */
    private final ReadOnlyStringWrapper impersonatedUsername = new ReadOnlyStringWrapper(null);
    /** Who started the impersonation (the admin). Null when not impersonating. */
    private volatile String actor;
    /** When impersonation started. Null when not impersonating. */
    private volatile Instant startedAt;
    /** Free-text justification entered by the admin. May be null. */
    private volatile String reason;

    private ImpersonationContext() {}

    public static ImpersonationContext get() { return INSTANCE; }

    public ReadOnlyStringProperty impersonatedUsernameProperty() {
        return impersonatedUsername.getReadOnlyProperty();
    }

    /** True when impersonation is currently active. */
    public boolean isActive() {
        return impersonatedUsername.get() != null && !impersonatedUsername.get().isBlank();
    }

    /** The impersonated user's username, or null. */
    public String getImpersonatedUsername() {
        return impersonatedUsername.get();
    }

    public String getActor() { return actor; }
    public Instant getStartedAt() { return startedAt; }
    public String getReason() { return reason; }

    /**
     * Enter impersonation mode as the given admin targeting the given user.
     * Writes an {@code IMPERSONATION_START} audit entry with both sides named.
     *
     * @return true if impersonation started, false on error or when not allowed
     */
    public synchronized boolean start(String adminUsername, String targetUsername, String reason) {
        if (adminUsername == null || adminUsername.isBlank()) return false;
        if (targetUsername == null || targetUsername.isBlank()) return false;
        if (adminUsername.equals(targetUsername)) {
            log.warn("Refusing to impersonate self: {}", adminUsername);
            return false;
        }
        if (isActive()) {
            log.warn("Impersonation already active (as {}) — must end first", getImpersonatedUsername());
            return false;
        }
        this.actor = adminUsername;
        this.startedAt = Instant.now();
        this.reason = reason;
        // Update the property — use Platform.runLater if the FX toolkit is ready,
        // otherwise set synchronously (covers tests, background bootstrap)
        setPropertySafe(targetUsername);

        try {
            UserSession.getInstance().audit(UserSession.AuditAction.IMPERSONATION_START,
                    "Admin '" + adminUsername + "' began impersonating '" + targetUsername + "'"
                            + (reason != null && !reason.isBlank() ? " — reason: " + reason : ""));
        } catch (Throwable ignored) { /* no session (tests) */ }
        // Notify the impersonated user — transparency signal in their inbox
        try {
            com.agency.mtacontrol.service.notifications.UserNotificationService.get().notify(
                    com.agency.mtacontrol.model.UserNotification.Type.IMPERSONATION,
                    com.agency.mtacontrol.model.UserNotification.Severity.CRITICAL,
                    targetUsername, adminUsername,
                    adminUsername + " is acting on your behalf",
                    "Reason: " + (reason != null && !reason.isBlank() ? reason : "(not provided)")
                            + ". All actions taken during this impersonation will be logged with both names.");
        } catch (Throwable ignored) {}
        log.info("Impersonation started: {} → {}", adminUsername, targetUsername);
        return true;
    }

    /**
     * Exit impersonation mode. Writes an {@code IMPERSONATION_END} audit entry.
     */
    public synchronized void end() {
        if (!isActive()) return;
        String target = getImpersonatedUsername();
        try {
            UserSession.getInstance().audit(UserSession.AuditAction.IMPERSONATION_END,
                    "Admin '" + actor + "' ended impersonation of '" + target + "'");
        } catch (Throwable ignored) { /* no session (tests) */ }

        // Activity stream: so the target user sees impersonation ended
        // on their next My Access History refresh, and live admins see
        // it in the Live Stream dialog.
        try {
            com.agency.mtacontrol.service.sync.ActivityStreamService.recordEvent(
                    "audit.admin.impersonation.end", target);
        } catch (Throwable ignored) {}

        // Release the impersonation lock (best-effort — the lease was
        // taken at impersonation start and is identified by the target
        // user's resourceId).
        try {
            String resourceId = "impersonate:" + target;
            for (com.agency.mtacontrol.service.sync.ResourceLockService.Lease lease :
                    com.agency.mtacontrol.service.sync.ResourceLockService.get().liveLeases()) {
                if (resourceId.equals(lease.resourceId())) {
                    lease.release();
                    break;
                }
            }
        } catch (Throwable ignored) {}
        // Notify target that impersonation has ended
        try {
            com.agency.mtacontrol.service.notifications.UserNotificationService.get().notify(
                    com.agency.mtacontrol.model.UserNotification.Type.IMPERSONATION,
                    com.agency.mtacontrol.model.UserNotification.Severity.INFO,
                    target, actor,
                    actor + " ended acting on your behalf",
                    "Impersonation session ended. Check your audit log for the specific actions taken.");
        } catch (Throwable ignored) {}
        log.info("Impersonation ended: {} → {}", actor, target);

        this.actor = null;
        this.startedAt = null;
        this.reason = null;
        setPropertySafe(null);
    }

    /**
     * Update the observable property, preferring the FX thread when the toolkit
     * is ready. Falls back to direct set when called from tests / bootstrap
     * before the FX toolkit exists.
     */
    private void setPropertySafe(String value) {
        try {
            if (javafx.application.Platform.isFxApplicationThread()) {
                impersonatedUsername.set(value);
            } else {
                // Try to defer to FX thread; if toolkit not ready, fall through to direct set
                try {
                    javafx.application.Platform.runLater(() -> impersonatedUsername.set(value));
                } catch (IllegalStateException toolkitNotReady) {
                    impersonatedUsername.set(value);
                }
            }
        } catch (Throwable t) {
            impersonatedUsername.set(value);
        }
    }

    /**
     * Return the effective username for a mutation — the impersonated user
     * if active, otherwise the current logged-in user. Callers that need to
     * load per-user resources (like {@code UserWorkspace}) should use this.
     */
    public static String effectiveUsername() {
        ImpersonationContext ctx = get();
        if (ctx.isActive()) return ctx.getImpersonatedUsername();
        try {
            return UserSession.getInstance().getUsername();
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * Record an "on-behalf-of" audit entry. Use this from any mutation code
     * that wants clear attribution during impersonation. Callers that use
     * {@link UserSession#audit} automatically get the admin as the actor,
     * so this helper adds the impersonation suffix.
     */
    public void auditOnBehalf(UserSession.AuditAction action, String details) {
        if (isActive()) {
            UserSession.getInstance().audit(UserSession.AuditAction.IMPERSONATED_ACTION,
                    action.name() + " by '" + actor + "' on behalf of '"
                            + getImpersonatedUsername() + "' — " + details);
        } else {
            UserSession.getInstance().audit(action, details);
        }
    }
}
