# Permission Usage Examples

## Quick Reference

### 1. Check Permission in Code

```java
import com.agency.mtacontrol.security.Permission;
import com.agency.mtacontrol.security.UserSession;
import com.agency.mtacontrol.security.PermissionGuard;

// Simple boolean check
if (UserSession.getInstance().hasPermission(Permission.IP_ALLOCATE)) {
    // User can allocate IPs
    allocateIPs();
}

// Check any of multiple permissions
if (UserSession.getInstance().hasAnyPermission(Permission.IP_ALLOCATE, Permission.IP_RELEASE)) {
    // User can do at least one IP operation
}

// Check all permissions required
if (UserSession.getInstance().hasAllPermissions(Permission.DNS_MANAGE, Permission.PTR_SET)) {
    // User can manage DNS and set PTR
}

// Throw exception if permission denied
try {
    UserSession.getInstance().requirePermission(Permission.CREDENTIALS_MANAGE);
    // Proceed with sensitive operation
} catch (UserSession.PermissionDeniedException e) {
    showAccessDenied(e.getRequiredPermission());
}
```

### 2. Bind UI Elements to Permissions

```java
import com.agency.mtacontrol.security.PermissionGuard;
import com.agency.mtacontrol.security.Permission;

// Disable button if user lacks permission
Button allocateBtn = new Button("Allocate IP");
PermissionGuard.bindDisable(allocateBtn, Permission.IP_ALLOCATE);
// Button is automatically disabled when user doesn't have IP_ALLOCATE permission

// Hide element completely if no permission
VBox adminPanel = new VBox();
PermissionGuard.bindVisible(adminPanel, Permission.SYSTEM_ADMIN);
// Panel is hidden and doesn't take up space when user isn't admin

// Hide for any of multiple permissions
MenuItem dnsMenu = new MenuItem("DNS Management");
PermissionGuard.bindVisible(dnsMenu, Permission.DNS_VIEW, Permission.DNS_MANAGE);
// Visible if user has either permission
```

### 3. Guard Button Actions

```java
// Simple guard - shows error dialog if denied
Button deleteBtn = new Button("Delete IP");
PermissionGuard.guard(deleteBtn, Permission.IP_RELEASE, "delete IP addresses", () -> {
    deleteSelectedIPs();
});

// Guard menu item
MenuItem exportItem = new MenuItem("Export Data");
PermissionGuard.guard(exportItem, Permission.CREDENTIALS_EXPORT, "export credentials", () -> {
    exportCredentials();
});

// Execute with permission check, returns boolean
boolean executed = PermissionGuard.executeIfPermitted(
    Permission.DNS_MANAGE,
    "modify DNS records",
    () -> {
        saveDnsChanges();
    }
);
if (!executed) {
    log.info("DNS changes not saved - permission denied");
}
```

### 4. Conditional UI Building

```java
private HBox buildActionBar() {
    HBox actionBar = new HBox(12);

    // Always show view button
    Button viewBtn = new Button("View Details");
    actionBar.getChildren().add(viewBtn);

    // Only show edit button for operators and above
    if (UserSession.getInstance().hasPermission(Permission.IP_RENEW)) {
        Button editBtn = new Button("Edit");
        actionBar.getChildren().add(editBtn);
    }

    // Only show delete for admins
    if (UserSession.getInstance().hasPermission(Permission.IP_RELEASE)) {
        Button deleteBtn = new Button("Delete");
        deleteBtn.setStyle("-fx-background-color: #dc3545;");
        actionBar.getChildren().add(deleteBtn);
    }

    // Admin-only section
    if (PermissionGuard.isAdmin()) {
        Separator sep = new Separator(Orientation.VERTICAL);
        Button adminBtn = new Button("Admin Tools");
        actionBar.getChildren().addAll(sep, adminBtn);
    }

    return actionBar;
}
```

### 5. Table Row Actions Based on Permission

```java
private TableColumn<IpAllocation, Void> createActionsColumn() {
    TableColumn<IpAllocation, Void> col = new TableColumn<>("Actions");

    col.setCellFactory(param -> new TableCell<>() {
        private final Button viewBtn = new Button("View");
        private final Button renewBtn = new Button("Renew");
        private final Button releaseBtn = new Button("Release");
        private final HBox box = new HBox(4);

        {
            // Bind permissions
            PermissionGuard.bindDisable(renewBtn, Permission.IP_RENEW);
            PermissionGuard.bindDisable(releaseBtn, Permission.IP_RELEASE);

            viewBtn.setOnAction(e -> viewIP(getTableRow().getItem()));
            renewBtn.setOnAction(e -> renewIP(getTableRow().getItem()));
            releaseBtn.setOnAction(e -> releaseIP(getTableRow().getItem()));

            box.getChildren().addAll(viewBtn, renewBtn, releaseBtn);
        }

        @Override
        protected void updateItem(Void item, boolean empty) {
            super.updateItem(item, empty);
            setGraphic(empty ? null : box);
        }
    });

    return col;
}
```

### 6. Audit Logging

```java
import com.agency.mtacontrol.security.UserSession;
import com.agency.mtacontrol.security.UserSession.AuditAction;

// Log an action
UserSession.getInstance().audit(AuditAction.IP_ALLOCATE,
    "Allocated 5 IPs in eu-west-1");

// Log with more detail
UserSession.getInstance().audit(AuditAction.DNS_UPDATE,
    "Updated A record for mail.example.com: 192.168.1.1 -> 10.0.0.1");

// Log credential access
UserSession.getInstance().audit(AuditAction.CREDENTIAL_ADD,
    "Added AWS credentials for account 123456789");

// Log operation status
UserSession.getInstance().audit(AuditAction.OPERATION_START,
    "Started IP renewal for 50 addresses");
```

### 7. Using PermissionBridge (Hybrid Mode)

```java
import com.agency.mtacontrol.security.PermissionBridge;

// Check using legacy permission (maps to new system)
if (PermissionBridge.hasPermission(User.Permission.EXECUTE_IP_OPERATIONS)) {
    // Works with both old and new permission systems
}

// Check using new permission (maps to legacy system)
if (PermissionBridge.hasPermission(Permission.IP_RENEW)) {
    // Works with both systems
}

// Get current username from either system
String username = PermissionBridge.getCurrentUsername();

// Check admin status in either system
if (PermissionBridge.isAdmin()) {
    showAdminPanel();
}
```

### 8. Permission-Based Menu Building

```java
private MenuBar buildMenuBar() {
    MenuBar menuBar = new MenuBar();

    // File menu - available to all
    Menu fileMenu = new Menu("File");
    MenuItem exitItem = new MenuItem("Exit");
    fileMenu.getItems().add(exitItem);

    // Operations menu - check permissions for each item
    Menu opsMenu = new Menu("Operations");

    MenuItem allocateItem = new MenuItem("Allocate IPs");
    PermissionGuard.guard(allocateItem, Permission.IP_ALLOCATE, "allocate IPs", this::showAllocateDialog);
    if (UserSession.getInstance().hasPermission(Permission.IP_ALLOCATE)) {
        opsMenu.getItems().add(allocateItem);
    }

    MenuItem renewItem = new MenuItem("Renew IPs");
    PermissionGuard.guard(renewItem, Permission.IP_RENEW, "renew IPs", this::showRenewDialog);
    if (UserSession.getInstance().hasPermission(Permission.IP_RENEW)) {
        opsMenu.getItems().add(renewItem);
    }

    // Admin menu - only for admins
    if (UserSession.getInstance().hasPermission(Permission.USERS_MANAGE)) {
        Menu adminMenu = new Menu("Admin");

        MenuItem usersItem = new MenuItem("User Management");
        usersItem.setOnAction(e -> showUserManagement());

        MenuItem auditItem = new MenuItem("Audit Log");
        auditItem.setOnAction(e -> showAuditLog());

        adminMenu.getItems().addAll(usersItem, auditItem);
        menuBar.getMenus().add(adminMenu);
    }

    menuBar.getMenus().addAll(fileMenu, opsMenu);
    return menuBar;
}
```

### 9. Creating Observable Permission Bindings

```java
import javafx.beans.binding.BooleanBinding;
import com.agency.mtacontrol.security.PermissionGuard;

// Create a reusable binding
BooleanBinding canManageIPs = PermissionGuard.hasAnyPermission(
    Permission.IP_ALLOCATE,
    Permission.IP_RELEASE,
    Permission.IP_RENEW
);

// Use in multiple places
button1.disableProperty().bind(canManageIPs.not());
button2.disableProperty().bind(canManageIPs.not());
panel.visibleProperty().bind(canManageIPs);

// Combine with other conditions
BooleanBinding canOperate = canManageIPs.and(awsSessionActive);
operateButton.disableProperty().bind(canOperate.not());
```

### 10. Complete Example: Protected Dialog

```java
public class ProtectedOperationDialog extends Dialog<Void> {

    public ProtectedOperationDialog() {
        // Check permission before even showing dialog
        if (!UserSession.getInstance().hasPermission(Permission.IP_BULK_MANAGE)) {
            throw new UserSession.PermissionDeniedException(Permission.IP_BULK_MANAGE);
        }

        setTitle("Bulk IP Operation");

        VBox content = new VBox(16);

        // Different options based on permissions
        if (UserSession.getInstance().hasPermission(Permission.IP_ALLOCATE)) {
            Button allocateBtn = new Button("Bulk Allocate");
            content.getChildren().add(allocateBtn);
        }

        if (UserSession.getInstance().hasPermission(Permission.IP_RELEASE)) {
            Button releaseBtn = new Button("Bulk Release");
            releaseBtn.setStyle("-fx-background-color: #dc3545; -fx-text-fill: white;");
            content.getChildren().add(releaseBtn);
        }

        // Execute button with final permission check
        Button executeBtn = new Button("Execute");
        executeBtn.setOnAction(e -> {
            // Audit the action
            UserSession.getInstance().audit(
                AuditAction.OPERATION_START,
                "Started bulk IP operation"
            );

            // Execute with permission verification
            PermissionGuard.executeIfPermitted(
                Permission.IP_BULK_MANAGE,
                "execute bulk operation",
                () -> {
                    executeBulkOperation();
                    close();
                }
            );
        });

        content.getChildren().add(executeBtn);
        getDialogPane().setContent(content);
        getDialogPane().getButtonTypes().add(ButtonType.CANCEL);
    }

    public static void showIfPermitted(Window owner) {
        if (UserSession.getInstance().hasPermission(Permission.IP_BULK_MANAGE)) {
            ProtectedOperationDialog dialog = new ProtectedOperationDialog();
            dialog.initOwner(owner);
            dialog.showAndWait();
        } else {
            Alert alert = new Alert(Alert.AlertType.WARNING);
            alert.setTitle("Access Denied");
            alert.setHeaderText("Permission Required");
            alert.setContentText("You need the 'Bulk IP Operations' permission.");
            alert.initOwner(owner);
            alert.showAndWait();
        }
    }
}
```

## Permission Codes Quick Reference

| Permission | Code | Description |
|------------|------|-------------|
| IP_VIEW | ip:view | View IP allocations |
| IP_ALLOCATE | ip:allocate | Allocate new IPs |
| IP_RELEASE | ip:release | Release IPs |
| IP_RENEW | ip:renew | Renew IP operations |
| IP_BULK_MANAGE | ip:bulk | Bulk IP operations |
| PTR_VIEW | ptr:view | View PTR records |
| PTR_SET | ptr:set | Set PTR records |
| DNS_VIEW | dns:view | View DNS |
| DNS_MANAGE | dns:manage | Manage DNS |
| CREDENTIALS_VIEW | credentials:view | View credentials |
| CREDENTIALS_MANAGE | credentials:manage | Manage credentials |
| OPERATIONS_VIEW | operations:view | View operations |
| OPERATIONS_EXECUTE | operations:execute | Execute operations |
| SETTINGS_VIEW | settings:view | View settings |
| SETTINGS_MANAGE | settings:manage | Manage settings |
| USERS_VIEW | users:view | View users |
| USERS_MANAGE | users:manage | Manage users |
| USERS_AUDIT | users:audit | View audit logs |
| SYSTEM_ADMIN | system:admin | Full admin access |
