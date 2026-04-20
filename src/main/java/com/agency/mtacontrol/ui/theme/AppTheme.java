package com.agency.mtacontrol.ui.theme;

import javafx.scene.paint.Color;

/**
 * Centralized design tokens for MTA Control Center.
 * Single source of truth for all colors, spacing, sizing, and animation timing.
 * Based on Tailwind/Linear Design System with professional IT theme.
 */
public final class AppTheme {

    private AppTheme() {} // Prevent instantiation

    // ==================== Primary Colors ====================
    public static final String PRIMARY = "#3B82F6";
    public static final String PRIMARY_HOVER = "#2563EB";
    public static final String PRIMARY_PRESSED = "#1D4ED8";
    public static final String PRIMARY_LIGHT = "#60A5FA";
    public static final String PRIMARY_SUBTLE = "#EFF6FF";

    // ==================== Accent Colors ====================
    public static final String ACCENT = "#8B5CF6";
    public static final String ACCENT_HOVER = "#8777D9";
    public static final String ACCENT_LIGHT = "#EAE6FF";

    public static final String TEAL = "#00B8D9";
    public static final String TEAL_LIGHT = "#E6FCFF";

    // ==================== Category Colors ====================
    // Distinct accent colors for the main sidebar sections. Gives each major
    // area of the app its own visual identity — inspired by Grafana/Datadog
    // category theming. Used by CollapsibleNavSection icons and the selected
    // NavigationItem accent bar.
    public static final String CAT_MTA        = "#3B82F6"; // MTA Operations     → blue
    public static final String CAT_PMTA       = "#8B5CF6"; // PMTA Management    → purple
    public static final String CAT_AWS        = "#F59E0B"; // AWS Cloud          → amber
    public static final String CAT_AZURE      = "#0EA5E9"; // Azure Cloud        → sky blue
    public static final String CAT_MANUAL     = "#14B8A6"; // Manual Servers     → teal
    public static final String CAT_OPS        = "#22C55E"; // Operations         → green
    public static final String CAT_ADMIN      = "#EF4444"; // Admin              → red

    /** Lighter tint variants (for backgrounds and hover states). */
    public static final String CAT_MTA_BG     = "#EFF6FF";
    public static final String CAT_PMTA_BG    = "#F3EFFF";
    public static final String CAT_AWS_BG     = "#FEF3C7";
    public static final String CAT_AZURE_BG   = "#E0F2FE";
    public static final String CAT_MANUAL_BG  = "#CCFBF1";
    public static final String CAT_OPS_BG     = "#DCFCE7";
    public static final String CAT_ADMIN_BG   = "#FEE2E2";

    // ==================== Status Colors ====================
    public static final String SUCCESS = "#22C55E";
    public static final String SUCCESS_HOVER = "#57D9A3";
    public static final String SUCCESS_DARK = "#16A34A";
    public static final String SUCCESS_BG = "#E3FCEF";

    public static final String WARNING = "#F59E0B";
    public static final String WARNING_HOVER = "#FFC400";
    public static final String WARNING_DARK = "#FF8B00";
    public static final String WARNING_BG = "#FFFAE6";

    public static final String DANGER = "#EF4444";
    public static final String DANGER_HOVER = "#DC2626";
    public static final String DANGER_DARK = "#BF2600";
    public static final String DANGER_BG = "#FEF2F2";

    public static final String INFO = "#0065FF";
    public static final String INFO_LIGHT = "#4C9AFF";
    public static final String INFO_BG = "#DEEBFF";

    // ==================== Neutral Colors ====================
    public static final String NEUTRAL = "#64748B";
    public static final String NEUTRAL_LIGHT = "#97A0AF";
    public static final String NEUTRAL_DARK = "#475569";
    public static final String NEUTRAL_BG = "#F1F5F9";

    // ==================== Text Colors ====================
    public static final String TEXT_PRIMARY = "#1E293B";
    public static final String TEXT_SECONDARY = "#64748B";
    public static final String TEXT_TERTIARY = "#94A3B8";
    public static final String TEXT_MUTED = "#CBD5E1";
    public static final String TEXT_INVERSE = "#FFFFFF";
    public static final String TEXT_LINK = "#0052CC";
    public static final String TEXT_PLACEHOLDER = "#7A869A";
    public static final String DARK_TEXT_PLACEHOLDER = "#8B949E";

    // ==================== Background Colors ====================
    public static final String BG_PRIMARY = "#F8FAFC";
    public static final String BG_SECONDARY = "#F1F5F9";
    public static final String BG_TERTIARY = "#E2E8F0";
    public static final String BG_DARK = "#172B4D";

    // ==================== Surface Colors ====================
    public static final String SURFACE = "#FFFFFF";
    public static final String SURFACE_ELEVATED = "#FFFFFF";
    public static final String SURFACE_HOVER = "#F4F5F7";
    public static final String SURFACE_ACTIVE = "#EBECF0";

    // ==================== Border Colors ====================
    public static final String BORDER = "#E2E8F0";
    public static final String BORDER_LIGHT = "#F1F5F9";
    public static final String BORDER_MEDIUM = "#CBD5E1";
    public static final String BORDER_FOCUS = "#93C5FD";

    // ==================== Dark Mode Colors (GitHub Dark theme) ====================
    public static final String DARK_BG = "#0D1117";
    public static final String DARK_SURFACE = "#161B22";
    public static final String DARK_SURFACE_ELEVATED = "#21262D";
    public static final String DARK_SURFACE_HOVER = "#1C2128";
    public static final String DARK_BG_SECONDARY = "#161B22";
    public static final String DARK_BG_TERTIARY = "#21262D";
    public static final String DARK_BORDER = "#30363D";
    public static final String DARK_TEXT = "#C9D1D9";
    public static final String DARK_TEXT_SECONDARY = "#8B949E";
    public static final String DARK_TEXT_TERTIARY = "#6E7681";
    public static final String DARK_TEXT_MUTED = "#484F58";
    public static final String DARK_PRIMARY = "#58A6FF";
    public static final String DARK_SUCCESS = "#3FB950";
    public static final String DARK_WARNING = "#D29922";
    public static final String DARK_DANGER = "#F85149";
    public static final String DARK_INFO = "#58A6FF";
    public static final String DARK_NEUTRAL = "#484F58";
    public static final String DARK_NEUTRAL_LIGHT = "#30363D";
    public static final String DARK_ACCENT = "#79C0FF";

    // ==================== Theme-Aware Getters ====================
    // These return the correct color based on current dark/light mode

    private static boolean isDark() {
        try { return com.agency.mtacontrol.ui.ThemeManager.getInstance().isDarkMode(); }
        catch (Exception e) { return false; }
    }

    public static String textPrimary() { return isDark() ? DARK_TEXT : TEXT_PRIMARY; }
    public static String textSecondary() { return isDark() ? DARK_TEXT_SECONDARY : TEXT_SECONDARY; }
    public static String textTertiary() { return isDark() ? DARK_TEXT_TERTIARY : TEXT_TERTIARY; }
    public static String surface() { return isDark() ? DARK_SURFACE : SURFACE; }
    public static String surfaceElevated() { return isDark() ? DARK_SURFACE_ELEVATED : SURFACE_ELEVATED; }
    public static String bgPrimary() { return isDark() ? DARK_BG : BG_PRIMARY; }
    public static String bgSecondary() { return isDark() ? DARK_BG_SECONDARY : BG_SECONDARY; }
    public static String border() { return isDark() ? DARK_BORDER : BORDER; }
    public static String primary() { return isDark() ? DARK_PRIMARY : PRIMARY; }
    public static String success() { return isDark() ? DARK_SUCCESS : SUCCESS; }
    public static String warning() { return isDark() ? DARK_WARNING : WARNING; }
    public static String danger() { return isDark() ? DARK_DANGER : DANGER; }
    public static String info() { return isDark() ? DARK_INFO : INFO; }
    public static String neutral() { return isDark() ? DARK_NEUTRAL : NEUTRAL; }
    public static String accent() { return isDark() ? DARK_ACCENT : ACCENT; }

    // ==================== Spacing ====================
    public static final double SPACING_NONE = 0;
    public static final double SPACING_XXS = 2;
    public static final double SPACING_XS = 4;
    public static final double SPACING_SM = 8;
    public static final double SPACING_MD = 12;
    public static final double SPACING_LG = 16;
    public static final double SPACING_XL = 20;
    public static final double SPACING_XXL = 24;
    public static final double SPACING_XXXL = 32;
    public static final int SPACING_4XL = 40;
    public static final int SPACING_5XL = 48;
    public static final int SPACING_6XL = 64;

    // ==================== Border Radius ====================
    public static final double RADIUS_NONE = 0;
    public static final double RADIUS_XS = 4;
    public static final double RADIUS_SM = 6;
    public static final double RADIUS_MD = 8;
    public static final double RADIUS_LG = 10;
    public static final double RADIUS_XL = 12;
    public static final double RADIUS_XXL = 16;
    public static final double RADIUS_FULL = 9999;

    // ==================== Animation Timing ====================
    public static final int ANIM_INSTANT = 50;
    public static final int ANIM_FAST = 100;
    public static final int ANIM_NORMAL = 200;
    public static final int ANIM_SLOW = 300;
    public static final int ANIM_SLOWER = 400;

    // ==================== Component Heights ====================
    public static final double HEIGHT_BUTTON = 36;
    public static final double HEIGHT_BUTTON_SM = 28;
    public static final double HEIGHT_BUTTON_LG = 44;
    public static final double HEIGHT_INPUT = 36;
    public static final double HEIGHT_INPUT_SM = 28;
    public static final double HEIGHT_TABLE_ROW = 52;
    public static final double HEIGHT_TABLE_ROW_COMPACT = 40;
    public static final double HEIGHT_HEADER = 56;
    public static final double HEIGHT_NAV_ITEM = 40;

    // ==================== Component Widths ====================
    public static final double WIDTH_SIDEBAR = 240;
    public static final double WIDTH_DIALOG_SM = 400;
    public static final double WIDTH_DIALOG_MD = 560;
    public static final double WIDTH_DIALOG_LG = 720;
    public static final double WIDTH_DIALOG_XL = 900;

    // ==================== Font Sizes ====================
    public static final double FONT_XXS = 10;
    public static final double FONT_XS = 11;
    public static final double FONT_SM = 12;
    public static final double FONT_MD = 13;
    public static final double FONT_BASE = 14;
    public static final double FONT_LG = 16;
    public static final double FONT_XL = 18;
    public static final double FONT_XXL = 20;
    public static final double FONT_XXXL = 24;
    public static final double FONT_DISPLAY = 32;

    // ==================== Font Weights ====================
    public static final String FONT_WEIGHT_NORMAL = "400";
    public static final String FONT_WEIGHT_MEDIUM = "500";
    public static final String FONT_WEIGHT_SEMIBOLD = "600";
    public static final String FONT_WEIGHT_BOLD = "700";

    // ==================== Shadows ====================
    public static final String SHADOW_XS = "dropshadow(gaussian, rgba(0,0,0,0.04), 2, 0, 0, 1)";
    public static final String SHADOW_SM = "dropshadow(gaussian, rgba(0,0,0,0.05), 6, 0, 0, 2)";
    public static final String SHADOW_MD = "dropshadow(gaussian, rgba(0,0,0,0.07), 12, 0, 0, 4)";
    public static final String SHADOW_LG = "dropshadow(gaussian, rgba(0,0,0,0.08), 24, 0, 0, 8)";
    public static final String SHADOW_XL = "dropshadow(gaussian, rgba(0,0,0,0.10), 32, 0, 0, 12)";

    public static final String SHADOW_PRIMARY = "dropshadow(gaussian, rgba(0,82,204,0.25), 6, 0, 0, 2)";
    public static final String SHADOW_SUCCESS = "dropshadow(gaussian, rgba(54,179,126,0.25), 6, 0, 0, 2)";
    public static final String SHADOW_DANGER = "dropshadow(gaussian, rgba(222,53,11,0.25), 6, 0, 0, 2)";

    // Dark mode shadows
    public static final String SHADOW_DARK_SM = "dropshadow(gaussian, rgba(0,0,0,0.4), 3, 0, 0, 1)";
    public static final String SHADOW_DARK_MD = "dropshadow(gaussian, rgba(0,0,0,0.5), 6, 0, 0, 2)";
    public static final String SHADOW_DARK_LG = "dropshadow(gaussian, rgba(0,0,0,0.6), 12, 0, 0, 4)";

    // ==================== Z-Index Layers ====================
    public static final int Z_BASE = 0;
    public static final int Z_DROPDOWN = 100;
    public static final int Z_STICKY = 200;
    public static final int Z_MODAL = 300;
    public static final int Z_POPOVER = 400;
    public static final int Z_TOAST = 500;
    public static final int Z_TOOLTIP = 600;

    // ==================== Icon Sizes ====================
    public static final int ICON_XS = 10;
    public static final int ICON_SM = 12;
    public static final int ICON_MD = 14;
    public static final int ICON_BASE = 16;
    public static final int ICON_LG = 20;
    public static final int ICON_XL = 24;
    public static final int ICON_XXL = 32;

    // ==================== Helper Methods ====================

    /**
     * Convert hex color string to JavaFX Color.
     */
    public static Color color(String hex) {
        return Color.web(hex);
    }

    /**
     * Create a JavaFX Color with custom opacity.
     */
    public static Color colorWithAlpha(String hex, double opacity) {
        Color base = Color.web(hex);
        return new Color(base.getRed(), base.getGreen(), base.getBlue(), opacity);
    }

    /**
     * Generate button style string with customizable colors.
     */
    public static String buttonStyle(String bgColor, String textColor) {
        return String.format(
            "-fx-background-color: %s; -fx-text-fill: %s; " +
            "-fx-font-size: %.0fpx; -fx-font-weight: %s; " +
            "-fx-background-radius: %.0fpx; -fx-padding: 8 16; -fx-cursor: hand;",
            bgColor, textColor, FONT_MD, FONT_WEIGHT_SEMIBOLD, RADIUS_MD
        );
    }

    /**
     * Generate button style with border.
     */
    public static String buttonOutlineStyle(String borderColor, String textColor) {
        return String.format(
            "-fx-background-color: %s; -fx-text-fill: %s; " +
            "-fx-font-size: %.0fpx; -fx-font-weight: %s; " +
            "-fx-background-radius: %.0fpx; -fx-border-color: %s; " +
            "-fx-border-radius: %.0fpx; -fx-padding: 8 16; -fx-cursor: hand;",
            SURFACE, textColor, FONT_MD, FONT_WEIGHT_SEMIBOLD, RADIUS_MD, borderColor, RADIUS_MD
        );
    }

    /**
     * Generate card style string.
     */
    public static String cardStyle() {
        return String.format(
            "-fx-background-color: %s; -fx-background-radius: %.0fpx; " +
            "-fx-border-color: %s; -fx-border-radius: %.0fpx; -fx-effect: %s;",
            SURFACE, RADIUS_XL, BORDER, RADIUS_XL, SHADOW_SM
        );
    }

    /**
     * Generate card hover style string.
     */
    public static String cardHoverStyle() {
        return String.format(
            "-fx-background-color: %s; -fx-background-radius: %.0fpx; " +
            "-fx-border-color: %s; -fx-border-radius: %.0fpx; -fx-effect: %s;",
            SURFACE, RADIUS_XL, BORDER, RADIUS_XL, SHADOW_MD
        );
    }

    /**
     * Generate input field style string.
     */
    public static String inputStyle() {
        return String.format(
            "-fx-background-color: %s; -fx-border-color: %s; " +
            "-fx-border-radius: %.0fpx; -fx-background-radius: %.0fpx; " +
            "-fx-padding: 8 12; -fx-font-size: %.0fpx;",
            BG_PRIMARY, BORDER, RADIUS_MD, RADIUS_MD, FONT_MD
        );
    }

    /**
     * Style for form inputs with error state.
     */
    public static String inputErrorStyle() {
        return "-fx-border-color: " + DANGER + "; -fx-border-width: 2; " +
               "-fx-background-radius: 8; -fx-border-radius: 8; " +
               "-fx-effect: dropshadow(gaussian, rgba(239, 68, 68, 0.2), 6, 0, 0, 0);";
    }

    /**
     * Style for form inputs with success state.
     */
    public static String inputSuccessStyle() {
        return "-fx-border-color: " + SUCCESS + "; -fx-border-width: 2; " +
               "-fx-background-radius: 8; -fx-border-radius: 8;";
    }

    /**
     * Generate focused input field style string.
     */
    public static String inputFocusedStyle() {
        return String.format(
            "-fx-background-color: %s; -fx-border-color: %s; " +
            "-fx-border-radius: %.0fpx; -fx-background-radius: %.0fpx; " +
            "-fx-border-width: 2; -fx-padding: 7 11; -fx-font-size: %.0fpx;",
            SURFACE, BORDER_FOCUS, RADIUS_MD, RADIUS_MD, FONT_MD
        );
    }

    /**
     * Generate section header style.
     */
    public static String sectionHeaderStyle() {
        return String.format(
            "-fx-background-color: %s; -fx-border-color: %s; -fx-border-width: 0 0 1 0; -fx-padding: 16 20;",
            BG_SECONDARY, BORDER
        );
    }

    /**
     * Generate label style for different types.
     */
    public static String labelStyle(LabelType type) {
        return switch (type) {
            case TITLE -> String.format("-fx-font-size: %.0fpx; -fx-font-weight: %s; -fx-text-fill: %s;",
                FONT_XL, FONT_WEIGHT_SEMIBOLD, TEXT_PRIMARY);
            case SUBTITLE -> String.format("-fx-font-size: %.0fpx; -fx-font-weight: %s; -fx-text-fill: %s;",
                FONT_LG, FONT_WEIGHT_MEDIUM, TEXT_PRIMARY);
            case BODY -> String.format("-fx-font-size: %.0fpx; -fx-text-fill: %s;",
                FONT_BASE, TEXT_PRIMARY);
            case CAPTION -> String.format("-fx-font-size: %.0fpx; -fx-text-fill: %s;",
                FONT_SM, TEXT_SECONDARY);
            case MUTED -> String.format("-fx-font-size: %.0fpx; -fx-text-fill: %s;",
                FONT_SM, TEXT_MUTED);
            case LABEL -> String.format("-fx-font-size: %.0fpx; -fx-font-weight: %s; -fx-text-fill: %s;",
                FONT_SM, FONT_WEIGHT_SEMIBOLD, TEXT_PRIMARY);
        };
    }

    /**
     * Generate status badge style.
     */
    public static String statusBadgeStyle(StatusType status) {
        return switch (status) {
            case SUCCESS -> String.format(
                "-fx-background-color: %s; -fx-text-fill: %s; -fx-background-radius: 16; -fx-padding: 4 12; -fx-font-size: %.0fpx; -fx-font-weight: %s;",
                SUCCESS_BG, SUCCESS_DARK, FONT_XS, FONT_WEIGHT_SEMIBOLD);
            case WARNING -> String.format(
                "-fx-background-color: %s; -fx-text-fill: %s; -fx-background-radius: 16; -fx-padding: 4 12; -fx-font-size: %.0fpx; -fx-font-weight: %s;",
                WARNING_BG, WARNING_DARK, FONT_XS, FONT_WEIGHT_SEMIBOLD);
            case DANGER -> String.format(
                "-fx-background-color: %s; -fx-text-fill: %s; -fx-background-radius: 16; -fx-padding: 4 12; -fx-font-size: %.0fpx; -fx-font-weight: %s;",
                DANGER_BG, DANGER_DARK, FONT_XS, FONT_WEIGHT_SEMIBOLD);
            case INFO -> String.format(
                "-fx-background-color: %s; -fx-text-fill: %s; -fx-background-radius: 16; -fx-padding: 4 12; -fx-font-size: %.0fpx; -fx-font-weight: %s;",
                INFO_BG, PRIMARY_HOVER, FONT_XS, FONT_WEIGHT_SEMIBOLD);
            case NEUTRAL -> String.format(
                "-fx-background-color: %s; -fx-text-fill: %s; -fx-background-radius: 16; -fx-padding: 4 12; -fx-font-size: %.0fpx; -fx-font-weight: %s;",
                NEUTRAL_BG, NEUTRAL_DARK, FONT_XS, FONT_WEIGHT_SEMIBOLD);
        };
    }

    // ==================== Enums ====================

    public enum LabelType {
        TITLE, SUBTITLE, BODY, CAPTION, MUTED, LABEL
    }

    public enum StatusType {
        SUCCESS, WARNING, DANGER, INFO, NEUTRAL
    }

    public enum ButtonType {
        PRIMARY, SECONDARY, SUCCESS, DANGER, WARNING, GHOST, LINK, ACCENT
    }

    // ==================== CSS Class Helpers ====================

    /**
     * Apply CSS button styling to a Button via style classes.
     * This replaces inline setStyle() calls with CSS-driven styling,
     * enabling hover/focus/pressed/disabled states and dark mode support.
     */
    public static void styleButton(javafx.scene.control.Button btn, ButtonType type) {
        btn.getStyleClass().add("button");
        switch (type) {
            case PRIMARY -> btn.getStyleClass().add("button-primary");
            case SECONDARY -> btn.getStyleClass().add("button-secondary");
            case SUCCESS -> btn.getStyleClass().add("button-success");
            case DANGER -> btn.getStyleClass().add("button-danger");
            case WARNING -> btn.getStyleClass().add("button-warning");
            case GHOST -> btn.getStyleClass().add("button-ghost");
            case LINK -> btn.getStyleClass().add("button-link");
            case ACCENT -> btn.getStyleClass().add("button-accent");
        }
    }

    /**
     * Apply compact toolbar button sizing via CSS class.
     */
    public static void styleToolbarButton(javafx.scene.control.Button btn, ButtonType type) {
        styleButton(btn, type);
        btn.getStyleClass().add("button-toolbar");
    }

    // ==================== CSS Class Application Helpers ====================
    // These methods apply CSS classes instead of inline styles.
    // Use these in preference to the inline style generators above.

    /**
     * Apply label typography via CSS class. Replaces labelStyle() inline strings.
     */
    public static void applyLabelClass(javafx.scene.control.Label label, LabelType type) {
        label.getStyleClass().removeAll("label-title", "label-subtitle", "label-body",
            "label-caption", "label-muted", "label-field");
        String cls = switch (type) {
            case TITLE -> "label-title";
            case SUBTITLE -> "label-subtitle";
            case BODY -> "label-body";
            case CAPTION -> "label-caption";
            case MUTED -> "label-caption"; // maps to same visual
            case LABEL -> "label-field";
        };
        label.getStyleClass().add(cls);
    }

    /**
     * Create a label with CSS class styling.
     */
    public static javafx.scene.control.Label createStyledLabel(String text, LabelType type) {
        javafx.scene.control.Label label = new javafx.scene.control.Label(text);
        applyLabelClass(label, type);
        return label;
    }

    /**
     * Apply card styling via CSS class. Replaces cardStyle() inline string.
     */
    public static void applyCardClass(javafx.scene.layout.Region node) {
        node.setStyle("");
        if (!node.getStyleClass().contains("card")) {
            node.getStyleClass().add("card");
        }
    }

    /**
     * Apply interactive card (with CSS :hover). Replaces applyInteractiveCard().
     */
    public static void applyInteractiveCardClass(javafx.scene.layout.Region node) {
        node.setStyle("");
        node.getStyleClass().removeAll("card", "card-interactive");
        node.getStyleClass().add("card-interactive");
    }

    /**
     * Apply form section styling via CSS class. Replaces inline form-section styles.
     */
    public static void applyFormSectionClass(javafx.scene.layout.Region node) {
        node.setStyle("");
        if (!node.getStyleClass().contains("form-section")) {
            node.getStyleClass().add("form-section");
        }
    }

    /**
     * Apply section box styling via CSS class.
     */
    public static void applySectionBoxClass(javafx.scene.layout.Region node) {
        node.setStyle("");
        if (!node.getStyleClass().contains("section-box")) {
            node.getStyleClass().add("section-box");
        }
    }

    /**
     * Apply dialog header styling via CSS class.
     */
    public static void applyDialogHeaderClass(javafx.scene.layout.Region node) {
        node.setStyle("");
        if (!node.getStyleClass().contains("dialog-header")) {
            node.getStyleClass().add("dialog-header");
        }
    }

    /**
     * Apply dialog footer styling via CSS class.
     */
    public static void applyDialogFooterClass(javafx.scene.layout.Region node) {
        node.setStyle("");
        if (!node.getStyleClass().contains("dialog-footer")) {
            node.getStyleClass().add("dialog-footer");
        }
    }

    /**
     * Apply alert box styling via CSS class.
     */
    public static void applyAlertBoxClass(javafx.scene.layout.Region node, StatusType status) {
        node.getStyleClass().removeAll("alert-box", "alert-box-info", "alert-box-success",
            "alert-box-warning", "alert-box-danger", "alert-box-neutral");
        node.getStyleClass().add("alert-box");
        String cls = switch (status) {
            case SUCCESS -> "alert-box-success";
            case WARNING -> "alert-box-warning";
            case DANGER -> "alert-box-danger";
            case INFO -> "alert-box-info";
            case NEUTRAL -> "alert-box-neutral";
        };
        node.getStyleClass().add(cls);
    }

    /**
     * Apply styled input CSS class to a TextField. Replaces inputStyle() inline string.
     */
    public static void applyStyledInputClass(javafx.scene.control.TextField field) {
        field.setStyle("");
        if (!field.getStyleClass().contains("styled-input")) {
            field.getStyleClass().add("styled-input");
        }
    }

    /**
     * Apply styled textarea CSS class.
     */
    public static void applyStyledTextAreaClass(javafx.scene.control.TextArea area) {
        area.setStyle("");
        if (!area.getStyleClass().contains("styled-textarea")) {
            area.getStyleClass().add("styled-textarea");
        }
    }

    /**
     * Apply styled combo box CSS class.
     */
    public static void applyStyledComboClass(javafx.scene.control.ComboBox<?> combo) {
        combo.setStyle("");
        if (!combo.getStyleClass().contains("styled-combo")) {
            combo.getStyleClass().add("styled-combo");
        }
    }

    /**
     * Apply badge status styling via CSS classes.
     */
    public static void applyBadgeStatusClass(javafx.scene.layout.Region node, StatusType status) {
        node.getStyleClass().removeAll("badge-status-success", "badge-status-warning",
            "badge-status-danger", "badge-status-info", "badge-status-neutral",
            "badge-status-active", "badge-status-inactive", "badge-status-pending",
            "badge-status-running", "badge-status-stopped", "badge-status-error");
        String cls = switch (status) {
            case SUCCESS -> "badge-status-success";
            case WARNING -> "badge-status-warning";
            case DANGER -> "badge-status-danger";
            case INFO -> "badge-status-info";
            case NEUTRAL -> "badge-status-neutral";
        };
        node.getStyleClass().add(cls);
    }

    /**
     * Apply separator line styling via CSS class.
     */
    public static void applySeparatorClass(javafx.scene.layout.Region separator) {
        separator.setStyle("");
        separator.setMinHeight(1);
        separator.setMaxHeight(1);
        if (!separator.getStyleClass().contains("separator-line")) {
            separator.getStyleClass().add("separator-line");
        }
    }
}
