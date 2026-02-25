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
