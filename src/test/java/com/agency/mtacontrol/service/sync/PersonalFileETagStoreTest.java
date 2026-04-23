package com.agency.mtacontrol.service.sync;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Characterization tests for the ETag side-car store. Pure file I/O, no
 * JavaFX Toolkit needed — these run on every JDK.
 */
class PersonalFileETagStoreTest {

    @Test
    void sidecarPath_isSiblingWithEtagSuffix(@TempDir Path tmp) {
        Path payload = tmp.resolve("workspace.enc");
        Path side = PersonalFileETagStore.sidecar(payload);

        assertEquals(tmp.resolve("workspace.enc.etag"), side,
                "Side-car must sit next to payload with .etag suffix");
    }

    @Test
    void read_returnsNullWhenSidecarMissing(@TempDir Path tmp) throws IOException {
        Path payload = tmp.resolve("vault.enc");
        Files.writeString(payload, "not used");

        assertNull(PersonalFileETagStore.read(payload),
                "Missing side-car must surface as null, not empty string");
    }

    @Test
    void write_persistsEtagExactly(@TempDir Path tmp) throws IOException {
        Path payload = tmp.resolve("workspace.enc");
        Files.writeString(payload, "ciphertext");

        String etag = "\"abc123def456\"";
        PersonalFileETagStore.write(payload, etag);

        String roundTripped = PersonalFileETagStore.read(payload);
        assertEquals(etag, roundTripped,
                "ETag must come back byte-for-byte — quotes included");
    }

    @Test
    void write_ignoresNullAndBlank(@TempDir Path tmp) throws IOException {
        Path payload = tmp.resolve("vault.enc");
        Files.writeString(payload, "x");

        PersonalFileETagStore.write(payload, null);
        PersonalFileETagStore.write(payload, "");
        PersonalFileETagStore.write(payload, "   ");

        assertFalse(Files.exists(PersonalFileETagStore.sidecar(payload)),
                "Null/blank ETags must never create a side-car file");
    }

    @Test
    void write_overwritesExistingSidecar(@TempDir Path tmp) throws IOException {
        Path payload = tmp.resolve("workspace.enc");
        Files.writeString(payload, "x");

        PersonalFileETagStore.write(payload, "\"v1\"");
        PersonalFileETagStore.write(payload, "\"v2\"");

        assertEquals("\"v2\"", PersonalFileETagStore.read(payload),
                "Subsequent writes must replace the side-car, not append");
    }

    @Test
    void clear_removesSidecar(@TempDir Path tmp) throws IOException {
        Path payload = tmp.resolve("vault.enc");
        Files.writeString(payload, "x");
        PersonalFileETagStore.write(payload, "\"etag\"");
        assertTrue(Files.exists(PersonalFileETagStore.sidecar(payload)));

        PersonalFileETagStore.clear(payload);

        assertFalse(Files.exists(PersonalFileETagStore.sidecar(payload)));
        assertNull(PersonalFileETagStore.read(payload));
    }

    @Test
    void clear_idempotentWhenSidecarAlreadyMissing(@TempDir Path tmp) throws IOException {
        Path payload = tmp.resolve("vault.enc");
        Files.writeString(payload, "x");

        // Must not throw even though no side-car exists.
        assertDoesNotThrow(() -> PersonalFileETagStore.clear(payload));
    }

    @Test
    void read_trimsWhitespaceAroundEtag(@TempDir Path tmp) throws IOException {
        Path payload = tmp.resolve("vault.enc");
        Files.writeString(payload, "x");

        // Simulate an editor that re-saved the file with a trailing newline.
        Path side = PersonalFileETagStore.sidecar(payload);
        Files.writeString(side, "  \"etag\"  \n", StandardCharsets.UTF_8);

        assertEquals("\"etag\"", PersonalFileETagStore.read(payload),
                "Reader must tolerate leading/trailing whitespace");
    }

    @Test
    void read_returnsNullOnEmptyFile(@TempDir Path tmp) throws IOException {
        Path payload = tmp.resolve("vault.enc");
        Files.writeString(payload, "x");
        Path side = PersonalFileETagStore.sidecar(payload);
        Files.writeString(side, "", StandardCharsets.UTF_8);

        assertNull(PersonalFileETagStore.read(payload),
                "Empty side-car is not a valid ETag; reader must return null");
    }
}
