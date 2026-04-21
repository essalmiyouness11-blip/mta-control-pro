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

    /** Callback invoked when the user clicks the activity chip. Gets the
     *  clicked node so the popover can anchor to it. */
    private java.util.function.Consumer<javafx.scene.Node> onActivityChipClicked;

    // Status sections
    private final Label operationsLabel;
    private final FontIcon operationsIcon;
    private final Circle operationsDot;
    private final HBox operationsBox;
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
        getStyleClass().add("dialog-footer");

        // Activity chip: status dot + icon + label. Click opens the
        // ActivityPopover (a lightweight glance-and-go panel). The dot gives
        // an at-a-glance color (green/blue/amber/red) without reading text.
        operationsDot = new Circle(4);
        operationsDot.setFill(Color.web(COLOR_SUCCESS));

        operationsIcon = new FontIcon(FontAwesomeSolid.TASKS);
        operationsIcon.setIconSize(12);
        operationsIcon.setIconColor(Color.web(COLOR_MUTED));

        operationsLabel = new Label("No operations");
        operationsLabel.getStyleClass().add("label-helper");

        operationsBox = new HBox(6, operationsDot, operationsIcon, operationsLabel);
        operationsBox.setAlignment(Pos.CENTER_LEFT);
        operationsBox.setPadding(new Insets(2, 8, 2, 8));
        operationsBox.setCursor(javafx.scene.Cursor.HAND);
        operationsBox.setStyle("-fx-background-radius: 4;");
        operationsBox.setOnMouseEntered(e -> operationsBox.setStyle(
                "-fx-background-radius: 4; -fx-background-color: " + AppTheme.bgSecondary() + ";"));
        operationsBox.setOnMouseExited(e -> operationsBox.setStyle("-fx-background-radius: 4;"));
        Tooltip.install(operationsBox, new Tooltip("Click to see running + recent activity"));
        operationsBox.setOnMouseClicked(e -> {
            if (onActivityChipClicked != null) onActivityChipClicked.accept(operationsBox);
            else OperationCenterPanel.expandPanel();
        });

        // Separator
        Separator sep1 = createSeparator();

        // Last action
        FontIcon lastActionIcon = new FontIcon(FontAwesomeSolid.HISTORY);
        lastActionIcon.setIconSize(12);
        lastActionIcon.setIconColor(Color.web(COLOR_MUTED));

        lastActionLabel = new Label("Ready");
        lastActionLabel.getStyleClass().add("label-helper");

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
        memoryLabel.getStyleClass().add("label-helper");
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
        connectionLabel.getStyleClass().add("label-helper");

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
        sessionLabel.getStyleClass().add("label-helper");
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
        timeLabel.getStyleClass().add("label-helper");

        HBox timeBox = new HBox(4, timeIcon, timeLabel);
        timeBox.setAlignment(Pos.CENTER_LEFT);

        getChildren().addAll(
                operationsBox, sep1, lastActionBox, spacer,
                memoryBox, sep2, connectionBox, sep3a, sessionBox, sep3, timeBox
        );

        // Setup update timeline — 5s instead of 1s. The clock label, memory
        // readout and operation counts don't need per-second precision for a
        // status strip; dropping 1s→5s cuts status-bar wake-ups by 80%.
        // Operation counts also come in through setupOperationListeners() so
        // the visible numbers react to events, not just the poll.
        updateTimeline = new Timeline(new KeyFrame(javafx.util.Duration.seconds(5), e -> updateStatus()));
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

    /** Assign the callback fired when the user clicks the activity chip.
     *  The callback receives the chip node itself so it can anchor a popover. */
    public void setOnActivityChipClicked(java.util.function.Consumer<javafx.scene.Node> cb) {
        this.onActivityChipClicked = cb;
    }

    private Separator createSeparator() {
        Separator sep = new Separator();
        sep.setOrientation(javafx.geometry.Orientation.VERTICAL);
        return sep;
    }

    private void setupOperationListeners() {
        OperationManager manager = OperationManager.getInstance();

        manager.setOnOperationComplete(op -> {
            if (!OperationManager.isVisibleToCurrentUser(op)) return;
            lastCompletedOperation = op.getName();
            lastCompletedTime = LocalDateTime.now();
            Platform.runLater(this::updateStatus);
        });

        manager.setOnOperationFailed(op -> {
            if (!OperationManager.isVisibleToCurrentUser(op)) return;
            lastCompletedOperation = op.getName() + " (failed)";
            lastCompletedTime = LocalDateTime.now();
            Platform.runLater(this::updateStatus);
        });

        manager.setOnOperationCancelled(op -> {
            if (!OperationManager.isVisibleToCurrentUser(op)) return;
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

        // Update operations count — scoped to the current user (admin sees team
        // via the popover/Team Activity page toggle, not the status chip).
        // Single pass over the filtered list; avoids 3× stream allocations on
        // the 5s tick, which matters once the list gets large.
        OperationManager manager = OperationManager.getInstance();
        long running = 0, paused = 0, failed = 0;
        for (OperationManager.Operation op : manager.getOperationsForCurrentUser()) {
            switch (op.getStatus()) {
                case RUNNING -> running++;
                case PAUSED -> paused++;
                case FAILED -> failed++;
                default -> {}
            }
        }

        if (running > 0) {
            operationsIcon.setIconCode(FontAwesomeSolid.SPINNER);
            operationsIcon.setIconColor(Color.web(COLOR_INFO));
            operationsDot.setFill(Color.web(COLOR_INFO));
            String text = running + " running";
            if (paused > 0) text += " · " + paused + " paused";
            if (failed > 0) text += " · " + failed + " failed";
            operationsLabel.setText(text);
            operationsLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: " + COLOR_INFO + "; -fx-font-weight: 600;");
        } else if (paused > 0) {
            operationsIcon.setIconCode(FontAwesomeSolid.PAUSE_CIRCLE);
            operationsIcon.setIconColor(Color.web(COLOR_WARNING));
            operationsDot.setFill(Color.web(COLOR_WARNING));
            operationsLabel.setText(paused + " paused");
            operationsLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: " + COLOR_WARNING + "; -fx-font-weight: 600;");
        } else if (failed > 0) {
            operationsIcon.setIconCode(FontAwesomeSolid.EXCLAMATION_CIRCLE);
            operationsIcon.setIconColor(Color.web(COLOR_ERROR));
            operationsDot.setFill(Color.web(COLOR_ERROR));
            operationsLabel.setText(failed + " failed");
            operationsLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: " + COLOR_ERROR + "; -fx-font-weight: 600;");
        } else {
            operationsIcon.setIconCode(FontAwesomeSolid.CHECK_CIRCLE);
            operationsIcon.setIconColor(Color.web(COLOR_SUCCESS));
            operationsDot.setFill(Color.web(COLOR_SUCCESS));
            operationsLabel.setText("Idle");
            operationsLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: " + COLOR_MUTED + ";");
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
            lastActionLabel.getStyleClass().addAll("font-xs","text-neutral-dark");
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
