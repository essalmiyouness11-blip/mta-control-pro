package com.agency.mtacontrol.automation.engine;

import java.util.HashMap;
import java.util.Map;

/**
 * Result of executing a workflow node.
 */
public class NodeExecutionResult {

    private final boolean success;
    private final String message;
    private final Map<String, Object> outputData;
    private final String outputPort; // Which output port to use (for branching)

    private NodeExecutionResult(boolean success, String message, Map<String, Object> outputData, String outputPort) {
        this.success = success;
        this.message = message;
        this.outputData = outputData != null ? outputData : new HashMap<>();
        this.outputPort = outputPort;
    }

    /**
     * Create a successful result.
     */
    public static NodeExecutionResult success(String message) {
        return new NodeExecutionResult(true, message, new HashMap<>(), "output");
    }

    /**
     * Create a successful result with output data.
     */
    public static NodeExecutionResult success(String message, Map<String, Object> outputData) {
        return new NodeExecutionResult(true, message, outputData, "output");
    }

    /**
     * Create a successful result with output data and specific output port.
     */
    public static NodeExecutionResult success(String message, Map<String, Object> outputData, String outputPort) {
        return new NodeExecutionResult(true, message, outputData, outputPort);
    }

    /**
     * Create a failure result.
     */
    public static NodeExecutionResult failure(String message) {
        return new NodeExecutionResult(false, message, new HashMap<>(), "error");
    }

    /**
     * Create a failure result with output data.
     */
    public static NodeExecutionResult failure(String message, Map<String, Object> outputData) {
        return new NodeExecutionResult(false, message, outputData, "error");
    }

    public boolean isSuccess() {
        return success;
    }

    public String getMessage() {
        return message;
    }

    public Map<String, Object> getOutputData() {
        return outputData;
    }

    public String getOutputPort() {
        return outputPort;
    }

    @Override
    public String toString() {
        return String.format("NodeExecutionResult{success=%s, message='%s', outputPort='%s'}",
                success, message, outputPort);
    }
}
