package com.agency.mtacontrol.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Set;

/**
 * Stores the vault master password encrypted on disk so that
 * non-admin users can log in with their own credentials without
 * knowing the master password.
 *
 * The master password is encrypted using AES-256-GCM (via CryptoEngine)
 * with a key derived from a hardcoded app pepper + machine hostname.
 * This is not meant to resist a determined attacker with filesystem access
 * (they already have vault.enc), but prevents casual exposure of the
 * master password in plaintext.
 */
public class MasterPasswordStore {

    private static final Logger log = LoggerFactory.getLogger(MasterPasswordStore.class);

    private static final String FILENAME = "master.pwd.enc";

    // Application pepper — obfuscation layer, not a secret from code-level attackers
    private static final byte[] APP_PEPPER = {
            (byte) 0x4D, (byte) 0x54, (byte) 0x41, (byte) 0x2D,
            (byte) 0x43, (byte) 0x6F, (byte) 0x6E, (byte) 0x74,
            (byte) 0x72, (byte) 0x6F, (byte) 0x6C, (byte) 0x2D,
            (byte) 0x43, (byte) 0x65, (byte) 0x6E, (byte) 0x74,
            (byte) 0x65, (byte) 0x72, (byte) 0x2D, (byte) 0x56,
            (byte) 0x61, (byte) 0x75, (byte) 0x6C, (byte) 0x74,
            (byte) 0x2D, (byte) 0x4B, (byte) 0x65, (byte) 0x79,
            (byte) 0x2D, (byte) 0x53, (byte) 0x74, (byte) 0x6F
    };

    private final CryptoEngine cryptoEngine;
    private final Path storeDirectory;

    public MasterPasswordStore(Path storeDirectory) {
        this.storeDirectory = storeDirectory;
        this.cryptoEngine = new CryptoEngine();
    }

    /**
     * Returns true if the master password store file exists on disk.
     */
    public boolean exists() {
        return Files.exists(getStorePath());
    }

    /**
     * Encrypts the master password and writes it to disk.
     */
    public void store(char[] masterPassword) throws IOException {
        Files.createDirectories(storeDirectory);

        byte[] plaintext = new String(masterPassword).getBytes(StandardCharsets.UTF_8);
        char[] storeKey = deriveStoreKey();

        try {
            byte[] encrypted = cryptoEngine.encrypt(plaintext, storeKey);
            Path storePath = getStorePath();
            Files.write(storePath, encrypted);
            setRestrictivePermissions(storePath);
            log.info("Master password stored securely");
        } finally {
            SecureMemory.wipe(plaintext);
            SecureMemory.wipe(storeKey);
        }
    }

    /**
     * Reads the stored master password from disk and decrypts it.
     * Caller MUST wipe the returned char[] after use.
     */
    public char[] retrieve() throws IOException {
        Path storePath = getStorePath();
        if (!Files.exists(storePath)) {
            throw new IOException("Master password store not found");
        }

        byte[] encrypted = Files.readAllBytes(storePath);
        char[] storeKey = deriveStoreKey();

        try {
            byte[] decrypted = cryptoEngine.decrypt(encrypted, storeKey);
            char[] result = new String(decrypted, StandardCharsets.UTF_8).toCharArray();
            SecureMemory.wipe(decrypted);
            return result;
        } finally {
            SecureMemory.wipe(storeKey);
        }
    }

    /**
     * Deletes the stored master password file.
     */
    public void delete() throws IOException {
        Files.deleteIfExists(getStorePath());
        log.info("Master password store deleted");
    }

    private Path getStorePath() {
        return storeDirectory.resolve(FILENAME);
    }

    /**
     * Derives the encryption key from the app pepper.
     * Uses only the app pepper (no machine-specific data) so that
     * master.pwd.enc is portable across machines.
     */
    private char[] deriveStoreKey() {
        char[] key = new String(APP_PEPPER, StandardCharsets.ISO_8859_1).toCharArray();
        return key;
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
