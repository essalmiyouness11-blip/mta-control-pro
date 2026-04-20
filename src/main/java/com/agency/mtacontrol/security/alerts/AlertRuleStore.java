package com.agency.mtacontrol.security.alerts;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

/**
 * Persistence for {@link AlertRule}s. Stored as JSON at
 * {@code alerts/rules.json} so admin tweaks survive restarts.
 *
 * <p>On first load the store is empty; the engine seeds defaults. After
 * the first save, the store is the source of truth — defaults no longer
 * override user edits.
 */
public final class AlertRuleStore {

    private static final Logger log = LoggerFactory.getLogger(AlertRuleStore.class);

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(SerializationFeature.INDENT_OUTPUT);

    private final Path rulesPath;

    public AlertRuleStore(Path dataDirectory) {
        this.rulesPath = dataDirectory.resolve("alerts").resolve("rules.json");
    }

    /** Returns true if the rules file has ever been written. */
    public boolean exists() {
        return Files.exists(rulesPath);
    }

    /** Load persisted rules, or an empty list if never saved. */
    public List<AlertRule> load() {
        if (!exists()) return new ArrayList<>();
        try {
            byte[] bytes = Files.readAllBytes(rulesPath);
            List<AlertRule> rules = MAPPER.readValue(bytes,
                    new TypeReference<List<AlertRule>>() {});
            return rules != null ? rules : new ArrayList<>();
        } catch (Exception e) {
            log.warn("Could not load alert rules — returning empty: {}", e.getMessage());
            return new ArrayList<>();
        }
    }

    /** Atomically persist the rules to disk. Returns true on success. */
    public synchronized boolean save(List<AlertRule> rules) {
        try {
            Files.createDirectories(rulesPath.getParent());
            byte[] json = MAPPER.writeValueAsBytes(rules);
            Path tmp = rulesPath.resolveSibling(rulesPath.getFileName() + ".tmp");
            Files.write(tmp, json,
                    java.nio.file.StandardOpenOption.CREATE,
                    java.nio.file.StandardOpenOption.TRUNCATE_EXISTING,
                    java.nio.file.StandardOpenOption.SYNC);
            Files.move(tmp, rulesPath, StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE);
            try {
                Files.setPosixFilePermissions(rulesPath, java.util.EnumSet.of(
                        java.nio.file.attribute.PosixFilePermission.OWNER_READ,
                        java.nio.file.attribute.PosixFilePermission.OWNER_WRITE));
            } catch (UnsupportedOperationException ignored) { /* Windows */ }
            return true;
        } catch (Exception e) {
            log.warn("Could not save alert rules: {}", e.getMessage());
            return false;
        }
    }

    public Path getRulesPath() { return rulesPath; }
}
