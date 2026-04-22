package com.agency.mtacontrol.security;

import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.security.SecureRandom;
import java.security.Security;
import java.util.Arrays;

/**
 * AES-256-GCM Encryption Engine with PBKDF2 key derivation.
 * Follows the specification: 600,000 iterations, 256-bit key.
 */
public final class CryptoEngine {

    private static final Logger log = LoggerFactory.getLogger(CryptoEngine.class);

    private static final String ALGORITHM = "AES/GCM/NoPadding";
    private static final String KEY_ALGORITHM = "AES";
    private static final String KEY_DERIVATION_ALGORITHM = "PBKDF2WithHmacSHA256";

    private static final int PBKDF2_ITERATIONS = 600_000;
    private static final int KEY_LENGTH_BITS = 256;
    private static final int SALT_LENGTH = 16;
    private static final int IV_LENGTH = 12;
    private static final int GCM_TAG_LENGTH = 128;

    static {
        Security.addProvider(new BouncyCastleProvider());
    }

    private final SecureRandom secureRandom;

    public CryptoEngine() {
        this.secureRandom = new SecureRandom();
    }

    /**
     * Encrypts data using AES-256-GCM with PBKDF2-derived key.
     * Output format: [salt (16)] [iv (12)] [ciphertext + tag]
     *
     * @param plaintext      Data to encrypt
     * @param masterPassword Master password for key derivation
     * @return Encrypted data with salt and IV prepended
     */
    public byte[] encrypt(byte[] plaintext, char[] masterPassword) {
        try {
            // Generate salt and IV
            byte[] salt = new byte[SALT_LENGTH];
            byte[] iv = new byte[IV_LENGTH];
            secureRandom.nextBytes(salt);
            secureRandom.nextBytes(iv);

            // Derive key from password
            SecretKey key = deriveKey(masterPassword, salt);

            // Encrypt
            Cipher cipher = Cipher.getInstance(ALGORITHM);
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_LENGTH, iv));
            byte[] ciphertext = cipher.doFinal(plaintext);

            // Combine: salt + iv + ciphertext
            ByteBuffer result = ByteBuffer.allocate(SALT_LENGTH + IV_LENGTH + ciphertext.length);
            result.put(salt);
            result.put(iv);
            result.put(ciphertext);

            // Wipe sensitive data from memory
            Arrays.fill(salt, (byte) 0);
            Arrays.fill(iv, (byte) 0);

            return result.array();

        } catch (Exception e) {
            log.error("Encryption failed", e);
            throw new SecurityException("Encryption failed", e);
        }
    }

    /**
     * Decrypts data encrypted with encrypt().
     *
     * @param encrypted      Encrypted data (salt + iv + ciphertext)
     * @param masterPassword Master password for key derivation
     * @return Decrypted plaintext
     */
    public byte[] decrypt(byte[] encrypted, char[] masterPassword) {
        try {
            if (encrypted.length < SALT_LENGTH + IV_LENGTH + 1) {
                throw new SecurityException("Invalid encrypted data: too short");
            }

            ByteBuffer buffer = ByteBuffer.wrap(encrypted);

            // Extract salt
            byte[] salt = new byte[SALT_LENGTH];
            buffer.get(salt);

            // Extract IV
            byte[] iv = new byte[IV_LENGTH];
            buffer.get(iv);

            // Extract ciphertext
            byte[] ciphertext = new byte[buffer.remaining()];
            buffer.get(ciphertext);

            // Derive key from password
            SecretKey key = deriveKey(masterPassword, salt);

            // Decrypt
            Cipher cipher = Cipher.getInstance(ALGORITHM);
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_LENGTH, iv));
            byte[] plaintext = cipher.doFinal(ciphertext);

            // Wipe sensitive data from memory
            Arrays.fill(salt, (byte) 0);
            Arrays.fill(iv, (byte) 0);
            Arrays.fill(ciphertext, (byte) 0);

            return plaintext;

        } catch (Exception e) {
            log.error("Decryption failed", e);
            throw new SecurityException("Decryption failed - invalid password or corrupted data", e);
        }
    }

    /**
     * Derives a 256-bit AES key from password using PBKDF2.
     */
    private SecretKey deriveKey(char[] password, byte[] salt) {
        try {
            SecretKeyFactory factory = SecretKeyFactory.getInstance(KEY_DERIVATION_ALGORITHM);
            PBEKeySpec spec = new PBEKeySpec(password, salt, PBKDF2_ITERATIONS, KEY_LENGTH_BITS);
            SecretKey tmp = factory.generateSecret(spec);
            spec.clearPassword();
            return new SecretKeySpec(tmp.getEncoded(), KEY_ALGORITHM);
        } catch (Exception e) {
            throw new SecurityException("Key derivation failed", e);
        }
    }

    // ==================== Raw-key AEAD (v2 personal-key path) ====================
    //
    // The methods above derive a key from a password via PBKDF2. For the v2
    // per-user scheme we already HAVE a random AES-256 key (the personal key,
    // loaded from dual-wrapped personal.key.enc at login). There's no password
    // to derive from, and skipping PBKDF2 both saves ~600k iterations per
    // call and expresses the correct threat model.
    //
    // Output format distinguishes itself from the PBKDF2 format with a 4-byte
    // magic prefix so loaders can tell the two apart at read time:
    //
    //   [ "MTP1" (4) ] [ iv (12) ] [ ciphertext + tag ]
    //
    // The magic is ASCII "MTP1" = "MTA Personal v1". Collision with a legacy
    // PBKDF2 file (which starts with a random 16-byte salt) is ~1/2^32.

    /** 4-byte ASCII prefix on v2 personal-key-encrypted blobs. */
    private static final byte[] PERSONAL_KEY_MAGIC = { 'M', 'T', 'P', '1' };

    /** True if {@code data} starts with the v2 personal-key magic prefix. */
    public static boolean isPersonalKeyEncrypted(byte[] data) {
        if (data == null || data.length < PERSONAL_KEY_MAGIC.length + IV_LENGTH + 1) return false;
        for (int i = 0; i < PERSONAL_KEY_MAGIC.length; i++) {
            if (data[i] != PERSONAL_KEY_MAGIC[i]) return false;
        }
        return true;
    }

    /**
     * Encrypt with a raw 256-bit AES key (no PBKDF2). Used for v2 personal
     * files (workspace.enc, personal-vault.enc) where the encryption key is
     * the user's personal key from {@link PersonalKeyService}, not a password.
     *
     * <p>Output: {@code [MTP1][iv][ciphertext+tag]}.
     */
    public byte[] encryptWithKey(byte[] plaintext, byte[] aesKey) {
        if (aesKey == null || aesKey.length != KEY_LENGTH_BITS / 8) {
            throw new IllegalArgumentException("aesKey must be " + (KEY_LENGTH_BITS / 8) + " bytes");
        }
        try {
            byte[] iv = new byte[IV_LENGTH];
            secureRandom.nextBytes(iv);

            SecretKey key = new SecretKeySpec(aesKey, KEY_ALGORITHM);
            Cipher cipher = Cipher.getInstance(ALGORITHM);
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_LENGTH, iv));
            byte[] ciphertext = cipher.doFinal(plaintext);

            ByteBuffer result = ByteBuffer.allocate(
                    PERSONAL_KEY_MAGIC.length + IV_LENGTH + ciphertext.length);
            result.put(PERSONAL_KEY_MAGIC);
            result.put(iv);
            result.put(ciphertext);

            Arrays.fill(iv, (byte) 0);
            return result.array();
        } catch (Exception e) {
            log.error("Personal-key encryption failed", e);
            throw new SecurityException("Personal-key encryption failed", e);
        }
    }

    /**
     * Decrypt a blob produced by {@link #encryptWithKey(byte[], byte[])}.
     * Throws if {@code encrypted} isn't in the v2 format or the key doesn't match.
     */
    public byte[] decryptWithKey(byte[] encrypted, byte[] aesKey) {
        if (!isPersonalKeyEncrypted(encrypted)) {
            throw new SecurityException("Not a v2 personal-key-encrypted blob");
        }
        if (aesKey == null || aesKey.length != KEY_LENGTH_BITS / 8) {
            throw new IllegalArgumentException("aesKey must be " + (KEY_LENGTH_BITS / 8) + " bytes");
        }
        try {
            ByteBuffer buffer = ByteBuffer.wrap(encrypted);
            buffer.position(PERSONAL_KEY_MAGIC.length); // skip magic

            byte[] iv = new byte[IV_LENGTH];
            buffer.get(iv);

            byte[] ciphertext = new byte[buffer.remaining()];
            buffer.get(ciphertext);

            SecretKey key = new SecretKeySpec(aesKey, KEY_ALGORITHM);
            Cipher cipher = Cipher.getInstance(ALGORITHM);
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_LENGTH, iv));
            byte[] plaintext = cipher.doFinal(ciphertext);

            Arrays.fill(iv, (byte) 0);
            Arrays.fill(ciphertext, (byte) 0);
            return plaintext;
        } catch (SecurityException se) {
            throw se;
        } catch (Exception e) {
            log.error("Personal-key decryption failed", e);
            throw new SecurityException("Personal-key decryption failed — key mismatch or corrupted data", e);
        }
    }

    /**
     * Verifies if the password can decrypt the data (for validation).
     */
    public boolean verifyPassword(byte[] encrypted, char[] masterPassword) {
        try {
            decrypt(encrypted, masterPassword);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Generates a random salt for password hashing.
     */
    public byte[] generateSalt() {
        byte[] salt = new byte[SALT_LENGTH];
        secureRandom.nextBytes(salt);
        return salt;
    }
}
