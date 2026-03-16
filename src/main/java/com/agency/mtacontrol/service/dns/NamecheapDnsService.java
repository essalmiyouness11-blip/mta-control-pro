package com.agency.mtacontrol.service.dns;

import com.agency.mtacontrol.model.Credentials;
import okhttp3.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Namecheap DNS API service for managing DNS records.
 * API Documentation: https://www.namecheap.com/support/api/methods/
 *
 * Note: Namecheap API requires whitelisted IP addresses.
 */
public class NamecheapDnsService implements DnsProvider {

    private static final Logger log = LoggerFactory.getLogger(NamecheapDnsService.class);

    private static final String BASE_URL = "https://api.namecheap.com/xml.response";

    private final OkHttpClient httpClient;
    private final String apiUser;
    private final String apiKey;
    private final String username;
    private final String clientIp;
    private String domain;
    private String sld; // Second-level domain (e.g., "example" from "example.com")
    private String tld; // Top-level domain (e.g., "com" from "example.com")

    public NamecheapDnsService(Credentials.NamecheapCredentials credentials, String domain) {
        this.apiUser = credentials.getApiUser();
        this.apiKey = credentials.getApiKey();
        this.username = credentials.getUsername();
        this.clientIp = credentials.getClientIp();
        setDomain(domain);
        this.httpClient = new OkHttpClient.Builder()
                .connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                .build();
    }

    public NamecheapDnsService(String apiUser, String apiKey, String username, String clientIp, String domain) {
        this.apiUser = apiUser;
        this.apiKey = apiKey;
        this.username = username;
        this.clientIp = clientIp;
        setDomain(domain);
        this.httpClient = new OkHttpClient.Builder()
                .connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                .build();
    }

    private void setDomain(String domain) {
        this.domain = domain;
        if (domain != null && domain.contains(".")) {
            int lastDot = domain.lastIndexOf('.');
            this.tld = domain.substring(lastDot + 1);
            this.sld = domain.substring(0, lastDot);
        }
    }

    @Override
    public String getProviderName() {
        return "Namecheap";
    }

    @Override
    public String getDomain() {
        return domain;
    }

    @Override
    public boolean setARecord(String hostname, String ipAddress, int ttl) throws DnsException {
        log.info("Namecheap: Setting A record {}.{} -> {}", hostname, domain, ipAddress);

        // Namecheap requires getting all existing records first, then setting them all at once
        List<HostRecord> existingRecords = getHostRecords();

        // Remove any existing record with the same hostname and type
        existingRecords.removeIf(r -> r.name.equalsIgnoreCase(hostname) && r.type.equalsIgnoreCase("A"));

        // Add the new record
        HostRecord newRecord = new HostRecord();
        newRecord.name = hostname;
        newRecord.type = "A";
        newRecord.address = ipAddress;
        newRecord.ttl = Math.max(ttl, 60); // Namecheap minimum TTL is 60
        existingRecords.add(newRecord);

        return setHostRecords(existingRecords);
    }

    @Override
    public boolean deleteARecord(String hostname) throws DnsException {
        log.info("Namecheap: Deleting A record {}.{}", hostname, domain);

        List<HostRecord> existingRecords = getHostRecords();

        // Remove the record
        boolean removed = existingRecords.removeIf(r ->
                r.name.equalsIgnoreCase(hostname) && r.type.equalsIgnoreCase("A"));

        if (!removed) {
            log.info("Namecheap: A record for {} doesn't exist, nothing to delete", hostname);
            return true;
        }

        return setHostRecords(existingRecords);
    }

    @Override
    public boolean testConnection() {
        try {
            listDomains();
            log.info("Namecheap connection test successful");
            return true;
        } catch (DnsException e) {
            log.warn("Namecheap connection test failed: {}", e.getMessage());
            return false;
        }
    }

    @Override
    public List<String> listDomains() throws DnsException {
        HttpUrl url = HttpUrl.parse(BASE_URL).newBuilder()
                .addQueryParameter("ApiUser", apiUser)
                .addQueryParameter("ApiKey", apiKey)
                .addQueryParameter("UserName", username)
                .addQueryParameter("ClientIp", clientIp)
                .addQueryParameter("Command", "namecheap.domains.getList")
                .build();

        Request request = new Request.Builder().url(url).get().build();

        try (Response response = httpClient.newCall(request).execute()) {
            String responseBody = response.body() != null ? response.body().string() : "";

            Document doc = parseXml(responseBody);
            checkApiResponse(doc);

            List<String> domains = new ArrayList<>();
            NodeList domainList = doc.getElementsByTagName("Domain");
            for (int i = 0; i < domainList.getLength(); i++) {
                Element domainElement = (Element) domainList.item(i);
                String domainName = domainElement.getAttribute("Name");
                if (domainName != null && !domainName.isEmpty()) {
                    domains.add(domainName);
                }
            }

            return domains;
        } catch (IOException e) {
            throw new DnsException("Namecheap request failed: " + e.getMessage(), e);
        }
    }

    @Override
    public boolean setTxtRecord(String hostname, String value, int ttl) throws DnsException {
        log.info("Namecheap: Setting TXT record {}.{} -> {}", hostname, domain,
                value.length() > 50 ? value.substring(0, 50) + "..." : value);

        // Namecheap requires getting all existing records first, then setting them all at once
        List<HostRecord> existingRecords = getHostRecords();

        // Remove any existing record with the same hostname and type
        existingRecords.removeIf(r -> r.name.equalsIgnoreCase(hostname) && r.type.equalsIgnoreCase("TXT"));

        // Add the new record
        HostRecord newRecord = new HostRecord();
        newRecord.name = hostname;
        newRecord.type = "TXT";
        newRecord.address = value;
        newRecord.ttl = Math.max(ttl, 60); // Namecheap minimum TTL is 60
        existingRecords.add(newRecord);

        return setHostRecords(existingRecords);
    }

    @Override
    public boolean deleteTxtRecord(String hostname) throws DnsException {
        log.info("Namecheap: Deleting TXT record {}.{}", hostname, domain);

        List<HostRecord> existingRecords = getHostRecords();

        // Remove the record
        boolean removed = existingRecords.removeIf(r ->
                r.name.equalsIgnoreCase(hostname) && r.type.equalsIgnoreCase("TXT"));

        if (!removed) {
            log.info("Namecheap: TXT record for {} doesn't exist, nothing to delete", hostname);
            return true;
        }

        return setHostRecords(existingRecords);
    }

    private List<HostRecord> getHostRecords() throws DnsException {
        HttpUrl url = HttpUrl.parse(BASE_URL).newBuilder()
                .addQueryParameter("ApiUser", apiUser)
                .addQueryParameter("ApiKey", apiKey)
                .addQueryParameter("UserName", username)
                .addQueryParameter("ClientIp", clientIp)
                .addQueryParameter("Command", "namecheap.domains.dns.getHosts")
                .addQueryParameter("SLD", sld)
                .addQueryParameter("TLD", tld)
                .build();

        Request request = new Request.Builder().url(url).get().build();

        try (Response response = httpClient.newCall(request).execute()) {
            String responseBody = response.body() != null ? response.body().string() : "";

            Document doc = parseXml(responseBody);
            checkApiResponse(doc);

            List<HostRecord> records = new ArrayList<>();
            NodeList hostList = doc.getElementsByTagName("host");
            for (int i = 0; i < hostList.getLength(); i++) {
                Element hostElement = (Element) hostList.item(i);
                HostRecord record = new HostRecord();
                record.name = hostElement.getAttribute("Name");
                record.type = hostElement.getAttribute("Type");
                record.address = hostElement.getAttribute("Address");
                record.mxPref = hostElement.getAttribute("MXPref");
                String ttlStr = hostElement.getAttribute("TTL");
                record.ttl = ttlStr != null && !ttlStr.isEmpty() ? Integer.parseInt(ttlStr) : 1800;
                records.add(record);
            }

            return records;
        } catch (IOException e) {
            throw new DnsException("Namecheap get hosts request failed: " + e.getMessage(), e);
        }
    }

    private boolean setHostRecords(List<HostRecord> records) throws DnsException {
        HttpUrl.Builder urlBuilder = HttpUrl.parse(BASE_URL).newBuilder()
                .addQueryParameter("ApiUser", apiUser)
                .addQueryParameter("ApiKey", apiKey)
                .addQueryParameter("UserName", username)
                .addQueryParameter("ClientIp", clientIp)
                .addQueryParameter("Command", "namecheap.domains.dns.setHosts")
                .addQueryParameter("SLD", sld)
                .addQueryParameter("TLD", tld);

        // Add each record
        for (int i = 0; i < records.size(); i++) {
            HostRecord record = records.get(i);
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

            Document doc = parseXml(responseBody);
            checkApiResponse(doc);

            // Check if IsSuccess is true
            NodeList resultList = doc.getElementsByTagName("DomainDNSSetHostsResult");
            if (resultList.getLength() > 0) {
                Element result = (Element) resultList.item(0);
                String isSuccess = result.getAttribute("IsSuccess");
                if ("true".equalsIgnoreCase(isSuccess)) {
                    log.info("Namecheap: DNS records updated successfully");
                    return true;
                }
            }

            throw new DnsException("Namecheap: Failed to update DNS records");
        } catch (IOException e) {
            throw new DnsException("Namecheap set hosts request failed: " + e.getMessage(), e);
        }
    }

    private Document parseXml(String xml) throws DnsException {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            DocumentBuilder builder = factory.newDocumentBuilder();
            return builder.parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new DnsException("Failed to parse Namecheap XML response: " + e.getMessage(), e);
        }
    }

    private void checkApiResponse(Document doc) throws DnsException {
        NodeList apiResponseList = doc.getElementsByTagName("ApiResponse");
        if (apiResponseList.getLength() > 0) {
            Element apiResponse = (Element) apiResponseList.item(0);
            String status = apiResponse.getAttribute("Status");
            if (!"OK".equalsIgnoreCase(status)) {
                // Get error message
                NodeList errors = doc.getElementsByTagName("Error");
                if (errors.getLength() > 0) {
                    String errorMsg = errors.item(0).getTextContent();
                    throw new DnsException("Namecheap API error: " + errorMsg);
                }
                throw new DnsException("Namecheap API error: " + status);
            }
        }
    }

    @Override
    public boolean setARecords(String hostname, List<String> ipAddresses, int ttl) throws DnsException {
        if (ipAddresses == null || ipAddresses.isEmpty()) {
            return deleteARecord(hostname);
        }

        log.info("Namecheap: Setting {} A records for {}.{} -> {}", ipAddresses.size(), hostname, domain, ipAddresses);

        // Fetch all existing records
        List<HostRecord> existingRecords = getHostRecords();

        // Remove all A records at this hostname
        existingRecords.removeIf(r -> r.name.equalsIgnoreCase(hostname) && r.type.equalsIgnoreCase("A"));

        // Add new A records for all IPs
        for (String ip : ipAddresses) {
            HostRecord newRecord = new HostRecord();
            newRecord.name = hostname;
            newRecord.type = "A";
            newRecord.address = ip;
            newRecord.ttl = Math.max(ttl, 60);
            existingRecords.add(newRecord);
        }

        return setHostRecords(existingRecords);
    }

    @Override
    public boolean deleteAllRecordsOnDomain() throws DnsException {
        log.info("Namecheap: Deleting ALL A, AAAA, and TXT records on domain {}", domain);

        List<HostRecord> existingRecords = getHostRecords();
        int beforeCount = existingRecords.size();

        existingRecords.removeIf(r ->
                r.type.equalsIgnoreCase("A") ||
                r.type.equalsIgnoreCase("AAAA") ||
                r.type.equalsIgnoreCase("TXT")
        );

        int removed = beforeCount - existingRecords.size();
        log.info("Namecheap: Removing {} A/AAAA/TXT records from domain {}, keeping {} other records",
                removed, domain, existingRecords.size());

        if (removed == 0) {
            log.info("Namecheap: No A/AAAA/TXT records found on {}", domain);
            return true;
        }

        return setHostRecords(existingRecords);
    }

    @Override
    public boolean deleteAllRecordsAtSubdomain(String hostname) throws DnsException {
        log.info("Namecheap: Deleting all records at subdomain {}.{}", hostname, domain);

        // Single fetch-modify-upload cycle for efficiency
        List<HostRecord> existingRecords = getHostRecords();

        int beforeCount = existingRecords.size();
        existingRecords.removeIf(r -> {
            String name = r.name;
            // Remove A records at hostname
            if (name.equalsIgnoreCase(hostname) && r.type.equalsIgnoreCase("A")) return true;
            // Remove AAAA records at hostname
            if (name.equalsIgnoreCase(hostname) && r.type.equalsIgnoreCase("AAAA")) return true;
            // Remove TXT records at hostname (SPF, etc.)
            if (name.equalsIgnoreCase(hostname) && r.type.equalsIgnoreCase("TXT")) return true;
            // Remove TXT records at _dmarc.hostname (DMARC)
            if (name.equalsIgnoreCase("_dmarc." + hostname) && r.type.equalsIgnoreCase("TXT")) return true;
            return false;
        });
        int removed = beforeCount - existingRecords.size();
        log.info("Namecheap: Removed {} records at subdomain {}, uploading remaining {}", removed, hostname, existingRecords.size());

        return setHostRecords(existingRecords);
    }

    public static class HostRecord {
        String name;
        String type;
        String address;
        String mxPref;
        int ttl = 1800;
    }

    /**
     * Fetch all host records from Namecheap for the configured domain.
     * This is a public wrapper around the internal getHostRecords() method.
     *
     * @return list of all HostRecord entries
     * @throws DnsException if the API call fails
     */
    public List<HostRecord> getAllHostRecords() throws DnsException {
        return getHostRecords();
    }

    @Override
    public List<GenericDnsRecord> listAllRecords() throws DnsException {
        List<HostRecord> hostRecords = getAllHostRecords();
        List<GenericDnsRecord> result = new ArrayList<>();
        for (HostRecord hr : hostRecords) {
            // Use type+name as the ID since Namecheap doesn't expose record IDs
            String id = hr.type + ":" + hr.name;
            result.add(new GenericDnsRecord(id, hr.type, hr.name, hr.address, hr.ttl));
        }
        return result;
    }

    @Override
    public boolean createRecord(String type, String name, String value, int ttl) throws DnsException {
        log.info("Namecheap: Creating {} record {}.{} -> {}", type, name, domain, value);

        List<HostRecord> existingRecords = getHostRecords();

        HostRecord newRecord = new HostRecord();
        newRecord.name = name;
        newRecord.type = type;
        newRecord.address = value;
        newRecord.ttl = Math.max(ttl, 60);
        existingRecords.add(newRecord);

        return setHostRecords(existingRecords);
    }

    @Override
    public boolean updateRecord(String recordId, String type, String name, String value, int ttl) throws DnsException {
        log.info("Namecheap: Updating {} record {}.{} -> {}", type, name, domain, value);

        List<HostRecord> existingRecords = getHostRecords();

        boolean found = false;
        for (HostRecord r : existingRecords) {
            if (r.type.equalsIgnoreCase(type) && r.name.equalsIgnoreCase(name)) {
                r.address = value;
                r.ttl = Math.max(ttl, 60);
                found = true;
                break;
            }
        }

        if (!found) {
            throw new DnsException("Namecheap: No existing " + type + " record found for " + name);
        }

        return setHostRecords(existingRecords);
    }

    @Override
    public boolean deleteRecordByTypeAndName(String type, String name) throws DnsException {
        log.info("Namecheap: Deleting {} record {}.{}", type, name, domain);

        List<HostRecord> existingRecords = getHostRecords();

        boolean removed = existingRecords.removeIf(r ->
                r.type.equalsIgnoreCase(type) && r.name.equalsIgnoreCase(name));

        if (!removed) {
            log.info("Namecheap: {} record for {} doesn't exist, nothing to delete", type, name);
            return true;
        }

        return setHostRecords(existingRecords);
    }
}
