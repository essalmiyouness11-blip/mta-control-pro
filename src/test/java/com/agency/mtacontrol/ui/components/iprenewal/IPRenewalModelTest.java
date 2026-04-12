package com.agency.mtacontrol.ui.components.iprenewal;

import com.agency.mtacontrol.service.cloud.SecondaryIPRenewalService.SecondaryIPInfo;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for {@link IPRenewalModel}. Tests the pure logic — computed
 * queries, data class round-trips, timing defaults — without requiring
 * JavaFX Platform or live AWS/vault connections.
 */
class IPRenewalModelTest {

    private IPRenewalModel model;

    @BeforeEach
    void setUp() {
        model = new IPRenewalModel();
    }

    // ==================== Instance data ====================

    @Test
    void emptyModel_hasZeroSelectedIps() {
        assertEquals(0, model.getSelectedIpCount());
        assertTrue(model.getSelectedInstanceIds().isEmpty());
    }

    @Test
    void selectedIpCount_sumsCorrectly() {
        model.instancesData().addAll(
                createRow("i-1", "Server1", 5, true),
                createRow("i-2", "Server2", 3, true),
                createRow("i-3", "Server3", 7, false));

        assertEquals(8, model.getSelectedIpCount()); // 5 + 3, not 7
        assertEquals(List.of("i-1", "i-2"), model.getSelectedInstanceIds());
    }

    @Test
    void selectedIpCount_updatesWhenSelectionChanges() {
        IPRenewalModel.InstanceRowData row = createRow("i-1", "S1", 4, true);
        model.instancesData().add(row);
        assertEquals(4, model.getSelectedIpCount());

        row.setSelected(false);
        assertEquals(0, model.getSelectedIpCount());
    }

    @Test
    void searchFilter_filtersInstances() {
        model.instancesData().addAll(
                createRow("i-1", "web-server-01", 2, true),
                createRow("i-2", "mail-server-01", 3, true));

        model.searchFilterProperty().set("mail");
        assertEquals(1, model.filteredInstances().size());
        assertEquals("i-2", model.filteredInstances().get(0).getInstanceId());
    }

    // ==================== RDNS/SPF group config round-trip ====================

    @Test
    void rdnsGroupConfig_jsonRoundTrip() throws Exception {
        IPRenewalModel.RdnsGroupConfig g = new IPRenewalModel.RdnsGroupConfig();
        g.name = "Group1";
        g.hostnamePattern = "mail-{ip_last}";
        g.startIndex = 5;
        g.dnsProvider = "Cloudflare";
        g.dnsAccount = "acc1";
        g.dnsDomain = "example.com";
        g.createNewDomain = true;
        g.newDomainName = "newdomain";
        g.useWildcard = true;
        g.manualDomain = false;
        g.instanceIds = List.of("i-1", "i-2");

        ObjectMapper mapper = new ObjectMapper();
        String json = mapper.writeValueAsString(g);
        IPRenewalModel.RdnsGroupConfig restored = mapper.readValue(json, IPRenewalModel.RdnsGroupConfig.class);

        assertEquals("Group1", restored.name);
        assertEquals("mail-{ip_last}", restored.hostnamePattern);
        assertEquals(5, restored.startIndex);
        assertEquals("Cloudflare", restored.dnsProvider);
        assertTrue(restored.createNewDomain);
        assertTrue(restored.useWildcard);
        assertEquals(List.of("i-1", "i-2"), restored.instanceIds);
    }

    @Test
    void spfGroupConfig_jsonRoundTrip() throws Exception {
        IPRenewalModel.SpfGroupConfig g = new IPRenewalModel.SpfGroupConfig();
        g.name = "SPF1";
        g.subdomain = "mail";
        g.spfPolicy = "~all";
        g.dmarcPolicy = "reject";
        g.dmarcEmail = "admin@example.com";
        g.dnsProvider = "GoDaddy";
        g.wipeOldRecords = true;

        ObjectMapper mapper = new ObjectMapper();
        String json = mapper.writeValueAsString(g);
        IPRenewalModel.SpfGroupConfig restored = mapper.readValue(json, IPRenewalModel.SpfGroupConfig.class);

        assertEquals("SPF1", restored.name);
        assertEquals("mail", restored.subdomain);
        assertEquals("~all", restored.spfPolicy);
        assertEquals("reject", restored.dmarcPolicy);
        assertTrue(restored.wipeOldRecords);
    }

    // ==================== Timing defaults ====================

    @Test
    void timingDefaults_haveReasonableValues() {
        assertEquals(5, model.maxConcurrentProperty().get());
        assertEquals(2, model.batchDelayProperty().get());
        assertEquals(30, model.releaseWaitProperty().get());
        assertEquals(5, model.dnsPropagationProperty().get());
        assertEquals(3, model.retryAttemptsProperty().get());
        assertEquals(5, model.retryDelayProperty().get());
    }

    @Test
    void timingProperties_areModifiable() {
        model.maxConcurrentProperty().set(10);
        model.batchDelayProperty().set(0);
        assertEquals(10, model.maxConcurrentProperty().get());
        assertEquals(0, model.batchDelayProperty().get());
    }

    // ==================== InstanceRowData ====================

    @Test
    void instanceRowData_computesPreview() {
        List<SecondaryIPInfo> ips = new ArrayList<>();
        ips.add(createIp("i-1", "Server1", "1.2.3.4", true, false));
        ips.add(createIp("i-1", "Server1", "5.6.7.8", true, true));
        ips.add(createIp("i-1", "Server1", null, false, false));

        IPRenewalModel.InstanceRowData row = new IPRenewalModel.InstanceRowData(ips);
        assertEquals("i-1", row.getInstanceId());
        assertEquals("Server1", row.getInstanceName());
        assertEquals(3, row.getIpCount());
        assertEquals(1, row.getRdnsCount()); // only the one with hasRdns=true
        assertTrue(row.getIpsPreview().contains("1.2.3.4"));
        assertTrue(row.getIpsPreview().contains("1 w/o public IP"));
    }

    // ==================== Helpers ====================

    private static IPRenewalModel.InstanceRowData createRow(String id, String name, int ipCount, boolean selected) {
        List<SecondaryIPInfo> ips = new ArrayList<>();
        for (int i = 0; i < ipCount; i++) {
            ips.add(createIp(id, name, "10.0." + i + ".1", true, false));
        }
        IPRenewalModel.InstanceRowData row = new IPRenewalModel.InstanceRowData(ips);
        row.setSelected(selected);
        return row;
    }

    private static SecondaryIPInfo createIp(String instanceId, String instanceName,
                                              String publicIp, boolean hasPublicIp, boolean hasRdns) {
        SecondaryIPInfo ip = new SecondaryIPInfo();
        ip.instanceId = instanceId;
        ip.instanceName = instanceName;
        ip.publicIp = publicIp;
        ip.hasPublicIp = hasPublicIp;
        ip.hasRdns = hasRdns;
        return ip;
    }
}
