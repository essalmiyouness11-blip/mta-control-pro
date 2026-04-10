package com.agency.mtacontrol.ui.components;

import javafx.animation.*;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.util.Duration;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import com.agency.mtacontrol.security.UserSession;
import com.agency.mtacontrol.ui.theme.AppTheme;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedList;
import java.util.List;
import java.util.Queue;

/**
 * Toast notification system for showing non-intrusive feedback messages.
 * Supports success, error, warning, and info notification types.
 * Professional IT theme with modern styling.
 */
public class ToastNotification {

    public enum Type {
        SUCCESS(AppTheme.SUCCESS, FontAwesomeSolid.CHECK_CIRCLE),
        ERROR(AppTheme.DANGER, FontAwesomeSolid.TIMES_CIRCLE),
        WARNING(AppTheme.WARNING, FontAwesomeSolid.EXCLAMATION_TRIANGLE),
        INFO(AppTheme.INFO, FontAwesomeSolid.INFO_CIRCLE);

        private final String color;
        private final FontAwesomeSolid icon;

        Type(String color, FontAwesomeSolid icon) {
            this.color = color;
            this.icon = icon;
        }

        public String getColor() {
            return color;
        }

        public FontAwesomeSolid getIcon() {
            return icon;
        }
    }

    private static StackPane toastContainer;
    private static VBox toastStack;
    private static final Queue<HBox> pendingToasts = new LinkedList<>();
    private static final int MAX_VISIBLE_TOASTS = 5;
    private static int visibleCount = 0;

    // Unread count as observable property
    private static final javafx.beans.property.IntegerProperty unreadCount = new javafx.beans.property.SimpleIntegerProperty(0);

    // Notification history
    private static final List<NotificationRecord> history = Collections.synchronizedList(new ArrayList<>());
    private static final int MAX_HISTORY = 100;

    public static class NotificationRecord {
        public final String message;
        public final Type type;
        public final LocalDateTime timestamp;
        private final String username; // Who was logged in when this notification was created

        NotificationRecord(String message, Type type) {
            this.message = message;
            this.type = type;
            this.timestamp = LocalDateTime.now();
            String user = null;
            try {
                UserSession session = UserSession.getInstance();
                if (session != null && session.isAuthenticated()) {
                    user = session.getUsername();
                }
            } catch (Exception e) { /* ignore */ }
            this.username = user;
        }

        public String getFormattedTime() {
            return timestamp.format(DateTimeFormatter.ofPattern("HH:mm:ss"));
        }

        public String getUsername() {
            return username;
        }
    }

    public static List<NotificationRecord> getHistory() {
        return Collections.unmodifiableList(new ArrayList<>(history));
    }

    public static List<NotificationRecord> getHistoryForCurrentUser() {
        String currentUser = null;
        try {
            UserSession session = UserSession.getInstance();
            if (session != null && session.isAuthenticated()) {
                currentUser = session.getUsername();
            }
        } catch (Exception e) { /* ignore */ }

        if (currentUser == null) return getHistory(); // No user = show all

        final String user = currentUser;
        synchronized (history) {
            return history.stream()
                .filter(r -> r.getUsername() == null || r.getUsername().equals(user))
                .toList();
        }
    }

    public static void clearHistory() {
        history.clear();
    }

    public static javafx.beans.property.ReadOnlyIntegerProperty unreadCountProperty() {
        return unreadCount;
    }

    public static int getUnreadCount() {
        return unreadCount.get();
    }

    public static void markAllRead() {
        unreadCount.set(0);
    }

    private static void recordNotification(String message, Type type) {
        history.add(0, new NotificationRecord(message, type));
        if (history.size() > MAX_HISTORY) {
            history.remove(history.size() - 1);
        }
    }

    /**
     * Initialize the toast system with the main container.
     * Must be called once when the application starts.
     */
    public static void initialize(StackPane mainContainer) {
        toastContainer = mainContainer;

        // Create toast stack positioned at top-right
        toastStack = new VBox(8);
        toastStack.getStyleClass().add("toast-stack");
        toastStack.setAlignment(Pos.TOP_RIGHT);
        toastStack.setPadding(new Insets(16));
        toastStack.setPickOnBounds(false);
        toastStack.setMouseTransparent(false);
        toastStack.setMaxWidth(400);
        toastStack.setMaxHeight(Region.USE_PREF_SIZE);

        // Position at top-right
        StackPane.setAlignment(toastStack, Pos.TOP_RIGHT);
        StackPane.setMargin(toastStack, new Insets(60, 16, 0, 0));

        mainContainer.getChildren().add(toastStack);
    }

    /**
     * Show a success toast notification.
     */
    public static void success(String message) {
        show(message, Type.SUCCESS, 4000);
    }

    /**
     * Show a success toast with custom duration.
     */
    public static void success(String message, int durationMs) {
        show(message, Type.SUCCESS, durationMs);
    }

    /**
     * Show an error toast notification.
     */
    public static void error(String message) {
        show(message, Type.ERROR, 6000);
    }

    /**
     * Show an error toast with custom duration.
     */
    public static void error(String message, int durationMs) {
        show(message, Type.ERROR, durationMs);
    }

    /**
     * Show a warning toast notification.
     */
    public static void warning(String message) {
        show(message, Type.WARNING, 5000);
    }

    /**
     * Show a warning toast with custom duration.
     */
    public static void warning(String message, int durationMs) {
        show(message, Type.WARNING, durationMs);
    }

    /**
     * Show an info toast notification.
     */
    public static void info(String message) {
        show(message, Type.INFO, 4000);
    }

    /**
     * Show an info toast with custom duration.
     */
    public static void info(String message, int durationMs) {
        show(message, Type.INFO, durationMs);
    }

    /**
     * Show a clickable info toast. Clicking the toast body runs the onClick action.
     */
    public static void info(String message, int durationMs, Runnable onClick) {
        show(message, Type.INFO, durationMs, onClick);
    }

    /**
     * Show a success toast with an undo action.
     */
    public static void successWithUndo(String message, Runnable undoAction) {
        showWithUndo(message, Type.SUCCESS, 8000, undoAction);
    }

    /**
     * Show a toast with an undo button.
     */
    public static void showWithUndo(String message, Type type, int durationMs, Runnable undoAction) {
        if (toastContainer == null || toastStack == null) {
            return;
        }

        Platform.runLater(() -> {
            HBox toast = createToastWithUndo(message, type, undoAction);

            if (visibleCount < MAX_VISIBLE_TOASTS) {
                showToast(toast, durationMs);
            } else {
                pendingToasts.offer(toast);
            }
        });
    }

    private static HBox createToastWithUndo(String message, Type type, Runnable undoAction) {
        HBox toast = createToast(message, type, null);

        // Insert undo button before the spacer (index 2)
        Label undoBtn = new Label("Undo");
        undoBtn.setStyle("-fx-font-size: 13px; -fx-font-weight: 700; -fx-text-fill: " + AppTheme.PRIMARY + "; " +
                "-fx-cursor: hand; -fx-padding: 4 8; -fx-background-radius: 4;");
        undoBtn.setOnMouseEntered(e -> undoBtn.setStyle("-fx-font-size: 13px; -fx-font-weight: 700; -fx-text-fill: " +
                AppTheme.PRIMARY_HOVER + "; -fx-cursor: hand; -fx-padding: 4 8; -fx-background-color: " +
                AppTheme.PRIMARY_SUBTLE + "; -fx-background-radius: 4;"));
        undoBtn.setOnMouseExited(e -> undoBtn.setStyle("-fx-font-size: 13px; -fx-font-weight: 700; -fx-text-fill: " +
                AppTheme.PRIMARY + "; -fx-cursor: hand; -fx-padding: 4 8; -fx-background-radius: 4;"));
        undoBtn.setOnMouseClicked(e -> {
            if (undoAction != null) undoAction.run();
            hideToast(toast);
        });

        // Insert after message label (index 1), before spacer
        toast.getChildren().add(2, undoBtn);
        return toast;
    }

    /**
     * Show a toast notification with specified type and duration.
     */
    public static void show(String message, Type type, int durationMs) {
        show(message, type, durationMs, null);
    }

    /**
     * Show a toast notification with specified type, duration, and optional click action.
     */
    public static void show(String message, Type type, int durationMs, Runnable onClick) {
        recordNotification(message, type);
        unreadCount.set(unreadCount.get() + 1);

        // Play subtle notification sound (honors user preference)
        try {
            com.agency.mtacontrol.service.NotificationSoundService.Variant variant = switch (type) {
                case SUCCESS -> com.agency.mtacontrol.service.NotificationSoundService.Variant.SUCCESS;
                case ERROR -> com.agency.mtacontrol.service.NotificationSoundService.Variant.ERROR;
                case WARNING -> com.agency.mtacontrol.service.NotificationSoundService.Variant.WARNING;
                case INFO -> com.agency.mtacontrol.service.NotificationSoundService.Variant.INFO;
            };
            com.agency.mtacontrol.service.NotificationSoundService.play(variant);
        } catch (Exception ignored) {}

        if (toastContainer == null || toastStack == null) {
            System.err.println("ToastNotification not initialized. Call initialize() first.");
            return;
        }

        Platform.runLater(() -> {
            HBox toast = createToast(message, type, onClick);

            if (visibleCount < MAX_VISIBLE_TOASTS) {
                showToast(toast, durationMs);
            } else {
                pendingToasts.offer(toast);
            }
        });
    }

    private static HBox createToast(String message, Type type, Runnable onClick) {
        HBox toast = new HBox(14);
        toast.setAlignment(Pos.CENTER_LEFT);
        toast.setPadding(new Insets(16, 20, 16, 20));
        toast.setMaxWidth(420);
        toast.setMinWidth(280);

        // Professional color palette from AppTheme
        String bgColor = type == Type.WARNING ? AppTheme.WARNING_BG :
                         type == Type.ERROR ? AppTheme.DANGER_BG :
                         type == Type.SUCCESS ? AppTheme.SUCCESS_BG : AppTheme.INFO_BG;
        String borderColor = type.getColor();
        String textColor = type == Type.WARNING ? AppTheme.WARNING_DARK :
                          type == Type.ERROR ? AppTheme.DANGER_DARK :
                          type == Type.SUCCESS ? AppTheme.SUCCESS_DARK : AppTheme.PRIMARY_HOVER;

        toast.setStyle(
            "-fx-background-color: " + bgColor + ";" +
            "-fx-background-radius: 12;" +
            "-fx-border-color: " + borderColor + ";" +
            "-fx-border-width: 0 0 0 4;" +
            "-fx-border-radius: 12;" +
            "-fx-effect: dropshadow(gaussian, rgba(15,23,42,0.12), 16, 0, 0, 6);"
        );

        // Icon with background circle
        FontIcon icon = new FontIcon(type.getIcon());
        icon.setIconSize(20);
        icon.setIconColor(Color.web(type.getColor()));

        // Message with improved typography
        Label messageLabel = new Label(message);
        messageLabel.setWrapText(true);
        messageLabel.setMaxWidth(320);
        messageLabel.setStyle("-fx-text-fill: " + textColor + "; -fx-font-size: 14px; -fx-font-weight: 500;");

        // Close button
        FontIcon closeIcon = new FontIcon(FontAwesomeSolid.TIMES);
        closeIcon.setIconSize(14);
        closeIcon.setIconColor(Color.web(AppTheme.NEUTRAL_LIGHT));

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        StackPane closeBtn = new StackPane(closeIcon);
        closeBtn.setPadding(new Insets(6));
        closeBtn.setStyle("-fx-cursor: hand; -fx-background-radius: 6;");
        closeBtn.setOnMouseEntered(e -> {
            closeIcon.setIconColor(Color.web(AppTheme.NEUTRAL_DARK));
            closeBtn.setStyle("-fx-cursor: hand; -fx-background-radius: 6; -fx-background-color: rgba(0,0,0,0.05);");
        });
        closeBtn.setOnMouseExited(e -> {
            closeIcon.setIconColor(Color.web(AppTheme.NEUTRAL_LIGHT));
            closeBtn.setStyle("-fx-cursor: hand; -fx-background-radius: 6;");
        });
        closeBtn.setOnMouseClicked(e -> hideToast(toast));

        toast.getChildren().addAll(icon, messageLabel, spacer, closeBtn);

        // Make toast body clickable if onClick is provided
        if (onClick != null) {
            toast.setStyle(toast.getStyle() + "-fx-cursor: hand;");
            toast.setOnMouseClicked(e -> {
                // Don't trigger if the close button was clicked
                if (e.getTarget() != closeIcon && e.getTarget() != closeBtn) {
                    onClick.run();
                    hideToast(toast);
                }
            });
        }

        // Initially transparent for fade-in
        toast.setOpacity(0);
        toast.setTranslateX(50);

        return toast;
    }

    private static void showToast(HBox toast, int durationMs) {
        visibleCount++;
        toastStack.getChildren().add(0, toast);

        // Slide in and fade in animation
        TranslateTransition slideIn = new TranslateTransition(Duration.millis(200), toast);
        slideIn.setFromX(50);
        slideIn.setToX(0);

        FadeTransition fadeIn = new FadeTransition(Duration.millis(200), toast);
        fadeIn.setFromValue(0);
        fadeIn.setToValue(1);

        ParallelTransition showAnimation = new ParallelTransition(slideIn, fadeIn);
        showAnimation.play();

        // Auto-hide after duration
        PauseTransition pause = new PauseTransition(Duration.millis(durationMs));
        pause.setOnFinished(e -> hideToast(toast));
        pause.play();
    }

    private static void hideToast(HBox toast) {
        if (!toastStack.getChildren().contains(toast)) {
            return;
        }

        // Slide out and fade out animation
        TranslateTransition slideOut = new TranslateTransition(Duration.millis(200), toast);
        slideOut.setToX(50);

        FadeTransition fadeOut = new FadeTransition(Duration.millis(200), toast);
        fadeOut.setToValue(0);

        ParallelTransition hideAnimation = new ParallelTransition(slideOut, fadeOut);
        hideAnimation.setOnFinished(e -> {
            toastStack.getChildren().remove(toast);
            visibleCount--;

            // Show next pending toast if any
            if (!pendingToasts.isEmpty() && visibleCount < MAX_VISIBLE_TOASTS) {
                HBox nextToast = pendingToasts.poll();
                if (nextToast != null) {
                    showToast(nextToast, 4000);
                }
            }
        });
        hideAnimation.play();
    }

    /**
     * Clear all visible toasts.
     */
    public static void clearAll() {
        if (toastStack != null) {
            Platform.runLater(() -> {
                toastStack.getChildren().clear();
                pendingToasts.clear();
                visibleCount = 0;
            });
        }
    }
}
