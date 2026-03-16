package com.agency.mtacontrol.service.dns;

import java.util.Collections;
import java.util.List;

/**
 * Common interface for DNS providers used for forward DNS A records.
 * Supports: DeSec, Cloudflare, Namecheap, GoDaddy
 */
public interface DnsProvider {

    /**
     * Get the provider name.
     */
    String getProviderName();

    /**
     * Get the domain this service is configured for.
     */
    String getDomain();

    /**
     * Set an A record for a hostname.
     * @param hostname The hostname (subdomain part, e.g., "mail1" for mail1.domain.com)
     * @param ipAddress The IPv4 address
     * @param ttl TTL in seconds
     * @return true if successful
     */
    boolean setARecord(String hostname, String ipAddress, int ttl) throws DnsException;

    /**
     * Set an A record with default TTL (3600).
     */
    default boolean setARecord(String hostname, String ipAddress) throws DnsException {
        return setARecord(hostname, ipAddress, 3600);
    }

    /**
     * Delete an A record.
     */
    boolean deleteARecord(String hostname) throws DnsException;

    /**
     * Set a TXT record for a hostname.
     * @param hostname The hostname (subdomain part, e.g., "mail._domainkey" for mail._domainkey.domain.com)
     * @param value The TXT record value
     * @param ttl TTL in seconds
     * @return true if successful
     */
    boolean setTxtRecord(String hostname, String value, int ttl) throws DnsException;

    /**
     * Set a TXT record with default TTL (3600).
     */
    default boolean setTxtRecord(String hostname, String value) throws DnsException {
        return setTxtRecord(hostname, value, 3600);
    }

    /**
     * Delete a TXT record.
     */
    boolean deleteTxtRecord(String hostname) throws DnsException;

    /**
     * Set multiple A records for a hostname (round-robin DNS).
     * Replaces ALL existing A records at this hostname with the provided list.
     *
     * @param hostname    The subdomain part (e.g., "mail1")
     * @param ipAddresses List of IPv4 addresses to set
     * @param ttl         TTL in seconds
     * @return true if all records were set successfully
     */
    default boolean setARecords(String hostname, List<String> ipAddresses, int ttl) throws DnsException {
        if (ipAddresses == null || ipAddresses.isEmpty()) {
            return deleteARecord(hostname);
        }
        if (ipAddresses.size() == 1) {
            return setARecord(hostname, ipAddresses.get(0), ttl);
        }
        // Providers must override for multi-IP support
        throw new DnsException("Batch A record creation not supported by " + getProviderName() +
                ". Provider must override setARecords() for multi-IP support.");
    }

    /**
     * Bulk create/update multiple A records in a single API call.
     * Maps subdomain -> list of IPs. Dramatically faster than individual calls.
     * Providers should override for native bulk support (e.g., DeSec PATCH).
     *
     * @param recordsBySubname Map of subdomain -> list of IP addresses
     * @param ttl TTL in seconds
     * @return true if all records were created successfully
     */
    default boolean setARecordsBulk(java.util.Map<String, java.util.List<String>> recordsBySubname, int ttl) throws DnsException {
        // Default: fall back to individual calls per subdomain
        for (java.util.Map.Entry<String, java.util.List<String>> entry : recordsBySubname.entrySet()) {
            if (entry.getValue().size() == 1) {
                setARecord(entry.getKey(), entry.getValue().get(0), ttl);
            } else {
                setARecords(entry.getKey(), entry.getValue(), ttl);
            }
        }
        return true;
    }

    /**
     * Delete all A, AAAA, and TXT records at a specific subdomain.
     * Removes: A at {hostname}, AAAA at {hostname}, TXT at {hostname}, TXT at _dmarc.{hostname}.
     *
     * @param hostname The subdomain to clean (e.g., "mail1")
     * @return true if all deletions succeeded
     */
    default boolean deleteAllRecordsAtSubdomain(String hostname) throws DnsException {
        boolean ok = true;
        try { deleteARecord(hostname); } catch (DnsException e) { ok = false; }
        try { deleteTxtRecord(hostname); } catch (DnsException e) { ok = false; }
        try { deleteTxtRecord("_dmarc." + hostname); } catch (DnsException e) { ok = false; }
        return ok;
    }

    /**
     * Delete ALL A, AAAA, and TXT records on the entire domain.
     * Cleans the domain completely before setting new SPF/DMARC/A records.
     * Preserves NS, SOA, MX, CNAME, and SRV records.
     *
     * @return true if all deletions succeeded
     */
    default boolean deleteAllRecordsOnDomain() throws DnsException {
        throw new DnsException("deleteAllRecordsOnDomain not supported by " + getProviderName());
    }

    /**
     * Test connection to the DNS provider.
     */
    boolean testConnection();

    /**
     * List available domains for this account.
     */
    List<String> listDomains() throws DnsException;

    // ==================== Generic Record CRUD (for DNS Records Manager) ====================

    /**
     * Generic DNS record structure for cross-provider listing.
     */
    record GenericDnsRecord(String id, String type, String name, String value, int ttl) {}

    /**
     * List all DNS records for the configured domain.
     * Returns empty list if not supported by the provider.
     */
    default List<GenericDnsRecord> listAllRecords() throws DnsException {
        return Collections.emptyList();
    }

    /**
     * Create a DNS record of any type.
     */
    default boolean createRecord(String type, String name, String value, int ttl) throws DnsException {
        throw new DnsException("createRecord not supported by " + getProviderName());
    }

    /**
     * Update an existing DNS record by its provider-specific ID.
     */
    default boolean updateRecord(String recordId, String type, String name, String value, int ttl) throws DnsException {
        throw new DnsException("updateRecord not supported by " + getProviderName());
    }

    /**
     * Delete a DNS record by type and name.
     */
    default boolean deleteRecordByTypeAndName(String type, String name) throws DnsException {
        throw new DnsException("deleteRecordByTypeAndName not supported by " + getProviderName());
    }

    /**
     * DNS provider exception.
     */
    class DnsException extends Exception {
        public DnsException(String message) {
            super(message);
        }

        public DnsException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
