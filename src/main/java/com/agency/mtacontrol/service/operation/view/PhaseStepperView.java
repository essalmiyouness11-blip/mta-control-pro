package com.agency.mtacontrol.service.operation.view;

import com.agency.mtacontrol.service.operation.ExecutionState;
import com.agency.mtacontrol.service.operation.Phase;
import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.beans.value.ChangeListener;
import javafx.collections.ListChangeListener;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Line;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Horizontal phase stepper bound to {@link ExecutionState#getPhases()} and
 * {@code currentPhaseIndexProperty()}. Re-renders automatically when the
 * phase list or current index changes — no imperative calls needed.
 *
 * <p>Layout: circle + label per phase, connecting lines between them, each
 * phase's circle color reflects its state (PENDING/RUNNING/COMPLETED/FAILED/SKIPPED).
 *
 * <p>Empty phase lists (single-phase ops) render nothing — the view hides
 * itself cleanly so the runner view can drop it into any dialog.
 */
public class PhaseStepperView extends HBox {

    private static final double CIRCLE_RADIUS = 14;
    private static final String COLOR_PENDING = "#CBD5E1";
    private static final String COLOR_RUNNING = AppTheme.PRIMARY;
    private static final String COLOR_COMPLETED = AppTheme.SUCCESS;
    private static final String COLOR_FAILED = AppTheme.DANGER;
    private static final String COLOR_SKIPPED = "#94A3B8";

    private ExecutionState boundState;
    private ListChangeListener<Phase> phaseListListener;
    private ChangeListener<Number> currentIndexListener;
    private final Map<Phase, ChangeListener<Phase.State>> perPhaseListeners = new HashMap<>();

    /** Currently-rendered phase nodes in display order. */
    private final List<PhaseNode> nodes = new ArrayList<>();

    public PhaseStepperView() {
        setAlignment(Pos.CENTER);
        setSpacing(0);
        setPadding(new Insets(12, 16, 12, 16));
        getStyleClass().add("phase-stepper");
    }

    // ==================== Binding ====================

    public void bind(ExecutionState state) {
        unbind();
        if (state == null) return;
        boundState = state;

        phaseListListener = c -> rebuild();
        state.getPhases().addListener(phaseListListener);

        currentIndexListener = (obs, oldV, newV) -> repaintCurrent();
        state.currentPhaseIndexProperty().addListener(currentIndexListener);

        rebuild();
    }

    public void unbind() {
        if (boundState != null) {
            if (phaseListListener != null) boundState.getPhases().removeListener(phaseListListener);
            if (currentIndexListener != null) boundState.currentPhaseIndexProperty().removeListener(currentIndexListener);
            for (var e : perPhaseListeners.entrySet()) {
                e.getKey().stateProperty().removeListener(e.getValue());
            }
            perPhaseListeners.clear();
        }
        boundState = null;
        phaseListListener = null;
        currentIndexListener = null;
        nodes.clear();
        getChildren().clear();
        setVisible(false);
        setManaged(false);
    }

    // ==================== Rendering ====================

    private void rebuild() {
        // Detach per-phase listeners from the old node list.
        for (var e : perPhaseListeners.entrySet()) {
            e.getKey().stateProperty().removeListener(e.getValue());
        }
        perPhaseListeners.clear();

        getChildren().clear();
        nodes.clear();

        ObservableList<Phase> phases = boundState != null ? boundState.getPhases() : null;
        if (phases == null || phases.isEmpty()) {
            setVisible(false);
            setManaged(false);
            return;
        }
        // Single-phase ops don't warrant a stepper — hide.
        if (phases.size() == 1) {
            setVisible(false);
            setManaged(false);
            return;
        }

        setVisible(true);
        setManaged(true);

        for (int i = 0; i < phases.size(); i++) {
            Phase phase = phases.get(i);
            if (i > 0) {
                Line connector = new Line(0, 0, 40, 0);
                connector.setStrokeWidth(2);
                connector.setStroke(Color.web(COLOR_PENDING));
                HBox connectorBox = new HBox(connector);
                connectorBox.setAlignment(Pos.CENTER);
                connectorBox.setPadding(new Insets(0, 2, 10, 2));
                HBox.setHgrow(connectorBox, Priority.ALWAYS);
                getChildren().add(connectorBox);
            }
            PhaseNode node = new PhaseNode(phase);
            nodes.add(node);
            getChildren().add(node.container);

            // Re-style when this phase's state changes.
            ChangeListener<Phase.State> listener = (obs, oldS, newS) -> node.applyState();
            phase.stateProperty().addListener(listener);
            perPhaseListeners.put(phase, listener);

            node.applyState();
        }
        repaintCurrent();
    }

    /** Repaint connector lines based on the current phase index. Currently
     *  a hook — per-phase state listeners already handle circle coloring, and
     *  connector lines pick up color indirectly from the phase transitions. */
    private void repaintCurrent() {
        // No-op for now; per-phase listeners drive all visible state.
    }

    /** One phase circle + label + tooltip. */
    private class PhaseNode {
        final VBox container;
        final StackPane circleStack;
        final Circle circle;
        final FontIcon icon;
        final Label nameLabel;
        final Phase phase;

        PhaseNode(Phase phase) {
            this.phase = phase;
            container = new VBox(4);
            container.setAlignment(Pos.CENTER);

            circleStack = new StackPane();
            circle = new Circle(CIRCLE_RADIUS);
            circle.setFill(Color.web(COLOR_PENDING));
            circle.setStroke(Color.web(COLOR_PENDING));
            circle.setStrokeWidth(2);

            icon = new FontIcon(phase.getIcon() != null ? phase.getIcon() : FontAwesomeSolid.CIRCLE);
            icon.setIconSize(12);
            icon.setIconColor(Color.WHITE);

            circleStack.getChildren().addAll(circle, icon);

            nameLabel = new Label(phase.getName());
            nameLabel.getStyleClass().add("phase-stepper-label");
            nameLabel.setStyle("-fx-font-size: 11px; -fx-font-weight: 600;");

            if (phase.getDescription() != null) {
                Tooltip.install(container, new Tooltip(phase.getDescription()));
            }

            container.getChildren().addAll(circleStack, nameLabel);
        }

        void applyState() {
            Phase.State s = phase.getState();
            String color = switch (s) {
                case RUNNING -> COLOR_RUNNING;
                case COMPLETED -> COLOR_COMPLETED;
                case FAILED -> COLOR_FAILED;
                case SKIPPED -> COLOR_SKIPPED;
                default -> COLOR_PENDING;
            };
            circle.setFill(Color.web(color));
            circle.setStroke(Color.web(color));
            // Swap icon for terminal states
            FontAwesomeSolid iconType = switch (s) {
                case RUNNING -> FontAwesomeSolid.SPINNER;
                case COMPLETED -> FontAwesomeSolid.CHECK;
                case FAILED -> FontAwesomeSolid.TIMES;
                case SKIPPED -> FontAwesomeSolid.MINUS;
                default -> FontAwesomeSolid.CIRCLE;
            };
            icon.setIconCode(iconType);
        }
    }
}
