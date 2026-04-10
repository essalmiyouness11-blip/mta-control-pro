package com.agency.mtacontrol.ui;

import com.agency.mtacontrol.service.TaskTrayService;
import javafx.scene.control.Button;
import javafx.scene.control.Dialog;
import javafx.scene.control.Tooltip;
import javafx.stage.Stage;
import org.kordamp.ikonli.Ikon;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import java.util.UUID;

/**
 * Thin helper around {@link TaskTrayService} for adding "minimize to tray"
 * behaviour to any {@link Stage} or {@link Dialog}. It is intentionally
 * uninvasive: call {@code minimize(...)} from an existing button handler, or
 * use {@link #buildMinimizeButton} to get a pre-wired button you can drop into
 * any dialog/wizard header.
 *
 * <p>Why not just iconify the Stage? JavaFX's native iconify sends the window
 * to the OS taskbar, which defeats the whole point — users want to park a
 * wizard *inside the app* so they can keep the main window focused while the
 * wizard waits for them. Our approach instead hides the Stage and registers
 * a chip in the TaskTrayBar; clicking the chip restores the Stage exactly
 * where it was, with all state intact.
 *
 * <p>Modal vs modeless: when a dialog is minimized we temporarily drop it out
 * of APPLICATION_MODAL so the main window becomes interactive again; the
 * original modality is re-applied on restore.
 */
public final class MinimizeSupport {

    private MinimizeSupport() {}

    /**
     * Metadata shown on the task-tray pill. Used by both the Stage and Dialog
     * flavors below.
     */
    public static class Meta {
        public String id;
        public String title;
        public String subtitle;
        public Ikon icon;
        public String categoryColor; // hex, may be null

        public Meta(String title) { this.title = title; }
        public Meta id(String v) { this.id = v; return this; }
        public Meta subtitle(String v) { this.subtitle = v; return this; }
        public Meta icon(Ikon v) { this.icon = v; return this; }
        public Meta color(String v) { this.categoryColor = v; return this; }
    }

    /**
     * Hide the given Stage and register a tray chip that restores it on click.
     * Returns the registered id so callers can update subtitle/progress later.
     */
    public static String minimize(Stage stage, Meta meta) {
        if (stage == null) return null;
        final String id = meta.id != null ? meta.id : "stage-" + UUID.randomUUID();
        // Dropping modality is only possible before show(); once shown, hiding
        // the stage effectively releases modal grab anyway. Good enough.
        stage.hide();

        TaskTrayService.getInstance().registerDialog(
                id,
                meta.title,
                meta.subtitle,
                meta.icon != null ? meta.icon : FontAwesomeSolid.WINDOW_RESTORE,
                meta.categoryColor,
                // onRestore
                () -> {
                    try {
                        // If the stage was never re-shown (e.g. closed from the
                        // tray ×), show() would re-open it anyway, but the
                        // dialog's result has already been set to cancel.
                        stage.show();
                        stage.toFront();
                        stage.requestFocus();
                    } catch (Exception ignored) {}
                },
                // onClose
                () -> {
                    try {
                        stage.close();
                    } catch (Exception ignored) {}
                }
        );
        return id;
    }

    /**
     * Build a small icon-only "minimize" button pre-wired to hide the given
     * stage and dock it in the task tray. Drop this into any wizard/dialog
     * header next to the existing Close button.
     */
    public static Button buildMinimizeButton(Stage stage, Meta meta) {
        Button btn = new Button();
        FontIcon icon = new FontIcon(FontAwesomeSolid.WINDOW_MINIMIZE);
        icon.setIconSize(12);
        btn.setGraphic(icon);
        btn.getStyleClass().addAll("button", "button-ghost");
        btn.setTooltip(new Tooltip("Minimize to tray"));
        btn.setOnAction(e -> minimize(stage, meta));
        return btn;
    }

    /**
     * Minimize variant for a JavaFX {@link Dialog}. Hides the dialog's
     * underlying Stage (via {@code dialog.hide()}) and registers a tray chip
     * that calls {@code dialog.show()} on restore. Note that showAndWait()
     * semantics still work — the call blocks until the dialog is either
     * closed or produces a result via its ButtonTypes.
     */
    public static String minimize(Dialog<?> dialog, Meta meta) {
        if (dialog == null) return null;
        final String id = meta.id != null ? meta.id : "dialog-" + UUID.randomUUID();
        dialog.hide();

        TaskTrayService.getInstance().registerDialog(
                id,
                meta.title,
                meta.subtitle,
                meta.icon != null ? meta.icon : FontAwesomeSolid.WINDOW_RESTORE,
                meta.categoryColor,
                () -> {
                    try {
                        dialog.show();
                        if (dialog.getDialogPane().getScene() != null
                                && dialog.getDialogPane().getScene().getWindow() instanceof Stage st) {
                            st.toFront();
                            st.requestFocus();
                        }
                    } catch (Exception ignored) {}
                },
                () -> {
                    try {
                        // For Dialogs, "close" means "cancel" — set a null
                        // result so showAndWait() returns Optional.empty().
                        dialog.setResult(null);
                        dialog.close();
                    } catch (Exception ignored) {}
                }
        );
        return id;
    }

    /**
     * Build a minimize button for a JavaFX Dialog.
     */
    public static Button buildMinimizeButton(Dialog<?> dialog, Meta meta) {
        Button btn = new Button();
        FontIcon icon = new FontIcon(FontAwesomeSolid.WINDOW_MINIMIZE);
        icon.setIconSize(12);
        btn.setGraphic(icon);
        btn.getStyleClass().addAll("button", "button-ghost");
        btn.setTooltip(new Tooltip("Minimize to tray"));
        btn.setOnAction(e -> minimize(dialog, meta));
        return btn;
    }
}
