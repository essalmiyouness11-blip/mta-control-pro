package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.model.SyncMetadata;
import com.agency.mtacontrol.service.sync.SyncAwareVaultService.ConflictAction;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/**
 * Dialog shown when an ETag mismatch (sync conflict) occurs during push.
 * Provides options to pull remote, force push, or work offline.
 */
public class SyncConflictDialog extends BaseDialog<ConflictAction> {

    private static final DateTimeFormatter FORMATTER =
            DateTimeFormatter.ofPattern("MMM dd, yyyy HH:mm:ss").withZone(ZoneId.systemDefault());

    private ConflictAction selectedAction;

    public SyncConflictDialog(SyncMetadata remoteMetadata, boolean canForcePush) {
        super("Sync Conflict", FontAwesomeSolid.EXCLAMATION_TRIANGLE, DialogType.WARNING);
        setHeaderDescription("The remote vault was modified while you were working. Choose how to resolve this conflict.");
        buildContent(remoteMetadata, canForcePush);
        setDialogSizeConstraints(400, 480, 560, 300, 380, 480);

        setResultConverter(buttonType -> selectedAction);
    }

    private void buildContent(SyncMetadata metadata, boolean canForcePush) {
        // Conflict info
        String modifiedBy = metadata != null && metadata.getLastModifiedBy() != null
                ? metadata.getLastModifiedBy() : "another user";
        String modifiedAt = metadata != null && metadata.getLastModifiedAt() != null
                ? FORMATTER.format(metadata.getLastModifiedAt()) : "recently";

        HBox warningBox = createInfoBox(
                "Remote vault was modified by \"" + modifiedBy + "\" at " + modifiedAt + ".",
                DialogType.WARNING
        );

        addContent(warningBox);

        // Option 1: Pull remote
        VBox pullOption = createOptionCard(
                "Pull Remote Changes",
                "Download the latest remote vault and discard your unsaved local changes. This is the safest option.",
                FontAwesomeSolid.CLOUD_DOWNLOAD_ALT,
                COLOR_PRIMARY,
                true
        );
        pullOption.setOnMouseClicked(e -> {
            selectedAction = ConflictAction.PULL_REMOTE;
            close();
        });

        addContent(pullOption);

        // Option 2: Force push (admin only)
        if (canForcePush) {
            VBox forceOption = createOptionCard(
                    "Force Push My Changes",
                    "Overwrite the remote vault with your local changes. This will discard \"" + modifiedBy + "\"'s changes.",
                    FontAwesomeSolid.CLOUD_UPLOAD_ALT,
                    COLOR_DANGER,
                    false
            );
            forceOption.setOnMouseClicked(e -> {
                selectedAction = ConflictAction.FORCE_PUSH;
                close();
            });

            addContent(forceOption);
        }

        // Footer: Work Offline button
        Button offlineBtn = new Button("Work Offline");
        styleSecondaryButton(offlineBtn);
        offlineBtn.setOnAction(e -> {
            selectedAction = null;
            close();
        });

        setFooterButtons(offlineBtn);
    }

    private VBox createOptionCard(String title, String description, org.kordamp.ikonli.Ikon icon,
                                   String accentColor, boolean recommended) {
        VBox card = new VBox(6);
        card.setPadding(new Insets(14));
        card.setStyle("-fx-background-color: white; -fx-background-radius: 8; " +
                "-fx-border-color: " + (recommended ? accentColor : COLOR_BORDER) + "; " +
                "-fx-border-radius: 8; -fx-border-width: " + (recommended ? "2" : "1") + "; -fx-cursor: hand;");

        HBox header = new HBox(10);
        header.setAlignment(Pos.CENTER_LEFT);

        org.kordamp.ikonli.javafx.FontIcon cardIcon = new org.kordamp.ikonli.javafx.FontIcon(icon);
        cardIcon.setIconSize(18);
        cardIcon.setIconColor(javafx.scene.paint.Color.web(accentColor));

        Label titleLabel = new Label(title + (recommended ? " (Recommended)" : ""));
        titleLabel.setStyle("-fx-font-size: 14px; -fx-font-weight: 600; -fx-text-fill: " + COLOR_TEXT + ";");
        header.getChildren().addAll(cardIcon, titleLabel);

        Label descLabel = new Label(description);
        descLabel.setWrapText(true);
        descLabel.setStyle("-fx-font-size: 12px; -fx-text-fill: " + COLOR_TEXT_SUBTLE + ";");

        card.getChildren().addAll(header, descLabel);

        card.setOnMouseEntered(e -> card.setStyle("-fx-background-color: " + COLOR_BACKGROUND_SUBTLE + "; " +
                "-fx-background-radius: 8; -fx-border-color: " + accentColor + "; " +
                "-fx-border-radius: 8; -fx-border-width: 2; -fx-cursor: hand;"));
        card.setOnMouseExited(e -> card.setStyle("-fx-background-color: white; -fx-background-radius: 8; " +
                "-fx-border-color: " + (recommended ? accentColor : COLOR_BORDER) + "; " +
                "-fx-border-radius: 8; -fx-border-width: " + (recommended ? "2" : "1") + "; -fx-cursor: hand;"));

        return card;
    }
}
