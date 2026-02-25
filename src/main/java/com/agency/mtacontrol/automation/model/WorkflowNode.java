package com.agency.mtacontrol.automation.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

import java.util.*;

/**
 * Base class for all workflow nodes.
 * Each node represents an operation or logic step in a workflow.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "nodeType")
@JsonSubTypes({
        // Trigger nodes
        @JsonSubTypes.Type(value = WorkflowNode.ManualTriggerNode.class, name = "manual_trigger"),
        @JsonSubTypes.Type(value = WorkflowNode.ScheduleTriggerNode.class, name = "schedule_trigger"),
        @JsonSubTypes.Type(value = WorkflowNode.EventTriggerNode.class, name = "event_trigger"),

        // AWS nodes
        @JsonSubTypes.Type(value = WorkflowNode.AllocateIPNode.class, name = "aws_allocate_ip"),
        @JsonSubTypes.Type(value = WorkflowNode.ReleaseIPNode.class, name = "aws_release_ip"),
        @JsonSubTypes.Type(value = WorkflowNode.GetInstancesNode.class, name = "aws_get_instances"),
        @JsonSubTypes.Type(value = WorkflowNode.SetPTRNode.class, name = "aws_set_ptr"),
        @JsonSubTypes.Type(value = WorkflowNode.StartInstanceNode.class, name = "aws_start_instance"),
        @JsonSubTypes.Type(value = WorkflowNode.StopInstanceNode.class, name = "aws_stop_instance"),
        @JsonSubTypes.Type(value = WorkflowNode.AssociateIPNode.class, name = "aws_associate_ip"),
        @JsonSubTypes.Type(value = WorkflowNode.DisassociateIPNode.class, name = "aws_disassociate_ip"),

        // DNS nodes
        @JsonSubTypes.Type(value = WorkflowNode.UpdateSPFNode.class, name = "dns_update_spf"),
        @JsonSubTypes.Type(value = WorkflowNode.UpdateDMARCNode.class, name = "dns_update_dmarc"),
        @JsonSubTypes.Type(value = WorkflowNode.GenerateDKIMNode.class, name = "dns_generate_dkim"),
        @JsonSubTypes.Type(value = WorkflowNode.DeployDKIMNode.class, name = "dns_deploy_dkim"),
        @JsonSubTypes.Type(value = WorkflowNode.SetARecordNode.class, name = "dns_set_a_record"),
        @JsonSubTypes.Type(value = WorkflowNode.SetTxtRecordNode.class, name = "dns_set_txt_record"),
        @JsonSubTypes.Type(value = WorkflowNode.SetPtrRecordNode.class, name = "dns_set_ptr_record"),
        @JsonSubTypes.Type(value = WorkflowNode.DeleteDnsRecordNode.class, name = "dns_delete_record"),
        @JsonSubTypes.Type(value = WorkflowNode.VerifyDnsNode.class, name = "dns_verify"),

        // SSH nodes
        @JsonSubTypes.Type(value = WorkflowNode.SSHCommandNode.class, name = "ssh_command"),
        @JsonSubTypes.Type(value = WorkflowNode.SSHSudoCommandNode.class, name = "ssh_sudo_command"),
        @JsonSubTypes.Type(value = WorkflowNode.UploadFileNode.class, name = "ssh_upload_file"),
        @JsonSubTypes.Type(value = WorkflowNode.DownloadFileNode.class, name = "ssh_download_file"),
        @JsonSubTypes.Type(value = WorkflowNode.DeployConfigNode.class, name = "ssh_deploy_config"),
        @JsonSubTypes.Type(value = WorkflowNode.PmtaRestartNode.class, name = "ssh_pmta_restart"),
        @JsonSubTypes.Type(value = WorkflowNode.PmtaReloadNode.class, name = "ssh_pmta_reload"),
        @JsonSubTypes.Type(value = WorkflowNode.PmtaStatusNode.class, name = "ssh_pmta_status"),
        @JsonSubTypes.Type(value = WorkflowNode.PmtaFlushNode.class, name = "ssh_pmta_flush"),
        @JsonSubTypes.Type(value = WorkflowNode.HealthCheckNode.class, name = "ssh_health_check"),
        @JsonSubTypes.Type(value = WorkflowNode.RblCheckNode.class, name = "ssh_rbl_check"),

        // Logic nodes
        @JsonSubTypes.Type(value = WorkflowNode.ConditionNode.class, name = "logic_condition"),
        @JsonSubTypes.Type(value = WorkflowNode.LoopNode.class, name = "logic_loop"),
        @JsonSubTypes.Type(value = WorkflowNode.DelayNode.class, name = "logic_delay"),
        @JsonSubTypes.Type(value = WorkflowNode.SetVariableNode.class, name = "logic_set_variable"),
        @JsonSubTypes.Type(value = WorkflowNode.SwitchNode.class, name = "logic_switch"),
        @JsonSubTypes.Type(value = WorkflowNode.TryCatchNode.class, name = "logic_try_catch"),
        @JsonSubTypes.Type(value = WorkflowNode.ParallelNode.class, name = "logic_parallel"),

        // Utility nodes
        @JsonSubTypes.Type(value = WorkflowNode.NotificationNode.class, name = "util_notification"),
        @JsonSubTypes.Type(value = WorkflowNode.LogNode.class, name = "util_log"),
        @JsonSubTypes.Type(value = WorkflowNode.EmailAlertNode.class, name = "util_email_alert"),
        @JsonSubTypes.Type(value = WorkflowNode.HttpRequestNode.class, name = "util_http_request"),
        @JsonSubTypes.Type(value = WorkflowNode.FormatTextNode.class, name = "util_format_text"),
        @JsonSubTypes.Type(value = WorkflowNode.JsonParseNode.class, name = "util_json_parse")
})
public abstract class WorkflowNode {

    private String id;
    private String name;
    private String description;
    private boolean enabled = true;

    // Visual position in the editor
    private double positionX;
    private double positionY;

    // Node configuration
    private Map<String, Object> config = new HashMap<>();

    // Execution state (transient)
    private transient NodeStatus status = NodeStatus.PENDING;
    private transient String statusMessage;
    private transient Map<String, Object> outputData = new HashMap<>();

    protected WorkflowNode() {
        this.id = UUID.randomUUID().toString();
    }

    protected WorkflowNode(String name) {
        this();
        this.name = name;
    }

    /**
     * Get the node type identifier.
     */
    public abstract String getNodeType();

    /**
     * Get the display category for this node.
     */
    public abstract NodeCategory getCategory();

    /**
     * Get the icon name for this node.
     */
    public abstract String getIcon();

    /**
     * Get the input port definitions.
     */
    @JsonIgnore
    public List<PortDefinition> getInputPorts() {
        return List.of(new PortDefinition("input", "Input", PortType.ANY));
    }

    /**
     * Get the output port definitions.
     */
    @JsonIgnore
    public List<PortDefinition> getOutputPorts() {
        return List.of(new PortDefinition("output", "Output", PortType.ANY));
    }

    /**
     * Get the configuration fields for this node.
     * This is code-defined metadata, not persisted data.
     */
    @JsonIgnore
    public abstract List<ConfigField> getConfigFields();

    /**
     * Validate the node configuration.
     */
    public List<String> validate() {
        List<String> errors = new ArrayList<>();
        if (name == null || name.isBlank()) {
            errors.add("Node name is required for " + getNodeType());
        }
        return errors;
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
    }

    public double getPositionX() {
        return positionX;
    }

    public void setPositionX(double positionX) {
        this.positionX = positionX;
    }

    public double getPositionY() {
        return positionY;
    }

    public void setPositionY(double positionY) {
        this.positionY = positionY;
    }

    public Map<String, Object> getConfig() {
        return config;
    }

    public void setConfig(Map<String, Object> config) {
        this.config = config;
    }

    @SuppressWarnings("unchecked")
    public <T> T getConfigValue(String key, T defaultValue) {
        Object value = config.get(key);
        if (value == null) return defaultValue;
        try {
            return (T) value;
        } catch (ClassCastException e) {
            return defaultValue;
        }
    }

    public void setConfigValue(String key, Object value) {
        config.put(key, value);
    }

    public NodeStatus getStatus() {
        return status;
    }

    public void setStatus(NodeStatus status) {
        this.status = status;
    }

    public String getStatusMessage() {
        return statusMessage;
    }

    public void setStatusMessage(String statusMessage) {
        this.statusMessage = statusMessage;
    }

    public Map<String, Object> getOutputData() {
        return outputData;
    }

    public void setOutputData(Map<String, Object> outputData) {
        this.outputData = outputData;
    }

    // Enums and helper classes

    public enum NodeStatus {
        PENDING,
        RUNNING,
        COMPLETED,
        FAILED,
        SKIPPED
    }

    public enum NodeCategory {
        TRIGGER("Triggers", "#0052CC"),
        AWS("AWS Operations", "#FF9900"),
        DNS("DNS & Email", "#36B37E"),
        SSH("SSH & Server", "#6554C0"),
        LOGIC("Logic & Flow", "#00B8D9"),
        UTILITY("Utilities", "#6B778C");

        private final String displayName;
        private final String color;

        NodeCategory(String displayName, String color) {
            this.displayName = displayName;
            this.color = color;
        }

        public String getDisplayName() {
            return displayName;
        }

        public String getColor() {
            return color;
        }
    }

    public enum PortType {
        ANY,
        SERVER,
        IP_ADDRESS,
        STRING,
        NUMBER,
        BOOLEAN,
        LIST
    }

    public record PortDefinition(String id, String name, PortType type) {}

    public record ConfigField(
            String key,
            String label,
            ConfigFieldType type,
            Object defaultValue,
            boolean required,
            String description,
            List<String> options // For SELECT type
    ) {
        public ConfigField(String key, String label, ConfigFieldType type, Object defaultValue, boolean required) {
            this(key, label, type, defaultValue, required, null, null);
        }

        public ConfigField(String key, String label, ConfigFieldType type, Object defaultValue, boolean required, String description) {
            this(key, label, type, defaultValue, required, description, null);
        }
    }

    public enum ConfigFieldType {
        STRING,
        TEXT,      // Multi-line text
        NUMBER,
        BOOLEAN,
        SELECT,
        SERVER_SELECT,
        IP_SELECT,
        DOMAIN_SELECT,
        CRON,
        JSON,
        PASSWORD
    }

    // ============= TRIGGER NODES =============

    public static class ManualTriggerNode extends WorkflowNode {
        public ManualTriggerNode() {
            super("Manual Trigger");
        }

        @Override
        public String getNodeType() {
            return "manual_trigger";
        }

        @Override
        public NodeCategory getCategory() {
            return NodeCategory.TRIGGER;
        }

        @Override
        public String getIcon() {
            return "play-circle";
        }

        @Override
        public List<PortDefinition> getInputPorts() {
            return List.of(); // Triggers have no input
        }

        @Override
        public List<ConfigField> getConfigFields() {
            return List.of(
                    new ConfigField("description", "Description", ConfigFieldType.TEXT, "", false,
                            "Optional description shown when manually triggering")
            );
        }
    }

    public static class ScheduleTriggerNode extends WorkflowNode {
        public ScheduleTriggerNode() {
            super("Schedule Trigger");
        }

        @Override
        public String getNodeType() {
            return "schedule_trigger";
        }

        @Override
        public NodeCategory getCategory() {
            return NodeCategory.TRIGGER;
        }

        @Override
        public String getIcon() {
            return "clock";
        }

        @Override
        public List<PortDefinition> getInputPorts() {
            return List.of();
        }

        @Override
        public List<ConfigField> getConfigFields() {
            return List.of(
                    new ConfigField("cronExpression", "Cron Expression", ConfigFieldType.CRON, "0 0 * * *", true,
                            "Cron expression for scheduling (e.g., '0 0 * * *' for daily at midnight)"),
                    new ConfigField("timezone", "Timezone", ConfigFieldType.STRING, "UTC", false)
            );
        }

        @Override
        public List<String> validate() {
            List<String> errors = super.validate();
            String cron = getConfigValue("cronExpression", "");
            if (cron.isBlank()) {
                errors.add("Cron expression is required for schedule trigger");
            }
            return errors;
        }
    }

    public static class EventTriggerNode extends WorkflowNode {
        public EventTriggerNode() {
            super("Event Trigger");
        }

        @Override
        public String getNodeType() {
            return "event_trigger";
        }

        @Override
        public NodeCategory getCategory() {
            return NodeCategory.TRIGGER;
        }

        @Override
        public String getIcon() {
            return "zap";
        }

        @Override
        public List<PortDefinition> getInputPorts() {
            return List.of();
        }

        @Override
        public List<ConfigField> getConfigFields() {
            return List.of(
                    new ConfigField("eventType", "Event Type", ConfigFieldType.SELECT, "ip_allocated", true,
                            "The event that triggers this workflow",
                            List.of("ip_allocated", "ip_released", "server_discovered", "health_check_failed", "ptr_changed"))
            );
        }
    }

    // ============= AWS NODES =============

    public static class AllocateIPNode extends WorkflowNode {
        public AllocateIPNode() {
            super("Allocate Elastic IP");
        }

        @Override
        public String getNodeType() {
            return "aws_allocate_ip";
        }

        @Override
        public NodeCategory getCategory() {
            return NodeCategory.AWS;
        }

        @Override
        public String getIcon() {
            return "plus-circle";
        }

        @Override
        public List<PortDefinition> getOutputPorts() {
            return List.of(
                    new PortDefinition("output", "Allocated IP", PortType.IP_ADDRESS),
                    new PortDefinition("error", "On Error", PortType.ANY)
            );
        }

        @Override
        public List<ConfigField> getConfigFields() {
            return List.of(
                    new ConfigField("instanceId", "Target Instance", ConfigFieldType.SERVER_SELECT, "", true,
                            "Instance to associate the IP with"),
                    new ConfigField("count", "Number of IPs", ConfigFieldType.NUMBER, 1, false,
                            "How many IPs to allocate"),
                    new ConfigField("tags", "Tags (JSON)", ConfigFieldType.JSON, "{}", false,
                            "AWS tags to apply to the IP")
            );
        }
    }

    public static class ReleaseIPNode extends WorkflowNode {
        public ReleaseIPNode() {
            super("Release Elastic IP");
        }

        @Override
        public String getNodeType() {
            return "aws_release_ip";
        }

        @Override
        public NodeCategory getCategory() {
            return NodeCategory.AWS;
        }

        @Override
        public String getIcon() {
            return "minus-circle";
        }

        @Override
        public List<ConfigField> getConfigFields() {
            return List.of(
                    new ConfigField("allocationId", "Allocation ID", ConfigFieldType.STRING, "", false,
                            "Specific allocation ID to release (or use input)"),
                    new ConfigField("useInput", "Use Input Data", ConfigFieldType.BOOLEAN, true, false,
                            "Use IP from previous node's output")
            );
        }
    }

    public static class GetInstancesNode extends WorkflowNode {
        public GetInstancesNode() {
            super("Get EC2 Instances");
        }

        @Override
        public String getNodeType() {
            return "aws_get_instances";
        }

        @Override
        public NodeCategory getCategory() {
            return NodeCategory.AWS;
        }

        @Override
        public String getIcon() {
            return "server";
        }

        @Override
        public List<PortDefinition> getOutputPorts() {
            return List.of(new PortDefinition("output", "Instances", PortType.LIST));
        }

        @Override
        public List<ConfigField> getConfigFields() {
            return List.of(
                    new ConfigField("filter", "Filter", ConfigFieldType.SELECT, "all", false,
                            "Filter instances", List.of("all", "running", "stopped", "tagged")),
                    new ConfigField("tagFilter", "Tag Filter", ConfigFieldType.STRING, "", false,
                            "Filter by tag (format: key=value)")
            );
        }
    }

    public static class SetPTRNode extends WorkflowNode {
        public SetPTRNode() {
            super("Set PTR Record");
        }

        @Override
        public String getNodeType() {
            return "aws_set_ptr";
        }

        @Override
        public NodeCategory getCategory() {
            return NodeCategory.AWS;
        }

        @Override
        public String getIcon() {
            return "link";
        }

        @Override
        public List<ConfigField> getConfigFields() {
            return List.of(
                    new ConfigField("ipAddress", "IP Address", ConfigFieldType.IP_SELECT, "", false,
                            "IP to set PTR for (or use input)"),
                    new ConfigField("hostname", "Hostname", ConfigFieldType.STRING, "", true,
                            "PTR hostname (e.g., mail.example.com)"),
                    new ConfigField("useInput", "Use Input IP", ConfigFieldType.BOOLEAN, true, false)
            );
        }
    }

    // ============= DNS NODES =============

    public static class UpdateSPFNode extends WorkflowNode {
        public UpdateSPFNode() {
            super("Update SPF Record");
        }

        @Override
        public String getNodeType() {
            return "dns_update_spf";
        }

        @Override
        public NodeCategory getCategory() {
            return NodeCategory.DNS;
        }

        @Override
        public String getIcon() {
            return "shield";
        }

        @Override
        public List<ConfigField> getConfigFields() {
            return List.of(
                    new ConfigField("domain", "Domain", ConfigFieldType.DOMAIN_SELECT, "", true),
                    new ConfigField("includeIPs", "Include IPs", ConfigFieldType.BOOLEAN, true, false,
                            "Include discovered IPs in SPF record"),
                    new ConfigField("additionalIncludes", "Additional Includes", ConfigFieldType.TEXT, "", false,
                            "Additional SPF includes (one per line)")
            );
        }
    }

    public static class UpdateDMARCNode extends WorkflowNode {
        public UpdateDMARCNode() {
            super("Update DMARC Record");
        }

        @Override
        public String getNodeType() {
            return "dns_update_dmarc";
        }

        @Override
        public NodeCategory getCategory() {
            return NodeCategory.DNS;
        }

        @Override
        public String getIcon() {
            return "shield-check";
        }

        @Override
        public List<ConfigField> getConfigFields() {
            return List.of(
                    new ConfigField("domain", "Domain", ConfigFieldType.DOMAIN_SELECT, "", true),
                    new ConfigField("policy", "Policy", ConfigFieldType.SELECT, "none", true,
                            "DMARC policy", List.of("none", "quarantine", "reject")),
                    new ConfigField("reportEmail", "Report Email", ConfigFieldType.STRING, "", false,
                            "Email for DMARC reports")
            );
        }
    }

    public static class GenerateDKIMNode extends WorkflowNode {
        public GenerateDKIMNode() {
            super("Generate DKIM Keys");
        }

        @Override
        public String getNodeType() {
            return "dns_generate_dkim";
        }

        @Override
        public NodeCategory getCategory() {
            return NodeCategory.DNS;
        }

        @Override
        public String getIcon() {
            return "key";
        }

        @Override
        public List<ConfigField> getConfigFields() {
            return List.of(
                    new ConfigField("domain", "Domain", ConfigFieldType.DOMAIN_SELECT, "", true),
                    new ConfigField("selector", "Selector", ConfigFieldType.STRING, "default", true,
                            "DKIM selector name"),
                    new ConfigField("keySize", "Key Size", ConfigFieldType.SELECT, "2048", false,
                            "RSA key size", List.of("1024", "2048", "4096")),
                    new ConfigField("deployToServers", "Deploy to Servers", ConfigFieldType.BOOLEAN, true, false,
                            "Automatically deploy keys to servers")
            );
        }
    }

    // ============= SSH NODES =============

    public static class SSHCommandNode extends WorkflowNode {
        public SSHCommandNode() {
            super("SSH Command");
        }

        @Override
        public String getNodeType() {
            return "ssh_command";
        }

        @Override
        public NodeCategory getCategory() {
            return NodeCategory.SSH;
        }

        @Override
        public String getIcon() {
            return "terminal";
        }

        @Override
        public List<ConfigField> getConfigFields() {
            return List.of(
                    new ConfigField("server", "Target Server", ConfigFieldType.SERVER_SELECT, "", true),
                    new ConfigField("command", "Command", ConfigFieldType.TEXT, "", true,
                            "Shell command to execute"),
                    new ConfigField("useSudo", "Use Sudo", ConfigFieldType.BOOLEAN, false, false),
                    new ConfigField("timeout", "Timeout (seconds)", ConfigFieldType.NUMBER, 60, false)
            );
        }
    }

    public static class DeployConfigNode extends WorkflowNode {
        public DeployConfigNode() {
            super("Deploy Configuration");
        }

        @Override
        public String getNodeType() {
            return "ssh_deploy_config";
        }

        @Override
        public NodeCategory getCategory() {
            return NodeCategory.SSH;
        }

        @Override
        public String getIcon() {
            return "upload";
        }

        @Override
        public List<ConfigField> getConfigFields() {
            return List.of(
                    new ConfigField("server", "Target Server", ConfigFieldType.SERVER_SELECT, "", true),
                    new ConfigField("configType", "Config Type", ConfigFieldType.SELECT, "pmta", true,
                            "Type of configuration", List.of("pmta", "postfix", "custom")),
                    new ConfigField("remotePath", "Remote Path", ConfigFieldType.STRING, "", true,
                            "Path on remote server"),
                    new ConfigField("content", "Content", ConfigFieldType.TEXT, "", true,
                            "Configuration content"),
                    new ConfigField("restartService", "Restart Service", ConfigFieldType.BOOLEAN, true, false)
            );
        }
    }

    public static class HealthCheckNode extends WorkflowNode {
        public HealthCheckNode() {
            super("Health Check");
        }

        @Override
        public String getNodeType() {
            return "ssh_health_check";
        }

        @Override
        public NodeCategory getCategory() {
            return NodeCategory.SSH;
        }

        @Override
        public String getIcon() {
            return "activity";
        }

        @Override
        public List<PortDefinition> getOutputPorts() {
            return List.of(
                    new PortDefinition("healthy", "Healthy", PortType.SERVER),
                    new PortDefinition("unhealthy", "Unhealthy", PortType.SERVER)
            );
        }

        @Override
        public List<ConfigField> getConfigFields() {
            return List.of(
                    new ConfigField("server", "Target Server", ConfigFieldType.SERVER_SELECT, "", true),
                    new ConfigField("checkType", "Check Type", ConfigFieldType.SELECT, "pmta_status", true,
                            "Type of health check",
                            List.of("pmta_status", "disk_space", "memory", "port_check", "custom_command")),
                    new ConfigField("threshold", "Threshold", ConfigFieldType.NUMBER, 80, false,
                            "Alert threshold (percentage for disk/memory)")
            );
        }
    }

    // ============= LOGIC NODES =============

    public static class ConditionNode extends WorkflowNode {
        public ConditionNode() {
            super("Condition");
        }

        @Override
        public String getNodeType() {
            return "logic_condition";
        }

        @Override
        public NodeCategory getCategory() {
            return NodeCategory.LOGIC;
        }

        @Override
        public String getIcon() {
            return "git-branch";
        }

        @Override
        public List<PortDefinition> getOutputPorts() {
            return List.of(
                    new PortDefinition("true", "True", PortType.ANY),
                    new PortDefinition("false", "False", PortType.ANY)
            );
        }

        @Override
        public List<ConfigField> getConfigFields() {
            return List.of(
                    new ConfigField("field", "Field", ConfigFieldType.STRING, "", true,
                            "Field to check (e.g., 'status', 'count')"),
                    new ConfigField("operator", "Operator", ConfigFieldType.SELECT, "equals", true, null,
                            List.of("equals", "not_equals", "greater_than", "less_than", "contains", "is_empty", "is_not_empty")),
                    new ConfigField("value", "Value", ConfigFieldType.STRING, "", false,
                            "Value to compare against")
            );
        }
    }

    public static class LoopNode extends WorkflowNode {
        public LoopNode() {
            super("Loop");
        }

        @Override
        public String getNodeType() {
            return "logic_loop";
        }

        @Override
        public NodeCategory getCategory() {
            return NodeCategory.LOGIC;
        }

        @Override
        public String getIcon() {
            return "repeat";
        }

        @Override
        public List<PortDefinition> getOutputPorts() {
            return List.of(
                    new PortDefinition("item", "Each Item", PortType.ANY),
                    new PortDefinition("complete", "Loop Complete", PortType.ANY)
            );
        }

        @Override
        public List<ConfigField> getConfigFields() {
            return List.of(
                    new ConfigField("source", "Source", ConfigFieldType.STRING, "input", false,
                            "Source field containing the list to iterate"),
                    new ConfigField("batchSize", "Batch Size", ConfigFieldType.NUMBER, 1, false,
                            "Process items in batches"),
                    new ConfigField("delayBetween", "Delay Between (ms)", ConfigFieldType.NUMBER, 0, false,
                            "Delay between iterations in milliseconds")
            );
        }
    }

    public static class DelayNode extends WorkflowNode {
        public DelayNode() {
            super("Delay");
        }

        @Override
        public String getNodeType() {
            return "logic_delay";
        }

        @Override
        public NodeCategory getCategory() {
            return NodeCategory.LOGIC;
        }

        @Override
        public String getIcon() {
            return "clock";
        }

        @Override
        public List<ConfigField> getConfigFields() {
            return List.of(
                    new ConfigField("duration", "Duration", ConfigFieldType.NUMBER, 1000, true,
                            "Delay duration"),
                    new ConfigField("unit", "Unit", ConfigFieldType.SELECT, "seconds", true, null,
                            List.of("milliseconds", "seconds", "minutes", "hours"))
            );
        }
    }

    public static class SetVariableNode extends WorkflowNode {
        public SetVariableNode() {
            super("Set Variable");
        }

        @Override
        public String getNodeType() {
            return "logic_set_variable";
        }

        @Override
        public NodeCategory getCategory() {
            return NodeCategory.LOGIC;
        }

        @Override
        public String getIcon() {
            return "edit";
        }

        @Override
        public List<ConfigField> getConfigFields() {
            return List.of(
                    new ConfigField("variableName", "Variable Name", ConfigFieldType.STRING, "", true),
                    new ConfigField("value", "Value", ConfigFieldType.STRING, "", true,
                            "Value or expression (use {{input.field}} for input data)")
            );
        }
    }

    // ============= UTILITY NODES =============

    public static class NotificationNode extends WorkflowNode {
        public NotificationNode() {
            super("Send Notification");
        }

        @Override
        public String getNodeType() {
            return "util_notification";
        }

        @Override
        public NodeCategory getCategory() {
            return NodeCategory.UTILITY;
        }

        @Override
        public String getIcon() {
            return "bell";
        }

        @Override
        public List<ConfigField> getConfigFields() {
            return List.of(
                    new ConfigField("type", "Type", ConfigFieldType.SELECT, "toast", true, null,
                            List.of("toast", "email", "both")),
                    new ConfigField("title", "Title", ConfigFieldType.STRING, "", true),
                    new ConfigField("message", "Message", ConfigFieldType.TEXT, "", true),
                    new ConfigField("level", "Level", ConfigFieldType.SELECT, "info", false, null,
                            List.of("info", "success", "warning", "error"))
            );
        }
    }

    public static class LogNode extends WorkflowNode {
        public LogNode() {
            super("Log");
        }

        @Override
        public String getNodeType() {
            return "util_log";
        }

        @Override
        public NodeCategory getCategory() {
            return NodeCategory.UTILITY;
        }

        @Override
        public String getIcon() {
            return "file-text";
        }

        @Override
        public List<ConfigField> getConfigFields() {
            return List.of(
                    new ConfigField("message", "Message", ConfigFieldType.TEXT, "", true,
                            "Log message (supports {{variable}} interpolation)"),
                    new ConfigField("level", "Level", ConfigFieldType.SELECT, "info", false, null,
                            List.of("debug", "info", "warn", "error"))
            );
        }
    }

    // ============= ADDITIONAL AWS NODES =============

    public static class StartInstanceNode extends WorkflowNode {
        public StartInstanceNode() { super("Start Instance"); }
        @Override public String getNodeType() { return "aws_start_instance"; }
        @Override public NodeCategory getCategory() { return NodeCategory.AWS; }
        @Override public String getIcon() { return "play"; }
        @Override public List<ConfigField> getConfigFields() {
            return List.of(
                    new ConfigField("instanceId", "Instance ID", ConfigFieldType.STRING, "", true, "EC2 instance ID or {{variable}}"),
                    new ConfigField("waitForRunning", "Wait for Running", ConfigFieldType.BOOLEAN, true, false)
            );
        }
    }

    public static class StopInstanceNode extends WorkflowNode {
        public StopInstanceNode() { super("Stop Instance"); }
        @Override public String getNodeType() { return "aws_stop_instance"; }
        @Override public NodeCategory getCategory() { return NodeCategory.AWS; }
        @Override public String getIcon() { return "stop"; }
        @Override public List<ConfigField> getConfigFields() {
            return List.of(
                    new ConfigField("instanceId", "Instance ID", ConfigFieldType.STRING, "", true, "EC2 instance ID or {{variable}}"),
                    new ConfigField("force", "Force Stop", ConfigFieldType.BOOLEAN, false, false),
                    new ConfigField("waitForStopped", "Wait for Stopped", ConfigFieldType.BOOLEAN, true, false)
            );
        }
    }

    public static class AssociateIPNode extends WorkflowNode {
        public AssociateIPNode() { super("Associate EIP"); }
        @Override public String getNodeType() { return "aws_associate_ip"; }
        @Override public NodeCategory getCategory() { return NodeCategory.AWS; }
        @Override public String getIcon() { return "link"; }
        @Override public List<ConfigField> getConfigFields() {
            return List.of(
                    new ConfigField("allocationId", "Allocation ID", ConfigFieldType.STRING, "", true, "Elastic IP allocation ID"),
                    new ConfigField("instanceId", "Instance ID", ConfigFieldType.STRING, "", true, "Target EC2 instance ID"),
                    new ConfigField("privateIp", "Private IP", ConfigFieldType.STRING, "", false, "Specific private IP (optional)")
            );
        }
    }

    public static class DisassociateIPNode extends WorkflowNode {
        public DisassociateIPNode() { super("Disassociate EIP"); }
        @Override public String getNodeType() { return "aws_disassociate_ip"; }
        @Override public NodeCategory getCategory() { return NodeCategory.AWS; }
        @Override public String getIcon() { return "unlink"; }
        @Override public List<ConfigField> getConfigFields() {
            return List.of(
                    new ConfigField("associationId", "Association ID", ConfigFieldType.STRING, "", true, "EIP association ID")
            );
        }
    }

    // ============= ADDITIONAL DNS NODES =============

    public static class DeployDKIMNode extends WorkflowNode {
        public DeployDKIMNode() { super("Deploy DKIM"); }
        @Override public String getNodeType() { return "dns_deploy_dkim"; }
        @Override public NodeCategory getCategory() { return NodeCategory.DNS; }
        @Override public String getIcon() { return "upload"; }
        @Override public List<ConfigField> getConfigFields() {
            return List.of(
                    new ConfigField("server", "Target Server", ConfigFieldType.SERVER_SELECT, "", true),
                    new ConfigField("domain", "Domain", ConfigFieldType.DOMAIN_SELECT, "", true),
                    new ConfigField("selector", "Selector", ConfigFieldType.STRING, "default", true),
                    new ConfigField("keySize", "Key Size", ConfigFieldType.SELECT, "2048", false, null, List.of("1024", "2048", "4096"))
            );
        }
    }

    public static class SetARecordNode extends WorkflowNode {
        public SetARecordNode() { super("Set A Record"); }
        @Override public String getNodeType() { return "dns_set_a_record"; }
        @Override public NodeCategory getCategory() { return NodeCategory.DNS; }
        @Override public String getIcon() { return "map-marker"; }
        @Override public List<ConfigField> getConfigFields() {
            return List.of(
                    new ConfigField("provider", "DNS Provider", ConfigFieldType.SELECT, "cloudflare", true, null,
                            List.of("cloudflare", "desec", "namecheap", "godaddy")),
                    new ConfigField("hostname", "Hostname", ConfigFieldType.STRING, "", true, "Full hostname (e.g., mail.example.com)"),
                    new ConfigField("ipAddress", "IP Address", ConfigFieldType.IP_SELECT, "", true),
                    new ConfigField("ttl", "TTL", ConfigFieldType.NUMBER, 300, false, "Time to live in seconds")
            );
        }
    }

    public static class SetTxtRecordNode extends WorkflowNode {
        public SetTxtRecordNode() { super("Set TXT Record"); }
        @Override public String getNodeType() { return "dns_set_txt_record"; }
        @Override public NodeCategory getCategory() { return NodeCategory.DNS; }
        @Override public String getIcon() { return "file-alt"; }
        @Override public List<ConfigField> getConfigFields() {
            return List.of(
                    new ConfigField("provider", "DNS Provider", ConfigFieldType.SELECT, "cloudflare", true, null,
                            List.of("cloudflare", "desec", "namecheap", "godaddy")),
                    new ConfigField("hostname", "Hostname", ConfigFieldType.STRING, "", true),
                    new ConfigField("value", "Value", ConfigFieldType.TEXT, "", true, "TXT record value"),
                    new ConfigField("ttl", "TTL", ConfigFieldType.NUMBER, 300, false)
            );
        }
    }

    public static class SetPtrRecordNode extends WorkflowNode {
        public SetPtrRecordNode() { super("Set PTR Record"); }
        @Override public String getNodeType() { return "dns_set_ptr_record"; }
        @Override public NodeCategory getCategory() { return NodeCategory.DNS; }
        @Override public String getIcon() { return "reply"; }
        @Override public List<ConfigField> getConfigFields() {
            return List.of(
                    new ConfigField("ipAddress", "IP Address", ConfigFieldType.IP_SELECT, "", true),
                    new ConfigField("hostname", "Hostname", ConfigFieldType.STRING, "", true, "PTR target hostname"),
                    new ConfigField("desecDomain", "DeSec Domain", ConfigFieldType.STRING, "", true, "Reverse DNS zone in DeSec")
            );
        }
    }

    public static class DeleteDnsRecordNode extends WorkflowNode {
        public DeleteDnsRecordNode() { super("Delete DNS Record"); }
        @Override public String getNodeType() { return "dns_delete_record"; }
        @Override public NodeCategory getCategory() { return NodeCategory.DNS; }
        @Override public String getIcon() { return "trash"; }
        @Override public List<ConfigField> getConfigFields() {
            return List.of(
                    new ConfigField("provider", "DNS Provider", ConfigFieldType.SELECT, "cloudflare", true, null,
                            List.of("cloudflare", "desec", "namecheap", "godaddy")),
                    new ConfigField("recordType", "Record Type", ConfigFieldType.SELECT, "A", true, null,
                            List.of("A", "TXT", "MX", "PTR")),
                    new ConfigField("hostname", "Hostname", ConfigFieldType.STRING, "", true)
            );
        }
    }

    public static class VerifyDnsNode extends WorkflowNode {
        public VerifyDnsNode() { super("Verify DNS"); }
        @Override public String getNodeType() { return "dns_verify"; }
        @Override public NodeCategory getCategory() { return NodeCategory.DNS; }
        @Override public String getIcon() { return "check-double"; }
        @Override public List<PortDefinition> getOutputPorts() {
            return List.of(
                    new PortDefinition("verified", "Verified", PortType.ANY),
                    new PortDefinition("failed", "Failed", PortType.ANY)
            );
        }
        @Override public List<ConfigField> getConfigFields() {
            return List.of(
                    new ConfigField("hostname", "Hostname", ConfigFieldType.STRING, "", true),
                    new ConfigField("recordType", "Record Type", ConfigFieldType.SELECT, "A", true, null,
                            List.of("A", "TXT", "MX", "PTR", "SPF", "DKIM", "DMARC")),
                    new ConfigField("expectedValue", "Expected Value", ConfigFieldType.STRING, "", false),
                    new ConfigField("timeout", "Timeout (sec)", ConfigFieldType.NUMBER, 60, false)
            );
        }
    }

    // ============= ADDITIONAL SSH NODES =============

    public static class SSHSudoCommandNode extends WorkflowNode {
        public SSHSudoCommandNode() { super("SSH Sudo Command"); }
        @Override public String getNodeType() { return "ssh_sudo_command"; }
        @Override public NodeCategory getCategory() { return NodeCategory.SSH; }
        @Override public String getIcon() { return "user-cog"; }
        @Override public List<ConfigField> getConfigFields() {
            return List.of(
                    new ConfigField("server", "Target Server", ConfigFieldType.SERVER_SELECT, "", true),
                    new ConfigField("command", "Command", ConfigFieldType.TEXT, "", true, "Command to execute with sudo"),
                    new ConfigField("timeout", "Timeout (sec)", ConfigFieldType.NUMBER, 60, false)
            );
        }
    }

    public static class UploadFileNode extends WorkflowNode {
        public UploadFileNode() { super("Upload File"); }
        @Override public String getNodeType() { return "ssh_upload_file"; }
        @Override public NodeCategory getCategory() { return NodeCategory.SSH; }
        @Override public String getIcon() { return "cloud-upload-alt"; }
        @Override public List<ConfigField> getConfigFields() {
            return List.of(
                    new ConfigField("server", "Target Server", ConfigFieldType.SERVER_SELECT, "", true),
                    new ConfigField("remotePath", "Remote Path", ConfigFieldType.STRING, "", true),
                    new ConfigField("content", "Content", ConfigFieldType.TEXT, "", true),
                    new ConfigField("permissions", "Permissions", ConfigFieldType.STRING, "644", false),
                    new ConfigField("sudo", "Use Sudo", ConfigFieldType.BOOLEAN, false, false)
            );
        }
    }

    public static class DownloadFileNode extends WorkflowNode {
        public DownloadFileNode() { super("Download File"); }
        @Override public String getNodeType() { return "ssh_download_file"; }
        @Override public NodeCategory getCategory() { return NodeCategory.SSH; }
        @Override public String getIcon() { return "cloud-download-alt"; }
        @Override public List<ConfigField> getConfigFields() {
            return List.of(
                    new ConfigField("server", "Target Server", ConfigFieldType.SERVER_SELECT, "", true),
                    new ConfigField("remotePath", "Remote Path", ConfigFieldType.STRING, "", true),
                    new ConfigField("sudo", "Use Sudo", ConfigFieldType.BOOLEAN, false, false)
            );
        }
    }

    public static class PmtaRestartNode extends WorkflowNode {
        public PmtaRestartNode() { super("PMTA Restart"); }
        @Override public String getNodeType() { return "ssh_pmta_restart"; }
        @Override public NodeCategory getCategory() { return NodeCategory.SSH; }
        @Override public String getIcon() { return "redo"; }
        @Override public List<ConfigField> getConfigFields() {
            return List.of(
                    new ConfigField("server", "Target Server", ConfigFieldType.SERVER_SELECT, "", true),
                    new ConfigField("waitForReady", "Wait for Ready", ConfigFieldType.BOOLEAN, true, false)
            );
        }
    }

    public static class PmtaReloadNode extends WorkflowNode {
        public PmtaReloadNode() { super("PMTA Reload"); }
        @Override public String getNodeType() { return "ssh_pmta_reload"; }
        @Override public NodeCategory getCategory() { return NodeCategory.SSH; }
        @Override public String getIcon() { return "sync"; }
        @Override public List<ConfigField> getConfigFields() {
            return List.of(new ConfigField("server", "Target Server", ConfigFieldType.SERVER_SELECT, "", true));
        }
    }

    public static class PmtaStatusNode extends WorkflowNode {
        public PmtaStatusNode() { super("PMTA Status"); }
        @Override public String getNodeType() { return "ssh_pmta_status"; }
        @Override public NodeCategory getCategory() { return NodeCategory.SSH; }
        @Override public String getIcon() { return "info-circle"; }
        @Override public List<PortDefinition> getOutputPorts() {
            return List.of(
                    new PortDefinition("running", "Running", PortType.SERVER),
                    new PortDefinition("stopped", "Stopped", PortType.SERVER)
            );
        }
        @Override public List<ConfigField> getConfigFields() {
            return List.of(new ConfigField("server", "Target Server", ConfigFieldType.SERVER_SELECT, "", true));
        }
    }

    public static class PmtaFlushNode extends WorkflowNode {
        public PmtaFlushNode() { super("Flush Queue"); }
        @Override public String getNodeType() { return "ssh_pmta_flush"; }
        @Override public NodeCategory getCategory() { return NodeCategory.SSH; }
        @Override public String getIcon() { return "broom"; }
        @Override public List<ConfigField> getConfigFields() {
            return List.of(
                    new ConfigField("server", "Target Server", ConfigFieldType.SERVER_SELECT, "", true),
                    new ConfigField("queue", "Queue Name", ConfigFieldType.STRING, "", false, "Specific queue or leave empty for all")
            );
        }
    }

    public static class RblCheckNode extends WorkflowNode {
        public RblCheckNode() { super("RBL Check"); }
        @Override public String getNodeType() { return "ssh_rbl_check"; }
        @Override public NodeCategory getCategory() { return NodeCategory.SSH; }
        @Override public String getIcon() { return "ban"; }
        @Override public List<PortDefinition> getOutputPorts() {
            return List.of(
                    new PortDefinition("clean", "Clean", PortType.IP_ADDRESS),
                    new PortDefinition("listed", "Listed", PortType.IP_ADDRESS)
            );
        }
        @Override public List<ConfigField> getConfigFields() {
            return List.of(
                    new ConfigField("ipAddress", "IP Address", ConfigFieldType.IP_SELECT, "", true),
                    new ConfigField("rblLists", "RBL Lists", ConfigFieldType.TEXT, "zen.spamhaus.org\nbl.spamcop.net", false,
                            "One RBL per line")
            );
        }
    }

    // ============= ADDITIONAL LOGIC NODES =============

    public static class SwitchNode extends WorkflowNode {
        public SwitchNode() { super("Switch"); }
        @Override public String getNodeType() { return "logic_switch"; }
        @Override public NodeCategory getCategory() { return NodeCategory.LOGIC; }
        @Override public String getIcon() { return "random"; }
        @Override public List<PortDefinition> getOutputPorts() {
            return List.of(
                    new PortDefinition("case1", "Case 1", PortType.ANY),
                    new PortDefinition("case2", "Case 2", PortType.ANY),
                    new PortDefinition("case3", "Case 3", PortType.ANY),
                    new PortDefinition("default", "Default", PortType.ANY)
            );
        }
        @Override public List<ConfigField> getConfigFields() {
            return List.of(
                    new ConfigField("field", "Field", ConfigFieldType.STRING, "", true, "Field to switch on"),
                    new ConfigField("case1", "Case 1 Value", ConfigFieldType.STRING, "", false),
                    new ConfigField("case2", "Case 2 Value", ConfigFieldType.STRING, "", false),
                    new ConfigField("case3", "Case 3 Value", ConfigFieldType.STRING, "", false)
            );
        }
    }

    public static class TryCatchNode extends WorkflowNode {
        public TryCatchNode() { super("Try/Catch"); }
        @Override public String getNodeType() { return "logic_try_catch"; }
        @Override public NodeCategory getCategory() { return NodeCategory.LOGIC; }
        @Override public String getIcon() { return "exclamation-triangle"; }
        @Override public List<PortDefinition> getOutputPorts() {
            return List.of(
                    new PortDefinition("try", "Try", PortType.ANY),
                    new PortDefinition("catch", "Catch", PortType.ANY),
                    new PortDefinition("finally", "Finally", PortType.ANY)
            );
        }
        @Override public List<ConfigField> getConfigFields() {
            return List.of(
                    new ConfigField("retryCount", "Retry Count", ConfigFieldType.NUMBER, 0, false),
                    new ConfigField("retryDelay", "Retry Delay (ms)", ConfigFieldType.NUMBER, 1000, false)
            );
        }
    }

    public static class ParallelNode extends WorkflowNode {
        public ParallelNode() { super("Parallel"); }
        @Override public String getNodeType() { return "logic_parallel"; }
        @Override public NodeCategory getCategory() { return NodeCategory.LOGIC; }
        @Override public String getIcon() { return "columns"; }
        @Override public List<PortDefinition> getOutputPorts() {
            return List.of(
                    new PortDefinition("branch1", "Branch 1", PortType.ANY),
                    new PortDefinition("branch2", "Branch 2", PortType.ANY),
                    new PortDefinition("branch3", "Branch 3", PortType.ANY),
                    new PortDefinition("complete", "All Complete", PortType.ANY)
            );
        }
        @Override public List<ConfigField> getConfigFields() {
            return List.of(
                    new ConfigField("waitForAll", "Wait for All", ConfigFieldType.BOOLEAN, true, false,
                            "Wait for all branches to complete before continuing")
            );
        }
    }

    // ============= ADDITIONAL UTILITY NODES =============

    public static class EmailAlertNode extends WorkflowNode {
        public EmailAlertNode() { super("Email Alert"); }
        @Override public String getNodeType() { return "util_email_alert"; }
        @Override public NodeCategory getCategory() { return NodeCategory.UTILITY; }
        @Override public String getIcon() { return "envelope"; }
        @Override public List<ConfigField> getConfigFields() {
            return List.of(
                    new ConfigField("to", "To", ConfigFieldType.STRING, "", true, "Recipient email address"),
                    new ConfigField("subject", "Subject", ConfigFieldType.STRING, "", true),
                    new ConfigField("body", "Body", ConfigFieldType.TEXT, "", true),
                    new ConfigField("priority", "Priority", ConfigFieldType.SELECT, "normal", false, null,
                            List.of("low", "normal", "high"))
            );
        }
    }

    public static class HttpRequestNode extends WorkflowNode {
        public HttpRequestNode() { super("HTTP Request"); }
        @Override public String getNodeType() { return "util_http_request"; }
        @Override public NodeCategory getCategory() { return NodeCategory.UTILITY; }
        @Override public String getIcon() { return "globe"; }
        @Override public List<ConfigField> getConfigFields() {
            return List.of(
                    new ConfigField("method", "Method", ConfigFieldType.SELECT, "GET", true, null,
                            List.of("GET", "POST", "PUT", "DELETE", "PATCH")),
                    new ConfigField("url", "URL", ConfigFieldType.STRING, "", true),
                    new ConfigField("headers", "Headers", ConfigFieldType.JSON, "{}", false, "JSON object of headers"),
                    new ConfigField("body", "Body", ConfigFieldType.TEXT, "", false, "Request body"),
                    new ConfigField("timeout", "Timeout (sec)", ConfigFieldType.NUMBER, 30, false)
            );
        }
    }

    public static class FormatTextNode extends WorkflowNode {
        public FormatTextNode() { super("Format Text"); }
        @Override public String getNodeType() { return "util_format_text"; }
        @Override public NodeCategory getCategory() { return NodeCategory.UTILITY; }
        @Override public String getIcon() { return "text-height"; }
        @Override public List<ConfigField> getConfigFields() {
            return List.of(
                    new ConfigField("template", "Template", ConfigFieldType.TEXT, "", true,
                            "Text template with {{variable}} placeholders"),
                    new ConfigField("outputVariable", "Output Variable", ConfigFieldType.STRING, "formattedText", true)
            );
        }
    }

    public static class JsonParseNode extends WorkflowNode {
        public JsonParseNode() { super("JSON Parse"); }
        @Override public String getNodeType() { return "util_json_parse"; }
        @Override public NodeCategory getCategory() { return NodeCategory.UTILITY; }
        @Override public String getIcon() { return "code"; }
        @Override public List<ConfigField> getConfigFields() {
            return List.of(
                    new ConfigField("source", "Source", ConfigFieldType.STRING, "input", true, "Source field containing JSON"),
                    new ConfigField("jsonPath", "JSON Path", ConfigFieldType.STRING, "$", false, "JSONPath expression (e.g., $.data.items)"),
                    new ConfigField("outputVariable", "Output Variable", ConfigFieldType.STRING, "parsed", true)
            );
        }
    }

    // ============= DESEC DNS NODES =============

    public static class DesecDeleteARecordNode extends WorkflowNode {
        public DesecDeleteARecordNode() { super("Desec Delete A Record"); }
        @Override public String getNodeType() { return "desec_delete_a_record"; }
        @Override public NodeCategory getCategory() { return NodeCategory.DNS; }
        @Override public String getIcon() { return "trash"; }
        @Override public List<ConfigField> getConfigFields() {
            return List.of(
                    new ConfigField("domain", "Domain", ConfigFieldType.STRING, "", true, "Desec domain (e.g., mydomain.dedyn.io)"),
                    new ConfigField("subname", "Subdomain", ConfigFieldType.STRING, "", true, "Subdomain to delete (e.g., mail1)")
            );
        }
    }

    public static class DesecCreateARecordNode extends WorkflowNode {
        public DesecCreateARecordNode() { super("Desec Create A Record"); }
        @Override public String getNodeType() { return "desec_create_a_record"; }
        @Override public NodeCategory getCategory() { return NodeCategory.DNS; }
        @Override public String getIcon() { return "plus-circle"; }
        @Override public List<ConfigField> getConfigFields() {
            return List.of(
                    new ConfigField("domain", "Domain", ConfigFieldType.STRING, "", true, "Desec domain (e.g., mydomain.dedyn.io)"),
                    new ConfigField("subname", "Subdomain", ConfigFieldType.STRING, "", true, "Subdomain to create (e.g., mail1)"),
                    new ConfigField("ipAddress", "IP Address", ConfigFieldType.STRING, "{{publicIp}}", true, "IP address for A record"),
                    new ConfigField("ttl", "TTL", ConfigFieldType.NUMBER, 3600, false, "Time to live in seconds")
            );
        }
    }

    public static class DesecSetSpfNode extends WorkflowNode {
        public DesecSetSpfNode() { super("Desec Set SPF"); }
        @Override public String getNodeType() { return "desec_set_spf"; }
        @Override public NodeCategory getCategory() { return NodeCategory.DNS; }
        @Override public String getIcon() { return "shield-alt"; }
        @Override public List<ConfigField> getConfigFields() {
            return List.of(
                    new ConfigField("domain", "Domain", ConfigFieldType.STRING, "", true, "Desec domain"),
                    new ConfigField("subname", "Subdomain", ConfigFieldType.STRING, "", false, "Subdomain for SPF (leave empty for apex)"),
                    new ConfigField("ipAddresses", "IP Addresses", ConfigFieldType.TEXT, "", true, "Comma-separated IPs or {{groupIps}}"),
                    new ConfigField("ttl", "TTL", ConfigFieldType.NUMBER, 3600, false)
            );
        }
    }

    public static class DesecSetDmarcNode extends WorkflowNode {
        public DesecSetDmarcNode() { super("Desec Set DMARC"); }
        @Override public String getNodeType() { return "desec_set_dmarc"; }
        @Override public NodeCategory getCategory() { return NodeCategory.DNS; }
        @Override public String getIcon() { return "user-shield"; }
        @Override public List<ConfigField> getConfigFields() {
            return List.of(
                    new ConfigField("domain", "Domain", ConfigFieldType.STRING, "", true, "Desec domain"),
                    new ConfigField("policy", "Policy", ConfigFieldType.SELECT, "none", true, "DMARC policy", List.of("none", "quarantine", "reject")),
                    new ConfigField("email", "Report Email", ConfigFieldType.STRING, "", true, "Email for DMARC reports"),
                    new ConfigField("ttl", "TTL", ConfigFieldType.NUMBER, 3600, false)
            );
        }
    }

    // ============= AWS PTR NODES =============

    public static class RemovePTRNode extends WorkflowNode {
        public RemovePTRNode() { super("Remove PTR Record"); }
        @Override public String getNodeType() { return "aws_remove_ptr"; }
        @Override public NodeCategory getCategory() { return NodeCategory.AWS; }
        @Override public String getIcon() { return "eraser"; }
        @Override public List<ConfigField> getConfigFields() {
            return List.of(
                    new ConfigField("allocationId", "Allocation ID", ConfigFieldType.STRING, "{{allocationId}}", true, "Elastic IP allocation ID"),
                    new ConfigField("publicIp", "Public IP", ConfigFieldType.STRING, "{{publicIp}}", false, "For logging purposes")
            );
        }
    }

    // ============= ADVANCED LOGIC NODES =============

    public static class WaitAndVerifyNode extends WorkflowNode {
        public WaitAndVerifyNode() { super("Wait & Verify"); }
        @Override public String getNodeType() { return "logic_wait_verify"; }
        @Override public NodeCategory getCategory() { return NodeCategory.LOGIC; }
        @Override public String getIcon() { return "hourglass-half"; }
        @Override public List<PortDefinition> getOutputPorts() {
            return List.of(
                    new PortDefinition("success", "Verified", PortType.ANY),
                    new PortDefinition("failure", "Failed", PortType.ANY)
            );
        }
        @Override public List<ConfigField> getConfigFields() {
            return List.of(
                    new ConfigField("verificationType", "Verification Type", ConfigFieldType.SELECT, "ptr_removed", true,
                            "What to verify", List.of("ptr_removed", "dns_propagated", "instance_running", "custom")),
                    new ConfigField("target", "Target", ConfigFieldType.STRING, "{{publicIp}}", true, "IP or hostname to verify"),
                    new ConfigField("waitSeconds", "Wait Time (sec)", ConfigFieldType.NUMBER, 100, true, "Time to wait before checking"),
                    new ConfigField("maxRetries", "Max Retries", ConfigFieldType.NUMBER, 3, false, "Number of retry attempts"),
                    new ConfigField("retryDelaySeconds", "Retry Delay (sec)", ConfigFieldType.NUMBER, 30, false, "Delay between retries")
            );
        }
    }

    public static class GroupByNode extends WorkflowNode {
        public GroupByNode() { super("Group By"); }
        @Override public String getNodeType() { return "logic_group_by"; }
        @Override public NodeCategory getCategory() { return NodeCategory.LOGIC; }
        @Override public String getIcon() { return "object-group"; }
        @Override public List<PortDefinition> getOutputPorts() {
            return List.of(
                    new PortDefinition("groups", "Groups", PortType.ANY),
                    new PortDefinition("each", "Each Group", PortType.ANY)
            );
        }
        @Override public List<ConfigField> getConfigFields() {
            return List.of(
                    new ConfigField("source", "Source List", ConfigFieldType.STRING, "instances", true, "Source list variable"),
                    new ConfigField("groupBy", "Group By", ConfigFieldType.SELECT, "prefix", true,
                            "How to group", List.of("prefix", "suffix", "size", "field")),
                    new ConfigField("groupSize", "Group Size", ConfigFieldType.NUMBER, 4, false, "Fixed group size (for size grouping)"),
                    new ConfigField("prefixLength", "Prefix Length", ConfigFieldType.NUMBER, 0, false, "Characters for prefix (0=auto-detect)"),
                    new ConfigField("fieldName", "Field Name", ConfigFieldType.STRING, "", false, "Field to group by (for field grouping)"),
                    new ConfigField("outputVariable", "Output Variable", ConfigFieldType.STRING, "groups", true)
            );
        }
    }

    public static class BuildSPFRecordNode extends WorkflowNode {
        public BuildSPFRecordNode() { super("Build SPF Record"); }
        @Override public String getNodeType() { return "util_build_spf"; }
        @Override public NodeCategory getCategory() { return NodeCategory.UTILITY; }
        @Override public String getIcon() { return "tools"; }
        @Override public List<ConfigField> getConfigFields() {
            return List.of(
                    new ConfigField("ipSource", "IP Source", ConfigFieldType.STRING, "{{groupIps}}", true, "Variable containing IPs (comma-separated or list)"),
                    new ConfigField("includeA", "Include A", ConfigFieldType.BOOLEAN, false, false, "Add 'a' mechanism"),
                    new ConfigField("includeMx", "Include MX", ConfigFieldType.BOOLEAN, false, false, "Add 'mx' mechanism"),
                    new ConfigField("includes", "Includes", ConfigFieldType.TEXT, "", false, "Additional include: domains (one per line)"),
                    new ConfigField("qualifier", "Default Qualifier", ConfigFieldType.SELECT, "-all", true,
                            "SPF qualifier", List.of("-all", "~all", "?all", "+all")),
                    new ConfigField("outputVariable", "Output Variable", ConfigFieldType.STRING, "spfRecord", true)
            );
        }
    }

    public static class CollectResultsNode extends WorkflowNode {
        public CollectResultsNode() { super("Collect Results"); }
        @Override public String getNodeType() { return "util_collect_results"; }
        @Override public NodeCategory getCategory() { return NodeCategory.UTILITY; }
        @Override public String getIcon() { return "tasks"; }
        @Override public List<ConfigField> getConfigFields() {
            return List.of(
                    new ConfigField("collectField", "Collect Field", ConfigFieldType.STRING, "publicIp", true, "Field to collect from each iteration"),
                    new ConfigField("outputVariable", "Output Variable", ConfigFieldType.STRING, "collectedIps", true, "Variable to store collected values"),
                    new ConfigField("format", "Output Format", ConfigFieldType.SELECT, "list", false,
                            "How to format output", List.of("list", "comma_separated", "newline_separated"))
            );
        }
    }

    // ============= WORKFLOW CONFIG NODE =============

    public static class WorkflowConfigNode extends WorkflowNode {
        public WorkflowConfigNode() { super("Workflow Config"); }
        @Override public String getNodeType() { return "config_workflow"; }
        @Override public NodeCategory getCategory() { return NodeCategory.TRIGGER; }
        @Override public String getIcon() { return "cog"; }
        @Override public List<ConfigField> getConfigFields() {
            return List.of(
                    new ConfigField("desecDomain", "Desec Domain", ConfigFieldType.STRING, "", false, "e.g., suppu.mydomain.dedyn.io"),
                    new ConfigField("desecToken", "Desec Token", ConfigFieldType.STRING, "{{vault.desec_token}}", false, "API token from vault"),
                    new ConfigField("ptrDelaySeconds", "PTR Delay (sec)", ConfigFieldType.NUMBER, 150, false, "Wait time before setting PTR"),
                    new ConfigField("ptrVerifyDelaySeconds", "PTR Verify Delay (sec)", ConfigFieldType.NUMBER, 100, false, "Wait time before verifying PTR removal"),
                    new ConfigField("ptrVerifyRetries", "PTR Verify Retries", ConfigFieldType.NUMBER, 3, false, "Number of verification retries"),
                    new ConfigField("spfGroupSize", "SPF Group Size", ConfigFieldType.NUMBER, 4, false, "Instances per SPF record"),
                    new ConfigField("dmarcPolicy", "DMARC Policy", ConfigFieldType.SELECT, "none", false, "DMARC policy", List.of("none", "quarantine", "reject")),
                    new ConfigField("dmarcEmail", "DMARC Report Email", ConfigFieldType.STRING, "", false, "Email for DMARC reports")
            );
        }
    }
}
