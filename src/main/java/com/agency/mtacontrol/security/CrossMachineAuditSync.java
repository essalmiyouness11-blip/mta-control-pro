package com.agency.mtacontrol.security;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.agency.mtacontrol.service.sync.S3SyncService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

/**
 * Cross-machine audit log synchronization. Periodically pushes this machine's
 * recent audit entries to S3 under {@code /audit/&lt;machineId&gt;/...} and
 * pulls every other machine's entries into an in-memory cache. The Team
 * Activity Dashboard reads from this aggregator so admins see work done by
 * team members on other machines — the missing piece of the multi-user story.
 *
 * <p>Without this, {@link AuditLogger} only knows about entries written
 * locally, making the dashboard useless when operators work on separate
 * laptops/VMs.
 *
 * <p>Degrades gracefully: if no S3 is configured, the aggregator returns
 * local entries only and nothing changes.
 *
 * <p>Scheduling:
 * <ul>
 *   <li>Push: every {@link #PUSH_INTERVAL_SECONDS} (180s). Uploads the last
 *       24h of local entries — small enough to be cheap, frequent enough
 *       that admin dashboards show work within ~3 min of it happening.</li>
 *   <li>Pull: every {@link #PULL_INTERVAL_SECONDS} (120s). Downloads all
 *       remote machines' audit files, parses them, and caches in memory.</li>
 * </ul>
 */
public final class CrossMachineAuditSync {

    private static final Logger log = LoggerFactory.getLogger(CrossMachineAuditSync.class);

    public static final long PUSH_INTERVAL_SECONDS = 180;
    public static final long PULL_INTERVAL_SECONDS = 120;

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);

    private static final CrossMachineAuditSync INSTANCE = new CrossMachineAuditSync();

    private volatile S3SyncService s3;
    private ScheduledExecutorService scheduler;

    /** Cached remote entries — updated on pull, read by the dashboard.
     *  Capped at {@link #REMOTE_CACHE_MAX} to bound heap on large teams. */
    private static final int REMOTE_CACHE_MAX = 5000;
    private final AtomicReference<List<AuditLogger.AuditEntry>> remoteCache =
            new AtomicReference<>(Collections.emptyList());

    /** Last successful pull time (UI hint). */
    private volatile Instant lastPullAt;
    /** Last successful push time. */
    private volatile Instant lastPushAt;
    /** Machines seen on last pull. */
    private volatile int lastMachineCount;

    /** Memoized merged+sorted result — key is (limit, daysBack) and is
     *  invalidated on every remoteCache update. Avoids O(n log n) resort
     *  per caller when dashboard + alert engine share the same window. */
    private static final long MERGE_CACHE_TTL_MS = 30_000;
    private volatile List<AuditLogger.AuditEntry> mergedCache;
    private volatile long mergedCacheAt;
    private volatile int mergedCacheLimit;
    private volatile int mergedCacheDays;

    private CrossMachineAuditSync() {}

    public static CrossMachineAuditSync get() { return INSTANCE; }

    /**
     * Start periodic push + pull. Idempotent; calling again restarts with a
     * fresh schedule. Safe to call before S3 init — the service will no-op
     * until {@code s3Service.isInitialized()} returns true.
     */
    public synchronized void start(S3SyncService s3Service) {
        stop();
        if (com.agency.mtacontrol.service.FeatureFlags.teamFeaturesDisabled()) {
            log.info("Cross-machine audit sync disabled via -Dmtacontrol.disableTeamFeatures");
            return;
        }
        this.s3 = s3Service;
        if (s3Service == null) {
            log.info("Cross-machine audit sync disabled — no S3 service");
            return;
        }
        scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "cross-machine-audit-sync");
            t.setDaemon(true);
            // Low priority — this work must never compete with user interactions
            t.setPriority(Thread.MIN_PRIORITY);
            return t;
        });
        // Stagger push/pull by a few seconds to avoid clustering network traffic
        // Staggered initial delays — give the UI 60-90s to settle after launch
        // before this starts competing for CPU + network.
        scheduler.scheduleAtFixedRate(this::safePush, 90, PUSH_INTERVAL_SECONDS, TimeUnit.SECONDS);
        scheduler.scheduleAtFixedRate(this::safePull, 60, PULL_INTERVAL_SECONDS, TimeUnit.SECONDS);
        log.info("Cross-machine audit sync started (push every {}s, pull every {}s)",
                PUSH_INTERVAL_SECONDS, PULL_INTERVAL_SECONDS);
    }

    public synchronized void stop() {
        if (scheduler != null) {
            scheduler.shutdownNow();
            scheduler = null;
        }
    }

    /** Force an immediate pull — used by the dashboard's manual Refresh. */
    public void pullNow() {
        if (scheduler == null) return;
        scheduler.execute(this::safePull);
    }

    /**
     * Merged view of recent entries: local + cached remote, sorted newest-first,
     * trimmed to {@code limit}. Always returns local entries if present —
     * remote is additive. Returns just local if sync is disabled.
     */
    public List<AuditLogger.AuditEntry> getAllRecentEntries(int limit, int daysBack) {
        // Memoized: same (limit, daysBack) within MERGE_CACHE_TTL_MS returns the
        // cached merged+sorted list. Dashboard + alert engine share the same
        // window, so this eliminates redundant sorts.
        long now = System.currentTimeMillis();
        List<AuditLogger.AuditEntry> cached = mergedCache;
        if (cached != null
                && limit == mergedCacheLimit
                && daysBack == mergedCacheDays
                && now - mergedCacheAt < MERGE_CACHE_TTL_MS) {
            return cached;
        }

        List<AuditLogger.AuditEntry> local;
        try {
            local = AuditLogger.getInstance().getRecentEntries(limit * 3, daysBack);
        } catch (Exception e) {
            local = Collections.emptyList();
        }
        List<AuditLogger.AuditEntry> remote = remoteCache.get();

        List<AuditLogger.AuditEntry> merged = new ArrayList<>(local.size() + remote.size());
        merged.addAll(local);
        merged.addAll(remote);
        merged.sort((a, b) -> {
            if (a.getTimestamp() == null && b.getTimestamp() == null) return 0;
            if (a.getTimestamp() == null) return 1;
            if (b.getTimestamp() == null) return -1;
            return b.getTimestamp().compareTo(a.getTimestamp());
        });
        List<AuditLogger.AuditEntry> result = merged.size() > limit
                ? new ArrayList<>(merged.subList(0, limit))
                : merged;

        mergedCache = result;
        mergedCacheAt = now;
        mergedCacheLimit = limit;
        mergedCacheDays = daysBack;
        return result;
    }

    /** Invalidate the merge cache so the next caller re-materializes. Called on pull. */
    private void invalidateMergeCache() {
        mergedCache = null;
        mergedCacheAt = 0;
    }

    /** For UI status display. */
    public Instant getLastPullAt() { return lastPullAt; }
    public Instant getLastPushAt() { return lastPushAt; }
    public int getLastMachineCount() { return lastMachineCount; }

    // ──────────────── Internals ────────────────

    private void safePush() {
        try {
            if (s3 == null || !s3.isInitialized()) return;
            // Skip entirely when network is down — otherwise this thread hangs
            // waiting on DNS/socket timeouts and piles up S3 calls.
            if (!com.agency.mtacontrol.service.NetworkHealthMonitor.getInstance().isNetworkAvailable()) return;
            // Push the last 24h of local entries — small, frequent, and enough
            // for near-real-time admin visibility.
            List<String> lines = AuditLogger.getInstance()
                    .exportEntriesSince(Instant.now().minusSeconds(24 * 3600));
            if (lines.isEmpty()) {
                log.debug("No local audit entries to push");
                return;
            }
            String machineId = LicenseManager.getMachineId();
            s3.pushAuditEntries(lines, machineId != null ? machineId : "unknown");
            lastPushAt = Instant.now();
        } catch (Exception e) {
            log.warn("Audit push failed: {}", e.getMessage());
        }
    }

    private void safePull() {
        try {
            if (s3 == null || !s3.isInitialized()) return;
            if (!com.agency.mtacontrol.service.NetworkHealthMonitor.getInstance().isNetworkAvailable()) return;
            Map<String, List<String>> remoteByMachine = s3.pullAuditEntries();
            List<AuditLogger.AuditEntry> parsed = new ArrayList<>();
            for (List<String> lines : remoteByMachine.values()) {
                for (String line : lines) {
                    try {
                        AuditLogger.AuditEntry entry = MAPPER.readValue(line, AuditLogger.AuditEntry.class);
                        parsed.add(entry);
                    } catch (Exception parseErr) {
                        // Skip malformed entries — don't fail the whole pull
                    }
                }
            }
            // Optional: de-duplicate by (ts, user, action, details) — simple heuristic
            List<AuditLogger.AuditEntry> deduped = parsed.stream()
                    .distinct()
                    .collect(Collectors.toList());
            // Hard cap to keep memory bounded on large teams — newest entries
            // win. Without this, a 20-machine team running bulk ops can push
            // hundreds of thousands of entries into the heap.
            if (deduped.size() > REMOTE_CACHE_MAX) {
                deduped.sort((a, b) -> {
                    if (a.getTimestamp() == null && b.getTimestamp() == null) return 0;
                    if (a.getTimestamp() == null) return 1;
                    if (b.getTimestamp() == null) return -1;
                    return b.getTimestamp().compareTo(a.getTimestamp());
                });
                deduped = new ArrayList<>(deduped.subList(0, REMOTE_CACHE_MAX));
            }
            remoteCache.set(deduped);
            invalidateMergeCache();
            lastPullAt = Instant.now();
            lastMachineCount = remoteByMachine.size();
            log.info("Pulled {} audit entries from {} remote machine(s)",
                    deduped.size(), remoteByMachine.size());
        } catch (Exception e) {
            log.warn("Audit pull failed: {}", e.getMessage());
        }
    }
}
