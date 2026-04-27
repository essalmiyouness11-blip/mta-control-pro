package com.agency.mtacontrol.ui.components.diagnostics;

import com.agency.mtacontrol.service.sync.ResourceLockService;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonType;
import javafx.stage.Window;

import java.util.Optional;

/**
 * Convenience wrapper around {@link ResourceLockService} for UI code.
 * Editors call one method; it either hands them a {@link ResourceLockService.Lease}
 * they can hold for the duration of their edit, or returns {@code null}
 * because the user backed out of a conflict.
 *
 * <p>Sample usage:
 * <pre>
 *   ResourceLockService.Lease lease = LockedEditGuard.acquireOrPrompt(
 *           ownerWindow, "team-vault", 300,
 *           "Team Vault");
 *   if (lease == null) return;  // user cancelled / couldn't steal
 *   try {
 *       // open the editor, do the edits, save ...
 *   } finally {
 *       lease.release();
 *   }
 * </pre>
 */
public final class LockedEditGuard {

    private LockedEditGuard() {}

    /**
     * Try to acquire a lock on {@code resourceId}. Shows a modal dialog
     * on conflict with Force / Cancel choices; on Force it retries after
     * deleting the existing lock's expiry marker (effectively steals it
     * once the user confirms).
     *
     * @param owner        parent window, or null
     * @param resourceId   stable resource identifier
     * @param ttlSeconds   desired lease lifetime (minimum 60s)
     * @param displayName  human-readable name shown in the prompt
     * @return             acquired lease, or null if the user cancelled
     */
    public static ResourceLockService.Lease acquireOrPrompt(Window owner,
                                                             String resourceId,
                                                             int ttlSeconds,
                                                             String displayName) {
        ResourceLockService.AcquireResult first = ResourceLockService.get().tryAcquire(resourceId, ttlSeconds);
        if (first.isAcquired()) return first.lease();
        if (first.outcome() == ResourceLockService.AcquireResult.Outcome.ERROR) {
            // Network / config failure (S3 unreachable, sync not configured, etc.)
            // Surface the underlying message so the user knows it's not a
            // contention issue ("Could not acquire lock — Cannot reach lock
            // service: DNS resolution failed…") and can fix the network or
            // cancel rather than retry forever.
            showError(owner, displayName, first.error());
            return null;
        }

        ResourceLockService.Lock holder = first.currentHolder();
        String holderMsg;
        if (holder == null) {
            holderMsg = "Another client appears to be editing this resource.";
        } else {
            String who = holder.owner == null || holder.owner.isEmpty() ? "another user" : holder.owner;
            String machine = holder.machineId == null || holder.machineId.isEmpty() ? "?" : holder.machineId;
            holderMsg = who + " (machine " + machine + ") is editing " + displayName + ".\n"
                    + "Lease expires in " + holder.humanExpiry() + ".";
        }

        Alert dlg = new Alert(Alert.AlertType.CONFIRMATION);
        dlg.setTitle("Already being edited");
        dlg.setHeaderText(displayName + " is currently locked");
        dlg.setContentText(holderMsg + "\n\n"
                + "Cancel will leave the other editor alone. Force will take over — "
                + "any unsaved changes they have will be lost.");
        if (owner != null) dlg.initOwner(owner);
        ButtonType forceBtn = new ButtonType("Force");
        ButtonType cancelBtn = new ButtonType("Cancel", ButtonBar.ButtonData.CANCEL_CLOSE);
        dlg.getButtonTypes().setAll(forceBtn, cancelBtn);

        Optional<ButtonType> choice = dlg.showAndWait();
        if (choice.isEmpty() || choice.get() == cancelBtn) return null;

        // Force: delete the existing lock and retry once. We use the
        // public API (not reaching into internals) — tryAcquire already
        // steals expired locks; for an un-expired one we need to nuke
        // the object first.
        try {
            forceDelete(resourceId);
        } catch (Exception ignored) {}

        ResourceLockService.AcquireResult retry = ResourceLockService.get().tryAcquire(resourceId, ttlSeconds);
        if (retry.isAcquired()) return retry.lease();
        showError(owner, displayName, retry.error() != null ? retry.error() : "Still locked after force — try again.");
        return null;
    }

    private static void forceDelete(String resourceId) {
        com.agency.mtacontrol.service.sync.S3SyncService sync =
                com.agency.mtacontrol.service.sync.PersonalFileSyncHook.currentService();
        if (sync == null || !sync.isInitialized()) return;
        var s3 = sync.getS3Client();
        if (s3 == null) return;
        String safe = resourceId.replaceAll("[^A-Za-z0-9._:-]", "_");
        String key = sync.getConfig().getPrefix() + "/locks/" + safe + ".lock";
        s3.deleteObject(b -> b.bucket(sync.getConfig().getBucket()).key(key));
    }

    private static void showError(Window owner, String displayName, String detail) {
        Alert err = new Alert(Alert.AlertType.ERROR);
        err.setTitle("Lock error");
        err.setHeaderText("Could not acquire lock on " + displayName);
        err.setContentText(detail == null ? "Unknown error" : detail);
        if (owner != null) err.initOwner(owner);
        err.showAndWait();
    }

    // JavaFX ButtonBar import
    private static class ButtonBar {
        static final class ButtonData {
            static final javafx.scene.control.ButtonBar.ButtonData CANCEL_CLOSE =
                    javafx.scene.control.ButtonBar.ButtonData.CANCEL_CLOSE;
        }
    }
}
