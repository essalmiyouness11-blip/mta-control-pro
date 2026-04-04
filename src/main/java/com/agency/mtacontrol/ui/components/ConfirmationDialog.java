package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.ui.theme.AppTheme;
import com.agency.mtacontrol.ui.theme.StyleUtils;
import javafx.scene.Node;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.stage.Modality;
import javafx.stage.StageStyle;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import java.util.Optional;

/**
 * Standardized confirmation dialog for destructive or important actions.
 * Provides consistent styling and user experience across the application.
 */
public class ConfirmationDialog extends Dialog<Boolean> {

    public enum ConfirmationType {
        DANGER("Delete", FontAwesomeSolid.EXCLAMATION_TRIANGLE, AppTheme.DANGER, AppTheme.DANGER_BG),
        WARNING("Confirm", FontAwesomeSolid.EXCLAMATION_CIRCLE, AppTheme.WARNING, AppTheme.WARNING_BG),
        INFO("Confirm", FontAwesomeSolid.INFO_CIRCLE, AppTheme.PRIMARY, AppTheme.INFO_BG),
        SUCCESS("Confirm", FontAwesomeSolid.CHECK_CIRCLE, AppTheme.SUCCESS, AppTheme.SUCCESS_BG);

        private final String defaultAction;
        private final FontAwesomeSolid icon;
        private final String color;
        private final String bgColor;

        ConfirmationType(String action, FontAwesomeSolid icon, String color, String bgColor) {
            this.defaultAction = action;
            this.icon = icon;
            this.color = color;
            this.bgColor = bgColor;
        }

        public String getDefaultAction() {
            return defaultAction;
        }

        public FontAwesomeSolid getIcon() {
            return icon;
        }

        public String getColor() {
            return color;
        }

        public String getBgColor() {
            return bgColor;
        }
    }

    private boolean confirmed = false;
    private final VBox contentContainer;
    private CheckBox confirmCheckbox;

    /**
     * Create a confirmation dialog.
     */
    public ConfirmationDialog(String title, String message, ConfirmationType type) {
        this(title, message, type, type.getDefaultAction(), "Cancel");
    }

    /**
     * Create a confirmation dialog with custom button labels.
     */
    public ConfirmationDialog(String title, String message, ConfirmationType type,
                              String confirmLabel, String cancelLabel) {
        super();
        initModality(Modality.APPLICATION_MODAL);
        initStyle(StageStyle.DECORATED);
        setTitle(title);
        setResizable(false);

        DialogPane dialogPane = getDialogPane();
        dialogPane.setStyle("-fx-background-color: " + AppTheme.surface() + ";");
        dialogPane.setMinWidth(400);
        dialogPane.setMaxWidth(500);

        // Main layout
        VBox mainLayout = new VBox(0);

        // Header with icon
        HBox header = new HBox(AppTheme.SPACING_LG);
        header.setAlignment(Pos.TOP_LEFT);
        header.setPadding(new Insets(AppTheme.SPACING_XL));

        // Icon container
        StackPane iconContainer = new StackPane();
        iconContainer.setMinSize(48, 48);
        iconContainer.setMaxSize(48, 48);
        iconContainer.setStyle(String.format(
            "-fx-background-color: %s; -fx-background-radius: 24;",
            type.getBgColor()
        ));

        FontIcon icon = new FontIcon(type.getIcon());
        icon.setIconSize(AppTheme.ICON_XL);
        icon.setIconColor(Color.web(type.getColor()));
        iconContainer.getChildren().add(icon);

        // Title and message
        VBox textContent = new VBox(AppTheme.SPACING_SM);
        textContent.setAlignment(Pos.TOP_LEFT);
        HBox.setHgrow(textContent, Priority.ALWAYS);

        Label titleLabel = new Label(title);
        titleLabel.setStyle(String.format(
            "-fx-font-size: %.0fpx; -fx-font-weight: %s; -fx-text-fill: %s;",
            AppTheme.FONT_LG, AppTheme.FONT_WEIGHT_SEMIBOLD, AppTheme.textPrimary()
        ));

        Label messageLabel = new Label(message);
        messageLabel.setWrapText(true);
        messageLabel.setStyle(String.format(
            "-fx-font-size: %.0fpx; -fx-text-fill: %s;",
            AppTheme.FONT_BASE, AppTheme.textSecondary()
        ));

        textContent.getChildren().addAll(titleLabel, messageLabel);
        header.getChildren().addAll(iconContainer, textContent);

        // Content container for additional content
        contentContainer = new VBox(AppTheme.SPACING_MD);
        contentContainer.setPadding(new Insets(0, AppTheme.SPACING_XL, AppTheme.SPACING_LG, AppTheme.SPACING_XL));

        // Footer with buttons
        HBox footer = new HBox(AppTheme.SPACING_MD);
        footer.setAlignment(Pos.CENTER_RIGHT);
        footer.setPadding(new Insets(AppTheme.SPACING_LG, AppTheme.SPACING_XL, AppTheme.SPACING_XL, AppTheme.SPACING_XL));
        footer.setStyle(String.format(
            "-fx-background-color: %s; -fx-border-color: %s; -fx-border-width: 1 0 0 0;",
            AppTheme.bgSecondary(), AppTheme.border()
        ));

        Button cancelBtn = new Button(cancelLabel);
        StyleUtils.applySecondaryButton(cancelBtn);
        cancelBtn.setMinWidth(80);
        cancelBtn.setOnAction(e -> {
            confirmed = false;
            close();
        });

        Button confirmBtn = new Button(confirmLabel);
        confirmBtn.setMinWidth(80);
        switch (type) {
            case DANGER -> StyleUtils.applyDangerButton(confirmBtn);
            case WARNING -> StyleUtils.applyWarningButton(confirmBtn);
            case SUCCESS -> StyleUtils.applySuccessButton(confirmBtn);
            default -> StyleUtils.applyPrimaryButton(confirmBtn);
        }
        confirmBtn.setOnAction(e -> {
            if (confirmCheckbox != null && !confirmCheckbox.isSelected()) {
                confirmCheckbox.setStyle(confirmCheckbox.getStyle() +
                    "-fx-border-color: " + AppTheme.DANGER + "; -fx-border-width: 2;");
                return;
            }
            confirmed = true;
            close();
        });

        footer.getChildren().addAll(cancelBtn, confirmBtn);

        mainLayout.getChildren().addAll(header, contentContainer, footer);
        dialogPane.setContent(mainLayout);

        // Remove default header
        dialogPane.setHeaderText(null);
        dialogPane.setGraphic(null);

        // Add a hidden CLOSE ButtonType so Dialog.close() and the X button work.
        // Without this, JavaFX Dialog won't allow closing via close() or window X.
        dialogPane.getButtonTypes().add(ButtonType.CLOSE);
        Node closeNode = dialogPane.lookupButton(ButtonType.CLOSE);
        if (closeNode != null) {
            closeNode.setManaged(false);
            closeNode.setVisible(false);
        }

        setResultConverter(dialogButton -> confirmed);
    }

    /**
     * Add a checkbox that must be checked before confirming.
     * Useful for destructive operations.
     */
    public ConfirmationDialog requireConfirmation(String checkboxText) {
        confirmCheckbox = new CheckBox(checkboxText);
        confirmCheckbox.setStyle(String.format(
            "-fx-font-size: %.0fpx; -fx-text-fill: %s;",
            AppTheme.FONT_MD, AppTheme.textPrimary()
        ));
        contentContainer.getChildren().add(confirmCheckbox);
        return this;
    }

    /**
     * Add a text field for confirmation (e.g., type name to delete).
     */
    public ConfirmationDialog requireTextConfirmation(String promptText, String expectedText) {
        VBox fieldContainer = new VBox(AppTheme.SPACING_SM);

        Label promptLabel = new Label(promptText);
        promptLabel.setStyle(String.format(
            "-fx-font-size: %.0fpx; -fx-text-fill: %s;",
            AppTheme.FONT_SM, AppTheme.textSecondary()
        ));

        TextField confirmField = new TextField();
        confirmField.setPromptText(expectedText);
        StyleUtils.applyTextField(confirmField);

        Label hintLabel = new Label("Type \"" + expectedText + "\" to confirm");
        hintLabel.setStyle(String.format(
            "-fx-font-size: %.0fpx; -fx-text-fill: %s; -fx-font-style: italic;",
            AppTheme.FONT_XS, AppTheme.TEXT_MUTED
        ));

        fieldContainer.getChildren().addAll(promptLabel, confirmField, hintLabel);
        contentContainer.getChildren().add(fieldContainer);

        // Update confirm button to validate text
        Button confirmBtn = (Button) getDialogPane().lookupAll(".button").stream()
            .filter(n -> n instanceof Button btn && !btn.getText().equals("Cancel"))
            .findFirst()
            .orElse(null);

        if (confirmBtn != null) {
            confirmBtn.disableProperty().bind(
                confirmField.textProperty().isNotEqualTo(expectedText)
            );
        }

        return this;
    }

    /**
     * Add a warning message box.
     */
    public ConfirmationDialog addWarning(String warningMessage) {
        HBox warningBox = StyleUtils.createWarningBox(warningMessage);
        contentContainer.getChildren().add(warningBox);
        return this;
    }

    /**
     * Add an info message box.
     */
    public ConfirmationDialog addInfo(String infoMessage) {
        HBox infoBox = StyleUtils.createInfoBox(infoMessage);
        contentContainer.getChildren().add(infoBox);
        return this;
    }

    /**
     * Add custom content to the dialog.
     */
    public ConfirmationDialog addContent(javafx.scene.Node content) {
        contentContainer.getChildren().add(content);
        return this;
    }

    // ==================== Static Factory Methods ====================

    /**
     * Show a simple confirmation dialog and return the result.
     */
    public static boolean show(String title, String message, ConfirmationType type) {
        ConfirmationDialog dialog = new ConfirmationDialog(title, message, type);
        Optional<Boolean> result = dialog.showAndWait();
        return result.orElse(false);
    }

    /**
     * Show a danger confirmation dialog.
     */
    public static boolean showDanger(String title, String message) {
        return show(title, message, ConfirmationType.DANGER);
    }

    /**
     * Show a warning confirmation dialog.
     */
    public static boolean showWarning(String title, String message) {
        return show(title, message, ConfirmationType.WARNING);
    }

    /**
     * Show an info confirmation dialog.
     */
    public static boolean showInfo(String title, String message) {
        return show(title, message, ConfirmationType.INFO);
    }

    /**
     * Show a delete confirmation dialog with checkbox.
     */
    public static boolean showDeleteConfirmation(String itemName) {
        ConfirmationDialog dialog = new ConfirmationDialog(
            "Delete " + itemName + "?",
            "This action cannot be undone. The " + itemName.toLowerCase() + " will be permanently deleted.",
            ConfirmationType.DANGER,
            "Delete",
            "Cancel"
        );
        dialog.requireConfirmation("I understand this action cannot be undone");

        Optional<Boolean> result = dialog.showAndWait();
        return result.orElse(false);
    }

    /**
     * Show a delete confirmation dialog with text confirmation.
     */
    public static boolean showDeleteConfirmationWithText(String itemName, String confirmText) {
        ConfirmationDialog dialog = new ConfirmationDialog(
            "Delete " + itemName + "?",
            "This is a destructive action. To confirm, please type the name below.",
            ConfirmationType.DANGER,
            "Delete",
            "Cancel"
        );
        dialog.requireTextConfirmation("Enter name to confirm deletion:", confirmText);

        Optional<Boolean> result = dialog.showAndWait();
        return result.orElse(false);
    }

    /**
     * Show a bulk operation confirmation.
     */
    public static boolean showBulkConfirmation(String action, int count, String itemType) {
        ConfirmationDialog dialog = new ConfirmationDialog(
            action + " " + count + " " + itemType + "?",
            "You are about to " + action.toLowerCase() + " " + count + " " + itemType.toLowerCase() + ".",
            ConfirmationType.WARNING,
            action,
            "Cancel"
        );
        dialog.addWarning("This action will affect all selected items.");

        Optional<Boolean> result = dialog.showAndWait();
        return result.orElse(false);
    }

    /**
     * Show a discard changes confirmation.
     */
    public static boolean showDiscardChanges() {
        return show(
            "Discard Changes?",
            "You have unsaved changes. Are you sure you want to discard them?",
            ConfirmationType.WARNING
        );
    }
}
