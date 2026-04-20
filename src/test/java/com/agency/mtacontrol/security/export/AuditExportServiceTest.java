package com.agency.mtacontrol.security.export;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AuditExportServiceTest {

    @Test
    void csvEscapeLeavesSimpleStringsAlone() {
        assertEquals("alice", AuditExportService.csvEscape("alice"));
        assertEquals("LOGIN", AuditExportService.csvEscape("LOGIN"));
        assertEquals("", AuditExportService.csvEscape(null));
        assertEquals("", AuditExportService.csvEscape(""));
    }

    @Test
    void csvEscapeQuotesOnComma() {
        assertEquals("\"a,b\"", AuditExportService.csvEscape("a,b"));
    }

    @Test
    void csvEscapeQuotesOnEmbeddedQuote() {
        assertEquals("\"she said \"\"hi\"\"\"", AuditExportService.csvEscape("she said \"hi\""));
    }

    @Test
    void csvEscapeQuotesOnNewline() {
        assertEquals("\"line1\nline2\"", AuditExportService.csvEscape("line1\nline2"));
    }

    @Test
    void csvEscapeQuotesOnCarriageReturn() {
        assertEquals("\"a\rb\"", AuditExportService.csvEscape("a\rb"));
    }
}
