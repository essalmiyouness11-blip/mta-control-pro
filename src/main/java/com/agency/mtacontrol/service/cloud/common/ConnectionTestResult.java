package com.agency.mtacontrol.service.cloud.common;

/**
 * Result of a cloud connection test.
 */
public class ConnectionTestResult {

    private final boolean success;
    private final String accountId;
    private final String accountAlias;
    private final String region;
    private final String message;
    private final Exception exception;

    private ConnectionTestResult(boolean success, String accountId, String accountAlias,
                                  String region, String message, Exception exception) {
        this.success = success;
        this.accountId = accountId;
        this.accountAlias = accountAlias;
        this.region = region;
        this.message = message;
        this.exception = exception;
    }

    public static ConnectionTestResult success(String accountId, String accountAlias, String region) {
        return new ConnectionTestResult(true, accountId, accountAlias, region,
                "Connection successful", null);
    }

    public static ConnectionTestResult successWithMessage(String accountId, String region, String message) {
        return new ConnectionTestResult(true, accountId, null, region, message, null);
    }

    public static ConnectionTestResult failure(String message) {
        return new ConnectionTestResult(false, null, null, null, message, null);
    }

    public static ConnectionTestResult failure(String message, Exception e) {
        return new ConnectionTestResult(false, null, null, null, message, e);
    }

    public boolean isSuccess() {
        return success;
    }

    public String getAccountId() {
        return accountId;
    }

    public String getAccountAlias() {
        return accountAlias;
    }

    public String getRegion() {
        return region;
    }

    public String getMessage() {
        return message;
    }

    public Exception getException() {
        return exception;
    }

    @Override
    public String toString() {
        return "ConnectionTestResult{" +
                "success=" + success +
                ", accountId='" + accountId + '\'' +
                ", region='" + region + '\'' +
                ", message='" + message + '\'' +
                '}';
    }
}
