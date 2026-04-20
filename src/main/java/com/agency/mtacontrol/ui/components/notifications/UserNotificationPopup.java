package com.agency.mtacontrol.ui.components.notifications;

import com.agency.mtacontrol.model.UserNotification;
import com.agency.mtacontrol.security.UserSession;
import com.agency.mtacontrol.service.notifications.UserNotificationService;
import com.agency.mtacontrol.ui.theme.AppTheme;
import com.agency.mtacontrol.ui.theme.StyleUtils;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Popup;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * Dropdown popup showing the current logged-in user's notifications —
 * admin actions taken on their account, impersonation events, session
 * revocations. Triggered by the bell icon in the top nav.
 *
 * <p>Closes the transparency loop: users see when admins act on them
 * within the app, not just buried in the audit log.
 */
public class UserNotificationPopup extends Popup {

    private static final DateTimeFormatter TIME_FMT =
            DateTimeFormatter.ofPattern("MMM d, HH:mm").withZone(ZoneId.systemDefault());

    private final VBox content;

    public UserNotificationPopup() {
        setAutoHide(true);
        setHideOnEscape(true);

        content = new VBox(0);
        content.setPrefWidth(360);
        content.setMaxHeight(480);
        content.setStyle("-fx-background-color: " + AppTheme.SURFACE + "; "
                + "-fx-border-color: " + AppTheme.BORDER + "; "
                + "-fx-border-width: 1; "
                + "-fx-border-radius: " + AppTheme.RADIUS_MD + "; "
                + "-fx-background-radius: " + AppTheme.RADIUS_MD + "; "
                + "-fx-effect: " + AppTheme.SHADOW_LG + ";");

        refresh();
        getContent().add(content);
    }

    /** Re-read notifications and rebuild the list. */
    public void refresh() {
        content.getChildren().clear();

        String username;
        try { username = UserSession.getInstance().getUsername(); }
        catch (Throwable t) { username = null; }

        content.getChildren().add(buildHeader(username));

        if (username == null || username.isBlank()) {
            content.getChildren().add(emptyLabel("Not signed in"));
            return;
        }

        List<UserNotification> notifications =
                UserNotificationService.get().getRecent(username, 30);

        if (notifications.isEmpty()) {
            content.getChildren().add(emptyLabel("No notifications. You're all caught up."));
            return;
        }

        VBox listBox = new VBox(0);
        for (UserNotification n : notifications) {
            listBox.getChildren().add(buildNotificationRow(n));
        }
        ScrollPane sp = new ScrollPane(listBox);
        sp.setFitToWidth(true);
        sp.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        sp.setStyle("-fx-background: transparent; -fx-background-color: transparent;");
        sp.setMaxHeight(400);
        content.getChildren().add(sp);

        // Mark-all-read footer
        Button markAllRead = new Button("Mark all as read");
        markAllRead.setGraphic(icon(FontAwesomeSolid.CHECK_DOUBLE, 10));
        StyleUtils.applyGhostButton(markAllRead);
        markAllRead.setOnAction(e -> {
            UserNotificationService.get().markAllRead(UserSession.getInstance().getUsername());
            refresh();
        });
        HBox footer = new HBox(markAllRead);
        footer.setAlignment(Pos.CENTER_RIGHT);
        footer.setPadding(new Insets(8, 10, 8, 10));
        footer.setStyle("-fx-border-color: " + AppTheme.BORDER + " transparent transparent transparent; "
                + "-fx-border-width: 1 0 0 0;");
        content.getChildren().add(footer);
    }

    private Node buildHeader(String username) {
        Label title = new Label("Notifications");
        title.setStyle("-fx-font-size: 13px; -fx-font-weight: 700; -fx-text-fill: " + AppTheme.TEXT_PRIMARY + ";");
        Label sub = new Label(username != null ? "for " + username : "");
        sub.setStyle("-fx-font-size: 10px; -fx-text-fill: " + AppTheme.TEXT_SECONDARY + ";");
        VBox titleBox = new VBox(1, title, sub);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        HBox header = new HBox(AppTheme.SPACING_SM, titleBox, spacer);
        header.setPadding(new Insets(10, 12, 10, 12));
        header.setAlignment(Pos.CENTER_LEFT);
        header.setStyle("-fx-background-color: " + AppTheme.BG_PRIMARY + "; "
                + "-fx-border-color: transparent transparent " + AppTheme.BORDER + " transparent; "
                + "-fx-border-width: 0 0 1 0;");
        return header;
    }

    private Node buildNotificationRow(UserNotification n) {
        HBox row = new HBox(AppTheme.SPACING_SM);
        row.setAlignment(Pos.TOP_LEFT);
        row.setPadding(new Insets(10, 12, 10, 12));
        row.setStyle("-fx-border-color: transparent transparent " + AppTheme.BORDER_LIGHT + " transparent; "
                + "-fx-border-width: 0 0 1 0; "
                + (n.isRead() ? "" : "-fx-background-color: " + AppTheme.PRIMARY_SUBTLE + ";"));

        // Severity icon
        FontIcon sevIcon = severityIcon(n.getSeverity(), n.getType());
        sevIcon.setIconSize(16);
        try { sevIcon.setIconColor(javafx.scene.paint.Color.web(severityColor(n.getSeverity()))); } catch (Exception ignored) {}

        VBox text = new VBox(2);
        HBox.setHgrow(text, Priority.ALWAYS);

        Label msg = new Label(n.getMessage() != null ? n.getMessage() : "");
        msg.setWrapText(true);
        msg.setStyle("-fx-font-size: 12px; -fx-font-weight: " + (n.isRead() ? "500" : "700") + "; "
                + "-fx-text-fill: " + AppTheme.TEXT_PRIMARY + ";");

        Label details = new Label(n.getDetails() != null ? n.getDetails() : "");
        details.setWrapText(true);
        details.setStyle("-fx-font-size: 10px; -fx-text-fill: " + AppTheme.TEXT_SECONDARY + ";");

        Label timeLabel = new Label(formatRelative(n.getTimestamp()));
        timeLabel.setStyle("-fx-font-size: 9px; -fx-text-fill: " + AppTheme.TEXT_TERTIARY + ";");

        text.getChildren().addAll(msg);
        if (n.getDetails() != null && !n.getDetails().isBlank()) {
            text.getChildren().add(details);
        }
        text.getChildren().add(timeLabel);

        row.getChildren().addAll(sevIcon, text);

        // Click row → mark this one read
        row.setOnMouseClicked(e -> {
            if (!n.isRead()) {
                UserNotificationService.get().markRead(UserSession.getInstance().getUsername(), n.getId());
                refresh();
            }
        });
        row.setStyle(row.getStyle() + "; -fx-cursor: hand;");

        return row;
    }

    private Label emptyLabel(String text) {
        Label l = new Label(text);
        l.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.TEXT_TERTIARY + "; "
                + "-fx-font-style: italic; -fx-padding: 40 12 40 12;");
        l.setMaxWidth(Double.MAX_VALUE);
        l.setAlignment(Pos.CENTER);
        return l;
    }

    private static FontIcon severityIcon(UserNotification.Severity severity, UserNotification.Type type) {
        if (type == UserNotification.Type.IMPERSONATION) return new FontIcon(FontAwesomeSolid.USER_SECRET);
        if (type == UserNotification.Type.SESSION_REVOKED) return new FontIcon(FontAwesomeSolid.SIGN_OUT_ALT);
        if (type == UserNotification.Type.PASSWORD_RESET) return new FontIcon(FontAwesomeSolid.KEY);
        if (type == UserNotification.Type.WORKSPACE_ACCESSED) return new FontIcon(FontAwesomeSolid.EYE);
        if (type == UserNotification.Type.ACCOUNT_ACTION) {
            return severity == UserNotification.Severity.CRITICAL
                    ? new FontIcon(FontAwesomeSolid.USER_SLASH)
                    : new FontIcon(FontAwesomeSolid.USER_CHECK);
        }
        return new FontIcon(FontAwesomeSolid.BELL);
    }

    private static String severityColor(UserNotification.Severity severity) {
        return switch (severity) {
            case CRITICAL -> AppTheme.DANGER;
            case WARNING -> AppTheme.WARNING_DARK;
            default -> AppTheme.PRIMARY;
        };
    }

    private static String formatRelative(Instant ts) {
        if (ts == null) return "";
        Duration d = Duration.between(ts, Instant.now());
        long sec = d.getSeconds();
        if (sec < 60) return "just now";
        if (sec < 3600) return (sec / 60) + "m ago";
        if (sec < 86400) return (sec / 3600) + "h ago";
        if (sec < 86400 * 7) return (sec / 86400) + "d ago";
        return TIME_FMT.format(ts);
    }

    private static FontIcon icon(FontAwesomeSolid type, int size) {
        FontIcon i = new FontIcon(type);
        i.setIconSize(size);
        return i;
    }
}
