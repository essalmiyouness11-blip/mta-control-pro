package com.agency.mtacontrol.automation.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.Instant;
import java.util.*;

/**
 * Represents an automation workflow.
 * A workflow consists of connected nodes that execute operations in sequence.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class Workflow {

    private String id;
    private String name;
    private String description;
    private boolean enabled;
    private Instant createdAt;
    private Instant modifiedAt;
    private String createdBy;

    // Workflow structure
    private List<WorkflowNode> nodes = new ArrayList<>();
    private List<NodeConnection> connections = new ArrayList<>();

    // Execution settings
    private WorkflowTrigger trigger;
    private Map<String, Object> variables = new HashMap<>();
    private WorkflowSettings settings = new WorkflowSettings();

    // Runtime state (not persisted)
    private transient WorkflowStatus status = WorkflowStatus.IDLE;
    private transient Instant lastRunAt;
    private transient String lastRunResult;

    public Workflow() {
        this.id = UUID.randomUUID().toString();
        this.createdAt = Instant.now();
        this.modifiedAt = Instant.now();
        this.enabled = false;
    }

    public Workflow(String name) {
        this();
        this.name = name;
    }

    // Workflow building methods

    public Workflow addNode(WorkflowNode node) {
        nodes.add(node);
        this.modifiedAt = Instant.now();
        return this;
    }

    public Workflow removeNode(String nodeId) {
        nodes.removeIf(n -> n.getId().equals(nodeId));
        connections.removeIf(c -> c.getFromNodeId().equals(nodeId) || c.getToNodeId().equals(nodeId));
        this.modifiedAt = Instant.now();
        return this;
    }

    public Workflow connect(String fromNodeId, String toNodeId) {
        return connect(fromNodeId, "output", toNodeId, "input");
    }

    public Workflow connect(String fromNodeId, String fromPort, String toNodeId, String toPort) {
        NodeConnection conn = new NodeConnection(fromNodeId, fromPort, toNodeId, toPort);
        connections.add(conn);
        this.modifiedAt = Instant.now();
        return this;
    }

    public Optional<WorkflowNode> getNode(String nodeId) {
        return nodes.stream().filter(n -> n.getId().equals(nodeId)).findFirst();
    }

    @JsonIgnore
    public List<WorkflowNode> getStartNodes() {
        Set<String> hasIncoming = new HashSet<>();
        for (NodeConnection conn : connections) {
            hasIncoming.add(conn.getToNodeId());
        }
        return nodes.stream()
                .filter(n -> !hasIncoming.contains(n.getId()))
                .toList();
    }

    @JsonIgnore
    public List<WorkflowNode> getNextNodes(String nodeId) {
        List<String> nextIds = connections.stream()
                .filter(c -> c.getFromNodeId().equals(nodeId))
                .map(NodeConnection::getToNodeId)
                .toList();
        return nodes.stream()
                .filter(n -> nextIds.contains(n.getId()))
                .toList();
    }

    @JsonIgnore
    public List<WorkflowNode> getPreviousNodes(String nodeId) {
        List<String> prevIds = connections.stream()
                .filter(c -> c.getToNodeId().equals(nodeId))
                .map(NodeConnection::getFromNodeId)
                .toList();
        return nodes.stream()
                .filter(n -> prevIds.contains(n.getId()))
                .toList();
    }

    // Validation

    public List<String> validate() {
        List<String> errors = new ArrayList<>();

        if (name == null || name.isBlank()) {
            errors.add("Workflow name is required");
        }

        if (nodes.isEmpty()) {
            errors.add("Workflow must have at least one node");
        }

        // Check for cycles (simple DFS)
        if (hasCycle()) {
            errors.add("Workflow contains a cycle - this is not allowed");
        }

        // Validate each node
        for (WorkflowNode node : nodes) {
            errors.addAll(node.validate());
        }

        // Check trigger if workflow is enabled
        if (enabled && trigger == null) {
            errors.add("Enabled workflow must have a trigger configured");
        }

        return errors;
    }

    private boolean hasCycle() {
        Set<String> visited = new HashSet<>();
        Set<String> inStack = new HashSet<>();

        for (WorkflowNode node : nodes) {
            if (hasCycleDFS(node.getId(), visited, inStack)) {
                return true;
            }
        }
        return false;
    }

    private boolean hasCycleDFS(String nodeId, Set<String> visited, Set<String> inStack) {
        if (inStack.contains(nodeId)) return true;
        if (visited.contains(nodeId)) return false;

        visited.add(nodeId);
        inStack.add(nodeId);

        for (WorkflowNode next : getNextNodes(nodeId)) {
            if (hasCycleDFS(next.getId(), visited, inStack)) {
                return true;
            }
        }

        inStack.remove(nodeId);
        return false;
    }

    // Getters and setters

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
        this.modifiedAt = Instant.now();
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
        this.modifiedAt = Instant.now();
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public Instant getModifiedAt() {
        return modifiedAt;
    }

    public void setModifiedAt(Instant modifiedAt) {
        this.modifiedAt = modifiedAt;
    }

    public String getCreatedBy() {
        return createdBy;
    }

    public void setCreatedBy(String createdBy) {
        this.createdBy = createdBy;
    }

    public List<WorkflowNode> getNodes() {
        return nodes;
    }

    public void setNodes(List<WorkflowNode> nodes) {
        this.nodes = nodes;
    }

    public List<NodeConnection> getConnections() {
        return connections;
    }

    public void setConnections(List<NodeConnection> connections) {
        this.connections = connections;
    }

    public WorkflowTrigger getTrigger() {
        return trigger;
    }

    public void setTrigger(WorkflowTrigger trigger) {
        this.trigger = trigger;
    }

    public Map<String, Object> getVariables() {
        return variables;
    }

    public void setVariables(Map<String, Object> variables) {
        this.variables = variables;
    }

    public WorkflowSettings getSettings() {
        return settings;
    }

    public void setSettings(WorkflowSettings settings) {
        this.settings = settings;
    }

    public WorkflowStatus getStatus() {
        return status;
    }

    public void setStatus(WorkflowStatus status) {
        this.status = status;
    }

    public Instant getLastRunAt() {
        return lastRunAt;
    }

    public void setLastRunAt(Instant lastRunAt) {
        this.lastRunAt = lastRunAt;
    }

    public String getLastRunResult() {
        return lastRunResult;
    }

    public void setLastRunResult(String lastRunResult) {
        this.lastRunResult = lastRunResult;
    }

    /**
     * Workflow execution status.
     */
    public enum WorkflowStatus {
        IDLE,
        RUNNING,
        PAUSED,
        COMPLETED,
        FAILED,
        CANCELLED
    }

    /**
     * Workflow settings.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class WorkflowSettings {
        private int maxRetries = 3;
        private int retryDelaySeconds = 30;
        private int timeoutSeconds = 3600; // 1 hour
        private boolean continueOnError = false;
        private boolean notifyOnComplete = true;
        private boolean notifyOnError = true;
        private String notificationEmail;

        public int getMaxRetries() {
            return maxRetries;
        }

        public void setMaxRetries(int maxRetries) {
            this.maxRetries = maxRetries;
        }

        public int getRetryDelaySeconds() {
            return retryDelaySeconds;
        }

        public void setRetryDelaySeconds(int retryDelaySeconds) {
            this.retryDelaySeconds = retryDelaySeconds;
        }

        public int getTimeoutSeconds() {
            return timeoutSeconds;
        }

        public void setTimeoutSeconds(int timeoutSeconds) {
            this.timeoutSeconds = timeoutSeconds;
        }

        public boolean isContinueOnError() {
            return continueOnError;
        }

        public void setContinueOnError(boolean continueOnError) {
            this.continueOnError = continueOnError;
        }

        public boolean isNotifyOnComplete() {
            return notifyOnComplete;
        }

        public void setNotifyOnComplete(boolean notifyOnComplete) {
            this.notifyOnComplete = notifyOnComplete;
        }

        public boolean isNotifyOnError() {
            return notifyOnError;
        }

        public void setNotifyOnError(boolean notifyOnError) {
            this.notifyOnError = notifyOnError;
        }

        public String getNotificationEmail() {
            return notificationEmail;
        }

        public void setNotificationEmail(String notificationEmail) {
            this.notificationEmail = notificationEmail;
        }
    }

    @Override
    public String toString() {
        return String.format("Workflow{id='%s', name='%s', nodes=%d, enabled=%s, status=%s}",
                id, name, nodes.size(), enabled, status);
    }
}
