package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import org.kordamp.ikonli.Ikon;
import org.kordamp.ikonli.javafx.FontIcon;

/**
 * Utility for applying consistent professional styling to any Dialog
 * without requiring BaseDialog inheritance.
 */
public final class DialogStyler {

    private DialogStyler() {}

    /**
     * Apply standard styling to a Dialog's pane and buttons.
     */
    public static void applyStandardStyling(Dialog<?> dialog) {
        DialogPane pane = dialog.getDialogPane();
        if (pane == null) return;

        pane.setStyle(
            "-fx-background-color: " + AppTheme.SURFACE + ";" +
            "-fx-font-family: 'Segoe UI', system;"
        );

        // Style all buttons based on their type
        for (ButtonType bt : pane.getButtonTypes()) {
            Button btn = (Button) pane.lookupButton(bt);
            if (btn == null) continue;

            if (bt.getButtonData() == ButtonBar.ButtonData.OK_DONE ||
                bt.getButtonData() == ButtonBar.ButtonData.APPLY ||
                bt.getButtonData() == ButtonBar.ButtonData.YES) {
                stylePrimaryButton(btn);
            } else if (bt.getButtonData() == ButtonBar.ButtonData.CANCEL_CLOSE ||
                       bt.getButtonData() == ButtonBar.ButtonData.NO) {
                styleSecondaryButton(btn);
            } else {
                styleSecondaryButton(btn);
            }
        }
    }

    /**
     * Create a standard dialog header with icon, title, and optional description.
     */
    public static HBox createStandardHeader(String title, String description, Ikon icon, String iconColor) {
        HBox header = new HBox(12);
        header.setAlignment(Pos.CENTER_LEFT);
        header.setPadding(new Insets(16, 20, 16, 20));
        header.setStyle(
            "-fx-background-color: " + AppTheme.BG_SECONDARY + ";" +
            "-fx-border-color: " + AppTheme.BORDER + ";" +
            "-fx-border-width: 0 0 1 0;"
        );

        if (icon != null) {
            StackPane iconContainer = new StackPane();
            iconContainer.setPrefSize(40, 40);
            iconContainer.setMinSize(40, 40);
            iconContainer.setStyle(
                "-fx-background-color: " + (iconColor != null ? iconColor : AppTheme.PRIMARY) + "20;" +
                "-fx-background-radius: 20;"
            );

            FontIcon fi = new FontIcon(icon);
            fi.setIconSize(18);
            fi.setIconColor(Color.web(iconColor != null ? iconColor : AppTheme.PRIMARY));
            iconContainer.getChildren().add(fi);
            header.getChildren().add(iconContainer);
        }

        VBox textBox = new VBox(2);
        Label titleLabel = new Label(title);
        titleLabel.setStyle(
            "-fx-font-size: 16px;" +
            "-fx-font-weight: bold;" +
            "-fx-text-fill: " + AppTheme.TEXT_PRIMARY + ";"
        );
        textBox.getChildren().add(titleLabel);

        if (description != null && !description.isEmpty()) {
            Label descLabel = new Label(description);
            descLabel.setStyle(
                "-fx-font-size: 12px;" +
                "-fx-text-fill: " + AppTheme.TEXT_SECONDARY + ";"
            );
            descLabel.setWrapText(true);
            textBox.getChildren().add(descLabel);
        }

        header.getChildren().add(textBox);
        HBox.setHgrow(textBox, Priority.ALWAYS);
        return header;
    }

    /**
     * Create a standard footer with action buttons.
     */
    public static HBox createStandardFooter(Button... buttons) {
        HBox footer = new HBox(8);
        footer.setAlignment(Pos.CENTER_RIGHT);
        footer.setPadding(new Insets(12, 20, 12, 20));
        footer.setStyle(
            "-fx-background-color: " + AppTheme.BG_SECONDARY + ";" +
            "-fx-border-color: " + AppTheme.BORDER + ";" +
            "-fx-border-width: 1 0 0 0;"
        );
        footer.getChildren().addAll(buttons);
        return footer;
    }

    // --- Button styles ---

    public static void stylePrimaryButton(Button btn) {
        btn.setStyle(
            "-fx-background-color: " + AppTheme.PRIMARY + ";" +
            "-fx-text-fill: white;" +
            "-fx-font-size: 13px;" +
            "-fx-font-weight: bold;" +
            "-fx-padding: 8 20;" +
            "-fx-background-radius: 4;" +
            "-fx-cursor: hand;"
        );
        btn.setOnMouseEntered(e -> btn.setStyle(btn.getStyle().replace(AppTheme.PRIMARY, AppTheme.PRIMARY_HOVER)));
        btn.setOnMouseExited(e -> btn.setStyle(btn.getStyle().replace(AppTheme.PRIMARY_HOVER, AppTheme.PRIMARY)));
    }

    public static void styleSecondaryButton(Button btn) {
        btn.setStyle(
            "-fx-background-color: " + AppTheme.SURFACE + ";" +
            "-fx-text-fill: " + AppTheme.TEXT_PRIMARY + ";" +
            "-fx-font-size: 13px;" +
            "-fx-padding: 8 20;" +
            "-fx-background-radius: 4;" +
            "-fx-border-color: " + AppTheme.BORDER + ";" +
            "-fx-border-radius: 4;" +
            "-fx-cursor: hand;"
        );
        btn.setOnMouseEntered(e -> btn.setStyle(btn.getStyle().replace(
            "-fx-background-color: " + AppTheme.SURFACE, "-fx-background-color: " + AppTheme.BG_SECONDARY)));
        btn.setOnMouseExited(e -> btn.setStyle(btn.getStyle().replace(
            "-fx-background-color: " + AppTheme.BG_SECONDARY, "-fx-background-color: " + AppTheme.SURFACE)));
    }

    public static void styleDangerButton(Button btn) {
        btn.setStyle(
            "-fx-background-color: " + AppTheme.DANGER + ";" +
            "-fx-text-fill: white;" +
            "-fx-font-size: 13px;" +
            "-fx-font-weight: bold;" +
            "-fx-padding: 8 20;" +
            "-fx-background-radius: 4;" +
            "-fx-cursor: hand;"
        );
        btn.setOnMouseEntered(e -> btn.setStyle(btn.getStyle().replace(AppTheme.DANGER, AppTheme.DANGER_HOVER)));
        btn.setOnMouseExited(e -> btn.setStyle(btn.getStyle().replace(AppTheme.DANGER_HOVER, AppTheme.DANGER)));
    }

    public static void styleSuccessButton(Button btn) {
        btn.setStyle(
            "-fx-background-color: " + AppTheme.SUCCESS + ";" +
            "-fx-text-fill: white;" +
            "-fx-font-size: 13px;" +
            "-fx-font-weight: bold;" +
            "-fx-padding: 8 20;" +
            "-fx-background-radius: 4;" +
            "-fx-cursor: hand;"
        );
        btn.setOnMouseEntered(e -> btn.setStyle(btn.getStyle().replace(AppTheme.SUCCESS, AppTheme.SUCCESS_HOVER)));
        btn.setOnMouseExited(e -> btn.setStyle(btn.getStyle().replace(AppTheme.SUCCESS_HOVER, AppTheme.SUCCESS)));
    }

    public static void styleWarningButton(Button btn) {
        btn.setStyle(
            "-fx-background-color: " + AppTheme.WARNING + ";" +
            "-fx-text-fill: " + AppTheme.TEXT_PRIMARY + ";" +
            "-fx-font-size: 13px;" +
            "-fx-font-weight: bold;" +
            "-fx-padding: 8 20;" +
            "-fx-background-radius: 4;" +
            "-fx-cursor: hand;"
        );
    }

    // --- Info boxes ---

    public static HBox createInfoBox(String message, String type) {
        String bgColor, borderColor, textColor, iconColorStr;
        Ikon iconCode;

        switch (type) {
            case "warning" -> {
                bgColor = AppTheme.WARNING_BG;
                borderColor = AppTheme.WARNING;
                textColor = AppTheme.WARNING_DARK;
                iconColorStr = AppTheme.WARNING_DARK;
                iconCode = org.kordamp.ikonli.fontawesome5.FontAwesomeSolid.EXCLAMATION_TRIANGLE;
            }
            case "error" -> {
                bgColor = AppTheme.DANGER_BG;
                borderColor = AppTheme.DANGER;
                textColor = AppTheme.DANGER_DARK;
                iconColorStr = AppTheme.DANGER;
                iconCode = org.kordamp.ikonli.fontawesome5.FontAwesomeSolid.TIMES_CIRCLE;
            }
            case "success" -> {
                bgColor = AppTheme.SUCCESS_BG;
                borderColor = AppTheme.SUCCESS;
                textColor = AppTheme.SUCCESS_DARK;
                iconColorStr = AppTheme.SUCCESS;
                iconCode = org.kordamp.ikonli.fontawesome5.FontAwesomeSolid.CHECK_CIRCLE;
            }
            default -> { // info
                bgColor = AppTheme.INFO_BG;
                borderColor = AppTheme.INFO;
                textColor = AppTheme.PRIMARY;
                iconColorStr = AppTheme.INFO;
                iconCode = org.kordamp.ikonli.fontawesome5.FontAwesomeSolid.INFO_CIRCLE;
            }
        }

        HBox box = new HBox(8);
        box.setAlignment(Pos.CENTER_LEFT);
        box.setPadding(new Insets(10, 14, 10, 14));
        box.setStyle(
            "-fx-background-color: " + bgColor + ";" +
            "-fx-border-color: " + borderColor + ";" +
            "-fx-border-width: 0 0 0 3;" +
            "-fx-background-radius: 4;" +
            "-fx-border-radius: 4;"
        );

        FontIcon icon = new FontIcon(iconCode);
        icon.setIconSize(14);
        icon.setIconColor(Color.web(iconColorStr));

        Label label = new Label(message);
        label.setWrapText(true);
        label.setStyle("-fx-text-fill: " + textColor + "; -fx-font-size: 12px;");
        HBox.setHgrow(label, Priority.ALWAYS);

        box.getChildren().addAll(icon, label);
        return box;
    }
}
