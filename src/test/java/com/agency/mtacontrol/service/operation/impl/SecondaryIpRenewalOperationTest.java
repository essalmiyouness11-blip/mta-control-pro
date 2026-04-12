package com.agency.mtacontrol.service.operation.impl;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for the text-parsing helpers in {@link SecondaryIpRenewalOperation}.
 * These methods drive per-target live updates during execution by extracting
 * IPv4 addresses and phase labels from the {@code SecondaryIPRenewalService}'s
 * progress messages. Getting them wrong means the before/after table doesn't
 * light up, so these tests pin the parsing contract.
 */
class SecondaryIpRenewalOperationTest {

    // ==================== extractIpv4s ====================

    @Test
    void extractIpv4s_singleIp() {
        List<String> ips = SecondaryIpRenewalOperation.extractIpv4s(
                "Released | 1.2.3.4");
        assertEquals(List.of("1.2.3.4"), ips);
    }

    @Test
    void extractIpv4s_multipleIps() {
        List<String> ips = SecondaryIpRenewalOperation.extractIpv4s(
                "Allocated | 5.6.7.8 -> 10.0.0.5");
        assertEquals(List.of("5.6.7.8", "10.0.0.5"), ips);
    }

    @Test
    void extractIpv4s_ipsEmbeddedInText() {
        List<String> ips = SecondaryIpRenewalOperation.extractIpv4s(
                "RDNS Remove | done 3/12 | 52.14.200.77");
        assertEquals(List.of("52.14.200.77"), ips);
    }

    @Test
    void extractIpv4s_noIps() {
        List<String> ips = SecondaryIpRenewalOperation.extractIpv4s(
                "Starting renewal for 5 instances");
        assertTrue(ips.isEmpty());
    }

    @ParameterizedTest
    @NullAndEmptySource
    void extractIpv4s_nullOrEmpty(String input) {
        if (input == null) {
            // null case — should not throw
            List<String> ips = SecondaryIpRenewalOperation.extractIpv4s("");
            assertTrue(ips.isEmpty());
        } else {
            List<String> ips = SecondaryIpRenewalOperation.extractIpv4s(input);
            assertTrue(ips.isEmpty());
        }
    }

    @Test
    void extractIpv4s_rejectsPartialOctets() {
        // "999.999.999.999" has octets > 255 — should not be extracted
        List<String> ips = SecondaryIpRenewalOperation.extractIpv4s(
                "Error code 999.999.999.999");
        assertTrue(ips.isEmpty());
    }

    @Test
    void extractIpv4s_adjacentIps() {
        // IPs separated by non-digit non-dot characters
        List<String> ips = SecondaryIpRenewalOperation.extractIpv4s(
                "10.0.0.1|192.168.1.1");
        assertEquals(List.of("10.0.0.1", "192.168.1.1"), ips);
    }

    // ==================== isIpv4 ====================

    @ParameterizedTest
    @ValueSource(strings = {"1.2.3.4", "0.0.0.0", "255.255.255.255", "10.0.0.1"})
    void isIpv4_validAddresses(String ip) {
        assertTrue(SecondaryIpRenewalOperation.isIpv4(ip));
    }

    @ParameterizedTest
    @ValueSource(strings = {"256.1.1.1", "1.2.3", "1.2.3.4.5", "abc.def.ghi.jkl", ""})
    void isIpv4_invalidAddresses(String ip) {
        assertFalse(SecondaryIpRenewalOperation.isIpv4(ip));
    }

    @Test
    void isIpv4_null() {
        assertFalse(SecondaryIpRenewalOperation.isIpv4(null));
    }

    // ==================== inferPhase ====================

    @ParameterizedTest
    @CsvSource({
            "'RDNS Remove | done 3/12 | 1.2.3.4', REMOVING_RDNS",
            "'Disassociated | 1.2.3.4 from 10.0.0.5', DISASSOCIATING",
            "'Released | 1.2.3.4', RELEASED",
            "'Allocated | 5.6.7.8 -> 10.0.0.5', ALLOCATED",
            "'Associating IPs to target...', ASSOCIATING",
            "'Propagation 2:30', PROPAGATING",
            "'A record created for mail.example.com', DNS_A_RECORD",
            "'PTR set: 1.2.3.4 -> mail.example.com', SETTING_PTR",
            "'SPF TXT record published', SETTING_SPF",
            "'DMARC policy applied', SETTING_SPF"
    })
    void inferPhase_knownPatterns(String message, String expectedPhase) {
        assertEquals(expectedPhase, SecondaryIpRenewalOperation.inferPhase(message));
    }

    @Test
    void inferPhase_unknownMessage() {
        assertNull(SecondaryIpRenewalOperation.inferPhase("Just a log line"));
    }

    @Test
    void inferPhase_null() {
        assertNull(SecondaryIpRenewalOperation.inferPhase(null));
    }

    @Test
    void inferPhase_emojiTaggedRemoval() {
        // The service uses emoji-tagged messages
        assertEquals("REMOVING_RDNS",
                SecondaryIpRenewalOperation.inferPhase(
                        "🗑️ RDNS Remove | ✓ 1 | 3/5 | 52.14.200.77"));
    }
}
