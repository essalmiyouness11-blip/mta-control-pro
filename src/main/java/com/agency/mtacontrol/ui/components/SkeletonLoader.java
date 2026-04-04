package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.Timeline;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;
import javafx.util.Duration;

/**
 * Skeleton loading component for showing placeholder content while data loads.
 * Provides a professional shimmer animation effect.
 */
public class SkeletonLoader extends StackPane {

    private final Rectangle skeleton;
    private final Timeline shimmerAnimation;
    private boolean animating = true;

    /**
     * Create a skeleton loader with specified dimensions.
     */
    public SkeletonLoader(double width, double height) {
        this(width, height, AppTheme.RADIUS_MD);
    }

    /**
     * Create a skeleton loader with specified dimensions and corner radius.
     */
    public SkeletonLoader(double width, double height, double radius) {
        skeleton = new Rectangle(width, height);
        skeleton.setArcWidth(radius * 2);
        skeleton.setArcHeight(radius * 2);
        skeleton.setFill(Color.web("#E8ECF0"));

        getChildren().add(skeleton);

        // Shimmer animation
        shimmerAnimation = new Timeline(
            new KeyFrame(Duration.ZERO,
                new KeyValue(skeleton.opacityProperty(), 0.6)),
            new KeyFrame(Duration.millis(800),
                new KeyValue(skeleton.opacityProperty(), 1.0)),
            new KeyFrame(Duration.millis(1600),
                new KeyValue(skeleton.opacityProperty(), 0.6))
        );
        shimmerAnimation.setCycleCount(Animation.INDEFINITE);
        shimmerAnimation.play();

        // Stop animation when removed from scene to prevent leaks
        sceneProperty().addListener((obs, oldScene, newScene) -> {
            if (newScene == null) stopAnimation();
        });
    }

    /**
     * Stop the shimmer animation.
     */
    public void stopAnimation() {
        if (shimmerAnimation != null) {
            shimmerAnimation.stop();
            animating = false;
        }
    }

    /**
     * Start the shimmer animation.
     */
    public void startAnimation() {
        if (shimmerAnimation != null && !animating) {
            shimmerAnimation.play();
            animating = true;
        }
    }

    /**
     * Set the skeleton color.
     */
    public void setColor(String hexColor) {
        skeleton.setFill(Color.web(hexColor));
    }

    // ==================== Factory Methods ====================

    /**
     * Create a text line skeleton.
     */
    public static SkeletonLoader textLine(double width) {
        return new SkeletonLoader(width, 16, AppTheme.RADIUS_SM);
    }

    /**
     * Create a text line skeleton with default width.
     */
    public static SkeletonLoader textLine() {
        return textLine(150);
    }

    /**
     * Create a heading skeleton.
     */
    public static SkeletonLoader heading(double width) {
        return new SkeletonLoader(width, 24, AppTheme.RADIUS_SM);
    }

    /**
     * Create an avatar/circle skeleton.
     */
    public static SkeletonLoader avatar(double size) {
        return new SkeletonLoader(size, size, size / 2);
    }

    /**
     * Create a button skeleton.
     */
    public static SkeletonLoader button(double width) {
        return new SkeletonLoader(width, AppTheme.HEIGHT_BUTTON, AppTheme.RADIUS_SM);
    }

    /**
     * Create a card skeleton.
     */
    public static VBox cardSkeleton() {
        VBox card = new VBox(AppTheme.SPACING_MD);
        card.setPadding(new Insets(AppTheme.SPACING_LG));
        card.setStyle(AppTheme.cardStyle());

        HBox header = new HBox(AppTheme.SPACING_MD);
        header.setAlignment(Pos.CENTER_LEFT);
        header.getChildren().addAll(
            avatar(40),
            createTextGroup(120, 80)
        );

        VBox content = new VBox(AppTheme.SPACING_SM);
        content.getChildren().addAll(
            textLine(250),
            textLine(200),
            textLine(180)
        );

        card.getChildren().addAll(header, content);
        return card;
    }

    /**
     * Create a table skeleton.
     */
    public static VBox tableSkeleton(int rows) {
        return tableSkeleton(rows, 4);
    }

    /**
     * Create a table skeleton with specified rows and columns.
     */
    public static VBox tableSkeleton(int rows, int columns) {
        VBox container = new VBox(0);
        container.setStyle(String.format(
            "-fx-background-color: %s; -fx-border-color: %s; -fx-border-radius: %.0fpx; -fx-background-radius: %.0fpx;",
            AppTheme.surface(), AppTheme.border(), AppTheme.RADIUS_XL, AppTheme.RADIUS_XL
        ));

        // Header row
        HBox header = createTableRow(columns, true);
        header.setStyle(String.format(
            "-fx-background-color: %s; -fx-padding: 16; -fx-border-color: %s; -fx-border-width: 0 0 1 0;",
            AppTheme.bgSecondary(), AppTheme.border()
        ));
        container.getChildren().add(header);

        // Data rows
        for (int i = 0; i < rows; i++) {
            HBox row = createTableRow(columns, false);
            row.setPadding(new Insets(AppTheme.SPACING_LG));
            if (i < rows - 1) {
                row.setStyle(String.format("-fx-border-color: %s; -fx-border-width: 0 0 1 0;", AppTheme.BORDER_LIGHT));
            }
            container.getChildren().add(row);
        }

        return container;
    }

    private static HBox createTableRow(int columns, boolean isHeader) {
        HBox row = new HBox(AppTheme.SPACING_XL);
        row.setAlignment(Pos.CENTER_LEFT);

        double[] widths = {100, 150, 80, 120, 100};
        for (int i = 0; i < columns; i++) {
            double width = i < widths.length ? widths[i] : 100;
            SkeletonLoader cell = isHeader
                ? new SkeletonLoader(width, 14, AppTheme.RADIUS_SM)
                : new SkeletonLoader(width, 18, AppTheme.RADIUS_SM);
            HBox.setHgrow(cell, Priority.SOMETIMES);
            row.getChildren().add(cell);
        }

        return row;
    }

    /**
     * Create a list skeleton.
     */
    public static VBox listSkeleton(int items) {
        VBox container = new VBox(AppTheme.SPACING_SM);

        for (int i = 0; i < items; i++) {
            HBox item = new HBox(AppTheme.SPACING_MD);
            item.setAlignment(Pos.CENTER_LEFT);
            item.setPadding(new Insets(AppTheme.SPACING_MD));

            item.getChildren().addAll(
                avatar(36),
                createTextGroup(160, 100)
            );

            container.getChildren().add(item);
        }

        return container;
    }

    /**
     * Create a metric card skeleton.
     */
    public static VBox metricCardSkeleton() {
        VBox card = new VBox(AppTheme.SPACING_MD);
        card.setPadding(new Insets(AppTheme.SPACING_LG));
        card.setMinWidth(180);
        card.setStyle(AppTheme.cardStyle());

        // Icon placeholder
        SkeletonLoader icon = new SkeletonLoader(36, 36, AppTheme.RADIUS_LG);

        // Title
        SkeletonLoader title = new SkeletonLoader(80, 12, AppTheme.RADIUS_SM);

        // Value
        SkeletonLoader value = new SkeletonLoader(60, 32, AppTheme.RADIUS_SM);

        // Subtitle
        SkeletonLoader subtitle = new SkeletonLoader(100, 10, AppTheme.RADIUS_SM);

        card.getChildren().addAll(icon, title, value, subtitle);
        return card;
    }

    /**
     * Create a dashboard skeleton with metric cards.
     */
    public static HBox dashboardSkeleton(int cardCount) {
        HBox container = new HBox(AppTheme.SPACING_LG);
        container.setAlignment(Pos.CENTER_LEFT);

        for (int i = 0; i < cardCount; i++) {
            VBox card = metricCardSkeleton();
            HBox.setHgrow(card, Priority.ALWAYS);
            container.getChildren().add(card);
        }

        return container;
    }

    /**
     * Create a form skeleton.
     */
    public static VBox formSkeleton(int fields) {
        VBox container = new VBox(AppTheme.SPACING_LG);
        container.setPadding(new Insets(AppTheme.SPACING_XL));

        for (int i = 0; i < fields; i++) {
            VBox field = new VBox(AppTheme.SPACING_SM);

            // Label
            SkeletonLoader label = new SkeletonLoader(80, 12, AppTheme.RADIUS_SM);

            // Input
            SkeletonLoader input = new SkeletonLoader(300, AppTheme.HEIGHT_INPUT, AppTheme.RADIUS_SM);

            field.getChildren().addAll(label, input);
            container.getChildren().add(field);
        }

        // Buttons
        HBox buttons = new HBox(AppTheme.SPACING_MD);
        buttons.setAlignment(Pos.CENTER_RIGHT);
        buttons.getChildren().addAll(
            button(80),
            button(100)
        );
        container.getChildren().add(buttons);

        return container;
    }

    /**
     * Create a detail panel skeleton.
     */
    public static VBox detailPanelSkeleton() {
        VBox container = new VBox(AppTheme.SPACING_XL);
        container.setPadding(new Insets(AppTheme.SPACING_XL));

        // Header section
        HBox header = new HBox(AppTheme.SPACING_LG);
        header.setAlignment(Pos.CENTER_LEFT);
        header.getChildren().addAll(
            avatar(64),
            createTextGroup(200, 150)
        );

        // Info sections
        VBox infoSection = new VBox(AppTheme.SPACING_MD);
        for (int i = 0; i < 4; i++) {
            HBox row = new HBox(AppTheme.SPACING_XL);
            row.getChildren().addAll(
                new SkeletonLoader(100, 14, AppTheme.RADIUS_SM),
                new SkeletonLoader(180, 14, AppTheme.RADIUS_SM)
            );
            infoSection.getChildren().add(row);
        }

        container.getChildren().addAll(header, infoSection);
        return container;
    }

    // ==================== Helper Methods ====================

    private static VBox createTextGroup(double line1Width, double line2Width) {
        VBox group = new VBox(AppTheme.SPACING_XS);
        group.getChildren().addAll(
            new SkeletonLoader(line1Width, 16, AppTheme.RADIUS_SM),
            new SkeletonLoader(line2Width, 12, AppTheme.RADIUS_SM)
        );
        return group;
    }

    /**
     * Stop all animations in a skeleton container.
     */
    public static void stopAllAnimations(Region container) {
        container.lookupAll(".skeleton-loader").forEach(node -> {
            if (node instanceof SkeletonLoader loader) {
                loader.stopAnimation();
            }
        });
    }

    /**
     * Replace skeleton with actual content.
     */
    public static void replaceWith(StackPane container, Region content) {
        // Stop skeleton animations
        container.getChildren().stream()
            .filter(n -> n.getStyleClass().contains("skeleton-container"))
            .findFirst()
            .ifPresent(skeleton -> {
                if (skeleton instanceof Region r) {
                    stopAllAnimations(r);
                }
            });

        // Fade in content
        content.setOpacity(0);
        container.getChildren().clear();
        container.getChildren().add(content);

        javafx.animation.FadeTransition fadeIn = new javafx.animation.FadeTransition(
            Duration.millis(AppTheme.ANIM_NORMAL), content);
        fadeIn.setFromValue(0);
        fadeIn.setToValue(1);
        fadeIn.play();
    }
}
