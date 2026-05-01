package com.agency.mtacontrol.service.rename;

import com.agency.mtacontrol.model.Server;
import com.agency.mtacontrol.model.Vault;
import com.agency.mtacontrol.security.VaultService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Objects;
import java.util.concurrent.CompletableFuture;

/**
 * Manual Server (VPS) implementation of {@link RenameService}.
 *
 * No remote call — manual servers live in the encrypted vault. Rename = update the
 * Server's {@code label} field and persist the vault. The save is async (via
 * {@code VaultService.saveCurrentVaultAsync}) so the future completes immediately
 * after the local mutation; vault flushes happen in the background.
 */
public class ManualServerRenameService implements RenameService {

    private static final Logger log = LoggerFactory.getLogger(ManualServerRenameService.class);

    private final VaultService vaultService;

    public ManualServerRenameService(VaultService vaultService) {
        this.vaultService = vaultService;
    }

    @Override
    public String getResourceTypeLabel() {
        return "Manual Server";
    }

    @Override
    public CompletableFuture<RenameResult> rename(String resourceId, String newName) {
        try {
            Vault vault = vaultService.getCurrentVault();
            if (vault == null) {
                return CompletableFuture.completedFuture(
                        RenameResult.fail(resourceId, "", newName, "Vault is not loaded"));
            }
            Server target = vault.getManualServers().stream()
                    .filter(s -> Objects.equals(s.getId(), resourceId))
                    .findFirst()
                    .orElse(null);
            if (target == null) {
                return CompletableFuture.completedFuture(
                        RenameResult.fail(resourceId, "", newName, "Server not found in vault"));
            }
            String oldName = target.getLabel() == null ? "" : target.getLabel();
            target.setLabel(newName);
            vaultService.saveCurrentVaultAsync();
            return CompletableFuture.completedFuture(RenameResult.ok(resourceId, oldName, newName));
        } catch (Exception ex) {
            log.error("Failed to rename manual server {}", resourceId, ex);
            return CompletableFuture.completedFuture(
                    RenameResult.fail(resourceId, "", newName, ex.getMessage()));
        }
    }
}
