# Security & User Management Integration Guide

## Overview

MTA Control Center now has two authentication systems:

1. **Vault-Based Authentication** (Existing) - Password-based with encrypted vault storage
2. **License-Based Authentication** (New) - Cryptographically signed license files for multi-machine deployment

## Architecture

```
┌─────────────────────────────────────────────────────────────────────────────┐
│                          AUTHENTICATION FLOW                                │
├─────────────────────────────────────────────────────────────────────────────┤
│                                                                             │
│   ┌─────────────────┐         ┌─────────────────┐         ┌──────────────┐ │
│   │ License-Based   │         │  Vault-Based    │         │   Combined   │ │
│   │ (Multi-Machine) │   OR    │ (Single-Machine)│   OR    │   (Hybrid)   │ │
│   └────────┬────────┘         └────────┬────────┘         └──────┬───────┘ │
│            │                           │                         │         │
│            ▼                           ▼                         ▼         │
│   ┌─────────────────────────────────────────────────────────────────────┐  │
│   │                         UserSession                                 │  │
│   │   - Current user identity                                           │  │
│   │   - Effective permissions                                           │  │
│   │   - Session metadata                                                │  │
│   └─────────────────────────────────────────────────────────────────────┘  │
│            │                                                               │
│            ▼                                                               │
│   ┌─────────────────────────────────────────────────────────────────────┐  │
│   │                      PermissionGuard                                │  │
│   │   - UI element binding                                              │  │
│   │   - Action authorization                                            │  │
│   └─────────────────────────────────────────────────────────────────────┘  │
│            │                                                               │
│            ▼                                                               │
│   ┌─────────────────────────────────────────────────────────────────────┐  │
│   │                        AuditLogger                                  │  │
│   │   - Persistent event logging                                        │  │
│   │   - Security audit trail                                            │  │
│   └─────────────────────────────────────────────────────────────────────┘  │
│                                                                             │
└─────────────────────────────────────────────────────────────────────────────┘
```

## Integration Options

### Option 1: Replace Existing Auth with License-Based (Recommended for Multi-Machine)

Modify `MtaControlApp.java`:

```java
import com.agency.mtacontrol.security.AuthenticationManager;
import com.agency.mtacontrol.security.UserSession;
import com.agency.mtacontrol.security.PermissionGuard;

public class MtaControlApp extends Application {

    private AuthenticationManager authManager;

    @Override
    public void start(Stage stage) {
        this.primaryStage = stage;

        Path appDataDir = getAppDataDirectory();
        authManager = new AuthenticationManager(appDataDir);

        // Authenticate first
        if (!authManager.authenticate(stage)) {
            log.info("Authentication cancelled");
            Platform.exit();
            return;
        }

        // Initialize other services with authenticated session
        vaultService = new VaultService(appDataDir);
        // ... rest of initialization

        showMainScreen();
        stage.show();
    }

    @Override
    public void stop() {
        if (authManager != null) {
            authManager.shutdown();
        }
    }
}
```

### Option 2: Add License Auth as Additional Layer (Hybrid)

Keep existing vault auth, add license-based permissions:

```java
// In LoginController, after successful vault authentication:
private void handleLogin() {
    // ... existing auth code ...

    if (userOpt.isPresent()) {
        sessionManager.startSession(userOpt.get());

        // Also load license for permissions
        loadUserLicense(userOpt.get().getUsername());

        Platform.runLater(() -> onLoginSuccess.run());
    }
}

private void loadUserLicense(String username) {
    Path licensePath = dataDirectory.resolve(username + ".mtakey");
    if (Files.exists(licensePath)) {
        try {
            LicenseManager licenseManager = LicenseManager.getInstance(dataDirectory);
            UserLicense license = licenseManager.loadLicense(licensePath);

            if (license.isSignatureValid() && !license.isExpired()) {
                UserSession.getInstance().startSession(license);
            }
        } catch (Exception e) {
            log.warn("Failed to load user license", e);
        }
    }
}
```

### Option 3: Permission Check Only (Minimal Changes)

Use license system only for permission checks without changing login:

```java
// In any controller that needs permission checks:
import com.agency.mtacontrol.security.PermissionGuard;
import com.agency.mtacontrol.security.Permission;

public class MainController {

    private void buildUI() {
        // Disable buttons based on permissions
        PermissionGuard.bindDisable(allocateButton, Permission.IP_ALLOCATE);
        PermissionGuard.bindDisable(releaseButton, Permission.IP_RELEASE);
        PermissionGuard.bindVisible(adminPanel, Permission.SYSTEM_ADMIN);

        // Guard actions
        deleteButton.setOnAction(e -> {
            PermissionGuard.executeIfPermitted(Permission.IP_RELEASE, "delete IPs", () -> {
                // Delete logic
            });
        });
    }
}
```

## Adding User Management Menu

In `MainController.java`, add a menu item for user management:

```java
import com.agency.mtacontrol.ui.components.UserManagementPanel;
import com.agency.mtacontrol.security.Permission;
import com.agency.mtacontrol.security.PermissionGuard;

// In buildMenuBar() or buildToolbar():
MenuItem userManagement = new MenuItem("User Management");
userManagement.setOnAction(e -> {
    if (PermissionGuard.isAuthenticated()) {
        UserManagementPanel.show(primaryStage, dataDirectory);
    }
});

// Only show for users with appropriate permissions
PermissionGuard.bindVisible(userManagement, Permission.USERS_VIEW);
```

## File Locations

| Component | Path |
|-----------|------|
| Master Key (encrypted) | `~/.config/mta-control-center/master.key.enc` |
| Public Key | `~/.config/mta-control-center/public.key` |
| License Files | `~/.config/mta-control-center/*.mtakey` |
| Audit Logs | `~/.config/mta-control-center/audit/audit-YYYY-MM-DD.jsonl` |
| Existing Vault | `~/.config/mta-control-center/vault.enc` |

## Permission Codes Reference

| Code | Description |
|------|-------------|
| `ip:view` | View IP allocations |
| `ip:allocate` | Allocate new Elastic IPs |
| `ip:release` | Release Elastic IPs |
| `ip:renew` | Execute IP renewal operations |
| `ptr:view` | View PTR records |
| `ptr:set` | Set PTR records |
| `dns:view` | View DNS records |
| `dns:manage` | Manage DNS records |
| `credentials:view` | View credentials (masked) |
| `credentials:manage` | Manage credentials |
| `users:view` | View user licenses |
| `users:manage` | Create/revoke licenses |
| `users:audit` | View audit logs |
| `system:admin` | Full system access |

## Role Definitions

| Role | Permissions |
|------|-------------|
| `SUPER_ADMIN` | All permissions (system:admin) |
| `ADMIN` | All operational permissions (no user management) |
| `OPERATOR` | Execute operations, manage IPs/PTR, view credentials |
| `DNS_MANAGER` | DNS and PTR operations only |
| `IP_MANAGER` | IP management only |
| `VIEWER` | Read-only access |
| `CUSTOM` | No baseline, all from overrides |

## Deployment Workflow

### 1. Initial Admin Setup

```bash
# On admin machine, first run:
# - Choose "Administrator Setup" in wizard
# - Create master password
# - Creates: master.key.enc, public.key, admin.mtakey
```

### 2. Distribute Public Key

```bash
# Copy public.key to client machines
# OR share the Base64 string from User Management panel
```

### 3. Client Machine Setup

```bash
# On each client machine, first run:
# - Choose "Client Setup" in wizard
# - Paste public key
```

### 4. Create User Licenses

```bash
# On admin machine:
# - Open User Management > License Management
# - Enter master password
# - Create license with appropriate role
# - Send .mtakey file to user
```

### 5. User Login

```bash
# User places .mtakey file somewhere accessible
# - Open Login dialog
# - Browse to .mtakey file
# - Click Sign In
```

## Security Best Practices

1. **Master Password**: Use a strong password (12+ chars, mixed case, numbers, symbols)
2. **License Expiration**: Set reasonable expiration dates for non-admin licenses
3. **Machine Binding**: Enable for sensitive environments to prevent license sharing
4. **Audit Review**: Regularly review audit logs for suspicious activity
5. **Key Rotation**: Periodically regenerate keys and reissue licenses
6. **Backup**: Backup `master.key.enc` securely (losing it means regenerating all licenses)

## Troubleshooting

### "Invalid Signature" Error
- Public key on client doesn't match the one used to sign the license
- Re-import the correct public key from admin machine

### "License Expired" Error
- Create a new license with updated expiration date

### "Not Valid for This Machine" Error
- License is machine-bound to a different machine ID
- Create a new license for this machine or remove machine binding

### "Cannot Sign Licenses" Error
- Master key not loaded
- Enter master password to unlock signing capability

