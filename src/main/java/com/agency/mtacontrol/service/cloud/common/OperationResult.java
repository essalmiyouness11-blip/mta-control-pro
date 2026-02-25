package com.agency.mtacontrol.service.cloud.common;

/**
 * Shared result of a cloud operation.
 * Used across ElasticIPService, PTRRecordService, PublicIPDisassociationService,
 * PublicIPReleaseService, EC2InstanceService, and Azure operations.
 */
public class OperationResult {

    public enum Status {
        SUCCESS,
        PARTIAL_SUCCESS,
        FAILURE
    }

    private final Status status;
    private final String message;
    private final String details;
    private final String resourceId;
    private final Exception exception;

    private OperationResult(Status status, String message, String details, String resourceId, Exception exception) {
        this.status = status;
        this.message = message;
        this.details = details;
        this.resourceId = resourceId;
        this.exception = exception;
    }

    public static OperationResult success(String message) {
        return new OperationResult(Status.SUCCESS, message, null, null, null);
    }

    public static OperationResult success(String message, String details) {
        return new OperationResult(Status.SUCCESS, message, details, null, null);
    }

    public static OperationResult failure(String message) {
        return new OperationResult(Status.FAILURE, message, null, null, null);
    }

    public static OperationResult failure(String message, Exception e) {
        return new OperationResult(Status.FAILURE, message, null, null, e);
    }

    public static OperationResult partial(String message) {
        return new OperationResult(Status.PARTIAL_SUCCESS, message, null, null, null);
    }

    public static OperationResult partial(String message, String details) {
        return new OperationResult(Status.PARTIAL_SUCCESS, message, details, null, null);
    }

    public boolean isSuccess() {
        return status == Status.SUCCESS;
    }

    public boolean isPartial() {
        return status == Status.PARTIAL_SUCCESS;
    }

    public boolean isFailure() {
        return status == Status.FAILURE;
    }

    public Status getStatus() {
        return status;
    }

    public String getMessage() {
        return message;
    }

    public String getDetails() {
        return details;
    }

    public String getResourceId() {
        return resourceId;
    }

    public Exception getException() {
        return exception;
    }

    @Override
    public String toString() {
        return "OperationResult{" +
                "status=" + status +
                ", message='" + message + '\'' +
                ", resourceId='" + resourceId + '\'' +
                '}';
    }
}
