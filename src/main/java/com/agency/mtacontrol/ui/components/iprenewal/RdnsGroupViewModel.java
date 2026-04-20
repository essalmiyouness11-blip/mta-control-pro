package com.agency.mtacontrol.ui.components.iprenewal;

import com.agency.mtacontrol.security.VaultService;
import javafx.beans.binding.Bindings;
import javafx.beans.binding.StringBinding;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.IntegerProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

import java.util.ArrayList;
import java.util.List;

/**
 * Observable state for a single RDNS group — hostname pattern, DNS provider
 * cascade, domain mode, instance assignment, and validation.
 *
 * <p>The View ({@code RdnsGroupPanelView}) binds its controls to this VM's
 * properties. Validation is available as a {@link #validProperty()} binding
 * and a {@link #validate()} method that sets {@link #validationError()}.
 *
 * <p>Each instance owns its own {@link DnsProviderViewModel} so the
 * provider→account→domain cascade is independent per group.
 */
public class RdnsGroupViewModel {

    public enum DomainMode { EXISTING, CREATE_NEW, MANUAL }

    // ==================== Core properties ====================

    private final StringProperty groupName = new SimpleStringProperty("Group");
    private final StringProperty hostnamePattern = new SimpleStringProperty("mail-{ip_last}");
    private final IntegerProperty startIndex = new SimpleIntegerProperty(1);
    private final ObjectProperty<DomainMode> domainMode = new SimpleObjectProperty<>(DomainMode.EXISTING);
    private final StringProperty newDomainName = new SimpleStringProperty("");
    private final StringProperty manualDomainValue = new SimpleStringProperty("");
    private final BooleanProperty useWildcard = new SimpleBooleanProperty(false);

    // ==================== DNS provider cascade ====================

    private final DnsProviderViewModel dnsProvider;

    // ==================== Instance assignment ====================

    private final ObservableList<String> selectedInstanceIds = FXCollections.observableArrayList();

    /** Persisted label cache for restored groups (see SpfGroupViewModel). */
    private final java.util.Map<String, String> instanceLabelCache = new java.util.LinkedHashMap<>();

    // ==================== Validation ====================

    private final StringProperty validationError = new SimpleStringProperty("");
    private final BooleanProperty valid = new SimpleBooleanProperty(true);

    // ==================== Computed preview ====================

    private final StringBinding previewHostname;

    // ==================== Constructor ====================

    public RdnsGroupViewModel(String name, VaultService vaultService) {
        this.groupName.set(name);
        this.dnsProvider = new DnsProviderViewModel(vaultService);

        // Computed preview hostname: substitutes placeholders with example values
        // and appends the effective domain.
        previewHostname = Bindings.createStringBinding(() -> {
            String pattern = hostnamePattern.get();
            if (pattern == null || pattern.isBlank()) return "";
            String host = pattern
                    .replace("{ip}", "1-2-3-4")
                    .replace("{ip_last}", "123")
                    .replace("{index}", String.valueOf(startIndex.get()))
                    .replace("{n}", String.valueOf(startIndex.get()));
            String domain = getEffectiveDomain();
            if (domain != null && !domain.isBlank() && !host.contains(".")) {
                host = host + "." + domain;
            }
            return host;
        }, hostnamePattern, startIndex, domainMode, newDomainName, manualDomainValue,
                dnsProvider.selectedDomainProperty());
    }

    // ==================== Property accessors ====================

    public StringProperty groupNameProperty() { return groupName; }
    public String getGroupName() { return groupName.get(); }

    public StringProperty hostnamePatternProperty() { return hostnamePattern; }
    public String getHostnamePattern() { return hostnamePattern.get(); }

    public IntegerProperty startIndexProperty() { return startIndex; }
    public int getStartIndex() { return startIndex.get(); }

    public ObjectProperty<DomainMode> domainModeProperty() { return domainMode; }
    public DomainMode getDomainMode() { return domainMode.get(); }

    public StringProperty newDomainNameProperty() { return newDomainName; }
    public StringProperty manualDomainValueProperty() { return manualDomainValue; }

    public BooleanProperty useWildcardProperty() { return useWildcard; }

    public DnsProviderViewModel dnsProvider() { return dnsProvider; }

    public ObservableList<String> selectedInstanceIds() { return selectedInstanceIds; }

    /** Persisted label cache (id → name) — rendered by chips as a fallback
     *  when {@code instancesData()} hasn't loaded yet, so restored presets
     *  show server names instead of raw instance IDs. */
    public java.util.Map<String, String> instanceLabelCache() { return instanceLabelCache; }

    /** Refresh the cache from live wizard data before saving a preset. */
    public void refreshLabelCache(IPRenewalModel renewalModel) {
        if (renewalModel == null) return;
        for (String id : selectedInstanceIds) {
            if (id == null) continue;
            for (IPRenewalModel.InstanceRowData row : renewalModel.instancesData()) {
                if (id.equals(row.getInstanceId())) {
                    String name = row.getInstanceName();
                    if (name != null && !name.isBlank()) instanceLabelCache.put(id, name);
                    break;
                }
            }
        }
    }

    public StringProperty validationErrorProperty() { return validationError; }
    public BooleanProperty validProperty() { return valid; }

    public StringBinding previewHostnameBinding() { return previewHostname; }

    // ==================== Domain resolution ====================

    /**
     * Resolve the effective domain based on the current domain mode.
     * Used by the preview binding and by the model's {@code buildOperationInput}.
     */
    public String getEffectiveDomain() {
        return switch (domainMode.get()) {
            case EXISTING -> dnsProvider.getSelectedDomain();
            case CREATE_NEW -> {
                String name = newDomainName.get();
                yield (name != null && !name.isBlank()) ? name + ".dedyn.io" : "";
            }
            case MANUAL -> manualDomainValue.get();
            case null -> "";
        };
    }

    // ==================== Validation ====================

    /**
     * Validate the group's current state. Sets {@link #validationError} and
     * {@link #valid} accordingly.
     *
     * @return true if valid
     */
    public boolean validate() {
        String pattern = hostnamePattern.get();
        if (pattern == null || pattern.isBlank()) {
            return setError("Hostname pattern is required");
        }

        // Check for invalid characters (allow alphanumeric, hyphens, dots, and {placeholder} syntax)
        String stripped = pattern.replaceAll("\\{[^}]+}", "X");
        if (!stripped.matches("[a-zA-Z0-9.\\-]+")) {
            return setError("Pattern contains invalid characters");
        }

        // RFC 1123 check on a sample hostname
        String sample = pattern
                .replace("{ip}", "1-2-3-4")
                .replace("{ip_last}", "77")
                .replace("{index}", "1")
                .replace("{n}", "1");
        String domain = getEffectiveDomain();
        if (domain != null && !domain.isBlank() && !sample.contains(".")) {
            sample = sample + "." + domain;
        }
        if (!isValidRfc1123Hostname(sample)) {
            return setError("Generated hostname is not RFC 1123 compliant: " + sample);
        }

        // Domain-mode-specific checks
        switch (domainMode.get()) {
            case EXISTING -> {
                if (dnsProvider.getSelectedDomain() == null || dnsProvider.getSelectedDomain().isBlank()) {
                    return setError("Select a DNS domain or switch to manual mode");
                }
            }
            case CREATE_NEW -> {
                if (newDomainName.get() == null || newDomainName.get().isBlank()) {
                    return setError("New domain name is required");
                }
            }
            case MANUAL -> {
                if (manualDomainValue.get() == null || manualDomainValue.get().isBlank()) {
                    return setError("Manual domain value is required");
                }
            }
        }

        validationError.set("");
        valid.set(true);
        return true;
    }

    private boolean setError(String msg) {
        validationError.set(msg);
        valid.set(false);
        return false;
    }

    /**
     * RFC 1123 hostname validation. Each label must be <= 63 chars,
     * start/end with alphanumeric, contain only alphanumeric + hyphens.
     */
    public static boolean isValidRfc1123Hostname(String hostname) {
        if (hostname == null || hostname.isBlank()) return false;
        String[] labels = hostname.split("\\.");
        for (String label : labels) {
            if (label.isEmpty() || label.length() > 63) return false;
            if (label.startsWith("-") || label.endsWith("-")) return false;
            if (!label.matches("[a-zA-Z0-9\\-]+")) return false;
        }
        return true;
    }

    // ==================== Config round-trip ====================

    /**
     * Populate this ViewModel from a saved {@link IPRenewalModel.RdnsGroupConfig}.
     * Restores all fields including the DNS provider cascade state.
     */
    public void applyConfig(IPRenewalModel.RdnsGroupConfig config) {
        groupName.set(config.name);
        hostnamePattern.set(config.hostnamePattern);
        startIndex.set(config.startIndex);
        useWildcard.set(config.useWildcard);

        if (config.manualDomain) {
            domainMode.set(DomainMode.MANUAL);
            manualDomainValue.set(config.manualDomainValue);
        } else if (config.createNewDomain) {
            domainMode.set(DomainMode.CREATE_NEW);
            newDomainName.set(config.newDomainName);
        } else {
            domainMode.set(DomainMode.EXISTING);
        }

        if (config.instanceIds != null) {
            selectedInstanceIds.setAll(config.instanceIds);
        }
        instanceLabelCache.clear();
        if (config.instanceLabels != null) instanceLabelCache.putAll(config.instanceLabels);

        // Restore DNS provider cascade
        if (config.dnsProvider != null) {
            dnsProvider.restoreState(config.dnsProvider, config.dnsAccount, config.dnsDomain);
        }
    }

    /**
     * Export current state to a serializable {@link IPRenewalModel.RdnsGroupConfig}.
     */
    public IPRenewalModel.RdnsGroupConfig toConfig() {
        IPRenewalModel.RdnsGroupConfig config = new IPRenewalModel.RdnsGroupConfig();
        config.name = groupName.get();
        config.hostnamePattern = hostnamePattern.get();
        config.startIndex = startIndex.get();
        config.useWildcard = useWildcard.get();
        config.manualDomain = domainMode.get() == DomainMode.MANUAL;
        config.manualDomainValue = manualDomainValue.get();
        config.createNewDomain = domainMode.get() == DomainMode.CREATE_NEW;
        config.newDomainName = newDomainName.get();
        config.dnsProvider = dnsProvider.getSelectedProvider();
        config.dnsAccount = dnsProvider.getSelectedAccount();
        config.dnsDomain = dnsProvider.getSelectedDomain();
        config.instanceIds = new ArrayList<>(selectedInstanceIds);
        config.instanceLabels = new java.util.LinkedHashMap<>(instanceLabelCache);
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
