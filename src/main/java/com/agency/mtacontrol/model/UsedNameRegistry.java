package com.agency.mtacontrol.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.Instant;
import java.util.*;

/**
 * Persistent registry of all generated random names.
 * Prevents duplicate DNS hostnames/subdomains across sessions.
 * Stored in the Vault and synced via S3.
 *
 * Max capacity: 10,000 entries. Oldest unlinked names evicted when full.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class UsedNameRegistry {

    public static final int MAX_ENTRIES = 10_000;

    // All used names with their creation time and context
    private List<NameEntry> entries = new ArrayList<>();

    public UsedNameRegistry() {}

    /**
     * Check if a name has already been used.
     */
    public boolean isUsed(String name) {
        if (name == null) return false;
        String lower = name.toLowerCase();
        return entries.stream().anyMatch(e -> lower.equals(e.name));
    }

    /**
     * Register a name as used with context (e.g., "SPF:ABS", "PTR:server1").
     */
    public void register(String name, String context) {
        if (name == null || name.isBlank()) return;
        String lower = name.toLowerCase();
        if (isUsed(lower)) return;

        // Evict oldest unlinked entries if at capacity
        if (entries.size() >= MAX_ENTRIES) {
            evictOldest(MAX_ENTRIES / 10); // Remove 10% oldest
        }

        NameEntry entry = new NameEntry();
        entry.name = lower;
        entry.context = context;
        entry.createdAt = Instant.now();
        entries.add(entry);
    }

    /**
     * Get all used names as a Set (for seeding RandomNameGenerator).
     */
    public Set<String> getAllNames() {
        Set<String> names = new HashSet<>();
        for (NameEntry e : entries) {
            names.add(e.name);
        }
        return names;
    }

    /**
     * Remove entries older than maxAgeDays that aren't linked to any active record.
     */
    public int evictOlderThan(int maxAgeDays, Set<String> activeNames) {
        Instant cutoff = Instant.now().minus(java.time.Duration.ofDays(maxAgeDays));
        int before = entries.size();
        entries.removeIf(e -> e.createdAt != null && e.createdAt.isBefore(cutoff)
                && (activeNames == null || !activeNames.contains(e.name)));
        return before - entries.size();
    }

    /**
     * Evict the oldest N entries.
     */
    private void evictOldest(int count) {
        entries.sort(Comparator.comparing(e -> e.createdAt != null ? e.createdAt : Instant.EPOCH));
        int toRemove = Math.min(count, entries.size());
        entries.subList(0, toRemove).clear();
    }

    /**
     * Get entries filtered by context prefix (e.g., "SPF", "PTR", "RDNS").
     */
    public List<NameEntry> getEntriesByContext(String contextPrefix) {
        if (contextPrefix == null) return new ArrayList<>(entries);
        return entries.stream()
                .filter(e -> e.context != null && e.context.startsWith(contextPrefix))
                .collect(java.util.stream.Collectors.toList());
    }

    /**
     * Remove a specific name entry.
     * @return true if the entry was removed
     */
    public boolean removeEntry(String name) {
        if (name == null) return false;
        String lower = name.toLowerCase();
        return entries.removeIf(e -> lower.equals(e.name));
    }

    /**
     * Export all entries as CSV-formatted lines.
     */
    public List<String> exportAsCsv() {
        List<String> lines = new ArrayList<>();
        lines.add("Name,Context,Created At");
        for (NameEntry e : entries) {
            lines.add(String.format("%s,%s,%s",
                    e.name != null ? e.name : "",
                    e.context != null ? e.context : "",
                    e.createdAt != null ? e.createdAt.toString() : ""));
        }
        return lines;
    }

    /**
     * Get statistics by context prefix.
     */
    public Map<String, Long> getStatsByContext() {
        Map<String, Long> stats = new java.util.LinkedHashMap<>();
        for (NameEntry e : entries) {
            String ctx = e.context != null ? e.context.split(":")[0] : "unknown";
            stats.merge(ctx, 1L, Long::sum);
        }
        return stats;
    }

    public List<NameEntry> getEntries() { return entries; }
    public void setEntries(List<NameEntry> entries) { this.entries = entries != null ? entries : new ArrayList<>(); }
    public int size() { return entries.size(); }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class NameEntry {
        public String name;
        public String context;  // e.g., "SPF:ABS", "PTR:server1", "RDNS:group1"
        public Instant createdAt;

        public NameEntry() {}
    }
}
