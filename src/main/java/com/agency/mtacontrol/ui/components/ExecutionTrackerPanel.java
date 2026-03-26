package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.service.OperationManager;
import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.animation.*;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.util.Duration;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

/**
 * Provides a compact toolbar indicator for the Operation Center.
 * Shows running operation count and expands the docked panel on click.
 */
public class ExecutionTrackerPanel {

    private static final String COLOR_PRIMARY = AppTheme.PRIMARY;
    private static final String COLOR_SUCCESS = AppTheme.SUCCESS;
    private static final String COLOR_TEXT_SUBTLE = AppTheme.NEUTRAL;

    /**
     * Create a compact toolbar indicator that shows running operation count.
     * Uses OperationManager for tracking. Clicking expands the docked Operation Center panel.
     */
    public static HBox createCompactIndicator() {
        OperationManager opManager = OperationManager.getInstance();

        HBox indicator = new HBox(6);
        indicator.setAlignment(Pos.CENTER_LEFT);
        indicator.setPadding(new Insets(6, 12, 6, 12));
        indicator.setStyle("-fx-background-color: transparent; -fx-cursor: hand; -fx-background-radius: 6;");

        FontIcon icon = new FontIcon(FontAwesomeSolid.TASKS);
        icon.setIconSize(14);
        icon.setIconColor(Color.web(COLOR_TEXT_SUBTLE));

        Label countLabel = new Label("");
        countLabel.setStyle("-fx-font-size: 12px; -fx-text-fill: " + COLOR_TEXT_SUBTLE + ";");

        // Pulse animation for active operations
        FadeTransition pulse = new FadeTransition(Duration.millis(800), indicator);
        pulse.setFromValue(1.0);
        pulse.setToValue(0.5);
        pulse.setCycleCount(FadeTransition.INDEFINITE);
        pulse.setAutoReverse(true);

        indicator.getChildren().addAll(icon, countLabel);

        // Timeline runs on FX thread — no Platform.runLater needed
        Runnable updateIndicator = () -> {
            long running = opManager.getRunningCount();
            long total = opManager.getOperations().size();

            if (running > 0) {
                countLabel.setText(running + " running");
                icon.setIconCode(FontAwesomeSolid.SPINNER);
                icon.setIconColor(Color.web(AppTheme.TEXT_INVERSE));
                countLabel.setStyle("-fx-font-size: 12px; -fx-font-weight: bold; -fx-text-fill: " + AppTheme.TEXT_INVERSE + ";");
                indicator.setStyle("-fx-background-color: " + COLOR_PRIMARY + "; -fx-cursor: hand; " +
                        "-fx-background-radius: 6; -fx-effect: dropshadow(gaussian, rgba(0,82,204,0.4), 6, 0, 0, 2);");
                if (pulse.getStatus() != Animation.Status.RUNNING) {
                    pulse.play();
                }
            } else if (total > 0) {
                countLabel.setText(total + " done");
                icon.setIconCode(FontAwesomeSolid.TASKS);
                icon.setIconColor(Color.web(COLOR_SUCCESS));
                countLabel.setStyle("-fx-font-size: 12px; -fx-font-weight: 600; -fx-text-fill: " + COLOR_SUCCESS + ";");
                indicator.setStyle("-fx-background-color: " + AppTheme.SUCCESS_BG + "; -fx-cursor: hand; " +
                        "-fx-background-radius: 6; -fx-border-color: " + COLOR_SUCCESS + "; -fx-border-radius: 6; -fx-border-width: 1;");
                pulse.stop();
                indicator.setOpacity(1.0);
            } else {
                countLabel.setText("Operations");
                icon.setIconCode(FontAwesomeSolid.TASKS);
                icon.setIconColor(Color.web(COLOR_TEXT_SUBTLE));
                countLabel.setStyle("-fx-font-size: 12px; -fx-text-fill: " + COLOR_TEXT_SUBTLE + ";");
                indicator.setStyle("-fx-background-color: transparent; -fx-cursor: hand; -fx-background-radius: 6;");
                pulse.stop();
                indicator.setOpacity(1.0);
            }
        };

        // Poll every 2 seconds (sufficient for toolbar badge updates)
        Timeline timeline = new Timeline(new KeyFrame(Duration.seconds(2), e -> updateIndicator.run()));
        timeline.setCycleCount(Animation.INDEFINITE);
        timeline.play();
        updateIndicator.run();

        // Hover effect
        indicator.setOnMouseEntered(e -> indicator.setOpacity(0.85));
        indicator.setOnMouseExited(e -> {
            if (pulse.getStatus() != Animation.Status.RUNNING) {
                indicator.setOpacity(1.0);
            }
        });

        // Click to expand the docked Operation Center panel
        indicator.setOnMouseClicked(e -> OperationCenterPanel.expandPanel());

        return indicator;
    }
}
