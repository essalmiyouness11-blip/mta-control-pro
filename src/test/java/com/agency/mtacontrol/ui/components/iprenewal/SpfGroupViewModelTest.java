package com.agency.mtacontrol.ui.components.iprenewal;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SpfGroupViewModelTest {

    private SpfGroupViewModel vm;

    @BeforeEach
    void setUp() {
        vm = new SpfGroupViewModel("SPF1", "mail", null);
    }

    @Test
    void defaults() {
        assertEquals("SPF1", vm.getGroupName());
        assertEquals("mail", vm.getSubdomain());
        assertEquals("-all", vm.getSpfPolicy());
        assertEquals("quarantine", vm.getDmarcPolicy());
        assertEquals("", vm.getDmarcEmail());
        assertTrue(vm.selectedInstanceIds().isEmpty());
    }

    @Test
    void configRoundTrip() {
        vm.groupNameProperty().set("Group A");
        vm.subdomainProperty().set("smtp");
        vm.spfPolicyProperty().set("~all");
        vm.dmarcPolicyProperty().set("reject");
        vm.dmarcEmailProperty().set("admin@test.com");
        vm.selectedInstanceIds().addAll("i-1", "i-2");

        IPRenewalModel.SpfGroupConfig config = vm.toConfig();
        assertEquals("Group A", config.name);
        assertEquals("smtp", config.subdomain);
        assertEquals("~all", config.spfPolicy);
        assertEquals("reject", config.dmarcPolicy);
        assertEquals("admin@test.com", config.dmarcEmail);
        assertEquals(List.of("i-1", "i-2"), config.instanceIds);

        SpfGroupViewModel vm2 = new SpfGroupViewModel("X", "x", null);
        vm2.applyConfig(config);
        assertEquals("Group A", vm2.getGroupName());
        assertEquals("smtp", vm2.getSubdomain());
        assertEquals("~all", vm2.getSpfPolicy());
        assertEquals("reject", vm2.getDmarcPolicy());
        assertEquals(2, vm2.selectedInstanceIds().size());
    }

    @Test
    void instanceManagement_noDuplicates() {
        vm.addInstanceIds(List.of("i-1", "i-2"));
        vm.addInstanceIds(List.of("i-2", "i-3"));
        assertEquals(3, vm.selectedInstanceIds().size());
    }

    @Test
    void removeInstanceIds() {
        vm.selectedInstanceIds().addAll("i-1", "i-2", "i-3");
        vm.removeInstanceIds(List.of("i-1", "i-3"));
        assertEquals(List.of("i-2"), vm.selectedInstanceIds());
    }

    @Test
    void nullSubdomain_handledGracefully() {
        SpfGroupViewModel vm2 = new SpfGroupViewModel("X", null, null);
        assertEquals("", vm2.getSubdomain());
    }
}
