package com.agency.mtacontrol.security;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Walks the audit log files in chronological order and verifies each entry's
 * HMAC against the previous entry's hmac. Reports any broken link — which
 * indicates either a modified field or a deleted row.
 *
 * <p>Returns a {@link Result} describing the state: OK, or the first broken
 * link with enough context to show the admin "row N in file X.jsonl fails".
 */
public final class AuditChainVerifier {

    private static final Logger log = LoggerFactory.getLogger(AuditChainVerifier.class);

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            // Tolerant read — don't break on legacy or renamed fields
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);

    private final AuditChainSigner signer;
    private final Path logDirectory;

    /** Mtime-aware cache — {@link #verifyAll()} is O(total-entries) and was
     *  being called from multiple callers (tip recorder, alert engine, witness
     *  checker). Caching by file mtimes gives an O(1) fast path when the log
     *  hasn't actually changed, without going stale when entries are written,
     *  deleted, or tampered with (the tamper case is what we're here to detect). */
    private volatile Result cachedResult;
    private volatile java.util.Map<String, Long> cachedMtimes;

    public AuditChainVerifier(AuditChainSigner signer, Path logDirectory) {
        this.signer = signer;
        this.logDirectory = logDirectory;
    }

    /** Force the next verify to re-scan instead of using the cached result. */
    public synchronized void invalidateCache() {
        cachedResult = null;
        cachedMtimes = null;
    }

    /** Verification result — exposed to callers for UI display. */
    public static final class Result {
        public final boolean ok;
        public final long totalEntries;
        public final long verifiedEntries;
        public final long unsignedEntries;
        /** First broken chain link, if any. Null when {@link #ok} is true. */
        public final String brokenAt;
        public final String reason;

        Result(boolean ok, long total, long verified, long unsigned, String brokenAt, String reason) {
            this.ok = ok;
            this.totalEntries = total;
            this.verifiedEntries = verified;
            this.unsignedEntries = unsigned;
            this.brokenAt = brokenAt;
            this.reason = reason;
        }

        /** Human-friendly one-liner for toast/status display. */
        public String summary() {
            if (ok) {
                return "Chain OK · " + verifiedEntries + " entries verified"
                        + (unsignedEntries > 0 ? " (" + unsignedEntries + " legacy unsigned skipped)" : "");
            }
            return "CHAIN BROKEN · " + reason + (brokenAt != null ? " at " + brokenAt : "");
        }
    }

    /**
     * Walk every audit log file in date order, validating each entry's hmac.
     * Stops at the first broken link and returns immediately.
     *
     * <p>Result is cached for {@link #CACHE_TTL_MS} ms because multiple
     * background services call this frequently and a full walk is O(entries).
     * Callers that need a freshly-verified result can call {@link #invalidateCache()}
     * first.
     */
    public Result verifyAll() {
        // Cache hit: skip the walk when no audit file has changed since last verify
        Result cached = cachedResult;
        java.util.Map<String, Long> cachedMt = cachedMtimes;
        if (cached != null && cachedMt != null && cachedMt.equals(snapshotMtimes())) {
            return cached;
        }
        if (signer == null) {
            return new Result(true, 0, 0, 0, null, "no signer configured");
        }
        List<Path> files;
        try {
            files = new ArrayList<>();
            Files.list(logDirectory)
                    .filter(p -> {
                        String n = p.getFileName().toString();
                        return n.startsWith("audit-") && n.endsWith(".jsonl");
                    })
                    .sorted(Comparator.comparing(p -> p.getFileName().toString()))
                    .forEach(files::add);
        } catch (Exception e) {
            return new Result(false, 0, 0, 0, null, "cannot list audit dir: " + e.getMessage());
        }

        String prevHmac = AuditChainSigner.GENESIS_HMAC;
        long total = 0, verified = 0, unsigned = 0;

        for (Path file : files) {
            List<String> lines;
            try { lines = Files.readAllLines(file); }
            catch (Exception e) { return new Result(false, total, verified, unsigned,
                    file.getFileName().toString(), "cannot read: " + e.getMessage()); }

            int row = 0;
            for (String line : lines) {
                row++;
                String trimmed = line.trim();
                if (trimmed.isEmpty()) continue;
                total++;

                AuditLogger.AuditEntry entry;
                try { entry = MAPPER.readValue(trimmed, AuditLogger.AuditEntry.class); }
                catch (Exception e) {
                    return new Result(false, total, verified, unsigned,
                            file.getFileName() + ":" + row, "malformed JSON: " + e.getMessage());
                }

                // Legacy entries (pre-chain) — no hmac, skip but count
                if (entry.getHmac() == null || entry.getHmac().isBlank()) {
                    unsigned++;
                    continue;
                }

                // Check the prevHmac link
                if (!prevHmac.equals(entry.getPrevHmac())) {
                    return new Result(false, total, verified, unsigned,
                            file.getFileName() + ":" + row,
                            "broken chain link (expected prevHmac=" + shortHmac(prevHmac)
                                    + ", found=" + shortHmac(entry.getPrevHmac()) + ")");
                }

                // Recompute and compare
                byte[] canon = AuditChainSigner.canonicalize(
                        entry.getTimestamp() != null ? entry.getTimestamp().toString() : "",
                        entry.getAction(), entry.getDetails(), entry.getAdditionalData(),
                        entry.getUsername(), entry.getSessionId(),
                        entry.getMachineId(), entry.getRole());
                if (!signer.verify(prevHmac, canon, entry.getHmac())) {
                    return new Result(false, total, verified, unsigned,
                            file.getFileName() + ":" + row,
                            "hmac mismatch — entry fields were modified");
                }

                verified++;
                prevHmac = entry.getHmac();
            }
        }

        log.debug("Audit chain verified: {} entries ({} unsigned legacy)", verified, unsigned);
        Result ok = new Result(true, total, verified, unsigned, null, null);
        cachedResult = ok;
        cachedMtimes = snapshotMtimes();
        return ok;
    }

    /**
     * Cheap snapshot of all audit files' identity — a composite of mtime-ms
     * and file size. Size catches changes within the same filesystem mtime
     * tick (some filesystems round to seconds). Used for the cache-validity
     * check: if any entry differs from the last full verify, we re-walk.
     */
    private java.util.Map<String, Long> snapshotMtimes() {
        java.util.Map<String, Long> out = new java.util.HashMap<>();
        try (java.util.stream.Stream<Path> stream = Files.list(logDirectory)) {
            stream.filter(p -> {
                String n = p.getFileName().toString();
                return n.startsWith("audit-") && n.endsWith(".jsonl");
            }).forEach(p -> {
                try {
                    long mtime = Files.getLastModifiedTime(p).toMillis();
                    long size = Files.size(p);
                    // Fold size into the key so mtime-round-trips can't hide a change
                    out.put(p.getFileName().toString(), mtime * 1_000_003L + size);
                } catch (Exception ignored) {}
            });
        } catch (Exception ignored) {}
        return out;
    }

    private static String shortHmac(String h) {
        if (h == null) return "null";
        return h.length() > 12 ? h.substring(0, 12) + "…" : h;
    }
}
