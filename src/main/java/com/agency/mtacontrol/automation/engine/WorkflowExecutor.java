package com.agency.mtacontrol.automation.engine;

import com.agency.mtacontrol.automation.model.*;
import com.agency.mtacontrol.automation.model.Workflow.WorkflowStatus;
import com.agency.mtacontrol.automation.model.WorkflowNode.NodeStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import com.agency.mtacontrol.service.ThreadPoolManager;
import java.util.function.Consumer;

/**
 * Executes workflow instances.
 * Handles node execution, data passing, error handling, and state management.
 */
public class WorkflowExecutor {

    private static final Logger log = LoggerFactory.getLogger(WorkflowExecutor.class);

    private final ExecutorService executorService;
    private final Map<String, NodeExecutor<?>> nodeExecutors = new HashMap<>();
    private final Map<String, WorkflowExecution> activeExecutions = new ConcurrentHashMap<>();

    public WorkflowExecutor() {
        this.executorService = Executors.newFixedThreadPool(
                Math.max(2, Runtime.getRuntime().availableProcessors()),
                r -> {
                    Thread t = new Thread(r, "WorkflowExecutor");
                    t.setDaemon(true);
                    return t;
                }
        );

        // Register default node executors
        registerDefaultExecutors();
    }

    private void registerDefaultExecutors() {
        // Logic nodes
        registerExecutor("logic_delay", new DelayNodeExecutor());
        registerExecutor("logic_condition", new ConditionNodeExecutor());
        registerExecutor("logic_loop", new LoopNodeExecutor());
        registerExecutor("logic_set_variable", new SetVariableNodeExecutor());

        // Utility nodes
        registerExecutor("util_log", new LogNodeExecutor());
        registerExecutor("util_notification", new NotificationNodeExecutor());

        // Trigger nodes (pass-through)
        registerExecutor("manual_trigger", new PassThroughExecutor());
        registerExecutor("schedule_trigger", new PassThroughExecutor());
        registerExecutor("event_trigger", new PassThroughExecutor());

        // Config node (pass-through - just passes config values to context)
        registerExecutor("config_workflow", new ConfigNodeExecutor());

        // AWS, DNS, SSH nodes will be registered by the services that implement them
    }

    /**
     * Register a node executor for a specific node type.
     */
    public void registerExecutor(String nodeType, NodeExecutor<?> executor) {
        nodeExecutors.put(nodeType, executor);
        log.debug("Registered executor for node type: {}", nodeType);
    }

    /**
     * Execute a workflow asynchronously.
     */
    public CompletableFuture<WorkflowExecution> executeAsync(Workflow workflow) {
        return executeAsync(workflow, new HashMap<>(), null);
    }

    /**
     * Execute a workflow asynchronously with initial data and progress callback.
     */
    public CompletableFuture<WorkflowExecution> executeAsync(
            Workflow workflow,
            Map<String, Object> initialData,
            Consumer<WorkflowExecution> progressCallback) {

        WorkflowExecution execution = new WorkflowExecution(workflow);
        execution.setInitialData(initialData);
        activeExecutions.put(execution.getId(), execution);

        return CompletableFuture.supplyAsync(() -> {
            try {
                execute(execution, progressCallback);
            } catch (Exception e) {
                execution.setStatus(WorkflowStatus.FAILED);
                execution.setError(e.getMessage());
                log.error("Workflow execution failed: {}", workflow.getName(), e);
            } finally {
                activeExecutions.remove(execution.getId());
            }
            return execution;
        }, executorService, ThreadPoolManager.get().ioPool(), ThreadPoolManager.get().ioPool());
    }

    /**
     * Execute a workflow synchronously.
     */
    public WorkflowExecution executeSync(Workflow workflow, Map<String, Object> initialData) {
        WorkflowExecution execution = new WorkflowExecution(workflow);
        execution.setInitialData(initialData);

        try {
            execute(execution, null);
        } catch (Exception e) {
            execution.setStatus(WorkflowStatus.FAILED);
            execution.setError(e.getMessage());
            log.error("Workflow execution failed: {}", workflow.getName(), e);
        }

        return execution;
    }

    /**
     * Core execution logic.
     */
    private void execute(WorkflowExecution execution, Consumer<WorkflowExecution> progressCallback) {
        Workflow workflow = execution.getWorkflow();
        log.info("Starting workflow execution: {} ({})", workflow.getName(), execution.getId());

        execution.setStatus(WorkflowStatus.RUNNING);
        execution.setStartedAt(Instant.now());
        notifyProgress(execution, progressCallback);

        // Validate workflow
        List<String> errors = workflow.validate();
        if (!errors.isEmpty()) {
            execution.setStatus(WorkflowStatus.FAILED);
            execution.setError("Validation failed: " + String.join(", ", errors));
            return;
        }

        // Find start nodes
        List<WorkflowNode> startNodes = workflow.getStartNodes();
        if (startNodes.isEmpty()) {
            execution.setStatus(WorkflowStatus.FAILED);
            execution.setError("No start nodes found in workflow");
            return;
        }

        // Initialize context with variables and initial data
        ExecutionContext context = new ExecutionContext();
        context.getVariables().putAll(workflow.getVariables());
        context.getVariables().putAll(execution.getInitialData());

        // Execute starting from start nodes
        try {
            for (WorkflowNode startNode : startNodes) {
                executeNode(startNode, context, execution, progressCallback);
            }

            // Check final status
            boolean allSucceeded = execution.getNodeResults().values().stream()
                    .allMatch(r -> r.getStatus() == NodeStatus.COMPLETED || r.getStatus() == NodeStatus.SKIPPED);

            execution.setStatus(allSucceeded ? WorkflowStatus.COMPLETED : WorkflowStatus.FAILED);

        } catch (WorkflowCancelledException e) {
            execution.setStatus(WorkflowStatus.CANCELLED);
            log.info("Workflow cancelled: {}", workflow.getName());
        } catch (Exception e) {
            execution.setStatus(WorkflowStatus.FAILED);
            execution.setError(e.getMessage());
            log.error("Workflow execution error", e);
        }

        execution.setCompletedAt(Instant.now());
        notifyProgress(execution, progressCallback);

        log.info("Workflow execution completed: {} - {} (duration: {})",
                workflow.getName(), execution.getStatus(),
                Duration.between(execution.getStartedAt(), execution.getCompletedAt()));
    }

    /**
     * Execute a single node and its successors.
     */
    private void executeNode(
            WorkflowNode node,
            ExecutionContext context,
            WorkflowExecution execution,
            Consumer<WorkflowExecution> progressCallback) {

        if (execution.isCancelled()) {
            throw new WorkflowCancelledException();
        }

        // Skip disabled nodes
        if (!node.isEnabled()) {
            NodeResult result = new NodeResult(node.getId(), NodeStatus.SKIPPED);
            result.setMessage("Node is disabled");
            execution.addNodeResult(result);
            executeSuccessors(node, "output", context, execution, progressCallback);
            return;
        }

        log.debug("Executing node: {} ({})", node.getName(), node.getNodeType());
        node.setStatus(NodeStatus.RUNNING);
        notifyProgress(execution, progressCallback);

        NodeResult result = new NodeResult(node.getId(), NodeStatus.RUNNING);
        result.setStartedAt(Instant.now());

        try {
            // Get executor for this node type
            @SuppressWarnings("unchecked")
            NodeExecutor<WorkflowNode> executor = (NodeExecutor<WorkflowNode>) nodeExecutors.get(node.getNodeType());

            if (executor == null) {
                throw new IllegalStateException("No executor registered for node type: " + node.getNodeType());
            }

            // Execute the node
            NodeExecutionResult execResult = executor.execute(node, context);

            // Update result
            result.setStatus(execResult.isSuccess() ? NodeStatus.COMPLETED : NodeStatus.FAILED);
            result.setMessage(execResult.getMessage());
            result.setOutputData(execResult.getOutputData());
            result.setCompletedAt(Instant.now());

            // Update node state
            node.setStatus(result.getStatus());
            node.setStatusMessage(result.getMessage());
            node.setOutputData(execResult.getOutputData());

            // Add to context for next nodes
            context.setLastOutput(execResult.getOutputData());
            context.getNodeOutputs().put(node.getId(), execResult.getOutputData());

            execution.addNodeResult(result);
            notifyProgress(execution, progressCallback);

            // Execute successors based on output port
            String outputPort = execResult.getOutputPort() != null ? execResult.getOutputPort() : "output";
            executeSuccessors(node, outputPort, context, execution, progressCallback);

        } catch (Exception e) {
            result.setStatus(NodeStatus.FAILED);
            result.setMessage(e.getMessage());
            result.setCompletedAt(Instant.now());
            node.setStatus(NodeStatus.FAILED);
            node.setStatusMessage(e.getMessage());

            execution.addNodeResult(result);
            notifyProgress(execution, progressCallback);

            // Check if we should continue on error
            if (!execution.getWorkflow().getSettings().isContinueOnError()) {
                throw new RuntimeException("Node execution failed: " + node.getName(), e);
            }

            log.warn("Node {} failed, continuing due to continueOnError setting: {}",
                    node.getName(), e.getMessage());
        }
    }

    /**
     * Execute successor nodes connected to the specified output port.
     */
    private void executeSuccessors(
            WorkflowNode node,
            String outputPort,
            ExecutionContext context,
            WorkflowExecution execution,
            Consumer<WorkflowExecution> progressCallback) {

        Workflow workflow = execution.getWorkflow();

        // Find connections from this node's output port
        List<NodeConnection> outgoingConnections = workflow.getConnections().stream()
                .filter(c -> c.getFromNodeId().equals(node.getId()))
                .filter(c -> c.getFromPort().equals(outputPort))
                .toList();

        // Execute connected nodes
        for (NodeConnection conn : outgoingConnections) {
            Optional<WorkflowNode> nextNode = workflow.getNode(conn.getToNodeId());
            nextNode.ifPresent(n -> executeNode(n, context, execution, progressCallback));
        }
    }

    private void notifyProgress(WorkflowExecution execution, Consumer<WorkflowExecution> callback) {
        if (callback != null) {
            try {
                callback.accept(execution);
            } catch (Exception e) {
                log.warn("Progress callback failed", e);
            }
        }
    }

    /**
     * Cancel an active workflow execution.
     */
    public boolean cancelExecution(String executionId) {
        WorkflowExecution execution = activeExecutions.get(executionId);
        if (execution != null) {
            execution.setCancelled(true);
            log.info("Cancellation requested for execution: {}", executionId);
            return true;
        }
        return false;
    }

    /**
     * Get active executions.
     */
    public Collection<WorkflowExecution> getActiveExecutions() {
        return Collections.unmodifiableCollection(activeExecutions.values());
    }

    /**
     * Shutdown the executor.
     */
    public void shutdown() {
        executorService.shutdown();
        try {
            if (!executorService.awaitTermination(30, TimeUnit.SECONDS)) {
                executorService.shutdownNow();
            }
        } catch (InterruptedException e) {
            executorService.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }

    // ============= Built-in Node Executors =============

    private static class PassThroughExecutor implements NodeExecutor<WorkflowNode> {
        @Override
        public NodeExecutionResult execute(WorkflowNode node, ExecutionContext context) {
            return NodeExecutionResult.success("Trigger activated", context.getLastOutput());
        }
    }

    /**
     * Config node executor - extracts configuration values and sets them as context variables.
     */
    private static class ConfigNodeExecutor implements NodeExecutor<WorkflowNode> {
        @Override
        public NodeExecutionResult execute(WorkflowNode node, ExecutionContext context) {
            Map<String, Object> config = node.getConfig();
            Map<String, Object> output = new HashMap<>();

            // Set each config value as a context variable under "config." prefix
            for (Map.Entry<String, Object> entry : config.entrySet()) {
                String key = entry.getKey();
                Object value = entry.getValue();

                // Store in context variables
                context.getVariables().put("config." + key, value);
                output.put(key, value);
            }

            log.debug("Config node set {} variables", config.size());
            return NodeExecutionResult.success(
                    "Configuration loaded: " + config.size() + " settings",
                    output
            );
        }
    }

    private static class DelayNodeExecutor implements NodeExecutor<WorkflowNode.DelayNode> {
        @Override
        public NodeExecutionResult execute(WorkflowNode.DelayNode node, ExecutionContext context) {
            int duration = node.getConfigValue("duration", 1000);
            String unit = node.getConfigValue("unit", "milliseconds");

            long delayMs = switch (unit) {
                case "seconds" -> duration * 1000L;
                case "minutes" -> duration * 60000L;
                case "hours" -> duration * 3600000L;
                default -> duration;
            };

            try {
                Thread.sleep(delayMs);
                return NodeExecutionResult.success(
                        String.format("Delayed for %d %s", duration, unit),
                        context.getLastOutput()
                );
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return NodeExecutionResult.failure("Delay interrupted");
            }
        }
    }

    private static class ConditionNodeExecutor implements NodeExecutor<WorkflowNode.ConditionNode> {
        @Override
        public NodeExecutionResult execute(WorkflowNode.ConditionNode node, ExecutionContext context) {
            String field = node.getConfigValue("field", "");
            String operator = node.getConfigValue("operator", "equals");
            String compareValue = node.getConfigValue("value", "");

            Object fieldValue = resolveField(field, context);
            boolean result = evaluateCondition(fieldValue, operator, compareValue);

            return NodeExecutionResult.success(
                    String.format("Condition: %s %s %s = %s", field, operator, compareValue, result),
                    context.getLastOutput(),
                    result ? "true" : "false"
            );
        }

        private Object resolveField(String field, ExecutionContext context) {
            if (field.startsWith("input.")) {
                String key = field.substring(6);
                Map<String, Object> lastOutput = context.getLastOutput();
                return lastOutput != null ? lastOutput.get(key) : null;
            }
            return context.getVariables().get(field);
        }

        private boolean evaluateCondition(Object fieldValue, String operator, String compareValue) {
            String strValue = fieldValue != null ? fieldValue.toString() : "";

            return switch (operator) {
                case "equals" -> strValue.equals(compareValue);
                case "not_equals" -> !strValue.equals(compareValue);
                case "contains" -> strValue.contains(compareValue);
                case "is_empty" -> strValue.isEmpty();
                case "is_not_empty" -> !strValue.isEmpty();
                case "greater_than" -> {
                    try {
                        yield Double.parseDouble(strValue) > Double.parseDouble(compareValue);
                    } catch (NumberFormatException e) {
                        yield false;
                    }
                }
                case "less_than" -> {
                    try {
                        yield Double.parseDouble(strValue) < Double.parseDouble(compareValue);
                    } catch (NumberFormatException e) {
                        yield false;
                    }
                }
                default -> false;
            };
        }
    }

    private static class LoopNodeExecutor implements NodeExecutor<WorkflowNode.LoopNode> {
        @Override
        public NodeExecutionResult execute(WorkflowNode.LoopNode node, ExecutionContext context) {
            // Loop execution is handled specially by the workflow executor
            // This just signals the loop should process items
            Map<String, Object> output = new HashMap<>(context.getLastOutput() != null ? context.getLastOutput() : Map.of());
            return NodeExecutionResult.success("Loop started", output, "item");
        }
    }

    private static class SetVariableNodeExecutor implements NodeExecutor<WorkflowNode.SetVariableNode> {
        @Override
        public NodeExecutionResult execute(WorkflowNode.SetVariableNode node, ExecutionContext context) {
            String varName = node.getConfigValue("variableName", "");
            String value = node.getConfigValue("value", "");

            // Simple template substitution
            String resolvedValue = resolveTemplate(value, context);
            context.getVariables().put(varName, resolvedValue);

            return NodeExecutionResult.success(
                    String.format("Set %s = %s", varName, resolvedValue),
                    Map.of(varName, resolvedValue)
            );
        }

        private String resolveTemplate(String template, ExecutionContext context) {
            String result = template;

            // Replace {{variable}} patterns
            for (Map.Entry<String, Object> entry : context.getVariables().entrySet()) {
                result = result.replace("{{" + entry.getKey() + "}}", String.valueOf(entry.getValue()));
            }

            // Replace {{input.field}} patterns
            if (context.getLastOutput() != null) {
                for (Map.Entry<String, Object> entry : context.getLastOutput().entrySet()) {
                    result = result.replace("{{input." + entry.getKey() + "}}", String.valueOf(entry.getValue()));
                }
            }

            return result;
        }
    }

    private static class LogNodeExecutor implements NodeExecutor<WorkflowNode.LogNode> {
        @Override
        public NodeExecutionResult execute(WorkflowNode.LogNode node, ExecutionContext context) {
            String message = node.getConfigValue("message", "");
            String level = node.getConfigValue("level", "info");

            // Resolve template
            String resolved = message;
            for (Map.Entry<String, Object> entry : context.getVariables().entrySet()) {
                resolved = resolved.replace("{{" + entry.getKey() + "}}", String.valueOf(entry.getValue()));
            }

            // Log at appropriate level
            switch (level) {
                case "debug" -> log.debug("[Workflow] {}", resolved);
                case "warn" -> log.warn("[Workflow] {}", resolved);
                case "error" -> log.error("[Workflow] {}", resolved);
                default -> log.info("[Workflow] {}", resolved);
            }

            return NodeExecutionResult.success("Logged: " + resolved, context.getLastOutput());
        }
    }

    private static class NotificationNodeExecutor implements NodeExecutor<WorkflowNode.NotificationNode> {
        @Override
        public NodeExecutionResult execute(WorkflowNode.NotificationNode node, ExecutionContext context) {
            String type = node.getConfigValue("type", "toast");
            String title = node.getConfigValue("title", "");
            String message = node.getConfigValue("message", "");
            String level = node.getConfigValue("level", "info");

            // For now, just log the notification
            // In a real implementation, this would show a toast or send an email
            log.info("[Notification:{}] {} - {}: {}", type, level.toUpperCase(), title, message);

            return NodeExecutionResult.success(
                    String.format("Notification sent: %s", title),
                    context.getLastOutput()
            );
        }
    }

    /**
     * Exception thrown when workflow is cancelled.
     */
    private static class WorkflowCancelledException extends RuntimeException {
        public WorkflowCancelledException() {
            super("Workflow cancelled");
        }
    }
}
