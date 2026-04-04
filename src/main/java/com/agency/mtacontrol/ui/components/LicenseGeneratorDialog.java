package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.security.*;
import javafx.beans.property.SimpleBooleanProperty;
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

import com.agency.mtacontrol.ui.components.DialogStyler;
import com.agency.mtacontrol.ui.theme.AppTheme;

import java.io.File;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * Dialog for creating and managing user licenses.
 * Only accessible to users with USERS_MANAGE permission.
 */
public class LicenseGeneratorDialog extends Dialog<UserLicense> {

    private static final Logger log = LoggerFactory.getLogger(LicenseGeneratorDialog.class);

    // Colors
    private static final String COLOR_PRIMARY = AppTheme.PRIMARY;
    private static final String COLOR_SUCCESS = AppTheme.SUCCESS;
    private static final String COLOR_MUTED = "#6c757d";

    private final LicenseManager licenseManager;

    // Form fields
    private TextField usernameField;
    private TextField emailField;
    private TextField displayNameField;
    private TextField organizationField;
    private ComboBox<Role> roleComboBox;
    private DatePicker expirationPicker;
    private CheckBox noExpirationCheck;
    private CheckBox bindToMachineCheck;
    private TextField machineIdField;

    // Permission overrides
    private final Map<Permission, CheckBox> additionalPermissionChecks = new HashMap<>();
    private final Map<Permission, CheckBox> revokedPermissionChecks = new HashMap<>();

    // Generated license
    private UserLicense generatedLicense;

    public LicenseGeneratorDialog(Window owner, LicenseManager licenseManager) {
        this.licenseManager = licenseManager;

        setTitle("Generate User License");
        initOwner(owner);
        getDialogPane().setPrefWidth(800);
        getDialogPane().setPrefHeight(700);
        getDialogPane().setStyle("-fx-background-color: #f5f7fa;");

        // Remove default header
        setHeaderText(null);
        setGraphic(null);

        // Create content
        VBox content = new VBox(0);
        content.setStyle("-fx-background-color: #f5f7fa;");

        // Header
        content.getChildren().add(createHeader());

        // Form sections in tabs
        TabPane tabPane = new TabPane();
        tabPane.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        tabPane.getTabs().addAll(
                createUserInfoTab(),
                createPermissionsTab(),
                createRestrictionsTab()
        );
        VBox.setVgrow(tabPane, Priority.ALWAYS);
        content.getChildren().add(tabPane);

        // Action buttons
        content.getChildren().add(createActionBar());

        getDialogPane().setContent(content);

        // Dialog buttons
        getDialogPane().getButtonTypes().addAll(ButtonType.CANCEL);

        // Setup listeners
        setupListeners();

        DialogStyler.applyStandardStyling(this);
    }

    private HBox createHeader() {
        HBox header = new HBox(16);
        header.setAlignment(Pos.CENTER_LEFT);
        header.setPadding(new Insets(20, 24, 20, 24));
        header.setStyle("-fx-background-color: " + AppTheme.bgSecondary() + "; -fx-border-color: " + AppTheme.border() + "; -fx-border-width: 0 0 1 0;");

        FontIcon icon = new FontIcon(FontAwesomeSolid.ID_CARD);
        icon.setIconSize(32);
        icon.setIconColor(Color.web(AppTheme.PRIMARY));

        VBox headerText = new VBox(4);
        Label title = new Label("Generate User License");
        title.setStyle("-fx-font-size: 20px; -fx-font-weight: 600; -fx-text-fill: " + AppTheme.textPrimary() + ";");
        Label subtitle = new Label("Create a signed license file for a new user");
        subtitle.setStyle("-fx-font-size: 12px; -fx-text-fill: " + AppTheme.textSecondary() + ";");
        headerText.getChildren().addAll(title, subtitle);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        // Machine ID info
        VBox machineInfo = new VBox(2);
        machineInfo.setAlignment(Pos.CENTER_RIGHT);
        Label machineLabel = new Label("This Machine ID:");
        machineLabel.setStyle("-fx-font-size: 10px; -fx-text-fill: " + AppTheme.textSecondary() + ";");
        Label machineValue = new Label(LicenseManager.getMachineId());
        machineValue.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.textPrimary() + "; -fx-font-family: monospace;");
        machineInfo.getChildren().addAll(machineLabel, machineValue);

        header.getChildren().addAll(icon, headerText, spacer, machineInfo);
        return header;
    }

    private Tab createUserInfoTab() {
        Tab tab = new Tab("User Information");

        VBox content = new VBox(20);
        content.setPadding(new Insets(24));

        // User identity section
        VBox identitySection = createSection("User Identity", FontAwesomeSolid.USER);

        GridPane grid = new GridPane();
        grid.setHgap(16);
        grid.setVgap(12);
        grid.setPadding(new Insets(16));
        grid.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-background-radius: 8;");

        int row = 0;

        // Username
        Label usernameLabel = new Label("Username *");
        usernameLabel.setStyle("-fx-font-weight: bold;");
        usernameField = new TextField();
        usernameField.setPromptText("e.g., john.doe");
        usernameField.setPrefWidth(300);
        grid.add(usernameLabel, 0, row);
        grid.add(usernameField, 1, row++);

        // Email
        Label emailLabel = new Label("Email *");
        emailLabel.setStyle("-fx-font-weight: bold;");
        emailField = new TextField();
        emailField.setPromptText("e.g., john.doe@example.com");
        grid.add(emailLabel, 0, row);
        grid.add(emailField, 1, row++);

        // Display Name
        Label displayNameLabel = new Label("Display Name");
        displayNameField = new TextField();
        displayNameField.setPromptText("e.g., John Doe");
        grid.add(displayNameLabel, 0, row);
        grid.add(displayNameField, 1, row++);

        // Organization
        Label orgLabel = new Label("Organization");
        organizationField = new TextField();
        organizationField.setPromptText("e.g., Acme Corp");
        grid.add(orgLabel, 0, row);
        grid.add(organizationField, 1, row++);

        identitySection.getChildren().add(grid);
        content.getChildren().add(identitySection);

        // Role section
        VBox roleSection = createSection("Role & Access Level", FontAwesomeSolid.USER_SHIELD);

        HBox roleBox = new HBox(16);
        roleBox.setAlignment(Pos.CENTER_LEFT);
        roleBox.setPadding(new Insets(16));
        roleBox.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-background-radius: 8;");

        Label roleLabel = new Label("Role:");
        roleLabel.setStyle("-fx-font-weight: bold;");

        roleComboBox = new ComboBox<>(FXCollections.observableArrayList(Role.values()));
        roleComboBox.setValue(Role.OPERATOR);
        roleComboBox.setPrefWidth(200);
        roleComboBox.setCellFactory(lv -> new ListCell<>() {
            @Override
            protected void updateItem(Role item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setGraphic(null);
                } else {
                    VBox box = new VBox(2);
                    Label name = new Label(item.getDisplayName());
                    name.setStyle("-fx-font-weight: bold;");
                    Label desc = new Label(item.getDescription());
                    desc.setStyle("-fx-font-size: 10px; -fx-text-fill: " + COLOR_MUTED + ";");
                    box.getChildren().addAll(name, desc);
                    setGraphic(box);
                }
            }
        });
        roleComboBox.setButtonCell(new ListCell<>() {
            @Override
            protected void updateItem(Role item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : item.getDisplayName());
            }
        });

        // Role description
        Label roleDescLabel = new Label();
        roleDescLabel.setStyle("-fx-text-fill: " + COLOR_MUTED + "; -fx-font-size: 12px;");
        roleDescLabel.setWrapText(true);
        roleDescLabel.setMaxWidth(300);
        roleComboBox.valueProperty().addListener((obs, old, val) -> {
            if (val != null) {
                roleDescLabel.setText(val.getDescription());
            }
        });
        roleDescLabel.setText(roleComboBox.getValue().getDescription());

        roleBox.getChildren().addAll(roleLabel, roleComboBox, roleDescLabel);
        roleSection.getChildren().add(roleBox);
        content.getChildren().add(roleSection);

        // Expiration section
        VBox expirationSection = createSection("License Validity", FontAwesomeSolid.CALENDAR_ALT);

        HBox expirationBox = new HBox(16);
        expirationBox.setAlignment(Pos.CENTER_LEFT);
        expirationBox.setPadding(new Insets(16));
        expirationBox.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-background-radius: 8;");

        Label expLabel = new Label("Expires On:");
        expLabel.setStyle("-fx-font-weight: bold;");

        expirationPicker = new DatePicker(LocalDate.now().plusYears(1));
        expirationPicker.setPrefWidth(150);

        noExpirationCheck = new CheckBox("No expiration (perpetual license)");
        noExpirationCheck.setOnAction(e -> expirationPicker.setDisable(noExpirationCheck.isSelected()));

        expirationBox.getChildren().addAll(expLabel, expirationPicker, noExpirationCheck);
        expirationSection.getChildren().add(expirationBox);
        content.getChildren().add(expirationSection);

        ScrollPane scrollPane = new ScrollPane(content);
        scrollPane.setFitToWidth(true);
        scrollPane.setStyle("-fx-background-color: transparent;");
        tab.setContent(scrollPane);

        return tab;
    }

    private Tab createPermissionsTab() {
        Tab tab = new Tab("Permission Overrides");

        VBox content = new VBox(20);
        content.setPadding(new Insets(24));

        // Additional permissions
        VBox addSection = createSection("Additional Permissions", FontAwesomeSolid.PLUS_CIRCLE);
        Label addDesc = new Label("Grant extra permissions beyond the role's defaults:");
        addDesc.setStyle("-fx-text-fill: " + COLOR_MUTED + "; -fx-font-size: 12px;");
        addSection.getChildren().add(addDesc);

        FlowPane addPermsFlow = new FlowPane(10, 10);
        addPermsFlow.setPadding(new Insets(16));
        addPermsFlow.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-background-radius: 8;");

        for (Permission perm : Permission.values()) {
            CheckBox cb = new CheckBox(perm.getDisplayName());
            cb.setTooltip(new Tooltip(perm.getDescription() + "\n(" + perm.getCode() + ")"));
            additionalPermissionChecks.put(perm, cb);
            addPermsFlow.getChildren().add(cb);
        }
        addSection.getChildren().add(addPermsFlow);
        content.getChildren().add(addSection);

        // Revoked permissions
        VBox revokeSection = createSection("Revoked Permissions", FontAwesomeSolid.MINUS_CIRCLE);
        Label revokeDesc = new Label("Remove specific permissions from the role's defaults:");
        revokeDesc.setStyle("-fx-text-fill: " + COLOR_MUTED + "; -fx-font-size: 12px;");
        revokeSection.getChildren().add(revokeDesc);

        FlowPane revokePermsFlow = new FlowPane(10, 10);
        revokePermsFlow.setPadding(new Insets(16));
        revokePermsFlow.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-background-radius: 8;");

        for (Permission perm : Permission.values()) {
            CheckBox cb = new CheckBox(perm.getDisplayName());
            cb.setTooltip(new Tooltip(perm.getDescription() + "\n(" + perm.getCode() + ")"));
            revokedPermissionChecks.put(perm, cb);
            revokePermsFlow.getChildren().add(cb);
        }
        revokeSection.getChildren().add(revokePermsFlow);
        content.getChildren().add(revokeSection);

        // Preview section
        VBox previewSection = createSection("Effective Permissions Preview", FontAwesomeSolid.EYE);
        TextArea previewArea = new TextArea();
        previewArea.setEditable(false);
        previewArea.setPrefHeight(150);
        previewArea.setStyle("-fx-font-family: monospace;");

        Button previewBtn = new Button("Preview Permissions");
        previewBtn.setOnAction(e -> {
            Set<Permission> effective = EnumSet.noneOf(Permission.class);
            Role selectedRole = roleComboBox.getValue();
            if (selectedRole != null) {
                effective.addAll(selectedRole.getPermissions());
            }
            for (Map.Entry<Permission, CheckBox> entry : additionalPermissionChecks.entrySet()) {
                if (entry.getValue().isSelected()) {
                    effective.add(entry.getKey());
                }
            }
            for (Map.Entry<Permission, CheckBox> entry : revokedPermissionChecks.entrySet()) {
                if (entry.getValue().isSelected()) {
                    effective.remove(entry.getKey());
                }
            }

            StringBuilder sb = new StringBuilder();
            sb.append("Role: ").append(selectedRole != null ? selectedRole.getDisplayName() : "None").append("\n\n");
            sb.append("Effective Permissions (").append(effective.size()).append("):\n");
            effective.stream()
                    .sorted((a, b) -> a.getCode().compareTo(b.getCode()))
                    .forEach(p -> sb.append("  ✓ ").append(p.getCode()).append(" - ").append(p.getDisplayName()).append("\n"));
            previewArea.setText(sb.toString());
        });

        previewSection.getChildren().addAll(previewBtn, previewArea);
        content.getChildren().add(previewSection);

        ScrollPane scrollPane = new ScrollPane(content);
        scrollPane.setFitToWidth(true);
        scrollPane.setStyle("-fx-background-color: transparent;");
        tab.setContent(scrollPane);

        return tab;
    }

    private Tab createRestrictionsTab() {
        Tab tab = new Tab("Restrictions");

        VBox content = new VBox(20);
        content.setPadding(new Insets(24));

        // Machine binding
        VBox machineSection = createSection("Machine Binding", FontAwesomeSolid.DESKTOP);

        VBox machineContent = new VBox(12);
        machineContent.setPadding(new Insets(16));
        machineContent.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-background-radius: 8;");

        bindToMachineCheck = new CheckBox("Bind license to specific machine");
        bindToMachineCheck.setStyle("-fx-font-weight: bold;");

        HBox machineIdBox = new HBox(12);
        machineIdBox.setAlignment(Pos.CENTER_LEFT);
        Label machineIdLabel = new Label("Machine ID:");
        machineIdField = new TextField();
        machineIdField.setPrefWidth(300);
        machineIdField.setPromptText("Leave empty to use current machine");
        machineIdField.setDisable(true);

        Button copyCurrentBtn = new Button("Use Current");
        copyCurrentBtn.setOnAction(e -> machineIdField.setText(LicenseManager.getMachineId()));
        copyCurrentBtn.setDisable(true);

        machineIdBox.getChildren().addAll(machineIdLabel, machineIdField, copyCurrentBtn);

        bindToMachineCheck.setOnAction(e -> {
            boolean bound = bindToMachineCheck.isSelected();
            machineIdField.setDisable(!bound);
            copyCurrentBtn.setDisable(!bound);
        });

        Label machineNote = new Label("Note: If bound, the license will only work on the specified machine.");
        machineNote.setStyle("-fx-text-fill: " + COLOR_MUTED + "; -fx-font-size: 11px;");

        machineContent.getChildren().addAll(bindToMachineCheck, machineIdBox, machineNote);
        machineSection.getChildren().add(machineContent);
        content.getChildren().add(machineSection);

        // Session restrictions
        VBox sessionSection = createSection("Session Restrictions", FontAwesomeSolid.CLOCK);

        GridPane sessionGrid = new GridPane();
        sessionGrid.setHgap(16);
        sessionGrid.setVgap(12);
        sessionGrid.setPadding(new Insets(16));
        sessionGrid.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-background-radius: 8;");

        Label offlineLabel = new Label("Offline Mode:");
        CheckBox offlineCheck = new CheckBox("Allow offline usage");
        offlineCheck.setSelected(true);

        Label graceLabel = new Label("Offline Grace Period:");
        Spinner<Integer> graceSpinner = new Spinner<>(1, 30, 7);
        graceSpinner.setEditable(true);
        graceSpinner.setPrefWidth(100);
        Label graceDays = new Label("days");

        sessionGrid.add(offlineLabel, 0, 0);
        sessionGrid.add(offlineCheck, 1, 0);
        sessionGrid.add(graceLabel, 0, 1);
        sessionGrid.add(graceSpinner, 1, 1);
        sessionGrid.add(graceDays, 2, 1);

        sessionSection.getChildren().add(sessionGrid);
        content.getChildren().add(sessionSection);

        ScrollPane scrollPane = new ScrollPane(content);
        scrollPane.setFitToWidth(true);
        scrollPane.setStyle("-fx-background-color: transparent;");
        tab.setContent(scrollPane);

        return tab;
    }

    private VBox createSection(String title, FontAwesomeSolid icon) {
        VBox section = new VBox(12);

        HBox header = new HBox(10);
        header.setAlignment(Pos.CENTER_LEFT);

        FontIcon sectionIcon = new FontIcon(icon);
        sectionIcon.setIconSize(18);
        sectionIcon.setIconColor(Color.web(COLOR_PRIMARY));

        Label titleLabel = new Label(title);
        titleLabel.setStyle("-fx-font-size: 16px; -fx-font-weight: bold;");

        header.getChildren().addAll(sectionIcon, titleLabel);
        section.getChildren().add(header);

        return section;
    }

    private HBox createActionBar() {
        HBox actionBar = new HBox(16);
        actionBar.setAlignment(Pos.CENTER_RIGHT);
        actionBar.setPadding(new Insets(16, 24, 16, 24));
        actionBar.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-border-color: #dee2e6; -fx-border-width: 1 0 0 0;");

        Button generateBtn = new Button("Generate License");
        generateBtn.setStyle("-fx-background-color: " + COLOR_PRIMARY + "; -fx-text-fill: white; " +
                "-fx-font-weight: bold; -fx-padding: 10 24; -fx-background-radius: 6;");
        FontIcon genIcon = new FontIcon(FontAwesomeSolid.KEY);
        genIcon.setIconColor(Color.WHITE);
        generateBtn.setGraphic(genIcon);

        generateBtn.setOnAction(e -> generateLicense());

        Button saveBtn = new Button("Save to File");
        saveBtn.setStyle("-fx-background-color: " + COLOR_SUCCESS + "; -fx-text-fill: white; " +
                "-fx-font-weight: bold; -fx-padding: 10 24; -fx-background-radius: 6;");
        saveBtn.setDisable(true);
        FontIcon saveIcon = new FontIcon(FontAwesomeSolid.SAVE);
        saveIcon.setIconColor(Color.WHITE);
        saveBtn.setGraphic(saveIcon);

        saveBtn.setOnAction(e -> saveLicenseToFile());

        // Enable save button when license is generated
        SimpleBooleanProperty licenseGenerated = new SimpleBooleanProperty(false);
        saveBtn.disableProperty().bind(licenseGenerated.not());

        // Store reference for later
        actionBar.setUserData(licenseGenerated);

        actionBar.getChildren().addAll(generateBtn, saveBtn);
        return actionBar;
    }

    private void setupListeners() {
        // Update permission checkboxes when role changes
        roleComboBox.valueProperty().addListener((obs, old, newRole) -> {
            if (newRole != null) {
                // Highlight permissions that are part of the role
                for (Map.Entry<Permission, CheckBox> entry : additionalPermissionChecks.entrySet()) {
                    boolean hasInRole = newRole.hasPermission(entry.getKey());
                    entry.getValue().setStyle(hasInRole ?
                            "-fx-text-fill: " + COLOR_MUTED + ";" : "");
                }
            }
        });
    }

    private void generateLicense() {
        // Validate required fields
        String username = usernameField.getText().trim();
        String email = emailField.getText().trim();

        if (username.isEmpty()) {
            showError("Username is required");
            usernameField.requestFocus();
            return;
        }

        if (email.isEmpty()) {
            showError("Email is required");
            emailField.requestFocus();
            return;
        }

        if (!email.matches("^[A-Za-z0-9+_.-]+@(.+)$")) {
            showError("Invalid email format");
            emailField.requestFocus();
            return;
        }

        try {
            // Calculate validity days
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
            generatedLicense = licenseManager.createLicense(
                    username,
                    email,
                    roleComboBox.getValue(),
                    UserSession.getInstance().getUsername(),
                    noExpirationCheck.isSelected() ? 0 : validDays
            );

            // Set additional fields
            generatedLicense.setDisplayName(displayNameField.getText().trim());
            generatedLicense.setOrganization(organizationField.getText().trim());

            // Set machine binding
            if (bindToMachineCheck.isSelected() && !machineIdField.getText().trim().isEmpty()) {
                generatedLicense.setMachineId(machineIdField.getText().trim());
            }

            // Set permission overrides
            Set<Permission> additional = EnumSet.noneOf(Permission.class);
            for (Map.Entry<Permission, CheckBox> entry : additionalPermissionChecks.entrySet()) {
                if (entry.getValue().isSelected()) {
                    additional.add(entry.getKey());
                }
            }
            generatedLicense.setAdditionalPermissions(additional);

            Set<Permission> revoked = EnumSet.noneOf(Permission.class);
            for (Map.Entry<Permission, CheckBox> entry : revokedPermissionChecks.entrySet()) {
                if (entry.getValue().isSelected()) {
                    revoked.add(entry.getKey());
                }
            }
            generatedLicense.setRevokedPermissions(revoked);

            // Re-sign with updated data
            licenseManager.signLicense(generatedLicense);

            // Enable save button
            HBox actionBar = (HBox) getDialogPane().getContent().lookup(".action-bar");
            if (actionBar == null) {
                // Find action bar via parent
                VBox content = (VBox) getDialogPane().getContent();
                for (var node : content.getChildren()) {
                    if (node instanceof HBox && node.getUserData() instanceof SimpleBooleanProperty) {
                        ((SimpleBooleanProperty) node.getUserData()).set(true);
                        break;
                    }
                }
            }

            ToastNotification.success("License generated successfully for " + username);

            // Audit
            UserSession.getInstance().audit(UserSession.AuditAction.LICENSE_CREATE,
                    "Created license for " + username + " with role " + roleComboBox.getValue());

        } catch (Exception ex) {
            log.error("Failed to generate license", ex);
            showError("Failed to generate license: " + ex.getMessage());
        }
    }

    private void saveLicenseToFile() {
        if (generatedLicense == null) {
            showError("Generate a license first");
            return;
        }

        FileChooser fileChooser = new FileChooser();
        fileChooser.setTitle("Save License File");
        fileChooser.setInitialFileName(generatedLicense.getUsername() + LicenseManager.LICENSE_EXTENSION);
        fileChooser.getExtensionFilters().add(
                new FileChooser.ExtensionFilter("MTA License Files", "*" + LicenseManager.LICENSE_EXTENSION));

        File file = fileChooser.showSaveDialog(getOwner());
        if (file != null) {
            try {
                licenseManager.saveLicense(generatedLicense, file.toPath());
                ToastNotification.success("License saved to: " + file.getName());
                setResult(generatedLicense);
                close();
            } catch (Exception ex) {
                log.error("Failed to save license", ex);
                showError("Failed to save license: " + ex.getMessage());
            }
        }
    }

    private void showError(String message) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.setTitle("Error");
        alert.setHeaderText(null);
        alert.setContentText(message);
        alert.initOwner(getOwner());
        alert.showAndWait();
    }

    /**
     * Show the dialog and return the generated license.
     */
    public static UserLicense showDialog(Window owner, Path dataDirectory, String masterPassword) {
        try {
            LicenseManager manager = LicenseManager.getInstance(dataDirectory);

            // Check if we can sign
            if (!manager.canSign()) {
                // Try to initialize
                manager.initialize(masterPassword);
            }

            if (!manager.canSign()) {
                Alert alert = new Alert(Alert.AlertType.ERROR);
                alert.setTitle("Cannot Generate Licenses");
                alert.setHeaderText("License signing not available");
                alert.setContentText("The master signing key is not loaded. Please ensure you have administrator access.");
                alert.initOwner(owner);
                alert.showAndWait();
                return null;
            }

            LicenseGeneratorDialog dialog = new LicenseGeneratorDialog(owner, manager);
            return dialog.showAndWait().orElse(null);

        } catch (Exception e) {
            log.error("Failed to open license generator", e);
            Alert alert = new Alert(Alert.AlertType.ERROR);
            alert.setTitle("Error");
            alert.setHeaderText("Failed to open license generator");
            alert.setContentText(e.getMessage());
            alert.initOwner(owner);
            alert.showAndWait();
            return null;
        }
    }
}
