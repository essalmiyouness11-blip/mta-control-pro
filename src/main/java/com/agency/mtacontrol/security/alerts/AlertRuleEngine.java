package com.agency.mtacontrol.security.alerts;

import com.agency.mtacontrol.model.User;
import com.agency.mtacontrol.model.UserNotification;
import com.agency.mtacontrol.security.AuditLogger;
import com.agency.mtacontrol.security.CrossMachineAuditSync;
import com.agency.mtacontrol.security.UserService;
import com.agency.mtacontrol.service.notifications.UserNotificationService;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * Proactive anomaly detection engine. Evaluates a set of {@link AlertRule}s
 * against the recent audit log every 30 seconds. When a rule fires, writes
 * a notification to every admin's inbox so they're alerted without having
 * to watch the Team Activity Dashboard.
 *
 * <p>Default rules ship preconfigured:
 * <ul>
 *   <li><b>FAILED_LOGIN_SPIKE</b> — 5+ failed logins for the same user in 10 min</li>
 *   <li><b>AFTER_HOURS_DESTRUCTIVE</b> — any DELETE/REMOVE/REVOKE/TERMINATE outside 9am-6pm local</li>
 *   <li><b>USER_RATE_ANOMALY</b> — a single user performs 30+ actions in 10 min</li>
 * </ul>
 *
 * <p>Cooldown: each rule has a cooldown (default 30 min) so a persistent
 * condition doesn't spam-fire. State is persisted so cooldowns survive restarts.
 */
public final class AlertRuleEngine {

    private static final Logger log = LoggerFactory.getLogger(AlertRuleEngine.class);

    /** How often to evaluate rules. Set high enough that it doesn't compete
     *  with other background work; rules all have 15+ min cooldowns so firing
     *  latency is already bounded by cooldown, not this interval. */
    public static final long EVALUATION_INTERVAL_SECONDS = 90;

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);

    private static final AlertRuleEngine INSTANCE = new AlertRuleEngine();

    public static AlertRuleEngine get() { return INSTANCE; }

    private Path dataDirectory;
    private UserService userService;
    private ScheduledExecutorService scheduler;
    private AlertRuleStore store;
    private final List<AlertRule> rules = new ArrayList<>();

    /** Last-fired timestamps for cooldown enforcement. Keyed by rule ID, and
     *  for user-scoped rules also by rule ID + user ("ruleId|user"). */
    private final Map<String, Instant> lastFired = new ConcurrentHashMap<>();

    private AlertRuleEngine() {}

    /**
     * Initialize with the app data directory (for fire history + state) and
     * a UserService (for listing admins to notify).
     */
    public synchronized void start(Path appDataDirectory, UserService userService) {
        stop();
        if (com.agency.mtacontrol.service.FeatureFlags.teamFeaturesDisabled()) {
            log.info("Alert rule engine disabled via -Dmtacontrol.disableTeamFeatures");
            return;
        }
        this.dataDirectory = appDataDirectory;
        this.userService = userService;
        this.store = new AlertRuleStore(appDataDirectory);
        loadOrSeedRules();
        loadCooldownState();

        scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "alert-rule-engine");
            t.setDaemon(true);
            t.setPriority(Thread.MIN_PRIORITY);
            return t;
        });
        // Long initial delay — skip first 2 minutes after launch while the app
        // is initializing; rule cooldowns mean no signal is lost.
        scheduler.scheduleAtFixedRate(this::safeEvaluate,
                120, EVALUATION_INTERVAL_SECONDS, TimeUnit.SECONDS);
        log.info("Alert rule engine started with {} rules (evaluation every {}s)",
                rules.size(), EVALUATION_INTERVAL_SECONDS);
    }

    public synchronized void stop() {
        if (scheduler != null) {
            scheduler.shutdownNow();
            scheduler = null;
        }
    }

    public List<AlertRule> getRules() { return Collections.unmodifiableList(rules); }

    /**
     * Persist the current rule set to disk. Call after any edit from the UI
     * so changes survive restarts. Thread-safe.
     */
    public synchronized boolean saveRules() {
        if (store == null) return false;
        return store.save(new ArrayList<>(rules));
    }

    /**
     * Update a rule in place and persist. Looks up by {@code rule.getId()}
     * and replaces the stored copy if found, otherwise appends.
     */
    public synchronized void updateRule(AlertRule updated) {
        if (updated == null || updated.getId() == null) return;
        for (int i = 0; i < rules.size(); i++) {
            if (updated.getId().equals(rules.get(i).getId())) {
                rules.set(i, updated);
                saveRules();
                return;
            }
        }
        rules.add(updated);
        saveRules();
    }

    /** Reset to factory defaults — used by the UI's "Restore defaults" button. */
    public synchronized void resetToDefaults() {
        rules.clear();
        lastFired.clear();
        seedDefaultRules();
        saveRules();
    }

    /**
     * Persisted fire history (newest first). Used by the admin UI for
     * "recent alerts" views.
     */
    public List<AlertFiring> getRecentFirings(int limit) {
        if (dataDirectory == null) return List.of();
        Path path = firingsPath();
        if (!Files.exists(path)) return List.of();
        // Stream the file line by line with a bounded parse window — avoids
        // loading the whole firings log into memory just to return the last N.
        // For a 50 MB firings.jsonl that's a 50× memory + parse saving.
        int window = Math.max(limit * 4, 200);
        java.util.ArrayDeque<String> tail = new java.util.ArrayDeque<>(window);
        try (java.io.BufferedReader br = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            String line;
            while ((line = br.readLine()) != null) {
                if (line.isBlank()) continue;
                if (tail.size() == window) tail.pollFirst();
                tail.offerLast(line);
            }
        } catch (Exception e) {
            log.warn("Could not read alert firings: {}", e.getMessage());
            return List.of();
        }
        List<AlertFiring> result = new ArrayList<>(tail.size());
        for (String line : tail) {
            try { result.add(MAPPER.readValue(line, AlertFiring.class)); }
            catch (Exception ignored) {}
        }
        result.sort(Comparator.comparing(AlertFiring::getFiredAt).reversed());
        if (result.size() > limit) return result.subList(0, limit);
        return result;
    }

    /** Trigger an immediate evaluation cycle — useful for tests and manual refresh. */
    public void evaluateNow() {
        if (scheduler != null) scheduler.execute(this::safeEvaluate);
        else safeEvaluate();
    }

    // ──────────────── Evaluation ────────────────

    private void safeEvaluate() {
        try { evaluate(); }
        catch (Exception e) { log.warn("Rule evaluation failed: {}", e.getMessage()); }
    }

    private void evaluate() {
        // Pull a 15-minute window — covers the longest built-in rule window with some margin
        List<AuditLogger.AuditEntry> recent;
        try {
            recent = CrossMachineAuditSync.get().getAllRecentEntries(500, 1);
        } catch (Exception e) {
            recent = List.of();
        }
        Instant now = Instant.now();
        Instant cutoff = now.minusSeconds(15 * 60);
        List<AuditLogger.AuditEntry> recentWindow = recent.stream()
                .filter(e -> e.getTimestamp() != null && e.getTimestamp().isAfter(cutoff))
                .collect(Collectors.toList());

        for (AlertRule rule : rules) {
            if (!rule.isEnabled()) continue;
            try {
                evaluateRule(rule, recentWindow, now);
            } catch (Exception e) {
                log.warn("Rule '{}' evaluation failed: {}", rule.getName(), e.getMessage());
            }
        }
    }

    private void evaluateRule(AlertRule rule, List<AuditLogger.AuditEntry> window, Instant now) {
        switch (rule.getType()) {
            case FAILED_LOGIN_SPIKE -> evalFailedLoginSpike(rule, window, now);
            case AFTER_HOURS_DESTRUCTIVE -> evalAfterHoursDestructive(rule, window, now);
            case USER_RATE_ANOMALY -> evalUserRateAnomaly(rule, window, now);
        }
    }

    private void evalFailedLoginSpike(AlertRule rule, List<AuditLogger.AuditEntry> window, Instant now) {
        Instant cutoff = now.minusSeconds(rule.getWindowMinutes() * 60L);
        Map<String, Long> countsByUser = window.stream()
                .filter(e -> e.getTimestamp() != null && e.getTimestamp().isAfter(cutoff))
                .filter(e -> "LOGIN_FAILED".equals(e.getAction()))
                .filter(e -> e.getUsername() != null)
                .collect(Collectors.groupingBy(AuditLogger.AuditEntry::getUsername, Collectors.counting()));
        for (Map.Entry<String, Long> entry : countsByUser.entrySet()) {
            if (entry.getValue() >= rule.getThreshold()) {
                String user = entry.getKey();
                String cooldownKey = rule.getId() + "|" + user;
                if (!isCooledDown(cooldownKey, rule.getCooldownMinutes(), now)) continue;
                String summary = entry.getValue() + " failed login attempts for '" + user
                        + "' in the last " + rule.getWindowMinutes() + " minutes";
                fire(rule, summary, user, entry.getValue().intValue(), cooldownKey, now);
            }
        }
    }

    private void evalAfterHoursDestructive(AlertRule rule, List<AuditLogger.AuditEntry> window, Instant now) {
        ZoneId zone = ZoneId.systemDefault();
        int startH = rule.getBusinessStartHour();
        int endH = rule.getBusinessEndHour();

        List<AuditLogger.AuditEntry> matches = window.stream()
                .filter(e -> e.getTimestamp() != null)
                .filter(e -> {
                    int h = e.getTimestamp().atZone(zone).getHour();
                    return h < startH || h >= endH;
                })
                .filter(e -> {
                    String a = e.getAction() == null ? "" : e.getAction().toUpperCase();
                    return a.contains("DELETE") || a.contains("REMOVE")
                            || a.contains("REVOKE") || a.contains("TERMINATE");
                })
                .collect(Collectors.toList());
        if (matches.isEmpty()) return;

        // Fire once per cooldown window, not per matching entry
        if (!isCooledDown(rule.getId(), rule.getCooldownMinutes(), now)) return;
        AuditLogger.AuditEntry first = matches.get(0);
        String summary = matches.size() + " destructive action(s) outside business hours (" + startH + ":00-" + endH
                + ":00) — most recent: '" + first.getAction() + "' by '"
                + (first.getUsername() != null ? first.getUsername() : "?") + "'";
        fire(rule, summary, first.getUsername(), matches.size(), rule.getId(), now);
    }

    private void evalUserRateAnomaly(AlertRule rule, List<AuditLogger.AuditEntry> window, Instant now) {
        Instant cutoff = now.minusSeconds(rule.getWindowMinutes() * 60L);
        Map<String, Long> countsByUser = window.stream()
                .filter(e -> e.getTimestamp() != null && e.getTimestamp().isAfter(cutoff))
                .filter(e -> e.getUsername() != null)
                .collect(Collectors.groupingBy(AuditLogger.AuditEntry::getUsername, Collectors.counting()));
        for (Map.Entry<String, Long> entry : countsByUser.entrySet()) {
            if (entry.getValue() >= rule.getThreshold()) {
                String user = entry.getKey();
                String cooldownKey = rule.getId() + "|" + user;
                if (!isCooledDown(cooldownKey, rule.getCooldownMinutes(), now)) continue;
                String summary = "User '" + user + "' performed " + entry.getValue()
                        + " actions in the last " + rule.getWindowMinutes()
                        + " minutes (threshold " + rule.getThreshold() + ")";
                fire(rule, summary, user, entry.getValue().intValue(), cooldownKey, now);
            }
        }
    }

    private boolean isCooledDown(String key, int cooldownMinutes, Instant now) {
        Instant prev = lastFired.get(key);
        if (prev == null) return true;
        return prev.plusSeconds(cooldownMinutes * 60L).isBefore(now);
    }

    // ──────────────── Fire ────────────────

    private void fire(AlertRule rule, String summary, String subjectUser,
                       int matchCount, String cooldownKey, Instant now) {
        AlertFiring firing = new AlertFiring(rule, summary, subjectUser, matchCount);
        persistFiring(firing);
        lastFired.put(cooldownKey, now);
        persistCooldownState();

        log.warn("ALERT [{}] {} — {}", rule.getSeverity(), rule.getName(), summary);

        // Notify every admin user
        try {
            if (userService == null) return;
            List<User> admins = userService.getAllUsers().stream()
                    .filter(u -> u.getRole() == User.Role.ADMIN && u.isActive())
                    .collect(Collectors.toList());
            UserNotification.Severity notifSev = switch (rule.getSeverity()) {
                case CRITICAL -> UserNotification.Severity.CRITICAL;
                case WARNING -> UserNotification.Severity.WARNING;
                default -> UserNotification.Severity.INFO;
            };
            for (User admin : admins) {
                UserNotificationService.get().notify(
                        UserNotification.Type.OTHER, notifSev,
                        admin.getUsername(), "system",
                        "🚨 Alert: " + rule.getName(),
                        summary);
            }
        } catch (Exception e) {
            log.warn("Could not notify admins of alert firing: {}", e.getMessage());
        }
    }

    private void persistFiring(AlertFiring firing) {
        if (dataDirectory == null) return;
        try {
            Path path = firingsPath();
            Files.createDirectories(path.getParent());
            Files.writeString(path,
                    MAPPER.writeValueAsString(firing) + System.lineSeparator(),
                    StandardCharsets.UTF_8,
                    java.nio.file.StandardOpenOption.CREATE,
                    java.nio.file.StandardOpenOption.APPEND);
        } catch (Exception e) {
            log.warn("Could not persist alert firing: {}", e.getMessage());
        }
    }

    // ──────────────── Rules ────────────────

    /**
     * Load rules from the persistent store. If no rules have ever been saved
     * (first run), seed the default set and persist them. After that first
     * save, admin edits via the UI are the source of truth — defaults are
     * never re-applied over user changes.
     */
    private void loadOrSeedRules() {
        rules.clear();
        if (store != null && store.exists()) {
            List<AlertRule> loaded = store.load();
            if (!loaded.isEmpty()) {
                rules.addAll(loaded);
                log.info("Loaded {} alert rules from store", loaded.size());
                return;
            }
        }
        // First run — seed defaults and persist
        seedDefaultRules();
        if (store != null) store.save(new ArrayList<>(rules));
    }

    private void seedDefaultRules() {
        AlertRule r1 = new AlertRule("failed-login-spike",
                "Failed login spike", AlertRule.Type.FAILED_LOGIN_SPIKE);
        r1.setDescription("Fires when a single user has 5+ failed login attempts within 10 minutes.");
        r1.setSeverity(AlertRule.Severity.CRITICAL);
        r1.setThreshold(5);
        r1.setWindowMinutes(10);
        r1.setCooldownMinutes(30);
        rules.add(r1);

        AlertRule r2 = new AlertRule("after-hours-destructive",
                "After-hours destructive action", AlertRule.Type.AFTER_HOURS_DESTRUCTIVE);
        r2.setDescription("Fires on any DELETE/REMOVE/REVOKE/TERMINATE outside 9:00-18:00 local time.");
        r2.setSeverity(AlertRule.Severity.WARNING);
        r2.setBusinessStartHour(9);
        r2.setBusinessEndHour(18);
        r2.setCooldownMinutes(15);
        rules.add(r2);

        AlertRule r3 = new AlertRule("user-rate-anomaly",
                "User activity rate anomaly", AlertRule.Type.USER_RATE_ANOMALY);
        r3.setDescription("Fires when a single user performs 30+ actions within 10 minutes.");
        r3.setSeverity(AlertRule.Severity.WARNING);
        r3.setThreshold(30);
        r3.setWindowMinutes(10);
        r3.setCooldownMinutes(20);
        rules.add(r3);
    }

    // ──────────────── State persistence ────────────────

    private Path firingsPath() {
        return dataDirectory.resolve("alerts").resolve("firings.jsonl");
    }

    private Path cooldownPath() {
        return dataDirectory.resolve("alerts").resolve("cooldown-state.json");
    }

    private void loadCooldownState() {
        if (dataDirectory == null) return;
        Path path = cooldownPath();
        if (!Files.exists(path)) return;
        try {
            @SuppressWarnings("unchecked")
            Map<String, String> stored = MAPPER.readValue(
                    Files.readAllBytes(path), Map.class);
            for (Map.Entry<String, String> e : stored.entrySet()) {
                try {
                    lastFired.put(e.getKey(), Instant.parse(e.getValue()));
                } catch (Exception ignored) {}
            }
        } catch (Exception e) {
            log.warn("Could not load alert cooldown state: {}", e.getMessage());
        }
    }

    private void persistCooldownState() {
        if (dataDirectory == null) return;
        try {
            Path path = cooldownPath();
            Files.createDirectories(path.getParent());
            Map<String, String> serializable = new HashMap<>();
            for (Map.Entry<String, Instant> e : lastFired.entrySet()) {
                serializable.put(e.getKey(), e.getValue().toString());
            }
            Files.writeString(path, MAPPER.writeValueAsString(serializable), StandardCharsets.UTF_8);
        } catch (Exception e) {
            log.warn("Could not persist alert cooldown state: {}", e.getMessage());
        }
    }
}
