package com.agency.mtacontrol.service.dns;

import com.agency.mtacontrol.model.Credentials;
import com.agency.mtacontrol.model.IpAllocation;
import com.agency.mtacontrol.model.Vault;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Service for managing PTR (reverse DNS) records for Elastic IPs.
 * Supports DeSec DNS provider.
 *
 * For email servers, PTR records are critical for:
 * - Email deliverability (receiving servers check PTR)
 * - SPF/DKIM validation
 * - Avoiding spam filters
 */
public class PtrRecordService {

    private static final Logger log = LoggerFactory.getLogger(PtrRecordService.class);

    private final Vault vault;

    public PtrRecordService(Vault vault) {
        this.vault = vault;
    }

    /**
     * Set PTR record for an Elastic IP using DeSec.
     *
     * @param publicIp The public IP address
     * @param hostname The hostname to set as PTR (e.g., "mail1.example.dedyn.io")
     * @param desecDomain The DeSec domain name (without .dedyn.io)
     * @return Result of the operation
     */
    public PtrResult setPtrRecord(String publicIp, String hostname, String desecDomain) {
        log.info("Setting PTR record for {} -> {}", publicIp, hostname);

        try {
            // Find DeSec credentials
            Credentials.DesecCredentials credentials = findDesecCredentials(desecDomain);
            if (credentials == null) {
                return PtrResult.failure("DeSec credentials not found for domain: " + desecDomain);
            }

            DesecDnsService desecService = new DesecDnsService(credentials);

            // For DeSec dedyn.io, we create an A record for the hostname
            // The PTR is automatically managed by DeSec when you set the A record
            // Extract the subdomain part from the hostname
            String subdomain = extractSubdomain(hostname, desecService.getFullDomain());
            if (subdomain == null) {
                return PtrResult.failure("Hostname must be under the DeSec domain: " + desecService.getFullDomain());
            }

            // Set A record pointing to the IP
            boolean success = desecService.setARecord(subdomain, publicIp);
            if (success) {
                log.info("A record set: {}.{} -> {}", subdomain, desecService.getFullDomain(), publicIp);
                return PtrResult.success(hostname, "A record created, PTR will be set by DeSec");
            } else {
                return PtrResult.failure("Failed to create A record");
            }

        } catch (DnsProvider.DnsException e) {
            log.error("DNS error setting PTR for {}: {}", publicIp, e.getMessage());
            return PtrResult.failure("DNS error: " + e.getMessage());
        } catch (Exception e) {
            log.error("Error setting PTR for {}: {}", publicIp, e.getMessage(), e);
            return PtrResult.failure("Error: " + e.getMessage());
        }
    }

    /**
     * Set PTR records for multiple IPs in batch using a single API call.
     * This is much more efficient than individual calls and avoids rate limiting.
     *
     * @param ipHostnamePairs List of IP-hostname pairs
     * @param desecDomain The DeSec domain name
     * @return BatchPtrResult with success count and details
     */
    public BatchPtrResult setPtrRecordsBatch(List<IpHostnamePair> ipHostnamePairs, String desecDomain) {
        log.info("Setting {} PTR records in batch for domain: {}", ipHostnamePairs.size(), desecDomain);

        try {
            Credentials.DesecCredentials credentials = findDesecCredentials(desecDomain);
            if (credentials == null) {
                return BatchPtrResult.failure("DeSec credentials not found for domain: " + desecDomain);
            }

            DesecDnsService desecService = new DesecDnsService(credentials);
            String fullDomain = desecService.getFullDomain();

            // Build the batch map: subdomain -> IP
            java.util.Map<String, String> recordsMap = new java.util.LinkedHashMap<>();
            List<String> skipped = new ArrayList<>();

            for (IpHostnamePair pair : ipHostnamePairs) {
                String subdomain = extractSubdomain(pair.hostname, fullDomain);
                if (subdomain == null) {
                    skipped.add(pair.hostname + " (not under " + fullDomain + ")");
                    continue;
                }
                recordsMap.put(subdomain, pair.publicIp);
            }

            if (recordsMap.isEmpty()) {
                return BatchPtrResult.failure("No valid hostnames to create. Skipped: " + skipped);
            }

            // Add A records individually (no bulk creation - some IPs may be blacklisted)
            int successCount = 0;
            int failedCount = 0;
            List<String> failedRecords = new ArrayList<>();

            for (java.util.Map.Entry<String, String> entry : recordsMap.entrySet()) {
                String subdomain = entry.getKey();
                String ip = entry.getValue();
                try {
                    desecService.quickAddARecord(subdomain, ip, 3600);
                    successCount++;
                    log.info("A record created: {}.{} -> {}", subdomain, fullDomain, ip);
                } catch (Exception e) {
                    failedCount++;
                    failedRecords.add(subdomain + " (" + ip + "): " + e.getMessage());
                    log.warn("Failed to add A record for {}: {}", subdomain, e.getMessage());
                }
            }

            if (successCount > 0) {
                String message = "Successfully created " + successCount + " A records";
                if (failedCount > 0) {
                    message += " (" + failedCount + " rejected)";
                }
                if (!skipped.isEmpty()) {
                    message += ". Skipped " + skipped.size() + ": " + String.join(", ", skipped);
                }
                return BatchPtrResult.success(successCount, skipped.size() + failedCount, message);
            } else {
                return BatchPtrResult.failure("All " + failedCount + " A records failed: " + String.join("; ", failedRecords));
            }

        } catch (Exception e) {
            log.error("Batch PTR error: {}", e.getMessage(), e);
            return BatchPtrResult.failure("Error: " + e.getMessage());
        }
    }

    /**
     * Result of a batch PTR operation.
     */
    public static class BatchPtrResult {
        public final boolean success;
        public final int successCount;
        public final int skippedCount;
        public final String message;

        private BatchPtrResult(boolean success, int successCount, int skippedCount, String message) {
            this.success = success;
            this.successCount = successCount;
            this.skippedCount = skippedCount;
            this.message = message;
        }

        public static BatchPtrResult success(int successCount, int skippedCount, String message) {
            return new BatchPtrResult(true, successCount, skippedCount, message);
        }

        public static BatchPtrResult failure(String message) {
            return new BatchPtrResult(false, 0, 0, message);
        }
    }

    /**
     * Delete PTR record for an Elastic IP.
     *
     * @param hostname The hostname to delete
     * @param desecDomain The DeSec domain name
     * @return Result of the operation
     */
    public PtrResult deletePtrRecord(String hostname, String desecDomain) {
        log.info("Deleting PTR record for hostname: {}", hostname);

        try {
            Credentials.DesecCredentials credentials = findDesecCredentials(desecDomain);
            if (credentials == null) {
                return PtrResult.failure("DeSec credentials not found for domain: " + desecDomain);
            }

            DesecDnsService desecService = new DesecDnsService(credentials);

            String subdomain = extractSubdomain(hostname, desecService.getFullDomain());
            if (subdomain == null) {
                return PtrResult.failure("Hostname must be under domain: " + desecService.getFullDomain());
            }

            // Delete the A record - this will also remove the PTR
            boolean success = desecService.deleteARecord(subdomain);
            if (success) {
                log.info("A record deleted: {}.{}", subdomain, desecService.getFullDomain());
                return PtrResult.success(hostname, "A record deleted, PTR removed");
            } else {
                return PtrResult.failure("Failed to delete A record");
            }

        } catch (DnsProvider.DnsException e) {
            log.error("DNS error deleting PTR for {}: {}", hostname, e.getMessage());
            return PtrResult.failure("DNS error: " + e.getMessage());
        } catch (Exception e) {
            log.error("Error deleting PTR for {}: {}", hostname, e.getMessage(), e);
            return PtrResult.failure("Error: " + e.getMessage());
        }
    }

    /**
     * Check if a hostname has a DNS record pointing to the given IP.
     */
    public PtrResult checkPtrRecord(String hostname, String desecDomain) {
        try {
            Credentials.DesecCredentials credentials = findDesecCredentials(desecDomain);
            if (credentials == null) {
                return PtrResult.failure("DeSec credentials not found for domain: " + desecDomain);
            }

            DesecDnsService desecService = new DesecDnsService(credentials);

            String subdomain = extractSubdomain(hostname, desecService.getFullDomain());
            if (subdomain == null) {
                return PtrResult.failure("Hostname must be under domain: " + desecService.getFullDomain());
            }

            DesecDnsService.DnsRecord record = desecService.getRecord(subdomain, "A");
            if (record != null && record.records != null && !record.records.isEmpty()) {
                String ip = record.records.get(0);
                return PtrResult.success(hostname, "A record exists: " + ip);
            } else {
                return PtrResult.failure("No A record found for: " + hostname);
            }

        } catch (Exception e) {
            log.error("Error checking PTR for {}: {}", hostname, e.getMessage());
            return PtrResult.failure("Error: " + e.getMessage());
        }
    }

    /**
     * Generate a hostname for an IP based on a pattern.
     * Patterns can include:
     * - {ip} - full IP with dots replaced by dashes (e.g., 1-2-3-4)
     * - {ip_last} - last octet of IP
     * - {index} - sequential index
     *
     * @param publicIp The IP address
     * @param pattern The hostname pattern (e.g., "mail-{ip_last}" or "server{index}")
     * @param domain The domain suffix (e.g., "example.dedyn.io")
     * @param index Optional index for {index} placeholder
     * @return The generated hostname
     */
    public String generateHostname(String publicIp, String pattern, String domain, int index) {
        String hostname = pattern;

        // Replace {ip} with full IP (dots to dashes)
        hostname = hostname.replace("{ip}", publicIp.replace(".", "-"));

        // Replace {ip_last} with last octet
        String[] octets = publicIp.split("\\.");
        if (octets.length == 4) {
            hostname = hostname.replace("{ip_last}", octets[3]);
        }

        // Replace {index} with the index
        hostname = hostname.replace("{index}", String.valueOf(index));

        // Add domain if not present
        if (!hostname.contains(".")) {
            hostname = hostname + "." + domain;
        }

        return hostname;
    }

    /**
     * Test DeSec API connection.
     */
    public boolean testConnection(String desecDomain) {
        try {
            Credentials.DesecCredentials credentials = findDesecCredentials(desecDomain);
            if (credentials == null) {
                log.warn("DeSec credentials not found for domain: {}", desecDomain);
                return false;
            }

            DesecDnsService desecService = new DesecDnsService(credentials);
            return desecService.testConnection();

        } catch (Exception e) {
            log.error("DeSec connection test failed: {}", e.getMessage());
            return false;
        }
    }

    /**
     * Get all DNS records for a DeSec domain.
     */
    public List<DesecDnsService.DnsRecord> getAllRecords(String desecDomain) throws DesecDnsService.DesecException {
        Credentials.DesecCredentials credentials = findDesecCredentials(desecDomain);
        if (credentials == null) {
            throw new DesecDnsService.DesecException("DeSec credentials not found for domain: " + desecDomain);
        }

        DesecDnsService desecService = new DesecDnsService(credentials);
        return desecService.getAllRecords();
    }

    // ==================== Helper Methods ====================

    private Credentials.DesecCredentials findDesecCredentials(String domain) {
        if (vault == null) {
            return null;
        }
        return vault.findVisibleDesecCredentials(domain);
    }

    /**
     * Extract subdomain from a full hostname.
     * E.g., "mail1.example.dedyn.io" with domain "example.dedyn.io" -> "mail1"
     */
    private String extractSubdomain(String hostname, String domain) {
        if (hostname == null || domain == null) {
            return null;
        }

        // Remove trailing dots
        hostname = hostname.endsWith(".") ? hostname.substring(0, hostname.length() - 1) : hostname;
        domain = domain.endsWith(".") ? domain.substring(0, domain.length() - 1) : domain;

        if (hostname.equalsIgnoreCase(domain)) {
            return ""; // Root domain
        }

        if (hostname.toLowerCase().endsWith("." + domain.toLowerCase())) {
            return hostname.substring(0, hostname.length() - domain.length() - 1);
        }

        return null; // Hostname is not under this domain
    }

    // ==================== Data Classes ====================

    public static class PtrResult {
        public final boolean success;
        public final String hostname;
        public final String message;

        private PtrResult(boolean success, String hostname, String message) {
            this.success = success;
            this.hostname = hostname;
            this.message = message;
        }

        public static PtrResult success(String hostname, String message) {
            return new PtrResult(true, hostname, message);
        }

        public static PtrResult failure(String message) {
            return new PtrResult(false, null, message);
        }

        @Override
        public String toString() {
            return success ? "Success: " + message : "Failed: " + message;
        }
    }

    public static class IpHostnamePair {
        public final String publicIp;
        public final String hostname;

        public IpHostnamePair(String publicIp, String hostname) {
            this.publicIp = publicIp;
            this.hostname = hostname;
        }
    }
}
