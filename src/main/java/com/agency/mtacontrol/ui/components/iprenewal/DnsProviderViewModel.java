package com.agency.mtacontrol.ui.components.iprenewal;

import com.agency.mtacontrol.model.Credentials;
import com.agency.mtacontrol.model.Vault;
import com.agency.mtacontrol.security.VaultService;
import com.agency.mtacontrol.service.dns.CloudflareDnsService;
import com.agency.mtacontrol.service.dns.DesecAccountManager;
import com.agency.mtacontrol.service.dns.DesecDnsService;
import com.agency.mtacontrol.service.dns.DnsProvider;
import com.agency.mtacontrol.service.dns.GodaddyDnsService;
import com.agency.mtacontrol.service.dns.NamecheapDnsService;
import javafx.application.Platform;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Encapsulates the provider → account → domain cascade with async loading,
 * error handling, and cancellation. Shared by both RDNS and SPF group panels —
 * each group panel owns its own instance so cascades are independent, but
 * the class and its logic are written once.
 *
 * <h2>Observable contract</h2>
 * Views bind combo boxes to {@link #availableAccounts()}, {@link #availableDomains()},
 * and selection properties. The loading/error states drive spinners and error labels.
 * No {@code Platform.runLater()} is called from public setters — the async domain
 * load is the only FX-thread hop, and it's internal.
 *
 * <h2>Cancellation</h2>
 * Changing the provider or account cancels any in-flight domain-load thread.
 * The load thread checks {@code Thread.currentThread().isInterrupted()} before
 * posting results to the FX thread.
 */
public class DnsProviderViewModel {

    private static final Logger log = LoggerFactory.getLogger(DnsProviderViewModel.class);

    public static final List<String> PROVIDERS = List.of("DeSec", "Cloudflare", "Namecheap", "GoDaddy");

    private final VaultService vaultService;

    // ==================== Observable state ====================

    private final ObservableList<String> availableProviders = FXCollections.observableArrayList(PROVIDERS);
    private final StringProperty selectedProvider = new SimpleStringProperty();

    private final ObservableList<String> availableAccounts = FXCollections.observableArrayList();
    private final StringProperty selectedAccount = new SimpleStringProperty();

    private final ObservableList<String> availableDomains = FXCollections.observableArrayList();
    private final StringProperty selectedDomain = new SimpleStringProperty();

    private final BooleanProperty loading = new SimpleBooleanProperty(false);
    private final StringProperty errorMessage = new SimpleStringProperty("");

    /** Domain to pre-select when the async domain load completes (restore scenario). */
    private volatile String targetDomain;

    /** In-flight domain-load thread — interrupted on provider/account change. */
    private volatile Thread domainLoadThread;

    // ==================== Constructor ====================

    public DnsProviderViewModel(VaultService vaultService) {
        this.vaultService = vaultService;
    }

    // ==================== Property accessors ====================

    public ObservableList<String> availableProviders() { return availableProviders; }
    public StringProperty selectedProviderProperty() { return selectedProvider; }
    public String getSelectedProvider() { return selectedProvider.get(); }

    public ObservableList<String> availableAccounts() { return availableAccounts; }
    public StringProperty selectedAccountProperty() { return selectedAccount; }
    public String getSelectedAccount() { return selectedAccount.get(); }

    public ObservableList<String> availableDomains() { return availableDomains; }
    public StringProperty selectedDomainProperty() { return selectedDomain; }
    public String getSelectedDomain() { return selectedDomain.get(); }

    public BooleanProperty loadingProperty() { return loading; }
    public boolean isLoading() { return loading.get(); }

    public StringProperty errorMessageProperty() { return errorMessage; }
    public String getErrorMessage() { return errorMessage.get(); }
    public boolean hasError() { return errorMessage.get() != null && !errorMessage.get().isEmpty(); }

    // ==================== Actions ====================

    /**
     * Set the provider and trigger account loading from the vault.
     * Cancels any in-flight domain load, clears accounts + domains.
     */
    public void setProvider(String provider) {
        cancelDomainLoad();
        selectedProvider.set(provider);
        availableAccounts.clear();
        availableDomains.clear();
        selectedAccount.set(null);
        selectedDomain.set(null);
        errorMessage.set("");
        if (provider == null) return;
        loadAccountsFromVault(provider);
    }

    /**
     * Set the account and trigger async domain loading.
     * Cancels any in-flight domain load.
     */
    public void setAccount(String account) {
        cancelDomainLoad();
        selectedAccount.set(account);
        availableDomains.clear();
        selectedDomain.set(null);
        errorMessage.set("");
        if (account == null || account.isEmpty()) return;
        loadDomainsAsync();
    }

    /** Set the domain (direct selection or restore from saved config). */
    public void setDomain(String domain) {
        selectedDomain.set(domain);
    }

    /**
     * Pre-select this domain when the async domain list arrives.
     * Used by config restore: set the target before triggering the cascade.
     */
    public void setTargetDomain(String domain) {
        this.targetDomain = domain;
    }

    /**
     * Full cascade restore: set provider → load accounts → set account → load domains → select target domain.
     * Synchronous for accounts, async for domains.
     */
    public void restoreState(String provider, String account, String domain) {
        this.targetDomain = domain;
        setProvider(provider);
        if (account != null && availableAccounts.contains(account)) {
            setAccount(account);
        } else if (!availableAccounts.isEmpty()) {
            setAccount(availableAccounts.get(0));
        }
    }

    // ==================== DNS Provider creation ====================

    /**
     * Build a live {@link DnsProvider} from the current selections.
     * Returns null if selections are incomplete.
     */
    public DnsProvider createDnsProvider() {
        return createDnsProvider(getSelectedProvider(), getSelectedAccount(), getSelectedDomain());
    }

    /**
     * Build a {@link DnsProvider} for explicit provider/account/domain values.
     * Used by the model when building the final operation input.
     */
    public DnsProvider createDnsProvider(String provider, String account, String domain) {
        if (provider == null || account == null || vaultService == null) return null;
        Vault vault = vaultService.getCurrentVault();
        if (vault == null || vault.getVisibleCredentials() == null) return null;

        try {
            return switch (provider) {
                case "DeSec" -> {
                    Credentials.DesecCredentials creds = findCredential(vault, Credentials.DesecCredentials.class, account);
                    if (creds == null) yield null;
                    String domainName = domain != null ? domain.replace(".dedyn.io", "") : creds.getDomain();
                    yield new DesecDnsService(creds.getApiToken(), domainName);
                }
                case "Cloudflare" -> {
                    Credentials.CloudflareCredentials creds = findCredential(vault, Credentials.CloudflareCredentials.class, account);
                    yield creds != null ? new CloudflareDnsService(creds) : null;
                }
                case "Namecheap" -> {
                    Credentials.NamecheapCredentials creds = findCredential(vault, Credentials.NamecheapCredentials.class, account);
                    yield creds != null && domain != null ? new NamecheapDnsService(creds, domain) : null;
                }
                case "GoDaddy" -> {
                    Credentials.GodaddyCredentials creds = findCredential(vault, Credentials.GodaddyCredentials.class, account);
                    yield creds != null && domain != null ? new GodaddyDnsService(creds, domain) : null;
                }
                default -> null;
            };
        } catch (Exception e) {
            log.warn("Failed to create DNS provider for {}/{}", provider, account, e);
            return null;
        }
    }

    /**
     * Get the raw credential for the current provider + account.
     * Used by callers that need the credential object directly (e.g. wipe operations).
     */
    public Credentials getCredentials() {
        if (vaultService == null) return null;
        Vault vault = vaultService.getCurrentVault();
        if (vault == null) return null;
        String provider = getSelectedProvider();
        String account = getSelectedAccount();
        if (provider == null || account == null) return null;

        return switch (provider) {
            case "DeSec" -> findCredential(vault, Credentials.DesecCredentials.class, account);
            case "Cloudflare" -> findCredential(vault, Credentials.CloudflareCredentials.class, account);
            case "Namecheap" -> findCredential(vault, Credentials.NamecheapCredentials.class, account);
            case "GoDaddy" -> findCredential(vault, Credentials.GodaddyCredentials.class, account);
            default -> null;
        };
    }

    /**
     * Get the DeSec API token for the current account (needed for domain creation).
     */
    public String getDesecApiToken() {
        if (!"DeSec".equals(getSelectedProvider())) return null;
        Credentials cred = getCredentials();
        return cred instanceof Credentials.DesecCredentials dc ? dc.getApiToken() : null;
    }

    // ==================== Internal: account loading ====================

    private void loadAccountsFromVault(String provider) {
        if (vaultService == null) return;
        Vault vault = vaultService.getCurrentVault();
        if (vault == null || vault.getVisibleCredentials() == null) {
            errorMessage.set("No vault available");
            return;
        }

        List<String> accounts = switch (provider) {
            case "DeSec" -> vault.getVisibleCredentials().stream()
                    .filter(c -> c instanceof Credentials.DesecCredentials)
                    .map(c -> c.getLabel() != null ? c.getLabel()
                            : ((Credentials.DesecCredentials) c).getDomain())
                    .filter(Objects::nonNull).collect(Collectors.toList());
            case "Cloudflare" -> vault.getVisibleCredentials().stream()
                    .filter(c -> c instanceof Credentials.CloudflareCredentials)
                    .map(c -> c.getLabel() != null ? c.getLabel()
                            : ((Credentials.CloudflareCredentials) c).getZoneName())
                    .filter(Objects::nonNull).collect(Collectors.toList());
            case "Namecheap" -> vault.getVisibleCredentials().stream()
                    .filter(c -> c instanceof Credentials.NamecheapCredentials)
                    .map(c -> c.getLabel() != null ? c.getLabel()
                            : ((Credentials.NamecheapCredentials) c).getUsername())
                    .filter(Objects::nonNull).collect(Collectors.toList());
            case "GoDaddy" -> vault.getVisibleCredentials().stream()
                    .filter(c -> c instanceof Credentials.GodaddyCredentials)
                    .map(c -> c.getLabel() != null ? c.getLabel() : "GoDaddy Account")
                    .filter(Objects::nonNull).collect(Collectors.toList());
            default -> Collections.emptyList();
        };

        availableAccounts.setAll(accounts);
        if (accounts.isEmpty()) {
            errorMessage.set("No " + provider + " accounts found in vault");
        } else {
            // Auto-select first account (triggers domain load via caller's listener)
            selectedAccount.set(accounts.get(0));
        }
    }

    // ==================== Internal: async domain loading ====================

    private void loadDomainsAsync() {
        String provider = getSelectedProvider();
        String account = getSelectedAccount();
        if (provider == null || account == null || vaultService == null) return;

        Vault vault = vaultService.getCurrentVault();
        if (vault == null) return;

        loading.set(true);
        errorMessage.set("");

        domainLoadThread = new Thread(() -> {
            try {
                List<String> domains = fetchDomains(provider, account, vault);
                if (Thread.currentThread().isInterrupted()) return;
                Platform.runLater(() -> {
                    loading.set(false);
                    if (domains != null && !domains.isEmpty()) {
                        availableDomains.setAll(domains);
                        if (targetDomain != null && domains.contains(targetDomain)) {
                            selectedDomain.set(targetDomain);
                        } else {
                            selectedDomain.set(domains.get(0));
                        }
                        targetDomain = null;
                    } else {
                        // Fallback to credential default
                        String fallback = getFallbackDomain(provider, account, vault);
                        if (fallback != null) {
                            availableDomains.setAll(List.of(fallback));
                            selectedDomain.set(fallback);
                        }
                    }
                });
            } catch (Exception e) {
                if (Thread.currentThread().isInterrupted()) return;
                log.warn("Failed to load domains for {}/{}", provider, account, e);
                Platform.runLater(() -> {
                    loading.set(false);
                    errorMessage.set("Failed to load domains: " + e.getMessage());
                    // Fallback to credential default
                    String fallback = getFallbackDomain(provider, account, vault);
                    if (fallback != null) {
                        availableDomains.setAll(List.of(fallback));
                        selectedDomain.set(fallback);
                    }
                });
            }
        }, "dns-domain-load-" + provider);
        domainLoadThread.setDaemon(true);
        domainLoadThread.start();
    }

    private List<String> fetchDomains(String provider, String account, Vault vault) throws Exception {
        return switch (provider) {
            case "DeSec" -> {
                Credentials.DesecCredentials creds = findCredential(vault, Credentials.DesecCredentials.class, account);
                if (creds == null) yield Collections.emptyList();
                DesecAccountManager mgr = new DesecAccountManager();
                yield mgr.listDomains(creds.getApiToken()).stream()
                        .map(d -> d.name).collect(Collectors.toList());
            }
            case "Cloudflare" -> {
                Credentials.CloudflareCredentials creds = findCredential(vault, Credentials.CloudflareCredentials.class, account);
                if (creds == null) yield Collections.emptyList();
                yield new CloudflareDnsService(creds).listDomains();
            }
            case "Namecheap" -> {
                Credentials.NamecheapCredentials creds = findCredential(vault, Credentials.NamecheapCredentials.class, account);
                if (creds == null) yield Collections.emptyList();
                yield new NamecheapDnsService(creds, "temp.com").listDomains();
            }
            case "GoDaddy" -> {
                Credentials.GodaddyCredentials creds = findCredential(vault, Credentials.GodaddyCredentials.class, account);
                if (creds == null) yield Collections.emptyList();
                yield new GodaddyDnsService(creds, "temp.com").listDomains();
            }
            default -> Collections.emptyList();
        };
    }

    private String getFallbackDomain(String provider, String account, Vault vault) {
        return switch (provider) {
            case "DeSec" -> {
                Credentials.DesecCredentials c = findCredential(vault, Credentials.DesecCredentials.class, account);
                if (c != null && c.getDomain() != null) {
                    String d = c.getDomain();
                    yield d.contains(".") ? d : d + ".dedyn.io";
                }
                yield null;
            }
            case "Cloudflare" -> {
                Credentials.CloudflareCredentials c = findCredential(vault, Credentials.CloudflareCredentials.class, account);
                yield c != null ? c.getZoneName() : null;
            }
            default -> null;
        };
    }

    private void cancelDomainLoad() {
        if (domainLoadThread != null && domainLoadThread.isAlive()) {
            domainLoadThread.interrupt();
            domainLoadThread = null;
        }
    }

    // ==================== Internal: credential lookup ====================

    @SuppressWarnings("unchecked")
    private <T extends Credentials> T findCredential(Vault vault, Class<T> type, String accountLabel) {
        if (vault.getVisibleCredentials() == null || accountLabel == null) return null;
        return vault.getVisibleCredentials().stream()
                .filter(type::isInstance)
                .map(c -> (T) c)
                .filter(c -> accountLabel.equals(c.getLabel())
                        || accountLabel.equalsIgnoreCase(c.getLabel())
                        || matchesFallbackId(c, accountLabel))
                .findFirst().orElse(null);
    }

    /** Loose match for credential identity fields beyond label. */
    private boolean matchesFallbackId(Credentials cred, String account) {
        if (cred instanceof Credentials.DesecCredentials dc)
            return account.equals(dc.getDomain());
        if (cred instanceof Credentials.CloudflareCredentials cf)
            return account.equals(cf.getZoneName());
        if (cred instanceof Credentials.NamecheapCredentials nc)
            return account.equals(nc.getUsername());
        if (cred instanceof Credentials.GodaddyCredentials)
            return "GoDaddy Account".equals(account);
        return false;
    }
}
