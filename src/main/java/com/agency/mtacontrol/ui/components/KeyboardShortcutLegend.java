package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.animation.FadeTransition;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.util.Duration;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

/**
 * Keyboard shortcut legend overlay.
 * Shows all available keyboard shortcuts in a modal overlay.
 * Toggled with Ctrl+/ or ? key.
 */
public class KeyboardShortcutLegend extends StackPane {

    private final VBox panel;
    private boolean visible = false;

    public KeyboardShortcutLegend() {
        setPickOnBounds(false);
        setMouseTransparent(true);

        // Semi-transparent backdrop
        Region backdrop = new Region();
        backdrop.setStyle("-fx-background-color: rgba(0,0,0,0.5);");
        backdrop.setOnMouseClicked(e -> hide());

        // Main panel
        panel = new VBox(16);
        panel.setMaxWidth(520);
        panel.setMaxHeight(500);
        panel.setPadding(new Insets(24));
        panel.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-background-radius: 12; " +
                "-fx-effect: " + AppTheme.SHADOW_XL + ";");
        StackPane.setAlignment(panel, Pos.CENTER);

        // Header
        HBox header = new HBox(12);
        header.setAlignment(Pos.CENTER_LEFT);

        FontIcon keyboardIcon = new FontIcon(FontAwesomeSolid.KEYBOARD);
        keyboardIcon.setIconSize(20);
        keyboardIcon.setIconColor(Color.web(AppTheme.PRIMARY));

        Label title = new Label("Keyboard Shortcuts");
        title.setStyle("-fx-font-size: 18px; -fx-font-weight: bold; -fx-text-fill: " + AppTheme.textPrimary() + ";");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Label closeHint = new Label("Press Esc to close");
        closeHint.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.textTertiary() + ";");

        header.getChildren().addAll(keyboardIcon, title, spacer, closeHint);

        // Shortcut sections
        VBox shortcuts = new VBox(12);

        shortcuts.getChildren().addAll(
                createSection("Navigation",
                        shortcutRow("Ctrl + D", "Go to Dashboard"),
                        shortcutRow("Ctrl + R", "Refresh current view"),
                        shortcutRow("Ctrl + F", "Focus search field"),
                        shortcutRow("Ctrl + Shift + A", "Switch cloud account")
                ),
                createSection("Actions",
                        shortcutRow("Ctrl + N", "New item"),
                        shortcutRow("Ctrl + S", "Save / Apply"),
                        shortcutRow("Delete", "Delete selected")
                ),
                createSection("Views",
                        shortcutRow("Ctrl + 1", "MTA Operations"),
                        shortcutRow("Ctrl + 2", "AWS Cloud"),
                        shortcutRow("Ctrl + 3", "Azure Cloud"),
                        shortcutRow("Ctrl + /", "Toggle this legend")
                )
        );

        panel.getChildren().addAll(header, shortcuts);
        panel.setOpacity(0);

        getChildren().addAll(backdrop, panel);
        setVisible(false);
        setManaged(false);
    }

    private VBox createSection(String title, HBox... rows) {
        VBox section = new VBox(8);

        Label sectionTitle = new Label(title);
        sectionTitle.setStyle("-fx-font-size: 11px; -fx-font-weight: 700; -fx-text-fill: " +
                AppTheme.textTertiary() + "; -fx-text-transform: uppercase;");

        Region divider = new Region();
        divider.setMinHeight(1);
        divider.setMaxHeight(1);
        divider.setStyle("-fx-background-color: " + AppTheme.BORDER_LIGHT + ";");

        section.getChildren().add(sectionTitle);
        section.getChildren().add(divider);
        section.getChildren().addAll(rows);
        return section;
    }

    private HBox shortcutRow(String keys, String description) {
        HBox row = new HBox(12);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(2, 0, 2, 0));

        // Key badges
        HBox keyBox = new HBox(4);
        keyBox.setAlignment(Pos.CENTER_LEFT);
        keyBox.setMinWidth(120);

        String[] keyParts = keys.split(" \\+ ");
        for (int i = 0; i < keyParts.length; i++) {
            Label keyLabel = new Label(keyParts[i].trim());
            keyLabel.setStyle("-fx-font-size: 11px; -fx-font-weight: 600; -fx-text-fill: " + AppTheme.textPrimary() + "; " +
                    "-fx-background-color: " + AppTheme.bgSecondary() + "; -fx-background-radius: 4; " +
                    "-fx-border-color: " + AppTheme.border() + "; -fx-border-radius: 4; " +
                    "-fx-padding: 2 8; -fx-min-width: 28; -fx-alignment: center;");
            keyBox.getChildren().add(keyLabel);

            if (i < keyParts.length - 1) {
                Label plus = new Label("+");
                plus.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.textTertiary() + ";");
                keyBox.getChildren().add(plus);
            }
        }

        Label descLabel = new Label(description);
        descLabel.setStyle("-fx-font-size: 13px; -fx-text-fill: " + AppTheme.textSecondary() + ";");

        row.getChildren().addAll(keyBox, descLabel);
        return row;
    }

    /**
     * Show the legend overlay.
     */
    public void show() {
        if (visible) return;
        visible = true;
        setMouseTransparent(false);
        setVisible(true);
        setManaged(true);

        FadeTransition fadeIn = new FadeTransition(Duration.millis(AppTheme.ANIM_FAST), panel);
        fadeIn.setFromValue(0);
        fadeIn.setToValue(1);
        fadeIn.play();
    }

    /**
     * Hide the legend overlay.
     */
    public void hide() {
        if (!visible) return;
        visible = false;

        FadeTransition fadeOut = new FadeTransition(Duration.millis(AppTheme.ANIM_FAST), panel);
        fadeOut.setFromValue(1);
        fadeOut.setToValue(0);
        fadeOut.setOnFinished(e -> {
            setVisible(false);
            setManaged(false);
            setMouseTransparent(true);
        });
        fadeOut.play();
    }

    /**
     * Toggle visibility.
     */
    public void toggle() {
        if (visible) hide();
        else show();
    }

    /**
     * Check if currently visible.
     */
    public boolean isShowing() {
        return visible;
    }
}
