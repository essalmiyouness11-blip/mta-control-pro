package com.agency.mtacontrol.service.notifications;

import com.agency.mtacontrol.model.UserNotification;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class UserNotificationServiceTest {

    /** Reset the singleton before each test so @TempDir can re-seed a fresh instance. */
    private UserNotificationService freshInstance(Path tmp) throws Exception {
        Field instanceField = UserNotificationService.class.getDeclaredField("INSTANCE");
        instanceField.setAccessible(true);
        instanceField.set(null, null);
        return UserNotificationService.initialize(tmp);
    }

    @Test
    void notifyWritesFile(@TempDir Path tmp) throws Exception {
        UserNotificationService svc = freshInstance(tmp);
        svc.notify(UserNotification.Type.ACCOUNT_ACTION, UserNotification.Severity.WARNING,
                "alice", "admin", "Your account changed", "Details here");

        Path file = tmp.resolve("notifications").resolve("alice.jsonl");
        assertTrue(Files.exists(file), "Notification file should be created");
        assertTrue(Files.size(file) > 0, "File should have content");
    }

    @Test
    void getAllReturnsWrittenNotifications(@TempDir Path tmp) throws Exception {
        UserNotificationService svc = freshInstance(tmp);
        svc.notify(UserNotification.Type.PASSWORD_RESET, UserNotification.Severity.WARNING,
                "alice", "admin", "Password reset", null);
        svc.notify(UserNotification.Type.ACCOUNT_ACTION, UserNotification.Severity.INFO,
                "alice", "admin", "Reactivated", null);

        List<UserNotification> all = svc.getAll("alice");
        assertEquals(2, all.size());
        assertEquals("alice", all.get(0).getSubject());
    }

    @Test
    void getAllReturnsEmptyForUnknownUser(@TempDir Path tmp) throws Exception {
        UserNotificationService svc = freshInstance(tmp);
        assertTrue(svc.getAll("nobody").isEmpty());
    }

    @Test
    void countUnreadCountsCorrectly(@TempDir Path tmp) throws Exception {
        UserNotificationService svc = freshInstance(tmp);
        svc.notify(UserNotification.Type.ACCOUNT_ACTION, UserNotification.Severity.INFO,
                "bob", "admin", "msg1", null);
        svc.notify(UserNotification.Type.ACCOUNT_ACTION, UserNotification.Severity.INFO,
                "bob", "admin", "msg2", null);

        assertEquals(2, svc.countUnread("bob"));
    }

    @Test
    void markAllReadClearsUnreadCount(@TempDir Path tmp) throws Exception {
        UserNotificationService svc = freshInstance(tmp);
        svc.notify(UserNotification.Type.ACCOUNT_ACTION, UserNotification.Severity.INFO,
                "carol", "admin", "msg", null);
        assertEquals(1, svc.countUnread("carol"));

        svc.markAllRead("carol");
        assertEquals(0, svc.countUnread("carol"));
        assertEquals(1, svc.getAll("carol").size(),
                "Entries should remain, just marked read");
    }

    @Test
    void markReadTargetsSpecificNotification(@TempDir Path tmp) throws Exception {
        UserNotificationService svc = freshInstance(tmp);
        svc.notify(UserNotification.Type.ACCOUNT_ACTION, UserNotification.Severity.INFO,
                "dave", "admin", "one", null);
        svc.notify(UserNotification.Type.ACCOUNT_ACTION, UserNotification.Severity.INFO,
                "dave", "admin", "two", null);

        List<UserNotification> all = svc.getAll("dave");
        String firstId = all.get(0).getId();
        svc.markRead("dave", firstId);

        assertEquals(1, svc.countUnread("dave"));
    }

    @Test
    void notifyRejectsNullOrBlankSubject(@TempDir Path tmp) throws Exception {
        UserNotificationService svc = freshInstance(tmp);
        svc.notify(UserNotification.Type.OTHER, UserNotification.Severity.INFO,
                null, "admin", "msg", null);
        svc.notify(UserNotification.Type.OTHER, UserNotification.Severity.INFO,
                "", "admin", "msg", null);

        // Neither should produce any files
        Path dir = tmp.resolve("notifications");
        try (var stream = Files.list(dir)) {
            assertEquals(0, stream.count(),
                    "Null/blank subject should result in no file written");
        }
    }

    @Test
    void pathSanitizationPreventsTraversal(@TempDir Path tmp) throws Exception {
        UserNotificationService svc = freshInstance(tmp);
        svc.notify(UserNotification.Type.OTHER, UserNotification.Severity.INFO,
                "../../etc/passwd", "admin", "msg", null);

        // File should stay inside notifications/ and ../ should be sanitized
        Path notifDir = tmp.resolve("notifications");
        try (var stream = Files.list(notifDir)) {
            List<Path> files = stream.toList();
            assertEquals(1, files.size());
            assertFalse(files.get(0).getFileName().toString().contains(".."));
        }
    }

    @Test
    void getRecentReturnsNewestFirst(@TempDir Path tmp) throws Exception {
        UserNotificationService svc = freshInstance(tmp);
        svc.notify(UserNotification.Type.ACCOUNT_ACTION, UserNotification.Severity.INFO,
                "eve", "admin", "first", null);
        Thread.sleep(10);
        svc.notify(UserNotification.Type.ACCOUNT_ACTION, UserNotification.Severity.INFO,
                "eve", "admin", "second", null);

        List<UserNotification> recent = svc.getRecent("eve", 10);
        assertEquals("second", recent.get(0).getMessage());
        assertEquals("first", recent.get(1).getMessage());
    }
}
