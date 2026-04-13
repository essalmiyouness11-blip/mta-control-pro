package com.agency.mtacontrol.ui.components.iprenewal;

import com.agency.mtacontrol.security.VaultService;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

import java.util.ArrayList;
import java.util.List;

/**
 * Observable state for a single SPF/DMARC group — subdomain, policies,
 * DNS provider cascade, and instance assignment.
 *
 * <p>Simpler than {@link RdnsGroupViewModel} because SPF groups don't have
 * hostname patterns, domain creation modes, or wildcard options. Each group
 * still owns its own {@link DnsProviderViewModel} for the DNS cascade.
 */
public class SpfGroupViewModel {

    // ==================== Core properties ====================

    private final StringProperty groupName = new SimpleStringProperty("SPF Group");
    private final StringProperty subdomain = new SimpleStringProperty("");
    private final StringProperty spfPolicy = new SimpleStringProperty("-all");
    private final StringProperty dmarcPolicy = new SimpleStringProperty("quarantine");
    private final StringProperty dmarcEmail = new SimpleStringProperty("");
    private final javafx.beans.property.BooleanProperty wipeOldRecords = new javafx.beans.property.SimpleBooleanProperty(false);
    private final javafx.beans.property.BooleanProperty addARecords = new javafx.beans.property.SimpleBooleanProperty(true);
    private final javafx.beans.property.BooleanProperty allIpsForARecords = new javafx.beans.property.SimpleBooleanProperty(true);
    private final javafx.beans.property.IntegerProperty aRecordCount = new javafx.beans.property.SimpleIntegerProperty(3);

    // ==================== DNS provider cascade ====================

    private final DnsProviderViewModel dnsProvider;

    // ==================== Instance assignment ====================

    private final ObservableList<String> selectedInstanceIds = FXCollections.observableArrayList();

    // ==================== Constructor ====================

    public SpfGroupViewModel(String name, String subdomain, VaultService vaultService) {
        this.groupName.set(name);
        this.subdomain.set(subdomain != null ? subdomain : "");
        this.dnsProvider = new DnsProviderViewModel(vaultService);
    }

    // ==================== Property accessors ====================

    public StringProperty groupNameProperty() { return groupName; }
    public String getGroupName() { return groupName.get(); }

    public StringProperty subdomainProperty() { return subdomain; }
    public String getSubdomain() { return subdomain.get(); }

    public StringProperty spfPolicyProperty() { return spfPolicy; }
    public String getSpfPolicy() { return spfPolicy.get(); }

    public StringProperty dmarcPolicyProperty() { return dmarcPolicy; }
    public String getDmarcPolicy() { return dmarcPolicy.get(); }

    public StringProperty dmarcEmailProperty() { return dmarcEmail; }
    public String getDmarcEmail() { return dmarcEmail.get(); }

    public DnsProviderViewModel dnsProvider() { return dnsProvider; }

    public ObservableList<String> selectedInstanceIds() { return selectedInstanceIds; }

    public javafx.beans.property.BooleanProperty wipeOldRecordsProperty() { return wipeOldRecords; }
    public javafx.beans.property.BooleanProperty addARecordsProperty() { return addARecords; }
    public javafx.beans.property.BooleanProperty allIpsForARecordsProperty() { return allIpsForARecords; }
    public javafx.beans.property.IntegerProperty aRecordCountProperty() { return aRecordCount; }

    // ==================== Config round-trip ====================

    /**
     * Populate this ViewModel from a saved {@link IPRenewalModel.SpfGroupConfig}.
     */
    public void applyConfig(IPRenewalModel.SpfGroupConfig config) {
        groupName.set(config.name);
        subdomain.set(config.subdomain);
        spfPolicy.set(config.spfPolicy != null ? config.spfPolicy : "-all");
        dmarcPolicy.set(config.dmarcPolicy != null ? config.dmarcPolicy : "quarantine");
        dmarcEmail.set(config.dmarcEmail);
        wipeOldRecords.set(config.wipeOldRecords);
        addARecords.set(config.addARecords);
        allIpsForARecords.set(config.allIpsForARecords);
        aRecordCount.set(config.aRecordCount);

        if (config.instanceIds != null) {
            selectedInstanceIds.setAll(config.instanceIds);
        }

        if (config.dnsProvider != null) {
            dnsProvider.restoreState(config.dnsProvider, config.dnsAccount, config.dnsDomain);
        }
    }

    public IPRenewalModel.SpfGroupConfig toConfig() {
        IPRenewalModel.SpfGroupConfig config = new IPRenewalModel.SpfGroupConfig();
        config.name = groupName.get();
        config.subdomain = subdomain.get();
        config.spfPolicy = spfPolicy.get();
        config.dmarcPolicy = dmarcPolicy.get();
        config.dmarcEmail = dmarcEmail.get();
        config.wipeOldRecords = wipeOldRecords.get();
        config.addARecords = addARecords.get();
        config.allIpsForARecords = allIpsForARecords.get();
        config.aRecordCount = aRecordCount.get();
        config.dnsProvider = dnsProvider.getSelectedProvider();
        config.dnsAccount = dnsProvider.getSelectedAccount();
        config.dnsDomain = dnsProvider.getSelectedDomain();
        config.instanceIds = new ArrayList<>(selectedInstanceIds);
        return config;
    }

    // ==================== Instance management ====================

    public void addInstanceIds(List<String> ids) {
        for (String id : ids) {
            if (!selectedInstanceIds.contains(id)) {
                selectedInstanceIds.add(id);
            }
        }
    }

    public void removeInstanceIds(List<String> ids) {
        selectedInstanceIds.removeAll(ids);
    }
}
