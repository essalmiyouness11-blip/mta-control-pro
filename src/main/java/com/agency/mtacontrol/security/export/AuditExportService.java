package com.agency.mtacontrol.security.export;

import com.agency.mtacontrol.security.AuditLogger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * Pure-logic service that renders audit entries to CSV. Used by both the
 * admin-triggered export in {@link com.agency.mtacontrol.ui.components.diagnostics.AuditLogViewerDialog}
 * and the automatic {@link ScheduledAuditExporter}. RFC-4180 escape rules
 * applied so spreadsheet software opens the files cleanly.
 */
public final class AuditExportService {

    private static final Logger log = LoggerFactory.getLogger(AuditExportService.class);

    private static final DateTimeFormatter TS_FMT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault());

    private AuditExportService() {}

    /**
     * Write audit entries from the given date range (inclusive) as CSV to
     * {@code outputFile}. Returns the number of rows written (excluding header).
     *
     * @throws java.io.IOException on file write failure
     */
    public static int exportToCsv(LocalDate fromDay, LocalDate toDay, Path outputFile) throws Exception {
        LocalDateTime from = fromDay.atStartOfDay();
        LocalDateTime to = toDay.atTime(23, 59, 59);
        List<AuditLogger.AuditEntry> entries = AuditLogger.getInstance().readEntries(from, to);

        Files.createDirectories(outputFile.getParent());
        int rows = 0;
        try (BufferedWriter bw = Files.newBufferedWriter(outputFile, StandardCharsets.UTF_8)) {
            bw.write("timestamp,user,action,details,machine,role");
            bw.newLine();
            for (AuditLogger.AuditEntry e : entries) {
                bw.write(csvEscape(e.getTimestamp() != null ? TS_FMT.format(e.getTimestamp()) : ""));
                bw.write(',');
                bw.write(csvEscape(e.getUsername()));
                bw.write(',');
                bw.write(csvEscape(e.getAction()));
                bw.write(',');
                bw.write(csvEscape(e.getDetails()));
                bw.write(',');
                bw.write(csvEscape(e.getMachineId()));
                bw.write(',');
                bw.write(csvEscape(e.getRole()));
                bw.newLine();
                rows++;
            }
        }
        try {
            Files.setPosixFilePermissions(outputFile, java.util.EnumSet.of(
                    java.nio.file.attribute.PosixFilePermission.OWNER_READ,
                    java.nio.file.attribute.PosixFilePermission.OWNER_WRITE));
        } catch (UnsupportedOperationException ignored) { /* Windows */ }
        log.info("Exported {} audit entries to {}", rows, outputFile);
        return rows;
    }

    /** RFC 4180 escape — quote if contains comma/quote/newline; double internal quotes. */
    public static String csvEscape(String s) {
        if (s == null) return "";
        if (s.contains(",") || s.contains("\"") || s.contains("\n") || s.contains("\r")) {
            return "\"" + s.replace("\"", "\"\"") + "\"";
        }
        return s;
    }
}
