package com.agency.mtacontrol.automation.ui;

import java.util.HashMap;
import java.util.Map;

/**
 * Provides help text, guidance, and documentation for workflow nodes.
 * Contains descriptions, usage examples, and tips for each node type.
 */
public class NodeGuidance {

    private static final Map<String, NodeHelp> NODE_HELP = new HashMap<>();

    static {
        // ========== AWS NODES ==========
        NODE_HELP.put("aws_allocate_ip", new NodeHelp(
                "Allocate Elastic IP",
                "Allocates a new Elastic IP address from the AWS pool in your configured region.",
                "Use this node to get a fresh IP address for your EC2 instances. The allocated IP will be available in the output for subsequent nodes.",
                new String[]{"publicIp", "allocationId"},
                new String[]{"This operation incurs AWS charges", "IP must be released when no longer needed"},
                "Allocate IP → Associate with Instance → Set PTR Record"
        ));

        NODE_HELP.put("aws_release_ip", new NodeHelp(
                "Release Elastic IP",
                "Releases an Elastic IP address back to the AWS pool.",
                "Use this to return an IP address you no longer need. The IP must be disassociated from any instance first.",
                new String[]{"allocationId", "released"},
                new String[]{"Ensure IP is disassociated first", "Released IPs cannot be recovered"},
                "Disassociate EIP → Release EIP"
        ));

        NODE_HELP.put("aws_associate_ip", new NodeHelp(
                "Associate Elastic IP",
                "Associates an Elastic IP with an EC2 instance.",
                "Links an allocated IP to a running instance. The previous IP association (if any) will be replaced.",
                new String[]{"allocationId", "instanceId", "associationId"},
                new String[]{"Instance must be running", "Will replace existing IP"},
                "Get Instance Info → Allocate IP → Associate IP"
        ));

        NODE_HELP.put("aws_disassociate_ip", new NodeHelp(
                "Disassociate Elastic IP",
                "Removes the association between an Elastic IP and an EC2 instance.",
                "Detaches the IP from the instance. The instance will get a random public IP if it's in a public subnet.",
                new String[]{"associationId", "disassociated"},
                new String[]{"Instance may lose connectivity temporarily"},
                "Disassociate → Wait → Associate new IP"
        ));

        NODE_HELP.put("aws_set_ptr", new NodeHelp(
                "Set PTR Record (rDNS)",
                "Sets the reverse DNS (PTR) record for an Elastic IP.",
                "Configures the hostname that will be returned when performing a reverse DNS lookup on this IP. Essential for email server configuration.",
                new String[]{"allocationId", "hostname", "ptrRecordUpdate"},
                new String[]{"AWS may take up to 24-48 hours to propagate", "Forward DNS (A record) should match"},
                "Create A Record → Wait → Set PTR Record"
        ));

        NODE_HELP.put("aws_remove_ptr", new NodeHelp(
                "Remove PTR Record",
                "Removes the reverse DNS (PTR) record from an Elastic IP.",
                "Clears the hostname association. Useful before releasing an IP or during IP rotation.",
                new String[]{"allocationId", "publicIp", "ptrRemoved"},
                new String[]{"PTR removal may take time to propagate"},
                "Remove PTR → Wait & Verify → Disassociate EIP"
        ));

        NODE_HELP.put("aws_get_instances", new NodeHelp(
                "Get EC2 Instances",
                "Retrieves a list of EC2 instances matching the specified filters.",
                "Returns instance details including IDs, IPs, states, and tags. Use this as the starting point for batch operations.",
                new String[]{"instances", "count"},
                new String[]{"Filter by state (running/stopped) for targeted operations"},
                "Get Instances → Loop → Process each instance"
        ));

        NODE_HELP.put("aws_get_instance_info", new NodeHelp(
                "Get Instance Info",
                "Retrieves detailed information about a specific EC2 instance.",
                "Gets the current state, IPs, type, and tags for a single instance.",
                new String[]{"instanceId", "publicIp", "privateIp", "state", "name"},
                new String[]{"Instance ID is required"},
                "Get Instance Info → Check State → Process"
        ));

        NODE_HELP.put("aws_start_instance", new NodeHelp(
                "Start EC2 Instance",
                "Starts a stopped EC2 instance.",
                "Boots the instance. Can optionally wait for the instance to reach the 'running' state.",
                new String[]{"instanceId", "previousState", "currentState"},
                new String[]{"May take 1-2 minutes to fully start"},
                "Start Instance → Wait → Associate IP"
        ));

        NODE_HELP.put("aws_stop_instance", new NodeHelp(
                "Stop EC2 Instance",
                "Stops a running EC2 instance.",
                "Gracefully shuts down the instance. Data on instance store volumes will be lost.",
                new String[]{"instanceId", "previousState", "currentState"},
                new String[]{"Instance store data is lost on stop"},
                "Disassociate IP → Stop Instance"
        ));

        // ========== DESEC DNS NODES ==========
        NODE_HELP.put("desec_delete_a_record", new NodeHelp(
                "Desec: Delete A Record",
                "Deletes an A record from a Desec.io managed domain.",
                "Removes the IP address mapping for a subdomain. Use before IP rotation to clean up old records.",
                new String[]{"deleted", "domain", "subname", "fqdn"},
                new String[]{"DNS propagation takes time", "Credentials must be configured in vault"},
                "Delete A Record → Wait → Create new A Record"
        ));

        NODE_HELP.put("desec_create_a_record", new NodeHelp(
                "Desec: Create A Record",
                "Creates or updates an A record in a Desec.io managed domain.",
                "Maps a subdomain to an IP address. TTL can be customized for faster or slower propagation.",
                new String[]{"created", "domain", "subname", "ipAddress", "fqdn"},
                new String[]{"Lower TTL = faster changes but more DNS queries", "Use {{publicIp}} to reference allocated IP"},
                "Allocate IP → Create A Record → Set PTR"
        ));

        NODE_HELP.put("desec_set_spf", new NodeHelp(
                "Desec: Set SPF Record",
                "Creates or updates an SPF record for email authentication.",
                "SPF records specify which IP addresses are authorized to send email for your domain.",
                new String[]{"created", "domain", "spfRecord", "ipCount"},
                new String[]{"Include all sending IPs", "End with -all for strict policy"},
                "Collect IPs → Group By → Set SPF for each group"
        ));

        NODE_HELP.put("desec_set_dmarc", new NodeHelp(
                "Desec: Set DMARC Record",
                "Creates or updates a DMARC record for email policy.",
                "DMARC tells receivers what to do with emails that fail SPF/DKIM checks.",
                new String[]{"created", "domain", "dmarcRecord", "policy"},
                new String[]{"Start with p=none to monitor", "Gradually move to p=quarantine/reject"},
                "Set SPF → Set DKIM → Set DMARC"
        ));

        // ========== LOGIC NODES ==========
        NODE_HELP.put("logic_loop", new NodeHelp(
                "Loop (For Each)",
                "Iterates over a collection of items, executing connected nodes for each item.",
                "Process items one by one. The current item is available via {{item}} or specific fields like {{item.publicIp}}.",
                new String[]{"currentItem", "index", "total"},
                new String[]{"Use 'item' output port for loop body", "'completed' port triggers after all items"},
                "Get Instances → Loop → Process → Loop Complete"
        ));

        NODE_HELP.put("logic_condition", new NodeHelp(
                "Condition (If/Else)",
                "Branches the workflow based on a condition.",
                "Evaluates a condition and routes to either 'true' or 'false' output port.",
                new String[]{"result"},
                new String[]{"Use input. prefix to access previous node output"},
                "Get State → Condition (running?) → Yes/No branches"
        ));

        NODE_HELP.put("logic_delay", new NodeHelp(
                "Delay",
                "Pauses workflow execution for a specified duration.",
                "Useful for waiting between API calls or allowing time for changes to propagate.",
                new String[]{},
                new String[]{"Use seconds/minutes for DNS propagation", "Consider rate limits"},
                "API Call → Delay 5s → Next API Call"
        ));

        NODE_HELP.put("logic_wait_verify", new NodeHelp(
                "Wait & Verify",
                "Waits for a condition and verifies with retries.",
                "Combines delay with verification. Retries up to N times with configurable delays.",
                new String[]{"verified", "attempts", "target"},
                new String[]{"Use 'success' port when verified", "'failure' port after all retries fail"},
                "Remove PTR → Wait & Verify PTR removed → Continue"
        ));

        NODE_HELP.put("logic_group_by", new NodeHelp(
                "Group By",
                "Groups a list of items by size, prefix, suffix, or field value.",
                "Useful for batching operations or grouping servers by name pattern.",
                new String[]{"groups", "groupList", "groupCount", "totalItems"},
                new String[]{"Use 'size' to group by fixed batch size", "'prefix' groups by common prefix"},
                "Get Instances → Group By (size=4) → Loop groups → Set SPF per group"
        ));

        NODE_HELP.put("util_build_spf", new NodeHelp(
                "Build SPF Record",
                "Constructs an SPF record from a list of IP addresses.",
                "Generates the SPF TXT record content with proper syntax.",
                new String[]{"spfRecord", "ipCount", "ips"},
                new String[]{"Maximum SPF record length is 255 chars", "Split into multiple records if needed"},
                "Collect IPs → Build SPF → Set TXT Record"
        ));

        NODE_HELP.put("util_collect_results", new NodeHelp(
                "Collect Results",
                "Collects values across multiple loop iterations.",
                "Accumulates results (like IPs) from each iteration for later use.",
                new String[]{"count", "list"},
                new String[]{"Place inside loop to collect", "Access after loop completes"},
                "Loop → Process → Collect IP → After Loop: Use collected IPs"
        ));

        // ========== UTILITY NODES ==========
        NODE_HELP.put("util_log", new NodeHelp(
                "Log Message",
                "Writes a message to the workflow execution log.",
                "Useful for debugging and tracking workflow progress.",
                new String[]{},
                new String[]{"Use {{variable}} to include dynamic values"},
                "Any node → Log → Continue"
        ));

        NODE_HELP.put("util_notification", new NodeHelp(
                "Notification",
                "Shows a UI notification or sends an alert.",
                "Displays toast notifications or can be configured for email alerts.",
                new String[]{},
                new String[]{"Use for important status updates"},
                "Workflow complete → Success notification"
        ));

        NODE_HELP.put("config_workflow", new NodeHelp(
                "Workflow Configuration",
                "Defines global settings and variables for the workflow.",
                "Set domain, credentials references, and other global parameters used throughout the workflow.",
                new String[]{"domain", "desecToken", "etc."},
                new String[]{"Place at the start of your workflow", "Values available as {{config.fieldName}}"},
                "Config → Trigger → Operations"
        ));

        // ========== TRIGGER NODES ==========
        NODE_HELP.put("manual_trigger", new NodeHelp(
                "Manual Trigger",
                "Starts the workflow when manually triggered.",
                "Use the Run button in the editor to trigger this workflow.",
                new String[]{},
                new String[]{"Default trigger for testing workflows"},
                "Manual Trigger → First operation"
        ));

        NODE_HELP.put("schedule_trigger", new NodeHelp(
                "Schedule Trigger",
                "Starts the workflow on a schedule.",
                "Uses cron expressions to define when the workflow runs.",
                new String[]{},
                new String[]{"Workflow must be enabled for scheduling", "Common: 0 0 * * * (daily)"},
                "Schedule Trigger → Operations"
        ));
    }

    /**
     * Get help for a node type.
     */
    public static NodeHelp getHelp(String nodeType) {
        return NODE_HELP.getOrDefault(nodeType, new NodeHelp(
                "Node",
                "No documentation available for this node type.",
                "Configure the node using the fields below.",
                new String[]{},
                new String[]{},
                ""
        ));
    }

    /**
     * Get field-specific guidance.
     */
    public static String getFieldGuidance(String nodeType, String fieldKey) {
        return switch (fieldKey) {
            case "domain" -> "The Desec.io domain (e.g., example.com)";
            case "subname" -> "Subdomain part (e.g., 'mail' for mail.example.com)";
            case "ipAddress" -> "IPv4 address (e.g., 1.2.3.4). Use {{publicIp}} for dynamic value";
            case "allocationId" -> "AWS Elastic IP allocation ID (eipalloc-xxx). Use {{allocationId}} for dynamic";
            case "instanceId" -> "EC2 instance ID (i-xxx). Use {{instanceId}} for dynamic";
            case "hostname" -> "FQDN for PTR record (e.g., mail.example.com)";
            case "ttl" -> "Time-to-live in seconds. Lower = faster updates (300-3600 typical)";
            case "filter" -> "all: All instances, running: Only running, stopped: Only stopped";
            case "waitSeconds" -> "Initial wait time before first verification attempt";
            case "maxRetries" -> "Maximum number of verification attempts";
            case "retryDelaySeconds" -> "Wait time between retry attempts";
            case "verificationType" -> "ptr_removed: Check PTR cleared, dns_propagated: Check DNS updated";
            case "groupBy" -> "size: Fixed batch size, prefix: Common name prefix, field: Group by field value";
            case "groupSize" -> "Number of items per group when using 'size' grouping";
            case "policy" -> "DMARC policy: none (monitor), quarantine (spam folder), reject (block)";
            case "email" -> "Email address for DMARC reports";
            case "ipAddresses" -> "Comma or newline separated list of IP addresses";
            default -> "";
        };
    }

    /**
     * Get example value for a field.
     */
    public static String getFieldExample(String nodeType, String fieldKey) {
        return switch (fieldKey) {
            case "domain" -> "example.com";
            case "subname" -> "mail1";
            case "ipAddress" -> "{{publicIp}} or 1.2.3.4";
            case "allocationId" -> "{{allocationId}}";
            case "instanceId" -> "{{instanceId}}";
            case "hostname" -> "mail.example.com";
            case "ttl" -> "3600";
            case "waitSeconds" -> "100";
            case "maxRetries" -> "3";
            case "groupSize" -> "4";
            case "policy" -> "none";
            case "email" -> "admin@example.com";
            default -> "";
        };
    }

    /**
     * Node help information container.
     */
    public record NodeHelp(
            String title,
            String description,
            String usage,
            String[] outputFields,
            String[] tips,
            String exampleFlow
    ) {}
}
