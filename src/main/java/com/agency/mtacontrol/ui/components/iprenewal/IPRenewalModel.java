package com.agency.mtacontrol.ui.components.iprenewal;

import com.agency.mtacontrol.model.Vault;
import com.agency.mtacontrol.security.VaultService;
import com.agency.mtacontrol.service.cloud.SecondaryIPRenewalService;
import com.agency.mtacontrol.service.cloud.SecondaryIPRenewalService.RdnsGroupConfiguration;
import com.agency.mtacontrol.service.cloud.SecondaryIPRenewalService.SecondaryIPInfo;
import com.agency.mtacontrol.service.cloud.SecondaryIPRenewalService.SpfGroupConfiguration;
import com.agency.mtacontrol.service.dns.DnsProvider;
import com.agency.mtacontrol.service.dns.SpfDmarcService;
import javafx.application.Platform;
import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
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

            // Must update ObservableList on FX thread — it's bound to the TableView
            Platform.runLater(() -> {
                instancesData.setAll(rows);
                // Auto-select all running instances
                instancesData.forEach(r -> r.setSelected(true));
            });
            log.info("Loaded {} instances with {} total secondary IPs",
                    rows.size(), allIps.size());
        } catch (Exception e) {
            log.error("Failed to load instances", e);
        }
    }

    // ==================== Vault persistence ====================

    /**
     * Return the "effective" username whose workspace we should read/write.
     * Normally this is the logged-in user, but when the admin is acting on
     * behalf of another user via {@link com.agency.mtacontrol.security.ImpersonationContext},
     * it's the impersonated user — all workspace reads/writes happen
     * against that user's file so the admin sees their state.
     *
     * <p>Returns null if there's no session (tests, bootstrap). In that
     * case per-user workspace storage is skipped entirely — we never
     * silently write to a wrong file.
     */
    private static String currentUsername() {
        try {
            return com.agency.mtacontrol.security.ImpersonationContext.effectiveUsername();
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * Load the current user's workspace, running a one-time migration from
     * the shared {@link Vault.Settings} wizard state if the user's workspace
     * file doesn't exist yet. Legacy shared state is cleared after migration
     * so it can't be restored twice.
     */
    private com.agency.mtacontrol.model.UserWorkspace loadOrMigrateWorkspace(VaultService vaultService) {
        String username = currentUsername();
        if (vaultService == null || username == null) return null;

        java.nio.file.Path wsPath = vaultService.getUserWorkspacePath(username);
        boolean existed = java.nio.file.Files.exists(wsPath);
        com.agency.mtacontrol.model.UserWorkspace ws = vaultService.loadUserWorkspace(username);
        if (ws == null) return null;

        if (!existed) {
            // First-time migration — move legacy shared wizard state into this user's workspace
            Vault vault = vaultService.getCurrentVault();
            if (vault != null && vault.getSettings() != null) {
                Vault.Settings s = vault.getSettings();
                boolean migrated = false;
                if (s.getSavedRdnsGroups() != null && !s.getSavedRdnsGroups().isBlank()) {
                    ws.setSavedRdnsGroups(s.getSavedRdnsGroups());
                    s.setSavedRdnsGroups(null);
                    migrated = true;
                }
                if (s.getSavedSpfGroups() != null && !s.getSavedSpfGroups().isBlank()) {
                    ws.setSavedSpfGroups(s.getSavedSpfGroups());
                    s.setSavedSpfGroups(null);
                    migrated = true;
                }
                // Timing defaults — only migrate if the workspace is still at factory values
                if (s.getRenewalMaxConcurrentOps() > 0) {
                    ws.setRenewalMaxConcurrentOps(s.getRenewalMaxConcurrentOps());
                    ws.setRenewalBatchDelaySeconds(s.getRenewalBatchDelaySeconds());
                    ws.setRenewalReleaseWaitSeconds(s.getRenewalReleaseWaitSeconds());
                    ws.setRenewalDnsPropagationSeconds(s.getRenewalDnsPropagationSeconds());
                    ws.setRenewalRetryAttempts(s.getRenewalRetryAttempts());
                    ws.setRenewalRetryDelaySeconds(s.getRenewalRetryDelaySeconds());
                    migrated = true;
                }
                if (migrated) {
                    try {
                        vaultService.saveUserWorkspace(username, ws);
                        vaultService.saveCurrentVaultAsync();
                        log.info("Migrated legacy wizard state from shared vault to workspace for user '{}'", username);
                    } catch (Exception e) {
                        log.warn("Migration save failed for user '{}'", username, e);
                    }
                }
            }
        }
        return ws;
    }

    public void loadDefaults(VaultService vaultService) {
        com.agency.mtacontrol.model.UserWorkspace ws = loadOrMigrateWorkspace(vaultService);
        if (ws == null) return;
        maxConcurrent.set(ws.getRenewalMaxConcurrentOps());
        batchDelay.set(ws.getRenewalBatchDelaySeconds());
        releaseWait.set(ws.getRenewalReleaseWaitSeconds());
        dnsPropagation.set(ws.getRenewalDnsPropagationSeconds());
        retryAttempts.set(ws.getRenewalRetryAttempts());
        retryDelay.set(ws.getRenewalRetryDelaySeconds());
    }

    public void saveTimingDefaults(VaultService vaultService) {
        String username = currentUsername();
        if (vaultService == null || username == null) return;
        com.agency.mtacontrol.model.UserWorkspace ws = vaultService.loadUserWorkspace(username);
        if (ws == null) return;
        ws.setRenewalMaxConcurrentOps(maxConcurrent.get());
        ws.setRenewalBatchDelaySeconds(batchDelay.get());
        ws.setRenewalReleaseWaitSeconds(releaseWait.get());
        ws.setRenewalDnsPropagationSeconds(dnsPropagation.get());
        ws.setRenewalRetryAttempts(retryAttempts.get());
        ws.setRenewalRetryDelaySeconds(retryDelay.get());
        vaultService.saveUserWorkspaceAsync(username, ws);
        log.info("Saved timing defaults for user '{}'", username);
    }

    public void saveRdnsGroupsToVault(VaultService vaultService) {
        String username = currentUsername();
        if (vaultService == null || username == null) return;
        com.agency.mtacontrol.model.UserWorkspace ws = vaultService.loadUserWorkspace(username);
        if (ws == null) return;
        try {
            ws.setSavedRdnsGroups(JSON.writeValueAsString(rdnsGroups));
            vaultService.saveUserWorkspaceAsync(username, ws);
            log.info("Saved {} RDNS groups for user '{}'", rdnsGroups.size(), username);
        } catch (Exception e) {
            log.warn("Failed to save RDNS groups for user '{}'", username, e);
        }
    }

    public void restoreRdnsGroupsFromVault(VaultService vaultService) {
        com.agency.mtacontrol.model.UserWorkspace ws = loadOrMigrateWorkspace(vaultService);
        if (ws == null) return;
        String json = ws.getSavedRdnsGroups();
        if (json == null || json.isBlank()) return;
        try {
            List<RdnsGroupConfig> saved = JSON.readValue(json,
                    new TypeReference<List<RdnsGroupConfig>>() {});
            rdnsGroups.setAll(saved);
            log.info("Restored {} RDNS groups from workspace", saved.size());
        } catch (Exception e) {
            log.warn("Failed to restore RDNS groups", e);
        }
    }

    public void saveSpfGroupsToVault(VaultService vaultService) {
        String username = currentUsername();
        if (vaultService == null || username == null) return;
        com.agency.mtacontrol.model.UserWorkspace ws = vaultService.loadUserWorkspace(username);
        if (ws == null) return;
        try {
            ws.setSavedSpfGroups(JSON.writeValueAsString(spfGroups));
            vaultService.saveUserWorkspaceAsync(username, ws);
            log.info("Saved {} SPF groups for user '{}'", spfGroups.size(), username);
        } catch (Exception e) {
            log.warn("Failed to save SPF groups for user '{}'", username, e);
        }
    }

    public void restoreSpfGroupsFromVault(VaultService vaultService) {
        com.agency.mtacontrol.model.UserWorkspace ws = loadOrMigrateWorkspace(vaultService);
        if (ws == null) return;
        String json = ws.getSavedSpfGroups();
        if (json == null || json.isBlank()) return;
        try {
            List<SpfGroupConfig> saved = JSON.readValue(json,
                    new TypeReference<List<SpfGroupConfig>>() {});
            spfGroups.setAll(saved);
            log.info("Restored {} SPF groups from workspace", saved.size());
        } catch (Exception e) {
            log.warn("Failed to restore SPF groups", e);
        }
    }

    // ==================== Named preset API ====================

    /** Save current SPF groups under a named preset. Overwrites if name exists. */
    public boolean saveSpfPreset(VaultService vaultService, String presetName) {
        String username = currentUsername();
        if (vaultService == null || username == null || presetName == null || presetName.isBlank()) return false;
        com.agency.mtacontrol.model.UserWorkspace ws = vaultService.loadUserWorkspace(username);
        if (ws == null) return false;
        try {
            ws.getSpfGroupPresets().put(presetName.trim(), JSON.writeValueAsString(spfGroups));
            vaultService.saveUserWorkspaceAsync(username, ws);
            log.info("Saved SPF preset '{}' ({} groups)", presetName, spfGroups.size());
            auditPreset(com.agency.mtacontrol.security.UserSession.AuditAction.PRESET_SAVE,
                    "SPF", presetName);
            return true;
        } catch (Exception e) {
            log.warn("Failed to save SPF preset '{}'", presetName, e);
            return false;
        }
    }

    private static void auditPreset(com.agency.mtacontrol.security.UserSession.AuditAction action,
                                    String kind, String presetName) {
        try {
            com.agency.mtacontrol.security.AuditLogger.getInstance()
                    .log(action, kind + " preset: " + presetName);
        } catch (Exception ignored) { /* audit must not break workspace ops */ }
    }

    /** Load a named SPF preset into the model, replacing current groups. */
    public boolean loadSpfPreset(VaultService vaultService, String presetName) {
        com.agency.mtacontrol.model.UserWorkspace ws = loadOrMigrateWorkspace(vaultService);
        if (ws == null || presetName == null) return false;
        String json = ws.getSpfGroupPresets().get(presetName);
        if (json == null || json.isBlank()) return false;
        try {
            List<SpfGroupConfig> loaded = JSON.readValue(json,
                    new TypeReference<List<SpfGroupConfig>>() {});
            spfGroups.setAll(loaded);
            log.info("Loaded SPF preset '{}' ({} groups)", presetName, loaded.size());
            auditPreset(com.agency.mtacontrol.security.UserSession.AuditAction.PRESET_LOAD,
                    "SPF", presetName);
            return true;
        } catch (Exception e) {
            log.warn("Failed to load SPF preset '{}'", presetName, e);
            return false;
        }
    }

    /** Delete a named SPF preset. */
    public boolean deleteSpfPreset(VaultService vaultService, String presetName) {
        String username = currentUsername();
        if (vaultService == null || username == null || presetName == null) return false;
        com.agency.mtacontrol.model.UserWorkspace ws = vaultService.loadUserWorkspace(username);
        if (ws == null) return false;
        if (ws.getSpfGroupPresets().remove(presetName) == null) return false;
        vaultService.saveUserWorkspaceAsync(username, ws);
        log.info("Deleted SPF preset '{}'", presetName);
        auditPreset(com.agency.mtacontrol.security.UserSession.AuditAction.PRESET_DELETE,
                "SPF", presetName);
        return true;
    }

    /** Names of all saved SPF presets, ordered as stored. */
    public List<String> listSpfPresetNames(VaultService vaultService) {
        com.agency.mtacontrol.model.UserWorkspace ws = loadOrMigrateWorkspace(vaultService);
        if (ws == null) return List.of();
        return new java.util.ArrayList<>(ws.getSpfGroupPresets().keySet());
    }

    // Same four operations for RDNS groups.

    public boolean saveRdnsPreset(VaultService vaultService, String presetName) {
        String username = currentUsername();
        if (vaultService == null || username == null || presetName == null || presetName.isBlank()) return false;
        com.agency.mtacontrol.model.UserWorkspace ws = vaultService.loadUserWorkspace(username);
        if (ws == null) return false;
        try {
            ws.getRdnsGroupPresets().put(presetName.trim(), JSON.writeValueAsString(rdnsGroups));
            vaultService.saveUserWorkspaceAsync(username, ws);
            log.info("Saved RDNS preset '{}' ({} groups)", presetName, rdnsGroups.size());
            auditPreset(com.agency.mtacontrol.security.UserSession.AuditAction.PRESET_SAVE,
                    "RDNS", presetName);
            return true;
        } catch (Exception e) {
            log.warn("Failed to save RDNS preset '{}'", presetName, e);
            return false;
        }
    }

    public boolean loadRdnsPreset(VaultService vaultService, String presetName) {
        com.agency.mtacontrol.model.UserWorkspace ws = loadOrMigrateWorkspace(vaultService);
        if (ws == null || presetName == null) return false;
        String json = ws.getRdnsGroupPresets().get(presetName);
        if (json == null || json.isBlank()) return false;
        try {
            List<RdnsGroupConfig> loaded = JSON.readValue(json,
                    new TypeReference<List<RdnsGroupConfig>>() {});
            rdnsGroups.setAll(loaded);
            log.info("Loaded RDNS preset '{}' ({} groups)", presetName, loaded.size());
            auditPreset(com.agency.mtacontrol.security.UserSession.AuditAction.PRESET_LOAD,
                    "RDNS", presetName);
            return true;
        } catch (Exception e) {
            log.warn("Failed to load RDNS preset '{}'", presetName, e);
            return false;
        }
    }

    public boolean deleteRdnsPreset(VaultService vaultService, String presetName) {
        String username = currentUsername();
        if (vaultService == null || username == null || presetName == null) return false;
        com.agency.mtacontrol.model.UserWorkspace ws = vaultService.loadUserWorkspace(username);
        if (ws == null) return false;
        if (ws.getRdnsGroupPresets().remove(presetName) == null) return false;
        vaultService.saveUserWorkspaceAsync(username, ws);
        log.info("Deleted RDNS preset '{}'", presetName);
        auditPreset(com.agency.mtacontrol.security.UserSession.AuditAction.PRESET_DELETE,
                "RDNS", presetName);
        return true;
    }

    public List<String> listRdnsPresetNames(VaultService vaultService) {
        com.agency.mtacontrol.model.UserWorkspace ws = loadOrMigrateWorkspace(vaultService);
        if (ws == null) return List.of();
        return new java.util.ArrayList<>(ws.getRdnsGroupPresets().keySet());
    }

    // ==================== Autosave draft ====================

    private java.util.concurrent.ScheduledExecutorService autosaveExecutor;

    /**
     * Start autosaving RDNS + SPF groups to vault every {@code intervalSeconds} seconds.
     * Runs off the FX thread — vault decrypt/encrypt are CPU-heavy and must not
     * block user interactions. Snapshots the lists on the FX thread so the
     * background save sees a stable copy. Idempotent.
     */
    public void startAutosave(VaultService vaultService, int intervalSeconds) {
        if (vaultService == null) return;
        stopAutosave();
        autosaveExecutor = java.util.concurrent.Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "wizard-autosave");
            t.setDaemon(true);
            t.setPriority(Thread.MIN_PRIORITY);
            return t;
        });
        autosaveExecutor.scheduleAtFixedRate(() -> {
            try {
                // Snapshot on FX thread to avoid ConcurrentModificationException
                java.util.concurrent.CompletableFuture<List<RdnsGroupConfig>> rdnsFuture = new java.util.concurrent.CompletableFuture<>();
                java.util.concurrent.CompletableFuture<List<SpfGroupConfig>> spfFuture = new java.util.concurrent.CompletableFuture<>();
                Platform.runLater(() -> {
                    rdnsFuture.complete(new java.util.ArrayList<>(rdnsGroups));
                    spfFuture.complete(new java.util.ArrayList<>(spfGroups));
                });
                List<RdnsGroupConfig> rdnsSnap = rdnsFuture.get(2, java.util.concurrent.TimeUnit.SECONDS);
                List<SpfGroupConfig> spfSnap = spfFuture.get(2, java.util.concurrent.TimeUnit.SECONDS);
                saveRdnsGroupsToVaultRaw(vaultService, rdnsSnap);
                saveSpfGroupsToVaultRaw(vaultService, spfSnap);
                log.debug("Wizard draft autosaved");
            } catch (Exception ex) {
                log.warn("Autosave failed: {}", ex.getMessage());
            }
        }, intervalSeconds, intervalSeconds, java.util.concurrent.TimeUnit.SECONDS);
        log.info("Autosave enabled (every {}s, background thread)", intervalSeconds);
    }

    /** Stop the autosave scheduler. Call on wizard close. */
    public void stopAutosave() {
        if (autosaveExecutor != null) {
            autosaveExecutor.shutdownNow();
            autosaveExecutor = null;
        }
    }

    /** Background-thread-safe save with a pre-snapshotted list. */
    private void saveRdnsGroupsToVaultRaw(VaultService vaultService, List<RdnsGroupConfig> snap) {
        String username = currentUsername();
        if (vaultService == null || username == null) return;
        com.agency.mtacontrol.model.UserWorkspace ws = vaultService.loadUserWorkspace(username);
        if (ws == null) return;
        try {
            ws.setSavedRdnsGroups(JSON.writeValueAsString(snap));
            vaultService.saveUserWorkspaceAsync(username, ws);
        } catch (Exception e) {
            log.warn("Failed to save RDNS groups for user '{}'", username, e);
        }
    }

    private void saveSpfGroupsToVaultRaw(VaultService vaultService, List<SpfGroupConfig> snap) {
        String username = currentUsername();
        if (vaultService == null || username == null) return;
        com.agency.mtacontrol.model.UserWorkspace ws = vaultService.loadUserWorkspace(username);
        if (ws == null) return;
        try {
            ws.setSavedSpfGroups(JSON.writeValueAsString(snap));
            vaultService.saveUserWorkspaceAsync(username, ws);
        } catch (Exception e) {
            log.warn("Failed to save SPF groups for user '{}'", username, e);
        }
    }

    /** Returns true if there's a previous draft available to resume. */
    public boolean hasDraft(VaultService vaultService) {
        if (vaultService == null) return false;
        // Read from the UserWorkspace — same location where save/restore store
        // the draft. Previously this checked vault.getSettings() but save writes
        // to the workspace, so the check always returned false and the "Resume?"
        // prompt never fired.
        com.agency.mtacontrol.model.UserWorkspace ws = loadOrMigrateWorkspace(vaultService);
        if (ws == null) return false;
        String rdns = ws.getSavedRdnsGroups();
        String spf = ws.getSavedSpfGroups();
        return (rdns != null && !rdns.isBlank() && !rdns.equals("[]"))
                || (spf != null && !spf.isBlank() && !spf.equals("[]"));
    }

    /** Clear the saved draft — call after successful execution. */
    public void clearDraft(VaultService vaultService) {
        String username = currentUsername();
        if (vaultService == null || username == null) return;
        com.agency.mtacontrol.model.UserWorkspace ws = vaultService.loadUserWorkspace(username);
        if (ws == null) return;
        ws.setSavedRdnsGroups("[]");
        ws.setSavedSpfGroups("[]");
        vaultService.saveUserWorkspaceAsync(username, ws);
        log.info("Draft cleared");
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
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class RdnsGroupConfig {
        public String name;
        public String hostnamePattern = "mail-{ip_last}";
        public int startIndex = 1;
        public List<String> instanceIds = new ArrayList<>();
        /** Last-known display name for each instance id — captured when the user
         *  saves the group, rendered as a fallback when the current session's
         *  {@code instancesData()} hasn't loaded those instances yet. Keeps the
         *  chips showing "CBS_3" / "BBS_1" instead of raw "i-0284c…" across
         *  presets, restarts and multi-machine workspaces. */
        public java.util.Map<String, String> instanceLabels = new java.util.LinkedHashMap<>();
        // Aliases preserve presets saved before the DNS fields were renamed
        // from {provider, account, domain} to {dnsProvider, dnsAccount,
        // dnsDomain}. Without these, loading an old preset throws
        // UnrecognizedPropertyException and the user loses their saved config.
        @JsonAlias({"provider"})
        public String dnsProvider = "DeSec";
        @JsonAlias({"account"})
        public String dnsAccount;
        @JsonAlias({"domain"})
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
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class SpfGroupConfig {
        public String name;
        public String subdomain;
        public String spfPolicy = "-all";
        public String dmarcPolicy = "quarantine";
        public String dmarcEmail;
        public List<String> instanceIds = new ArrayList<>();
        /** Last-known display name per instance id — see RdnsGroupConfig for rationale. */
        public java.util.Map<String, String> instanceLabels = new java.util.LinkedHashMap<>();
        // Aliases for presets saved before the rename — see RdnsGroupConfig.
        @JsonAlias({"provider"})
        public String dnsProvider = "DeSec";
        @JsonAlias({"account"})
        public String dnsAccount;
        @JsonAlias({"domain"})
        public String dnsDomain;
        public boolean wipeOldRecords = false;
        public boolean addARecords = true;
        public boolean allIpsForARecords = true;
        public int aRecordCount = 3;
    }
}
