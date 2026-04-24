package com.agency.mtacontrol.service.cloud;

/**
 * Discriminated result for AWS calls that need to distinguish "no data"
 * from "couldn't load". Returning bare lists / Optionals blends the two
 * states and the UI ends up showing "No Secondary IPs Found" when the
 * call actually failed with a DNS error.
 *
 * <p>Usage:
 * <pre>
 *   AwsCallResult&lt;List&lt;X&gt;&gt; r = service.fetchSomething();
 *   switch (r.status()) {
 *     case OK            -&gt; render(r.value());
 *     case NETWORK_ERROR -&gt; showRetry("Couldn't reach AWS — " + r.errorMessage());
 *     case ACCESS_DENIED -&gt; showError("Permission denied — " + r.errorMessage());
 *     case RATE_LIMITED  -&gt; showBackoff();
 *     case CANCELLED     -&gt; silentlyIgnore();
 *     case OTHER_ERROR   -&gt; showError(r.errorMessage());
 *   }
 * </pre>
 *
 * <p>Status maps to UX intent, not AWS error codes verbatim. The
 * {@code AwsCallWrapper} normalises SDK exceptions into one of these.
 */
public final class AwsCallResult<T> {

    public enum Status {
        OK,
        /** DNS / connectivity / VPN flake — usually transient, user should retry. */
        NETWORK_ERROR,
        /** AuthFailure, UnauthorizedOperation, expired creds. User action required. */
        ACCESS_DENIED,
        /** Throttling, RequestLimitExceeded. App should back off, not surface loudly. */
        RATE_LIMITED,
        /** User explicitly cancelled. UI should suppress error toasts for this. */
        CANCELLED,
        /** Anything else — surface to user. */
        OTHER_ERROR
    }

    private final Status status;
    private final T value;
    private final String errorMessage;
    private final Throwable cause;

    private AwsCallResult(Status status, T value, String errorMessage, Throwable cause) {
        this.status = status;
        this.value = value;
        this.errorMessage = errorMessage;
        this.cause = cause;
    }

    public static <T> AwsCallResult<T> ok(T value) {
        return new AwsCallResult<>(Status.OK, value, null, null);
    }

    public static <T> AwsCallResult<T> networkError(String msg, Throwable cause) {
        return new AwsCallResult<>(Status.NETWORK_ERROR, null, msg, cause);
    }

    public static <T> AwsCallResult<T> accessDenied(String msg, Throwable cause) {
        return new AwsCallResult<>(Status.ACCESS_DENIED, null, msg, cause);
    }

    public static <T> AwsCallResult<T> rateLimited(String msg, Throwable cause) {
        return new AwsCallResult<>(Status.RATE_LIMITED, null, msg, cause);
    }

    public static <T> AwsCallResult<T> cancelled() {
        return new AwsCallResult<>(Status.CANCELLED, null, "Cancelled", null);
    }

    public static <T> AwsCallResult<T> otherError(String msg, Throwable cause) {
        return new AwsCallResult<>(Status.OTHER_ERROR, null, msg, cause);
    }

    public Status status() { return status; }
    public T value() { return value; }
    public String errorMessage() { return errorMessage; }
    public Throwable cause() { return cause; }

    public boolean isOk() { return status == Status.OK; }
    public boolean isError() { return status != Status.OK && status != Status.CANCELLED; }

    /** Get value or throw {@link AwsCallFailedException} with the friendly
     *  message — escape hatch for call sites that can't yet be refactored
     *  to handle the full discriminated result. Prefer switch on status. */
    public T valueOrThrow() {
        if (status == Status.OK) return value;
        throw new AwsCallFailedException(status, errorMessage, cause);
    }

    /**
     * Typed exception the {@code valueOrThrow} escape hatch raises. Carries
     * the {@link Status} so upstream catch blocks can still branch on the
     * failure class rather than parsing strings.
     */
    public static class AwsCallFailedException extends RuntimeException {
        private final Status status;

        public AwsCallFailedException(Status status, String message, Throwable cause) {
            super(message, cause);
            this.status = status;
        }
        public Status status() { return status; }
    }
}
