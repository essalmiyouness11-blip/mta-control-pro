package com.agency.mtacontrol.ui.theme;

import javafx.animation.*;
import javafx.scene.Node;
import javafx.util.Duration;

/**
 * Reusable animation helpers for polished UI interactions.
 */
public final class AnimationUtils {
    private AnimationUtils() {}

    /**
     * Add hover scale effect (e.g., 1.02x on hover).
     */
    public static void addHoverScale(Node node, double scale) {
        ScaleTransition scaleUp = new ScaleTransition(Duration.millis(150), node);
        scaleUp.setToX(scale);
        scaleUp.setToY(scale);

        ScaleTransition scaleDown = new ScaleTransition(Duration.millis(150), node);
        scaleDown.setToX(1.0);
        scaleDown.setToY(1.0);

        node.setOnMouseEntered(e -> { scaleDown.stop(); scaleUp.playFromStart(); });
        node.setOnMouseExited(e -> { scaleUp.stop(); scaleDown.playFromStart(); });
    }

    /**
     * Add press effect (scale down to 0.97 on press, restore on release).
     */
    public static void addPressEffect(Node node) {
        node.setOnMousePressed(e -> {
            ScaleTransition st = new ScaleTransition(Duration.millis(80), node);
            st.setToX(0.97);
            st.setToY(0.97);
            st.play();
        });
        node.setOnMouseReleased(e -> {
            ScaleTransition st = new ScaleTransition(Duration.millis(80), node);
            st.setToX(1.0);
            st.setToY(1.0);
            st.play();
        });
    }

    /**
     * Shake animation for validation errors.
     */
    public static void shake(Node node) {
        TranslateTransition tt = new TranslateTransition(Duration.millis(50), node);
        tt.setFromX(0);
        tt.setByX(4);
        tt.setCycleCount(6);
        tt.setAutoReverse(true);
        tt.setOnFinished(e -> node.setTranslateX(0));
        tt.play();
    }

    /**
     * Fade in a node.
     */
    public static void fadeIn(Node node, double durationMs) {
        node.setOpacity(0);
        FadeTransition ft = new FadeTransition(Duration.millis(durationMs), node);
        ft.setFromValue(0);
        ft.setToValue(1);
        ft.play();
    }

    /**
     * Fade out a node.
     */
    public static FadeTransition fadeOut(Node node, double durationMs) {
        FadeTransition ft = new FadeTransition(Duration.millis(durationMs), node);
        ft.setFromValue(node.getOpacity());
        ft.setToValue(0);
        ft.play();
        return ft;
    }

    /**
     * Pulse animation (scale 1.0 to 1.3 and back, infinite).
     */
    public static ScaleTransition pulse(Node node) {
        ScaleTransition st = new ScaleTransition(Duration.millis(800), node);
        st.setFromX(1.0);
        st.setFromY(1.0);
        st.setToX(1.3);
        st.setToY(1.3);
        st.setCycleCount(Animation.INDEFINITE);
        st.setAutoReverse(true);
        st.play();
        return st;
    }

    /**
     * Slide in from bottom.
     */
    public static void slideInFromBottom(Node node, double distance, double durationMs) {
        node.setTranslateY(distance);
        TranslateTransition tt = new TranslateTransition(Duration.millis(durationMs), node);
        tt.setToY(0);
        tt.setInterpolator(Interpolator.EASE_OUT);
        tt.play();
    }

    /**
     * Animate a property smoothly (e.g., width, height).
     */
    public static Timeline animateProperty(javafx.beans.property.DoubleProperty prop, double target, double durationMs) {
        Timeline timeline = new Timeline(
            new KeyFrame(Duration.millis(durationMs),
                new KeyValue(prop, target, Interpolator.EASE_BOTH))
        );
        timeline.play();
        return timeline;
    }
}
