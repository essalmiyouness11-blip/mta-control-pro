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
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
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

    /**
     * Static per-JVM cache of domain lists keyed by "provider|account".
     * Avoids re-fetching when the user creates multiple groups sharing the same
     * DNS credentials within one wizard lifetime.
     * TTL: entries expire after {@link #CACHE_TTL_MS} ms.
     */
    private static final Map<String, CachedDomains> DOMAIN_CACHE = new ConcurrentHashMap<>();
    private static final long CACHE_TTL_MS = 5 * 60 * 1000; // 5 minutes

    /** Negative cache — recent failures by "provider|account" keyed to their failure time.
     *  Prevents every group from hammering the same dead endpoint during a
     *  network outage. If the FX user hits "Retry" we bypass this cache. */
    private static final Map<String, Long> FAILURE_CACHE = new ConcurrentHashMap<>();
    private static final long FAILURE_CACHE_TTL_MS = 60 * 1000; // 1 minute

    /** One shared in-flight fetch per (provider,account). N groups opening
     *  simultaneously all attach their FX callbacks to the same future, so
     *  only the first one actually hits the DNS API — the rest block-free
     *  on completion and fill their combos from the shared result. */
    private static final Map<String, java.util.concurrent.CompletableFuture<List<String>>> INFLIGHT =
            new ConcurrentHashMap<>();

    private record CachedDomains(List<String> domains, long timestamp) {
        boolean isFresh() { return System.currentTimeMillis() - timestamp < CACHE_TTL_MS; }
    }

    /** Clear the shared DNS cache — call after credential changes. */
    public static void clearCache() { DOMAIN_CACHE.clear(); FAILURE_CACHE.clear(); INFLIGHT.clear(); }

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
    /** Latest cache key this VM is waiting on. Stale callbacks compare against
     *  this and bail if the user has already moved on. */
    private volatile String currentLoadKey;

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
     * <p>No-op if the provider is unchanged — critical for two-way ComboBox
     * bindings: when the combo is initialized via {@code setValue()}, its
     * change listener fires and calls setProvider with the current value.
     * Without the guard this would wipe out the account/domain that
     * {@link #restoreState} just set up.
     */
    public void setProvider(String provider) {
        if (java.util.Objects.equals(selectedProvider.get(), provider)) return;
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
     * Cancels any in-flight domain load. Same no-op guard as
     * {@link #setProvider} for the two-way binding case.
     */
    public void setAccount(String account) {
        if (java.util.Objects.equals(selectedAccount.get(), account)) return;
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
            // Auto-select first account. Use setAccount() so the no-op guard is
            // bypassed (selectedAccount was null) AND loadDomainsAsync fires —
            // a plain property set wouldn't trigger the async domain fetch.
            setAccount(accounts.get(0));
        }
    }

    // ==================== Internal: async domain loading ====================

    private void loadDomainsAsync() {
        String provider = getSelectedProvider();
        String account = getSelectedAccount();
        // Any early return from this method must leave loading=false —
        // otherwise the "Loading..." label sticks after a cancel/cache-hit.
        if (provider == null || account == null || vaultService == null) {
            loading.set(false);
            return;
        }

        Vault vault = vaultService.getCurrentVault();
        if (vault == null) {
            loading.set(false);
            return;
        }

        // Cache hit — instant populate, no network call
        String cacheKey = provider + "|" + account;
        CachedDomains cached = DOMAIN_CACHE.get(cacheKey);
        if (cached != null && cached.isFresh()) {
            List<String> domains = cached.domains();
            availableDomains.setAll(domains);
            if (targetDomain != null && domains.contains(targetDomain)) {
                selectedDomain.set(targetDomain);
            } else if (!domains.isEmpty()) {
                selectedDomain.set(domains.get(0));
            }
            targetDomain = null;
            loading.set(false);
            log.debug("DNS domain cache hit for {}/{}", provider, account);
            return;
        }

        // Negative-cache check — if we recently failed for this endpoint, don't
        // stack another 30-120s DNS-timeout thread. User can still click Retry.
        Long failedAt = FAILURE_CACHE.get(cacheKey);
        if (failedAt != null && System.currentTimeMillis() - failedAt < FAILURE_CACHE_TTL_MS) {
            errorMessage.set("DNS fetch failed recently — retry in " +
                    ((FAILURE_CACHE_TTL_MS - (System.currentTimeMillis() - failedAt)) / 1000) + "s");
            loading.set(false);
            return;
        }

        loading.set(true);
        errorMessage.set("");

        // Per-VM cancellation token — each group has its own latest key it's
        // waiting on; if the user changes provider/account before the shared
        // fetch finishes, the stale callback sees a mismatch and bails.
        final String thisKey = cacheKey;
        this.currentLoadKey = thisKey;

        // Share one in-flight fetch per (provider, account). Sibling groups
        // all attach their callback to the same future instead of spawning
        // 5 parallel threads for the same DNS endpoint.
        java.util.concurrent.CompletableFuture<List<String>> fut = INFLIGHT.computeIfAbsent(thisKey,
                k -> startSharedFetch(k, provider, account, vault));

        fut.whenComplete((domains, ex) -> Platform.runLater(() -> {
            // Ignore the result if this VM has moved on to a different key
            // (user changed provider/account) or was explicitly cancelled.
            if (!thisKey.equals(currentLoadKey)) return;
            loading.set(false);
            if (ex != null) {
                errorMessage.set("Failed to load domains: " + ex.getMessage());
                String fallback = getFallbackDomain(provider, account, vault);
                if (fallback != null) {
                    availableDomains.setAll(List.of(fallback));
                    selectedDomain.set(fallback);
                }
                return;
            }
            if (domains != null && !domains.isEmpty()) {
                availableDomains.setAll(domains);
                if (targetDomain != null && domains.contains(targetDomain)) {
                    selectedDomain.set(targetDomain);
                } else {
                    selectedDomain.set(domains.get(0));
                }
                targetDomain = null;
            } else {
                String fallback = getFallbackDomain(provider, account, vault);
                if (fallback != null) {
                    availableDomains.setAll(List.of(fallback));
                    selectedDomain.set(fallback);
                }
            }
        }));
    }

    /** Create the one-and-only in-flight fetch future for this cache key.
     *  Runs the actual DNS API call on a low-priority daemon thread. */
    private static java.util.concurrent.CompletableFuture<List<String>> startSharedFetch(
            String cacheKey, String provider, String account, Vault vault) {
        java.util.concurrent.CompletableFuture<List<String>> cf = new java.util.concurrent.CompletableFuture<>();
        Thread t = new Thread(() -> {
            try {
                List<String> domains = new DnsProviderViewModel(null).fetchDomains(provider, account, vault);
                if (domains != null && !domains.isEmpty()) {
                    DOMAIN_CACHE.put(cacheKey,
                            new CachedDomains(List.copyOf(domains), System.currentTimeMillis()));
                }
                cf.complete(domains);
            } catch (Exception ex) {
                log.warn("Shared DNS fetch failed for {}", cacheKey, ex);
                FAILURE_CACHE.put(cacheKey, System.currentTimeMillis());
                cf.completeExceptionally(ex);
            } finally {
                INFLIGHT.remove(cacheKey);
            }
        }, "dns-domain-load-" + provider);
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
        return cf;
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
        // Detach from any shared in-flight fetch — the callback guard will
        // see the key mismatch and skip applying stale results.
        currentLoadKey = null;
        if (domainLoadThread != null && domainLoadThread.isAlive()) {
            domainLoadThread.interrupt();
            domainLoadThread = null;
        }
        // Reset loading state — without this the "Loading..." label would
        // stick until the next successful fetch.
        loading.set(false);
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
