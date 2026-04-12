package com.agency.mtacontrol.service.dns;

import com.agency.mtacontrol.model.IpAllocation;
import com.agency.mtacontrol.service.dns.SetPtrOrchestrator.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for {@link SetPtrOrchestrator}. Uses a null {@code AWSSessionManager}
 * (the orchestrator only touches it when creating the {@code AWSNetworkService}
 * in the PTR phase, which these tests skip by using empty groups or stop-before-PTR).
 * The DNS helpers are exercised via the callback spy pattern.
 */
class SetPtrOrchestratorTest {

    private SetPtrOrchestrator orchestrator;
    private CallbackSpy spy;

    @BeforeEach
    void setUp() {
        // propagation=0 so tests don't sleep, maxConcurrent=2 for parallelism
        orchestrator = new SetPtrOrchestrator(null, 0, 2);
        spy = new CallbackSpy();
    }

    // ==================== Empty input ====================

    @Test
    void execute_emptyGroups_succeeds() {
        Result result = orchestrator.execute(List.of(), spy);
        assertTrue(result.success);
        assertFalse(result.stopped);
        assertTrue(result.groups.isEmpty());
    }

    @Test
    void execute_nullGroups_succeeds() {
        Result result = orchestrator.execute(null, spy);
        assertTrue(result.success);
    }

    // ==================== Manual domain (skip DNS) ====================

    @Test
    void execute_manualDomain_skipsDnsSetup() {
        GroupInput g = new GroupInput();
        g.name = "ManualGroup";
        g.providerType = "MANUAL";
        g.manualDomain = true;
        g.manualDomainValue = "manual.example.com";
        g.ips = createIpList("1.2.3.4");

        // PTR phase will fail because AWSSessionManager is null — but DNS
        // phase should complete with all IPs marked SKIPPED for DNS.
        Result result = orchestrator.execute(List.of(g), spy);

        assertEquals(1, result.groups.size());
        GroupOutcome outcome = result.groups.get(0);
        assertEquals("manual.example.com", outcome.fullDomain);
        assertEquals(1, outcome.ips.size());
        assertEquals(DnsStatus.SKIPPED, outcome.ips.get(0).dnsStatus);

        // Verify the callback received DNS-skipped events
        assertTrue(spy.messages.stream()
                .anyMatch(m -> m.contains("Manual domain")));
    }

    // ==================== Stop before PTR ====================

    @Test
    void execute_stopDuringDns_reportsStopped() {
        GroupInput g = new GroupInput();
        g.name = "StopGroup";
        g.providerType = "DESEC";
        g.dnsDomain = "test.dedyn.io";
        g.ips = createIpList("1.2.3.4", "5.6.7.8");
        // No credentials → DNS provider will be null → group fails at DNS setup
        // which is fine for testing the stop path

        // Request stop before execute
        orchestrator.requestStop();

        Result result = orchestrator.execute(List.of(g), spy);
        assertTrue(result.stopped);
    }

    // ==================== Pause / resume ====================

    @Test
    void pauseResume_flagsToggle() {
        assertFalse(orchestrator.isPaused());
        orchestrator.pause();
        assertTrue(orchestrator.isPaused());
        orchestrator.resume();
        assertFalse(orchestrator.isPaused());
    }

    // ==================== Callback emission ====================

    @Test
    void execute_emitsGroupStatusCallbacks() {
        GroupInput g = new GroupInput();
        g.name = "CallbackGroup";
        g.manualDomain = true;
        g.manualDomainValue = "cb.example.com";
        g.ips = createIpList("10.0.0.1");

        orchestrator.execute(List.of(g), spy);

        // Should have received at least QUEUED and a DNS-skip status update
        assertFalse(spy.groupStatuses.isEmpty());
        assertTrue(spy.groupStatuses.stream()
                .anyMatch(s -> s.contains("CallbackGroup")));
    }

    @Test
    void execute_emitsIpEventCallbacks() {
        GroupInput g = new GroupInput();
        g.name = "IpEventGroup";
        g.manualDomain = true;
        g.manualDomainValue = "ipev.example.com";
        g.ips = createIpList("192.168.0.1", "192.168.0.2");

        orchestrator.execute(List.of(g), spy);

        // Should have received IP events for both IPs (initial seed + DNS skip)
        assertTrue(spy.ipEvents.size() >= 2);
    }

    // ==================== Hostname generation ====================

    @Test
    void execute_generatesHostnameFromPattern() {
        GroupInput g = new GroupInput();
        g.name = "HostnameGroup";
        g.pattern = "mail-{ip_last}";
        g.manualDomain = true;
        g.manualDomainValue = "example.com";
        g.startIndex = 1;
        g.ips = createIpList("52.14.200.77");

        Result result = orchestrator.execute(List.of(g), spy);

        assertEquals(1, result.groups.size());
        IpOutcome ip = result.groups.get(0).ips.get(0);
        assertEquals("mail-77.example.com", ip.hostname);
    }

    @Test
    void execute_indexPatternSubstitution() {
        GroupInput g = new GroupInput();
        g.name = "IndexGroup";
        g.pattern = "srv{index}";
        g.manualDomain = true;
        g.manualDomainValue = "test.io";
        g.startIndex = 5;
        g.ips = createIpList("1.1.1.1", "2.2.2.2");

        Result result = orchestrator.execute(List.of(g), spy);

        assertEquals("srv5.test.io", result.groups.get(0).ips.get(0).hostname);
        assertEquals("srv6.test.io", result.groups.get(0).ips.get(1).hostname);
    }

    // ==================== Multiple groups ====================

    @Test
    void execute_multipleGroups_processesAll() {
        GroupInput g1 = new GroupInput();
        g1.name = "Group1";
        g1.manualDomain = true;
        g1.manualDomainValue = "a.com";
        g1.ips = createIpList("1.1.1.1");

        GroupInput g2 = new GroupInput();
        g2.name = "Group2";
        g2.manualDomain = true;
        g2.manualDomainValue = "b.com";
        g2.ips = createIpList("2.2.2.2");

        Result result = orchestrator.execute(List.of(g1, g2), spy);

        assertEquals(2, result.groups.size());
        assertEquals("a.com", result.groups.get(0).fullDomain);
        assertEquals("b.com", result.groups.get(1).fullDomain);
    }

    // ==================== Helpers ====================

    private static List<IpAllocation> createIpList(String... publicIps) {
        List<IpAllocation> list = new ArrayList<>();
        for (int i = 0; i < publicIps.length; i++) {
            IpAllocation ip = new IpAllocation();
            ip.setPublicIp(publicIps[i]);
            ip.setAllocationId("eipalloc-test" + i);
            list.add(ip);
        }
        return list;
    }

    /**
     * Simple callback implementation that records every event for assertion.
     */
    private static class CallbackSpy implements ProgressCallback {
        final List<String> messages = new CopyOnWriteArrayList<>();
        final List<String> groupStatuses = new CopyOnWriteArrayList<>();
        final List<IpOutcome> ipEvents = new CopyOnWriteArrayList<>();
        final AtomicBoolean hadError = new AtomicBoolean(false);

        @Override
        public void onMessage(Level level, String message) {
            messages.add("[" + level + "] " + message);
            if (level == Level.ERROR) hadError.set(true);
        }

        @Override
        public void onGroupPhase(String groupName, int phaseIndex, String phaseName, PhaseEvent event) {
            messages.add("[PHASE] " + groupName + " #" + phaseIndex + " " + phaseName + " " + event);
        }

        @Override
        public void onGroupStatus(String groupName, GroupStatus status, String phaseLabel, double progressPct) {
            groupStatuses.add(groupName + "=" + status + "(" + phaseLabel + ")");
        }

        @Override
        public void onIpEvent(String groupName, IpOutcome ip) {
            ipEvents.add(ip);
        }
    }
}
