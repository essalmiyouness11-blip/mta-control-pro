package com.agency.mtacontrol.service.notifications;

import com.agency.mtacontrol.model.UserNotification;
import com.agency.mtacontrol.security.LicenseManager;
import com.agency.mtacontrol.security.UserSession;
import com.agency.mtacontrol.service.sync.S3SyncService;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Cross-machine sync for per-user notifications. Mirrors the audit sync
 * pattern from {@link com.agency.mtacontrol.security.CrossMachineAuditSync}
 * so that when admin Alice on machine 1 writes a notification for Bob,
 * Bob's app on machine 2 sees it within the pull cadence.
 *
 * <p>Two loops:
 * <ul>
 *   <li><b>Push</b> — every 90s, upload all locally-written notifications
 *       to S3 keyed by subject user + this machine's ID. Other machines
 *       pull and merge.</li>
 *   <li><b>Pull</b> — every 60s, fetch all notifications addressed to the
 *       currently logged-in user from every remote machine. Dedupe by
 *       notification ID, merge into local inbox.</li>
 * </ul>
 *
 * <p>Degrades gracefully: if no S3 configured, all operations are no-ops.
 */
public final class CrossMachineNotificationSync {

    private static final Logger log = LoggerFactory.getLogger(CrossMachineNotificationSync.class);

    public static final long PUSH_INTERVAL_SECONDS = 90;
    public static final long PULL_INTERVAL_SECONDS = 60;

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);

    private static final CrossMachineNotificationSync INSTANCE = new CrossMachineNotificationSync();

    private volatile S3SyncService s3;
    private ScheduledExecutorService scheduler;

    private CrossMachineNotificationSync() {}

    public static CrossMachineNotificationSync get() { return INSTANCE; }

    public synchronized void start(S3SyncService s3Service) {
        stop();
        if (com.agency.mtacontrol.service.FeatureFlags.teamFeaturesDisabled()) {
            log.info("Cross-machine notification sync disabled via -Dmtacontrol.disableTeamFeatures");
            return;
        }
        this.s3 = s3Service;
        if (s3Service == null) {
            log.info("Cross-machine notification sync disabled — no S3 service");
            return;
        }
        scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "cross-machine-notif-sync");
            t.setDaemon(true);
            t.setPriority(Thread.MIN_PRIORITY);
            return t;
        });
        // Staggered (75/45s) so pushes/pulls don't collide with other services
        scheduler.scheduleAtFixedRate(this::safePush, 75, PUSH_INTERVAL_SECONDS, TimeUnit.SECONDS);
        scheduler.scheduleAtFixedRate(this::safePull, 45, PULL_INTERVAL_SECONDS, TimeUnit.SECONDS);
        log.info("Cross-machine notification sync started (push {}s, pull {}s)",
                PUSH_INTERVAL_SECONDS, PULL_INTERVAL_SECONDS);
    }

    public synchronized void stop() {
        if (scheduler != null) {
            scheduler.shutdownNow();
            scheduler = null;
        }
    }

    /** Immediate pull — used by login-time check so the banner shows fresh data. */
    public void pullNow() {
        if (scheduler != null) scheduler.execute(this::safePull);
    }

    // ──────────────── Internals ────────────────

    private void safePush() {
        try {
            if (s3 == null || !s3.isInitialized()) return;
            if (!com.agency.mtacontrol.service.NetworkHealthMonitor.getInstance().isNetworkAvailable()) return;
            UserNotificationService svc = UserNotificationService.get();
            java.nio.file.Path notifDir = svc.getBaseDirectory();
            if (!java.nio.file.Files.isDirectory(notifDir)) return;

            String machineId = LicenseManager.getMachineId();
            if (machineId == null) machineId = "unknown";

            // For each per-user JSONL, push it up so admins' notifications
            // for remote users are visible to those users on their machines.
            try (var stream = java.nio.file.Files.list(notifDir)) {
                var files = stream.filter(p -> p.getFileName().toString().endsWith(".jsonl"))
                        .toList();
                for (java.nio.file.Path p : files) {
                    String fileName = p.getFileName().toString();
                    String subjectUser = fileName.substring(0, fileName.length() - ".jsonl".length());
                    try {
                        List<String> lines = java.nio.file.Files.readAllLines(p);
                        // Filter empty lines; push raw JSONL
                        List<String> nonEmpty = new ArrayList<>(lines.size());
                        for (String line : lines) if (!line.isBlank()) nonEmpty.add(line);
                        if (!nonEmpty.isEmpty()) {
                            s3.pushNotificationsForUser(subjectUser, nonEmpty, machineId);
                        }
                    } catch (Exception e) {
                        log.warn("Could not push notifications for '{}': {}", subjectUser, e.getMessage());
                    }
                }
            }
        } catch (Exception e) {
            log.warn("Notification push failed: {}", e.getMessage());
        }
    }

    private void safePull() {
        try {
            if (s3 == null || !s3.isInitialized()) return;
            if (!com.agency.mtacontrol.service.NetworkHealthMonitor.getInstance().isNetworkAvailable()) return;
            String currentUser;
            try { currentUser = UserSession.getInstance().getUsername(); }
            catch (Throwable t) { return; }
            if (currentUser == null || currentUser.isBlank()) return;

            List<String> remoteLines = s3.pullNotificationsForUser(currentUser);
            if (remoteLines.isEmpty()) return;

            // Load current local notifications; dedupe by ID
            List<UserNotification> local = UserNotificationService.get().getAll(currentUser);
            Set<String> knownIds = new HashSet<>(local.size());
            for (UserNotification n : local) {
                if (n.getId() != null) knownIds.add(n.getId());
            }

            int newCount = 0;
            for (String line : remoteLines) {
                try {
                    UserNotification n = MAPPER.readValue(line, UserNotification.class);
                    if (n.getId() == null || knownIds.contains(n.getId())) continue;
                    // Reuse write path — it handles file append + permissions
                    UserNotificationService.get().notify(n);
                    knownIds.add(n.getId());
                    newCount++;
                } catch (Exception parseErr) {
                    // Skip malformed entries
                }
            }
            if (newCount > 0) {
                log.info("Merged {} remote notifications for user '{}'", newCount, currentUser);
            }
        } catch (Exception e) {
            log.warn("Notification pull failed: {}", e.getMessage());
        }
    }
}
