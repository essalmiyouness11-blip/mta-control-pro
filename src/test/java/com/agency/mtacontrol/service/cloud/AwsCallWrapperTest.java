package com.agency.mtacontrol.service.cloud;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Retry / classification behaviour for {@link AwsCallWrapper}. Covers
 * the critical app-layer invariants: transient network errors retry,
 * access-denied doesn't retry, the final classified status matches the
 * exception family the caller threw.
 */
class AwsCallWrapperTest {

    @Test
    void successOnFirstTry_returnsOk() {
        var r = AwsCallWrapper.call("t", () -> "hello");
        assertTrue(r.isOk());
        assertEquals("hello", r.value());
    }

    @Test
    void unknownHost_retriesThenClassifiesAsNetworkError() {
        AtomicInteger attempts = new AtomicInteger();
        var r = AwsCallWrapper.call("t", () -> {
            attempts.incrementAndGet();
            throw new RuntimeException(new java.net.UnknownHostException("sts.amazonaws.com"));
        });
        assertFalse(r.isOk());
        assertEquals(AwsCallResult.Status.NETWORK_ERROR, r.status());
        assertEquals(4, attempts.get(),
                "Should try initial + 3 backoff retries before giving up");
        assertTrue(r.errorMessage().toLowerCase().contains("dns"),
                "Network error message should mention DNS / check network");
    }

    @Test
    void unknownHost_succeedsAfterRetry_returnsOk() {
        AtomicInteger attempts = new AtomicInteger();
        var r = AwsCallWrapper.call("t", () -> {
            if (attempts.incrementAndGet() < 2) {
                throw new RuntimeException(new java.net.UnknownHostException("flaky"));
            }
            return "recovered";
        });
        assertTrue(r.isOk());
        assertEquals("recovered", r.value());
        assertEquals(2, attempts.get());
    }

    @Test
    void socketTimeout_classifiesAsNetworkError() {
        var r = AwsCallWrapper.call("t", () -> {
            throw new java.net.SocketTimeoutException("slow");
        });
        assertEquals(AwsCallResult.Status.NETWORK_ERROR, r.status());
    }

    @Test
    void sslError_classifiesAsNetworkError() {
        var r = AwsCallWrapper.call("t", () -> {
            throw new javax.net.ssl.SSLException("handshake failed");
        });
        assertEquals(AwsCallResult.Status.NETWORK_ERROR, r.status());
    }

    @Test
    void accessDeniedAwsException_classifiesAsAccessDeniedAndDoesNotRetry() {
        AtomicInteger attempts = new AtomicInteger();
        var r = AwsCallWrapper.call("t", () -> {
            attempts.incrementAndGet();
            throw software.amazon.awssdk.services.ec2.model.Ec2Exception.builder()
                    .awsErrorDetails(software.amazon.awssdk.awscore.exception.AwsErrorDetails.builder()
                            .errorCode("UnauthorizedOperation")
                            .errorMessage("You are not authorized")
                            .build())
                    .message("403")
                    .build();
        });
        assertEquals(AwsCallResult.Status.ACCESS_DENIED, r.status());
        assertEquals(1, attempts.get(),
                "Access denied must NOT retry — user action required, retrying wastes their time");
    }

    @Test
    void throttling_classifiesAsRateLimitedAndRetries() {
        AtomicInteger attempts = new AtomicInteger();
        var r = AwsCallWrapper.call("t", () -> {
            attempts.incrementAndGet();
            throw software.amazon.awssdk.services.ec2.model.Ec2Exception.builder()
                    .awsErrorDetails(software.amazon.awssdk.awscore.exception.AwsErrorDetails.builder()
                            .errorCode("Throttling")
                            .errorMessage("rate")
                            .build())
                    .message("429")
                    .build();
        });
        assertEquals(AwsCallResult.Status.RATE_LIMITED, r.status());
        assertEquals(4, attempts.get(),
                "Throttling should use the full retry schedule");
    }

    @Test
    void otherAwsError_doesNotRetry() {
        AtomicInteger attempts = new AtomicInteger();
        var r = AwsCallWrapper.call("t", () -> {
            attempts.incrementAndGet();
            throw software.amazon.awssdk.services.ec2.model.Ec2Exception.builder()
                    .awsErrorDetails(software.amazon.awssdk.awscore.exception.AwsErrorDetails.builder()
                            .errorCode("InvalidParameterValue")
                            .errorMessage("bad arg")
                            .build())
                    .message("400")
                    .build();
        });
        assertEquals(AwsCallResult.Status.OTHER_ERROR, r.status());
        assertEquals(1, attempts.get(),
                "Bad parameter is a user error, not transient — no retry");
    }

    @Test
    void interruptedException_returnsCancelled() {
        var r = AwsCallWrapper.call("t", () -> {
            throw new InterruptedException();
        });
        assertEquals(AwsCallResult.Status.CANCELLED, r.status());
        // Reset the interrupted flag the call set so it doesn't leak to other tests
        Thread.interrupted();
    }

    @Test
    void cancellationException_returnsCancelled() {
        var r = AwsCallWrapper.call("t", () -> {
            throw new java.util.concurrent.CancellationException();
        });
        assertEquals(AwsCallResult.Status.CANCELLED, r.status());
    }
}
