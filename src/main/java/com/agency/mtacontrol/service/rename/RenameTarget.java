package com.agency.mtacontrol.service.rename;

/**
 * A resource whose Name tag (or registry name) is about to be renamed.
 * Used to feed the {@code RenameDialog}'s preview and the bulk pattern engine.
 *
 * @param resourceId   stable identifier (e.g. {@code i-abc123}, Azure VM resource ID,
 *                     Manual Server registry ID); never null
 * @param currentName  current Name tag value (may be empty/null if unset)
 * @param azOrRegion   short location suffix used by the {@code {az}} pattern token
 *                     (e.g. {@code us-west-2a}, {@code eastus}); may be null
 */
public record RenameTarget(String resourceId, String currentName, String azOrRegion) {

    public RenameTarget(String resourceId, String currentName) {
        this(resourceId, currentName, null);
    }

    public String safeCurrentName() {
        return currentName == null ? "" : currentName;
    }
}
