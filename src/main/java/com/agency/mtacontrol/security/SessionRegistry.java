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
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Read-only view over the {@code sessions/} directory — surfaces who's
 * currently online, who was online recently, and provides the API for
 * admins to revoke sessions.
 *
 * <p>Used by the Team Dashboard to show online indicators and by the
 * "Force logout" action to write a revocation file.
 */
public final class SessionRegistry {

    private static final Logger log = LoggerFactory.getLogger(SessionRegistry.class);

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);

    private final Path sessionsDir;

    public SessionRegistry(Path vaultDirectory) {
        this.sessionsDir = vaultDirectory.resolve("sessions");
    }

    /** All heartbeat records present on disk (fresh or stale). */
    public List<SessionHeartbeat> listAll() {
        if (!Files.isDirectory(sessionsDir)) return List.of();
        try (var stream = Files.list(sessionsDir)) {
            return stream
                    .filter(p -> p.getFileName().toString().endsWith(".heartbeat"))
                    .map(this::readHeartbeat)
                    .filter(java.util.Objects::nonNull)
                    .collect(Collectors.toList());
        } catch (Exception e) {
            log.warn("Could not list sessions: {}", e.getMessage());
            return List.of();
        }
    }

    /** Map of username → latest heartbeat (handles the "multiple machines same user" case). */
    public Map<String, SessionHeartbeat> latestByUser() {
        Map<String, SessionHeartbeat> result = new HashMap<>();
        for (SessionHeartbeat hb : listAll()) {
            if (hb.getUsername() == null) continue;
            SessionHeartbeat existing = result.get(hb.getUsername());
            if (existing == null || (hb.getLastHeartbeat() != null
                    && (existing.getLastHeartbeat() == null
                        || hb.getLastHeartbeat().isAfter(existing.getLastHeartbeat())))) {
                result.put(hb.getUsername(), hb);
            }
        }
        return result;
    }

    /** Convenience: heartbeat for a specific user, if any. */
    public Optional<SessionHeartbeat> find(String username) {
        return Optional.ofNullable(latestByUser().get(username));
    }

    /**
     * Returns true if the user has a fresh heartbeat (within
     * {@link SessionHeartbeatService#STALENESS_SECONDS}).
     */
    public boolean isOnline(String username) {
        return find(username)
                .map(hb -> hb.isFresh(SessionHeartbeatService.STALENESS_SECONDS))
                .orElse(false);
    }

    /**
     * Revoke a user's session(s). Writes {@code &lt;username&gt;.revoked} with
     * optional session-ID content. An empty file revokes all of that user's
     * sessions; specifying sessionIds revokes only those.
     *
     * <p>Every client with a matching heartbeat polls for this file every
     * 30s and auto-logs-out on match.
     *
     * @param sessionIds null or empty = revoke all sessions for this user
     */
    public void revoke(String username, List<String> sessionIds) throws Exception {
        if (username == null || username.isBlank()) return;
        Files.createDirectories(sessionsDir);
        Path revokePath = sessionsDir.resolve(safe(username) + ".revoked");
        String content = (sessionIds == null || sessionIds.isEmpty())
                ? "*"
                : String.join("\n", sessionIds);
        Files.writeString(revokePath,
                content + "\nrevokedAt=" + Instant.now() + "\n",
                StandardCharsets.UTF_8);
        log.info("Wrote revocation for user '{}' (sessions: {})", username,
                (sessionIds == null || sessionIds.isEmpty()) ? "ALL" : sessionIds);
    }

    /**
     * Clear a pending revocation — call after the revoked client has been
     * observed to log out, or if an admin changes their mind.
     */
    public void clearRevocation(String username) {
        if (username == null) return;
        try {
            Files.deleteIfExists(sessionsDir.resolve(safe(username) + ".revoked"));
        } catch (Exception e) {
            log.debug("clearRevocation: {}", e.getMessage());
        }
    }

    /**
     * Admin-cleanup: remove stale heartbeat files (older than given seconds).
     * Not called automatically — safe for the Team Dashboard to expose as
     * "Clean up stale sessions" button.
     */
    public int sweepStale(long olderThanSeconds) {
        int removed = 0;
        for (SessionHeartbeat hb : listAll()) {
            if (!hb.isFresh(olderThanSeconds)) {
                Path path = sessionsDir.resolve(safe(hb.getUsername()) + ".heartbeat");
                try {
                    if (Files.deleteIfExists(path)) removed++;
                } catch (Exception e) {
                    log.debug("sweepStale delete: {}", e.getMessage());
                }
            }
        }
        return removed;
    }

    public Path getSessionsDir() { return sessionsDir; }

    // ──────────────── Internals ────────────────

    private SessionHeartbeat readHeartbeat(Path path) {
        try {
            return MAPPER.readValue(Files.readAllBytes(path), SessionHeartbeat.class);
        } catch (Exception e) {
            log.debug("Could not parse heartbeat {}: {}", path, e.getMessage());
            return null;
        }
    }

    private static String safe(String username) {
        if (username == null || username.isBlank()) return "_";
        String cleaned = username.replaceAll("[^A-Za-z0-9._-]", "_");
        while (cleaned.contains("..")) cleaned = cleaned.replace("..", "__");
        return cleaned;
    }

    // For tests & admin listing
    public List<SessionHeartbeat> onlineSorted() {
        List<SessionHeartbeat> all = new ArrayList<>(latestByUser().values());
        all.sort((a, b) -> {
            boolean aFresh = a.isFresh(SessionHeartbeatService.STALENESS_SECONDS);
            boolean bFresh = b.isFresh(SessionHeartbeatService.STALENESS_SECONDS);
            if (aFresh != bFresh) return aFresh ? -1 : 1;
            // Both fresh or both stale — newer heartbeat first
            Instant ah = a.getLastHeartbeat(), bh = b.getLastHeartbeat();
            if (ah == null) return 1;
            if (bh == null) return -1;
            return bh.compareTo(ah);
        });
        return all;
    }
}
