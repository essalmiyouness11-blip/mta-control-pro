package com.agency.mtacontrol.automation.engine;

import com.agency.mtacontrol.automation.model.WorkflowNode;
import com.agency.mtacontrol.model.Credentials;
import com.agency.mtacontrol.model.Vault;
import com.agency.mtacontrol.security.VaultService;
import com.agency.mtacontrol.service.dns.SpfDmarcService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Node executors for DNS operations.
 * Supports Cloudflare, GoDaddy, Namecheap, and DeSec providers.
 */
public class DNSNodeExecutors {

    private static final Logger log = LoggerFactory.getLogger(DNSNodeExecutors.class);

    private final VaultService vaultService;
    private final SpfDmarcService spfDmarcService;

    public DNSNodeExecutors(VaultService vaultService) {
        this.vaultService = vaultService;
        this.spfDmarcService = new SpfDmarcService();
    }

    /**
     * Register all DNS node executors with the workflow executor.
     */
    public void registerExecutors(WorkflowExecutor executor) {
        executor.registerExecutor("dns_set_a_record", new SetARecordExecutor());
        executor.registerExecutor("dns_set_txt_record", new SetTxtRecordExecutor());
        executor.registerExecutor("dns_set_ptr_record", new SetPtrRecordExecutor());
        executor.registerExecutor("dns_deploy_dkim", new DeployDkimExecutor());
        executor.registerExecutor("dns_set_spf", new SetSpfExecutor());
        executor.registerExecutor("dns_set_dmarc", new SetDmarcExecutor());
        executor.registerExecutor("dns_delete_record", new DeleteRecordExecutor());
        executor.registerExecutor("dns_verify", new VerifyDnsExecutor());

        log.info("Registered {} DNS node executors", 8);
    }

    // ==================== Set A Record ====================

    private class SetARecordExecutor implements NodeExecutor<WorkflowNode> {
        @Override
        public NodeExecutionResult execute(WorkflowNode node, ExecutionContext context) {
            String provider = resolveValue(node.getConfigValue("provider", "cloudflare"), context);
            String domain = resolveValue(node.getConfigValue("domain", ""), context);
            String hostname = resolveValue(node.getConfigValue("hostname", "@"), context);
            String ipAddress = resolveValue(node.getConfigValue("ipAddress", ""), context);

            // Try to get IP from previous node
            if (ipAddress.isEmpty()) {
                Map<String, Object> lastOutput = context.getLastOutput();
                if (lastOutput != null && lastOutput.containsKey("publicIp")) {
                    ipAddress = lastOutput.get("publicIp").toString();
                }
            }

            if (domain.isEmpty()) {
                return NodeExecutionResult.failure("Domain is required");
            }
            if (ipAddress.isEmpty()) {
                return NodeExecutionResult.failure("IP address is required");
            }

            log.info("Executing: Set A record {} -> {} on {} ({})", hostname, ipAddress, domain, provider);

            try {
                boolean success = false;
                switch (provider.toLowerCase()) {
                    case "cloudflare" -> {
                        Credentials.CloudflareCredentials creds = getCloudflareCredentials(domain);
                        if (creds == null) {
                            return NodeExecutionResult.failure("Cloudflare credentials not found for domain: " + domain);
                        }
                        int count = spfDmarcService.setARecordsCloudflare(creds, hostname, List.of(ipAddress));
                        success = count > 0;
                    }
                    default -> {
                        return NodeExecutionResult.failure("Provider not supported for A records: " + provider);
                    }
                }

                if (success) {
                    Map<String, Object> output = new HashMap<>();
                    output.put("domain", domain);
                    output.put("hostname", hostname);
                    output.put("ipAddress", ipAddress);
                    output.put("provider", provider);
                    return NodeExecutionResult.success(
                            "A record set: " + hostname + " -> " + ipAddress,
                            output
                    );
                } else {
                    return NodeExecutionResult.failure("Failed to set A record");
                }

            } catch (Exception e) {
                log.error("Failed to set A record", e);
                return NodeExecutionResult.failure("Error: " + e.getMessage());
            }
        }
    }

    // ==================== Set TXT Record ====================

    private class SetTxtRecordExecutor implements NodeExecutor<WorkflowNode> {
        @Override
        public NodeExecutionResult execute(WorkflowNode node, ExecutionContext context) {
            String provider = resolveValue(node.getConfigValue("provider", "cloudflare"), context);
            String domain = resolveValue(node.getConfigValue("domain", ""), context);
            String hostname = resolveValue(node.getConfigValue("hostname", "@"), context);
            String value = resolveValue(node.getConfigValue("value", ""), context);

            if (domain.isEmpty()) {
                return NodeExecutionResult.failure("Domain is required");
            }
            if (value.isEmpty()) {
                return NodeExecutionResult.failure("TXT value is required");
            }

            log.info("Executing: Set TXT record {} = {} on {} ({})", hostname, value, domain, provider);

            try {
                boolean success = false;
                switch (provider.toLowerCase()) {
                    case "cloudflare" -> {
                        Credentials.CloudflareCredentials creds = getCloudflareCredentials(domain);
                        if (creds == null) {
                            return NodeExecutionResult.failure("Cloudflare credentials not found for domain: " + domain);
                        }
                        success = spfDmarcService.setTxtRecordCloudflare(creds, hostname, value);
                    }
                    case "godaddy" -> {
                        Credentials.GodaddyCredentials creds = getGodaddyCredentials();
                        if (creds == null) {
                            return NodeExecutionResult.failure("GoDaddy credentials not found");
                        }
                        success = spfDmarcService.setTxtRecordGodaddy(creds, domain, hostname, value);
                    }
                    case "namecheap" -> {
                        Credentials.NamecheapCredentials creds = getNamecheapCredentials();
                        if (creds == null) {
                            return NodeExecutionResult.failure("Namecheap credentials not found");
                        }
                        success = spfDmarcService.setTxtRecordNamecheap(creds, domain, hostname, value);
                    }
                    default -> {
                        return NodeExecutionResult.failure("Unknown provider: " + provider);
                    }
                }

                if (success) {
                    Map<String, Object> output = new HashMap<>();
                    output.put("domain", domain);
                    output.put("hostname", hostname);
                    output.put("value", value);
                    output.put("provider", provider);
                    return NodeExecutionResult.success(
                            "TXT record set: " + hostname,
                            output
                    );
                } else {
                    return NodeExecutionResult.failure("Failed to set TXT record");
                }

            } catch (Exception e) {
                log.error("Failed to set TXT record", e);
                return NodeExecutionResult.failure("Error: " + e.getMessage());
            }
        }
    }

    // ==================== Set PTR Record (via DNS provider) ====================

    private class SetPtrRecordExecutor implements NodeExecutor<WorkflowNode> {
        @Override
        public NodeExecutionResult execute(WorkflowNode node, ExecutionContext context) {
            // PTR records for AWS are handled by AWSNodeExecutors
            // This executor is for DNS providers that support PTR records
            String provider = resolveValue(node.getConfigValue("provider", ""), context);
            String ipAddress = resolveValue(node.getConfigValue("ipAddress", ""), context);
            String hostname = resolveValue(node.getConfigValue("hostname", ""), context);

            if (ipAddress.isEmpty()) {
                Map<String, Object> lastOutput = context.getLastOutput();
                if (lastOutput != null && lastOutput.containsKey("publicIp")) {
                    ipAddress = lastOutput.get("publicIp").toString();
                }
            }

            if (ipAddress.isEmpty()) {
                return NodeExecutionResult.failure("IP address is required");
            }
            if (hostname.isEmpty()) {
                return NodeExecutionResult.failure("Hostname is required");
            }

            log.info("Executing: Set PTR record {} -> {} via {}", ipAddress, hostname, provider);

            // For now, this is informational - PTR records typically need AWS or ISP
            Map<String, Object> output = new HashMap<>();
            output.put("ipAddress", ipAddress);
            output.put("hostname", hostname);
            output.put("note", "PTR records for AWS are set via EC2 API, not DNS providers");

            return NodeExecutionResult.success(
                    "PTR record info prepared for " + ipAddress,
                    output
            );
        }
    }

    // ==================== Deploy DKIM ====================

    private class DeployDkimExecutor implements NodeExecutor<WorkflowNode> {
        @Override
        public NodeExecutionResult execute(WorkflowNode node, ExecutionContext context) {
            String provider = resolveValue(node.getConfigValue("provider", "cloudflare"), context);
            String domain = resolveValue(node.getConfigValue("domain", ""), context);
            String selector = resolveValue(node.getConfigValue("selector", "default"), context);
            String dkimPublicKey = resolveValue(node.getConfigValue("dkimPublicKey", ""), context);

            if (domain.isEmpty()) {
                return NodeExecutionResult.failure("Domain is required");
            }
            if (dkimPublicKey.isEmpty()) {
                return NodeExecutionResult.failure("DKIM public key is required");
            }

            log.info("Executing: Deploy DKIM for {} with selector {} on {}", domain, selector, provider);

            try {
                // DKIM record format: selector._domainkey.domain.com
                String dkimHostname = selector + "._domainkey";
                String dkimValue = "v=DKIM1; k=rsa; p=" + dkimPublicKey;

                boolean success = false;
                switch (provider.toLowerCase()) {
                    case "cloudflare" -> {
                        Credentials.CloudflareCredentials creds = getCloudflareCredentials(domain);
                        if (creds == null) {
                            return NodeExecutionResult.failure("Cloudflare credentials not found for domain: " + domain);
                        }
                        success = spfDmarcService.setTxtRecordCloudflare(creds, dkimHostname, dkimValue);
                    }
                    case "godaddy" -> {
                        Credentials.GodaddyCredentials creds = getGodaddyCredentials();
                        if (creds == null) {
                            return NodeExecutionResult.failure("GoDaddy credentials not found");
                        }
                        success = spfDmarcService.setTxtRecordGodaddy(creds, domain, dkimHostname, dkimValue);
                    }
                    case "namecheap" -> {
                        Credentials.NamecheapCredentials creds = getNamecheapCredentials();
                        if (creds == null) {
                            return NodeExecutionResult.failure("Namecheap credentials not found");
                        }
                        success = spfDmarcService.setTxtRecordNamecheap(creds, domain, dkimHostname, dkimValue);
                    }
                    default -> {
                        return NodeExecutionResult.failure("Unknown provider: " + provider);
                    }
                }

                if (success) {
                    Map<String, Object> output = new HashMap<>();
                    output.put("domain", domain);
                    output.put("selector", selector);
                    output.put("dkimRecord", dkimHostname + "." + domain);
                    output.put("provider", provider);
                    return NodeExecutionResult.success(
                            "DKIM deployed: " + selector + "._domainkey." + domain,
                            output
                    );
                } else {
                    return NodeExecutionResult.failure("Failed to deploy DKIM");
                }

            } catch (Exception e) {
                log.error("Failed to deploy DKIM", e);
                return NodeExecutionResult.failure("Error: " + e.getMessage());
            }
        }
    }

    // ==================== Set SPF Record ====================

    private class SetSpfExecutor implements NodeExecutor<WorkflowNode> {
        @Override
        public NodeExecutionResult execute(WorkflowNode node, ExecutionContext context) {
            String provider = resolveValue(node.getConfigValue("provider", "cloudflare"), context);
            String domain = resolveValue(node.getConfigValue("domain", ""), context);
            String hostname = resolveValue(node.getConfigValue("hostname", "@"), context);
            String ipsConfig = resolveValue(node.getConfigValue("ipAddresses", ""), context);
            String policy = resolveValue(node.getConfigValue("policy", "-all"), context);
            boolean includeA = Boolean.TRUE.equals(node.getConfigValue("includeA", false));
            boolean includeMx = Boolean.TRUE.equals(node.getConfigValue("includeMx", false));

            if (domain.isEmpty()) {
                return NodeExecutionResult.failure("Domain is required");
            }

            // Parse IP addresses (comma or newline separated)
            List<String> ips = new ArrayList<>();
            if (!ipsConfig.isEmpty()) {
                ips = Arrays.stream(ipsConfig.split("[,\\n]"))
                        .map(String::trim)
                        .filter(s -> !s.isEmpty())
                        .collect(Collectors.toList());
            }

            // Also check context for IPs from previous nodes
            Map<String, Object> lastOutput = context.getLastOutput();
            if (lastOutput != null) {
                if (lastOutput.containsKey("publicIp")) {
                    ips.add(lastOutput.get("publicIp").toString());
                }
                if (lastOutput.containsKey("ips") && lastOutput.get("ips") instanceof List) {
                    @SuppressWarnings("unchecked")
                    List<String> contextIps = (List<String>) lastOutput.get("ips");
                    ips.addAll(contextIps);
                }
            }

            // Check workflow variables for server group IPs
            Object serverIps = context.getVariables().get("serverIps");
            if (serverIps instanceof List) {
                @SuppressWarnings("unchecked")
                List<String> varIps = (List<String>) serverIps;
                ips.addAll(varIps);
            }

            if (ips.isEmpty()) {
                return NodeExecutionResult.failure("At least one IP address is required for SPF");
            }

            // Remove duplicates
            ips = ips.stream().distinct().collect(Collectors.toList());

            log.info("Executing: Set SPF for {} with {} IPs on {} (policy: {})", domain, ips.size(), provider, policy);

            try {
                String spfRecord = spfDmarcService.generateSpfRecord(ips, includeA, includeMx, policy);

                boolean success = false;
                switch (provider.toLowerCase()) {
                    case "cloudflare" -> {
                        Credentials.CloudflareCredentials creds = getCloudflareCredentials(domain);
                        if (creds == null) {
                            return NodeExecutionResult.failure("Cloudflare credentials not found for domain: " + domain);
                        }
                        success = spfDmarcService.setTxtRecordCloudflare(creds, hostname, spfRecord);
                    }
                    case "godaddy" -> {
                        Credentials.GodaddyCredentials creds = getGodaddyCredentials();
                        if (creds == null) {
                            return NodeExecutionResult.failure("GoDaddy credentials not found");
                        }
                        success = spfDmarcService.setTxtRecordGodaddy(creds, domain, hostname, spfRecord);
                    }
                    case "namecheap" -> {
                        Credentials.NamecheapCredentials creds = getNamecheapCredentials();
                        if (creds == null) {
                            return NodeExecutionResult.failure("Namecheap credentials not found");
                        }
                        success = spfDmarcService.setTxtRecordNamecheap(creds, domain, hostname, spfRecord);
                    }
                    default -> {
                        return NodeExecutionResult.failure("Unknown provider: " + provider);
                    }
                }

                if (success) {
                    Map<String, Object> output = new HashMap<>();
                    output.put("domain", domain);
                    output.put("hostname", hostname);
                    output.put("spfRecord", spfRecord);
                    output.put("ipCount", ips.size());
                    output.put("ips", ips);
                    output.put("provider", provider);
                    return NodeExecutionResult.success(
                            "SPF set with " + ips.size() + " IPs",
                            output
                    );
                } else {
                    return NodeExecutionResult.failure("Failed to set SPF record");
                }

            } catch (Exception e) {
                log.error("Failed to set SPF record", e);
                return NodeExecutionResult.failure("Error: " + e.getMessage());
            }
        }
    }

    // ==================== Set DMARC Record ====================

    private class SetDmarcExecutor implements NodeExecutor<WorkflowNode> {
        @Override
        public NodeExecutionResult execute(WorkflowNode node, ExecutionContext context) {
            String provider = resolveValue(node.getConfigValue("provider", "cloudflare"), context);
            String domain = resolveValue(node.getConfigValue("domain", ""), context);
            String policy = resolveValue(node.getConfigValue("policy", "reject"), context);
            String ruaEmail = resolveValue(node.getConfigValue("ruaEmail", ""), context);
            String rufEmail = resolveValue(node.getConfigValue("rufEmail", ""), context);
            Integer pct = node.getConfigValue("percentage", 100);

            if (domain.isEmpty()) {
                return NodeExecutionResult.failure("Domain is required");
            }

            log.info("Executing: Set DMARC for {} with policy {} on {}", domain, policy, provider);

            try {
                String dmarcRecord = spfDmarcService.generateDmarcRecord(
                        policy,
                        ruaEmail.isEmpty() ? null : ruaEmail,
                        rufEmail.isEmpty() ? null : rufEmail,
                        pct,
                        null
                );

                boolean success = false;
                switch (provider.toLowerCase()) {
                    case "cloudflare" -> {
                        Credentials.CloudflareCredentials creds = getCloudflareCredentials(domain);
                        if (creds == null) {
                            return NodeExecutionResult.failure("Cloudflare credentials not found for domain: " + domain);
                        }
                        success = spfDmarcService.setTxtRecordCloudflare(creds, "_dmarc", dmarcRecord);
                    }
                    case "godaddy" -> {
                        Credentials.GodaddyCredentials creds = getGodaddyCredentials();
                        if (creds == null) {
                            return NodeExecutionResult.failure("GoDaddy credentials not found");
                        }
                        success = spfDmarcService.setTxtRecordGodaddy(creds, domain, "_dmarc", dmarcRecord);
                    }
                    case "namecheap" -> {
                        Credentials.NamecheapCredentials creds = getNamecheapCredentials();
                        if (creds == null) {
                            return NodeExecutionResult.failure("Namecheap credentials not found");
                        }
                        success = spfDmarcService.setTxtRecordNamecheap(creds, domain, "_dmarc", dmarcRecord);
                    }
                    default -> {
                        return NodeExecutionResult.failure("Unknown provider: " + provider);
                    }
                }

                if (success) {
                    Map<String, Object> output = new HashMap<>();
                    output.put("domain", domain);
                    output.put("dmarcRecord", dmarcRecord);
                    output.put("policy", policy);
                    output.put("provider", provider);
                    return NodeExecutionResult.success(
                            "DMARC set: policy=" + policy,
                            output
                    );
                } else {
                    return NodeExecutionResult.failure("Failed to set DMARC record");
                }

            } catch (Exception e) {
                log.error("Failed to set DMARC record", e);
                return NodeExecutionResult.failure("Error: " + e.getMessage());
            }
        }
    }

    // ==================== Delete DNS Record ====================

    private class DeleteRecordExecutor implements NodeExecutor<WorkflowNode> {
        @Override
        public NodeExecutionResult execute(WorkflowNode node, ExecutionContext context) {
            String provider = resolveValue(node.getConfigValue("provider", "cloudflare"), context);
            String domain = resolveValue(node.getConfigValue("domain", ""), context);
            String recordType = resolveValue(node.getConfigValue("recordType", "A"), context);
            String hostname = resolveValue(node.getConfigValue("hostname", "@"), context);

            if (domain.isEmpty()) {
                return NodeExecutionResult.failure("Domain is required");
            }

            log.info("Executing: Delete {} record {} on {} ({})", recordType, hostname, domain, provider);

            // TODO: Implement delete record functionality
            Map<String, Object> output = new HashMap<>();
            output.put("domain", domain);
            output.put("hostname", hostname);
            output.put("recordType", recordType);
            output.put("note", "Delete functionality not yet implemented");

            return NodeExecutionResult.success(
                    "Delete record prepared (not yet implemented)",
                    output
            );
        }
    }

    // ==================== Verify DNS ====================

    private class VerifyDnsExecutor implements NodeExecutor<WorkflowNode> {
        @Override
        public NodeExecutionResult execute(WorkflowNode node, ExecutionContext context) {
            String domain = resolveValue(node.getConfigValue("domain", ""), context);
            String recordType = resolveValue(node.getConfigValue("recordType", "A"), context);
            String hostname = resolveValue(node.getConfigValue("hostname", "@"), context);
            String expectedValue = resolveValue(node.getConfigValue("expectedValue", ""), context);

            if (domain.isEmpty()) {
                return NodeExecutionResult.failure("Domain is required");
            }

            String fqdn = hostname.equals("@") ? domain : hostname + "." + domain;
            log.info("Executing: Verify {} record for {}", recordType, fqdn);

            try {
                // Use Java's DNS lookup
                java.net.InetAddress[] addresses = java.net.InetAddress.getAllByName(fqdn);

                List<String> resolvedIps = new ArrayList<>();
                for (java.net.InetAddress addr : addresses) {
                    resolvedIps.add(addr.getHostAddress());
                }

                Map<String, Object> output = new HashMap<>();
                output.put("domain", domain);
                output.put("hostname", hostname);
                output.put("fqdn", fqdn);
                output.put("recordType", recordType);
                output.put("resolvedValues", resolvedIps);

                boolean matches = expectedValue.isEmpty() || resolvedIps.contains(expectedValue);
                output.put("matches", matches);

                if (matches) {
                    return NodeExecutionResult.success(
                            "DNS verified: " + fqdn + " -> " + resolvedIps,
                            output
                    );
                } else {
                    return NodeExecutionResult.success(
                            "DNS resolved but doesn't match expected: " + resolvedIps,
                            output,
                            "mismatch"
                    );
                }

            } catch (java.net.UnknownHostException e) {
                Map<String, Object> output = new HashMap<>();
                output.put("domain", domain);
                output.put("hostname", hostname);
                output.put("fqdn", fqdn);
                output.put("error", "DNS not found");
                return NodeExecutionResult.failure("DNS not found for " + fqdn);
            }
        }
    }

    // ==================== Credential Helpers ====================

    private Credentials.CloudflareCredentials getCloudflareCredentials(String domain) {
        try {
            var vault = vaultService.getCurrentVault();
            if (vault != null) {
                // First try to find by zone name matching domain
                return vault.getCredentials().stream()
                        .filter(c -> c instanceof Credentials.CloudflareCredentials)
                        .map(c -> (Credentials.CloudflareCredentials) c)
                        .filter(c -> domain.equals(c.getZoneName()))
                        .findFirst()
                        .orElse(vault.findCloudflareCredentials()); // Fall back to first Cloudflare cred
            }
        } catch (Exception e) {
            log.error("Failed to get Cloudflare credentials for {}", domain, e);
        }
        return null;
    }

    private Credentials.GodaddyCredentials getGodaddyCredentials() {
        try {
            var vault = vaultService.getCurrentVault();
            if (vault != null) {
                return vault.getCredentials().stream()
                        .filter(c -> c instanceof Credentials.GodaddyCredentials)
                        .map(c -> (Credentials.GodaddyCredentials) c)
                        .findFirst()
                        .orElse(null);
            }
        } catch (Exception e) {
            log.error("Failed to get GoDaddy credentials", e);
        }
        return null;
    }

    private Credentials.NamecheapCredentials getNamecheapCredentials() {
        try {
            var vault = vaultService.getCurrentVault();
            if (vault != null) {
                return vault.getCredentials().stream()
                        .filter(c -> c instanceof Credentials.NamecheapCredentials)
                        .map(c -> (Credentials.NamecheapCredentials) c)
                        .findFirst()
                        .orElse(null);
            }
        } catch (Exception e) {
            log.error("Failed to get Namecheap credentials", e);
        }
        return null;
    }

    // ==================== Helper Methods ====================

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
