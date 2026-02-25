package com.agency.mtacontrol.automation.engine;

import com.agency.mtacontrol.automation.model.Workflow;
import com.agency.mtacontrol.automation.model.Workflow.WorkflowStatus;
import com.agency.mtacontrol.automation.model.WorkflowNode.NodeStatus;

import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Represents a single execution of a workflow.
 * Tracks state, results, and timing information.
 */
public class WorkflowExecution {

    private final String id;
    private final Workflow workflow;
    private final Instant createdAt;

    private WorkflowStatus status = WorkflowStatus.IDLE;
    private Instant startedAt;
    private Instant completedAt;
    private String error;
    private volatile boolean cancelled = false;

    private Map<String, Object> initialData = new HashMap<>();
    private final Map<String, NodeResult> nodeResults = new ConcurrentHashMap<>();
    private final List<String> logs = Collections.synchronizedList(new ArrayList<>());

    public WorkflowExecution(Workflow workflow) {
        this.id = UUID.randomUUID().toString();
        this.workflow = workflow;
        this.createdAt = Instant.now();
    }

    public String getId() {
        return id;
    }

    public Workflow getWorkflow() {
        return workflow;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public WorkflowStatus getStatus() {
        return status;
    }

    public void setStatus(WorkflowStatus status) {
        this.status = status;
        workflow.setStatus(status);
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
        if (startedAt == null) return Duration.ZERO;
        Instant end = completedAt != null ? completedAt : Instant.now();
        return Duration.between(startedAt, end);
    }

    public String getError() {
        return error;
    }

    public void setError(String error) {
        this.error = error;
    }

    public boolean isCancelled() {
        return cancelled;
    }

    public void setCancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }

    public Map<String, Object> getInitialData() {
        return initialData;
    }

    public void setInitialData(Map<String, Object> initialData) {
        this.initialData = initialData != null ? initialData : new HashMap<>();
    }

    public Map<String, NodeResult> getNodeResults() {
        return nodeResults;
    }

    public void addNodeResult(NodeResult result) {
        nodeResults.put(result.getNodeId(), result);
    }

    public NodeResult getNodeResult(String nodeId) {
        return nodeResults.get(nodeId);
    }

    public List<String> getLogs() {
        return logs;
    }

    public void addLog(String message) {
        logs.add(String.format("[%s] %s", Instant.now(), message));
    }

    /**
     * Check if the workflow is still running.
     */
    public boolean isRunning() {
        return status == WorkflowStatus.RUNNING;
    }

    /**
     * Check if the workflow has finished (completed, failed, or cancelled).
     */
    public boolean isFinished() {
        return status == WorkflowStatus.COMPLETED ||
                status == WorkflowStatus.FAILED ||
                status == WorkflowStatus.CANCELLED;
    }

    /**
     * Get the progress percentage (0-100).
     */
    public int getProgressPercent() {
        int totalNodes = workflow.getNodes().size();
        if (totalNodes == 0) return 100;

        long completedNodes = nodeResults.values().stream()
                .filter(r -> r.getStatus() == NodeStatus.COMPLETED ||
                        r.getStatus() == NodeStatus.SKIPPED ||
                        r.getStatus() == NodeStatus.FAILED)
                .count();

        return (int) ((completedNodes * 100) / totalNodes);
    }

    /**
     * Get a summary of the execution.
     */
    public ExecutionSummary getSummary() {
        ExecutionSummary summary = new ExecutionSummary();
        summary.executionId = id;
        summary.workflowName = workflow.getName();
        summary.status = status;
        summary.duration = getDuration();
        summary.totalNodes = workflow.getNodes().size();

        for (NodeResult result : nodeResults.values()) {
            switch (result.getStatus()) {
                case NodeStatus.COMPLETED -> summary.completedNodes++;
                case NodeStatus.FAILED -> summary.failedNodes++;
                case NodeStatus.SKIPPED -> summary.skippedNodes++;
                default -> {}
            }
        }

        summary.error = error;
        return summary;
    }

    /**
     * Execution summary data.
     */
    public static class ExecutionSummary {
        public String executionId;
        public String workflowName;
        public WorkflowStatus status;
        public Duration duration;
        public int totalNodes;
        public int completedNodes;
        public int failedNodes;
        public int skippedNodes;
        public String error;

        @Override
        public String toString() {
            return String.format("Execution[%s] %s: %s (completed=%d, failed=%d, skipped=%d) in %s",
                    executionId.substring(0, 8), workflowName, status,
                    completedNodes, failedNodes, skippedNodes, formatDuration(duration));
        }

        private String formatDuration(Duration d) {
            if (d == null) return "N/A";
            long seconds = d.getSeconds();
            if (seconds < 60) return seconds + "s";
            if (seconds < 3600) return (seconds / 60) + "m " + (seconds % 60) + "s";
            return (seconds / 3600) + "h " + ((seconds % 3600) / 60) + "m";
        }
    }

    @Override
    public String toString() {
        return String.format("WorkflowExecution{id='%s', workflow='%s', status=%s, progress=%d%%}",
                id.substring(0, 8), workflow.getName(), status, getProgressPercent());
    }
}
