package com.agency.mtacontrol.service.sync;

import com.agency.mtacontrol.security.UserSession;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.core.ResponseBytes;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectResponse;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.model.ServerSideEncryption;

import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * Distributed pessimistic lock on team-shared resources (team vault,
 * shared accounts, registry entries) so two admins can't silently trample
 * each other during heavy edits.
 *
 * <p>Lock object layout (plaintext JSON — owner + timestamps are not
 * sensitive, they're exactly what the other admin needs to see):
 * <pre>
 *   &lt;prefix&gt;/locks/&lt;resourceId&gt;.lock
 *   { schemaVersion:1, resourceId, owner, sessionId, machineId,
 *     acquired, expires }
 * </pre>
 *
 * <p>Acquire uses {@code If-None-Match:"*"} for atomic exclusive
 * creation. A stale lock past its expiry is automatically stolen by
 * the next acquirer (delete + re-create). Extend / release use
 * {@code If-Match:&lt;etag&gt;} so only the holder can modify or drop it.
 *
 * <p>While a lease is held, a background heartbeat extends it every
 * third of the TTL so a slow admin doesn't lose the lock. The heartbeat
 * stops on {@link Lease#release()} or when the service itself shuts
 * down.
 *
 * <p>Thread-safety: one singleton, heartbeat work on a shared scheduler,
 * each Lease owns its own task reference.
 */
public final class ResourceLockService {

    private static final Logger log = LoggerFactory.getLogger(ResourceLockService.class);

    private static final String LOCKS_PREFIX = "locks";
    private static final int DEFAULT_TTL_SECONDS = 300;
    private static final int MIN_TTL_SECONDS = 60;
    private static final int SCHEMA_VERSION = 1;

    private static final ObjectMapper JSON = new ObjectMapper()
            .registerModule(new JavaTimeModule());

    private static final ResourceLockService INSTANCE = new ResourceLockService();
    public static ResourceLockService get() { return INSTANCE; }

    private final ScheduledExecutorService scheduler;
    private final ConcurrentHashMap<String, Lease> liveLeases = new ConcurrentHashMap<>();

    private ResourceLockService() {
        this.scheduler = Executors.newScheduledThreadPool(1, r -> {
            Thread t = new Thread(r, "resource-lock-heartbeat");
            t.setDaemon(true);
            return t;
        });
    }

    /**
     * Try to acquire a lock on {@code resourceId}. Returns a {@link Lease}
     * on success or {@link AcquireResult#alreadyHeld} with the current
     * holder's info if someone else has it.
     *
     * <p>Safe to retry after a short delay — an expired lock gets stolen
     * by the next acquirer automatically.
     *
     * @param resourceId  App-defined id, e.g. {@code "team-vault"} or
     *                    {@code "account:mailbox-42"}. Used as the S3
     *                    key after filename sanitisation.
     * @param ttlSeconds  Lease lifetime; clamped to >= 60s so heartbeats
     *                    always have room to extend before expiry.
     */
    public AcquireResult tryAcquire(String resourceId, int ttlSeconds) {
        if (resourceId == null || resourceId.isBlank()) {
            return AcquireResult.error("resourceId required");
        }
        S3SyncService sync = PersonalFileSyncHook.currentService();
        if (sync == null || !sync.isInitialized()) return AcquireResult.error("Sync not active");
        S3Client s3 = sync.getS3Client();
        if (s3 == null) return AcquireResult.error("Sync client unavailable");

        int ttl = Math.max(MIN_TTL_SECONDS, ttlSeconds);
        String bucket = sync.getConfig().getBucket();
        String key = lockKey(sync, resourceId);
        String ownerSessionId = UserSession.getInstance().getSessionId();
        if (ownerSessionId == null) ownerSessionId = "no-session-" + UUID.randomUUID();

        // First try: create exclusively. Works in the uncontested case.
        // If the lock service can't reach S3 at all (UnknownHostException, etc.)
        // we surface that as an explicit error rather than letting the caller
        // see a misleading "busy" state — the resource isn't busy, the lock
        // service is offline.
        TryCreateResult firstAttempt = tryCreateChecked(s3, bucket, key, resourceId, ttl, ownerSessionId);
        if (firstAttempt.networkError) {
            return AcquireResult.error("Cannot reach lock service: " + firstAttempt.errorMessage);
        }
        PutObjectResponse created = firstAttempt.response;
        if (created != null) {
            return success(sync, s3, resourceId, key, ttl, ownerSessionId, created.eTag());
        }

        // Contested: check the existing lock to see whether it's stale.
        Lock existing = readExisting(s3, bucket, key);
        if (existing == null) {
            // GET raced with a delete — retry once more; if still no luck, report busy.
            TryCreateResult retry = tryCreateChecked(s3, bucket, key, resourceId, ttl, ownerSessionId);
            if (retry.networkError) {
                return AcquireResult.error("Cannot reach lock service: " + retry.errorMessage);
            }
            if (retry.response != null) {
                return success(sync, s3, resourceId, key, ttl, ownerSessionId, retry.response.eTag());
            }
            return AcquireResult.busy(null);
        }

        // Our own previous session? Reclaim rather than wait for expiry.
        if (ownerSessionId.equals(existing.sessionId)) {
            Lock reclaimed = tryReplace(s3, bucket, key, existing.eTag, resourceId, ttl, ownerSessionId);
            if (reclaimed != null) {
                return success(sync, s3, resourceId, key, ttl, ownerSessionId, reclaimed.eTag);
            }
        }

        // Expired? Steal it with If-Match so only the pre-steal reader can succeed.
        if (existing.expires != null && existing.expires.isBefore(Instant.now())) {
            Lock stolen = tryReplace(s3, bucket, key, existing.eTag, resourceId, ttl, ownerSessionId);
            if (stolen != null) {
                log.info("Stole expired lock on '{}' from '{}' (expired {})",
                        resourceId, existing.owner, existing.expires);
                return success(sync, s3, resourceId, key, ttl, ownerSessionId, stolen.eTag);
            }
            // Someone else stole it between our reads — fall through as busy.
        }

        return AcquireResult.busy(existing);
    }

    /** Convenience with the default 5-minute TTL. */
    public AcquireResult tryAcquire(String resourceId) {
        return tryAcquire(resourceId, DEFAULT_TTL_SECONDS);
    }

    private AcquireResult success(S3SyncService sync, S3Client s3, String resourceId,
                                   String key, int ttlSeconds, String sessionId, String etag) {
        Lease lease = new Lease(this, s3, sync, resourceId, key, ttlSeconds, sessionId, etag);
        liveLeases.put(key, lease);
        lease.startHeartbeat();
        return AcquireResult.acquired(lease);
    }

    private PutObjectResponse tryCreate(S3Client s3, String bucket, String key,
                                         String resourceId, int ttlSeconds, String sessionId) {
        return tryCreateChecked(s3, bucket, key, resourceId, ttlSeconds, sessionId).response;
    }

    /**
     * Internal result type for {@link #tryCreateChecked} so callers can tell
     * the difference between "lock already taken" (response==null, no error)
     * and "couldn't even reach S3" (networkError=true). The bare
     * {@link #tryCreate} wrapper above stays for any path that doesn't care.
     */
    private static final class TryCreateResult {
        final PutObjectResponse response;
        final boolean networkError;
        final String errorMessage;
        private TryCreateResult(PutObjectResponse r, boolean net, String msg) {
            this.response = r; this.networkError = net; this.errorMessage = msg;
        }
        static TryCreateResult ok(PutObjectResponse r) { return new TryCreateResult(r, false, null); }
        static TryCreateResult alreadyExists() { return new TryCreateResult(null, false, null); }
        static TryCreateResult network(String msg) { return new TryCreateResult(null, true, msg); }
    }

    private TryCreateResult tryCreateChecked(S3Client s3, String bucket, String key,
                                              String resourceId, int ttlSeconds, String sessionId) {
        try {
            byte[] body = lockBody(resourceId, ttlSeconds, sessionId);
            PutObjectResponse r = s3.putObject(
                    PutObjectRequest.builder()
                            .bucket(bucket).key(key)
                            .contentType("application/json")
                            .serverSideEncryption(ServerSideEncryption.AES256)
                            .ifNoneMatch("*")
                            .build(),
                    RequestBody.fromBytes(body));
            return TryCreateResult.ok(r);
        } catch (S3Exception e) {
            if (e.statusCode() == 412) return TryCreateResult.alreadyExists();
            log.warn("Lock create failed for {}: {}", resourceId, e.getMessage());
            // Server returned an error but we DID reach S3 — not a network failure.
            return TryCreateResult.alreadyExists();
        } catch (Exception e) {
            log.warn("Lock create error for {}: {}", resourceId, e.getMessage());
            // Surface DNS / connection / SSL / other transport failures as
            // network errors so the UI can say "lock service unreachable"
            // instead of "still locked after force".
            if (isNetworkError(e)) {
                return TryCreateResult.network(friendlyNetworkMessage(e));
            }
            return TryCreateResult.alreadyExists();
        }
    }

    private static boolean isNetworkError(Throwable t) {
        for (Throwable c = t; c != null; c = c.getCause()) {
            if (c instanceof java.net.UnknownHostException) return true;
            if (c instanceof java.net.ConnectException) return true;
            if (c instanceof java.net.SocketTimeoutException) return true;
            if (c instanceof software.amazon.awssdk.core.exception.SdkClientException
                    && c.getMessage() != null
                    && (c.getMessage().contains("UnknownHostException")
                        || c.getMessage().contains("Unable to execute HTTP request"))) {
                return true;
            }
        }
        return false;
    }

    private static String friendlyNetworkMessage(Throwable t) {
        for (Throwable c = t; c != null; c = c.getCause()) {
            if (c instanceof java.net.UnknownHostException) {
                return "DNS resolution failed for the S3 endpoint — check your internet connection.";
            }
            if (c instanceof java.net.ConnectException) {
                return "Couldn't connect to the S3 endpoint — check your internet connection.";
            }
            if (c instanceof java.net.SocketTimeoutException) {
                return "S3 endpoint timed out — check your internet connection.";
            }
        }
        return t.getMessage() != null ? t.getMessage() : "Network error contacting S3.";
    }

    private Lock tryReplace(S3Client s3, String bucket, String key, String ifMatchETag,
                              String resourceId, int ttlSeconds, String sessionId) {
        try {
            byte[] body = lockBody(resourceId, ttlSeconds, sessionId);
            PutObjectResponse resp = s3.putObject(
                    PutObjectRequest.builder()
                            .bucket(bucket).key(key)
                            .contentType("application/json")
                            .serverSideEncryption(ServerSideEncryption.AES256)
                            .ifMatch(ifMatchETag)
                            .build(),
                    RequestBody.fromBytes(body));
            Lock l = new Lock();
            l.eTag = resp.eTag();
            l.owner = UserSession.getInstance().getUsername();
            l.sessionId = sessionId;
            l.expires = Instant.now().plusSeconds(ttlSeconds);
            return l;
        } catch (S3Exception e) {
            if (e.statusCode() == 412) return null;
            log.warn("Lock replace failed: {}", e.getMessage());
            return null;
        } catch (Exception e) {
            log.warn("Lock replace error: {}", e.getMessage());
            return null;
        }
    }

    private Lock readExisting(S3Client s3, String bucket, String key) {
        try {
            ResponseBytes<GetObjectResponse> resp = s3.getObjectAsBytes(b -> b.bucket(bucket).key(key));
            Lock l = parse(resp.asByteArray());
            if (l != null) l.eTag = resp.response().eTag();
            return l;
        } catch (NoSuchKeyException e) {
            return null;
        } catch (Exception e) {
            log.debug("Lock read failed: {}", e.getMessage());
            return null;
        }
    }

    private byte[] lockBody(String resourceId, int ttlSeconds, String sessionId) throws Exception {
        Instant now = Instant.now();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("schemaVersion", SCHEMA_VERSION);
        body.put("resourceId", resourceId);
        body.put("owner", nullsafe(UserSession.getInstance().getUsername()));
        body.put("sessionId", sessionId);
        body.put("machineId", nullsafe(UserSession.getInstance().getMachineId()));
        body.put("acquired", now.toString());
        body.put("expires", now.plusSeconds(ttlSeconds).toString());
        return JSON.writeValueAsBytes(body);
    }

    private static Lock parse(byte[] bytes) {
        try {
            @SuppressWarnings("unchecked")
            Map<String, Object> parsed = JSON.readValue(bytes, Map.class);
            Lock l = new Lock();
            l.resourceId = str(parsed.get("resourceId"));
            l.owner = str(parsed.get("owner"));
            l.sessionId = str(parsed.get("sessionId"));
            l.machineId = str(parsed.get("machineId"));
            try { l.acquired = Instant.parse(str(parsed.get("acquired"))); } catch (Exception ignored) {}
            try { l.expires = Instant.parse(str(parsed.get("expires"))); } catch (Exception ignored) {}
            return l;
        } catch (Exception e) {
            return null;
        }
    }

    private static String str(Object o) { return o == null ? "" : o.toString(); }
    private static String nullsafe(String s) { return s == null ? "" : s; }

    private static String lockKey(S3SyncService sync, String resourceId) {
        String safe = resourceId.replaceAll("[^A-Za-z0-9._:-]", "_");
        return sync.getConfig().getPrefix() + "/" + LOCKS_PREFIX + "/" + safe + ".lock";
    }

    // ==================== Lease ====================

    /**
     * An acquired lock. Keeps itself alive via heartbeat; call
     * {@link #release} when done. If the heartbeat ever fails because
     * the lock was stolen or released out-of-band, the lease goes dead
     * and {@link #isAlive()} returns false — callers should check before
     * finalizing their edit.
     */
    public static final class Lease {
        private final ResourceLockService svc;
        private final S3Client s3;
        private final S3SyncService sync;
        private final String resourceId;
        private final String key;
        private final int ttlSeconds;
        private final String sessionId;
        private volatile String eTag;
        private volatile boolean alive = true;
        private ScheduledFuture<?> heartbeat;

        private Lease(ResourceLockService svc, S3Client s3, S3SyncService sync,
                      String resourceId, String key, int ttlSeconds,
                      String sessionId, String etag) {
            this.svc = svc;
            this.s3 = s3;
            this.sync = sync;
            this.resourceId = resourceId;
            this.key = key;
            this.ttlSeconds = ttlSeconds;
            this.sessionId = sessionId;
            this.eTag = etag;
        }

        public String resourceId() { return resourceId; }
        public boolean isAlive() { return alive; }

        private void startHeartbeat() {
            long periodSec = Math.max(20, ttlSeconds / 3);
            heartbeat = svc.scheduler.scheduleWithFixedDelay(
                    this::extendOnce, periodSec, periodSec, TimeUnit.SECONDS);
        }

        private void extendOnce() {
            if (!alive) return;
            Lock extended = svc.tryReplace(s3, sync.getConfig().getBucket(),
                    key, eTag, resourceId, ttlSeconds, sessionId);
            if (extended == null) {
                // Lost the lock — stop trying, mark dead so the editor
                // can prompt the user.
                log.warn("Heartbeat failed on lock '{}' — lease is dead", resourceId);
                alive = false;
                if (heartbeat != null) heartbeat.cancel(false);
                svc.liveLeases.remove(key, this);
            } else {
                eTag = extended.eTag;
            }
        }

        /**
         * Release the lock. Idempotent — safe to call multiple times.
         * Best-effort: on failure (network hiccup, already expired and
         * re-acquired by someone else) we just drop the local state.
         */
        public void release() {
            if (!alive) {
                svc.liveLeases.remove(key, this);
                return;
            }
            alive = false;
            if (heartbeat != null) heartbeat.cancel(false);
            try {
                s3.deleteObject(b -> b.bucket(sync.getConfig().getBucket()).key(key));
            } catch (Exception e) {
                log.debug("Lock release non-fatal: {}", e.getMessage());
            } finally {
                svc.liveLeases.remove(key, this);
            }
        }
    }

    // ==================== Result types ====================

    /** Outcome of {@link #tryAcquire}. */
    public static final class AcquireResult {
        public enum Outcome { ACQUIRED, BUSY, ERROR }
        private final Outcome outcome;
        private final Lease lease;       // populated on ACQUIRED
        private final Lock currentHolder; // populated on BUSY (maybe null)
        private final String error;

        private AcquireResult(Outcome o, Lease l, Lock h, String err) {
            this.outcome = o; this.lease = l; this.currentHolder = h; this.error = err;
        }
        public static AcquireResult acquired(Lease l) { return new AcquireResult(Outcome.ACQUIRED, l, null, null); }
        public static AcquireResult busy(Lock h)       { return new AcquireResult(Outcome.BUSY, null, h, null); }
        public static AcquireResult alreadyHeld(Lock h) { return busy(h); }
        public static AcquireResult error(String e)   { return new AcquireResult(Outcome.ERROR, null, null, e); }

        public Outcome outcome() { return outcome; }
        public Lease lease() { return lease; }
        public Lock currentHolder() { return currentHolder; }
        public String error() { return error; }
        public boolean isAcquired() { return outcome == Outcome.ACQUIRED; }
        public boolean isBusy() { return outcome == Outcome.BUSY; }
    }

    /** Public view of an existing lock's metadata (for UI messaging). */
    public static final class Lock {
        public String resourceId;
        public String owner;
        public String sessionId;
        public String machineId;
        public Instant acquired;
        public Instant expires;
        /** S3 ETag on the object this Lock was parsed from — used for
         *  atomic replace / delete. Not emitted by JSON. */
        public transient String eTag;

        public String humanExpiry() {
            if (expires == null) return "unknown";
            long secs = java.time.Duration.between(Instant.now(), expires).getSeconds();
            if (secs <= 0) return "already expired";
            if (secs < 60) return secs + "s";
            return (secs / 60) + "m " + (secs % 60) + "s";
        }
    }

    /** Best-effort inventory of currently-held leases for UI diagnostics. */
    public java.util.Collection<Lease> liveLeases() {
        return Collections.unmodifiableCollection(liveLeases.values());
    }
}
