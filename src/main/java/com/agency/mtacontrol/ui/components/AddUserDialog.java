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
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;

/**
 * Dialog for adding new users with both vault-based and license-based options.
 * Provides a unified interface for creating users and their licenses.
 */
public class AddUserDialog extends Dialog<AddUserDialog.UserCreationResult> {

    private static final Logger log = LoggerFactory.getLogger(AddUserDialog.class);

    private static final String COLOR_SUCCESS = AppTheme.SUCCESS;
    private static final String COLOR_MUTED = AppTheme.NEUTRAL;

    private final Window owner;
    private final Path dataDirectory;
    private final BiConsumer<User, char[]> onVaultUserCreated;

    // Form fields
    private TextField usernameField;
    private TextField emailField;
    private TextField displayNameField;
    private PasswordField passwordField;
    private PasswordField confirmPasswordField;
    private ComboBox<String> userTypeCombo;
    private ComboBox<Role> licenseRoleCombo;
    private ComboBox<User.Role> vaultRoleCombo;
    private DatePicker expirationPicker;
    private CheckBox noExpirationCheck;
    private CheckBox generateLicenseCheck;
    private CheckBox bindToMachineCheck;
    private TextField machineIdField;
    private VBox permissionsBox;

    // Permission checkboxes
    private final Map<Permission, CheckBox> permissionChecks = new HashMap<>();

    // Cloud account access checkboxes
    private CheckBox unrestrictedAccessCheck;
    private final Map<String, CheckBox> accountChecks = new HashMap<>();
    private VBox accountAccessPanel;

    // DNS domain access checkboxes (only rendered if the caller supplied
    // any configured DNS zones)
    private final Map<String, CheckBox> dnsDomainChecks = new HashMap<>();
    private final java.util.List<String> configuredDnsDomains;

    // Panels that switch based on user type
    private VBox vaultOptionsPanel;
    private VBox licenseOptionsPanel;

    public AddUserDialog(Window owner, Path dataDirectory, BiConsumer<User, char[]> onVaultUserCreated,
                         java.util.List<String> configuredDnsDomains) {
        this.owner = owner;
        this.dataDirectory = dataDirectory;
        this.onVaultUserCreated = onVaultUserCreated;
        this.configuredDnsDomains = configuredDnsDomains;

        initOwner(owner);
        setTitle("Add New User");
        getDialogPane().setPrefWidth(750);
        getDialogPane().setPrefHeight(750);
        getDialogPane().setMinHeight(700);
        getDialogPane().getStyleClass().add("bg-secondary");
        setResizable(true);

        setHeaderText(null);
        setGraphic(null);

        VBox content = new VBox(0);
        content.getStyleClass().add("bg-secondary");

        content.getChildren().add(createHeader());
        content.getChildren().add(createFormContent());
        content.getChildren().add(createActionBar());

        getDialogPane().setContent(content);
        getDialogPane().getButtonTypes().add(ButtonType.CANCEL);

        // Hide default buttons
        getDialogPane().lookupButton(ButtonType.CANCEL).setVisible(false);

        // Set result converter to handle Cancel properly
        setResultConverter(buttonType -> {
            // Return null for Cancel button - actual results are set via setResult()
            return null;
        });

        DialogStyler.applyStandardStyling(this);
    }

    private HBox createHeader() {
        HBox header = new HBox(16);
        header.setAlignment(Pos.CENTER_LEFT);
        header.setPadding(new Insets(20, 24, 20, 24));
        header.getStyleClass().add("dialog-header");

        FontIcon icon = new FontIcon(FontAwesomeSolid.USER_PLUS);
        icon.setIconSize(28);
        icon.setIconColor(Color.web(AppTheme.PRIMARY));

        VBox headerText = new VBox(4);
        Label title = new Label("Add New User");
        title.getStyleClass().add("label-title");
        Label subtitle = new Label("Create a new user account with permissions");
        subtitle.getStyleClass().add("label-caption");
        headerText.getChildren().addAll(title, subtitle);

        header.getChildren().addAll(icon, headerText);
        return header;
    }

    private ScrollPane createFormContent() {
        VBox form = new VBox(20);
        form.setPadding(new Insets(24));

        // User Type Selection
        form.getChildren().add(createUserTypeSection());

        // Basic Info
        form.getChildren().add(createBasicInfoSection());

        // Vault-specific options (visible by default since Vault User is default selection)
        vaultOptionsPanel = createVaultOptionsSection();
        vaultOptionsPanel.setVisible(true);
        vaultOptionsPanel.setManaged(true);
        form.getChildren().add(vaultOptionsPanel);

        // License-specific options (hidden by default)
        licenseOptionsPanel = createLicenseOptionsSection();
        licenseOptionsPanel.setVisible(false);
        licenseOptionsPanel.setManaged(false);
        form.getChildren().add(licenseOptionsPanel);

        // Permissions
        form.getChildren().add(createPermissionsSection());

        // Cloud Account Access
        form.getChildren().add(createAccountAccessSection());

        // DNS Domain Access (only rendered if zones are configured)
        if (configuredDnsDomains != null && !configuredDnsDomains.isEmpty()) {
            form.getChildren().add(createDnsDomainAccessSection());
        }

        ScrollPane scrollPane = new ScrollPane(form);
        scrollPane.setFitToWidth(true);
        scrollPane.setFitToHeight(false);
        scrollPane.setPrefViewportHeight(500);
        scrollPane.getStyleClass().add("scroll-transparent");
        VBox.setVgrow(scrollPane, Priority.ALWAYS);

        return scrollPane;
    }

    private VBox createUserTypeSection() {
        VBox section = createSection("User Type", FontAwesomeSolid.USER_TAG);

        HBox typeBox = new HBox(16);
        typeBox.setAlignment(Pos.CENTER_LEFT);
        typeBox.setPadding(new Insets(12));
        typeBox.getStyleClass().add("card-flat");

        Label typeLabel = new Label("Create as:");
        typeLabel.getStyleClass().add("label-field");

        userTypeCombo = new ComboBox<>(FXCollections.observableArrayList(
                "Vault User (Local)",
                "License User (Portable)"
        ));
        userTypeCombo.setValue("Vault User (Local)");
        userTypeCombo.setPrefWidth(200);

        Label typeDesc = new Label();
        typeDesc.getStyleClass().add("label-helper");
        typeDesc.setWrapText(true);
        typeDesc.setMaxWidth(300);

        userTypeCombo.valueProperty().addListener((obs, old, val) -> {
            boolean isVault = val.startsWith("Vault");
            vaultOptionsPanel.setVisible(isVault);
            vaultOptionsPanel.setManaged(isVault);
            licenseOptionsPanel.setVisible(!isVault);
            licenseOptionsPanel.setManaged(!isVault);

            if (isVault) {
                typeDesc.setText("User credentials stored in encrypted local vault. Best for single-machine use.");
            } else {
                typeDesc.setText("Creates a portable license file (.mtakey) that can be used on any machine.");
            }
        });
        typeDesc.setText("User credentials stored in encrypted local vault. Best for single-machine use.");

        typeBox.getChildren().addAll(typeLabel, userTypeCombo, typeDesc);
        section.getChildren().add(typeBox);

        return section;
    }

    private VBox createBasicInfoSection() {
        VBox section = createSection("User Information", FontAwesomeSolid.ID_CARD);

        GridPane grid = new GridPane();
        grid.setHgap(16);
        grid.setVgap(12);
        grid.setPadding(new Insets(16));
        grid.getStyleClass().add("card-flat");

        int row = 0;

        // Username
        Label usernameLabel = new Label("Username *");
        usernameLabel.getStyleClass().add("label-field");
        usernameField = new TextField();
        usernameField.setPromptText("e.g., john.doe");
        usernameField.setPrefWidth(250);
        grid.add(usernameLabel, 0, row);
        grid.add(usernameField, 1, row++);

        // Email
        Label emailLabel = new Label("Email *");
        emailLabel.getStyleClass().add("label-field");
        emailField = new TextField();
        emailField.setPromptText("e.g., john@example.com");
        grid.add(emailLabel, 0, row);
        grid.add(emailField, 1, row++);

        // Display Name
        Label displayLabel = new Label("Display Name");
        displayNameField = new TextField();
        displayNameField.setPromptText("e.g., John Doe");
        grid.add(displayLabel, 0, row);
        grid.add(displayNameField, 1, row++);

        section.getChildren().add(grid);
        return section;
    }

    private VBox createVaultOptionsSection() {
        VBox section = createSection("Vault User Options", FontAwesomeSolid.LOCK);

        GridPane grid = new GridPane();
        grid.setHgap(16);
        grid.setVgap(12);
        grid.setPadding(new Insets(16));
        grid.getStyleClass().add("card-flat");

        int row = 0;

        // Password
        Label pwdLabel = new Label("Password *");
        pwdLabel.getStyleClass().add("label-field");
        passwordField = new PasswordField();
        passwordField.setPromptText("Min 8 characters");
        passwordField.setPrefWidth(250);
        grid.add(pwdLabel, 0, row);
        grid.add(passwordField, 1, row++);

        // Password strength indicator
        ProgressBar strengthBar = new ProgressBar(0);
        strengthBar.setPrefWidth(200);
        strengthBar.setPrefHeight(4);
        strengthBar.setMaxHeight(4);
        Label strengthLabel = new Label("");
        strengthLabel.getStyleClass().add("label-helper");

        passwordField.textProperty().addListener((obs, old, newVal) -> {
            double strength = calculatePasswordStrength(newVal);
            strengthBar.setProgress(strength);
            if (strength < 0.3) {
                strengthLabel.setText("Weak");
                strengthLabel.setStyle("-fx-font-size: 10px; -fx-text-fill: " + AppTheme.DANGER + ";");
            } else if (strength < 0.7) {
                strengthLabel.setText("Fair");
                strengthLabel.setStyle("-fx-font-size: 10px; -fx-text-fill: " + AppTheme.WARNING + ";");
            } else {
                strengthLabel.setText("Strong");
                strengthLabel.setStyle("-fx-font-size: 10px; -fx-text-fill: " + AppTheme.SUCCESS + ";");
            }
        });

        HBox strengthBox = new HBox(8, strengthBar, strengthLabel);
        strengthBox.setAlignment(Pos.CENTER_LEFT);
        grid.add(new Label(""), 0, row);
        grid.add(strengthBox, 1, row++);

        // Confirm Password
        Label confirmLabel = new Label("Confirm Password *");
        confirmLabel.getStyleClass().add("label-field");
        confirmPasswordField = new PasswordField();
        confirmPasswordField.setPromptText("Confirm password");
        grid.add(confirmLabel, 0, row);
        grid.add(confirmPasswordField, 1, row++);

        // Role
        Label roleLabel = new Label("Role *");
        roleLabel.getStyleClass().add("label-field");
        vaultRoleCombo = new ComboBox<>(FXCollections.observableArrayList(User.Role.values()));
        vaultRoleCombo.setValue(User.Role.OPERATOR);
        vaultRoleCombo.setPrefWidth(200);
        grid.add(roleLabel, 0, row);
        grid.add(vaultRoleCombo, 1, row++);

        // Option to also generate license
        generateLicenseCheck = new CheckBox("Also generate a license file for this user");
        generateLicenseCheck.setStyle("-fx-padding: 8 0 0 0;");
        grid.add(generateLicenseCheck, 0, row++, 2, 1);

        section.getChildren().add(grid);
        return section;
    }

    private VBox createLicenseOptionsSection() {
        VBox section = createSection("License Options", FontAwesomeSolid.KEY);

        GridPane grid = new GridPane();
        grid.setHgap(16);
        grid.setVgap(12);
        grid.setPadding(new Insets(16));
        grid.getStyleClass().add("card-flat");

        int row = 0;

        // Role
        Label roleLabel = new Label("Role *");
        roleLabel.getStyleClass().add("label-field");
        licenseRoleCombo = new ComboBox<>(FXCollections.observableArrayList(Role.values()));
        licenseRoleCombo.setValue(Role.OPERATOR);
        licenseRoleCombo.setPrefWidth(200);

        // Role description
        Label roleDesc = new Label();
        roleDesc.getStyleClass().add("label-helper");
        roleDesc.setWrapText(true);
        roleDesc.setMaxWidth(250);
        licenseRoleCombo.valueProperty().addListener((obs, old, val) -> {
            if (val != null) {
                roleDesc.setText(val.getDescription());
                updatePermissionCheckboxes(val);
            }
        });
        roleDesc.setText(Role.OPERATOR.getDescription());

        HBox roleBox = new HBox(12, licenseRoleCombo, roleDesc);
        roleBox.setAlignment(Pos.CENTER_LEFT);
        grid.add(roleLabel, 0, row);
        grid.add(roleBox, 1, row++);

        // Expiration
        Label expLabel = new Label("Expires On");
        expirationPicker = new DatePicker(LocalDate.now().plusYears(1));
        expirationPicker.setPrefWidth(150);

        noExpirationCheck = new CheckBox("Never expires");
        noExpirationCheck.setOnAction(e -> expirationPicker.setDisable(noExpirationCheck.isSelected()));

        HBox expBox = new HBox(12, expirationPicker, noExpirationCheck);
        expBox.setAlignment(Pos.CENTER_LEFT);
        grid.add(expLabel, 0, row);
        grid.add(expBox, 1, row++);

        // Machine Binding
        bindToMachineCheck = new CheckBox("Bind to specific machine");
        grid.add(bindToMachineCheck, 0, row++, 2, 1);

        machineIdField = new TextField();
        machineIdField.setPromptText("Machine ID (leave empty for current)");
        machineIdField.setDisable(true);
        machineIdField.setPrefWidth(300);

        Button useCurrentBtn = new Button("Use Current");
        useCurrentBtn.setDisable(true);
        useCurrentBtn.setOnAction(e -> machineIdField.setText(LicenseManager.getMachineId()));

        bindToMachineCheck.setOnAction(e -> {
            boolean bound = bindToMachineCheck.isSelected();
            machineIdField.setDisable(!bound);
            useCurrentBtn.setDisable(!bound);
        });

        HBox machineBox = new HBox(12, machineIdField, useCurrentBtn);
        machineBox.setAlignment(Pos.CENTER_LEFT);
        grid.add(new Label(""), 0, row);
        grid.add(machineBox, 1, row++);

        section.getChildren().add(grid);
        return section;
    }

    private VBox createPermissionsSection() {
        VBox section = createSection("Permissions", FontAwesomeSolid.CHECK_DOUBLE);

        Label desc = new Label("Select additional permissions or revoke default role permissions:");
        desc.getStyleClass().add("label-caption");
        section.getChildren().add(desc);

        permissionsBox = new VBox(8);
        permissionsBox.setPadding(new Insets(16));
        permissionsBox.getStyleClass().add("card-flat");

        // Group permissions by category
        Map<String, VBox> categoryBoxes = new HashMap<>();

        for (Permission perm : Permission.values()) {
            String category = perm.getCategory();

            VBox categoryBox = categoryBoxes.computeIfAbsent(category, k -> {
                VBox box = new VBox(6);
                Label catLabel = new Label(k);
                catLabel.getStyleClass().add("label-field");
                box.getChildren().add(catLabel);
                return box;
            });

            CheckBox cb = new CheckBox(perm.getDisplayName());
            cb.setTooltip(new Tooltip(perm.getDescription() + "\n(" + perm.getCode() + ")"));
            cb.getStyleClass().add("label-helper");
            permissionChecks.put(perm, cb);
            categoryBox.getChildren().add(cb);
        }

        // Add categories in order
        FlowPane categoriesFlow = new FlowPane(20, 16);
        String[] order = {"IP", "PTR", "DNS", "CREDENTIALS", "OPERATIONS", "SETTINGS", "USERS", "SYSTEM"};
        for (String cat : order) {
            if (categoryBoxes.containsKey(cat)) {
                categoriesFlow.getChildren().add(categoryBoxes.get(cat));
            }
        }

        permissionsBox.getChildren().add(categoriesFlow);
        section.getChildren().add(permissionsBox);

        // Initialize with default role permissions
        updatePermissionCheckboxes(Role.OPERATOR);

        return section;
    }

    private void updatePermissionCheckboxes(Role role) {
        for (Map.Entry<Permission, CheckBox> entry : permissionChecks.entrySet()) {
            Permission perm = entry.getKey();
            CheckBox cb = entry.getValue();

            boolean hasInRole = role.hasPermission(perm);
            cb.setSelected(hasInRole);

            // Style differently if it's a default role permission
            if (hasInRole) {
                cb.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.PRIMARY + ";");
            } else {
                cb.getStyleClass().add("font-xs");
            }
        }
    }

    private VBox createAccountAccessSection() {
        VBox section = createSection("Cloud Account Access", FontAwesomeSolid.CLOUD);

        Label desc = new Label("Choose which cloud accounts this user can access:");
        desc.getStyleClass().add("label-caption");
        section.getChildren().add(desc);

        accountAccessPanel = new VBox(8);
        accountAccessPanel.setPadding(new Insets(16));
        accountAccessPanel.getStyleClass().add("card-flat");

        // Unrestricted toggle — admin-only. Non-admins must tick specific
        // accounts; null/empty allowed-ids means NO access for non-admins.
        unrestrictedAccessCheck = new CheckBox("All Accounts (Unrestricted)");
        unrestrictedAccessCheck.setSelected(true);
        unrestrictedAccessCheck.getStyleClass().add("label-field");
        unrestrictedAccessCheck.setDisable(true);
        unrestrictedAccessCheck.setVisible(false);
        unrestrictedAccessCheck.setManaged(false);
        accountAccessPanel.getChildren().add(unrestrictedAccessCheck);

        // Admin notice (shown/hidden based on role)
        Label adminNotice = new Label("Administrators always have access to all accounts");
        adminNotice.getStyleClass().add("label-helper");
        adminNotice.setVisible(false);
        adminNotice.setManaged(false);

        Label nonAdminNotice = new Label(
                "Tick each cloud account this user may access. No ticks = no access.");
        nonAdminNotice.getStyleClass().add("label-helper");
        nonAdminNotice.setStyle("-fx-text-fill: " + AppTheme.WARNING_DARK + ";");
        nonAdminNotice.setVisible(true);
        nonAdminNotice.setManaged(true);
        accountAccessPanel.getChildren().add(nonAdminNotice);

        // Load configured accounts
        CloudAccountRegistry registry = CloudAccountRegistry.getInstance();
        if (registry != null && !registry.getAccounts().isEmpty()) {
            Separator sep = new Separator();
            sep.setPadding(new Insets(4, 0, 4, 0));
            accountAccessPanel.getChildren().add(sep);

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
                // Enabled by default for non-admin creation; role listener
                // flips to disabled+checked when admin role is selected.
                cb.setDisable(false);
                accountChecks.put(account.getId(), cb);
                accountAccessPanel.getChildren().add(cb);
            }
        } else {
            Label noAccounts = new Label("No cloud accounts configured yet");
            noAccounts.getStyleClass().add("label-helper");
            accountAccessPanel.getChildren().add(noAccounts);
        }

        accountAccessPanel.getChildren().add(adminNotice);

        // React to vault role changes — ADMIN always gets all accounts
        // (checkboxes auto-ticked + locked). Non-admin gets a free pick
        // with no default: admin must explicitly tick at least one account
        // or the user will have zero cloud access.
        vaultRoleCombo.valueProperty().addListener((obs, old, val) -> {
            boolean isAdmin = val == User.Role.ADMIN;
            unrestrictedAccessCheck.setSelected(isAdmin);
            unrestrictedAccessCheck.setVisible(isAdmin);
            unrestrictedAccessCheck.setManaged(isAdmin);
            accountChecks.values().forEach(cb -> {
                if (isAdmin) {
                    cb.setSelected(true);
                    cb.setDisable(true);
                } else {
                    cb.setDisable(false);
                }
            });
            adminNotice.setVisible(isAdmin);
            adminNotice.setManaged(isAdmin);
            nonAdminNotice.setVisible(!isAdmin);
            nonAdminNotice.setManaged(!isAdmin);
        });

        section.getChildren().add(accountAccessPanel);
        return section;
    }

    private Set<String> getSelectedAccountIds() {
        if (unrestrictedAccessCheck.isSelected()) {
            return null; // null = unrestricted
        }
        Set<String> selected = new java.util.HashSet<>();
        for (Map.Entry<String, CheckBox> entry : accountChecks.entrySet()) {
            if (entry.getValue().isSelected()) {
                selected.add(entry.getKey());
            }
        }
        return selected.isEmpty() ? null : selected;
    }

    private VBox createDnsDomainAccessSection() {
        VBox section = createSection("DNS Domain Access", FontAwesomeSolid.GLOBE);

        Label desc = new Label(
                "Choose which DNS zones this user can manage (rDNS / SPF / DKIM / DMARC / records):");
        desc.getStyleClass().add("label-caption");
        section.getChildren().add(desc);

        VBox panel = new VBox(8);
        panel.setPadding(new Insets(16));
        panel.getStyleClass().add("card-flat");

        Label nonAdminNotice = new Label(
                "Tick each DNS zone this user may manage. No ticks = no DNS access.");
        nonAdminNotice.getStyleClass().add("label-helper");
        nonAdminNotice.setStyle("-fx-text-fill: " + AppTheme.WARNING_DARK + ";");
        panel.getChildren().add(nonAdminNotice);

        Label adminNotice = new Label("Administrators always have access to all DNS domains.");
        adminNotice.getStyleClass().add("label-helper");
        adminNotice.setVisible(false);
        adminNotice.setManaged(false);

        Separator sep = new Separator();
        sep.setPadding(new Insets(4, 0, 4, 0));
        panel.getChildren().add(sep);

        for (String domain : configuredDnsDomains) {
            CheckBox cb = new CheckBox(domain);
            cb.getStyleClass().add("label-helper");
            cb.setDisable(false);
            dnsDomainChecks.put(domain, cb);
            panel.getChildren().add(cb);
        }

        panel.getChildren().add(adminNotice);

        vaultRoleCombo.valueProperty().addListener((obs, old, val) -> {
            boolean isAdmin = val == User.Role.ADMIN;
            dnsDomainChecks.values().forEach(cb -> {
                if (isAdmin) {
                    cb.setSelected(true);
                    cb.setDisable(true);
                } else {
                    cb.setDisable(false);
                }
            });
            adminNotice.setVisible(isAdmin);
            adminNotice.setManaged(isAdmin);
            nonAdminNotice.setVisible(!isAdmin);
            nonAdminNotice.setManaged(!isAdmin);
        });

        section.getChildren().add(panel);
        return section;
    }

    private Set<String> getSelectedDnsDomains() {
        Set<String> selected = new java.util.HashSet<>();
        for (Map.Entry<String, CheckBox> e : dnsDomainChecks.entrySet()) {
            if (e.getValue().isSelected()) selected.add(e.getKey());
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

    private HBox createActionBar() {
        HBox actionBar = new HBox(16);
        actionBar.setAlignment(Pos.CENTER_RIGHT);
        actionBar.setPadding(new Insets(16, 24, 16, 24));
        actionBar.getStyleClass().add("dialog-footer");

        Button cancelBtn = new Button("Cancel");
        cancelBtn.setOnAction(e -> {
            setResult(null);
            close();
        });

        Button createBtn = new Button("Create User");
        createBtn.getStyleClass().addAll("button", "button-success");
        FontIcon createIcon = new FontIcon(FontAwesomeSolid.USER_PLUS);
        createIcon.setIconColor(Color.WHITE);
        createBtn.setGraphic(createIcon);
        createBtn.setOnAction(e -> createUser());

        actionBar.getChildren().addAll(cancelBtn, createBtn);
        return actionBar;
    }

    private void createUser() {
        // Validate common fields
        String username = usernameField.getText().trim();
        String email = emailField.getText().trim();

        if (username.isEmpty()) {
            showError("Username is required");
            return;
        }

        if (email.isEmpty() || !email.matches("^[A-Za-z0-9+_.-]+@(.+)$")) {
            showError("Valid email is required");
            return;
        }

        boolean isVaultUser = userTypeCombo.getValue().startsWith("Vault");

        if (isVaultUser) {
            createVaultUser(username, email);
        } else {
            createLicenseUser(username, email);
        }
    }

    private void createVaultUser(String username, String email) {
        String password = passwordField.getText();
        String confirmPassword = confirmPasswordField.getText();

        if (password.length() < 8) {
            showError("Password must be at least 8 characters");
            return;
        }

        if (!password.equals(confirmPassword)) {
            showError("Passwords do not match");
            return;
        }

        try {
            // Create vault user
            User user = new User();
            user.setId(java.util.UUID.randomUUID().toString());
            user.setUsername(username);
            user.setEmail(email);
            user.setDisplayName(displayNameField.getText().trim());
            user.setRole(vaultRoleCombo.getValue());
            user.setActive(true);
            user.setCreatedAt(java.time.Instant.now());
            user.setAllowedAccountIds(getSelectedAccountIds());
            if (configuredDnsDomains != null && !configuredDnsDomains.isEmpty()) {
                user.setAllowedDnsDomains(getSelectedDnsDomains());
            }

            // Notify callback to save user with password
            if (onVaultUserCreated != null) {
                onVaultUserCreated.accept(user, password.toCharArray());
            }

            // Also generate license if requested
            if (generateLicenseCheck.isSelected()) {
                generateLicenseForUser(username, email);
            }

            ToastNotification.success("User '" + username + "' created successfully");

            setResult(new UserCreationResult(user, null, null));
            close();

        } catch (Exception e) {
            log.error("Failed to create vault user", e);
            showError("Failed to create user: " + e.getMessage());
        }
    }

    private void createLicenseUser(String username, String email) {
        try {
            // Get master password for signing using a proper password dialog
            Dialog<String> pwdDialog = new Dialog<>();
            pwdDialog.setTitle("Master Password Required");
            pwdDialog.setHeaderText("Enter master password to sign the license");
            pwdDialog.initOwner(owner);

            PasswordField pwdField = new PasswordField();
            pwdField.setPromptText("Master password");
            pwdField.setPrefWidth(300);

            VBox content = new VBox(10);
            content.setPadding(new Insets(20));
            content.getChildren().addAll(
                new Label("This password is used to decrypt the signing key."),
                pwdField
            );
            pwdDialog.getDialogPane().setContent(content);
            pwdDialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);

            pwdDialog.setResultConverter(btn -> {
                if (btn == ButtonType.OK) {
                    return pwdField.getText();
                }
                return null;
            });

            // Focus on password field when dialog opens
            pwdDialog.setOnShown(e -> pwdField.requestFocus());

            String masterPassword = pwdDialog.showAndWait().orElse(null);
            if (masterPassword == null || masterPassword.isEmpty()) {
                return;
            }

            // Initialize license manager
            LicenseManager licenseManager = LicenseManager.getInstance(dataDirectory);

            try {
                if (!licenseManager.canSign()) {
                    licenseManager.initialize(masterPassword);
                }
            } catch (Exception initEx) {
                log.error("Failed to initialize license manager", initEx);
                showError("Invalid master password or corrupted key file.");
                return;
            }

            if (!licenseManager.canSign()) {
                showError("Cannot sign licenses. The master password may be incorrect.");
                return;
            }

            // Calculate validity
            int validDays = 0;
            if (!noExpirationCheck.isSelected() && expirationPicker.getValue() != null) {
                validDays = (int) java.time.temporal.ChronoUnit.DAYS.between(
                        LocalDate.now(), expirationPicker.getValue());
                if (validDays <= 0) {
                    showError("Expiration date must be in the future");
                    return;
                }
            }

            // Create license
            UserLicense license = licenseManager.createLicense(
                    username,
                    email,
                    licenseRoleCombo.getValue(),
                    UserSession.getInstance().isAuthenticated() ?
                            UserSession.getInstance().getUsername() : "System",
                    noExpirationCheck.isSelected() ? 0 : validDays
            );

            license.setDisplayName(displayNameField.getText().trim());

            // Machine binding
            if (bindToMachineCheck.isSelected()) {
                String machineId = machineIdField.getText().trim();
                if (machineId.isEmpty()) {
                    machineId = LicenseManager.getMachineId();
                }
                license.setMachineId(machineId);
            }

            // Additional/revoked permissions
            Set<Permission> additional = EnumSet.noneOf(Permission.class);
            Set<Permission> revoked = EnumSet.noneOf(Permission.class);
            Role selectedRole = licenseRoleCombo.getValue();

            for (Map.Entry<Permission, CheckBox> entry : permissionChecks.entrySet()) {
                Permission perm = entry.getKey();
                boolean checked = entry.getValue().isSelected();
                boolean inRole = selectedRole.hasPermission(perm);

                if (checked && !inRole) {
                    additional.add(perm);
                } else if (!checked && inRole) {
                    revoked.add(perm);
                }
            }

            license.setAdditionalPermissions(additional);
            license.setRevokedPermissions(revoked);
            license.setAllowedAccountIds(getSelectedAccountIds());
            if (configuredDnsDomains != null && !configuredDnsDomains.isEmpty()) {
                license.setAllowedDnsDomains(getSelectedDnsDomains());
            }

            // Re-sign with updated data
            licenseManager.signLicense(license);

            // Save to file
            FileChooser fileChooser = new FileChooser();
            fileChooser.setTitle("Save License File");
            fileChooser.setInitialFileName(username + LicenseManager.LICENSE_EXTENSION);
            fileChooser.getExtensionFilters().add(
                    new FileChooser.ExtensionFilter("MTA License Files", "*" + LicenseManager.LICENSE_EXTENSION));

            File file = fileChooser.showSaveDialog(owner);
            if (file != null) {
                licenseManager.saveLicense(license, file.toPath());

                ToastNotification.success("License created and saved to: " + file.getName());

                // Audit
                if (UserSession.getInstance().isAuthenticated()) {
                    UserSession.getInstance().audit(UserSession.AuditAction.LICENSE_CREATE,
                            "Created license for " + username + " with role " + licenseRoleCombo.getValue());
                }

                setResult(new UserCreationResult(null, license, file.toPath()));
                close();
            }

        } catch (Exception e) {
            log.error("Failed to create license user", e);
            showError("Failed to create license: " + e.getMessage());
        }
    }

    private void generateLicenseForUser(String username, String email) {
        try {
            // Get master password using a proper password dialog
            Dialog<String> pwdDialog = new Dialog<>();
            pwdDialog.setTitle("Master Password Required");
            pwdDialog.setHeaderText("Enter master password to generate license");
            pwdDialog.initOwner(owner);

            PasswordField pwdField = new PasswordField();
            pwdField.setPromptText("Master password");
            pwdField.setPrefWidth(300);

            VBox content = new VBox(10);
            content.setPadding(new Insets(20));
            content.getChildren().addAll(
                new Label("This password is used to decrypt the signing key."),
                pwdField
            );
            pwdDialog.getDialogPane().setContent(content);
            pwdDialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);

            pwdDialog.setResultConverter(btn -> {
                if (btn == ButtonType.OK) {
                    return pwdField.getText();
                }
                return null;
            });

            pwdDialog.setOnShown(e -> pwdField.requestFocus());

            String masterPassword = pwdDialog.showAndWait().orElse(null);
            if (masterPassword == null || masterPassword.isEmpty()) return;

            LicenseManager licenseManager = LicenseManager.getInstance(dataDirectory);
            try {
                if (!licenseManager.canSign()) {
                    licenseManager.initialize(masterPassword);
                }
            } catch (Exception initEx) {
                log.warn("Failed to initialize license manager for vault user license", initEx);
                ToastNotification.warning("User created but license generation failed: invalid master password");
                return;
            }

            // Map vault role to license role
            Role licenseRole = switch (vaultRoleCombo.getValue()) {
                case ADMIN -> Role.ADMIN;
                case OPERATOR -> Role.OPERATOR;
                case VIEWER -> Role.VIEWER;
            };

            UserLicense license = licenseManager.createLicense(
                    username, email, licenseRole,
                    UserSession.getInstance().isAuthenticated() ?
                            UserSession.getInstance().getUsername() : "System",
                    365 // 1 year default
            );

            // Save to data directory
            Path licensePath = dataDirectory.resolve(username + LicenseManager.LICENSE_EXTENSION);
            licenseManager.saveLicense(license, licensePath);

            ToastNotification.info("License also generated: " + licensePath.getFileName());

        } catch (Exception e) {
            log.warn("Failed to generate license for vault user", e);
            ToastNotification.warning("User created but license generation failed");
        }
    }

    private double calculatePasswordStrength(String password) {
        if (password == null || password.isEmpty()) return 0;
        double score = 0;
        if (password.length() >= 8) score += 0.2;
        if (password.length() >= 12) score += 0.1;
        if (password.matches(".*[A-Z].*")) score += 0.2;
        if (password.matches(".*[a-z].*")) score += 0.1;
        if (password.matches(".*\\d.*")) score += 0.2;
        if (password.matches(".*[!@#$%^&*()_+\\-=\\[\\]{};':\"\\\\|,.<>/?].*")) score += 0.2;
        return Math.min(1.0, score);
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
     * Result of user creation.
     */
    public static class UserCreationResult {
        private final User vaultUser;
        private final UserLicense license;
        private final Path licensePath;

        public UserCreationResult(User vaultUser, UserLicense license, Path licensePath) {
            this.vaultUser = vaultUser;
            this.license = license;
            this.licensePath = licensePath;
        }

        public User getVaultUser() {
            return vaultUser;
        }

        public UserLicense getLicense() {
            return license;
        }

        public Path getLicensePath() {
            return licensePath;
        }

        public boolean isVaultUser() {
            return vaultUser != null;
        }

        public boolean isLicenseUser() {
            return license != null;
        }
    }

    /**
     * Show the add user dialog.
     * @param owner The parent window
     * @param dataDirectory The data directory for storing licenses
     * @param onVaultUserCreated Callback that receives the User and password for vault-based users
     */
    public static UserCreationResult show(Window owner, Path dataDirectory,
                                          BiConsumer<User, char[]> onVaultUserCreated,
                                          java.util.List<String> configuredDnsDomains) {
        // Serialize concurrent "create user" across admins. Two admins
        // typing the same username at once could both succeed locally
        // and fight over vault writes on S3 — the lock turns that into
        // a clean conflict prompt.
        com.agency.mtacontrol.service.sync.ResourceLockService.Lease lease = null;
        if (com.agency.mtacontrol.service.sync.PersonalFileSyncHook.isEnabled()) {
            lease = com.agency.mtacontrol.ui.components.diagnostics.LockedEditGuard
                    .acquireOrPrompt(owner, "add-user", 300, "User creation");
            if (lease == null) return null;
        }
        try {
            AddUserDialog dialog = new AddUserDialog(owner, dataDirectory, onVaultUserCreated, configuredDnsDomains);
            return dialog.showAndWait().orElse(null);
        } finally {
            if (lease != null) lease.release();
        }
    }
}
