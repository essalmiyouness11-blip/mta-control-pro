package com.agency.mtacontrol.service;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Lightweight scheduled-task runner for recurring operations (health checks,
 * backups, IP audits, etc.). Persists task definitions to JSON so schedules
 * survive restarts.
 *
 * This is not a true cron implementation — it supports fixed intervals
 * (every N minutes/hours/days) and daily-at-time triggers, which is enough
 * for the typical operations in this tool. Actions are wired by name via
 * {@link #registerAction(String, Runnable)}, so a UI can create tasks that
 * reference pre-registered operations.
 */
public class ScheduledOperationService {

    private static final Logger log = LoggerFactory.getLogger(ScheduledOperationService.class);
    private static ScheduledOperationService instance;

    public enum TriggerType {
        EVERY_MINUTES,     // repeat every N minutes
        EVERY_HOURS,       // repeat every N hours
        EVERY_DAYS,        // repeat every N days
        DAILY_AT           // fire once per day at HH:mm
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class ScheduledTask {
        private String id;
        private String name;
        private String actionKey;
        private TriggerType triggerType;
        private int intervalValue;        // for EVERY_*
        private String dailyAtTime;       // "HH:mm" for DAILY_AT
        private boolean enabled;
        private LocalDateTime lastRun;
        private LocalDateTime nextRun;
        private int runCount;

        public ScheduledTask() {
            this.id = UUID.randomUUID().toString();
            this.enabled = true;
            this.intervalValue = 1;
            this.triggerType = TriggerType.EVERY_HOURS;
            this.dailyAtTime = "03:00";
        }

        public String getId() { return id; }
        public void setId(String id) { this.id = id; }
        public String getName() { return name; }
        public void setName(String name) { this.name = name; }
        public String getActionKey() { return actionKey; }
        public void setActionKey(String actionKey) { this.actionKey = actionKey; }
        public TriggerType getTriggerType() { return triggerType; }
        public void setTriggerType(TriggerType triggerType) { this.triggerType = triggerType; }
        public int getIntervalValue() { return intervalValue; }
        public void setIntervalValue(int intervalValue) { this.intervalValue = intervalValue; }
        public String getDailyAtTime() { return dailyAtTime; }
        public void setDailyAtTime(String dailyAtTime) { this.dailyAtTime = dailyAtTime; }
        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
        public LocalDateTime getLastRun() { return lastRun; }
        public void setLastRun(LocalDateTime lastRun) { this.lastRun = lastRun; }
        public LocalDateTime getNextRun() { return nextRun; }
        public void setNextRun(LocalDateTime nextRun) { this.nextRun = nextRun; }
        public int getRunCount() { return runCount; }
        public void setRunCount(int runCount) { this.runCount = runCount; }

        public String describeTrigger() {
            return switch (triggerType) {
                case EVERY_MINUTES -> "Every " + intervalValue + " minute(s)";
                case EVERY_HOURS -> "Every " + intervalValue + " hour(s)";
                case EVERY_DAYS -> "Every " + intervalValue + " day(s)";
                case DAILY_AT -> "Daily at " + dailyAtTime;
            };
        }

        /** Compute the next run time from a given reference point. */
        public LocalDateTime computeNextRun(LocalDateTime from) {
            return switch (triggerType) {
                case EVERY_MINUTES -> from.plusMinutes(intervalValue);
                case EVERY_HOURS -> from.plusHours(intervalValue);
                case EVERY_DAYS -> from.plusDays(intervalValue);
                case DAILY_AT -> {
                    LocalTime t;
                    try {
                        t = LocalTime.parse(dailyAtTime);
                    } catch (Exception e) {
                        t = LocalTime.of(3, 0);
                    }
                    LocalDateTime candidate = from.toLocalDate().atTime(t);
                    if (!candidate.isAfter(from)) candidate = candidate.plusDays(1);
                    yield candidate;
                }
            };
        }
    }

    private final ObservableList<ScheduledTask> tasks = FXCollections.observableArrayList();
    private final ConcurrentHashMap<String, Runnable> actions = new ConcurrentHashMap<>();
    private final ObjectMapper mapper;
    private final File configFile;
    private ScheduledExecutorService executor;

    private ScheduledOperationService() {
        this.mapper = new ObjectMapper();
        this.mapper.registerModule(new JavaTimeModule());
        this.mapper.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        this.mapper.enable(SerializationFeature.INDENT_OUTPUT);

        File dir = new File(System.getProperty("user.home"), ".mta-control-center-preview");
        if (!dir.exists()) dir.mkdirs();
        this.configFile = new File(dir, "scheduled-operations.json");

        load();
    }

    public static synchronized ScheduledOperationService getInstance() {
        if (instance == null) instance = new ScheduledOperationService();
        return instance;
    }

    /** Start the background dispatcher. Safe to call multiple times. */
    public synchronized void start() {
        if (executor != null && !executor.isShutdown()) return;
        executor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "scheduled-ops");
            t.setDaemon(true);
            return t;
        });
        executor.scheduleAtFixedRate(this::tick, 10, 30, TimeUnit.SECONDS);
        log.info("ScheduledOperationService started — {} task(s) loaded", tasks.size());
    }

    public synchronized void shutdown() {
        if (executor != null) {
            executor.shutdownNow();
            executor = null;
        }
    }

    /** Register a runnable action that tasks can reference by key. */
    public void registerAction(String key, Runnable action) {
        if (key != null && action != null) actions.put(key, action);
    }

    public List<String> getRegisteredActionKeys() {
        return new ArrayList<>(actions.keySet());
    }

    public ObservableList<ScheduledTask> getTasks() {
        return tasks;
    }

    public ScheduledTask save(ScheduledTask task) {
        if (task.getNextRun() == null) {
            task.setNextRun(task.computeNextRun(LocalDateTime.now()));
        }
        // Replace existing or add
        int idx = -1;
        for (int i = 0; i < tasks.size(); i++) {
            if (tasks.get(i).getId().equals(task.getId())) { idx = i; break; }
        }
        if (idx >= 0) {
            tasks.set(idx, task);
        } else {
            tasks.add(task);
        }
        persist();
        return task;
    }

    public void delete(String id) {
        tasks.removeIf(t -> t.getId().equals(id));
        persist();
    }

    public void setEnabled(String id, boolean enabled) {
        for (ScheduledTask t : tasks) {
            if (t.getId().equals(id)) {
                t.setEnabled(enabled);
                if (enabled && t.getNextRun() == null) {
                    t.setNextRun(t.computeNextRun(LocalDateTime.now()));
                }
                persist();
                return;
            }
        }
    }

    /** Manually trigger a task's action immediately (used by "Run now" button). */
    public boolean runNow(String id) {
        for (ScheduledTask t : tasks) {
            if (t.getId().equals(id)) {
                dispatch(t);
                return true;
            }
        }
        return false;
    }

    private void tick() {
        try {
            LocalDateTime now = LocalDateTime.now();
            for (ScheduledTask t : new ArrayList<>(tasks)) {
                if (!t.isEnabled()) continue;
                LocalDateTime next = t.getNextRun();
                if (next == null) {
                    t.setNextRun(t.computeNextRun(now));
                    continue;
                }
                if (!now.isBefore(next)) {
                    dispatch(t);
                }
            }
        } catch (Exception e) {
            log.error("ScheduledOperationService tick failed", e);
        }
    }

    private void dispatch(ScheduledTask t) {
        Runnable action = actions.get(t.getActionKey());
        if (action == null) {
            log.warn("No action registered for key '{}' (task: {})", t.getActionKey(), t.getName());
            // Still advance nextRun so we don't spam log
            t.setNextRun(t.computeNextRun(LocalDateTime.now()));
            persist();
            return;
        }
        log.info("Dispatching scheduled task '{}' ({})", t.getName(), t.getActionKey());
        try {
            Platform.runLater(() -> {
                try {
                    action.run();
                } catch (Exception e) {
                    log.error("Scheduled task '{}' threw", t.getName(), e);
                }
            });
        } finally {
            t.setLastRun(LocalDateTime.now());
            t.setRunCount(t.getRunCount() + 1);
            t.setNextRun(t.computeNextRun(LocalDateTime.now()));
            persist();
        }
    }

    private void load() {
        if (!configFile.exists()) return;
        try {
            Container c = mapper.readValue(configFile, Container.class);
            if (c.tasks != null) tasks.setAll(c.tasks);
            log.info("Loaded {} scheduled task(s)", tasks.size());
        } catch (IOException e) {
            log.error("Failed to load scheduled tasks: {}", e.getMessage());
        }
    }

    private void persist() {
        try {
            Container c = new Container();
            c.tasks = new ArrayList<>(tasks);
            mapper.writeValue(configFile, c);
        } catch (IOException e) {
            log.error("Failed to persist scheduled tasks: {}", e.getMessage());
        }
    }

    /** Human-readable "X min" time-until-next-run. */
    public static String relativeTimeUntil(LocalDateTime then) {
        if (then == null) return "—";
        LocalDateTime now = LocalDateTime.now();
        if (then.isBefore(now)) return "due";
        long minutes = ChronoUnit.MINUTES.between(now, then);
        if (minutes < 1) return "< 1 min";
        if (minutes < 60) return minutes + " min";
        long hours = minutes / 60;
        if (hours < 24) return hours + "h " + (minutes % 60) + "m";
        long days = hours / 24;
        return days + "d " + (hours % 24) + "h";
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private static class Container {
        public List<ScheduledTask> tasks = new ArrayList<>();
    }
}
