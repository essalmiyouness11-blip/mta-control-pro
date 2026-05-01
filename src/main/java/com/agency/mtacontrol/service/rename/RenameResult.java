package com.agency.mtacontrol.service.rename;

/**
 * Outcome of a single rename request.
 *
 * @param resourceId   id of the renamed resource
 * @param oldName      previous Name (for undo / audit)
 * @param newName      requested new Name
 * @param success      true if the underlying API call succeeded
 * @param errorMessage human-readable error if {@code !success}, else null
 */
public record RenameResult(
        String resourceId,
        String oldName,
        String newName,
        boolean success,
        String errorMessage) {

    public static RenameResult ok(String resourceId, String oldName, String newName) {
        return new RenameResult(resourceId, oldName, newName, true, null);
    }

    public static RenameResult fail(String resourceId, String oldName, String newName, String error) {
        return new RenameResult(resourceId, oldName, newName, false, error);
    }
}
