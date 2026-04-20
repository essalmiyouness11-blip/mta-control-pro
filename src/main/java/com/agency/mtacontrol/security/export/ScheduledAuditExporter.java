package com.agency.mtacontrol.security.export;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Background service that writes a daily CSV export of the audit log to a
 * configured folder, with configurable retention. Designed so compliance
 * auditors get a clean paper trail without anyone having to remember to
 * click "Export" every day.
 *
 * <p>Config lives at {@code <appData>/audit-exports/schedule-config.json} —
 * admins can enable/disable and tune parameters via
 * {@link com.agency.mtacontrol.ui.components.diagnostics.ScheduledExportSettingsDialog}.
 *
 * <p>Mechanics: a single-thread scheduled executor wakes once per hour and
 * checks whether it's time to run. If the configured {@code runAtHour}
 * matches the current hour and today's export hasn't been written yet, it
 * runs. This keeps the wake-up cheap and avoids computing
 * next-fire-delays which are brittle across clock changes and suspend/resume.
 */
public final class ScheduledAuditExporter {

    private static final Logger log = LoggerFactory.getLogger(ScheduledAuditExporter.class);

    private static final DateTimeFormatter FILENAME_DATE =
            DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter CONFIG_FILENAME = FILENAME_DATE;

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(SerializationFeature.INDENT_OUTPUT);

    private static final ScheduledAuditExporter INSTANCE = new ScheduledAuditExporter();

    public static ScheduledAuditExporter get() { return INSTANCE; }

    private Path appDataDir;
    private ExportScheduleConfig config = new ExportScheduleConfig();
    private ScheduledExecutorService scheduler;
    private volatile LocalDate lastRunDate;
    private volatile Instant lastRunAt;
    private volatile int lastRunRowCount = -1;
    private volatile String lastRunError;

    private ScheduledAuditExporter() {}

    public synchronized void start(Path appDataDirectory) {
        stop();
        if (com.agency.mtacontrol.service.FeatureFlags.teamFeaturesDisabled()) {
            log.info("Scheduled audit exporter disabled via -Dmtacontrol.disableTeamFeatures");
            return;
        }
        this.appDataDir = appDataDirectory;
        this.config = loadConfig();

        scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "scheduled-audit-export");
            t.setDaemon(true);
            t.setPriority(Thread.MIN_PRIORITY);
            return t;
        });
        // Wake every 15 minutes and check whether to run — cheap, robust to
        // sleep/wake cycles that would drift a precise-time schedule.
        scheduler.scheduleAtFixedRate(this::maybeRunExport, 60, 900, TimeUnit.SECONDS);
        log.info("Scheduled audit exporter started (enabled={}, runAtHour={}, rangeDays={}, retentionDays={})",
                config.isEnabled(), config.getRunAtHour(), config.getRangeDays(), config.getRetentionDays());
    }

    public synchronized void stop() {
        if (scheduler != null) {
            scheduler.shutdownNow();
            scheduler = null;
        }
    }

    public ExportScheduleConfig getConfig() { return config; }

    /** Update config + persist. Schedule stays running. */
    public synchronized void updateConfig(ExportScheduleConfig newConfig) {
        if (newConfig == null) return;
        this.config = newConfig;
        saveConfig(newConfig);
    }

    /** Force an immediate export ignoring the schedule. Used by "Export now" button. */
    public synchronized Path exportNow() throws Exception {
        Path target = targetFolder();
        Files.createDirectories(target);
        LocalDate today = LocalDate.now();
        LocalDate fromDay = today.minusDays(Math.max(0, config.getRangeDays() - 1));
        Path file = target.resolve("audit-export-" + today.format(FILENAME_DATE) + ".csv");
        int rows = AuditExportService.exportToCsv(fromDay, today, file);
        lastRunDate = today;
        lastRunAt = Instant.now();
        lastRunRowCount = rows;
        lastRunError = null;
        sweepOldExports();
        return file;
    }

    public Instant getLastRunAt() { return lastRunAt; }
    public int getLastRunRowCount() { return lastRunRowCount; }
    public String getLastRunError() { return lastRunError; }

    // ──────────────── Internals ────────────────

    private void maybeRunExport() {
        try {
            if (!config.isEnabled()) return;
            LocalDateTime now = LocalDateTime.now();
            LocalDate today = now.toLocalDate();
            int hour = now.getHour();

            // Skip if already ran today
            if (today.equals(lastRunDate)) return;
            // Only run once the configured hour has arrived
            if (hour < config.getRunAtHour()) return;

            log.info("Running scheduled audit export for {}", today);
            exportNow();
        } catch (Exception e) {
            lastRunError = e.getMessage();
            log.warn("Scheduled export failed: {}", e.getMessage());
        }
    }

    private Path targetFolder() {
        if (config.getTargetFolder() != null && !config.getTargetFolder().isBlank()) {
            return Path.of(config.getTargetFolder());
        }
        return appDataDir.resolve("audit-exports");
    }

    private void sweepOldExports() {
        Path folder = targetFolder();
        if (!Files.isDirectory(folder)) return;
        int retentionDays = Math.max(1, config.getRetentionDays());
        LocalDate cutoff = LocalDate.now().minusDays(retentionDays);
        try (var stream = Files.list(folder)) {
            stream.filter(p -> p.getFileName().toString().startsWith("audit-export-"))
                    .filter(p -> p.getFileName().toString().endsWith(".csv"))
                    .forEach(p -> {
                        String name = p.getFileName().toString();
                        // Filename: audit-export-YYYY-MM-DD.csv
                        String datePart = name.substring("audit-export-".length(),
                                name.length() - ".csv".length());
                        try {
                            LocalDate fileDate = LocalDate.parse(datePart, FILENAME_DATE);
                            if (fileDate.isBefore(cutoff)) {
                                Files.deleteIfExists(p);
                                log.info("Swept old audit export: {}", name);
                            }
                        } catch (Exception ignored) {
                            // File name doesn't parse as date — leave it alone
                        }
                    });
        } catch (Exception e) {
            log.warn("Could not sweep old exports: {}", e.getMessage());
        }
    }

    private ExportScheduleConfig loadConfig() {
        Path path = configPath();
        if (!Files.exists(path)) return new ExportScheduleConfig();
        try {
            return MAPPER.readValue(Files.readAllBytes(path), ExportScheduleConfig.class);
        } catch (Exception e) {
            log.warn("Could not load scheduled export config — using defaults: {}", e.getMessage());
            return new ExportScheduleConfig();
        }
    }

    private void saveConfig(ExportScheduleConfig c) {
        try {
            Path path = configPath();
            Files.createDirectories(path.getParent());
            Files.writeString(path, MAPPER.writeValueAsString(c));
            try {
                Files.setPosixFilePermissions(path, java.util.EnumSet.of(
                        java.nio.file.attribute.PosixFilePermission.OWNER_READ,
                        java.nio.file.attribute.PosixFilePermission.OWNER_WRITE));
            } catch (UnsupportedOperationException ignored) { /* Windows */ }
        } catch (Exception e) {
            log.warn("Could not save scheduled export config: {}", e.getMessage());
        }
    }

    private Path configPath() {
        return appDataDir.resolve("audit-exports").resolve("schedule-config.json");
    }
}
