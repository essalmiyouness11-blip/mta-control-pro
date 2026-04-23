package com.agency.mtacontrol.ui.components.diagnostics;

import com.agency.mtacontrol.service.sync.PresenceService;
import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.util.Duration;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * Compact "who's online right now" list. Polls {@link PresenceService}
 * every 15 seconds; renders one row per live session (user + machine +
 * what they're doing). Green dot = seen in the last 30s; amber = 30-120s.
 *
 * <p>Designed to sit on the admin dashboard as a side widget — does not
 * open its own window. Cheap polling (S3 ListObjectsV2 + small GETs),
 * and safe to leave running.
 */
public class OnlineNowWidget extends VBox {

    private static final int POLL_SECONDS = 15;
    private static final DateTimeFormatter TIME_FMT =
            DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault());

    private final VBox rowsBox;
    private final Label countLabel;
    private final Timeline poller;

    public OnlineNowWidget() {
        setSpacing(6);
        setPadding(new Insets(8));

        Label title = new Label("Online Now");
        title.setStyle("-fx-font-size: 12px; -fx-font-weight: 700; -fx-text-fill: "
                + AppTheme.TEXT_PRIMARY + ";");

        countLabel = new Label("—");
        countLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: "
                + AppTheme.TEXT_SECONDARY + ";");

        HBox header = new HBox(8, title, countLabel);
        header.setAlignment(Pos.CENTER_LEFT);

        rowsBox = new VBox(4);
        getChildren().addAll(header, rowsBox);

        // Initial + 15s polling.
        poller = new Timeline(new KeyFrame(Duration.seconds(POLL_SECONDS), e -> refresh()));
        poller.setCycleCount(Timeline.INDEFINITE);
        refresh();
        poller.play();

        // Stop polling when detached from the scene graph, restart on reattach.
        sceneProperty().addListener((obs, o, n) -> {
            if (n == null) poller.stop();
            else if (!poller.getStatus().equals(javafx.animation.Animation.Status.RUNNING)) {
                poller.play();
            }
        });
    }

    private void refresh() {
        com.agency.mtacontrol.service.ThreadPoolManager.get().ioPool().execute(() -> {
            List<PresenceService.PresenceEntry> entries =
                    PresenceService.get().listOnline();
            Platform.runLater(() -> renderRows(entries));
        });
    }

    private void renderRows(List<PresenceService.PresenceEntry> entries) {
        rowsBox.getChildren().clear();
        countLabel.setText(entries.size() + " active");

        if (entries.isEmpty()) {
            Label empty = new Label("No active sessions.");
            empty.setStyle("-fx-font-size: 11px; -fx-text-fill: "
                    + AppTheme.TEXT_TERTIARY + "; -fx-font-style: italic;");
            rowsBox.getChildren().add(empty);
            return;
        }

        Instant now = Instant.now();
        entries.stream()
                .sorted((a, b) -> a.user().compareTo(b.user()))
                .forEach(entry -> rowsBox.getChildren().add(rowFor(entry, now)));
    }

    private Node rowFor(PresenceService.PresenceEntry entry, Instant now) {
        long secondsSince = entry.lastSeen() == null ? 999
                : java.time.Duration.between(entry.lastSeen(), now).getSeconds();

        Circle dot = new Circle(4);
        if (secondsSince <= 35) {
            dot.setFill(Color.web(AppTheme.SUCCESS));
        } else {
            dot.setFill(Color.web(AppTheme.WARNING));
        }

        String userText = entry.user().isEmpty() ? "(unknown)" : entry.user();
        Label userLabel = new Label(userText);
        userLabel.setStyle("-fx-font-size: 11px; -fx-font-weight: 600; -fx-text-fill: "
                + AppTheme.TEXT_PRIMARY + ";");

        String subtitle;
        if (!entry.activeOperation().isEmpty()) {
            subtitle = "running " + entry.activeOperation();
        } else if (!entry.currentView().isEmpty()) {
            subtitle = "in " + entry.currentView();
        } else {
            subtitle = entry.machineId().isEmpty() ? "idle" : entry.machineId();
        }
        Label subtitleLabel = new Label(subtitle);
        subtitleLabel.setStyle("-fx-font-size: 10px; -fx-text-fill: "
                + AppTheme.TEXT_SECONDARY + ";");

        VBox textCol = new VBox(1, userLabel, subtitleLabel);

        HBox row = new HBox(8, dot, textCol);
        row.setAlignment(Pos.CENTER_LEFT);

        String tipText = "User: " + userText
                + "\nMachine: " + (entry.machineId().isEmpty() ? "?" : entry.machineId())
                + "\nLast seen: " + (entry.lastSeen() != null
                    ? TIME_FMT.format(entry.lastSeen()) + " (" + secondsSince + "s ago)"
                    : "unknown");
        Tooltip.install(row, new Tooltip(tipText));
        return row;
    }
}
