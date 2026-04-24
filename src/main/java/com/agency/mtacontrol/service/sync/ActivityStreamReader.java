package com.agency.mtacontrol.service.sync;

import com.agency.mtacontrol.security.CryptoEngine;
import com.agency.mtacontrol.security.UserSession;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.core.ResponseBytes;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Response;
import software.amazon.awssdk.services.s3.model.S3Object;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Reads the team activity stream from S3. Built for cheap incremental
 * polling: give it the last key you saw, get back everything newer.
 *
 * <p>Concurrency: stateless by design. Callers (typically the admin live
 * view) hold their own {@code lastSeenKey} cursor and hand it in each
 * poll. The reader just lists the current hour's partition with
 * {@code StartAfter=lastSeenKey} and returns decrypted events.
 *
 * <p>Hour rollover: the caller should pass the current hour's prefix; on
 * boundary the cursor becomes the empty-string (all keys in the new hour
 * are "newer"). The {@link #poll} helper handles this by listing the
 * current AND the previous hour so events that arrived during rollover
 * don't slip through the cracks.
 */
public final class ActivityStreamReader {

    private static final Logger log = LoggerFactory.getLogger(ActivityStreamReader.class);

    private static final String ACTIVITY_PREFIX = "activity";
    private static final DateTimeFormatter HOUR_FORMAT =
            DateTimeFormatter.ofPattern("yyyy/MM/dd/HH").withZone(ZoneOffset.UTC);

    private static final ObjectMapper JSON = new ObjectMapper()
            .registerModule(new JavaTimeModule());

    private static final CryptoEngine CRYPTO = new CryptoEngine();

    private ActivityStreamReader() {}

    /**
     * Poll for activity events newer than the given key. Lists the current
     * and previous hour's partitions so rollover events aren't missed,
     * filters to keys strictly greater than {@code lastSeenKey}, downloads
     * and decrypts bodies, returns events in key order.
     *
     * <p>Handles its own hour-boundary logic: caller always passes the
     * same cursor value they got back last time.
     *
     * @param lastSeenKey  Full S3 key of the last event already seen, or
     *                     empty string on first poll (returns the last
     *                     15 minutes as a reasonable default backfill).
     * @return poll result: list of new events + updated cursor, or empty
     *         when sync isn't active / key not derived.
     */
    public static PollResult poll(String lastSeenKey) {
        byte[] activityKey = UserSession.getInstance().getTeamActivityKey();
        if (activityKey == null) return PollResult.empty(lastSeenKey);
        if (!PersonalFileSyncHook.isEnabled()) return PollResult.empty(lastSeenKey);
        S3SyncService sync = PersonalFileSyncHook.currentService();
        if (sync == null) return PollResult.empty(lastSeenKey);
        S3Client s3 = sync.getS3Client();
        if (s3 == null) return PollResult.empty(lastSeenKey);

        String bucket = sync.getConfig().getBucket();
        String teamPrefix = sync.getConfig().getPrefix();

        // First-poll default: look at the current hour only; empty cursor
        // means "everything in the current partition".
        String cursor = lastSeenKey == null ? "" : lastSeenKey;

        Instant now = Instant.now();
        String currentHour = teamPrefix + "/" + ACTIVITY_PREFIX + "/" + HOUR_FORMAT.format(now) + "/";
        String previousHour = teamPrefix + "/" + ACTIVITY_PREFIX + "/"
                + HOUR_FORMAT.format(now.minusSeconds(3600)) + "/";

        List<S3Object> candidates = new ArrayList<>();
        // Include the previous hour only if the cursor points there or is
        // empty — otherwise the cursor is already past it.
        if (cursor.isEmpty() || cursor.startsWith(previousHour)) {
            candidates.addAll(listAfter(s3, bucket, previousHour, cursor));
        }
        candidates.addAll(listAfter(s3, bucket, currentHour, cursor));

        // Pre-sort by key so time-ordering is correct across hour boundary.
        candidates.sort((a, b) -> a.key().compareTo(b.key()));

        List<Event> events = new ArrayList<>(candidates.size());
        String newCursor = cursor;
        for (S3Object obj : candidates) {
            try {
                ResponseBytes<GetObjectResponse> resp = s3.getObjectAsBytes(b -> b
                        .bucket(bucket).key(obj.key()));
                byte[] plaintext = CRYPTO.decryptWithKey(resp.asByteArray(), activityKey);
                @SuppressWarnings("unchecked")
                Map<String, Object> parsed = JSON.readValue(plaintext, Map.class);
                events.add(Event.from(parsed, obj.key()));
                newCursor = obj.key();
            } catch (Exception e) {
                log.debug("Could not read activity object {}: {}", obj.key(), e.getMessage());
                // Still advance cursor past this one so we don't re-try it
                // forever. Poison-pill events are rare but must not block
                // the stream.
                newCursor = obj.key();
            }
        }
        return new PollResult(events, newCursor);
    }

    /**
     * Fetch up to {@code maxEvents} activity events from the last
     * {@code hoursBack} hours, newest-first. Used by the Team Activity
     * Feed to merge activity-stream events with the local audit trail.
     *
     * <p>Walks partitions hour-by-hour from now backward. Returns what it
     * can read in one pass — network/decrypt failures on individual
     * objects are logged and skipped, not propagated.
     */
    public static List<Event> pollRecent(int hoursBack, int maxEvents) {
        byte[] activityKey = UserSession.getInstance().getTeamActivityKey();
        if (activityKey == null) return Collections.emptyList();
        if (!PersonalFileSyncHook.isEnabled()) return Collections.emptyList();
        S3SyncService sync = PersonalFileSyncHook.currentService();
        if (sync == null) return Collections.emptyList();
        S3Client s3 = sync.getS3Client();
        if (s3 == null) return Collections.emptyList();

        String bucket = sync.getConfig().getBucket();
        String teamPrefix = sync.getConfig().getPrefix();
        Instant now = Instant.now();

        List<S3Object> objects = new ArrayList<>();
        for (int h = 0; h <= hoursBack; h++) {
            String hourPrefix = teamPrefix + "/" + ACTIVITY_PREFIX + "/"
                    + HOUR_FORMAT.format(now.minusSeconds((long) h * 3600)) + "/";
            objects.addAll(listAfter(s3, bucket, hourPrefix, ""));
            if (objects.size() >= maxEvents * 2) break;
        }
        // Newest-first by S3 key (key embeds UTC millis prefix).
        objects.sort((a, b) -> b.key().compareTo(a.key()));
        if (objects.size() > maxEvents) objects = objects.subList(0, maxEvents);

        List<Event> events = new ArrayList<>(objects.size());
        for (S3Object obj : objects) {
            try {
                ResponseBytes<GetObjectResponse> resp = s3.getObjectAsBytes(b -> b
                        .bucket(bucket).key(obj.key()));
                byte[] plaintext = CRYPTO.decryptWithKey(resp.asByteArray(), activityKey);
                @SuppressWarnings("unchecked")
                Map<String, Object> parsed = JSON.readValue(plaintext, Map.class);
                events.add(Event.from(parsed, obj.key()));
            } catch (Exception e) {
                log.debug("Could not read activity object {}: {}", obj.key(), e.getMessage());
            }
        }
        return events;
    }

    private static List<S3Object> listAfter(S3Client s3, String bucket,
                                             String prefix, String cursor) {
        try {
            ListObjectsV2Request.Builder req = ListObjectsV2Request.builder()
                    .bucket(bucket).prefix(prefix).maxKeys(1000);
            if (cursor != null && !cursor.isEmpty() && cursor.compareTo(prefix) >= 0) {
                req.startAfter(cursor);
            }
            ListObjectsV2Response resp = s3.listObjectsV2(req.build());
            return resp.contents();
        } catch (Exception e) {
            log.debug("Activity list failed for {}: {}", prefix, e.getMessage());
            return Collections.emptyList();
        }
    }

    /** Result returned from one poll: the new events, plus the cursor the
     *  caller must pass next time. */
    public record PollResult(List<Event> events, String cursor) {
        public static PollResult empty(String cursor) {
            return new PollResult(Collections.emptyList(), cursor == null ? "" : cursor);
        }
        public boolean isEmpty() { return events.isEmpty(); }
    }

    /** A single decrypted activity event. Fields mirror the writer schema;
     *  unknown writer fields are dropped here since we parse into a Map
     *  first. */
    public record Event(
            String eventId,
            Instant timestamp,
            String actor,
            String sessionId,
            String machineId,
            String action,
            String target,
            Map<String, Object> metadata,
            String s3Key) {

        @SuppressWarnings("unchecked")
        static Event from(Map<String, Object> parsed, String s3Key) {
            Object tsRaw = parsed.get("ts");
            Instant ts = null;
            try { ts = tsRaw != null ? Instant.parse(tsRaw.toString()) : null; }
            catch (Exception ignored) {}

            Object meta = parsed.get("metadata");
            Map<String, Object> metadata = null;
            if (meta instanceof Map<?, ?>) {
                metadata = (Map<String, Object>) meta;
            }

            return new Event(
                    str(parsed.get("eventId")),
                    ts,
                    str(parsed.get("actor")),
                    str(parsed.get("sessionId")),
                    str(parsed.get("machineId")),
                    str(parsed.get("action")),
                    str(parsed.get("target")),
                    metadata,
                    s3Key);
        }

        private static String str(Object o) {
            return o == null ? "" : o.toString();
        }
    }
}
