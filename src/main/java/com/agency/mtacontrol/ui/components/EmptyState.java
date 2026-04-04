package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.ui.theme.AppTheme;
import com.agency.mtacontrol.ui.theme.StyleUtils;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import org.kordamp.ikonli.Ikon;
import org.kordamp.ikonli.fontawesome5.FontAwesomeRegular;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

/**
 * Professional empty state component for displaying when no data is available.
 * Provides visual feedback and optional call-to-action buttons.
 */
public class EmptyState extends VBox {

    private final FontIcon icon;
    private final Label titleLabel;
    private final Label descriptionLabel;
    private final HBox actionContainer;
    private final VBox illustrationContainer;

    /**
     * Create an empty state with title only.
     */
    public EmptyState(String title) {
        this(title, null, FontAwesomeRegular.FOLDER_OPEN);
    }

    /**
     * Create an empty state with title and description.
     */
    public EmptyState(String title, String description) {
        this(title, description, FontAwesomeRegular.FOLDER_OPEN);
    }

    /**
     * Create an empty state with title, description, and custom icon.
     */
    public EmptyState(String title, String description, Ikon customIcon) {
        super(AppTheme.SPACING_LG);
        setAlignment(Pos.CENTER);
        setPadding(new Insets(AppTheme.SPACING_XXXL));
        setMinHeight(200);

        // Illustration container
        illustrationContainer = new VBox();
        illustrationContainer.setAlignment(Pos.CENTER);
        illustrationContainer.setMinSize(80, 80);
        illustrationContainer.setMaxSize(80, 80);
        illustrationContainer.setStyle(String.format(
            "-fx-background-color: %s; -fx-background-radius: 40;",
            AppTheme.bgSecondary()
        ));

        // Icon
        icon = new FontIcon(customIcon);
        icon.setIconSize(36);
        icon.setIconColor(Color.web(AppTheme.TEXT_MUTED));
        illustrationContainer.getChildren().add(icon);

        // Title
        titleLabel = new Label(title);
        titleLabel.setStyle(String.format(
            "-fx-font-size: %.0fpx; -fx-font-weight: %s; -fx-text-fill: %s;",
            AppTheme.FONT_LG, AppTheme.FONT_WEIGHT_MEDIUM, AppTheme.textPrimary()
        ));
        titleLabel.setWrapText(true);

        // Description
        descriptionLabel = new Label(description != null ? description : "");
        descriptionLabel.setStyle(String.format(
            "-fx-font-size: %.0fpx; -fx-text-fill: %s;",
            AppTheme.FONT_BASE, AppTheme.textSecondary()
        ));
        descriptionLabel.setWrapText(true);
        descriptionLabel.setMaxWidth(400);
        descriptionLabel.setVisible(description != null && !description.isEmpty());
        descriptionLabel.setManaged(description != null && !description.isEmpty());

        // Action buttons container
        actionContainer = new HBox(AppTheme.SPACING_MD);
        actionContainer.setAlignment(Pos.CENTER);
        actionContainer.setVisible(false);
        actionContainer.setManaged(false);

        getChildren().addAll(illustrationContainer, titleLabel, descriptionLabel, actionContainer);
    }

    // ==================== Customization ====================

    /**
     * Set the icon.
     */
    public EmptyState setIcon(Ikon newIcon) {
        icon.setIconCode(newIcon);
        return this;
    }

    /**
     * Set the icon size.
     */
    public EmptyState setIconSize(int size) {
        icon.setIconSize(size);
        return this;
    }

    /**
     * Set the icon color.
     */
    public EmptyState setIconColor(String hexColor) {
        icon.setIconColor(Color.web(hexColor));
        illustrationContainer.setStyle(String.format(
            "-fx-background-color: %s20; -fx-background-radius: 40;",
            hexColor
        ));
        return this;
    }

    /**
     * Set the title text.
     */
    public EmptyState setTitle(String title) {
        titleLabel.setText(title);
        return this;
    }

    /**
     * Set the description text.
     */
    public EmptyState setDescription(String description) {
        descriptionLabel.setText(description);
        descriptionLabel.setVisible(description != null && !description.isEmpty());
        descriptionLabel.setManaged(description != null && !description.isEmpty());
        return this;
    }

    // ==================== Actions ====================

    /**
     * Add a primary action button.
     */
    public EmptyState addPrimaryAction(String label, Runnable action) {
        Button btn = new Button(label);
        StyleUtils.applyPrimaryButton(btn);
        btn.setOnAction(e -> action.run());
        addAction(btn);
        return this;
    }

    /**
     * Add a secondary action button.
     */
    public EmptyState addSecondaryAction(String label, Runnable action) {
        Button btn = new Button(label);
        StyleUtils.applySecondaryButton(btn);
        btn.setOnAction(e -> action.run());
        addAction(btn);
        return this;
    }

    /**
     * Add a link button action.
     */
    public EmptyState addLinkAction(String label, Runnable action) {
        Button btn = new Button(label);
        StyleUtils.applyLinkButton(btn);
        btn.setOnAction(e -> action.run());
        addAction(btn);
        return this;
    }

    /**
     * Add a custom button.
     */
    public EmptyState addAction(Button button) {
        actionContainer.getChildren().add(button);
        actionContainer.setVisible(true);
        actionContainer.setManaged(true);
        return this;
    }

    /**
     * Clear all actions.
     */
    public EmptyState clearActions() {
        actionContainer.getChildren().clear();
        actionContainer.setVisible(false);
        actionContainer.setManaged(false);
        return this;
    }

    // ==================== Presets ====================

    /**
     * Create an empty state for no search results.
     */
    public static EmptyState noSearchResults() {
        return new EmptyState(
            "No results found",
            "Try adjusting your search or filter criteria",
            FontAwesomeSolid.SEARCH
        ).setIconColor(AppTheme.INFO);
    }

    /**
     * Create an empty state for no search results with clear filter action.
     */
    public static EmptyState noSearchResults(Runnable clearFilters) {
        return noSearchResults()
            .addSecondaryAction("Clear Filters", clearFilters);
    }

    /**
     * Create an empty state for empty table.
     */
    public static EmptyState emptyTable(String itemType) {
        return new EmptyState(
            "No " + itemType.toLowerCase() + " yet",
            "Get started by adding your first " + itemType.toLowerCase(),
            FontAwesomeRegular.FOLDER_OPEN
        );
    }

    /**
     * Create an empty state for empty table with add action.
     */
    public static EmptyState emptyTable(String itemType, Runnable addAction) {
        return emptyTable(itemType)
            .addPrimaryAction("Add " + itemType, addAction);
    }

    /**
     * Create an empty state for no instances.
     */
    public static EmptyState noInstances() {
        return new EmptyState(
            "No instances available",
            "Launch new instances from AWS Console or connect existing accounts",
            FontAwesomeSolid.SERVER
        ).setIconColor(AppTheme.WARNING);
    }

    /**
     * Create an empty state for no connection.
     */
    public static EmptyState noConnection() {
        return new EmptyState(
            "No connection",
            "Please check your internet connection and try again",
            FontAwesomeSolid.WIFI
        ).setIconColor(AppTheme.DANGER);
    }

    /**
     * Create an empty state for no connection with retry action.
     */
    public static EmptyState noConnection(Runnable retryAction) {
        return noConnection()
            .addPrimaryAction("Retry", retryAction);
    }

    /**
     * Create an empty state for error.
     */
    public static EmptyState error(String message) {
        return new EmptyState(
            "Something went wrong",
            message,
            FontAwesomeSolid.EXCLAMATION_TRIANGLE
        ).setIconColor(AppTheme.DANGER);
    }

    /**
     * Create an empty state for error with retry action.
     */
    public static EmptyState error(String message, Runnable retryAction) {
        return error(message)
            .addPrimaryAction("Try Again", retryAction);
    }

    /**
     * Create an empty state for loading failure.
     */
    public static EmptyState loadingFailed(Runnable retryAction) {
        return new EmptyState(
            "Failed to load data",
            "An error occurred while loading. Please try again.",
            FontAwesomeSolid.EXCLAMATION_CIRCLE
        ).setIconColor(AppTheme.DANGER)
         .addPrimaryAction("Retry", retryAction);
    }

    /**
     * Create an empty state for no access.
     */
    public static EmptyState noAccess() {
        return new EmptyState(
            "Access denied",
            "You don't have permission to view this content",
            FontAwesomeSolid.LOCK
        ).setIconColor(AppTheme.WARNING);
    }

    /**
     * Create an empty state for coming soon.
     */
    public static EmptyState comingSoon() {
        return new EmptyState(
            "Coming soon",
            "This feature is currently under development",
            FontAwesomeSolid.ROCKET
        ).setIconColor(AppTheme.ACCENT);
    }

    /**
     * Create an empty state for no notifications.
     */
    public static EmptyState noNotifications() {
        return new EmptyState(
            "All caught up!",
            "You have no new notifications",
            FontAwesomeRegular.BELL
        ).setIconColor(AppTheme.SUCCESS);
    }

    /**
     * Create an empty state for no cloud accounts.
     */
    public static EmptyState noCloudAccounts(Runnable addAccountAction) {
        return new EmptyState(
            "No cloud accounts connected",
            "Connect your AWS or Azure accounts to manage your cloud resources",
            FontAwesomeSolid.CLOUD
        ).setIconColor(AppTheme.PRIMARY)
         .addPrimaryAction("Add Cloud Account", addAccountAction);
    }

    /**
     * Create an empty state for no IP addresses.
     */
    public static EmptyState noIpAddresses() {
        return new EmptyState(
            "No IP addresses",
            "Allocate Elastic IPs or assign secondary IPs to your instances",
            FontAwesomeSolid.NETWORK_WIRED
        ).setIconColor(AppTheme.PRIMARY);
    }

    /**
     * Create an empty state for selection required.
     */
    public static EmptyState selectionRequired(String itemType) {
        return new EmptyState(
            "Select " + itemType.toLowerCase(),
            "Select one or more " + itemType.toLowerCase() + " to perform actions",
            FontAwesomeSolid.HAND_POINTER
        ).setIconColor(AppTheme.INFO);
    }

    /**
     * Create a compact empty state (less padding).
     */
    public EmptyState compact() {
        setPadding(new Insets(AppTheme.SPACING_XL));
        setSpacing(AppTheme.SPACING_MD);
        illustrationContainer.setMinSize(60, 60);
        illustrationContainer.setMaxSize(60, 60);
        icon.setIconSize(28);
        titleLabel.setStyle(String.format(
            "-fx-font-size: %.0fpx; -fx-font-weight: %s; -fx-text-fill: %s;",
            AppTheme.FONT_BASE, AppTheme.FONT_WEIGHT_MEDIUM, AppTheme.textPrimary()
        ));
        descriptionLabel.setStyle(String.format(
            "-fx-font-size: %.0fpx; -fx-text-fill: %s;",
            AppTheme.FONT_SM, AppTheme.textSecondary()
        ));
        return this;
    }

    /**
     * Create an inline empty state (horizontal layout).
     */
    public static HBox inline(String message, Ikon icon) {
        HBox container = new HBox(AppTheme.SPACING_MD);
        container.setAlignment(Pos.CENTER);
        container.setPadding(new Insets(AppTheme.SPACING_LG));

        FontIcon fontIcon = new FontIcon(icon);
        fontIcon.setIconSize(AppTheme.ICON_BASE);
        fontIcon.setIconColor(Color.web(AppTheme.TEXT_MUTED));

        Label label = new Label(message);
        label.setStyle(String.format(
            "-fx-font-size: %.0fpx; -fx-text-fill: %s;",
            AppTheme.FONT_SM, AppTheme.textTertiary()
        ));

        container.getChildren().addAll(fontIcon, label);
        return container;
    }
}
