package com.agency.mtacontrol.service;

import com.agency.mtacontrol.model.IpAllocation;
import com.agency.mtacontrol.model.Server;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Utility for smart auto-grouping of servers and IPs by name patterns.
 * Detects common name prefixes (e.g., NEXT1, NEXT2 → "NEXT" group).
 */
public final class GroupingUtils {
    private GroupingUtils() {}

    // Pattern: base name + optional separator + trailing digits
    private static final Pattern NAME_PATTERN = Pattern.compile("^(.+?)[-_.]?(\\d+)$");

    /**
     * Extract the base name from an instance/server name by stripping trailing digits.
     * Examples: "NEXT1" → "NEXT", "REST4" → "REST", "my-server-03" → "my-server"
     */
    public static String extractBaseName(String name) {
        if (name == null || name.isEmpty()) return "Ungrouped";
        Matcher m = NAME_PATTERN.matcher(name.trim());
        if (m.matches()) {
            return m.group(1);
        }
        return name.trim(); // No trailing digits — use full name
    }

    /**
     * Group servers by name pattern (smart auto-group).
     * Returns a map of baseName → list of servers.
     */
    public static Map<String, List<Server>> groupServersByName(List<Server> servers) {
        if (servers == null || servers.isEmpty()) return Collections.emptyMap();

        // Use LinkedHashMap to preserve insertion order
        Map<String, List<Server>> groups = new LinkedHashMap<>();

        for (Server server : servers) {
            String baseName = extractBaseName(server.getDisplayName());
            groups.computeIfAbsent(baseName, k -> new ArrayList<>()).add(server);
        }

        return groups;
    }

    /**
     * Group IP allocations by their attached instance's base name.
     */
    public static Map<String, List<IpAllocation>> groupIpsByInstanceName(List<IpAllocation> ips) {
        if (ips == null || ips.isEmpty()) return Collections.emptyMap();

        Map<String, List<IpAllocation>> groups = new LinkedHashMap<>();

        for (IpAllocation ip : ips) {
            String instanceName = ip.getInstanceName();
            if (instanceName == null || instanceName.isEmpty()) {
                instanceName = "Unattached";
            }
            String baseName = extractBaseName(instanceName);
            groups.computeIfAbsent(baseName, k -> new ArrayList<>()).add(ip);
        }

        return groups;
    }

    /**
     * Generate a group summary string for preview.
     * Example: "Detected 3 groups: NEXT (4 servers), REST (4 servers), GRIT (2 servers)"
     */
    public static String generateGroupSummary(Map<String, ? extends List<?>> groups) {
        if (groups.isEmpty()) return "No groups detected";

        StringBuilder sb = new StringBuilder();
        sb.append("Detected ").append(groups.size()).append(" group(s): ");

        List<String> parts = new ArrayList<>();
        for (Map.Entry<String, ? extends List<?>> entry : groups.entrySet()) {
            parts.add(entry.getKey() + " (" + entry.getValue().size() + ")");
        }
        sb.append(String.join(", ", parts));

        return sb.toString();
    }

    /**
     * Group servers by fixed chunk size (legacy behavior).
     */
    public static Map<String, List<Server>> groupServersByChunkSize(List<Server> servers, int chunkSize) {
        if (servers == null || servers.isEmpty()) return Collections.emptyMap();

        Map<String, List<Server>> groups = new LinkedHashMap<>();
        int groupNum = 1;

        for (int i = 0; i < servers.size(); i += chunkSize) {
            int end = Math.min(i + chunkSize, servers.size());
            groups.put("Group " + groupNum, new ArrayList<>(servers.subList(i, end)));
            groupNum++;
        }

        return groups;
    }
}
