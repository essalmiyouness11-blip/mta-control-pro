package com.agency.mtacontrol.service.cloud.common;

/**
 * Result of a public IP association operation.
 */
public class AssociationResult {

    private final boolean success;
    private final String associationId;
    private final String publicIp;
    private final String serverId;
    private final String message;
    private final Exception exception;

    private AssociationResult(boolean success, String associationId, String publicIp,
                              String serverId, String message, Exception exception) {
        this.success = success;
        this.associationId = associationId;
        this.publicIp = publicIp;
        this.serverId = serverId;
        this.message = message;
        this.exception = exception;
    }

    public static AssociationResult success(String associationId, String publicIp, String serverId) {
        return new AssociationResult(true, associationId, publicIp, serverId,
                "IP associated successfully", null);
    }

    public static AssociationResult success(String associationId, String publicIp, String serverId, String message) {
        return new AssociationResult(true, associationId, publicIp, serverId, message, null);
    }

    public static AssociationResult failure(String message) {
        return new AssociationResult(false, null, null, null, message, null);
    }

    public static AssociationResult failure(String message, Exception e) {
        return new AssociationResult(false, null, null, null, message, e);
    }

    public boolean isSuccess() {
        return success;
    }

    public String getAssociationId() {
        return associationId;
    }

    public String getPublicIp() {
        return publicIp;
    }

    public String getServerId() {
        return serverId;
    }

    public String getMessage() {
        return message;
    }

    public Exception getException() {
        return exception;
    }

    @Override
    public String toString() {
        return "AssociationResult{" +
                "success=" + success +
                ", associationId='" + associationId + '\'' +
                ", publicIp='" + publicIp + '\'' +
                ", serverId='" + serverId + '\'' +
                '}';
    }
}
