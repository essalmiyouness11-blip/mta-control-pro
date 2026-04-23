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
import software.amazon.awssdk.services.s3.model.ListObjectsV2Response;
import software.amazon.awssdk.services.s3.model.S3Object;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * Team "who's online" presence. Each active client rewrites a small
 * heartbeat object to S3 every 30 seconds:
 *
 * <pre>
 *   &lt;prefix&gt;/presence/&lt;sessionId&gt;.json.enc
 * </pre>
 *
 * <p>Bodies are encrypted with the team activity key (same as the
 * activity stream — every teammate can read). Lifecycle rule expires
 * stale heartbeats after a day; readers additionally filter by
 * {@code lastSeen} to drop anything older than 2 minutes.
 *
 * <p>On clean logout the session's own heartbeat is deleted so other
 * clients' next poll shows them as offline quickly rather than waiting
 * for the stale-filter to kick in.
 *
 * <p>One singleton; managed by {@code MtaControlApp} lifecycle.
 */
public final class PresenceService {

    private static final Logger log = LoggerFactory.getLogger(PresenceService.class);

    private static final String PRESENCE_PREFIX = "presence";
    private static final int HEARTBEAT_SECONDS = 30;
    public static final int STALE_THRESHOLD_SECONDS = 120;
    private static final int SCHEMA_VERSION = 1;

    private static final ObjectMapper JSON = new ObjectMapper()
            .registerModule(new JavaTimeModule());

    private static final CryptoEngine CRYPTO = new CryptoEngine();

    private static final PresenceService INSTANCE = new PresenceService();
    public static PresenceService get() { return INSTANCE; }

    private ScheduledExecutorService heartbeatPool;
    private ScheduledFuture<?> heartbeatTask;
    private volatile String currentView = "";
    private volatile String activeOperation = "";

    private PresenceService() {}

    /** Start heartbeating. Safe no-op if already running or if the team
     *  activity key isn't available yet (STABLE / failed bootstrap). */
    public synchronized void start() {
        if (heartbeatTask != null) return;
        if (UserSession.getInstance().getTeamActivityKey() == null) return;
        if (!PersonalFileSyncHook.isEnabled()) return;

        heartbeatPool = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "presence-heartbeat");
            t.setDaemon(true);
            return t;
        });

        // First heartbeat immediately so "who's online" shows the new
        // session without a 30s lag; then fixed cadence.
        heartbeatTask = heartbeatPool.scheduleWithFixedDelay(
                this::writeHeartbeat, 0, HEARTBEAT_SECONDS, TimeUnit.SECONDS);
        log.info("Presence heartbeat started (every {}s)", HEARTBEAT_SECONDS);
    }

    /** Stop heartbeating AND delete our own presence object so other
     *  clients see the logout immediately. */
    public synchronized void stop() {
        if (heartbeatTask != null) {
            heartbeatTask.cancel(false);
            heartbeatTask = null;
        }
        if (heartbeatPool != null) {
            heartbeatPool.shutdownNow();
            heartbeatPool = null;
        }
        deleteOwnHeartbeat();
    }

    /** Called by features to tell presence what this user is looking at
     *  right now. Surfaces in the "who's online" UI. Optional. */
    public void setCurrentView(String view) {
        this.currentView = view == null ? "" : view;
    }

    /** Called when an operation starts / completes so other admins see
     *  "Alice is running MX_BUILDER". Optional. */
    public void setActiveOperation(String operation) {
        this.activeOperation = operation == null ? "" : operation;
    }

    private void writeHeartbeat() {
        try {
            byte[] activityKey = UserSession.getInstance().getTeamActivityKey();
            if (activityKey == null) return;
            S3SyncService sync = PersonalFileSyncHook.currentService();
            if (sync == null || !sync.isInitialized() || !sync.isSyncEnabled()) return;

            String sessionId = UserSession.getInstance().getSessionId();
            if (sessionId == null) return;

            Map<String, Object> hb = new LinkedHashMap<>();
            hb.put("schemaVersion", SCHEMA_VERSION);
            hb.put("sessionId", sessionId);
            hb.put("user", UserSession.getInstance().getUsername());
            hb.put("machineId", UserSession.getInstance().getMachineId());
            hb.put("lastSeen", Instant.now().toString());
            if (!currentView.isEmpty()) hb.put("currentView", currentView);
            if (!activeOperation.isEmpty()) hb.put("activeOperation", activeOperation);

            byte[] plaintext = JSON.writeValueAsBytes(hb);
            byte[] ciphertext = CRYPTO.encryptWithKey(plaintext, activityKey);

            String safeSession = sessionId.replaceAll("[^A-Za-z0-9._-]", "_");
            String relativeKey = PRESENCE_PREFIX + "/" + safeSession + ".json.enc";
            sync.pushRawObject(relativeKey, ciphertext);
        } catch (Exception e) {
            log.debug("Heartbeat write failed: {}", e.getMessage());
        }
    }

    private void deleteOwnHeartbeat() {
        try {
            S3SyncService sync = PersonalFileSyncHook.currentService();
            if (sync == null || !sync.isInitialized()) return;
            S3Client s3 = sync.getS3Client();
            if (s3 == null) return;
            String sessionId = UserSession.getInstance().getSessionId();
            if (sessionId == null) return;

            String safeSession = sessionId.replaceAll("[^A-Za-z0-9._-]", "_");
            String key = sync.getConfig().getPrefix() + "/" + PRESENCE_PREFIX + "/"
                    + safeSession + ".json.enc";
            s3.deleteObject(b -> b.bucket(sync.getConfig().getBucket()).key(key));
        } catch (Exception e) {
            log.debug("Presence delete on stop failed: {}", e.getMessage());
        }
    }

    /**
     * Read every session's current presence. Drops entries with
     * {@code lastSeen} older than {@link #STALE_THRESHOLD_SECONDS}, so
     * the result is "who's actually here right now" not "who was ever
     * here". Safe to call on any thread.
     */
    public List<PresenceEntry> listOnline() {
        byte[] activityKey = UserSession.getInstance().getTeamActivityKey();
        if (activityKey == null) return Collections.emptyList();
        S3SyncService sync = PersonalFileSyncHook.currentService();
        if (sync == null || !sync.isInitialized()) return Collections.emptyList();
        S3Client s3 = sync.getS3Client();
        if (s3 == null) return Collections.emptyList();

        String bucket = sync.getConfig().getBucket();
        String prefix = sync.getConfig().getPrefix() + "/" + PRESENCE_PREFIX + "/";
        Instant cutoff = Instant.now().minusSeconds(STALE_THRESHOLD_SECONDS);

        List<PresenceEntry> result = new ArrayList<>();
        try {
            ListObjectsV2Response listing = s3.listObjectsV2(b -> b.bucket(bucket).prefix(prefix));
            for (S3Object obj : listing.contents()) {
                try {
                    ResponseBytes<GetObjectResponse> resp = s3.getObjectAsBytes(b -> b
                            .bucket(bucket).key(obj.key()));
                    byte[] plaintext = CRYPTO.decryptWithKey(resp.asByteArray(), activityKey);
                    @SuppressWarnings("unchecked")
                    Map<String, Object> parsed = JSON.readValue(plaintext, Map.class);

                    PresenceEntry entry = PresenceEntry.from(parsed);
                    if (entry.lastSeen() != null && entry.lastSeen().isAfter(cutoff)) {
                        result.add(entry);
                    }
                } catch (Exception e) {
                    log.debug("Could not parse presence {}: {}", obj.key(), e.getMessage());
                }
            }
        } catch (Exception e) {
            log.debug("listOnline failed: {}", e.getMessage());
        }
        return result;
    }

    /** A single parsed presence entry. */
    public record PresenceEntry(
            String user, String sessionId, String machineId,
            Instant lastSeen, String currentView, String activeOperation) {

        static PresenceEntry from(Map<String, Object> parsed) {
            Object ts = parsed.get("lastSeen");
            Instant lastSeen = null;
            try { lastSeen = ts != null ? Instant.parse(ts.toString()) : null; }
            catch (Exception ignored) {}
            return new PresenceEntry(
                    str(parsed.get("user")),
                    str(parsed.get("sessionId")),
                    str(parsed.get("machineId")),
                    lastSeen,
                    str(parsed.get("currentView")),
                    str(parsed.get("activeOperation")));
        }

        private static String str(Object o) { return o == null ? "" : o.toString(); }
    }
}
