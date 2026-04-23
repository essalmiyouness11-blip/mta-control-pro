package com.agency.mtacontrol.security;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermission;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.EnumSet;
import java.util.Set;

/**
 * Per-user encryption key store (v2 architecture).
 *
 * <p>In v1 every user's workspace + personal vault was encrypted with the
 * shared team master password. That meant any teammate with the master
 * password could decrypt everyone's personal files — no real privacy, and
 * admin audit access was indistinguishable from a silent snoop.
 *
 * <p>In v2 each user has their own random 256-bit AES key (the "personal
 * key") that encrypts their personal files exclusively. The personal key
 * itself is stored at {@code users/<username>/personal.key.enc}, <b>wrapped
 * twice</b>:
 * <ul>
 *   <li><b>user wrap</b> — the personal key encrypted with the user's own
 *       login password. Only the user themselves can open this lane.</li>
 *   <li><b>admin wrap</b> — the personal key encrypted with a team-wide admin
 *       recovery password. Admins use this lane for audited break-glass
 *       access (every such access writes a user-visible audit entry).</li>
 * </ul>
 *
 * <p>This class provides the primitives — generate, wrap, unwrap, save, load.
 * It deliberately does NOT know about login flows, session state, or the
 * audit log. Those live in their respective layers and call in here.
 *
 * <p><b>On-disk format</b> (YAML, not itself encrypted — the sensitive data
 * sits inside the base64-wrapped ciphertext blobs):
 * <pre>
 * version: 1
 * username: bob
 * userWrap: "<base64 of AES-GCM(personalKey, userPassword)>"
 * adminWrap: "<base64 of AES-GCM(personalKey, adminRecoveryPassword)>"
 * createdAt: "2026-04-22T14:30:00Z"
 * </pre>
 *
 * <p>The file is written atomically (write-temp + atomic-move) and marked
 * owner-only (POSIX 0600) when the OS supports it.
 */
public final class PersonalKeyService {

    private static final Logger log = LoggerFactory.getLogger(PersonalKeyService.class);

    /** 256-bit AES key length — matches {@link CryptoEngine}'s keyspec. */
    public static final int PERSONAL_KEY_LENGTH_BYTES = 32;

    private static final String FILE_NAME = "personal.key.enc";
    private static final int CURRENT_FILE_VERSION = 1;

    private static final Set<PosixFilePermission> SECURE_FILE_PERMS = EnumSet.of(
            PosixFilePermission.OWNER_READ,
            PosixFilePermission.OWNER_WRITE);

    private final CryptoEngine cryptoEngine;
    private final ObjectMapper yamlMapper;
    private final Path vaultDirectory;
    private final SecureRandom secureRandom;

    public PersonalKeyService(Path vaultDirectory) {
        this.vaultDirectory = vaultDirectory;
        this.cryptoEngine = new CryptoEngine();
        this.secureRandom = new SecureRandom();

        // Tolerate larger YAML (matches VaultService's config).
        org.yaml.snakeyaml.LoaderOptions loaderOptions = new org.yaml.snakeyaml.LoaderOptions();
        loaderOptions.setCodePointLimit(64 * 1024 * 1024);
        YAMLFactory yamlFactory = YAMLFactory.builder()
                .loaderOptions(loaderOptions)
                .build();
        this.yamlMapper = new ObjectMapper(yamlFactory);
        this.yamlMapper.registerModule(new JavaTimeModule());
        this.yamlMapper.disable(com.fasterxml.jackson.databind.SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    }

    // ==================== Path + existence ====================

    /** Path to a user's personal key file (may or may not exist). */
    public Path getPersonalKeyPath(String username) {
        if (username == null || username.isBlank()) {
            throw new IllegalArgumentException("username required");
        }
        String safe = username.replaceAll("[^A-Za-z0-9._-]", "_");
        return vaultDirectory.resolve("users").resolve(safe).resolve(FILE_NAME);
    }

    /** True if a personal key file already exists for this user. */
    public boolean personalKeyExists(String username) {
        return Files.exists(getPersonalKeyPath(username));
    }

    // ==================== Generate ====================

    /** Generate a fresh random 256-bit personal key. Caller owns the byte[]
     *  and is responsible for wiping it after use via {@link #wipe(byte[])}. */
    public byte[] generatePersonalKey() {
        byte[] key = new byte[PERSONAL_KEY_LENGTH_BYTES];
        secureRandom.nextBytes(key);
        return key;
    }

    // ==================== Save (first-time setup) ====================

    /**
     * Create a new personal-key file for the user, dual-wrapped with their
     * login password and the team admin recovery password. Atomic write +
     * owner-only permissions.
     *
     * @throws IllegalStateException if a key file already exists (use
     *         {@link #rotatePersonalKey} to replace it explicitly).
     */
    public void savePersonalKey(String username,
                                 byte[] personalKey,
                                 char[] userPassword,
                                 char[] adminRecoveryPassword) throws IOException {
        if (personalKey == null || personalKey.length != PERSONAL_KEY_LENGTH_BYTES) {
            throw new IllegalArgumentException("personal key must be " + PERSONAL_KEY_LENGTH_BYTES + " bytes");
        }
        if (personalKeyExists(username)) {
            throw new IllegalStateException("personal key already exists for '" + username + "' — use rotatePersonalKey()");
        }
        writeKeyFileAtomically(username, personalKey, userPassword, adminRecoveryPassword);
        log.info("Personal key created for user '{}'", username);
    }

    /** Overwrite an existing personal-key file with a fresh key and fresh
     *  wraps. Called during password change or when rotating keys. */
    public void rotatePersonalKey(String username,
                                   byte[] newPersonalKey,
                                   char[] userPassword,
                                   char[] adminRecoveryPassword) throws IOException {
        writeKeyFileAtomically(username, newPersonalKey, userPassword, adminRecoveryPassword);
        log.info("Personal key rotated for user '{}'", username);
    }

    // ==================== Load / unwrap ====================

    /**
     * Unwrap the user's personal key using their own login password. Returns
     * the raw 32-byte key; caller owns it and must wipe after use.
     *
     * @throws SecurityException if the password is wrong (or the file is
     *         corrupted — indistinguishable on purpose).
     */
    public byte[] unwrapWithUserPassword(String username, char[] userPassword)
            throws IOException, SecurityException {
        PersonalKeyFile file = readKeyFile(username);
        byte[] wrapped = Base64.getDecoder().decode(file.userWrap);
        try {
            return cryptoEngine.decrypt(wrapped, userPassword);
        } catch (Exception e) {
            throw new SecurityException("Unable to unwrap personal key with user password", e);
        }
    }

    /**
     * Unwrap the user's personal key using the team admin recovery password.
     * Intended for audited break-glass access only — every caller MUST emit
     * an audit entry before or after invoking this, visible to the subject user.
     */
    public byte[] unwrapWithAdminRecovery(String username, char[] adminRecoveryPassword)
            throws IOException, SecurityException {
        PersonalKeyFile file = readKeyFile(username);
        byte[] wrapped = Base64.getDecoder().decode(file.adminWrap);
        try {
            return cryptoEngine.decrypt(wrapped, adminRecoveryPassword);
        } catch (Exception e) {
            throw new SecurityException("Unable to unwrap personal key with admin recovery password", e);
        }
    }

    // ==================== Memory hygiene ====================

    /** Zero-fill a byte[] holding key material, for defense against heap dumps. */
    public static void wipe(byte[] key) {
        if (key != null) java.util.Arrays.fill(key, (byte) 0);
    }

    // ==================== Internals ====================

    private void writeKeyFileAtomically(String username,
                                         byte[] personalKey,
                                         char[] userPassword,
                                         char[] adminRecoveryPassword) throws IOException {
        if (userPassword == null || userPassword.length == 0) {
            throw new IllegalArgumentException("user password required");
        }
        if (adminRecoveryPassword == null || adminRecoveryPassword.length == 0) {
            throw new IllegalArgumentException("admin recovery password required");
        }
        byte[] userWrapped = cryptoEngine.encrypt(personalKey, userPassword);
        byte[] adminWrapped = cryptoEngine.encrypt(personalKey, adminRecoveryPassword);

        PersonalKeyFile file = new PersonalKeyFile();
        file.version = CURRENT_FILE_VERSION;
        file.username = username;
        file.userWrap = Base64.getEncoder().encodeToString(userWrapped);
        file.adminWrap = Base64.getEncoder().encodeToString(adminWrapped);
        file.createdAt = Instant.now();

        Path path = getPersonalKeyPath(username);
        Files.createDirectories(path.getParent());

        byte[] yaml = yamlMapper.writeValueAsBytes(file);
        Path tempPath = path.resolveSibling(FILE_NAME + ".tmp");
        try {
            Files.write(tempPath, yaml,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.TRUNCATE_EXISTING,
                    StandardOpenOption.SYNC);
            try { Files.setPosixFilePermissions(tempPath, SECURE_FILE_PERMS); }
            catch (UnsupportedOperationException ignored) { /* Windows */ }

            Files.move(tempPath, path,
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE);

            try { Files.setPosixFilePermissions(path, SECURE_FILE_PERMS); }
            catch (UnsupportedOperationException ignored) { /* Windows */ }

            // Fire-and-forget S3 push so this key follows the user to other
            // machines. No-op when sync isn't active.
            com.agency.mtacontrol.service.sync.PersonalFileSyncHook.pushAfterLocalWrite(
                    username, FILE_NAME, yaml, path);
        } catch (Exception e) {
            Files.deleteIfExists(tempPath);
            throw e;
        } finally {
            // Wipe any transient buffers that held plaintext-equivalent material.
            java.util.Arrays.fill(userWrapped, (byte) 0);
            java.util.Arrays.fill(adminWrapped, (byte) 0);
        }
    }

    private PersonalKeyFile readKeyFile(String username) throws IOException {
        Path path = getPersonalKeyPath(username);
        if (!Files.exists(path)) {
            throw new java.nio.file.NoSuchFileException("No personal key for user '" + username + "'");
        }
        PersonalKeyFile file = yamlMapper.readValue(path.toFile(), PersonalKeyFile.class);
        if (file.username != null && !file.username.equals(username)) {
            throw new SecurityException("personal-key filename/username mismatch for '" + username + "'");
        }
        return file;
    }

    // ==================== On-disk DTO ====================

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class PersonalKeyFile {
        public int version;
        public String username;
        /** base64 of AES-GCM(personalKey, userLoginPassword). */
        public String userWrap;
        /** base64 of AES-GCM(personalKey, adminRecoveryPassword). */
        public String adminWrap;
        public Instant createdAt;
    }
}
