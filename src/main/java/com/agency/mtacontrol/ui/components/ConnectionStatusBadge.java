package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.util.Duration;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

/**
 * Compact pill-shaped connection status badge — shows a colored dot, label, and
 * optional icon. Animates with a subtle pulse when in CONNECTED state to indicate
 * "live" data flow.
 *
 * Usage:
 *   ConnectionStatusBadge aws = new ConnectionStatusBadge("AWS", FontAwesomeSolid.AWS);
 *   aws.setConnected();
 *   aws.setDisconnected("MFA expired");
 *   aws.setConnecting();
 *
 * Smaller than GlobalStatusBar's connection indicator — designed to be used in
 * panels, cards, or wherever you want a small "is this connected?" widget.
 */
public class ConnectionStatusBadge extends HBox {

    public enum State {
        CONNECTED(AppTheme.SUCCESS, "Connected"),
        DISCONNECTED(AppTheme.DANGER, "Disconnected"),
        CONNECTING(AppTheme.WARNING, "Connecting..."),
        UNKNOWN(AppTheme.NEUTRAL, "Unknown"),
        IDLE(AppTheme.NEUTRAL_LIGHT, "Idle");

        public final String color;
        public final String defaultLabel;

        State(String color, String defaultLabel) {
            this.color = color;
            this.defaultLabel = defaultLabel;
        }
    }

    private final Circle dot;
    private final Label label;
    private final FontIcon icon;
    private final String name;
    private State currentState = State.UNKNOWN;
    private Timeline pulseTimeline;

    public ConnectionStatusBadge(String name) {
        this(name, null);
    }

    public ConnectionStatusBadge(String name, FontAwesomeSolid iconType) {
        super(6);
        this.name = name;
        setAlignment(Pos.CENTER_LEFT);
        setPadding(new Insets(4, 10, 4, 10));
        getStyleClass().add("chip");

        if (iconType != null) {
            icon = new FontIcon(iconType);
            icon.setIconSize(11);
            icon.setIconColor(Color.web(AppTheme.NEUTRAL));
            getChildren().add(icon);
        } else {
            icon = null;
        }

        dot = new Circle(4);
        dot.setFill(Color.web(State.UNKNOWN.color));

        label = new Label(name);
        label.getStyleClass().add("label-helper");

        getChildren().addAll(dot, label);
        setState(State.UNKNOWN);
    }

    public void setConnected() {
        setState(State.CONNECTED, name);
    }

    public void setConnected(String customLabel) {
        setState(State.CONNECTED, customLabel);
    }

    public void setDisconnected() {
        setState(State.DISCONNECTED, name);
    }

    public void setDisconnected(String reason) {
        setState(State.DISCONNECTED, name + " — " + reason);
    }

    public void setConnecting() {
        setState(State.CONNECTING, name + " connecting...");
    }

    public void setIdle() {
        setState(State.IDLE, name);
    }

    public void setUnknown() {
        setState(State.UNKNOWN, name);
    }

    public State getState() {
        return currentState;
    }

    private void setState(State state) {
        setState(state, name);
    }

    private void setState(State state, String displayLabel) {
        this.currentState = state;
        Color color = Color.web(state.color);
        dot.setFill(color);
        label.setText(displayLabel);

        if (icon != null) {
            icon.setIconColor(color);
        }

        // Tooltip showing full state info
        Tooltip.install(this, new Tooltip(name + ": " + state.defaultLabel));

        // Start/stop pulse animation
        stopPulse();
        if (state == State.CONNECTED) {
            startPulse();
        }
    }

    private void startPulse() {
        if (pulseTimeline != null) return;
        pulseTimeline = new Timeline(
            new KeyFrame(Duration.ZERO, e -> dot.setOpacity(1.0)),
            new KeyFrame(Duration.millis(800), e -> dot.setOpacity(0.4)),
            new KeyFrame(Duration.millis(1600), e -> dot.setOpacity(1.0))
        );
        pulseTimeline.setCycleCount(Animation.INDEFINITE);
        pulseTimeline.play();
    }

    private void stopPulse() {
        if (pulseTimeline != null) {
            pulseTimeline.stop();
            pulseTimeline = null;
            dot.setOpacity(1.0);
        }
    }
}
