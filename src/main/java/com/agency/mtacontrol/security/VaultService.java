package com.agency.mtacontrol.security;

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
        this.yamlMapper = new ObjectMapper(new YAMLFactory());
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
