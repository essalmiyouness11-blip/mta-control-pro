package com.agency.mtacontrol.service.dns;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.naming.Context;
import javax.naming.NamingEnumeration;
import javax.naming.NamingException;
import javax.naming.directory.*;
import java.util.*;
import java.util.concurrent.*;

/**
 * Service for performing DNS lookups and verification.
 * Provides methods to query various DNS record types and verify propagation.
 */
public class DnsVerificationService {
    private static final Logger logger = LoggerFactory.getLogger(DnsVerificationService.class);

    // Public DNS resolvers for verification
    public static final Map<String, String> DNS_RESOLVERS = new LinkedHashMap<>() {{
        put("Google", "8.8.8.8");
        put("Google Secondary", "8.8.4.4");
        put("Cloudflare", "1.1.1.1");
        put("Cloudflare Secondary", "1.0.0.1");
        put("OpenDNS", "208.67.222.222");
        put("Quad9", "9.9.9.9");
        put("Level3", "4.2.2.1");
        put("Comodo", "8.26.56.26");
    }};

    private static final int DEFAULT_TIMEOUT = 5000; // 5 seconds
    private final ExecutorService executor;

    public DnsVerificationService() {
        this.executor = Executors.newFixedThreadPool(8);
    }

    /**
     * DNS Record types supported for lookup.
     */
    public enum RecordType {
        A, AAAA, MX, TXT, CNAME, NS, PTR, SOA, CAA
    }

    /**
     * Result of a DNS lookup.
     */
    public static class DnsLookupResult {
        private final String resolver;
        private final String resolverIp;
        private final RecordType recordType;
        private final String query;
        private final List<String> records;
        private final boolean success;
        private final String error;
        private final long responseTimeMs;

        public DnsLookupResult(String resolver, String resolverIp, RecordType recordType,
                               String query, List<String> records, boolean success,
                               String error, long responseTimeMs) {
            this.resolver = resolver;
            this.resolverIp = resolverIp;
            this.recordType = recordType;
            this.query = query;
            this.records = records != null ? records : new ArrayList<>();
            this.success = success;
            this.error = error;
            this.responseTimeMs = responseTimeMs;
        }

        public String getResolver() { return resolver; }
        public String getResolverIp() { return resolverIp; }
        public RecordType getRecordType() { return recordType; }
        public String getQuery() { return query; }
        public List<String> getRecords() { return records; }
        public boolean isSuccess() { return success; }
        public String getError() { return error; }
        public long getResponseTimeMs() { return responseTimeMs; }

        public boolean hasRecords() {
            return success && records != null && !records.isEmpty();
        }
    }

    /**
     * Perform a DNS lookup for the specified record type.
     */
    public DnsLookupResult lookup(String hostname, RecordType recordType) {
        return lookup(hostname, recordType, "System Default", null);
    }

    /**
     * Perform a DNS lookup using a specific resolver.
     */
    public DnsLookupResult lookup(String hostname, RecordType recordType, String resolverName, String resolverIp) {
        long startTime = System.currentTimeMillis();

        try {
            Hashtable<String, String> env = new Hashtable<>();
            env.put(Context.INITIAL_CONTEXT_FACTORY, "com.sun.jndi.dns.DnsContextFactory");

            if (resolverIp != null && !resolverIp.isEmpty()) {
                env.put(Context.PROVIDER_URL, "dns://" + resolverIp);
            }

            env.put("com.sun.jndi.dns.timeout.initial", String.valueOf(DEFAULT_TIMEOUT));
            env.put("com.sun.jndi.dns.timeout.retries", "2");

            DirContext ctx = new InitialDirContext(env);

            String[] recordTypes = { recordType.name() };
            Attributes attrs = ctx.getAttributes(hostname, recordTypes);

            List<String> records = new ArrayList<>();
            Attribute attr = attrs.get(recordType.name());

            if (attr != null) {
                NamingEnumeration<?> values = attr.getAll();
                while (values.hasMore()) {
                    Object value = values.next();
                    records.add(value.toString());
                }
            }

            ctx.close();

            long responseTime = System.currentTimeMillis() - startTime;
            return new DnsLookupResult(resolverName, resolverIp, recordType, hostname,
                    records, true, null, responseTime);

        } catch (NamingException e) {
            long responseTime = System.currentTimeMillis() - startTime;
            String error = e.getMessage();

            // Check for NXDOMAIN (name not found)
            if (error != null && error.contains("Name not found")) {
                return new DnsLookupResult(resolverName, resolverIp, recordType, hostname,
                        new ArrayList<>(), true, null, responseTime);
            }

            logger.debug("DNS lookup failed for {} {} via {}: {}", hostname, recordType, resolverName, error);
            return new DnsLookupResult(resolverName, resolverIp, recordType, hostname,
                    null, false, error, responseTime);
        }
    }

    /**
     * Lookup A records for a hostname.
     */
    public List<String> lookupA(String hostname) {
        DnsLookupResult result = lookup(hostname, RecordType.A);
        return result.getRecords();
    }

    /**
     * Lookup AAAA (IPv6) records for a hostname.
     */
    public List<String> lookupAAAA(String hostname) {
        DnsLookupResult result = lookup(hostname, RecordType.AAAA);
        return result.getRecords();
    }

    /**
     * Lookup MX records for a domain.
     */
    public List<MxRecord> lookupMX(String domain) {
        DnsLookupResult result = lookup(domain, RecordType.MX);
        List<MxRecord> mxRecords = new ArrayList<>();

        for (String record : result.getRecords()) {
            // MX record format: "priority hostname"
            String[] parts = record.trim().split("\\s+", 2);
            if (parts.length == 2) {
                try {
                    int priority = Integer.parseInt(parts[0]);
                    String host = parts[1].endsWith(".") ? parts[1].substring(0, parts[1].length() - 1) : parts[1];
                    mxRecords.add(new MxRecord(priority, host));
                } catch (NumberFormatException e) {
                    logger.warn("Invalid MX record format: {}", record);
                }
            }
        }

        mxRecords.sort(Comparator.comparingInt(MxRecord::getPriority));
        return mxRecords;
    }

    /**
     * Lookup TXT records for a hostname.
     */
    public List<String> lookupTXT(String hostname) {
        DnsLookupResult result = lookup(hostname, RecordType.TXT);
        List<String> txtRecords = new ArrayList<>();

        for (String record : result.getRecords()) {
            // Remove surrounding quotes if present
            String cleaned = record;
            if (cleaned.startsWith("\"") && cleaned.endsWith("\"")) {
                cleaned = cleaned.substring(1, cleaned.length() - 1);
            }
            txtRecords.add(cleaned);
        }

        return txtRecords;
    }

    /**
     * Lookup PTR record for an IP address.
     */
    public String lookupPTR(String ipAddress) {
        String ptrQuery = buildPtrQuery(ipAddress);
        DnsLookupResult result = lookup(ptrQuery, RecordType.PTR);

        if (result.hasRecords()) {
            String ptr = result.getRecords().get(0);
            // Remove trailing dot if present
            return ptr.endsWith(".") ? ptr.substring(0, ptr.length() - 1) : ptr;
        }
        return null;
    }

    /**
     * Lookup NS records for a domain.
     */
    public List<String> lookupNS(String domain) {
        DnsLookupResult result = lookup(domain, RecordType.NS);
        List<String> nsRecords = new ArrayList<>();

        for (String record : result.getRecords()) {
            String ns = record.endsWith(".") ? record.substring(0, record.length() - 1) : record;
            nsRecords.add(ns);
        }

        return nsRecords;
    }

    /**
     * Lookup CNAME record for a hostname.
     */
    public String lookupCNAME(String hostname) {
        DnsLookupResult result = lookup(hostname, RecordType.CNAME);
        if (result.hasRecords()) {
            String cname = result.getRecords().get(0);
            return cname.endsWith(".") ? cname.substring(0, cname.length() - 1) : cname;
        }
        return null;
    }

    /**
     * Lookup SPF record for a domain.
     */
    public String lookupSPF(String domain) {
        List<String> txtRecords = lookupTXT(domain);
        for (String txt : txtRecords) {
            if (txt.toLowerCase().startsWith("v=spf1")) {
                return txt;
            }
        }
        return null;
    }

    /**
     * Lookup DKIM record for a domain and selector.
     */
    public String lookupDKIM(String domain, String selector) {
        String dkimHost = selector + "._domainkey." + domain;
        List<String> txtRecords = lookupTXT(dkimHost);

        for (String txt : txtRecords) {
            if (txt.toLowerCase().contains("v=dkim1")) {
                return txt;
            }
        }
        return null;
    }

    /**
     * Lookup DMARC record for a domain.
     */
    public String lookupDMARC(String domain) {
        String dmarcHost = "_dmarc." + domain;
        List<String> txtRecords = lookupTXT(dmarcHost);

        for (String txt : txtRecords) {
            if (txt.toLowerCase().startsWith("v=dmarc1")) {
                return txt;
            }
        }
        return null;
    }

    /**
     * Verify a DNS record exists with expected value across multiple resolvers.
     */
    public Map<String, DnsLookupResult> verifyAcrossResolvers(String hostname, RecordType recordType) {
        Map<String, DnsLookupResult> results = new ConcurrentHashMap<>();
        List<Future<?>> futures = new ArrayList<>();

        for (Map.Entry<String, String> resolver : DNS_RESOLVERS.entrySet()) {
            futures.add(executor.submit(() -> {
                DnsLookupResult result = lookup(hostname, recordType, resolver.getKey(), resolver.getValue());
                results.put(resolver.getKey(), result);
            }));
        }

        // Wait for all lookups to complete
        for (Future<?> future : futures) {
            try {
                future.get(DEFAULT_TIMEOUT + 2000, TimeUnit.MILLISECONDS);
            } catch (Exception e) {
                logger.debug("Resolver lookup timed out or failed: {}", e.getMessage());
            }
        }

        return results;
    }

    /**
     * Check if a record has propagated to all resolvers.
     */
    public PropagationStatus checkPropagation(String hostname, RecordType recordType, String expectedValue) {
        Map<String, DnsLookupResult> results = verifyAcrossResolvers(hostname, recordType);

        int propagated = 0;
        int total = results.size();
        List<String> pendingResolvers = new ArrayList<>();
        List<String> errorResolvers = new ArrayList<>();

        for (Map.Entry<String, DnsLookupResult> entry : results.entrySet()) {
            DnsLookupResult result = entry.getValue();

            if (!result.isSuccess()) {
                errorResolvers.add(entry.getKey());
                continue;
            }

            boolean found = false;
            for (String record : result.getRecords()) {
                if (expectedValue == null || record.contains(expectedValue) ||
                    normalizeRecord(record).equals(normalizeRecord(expectedValue))) {
                    found = true;
                    break;
                }
            }

            if (found) {
                propagated++;
            } else {
                pendingResolvers.add(entry.getKey());
            }
        }

        return new PropagationStatus(propagated, total, pendingResolvers, errorResolvers);
    }

    /**
     * Build PTR query from IP address.
     */
    private String buildPtrQuery(String ipAddress) {
        if (ipAddress.contains(":")) {
            // IPv6 - expand and reverse
            return buildIPv6PtrQuery(ipAddress);
        } else {
            // IPv4 - reverse octets
            String[] octets = ipAddress.split("\\.");
            StringBuilder sb = new StringBuilder();
            for (int i = octets.length - 1; i >= 0; i--) {
                sb.append(octets[i]).append(".");
            }
            sb.append("in-addr.arpa");
            return sb.toString();
        }
    }

    private String buildIPv6PtrQuery(String ipv6) {
        // Simplified IPv6 PTR query building
        // Full implementation would need to expand :: and reverse nibbles
        return ipv6.replace(":", "") + ".ip6.arpa";
    }

    private String normalizeRecord(String record) {
        if (record == null) return "";
        return record.trim().toLowerCase().replaceAll("\\s+", " ");
    }

    /**
     * Shutdown the executor service.
     */
    public void shutdown() {
        executor.shutdown();
        try {
            if (!executor.awaitTermination(5, TimeUnit.SECONDS)) {
                executor.shutdownNow();
            }
        } catch (InterruptedException e) {
            executor.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }

    /**
     * MX Record representation.
     */
    public static class MxRecord {
        private final int priority;
        private final String hostname;

        public MxRecord(int priority, String hostname) {
            this.priority = priority;
            this.hostname = hostname;
        }

        public int getPriority() { return priority; }
        public String getHostname() { return hostname; }

        @Override
        public String toString() {
            return priority + " " + hostname;
        }
    }

    /**
     * DNS Propagation status.
     */
    public static class PropagationStatus {
        private final int propagatedCount;
        private final int totalResolvers;
        private final List<String> pendingResolvers;
        private final List<String> errorResolvers;

        public PropagationStatus(int propagatedCount, int totalResolvers,
                                  List<String> pendingResolvers, List<String> errorResolvers) {
            this.propagatedCount = propagatedCount;
            this.totalResolvers = totalResolvers;
            this.pendingResolvers = pendingResolvers;
            this.errorResolvers = errorResolvers;
        }

        public int getPropagatedCount() { return propagatedCount; }
        public int getTotalResolvers() { return totalResolvers; }
        public List<String> getPendingResolvers() { return pendingResolvers; }
        public List<String> getErrorResolvers() { return errorResolvers; }

        public double getPercentage() {
            return totalResolvers > 0 ? (propagatedCount * 100.0 / totalResolvers) : 0;
        }

        public boolean isFullyPropagated() {
            return propagatedCount == totalResolvers && errorResolvers.isEmpty();
        }
    }
}
