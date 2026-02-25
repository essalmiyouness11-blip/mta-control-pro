package com.agency.mtacontrol.automation.engine;

import com.agency.mtacontrol.automation.model.WorkflowNode.NodeStatus;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

/**
 * Result of a single node execution within a workflow.
 */
public class NodeResult {

    private final String nodeId;
    private NodeStatus status;
    private String message;
    private Map<String, Object> outputData = new HashMap<>();
    private Instant startedAt;
    private Instant completedAt;
    private int retryCount = 0;

    public NodeResult(String nodeId, NodeStatus status) {
        this.nodeId = nodeId;
        this.status = status;
    }

    public String getNodeId() {
        return nodeId;
    }

    public NodeStatus getStatus() {
        return status;
    }

    public void setStatus(NodeStatus status) {
        this.status = status;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }

    public Map<String, Object> getOutputData() {
        return outputData;
    }

    public void setOutputData(Map<String, Object> outputData) {
        this.outputData = outputData != null ? outputData : new HashMap<>();
    }

    public Instant getStartedAt() {
        return startedAt;
    }

    public void setStartedAt(Instant startedAt) {
        this.startedAt = startedAt;
    }

    public Instant getCompletedAt() {
        return completedAt;
    }

    public void setCompletedAt(Instant completedAt) {
        this.completedAt = completedAt;
    }

    public Duration getDuration() {
        if (startedAt == null || completedAt == null) return Duration.ZERO;
        return Duration.between(startedAt, completedAt);
    }

    public int getRetryCount() {
        return retryCount;
    }

    public void setRetryCount(int retryCount) {
        this.retryCount = retryCount;
    }

    public void incrementRetryCount() {
        this.retryCount++;
    }

    @Override
    public String toString() {
        return String.format("NodeResult{nodeId='%s', status=%s, message='%s'}",
                nodeId, status, message);
    }
}
