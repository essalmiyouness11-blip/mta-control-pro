package com.agency.mtacontrol.ui.components.notifications;

import com.agency.mtacontrol.security.UserSession;
import com.agency.mtacontrol.service.notifications.UserNotificationService;
import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.IntegerProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

/**
 * One-time "you have N unread notifications" banner shown right after login.
 * Dismissable; re-appears only on next login (not every time the screen
 * refreshes). Mounts at the top of the main window, right below the
 * {@code ImpersonationBanner}, so a user sees prominent admin-action signals
 * without having to open the bell dropdown.
 *
 * <p>State is per-session: once dismissed (or once all notifications marked
 * read), {@link #shouldShow()} returns false until a new login starts.
 */
public class UnreadNotificationBanner extends HBox {

    /** Session-scoped dismiss flag — reset on new session start. */
    private static final BooleanProperty dismissedThisSession = new SimpleBooleanProperty(false);
    /** Visible unread count for this session (captured at login). */
    private static final IntegerProperty sessionUnread = new SimpleIntegerProperty(0);

    public UnreadNotificationBanner() {
        setAlignment(Pos.CENTER_LEFT);
        setPadding(new Insets(8, 16, 8, 16));
        setStyle("-fx-background-color: " + AppTheme.INFO_BG + "; "
                + "-fx-border-color: " + AppTheme.PRIMARY + "; "
                + "-fx-border-width: 0 0 2 0;");

        FontIcon icon = new FontIcon(FontAwesomeSolid.BELL);
        icon.setIconSize(16);
        try { icon.setIconColor(javafx.scene.paint.Color.web(AppTheme.PRIMARY_HOVER)); } catch (Exception ignored) {}

        Label message = new Label();
        message.setStyle("-fx-font-size: 12px; -fx-font-weight: 700; -fx-text-fill: " + AppTheme.PRIMARY_HOVER + ";");
        message.textProperty().bind(javafx.beans.binding.Bindings.createStringBinding(() -> {
            int n = sessionUnread.get();
            if (n <= 0) return "";
            if (n == 1) return "You have 1 unread notification about your account.";
            return "You have " + n + " unread notifications about your account.";
        }, sessionUnread));

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button viewBtn = new Button("View notifications");
        FontIcon viewIcon = new FontIcon(FontAwesomeSolid.ARROW_RIGHT);
        viewIcon.setIconSize(10);
        viewBtn.setGraphic(viewIcon);
        viewBtn.setContentDisplay(javafx.scene.control.ContentDisplay.RIGHT);
        viewBtn.setStyle("-fx-background-color: " + AppTheme.PRIMARY + "; -fx-text-fill: white; "
                + "-fx-font-size: 11px; -fx-font-weight: 700; -fx-padding: 4 10; "
                + "-fx-background-radius: 4; -fx-cursor: hand;");
        viewBtn.setOnAction(e -> {
            // Just dismiss the banner — clicking the bell is the canonical path.
            // This button communicates "there's something to see" and lets the
            // user decide when to open it.
            dismissedThisSession.set(true);
        });

        Button dismissBtn = new Button();
        FontIcon closeIcon = new FontIcon(FontAwesomeSolid.TIMES);
        closeIcon.setIconSize(11);
        dismissBtn.setGraphic(closeIcon);
        dismissBtn.setStyle("-fx-background-color: transparent; -fx-cursor: hand; -fx-padding: 4;");
        dismissBtn.setTooltip(new javafx.scene.control.Tooltip("Dismiss — you can still view them via the bell icon"));
        dismissBtn.setOnAction(e -> dismissedThisSession.set(true));

        getChildren().addAll(icon, message, spacer, viewBtn, dismissBtn);

        // Bind visibility to: (session has unread > 0) AND (not yet dismissed)
        visibleProperty().bind(sessionUnread.greaterThan(0).and(dismissedThisSession.not()));
        managedProperty().bind(visibleProperty());
    }

    /**
     * Call this right after login to capture the current unread count into
     * the session-scoped banner state. If {@code unreadCount &gt; 0}, the
     * banner becomes visible until dismissed.
     */
    public static void refreshForCurrentSession() {
        try {
            String user = UserSession.getInstance().getUsername();
            if (user == null || user.isBlank()) {
                sessionUnread.set(0);
                return;
            }
            long n = UserNotificationService.get().countUnread(user);
            sessionUnread.set((int) n);
            dismissedThisSession.set(false);
        } catch (Throwable t) {
            sessionUnread.set(0);
        }
    }

    /** Mark the banner dismissed for this session. */
    public static void dismiss() { dismissedThisSession.set(true); }

    /** Reset session state — call on logout so next login re-evaluates. */
    public static void resetSessionState() {
        sessionUnread.set(0);
        dismissedThisSession.set(false);
    }

    public static boolean shouldShow() {
        return sessionUnread.get() > 0 && !dismissedThisSession.get();
    }
}
