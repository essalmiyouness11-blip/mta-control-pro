package com.agency.mtacontrol.service.sync;

/**
 * Result of an S3 sync operation.
 */
public record SyncResult(SyncOutcome outcome, String message, byte[] data) {

    public enum SyncOutcome {
        SUCCESS,
        UP_TO_DATE,
        CONFLICT,
        NETWORK_ERROR,
        ACCESS_DENIED,
        NOT_FOUND,
        ERROR
    }

    public boolean isSuccess() {
        return outcome == SyncOutcome.SUCCESS || outcome == SyncOutcome.UP_TO_DATE;
    }
}
