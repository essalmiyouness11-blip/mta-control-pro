package com.agency.mtacontrol.service.dns;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.naming.Context;
import javax.naming.NamingException;
import javax.naming.directory.Attributes;
import javax.naming.directory.DirContext;
import javax.naming.directory.InitialDirContext;
import java.util.*;
import java.util.concurrent.*;

/**
 * Service for checking IP addresses and domains against DNS-based blacklists (DNSBLs).
 * Supports major email blacklist providers for spam detection.
 */
public class DnsBlacklistService {
    private static final Logger logger = LoggerFactory.getLogger(DnsBlacklistService.class);

    // Major DNS Blacklists for email
    public static final Map<String, BlacklistInfo> BLACKLISTS = new LinkedHashMap<>() {{
        // Critical blacklists (widely used)
        put("zen.spamhaus.org", new BlacklistInfo("Spamhaus ZEN", "Combined Spamhaus blocklists", BlacklistSeverity.CRITICAL));
        put("bl.spamcop.net", new BlacklistInfo("SpamCop", "User-reported spam sources", BlacklistSeverity.HIGH));
        put("b.barracudacentral.org", new BlacklistInfo("Barracuda", "Barracuda reputation system", BlacklistSeverity.HIGH));

        // High-impact blacklists
        put("dnsbl.sorbs.net", new BlacklistInfo("SORBS", "Spam and Open Relay Blocking System", BlacklistSeverity.MEDIUM));
        put("spam.dnsbl.sorbs.net", new BlacklistInfo("SORBS Spam", "SORBS spam sources only", BlacklistSeverity.MEDIUM));
        put("bl.mailspike.net", new BlacklistInfo("Mailspike", "Mailspike reputation list", BlacklistSeverity.MEDIUM));

        // Additional blacklists
        put("dnsbl-1.uceprotect.net", new BlacklistInfo("UCEPROTECT L1", "Single IP addresses", BlacklistSeverity.MEDIUM));
        put("dnsbl-2.uceprotect.net", new BlacklistInfo("UCEPROTECT L2", "IP ranges with abuse", BlacklistSeverity.LOW));
        put("psbl.surriel.com", new BlacklistInfo("PSBL", "Passive Spam Block List", BlacklistSeverity.LOW));
        put("dyna.spamrats.com", new BlacklistInfo("SpamRATS Dyna", "Dynamic IP ranges", BlacklistSeverity.LOW));
        put("noptr.spamrats.com", new BlacklistInfo("SpamRATS NoPtr", "IPs without PTR records", BlacklistSeverity.LOW));
        put("spam.spamrats.com", new BlacklistInfo("SpamRATS Spam", "Known spam sources", BlacklistSeverity.MEDIUM));

        // Domain blacklists (for domain reputation)
        put("dbl.spamhaus.org", new BlacklistInfo("Spamhaus DBL", "Domain Block List", BlacklistSeverity.CRITICAL));
        put("multi.surbl.org", new BlacklistInfo("SURBL Multi", "Spam URI blacklist", BlacklistSeverity.HIGH));
        put("black.uribl.com", new BlacklistInfo("URIBL Black", "URI blacklist", BlacklistSeverity.HIGH));
    }};

    // IP-only blacklists (subset of above that work with IPs)
    public static final Set<String> IP_BLACKLISTS = Set.of(
            "zen.spamhaus.org",
            "bl.spamcop.net",
            "b.barracudacentral.org",
            "dnsbl.sorbs.net",
            "spam.dnsbl.sorbs.net",
            "bl.mailspike.net",
            "dnsbl-1.uceprotect.net",
            "dnsbl-2.uceprotect.net",
            "psbl.surriel.com",
            "dyna.spamrats.com",
            "noptr.spamrats.com",
            "spam.spamrats.com"
    );

    // Domain-only blacklists
    public static final Set<String> DOMAIN_BLACKLISTS = Set.of(
            "dbl.spamhaus.org",
            "multi.surbl.org",
            "black.uribl.com"
    );

    private static final int DEFAULT_TIMEOUT = 3000;
    private final ExecutorService executor;

    public DnsBlacklistService() {
        this.executor = Executors.newFixedThreadPool(16, r -> {
            Thread t = new Thread(r, "DnsBlacklist-Worker");
            t.setDaemon(true);
            return t;
        });
    }

    /**
     * Blacklist severity levels.
     */
    public enum BlacklistSeverity {
        CRITICAL, HIGH, MEDIUM, LOW
    }

    /**
     * Blacklist information.
     */
    public static class BlacklistInfo {
        private final String name;
        private final String description;
        private final BlacklistSeverity severity;

        public BlacklistInfo(String name, String description, BlacklistSeverity severity) {
            this.name = name;
            this.description = description;
            this.severity = severity;
        }

        public String getName() { return name; }
        public String getDescription() { return description; }
        public BlacklistSeverity getSeverity() { return severity; }
    }

    /**
     * Result of a single blacklist check.
     */
    public static class BlacklistCheckResult {
        private final String blacklist;
        private final BlacklistInfo info;
        private final boolean listed;
        private final String returnCode;
        private final long responseTimeMs;
        private final String error;

        public BlacklistCheckResult(String blacklist, BlacklistInfo info, boolean listed,
                                     String returnCode, long responseTimeMs, String error) {
            this.blacklist = blacklist;
            this.info = info;
            this.listed = listed;
            this.returnCode = returnCode;
            this.responseTimeMs = responseTimeMs;
            this.error = error;
        }

        public String getBlacklist() { return blacklist; }
        public BlacklistInfo getInfo() { return info; }
        public boolean isListed() { return listed; }
        public String getReturnCode() { return returnCode; }
        public long getResponseTimeMs() { return responseTimeMs; }
        public String getError() { return error; }
        public boolean isSuccess() { return error == null; }
    }

    /**
     * Complete blacklist report for an IP or domain.
     */
    public static class BlacklistReport {
        private final String target;
        private final boolean isIp;
        private final List<BlacklistCheckResult> results;
        private final long totalTimeMs;

        public BlacklistReport(String target, boolean isIp, List<BlacklistCheckResult> results, long totalTimeMs) {
            this.target = target;
            this.isIp = isIp;
            this.results = results;
            this.totalTimeMs = totalTimeMs;
        }

        public String getTarget() { return target; }
        public boolean isIp() { return isIp; }
        public List<BlacklistCheckResult> getResults() { return results; }
        public long getTotalTimeMs() { return totalTimeMs; }

        public int getListedCount() {
            return (int) results.stream().filter(BlacklistCheckResult::isListed).count();
        }

        public int getTotalChecked() {
            return (int) results.stream().filter(BlacklistCheckResult::isSuccess).count();
        }

        public List<BlacklistCheckResult> getListings() {
            return results.stream().filter(BlacklistCheckResult::isListed).toList();
        }

        public boolean isClean() {
            return getListedCount() == 0;
        }

        public BlacklistSeverity getHighestSeverity() {
            return results.stream()
                    .filter(BlacklistCheckResult::isListed)
                    .map(r -> r.getInfo().getSeverity())
                    .min(Comparator.comparingInt(Enum::ordinal))
                    .orElse(null);
        }

        public String getStatus() {
            if (isClean()) return "CLEAN";
            BlacklistSeverity severity = getHighestSeverity();
            if (severity == BlacklistSeverity.CRITICAL) return "CRITICAL";
            if (severity == BlacklistSeverity.HIGH) return "HIGH_RISK";
            if (severity == BlacklistSeverity.MEDIUM) return "MEDIUM_RISK";
            return "LOW_RISK";
        }
    }

    /**
     * Check an IP address against all IP blacklists.
     */
    public BlacklistReport checkIP(String ipAddress) {
        return checkIP(ipAddress, IP_BLACKLISTS);
    }

    /**
     * Check an IP address against specified blacklists.
     */
    public BlacklistReport checkIP(String ipAddress, Set<String> blacklists) {
        long startTime = System.currentTimeMillis();
        List<BlacklistCheckResult> results = new CopyOnWriteArrayList<>();
        List<Future<?>> futures = new ArrayList<>();

        String reversedIp = reverseIP(ipAddress);

        for (String blacklist : blacklists) {
            if (!IP_BLACKLISTS.contains(blacklist)) continue;

            futures.add(executor.submit(() -> {
                BlacklistCheckResult result = checkAgainstBlacklist(reversedIp, blacklist, true);
                results.add(result);
            }));
        }

        waitForFutures(futures);

        // Sort by severity
        results.sort((a, b) -> {
            if (a.isListed() != b.isListed()) return a.isListed() ? -1 : 1;
            return a.getInfo().getSeverity().compareTo(b.getInfo().getSeverity());
        });

        return new BlacklistReport(ipAddress, true, results, System.currentTimeMillis() - startTime);
    }

    /**
     * Check a domain against all domain blacklists.
     */
    public BlacklistReport checkDomain(String domain) {
        return checkDomain(domain, DOMAIN_BLACKLISTS);
    }

    /**
     * Check a domain against specified blacklists.
     */
    public BlacklistReport checkDomain(String domain, Set<String> blacklists) {
        long startTime = System.currentTimeMillis();
        List<BlacklistCheckResult> results = new CopyOnWriteArrayList<>();
        List<Future<?>> futures = new ArrayList<>();

        // Remove any leading www.
        String cleanDomain = domain.toLowerCase().replaceFirst("^www\\.", "");

        for (String blacklist : blacklists) {
            if (!DOMAIN_BLACKLISTS.contains(blacklist)) continue;

            futures.add(executor.submit(() -> {
                BlacklistCheckResult result = checkAgainstBlacklist(cleanDomain, blacklist, false);
                results.add(result);
            }));
        }

        waitForFutures(futures);

        results.sort((a, b) -> {
            if (a.isListed() != b.isListed()) return a.isListed() ? -1 : 1;
            return a.getInfo().getSeverity().compareTo(b.getInfo().getSeverity());
        });

        return new BlacklistReport(domain, false, results, System.currentTimeMillis() - startTime);
    }

    /**
     * Check multiple IPs in parallel.
     */
    public Map<String, BlacklistReport> checkMultipleIPs(List<String> ipAddresses) {
        Map<String, BlacklistReport> reports = new ConcurrentHashMap<>();
        List<Future<?>> futures = new ArrayList<>();

        for (String ip : ipAddresses) {
            futures.add(executor.submit(() -> {
                BlacklistReport report = checkIP(ip);
                reports.put(ip, report);
            }));
        }

        waitForFutures(futures);
        return reports;
    }

    /**
     * Quick check - just check critical blacklists.
     */
    public BlacklistReport quickCheckIP(String ipAddress) {
        Set<String> criticalLists = Set.of(
                "zen.spamhaus.org",
                "bl.spamcop.net",
                "b.barracudacentral.org"
        );
        return checkIP(ipAddress, criticalLists);
    }

    /**
     * Check against a single blacklist.
     */
    private BlacklistCheckResult checkAgainstBlacklist(String query, String blacklist, boolean isIp) {
        long startTime = System.currentTimeMillis();
        BlacklistInfo info = BLACKLISTS.getOrDefault(blacklist,
                new BlacklistInfo(blacklist, "Unknown blacklist", BlacklistSeverity.MEDIUM));

        String lookupQuery = query + "." + blacklist;

        try {
            Hashtable<String, String> env = new Hashtable<>();
            env.put(Context.INITIAL_CONTEXT_FACTORY, "com.sun.jndi.dns.DnsContextFactory");
            env.put("com.sun.jndi.dns.timeout.initial", String.valueOf(DEFAULT_TIMEOUT));
            env.put("com.sun.jndi.dns.timeout.retries", "1");

            DirContext ctx = new InitialDirContext(env);
            Attributes attrs = ctx.getAttributes(lookupQuery, new String[]{"A"});
            ctx.close();

            // If we get a response, the IP/domain is listed
            var aRecord = attrs.get("A");
            String returnCode = aRecord != null ? aRecord.get().toString() : "127.0.0.1";

            return new BlacklistCheckResult(blacklist, info, true, returnCode,
                    System.currentTimeMillis() - startTime, null);

        } catch (NamingException e) {
            String message = e.getMessage();

            // NXDOMAIN = not listed (this is good)
            if (message != null && (message.contains("Name not found") ||
                    message.contains("NXDOMAIN") || message.contains("not found"))) {
                return new BlacklistCheckResult(blacklist, info, false, null,
                        System.currentTimeMillis() - startTime, null);
            }

            // Timeout or other error
            logger.debug("Blacklist check failed for {} on {}: {}", query, blacklist, message);
            return new BlacklistCheckResult(blacklist, info, false, null,
                    System.currentTimeMillis() - startTime, "Timeout or error: " + message);
        }
    }

    /**
     * Reverse IP address for DNSBL lookup.
     */
    private String reverseIP(String ipAddress) {
        if (ipAddress.contains(":")) {
            // IPv6 - not commonly supported by DNSBLs
            return ipAddress;
        }

        String[] octets = ipAddress.split("\\.");
        StringBuilder reversed = new StringBuilder();
        for (int i = octets.length - 1; i >= 0; i--) {
            reversed.append(octets[i]);
            if (i > 0) reversed.append(".");
        }
        return reversed.toString();
    }

    private void waitForFutures(List<Future<?>> futures) {
        for (Future<?> future : futures) {
            try {
                future.get(DEFAULT_TIMEOUT + 2000, TimeUnit.MILLISECONDS);
            } catch (Exception e) {
                logger.debug("Blacklist check timed out: {}", e.getMessage());
            }
        }
    }

    /**
     * Get all available blacklists.
     */
    public Map<String, BlacklistInfo> getAvailableBlacklists() {
        return Collections.unmodifiableMap(BLACKLISTS);
    }

    /**
     * Get IP-specific blacklists.
     */
    public Set<String> getIPBlacklists() {
        return Collections.unmodifiableSet(IP_BLACKLISTS);
    }

    /**
     * Get domain-specific blacklists.
     */
    public Set<String> getDomainBlacklists() {
        return Collections.unmodifiableSet(DOMAIN_BLACKLISTS);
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
}
