package com.agency.mtacontrol.service.rename;

import com.azure.resourcemanager.AzureResourceManager;
import com.azure.resourcemanager.compute.models.VirtualMachine;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Supplier;

/**
 * Azure VM implementation of {@link RenameService}.
 *
 * Azure VMs cannot be truly renamed without recreate. We instead write a
 * {@code DisplayName} tag, which the VM list view reads in preference to {@code vm.name()}.
 * Effect: the user-visible name updates immediately and is shared across users/portals,
 * while the underlying resource id and Azure object name remain stable.
 *
 * The {@link Supplier} is resolved lazily on each call so credential rotations or
 * account switches in the parent app pick up the new client without recreating the service.
 */
public class AzureRenameService implements RenameService {

    private static final Logger log = LoggerFactory.getLogger(AzureRenameService.class);

    /** Tag key written by this service and read by {@code AzureCloudService.convertVmToServer}. */
    public static final String DISPLAY_NAME_TAG = "DisplayName";

    private final Supplier<AzureResourceManager> azureSupplier;
    private final Executor executor;

    public AzureRenameService(Supplier<AzureResourceManager> azureSupplier, Executor executor) {
        this.azureSupplier = azureSupplier;
        this.executor = executor;
    }

    @Override
    public String getResourceTypeLabel() {
        return "Azure VM";
    }

    @Override
    public CompletableFuture<RenameResult> rename(String resourceId, String newName) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                AzureResourceManager azure = azureSupplier.get();
                if (azure == null) {
                    return RenameResult.fail(resourceId, "", newName, "No Azure account configured");
                }
                VirtualMachine vm = azure.virtualMachines().getById(resourceId);
                if (vm == null) {
                    return RenameResult.fail(resourceId, "", newName, "VM not found: " + resourceId);
                }
                String oldName = vm.tags().getOrDefault(DISPLAY_NAME_TAG, vm.name());

                Map<String, String> mergedTags = new HashMap<>(vm.tags());
                mergedTags.put(DISPLAY_NAME_TAG, newName);
                vm.update().withTags(mergedTags).apply();

                return RenameResult.ok(resourceId, oldName, newName);
            } catch (Exception ex) {
                log.warn("Azure VM rename failed for {}: {}", resourceId, ex.getMessage());
                return RenameResult.fail(resourceId, "", newName, ex.getMessage());
            }
        }, executor);
    }
}
