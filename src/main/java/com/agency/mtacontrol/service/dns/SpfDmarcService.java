package com.agency.mtacontrol.service.dns;

import com.agency.mtacontrol.model.Credentials;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.ObjectMapper;
import okhttp3.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

/**
 * Service for managing SPF and DMARC DNS TXT records.
 *
 * Supports:
 * - Cloudflare
 * - Namecheap
 * - GoDaddy
 *
 * SPF Record Format:
 * - Type: TXT
 * - Name: @ (root domain) or subdomain
 * - Value: "v=spf1 ip4:1.2.3.4 ip4:5.6.7.8 -all"
 *
 * DMARC Record Format:
 * - Type: TXT
 * - Name: _dmarc
 * - Value: "v=DMARC1; p=reject; rua=mailto:dmarc@domain.com"
 */
public class SpfDmarcService {

    private static final Logger log = LoggerFactory.getLogger(SpfDmarcService.class);

    private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");

    private final OkHttpClient httpClient;
    private final ObjectMapper objectMapper;

    public SpfDmarcService() {
        this.objectMapper = new ObjectMapper();
        this.httpClient = new OkHttpClient.Builder()
                .connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                .build();
    }

    // ==================== SPF Record Management ====================

    /**
     * Generate SPF record value from list of IP addresses.
     *
     * @param ips List of public IPv4 addresses
     * @param includeA Include "a" mechanism (domain's A record)
     * @param includeMx Include "mx" mechanism (domain's MX servers)
     * @param policy SPF policy: "~all" (softfail), "-all" (fail), "?all" (neutral)
     * @return SPF record value string
     */
    public String generateSpfRecord(List<String> ips, boolean includeA, boolean includeMx, String policy) {
        StringBuilder spf = new StringBuilder("v=spf1");

        if (includeA) {
            spf.append(" a");
        }

        if (includeMx) {
            spf.append(" mx");
        }

        // Add IP addresses
        for (String ip : ips) {
            if (ip != null && !ip.isEmpty() && isValidIpv4(ip)) {
                spf.append(" ip4:").append(ip);
            }
        }

        // Add policy
        spf.append(" ").append(policy != null ? policy : "-all");

        return spf.toString();
    }

    /**
     * Generate SPF record with default settings (no a/mx, strict policy).
     */
    public String generateSpfRecord(List<String> ips) {
        return generateSpfRecord(ips, false, false, "-all");
    }

    /**
     * Parse existing SPF record to extract IPs.
     */
    public List<String> parseSpfIps(String spfRecord) {
        List<String> ips = new ArrayList<>();
        if (spfRecord == null || !spfRecord.startsWith("v=spf1")) {
            return ips;
        }

        String[] parts = spfRecord.split("\\s+");
        for (String part : parts) {
            if (part.startsWith("ip4:")) {
                String ip = part.substring(4);
                // Handle CIDR notation
                if (ip.contains("/")) {
                    ip = ip.substring(0, ip.indexOf("/"));
                }
                ips.add(ip);
            }
        }

        return ips;
    }

    // ==================== DMARC Record Management ====================

    /**
     * Generate DMARC record value.
     *
     * @param policy DMARC policy: "none", "quarantine", "reject"
     * @param ruaEmail Email for aggregate reports (can be null)
     * @param rufEmail Email for forensic reports (can be null)
     * @param pct Percentage of messages to apply policy (0-100)
     * @param subdomainPolicy Policy for subdomains (can be null to inherit)
     * @return DMARC record value string
     */
    public String generateDmarcRecord(String policy, String ruaEmail, String rufEmail,
                                       Integer pct, String subdomainPolicy) {
        StringBuilder dmarc = new StringBuilder("v=DMARC1; p=").append(policy != null ? policy : "reject");

        if (subdomainPolicy != null && !subdomainPolicy.isEmpty()) {
            dmarc.append("; sp=").append(subdomainPolicy);
        }

        if (pct != null && pct < 100) {
            dmarc.append("; pct=").append(pct);
        }

        if (ruaEmail != null && !ruaEmail.isEmpty()) {
            dmarc.append("; rua=mailto:").append(ruaEmail);
        }

        if (rufEmail != null && !rufEmail.isEmpty()) {
            dmarc.append("; ruf=mailto:").append(rufEmail);
        }

        return dmarc.toString();
    }

    /**
     * Generate simple DMARC record with reject policy.
     */
    public String generateDmarcRecord(String policy) {
        return generateDmarcRecord(policy, null, null, null, null);
    }

    // ==================== Cloudflare TXT Records ====================

    /**
     * Set SPF record via Cloudflare API.
     */
    public boolean setSpfRecordCloudflare(Credentials.CloudflareCredentials credentials,
                                           String domain, List<String> ips,
                                           boolean includeA, boolean includeMx, String policy) throws DnsException {
        return setSpfRecordCloudflare(credentials, domain, ips, includeA, includeMx, policy, "@");
    }

    /**
     * Set SPF record via Cloudflare API with custom hostname.
     */
    public boolean setSpfRecordCloudflare(Credentials.CloudflareCredentials credentials,
                                           String domain, List<String> ips,
                                           boolean includeA, boolean includeMx, String policy,
                                           String hostname) throws DnsException {
        String spfValue = generateSpfRecord(ips, includeA, includeMx, policy);
        String recordName = (hostname == null || hostname.isEmpty()) ? "@" : hostname;
        return setTxtRecordCloudflare(credentials, recordName, spfValue);
    }

    /**
     * Set DMARC record via Cloudflare API.
     */
    public boolean setDmarcRecordCloudflare(Credentials.CloudflareCredentials credentials,
                                             String policy, String ruaEmail) throws DnsException {
        String dmarcValue = generateDmarcRecord(policy, ruaEmail, null, null, null);
        return setTxtRecordCloudflare(credentials, "_dmarc", dmarcValue);
    }

    /**
     * Set a TXT record via Cloudflare API.
     * Cloudflare TXT record content must be wrapped in quotation marks.
     */
    public boolean setTxtRecordCloudflare(Credentials.CloudflareCredentials credentials,
                                           String hostname, String value) throws DnsException {
        String zoneId = credentials.getZoneId();
        String zoneName = credentials.getZoneName();
        String apiToken = credentials.getApiToken();

        String fqdn = hostname.equals("@") ? zoneName : hostname + "." + zoneName;

        // Wrap value in quotes for Cloudflare TXT records
        String quotedValue = "\"" + value + "\"";
        log.info("Cloudflare: Setting TXT record {} = {}", fqdn, quotedValue);

        // Check if record exists
        TxtRecordInfo existing = getTxtRecordCloudflare(credentials, hostname);

        try {
            String jsonBody = String.format(
                "{\"type\":\"TXT\",\"name\":\"%s\",\"content\":\"%s\",\"ttl\":3600}",
                fqdn, escapeJson(quotedValue)
            );

            Request.Builder requestBuilder = new Request.Builder()
                    .header("Authorization", "Bearer " + apiToken)
                    .header("Content-Type", "application/json");

            Request request;
            String url;
            if (existing != null) {
                // Update existing record
                url = "https://api.cloudflare.com/client/v4/zones/" + zoneId + "/dns_records/" + existing.id;
                request = requestBuilder.url(url).put(RequestBody.create(jsonBody, JSON)).build();
            } else {
                // Create new record
                url = "https://api.cloudflare.com/client/v4/zones/" + zoneId + "/dns_records";
                request = requestBuilder.url(url).post(RequestBody.create(jsonBody, JSON)).build();
            }

            try (Response response = httpClient.newCall(request).execute()) {
                String responseBody = response.body() != null ? response.body().string() : "";

                if (response.isSuccessful()) {
                    log.info("Cloudflare: TXT record {} set successfully", fqdn);
                    return true;
                } else {
                    throw new DnsException("Cloudflare API error " + response.code() + ": " + responseBody);
                }
            }
        } catch (IOException e) {
            throw new DnsException("Cloudflare request failed: " + e.getMessage(), e);
        }
    }

    /**
     * Callback interface for tracking progress of operations.
     */
    public interface ProgressCallback {
        void onProgress(String message, boolean success);
    }

    /**
     * Set A records via Cloudflare API for multiple IPs.
     * Creates an A record for each IP address with the specified hostname.
     *
     * @param credentials Cloudflare credentials
     * @param hostname Record name (@ for root or subdomain like "mail")
     * @param ips List of IPv4 addresses
     * @return Number of A records successfully created
     */
    public int setARecordsCloudflare(Credentials.CloudflareCredentials credentials,
                                      String hostname, List<String> ips) throws DnsException {
        return setARecordsCloudflare(credentials, hostname, ips, null);
    }

    /**
     * Set A records via Cloudflare API for multiple IPs with progress tracking.
     * Creates an A record for each IP address with the specified hostname.
     *
     * @param credentials Cloudflare credentials
     * @param hostname Record name (@ for root or subdomain like "mail")
     * @param ips List of IPv4 addresses
     * @param callback Optional callback for progress updates
     * @return Number of A records successfully created
     */
    public int setARecordsCloudflare(Credentials.CloudflareCredentials credentials,
                                      String hostname, List<String> ips,
                                      ProgressCallback callback) throws DnsException {
        String zoneId = credentials.getZoneId();
        String zoneName = credentials.getZoneName();
        String apiToken = credentials.getApiToken();

        String fqdn = hostname.equals("@") ? zoneName : hostname + "." + zoneName;
        log.info("Cloudflare: Setting {} A records for {}", ips.size(), fqdn);

        int successCount = 0;
        int index = 0;

        for (String ip : ips) {
            index++;
            if (ip == null || ip.isEmpty() || !isValidIpv4(ip)) {
                log.warn("Skipping invalid IP: {}", ip);
                if (callback != null) {
                    callback.onProgress("  [" + index + "/" + ips.size() + "] Skipping invalid IP: " + ip, false);
                }
                continue;
            }

            try {
                String jsonBody = String.format(
                    "{\"type\":\"A\",\"name\":\"%s\",\"content\":\"%s\",\"ttl\":3600,\"proxied\":false}",
                    fqdn, ip
                );

                String url = "https://api.cloudflare.com/client/v4/zones/" + zoneId + "/dns_records";

                Request request = new Request.Builder()
                        .url(url)
                        .header("Authorization", "Bearer " + apiToken)
                        .header("Content-Type", "application/json")
                        .post(RequestBody.create(jsonBody, JSON))
                        .build();

                try (Response response = httpClient.newCall(request).execute()) {
                    String responseBody = response.body() != null ? response.body().string() : "";

                    if (response.isSuccessful()) {
                        successCount++;
                        log.debug("Cloudflare: A record {} -> {} created successfully", fqdn, ip);
                        if (callback != null) {
                            callback.onProgress("[" + index + "/" + ips.size() + "] A " + fqdn + " -> " + ip, true);
                        }
                    } else {
                        // Extract error message from Cloudflare response
                        String errorMsg = extractCloudflareError(responseBody, response.code());
                        log.warn("Cloudflare: Failed to create A record {} -> {}: {}", fqdn, ip, errorMsg);
                        if (callback != null) {
                            callback.onProgress("[" + index + "/" + ips.size() + "] A " + fqdn + " -> " + ip + " ✗ (" + errorMsg + ")", false);
                        }
                    }
                }
            } catch (IOException e) {
                log.warn("Cloudflare: Failed to create A record {} -> {}: {}", fqdn, ip, e.getMessage());
                if (callback != null) {
                    callback.onProgress("  [" + index + "/" + ips.size() + "] A " + fqdn + " -> " + ip + " ✗ (" + e.getMessage() + ")", false);
                }
            }
        }

        log.info("Cloudflare: Created {}/{} A records for {}", successCount, ips.size(), fqdn);
        return successCount;
    }

    /**
     * Get existing TXT record from Cloudflare.
     */
    public TxtRecordInfo getTxtRecordCloudflare(Credentials.CloudflareCredentials credentials,
                                                  String hostname) throws DnsException {
        String zoneId = credentials.getZoneId();
        String zoneName = credentials.getZoneName();
        String apiToken = credentials.getApiToken();

        String fqdn = hostname.equals("@") ? zoneName : hostname + "." + zoneName;

        String url = "https://api.cloudflare.com/client/v4/zones/" + zoneId +
                     "/dns_records?type=TXT&name=" + fqdn;

        Request request = new Request.Builder()
                .url(url)
                .header("Authorization", "Bearer " + apiToken)
                .get()
                .build();

        try (Response response = httpClient.newCall(request).execute()) {
            String responseBody = response.body() != null ? response.body().string() : "";

            if (response.isSuccessful()) {
                CloudflareResponse cfResponse = objectMapper.readValue(responseBody, CloudflareResponse.class);
                if (cfResponse.result != null && !cfResponse.result.isEmpty()) {
                    CloudflareRecord record = cfResponse.result.get(0);
                    return new TxtRecordInfo(record.id, record.name, record.content);
                }
                return null;
            } else if (response.code() == 404) {
                return null;
            } else {
                throw new DnsException("Cloudflare get TXT error " + response.code() + ": " + responseBody);
            }
        } catch (IOException e) {
            throw new DnsException("Cloudflare request failed: " + e.getMessage(), e);
        }
    }

    /**
     * Delete all existing A and TXT records from Cloudflare zone.
     * This is used to wipe the zone before adding new records.
     *
     * @param credentials Cloudflare credentials
     * @return WipeResult with counts of deleted records
     */
    public WipeResult wipeExistingRecordsCloudflare(Credentials.CloudflareCredentials credentials) throws DnsException {
        String zoneId = credentials.getZoneId();
        String apiToken = credentials.getApiToken();

        WipeResult result = new WipeResult();
        log.info("Cloudflare: Wiping {} record types from zone {}",
                String.join(",", WIPE_RECORD_TYPES), zoneId);

        try {
            // Collect records for every type we intend to wipe.
            java.util.Map<String, List<CloudflareRecord>> byType = new java.util.LinkedHashMap<>();
            List<CloudflareRecord> allRecords = new ArrayList<>();
            for (String type : WIPE_RECORD_TYPES) {
                try {
                    List<CloudflareRecord> recs = listRecordsByType(zoneId, apiToken, type);
                    byType.put(type, recs);
                    allRecords.addAll(recs);
                    if ("A".equals(type)) result.aRecordsFound = recs.size();
                    else if ("TXT".equals(type)) result.txtRecordsFound = recs.size();
                    else result.otherTypes.put(type, new int[] { recs.size(), 0 });
                } catch (Exception typeEx) {
                    log.warn("Cloudflare: failed to list {} records: {}", type, typeEx.getMessage());
                }
            }

            if (!allRecords.isEmpty()) {
                ExecutorService executor = com.agency.mtacontrol.service.ThreadPoolManager.get().ioPool();
                java.util.Map<String, AtomicInteger> deletedByType = new java.util.concurrent.ConcurrentHashMap<>();
                for (String t : WIPE_RECORD_TYPES) deletedByType.put(t, new AtomicInteger(0));

                List<CompletableFuture<Void>> futures = new ArrayList<>();
                for (CloudflareRecord record : allRecords) {
                    CompletableFuture<Void> future = CompletableFuture.runAsync(() -> {
                        if (deleteCloudflareRecord(zoneId, apiToken, record.id)) {
                            AtomicInteger counter = deletedByType.get(record.type);
                            if (counter != null) counter.incrementAndGet();
                            log.debug("Deleted {} record: {} -> {}", record.type, record.name, record.content);
                        }
                    }, executor);
                    futures.add(future);
                }

                try {
                    CompletableFuture.allOf(futures.toArray(new CompletableFuture[0]))
                            .get(120, java.util.concurrent.TimeUnit.SECONDS);
                } catch (java.util.concurrent.TimeoutException tex) {
                    log.warn("Cloudflare wipe timed out after 120s");
                } catch (Exception ex) {
                    log.warn("Cloudflare wipe error", ex);
                }

                result.aRecordsDeleted = deletedByType.get("A").get();
                result.txtRecordsDeleted = deletedByType.get("TXT").get();
                for (String t : WIPE_RECORD_TYPES) {
                    if ("A".equals(t) || "TXT".equals(t)) continue;
                    int[] v = result.otherTypes.get(t);
                    if (v != null) v[1] = deletedByType.get(t).get();
                }
            }

            result.success = true;
            log.info("Cloudflare wipe: {}", result.summary());

        } catch (Exception e) {
            result.error = e.getMessage();
            log.error("Failed to wipe Cloudflare records: {}", e.getMessage());
            throw new DnsException("Failed to wipe records: " + e.getMessage(), e);
        }

        return result;
    }

    /**
     * List all DNS records of a specific type from Cloudflare.
     */
    private List<CloudflareRecord> listRecordsByType(String zoneId, String apiToken, String type) throws DnsException {
        List<CloudflareRecord> allRecords = new ArrayList<>();
        int page = 1;
        int perPage = 100;

        try {
            while (true) {
                String url = String.format(
                        "https://api.cloudflare.com/client/v4/zones/%s/dns_records?type=%s&page=%d&per_page=%d",
                        zoneId, type, page, perPage);

                Request request = new Request.Builder()
                        .url(url)
                        .header("Authorization", "Bearer " + apiToken)
                        .get()
                        .build();

                try (Response response = httpClient.newCall(request).execute()) {
                    String responseBody = response.body() != null ? response.body().string() : "";

                    if (response.isSuccessful()) {
                        CloudflareResponse cfResponse = objectMapper.readValue(responseBody, CloudflareResponse.class);
                        if (cfResponse.result != null && !cfResponse.result.isEmpty()) {
                            allRecords.addAll(cfResponse.result);
                            if (cfResponse.result.size() < perPage) {
                                break; // No more pages
                            }
                            page++;
                        } else {
                            break;
                        }
                    } else {
                        throw new DnsException("Cloudflare list records error " + response.code() + ": " + responseBody);
                    }
                }
            }
        } catch (IOException e) {
            throw new DnsException("Cloudflare list records failed: " + e.getMessage(), e);
        }

        return allRecords;
    }

    /**
     * Delete a single DNS record from Cloudflare.
     */
    private boolean deleteCloudflareRecord(String zoneId, String apiToken, String recordId) {
        String url = "https://api.cloudflare.com/client/v4/zones/" + zoneId + "/dns_records/" + recordId;

        Request request = new Request.Builder()
                .url(url)
                .header("Authorization", "Bearer " + apiToken)
                .delete()
                .build();

        try (Response response = httpClient.newCall(request).execute()) {
            return response.isSuccessful();
        } catch (IOException e) {
            log.warn("Failed to delete Cloudflare record {}: {}", recordId, e.getMessage());
            return false;
        }
    }

    /**
     * Result of wiping existing records.
     */
    public static class WipeResult {
        public boolean success;
        public int aRecordsFound;
        public int aRecordsDeleted;
        public int txtRecordsFound;
        public int txtRecordsDeleted;
        /** Counts for every other type actually wiped (MX, CNAME, AAAA, SRV).
         *  Keyed by record type, value = {found, deleted}. */
        public java.util.Map<String, int[]> otherTypes = new java.util.LinkedHashMap<>();
        public String error;

        public int getTotalDeleted() {
            int total = aRecordsDeleted + txtRecordsDeleted;
            for (int[] v : otherTypes.values()) total += v[1];
            return total;
        }

        public int getTotalFound() {
            int total = aRecordsFound + txtRecordsFound;
            for (int[] v : otherTypes.values()) total += v[0];
            return total;
        }

        /** Human-readable summary: "3 A · 2 TXT · 1 MX deleted". */
        public String summary() {
            StringBuilder sb = new StringBuilder();
            if (aRecordsDeleted > 0) sb.append(aRecordsDeleted).append(" A");
            if (txtRecordsDeleted > 0) {
                if (sb.length() > 0) sb.append(" · ");
                sb.append(txtRecordsDeleted).append(" TXT");
            }
            for (java.util.Map.Entry<String, int[]> e : otherTypes.entrySet()) {
                if (e.getValue()[1] > 0) {
                    if (sb.length() > 0) sb.append(" · ");
                    sb.append(e.getValue()[1]).append(' ').append(e.getKey());
                }
            }
            return sb.length() == 0 ? "nothing to wipe" : sb + " deleted";
        }
    }

    /** Record types we wipe before applying new SPF/DMARC. We intentionally
     *  skip NS and SOA — they're required for DNS to function at all. Everything
     *  else the user may have set (A, AAAA, TXT, MX, CNAME, SRV) is fair game
     *  for a clean-slate reset. */
    private static final String[] WIPE_RECORD_TYPES = { "A", "AAAA", "TXT", "MX", "CNAME", "SRV" };

    /**
     * Delete all existing A and TXT records from DeSec domain using parallel execution.
     *
     * @param credentials DeSec credentials
     * @param domain Domain name
     * @return WipeResult with counts of deleted records
     */
    public WipeResult wipeExistingRecordsDesec(Credentials.DesecCredentials credentials, String domain) throws DnsException {
        WipeResult result = new WipeResult();
        log.info("DeSec: Wiping existing A and TXT records from domain {}", domain);

        try {
            DesecDnsService desecService = new DesecDnsService(credentials.getApiToken(), domain);
            List<DesecDnsService.DnsRecord> allRecords = desecService.getAllRecords();

            java.util.Set<String> targetTypes = new java.util.LinkedHashSet<>(java.util.Arrays.asList(WIPE_RECORD_TYPES));
            List<DesecDnsService.DnsRecord> toDelete = allRecords.stream()
                    .filter(r -> targetTypes.contains(r.type))
                    .collect(Collectors.toList());

            // Count per-type before delete
            for (DesecDnsService.DnsRecord r : toDelete) {
                if ("A".equals(r.type)) result.aRecordsFound++;
                else if ("TXT".equals(r.type)) result.txtRecordsFound++;
                else result.otherTypes.computeIfAbsent(r.type, k -> new int[2])[0]++;
            }

            if (!toDelete.isEmpty()) {
                ExecutorService executor = com.agency.mtacontrol.service.ThreadPoolManager.get().ioPool();
                java.util.Map<String, AtomicInteger> deletedByType = new java.util.concurrent.ConcurrentHashMap<>();
                for (String t : WIPE_RECORD_TYPES) deletedByType.put(t, new AtomicInteger(0));

                List<CompletableFuture<Void>> futures = new ArrayList<>();
                for (DesecDnsService.DnsRecord record : toDelete) {
                    CompletableFuture<Void> future = CompletableFuture.runAsync(() -> {
                        try {
                            boolean deleted = desecService.deleteRecord(record.subname, record.type);
                            if (deleted) {
                                AtomicInteger counter = deletedByType.get(record.type);
                                if (counter != null) counter.incrementAndGet();
                                log.debug("Deleted DeSec {} record: {}", record.type, record.subname);
                            }
                            Thread.sleep(50);
                        } catch (Exception e) {
                            log.warn("Failed to delete DeSec record {}: {}", record.subname, e.getMessage());
                        }
                    }, executor);
                    futures.add(future);
                }

                try {
                    CompletableFuture.allOf(futures.toArray(new CompletableFuture[0]))
                            .get(120, java.util.concurrent.TimeUnit.SECONDS);
                } catch (java.util.concurrent.TimeoutException tex) {
                    log.warn("DeSec wipe timed out after 120s");
                } catch (Exception ex) {
                    log.warn("DeSec wipe error", ex);
                }

                result.aRecordsDeleted = deletedByType.get("A").get();
                result.txtRecordsDeleted = deletedByType.get("TXT").get();
                for (String t : WIPE_RECORD_TYPES) {
                    if ("A".equals(t) || "TXT".equals(t)) continue;
                    int[] v = result.otherTypes.get(t);
                    if (v != null) v[1] = deletedByType.get(t).get();
                }
            }

            result.success = true;
            log.info("DeSec wipe ({}): {}", domain, result.summary());

        } catch (Exception e) {
            result.error = e.getMessage();
            log.error("Failed to wipe DeSec records: {}", e.getMessage());
            throw new DnsException("Failed to wipe DeSec records: " + e.getMessage(), e);
        }

        return result;
    }

    /**
     * Generic wipe method that routes to the appropriate provider.
     *
     * @param provider DNS provider name
     * @param credentials Credentials object
     * @param domain Domain name (for providers that need it)
     * @return WipeResult
     */
    public WipeResult wipeExistingRecords(String provider, Object credentials, String domain) throws DnsException {
        return switch (provider) {
            case "Cloudflare" -> {
                if (credentials instanceof Credentials.CloudflareCredentials cf) {
                    yield wipeExistingRecordsCloudflare(cf);
                }
                throw new DnsException("Invalid Cloudflare credentials");
            }
            case "DeSec" -> {
                if (credentials instanceof Credentials.DesecCredentials ds) {
                    yield wipeExistingRecordsDesec(ds, domain);
                }
                throw new DnsException("Invalid DeSec credentials");
            }
            case "GoDaddy" -> {
                if (credentials instanceof Credentials.GodaddyCredentials gd) {
                    yield wipeExistingRecordsGodaddy(gd, domain);
                }
                throw new DnsException("Invalid GoDaddy credentials");
            }
            case "Namecheap" -> {
                if (credentials instanceof Credentials.NamecheapCredentials nc) {
                    yield wipeExistingRecordsNamecheap(nc, domain);
                }
                throw new DnsException("Invalid Namecheap credentials");
            }
            default -> throw new DnsException("Wipe not supported for provider: " + provider);
        };
    }

    // ==================== GoDaddy TXT Records ====================

    /**
     * Set SPF record via GoDaddy API.
     */
    public boolean setSpfRecordGodaddy(Credentials.GodaddyCredentials credentials, String domain,
                                        List<String> ips, boolean includeA, boolean includeMx,
                                        String policy) throws DnsException {
        return setSpfRecordGodaddy(credentials, domain, ips, includeA, includeMx, policy, "@");
    }

    /**
     * Set SPF record via GoDaddy API with custom hostname.
     */
    public boolean setSpfRecordGodaddy(Credentials.GodaddyCredentials credentials, String domain,
                                        List<String> ips, boolean includeA, boolean includeMx,
                                        String policy, String hostname) throws DnsException {
        String spfValue = generateSpfRecord(ips, includeA, includeMx, policy);
        String recordName = (hostname == null || hostname.isEmpty()) ? "@" : hostname;
        return setTxtRecordGodaddy(credentials, domain, recordName, spfValue);
    }

    /**
     * Set DMARC record via GoDaddy API.
     */
    public boolean setDmarcRecordGodaddy(Credentials.GodaddyCredentials credentials, String domain,
                                          String policy, String ruaEmail) throws DnsException {
        String dmarcValue = generateDmarcRecord(policy, ruaEmail, null, null, null);
        return setTxtRecordGodaddy(credentials, domain, "_dmarc", dmarcValue);
    }

    /**
     * Set a TXT record via GoDaddy API.
     */
    public boolean setTxtRecordGodaddy(Credentials.GodaddyCredentials credentials, String domain,
                                        String hostname, String value) throws DnsException {
        String apiKey = credentials.getApiKey();
        String apiSecret = credentials.getApiSecret();

        log.info("GoDaddy: Setting TXT record {}.{} = {}", hostname, domain, value);

        try {
            // GoDaddy uses PUT to replace all records of the same type/name
            String jsonBody = String.format("[{\"data\":\"%s\",\"ttl\":3600}]", escapeJson(value));

            String url = "https://api.godaddy.com/v1/domains/" + domain + "/records/TXT/" + hostname;

            Request request = new Request.Builder()
                    .url(url)
                    .header("Authorization", "sso-key " + apiKey + ":" + apiSecret)
                    .header("Content-Type", "application/json")
                    .put(RequestBody.create(jsonBody, JSON))
                    .build();

            try (Response response = httpClient.newCall(request).execute()) {
                String responseBody = response.body() != null ? response.body().string() : "";

                if (response.isSuccessful()) {
                    log.info("GoDaddy: TXT record {}.{} set successfully", hostname, domain);
                    return true;
                } else {
                    throw new DnsException("GoDaddy API error " + response.code() + ": " + responseBody);
                }
            }
        } catch (IOException e) {
            throw new DnsException("GoDaddy request failed: " + e.getMessage(), e);
        }
    }

    /**
     * Get existing TXT record from GoDaddy.
     */
    public TxtRecordInfo getTxtRecordGodaddy(Credentials.GodaddyCredentials credentials,
                                              String domain, String hostname) throws DnsException {
        String apiKey = credentials.getApiKey();
        String apiSecret = credentials.getApiSecret();

        String url = "https://api.godaddy.com/v1/domains/" + domain + "/records/TXT/" + hostname;

        Request request = new Request.Builder()
                .url(url)
                .header("Authorization", "sso-key " + apiKey + ":" + apiSecret)
                .get()
                .build();

        try (Response response = httpClient.newCall(request).execute()) {
            String responseBody = response.body() != null ? response.body().string() : "";

            if (response.isSuccessful()) {
                List<GodaddyRecord> records = objectMapper.readValue(responseBody,
                        objectMapper.getTypeFactory().constructCollectionType(List.class, GodaddyRecord.class));
                if (records != null && !records.isEmpty()) {
                    GodaddyRecord record = records.get(0);
                    return new TxtRecordInfo(null, hostname, record.data);
                }
                return null;
            } else if (response.code() == 404) {
                return null;
            } else {
                throw new DnsException("GoDaddy get TXT error " + response.code() + ": " + responseBody);
            }
        } catch (IOException e) {
            throw new DnsException("GoDaddy request failed: " + e.getMessage(), e);
        }
    }

    /**
     * Wipe existing A and TXT records from a GoDaddy domain.
     * Uses parallel execution for speed.
     */
    public WipeResult wipeExistingRecordsGodaddy(Credentials.GodaddyCredentials credentials, String domain) throws DnsException {
        String apiKey = credentials.getApiKey();
        String apiSecret = credentials.getApiSecret();

        log.info("GoDaddy: Wiping existing records for domain {}", domain);
        WipeResult result = new WipeResult();

        try {
            // Get all records for the domain
            String url = "https://api.godaddy.com/v1/domains/" + domain + "/records";
            Request request = new Request.Builder()
                    .url(url)
                    .header("Authorization", "sso-key " + apiKey + ":" + apiSecret)
                    .get()
                    .build();

            List<GodaddyRecord> allRecords;
            try (Response response = httpClient.newCall(request).execute()) {
                String responseBody = response.body() != null ? response.body().string() : "";
                if (!response.isSuccessful()) {
                    throw new DnsException("GoDaddy list records error " + response.code() + ": " + responseBody);
                }
                allRecords = objectMapper.readValue(responseBody,
                        objectMapper.getTypeFactory().constructCollectionType(List.class, GodaddyRecord.class));
            }

            // Group records by type so we delete every configured type.
            java.util.Set<String> targetTypes = new java.util.LinkedHashSet<>(java.util.Arrays.asList(WIPE_RECORD_TYPES));
            java.util.Map<String, List<GodaddyRecord>> byType = new java.util.LinkedHashMap<>();
            for (String t : WIPE_RECORD_TYPES) byType.put(t, new ArrayList<>());
            for (GodaddyRecord r : allRecords) {
                if (targetTypes.contains(r.type)) byType.get(r.type).add(r);
            }

            // Seed found counts
            result.aRecordsFound = byType.get("A").size();
            result.txtRecordsFound = byType.get("TXT").size();
            for (String t : WIPE_RECORD_TYPES) {
                if ("A".equals(t) || "TXT".equals(t)) continue;
                int f = byType.get(t).size();
                if (f > 0) result.otherTypes.put(t, new int[] { f, 0 });
            }
            int totalFound = result.getTotalFound();
            log.info("GoDaddy: Found {} records to wipe across {} types", totalFound, targetTypes.size());

            if (totalFound == 0) {
                result.success = true;
                return result;
            }

            ExecutorService executor = com.agency.mtacontrol.service.ThreadPoolManager.get().ioPool();
            java.util.Map<String, AtomicInteger> deletedByType = new java.util.concurrent.ConcurrentHashMap<>();
            for (String t : WIPE_RECORD_TYPES) deletedByType.put(t, new AtomicInteger(0));
            List<CompletableFuture<Void>> futures = new ArrayList<>();

            // GoDaddy deletes by type+name, covering all records with that name/type.
            for (String type : WIPE_RECORD_TYPES) {
                List<GodaddyRecord> typeRecords = byType.get(type);
                if (typeRecords.isEmpty()) continue;
                Set<String> names = typeRecords.stream().map(r -> r.name).collect(Collectors.toSet());
                for (String name : names) {
                    futures.add(CompletableFuture.runAsync(() -> {
                        try {
                            String deleteUrl = "https://api.godaddy.com/v1/domains/" + domain
                                    + "/records/" + type + "/" + name;
                            Request delReq = new Request.Builder()
                                    .url(deleteUrl)
                                    .header("Authorization", "sso-key " + apiKey + ":" + apiSecret)
                                    .delete()
                                    .build();
                            try (Response resp = httpClient.newCall(delReq).execute()) {
                                if (resp.isSuccessful() || resp.code() == 404) {
                                    int count = (int) typeRecords.stream().filter(r -> r.name.equals(name)).count();
                                    deletedByType.get(type).addAndGet(count);
                                }
                            }
                        } catch (Exception e) {
                            log.warn("GoDaddy: Failed to delete {} record {}: {}", type, name, e.getMessage());
                        }
                    }, executor));
                }
            }

            try {
                CompletableFuture.allOf(futures.toArray(new CompletableFuture[0]))
                        .get(120, java.util.concurrent.TimeUnit.SECONDS);
            } catch (java.util.concurrent.TimeoutException tex) {
                log.warn("GoDaddy wipe timed out after 120s");
            } catch (Exception ex) {
                log.warn("GoDaddy wipe error", ex);
            }

            result.aRecordsDeleted = deletedByType.get("A").get();
            result.txtRecordsDeleted = deletedByType.get("TXT").get();
            for (String t : WIPE_RECORD_TYPES) {
                if ("A".equals(t) || "TXT".equals(t)) continue;
                int[] v = result.otherTypes.get(t);
                if (v != null) v[1] = deletedByType.get(t).get();
            }
            result.success = true;
            log.info("GoDaddy wipe ({}): {}", domain, result.summary());

        } catch (IOException e) {
            throw new DnsException("GoDaddy wipe failed: " + e.getMessage(), e);
        }

        return result;
    }

    // ==================== DeSec TXT Records ====================

    /**
     * Set SPF record via DeSec API.
     */
    public boolean setSpfRecordDesec(Credentials.DesecCredentials credentials, String domain,
                                      List<String> ips, boolean includeA, boolean includeMx,
                                      String policy) throws DnsException {
        return setSpfRecordDesec(credentials, domain, ips, includeA, includeMx, policy, "@");
    }

    /**
     * Set SPF record via DeSec API with custom hostname.
     */
    public boolean setSpfRecordDesec(Credentials.DesecCredentials credentials, String domain,
                                      List<String> ips, boolean includeA, boolean includeMx,
                                      String policy, String hostname) throws DnsException {
        String spfValue = generateSpfRecord(ips, includeA, includeMx, policy);
        String recordName = (hostname == null || hostname.isEmpty() || "@".equals(hostname)) ? "" : hostname;

        log.info("DeSec: Setting SPF record {}.{} = {}", recordName.isEmpty() ? "@" : recordName, domain, spfValue);

        try {
            DesecDnsService desecService = new DesecDnsService(credentials.getApiToken(), domain);
            return desecService.setTxtRecord(recordName, spfValue, 3600);
        } catch (Exception e) {
            log.error("DeSec SPF record failed", e);
            throw new DnsException("DeSec SPF error: " + e.getMessage(), e);
        }
    }

    /**
     * Set DMARC record via DeSec API.
     */
    public boolean setDmarcRecordDesec(Credentials.DesecCredentials credentials, String domain,
                                        String policy, String ruaEmail) throws DnsException {
        return setDmarcRecordDesec(credentials, domain, policy, ruaEmail, null, null, null);
    }

    /**
     * Set DMARC record via DeSec API with full options.
     */
    public boolean setDmarcRecordDesec(Credentials.DesecCredentials credentials, String domain,
                                        String policy, String ruaEmail, String rufEmail,
                                        Integer pct, String subdomainPolicy) throws DnsException {
        String dmarcValue = generateDmarcRecord(policy, ruaEmail, rufEmail, pct, subdomainPolicy);

        log.info("DeSec: Setting DMARC record _dmarc.{} = {}", domain, dmarcValue);

        try {
            DesecDnsService desecService = new DesecDnsService(credentials.getApiToken(), domain);
            return desecService.setTxtRecord("_dmarc", dmarcValue, 3600);
        } catch (Exception e) {
            log.error("DeSec DMARC record failed", e);
            throw new DnsException("DeSec DMARC error: " + e.getMessage(), e);
        }
    }

    // ==================== Namecheap TXT Records ====================

    /**
     * Set SPF record via Namecheap API.
     * Note: Namecheap requires getting all records and setting them together.
     */
    public boolean setSpfRecordNamecheap(Credentials.NamecheapCredentials credentials, String domain,
                                          List<String> ips, boolean includeA, boolean includeMx,
                                          String policy) throws DnsException {
        return setSpfRecordNamecheap(credentials, domain, ips, includeA, includeMx, policy, "@");
    }

    /**
     * Set SPF record via Namecheap API with custom hostname.
     */
    public boolean setSpfRecordNamecheap(Credentials.NamecheapCredentials credentials, String domain,
                                          List<String> ips, boolean includeA, boolean includeMx,
                                          String policy, String hostname) throws DnsException {
        String spfValue = generateSpfRecord(ips, includeA, includeMx, policy);
        String recordName = (hostname == null || hostname.isEmpty()) ? "@" : hostname;
        return setTxtRecordNamecheap(credentials, domain, recordName, spfValue);
    }

    /**
     * Set DMARC record via Namecheap API.
     */
    public boolean setDmarcRecordNamecheap(Credentials.NamecheapCredentials credentials, String domain,
                                            String policy, String ruaEmail) throws DnsException {
        String dmarcValue = generateDmarcRecord(policy, ruaEmail, null, null, null);
        return setTxtRecordNamecheap(credentials, domain, "_dmarc", dmarcValue);
    }

    /**
     * Set a TXT record via Namecheap API.
     * Namecheap API is complex - requires fetching all records and setting them all at once.
     */
    public boolean setTxtRecordNamecheap(Credentials.NamecheapCredentials credentials, String domain,
                                          String hostname, String value) throws DnsException {
        log.info("Namecheap: Setting TXT record {}.{} = {}", hostname, domain, value);

        // Parse SLD and TLD
        String sld, tld;
        int lastDot = domain.lastIndexOf('.');
        if (lastDot > 0) {
            tld = domain.substring(lastDot + 1);
            sld = domain.substring(0, lastDot);
        } else {
            throw new DnsException("Invalid domain format: " + domain);
        }

        try {
            // Get existing records
            List<NamecheapHostRecord> existingRecords = getNamecheapHostRecords(credentials, sld, tld);

            // Remove any existing TXT record with same name
            existingRecords.removeIf(r -> r.type.equalsIgnoreCase("TXT") &&
                    r.name.equalsIgnoreCase(hostname));

            // Add new TXT record
            NamecheapHostRecord newRecord = new NamecheapHostRecord();
            newRecord.name = hostname;
            newRecord.type = "TXT";
            newRecord.address = value;
            newRecord.ttl = 1800;
            existingRecords.add(newRecord);

            // Set all records
            return setNamecheapHostRecords(credentials, sld, tld, existingRecords);
        } catch (Exception e) {
            throw new DnsException("Namecheap TXT record failed: " + e.getMessage(), e);
        }
    }

    private List<NamecheapHostRecord> getNamecheapHostRecords(Credentials.NamecheapCredentials credentials,
                                                               String sld, String tld) throws DnsException {
        HttpUrl url = HttpUrl.parse("https://api.namecheap.com/xml.response").newBuilder()
                .addQueryParameter("ApiUser", credentials.getApiUser())
                .addQueryParameter("ApiKey", credentials.getApiKey())
                .addQueryParameter("UserName", credentials.getUsername())
                .addQueryParameter("ClientIp", credentials.getClientIp())
                .addQueryParameter("Command", "namecheap.domains.dns.getHosts")
                .addQueryParameter("SLD", sld)
                .addQueryParameter("TLD", tld)
                .build();

        Request request = new Request.Builder().url(url).get().build();

        try (Response response = httpClient.newCall(request).execute()) {
            String responseBody = response.body() != null ? response.body().string() : "";

            // Parse XML response
            List<NamecheapHostRecord> records = new ArrayList<>();
            // Simple XML parsing for host records
            int idx = 0;
            while ((idx = responseBody.indexOf("<host ", idx)) != -1) {
                int end = responseBody.indexOf("/>", idx);
                if (end == -1) end = responseBody.indexOf("</host>", idx);
                if (end == -1) break;

                String hostTag = responseBody.substring(idx, end);
                NamecheapHostRecord record = new NamecheapHostRecord();
                record.name = extractAttribute(hostTag, "Name");
                record.type = extractAttribute(hostTag, "Type");
                record.address = extractAttribute(hostTag, "Address");
                String ttlStr = extractAttribute(hostTag, "TTL");
                record.ttl = ttlStr != null && !ttlStr.isEmpty() ? Integer.parseInt(ttlStr) : 1800;
                record.mxPref = extractAttribute(hostTag, "MXPref");

                if (record.name != null && record.type != null) {
                    records.add(record);
                }
                idx = end;
            }

            return records;
        } catch (IOException e) {
            throw new DnsException("Namecheap get hosts failed: " + e.getMessage(), e);
        }
    }

    private boolean setNamecheapHostRecords(Credentials.NamecheapCredentials credentials,
                                            String sld, String tld,
                                            List<NamecheapHostRecord> records) throws DnsException {
        HttpUrl.Builder urlBuilder = HttpUrl.parse("https://api.namecheap.com/xml.response").newBuilder()
                .addQueryParameter("ApiUser", credentials.getApiUser())
                .addQueryParameter("ApiKey", credentials.getApiKey())
                .addQueryParameter("UserName", credentials.getUsername())
                .addQueryParameter("ClientIp", credentials.getClientIp())
                .addQueryParameter("Command", "namecheap.domains.dns.setHosts")
                .addQueryParameter("SLD", sld)
                .addQueryParameter("TLD", tld);

        // Add each record
        for (int i = 0; i < records.size(); i++) {
            NamecheapHostRecord record = records.get(i);
            int num = i + 1;
            urlBuilder.addQueryParameter("HostName" + num, record.name);
            urlBuilder.addQueryParameter("RecordType" + num, record.type);
            urlBuilder.addQueryParameter("Address" + num, record.address);
            urlBuilder.addQueryParameter("TTL" + num, String.valueOf(record.ttl));
            if (record.mxPref != null && !record.mxPref.isEmpty()) {
                urlBuilder.addQueryParameter("MXPref" + num, record.mxPref);
            }
        }

        Request request = new Request.Builder().url(urlBuilder.build()).get().build();

        try (Response response = httpClient.newCall(request).execute()) {
            String responseBody = response.body() != null ? response.body().string() : "";

            if (responseBody.contains("IsSuccess=\"true\"") || responseBody.contains("IsSuccess='true'")) {
                log.info("Namecheap: DNS records updated successfully");
                return true;
            } else {
                // Extract error message
                int errStart = responseBody.indexOf("<Error>");
                int errEnd = responseBody.indexOf("</Error>");
                String error = (errStart != -1 && errEnd != -1) ?
                        responseBody.substring(errStart + 7, errEnd) : "Unknown error";
                throw new DnsException("Namecheap API error: " + error);
            }
        } catch (IOException e) {
            throw new DnsException("Namecheap set hosts failed: " + e.getMessage(), e);
        }
    }

    /**
     * Wipe existing A and TXT records from a Namecheap domain.
     * Namecheap requires fetching all records and setting them without the ones to delete.
     */
    public WipeResult wipeExistingRecordsNamecheap(Credentials.NamecheapCredentials credentials, String domain) throws DnsException {
        log.info("Namecheap: Wiping existing A and TXT records for domain {}", domain);
        WipeResult result = new WipeResult();

        try {
            // Split domain into SLD and TLD
            String[] parts = domain.split("\\.", 2);
            if (parts.length < 2) {
                throw new DnsException("Invalid domain format: " + domain);
            }
            String sld = parts[0];
            String tld = parts[1];

            // Get all existing records
            List<NamecheapHostRecord> existingRecords = getNamecheapHostRecords(credentials, sld, tld);

            // Count per-type, limited to the types we're prepared to wipe.
            java.util.Set<String> targetTypes = new java.util.LinkedHashSet<>();
            for (String t : WIPE_RECORD_TYPES) targetTypes.add(t.toUpperCase(java.util.Locale.ROOT));

            java.util.Map<String, Integer> countByType = new java.util.LinkedHashMap<>();
            for (NamecheapHostRecord r : existingRecords) {
                String upper = r.type == null ? "" : r.type.toUpperCase(java.util.Locale.ROOT);
                if (targetTypes.contains(upper)) {
                    countByType.merge(upper, 1, Integer::sum);
                }
            }

            result.aRecordsFound = countByType.getOrDefault("A", 0);
            result.txtRecordsFound = countByType.getOrDefault("TXT", 0);
            for (String t : WIPE_RECORD_TYPES) {
                if ("A".equals(t) || "TXT".equals(t)) continue;
                int f = countByType.getOrDefault(t, 0);
                if (f > 0) result.otherTypes.put(t, new int[] { f, 0 });
            }
            int totalToDelete = result.getTotalFound();
            log.info("Namecheap: Found {} records across {} types to delete", totalToDelete, targetTypes.size());

            // Keep only records whose type is NOT in our wipe set.
            List<NamecheapHostRecord> recordsToKeep = existingRecords.stream()
                    .filter(r -> {
                        String upper = r.type == null ? "" : r.type.toUpperCase(java.util.Locale.ROOT);
                        return !targetTypes.contains(upper);
                    })
                    .collect(Collectors.toList());

            if (totalToDelete == 0) {
                result.success = true;
                return result;
            }

            // Namecheap's API requires at least one record — add a parking
            // TXT placeholder so the setHosts call doesn't reject an empty list.
            if (recordsToKeep.isEmpty()) {
                NamecheapHostRecord placeholder = new NamecheapHostRecord();
                placeholder.name = "@";
                placeholder.type = "TXT";
                placeholder.address = "mta-control-wipe-placeholder";
                placeholder.ttl = 300;
                recordsToKeep = new ArrayList<>();
                recordsToKeep.add(placeholder);
                log.info("Namecheap: Adding placeholder TXT so setHosts accepts the wipe.");
            }

            boolean success = setNamecheapHostRecords(credentials, sld, tld, recordsToKeep);

            if (success) {
                result.aRecordsDeleted = result.aRecordsFound;
                result.txtRecordsDeleted = result.txtRecordsFound;
                for (String t : WIPE_RECORD_TYPES) {
                    if ("A".equals(t) || "TXT".equals(t)) continue;
                    int[] v = result.otherTypes.get(t);
                    if (v != null) v[1] = v[0];
                }
                result.success = true;
                log.info("Namecheap wipe ({}): {}", domain, result.summary());
            } else {
                throw new DnsException("Namecheap wipe operation failed");
            }

        } catch (Exception e) {
            if (e instanceof DnsException) throw (DnsException) e;
            throw new DnsException("Namecheap wipe failed: " + e.getMessage(), e);
        }

        return result;
    }

    private String extractAttribute(String tag, String attrName) {
        String search = attrName + "=\"";
        int start = tag.indexOf(search);
        if (start == -1) {
            search = attrName + "='";
            start = tag.indexOf(search);
        }
        if (start == -1) return null;

        start += search.length();
        char quote = search.charAt(search.length() - 1);
        int end = tag.indexOf(quote, start);
        if (end == -1) return null;

        return tag.substring(start, end);
    }

    // ==================== Bulk Operations ====================

    /**
     * Result of a bulk SPF/DMARC operation.
     */
    public static class BulkOperationResult {
        public int totalIps;
        public int successCount;
        public int failedCount;
        public boolean spfSuccess;
        public boolean dmarcSuccess;
        public String spfRecord;
        public String dmarcRecord;
        public String errorMessage;
        public List<String> processedIps = new ArrayList<>();
        public List<String> failedIps = new ArrayList<>();
    }

    /**
     * Set SPF and DMARC records for a list of IPs using the specified provider.
     */
    public BulkOperationResult setSpfDmarcForIps(String provider, Credentials credentials,
                                                   String domain, List<String> publicIps,
                                                   SpfDmarcConfig config) {
        BulkOperationResult result = new BulkOperationResult();
        result.totalIps = publicIps.size();

        // Filter valid IPs
        List<String> validIps = publicIps.stream()
                .filter(ip -> ip != null && !ip.isEmpty() && isValidIpv4(ip))
                .distinct()
                .collect(Collectors.toList());

        result.processedIps.addAll(validIps);
        result.successCount = validIps.size();

        try {
            // Generate SPF record
            result.spfRecord = generateSpfRecord(validIps, config.includeA, config.includeMx, config.spfPolicy);

            // Generate DMARC record
            result.dmarcRecord = generateDmarcRecord(config.dmarcPolicy, config.ruaEmail,
                    config.rufEmail, config.dmarcPct, config.subdomainPolicy);

            // Determine SPF hostname
            String spfHostname = (config.spfHostname != null && !config.spfHostname.isEmpty())
                    ? config.spfHostname : "@";

            // Set records based on provider
            switch (provider.toLowerCase()) {
                case "cloudflare" -> {
                    Credentials.CloudflareCredentials cfCreds = (Credentials.CloudflareCredentials) credentials;
                    result.spfSuccess = setTxtRecordCloudflare(cfCreds, spfHostname, result.spfRecord);
                    result.dmarcSuccess = setTxtRecordCloudflare(cfCreds, "_dmarc", result.dmarcRecord);
                }
                case "godaddy" -> {
                    Credentials.GodaddyCredentials gdCreds = (Credentials.GodaddyCredentials) credentials;
                    result.spfSuccess = setTxtRecordGodaddy(gdCreds, domain, spfHostname, result.spfRecord);
                    result.dmarcSuccess = setTxtRecordGodaddy(gdCreds, domain, "_dmarc", result.dmarcRecord);
                }
                case "namecheap" -> {
                    Credentials.NamecheapCredentials ncCreds = (Credentials.NamecheapCredentials) credentials;
                    result.spfSuccess = setTxtRecordNamecheap(ncCreds, domain, spfHostname, result.spfRecord);
                    result.dmarcSuccess = setTxtRecordNamecheap(ncCreds, domain, "_dmarc", result.dmarcRecord);
                }
                default -> throw new DnsException("Unsupported provider: " + provider);
            }

        } catch (DnsException e) {
            result.errorMessage = e.getMessage();
            log.error("SPF/DMARC operation failed: {}", e.getMessage());
        }

        return result;
    }

    // ==================== Helper Methods ====================

    /**
     * Extract a human-readable error message from Cloudflare API response.
     */
    private String extractCloudflareError(String responseBody, int statusCode) {
        try {
            // Try to parse JSON error response
            if (responseBody != null && responseBody.contains("\"errors\"")) {
                // Simple extraction of first error message
                int msgStart = responseBody.indexOf("\"message\":");
                if (msgStart > 0) {
                    int valueStart = responseBody.indexOf("\"", msgStart + 10) + 1;
                    int valueEnd = responseBody.indexOf("\"", valueStart);
                    if (valueStart > 0 && valueEnd > valueStart) {
                        String msg = responseBody.substring(valueStart, valueEnd);
                        if (!msg.isEmpty()) {
                            return msg;
                        }
                    }
                }
            }
        } catch (Exception e) {
            // Ignore parsing errors
        }
        // Fallback to status code
        return "HTTP " + statusCode;
    }

    private boolean isValidIpv4(String ip) {
        if (ip == null || ip.isEmpty()) return false;
        String[] parts = ip.split("\\.");
        if (parts.length != 4) return false;
        try {
            for (String part : parts) {
                int num = Integer.parseInt(part);
                if (num < 0 || num > 255) return false;
            }
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private String escapeJson(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    // ==================== Data Classes ====================

    /**
     * Configuration for SPF and DMARC records.
     */
    public static class SpfDmarcConfig {
        // SPF settings
        public String spfHostname = "@"; // Record name (@ for root, or custom like "mail")
        public boolean includeA = false;
        public boolean includeMx = false;
        public String spfPolicy = "-all"; // -all (fail), ~all (softfail), ?all (neutral)

        // Cloudflare-specific options
        public boolean wipeExistingRecords = false; // If true, delete all existing A and TXT records before adding new ones

        // DMARC settings
        public String dmarcPolicy = "reject"; // none, quarantine, reject
        public String ruaEmail;  // Aggregate report email
        public String rufEmail;  // Forensic report email
        public Integer dmarcPct = 100; // Percentage (0-100)
        public String subdomainPolicy; // Policy for subdomains
    }

    /**
     * Information about a TXT record.
     */
    public static class TxtRecordInfo {
        public String id;
        public String name;
        public String value;

        public TxtRecordInfo(String id, String name, String value) {
            this.id = id;
            this.name = name;
            this.value = value;
        }
    }

    /**
     * DNS Exception for SPF/DMARC operations.
     */
    public static class DnsException extends Exception {
        public DnsException(String message) {
            super(message);
        }

        public DnsException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    // ==================== API Response Classes ====================

    @JsonIgnoreProperties(ignoreUnknown = true)
    private static class CloudflareResponse {
        @JsonProperty("success")
        public boolean success;

        @JsonProperty("result")
        public List<CloudflareRecord> result;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private static class CloudflareRecord {
        @JsonProperty("id")
        public String id;

        @JsonProperty("name")
        public String name;

        @JsonProperty("content")
        public String content;

        @JsonProperty("type")
        public String type;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private static class GodaddyRecord {
        @JsonProperty("data")
        public String data;

        @JsonProperty("name")
        public String name;

        @JsonProperty("ttl")
        public int ttl;

        @JsonProperty("type")
        public String type;
    }

    private static class NamecheapHostRecord {
        String name;
        String type;
        String address;
        int ttl = 1800;
        String mxPref;
    }
}
