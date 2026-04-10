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

    private static final java.util.List<String> BUTTON_VARIANT_CLASSES = java.util.List.of(
        "button-primary", "button-secondary", "button-success", "button-danger",
        "button-warning", "button-accent", "button-ghost", "button-subtle",
        "button-link", "button-icon"
    );

    private static final java.util.List<String> STATUS_LABEL_CLASSES = java.util.List.of(
        "status-label-info", "status-label-success", "status-label-warning",
        "status-label-danger", "status-label-neutral"
    );

    private static final java.util.List<String> TEXT_COLOR_CLASSES = java.util.List.of(
        "text-tertiary", "text-neutral", "text-neutral-dark",
        "text-primary-color", "text-success", "text-success-dark",
        "text-warning", "text-warning-dark",
        "text-danger", "text-danger-dark",
        "text-info"
    );

    public enum TextColor {
        TERTIARY("text-tertiary"),
        NEUTRAL("text-neutral"),
        NEUTRAL_DARK("text-neutral-dark"),
        PRIMARY("text-primary-color"),
        SUCCESS("text-success"),
        SUCCESS_DARK("text-success-dark"),
        WARNING("text-warning"),
        WARNING_DARK("text-warning-dark"),
        DANGER("text-danger"),
        DANGER_DARK("text-danger-dark"),
        INFO("text-info");

        public final String cssClass;
        TextColor(String cssClass) { this.cssClass = cssClass; }
    }

    private static final java.util.List<String> ALL_STATE_TEXT_CLASSES;
    static {
        java.util.List<String> all = new java.util.ArrayList<>(TEXT_COLOR_CLASSES);
        all.addAll(java.util.List.of("success-text-bold", "danger-text-bold", "warning-text-bold"));
        ALL_STATE_TEXT_CLASSES = java.util.Collections.unmodifiableList(all);
    }

    /**
     * Apply a text-color CSS class to a Labeled, removing any previously applied
     * text-color helper. Use this when a label flips between e.g. SUCCESS and
     * DANGER states without leaking class names.
     *
     * Also strips the *-text-bold variants so callers can flip between bold and
     * regular text colors without leaking either.
     */
    public static void applyTextColor(javafx.scene.control.Labeled node, TextColor color) {
        if (node == null) return;
        node.setStyle("");
        node.getStyleClass().removeAll(ALL_STATE_TEXT_CLASSES);
        if (color != null) node.getStyleClass().add(color.cssClass);
    }

    /**
     * Apply one of the *-text-bold helper classes (success/danger/warning),
     * removing any previously applied text-color helper. Use for state-flipping
     * status labels that show colored bold feedback.
     */
    public enum BoldStatus { SUCCESS, DANGER, WARNING }

    public static void applyBoldStatus(javafx.scene.control.Labeled node, BoldStatus status) {
        if (node == null) return;
        node.setStyle("");
        node.getStyleClass().removeAll(ALL_STATE_TEXT_CLASSES);
        if (status == null) return;
        String cls = switch (status) {
            case SUCCESS -> "success-text-bold";
            case DANGER -> "danger-text-bold";
            case WARNING -> "warning-text-bold";
        };
        node.getStyleClass().add(cls);
    }

    public enum StatusLabelType { INFO, SUCCESS, WARNING, DANGER, NEUTRAL }

    /**
     * Apply a status-label CSS class to a Label, removing any previously applied
     * status-label variant. Use this to flip a single status label between
     * success/error/info states without leaking class names.
     */
    public static void applyStatusLabel(Label label, StatusLabelType type) {
        if (label == null) return;
        label.setStyle("");
        label.getStyleClass().removeAll(STATUS_LABEL_CLASSES);
        String cls = switch (type) {
            case INFO -> "status-label-info";
            case SUCCESS -> "status-label-success";
            case WARNING -> "status-label-warning";
            case DANGER -> "status-label-danger";
            case NEUTRAL -> "status-label-neutral";
        };
        label.getStyleClass().add(cls);
    }

    private static void applyButtonClass(Button btn, String... variantClasses) {
        btn.setMinHeight(HEIGHT_BUTTON);
        btn.setStyle(""); // Clear any leftover inline styles
        btn.getStyleClass().removeAll(BUTTON_VARIANT_CLASSES);
        if (!btn.getStyleClass().contains("button")) {
            btn.getStyleClass().add("button");
        }
        for (String cls : variantClasses) {
            if (!btn.getStyleClass().contains(cls)) {
                btn.getStyleClass().add(cls);
            }
        }
    }

    /** Apply primary button style (filled blue). */
    public static void applyPrimaryButton(Button btn) {
        applyButtonClass(btn, "button-primary");
    }

    /** Apply success button style (filled green). */
    public static void applySuccessButton(Button btn) {
        applyButtonClass(btn, "button-success");
    }

    /** Apply danger button style (filled red). */
    public static void applyDangerButton(Button btn) {
        applyButtonClass(btn, "button-danger");
    }

    /** Apply warning button style (filled orange). */
    public static void applyWarningButton(Button btn) {
        applyButtonClass(btn, "button-warning");
    }

    /** Apply secondary button style (outlined). Uses base .button class. */
    public static void applySecondaryButton(Button btn) {
        applyButtonClass(btn); // base .button class = outlined style
    }

    /** Apply accent button style (filled purple). */
    public static void applyAccentButton(Button btn) {
        applyButtonClass(btn, "button-accent");
    }

    /** Apply ghost button style (transparent). */
    public static void applyGhostButton(Button btn) {
        applyButtonClass(btn, "button-ghost");
    }

    /** Apply link button style. */
    public static void applyLinkButton(Button btn) {
        applyButtonClass(btn, "button-link");
    }

    /** Apply icon button style (square, transparent). */
    public static void applyIconButton(Button btn) {
        applyButtonClass(btn, "button-icon");
    }

    /** Create a styled button with icon. */
    public static Button createIconButton(Ikon icon, String tooltip) {
        Button btn = new Button();
        FontIcon fontIcon = new FontIcon(icon);
        fontIcon.setIconSize(ICON_MD);
        fontIcon.setIconColor(Color.web(NEUTRAL));
        btn.setGraphic(fontIcon);
        btn.setTooltip(new Tooltip(tooltip));
        applyButtonClass(btn, "button-icon");
        return btn;
    }

    // ==================== Card Styling ====================

    /**
     * Apply card style to a region via CSS class.
     */
    public static void applyCard(Region card) {
        card.setStyle("");
        if (!card.getStyleClass().contains("card")) {
            card.getStyleClass().add("card");
        }
    }

    /**
     * Apply card style with hover effect via CSS class (no Java event handlers needed).
     */
    public static void applyInteractiveCard(Region card) {
        card.setStyle("");
        card.getStyleClass().removeAll("card", "card-interactive");
        card.getStyleClass().add("card-interactive");
    }

    /**
     * Apply elevated card style via CSS class.
     */
    public static void applyElevatedCard(Region card) {
        card.setStyle("");
        card.getStyleClass().removeAll("card", "card-elevated");
        card.getStyleClass().add("card-elevated");
    }

    /**
     * Apply section header style via CSS class.
     */
    public static void applySectionHeader(Region header) {
        header.setStyle("");
        if (!header.getStyleClass().contains("section-header-bar")) {
            header.getStyleClass().add("section-header-bar");
        }
    }

    // ==================== Input Styling ====================

    /**
     * Apply standard text field style via CSS class.
     * CSS :focused pseudo-class handles focus states automatically.
     */
    public static void applyTextField(TextField field) {
        field.setPrefHeight(HEIGHT_INPUT);
        field.setStyle("");
        if (!field.getStyleClass().contains("styled-input")) {
            field.getStyleClass().add("styled-input");
        }
    }

    /**
     * Apply standard text area style via CSS class.
     */
    public static void applyTextArea(TextArea area) {
        area.setStyle("");
        area.setWrapText(true);
        if (!area.getStyleClass().contains("styled-textarea")) {
            area.getStyleClass().add("styled-textarea");
        }
    }

    /**
     * Apply standard combo box style via CSS class.
     */
    public static void applyComboBox(ComboBox<?> combo) {
        combo.setPrefHeight(HEIGHT_INPUT);
        combo.setMaxWidth(Double.MAX_VALUE);
        combo.setStyle("");
        if (!combo.getStyleClass().contains("styled-combo")) {
            combo.getStyleClass().add("styled-combo");
        }
    }

    // ==================== Label Styling ====================

    private static void applyLabelCssClass(Label label, String cssClass) {
        label.setStyle("");
        label.getStyleClass().removeAll("label-title", "label-subtitle", "label-body",
            "label-caption", "label-muted", "label-field", "label-section-header");
        if (!label.getStyleClass().contains(cssClass)) {
            label.getStyleClass().add(cssClass);
        }
    }

    /**
     * Apply title style to label via CSS class.
     */
    public static void applyTitleLabel(Label label) {
        applyLabelCssClass(label, "label-title");
    }

    /**
     * Apply subtitle style to label via CSS class.
     */
    public static void applySubtitleLabel(Label label) {
        applyLabelCssClass(label, "label-subtitle");
    }

    /**
     * Apply body text style to label via CSS class.
     */
    public static void applyBodyLabel(Label label) {
        applyLabelCssClass(label, "label-body");
    }

    /**
     * Apply caption style to label via CSS class.
     */
    public static void applyCaptionLabel(Label label) {
        applyLabelCssClass(label, "label-caption");
    }

    /**
     * Apply muted text style to label via CSS class.
     */
    public static void applyMutedLabel(Label label) {
        applyLabelCssClass(label, "label-caption");
    }

    /**
     * Apply field label style via CSS class.
     */
    public static void applyFieldLabel(Label label) {
        applyLabelCssClass(label, "label-field");
    }

    /**
     * Create a styled label using CSS class.
     */
    public static Label createLabel(String text, LabelType type) {
        Label label = new Label(text);
        String cssClass = switch (type) {
            case TITLE -> "label-title";
            case SUBTITLE -> "label-subtitle";
            case BODY -> "label-body";
            case CAPTION -> "label-caption";
            case MUTED -> "label-caption";
            case LABEL -> "label-field";
        };
        label.getStyleClass().add(cssClass);
        return label;
    }

    // ==================== Container Styling ====================

    /**
     * Apply content area style via CSS class.
     */
    public static void applyContentArea(Region content) {
        content.setStyle("");
        if (!content.getStyleClass().contains("content-area")) {
            content.getStyleClass().add("content-area");
        }
    }

    /**
     * Apply sidebar style via CSS class.
     */
    public static void applySidebar(Region sidebar) {
        sidebar.setStyle("");
        if (!sidebar.getStyleClass().contains("sidebar-container")) {
            sidebar.getStyleClass().add("sidebar-container");
        }
    }

    /**
     * Apply toolbar style via CSS class.
     */
    public static void applyToolbar(Region toolbar) {
        toolbar.setStyle("");
        if (!toolbar.getStyleClass().contains("toolbar-container")) {
            toolbar.getStyleClass().add("toolbar-container");
        }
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
     * Create an alert box with specified status using CSS classes.
     */
    public static HBox createAlertBox(String message, StatusType status) {
        HBox box = new HBox(SPACING_MD);
        box.setAlignment(Pos.CENTER_LEFT);
        box.setPadding(new Insets(SPACING_MD, SPACING_LG, SPACING_MD, SPACING_LG));

        box.getStyleClass().add("alert-box");
        String cls = switch (status) {
            case SUCCESS -> "alert-box-success";
            case WARNING -> "alert-box-warning";
            case DANGER -> "alert-box-danger";
            case INFO -> "alert-box-info";
            case NEUTRAL -> "alert-box-neutral";
        };
        box.getStyleClass().add(cls);

        Label label = new Label(message);
        label.setWrapText(true);
        label.getStyleClass().add("label-body");
        HBox.setHgrow(label, Priority.ALWAYS);

        box.getChildren().add(label);
        return box;
    }

    // ==================== Separator Styling ====================

    /**
     * Create a horizontal separator using CSS class.
     */
    public static Region createSeparator() {
        Region separator = new Region();
        separator.setMinHeight(1);
        separator.setMaxHeight(1);
        separator.getStyleClass().add("separator-line");
        HBox.setHgrow(separator, Priority.ALWAYS);
        return separator;
    }

    /**
     * Create a vertical separator using CSS class.
     */
    public static Region createVerticalSeparator() {
        Region separator = new Region();
        separator.setMinWidth(1);
        separator.setMaxWidth(1);
        separator.getStyleClass().add("separator-line-vertical");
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
     * Uses CSS classes instead of inline styles.
     */
    public static VBox createSectionBox(String title, Ikon icon) {
        VBox section = new VBox(SPACING_SM);
        section.setPadding(new Insets(SPACING_MD));
        section.getStyleClass().add("section-box");

        HBox header = new HBox(SPACING_SM);
        header.setAlignment(Pos.CENTER_LEFT);

        FontIcon sectionIcon = new FontIcon(icon);
        sectionIcon.setIconSize(ICON_MD);
        sectionIcon.setIconColor(Color.web(PRIMARY));

        Label titleLabel = new Label(title);
        titleLabel.getStyleClass().add("section-box-title");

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
