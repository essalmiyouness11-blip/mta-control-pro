package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.service.OperationManager;
import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.Separator;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import com.agency.mtacontrol.service.cloud.AWSSessionManager;
import com.agency.mtacontrol.service.cloud.CloudAccountRegistry;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * Global status bar displayed at the bottom of the main window.
 * Shows: active operations count, last completed operation, connection status, current time.
 */
public class GlobalStatusBar extends HBox {

    private static GlobalStatusBar instance;

    // Status sections
    private final Label operationsLabel;
    private final FontIcon operationsIcon;
    private final Label lastActionLabel;
    private final Label connectionLabel;
    private final FontIcon connectionIcon;
    private final Label sessionLabel;
    private final FontIcon sessionIcon;
    private final Label timeLabel;
    private final Label memoryLabel;
    private final ProgressBar memBar;
    private final Circle connectionDot;
    private final Circle sessionDot;

    // Update timeline
    private final Timeline updateTimeline;

    // Last completed operation tracking
    private String lastCompletedOperation = "";
    private LocalDateTime lastCompletedTime;

    // Colors (from centralized AppTheme)
    private static final String COLOR_SUCCESS = AppTheme.SUCCESS;
    private static final String COLOR_WARNING = AppTheme.WARNING;
    private static final String COLOR_ERROR = AppTheme.DANGER;
    private static final String COLOR_INFO = AppTheme.INFO;
    private static final String COLOR_MUTED = AppTheme.textTertiary();

    public GlobalStatusBar() {
        super(12);
        instance = this;

        setAlignment(Pos.CENTER_LEFT);
        setPadding(new Insets(6, 12, 6, 12));
        getStyleClass().add("global-status-bar");
        setMinHeight(28);
        setMaxHeight(28);
        setStyle("-fx-background-color: " + AppTheme.bgSecondary() + "; -fx-border-color: " + AppTheme.border() + "; -fx-border-width: 1 0 0 0;");

        // Operations indicator
        operationsIcon = new FontIcon(FontAwesomeSolid.TASKS);
        operationsIcon.setIconSize(12);
        operationsIcon.setIconColor(Color.web(COLOR_MUTED));

        operationsLabel = new Label("No operations");
        operationsLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: " + COLOR_MUTED + ";");
        operationsLabel.setTooltip(new Tooltip("Click to open Operations Center"));
        operationsLabel.setOnMouseClicked(e -> OperationCenterPanel.expandPanel());
        operationsLabel.setCursor(javafx.scene.Cursor.HAND);

        HBox operationsBox = new HBox(4, operationsIcon, operationsLabel);
        operationsBox.setAlignment(Pos.CENTER_LEFT);
        operationsBox.setOnMouseClicked(e -> OperationCenterPanel.expandPanel());
        operationsBox.setCursor(javafx.scene.Cursor.HAND);

        // Separator
        Separator sep1 = createSeparator();

        // Last action
        FontIcon lastActionIcon = new FontIcon(FontAwesomeSolid.HISTORY);
        lastActionIcon.setIconSize(12);
        lastActionIcon.setIconColor(Color.web(COLOR_MUTED));

        lastActionLabel = new Label("Ready");
        lastActionLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: " + COLOR_MUTED + ";");

        HBox lastActionBox = new HBox(4, lastActionIcon, lastActionLabel);
        lastActionBox.setAlignment(Pos.CENTER_LEFT);

        // Spacer
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        // Memory usage
        FontIcon memoryIcon = new FontIcon(FontAwesomeSolid.MEMORY);
        memoryIcon.setIconSize(12);
        memoryIcon.setIconColor(Color.web(COLOR_MUTED));

        memoryLabel = new Label("0 MB");
        memoryLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.textSecondary() + ";");
        memoryLabel.setTooltip(new Tooltip("Memory usage"));

        memBar = new ProgressBar(0);
        memBar.setPrefWidth(50);
        memBar.setPrefHeight(3);
        memBar.setMaxHeight(3);

        HBox memoryBox = new HBox(4, memoryIcon, memoryLabel, memBar);
        memoryBox.setAlignment(Pos.CENTER_LEFT);

        // Separator
        Separator sep2 = createSeparator();

        // Connection status
        connectionIcon = new FontIcon(FontAwesomeSolid.CLOUD);
        connectionIcon.setIconSize(12);
        connectionIcon.setIconColor(Color.web(COLOR_SUCCESS));

        connectionDot = new Circle(4);
        connectionDot.setFill(Color.web(AppTheme.SUCCESS));

        connectionLabel = new Label("Connected");
        connectionLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: " + COLOR_SUCCESS + ";");

        HBox connectionBox = new HBox(4, connectionIcon, connectionDot, connectionLabel);
        connectionBox.setAlignment(Pos.CENTER_LEFT);

        // Separator
        Separator sep3a = createSeparator();

        // AWS session status
        sessionIcon = new FontIcon(FontAwesomeSolid.KEY);
        sessionIcon.setIconSize(12);
        sessionIcon.setIconColor(Color.web(COLOR_MUTED));

        sessionDot = new Circle(4);
        sessionDot.setFill(Color.web(COLOR_MUTED));

        sessionLabel = new Label("");
        sessionLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: " + COLOR_MUTED + ";");
        sessionLabel.setTooltip(new Tooltip("AWS session status"));

        HBox sessionBox = new HBox(4, sessionIcon, sessionDot, sessionLabel);
        sessionBox.setAlignment(Pos.CENTER_LEFT);

        // Separator
        Separator sep3 = createSeparator();

        // Time
        FontIcon timeIcon = new FontIcon(FontAwesomeSolid.CLOCK);
        timeIcon.setIconSize(12);
        timeIcon.setIconColor(Color.web(COLOR_MUTED));

        timeLabel = new Label("00:00:00");
        timeLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: " + COLOR_MUTED + ";");

        HBox timeBox = new HBox(4, timeIcon, timeLabel);
        timeBox.setAlignment(Pos.CENTER_LEFT);

        getChildren().addAll(
                operationsBox, sep1, lastActionBox, spacer,
                memoryBox, sep2, connectionBox, sep3a, sessionBox, sep3, timeBox
        );

        // Setup update timeline
        updateTimeline = new Timeline(new KeyFrame(javafx.util.Duration.seconds(1), e -> updateStatus()));
        updateTimeline.setCycleCount(Animation.INDEFINITE);
        updateTimeline.play();

        sceneProperty().addListener((obs, oldScene, newScene) -> {
            if (newScene == null && updateTimeline != null) {
                updateTimeline.stop();
            }
        });

        // Listen to operation events
        setupOperationListeners();

        // Initialize values immediately (avoid showing "0 MB" and "00:00:00")
        updateStatus();
    }

    private Separator createSeparator() {
        Separator sep = new Separator();
        sep.setOrientation(javafx.geometry.Orientation.VERTICAL);
        return sep;
    }

    private void setupOperationListeners() {
        OperationManager manager = OperationManager.getInstance();

        manager.setOnOperationComplete(op -> {
            lastCompletedOperation = op.getName();
            lastCompletedTime = LocalDateTime.now();
            Platform.runLater(this::updateStatus);
        });

        manager.setOnOperationFailed(op -> {
            lastCompletedOperation = op.getName() + " (failed)";
            lastCompletedTime = LocalDateTime.now();
            Platform.runLater(this::updateStatus);
        });

        manager.setOnOperationCancelled(op -> {
            lastCompletedOperation = op.getName() + " (cancelled)";
            lastCompletedTime = LocalDateTime.now();
            Platform.runLater(this::updateStatus);
        });
    }

    private void updateStatus() {
        // Update time
        timeLabel.setText(LocalDateTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss")));

        // Update memory
        Runtime runtime = Runtime.getRuntime();
        double used = (runtime.totalMemory() - runtime.freeMemory()) / (1024.0 * 1024.0);
        double total = runtime.maxMemory() / (1024.0 * 1024.0);
        memoryLabel.setText((int) used + " MB");
        memBar.setProgress(used / total);

        // Update operations count
        OperationManager manager = OperationManager.getInstance();
        long running = manager.getRunningCount();
        long paused = manager.getPausedCount();
        long failed = manager.getFailedCount();

        if (running > 0) {
            operationsIcon.setIconCode(FontAwesomeSolid.SPINNER);
            operationsIcon.setIconColor(Color.web(COLOR_INFO));
            String text = running + " running";
            if (paused > 0) text += ", " + paused + " paused";
            operationsLabel.setText(text);
            operationsLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: " + COLOR_INFO + ";");
        } else if (paused > 0) {
            operationsIcon.setIconCode(FontAwesomeSolid.PAUSE_CIRCLE);
            operationsIcon.setIconColor(Color.web(COLOR_WARNING));
            operationsLabel.setText(paused + " paused");
            operationsLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: " + COLOR_WARNING + ";");
        } else if (failed > 0) {
            operationsIcon.setIconCode(FontAwesomeSolid.EXCLAMATION_CIRCLE);
            operationsIcon.setIconColor(Color.web(COLOR_ERROR));
            operationsLabel.setText(failed + " failed");
            operationsLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: " + COLOR_ERROR + ";");
        } else {
            operationsIcon.setIconCode(FontAwesomeSolid.CHECK_CIRCLE);
            operationsIcon.setIconColor(Color.web(COLOR_SUCCESS));
            operationsLabel.setText("All complete");
            operationsLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: " + COLOR_SUCCESS + ";");
        }

        // Update AWS session status
        updateSessionStatus();

        // Update last action
        if (lastCompletedOperation != null && !lastCompletedOperation.isEmpty()) {
            String timeAgo = getTimeAgo(lastCompletedTime);
            lastActionLabel.setText(truncate(lastCompletedOperation, 40) + " (" + timeAgo + ")");

            if (lastCompletedOperation.contains("failed")) {
                lastActionLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: " + COLOR_ERROR + ";");
            } else if (lastCompletedOperation.contains("cancelled")) {
                lastActionLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: " + COLOR_WARNING + ";");
            } else {
                lastActionLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: " + COLOR_SUCCESS + ";");
            }
        }
    }

    private void updateSessionStatus() {
        CloudAccountRegistry registry = CloudAccountRegistry.getInstance();
        AWSSessionManager sessionManager = registry != null ? registry.getActiveSessionManager() : null;

        if (sessionManager == null || !sessionManager.isConfigured()) {
            sessionLabel.setText("");
            sessionIcon.setVisible(false);
            sessionDot.setVisible(false);
            return;
        }

        sessionIcon.setVisible(true);
        sessionDot.setVisible(true);

        if (!sessionManager.hasActiveSession()) {
            // No session ever started — show neutral status, not "Expired"
            sessionIcon.setIconColor(Color.web(COLOR_MUTED));
            sessionDot.setFill(Color.web(COLOR_MUTED));
            sessionLabel.setText("No session");
            sessionLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: " + COLOR_MUTED + ";");
            return;
        }

        if (!sessionManager.isSessionValid()) {
            sessionIcon.setIconColor(Color.web(COLOR_ERROR));
            sessionDot.setFill(Color.web(COLOR_ERROR));
            sessionLabel.setText("Session: Expired");
            sessionLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: " + COLOR_ERROR + ";");
            return;
        }

        Duration remaining = sessionManager.getRemainingSessionTime();
        long totalMinutes = remaining.toMinutes();

        if (totalMinutes > 10) {
            sessionIcon.setIconColor(Color.web(COLOR_SUCCESS));
            sessionDot.setFill(Color.web(COLOR_SUCCESS));
            sessionLabel.setText("Session: OK");
            sessionLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: " + COLOR_SUCCESS + ";");
        } else if (totalMinutes >= 5) {
            sessionIcon.setIconColor(Color.web(COLOR_WARNING));
            sessionDot.setFill(Color.web(COLOR_WARNING));
            sessionLabel.setText("Session: " + totalMinutes + "m remaining");
            sessionLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: " + COLOR_WARNING + ";");
        } else {
            sessionIcon.setIconColor(Color.web(COLOR_ERROR));
            sessionDot.setFill(Color.web(COLOR_ERROR));
            sessionLabel.setText("Session: " + totalMinutes + "m remaining - Refresh!");
            sessionLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: " + COLOR_ERROR + ";");
        }
    }

    private String getTimeAgo(LocalDateTime time) {
        if (time == null) return "";
        long seconds = java.time.Duration.between(time, LocalDateTime.now()).getSeconds();
        if (seconds < 60) return seconds + "s ago";
        if (seconds < 3600) return (seconds / 60) + "m ago";
        return (seconds / 3600) + "h ago";
    }

    private String truncate(String text, int maxLength) {
        if (text == null) return "";
        if (text.length() <= maxLength) return text;
        return text.substring(0, maxLength - 3) + "...";
    }

    /**
     * Set connection status.
     */
    public void setConnectionStatus(boolean connected, String label) {
        Platform.runLater(() -> {
            if (connected) {
                connectionIcon.setIconColor(Color.web(COLOR_SUCCESS));
                connectionDot.setFill(Color.web(COLOR_SUCCESS));
                connectionLabel.setText(label != null ? label : "Connected");
                connectionLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: " + COLOR_SUCCESS + ";");
            } else {
                connectionIcon.setIconColor(Color.web(COLOR_ERROR));
                connectionDot.setFill(Color.web(COLOR_ERROR));
                connectionLabel.setText(label != null ? label : "Disconnected");
                connectionLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: " + COLOR_ERROR + ";");
            }
        });
    }

    /**
     * Show a temporary message in the status bar.
     */
    public void showMessage(String message) {
        Platform.runLater(() -> {
            lastActionLabel.setText(message);
            lastActionLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.textSecondary() + ";");
        });
    }

    /**
     * Get the singleton instance.
     */
    public static GlobalStatusBar getInstance() {
        return instance;
    }

    /**
     * Stop the update timeline when the component is destroyed.
     */
    public void dispose() {
        if (updateTimeline != null) {
            updateTimeline.stop();
        }
    }
}
