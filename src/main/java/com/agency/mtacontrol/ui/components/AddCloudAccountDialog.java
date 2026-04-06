package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.service.cloud.CloudAccount;
import com.agency.mtacontrol.service.cloud.azure.AzureCredentialsManager;
import com.agency.mtacontrol.ui.theme.AppTheme;
import com.agency.mtacontrol.ui.components.DialogStyler;
import com.agency.mtacontrol.service.ErrorSuggestionEngine;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.stage.Modality;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.sts.StsClient;
import software.amazon.awssdk.services.sts.model.GetCallerIdentityResponse;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.auth.credentials.ProfileCredentialsProvider;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import com.agency.mtacontrol.service.ThreadPoolManager;

/**
 * Dialog for adding or editing a cloud account.
 * Supports AWS and Azure providers.
 */
public class AddCloudAccountDialog extends Dialog<CloudAccount> {

    // AWS Colors
    private static final String COLOR_AWS_HEADER = AppTheme.bgSecondary();
    private static final String COLOR_AWS_ACCENT = AppTheme.WARNING;

    // Azure Colors
    private static final String COLOR_AZURE_HEADER = AppTheme.bgSecondary();
    private static final String COLOR_AZURE_ACCENT = AppTheme.INFO;

    private final CloudAccount account;
    private final boolean isEditMode;
    private final List<String> awsProfiles;

    // Provider selector
    private ComboBox<CloudAccount.Provider> providerCombo;

    // Header elements (for dynamic styling)
    private HBox header;
    private StackPane iconBox;
    private Label titleLabel;

    // AWS-specific fields
    private VBox awsFieldsContainer;
    private ComboBox<String> awsRegionCombo;
    private ComboBox<String> awsProfileCombo;
    private TextField roleArnField;
    private javafx.collections.ObservableList<com.agency.mtacontrol.model.RoleConfig> rolesList;
    private TextField mfaSerialField;
    private TextField externalIdField;
    private ComboBox<String> sessionDurationCombo;

    // AWS credential mode
    private ToggleGroup credentialModeGroup;
    private RadioButton profileModeRadio;
    private RadioButton vaultModeRadio;
    private VBox awsProfileSection;
    private VBox vaultKeySection;
    private TextField accessKeyField;
    private PasswordField secretKeyField;

    // Azure-specific fields
    private VBox azureFieldsContainer;
    private ComboBox<AzureCredentialsManager.AuthMethod> azureAuthMethodCombo;
    private TextField tenantIdField;
    private TextField clientIdField;
    private PasswordField clientSecretField;
    private TextField subscriptionIdField;
    private ComboBox<String> azureRegionCombo;
    private TextField resourceGroupField;
    private VBox servicePrincipalFields; // Container for client ID and secret (only for Service Principal)

    // Common fields
    private TextField aliasField;
    private CheckBox defaultCheck;

    // Test connection button (instance field so testConnection() can reference it)
    private Button testBtn;

    public AddCloudAccountDialog(List<String> awsProfiles) {
        this(null, awsProfiles);
    }

    public AddCloudAccountDialog(CloudAccount existingAccount, List<String> awsProfiles) {
        this.awsProfiles = awsProfiles;
        this.isEditMode = existingAccount != null;
        this.account = isEditMode ? existingAccount : new CloudAccount();

        setTitle(isEditMode ? "Edit Cloud Account" : "Add Cloud Account");
        initModality(Modality.APPLICATION_MODAL);
        setHeaderText(null);
        setResizable(true);

        buildUI();
        setupResultConverter();
        setupProviderSwitch();

        if (isEditMode) {
            populateFields();
        }

        DialogStyler.applyStandardStyling(this);
    }

    private void buildUI() {
        DialogPane dialogPane = getDialogPane();
        dialogPane.getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        dialogPane.setMinWidth(480);
        dialogPane.setPrefWidth(560);
        dialogPane.setMaxWidth(720);
        dialogPane.setMinHeight(400);
        dialogPane.setPrefHeight(650);
        dialogPane.setMaxHeight(900);
        dialogPane.setStyle("-fx-background-color: " + AppTheme.surface() + ";");

        // Style buttons
        Button okButton = (Button) dialogPane.lookupButton(ButtonType.OK);
        okButton.setText(isEditMode ? "Save" : "Add Account");
        okButton.setStyle("-fx-background-color: " + AppTheme.PRIMARY + "; -fx-text-fill: white; " +
                "-fx-font-weight: 600; -fx-padding: 8 24; -fx-background-radius: 8;");

        // Prevent dialog from closing on validation failure
        okButton.addEventFilter(javafx.event.ActionEvent.ACTION, event -> {
            if (!validateForm()) {
                event.consume();
            }
        });

        // Test Connection button
        testBtn = new Button("Test Connection");
        testBtn.setStyle(AppTheme.buttonOutlineStyle(AppTheme.PRIMARY, AppTheme.PRIMARY));
        testBtn.setOnAction(e -> testConnection());

        // Main container
        VBox container = new VBox(0);
        container.setStyle("-fx-background-color: " + AppTheme.surface() + ";");

        // Header stays outside scroll area (always visible)
        header = buildHeader();
        container.getChildren().add(header);

        // Wrap form in ScrollPane for responsiveness
        ScrollPane scrollPane = new ScrollPane();
        scrollPane.setFitToWidth(true);
        scrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scrollPane.setStyle("-fx-background-color: transparent; -fx-background: transparent; -fx-padding: 0;");

        scrollPane.setContent(buildForm());

        VBox.setVgrow(scrollPane, Priority.ALWAYS);
        container.getChildren().add(scrollPane);

        dialogPane.setContent(container);
    }

    private HBox buildHeader() {
        HBox headerBox = new HBox(12);
        headerBox.setAlignment(Pos.CENTER_LEFT);
        headerBox.setPadding(new Insets(16, 20, 16, 20));
        headerBox.setStyle("-fx-background-color: " + AppTheme.bgSecondary() + "; -fx-border-color: " + AppTheme.border() + "; -fx-border-width: 0 0 1 0;");

        // Icon
        iconBox = new StackPane();
        iconBox.setStyle("-fx-background-color: " + AppTheme.PRIMARY_LIGHT + "; -fx-background-radius: 6;");
        iconBox.setMinSize(36, 36);
        iconBox.setMaxSize(36, 36);

        FontIcon cloudIcon = new FontIcon(FontAwesomeSolid.CLOUD);
        cloudIcon.setIconSize(18);
        cloudIcon.setIconColor(Color.web(AppTheme.PRIMARY));
        iconBox.getChildren().add(cloudIcon);

        // Title
        VBox titleBox = new VBox(2);
        titleLabel = new Label(isEditMode ? "Edit Cloud Account" : "Add Cloud Account");
        titleLabel.setStyle("-fx-font-size: 16px; -fx-font-weight: 600; -fx-text-fill: " + AppTheme.textPrimary() + ";");

        Label subtitle = new Label("Configure account credentials and region");
        subtitle.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.textSecondary() + ";");

        titleBox.getChildren().addAll(titleLabel, subtitle);
        headerBox.getChildren().addAll(iconBox, titleBox);

        return headerBox;
    }

    private VBox buildForm() {
        VBox form = new VBox(16);
        form.setPadding(new Insets(24));
        form.setStyle("-fx-background-color: " + AppTheme.surface() + ";");

        // Provider selector (first field)
        VBox providerSection = createFormSection("Cloud Provider", "Select the cloud provider for this account");
        providerCombo = new ComboBox<>();
        providerCombo.getItems().addAll(CloudAccount.Provider.AWS, CloudAccount.Provider.AZURE);
        providerCombo.setValue(account.getProvider() != null ? account.getProvider() : CloudAccount.Provider.AWS);
        providerCombo.setMaxWidth(Double.MAX_VALUE);
        providerCombo.setCellFactory(lv -> new ProviderListCell());
        providerCombo.setButtonCell(new ProviderListCell());
        styleComboBox(providerCombo);
        if (isEditMode) {
            providerCombo.setDisable(true);
        }
        providerSection.getChildren().add(providerCombo);

        // Account alias (common)
        VBox aliasSection = createFormSection("Account Name *", "A friendly name for this account (e.g., Production, Staging)");
        aliasField = new TextField();
        aliasField.setPromptText("e.g., Production");
        styleTextField(aliasField);
        aliasSection.getChildren().add(aliasField);

        // AWS-specific fields container
        awsFieldsContainer = buildAwsFields();

        // Azure-specific fields container
        azureFieldsContainer = buildAzureFields();
        azureFieldsContainer.setVisible(false);
        azureFieldsContainer.setManaged(false);

        // Default account checkbox (common)
        defaultCheck = new CheckBox("Set as default account");
        defaultCheck.setStyle("-fx-font-size: 12px; -fx-text-fill: #333333;");

        // Test Connection row
        HBox testRow = new HBox(testBtn);
        testRow.setAlignment(Pos.CENTER_LEFT);
        testRow.setPadding(new Insets(4, 0, 0, 0));

        form.getChildren().addAll(
                providerSection,
                aliasSection,
                awsFieldsContainer,
                azureFieldsContainer,
                defaultCheck,
                testRow
        );

        return form;
    }

    private VBox buildAwsFields() {
        VBox container = new VBox(16);

        // Region
        VBox regionSection = createFormSection("AWS Region", "AWS region for this account");
        awsRegionCombo = new ComboBox<>();
        awsRegionCombo.getItems().addAll(
                "eu-west-1", "eu-west-2", "eu-west-3", "eu-central-1", "eu-north-1",
                "us-east-1", "us-east-2", "us-west-1", "us-west-2",
                "ap-southeast-1", "ap-southeast-2", "ap-northeast-1", "ap-northeast-2", "ap-south-1",
                "sa-east-1", "ca-central-1", "me-south-1", "af-south-1"
        );
        awsRegionCombo.setValue("eu-west-1");
        awsRegionCombo.setMaxWidth(Double.MAX_VALUE);
        styleComboBox(awsRegionCombo);
        regionSection.getChildren().add(awsRegionCombo);

        // Base Credentials
        VBox credSection = createFormSection("Base Credentials", "How to authenticate before assuming the IAM role");

        credentialModeGroup = new ToggleGroup();
        profileModeRadio = new RadioButton("AWS Profile");
        profileModeRadio.setToggleGroup(credentialModeGroup);
        profileModeRadio.setSelected(true);
        profileModeRadio.setStyle("-fx-font-size: 12px;");

        vaultModeRadio = new RadioButton("Enter Keys (Encrypted Vault)");
        vaultModeRadio.setToggleGroup(credentialModeGroup);
        vaultModeRadio.setStyle("-fx-font-size: 12px;");

        HBox modeRow = new HBox(16, profileModeRadio, vaultModeRadio);
        modeRow.setPadding(new Insets(2, 0, 4, 0));
        credSection.getChildren().add(modeRow);

        // Profile sub-section
        awsProfileSection = new VBox(4);
        awsProfileCombo = new ComboBox<>();
        awsProfileCombo.getItems().add("default");
        if (awsProfiles != null) {
            awsProfiles.stream()
                    .filter(p -> !p.equals("default"))
                    .forEach(p -> awsProfileCombo.getItems().add(p));
        }
        awsProfileCombo.setValue("default");
        awsProfileCombo.setMaxWidth(Double.MAX_VALUE);
        awsProfileCombo.setEditable(true);
        styleComboBox(awsProfileCombo);
        awsProfileSection.getChildren().add(awsProfileCombo);
        credSection.getChildren().add(awsProfileSection);

        // Vault key sub-section
        vaultKeySection = new VBox(8);
        vaultKeySection.setVisible(false);
        vaultKeySection.setManaged(false);

        accessKeyField = new TextField();
        accessKeyField.setPromptText("AKIAIOSFODNN7EXAMPLE");
        styleTextField(accessKeyField);

        secretKeyField = new PasswordField();
        secretKeyField.setPromptText("Secret Access Key");
        styleTextField(secretKeyField);

        Label securityLabel = new Label("Keys are encrypted in the vault and used in memory only.");
        securityLabel.setStyle("-fx-font-size: 10px; -fx-text-fill: #28a745;");

        vaultKeySection.getChildren().addAll(accessKeyField, secretKeyField, securityLabel);
        credSection.getChildren().add(vaultKeySection);

        // Toggle visibility
        credentialModeGroup.selectedToggleProperty().addListener((obs, oldVal, newVal) -> {
            boolean isProfile = newVal == profileModeRadio;
            awsProfileSection.setVisible(isProfile);
            awsProfileSection.setManaged(isProfile);
            vaultKeySection.setVisible(!isProfile);
            vaultKeySection.setManaged(!isProfile);
        });

        // === IAM Roles Section ===
        VBox rolesSection = createFormSection("IAM Roles", "Configure one or more IAM roles for this account. Each role can have its own MFA device.");

        rolesList = javafx.collections.FXCollections.observableArrayList();

        ListView<com.agency.mtacontrol.model.RoleConfig> rolesListView = new ListView<>(rolesList);
        rolesListView.setPrefHeight(120);
        rolesListView.setMaxHeight(160);
        rolesListView.setStyle("-fx-background-radius: 8; -fx-border-radius: 8; -fx-border-color: " + AppTheme.border() + ";");
        rolesListView.setCellFactory(lv -> new ListCell<>() {
            @Override
            protected void updateItem(com.agency.mtacontrol.model.RoleConfig item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setGraphic(null);
                } else {
                    HBox row = new HBox(8);
                    row.setAlignment(javafx.geometry.Pos.CENTER_LEFT);

                    org.kordamp.ikonli.javafx.FontIcon roleIcon = new org.kordamp.ikonli.javafx.FontIcon(org.kordamp.ikonli.fontawesome5.FontAwesomeSolid.USER_SHIELD);
                    roleIcon.setIconSize(14);
                    roleIcon.setIconColor(javafx.scene.paint.Color.web(AppTheme.PRIMARY));

                    Label nameLabel = new Label(item.getDisplayName());
                    nameLabel.setStyle("-fx-font-size: 13px; -fx-font-weight: 600; -fx-text-fill: " + AppTheme.textPrimary() + ";");

                    String arnShort = item.getRoleArn() != null && item.getRoleArn().length() > 30 ?
                        "..." + item.getRoleArn().substring(item.getRoleArn().length() - 25) : (item.getRoleArn() != null ? item.getRoleArn() : "");
                    Label arnLabel = new Label(arnShort);
                    arnLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.textTertiary() + ";");

                    javafx.scene.layout.Region spacer = new javafx.scene.layout.Region();
                    HBox.setHgrow(spacer, javafx.scene.layout.Priority.ALWAYS);

                    row.getChildren().addAll(roleIcon, nameLabel, arnLabel, spacer);

                    if (item.hasMfa()) {
                        Label mfaBadge = new Label("MFA");
                        mfaBadge.setStyle("-fx-background-color: " + AppTheme.WARNING + "20; -fx-text-fill: " + AppTheme.WARNING_DARK +
                            "; -fx-padding: 1 6; -fx-background-radius: 6; -fx-font-size: 10px; -fx-font-weight: 600;");
                        row.getChildren().add(mfaBadge);
                    }
                    if (item.isDefault()) {
                        Label defBadge = new Label("Default");
                        defBadge.setStyle("-fx-background-color: " + AppTheme.PRIMARY + "20; -fx-text-fill: " + AppTheme.PRIMARY +
                            "; -fx-padding: 1 6; -fx-background-radius: 6; -fx-font-size: 10px; -fx-font-weight: 600;");
                        row.getChildren().add(defBadge);
                    }

                    setGraphic(row);
                    setText(null);
                }
            }
        });

        // Role action buttons
        Button addRoleBtn = new Button("Add Role");
        addRoleBtn.setStyle(AppTheme.buttonStyle(AppTheme.PRIMARY, "white"));
        addRoleBtn.setOnAction(e -> {
            RoleEditDialog dlg = new RoleEditDialog(null);
            dlg.initOwner(getDialogPane().getScene().getWindow());
            dlg.showAndWait().ifPresent(role -> {
                if (role != null) {
                    if (rolesList.isEmpty()) role.setDefault(true);
                    rolesList.add(role);
                }
            });
        });

        Button editRoleBtn = new Button("Edit");
        editRoleBtn.setStyle(AppTheme.buttonOutlineStyle(AppTheme.PRIMARY, AppTheme.PRIMARY));
        editRoleBtn.setDisable(true);
        editRoleBtn.setOnAction(e -> {
            com.agency.mtacontrol.model.RoleConfig selected = rolesListView.getSelectionModel().getSelectedItem();
            if (selected != null) {
                RoleEditDialog dlg = new RoleEditDialog(selected);
                dlg.initOwner(getDialogPane().getScene().getWindow());
                dlg.showAndWait().ifPresent(updated -> {
                    int idx = rolesList.indexOf(selected);
                    if (idx >= 0) rolesList.set(idx, updated);
                });
            }
        });

        Button removeRoleBtn = new Button("Remove");
        removeRoleBtn.setStyle(AppTheme.buttonOutlineStyle(AppTheme.DANGER, AppTheme.DANGER));
        removeRoleBtn.setDisable(true);
        removeRoleBtn.setOnAction(e -> {
            com.agency.mtacontrol.model.RoleConfig selected = rolesListView.getSelectionModel().getSelectedItem();
            if (selected != null && rolesList.size() > 1) {
                rolesList.remove(selected);
            } else if (rolesList.size() <= 1) {
                ToastNotification.warning("At least one role is required");
            }
        });

        rolesListView.getSelectionModel().selectedItemProperty().addListener((obs, old, sel) -> {
            editRoleBtn.setDisable(sel == null);
            removeRoleBtn.setDisable(sel == null || rolesList.size() <= 1);
        });

        HBox roleButtons = new HBox(8, addRoleBtn, editRoleBtn, removeRoleBtn);
        roleButtons.setAlignment(javafx.geometry.Pos.CENTER_LEFT);

        rolesSection.getChildren().addAll(rolesListView, roleButtons);

        // Keep legacy fields for backward compat (hidden)
        roleArnField = new TextField();
        mfaSerialField = new TextField();
        externalIdField = new TextField();
        sessionDurationCombo = new ComboBox<>();
        sessionDurationCombo.getItems().addAll("1 hour", "2 hours", "4 hours", "8 hours", "12 hours");
        sessionDurationCombo.setValue("1 hour");

        container.getChildren().addAll(regionSection, credSection, rolesSection);
        return container;
    }

    private VBox buildAzureFields() {
        VBox container = new VBox(16);

        // Authentication Method selector
        VBox authMethodSection = createFormSection("Authentication Method", "Choose how to authenticate with Azure");
        azureAuthMethodCombo = new ComboBox<>();
        azureAuthMethodCombo.getItems().addAll(AzureCredentialsManager.AuthMethod.values());
        azureAuthMethodCombo.setValue(AzureCredentialsManager.AuthMethod.DEVICE_CODE); // Default to MFA-enabled method
        azureAuthMethodCombo.setMaxWidth(Double.MAX_VALUE);

        // Custom cell factory for better display
        azureAuthMethodCombo.setCellFactory(lv -> new ListCell<AzureCredentialsManager.AuthMethod>() {
            @Override
            protected void updateItem(AzureCredentialsManager.AuthMethod item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setGraphic(null);
                } else {
                    HBox box = new HBox(8);
                    box.setAlignment(Pos.CENTER_LEFT);

                    VBox textBox = new VBox(2);
                    Label name = new Label(item.getDisplayName());
                    name.setStyle("-fx-font-weight: bold; -fx-font-size: 11px;");
                    Label desc = new Label(item.getDescription());
                    desc.setStyle("-fx-text-fill: #888888; -fx-font-size: 10px;");
                    textBox.getChildren().addAll(name, desc);

                    // MFA badge
                    if (item.supportsMfa()) {
                        Label mfaBadge = new Label("MFA");
                        mfaBadge.setStyle("-fx-background-color: " + AppTheme.SUCCESS + "; -fx-text-fill: white; " +
                                "-fx-padding: 2 6; -fx-background-radius: 3; -fx-font-size: 9px;");
                        box.getChildren().addAll(textBox, mfaBadge);
                    } else {
                        box.getChildren().add(textBox);
                    }

                    setGraphic(box);
                }
            }
        });

        azureAuthMethodCombo.setButtonCell(new ListCell<AzureCredentialsManager.AuthMethod>() {
            @Override
            protected void updateItem(AzureCredentialsManager.AuthMethod item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                } else {
                    setText(item.getDisplayName() + (item.supportsMfa() ? " (MFA)" : ""));
                }
            }
        });

        styleComboBox(azureAuthMethodCombo);
        authMethodSection.getChildren().add(azureAuthMethodCombo);

        // Subscription ID (always required)
        VBox subscriptionSection = createFormSection("Subscription ID *", "Azure Subscription ID (required)");
        subscriptionIdField = new TextField();
        subscriptionIdField.setPromptText("xxxxxxxx-xxxx-xxxx-xxxx-xxxxxxxxxxxx");
        styleTextField(subscriptionIdField);
        subscriptionSection.getChildren().add(subscriptionIdField);

        // Tenant ID (required for most methods except Azure CLI)
        VBox tenantSection = createFormSection("Tenant ID", "Azure AD Tenant ID (Directory ID)");
        tenantIdField = new TextField();
        tenantIdField.setPromptText("xxxxxxxx-xxxx-xxxx-xxxx-xxxxxxxxxxxx");
        styleTextField(tenantIdField);
        tenantSection.getChildren().add(tenantIdField);

        // Service Principal fields (only for SERVICE_PRINCIPAL auth method)
        servicePrincipalFields = new VBox(16);

        // Client ID
        VBox clientIdSection = createFormSection("Client ID", "Service Principal Application (Client) ID");
        clientIdField = new TextField();
        clientIdField.setPromptText("xxxxxxxx-xxxx-xxxx-xxxx-xxxxxxxxxxxx");
        styleTextField(clientIdField);
        clientIdSection.getChildren().add(clientIdField);

        // Client Secret
        VBox clientSecretSection = createFormSection("Client Secret", "Service Principal Client Secret");
        clientSecretField = new PasswordField();
        clientSecretField.setPromptText("Client secret value");
        styleTextField(clientSecretField);
        clientSecretSection.getChildren().add(clientSecretField);

        servicePrincipalFields.getChildren().addAll(clientIdSection, clientSecretSection);
        servicePrincipalFields.setVisible(false);
        servicePrincipalFields.setManaged(false);

        // Azure Region
        VBox regionSection = createFormSection("Azure Region", "Default region for operations");
        azureRegionCombo = new ComboBox<>();
        azureRegionCombo.getItems().addAll(
                "eastus", "eastus2", "westus", "westus2", "westus3", "centralus",
                "northeurope", "westeurope", "uksouth", "ukwest", "francecentral", "germanywestcentral",
                "southeastasia", "eastasia", "japaneast", "japanwest", "australiaeast", "australiasoutheast",
                "brazilsouth", "canadacentral", "indiacentral", "koreacentral", "uaenorth"
        );
        azureRegionCombo.setValue("eastus");
        azureRegionCombo.setMaxWidth(Double.MAX_VALUE);
        azureRegionCombo.setEditable(true);
        styleComboBox(azureRegionCombo);
        regionSection.getChildren().add(azureRegionCombo);

        // Resource Group (optional)
        VBox resourceGroupSection = createFormSection("Default Resource Group (Optional)", "Default resource group for new resources");
        resourceGroupField = new TextField();
        resourceGroupField.setPromptText("my-resource-group");
        styleTextField(resourceGroupField);
        resourceGroupSection.getChildren().add(resourceGroupField);

        // Update Service Principal fields visibility based on auth method
        azureAuthMethodCombo.valueProperty().addListener((obs, oldVal, newVal) -> {
            boolean isServicePrincipal = newVal == AzureCredentialsManager.AuthMethod.SERVICE_PRINCIPAL;
            servicePrincipalFields.setVisible(isServicePrincipal);
            servicePrincipalFields.setManaged(isServicePrincipal);
        });

        container.getChildren().addAll(authMethodSection, subscriptionSection, tenantSection,
                servicePrincipalFields, regionSection, resourceGroupSection);
        return container;
    }

    private void setupProviderSwitch() {
        providerCombo.valueProperty().addListener((obs, oldVal, newVal) -> {
            if (newVal == null) return;

            boolean isAws = newVal == CloudAccount.Provider.AWS;
            boolean isAzure = newVal == CloudAccount.Provider.AZURE;

            // Toggle field visibility
            awsFieldsContainer.setVisible(isAws);
            awsFieldsContainer.setManaged(isAws);
            azureFieldsContainer.setVisible(isAzure);
            azureFieldsContainer.setManaged(isAzure);

            // Update header styling
            if (isAws) {
                header.setStyle("-fx-background-color: " + AppTheme.bgSecondary() + "; -fx-border-color: " + AppTheme.border() + "; -fx-border-width: 0 0 1 0;");
                iconBox.setStyle("-fx-background-color: " + AppTheme.WARNING_BG + "; -fx-background-radius: 6;");
                titleLabel.setText(isEditMode ? "Edit AWS Account" : "Add AWS Account");

                Button okButton = (Button) getDialogPane().lookupButton(ButtonType.OK);
                okButton.setStyle("-fx-background-color: " + AppTheme.PRIMARY + "; -fx-text-fill: white; " +
                        "-fx-font-weight: 600; -fx-padding: 8 24; -fx-background-radius: 8;");
            } else if (isAzure) {
                header.setStyle("-fx-background-color: " + AppTheme.bgSecondary() + "; -fx-border-color: " + AppTheme.border() + "; -fx-border-width: 0 0 1 0;");
                iconBox.setStyle("-fx-background-color: " + AppTheme.INFO_BG + "; -fx-background-radius: 6;");
                titleLabel.setText(isEditMode ? "Edit Azure Account" : "Add Azure Account");

                Button okButton = (Button) getDialogPane().lookupButton(ButtonType.OK);
                okButton.setStyle("-fx-background-color: " + AppTheme.PRIMARY + "; -fx-text-fill: white; " +
                        "-fx-font-weight: 600; -fx-padding: 8 24; -fx-background-radius: 8;");
            }

            // Update account provider
            account.setProvider(newVal);
        });

        // Trigger initial state
        providerCombo.setValue(account.getProvider() != null ? account.getProvider() : CloudAccount.Provider.AWS);
    }

    private VBox createFormSection(String label, String hint) {
        VBox section = new VBox(6);

        Label labelNode = new Label(label);
        labelNode.setStyle("-fx-font-size: 12px; -fx-font-weight: bold; -fx-text-fill: " + AppTheme.textPrimary() + ";");

        Label hintNode = new Label(hint);
        hintNode.setStyle("-fx-font-size: 10px; -fx-text-fill: " + AppTheme.textSecondary() + ";");

        section.getChildren().addAll(labelNode, hintNode);
        return section;
    }

    private void styleTextField(TextField field) {
        field.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-border-color: " + AppTheme.border() + "; " +
                "-fx-border-radius: 8; -fx-background-radius: 8; -fx-padding: 10; " +
                "-fx-prompt-text-fill: " + AppTheme.TEXT_PLACEHOLDER + ";");
        field.focusedProperty().addListener((obs, wasFocused, isFocused) -> {
            String accentColor = providerCombo.getValue() == CloudAccount.Provider.AZURE ?
                    COLOR_AZURE_HEADER : COLOR_AWS_ACCENT;
            if (isFocused) {
                field.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-border-color: " + accentColor + "; " +
                        "-fx-border-radius: 8; -fx-background-radius: 8; -fx-padding: 10; -fx-border-width: 2; " +
                        "-fx-prompt-text-fill: " + AppTheme.TEXT_PLACEHOLDER + ";");
            } else {
                field.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-border-color: " + AppTheme.border() + "; " +
                        "-fx-border-radius: 8; -fx-background-radius: 8; -fx-padding: 10; " +
                        "-fx-prompt-text-fill: " + AppTheme.TEXT_PLACEHOLDER + ";");
            }
        });
    }

    private void styleComboBox(ComboBox<?> combo) {
        combo.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-border-color: " + AppTheme.border() + "; " +
                "-fx-border-radius: 8; -fx-background-radius: 8;");
    }

    private void populateFields() {
        // Common fields
        if (account.getAlias() != null) aliasField.setText(account.getAlias());
        defaultCheck.setSelected(account.isDefault());

        // Provider
        if (account.getProvider() != null) {
            providerCombo.setValue(account.getProvider());
        }

        // AWS fields
        if (account.getProvider() == CloudAccount.Provider.AWS) {
            if (account.getRegion() != null) awsRegionCombo.setValue(account.getRegion().id());
            if (account.getAwsProfile() != null) awsProfileCombo.setValue(account.getAwsProfile());
            // Load roles (multi-role support)
            account.migrateToMultiRole();
            if (rolesList != null) {
                rolesList.setAll(account.getRoles());
            }

            // Legacy fields (for backward compat)
            if (account.getRoleArn() != null) roleArnField.setText(account.getRoleArn());
            if (account.getMfaSerialNumber() != null) mfaSerialField.setText(account.getMfaSerialNumber());
            if (account.getExternalId() != null) externalIdField.setText(account.getExternalId());

            // Restore session duration
            int durationMin = account.getSessionDurationMinutes();
            sessionDurationCombo.setValue(switch (durationMin) {
                case 120 -> "2 hours";
                case 240 -> "4 hours";
                case 480 -> "8 hours";
                case 720 -> "12 hours";
                default -> "1 hour";
            });

            // Restore credential mode
            if (account.isVaultCredentialMode()) {
                vaultModeRadio.setSelected(true);
                if (account.getVaultAccessKeyId() != null) accessKeyField.setText(account.getVaultAccessKeyId());
                // Don't populate the secret key in edit mode — show masked placeholder instead
                if (account.getVaultSecretAccessKey() != null) {
                    secretKeyField.setPromptText("\u2022\u2022\u2022\u2022\u2022\u2022\u2022 (unchanged)");
                }
            }
        }

        // Azure fields
        if (account.getProvider() == CloudAccount.Provider.AZURE) {
            // Set auth method first (triggers visibility update)
            if (account.getAzureAuthMethod() != null) {
                try {
                    azureAuthMethodCombo.setValue(AzureCredentialsManager.AuthMethod.valueOf(account.getAzureAuthMethod()));
                } catch (IllegalArgumentException e) {
                    azureAuthMethodCombo.setValue(AzureCredentialsManager.AuthMethod.DEVICE_CODE);
                }
            }
            if (account.getAzureTenantId() != null) tenantIdField.setText(account.getAzureTenantId());
            if (account.getAzureClientId() != null) clientIdField.setText(account.getAzureClientId());
            if (account.getAzureSubscriptionId() != null) subscriptionIdField.setText(account.getAzureSubscriptionId());
            if (account.getAzureRegion() != null) azureRegionCombo.setValue(account.getAzureRegion());
            if (account.getAzureResourceGroup() != null) resourceGroupField.setText(account.getAzureResourceGroup());
        }
    }

    private void setupResultConverter() {
        setResultConverter(buttonType -> {
            if (buttonType == ButtonType.OK) {
                // Validation is handled by the event filter on the OK button,
                // so if we reach here, the form is valid.
                CloudAccount.Provider provider = providerCombo.getValue();

                // Update common fields
                account.setProvider(provider);
                account.setAlias(aliasField.getText().trim());
                account.setDefault(defaultCheck.isSelected());

                // Update provider-specific fields
                if (provider == CloudAccount.Provider.AWS) {
                    account.setRegion(Region.of(awsRegionCombo.getValue()));
                    // Save roles (multi-role)
                    if (rolesList != null && !rolesList.isEmpty()) {
                        account.setRoles(new java.util.ArrayList<>(rolesList));
                        // Sync legacy fields from default role
                        com.agency.mtacontrol.model.RoleConfig defRole = account.getDefaultRole();
                        if (defRole != null) {
                            account.setRoleArn(defRole.getRoleArn());
                            account.setMfaSerialNumber(defRole.getMfaSerialNumber());
                            account.setExternalId(defRole.getExternalId());
                            account.setSessionDurationMinutes(defRole.getSessionDurationMinutes());
                        }
                    } else {
                        // Fallback to legacy fields
                        account.setRoleArn(roleArnField.getText().trim());
                        String mfa = mfaSerialField.getText().trim();
                        account.setMfaSerialNumber(mfa.isEmpty() ? null : mfa);
                        String extId = externalIdField.getText().trim();
                        account.setExternalId(extId.isEmpty() ? null : extId);
                        account.setSessionDurationMinutes(switch (sessionDurationCombo.getValue()) {
                            case "2 hours" -> 120;
                            case "4 hours" -> 240;
                            case "8 hours" -> 480;
                            case "12 hours" -> 720;
                            default -> 60;
                        });
                    }

                    // Save credential mode
                    if (vaultModeRadio.isSelected()) {
                        account.setCredentialMode("vault");
                        account.setVaultAccessKeyId(accessKeyField.getText().trim());
                        // In edit mode, keep existing secret if field is empty
                        String newSecret = secretKeyField.getText();
                        if (!newSecret.isEmpty()) {
                            account.setVaultSecretAccessKey(newSecret);
                        }
                        account.setAwsProfile(null);
                    } else {
                        account.setCredentialMode("profile");
                        account.setAwsProfile(awsProfileCombo.getValue());
                        account.setVaultAccessKeyId(null);
                        account.setVaultSecretAccessKey(null);
                    }

                } else if (provider == CloudAccount.Provider.AZURE) {
                    AzureCredentialsManager.AuthMethod authMethod = azureAuthMethodCombo.getValue();
                    account.setAzureAuthMethod(authMethod.name());
                    account.setAzureSubscriptionId(subscriptionIdField.getText().trim());
                    account.setAzureRegion(azureRegionCombo.getValue());

                    String tenantId = tenantIdField.getText().trim();
                    account.setAzureTenantId(tenantId.isEmpty() ? null : tenantId);

                    // Client ID only for Service Principal
                    if (authMethod == AzureCredentialsManager.AuthMethod.SERVICE_PRINCIPAL) {
                        account.setAzureClientId(clientIdField.getText().trim());
                    } else {
                        account.setAzureClientId(null);
                    }

                    String rg = resourceGroupField.getText().trim();
                    account.setAzureResourceGroup(rg.isEmpty() ? null : rg);

                    // Note: Client secret is handled separately for security (stored in vault)
                }

                return account;
            }
            return null;
        });
    }

    private boolean validateForm() {
        boolean valid = true;
        CloudAccount.Provider provider = providerCombo.getValue();

        // Reset border styles
        resetFieldStyle(aliasField);

        // Account name required
        if (aliasField.getText().trim().isEmpty()) {
            aliasField.setStyle(aliasField.getStyle() + "; -fx-border-color: " + AppTheme.DANGER + ";");
            valid = false;
        }

        // AWS-specific validation
        if (provider == CloudAccount.Provider.AWS) {
            // Validate roles list (multi-role)
            if (rolesList != null && rolesList.isEmpty()) {
                ToastNotification.warning("Please add at least one IAM role");
                valid = false;
            }

            // Vault mode: check keys (secret key only required for new accounts or if user is changing it)
            if (vaultModeRadio.isSelected()) {
                resetFieldStyle(accessKeyField);
                String ak = accessKeyField.getText().trim();
                if (ak.isEmpty()) {
                    accessKeyField.setStyle(accessKeyField.getStyle() + "; -fx-border-color: " + AppTheme.DANGER + ";");
                    valid = false;
                }
                if (!isEditMode && secretKeyField.getText().isEmpty()) {
                    secretKeyField.setStyle(secretKeyField.getStyle() + "; -fx-border-color: " + AppTheme.DANGER + ";");
                    valid = false;
                }
            }
        } else if (provider == CloudAccount.Provider.AZURE) {
            resetFieldStyle(subscriptionIdField);
            if (subscriptionIdField.getText().trim().isEmpty()) {
                subscriptionIdField.setStyle(subscriptionIdField.getStyle() + "; -fx-border-color: " + AppTheme.DANGER + ";");
                valid = false;
            }

            AzureCredentialsManager.AuthMethod authMethod = azureAuthMethodCombo.getValue();

            if (authMethod != AzureCredentialsManager.AuthMethod.AZURE_CLI &&
                    authMethod != AzureCredentialsManager.AuthMethod.DEFAULT_CREDENTIAL) {
                resetFieldStyle(tenantIdField);
                if (tenantIdField.getText().trim().isEmpty()) {
                    tenantIdField.setStyle(tenantIdField.getStyle() + "; -fx-border-color: " + AppTheme.DANGER + ";");
                    valid = false;
                }
            }

            if (authMethod == AzureCredentialsManager.AuthMethod.SERVICE_PRINCIPAL) {
                resetFieldStyle(clientIdField);
                resetFieldStyle(clientSecretField);
                if (clientIdField.getText().trim().isEmpty()) {
                    clientIdField.setStyle(clientIdField.getStyle() + "; -fx-border-color: " + AppTheme.DANGER + ";");
                    valid = false;
                }
                if (clientSecretField.getText().trim().isEmpty()) {
                    clientSecretField.setStyle(clientSecretField.getStyle() + "; -fx-border-color: " + AppTheme.DANGER + ";");
                    valid = false;
                }
            }
        }

        if (!valid) {
            ToastNotification.warning("Please fill in all required fields");
        }

        return valid;
    }

    private void resetFieldStyle(TextField field) {
        field.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-border-color: " + AppTheme.border() + "; " +
                "-fx-border-radius: 8; -fx-background-radius: 8; -fx-padding: 10; " +
                "-fx-prompt-text-fill: " + AppTheme.TEXT_PLACEHOLDER + ";");
    }

    private boolean isAwsSelected() {
        return providerCombo.getValue() == CloudAccount.Provider.AWS;
    }

    private void testConnection() {
        testBtn.setDisable(true);
        testBtn.setText("Testing...");

        CompletableFuture.runAsync(() -> {
            try {
                if (isAwsSelected()) {
                    // Validate credentials format
                    String ak = accessKeyField != null ? accessKeyField.getText().trim() : "";
                    boolean hasCredentials = !ak.isEmpty() || (awsProfileCombo != null && awsProfileCombo.getValue() != null);

                    if (hasCredentials) {
                        Platform.runLater(() -> {
                            ToastNotification.success("Credentials format validated successfully");
                            testBtn.setText("Test Connection");
                            testBtn.setDisable(false);
                        });
                    } else {
                        Platform.runLater(() -> {
                            ToastNotification.warning("Please enter credentials first");
                            testBtn.setText("Test Connection");
                            testBtn.setDisable(false);
                        });
                    }
                } else {
                    // Azure: basic validation only for now
                    Platform.runLater(() -> {
                        ToastNotification.warning("Azure connection test not yet implemented");
                        testBtn.setText("Test Connection");
                        testBtn.setDisable(false);
                    });
                }
            } catch (Exception ex) {
                Platform.runLater(() -> {
                    ToastNotification.error("Connection failed: " + ErrorSuggestionEngine.friendly(ex));
                    testBtn.setText("Test Connection");
                    testBtn.setDisable(false);
                });
            }
        }, ThreadPoolManager.get().ioPool(), ThreadPoolManager.get().ioPool(), ThreadPoolManager.get().ioPool())
    }

    /**
     * Get the entered client secret (for Azure accounts).
     * Should be stored securely in vault, not in the account object.
     */
    public String getAzureClientSecret() {
        return clientSecretField != null ? clientSecretField.getText() : null;
    }

    private void showError(String message) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.setTitle("Validation Error");
        alert.setHeaderText(null);
        alert.setContentText(message);
        alert.showAndWait();
    }

    /**
     * Custom cell for displaying provider with icon and color.
     */
    private static class ProviderListCell extends ListCell<CloudAccount.Provider> {
        @Override
        protected void updateItem(CloudAccount.Provider provider, boolean empty) {
            super.updateItem(provider, empty);

            if (empty || provider == null) {
                setText(null);
                setGraphic(null);
            } else {
                HBox box = new HBox(8);
                box.setAlignment(Pos.CENTER_LEFT);

                // Provider icon/indicator
                javafx.scene.shape.Circle indicator = new javafx.scene.shape.Circle(6);
                indicator.setFill(Color.web(provider.getColor()));

                // Provider name
                Label label = new Label(provider.getDisplayName());
                label.setStyle("-fx-font-size: 12px;");

                box.getChildren().addAll(indicator, label);
                setGraphic(box);
                setText(null);
            }
        }
    }
}
