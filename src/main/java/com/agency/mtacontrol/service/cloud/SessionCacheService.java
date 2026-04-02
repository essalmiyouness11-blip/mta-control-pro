package com.agency.mtacontrol.service.cloud;

import com.agency.mtacontrol.security.CryptoEngine;
import com.agency.mtacontrol.security.SecureMemory;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Instant;
import java.util.Set;

/**
 * Encrypted session cache for AWS STS temporary credentials.
 * Persists session credentials to disk using AES-256-GCM so they
 * survive app restarts until their natural expiration.
 *
 * Security:
 * - AES-256-GCM encryption with PBKDF2 key derivation (600k iterations)
 * - Separate pepper from vault encryption (isolated key space)
 * - File permissions: owner-only (0600)
 * - Auto-cleanup of expired sessions
 * - Credentials wiped from memory after serialization
 */
public class SessionCacheService {

    private static final Logger log = LoggerFactory.getLogger(SessionCacheService.class);

    private static final String FILE_PREFIX = "aws-session-";
    private static final String FILE_SUFFIX = ".enc";

    // Separate pepper from MasterPasswordStore — isolate key spaces
    // ASCII: "MTA-Session-Cache-Key-Encrypt-V1"
    private static final byte[] SESSION_PEPPER = {
            (byte) 0x4D, (byte) 0x54, (byte) 0x41, (byte) 0x2D,
            (byte) 0x53, (byte) 0x65, (byte) 0x73, (byte) 0x73,
            (byte) 0x69, (byte) 0x6F, (byte) 0x6E, (byte) 0x2D,
            (byte) 0x43, (byte) 0x61, (byte) 0x63, (byte) 0x68,
            (byte) 0x65, (byte) 0x2D, (byte) 0x4B, (byte) 0x65,
            (byte) 0x79, (byte) 0x2D, (byte) 0x45, (byte) 0x6E,
            (byte) 0x63, (byte) 0x72, (byte) 0x79, (byte) 0x70,
            (byte) 0x74, (byte) 0x2D, (byte) 0x56, (byte) 0x31
    };

    private final Path cacheDirectory;
    private final CryptoEngine cryptoEngine;
    private final ObjectMapper objectMapper;
    private String currentUsername;

    public SessionCacheService(Path dataDirectory) {
        this.cacheDirectory = dataDirectory;
        this.cryptoEngine = new CryptoEngine();
        this.objectMapper = new ObjectMapper();
    }

    /**
     * Set the current username for session ownership tracking.
     * Sessions created by a different user will not be restored.
     */
    public void setCurrentUsername(String username) {
        this.currentUsername = username;
    }

    /**
     * Delete ALL cached sessions (used on user switch to prevent session leakage).
     */
    public void clearAllSessions() {
        try {
            if (!Files.isDirectory(cacheDirectory)) return;
            try (var stream = Files.list(cacheDirectory)) {
                stream.filter(p -> p.getFileName().toString().startsWith(FILE_PREFIX)
                                && p.getFileName().toString().endsWith(FILE_SUFFIX))
                      .forEach(p -> {
                          try { Files.deleteIfExists(p); } catch (IOException ignored) {}
                      });
            }
            log.info("Cleared all cached AWS sessions (user switch)");
        } catch (IOException e) {
            log.warn("Failed to clear session caches: {}", e.getMessage());
        }
    }

    /**
     * Saves session credentials to an encrypted file on disk.
     */
    public void saveSession(String accountId, AWSSessionManager.SessionCredentials session) {
        if (accountId == null || session == null || session.getExpiration() == null) {
            return;
        }

        try {
            Files.createDirectories(cacheDirectory);

            // Serialize to JSON
            ObjectNode json = objectMapper.createObjectNode();
            json.put("accessKeyId", session.getAccessKeyId());
            json.put("secretAccessKey", session.getSecretAccessKey());
            json.put("sessionToken", session.getSessionToken());
            json.put("expiration", session.getExpiration().toString());
            if (session.getAssumedRoleArn() != null) {
                json.put("assumedRoleArn", session.getAssumedRoleArn());
            }
            if (session.getAssumedRoleId() != null) {
                json.put("assumedRoleId", session.getAssumedRoleId());
            }
            // Track session owner for isolation
            if (currentUsername != null) {
                json.put("owner", currentUsername);
            }

            byte[] plaintext = objectMapper.writeValueAsBytes(json);
            char[] key = deriveKey();

            try {
                byte[] encrypted = cryptoEngine.encrypt(plaintext, key);
                Path cachePath = getCachePath(accountId);
                Files.write(cachePath, encrypted);
                setRestrictivePermissions(cachePath);
                log.info("Saved encrypted session cache for account: {}", accountId);
            } finally {
                SecureMemory.wipe(plaintext);
                SecureMemory.wipe(key);
            }
        } catch (Exception e) {
            log.warn("Failed to save session cache for account {}: {}", accountId, e.getMessage());
        }
    }

    /**
     * Loads session credentials from an encrypted cache file.
     * Returns null if no cache exists, the session has expired, or decryption fails.
     */
    public AWSSessionManager.SessionCredentials loadSession(String accountId) {
        if (accountId == null) return null;

        Path cachePath = getCachePath(accountId);
        if (!Files.exists(cachePath)) {
            return null;
        }

        char[] key = deriveKey();
        try {
            byte[] encrypted = Files.readAllBytes(cachePath);
            byte[] plaintext = cryptoEngine.decrypt(encrypted, key);

            try {
                JsonNode json = objectMapper.readTree(plaintext);

                // Parse expiration first — check if still valid
                String expirationStr = json.get("expiration").asText();
                Instant expiration = Instant.parse(expirationStr);

                if (Instant.now().isAfter(expiration)) {
                    log.info("Cached session expired for account: {}, deleting", accountId);
                    deleteSession(accountId);
                    return null;
                }

                // Check session ownership — reject sessions from different users
                if (currentUsername != null) {
                    if (!json.has("owner")) {
                        // Legacy session without ownership — reject for safety
                        log.warn("Session cache for account {} has no owner tag — rejecting (current user: '{}')",
                                accountId, currentUsername);
                        deleteSession(accountId);
                        return null;
                    }
                    String owner = json.get("owner").asText();
                    if (!currentUsername.equals(owner)) {
                        log.warn("Session cache for account {} belongs to '{}', current user is '{}' — rejecting",
                                accountId, owner, currentUsername);
                        deleteSession(accountId);
                        return null;
                    }
                }

                // Build session credentials
                AWSSessionManager.SessionCredentials session = new AWSSessionManager.SessionCredentials();
                session.setAccessKeyId(json.get("accessKeyId").asText());
                session.setSecretAccessKey(json.get("secretAccessKey").asText());
                session.setSessionToken(json.get("sessionToken").asText());
                session.setExpiration(expiration);

                if (json.has("assumedRoleArn")) {
                    session.setAssumedRoleArn(json.get("assumedRoleArn").asText());
                }
                if (json.has("assumedRoleId")) {
                    session.setAssumedRoleId(json.get("assumedRoleId").asText());
                }

                log.info("Restored cached session for account: {} (expires: {})", accountId, expiration);
                return session;

            } finally {
                SecureMemory.wipe(plaintext);
            }
        } catch (Exception e) {
            log.warn("Failed to load session cache for account {}: {}", accountId, e.getMessage());
            // Corrupted or invalid — delete the bad cache file
            deleteSession(accountId);
            return null;
        } finally {
            SecureMemory.wipe(key);
        }
    }

    /**
     * Deletes the cached session file for an account.
     */
    public void deleteSession(String accountId) {
        if (accountId == null) return;

        try {
            Path cachePath = getCachePath(accountId);
            if (Files.deleteIfExists(cachePath)) {
                log.info("Deleted session cache for account: {}", accountId);
            }
        } catch (IOException e) {
            log.warn("Failed to delete session cache for account {}: {}", accountId, e.getMessage());
        }
    }

    /**
     * Scans the cache directory and deletes any expired session files.
     * Should be called at app startup.
     */
    public void cleanupExpired() {
        try {
            if (!Files.isDirectory(cacheDirectory)) return;

            try (DirectoryStream<Path> stream = Files.newDirectoryStream(
                    cacheDirectory, FILE_PREFIX + "*" + FILE_SUFFIX)) {
                for (Path file : stream) {
                    String filename = file.getFileName().toString();
                    String accountId = filename
                            .replace(FILE_PREFIX, "")
                            .replace(FILE_SUFFIX, "");

                    // Try to load — loadSession auto-deletes expired ones
                    AWSSessionManager.SessionCredentials session = loadSession(accountId);
                    if (session != null) {
                        // Still valid — wipe the loaded credentials (we don't need them yet)
                        session.wipe();
                    }
                }
            }
        } catch (IOException e) {
            log.warn("Failed to cleanup expired session caches: {}", e.getMessage());
        }
    }

    private Path getCachePath(String accountId) {
        return cacheDirectory.resolve(FILE_PREFIX + accountId + FILE_SUFFIX);
    }

    private char[] deriveKey() {
        return new String(SESSION_PEPPER, StandardCharsets.ISO_8859_1).toCharArray();
    }

    private void setRestrictivePermissions(Path path) {
        try {
            if (path.getFileSystem().supportedFileAttributeViews().contains("posix")) {
                Set<PosixFilePermission> perms = PosixFilePermissions.fromString("rw-------");
                Files.setPosixFilePermissions(path, perms);
            }
        } catch (Exception e) {
            log.debug("Could not set restrictive permissions on {}: {}", path, e.getMessage());
        }
    }
}
