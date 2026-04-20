package com.agency.mtacontrol.security;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.Instant;

/**
 * Serializable record of a client's liveness. Written every 30s to
 * {@code sessions/&lt;username&gt;.heartbeat} so other admins can see
 * "who's working right now" in the Team Dashboard.
 *
 * <p>Stale heartbeats (older than ~90s) indicate the user has closed the
 * app or lost network. The file is deleted on clean logout.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class SessionHeartbeat {

    /** Username of the client. */
    private String username;
    /** Unique session ID — distinguishes concurrent sessions by the same user. */
    private String sessionId;
    /** Machine identifier — helpful for "Alice is on her work laptop and her home desktop". */
    private String machineId;
    /** Last heartbeat time. */
    private Instant lastHeartbeat;
    /** When the session started. */
    private Instant startedAt;
    /** Monotonic tick count since session start — useful for debugging stuck clients. */
    private long tickCount;

    public SessionHeartbeat() {}

    public SessionHeartbeat(String username, String sessionId, String machineId, Instant startedAt) {
        this.username = username;
        this.sessionId = sessionId;
        this.machineId = machineId;
        this.startedAt = startedAt;
        this.lastHeartbeat = startedAt;
        this.tickCount = 0;
    }

    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }

    public String getSessionId() { return sessionId; }
    public void setSessionId(String sessionId) { this.sessionId = sessionId; }

    public String getMachineId() { return machineId; }
    public void setMachineId(String machineId) { this.machineId = machineId; }

    public Instant getLastHeartbeat() { return lastHeartbeat; }
    public void setLastHeartbeat(Instant lastHeartbeat) { this.lastHeartbeat = lastHeartbeat; }

    public Instant getStartedAt() { return startedAt; }
    public void setStartedAt(Instant startedAt) { this.startedAt = startedAt; }

    public long getTickCount() { return tickCount; }
    public void setTickCount(long tickCount) { this.tickCount = tickCount; }

    /**
     * Returns true if the heartbeat is fresh (within the given staleness window).
     * Default window used by callers is typically 90 seconds (3× heartbeat interval).
     */
    public boolean isFresh(long stalenessSeconds) {
        if (lastHeartbeat == null) return false;
        long age = java.time.Duration.between(lastHeartbeat, Instant.now()).getSeconds();
        return age < stalenessSeconds;
    }
}
