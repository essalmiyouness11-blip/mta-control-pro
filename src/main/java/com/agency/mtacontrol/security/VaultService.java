package com.agency.mtacontrol.security;

import com.agency.mtacontrol.model.PersonalVault;
import com.agency.mtacontrol.model.UserWorkspace;
import com.agency.mtacontrol.model.Vault;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.SerializationFeature;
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
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.Set;

/**
 * Service for managing the encrypted YAML vault.
 * Implements atomic persistence as per specification.
 *
 * Security features:
 * - Secure file permissions (owner-only access)
 * - Audit logging for sensitive operations
 * - Integrity verification for imports
 * - Secure memory handling
 */
public class VaultService {

    private static final Logger log = LoggerFactory.getLogger(VaultService.class);
    private static final String VAULT_FILENAME = "vault.enc";
    private static final String USERS_VAULT_FILENAME = "users.enc";

    // Security: Restrictive file permissions (owner read/write only)
    private static final Set<PosixFilePermission> SECURE_FILE_PERMISSIONS = EnumSet.of(
            PosixFilePermission.OWNER_READ,
            PosixFilePermission.OWNER_WRITE
    );

    private final CryptoEngine cryptoEngine;
    private final ObjectMapper yamlMapper;
    private final Path vaultDirectory;
    private final AuditLogger auditLogger;

    private Vault currentVault;
    private char[] currentPassword;
    private Runnable onSaveCallback;

    public VaultService(Path vaultDirectory) {
        this.vaultDirectory = vaultDirectory;
        this.cryptoEngine = new CryptoEngine();
        // SnakeYAML's default code-point limit is 3 MB — too small for a vault
        // that accumulates many cloud accounts, DNS records, and operation
        // presets. Bump to 64 MB which comfortably handles real-world team vaults.
        org.yaml.snakeyaml.LoaderOptions loaderOptions = new org.yaml.snakeyaml.LoaderOptions();
        loaderOptions.setCodePointLimit(64 * 1024 * 1024);
        YAMLFactory yamlFactory = YAMLFactory.builder()
                .loaderOptions(loaderOptions)
                .build();
        this.yamlMapper = new ObjectMapper(yamlFactory);
        this.yamlMapper.registerModule(new JavaTimeModule());
        this.yamlMapper.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        this.yamlMapper.disable(MapperFeature.USE_GETTERS_AS_SETTERS);
        this.auditLogger = AuditLogger.getInstance();
    }

    /**
     * Returns the path to the main vault file.
     */
    public Path getVaultPath() {
        return vaultDirectory.resolve(VAULT_FILENAME);
    }

    /**
     * Returns the path to the users vault file.
     */
    public Path getUsersVaultPath() {
        return vaultDirectory.resolve(USERS_VAULT_FILENAME);
    }

    /**
     * Checks if a vault exists.
     */
    public boolean vaultExists() {
        return Files.exists(getVaultPath());
    }

    /**
     * Creates a new vault with the given master password.
     */
    public Vault createVault(char[] masterPassword) throws IOException {
        if (vaultExists()) {
            throw new IllegalStateException("Vault already exists");
        }

        // Ensure directory exists
        Files.createDirectories(vaultDirectory);

        // Create empty vault
        Vault vault = new Vault();

        // Store password for save operations
        this.currentPassword = Arrays.copyOf(masterPassword, masterPassword.length);

        // Save the vault
        saveVault(vault, masterPassword);

        this.currentVault = vault;
        return vault;
    }

    /**
     * Opens and decrypts the vault.
     */
    public Vault openVault(char[] masterPassword) throws IOException {
        if (!vaultExists()) {
            throw new IllegalStateException("Vault does not exist");
        }

        Path vaultPath = getVaultPath();
        byte[] encrypted = Files.readAllBytes(vaultPath);

        try {
            byte[] decrypted = cryptoEngine.decrypt(encrypted, masterPassword);
            Vault vault = yamlMapper.readValue(decrypted, Vault.class);

            // Store password for save operations
            this.currentPassword = Arrays.copyOf(masterPassword, masterPassword.length);
            this.currentVault = vault;

            // Wipe decrypted data
            SecureMemory.wipe(decrypted);

            log.info("Vault opened successfully. globalSshCreds={}, providerDefaults={}",
                    vault.getGlobalSshCredentials() != null ?
                            vault.getGlobalSshCredentials().getUsername() + "/" + vault.getGlobalSshCredentials().getAuthType() : "null",
                    vault.getProviderSshDefaults() != null ? vault.getProviderSshDefaults().size() : 0);
            return vault;

        } catch (Exception e) {
            log.error("Failed to open vault", e);
            throw new SecurityException("Invalid password or corrupted vault", e);
        }
    }

    /**
     * Saves the vault with atomic persistence.
     * Writes to temp file first, then swaps.
     * Security: Sets restrictive file permissions.
     */
    public void saveVault(Vault vault, char[] masterPassword) throws IOException {
        vault.markModified();
        // Stamp the vault-level attribution — use the admin's real identity
        // even when impersonating, but include the impersonated user so an
        // audit reviewer sees "alice (on behalf of bob)" rather than either
        // identity alone. This is critical for accountable oversight.
        try {
            String user = com.agency.mtacontrol.security.UserSession.getInstance().getUsername();
            ImpersonationContext imp = ImpersonationContext.get();
            if (user != null && !user.isBlank()) {
                String stamp = imp.isActive()
                        ? user + " (on behalf of " + imp.getImpersonatedUsername() + ")"
                        : user;
                vault.setLastModifiedBy(stamp);
            }
        } catch (Throwable ignored) { /* no session (tests, bootstrap) */ }

        // Serialize to YAML
        byte[] yamlData = yamlMapper.writeValueAsBytes(vault);

        // Encrypt
        byte[] encrypted = cryptoEngine.encrypt(yamlData, masterPassword);

        // Atomic write: temp file -> swap
        Path vaultPath = getVaultPath();
        Path tempPath = vaultDirectory.resolve(VAULT_FILENAME + ".tmp");

        try {
            // Security: Create temp file with restrictive permissions
            try {
                Files.write(tempPath, encrypted,
                        StandardOpenOption.CREATE,
                        StandardOpenOption.TRUNCATE_EXISTING,
                        StandardOpenOption.SYNC);
                // Set restrictive permissions (Unix/Linux/Mac)
                Files.setPosixFilePermissions(tempPath, SECURE_FILE_PERMISSIONS);
            } catch (UnsupportedOperationException e) {
                // Windows fallback - permissions handled differently
                Files.write(tempPath, encrypted,
                        StandardOpenOption.CREATE,
                        StandardOpenOption.TRUNCATE_EXISTING,
                        StandardOpenOption.SYNC);
            }

            Files.move(tempPath, vaultPath,
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE);

            // Security: Ensure final file has correct permissions
            try {
                Files.setPosixFilePermissions(vaultPath, SECURE_FILE_PERMISSIONS);
            } catch (UnsupportedOperationException ignored) {
                // Windows - permissions not applicable
            }

            log.debug("Vault saved atomically with secure permissions");

            // Notify sync layer
            if (onSaveCallback != null) {
                try {
                    onSaveCallback.run();
                } catch (Exception cb) {
                    log.warn("Post-save callback failed", cb);
                }
            }

        } catch (Exception e) {
            // Cleanup temp file on failure
            Files.deleteIfExists(tempPath);
            throw e;

        } finally {
            SecureMemory.wipe(yamlData);
        }
    }

    /**
     * Saves the current vault using stored password.
     */
    public void saveCurrentVault() throws IOException {
        if (currentVault == null || currentPassword == null) {
            throw new IllegalStateException("No vault is currently open");
        }
        saveVault(currentVault, currentPassword);
    }

    /**
     * Stamp a {@link com.agency.mtacontrol.model.RevisionInfo} resource with
     * the current user + timestamp and bump its per-resource revision. Call
     * this from UI code right before {@link #saveCurrentVaultAsync()} when
     * adding or editing a specific resource (AWS account, credential, etc.)
     * so the "last changed by X" attribution stays accurate.
     *
     * <p>Does nothing if there's no current user session (e.g. during tests).
     */
    public void stampResource(com.agency.mtacontrol.model.RevisionInfo resource) {
        if (resource == null) return;
        try {
            String user = com.agency.mtacontrol.security.UserSession.getInstance().getUsername();
            ImpersonationContext imp = ImpersonationContext.get();
            if (user != null && !user.isBlank()) {
                String stamp = imp.isActive()
                        ? user + " (on behalf of " + imp.getImpersonatedUsername() + ")"
                        : user;
                resource.stamp(stamp);
            }
        } catch (Throwable ignored) {}
    }

    /**
     * Check if the vault file on disk has a newer revision than the one we
     * currently hold in memory. True means another process (or S3 sync) saved
     * between our load and now — the UI should prompt the user to reload
     * before allowing further edits.
     *
     * <p>Fast path: reads the encrypted file, decrypts, and compares the
     * {@code revisionNumber} field. Typical cost is a few milliseconds.
     */
    public boolean isVaultStale() {
        if (currentVault == null || currentPassword == null) return false;
        if (!Files.exists(getVaultPath())) return false;

        // Short-circuit when team sync isn't active: the only sources of an
        // "external writer" are (a) a peer machine pulling via S3 and (b)
        // a second instance of this app running concurrently. (b) is a
        // rare edge case we don't pretend to handle. (a) requires sync to
        // be on. Skipping the check here eliminates the common false
        // positive on fresh single-machine installs where the in-memory
        // revision can drift from disk during post-init saves.
        try {
            com.agency.mtacontrol.service.sync.S3SyncService sync =
                    com.agency.mtacontrol.service.sync.PersonalFileSyncHook.currentService();
            if (sync == null || !sync.isInitialized() || !sync.isSyncEnabled()) {
                return false;
            }
        } catch (Throwable ignored) {
            // If we can't determine sync state, fall through to the full
            // check — conservative default.
        }

        try {
            byte[] encrypted = Files.readAllBytes(getVaultPath());
            byte[] decrypted = cryptoEngine.decrypt(encrypted, currentPassword);
            try {
                Vault diskCopy = yamlMapper.readValue(decrypted, Vault.class);
                return diskCopy.getRevisionNumber() > currentVault.getRevisionNumber();
            } finally {
                SecureMemory.wipe(decrypted);
            }
        } catch (Exception e) {
            log.debug("isVaultStale check failed (treating as not stale): {}", e.getMessage());
            return false;
        }
    }

    /**
     * Saves the current vault asynchronously on a background thread.
     * Safe to call from the FX thread — will not block the UI.
     * Errors are logged but not thrown (fire-and-forget for non-critical saves).
     */
    public void saveCurrentVaultAsync() {
        if (currentVault == null || currentPassword == null) return;
        com.agency.mtacontrol.service.ThreadPoolManager.get().ioPool().execute(() -> {
            try {
                synchronized (this) {
                    saveVault(currentVault, currentPassword);
                }
            } catch (Exception e) {
                log.error("Async vault save failed", e);
            }
        });
    }

    /**
     * Gets the currently open vault.
     */
    public Vault getCurrentVault() {
        return currentVault;
    }

    /**
     * Changes the master password.
     */
    public void changePassword(char[] oldPassword, char[] newPassword) throws IOException {
        // Verify old password
        if (!cryptoEngine.verifyPassword(Files.readAllBytes(getVaultPath()), oldPassword)) {
            throw new SecurityException("Invalid current password");
        }

        // Re-encrypt with new password
        saveVault(currentVault, newPassword);

        // Update stored password
        SecureMemory.wipe(currentPassword);
        this.currentPassword = Arrays.copyOf(newPassword, newPassword.length);

        log.info("Master password changed successfully");
    }

    /**
     * Locks the vault (clears from memory).
     */
    public void lockVault() {
        if (currentPassword != null) {
            SecureMemory.wipe(currentPassword);
            currentPassword = null;
        }
        currentVault = null;
        log.info("Vault locked");
    }

    // ==================== Per-user workspace ====================
    //
    // Each user gets their own encrypted workspace file at
    //   <vaultDir>/users/<username>/workspace.enc
    // This stores wizard drafts and personal timing defaults so that two
    // admins logged into the same app never overwrite each other's state.
    // Org-level data (credentials, accounts, server registry) stays in the
    // main vault and is shared.

    private static final String WORKSPACE_FILENAME = "workspace.enc";

    // In-memory cache — avoids re-reading + re-decrypting + re-parsing the
    // encrypted workspace on every call. IPRenewalModel alone calls
    // loadUserWorkspace() 11+ times during wizard navigation, so this removes
    // ~10 FX-thread disk hits per session. Invalidated on logout / user switch.
    private final java.util.concurrent.ConcurrentHashMap<String, UserWorkspace> workspaceCache =
            new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.concurrent.ConcurrentHashMap<String, PersonalVault> personalVaultCache =
            new java.util.concurrent.ConcurrentHashMap<>();

    /** Drop in-memory per-user caches. Called on logout. */
    public void invalidatePerUserCaches() {
        workspaceCache.clear();
        personalVaultCache.clear();
    }

    // ==================== Personal-file crypto selector (v2) ====================
    //
    // Workspace + PersonalVault are "personal files" — each user's own data.
    // In v1 they were encrypted with the shared master password (anyone with
    // it could decrypt any user's files). In v2 preview they're encrypted
    // with the user's personal key (PersonalKeyService). Both formats must
    // be readable during the transition; output is always v2 when the
    // personal key is present.
    //
    // Selection logic:
    //   encrypt: session has personal key?
    //              yes  → cryptoEngine.encryptWithKey (v2 MTP1 format)
    //              no   → cryptoEngine.encrypt (master password, v1 format)
    //   decrypt: blob has MTP1 magic?
    //              yes  → need personal key on session; decryptWithKey
    //              no   → legacy v1; decrypt with master password

    private byte[] encryptPersonalFile(byte[] plaintext) {
        byte[] personalKey = peekPersonalKey();
        if (personalKey != null) {
            return cryptoEngine.encryptWithKey(plaintext, personalKey);
        }
        return cryptoEngine.encrypt(plaintext, currentPassword);
    }

    private byte[] decryptPersonalFile(byte[] encrypted) {
        if (CryptoEngine.isPersonalKeyEncrypted(encrypted)) {
            byte[] personalKey = peekPersonalKey();
            if (personalKey == null) {
                throw new SecurityException("Personal file is v2-encrypted but no personal key is loaded");
            }
            return cryptoEngine.decryptWithKey(encrypted, personalKey);
        }
        return cryptoEngine.decrypt(encrypted, currentPassword);
    }

    /** Null-safe read of the current session's personal key. We never hold
     *  our own reference — the session owns the lifecycle. */
    private static byte[] peekPersonalKey() {
        try { return com.agency.mtacontrol.security.UserSession.getInstance().getPersonalKey(); }
        catch (Exception e) { return null; }
    }

    /**
     * Multi-machine onboarding: when a personal file is missing locally and
     * sync is active, try pulling it from S3 before the caller falls through
     * to "empty workspace/vault". Writes the pulled payload + ETag side-car
     * atomically; silent no-op on any failure.
     *
     * <p>This is the lazy counterpart to {@code PersonalKeyBootstrap}'s
     * eager personal-key pull — workspace + personal-vault are pulled
     * on first access rather than at login, so login stays fast and the
     * pull cost (decrypt + parse) only hits users who actually open the
     * feature on the new machine.
     */
    private static void tryPullPersonalFileFromS3(String username, String filename, Path localPath) {
        try {
            if (!com.agency.mtacontrol.service.sync.PersonalFileSyncHook.isEnabled()) return;
            com.agency.mtacontrol.service.sync.S3SyncService s3 =
                    com.agency.mtacontrol.service.sync.PersonalFileSyncHook.currentService();
            if (s3 == null) return;
            if (!s3.personalFileExistsRemotely(username, filename)) return;

            com.agency.mtacontrol.service.sync.S3SyncService.PersonalSyncResult result =
                    s3.pullPersonalFile(username, filename);
            if (!result.isSuccess() || result.bytes() == null) return;

            Files.createDirectories(localPath.getParent());
            Path tmp = localPath.resolveSibling(localPath.getFileName() + ".pull-tmp");
            Files.write(tmp, result.bytes(),
                    StandardOpenOption.CREATE,
                    StandardOpenOption.TRUNCATE_EXISTING,
                    StandardOpenOption.SYNC);
            Files.move(tmp, localPath,
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE);
            try {
                Files.setPosixFilePermissions(localPath, SECURE_FILE_PERMISSIONS);
            } catch (UnsupportedOperationException ignored) { /* Windows */ }
            com.agency.mtacontrol.service.sync.PersonalFileETagStore.write(localPath, result.eTag());
            log.info("Pulled {} from S3 for user '{}' (new machine onboarding)", filename, username);
        } catch (Exception e) {
            log.debug("Non-fatal: could not pull {} from S3 for '{}': {}",
                    filename, username, e.getMessage());
        }
    }

    /** Path to a specific user's workspace file (not necessarily existing). */
    public Path getUserWorkspacePath(String username) {
        if (username == null || username.isBlank()) {
            throw new IllegalArgumentException("username required");
        }
        // Sanitize: only allow safe filename characters
        String safe = username.replaceAll("[^A-Za-z0-9._-]", "_");
        return vaultDirectory.resolve("users").resolve(safe).resolve(WORKSPACE_FILENAME);
    }

    /**
     * Load a user's workspace from disk, or return a fresh empty one if none
     * exists yet. Returns null only if the vault is locked (no password).
     *
     * <p>First call for a given user reads+decrypts+parses from disk; subsequent
     * calls return the cached in-memory object. Safe to call from the FX thread
     * — only the first call does blocking I/O.
     */
    public UserWorkspace loadUserWorkspace(String username) {
        if (currentPassword == null) return null;
        UserWorkspace cached = workspaceCache.get(username);
        if (cached != null) return cached;
        UserWorkspace loaded = loadUserWorkspaceFromDisk(username);
        if (loaded != null) workspaceCache.put(username, loaded);
        return loaded;
    }

    private UserWorkspace loadUserWorkspaceFromDisk(String username) {
        Path path = getUserWorkspacePath(username);
        // If local is missing and sync is active, try pulling before falling
        // through to empty — this is the multi-machine onboarding path: a
        // user who signed in here for the first time inherits the workspace
        // they saved on another machine.
        if (!Files.exists(path)) {
            tryPullPersonalFileFromS3(username, WORKSPACE_FILENAME, path);
        }
        if (!Files.exists(path)) {
            UserWorkspace empty = new UserWorkspace();
            empty.setUsername(username);
            return empty;
        }
        try {
            byte[] encrypted = Files.readAllBytes(path);
            byte[] decrypted = decryptPersonalFile(encrypted);
            try {
                UserWorkspace ws = yamlMapper.readValue(decrypted, UserWorkspace.class);
                // Safety: filename→content mismatch should never silently succeed
                if (ws.getUsername() != null && !ws.getUsername().equals(username)) {
                    log.warn("Workspace file for '{}' contains username '{}' — ignoring and creating fresh",
                            username, ws.getUsername());
                    UserWorkspace fresh = new UserWorkspace();
                    fresh.setUsername(username);
                    return fresh;
                }
                return ws;
            } finally {
                SecureMemory.wipe(decrypted);
            }
        } catch (Exception e) {
            log.warn("Failed to load workspace for user '{}' — returning empty", username, e);
            UserWorkspace empty = new UserWorkspace();
            empty.setUsername(username);
            return empty;
        }
    }

    /**
     * Save a user's workspace atomically. Called from the background IO pool
     * by {@link #saveUserWorkspaceAsync}.
     */
    public synchronized void saveUserWorkspace(String username, UserWorkspace workspace) throws IOException {
        if (currentPassword == null) {
            throw new IllegalStateException("Vault is locked");
        }
        if (workspace == null) throw new IllegalArgumentException("workspace is null");

        workspace.setUsername(username);
        workspace.markModified();

        // Keep the cache in sync with the freshly saved object so subsequent
        // loads see the new revision without re-reading from disk.
        workspaceCache.put(username, workspace);

        Path path = getUserWorkspacePath(username);
        Files.createDirectories(path.getParent());

        byte[] yamlData = yamlMapper.writeValueAsBytes(workspace);
        byte[] encrypted = encryptPersonalFile(yamlData);

        Path tempPath = path.resolveSibling(WORKSPACE_FILENAME + ".tmp");
        try {
            Files.write(tempPath, encrypted,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.TRUNCATE_EXISTING,
                    StandardOpenOption.SYNC);
            try {
                Files.setPosixFilePermissions(tempPath, SECURE_FILE_PERMISSIONS);
            } catch (UnsupportedOperationException ignored) { /* Windows */ }

            Files.move(tempPath, path,
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE);

            try {
                Files.setPosixFilePermissions(path, SECURE_FILE_PERMISSIONS);
            } catch (UnsupportedOperationException ignored) { /* Windows */ }

            log.debug("Workspace saved for user '{}' (revision={})", username, workspace.getRevision());

            // Fire-and-forget S3 push so this workspace follows the user
            // to other machines. No-op when sync isn't active.
            com.agency.mtacontrol.service.sync.PersonalFileSyncHook.pushAfterLocalWrite(
                    username, WORKSPACE_FILENAME, encrypted, path);
        } catch (Exception e) {
            Files.deleteIfExists(tempPath);
            throw e;
        } finally {
            SecureMemory.wipe(yamlData);
        }
    }

    /**
     * Fire-and-forget async workspace save. Safe to call from the FX thread.
     */
    public void saveUserWorkspaceAsync(String username, UserWorkspace workspace) {
        if (currentPassword == null || workspace == null) return;
        com.agency.mtacontrol.service.ThreadPoolManager.get().ioPool().execute(() -> {
            try {
                saveUserWorkspace(username, workspace);
            } catch (Exception e) {
                log.error("Async workspace save failed for user '{}'", username, e);
            }
        });
    }

    // ==================== Per-user Personal Vault ====================
    //
    //   <vaultDir>/users/<username>/personal-vault.enc
    //
    // Holds user-private secrets (SSH keys, API tokens, personal passwords)
    // that should NOT leak to other team members through the shared credential
    // UI. Encrypted with the master password (same as workspace) — isolation is
    // at the file+UI layer, not cryptographic.

    private static final String PERSONAL_VAULT_FILENAME = "personal-vault.enc";

    public Path getPersonalVaultPath(String username) {
        if (username == null || username.isBlank()) {
            throw new IllegalArgumentException("username required");
        }
        String safe = username.replaceAll("[^A-Za-z0-9._-]", "_");
        return vaultDirectory.resolve("users").resolve(safe).resolve(PERSONAL_VAULT_FILENAME);
    }

    public PersonalVault loadPersonalVault(String username) {
        if (currentPassword == null) return null;
        PersonalVault cached = personalVaultCache.get(username);
        if (cached != null) return cached;
        PersonalVault loaded = loadPersonalVaultFromDisk(username);
        if (loaded != null) personalVaultCache.put(username, loaded);
        return loaded;
    }

    private PersonalVault loadPersonalVaultFromDisk(String username) {
        Path path = getPersonalVaultPath(username);
        if (!Files.exists(path)) {
            tryPullPersonalFileFromS3(username, PERSONAL_VAULT_FILENAME, path);
        }
        if (!Files.exists(path)) {
            PersonalVault empty = new PersonalVault();
            empty.setUsername(username);
            return empty;
        }
        try {
            byte[] encrypted = Files.readAllBytes(path);
            byte[] decrypted = decryptPersonalFile(encrypted);
            try {
                PersonalVault pv = yamlMapper.readValue(decrypted, PersonalVault.class);
                if (pv.getUsername() != null && !pv.getUsername().equals(username)) {
                    log.warn("Personal vault file for '{}' contains username '{}' — ignoring and creating fresh",
                            username, pv.getUsername());
                    PersonalVault fresh = new PersonalVault();
                    fresh.setUsername(username);
                    return fresh;
                }
                return pv;
            } finally {
                SecureMemory.wipe(decrypted);
            }
        } catch (Exception e) {
            log.warn("Failed to load personal vault for user '{}' — returning empty", username, e);
            PersonalVault empty = new PersonalVault();
            empty.setUsername(username);
            return empty;
        }
    }

    public synchronized void savePersonalVault(String username, PersonalVault pv) throws IOException {
        if (currentPassword == null) {
            throw new IllegalStateException("Vault is locked");
        }
        if (pv == null) throw new IllegalArgumentException("personal vault is null");

        pv.setUsername(username);
        pv.markModified();

        // Update cache so subsequent loads see the new revision.
        personalVaultCache.put(username, pv);

        Path path = getPersonalVaultPath(username);
        Files.createDirectories(path.getParent());

        byte[] yamlData = yamlMapper.writeValueAsBytes(pv);
        byte[] encrypted = encryptPersonalFile(yamlData);

        Path tempPath = path.resolveSibling(PERSONAL_VAULT_FILENAME + ".tmp");
        try {
            Files.write(tempPath, encrypted,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.TRUNCATE_EXISTING,
                    StandardOpenOption.SYNC);
            try {
                Files.setPosixFilePermissions(tempPath, SECURE_FILE_PERMISSIONS);
            } catch (UnsupportedOperationException ignored) { /* Windows */ }

            Files.move(tempPath, path,
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE);

            try {
                Files.setPosixFilePermissions(path, SECURE_FILE_PERMISSIONS);
            } catch (UnsupportedOperationException ignored) { /* Windows */ }

            log.debug("Personal vault saved for user '{}' (revision={})", username, pv.getRevision());

            // Fire-and-forget S3 push so this personal vault follows the
            // user to other machines. No-op when sync isn't active.
            com.agency.mtacontrol.service.sync.PersonalFileSyncHook.pushAfterLocalWrite(
                    username, PERSONAL_VAULT_FILENAME, encrypted, path);
        } catch (Exception e) {
            Files.deleteIfExists(tempPath);
            throw e;
        } finally {
            SecureMemory.wipe(yamlData);
        }
    }

    public void savePersonalVaultAsync(String username, PersonalVault pv) {
        if (currentPassword == null || pv == null) return;
        com.agency.mtacontrol.service.ThreadPoolManager.get().ioPool().execute(() -> {
            try {
                savePersonalVault(username, pv);
            } catch (Exception e) {
                log.error("Async personal vault save failed for user '{}'", username, e);
            }
        });
    }

    /**
     * Reloads the vault from disk using the stored master password.
     * Used after background sync pulls a newer vault file from S3.
     * Returns the reloaded Vault, or null if reload fails.
     */
    public Vault reloadFromDisk() {
        if (currentPassword == null) {
            log.warn("Cannot reload vault: no stored password");
            return null;
        }
        try {
            byte[] encrypted = Files.readAllBytes(getVaultPath());
            byte[] decrypted = cryptoEngine.decrypt(encrypted, currentPassword);
            Vault vault = yamlMapper.readValue(decrypted, Vault.class);
            SecureMemory.wipe(decrypted);
            this.currentVault = vault;
            log.info("Vault reloaded from disk after remote sync");
            return vault;
        } catch (Exception e) {
            log.error("Failed to reload vault from disk", e);
            return null;
        }
    }

    /**
     * Checks if the vault is currently unlocked.
     */
    public boolean isUnlocked() {
        return currentVault != null && currentPassword != null;
    }

    /**
     * Validates a master password without opening the vault.
     */
    public boolean validatePassword(char[] password) {
        try {
            byte[] encrypted = Files.readAllBytes(getVaultPath());
            return cryptoEngine.verifyPassword(encrypted, password);
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Exports vault to unencrypted YAML (for backup/debug).
     * WARNING: Only use in secure environments.
     * Security: Requires explicit confirmation, sets restrictive permissions, logs audit event.
     */
    public void exportToYaml(Path outputPath, boolean confirmed) throws IOException {
        if (!confirmed) {
            throw new SecurityException("Export requires explicit confirmation - this exports ALL credentials in plaintext");
        }
        if (currentVault == null) {
            throw new IllegalStateException("No vault is currently open");
        }

        // Security: Audit log the export
        auditLogger.log(UserSession.AuditAction.VAULT_EXPORT, "Vault exported to: " + outputPath.getFileName());

        yamlMapper.writerWithDefaultPrettyPrinter()
                .writeValue(outputPath.toFile(), currentVault);

        // Security: Set restrictive permissions on exported file
        try {
            Files.setPosixFilePermissions(outputPath, SECURE_FILE_PERMISSIONS);
        } catch (UnsupportedOperationException ignored) {
            // Windows
        }

        log.warn("SECURITY: Vault exported to unencrypted YAML: {}", outputPath);
    }

    /**
     * Imports vault from unencrypted YAML.
     * Security: Validates vault structure and logs audit event.
     */
    public void importFromYaml(Path inputPath, char[] masterPassword) throws IOException {
        // Security: Audit log the import attempt
        auditLogger.log(UserSession.AuditAction.VAULT_IMPORT, "Import attempt from: " + inputPath.getFileName());

        Vault vault = yamlMapper.readValue(inputPath.toFile(), Vault.class);

        // Security: Basic validation of imported vault structure
        if (vault == null) {
            auditLogger.log(UserSession.AuditAction.VAULT_IMPORT_FAILED, "Import failed: null vault structure");
            throw new SecurityException("Invalid vault file: null vault structure");
        }

        saveVault(vault, masterPassword);
        this.currentVault = vault;
        this.currentPassword = Arrays.copyOf(masterPassword, masterPassword.length);

        auditLogger.log(UserSession.AuditAction.VAULT_IMPORT, "Vault imported successfully from: " + inputPath.getFileName());
        log.info("Vault imported from YAML");
    }

    /**
     * Sets a callback to be invoked after each successful vault save.
     * Used by the sync layer to push changes to S3.
     */
    public void setOnSaveCallback(Runnable callback) {
        this.onSaveCallback = callback;
    }

    /**
     * Returns the raw encrypted vault file bytes (for S3 upload).
     */
    public byte[] getEncryptedVaultBytes() throws IOException {
        return Files.readAllBytes(getVaultPath());
    }

    /**
     * Replaces the local vault file with downloaded bytes (from S3 pull).
     * Keeps one backup (.pre-sync) before overwriting, then uses atomic write.
     */
    public void replaceVaultFile(byte[] encryptedBytes) throws IOException {
        Path vaultPath = getVaultPath();
        Path backupPath = vaultDirectory.resolve(VAULT_FILENAME + ".pre-sync");
        Path tempPath = vaultDirectory.resolve(VAULT_FILENAME + ".sync-tmp");

        try {
            // Backup current vault before replacing
            if (Files.exists(vaultPath)) {
                Files.copy(vaultPath, backupPath, StandardCopyOption.REPLACE_EXISTING);
                try {
                    Files.setPosixFilePermissions(backupPath, SECURE_FILE_PERMISSIONS);
                } catch (UnsupportedOperationException ignored) {}
                log.debug("Vault backed up to {}", backupPath.getFileName());
            }

            Files.write(tempPath, encryptedBytes,
                    StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.SYNC);
            try {
                Files.setPosixFilePermissions(tempPath, SECURE_FILE_PERMISSIONS);
            } catch (UnsupportedOperationException ignored) {}

            Files.move(tempPath, vaultPath, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);

            try {
                Files.setPosixFilePermissions(vaultPath, SECURE_FILE_PERMISSIONS);
            } catch (UnsupportedOperationException ignored) {}

            log.info("Vault file replaced from sync (backup at {})", backupPath.getFileName());
        } finally {
            Files.deleteIfExists(tempPath);
        }
    }

    /**
     * Security: Compute checksum of vault for integrity verification.
     */
    public String computeVaultChecksum() throws IOException {
        if (currentVault == null) {
            throw new IllegalStateException("No vault is currently open");
        }
        try {
            byte[] data = yamlMapper.writeValueAsBytes(currentVault);
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(data);
            SecureMemory.wipe(data);

            StringBuilder sb = new StringBuilder();
            for (byte b : digest) {
                sb.append(String.format("%02x", b & 0xff));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new IOException("Failed to compute checksum", e);
        }
    }
}
