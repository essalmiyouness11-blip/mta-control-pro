package com.agency.mtacontrol.ui.components.execution;

import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Line;
import javafx.util.Duration;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import java.util.ArrayList;
import java.util.List;

/**
 * Horizontal phase stepper showing execution progress.
 * Each phase is displayed as a circle + label connected by lines.
 */
public class PhaseProgressBar extends HBox {

    public enum PhaseState { PENDING, RUNNING, COMPLETED, FAILED, SKIPPED }

    private static final double CIRCLE_RADIUS = 14;
    private static final String COLOR_PENDING = "#C1C7D0";
    private static final String COLOR_RUNNING = AppTheme.PRIMARY;
    private static final String COLOR_COMPLETED = AppTheme.SUCCESS;
    private static final String COLOR_FAILED = AppTheme.DANGER;
    private static final String COLOR_SKIPPED = "#97A0AF";

    private final List<PhaseNode> phaseNodes = new ArrayList<>();
    private int currentPhaseIndex = -1;
    private Timeline pulseAnimation;

    public PhaseProgressBar(String... phaseNames) {
        this(List.of(phaseNames));
    }

    public PhaseProgressBar(List<String> phaseNames) {
        getStyleClass().add("phase-progress-bar");
        setAlignment(Pos.CENTER);
        setPadding(new Insets(12, 16, 12, 16));
        setSpacing(0);
        setStyle(
            "-fx-background-color: " + AppTheme.surface() + ";" +
            "-fx-border-color: " + AppTheme.border() + ";" +
            "-fx-border-radius: 8;" +
            "-fx-background-radius: 8;" +
            "-fx-border-width: 1;"
        );

        for (int i = 0; i < phaseNames.size(); i++) {
            PhaseNode node = new PhaseNode(phaseNames.get(i), i);
            phaseNodes.add(node);

            if (i > 0) {
                // Connecting line
                Line connector = new Line(0, 0, 30, 0);
                connector.setStrokeWidth(2);
                connector.setStroke(Color.web(COLOR_PENDING));
                node.connector = connector;

                HBox lineBox = new HBox(connector);
                lineBox.setAlignment(Pos.CENTER);
                lineBox.setPadding(new Insets(0, 2, 10, 2));
                HBox.setHgrow(lineBox, Priority.ALWAYS);
                getChildren().add(lineBox);
            }

            getChildren().add(node.container);
        }
    }

    // --- Public API ---

    public void startPhase(int index) {
        Platform.runLater(() -> {
            // Complete all previous phases
            for (int i = 0; i < index && i < phaseNodes.size(); i++) {
                if (phaseNodes.get(i).state != PhaseState.FAILED && phaseNodes.get(i).state != PhaseState.SKIPPED) {
                    setPhaseState(i, PhaseState.COMPLETED);
                }
            }
            setPhaseState(index, PhaseState.RUNNING);
            currentPhaseIndex = index;
        });
    }

    public void startPhase(String name) {
        for (int i = 0; i < phaseNodes.size(); i++) {
            if (phaseNodes.get(i).name.equals(name)) {
                startPhase(i);
                return;
            }
        }
    }

    public void completePhase(int index) {
        Platform.runLater(() -> setPhaseState(index, PhaseState.COMPLETED));
    }

    public void failPhase(int index) {
        Platform.runLater(() -> setPhaseState(index, PhaseState.FAILED));
    }

    public void skipPhase(int index) {
        Platform.runLater(() -> setPhaseState(index, PhaseState.SKIPPED));
    }

    public void completeAll() {
        Platform.runLater(() -> {
            for (int i = 0; i < phaseNodes.size(); i++) {
                if (phaseNodes.get(i).state != PhaseState.FAILED && phaseNodes.get(i).state != PhaseState.SKIPPED) {
                    setPhaseState(i, PhaseState.COMPLETED);
                }
            }
            stopPulseAnimation();
        });
    }

    public void reset() {
        Platform.runLater(() -> {
            stopPulseAnimation();
            currentPhaseIndex = -1;
            for (int i = 0; i < phaseNodes.size(); i++) {
                setPhaseState(i, PhaseState.PENDING);
            }
        });
    }

    public int getCurrentPhaseIndex() {
        return currentPhaseIndex;
    }

    public String getCurrentPhaseName() {
        if (currentPhaseIndex >= 0 && currentPhaseIndex < phaseNodes.size()) {
            return phaseNodes.get(currentPhaseIndex).name;
        }
        return "";
    }

    // --- Internal ---

    private void setPhaseState(int index, PhaseState state) {
        if (index < 0 || index >= phaseNodes.size()) return;
        PhaseNode node = phaseNodes.get(index);
        node.state = state;

        String bgColor;
        String textColor;

        switch (state) {
            case RUNNING -> {
                bgColor = COLOR_RUNNING;
                textColor = AppTheme.PRIMARY;
                node.circle.setFill(Color.web(bgColor));
                node.circle.setStroke(Color.web(bgColor));
                node.setIcon(null); // No icon, number visible
                node.numberLabel.setVisible(true);
                node.numberLabel.setStyle("-fx-text-fill: white; -fx-font-size: 11px; -fx-font-weight: bold;");
                node.nameLabel.setStyle("-fx-text-fill: " + textColor + "; -fx-font-size: 10px; -fx-font-weight: bold;");
                startPulseAnimation(node);
            }
            case COMPLETED -> {
                bgColor = COLOR_COMPLETED;
                textColor = AppTheme.SUCCESS_DARK;
                node.circle.setFill(Color.web(bgColor));
                node.circle.setStroke(Color.web(bgColor));
                node.numberLabel.setVisible(false);
                node.setIcon(FontAwesomeSolid.CHECK, "white");
                node.nameLabel.setStyle("-fx-text-fill: " + textColor + "; -fx-font-size: 10px; -fx-font-weight: normal;");
                node.circle.setOpacity(1.0);
                if (currentPhaseIndex == index) stopPulseAnimation();
            }
            case FAILED -> {
                bgColor = COLOR_FAILED;
                textColor = AppTheme.DANGER_DARK;
                node.circle.setFill(Color.web(bgColor));
                node.circle.setStroke(Color.web(bgColor));
                node.numberLabel.setVisible(false);
                node.setIcon(FontAwesomeSolid.TIMES, "white");
                node.nameLabel.setStyle("-fx-text-fill: " + textColor + "; -fx-font-size: 10px; -fx-font-weight: bold;");
                node.circle.setOpacity(1.0);
                if (currentPhaseIndex == index) stopPulseAnimation();
            }
            case SKIPPED -> {
                bgColor = COLOR_SKIPPED;
                textColor = "#97A0AF";
                node.circle.setFill(Color.web(bgColor));
                node.circle.setStroke(Color.web(bgColor));
                node.numberLabel.setVisible(false);
                node.setIcon(FontAwesomeSolid.MINUS, "white");
                node.nameLabel.setStyle("-fx-text-fill: " + textColor + "; -fx-font-size: 10px; -fx-font-style: italic;");
            }
            default -> { // PENDING
                bgColor = "transparent";
                textColor = COLOR_PENDING;
                node.circle.setFill(Color.TRANSPARENT);
                node.circle.setStroke(Color.web(COLOR_PENDING));
                node.setIcon(null);
                node.numberLabel.setVisible(true);
                node.numberLabel.setStyle("-fx-text-fill: " + COLOR_PENDING + "; -fx-font-size: 11px; -fx-font-weight: normal;");
                node.nameLabel.setStyle("-fx-text-fill: " + COLOR_PENDING + "; -fx-font-size: 10px; -fx-font-weight: normal;");
            }
        }

        // Update connector line
        if (node.connector != null) {
            boolean prevCompleted = index > 0 && (phaseNodes.get(index - 1).state == PhaseState.COMPLETED);
            node.connector.setStroke(prevCompleted ? Color.web(COLOR_COMPLETED) : Color.web(COLOR_PENDING));
        }
        // Update next connector
        if (index + 1 < phaseNodes.size()) {
            PhaseNode next = phaseNodes.get(index + 1);
            if (next.connector != null) {
                boolean completed = state == PhaseState.COMPLETED;
                next.connector.setStroke(completed ? Color.web(COLOR_COMPLETED) : Color.web(COLOR_PENDING));
            }
        }
    }

    private void startPulseAnimation(PhaseNode node) {
        stopPulseAnimation();
        pulseAnimation = new Timeline(
            new KeyFrame(Duration.ZERO, new KeyValue(node.circle.opacityProperty(), 1.0)),
            new KeyFrame(Duration.millis(600), new KeyValue(node.circle.opacityProperty(), 0.5)),
            new KeyFrame(Duration.millis(1200), new KeyValue(node.circle.opacityProperty(), 1.0))
        );
        pulseAnimation.setCycleCount(Timeline.INDEFINITE);
        pulseAnimation.play();
    }

    private void stopPulseAnimation() {
        if (pulseAnimation != null) {
            pulseAnimation.stop();
            pulseAnimation = null;
        }
        // Reset opacity on all nodes
        for (PhaseNode node : phaseNodes) {
            node.circle.setOpacity(1.0);
        }
    }

    // --- Phase Node ---

    private static class PhaseNode {
        final String name;
        final int index;
        final VBox container;
        final Circle circle;
        final Label numberLabel;
        final Label nameLabel;
        final StackPane circleStack;
        Line connector;
        PhaseState state = PhaseState.PENDING;
        FontIcon icon;

        PhaseNode(String name, int index) {
            this.name = name;
            this.index = index;

            circle = new Circle(CIRCLE_RADIUS);
            circle.setFill(Color.TRANSPARENT);
            circle.setStroke(Color.web(COLOR_PENDING));
            circle.setStrokeWidth(2);

            numberLabel = new Label(String.valueOf(index + 1));
            numberLabel.setStyle("-fx-text-fill: " + COLOR_PENDING + "; -fx-font-size: 11px;");

            circleStack = new StackPane(circle, numberLabel);
            circleStack.setAlignment(Pos.CENTER);

            nameLabel = new Label(name);
            nameLabel.setStyle("-fx-text-fill: " + COLOR_PENDING + "; -fx-font-size: 10px;");
            nameLabel.setMaxWidth(80);
            nameLabel.setWrapText(true);
            nameLabel.setAlignment(Pos.CENTER);

            container = new VBox(4, circleStack, nameLabel);
            container.setAlignment(Pos.TOP_CENTER);
            container.setMinWidth(60);
            container.setMaxWidth(90);

            Tooltip.install(container, new Tooltip(name));
        }

        void setIcon(FontAwesomeSolid iconCode, String color) {
            if (iconCode == null) {
                if (icon != null) {
                    circleStack.getChildren().remove(icon);
                    icon = null;
                }
                return;
            }
            if (icon == null) {
                icon = new FontIcon();
                icon.setIconSize(12);
                circleStack.getChildren().add(icon);
            }
            icon.setIconCode(iconCode);
            icon.setIconColor(Color.web(color));
        }

        void setIcon(FontAwesomeSolid iconCode) {
            // Not used but needed for null case
        }
    }
}
