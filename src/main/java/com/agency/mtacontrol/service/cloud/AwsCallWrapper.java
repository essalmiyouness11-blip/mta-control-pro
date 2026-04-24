package com.agency.mtacontrol.service.cloud;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.services.ec2.model.Ec2Exception;

import java.time.Duration;
import java.util.concurrent.Callable;

/**
 * Uniform wrapper around AWS SDK calls that returns an
 * {@link AwsCallResult} instead of throwing. Does three things the SDK's
 * default retry policy doesn't:
 *
 * <ol>
 *   <li><b>App-level retry with exponential backoff + jitter</b> — the
 *       SDK retries 3× at ~20ms apart; a 1s VPN DNS hiccup blows through
 *       all of them. This wrapper adds 3 more tries at 300ms / 900ms /
 *       2500ms to survive the common transient-network window.</li>
 *   <li><b>Classify failures into UX buckets</b> — NETWORK / ACCESS /
 *       RATE / OTHER. Callers branch on intent, not string-match on
 *       error codes.</li>
 *   <li><b>Never swallow exceptions silently</b> — the historical pattern
 *       (catch + log + return empty list) conflates "no data" with
 *       "couldn't load". This wrapper forces callers to handle both.</li>
 * </ol>
 *
 * <p>Use from AWS service methods:
 * <pre>
 *   public AwsCallResult&lt;List&lt;Instance&gt;&gt; listInstances() {
 *       return AwsCallWrapper.call("list-instances", () -&gt; {
 *           DescribeInstancesResponse resp = ec2.describeInstances(...);
 *           return flatten(resp);
 *       });
 *   }
 * </pre>
 */
public final class AwsCallWrapper {

    private static final Logger log = LoggerFactory.getLogger(AwsCallWrapper.class);

    /** Retry delays for transient failures. 3 attempts spaced to cover
     *  the common 1-3 second VPN / DNS hiccup window. */
    private static final Duration[] BACKOFFS = {
            Duration.ofMillis(300),
            Duration.ofMillis(900),
            Duration.ofMillis(2500),
    };

    private AwsCallWrapper() {}

    /**
     * Invoke {@code call}, retrying on transient network failures with
     * exponential backoff. Non-transient failures (access denied, bad
     * request) don't retry.
     *
     * @param label  short identifier for logs, e.g. "describe-instances"
     * @param call   the AWS SDK call
     * @return       a discriminated result
     */
    public static <T> AwsCallResult<T> call(String label, Callable<T> call) {
        Throwable lastCause = null;
        for (int attempt = 0; attempt <= BACKOFFS.length; attempt++) {
            try {
                T value = call.call();
                if (attempt > 0) {
                    log.info("AWS call '{}' succeeded on attempt {}", label, attempt + 1);
                }
                return AwsCallResult.ok(value);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                return AwsCallResult.cancelled();
            } catch (java.util.concurrent.CancellationException ce) {
                return AwsCallResult.cancelled();
            } catch (Throwable t) {
                lastCause = t;
                Classification c = classify(t);
                if (!c.retryable || attempt == BACKOFFS.length) {
                    return toResult(c, t);
                }
                // Retryable — back off and try again
                Duration sleep = BACKOFFS[attempt];
                log.debug("AWS call '{}' failed (attempt {}): {} — retrying in {}ms",
                        label, attempt + 1, t.getMessage(), sleep.toMillis());
                try {
                    Thread.sleep(sleep.toMillis() + (long) (Math.random() * 150));
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    return AwsCallResult.cancelled();
                }
            }
        }
        return toResult(classify(lastCause), lastCause);
    }

    // ==================== Classification ====================

    private record Classification(AwsCallResult.Status status, boolean retryable, String friendlyMessage) {}

    /**
     * Classify a thrown Throwable into UX status + retryability.
     *
     * <p>Retry logic follows the AWS SDK's transient-error taxonomy:
     * network errors (DNS, timeout, SSL) retry. AccessDenied / 4xx
     * user-error does not retry. Throttling retries but signals
     * RATE_LIMITED to callers so they can back off UI-side.
     */
    private static Classification classify(Throwable t) {
        // Walk the cause chain — SDK wraps network errors deep
        Throwable cause = t;
        while (cause != null) {
            if (cause instanceof java.net.UnknownHostException) {
                return new Classification(AwsCallResult.Status.NETWORK_ERROR, true,
                        "DNS resolution failed — check network / VPN");
            }
            if (cause instanceof java.net.SocketTimeoutException) {
                return new Classification(AwsCallResult.Status.NETWORK_ERROR, true,
                        "Connection timed out — network is slow or unreachable");
            }
            if (cause instanceof java.net.SocketException) {
                return new Classification(AwsCallResult.Status.NETWORK_ERROR, true,
                        "Network connection lost");
            }
            if (cause instanceof java.net.ConnectException) {
                return new Classification(AwsCallResult.Status.NETWORK_ERROR, true,
                        "Cannot connect to AWS — check network");
            }
            if (cause instanceof javax.net.ssl.SSLException) {
                return new Classification(AwsCallResult.Status.NETWORK_ERROR, true,
                        "SSL/TLS error — check network or proxy");
            }
            if (cause instanceof java.util.concurrent.TimeoutException) {
                return new Classification(AwsCallResult.Status.NETWORK_ERROR, true,
                        "AWS call timed out");
            }
            cause = cause.getCause();
        }

        // Then AWS service errors with codes
        if (t instanceof Ec2Exception ee && ee.awsErrorDetails() != null) {
            String code = ee.awsErrorDetails().errorCode();
            String msg = ee.awsErrorDetails().errorMessage();
            if (code == null) code = "UnknownAwsError";
            switch (code) {
                case "UnauthorizedOperation":
                case "AuthFailure":
                    return new Classification(AwsCallResult.Status.ACCESS_DENIED, false,
                            "Permission denied — " + msg);
                case "Throttling":
                case "RequestLimitExceeded":
                    return new Classification(AwsCallResult.Status.RATE_LIMITED, true,
                            "AWS rate limit — retrying automatically");
                case "InternalError":
                case "ServiceUnavailable":
                    return new Classification(AwsCallResult.Status.OTHER_ERROR, true,
                            "AWS service temporarily unavailable");
                default:
                    return new Classification(AwsCallResult.Status.OTHER_ERROR, false,
                            code + ": " + msg);
            }
        }

        // STS / other AWS SDK exceptions that aren't Ec2Exception but match
        // the same pattern
        if (t instanceof software.amazon.awssdk.awscore.exception.AwsServiceException ase
                && ase.awsErrorDetails() != null) {
            String code = ase.awsErrorDetails().errorCode();
            String msg = ase.awsErrorDetails().errorMessage();
            if ("AuthFailure".equals(code) || "UnauthorizedOperation".equals(code)
                    || "AccessDenied".equals(code) || "AccessDeniedException".equals(code)
                    || "ExpiredToken".equals(code) || "ExpiredTokenException".equals(code)) {
                return new Classification(AwsCallResult.Status.ACCESS_DENIED, false,
                        "Permission denied — " + msg);
            }
            if ("Throttling".equals(code) || "ThrottlingException".equals(code)
                    || "TooManyRequestsException".equals(code)) {
                return new Classification(AwsCallResult.Status.RATE_LIMITED, true,
                        "AWS rate limit — retrying automatically");
            }
            return new Classification(AwsCallResult.Status.OTHER_ERROR, false,
                    (code == null ? "" : code + ": ") + msg);
        }

        // SDK's own wrapped client exception — usually transient
        if (t instanceof software.amazon.awssdk.core.exception.SdkClientException) {
            return new Classification(AwsCallResult.Status.NETWORK_ERROR, true,
                    "AWS client error: " + t.getMessage());
        }

        return new Classification(AwsCallResult.Status.OTHER_ERROR, false,
                t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage());
    }

    private static <T> AwsCallResult<T> toResult(Classification c, Throwable t) {
        return switch (c.status) {
            case NETWORK_ERROR -> AwsCallResult.networkError(c.friendlyMessage, t);
            case ACCESS_DENIED -> AwsCallResult.accessDenied(c.friendlyMessage, t);
            case RATE_LIMITED -> AwsCallResult.rateLimited(c.friendlyMessage, t);
            case CANCELLED -> AwsCallResult.cancelled();
            case OTHER_ERROR -> AwsCallResult.otherError(c.friendlyMessage, t);
            case OK -> throw new IllegalStateException("OK classification with Throwable");
        };
    }
}
