package com.agency.mtacontrol.automation.service;

import com.agency.mtacontrol.automation.engine.*;
import com.agency.mtacontrol.automation.model.Workflow;
import com.agency.mtacontrol.automation.model.WorkflowTrigger;
import com.agency.mtacontrol.security.VaultService;
import com.agency.mtacontrol.service.cloud.AWSClientFactory;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

/**
 * Service for managing workflows.
 * Handles persistence, scheduling, and execution of workflows.
 */
public class WorkflowService {

    private static final Logger log = LoggerFactory.getLogger(WorkflowService.class);
    private static final String WORKFLOWS_DIR = "workflows";
    private static final String WORKFLOW_EXTENSION = ".workflow.json";

    private static WorkflowService instance;

    private final Path workflowsDirectory;
    private final ObjectMapper mapper;
    private final WorkflowExecutor executor;
    private final ScheduledExecutorService scheduler;

    private final Map<String, Workflow> workflows = new ConcurrentHashMap<>();
    private final Map<String, ScheduledFuture<?>> scheduledTasks = new ConcurrentHashMap<>();
    private final List<WorkflowExecution> executionHistory = Collections.synchronizedList(new ArrayList<>());

    private static final int MAX_HISTORY_SIZE = 100;

    // Services registered for workflow execution
    private VaultService vaultService;
    private AWSClientFactory awsClientFactory;

    public WorkflowService(Path dataDirectory) {
        this.workflowsDirectory = dataDirectory.resolve(WORKFLOWS_DIR);
        this.mapper = new ObjectMapper()
                .registerModule(new JavaTimeModule())
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
                .enable(SerializationFeature.INDENT_OUTPUT);
        this.executor = new WorkflowExecutor();
        this.scheduler = Executors.newScheduledThreadPool(2, r -> {
            Thread t = new Thread(r, "WorkflowScheduler");
            t.setDaemon(true);
            return t;
        });

        // Create workflows directory
        try {
            Files.createDirectories(workflowsDirectory);
        } catch (IOException e) {
            log.error("Failed to create workflows directory", e);
        }

        // Load existing workflows
        loadWorkflows();

        // Start scheduler for enabled workflows
        scheduleEnabledWorkflows();

        log.info("WorkflowService initialized with {} workflows", workflows.size());
    }

    /**
     * Get singleton instance.
     */
    public static synchronized WorkflowService getInstance(Path dataDirectory) {
        if (instance == null) {
            instance = new WorkflowService(dataDirectory);
        }
        return instance;
    }

    /**
     * Get the workflow executor for registering custom node executors.
     */
    public WorkflowExecutor getExecutor() {
        return executor;
    }

    /**
     * Get the VaultService for accessing credentials and vault data.
     */
    public VaultService getVaultService() {
        return vaultService;
    }

    /**
     * Get the AWS client factory.
     */
    public AWSClientFactory getAwsClientFactory() {
        return awsClientFactory;
    }

    /**
     * Register all node executors for AWS, DNS, SSH, Desec, and advanced logic operations.
     * This should be called after the VaultService and AWSClientFactory are initialized.
     */
    public void registerNodeExecutors(VaultService vaultService, AWSClientFactory awsClientFactory) {
        // Store references for later use
        this.vaultService = vaultService;
        this.awsClientFactory = awsClientFactory;

        if (awsClientFactory != null) {
            AWSNodeExecutors awsExecutors = new AWSNodeExecutors(awsClientFactory);
            awsExecutors.registerExecutors(executor);
        }

        if (vaultService != null) {
            DNSNodeExecutors dnsExecutors = new DNSNodeExecutors(vaultService);
            dnsExecutors.registerExecutors(executor);

            SSHNodeExecutors sshExecutors = new SSHNodeExecutors(vaultService);
            sshExecutors.registerExecutors(executor);

            // Register Desec DNS executors
            DesecNodeExecutors desecExecutors = new DesecNodeExecutors(vaultService);
            desecExecutors.registerExecutors(executor);

            // Register PMTA config management executors
            PmtaConfigNodeExecutors pmtaConfigExecutors = new PmtaConfigNodeExecutors(vaultService);
            pmtaConfigExecutors.registerExecutors(executor);
        }

        // Register advanced logic executors (no dependencies)
        AdvancedLogicExecutors advancedLogicExecutors = new AdvancedLogicExecutors();
        advancedLogicExecutors.registerExecutors(executor);

        log.info("All node executors registered successfully");
    }

    // ============= Workflow CRUD =============

    /**
     * Create a new workflow.
     */
    public Workflow createWorkflow(String name) {
        Workflow workflow = new Workflow(name);
        workflows.put(workflow.getId(), workflow);
        saveWorkflow(workflow);
        log.info("Created workflow: {} ({})", name, workflow.getId());
        return workflow;
    }

    /**
     * Save a workflow.
     */
    public void saveWorkflow(Workflow workflow) {
        workflow.setModifiedAt(Instant.now());
        workflows.put(workflow.getId(), workflow);

        Path filePath = workflowsDirectory.resolve(workflow.getId() + WORKFLOW_EXTENSION);
        try {
            mapper.writeValue(filePath.toFile(), workflow);
            log.debug("Saved workflow: {}", workflow.getName());
        } catch (IOException e) {
            log.error("Failed to save workflow: {}", workflow.getName(), e);
            throw new RuntimeException("Failed to save workflow", e);
        }

        // Update scheduling if enabled status changed
        updateScheduling(workflow);
    }

    /**
     * Get a workflow by ID.
     */
    public Optional<Workflow> getWorkflow(String id) {
        return Optional.ofNullable(workflows.get(id));
    }

    /**
     * Get all workflows.
     */
    public List<Workflow> getAllWorkflows() {
        return new ArrayList<>(workflows.values());
    }

    /**
     * Delete a workflow.
     */
    public boolean deleteWorkflow(String id) {
        Workflow workflow = workflows.remove(id);
        if (workflow != null) {
            // Cancel any scheduled task
            cancelScheduledTask(id);

            // Delete file
            Path filePath = workflowsDirectory.resolve(id + WORKFLOW_EXTENSION);
            try {
                Files.deleteIfExists(filePath);
                log.info("Deleted workflow: {} ({})", workflow.getName(), id);
                return true;
            } catch (IOException e) {
                log.error("Failed to delete workflow file", e);
            }
        }
        return false;
    }

    /**
     * Duplicate a workflow.
     */
    public Workflow duplicateWorkflow(String id) {
        Workflow original = workflows.get(id);
        if (original == null) {
            throw new IllegalArgumentException("Workflow not found: " + id);
        }

        try {
            // Deep copy via JSON serialization
            String json = mapper.writeValueAsString(original);
            Workflow copy = mapper.readValue(json, Workflow.class);

            // Generate new ID and update metadata
            copy.setId(UUID.randomUUID().toString());
            copy.setName(original.getName() + " (Copy)");
            copy.setCreatedAt(Instant.now());
            copy.setModifiedAt(Instant.now());
            copy.setEnabled(false); // Don't auto-enable duplicates

            workflows.put(copy.getId(), copy);
            saveWorkflow(copy);

            log.info("Duplicated workflow: {} -> {}", original.getName(), copy.getName());
            return copy;
        } catch (Exception e) {
            throw new RuntimeException("Failed to duplicate workflow", e);
        }
    }

    // ============= Workflow Execution =============

    /**
     * Execute a workflow manually.
     */
    public CompletableFuture<WorkflowExecution> executeWorkflow(String workflowId) {
        return executeWorkflow(workflowId, new HashMap<>(), null);
    }

    /**
     * Execute a workflow with initial data and progress callback.
     */
    public CompletableFuture<WorkflowExecution> executeWorkflow(
            String workflowId,
            Map<String, Object> initialData,
            Consumer<WorkflowExecution> progressCallback) {

        Workflow workflow = workflows.get(workflowId);
        if (workflow == null) {
            return CompletableFuture.failedFuture(
                    new IllegalArgumentException("Workflow not found: " + workflowId));
        }

        // Validate before execution
        List<String> errors = workflow.validate();
        if (!errors.isEmpty()) {
            return CompletableFuture.failedFuture(
                    new IllegalStateException("Workflow validation failed: " + String.join(", ", errors)));
        }

        log.info("Executing workflow: {}", workflow.getName());

        return executor.executeAsync(workflow, initialData, execution -> {
            // Add to history
            addToHistory(execution);

            // Update workflow state
            workflow.setLastRunAt(execution.getStartedAt());
            workflow.setLastRunResult(execution.getStatus().name());

            // Call user callback
            if (progressCallback != null) {
                progressCallback.accept(execution);
            }
        });
    }

    /**
     * Cancel a running workflow execution.
     */
    public boolean cancelExecution(String executionId) {
        return executor.cancelExecution(executionId);
    }

    /**
     * Get active executions.
     */
    public Collection<WorkflowExecution> getActiveExecutions() {
        return executor.getActiveExecutions();
    }

    /**
     * Get execution history.
     */
    public List<WorkflowExecution> getExecutionHistory() {
        return new ArrayList<>(executionHistory);
    }

    /**
     * Get execution history for a specific workflow.
     */
    public List<WorkflowExecution> getExecutionHistory(String workflowId) {
        return executionHistory.stream()
                .filter(e -> e.getWorkflow().getId().equals(workflowId))
                .toList();
    }

    // ============= Scheduling =============

    /**
     * Enable a workflow (starts scheduling if applicable).
     */
    public void enableWorkflow(String workflowId) {
        Workflow workflow = workflows.get(workflowId);
        if (workflow != null) {
            workflow.setEnabled(true);
            saveWorkflow(workflow);
        }
    }

    /**
     * Disable a workflow (stops scheduling).
     */
    public void disableWorkflow(String workflowId) {
        Workflow workflow = workflows.get(workflowId);
        if (workflow != null) {
            workflow.setEnabled(false);
            saveWorkflow(workflow);
        }
    }

    private void updateScheduling(Workflow workflow) {
        // Cancel existing scheduled task
        cancelScheduledTask(workflow.getId());

        // Schedule if enabled and has a scheduled trigger
        if (workflow.isEnabled() && workflow.getTrigger() != null &&
                workflow.getTrigger().getType() == WorkflowTrigger.TriggerType.SCHEDULED) {

            scheduleWorkflow(workflow);
        }
    }

    private void scheduleWorkflow(Workflow workflow) {
        WorkflowTrigger trigger = workflow.getTrigger();
        if (trigger == null || trigger.getCronExpression() == null) {
            return;
        }

        // Simple cron scheduling (for now, just daily at midnight)
        // A full implementation would use a cron parser library
        String cron = trigger.getCronExpression();

        // Parse simple patterns
        long intervalMs = parseSimpleCron(cron);
        if (intervalMs <= 0) {
            log.warn("Unsupported cron expression: {} - using daily schedule", cron);
            intervalMs = 24 * 60 * 60 * 1000; // Daily
        }

        ScheduledFuture<?> future = scheduler.scheduleAtFixedRate(() -> {
            try {
                log.info("Scheduled execution of workflow: {}", workflow.getName());
                executeWorkflow(workflow.getId());
            } catch (Exception e) {
                log.error("Scheduled workflow execution failed: {}", workflow.getName(), e);
            }
        }, intervalMs, intervalMs, TimeUnit.MILLISECONDS);

        scheduledTasks.put(workflow.getId(), future);
        log.info("Scheduled workflow: {} (interval: {}ms)", workflow.getName(), intervalMs);
    }

    private long parseSimpleCron(String cron) {
        // Simple parsing for common patterns
        // Full implementation would use quartz-scheduler or similar
        if (cron == null) return -1;

        return switch (cron.trim()) {
            case "* * * * *" -> 60 * 1000; // Every minute
            case "*/5 * * * *" -> 5 * 60 * 1000; // Every 5 minutes
            case "*/15 * * * *" -> 15 * 60 * 1000; // Every 15 minutes
            case "0 * * * *" -> 60 * 60 * 1000; // Every hour
            case "0 0 * * *" -> 24 * 60 * 60 * 1000; // Daily at midnight
            case "0 0 * * 0" -> 7 * 24 * 60 * 60 * 1000; // Weekly
            default -> -1;
        };
    }

    private void cancelScheduledTask(String workflowId) {
        ScheduledFuture<?> future = scheduledTasks.remove(workflowId);
        if (future != null) {
            future.cancel(false);
            log.debug("Cancelled scheduled task for workflow: {}", workflowId);
        }
    }

    // ============= Persistence =============

    private void loadWorkflows() {
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(workflowsDirectory, "*" + WORKFLOW_EXTENSION)) {
            for (Path file : stream) {
                try {
                    Workflow workflow = mapper.readValue(file.toFile(), Workflow.class);
                    workflows.put(workflow.getId(), workflow);
                    log.debug("Loaded workflow: {}", workflow.getName());
                } catch (Exception e) {
                    log.error("Failed to load workflow from: {}", file, e);
                }
            }
        } catch (IOException e) {
            log.error("Failed to list workflow files", e);
        }
    }

    private void scheduleEnabledWorkflows() {
        for (Workflow workflow : workflows.values()) {
            if (workflow.isEnabled() && workflow.getTrigger() != null &&
                    workflow.getTrigger().getType() == WorkflowTrigger.TriggerType.SCHEDULED) {
                scheduleWorkflow(workflow);
            }
        }
    }

    private void addToHistory(WorkflowExecution execution) {
        executionHistory.add(0, execution); // Add to beginning

        // Trim history if needed
        while (executionHistory.size() > MAX_HISTORY_SIZE) {
            executionHistory.remove(executionHistory.size() - 1);
        }
    }

    // ============= Lifecycle =============

    /**
     * Shutdown the service.
     */
    public void shutdown() {
        log.info("Shutting down WorkflowService...");

        // Cancel all scheduled tasks
        for (ScheduledFuture<?> future : scheduledTasks.values()) {
            future.cancel(false);
        }
        scheduledTasks.clear();

        // Shutdown scheduler
        scheduler.shutdown();
        try {
            if (!scheduler.awaitTermination(10, TimeUnit.SECONDS)) {
                scheduler.shutdownNow();
            }
        } catch (InterruptedException e) {
            scheduler.shutdownNow();
            Thread.currentThread().interrupt();
        }

        // Shutdown executor
        executor.shutdown();

        log.info("WorkflowService shutdown complete");
    }
}
