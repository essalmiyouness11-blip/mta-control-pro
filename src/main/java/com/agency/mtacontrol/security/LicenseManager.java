package com.agency.mtacontrol.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.*;
import java.net.NetworkInterface;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.*;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.Enumeration;

/**
 * Manages license creation, signing, verification, and storage.
 * Uses Ed25519 (or RSA as fallback) for digital signatures.
 *
 * Security Features:
 * - Asymmetric cryptography for license signing
 * - Machine ID binding support
 * - Expiration checking
 * - Tamper detection via signature verification
 */
public class LicenseManager {

    private static final Logger log = LoggerFactory.getLogger(LicenseManager.class);

    // File extension for license files
    public static final String LICENSE_EXTENSION = ".mtakey";

    // Cryptographic constants
    private static final String SIGNATURE_ALGORITHM = "SHA256withRSA";
    private static final String KEY_ALGORITHM = "RSA";
    private static final int KEY_SIZE = 2048;

    // Encryption for master key storage
    private static final String ENCRYPTION_ALGORITHM = "AES/GCM/NoPadding";
    private static final int GCM_IV_LENGTH = 12;
    private static final int GCM_TAG_LENGTH = 128;
    private static final int PBKDF2_ITERATIONS = 100000;
    private static final int KEY_LENGTH = 256;

    // Singleton instance
    private static LicenseManager instance;

    // Key pair for signing/verification
    private PrivateKey privateKey;
    private PublicKey publicKey;

    // Revoked license tracking
    private final java.util.Set<String> revokedLicenseIds = java.util.concurrent.ConcurrentHashMap.newKeySet();

    // Paths
    private final Path masterKeyPath;
    private final Path publicKeyPath;

    private LicenseManager(Path dataDirectory) {
        this.masterKeyPath = dataDirectory.resolve("master.key.enc");
        this.publicKeyPath = dataDirectory.resolve("public.key");
    }

    /**
     * Get singleton instance.
     */
    public static synchronized LicenseManager getInstance(Path dataDirectory) {
        if (instance == null) {
            instance = new LicenseManager(dataDirectory);
        }
        return instance;
    }

    /**
     * Initialize the license manager with master password.
     * If no keys exist, generates a new key pair.
     */
    public void initialize(String masterPassword) throws Exception {
        if (Files.exists(masterKeyPath) && Files.exists(publicKeyPath)) {
            // Load existing keys
            loadKeys(masterPassword);
            log.info("Loaded existing license signing keys");
        } else {
            // Generate new key pair
            generateKeyPair(masterPassword);
            log.info("Generated new license signing key pair");
        }
    }

    /**
     * Check if master keys exist.
     */
    public boolean hasKeys() {
        return Files.exists(masterKeyPath) && Files.exists(publicKeyPath);
    }

    /**
     * Check if only public key exists (verification only mode).
     */
    public boolean hasPublicKeyOnly() {
        return Files.exists(publicKeyPath) && !Files.exists(masterKeyPath);
    }

    /**
     * Generate a new key pair for license signing.
     */
    private void generateKeyPair(String masterPassword) throws Exception {
        KeyPairGenerator keyGen = KeyPairGenerator.getInstance(KEY_ALGORITHM);
        keyGen.initialize(KEY_SIZE, new SecureRandom());
        KeyPair keyPair = keyGen.generateKeyPair();

        this.privateKey = keyPair.getPrivate();
        this.publicKey = keyPair.getPublic();

        // Save encrypted private key
        saveEncryptedPrivateKey(masterPassword);

        // Save public key (unencrypted - distributed with app)
        savePublicKey();

        log.info("Generated and saved new {} key pair", KEY_ALGORITHM);
    }

    /**
     * Save private key encrypted with master password.
     */
    private void saveEncryptedPrivateKey(String masterPassword) throws Exception {
        byte[] privateKeyBytes = privateKey.getEncoded();

        // Generate salt
        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);

        // Derive key from password
        SecretKey secretKey = deriveKey(masterPassword, salt);

        // Encrypt
        Cipher cipher = Cipher.getInstance(ENCRYPTION_ALGORITHM);
        byte[] iv = new byte[GCM_IV_LENGTH];
        new SecureRandom().nextBytes(iv);
        cipher.init(Cipher.ENCRYPT_MODE, secretKey, new GCMParameterSpec(GCM_TAG_LENGTH, iv));
        byte[] encryptedKey = cipher.doFinal(privateKeyBytes);

        // Write: salt + iv + encrypted data
        Files.createDirectories(masterKeyPath.getParent());
        try (DataOutputStream out = new DataOutputStream(new FileOutputStream(masterKeyPath.toFile()))) {
            out.writeInt(salt.length);
            out.write(salt);
            out.writeInt(iv.length);
            out.write(iv);
            out.writeInt(encryptedKey.length);
            out.write(encryptedKey);
        }

        log.debug("Saved encrypted private key to {}", masterKeyPath);
    }

    /**
     * Save public key for distribution.
     */
    private void savePublicKey() throws Exception {
        byte[] publicKeyBytes = publicKey.getEncoded();
        String encoded = Base64.getEncoder().encodeToString(publicKeyBytes);
        Files.writeString(publicKeyPath, encoded);
        log.debug("Saved public key to {}", publicKeyPath);
    }

    /**
     * Load keys from storage.
     */
    private void loadKeys(String masterPassword) throws Exception {
        // Load public key
        String publicKeyBase64 = Files.readString(publicKeyPath).trim();
        byte[] publicKeyBytes = Base64.getDecoder().decode(publicKeyBase64);
        KeyFactory keyFactory = KeyFactory.getInstance(KEY_ALGORITHM);
        this.publicKey = keyFactory.generatePublic(new X509EncodedKeySpec(publicKeyBytes));

        // Load encrypted private key
        try (DataInputStream in = new DataInputStream(new FileInputStream(masterKeyPath.toFile()))) {
            int saltLen = in.readInt();
            byte[] salt = new byte[saltLen];
            in.readFully(salt);

            int ivLen = in.readInt();
            byte[] iv = new byte[ivLen];
            in.readFully(iv);

            int encLen = in.readInt();
            byte[] encryptedKey = new byte[encLen];
            in.readFully(encryptedKey);

            // Derive key and decrypt
            SecretKey secretKey = deriveKey(masterPassword, salt);
            Cipher cipher = Cipher.getInstance(ENCRYPTION_ALGORITHM);
            cipher.init(Cipher.DECRYPT_MODE, secretKey, new GCMParameterSpec(GCM_TAG_LENGTH, iv));
            byte[] privateKeyBytes = cipher.doFinal(encryptedKey);

            this.privateKey = keyFactory.generatePrivate(new PKCS8EncodedKeySpec(privateKeyBytes));
        }

        log.debug("Loaded license signing keys");
    }

    /**
     * Load only public key (for verification-only mode on client machines).
     */
    public void loadPublicKeyOnly() throws Exception {
        if (!Files.exists(publicKeyPath)) {
            throw new FileNotFoundException("Public key not found: " + publicKeyPath);
        }
        String publicKeyBase64 = Files.readString(publicKeyPath).trim();
        byte[] publicKeyBytes = Base64.getDecoder().decode(publicKeyBase64);
        KeyFactory keyFactory = KeyFactory.getInstance(KEY_ALGORITHM);
        this.publicKey = keyFactory.generatePublic(new X509EncodedKeySpec(publicKeyBytes));
        this.privateKey = null; // Verification only
        log.info("Loaded public key for verification-only mode");
    }

    /**
     * Import public key from Base64 string (for distributing to client machines).
     */
    public void importPublicKey(String publicKeyBase64) throws Exception {
        byte[] publicKeyBytes = Base64.getDecoder().decode(publicKeyBase64.trim());
        KeyFactory keyFactory = KeyFactory.getInstance(KEY_ALGORITHM);
        this.publicKey = keyFactory.generatePublic(new X509EncodedKeySpec(publicKeyBytes));

        // Save to file
        Files.createDirectories(publicKeyPath.getParent());
        Files.writeString(publicKeyPath, publicKeyBase64.trim());

        log.info("Imported and saved public key");
    }

    /**
     * Export public key as Base64 string.
     */
    public String exportPublicKey() {
        if (publicKey == null) {
            return null;
        }
        return Base64.getEncoder().encodeToString(publicKey.getEncoded());
    }

    /**
     * Derive encryption key from password using PBKDF2.
     */
    private SecretKey deriveKey(String password, byte[] salt) throws Exception {
        SecretKeyFactory factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
        PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, PBKDF2_ITERATIONS, KEY_LENGTH);
        SecretKey tmp = factory.generateSecret(spec);
        return new SecretKeySpec(tmp.getEncoded(), "AES");
    }

    /**
     * Create and sign a new license.
     */
    public UserLicense createLicense(String username, String email, Role role,
                                      String issuer, int validDays) throws Exception {
        if (privateKey == null) {
            throw new IllegalStateException("Private key not loaded - cannot sign licenses");
        }

        UserLicense license = UserLicense.create(username, email, role);
        license.setIssuer(issuer);
        license.setIssuedAt(Instant.now());

        if (validDays > 0) {
            license.setExpiresAt(Instant.now().plus(validDays, ChronoUnit.DAYS));
        }

        // Sign the license
        signLicense(license);

        return license;
    }

    /**
     * Sign a license with the private key.
     */
    public void signLicense(UserLicense license) throws Exception {
        if (privateKey == null) {
            throw new IllegalStateException("Private key not loaded - cannot sign licenses");
        }

        String dataToSign = license.getSignableData();

        Signature sig = Signature.getInstance(SIGNATURE_ALGORITHM);
        sig.initSign(privateKey);
        sig.update(dataToSign.getBytes(StandardCharsets.UTF_8));
        byte[] signatureBytes = sig.sign();

        license.setSignature(Base64.getEncoder().encodeToString(signatureBytes));
        license.setSignatureValid(true);

        log.debug("Signed license for user: {}", license.getUsername());
    }

    /**
     * Verify a license signature.
     */
    public boolean verifyLicense(UserLicense license) {
        if (publicKey == null) {
            license.setSignatureError("Public key not loaded");
            license.setSignatureValid(false);
            return false;
        }

        if (license.getSignature() == null || license.getSignature().isEmpty()) {
            license.setSignatureError("License has no signature");
            license.setSignatureValid(false);
            return false;
        }

        try {
            String dataToVerify = license.getSignableData();
            byte[] signatureBytes = Base64.getDecoder().decode(license.getSignature());

            Signature sig = Signature.getInstance(SIGNATURE_ALGORITHM);
            sig.initVerify(publicKey);
            sig.update(dataToVerify.getBytes(StandardCharsets.UTF_8));

            boolean valid = sig.verify(signatureBytes);
            license.setSignatureValid(valid);

            if (!valid) {
                license.setSignatureError("Signature verification failed - license may be tampered");
            }

            return valid;
        } catch (Exception e) {
            license.setSignatureError("Signature verification error: " + e.getMessage());
            license.setSignatureValid(false);
            return false;
        }
    }

    /**
     * Validate a license completely (signature, expiration, machine binding).
     */
    public LicenseValidationResult validateLicense(UserLicense license) {
        LicenseValidationResult result = new LicenseValidationResult();

        // 1. Verify signature
        if (!verifyLicense(license)) {
            result.setValid(false);
            result.setError("Invalid signature: " + license.getSignatureError());
            return result;
        }

        // 2. Check revocation
        if (license.getLicenseId() != null && revokedLicenseIds.contains(license.getLicenseId())) {
            result.setValid(false);
            result.setError("License has been revoked by administrator");
            return result;
        }

        // 3. Check expiration
        if (license.isExpired()) {
            result.setValid(false);
            result.setError("License expired on " + license.getExpiresAt());
            return result;
        }

        // 4. Check machine binding
        String currentMachineId = getMachineId();
        if (!license.isValidForMachine(currentMachineId)) {
            result.setValid(false);
            result.setError("License not valid for this machine");
            return result;
        }

        // All checks passed
        result.setValid(true);
        result.setLicense(license);

        // Add warnings
        if (license.getDaysUntilExpiration() <= 30) {
            result.addWarning("License expires in " + license.getDaysUntilExpiration() + " days");
        }

        return result;
    }

    /**
     * Revoke a license by ID. Revoked licenses will fail validation.
     */
    public void revokeLicense(String licenseId) {
        if (licenseId != null) {
            revokedLicenseIds.add(licenseId);
            log.info("Revoked license: {}", licenseId);
        }
    }

    /**
     * Check if a license ID is revoked.
     */
    public boolean isRevoked(String licenseId) {
        return licenseId != null && revokedLicenseIds.contains(licenseId);
    }

    /**
     * Load revoked license IDs from vault settings JSON.
     */
    public void loadRevokedIds(String json) {
        revokedLicenseIds.clear();
        if (json == null || json.isBlank() || "[]".equals(json.trim())) return;
        try {
            com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
            java.util.List<String> ids = mapper.readValue(json,
                    mapper.getTypeFactory().constructCollectionType(java.util.List.class, String.class));
            revokedLicenseIds.addAll(ids);
            log.info("Loaded {} revoked license IDs", ids.size());
        } catch (Exception e) {
            log.warn("Failed to parse revoked license IDs", e);
        }
    }

    /**
     * Export revoked license IDs as JSON array string for vault storage.
     */
    public String exportRevokedIds() {
        try {
            return new com.fasterxml.jackson.databind.ObjectMapper()
                    .writeValueAsString(new java.util.ArrayList<>(revokedLicenseIds));
        } catch (Exception e) {
            return "[]";
        }
    }

    /**
     * Get count of revoked licenses.
     */
    public int getRevokedCount() {
        return revokedLicenseIds.size();
    }

    /**
     * Save license to file.
     */
    public void saveLicense(UserLicense license, Path path) throws IOException {
        String json = license.toJson();
        Files.writeString(path, json);
        log.info("Saved license to: {}", path);
    }

    /**
     * Load license from file.
     */
    public UserLicense loadLicense(Path path) throws IOException {
        String json = Files.readString(path);
        UserLicense license = UserLicense.fromJson(json);
        verifyLicense(license); // Set signature validity
        return license;
    }

    /**
     * Generate a unique machine ID based on hardware.
     */
    public static String getMachineId() {
        try {
            StringBuilder sb = new StringBuilder();

            // Get network interfaces
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            while (interfaces.hasMoreElements()) {
                NetworkInterface ni = interfaces.nextElement();
                byte[] mac = ni.getHardwareAddress();
                if (mac != null && mac.length > 0) {
                    for (byte b : mac) {
                        sb.append(String.format("%02X", b));
                    }
                    break; // Use first valid MAC
                }
            }

            // Add OS info
            sb.append("-").append(System.getProperty("os.name").hashCode());
            sb.append("-").append(System.getProperty("user.name").hashCode());

            // Hash the result
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] hash = md.digest(sb.toString().getBytes(StandardCharsets.UTF_8));

            // Return first 16 bytes as hex
            StringBuilder result = new StringBuilder();
            for (int i = 0; i < 8; i++) {
                result.append(String.format("%02x", hash[i]));
            }
            return result.toString();
        } catch (Exception e) {
            log.warn("Could not generate machine ID: {}", e.getMessage());
            return "unknown";
        }
    }

    /**
     * Check if we can sign licenses (have private key).
     */
    public boolean canSign() {
        return privateKey != null;
    }

    /**
     * Check if we can verify licenses (have public key).
     */
    public boolean canVerify() {
        return publicKey != null;
    }

    /**
     * Result of license validation.
     */
    public static class LicenseValidationResult {
        private boolean valid;
        private String error;
        private UserLicense license;
        private java.util.List<String> warnings = new java.util.ArrayList<>();

        public boolean isValid() {
            return valid;
        }

        public void setValid(boolean valid) {
            this.valid = valid;
        }

        public String getError() {
            return error;
        }

        public void setError(String error) {
            this.error = error;
        }

        public UserLicense getLicense() {
            return license;
        }

        public void setLicense(UserLicense license) {
            this.license = license;
        }

        public java.util.List<String> getWarnings() {
            return warnings;
        }

        public void addWarning(String warning) {
            this.warnings.add(warning);
        }

        public boolean hasWarnings() {
            return !warnings.isEmpty();
        }
    }
}
