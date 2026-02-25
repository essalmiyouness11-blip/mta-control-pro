package com.agency.mtacontrol.service.cloud.common;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Result of a bulk cloud operation.
 */
public class BulkOperationResult {

    private final int totalRequested;
    private final int successCount;
    private final int failureCount;
    private final List<OperationResult> results;
    private final List<String> successfulIds;
    private final List<String> failedIds;

    private BulkOperationResult(int totalRequested, List<OperationResult> results) {
        this.totalRequested = totalRequested;
        this.results = new ArrayList<>(results);

        List<String> successful = new ArrayList<>();
        List<String> failed = new ArrayList<>();

        for (OperationResult result : results) {
            if (result.isSuccess()) {
                successful.add(result.getResourceId());
            } else {
                failed.add(result.getResourceId());
            }
        }

        this.successfulIds = Collections.unmodifiableList(successful);
        this.failedIds = Collections.unmodifiableList(failed);
        this.successCount = successful.size();
        this.failureCount = failed.size();
    }

    public static BulkOperationResult from(int totalRequested, List<OperationResult> results) {
        return new BulkOperationResult(totalRequested, results);
    }

    public static BulkOperationResult allSuccess(int count, List<String> resourceIds) {
        List<OperationResult> results = new ArrayList<>();
        for (String id : resourceIds) {
            results.add(OperationResult.success("Success", id));
        }
        return new BulkOperationResult(count, results);
    }

    public static BulkOperationResult allFailure(int count, String message) {
        List<OperationResult> results = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            results.add(OperationResult.failure(message));
        }
        return new BulkOperationResult(count, results);
    }

    public boolean isAllSuccess() {
        return failureCount == 0 && successCount == totalRequested;
    }

    public boolean isAllFailure() {
        return successCount == 0 && failureCount > 0;
    }

    public boolean isPartialSuccess() {
        return successCount > 0 && failureCount > 0;
    }

    public OperationResult.Status getOverallStatus() {
        if (isAllSuccess()) {
            return OperationResult.Status.SUCCESS;
        } else if (isAllFailure()) {
            return OperationResult.Status.FAILURE;
        } else {
            return OperationResult.Status.PARTIAL_SUCCESS;
        }
    }

    public int getTotalRequested() {
        return totalRequested;
    }

    public int getSuccessCount() {
        return successCount;
    }

    public int getFailureCount() {
        return failureCount;
    }

    public List<OperationResult> getResults() {
        return Collections.unmodifiableList(results);
    }

    public List<String> getSuccessfulIds() {
        return successfulIds;
    }

    public List<String> getFailedIds() {
        return failedIds;
    }

    public String getSummary() {
        if (isAllSuccess()) {
            return String.format("All %d operations completed successfully", successCount);
        } else if (isAllFailure()) {
            return String.format("All %d operations failed", failureCount);
        } else {
            return String.format("%d succeeded, %d failed out of %d",
                    successCount, failureCount, totalRequested);
        }
    }

    @Override
    public String toString() {
        return "BulkOperationResult{" +
                "totalRequested=" + totalRequested +
                ", successCount=" + successCount +
                ", failureCount=" + failureCount +
                '}';
    }
}
