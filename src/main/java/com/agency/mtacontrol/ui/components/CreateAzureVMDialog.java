package com.agency.mtacontrol.ui.components;
import com.agency.mtacontrol.ui.theme.AppTheme;

import com.agency.mtacontrol.service.cloud.CloudAccount;
import com.agency.mtacontrol.service.cloud.common.ServerCreationConfig;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

/**
 * Dialog for creating a new Azure Standard Virtual Machine.
 */
public class CreateAzureVMDialog extends BaseDialog<ServerCreationConfig> {

    // Form fields
    private TextField vmNameField;
    private ComboBox<String> resourceGroupCombo;
    private ComboBox<String> regionCombo;
    private ComboBox<String> vmSizeCombo;
    private ComboBox<String> osImageCombo;
    private ComboBox<String> osDiskTypeCombo;
    private TextField adminUsernameField;
    private RadioButton passwordRadio;
    private RadioButton sshKeyRadio;
    private PasswordField passwordField;
    private PasswordField confirmPasswordField;
    private TextArea sshPublicKeyArea;
    private VBox passwordContainer;
    private VBox sshKeyContainer;

    public CreateAzureVMDialog() {
        super("Create Azure Virtual Machine", FontAwesomeSolid.CLOUD, DialogType.DEFAULT);

        setHeaderDescription("Deploy a Standard Virtual Machine in your Azure subscription");

        buildContent();
        configureButtons();

        getDialogPane().setPrefWidth(560);
        getDialogPane().setPrefHeight(640);
    }

    private void buildContent() {
        ScrollPane scrollPane = new ScrollPane();
        scrollPane.setFitToWidth(true);
        scrollPane.setStyle("-fx-background-color: transparent; -fx-background: transparent;");

        VBox form = new VBox(16);
        form.setPadding(new Insets(4));

        form.getChildren().addAll(
                buildBasicSettingsCard(),
                buildSizeImageCard(),
                buildAuthCard()
        );

        scrollPane.setContent(form);
        contentContainer.getChildren().add(scrollPane);
        VBox.setVgrow(scrollPane, Priority.ALWAYS);
    }

    // ==================== Basic Settings Card ====================

    private VBox buildBasicSettingsCard() {
        VBox card = createSettingsCard("Basic Settings", FontAwesomeSolid.COG, "#0078D4");

        vmNameField = createStyledTextField("my-vm-001");
        card.getChildren().add(createFormRow("VM Name", vmNameField));

        resourceGroupCombo = createStyledComboBox();
        resourceGroupCombo.setEditable(true);
        resourceGroupCombo.setPromptText("Enter or select resource group");
        card.getChildren().add(createFormRow("Resource Group", resourceGroupCombo));

        regionCombo = createStyledComboBox();
        regionCombo.setItems(FXCollections.observableArrayList(
                "eastus", "eastus2", "westus", "westus2", "westus3",
                "centralus", "northcentralus", "southcentralus",
                "westeurope", "northeurope", "uksouth", "ukwest",
                "francecentral", "germanywestcentral",
                "southeastasia", "eastasia", "japaneast",
                "australiaeast", "canadacentral", "brazilsouth"
        ));
        regionCombo.setValue("eastus");
        card.getChildren().add(createFormRow("Region", regionCombo));

        return card;
    }

    // ==================== Size & Image Card ====================

    private VBox buildSizeImageCard() {
        VBox card = createSettingsCard("Size & Image", FontAwesomeSolid.MICROCHIP, "#0078D4");

        vmSizeCombo = createStyledComboBox();
        vmSizeCombo.setItems(FXCollections.observableArrayList(
                // B-series (Burstable)
                "Standard_B1s", "Standard_B1ms", "Standard_B2s", "Standard_B2ms", "Standard_B4ms",
                // D-series (General Purpose)
                "Standard_D2s_v3", "Standard_D4s_v3", "Standard_D8s_v3",
                "Standard_D2s_v5", "Standard_D4s_v5", "Standard_D8s_v5",
                // E-series (Memory Optimized)
                "Standard_E2s_v3", "Standard_E4s_v3", "Standard_E8s_v3",
                // F-series (Compute Optimized)
                "Standard_F2s_v2", "Standard_F4s_v2", "Standard_F8s_v2"
        ));
        vmSizeCombo.setValue("Standard_B2s");
        card.getChildren().add(createFormRow("VM Size", vmSizeCombo));

        osImageCombo = createStyledComboBox();
        osImageCombo.setItems(FXCollections.observableArrayList(
                "Ubuntu 22.04 LTS",
                "Ubuntu 24.04 LTS",
                "Debian 12",
                "CentOS Stream 9",
                "RHEL 9",
                "AlmaLinux 9",
                "Rocky Linux 9"
        ));
        osImageCombo.setValue("Ubuntu 22.04 LTS");
        card.getChildren().add(createFormRow("OS Image", osImageCombo));

        osDiskTypeCombo = createStyledComboBox();
        osDiskTypeCombo.setItems(FXCollections.observableArrayList(
                "Premium_LRS", "StandardSSD_LRS", "Standard_LRS"
        ));
        osDiskTypeCombo.setValue("Premium_LRS");
        card.getChildren().add(createFormRow("OS Disk Type", osDiskTypeCombo));

        return card;
    }

    // ==================== Authentication Card ====================

    private VBox buildAuthCard() {
        VBox card = createSettingsCard("Authentication", FontAwesomeSolid.LOCK, COLOR_WARNING);

        adminUsernameField = createStyledTextField("azureuser");
        card.getChildren().add(createFormRow("Admin Username", adminUsernameField));

        // Auth type radios
        ToggleGroup authGroup = new ToggleGroup();
        passwordRadio = new RadioButton("Password");
        passwordRadio.setToggleGroup(authGroup);
        passwordRadio.setSelected(true);
        passwordRadio.setStyle("-fx-font-size: 13px; -fx-text-fill: " + COLOR_TEXT + ";");

        sshKeyRadio = new RadioButton("SSH Public Key");
        sshKeyRadio.setToggleGroup(authGroup);
        sshKeyRadio.setStyle("-fx-font-size: 13px; -fx-text-fill: " + COLOR_TEXT + ";");

        HBox radioBox = new HBox(20, passwordRadio, sshKeyRadio);
        radioBox.setAlignment(Pos.CENTER_LEFT);
        card.getChildren().add(createFormRow("Auth Type", radioBox));

        // Password container
        passwordContainer = new VBox(8);
        passwordField = new PasswordField();
        passwordField.setPromptText("Min 12 chars, uppercase, lowercase, number, special");
        passwordField.setStyle("-fx-font-size: 13px; -fx-padding: 8 12; " +
                "-fx-background-color: " + AppTheme.surface() + "; -fx-border-color: " + COLOR_BORDER + "; " +
                "-fx-border-radius: 4; -fx-background-radius: 4;");
        passwordField.setPrefHeight(36);

        confirmPasswordField = new PasswordField();
        confirmPasswordField.setPromptText("Confirm password");
        confirmPasswordField.setStyle("-fx-font-size: 13px; -fx-padding: 8 12; " +
                "-fx-background-color: " + AppTheme.surface() + "; -fx-border-color: " + COLOR_BORDER + "; " +
                "-fx-border-radius: 4; -fx-background-radius: 4;");
        confirmPasswordField.setPrefHeight(36);

        passwordContainer.getChildren().addAll(
                createFormRow("Password", passwordField),
                createFormRow("Confirm", confirmPasswordField)
        );
        card.getChildren().add(passwordContainer);

        // SSH key container (hidden by default)
        sshKeyContainer = new VBox(8);
        sshPublicKeyArea = createStyledTextArea("ssh-rsa AAAA...", 4);
        sshKeyContainer.getChildren().add(createFormRow("SSH Public Key", sshPublicKeyArea));
        sshKeyContainer.setVisible(false);
        sshKeyContainer.setManaged(false);
        card.getChildren().add(sshKeyContainer);

        // Toggle auth type visibility
        authGroup.selectedToggleProperty().addListener((obs, oldVal, newVal) -> {
            boolean isPassword = newVal == passwordRadio;
            passwordContainer.setVisible(isPassword);
            passwordContainer.setManaged(isPassword);
            sshKeyContainer.setVisible(!isPassword);
            sshKeyContainer.setManaged(!isPassword);
        });

        return card;
    }

    // ==================== Card Builder Helper ====================

    private VBox createSettingsCard(String title, FontAwesomeSolid icon, String iconColor) {
        VBox card = new VBox(12);
        card.getStyleClass().add("settings-card");
        card.setPadding(new Insets(16, 20, 16, 20));

        HBox header = new HBox(10);
        header.setAlignment(Pos.CENTER_LEFT);

        FontIcon headerIcon = new FontIcon(icon);
        headerIcon.setIconSize(16);
        headerIcon.setIconColor(javafx.scene.paint.Color.web(iconColor));

        Label headerLabel = new Label(title);
        headerLabel.setStyle("-fx-font-size: 14px; -fx-font-weight: bold; -fx-text-fill: " + COLOR_TEXT + ";");

        header.getChildren().addAll(headerIcon, headerLabel);
        card.getChildren().add(header);

        Separator sep = new Separator();
        sep.setStyle("-fx-padding: 4 0 4 0;");
        card.getChildren().add(sep);

        return card;
    }

    // ==================== Button Configuration ====================

    private void configureButtons() {
        ButtonType createType = new ButtonType("Create VM", ButtonBar.ButtonData.OK_DONE);
        ButtonType cancelType = new ButtonType("Cancel", ButtonBar.ButtonData.CANCEL_CLOSE);
        getDialogPane().getButtonTypes().addAll(cancelType, createType);

        Button createBtn = (Button) getDialogPane().lookupButton(createType);
        stylePrimaryButton(createBtn);
        FontIcon cloudIcon = new FontIcon(FontAwesomeSolid.CLOUD);
        cloudIcon.setIconSize(13);
        cloudIcon.setIconColor(javafx.scene.paint.Color.WHITE);
        createBtn.setGraphic(cloudIcon);

        Button cancelBtn = (Button) getDialogPane().lookupButton(cancelType);
        styleSecondaryButton(cancelBtn);

        // Validation
        createBtn.addEventFilter(javafx.event.ActionEvent.ACTION, event -> {
            String error = validateForm();
            if (error != null) {
                event.consume();
                Alert alert = new Alert(Alert.AlertType.WARNING, error, ButtonType.OK);
                alert.setTitle("Validation Error");
                alert.setHeaderText("Please fix the following:");
                alert.showAndWait();
            }
        });

        setResultConverter(buttonType -> {
            if (buttonType == createType) {
                return buildConfig();
            }
            return null;
        });
    }

    // ==================== Validation ====================

    private String validateForm() {
        StringBuilder errors = new StringBuilder();

        if (vmNameField.getText() == null || vmNameField.getText().isBlank()) {
            errors.append("• VM name is required\n");
        }
        if (resourceGroupCombo.getValue() == null || resourceGroupCombo.getValue().isBlank()) {
            errors.append("• Resource group is required\n");
        }
        if (adminUsernameField.getText() == null || adminUsernameField.getText().isBlank()) {
            errors.append("• Admin username is required\n");
        }

        if (passwordRadio.isSelected()) {
            if (passwordField.getText() == null || passwordField.getText().length() < 12) {
                errors.append("• Password must be at least 12 characters\n");
            } else if (!passwordField.getText().equals(confirmPasswordField.getText())) {
                errors.append("• Passwords do not match\n");
            }
        } else {
            if (sshPublicKeyArea.getText() == null || sshPublicKeyArea.getText().isBlank()) {
                errors.append("• SSH public key is required\n");
            }
        }

        return errors.isEmpty() ? null : errors.toString();
    }

    // ==================== Build Config ====================

    private ServerCreationConfig buildConfig() {
        ServerCreationConfig config = ServerCreationConfig.builder()
                .withName(vmNameField.getText().trim())
                .withResourceGroup(resourceGroupCombo.getValue().trim())
                .withRegion(regionCombo.getValue())
                .withInstanceType(vmSizeCombo.getValue())
                .withImageId(resolveImageId(osImageCombo.getValue()))
                .withRootVolumeType(osDiskTypeCombo.getValue())
                .withAdminUsername(adminUsernameField.getText().trim())
                .withProvider(CloudAccount.Provider.AZURE);

        if (passwordRadio.isSelected()) {
            config.setAdminPassword(passwordField.getText());
        } else {
            config.setSshPublicKey(sshPublicKeyArea.getText().trim());
        }

        return config;
    }

    private String resolveImageId(String displayName) {
        if (displayName == null) return "Canonical:0001-com-ubuntu-server-jammy:22_04-lts:latest";
        return switch (displayName) {
            case "Ubuntu 22.04 LTS" -> "Canonical:0001-com-ubuntu-server-jammy:22_04-lts:latest";
            case "Ubuntu 24.04 LTS" -> "Canonical:ubuntu-24_04-lts:server:latest";
            case "Debian 12" -> "Debian:debian-12:12:latest";
            case "CentOS Stream 9" -> "OpenLogic:CentOS-Stream:9:latest";
            case "RHEL 9" -> "RedHat:RHEL:9-lvm:latest";
            case "AlmaLinux 9" -> "almalinux:almalinux:9:latest";
            case "Rocky Linux 9" -> "erockyenterprisesoftwarefoundationinc1653071250513:rockylinux-9:rockylinux-9:latest";
            default -> displayName;
        };
    }
}
