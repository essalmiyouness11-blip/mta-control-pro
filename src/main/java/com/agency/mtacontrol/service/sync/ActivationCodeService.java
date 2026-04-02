package com.agency.mtacontrol.service.sync;

import com.agency.mtacontrol.model.TeamSyncConfig;
import com.agency.mtacontrol.security.CryptoEngine;
import com.agency.mtacontrol.security.SecureMemory;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * Generates and validates activation codes for operator onboarding.
 *
 * The activation code is SELF-CONTAINED — it embeds everything needed to set up
 * a fresh machine: Team Sync config, user identity (username + role), and the
 * vault master password. The operator only needs the code and chooses their own password.
 *
 * Flow:
 * 1. Admin creates activation code (embeds: username, role, S3 config, master password)
 * 2. Operator enters code + chooses username/password on fresh machine
 * 3. App decodes code → configures Team Sync → pulls vault → creates local user → signs in
 *
 * Format: MTA: + Base64(encrypt(gzip(JSON)))
 */
public class ActivationCodeService {

    private static final Logger log = LoggerFactory.getLogger(ActivationCodeService.class);
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String CODE_PREFIX = "MTA:";

    // App-level key for encryption (the entire code is encrypted with this)
    private static final char[] APP_KEY = "MTA-Control-Activation-Code-V1!!".toCharArray();

    private ActivationCodeService() {}

    /**
     * Decoded activation code payload.
     */
    public static class ActivationPayload {
        public String type;
        public String username;       // Pre-assigned username
        public String role;           // ADMIN, OPERATOR, VIEWER
        public String bucket;
        public String region;
        public String prefix;
        public String accessKeyId;
        public String secretAccessKey;
        public String masterPassword; // Vault master password (decrypted from code)
        public Instant expiresAt;
        public int version;
    }

    /**
     * Generate an activation code.
     *
     * @param syncConfig     Team Sync S3 configuration
     * @param username       Pre-assigned username for the operator
     * @param role           Role name (ADMIN, OPERATOR, VIEWER)
     * @param masterPassword The vault master password to embed
     * @return The activation code string (MTA:...)
     */
    public static String generateCode(TeamSyncConfig syncConfig, String username,
                                       String role, char[] masterPassword) throws Exception {
        // Build payload JSON
        ObjectNode payload = JSON.createObjectNode();
        payload.put("type", "activation");
        payload.put("username", username);
        payload.put("role", role);
        payload.put("bucket", syncConfig.getBucket());
        payload.put("region", syncConfig.getRegion());
        payload.put("prefix", syncConfig.getPrefix());
        payload.put("accessKeyId", syncConfig.getAccessKeyId());
        payload.put("secretAccessKey", syncConfig.getSecretAccessKey());
        payload.put("masterPassword", new String(masterPassword));
        payload.put("expiresAt", Instant.now().plus(7, ChronoUnit.DAYS).toString());
        payload.put("version", 2);

        byte[] jsonBytes = JSON.writeValueAsBytes(payload);

        // Compress
        byte[] compressed = gzipCompress(jsonBytes);

        // Encrypt with app key (protects everything including master password)
        CryptoEngine crypto = new CryptoEngine();
        byte[] encrypted = crypto.encrypt(compressed, APP_KEY);

        // Encode as Base64
        String encoded = Base64.getEncoder().encodeToString(encrypted);

        log.info("Generated activation code for user: {} (role: {})", username, role);
        return CODE_PREFIX + encoded;
    }

    /**
     * Decode an activation code string into its payload.
     */
    public static ActivationPayload decodeCode(String code) throws Exception {
        if (code == null || !code.startsWith(CODE_PREFIX)) {
            throw new IllegalArgumentException("Invalid activation code format. Code must start with 'MTA:'");
        }

        String b64 = code.substring(CODE_PREFIX.length()).trim();
        byte[] encrypted = Base64.getDecoder().decode(b64);

        // Decrypt with app key
        CryptoEngine crypto = new CryptoEngine();
        byte[] compressed = crypto.decrypt(encrypted, APP_KEY);

        // Decompress
        byte[] jsonBytes = gzipDecompress(compressed);

        // Parse JSON
        JsonNode json = JSON.readTree(jsonBytes);

        ActivationPayload payload = new ActivationPayload();
        payload.type = json.has("type") ? json.get("type").asText() : "activation";
        payload.version = json.has("version") ? json.get("version").asInt() : 1;

        // V2 format: username + role + masterPassword in plain
        payload.username = json.has("username") ? json.get("username").asText() : null;
        payload.role = json.has("role") ? json.get("role").asText() : "OPERATOR";
        payload.masterPassword = json.has("masterPassword") ? json.get("masterPassword").asText() : null;

        payload.bucket = json.get("bucket").asText();
        payload.region = json.get("region").asText();
        payload.prefix = json.get("prefix").asText();
        payload.accessKeyId = json.get("accessKeyId").asText();
        payload.secretAccessKey = json.get("secretAccessKey").asText();
        payload.expiresAt = Instant.parse(json.get("expiresAt").asText());

        if (!"activation".equals(payload.type)) {
            throw new IllegalArgumentException("Not an activation code");
        }

        return payload;
    }

    /**
     * Check if the activation code has expired.
     */
    public static boolean isExpired(ActivationPayload payload) {
        return payload.expiresAt != null && Instant.now().isAfter(payload.expiresAt);
    }

    /**
     * Build a TeamSyncConfig from the activation payload.
     */
    public static TeamSyncConfig toSyncConfig(ActivationPayload payload) {
        TeamSyncConfig config = new TeamSyncConfig();
        config.setBucket(payload.bucket);
        config.setRegion(payload.region);
        config.setPrefix(payload.prefix);
        config.setAccessKeyId(payload.accessKeyId);
        config.setSecretAccessKey(payload.secretAccessKey);
        config.setEnabled(true);
        config.setTeamId(payload.prefix != null ? payload.prefix.replace("teams/", "") : "default");
        return config;
    }

    private static byte[] gzipCompress(byte[] data) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (GZIPOutputStream gzip = new GZIPOutputStream(baos)) {
            gzip.write(data);
        }
        return baos.toByteArray();
    }

    private static byte[] gzipDecompress(byte[] data) throws IOException {
        ByteArrayInputStream bais = new ByteArrayInputStream(data);
        try (GZIPInputStream gzip = new GZIPInputStream(bais);
             ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
            byte[] buf = new byte[1024];
            int len;
            while ((len = gzip.read(buf)) != -1) {
                baos.write(buf, 0, len);
            }
            return baos.toByteArray();
        }
    }
}
