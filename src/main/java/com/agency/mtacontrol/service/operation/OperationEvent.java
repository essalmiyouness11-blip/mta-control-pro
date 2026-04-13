package com.agency.mtacontrol.service.operation;

import java.time.Instant;

/**
 * Immutable record of a single state transition on a {@link Target}.
 * Appended to {@link ExecutionState#getEvents()} on every target transition,
 * providing a typed audit trail that powers:
 * <ul>
 *   <li><b>Retry failed</b> — filter events for {@code newState == FAILED},
 *       collect their target IDs, replay only those targets</li>
 *   <li><b>History replay</b> — walk the event list to reconstruct the
 *       execution timeline for any past operation</li>
 *   <li><b>Debugging</b> — see exactly when and why each target transitioned</li>
 * </ul>
 *
 * @param time      when the transition happened
 * @param targetId  the target's unique ID
 * @param oldState  state before the transition (null for initial seed)
 * @param newState  state after the transition
 * @param message   human-readable context (e.g. "Released 52.14.200.77")
 */
public record OperationEvent(
        Instant time,
        String targetId,
        Target.State oldState,
        Target.State newState,
        String message
) {
    /** Convenience factory for the common case. */
    public static OperationEvent of(String targetId, Target.State oldState,
                                      Target.State newState, String message) {
        return new OperationEvent(Instant.now(), targetId, oldState, newState, message);
    }
}
