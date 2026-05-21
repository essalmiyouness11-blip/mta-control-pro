package com.agency.mtacontrol.ui.components.diagnostics;

import com.agency.mtacontrol.security.VaultService;
import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

/**
 * Utility for checking whether the local vault is stale relative to disk
 * (another process or S3 sync wrote a newer revision) and prompting the
 * user to reload before continuing with destructive edits.
 *
 * <p>Call {@link #checkAndWarnIfStale(VaultService, String)} at the start of
 * any admin-facing "save" flow that mutates shared org resources. Cheap —
 * a single encrypted-read + version compare. Returns true if the save should
 * proceed, false if the user chose to abort or reload.
 */
public final class VaultConflictPrompt {

    private VaultConflictPrompt() {}

    /**
     * If the vault on disk has a newer revision than what we loaded, show a
     * conflict dialog offering "Reload" or "Save anyway" (force).
     *
     * @param operation short description for the dialog ("save AWS account", etc.)
     * @return true if caller should proceed, false if caller should abort
     */
    public static boolean checkAndWarnIfStale(VaultService vaultService, String operation) {
        if (vaultService == null) return true;
        if (!vaultService.isVaultStale()) return true;

        Alert alert = new Alert(Alert.AlertType.WARNING);
        alert.setTitle("Vault Changed Externally");
        alert.setHeaderText(null);

        FontIcon icon = new FontIcon(FontAwesomeSolid.EXCLAMATION_TRIANGLE);
        icon.setIconSize(22);
        try { icon.setIconColor(javafx.scene.paint.Color.web(AppTheme.WARNING_DARK)); } catch (Exception ignored) {}

        Label title = new Label("Someone else changed the vault");
        title.setStyle("-fx-font-size: 14px; -fx-font-weight: 700; -fx-text-fill: " + AppTheme.TEXT_PRIMARY + ";");

        Label detail = new Label(
                "The vault on disk has newer changes than your view.\n"
                + "This can happen when a teammate just saved, a background sync pulled, "
                + "or another action you took moments ago is still settling.\n\n"
                + "If you " + (operation == null ? "save" : operation)
                + " right now, you may overwrite those newer changes.\n\n"
                + "Recommended: Reload to pick up the latest, then retry your change."
        );
        detail.setWrapText(true);
        detail.setStyle("-fx-font-size: 12px; -fx-text-fill: " + AppTheme.TEXT_SECONDARY + ";");

        HBox headerBox = new HBox(AppTheme.SPACING_MD, icon, title);
        headerBox.setAlignment(javafx.geometry.Pos.CENTER_LEFT);

        VBox content = new VBox(AppTheme.SPACING_SM, headerBox, detail);
        content.setPadding(new javafx.geometry.Insets(12));
        content.setPrefWidth(460);
        alert.getDialogPane().setContent(content);

        ButtonType reload = new ButtonType("Reload vault", ButtonBar.ButtonData.YES);
        ButtonType force = new ButtonType("Save anyway", ButtonBar.ButtonData.OTHER);
        ButtonType cancel = new ButtonType("Cancel", ButtonBar.ButtonData.CANCEL_CLOSE);
        alert.getButtonTypes().setAll(reload, force, cancel);

        // Theme the dialog
        try {
            String awsCss = VaultConflictPrompt.class.getResource("/css/aws-theme.css") != null
                    ? VaultConflictPrompt.class.getResource("/css/aws-theme.css").toExternalForm() : null;
            if (awsCss != null) alert.getDialogPane().getStylesheets().add(awsCss);
        } catch (Exception ignored) {}

        var result = alert.showAndWait();
        if (result.isEmpty()) return false;
        ButtonType choice = result.get();
        if (choice == reload) {
            // Actually pull the newer revision from disk into memory before
            // returning — previously this method only showed a toast claiming
            // "vault reloaded" without calling reloadFromDisk(), so the user's
            // next attempt hit the same staleness warning and the only escape
            // was Cancel. Real reload makes the retry succeed first time.
            try {
                vaultService.reloadFromDisk();
                com.agency.mtacontrol.ui.components.ToastNotification.success(
                        "Vault reloaded — retry your change now.");
            } catch (Exception e) {
                com.agency.mtacontrol.ui.components.ToastNotification.error(
                        "Reload failed: " + e.getMessage());
            }
            return false;
        }
        return choice == force;
    }
}
