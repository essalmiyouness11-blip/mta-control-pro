package com.agency.mtacontrol.ui.components.diagnostics;

import com.agency.mtacontrol.security.AdminBreakGlassService;
import com.agency.mtacontrol.security.PersonalKeyService;
import com.agency.mtacontrol.ui.components.BaseDialog;
import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.geometry.Insets;
import javafx.scene.control.*;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.VBox;
import javafx.stage.Window;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.Base64;

/**
 * Admin-facing "open this user's personal files" dialog. Requires the
 * team master password + a reason; leaves an audited activity-stream
 * entry that the target user will see on their next login.
 *
 * <p>Returns the unwrapped personal key (base64 for display) or a
 * success marker so the caller UI can surface the user's data. The
 * calling code OWNS the byte[] returned by the service and must wipe
 * it when done.
 *
 * <p>Minimal UI on purpose: this is a security-critical entry point —
 * the fewer widgets + states, the smaller the attack surface and the
 * easier it is to reason about.
 */
public class AdminBreakGlassDialog extends BaseDialog<AdminBreakGlassDialog.Result> {

    private static final Logger log = LoggerFactory.getLogger(AdminBreakGlassDialog.class);

    private final TextField usernameField = new TextField();
    private final PasswordField masterPasswordField = new PasswordField();
    private final TextArea reasonField = new TextArea();
    private final Label statusLabel = new Label();

    private final Path vaultDirectory;

    public AdminBreakGlassDialog(Window owner, Path vaultDirectory) {
        this.vaultDirectory = vaultDirectory;
        initOwner(owner);
        setTitle("Admin Break-Glass Access");
        setResizable(false);

        Label title = new Label("Admin Break-Glass Access");
        title.setStyle("-fx-font-size: 14px; -fx-font-weight: 700; -fx-text-fill: "
                + AppTheme.TEXT_PRIMARY + ";");

        Label subtitle = new Label(
                "Unwraps another user's personal key via the admin recovery lane. "
                + "This action is audited and visible to the target user on their next login.");
        subtitle.setWrapText(true);
        subtitle.setMaxWidth(520);
        subtitle.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.TEXT_SECONDARY + ";");

        GridPane form = new GridPane();
        form.setHgap(10);
        form.setVgap(10);
        form.setPadding(new Insets(14, 0, 6, 0));

        usernameField.setPromptText("e.g. alice");
        masterPasswordField.setPromptText("Team master password");
        reasonField.setPromptText("Required — e.g. 'compliance review 2026-Q2'");
        reasonField.setPrefRowCount(3);
        reasonField.setWrapText(true);

        form.add(label("Target user"), 0, 0);
        form.add(usernameField, 1, 0);
        form.add(label("Master password"), 0, 1);
        form.add(masterPasswordField, 1, 1);
        form.add(label("Reason"), 0, 2);
        form.add(reasonField, 1, 2);

        statusLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.TEXT_TERTIARY + ";");

        VBox root = new VBox(AppTheme.SPACING_SM, title, subtitle, form, statusLabel);
        root.setPadding(new Insets(16));
        root.setPrefWidth(560);
        getDialogPane().setContent(root);

        ButtonType unwrapBtn = new ButtonType("Unwrap & Access", ButtonBar.ButtonData.OK_DONE);
        getDialogPane().getButtonTypes().setAll(unwrapBtn, ButtonType.CANCEL);

        // Block OK until the required fields are populated
        javafx.scene.Node okNode = getDialogPane().lookupButton(unwrapBtn);
        okNode.setDisable(true);
        Runnable revalidate = () -> okNode.setDisable(
                usernameField.getText().isBlank()
                || masterPasswordField.getText().isEmpty()
                || reasonField.getText().isBlank());
        usernameField.textProperty().addListener((o, a, b) -> revalidate.run());
        masterPasswordField.textProperty().addListener((o, a, b) -> revalidate.run());
        reasonField.textProperty().addListener((o, a, b) -> revalidate.run());

        setResultConverter(bt -> {
            if (bt != unwrapBtn) return null;
            return performUnwrap();
        });
    }

    private Result performUnwrap() {
        String target = usernameField.getText().trim();
        String reason = reasonField.getText().trim();
        char[] password = masterPasswordField.getText().toCharArray();

        byte[] personalKey = null;
        try {
            AdminBreakGlassService svc = new AdminBreakGlassService(vaultDirectory);
            personalKey = svc.unwrapUserPersonalKey(target, password, reason);

            // For MVP, surface a base64 fingerprint of the key (truncated)
            // so the admin can confirm the unwrap worked, and hold the key
            // bytes on the Result for whatever the caller wants to decrypt.
            return new Result(target, reason, personalKey);
        } catch (Exception e) {
            log.warn("Break-glass unwrap failed for '{}': {}", target, e.getMessage());
            Alert err = new Alert(Alert.AlertType.ERROR);
            err.setTitle("Break-glass failed");
            err.setHeaderText("Could not unwrap personal key");
            err.setContentText(e.getMessage());
            err.initOwner(getOwner());
            err.showAndWait();
            if (personalKey != null) PersonalKeyService.wipe(personalKey);
            return null;
        } finally {
            java.util.Arrays.fill(password, '\0');
        }
    }

    private static Label label(String text) {
        Label l = new Label(text);
        l.setStyle("-fx-font-size: 11px; -fx-font-weight: 600; -fx-text-fill: "
                + AppTheme.TEXT_SECONDARY + ";");
        return l;
    }

    /**
     * Dialog result. The caller OWNS {@link #personalKey} and MUST call
     * {@link PersonalKeyService#wipe(byte[])} on it when done decrypting
     * the target user's files.
     */
    public static final class Result {
        private final String targetUsername;
        private final String reason;
        private final byte[] personalKey;

        public Result(String targetUsername, String reason, byte[] personalKey) {
            this.targetUsername = targetUsername;
            this.reason = reason;
            this.personalKey = personalKey;
        }
        public String targetUsername() { return targetUsername; }
        public String reason() { return reason; }
        public byte[] personalKey() { return personalKey; }

        /** Fingerprint suitable for UI confirmation — first 8 bytes of the
         *  key base64-encoded. Don't use for crypto; this is for display. */
        public String keyFingerprint() {
            if (personalKey == null || personalKey.length < 8) return "(empty)";
            byte[] head = new byte[8];
            System.arraycopy(personalKey, 0, head, 0, 8);
            return Base64.getEncoder().encodeToString(head);
        }
    }
}
