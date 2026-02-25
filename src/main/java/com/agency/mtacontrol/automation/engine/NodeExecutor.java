package com.agency.mtacontrol.automation.engine;

import com.agency.mtacontrol.automation.model.WorkflowNode;

/**
 * Interface for node executors.
 * Each node type has a corresponding executor that implements its logic.
 *
 * @param <T> The specific node type this executor handles
 */
@FunctionalInterface
public interface NodeExecutor<T extends WorkflowNode> {

    /**
     * Execute the node.
     *
     * @param node The node to execute
     * @param context The execution context containing variables and data
     * @return The execution result
     */
    NodeExecutionResult execute(T node, ExecutionContext context);
}
