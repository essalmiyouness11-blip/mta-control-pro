package com.agency.mtacontrol.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * Circuit breaker pattern for protecting against cascading failures.
 *
 * States:
 * - CLOSED: Normal operation, requests pass through. Failures are counted.
 * - OPEN: Failures exceeded threshold. All requests are blocked for a cooldown period.
 * - HALF_OPEN: After cooldown, one test request is allowed. Success → CLOSED, Failure → OPEN.
 */
public class CircuitBreaker {

    private static final Logger log = LoggerFactory.getLogger(CircuitBreaker.class);

    public enum State { CLOSED, OPEN, HALF_OPEN }

    private final String name;
    private final int failureThreshold;
    private final long cooldownMs;

    private volatile State state = State.CLOSED;
    private final AtomicInteger failureCount = new AtomicInteger(0);
    private final AtomicInteger successCount = new AtomicInteger(0);
    private volatile long lastFailureTime = 0;
    private volatile long openedAt = 0;

    /**
     * Create a circuit breaker with default settings (5 failures, 30s cooldown).
     */
    public CircuitBreaker(String name) {
        this(name, 5, 30_000);
    }

    /**
     * Create a circuit breaker with custom settings.
     *
     * @param name              Identifier for logging
     * @param failureThreshold  Number of consecutive failures before opening
     * @param cooldownMs        Time in ms to wait before allowing a test request
     */
    public CircuitBreaker(String name, int failureThreshold, long cooldownMs) {
        this.name = name;
        this.failureThreshold = failureThreshold;
        this.cooldownMs = cooldownMs;
    }

    /**
     * Check if a request should be allowed to proceed.
     */
    public boolean allowRequest() {
        switch (state) {
            case CLOSED:
                return true;

            case OPEN:
                // Check if cooldown period has elapsed
                if (System.currentTimeMillis() - openedAt >= cooldownMs) {
                    state = State.HALF_OPEN;
                    log.info("[{}] Circuit breaker HALF_OPEN — allowing test request", name);
                    return true;
                }
                return false;

            case HALF_OPEN:
                // Only one test request at a time (first caller wins)
                return true;

            default:
                return true;
        }
    }

    /**
     * Record a successful operation. Resets failure count and closes the circuit.
     */
    public void recordSuccess() {
        successCount.incrementAndGet();
        if (state == State.HALF_OPEN) {
            log.info("[{}] Circuit breaker CLOSED — test request succeeded", name);
        }
        failureCount.set(0);
        state = State.CLOSED;
    }

    /**
     * Record a failed operation. May trip the circuit breaker to OPEN state.
     */
    public void recordFailure() {
        lastFailureTime = System.currentTimeMillis();
        int failures = failureCount.incrementAndGet();

        if (state == State.HALF_OPEN) {
            // Test request failed — reopen
            state = State.OPEN;
            openedAt = System.currentTimeMillis();
            log.warn("[{}] Circuit breaker OPEN — test request failed (cooldown: {}ms)", name, cooldownMs);
        } else if (failures >= failureThreshold && state == State.CLOSED) {
            state = State.OPEN;
            openedAt = System.currentTimeMillis();
            log.warn("[{}] Circuit breaker OPEN — {} consecutive failures (threshold: {}, cooldown: {}ms)",
                    name, failures, failureThreshold, cooldownMs);
        }
    }

    /**
     * Get current state.
     */
    public State getState() {
        // Auto-transition from OPEN to HALF_OPEN if cooldown elapsed
        if (state == State.OPEN && System.currentTimeMillis() - openedAt >= cooldownMs) {
            state = State.HALF_OPEN;
        }
        return state;
    }

    /**
     * Force reset to CLOSED state.
     */
    public void reset() {
        failureCount.set(0);
        state = State.CLOSED;
        log.info("[{}] Circuit breaker manually reset to CLOSED", name);
    }

    /**
     * Get the number of consecutive failures.
     */
    public int getFailureCount() {
        return failureCount.get();
    }

    /**
     * Get the total number of successful operations since last reset.
     */
    public int getSuccessCount() {
        return successCount.get();
    }

    /**
     * Get remaining cooldown time in ms (0 if not in OPEN state).
     */
    public long getRemainingCooldownMs() {
        if (state != State.OPEN) return 0;
        long elapsed = System.currentTimeMillis() - openedAt;
        return Math.max(0, cooldownMs - elapsed);
    }

    public String getName() {
        return name;
    }

    @Override
    public String toString() {
        return String.format("CircuitBreaker[%s, state=%s, failures=%d/%d]",
                name, state, failureCount.get(), failureThreshold);
    }
}
