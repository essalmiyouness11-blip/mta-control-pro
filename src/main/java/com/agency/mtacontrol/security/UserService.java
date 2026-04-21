package com.agency.mtacontrol.security;

import com.agency.mtacontrol.model.User;
import com.agency.mtacontrol.model.UserVault;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * Service for managing users in the separate users vault.
 */
public class UserService {

    private static final Logger log = LoggerFactory.getLogger(UserService.class);
    private static final String USERS_VAULT_FILENAME = "users.enc";

    private static final int PBKDF2_ITERATIONS = 600_000;
    private static final int KEY_LENGTH = 256;
    private static final int SALT_LENGTH = 16;

    private final CryptoEngine cryptoEngine;
    private final ObjectMapper yamlMapper;
    private final Path vaultDirectory;
    private final SecureRandom secureRandom;

    private UserVault currentUserVault;
    private char[] masterPassword;
    private Runnable onSaveCallback;
    private java.time.Instant lastSavedAt;
    private java.time.Instant lastSyncedAt;

    public UserService(Path vaultDirectory) {
        this.vaultDirectory = vaultDirectory;
        this.cryptoEngine = new CryptoEngine();
        this.secureRandom = new SecureRandom();
        // SnakeYAML's default 3 MB code-point limit is too small for multi-team
        // user vaults. Raise to 64 MB.
        org.yaml.snakeyaml.LoaderOptions loaderOptions = new org.yaml.snakeyaml.LoaderOptions();
        loaderOptions.setCodePointLimit(64 * 1024 * 1024);
        YAMLFactory yamlFactory = YAMLFactory.builder()
                .loaderOptions(loaderOptions)
                .build();
        this.yamlMapper = new ObjectMapper(yamlFactory);
        this.yamlMapper.registerModule(new JavaTimeModule());
        this.yamlMapper.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    }

    /**
     * Returns the path to the users vault file.
     */
    public Path getUsersVaultPath() {
        return vaultDirectory.resolve(USERS_VAULT_FILENAME);
    }

    /**
     * Checks if users vault exists.
     */
    public boolean usersVaultExists() {
        return Files.exists(getUsersVaultPath());
    }

    /**
     * Creates users vault with an initial admin user.
     */
    public UserVault createUsersVault(char[] masterPassword, String adminUsername, char[] adminPassword)
            throws IOException {

        if (usersVaultExists()) {
            throw new IllegalStateException("Users vault already exists");
        }

        Files.createDirectories(vaultDirectory);

        UserVault vault = new UserVault();

        // Create admin user
        User admin = new User(adminUsername, "Administrator", User.Role.ADMIN);

        // Hash admin password
        UserVault.UserEntry entry = createUserEntry(admin, adminPassword);
        vault.addUser(entry);

        this.masterPassword = Arrays.copyOf(masterPassword, masterPassword.length);
        saveUsersVault(vault, masterPassword);

        this.currentUserVault = vault;

        log.info("Users vault created with admin user: {}", adminUsername);
        return vault;
    }

    /**
     * Opens the users vault.
     */
    public UserVault openUsersVault(char[] masterPassword) throws IOException {
        if (!usersVaultExists()) {
            throw new IllegalStateException("Users vault does not exist");
        }

        byte[] encrypted = Files.readAllBytes(getUsersVaultPath());

        try {
            byte[] decrypted = cryptoEngine.decrypt(encrypted, masterPassword);
            UserVault vault = yamlMapper.readValue(decrypted, UserVault.class);

            this.masterPassword = Arrays.copyOf(masterPassword, masterPassword.length);
            this.currentUserVault = vault;

            SecureMemory.wipe(decrypted);

            log.info("Users vault opened, {} users loaded", vault.getUsers().size());
            return vault;

        } catch (Exception e) {
            log.error("Failed to open users vault", e);
            throw new SecurityException("Invalid password or corrupted users vault", e);
        }
    }

    /**
     * Reloads the users vault from disk using the stored master password.
     * Used after background sync pulls a newer users vault from S3.
     * Returns the reloaded UserVault, or null if reload fails.
     */
    public UserVault reloadFromDisk() {
        if (masterPassword == null) {
            log.warn("Cannot reload users vault: no stored password");
            return null;
        }
        try {
            byte[] encrypted = Files.readAllBytes(getUsersVaultPath());
            byte[] decrypted = cryptoEngine.decrypt(encrypted, masterPassword);
            UserVault vault = yamlMapper.readValue(decrypted, UserVault.class);
            SecureMemory.wipe(decrypted);
            this.currentUserVault = vault;
            log.info("Users vault reloaded from disk after remote sync ({} users)", vault.getUsers().size());
            return vault;
        } catch (Exception e) {
            log.error("Failed to reload users vault from disk", e);
            return null;
        }
    }

    /**
     * Authenticates a user with username and password.
     */
    public Optional<User> authenticate(String username, char[] password) {
        if (currentUserVault == null) {
            throw new IllegalStateException("Users vault not open");
        }

        Optional<UserVault.UserEntry> entryOpt = currentUserVault.findByUsername(username);
        if (entryOpt.isEmpty()) {
            log.warn("Authentication failed: user not found: {}", username);
            return Optional.empty();
        }

        UserVault.UserEntry entry = entryOpt.get();

        if (!verifyPassword(password, entry.getPasswordHash(), entry.getPasswordSalt())) {
            log.warn("Authentication failed: invalid password for user: {}", username);
            return Optional.empty();
        }

        if (!entry.getUser().isActive()) {
            log.warn("Authentication failed: user is inactive: {}", username);
            return Optional.empty();
        }

        log.info("User authenticated: {}", username);
        return Optional.of(entry.getUser());
    }

    /**
     * Creates a new user.
     */
    public User createUser(String username, String displayName, User.Role role, char[] password)
            throws IOException {

        if (currentUserVault == null) {
            throw new IllegalStateException("Users vault not open");
        }

        if (currentUserVault.findByUsername(username).isPresent()) {
            throw new IllegalArgumentException("Username already exists: " + username);
        }

        User user = new User(username, displayName, role);
        UserVault.UserEntry entry = createUserEntry(user, password);
        currentUserVault.addUser(entry);

        saveCurrentUsersVault();

        log.info("User created: {} ({})", username, role);
        return user;
    }

    /**
     * Changes a user's password.
     */
    public void changeUserPassword(String userId, char[] newPassword) throws IOException {
        if (currentUserVault == null) {
            throw new IllegalStateException("Users vault not open");
        }

        Optional<UserVault.UserEntry> entryOpt = currentUserVault.findById(userId);
        if (entryOpt.isEmpty()) {
            throw new IllegalArgumentException("User not found: " + userId);
        }

        UserVault.UserEntry entry = entryOpt.get();

        // Generate new salt and hash
        byte[] salt = new byte[SALT_LENGTH];
        secureRandom.nextBytes(salt);
        byte[] hash = hashPassword(newPassword, salt);

        entry.setPasswordSalt(salt);
        entry.setPasswordHash(hash);

        saveCurrentUsersVault();

        log.info("Password changed for user: {}", entry.getUser().getUsername());
    }

    /**
     * Updates a user's profile.
     */
    public void updateUser(User updatedUser) throws IOException {
        if (currentUserVault == null) {
            throw new IllegalStateException("Users vault not open");
        }

        Optional<UserVault.UserEntry> entryOpt = currentUserVault.findById(updatedUser.getId());
        if (entryOpt.isEmpty()) {
            throw new IllegalArgumentException("User not found: " + updatedUser.getId());
        }

        entryOpt.get().setUser(updatedUser);
        saveCurrentUsersVault();

        log.info("User updated: {}", updatedUser.getUsername());
    }

    /**
     * Deactivates a user.
     */
    public void deactivateUser(String userId) throws IOException {
        if (currentUserVault == null) {
            throw new IllegalStateException("Users vault not open");
        }

        Optional<UserVault.UserEntry> entryOpt = currentUserVault.findById(userId);
        if (entryOpt.isEmpty()) {
            throw new IllegalArgumentException("User not found: " + userId);
        }

        entryOpt.get().getUser().setActive(false);
        saveCurrentUsersVault();

        log.info("User deactivated: {}", entryOpt.get().getUser().getUsername());
    }

    /**
     * Permanently deletes a user from the vault.
     */
    public void deleteUser(String userId) throws IOException {
        if (currentUserVault == null) {
            throw new IllegalStateException("Users vault not open");
        }

        Optional<UserVault.UserEntry> entryOpt = currentUserVault.findById(userId);
        if (entryOpt.isEmpty()) {
            throw new IllegalArgumentException("User not found: " + userId);
        }

        String username = entryOpt.get().getUser().getUsername();
        currentUserVault.removeUser(userId);
        saveCurrentUsersVault();

        log.info("User deleted: {}", username);
    }

    /**
     * Generates an activation code for a user and stores it on the user record.
     */
    public String generateActivationCode(String userId, char[] userPassword,
                                          com.agency.mtacontrol.model.TeamSyncConfig syncConfig) throws Exception {
        if (currentUserVault == null || masterPassword == null) {
            throw new IllegalStateException("Users vault not open");
        }
        Optional<UserVault.UserEntry> entryOpt = currentUserVault.findById(userId);
        if (entryOpt.isEmpty()) {
            throw new IllegalArgumentException("User not found: " + userId);
        }

        User user = entryOpt.get().getUser();
        String roleName = user.getRole() != null ? user.getRole().name() : "OPERATOR";

        // Generate code with username + role + master password embedded
        String code = com.agency.mtacontrol.service.sync.ActivationCodeService.generateCode(
                syncConfig, user.getUsername(), roleName, masterPassword);

        user.setActivationCode(code);
        user.setActivationCodeExpiry(java.time.Instant.now().plus(7, java.time.temporal.ChronoUnit.DAYS));
        user.setActivated(false);
        saveCurrentUsersVault();

        log.info("Generated activation code for user: {}", user.getUsername());
        return code;
    }

    /**
     * Marks a user as activated and clears the activation code.
     */
    public void markActivated(String userId) throws IOException {
        if (currentUserVault == null) {
            throw new IllegalStateException("Users vault not open");
        }
        Optional<UserVault.UserEntry> entryOpt = currentUserVault.findById(userId);
        if (entryOpt.isEmpty()) return;

        User user = entryOpt.get().getUser();
        user.setActivated(true);
        user.setActivationCode(null);
        user.setActivationCodeExpiry(null);
        saveCurrentUsersVault();

        log.info("User activated: {}", user.getUsername());
    }

    /**
     * Returns all users.
     */
    public List<User> getAllUsers() {
        if (currentUserVault == null) {
            throw new IllegalStateException("Users vault not open");
        }
        return currentUserVault.getAllUsers();
    }

    public boolean hasUnsyncedChanges() {
        return lastSavedAt != null && (lastSyncedAt == null || lastSavedAt.isAfter(lastSyncedAt));
    }

    public void markSynced() {
        this.lastSyncedAt = java.time.Instant.now();
    }

    /**
     * Sets a callback to be invoked after each successful users vault save.
     * Used by the sync layer to push changes to S3.
     */
    public void setOnSaveCallback(Runnable callback) {
        this.onSaveCallback = callback;
    }

    /**
     * Returns the raw encrypted users vault file bytes (for S3 upload).
     */
    public byte[] getEncryptedUsersVaultBytes() throws IOException {
        return Files.readAllBytes(getUsersVaultPath());
    }

    /**
     * Replaces the local users vault file with downloaded bytes (from S3 pull).
     * Keeps one backup (.pre-sync) before overwriting, then uses atomic write.
     */
    public void replaceUsersVaultFile(byte[] encryptedBytes) throws IOException {
        Path vaultPath = getUsersVaultPath();
        Path backupPath = vaultDirectory.resolve(USERS_VAULT_FILENAME + ".pre-sync");
        Path tempPath = vaultDirectory.resolve(USERS_VAULT_FILENAME + ".sync-tmp");

        try {
            // Backup current users vault before replacing
            if (Files.exists(vaultPath)) {
                Files.copy(vaultPath, backupPath, StandardCopyOption.REPLACE_EXISTING);
                log.debug("Users vault backed up to {}", backupPath.getFileName());
            }

            Files.write(tempPath, encryptedBytes,
                    StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.SYNC);
            Files.move(tempPath, vaultPath, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            log.info("Users vault file replaced from sync (backup at {})", backupPath.getFileName());
        } finally {
            Files.deleteIfExists(tempPath);
        }
    }

    /**
     * Locks the users vault.
     */
    public void lock() {
        if (masterPassword != null) {
            SecureMemory.wipe(masterPassword);
            masterPassword = null;
        }
        currentUserVault = null;
        log.info("Users vault locked");
    }

    // Private helper methods

    private UserVault.UserEntry createUserEntry(User user, char[] password) {
        byte[] salt = new byte[SALT_LENGTH];
        secureRandom.nextBytes(salt);
        byte[] hash = hashPassword(password, salt);

        UserVault.UserEntry entry = new UserVault.UserEntry();
        entry.setUser(user);
        entry.setPasswordSalt(salt);
        entry.setPasswordHash(hash);

        return entry;
    }

    private byte[] hashPassword(char[] password, byte[] salt) {
        try {
            PBEKeySpec spec = new PBEKeySpec(password, salt, PBKDF2_ITERATIONS, KEY_LENGTH);
            SecretKeyFactory factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
            byte[] hash = factory.generateSecret(spec).getEncoded();
            spec.clearPassword();
            return hash;
        } catch (Exception e) {
            throw new SecurityException("Password hashing failed", e);
        }
    }

    private boolean verifyPassword(char[] password, byte[] storedHash, byte[] salt) {
        byte[] computedHash = hashPassword(password, salt);
        boolean match = Arrays.equals(computedHash, storedHash);
        SecureMemory.wipe(computedHash);
        return match;
    }

    private void saveUsersVault(UserVault vault, char[] password) throws IOException {
        vault.markModified();

        byte[] yamlData = yamlMapper.writeValueAsBytes(vault);
        byte[] encrypted = cryptoEngine.encrypt(yamlData, password);

        Path vaultPath = getUsersVaultPath();
        Path tempPath = vaultDirectory.resolve(USERS_VAULT_FILENAME + ".tmp");

        try {
            Files.write(tempPath, encrypted,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.TRUNCATE_EXISTING,
                    StandardOpenOption.SYNC);

            Files.move(tempPath, vaultPath,
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE);

            // Notify sync layer
            if (onSaveCallback != null) {
                try {
                    onSaveCallback.run();
                } catch (Exception cb) {
                    log.warn("Post-save callback failed", cb);
                }
            }

        } finally {
            Files.deleteIfExists(tempPath);
            SecureMemory.wipe(yamlData);
        }
    }

    private void saveCurrentUsersVault() throws IOException {
        if (currentUserVault == null || masterPassword == null) {
            throw new IllegalStateException("Users vault not open");
        }
        saveUsersVault(currentUserVault, masterPassword);
        this.lastSavedAt = java.time.Instant.now();
    }
}
