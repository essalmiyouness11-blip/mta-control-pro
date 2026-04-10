package com.agency.mtacontrol.ui;

import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.animation.*;
import javafx.scene.Node;
import javafx.util.Duration;

/**
 * Reusable page/view transition animations.
 *
 * Provides a small library of polished transitions for switching content:
 * - fadeIn / fadeOut
 * - slideUp / slideDown / slideLeft / slideRight
 * - scaleIn / scaleOut
 * - crossFade (between two nodes)
 * - stagger (apply transition to a sequence of children with delay)
 *
 * All transitions use AppTheme.ANIM_* timing constants for consistency.
 *
 * Usage:
 *   PageTransitions.fadeIn(myNode).play();
 *   PageTransitions.slideUp(myNode, 12).play();
 *   PageTransitions.crossFade(oldView, newView, () -> System.out.println("done")).play();
 *   PageTransitions.staggerFadeIn(card1, card2, card3).play();
 */
public class PageTransitions {

    private PageTransitions() {}

    // ==================== Fade ====================

    public static FadeTransition fadeIn(Node node) {
        return fadeIn(node, AppTheme.ANIM_NORMAL);
    }

    public static FadeTransition fadeIn(Node node, int durationMs) {
        node.setOpacity(0);
        FadeTransition ft = new FadeTransition(Duration.millis(durationMs), node);
        ft.setFromValue(0);
        ft.setToValue(1);
        ft.setInterpolator(Interpolator.EASE_OUT);
        return ft;
    }

    public static FadeTransition fadeOut(Node node) {
        return fadeOut(node, AppTheme.ANIM_FAST);
    }

    public static FadeTransition fadeOut(Node node, int durationMs) {
        FadeTransition ft = new FadeTransition(Duration.millis(durationMs), node);
        ft.setFromValue(node.getOpacity());
        ft.setToValue(0);
        ft.setInterpolator(Interpolator.EASE_IN);
        return ft;
    }

    // ==================== Slide ====================

    /**
     * Slide up from below with fade.
     */
    public static ParallelTransition slideUp(Node node) {
        return slideUp(node, 16);
    }

    public static ParallelTransition slideUp(Node node, double offsetY) {
        node.setOpacity(0);
        node.setTranslateY(offsetY);

        FadeTransition fade = new FadeTransition(Duration.millis(AppTheme.ANIM_NORMAL), node);
        fade.setFromValue(0);
        fade.setToValue(1);

        TranslateTransition slide = new TranslateTransition(Duration.millis(AppTheme.ANIM_NORMAL), node);
        slide.setFromY(offsetY);
        slide.setToY(0);
        slide.setInterpolator(Interpolator.EASE_OUT);

        return new ParallelTransition(fade, slide);
    }

    /**
     * Slide down from above with fade.
     */
    public static ParallelTransition slideDown(Node node) {
        return slideDown(node, 16);
    }

    public static ParallelTransition slideDown(Node node, double offsetY) {
        node.setOpacity(0);
        node.setTranslateY(-offsetY);

        FadeTransition fade = new FadeTransition(Duration.millis(AppTheme.ANIM_NORMAL), node);
        fade.setFromValue(0);
        fade.setToValue(1);

        TranslateTransition slide = new TranslateTransition(Duration.millis(AppTheme.ANIM_NORMAL), node);
        slide.setFromY(-offsetY);
        slide.setToY(0);
        slide.setInterpolator(Interpolator.EASE_OUT);

        return new ParallelTransition(fade, slide);
    }

    /**
     * Slide in from the right with fade.
     */
    public static ParallelTransition slideLeft(Node node) {
        return slideLeft(node, 24);
    }

    public static ParallelTransition slideLeft(Node node, double offsetX) {
        node.setOpacity(0);
        node.setTranslateX(offsetX);

        FadeTransition fade = new FadeTransition(Duration.millis(AppTheme.ANIM_NORMAL), node);
        fade.setFromValue(0);
        fade.setToValue(1);

        TranslateTransition slide = new TranslateTransition(Duration.millis(AppTheme.ANIM_NORMAL), node);
        slide.setFromX(offsetX);
        slide.setToX(0);
        slide.setInterpolator(Interpolator.EASE_OUT);

        return new ParallelTransition(fade, slide);
    }

    /**
     * Slide in from the left with fade.
     */
    public static ParallelTransition slideRight(Node node) {
        return slideRight(node, 24);
    }

    public static ParallelTransition slideRight(Node node, double offsetX) {
        node.setOpacity(0);
        node.setTranslateX(-offsetX);

        FadeTransition fade = new FadeTransition(Duration.millis(AppTheme.ANIM_NORMAL), node);
        fade.setFromValue(0);
        fade.setToValue(1);

        TranslateTransition slide = new TranslateTransition(Duration.millis(AppTheme.ANIM_NORMAL), node);
        slide.setFromX(-offsetX);
        slide.setToX(0);
        slide.setInterpolator(Interpolator.EASE_OUT);

        return new ParallelTransition(fade, slide);
    }

    // ==================== Scale ====================

    /**
     * Scale in from 95% with fade — subtle "popping in" effect.
     */
    public static ParallelTransition scaleIn(Node node) {
        node.setOpacity(0);
        node.setScaleX(0.95);
        node.setScaleY(0.95);

        FadeTransition fade = new FadeTransition(Duration.millis(AppTheme.ANIM_NORMAL), node);
        fade.setFromValue(0);
        fade.setToValue(1);

        ScaleTransition scale = new ScaleTransition(Duration.millis(AppTheme.ANIM_NORMAL), node);
        scale.setFromX(0.95);
        scale.setFromY(0.95);
        scale.setToX(1);
        scale.setToY(1);
        scale.setInterpolator(Interpolator.EASE_OUT);

        return new ParallelTransition(fade, scale);
    }

    public static ParallelTransition scaleOut(Node node) {
        FadeTransition fade = new FadeTransition(Duration.millis(AppTheme.ANIM_FAST), node);
        fade.setFromValue(node.getOpacity());
        fade.setToValue(0);

        ScaleTransition scale = new ScaleTransition(Duration.millis(AppTheme.ANIM_FAST), node);
        scale.setFromX(1);
        scale.setFromY(1);
        scale.setToX(0.95);
        scale.setToY(0.95);
        scale.setInterpolator(Interpolator.EASE_IN);

        return new ParallelTransition(fade, scale);
    }

    // ==================== Cross-fade ====================

    /**
     * Cross-fade from one node to another. Fades the old out, then fades the new in.
     * Both nodes must already be in the scene graph.
     *
     * @param onSwap callback fired between fade-out and fade-in (e.g., to remove old + add new)
     */
    public static SequentialTransition crossFade(Node oldNode, Node newNode, Runnable onSwap) {
        FadeTransition fadeOut = new FadeTransition(Duration.millis(AppTheme.ANIM_FAST), oldNode);
        fadeOut.setFromValue(1);
        fadeOut.setToValue(0);

        FadeTransition fadeIn = new FadeTransition(Duration.millis(AppTheme.ANIM_NORMAL), newNode);
        fadeIn.setFromValue(0);
        fadeIn.setToValue(1);

        SequentialTransition seq = new SequentialTransition(fadeOut, fadeIn);
        if (onSwap != null) {
            fadeOut.setOnFinished(e -> {
                onSwap.run();
                newNode.setOpacity(0);
            });
        }
        return seq;
    }

    // ==================== Stagger ====================

    /**
     * Apply fadeIn to multiple nodes with a stagger delay between each.
     * Useful for dashboard cards appearing in sequence.
     */
    public static SequentialTransition staggerFadeIn(Node... nodes) {
        return staggerFadeIn(50, nodes);
    }

    public static SequentialTransition staggerFadeIn(int delayMs, Node... nodes) {
        SequentialTransition seq = new SequentialTransition();
        for (Node node : nodes) {
            ParallelTransition pt = slideUp(node, 8);
            PauseTransition pause = new PauseTransition(Duration.millis(delayMs));
            seq.getChildren().addAll(pt, pause);
        }
        return seq;
    }

    /**
     * Apply slideUp to multiple nodes with stagger.
     */
    public static SequentialTransition staggerSlideUp(int delayMs, Node... nodes) {
        SequentialTransition seq = new SequentialTransition();
        for (Node node : nodes) {
            ParallelTransition pt = slideUp(node);
            PauseTransition pause = new PauseTransition(Duration.millis(delayMs));
            seq.getChildren().addAll(pt, pause);
        }
        return seq;
    }

    // ==================== Pulse / Shake ====================

    /**
     * Subtle pulse — scale up briefly and back. Use to draw attention.
     */
    public static SequentialTransition pulse(Node node) {
        ScaleTransition up = new ScaleTransition(Duration.millis(150), node);
        up.setToX(1.05);
        up.setToY(1.05);
        up.setInterpolator(Interpolator.EASE_OUT);

        ScaleTransition down = new ScaleTransition(Duration.millis(150), node);
        down.setToX(1);
        down.setToY(1);
        down.setInterpolator(Interpolator.EASE_IN);

        return new SequentialTransition(up, down);
    }

    /**
     * Horizontal shake animation — for validation errors.
     */
    public static Timeline shake(Node node) {
        Timeline timeline = new Timeline(
            new KeyFrame(Duration.millis(0),   new KeyValue(node.translateXProperty(), 0)),
            new KeyFrame(Duration.millis(50),  new KeyValue(node.translateXProperty(), -8)),
            new KeyFrame(Duration.millis(100), new KeyValue(node.translateXProperty(), 8)),
            new KeyFrame(Duration.millis(150), new KeyValue(node.translateXProperty(), -6)),
            new KeyFrame(Duration.millis(200), new KeyValue(node.translateXProperty(), 6)),
            new KeyFrame(Duration.millis(250), new KeyValue(node.translateXProperty(), -3)),
            new KeyFrame(Duration.millis(300), new KeyValue(node.translateXProperty(), 0))
        );
        return timeline;
    }
}
