package com.agency.mtacontrol.service.dns;

import com.agency.mtacontrol.model.ServerDnsRecord;
import com.agency.mtacontrol.model.UsedNameRegistry;
import com.agency.mtacontrol.model.Vault;
import com.agency.mtacontrol.security.Permission;
import com.agency.mtacontrol.security.UserSession;
import com.agency.mtacontrol.security.VaultService;
import com.agency.mtacontrol.service.cloud.SecondaryIPRenewalService;
import com.agency.mtacontrol.util.RandomNameGenerator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Service for managing the persistent Server DNS Record Registry.
 * Tracks which DNS records (PTR, SPF, DKIM) are assigned to which servers/IPs.
 *
 * Responsibilities:
 * - Register DNS records after IP renewal or PTR/SPF/DKIM configuration
 * - Query records by server, IP, or domain
 * - Mark records as stale when IPs are released
 * - Persist generated names to UsedNameRegistry to prevent duplicates
 */
public class ServerDnsRecordService {

    private static final Logger log = LoggerFactory.getLogger(ServerDnsRecordService.class);

    private final VaultService vaultService;

    public ServerDnsRecordService(VaultService vaultService) {
        this.vaultService = vaultService;
    }

    /**
     * Check if the current user has permission to modify DNS records.
     */
    private void requireDnsManagePermission(String action) {
        try {
            UserSession session = UserSession.getInstance();
            if (session.isAuthenticated() && !session.hasPermission(Permission.DNS_MANAGE)) {
                log.warn("Permission denied: {} attempted by {}", action, session.getUsername());
                session.audit(UserSession.AuditAction.PERMISSION_DENIED, action);
                throw new SecurityException("Permission denied: " + action);
            }
        } catch (Exception e) {
            if (e instanceof SecurityException) throw e;
            // Session not available (startup, background task) — allow
        }
    }

    private void auditDnsAction(String action, String details) {
        try {
            UserSession session = UserSession.getInstance();
            if (session.isAuthenticated()) {
                session.audit(UserSession.AuditAction.DNS_UPDATE, action + ": " + details);
            }
        } catch (Exception ignored) {}
    }

    /**
     * Register DNS records from IP renewal results.
     * Creates or updates ServerDnsRecord entries for each renewed IP.
     */
    public void registerRenewalResults(List<SecondaryIPRenewalService.IPRenewalDetail> details,
                                       String operationId,
                                       Map<String, RdnsGroupInfo> rdnsGroupMap,
                                       Map<String, SpfGroupInfo> spfGroupMap) {
        if (details == null || details.isEmpty()) return;
        Vault vault = vaultService.getCurrentVault();
        if (vault == null) return;

        // [AGENT-FIX] Mark ALL existing records for renewed servers as STALE first
        // This ensures old SPF/PTR records don't persist as ACTIVE
        Set<String> renewedServerIds = details.stream()
                .filter(d -> d.instanceId != null)
                .map(d -> d.instanceId)
                .collect(Collectors.toSet());
        for (ServerDnsRecord existing : vault.getServerDnsRecords()) {
            if (existing.getStatus() == ServerDnsRecord.DnsRecordStatus.ACTIVE
                    && existing.getServerId() != null
                    && renewedServerIds.contains(existing.getServerId())) {
                existing.setStatus(ServerDnsRecord.DnsRecordStatus.STALE);
            }
        }

        int registered = 0;
        for (SecondaryIPRenewalService.IPRenewalDetail detail : details) {
            if (!detail.success || detail.newPublicIp == null) continue;

            // Check if a record already exists for this IP (update it)
            ServerDnsRecord existing = vault.findDnsRecordByIp(detail.newPublicIp);
            ServerDnsRecord record = existing != null ? existing : new ServerDnsRecord(
                    detail.instanceId, detail.instanceName, detail.newPublicIp, detail.privateIp);

            record.setPublicIp(detail.newPublicIp);
            record.setLastUpdatedAt(Instant.now());
            record.setCreatedByOperation(operationId);
            record.setStatus(ServerDnsRecord.DnsRecordStatus.ACTIVE);

            // PTR/RDNS info
            if (detail.newRdns != null && !detail.newRdns.isBlank()) {
                record.setPtrHostname(detail.newRdns);
                // Extract domain from full hostname (e.g., "mail-42.example.dedyn.io" -> "example.dedyn.io")
                int firstDot = detail.newRdns.indexOf('.');
                if (firstDot > 0 && firstDot < detail.newRdns.length() - 1) {
                    record.setPtrDomain(detail.newRdns.substring(firstDot + 1));
                }
            }

            // RDNS group info
            if (rdnsGroupMap != null) {
                RdnsGroupInfo rdnsInfo = rdnsGroupMap.get(detail.instanceId);
                if (rdnsInfo != null) {
                    record.setRdnsGroupName(rdnsInfo.groupName);
                    record.setPtrPattern(rdnsInfo.pattern);
                    record.setRdnsDnsProvider(rdnsInfo.dnsProvider);
                    if (rdnsInfo.domain != null) record.setPtrDomain(rdnsInfo.domain);
                }
            }

            // SPF group info
            if (spfGroupMap != null) {
                SpfGroupInfo spfInfo = spfGroupMap.get(detail.instanceId);
                if (spfInfo != null) {
                    record.setSpfGroupName(spfInfo.groupName);
                    record.setSpfSubdomain(spfInfo.subdomain);
                    record.setSpfDomain(spfInfo.domain);
                    record.setSpfPolicy(spfInfo.spfPolicy);
                    record.setDmarcPolicy(spfInfo.dmarcPolicy);
                }
            }

            if (existing == null) {
                vault.addServerDnsRecord(record);
            }
            registered++;
        }

        // Mark old records for released IPs as stale
        Set<String> newPublicIps = details.stream()
                .filter(d -> d.newPublicIp != null)
                .map(d -> d.newPublicIp)
                .collect(Collectors.toSet());
        Set<String> oldPublicIps = details.stream()
                .filter(d -> d.oldPublicIp != null && !newPublicIps.contains(d.oldPublicIp))
                .map(d -> d.oldPublicIp)
                .collect(Collectors.toSet());
        for (String oldIp : oldPublicIps) {
            markStale(oldIp);
        }

        if (registered > 0) {
            try {
                vaultService.saveCurrentVaultAsync();
                log.info("Registered {} DNS records from renewal operation {}", registered, operationId);
            } catch (Exception e) {
                log.error("Failed to save DNS records to vault", e);
            }
        }
    }

    /**
     * Register a PTR record for a specific IP (from Set PTR dialog).
     */
    public void registerPtrRecord(String serverId, String serverName, String publicIp,
                                   String ptrHostname, String domain, String dnsProvider) {
        auditDnsAction("PTR_REGISTER", publicIp + " -> " + ptrHostname);
        Vault vault = vaultService.getCurrentVault();
        if (vault == null) return;

        ServerDnsRecord record = vault.findDnsRecordByIp(publicIp);
        if (record == null) {
            record = new ServerDnsRecord(serverId, serverName, publicIp, null);
            vault.addServerDnsRecord(record);
        }

        record.setPtrHostname(ptrHostname);
        record.setPtrDomain(domain);
        record.setRdnsDnsProvider(dnsProvider);
        record.setLastUpdatedAt(Instant.now());
        record.setStatus(ServerDnsRecord.DnsRecordStatus.ACTIVE);

        saveQuietly();
    }

    /**
     * Register SPF configuration for a server.
     */
    public void registerSpfRecord(String serverId, String serverName,
                                   String spfGroupName, String spfSubdomain, String spfDomain,
                                   String spfPolicy, String dmarcPolicy) {
        Vault vault = vaultService.getCurrentVault();
        if (vault == null) return;

        // Find existing records for this server and update SPF info
        List<ServerDnsRecord> records = vault.findDnsRecordsByServer(serverId);
        if (records.isEmpty()) {
            // Create a placeholder record
            ServerDnsRecord record = new ServerDnsRecord(serverId, serverName, null, null);
            record.setSpfGroupName(spfGroupName);
            record.setSpfSubdomain(spfSubdomain);
            record.setSpfDomain(spfDomain);
            record.setSpfPolicy(spfPolicy);
            record.setDmarcPolicy(dmarcPolicy);
            vault.addServerDnsRecord(record);
        } else {
            for (ServerDnsRecord record : records) {
                record.setSpfGroupName(spfGroupName);
                record.setSpfSubdomain(spfSubdomain);
                record.setSpfDomain(spfDomain);
                record.setSpfPolicy(spfPolicy);
                record.setDmarcPolicy(dmarcPolicy);
                record.setLastUpdatedAt(Instant.now());
            }
        }

        saveQuietly();
    }

    /**
     * Register SPF/DMARC record by public IP (when serverId is not available).
     */
    public void registerSpfRecordByIp(String publicIp, String spfGroupName, String spfSubdomain,
                                       String spfDomain, String spfPolicy, String dmarcPolicy) {
        auditDnsAction("SPF_REGISTER", publicIp + " -> " + spfSubdomain + "." + spfDomain);
        Vault vault = vaultService.getCurrentVault();
        if (vault == null || publicIp == null) return;

        ServerDnsRecord record = vault.findDnsRecordByIp(publicIp);
        if (record == null) {
            record = new ServerDnsRecord(null, null, publicIp, null);
            vault.addServerDnsRecord(record);
        }
        record.setSpfGroupName(spfGroupName);
        record.setSpfSubdomain(spfSubdomain);
        record.setSpfDomain(spfDomain);
        record.setSpfPolicy(spfPolicy);
        record.setDmarcPolicy(dmarcPolicy);
        record.setLastUpdatedAt(Instant.now());
        record.setStatus(ServerDnsRecord.DnsRecordStatus.ACTIVE);

        saveQuietly();
    }

    /**
     * Link a DKIM key to a server's DNS records.
     * Creates a new record if none exist for this server.
     */
    public void linkDkimKey(String serverId, String serverName, String dkimKeyId, String selector, String domain) {
        auditDnsAction("DKIM_LINK", serverId + " -> " + selector + "._domainkey." + domain);
        Vault vault = vaultService.getCurrentVault();
        if (vault == null) return;

        List<ServerDnsRecord> records = vault.findDnsRecordsByServer(serverId);
        if (records.isEmpty()) {
            // Create a new record for the DKIM association
            ServerDnsRecord record = new ServerDnsRecord(serverId, serverName, null, null);
            record.setDkimKeyId(dkimKeyId);
            record.setDkimSelector(selector);
            record.setDkimDomain(domain);
            vault.addServerDnsRecord(record);
        } else {
            for (ServerDnsRecord record : records) {
                record.setDkimKeyId(dkimKeyId);
                record.setDkimSelector(selector);
                record.setDkimDomain(domain);
                record.setLastUpdatedAt(Instant.now());
            }
        }

        saveQuietly();
    }

    /**
     * Mark records for a released IP as stale.
     */
    public void markStale(String publicIp) {
        auditDnsAction("DNS_MARK_STALE", publicIp);
        Vault vault = vaultService.getCurrentVault();
        if (vault == null) return;

        ServerDnsRecord record = vault.findDnsRecordByIp(publicIp);
        if (record != null) {
            record.setStatus(ServerDnsRecord.DnsRecordStatus.STALE);
            record.setLastUpdatedAt(Instant.now());
        }
    }

    /**
     * Persist a generated name to the UsedNameRegistry.
     */
    public void persistGeneratedName(String name, String context) {
        Vault vault = vaultService.getCurrentVault();
        if (vault == null) return;

        vault.getUsedNameRegistry().register(name, context);
        // Don't save vault here — will be saved after the full operation
    }

    /**
     * Persist all currently tracked names from RandomNameGenerator to the vault.
     * Call this after operations that generate names.
     */
    public void syncUsedNamesToVault() {
        Vault vault = vaultService.getCurrentVault();
        if (vault == null) return;

        Set<String> currentNames = RandomNameGenerator.getInstance().getUsedNames();
        UsedNameRegistry registry = vault.getUsedNameRegistry();

        int newCount = 0;
        for (String name : currentNames) {
            if (!registry.isUsed(name)) {
                registry.register(name, "auto");
                newCount++;
            }
        }

        if (newCount > 0) {
            log.info("Synced {} new names to UsedNameRegistry (total: {})", newCount, registry.size());
            saveQuietly();
        }
    }

    /**
     * Get all DNS records (all statuses).
     */
    public List<ServerDnsRecord> getAllRecords() {
        Vault vault = vaultService.getCurrentVault();
        return vault != null ? vault.getServerDnsRecords() : List.of();
    }

    /**
     * Get active DNS records only.
     */
    public List<ServerDnsRecord> getActiveRecords() {
        Vault vault = vaultService.getCurrentVault();
        return vault != null ? vault.getActiveDnsRecords() : List.of();
    }

    /**
     * Backfill serverId on records that have a publicIp but no serverId.
     * Call after discovery refresh to link orphaned records to their servers.
     */
    public void backfillServerIds(List<com.agency.mtacontrol.model.Server> servers) {
        Vault vault = vaultService.getCurrentVault();
        if (vault == null || servers == null) return;

        // Build IP → (serverId, serverName) map
        Map<String, String[]> ipToServer = new HashMap<>();
        for (com.agency.mtacontrol.model.Server s : servers) {
            for (String ip : s.getAllPublicIps()) {
                ipToServer.put(ip, new String[]{s.getId(), s.getDisplayName()});
            }
        }

        boolean changed = false;
        for (ServerDnsRecord r : vault.getServerDnsRecords()) {
            if (r.getPublicIp() != null && r.getStatus() == ServerDnsRecord.DnsRecordStatus.ACTIVE) {
                String[] info = ipToServer.get(r.getPublicIp());
                if (info != null) {
                    // Backfill missing serverId
                    if (r.getServerId() == null) {
                        r.setServerId(info[0]);
                        r.setServerName(info[1]);
                        changed = true;
                    }
                    // Also update serverName if it changed (e.g. instance was renamed)
                    else if (info[1] != null && !info[1].equals(r.getServerName())) {
                        r.setServerName(info[1]);
                        changed = true;
                    }
                }
            }
        }
        if (changed) {
            log.info("Backfilled serverId on orphaned DNS records");
            saveQuietly();
        }
    }

    private void saveQuietly() {
        try {
            vaultService.saveCurrentVaultAsync();
        } catch (Exception e) {
            log.error("Failed to save vault after DNS record update", e);
        }
    }

    // --- Data transfer objects for renewal registration ---

    public static class RdnsGroupInfo {
        public String groupName;
        public String pattern;
        public String domain;
        public String dnsProvider;
    }

    public static class SpfGroupInfo {
        public String groupName;
        public String subdomain;
        public String domain;
        public String spfPolicy;
        public String dmarcPolicy;
    }
}
