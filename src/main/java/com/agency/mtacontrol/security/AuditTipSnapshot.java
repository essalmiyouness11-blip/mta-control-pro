package com.agency.mtacontrol.security;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.Instant;

/**
 * Immutable snapshot of the audit chain's state at a point in time. Written
 * to {@code audit-tips.jsonl} periodically and compared against the live
 * chain on startup to detect silent trailing deletion — a rogue admin
 * wiping the last N entries after the previous snapshot.
 *
 * <p>Unlike the HMAC chain (which detects <em>modifications</em>), snapshots
 * detect <em>truncations</em>: if the current chain has fewer entries than
 * the last snapshot, something was deleted.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class AuditTipSnapshot {

    private Instant timestamp;
    /** Total number of signed audit entries at snapshot time. */
    private long count;
    /** The hmac of the last signed entry — the "tip" of the chain. */
    private String tipHmac;
    /** Machine ID that took the snapshot (for multi-machine debugging). */
    private String machineId;
    /** User logged in at snapshot time (may be null). */
    private String username;
    /** Reason the snapshot was taken — "periodic", "startup", "shutdown", "manual". */
    private String trigger;

    public AuditTipSnapshot() {}

    public AuditTipSnapshot(Instant timestamp, long count, String tipHmac,
                             String machineId, String username, String trigger) {
        this.timestamp = timestamp;
        this.count = count;
        this.tipHmac = tipHmac;
        this.machineId = machineId;
        this.username = username;
        this.trigger = trigger;
    }

    public Instant getTimestamp() { return timestamp; }
    public void setTimestamp(Instant timestamp) { this.timestamp = timestamp; }

    public long getCount() { return count; }
    public void setCount(long count) { this.count = count; }

    public String getTipHmac() { return tipHmac; }
    public void setTipHmac(String tipHmac) { this.tipHmac = tipHmac; }

    public String getMachineId() { return machineId; }
    public void setMachineId(String machineId) { this.machineId = machineId; }

    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }

    public String getTrigger() { return trigger; }
    public void setTrigger(String trigger) { this.trigger = trigger; }

    /** Short witness string — "count=247 tip=a3b9c1… at 2025-04-16T14:30Z". */
    public String witness() {
        String shortHmac = tipHmac == null ? "null"
                : tipHmac.length() > 12 ? tipHmac.substring(0, 12) + "…" : tipHmac;
        return "count=" + count + " tip=" + shortHmac + " at " + timestamp;
    }
}
