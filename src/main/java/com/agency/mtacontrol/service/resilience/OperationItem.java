package com.agency.mtacontrol.service.resilience;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Tracks the state of a single item in a resilient operation.
 * Items stay PENDING when stopped (not FAILED), enabling checkpoint resume.
 *
 * @param <T> The type of data this item represents (IP address, instance, etc.)
 */
public class OperationItem<T> {

    public enum ItemStatus {
        PENDING("Pending"),
        IN_PROGRESS("In Progress"),
        COMPLETED("Completed"),
        FAILED("Failed"),
        SKIPPED("Skipped");

        private final String displayName;
        ItemStatus(String displayName) { this.displayName = displayName; }
        public String getDisplayName() { return displayName; }
    }

    private final String id;
    private final T data;
    private ItemStatus status = ItemStatus.PENDING;
    private String currentPhase;
    private int currentPhaseIndex = 0;
    private String errorMessage;
    private final Map<String, Object> phaseState = new LinkedHashMap<>();

    public OperationItem(String id, T data) {
        this.id = id;
        this.data = data;
    }

    // ─── Getters/Setters ───

    public String getId() { return id; }
    public T getData() { return data; }

    public ItemStatus getStatus() { return status; }
    public void setStatus(ItemStatus status) { this.status = status; }

    public String getCurrentPhase() { return currentPhase; }
    public void setCurrentPhase(String phase) { this.currentPhase = phase; }

    public int getCurrentPhaseIndex() { return currentPhaseIndex; }
    public void setCurrentPhaseIndex(int index) { this.currentPhaseIndex = index; }

    public String getErrorMessage() { return errorMessage; }
    public void setErrorMessage(String msg) { this.errorMessage = msg; }

    public Map<String, Object> getPhaseState() { return phaseState; }
    public void putPhaseState(String key, Object value) { phaseState.put(key, value); }

    // ─── Convenience ───

    public boolean isCompleted() { return status == ItemStatus.COMPLETED; }
    public boolean isFailed() { return status == ItemStatus.FAILED; }
    public boolean isPending() { return status == ItemStatus.PENDING; }
    public boolean isRetryable() { return status == ItemStatus.FAILED || status == ItemStatus.PENDING; }

    public void markInProgress(String phase) {
        this.status = ItemStatus.IN_PROGRESS;
        this.currentPhase = phase;
    }

    public void markCompleted() {
        this.status = ItemStatus.COMPLETED;
        this.errorMessage = null;
    }

    public void markFailed(String error) {
        this.status = ItemStatus.FAILED;
        this.errorMessage = error;
    }

    public void markSkipped(String reason) {
        this.status = ItemStatus.SKIPPED;
        this.errorMessage = reason;
    }

    @Override
    public String toString() {
        return String.format("OperationItem[%s, status=%s, phase=%s]", id, status, currentPhase);
    }
}
