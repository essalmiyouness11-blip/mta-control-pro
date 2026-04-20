package com.agency.mtacontrol.security;

import com.agency.mtacontrol.model.User;
import javafx.application.Platform;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleObjectProperty;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.time.Instant;
import java.util.Timer;
import java.util.TimerTask;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * Manages user session with auto-lock functionality.
 * Per specification: 15-minute idle timeout clears master key from memory.
 */
public class SessionManager {

    private static final Logger log = LoggerFactory.getLogger(SessionManager.class);

    private final VaultService vaultService;
    private final Duration autoLockTimeout;

    private final ObjectProperty<User> currentUser = new SimpleObjectProperty<>();
    private final AtomicReference<Instant> lastActivity = new AtomicReference<>(Instant.now());

    private Timer autoLockTimer;
    private Consumer<Void> onSessionLocked;
    private boolean sessionActive = false;
    /** Present-client heartbeat + revocation watcher. Null until a session starts. */
    private SessionHeartbeatService heartbeat;

    public SessionManager(VaultService vaultService, int autoLockMinutes) {
        this.vaultService = vaultService;
        this.autoLockTimeout = Duration.ofMinutes(autoLockMinutes);
    }

    /**
     * Starts a new session for the given user.
     */
    public void startSession(User user) {
        this.currentUser.set(user);
        this.sessionActive = true;
        this.lastActivity.set(Instant.now());

        // Update user's last login
        user.setLastLoginAt(Instant.now());

        // Start auto-lock timer
        startAutoLockTimer();

        // Start heartbeat — writes this user's presence every 30s so the
        // Team Dashboard can show them as online, and polls for admin
        // revocation every tick. On revocation, force logout.
        try {
            java.nio.file.Path vaultDir = vaultService.getVaultPath().getParent();
            String sessionId = java.util.UUID.randomUUID().toString();
            String machineId = UserSession.getInstance().getMachineId();
            heartbeat = new SessionHeartbeatService(vaultDir, () -> {
                // Revocation callback runs on the heartbeat thread — defer to FX
                Platform.runLater(() -> {
                    log.warn("Session was forcibly revoked by an admin");
                    try {
                        com.agency.mtacontrol.ui.components.ToastNotification.error(
                                "Your session was revoked by an admin.");
                    } catch (Throwable ignored) {}
                    lockSession();
                });
            });
            heartbeat.start(user.getUsername(), sessionId,
                    machineId != null ? machineId : "unknown");
        } catch (Exception e) {
            log.warn("Could not start session heartbeat: {}", e.getMessage());
        }

        log.info("Session started for user: {}", user.getUsername());
    }

    /**
     * Records user activity (resets auto-lock timer).
     */
    public void recordActivity() {
        lastActivity.set(Instant.now());
    }

    /**
     * Checks if the session has been idle too long.
     */
    public boolean isSessionExpired() {
        if (!sessionActive) {
            return true;
        }
        Instant last = lastActivity.get();
        return Duration.between(last, Instant.now()).compareTo(autoLockTimeout) > 0;
    }

    /**
     * Locks the session (clears master key from memory).
     */
    public void lockSession() {
        if (!sessionActive) {
            return;
        }

        log.info("Locking session for user: {}",
                currentUser.get() != null ? currentUser.get().getUsername() : "unknown");

        sessionActive = false;
        currentUser.set(null);

        // Lock the vault (wipes password from memory)
        vaultService.lockVault();

        // Stop auto-lock timer
        stopAutoLockTimer();

        // Stop heartbeat + delete our presence file so admins see us offline
        if (heartbeat != null) {
            try { heartbeat.stop(); }
            catch (Exception e) { log.debug("heartbeat stop: {}", e.getMessage()); }
            heartbeat = null;
        }

        // Notify listeners
        if (onSessionLocked != null) {
            Platform.runLater(() -> onSessionLocked.accept(null));
        }
    }

    /**
     * Ends the session (logout).
     */
    public void endSession() {
        log.info("Ending session");
        lockSession();
    }

    /**
     * Returns the current user.
     */
    public User getCurrentUser() {
        return currentUser.get();
    }

    /**
     * Returns the current user property for binding.
     */
    public ObjectProperty<User> currentUserProperty() {
        return currentUser;
    }

    /**
     * Checks if a session is currently active.
     */
    public boolean isSessionActive() {
        return sessionActive && vaultService.isUnlocked();
    }

    /**
     * Sets a callback for when the session is locked.
     */
    public void setOnSessionLocked(Consumer<Void> callback) {
        this.onSessionLocked = callback;
    }

    /**
     * Returns remaining time before auto-lock.
     */
    public Duration getRemainingTime() {
        if (!sessionActive) {
            return Duration.ZERO;
        }
        Instant last = lastActivity.get();
        Duration elapsed = Duration.between(last, Instant.now());
        Duration remaining = autoLockTimeout.minus(elapsed);
        return remaining.isNegative() ? Duration.ZERO : remaining;
    }

    /**
     * Checks if the current user has permission for an operation.
     */
    public boolean hasPermission(Permission permission) {
        User user = currentUser.get();
        if (user == null) {
            return false;
        }

        return switch (permission) {
            case VIEW_DASHBOARD -> true;
            case EXECUTE_OPERATIONS -> user.canExecuteOperations();
            case MODIFY_CONFIG -> user.canModifyConfig();
            case MANAGE_USERS -> user.getRole() == User.Role.ADMIN;
            case CHANGE_PASSWORD -> true;
        };
    }

    /**
     * Permission types.
     */
    public enum Permission {
        VIEW_DASHBOARD,
        EXECUTE_OPERATIONS,
        MODIFY_CONFIG,
        MANAGE_USERS,
        CHANGE_PASSWORD
    }

    private void startAutoLockTimer() {
        stopAutoLockTimer();

        autoLockTimer = new Timer("AutoLockTimer", true);
        autoLockTimer.scheduleAtFixedRate(new TimerTask() {
            @Override
            public void run() {
                if (isSessionExpired()) {
                    log.info("Session expired due to inactivity");
                    lockSession();
                }
            }
        }, 60_000, 60_000); // Check every minute
    }

    private void stopAutoLockTimer() {
        if (autoLockTimer != null) {
            autoLockTimer.cancel();
            autoLockTimer = null;
        }
    }
}
