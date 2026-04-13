package com.agency.mtacontrol.ui.components.iprenewal;

import com.agency.mtacontrol.model.Vault;
import com.agency.mtacontrol.security.VaultService;
import com.agency.mtacontrol.service.cloud.SecondaryIPRenewalService;
import com.agency.mtacontrol.service.cloud.SecondaryIPRenewalService.RdnsGroupConfiguration;
import com.agency.mtacontrol.service.cloud.SecondaryIPRenewalService.SecondaryIPInfo;
import com.agency.mtacontrol.service.cloud.SecondaryIPRenewalService.SpfGroupConfiguration;
import com.agency.mtacontrol.service.dns.DnsProvider;
import com.agency.mtacontrol.service.dns.SpfDmarcService;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.IntegerProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Central observable state for the IP Renewal Wizard. Holds every piece of
 * data that flows between wizard steps: selected instances, RDNS/SPF group
 * configurations, timing settings, and vault persistence.
 *
 * <p>This is the "Model" in the hybrid MVVM architecture. Step Views read
 * from and write to this model's observable properties. Cross-step
 * dependencies are explicit: step 2 reads {@link #getSelectedInstanceIds()}
 * set by step 1.
 *
 * <p>The final output is built by {@link #buildOperationInput} which
 * assembles a {@link com.agency.mtacontrol.service.operation.impl.SecondaryIpRenewalOperation.Input}
 * from all model state.
 */
public class IPRenewalModel {

    private static final Logger log = LoggerFactory.getLogger(IPRenewalModel.class);
    private static final ObjectMapper JSON = new ObjectMapper();

    // ==================== Instance data (Step 1) ====================

    private final ObservableList<InstanceRowData> instancesData = FXCollections.observableArrayList();
    private final StringProperty searchFilter = new SimpleStringProperty("");
    private final FilteredList<InstanceRowData> filteredInstances;
    private Map<String, List<SecondaryIPInfo>> ipsByInstance = new LinkedHashMap<>();

    // ==================== RDNS config (Step 2) ====================

    private final BooleanProperty rdnsEnabled = new SimpleBooleanProperty(true);
    private final ObservableList<RdnsGroupConfig> rdnsGroups = FXCollections.observableArrayList();

    // ==================== SPF/DMARC config (Step 3) ====================

    private final BooleanProperty spfEnabled = new SimpleBooleanProperty(true);
    private final BooleanProperty spfSequential = new SimpleBooleanProperty(false);
    private final BooleanProperty spfWipeRecords = new SimpleBooleanProperty(false);
    private final ObservableList<SpfGroupConfig> spfGroups = FXCollections.observableArrayList();

    // ==================== Timing (Step 4) ====================

    private final IntegerProperty maxConcurrent = new SimpleIntegerProperty(5);
    private final IntegerProperty batchDelay = new SimpleIntegerProperty(2);
    private final IntegerProperty releaseWait = new SimpleIntegerProperty(30);
    private final IntegerProperty dnsPropagation = new SimpleIntegerProperty(5);
    private final IntegerProperty retryAttempts = new SimpleIntegerProperty(3);
    private final IntegerProperty retryDelay = new SimpleIntegerProperty(5);

    // ==================== Constructor ====================

    public IPRenewalModel() {
        filteredInstances = new FilteredList<>(instancesData, p -> true);
        searchFilter.addListener((obs, oldVal, newVal) -> {
            String lower = newVal == null ? "" : newVal.toLowerCase().trim();
            filteredInstances.setPredicate(row -> {
                if (lower.isEmpty()) return true;
                return (row.getInstanceName() != null && row.getInstanceName().toLowerCase().contains(lower))
                        || (row.getInstanceId() != null && row.getInstanceId().toLowerCase().contains(lower))
                        || (row.getIpsPreview() != null && row.getIpsPreview().toLowerCase().contains(lower));
            });
        });
    }

    // ==================== Property accessors ====================

    public ObservableList<InstanceRowData> instancesData() { return instancesData; }
    public FilteredList<InstanceRowData> filteredInstances() { return filteredInstances; }
    public StringProperty searchFilterProperty() { return searchFilter; }
    public Map<String, List<SecondaryIPInfo>> ipsByInstance() { return ipsByInstance; }

    public BooleanProperty rdnsEnabledProperty() { return rdnsEnabled; }
    public ObservableList<RdnsGroupConfig> rdnsGroups() { return rdnsGroups; }

    public BooleanProperty spfEnabledProperty() { return spfEnabled; }
    public BooleanProperty spfSequentialProperty() { return spfSequential; }
    public BooleanProperty spfWipeRecordsProperty() { return spfWipeRecords; }
    public ObservableList<SpfGroupConfig> spfGroups() { return spfGroups; }

    public IntegerProperty maxConcurrentProperty() { return maxConcurrent; }
    public IntegerProperty batchDelayProperty() { return batchDelay; }
    public IntegerProperty releaseWaitProperty() { return releaseWait; }
    public IntegerProperty dnsPropagationProperty() { return dnsPropagation; }
    public IntegerProperty retryAttemptsProperty() { return retryAttempts; }
    public IntegerProperty retryDelayProperty() { return retryDelay; }

    // ==================== Computed queries ====================

    public List<String> getSelectedInstanceIds() {
        return instancesData.stream()
                .filter(InstanceRowData::isSelected)
                .map(InstanceRowData::getInstanceId)
                .collect(Collectors.toList());
    }

    public long getSelectedIpCount() {
        return instancesData.stream()
                .filter(InstanceRowData::isSelected)
                .mapToLong(InstanceRowData::getIpCount)
                .sum();
    }

    // ==================== Instance loading ====================

    /**
     * Discover all secondary IPs and group by instance. Populates
     * {@link #instancesData} with one row per instance.
     */
    public void loadInstances(SecondaryIPRenewalService service) {
        try {
            List<SecondaryIPInfo> allIps = service.discoverAllSecondaryIPs();
            ipsByInstance = new LinkedHashMap<>();
            for (SecondaryIPInfo ip : allIps) {
                ipsByInstance.computeIfAbsent(ip.instanceId, k -> new ArrayList<>()).add(ip);
            }

            List<InstanceRowData> rows = new ArrayList<>();
            for (List<SecondaryIPInfo> ips : ipsByInstance.values()) {
                if (!ips.isEmpty()) {
                    rows.add(new InstanceRowData(ips));
                }
            }

            instancesData.setAll(rows);
            // Auto-select all running instances
            instancesData.forEach(r -> r.setSelected(true));
            log.info("Loaded {} instances with {} total secondary IPs",
                    rows.size(), allIps.size());
        } catch (Exception e) {
            log.error("Failed to load instances", e);
        }
    }

    // ==================== Vault persistence ====================

    public void loadDefaults(VaultService vaultService) {
        if (vaultService == null) return;
        Vault vault = vaultService.getCurrentVault();
        if (vault == null || vault.getSettings() == null) return;
        Vault.Settings s = vault.getSettings();

        maxConcurrent.set(s.getRenewalMaxConcurrentOps());
        batchDelay.set(s.getRenewalBatchDelaySeconds());
        releaseWait.set(s.getRenewalReleaseWaitSeconds());
        dnsPropagation.set(s.getRenewalDnsPropagationSeconds());
        retryAttempts.set(s.getRenewalRetryAttempts());
        retryDelay.set(s.getRenewalRetryDelaySeconds());
    }

    public void saveTimingDefaults(VaultService vaultService) {
        if (vaultService == null) return;
        Vault vault = vaultService.getCurrentVault();
        if (vault == null) return;
        Vault.Settings s = vault.getSettings();
        if (s == null) { s = new Vault.Settings(); vault.setSettings(s); }

        s.setRenewalMaxConcurrentOps(maxConcurrent.get());
        s.setRenewalBatchDelaySeconds(batchDelay.get());
        s.setRenewalReleaseWaitSeconds(releaseWait.get());
        s.setRenewalDnsPropagationSeconds(dnsPropagation.get());
        s.setRenewalRetryAttempts(retryAttempts.get());
        s.setRenewalRetryDelaySeconds(retryDelay.get());
        vaultService.saveCurrentVaultAsync();
        log.info("Saved timing defaults to vault");
    }

    public void saveRdnsGroupsToVault(VaultService vaultService) {
        if (vaultService == null) return;
        Vault vault = vaultService.getCurrentVault();
        if (vault == null) return;
        Vault.Settings s = vault.getSettings();
        if (s == null) { s = new Vault.Settings(); vault.setSettings(s); }

        try {
            s.setSavedRdnsGroups(JSON.writeValueAsString(rdnsGroups));
            vaultService.saveCurrentVaultAsync();
            log.info("Saved {} RDNS groups to vault", rdnsGroups.size());
        } catch (Exception e) {
            log.warn("Failed to save RDNS groups", e);
        }
    }

    public void restoreRdnsGroupsFromVault(VaultService vaultService) {
        if (vaultService == null) return;
        Vault vault = vaultService.getCurrentVault();
        if (vault == null || vault.getSettings() == null) return;
        String json = vault.getSettings().getSavedRdnsGroups();
        if (json == null || json.isBlank()) return;

        try {
            List<RdnsGroupConfig> saved = JSON.readValue(json,
                    new TypeReference<List<RdnsGroupConfig>>() {});
            rdnsGroups.setAll(saved);
            log.info("Restored {} RDNS groups from vault", saved.size());
        } catch (Exception e) {
            log.warn("Failed to restore RDNS groups", e);
        }
    }

    public void saveSpfGroupsToVault(VaultService vaultService) {
        if (vaultService == null) return;
        Vault vault = vaultService.getCurrentVault();
        if (vault == null) return;
        Vault.Settings s = vault.getSettings();
        if (s == null) { s = new Vault.Settings(); vault.setSettings(s); }

        try {
            s.setSavedSpfGroups(JSON.writeValueAsString(spfGroups));
            vaultService.saveCurrentVaultAsync();
            log.info("Saved {} SPF groups to vault", spfGroups.size());
        } catch (Exception e) {
            log.warn("Failed to save SPF groups", e);
        }
    }

    public void restoreSpfGroupsFromVault(VaultService vaultService) {
        if (vaultService == null) return;
        Vault vault = vaultService.getCurrentVault();
        if (vault == null || vault.getSettings() == null) return;
        String json = vault.getSettings().getSavedSpfGroups();
        if (json == null || json.isBlank()) return;

        try {
            List<SpfGroupConfig> saved = JSON.readValue(json,
                    new TypeReference<List<SpfGroupConfig>>() {});
            spfGroups.setAll(saved);
            log.info("Restored {} SPF groups from vault", saved.size());
        } catch (Exception e) {
            log.warn("Failed to restore SPF groups", e);
        }
    }

    // ==================== Service timing ====================

    /**
     * Apply the model's timing settings to a {@link SecondaryIPRenewalService}.
     */
    public void configureServiceTiming(SecondaryIPRenewalService service) {
        service.withMaxConcurrentOperations(maxConcurrent.get())
               .withBatchDelaySeconds(batchDelay.get())
               .withReleaseWaitSeconds(releaseWait.get())
               .withPropagationDelaySeconds(dnsPropagation.get())
               .withRetryAttempts(retryAttempts.get())
               .withRetryDelaySeconds(retryDelay.get());
    }

    // ==================== Build final operation input ====================

    /**
     * Assemble a {@link com.agency.mtacontrol.service.operation.impl.SecondaryIpRenewalOperation.Input}
     * from all model state. Called by the review step when launching the runner.
     */
    public com.agency.mtacontrol.service.operation.impl.SecondaryIpRenewalOperation.Input
    buildOperationInput(SecondaryIPRenewalService service, SpfDmarcService spfDmarcService,
                         VaultService vaultService,
                         java.util.function.BiFunction<RdnsGroupConfig, String, DnsProvider> dnsProviderFactory) {
        // Discover IPs
        List<String> selectedIds = getSelectedInstanceIds();
        List<SecondaryIPInfo> ips = service.discoverSecondaryIPs(selectedIds);

        // Build RDNS groups
        List<RdnsGroupConfiguration> serviceRdnsGroups = new ArrayList<>();
        if (rdnsEnabled.get()) {
            for (RdnsGroupConfig g : rdnsGroups) {
                RdnsGroupConfiguration cfg = new RdnsGroupConfiguration();
                cfg.name = g.name;
                cfg.pattern = g.hostnamePattern;
                cfg.startIndex = g.startIndex;
                cfg.instanceIds = g.instanceIds != null ? new ArrayList<>(g.instanceIds) : new ArrayList<>();
                cfg.useWildcard = g.useWildcard;
                cfg.manualDomain = g.manualDomain;
                cfg.desecCreateNew = g.createNewDomain;
                cfg.desecNewDomain = g.newDomainName;
                cfg.dnsPropagationSeconds = dnsPropagation.get();

                // Resolve domain + provider
                String effectiveDomain = g.manualDomain && g.manualDomainValue != null
                        ? g.manualDomainValue
                        : (g.createNewDomain && g.newDomainName != null
                                ? g.newDomainName + ".dedyn.io" : g.dnsDomain);

                if (!g.manualDomain && dnsProviderFactory != null) {
                    cfg.forwardDnsProvider = dnsProviderFactory.apply(g, effectiveDomain);
                }

                if ("DeSec".equals(g.dnsProvider)) {
                    cfg.desecCreateNew = g.createNewDomain;
                    cfg.desecNewDomain = g.newDomainName;
                    // API token lookup
                    if (vaultService != null) {
                        Vault vault = vaultService.getCurrentVault();
                        if (vault != null && vault.getVisibleCredentials() != null) {
                            vault.getVisibleCredentials().stream()
                                    .filter(c -> c instanceof com.agency.mtacontrol.model.Credentials.DesecCredentials)
                                    .map(c -> (com.agency.mtacontrol.model.Credentials.DesecCredentials) c)
                                    .filter(c -> g.dnsAccount != null && g.dnsAccount.equals(c.getLabel()))
                                    .findFirst()
                                    .ifPresent(dc -> cfg.desecApiToken = dc.getApiToken());
                        }
                    }
                }
                serviceRdnsGroups.add(cfg);
            }
        }

        // Build SPF groups
        List<SpfGroupConfiguration> serviceSpfGroups = new ArrayList<>();
        if (spfEnabled.get()) {
            for (SpfGroupConfig g : spfGroups) {
                SpfGroupConfiguration cfg = new SpfGroupConfiguration();
                cfg.name = g.name;
                cfg.subdomain = g.subdomain;
                cfg.spfPolicy = g.spfPolicy;
                cfg.dmarcPolicy = g.dmarcPolicy;
                cfg.dmarcEmail = g.dmarcEmail;
                cfg.instanceIds = g.instanceIds != null ? new ArrayList<>(g.instanceIds) : new ArrayList<>();
                cfg.wipeOldRecords = g.wipeOldRecords;
                if (dnsProviderFactory != null) {
                    RdnsGroupConfig lookup = new RdnsGroupConfig();
                    lookup.dnsProvider = g.dnsProvider;
                    lookup.dnsAccount = g.dnsAccount;
                    lookup.dnsDomain = g.dnsDomain;
                    cfg.dnsProvider = dnsProviderFactory.apply(lookup, g.dnsDomain);
                }
                serviceSpfGroups.add(cfg);
            }
        }

        // Assemble input
        var input = new com.agency.mtacontrol.service.operation.impl.SecondaryIpRenewalOperation.Input();
        input.ips = ips;
        input.rdnsGroups = serviceRdnsGroups;
        input.spfGroups = serviceSpfGroups;
        input.spfDmarcService = spfDmarcService;
        return input;
    }

    // ==================== Data classes ====================

    /**
     * One row per instance in the scope table.
     */
    public static class InstanceRowData {
        private final javafx.beans.property.BooleanProperty selected = new SimpleBooleanProperty(false);
        private final StringProperty instanceId;
        private final StringProperty instanceName;
        private final javafx.beans.property.IntegerProperty ipCount;
        private final javafx.beans.property.IntegerProperty rdnsCount;
        private final StringProperty ipsPreview;
        private final List<SecondaryIPInfo> ips;

        public InstanceRowData(List<SecondaryIPInfo> ips) {
            this.ips = ips;
            SecondaryIPInfo first = ips.get(0);
            this.instanceId = new SimpleStringProperty(first.instanceId);
            this.instanceName = new SimpleStringProperty(first.instanceName);
            this.ipCount = new SimpleIntegerProperty(ips.size());
            this.rdnsCount = new SimpleIntegerProperty((int) ips.stream().filter(ip -> ip.hasRdns).count());

            long withPublicIp = ips.stream().filter(ip -> ip.hasPublicIp).count();
            long withoutPublicIp = ips.size() - withPublicIp;
            StringBuilder preview = new StringBuilder();
            if (withPublicIp > 0) {
                List<String> publicIps = ips.stream().filter(ip -> ip.hasPublicIp)
                        .map(ip -> ip.publicIp).limit(4).collect(Collectors.toList());
                preview.append(String.join(", ", publicIps));
                if (withPublicIp > 4) preview.append(" (+").append(withPublicIp - 4).append(" more)");
            }
            if (withoutPublicIp > 0) {
                if (preview.length() > 0) preview.append(" | ");
                preview.append(withoutPublicIp).append(" w/o public IP");
            }
            if (preview.length() == 0) preview.append("(no public IPs attached)");
            this.ipsPreview = new SimpleStringProperty(preview.toString());
        }

        public javafx.beans.property.BooleanProperty selectedProperty() { return selected; }
        public boolean isSelected() { return selected.get(); }
        public void setSelected(boolean v) { selected.set(v); }
        public String getInstanceId() { return instanceId.get(); }
        public StringProperty instanceIdProperty() { return instanceId; }
        public String getInstanceName() { return instanceName.get(); }
        public StringProperty instanceNameProperty() { return instanceName; }
        public int getIpCount() { return ipCount.get(); }
        public javafx.beans.property.IntegerProperty ipCountProperty() { return ipCount; }
        public int getRdnsCount() { return rdnsCount.get(); }
        public javafx.beans.property.IntegerProperty rdnsCountProperty() { return rdnsCount; }
        public String getIpsPreview() { return ipsPreview.get(); }
        public StringProperty ipsPreviewProperty() { return ipsPreview; }
        public List<SecondaryIPInfo> getIps() { return ips; }
    }

    /**
     * Serializable RDNS group config — matches the old wizard's inner class.
     * Used for vault JSON persistence and as the interchange format between
     * the wizard steps and {@link #buildOperationInput}.
     */
    public static class RdnsGroupConfig {
        public String name;
        public String hostnamePattern = "mail-{ip_last}";
        public int startIndex = 1;
        public List<String> instanceIds = new ArrayList<>();
        public String dnsProvider = "DeSec";
        public String dnsAccount;
        public String dnsDomain;
        public boolean createNewDomain = false;
        public String newDomainName;
        public boolean useWildcard = false;
        public boolean manualDomain = false;
        public String manualDomainValue = "";
    }

    /**
     * Serializable SPF group config.
     */
    public static class SpfGroupConfig {
        public String name;
        public String subdomain;
        public String spfPolicy = "-all";
        public String dmarcPolicy = "quarantine";
        public String dmarcEmail;
        public List<String> instanceIds = new ArrayList<>();
        public String dnsProvider = "DeSec";
        public String dnsAccount;
        public String dnsDomain;
        public boolean wipeOldRecords = false;
        public boolean addARecords = true;
        public boolean allIpsForARecords = true;
        public int aRecordCount = 3;
    }
}
