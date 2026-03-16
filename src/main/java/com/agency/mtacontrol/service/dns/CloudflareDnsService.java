package com.agency.mtacontrol.service.dns;

import com.agency.mtacontrol.model.Credentials;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import okhttp3.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import okhttp3.Protocol;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Cloudflare DNS API service for managing DNS records.
 * API Documentation: https://developers.cloudflare.com/api/
 */
public class CloudflareDnsService implements DnsProvider {

    private static final Logger log = LoggerFactory.getLogger(CloudflareDnsService.class);

    private static final String BASE_URL = "https://api.cloudflare.com/client/v4";
    private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");

    private final OkHttpClient httpClient;
    private final ObjectMapper objectMapper;
    private final String apiToken;
    private final String zoneId;
    private final String zoneName;

    public CloudflareDnsService(Credentials.CloudflareCredentials credentials) {
        this.apiToken = credentials.getApiToken();
        this.zoneId = credentials.getZoneId();
        this.zoneName = credentials.getZoneName();
        this.objectMapper = new ObjectMapper();
        // Force HTTP/1.1 to avoid HTTP/2 stream reset issues
        this.httpClient = new OkHttpClient.Builder()
                .protocols(Collections.singletonList(Protocol.HTTP_1_1))
                .connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                .retryOnConnectionFailure(true)
                .build();
    }

    public CloudflareDnsService(String apiToken, String zoneId, String zoneName) {
        this.apiToken = apiToken;
        this.zoneId = zoneId;
        this.zoneName = zoneName;
        this.objectMapper = new ObjectMapper();
        // Force HTTP/1.1 to avoid HTTP/2 stream reset issues
        this.httpClient = new OkHttpClient.Builder()
                .protocols(Collections.singletonList(Protocol.HTTP_1_1))
                .connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                .retryOnConnectionFailure(true)
                .build();
    }

    @Override
    public String getProviderName() {
        return "Cloudflare";
    }

    @Override
    public String getDomain() {
        return zoneName;
    }

    @Override
    public boolean setARecord(String hostname, String ipAddress, int ttl) throws DnsException {
        String fqdn = hostname + "." + zoneName;
        log.info("Cloudflare: Setting A record {} -> {}", fqdn, ipAddress);

        // Check if record exists
        DnsRecord existing = getARecord(hostname);

        try {
            String jsonBody = objectMapper.writeValueAsString(new RecordRequest("A", fqdn, ipAddress, ttl, false));

            Request.Builder requestBuilder = new Request.Builder()
                    .header("Authorization", "Bearer " + apiToken)
                    .header("Content-Type", "application/json");

            Request request;
            if (existing != null) {
                // Update existing record
                request = requestBuilder
                        .url(BASE_URL + "/zones/" + zoneId + "/dns_records/" + existing.id)
                        .put(RequestBody.create(jsonBody, JSON))
                        .build();
            } else {
                // Create new record
                request = requestBuilder
                        .url(BASE_URL + "/zones/" + zoneId + "/dns_records")
                        .post(RequestBody.create(jsonBody, JSON))
                        .build();
            }

            try (Response response = httpClient.newCall(request).execute()) {
                String responseBody = response.body() != null ? response.body().string() : "";

                if (response.isSuccessful()) {
                    ApiResponse apiResponse = objectMapper.readValue(responseBody, ApiResponse.class);
                    if (apiResponse.success) {
                        log.info("Cloudflare: A record {} set successfully", fqdn);
                        return true;
                    } else {
                        throw new DnsException("Cloudflare API error: " + apiResponse.errors);
                    }
                } else {
                    throw new DnsException("Cloudflare API error " + response.code() + ": " + responseBody);
                }
            }
        } catch (IOException e) {
            throw new DnsException("Cloudflare request failed: " + e.getMessage(), e);
        }
    }

    @Override
    public boolean deleteARecord(String hostname) throws DnsException {
        DnsRecord existing = getARecord(hostname);
        if (existing == null) {
            log.info("Cloudflare: A record for {} doesn't exist, nothing to delete", hostname);
            return true;
        }

        Request request = new Request.Builder()
                .url(BASE_URL + "/zones/" + zoneId + "/dns_records/" + existing.id)
                .header("Authorization", "Bearer " + apiToken)
                .delete()
                .build();

        try (Response response = httpClient.newCall(request).execute()) {
            String responseBody = response.body() != null ? response.body().string() : "";

            if (response.isSuccessful()) {
                log.info("Cloudflare: A record {} deleted", hostname);
                return true;
            } else {
                throw new DnsException("Cloudflare delete error " + response.code() + ": " + responseBody);
            }
        } catch (IOException e) {
            throw new DnsException("Cloudflare delete request failed: " + e.getMessage(), e);
        }
    }

    @Override
    public boolean testConnection() {
        Request request = new Request.Builder()
                .url(BASE_URL + "/zones/" + zoneId)
                .header("Authorization", "Bearer " + apiToken)
                .get()
                .build();

        try (Response response = httpClient.newCall(request).execute()) {
            if (response.isSuccessful()) {
                log.info("Cloudflare connection test successful for zone: {}", zoneName);
                return true;
            } else {
                log.warn("Cloudflare connection test failed: {} {}", response.code(), response.message());
                return false;
            }
        } catch (IOException e) {
            log.error("Cloudflare connection test failed", e);
            return false;
        }
    }

    @Override
    public List<String> listDomains() throws DnsException {
        Request request = new Request.Builder()
                .url(BASE_URL + "/zones?per_page=50")
                .header("Authorization", "Bearer " + apiToken)
                .get()
                .build();

        try (Response response = httpClient.newCall(request).execute()) {
            String responseBody = response.body() != null ? response.body().string() : "";

            if (response.isSuccessful()) {
                ZonesResponse zonesResponse = objectMapper.readValue(responseBody, ZonesResponse.class);
                List<String> domains = new ArrayList<>();
                if (zonesResponse.result != null) {
                    for (ZoneInfo zone : zonesResponse.result) {
                        domains.add(zone.name);
                    }
                }
                return domains;
            } else {
                throw new DnsException("Cloudflare list zones error " + response.code() + ": " + responseBody);
            }
        } catch (IOException e) {
            throw new DnsException("Cloudflare list zones request failed: " + e.getMessage(), e);
        }
    }

    /**
     * Get zone info by name.
     */
    public ZoneInfo getZoneByName(String domainName) throws DnsException {
        Request request = new Request.Builder()
                .url(BASE_URL + "/zones?name=" + domainName)
                .header("Authorization", "Bearer " + apiToken)
                .get()
                .build();

        try (Response response = httpClient.newCall(request).execute()) {
            String responseBody = response.body() != null ? response.body().string() : "";

            if (response.isSuccessful()) {
                ZonesResponse zonesResponse = objectMapper.readValue(responseBody, ZonesResponse.class);
                if (zonesResponse.result != null && !zonesResponse.result.isEmpty()) {
                    return zonesResponse.result.get(0);
                }
                return null;
            } else {
                throw new DnsException("Cloudflare get zone error " + response.code() + ": " + responseBody);
            }
        } catch (IOException e) {
            throw new DnsException("Cloudflare get zone request failed: " + e.getMessage(), e);
        }
    }

    @Override
    public boolean setTxtRecord(String hostname, String value, int ttl) throws DnsException {
        String fqdn = hostname + "." + zoneName;
        log.info("Cloudflare: Setting TXT record {} -> {}", fqdn, value.length() > 50 ? value.substring(0, 50) + "..." : value);

        // Delete ALL existing TXT records at this hostname first (clean slate)
        List<DnsRecord> existing = getAllTxtRecords(hostname);
        for (DnsRecord record : existing) {
            deleteRecordById(record.id);
        }

        // Ensure TXT value is properly quoted for Cloudflare
        String quotedValue = value;
        if (!value.startsWith("\"")) {
            quotedValue = "\"" + value + "\"";
        }

        try {
            String jsonBody = objectMapper.writeValueAsString(new RecordRequest("TXT", fqdn, quotedValue, ttl, false));

            Request request = new Request.Builder()
                    .url(BASE_URL + "/zones/" + zoneId + "/dns_records")
                    .header("Authorization", "Bearer " + apiToken)
                    .header("Content-Type", "application/json")
                    .post(RequestBody.create(jsonBody, JSON))
                    .build();

            try (Response response = httpClient.newCall(request).execute()) {
                String responseBody = response.body() != null ? response.body().string() : "";

                if (response.isSuccessful()) {
                    ApiResponse apiResponse = objectMapper.readValue(responseBody, ApiResponse.class);
                    if (apiResponse.success) {
                        log.info("Cloudflare: TXT record {} set successfully", fqdn);
                        return true;
                    } else {
                        throw new DnsException("Cloudflare API error: " + apiResponse.errors);
                    }
                } else {
                    throw new DnsException("Cloudflare API error " + response.code() + ": " + responseBody);
                }
            }
        } catch (IOException e) {
            throw new DnsException("Cloudflare request failed: " + e.getMessage(), e);
        }
    }

    @Override
    public boolean deleteTxtRecord(String hostname) throws DnsException {
        DnsRecord existing = getTxtRecord(hostname);
        if (existing == null) {
            log.info("Cloudflare: TXT record for {} doesn't exist, nothing to delete", hostname);
            return true;
        }

        Request request = new Request.Builder()
                .url(BASE_URL + "/zones/" + zoneId + "/dns_records/" + existing.id)
                .header("Authorization", "Bearer " + apiToken)
                .delete()
                .build();

        try (Response response = httpClient.newCall(request).execute()) {
            String responseBody = response.body() != null ? response.body().string() : "";

            if (response.isSuccessful()) {
                log.info("Cloudflare: TXT record {} deleted", hostname);
                return true;
            } else {
                throw new DnsException("Cloudflare delete error " + response.code() + ": " + responseBody);
            }
        } catch (IOException e) {
            throw new DnsException("Cloudflare delete request failed: " + e.getMessage(), e);
        }
    }

    private DnsRecord getTxtRecord(String hostname) throws DnsException {
        String fqdn = hostname + "." + zoneName;

        Request request = new Request.Builder()
                .url(BASE_URL + "/zones/" + zoneId + "/dns_records?type=TXT&name=" + fqdn)
                .header("Authorization", "Bearer " + apiToken)
                .get()
                .build();

        try (Response response = httpClient.newCall(request).execute()) {
            String responseBody = response.body() != null ? response.body().string() : "";

            if (response.isSuccessful()) {
                DnsRecordsResponse dnsResponse = objectMapper.readValue(responseBody, DnsRecordsResponse.class);
                if (dnsResponse.result != null && !dnsResponse.result.isEmpty()) {
                    return dnsResponse.result.get(0);
                }
                return null;
            } else if (response.code() == 404) {
                return null;
            } else {
                throw new DnsException("Cloudflare get TXT record error " + response.code() + ": " + responseBody);
            }
        } catch (IOException e) {
            throw new DnsException("Cloudflare get TXT record request failed: " + e.getMessage(), e);
        }
    }

    private DnsRecord getARecord(String hostname) throws DnsException {
        List<DnsRecord> records = getAllARecords(hostname);
        return records.isEmpty() ? null : records.get(0);
    }

    private List<DnsRecord> getAllARecords(String hostname) throws DnsException {
        String fqdn = hostname + "." + zoneName;

        Request request = new Request.Builder()
                .url(BASE_URL + "/zones/" + zoneId + "/dns_records?type=A&name=" + fqdn)
                .header("Authorization", "Bearer " + apiToken)
                .get()
                .build();

        try (Response response = httpClient.newCall(request).execute()) {
            String responseBody = response.body() != null ? response.body().string() : "";

            if (response.isSuccessful()) {
                DnsRecordsResponse dnsResponse = objectMapper.readValue(responseBody, DnsRecordsResponse.class);
                if (dnsResponse.result != null) {
                    return dnsResponse.result;
                }
                return new ArrayList<>();
            } else if (response.code() == 404) {
                return new ArrayList<>();
            } else {
                throw new DnsException("Cloudflare get record error " + response.code() + ": " + responseBody);
            }
        } catch (IOException e) {
            throw new DnsException("Cloudflare get record request failed: " + e.getMessage(), e);
        }
    }

    private List<DnsRecord> getAllTxtRecords(String hostname) throws DnsException {
        String fqdn = hostname + "." + zoneName;

        Request request = new Request.Builder()
                .url(BASE_URL + "/zones/" + zoneId + "/dns_records?type=TXT&name=" + fqdn)
                .header("Authorization", "Bearer " + apiToken)
                .get()
                .build();

        try (Response response = httpClient.newCall(request).execute()) {
            String responseBody = response.body() != null ? response.body().string() : "";

            if (response.isSuccessful()) {
                DnsRecordsResponse dnsResponse = objectMapper.readValue(responseBody, DnsRecordsResponse.class);
                if (dnsResponse.result != null) {
                    return dnsResponse.result;
                }
                return new ArrayList<>();
            } else if (response.code() == 404) {
                return new ArrayList<>();
            } else {
                throw new DnsException("Cloudflare get TXT records error " + response.code() + ": " + responseBody);
            }
        } catch (IOException e) {
            throw new DnsException("Cloudflare get TXT records request failed: " + e.getMessage(), e);
        }
    }

    private List<DnsRecord> getAllRecordsByType(String hostname, String type) throws DnsException {
        String fqdn = hostname + "." + zoneName;

        Request request = new Request.Builder()
                .url(BASE_URL + "/zones/" + zoneId + "/dns_records?type=" + type + "&name=" + fqdn)
                .header("Authorization", "Bearer " + apiToken)
                .get()
                .build();

        try (Response response = httpClient.newCall(request).execute()) {
            String responseBody = response.body() != null ? response.body().string() : "";

            if (response.isSuccessful()) {
                DnsRecordsResponse dnsResponse = objectMapper.readValue(responseBody, DnsRecordsResponse.class);
                if (dnsResponse.result != null) {
                    return dnsResponse.result;
                }
                return new ArrayList<>();
            } else if (response.code() == 404) {
                return new ArrayList<>();
            } else {
                throw new DnsException("Cloudflare get " + type + " records error " + response.code() + ": " + responseBody);
            }
        } catch (IOException e) {
            throw new DnsException("Cloudflare get " + type + " records request failed: " + e.getMessage(), e);
        }
    }

    private void deleteRecordById(String recordId) throws DnsException {
        Request request = new Request.Builder()
                .url(BASE_URL + "/zones/" + zoneId + "/dns_records/" + recordId)
                .header("Authorization", "Bearer " + apiToken)
                .delete()
                .build();

        try (Response response = httpClient.newCall(request).execute()) {
            if (!response.isSuccessful()) {
                String responseBody = response.body() != null ? response.body().string() : "";
                throw new DnsException("Cloudflare delete record error " + response.code() + ": " + responseBody);
            }
        } catch (IOException e) {
            throw new DnsException("Cloudflare delete record request failed: " + e.getMessage(), e);
        }
    }

    @Override
    public boolean setARecords(String hostname, List<String> ipAddresses, int ttl) throws DnsException {
        String fqdn = hostname + "." + zoneName;
        log.info("Cloudflare: Setting {} A records for {} -> {}", ipAddresses.size(), fqdn, ipAddresses);

        if (ipAddresses == null || ipAddresses.isEmpty()) {
            return deleteARecord(hostname);
        }

        // Delete all existing A records at this hostname
        List<DnsRecord> existing = getAllARecords(hostname);
        for (DnsRecord record : existing) {
            deleteRecordById(record.id);
        }

        // Create new A records for each IP
        for (String ip : ipAddresses) {
            try {
                String jsonBody = objectMapper.writeValueAsString(new RecordRequest("A", fqdn, ip, ttl, false));

                Request request = new Request.Builder()
                        .url(BASE_URL + "/zones/" + zoneId + "/dns_records")
                        .header("Authorization", "Bearer " + apiToken)
                        .header("Content-Type", "application/json")
                        .post(RequestBody.create(jsonBody, JSON))
                        .build();

                try (Response response = httpClient.newCall(request).execute()) {
                    String responseBody = response.body() != null ? response.body().string() : "";

                    if (response.isSuccessful()) {
                        ApiResponse apiResponse = objectMapper.readValue(responseBody, ApiResponse.class);
                        if (!apiResponse.success) {
                            throw new DnsException("Cloudflare API error creating A record for " + ip + ": " + apiResponse.errors);
                        }
                    } else {
                        throw new DnsException("Cloudflare API error " + response.code() + " creating A record for " + ip + ": " + responseBody);
                    }
                }
            } catch (IOException e) {
                throw new DnsException("Cloudflare request failed creating A record for " + ip + ": " + e.getMessage(), e);
            }
        }

        log.info("Cloudflare: {} A records for {} set successfully", ipAddresses.size(), fqdn);
        return true;
    }

    @Override
    public boolean deleteAllRecordsAtSubdomain(String hostname) throws DnsException {
        log.info("Cloudflare: Deleting all records at subdomain {}.{}", hostname, zoneName);
        boolean ok = true;

        // Delete ALL A records
        try {
            List<DnsRecord> aRecords = getAllARecords(hostname);
            log.info("Cloudflare: Found {} A records to delete at {}", aRecords.size(), hostname);
            for (DnsRecord record : aRecords) {
                deleteRecordById(record.id);
            }
        } catch (DnsException e) {
            log.warn("Cloudflare: Failed to delete A records at {}: {}", hostname, e.getMessage());
            ok = false;
        }

        // Delete ALL AAAA records
        try {
            List<DnsRecord> aaaaRecords = getAllRecordsByType(hostname, "AAAA");
            if (!aaaaRecords.isEmpty()) {
                log.info("Cloudflare: Found {} AAAA records to delete at {}", aaaaRecords.size(), hostname);
                for (DnsRecord record : aaaaRecords) {
                    deleteRecordById(record.id);
                }
            }
        } catch (DnsException e) {
            log.warn("Cloudflare: Failed to delete AAAA records at {}: {}", hostname, e.getMessage());
            ok = false;
        }

        // Delete ALL TXT records at hostname (SPF, etc.)
        try {
            List<DnsRecord> txtRecords = getAllTxtRecords(hostname);
            log.info("Cloudflare: Found {} TXT records to delete at {}", txtRecords.size(), hostname);
            for (DnsRecord record : txtRecords) {
                deleteRecordById(record.id);
            }
        } catch (DnsException e) {
            log.warn("Cloudflare: Failed to delete TXT records at {}: {}", hostname, e.getMessage());
            ok = false;
        }

        // Delete ALL TXT records at _dmarc.hostname (DMARC)
        try {
            List<DnsRecord> dmarcRecords = getAllTxtRecords("_dmarc." + hostname);
            log.info("Cloudflare: Found {} DMARC TXT records to delete at _dmarc.{}", dmarcRecords.size(), hostname);
            for (DnsRecord record : dmarcRecords) {
                deleteRecordById(record.id);
            }
        } catch (DnsException e) {
            log.warn("Cloudflare: Failed to delete DMARC records at _dmarc.{}: {}", hostname, e.getMessage());
            ok = false;
        }

        log.info("Cloudflare: deleteAllRecordsAtSubdomain completed for {}.{}, success={}", hostname, zoneName, ok);
        return ok;
    }

    @Override
    public boolean deleteAllRecordsOnDomain() throws DnsException {
        log.info("Cloudflare: Deleting ALL A, AAAA, and TXT records on zone {}", zoneName);
        boolean ok = true;
        int totalDeleted = 0;

        // Cloudflare API: query by type without hostname filter to get ALL records of that type
        for (String type : List.of("A", "AAAA", "TXT")) {
            try {
                List<DnsRecord> records = getAllRecordsOfTypeOnZone(type);
                if (!records.isEmpty()) {
                    log.info("Cloudflare: Found {} {} records to delete on {}", records.size(), type, zoneName);
                    for (DnsRecord record : records) {
                        try {
                            deleteRecordById(record.id);
                            totalDeleted++;
                        } catch (DnsException e) {
                            log.warn("Cloudflare: Failed to delete {} record {}: {}", type, record.name, e.getMessage());
                            ok = false;
                        }
                    }
                }
            } catch (DnsException e) {
                log.warn("Cloudflare: Failed to list {} records: {}", type, e.getMessage());
                ok = false;
            }
        }

        log.info("Cloudflare: deleteAllRecordsOnDomain completed for {}, deleted={}, success={}", zoneName, totalDeleted, ok);
        return ok;
    }

    private List<DnsRecord> getAllRecordsOfTypeOnZone(String type) throws DnsException {
        List<DnsRecord> allRecords = new ArrayList<>();
        int page = 1;
        int perPage = 100;
        int maxPages = 100; // Safety guard to prevent infinite loop on malformed API responses

        while (page <= maxPages) {
            Request request = new Request.Builder()
                    .url(BASE_URL + "/zones/" + zoneId + "/dns_records?type=" + type + "&per_page=" + perPage + "&page=" + page)
                    .header("Authorization", "Bearer " + apiToken)
                    .get()
                    .build();

            try (Response response = httpClient.newCall(request).execute()) {
                String responseBody = response.body() != null ? response.body().string() : "";

                if (response.isSuccessful()) {
                    DnsRecordsResponse dnsResponse = objectMapper.readValue(responseBody, DnsRecordsResponse.class);
                    if (dnsResponse.result != null && !dnsResponse.result.isEmpty()) {
                        allRecords.addAll(dnsResponse.result);
                        if (dnsResponse.result.size() < perPage) break;
                        page++;
                    } else {
                        break;
                    }
                } else if (response.code() == 404) {
                    break;
                } else {
                    throw new DnsException("Cloudflare list " + type + " records error " + response.code() + ": " + responseBody);
                }
            } catch (IOException e) {
                throw new DnsException("Cloudflare list " + type + " records failed: " + e.getMessage(), e);
            }
        }

        return allRecords;
    }

    // ==================== Generic CRUD Methods ====================

    /**
     * Get all DNS records in the zone with pagination.
     */
    public List<DnsRecord> getAllRecords() throws DnsException {
        List<DnsRecord> allRecords = new ArrayList<>();
        int page = 1;
        int perPage = 100;
        int maxPages = 100;

        while (page <= maxPages) {
            Request request = new Request.Builder()
                    .url(BASE_URL + "/zones/" + zoneId + "/dns_records?per_page=" + perPage + "&page=" + page)
                    .header("Authorization", "Bearer " + apiToken)
                    .get()
                    .build();

            try (Response response = httpClient.newCall(request).execute()) {
                String responseBody = response.body() != null ? response.body().string() : "";

                if (response.isSuccessful()) {
                    DnsRecordsResponse dnsResponse = objectMapper.readValue(responseBody, DnsRecordsResponse.class);
                    if (dnsResponse.result != null && !dnsResponse.result.isEmpty()) {
                        allRecords.addAll(dnsResponse.result);
                        if (dnsResponse.result.size() < perPage) break;
                        page++;
                    } else {
                        break;
                    }
                } else if (response.code() == 404) {
                    break;
                } else {
                    throw new DnsException("Cloudflare list all records error " + response.code() + ": " + responseBody);
                }
            } catch (IOException e) {
                throw new DnsException("Cloudflare list all records failed: " + e.getMessage(), e);
            }
        }

        return allRecords;
    }

    @Override
    public List<GenericDnsRecord> listAllRecords() throws DnsException {
        List<DnsRecord> records = getAllRecords();
        List<GenericDnsRecord> result = new ArrayList<>();
        for (DnsRecord record : records) {
            result.add(new GenericDnsRecord(record.id, record.type, record.name, record.content, record.ttl));
        }
        return result;
    }

    @Override
    public boolean createRecord(String type, String name, String value, int ttl) throws DnsException {
        log.info("Cloudflare: Creating {} record {} -> {}", type, name, value);

        try {
            String jsonBody = objectMapper.writeValueAsString(new RecordRequest(type, name, value, ttl, false));

            Request request = new Request.Builder()
                    .url(BASE_URL + "/zones/" + zoneId + "/dns_records")
                    .header("Authorization", "Bearer " + apiToken)
                    .header("Content-Type", "application/json")
                    .post(RequestBody.create(jsonBody, JSON))
                    .build();

            try (Response response = httpClient.newCall(request).execute()) {
                String responseBody = response.body() != null ? response.body().string() : "";

                if (response.isSuccessful()) {
                    ApiResponse apiResponse = objectMapper.readValue(responseBody, ApiResponse.class);
                    if (apiResponse.success) {
                        log.info("Cloudflare: {} record {} created successfully", type, name);
                        return true;
                    } else {
                        throw new DnsException("Cloudflare API error: " + apiResponse.errors);
                    }
                } else {
                    throw new DnsException("Cloudflare API error " + response.code() + ": " + responseBody);
                }
            }
        } catch (IOException e) {
            throw new DnsException("Cloudflare create record request failed: " + e.getMessage(), e);
        }
    }

    @Override
    public boolean updateRecord(String recordId, String type, String name, String value, int ttl) throws DnsException {
        log.info("Cloudflare: Updating {} record {} (id={}) -> {}", type, name, recordId, value);

        try {
            String jsonBody = objectMapper.writeValueAsString(new RecordRequest(type, name, value, ttl, false));

            Request request = new Request.Builder()
                    .url(BASE_URL + "/zones/" + zoneId + "/dns_records/" + recordId)
                    .header("Authorization", "Bearer " + apiToken)
                    .header("Content-Type", "application/json")
                    .put(RequestBody.create(jsonBody, JSON))
                    .build();

            try (Response response = httpClient.newCall(request).execute()) {
                String responseBody = response.body() != null ? response.body().string() : "";

                if (response.isSuccessful()) {
                    ApiResponse apiResponse = objectMapper.readValue(responseBody, ApiResponse.class);
                    if (apiResponse.success) {
                        log.info("Cloudflare: {} record {} updated successfully", type, name);
                        return true;
                    } else {
                        throw new DnsException("Cloudflare API error: " + apiResponse.errors);
                    }
                } else {
                    throw new DnsException("Cloudflare API error " + response.code() + ": " + responseBody);
                }
            }
        } catch (IOException e) {
            throw new DnsException("Cloudflare update record request failed: " + e.getMessage(), e);
        }
    }

    @Override
    public boolean deleteRecordByTypeAndName(String type, String name) throws DnsException {
        log.info("Cloudflare: Deleting {} record {}", type, name);

        // Find the record by type and name
        List<DnsRecord> allRecords = getAllRecords();
        DnsRecord target = null;
        for (DnsRecord record : allRecords) {
            if (record.type.equals(type) && record.name.equals(name)) {
                target = record;
                break;
            }
        }

        if (target == null) {
            log.info("Cloudflare: {} record {} not found, nothing to delete", type, name);
            return true;
        }

        Request request = new Request.Builder()
                .url(BASE_URL + "/zones/" + zoneId + "/dns_records/" + target.id)
                .header("Authorization", "Bearer " + apiToken)
                .delete()
                .build();

        try (Response response = httpClient.newCall(request).execute()) {
            String responseBody = response.body() != null ? response.body().string() : "";

            if (response.isSuccessful()) {
                log.info("Cloudflare: {} record {} deleted successfully", type, name);
                return true;
            } else {
                throw new DnsException("Cloudflare delete error " + response.code() + ": " + responseBody);
            }
        } catch (IOException e) {
            throw new DnsException("Cloudflare delete record request failed: " + e.getMessage(), e);
        }
    }

    // ==================== Data Classes ====================

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class ApiResponse {
        @JsonProperty("success")
        public boolean success;

        @JsonProperty("errors")
        public List<Object> errors;

        @JsonProperty("messages")
        public List<Object> messages;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class DnsRecordsResponse extends ApiResponse {
        @JsonProperty("result")
        public List<DnsRecord> result;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class ZonesResponse extends ApiResponse {
        @JsonProperty("result")
        public List<ZoneInfo> result;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class DnsRecord {
        @JsonProperty("id")
        public String id;

        @JsonProperty("type")
        public String type;

        @JsonProperty("name")
        public String name;

        @JsonProperty("content")
        public String content;

        @JsonProperty("ttl")
        public int ttl;

        @JsonProperty("proxied")
        public boolean proxied;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class ZoneInfo {
        @JsonProperty("id")
        public String id;

        @JsonProperty("name")
        public String name;

        @JsonProperty("status")
        public String status;
    }

    private static class RecordRequest {
        @JsonProperty("type")
        public String type;

        @JsonProperty("name")
        public String name;

        @JsonProperty("content")
        public String content;

        @JsonProperty("ttl")
        public int ttl;

        @JsonProperty("proxied")
        public boolean proxied;

        public RecordRequest(String type, String name, String content, int ttl, boolean proxied) {
            this.type = type;
            this.name = name;
            this.content = content;
            this.ttl = ttl;
            this.proxied = proxied;
        }
    }
}
