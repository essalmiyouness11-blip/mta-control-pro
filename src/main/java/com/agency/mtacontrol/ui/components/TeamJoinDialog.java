package com.agency.mtacontrol.ui.components;
import com.agency.mtacontrol.ui.theme.AppTheme;

import com.agency.mtacontrol.model.TeamSyncConfig;
import com.agency.mtacontrol.service.sync.S3SyncService;
import com.agency.mtacontrol.service.sync.SyncResult;
import com.agency.mtacontrol.service.sync.TeamSyncConfigStore;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import com.agency.mtacontrol.service.ThreadPoolManager;

/**
 * Dialog for team members to join a shared vault by pasting a Team Join Code.
 * Downloads vault files from S3 and saves the sync configuration locally.
 */
public class TeamJoinDialog extends BaseDialog<TeamSyncConfig> {

    private static final Logger log = LoggerFactory.getLogger(TeamJoinDialog.class);

    private final Path appDataDir;
    private final TeamSyncConfigStore configStore;

    private TextArea joinCodeArea;
    private PasswordField passphraseField;
    private VBox passphraseBox;
    private Label statusLabel;
    private ProgressIndicator progressIndicator;
    private Button joinButton;
    private Button cancelButton;

    public TeamJoinDialog(Path appDataDir, TeamSyncConfigStore configStore) {
        super("Join Team", FontAwesomeSolid.USERS, DialogType.INFO);
        this.appDataDir = appDataDir;
        this.configStore = configStore;

        setHeaderDescription("Paste the Team Join Code provided by your administrator to connect to a shared vault.");
        buildContent();
        setDialogSizeConstraints(400, 500, 600, 350, 420, 500);

        setResultConverter(buttonType -> null);
    }

    private void buildContent() {
        // Join code text area
        Label codeLabel = createFieldLabel("Team Join Code");
        joinCodeArea = createStyledTextArea("Paste your team join code here...", 4);
        joinCodeArea.setWrapText(true);

        // Detect encrypted codes
        joinCodeArea.textProperty().addListener((obs, oldVal, newVal) -> {
            boolean encrypted = newVal != null && newVal.trim().startsWith("ENC:");
            passphraseBox.setVisible(encrypted);
            passphraseBox.setManaged(encrypted);
        });

        // Passphrase field (hidden by default)
        passphraseBox = new VBox(4);
        passphraseBox.setVisible(false);
        passphraseBox.setManaged(false);
        Label passphraseLabel = createFieldLabel("Passphrase");
        passphraseField = new PasswordField();
        passphraseField.setPromptText("Enter the passphrase for this join code");
        passphraseField.setStyle("-fx-font-size: 13px; -fx-padding: 8 12; " +
                "-fx-background-color: " + AppTheme.surface() + "; -fx-border-color: " + COLOR_BORDER + "; " +
                "-fx-border-radius: 4; -fx-background-radius: 4;");
        passphraseField.setPrefHeight(36);
        passphraseBox.getChildren().addAll(passphraseLabel, passphraseField);

        // Info box
        HBox infoBox = createInfoBox(
                "Your administrator will also share the vault password separately. " +
                "You'll need it to sign in after joining.",
                DialogType.INFO
        );

        // Status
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

        addContent(codeLabel, joinCodeArea, passphraseBox, infoBox, statusBox);

        // Footer buttons
        cancelButton = new Button("Cancel");
        styleSecondaryButton(cancelButton);
        cancelButton.setOnAction(e -> {
            setResult(null);
            close();
        });

        joinButton = new Button("Join Team");
        stylePrimaryButton(joinButton);
        joinButton.setOnAction(e -> handleJoin());

        setFooterButtons(cancelButton, joinButton);
    }

    private void handleJoin() {
        String code = joinCodeArea.getText();
        if (code == null || code.trim().isEmpty()) {
            showStatus("Please paste a team join code.", true);
            return;
        }

        setJoining(true);
        showStatus("Decoding join code...", false);

        CompletableFuture.runAsync(() -> {
            try {
                // Parse join code
                TeamSyncConfig config;
                if (code.trim().startsWith("ENC:")) {
                    String passphrase = passphraseField.getText();
                    if (passphrase == null || passphrase.isEmpty()) {
                        Platform.runLater(() -> {
                            showStatus("This code is encrypted. Please enter the passphrase.", true);
                            setJoining(false);
                        });
                        return;
                    }
                    config = S3SyncService.parseJoinCode(code.trim(), passphrase);
                } else {
                    config = S3SyncService.parseJoinCode(code.trim());
                }

                Platform.runLater(() -> showStatus("Connecting to S3...", false));

                // Initialize S3 client and test connection
                S3SyncService syncService = new S3SyncService(appDataDir, configStore);
                syncService.initialize(config);

                if (!syncService.testConnection()) {
                    syncService.shutdown();
                    Platform.runLater(() -> {
                        showStatus("Cannot connect to S3. Check the join code or network.", true);
                        setJoining(false);
                    });
                    return;
                }

                Platform.runLater(() -> showStatus("Downloading vault...", false));

                // Pull vault files
                SyncResult vaultResult = syncService.pullVault();
                if (!vaultResult.isSuccess()) {
                    syncService.shutdown();
                    Platform.runLater(() -> {
                        showStatus("Failed to download vault: " + vaultResult.message(), true);
                        setJoining(false);
                    });
                    return;
                }

                Platform.runLater(() -> showStatus("Downloading user data...", false));

                SyncResult usersResult = syncService.pullUsersVault();
                if (!usersResult.isSuccess()) {
                    syncService.shutdown();
                    Platform.runLater(() -> {
                        showStatus("Failed to download users: " + usersResult.message(), true);
                        setJoining(false);
                    });
                    return;
                }

                // Save config
                configStore.save(config);
                syncService.shutdown();

                log.info("Successfully joined team: {}", config.getTeamId());

                Platform.runLater(() -> {
                    setJoining(false);
                    setResult(config);
                    close();
                });

            } catch (IllegalArgumentException e) {
                Platform.runLater(() -> {
                    showStatus("Invalid join code: " + e.getMessage(), true);
                    setJoining(false);
                });
            } catch (Exception e) {
                log.error("Failed to join team", e);
                Platform.runLater(() -> {
                    showStatus("Join failed: " + e.getMessage(), true);
                    setJoining(false);
                });
            }
        }, ThreadPoolManager.get().ioPool(), ThreadPoolManager.get().ioPool(), ThreadPoolManager.get().ioPool())
    }

    private void showStatus(String message, boolean isError) {
        statusLabel.setText(message);
        statusLabel.setStyle("-fx-font-size: 12px; -fx-text-fill: " +
                (isError ? COLOR_DANGER : COLOR_TEXT_SUBTLE) + ";");
        statusLabel.setVisible(true);
    }

    private void setJoining(boolean joining) {
        progressIndicator.setVisible(joining);
        joinButton.setDisable(joining);
        joinCodeArea.setDisable(joining);
        passphraseField.setDisable(joining);
    }
}
