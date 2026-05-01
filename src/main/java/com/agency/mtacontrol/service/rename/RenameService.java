package com.agency.mtacontrol.service.rename;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * Surface-agnostic contract for renaming a resource's display name.
 *
 * Implementations live next to their owning surface:
 * <ul>
 *   <li>EC2 + Spot Fleet child instances → {@code Ec2RenameService} (CreateTags Name tag)</li>
 *   <li>Azure VMs                        → {@code AzureRenameService} (tag write)</li>
 *   <li>Manual Servers                   → {@code ManualServerRenameService} (registry update)</li>
 * </ul>
 *
 * Calls are async. Implementations must NOT block the JavaFX Application Thread.
 */
public interface RenameService {

    /** Single-resource rename. */
    CompletableFuture<RenameResult> rename(String resourceId, String newName);

    /**
     * Bulk rename. Default batches one-by-one in parallel; surface implementations may
     * override to batch the underlying API call (e.g. EC2 CreateTags accepts up to 20
     * resource IDs per request).
     */
    default CompletableFuture<List<RenameResult>> renameBulk(Map<String, String> renames) {
        if (renames == null || renames.isEmpty()) {
            return CompletableFuture.completedFuture(List.of());
        }
        List<CompletableFuture<RenameResult>> futures = new ArrayList<>(renames.size());
        for (Map.Entry<String, String> e : renames.entrySet()) {
            futures.add(rename(e.getKey(), e.getValue()));
        }
        return CompletableFuture.allOf(futures.toArray(new CompletableFuture[0]))
                .thenApply(v -> futures.stream().map(CompletableFuture::join).toList());
    }

    /**
     * Short label for this resource type, surfaced in the dialog header
     * (e.g. {@code "EC2 Instance"}, {@code "Azure VM"}, {@code "Manual Server"}).
     */
    String getResourceTypeLabel();
}
