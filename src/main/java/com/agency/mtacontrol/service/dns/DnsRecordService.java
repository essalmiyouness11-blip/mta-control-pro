package com.agency.mtacontrol.service.dns;

import com.agency.mtacontrol.model.Credentials;
import com.agency.mtacontrol.model.Vault;
import com.agency.mtacontrol.security.VaultService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Core DNS record management service that mediates between the UI and all 4 DNS providers.
 * Handles provider discovery, record normalization, CRUD operations, audit logging,
 * and zone file import/export.
 */
public class DnsRecordService {

    private static final Logger log = LoggerFactory.getLogger(DnsRecordService.class);

    private final VaultService vaultService;
    private final DnsAuditService auditService;

    // ==================== Inner Classes ====================

    /**
     * Describes a configured DNS provider discovered from vault credentials.
     */
    public static class ProviderInfo {
        public String providerName;
        public String credentialLabel;
        public String domain;
        public Set<DnsProviderCapability> capabilities;

        @Override
        public String toString() {
            return providerName + " - " + domain;
        }
    }

    /**
     * Result of a single DNS operation (create, update, delete).
     */
    public static class OperationResult {
        public boolean success;
        public String message;
        public String errorDetail;

        public static OperationResult ok(String message) {
            OperationResult r = new OperationResult();
            r.success = true;
            r.message = message;
            return r;
        }

        public static OperationResult fail(String message, String errorDetail) {
            OperationResult r = new OperationResult();
            r.success = false;
            r.message = message;
            r.errorDetail = errorDetail;
            return r;
        }
    }

    /**
     * Aggregated result of a bulk operation across multiple records.
     */
    public static class BulkOperationResult {
        public int totalRequested;
        public int successCount;
        public int failedCount;
        public List<OperationResult> individualResults = new ArrayList<>();
    }

    // ==================== Constructor ====================

    public DnsRecordService(VaultService vaultService, DnsAuditService auditService) {
        this.vaultService = vaultService;
        this.auditService = auditService;
    }

    // ==================== DNS Domain ACL ====================

    /**
     * True if the currently-logged-in user may manage the given DNS zone.
     * Admin / super-admin always true. Non-admins must have the zone in
     * their {@code allowedDnsDomains} set (null / empty = no access).
     *
     * <p>When no session is active (e.g. unit tests or admin tooling before
     * login), returns true — call sites that need a hard requirement should
     * enforce authentication upstream.
     */
    private boolean currentUserCanAccessDomain(String domain) {
        if (domain == null || domain.isBlank()) return true;
        try {
            com.agency.mtacontrol.security.UserSession s =
                    com.agency.mtacontrol.security.UserSession.getInstance();
            if (!s.isAuthenticated()) return true;
            com.agency.mtacontrol.security.UserLicense lic = s.getCurrentLicense();
            if (lic == null) return true;
            return lic.canAccessDnsDomain(domain);
        } catch (Exception e) {
            log.debug("DNS ACL check failed (fail-open to keep app usable): {}", e.getMessage());
            return true;
        }
    }

    /**
     * Shared guard for CRUD entry points. Returns a failed OperationResult
     * if the current user is not allowed to touch this domain, else null.
     */
    private OperationResult denyIfNoDomainAccess(ProviderInfo providerInfo) {
        String domain = providerInfo != null ? providerInfo.domain : null;
        if (!currentUserCanAccessDomain(domain)) {
            String user = safeCurrentUsername();
            log.warn("DNS ACL deny: user '{}' has no access to zone '{}'", user, domain);
            return OperationResult.fail(
                    "Access denied for DNS zone '" + domain + "'",
                    "Your account is not authorized to manage this DNS zone. Ask an admin.");
        }
        return null;
    }

    private String safeCurrentUsername() {
        try {
            return com.agency.mtacontrol.security.UserSession.getInstance().getUsername();
        } catch (Exception e) {
            return "unknown";
        }
    }

    // ==================== 1. Provider Discovery ====================

    /**
     * Scan vault credentials and return a ProviderInfo for each DNS-capable credential.
     * <p>
     * CloudflareCredentials  -> providerName="Cloudflare", domain=zoneName
     * DesecCredentials       -> providerName="DeSec",      domain=getFullDomain logic
     * GodaddyCredentials     -> providerName="GoDaddy",    domain=cred.getDomain()
     * NamecheapCredentials   -> providerName="Namecheap",  domain=null (resolved later via listDomains)
     */
    public List<ProviderInfo> getConfiguredProviders() {
        List<ProviderInfo> providers = new ArrayList<>();

        Vault vault = vaultService.getCurrentVault();
        if (vault == null) {
            log.warn("No vault is currently open; cannot enumerate DNS providers");
            return providers;
        }

        // getVisibleCredentials() now exempts DNS provider creds from cloud-
        // account scope filtering at the source (see AccountScope); DNS zones
        // are gated by the DNS domain ACL below, not cloud scope.
        List<Credentials> visibleCreds = vault.getVisibleCredentials();
        for (Credentials cred : visibleCreds) {
            if (cred instanceof Credentials.CloudflareCredentials cf) {
                ProviderInfo info = new ProviderInfo();
                info.providerName = "Cloudflare";
                info.credentialLabel = cf.getLabel();
                info.domain = cf.getZoneName();
                info.capabilities = DnsProviderCapability.forProvider("Cloudflare");
                providers.add(info);
                log.debug("Discovered Cloudflare provider: {} (zone={})", cf.getLabel(), cf.getZoneName());

            } else if (cred instanceof Credentials.DesecCredentials desec) {
                ProviderInfo info = new ProviderInfo();
                info.providerName = "DeSec";
                info.credentialLabel = desec.getLabel();
                // Apply the same dedyn.io logic as DesecDnsService.getFullDomain()
                String domain = desec.getDomain();
                if (domain != null && !domain.contains(".")) {
                    domain = domain + ".dedyn.io";
                }
                info.domain = domain;
                info.capabilities = DnsProviderCapability.forProvider("DeSec");
                providers.add(info);
                log.debug("Discovered DeSec provider: {} (domain={})", desec.getLabel(), info.domain);

            } else if (cred instanceof Credentials.GodaddyCredentials gd) {
                ProviderInfo info = new ProviderInfo();
                info.providerName = "GoDaddy";
                info.credentialLabel = gd.getLabel();
                info.domain = gd.getDomain();
                info.capabilities = DnsProviderCapability.forProvider("GoDaddy");
                providers.add(info);
                log.debug("Discovered GoDaddy provider: {} (domain={})", gd.getLabel(), gd.getDomain());

            } else if (cred instanceof Credentials.NamecheapCredentials nc) {
                ProviderInfo info = new ProviderInfo();
                info.providerName = "Namecheap";
                info.credentialLabel = nc.getLabel();
                info.domain = null; // Namecheap needs listDomains() to resolve
                info.capabilities = DnsProviderCapability.forProvider("Namecheap");
                providers.add(info);
                log.debug("Discovered Namecheap provider: {} (domain pending listDomains)", nc.getLabel());
            }
        }

        log.info("Found {} configured DNS providers", providers.size());
        return providers;
    }

    // ==================== 2. Provider Instantiation ====================

    /**
     * Create a live DnsProvider instance for the given ProviderInfo.
     * Matches the credential by providerName + credentialLabel against the vault.
     *
     * @return a ready-to-use DnsProvider, or null if the credential cannot be found
     */
    public DnsProvider createProviderInstance(ProviderInfo providerInfo) {
        Vault vault = vaultService.getCurrentVault();
        if (vault == null) {
            log.error("Cannot create provider instance: vault is not open");
            return null;
        }

        // getVisibleCredentials() now exempts DNS provider creds from cloud-
        // account scope filtering at the source (see AccountScope); DNS zones
        // are gated by the DNS domain ACL below, not cloud scope.
        List<Credentials> visibleCreds = vault.getVisibleCredentials();

        switch (providerInfo.providerName) {
            case "Cloudflare" -> {
                for (Credentials cred : visibleCreds) {
                    if (cred instanceof Credentials.CloudflareCredentials cf
                            && matchesLabel(cf.getLabel(), providerInfo.credentialLabel)) {
                        log.debug("Creating CloudflareDnsService for label={}", cf.getLabel());
                        return new CloudflareDnsService(cf);
                    }
                }
            }
            case "DeSec" -> {
                for (Credentials cred : visibleCreds) {
                    if (cred instanceof Credentials.DesecCredentials desec
                            && matchesLabel(desec.getLabel(), providerInfo.credentialLabel)) {
                        log.debug("Creating DesecDnsService for label={}", desec.getLabel());
                        return new DesecDnsService(desec);
                    }
                }
            }
            case "GoDaddy" -> {
                for (Credentials cred : visibleCreds) {
                    if (cred instanceof Credentials.GodaddyCredentials gd
                            && matchesLabel(gd.getLabel(), providerInfo.credentialLabel)) {
                        String domain = providerInfo.domain != null ? providerInfo.domain : gd.getDomain();
                        log.debug("Creating GodaddyDnsService for label={}, domain={}", gd.getLabel(), domain);
                        return new GodaddyDnsService(gd, domain);
                    }
                }
            }
            case "Namecheap" -> {
                for (Credentials cred : visibleCreds) {
                    if (cred instanceof Credentials.NamecheapCredentials nc
                            && matchesLabel(nc.getLabel(), providerInfo.credentialLabel)) {
                        String domain = providerInfo.domain; // may be null if not yet resolved
                        log.debug("Creating NamecheapDnsService for label={}, domain={}", nc.getLabel(), domain);
                        return new NamecheapDnsService(nc, domain);
                    }
                }
            }
            default -> log.warn("Unknown provider name: {}", providerInfo.providerName);
        }

        log.error("Could not find matching credential for provider={}, label={}",
                providerInfo.providerName, providerInfo.credentialLabel);
        return null;
    }

    // ==================== 3. List Records ====================

    /**
     * Asynchronously list all DNS records for a provider, normalized to UnifiedDnsRecord.
     */
    public CompletableFuture<List<UnifiedDnsRecord>> listRecords(ProviderInfo providerInfo) {
        return CompletableFuture.supplyAsync(() -> {
            // ACL: read is also gated — operators without this zone shouldn't
            // even see the current records, which would leak structure.
            if (!currentUserCanAccessDomain(providerInfo != null ? providerInfo.domain : null)) {
                log.warn("DNS ACL deny on listRecords: user '{}' → zone '{}'",
                        safeCurrentUsername(), providerInfo != null ? providerInfo.domain : "?");
                return List.<UnifiedDnsRecord>of();
            }
            try {
                DnsProvider provider = createProviderInstance(providerInfo);
                if (provider == null) {
                    log.error("Failed to create provider instance for {}", providerInfo);
                    return List.<UnifiedDnsRecord>of();
                }

                String domain = providerInfo.domain != null ? providerInfo.domain : provider.getDomain();
                Set<DnsProviderCapability> caps = providerInfo.capabilities;

                return switch (providerInfo.providerName) {
                    case "Cloudflare" -> normalizeCloudflareRecords(
                            ((CloudflareDnsService) provider).getAllRecords(), domain, caps);
                    case "DeSec" -> normalizeDesecRecords(
                            ((DesecDnsService) provider).getAllRecords(), domain, caps);
                    case "GoDaddy" -> normalizeGodaddyRecords(
                            ((GodaddyDnsService) provider).getAllRecords(), domain, caps);
                    case "Namecheap" -> normalizeNamecheapRecords(
                            ((NamecheapDnsService) provider).getAllHostRecords(), domain, caps);
                    default -> {
                        log.warn("Unknown provider for listing: {}", providerInfo.providerName);
                        yield List.<UnifiedDnsRecord>of();
                    }
                };

            } catch (Exception e) {
                log.error("Failed to list records for {}: {}", providerInfo, e.getMessage(), e);
                return List.<UnifiedDnsRecord>of();
            }
        });
    }

    // ==================== 4. Create Record ====================

    /**
     * Asynchronously create a new DNS record via the appropriate provider.
     * Validates the record, checks capabilities, and logs the operation.
     */
    public CompletableFuture<OperationResult> createRecord(ProviderInfo providerInfo, UnifiedDnsRecord record) {
        return CompletableFuture.supplyAsync(() -> {
            OperationResult denied = denyIfNoDomainAccess(providerInfo);
            if (denied != null) return denied;
            // Validate
            String validationError = DnsRecordValidator.validate(record);
            if (validationError != null) {
                log.warn("Validation failed for create on {}: {}", providerInfo, validationError);
                return OperationResult.fail("Validation failed", validationError);
            }

            // Check capabilities
            if (!providerInfo.capabilities.contains(DnsProviderCapability.CREATE_RECORD)) {
                return OperationResult.fail("Provider does not support creating records", null);
            }
            if (!DnsProviderCapability.supportsType(providerInfo.capabilities, record.getType())) {
                return OperationResult.fail("Provider does not support " + record.getType() + " records", null);
            }

            try {
                DnsProvider provider = createProviderInstance(providerInfo);
                if (provider == null) {
                    return OperationResult.fail("Failed to create provider instance", null);
                }

                String domain = providerInfo.domain != null ? providerInfo.domain : provider.getDomain();

                // Build the FQDN for the create call
                String fqdn = buildFqdn(record.getHostname(), domain);
                String value = buildProviderValue(record);

                provider.createRecord(record.getType().name(), fqdn, value, record.getTtl());

                // Audit log
                auditChange(domain, record, DnsAuditService.DnsOperation.CREATE,
                        null, record.getDisplayValue(), providerInfo.providerName, true, null);

                log.info("Created {} record {} on {} via {}",
                        record.getType(), fqdn, domain, providerInfo.providerName);
                return OperationResult.ok("Record created successfully");

            } catch (Exception e) {
                String domain = providerInfo.domain;
                auditChange(domain, record, DnsAuditService.DnsOperation.CREATE,
                        null, record.getDisplayValue(), providerInfo.providerName, false, e.getMessage());

                log.error("Failed to create record on {}: {}", providerInfo, e.getMessage(), e);
                return OperationResult.fail("Failed to create record", e.getMessage());
            }
        });
    }

    // ==================== 5. Update Record ====================

    /**
     * Asynchronously update an existing DNS record, capturing old/new values in the audit log.
     */
    public CompletableFuture<OperationResult> updateRecord(ProviderInfo providerInfo,
                                                            UnifiedDnsRecord oldRecord,
                                                            UnifiedDnsRecord newRecord) {
        return CompletableFuture.supplyAsync(() -> {
            OperationResult denied = denyIfNoDomainAccess(providerInfo);
            if (denied != null) return denied;
            // Validate new record
            String validationError = DnsRecordValidator.validate(newRecord);
            if (validationError != null) {
                log.warn("Validation failed for update on {}: {}", providerInfo, validationError);
                return OperationResult.fail("Validation failed", validationError);
            }

            // Check capabilities
            if (!providerInfo.capabilities.contains(DnsProviderCapability.UPDATE_RECORD)) {
                return OperationResult.fail("Provider does not support updating records", null);
            }
            if (!DnsProviderCapability.supportsType(providerInfo.capabilities, newRecord.getType())) {
                return OperationResult.fail("Provider does not support " + newRecord.getType() + " records", null);
            }

            try {
                DnsProvider provider = createProviderInstance(providerInfo);
                if (provider == null) {
                    return OperationResult.fail("Failed to create provider instance", null);
                }

                String domain = providerInfo.domain != null ? providerInfo.domain : provider.getDomain();
                String fqdn = buildFqdn(newRecord.getHostname(), domain);
                String value = buildProviderValue(newRecord);

                provider.updateRecord(oldRecord.getId(), newRecord.getType().name(), fqdn, value, newRecord.getTtl());

                // Audit log with old and new values
                String oldValue = oldRecord.getDisplayValue();
                String newValue = newRecord.getDisplayValue();
                auditChange(domain, newRecord, DnsAuditService.DnsOperation.UPDATE,
                        oldValue, newValue, providerInfo.providerName, true, null);

                log.info("Updated {} record {} on {} via {}",
                        newRecord.getType(), fqdn, domain, providerInfo.providerName);
                return OperationResult.ok("Record updated successfully");

            } catch (Exception e) {
                String domain = providerInfo.domain;
                auditChange(domain, newRecord, DnsAuditService.DnsOperation.UPDATE,
                        oldRecord.getDisplayValue(), newRecord.getDisplayValue(),
                        providerInfo.providerName, false, e.getMessage());

                log.error("Failed to update record on {}: {}", providerInfo, e.getMessage(), e);
                return OperationResult.fail("Failed to update record", e.getMessage());
            }
        });
    }

    // ==================== 6. Delete Record ====================

    /**
     * Asynchronously delete a single DNS record.
     */
    public CompletableFuture<OperationResult> deleteRecord(ProviderInfo providerInfo, UnifiedDnsRecord record) {
        return CompletableFuture.supplyAsync(() -> {
            OperationResult denied = denyIfNoDomainAccess(providerInfo);
            if (denied != null) return denied;
            // Check capabilities
            if (!providerInfo.capabilities.contains(DnsProviderCapability.DELETE_RECORD)) {
                return OperationResult.fail("Provider does not support deleting records", null);
            }

            try {
                DnsProvider provider = createProviderInstance(providerInfo);
                if (provider == null) {
                    return OperationResult.fail("Failed to create provider instance", null);
                }

                String domain = providerInfo.domain != null ? providerInfo.domain : provider.getDomain();
                String fqdn = buildFqdn(record.getHostname(), domain);

                provider.deleteRecordByTypeAndName(record.getType().name(), fqdn);

                // Audit log
                auditChange(domain, record, DnsAuditService.DnsOperation.DELETE,
                        record.getDisplayValue(), null, providerInfo.providerName, true, null);

                log.info("Deleted {} record {} on {} via {}",
                        record.getType(), fqdn, domain, providerInfo.providerName);
                return OperationResult.ok("Record deleted successfully");

            } catch (Exception e) {
                String domain = providerInfo.domain;
                auditChange(domain, record, DnsAuditService.DnsOperation.DELETE,
                        record.getDisplayValue(), null, providerInfo.providerName, false, e.getMessage());

                log.error("Failed to delete record on {}: {}", providerInfo, e.getMessage(), e);
                return OperationResult.fail("Failed to delete record", e.getMessage());
            }
        });
    }

    // ==================== 7. Bulk Delete ====================

    /**
     * Sequentially delete multiple DNS records, tracking per-record results.
     */
    public CompletableFuture<BulkOperationResult> deleteRecords(ProviderInfo providerInfo,
                                                                 List<UnifiedDnsRecord> records) {
        return CompletableFuture.supplyAsync(() -> {
            BulkOperationResult bulk = new BulkOperationResult();
            bulk.totalRequested = records.size();

            for (UnifiedDnsRecord record : records) {
                try {
                    // Execute each delete synchronously within the async context
                    OperationResult result = deleteRecord(providerInfo, record).join();
                    bulk.individualResults.add(result);
                    if (result.success) {
                        bulk.successCount++;
                    } else {
                        bulk.failedCount++;
                    }
                } catch (Exception e) {
                    bulk.failedCount++;
                    bulk.individualResults.add(
                            OperationResult.fail("Delete failed for " + record.getName(), e.getMessage()));
                    log.error("Bulk delete error for record {}: {}", record.getName(), e.getMessage());
                }
            }

            log.info("Bulk delete completed: {}/{} succeeded for {}",
                    bulk.successCount, bulk.totalRequested, providerInfo);
            return bulk;
        });
    }

    // ==================== 8. Export Zone File ====================

    /**
     * Export a list of UnifiedDnsRecords as a BIND zone file.
     *
     * @param records the records to export
     * @param domain  the zone origin (e.g., "example.com")
     * @return BIND zone file content
     */
    public String exportAsZoneFile(List<UnifiedDnsRecord> records, String domain) {
        StringBuilder sb = new StringBuilder();

        // Zone file header
        sb.append("; Zone file for ").append(domain).append('\n');
        sb.append("; Exported by MTA Control Center\n");
        sb.append(";\n");
        sb.append("$ORIGIN ").append(domain).append(".\n");
        sb.append("$TTL 3600\n");
        sb.append(";\n");

        for (UnifiedDnsRecord record : records) {
            if (record.getType() == null) continue;

            String name = record.getHostname();
            if (name == null || name.isEmpty() || "@".equals(name)) {
                name = "@";
            }

            int ttl = record.getTtl();
            String type = record.getType().name();

            switch (record.getType()) {
                case MX -> {
                    int priority = record.getPriority() != null ? record.getPriority() : 10;
                    for (String val : record.getValues()) {
                        sb.append(padRight(name, 24))
                                .append(padRight(String.valueOf(ttl), 8))
                                .append("IN  ")
                                .append(padRight(type, 8))
                                .append(priority).append(' ').append(ensureTrailingDot(val))
                                .append('\n');
                    }
                }
                case SRV -> {
                    int priority = record.getPriority() != null ? record.getPriority() : 0;
                    int weight = record.getWeight() != null ? record.getWeight() : 0;
                    int port = record.getPort() != null ? record.getPort() : 0;
                    for (String val : record.getValues()) {
                        sb.append(padRight(name, 24))
                                .append(padRight(String.valueOf(ttl), 8))
                                .append("IN  ")
                                .append(padRight(type, 8))
                                .append(priority).append(' ')
                                .append(weight).append(' ')
                                .append(port).append(' ')
                                .append(ensureTrailingDot(val))
                                .append('\n');
                    }
                }
                case TXT -> {
                    for (String val : record.getValues()) {
                        String escaped = val.contains("\"") ? val : "\"" + val + "\"";
                        sb.append(padRight(name, 24))
                                .append(padRight(String.valueOf(ttl), 8))
                                .append("IN  ")
                                .append(padRight(type, 8))
                                .append(escaped)
                                .append('\n');
                    }
                }
                case CNAME, NS, PTR -> {
                    for (String val : record.getValues()) {
                        sb.append(padRight(name, 24))
                                .append(padRight(String.valueOf(ttl), 8))
                                .append("IN  ")
                                .append(padRight(type, 8))
                                .append(ensureTrailingDot(val))
                                .append('\n');
                    }
                }
                default -> {
                    // A, AAAA, CAA, SOA, and other types
                    for (String val : record.getValues()) {
                        sb.append(padRight(name, 24))
                                .append(padRight(String.valueOf(ttl), 8))
                                .append("IN  ")
                                .append(padRight(type, 8))
                                .append(val)
                                .append('\n');
                    }
                }
            }
        }

        return sb.toString();
    }

    // ==================== 9. Parse Zone File ====================

    /**
     * Parse a BIND zone file into a list of UnifiedDnsRecords.
     * Handles common record types: A, AAAA, TXT, MX, CNAME, NS, SRV, CAA, PTR.
     *
     * @param content the zone file content
     * @param domain  the zone domain (used for setting providerName/domain on records)
     * @return parsed records
     */
    public List<UnifiedDnsRecord> parseZoneFile(String content, String domain) {
        List<UnifiedDnsRecord> records = new ArrayList<>();
        if (content == null || content.isBlank()) {
            return records;
        }

        int defaultTtl = 3600;
        String lastOwner = "@";

        // Pattern: optional-owner  optional-ttl  optional-class  type  rdata
        // We handle lines like:
        //   @       3600  IN  A  1.2.3.4
        //   mail    IN  MX  10 mail.example.com.
        //                   A   1.2.3.4
        Pattern linePattern = Pattern.compile(
                "^(\\S+)?\\s+(?:(\\d+)\\s+)?(?:IN\\s+)?(A|AAAA|TXT|MX|CNAME|NS|SRV|CAA|PTR|SOA)\\s+(.+)$",
                Pattern.CASE_INSENSITIVE
        );

        for (String rawLine : content.split("\\r?\\n")) {
            String line = rawLine.trim();

            // Skip empty lines and comments
            if (line.isEmpty() || line.startsWith(";")) continue;

            // Handle $TTL directive
            if (line.startsWith("$TTL")) {
                String ttlVal = line.substring(4).trim();
                try {
                    defaultTtl = Integer.parseInt(ttlVal);
                } catch (NumberFormatException e) {
                    log.debug("Could not parse $TTL value: {}", ttlVal);
                }
                continue;
            }

            // Skip $ORIGIN and other directives
            if (line.startsWith("$")) continue;

            Matcher m = linePattern.matcher(line);
            if (!m.matches()) {
                log.debug("Skipping unparseable zone file line: {}", line);
                continue;
            }

            String owner = m.group(1);
            String ttlStr = m.group(2);
            String type = m.group(3).toUpperCase();
            String rdata = m.group(4).trim();

            // Owner defaults to previous owner if absent
            if (owner == null || owner.isEmpty()) {
                owner = lastOwner;
            } else {
                lastOwner = owner;
            }

            int ttl = ttlStr != null ? Integer.parseInt(ttlStr) : defaultTtl;
            String hostname = owner;

            // Strip trailing dot and domain suffix to get hostname
            if (hostname.endsWith(".")) {
                hostname = hostname.substring(0, hostname.length() - 1);
            }
            if (domain != null && hostname.endsWith("." + domain)) {
                hostname = hostname.substring(0, hostname.length() - domain.length() - 1);
            }
            if (domain != null && hostname.equals(domain)) {
                hostname = "@";
            }

            UnifiedDnsRecord record = new UnifiedDnsRecord();
            record.setType(UnifiedDnsRecord.RecordType.fromString(type));
            record.setHostname(hostname);
            record.setDomain(domain);
            record.setTtl(ttl);
            record.setName(buildFqdn(hostname, domain));

            switch (type) {
                case "MX" -> {
                    // rdata = "priority target"
                    String[] parts = rdata.split("\\s+", 2);
                    if (parts.length == 2) {
                        try {
                            record.setPriority(Integer.parseInt(parts[0]));
                        } catch (NumberFormatException e) {
                            record.setPriority(10);
                        }
                        record.setValues(List.of(stripTrailingDot(parts[1])));
                    } else {
                        record.setValues(List.of(stripTrailingDot(rdata)));
                    }
                }
                case "SRV" -> {
                    // rdata = "priority weight port target"
                    String[] parts = rdata.split("\\s+", 4);
                    if (parts.length == 4) {
                        try {
                            record.setPriority(Integer.parseInt(parts[0]));
                            record.setWeight(Integer.parseInt(parts[1]));
                            record.setPort(Integer.parseInt(parts[2]));
                        } catch (NumberFormatException e) {
                            log.debug("Could not parse SRV fields from: {}", rdata);
                        }
                        record.setValues(List.of(stripTrailingDot(parts[3])));
                    } else {
                        record.setValues(List.of(rdata));
                    }
                }
                case "TXT" -> {
                    // Strip surrounding quotes if present
                    String val = rdata;
                    if (val.startsWith("\"") && val.endsWith("\"") && val.length() >= 2) {
                        val = val.substring(1, val.length() - 1);
                    }
                    record.setValues(List.of(val));
                }
                case "CNAME", "NS", "PTR" -> {
                    record.setValues(List.of(stripTrailingDot(rdata)));
                }
                default -> {
                    // A, AAAA, CAA, SOA
                    record.setValues(List.of(rdata));
                }
            }

            records.add(record);
        }

        log.info("Parsed {} records from zone file for domain {}", records.size(), domain);
        return records;
    }

    // ==================== Normalization: Cloudflare ====================

    private List<UnifiedDnsRecord> normalizeCloudflareRecords(List<CloudflareDnsService.DnsRecord> records,
                                                               String domain,
                                                               Set<DnsProviderCapability> caps) {
        List<UnifiedDnsRecord> result = new ArrayList<>();
        for (CloudflareDnsService.DnsRecord rec : records) {
            UnifiedDnsRecord unified = new UnifiedDnsRecord();
            unified.setId(rec.id);
            unified.setProviderName("Cloudflare");
            unified.setDomain(domain);

            UnifiedDnsRecord.RecordType recType = UnifiedDnsRecord.RecordType.fromString(rec.type);
            unified.setType(recType);

            // name is already FQDN in Cloudflare (e.g., "mail.example.com")
            unified.setName(rec.name);

            // Extract subdomain hostname
            if (domain != null && rec.name != null && rec.name.endsWith("." + domain)) {
                unified.setHostname(rec.name.substring(0, rec.name.length() - domain.length() - 1));
            } else if (domain != null && rec.name != null && rec.name.equals(domain)) {
                unified.setHostname("@");
            } else {
                unified.setHostname(rec.name);
            }

            unified.setTtl(rec.ttl);
            unified.setProxied(rec.proxied);

            // Parse content based on type
            if (recType == UnifiedDnsRecord.RecordType.MX && rec.content != null) {
                // Cloudflare MX content: "priority target"  e.g., "10 mail.example.com"
                String[] parts = rec.content.split("\\s+", 2);
                if (parts.length == 2) {
                    try {
                        unified.setPriority(Integer.parseInt(parts[0]));
                    } catch (NumberFormatException e) {
                        unified.setPriority(10);
                    }
                    unified.setValues(List.of(parts[1]));
                } else {
                    unified.setValues(List.of(rec.content));
                }
            } else if (recType == UnifiedDnsRecord.RecordType.SRV && rec.content != null) {
                // Cloudflare SRV content: "priority weight port target"
                String[] parts = rec.content.split("\\s+", 4);
                if (parts.length == 4) {
                    try {
                        unified.setPriority(Integer.parseInt(parts[0]));
                        unified.setWeight(Integer.parseInt(parts[1]));
                        unified.setPort(Integer.parseInt(parts[2]));
                    } catch (NumberFormatException e) {
                        log.debug("Could not parse SRV fields from Cloudflare content: {}", rec.content);
                    }
                    unified.setValues(List.of(parts[3]));
                } else {
                    unified.setValues(List.of(rec.content));
                }
            } else {
                unified.setValues(rec.content != null ? List.of(rec.content) : List.of());
            }

            applyEditability(unified, caps);
            result.add(unified);
        }
        return result;
    }

    // ==================== Normalization: DeSec ====================

    private List<UnifiedDnsRecord> normalizeDesecRecords(List<DesecDnsService.DnsRecord> records,
                                                          String domain,
                                                          Set<DnsProviderCapability> caps) {
        List<UnifiedDnsRecord> result = new ArrayList<>();
        for (DesecDnsService.DnsRecord rec : records) {
            UnifiedDnsRecord unified = new UnifiedDnsRecord();

            // Synthesized ID: subname:type
            String subname = rec.subname != null ? rec.subname : "";
            unified.setId(subname + ":" + rec.type);
            unified.setProviderName("DeSec");
            unified.setDomain(domain);

            UnifiedDnsRecord.RecordType recType = UnifiedDnsRecord.RecordType.fromString(rec.type);
            unified.setType(recType);

            // Hostname: empty subname means apex (@)
            unified.setHostname(subname.isEmpty() ? "@" : subname);

            // FQDN: subname.domain or just domain for apex
            if (subname.isEmpty()) {
                unified.setName(domain);
            } else {
                unified.setName(subname + "." + domain);
            }

            unified.setTtl(rec.ttl);

            // DeSec records is a List<String> (one per value in the RRset)
            List<String> values = new ArrayList<>();
            if (rec.records != null) {
                for (String val : rec.records) {
                    // Strip outer quotes if present (DeSec TXT records are stored quoted)
                    String cleaned = val;
                    if (cleaned.startsWith("\"") && cleaned.endsWith("\"") && cleaned.length() >= 2) {
                        cleaned = cleaned.substring(1, cleaned.length() - 1);
                    }
                    values.add(cleaned);
                }
            }

            // For MX/SRV, parse priority/weight/port from each value string
            if (recType == UnifiedDnsRecord.RecordType.MX && !values.isEmpty()) {
                // Each MX value: "priority target"
                String first = values.get(0);
                String[] parts = first.split("\\s+", 2);
                if (parts.length == 2) {
                    try {
                        unified.setPriority(Integer.parseInt(parts[0]));
                    } catch (NumberFormatException e) {
                        unified.setPriority(10);
                    }
                    // Replace parsed values with just the targets
                    List<String> targets = new ArrayList<>();
                    for (String v : values) {
                        String[] vParts = v.split("\\s+", 2);
                        targets.add(vParts.length == 2 ? vParts[1] : v);
                    }
                    unified.setValues(targets);
                } else {
                    unified.setValues(values);
                }
            } else if (recType == UnifiedDnsRecord.RecordType.SRV && !values.isEmpty()) {
                // Each SRV value: "priority weight port target"
                String first = values.get(0);
                String[] parts = first.split("\\s+", 4);
                if (parts.length == 4) {
                    try {
                        unified.setPriority(Integer.parseInt(parts[0]));
                        unified.setWeight(Integer.parseInt(parts[1]));
                        unified.setPort(Integer.parseInt(parts[2]));
                    } catch (NumberFormatException e) {
                        log.debug("Could not parse SRV fields from DeSec value: {}", first);
                    }
                    List<String> targets = new ArrayList<>();
                    for (String v : values) {
                        String[] vParts = v.split("\\s+", 4);
                        targets.add(vParts.length == 4 ? vParts[3] : v);
                    }
                    unified.setValues(targets);
                } else {
                    unified.setValues(values);
                }
            } else {
                unified.setValues(values);
            }

            applyEditability(unified, caps);
            result.add(unified);
        }
        return result;
    }

    // ==================== Normalization: GoDaddy ====================

    private List<UnifiedDnsRecord> normalizeGodaddyRecords(List<GodaddyDnsService.DnsRecord> records,
                                                            String domain,
                                                            Set<DnsProviderCapability> caps) {
        List<UnifiedDnsRecord> result = new ArrayList<>();
        for (GodaddyDnsService.DnsRecord rec : records) {
            UnifiedDnsRecord unified = new UnifiedDnsRecord();

            // Synthesized ID: type:name
            unified.setId(rec.type + ":" + rec.name);
            unified.setProviderName("GoDaddy");
            unified.setDomain(domain);

            UnifiedDnsRecord.RecordType recType = UnifiedDnsRecord.RecordType.fromString(rec.type);
            unified.setType(recType);

            // Hostname: "@" for apex, otherwise the subdomain part
            unified.setHostname(rec.name);

            // FQDN
            if ("@".equals(rec.name)) {
                unified.setName(domain);
            } else {
                unified.setName(rec.name + "." + domain);
            }

            unified.setValues(rec.data != null ? List.of(rec.data) : List.of());
            unified.setTtl(rec.ttl);

            applyEditability(unified, caps);
            result.add(unified);
        }
        return result;
    }

    // ==================== Normalization: Namecheap ====================

    private List<UnifiedDnsRecord> normalizeNamecheapRecords(List<NamecheapDnsService.HostRecord> records,
                                                              String domain,
                                                              Set<DnsProviderCapability> caps) {
        List<UnifiedDnsRecord> result = new ArrayList<>();
        for (NamecheapDnsService.HostRecord rec : records) {
            UnifiedDnsRecord unified = new UnifiedDnsRecord();

            // Synthesized ID: type:name
            unified.setId(rec.type + ":" + rec.name);
            unified.setProviderName("Namecheap");
            unified.setDomain(domain);

            UnifiedDnsRecord.RecordType recType = UnifiedDnsRecord.RecordType.fromString(rec.type);
            unified.setType(recType);

            // Hostname: "@" for apex
            unified.setHostname(rec.name);

            // FQDN
            if ("@".equals(rec.name)) {
                unified.setName(domain);
            } else {
                unified.setName(rec.name + "." + domain);
            }

            unified.setValues(rec.address != null ? List.of(rec.address) : List.of());
            unified.setTtl(rec.ttl);

            // MX priority from mxPref
            if (rec.mxPref != null && !rec.mxPref.isEmpty()) {
                try {
                    unified.setPriority(Integer.parseInt(rec.mxPref));
                } catch (NumberFormatException e) {
                    log.debug("Could not parse MXPref '{}' for Namecheap record {}", rec.mxPref, rec.name);
                }
            }

            applyEditability(unified, caps);
            result.add(unified);
        }
        return result;
    }

    // ==================== Editability / Deletability ====================

    /**
     * Set editable/deletable flags based on provider capabilities and record type.
     * SOA records are never editable or deletable.
     * NS records at the apex (@) are not deletable.
     */
    private void applyEditability(UnifiedDnsRecord record, Set<DnsProviderCapability> caps) {
        UnifiedDnsRecord.RecordType type = record.getType();

        // SOA is never editable or deletable
        if (type == UnifiedDnsRecord.RecordType.SOA) {
            record.setEditable(false);
            record.setDeletable(false);
            return;
        }

        boolean typeSupported = DnsProviderCapability.supportsType(caps, type);

        record.setEditable(caps.contains(DnsProviderCapability.UPDATE_RECORD) && typeSupported);
        record.setDeletable(caps.contains(DnsProviderCapability.DELETE_RECORD) && typeSupported);

        // NS records at apex are not deletable (they are the delegation records)
        if (type == UnifiedDnsRecord.RecordType.NS && "@".equals(record.getHostname())) {
            record.setDeletable(false);
        }
    }

    // ==================== Audit Logging ====================

    private void auditChange(String domain, UnifiedDnsRecord record,
                              DnsAuditService.DnsOperation operation,
                              String oldValue, String newValue,
                              String provider, boolean success, String errorMessage) {
        try {
            DnsAuditService.DnsChangeRequest req = new DnsAuditService.DnsChangeRequest();
            req.setDomain(domain);
            req.setRecordType(record.getType() != null ? record.getType().name() : "UNKNOWN");
            req.setRecordName(record.getHostname());
            req.setOperation(operation);
            req.setOldValue(oldValue);
            req.setNewValue(newValue);
            req.setProvider(provider);
            req.setUser("system");
            req.setSuccess(success);
            if (errorMessage != null) {
                req.setErrorMessage(errorMessage);
            }
            auditService.recordChange(req);
        } catch (Exception e) {
            log.error("Failed to record audit entry: {}", e.getMessage());
        }
    }

    // ==================== 10. Resolved Provider Discovery ====================

    /**
     * Resolve Namecheap domains for a given ProviderInfo by calling listDomains().
     * Returns one ProviderInfo per discovered domain.
     */
    public List<ProviderInfo> resolveNamecheapDomains(ProviderInfo namecheapProvider) {
        List<ProviderInfo> resolved = new ArrayList<>();
        try {
            DnsProvider provider = createProviderInstance(namecheapProvider);
            if (provider == null) {
                log.error("Could not create Namecheap provider instance for {}", namecheapProvider.credentialLabel);
                return resolved;
            }

            List<String> domains = provider.listDomains();
            for (String domain : domains) {
                ProviderInfo info = new ProviderInfo();
                info.providerName = namecheapProvider.providerName;
                info.credentialLabel = namecheapProvider.credentialLabel;
                info.domain = domain;
                info.capabilities = namecheapProvider.capabilities;
                resolved.add(info);
            }
            log.info("Resolved {} Namecheap domains for credential {}", resolved.size(), namecheapProvider.credentialLabel);
        } catch (Exception e) {
            log.error("Failed to resolve Namecheap domains for {}: {}", namecheapProvider.credentialLabel, e.getMessage(), e);
        }
        return resolved;
    }

    /**
     * Get all configured providers with Namecheap domains resolved asynchronously.
     * Non-Namecheap providers are returned immediately; Namecheap providers are expanded
     * into one ProviderInfo per domain discovered via listDomains().
     */
    public CompletableFuture<List<ProviderInfo>> getConfiguredProvidersResolved() {
        return CompletableFuture.supplyAsync(() -> {
            List<ProviderInfo> rawProviders = getConfiguredProviders();
            List<ProviderInfo> resolved = new ArrayList<>();

            for (ProviderInfo pi : rawProviders) {
                if ("Namecheap".equals(pi.providerName) && pi.domain == null) {
                    // Resolve Namecheap domains
                    List<ProviderInfo> ncDomains = resolveNamecheapDomains(pi);
                    if (ncDomains.isEmpty()) {
                        // Keep the unresolved entry so user knows the credential exists
                        resolved.add(pi);
                    } else {
                        resolved.addAll(ncDomains);
                    }
                } else {
                    resolved.add(pi);
                }
            }

            log.info("Resolved {} total providers (after Namecheap expansion)", resolved.size());

            // Filter by the logged-in user's DNS domain ACL. Admins are
            // pass-through; operators only see zones they're allowed on.
            // Unresolved Namecheap entries (domain == null) are kept so
            // admins still see their credential exists.
            List<ProviderInfo> visible = new ArrayList<>();
            for (ProviderInfo pi : resolved) {
                if (pi.domain == null || currentUserCanAccessDomain(pi.domain)) {
                    visible.add(pi);
                }
            }
            if (visible.size() != resolved.size()) {
                log.info("DNS ACL filtered {} of {} zones for user '{}'",
                        resolved.size() - visible.size(), resolved.size(), safeCurrentUsername());
            }
            return visible;
        });
    }

    // ==================== Helper Methods ====================

    /**
     * Build a fully-qualified domain name from hostname and domain.
     */
    private String buildFqdn(String hostname, String domain) {
        if (hostname == null || hostname.isEmpty() || "@".equals(hostname)) {
            return domain;
        }
        return hostname + "." + domain;
    }

    /**
     * Build the raw value string for a provider API call from a UnifiedDnsRecord.
     * Handles MX priority and SRV fields.
     */
    private String buildProviderValue(UnifiedDnsRecord record) {
        String primary = record.getPrimaryValue();

        if (record.getType() == UnifiedDnsRecord.RecordType.MX && record.getPriority() != null) {
            return record.getPriority() + " " + primary;
        }
        if (record.getType() == UnifiedDnsRecord.RecordType.SRV
                && record.getPriority() != null
                && record.getWeight() != null
                && record.getPort() != null) {
            return record.getPriority() + " " + record.getWeight() + " " + record.getPort() + " " + primary;
        }

        return primary;
    }

    private boolean matchesLabel(String credentialLabel, String infoLabel) {
        if (credentialLabel == null && infoLabel == null) return true;
        if (credentialLabel == null || infoLabel == null) return false;
        return credentialLabel.equals(infoLabel);
    }

    private String padRight(String text, int length) {
        if (text == null) text = "";
        if (text.length() >= length) return text + " ";
        return text + " ".repeat(length - text.length());
    }

    private String ensureTrailingDot(String value) {
        if (value == null || value.isEmpty()) return value;
        return value.endsWith(".") ? value : value + ".";
    }

    private String stripTrailingDot(String value) {
        if (value == null || value.isEmpty()) return value;
        return value.endsWith(".") ? value.substring(0, value.length() - 1) : value;
    }
}
