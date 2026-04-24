package com.agency.mtacontrol.service.sync;

import com.agency.mtacontrol.security.CryptoEngine;
import com.agency.mtacontrol.security.UserSession;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Writes team activity events to S3 as a time-series stream.
 *
 * <p>Each event becomes one small encrypted object under a time-partitioned
 * prefix so admins can cheaply list a time window without scanning the
 * whole history:
 * <pre>
 *   &lt;prefix&gt;/activity/2026/04/22/14/1745325632012-sess_abc.json.enc
 * </pre>
 *
 * <p>Keys are unique (UTC millis + sessionId), so writes from multiple
 * machines never collide — no conditional writes needed. Bodies are
 * encrypted with the team activity key (see {@link UserSession#getTeamActivityKey()})
 * so S3 sees only ciphertext; any teammate with the master password
 * decrypts the stream.
 *
 * <p>Fire-and-forget: {@link #recordEvent} returns immediately; the
 * encrypt + upload runs on the IO pool. Never throws. Never blocks the
 * FX thread. Never fails login / ops on a crypto or network hiccup.
 *
 * <p>No-op when sync isn't active or the activity key wasn't derived
 * (STABLE channel, first login before bootstrap, or derivation failed).
 * Callers should feel safe calling this unconditionally.
 */
public final class ActivityStreamService {

    private static final Logger log = LoggerFactory.getLogger(ActivityStreamService.class);

    /** Partitioned activity prefix, joined under the team prefix. */
    private static final String ACTIVITY_PREFIX = "activity";

    /** Current event schema version. Readers must tolerate future values
     *  (ignore unknown fields) so a mid-rollout machine reading objects
     *  written by a newer peer doesn't crash. */
    public static final int SCHEMA_VERSION = 1;

    private static final DateTimeFormatter PATH_FORMAT =
            DateTimeFormatter.ofPattern("yyyy/MM/dd/HH").withZone(ZoneOffset.UTC);

    private static final ObjectMapper JSON;
    static {
        JSON = new ObjectMapper();
        JSON.registerModule(new JavaTimeModule());
        JSON.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    }

    private static final CryptoEngine CRYPTO = new CryptoEngine();

    private ActivityStreamService() {}

    /**
     * Record an activity event. Returns immediately; the encrypt + upload
     * runs on the IO pool.
     *
     * @param action  Short stable identifier, dotted-lowercase by convention,
     *                e.g. "session.login", "account.create", "operation.start".
     *                Admins filter/group by this so it must stay stable across
     *                versions.
     * @param target  Optional identifier of the entity acted upon (account id,
     *                server hostname, username). Null if not applicable.
     * @param metadata Optional extra fields. Avoid secrets — the activity
     *                stream is shared with every teammate and admins; it is
     *                not a private audit log.
     */
    public static void recordEvent(String action, String target, Map<String, Object> metadata) {
        if (action == null || action.isBlank()) return;

        // Capture what we need on the caller thread — session/hook state can
        // change between now and when the IO task fires.
        byte[] activityKey = UserSession.getInstance().getTeamActivityKey();
        if (activityKey == null) return;
        if (!PersonalFileSyncHook.isEnabled()) return;
        S3SyncService s3 = PersonalFileSyncHook.currentService();
        if (s3 == null) return;

        String actor = UserSession.getInstance().getUsername();
        String sessionId = UserSession.getInstance().getSessionId();
        String machineId = UserSession.getInstance().getMachineId();
        Instant now = Instant.now();
        String eventId = UUID.randomUUID().toString();

        Map<String, Object> event = new LinkedHashMap<>();
        event.put("schemaVersion", SCHEMA_VERSION);
        event.put("eventId", eventId);
        event.put("ts", now.toString());
        event.put("actor", actor == null ? "" : actor);
        event.put("sessionId", sessionId == null ? "" : sessionId);
        event.put("machineId", machineId == null ? "" : machineId);
        event.put("action", action);
        if (target != null) event.put("target", target);
        if (metadata != null && !metadata.isEmpty()) event.put("metadata", metadata);

        com.agency.mtacontrol.service.ThreadPoolManager.get().ioPool().execute(() -> {
            try {
                byte[] plaintext = JSON.writeValueAsBytes(event);
                byte[] ciphertext = CRYPTO.encryptWithKey(plaintext, activityKey);

                String partition = PATH_FORMAT.format(now);
                String safeSession = sessionId == null ? "nosession"
                        : sessionId.replaceAll("[^A-Za-z0-9._-]", "_");
                String filename = now.toEpochMilli() + "-" + safeSession + ".json.enc";
                String relativeKey = ACTIVITY_PREFIX + "/" + partition + "/" + filename;

                S3SyncService.PersonalSyncResult result = s3.pushRawObject(relativeKey, ciphertext);
                if (result.isSuccess()) {
                    log.info("Activity event pushed: action={} target={} key={}",
                            action, target, relativeKey);
                } else {
                    log.warn("Activity event '{}' push non-success: {}", action, result.message());
                }
            } catch (Exception e) {
                log.warn("Activity event '{}' push failed: {}", action, e.getMessage());
            }
        });
    }

    /** Convenience overload for events without metadata. */
    public static void recordEvent(String action, String target) {
        recordEvent(action, target, null);
    }

    /** Convenience overload for events without target or metadata. */
    public static void recordEvent(String action) {
        recordEvent(action, null, null);
    }
}
