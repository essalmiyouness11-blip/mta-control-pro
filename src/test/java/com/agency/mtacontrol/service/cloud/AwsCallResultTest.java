package com.agency.mtacontrol.service.cloud;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Factory / status semantics for {@link AwsCallResult}. */
class AwsCallResultTest {

    @Test
    void ok_carriesValueAndIsOk() {
        var r = AwsCallResult.ok("payload");
        assertTrue(r.isOk());
        assertFalse(r.isError());
        assertEquals(AwsCallResult.Status.OK, r.status());
        assertEquals("payload", r.value());
        assertNull(r.errorMessage());
    }

    @Test
    void networkError_flaggedAsErrorAndRetryable() {
        var r = AwsCallResult.networkError("DNS bad", new java.net.UnknownHostException("sts.amazonaws.com"));
        assertFalse(r.isOk());
        assertTrue(r.isError());
        assertEquals(AwsCallResult.Status.NETWORK_ERROR, r.status());
        assertEquals("DNS bad", r.errorMessage());
        assertNotNull(r.cause());
    }

    @Test
    void accessDenied_flaggedAsError() {
        var r = AwsCallResult.accessDenied("AuthFailure", null);
        assertFalse(r.isOk());
        assertTrue(r.isError());
        assertEquals(AwsCallResult.Status.ACCESS_DENIED, r.status());
    }

    @Test
    void rateLimited_flaggedAsError() {
        var r = AwsCallResult.rateLimited("Throttled", null);
        assertTrue(r.isError());
        assertEquals(AwsCallResult.Status.RATE_LIMITED, r.status());
    }

    @Test
    void cancelled_notOkAndNotError() {
        var r = AwsCallResult.cancelled();
        assertFalse(r.isOk());
        assertFalse(r.isError(),
                "Cancelled is a third state — UI suppresses toasts for it");
    }

    @Test
    void otherError_flaggedAsError() {
        var r = AwsCallResult.otherError("Something", new RuntimeException("x"));
        assertTrue(r.isError());
        assertEquals(AwsCallResult.Status.OTHER_ERROR, r.status());
    }

    @Test
    void valueOrThrow_returnsValueOnOk() {
        assertEquals(42, AwsCallResult.ok(42).valueOrThrow());
    }

    @Test
    void valueOrThrow_raisesCarryingStatus() {
        var ex = assertThrows(AwsCallResult.AwsCallFailedException.class,
                () -> AwsCallResult.<String>networkError("boom", null).valueOrThrow());
        assertEquals(AwsCallResult.Status.NETWORK_ERROR, ex.status());
    }
}
