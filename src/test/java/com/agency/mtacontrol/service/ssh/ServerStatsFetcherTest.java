package com.agency.mtacontrol.service.ssh;

import com.agency.mtacontrol.ui.components.ServerStatsWidget;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pure-logic tests for {@link ServerStatsFetcher#parse(String)}. These verify
 * the parser tolerates real-world output from top/free/df on different distros.
 */
class ServerStatsFetcherTest {

    @Test
    void parsesStandardOutput() {
        String stdout = """
                ===CPU===
                %Cpu(s):  3.2 us,  0.8 sy,  0.0 ni, 90.5 id,  0.5 wa,  0.0 hi,  5.0 si,  0.0 st
                ===MEM===
                8000 3200
                ===DISK===
                42%
                """;
        ServerStatsWidget.Stats stats = ServerStatsFetcher.parse(stdout);

        // CPU: 100 - 90.5 = 9.5
        assertEquals(9.5, stats.cpuPercent, 0.01);
        // Memory: 3200/8000 * 100 = 40
        assertEquals(40.0, stats.memoryPercent, 0.01);
        assertEquals(42.0, stats.diskPercent, 0.01);
    }

    @Test
    void parsesUbuntuTopFormat() {
        // Ubuntu "top -bn1" prefixes the line with "%Cpu(s):"
        String stdout = """
                ===CPU===
                %Cpu(s): 12.5 us,  4.0 sy,  0.0 ni, 82.5 id,  0.5 wa,  0.0 hi,  0.5 si,  0.0 st
                ===MEM===
                16000 12000
                ===DISK===
                88%
                """;
        ServerStatsWidget.Stats stats = ServerStatsFetcher.parse(stdout);
        assertEquals(17.5, stats.cpuPercent, 0.01);
        assertEquals(75.0, stats.memoryPercent, 0.01);
        assertEquals(88.0, stats.diskPercent, 0.01);
    }

    @Test
    void clampsValuesToZeroToHundred() {
        String stdout = """
                ===CPU===
                %Cpu(s):  0.0 us,  0.0 sy,  0.0 ni,100.0 id,  0.0 wa
                ===MEM===
                1000 0
                ===DISK===
                0%
                """;
        ServerStatsWidget.Stats stats = ServerStatsFetcher.parse(stdout);
        assertEquals(0.0, stats.cpuPercent, 0.01);
        assertEquals(0.0, stats.memoryPercent, 0.01);
        assertEquals(0.0, stats.diskPercent, 0.01);
    }

    @Test
    void handlesMissingSections() {
        // If a section is missing (e.g. command failed partially),
        // the parser must not throw — missing metrics default to 0.
        String stdout = """
                ===CPU===
                %Cpu(s):  5.0 us,  0.0 sy,  0.0 ni, 95.0 id
                """;
        ServerStatsWidget.Stats stats = ServerStatsFetcher.parse(stdout);
        assertEquals(5.0, stats.cpuPercent, 0.01);
        assertEquals(0.0, stats.memoryPercent, 0.01);
        assertEquals(0.0, stats.diskPercent, 0.01);
    }

    @Test
    void handlesMalformedLinesTolerantly() {
        String stdout = """
                ===CPU===
                garbage line
                ===MEM===
                also garbage
                ===DISK===
                42%
                """;
        ServerStatsWidget.Stats stats = ServerStatsFetcher.parse(stdout);
        // CPU and MEM failed to parse → 0. Disk parsed OK.
        assertEquals(0.0, stats.cpuPercent, 0.01);
        assertEquals(0.0, stats.memoryPercent, 0.01);
        assertEquals(42.0, stats.diskPercent, 0.01);
    }

    @Test
    void parseNeverReturnsOutOfRangeValues() {
        String stdout = """
                ===CPU===
                %Cpu(s):  -5 us,  0.0 sy,  0.0 ni, 150.0 id
                ===MEM===
                100 200
                ===DISK===
                200%
                """;
        ServerStatsWidget.Stats stats = ServerStatsFetcher.parse(stdout);
        assertTrue(stats.cpuPercent >= 0 && stats.cpuPercent <= 100);
        assertTrue(stats.memoryPercent >= 0 && stats.memoryPercent <= 100);
        assertTrue(stats.diskPercent >= 0 && stats.diskPercent <= 100);
    }
}
