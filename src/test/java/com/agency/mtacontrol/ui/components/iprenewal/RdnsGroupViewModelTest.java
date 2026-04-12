package com.agency.mtacontrol.ui.components.iprenewal;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RdnsGroupViewModelTest {

    private RdnsGroupViewModel vm;

    @BeforeEach
    void setUp() {
        vm = new RdnsGroupViewModel("TestGroup", null); // null vaultService for unit tests
    }

    // ==================== Defaults ====================

    @Test
    void defaults() {
        assertEquals("TestGroup", vm.getGroupName());
        assertEquals("mail-{ip_last}", vm.getHostnamePattern());
        assertEquals(1, vm.getStartIndex());
        assertEquals(RdnsGroupViewModel.DomainMode.EXISTING, vm.getDomainMode());
        assertFalse(vm.useWildcardProperty().get());
        assertTrue(vm.selectedInstanceIds().isEmpty());
    }

    // ==================== Validation ====================

    @Test
    void validate_emptyPattern_fails() {
        vm.hostnamePatternProperty().set("");
        assertFalse(vm.validate());
        assertTrue(vm.validationErrorProperty().get().contains("required"));
    }

    @Test
    void validate_invalidChars_fails() {
        vm.hostnamePatternProperty().set("mail@server");
        assertFalse(vm.validate());
        assertTrue(vm.validationErrorProperty().get().contains("invalid characters"));
    }

    @Test
    void validate_validPattern_existingMode_noDomain_fails() {
        vm.hostnamePatternProperty().set("mail-{ip_last}");
        vm.domainModeProperty().set(RdnsGroupViewModel.DomainMode.EXISTING);
        // No domain selected (null vaultService means no providers loaded)
        assertFalse(vm.validate());
        assertTrue(vm.validationErrorProperty().get().contains("domain"));
    }

    @Test
    void validate_validPattern_manualMode_withDomain_passes() {
        vm.hostnamePatternProperty().set("mail-{ip_last}");
        vm.domainModeProperty().set(RdnsGroupViewModel.DomainMode.MANUAL);
        vm.manualDomainValueProperty().set("example.com");
        assertTrue(vm.validate());
        assertTrue(vm.validationErrorProperty().get().isEmpty());
    }

    @Test
    void validate_createNewMode_emptyName_fails() {
        vm.hostnamePatternProperty().set("mail-{ip_last}");
        vm.domainModeProperty().set(RdnsGroupViewModel.DomainMode.CREATE_NEW);
        vm.newDomainNameProperty().set("");
        assertFalse(vm.validate());
        assertTrue(vm.validationErrorProperty().get().contains("required"));
    }

    @Test
    void validate_createNewMode_withName_passes() {
        vm.hostnamePatternProperty().set("srv{index}");
        vm.domainModeProperty().set(RdnsGroupViewModel.DomainMode.CREATE_NEW);
        vm.newDomainNameProperty().set("testdomain");
        assertTrue(vm.validate());
    }

    // ==================== RFC 1123 ====================

    @ParameterizedTest
    @ValueSource(strings = {"mail.example.com", "a.b.c", "host-1.test.io", "x"})
    void isValidRfc1123_validHostnames(String hostname) {
        assertTrue(RdnsGroupViewModel.isValidRfc1123Hostname(hostname));
    }

    @ParameterizedTest
    @ValueSource(strings = {"-invalid.com", "invalid-.com", "inv@lid.com", ""})
    void isValidRfc1123_invalidHostnames(String hostname) {
        assertFalse(RdnsGroupViewModel.isValidRfc1123Hostname(hostname));
    }

    @Test
    void isValidRfc1123_null() {
        assertFalse(RdnsGroupViewModel.isValidRfc1123Hostname(null));
    }

    @Test
    void isValidRfc1123_labelTooLong() {
        String longLabel = "a".repeat(64) + ".com";
        assertFalse(RdnsGroupViewModel.isValidRfc1123Hostname(longLabel));
    }

    // ==================== Config round-trip ====================

    @Test
    void configRoundTrip_preservesAllFields() {
        vm.groupNameProperty().set("MyGroup");
        vm.hostnamePatternProperty().set("srv-{ip_last}");
        vm.startIndexProperty().set(10);
        vm.useWildcardProperty().set(true);
        vm.domainModeProperty().set(RdnsGroupViewModel.DomainMode.CREATE_NEW);
        vm.newDomainNameProperty().set("newdomain");
        vm.selectedInstanceIds().addAll("i-1", "i-2", "i-3");

        IPRenewalModel.RdnsGroupConfig config = vm.toConfig();
        assertEquals("MyGroup", config.name);
        assertEquals("srv-{ip_last}", config.hostnamePattern);
        assertEquals(10, config.startIndex);
        assertTrue(config.useWildcard);
        assertTrue(config.createNewDomain);
        assertEquals("newdomain", config.newDomainName);
        assertEquals(List.of("i-1", "i-2", "i-3"), config.instanceIds);

        // Apply to a fresh VM
        RdnsGroupViewModel vm2 = new RdnsGroupViewModel("Fresh", null);
        vm2.applyConfig(config);
        assertEquals("MyGroup", vm2.getGroupName());
        assertEquals("srv-{ip_last}", vm2.getHostnamePattern());
        assertEquals(10, vm2.getStartIndex());
        assertTrue(vm2.useWildcardProperty().get());
        assertEquals(RdnsGroupViewModel.DomainMode.CREATE_NEW, vm2.getDomainMode());
        assertEquals(3, vm2.selectedInstanceIds().size());
    }

    @Test
    void configRoundTrip_manualDomain() {
        vm.domainModeProperty().set(RdnsGroupViewModel.DomainMode.MANUAL);
        vm.manualDomainValueProperty().set("manual.test.io");

        IPRenewalModel.RdnsGroupConfig config = vm.toConfig();
        assertTrue(config.manualDomain);
        assertEquals("manual.test.io", config.manualDomainValue);

        RdnsGroupViewModel vm2 = new RdnsGroupViewModel("X", null);
        vm2.applyConfig(config);
        assertEquals(RdnsGroupViewModel.DomainMode.MANUAL, vm2.getDomainMode());
        assertEquals("manual.test.io", vm2.manualDomainValueProperty().get());
    }

    // ==================== Instance management ====================

    @Test
    void addInstanceIds_noDuplicates() {
        vm.addInstanceIds(List.of("i-1", "i-2"));
        vm.addInstanceIds(List.of("i-2", "i-3"));
        assertEquals(3, vm.selectedInstanceIds().size());
    }

    @Test
    void removeInstanceIds() {
        vm.selectedInstanceIds().addAll("i-1", "i-2", "i-3");
        vm.removeInstanceIds(List.of("i-2"));
        assertEquals(List.of("i-1", "i-3"), vm.selectedInstanceIds());
    }

    // ==================== Effective domain ====================

    @Test
    void effectiveDomain_manual() {
        vm.domainModeProperty().set(RdnsGroupViewModel.DomainMode.MANUAL);
        vm.manualDomainValueProperty().set("test.io");
        assertEquals("test.io", vm.getEffectiveDomain());
    }

    @Test
    void effectiveDomain_createNew() {
        vm.domainModeProperty().set(RdnsGroupViewModel.DomainMode.CREATE_NEW);
        vm.newDomainNameProperty().set("myhost");
        assertEquals("myhost.dedyn.io", vm.getEffectiveDomain());
    }
}
