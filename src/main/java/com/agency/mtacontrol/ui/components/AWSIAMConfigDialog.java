package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.service.cloud.AWSSessionManager;
import com.agency.mtacontrol.ui.components.DialogStyler;
import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.stage.Modality;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;
import software.amazon.awssdk.regions.Region;

import java.time.Duration;
import java.util.List;

/**
 * AWS IAM Role Configuration Dialog.
 * ADMIN ONLY - Configures the IAM role and MFA settings.
 *
 * This dialog sets up:
 * - IAM Role ARN to assume
 * - MFA device serial number
 * - External ID (optional, for extra security)
 * - Session duration
 * - Base credentials (AWS Profile for initial auth)
 */
public class AWSIAMConfigDialog extends Dialog<AWSSessionManager> {

    private final AWSSessionManager sessionManager;

    // UI Components
    private TextField roleArnField;
    private TextField mfaSerialField;
    private TextField externalIdField;
    private ComboBox<String> regionCombo;
    private ComboBox<String> profileCombo;
    private ComboBox<String> durationCombo;

    // Credential mode UI
    private ToggleGroup credentialModeGroup;
    private RadioButton profileModeRadio;
    private RadioButton vaultModeRadio;
    private VBox profileSection;
    private VBox vaultKeySection;
    private TextField accessKeyField;
    private PasswordField secretKeyField;

    // Pre-populated credential mode values
    private String initialCredentialMode = "profile";
    private String initialAccessKeyId;
    private String initialSecretAccessKey;

    // Available regions
    private static final List<String> REGIONS = List.of(
            "eu-west-1", "eu-west-2", "eu-west-3", "eu-central-1",
            "us-east-1", "us-east-2", "us-west-1", "us-west-2",
            "ap-southeast-1", "ap-southeast-2", "ap-northeast-1"
    );

    // Session durations
    private static final List<String> DURATIONS = List.of(
            "1 hour", "2 hours", "4 hours", "8 hours", "12 hours"
    );

    public AWSIAMConfigDialog(AWSSessionManager sessionManager, List<String> availableProfiles) {
        this.sessionManager = sessionManager;

        setTitle("AWS IAM Configuration");
        initModality(Modality.APPLICATION_MODAL);
        setHeaderText("Configure IAM Role & MFA (Admin Only)");

        buildUI(availableProfiles);
        loadCurrentConfig();

        DialogStyler.applyStandardStyling(this);
    }

    private void buildUI(List<String> profiles) {
        DialogPane dialogPane = getDialogPane();
        dialogPane.getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        dialogPane.setPrefWidth(600);

        VBox content = new VBox(16);
        content.setPadding(new Insets(16));

        // Admin warning
        content.getChildren().add(buildAdminWarning());

        // IAM Role Section
        content.getChildren().add(buildIAMRoleSection());

        // MFA Section
        content.getChildren().add(buildMFASection());

        // Base Credentials Section
        content.getChildren().add(buildBaseCredentialsSection(profiles));

        // Session Settings
        content.getChildren().add(buildSessionSettingsSection());

        // Help section
        content.getChildren().add(buildHelpSection());

        dialogPane.setContent(content);

        // Validation on OK button
        Button okButton = (Button) dialogPane.lookupButton(ButtonType.OK);
        okButton.addEventFilter(javafx.event.ActionEvent.ACTION, event -> {
            String validationError = validateConfiguration();
            if (validationError != null) {
                event.consume();  // Prevent dialog from closing
                showValidationError(validationError);
            }
        });

        // Result converter
        setResultConverter(buttonType -> {
            if (buttonType == ButtonType.OK) {
                applyConfiguration();
                return sessionManager;
            }
            return null;
        });
    }

    /**
     * Validates the configuration before saving.
     * @return null if valid, error message if invalid
     */
    private String validateConfiguration() {
        String roleArn = roleArnField.getText().trim();

        // Role ARN is required
        if (roleArn.isEmpty()) {
            return "IAM Role ARN is required.";
        }

        // Validate ARN format
        if (!roleArn.startsWith("arn:aws:iam::")) {
            return "Invalid ARN format. Must start with 'arn:aws:iam::'";
        }

        // Check it's a ROLE, not a USER
        if (roleArn.contains(":user/")) {
            return "You entered an IAM User ARN, not a Role ARN.\n\n" +
                   "You need to create an IAM Role and enter its ARN.\n" +
                   "Format: arn:aws:iam::ACCOUNT_ID:role/ROLE_NAME\n\n" +
                   "You entered: " + roleArn;
        }

        // Validate it's a role
        if (!roleArn.contains(":role/")) {
            return "Invalid IAM Role ARN format.\n\n" +
                   "Expected format: arn:aws:iam::ACCOUNT_ID:role/ROLE_NAME\n" +
                   "You entered: " + roleArn;
        }

        // Validate MFA Serial format if provided
        String mfaSerial = mfaSerialField.getText().trim();
        if (!mfaSerial.isEmpty()) {
            if (!mfaSerial.startsWith("arn:aws:iam::") || !mfaSerial.contains(":mfa/")) {
                return "Invalid MFA Serial Number format.\n\n" +
                       "Expected format: arn:aws:iam::ACCOUNT_ID:mfa/DEVICE_NAME\n" +
                       "You entered: " + mfaSerial;
            }
        }

        // Validate vault mode credentials
        if (vaultModeRadio.isSelected()) {
            String accessKey = accessKeyField.getText().trim();
            String secretKey = secretKeyField.getText();
            if (accessKey.isEmpty()) {
                return "Access Key ID is required when using vault credential mode.";
            }
            if (!accessKey.startsWith("AKIA") && !accessKey.startsWith("ASIA")) {
                return "Invalid Access Key ID format.\n" +
                       "AWS Access Key IDs start with 'AKIA' (long-term) or 'ASIA' (temporary).";
            }
            if (secretKey == null || secretKey.isEmpty()) {
                return "Secret Access Key is required when using vault credential mode.";
            }
        }

        return null;  // Valid
    }

    /**
     * Shows a validation error dialog.
     */
    private void showValidationError(String message) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.setTitle("Configuration Error");
        alert.setHeaderText("Invalid Configuration");
        alert.setContentText(message);
        alert.showAndWait();
    }

    private HBox buildAdminWarning() {
        HBox warning = new HBox(12);
        warning.setAlignment(Pos.CENTER_LEFT);
        warning.setStyle("-fx-background-color: " + AppTheme.WARNING_BG + "; -fx-padding: 12; -fx-background-radius: 4;");

        FontIcon icon = new FontIcon(FontAwesomeSolid.EXCLAMATION_TRIANGLE);
        icon.setIconSize(24);
        icon.setIconColor(Color.web("#856404"));

        VBox textBox = new VBox(4);
        Label titleLabel = new Label("Administrator Access Only");
        titleLabel.setStyle("-fx-font-weight: bold; -fx-text-fill: #856404;");

        Label descLabel = new Label(
                "This configuration is stored encrypted and accessible only to administrators. " +
                        "Operators will use MFA to start sessions but cannot modify these settings."
        );
        descLabel.setWrapText(true);
        descLabel.setStyle("-fx-text-fill: #856404;");

        textBox.getChildren().addAll(titleLabel, descLabel);
        HBox.setHgrow(textBox, Priority.ALWAYS);

        warning.getChildren().addAll(icon, textBox);
        return warning;
    }

    private VBox buildIAMRoleSection() {
        VBox section = new VBox(8);

        Label header = new Label("IAM Role Configuration");
        header.setStyle("-fx-font-weight: bold; -fx-font-size: 14px;");

        // Role ARN
        Label roleLabel = new Label("IAM Role ARN *");
        roleArnField = new TextField();
        roleArnField.setPromptText("arn:aws:iam::123456789012:role/MtaControlRole");
        roleArnField.setPrefWidth(500);

        Label roleHint = new Label("The IAM role that users will assume. Must have EC2 and STS permissions.");
        roleHint.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.NEUTRAL_DARK + ";");

        // External ID (optional)
        Label externalIdLabel = new Label("External ID (Optional)");
        externalIdField = new TextField();
        externalIdField.setPromptText("Optional external ID for additional security");
        externalIdField.setPrefWidth(500);

        Label externalIdHint = new Label("If set in the role trust policy, provide it here.");
        externalIdHint.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.NEUTRAL_DARK + ";");

        section.getChildren().addAll(
                header, roleLabel, roleArnField, roleHint,
                externalIdLabel, externalIdField, externalIdHint
        );
        return section;
    }

    private VBox buildMFASection() {
        VBox section = new VBox(8);

        Label header = new Label("MFA Configuration");
        header.setStyle("-fx-font-weight: bold; -fx-font-size: 14px;");

        // MFA Serial
        Label mfaLabel = new Label("MFA Device Serial Number");
        mfaSerialField = new TextField();
        mfaSerialField.setPromptText("arn:aws:iam::123456789012:mfa/admin-user");
        mfaSerialField.setPrefWidth(500);

        Label mfaHint = new Label(
                "ARN of the MFA device. Users will need to enter MFA code to start sessions. " +
                        "Leave empty to disable MFA (not recommended)."
        );
        mfaHint.setWrapText(true);
        mfaHint.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.NEUTRAL_DARK + ";");

        section.getChildren().addAll(header, mfaLabel, mfaSerialField, mfaHint);
        return section;
    }

    private VBox buildBaseCredentialsSection(List<String> profiles) {
        VBox section = new VBox(8);

        Label header = new Label("Base Credentials");
        header.setStyle("-fx-font-weight: bold; -fx-font-size: 14px;");

        Label desc = new Label(
                "Initial credentials used to assume the IAM role. " +
                        "Choose how to provide them:"
        );
        desc.setWrapText(true);
        desc.setStyle("-fx-font-size: 12px; -fx-text-fill: " + AppTheme.NEUTRAL_DARK + ";");

        // Credential mode toggle
        credentialModeGroup = new ToggleGroup();

        profileModeRadio = new RadioButton("AWS Profile (~/.aws/credentials)");
        profileModeRadio.setToggleGroup(credentialModeGroup);
        profileModeRadio.setSelected(true);

        vaultModeRadio = new RadioButton("Enter Keys — Stored in Encrypted Vault");
        vaultModeRadio.setToggleGroup(credentialModeGroup);

        HBox modeRow = new HBox(24, profileModeRadio, vaultModeRadio);
        modeRow.setPadding(new Insets(4, 0, 4, 0));

        // Profile section (shown when profile mode selected)
        profileSection = new VBox(4);
        Label profileLabel = new Label("AWS Profile");
        profileCombo = new ComboBox<>();
        profileCombo.getItems().addAll(profiles);
        profileCombo.setValue(profiles.isEmpty() ? "default" : profiles.get(0));
        profileCombo.setEditable(true);
        profileCombo.setPrefWidth(300);
        profileSection.getChildren().addAll(profileLabel, profileCombo);

        // Vault key section (shown when vault mode selected)
        vaultKeySection = new VBox(8);
        vaultKeySection.setVisible(false);
        vaultKeySection.setManaged(false);

        Label accessKeyLabel = new Label("Access Key ID");
        accessKeyField = new TextField();
        accessKeyField.setPromptText("AKIAIOSFODNN7EXAMPLE");
        accessKeyField.setPrefWidth(400);

        Label secretKeyLabel = new Label("Secret Access Key");
        secretKeyField = new PasswordField();
        secretKeyField.setPromptText("wJalrXUtnFEMI/K7MDENG/bPxRfiCYEXAMPLEKEY");
        secretKeyField.setPrefWidth(400);

        HBox securityNote = new HBox(8);
        securityNote.setAlignment(Pos.CENTER_LEFT);
        FontIcon lockIcon = new FontIcon(FontAwesomeSolid.LOCK);
        lockIcon.setIconSize(12);
        lockIcon.setIconColor(Color.web("#28a745"));
        Label securityLabel = new Label(
                "Keys are encrypted in the vault and passed to AWS SDK in memory only — never written to disk."
        );
        securityLabel.setWrapText(true);
        securityLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: #28a745;");
        securityNote.getChildren().addAll(lockIcon, securityLabel);

        vaultKeySection.getChildren().addAll(accessKeyLabel, accessKeyField, secretKeyLabel, secretKeyField, securityNote);

        // Toggle visibility based on mode
        credentialModeGroup.selectedToggleProperty().addListener((obs, oldVal, newVal) -> {
            boolean isProfile = newVal == profileModeRadio;
            profileSection.setVisible(isProfile);
            profileSection.setManaged(isProfile);
            vaultKeySection.setVisible(!isProfile);
            vaultKeySection.setManaged(!isProfile);
        });

        // Pre-select based on initial credential mode
        if ("vault".equals(initialCredentialMode)) {
            vaultModeRadio.setSelected(true);
            profileSection.setVisible(false);
            profileSection.setManaged(false);
            vaultKeySection.setVisible(true);
            vaultKeySection.setManaged(true);
            if (initialAccessKeyId != null) {
                accessKeyField.setText(initialAccessKeyId);
            }
            if (initialSecretAccessKey != null) {
                secretKeyField.setText(initialSecretAccessKey);
            }
        }

        section.getChildren().addAll(header, desc, modeRow, profileSection, vaultKeySection);
        return section;
    }

    private VBox buildSessionSettingsSection() {
        VBox section = new VBox(8);

        Label header = new Label("Session Settings");
        header.setStyle("-fx-font-weight: bold; -fx-font-size: 14px;");

        HBox row = new HBox(24);

        // Region
        VBox regionBox = new VBox(4);
        Label regionLabel = new Label("Default Region");
        regionCombo = new ComboBox<>();
        regionCombo.getItems().addAll(REGIONS);
        regionCombo.setValue("eu-west-1");
        regionCombo.setPrefWidth(150);
        regionBox.getChildren().addAll(regionLabel, regionCombo);

        // Duration
        VBox durationBox = new VBox(4);
        Label durationLabel = new Label("Session Duration");
        durationCombo = new ComboBox<>();
        durationCombo.getItems().addAll(DURATIONS);
        durationCombo.setValue("1 hour");
        durationCombo.setPrefWidth(150);
        durationBox.getChildren().addAll(durationLabel, durationCombo);

        row.getChildren().addAll(regionBox, durationBox);
        section.getChildren().addAll(header, row);
        return section;
    }

    private VBox buildHelpSection() {
        VBox section = new VBox(8);
        section.setStyle("-fx-background-color: #f0f8ff; -fx-padding: 12; -fx-background-radius: 4;");

        Label header = new Label("IAM Policy Requirements");
        header.setStyle("-fx-font-weight: bold;");

        Label desc = new Label(
                "The IAM role should have the following permissions:\n" +
                        "• ec2:Describe* - View instances and IPs\n" +
                        "• ec2:AllocateAddress, ec2:AssociateAddress - Manage Elastic IPs\n" +
                        "• ec2:ModifyAddressAttribute - Configure reverse DNS\n" +
                        "• sts:GetCallerIdentity - Verify session\n\n" +
                        "Trust policy should allow AssumeRole with MFA condition."
        );
        desc.setStyle("-fx-font-size: 12px; -fx-text-fill: " + AppTheme.BG_DARK + ";");
        desc.setWrapText(true);

        section.getChildren().addAll(header, desc);
        return section;
    }

    private void loadCurrentConfig() {
        if (sessionManager.isConfigured()) {
            if (sessionManager.getRoleArn() != null) {
                roleArnField.setText(sessionManager.getRoleArn());
            }
            if (sessionManager.getMfaSerialNumber() != null) {
                mfaSerialField.setText(sessionManager.getMfaSerialNumber());
            }
            if (sessionManager.getExternalId() != null) {
                externalIdField.setText(sessionManager.getExternalId());
            }
            regionCombo.setValue(sessionManager.getRegion().id());
            profileCombo.setValue(sessionManager.getAwsProfile());

            // Restore session duration
            long hours = sessionManager.getSessionDuration().toHours();
            if (hours >= 1 && hours <= 12) {
                durationCombo.setValue(hours == 1 ? "1 hour" : hours + " hours");
            }
        }
    }

    private void applyConfiguration() {
        String roleArn = roleArnField.getText().trim();
        String mfaSerial = mfaSerialField.getText().trim();
        String externalId = externalIdField.getText().trim();
        Region region = Region.of(regionCombo.getValue());
        Duration sessionDuration = parseDuration(durationCombo.getValue());

        // Configure session manager
        sessionManager.configure(roleArn,
                mfaSerial.isEmpty() ? null : mfaSerial,
                externalId.isEmpty() ? null : externalId,
                region);

        // Apply credential mode
        if (vaultModeRadio.isSelected()) {
            sessionManager.setBaseCredentialsFromKeys(
                    accessKeyField.getText().trim(),
                    secretKeyField.getText());
        } else {
            sessionManager.setBaseCredentialsFromProfile(profileCombo.getValue());
        }

        sessionManager.setSessionDuration(sessionDuration);
    }

    /**
     * Returns the selected credential mode ("profile" or "vault").
     */
    public String getCredentialMode() {
        return vaultModeRadio.isSelected() ? "vault" : "profile";
    }

    /**
     * Returns the access key ID (vault mode only).
     */
    public String getAccessKeyId() {
        return accessKeyField != null ? accessKeyField.getText().trim() : null;
    }

    /**
     * Returns the secret access key (vault mode only).
     */
    public String getSecretAccessKey() {
        return secretKeyField != null ? secretKeyField.getText() : null;
    }

    /**
     * Pre-populates the credential mode and keys from vault config.
     * Can be called after construction — updates the UI immediately.
     */
    public void setInitialCredentialMode(String mode, String accessKeyId, String secretAccessKey) {
        this.initialCredentialMode = mode != null ? mode : "profile";
        this.initialAccessKeyId = accessKeyId;
        this.initialSecretAccessKey = secretAccessKey;

        // If UI is already built, apply immediately
        if (vaultModeRadio != null && profileModeRadio != null) {
            if ("vault".equals(initialCredentialMode)) {
                vaultModeRadio.setSelected(true);
                if (accessKeyId != null && accessKeyField != null) {
                    accessKeyField.setText(accessKeyId);
                }
                if (secretAccessKey != null && secretKeyField != null) {
                    secretKeyField.setText(secretAccessKey);
                }
            } else {
                profileModeRadio.setSelected(true);
            }
        }
    }

    private Duration parseDuration(String durationStr) {
        return switch (durationStr) {
            case "1 hour" -> Duration.ofHours(1);
            case "2 hours" -> Duration.ofHours(2);
            case "4 hours" -> Duration.ofHours(4);
            case "8 hours" -> Duration.ofHours(8);
            case "12 hours" -> Duration.ofHours(12);
            default -> Duration.ofHours(1);
        };
    }
}
