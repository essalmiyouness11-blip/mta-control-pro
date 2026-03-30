package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.service.cloud.AWSSessionManager;
import com.agency.mtacontrol.service.cloud.CloudAccount;
import com.agency.mtacontrol.service.cloud.CloudAccountRegistry;
import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.util.Duration;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import com.agency.mtacontrol.security.Permission;
import com.agency.mtacontrol.security.PermissionGuard;

import java.util.function.Consumer;

/**
 * Cloud Account Selector — clean inline header component.
 * Minimal design: cloud icon + account name + status dot + chevron.
 */
public class CloudAccountSelector extends HBox {

    private static final String COLOR_HOVER = "rgba(255,255,255,0.08)";
    private static final String COLOR_ACTIVE = "rgba(255,255,255,0.12)";
    private static final String COLOR_SUCCESS = "#3FB950";
    private static final String COLOR_DIM = "rgba(255,255,255,0.45)";
    private static final String COLOR_BRIGHT = "rgba(255,255,255,0.9)";
    private static final String COLOR_ACCENT = AppTheme.PRIMARY_LIGHT;

    private final CloudAccountRegistry registry;

    private Label accountNameLabel;
    private Label accountStatusLabel;
    private Circle statusDot;
    private HBox mainCard;
    private Timeline statusTimer;

    private Consumer<CloudAccount> onConnectRequest;
    private Consumer<CloudAccount> onDisconnectRequest;
    private Runnable onAddAccountRequest;
    private Consumer<CloudAccount> onEditAccountRequest;
    private Consumer<CloudAccount> onDeleteAccountRequest;

    public CloudAccountSelector(CloudAccountRegistry registry) {
        this.registry = registry;
        buildUI();
        startStatusTimer();
        registry.activeAccountProperty().addListener((obs, oldAcc, newAcc) -> updateUI());
    }

    private void buildUI() {
        setAlignment(Pos.CENTER_LEFT);
        setSpacing(0);
        setPadding(new Insets(0, 0, 0, 0));

        // Minimal inline card — no background at rest
        mainCard = new HBox(8);
        mainCard.setAlignment(Pos.CENTER_LEFT);
        mainCard.setStyle("-fx-background-color: transparent; -fx-background-radius: 6; -fx-padding: 8 14;");
        mainCard.setCursor(javafx.scene.Cursor.HAND);

        // Small cloud icon — no background box
        FontIcon cloudIcon = new FontIcon(FontAwesomeSolid.CLOUD);
        cloudIcon.setIconSize(14);
        cloudIcon.setIconColor(Color.web(COLOR_DIM));

        // Account name
        accountNameLabel = new Label("No accounts");
        accountNameLabel.setStyle("-fx-font-size: 13px; -fx-font-weight: 600; -fx-text-fill: " + COLOR_BRIGHT + ";");

        // Status dot (6px)
        statusDot = new Circle(3);
        statusDot.setFill(Color.web(COLOR_DIM));

        // Region / status text
        accountStatusLabel = new Label("Not configured");
        accountStatusLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: " + COLOR_DIM + ";");

        // Chevron
        FontIcon chevron = new FontIcon(FontAwesomeSolid.CHEVRON_DOWN);
        chevron.setIconSize(9);
        chevron.setIconColor(Color.web(COLOR_DIM));

        mainCard.getChildren().addAll(cloudIcon, accountNameLabel, statusDot, accountStatusLabel, chevron);

        // Hover — subtle reveal
        mainCard.setOnMouseEntered(e ->
                mainCard.setStyle("-fx-background-color: " + COLOR_HOVER + "; -fx-background-radius: 6; -fx-padding: 8 14;"));
        mainCard.setOnMouseExited(e ->
                mainCard.setStyle("-fx-background-color: transparent; -fx-background-radius: 6; -fx-padding: 8 14;"));

        // Use MenuButton for reliable dropdown
        MenuButton menuButton = new MenuButton();
        menuButton.setGraphic(mainCard);
        menuButton.setStyle("-fx-background-color: transparent; -fx-padding: 0; -fx-border-color: transparent;");
        menuButton.setPopupSide(javafx.geometry.Side.BOTTOM);
        menuButton.showingProperty().addListener((obs, old, showing) -> {
            if (showing) {
                menuButton.getItems().clear();
                populateMenu(menuButton);
            }
        });

        getChildren().add(menuButton);
        updateUI();
    }

    private void populateMenu(MenuButton menu) {

        // Header
        MenuItem headerItem = new MenuItem();
        headerItem.setDisable(true);
        Label headerLabel = new Label("CLOUD ACCOUNTS");
        headerLabel.setStyle("-fx-font-size: 10px; -fx-font-weight: 700; -fx-text-fill: " + AppTheme.TEXT_TERTIARY + "; -fx-letter-spacing: 0.5;");
        headerItem.setGraphic(headerLabel);
        menu.getItems().add(headerItem);
        menu.getItems().add(new SeparatorMenuItem());

        // Account list
        var visibleAccounts = registry.getVisibleAccounts();
        if (visibleAccounts.isEmpty()) {
            MenuItem noAccounts = new MenuItem("No accounts configured");
            noAccounts.setDisable(true);
            menu.getItems().add(noAccounts);
        } else {
            for (CloudAccount account : visibleAccounts) {
                MenuItem accountItem = createAccountMenuItem(account);
                menu.getItems().add(accountItem);
            }
        }

        // Session actions
        CloudAccount active = registry.getActiveAccount();
        if (active != null) {
            AWSSessionManager activeSM = registry.getSessionManager(active);
            boolean hasSession = activeSM != null && activeSM.hasActiveSession();

            menu.getItems().add(new SeparatorMenuItem());

            if (hasSession) {
                MenuItem endSessionItem = new MenuItem("End Session");
                FontIcon powerIcon = new FontIcon(FontAwesomeSolid.POWER_OFF);
                powerIcon.setIconSize(14);
                powerIcon.setIconColor(Color.web(AppTheme.DANGER));
                endSessionItem.setGraphic(powerIcon);
                endSessionItem.setOnAction(e -> {
                    if (onDisconnectRequest != null) {
                        onDisconnectRequest.accept(active);
                    }
                });
                menu.getItems().add(endSessionItem);
            } else {
                MenuItem connectItem = new MenuItem("Connect");
                FontIcon lockIcon = new FontIcon(FontAwesomeSolid.LOCK);
                lockIcon.setIconSize(14);
                lockIcon.setIconColor(Color.web(COLOR_ACCENT));
                connectItem.setGraphic(lockIcon);
                connectItem.setOnAction(e -> {
                    if (onConnectRequest != null) {
                        onConnectRequest.accept(active);
                    }
                });
                menu.getItems().add(connectItem);
            }
        }

        menu.getItems().add(new SeparatorMenuItem());

        // Edit active account
        if (active != null) {
            MenuItem editItem = new MenuItem("Edit Account...");
            FontIcon editIcon = new FontIcon(FontAwesomeSolid.PEN);
            editIcon.setIconSize(14);
            editIcon.setIconColor(Color.web(AppTheme.PRIMARY));
            editItem.setGraphic(editIcon);
            CloudAccount editTarget = active;
            PermissionGuard.guard(editItem, Permission.CREDENTIALS_MANAGE, "edit cloud accounts", () -> {
                if (onEditAccountRequest != null) onEditAccountRequest.accept(editTarget);
            });
            menu.getItems().add(editItem);

            MenuItem deleteItem = new MenuItem("Remove Account");
            FontIcon deleteIcon = new FontIcon(FontAwesomeSolid.TRASH_ALT);
            deleteIcon.setIconSize(14);
            deleteIcon.setIconColor(Color.web(AppTheme.DANGER));
            deleteItem.setGraphic(deleteIcon);
            CloudAccount deleteTarget = active;
            PermissionGuard.guard(deleteItem, Permission.CREDENTIALS_MANAGE, "remove cloud accounts", () -> {
                if (onDeleteAccountRequest != null) onDeleteAccountRequest.accept(deleteTarget);
            });
            menu.getItems().add(deleteItem);

            menu.getItems().add(new SeparatorMenuItem());
        }

        // Add account
        MenuItem addItem = new MenuItem("Add Account...");
        FontIcon addIcon = new FontIcon(FontAwesomeSolid.PLUS_CIRCLE);
        addIcon.setIconSize(14);
        addIcon.setIconColor(Color.web(AppTheme.PRIMARY));
        addItem.setGraphic(addIcon);
        PermissionGuard.guard(addItem, Permission.CREDENTIALS_MANAGE, "add cloud accounts", () -> {
            if (onAddAccountRequest != null) {
                onAddAccountRequest.run();
            }
        });
        menu.getItems().add(addItem);

        // Menu items populated — MenuButton handles display
    }

    private MenuItem createAccountMenuItem(CloudAccount account) {
        MenuItem item = new MenuItem();

        HBox content = new HBox(10);
        content.setAlignment(Pos.CENTER_LEFT);
        content.setPadding(new Insets(4, 0, 4, 0));

        // Status dot
        Circle indicator = new Circle(4);
        AWSSessionManager sessionManager = registry.getSessionManager(account);
        boolean isActive = sessionManager != null && sessionManager.hasActiveSession();
        indicator.setFill(isActive ? Color.web(COLOR_SUCCESS) : Color.web(AppTheme.TEXT_TERTIARY));

        // Account info
        VBox infoBox = new VBox(2);

        Label nameLabel = new Label(account.getDisplayName());
        nameLabel.setStyle("-fx-font-size: 12px; -fx-font-weight: 600; -fx-text-fill: " + AppTheme.TEXT_PRIMARY + ";");

        Label detailLabel = new Label(account.getRegion().id() + (isActive ? " • Connected" : " • Disconnected"));
        detailLabel.setStyle("-fx-font-size: 10px; -fx-text-fill: " + AppTheme.TEXT_TERTIARY + ";");

        infoBox.getChildren().addAll(nameLabel, detailLabel);

        boolean isSelected = account.equals(registry.getActiveAccount());
        if (isSelected) {
            FontIcon checkIcon = new FontIcon(FontAwesomeSolid.CHECK);
            checkIcon.setIconSize(12);
            checkIcon.setIconColor(Color.web(AppTheme.PRIMARY));
            content.getChildren().addAll(indicator, infoBox, new Region(), checkIcon);
            HBox.setHgrow(content.getChildren().get(2), Priority.ALWAYS);
        } else {
            content.getChildren().addAll(indicator, infoBox);
        }

        item.setGraphic(content);
        item.setOnAction(e -> {
            if (!account.equals(registry.getActiveAccount())) {
                registry.setActiveAccount(account);
                updateUI();
            }
            if (!isActive && onConnectRequest != null) {
                onConnectRequest.accept(account);
            }
        });

        return item;
    }

    public void refresh() {
        updateUI();
    }

    private void updateUI() {
        CloudAccount active = registry.getActiveAccount();
        AWSSessionManager sessionManager = registry.getActiveSessionManager();

        if (active == null) {
            accountNameLabel.setText("No accounts");
            accountStatusLabel.setText("Add account");
            statusDot.setFill(Color.web(COLOR_DIM));
            return;
        }

        accountNameLabel.setText(active.getDisplayName());

        boolean isConnected = sessionManager != null && sessionManager.hasActiveSession();
        if (isConnected) {
            java.time.Duration remaining = sessionManager.getRemainingSessionTime();
            long hours = remaining.toHours();
            long minutes = remaining.toMinutesPart();
            long seconds = remaining.toSecondsPart();
            String timeStr = hours > 0
                    ? String.format("%d:%02d:%02d", hours, minutes, seconds)
                    : String.format("%02d:%02d", minutes, seconds);
            accountStatusLabel.setText(active.getRegion().id() + " • " + timeStr);
            accountStatusLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: " + COLOR_SUCCESS + "; -fx-font-weight: 600;");
            statusDot.setFill(Color.web(COLOR_SUCCESS));
        } else {
            accountStatusLabel.setText(active.getRegion().id());
            accountStatusLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: " + COLOR_DIM + ";");
            statusDot.setFill(Color.web(COLOR_DIM));
        }
    }

    private void startStatusTimer() {
        statusTimer = new Timeline(new KeyFrame(Duration.seconds(1), e -> updateUI()));
        statusTimer.setCycleCount(Timeline.INDEFINITE);
        statusTimer.play();
    }

    public void stopTimer() {
        if (statusTimer != null) {
            statusTimer.stop();
        }
    }

    public void setOnConnectRequest(Consumer<CloudAccount> handler) { this.onConnectRequest = handler; }
    public void setOnDisconnectRequest(Consumer<CloudAccount> handler) { this.onDisconnectRequest = handler; }
    public void setOnAddAccountRequest(Runnable handler) { this.onAddAccountRequest = handler; }
    public void setOnEditAccountRequest(Consumer<CloudAccount> handler) { this.onEditAccountRequest = handler; }
    public void setOnDeleteAccountRequest(Consumer<CloudAccount> handler) { this.onDeleteAccountRequest = handler; }
}
