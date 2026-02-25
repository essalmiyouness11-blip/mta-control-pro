package com.agency.mtacontrol.automation.engine;

import com.agency.mtacontrol.automation.model.WorkflowNode;
import com.agency.mtacontrol.model.Credentials;
import com.agency.mtacontrol.security.VaultService;
import com.agency.mtacontrol.service.dns.DesecDnsService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Node executors for Desec DNS operations.
 * Handles A records, SPF, DMARC for Desec.io domains.
 */
public class DesecNodeExecutors {

    private static final Logger log = LoggerFactory.getLogger(DesecNodeExecutors.class);

    private final VaultService vaultService;

    public DesecNodeExecutors(VaultService vaultService) {
        this.vaultService = vaultService;
    }

    /**
     * Register all Desec node executors with the workflow executor.
     */
    public void registerExecutors(WorkflowExecutor executor) {
        executor.registerExecutor("desec_delete_a_record", new DeleteARecordExecutor());
        executor.registerExecutor("desec_create_a_record", new CreateARecordExecutor());
        executor.registerExecutor("desec_set_spf", new SetSpfExecutor());
        executor.registerExecutor("desec_set_dmarc", new SetDmarcExecutor());

        log.info("Registered {} Desec node executors", 4);
    }

    /**
     * Get Desec service from context or create from config.
     */
    private DesecDnsService getDesecService(ExecutionContext context, String domain) {
        // Try to get from workflow config
        String token = context.getVariable("desecToken", "").toString();

        if (token.isEmpty() || token.startsWith("{{")) {
            // Get from vault
            var vault = vaultService.getCurrentVault();
            if (vault != null) {
                // Use findDesecCredentials to get credentials for the domain
                Credentials.DesecCredentials desecCreds = vault.findDesecCredentials(domain);
                if (desecCreds != null) {
                    return new DesecDnsService(desecCreds);
                }
                // Try without domain filter if no match
                desecCreds = vault.findDesecCredentials(null);
                if (desecCreds != null) {
                    return new DesecDnsService(desecCreds);
                }
            }
        }

        // Create from explicit config
        return new DesecDnsService(token, domain);
    }

    /**
     * Resolve template variables like {{variable}}.
     */
    private String resolveValue(String value, ExecutionContext context) {
        if (value == null || value.isEmpty()) {
            return value;
        }
        
        String result = value;
        
        // Resolve {{variable}} patterns
        java.util.regex.Pattern pattern = java.util.regex.Pattern.compile("\\{\\{([^}]+)\\}\\}");
        java.util.regex.Matcher matcher = pattern.matcher(value);
        
        while (matcher.find()) {
            String varName = matcher.group(1);
            Object varValue = context.getVariable(varName, null);
            
            if (varValue == null) {
                // Check last output
                Map<String, Object> lastOutput = context.getLastOutput();
                if (lastOutput != null && lastOutput.containsKey(varName)) {
                    varValue = lastOutput.get(varName);
                }
            }
            
            if (varValue != null) {
                result = result.replace("{{" + varName + "}}", varValue.toString());
            }
        }
        
        return result;
    }

    // ==================== Delete A Record ====================

    private class DeleteARecordExecutor implements NodeExecutor<WorkflowNode> {
        @Override
        public NodeExecutionResult execute(WorkflowNode node, ExecutionContext context) {
            String domain = resolveValue(node.getConfigValue("domain", ""), context);
            String subname = resolveValue(node.getConfigValue("subname", ""), context);

            if (domain.isEmpty()) {
                return NodeExecutionResult.failure("Domain is required");
            }
            if (subname.isEmpty()) {
                return NodeExecutionResult.failure("Subdomain is required");
            }

            log.info("Executing: Desec Delete A Record - {}.{}", subname, domain);

            try {
                DesecDnsService desec = getDesecService(context, domain);
                boolean success = desec.deleteARecord(subname);

                if (success) {
                    Map<String, Object> output = new HashMap<>();
                    output.put("deleted", true);
                    output.put("domain", domain);
                    output.put("subname", subname);
                    output.put("fqdn", subname + "." + desec.getFullDomain());

                    log.info("Deleted A record: {}.{}", subname, desec.getFullDomain());
                    return NodeExecutionResult.success(
                            "Deleted A record: " + subname + "." + desec.getFullDomain(),
                            output
                    );
                } else {
                    return NodeExecutionResult.failure("Failed to delete A record");
                }
            } catch (Exception e) {
                log.error("Error deleting A record: {}.{}", subname, domain, e);
                return NodeExecutionResult.failure("Error deleting A record: " + e.getMessage());
            }
        }
    }

    // ==================== Create A Record ====================

    private class CreateARecordExecutor implements NodeExecutor<WorkflowNode> {
        @Override
        public NodeExecutionResult execute(WorkflowNode node, ExecutionContext context) {
            String domain = resolveValue(node.getConfigValue("domain", ""), context);
            String subname = resolveValue(node.getConfigValue("subname", ""), context);
            String ipAddress = resolveValue(node.getConfigValue("ipAddress", ""), context);
            int ttl = Integer.parseInt(node.getConfigValue("ttl", "3600").toString());

            if (domain.isEmpty()) {
                return NodeExecutionResult.failure("Domain is required");
            }
            if (subname.isEmpty()) {
                return NodeExecutionResult.failure("Subdomain is required");
            }
            if (ipAddress.isEmpty()) {
                return NodeExecutionResult.failure("IP address is required");
            }

            log.info("Executing: Desec Create A Record - {}.{} -> {}", subname, domain, ipAddress);

            try {
                DesecDnsService desec = getDesecService(context, domain);
                boolean success = desec.setARecord(subname, ipAddress, ttl);

                if (success) {
                    Map<String, Object> output = new HashMap<>();
                    output.put("created", true);
                    output.put("domain", domain);
                    output.put("subname", subname);
                    output.put("ipAddress", ipAddress);
                    output.put("fqdn", subname + "." + desec.getFullDomain());
                    output.put("ttl", ttl);

                    log.info("Created A record: {}.{} -> {}", subname, desec.getFullDomain(), ipAddress);
                    return NodeExecutionResult.success(
                            "Created A record: " + subname + "." + desec.getFullDomain() + " -> " + ipAddress,
                            output
                    );
                } else {
                    return NodeExecutionResult.failure("Failed to create A record");
                }
            } catch (Exception e) {
                log.error("Error creating A record: {}.{} -> {}", subname, domain, ipAddress, e);
                return NodeExecutionResult.failure("Error creating A record: " + e.getMessage());
            }
        }
    }

    // ==================== Set SPF Record ====================

    private class SetSpfExecutor implements NodeExecutor<WorkflowNode> {
        @Override
        public NodeExecutionResult execute(WorkflowNode node, ExecutionContext context) {
            String domain = resolveValue(node.getConfigValue("domain", ""), context);
            String subname = resolveValue(node.getConfigValue("subname", ""), context);
            String ipAddressesStr = resolveValue(node.getConfigValue("ipAddresses", ""), context);
            int ttl = Integer.parseInt(node.getConfigValue("ttl", "3600").toString());

            if (domain.isEmpty()) {
                return NodeExecutionResult.failure("Domain is required");
            }
            if (ipAddressesStr.isEmpty()) {
                return NodeExecutionResult.failure("IP addresses are required");
            }

            // Parse IP addresses (comma, newline, or space separated)
            List<String> ipAddresses = Arrays.stream(ipAddressesStr.split("[,\\s\\n]+"))
                    .map(String::trim)
                    .filter(s -> !s.isEmpty())
                    .collect(Collectors.toList());

            if (ipAddresses.isEmpty()) {
                return NodeExecutionResult.failure("No valid IP addresses provided");
            }

            log.info("Executing: Desec Set SPF - {}.{} with {} IPs", 
                    subname.isEmpty() ? "@" : subname, domain, ipAddresses.size());

            try {
                DesecDnsService desec = getDesecService(context, domain);
                
                // Build SPF record
                StringBuilder spf = new StringBuilder("v=spf1");
                for (String ip : ipAddresses) {
                    spf.append(" ip4:").append(ip);
                }
                spf.append(" -all");
                
                boolean success = desec.setTxtRecord(subname.isEmpty() ? "" : subname, spf.toString(), ttl);

                if (success) {
                    Map<String, Object> output = new HashMap<>();
                    output.put("created", true);
                    output.put("domain", domain);
                    output.put("subname", subname);
                    output.put("spfRecord", spf.toString());
                    output.put("ipCount", ipAddresses.size());
                    output.put("ipAddresses", ipAddresses);

                    log.info("Created SPF record: {} with {} IPs", 
                            (subname.isEmpty() ? "" : subname + ".") + desec.getFullDomain(),
                            ipAddresses.size());
                    return NodeExecutionResult.success(
                            "Created SPF record with " + ipAddresses.size() + " IPs",
                            output
                    );
                } else {
                    return NodeExecutionResult.failure("Failed to create SPF record");
                }
            } catch (Exception e) {
                log.error("Error creating SPF record for {}", domain, e);
                return NodeExecutionResult.failure("Error creating SPF record: " + e.getMessage());
            }
        }
    }

    // ==================== Set DMARC Record ====================

    private class SetDmarcExecutor implements NodeExecutor<WorkflowNode> {
        @Override
        public NodeExecutionResult execute(WorkflowNode node, ExecutionContext context) {
            String domain = resolveValue(node.getConfigValue("domain", ""), context);
            String policy = resolveValue(node.getConfigValue("policy", "none"), context);
            String email = resolveValue(node.getConfigValue("email", ""), context);
            int ttl = Integer.parseInt(node.getConfigValue("ttl", "3600").toString());

            if (domain.isEmpty()) {
                return NodeExecutionResult.failure("Domain is required");
            }
            if (email.isEmpty()) {
                return NodeExecutionResult.failure("Report email is required");
            }

            log.info("Executing: Desec Set DMARC - _dmarc.{} policy={}", domain, policy);

            try {
                DesecDnsService desec = getDesecService(context, domain);
                
                // Build DMARC record
                String dmarc = String.format("v=DMARC1; p=%s; rua=mailto:%s", policy, email);
                
                boolean success = desec.setTxtRecord("_dmarc", dmarc, ttl);

                if (success) {
                    Map<String, Object> output = new HashMap<>();
                    output.put("created", true);
                    output.put("domain", domain);
                    output.put("dmarcRecord", dmarc);
                    output.put("policy", policy);
                    output.put("email", email);

                    log.info("Created DMARC record: _dmarc.{}", desec.getFullDomain());
                    return NodeExecutionResult.success(
                            "Created DMARC record with policy: " + policy,
                            output
                    );
                } else {
                    return NodeExecutionResult.failure("Failed to create DMARC record");
                }
            } catch (Exception e) {
                log.error("Error creating DMARC record for {}", domain, e);
                return NodeExecutionResult.failure("Error creating DMARC record: " + e.getMessage());
            }
        }
    }
}
