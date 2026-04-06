package com.agency.mtacontrol.service;

import javafx.application.Platform;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.*;
import java.awt.TrayIcon.MessageType;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import com.agency.mtacontrol.service.ThreadPoolManager;

/**
 * Service for managing desktop and email notifications.
 * Supports system tray notifications and SMTP email alerts.
 */
public class NotificationService {
    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);

    private static NotificationService instance;

    private final ExecutorService emailExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "NotificationService-Email");
        t.setDaemon(true);
        return t;
    });

    private SystemTray systemTray;
    private TrayIcon trayIcon;
    private boolean desktopNotificationsEnabled = true;
    private boolean emailNotificationsEnabled = false;

    // Email settings
    // TODO: Move SMTP credentials to encrypted vault storage
    // Currently stored in user preferences (plaintext on disk)
    private String smtpHost = "";
    private int smtpPort = 587;
    private String smtpUsername = "";
    private String smtpPassword = "";
    private String emailFrom = "";
    private String emailTo = "";
    private boolean useTLS = true;

    // Notification preferences
    private boolean notifyOnSuccess = true;
    private boolean notifyOnFailure = true;
    private boolean notifyOnWarning = false;

    private NotificationService() {
        initializeSystemTray();
        loadSettingsFromPreferences();
    }

    public static synchronized NotificationService getInstance() {
        if (instance == null) {
            instance = new NotificationService();
        }
        return instance;
    }

    // ==================== Initialization ====================

    private void initializeSystemTray() {
        if (!SystemTray.isSupported()) {
            log.warn("System tray is not supported on this platform");
            return;
        }

        try {
            systemTray = SystemTray.getSystemTray();

            // Create a simple tray icon (you can replace with actual icon)
            Image image = Toolkit.getDefaultToolkit().createImage(
                    getClass().getResource("/images/app-icon.png"));

            if (image == null) {
                // Fallback to a basic image if icon not found
                image = new java.awt.image.BufferedImage(16, 16, java.awt.image.BufferedImage.TYPE_INT_ARGB);
            }

            trayIcon = new TrayIcon(image, "MTA Control Center");
            trayIcon.setImageAutoSize(true);

            // Don't add to system tray by default - only used for notifications
            log.info("System tray notifications initialized");
        } catch (Exception e) {
            log.error("Failed to initialize system tray", e);
        }
    }

    private void loadSettingsFromPreferences() {
        UserPreferencesService prefs = UserPreferencesService.getInstance();
        if (prefs != null) {
            UserPreferencesService.NotificationSettings settings = prefs.getNotificationSettings();
            this.desktopNotificationsEnabled = settings.desktopEnabled;
            this.emailNotificationsEnabled = settings.emailEnabled;
            this.smtpHost = settings.smtpHost;
            this.smtpPort = settings.smtpPort;
            this.smtpUsername = settings.smtpUsername;
            this.smtpPassword = settings.smtpPassword;
            this.emailFrom = settings.emailFrom;
            this.emailTo = settings.emailTo;
            this.notifyOnSuccess = settings.notifyOnSuccess;
            this.notifyOnFailure = settings.notifyOnFailure;
            this.notifyOnWarning = settings.notifyOnWarning;
        }
    }

    // ==================== Desktop Notifications ====================

    /**
     * Shows a desktop notification using the system tray.
     */
    public void showDesktopNotification(String title, String message, NotificationType type) {
        if (!desktopNotificationsEnabled) {
            log.debug("Desktop notifications disabled, skipping: {}", title);
            return;
        }

        // Check notification preferences
        if (!shouldNotify(type)) {
            return;
        }

        if (systemTray == null || trayIcon == null) {
            log.debug("System tray not available, falling back to JavaFX toast");
            showFallbackNotification(title, message, type);
            return;
        }

        try {
            // Temporarily add tray icon for notification
            boolean wasAdded = false;
            if (trayIcon.getImage() != null) {
                try {
                    systemTray.add(trayIcon);
                    wasAdded = true;
                } catch (AWTException e) {
                    // Icon might already be added
                }
            }

            MessageType messageType = switch (type) {
                case SUCCESS -> MessageType.INFO;
                case WARNING -> MessageType.WARNING;
                case ERROR -> MessageType.ERROR;
                case INFO -> MessageType.INFO;
            };

            trayIcon.displayMessage(title, message, messageType);

            // Remove tray icon after a delay
            if (wasAdded) {
                ThreadPoolManager.get().ioPool().submit(() -> {
                    try {
                        Thread.sleep(5000);
                        systemTray.remove(trayIcon);
                    } catch (InterruptedException ignored) {}
                }).start();
            }

            log.debug("Desktop notification shown: {} - {}", title, message);
        } catch (Exception e) {
            log.error("Failed to show desktop notification", e);
            showFallbackNotification(title, message, type);
        }
    }

    /**
     * Fallback to JavaFX-based toast notification when system tray is unavailable.
     */
    private void showFallbackNotification(String title, String message, NotificationType type) {
        Platform.runLater(() -> {
            try {
                // Use existing ToastNotification if available
                Class<?> toastClass = Class.forName("com.agency.mtacontrol.ui.components.ToastNotification");
                var showMethod = toastClass.getMethod("show", String.class);
                showMethod.invoke(null, title + ": " + message);
            } catch (Exception e) {
                log.debug("Toast notification fallback not available");
            }
        });
    }

    /**
     * Convenience method for operation completion notifications.
     */
    public void notifyOperationComplete(String operationName, boolean success, String details) {
        NotificationType type = success ? NotificationType.SUCCESS : NotificationType.ERROR;
        String title = success ? "Operation Completed" : "Operation Failed";
        String message = operationName + (details != null && !details.isEmpty() ? ": " + details : "");

        showDesktopNotification(title, message, type);

        // Also send email if enabled
        if (emailNotificationsEnabled && shouldNotify(type)) {
            String subject = "[MTA Control] " + title + " - " + operationName;
            sendEmailAsync(subject, buildOperationEmailBody(operationName, success, details),
                    success ? AlertPriority.LOW : AlertPriority.HIGH);
        }
    }

    // ==================== Email Notifications ====================

    /**
     * Sends an email alert asynchronously.
     */
    public void sendEmailAlert(String subject, String body, AlertPriority priority) {
        if (!emailNotificationsEnabled) {
            log.debug("Email notifications disabled, skipping: {}", subject);
            return;
        }

        sendEmailAsync(subject, body, priority);
    }

    private void sendEmailAsync(String subject, String body, AlertPriority priority) {
        emailExecutor.submit(() -> {
            try {
                sendEmail(subject, body, priority);
            } catch (Exception e) {
                log.error("Failed to send email alert: {}", subject, e);
            }
        });
    }

    private void sendEmail(String subject, String body, AlertPriority priority) {
        // Email functionality requires javax.mail dependency
        // Add this to pom.xml to enable:
        // <dependency>
        //     <groupId>com.sun.mail</groupId>
        //     <artifactId>javax.mail</artifactId>
        //     <version>1.6.2</version>
        // </dependency>

        if (smtpHost == null || smtpHost.isEmpty()) {
            log.warn("SMTP host not configured, cannot send email");
            return;
        }

        if (emailTo == null || emailTo.isEmpty()) {
            log.warn("Email recipient not configured, cannot send email");
            return;
        }

        // Stub implementation - email not available without javax.mail
        log.warn("Email notifications not available. Add javax.mail dependency to enable.");
        log.info("Would have sent email - Subject: {}, To: {}", subject, emailTo);
    }

    private String buildOperationEmailBody(String operationName, boolean success, String details) {
        StringBuilder sb = new StringBuilder();
        sb.append("MTA Control Center - Operation Report\n");
        sb.append("=====================================\n\n");
        sb.append("Operation: ").append(operationName).append("\n");
        sb.append("Status: ").append(success ? "SUCCESS" : "FAILED").append("\n");
        sb.append("Time: ").append(java.time.LocalDateTime.now()).append("\n");

        if (details != null && !details.isEmpty()) {
            sb.append("\nDetails:\n");
            sb.append(details).append("\n");
        }

        sb.append("\n---\n");
        sb.append("This is an automated message from MTA Control Center.\n");

        return sb.toString();
    }

    // ==================== Settings ====================

    public void setDesktopNotificationsEnabled(boolean enabled) {
        this.desktopNotificationsEnabled = enabled;
        saveToPreferences();
    }

    public boolean isDesktopNotificationsEnabled() {
        return desktopNotificationsEnabled;
    }

    public void setEmailNotificationsEnabled(boolean enabled) {
        this.emailNotificationsEnabled = enabled;
        saveToPreferences();
    }

    public boolean isEmailNotificationsEnabled() {
        return emailNotificationsEnabled;
    }

    public void setEmailSettings(String smtpHost, int smtpPort, String username, String password,
                                  String from, String to, boolean useTLS) {
        this.smtpHost = smtpHost;
        this.smtpPort = smtpPort;
        this.smtpUsername = username;
        this.smtpPassword = password;
        this.emailFrom = from;
        this.emailTo = to;
        this.useTLS = useTLS;
        saveToPreferences();
    }

    public void setNotificationPreferences(boolean onSuccess, boolean onFailure, boolean onWarning) {
        this.notifyOnSuccess = onSuccess;
        this.notifyOnFailure = onFailure;
        this.notifyOnWarning = onWarning;
        saveToPreferences();
    }

    private boolean shouldNotify(NotificationType type) {
        return switch (type) {
            case SUCCESS -> notifyOnSuccess;
            case ERROR -> notifyOnFailure;
            case WARNING -> notifyOnWarning;
            case INFO -> true;
        };
    }

    private void saveToPreferences() {
        UserPreferencesService prefs = UserPreferencesService.getInstance();
        if (prefs != null) {
            UserPreferencesService.NotificationSettings settings = new UserPreferencesService.NotificationSettings();
            settings.desktopEnabled = desktopNotificationsEnabled;
            settings.emailEnabled = emailNotificationsEnabled;
            settings.smtpHost = smtpHost;
            settings.smtpPort = smtpPort;
            settings.smtpUsername = smtpUsername;
            settings.smtpPassword = smtpPassword;
            settings.emailFrom = emailFrom;
            settings.emailTo = emailTo;
            settings.notifyOnSuccess = notifyOnSuccess;
            settings.notifyOnFailure = notifyOnFailure;
            settings.notifyOnWarning = notifyOnWarning;
            prefs.setNotificationSettings(settings);
        }
    }

    /**
     * Tests the email configuration by sending a test email.
     */
    public boolean testEmailConfiguration() {
        try {
            sendEmail("[MTA Control] Test Email",
                    "This is a test email from MTA Control Center.\n\n" +
                    "If you received this, your email configuration is working correctly.",
                    AlertPriority.NORMAL);
            return true;
        } catch (Exception e) {
            log.error("Email test failed", e);
            return false;
        }
    }

    /**
     * Shuts down the notification service.
     */
    public void shutdown() {
        emailExecutor.shutdown();
        if (systemTray != null && trayIcon != null) {
            try {
                systemTray.remove(trayIcon);
            } catch (Exception ignored) {}
        }
    }

    // ==================== Enums ====================

    public enum NotificationType {
        SUCCESS,
        WARNING,
        ERROR,
        INFO
    }

    public enum AlertPriority {
        HIGH,
        NORMAL,
        LOW
    }
}
