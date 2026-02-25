package com.agency.mtacontrol.workflow;

import com.agency.mtacontrol.service.cloud.AWSClientFactory;
import com.agency.mtacontrol.service.cloud.EC2InstanceService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.services.ec2.Ec2Client;
import software.amazon.awssdk.services.ec2.model.*;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Bulk Instance Management Workflow - Manage multiple EC2 instances.
 *
 * This workflow provides bulk operations for EC2 instances:
 * - Bulk start instances
 * - Bulk stop instances (graceful or forced)
 * - Bulk reboot instances
 * - Bulk terminate instances
 * - Filter instances by state/tags
 * - Analyze instance states
 *
 * All operations use the EC2InstanceService for consistency and parallel processing.
 */
public class BulkInstanceManagementWorkflow {

    private static final Logger log = LoggerFactory.getLogger(BulkInstanceManagementWorkflow.class);

    private final AWSClientFactory clientFactory;
    private final EC2InstanceService instanceService;

    public BulkInstanceManagementWorkflow(AWSClientFactory clientFactory) {
        this.clientFactory = clientFactory;
        this.instanceService = new EC2InstanceService(clientFactory);
    }

    /**
     * Analyzes the current state of instances.
     *
     * @param instanceIds List of instance IDs to analyze
     * @return Analysis result with instance states
     */
    public InstanceAnalysis analyzeInstances(List<String> instanceIds) {
        InstanceAnalysis analysis = new InstanceAnalysis();
        analysis.totalInstances = instanceIds.size();

        log.info("Analyzing {} instance(s)", instanceIds.size());

        try { Ec2Client ec2 = clientFactory.createEc2Client();
            // Batch instances (AWS accepts up to 1000, we use 100 for safety)
            for (int i = 0; i < instanceIds.size(); i += 100) {
                List<String> batch = instanceIds.subList(i, Math.min(i + 100, instanceIds.size()));

                DescribeInstancesRequest request = DescribeInstancesRequest.builder()
                        .instanceIds(batch)
                        .build();

                DescribeInstancesResponse response = ec2.describeInstances(request);

                for (Reservation reservation : response.reservations()) {
                    for (Instance instance : reservation.instances()) {
                        InstanceInfo info = new InstanceInfo();
                        info.instanceId = instance.instanceId();
                        info.instanceType = instance.instanceTypeAsString();
                        info.state = instance.state().nameAsString();
                        info.publicIp = instance.publicIpAddress();
                        info.privateIp = instance.privateIpAddress();
                        info.launchTime = instance.launchTime() != null ? instance.launchTime().toString() : null;

                        // Extract tags
                        if (instance.hasTags()) {
                            info.tags = instance.tags().stream()
                                    .collect(Collectors.toMap(Tag::key, Tag::value));
                            info.name = info.tags.getOrDefault("Name", "");
                        }

                        analysis.instances.add(info);

                        // Categorize by state
                        switch (instance.state().name()) {
                            case RUNNING:
                                analysis.runningCount++;
                                analysis.runningInstances.add(info);
                                break;
                            case STOPPED:
                                analysis.stoppedCount++;
                                analysis.stoppedInstances.add(info);
                                break;
                            case PENDING:
                                analysis.pendingCount++;
                                break;
                            case STOPPING:
                                analysis.stoppingCount++;
                                break;
                            case SHUTTING_DOWN:
                            case TERMINATED:
                                analysis.terminatedCount++;
                                break;
                        }
                    }
                }
            }

            log.info("Analysis complete: {} running, {} stopped, {} other",
                    analysis.runningCount, analysis.stoppedCount,
                    analysis.totalInstances - analysis.runningCount - analysis.stoppedCount);

        } catch (Exception e) {
            log.error("Error analyzing instances", e);
            analysis.error = e.getMessage();
        }

        return analysis;
    }

    /**
     * Starts multiple stopped instances.
     *
     * @param instanceIds List of instance IDs to start
     * @param progressCallback Optional progress callback
     * @return Result of the start operation
     */
    public InstanceOperationResult startInstances(List<String> instanceIds,
                                                    ProgressCallback progressCallback) {
        InstanceOperationResult result = new InstanceOperationResult();
        result.totalInstances = instanceIds.size();
        result.operation = "start";

        log.info("Starting bulk instance start for {} instance(s)", instanceIds.size());

        if (progressCallback != null) {
            progressCallback.onProgress("Starting instances...", 0, instanceIds.size());
        }

        EC2InstanceService.OperationResult serviceResult = instanceService.startInstancesParallel(
                instanceIds,
                progressCallback != null ? (msg, cur, tot) -> progressCallback.onProgress(msg, cur, tot) : null
        );

        result.success = serviceResult.isSuccess();
        result.message = serviceResult.getMessage();
        result.details = serviceResult.getDetails();

        if (serviceResult.isSuccess()) {
            result.successCount = instanceIds.size();
            log.info("Successfully started {} instance(s)", instanceIds.size());
        }

        if (progressCallback != null) {
            progressCallback.onProgress("Start complete", instanceIds.size(), instanceIds.size());
        }

        return result;
    }

    /**
     * Stops multiple running instances.
     *
     * @param instanceIds List of instance IDs to stop
     * @param force Whether to force stop (no graceful shutdown)
     * @param progressCallback Optional progress callback
     * @return Result of the stop operation
     */
    public InstanceOperationResult stopInstances(List<String> instanceIds,
                                                   boolean force,
                                                   ProgressCallback progressCallback) {
        InstanceOperationResult result = new InstanceOperationResult();
        result.totalInstances = instanceIds.size();
        result.operation = force ? "force-stop" : "stop";

        log.info("Starting bulk instance stop for {} instance(s) (force={})", instanceIds.size(), force);

        if (progressCallback != null) {
            progressCallback.onProgress("Stopping instances...", 0, instanceIds.size());
        }

        EC2InstanceService.OperationResult serviceResult = instanceService.stopInstancesParallel(
                instanceIds,
                force,
                progressCallback != null ? (msg, cur, tot) -> progressCallback.onProgress(msg, cur, tot) : null
        );

        result.success = serviceResult.isSuccess();
        result.message = serviceResult.getMessage();
        result.details = serviceResult.getDetails();

        if (serviceResult.isSuccess()) {
            result.successCount = instanceIds.size();
            log.info("Successfully stopped {} instance(s)", instanceIds.size());
        }

        if (progressCallback != null) {
            progressCallback.onProgress("Stop complete", instanceIds.size(), instanceIds.size());
        }

        return result;
    }

    /**
     * Reboots multiple running instances.
     *
     * @param instanceIds List of instance IDs to reboot
     * @param progressCallback Optional progress callback
     * @return Result of the reboot operation
     */
    public InstanceOperationResult rebootInstances(List<String> instanceIds,
                                                     ProgressCallback progressCallback) {
        InstanceOperationResult result = new InstanceOperationResult();
        result.totalInstances = instanceIds.size();
        result.operation = "reboot";

        log.info("Starting bulk instance reboot for {} instance(s)", instanceIds.size());

        if (progressCallback != null) {
            progressCallback.onProgress("Rebooting instances...", 0, instanceIds.size());
        }

        EC2InstanceService.OperationResult serviceResult = instanceService.rebootInstancesParallel(
                instanceIds,
                progressCallback != null ? (msg, cur, tot) -> progressCallback.onProgress(msg, cur, tot) : null
        );

        result.success = serviceResult.isSuccess();
        result.message = serviceResult.getMessage();
        result.details = serviceResult.getDetails();

        if (serviceResult.isSuccess()) {
            result.successCount = instanceIds.size();
            log.info("Successfully rebooted {} instance(s)", instanceIds.size());
        }

        if (progressCallback != null) {
            progressCallback.onProgress("Reboot complete", instanceIds.size(), instanceIds.size());
        }

        return result;
    }

    /**
     * Terminates multiple instances.
     * WARNING: This is a destructive operation!
     *
     * @param instanceIds List of instance IDs to terminate
     * @param progressCallback Optional progress callback
     * @return Result of the terminate operation
     */
    public InstanceOperationResult terminateInstances(List<String> instanceIds,
                                                        ProgressCallback progressCallback) {
        InstanceOperationResult result = new InstanceOperationResult();
        result.totalInstances = instanceIds.size();
        result.operation = "terminate";

        log.warn("Starting bulk instance termination for {} instance(s) - DESTRUCTIVE OPERATION",
                instanceIds.size());

        if (progressCallback != null) {
            progressCallback.onProgress("Terminating instances...", 0, instanceIds.size());
        }

        EC2InstanceService.OperationResult serviceResult = instanceService.terminateInstancesParallel(
                instanceIds,
                progressCallback != null ? (msg, cur, tot) -> progressCallback.onProgress(msg, cur, tot) : null
        );

        result.success = serviceResult.isSuccess();
        result.message = serviceResult.getMessage();
        result.details = serviceResult.getDetails();

        if (serviceResult.isSuccess()) {
            result.successCount = instanceIds.size();
            log.info("Successfully terminated {} instance(s)", instanceIds.size());
        }

        if (progressCallback != null) {
            progressCallback.onProgress("Terminate complete", instanceIds.size(), instanceIds.size());
        }

        return result;
    }

    /**
     * Filters instances by state.
     *
     * @param instanceIds List of instance IDs to filter
     * @param state Desired state (running, stopped, etc.)
     * @return Filtered list of instance IDs matching the state
     */
    public List<String> filterByState(List<String> instanceIds, String state) {
        InstanceAnalysis analysis = analyzeInstances(instanceIds);

        if (analysis.error != null) {
            log.error("Error filtering by state: {}", analysis.error);
            return List.of();
        }

        return analysis.instances.stream()
                .filter(info -> info.state.equalsIgnoreCase(state))
                .map(info -> info.instanceId)
                .collect(Collectors.toList());
    }

    /**
     * Filters instances by tag value.
     *
     * @param instanceIds List of instance IDs to filter
     * @param tagKey Tag key to match
     * @param tagValue Tag value to match (null to match any value)
     * @return Filtered list of instance IDs matching the tag
     */
    public List<String> filterByTag(List<String> instanceIds, String tagKey, String tagValue) {
        InstanceAnalysis analysis = analyzeInstances(instanceIds);

        if (analysis.error != null) {
            log.error("Error filtering by tag: {}", analysis.error);
            return List.of();
        }

        return analysis.instances.stream()
                .filter(info -> info.tags.containsKey(tagKey))
                .filter(info -> tagValue == null || tagValue.equals(info.tags.get(tagKey)))
                .map(info -> info.instanceId)
                .collect(Collectors.toList());
    }

    // ===== Result Classes =====

    /**
     * Analysis of instance states.
     */
    public static class InstanceAnalysis {
        public int totalInstances;
        public int runningCount;
        public int stoppedCount;
        public int pendingCount;
        public int stoppingCount;
        public int terminatedCount;
        public List<InstanceInfo> instances = new ArrayList<>();
        public List<InstanceInfo> runningInstances = new ArrayList<>();
        public List<InstanceInfo> stoppedInstances = new ArrayList<>();
        public String error;

        public String getSummary() {
            return String.format("Total: %d, Running: %d, Stopped: %d, Other: %d",
                    totalInstances, runningCount, stoppedCount,
                    pendingCount + stoppingCount + terminatedCount);
        }
    }

    /**
     * Information about a single instance.
     */
    public static class InstanceInfo {
        public String instanceId;
        public String instanceType;
        public String state;
        public String publicIp;
        public String privateIp;
        public String launchTime;
        public String name = "";
        public Map<String, String> tags = new HashMap<>();
    }

    /**
     * Result of instance bulk operation.
     */
    public static class InstanceOperationResult {
        public int totalInstances;
        public int successCount;
        public int failedCount;
        public String operation;
        public boolean success;
        public String message;
        public String details;

        public String getSummary() {
            return String.format("%s: %d/%d instances",
                    operation.toUpperCase(), successCount, totalInstances);
        }
    }

    /**
     * Progress callback interface.
     */
    @FunctionalInterface
    public interface ProgressCallback {
        void onProgress(String message, int current, int total);
    }
}
