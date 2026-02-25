package com.agency.mtacontrol.service.dns;

import com.agency.mtacontrol.model.Credentials;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import okhttp3.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * DeSec DNS API service for managing DNS records.
 * API Documentation: https://desec.readthedocs.io/
 *
 * Supports:
 * - PTR records for reverse DNS (used with Elastic IPs)
 * - A, AAAA, TXT, MX, CNAME records
 */
public class DesecDnsService implements DnsProvider {

    private static final Logger log = LoggerFactory.getLogger(DesecDnsService.class);

    private static final String BASE_URL = "https://desec.io/api/v1";
    private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");

    // Rate limiting settings
    private static final int MAX_RETRIES = 5;
    private static final int BASE_RETRY_DELAY_MS = 1000;

    private final OkHttpClient httpClient;
    private final ObjectMapper objectMapper;
    private final String apiToken;
    private final String domain;

    public DesecDnsService(Credentials.DesecCredentials credentials) {
        this.apiToken = credentials.getApiToken();
        this.domain = credentials.getDomain();
        this.objectMapper = new ObjectMapper();
        this.httpClient = new OkHttpClient.Builder()
                .connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                .build();
    }

    public DesecDnsService(String apiToken, String domain) {
        this.apiToken = apiToken;
        this.domain = domain;
        this.objectMapper = new ObjectMapper();
        this.httpClient = new OkHttpClient.Builder()
                .connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                .build();
    }

    @Override
    public String getProviderName() {
        return "DeSec";
    }

    @Override
    public String getDomain() {
        return getFullDomain();
    }

    @Override
    public List<String> listDomains() throws DnsException {
        try {
            // For DeSec, a service is configured for a single domain
            // Return the configured domain as the only available domain
            return List.of(getFullDomain());
        } catch (Exception e) {
            throw new DnsException("Failed to list domains: " + e.getMessage(), e);
        }
    }

    /**
     * Get the full domain name (adds .dedyn.io if needed for DeSec dynamic DNS).
     */
    public String getFullDomain() {
        if (domain == null) return null;
        // If domain already contains a dot, it's a full domain name (e.g., "example.dedyn.io" or "custom.com")
        // Only append .dedyn.io for short DeSec subdomain names (e.g., "mydom" -> "mydom.dedyn.io")
        if (domain.contains(".")) {
            return domain;
        }
        return domain + ".dedyn.io";
    }

    // ==================== PTR Record Operations ====================

    /**
     * Set a PTR record for an IP address.
     * For reverse DNS, the subname should be the reversed IP octets.
     * Example: For IP 1.2.3.4 -> subname is "4" if zone is "3.2.1.in-addr.arpa"
     *          Or for DeSec dedyn.io: subname is the hostname part
     *
     * @param subname The subdomain/hostname (e.g., "mail1" for mail1.domain.dedyn.io)
     * @param ptrValue The PTR value (e.g., "mail1.domain.dedyn.io.")
     * @param ttl TTL in seconds (default 3600)
     * @return true if successful
     */
    public boolean setPtrRecord(String subname, String ptrValue, int ttl) throws DesecException {
        return createOrUpdateRecord(subname, "PTR", List.of(ensureTrailingDot(ptrValue)), ttl);
    }

    /**
     * Set PTR record with default TTL.
     */
    public boolean setPtrRecord(String subname, String ptrValue) throws DesecException {
        return setPtrRecord(subname, ptrValue, 3600);
    }

    /**
     * Delete a PTR record.
     */
    public boolean deletePtrRecord(String subname) throws DesecException {
        return deleteRecord(subname, "PTR");
    }

    /**
     * Get PTR record for a subname.
     */
    public DnsRecord getPtrRecord(String subname) throws DesecException {
        return getRecord(subname, "PTR");
    }

    // ==================== A Record Operations (DnsProvider Interface) ====================

    /**
     * Set an A record (IPv4) - implements DnsProvider interface.
     */
    @Override
    public boolean setARecord(String subname, String ipv4Address, int ttl) throws DnsException {
        try {
            return createOrUpdateRecord(subname, "A", List.of(ipv4Address), ttl);
        } catch (DesecException e) {
            throw new DnsException(e.getMessage(), e);
        }
    }

    /**
     * Delete an A record - implements DnsProvider interface.
     */
    @Override
    public boolean deleteARecord(String subname) throws DnsException {
        try {
            return deleteRecord(subname, "A");
        } catch (DesecException e) {
            throw new DnsException(e.getMessage(), e);
        }
    }

    /**
     * Bulk-delete all A and TXT records at a subdomain in a single PATCH request.
     * Uses DeSec's bulk RRset endpoint with empty records lists to delete atomically.
     * This avoids rate-limiting issues from making 3 separate DELETE calls.
     */
    @Override
    public boolean deleteAllRecordsAtSubdomain(String hostname) throws DnsException {
        String fullDomain = getFullDomain();
        log.info("DeSec: Bulk-deleting all records at subdomain {}.{}", hostname, fullDomain);

        try {
            String url = BASE_URL + "/domains/" + fullDomain + "/rrsets/";

            // Build bulk deletion request: empty records list = delete the RRset
            RecordRequest deleteA = new RecordRequest();
            deleteA.subname = hostname;
            deleteA.type = "A";
            deleteA.records = List.of();
            deleteA.ttl = 3600;

            RecordRequest deleteAAAA = new RecordRequest();
            deleteAAAA.subname = hostname;
            deleteAAAA.type = "AAAA";
            deleteAAAA.records = List.of();
            deleteAAAA.ttl = 3600;

            RecordRequest deleteTxt = new RecordRequest();
            deleteTxt.subname = hostname;
            deleteTxt.type = "TXT";
            deleteTxt.records = List.of();
            deleteTxt.ttl = 3600;

            RecordRequest deleteDmarc = new RecordRequest();
            deleteDmarc.subname = "_dmarc." + hostname;
            deleteDmarc.type = "TXT";
            deleteDmarc.records = List.of();
            deleteDmarc.ttl = 3600;

            String jsonBody = objectMapper.writeValueAsString(List.of(deleteA, deleteAAAA, deleteTxt, deleteDmarc));
            log.debug("DeSec bulk delete request: {}", jsonBody);

            Request request = new Request.Builder()
                    .url(url)
                    .header("Authorization", "Token " + apiToken)
                    .header("Content-Type", "application/json")
                    .patch(RequestBody.create(jsonBody, JSON))
                    .build();

            Response response = executeWithRetry(request);
            try {
                if (response.isSuccessful()) {
                    log.info("DeSec: Bulk deletion successful at {}.{}", hostname, fullDomain);
                    return true;
                } else {
                    String responseBody = response.body() != null ? response.body().string() : "";
                    log.error("DeSec bulk delete error {}: {}", response.code(), responseBody);
                    return false;
                }
            } finally {
                response.close();
            }
        } catch (IOException e) {
            log.error("DeSec bulk delete request failed for {}.{}", hostname, fullDomain, e);
            throw new DnsException("DeSec bulk delete failed: " + e.getMessage(), e);
        } catch (DesecException e) {
            log.error("DeSec bulk delete failed for {}.{}", hostname, fullDomain, e);
            throw new DnsException(e.getMessage(), e);
        }
    }

    @Override
    public boolean deleteAllRecordsOnDomain() throws DnsException {
        String fullDomain = getFullDomain();
        log.info("DeSec: Deleting ALL A, AAAA, and TXT records on domain {}", fullDomain);

        try {
            // Get all RRsets on the domain
            List<DnsRecord> allRecords = getAllRecords();

            // Filter for A, AAAA, TXT types only
            List<RecordRequest> deletions = new ArrayList<>();
            for (DnsRecord record : allRecords) {
                if ("A".equals(record.type) || "AAAA".equals(record.type) || "TXT".equals(record.type)) {
                    RecordRequest del = new RecordRequest();
                    del.subname = record.subname != null ? record.subname : "";
                    del.type = record.type;
                    del.records = List.of(); // empty = delete
                    del.ttl = 3600;
                    deletions.add(del);
                }
            }

            if (deletions.isEmpty()) {
                log.info("DeSec: No A/AAAA/TXT records found on {}", fullDomain);
                return true;
            }

            log.info("DeSec: Deleting {} record sets on {}", deletions.size(), fullDomain);

            // Bulk PATCH with empty records to delete all at once
            String url = BASE_URL + "/domains/" + fullDomain + "/rrsets/";
            String jsonBody = objectMapper.writeValueAsString(deletions);
            log.debug("DeSec bulk domain delete request: {}", jsonBody);

            Request request = new Request.Builder()
                    .url(url)
                    .header("Authorization", "Token " + apiToken)
                    .header("Content-Type", "application/json")
                    .patch(RequestBody.create(jsonBody, JSON))
                    .build();

            Response response = executeWithRetry(request);
            try {
                if (response.isSuccessful()) {
                    log.info("DeSec: All A/AAAA/TXT records deleted on {}", fullDomain);
                    return true;
                } else {
                    String responseBody = response.body() != null ? response.body().string() : "";
                    log.error("DeSec bulk domain delete error {}: {}", response.code(), responseBody);
                    return false;
                }
            } finally {
                response.close();
            }
        } catch (IOException e) {
            log.error("DeSec bulk domain delete failed for {}", fullDomain, e);
            throw new DnsException("DeSec bulk domain delete failed: " + e.getMessage(), e);
        } catch (DesecException e) {
            log.error("DeSec bulk domain delete failed for {}", fullDomain, e);
            throw new DnsException(e.getMessage(), e);
        }
    }

    /**
     * Set multiple A records for the same subname (round-robin).
     * Implements DnsProvider interface for batch A record creation.
     */
    @Override
    public boolean setARecords(String subname, List<String> ipv4Addresses, int ttl) throws DnsException {
        try {
            return createOrUpdateRecord(subname, "A", ipv4Addresses, ttl);
        } catch (DesecException e) {
            throw new DnsException(e.getMessage(), e);
        }
    }

    /**
     * Override DnsProvider bulk method to use native DeSec bulk PATCH.
     */
    @Override
    public boolean setARecordsBulk(java.util.Map<String, List<String>> recordsBySubname, int ttl) throws DnsException {
        try {
            BatchResult result = doBulkARecords(recordsBySubname, ttl);
            return result.isSuccess();
        } catch (DesecException e) {
            throw new DnsException(e.getMessage(), e);
        }
    }

    /**
     * Quick check if an IP can be added - uses single attempt with no retries.
     * Used for validating individual IPs when bulk creation fails.
     * Returns true if successful, throws exception if rejected.
     */
    public boolean quickAddARecord(String subname, String ipAddress, int ttl) throws DesecException {
        String fullDomain = getFullDomain();
        String url = BASE_URL + "/domains/" + fullDomain + "/rrsets/";

        RecordRequest req = new RecordRequest();
        req.subname = subname;
        req.type = "A";
        req.ttl = ttl;
        req.records = List.of(ipAddress);

        try {
            String jsonBody = objectMapper.writeValueAsString(List.of(req));
            Request request = new Request.Builder()
                    .url(url)
                    .addHeader("Authorization", "Token " + apiToken)
                    .addHeader("Content-Type", "application/json")
                    .patch(RequestBody.create(jsonBody, MediaType.parse("application/json")))
                    .build();

            // Use retry logic to handle 429 rate limiting
            try (Response response = executeWithRetry(request)) {
                if (response.isSuccessful()) {
                    return true;
                }
                String body = response.body() != null ? response.body().string() : "";
                throw new DesecException("DeSec API error " + response.code() + ": " + body);
            }
        } catch (DesecException e) {
            throw e;
        } catch (Exception e) {
            throw new DesecException("Failed to add A record: " + e.getMessage(), e);
        }
    }

    // ==================== Batch A Record Operations ====================

    /**
     * Create or update multiple A records in a single API call (PATCH).
     * This is much more efficient than individual calls and helps avoid rate limiting.
     *
     * @param records Map of subname -> IP address
     * @param ttl TTL in seconds
     * @return BatchResult with success/failure details
     */
    public BatchResult setARecordsBatch(java.util.Map<String, String> records, int ttl) throws DesecException {
        if (records == null || records.isEmpty()) {
            return new BatchResult(0, 0, "No records to create");
        }

        String fullDomain = getFullDomain();
        String url = BASE_URL + "/domains/" + fullDomain + "/rrsets/";

        // Build batch request - array of record objects
        List<RecordRequest> batchRequest = new ArrayList<>();
        for (java.util.Map.Entry<String, String> entry : records.entrySet()) {
            RecordRequest req = new RecordRequest();
            req.subname = entry.getKey();
            req.type = "A";
            req.records = List.of(entry.getValue());
            req.ttl = ttl;
            batchRequest.add(req);
        }

        try {
            String jsonBody = objectMapper.writeValueAsString(batchRequest);
            log.debug("DeSec batch request: PATCH {} records", records.size());

            Request httpRequest = new Request.Builder()
                    .url(url)
                    .header("Authorization", "Token " + apiToken)
                    .header("Content-Type", "application/json")
                    .patch(RequestBody.create(jsonBody, JSON))
                    .build();

            Response response = executeWithRetry(httpRequest);
            try {
                String responseBody = response.body() != null ? response.body().string() : "";

                if (response.isSuccessful()) {
                    log.info("DeSec batch A record creation successful: {} records for {}", records.size(), fullDomain);
                    return new BatchResult(records.size(), 0, "All " + records.size() + " records created successfully");
                } else {
                    log.error("DeSec batch API error {}: {}", response.code(), responseBody);
                    throw new DesecException("DeSec batch API error " + response.code() + ": " + responseBody);
                }
            } finally {
                response.close();
            }

        } catch (IOException e) {
            log.error("DeSec batch API request failed", e);
            throw new DesecException("DeSec batch API request failed: " + e.getMessage(), e);
        }
    }

    /**
     * Create or update multiple A records with default TTL.
     */
    public BatchResult setARecordsBatch(java.util.Map<String, String> records) throws DesecException {
        return setARecordsBatch(records, 3600);
    }

    /**
     * Bulk create/update A records in a single PATCH request.
     * Supports multiple IPs per subdomain (round-robin A records).
     * This sends ALL records in one API call — dramatically faster than individual calls.
     *
     * @param recordsBySubname Map of subname -> list of IP addresses
     * @param ttl TTL in seconds
     * @return BatchResult with success/failure details
     */
    public BatchResult doBulkARecords(java.util.Map<String, List<String>> recordsBySubname, int ttl) throws DesecException {
        if (recordsBySubname == null || recordsBySubname.isEmpty()) {
            return new BatchResult(0, 0, "No records to create");
        }

        String fullDomain = getFullDomain();
        String url = BASE_URL + "/domains/" + fullDomain + "/rrsets/";

        List<RecordRequest> batchRequest = new ArrayList<>();
        int totalIps = 0;
        for (java.util.Map.Entry<String, List<String>> entry : recordsBySubname.entrySet()) {
            RecordRequest req = new RecordRequest();
            req.subname = entry.getKey();
            req.type = "A";
            req.records = entry.getValue();
            req.ttl = ttl;
            batchRequest.add(req);
            totalIps += entry.getValue().size();
        }

        try {
            String jsonBody = objectMapper.writeValueAsString(batchRequest);
            log.debug("DeSec bulk request: PATCH {} subdomains, {} total IPs", recordsBySubname.size(), totalIps);

            Request httpRequest = new Request.Builder()
                    .url(url)
                    .header("Authorization", "Token " + apiToken)
                    .header("Content-Type", "application/json")
                    .patch(RequestBody.create(jsonBody, JSON))
                    .build();

            Response response = executeWithRetry(httpRequest);
            try {
                String responseBody = response.body() != null ? response.body().string() : "";

                if (response.isSuccessful()) {
                    log.info("DeSec bulk A record creation successful: {} subdomains, {} IPs for {}",
                            recordsBySubname.size(), totalIps, fullDomain);
                    return new BatchResult(totalIps, 0,
                            "All " + totalIps + " records created in " + recordsBySubname.size() + " subdomains");
                } else {
                    log.error("DeSec bulk API error {}: {}", response.code(), responseBody);
                    throw new DesecException("DeSec bulk API error " + response.code() + ": " + responseBody);
                }
            } finally {
                response.close();
            }

        } catch (IOException e) {
            log.error("DeSec bulk API request failed", e);
            throw new DesecException("DeSec bulk API request failed: " + e.getMessage(), e);
        }
    }

    /**
     * Result of a batch operation.
     */
    public static class BatchResult {
        public final int successCount;
        public final int failedCount;
        public final String message;

        public BatchResult(int successCount, int failedCount, String message) {
            this.successCount = successCount;
            this.failedCount = failedCount;
            this.message = message;
        }

        public boolean isSuccess() {
            return failedCount == 0;
        }
    }

    // ==================== AAAA Record Operations ====================

    /**
     * Set an AAAA record (IPv6).
     */
    public boolean setAAAARecord(String subname, String ipv6Address, int ttl) throws DesecException {
        return createOrUpdateRecord(subname, "AAAA", List.of(ipv6Address), ttl);
    }

    public boolean setAAAARecord(String subname, String ipv6Address) throws DesecException {
        return setAAAARecord(subname, ipv6Address, 3600);
    }

    // ==================== TXT Record Operations (DnsProvider Interface) ====================

    /**
     * Set a TXT record - implements DnsProvider interface.
     */
    @Override
    public boolean setTxtRecord(String subname, String value, int ttl) throws DnsException {
        try {
            // TXT records need to be quoted
            String quotedValue = value.startsWith("\"") ? value : "\"" + value + "\"";
            return createOrUpdateRecord(subname, "TXT", List.of(quotedValue), ttl);
        } catch (DesecException e) {
            throw new DnsException(e.getMessage(), e);
        }
    }

    /**
     * Delete a TXT record - implements DnsProvider interface.
     */
    @Override
    public boolean deleteTxtRecord(String subname) throws DnsException {
        try {
            return deleteRecord(subname, "TXT");
        } catch (DesecException e) {
            throw new DnsException(e.getMessage(), e);
        }
    }

    // ==================== MX Record Operations ====================

    /**
     * Set an MX record.
     * @param priority MX priority (lower = higher priority)
     * @param mailServer Mail server hostname (will add trailing dot if needed)
     */
    public boolean setMxRecord(String subname, int priority, String mailServer, int ttl) throws DesecException {
        String mxValue = priority + " " + ensureTrailingDot(mailServer);
        return createOrUpdateRecord(subname, "MX", List.of(mxValue), ttl);
    }

    public boolean setMxRecord(String subname, int priority, String mailServer) throws DesecException {
        return setMxRecord(subname, priority, mailServer, 3600);
    }

    // ==================== Generic Record Operations ====================

    /**
     * Create or update a DNS record.
     * Tries POST (create) first; if record already exists (409), falls back to PATCH (update).
     * No extra GET round-trip needed.
     */
    public boolean createOrUpdateRecord(String subname, String type, List<String> records, int ttl) throws DesecException {
        String fullDomain = getFullDomain();
        String collectionUrl = BASE_URL + "/domains/" + fullDomain + "/rrsets/";
        String specificUrl = collectionUrl + subname + "/" + type + "/";

        RecordRequest request = new RecordRequest();
        request.subname = subname;
        request.type = type;
        request.records = records;
        request.ttl = ttl;

        try {
            String jsonBody = objectMapper.writeValueAsString(request);

            // Try POST first (create new record)
            Request postRequest = new Request.Builder()
                    .url(collectionUrl)
                    .header("Authorization", "Token " + apiToken)
                    .header("Content-Type", "application/json")
                    .post(RequestBody.create(jsonBody, JSON))
                    .build();

            Response response = executeWithRetry(postRequest);
            try {
                String responseBody = response.body() != null ? response.body().string() : "";

                if (response.isSuccessful()) {
                    log.info("DeSec record created: {}.{} {} -> {}", subname, fullDomain, type, records);
                    return true;
                } else if (response.code() == 409
                        || (response.code() == 400 && responseBody.contains("Another RRset with the same subdomain and type"))) {
                    // Record already exists — fall through to PATCH update
                    log.debug("DeSec record exists, updating: {}.{} {}", subname, fullDomain, type);
                } else {
                    log.error("DeSec POST error {}: {}", response.code(), responseBody);
                    throw new DesecException("DeSec API error " + response.code() + ": " + responseBody);
                }
            } finally {
                response.close();
            }

            // PATCH to update existing record at the specific endpoint
            Request patchRequest = new Request.Builder()
                    .url(specificUrl)
                    .header("Authorization", "Token " + apiToken)
                    .header("Content-Type", "application/json")
                    .patch(RequestBody.create(jsonBody, JSON))
                    .build();

            response = executeWithRetry(patchRequest);
            try {
                String responseBody = response.body() != null ? response.body().string() : "";

                if (response.isSuccessful()) {
                    log.info("DeSec record updated: {}.{} {} -> {}", subname, fullDomain, type, records);
                    return true;
                } else {
                    log.error("DeSec PATCH error {}: {}", response.code(), responseBody);
                    throw new DesecException("DeSec API error " + response.code() + ": " + responseBody);
                }
            } finally {
                response.close();
            }

        } catch (IOException e) {
            log.error("DeSec API request failed", e);
            throw new DesecException("DeSec API request failed: " + e.getMessage(), e);
        }
    }

    /**
     * Delete a DNS record. Uses executeWithRetry to handle DeSec rate limiting (429).
     */
    public boolean deleteRecord(String subname, String type) throws DesecException {
        String fullDomain = getFullDomain();
        String url = BASE_URL + "/domains/" + fullDomain + "/rrsets/" + subname + "/" + type + "/";

        Request request = new Request.Builder()
                .url(url)
                .header("Authorization", "Token " + apiToken)
                .delete()
                .build();

        try {
            Response response = executeWithRetry(request);
            try {
                if (response.isSuccessful() || response.code() == 204 || response.code() == 404) {
                    log.info("DeSec record deleted: {}.{} {}", subname, fullDomain, type);
                    return true;
                } else {
                    String responseBody = response.body() != null ? response.body().string() : "";
                    log.error("DeSec delete error {}: {}", response.code(), responseBody);
                    throw new DesecException("DeSec delete error " + response.code() + ": " + responseBody);
                }
            } finally {
                response.close();
            }
        } catch (IOException e) {
            log.error("DeSec delete request failed", e);
            throw new DesecException("DeSec delete request failed: " + e.getMessage(), e);
        }
    }

    /**
     * Get a specific DNS record.
     */
    public DnsRecord getRecord(String subname, String type) throws DesecException {
        String fullDomain = getFullDomain();
        String url = BASE_URL + "/domains/" + fullDomain + "/rrsets/" + subname + "/" + type + "/";

        Request request = new Request.Builder()
                .url(url)
                .header("Authorization", "Token " + apiToken)
                .get()
                .build();

        try {
            Response response = executeWithRetry(request);
            try {
                if (response.isSuccessful()) {
                    String responseBody = response.body() != null ? response.body().string() : "";
                    return objectMapper.readValue(responseBody, DnsRecord.class);
                } else if (response.code() == 404) {
                    return null; // Record doesn't exist
                } else {
                    String responseBody = response.body() != null ? response.body().string() : "";
                    log.error("DeSec get error {}: {}", response.code(), responseBody);
                    throw new DesecException("DeSec get error " + response.code() + ": " + responseBody);
                }
            } finally {
                response.close();
            }
        } catch (IOException e) {
            log.error("DeSec get request failed", e);
            throw new DesecException("DeSec get request failed: " + e.getMessage(), e);
        }
    }

    /**
     * Get all DNS records for the domain.
     */
    public List<DnsRecord> getAllRecords() throws DesecException {
        String fullDomain = getFullDomain();
        String url = BASE_URL + "/domains/" + fullDomain + "/rrsets/";

        Request request = new Request.Builder()
                .url(url)
                .header("Authorization", "Token " + apiToken)
                .get()
                .build();

        try (Response response = httpClient.newCall(request).execute()) {
            if (response.isSuccessful()) {
                String responseBody = response.body() != null ? response.body().string() : "";
                return objectMapper.readValue(responseBody, new TypeReference<List<DnsRecord>>() {});
            } else {
                String responseBody = response.body() != null ? response.body().string() : "";
                log.error("DeSec list error {}: {}", response.code(), responseBody);
                throw new DesecException("DeSec list error " + response.code() + ": " + responseBody);
            }
        } catch (IOException e) {
            log.error("DeSec list request failed", e);
            throw new DesecException("DeSec list request failed: " + e.getMessage(), e);
        }
    }

    /**
     * Verify API connectivity and token validity.
     */
    public boolean testConnection() {
        String url = BASE_URL + "/domains/" + getFullDomain() + "/";

        Request request = new Request.Builder()
                .url(url)
                .header("Authorization", "Token " + apiToken)
                .get()
                .build();

        try (Response response = httpClient.newCall(request).execute()) {
            if (response.isSuccessful()) {
                log.info("DeSec connection test successful for domain: {}", getFullDomain());
                return true;
            } else {
                log.warn("DeSec connection test failed: {} {}", response.code(), response.message());
                return false;
            }
        } catch (IOException e) {
            log.error("DeSec connection test failed", e);
            return false;
        }
    }

    // ==================== Helper Methods ====================

    /**
     * Execute HTTP request with retry logic for rate limiting (429 errors).
     * Parses the "Expected available in X seconds" from DeSec response.
     */
    private Response executeWithRetry(Request request) throws IOException, DesecException {
        int retryCount = 0;
        Response response = null;

        while (retryCount <= MAX_RETRIES) {
            try {
                response = httpClient.newCall(request).execute();

                // If not rate limited, return the response
                if (response.code() != 429) {
                    return response;
                }

                // Parse the retry delay from DeSec response
                String responseBody = response.body() != null ? response.body().string() : "";
                response.close();

                int waitSeconds = parseRetryDelay(responseBody);
                if (waitSeconds <= 0) {
                    waitSeconds = (int) Math.pow(2, retryCount) * (BASE_RETRY_DELAY_MS / 1000);
                }

                // Add a small buffer to the wait time
                waitSeconds += 2;

                log.warn("DeSec rate limited (429). Waiting {} seconds before retry {}/{}",
                        waitSeconds, retryCount + 1, MAX_RETRIES);

                try {
                    Thread.sleep(waitSeconds * 1000L);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new DesecException("Interrupted while waiting for rate limit", e);
                }

                retryCount++;

            } catch (IOException e) {
                if (response != null) {
                    response.close();
                }
                if (retryCount >= MAX_RETRIES) {
                    throw e;
                }
                retryCount++;
                log.warn("DeSec request failed, retrying {}/{}: {}", retryCount, MAX_RETRIES, e.getMessage());

                try {
                    Thread.sleep(BASE_RETRY_DELAY_MS * retryCount);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw new DesecException("Interrupted while retrying", ie);
                }
            }
        }

        throw new DesecException("Max retries exceeded for DeSec API call");
    }

    /**
     * Parse the retry delay from DeSec's 429 response.
     * Example: {"detail":"Request was throttled. Expected available in 13 seconds."}
     */
    private int parseRetryDelay(String responseBody) {
        try {
            // Look for "in X seconds" pattern
            java.util.regex.Pattern pattern = java.util.regex.Pattern.compile("in (\\d+) seconds?");
            java.util.regex.Matcher matcher = pattern.matcher(responseBody);
            if (matcher.find()) {
                return Integer.parseInt(matcher.group(1));
            }
        } catch (Exception e) {
            log.debug("Could not parse retry delay from response: {}", responseBody);
        }
        return -1;
    }

    private String ensureTrailingDot(String hostname) {
        if (hostname == null || hostname.isEmpty()) {
            return hostname;
        }
        return hostname.endsWith(".") ? hostname : hostname + ".";
    }

    // ==================== Data Classes ====================

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class DnsRecord {
        @JsonProperty("subname")
        public String subname;

        @JsonProperty("type")
        public String type;

        @JsonProperty("records")
        public List<String> records;

        @JsonProperty("ttl")
        public int ttl;

        @JsonProperty("created")
        public String created;

        @JsonProperty("touched")
        public String touched;

        @JsonProperty("domain")
        public String domain;

        @JsonProperty("name")
        public String name;

        @Override
        public String toString() {
            return "DnsRecord{" +
                    "subname='" + subname + '\'' +
                    ", type='" + type + '\'' +
                    ", records=" + records +
                    ", ttl=" + ttl +
                    '}';
        }
    }

    private static class RecordRequest {
        @JsonProperty("subname")
        public String subname;

        @JsonProperty("type")
        public String type;

        @JsonProperty("records")
        public List<String> records;

        @JsonProperty("ttl")
        public int ttl;
    }

    public static class DesecException extends Exception {
        public DesecException(String message) {
            super(message);
        }

        public DesecException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
