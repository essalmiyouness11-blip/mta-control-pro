package com.agency.mtacontrol.ui.components;
import com.agency.mtacontrol.ui.theme.AppTheme;

import com.agency.mtacontrol.model.TeamSyncConfig;
import com.agency.mtacontrol.security.UserService;
import com.agency.mtacontrol.security.VaultService;
import com.agency.mtacontrol.service.sync.S3SyncService;
import com.agency.mtacontrol.service.sync.SyncResult;
import com.agency.mtacontrol.service.sync.TeamSyncConfigStore;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.image.ImageView;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.util.Duration;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Admin dialog for configuring S3-based team vault synchronization.
 *
 * <p>Four visible steps the admin walks through:
 * <ol>
 *   <li><b>Configure</b> — bucket + region + IAM credentials</li>
 *   <li><b>Test</b>      — HeadBucket round-trip to prove connectivity</li>
 *   <li><b>Initialize</b> — first push of vault.enc + users.enc to the S3 prefix</li>
 *   <li><b>Share</b>     — generate a join code (optionally passphrase-encrypted)</li>
 * </ol>
 *
 * <p>The dialog shows a step indicator strip so the admin can see their
 * progress. Each action button enables only when its prerequisite step
 * has succeeded — you can't Initialize before Test passes, can't Share
 * before Initialize succeeds. This replaces the old "all four buttons
 * enabled at once, hope you click in the right order" pattern.
 */
public class TeamSyncSetupDialog extends BaseDialog<TeamSyncConfig> {

    private static final Logger log = LoggerFactory.getLogger(TeamSyncSetupDialog.class);

    /** IAM policy the admin needs to attach to the sync user. Kept here
     *  so the "View IAM Policy" button can copy it to clipboard. Matches
     *  what the app actually needs (bucket-level + object-level + optional
     *  versioning / lifecycle for auto-setup). */
    private static final String IAM_POLICY_TEMPLATE = """
            {
              "Version": "2012-10-17",
              "Statement": [
                {
                  "Sid": "BucketLevelAccess",
                  "Effect": "Allow",
                  "Action": [
                    "s3:ListBucket",
                    "s3:GetBucketLocation",
                    "s3:ListBucketVersions",
                    "s3:GetBucketVersioning",
                    "s3:PutBucketVersioning",
                    "s3:GetLifecycleConfiguration",
                    "s3:PutLifecycleConfiguration"
                  ],
                  "Resource": "arn:aws:s3:::<YOUR-BUCKET-NAME>"
                },
                {
                  "Sid": "ObjectReadWrite",
                  "Effect": "Allow",
                  "Action": [
                    "s3:GetObject",
                    "s3:GetObjectVersion",
                    "s3:PutObject",
                    "s3:DeleteObject"
                  ],
                  "Resource": "arn:aws:s3:::<YOUR-BUCKET-NAME>/*"
                }
              ]
            }
            """;

    private final VaultService vaultService;
    private final UserService userService;
    private final Path appDataDir;
    private final TeamSyncConfigStore configStore;

    // ── Form controls ──
    private TextField bucketField;
    private ComboBox<String> regionCombo;
    private TextField accessKeyField;
    private PasswordField secretKeyField;
    private TextField secretKeyPlainField;
    private ToggleButton revealSecretToggle;

    // ── Status / step UI ──
    private final HBox stepStrip = new HBox(0);
    private final Circle[] stepDots = new Circle[4];
    private final Label[] stepLabels = new Label[4];
    private final VBox statusCard = new VBox(4);
    private final FontIcon statusIcon = new FontIcon();
    private final Label statusMessage = new Label();
    private final ProgressIndicator progressIndicator = new ProgressIndicator();

    // ── Action buttons ──
    private Button testButton;
    private Button initButton;
    private Button generateCodeButton;

    // ── Live bucket precheck ──
    private final Label precheckHint = new Label();
    private final PauseTransition precheckDebounce = new PauseTransition(Duration.millis(650));
    private Button applyDetectedRegionBtn;

    // ── Join code output ──
    private VBox joinCodeSection;
    private TextArea joinCodeArea;
    private ImageView joinCodeQrView;
    private ToggleButton qrToggle;
    private CheckBox encryptJoinCodeCheck;
    private PasswordField joinPassphraseField;

    private S3SyncService syncService;
    private TeamSyncConfig resultConfig;

    /** Current step (0-based). Step 0 = Configure (editing), 1 = Test passed,
     *  2 = Initialized, 3 = Join code generated. */
    private int currentStep = 0;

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
        setDialogSizeConstraints(520, 620, 720, 560, 680, 820);

        setResultConverter(buttonType -> resultConfig);
    }

    // ==================== Layout ====================

    private void buildContent() {
        addContent(buildStepStrip());
        addContent(createSeparator());

        // ── S3 Configuration ──
        bucketField = createStyledTextField("my-team-vault-bucket");
        regionCombo = createStyledComboBox();
        regionCombo.getItems().addAll(
                "us-east-1", "us-east-2", "us-west-1", "us-west-2",
                "eu-west-1", "eu-west-2", "eu-west-3", "eu-central-1",
                "ap-southeast-1", "ap-southeast-2", "ap-northeast-1",
                "sa-east-1", "ca-central-1", "me-south-1", "af-south-1"
        );
        regionCombo.setValue("eu-west-1");
        addContent(createSectionHeader("S3 Configuration"));
        addContent(createFormRow("S3 Bucket", bucketField));
        addContent(createFormRow("Region", regionCombo));

        // Live bucket-exists + region auto-detect hint row (appears once
        // all four fields are non-empty; debounced so we don't thrash
        // HeadBucket on every keystroke).
        precheckHint.setWrapText(true);
        precheckHint.setStyle("-fx-font-size: 11px; -fx-text-fill: " + COLOR_TEXT_SUBTLE + ";");
        applyDetectedRegionBtn = new Button("Use this region");
        applyDetectedRegionBtn.setVisible(false);
        applyDetectedRegionBtn.setManaged(false);
        styleSecondaryButton(applyDetectedRegionBtn);
        HBox precheckRow = new HBox(8, precheckHint, applyDetectedRegionBtn);
        precheckRow.setAlignment(Pos.CENTER_LEFT);
        addContent(precheckRow);

        // ── IAM Credentials ──
        addContent(createSeparator());
        addContent(buildIamHeader());

        accessKeyField = createStyledTextField("AKIA...");
        addContent(createFormRow("Access Key ID", accessKeyField));
        addContent(createFormRow("Secret Key", buildSecretKeyControl()));

        // ── Status card + progress ──
        addContent(createSeparator());
        addContent(buildStatusCard());

        // ── Join code area (hidden until Share step) ──
        joinCodeSection = buildJoinCodeSection();
        addContent(joinCodeSection);
        joinCodeSection.setVisible(false);
        joinCodeSection.setManaged(false);

        // ── Footer buttons ──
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
        generateCodeButton.setOnAction(e -> handleGenerateJoinCode());

        setFooterButtons(cancelBtn, testButton, initButton, generateCodeButton);

        // Wire live bucket precheck: any change to the four inputs restarts
        // a 650ms debounce; when it fires, HeadBucket probes the bucket
        // with the current credentials and shows an inline hint.
        precheckDebounce.setOnFinished(e -> runBucketPrecheck());
        Runnable schedule = () -> {
            precheckHint.setText("");
            applyDetectedRegionBtn.setVisible(false);
            applyDetectedRegionBtn.setManaged(false);
            precheckDebounce.stop();
            precheckDebounce.playFromStart();
        };
        bucketField.textProperty().addListener((o, a, b) -> schedule.run());
        accessKeyField.textProperty().addListener((o, a, b) -> schedule.run());
        secretKeyField.textProperty().addListener((o, a, b) -> schedule.run());
        regionCombo.valueProperty().addListener((o, a, b) -> schedule.run());

        applyDetectedRegionBtn.setOnAction(e -> {
            String detected = (String) applyDetectedRegionBtn.getUserData();
            if (detected != null && !detected.isBlank()) {
                if (!regionCombo.getItems().contains(detected)) regionCombo.getItems().add(detected);
                regionCombo.setValue(detected);
            }
        });

        cancelBtn.setText("Set up later");

        updateStep(0);
    }

    /** Fire a single precheck with current field values. Runs on the IO
     *  pool so the FX thread stays responsive. Updates the hint label
     *  + "Use this region" button on completion. */
    private void runBucketPrecheck() {
        String bucket = bucketField.getText().trim();
        String region = regionCombo.getValue();
        String access = accessKeyField.getText().trim();
        String secret = secretKeyField.getText().trim();
        if (bucket.isEmpty() || access.isEmpty() || secret.isEmpty() || region == null) {
            precheckHint.setText("");
            return;
        }
        precheckHint.setText("Checking bucket…");
        precheckHint.setStyle("-fx-font-size: 11px; -fx-text-fill: " + COLOR_TEXT_SUBTLE + ";");

        CompletableFuture.supplyAsync(() ->
                S3SyncService.precheckBucket(bucket, region, access, secret))
                .thenAccept(result -> Platform.runLater(() -> {
                    String color;
                    String prefix;
                    switch (result.outcome) {
                        case EXISTS -> { color = AppTheme.SUCCESS; prefix = "✓  "; }
                        case REGION_MISMATCH -> { color = AppTheme.WARNING; prefix = "⚠  "; }
                        case NOT_FOUND, NETWORK_ERROR -> { color = AppTheme.DANGER; prefix = "✗  "; }
                        case ACCESS_DENIED, INVALID_CREDENTIALS -> { color = AppTheme.DANGER; prefix = "✗  "; }
                        default -> { color = COLOR_TEXT_SUBTLE; prefix = ""; }
                    }
                    precheckHint.setText(prefix + result.message);
                    precheckHint.setStyle("-fx-font-size: 11px; -fx-text-fill: " + color + ";");
                    boolean showApply = result.outcome == S3SyncService.BucketPrecheck.Outcome.REGION_MISMATCH
                            && result.detectedRegion != null && !result.detectedRegion.isBlank();
                    applyDetectedRegionBtn.setUserData(result.detectedRegion);
                    applyDetectedRegionBtn.setVisible(showApply);
                    applyDetectedRegionBtn.setManaged(showApply);
                }));
    }

    // ── Step strip ──

    private Node buildStepStrip() {
        HBox strip = new HBox(0);
        strip.setAlignment(Pos.CENTER_LEFT);
        strip.setPadding(new Insets(8, 0, 8, 0));

        String[] labels = {"Configure", "Test", "Initialize", "Share"};
        for (int i = 0; i < labels.length; i++) {
            stepDots[i] = new Circle(7, Color.web(AppTheme.border()));
            stepDots[i].setStroke(Color.web(AppTheme.border()));
            stepDots[i].setStrokeWidth(1);

            stepLabels[i] = new Label(labels[i]);
            stepLabels[i].setStyle("-fx-font-size: 11px; -fx-font-weight: 600; -fx-text-fill: "
                    + AppTheme.textSecondary() + ";");

            VBox item = new VBox(4, stepDots[i], stepLabels[i]);
            item.setAlignment(Pos.CENTER);
            item.setPrefWidth(110);
            strip.getChildren().add(item);

            if (i < labels.length - 1) {
                Region connector = new Region();
                connector.setPrefHeight(2);
                connector.setMaxHeight(2);
                HBox.setHgrow(connector, Priority.ALWAYS);
                connector.setStyle("-fx-background-color: " + AppTheme.border() + ";");
                VBox connectorWrap = new VBox(connector);
                connectorWrap.setAlignment(Pos.CENTER);
                connectorWrap.setPadding(new Insets(0, 0, 18, 0));
                HBox.setHgrow(connectorWrap, Priority.ALWAYS);
                strip.getChildren().add(connectorWrap);
            }
        }
        stepStrip.getChildren().setAll(strip);
        return stepStrip;
    }

    private void updateStep(int step) {
        this.currentStep = step;
        for (int i = 0; i < stepDots.length; i++) {
            boolean done = i < step;
            boolean active = i == step;
            Color dot = done
                    ? Color.web(AppTheme.SUCCESS)
                    : active ? Color.web(AppTheme.PRIMARY) : Color.web(AppTheme.border());
            stepDots[i].setFill(dot);
            stepDots[i].setStroke(dot);
            String color = done ? AppTheme.SUCCESS
                    : active ? AppTheme.PRIMARY : AppTheme.textSecondary();
            String weight = active ? "700" : "600";
            stepLabels[i].setStyle("-fx-font-size: 11px; -fx-font-weight: " + weight
                    + "; -fx-text-fill: " + color + ";");
        }
    }

    // ── IAM header with "View Policy" helper ──

    private Node buildIamHeader() {
        Label credSection = createSectionHeader("IAM Credentials");
        Label credInfo = new Label(
                "Create an IAM user with S3 access scoped to this bucket. "
                + "Click \"View IAM Policy\" to copy a ready-made policy to your clipboard.");
        credInfo.setWrapText(true);
        credInfo.setStyle("-fx-font-size: 12px; -fx-text-fill: " + COLOR_TEXT_SUBTLE + ";");

        Button iamPolicyBtn = new Button("View IAM Policy");
        FontIcon copyIcon = new FontIcon(FontAwesomeSolid.COPY);
        copyIcon.setIconSize(11);
        iamPolicyBtn.setGraphic(copyIcon);
        styleSecondaryButton(iamPolicyBtn);
        iamPolicyBtn.setOnAction(e -> {
            String policy = IAM_POLICY_TEMPLATE;
            String bucket = bucketField.getText().trim();
            if (!bucket.isBlank()) {
                policy = policy.replace("<YOUR-BUCKET-NAME>", bucket);
            }
            ClipboardContent content = new ClipboardContent();
            content.putString(policy);
            Clipboard.getSystemClipboard().setContent(content);
            showStatus("IAM policy copied to clipboard — paste into AWS Console → IAM → Users.",
                    StatusKind.INFO);
        });

        HBox topRow = new HBox(10, credSection, iamPolicyBtn);
        topRow.setAlignment(Pos.CENTER_LEFT);
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        topRow.getChildren().add(1, spacer);

        VBox box = new VBox(6, topRow, credInfo);
        return box;
    }

    // ── Secret key field with reveal toggle ──

    private Node buildSecretKeyControl() {
        secretKeyField = new PasswordField();
        secretKeyField.setPromptText("Secret access key");
        styleLikeTextField(secretKeyField);

        secretKeyPlainField = new TextField();
        secretKeyPlainField.setPromptText("Secret access key");
        styleLikeTextField(secretKeyPlainField);
        secretKeyPlainField.setVisible(false);
        secretKeyPlainField.setManaged(false);

        // Keep the two fields' values bound so toggling doesn't lose input
        secretKeyField.textProperty().bindBidirectional(secretKeyPlainField.textProperty());

        revealSecretToggle = new ToggleButton();
        FontIcon eye = new FontIcon(FontAwesomeSolid.EYE);
        eye.setIconSize(12);
        revealSecretToggle.setGraphic(eye);
        revealSecretToggle.setTooltip(new Tooltip("Show / hide secret"));
        revealSecretToggle.setStyle("-fx-background-color: transparent; -fx-border-color: "
                + COLOR_BORDER + "; -fx-border-radius: 4; -fx-padding: 6 8;");
        revealSecretToggle.setOnAction(e -> {
            boolean shown = revealSecretToggle.isSelected();
            secretKeyPlainField.setVisible(shown);
            secretKeyPlainField.setManaged(shown);
            secretKeyField.setVisible(!shown);
            secretKeyField.setManaged(!shown);
            FontIcon icon = new FontIcon(shown ? FontAwesomeSolid.EYE_SLASH : FontAwesomeSolid.EYE);
            icon.setIconSize(12);
            revealSecretToggle.setGraphic(icon);
        });

        StackPane stack = new StackPane(secretKeyField, secretKeyPlainField);
        HBox.setHgrow(stack, Priority.ALWAYS);
        HBox row = new HBox(6, stack, revealSecretToggle);
        row.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(row, Priority.ALWAYS);
        return row;
    }

    private void styleLikeTextField(TextInputControl field) {
        field.setStyle("-fx-font-size: 13px; -fx-padding: 8 12; "
                + "-fx-background-color: " + AppTheme.surface() + "; -fx-border-color: "
                + COLOR_BORDER + "; -fx-border-radius: 4; -fx-background-radius: 4;");
        field.setPrefHeight(36);
    }

    // ── Status card ──

    private enum StatusKind {
        IDLE, INFO, SUCCESS, WARNING, ERROR
    }

    private Node buildStatusCard() {
        statusIcon.setIconSize(16);
        statusMessage.setWrapText(true);
        statusMessage.setStyle("-fx-font-size: 12px; -fx-font-weight: 500;");

        HBox row = new HBox(8, progressIndicator, statusIcon, statusMessage);
        row.setAlignment(Pos.CENTER_LEFT);
        progressIndicator.setMaxSize(16, 16);
        progressIndicator.setVisible(false);
        progressIndicator.setManaged(false);

        statusCard.getChildren().setAll(row);
        statusCard.setPadding(new Insets(10, 12, 10, 12));
        statusCard.setMaxWidth(Double.MAX_VALUE);
        // Start hidden — only visible once something to say
        statusCard.setVisible(false);
        statusCard.setManaged(false);
        applyStatusKind(StatusKind.IDLE);
        return statusCard;
    }

    private void applyStatusKind(StatusKind kind) {
        String bg, fg, border, iconLit;
        switch (kind) {
            case SUCCESS -> { bg = "rgba(34,197,94,0.12)"; fg = AppTheme.SUCCESS; border = AppTheme.SUCCESS; iconLit = FontAwesomeSolid.CHECK_CIRCLE.getDescription(); }
            case WARNING -> { bg = "rgba(245,158,11,0.12)"; fg = AppTheme.WARNING; border = AppTheme.WARNING; iconLit = FontAwesomeSolid.EXCLAMATION_TRIANGLE.getDescription(); }
            case ERROR   -> { bg = "rgba(239,68,68,0.12)";  fg = AppTheme.DANGER;  border = AppTheme.DANGER;  iconLit = FontAwesomeSolid.TIMES_CIRCLE.getDescription(); }
            case INFO    -> { bg = "rgba(59,130,246,0.10)"; fg = AppTheme.INFO;    border = AppTheme.INFO;    iconLit = FontAwesomeSolid.INFO_CIRCLE.getDescription(); }
            default      -> { bg = "transparent";           fg = AppTheme.textSecondary(); border = COLOR_BORDER; iconLit = FontAwesomeSolid.CIRCLE.getDescription(); }
        }
        statusCard.setStyle("-fx-background-color: " + bg + "; -fx-border-color: " + border
                + "; -fx-border-radius: 6; -fx-background-radius: 6;");
        statusMessage.setStyle("-fx-font-size: 12px; -fx-font-weight: 500; -fx-text-fill: " + fg + ";");
        statusIcon.setIconLiteral(iconLit);
        try { statusIcon.setIconColor(Color.web(fg)); } catch (Exception ignored) {}
    }

    private void showStatus(String message, StatusKind kind) {
        statusMessage.setText(message);
        applyStatusKind(kind);
        statusCard.setVisible(true);
        statusCard.setManaged(true);
    }

    // ── Join code section ──

    private VBox buildJoinCodeSection() {
        Label header = createSectionHeader("Team Join Code");
        Label hint = new Label(
                "Share this code with teammates — paste it into \"Join Team\" on their install. "
                + "Encrypt it with a passphrase you share out-of-band (chat, phone) for extra safety, "
                + "since plain join codes contain AWS credentials.");
        hint.setWrapText(true);
        hint.setStyle("-fx-font-size: 12px; -fx-text-fill: " + COLOR_TEXT_SUBTLE + ";");

        // Passphrase row — opt-in encryption of the join code
        encryptJoinCodeCheck = new CheckBox("Encrypt with passphrase");
        encryptJoinCodeCheck.setStyle("-fx-font-size: 12px;");
        joinPassphraseField = new PasswordField();
        joinPassphraseField.setPromptText("Shared passphrase (teammate will be prompted)");
        joinPassphraseField.setDisable(true);
        joinPassphraseField.setPrefHeight(34);
        joinPassphraseField.setStyle("-fx-font-size: 12px; -fx-padding: 6 10;");
        encryptJoinCodeCheck.selectedProperty().addListener((o, a, b) -> {
            joinPassphraseField.setDisable(!b);
            if (!b) joinPassphraseField.clear();
        });
        HBox passphraseRow = new HBox(8, encryptJoinCodeCheck, joinPassphraseField);
        HBox.setHgrow(joinPassphraseField, Priority.ALWAYS);
        passphraseRow.setAlignment(Pos.CENTER_LEFT);

        joinCodeArea = createStyledTextArea("", 3);
        joinCodeArea.setEditable(false);

        // QR code view — toggleable with the text code. Lets a teammate
        // scan from their phone's camera app rather than copy-pasting a
        // 300-char base64 blob.
        joinCodeQrView = new ImageView();
        joinCodeQrView.setFitWidth(240);
        joinCodeQrView.setFitHeight(240);
        joinCodeQrView.setPreserveRatio(true);
        joinCodeQrView.setVisible(false);
        joinCodeQrView.setManaged(false);
        HBox qrWrap = new HBox(joinCodeQrView);
        qrWrap.setAlignment(Pos.CENTER);
        qrWrap.setVisible(false);
        qrWrap.setManaged(false);

        qrToggle = new ToggleButton("Show as QR");
        FontIcon qrIcon = new FontIcon(FontAwesomeSolid.QRCODE);
        qrIcon.setIconSize(11);
        qrToggle.setGraphic(qrIcon);
        qrToggle.setStyle("-fx-font-size: 12px; -fx-padding: 6 10;");
        qrToggle.setOnAction(e -> {
            boolean showQr = qrToggle.isSelected();
            if (showQr) {
                var img = QrCodeRenderer.render(joinCodeArea.getText(), 240);
                if (img == null) {
                    showStatus("Join code too large to render as QR. Use text.", StatusKind.WARNING);
                    qrToggle.setSelected(false);
                    return;
                }
                joinCodeQrView.setImage(img);
                qrToggle.setText("Hide QR");
            } else {
                qrToggle.setText("Show as QR");
            }
            joinCodeQrView.setVisible(showQr);
            joinCodeQrView.setManaged(showQr);
            qrWrap.setVisible(showQr);
            qrWrap.setManaged(showQr);
            joinCodeArea.setVisible(!showQr);
            joinCodeArea.setManaged(!showQr);
        });

        Button copyButton = new Button("Copy to Clipboard");
        FontIcon copyIcon = new FontIcon(FontAwesomeSolid.COPY);
        copyIcon.setIconSize(11);
        copyButton.setGraphic(copyIcon);
        styleSecondaryButton(copyButton);
        copyButton.setOnAction(e -> {
            ClipboardContent content = new ClipboardContent();
            content.putString(joinCodeArea.getText());
            Clipboard.getSystemClipboard().setContent(content);
            showStatus("Join code copied to clipboard.", StatusKind.SUCCESS);
        });

        HBox btnRow = new HBox(8, copyButton, qrToggle);
        btnRow.setAlignment(Pos.CENTER_LEFT);

        VBox box = new VBox(8, createSeparator(), header, hint, passphraseRow,
                joinCodeArea, qrWrap, btnRow);
        return box;
    }

    // ==================== Actions ====================

    private void handleTestConnection() {
        if (!validateFields()) return;

        setWorking(true);
        showStatus("Testing connection…", StatusKind.INFO);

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
                        showStatus("Connection successful — your IAM user can reach the bucket.",
                                StatusKind.SUCCESS);
                        initButton.setDisable(false);
                        updateStep(2);
                    } else {
                        showStatus(
                                "Connection failed. Verify the bucket exists in the selected region "
                                + "and that your IAM user has s3:ListBucket + object read/write.",
                                StatusKind.ERROR);
                        initButton.setDisable(true);
                    }
                });
            } catch (Exception e) {
                Platform.runLater(() -> {
                    setWorking(false);
                    showStatus("Connection error: " + e.getMessage(), StatusKind.ERROR);
                });
            }
        });
    }

    private void handleInitialize() {
        setWorking(true);
        showStatus("Pushing vault to S3…", StatusKind.INFO);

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

                        showStatus(
                                "Remote initialized. Generate a join code to share with teammates.",
                                StatusKind.SUCCESS);
                        generateCodeButton.setDisable(false);
                        initButton.setDisable(true);
                        updateStep(3);
                    } else {
                        showStatus("Initialization failed: " + result.message(), StatusKind.ERROR);
                    }
                });
            } catch (Exception e) {
                log.error("Failed to initialize remote", e);
                Platform.runLater(() -> {
                    setWorking(false);
                    showStatus("Error: " + e.getMessage(), StatusKind.ERROR);
                });
            }
        });
    }

    private void handleGenerateJoinCode() {
        String code;
        boolean encrypted = encryptJoinCodeCheck.isSelected();
        if (encrypted) {
            String passphrase = joinPassphraseField.getText();
            if (passphrase == null || passphrase.length() < 8) {
                showStatus("Encryption passphrase must be at least 8 characters.",
                        StatusKind.WARNING);
                joinPassphraseField.requestFocus();
                return;
            }
            code = S3SyncService.generateJoinCode(resultConfig, passphrase);
        } else {
            code = S3SyncService.generateJoinCode(resultConfig);
        }
        joinCodeArea.setText(code);
        joinCodeSection.setVisible(true);
        joinCodeSection.setManaged(true);
        // If QR was visible, re-render for the new code
        if (qrToggle.isSelected()) {
            var img = QrCodeRenderer.render(code, 240);
            if (img != null) joinCodeQrView.setImage(img);
        }
        showStatus(encrypted
                ? "Encrypted join code generated. Share the code AND the passphrase (out-of-band)."
                : "Join code generated. Copy and share it securely with your team.",
                StatusKind.SUCCESS);
    }

    // ==================== Helpers ====================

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
            showStatus("Please enter an S3 bucket name.", StatusKind.WARNING);
            bucketField.requestFocus();
            return false;
        }
        if (accessKeyField.getText().trim().isEmpty()) {
            showStatus("Please enter the IAM access key ID.", StatusKind.WARNING);
            accessKeyField.requestFocus();
            return false;
        }
        if (secretKeyField.getText().trim().isEmpty()) {
            showStatus("Please enter the IAM secret access key.", StatusKind.WARNING);
            (revealSecretToggle.isSelected() ? secretKeyPlainField : secretKeyField).requestFocus();
            return false;
        }
        return true;
    }

    private void setWorking(boolean working) {
        progressIndicator.setVisible(working);
        progressIndicator.setManaged(working);
        statusIcon.setVisible(!working);
        statusIcon.setManaged(!working);
        testButton.setDisable(working);
        initButton.setDisable(working || currentStep < 2);
        generateCodeButton.setDisable(working || currentStep < 3);
        bucketField.setDisable(working);
        regionCombo.setDisable(working);
        accessKeyField.setDisable(working);
        secretKeyField.setDisable(working);
        secretKeyPlainField.setDisable(working);
        revealSecretToggle.setDisable(working);
    }
}
