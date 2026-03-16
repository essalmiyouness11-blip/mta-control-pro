package com.agency.mtacontrol.service.dns;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Provider-agnostic DNS record representation.
 * Normalizes the divergent inner record classes (DesecDnsService.DnsRecord,
 * CloudflareDnsService.DnsRecord, GodaddyDnsService.DnsRecord, Namecheap HostRecord)
 * into a single model for the UI layer.
 */
public class UnifiedDnsRecord {

    public enum RecordType {
        A, AAAA, TXT, MX, CNAME, NS, SRV, CAA, PTR, SOA;

        public static RecordType fromString(String type) {
            if (type == null || type.isBlank()) return null;
            try {
                return valueOf(type.toUpperCase().trim());
            } catch (IllegalArgumentException e) {
                return null;
            }
        }
    }

    // Identity
    private String id;
    private String providerName;
    private String domain;

    // Record data
    private RecordType type;
    private String name;        // FQDN (e.g., "mail.example.com")
    private String hostname;    // Subdomain only (e.g., "mail"), "@" for apex
    private List<String> values = new ArrayList<>();
    private int ttl;
    private boolean proxied;    // Cloudflare-specific

    // Type-specific fields
    private Integer priority;   // MX, SRV
    private Integer weight;     // SRV
    private Integer port;       // SRV

    // Capability flags
    private boolean editable = true;
    private boolean deletable = true;

    public UnifiedDnsRecord() {}

    public UnifiedDnsRecord(RecordType type, String hostname, String value, int ttl) {
        this.type = type;
        this.hostname = hostname;
        this.values = value != null ? new ArrayList<>(List.of(value)) : new ArrayList<>();
        this.ttl = ttl;
    }

    // ==================== Display Helpers ====================

    /**
     * Format the record value for table display.
     * MX: "10 mail.example.com."
     * SRV: "0 5 5060 sipserver.example.com."
     * Multi-value: joined with " | "
     */
    public String getDisplayValue() {
        if (values == null || values.isEmpty()) return "";

        if (type == RecordType.MX && priority != null) {
            return priority + " " + values.get(0);
        }
        if (type == RecordType.SRV && priority != null && weight != null && port != null) {
            return priority + " " + weight + " " + port + " " + values.get(0);
        }

        if (values.size() == 1) {
            return values.get(0);
        }
        return String.join(" | ", values);
    }

    /**
     * Format TTL as human-readable string.
     */
    public String getDisplayTtl() {
        if (ttl <= 0 || ttl == 1) return "Auto";
        if (ttl < 60) return ttl + "s";
        if (ttl < 3600) return (ttl / 60) + "m";
        if (ttl < 86400) return (ttl / 3600) + "h";
        return (ttl / 86400) + "d";
    }

    /**
     * Get the primary (first) value.
     */
    public String getPrimaryValue() {
        return (values != null && !values.isEmpty()) ? values.get(0) : "";
    }

    // ==================== Getters and Setters ====================

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getProviderName() { return providerName; }
    public void setProviderName(String providerName) { this.providerName = providerName; }

    public String getDomain() { return domain; }
    public void setDomain(String domain) { this.domain = domain; }

    public RecordType getType() { return type; }
    public void setType(RecordType type) { this.type = type; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getHostname() { return hostname; }
    public void setHostname(String hostname) { this.hostname = hostname; }

    public List<String> getValues() { return values; }
    public void setValues(List<String> values) { this.values = values != null ? values : new ArrayList<>(); }

    public int getTtl() { return ttl; }
    public void setTtl(int ttl) { this.ttl = ttl; }

    public boolean isProxied() { return proxied; }
    public void setProxied(boolean proxied) { this.proxied = proxied; }

    public Integer getPriority() { return priority; }
    public void setPriority(Integer priority) { this.priority = priority; }

    public Integer getWeight() { return weight; }
    public void setWeight(Integer weight) { this.weight = weight; }

    public Integer getPort() { return port; }
    public void setPort(Integer port) { this.port = port; }

    public boolean isEditable() { return editable; }
    public void setEditable(boolean editable) { this.editable = editable; }

    public boolean isDeletable() { return deletable; }
    public void setDeletable(boolean deletable) { this.deletable = deletable; }

    // ==================== Equality ====================

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        UnifiedDnsRecord that = (UnifiedDnsRecord) o;
        return Objects.equals(providerName, that.providerName) &&
                Objects.equals(domain, that.domain) &&
                type == that.type &&
                Objects.equals(hostname, that.hostname) &&
                Objects.equals(values, that.values);
    }

    @Override
    public int hashCode() {
        return Objects.hash(providerName, domain, type, hostname, values);
    }

    @Override
    public String toString() {
        return type + " " + name + " → " + getDisplayValue() + " (TTL: " + getDisplayTtl() + ")";
    }
}
