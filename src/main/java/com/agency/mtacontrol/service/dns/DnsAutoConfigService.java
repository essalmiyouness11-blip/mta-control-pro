package com.agency.mtacontrol.service.dns;

import com.agency.mtacontrol.model.ServerDnsRecord;
import com.agency.mtacontrol.model.Vault;
import com.agency.mtacontrol.security.VaultService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Auto-configuration service for DNS records.
 * Analyzes existing DNS record patterns to suggest configurations for new servers.
 *
 * For example: if ABS1-4 all use PTR pattern "mail-{ip_last}" on domain "example.dedyn.io"
 * with SPF group "ABS", then when ABS5 is added, this service suggests the same configuration.
 */
public class DnsAutoConfigService {

    private static final Logger log = LoggerFactory.getLogger(DnsAutoConfigService.class);

    private final VaultService vaultService;

    public DnsAutoConfigService(VaultService vaultService) {
        this.vaultService = vaultService;
    }

    /**
     * Suggest RDNS configuration for a server based on existing patterns for servers with the same prefix.
     * Returns null if no matching pattern found.
     */
    public RdnsSuggestion suggestRdnsConfig(String serverName) {
        if (serverName == null || serverName.isBlank()) return null;
        Vault vault = vaultService.getCurrentVault();
        if (vault == null) return null;

        String prefix = extractPrefix(serverName);
        if (prefix == null) return null;

        // Find active DNS records from servers with the same prefix
        List<ServerDnsRecord> siblings = vault.getActiveDnsRecords().stream()
                .filter(r -> r.getServerName() != null && r.hasPtr())
                .filter(r -> {
                    String rPrefix = extractPrefix(r.getServerName());
                    return prefix.equals(rPrefix);
                })
                .collect(Collectors.toList());

        if (siblings.isEmpty()) return null;

        // Find the most common pattern, domain, and provider among siblings
        RdnsSuggestion suggestion = new RdnsSuggestion();
        suggestion.pattern = mostCommon(siblings.stream().map(ServerDnsRecord::getPtrPattern).filter(Objects::nonNull).toList());
        suggestion.domain = mostCommon(siblings.stream().map(ServerDnsRecord::getPtrDomain).filter(Objects::nonNull).toList());
        suggestion.dnsProvider = mostCommon(siblings.stream().map(ServerDnsRecord::getRdnsDnsProvider).filter(Objects::nonNull).toList());
        suggestion.groupName = mostCommon(siblings.stream().map(ServerDnsRecord::getRdnsGroupName).filter(Objects::nonNull).toList());
        suggestion.matchedServers = siblings.size();

        if (suggestion.pattern == null && suggestion.domain == null) return null;

        log.info("Auto-config suggestion for '{}': PTR pattern='{}', domain='{}', from {} siblings",
                serverName, suggestion.pattern, suggestion.domain, siblings.size());
        return suggestion;
    }

    /**
     * Suggest SPF configuration for a server based on existing patterns.
     */
    public SpfSuggestion suggestSpfConfig(String serverName) {
        if (serverName == null || serverName.isBlank()) return null;
        Vault vault = vaultService.getCurrentVault();
        if (vault == null) return null;

        String prefix = extractPrefix(serverName);
        if (prefix == null) return null;

        List<ServerDnsRecord> siblings = vault.getActiveDnsRecords().stream()
                .filter(r -> r.getServerName() != null && r.hasSpf())
                .filter(r -> {
                    String rPrefix = extractPrefix(r.getServerName());
                    return prefix.equals(rPrefix);
                })
                .collect(Collectors.toList());

        if (siblings.isEmpty()) return null;

        SpfSuggestion suggestion = new SpfSuggestion();
        suggestion.groupName = mostCommon(siblings.stream().map(ServerDnsRecord::getSpfGroupName).filter(Objects::nonNull).toList());
        suggestion.subdomain = mostCommon(siblings.stream().map(ServerDnsRecord::getSpfSubdomain).filter(Objects::nonNull).toList());
        suggestion.domain = mostCommon(siblings.stream().map(ServerDnsRecord::getSpfDomain).filter(Objects::nonNull).toList());
        suggestion.spfPolicy = mostCommon(siblings.stream().map(ServerDnsRecord::getSpfPolicy).filter(Objects::nonNull).toList());
        suggestion.dmarcPolicy = mostCommon(siblings.stream().map(ServerDnsRecord::getDmarcPolicy).filter(Objects::nonNull).toList());
        suggestion.matchedServers = siblings.size();

        if (suggestion.subdomain == null && suggestion.domain == null) return null;

        return suggestion;
    }

    /**
     * Suggest DKIM configuration for a server.
     */
    public DkimSuggestion suggestDkimConfig(String serverName) {
        if (serverName == null || serverName.isBlank()) return null;
        Vault vault = vaultService.getCurrentVault();
        if (vault == null) return null;

        String prefix = extractPrefix(serverName);
        if (prefix == null) return null;

        List<ServerDnsRecord> siblings = vault.getActiveDnsRecords().stream()
                .filter(r -> r.getServerName() != null && r.hasDkim())
                .filter(r -> {
                    String rPrefix = extractPrefix(r.getServerName());
                    return prefix.equals(rPrefix);
                })
                .collect(Collectors.toList());

        if (siblings.isEmpty()) return null;

        DkimSuggestion suggestion = new DkimSuggestion();
        suggestion.selector = mostCommon(siblings.stream().map(ServerDnsRecord::getDkimSelector).filter(Objects::nonNull).toList());
        suggestion.domain = mostCommon(siblings.stream().map(ServerDnsRecord::getDkimDomain).filter(Objects::nonNull).toList());
        suggestion.matchedServers = siblings.size();

        return (suggestion.selector != null || suggestion.domain != null) ? suggestion : null;
    }

    /**
     * Get a summary of all server groups and their DNS configurations.
     */
    public Map<String, GroupSummary> getGroupSummaries() {
        Vault vault = vaultService.getCurrentVault();
        if (vault == null) return Map.of();

        Map<String, GroupSummary> groups = new LinkedHashMap<>();

        for (ServerDnsRecord record : vault.getActiveDnsRecords()) {
            if (record.getServerName() == null) continue;
            String prefix = extractPrefix(record.getServerName());
            if (prefix == null) prefix = record.getServerName();

            GroupSummary summary = groups.computeIfAbsent(prefix, k -> new GroupSummary());
            summary.prefix = prefix;
            summary.serverCount++;
            if (record.hasPtr()) {
                summary.ptrCount++;
                if (summary.ptrDomain == null) summary.ptrDomain = record.getPtrDomain();
                if (summary.ptrPattern == null) summary.ptrPattern = record.getPtrPattern();
            }
            if (record.hasSpf()) {
                summary.spfCount++;
                if (summary.spfDomain == null) summary.spfDomain = record.getSpfDomain();
                if (summary.spfSubdomain == null) summary.spfSubdomain = record.getSpfSubdomain();
            }
            if (record.hasDkim()) {
                summary.dkimCount++;
                if (summary.dkimDomain == null) summary.dkimDomain = record.getDkimDomain();
            }
        }

        return groups;
    }

    /**
     * Extract the alphabetic prefix from a server name (e.g., "ABS4" -> "ABS", "BBS1" -> "BBS").
     */
    public static String extractPrefix(String serverName) {
        if (serverName == null) return null;
        StringBuilder prefix = new StringBuilder();
        for (char c : serverName.toCharArray()) {
            if (Character.isLetter(c)) {
                prefix.append(c);
            } else {
                break;
            }
        }
        return prefix.length() >= 2 ? prefix.toString().toUpperCase() : null;
    }

    private String mostCommon(List<String> values) {
        if (values == null || values.isEmpty()) return null;
        return values.stream()
                .collect(Collectors.groupingBy(v -> v, Collectors.counting()))
                .entrySet().stream()
                .max(Map.Entry.comparingByValue())
                .map(Map.Entry::getKey)
                .orElse(null);
    }

    // --- Suggestion DTOs ---

    public static class RdnsSuggestion {
        public String pattern;
        public String domain;
        public String dnsProvider;
        public String groupName;
        public int matchedServers;
    }

    public static class SpfSuggestion {
        public String groupName;
        public String subdomain;
        public String domain;
        public String spfPolicy;
        public String dmarcPolicy;
        public int matchedServers;
    }

    public static class DkimSuggestion {
        public String selector;
        public String domain;
        public int matchedServers;
    }

    public static class GroupSummary {
        public String prefix;
        public int serverCount;
        public int ptrCount;
        public int spfCount;
        public int dkimCount;
        public String ptrDomain;
        public String ptrPattern;
        public String spfDomain;
        public String spfSubdomain;
        public String dkimDomain;
    }
}
