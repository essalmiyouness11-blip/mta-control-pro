package com.agency.mtacontrol.ui.components;
import com.agency.mtacontrol.ui.theme.AppTheme;
import com.agency.mtacontrol.service.ThreadPoolManager;

import com.agency.mtacontrol.model.TeamSyncConfig;
import com.agency.mtacontrol.security.UserService;
import com.agency.mtacontrol.security.VaultService;
import com.agency.mtacontrol.service.sync.S3SyncService;
import com.agency.mtacontrol.service.sync.SyncResult;
import com.agency.mtacontrol.service.sync.TeamSyncConfigStore;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.*;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.agency.mtacontrol.service.ThreadPoolManager;

import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import com.agency.mtacontrol.service.ThreadPoolManager;

/**
 * Admin dialog for configuring S3-based team vault synchronization.
 * Allows setting up the S3 bucket, initializing the remote, and generating join codes.
 */
public class TeamSyncSetupDialog extends BaseDialog<TeamSyncConfig> {

    private static final Logger log = LoggerFactory.getLogger(TeamSyncSetupDialog.class);

    private final VaultService vaultService;
    private final UserService userService;
    private final Path appDataDir;
    private final TeamSyncConfigStore configStore;

    private TextField bucketField;
    private ComboBox<String> regionCombo;
    private TextField accessKeyField;
    private PasswordField secretKeyField;
    private Label statusLabel;
    private ProgressIndicator progressIndicator;
    private Button testButton;
    private Button initButton;
    private Button generateCodeButton;
    private TextArea joinCodeArea;

    private S3SyncService syncService;
    private TeamSyncConfig resultConfig;

    public TeamSyncSetupDialog(VaultService vaultService, UserService userService,
                                Path appDataDir, TeamSyncConfigStore configStore) {
        super("Set Up Team Sync", FontAwesomeSolid.CLOUD_UPLOAD_ALT, DialogType.INFO);
        this.vaultService = vaultService;
        this.userService = userService;
        this.appDataDir = appDataDir;
        this.configStore = configStore;

        setHeaderDescription("Configure an S3 bucket to share your vault with team members.");
        buildContent();
        wrapContentInScrollPane();
        setDialogSizeConstraints(450, 540, 640, 500, 620, 750);

        setResultConverter(buttonType -> resultConfig);
    }

    private void buildContent() {
        // S3 Configuration section
        Label configSection = createSectionHeader("S3 Configuration");

        bucketField = createStyledTextField("my-team-vault-bucket");
        regionCombo = createStyledComboBox();
        regionCombo.getItems().addAll(
                "us-east-1", "us-east-2", "us-west-1", "us-west-2",
                "eu-west-1", "eu-west-2", "eu-west-3", "eu-central-1",
                "ap-southeast-1", "ap-southeast-2", "ap-northeast-1",
                "sa-east-1", "ca-central-1", "me-south-1", "af-south-1"
        );
        regionCombo.setValue("eu-west-1");

        addContent(
                configSection,
                createFormRow("S3 Bucket", bucketField),
                createFormRow("Region", regionCombo)
        );

        // IAM Credentials section
        Label credSection = createSectionHeader("IAM Credentials");
        Label credInfo = new Label("Create an IAM user with S3-only access to this bucket. See the IAM policy template.");
        credInfo.setWrapText(true);
        credInfo.setStyle("-fx-font-size: 12px; -fx-text-fill: " + COLOR_TEXT_SUBTLE + ";");

        accessKeyField = createStyledTextField("AKIA...");
        secretKeyField = new PasswordField();
        secretKeyField.setPromptText("Secret access key");
        secretKeyField.setStyle("-fx-font-size: 13px; -fx-padding: 8 12; " +
                "-fx-background-color: " + AppTheme.surface() + "; -fx-border-color: " + COLOR_BORDER + "; " +
                "-fx-border-radius: 4; -fx-background-radius: 4;");
        secretKeyField.setPrefHeight(36);

        addContent(
                createSeparator(),
                credSection, credInfo,
                createFormRow("Access Key ID", accessKeyField),
                createFormRow("Secret Key", secretKeyField)
        );

        // Status and progress
        statusLabel = new Label();
        statusLabel.setWrapText(true);
        statusLabel.setStyle("-fx-font-size: 12px;");
        statusLabel.setVisible(false);

        progressIndicator = new ProgressIndicator();
        progressIndicator.setMaxSize(20, 20);
        progressIndicator.setVisible(false);

        HBox statusBox = new HBox(8);
        statusBox.setAlignment(Pos.CENTER_LEFT);
        statusBox.getChildren().addAll(progressIndicator, statusLabel);

        addContent(createSeparator(), statusBox);

        // Join code output area (hidden until generated)
        Label codeSection = createSectionHeader("Team Join Code");
        codeSection.setVisible(false);
        codeSection.setManaged(false);

        joinCodeArea = createStyledTextArea("", 3);
        joinCodeArea.setEditable(false);
        joinCodeArea.setVisible(false);
        joinCodeArea.setManaged(false);

        Button copyButton = new Button("Copy to Clipboard");
        styleSecondaryButton(copyButton);
        copyButton.setVisible(false);
        copyButton.setManaged(false);
        copyButton.setOnAction(e -> {
            ClipboardContent content = new ClipboardContent();
            content.putString(joinCodeArea.getText());
            Clipboard.getSystemClipboard().setContent(content);
            showStatus("Join code copied to clipboard!", false);
        });

        addContent(codeSection, joinCodeArea, copyButton);

        // Footer buttons
        Button cancelBtn = new Button("Cancel");
        styleSecondaryButton(cancelBtn);
        cancelBtn.setOnAction(e -> {
            if (syncService != null) syncService.shutdown();
            setResult(null);
            close();
        });

        testButton = new Button("Test Connection");
        styleSecondaryButton(testButton);
        testButton.setOnAction(e -> handleTestConnection());

        initButton = new Button("Initialize & Push");
        stylePrimaryButton(initButton);
        initButton.setDisable(true);
        initButton.setOnAction(e -> handleInitialize());

        generateCodeButton = new Button("Generate Join Code");
        styleSuccessButton(generateCodeButton);
        generateCodeButton.setDisable(true);
        generateCodeButton.setOnAction(e -> {
            String code = S3SyncService.generateJoinCode(resultConfig);
            joinCodeArea.setText(code);

            // Show code UI
            for (var node : contentContainer.getChildren()) {
                if (node == codeSection || node == joinCodeArea || node == copyButton) {
                    node.setVisible(true);
                    node.setManaged(true);
                }
            }
            codeSection.setVisible(true);
            codeSection.setManaged(true);
            joinCodeArea.setVisible(true);
            joinCodeArea.setManaged(true);
            copyButton.setVisible(true);
            copyButton.setManaged(true);
        });

        setFooterButtons(cancelBtn, testButton, initButton, generateCodeButton);
    }

    private void handleTestConnection() {
        if (!validateFields()) return;

        setWorking(true);
        showStatus("Testing connection...", false);

        TeamSyncConfig config = buildConfig();

        CompletableFuture.runAsync(() -> {
            try {
                if (syncService != null) syncService.shutdown();
                syncService = new S3SyncService(appDataDir, configStore);
                syncService.initialize(config);

                boolean connected = syncService.testConnection();

                Platform.runLater(() -> {
                    setWorking(false);
                    if (connected) {
                        showStatus("Connection successful!", false);
                        initButton.setDisable(false);
                    } else {
                        showStatus("Connection failed. Check bucket name, region, and credentials.", true);
                        initButton.setDisable(true);
                    }
                });
            } catch (Exception e) {
                Platform.runLater(() -> {
                    setWorking(false);
                    showStatus("Connection error: " + e.getMessage(), true);
                });
            }
        }, ThreadPoolManager.get().ioPool(), ThreadPoolManager.get().ioPool(), ThreadPoolManager.get().ioPool())
    }

    private void handleInitialize() {
        setWorking(true);
        showStatus("Pushing vault to S3...", false);

        String username = com.agency.mtacontrol.security.UserSession.getInstance().getUsername();

        CompletableFuture.runAsync(() -> {
            try {
                byte[] vaultBytes = vaultService.getEncryptedVaultBytes();
                byte[] usersBytes = userService.getEncryptedUsersVaultBytes();

                SyncResult result = syncService.initializeRemote(vaultBytes, usersBytes,
                        username != null ? username : "admin");

                Platform.runLater(() -> {
                    setWorking(false);
                    if (result.outcome() == SyncResult.SyncOutcome.SUCCESS) {
                        resultConfig = buildConfig();
                        resultConfig.setEnabled(true);
                        resultConfig.setLastSyncedVaultETag(syncService.getConfig().getLastSyncedVaultETag());
                        resultConfig.setLastSyncedUsersETag(syncService.getConfig().getLastSyncedUsersETag());
                        resultConfig.setLastSyncAt(syncService.getConfig().getLastSyncAt());
                        resultConfig.setLastSyncedBy(syncService.getConfig().getLastSyncedBy());

                        showStatus("Remote initialized successfully! Generate a join code to share with your team.", false);
                        generateCodeButton.setDisable(false);
                        initButton.setDisable(true);
                    } else {
                        showStatus("Initialization failed: " + result.message(), true);
                    }
                });
            } catch (Exception e) {
                log.error("Failed to initialize remote", e);
                Platform.runLater(() -> {
                    setWorking(false);
                    showStatus("Error: " + e.getMessage(), true);
                });
            }
        }, ThreadPoolManager.get().ioPool(), ThreadPoolManager.get().ioPool(), ThreadPoolManager.get().ioPool())
    }

    private TeamSyncConfig buildConfig() {
        TeamSyncConfig config = new TeamSyncConfig();
        config.setBucket(bucketField.getText().trim());
        config.setRegion(regionCombo.getValue());
        config.setAccessKeyId(accessKeyField.getText().trim());
        config.setSecretAccessKey(secretKeyField.getText().trim());
        config.setTeamId(UUID.randomUUID().toString());
        config.setPrefix("teams/" + config.getTeamId());
        config.setVersion(1);
        config.setEnabled(true);
        return config;
    }

    private boolean validateFields() {
        if (bucketField.getText().trim().isEmpty()) {
            showStatus("Please enter an S3 bucket name.", true);
            return false;
        }
        if (accessKeyField.getText().trim().isEmpty()) {
            showStatus("Please enter an IAM access key ID.", true);
            return false;
        }
        if (secretKeyField.getText().trim().isEmpty()) {
            showStatus("Please enter an IAM secret access key.", true);
            return false;
        }
        return true;
    }

    private void showStatus(String message, boolean isError) {
        statusLabel.setText(message);
        statusLabel.setStyle("-fx-font-size: 12px; -fx-text-fill: " +
                (isError ? COLOR_DANGER : COLOR_SUCCESS) + ";");
        statusLabel.setVisible(true);
    }

    private void setWorking(boolean working) {
        progressIndicator.setVisible(working);
        testButton.setDisable(working);
        initButton.setDisable(working);
        bucketField.setDisable(working);
        regionCombo.setDisable(working);
        accessKeyField.setDisable(working);
        secretKeyField.setDisable(working);
    }
}
