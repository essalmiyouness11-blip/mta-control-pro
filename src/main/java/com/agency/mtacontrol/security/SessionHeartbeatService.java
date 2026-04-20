package com.agency.mtacontrol.security;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Periodically writes the current session's heartbeat file so other admins
 * can see the user is online, and polls for a matching revocation file to
 * detect when an admin has forced this session to log out.
 *
 * <p>Files live at:
 * <pre>
 *   &lt;vaultDir&gt;/sessions/&lt;username&gt;.heartbeat  ← this client writes periodically
 *   &lt;vaultDir&gt;/sessions/&lt;username&gt;.revoked    ← admin writes, this client polls
 * </pre>
 *
 * <p>On revocation detection, the configured {@code onRevoked} callback fires
 * on the FX thread. The {@link SessionManager} wires this to force logout.
 */
public final class SessionHeartbeatService {

    private static final Logger log = LoggerFactory.getLogger(SessionHeartbeatService.class);

    public static final long HEARTBEAT_INTERVAL_SECONDS = 30;
    public static final long STALENESS_SECONDS = 90; // 3 × heartbeat = "offline"

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);

    private final Path sessionsDir;
    private final Runnable onRevokedCallback;

    private ScheduledExecutorService scheduler;
    private SessionHeartbeat current;

    public SessionHeartbeatService(Path vaultDirectory, Runnable onRevokedCallback) {
        this.sessionsDir = vaultDirectory.resolve("sessions");
        this.onRevokedCallback = onRevokedCallback;
        try {
            Files.createDirectories(sessionsDir);
        } catch (Exception e) {
            log.warn("Could not create sessions dir: {}", e.getMessage());
        }
    }

    /**
     * Begin heartbeating for the given user session. Writes an initial
     * heartbeat immediately, then every {@link #HEARTBEAT_INTERVAL_SECONDS}.
     * Idempotent — restarting replaces the previous schedule.
     */
    public synchronized void start(String username, String sessionId, String machineId) {
        stop(); // ensure clean state if start is called twice
        if (com.agency.mtacontrol.service.FeatureFlags.teamFeaturesDisabled()) {
            log.info("Session heartbeat disabled via -Dmtacontrol.disableTeamFeatures");
            return;
        }
        current = new SessionHeartbeat(username, sessionId, machineId, Instant.now());
        writeHeartbeat();

        scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "session-heartbeat-" + username);
            t.setDaemon(true);
            return t;
        });
        scheduler.scheduleAtFixedRate(this::tick,
                HEARTBEAT_INTERVAL_SECONDS, HEARTBEAT_INTERVAL_SECONDS, TimeUnit.SECONDS);
        log.info("Heartbeat started for user '{}' (session {}, machine {})", username, sessionId, machineId);
    }

    /**
     * Stop heartbeating and delete this user's heartbeat file (clean logout).
     * Safe to call multiple times.
     */
    public synchronized void stop() {
        if (scheduler != null) {
            scheduler.shutdownNow();
            scheduler = null;
        }
        if (current != null) {
            Path path = heartbeatPath(current.getUsername());
            try { Files.deleteIfExists(path); }
            catch (Exception e) { log.debug("Could not delete heartbeat: {}", e.getMessage()); }
            log.info("Heartbeat stopped for user '{}'", current.getUsername());
            current = null;
        }
    }

    /** Single periodic tick: update heartbeat + check for revocation. */
    private void tick() {
        try {
            if (current == null) return;
            current.setLastHeartbeat(Instant.now());
            current.setTickCount(current.getTickCount() + 1);
            writeHeartbeat();
            if (isRevoked(current.getUsername(), current.getSessionId())) {
                log.warn("Session revoked for user '{}' — triggering forced logout", current.getUsername());
                if (onRevokedCallback != null) {
                    try { onRevokedCallback.run(); }
                    catch (Exception cb) { log.error("Revocation callback failed", cb); }
                }
                // Stop ticking so we don't fire again
                stop();
            }
        } catch (Exception e) {
            log.warn("Heartbeat tick failed: {}", e.getMessage());
        }
    }

    private void writeHeartbeat() {
        try {
            Path path = heartbeatPath(current.getUsername());
            byte[] json = MAPPER.writeValueAsBytes(current);
            Path tmp = path.resolveSibling(path.getFileName() + ".tmp");
            Files.write(tmp, json,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.TRUNCATE_EXISTING,
                    StandardOpenOption.SYNC);
            Files.move(tmp, path,
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE);
            try {
                Files.setPosixFilePermissions(path, java.util.EnumSet.of(
                        java.nio.file.attribute.PosixFilePermission.OWNER_READ,
                        java.nio.file.attribute.PosixFilePermission.OWNER_WRITE,
                        java.nio.file.attribute.PosixFilePermission.GROUP_READ,
                        java.nio.file.attribute.PosixFilePermission.OTHERS_READ));
                // Heartbeats need to be readable by admins (for Team Dashboard),
                // so permissions are broader than the vault (0644-ish). They contain
                // no sensitive data — just username + timestamp.
            } catch (UnsupportedOperationException ignored) { /* Windows */ }
        } catch (Exception e) {
            log.debug("writeHeartbeat failed: {}", e.getMessage());
        }
    }

    /**
     * Check if this session has been revoked by an admin. Returns true only
     * if the revocation file exists AND either targets "all sessions for this
     * user" or specifically names this session's ID.
     */
    private boolean isRevoked(String username, String sessionId) {
        Path revokedPath = sessionsDir.resolve(username + ".revoked");
        if (!Files.exists(revokedPath)) return false;
        try {
            byte[] bytes = Files.readAllBytes(revokedPath);
            String content = new String(bytes, StandardCharsets.UTF_8).trim();
            // Empty file = revoke all. Content with session IDs = revoke matching only.
            if (content.isEmpty()) return true;
            if (sessionId == null) return true;
            return content.contains(sessionId) || content.contains("*");
        } catch (Exception e) {
            log.debug("isRevoked read failed: {}", e.getMessage());
            return false;
        }
    }

    /** Path helper. */
    public Path heartbeatPath(String username) {
        return sessionsDir.resolve(safe(username) + ".heartbeat");
    }

    /** Path helper. */
    public Path revocationPath(String username) {
        return sessionsDir.resolve(safe(username) + ".revoked");
    }

    public Path getSessionsDir() { return sessionsDir; }

    private static String safe(String username) {
        if (username == null || username.isBlank()) return "_";
        // Strip anything outside [A-Za-z0-9._-], then collapse ".." path-traversal sequences
        String cleaned = username.replaceAll("[^A-Za-z0-9._-]", "_");
        while (cleaned.contains("..")) cleaned = cleaned.replace("..", "__");
        return cleaned;
    }
}
