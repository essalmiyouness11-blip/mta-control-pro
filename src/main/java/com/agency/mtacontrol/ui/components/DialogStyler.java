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

        pane.getStyleClass().add("bg-surface");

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
        header.getStyleClass().add("dialog-header");

        if (icon != null) {
            StackPane iconContainer = new StackPane();
            iconContainer.setPrefSize(40, 40);
            iconContainer.setMinSize(40, 40);
            iconContainer.getStyleClass().add("metric-icon-circle");

            FontIcon fi = new FontIcon(icon);
            fi.setIconSize(18);
            fi.setIconColor(Color.web(iconColor != null ? iconColor : AppTheme.PRIMARY));
            iconContainer.getChildren().add(fi);
            header.getChildren().add(iconContainer);
        }

        VBox textBox = new VBox(2);
        Label titleLabel = new Label(title);
        titleLabel.getStyleClass().add("label-subtitle");
        textBox.getChildren().add(titleLabel);

        if (description != null && !description.isEmpty()) {
            Label descLabel = new Label(description);
            descLabel.getStyleClass().add("label-caption");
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
        footer.getStyleClass().add("dialog-footer");
        footer.getChildren().addAll(buttons);
        return footer;
    }

    // --- Button styles (CSS class-based, hover/pressed/focus handled by stylesheet) ---

    public static void stylePrimaryButton(Button btn) {
        btn.setStyle("");
        btn.getStyleClass().addAll("button", "button-primary");
    }

    public static void styleSecondaryButton(Button btn) {
        btn.setStyle("");
        if (!btn.getStyleClass().contains("button")) {
            btn.getStyleClass().add("button");
        }
    }

    public static void styleDangerButton(Button btn) {
        btn.setStyle("");
        btn.getStyleClass().addAll("button", "button-danger");
    }

    public static void styleSuccessButton(Button btn) {
        btn.setStyle("");
        btn.getStyleClass().addAll("button", "button-success");
    }

    public static void styleWarningButton(Button btn) {
        btn.setStyle("");
        btn.getStyleClass().addAll("button", "button-warning");
    }

    // --- Info boxes ---

    public static HBox createInfoBox(String message, String type) {
        String iconColorStr;
        Ikon iconCode;
        String alertClass;

        switch (type) {
            case "warning" -> {
                iconColorStr = AppTheme.WARNING_DARK;
                iconCode = org.kordamp.ikonli.fontawesome5.FontAwesomeSolid.EXCLAMATION_TRIANGLE;
                alertClass = "alert-box-warning";
            }
            case "error" -> {
                iconColorStr = AppTheme.DANGER;
                iconCode = org.kordamp.ikonli.fontawesome5.FontAwesomeSolid.TIMES_CIRCLE;
                alertClass = "alert-box-danger";
            }
            case "success" -> {
                iconColorStr = AppTheme.SUCCESS;
                iconCode = org.kordamp.ikonli.fontawesome5.FontAwesomeSolid.CHECK_CIRCLE;
                alertClass = "alert-box-success";
            }
            default -> { // info
                iconColorStr = AppTheme.INFO;
                iconCode = org.kordamp.ikonli.fontawesome5.FontAwesomeSolid.INFO_CIRCLE;
                alertClass = "alert-box-info";
            }
        }

        HBox box = new HBox(8);
        box.setAlignment(Pos.CENTER_LEFT);
        box.setPadding(new Insets(10, 14, 10, 14));
        box.getStyleClass().addAll("alert-box", alertClass);

        FontIcon icon = new FontIcon(iconCode);
        icon.setIconSize(14);
        icon.setIconColor(Color.web(iconColorStr));

        Label label = new Label(message);
        label.setWrapText(true);
        label.getStyleClass().add("label-caption");
        HBox.setHgrow(label, Priority.ALWAYS);

        box.getChildren().addAll(icon, label);
        return box;
    }
}
