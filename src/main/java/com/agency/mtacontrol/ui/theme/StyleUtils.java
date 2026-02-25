package com.agency.mtacontrol.ui.theme;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import org.kordamp.ikonli.Ikon;
import org.kordamp.ikonli.javafx.FontIcon;

import static com.agency.mtacontrol.ui.theme.AppTheme.*;

/**
 * Style utility class providing reusable methods for consistent component styling.
 * All styling should go through this class to ensure consistency.
 */
public final class StyleUtils {

    private StyleUtils() {} // Prevent instantiation

    // ==================== Button Styling ====================

    /**
     * Apply primary button style (filled blue).
     */
    public static void applyPrimaryButton(Button btn) {
        btn.setMinHeight(HEIGHT_BUTTON);
        btn.setStyle(buttonStyle(PRIMARY, TEXT_INVERSE));

        btn.setOnMouseEntered(e -> btn.setStyle(buttonStyle(PRIMARY_HOVER, TEXT_INVERSE)));
        btn.setOnMouseExited(e -> btn.setStyle(buttonStyle(PRIMARY, TEXT_INVERSE)));
        btn.setOnMousePressed(e -> btn.setStyle(buttonStyle(PRIMARY_PRESSED, TEXT_INVERSE)));
        btn.setOnMouseReleased(e -> {
            if (btn.isHover()) {
                btn.setStyle(buttonStyle(PRIMARY_HOVER, TEXT_INVERSE));
            } else {
                btn.setStyle(buttonStyle(PRIMARY, TEXT_INVERSE));
            }
        });
    }

    /**
     * Apply success button style (filled green).
     */
    public static void applySuccessButton(Button btn) {
        btn.setMinHeight(HEIGHT_BUTTON);
        btn.setStyle(buttonStyle(SUCCESS, TEXT_INVERSE));

        btn.setOnMouseEntered(e -> btn.setStyle(buttonStyle(SUCCESS_HOVER, TEXT_INVERSE)));
        btn.setOnMouseExited(e -> btn.setStyle(buttonStyle(SUCCESS, TEXT_INVERSE)));
        btn.setOnMousePressed(e -> btn.setStyle(buttonStyle(SUCCESS_DARK, TEXT_INVERSE)));
        btn.setOnMouseReleased(e -> {
            if (btn.isHover()) {
                btn.setStyle(buttonStyle(SUCCESS_HOVER, TEXT_INVERSE));
            } else {
                btn.setStyle(buttonStyle(SUCCESS, TEXT_INVERSE));
            }
        });
    }

    /**
     * Apply danger button style (filled red).
     */
    public static void applyDangerButton(Button btn) {
        btn.setMinHeight(HEIGHT_BUTTON);
        btn.setStyle(buttonStyle(DANGER, TEXT_INVERSE));

        btn.setOnMouseEntered(e -> btn.setStyle(buttonStyle(DANGER_HOVER, TEXT_INVERSE)));
        btn.setOnMouseExited(e -> btn.setStyle(buttonStyle(DANGER, TEXT_INVERSE)));
        btn.setOnMousePressed(e -> btn.setStyle(buttonStyle(DANGER_DARK, TEXT_INVERSE)));
        btn.setOnMouseReleased(e -> {
            if (btn.isHover()) {
                btn.setStyle(buttonStyle(DANGER_HOVER, TEXT_INVERSE));
            } else {
                btn.setStyle(buttonStyle(DANGER, TEXT_INVERSE));
            }
        });
    }

    /**
     * Apply warning button style (filled orange).
     */
    public static void applyWarningButton(Button btn) {
        btn.setMinHeight(HEIGHT_BUTTON);
        btn.setStyle(buttonStyle(WARNING, TEXT_PRIMARY));

        btn.setOnMouseEntered(e -> btn.setStyle(buttonStyle(WARNING_HOVER, TEXT_PRIMARY)));
        btn.setOnMouseExited(e -> btn.setStyle(buttonStyle(WARNING, TEXT_PRIMARY)));
        btn.setOnMousePressed(e -> btn.setStyle(buttonStyle(WARNING_DARK, TEXT_INVERSE)));
        btn.setOnMouseReleased(e -> {
            if (btn.isHover()) {
                btn.setStyle(buttonStyle(WARNING_HOVER, TEXT_PRIMARY));
            } else {
                btn.setStyle(buttonStyle(WARNING, TEXT_PRIMARY));
            }
        });
    }

    /**
     * Apply secondary button style (outlined).
     */
    public static void applySecondaryButton(Button btn) {
        btn.setMinHeight(HEIGHT_BUTTON);
        btn.setStyle(buttonOutlineStyle(BORDER, TEXT_PRIMARY));

        btn.setOnMouseEntered(e -> btn.setStyle(buttonOutlineStyle(BORDER_MEDIUM, TEXT_PRIMARY)
                .replace("-fx-background-color: " + SURFACE, "-fx-background-color: " + SURFACE_HOVER)));
        btn.setOnMouseExited(e -> btn.setStyle(buttonOutlineStyle(BORDER, TEXT_PRIMARY)));
        btn.setOnMousePressed(e -> btn.setStyle(buttonOutlineStyle(BORDER_MEDIUM, TEXT_PRIMARY)
                .replace("-fx-background-color: " + SURFACE, "-fx-background-color: " + SURFACE_ACTIVE)));
        btn.setOnMouseReleased(e -> {
            if (btn.isHover()) {
                btn.setStyle(buttonOutlineStyle(BORDER_MEDIUM, TEXT_PRIMARY)
                        .replace("-fx-background-color: " + SURFACE, "-fx-background-color: " + SURFACE_HOVER));
            } else {
                btn.setStyle(buttonOutlineStyle(BORDER, TEXT_PRIMARY));
            }
        });
    }

    /**
     * Apply accent button style (filled purple).
     */
    public static void applyAccentButton(Button btn) {
        btn.setMinHeight(HEIGHT_BUTTON);
        btn.setStyle(buttonStyle(ACCENT, TEXT_INVERSE));

        btn.setOnMouseEntered(e -> btn.setStyle(buttonStyle(ACCENT_HOVER, TEXT_INVERSE)));
        btn.setOnMouseExited(e -> btn.setStyle(buttonStyle(ACCENT, TEXT_INVERSE)));
    }

    /**
     * Apply ghost button style (transparent).
     */
    public static void applyGhostButton(Button btn) {
        btn.setMinHeight(HEIGHT_BUTTON);
        String baseStyle = String.format(
            "-fx-background-color: transparent; -fx-text-fill: %s; " +
            "-fx-font-size: %.0fpx; -fx-font-weight: %s; -fx-padding: 8 12; -fx-cursor: hand;",
            NEUTRAL, FONT_MD, FONT_WEIGHT_MEDIUM
        );
        btn.setStyle(baseStyle);

        btn.setOnMouseEntered(e -> btn.setStyle(baseStyle
                .replace("transparent", SURFACE_HOVER)
                .replace(NEUTRAL, TEXT_PRIMARY)));
        btn.setOnMouseExited(e -> btn.setStyle(baseStyle));
    }

    /**
     * Apply link button style.
     */
    public static void applyLinkButton(Button btn) {
        String baseStyle = String.format(
            "-fx-background-color: transparent; -fx-text-fill: %s; " +
            "-fx-font-size: %.0fpx; -fx-font-weight: %s; -fx-padding: 0; -fx-cursor: hand; -fx-underline: false;",
            TEXT_LINK, FONT_MD, FONT_WEIGHT_MEDIUM
        );
        btn.setStyle(baseStyle);

        btn.setOnMouseEntered(e -> btn.setStyle(baseStyle
                .replace(TEXT_LINK, PRIMARY_LIGHT)
                .replace("-fx-underline: false", "-fx-underline: true")));
        btn.setOnMouseExited(e -> btn.setStyle(baseStyle));
    }

    /**
     * Apply icon button style (square, transparent).
     */
    public static void applyIconButton(Button btn) {
        String baseStyle = String.format(
            "-fx-background-color: transparent; -fx-padding: 8; -fx-cursor: hand; " +
            "-fx-min-width: %.0fpx; -fx-max-width: %.0fpx; " +
            "-fx-min-height: %.0fpx; -fx-max-height: %.0fpx; -fx-background-radius: %.0fpx;",
            HEIGHT_BUTTON, HEIGHT_BUTTON, HEIGHT_BUTTON, HEIGHT_BUTTON, RADIUS_SM
        );
        btn.setStyle(baseStyle);

        btn.setOnMouseEntered(e -> btn.setStyle(baseStyle.replace("transparent", SURFACE_HOVER)));
        btn.setOnMouseExited(e -> btn.setStyle(baseStyle));
    }

    /**
     * Create a styled button with icon.
     */
    public static Button createIconButton(Ikon icon, String tooltip) {
        Button btn = new Button();
        FontIcon fontIcon = new FontIcon(icon);
        fontIcon.setIconSize(ICON_MD);
        fontIcon.setIconColor(Color.web(NEUTRAL));
        btn.setGraphic(fontIcon);
        btn.setTooltip(new Tooltip(tooltip));
        applyIconButton(btn);

        btn.setOnMouseEntered(e -> fontIcon.setIconColor(Color.web(PRIMARY)));
        btn.setOnMouseExited(e -> fontIcon.setIconColor(Color.web(NEUTRAL)));

        return btn;
    }

    // ==================== Card Styling ====================

    /**
     * Apply card style to a region.
     */
    public static void applyCard(Region card) {
        card.setStyle(cardStyle());
    }

    /**
     * Apply card style with hover effect.
     */
    public static void applyInteractiveCard(Region card) {
        card.setStyle(cardStyle());
        card.setOnMouseEntered(e -> card.setStyle(cardHoverStyle()));
        card.setOnMouseExited(e -> card.setStyle(cardStyle()));
    }

    /**
     * Apply elevated card style (more shadow).
     */
    public static void applyElevatedCard(Region card) {
        card.setStyle(String.format(
            "-fx-background-color: %s; -fx-background-radius: %.0fpx; " +
            "-fx-border-color: %s; -fx-border-radius: %.0fpx; -fx-effect: %s;",
            SURFACE, RADIUS_XL, BORDER, RADIUS_XL, SHADOW_MD
        ));
    }

    /**
     * Apply section header style.
     */
    public static void applySectionHeader(Region header) {
        header.setStyle(sectionHeaderStyle());
    }

    // ==================== Input Styling ====================

    /**
     * Apply standard text field style.
     */
    public static void applyTextField(TextField field) {
        field.setPrefHeight(HEIGHT_INPUT);
        field.setStyle(inputStyle());

        field.focusedProperty().addListener((obs, wasFocused, isFocused) -> {
            if (isFocused) {
                field.setStyle(inputFocusedStyle());
            } else {
                field.setStyle(inputStyle());
            }
        });
    }

    /**
     * Apply standard text area style.
     */
    public static void applyTextArea(TextArea area) {
        area.setStyle(inputStyle());
        area.setWrapText(true);

        area.focusedProperty().addListener((obs, wasFocused, isFocused) -> {
            if (isFocused) {
                area.setStyle(inputFocusedStyle());
            } else {
                area.setStyle(inputStyle());
            }
        });
    }

    /**
     * Apply standard combo box style.
     */
    public static void applyComboBox(ComboBox<?> combo) {
        combo.setPrefHeight(HEIGHT_INPUT);
        combo.setMaxWidth(Double.MAX_VALUE);
        combo.setStyle(String.format(
            "-fx-background-color: %s; -fx-border-color: %s; " +
            "-fx-border-radius: %.0fpx; -fx-background-radius: %.0fpx;",
            BG_PRIMARY, BORDER, RADIUS_SM, RADIUS_SM
        ));
    }

    // ==================== Label Styling ====================

    /**
     * Apply title style to label.
     */
    public static void applyTitleLabel(Label label) {
        label.setStyle(labelStyle(LabelType.TITLE));
    }

    /**
     * Apply subtitle style to label.
     */
    public static void applySubtitleLabel(Label label) {
        label.setStyle(labelStyle(LabelType.SUBTITLE));
    }

    /**
     * Apply body text style to label.
     */
    public static void applyBodyLabel(Label label) {
        label.setStyle(labelStyle(LabelType.BODY));
    }

    /**
     * Apply caption style to label.
     */
    public static void applyCaptionLabel(Label label) {
        label.setStyle(labelStyle(LabelType.CAPTION));
    }

    /**
     * Apply muted text style to label.
     */
    public static void applyMutedLabel(Label label) {
        label.setStyle(labelStyle(LabelType.MUTED));
    }

    /**
     * Apply field label style.
     */
    public static void applyFieldLabel(Label label) {
        label.setStyle(labelStyle(LabelType.LABEL));
    }

    /**
     * Create a styled label.
     */
    public static Label createLabel(String text, LabelType type) {
        Label label = new Label(text);
        label.setStyle(labelStyle(type));
        return label;
    }

    // ==================== Container Styling ====================

    /**
     * Apply content area style.
     */
    public static void applyContentArea(Region content) {
        content.setStyle(String.format("-fx-background-color: %s; -fx-padding: 24 32;", SURFACE));
    }

    /**
     * Apply sidebar style.
     */
    public static void applySidebar(Region sidebar) {
        sidebar.setStyle(String.format(
            "-fx-background-color: %s; -fx-border-color: %s; " +
            "-fx-border-width: 0 1 0 0; -fx-min-width: %.0fpx; -fx-max-width: %.0fpx;",
            BG_PRIMARY, BORDER, WIDTH_SIDEBAR, WIDTH_SIDEBAR
        ));
    }

    /**
     * Apply toolbar style.
     */
    public static void applyToolbar(Region toolbar) {
        toolbar.setStyle(String.format(
            "-fx-background-color: %s; -fx-border-color: %s; " +
            "-fx-border-width: 0 0 1 0; -fx-padding: 8 16;",
            BG_PRIMARY, BORDER
        ));
    }

    /**
     * Apply dialog content padding.
     */
    public static void applyDialogPadding(Region content) {
        if (content instanceof Pane pane) {
            pane.setPadding(new Insets(SPACING_XL));
        }
    }

    // ==================== Alert Box Styling ====================

    /**
     * Create an info alert box.
     */
    public static HBox createInfoBox(String message) {
        return createAlertBox(message, StatusType.INFO);
    }

    /**
     * Create a success alert box.
     */
    public static HBox createSuccessBox(String message) {
        return createAlertBox(message, StatusType.SUCCESS);
    }

    /**
     * Create a warning alert box.
     */
    public static HBox createWarningBox(String message) {
        return createAlertBox(message, StatusType.WARNING);
    }

    /**
     * Create a danger alert box.
     */
    public static HBox createDangerBox(String message) {
        return createAlertBox(message, StatusType.DANGER);
    }

    /**
     * Create an alert box with specified status.
     */
    public static HBox createAlertBox(String message, StatusType status) {
        HBox box = new HBox(SPACING_MD);
        box.setAlignment(Pos.CENTER_LEFT);
        box.setPadding(new Insets(SPACING_MD, SPACING_LG, SPACING_MD, SPACING_LG));

        String bgColor = switch (status) {
            case SUCCESS -> SUCCESS_BG;
            case WARNING -> WARNING_BG;
            case DANGER -> DANGER_BG;
            case INFO -> INFO_BG;
            case NEUTRAL -> NEUTRAL_BG;
        };

        String borderColor = switch (status) {
            case SUCCESS -> SUCCESS;
            case WARNING -> WARNING;
            case DANGER -> DANGER;
            case INFO -> INFO;
            case NEUTRAL -> NEUTRAL;
        };

        box.setStyle(String.format(
            "-fx-background-color: %s; -fx-background-radius: %.0fpx; " +
            "-fx-border-color: %s; -fx-border-radius: %.0fpx; -fx-border-width: 0 0 0 4;",
            bgColor, RADIUS_LG, borderColor, RADIUS_LG
        ));

        Label label = new Label(message);
        label.setWrapText(true);
        label.setStyle(labelStyle(LabelType.BODY));
        HBox.setHgrow(label, Priority.ALWAYS);

        box.getChildren().add(label);
        return box;
    }

    // ==================== Separator Styling ====================

    /**
     * Create a horizontal separator.
     */
    public static Region createSeparator() {
        Region separator = new Region();
        separator.setMinHeight(1);
        separator.setMaxHeight(1);
        separator.setStyle("-fx-background-color: " + BORDER + ";");
        HBox.setHgrow(separator, Priority.ALWAYS);
        return separator;
    }

    /**
     * Create a vertical separator.
     */
    public static Region createVerticalSeparator() {
        Region separator = new Region();
        separator.setMinWidth(1);
        separator.setMaxWidth(1);
        separator.setStyle("-fx-background-color: " + BORDER + ";");
        VBox.setVgrow(separator, Priority.ALWAYS);
        return separator;
    }

    // ==================== Spacing Helpers ====================

    /**
     * Create a horizontal spacer.
     */
    public static Region createHSpacer() {
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        return spacer;
    }

    /**
     * Create a vertical spacer.
     */
    public static Region createVSpacer() {
        Region spacer = new Region();
        VBox.setVgrow(spacer, Priority.ALWAYS);
        return spacer;
    }

    /**
     * Create a fixed-width spacer.
     */
    public static Region createFixedSpacer(double width) {
        Region spacer = new Region();
        spacer.setMinWidth(width);
        spacer.setMaxWidth(width);
        return spacer;
    }

    // ==================== Section Box ====================

    /**
     * Create a titled section box with icon header — for grouping related controls.
     */
    public static VBox createSectionBox(String title, Ikon icon) {
        VBox section = new VBox(SPACING_SM);
        section.setPadding(new Insets(SPACING_MD));
        section.setStyle(String.format(
            "-fx-background-color: %s; -fx-border-color: %s; -fx-border-radius: %.0f; -fx-background-radius: %.0f;",
            BG_SECONDARY, BORDER_LIGHT, RADIUS_LG, RADIUS_LG));

        HBox header = new HBox(SPACING_SM);
        header.setAlignment(Pos.CENTER_LEFT);

        FontIcon sectionIcon = new FontIcon(icon);
        sectionIcon.setIconSize(ICON_MD);
        sectionIcon.setIconColor(Color.web(PRIMARY));

        Label titleLabel = new Label(title);
        titleLabel.setStyle(String.format("-fx-font-weight: %s; -fx-font-size: %.0fpx; -fx-text-fill: %s;",
            FONT_WEIGHT_SEMIBOLD, FONT_MD, TEXT_PRIMARY));

        header.getChildren().addAll(sectionIcon, titleLabel);
        section.getChildren().add(header);
        return section;
    }

    // ==================== Form Helpers ====================

    /**
     * Create a form row with label and control.
     */
    public static HBox createFormRow(String labelText, Control control) {
        HBox row = new HBox(SPACING_MD);
        row.setAlignment(Pos.CENTER_LEFT);

        Label label = createLabel(labelText, LabelType.LABEL);
        label.setMinWidth(120);
        label.setPrefWidth(140);

        HBox.setHgrow(control, Priority.ALWAYS);

        row.getChildren().addAll(label, control);
        return row;
    }

    /**
     * Create a form row with label, control, and action button.
     */
    public static HBox createFormRowWithAction(String labelText, Control control, Button actionBtn) {
        HBox row = new HBox(SPACING_SM);
        row.setAlignment(Pos.CENTER_LEFT);

        Label label = createLabel(labelText, LabelType.LABEL);
        label.setMinWidth(120);
        label.setPrefWidth(140);

        HBox.setHgrow(control, Priority.ALWAYS);

        row.getChildren().addAll(label, control, actionBtn);
        return row;
    }
}
