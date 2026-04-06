package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.service.cloud.AWSClientFactory;
import com.agency.mtacontrol.service.cloud.common.ServerCreationConfig;
import com.agency.mtacontrol.service.cloud.common.ServerCreationConfig.PurchaseType;
import com.agency.mtacontrol.service.cloud.CloudAccount;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.services.ec2.Ec2Client;
import software.amazon.awssdk.services.ec2.model.*;

import java.util.ArrayList;
import java.util.List;
import com.agency.mtacontrol.service.ThreadPoolManager;

/**
 * Dialog for launching new EC2 instances (On-Demand or Spot).
 */
public class LaunchEC2InstanceDialog extends BaseDialog<ServerCreationConfig> {

    private static final Logger log = LoggerFactory.getLogger(LaunchEC2InstanceDialog.class);

    // Form fields
    private TextField nameField;
    private Spinner<Integer> countSpinner;
    private RadioButton onDemandRadio;
    private RadioButton spotRadio;
    private TextField spotMaxPriceField;
    private HBox spotPriceRow;
    private TextField amiField;
    private ComboBox<String> instanceTypeCombo;
    private ComboBox<String> keyPairCombo;
    private ComboBox<String> securityGroupCombo;
    private ComboBox<String> subnetCombo;
    private CheckBox publicIpCheck;
    private Spinner<Integer> volumeSizeSpinner;
    private ComboBox<String> volumeTypeCombo;

    // Data maps for ID resolution
    private final List<String[]> securityGroupData = new ArrayList<>(); // [id, name]
    private final List<String[]> subnetData = new ArrayList<>(); // [id, name/cidr]

    private final AWSClientFactory clientFactory;

    public LaunchEC2InstanceDialog(AWSClientFactory clientFactory) {
        super("Launch EC2 Instance", FontAwesomeSolid.ROCKET, DialogType.DEFAULT);
        this.clientFactory = clientFactory;

        setHeaderDescription("Create On-Demand or Spot instances in your AWS account");

        buildContent();
        configureButtons();
        loadAwsResources();

        getDialogPane().setPrefWidth(580);
        getDialogPane().setPrefHeight(680);
    }

    private void buildContent() {
        ScrollPane scrollPane = new ScrollPane();
        scrollPane.setFitToWidth(true);
        scrollPane.setStyle("-fx-background-color: transparent; -fx-background: transparent;");

        VBox form = new VBox(16);
        form.setPadding(new Insets(4));

        form.getChildren().addAll(
                buildInstanceSettingsCard(),
                buildImageTypeCard(),
                buildNetworkCard(),
                buildStorageCard()
        );

        scrollPane.setContent(form);
        contentContainer.getChildren().add(scrollPane);
        VBox.setVgrow(scrollPane, Priority.ALWAYS);
    }

    // ==================== Instance Settings Card ====================

    private VBox buildInstanceSettingsCard() {
        VBox card = createSettingsCard("Instance Settings", FontAwesomeSolid.SERVER, COLOR_PRIMARY);

        nameField = createStyledTextField("my-mail-server");
        card.getChildren().add(createFormRow("Instance Name", nameField));

        // Count spinner
        countSpinner = new Spinner<>(1, 20, 1);
        countSpinner.setEditable(true);
        countSpinner.setPrefWidth(100);
        countSpinner.setStyle("-fx-font-size: 13px;");
        card.getChildren().add(createFormRow("Instance Count", countSpinner));

        // Purchase type radios
        ToggleGroup purchaseGroup = new ToggleGroup();
        onDemandRadio = new RadioButton("On-Demand");
        onDemandRadio.setToggleGroup(purchaseGroup);
        onDemandRadio.setSelected(true);
        onDemandRadio.setStyle("-fx-font-size: 13px; -fx-text-fill: " + COLOR_TEXT + ";");

        spotRadio = new RadioButton("Spot");
        spotRadio.setToggleGroup(purchaseGroup);
        spotRadio.setStyle("-fx-font-size: 13px; -fx-text-fill: " + COLOR_TEXT + ";");

        HBox radioBox = new HBox(20, onDemandRadio, spotRadio);
        radioBox.setAlignment(Pos.CENTER_LEFT);
        card.getChildren().add(createFormRow("Purchase Type", radioBox));

        // Spot max price (hidden by default)
        spotMaxPriceField = createStyledTextField("e.g., 0.05 (leave empty for market price)");
        spotPriceRow = createFormRow("Max Price ($/hr)", spotMaxPriceField);
        spotPriceRow.setVisible(false);
        spotPriceRow.setManaged(false);
        card.getChildren().add(spotPriceRow);

        // Toggle spot price visibility
        purchaseGroup.selectedToggleProperty().addListener((obs, oldVal, newVal) -> {
            boolean isSpot = newVal == spotRadio;
            spotPriceRow.setVisible(isSpot);
            spotPriceRow.setManaged(isSpot);
        });

        return card;
    }

    // ==================== Image & Type Card ====================

    private VBox buildImageTypeCard() {
        VBox card = createSettingsCard("Image & Type", FontAwesomeSolid.MICROCHIP, "#FF9900");

        amiField = createStyledTextField("ami-0abcdef1234567890");
        card.getChildren().add(createFormRow("AMI ID", amiField));

        instanceTypeCombo = createStyledComboBox();
        instanceTypeCombo.setEditable(true);
        instanceTypeCombo.setItems(FXCollections.observableArrayList(
                // General Purpose
                "t2.micro", "t2.small", "t2.medium", "t2.large", "t2.xlarge",
                "t3.micro", "t3.small", "t3.medium", "t3.large", "t3.xlarge",
                "t3a.micro", "t3a.small", "t3a.medium", "t3a.large",
                // Compute Optimized
                "c5.large", "c5.xlarge", "c5.2xlarge", "c5.4xlarge",
                "c6i.large", "c6i.xlarge", "c6i.2xlarge",
                // Memory Optimized
                "r5.large", "r5.xlarge", "r5.2xlarge",
                "r6i.large", "r6i.xlarge",
                // General Purpose (M)
                "m5.large", "m5.xlarge", "m5.2xlarge",
                "m6i.large", "m6i.xlarge", "m6i.2xlarge"
        ));
        instanceTypeCombo.setValue("t3.medium");
        card.getChildren().add(createFormRow("Instance Type", instanceTypeCombo));

        return card;
    }

    // ==================== Network & Security Card ====================

    private VBox buildNetworkCard() {
        VBox card = createSettingsCard("Network & Security", FontAwesomeSolid.SHIELD_ALT, COLOR_SUCCESS);

        keyPairCombo = createStyledComboBox();
        keyPairCombo.setPromptText("Loading...");
        card.getChildren().add(createFormRow("Key Pair", keyPairCombo));

        securityGroupCombo = createStyledComboBox();
        securityGroupCombo.setPromptText("Loading...");
        card.getChildren().add(createFormRow("Security Group", securityGroupCombo));

        subnetCombo = createStyledComboBox();
        subnetCombo.setPromptText("Loading...");
        card.getChildren().add(createFormRow("Subnet", subnetCombo));

        publicIpCheck = createStyledCheckBox("Assign Public IP Address");
        publicIpCheck.setSelected(true);
        HBox checkRow = new HBox(publicIpCheck);
        checkRow.setPadding(new Insets(0, 0, 0, 152));
        card.getChildren().add(checkRow);

        return card;
    }

    // ==================== Storage Card ====================

    private VBox buildStorageCard() {
        VBox card = createSettingsCard("Storage", FontAwesomeSolid.HDD, "#6554C0");

        volumeSizeSpinner = new Spinner<>(8, 16384, 30, 10);
        volumeSizeSpinner.setEditable(true);
        volumeSizeSpinner.setPrefWidth(120);
        volumeSizeSpinner.setStyle("-fx-font-size: 13px;");

        HBox sizeBox = new HBox(8, volumeSizeSpinner, new Label("GB"));
        sizeBox.setAlignment(Pos.CENTER_LEFT);
        ((Label) sizeBox.getChildren().get(1)).setStyle("-fx-font-size: 13px; -fx-text-fill: " + COLOR_TEXT_SUBTLE + ";");
        card.getChildren().add(createFormRow("Root Volume", sizeBox));

        volumeTypeCombo = createStyledComboBox();
        volumeTypeCombo.setItems(FXCollections.observableArrayList("gp3", "gp2", "io1", "io2", "st1", "sc1"));
        volumeTypeCombo.setValue("gp3");
        card.getChildren().add(createFormRow("Volume Type", volumeTypeCombo));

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

    // ==================== AWS Resource Loading ====================

    private void loadAwsResources() {
        Thread loader = ThreadPoolManager.get().ioPool().submit(() -> {
            try { Ec2Client ec2 = clientFactory.createEc2Client();
                // Key pairs
                List<String> keyPairs = new ArrayList<>();
                try {
                    DescribeKeyPairsResponse kpResp = ec2.describeKeyPairs();
                    for (KeyPairInfo kp : kpResp.keyPairs()) {
                        keyPairs.add(kp.keyName());
                    }
                } catch (Exception e) {
                    log.warn("Failed to load key pairs: {}", e.getMessage());
                }

                // Security groups
                List<String> sgDisplay = new ArrayList<>();
                try {
                    DescribeSecurityGroupsResponse sgResp = ec2.describeSecurityGroups();
                    for (SecurityGroup sg : sgResp.securityGroups()) {
                        String name = sg.groupName() != null ? sg.groupName() : sg.groupId();
                        securityGroupData.add(new String[]{sg.groupId(), name});
                        sgDisplay.add(name + " (" + sg.groupId() + ")");
                    }
                } catch (Exception e) {
                    log.warn("Failed to load security groups: {}", e.getMessage());
                }

                // Subnets
                List<String> subnetDisplay = new ArrayList<>();
                try {
                    DescribeSubnetsResponse subResp = ec2.describeSubnets();
                    for (Subnet sub : subResp.subnets()) {
                        String nameTag = sub.tags().stream()
                                .filter(t -> "Name".equals(t.key()))
                                .map(Tag::value).findFirst().orElse(sub.subnetId());
                        subnetData.add(new String[]{sub.subnetId(), nameTag});
                        subnetDisplay.add(nameTag + " (" + sub.cidrBlock() + " / " + sub.availabilityZone() + ")");
                    }
                } catch (Exception e) {
                    log.warn("Failed to load subnets: {}", e.getMessage());
                }

                Platform.runLater(() -> {
                    keyPairCombo.setItems(FXCollections.observableArrayList(keyPairs));
                    keyPairCombo.setPromptText(keyPairs.isEmpty() ? "No key pairs found" : "Select key pair");
                    if (!keyPairs.isEmpty()) keyPairCombo.setValue(keyPairs.get(0));

                    securityGroupCombo.setItems(FXCollections.observableArrayList(sgDisplay));
                    securityGroupCombo.setPromptText(sgDisplay.isEmpty() ? "No security groups" : "Select security group");

                    subnetCombo.setItems(FXCollections.observableArrayList(subnetDisplay));
                    subnetCombo.setPromptText(subnetDisplay.isEmpty() ? "No subnets" : "Select subnet");
                });

            } catch (Exception e) {
                log.error("Failed to load AWS resources for launch dialog", e);
                Platform.runLater(() -> {
                    keyPairCombo.setPromptText("Failed to load");
                    securityGroupCombo.setPromptText("Failed to load");
                    subnetCombo.setPromptText("Failed to load");
                });
            }
        }, "ec2-resource-loader");
        loader.setDaemon(true);
    }

    // ==================== Button Configuration ====================

    private void configureButtons() {
        ButtonType launchType = new ButtonType("Launch Instance(s)", ButtonBar.ButtonData.OK_DONE);
        ButtonType cancelType = new ButtonType("Cancel", ButtonBar.ButtonData.CANCEL_CLOSE);
        getDialogPane().getButtonTypes().addAll(cancelType, launchType);

        Button launchBtn = (Button) getDialogPane().lookupButton(launchType);
        stylePrimaryButton(launchBtn);
        FontIcon rocketIcon = new FontIcon(FontAwesomeSolid.ROCKET);
        rocketIcon.setIconSize(13);
        rocketIcon.setIconColor(javafx.scene.paint.Color.WHITE);
        launchBtn.setGraphic(rocketIcon);

        Button cancelBtn = (Button) getDialogPane().lookupButton(cancelType);
        styleSecondaryButton(cancelBtn);

        // Validation on launch
        launchBtn.addEventFilter(javafx.event.ActionEvent.ACTION, event -> {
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
            if (buttonType == launchType) {
                return buildConfig();
            }
            return null;
        });
    }

    // ==================== Validation ====================

    private String validateForm() {
        StringBuilder errors = new StringBuilder();
        if (nameField.getText() == null || nameField.getText().isBlank()) {
            errors.append("• Instance name is required\n");
        }
        if (amiField.getText() == null || amiField.getText().isBlank()) {
            errors.append("• AMI ID is required\n");
        }
        if (instanceTypeCombo.getValue() == null || instanceTypeCombo.getValue().isBlank()) {
            errors.append("• Instance type is required\n");
        }
        if (spotRadio.isSelected() && spotMaxPriceField.getText() != null && !spotMaxPriceField.getText().isBlank()) {
            try {
                double price = Double.parseDouble(spotMaxPriceField.getText());
                if (price <= 0) errors.append("• Spot max price must be positive\n");
            } catch (NumberFormatException e) {
                errors.append("• Spot max price must be a valid number\n");
            }
        }
        return errors.isEmpty() ? null : errors.toString();
    }

    // ==================== Build Config ====================

    private ServerCreationConfig buildConfig() {
        ServerCreationConfig config = ServerCreationConfig.builder()
                .withName(nameField.getText().trim())
                .withImageId(amiField.getText().trim())
                .withInstanceType(instanceTypeCombo.getValue())
                .withInstanceCount(countSpinner.getValue())
                .withPurchaseType(spotRadio.isSelected() ? PurchaseType.SPOT : PurchaseType.ON_DEMAND)
                .withAssignPublicIp(publicIpCheck.isSelected())
                .withRootVolumeSizeGb(volumeSizeSpinner.getValue())
                .withRootVolumeType(volumeTypeCombo.getValue())
                .withProvider(CloudAccount.Provider.AWS);

        if (spotRadio.isSelected() && spotMaxPriceField.getText() != null && !spotMaxPriceField.getText().isBlank()) {
            config.setSpotMaxPrice(spotMaxPriceField.getText().trim());
        }

        if (keyPairCombo.getValue() != null) {
            config.setKeyPairName(keyPairCombo.getValue());
        }

        // Resolve security group ID from display name
        int sgIdx = securityGroupCombo.getSelectionModel().getSelectedIndex();
        if (sgIdx >= 0 && sgIdx < securityGroupData.size()) {
            config.setSecurityGroupId(securityGroupData.get(sgIdx)[0]);
        }

        // Resolve subnet ID from display name
        int subIdx = subnetCombo.getSelectionModel().getSelectedIndex();
        if (subIdx >= 0 && subIdx < subnetData.size()) {
            config.setSubnetId(subnetData.get(subIdx)[0]);
        }

        return config;
    }
}
