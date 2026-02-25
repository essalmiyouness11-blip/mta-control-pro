package com.agency.mtacontrol.security;

import javafx.beans.binding.Bindings;
import javafx.beans.binding.BooleanBinding;
import javafx.scene.Node;
import javafx.scene.control.*;

/**
 * Utility class for binding UI controls to permissions.
 * Provides reactive UI updates based on user permissions.
 *
 * Usage examples:
 *   PermissionGuard.bindDisable(allocateButton, Permission.IP_ALLOCATE);
 *   PermissionGuard.bindVisible(adminPanel, Permission.SYSTEM_ADMIN);
 *   PermissionGuard.guard(deleteButton, Permission.IP_RELEASE, "delete IPs");
 */
public final class PermissionGuard {

    private PermissionGuard() {
        // Utility class
    }

    /**
     * Create a binding that is true when the user has the permission.
     */
    public static BooleanBinding hasPermission(Permission permission) {
        return Bindings.createBooleanBinding(
                () -> UserSession.getInstance().hasPermission(permission),
                UserSession.getInstance().authenticatedProperty(),
                UserSession.getInstance().currentLicenseProperty()
        );
    }

    /**
     * Create a binding that is true when the user has any of the permissions.
     */
    public static BooleanBinding hasAnyPermission(Permission... permissions) {
        return Bindings.createBooleanBinding(
                () -> UserSession.getInstance().hasAnyPermission(permissions),
                UserSession.getInstance().authenticatedProperty(),
                UserSession.getInstance().currentLicenseProperty()
        );
    }

    /**
     * Create a binding that is true when the user has all permissions.
     */
    public static BooleanBinding hasAllPermissions(Permission... permissions) {
        return Bindings.createBooleanBinding(
                () -> UserSession.getInstance().hasAllPermissions(permissions),
                UserSession.getInstance().authenticatedProperty(),
                UserSession.getInstance().currentLicenseProperty()
        );
    }

    /**
     * Bind a node's disable property to lack of permission.
     * Node will be disabled when user doesn't have the permission.
     */
    public static void bindDisable(Node node, Permission permission) {
        node.disableProperty().bind(hasPermission(permission).not());
    }

    /**
     * Bind a node's disable property to lack of any permission.
     */
    public static void bindDisable(Node node, Permission... permissions) {
        node.disableProperty().bind(hasAnyPermission(permissions).not());
    }

    /**
     * Bind a node's visibility to a permission.
     * Node will be invisible when user doesn't have the permission.
     */
    public static void bindVisible(Node node, Permission permission) {
        BooleanBinding hasPermBinding = hasPermission(permission);
        node.visibleProperty().bind(hasPermBinding);
        node.managedProperty().bind(hasPermBinding);
    }

    /**
     * Bind a node's visibility to any of the permissions.
     */
    public static void bindVisible(Node node, Permission... permissions) {
        BooleanBinding hasPermBinding = hasAnyPermission(permissions);
        node.visibleProperty().bind(hasPermBinding);
        node.managedProperty().bind(hasPermBinding);
    }

    /**
     * Guard a button with permission check on click.
     * Shows an error message if permission is denied.
     *
     * @param button The button to guard
     * @param permission Required permission
     * @param actionDescription Description for error message (e.g., "delete IPs")
     * @param action The action to perform if permitted
     */
    public static void guard(Button button, Permission permission, String actionDescription, Runnable action) {
        button.setOnAction(e -> {
            if (UserSession.getInstance().hasPermission(permission)) {
                action.run();
            } else {
                showPermissionDenied(permission, actionDescription);
            }
        });
    }

    /**
     * Guard a menu item with permission check.
     */
    public static void guard(MenuItem menuItem, Permission permission, String actionDescription, Runnable action) {
        menuItem.setOnAction(e -> {
            if (UserSession.getInstance().hasPermission(permission)) {
                action.run();
            } else {
                showPermissionDenied(permission, actionDescription);
            }
        });
    }

    /**
     * Execute an action only if the user has the required permission.
     * Returns true if the action was executed.
     */
    public static boolean executeIfPermitted(Permission permission, String actionDescription, Runnable action) {
        if (UserSession.getInstance().hasPermission(permission)) {
            action.run();
            return true;
        } else {
            showPermissionDenied(permission, actionDescription);
            return false;
        }
    }

    /**
     * Check permission and throw if denied.
     */
    public static void requirePermission(Permission permission) throws UserSession.PermissionDeniedException {
        UserSession.getInstance().requirePermission(permission);
    }

    /**
     * Show permission denied alert.
     */
    private static void showPermissionDenied(Permission permission, String actionDescription) {
        Alert alert = new Alert(Alert.AlertType.WARNING);
        alert.setTitle("Permission Denied");
        alert.setHeaderText("You don't have permission to " + actionDescription);
        alert.setContentText("Required permission: " + permission.getDisplayName() + "\n" +
                "(" + permission.getCode() + ")\n\n" +
                "Contact your administrator if you need this access.");
        alert.showAndWait();

        // Log the attempt
        UserSession.getInstance().audit(UserSession.AuditAction.PERMISSION_DENIED,
                "Attempted: " + actionDescription + " (requires " + permission.getCode() + ")");
    }

    /**
     * Create a styled "Permission Required" tooltip.
     */
    public static Tooltip createPermissionTooltip(Permission permission) {
        Tooltip tooltip = new Tooltip();
        tooltip.setText("Requires: " + permission.getDisplayName() + "\n" +
                permission.getDescription());
        tooltip.setStyle("-fx-font-size: 11px;");
        return tooltip;
    }

    /**
     * Apply permission-based styling to a control.
     * Adds a visual indicator when the user lacks permission.
     */
    public static void applyPermissionStyle(Control control, Permission permission) {
        BooleanBinding hasPermBinding = hasPermission(permission);

        hasPermBinding.addListener((obs, old, hasPerm) -> {
            if (hasPerm) {
                control.setStyle(control.getStyle().replace("-fx-opacity: 0.5;", ""));
                control.setTooltip(null);
            } else {
                if (!control.getStyle().contains("-fx-opacity: 0.5;")) {
                    control.setStyle(control.getStyle() + "-fx-opacity: 0.5;");
                }
                control.setTooltip(createPermissionTooltip(permission));
            }
        });

        // Apply initial state
        if (!hasPermBinding.get()) {
            control.setStyle(control.getStyle() + "-fx-opacity: 0.5;");
            control.setTooltip(createPermissionTooltip(permission));
        }
    }

    /**
     * Check if user is authenticated.
     */
    public static boolean isAuthenticated() {
        return UserSession.getInstance().isAuthenticated();
    }

    /**
     * Get the current user's role.
     */
    public static Role getCurrentRole() {
        return UserSession.getInstance().getRole();
    }

    /**
     * Check if current user has admin privileges.
     */
    public static boolean isAdmin() {
        Role role = getCurrentRole();
        return role == Role.SUPER_ADMIN || role == Role.ADMIN;
    }

    /**
     * Check if current user is super admin.
     */
    public static boolean isSuperAdmin() {
        return getCurrentRole() == Role.SUPER_ADMIN;
    }
}
