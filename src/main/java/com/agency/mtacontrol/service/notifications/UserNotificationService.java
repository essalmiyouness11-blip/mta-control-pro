package com.agency.mtacontrol.service.notifications;

import com.agency.mtacontrol.model.UserNotification;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;

/**
 * Service for writing and reading per-user notifications. Each user has their
 * own append-only JSONL file at {@code notifications/<username>.jsonl} so
 * their inbox is isolated and cheap to read on login.
 *
 * <p>API pattern mirrors {@link com.agency.mtacontrol.security.AuditLogger}
 * and {@link com.agency.mtacontrol.service.diagnostics.IssueTracker}.
 *
 * <p>Called by:
 * <ul>
 *   <li>Admin actions in the Team Dashboard (suspend/reactivate, reset
 *       password, view workspace, force-logout) → writes to the <em>target</em>
 *       user's inbox, so they see admin actions when they log in.</li>
 *   <li>Impersonation start/end → writes to the impersonated user's inbox.</li>
 * </ul>
 *
 * <p>Thread-safe: uses synchronized file append; reads are stateless and
 * return fresh lists each call.
 */
public final class UserNotificationService {

    private static final Logger log = LoggerFactory.getLogger(UserNotificationService.class);

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);

    /** Hard cap on persisted notifications per user — auto-truncated. */
    public static final int MAX_PER_USER = 500;

    private static UserNotificationService INSTANCE;

    private final Path baseDirectory;

    private UserNotificationService(Path dataDirectory) {
        this.baseDirectory = dataDirectory.resolve("notifications");
        try {
            Files.createDirectories(baseDirectory);
        } catch (Exception e) {
            log.warn("Could not create notifications dir: {}", e.getMessage());
        }
    }

    /** Initialize the singleton — call once at app startup with the app data dir. */
    public static synchronized UserNotificationService initialize(Path dataDirectory) {
        if (INSTANCE == null) {
            INSTANCE = new UserNotificationService(dataDirectory);
        }
        return INSTANCE;
    }

    public static UserNotificationService get() {
        if (INSTANCE == null) {
            // Lazy fallback for test scenarios. Uses user.home to avoid NPE.
            Path fallback = Path.of(System.getProperty("user.home"),
                    ".config", "mta-control-center-preview");
            INSTANCE = new UserNotificationService(fallback);
        }
        return INSTANCE;
    }

    // ──────────────── Write ────────────────

    /**
     * Append a notification to the target user's inbox. Safe to call from any
     * thread. Fire-and-forget: errors are logged but don't propagate.
     */
    public synchronized void notify(UserNotification notification) {
        if (notification == null || notification.getSubject() == null
                || notification.getSubject().isBlank()) return;
        try {
            Path path = pathFor(notification.getSubject());
            Files.createDirectories(path.getParent());
            String line = MAPPER.writeValueAsString(notification);
            Files.writeString(path, line + System.lineSeparator(),
                    StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.APPEND);
            try {
                Files.setPosixFilePermissions(path, java.util.EnumSet.of(
                        java.nio.file.attribute.PosixFilePermission.OWNER_READ,
                        java.nio.file.attribute.PosixFilePermission.OWNER_WRITE));
            } catch (UnsupportedOperationException ignored) { /* Windows */ }

            // Opportunistic truncation if file grew too large
            if (Files.size(path) > 200_000L) maybeRotate(path);
        } catch (Exception e) {
            log.warn("Failed to write notification for '{}': {}",
                    notification.getSubject(), e.getMessage());
        }
    }

    /** Convenience builder for the common single-call pattern. */
    public void notify(UserNotification.Type type, UserNotification.Severity severity,
                        String subject, String actor, String message, String details) {
        notify(new UserNotification(type, severity, subject, actor, message, details));
    }

    // ──────────────── Read ────────────────

    /** All notifications for a user, oldest first. */
    public List<UserNotification> getAll(String username) {
        if (username == null) return List.of();
        Path path = pathFor(username);
        if (!Files.exists(path)) return List.of();
        List<UserNotification> result = new ArrayList<>();
        try (BufferedReader br = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            String line;
            while ((line = br.readLine()) != null) {
                if (line.isBlank()) continue;
                try {
                    result.add(MAPPER.readValue(line, UserNotification.class));
                } catch (Exception ignored) {}
            }
        } catch (Exception e) {
            log.warn("Failed to read notifications for '{}': {}", username, e.getMessage());
        }
        return result;
    }

    /**
     * Recent N, newest first. Uses a bounded line buffer so only the tail of
     * the file is parsed — if MAX_PER_USER is 500 but the UI only asks for
     * the last 20, we never allocate 500 UserNotification objects.
     */
    public List<UserNotification> getRecent(String username, int limit) {
        if (username == null || limit <= 0) return List.of();
        Path path = pathFor(username);
        if (!Files.exists(path)) return List.of();
        java.util.ArrayDeque<String> tail = new java.util.ArrayDeque<>(limit);
        try (BufferedReader br = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            String line;
            while ((line = br.readLine()) != null) {
                if (line.isBlank()) continue;
                if (tail.size() == limit) tail.pollFirst();
                tail.offerLast(line);
            }
        } catch (Exception e) {
            log.warn("Failed to tail-read notifications for '{}': {}", username, e.getMessage());
            return List.of();
        }
        List<UserNotification> result = new ArrayList<>(tail.size());
        for (String line : tail) {
            try { result.add(MAPPER.readValue(line, UserNotification.class)); }
            catch (Exception ignored) {}
        }
        java.util.Collections.reverse(result);
        return result;
    }

    public long countUnread(String username) {
        return getAll(username).stream().filter(n -> !n.isRead()).count();
    }

    // ──────────────── Mark read ────────────────

    /** Mark all of a user's notifications as read. Rewrites the file atomically. */
    public synchronized void markAllRead(String username) {
        if (username == null) return;
        Path path = pathFor(username);
        if (!Files.exists(path)) return;
        try {
            List<UserNotification> all = getAll(username);
            boolean anyUnread = all.stream().anyMatch(n -> !n.isRead());
            if (!anyUnread) return;
            for (UserNotification n : all) n.setRead(true);
            writeAll(path, all);
        } catch (Exception e) {
            log.warn("Failed to mark notifications read for '{}': {}", username, e.getMessage());
        }
    }

    public synchronized void markRead(String username, String notificationId) {
        if (username == null || notificationId == null) return;
        Path path = pathFor(username);
        if (!Files.exists(path)) return;
        try {
            List<UserNotification> all = getAll(username);
            boolean changed = false;
            for (UserNotification n : all) {
                if (notificationId.equals(n.getId()) && !n.isRead()) {
                    n.setRead(true);
                    changed = true;
                }
            }
            if (changed) writeAll(path, all);
        } catch (Exception e) {
            log.warn("Failed to mark notification read: {}", e.getMessage());
        }
    }

    // ──────────────── Internals ────────────────

    private Path pathFor(String username) {
        String safe = safeUsername(username);
        return baseDirectory.resolve(safe + ".jsonl");
    }

    private static String safeUsername(String username) {
        if (username == null || username.isBlank()) return "_";
        String cleaned = username.replaceAll("[^A-Za-z0-9._-]", "_");
        while (cleaned.contains("..")) cleaned = cleaned.replace("..", "__");
        return cleaned;
    }

    private void writeAll(Path path, List<UserNotification> notifications) throws Exception {
        Path tmp = path.resolveSibling(path.getFileName() + ".tmp");
        try (BufferedWriter bw = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
            for (UserNotification n : notifications) {
                bw.write(MAPPER.writeValueAsString(n));
                bw.newLine();
            }
        }
        Files.move(tmp, path, java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                java.nio.file.StandardCopyOption.ATOMIC_MOVE);
    }

    private void maybeRotate(Path path) {
        try {
            List<String> lines = Files.readAllLines(path, StandardCharsets.UTF_8);
            if (lines.size() > MAX_PER_USER) {
                List<String> tail = lines.subList(lines.size() - MAX_PER_USER, lines.size());
                Path tmp = path.resolveSibling(path.getFileName() + ".tmp");
                try (BufferedWriter bw = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
                    for (String l : tail) { bw.write(l); bw.newLine(); }
                }
                Files.move(tmp, path, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (Exception ignored) {}
    }

    public Path getBaseDirectory() { return baseDirectory; }
}
