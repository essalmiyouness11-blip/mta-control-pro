package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.animation.*;
import javafx.application.Platform;
import javafx.beans.property.*;
import javafx.geometry.Pos;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;
import javafx.util.Duration;

/**
 * Global progress bar component for showing application-wide loading state.
 * Displays at the top of the window with indeterminate or determinate progress.
 */
public class GlobalProgressBar extends StackPane {

    private static GlobalProgressBar instance;

    private final Rectangle progressBar;
    private final Rectangle track;
    private final Timeline indeterminateAnimation;
    private final IntegerProperty activeOperations = new SimpleIntegerProperty(0);
    private final DoubleProperty progress = new SimpleDoubleProperty(-1);
    private final StringProperty statusText = new SimpleStringProperty("");

    private boolean isAnimating = false;
    private double containerWidth = 800;

    private GlobalProgressBar() {
        setMaxHeight(3);
        setMinHeight(3);
        setPrefHeight(3);
        setAlignment(Pos.TOP_LEFT);
        setStyle("-fx-background-color: transparent;");

        // Track (background)
        track = new Rectangle(0, 3);
        track.setFill(Color.web(AppTheme.BORDER_LIGHT));
        track.widthProperty().bind(widthProperty());

        // Progress bar
        progressBar = new Rectangle(0, 3);
        progressBar.setFill(Color.web(AppTheme.PRIMARY));
        progressBar.setArcWidth(2);
        progressBar.setArcHeight(2);

        getChildren().addAll(track, progressBar);
        setVisible(false);

        // Indeterminate animation
        indeterminateAnimation = createIndeterminateAnimation();

        // Listen for width changes
        widthProperty().addListener((obs, oldVal, newVal) -> {
            containerWidth = newVal.doubleValue();
            if (isAnimating && progress.get() < 0) {
                // Restart animation with new width
                indeterminateAnimation.stop();
                updateIndeterminateAnimation();
                indeterminateAnimation.play();
            }
        });

        // Listen for progress changes
        progress.addListener((obs, oldVal, newVal) -> {
            if (newVal.doubleValue() >= 0) {
                // Determinate progress
                indeterminateAnimation.stop();
                progressBar.setTranslateX(0);
                progressBar.setWidth(containerWidth * Math.min(1.0, newVal.doubleValue()));
            } else if (isAnimating) {
                // Switch to indeterminate
                indeterminateAnimation.play();
            }
        });

        // Stop animation when removed from scene to prevent leaks
        sceneProperty().addListener((obs, oldScene, newScene) -> {
            if (newScene == null && indeterminateAnimation != null) {
                indeterminateAnimation.stop();
            }
        });
    }

    /**
     * Get the singleton instance.
     */
    public static GlobalProgressBar getInstance() {
        if (instance == null) {
            instance = new GlobalProgressBar();
        }
        return instance;
    }

    // ==================== Animation ====================

    private Timeline createIndeterminateAnimation() {
        Timeline timeline = new Timeline();
        timeline.setCycleCount(Animation.INDEFINITE);

        // Initialize keyframes directly (not via updateIndeterminateAnimation which requires the field to be assigned)
        double barWidth = Math.max(100, containerWidth * 0.3);
        progressBar.setWidth(barWidth);
        timeline.getKeyFrames().addAll(
            new KeyFrame(Duration.ZERO,
                new KeyValue(progressBar.translateXProperty(), -barWidth, Interpolator.EASE_BOTH)),
            new KeyFrame(Duration.millis(1200),
                new KeyValue(progressBar.translateXProperty(), containerWidth, Interpolator.EASE_BOTH))
        );

        return timeline;
    }

    private void updateIndeterminateAnimation() {
        if (indeterminateAnimation == null) {
            return; // Safety check
        }

        double barWidth = Math.max(100, containerWidth * 0.3);
        progressBar.setWidth(barWidth);

        indeterminateAnimation.getKeyFrames().clear();
        indeterminateAnimation.getKeyFrames().addAll(
            new KeyFrame(Duration.ZERO,
                new KeyValue(progressBar.translateXProperty(), -barWidth, Interpolator.EASE_BOTH)),
            new KeyFrame(Duration.millis(1200),
                new KeyValue(progressBar.translateXProperty(), containerWidth, Interpolator.EASE_BOTH))
        );
    }

    // ==================== Operation Management ====================

    /**
     * Start tracking an operation.
     * Shows the progress bar if hidden.
     */
    public void startOperation() {
        startOperation(null);
    }

    /**
     * Start tracking an operation with status text.
     */
    public void startOperation(String status) {
        Platform.runLater(() -> {
            activeOperations.set(activeOperations.get() + 1);
            if (status != null) {
                statusText.set(status);
            }

            if (activeOperations.get() == 1) {
                show();
            }
        });
    }

    /**
     * End tracking an operation.
     * Hides the progress bar if no more operations.
     */
    public void endOperation() {
        endOperation(false);
    }

    /**
     * End tracking an operation with success animation.
     */
    public void endOperation(boolean showSuccess) {
        Platform.runLater(() -> {
            int remaining = Math.max(0, activeOperations.get() - 1);
            activeOperations.set(remaining);

            if (remaining == 0) {
                if (showSuccess) {
                    showSuccess();
                } else {
                    hide();
                }
            }
        });
    }

    /**
     * End all operations immediately.
     */
    public void endAllOperations() {
        Platform.runLater(() -> {
            activeOperations.set(0);
            hide();
        });
    }

    // ==================== Progress Control ====================

    /**
     * Set determinate progress (0.0 to 1.0).
     * Set to -1 for indeterminate mode.
     */
    public void setProgress(double value) {
        Platform.runLater(() -> progress.set(value));
    }

    /**
     * Switch to indeterminate mode.
     */
    public void setIndeterminate() {
        setProgress(-1);
    }

    /**
     * Get the current progress value.
     */
    public double getProgress() {
        return progress.get();
    }

    /**
     * Get the progress property for binding.
     */
    public DoubleProperty progressProperty() {
        return progress;
    }

    /**
     * Set the status text.
     */
    public void setStatus(String status) {
        Platform.runLater(() -> statusText.set(status != null ? status : ""));
    }

    /**
     * Get the status text property for binding.
     */
    public StringProperty statusTextProperty() {
        return statusText;
    }

    // ==================== Visibility ====================

    /**
     * Show the progress bar with animation.
     */
    public void show() {
        if (isVisible() && isAnimating) return;

        setVisible(true);
        isAnimating = true;
        progress.set(-1);

        // Fade in
        FadeTransition fadeIn = new FadeTransition(Duration.millis(AppTheme.ANIM_FAST), this);
        fadeIn.setFromValue(0);
        fadeIn.setToValue(1);
        fadeIn.play();

        // Start indeterminate animation
        updateIndeterminateAnimation();
        indeterminateAnimation.play();
    }

    /**
     * Hide the progress bar with animation.
     */
    public void hide() {
        if (!isVisible()) return;

        isAnimating = false;
        indeterminateAnimation.stop();

        // Fade out
        FadeTransition fadeOut = new FadeTransition(Duration.millis(AppTheme.ANIM_FAST), this);
        fadeOut.setFromValue(1);
        fadeOut.setToValue(0);
        fadeOut.setOnFinished(e -> {
            setVisible(false);
            progress.set(-1);
            statusText.set("");
        });
        fadeOut.play();
    }

    /**
     * Show success animation then hide.
     */
    public void showSuccess() {
        indeterminateAnimation.stop();
        progressBar.setFill(Color.web(AppTheme.SUCCESS));
        progressBar.setTranslateX(0);

        // Animate to full width
        Timeline complete = new Timeline(
            new KeyFrame(Duration.ZERO,
                new KeyValue(progressBar.widthProperty(), progressBar.getWidth())),
            new KeyFrame(Duration.millis(300),
                new KeyValue(progressBar.widthProperty(), containerWidth))
        );

        complete.setOnFinished(e -> {
            // Pause then hide
            PauseTransition pause = new PauseTransition(Duration.millis(500));
            pause.setOnFinished(ev -> {
                hide();
                progressBar.setFill(Color.web(AppTheme.PRIMARY));
            });
            pause.play();
        });

        complete.play();
    }

    /**
     * Show error state then hide.
     */
    public void showError() {
        indeterminateAnimation.stop();
        progressBar.setFill(Color.web(AppTheme.DANGER));
        progressBar.setTranslateX(0);
        progressBar.setWidth(containerWidth);

        // Flash animation
        Timeline flash = new Timeline(
            new KeyFrame(Duration.ZERO,
                new KeyValue(progressBar.opacityProperty(), 1)),
            new KeyFrame(Duration.millis(100),
                new KeyValue(progressBar.opacityProperty(), 0.5)),
            new KeyFrame(Duration.millis(200),
                new KeyValue(progressBar.opacityProperty(), 1)),
            new KeyFrame(Duration.millis(300),
                new KeyValue(progressBar.opacityProperty(), 0.5)),
            new KeyFrame(Duration.millis(400),
                new KeyValue(progressBar.opacityProperty(), 1))
        );

        flash.setOnFinished(e -> {
            PauseTransition pause = new PauseTransition(Duration.millis(500));
            pause.setOnFinished(ev -> {
                hide();
                progressBar.setFill(Color.web(AppTheme.PRIMARY));
                progressBar.setOpacity(1);
            });
            pause.play();
        });

        flash.play();
    }

    // ==================== Properties ====================

    /**
     * Get the number of active operations.
     */
    public int getActiveOperations() {
        return activeOperations.get();
    }

    /**
     * Get the active operations property for binding.
     */
    public IntegerProperty activeOperationsProperty() {
        return activeOperations;
    }

    /**
     * Check if any operations are active.
     */
    public boolean isLoading() {
        return activeOperations.get() > 0;
    }

    // ==================== Color Customization ====================

    /**
     * Set the progress bar color.
     */
    public void setColor(String hexColor) {
        progressBar.setFill(Color.web(hexColor));
    }

    /**
     * Set the track (background) color.
     */
    public void setTrackColor(String hexColor) {
        track.setFill(Color.web(hexColor));
    }

    /**
     * Reset to default colors.
     */
    public void resetColors() {
        progressBar.setFill(Color.web(AppTheme.PRIMARY));
        track.setFill(Color.web(AppTheme.BORDER_LIGHT));
    }
}
