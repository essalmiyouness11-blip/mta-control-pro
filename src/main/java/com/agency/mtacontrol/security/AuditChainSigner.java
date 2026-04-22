package com.agency.mtacontrol.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HexFormat;

/**
 * Computes tamper-evident HMAC signatures for audit log entries using the
 * standard append-only hash-chain pattern (same idea as git, Certificate
 * Transparency, and blockchain Merkle chains).
 *
 * <p>Each entry gets:
 * <ul>
 *   <li>{@code prevHmac} — copy of the previous entry's hmac, forming the chain link</li>
 *   <li>{@code hmac} — HMAC-SHA-256 over ({@code prevHmac} + canonical-entry-bytes)</li>
 * </ul>
 *
 * <p>If a past entry is modified, its hmac no longer matches the content →
 * verifier reports the exact row of tampering. If an entry is deleted,
 * the {@code prevHmac} of the next entry no longer matches the {@code hmac}
 * of the one before the deletion. Both are detectable.
 *
 * <p>Silent <em>trailing</em> deletion (wipe entries from row N to end) is
 * detected separately by comparing the last-known chain tip with a periodic
 * snapshot stored by {@code AuditLogger}.
 *
 * <p>Key storage: HMAC key is 32 random bytes stored at
 * {@code ~/.config/mta-control-center-preview/audit-hmac.key} with 0600 permissions.
 * First call generates the key if missing.
 */
public final class AuditChainSigner {

    private static final Logger log = LoggerFactory.getLogger(AuditChainSigner.class);
    private static final String HMAC_ALGORITHM = "HmacSHA256";
    private static final int KEY_SIZE_BYTES = 32;

    /** Genesis hmac — used as prevHmac for the very first entry. Stable across runs. */
    public static final String GENESIS_HMAC = "0000000000000000000000000000000000000000000000000000000000000000";

    private final SecretKeySpec keySpec;

    /**
     * Create or load the signing key from the standard location.
     * If the file doesn't exist, a fresh 256-bit key is generated and persisted.
     */
    public AuditChainSigner() {
        this(defaultKeyPath());
    }

    public AuditChainSigner(Path keyPath) {
        try {
            byte[] key = loadOrCreateKey(keyPath);
            this.keySpec = new SecretKeySpec(key, HMAC_ALGORITHM);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to initialize audit chain signer", e);
        }
    }

    private static Path defaultKeyPath() {
        return Paths.get(System.getProperty("user.home"),
                ".config", "mta-control-center-preview", "audit-hmac.key");
    }

    private byte[] loadOrCreateKey(Path path) throws Exception {
        if (Files.exists(path)) {
            byte[] existing = Files.readAllBytes(path);
            if (existing.length == KEY_SIZE_BYTES) return existing;
            log.warn("Audit HMAC key at {} has wrong size ({} bytes) — regenerating", path, existing.length);
        }
        Files.createDirectories(path.getParent());
        byte[] fresh = new byte[KEY_SIZE_BYTES];
        new SecureRandom().nextBytes(fresh);
        Files.write(path, fresh);
        try {
            Files.setPosixFilePermissions(path, java.util.EnumSet.of(
                    java.nio.file.attribute.PosixFilePermission.OWNER_READ,
                    java.nio.file.attribute.PosixFilePermission.OWNER_WRITE));
        } catch (UnsupportedOperationException ignored) { /* Windows */ }
        log.info("Generated fresh audit HMAC key at {}", path);
        return fresh;
    }

    /**
     * Sign an audit entry. Returns the hex-encoded HMAC.
     *
     * @param prevHmac hex-encoded hmac of the previous entry (or {@link #GENESIS_HMAC})
     * @param canonicalEntryBytes the entry's canonical byte representation
     *                            (see {@link #canonicalize})
     */
    public String sign(String prevHmac, byte[] canonicalEntryBytes) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(keySpec);
            mac.update(prevHmac.getBytes(StandardCharsets.UTF_8));
            mac.update(canonicalEntryBytes);
            return HexFormat.of().formatHex(mac.doFinal());
        } catch (Exception e) {
            throw new IllegalStateException("HMAC computation failed", e);
        }
    }

    /**
     * Verify that {@code expectedHmac} matches the signature computed from
     * {@code prevHmac} + {@code canonicalEntryBytes}. Constant-time compare.
     */
    public boolean verify(String prevHmac, byte[] canonicalEntryBytes, String expectedHmac) {
        if (expectedHmac == null) return false;
        String actual = sign(prevHmac, canonicalEntryBytes);
        byte[] a = actual.getBytes(StandardCharsets.UTF_8);
        byte[] b = expectedHmac.getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(a, b);
    }

    /**
     * Canonical byte form of an entry — fields concatenated in a stable order,
     * separated by null bytes. Chosen instead of JSON to avoid whitespace/key-order
     * drift between Jackson versions.
     */
    public static byte[] canonicalize(String timestamp, String action, String details,
                                       String additionalData, String username,
                                       String sessionId, String machineId, String role) {
        StringBuilder sb = new StringBuilder()
                .append(nullSafe(timestamp)).append('\0')
                .append(nullSafe(action)).append('\0')
                .append(nullSafe(details)).append('\0')
                .append(nullSafe(additionalData)).append('\0')
                .append(nullSafe(username)).append('\0')
                .append(nullSafe(sessionId)).append('\0')
                .append(nullSafe(machineId)).append('\0')
                .append(nullSafe(role));
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static String nullSafe(String s) { return s == null ? "" : s; }
}
