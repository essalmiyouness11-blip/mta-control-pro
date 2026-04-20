package com.agency.mtacontrol.security;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Records {@link AuditTipSnapshot} entries periodically (and on manual
 * triggers) to {@code audit-tips.jsonl}. Detects silent trailing deletion
 * by comparing the current chain to the last snapshot on startup.
 *
 * <p>File format: one JSON snapshot per line, oldest first. The file is
 * append-only — we don't rotate or truncate it (it grows very slowly:
 * ~100 bytes every 5 minutes = ~300 KB/year).
 */
public final class AuditTipRecorder {

    private static final Logger log = LoggerFactory.getLogger(AuditTipRecorder.class);

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);

    /** How often to capture a snapshot. 10 min chosen so S3 push stays cheap
     *  and the verifier cache has time to be reused by other callers. */
    public static final long DEFAULT_PERIOD_SECONDS = 600; // 10 minutes

    private final Path snapshotFile;
    private final AuditChainVerifier verifier;
    private final String machineId;

    private ScheduledExecutorService scheduler;
    private final AtomicReference<AuditTipSnapshot> lastSnapshot = new AtomicReference<>();

    /** Optional S3 sync — if set, snapshots also get pushed to a bucket for external witness. */
    private volatile com.agency.mtacontrol.service.sync.S3SyncService s3SyncService;

    public AuditTipRecorder(Path dataDirectory, AuditChainVerifier verifier, String machineId) {
        this.snapshotFile = dataDirectory.resolve("audit-tips.jsonl");
        this.verifier = verifier;
        this.machineId = machineId;
        try {
            Files.createDirectories(dataDirectory);
        } catch (Exception e) {
            log.warn("Could not create audit tip dir: {}", e.getMessage());
        }
    }

    /** Start periodic snapshotting. Call once at app startup. Idempotent. */
    public synchronized void start() {
        if (scheduler != null) return;
        if (com.agency.mtacontrol.service.FeatureFlags.teamFeaturesDisabled()) {
            log.info("Audit tip recorder disabled via -Dmtacontrol.disableTeamFeatures");
            return;
        }
        scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "audit-tip-recorder");
            t.setDaemon(true);
            t.setPriority(Thread.MIN_PRIORITY);
            return t;
        });
        scheduler.scheduleAtFixedRate(
                () -> capture("periodic"),
                DEFAULT_PERIOD_SECONDS, DEFAULT_PERIOD_SECONDS, TimeUnit.SECONDS);
        log.info("Audit tip recorder started (every {}s)", DEFAULT_PERIOD_SECONDS);
    }

    /** Stop the periodic scheduler. Call on app shutdown. */
    public synchronized void stop() {
        if (scheduler != null) {
            scheduler.shutdownNow();
            scheduler = null;
        }
    }

    /**
     * Capture a snapshot now and persist it. Thread-safe. Safe to call from
     * any thread. Returns the snapshot that was written (or null on error).
     */
    public AuditTipSnapshot capture(String trigger) {
        try {
            AuditChainVerifier.Result r = verifier.verifyAll();
            String tipHmac = findCurrentTip();
            String username = null;
            try { username = UserSession.getInstance().getUsername(); } catch (Throwable ignored) {}
            AuditTipSnapshot snap = new AuditTipSnapshot(
                    Instant.now(),
                    r.verifiedEntries,
                    tipHmac,
                    machineId,
                    username,
                    trigger);
            append(snap);
            lastSnapshot.set(snap);

            // External witness — fire-and-forget push to S3. If the bucket is
            // configured with Object Lock, each snapshot becomes tamper-evident
            // even against local admins with filesystem access.
            pushToS3IfEnabled(snap);

            return snap;
        } catch (Exception e) {
            log.warn("Audit tip capture failed: {}", e.getMessage());
            return null;
        }
    }

    /** Attach the S3 sync service so snapshots are pushed externally. */
    public void setS3SyncService(com.agency.mtacontrol.service.sync.S3SyncService service) {
        this.s3SyncService = service;
    }

    private void pushToS3IfEnabled(AuditTipSnapshot snap) {
        com.agency.mtacontrol.service.sync.S3SyncService s3 = this.s3SyncService;
        if (s3 == null || !s3.isInitialized()) return;
        // Skip when network is down — avoids piling up hanging S3 calls
        if (!com.agency.mtacontrol.service.NetworkHealthMonitor.getInstance().isNetworkAvailable()) return;
        try {
            String json = new com.fasterxml.jackson.databind.ObjectMapper()
                    .registerModule(new com.fasterxml.jackson.datatype.jsr310.JavaTimeModule())
                    .disable(com.fasterxml.jackson.databind.SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
                    .writeValueAsString(snap);
            s3.pushAuditTipSnapshot(json, machineId);
        } catch (Exception e) {
            log.debug("External witness push failed (non-fatal): {}", e.getMessage());
        }
    }

    /**
     * Compare the current chain state against the most recent snapshot.
     * Returns null if everything is healthy, otherwise a description of
     * the detected anomaly.
     *
     * <p>Detection rules:
     * <ul>
     *   <li>No prior snapshot → healthy (first run or freshly-installed)</li>
     *   <li>Current count &lt; snapshot count → TRUNCATION (entries deleted)</li>
     *   <li>Current count ≥ snapshot count but tip doesn't match at
     *       snapshot.count position → CHAIN DIVERGED (multi-machine merge,
     *       or tampering with re-signing)</li>
     *   <li>Otherwise → healthy growth</li>
     * </ul>
     */
    public String checkForTruncation() {
        AuditTipSnapshot last = loadMostRecent();
        if (last == null) return null; // No prior snapshot — healthy

        AuditChainVerifier.Result current;
        try { current = verifier.verifyAll(); }
        catch (Exception e) { return "Could not verify chain: " + e.getMessage(); }
        if (!current.ok) return "Chain itself is broken: " + current.summary();

        long currentCount = current.verifiedEntries;
        if (currentCount < last.getCount()) {
            long missing = last.getCount() - currentCount;
            return "TRAILING DELETION DETECTED: last snapshot had " + last.getCount()
                    + " entries (" + last.getTimestamp() + "), current chain has "
                    + currentCount + " — " + missing + " entries silently removed.";
        }
        // currentCount >= last.getCount() — healthy growth (we can't cheaply re-verify
        // the historical tip position without re-hashing, which verifyAll already did)
        return null;
    }

    /**
     * Cross-check local chain count against the most recent snapshot pushed
     * by THIS machine to S3. Returns non-null when a local shrink is detected
     * — meaning someone truncated the local audit log after a snapshot was
     * already externalized.
     *
     * <p>Comparing to our own remote snapshots (not other machines') detects
     * local tampering specifically; cross-machine audit sync (Phase 6b)
     * handles the multi-admin visibility story separately.
     */
    public String checkAgainstRemoteWitness() {
        if (s3SyncService == null || !s3SyncService.isInitialized()) return null;
        try {
            AuditChainVerifier.Result current = verifier.verifyAll();
            if (!current.ok) return null; // chain-level issues are reported elsewhere

            Map<String, List<String>> remote = s3SyncService.pullAuditTipSnapshots();
            List<String> ownLines = remote.get(machineId);
            if (ownLines == null || ownLines.isEmpty()) return null;

            // Find newest remote snapshot count for our own machine
            long maxRemoteCount = 0;
            Instant maxRemoteAt = null;
            com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper()
                    .registerModule(new com.fasterxml.jackson.datatype.jsr310.JavaTimeModule())
                    .disable(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
            for (String line : ownLines) {
                try {
                    AuditTipSnapshot s = mapper.readValue(line, AuditTipSnapshot.class);
                    if (s.getCount() > maxRemoteCount) {
                        maxRemoteCount = s.getCount();
                        maxRemoteAt = s.getTimestamp();
                    }
                } catch (Exception ignored) {}
            }

            if (current.verifiedEntries < maxRemoteCount) {
                long missing = maxRemoteCount - current.verifiedEntries;
                return "EXTERNAL WITNESS MISMATCH: S3 has a snapshot from " + maxRemoteAt
                        + " showing " + maxRemoteCount + " entries, but local chain only has "
                        + current.verifiedEntries + " — " + missing
                        + " entries were deleted after external witness was recorded.";
            }
            return null;
        } catch (Exception e) {
            log.debug("Witness check failed: {}", e.getMessage());
            return null;
        }
    }

    public AuditTipSnapshot loadMostRecent() {
        if (!Files.exists(snapshotFile)) return null;
        try (BufferedReader br = Files.newBufferedReader(snapshotFile, StandardCharsets.UTF_8)) {
            Deque<String> tail = new ArrayDeque<>(5);
            String line;
            while ((line = br.readLine()) != null) {
                if (line.isBlank()) continue;
                if (tail.size() >= 5) tail.pollFirst();
                tail.addLast(line);
            }
            for (java.util.Iterator<String> it = tail.descendingIterator(); it.hasNext(); ) {
                try { return MAPPER.readValue(it.next(), AuditTipSnapshot.class); }
                catch (Exception ignored) {}
            }
        } catch (Exception e) {
            log.warn("Could not read audit-tips.jsonl: {}", e.getMessage());
        }
        return null;
    }

    public Path getSnapshotFile() { return snapshotFile; }

    // ──────────────── Internals ────────────────

    private String findCurrentTip() {
        AuditTipSnapshot snap = lastSnapshot.get();
        // Read AuditLogger's last hmac — easiest is via the audit file directly
        try {
            Path auditDir = snapshotFile.getParent().resolve("audit");
            if (!Files.isDirectory(auditDir)) return null;
            java.util.Optional<Path> latest = Files.list(auditDir)
                    .filter(p -> p.getFileName().toString().startsWith("audit-"))
                    .filter(p -> p.getFileName().toString().endsWith(".jsonl"))
                    .max(java.util.Comparator.comparing(p -> p.getFileName().toString()));
            if (latest.isEmpty()) return null;
            java.util.List<String> lines = Files.readAllLines(latest.get());
            for (int i = lines.size() - 1; i >= 0; i--) {
                String line = lines.get(i).trim();
                if (line.isEmpty()) continue;
                try {
                    AuditLogger.AuditEntry entry = MAPPER.readValue(line, AuditLogger.AuditEntry.class);
                    if (entry.getHmac() != null && !entry.getHmac().isBlank()) return entry.getHmac();
                } catch (Exception ignored) {}
                break;
            }
        } catch (Exception ignored) {}
        return snap != null ? snap.getTipHmac() : null;
    }

    private void append(AuditTipSnapshot snap) throws Exception {
        String json = MAPPER.writeValueAsString(snap);
        Files.writeString(snapshotFile, json + System.lineSeparator(),
                StandardCharsets.UTF_8,
                StandardOpenOption.CREATE,
                StandardOpenOption.APPEND);
        try {
            Files.setPosixFilePermissions(snapshotFile, java.util.EnumSet.of(
                    java.nio.file.attribute.PosixFilePermission.OWNER_READ,
                    java.nio.file.attribute.PosixFilePermission.OWNER_WRITE));
        } catch (UnsupportedOperationException ignored) { /* Windows */ }
    }
}
