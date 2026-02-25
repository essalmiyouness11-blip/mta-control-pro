package com.agency.mtacontrol.service.cloud.common;

import com.agency.mtacontrol.security.Permission;
import com.agency.mtacontrol.service.cloud.CloudAccount;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Audit entry for cloud operations.
 * Records details about authorization checks and operation execution.
 */
public class CloudOperationAuditEntry {

    private String operationId;
    private Instant timestamp;
    private String username;
    private String userId;
    private String operation;
    private CloudAccount.Provider provider;
    private String subscriptionId;
    private String resourceGroup;
    private List<String> targetResources;
    private Permission requiredPermission;
    private boolean authorized;
    private String authorizationReason;
    private boolean success;
    private String errorMessage;
    private long durationMs;

    private CloudOperationAuditEntry() {
        this.operationId = UUID.randomUUID().toString();
        this.timestamp = Instant.now();
        this.targetResources = new ArrayList<>();
    }

    // ==================== Builder ====================

    public static Builder builder() {
        return new Builder();
    }

    public static class Builder {
        private final CloudOperationAuditEntry entry = new CloudOperationAuditEntry();

        public Builder username(String username) {
            entry.username = username;
            return this;
        }

        public Builder userId(String userId) {
            entry.userId = userId;
            return this;
        }

        public Builder operation(String operation) {
            entry.operation = operation;
            return this;
        }

        public Builder provider(CloudAccount.Provider provider) {
            entry.provider = provider;
            return this;
        }

        public Builder subscriptionId(String subscriptionId) {
            entry.subscriptionId = subscriptionId;
            return this;
        }

        public Builder resourceGroup(String resourceGroup) {
            entry.resourceGroup = resourceGroup;
            return this;
        }

        public Builder targetResource(String resourceId) {
            entry.targetResources.add(resourceId);
            return this;
        }

        public Builder targetResources(List<String> resources) {
            entry.targetResources.addAll(resources);
            return this;
        }

        public Builder requiredPermission(Permission permission) {
            entry.requiredPermission = permission;
            return this;
        }

        public Builder authorized(boolean authorized) {
            entry.authorized = authorized;
            return this;
        }

        public Builder authorizationReason(String reason) {
            entry.authorizationReason = reason;
            return this;
        }

        public Builder success(boolean success) {
            entry.success = success;
            return this;
        }

        public Builder errorMessage(String errorMessage) {
            entry.errorMessage = errorMessage;
            return this;
        }

        public Builder durationMs(long durationMs) {
            entry.durationMs = durationMs;
            return this;
        }

        public CloudOperationAuditEntry build() {
            return entry;
        }
    }

    // ==================== Helper Methods ====================

    /**
     * Mark operation as completed successfully.
     */
    public void markSuccess(long durationMs) {
        this.success = true;
        this.durationMs = durationMs;
    }

    /**
     * Mark operation as failed.
     */
    public void markFailed(String errorMessage, long durationMs) {
        this.success = false;
        this.errorMessage = errorMessage;
        this.durationMs = durationMs;
    }

    /**
     * Mark authorization as denied.
     */
    public void markAuthorizationDenied(String reason) {
        this.authorized = false;
        this.authorizationReason = reason;
    }

    /**
     * Mark authorization as granted.
     */
    public void markAuthorizationGranted() {
        this.authorized = true;
        this.authorizationReason = "Permission granted";
    }

    /**
     * Get formatted timestamp for display.
     */
    public String getTimestampFormatted() {
        return LocalDateTime.ofInstant(timestamp, ZoneId.systemDefault())
                .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
    }

    /**
     * Get a summary line for logging.
     */
    public String getSummary() {
        StringBuilder sb = new StringBuilder();
        sb.append("[").append(getTimestampFormatted()).append("] ");
        sb.append(username).append(" - ").append(operation);
        if (requiredPermission != null) {
            sb.append(" (").append(requiredPermission.getCode()).append(")");
        }
        sb.append(" - ");
        if (!authorized) {
            sb.append("DENIED: ").append(authorizationReason);
        } else if (success) {
            sb.append("SUCCESS (").append(durationMs).append("ms)");
        } else {
            sb.append("FAILED: ").append(errorMessage);
        }
        return sb.toString();
    }

    // ==================== Getters ====================

    public String getOperationId() {
        return operationId;
    }

    public Instant getTimestamp() {
        return timestamp;
    }

    public String getUsername() {
        return username;
    }

    public String getUserId() {
        return userId;
    }

    public String getOperation() {
        return operation;
    }

    public CloudAccount.Provider getProvider() {
        return provider;
    }

    public String getSubscriptionId() {
        return subscriptionId;
    }

    public String getResourceGroup() {
        return resourceGroup;
    }

    public List<String> getTargetResources() {
        return targetResources;
    }

    public Permission getRequiredPermission() {
        return requiredPermission;
    }

    public boolean isAuthorized() {
        return authorized;
    }

    public String getAuthorizationReason() {
        return authorizationReason;
    }

    public boolean isSuccess() {
        return success;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public long getDurationMs() {
        return durationMs;
    }

    @Override
    public String toString() {
        return getSummary();
    }
}
