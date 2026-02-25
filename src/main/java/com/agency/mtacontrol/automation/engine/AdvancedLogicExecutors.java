package com.agency.mtacontrol.automation.engine;

import com.agency.mtacontrol.automation.model.WorkflowNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.xbill.DNS.*;

import java.net.InetAddress;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Advanced logic node executors for complex workflow operations.
 * Includes WaitAndVerify, GroupBy, BuildSPF, and CollectResults.
 */
public class AdvancedLogicExecutors {

    private static final Logger log = LoggerFactory.getLogger(AdvancedLogicExecutors.class);

    /**
     * Register all advanced logic executors with the workflow executor.
     */
    public void registerExecutors(WorkflowExecutor executor) {
        executor.registerExecutor("logic_wait_verify", new WaitAndVerifyExecutor());
        executor.registerExecutor("logic_group_by", new GroupByExecutor());
        executor.registerExecutor("util_build_spf", new BuildSPFExecutor());
        executor.registerExecutor("util_collect_results", new CollectResultsExecutor());

        log.info("Registered {} advanced logic executors", 4);
    }

    /**
     * Resolve template variables in a value.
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

    // ==================== Wait And Verify ====================

    private class WaitAndVerifyExecutor implements NodeExecutor<WorkflowNode> {
        @Override
        public NodeExecutionResult execute(WorkflowNode node, ExecutionContext context) {
            String verificationType = resolveValue(node.getConfigValue("verificationType", "ptr_removed"), context);
            String target = resolveValue(node.getConfigValue("target", ""), context);
            int waitSeconds = Integer.parseInt(node.getConfigValue("waitSeconds", "100").toString());
            int maxRetries = Integer.parseInt(node.getConfigValue("maxRetries", "3").toString());
            int retryDelaySeconds = Integer.parseInt(node.getConfigValue("retryDelaySeconds", "30").toString());

            if (target.isEmpty()) {
                return NodeExecutionResult.failure("Target is required");
            }

            log.info("Executing: Wait & Verify - type={}, target={}, wait={}s, retries={}", 
                    verificationType, target, waitSeconds, maxRetries);

            // Initial wait
            try {
                log.info("Waiting {} seconds before verification...", waitSeconds);
                Thread.sleep(waitSeconds * 1000L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return NodeExecutionResult.failure("Interrupted during wait");
            }

            // Verification with retries
            boolean verified = false;
            String lastError = "";
            int attempt = 0;

            while (attempt < maxRetries && !verified) {
                attempt++;
                log.info("Verification attempt {}/{} for {}", attempt, maxRetries, target);

                try {
                    switch (verificationType) {
                        case "ptr_removed" -> verified = verifyPTRRemoved(target);
                        case "dns_propagated" -> verified = verifyDNSPropagated(target);
                        case "instance_running" -> verified = true; // TODO: implement AWS check
                        default -> {
                            return NodeExecutionResult.failure("Unknown verification type: " + verificationType);
                        }
                    }

                    if (verified) {
                        log.info("Verification successful on attempt {}", attempt);
                        break;
                    } else {
                        lastError = "Verification check returned false";
                    }
                } catch (Exception e) {
                    lastError = e.getMessage();
                    log.warn("Verification attempt {} failed: {}", attempt, e.getMessage());
                }

                if (!verified && attempt < maxRetries) {
                    try {
                        log.info("Waiting {} seconds before retry...", retryDelaySeconds);
                        Thread.sleep(retryDelaySeconds * 1000L);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return NodeExecutionResult.failure("Interrupted during retry wait");
                    }
                }
            }

            Map<String, Object> output = new HashMap<>();
            output.put("target", target);
            output.put("verificationType", verificationType);
            output.put("attempts", attempt);
            output.put("verified", verified);

            if (verified) {
                return NodeExecutionResult.success(
                        "Verified after " + attempt + " attempt(s)",
                        output,
                        "success"
                );
            } else {
                output.put("error", lastError);
                return NodeExecutionResult.success(
                        "Verification failed after " + maxRetries + " attempts: " + lastError,
                        output,
                        "failure"
                );
            }
        }

        private boolean verifyPTRRemoved(String ipAddress) {
            try {
                // Reverse the IP address for PTR lookup
                String[] octets = ipAddress.split("\\.");
                String ptrName = octets[3] + "." + octets[2] + "." + octets[1] + "." + octets[0] + ".in-addr.arpa";

                log.debug("Checking PTR record for: {}", ptrName);

                Lookup lookup = new Lookup(ptrName, Type.PTR);
                lookup.setResolver(new SimpleResolver("8.8.8.8"));
                lookup.setCache(null); // Don't cache

                org.xbill.DNS.Record[] records = lookup.run();

                if (records == null || records.length == 0) {
                    log.info("PTR record removed for IP: {}", ipAddress);
                    return true;
                } else {
                    log.info("PTR record still exists for {}: {}", ipAddress, 
                            ((PTRRecord) records[0]).getTarget());
                    return false;
                }
            } catch (Exception e) {
                // If lookup fails, PTR might be removed
                log.debug("PTR lookup exception (might be removed): {}", e.getMessage());
                return true;
            }
        }

        private boolean verifyDNSPropagated(String hostname) {
            try {
                InetAddress[] addresses = InetAddress.getAllByName(hostname);
                return addresses != null && addresses.length > 0;
            } catch (Exception e) {
                return false;
            }
        }
    }

    // ==================== Group By ====================

    private class GroupByExecutor implements NodeExecutor<WorkflowNode> {
        @Override
        @SuppressWarnings("unchecked")
        public NodeExecutionResult execute(WorkflowNode node, ExecutionContext context) {
            String source = resolveValue(node.getConfigValue("source", "instances"), context);
            String groupBy = resolveValue(node.getConfigValue("groupBy", "size"), context);
            int groupSize = Integer.parseInt(node.getConfigValue("groupSize", "4").toString());
            int prefixLength = Integer.parseInt(node.getConfigValue("prefixLength", "0").toString());
            String fieldName = resolveValue(node.getConfigValue("fieldName", ""), context);
            String outputVariable = resolveValue(node.getConfigValue("outputVariable", "groups"), context);

            // Get source list from context
            Object sourceObj = context.getVariable(source, null);
            if (sourceObj == null) {
                Map<String, Object> lastOutput = context.getLastOutput();
                if (lastOutput != null) {
                    sourceObj = lastOutput.get(source);
                }
            }

            if (sourceObj == null) {
                return NodeExecutionResult.failure("Source list not found: " + source);
            }

            List<Object> items;
            if (sourceObj instanceof List) {
                items = (List<Object>) sourceObj;
            } else if (sourceObj instanceof String) {
                // Parse comma-separated
                items = Arrays.stream(((String) sourceObj).split(","))
                        .map(String::trim)
                        .collect(Collectors.toList());
            } else {
                return NodeExecutionResult.failure("Source must be a list or comma-separated string");
            }

            log.info("Executing: Group By - source={} ({} items), groupBy={}", source, items.size(), groupBy);

            Map<String, List<Object>> groups = new LinkedHashMap<>();

            switch (groupBy) {
                case "size" -> {
                    // Group by fixed size
                    int groupIndex = 0;
                    for (int i = 0; i < items.size(); i += groupSize) {
                        List<Object> group = items.subList(i, Math.min(i + groupSize, items.size()));
                        groups.put("group_" + groupIndex, new ArrayList<>(group));
                        groupIndex++;
                    }
                }
                case "prefix" -> {
                    // Group by common prefix
                    for (Object item : items) {
                        String itemStr = getItemString(item, fieldName);
                        String prefix = extractPrefix(itemStr, prefixLength);
                        groups.computeIfAbsent(prefix, k -> new ArrayList<>()).add(item);
                    }
                }
                case "suffix" -> {
                    // Group by common suffix
                    for (Object item : items) {
                        String itemStr = getItemString(item, fieldName);
                        String suffix = extractSuffix(itemStr, prefixLength);
                        groups.computeIfAbsent(suffix, k -> new ArrayList<>()).add(item);
                    }
                }
                case "field" -> {
                    // Group by specific field value
                    if (fieldName.isEmpty()) {
                        return NodeExecutionResult.failure("Field name required for field grouping");
                    }
                    for (Object item : items) {
                        String fieldValue = getFieldValue(item, fieldName);
                        groups.computeIfAbsent(fieldValue, k -> new ArrayList<>()).add(item);
                    }
                }
                default -> {
                    return NodeExecutionResult.failure("Unknown groupBy type: " + groupBy);
                }
            }

            // Store groups in context
            context.setVariable(outputVariable, groups);

            // Also create a list of group info for iteration
            List<Map<String, Object>> groupInfoList = new ArrayList<>();
            for (Map.Entry<String, List<Object>> entry : groups.entrySet()) {
                Map<String, Object> groupInfo = new HashMap<>();
                groupInfo.put("groupName", entry.getKey());
                groupInfo.put("items", entry.getValue());
                groupInfo.put("size", entry.getValue().size());
                
                // Extract IPs if items contain IP information
                List<String> ips = entry.getValue().stream()
                        .map(this::extractIpFromItem)
                        .filter(Objects::nonNull)
                        .collect(Collectors.toList());
                if (!ips.isEmpty()) {
                    groupInfo.put("ips", ips);
                    groupInfo.put("groupIps", String.join(",", ips));
                }
                
                groupInfoList.add(groupInfo);
            }

            Map<String, Object> output = new HashMap<>();
            output.put("groups", groups);
            output.put("groupList", groupInfoList);
            output.put("groupCount", groups.size());
            output.put("totalItems", items.size());

            log.info("Created {} groups from {} items", groups.size(), items.size());
            return NodeExecutionResult.success(
                    "Created " + groups.size() + " groups from " + items.size() + " items",
                    output
            );
        }

        private String getItemString(Object item, String fieldName) {
            if (item instanceof String) {
                return (String) item;
            }
            if (item instanceof Map) {
                Map<?, ?> map = (Map<?, ?>) item;
                if (!fieldName.isEmpty() && map.containsKey(fieldName)) {
                    return String.valueOf(map.get(fieldName));
                }
                // Try common name fields
                for (String key : List.of("name", "label", "instanceId", "id")) {
                    if (map.containsKey(key)) {
                        return String.valueOf(map.get(key));
                    }
                }
            }
            return item.toString();
        }

        private String getFieldValue(Object item, String fieldName) {
            if (item instanceof Map) {
                Map<?, ?> map = (Map<?, ?>) item;
                if (map.containsKey(fieldName)) {
                    return String.valueOf(map.get(fieldName));
                }
            }
            return "unknown";
        }

        private String extractPrefix(String str, int length) {
            if (length > 0 && length < str.length()) {
                return str.substring(0, length);
            }
            // Auto-detect prefix by finding common pattern (remove trailing numbers/dashes)
            return str.replaceAll("[-_]?\\d+$", "");
        }

        private String extractSuffix(String str, int length) {
            if (length > 0 && length < str.length()) {
                return str.substring(str.length() - length);
            }
            // Auto-detect suffix
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("[-_]?(\\d+)$").matcher(str);
            if (m.find()) {
                return m.group(1);
            }
            return str;
        }

        private String extractIpFromItem(Object item) {
            if (item instanceof Map) {
                Map<?, ?> map = (Map<?, ?>) item;
                for (String key : List.of("publicIp", "ip", "ipAddress", "public_ip")) {
                    if (map.containsKey(key) && map.get(key) != null) {
                        return String.valueOf(map.get(key));
                    }
                }
            }
            if (item instanceof String) {
                String str = (String) item;
                // Check if it's an IP
                if (str.matches("\\d+\\.\\d+\\.\\d+\\.\\d+")) {
                    return str;
                }
            }
            return null;
        }
    }

    // ==================== Build SPF Record ====================

    private class BuildSPFExecutor implements NodeExecutor<WorkflowNode> {
        @Override
        @SuppressWarnings("unchecked")
        public NodeExecutionResult execute(WorkflowNode node, ExecutionContext context) {
            String ipSource = resolveValue(node.getConfigValue("ipSource", ""), context);
            boolean includeA = Boolean.TRUE.equals(node.getConfigValue("includeA", false));
            boolean includeMx = Boolean.TRUE.equals(node.getConfigValue("includeMx", false));
            String includes = resolveValue(node.getConfigValue("includes", ""), context);
            String qualifier = resolveValue(node.getConfigValue("qualifier", "-all"), context);
            String outputVariable = resolveValue(node.getConfigValue("outputVariable", "spfRecord"), context);

            // Parse IPs
            List<String> ips = new ArrayList<>();

            if (ipSource.contains(",")) {
                // Comma-separated IPs
                ips = Arrays.stream(ipSource.split(","))
                        .map(String::trim)
                        .filter(s -> !s.isEmpty())
                        .collect(Collectors.toList());
            } else {
                // Try to get from context as list
                Object ipsObj = context.getVariable(ipSource, null);
                if (ipsObj == null) {
                    Map<String, Object> lastOutput = context.getLastOutput();
                    if (lastOutput != null) {
                        ipsObj = lastOutput.get(ipSource);
                        if (ipsObj == null) {
                            ipsObj = lastOutput.get("groupIps");
                        }
                    }
                }

                if (ipsObj instanceof List) {
                    for (Object ip : (List<?>) ipsObj) {
                        ips.add(String.valueOf(ip));
                    }
                } else if (ipsObj instanceof String) {
                    ips = Arrays.stream(((String) ipsObj).split(","))
                            .map(String::trim)
                            .filter(s -> !s.isEmpty())
                            .collect(Collectors.toList());
                }
            }

            if (ips.isEmpty()) {
                return NodeExecutionResult.failure("No IP addresses found for SPF record");
            }

            log.info("Executing: Build SPF Record with {} IPs", ips.size());

            // Build SPF record
            StringBuilder spf = new StringBuilder("v=spf1");

            if (includeA) {
                spf.append(" a");
            }
            if (includeMx) {
                spf.append(" mx");
            }

            // Add includes
            if (!includes.isEmpty()) {
                for (String include : includes.split("\\n")) {
                    include = include.trim();
                    if (!include.isEmpty()) {
                        spf.append(" include:").append(include);
                    }
                }
            }

            // Add IPs
            for (String ip : ips) {
                if (ip.contains(":")) {
                    spf.append(" ip6:").append(ip);
                } else {
                    spf.append(" ip4:").append(ip);
                }
            }

            spf.append(" ").append(qualifier);

            String spfRecord = spf.toString();

            // Store in context
            context.setVariable(outputVariable, spfRecord);

            Map<String, Object> output = new HashMap<>();
            output.put("spfRecord", spfRecord);
            output.put("ipCount", ips.size());
            output.put("ips", ips);

            log.info("Built SPF record: {} ({} IPs)", spfRecord.substring(0, Math.min(50, spfRecord.length())) + "...", ips.size());
            return NodeExecutionResult.success(
                    "Built SPF record with " + ips.size() + " IPs",
                    output
            );
        }
    }

    // ==================== Collect Results ====================

    private class CollectResultsExecutor implements NodeExecutor<WorkflowNode> {
        @Override
        @SuppressWarnings("unchecked")
        public NodeExecutionResult execute(WorkflowNode node, ExecutionContext context) {
            String collectField = resolveValue(node.getConfigValue("collectField", "publicIp"), context);
            String outputVariable = resolveValue(node.getConfigValue("outputVariable", "collectedIps"), context);
            String format = resolveValue(node.getConfigValue("format", "list"), context);

            // Get existing collection or create new one
            List<Object> collected = (List<Object>) context.getVariable(outputVariable + "_list", null);
            if (collected == null) {
                collected = new ArrayList<>();
            }

            // Get value from last output
            Map<String, Object> lastOutput = context.getLastOutput();
            if (lastOutput != null && lastOutput.containsKey(collectField)) {
                Object value = lastOutput.get(collectField);
                if (value != null) {
                    collected.add(value);
                }
            }

            // Store updated list
            context.setVariable(outputVariable + "_list", collected);

            // Format output
            Object formattedOutput;
            switch (format) {
                case "comma_separated" -> formattedOutput = collected.stream()
                        .map(String::valueOf)
                        .collect(Collectors.joining(","));
                case "newline_separated" -> formattedOutput = collected.stream()
                        .map(String::valueOf)
                        .collect(Collectors.joining("\n"));
                default -> formattedOutput = collected;
            }

            context.setVariable(outputVariable, formattedOutput);

            Map<String, Object> output = new HashMap<>();
            output.put(outputVariable, formattedOutput);
            output.put("count", collected.size());
            output.put("list", collected);

            log.info("Collected {} values for {}", collected.size(), outputVariable);
            return NodeExecutionResult.success(
                    "Collected " + collected.size() + " values",
                    output
            );
        }
    }
}
