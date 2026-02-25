package com.agency.mtacontrol.automation.engine;

import com.agency.mtacontrol.automation.model.WorkflowNode;
import com.agency.mtacontrol.model.IpAllocation;
import com.agency.mtacontrol.service.cloud.AWSClientFactory;
import com.agency.mtacontrol.service.cloud.ElasticIPService;
import com.agency.mtacontrol.service.cloud.PTRRecordService;
import com.agency.mtacontrol.service.cloud.common.OperationResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.services.ec2.Ec2Client;
import software.amazon.awssdk.services.ec2.model.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Node executors for AWS operations.
 * Connects workflow nodes to the existing AWS services.
 */
public class AWSNodeExecutors {

    private static final Logger log = LoggerFactory.getLogger(AWSNodeExecutors.class);

    private final AWSClientFactory clientFactory;
    private final ElasticIPService elasticIPService;
    private final PTRRecordService ptrRecordService;

    public AWSNodeExecutors(AWSClientFactory clientFactory) {
        this.clientFactory = clientFactory;
        this.elasticIPService = new ElasticIPService(clientFactory);
        this.ptrRecordService = new PTRRecordService(clientFactory);
    }

    /**
     * Register all AWS node executors with the workflow executor.
     */
    public void registerExecutors(WorkflowExecutor executor) {
        executor.registerExecutor("aws_allocate_ip", new AllocateIPExecutor());
        executor.registerExecutor("aws_release_ip", new ReleaseIPExecutor());
        executor.registerExecutor("aws_associate_ip", new AssociateIPExecutor());
        executor.registerExecutor("aws_disassociate_ip", new DisassociateIPExecutor());
        executor.registerExecutor("aws_set_ptr", new SetPTRExecutor());
        executor.registerExecutor("aws_remove_ptr", new RemovePTRExecutor());
        executor.registerExecutor("aws_start_instance", new StartInstanceExecutor());
        executor.registerExecutor("aws_stop_instance", new StopInstanceExecutor());
        executor.registerExecutor("aws_get_instance_info", new GetInstanceInfoExecutor());
        executor.registerExecutor("aws_get_instances", new GetInstancesExecutor());

        log.info("Registered {} AWS node executors", 10);
    }

    // ==================== Allocate Elastic IP ====================

    private class AllocateIPExecutor implements NodeExecutor<WorkflowNode> {
        @Override
        public NodeExecutionResult execute(WorkflowNode node, ExecutionContext context) {
            log.info("Executing: Allocate Elastic IP");

            ElasticIPService.AllocationResult result = elasticIPService.allocateAddress();

            if (result.isSuccess()) {
                IpAllocation allocation = result.getAllocation();
                Map<String, Object> output = new HashMap<>();
                output.put("publicIp", allocation.getPublicIp());
                output.put("allocationId", allocation.getAllocationId());
                output.put("success", true);

                log.info("Allocated new IP: {} ({})", allocation.getPublicIp(), allocation.getAllocationId());
                return NodeExecutionResult.success(
                        "Allocated IP: " + allocation.getPublicIp(),
                        output
                );
            } else {
                return NodeExecutionResult.failure("Failed to allocate IP: " + result.getMessage());
            }
        }
    }

    // ==================== Release Elastic IP ====================

    private class ReleaseIPExecutor implements NodeExecutor<WorkflowNode> {
        @Override
        public NodeExecutionResult execute(WorkflowNode node, ExecutionContext context) {
            String allocationId = resolveValue(node.getConfigValue("allocationId", ""), context);

            if (allocationId.isEmpty()) {
                // Try to get from previous node output
                Map<String, Object> lastOutput = context.getLastOutput();
                if (lastOutput != null && lastOutput.containsKey("allocationId")) {
                    allocationId = lastOutput.get("allocationId").toString();
                }
            }

            if (allocationId.isEmpty()) {
                return NodeExecutionResult.failure("Allocation ID is required");
            }

            log.info("Executing: Release Elastic IP {}", allocationId);

            OperationResult result = elasticIPService.releaseAddresses(List.of(allocationId));

            if (result.isSuccess()) {
                Map<String, Object> output = new HashMap<>();
                output.put("allocationId", allocationId);
                output.put("released", true);
                return NodeExecutionResult.success("Released IP: " + allocationId, output);
            } else {
                return NodeExecutionResult.failure("Failed to release IP: " + result.getMessage());
            }
        }
    }

    // ==================== Associate Elastic IP ====================

    private class AssociateIPExecutor implements NodeExecutor<WorkflowNode> {
        @Override
        public NodeExecutionResult execute(WorkflowNode node, ExecutionContext context) {
            String allocationId = resolveValue(node.getConfigValue("allocationId", ""), context);
            String instanceId = resolveValue(node.getConfigValue("instanceId", ""), context);

            // Try to get from context if not specified
            Map<String, Object> lastOutput = context.getLastOutput();
            if (allocationId.isEmpty() && lastOutput != null && lastOutput.containsKey("allocationId")) {
                allocationId = lastOutput.get("allocationId").toString();
            }
            if (instanceId.isEmpty() && lastOutput != null && lastOutput.containsKey("instanceId")) {
                instanceId = lastOutput.get("instanceId").toString();
            }

            if (allocationId.isEmpty()) {
                return NodeExecutionResult.failure("Allocation ID is required");
            }
            if (instanceId.isEmpty()) {
                return NodeExecutionResult.failure("Instance ID is required");
            }

            log.info("Executing: Associate IP {} with instance {}", allocationId, instanceId);

            ElasticIPService.AssociationResult result = elasticIPService.associateAddress(allocationId, instanceId);

            if (result.isSuccess()) {
                Map<String, Object> output = new HashMap<>();
                output.put("allocationId", allocationId);
                output.put("instanceId", instanceId);
                output.put("associationId", result.getAssociationId());
                return NodeExecutionResult.success(
                        "Associated IP with " + instanceId,
                        output
                );
            } else {
                return NodeExecutionResult.failure("Failed to associate IP: " + result.getMessage());
            }
        }
    }

    // ==================== Disassociate Elastic IP ====================

    private class DisassociateIPExecutor implements NodeExecutor<WorkflowNode> {
        @Override
        public NodeExecutionResult execute(WorkflowNode node, ExecutionContext context) {
            String associationId = resolveValue(node.getConfigValue("associationId", ""), context);

            // Try to get from context
            Map<String, Object> lastOutput = context.getLastOutput();
            if (associationId.isEmpty() && lastOutput != null && lastOutput.containsKey("associationId")) {
                associationId = lastOutput.get("associationId").toString();
            }

            if (associationId.isEmpty()) {
                return NodeExecutionResult.failure("Association ID is required");
            }

            log.info("Executing: Disassociate IP {}", associationId);

            OperationResult result = elasticIPService.disassociateAddress(associationId);

            if (result.isSuccess()) {
                Map<String, Object> output = new HashMap<>();
                output.put("associationId", associationId);
                output.put("disassociated", true);
                return NodeExecutionResult.success("Disassociated IP", output);
            } else {
                return NodeExecutionResult.failure("Failed to disassociate IP: " + result.getMessage());
            }
        }
    }

    // ==================== Set PTR Record (rDNS) ====================

    private class SetPTRExecutor implements NodeExecutor<WorkflowNode> {
        @Override
        public NodeExecutionResult execute(WorkflowNode node, ExecutionContext context) {
            String allocationId = resolveValue(node.getConfigValue("allocationId", ""), context);
            String hostname = resolveValue(node.getConfigValue("hostname", ""), context);

            // Try to get from context
            Map<String, Object> lastOutput = context.getLastOutput();
            if (allocationId.isEmpty() && lastOutput != null && lastOutput.containsKey("allocationId")) {
                allocationId = lastOutput.get("allocationId").toString();
            }

            if (allocationId.isEmpty()) {
                return NodeExecutionResult.failure("Allocation ID is required");
            }
            if (hostname.isEmpty()) {
                return NodeExecutionResult.failure("Hostname is required for PTR record");
            }

            log.info("Executing: Set PTR record for {} to {}", allocationId, hostname);

            try { Ec2Client ec2 = clientFactory.createEc2Client();
                ModifyAddressAttributeRequest request = ModifyAddressAttributeRequest.builder()
                        .allocationId(allocationId)
                        .domainName(hostname)
                        .build();

                ModifyAddressAttributeResponse response = ec2.modifyAddressAttribute(request);

                Map<String, Object> output = new HashMap<>();
                output.put("allocationId", allocationId);
                output.put("hostname", hostname);
                output.put("ptrRecordUpdate", response.address().ptrRecordUpdate());

                log.info("PTR record set for {}: {}", allocationId, hostname);
                return NodeExecutionResult.success(
                        "PTR record set: " + hostname,
                        output
                );

            } catch (Ec2Exception e) {
                log.error("Failed to set PTR: {}", e.getMessage());
                return NodeExecutionResult.failure("Failed to set PTR: " + e.awsErrorDetails().errorMessage());
            } catch (Exception e) {
                log.error("Unexpected error setting PTR", e);
                return NodeExecutionResult.failure("Unexpected error: " + e.getMessage());
            }
        }
    }

    // ==================== Remove PTR Record (rDNS) ====================

    private class RemovePTRExecutor implements NodeExecutor<WorkflowNode> {
        @Override
        public NodeExecutionResult execute(WorkflowNode node, ExecutionContext context) {
            String allocationId = resolveValue(node.getConfigValue("allocationId", ""), context);
            String publicIp = resolveValue(node.getConfigValue("publicIp", ""), context);

            // Try to get from context
            Map<String, Object> lastOutput = context.getLastOutput();
            if (allocationId.isEmpty() && lastOutput != null && lastOutput.containsKey("allocationId")) {
                allocationId = lastOutput.get("allocationId").toString();
            }
            if (publicIp.isEmpty() && lastOutput != null && lastOutput.containsKey("publicIp")) {
                publicIp = lastOutput.get("publicIp").toString();
            }

            if (allocationId.isEmpty()) {
                return NodeExecutionResult.failure("Allocation ID is required");
            }

            log.info("Executing: Remove PTR record for {} ({})", allocationId, publicIp);

            try { Ec2Client ec2 = clientFactory.createEc2Client();
                // Reset the PTR record by setting domain name to empty
                ResetAddressAttributeRequest request = ResetAddressAttributeRequest.builder()
                        .allocationId(allocationId)
                        .attribute(AddressAttributeName.DOMAIN_NAME)
                        .build();

                ResetAddressAttributeResponse response = ec2.resetAddressAttribute(request);

                Map<String, Object> output = new HashMap<>();
                output.put("allocationId", allocationId);
                output.put("publicIp", publicIp);
                output.put("ptrRemoved", true);
                output.put("ptrRecordUpdate", response.address().ptrRecordUpdate());

                log.info("PTR record removal initiated for {} ({})", allocationId, publicIp);
                return NodeExecutionResult.success(
                        "PTR record removal initiated for " + publicIp,
                        output
                );

            } catch (Ec2Exception e) {
                log.error("Failed to remove PTR for {}: {}", allocationId, e.getMessage());
                return NodeExecutionResult.failure("Failed to remove PTR: " + e.awsErrorDetails().errorMessage());
            } catch (Exception e) {
                log.error("Unexpected error removing PTR", e);
                return NodeExecutionResult.failure("Unexpected error: " + e.getMessage());
            }
        }
    }

    // ==================== Start EC2 Instance ====================

    private class StartInstanceExecutor implements NodeExecutor<WorkflowNode> {
        @Override
        public NodeExecutionResult execute(WorkflowNode node, ExecutionContext context) {
            String instanceIdConfig = resolveValue(node.getConfigValue("instanceId", ""), context);
            boolean waitForRunning = Boolean.TRUE.equals(node.getConfigValue("waitForRunning", false));

            Map<String, Object> lastOutput = context.getLastOutput();
            final String instanceId;
            if (instanceIdConfig.isEmpty() && lastOutput != null && lastOutput.containsKey("instanceId")) {
                instanceId = lastOutput.get("instanceId").toString();
            } else {
                instanceId = instanceIdConfig;
            }

            if (instanceId.isEmpty()) {
                return NodeExecutionResult.failure("Instance ID is required");
            }

            log.info("Executing: Start EC2 instance {}", instanceId);

            try { Ec2Client ec2 = clientFactory.createEc2Client();
                StartInstancesRequest request = StartInstancesRequest.builder()
                        .instanceIds(instanceId)
                        .build();

                StartInstancesResponse response = ec2.startInstances(request);

                String previousState = response.startingInstances().get(0).previousState().nameAsString();
                String currentState = response.startingInstances().get(0).currentState().nameAsString();

                // Optionally wait for running state
                if (waitForRunning) {
                    log.info("Waiting for instance {} to reach running state...", instanceId);
                    ec2.waiter().waitUntilInstanceRunning(r -> r.instanceIds(instanceId));
                    currentState = "running";
                }

                Map<String, Object> output = new HashMap<>();
                output.put("instanceId", instanceId);
                output.put("previousState", previousState);
                output.put("currentState", currentState);

                log.info("Instance {} started: {} -> {}", instanceId, previousState, currentState);
                return NodeExecutionResult.success(
                        "Instance started: " + currentState,
                        output
                );

            } catch (Ec2Exception e) {
                return NodeExecutionResult.failure("Failed to start instance: " + e.awsErrorDetails().errorMessage());
            } catch (Exception e) {
                return NodeExecutionResult.failure("Unexpected error: " + e.getMessage());
            }
        }
    }

    // ==================== Stop EC2 Instance ====================

    private class StopInstanceExecutor implements NodeExecutor<WorkflowNode> {
        @Override
        public NodeExecutionResult execute(WorkflowNode node, ExecutionContext context) {
            String instanceIdConfig = resolveValue(node.getConfigValue("instanceId", ""), context);
            boolean waitForStopped = Boolean.TRUE.equals(node.getConfigValue("waitForStopped", false));
            boolean force = Boolean.TRUE.equals(node.getConfigValue("force", false));

            Map<String, Object> lastOutput = context.getLastOutput();
            final String instanceId;
            if (instanceIdConfig.isEmpty() && lastOutput != null && lastOutput.containsKey("instanceId")) {
                instanceId = lastOutput.get("instanceId").toString();
            } else {
                instanceId = instanceIdConfig;
            }

            if (instanceId.isEmpty()) {
                return NodeExecutionResult.failure("Instance ID is required");
            }

            log.info("Executing: Stop EC2 instance {} (force={})", instanceId, force);

            try { Ec2Client ec2 = clientFactory.createEc2Client();
                StopInstancesRequest request = StopInstancesRequest.builder()
                        .instanceIds(instanceId)
                        .force(force)
                        .build();

                StopInstancesResponse response = ec2.stopInstances(request);

                String previousState = response.stoppingInstances().get(0).previousState().nameAsString();
                String currentState = response.stoppingInstances().get(0).currentState().nameAsString();

                if (waitForStopped) {
                    log.info("Waiting for instance {} to reach stopped state...", instanceId);
                    ec2.waiter().waitUntilInstanceStopped(r -> r.instanceIds(instanceId));
                    currentState = "stopped";
                }

                Map<String, Object> output = new HashMap<>();
                output.put("instanceId", instanceId);
                output.put("previousState", previousState);
                output.put("currentState", currentState);

                log.info("Instance {} stopped: {} -> {}", instanceId, previousState, currentState);
                return NodeExecutionResult.success(
                        "Instance stopped: " + currentState,
                        output
                );

            } catch (Ec2Exception e) {
                return NodeExecutionResult.failure("Failed to stop instance: " + e.awsErrorDetails().errorMessage());
            } catch (Exception e) {
                return NodeExecutionResult.failure("Unexpected error: " + e.getMessage());
            }
        }
    }

    // ==================== Get Instance Info ====================

    private class GetInstanceInfoExecutor implements NodeExecutor<WorkflowNode> {
        @Override
        public NodeExecutionResult execute(WorkflowNode node, ExecutionContext context) {
            String instanceId = resolveValue(node.getConfigValue("instanceId", ""), context);

            Map<String, Object> lastOutput = context.getLastOutput();
            if (instanceId.isEmpty() && lastOutput != null && lastOutput.containsKey("instanceId")) {
                instanceId = lastOutput.get("instanceId").toString();
            }

            if (instanceId.isEmpty()) {
                return NodeExecutionResult.failure("Instance ID is required");
            }

            log.info("Executing: Get EC2 instance info for {}", instanceId);

            try { Ec2Client ec2 = clientFactory.createEc2Client();
                DescribeInstancesRequest request = DescribeInstancesRequest.builder()
                        .instanceIds(instanceId)
                        .build();

                DescribeInstancesResponse response = ec2.describeInstances(request);

                if (response.reservations().isEmpty() || response.reservations().get(0).instances().isEmpty()) {
                    return NodeExecutionResult.failure("Instance not found: " + instanceId);
                }

                Instance instance = response.reservations().get(0).instances().get(0);

                Map<String, Object> output = new HashMap<>();
                output.put("instanceId", instance.instanceId());
                output.put("instanceType", instance.instanceTypeAsString());
                output.put("state", instance.state().nameAsString());
                output.put("publicIp", instance.publicIpAddress());
                output.put("privateIp", instance.privateIpAddress());
                output.put("availabilityZone", instance.placement().availabilityZone());
                output.put("vpcId", instance.vpcId());
                output.put("subnetId", instance.subnetId());

                // Get name tag
                instance.tags().stream()
                        .filter(t -> t.key().equals("Name"))
                        .findFirst()
                        .ifPresent(t -> output.put("name", t.value()));

                log.info("Got instance info: {} ({})", instance.instanceId(), instance.state().nameAsString());
                return NodeExecutionResult.success(
                        "Instance: " + output.getOrDefault("name", instanceId),
                        output
                );

            } catch (Ec2Exception e) {
                return NodeExecutionResult.failure("Failed to get instance info: " + e.awsErrorDetails().errorMessage());
            } catch (Exception e) {
                return NodeExecutionResult.failure("Unexpected error: " + e.getMessage());
            }
        }
    }

    // ==================== Get All Instances ====================

    private class GetInstancesExecutor implements NodeExecutor<WorkflowNode> {
        @Override
        public NodeExecutionResult execute(WorkflowNode node, ExecutionContext context) {
            String filter = resolveValue(node.getConfigValue("filter", "all"), context);
            String tagFilter = resolveValue(node.getConfigValue("tagFilter", ""), context);

            log.info("Executing: Get EC2 instances (filter={}, tagFilter={})", filter, tagFilter);

            try { Ec2Client ec2 = clientFactory.createEc2Client();
                DescribeInstancesRequest.Builder requestBuilder = DescribeInstancesRequest.builder();

                // Apply state filter
                if ("running".equals(filter)) {
                    requestBuilder.filters(Filter.builder()
                            .name("instance-state-name")
                            .values("running")
                            .build());
                } else if ("stopped".equals(filter)) {
                    requestBuilder.filters(Filter.builder()
                            .name("instance-state-name")
                            .values("stopped")
                            .build());
                } else if ("tagged".equals(filter) && !tagFilter.isEmpty()) {
                    // Parse tag filter (format: key=value)
                    String[] parts = tagFilter.split("=", 2);
                    if (parts.length == 2) {
                        requestBuilder.filters(Filter.builder()
                                .name("tag:" + parts[0])
                                .values(parts[1])
                                .build());
                    }
                }

                DescribeInstancesResponse response = ec2.describeInstances(requestBuilder.build());

                java.util.List<Map<String, Object>> instances = new java.util.ArrayList<>();

                for (Reservation reservation : response.reservations()) {
                    for (Instance instance : reservation.instances()) {
                        Map<String, Object> instanceData = new HashMap<>();
                        instanceData.put("instanceId", instance.instanceId());
                        instanceData.put("instanceType", instance.instanceTypeAsString());
                        instanceData.put("state", instance.state().nameAsString());
                        instanceData.put("publicIp", instance.publicIpAddress());
                        instanceData.put("privateIp", instance.privateIpAddress());
                        instanceData.put("availabilityZone", instance.placement().availabilityZone());
                        instanceData.put("vpcId", instance.vpcId());
                        instanceData.put("subnetId", instance.subnetId());

                        // Get name tag
                        instance.tags().stream()
                                .filter(t -> t.key().equals("Name"))
                                .findFirst()
                                .ifPresent(t -> instanceData.put("name", t.value()));

                        // Get server label (Name tag or instanceId)
                        String serverLabel = (String) instanceData.getOrDefault("name", instance.instanceId());
                        instanceData.put("serverLabel", serverLabel);

                        // Try to get allocation and association IDs for EIP
                        if (instance.publicIpAddress() != null) {
                            try {
                                DescribeAddressesRequest addrReq = DescribeAddressesRequest.builder()
                                        .publicIps(instance.publicIpAddress())
                                        .build();
                                DescribeAddressesResponse addrResp = ec2.describeAddresses(addrReq);
                                if (!addrResp.addresses().isEmpty()) {
                                    Address addr = addrResp.addresses().get(0);
                                    instanceData.put("allocationId", addr.allocationId());
                                    instanceData.put("associationId", addr.associationId());
                                }
                            } catch (Exception e) {
                                log.debug("Could not get EIP info for {}: {}", instance.instanceId(), e.getMessage());
                            }
                        }

                        instances.add(instanceData);
                    }
                }

                Map<String, Object> output = new HashMap<>();
                output.put("instances", instances);
                output.put("count", instances.size());

                // Store instances in context for loop nodes
                context.setVariable("instances", instances);

                log.info("Found {} EC2 instances", instances.size());
                return NodeExecutionResult.success(
                        "Found " + instances.size() + " instances",
                        output
                );

            } catch (Ec2Exception e) {
                return NodeExecutionResult.failure("Failed to get instances: " + e.awsErrorDetails().errorMessage());
            } catch (Exception e) {
                return NodeExecutionResult.failure("Unexpected error: " + e.getMessage());
            }
        }
    }

    // ==================== Helper Methods ====================

    /**
     * Resolve template variables in a value.
     */
    private String resolveValue(String value, ExecutionContext context) {
        if (value == null || value.isEmpty()) {
            return "";
        }

        String result = value;

        // Replace {{variable}} patterns with context variables
        for (Map.Entry<String, Object> entry : context.getVariables().entrySet()) {
            result = result.replace("{{" + entry.getKey() + "}}", String.valueOf(entry.getValue()));
        }

        // Replace {{input.field}} patterns with last output values
        if (context.getLastOutput() != null) {
            for (Map.Entry<String, Object> entry : context.getLastOutput().entrySet()) {
                result = result.replace("{{input." + entry.getKey() + "}}", String.valueOf(entry.getValue()));
            }
        }

        return result;
    }
}
