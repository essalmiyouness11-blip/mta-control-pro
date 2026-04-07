package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.service.cloud.AWSSessionManager;
import com.agency.mtacontrol.service.cloud.AWSSessionManager.SessionResult;
import com.agency.mtacontrol.ui.components.DialogStyler;
import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.animation.FadeTransition;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.stage.Modality;
import javafx.util.Duration;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import com.agency.mtacontrol.service.ThreadPoolManager;

import com.agency.mtacontrol.model.RoleConfig;

/**
 * Professional AWS Session Authentication Dialog.
 * AWS-style dark theme matching the application design.
 */
public class MFASessionDialog extends Dialog<SessionResult> {

    // AWS Console Colors - using AppTheme constants
    private static final String COLOR_HEADER = AppTheme.bgSecondary();
    private static final String COLOR_ORANGE = AppTheme.WARNING;
    private static final String COLOR_ORANGE_HOVER = AppTheme.WARNING_DARK;
    private static final String COLOR_SUCCESS = AppTheme.SUCCESS;
    private static final String COLOR_DANGER = AppTheme.DANGER;
    private static final String COLOR_TEXT_PRIMARY = AppTheme.textPrimary();
    private static final String COLOR_TEXT_SECONDARY = AppTheme.textSecondary();
    private static final String COLOR_CARD_BG = AppTheme.bgSecondary();

    private final AWSSessionManager sessionManager;
    private final String accountName;

    // Role selection
    private List<RoleConfig> availableRoles;
    private RoleConfig selectedRole;
    private ComboBox<RoleConfig> roleCombo;

    // UI Components
    private VBox mainContent;
    private VBox connectionCard;
    private TextField mfaCodeField;
    private Button actionButton;
    private ProgressIndicator progressIndicator;
    private Label statusLabel;
    private Label sessionTimerLabel;
    private Timeline sessionTimer;
    private SessionResult lastSuccessfulResult;

    public MFASessionDialog(AWSSessionManager sessionManager) {
        this(sessionManager, null, null);
    }

    public MFASessionDialog(AWSSessionManager sessionManager, String accountName) {
        this(sessionManager, accountName, null);
    }

    public MFASessionDialog(AWSSessionManager sessionManager, String accountName, List<RoleConfig> roles) {
        this.sessionManager = sessionManager;
        this.accountName = accountName;

        // Set roles BEFORE buildUI() so the role/MFA selectors are created
        this.availableRoles = roles;
        if (roles != null && !roles.isEmpty()) {
            this.selectedRole = roles.stream().filter(RoleConfig::isDefault).findFirst().orElse(roles.get(0));
            // Configure session manager with the selected role
            sessionManager.configureFromRole(this.selectedRole, sessionManager.getRegion());
        }

        setTitle("AWS Session");
        initModality(Modality.APPLICATION_MODAL);
        setHeaderText(null);
        setResizable(false);

        buildUI();
        startSessionTimer();

        setResultConverter(buttonType -> lastSuccessfulResult);

        DialogStyler.applyStandardStyling(this);
    }

    private void buildUI() {
        DialogPane dialogPane = getDialogPane();
        dialogPane.getButtonTypes().add(ButtonType.CLOSE);
        dialogPane.setPrefWidth(420);
        dialogPane.setStyle("-fx-padding: 0; -fx-background-color: " + AppTheme.surface() + "; -fx-background-radius: 8;");

        // Hide default close button
        Button closeBtn = (Button) dialogPane.lookupButton(ButtonType.CLOSE);
        closeBtn.setVisible(false);
        closeBtn.setManaged(false);

        // Main container
        VBox container = new VBox(0);
        container.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-background-radius: 8;");

        // Header
        container.getChildren().add(buildHeader());

        // Main content
        mainContent = new VBox(0);
        mainContent.setStyle("-fx-background-color: " + AppTheme.surface() + ";");

        if (sessionManager.hasActiveSession()) {
            mainContent.getChildren().add(buildActiveSessionContent());
        } else {
            mainContent.getChildren().add(buildLoginContent());
        }

        container.getChildren().add(mainContent);
        dialogPane.setContent(container);
    }

    private VBox buildHeader() {
        VBox header = new VBox(0);
        header.setStyle("-fx-background-color: " + COLOR_HEADER + "; -fx-border-color: " + AppTheme.border() + "; -fx-border-width: 0 0 1 0;");

        // Top section with logo and title
        HBox topSection = new HBox(12);
        topSection.setAlignment(Pos.CENTER_LEFT);
        topSection.setPadding(new Insets(16, 20, 16, 20));

        // AWS icon box
        StackPane iconBox = new StackPane();
        iconBox.setStyle("-fx-background-color: " + COLOR_ORANGE + "; -fx-background-radius: 6;");
        iconBox.setMinSize(40, 40);
        iconBox.setMaxSize(40, 40);

        FontIcon cloudIcon = new FontIcon(FontAwesomeSolid.CLOUD);
        cloudIcon.setIconSize(20);
        cloudIcon.setIconColor(Color.WHITE);
        iconBox.getChildren().add(cloudIcon);

        // Title section
        VBox titleSection = new VBox(2);
        titleSection.setAlignment(Pos.CENTER_LEFT);

        boolean isActive = sessionManager.hasActiveSession();

        Label title = new Label(isActive ? "Session Active" : "AWS Authentication");
        title.setStyle("-fx-font-size: 16px; -fx-font-weight: bold; -fx-text-fill: " + COLOR_TEXT_PRIMARY + ";");

        Label subtitle = new Label(isActive ?
                "Region: " + sessionManager.getRegion().id() :
                "Multi-Factor Authentication Required");
        subtitle.setStyle("-fx-font-size: 11px; -fx-text-fill: " + COLOR_TEXT_SECONDARY + ";");

        titleSection.getChildren().addAll(title, subtitle);

        // Spacer
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        // Close button
        Button closeButton = new Button();
        closeButton.setStyle("-fx-background-color: transparent; -fx-padding: 8; -fx-cursor: hand;");
        FontIcon closeIcon = new FontIcon(FontAwesomeSolid.TIMES);
        closeIcon.setIconSize(14);
        closeIcon.setIconColor(Color.web(COLOR_TEXT_SECONDARY));
        closeButton.setGraphic(closeIcon);
        closeButton.setOnAction(e -> close());
        closeButton.setOnMouseEntered(e -> closeIcon.setIconColor(Color.web(AppTheme.textPrimary())));
        closeButton.setOnMouseExited(e -> closeIcon.setIconColor(Color.web(COLOR_TEXT_SECONDARY)));

        topSection.getChildren().addAll(iconBox, titleSection, spacer, closeButton);

        // Timer section (for active sessions)
        if (isActive) {
            HBox timerSection = new HBox(8);
            timerSection.setAlignment(Pos.CENTER_LEFT);
            timerSection.setPadding(new Insets(0, 20, 12, 20));

            Circle statusDot = new Circle(4);
            statusDot.setFill(Color.web(COLOR_SUCCESS));

            // Pulse animation for status dot
            FadeTransition pulse = new FadeTransition(Duration.millis(1000), statusDot);
            pulse.setFromValue(1.0);
            pulse.setToValue(0.4);
            pulse.setCycleCount(Timeline.INDEFINITE);
            pulse.setAutoReverse(true);
            pulse.play();

            sessionTimerLabel = new Label(formatRemainingTime() + " remaining");
            sessionTimerLabel.setStyle("-fx-font-size: 12px; -fx-text-fill: " + COLOR_SUCCESS + "; -fx-font-weight: bold;");

            timerSection.getChildren().addAll(statusDot, sessionTimerLabel);
            header.getChildren().addAll(topSection, timerSection);
        } else {
            header.getChildren().add(topSection);
        }

        return header;
    }

    private VBox buildLoginContent() {
        VBox content = new VBox(20);
        content.setPadding(new Insets(24));
        content.setAlignment(Pos.CENTER);

        // === Role & MFA Selection Section ===
        VBox roleSection = new VBox(12);
        roleSection.setStyle("-fx-background-color: " + AppTheme.bgSecondary() + "; -fx-background-radius: 8; -fx-padding: 12 16;");

        // Role selector (if multiple roles)
        if (availableRoles != null && availableRoles.size() > 1) {
            Label roleLabel = new Label("Select Role");
            roleLabel.setStyle("-fx-font-size: 13px; -fx-font-weight: 600; -fx-text-fill: " + AppTheme.textPrimary() + ";");

            roleCombo = new ComboBox<>();
            roleCombo.getItems().addAll(availableRoles);
            roleCombo.setValue(selectedRole);
            roleCombo.setMaxWidth(Double.MAX_VALUE);
            roleCombo.setPrefHeight(36);
            roleCombo.setConverter(new javafx.util.StringConverter<RoleConfig>() {
                @Override public String toString(RoleConfig r) { return r != null ? r.getDisplayName() : ""; }
                @Override public RoleConfig fromString(String s) { return null; }
            });
            roleCombo.setOnAction(e -> {
                selectedRole = roleCombo.getValue();
                if (selectedRole != null) {
                    rebuildMfaSelector(roleSection);
                    updateConnectionDetails();
                }
            });
            roleSection.getChildren().addAll(roleLabel, roleCombo);
        } else {
            Label roleLabel = new Label("Role: " + (selectedRole != null ? selectedRole.getDisplayName() : "Default"));
            roleLabel.setStyle("-fx-font-size: 13px; -fx-font-weight: 600; -fx-text-fill: " + AppTheme.textPrimary() + ";");
            roleSection.getChildren().add(roleLabel);
        }

        // MFA device selector
        rebuildMfaSelector(roleSection);

        content.getChildren().add(roleSection);

        // Connection info card
        connectionCard = new VBox(12);
        connectionCard.setStyle("-fx-background-color: " + COLOR_CARD_BG + "; -fx-background-radius: 8; -fx-padding: 16;");
        connectionCard.setMaxWidth(Double.MAX_VALUE);

        buildConnectionCardContent();

        // MFA input section - card style
        VBox mfaCard = new VBox(16);
        mfaCard.setAlignment(Pos.CENTER);
        mfaCard.setStyle("-fx-background-color: " + AppTheme.bgPrimary() + "; -fx-background-radius: 8; -fx-padding: 24; " +
                "-fx-border-color: " + AppTheme.border() + "; -fx-border-radius: 8; -fx-border-width: 1;");
        mfaCard.setMaxWidth(Double.MAX_VALUE);

        Label mfaTitle = new Label("Enter Authentication Code");
        mfaTitle.setStyle("-fx-font-size: 14px; -fx-font-weight: bold; -fx-text-fill: " + AppTheme.textPrimary() + ";");

        Label mfaHint = new Label("6-digit code from your authenticator app");
        mfaHint.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.textTertiary() + ";");

        // MFA Input field
        mfaCodeField = new TextField();
        mfaCodeField.setPromptText("000000");
        mfaCodeField.setPrefWidth(200);
        mfaCodeField.setMaxWidth(200);
        mfaCodeField.setAlignment(Pos.CENTER);
        mfaCodeField.setPrefHeight(40);
        mfaCodeField.setStyle("-fx-font-size: 24px; -fx-font-family: 'Consolas', 'SF Mono', 'DejaVu Sans Mono', 'Liberation Mono', monospace; " +
                "-fx-background-color: " + AppTheme.surface() + "; -fx-background-radius: 8; " +
                "-fx-border-color: " + AppTheme.border() + "; -fx-border-radius: 8; -fx-border-width: 1; " +
                "-fx-padding: 12; -fx-alignment: center;");

        // Focus style
        mfaCodeField.focusedProperty().addListener((obs, wasFocused, isFocused) -> {
            if (isFocused) {
                mfaCodeField.setStyle("-fx-font-size: 24px; -fx-font-family: 'Consolas', 'SF Mono', 'DejaVu Sans Mono', 'Liberation Mono', monospace; " +
                        "-fx-background-color: " + AppTheme.surface() + "; -fx-background-radius: 8; " +
                        "-fx-border-color: " + COLOR_ORANGE + "; -fx-border-radius: 8; -fx-border-width: 2; " +
                        "-fx-padding: 12; -fx-alignment: center;");
            } else {
                mfaCodeField.setStyle("-fx-font-size: 24px; -fx-font-family: 'Consolas', 'SF Mono', 'DejaVu Sans Mono', 'Liberation Mono', monospace; " +
                        "-fx-background-color: " + AppTheme.surface() + "; -fx-background-radius: 8; " +
                        "-fx-border-color: " + AppTheme.border() + "; -fx-border-radius: 8; -fx-border-width: 1; " +
                        "-fx-padding: 12; -fx-alignment: center;");
            }
        });

        // Input validation
        mfaCodeField.textProperty().addListener((obs, oldVal, newVal) -> {
            if (!newVal.matches("\\d*")) {
                mfaCodeField.setText(newVal.replaceAll("[^\\d]", ""));
            }
            if (newVal.length() > 6) {
                mfaCodeField.setText(newVal.substring(0, 6));
            }
            if (actionButton != null) {
                actionButton.setDisable(newVal.length() != 6);
                if (newVal.length() == 6) {
                    // Auto-submit after 300ms
                    javafx.animation.PauseTransition autoSubmit = new javafx.animation.PauseTransition(Duration.millis(300));
                    autoSubmit.setOnFinished(ev -> {
                        if (mfaCodeField.getText().length() == 6 && !actionButton.isDisabled()) {
                            actionButton.fire();
                        }
                    });
                    autoSubmit.play();
                }
            }
        });

        // Enter key submits
        mfaCodeField.setOnAction(e -> {
            if (!actionButton.isDisabled()) {
                actionButton.fire();
            }
        });

        // Action button - same width as text field
        actionButton = new Button("Authenticate");
        actionButton.setDisable(true);
        actionButton.setPrefWidth(200);
        actionButton.setMaxWidth(200);
        actionButton.setPrefHeight(44);
        actionButton.setStyle("-fx-background-color: " + COLOR_ORANGE + "; -fx-text-fill: " + AppTheme.TEXT_INVERSE + "; " +
                "-fx-font-size: 13px; -fx-font-weight: bold; -fx-background-radius: 8; -fx-cursor: hand;");

        FontIcon lockIcon = new FontIcon(FontAwesomeSolid.LOCK);
        lockIcon.setIconSize(12);
        lockIcon.setIconColor(Color.WHITE);
        actionButton.setGraphic(lockIcon);
        actionButton.setGraphicTextGap(8);

        actionButton.setOnMouseEntered(e -> {
            if (!actionButton.isDisabled()) {
                actionButton.setStyle("-fx-background-color: " + COLOR_ORANGE_HOVER + "; -fx-text-fill: " + AppTheme.TEXT_INVERSE + "; " +
                        "-fx-font-size: 13px; -fx-font-weight: bold; -fx-background-radius: 8; -fx-cursor: hand;");
            }
        });
        actionButton.setOnMouseExited(e -> {
            if (!actionButton.isDisabled()) {
                actionButton.setStyle("-fx-background-color: " + COLOR_ORANGE + "; -fx-text-fill: " + AppTheme.TEXT_INVERSE + "; " +
                        "-fx-font-size: 13px; -fx-font-weight: bold; -fx-background-radius: 8; -fx-cursor: hand;");
            }
        });
        actionButton.setOnAction(e -> startSession());

        // Progress indicator
        progressIndicator = new ProgressIndicator();
        progressIndicator.setMaxSize(20, 20);
        progressIndicator.setVisible(false);

        // Status label (hidden initially)
        statusLabel = new Label();
        statusLabel.setStyle("-fx-font-size: 12px;");
        statusLabel.setVisible(false);
        statusLabel.setManaged(false);
        statusLabel.setWrapText(true);
        statusLabel.setMaxWidth(300);
        statusLabel.setAlignment(Pos.CENTER);

        mfaCard.getChildren().addAll(mfaTitle, mfaHint, mfaCodeField, actionButton, statusLabel);

        content.getChildren().addAll(connectionCard, mfaCard);
        return content;
    }

    private VBox buildActiveSessionContent() {
        VBox content = new VBox(20);
        content.setPadding(new Insets(24));
        content.setAlignment(Pos.TOP_LEFT);

        // Session info card
        VBox sessionCard = new VBox(12);
        sessionCard.setStyle("-fx-background-color: " + AppTheme.SUCCESS_BG + "; -fx-background-radius: 8; -fx-padding: 16;");
        sessionCard.setMaxWidth(Double.MAX_VALUE);

        HBox statusRow = new HBox(10);
        statusRow.setAlignment(Pos.CENTER_LEFT);

        Circle statusDot = new Circle(5);
        statusDot.setFill(Color.web(COLOR_SUCCESS));

        Label statusText = new Label("Connected & Authenticated");
        statusText.setStyle("-fx-font-size: 13px; -fx-font-weight: bold; -fx-text-fill: " + AppTheme.SUCCESS_DARK + ";");

        statusRow.getChildren().addAll(statusDot, statusText);

        java.time.Duration remaining = sessionManager.getRemainingSessionTime();
        Label expiryLabel = new Label("Session expires in " + formatDuration(remaining));
        expiryLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.SUCCESS_DARK + ";");

        sessionCard.getChildren().addAll(statusRow, expiryLabel);

        // Connection details card
        VBox detailsCard = new VBox(12);
        detailsCard.setStyle("-fx-background-color: " + COLOR_CARD_BG + "; -fx-background-radius: 8; -fx-padding: 16;");
        detailsCard.setMaxWidth(Double.MAX_VALUE);

        Label detailsTitle = new Label("Session Details");
        detailsTitle.setStyle("-fx-font-size: 12px; -fx-font-weight: bold; -fx-text-fill: " + AppTheme.textSecondary() + ";");

        GridPane detailsGrid = new GridPane();
        detailsGrid.setHgap(12);
        detailsGrid.setVgap(8);

        addInfoRow(detailsGrid, 0, "Account", accountName != null ? accountName : "Default", FontAwesomeSolid.USER_CIRCLE);
        addInfoRow(detailsGrid, 1, "Region", sessionManager.getRegion().id(), FontAwesomeSolid.GLOBE);
        addInfoRow(detailsGrid, 2, "Role", maskArn(sessionManager.getRoleArn()), FontAwesomeSolid.USER_SHIELD);

        detailsCard.getChildren().addAll(detailsTitle, detailsGrid);

        // Action buttons
        HBox buttonBox = new HBox(12);
        buttonBox.setAlignment(Pos.CENTER_RIGHT);

        Button endSessionBtn = new Button("End Session");
        endSessionBtn.setStyle("-fx-background-color: transparent; -fx-text-fill: " + COLOR_DANGER + "; " +
                "-fx-font-size: 12px; -fx-font-weight: bold; -fx-padding: 10 20; " +
                "-fx-border-color: " + COLOR_DANGER + "; -fx-border-radius: 6; -fx-background-radius: 6; -fx-cursor: hand;");

        endSessionBtn.setOnMouseEntered(e -> endSessionBtn.setStyle("-fx-background-color: " + COLOR_DANGER + "; " +
                "-fx-text-fill: " + AppTheme.TEXT_INVERSE + "; -fx-font-size: 12px; -fx-font-weight: bold; -fx-padding: 10 20; " +
                "-fx-border-color: " + COLOR_DANGER + "; -fx-border-radius: 6; -fx-background-radius: 6; -fx-cursor: hand;"));
        endSessionBtn.setOnMouseExited(e -> endSessionBtn.setStyle("-fx-background-color: transparent; -fx-text-fill: " + COLOR_DANGER + "; " +
                "-fx-font-size: 12px; -fx-font-weight: bold; -fx-padding: 10 20; " +
                "-fx-border-color: " + COLOR_DANGER + "; -fx-border-radius: 6; -fx-background-radius: 6; -fx-cursor: hand;"));

        endSessionBtn.setOnAction(e -> {
            sessionManager.endSession();
            if (sessionTimer != null) sessionTimer.stop();
            close();
        });

        Button continueBtn = new Button("Continue");
        continueBtn.setStyle("-fx-background-color: " + COLOR_ORANGE + "; -fx-text-fill: " + AppTheme.TEXT_INVERSE + "; " +
                "-fx-font-size: 12px; -fx-font-weight: bold; -fx-padding: 10 24; " +
                "-fx-background-radius: 8; -fx-cursor: hand;");

        continueBtn.setOnMouseEntered(e -> continueBtn.setStyle("-fx-background-color: " + COLOR_ORANGE_HOVER + "; " +
                "-fx-text-fill: " + AppTheme.TEXT_INVERSE + "; -fx-font-size: 12px; -fx-font-weight: bold; -fx-padding: 10 24; " +
                "-fx-background-radius: 8; -fx-cursor: hand;"));
        continueBtn.setOnMouseExited(e -> continueBtn.setStyle("-fx-background-color: " + COLOR_ORANGE + "; " +
                "-fx-text-fill: " + AppTheme.TEXT_INVERSE + "; -fx-font-size: 12px; -fx-font-weight: bold; -fx-padding: 10 24; " +
                "-fx-background-radius: 8; -fx-cursor: hand;"));

        continueBtn.setOnAction(e -> {
            if (sessionTimer != null) sessionTimer.stop();
            if (sessionManager.hasActiveSession() && lastSuccessfulResult == null) {
                lastSuccessfulResult = new SessionResult();
                lastSuccessfulResult.setSuccess(true);
            }
            setResult(lastSuccessfulResult);
            close();
        });

        buttonBox.getChildren().addAll(endSessionBtn, continueBtn);

        content.getChildren().addAll(sessionCard, detailsCard, buttonBox);
        return content;
    }

    private void rebuildMfaSelector(VBox roleSection) {
        // Remove previous MFA selector if exists
        roleSection.getChildren().removeIf(n -> n.getUserData() != null && "mfa-section".equals(n.getUserData()));

        if (selectedRole == null) return;

        java.util.List<RoleConfig.MfaDevice> devices = selectedRole.getAllMfaDevices();

        VBox mfaSection = new VBox(6);
        mfaSection.setUserData("mfa-section");

        if (devices.isEmpty()) {
            Label noMfa = new Label("No MFA devices configured for this role");
            noMfa.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.textTertiary() + "; -fx-font-style: italic;");
            mfaSection.getChildren().add(noMfa);
        } else if (devices.size() == 1) {
            // Single MFA — show info
            RoleConfig.MfaDevice device = devices.get(0);
            Label mfaLabel = new Label("\uD83D\uDD12 MFA: " + device.getDisplayName() + " (" + maskArn(device.getSerialNumber()) + ")");
            mfaLabel.setStyle("-fx-font-size: 12px; -fx-text-fill: " + AppTheme.textSecondary() + ";");
            mfaSection.getChildren().add(mfaLabel);
        } else {
            // Multiple MFA devices — show selector
            Label mfaLabel = new Label("Select MFA Device");
            mfaLabel.setStyle("-fx-font-size: 12px; -fx-font-weight: 600; -fx-text-fill: " + AppTheme.textPrimary() + ";");

            ComboBox<RoleConfig.MfaDevice> mfaCombo = new ComboBox<>();
            mfaCombo.getItems().addAll(devices);
            mfaCombo.setValue(devices.get(0));
            mfaCombo.setMaxWidth(Double.MAX_VALUE);
            mfaCombo.setPrefHeight(34);
            mfaCombo.setConverter(new javafx.util.StringConverter<RoleConfig.MfaDevice>() {
                @Override public String toString(RoleConfig.MfaDevice d) {
                    return d != null ? "\uD83D\uDD12 " + d.getDisplayName() + "  (" + maskArn(d.getSerialNumber()) + ")" : "";
                }
                @Override public RoleConfig.MfaDevice fromString(String s) { return null; }
            });
            mfaCombo.setOnAction(e -> {
                RoleConfig.MfaDevice selected = mfaCombo.getValue();
                if (selected != null) {
                    // Update session manager with selected MFA serial
                    sessionManager.setMfaSerialNumber(selected.getSerialNumber());
                    updateConnectionDetails();
                }
            });

            mfaSection.getChildren().addAll(mfaLabel, mfaCombo);

            // Apply the first device's MFA serial
            sessionManager.setMfaSerialNumber(devices.get(0).getSerialNumber());
        }

        roleSection.getChildren().add(mfaSection);
    }

    private void buildConnectionCardContent() {
        connectionCard.getChildren().clear();

        Label connectionTitle = new Label("Connection Details");
        connectionTitle.setStyle("-fx-font-size: 12px; -fx-font-weight: bold; -fx-text-fill: " + AppTheme.textSecondary() + ";");

        GridPane connectionGrid = new GridPane();
        connectionGrid.setHgap(12);
        connectionGrid.setVgap(8);

        String roleDisplay = selectedRole != null ? selectedRole.getDisplayName() : maskArn(sessionManager.getRoleArn());

        addInfoRow(connectionGrid, 0, "Account", accountName != null ? accountName : "Default", FontAwesomeSolid.USER_CIRCLE);
        addInfoRow(connectionGrid, 1, "Region", sessionManager.getRegion().id(), FontAwesomeSolid.GLOBE);
        addInfoRow(connectionGrid, 2, "Role", roleDisplay, FontAwesomeSolid.USER_SHIELD);
        addInfoRow(connectionGrid, 3, "MFA", "Required", FontAwesomeSolid.LOCK);

        connectionCard.getChildren().addAll(connectionTitle, connectionGrid);
    }

    private void updateConnectionDetails() {
        if (connectionCard != null) {
            buildConnectionCardContent();
        }
    }

    private void addInfoRow(GridPane grid, int row, String label, String value, FontAwesomeSolid icon) {
        FontIcon rowIcon = new FontIcon(icon);
        rowIcon.setIconSize(12);
        rowIcon.setIconColor(Color.web(AppTheme.textTertiary()));

        Label labelNode = new Label(label);
        labelNode.setStyle("-fx-font-size: 12px; -fx-text-fill: " + AppTheme.textTertiary() + ";");
        labelNode.setMinWidth(60);

        Label valueNode = new Label(value);
        valueNode.setStyle("-fx-font-size: 12px; -fx-font-weight: bold; -fx-text-fill: " + AppTheme.textPrimary() + ";");

        HBox labelBox = new HBox(8);
        labelBox.setAlignment(Pos.CENTER_LEFT);
        labelBox.getChildren().addAll(rowIcon, labelNode);

        grid.add(labelBox, 0, row);
        grid.add(valueNode, 1, row);
    }

    private void startSession() {
        String mfaCode = mfaCodeField.getText().trim();

        if (mfaCode.length() != 6) {
            showStatus("Please enter a valid 6-digit code", false);
            return;
        }

        setLoading(true);

        CompletableFuture.supplyAsync(() -> sessionManager.startSession(mfaCode.toCharArray()), ThreadPoolManager.get().ioPool())
                .thenAccept(result -> Platform.runLater(() -> handleResult(result)))
                .exceptionally(ex -> {
                    Platform.runLater(() -> {
                        setLoading(false);
                        String msg = ex.getCause() != null ? ex.getCause().getMessage() : ex.getMessage();
                        showStatus("Authentication failed: " + msg, false);
                        mfaCodeField.clear();
                        mfaCodeField.requestFocus();
                    });
                    return null;
                });
    }

    private void handleResult(SessionResult result) {
        setLoading(false);

        if (result.isSuccess()) {
            lastSuccessfulResult = result;
            showStatus("Authentication successful!", true);

            // Rebuild UI for active session state
            Timeline delay = new Timeline(new KeyFrame(Duration.millis(600), e -> {
                mainContent.getChildren().clear();
                mainContent.getChildren().add(buildActiveSessionContent());

                // Rebuild header
                VBox container = (VBox) getDialogPane().getContent();
                container.getChildren().set(0, buildHeader());

                startSessionTimer();
            }));
            delay.play();
        } else {
            showStatus(result.getErrorMessage(), false);
            mfaCodeField.clear();
            mfaCodeField.requestFocus();
        }
    }

    private void showStatus(String message, boolean success) {
        statusLabel.setText(message);
        statusLabel.setStyle("-fx-font-size: 12px; -fx-text-fill: " + (success ? COLOR_SUCCESS : COLOR_DANGER) + "; " +
                "-fx-padding: 8; -fx-background-color: " + (success ? AppTheme.SUCCESS_BG : AppTheme.DANGER_BG) + "; " +
                "-fx-background-radius: 8;");
        statusLabel.setVisible(true);
        statusLabel.setManaged(true);
    }

    private void setLoading(boolean loading) {
        progressIndicator.setVisible(loading);
        actionButton.setDisable(loading);
        mfaCodeField.setDisable(loading);

        if (loading) {
            actionButton.setText("Authenticating...");
            FontIcon spinner = new FontIcon(FontAwesomeSolid.SPINNER);
            spinner.setIconSize(12);
            spinner.setIconColor(Color.WHITE);
            actionButton.setGraphic(spinner);
        } else {
            actionButton.setText("Authenticate");
            FontIcon lockIcon = new FontIcon(FontAwesomeSolid.LOCK);
            lockIcon.setIconSize(12);
            lockIcon.setIconColor(Color.WHITE);
            actionButton.setGraphic(lockIcon);
        }
    }

    private void startSessionTimer() {
        if (sessionTimer != null) sessionTimer.stop();

        if (sessionManager.hasActiveSession() && sessionTimerLabel != null) {
            sessionTimer = new Timeline(new KeyFrame(Duration.seconds(1), e -> {
                if (sessionManager.hasActiveSession()) {
                    sessionTimerLabel.setText(formatRemainingTime() + " remaining");
                } else {
                    sessionTimer.stop();
                }
            }));
            sessionTimer.setCycleCount(Timeline.INDEFINITE);
            sessionTimer.play();
        }
    }

    private String formatRemainingTime() {
        java.time.Duration remaining = sessionManager.getRemainingSessionTime();
        long minutes = remaining.toMinutes();
        long seconds = remaining.toSecondsPart();
        return String.format("%02d:%02d", minutes, seconds);
    }

    private String formatDuration(java.time.Duration duration) {
        long hours = duration.toHours();
        long minutes = duration.toMinutesPart();

        if (hours > 0) {
            return String.format("%d hr %d min", hours, minutes);
        } else {
            return String.format("%d minutes", minutes);
        }
    }

    private String maskArn(String arn) {
        if (arn == null || arn.isEmpty()) return "Not configured";

        int lastSlash = arn.lastIndexOf('/');
        if (lastSlash > 0 && lastSlash < arn.length() - 1) {
            String roleName = arn.substring(lastSlash + 1);
            String maskedRole = roleName.length() > 3 ?
                    roleName.substring(0, 3) + "***" : roleName;
            return "****/role/" + maskedRole;
        }
        return "****";
    }
}
