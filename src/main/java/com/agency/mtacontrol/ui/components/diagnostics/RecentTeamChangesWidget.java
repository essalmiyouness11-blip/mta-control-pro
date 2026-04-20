package com.agency.mtacontrol.ui.components.diagnostics;

import com.agency.mtacontrol.security.AuditLogger;
import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * Compact widget that surfaces "who changed what recently" across the team
 * by reading the last N entries from {@link AuditLogger}. Embedded in the
 * Activity Center's Active tab so admins can see at a glance that, e.g.,
 * "Bob rotated prod-east AWS keys 4m ago" without opening the audit viewer.
 *
 * <p>Self-refreshing every 30s. Click the header to manually refresh.
 */
public class RecentTeamChangesWidget extends VBox {

    private static final int MAX_ROWS = 5;
    private static final int REFRESH_SECONDS = 30;

    private final VBox rowsBox;
    private final Label headerCount;
    private final javafx.animation.Timeline refresher;

    public RecentTeamChangesWidget() {
        super(AppTheme.SPACING_XS);
        setPadding(new Insets(10, 14, 10, 14));
        setStyle("-fx-background-color: " + AppTheme.SURFACE + "; "
                + "-fx-border-color: " + AppTheme.BORDER + "; "
                + "-fx-border-radius: " + AppTheme.RADIUS_MD + "; "
                + "-fx-background-radius: " + AppTheme.RADIUS_MD + ";");

        // ── Header ──
        FontIcon icon = new FontIcon(FontAwesomeSolid.USERS);
        icon.setIconSize(12);
        try { icon.setIconColor(javafx.scene.paint.Color.web(AppTheme.PRIMARY)); } catch (Exception ignored) {}

        Label title = new Label("Recent team activity");
        title.setStyle("-fx-font-size: 12px; -fx-font-weight: 700; -fx-text-fill: " + AppTheme.TEXT_PRIMARY + ";");

        headerCount = new Label();
        headerCount.setStyle("-fx-font-size: 10px; -fx-text-fill: " + AppTheme.TEXT_TERTIARY + ";");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button refreshBtn = new Button();
        FontIcon refreshIcon = new FontIcon(FontAwesomeSolid.SYNC);
        refreshIcon.setIconSize(10);
        refreshBtn.setGraphic(refreshIcon);
        refreshBtn.setStyle("-fx-background-color: transparent; -fx-cursor: hand; -fx-padding: 2 4;");
        refreshBtn.setTooltip(new Tooltip("Refresh"));
        refreshBtn.setOnAction(e -> refresh());

        Button viewAllBtn = new Button("View full log");
        FontIcon viewAllIcon = new FontIcon(FontAwesomeSolid.EXTERNAL_LINK_ALT);
        viewAllIcon.setIconSize(9);
        viewAllBtn.setGraphic(viewAllIcon);
        viewAllBtn.setStyle("-fx-background-color: transparent; -fx-cursor: hand; -fx-padding: 2 6; "
                + "-fx-font-size: 10px; -fx-text-fill: " + AppTheme.PRIMARY + ";");
        viewAllBtn.setTooltip(new Tooltip("Open the full audit log viewer"));
        viewAllBtn.setOnAction(e -> {
            javafx.stage.Window owner = getScene() != null ? getScene().getWindow() : null;
            new AuditLogViewerDialog(owner).show();
        });

        HBox header = new HBox(AppTheme.SPACING_SM, icon, title, headerCount, spacer, viewAllBtn, refreshBtn);
        header.setAlignment(Pos.CENTER_LEFT);
        getChildren().add(header);

        // ── Rows container ──
        rowsBox = new VBox(2);
        ScrollPane sp = new ScrollPane(rowsBox);
        sp.setFitToWidth(true);
        sp.setPrefHeight(110);
        sp.setStyle("-fx-background-color: transparent; -fx-background: transparent;");
        sp.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        getChildren().add(sp);

        // ── Auto-refresh timer ──
        refresher = new javafx.animation.Timeline(
                new javafx.animation.KeyFrame(
                        javafx.util.Duration.seconds(REFRESH_SECONDS),
                        e -> refresh()));
        refresher.setCycleCount(javafx.animation.Timeline.INDEFINITE);
        if (!com.agency.mtacontrol.service.FeatureFlags.teamFeaturesDisabled()) {
            refresher.play();
            refresh();
        }

        // Stop the timer when removed from scene
        sceneProperty().addListener((obs, o, n) -> {
            if (n == null) refresher.stop();
        });
    }

    /** Single-slot loader — prevents thread-per-event storms when the
     *  Activity Center refreshes rapidly during state churn. */
    private static final java.util.concurrent.ExecutorService LOADER =
            java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "recent-team-changes-loader");
                t.setDaemon(true);
                return t;
            });
    private final java.util.concurrent.atomic.AtomicBoolean refreshPending =
            new java.util.concurrent.atomic.AtomicBoolean(false);

    public void refresh() {
        // Debounce: if a refresh is already queued/running, skip this call.
        // The in-flight task will reflect the latest state anyway.
        if (!refreshPending.compareAndSet(false, true)) return;
        LOADER.execute(() -> {
            try {
                List<AuditLogger.AuditEntry> recent = AuditLogger.getInstance().getRecentEntries(MAX_ROWS);
                Platform.runLater(() -> renderRows(recent));
            } catch (Exception e) {
                Platform.runLater(() -> {
                    rowsBox.getChildren().clear();
                    Label err = new Label("Could not load activity: " + e.getMessage());
                    err.setStyle("-fx-font-size: 10px; -fx-text-fill: " + AppTheme.DANGER + ";");
                    rowsBox.getChildren().add(err);
                });
            } finally {
                refreshPending.set(false);
            }
        });
    }

    private void renderRows(List<AuditLogger.AuditEntry> entries) {
        rowsBox.getChildren().clear();
        if (entries == null || entries.isEmpty()) {
            Label empty = new Label("No recent activity");
            empty.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.TEXT_TERTIARY + "; -fx-font-style: italic;");
            rowsBox.getChildren().add(empty);
            headerCount.setText("");
            return;
        }
        headerCount.setText("(" + entries.size() + ")");
        for (AuditLogger.AuditEntry e : entries) {
            rowsBox.getChildren().add(buildRow(e));
        }
    }

    private HBox buildRow(AuditLogger.AuditEntry e) {
        String user = e.getUsername() != null ? e.getUsername() : "—";
        String action = e.getAction() != null ? String.valueOf(e.getAction()) : "";
        String details = e.getDetails() != null ? e.getDetails() : "";

        // Avatar-circle with user initial
        Label avatar = new Label(userInitial(user));
        avatar.setStyle("-fx-background-color: " + userColor(user) + "; -fx-text-fill: white; "
                + "-fx-font-size: 9px; -fx-font-weight: 700; "
                + "-fx-min-width: 18; -fx-min-height: 18; -fx-max-width: 18; -fx-max-height: 18; "
                + "-fx-alignment: center; -fx-background-radius: 9;");

        Label userLabel = new Label(user);
        userLabel.setStyle("-fx-font-size: 11px; -fx-font-weight: 600; -fx-text-fill: " + AppTheme.TEXT_PRIMARY + ";");

        Label actionLabel = new Label(action.toLowerCase().replace('_', ' '));
        actionLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.TEXT_SECONDARY + ";");

        Label detailsLabel = new Label(details.length() > 60 ? details.substring(0, 57) + "…" : details);
        detailsLabel.setStyle("-fx-font-size: 10px; -fx-text-fill: " + AppTheme.TEXT_TERTIARY + ";");
        detailsLabel.setTooltip(new Tooltip(details));

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Label timeAgo = new Label(formatRelative(e.getTimestamp()));
        timeAgo.setStyle("-fx-font-size: 10px; -fx-text-fill: " + AppTheme.TEXT_TERTIARY + ";");

        HBox row = new HBox(AppTheme.SPACING_SM, avatar, userLabel, actionLabel, detailsLabel, spacer, timeAgo);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(3, 0, 3, 0));
        return row;
    }

    private static String formatRelative(Instant ts) {
        if (ts == null) return "";
        Duration d = Duration.between(ts, Instant.now());
        long sec = d.getSeconds();
        if (sec < 60) return "just now";
        if (sec < 3600) return (sec / 60) + "m ago";
        if (sec < 86400) return (sec / 3600) + "h ago";
        return (sec / 86400) + "d ago";
    }

    private static String userInitial(String username) {
        if (username == null || username.isBlank()) return "?";
        return username.substring(0, 1).toUpperCase();
    }

    /** Stable color per-username — simple hash → one of the app's accent colors. */
    private static String userColor(String username) {
        if (username == null) return AppTheme.NEUTRAL;
        String[] palette = {
                AppTheme.PRIMARY, AppTheme.SUCCESS, AppTheme.WARNING,
                AppTheme.INFO, AppTheme.ACCENT, AppTheme.TEAL
        };
        int h = Math.abs(username.hashCode()) % palette.length;
        return palette[h];
    }
}
