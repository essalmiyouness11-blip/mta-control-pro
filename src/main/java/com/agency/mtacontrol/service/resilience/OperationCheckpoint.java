package com.agency.mtacontrol.service.resilience;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Snapshot of an operation's state, enabling checkpoint-based resume.
 * Tracks per-item status so retry only processes FAILED + PENDING items.
 *
 * @param <T> The type of data items represent
 */
public class OperationCheckpoint<T> {

    private final String operationId;
    private final String operationType;
    private final List<OperationItem<T>> items;
    private final LocalDateTime createdAt;
    private int globalPhaseIndex;
    private String globalPhase;

    public OperationCheckpoint(String operationId, String operationType, List<OperationItem<T>> items) {
        this.operationId = operationId;
        this.operationType = operationType;
        this.items = new ArrayList<>(items);
        this.createdAt = LocalDateTime.now();
    }

    // ─── Counts ───

    public int getTotalCount() { return items.size(); }

    public long getCompletedCount() {
        return items.stream().filter(OperationItem::isCompleted).count();
    }

    public long getPendingCount() {
        return items.stream().filter(OperationItem::isPending).count();
    }

    public long getFailedCount() {
        return items.stream().filter(OperationItem::isFailed).count();
    }

    public long getSkippedCount() {
        return items.stream().filter(i -> i.getStatus() == OperationItem.ItemStatus.SKIPPED).count();
    }

    // ─── Item Access ───

    public List<OperationItem<T>> getAllItems() { return items; }

    public List<OperationItem<T>> getRetryableItems() {
        return items.stream().filter(OperationItem::isRetryable).collect(Collectors.toList());
    }

    public List<OperationItem<T>> getCompletedItems() {
        return items.stream().filter(OperationItem::isCompleted).collect(Collectors.toList());
    }

    public List<OperationItem<T>> getFailedItems() {
        return items.stream().filter(OperationItem::isFailed).collect(Collectors.toList());
    }

    /**
     * Group retryable items by their current phase for display.
     * e.g., { "RELEASING" → 5, "PENDING" → 8 }
     */
    public Map<String, Long> getRetryableByPhase() {
        return getRetryableItems().stream()
                .collect(Collectors.groupingBy(
                        i -> i.getCurrentPhase() != null ? i.getCurrentPhase() : "PENDING",
                        Collectors.counting()));
    }

    // ─── Global Phase ───

    public int getGlobalPhaseIndex() { return globalPhaseIndex; }
    public void setGlobalPhaseIndex(int index) { this.globalPhaseIndex = index; }

    public String getGlobalPhase() { return globalPhase; }
    public void setGlobalPhase(String phase) { this.globalPhase = phase; }

    // ─── Summary ───

    public String getSummary() {
        return String.format("%d complete, %d pending, %d failed (of %d total)",
                getCompletedCount(), getPendingCount(), getFailedCount(), getTotalCount());
    }

    public String getOperationId() { return operationId; }
    public String getOperationType() { return operationType; }
    public LocalDateTime getCreatedAt() { return createdAt; }

    public boolean hasRetryableItems() {
        return items.stream().anyMatch(OperationItem::isRetryable);
    }

    @Override
    public String toString() {
        return String.format("Checkpoint[%s: %s]", operationType, getSummary());
    }
}
