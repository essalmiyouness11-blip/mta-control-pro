package com.agency.mtacontrol.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.agency.mtacontrol.service.db.DatabaseService;
import com.agency.mtacontrol.service.db.IpEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * Service for tracking IP history events.
 * Stores events in daily JSON files for efficient querying and storage management.
 */
public class IPHistoryService {
    private static final Logger log = LoggerFactory.getLogger(IPHistoryService.class);
    private static final String HISTORY_DIR = "ip-history";
    private static final DateTimeFormatter FILE_DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    private static IPHistoryService instance;

    private static final int MAX_CACHE_ENTRIES = 90; // ~3 months of daily files

    private final Path historyDirectory;
    private final ObjectMapper objectMapper;
    // Bounded LRU cache to prevent unbounded memory growth
    private final Map<String, List<IPHistoryEvent>> cache = Collections.synchronizedMap(
            new LinkedHashMap<String, List<IPHistoryEvent>>(MAX_CACHE_ENTRIES, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, List<IPHistoryEvent>> eldest) {
                    return size() > MAX_CACHE_ENTRIES;
                }
            }
    );

    private IPHistoryService(Path dataDirectory) {
        this.historyDirectory = dataDirectory.resolve(HISTORY_DIR);
        this.objectMapper = new ObjectMapper();
        this.objectMapper.registerModule(new JavaTimeModule());
        this.objectMapper.enable(SerializationFeature.INDENT_OUTPUT);

        try {
            Files.createDirectories(historyDirectory);
        } catch (IOException e) {
            log.error("Failed to create history directory", e);
        }
    }

    public static synchronized IPHistoryService getInstance() {
        return instance;
    }

    public static synchronized void initialize(Path dataDirectory) {
        if (instance == null) {
            instance = new IPHistoryService(dataDirectory);
        }
    }

    // ==================== Event Recording ====================

    /**
     * Records an IP event.
     */
    public void recordEvent(String publicIp, IPEventType type, String details) {
        recordEvent(publicIp, type, details, null, null);
    }

    /**
     * Records an IP event with optional instance and region info.
     */
    public void recordEvent(String publicIp, IPEventType type, String details,
                            String instanceId, String region) {
        IPHistoryEvent event = new IPHistoryEvent();
        event.publicIp = publicIp;
        event.eventType = type;
        event.details = details;
        event.timestamp = LocalDateTime.now();
        event.instanceId = instanceId;
        event.region = region;

        // Get current user (could be system user or logged in user)
        event.user = System.getProperty("user.name", "system");

        saveEvent(event);
        log.debug("Recorded IP event: {} - {} - {}", publicIp, type, details);
    }

    /**
     * Records an allocation event.
     */
    public void recordAllocation(String publicIp, String allocationId, String region) {
        recordEvent(publicIp, IPEventType.ALLOCATED,
                "Elastic IP allocated with ID: " + allocationId, null, region);
    }

    /**
     * Records a release event.
     */
    public void recordRelease(String publicIp, String allocationId, String region) {
        recordEvent(publicIp, IPEventType.RELEASED,
                "Elastic IP released: " + allocationId, null, region);
    }

    /**
     * Records an association event.
     */
    public void recordAssociation(String publicIp, String instanceId, String associationId) {
        recordEvent(publicIp, IPEventType.ASSOCIATED,
                "Associated with instance: " + instanceId + " (Association: " + associationId + ")",
                instanceId, null);
    }

    /**
     * Records a disassociation event.
     */
    public void recordDisassociation(String publicIp, String instanceId) {
        recordEvent(publicIp, IPEventType.DISASSOCIATED,
                "Disassociated from instance: " + instanceId, instanceId, null);
    }

    /**
     * Records a PTR record set event.
     */
    public void recordPtrSet(String publicIp, String hostname) {
        recordPtrSet(publicIp, null, hostname);
    }

    /**
     * Records a PTR record set event with old/new tracking.
     */
    public void recordPtrSet(String publicIp, String oldPtr, String newPtr) {
        IPHistoryEvent event = new IPHistoryEvent();
        event.publicIp = publicIp;
        event.eventType = IPEventType.PTR_SET;
        event.details = oldPtr != null
                ? "PTR record changed from: " + oldPtr + " to: " + newPtr
                : "PTR record set to: " + newPtr;
        event.timestamp = LocalDateTime.now();
        event.user = System.getProperty("user.name", "system");
        event.ptrOld = oldPtr;
        event.ptrNew = newPtr;
        saveEvent(event);
        log.debug("Recorded PTR set event: {} -> {} for {}", oldPtr, newPtr, publicIp);
    }

    /**
     * Records a PTR record cleared event.
     */
    public void recordPtrCleared(String publicIp, String previousHostname) {
        IPHistoryEvent event = new IPHistoryEvent();
        event.publicIp = publicIp;
        event.eventType = IPEventType.PTR_CLEARED;
        event.details = "PTR record cleared (was: " + previousHostname + ")";
        event.timestamp = LocalDateTime.now();
        event.user = System.getProperty("user.name", "system");
        event.ptrOld = previousHostname;
        event.ptrNew = null;
        saveEvent(event);
        log.debug("Recorded PTR cleared event: {} for {}", previousHostname, publicIp);
    }

    /**
     * Records a blacklist detection event.
     */
    public void recordBlacklisted(String publicIp, String blacklistName) {
        recordEvent(publicIp, IPEventType.BLACKLISTED,
                "Detected on blacklist: " + blacklistName, null, null);
    }

    /**
     * Records a blacklist clearance event.
     */
    public void recordClearedFromBlacklist(String publicIp, String blacklistName) {
        recordEvent(publicIp, IPEventType.CLEARED_FROM_BLACKLIST,
                "Cleared from blacklist: " + blacklistName, null, null);
    }

    // ==================== Event Retrieval ====================

    /**
     * Gets history for a specific IP.
     */
    public List<IPHistoryEvent> getHistory(String publicIp) {
        return getHistory(publicIp, null, null);
    }

    /**
     * Gets history for a specific IP within a date range.
     */
    public List<IPHistoryEvent> getHistory(String publicIp, LocalDate from, LocalDate to) {
        List<IPHistoryEvent> allEvents = new ArrayList<>();

        LocalDate startDate = from != null ? from : LocalDate.now().minusYears(1);
        LocalDate endDate = to != null ? to : LocalDate.now();

        // Load events from each day file
        for (LocalDate date = startDate; !date.isAfter(endDate); date = date.plusDays(1)) {
            List<IPHistoryEvent> dayEvents = loadEventsForDate(date);
            for (IPHistoryEvent event : dayEvents) {
                if (publicIp == null || publicIp.equals(event.publicIp)) {
                    allEvents.add(event);
                }
            }
        }

        // Sort by timestamp descending (newest first)
        allEvents.sort((a, b) -> b.timestamp.compareTo(a.timestamp));

        return allEvents;
    }

    /**
     * Gets all history events within a date range.
     */
    public List<IPHistoryEvent> getAllHistory(LocalDate from, LocalDate to) {
        return getHistory(null, from, to);
    }

    /**
     * Gets recent history events (last N days).
     */
    public List<IPHistoryEvent> getRecentHistory(int days) {
        return getAllHistory(LocalDate.now().minusDays(days), LocalDate.now());
    }

    /**
     * Gets history events by type.
     */
    public List<IPHistoryEvent> getHistoryByType(IPEventType type, LocalDate from, LocalDate to) {
        return getAllHistory(from, to).stream()
                .filter(e -> e.eventType == type)
                .collect(Collectors.toList());
    }

    /**
     * Gets the timeline for a specific IP (formatted for display).
     */
    public List<TimelineEntry> getTimeline(String publicIp) {
        List<IPHistoryEvent> events = getHistory(publicIp);
        List<TimelineEntry> timeline = new ArrayList<>();

        for (IPHistoryEvent event : events) {
            TimelineEntry entry = new TimelineEntry();
            entry.timestamp = event.timestamp;
            entry.title = event.eventType.getDisplayName();
            entry.description = event.details;
            entry.icon = event.eventType.getIcon();
            entry.color = event.eventType.getColor();
            entry.user = event.user;
            timeline.add(entry);
        }

        return timeline;
    }

    // ==================== Statistics ====================

    /**
     * Gets statistics for IP history.
     */
    public IPHistoryStats getStats(LocalDate from, LocalDate to) {
        List<IPHistoryEvent> events = getAllHistory(from, to);

        IPHistoryStats stats = new IPHistoryStats();
        stats.totalEvents = events.size();
        stats.uniqueIps = events.stream()
                .map(e -> e.publicIp)
                .collect(Collectors.toSet())
                .size();

        // Count by type
        for (IPHistoryEvent event : events) {
            stats.eventsByType.merge(event.eventType, 1, Integer::sum);
        }

        // Count by day
        for (IPHistoryEvent event : events) {
            LocalDate day = event.timestamp.toLocalDate();
            stats.eventsByDay.merge(day, 1, Integer::sum);
        }

        return stats;
    }

    // ==================== Persistence ====================

    private synchronized void saveEvent(IPHistoryEvent event) {
        LocalDate date = event.timestamp.toLocalDate();
        Path filePath = getFilePathForDate(date);

        List<IPHistoryEvent> dayEvents = loadEventsForDate(date);
        dayEvents.add(event);

        try {
            Files.createDirectories(filePath.getParent());
            objectMapper.writeValue(filePath.toFile(), dayEvents);

            // Update cache
            cache.put(date.toString(), dayEvents);

        } catch (IOException e) {
            log.error("Failed to save IP history event", e);
        }

        // Persist to H2 database
        persistIpEventToDatabase(event);
    }

    private void persistIpEventToDatabase(IPHistoryEvent event) {
        try {
            if (!DatabaseService.getInstance().isInitialized()) return;

            IpEventRepository repo = new IpEventRepository();
            IpEventRepository.IpEvent ipEvent = new IpEventRepository.IpEvent();
            ipEvent.publicIp = event.publicIp;
            ipEvent.eventType = event.eventType != null ? event.eventType.name() : null;
            ipEvent.details = event.details;
            ipEvent.timestamp = event.timestamp;
            ipEvent.instanceId = event.instanceId;
            ipEvent.region = event.region;
            ipEvent.username = event.user;
            ipEvent.ptrOld = event.ptrOld;
            ipEvent.ptrNew = event.ptrNew;

            repo.save(ipEvent);
        } catch (Exception e) {
            log.debug("Failed to persist IP event to H2 database: {}", e.getMessage());
        }
    }

    private List<IPHistoryEvent> loadEventsForDate(LocalDate date) {
        String cacheKey = date.toString();

        // Atomic cache lookup to avoid TOCTOU race
        List<IPHistoryEvent> cached = cache.get(cacheKey);
        if (cached != null) {
            return new ArrayList<>(cached);
        }

        Path filePath = getFilePathForDate(date);

        if (!Files.exists(filePath)) {
            return new ArrayList<>();
        }

        try {
            List<IPHistoryEvent> events = objectMapper.readValue(
                    filePath.toFile(),
                    new TypeReference<List<IPHistoryEvent>>() {}
            );

            if (events != null) {
                cache.put(cacheKey, events);
                return new ArrayList<>(events);
            }
        } catch (Exception e) {
            log.error("Failed to load IP history for date: {}", date, e);
        }

        return new ArrayList<>();
    }

    private Path getFilePathForDate(LocalDate date) {
        String filename = "ip-history-" + date.format(FILE_DATE_FORMAT) + ".json";
        return historyDirectory.resolve(filename);
    }

    /**
     * Clears the in-memory cache.
     */
    public void clearCache() {
        cache.clear();
    }

    /**
     * Purges history older than the specified number of days.
     */
    public int purgeOldHistory(int daysToKeep) {
        int filesDeleted = 0;
        LocalDate cutoffDate = LocalDate.now().minusDays(daysToKeep);

        try {
            File[] files = historyDirectory.toFile().listFiles((dir, name) ->
                    name.startsWith("ip-history-") && name.endsWith(".json"));

            if (files == null) return 0;

            for (File file : files) {
                String datePart = file.getName()
                        .replace("ip-history-", "")
                        .replace(".json", "");

                try {
                    LocalDate fileDate = LocalDate.parse(datePart, FILE_DATE_FORMAT);
                    if (fileDate.isBefore(cutoffDate)) {
                        if (file.delete()) {
                            filesDeleted++;
                            cache.remove(fileDate.toString());
                        }
                    }
                } catch (Exception e) {
                    log.warn("Could not parse date from file: {}", file.getName());
                }
            }

            log.info("Purged {} old history files (older than {} days)", filesDeleted, daysToKeep);

        } catch (Exception e) {
            log.error("Error purging old history", e);
        }

        return filesDeleted;
    }

    // ==================== Data Classes ====================

    /**
     * IP history event types.
     */
    public enum IPEventType {
        ALLOCATED("Allocated", "plus-circle", "#36B37E"),
        RELEASED("Released", "minus-circle", "#DE350B"),
        ASSOCIATED("Associated", "link", "#0052CC"),
        DISASSOCIATED("Disassociated", "unlink", "#6B778C"),
        PTR_SET("PTR Set", "edit", "#6554C0"),
        PTR_CLEARED("PTR Cleared", "eraser", "#6B778C"),
        BLACKLISTED("Blacklisted", "ban", "#DE350B"),
        CLEARED_FROM_BLACKLIST("Cleared from Blacklist", "check-circle", "#36B37E");

        private final String displayName;
        private final String icon;
        private final String color;

        IPEventType(String displayName, String icon, String color) {
            this.displayName = displayName;
            this.icon = icon;
            this.color = color;
        }

        public String getDisplayName() { return displayName; }
        public String getIcon() { return icon; }
        public String getColor() { return color; }
    }

    /**
     * IP history event data.
     */
    public static class IPHistoryEvent {
        public String publicIp;
        public IPEventType eventType;
        public String details;
        public LocalDateTime timestamp;
        public String instanceId;
        public String region;
        public String user;
        public String ptrOld;
        public String ptrNew;
    }

    /**
     * Timeline entry for display.
     */
    public static class TimelineEntry {
        public LocalDateTime timestamp;
        public String title;
        public String description;
        public String icon;
        public String color;
        public String user;
    }

    /**
     * IP history statistics.
     */
    public static class IPHistoryStats {
        public int totalEvents;
        public int uniqueIps;
        public Map<IPEventType, Integer> eventsByType = new EnumMap<>(IPEventType.class);
        public Map<LocalDate, Integer> eventsByDay = new TreeMap<>();
    }
}
