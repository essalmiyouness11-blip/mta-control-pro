package com.agency.mtacontrol.service.job;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Terminal result of a background job. Produced by the work function, stored
 * on the {@link BackgroundJob}, and shown in the operation details view.
 *
 * <p>Use the static factory methods. A result can also carry a typed payload
 * (e.g. a list of renewed IPs) so downstream UI code can act on it without
 * re-fetching.
 */
public class JobResult {

    public enum Outcome { SUCCESS, PARTIAL, FAILURE }

    private final Outcome outcome;
    private final String message;
    private final List<String> errors;
    private final Object payload;

    private JobResult(Outcome outcome, String message, List<String> errors, Object payload) {
        this.outcome = outcome;
        this.message = message != null ? message : "";
        this.errors = errors != null ? List.copyOf(errors) : Collections.emptyList();
        this.payload = payload;
    }

    // ==================== Factories ====================

    public static JobResult success(String message) {
        return new JobResult(Outcome.SUCCESS, message, null, null);
    }

    public static JobResult success(String message, Object payload) {
        return new JobResult(Outcome.SUCCESS, message, null, payload);
    }

    /** Some work succeeded, some failed — details in the errors list. */
    public static JobResult partial(String message, List<String> errors) {
        return new JobResult(Outcome.PARTIAL, message, errors, null);
    }

    public static JobResult partial(String message, List<String> errors, Object payload) {
        return new JobResult(Outcome.PARTIAL, message, errors, payload);
    }

    public static JobResult failure(String message) {
        return new JobResult(Outcome.FAILURE, message, null, null);
    }

    public static JobResult failure(String message, List<String> errors) {
        return new JobResult(Outcome.FAILURE, message, errors, null);
    }

    public static JobResult failure(String message, Throwable cause) {
        List<String> errs = new ArrayList<>();
        if (cause != null) {
            errs.add(cause.getClass().getSimpleName() + ": " + cause.getMessage());
        }
        return new JobResult(Outcome.FAILURE, message, errs, null);
    }

    // ==================== Accessors ====================

    public Outcome getOutcome() { return outcome; }
    public String getMessage() { return message; }
    public List<String> getErrors() { return errors; }
    public Object getPayload() { return payload; }

    public boolean isSuccess() { return outcome == Outcome.SUCCESS; }
    public boolean isPartial() { return outcome == Outcome.PARTIAL; }
    public boolean isFailure() { return outcome == Outcome.FAILURE; }

    /** Typed payload accessor with safe cast. Returns null if payload is not assignable. */
    @SuppressWarnings("unchecked")
    public <T> T getPayload(Class<T> type) {
        if (payload != null && type.isInstance(payload)) {
            return (T) payload;
        }
        return null;
    }
}
