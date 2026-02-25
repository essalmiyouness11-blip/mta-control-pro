package com.agency.mtacontrol.automation.templates;

import com.agency.mtacontrol.automation.model.Workflow;
import com.agency.mtacontrol.automation.model.WorkflowNode.*;
import com.agency.mtacontrol.automation.model.WorkflowTrigger;

import java.util.ArrayList;
import java.util.List;

/**
 * Pre-built workflow templates for common MTA operations.
 */
public class WorkflowTemplates {

    /**
     * Get all available workflow templates.
     */
    public static List<WorkflowTemplate> getAllTemplates() {
        List<WorkflowTemplate> templates = new ArrayList<>();
        templates.add(new WorkflowTemplate(
                "new_server_setup",
                "New Server Setup",
                "Complete setup for a new MTA server including IP allocation, PTR configuration, and initial health check",
                WorkflowTemplates::createNewServerSetupWorkflow
        ));
        templates.add(new WorkflowTemplate(
                "ip_warmup",
                "IP Warm-up",
                "Gradual IP reputation warm-up workflow with scheduled volume increases",
                WorkflowTemplates::createIPWarmupWorkflow
        ));
        templates.add(new WorkflowTemplate(
                "ip_rotation",
                "IP Rotation",
                "Release old IPs and allocate new ones with automatic PTR configuration",
                WorkflowTemplates::createIPRotationWorkflow
        ));
        templates.add(new WorkflowTemplate(
                "health_monitoring",
                "Health Monitoring",
                "Periodic health checks with alerting on server issues",
                WorkflowTemplates::createHealthMonitoringWorkflow
        ));
        templates.add(new WorkflowTemplate(
                "config_deployment",
                "Config Deployment",
                "Deploy PMTA configuration to multiple servers",
                WorkflowTemplates::createConfigDeploymentWorkflow
        ));
        templates.add(new WorkflowTemplate(
                "renew_ips_configure_dns",
                "Renew Server IPs & Configure DNS",
                "Renew server public IPs, set rDNS (PTR), and configure SPF/DMARC by server groups",
                WorkflowTemplates::createRenewIPsConfigureDNSWorkflow
        ));
        templates.add(new WorkflowTemplate(
                "bulk_spf_dmarc_setup",
                "Bulk SPF & DMARC Setup",
                "Configure SPF and DMARC records for multiple domains based on server groups",
                WorkflowTemplates::createBulkSpfDmarcWorkflow
        ));
        templates.add(new WorkflowTemplate(
                "rbl_monitoring",
                "RBL Monitoring",
                "Monitor IPs for blacklist status and alert on listings",
                WorkflowTemplates::createRBLMonitoringWorkflow
        ));
        templates.add(new WorkflowTemplate(
                "desec_ip_renewal",
                "Desec IP Renewal & DNS Setup",
                "Renew IPs with Desec DNS: Delete A Record → Remove PTR → Verify → Disassociate → Release → Allocate → Associate → Create A Record → Set PTR → Group SPF/DMARC",
                WorkflowTemplates::createDesecIPRenewalWorkflow
        ));
        return templates;
    }

    /**
     * Create a workflow from a template.
     */
    public static Workflow createFromTemplate(String templateId) {
        return getAllTemplates().stream()
                .filter(t -> t.id().equals(templateId))
                .findFirst()
                .map(t -> t.creator().get())
                .orElse(null);
    }

    // ========== Template Implementations ==========

    /**
     * Creates a New Server Setup workflow.
     * Flow:
     * 1. Manual Trigger
     * 2. Allocate Elastic IP
     * 3. Set PTR Record
     * 4. Deploy PMTA Config
     * 5. Health Check
     * 6. Notification (success/failure)
     */
    public static Workflow createNewServerSetupWorkflow() {
        Workflow workflow = new Workflow("New Server Setup");
        workflow.setDescription("Complete setup for a new MTA server");

        // Create nodes
        ManualTriggerNode trigger = new ManualTriggerNode();
        trigger.setName("Start Setup");
        trigger.setDescription("Manually trigger new server setup");
        trigger.setPositionX(100);
        trigger.setPositionY(200);

        AllocateIPNode allocateIP = new AllocateIPNode();
        allocateIP.setName("Allocate IP");
        allocateIP.setDescription("Allocate new Elastic IP for the server");
        allocateIP.setConfigValue("count", 1);
        allocateIP.setPositionX(300);
        allocateIP.setPositionY(200);

        SetPTRNode setPTR = new SetPTRNode();
        setPTR.setName("Configure PTR");
        setPTR.setDescription("Set reverse DNS for the allocated IP");
        setPTR.setConfigValue("useInput", true);
        setPTR.setConfigValue("hostname", "{{input.hostname}}");
        setPTR.setPositionX(500);
        setPTR.setPositionY(200);

        DeployConfigNode deployConfig = new DeployConfigNode();
        deployConfig.setName("Deploy PMTA Config");
        deployConfig.setDescription("Deploy initial PMTA configuration");
        deployConfig.setConfigValue("configType", "pmta");
        deployConfig.setConfigValue("restartService", true);
        deployConfig.setPositionX(700);
        deployConfig.setPositionY(200);

        HealthCheckNode healthCheck = new HealthCheckNode();
        healthCheck.setName("Verify Setup");
        healthCheck.setDescription("Verify server is healthy after setup");
        healthCheck.setConfigValue("checkType", "pmta_status");
        healthCheck.setPositionX(900);
        healthCheck.setPositionY(200);

        NotificationNode successNotif = new NotificationNode();
        successNotif.setName("Setup Complete");
        successNotif.setConfigValue("type", "toast");
        successNotif.setConfigValue("title", "Server Setup Complete");
        successNotif.setConfigValue("message", "Server {{input.serverLabel}} is ready with IP {{input.publicIp}}");
        successNotif.setConfigValue("level", "success");
        successNotif.setPositionX(1100);
        successNotif.setPositionY(150);

        NotificationNode failureNotif = new NotificationNode();
        failureNotif.setName("Setup Failed");
        failureNotif.setConfigValue("type", "toast");
        failureNotif.setConfigValue("title", "Server Setup Failed");
        failureNotif.setConfigValue("message", "Health check failed for {{input.serverLabel}}: {{input.message}}");
        failureNotif.setConfigValue("level", "error");
        failureNotif.setPositionX(1100);
        failureNotif.setPositionY(300);

        // Add nodes
        workflow.addNode(trigger);
        workflow.addNode(allocateIP);
        workflow.addNode(setPTR);
        workflow.addNode(deployConfig);
        workflow.addNode(healthCheck);
        workflow.addNode(successNotif);
        workflow.addNode(failureNotif);

        // Create connections using fluent API
        workflow.connect(trigger.getId(), "output", allocateIP.getId(), "input");
        workflow.connect(allocateIP.getId(), "output", setPTR.getId(), "input");
        workflow.connect(setPTR.getId(), "output", deployConfig.getId(), "input");
        workflow.connect(deployConfig.getId(), "output", healthCheck.getId(), "input");
        workflow.connect(healthCheck.getId(), "healthy", successNotif.getId(), "input");
        workflow.connect(healthCheck.getId(), "unhealthy", failureNotif.getId(), "input");

        // Set manual trigger
        workflow.setTrigger(WorkflowTrigger.manual());

        return workflow;
    }

    /**
     * Creates an IP Warm-up workflow.
     * Implements gradual volume increase over time.
     */
    public static Workflow createIPWarmupWorkflow() {
        Workflow workflow = new Workflow("IP Warm-up Schedule");
        workflow.setDescription("Gradual IP reputation warm-up with scheduled volume increases");

        // Create nodes
        ScheduleTriggerNode trigger = new ScheduleTriggerNode();
        trigger.setName("Daily Trigger");
        trigger.setConfigValue("cronExpression", "0 9 * * *"); // 9 AM daily
        trigger.setPositionX(100);
        trigger.setPositionY(200);

        SetVariableNode setDay = new SetVariableNode();
        setDay.setName("Calculate Day");
        setDay.setConfigValue("variableName", "warmupDay");
        setDay.setConfigValue("value", "{{calculateWarmupDay}}");
        setDay.setPositionX(300);
        setDay.setPositionY(200);

        ConditionNode checkComplete = new ConditionNode();
        checkComplete.setName("Warm-up Complete?");
        checkComplete.setConfigValue("field", "warmupDay");
        checkComplete.setConfigValue("operator", "greater_than");
        checkComplete.setConfigValue("value", "14"); // 14-day warm-up
        checkComplete.setPositionX(500);
        checkComplete.setPositionY(200);

        GetInstancesNode getServers = new GetInstancesNode();
        getServers.setName("Get Warming Servers");
        getServers.setConfigValue("filter", "tagged");
        getServers.setConfigValue("tagFilter", "WarmupStatus=active");
        getServers.setPositionX(700);
        getServers.setPositionY(150);

        LoopNode loopServers = new LoopNode();
        loopServers.setName("For Each Server");
        loopServers.setConfigValue("source", "instances");
        loopServers.setConfigValue("delayBetween", 1000);
        loopServers.setPositionX(900);
        loopServers.setPositionY(150);

        SSHCommandNode updateLimit = new SSHCommandNode();
        updateLimit.setName("Update Send Limit");
        updateLimit.setConfigValue("command", "pmta set pool-limit {{warmupDay}}");
        updateLimit.setConfigValue("useSudo", true);
        updateLimit.setPositionX(1100);
        updateLimit.setPositionY(150);

        LogNode logProgress = new LogNode();
        logProgress.setName("Log Progress");
        logProgress.setConfigValue("message", "Warm-up day {{warmupDay}}: Updated {{serverLabel}} send limits");
        logProgress.setConfigValue("level", "info");
        logProgress.setPositionX(1100);
        logProgress.setPositionY(300);

        NotificationNode completeNotif = new NotificationNode();
        completeNotif.setName("Warm-up Complete");
        completeNotif.setConfigValue("type", "both");
        completeNotif.setConfigValue("title", "IP Warm-up Complete");
        completeNotif.setConfigValue("message", "All IPs have completed the 14-day warm-up period");
        completeNotif.setConfigValue("level", "success");
        completeNotif.setPositionX(700);
        completeNotif.setPositionY(300);

        // Add nodes
        workflow.addNode(trigger);
        workflow.addNode(setDay);
        workflow.addNode(checkComplete);
        workflow.addNode(getServers);
        workflow.addNode(loopServers);
        workflow.addNode(updateLimit);
        workflow.addNode(logProgress);
        workflow.addNode(completeNotif);

        // Create connections
        workflow.connect(trigger.getId(), "output", setDay.getId(), "input");
        workflow.connect(setDay.getId(), "output", checkComplete.getId(), "input");
        workflow.connect(checkComplete.getId(), "false", getServers.getId(), "input");
        workflow.connect(checkComplete.getId(), "true", completeNotif.getId(), "input");
        workflow.connect(getServers.getId(), "output", loopServers.getId(), "input");
        workflow.connect(loopServers.getId(), "item", updateLimit.getId(), "input");
        workflow.connect(updateLimit.getId(), "output", logProgress.getId(), "input");

        // Set scheduled trigger
        workflow.setTrigger(WorkflowTrigger.scheduled("0 9 * * *"));

        return workflow;
    }

    /**
     * Creates an IP Rotation workflow.
     */
    public static Workflow createIPRotationWorkflow() {
        Workflow workflow = new Workflow("IP Rotation");
        workflow.setDescription("Release old IPs and allocate new ones with PTR configuration");

        ManualTriggerNode trigger = new ManualTriggerNode();
        trigger.setName("Start Rotation");
        trigger.setPositionX(100);
        trigger.setPositionY(200);

        GetInstancesNode getServers = new GetInstancesNode();
        getServers.setName("Get Target Server");
        getServers.setConfigValue("filter", "running");
        getServers.setPositionX(300);
        getServers.setPositionY(200);

        ReleaseIPNode releaseOld = new ReleaseIPNode();
        releaseOld.setName("Release Old IPs");
        releaseOld.setConfigValue("useInput", true);
        releaseOld.setPositionX(500);
        releaseOld.setPositionY(200);

        DelayNode waitDelay = new DelayNode();
        waitDelay.setName("Wait 30s");
        waitDelay.setConfigValue("duration", 30);
        waitDelay.setConfigValue("unit", "seconds");
        waitDelay.setPositionX(700);
        waitDelay.setPositionY(200);

        AllocateIPNode allocateNew = new AllocateIPNode();
        allocateNew.setName("Allocate New IPs");
        allocateNew.setConfigValue("count", 1);
        allocateNew.setPositionX(900);
        allocateNew.setPositionY(200);

        SetPTRNode setPTR = new SetPTRNode();
        setPTR.setName("Configure PTR");
        setPTR.setConfigValue("useInput", true);
        setPTR.setPositionX(1100);
        setPTR.setPositionY(200);

        NotificationNode notif = new NotificationNode();
        notif.setName("Rotation Complete");
        notif.setConfigValue("type", "toast");
        notif.setConfigValue("title", "IP Rotation Complete");
        notif.setConfigValue("message", "New IP {{input.publicIp}} configured with PTR");
        notif.setConfigValue("level", "success");
        notif.setPositionX(1300);
        notif.setPositionY(200);

        workflow.addNode(trigger);
        workflow.addNode(getServers);
        workflow.addNode(releaseOld);
        workflow.addNode(waitDelay);
        workflow.addNode(allocateNew);
        workflow.addNode(setPTR);
        workflow.addNode(notif);

        workflow.connect(trigger.getId(), "output", getServers.getId(), "input");
        workflow.connect(getServers.getId(), "output", releaseOld.getId(), "input");
        workflow.connect(releaseOld.getId(), "output", waitDelay.getId(), "input");
        workflow.connect(waitDelay.getId(), "output", allocateNew.getId(), "input");
        workflow.connect(allocateNew.getId(), "output", setPTR.getId(), "input");
        workflow.connect(setPTR.getId(), "output", notif.getId(), "input");

        workflow.setTrigger(WorkflowTrigger.manual());

        return workflow;
    }

    /**
     * Creates a Health Monitoring workflow.
     */
    public static Workflow createHealthMonitoringWorkflow() {
        Workflow workflow = new Workflow("Health Monitoring");
        workflow.setDescription("Periodic health checks with alerting");

        ScheduleTriggerNode trigger = new ScheduleTriggerNode();
        trigger.setName("Every 5 Minutes");
        trigger.setConfigValue("cronExpression", "*/5 * * * *");
        trigger.setPositionX(100);
        trigger.setPositionY(200);

        GetInstancesNode getServers = new GetInstancesNode();
        getServers.setName("Get All Servers");
        getServers.setConfigValue("filter", "running");
        getServers.setPositionX(300);
        getServers.setPositionY(200);

        LoopNode loopServers = new LoopNode();
        loopServers.setName("Check Each Server");
        loopServers.setConfigValue("source", "instances");
        loopServers.setPositionX(500);
        loopServers.setPositionY(200);

        HealthCheckNode healthCheck = new HealthCheckNode();
        healthCheck.setName("PMTA Health Check");
        healthCheck.setConfigValue("checkType", "pmta_status");
        healthCheck.setPositionX(700);
        healthCheck.setPositionY(200);

        NotificationNode alertNotif = new NotificationNode();
        alertNotif.setName("Alert: Server Down");
        alertNotif.setConfigValue("type", "both");
        alertNotif.setConfigValue("title", "Server Health Alert");
        alertNotif.setConfigValue("message", "Server {{input.serverLabel}} failed health check: {{input.message}}");
        alertNotif.setConfigValue("level", "error");
        alertNotif.setPositionX(900);
        alertNotif.setPositionY(300);

        LogNode logHealthy = new LogNode();
        logHealthy.setName("Log Healthy");
        logHealthy.setConfigValue("message", "Health check passed: {{input.serverLabel}}");
        logHealthy.setConfigValue("level", "debug");
        logHealthy.setPositionX(900);
        logHealthy.setPositionY(100);

        workflow.addNode(trigger);
        workflow.addNode(getServers);
        workflow.addNode(loopServers);
        workflow.addNode(healthCheck);
        workflow.addNode(alertNotif);
        workflow.addNode(logHealthy);

        workflow.connect(trigger.getId(), "output", getServers.getId(), "input");
        workflow.connect(getServers.getId(), "output", loopServers.getId(), "input");
        workflow.connect(loopServers.getId(), "item", healthCheck.getId(), "input");
        workflow.connect(healthCheck.getId(), "unhealthy", alertNotif.getId(), "input");
        workflow.connect(healthCheck.getId(), "healthy", logHealthy.getId(), "input");

        workflow.setTrigger(WorkflowTrigger.scheduled("*/5 * * * *"));

        return workflow;
    }

    /**
     * Creates a Config Deployment workflow.
     */
    public static Workflow createConfigDeploymentWorkflow() {
        Workflow workflow = new Workflow("Config Deployment");
        workflow.setDescription("Deploy configuration to multiple servers");

        ManualTriggerNode trigger = new ManualTriggerNode();
        trigger.setName("Start Deployment");
        trigger.setPositionX(100);
        trigger.setPositionY(200);

        GetInstancesNode getServers = new GetInstancesNode();
        getServers.setName("Get Target Servers");
        getServers.setConfigValue("filter", "running");
        getServers.setPositionX(300);
        getServers.setPositionY(200);

        LoopNode loopServers = new LoopNode();
        loopServers.setName("Deploy to Each");
        loopServers.setConfigValue("source", "instances");
        loopServers.setConfigValue("delayBetween", 2000);
        loopServers.setPositionX(500);
        loopServers.setPositionY(200);

        DeployConfigNode deployConfig = new DeployConfigNode();
        deployConfig.setName("Deploy Config");
        deployConfig.setConfigValue("configType", "pmta");
        deployConfig.setConfigValue("remotePath", "/etc/pmta/config");
        deployConfig.setConfigValue("restartService", true);
        deployConfig.setPositionX(700);
        deployConfig.setPositionY(200);

        HealthCheckNode verifyCheck = new HealthCheckNode();
        verifyCheck.setName("Verify Deployment");
        verifyCheck.setConfigValue("checkType", "pmta_status");
        verifyCheck.setPositionX(900);
        verifyCheck.setPositionY(200);

        LogNode logSuccess = new LogNode();
        logSuccess.setName("Log Success");
        logSuccess.setConfigValue("message", "Config deployed to {{input.serverLabel}}");
        logSuccess.setConfigValue("level", "info");
        logSuccess.setPositionX(1100);
        logSuccess.setPositionY(150);

        NotificationNode failNotif = new NotificationNode();
        failNotif.setName("Deployment Failed");
        failNotif.setConfigValue("type", "toast");
        failNotif.setConfigValue("title", "Deployment Failed");
        failNotif.setConfigValue("message", "Failed to deploy to {{input.serverLabel}}: {{input.message}}");
        failNotif.setConfigValue("level", "error");
        failNotif.setPositionX(1100);
        failNotif.setPositionY(300);

        workflow.addNode(trigger);
        workflow.addNode(getServers);
        workflow.addNode(loopServers);
        workflow.addNode(deployConfig);
        workflow.addNode(verifyCheck);
        workflow.addNode(logSuccess);
        workflow.addNode(failNotif);

        workflow.connect(trigger.getId(), "output", getServers.getId(), "input");
        workflow.connect(getServers.getId(), "output", loopServers.getId(), "input");
        workflow.connect(loopServers.getId(), "item", deployConfig.getId(), "input");
        workflow.connect(deployConfig.getId(), "output", verifyCheck.getId(), "input");
        workflow.connect(verifyCheck.getId(), "healthy", logSuccess.getId(), "input");
        workflow.connect(verifyCheck.getId(), "unhealthy", failNotif.getId(), "input");

        workflow.setTrigger(WorkflowTrigger.manual());

        return workflow;
    }

    /**
     * Creates a workflow for renewing server IPs and configuring DNS.
     * Flow:
     * 1. Manual Trigger (with server group selection)
     * 2. Loop through servers in group
     * 3. For each server: Disassociate old IP -> Release -> Allocate new -> Associate -> Set PTR
     * 4. Wait for DNS propagation
     * 5. Set SPF record for the group
     * 6. Set DMARC record
     * 7. Notification
     */
    public static Workflow createRenewIPsConfigureDNSWorkflow() {
        Workflow workflow = new Workflow("Renew Server IPs & Configure DNS");
        workflow.setDescription("Renew public IPs for servers in a group, configure rDNS, and set up SPF/DMARC records");

        // === TRIGGER ===
        ManualTriggerNode trigger = new ManualTriggerNode();
        trigger.setName("Start IP Renewal");
        trigger.setDescription("Manually trigger IP renewal for a server group");
        trigger.setPositionX(100);
        trigger.setPositionY(300);

        // === GET SERVERS ===
        GetInstancesNode getServers = new GetInstancesNode();
        getServers.setName("Get Servers in Group");
        getServers.setDescription("Get all servers in the selected group");
        getServers.setConfigValue("filter", "tagged");
        getServers.setConfigValue("tagFilter", "{{serverGroup}}");
        getServers.setPositionX(300);
        getServers.setPositionY(300);

        // === SET VARIABLE FOR COLLECTING IPs ===
        SetVariableNode initIpList = new SetVariableNode();
        initIpList.setName("Initialize IP List");
        initIpList.setDescription("Initialize empty list to collect new IPs");
        initIpList.setConfigValue("variableName", "newIps");
        initIpList.setConfigValue("value", "[]");
        initIpList.setPositionX(500);
        initIpList.setPositionY(300);

        // === LOOP SERVERS ===
        LoopNode loopServers = new LoopNode();
        loopServers.setName("For Each Server");
        loopServers.setDescription("Process each server in the group");
        loopServers.setConfigValue("source", "instances");
        loopServers.setConfigValue("delayBetween", 5000); // 5 second delay between servers
        loopServers.setPositionX(700);
        loopServers.setPositionY(300);

        // === DISASSOCIATE OLD IP ===
        DisassociateIPNode disassociate = new DisassociateIPNode();
        disassociate.setName("Disassociate Old IP");
        disassociate.setDescription("Disassociate current Elastic IP from instance");
        disassociate.setConfigValue("associationId", "{{input.associationId}}");
        disassociate.setPositionX(900);
        disassociate.setPositionY(200);

        // === RELEASE OLD IP ===
        ReleaseIPNode releaseOld = new ReleaseIPNode();
        releaseOld.setName("Release Old IP");
        releaseOld.setDescription("Release the old Elastic IP back to AWS pool");
        releaseOld.setConfigValue("allocationId", "{{input.allocationId}}");
        releaseOld.setPositionX(1100);
        releaseOld.setPositionY(200);

        // === WAIT AFTER RELEASE ===
        DelayNode waitRelease = new DelayNode();
        waitRelease.setName("Wait 30s");
        waitRelease.setDescription("Wait for IP release to complete");
        waitRelease.setConfigValue("duration", 30);
        waitRelease.setConfigValue("unit", "seconds");
        waitRelease.setPositionX(1300);
        waitRelease.setPositionY(200);

        // === ALLOCATE NEW IP ===
        AllocateIPNode allocateNew = new AllocateIPNode();
        allocateNew.setName("Allocate New IP");
        allocateNew.setDescription("Allocate a new Elastic IP");
        allocateNew.setConfigValue("count", 1);
        allocateNew.setPositionX(1500);
        allocateNew.setPositionY(200);

        // === ASSOCIATE NEW IP ===
        AssociateIPNode associate = new AssociateIPNode();
        associate.setName("Associate New IP");
        associate.setDescription("Associate new IP with the instance");
        associate.setConfigValue("allocationId", "{{input.allocationId}}");
        associate.setConfigValue("instanceId", "{{input.instanceId}}");
        associate.setPositionX(1700);
        associate.setPositionY(200);

        // === SET PTR RECORD ===
        SetPTRNode setPTR = new SetPTRNode();
        setPTR.setName("Set PTR (rDNS)");
        setPTR.setDescription("Configure reverse DNS for the new IP");
        setPTR.setConfigValue("allocationId", "{{input.allocationId}}");
        setPTR.setConfigValue("hostname", "{{input.hostname}}");
        setPTR.setPositionX(1900);
        setPTR.setPositionY(200);

        // === LOG PROGRESS ===
        LogNode logProgress = new LogNode();
        logProgress.setName("Log Server Progress");
        logProgress.setDescription("Log successful IP renewal for this server");
        logProgress.setConfigValue("message", "Renewed IP for {{input.serverLabel}}: {{input.publicIp}} -> PTR: {{input.hostname}}");
        logProgress.setConfigValue("level", "info");
        logProgress.setPositionX(2100);
        logProgress.setPositionY(200);

        // === WAIT FOR DNS PROPAGATION ===
        DelayNode waitDns = new DelayNode();
        waitDns.setName("Wait for DNS (60s)");
        waitDns.setDescription("Wait for DNS changes to propagate");
        waitDns.setConfigValue("duration", 60);
        waitDns.setConfigValue("unit", "seconds");
        waitDns.setPositionX(900);
        waitDns.setPositionY(450);

        // === SET SPF RECORD ===
        UpdateSPFNode setSPF = new UpdateSPFNode();
        setSPF.setName("Set SPF Record");
        setSPF.setDescription("Create/update SPF record with all server IPs");
        setSPF.setConfigValue("provider", "{{dnsProvider}}");
        setSPF.setConfigValue("domain", "{{domain}}");
        setSPF.setConfigValue("hostname", "{{spfHostname}}");
        setSPF.setConfigValue("ipAddresses", "{{newIps}}");
        setSPF.setConfigValue("policy", "-all");
        setSPF.setPositionX(1100);
        setSPF.setPositionY(450);

        // === SET DMARC RECORD ===
        UpdateDMARCNode setDMARC = new UpdateDMARCNode();
        setDMARC.setName("Set DMARC Record");
        setDMARC.setDescription("Create/update DMARC record for the domain");
        setDMARC.setConfigValue("provider", "{{dnsProvider}}");
        setDMARC.setConfigValue("domain", "{{domain}}");
        setDMARC.setConfigValue("policy", "reject");
        setDMARC.setConfigValue("ruaEmail", "{{dmarcEmail}}");
        setDMARC.setPositionX(1300);
        setDMARC.setPositionY(450);

        // === VERIFY DNS ===
        VerifyDnsNode verifyDns = new VerifyDnsNode();
        verifyDns.setName("Verify DNS");
        verifyDns.setDescription("Verify SPF and DMARC records are live");
        verifyDns.setConfigValue("domain", "{{domain}}");
        verifyDns.setConfigValue("recordType", "TXT");
        verifyDns.setPositionX(1500);
        verifyDns.setPositionY(450);

        // === SUCCESS NOTIFICATION ===
        NotificationNode successNotif = new NotificationNode();
        successNotif.setName("Workflow Complete");
        successNotif.setDescription("Notify on successful completion");
        successNotif.setConfigValue("type", "both");
        successNotif.setConfigValue("title", "IP Renewal Complete");
        successNotif.setConfigValue("message", "Successfully renewed IPs for {{serverGroup}}. SPF and DMARC configured for {{domain}}");
        successNotif.setConfigValue("level", "success");
        successNotif.setPositionX(1700);
        successNotif.setPositionY(450);

        // === ERROR NOTIFICATION ===
        NotificationNode errorNotif = new NotificationNode();
        errorNotif.setName("Error Notification");
        errorNotif.setDescription("Notify on errors");
        errorNotif.setConfigValue("type", "both");
        errorNotif.setConfigValue("title", "IP Renewal Failed");
        errorNotif.setConfigValue("message", "Error during IP renewal: {{input.error}}");
        errorNotif.setConfigValue("level", "error");
        errorNotif.setPositionX(1500);
        errorNotif.setPositionY(600);

        // Add all nodes
        workflow.addNode(trigger);
        workflow.addNode(getServers);
        workflow.addNode(initIpList);
        workflow.addNode(loopServers);
        workflow.addNode(disassociate);
        workflow.addNode(releaseOld);
        workflow.addNode(waitRelease);
        workflow.addNode(allocateNew);
        workflow.addNode(associate);
        workflow.addNode(setPTR);
        workflow.addNode(logProgress);
        workflow.addNode(waitDns);
        workflow.addNode(setSPF);
        workflow.addNode(setDMARC);
        workflow.addNode(verifyDns);
        workflow.addNode(successNotif);
        workflow.addNode(errorNotif);

        // Create connections
        workflow.connect(trigger.getId(), "output", getServers.getId(), "input");
        workflow.connect(getServers.getId(), "output", initIpList.getId(), "input");
        workflow.connect(initIpList.getId(), "output", loopServers.getId(), "input");
        workflow.connect(loopServers.getId(), "item", disassociate.getId(), "input");
        workflow.connect(disassociate.getId(), "output", releaseOld.getId(), "input");
        workflow.connect(releaseOld.getId(), "output", waitRelease.getId(), "input");
        workflow.connect(waitRelease.getId(), "output", allocateNew.getId(), "input");
        workflow.connect(allocateNew.getId(), "output", associate.getId(), "input");
        workflow.connect(associate.getId(), "output", setPTR.getId(), "input");
        workflow.connect(setPTR.getId(), "output", logProgress.getId(), "input");
        workflow.connect(loopServers.getId(), "complete", waitDns.getId(), "input");
        workflow.connect(waitDns.getId(), "output", setSPF.getId(), "input");
        workflow.connect(setSPF.getId(), "output", setDMARC.getId(), "input");
        workflow.connect(setDMARC.getId(), "output", verifyDns.getId(), "input");
        workflow.connect(verifyDns.getId(), "output", successNotif.getId(), "input");

        // Set manual trigger
        workflow.setTrigger(WorkflowTrigger.manual());

        return workflow;
    }

    /**
     * Creates a workflow for bulk SPF & DMARC setup.
     */
    public static Workflow createBulkSpfDmarcWorkflow() {
        Workflow workflow = new Workflow("Bulk SPF & DMARC Setup");
        workflow.setDescription("Configure SPF and DMARC for multiple domains based on server groups");

        ManualTriggerNode trigger = new ManualTriggerNode();
        trigger.setName("Start Setup");
        trigger.setDescription("Start bulk SPF/DMARC configuration");
        trigger.setPositionX(100);
        trigger.setPositionY(200);

        // Get server groups/domains to process
        GetInstancesNode getServers = new GetInstancesNode();
        getServers.setName("Get All Servers");
        getServers.setDescription("Get all running servers with their IPs");
        getServers.setConfigValue("filter", "running");
        getServers.setPositionX(300);
        getServers.setPositionY(200);

        // Loop through each domain/group
        LoopNode loopDomains = new LoopNode();
        loopDomains.setName("For Each Domain");
        loopDomains.setDescription("Process each domain");
        loopDomains.setConfigValue("source", "domains");
        loopDomains.setConfigValue("delayBetween", 2000);
        loopDomains.setPositionX(500);
        loopDomains.setPositionY(200);

        // Set SPF
        UpdateSPFNode setSPF = new UpdateSPFNode();
        setSPF.setName("Set SPF Record");
        setSPF.setConfigValue("provider", "{{input.provider}}");
        setSPF.setConfigValue("domain", "{{input.domain}}");
        setSPF.setConfigValue("hostname", "{{input.spfHostname}}");
        setSPF.setConfigValue("ipAddresses", "{{input.serverIps}}");
        setSPF.setConfigValue("policy", "-all");
        setSPF.setPositionX(700);
        setSPF.setPositionY(150);

        // Set DMARC
        UpdateDMARCNode setDMARC = new UpdateDMARCNode();
        setDMARC.setName("Set DMARC Record");
        setDMARC.setConfigValue("provider", "{{input.provider}}");
        setDMARC.setConfigValue("domain", "{{input.domain}}");
        setDMARC.setConfigValue("policy", "reject");
        setDMARC.setPositionX(900);
        setDMARC.setPositionY(150);

        // Log success
        LogNode logSuccess = new LogNode();
        logSuccess.setName("Log Progress");
        logSuccess.setConfigValue("message", "Configured SPF/DMARC for {{input.domain}}");
        logSuccess.setConfigValue("level", "info");
        logSuccess.setPositionX(1100);
        logSuccess.setPositionY(150);

        // Completion notification
        NotificationNode completeNotif = new NotificationNode();
        completeNotif.setName("Setup Complete");
        completeNotif.setConfigValue("type", "toast");
        completeNotif.setConfigValue("title", "Bulk SPF/DMARC Complete");
        completeNotif.setConfigValue("message", "Configured {{domainCount}} domains");
        completeNotif.setConfigValue("level", "success");
        completeNotif.setPositionX(700);
        completeNotif.setPositionY(350);

        workflow.addNode(trigger);
        workflow.addNode(getServers);
        workflow.addNode(loopDomains);
        workflow.addNode(setSPF);
        workflow.addNode(setDMARC);
        workflow.addNode(logSuccess);
        workflow.addNode(completeNotif);

        workflow.connect(trigger.getId(), "output", getServers.getId(), "input");
        workflow.connect(getServers.getId(), "output", loopDomains.getId(), "input");
        workflow.connect(loopDomains.getId(), "item", setSPF.getId(), "input");
        workflow.connect(setSPF.getId(), "output", setDMARC.getId(), "input");
        workflow.connect(setDMARC.getId(), "output", logSuccess.getId(), "input");
        workflow.connect(loopDomains.getId(), "complete", completeNotif.getId(), "input");

        workflow.setTrigger(WorkflowTrigger.manual());

        return workflow;
    }

    /**
     * Creates an RBL Monitoring workflow.
     */
    public static Workflow createRBLMonitoringWorkflow() {
        Workflow workflow = new Workflow("RBL Monitoring");
        workflow.setDescription("Monitor server IPs for blacklist status");

        ScheduleTriggerNode trigger = new ScheduleTriggerNode();
        trigger.setName("Every Hour");
        trigger.setDescription("Check RBL status every hour");
        trigger.setConfigValue("cronExpression", "0 * * * *");
        trigger.setPositionX(100);
        trigger.setPositionY(200);

        // Get all servers
        GetInstancesNode getServers = new GetInstancesNode();
        getServers.setName("Get All Servers");
        getServers.setConfigValue("filter", "running");
        getServers.setPositionX(300);
        getServers.setPositionY(200);

        // Loop through servers
        LoopNode loopServers = new LoopNode();
        loopServers.setName("Check Each Server");
        loopServers.setConfigValue("source", "instances");
        loopServers.setConfigValue("delayBetween", 1000);
        loopServers.setPositionX(500);
        loopServers.setPositionY(200);

        // RBL Check - Spamhaus
        RblCheckNode rblSpamhaus = new RblCheckNode();
        rblSpamhaus.setName("Check Spamhaus");
        rblSpamhaus.setConfigValue("ipAddress", "{{input.publicIp}}");
        rblSpamhaus.setConfigValue("rblServer", "zen.spamhaus.org");
        rblSpamhaus.setPositionX(700);
        rblSpamhaus.setPositionY(150);

        // RBL Check - Barracuda
        RblCheckNode rblBarracuda = new RblCheckNode();
        rblBarracuda.setName("Check Barracuda");
        rblBarracuda.setConfigValue("ipAddress", "{{input.publicIp}}");
        rblBarracuda.setConfigValue("rblServer", "b.barracudacentral.org");
        rblBarracuda.setPositionX(900);
        rblBarracuda.setPositionY(150);

        // Condition: Is Listed?
        ConditionNode isListed = new ConditionNode();
        isListed.setName("Is Listed?");
        isListed.setConfigValue("field", "isListed");
        isListed.setConfigValue("operator", "equals");
        isListed.setConfigValue("value", "true");
        isListed.setPositionX(1100);
        isListed.setPositionY(200);

        // Alert if listed
        NotificationNode alertNotif = new NotificationNode();
        alertNotif.setName("RBL Alert");
        alertNotif.setConfigValue("type", "both");
        alertNotif.setConfigValue("title", "RBL ALERT: IP Blacklisted");
        alertNotif.setConfigValue("message", "IP {{input.publicIp}} ({{input.serverLabel}}) is listed on {{input.rblServer}}");
        alertNotif.setConfigValue("level", "error");
        alertNotif.setPositionX(1300);
        alertNotif.setPositionY(100);

        // Log clean
        LogNode logClean = new LogNode();
        logClean.setName("Log Clean");
        logClean.setConfigValue("message", "IP {{input.publicIp}} is clean on all checked RBLs");
        logClean.setConfigValue("level", "debug");
        logClean.setPositionX(1300);
        logClean.setPositionY(300);

        workflow.addNode(trigger);
        workflow.addNode(getServers);
        workflow.addNode(loopServers);
        workflow.addNode(rblSpamhaus);
        workflow.addNode(rblBarracuda);
        workflow.addNode(isListed);
        workflow.addNode(alertNotif);
        workflow.addNode(logClean);

        workflow.connect(trigger.getId(), "output", getServers.getId(), "input");
        workflow.connect(getServers.getId(), "output", loopServers.getId(), "input");
        workflow.connect(loopServers.getId(), "item", rblSpamhaus.getId(), "input");
        workflow.connect(rblSpamhaus.getId(), "output", rblBarracuda.getId(), "input");
        workflow.connect(rblBarracuda.getId(), "output", isListed.getId(), "input");
        workflow.connect(isListed.getId(), "true", alertNotif.getId(), "input");
        workflow.connect(isListed.getId(), "false", logClean.getId(), "input");

        workflow.setTrigger(WorkflowTrigger.scheduled("0 * * * *"));

        return workflow;
    }

    /**
     * Creates a comprehensive IP renewal workflow using Desec DNS.
     * Flow per instance:
     * 1. Delete old A Record from Desec
     * 2. Remove PTR
     * 3. Wait 100s and verify PTR removed (retry 3 times)
     * 4. Disassociate EIP
     * 5. Release old EIP
     * 6. Allocate new EIP
     * 7. Associate new EIP
     * 8. Create new A Record in Desec
     * 9. Delay 150s
     * 10. Set PTR Record
     *
     * After all instances:
     * - Collect IPs
     * - Group by prefix (every 4 instances)
     * - Set SPF/DMARC per group
     */
    public static Workflow createDesecIPRenewalWorkflow() {
        Workflow workflow = new Workflow("Desec IP Renewal & DNS Setup");
        workflow.setDescription("Complete IP renewal workflow with Desec DNS, PTR verification, and grouped SPF/DMARC setup");

        // === WORKFLOW CONFIG NODE ===
        WorkflowConfigNode config = new WorkflowConfigNode();
        config.setName("Workflow Configuration");
        config.setDescription("Configure workflow settings");
        config.setConfigValue("desecDomain", "suppu.acacotionrative.dedyn.io");
        config.setConfigValue("ptrDelaySeconds", 150);
        config.setConfigValue("ptrVerifyDelaySeconds", 100);
        config.setConfigValue("spfGroupSize", 4);
        config.setConfigValue("dmarcPolicy", "reject");
        config.setConfigValue("dmarcEmail", "dmarc@example.com");
        config.setPositionX(100);
        config.setPositionY(100);

        // === TRIGGER ===
        ManualTriggerNode trigger = new ManualTriggerNode();
        trigger.setName("Start IP Renewal");
        trigger.setDescription("Manually trigger the IP renewal process");
        trigger.setPositionX(100);
        trigger.setPositionY(250);

        // === GET INSTANCES ===
        GetInstancesNode getInstances = new GetInstancesNode();
        getInstances.setName("Get EC2 Instances");
        getInstances.setDescription("Get all target EC2 instances");
        getInstances.setConfigValue("filter", "running");
        getInstances.setPositionX(300);
        getInstances.setPositionY(250);

        // === INITIALIZE RESULTS COLLECTION ===
        SetVariableNode initResults = new SetVariableNode();
        initResults.setName("Initialize Results");
        initResults.setDescription("Initialize collection for new IPs");
        initResults.setConfigValue("variableName", "renewedInstances");
        initResults.setConfigValue("value", "[]");
        initResults.setPositionX(500);
        initResults.setPositionY(250);

        // === LOOP: FOR EACH INSTANCE ===
        LoopNode loopInstances = new LoopNode();
        loopInstances.setName("For Each Instance");
        loopInstances.setDescription("Process each EC2 instance");
        loopInstances.setConfigValue("source", "instances");
        loopInstances.setConfigValue("delayBetween", 0);
        loopInstances.setPositionX(700);
        loopInstances.setPositionY(250);

        // === 1. DELETE OLD A RECORD (DESEC) ===
        DesecDeleteARecordNode deleteARecord = new DesecDeleteARecordNode();
        deleteARecord.setName("Delete Old A Record");
        deleteARecord.setDescription("Delete the old A record from Desec DNS");
        deleteARecord.setConfigValue("domain", "{{config.desecDomain}}");
        deleteARecord.setConfigValue("subname", "{{current.serverLabel}}");
        deleteARecord.setPositionX(900);
        deleteARecord.setPositionY(150);

        // === 2. REMOVE PTR ===
        RemovePTRNode removePTR = new RemovePTRNode();
        removePTR.setName("Remove PTR Record");
        removePTR.setDescription("Remove existing PTR/rDNS from the Elastic IP");
        removePTR.setConfigValue("allocationId", "{{current.allocationId}}");
        removePTR.setConfigValue("publicIp", "{{current.publicIp}}");
        removePTR.setPositionX(1100);
        removePTR.setPositionY(150);

        // === 3. WAIT AND VERIFY PTR REMOVED ===
        WaitAndVerifyNode verifyPTRRemoved = new WaitAndVerifyNode();
        verifyPTRRemoved.setName("Verify PTR Removed");
        verifyPTRRemoved.setDescription("Wait 100s and verify PTR is removed (retry 3 times)");
        verifyPTRRemoved.setConfigValue("verificationType", "ptr_removed");
        verifyPTRRemoved.setConfigValue("target", "{{current.publicIp}}");
        verifyPTRRemoved.setConfigValue("waitSeconds", 100);
        verifyPTRRemoved.setConfigValue("maxRetries", 3);
        verifyPTRRemoved.setConfigValue("retryDelaySeconds", 30);
        verifyPTRRemoved.setPositionX(1300);
        verifyPTRRemoved.setPositionY(150);

        // === 4. DISASSOCIATE EIP ===
        DisassociateIPNode disassociateEIP = new DisassociateIPNode();
        disassociateEIP.setName("Disassociate EIP");
        disassociateEIP.setDescription("Disassociate the Elastic IP from instance");
        disassociateEIP.setConfigValue("associationId", "{{current.associationId}}");
        disassociateEIP.setPositionX(1500);
        disassociateEIP.setPositionY(150);

        // === 5. RELEASE OLD EIP ===
        ReleaseIPNode releaseOldEIP = new ReleaseIPNode();
        releaseOldEIP.setName("Release Old EIP");
        releaseOldEIP.setDescription("Release the old Elastic IP back to AWS pool");
        releaseOldEIP.setConfigValue("allocationId", "{{current.allocationId}}");
        releaseOldEIP.setPositionX(1700);
        releaseOldEIP.setPositionY(150);

        // === 6. ALLOCATE NEW EIP ===
        AllocateIPNode allocateNewEIP = new AllocateIPNode();
        allocateNewEIP.setName("Allocate New EIP");
        allocateNewEIP.setDescription("Allocate a new Elastic IP");
        allocateNewEIP.setConfigValue("count", 1);
        allocateNewEIP.setPositionX(1900);
        allocateNewEIP.setPositionY(150);

        // === 7. ASSOCIATE NEW EIP ===
        AssociateIPNode associateNewEIP = new AssociateIPNode();
        associateNewEIP.setName("Associate New EIP");
        associateNewEIP.setDescription("Associate the new EIP with the instance");
        associateNewEIP.setConfigValue("allocationId", "{{output.allocationId}}");
        associateNewEIP.setConfigValue("instanceId", "{{current.instanceId}}");
        associateNewEIP.setPositionX(2100);
        associateNewEIP.setPositionY(150);

        // === 8. CREATE NEW A RECORD (DESEC) ===
        DesecCreateARecordNode createARecord = new DesecCreateARecordNode();
        createARecord.setName("Create New A Record");
        createARecord.setDescription("Create A record for new IP in Desec DNS");
        createARecord.setConfigValue("domain", "{{config.desecDomain}}");
        createARecord.setConfigValue("subname", "{{current.serverLabel}}");
        createARecord.setConfigValue("ipAddress", "{{output.publicIp}}");
        createARecord.setConfigValue("ttl", 3600);
        createARecord.setPositionX(2300);
        createARecord.setPositionY(150);

        // === 9. DELAY 150s ===
        DelayNode delayBeforePTR = new DelayNode();
        delayBeforePTR.setName("Delay 150s");
        delayBeforePTR.setDescription("Wait before setting PTR record");
        delayBeforePTR.setConfigValue("duration", 150);
        delayBeforePTR.setConfigValue("unit", "seconds");
        delayBeforePTR.setPositionX(2500);
        delayBeforePTR.setPositionY(150);

        // === 10. SET PTR RECORD ===
        SetPTRNode setPTR = new SetPTRNode();
        setPTR.setName("Set PTR Record");
        setPTR.setDescription("Configure rDNS for the new Elastic IP");
        setPTR.setConfigValue("allocationId", "{{output.allocationId}}");
        setPTR.setConfigValue("hostname", "{{current.serverLabel}}.{{config.desecDomain}}");
        setPTR.setPositionX(2700);
        setPTR.setPositionY(150);

        // === COLLECT RESULTS ===
        CollectResultsNode collectResults = new CollectResultsNode();
        collectResults.setName("Collect Instance Results");
        collectResults.setDescription("Collect renewed instance data for SPF grouping");
        collectResults.setConfigValue("collectField", "current");
        collectResults.setConfigValue("outputVariable", "renewedInstances");
        collectResults.setConfigValue("format", "append");
        collectResults.setPositionX(2900);
        collectResults.setPositionY(150);

        // === LOG INSTANCE COMPLETE ===
        LogNode logInstance = new LogNode();
        logInstance.setName("Log Instance Complete");
        logInstance.setDescription("Log successful IP renewal for this instance");
        logInstance.setConfigValue("message", "Renewed IP for {{current.serverLabel}}: {{output.publicIp}}");
        logInstance.setConfigValue("level", "info");
        logInstance.setPositionX(3100);
        logInstance.setPositionY(150);

        // === AFTER LOOP: GROUP BY PREFIX ===
        GroupByNode groupByPrefix = new GroupByNode();
        groupByPrefix.setName("Group By Prefix");
        groupByPrefix.setDescription("Group instances by name prefix (every 4)");
        groupByPrefix.setConfigValue("source", "renewedInstances");
        groupByPrefix.setConfigValue("groupBy", "prefix");
        groupByPrefix.setConfigValue("groupSize", 4);
        groupByPrefix.setConfigValue("prefixLength", 3);
        groupByPrefix.setConfigValue("outputVariable", "instanceGroups");
        groupByPrefix.setPositionX(900);
        groupByPrefix.setPositionY(400);

        // === LOOP: FOR EACH GROUP ===
        LoopNode loopGroups = new LoopNode();
        loopGroups.setName("For Each Group");
        loopGroups.setDescription("Process each server group for SPF/DMARC");
        loopGroups.setConfigValue("source", "instanceGroups");
        loopGroups.setConfigValue("delayBetween", 2000);
        loopGroups.setPositionX(1100);
        loopGroups.setPositionY(400);

        // === BUILD SPF RECORD ===
        BuildSPFRecordNode buildSPF = new BuildSPFRecordNode();
        buildSPF.setName("Build SPF Record");
        buildSPF.setDescription("Build SPF record from group IPs");
        buildSPF.setConfigValue("ipSource", "currentGroup.instances");
        buildSPF.setConfigValue("includeA", false);
        buildSPF.setConfigValue("includeMx", false);
        buildSPF.setConfigValue("qualifier", "-all");
        buildSPF.setConfigValue("outputVariable", "spfRecord");
        buildSPF.setPositionX(1300);
        buildSPF.setPositionY(400);

        // === SET SPF RECORD (DESEC) ===
        DesecSetSpfNode setSPF = new DesecSetSpfNode();
        setSPF.setName("Set SPF Record");
        setSPF.setDescription("Create SPF TXT record in Desec DNS");
        setSPF.setConfigValue("domain", "{{config.desecDomain}}");
        setSPF.setConfigValue("subname", "{{currentGroup.prefix}}");
        setSPF.setConfigValue("ipAddresses", "{{currentGroup.ips}}");
        setSPF.setConfigValue("ttl", 3600);
        setSPF.setPositionX(1500);
        setSPF.setPositionY(400);

        // === SET DMARC RECORD (DESEC) ===
        DesecSetDmarcNode setDMARC = new DesecSetDmarcNode();
        setDMARC.setName("Set DMARC Record");
        setDMARC.setDescription("Create DMARC TXT record in Desec DNS");
        setDMARC.setConfigValue("domain", "{{config.desecDomain}}");
        setDMARC.setConfigValue("policy", "{{config.dmarcPolicy}}");
        setDMARC.setConfigValue("email", "{{config.dmarcEmail}}");
        setDMARC.setConfigValue("ttl", 3600);
        setDMARC.setPositionX(1700);
        setDMARC.setPositionY(400);

        // === LOG GROUP COMPLETE ===
        LogNode logGroup = new LogNode();
        logGroup.setName("Log Group Complete");
        logGroup.setDescription("Log SPF/DMARC setup for group");
        logGroup.setConfigValue("message", "SPF/DMARC configured for group {{currentGroup.prefix}} with {{currentGroup.count}} IPs");
        logGroup.setConfigValue("level", "info");
        logGroup.setPositionX(1900);
        logGroup.setPositionY(400);

        // === SUCCESS NOTIFICATION ===
        NotificationNode successNotif = new NotificationNode();
        successNotif.setName("Workflow Complete");
        successNotif.setDescription("Notify on successful completion");
        successNotif.setConfigValue("type", "both");
        successNotif.setConfigValue("title", "IP Renewal Complete");
        successNotif.setConfigValue("message", "Successfully renewed {{renewedInstances.length}} IPs and configured SPF/DMARC for all groups");
        successNotif.setConfigValue("level", "success");
        successNotif.setPositionX(1100);
        successNotif.setPositionY(550);

        // === ERROR HANDLER - TRY/CATCH ===
        TryCatchNode errorHandler = new TryCatchNode();
        errorHandler.setName("Error Handler");
        errorHandler.setDescription("Handle errors during processing");
        errorHandler.setPositionX(2000);
        errorHandler.setPositionY(300);

        // === ERROR NOTIFICATION ===
        NotificationNode errorNotif = new NotificationNode();
        errorNotif.setName("Error Notification");
        errorNotif.setDescription("Notify on errors");
        errorNotif.setConfigValue("type", "both");
        errorNotif.setConfigValue("title", "IP Renewal Error");
        errorNotif.setConfigValue("message", "Error processing {{current.serverLabel}}: {{error.message}}");
        errorNotif.setConfigValue("level", "error");
        errorNotif.setPositionX(2200);
        errorNotif.setPositionY(300);

        // Add all nodes to workflow
        workflow.addNode(config);
        workflow.addNode(trigger);
        workflow.addNode(getInstances);
        workflow.addNode(initResults);
        workflow.addNode(loopInstances);
        workflow.addNode(removePTR);
        workflow.addNode(verifyPTRRemoved);
        workflow.addNode(disassociateEIP);
        workflow.addNode(releaseOldEIP);
        workflow.addNode(deleteARecord);
        workflow.addNode(allocateNewEIP);
        workflow.addNode(associateNewEIP);
        workflow.addNode(createARecord);
        workflow.addNode(delayBeforePTR);
        workflow.addNode(setPTR);
        workflow.addNode(collectResults);
        workflow.addNode(logInstance);
        workflow.addNode(groupByPrefix);
        workflow.addNode(loopGroups);
        workflow.addNode(buildSPF);
        workflow.addNode(setSPF);
        workflow.addNode(setDMARC);
        workflow.addNode(logGroup);
        workflow.addNode(successNotif);
        workflow.addNode(errorHandler);
        workflow.addNode(errorNotif);

        // Create connections - Main flow
        workflow.connect(config.getId(), "output", trigger.getId(), "input");
        workflow.connect(trigger.getId(), "output", getInstances.getId(), "input");
        workflow.connect(getInstances.getId(), "output", initResults.getId(), "input");
        workflow.connect(initResults.getId(), "output", loopInstances.getId(), "input");

        // Loop body connections (new order: Delete A Record first)
        workflow.connect(loopInstances.getId(), "item", deleteARecord.getId(), "input");
        workflow.connect(deleteARecord.getId(), "output", removePTR.getId(), "input");
        workflow.connect(removePTR.getId(), "output", verifyPTRRemoved.getId(), "input");
        workflow.connect(verifyPTRRemoved.getId(), "success", disassociateEIP.getId(), "input");
        workflow.connect(disassociateEIP.getId(), "output", releaseOldEIP.getId(), "input");
        workflow.connect(releaseOldEIP.getId(), "output", allocateNewEIP.getId(), "input");
        workflow.connect(allocateNewEIP.getId(), "output", associateNewEIP.getId(), "input");
        workflow.connect(associateNewEIP.getId(), "output", createARecord.getId(), "input");
        workflow.connect(createARecord.getId(), "output", delayBeforePTR.getId(), "input");
        workflow.connect(delayBeforePTR.getId(), "output", setPTR.getId(), "input");
        workflow.connect(setPTR.getId(), "output", collectResults.getId(), "input");
        workflow.connect(collectResults.getId(), "output", logInstance.getId(), "input");

        // After loop complete
        workflow.connect(loopInstances.getId(), "complete", groupByPrefix.getId(), "input");
        workflow.connect(groupByPrefix.getId(), "output", loopGroups.getId(), "input");

        // SPF/DMARC group loop
        workflow.connect(loopGroups.getId(), "item", buildSPF.getId(), "input");
        workflow.connect(buildSPF.getId(), "output", setSPF.getId(), "input");
        workflow.connect(setSPF.getId(), "output", setDMARC.getId(), "input");
        workflow.connect(setDMARC.getId(), "output", logGroup.getId(), "input");

        // Group loop complete
        workflow.connect(loopGroups.getId(), "complete", successNotif.getId(), "input");

        // Error handling connections
        workflow.connect(verifyPTRRemoved.getId(), "failure", errorNotif.getId(), "input");

        // Set manual trigger
        workflow.setTrigger(WorkflowTrigger.manual());

        return workflow;
    }

    /**
     * Workflow template descriptor.
     */
    public record WorkflowTemplate(
            String id,
            String name,
            String description,
            java.util.function.Supplier<Workflow> creator
    ) {}
}
