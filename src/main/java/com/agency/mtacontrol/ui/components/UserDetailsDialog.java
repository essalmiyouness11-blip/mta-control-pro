package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.model.User;
import com.agency.mtacontrol.security.*;
import com.agency.mtacontrol.service.cloud.CloudAccount;
import com.agency.mtacontrol.service.cloud.CloudAccountRegistry;
import com.agency.mtacontrol.ui.components.DialogStyler;
import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.stage.FileChooser;
import javafx.stage.Window;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.nio.file.Path;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.Consumer;

/**
 * Dialog for viewing and editing user details, permissions, and status.
 * Supports both vault-based and license-based users.
 */
public class UserDetailsDialog extends Dialog<UserDetailsDialog.UserAction> {

    private static final Logger log = LoggerFactory.getLogger(UserDetailsDialog.class);

    private static final String COLOR_SUCCESS = AppTheme.SUCCESS;
    private static final String COLOR_WARNING = AppTheme.WARNING;
    private static final String COLOR_DANGER = AppTheme.DANGER;
    private static final String COLOR_MUTED = AppTheme.TEXT_SECONDARY;

    public enum ActionType {
        NONE, UPDATED, DELETED, PASSWORD_RESET, LICENSE_REGENERATED, TYPE_CHANGED
    }

    private final Window owner;
    private final User user;
    private final Path dataDirectory;
    private final UserService userService;
    private final boolean isCurrentUser;

    // Editable fields
    private TextField displayNameField;
    private TextField emailField;
    private ComboBox<User.Role> roleCombo;
    private CheckBox activeCheckBox;
    private final Map<User.Permission, CheckBox> permissionChecks = new HashMap<>();

    // Cloud account access
    private CheckBox unrestrictedAccessCheck;
    private final Map<String, CheckBox> accountChecks = new HashMap<>();

    // DNS domain access — one checkbox per configured zone
    private final Map<String, CheckBox> dnsDomainChecks = new HashMap<>();

    // Domain list supplied by the caller — null/empty ⇒ section hidden.
    private final List<String> configuredDnsDomains;

    private ActionType lastAction = ActionType.NONE;

    public UserDetailsDialog(Window owner, User user, Path dataDirectory,
                             UserService userService, boolean isCurrentUser,
                             List<String> configuredDnsDomains) {
        this.owner = owner;
        this.user = user;
        this.dataDirectory = dataDirectory;
        this.userService = userService;
        this.isCurrentUser = isCurrentUser;
        this.configuredDnsDomains = configuredDnsDomains;

        initOwner(owner);
        setTitle("User Details - " + user.getUsername());
        getDialogPane().setPrefWidth(700);
        getDialogPane().setPrefHeight(650);
        getDialogPane().getStyleClass().add("bg-surface");
        setResizable(true);

        setHeaderText(null);
        setGraphic(null);

        VBox content = new VBox(0);
        content.getStyleClass().add("bg-surface");

        content.getChildren().add(createHeader());
        content.getChildren().add(createContent());
        content.getChildren().add(createActionBar());

        getDialogPane().setContent(content);
        getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
        getDialogPane().lookupButton(ButtonType.CLOSE).setVisible(false);

        setResultConverter(buttonType -> new UserAction(lastAction, user));

        DialogStyler.applyStandardStyling(this);
    }

    private HBox createHeader() {
        HBox header = new HBox(16);
        header.setAlignment(Pos.CENTER_LEFT);
        header.setPadding(new Insets(20, 24, 20, 24));
        header.getStyleClass().add("dialog-header");

        // User avatar
        StackPane avatar = new StackPane();
        avatar.setPrefSize(50, 50);
        avatar.setStyle("-fx-background-color: " + AppTheme.PRIMARY + "; -fx-background-radius: 25;");

        Label initials = new Label(getInitials(user.getDisplayName() != null ?
                user.getDisplayName() : user.getUsername()));
        initials.setStyle("-fx-text-fill: white; -fx-font-size: 18px; -fx-font-weight: 600;");
        avatar.getChildren().add(initials);

        VBox headerText = new VBox(4);

        HBox titleRow = new HBox(10);
        titleRow.setAlignment(Pos.CENTER_LEFT);

        Label title = new Label(user.getDisplayName() != null ? user.getDisplayName() : user.getUsername());
        title.getStyleClass().add("label-title");

        // Status badge
        Label statusBadge = new Label(user.isActive() ? "ACTIVE" : "INACTIVE");
        statusBadge.setStyle("-fx-background-color: " + (user.isActive() ? COLOR_SUCCESS : COLOR_DANGER) +
                "; -fx-text-fill: white; -fx-padding: 2 8; -fx-background-radius: 4; -fx-font-size: 10px;");

        // Role badge
        Label roleBadge = new Label(user.getRole().getDisplayName());
        roleBadge.setStyle("-fx-background-color: " + getRoleColor(user.getRole()) +
                "; -fx-text-fill: white; -fx-padding: 2 8; -fx-background-radius: 4; -fx-font-size: 10px;");

        titleRow.getChildren().addAll(title, statusBadge, roleBadge);

        Label subtitle = new Label("@" + user.getUsername() + " • Created: " +
                (user.getCreatedAt() != null ?
                        DateTimeFormatter.ofPattern("MMM dd, yyyy").format(
                                user.getCreatedAt().atZone(java.time.ZoneId.systemDefault())) : "Unknown"));
        subtitle.getStyleClass().add("label-caption");

        headerText.getChildren().addAll(titleRow, subtitle);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        // Current user indicator
        if (isCurrentUser) {
            Label currentBadge = new Label("YOU");
            currentBadge.setStyle("-fx-background-color: " + COLOR_WARNING +
                    "; -fx-text-fill: " + AppTheme.BG_DARK + "; -fx-padding: 4 12; -fx-background-radius: 4; -fx-font-weight: bold;");
            header.getChildren().addAll(avatar, headerText, spacer, currentBadge);
        } else {
            header.getChildren().addAll(avatar, headerText, spacer);
        }

        return header;
    }

    private ScrollPane createContent() {
        VBox form = new VBox(20);
        form.setPadding(new Insets(24));

        // Basic Info Section
        form.getChildren().add(createBasicInfoSection());

        // Permissions Section
        form.getChildren().add(createPermissionsSection());

        // Cloud Account Access Section
        form.getChildren().add(createAccountAccessSection());

        // DNS Domain Access Section (only shown if there are configured zones)
        if (configuredDnsDomains != null && !configuredDnsDomains.isEmpty()) {
            form.getChildren().add(createDnsDomainAccessSection());
        }

        // Activity Section
        form.getChildren().add(createActivitySection());

        // Quick Actions Section
        form.getChildren().add(createQuickActionsSection());

        ScrollPane scrollPane = new ScrollPane(form);
        scrollPane.setFitToWidth(true);
        scrollPane.getStyleClass().add("scroll-transparent");
        VBox.setVgrow(scrollPane, Priority.ALWAYS);

        return scrollPane;
    }

    private VBox createBasicInfoSection() {
        VBox section = createSection("Basic Information", FontAwesomeSolid.USER);

        GridPane grid = new GridPane();
        grid.setHgap(16);
        grid.setVgap(12);
        grid.setPadding(new Insets(16));
        grid.getStyleClass().add("card");

        int row = 0;

        // Username (read-only)
        grid.add(createFieldLabel("Username"), 0, row);
        Label usernameLabel = new Label(user.getUsername());
        usernameLabel.getStyleClass().add("label-field");
        grid.add(usernameLabel, 1, row++);

        // Display Name
        grid.add(createFieldLabel("Display Name"), 0, row);
        displayNameField = new TextField(user.getDisplayName());
        displayNameField.setPrefWidth(250);
        grid.add(displayNameField, 1, row++);

        // Email
        grid.add(createFieldLabel("Email"), 0, row);
        emailField = new TextField(user.getEmail() != null ? user.getEmail() : "");
        emailField.setPrefWidth(250);
        grid.add(emailField, 1, row++);

        // Role
        grid.add(createFieldLabel("Role"), 0, row);
        roleCombo = new ComboBox<>(FXCollections.observableArrayList(User.Role.values()));
        roleCombo.setValue(user.getRole());
        roleCombo.setPrefWidth(200);
        roleCombo.setDisable(isCurrentUser); // Can't change own role

        roleCombo.valueProperty().addListener((obs, old, newRole) -> {
            updatePermissionsForRole(newRole);
        });
        grid.add(roleCombo, 1, row++);

        // Active Status
        grid.add(createFieldLabel("Status"), 0, row);
        activeCheckBox = new CheckBox("User is active");
        activeCheckBox.setSelected(user.isActive());
        activeCheckBox.setDisable(isCurrentUser); // Can't deactivate self
        grid.add(activeCheckBox, 1, row++);

        section.getChildren().add(grid);
        return section;
    }

    private VBox createPermissionsSection() {
        VBox section = createSection("Permissions", FontAwesomeSolid.SHIELD_ALT);

        VBox permBox = new VBox(12);
        permBox.setPadding(new Insets(16));
        permBox.getStyleClass().add("card");

        boolean canEdit = canEditTarget();

        Label hint = new Label(canEdit
                ? "Ticks below show the user's effective permissions. Untick a role-default "
                  + "to revoke it; tick a role-denied box to grant it. Overrides save on Save Changes."
                : "Permissions are determined by the user's role. Editing another user's overrides "
                  + "requires admin rights.");
        hint.getStyleClass().add("label-helper");
        hint.setWrapText(true);
        permBox.getChildren().add(hint);

        // Create permission grid
        GridPane permGrid = new GridPane();
        permGrid.setHgap(20);
        permGrid.setVgap(8);
        permGrid.setPadding(new Insets(12, 0, 0, 0));

        int col = 0;
        int row = 0;
        int maxCols = 3;

        for (User.Permission perm : User.Permission.values()) {
            // Convert enum name to display name (e.g., VIEW_DASHBOARD -> View Dashboard)
            String displayName = formatPermissionName(perm.name());
            CheckBox cb = new CheckBox(displayName);
            cb.setSelected(user.hasPermission(perm));
            cb.setDisable(!canEdit);
            cb.getStyleClass().add("label-helper");

            Tooltip tooltip = new Tooltip("Permission: " + perm.name());
            cb.setTooltip(tooltip);

            permissionChecks.put(perm, cb);
            permGrid.add(cb, col, row);

            col++;
            if (col >= maxCols) {
                col = 0;
                row++;
            }
        }

        permBox.getChildren().add(permGrid);
        section.getChildren().add(permBox);
        return section;
    }

    /**
     * Admin editing another (non-self) user? That's the only situation where
     * role + permission overrides are editable. A user viewing themselves can
     * only change their display name / email / password.
     */
    private boolean canEditTarget() {
        if (isCurrentUser) return false;
        UserSession s = UserSession.getInstance();
        if (!s.isAuthenticated()) return false;
        // Only the session's license role is exposed on UserSession; v2
        // always wraps the vault admin in a license so checking license
        // ADMIN / SUPER_ADMIN covers both vault- and license-based admins.
        return s.getCurrentLicense() != null
                && (s.getCurrentLicense().getRole() == Role.ADMIN
                    || s.getCurrentLicense().getRole() == Role.SUPER_ADMIN);
    }

    private VBox createActivitySection() {
        VBox section = createSection("Activity", FontAwesomeSolid.CLOCK);

        GridPane grid = new GridPane();
        grid.setHgap(16);
        grid.setVgap(8);
        grid.setPadding(new Insets(16));
        grid.getStyleClass().add("card");

        int row = 0;
        DateTimeFormatter formatter = DateTimeFormatter.ofPattern("MMM dd, yyyy HH:mm:ss");

        grid.add(createFieldLabel("Created"), 0, row);
        grid.add(new Label(user.getCreatedAt() != null ?
                formatter.format(user.getCreatedAt().atZone(java.time.ZoneId.systemDefault())) : "Unknown"), 1, row++);

        grid.add(createFieldLabel("Last Login"), 0, row);
        grid.add(new Label(user.getLastLoginAt() != null ?
                formatter.format(user.getLastLoginAt().atZone(java.time.ZoneId.systemDefault())) : "Never"), 1, row++);

        grid.add(createFieldLabel("User ID"), 0, row);
        Label idLabel = new Label(user.getId());
        idLabel.getStyleClass().addAll("label-caption", "mono");
        grid.add(idLabel, 1, row++);

        section.getChildren().add(grid);
        return section;
    }

    private VBox createQuickActionsSection() {
        VBox section = createSection("Quick Actions", FontAwesomeSolid.BOLT);

        FlowPane actionsPane = new FlowPane(12, 12);
        actionsPane.setPadding(new Insets(16));
        actionsPane.getStyleClass().add("card");

        // Reset Password
        Button resetPwdBtn = createActionButton("Reset Password", FontAwesomeSolid.KEY, "#17a2b8");
        resetPwdBtn.setOnAction(e -> handleResetPassword());
        if (isCurrentUser) {
            resetPwdBtn.setText("Change Password");
        }

        // Generate License
        Button genLicenseBtn = createActionButton("Generate License", FontAwesomeSolid.ID_CARD, "#6f42c1");
        genLicenseBtn.setOnAction(e -> handleGenerateLicense());

        // Export User Data
        Button exportBtn = createActionButton("Export Data", FontAwesomeSolid.DOWNLOAD, "#20c997");
        exportBtn.setOnAction(e -> handleExportUserData());

        // Force Logout — write revocation file picked up by the target's
        // heartbeat tick (≤30s). Disabled for self (use Logout menu instead)
        // and when the viewer is not admin.
        Button forceLogoutBtn = createActionButton("Force Logout", FontAwesomeSolid.SIGN_OUT_ALT, COLOR_WARNING);
        forceLogoutBtn.setOnAction(e -> handleForceLogout());
        forceLogoutBtn.setDisable(isCurrentUser || !canEditTarget());

        // Delete User (not for current user)
        Button deleteBtn = createActionButton("Delete User", FontAwesomeSolid.TRASH_ALT, COLOR_DANGER);
        deleteBtn.setOnAction(e -> handleDeleteUser());
        deleteBtn.setDisable(isCurrentUser);

        actionsPane.getChildren().addAll(resetPwdBtn, genLicenseBtn, exportBtn, forceLogoutBtn, deleteBtn);

        section.getChildren().add(actionsPane);
        return section;
    }

    private Button createActionButton(String text, FontAwesomeSolid icon, String color) {
        Button btn = new Button(text);
        btn.setStyle("-fx-background-color: " + color + "; -fx-text-fill: white;");

        FontIcon btnIcon = new FontIcon(icon);
        btnIcon.setIconSize(14);
        btnIcon.setIconColor(Color.WHITE);
        btn.setGraphic(btnIcon);

        return btn;
    }

    private HBox createActionBar() {
        HBox actionBar = new HBox(16);
        actionBar.setAlignment(Pos.CENTER_RIGHT);
        actionBar.setPadding(new Insets(16, 24, 20, 24));
        actionBar.getStyleClass().add("dialog-footer");

        Button cancelBtn = new Button("Cancel");
        cancelBtn.setOnAction(e -> {
            lastAction = ActionType.NONE;
            close();
        });

        Button saveBtn = new Button("Save Changes");
        saveBtn.getStyleClass().addAll("button", "button-primary");
        saveBtn.setOnAction(e -> handleSaveChanges());

        actionBar.getChildren().addAll(cancelBtn, saveBtn);
        return actionBar;
    }

    private void handleSaveChanges() {
        try {
            // Snapshot before-state so we can diff for the audit record.
            // Captured BEFORE any setter fires on `user`.
            Snapshot before = Snapshot.of(user);

            user.setDisplayName(displayNameField.getText().trim());
            user.setEmail(emailField.getText().trim());

            if (!isCurrentUser) {
                user.setRole(roleCombo.getValue());
                user.setActive(activeCheckBox.isSelected());
                user.setAllowedAccountIds(getSelectedAccountIds());
                // Only touch DNS domains if the section was rendered
                // (configured zones exist); otherwise leave the previous
                // value untouched.
                if (configuredDnsDomains != null && !configuredDnsDomains.isEmpty()) {
                    user.setAllowedDnsDomains(getSelectedDnsDomains());
                }
                // Permission overrides: for each box that diverges from the
                // role baseline, record it. Baseline is computed against a
                // temp user with the newly-selected role so role changes
                // reset the baseline, not pile overrides on top.
                applyPermissionOverrides(user, roleCombo.getValue());
            }

            // Save to vault
            userService.updateUser(user);

            // Emit audit diff before showing the toast so that even if the
            // caller closes/refreshes the dialog we already have the entry.
            emitAuditDiff(before, Snapshot.of(user));

            lastAction = ActionType.UPDATED;
            ToastNotification.success("User updated successfully");
            close();

        } catch (Exception e) {
            log.error("Failed to update user", e);
            showError("Failed to update user: " + e.getMessage());
        }
    }

    /**
     * Walk the checkbox grid and compute which permissions diverge from the
     * role baseline: unticked + role-would-grant = revoked; ticked + role-
     * would-deny = additional. Sets are null-if-empty to keep the vault JSON
     * compact.
     */
    private void applyPermissionOverrides(User target, User.Role role) {
        User baseline = new User(target.getUsername(), target.getDisplayName(), role);
        baseline.setActive(true); // evaluate role perms ignoring active flag
        Set<User.Permission> added = EnumSet.noneOf(User.Permission.class);
        Set<User.Permission> revoked = EnumSet.noneOf(User.Permission.class);
        for (Map.Entry<User.Permission, CheckBox> e : permissionChecks.entrySet()) {
            User.Permission p = e.getKey();
            boolean ticked = e.getValue().isSelected();
            boolean baselineHas = baseline.hasPermission(p);
            if (ticked && !baselineHas) added.add(p);
            else if (!ticked && baselineHas) revoked.add(p);
        }
        target.setAdditionalPermissions(added.isEmpty() ? null : added);
        target.setRevokedPermissions(revoked.isEmpty() ? null : revoked);
    }

    private void emitAuditDiff(Snapshot before, Snapshot after) {
        List<String> changes = new ArrayList<>();
        if (!Objects.equals(before.displayName, after.displayName))
            changes.add("displayName: '" + before.displayName + "' → '" + after.displayName + "'");
        if (!Objects.equals(before.email, after.email))
            changes.add("email: '" + before.email + "' → '" + after.email + "'");
        if (before.role != after.role)
            changes.add("role: " + before.role + " → " + after.role);
        if (before.active != after.active)
            changes.add("active: " + before.active + " → " + after.active);
        if (!Objects.equals(before.allowedAccountIds, after.allowedAccountIds))
            changes.add("allowedAccountIds: " + fmt(before.allowedAccountIds)
                    + " → " + fmt(after.allowedAccountIds));
        if (!Objects.equals(before.allowedDnsDomains, after.allowedDnsDomains))
            changes.add("allowedDnsDomains: " + fmt(before.allowedDnsDomains)
                    + " → " + fmt(after.allowedDnsDomains));
        if (!Objects.equals(before.additional, after.additional))
            changes.add("additionalPermissions: " + fmt(before.additional)
                    + " → " + fmt(after.additional));
        if (!Objects.equals(before.revoked, after.revoked))
            changes.add("revokedPermissions: " + fmt(before.revoked)
                    + " → " + fmt(after.revoked));

        if (changes.isEmpty()) return; // nothing actually changed

        String details = "Edited user '" + user.getUsername() + "' — " + String.join("; ", changes);
        UserSession.getInstance().audit(UserSession.AuditAction.USER_EDIT, details);
    }

    private static String fmt(Set<?> s) {
        return (s == null || s.isEmpty()) ? "∅" : s.toString();
    }

    /**
     * Snapshot of the editable surface for diffing. Held as immutable copies
     * so setter mutations on `user` between snapshot and compare don't leak.
     */
    private static final class Snapshot {
        final String displayName;
        final String email;
        final User.Role role;
        final boolean active;
        final Set<String> allowedAccountIds;
        final Set<String> allowedDnsDomains;
        final Set<User.Permission> additional;
        final Set<User.Permission> revoked;

        private Snapshot(String displayName, String email, User.Role role, boolean active,
                         Set<String> allowedAccountIds, Set<String> allowedDnsDomains,
                         Set<User.Permission> additional, Set<User.Permission> revoked) {
            this.displayName = displayName;
            this.email = email;
            this.role = role;
            this.active = active;
            this.allowedAccountIds = allowedAccountIds;
            this.allowedDnsDomains = allowedDnsDomains;
            this.additional = additional;
            this.revoked = revoked;
        }

        static Snapshot of(User u) {
            return new Snapshot(
                    u.getDisplayName(),
                    u.getEmail(),
                    u.getRole(),
                    u.isActive(),
                    u.getAllowedAccountIds() == null ? null : new HashSet<>(u.getAllowedAccountIds()),
                    u.getAllowedDnsDomains() == null ? null : new HashSet<>(u.getAllowedDnsDomains()),
                    u.getAdditionalPermissions() == null ? null : EnumSet.copyOf(u.getAdditionalPermissions()),
                    u.getRevokedPermissions() == null ? null : EnumSet.copyOf(u.getRevokedPermissions()));
        }
    }

    private void handleResetPassword() {
        Dialog<String[]> dialog = new Dialog<>();
        dialog.setTitle(isCurrentUser ? "Change Password" : "Reset Password");
        dialog.setHeaderText(isCurrentUser ? "Enter your current and new password" :
                "Set a new password for " + user.getUsername());
        dialog.initOwner(owner);

        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(10);
        grid.setPadding(new Insets(20));

        int row = 0;

        PasswordField currentPwd = null;
        if (isCurrentUser) {
            grid.add(new Label("Current Password:"), 0, row);
            currentPwd = new PasswordField();
            currentPwd.setPrefWidth(250);
            grid.add(currentPwd, 1, row++);
        }

        grid.add(new Label("New Password:"), 0, row);
        PasswordField newPwd = new PasswordField();
        newPwd.setPrefWidth(250);
        grid.add(newPwd, 1, row++);

        grid.add(new Label("Confirm Password:"), 0, row);
        PasswordField confirmPwd = new PasswordField();
        confirmPwd.setPrefWidth(250);
        grid.add(confirmPwd, 1, row++);

        dialog.getDialogPane().setContent(grid);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);

        PasswordField finalCurrentPwd = currentPwd;
        dialog.setResultConverter(btn -> {
            if (btn == ButtonType.OK) {
                return new String[] {
                        isCurrentUser ? finalCurrentPwd.getText() : "",
                        newPwd.getText(),
                        confirmPwd.getText()
                };
            }
            return null;
        });

        dialog.showAndWait().ifPresent(passwords -> {
            String newPassword = passwords[1];
            String confirmPassword = passwords[2];

            if (newPassword.length() < 8) {
                showError("Password must be at least 8 characters");
                return;
            }

            if (!newPassword.equals(confirmPassword)) {
                showError("Passwords do not match");
                return;
            }

            try {
                userService.changeUserPassword(user.getId(), newPassword.toCharArray());
                lastAction = ActionType.PASSWORD_RESET;
                ToastNotification.success("Password " + (isCurrentUser ? "changed" : "reset") + " successfully");
            } catch (Exception e) {
                log.error("Failed to reset password", e);
                showError("Failed to reset password: " + e.getMessage());
            }
        });
    }

    private void handleGenerateLicense() {
        // Get master password
        Dialog<String> pwdDialog = new Dialog<>();
        pwdDialog.setTitle("Master Password Required");
        pwdDialog.setHeaderText("Enter master password to sign the license");
        pwdDialog.initOwner(owner);

        PasswordField pwdField = new PasswordField();
        pwdField.setPromptText("Master password");
        pwdField.setPrefWidth(300);

        VBox content = new VBox(10);
        content.setPadding(new Insets(20));
        content.getChildren().addAll(new Label("This password is used to decrypt the signing key."), pwdField);

        pwdDialog.getDialogPane().setContent(content);
        pwdDialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        pwdDialog.setResultConverter(btn -> btn == ButtonType.OK ? pwdField.getText() : null);
        pwdDialog.setOnShown(e -> pwdField.requestFocus());

        String masterPassword = pwdDialog.showAndWait().orElse(null);
        if (masterPassword == null || masterPassword.isEmpty()) return;

        try {
            LicenseManager licenseManager = LicenseManager.getInstance(dataDirectory);
            if (!licenseManager.canSign()) {
                licenseManager.initialize(masterPassword);
            }

            if (!licenseManager.canSign()) {
                showError("Cannot sign licenses. Check master password.");
                return;
            }

            // Map vault role to license role
            Role licenseRole = switch (user.getRole()) {
                case ADMIN -> Role.ADMIN;
                case OPERATOR -> Role.OPERATOR;
                case VIEWER -> Role.VIEWER;
            };

            UserLicense license = licenseManager.createLicense(
                    user.getUsername(),
                    user.getEmail() != null ? user.getEmail() : user.getUsername() + "@local",
                    licenseRole,
                    UserSession.getInstance().isAuthenticated() ?
                            UserSession.getInstance().getUsername() : "System",
                    365 // 1 year
            );
            license.setDisplayName(user.getDisplayName());

            // Save to file
            FileChooser fileChooser = new FileChooser();
            fileChooser.setTitle("Save License File");
            fileChooser.setInitialFileName(user.getUsername() + LicenseManager.LICENSE_EXTENSION);
            fileChooser.getExtensionFilters().add(
                    new FileChooser.ExtensionFilter("MTA License Files", "*" + LicenseManager.LICENSE_EXTENSION));

            File file = fileChooser.showSaveDialog(owner);
            if (file != null) {
                licenseManager.saveLicense(license, file.toPath());
                lastAction = ActionType.LICENSE_REGENERATED;
                ToastNotification.success("License saved to: " + file.getName());
            }

        } catch (Exception e) {
            log.error("Failed to generate license", e);
            showError("Failed to generate license: " + e.getMessage());
        }
    }

    private void handleExportUserData() {
        StringBuilder export = new StringBuilder();
        export.append("User Export\n");
        export.append("===========\n\n");
        export.append("Username: ").append(user.getUsername()).append("\n");
        export.append("Display Name: ").append(user.getDisplayName()).append("\n");
        export.append("Email: ").append(user.getEmail()).append("\n");
        export.append("Role: ").append(user.getRole().getDisplayName()).append("\n");
        export.append("Status: ").append(user.isActive() ? "Active" : "Inactive").append("\n");
        export.append("Created: ").append(user.getCreatedAt()).append("\n");
        export.append("Last Login: ").append(user.getLastLoginAt()).append("\n");
        export.append("\nPermissions:\n");

        for (User.Permission perm : User.Permission.values()) {
            export.append("  - ").append(formatPermissionName(perm.name()))
                  .append(": ").append(user.hasPermission(perm) ? "Yes" : "No").append("\n");
        }

        // Copy to clipboard
        javafx.scene.input.Clipboard clipboard = javafx.scene.input.Clipboard.getSystemClipboard();
        javafx.scene.input.ClipboardContent content = new javafx.scene.input.ClipboardContent();
        content.putString(export.toString());
        clipboard.setContent(content);

        ToastNotification.success("User data copied to clipboard");
    }

    private void handleForceLogout() {
        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION,
                "Force '" + user.getUsername() + "' to log out?\n\n"
                + "They will be signed out within 30 seconds on their next heartbeat tick. "
                + "Any unsaved work in their app will be lost.",
                ButtonType.CANCEL,
                new ButtonType("Force logout", ButtonBar.ButtonData.YES));
        confirm.setTitle("Force logout");
        confirm.setHeaderText(null);
        confirm.initOwner(owner);
        confirm.showAndWait().ifPresent(bt -> {
            if (bt.getButtonData() != ButtonBar.ButtonData.YES) return;
            try {
                // Revocation file lives under <dataDir>/sessions/; SessionRegistry
                // resolves that path itself.
                SessionRegistry registry = new SessionRegistry(dataDirectory);
                registry.revoke(user.getUsername(), null);

                String admin = UserSession.getInstance().getUsername();
                UserSession.getInstance().audit(
                        UserSession.AuditAction.USER_SUSPEND,
                        "Force-logged-out '" + user.getUsername() + "' by " + admin);

                try {
                    com.agency.mtacontrol.service.notifications.UserNotificationService.get().notify(
                            com.agency.mtacontrol.model.UserNotification.Type.SESSION_REVOKED,
                            com.agency.mtacontrol.model.UserNotification.Severity.WARNING,
                            user.getUsername(), admin,
                            "Your session was revoked by " + admin,
                            "You were forcibly logged out from all active sessions.");
                } catch (Exception notifyEx) {
                    log.debug("Notification send failed (non-fatal): {}", notifyEx.getMessage());
                }

                ToastNotification.success("Revocation issued — '" + user.getUsername()
                        + "' will log out within 30s");
            } catch (Exception ex) {
                log.error("Force-logout failed", ex);
                showError("Force-logout failed: " + ex.getMessage());
            }
        });
    }

    private void handleDeleteUser() {
        Alert confirm = new Alert(Alert.AlertType.WARNING);
        confirm.setTitle("Delete User");
        confirm.setHeaderText("Are you sure you want to delete " + user.getUsername() + "?");
        confirm.setContentText("This action cannot be undone. The user will lose access immediately.");
        confirm.initOwner(owner);

        confirm.getButtonTypes().setAll(ButtonType.YES, ButtonType.NO);

        confirm.showAndWait().ifPresent(response -> {
            if (response == ButtonType.YES) {
                try {
                    userService.deleteUser(user.getId());
                    lastAction = ActionType.DELETED;
                    ToastNotification.success("User deleted successfully");
                    close();
                } catch (Exception e) {
                    log.error("Failed to delete user", e);
                    showError("Failed to delete user: " + e.getMessage());
                }
            }
        });
    }

    private void updatePermissionsForRole(User.Role role) {
        for (Map.Entry<User.Permission, CheckBox> entry : permissionChecks.entrySet()) {
            User.Permission perm = entry.getKey();
            CheckBox cb = entry.getValue();

            // Check what permissions this role would have
            User tempUser = new User(user.getUsername(), user.getDisplayName(), role);
            cb.setSelected(tempUser.hasPermission(perm));
        }
    }

    private VBox createAccountAccessSection() {
        VBox section = createSection("Cloud Account Access", FontAwesomeSolid.CLOUD);

        VBox accessBox = new VBox(8);
        accessBox.setPadding(new Insets(16));
        accessBox.getStyleClass().add("card");

        boolean isAdmin = user.getRole() == User.Role.ADMIN;
        boolean canEdit = !isCurrentUser && UserSession.getInstance().isAuthenticated()
                && UserSession.getInstance().getCurrentLicense() != null
                && (UserSession.getInstance().getCurrentLicense().getRole() == Role.ADMIN
                    || UserSession.getInstance().getCurrentLicense().getRole() == Role.SUPER_ADMIN);

        // Unrestricted toggle — only meaningful for admin users.
        // For non-admin roles, null/empty allowed-ids now means NO access
        // (safe default). So "Unrestricted" for a non-admin would just
        // save null and lock them out. Hide it entirely for non-admins;
        // they must explicitly tick at least one account.
        unrestrictedAccessCheck = new CheckBox("All Accounts (Unrestricted)");
        unrestrictedAccessCheck.setSelected(user.hasUnrestrictedAccountAccess());
        unrestrictedAccessCheck.getStyleClass().add("label-field");
        unrestrictedAccessCheck.setDisable(true); // Admin-only and locked
        unrestrictedAccessCheck.setVisible(isAdmin);
        unrestrictedAccessCheck.setManaged(isAdmin);
        accessBox.getChildren().add(unrestrictedAccessCheck);

        if (isAdmin) {
            Label adminNote = new Label("Administrators always have access to all accounts");
            adminNote.getStyleClass().add("label-helper");
            accessBox.getChildren().add(adminNote);
        } else {
            Label nonAdminNote = new Label(
                    "Tick each cloud account this user may access. No ticks = no access.");
            nonAdminNote.getStyleClass().add("label-helper");
            nonAdminNote.setStyle("-fx-text-fill: " + AppTheme.WARNING_DARK + ";");
            accessBox.getChildren().add(nonAdminNote);
        }

        // Load configured accounts
        Set<String> allowedIds = user.getAllowedAccountIds();
        CloudAccountRegistry registry = CloudAccountRegistry.getInstance();
        if (registry != null && !registry.getAccounts().isEmpty()) {
            Separator sep = new Separator();
            sep.setPadding(new Insets(4, 0, 4, 0));
            accessBox.getChildren().add(sep);

            for (CloudAccount account : registry.getAccounts()) {
                String providerTag = account.getProvider() != null ? "[" + account.getProvider() + "] " : "";
                String regionInfo = "";
                if (account.getRegion() != null) {
                    regionInfo = " (" + account.getRegion().id() + ")";
                } else if (account.getAzureRegion() != null && !account.getAzureRegion().isEmpty()) {
                    regionInfo = " (" + account.getAzureRegion() + ")";
                }
                CheckBox cb = new CheckBox(providerTag + account.getDisplayName() + regionInfo);
                cb.getStyleClass().add("label-helper");
                cb.setSelected(allowedIds != null && allowedIds.contains(account.getId()));
                // Admin users always have all accounts — boxes disabled + shown checked
                cb.setDisable(!canEdit || isAdmin);
                if (isAdmin) cb.setSelected(true);
                accountChecks.put(account.getId(), cb);
                accessBox.getChildren().add(cb);
            }
        } else {
            Label noAccounts = new Label("No cloud accounts configured");
            noAccounts.getStyleClass().add("label-helper");
            accessBox.getChildren().add(noAccounts);
        }

        // React to role changes — admin gets all accounts auto-ticked
        // and locked; non-admin role gets free pick (default none, admin
        // must tick at least one to grant access).
        roleCombo.valueProperty().addListener((obs, old, val) -> {
            boolean nowAdmin = val == User.Role.ADMIN;
            unrestrictedAccessCheck.setSelected(nowAdmin);
            unrestrictedAccessCheck.setVisible(nowAdmin);
            unrestrictedAccessCheck.setManaged(nowAdmin);
            accountChecks.values().forEach(cb -> {
                if (nowAdmin) {
                    cb.setSelected(true);
                    cb.setDisable(true);
                } else {
                    cb.setDisable(!canEdit);
                }
            });
        });

        section.getChildren().add(accessBox);
        return section;
    }

    private VBox createDnsDomainAccessSection() {
        VBox section = createSection("DNS Domain Access", FontAwesomeSolid.GLOBE);

        VBox box = new VBox(8);
        box.setPadding(new Insets(16));
        box.getStyleClass().add("card");

        boolean isAdmin = user.getRole() == User.Role.ADMIN;
        boolean canEdit = canEditTarget();

        if (isAdmin) {
            Label adminNote = new Label(
                    "Administrators always have access to all DNS domains.");
            adminNote.getStyleClass().add("label-helper");
            box.getChildren().add(adminNote);
        } else {
            Label hint = new Label(
                    "Tick each DNS zone this user may manage (rDNS, SPF, DKIM, DMARC, "
                  + "A/CNAME/TXT records). No ticks = no DNS access.");
            hint.getStyleClass().add("label-helper");
            hint.setWrapText(true);
            hint.setStyle("-fx-text-fill: " + AppTheme.WARNING_DARK + ";");
            box.getChildren().add(hint);
        }

        Separator sep = new Separator();
        sep.setPadding(new Insets(4, 0, 4, 0));
        box.getChildren().add(sep);

        Set<String> allowed = user.getAllowedDnsDomains();
        for (String domain : configuredDnsDomains) {
            CheckBox cb = new CheckBox(domain);
            cb.getStyleClass().add("label-helper");
            boolean selected = isAdmin
                    || (allowed != null && allowed.stream()
                            .anyMatch(d -> d != null && d.equalsIgnoreCase(domain)));
            cb.setSelected(selected);
            // Admin rows are auto-ticked and locked (matches cloud-account UX)
            cb.setDisable(isAdmin || !canEdit);
            dnsDomainChecks.put(domain, cb);
            box.getChildren().add(cb);
        }

        // React to role changes — admin gets all domains auto-ticked and
        // locked; non-admin role gets free pick (default none).
        roleCombo.valueProperty().addListener((obs, old, val) -> {
            boolean nowAdmin = val == User.Role.ADMIN;
            dnsDomainChecks.values().forEach(cb -> {
                if (nowAdmin) {
                    cb.setSelected(true);
                    cb.setDisable(true);
                } else {
                    cb.setDisable(!canEdit);
                }
            });
        });

        section.getChildren().add(box);
        return section;
    }

    private Set<String> getSelectedDnsDomains() {
        Set<String> selected = new HashSet<>();
        for (Map.Entry<String, CheckBox> e : dnsDomainChecks.entrySet()) {
            if (e.getValue().isSelected()) selected.add(e.getKey());
        }
        return selected.isEmpty() ? null : selected;
    }

    private Set<String> getSelectedAccountIds() {
        if (unrestrictedAccessCheck.isSelected()) {
            return null;
        }
        Set<String> selected = new HashSet<>();
        for (Map.Entry<String, CheckBox> entry : accountChecks.entrySet()) {
            if (entry.getValue().isSelected()) {
                selected.add(entry.getKey());
            }
        }
        return selected.isEmpty() ? null : selected;
    }

    private VBox createSection(String title, FontAwesomeSolid icon) {
        VBox section = new VBox(12);

        HBox header = new HBox(10);
        header.setAlignment(Pos.CENTER_LEFT);

        FontIcon sectionIcon = new FontIcon(icon);
        sectionIcon.setIconSize(18);
        sectionIcon.setIconColor(Color.web(AppTheme.PRIMARY));

        Label titleLabel = new Label(title);
        titleLabel.getStyleClass().add("label-subtitle");

        header.getChildren().addAll(sectionIcon, titleLabel);
        section.getChildren().add(header);

        return section;
    }

    private Label createFieldLabel(String text) {
        Label label = new Label(text + ":");
        label.getStyleClass().add("label-form-field");
        label.setMinWidth(120);
        return label;
    }

    private String getInitials(String name) {
        if (name == null || name.isEmpty()) return "?";
        String[] parts = name.split("\\s+");
        if (parts.length >= 2) {
            return ("" + parts[0].charAt(0) + parts[1].charAt(0)).toUpperCase();
        }
        return name.substring(0, Math.min(2, name.length())).toUpperCase();
    }

    private String getRoleColor(User.Role role) {
        return switch (role) {
            case ADMIN -> AppTheme.DANGER;
            case OPERATOR -> AppTheme.PRIMARY;
            case VIEWER -> AppTheme.NEUTRAL_DARK;
        };
    }

    /**
     * Format permission enum name to display name.
     * E.g., VIEW_DASHBOARD -> View Dashboard
     */
    private String formatPermissionName(String enumName) {
        String[] words = enumName.toLowerCase().split("_");
        StringBuilder sb = new StringBuilder();
        for (String word : words) {
            if (!word.isEmpty()) {
                sb.append(Character.toUpperCase(word.charAt(0)))
                  .append(word.substring(1))
                  .append(" ");
            }
        }
        return sb.toString().trim();
    }

    private void showError(String message) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.setTitle("Error");
        alert.setHeaderText(null);
        alert.setContentText(message);
        alert.initOwner(owner);
        alert.showAndWait();
    }

    /**
     * Result object containing the action taken.
     */
    public static class UserAction {
        private final ActionType actionType;
        private final User user;

        public UserAction(ActionType actionType, User user) {
            this.actionType = actionType;
            this.user = user;
        }

        public ActionType getActionType() {
            return actionType;
        }

        public User getUser() {
            return user;
        }
    }

    /**
     * Show the user details dialog. Acquires a pessimistic lock on
     * {@code user:<username>} for the duration of the edit — if another
     * admin has the same user's dialog open somewhere else, the current
     * admin either sees a conflict prompt (Force / Cancel) or, when
     * sync is off, edits without a lock.
     *
     * <p>Editing yourself never takes a lock — you're always allowed to
     * manage your own profile even if sync is down.
     */
    public static UserAction show(Window owner, User user, Path dataDirectory,
                                   UserService userService, boolean isCurrentUser,
                                   List<String> configuredDnsDomains) {
        com.agency.mtacontrol.service.sync.ResourceLockService.Lease lease = null;
        if (!isCurrentUser
                && com.agency.mtacontrol.service.sync.PersonalFileSyncHook.isEnabled()) {
            String resourceId = "user:" + (user != null ? user.getUsername() : "unknown");
            String displayName = "user '" + (user != null ? user.getUsername() : "?") + "'";
            lease = com.agency.mtacontrol.ui.components.diagnostics.LockedEditGuard
                    .acquireOrPrompt(owner, resourceId, 300, displayName);
            if (lease == null) {
                // Admin backed out of the conflict; no-op return.
                return new UserAction(ActionType.NONE, user);
            }
        }
        try {
            UserDetailsDialog dialog = new UserDetailsDialog(owner, user, dataDirectory,
                    userService, isCurrentUser, configuredDnsDomains);
            return dialog.showAndWait().orElse(new UserAction(ActionType.NONE, user));
        } finally {
            if (lease != null) lease.release();
        }
    }
}
