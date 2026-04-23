package com.agency.mtacontrol.service.sync;

import com.agency.mtacontrol.security.AuditLogger;
import com.agency.mtacontrol.security.UserSession;
import com.agency.mtacontrol.security.VaultService;
import com.agency.mtacontrol.security.UserService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;

/**
 * Orchestrator that composes VaultService + UserService + S3SyncService.
 * Handles the sync-after-save workflow and conflict resolution.
 */
public class SyncAwareVaultService {

    private static final Logger log = LoggerFactory.getLogger(SyncAwareVaultService.class);

    private final VaultService vaultService;
    private final UserService userService;
    private final S3SyncService s3SyncService;
    private final AuditLogger auditLogger;

    public SyncAwareVaultService(VaultService vaultService, UserService userService,
                                  S3SyncService s3SyncService) {
        this.vaultService = vaultService;
        this.userService = userService;
        this.s3SyncService = s3SyncService;
        this.auditLogger = AuditLogger.getInstance();
    }

    /**
     * Save vault locally, then push to S3.
     * Returns the sync result (may be CONFLICT).
     */
    public SyncResult saveAndPush(String username) {
        try {
            vaultService.saveCurrentVault();
            byte[] vaultBytes = vaultService.getEncryptedVaultBytes();
            SyncResult result = s3SyncService.pushVault(vaultBytes, username);

            if (result.outcome() == SyncResult.SyncOutcome.SUCCESS) {
                auditLogger.log(UserSession.AuditAction.SETTINGS_CHANGE,
                        "Vault synced to remote by " + username);
                try {
                    ActivityStreamService.recordEvent("vault.save", "team-vault");
                } catch (Throwable ignored) {}
            } else if (result.outcome() == SyncResult.SyncOutcome.CONFLICT) {
                log.warn("Vault push conflict detected");
                try {
                    ActivityStreamService.recordEvent("vault.save.conflict", "team-vault");
                } catch (Throwable ignored) {}
            }

            return result;
        } catch (IOException e) {
            log.error("Failed to save and push vault", e);
            return new SyncResult(SyncResult.SyncOutcome.ERROR, "Save failed: " + e.getMessage(), null);
        }
    }

    /**
     * Save users vault locally, then push to S3.
     */
    public SyncResult saveUsersAndPush(String username) {
        try {
            byte[] usersBytes = userService.getEncryptedUsersVaultBytes();
            SyncResult result = s3SyncService.pushUsersVault(usersBytes, username);

            if (result.outcome() == SyncResult.SyncOutcome.SUCCESS) {
                auditLogger.log(UserSession.AuditAction.SETTINGS_CHANGE,
                        "Users vault synced to remote by " + username);
                try {
                    ActivityStreamService.recordEvent("users-vault.save", "users-vault");
                } catch (Throwable ignored) {}
            }

            return result;
        } catch (IOException e) {
            log.error("Failed to save and push users vault", e);
            return new SyncResult(SyncResult.SyncOutcome.ERROR, "Save failed: " + e.getMessage(), null);
        }
    }

    /**
     * Handle a sync conflict by pulling remote or force-pushing local.
     */
    public SyncResult handleConflict(ConflictAction action, String username) {
        try {
            if (action == ConflictAction.PULL_REMOTE) {
                SyncResult vaultPull = s3SyncService.pullVault();
                SyncResult usersPull = s3SyncService.pullUsersVault();
                if (vaultPull.isSuccess() && usersPull.isSuccess()) {
                    return new SyncResult(SyncResult.SyncOutcome.SUCCESS, "Pulled remote changes", null);
                }
                return vaultPull.isSuccess() ? usersPull : vaultPull;

            } else if (action == ConflictAction.FORCE_PUSH) {
                byte[] vault = vaultService.getEncryptedVaultBytes();
                byte[] users = userService.getEncryptedUsersVaultBytes();
                return s3SyncService.forcePush(vault, users, username);
            }

            return new SyncResult(SyncResult.SyncOutcome.ERROR, "Unknown action", null);
        } catch (IOException e) {
            log.error("Conflict resolution failed", e);
            return new SyncResult(SyncResult.SyncOutcome.ERROR, "Conflict resolution failed: " + e.getMessage(), null);
        }
    }

    public enum ConflictAction {
        PULL_REMOTE,
        FORCE_PUSH
    }
}
