package com.agency.mtacontrol.service.sync;

import com.agency.mtacontrol.model.TeamSyncConfig;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Handles persistence of team sync configuration to local JSON file.
 */
public class TeamSyncConfigStore {

    private static final Logger log = LoggerFactory.getLogger(TeamSyncConfigStore.class);
    private static final String FILENAME = "team-sync.json";

    private final Path configPath;
    private final ObjectMapper jsonMapper;

    public TeamSyncConfigStore(Path appDataDir) {
        this.configPath = appDataDir.resolve(FILENAME);
        this.jsonMapper = new ObjectMapper();
        this.jsonMapper.registerModule(new JavaTimeModule());
        this.jsonMapper.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        this.jsonMapper.enable(SerializationFeature.INDENT_OUTPUT);
    }

    public boolean exists() {
        return Files.exists(configPath);
    }

    public TeamSyncConfig load() throws IOException {
        if (!exists()) {
            throw new IllegalStateException("Team sync config does not exist");
        }
        TeamSyncConfig config = jsonMapper.readValue(configPath.toFile(), TeamSyncConfig.class);
        log.debug("Team sync config loaded from {}", configPath);
        return config;
    }

    public void save(TeamSyncConfig config) throws IOException {
        // Fail at save time, not at next app restart — the user gets an
        // immediate, actionable error when they type a prod bucket name
        // into a preview install's Settings.
        S3SyncService.validateBucketForChannel(config.getBucket());

        Files.createDirectories(configPath.getParent());
        jsonMapper.writeValue(configPath.toFile(), config);
        log.debug("Team sync config saved to {}", configPath);
    }

    public void delete() throws IOException {
        Files.deleteIfExists(configPath);
        log.info("Team sync config deleted");
    }

    public Path getConfigPath() {
        return configPath;
    }
}
