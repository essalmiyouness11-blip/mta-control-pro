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
 * GoDaddy DNS API service for managing DNS records.
 * API Documentation: https://developer.godaddy.com/doc/endpoint/domains
 */
public class GodaddyDnsService implements DnsProvider {

    private static final Logger log = LoggerFactory.getLogger(GodaddyDnsService.class);

    private static final String BASE_URL = "https://api.godaddy.com/v1";
    private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");

    private final OkHttpClient httpClient;
    private final ObjectMapper objectMapper;
    private final String apiKey;
    private final String apiSecret;
    private String domain;

    public GodaddyDnsService(Credentials.GodaddyCredentials credentials, String domain) {
        this.apiKey = credentials.getApiKey();
        this.apiSecret = credentials.getApiSecret();
        this.domain = domain;
        this.objectMapper = new ObjectMapper();
        this.httpClient = new OkHttpClient.Builder()
                .connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                .build();
    }

    public GodaddyDnsService(String apiKey, String apiSecret, String domain) {
        this.apiKey = apiKey;
        this.apiSecret = apiSecret;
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
        return "GoDaddy";
    }

    @Override
    public String getDomain() {
        return domain;
    }

    @Override
    public boolean setARecord(String hostname, String ipAddress, int ttl) throws DnsException {
        log.info("GoDaddy: Setting A record {}.{} -> {}", hostname, domain, ipAddress);

        // GoDaddy uses PUT to replace records for a specific name and type
        DnsRecord record = new DnsRecord();
        record.data = ipAddress;
        record.name = hostname;
        record.ttl = Math.max(ttl, 600); // GoDaddy minimum TTL is 600
        record.type = "A";

        List<DnsRecord> records = List.of(record);

        try {
            String jsonBody = objectMapper.writeValueAsString(records);

            Request request = new Request.Builder()
                    .url(BASE_URL + "/domains/" + domain + "/records/A/" + hostname)
                    .header("Authorization", "sso-key " + apiKey + ":" + apiSecret)
                    .header("Content-Type", "application/json")
                    .put(RequestBody.create(jsonBody, JSON))
                    .build();

            try (Response response = httpClient.newCall(request).execute()) {
                String responseBody = response.body() != null ? response.body().string() : "";

                if (response.isSuccessful()) {
                    log.info("GoDaddy: A record {}.{} set successfully", hostname, domain);
                    return true;
                } else {
                    throw new DnsException("GoDaddy API error " + response.code() + ": " + responseBody);
                }
            }
        } catch (IOException e) {
            throw new DnsException("GoDaddy request failed: " + e.getMessage(), e);
        }
    }

    @Override
    public boolean deleteARecord(String hostname) throws DnsException {
        log.info("GoDaddy: Deleting A record {}.{}", hostname, domain);

        Request request = new Request.Builder()
                .url(BASE_URL + "/domains/" + domain + "/records/A/" + hostname)
                .header("Authorization", "sso-key " + apiKey + ":" + apiSecret)
                .delete()
                .build();

        try (Response response = httpClient.newCall(request).execute()) {
            String responseBody = response.body() != null ? response.body().string() : "";

            if (response.isSuccessful() || response.code() == 404) {
                log.info("GoDaddy: A record {}.{} deleted", hostname, domain);
                return true;
            } else {
                throw new DnsException("GoDaddy delete error " + response.code() + ": " + responseBody);
            }
        } catch (IOException e) {
            throw new DnsException("GoDaddy delete request failed: " + e.getMessage(), e);
        }
    }

    @Override
    public boolean testConnection() {
        try {
            listDomains();
            log.info("GoDaddy connection test successful");
            return true;
        } catch (DnsException e) {
            log.warn("GoDaddy connection test failed: {}", e.getMessage());
            return false;
        }
    }

    @Override
    public List<String> listDomains() throws DnsException {
        Request request = new Request.Builder()
                .url(BASE_URL + "/domains?limit=100")
                .header("Authorization", "sso-key " + apiKey + ":" + apiSecret)
                .get()
                .build();

        try (Response response = httpClient.newCall(request).execute()) {
            String responseBody = response.body() != null ? response.body().string() : "";

            if (response.isSuccessful()) {
                List<DomainInfo> domains = objectMapper.readValue(responseBody, new TypeReference<List<DomainInfo>>() {});
                List<String> domainNames = new ArrayList<>();
                for (DomainInfo info : domains) {
                    domainNames.add(info.domain);
                }
                return domainNames;
            } else {
                throw new DnsException("GoDaddy list domains error " + response.code() + ": " + responseBody);
            }
        } catch (IOException e) {
            throw new DnsException("GoDaddy list domains request failed: " + e.getMessage(), e);
        }
    }

    @Override
    public boolean setTxtRecord(String hostname, String value, int ttl) throws DnsException {
        log.info("GoDaddy: Setting TXT record {}.{} -> {}", hostname, domain,
                value.length() > 50 ? value.substring(0, 50) + "..." : value);

        // GoDaddy uses PUT to replace records for a specific name and type
        DnsRecord record = new DnsRecord();
        record.data = value;
        record.name = hostname;
        record.ttl = Math.max(ttl, 600); // GoDaddy minimum TTL is 600
        record.type = "TXT";

        List<DnsRecord> records = List.of(record);

        try {
            String jsonBody = objectMapper.writeValueAsString(records);

            Request request = new Request.Builder()
                    .url(BASE_URL + "/domains/" + domain + "/records/TXT/" + hostname)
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

    @Override
    public boolean deleteTxtRecord(String hostname) throws DnsException {
        log.info("GoDaddy: Deleting TXT record {}.{}", hostname, domain);

        Request request = new Request.Builder()
                .url(BASE_URL + "/domains/" + domain + "/records/TXT/" + hostname)
                .header("Authorization", "sso-key " + apiKey + ":" + apiSecret)
                .delete()
                .build();

        try (Response response = httpClient.newCall(request).execute()) {
            String responseBody = response.body() != null ? response.body().string() : "";

            if (response.isSuccessful() || response.code() == 404) {
                log.info("GoDaddy: TXT record {}.{} deleted", hostname, domain);
                return true;
            } else {
                throw new DnsException("GoDaddy delete error " + response.code() + ": " + responseBody);
            }
        } catch (IOException e) {
            throw new DnsException("GoDaddy delete request failed: " + e.getMessage(), e);
        }
    }

    /**
     * Delete all A and TXT records at a specific subdomain.
     * GoDaddy's DELETE endpoint removes all records of a type+name atomically.
     */
    @Override
    public boolean deleteAllRecordsAtSubdomain(String hostname) throws DnsException {
        log.info("GoDaddy: Deleting all records at subdomain {}.{}", hostname, domain);
        boolean ok = true;

        // Delete all A records at hostname
        try {
            deleteARecord(hostname);
        } catch (DnsException e) {
            log.warn("GoDaddy: Failed to delete A records at {}: {}", hostname, e.getMessage());
            ok = false;
        }

        // Delete all AAAA records at hostname
        try {
            deleteRecordByType(hostname, "AAAA");
        } catch (DnsException e) {
            log.warn("GoDaddy: Failed to delete AAAA records at {}: {}", hostname, e.getMessage());
            ok = false;
        }

        // Delete all TXT records at hostname (SPF)
        try {
            deleteTxtRecord(hostname);
        } catch (DnsException e) {
            log.warn("GoDaddy: Failed to delete TXT records at {}: {}", hostname, e.getMessage());
            ok = false;
        }

        // Delete all TXT records at _dmarc.hostname (DMARC)
        try {
            deleteTxtRecord("_dmarc." + hostname);
        } catch (DnsException e) {
            log.warn("GoDaddy: Failed to delete DMARC records at _dmarc.{}: {}", hostname, e.getMessage());
            ok = false;
        }

        log.info("GoDaddy: deleteAllRecordsAtSubdomain completed for {}.{}, success={}", hostname, domain, ok);
        return ok;
    }

    @Override
    public boolean deleteAllRecordsOnDomain() throws DnsException {
        log.info("GoDaddy: Deleting ALL A, AAAA, and TXT records on domain {}", domain);
        boolean ok = true;
        int totalDeleted = 0;

        for (String type : List.of("A", "AAAA", "TXT")) {
            try {
                List<DnsRecord> records = getRecordsByType(type);
                if (!records.isEmpty()) {
                    log.info("GoDaddy: Found {} {} records to delete on {}", records.size(), type, domain);
                    // Collect unique hostnames for this type
                    java.util.Set<String> hostnames = new java.util.LinkedHashSet<>();
                    for (DnsRecord record : records) {
                        if (record.name != null) hostnames.add(record.name);
                    }
                    for (String hostname : hostnames) {
                        try {
                            deleteRecordByType(hostname, type);
                            totalDeleted++;
                        } catch (DnsException e) {
                            log.warn("GoDaddy: Failed to delete {} record at {}: {}", type, hostname, e.getMessage());
                            ok = false;
                        }
                    }
                }
            } catch (DnsException e) {
                log.warn("GoDaddy: Failed to list {} records: {}", type, e.getMessage());
                ok = false;
            }
        }

        log.info("GoDaddy: deleteAllRecordsOnDomain completed for {}, deleted={}, success={}", domain, totalDeleted, ok);
        return ok;
    }

    private List<DnsRecord> getRecordsByType(String type) throws DnsException {
        Request request = new Request.Builder()
                .url(BASE_URL + "/domains/" + domain + "/records/" + type)
                .header("Authorization", "sso-key " + apiKey + ":" + apiSecret)
                .get()
                .build();

        try (Response response = httpClient.newCall(request).execute()) {
            String responseBody = response.body() != null ? response.body().string() : "";

            if (response.isSuccessful()) {
                return objectMapper.readValue(responseBody, new TypeReference<List<DnsRecord>>() {});
            } else if (response.code() == 404 || response.code() == 422) {
                return new ArrayList<>();
            } else {
                throw new DnsException("GoDaddy get " + type + " records error " + response.code() + ": " + responseBody);
            }
        } catch (IOException e) {
            throw new DnsException("GoDaddy get " + type + " records failed: " + e.getMessage(), e);
        }
    }

    private boolean deleteRecordByType(String hostname, String type) throws DnsException {
        Request request = new Request.Builder()
                .url(BASE_URL + "/domains/" + domain + "/records/" + type + "/" + hostname)
                .header("Authorization", "sso-key " + apiKey + ":" + apiSecret)
                .delete()
                .build();

        try (Response response = httpClient.newCall(request).execute()) {
            if (response.isSuccessful() || response.code() == 404) {
                return true;
            } else {
                String responseBody = response.body() != null ? response.body().string() : "";
                throw new DnsException("GoDaddy delete " + type + " error " + response.code() + ": " + responseBody);
            }
        } catch (IOException e) {
            throw new DnsException("GoDaddy delete " + type + " request failed: " + e.getMessage(), e);
        }
    }

    /**
     * Get all A records for the domain.
     */
    public List<DnsRecord> getARecords() throws DnsException {
        Request request = new Request.Builder()
                .url(BASE_URL + "/domains/" + domain + "/records/A")
                .header("Authorization", "sso-key " + apiKey + ":" + apiSecret)
                .get()
                .build();

        try (Response response = httpClient.newCall(request).execute()) {
            String responseBody = response.body() != null ? response.body().string() : "";

            if (response.isSuccessful()) {
                return objectMapper.readValue(responseBody, new TypeReference<List<DnsRecord>>() {});
            } else if (response.code() == 404) {
                return new ArrayList<>();
            } else {
                throw new DnsException("GoDaddy get records error " + response.code() + ": " + responseBody);
            }
        } catch (IOException e) {
            throw new DnsException("GoDaddy get records request failed: " + e.getMessage(), e);
        }
    }

    @Override
    public boolean setARecords(String hostname, List<String> ipAddresses, int ttl) throws DnsException {
        if (ipAddresses == null || ipAddresses.isEmpty()) {
            return deleteARecord(hostname);
        }

        log.info("GoDaddy: Setting {} A records for {}.{} -> {}", ipAddresses.size(), hostname, domain, ipAddresses);

        // GoDaddy PUT replaces all records of type+name atomically
        List<DnsRecord> records = new ArrayList<>();
        for (String ip : ipAddresses) {
            DnsRecord record = new DnsRecord();
            record.data = ip;
            record.name = hostname;
            record.ttl = Math.max(ttl, 600);
            record.type = "A";
            records.add(record);
        }

        try {
            String jsonBody = objectMapper.writeValueAsString(records);

            Request request = new Request.Builder()
                    .url(BASE_URL + "/domains/" + domain + "/records/A/" + hostname)
                    .header("Authorization", "sso-key " + apiKey + ":" + apiSecret)
                    .header("Content-Type", "application/json")
                    .put(RequestBody.create(jsonBody, JSON))
                    .build();

            try (Response response = httpClient.newCall(request).execute()) {
                String responseBody = response.body() != null ? response.body().string() : "";

                if (response.isSuccessful()) {
                    log.info("GoDaddy: {} A records for {}.{} set successfully", ipAddresses.size(), hostname, domain);
                    return true;
                } else {
                    throw new DnsException("GoDaddy API error " + response.code() + ": " + responseBody);
                }
            }
        } catch (IOException e) {
            throw new DnsException("GoDaddy request failed: " + e.getMessage(), e);
        }
    }

    // ==================== Generic CRUD Methods ====================

    /**
     * Get all DNS records for the domain (all types).
     */
    public List<DnsRecord> getAllRecords() throws DnsException {
        Request request = new Request.Builder()
                .url(BASE_URL + "/domains/" + domain + "/records")
                .header("Authorization", "sso-key " + apiKey + ":" + apiSecret)
                .get()
                .build();

        try (Response response = httpClient.newCall(request).execute()) {
            String responseBody = response.body() != null ? response.body().string() : "";

            if (response.isSuccessful()) {
                return objectMapper.readValue(responseBody, new TypeReference<List<DnsRecord>>() {});
            } else if (response.code() == 404) {
                return new ArrayList<>();
            } else {
                throw new DnsException("GoDaddy get all records error " + response.code() + ": " + responseBody);
            }
        } catch (IOException e) {
            throw new DnsException("GoDaddy get all records request failed: " + e.getMessage(), e);
        }
    }

    @Override
    public List<GenericDnsRecord> listAllRecords() throws DnsException {
        List<DnsRecord> records = getAllRecords();
        List<GenericDnsRecord> result = new ArrayList<>();
        for (DnsRecord record : records) {
            String id = record.type + ":" + record.name;
            result.add(new GenericDnsRecord(id, record.type, record.name, record.data, record.ttl));
        }
        return result;
    }

    @Override
    public boolean createRecord(String type, String name, String value, int ttl) throws DnsException {
        log.info("GoDaddy: Creating {} record {}.{} -> {}", type, name, domain, value);

        DnsRecord record = new DnsRecord();
        record.data = value;
        record.name = name;
        record.ttl = Math.max(ttl, 600); // GoDaddy minimum TTL is 600
        record.type = type;

        List<DnsRecord> records = List.of(record);

        try {
            String jsonBody = objectMapper.writeValueAsString(records);

            Request request = new Request.Builder()
                    .url(BASE_URL + "/domains/" + domain + "/records/" + type + "/" + name)
                    .header("Authorization", "sso-key " + apiKey + ":" + apiSecret)
                    .header("Content-Type", "application/json")
                    .put(RequestBody.create(jsonBody, JSON))
                    .build();

            try (Response response = httpClient.newCall(request).execute()) {
                String responseBody = response.body() != null ? response.body().string() : "";

                if (response.isSuccessful()) {
                    log.info("GoDaddy: {} record {}.{} created successfully", type, name, domain);
                    return true;
                } else {
                    throw new DnsException("GoDaddy API error " + response.code() + ": " + responseBody);
                }
            }
        } catch (IOException e) {
            throw new DnsException("GoDaddy request failed: " + e.getMessage(), e);
        }
    }

    @Override
    public boolean updateRecord(String recordId, String type, String name, String value, int ttl) throws DnsException {
        log.info("GoDaddy: Updating {} record {}.{} -> {}", type, name, domain, value);
        // GoDaddy uses PUT to replace records at type+name, so update is the same as create
        return createRecord(type, name, value, ttl);
    }

    @Override
    public boolean deleteRecordByTypeAndName(String type, String name) throws DnsException {
        log.info("GoDaddy: Deleting {} record {}.{}", type, name, domain);

        Request request = new Request.Builder()
                .url(BASE_URL + "/domains/" + domain + "/records/" + type + "/" + name)
                .header("Authorization", "sso-key " + apiKey + ":" + apiSecret)
                .delete()
                .build();

        try (Response response = httpClient.newCall(request).execute()) {
            String responseBody = response.body() != null ? response.body().string() : "";

            if (response.isSuccessful() || response.code() == 404) {
                log.info("GoDaddy: {} record {}.{} deleted", type, name, domain);
                return true;
            } else {
                throw new DnsException("GoDaddy delete error " + response.code() + ": " + responseBody);
            }
        } catch (IOException e) {
            throw new DnsException("GoDaddy delete request failed: " + e.getMessage(), e);
        }
    }

    // ==================== Data Classes ====================

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class DnsRecord {
        @JsonProperty("data")
        public String data;

        @JsonProperty("name")
        public String name;

        @JsonProperty("ttl")
        public int ttl;

        @JsonProperty("type")
        public String type;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class DomainInfo {
        @JsonProperty("domain")
        public String domain;

        @JsonProperty("status")
        public String status;

        @JsonProperty("expires")
        public String expires;
    }
}
