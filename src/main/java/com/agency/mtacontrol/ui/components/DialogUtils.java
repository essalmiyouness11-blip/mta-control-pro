package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.service.OperationManager;
import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.stage.Modality;
import javafx.stage.StageStyle;
import org.kordamp.ikonli.Ikon;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javafx.stage.Window;

import java.util.Optional;

/**
 * Utility class for creating standardized dialogs with consistent styling.
 * Use these methods instead of creating Alert dialogs directly.
 */
public class DialogUtils {

    private static final Logger logger = LoggerFactory.getLogger(DialogUtils.class);

    // Standard colors (from centralized AppTheme)
    private static final String COLOR_PRIMARY = AppTheme.PRIMARY;
    private static final String COLOR_SUCCESS = AppTheme.SUCCESS;
    private static final String COLOR_WARNING = AppTheme.WARNING;
    private static final String COLOR_DANGER = AppTheme.DANGER;
    private static final String COLOR_INFO = AppTheme.INFO;
    private static final String COLOR_TEXT = AppTheme.TEXT_PRIMARY;
    private static final String COLOR_TEXT_SUBTLE = AppTheme.TEXT_SECONDARY;
    private static final String COLOR_BORDER = AppTheme.BORDER;
    private static final String COLOR_BACKGROUND = AppTheme.SURFACE;
    private static final String COLOR_BACKGROUND_SUBTLE = AppTheme.BG_SECONDARY;

    private DialogUtils() {
        // Utility class
    }

    // ===== Information Dialogs =====

    /**
     * Show an information dialog.
     */
    public static void showInfo(String title, String header, String content) {
        showStyledAlert(Alert.AlertType.INFORMATION, title, header, content,
                FontAwesomeSolid.INFO_CIRCLE, COLOR_INFO, AppTheme.INFO_BG);
    }

    /**
     * Show a success dialog.
     */
    public static void showSuccess(String title, String header, String content) {
        showStyledAlert(Alert.AlertType.INFORMATION, title, header, content,
                FontAwesomeSolid.CHECK_CIRCLE, COLOR_SUCCESS, AppTheme.SUCCESS_BG);
    }

    /**
     * Show a warning dialog.
     */
    public static void showWarning(String title, String header, String content) {
        showStyledAlert(Alert.AlertType.WARNING, title, header, content,
                FontAwesomeSolid.EXCLAMATION_TRIANGLE, COLOR_WARNING, AppTheme.WARNING_BG);
    }

    /**
     * Show an error dialog.
     */
    public static void showError(String title, String header, String content) {
        showStyledAlert(Alert.AlertType.ERROR, title, header, content,
                FontAwesomeSolid.TIMES_CIRCLE, COLOR_DANGER, AppTheme.DANGER_BG);
    }

    // ===== Confirmation Dialogs =====

    /**
     * Show a confirmation dialog with Yes/No buttons.
     */
    public static boolean showConfirmation(String title, String header, String content) {
        Alert alert = createStyledAlert(Alert.AlertType.CONFIRMATION, title, header, content,
                FontAwesomeSolid.QUESTION_CIRCLE, COLOR_PRIMARY, AppTheme.INFO_BG);

        alert.getButtonTypes().clear();
        ButtonType yesButton = new ButtonType("Yes", ButtonBar.ButtonData.YES);
        ButtonType noButton = new ButtonType("No", ButtonBar.ButtonData.NO);
        alert.getButtonTypes().addAll(yesButton, noButton);

        styleDialogButtons(alert);

        Optional<ButtonType> result = alert.showAndWait();
        return result.isPresent() && result.get() == yesButton;
    }

    /**
     * Show a confirmation dialog with custom button text.
     */
    public static boolean showConfirmation(String title, String header, String content,
                                           String confirmText, String cancelText) {
        return showConfirmation(title, header, content, confirmText, cancelText, null);
    }

    /**
     * Show a confirmation dialog with custom button text and owner window.
     */
    public static boolean showConfirmation(String title, String header, String content,
                                           String confirmText, String cancelText, Window owner) {
        Alert alert = createStyledAlert(Alert.AlertType.CONFIRMATION, title, header, content,
                FontAwesomeSolid.QUESTION_CIRCLE, COLOR_PRIMARY, AppTheme.INFO_BG, owner);

        alert.getButtonTypes().clear();
        ButtonType confirmButton = new ButtonType(confirmText, ButtonBar.ButtonData.YES);
        ButtonType cancelButton = new ButtonType(cancelText, ButtonBar.ButtonData.NO);
        alert.getButtonTypes().addAll(confirmButton, cancelButton);

        styleDialogButtons(alert);

        Optional<ButtonType> result = alert.showAndWait();
        return result.isPresent() && result.get() == confirmButton;
    }

    /**
     * Show a dangerous action confirmation (red confirm button).
     */
    public static boolean showDangerConfirmation(String title, String header, String content,
                                                  String dangerActionText) {
        return showDangerConfirmation(title, header, content, dangerActionText, null);
    }

    /**
     * Show a dangerous action confirmation with owner window.
     */
    public static boolean showDangerConfirmation(String title, String header, String content,
                                                  String dangerActionText, Window owner) {
        Alert alert = createStyledAlert(Alert.AlertType.WARNING, title, header, content,
                FontAwesomeSolid.EXCLAMATION_TRIANGLE, COLOR_DANGER, AppTheme.DANGER_BG, owner);

        alert.getButtonTypes().clear();
        ButtonType dangerButton = new ButtonType(dangerActionText, ButtonBar.ButtonData.YES);
        ButtonType cancelButton = new ButtonType("Cancel", ButtonBar.ButtonData.NO);
        alert.getButtonTypes().addAll(dangerButton, cancelButton);

        // Style buttons
        DialogPane dialogPane = alert.getDialogPane();
        Button dangerBtn = (Button) dialogPane.lookupButton(dangerButton);
        if (dangerBtn != null) {
            dangerBtn.setStyle("-fx-background-color: " + COLOR_DANGER + "; -fx-text-fill: white; " +
                    "-fx-font-size: 13px; -fx-font-weight: 600; -fx-background-radius: 4; " +
                    "-fx-padding: 8 16; -fx-cursor: hand; -fx-min-width: 80;");
        }
        Button cancelBtn = (Button) dialogPane.lookupButton(cancelButton);
        if (cancelBtn != null) {
            styleSecondaryButton(cancelBtn);
        }

        Optional<ButtonType> result = alert.showAndWait();
        return result.isPresent() && result.get() == dangerButton;
    }

    // ===== Input Dialogs =====

    /**
     * Show a text input dialog.
     */
    public static Optional<String> showTextInput(String title, String header, String content,
                                                   String defaultValue) {
        TextInputDialog dialog = new TextInputDialog(defaultValue != null ? defaultValue : "");
        dialog.setTitle(title);
        dialog.setHeaderText(header);
        dialog.setContentText(content);
        dialog.initModality(Modality.APPLICATION_MODAL);

        styleTextInputDialog(dialog);

        return dialog.showAndWait();
    }

    /**
     * Show a choice dialog.
     */
    @SuppressWarnings("unchecked")
    public static <T> Optional<T> showChoice(String title, String header, String content,
                                              T defaultChoice, T... choices) {
        ChoiceDialog<T> dialog = new ChoiceDialog<>(defaultChoice, choices);
        dialog.setTitle(title);
        dialog.setHeaderText(header);
        dialog.setContentText(content);
        dialog.initModality(Modality.APPLICATION_MODAL);

        styleChoiceDialog(dialog);

        return dialog.showAndWait();
    }

    // ===== Progress Dialog =====

    /**
     * Create a progress dialog (returns the alert for manual control).
     */
    public static Alert createProgressDialog(String title, String message) {
        Alert alert = new Alert(Alert.AlertType.NONE);
        alert.setTitle(title);
        alert.initModality(Modality.APPLICATION_MODAL);
        alert.initStyle(StageStyle.UTILITY);

        VBox content = new VBox(16);
        content.setAlignment(Pos.CENTER);
        content.setPadding(new Insets(20));

        ProgressIndicator progress = new ProgressIndicator();
        progress.setPrefSize(48, 48);

        Label messageLabel = new Label(message);
        messageLabel.setStyle("-fx-font-size: 13px; -fx-text-fill: " + COLOR_TEXT + ";");

        content.getChildren().addAll(progress, messageLabel);

        DialogPane dialogPane = alert.getDialogPane();
        dialogPane.setContent(content);
        dialogPane.setStyle("-fx-background-color: " + COLOR_BACKGROUND + ";");
        dialogPane.getButtonTypes().add(ButtonType.CANCEL);

        Button cancelBtn = (Button) dialogPane.lookupButton(ButtonType.CANCEL);
        if (cancelBtn != null) {
            styleSecondaryButton(cancelBtn);
        }

        return alert;
    }

    // ===== Helper Methods =====

    private static void showStyledAlert(Alert.AlertType type, String title, String header,
                                         String content, Ikon icon, String iconColor, String bgColor) {
        Alert alert = createStyledAlert(type, title, header, content, icon, iconColor, bgColor);
        styleDialogButtons(alert);
        alert.showAndWait();
    }

    private static Alert createStyledAlert(Alert.AlertType type, String title, String header,
                                            String content, Ikon icon, String iconColor, String bgColor) {
        return createStyledAlert(type, title, header, content, icon, iconColor, bgColor, null);
    }

    private static Alert createStyledAlert(Alert.AlertType type, String title, String header,
                                            String content, Ikon icon, String iconColor, String bgColor,
                                            Window owner) {
        Alert alert = new Alert(type);
        alert.setTitle(title);
        alert.initModality(Modality.APPLICATION_MODAL);
        if (owner != null) {
            alert.initOwner(owner);
        }

        DialogPane dialogPane = alert.getDialogPane();
        dialogPane.setStyle("-fx-background-color: " + COLOR_BACKGROUND + ";");
        dialogPane.setMinWidth(400);

        // Custom header with icon
        HBox headerBox = new HBox(12);
        headerBox.setAlignment(Pos.CENTER_LEFT);
        headerBox.setPadding(new Insets(20, 24, 16, 24));
        headerBox.setStyle("-fx-background-color: " + bgColor + ";");

        FontIcon headerIcon = new FontIcon(icon);
        headerIcon.setIconSize(24);
        headerIcon.setIconColor(Color.web(iconColor));

        VBox textBox = new VBox(4);
        Label headerLabel = new Label(header);
        headerLabel.setStyle("-fx-font-size: 16px; -fx-font-weight: bold; -fx-text-fill: " + COLOR_TEXT + ";");
        headerLabel.setWrapText(true);

        textBox.getChildren().add(headerLabel);

        if (content != null && !content.isEmpty()) {
            Label contentLabel = new Label(content);
            contentLabel.setStyle("-fx-font-size: 13px; -fx-text-fill: " + COLOR_TEXT_SUBTLE + ";");
            contentLabel.setWrapText(true);
            textBox.getChildren().add(contentLabel);
        }

        HBox.setHgrow(textBox, Priority.ALWAYS);
        headerBox.getChildren().addAll(headerIcon, textBox);

        dialogPane.setHeader(headerBox);
        dialogPane.setContent(null); // We put content in header
        dialogPane.setGraphic(null);

        return alert;
    }

    private static void styleDialogButtons(Alert alert) {
        DialogPane dialogPane = alert.getDialogPane();

        for (ButtonType buttonType : alert.getButtonTypes()) {
            Button button = (Button) dialogPane.lookupButton(buttonType);
            if (button != null) {
                if (buttonType == ButtonType.OK || buttonType == ButtonType.YES ||
                    buttonType.getButtonData() == ButtonBar.ButtonData.YES ||
                    buttonType.getButtonData() == ButtonBar.ButtonData.OK_DONE) {
                    stylePrimaryButton(button);
                } else {
                    styleSecondaryButton(button);
                }
            }
        }
    }

    private static void stylePrimaryButton(Button button) {
        button.setStyle("-fx-background-color: " + COLOR_PRIMARY + "; -fx-text-fill: white; " +
                "-fx-font-size: 13px; -fx-font-weight: 600; -fx-background-radius: 4; " +
                "-fx-padding: 8 16; -fx-cursor: hand; -fx-min-width: 80;");

        button.setOnMouseEntered(e -> button.setStyle(
                "-fx-background-color: " + AppTheme.PRIMARY_HOVER + "; -fx-text-fill: white; " +
                "-fx-font-size: 13px; -fx-font-weight: 600; -fx-background-radius: 4; " +
                "-fx-padding: 8 16; -fx-cursor: hand; -fx-min-width: 80;"));

        button.setOnMouseExited(e -> button.setStyle(
                "-fx-background-color: " + COLOR_PRIMARY + "; -fx-text-fill: white; " +
                "-fx-font-size: 13px; -fx-font-weight: 600; -fx-background-radius: 4; " +
                "-fx-padding: 8 16; -fx-cursor: hand; -fx-min-width: 80;"));
    }

    private static void styleSecondaryButton(Button button) {
        button.setStyle("-fx-background-color: white; -fx-text-fill: " + COLOR_TEXT + "; " +
                "-fx-font-size: 13px; -fx-font-weight: 600; -fx-background-radius: 4; " +
                "-fx-border-color: " + COLOR_BORDER + "; -fx-border-radius: 4; " +
                "-fx-padding: 8 16; -fx-cursor: hand; -fx-min-width: 80;");

        button.setOnMouseEntered(e -> button.setStyle(
                "-fx-background-color: " + COLOR_BACKGROUND_SUBTLE + "; -fx-text-fill: " + COLOR_TEXT + "; " +
                "-fx-font-size: 13px; -fx-font-weight: 600; -fx-background-radius: 4; " +
                "-fx-border-color: " + AppTheme.NEUTRAL_LIGHT + "; -fx-border-radius: 4; " +
                "-fx-padding: 8 16; -fx-cursor: hand; -fx-min-width: 80;"));

        button.setOnMouseExited(e -> button.setStyle(
                "-fx-background-color: white; -fx-text-fill: " + COLOR_TEXT + "; " +
                "-fx-font-size: 13px; -fx-font-weight: 600; -fx-background-radius: 4; " +
                "-fx-border-color: " + COLOR_BORDER + "; -fx-border-radius: 4; " +
                "-fx-padding: 8 16; -fx-cursor: hand; -fx-min-width: 80;"));
    }

    private static void styleTextInputDialog(TextInputDialog dialog) {
        DialogPane dialogPane = dialog.getDialogPane();
        dialogPane.setStyle("-fx-background-color: " + COLOR_BACKGROUND + ";");

        // Style the text field
        TextField editor = dialog.getEditor();
        if (editor != null) {
            editor.setStyle("-fx-font-size: 13px; -fx-padding: 8 12; " +
                    "-fx-background-color: white; -fx-border-color: " + COLOR_BORDER + "; " +
                    "-fx-border-radius: 4; -fx-background-radius: 4;");
            editor.setPrefHeight(36);
        }

        // Style buttons
        for (ButtonType buttonType : dialog.getDialogPane().getButtonTypes()) {
            Button button = (Button) dialogPane.lookupButton(buttonType);
            if (button != null) {
                if (buttonType == ButtonType.OK) {
                    stylePrimaryButton(button);
                } else {
                    styleSecondaryButton(button);
                }
            }
        }
    }

    private static void styleChoiceDialog(ChoiceDialog<?> dialog) {
        DialogPane dialogPane = dialog.getDialogPane();
        dialogPane.setStyle("-fx-background-color: " + COLOR_BACKGROUND + ";");

        // Style buttons
        for (ButtonType buttonType : dialog.getDialogPane().getButtonTypes()) {
            Button button = (Button) dialogPane.lookupButton(buttonType);
            if (button != null) {
                if (buttonType == ButtonType.OK) {
                    stylePrimaryButton(button);
                } else {
                    styleSecondaryButton(button);
                }
            }
        }
    }

    // ===== Error Handling Utilities =====

    /**
     * Handle an error: log it and show a toast notification to the user.
     * Ensures no error is silently swallowed.
     */
    public static void handleError(String context, Exception exception) {
        handleError(context, exception, null);
    }

    /**
     * Handle an error: log it, add to operation if provided, and show a toast.
     */
    public static void handleError(String context, Exception exception, OperationManager.Operation operation) {
        String message = exception.getMessage() != null ? exception.getMessage() : exception.getClass().getSimpleName();
        String fullMessage = context + ": " + message;

        logger.error(fullMessage, exception);

        if (operation != null) {
            operation.addError(fullMessage);
        }

        Platform.runLater(() ->
            ToastNotification.error(fullMessage)
        );
    }

    /**
     * Handle an error with a custom message (no exception).
     */
    public static void handleError(String context, String errorMessage) {
        handleError(context, errorMessage, null);
    }

    /**
     * Handle an error with a custom message: log it, add to operation, show toast.
     */
    public static void handleError(String context, String errorMessage, OperationManager.Operation operation) {
        String fullMessage = context + ": " + errorMessage;

        logger.error(fullMessage);

        if (operation != null) {
            operation.addError(fullMessage);
        }

        Platform.runLater(() ->
            ToastNotification.error(fullMessage)
        );
    }
}
