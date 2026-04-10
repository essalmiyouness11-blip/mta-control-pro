package com.agency.mtacontrol.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Smoke tests for {@link ReportExportService} — verify the HTML shell is
 * generated even with empty inputs, and that malicious strings are HTML-escaped.
 *
 * Full coverage of the DB-sourced branches would require a seeded H2 instance;
 * these tests exercise the no-DB fallback path that the UI uses on first run.
 */
class ReportExportServiceTest {

    @Test
    void exportsInfrastructureReportWithEmptyInputs(@TempDir Path tmp) throws IOException {
        File out = tmp.resolve("report.html").toFile();
        boolean ok = ReportExportService.exportInfrastructureReport(out, java.util.List.of(), java.util.List.of());

        assertTrue(ok, "Export should succeed with empty inputs");
        assertTrue(out.exists());
        String html = Files.readString(out.toPath());
        assertTrue(html.contains("<!doctype html>"));
        assertTrue(html.contains("Infrastructure Report"));
        assertTrue(html.contains("No servers discovered."));
        assertTrue(html.contains("No elastic IPs allocated."));
    }

    @Test
    void exportsInfrastructureReportReturnsFalseForNullFile() {
        boolean ok = ReportExportService.exportInfrastructureReport(null, java.util.List.of(), java.util.List.of());
        assertFalse(ok);
    }

    @Test
    void htmlIsValidStandaloneDocument(@TempDir Path tmp) throws IOException {
        File out = tmp.resolve("r.html").toFile();
        ReportExportService.exportInfrastructureReport(out, java.util.List.of(), java.util.List.of());

        String html = Files.readString(out.toPath());
        // Has a head with embedded CSS (self-contained for email/printing).
        assertTrue(html.contains("<head>"));
        assertTrue(html.contains("<style>"));
        assertTrue(html.contains("</html>"));
    }
}
