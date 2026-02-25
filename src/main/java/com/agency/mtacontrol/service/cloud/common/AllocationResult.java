package com.agency.mtacontrol.service.cloud.common;

/**
 * Result of a public IP allocation operation.
 */
public class AllocationResult {

    private final boolean success;
    private final String allocationId;
    private final String publicIp;
    private final String message;
    private final Exception exception;

    private AllocationResult(boolean success, String allocationId, String publicIp,
                             String message, Exception exception) {
        this.success = success;
        this.allocationId = allocationId;
        this.publicIp = publicIp;
        this.message = message;
        this.exception = exception;
    }

    public static AllocationResult success(String allocationId, String publicIp) {
        return new AllocationResult(true, allocationId, publicIp,
                "IP allocated successfully", null);
    }

    public static AllocationResult success(String allocationId, String publicIp, String message) {
        return new AllocationResult(true, allocationId, publicIp, message, null);
    }

    public static AllocationResult failure(String message) {
        return new AllocationResult(false, null, null, message, null);
    }

    public static AllocationResult failure(String message, Exception e) {
        return new AllocationResult(false, null, null, message, e);
    }

    public boolean isSuccess() {
        return success;
    }

    public String getAllocationId() {
        return allocationId;
    }

    public String getPublicIp() {
        return publicIp;
    }

    public String getMessage() {
        return message;
    }

    public Exception getException() {
        return exception;
    }

    @Override
    public String toString() {
        return "AllocationResult{" +
                "success=" + success +
                ", allocationId='" + allocationId + '\'' +
                ", publicIp='" + publicIp + '\'' +
                ", message='" + message + '\'' +
                '}';
    }
}
