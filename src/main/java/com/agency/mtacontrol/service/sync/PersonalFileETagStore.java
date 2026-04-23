package com.agency.mtacontrol.service.sync;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;

/**
 * Per-user file ETag side-cars on local disk. For a payload file like
 * {@code users/bob/workspace.enc}, the ETag is written next to it as
 * {@code users/bob/workspace.enc.etag} — plain UTF-8, contents are the raw
 * ETag string S3 returned (quotes and all, since S3 ETags include them).
 *
 * <p>Side-cars live next to the payload so that:
 * <ul>
 *   <li>backup/restore copies them together</li>
 *   <li>clearing a user's cache (rm -rf users/bob) drops them too</li>
 *   <li>no central registry needs schema migrations</li>
 * </ul>
 *
 * <p>ETags are advisory — missing or corrupt side-cars cause push to fall
 * back to {@code If-None-Match:"*"} (refuse-if-exists), which is the correct
 * safe default when we don't know what's out there.
 */
public final class PersonalFileETagStore {

    private static final Logger log = LoggerFactory.getLogger(PersonalFileETagStore.class);

    private PersonalFileETagStore() {}

    /** Path of the side-car for a given payload file. */
    public static Path sidecar(Path payloadPath) {
        return payloadPath.resolveSibling(payloadPath.getFileName() + ".etag");
    }

    /** Read the cached ETag, or null if the side-car is missing/unreadable. */
    public static String read(Path payloadPath) {
        Path side = sidecar(payloadPath);
        if (!Files.exists(side)) return null;
        try {
            String content = Files.readString(side, StandardCharsets.UTF_8).trim();
            return content.isEmpty() ? null : content;
        } catch (IOException e) {
            log.debug("Could not read ETag side-car {}: {}", side, e.getMessage());
            return null;
        }
    }

    /**
     * Atomically write the ETag side-car. Parent directory must already
     * exist (payload file is presumably just written there).
     */
    public static void write(Path payloadPath, String eTag) {
        if (eTag == null || eTag.isBlank()) return;
        Path side = sidecar(payloadPath);
        Path tmp = side.resolveSibling(side.getFileName() + ".tmp");
        try {
            Files.write(tmp, eTag.getBytes(StandardCharsets.UTF_8),
                    StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
            Files.move(tmp, side,
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            log.warn("Could not write ETag side-car {}: {}", side, e.getMessage());
            try { Files.deleteIfExists(tmp); } catch (IOException ignored) {}
        }
    }

    /** Remove the side-car (typical after a CONFLICT, so next push refuses
     *  to assume staleness of whatever is remote). */
    public static void clear(Path payloadPath) {
        try { Files.deleteIfExists(sidecar(payloadPath)); }
        catch (IOException e) { log.debug("Could not clear ETag side-car: {}", e.getMessage()); }
    }
}
