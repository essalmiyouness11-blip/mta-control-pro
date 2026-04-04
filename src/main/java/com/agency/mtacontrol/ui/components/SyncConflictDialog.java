package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.model.SyncMetadata;
import com.agency.mtacontrol.service.sync.SyncAwareVaultService.ConflictAction;
import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.stage.Modality;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/**
 * Modern sync conflict resolution dialog.
 * Shows conflict details and provides clear action buttons with confirmation.
 */
public class SyncConflictDialog extends Dialog<ConflictAction> {

    private static final DateTimeFormatter FORMATTER =
            DateTimeFormatter.ofPattern("MMM dd, yyyy 'at' HH:mm").withZone(ZoneId.systemDefault());

    public SyncConflictDialog(SyncMetadata remoteMetadata, boolean canForcePush) {
        setTitle("Sync Conflict");
        initModality(Modality.APPLICATION_MODAL);
        setResizable(false);

        DialogPane pane = getDialogPane();
        pane.setContent(buildContent(remoteMetadata, canForcePush));
        pane.getButtonTypes().add(ButtonType.CLOSE);
        pane.lookupButton(ButtonType.CLOSE).setVisible(false);
        pane.lookupButton(ButtonType.CLOSE).setManaged(false);
        pane.setStyle("-fx-background-color: " + AppTheme.surface() + ";");
        pane.setPrefWidth(480);

        setResultConverter(bt -> null);
    }

    private VBox buildContent(SyncMetadata metadata, boolean canForcePush) {
        VBox root = new VBox(0);

        // ─── Header ───
        HBox header = new HBox(12);
        header.setAlignment(Pos.CENTER_LEFT);
        header.setPadding(new Insets(20, 24, 16, 24));
        header.setStyle("-fx-background-color: " + AppTheme.bgSecondary() + "; -fx-border-color: " +
                AppTheme.border() + "; -fx-border-width: 0 0 1 0;");

        FontIcon conflictIcon = new FontIcon(FontAwesomeSolid.EXCLAMATION_TRIANGLE);
        conflictIcon.setIconSize(28);
        conflictIcon.setIconColor(Color.web(AppTheme.WARNING));

        VBox headerText = new VBox(2);
        Label titleLabel = new Label("Sync Conflict Detected");
        titleLabel.setStyle("-fx-font-size: 18px; -fx-font-weight: 700; -fx-text-fill: " + AppTheme.textPrimary() + ";");
        Label subLabel = new Label("The remote vault has been modified by another team member");
        subLabel.setStyle("-fx-font-size: 12px; -fx-text-fill: " + AppTheme.textSecondary() + ";");
        headerText.getChildren().addAll(titleLabel, subLabel);

        header.getChildren().addAll(conflictIcon, headerText);

        // ─── Conflict Details Card ───
        String modifiedBy = metadata != null && metadata.getLastModifiedBy() != null
                ? metadata.getLastModifiedBy() : "unknown";
        String modifiedAt = metadata != null && metadata.getLastModifiedAt() != null
                ? FORMATTER.format(metadata.getLastModifiedAt()) : "recently";

        HBox detailsCard = new HBox(12);
        detailsCard.setAlignment(Pos.CENTER_LEFT);
        detailsCard.setPadding(new Insets(12, 16, 12, 16));
        detailsCard.setStyle("-fx-background-color: #FFF8E1; -fx-background-radius: 8; " +
                "-fx-border-color: #FFE082; -fx-border-radius: 8;");

        FontIcon infoIcon = new FontIcon(FontAwesomeSolid.INFO_CIRCLE);
        infoIcon.setIconSize(16);
        infoIcon.setIconColor(Color.web("#F9A825"));

        VBox detailsText = new VBox(2);
        Label whoLabel = new Label("Modified by: " + modifiedBy);
        whoLabel.setStyle("-fx-font-size: 13px; -fx-font-weight: 600; -fx-text-fill: #5D4037;");
        Label whenLabel = new Label("Last changed: " + modifiedAt);
        whenLabel.setStyle("-fx-font-size: 12px; -fx-text-fill: #795548;");
        detailsText.getChildren().addAll(whoLabel, whenLabel);

        detailsCard.getChildren().addAll(infoIcon, detailsText);

        // ─── Action Options ───
        VBox actionsSection = new VBox(10);

        Label chooseLabel = new Label("Choose how to resolve:");
        chooseLabel.setStyle("-fx-font-size: 13px; -fx-font-weight: 600; -fx-text-fill: " + AppTheme.textPrimary() + ";");

        // Option 1: Pull Remote (Recommended)
        Button pullBtn = new Button("Pull Remote Changes");
        FontIcon pullIcon = new FontIcon(FontAwesomeSolid.CLOUD_DOWNLOAD_ALT);
        pullIcon.setIconSize(16);
        pullIcon.setIconColor(Color.WHITE);
        pullBtn.setGraphic(pullIcon);
        pullBtn.setPrefWidth(420);
        pullBtn.setPrefHeight(44);
        pullBtn.setStyle("-fx-background-color: " + AppTheme.PRIMARY + "; -fx-text-fill: white; " +
                "-fx-font-size: 14px; -fx-font-weight: 600; -fx-background-radius: 8; -fx-cursor: hand;");
        pullBtn.setOnAction(e -> {
            setResult(ConflictAction.PULL_REMOTE);
            close();
        });

        Label pullDesc = new Label("Download the latest remote vault. Your unsaved local changes will be replaced.");
        pullDesc.setWrapText(true);
        pullDesc.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.textTertiary() + "; -fx-padding: 0 0 4 0;");

        // Option 2: Force Push (Admin only, with confirmation)
        VBox forceSection = new VBox(4);
        if (canForcePush) {
            Button forceBtn = new Button("Force Push My Changes");
            FontIcon forceIcon = new FontIcon(FontAwesomeSolid.CLOUD_UPLOAD_ALT);
            forceIcon.setIconSize(16);
            forceIcon.setIconColor(Color.WHITE);
            forceBtn.setGraphic(forceIcon);
            forceBtn.setPrefWidth(420);
            forceBtn.setPrefHeight(44);
            forceBtn.setStyle("-fx-background-color: " + AppTheme.DANGER + "; -fx-text-fill: white; " +
                    "-fx-font-size: 14px; -fx-font-weight: 600; -fx-background-radius: 8; -fx-cursor: hand;");
            forceBtn.setOnAction(e -> {
                // Confirmation step
                Alert confirm = new Alert(Alert.AlertType.WARNING);
                confirm.setTitle("Confirm Force Push");
                confirm.setHeaderText("Overwrite remote vault?");
                confirm.setContentText("This will replace " + modifiedBy + "'s remote changes with your local version.\n\n" +
                        "This action cannot be undone.");
                confirm.getButtonTypes().setAll(
                        new ButtonType("Cancel", ButtonBar.ButtonData.CANCEL_CLOSE),
                        new ButtonType("Force Push", ButtonBar.ButtonData.OK_DONE)
                );
                confirm.showAndWait().ifPresent(bt -> {
                    if (bt.getButtonData() == ButtonBar.ButtonData.OK_DONE) {
                        setResult(ConflictAction.FORCE_PUSH);
                        close();
                    }
                });
            });

            Label forceDesc = new Label("Overwrite the remote vault with your local changes. " + modifiedBy + "'s changes will be lost.");
            forceDesc.setWrapText(true);
            forceDesc.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.textTertiary() + "; -fx-padding: 0 0 0 0;");

            forceSection.getChildren().addAll(forceBtn, forceDesc);
        }

        actionsSection.getChildren().addAll(chooseLabel, pullBtn, pullDesc);
        if (!forceSection.getChildren().isEmpty()) {
            actionsSection.getChildren().add(forceSection);
        }

        // ─── Footer ───
        HBox footer = new HBox(10);
        footer.setAlignment(Pos.CENTER_RIGHT);
        footer.setPadding(new Insets(16, 24, 20, 24));
        footer.setStyle("-fx-border-color: " + AppTheme.border() + "; -fx-border-width: 1 0 0 0;");

        Button offlineBtn = new Button("Work Offline");
        offlineBtn.setStyle("-fx-background-color: transparent; -fx-text-fill: " + AppTheme.textSecondary() +
                "; -fx-font-size: 13px; -fx-cursor: hand; -fx-padding: 8 16;");
        offlineBtn.setOnAction(e -> {
            setResult(null);
            close();
        });

        footer.getChildren().add(offlineBtn);

        // ─── Assemble ───
        VBox body = new VBox(16);
        body.setPadding(new Insets(20, 24, 16, 24));
        body.getChildren().addAll(detailsCard, actionsSection);

        root.getChildren().addAll(header, body, footer);
        return root;
    }
}
