package com.agency.mtacontrol.ui.components.execution;

import com.agency.mtacontrol.service.resilience.ResilientOperationController;
import com.agency.mtacontrol.service.resilience.OperationCheckpoint;
import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.animation.FadeTransition;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.util.Duration;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

/**
 * Status banner displayed above the execution console during operations.
 * Shows network status, pause/stop states, and checkpoint information.
 *
 * States:
 * - HIDDEN: No banner shown (default)
 * - CONNECTED: Green dot, "Connected" (shown during execution)
 * - NETWORK_DOWN: Yellow banner, "Network lost — paused. Waiting for recovery..."
 * - NETWORK_RESTORED: Green banner, "Network restored — resuming..." (auto-fades)
 * - STOPPED: Blue banner, "Stopped — X/Y complete, Z pending. [Resume]"
 * - PAUSED: Orange banner, "Paused by user"
 */
public class NetworkStatusBanner extends HBox {

    private final Circle statusDot;
    private final FontIcon statusIcon;
    private final Label statusLabel;
    private final Label detailLabel;
    private final Button actionButton;

    public NetworkStatusBanner() {
        super(8);
        setAlignment(Pos.CENTER_LEFT);
        setPadding(new Insets(8, 12, 8, 12));
        setVisible(false);
        setManaged(false);

        statusDot = new Circle(5);
        statusDot.setFill(Color.web(AppTheme.SUCCESS));

        statusIcon = new FontIcon(FontAwesomeSolid.WIFI);
        statusIcon.setIconSize(14);
        statusIcon.setIconColor(Color.web(AppTheme.SUCCESS));

        statusLabel = new Label("Connected");
        statusLabel.setStyle("-fx-font-size: 12px; -fx-font-weight: 600;");

        detailLabel = new Label();
        detailLabel.setStyle("-fx-font-size: 11px;");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        actionButton = new Button();
        actionButton.setVisible(false);
        actionButton.setManaged(false);
        actionButton.setStyle("-fx-font-size: 11px; -fx-padding: 4 12; -fx-background-radius: 4; -fx-cursor: hand;");

        getChildren().addAll(statusIcon, statusDot, statusLabel, detailLabel, spacer, actionButton);
    }

    /**
     * Bind to a ResilientOperationController for automatic updates.
     */
    public <T> void bindToController(ResilientOperationController<T> controller) {
        controller.addEventHandler(event -> Platform.runLater(() -> {
            switch (event) {
                case NETWORK_DOWN -> showNetworkDown();
                case NETWORK_RESTORED -> showNetworkRestored();
                case PAUSED -> showPaused();
                case RESUMED -> showConnected();
                case GRACEFUL_STOP_INITIATED -> {
                    OperationCheckpoint<T> cp = controller.getCheckpoint();
                    showStopped(cp != null ? cp.getSummary() : "Stopping...");
                }
                case GRACEFUL_STOP_COMPLETED -> {
                    OperationCheckpoint<T> cp = controller.getCheckpoint();
                    showStopped(cp != null ? cp.getSummary() : "Stopped");
                }
                default -> {}
            }
        }));
    }

    // ─── State Methods ───

    public void showConnected() {
        setStyle("-fx-background-color: " + AppTheme.bgSecondary() + "; -fx-background-radius: 6;");
        statusIcon.setIconCode(FontAwesomeSolid.WIFI);
        statusIcon.setIconColor(Color.web(AppTheme.SUCCESS));
        statusDot.setFill(Color.web(AppTheme.SUCCESS));
        statusLabel.setText("Connected");
        statusLabel.setStyle("-fx-font-size: 12px; -fx-font-weight: 600; -fx-text-fill: " + AppTheme.SUCCESS + ";");
        detailLabel.setText("");
        actionButton.setVisible(false);
        actionButton.setManaged(false);
        show();
    }

    public void showNetworkDown() {
        setStyle("-fx-background-color: #FFF3E0; -fx-background-radius: 6; -fx-border-color: #FFE0B2; -fx-border-radius: 6;");
        statusIcon.setIconCode(FontAwesomeSolid.EXCLAMATION_TRIANGLE);
        statusIcon.setIconColor(Color.web("#E65100"));
        statusDot.setFill(Color.web(AppTheme.DANGER));
        statusLabel.setText("Network Down");
        statusLabel.setStyle("-fx-font-size: 12px; -fx-font-weight: 600; -fx-text-fill: #E65100;");
        detailLabel.setText("Operation paused — waiting for network recovery...");
        detailLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: #BF360C;");
        actionButton.setVisible(false);
        actionButton.setManaged(false);
        show();
    }

    public void showNetworkRestored() {
        setStyle("-fx-background-color: #E8F5E9; -fx-background-radius: 6; -fx-border-color: #C8E6C9; -fx-border-radius: 6;");
        statusIcon.setIconCode(FontAwesomeSolid.CHECK_CIRCLE);
        statusIcon.setIconColor(Color.web(AppTheme.SUCCESS));
        statusDot.setFill(Color.web(AppTheme.SUCCESS));
        statusLabel.setText("Network Restored");
        statusLabel.setStyle("-fx-font-size: 12px; -fx-font-weight: 600; -fx-text-fill: " + AppTheme.SUCCESS_DARK + ";");
        detailLabel.setText("Resuming operation...");
        detailLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: #2E7D32;");
        actionButton.setVisible(false);
        actionButton.setManaged(false);
        show();

        // Auto-fade to connected state after 5 seconds
        FadeTransition fade = new FadeTransition(Duration.seconds(5), this);
        fade.setOnFinished(e -> showConnected());
        fade.play();
    }

    public void showPaused() {
        setStyle("-fx-background-color: #FFF8E1; -fx-background-radius: 6; -fx-border-color: #FFE082; -fx-border-radius: 6;");
        statusIcon.setIconCode(FontAwesomeSolid.PAUSE_CIRCLE);
        statusIcon.setIconColor(Color.web(AppTheme.WARNING));
        statusDot.setFill(Color.web(AppTheme.WARNING));
        statusLabel.setText("Paused");
        statusLabel.setStyle("-fx-font-size: 12px; -fx-font-weight: 600; -fx-text-fill: #F57F17;");
        detailLabel.setText("Operation paused by user");
        detailLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: #F9A825;");
        actionButton.setVisible(false);
        actionButton.setManaged(false);
        show();
    }

    public void showStopped(String summary) {
        setStyle("-fx-background-color: #E3F2FD; -fx-background-radius: 6; -fx-border-color: #BBDEFB; -fx-border-radius: 6;");
        statusIcon.setIconCode(FontAwesomeSolid.STOP_CIRCLE);
        statusIcon.setIconColor(Color.web(AppTheme.INFO));
        statusDot.setFill(Color.web(AppTheme.INFO));
        statusLabel.setText("Stopped");
        statusLabel.setStyle("-fx-font-size: 12px; -fx-font-weight: 600; -fx-text-fill: #1565C0;");
        detailLabel.setText(summary);
        detailLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: #1976D2;");
        actionButton.setVisible(false);
        actionButton.setManaged(false);
        show();
    }

    public void hide() {
        setVisible(false);
        setManaged(false);
    }

    private void show() {
        setVisible(true);
        setManaged(true);
    }

    /**
     * Set an action button (e.g., "Resume" on stopped state).
     */
    public void setActionButton(String text, String style, Runnable action) {
        actionButton.setText(text);
        actionButton.setStyle(style);
        actionButton.setOnAction(e -> action.run());
        actionButton.setVisible(true);
        actionButton.setManaged(true);
    }
}
