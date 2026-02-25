package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.service.sync.S3SyncService;
import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/**
 * Small UI component for the main nav bar showing sync status.
 * Displays a colored dot and label indicating the current sync state.
 */
public class SyncStatusIndicator extends HBox {

    private static final DateTimeFormatter FORMATTER =
            DateTimeFormatter.ofPattern("MMM dd HH:mm").withZone(ZoneId.systemDefault());

    private final Circle statusDot;
    private final Label statusLabel;
    private final Tooltip tooltip;
    private final S3SyncService syncService;

    private static final String BG_REST = "rgba(255,255,255,0.06)";
    private static final String BG_HOVER = "rgba(255,255,255,0.12)";
    private static final String TEXT_COLOR = "rgba(255,255,255,0.7)";

    public SyncStatusIndicator(S3SyncService syncService) {
        super(6);
        this.syncService = syncService;
        setAlignment(Pos.CENTER_LEFT);
        setStyle("-fx-padding: 4 12; -fx-background-color: " + BG_REST + "; " +
                "-fx-background-radius: 12; -fx-cursor: hand;");

        statusDot = new Circle(4);
        statusLabel = new Label("Local Only");
        statusLabel.setStyle("-fx-font-size: 11px; -fx-font-weight: 600; -fx-text-fill: " + TEXT_COLOR + ";");

        tooltip = new Tooltip("Click to sync");
        Tooltip.install(this, tooltip);

        getChildren().addAll(statusDot, statusLabel);

        // Bind to sync state
        syncService.syncStateProperty().addListener((obs, oldVal, newVal) -> {
            Platform.runLater(() -> updateStatus(newVal));
        });

        // Initial state
        updateStatus(syncService.getSyncState());

        // Hover effects
        setOnMouseEntered(e -> setStyle("-fx-padding: 4 12; -fx-background-color: " + BG_HOVER + "; " +
                "-fx-background-radius: 12; -fx-cursor: hand;"));
        setOnMouseExited(e -> setStyle("-fx-padding: 4 12; -fx-background-color: " + BG_REST + "; " +
                "-fx-background-radius: 12; -fx-cursor: hand;"));
    }

    private void updateStatus(S3SyncService.SyncState state) {
        switch (state) {
            case SYNCED -> {
                statusDot.setFill(Color.web(AppTheme.DARK_SUCCESS));
                statusLabel.setText("Synced");
                statusLabel.setStyle("-fx-font-size: 11px; -fx-font-weight: 600; -fx-text-fill: " + AppTheme.DARK_SUCCESS + ";");
                updateTooltip();
            }
            case SYNCING -> {
                statusDot.setFill(Color.web(AppTheme.DARK_WARNING));
                statusLabel.setText("Syncing...");
                statusLabel.setStyle("-fx-font-size: 11px; -fx-font-weight: 600; -fx-text-fill: " + AppTheme.DARK_WARNING + ";");
                tooltip.setText("Synchronizing with remote...");
            }
            case CONFLICT -> {
                statusDot.setFill(Color.web(AppTheme.DARK_DANGER));
                statusLabel.setText("Conflict");
                statusLabel.setStyle("-fx-font-size: 11px; -fx-font-weight: 600; -fx-text-fill: " + AppTheme.DARK_DANGER + ";");
                tooltip.setText("Sync conflict detected. Click to resolve.");
            }
            case ERROR -> {
                statusDot.setFill(Color.web(AppTheme.DARK_DANGER));
                statusLabel.setText("Error");
                statusLabel.setStyle("-fx-font-size: 11px; -fx-font-weight: 600; -fx-text-fill: " + AppTheme.DARK_DANGER + ";");
                tooltip.setText("Sync error: " + syncService.lastSyncMessageProperty().get());
            }
            case DISCONNECTED -> {
                statusDot.setFill(Color.web(AppTheme.DARK_TEXT_SECONDARY));
                statusLabel.setText("Local");
                statusLabel.setStyle("-fx-font-size: 11px; -fx-font-weight: 600; -fx-text-fill: " + TEXT_COLOR + ";");
                tooltip.setText("Not connected to remote vault");
            }
        }
    }

    private void updateTooltip() {
        var config = syncService.getConfig();
        if (config != null && config.getLastSyncAt() != null) {
            tooltip.setText("Last synced: " + FORMATTER.format(config.getLastSyncAt()));
        } else {
            tooltip.setText("Synced with remote vault");
        }
    }

    public S3SyncService getSyncService() {
        return syncService;
    }
}
