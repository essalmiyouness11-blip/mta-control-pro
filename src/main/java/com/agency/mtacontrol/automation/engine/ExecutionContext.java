package com.agency.mtacontrol.automation.engine;

import java.util.HashMap;
import java.util.Map;

/**
 * Execution context passed between nodes during workflow execution.
 * Contains variables, node outputs, and the last output data.
 */
public class ExecutionContext {

    private final Map<String, Object> variables = new HashMap<>();
    private final Map<String, Map<String, Object>> nodeOutputs = new HashMap<>();
    private Map<String, Object> lastOutput = new HashMap<>();

    public ExecutionContext() {
    }

    /**
     * Get workflow variables.
     */
    public Map<String, Object> getVariables() {
        return variables;
    }

    /**
     * Get a variable value.
     */
    @SuppressWarnings("unchecked")
    public <T> T getVariable(String name, T defaultValue) {
        Object value = variables.get(name);
        if (value == null) return defaultValue;
        try {
            return (T) value;
        } catch (ClassCastException e) {
            return defaultValue;
        }
    }

    /**
     * Set a variable value.
     */
    public void setVariable(String name, Object value) {
        variables.put(name, value);
    }

    /**
     * Get outputs from all executed nodes.
     */
    public Map<String, Map<String, Object>> getNodeOutputs() {
        return nodeOutputs;
    }

    /**
     * Get output from a specific node.
     */
    public Map<String, Object> getNodeOutput(String nodeId) {
        return nodeOutputs.getOrDefault(nodeId, Map.of());
    }

    /**
     * Get the output from the last executed node.
     */
    public Map<String, Object> getLastOutput() {
        return lastOutput;
    }

    /**
     * Set the output from the last executed node.
     */
    public void setLastOutput(Map<String, Object> lastOutput) {
        this.lastOutput = lastOutput != null ? lastOutput : new HashMap<>();
    }

    /**
     * Get a value from the last output.
     */
    @SuppressWarnings("unchecked")
    public <T> T getLastOutputValue(String key, T defaultValue) {
        if (lastOutput == null) return defaultValue;
        Object value = lastOutput.get(key);
        if (value == null) return defaultValue;
        try {
            return (T) value;
        } catch (ClassCastException e) {
            return defaultValue;
        }
    }

    /**
     * Resolve a value reference.
     * Supports:
     * - {{variableName}} - workflow variable
     * - {{input.fieldName}} - field from last output
     * - {{nodes.nodeId.fieldName}} - field from specific node output
     */
    public String resolve(String template) {
        if (template == null) return null;

        String result = template;

        // Replace {{variable}} patterns
        for (Map.Entry<String, Object> entry : variables.entrySet()) {
            result = result.replace("{{" + entry.getKey() + "}}", String.valueOf(entry.getValue()));
        }

        // Replace {{input.field}} patterns
        if (lastOutput != null) {
            for (Map.Entry<String, Object> entry : lastOutput.entrySet()) {
                result = result.replace("{{input." + entry.getKey() + "}}", String.valueOf(entry.getValue()));
            }
        }

        // Replace {{nodes.nodeId.field}} patterns
        for (Map.Entry<String, Map<String, Object>> nodeEntry : nodeOutputs.entrySet()) {
            String nodeId = nodeEntry.getKey();
            for (Map.Entry<String, Object> fieldEntry : nodeEntry.getValue().entrySet()) {
                result = result.replace(
                        "{{nodes." + nodeId + "." + fieldEntry.getKey() + "}}",
                        String.valueOf(fieldEntry.getValue())
                );
            }
        }

        return result;
    }

    @Override
    public String toString() {
        return String.format("ExecutionContext{variables=%d, nodeOutputs=%d}",
                variables.size(), nodeOutputs.size());
    }
}
