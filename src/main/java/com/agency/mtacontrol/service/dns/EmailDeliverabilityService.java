package com.agency.mtacontrol.service.dns;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.InetAddress;
import java.util.*;
import java.util.concurrent.*;
import com.agency.mtacontrol.service.ThreadPoolManager;

/**
 * Email deliverability analysis service.
 * Provides FCrDNS, SPF coverage, and composite deliverability scoring.
 */
public class EmailDeliverabilityService {
    private static final Logger log = LoggerFactory.getLogger(EmailDeliverabilityService.class);

    // ==================== FCrDNS Check ====================

    /**
     * Forward-Confirmed Reverse DNS check.
     * 1. Look up PTR record for the IP (reverse DNS)
     * 2. Look up A record for the PTR hostname
     * 3. Verify the A record points back to the original IP
     */
    public static class FCrDNSResult {
        public String ip;
        public String ptrHostname;     // What PTR resolves to
        public String forwardIp;       // What the PTR hostname's A record resolves to
        public boolean confirmed;      // true if forwardIp == ip
        public String error;

        public String getStatus() {
            if (error != null) return "ERROR";
            if (ptrHostname == null) return "NO_PTR";
            if (!confirmed) return "MISMATCH";
            return "CONFIRMED";
        }
    }

    public FCrDNSResult checkFCrDNS(String ip) {
        FCrDNSResult result = new FCrDNSResult();
        result.ip = ip;
        try {
            // Step 1: Reverse lookup (IP → hostname)
            InetAddress addr = InetAddress.getByName(ip);
            String hostname = addr.getCanonicalHostName();

            // If getCanonicalHostName returns the IP itself, no PTR exists
            if (hostname.equals(ip)) {
                result.ptrHostname = null;
                return result;
            }
            result.ptrHostname = hostname;

            // Step 2: Forward lookup (hostname → IP)
            InetAddress[] resolved = InetAddress.getAllByName(hostname);
            for (InetAddress a : resolved) {
                if (a.getHostAddress().equals(ip)) {
                    result.confirmed = true;
                    result.forwardIp = ip;
                    return result;
                }
            }
            // Mismatch — PTR hostname doesn't resolve back to original IP
            result.forwardIp = resolved.length > 0 ? resolved[0].getHostAddress() : null;
            result.confirmed = false;
        } catch (Exception e) {
            result.error = e.getMessage();
        }
        return result;
    }

    /**
     * Batch FCrDNS check for multiple IPs (parallel).
     */
    public List<FCrDNSResult> checkFCrDNSBatch(List<String> ips) {
        List<CompletableFuture<FCrDNSResult>> futures = ips.stream()
                .map(ip -> CompletableFuture.supplyAsync(() -> checkFCrDNS(ip), ThreadPoolManager.get().ioPool()))
                .toList();
        return futures.stream()
                .map(CompletableFuture::join)
                .toList();
    }

    // ==================== SPF IP Coverage ====================

    /**
     * Check which IPs are covered by a domain's SPF record.
     */
    public static class SpfCoverageResult {
        public String domain;
        public String spfRecord;
        public boolean spfFound;
        public List<String> coveredIps = new ArrayList<>();
        public List<String> uncoveredIps = new ArrayList<>();
        public int totalIps;

        public double getCoveragePercent() {
            if (totalIps == 0) return 0;
            return (coveredIps.size() * 100.0) / totalIps;
        }
    }

    public SpfCoverageResult checkSpfCoverage(String domain, List<String> sendingIps) {
        SpfCoverageResult result = new SpfCoverageResult();
        result.domain = domain;
        result.totalIps = sendingIps.size();

        // Fetch SPF record
        String spfRecord = queryDnsTxt(domain, "v=spf1");
        result.spfRecord = spfRecord;
        result.spfFound = spfRecord != null;

        if (spfRecord == null) {
            result.uncoveredIps.addAll(sendingIps);
            return result;
        }

        // Parse ip4: mechanisms from SPF record
        Set<String> spfIps = new HashSet<>();
        for (String part : spfRecord.split("\\s+")) {
            if (part.startsWith("ip4:")) {
                String ipOrCidr = part.substring(4);
                if (ipOrCidr.contains("/")) {
                    // CIDR range — expand (simplified: just add the base IP)
                    // For proper CIDR matching, we'd need a CIDR library
                    // For now, do prefix matching
                    String prefix = ipOrCidr.substring(0, ipOrCidr.indexOf('/'));
                    int cidr = Integer.parseInt(ipOrCidr.substring(ipOrCidr.indexOf('/') + 1));
                    for (String ip : sendingIps) {
                        if (matchesCidr(ip, prefix, cidr)) {
                            spfIps.add(ip);
                        }
                    }
                } else {
                    spfIps.add(ipOrCidr);
                }
            }
        }

        for (String ip : sendingIps) {
            if (spfIps.contains(ip)) {
                result.coveredIps.add(ip);
            } else {
                result.uncoveredIps.add(ip);
            }
        }

        return result;
    }

    private boolean matchesCidr(String ip, String baseIp, int cidr) {
        try {
            byte[] ipBytes = InetAddress.getByName(ip).getAddress();
            byte[] baseBytes = InetAddress.getByName(baseIp).getAddress();
            int fullBytes = cidr / 8;
            for (int i = 0; i < fullBytes && i < 4; i++) {
                if (ipBytes[i] != baseBytes[i]) return false;
            }
            int remainingBits = cidr % 8;
            if (remainingBits > 0 && fullBytes < 4) {
                int mask = (0xFF << (8 - remainingBits)) & 0xFF;
                if ((ipBytes[fullBytes] & mask) != (baseBytes[fullBytes] & mask)) return false;
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    // ==================== Deliverability Score ====================

    /**
     * Composite deliverability score for an IP.
     */
    public static class DeliverabilityScore {
        public String ip;
        public int score;           // 0-100
        public String grade;        // A, B, C, D, F
        public boolean spfPass;
        public boolean dkimFound;
        public boolean dmarcFound;
        public String dmarcPolicy;
        public boolean ptrSet;
        public boolean fcrDnsPass;
        public boolean rblClean;
        public List<String> issues = new ArrayList<>();

        public void calculate() {
            score = 0;
            if (spfPass) score += 20; else issues.add("IP not in SPF record");
            if (dkimFound) score += 20; else issues.add("No DKIM record found");
            if (dmarcFound) {
                score += 10;
                if ("reject".equals(dmarcPolicy)) score += 10;
                else if ("quarantine".equals(dmarcPolicy)) score += 5;
                else issues.add("DMARC policy is 'none' (monitor only)");
            } else {
                issues.add("No DMARC record found");
            }
            if (ptrSet) score += 15; else issues.add("No PTR record set");
            if (fcrDnsPass) score += 15; else if (ptrSet) issues.add("FCrDNS mismatch — PTR doesn't resolve back to IP");
            if (rblClean) score += 10; else issues.add("IP listed on blacklist(s)");

            score = Math.min(100, score);
            grade = score >= 90 ? "A" : score >= 75 ? "B" : score >= 60 ? "C" : score >= 40 ? "D" : "F";
        }
    }

    /**
     * Calculate deliverability score for an IP against a domain.
     */
    public DeliverabilityScore scoreIp(String ip, String domain, String dkimSelector, boolean rblClean) {
        DeliverabilityScore score = new DeliverabilityScore();
        score.ip = ip;
        score.rblClean = rblClean;

        // Check SPF coverage
        SpfCoverageResult spf = checkSpfCoverage(domain, List.of(ip));
        score.spfPass = spf.coveredIps.contains(ip);

        // Check DKIM
        String dkimRecord = queryDnsTxt(dkimSelector + "._domainkey." + domain, null);
        score.dkimFound = dkimRecord != null && dkimRecord.contains("p=");

        // Check DMARC
        String dmarcRecord = queryDnsTxt("_dmarc." + domain, "v=DMARC1");
        score.dmarcFound = dmarcRecord != null;
        if (dmarcRecord != null) {
            for (String part : dmarcRecord.split(";")) {
                part = part.trim();
                if (part.startsWith("p=")) {
                    score.dmarcPolicy = part.substring(2).trim();
                }
            }
        }

        // Check PTR + FCrDNS
        FCrDNSResult fcrDns = checkFCrDNS(ip);
        score.ptrSet = fcrDns.ptrHostname != null;
        score.fcrDnsPass = fcrDns.confirmed;

        score.calculate();
        return score;
    }

    /**
     * Batch score multiple IPs.
     */
    public List<DeliverabilityScore> scoreIpsBatch(List<String> ips, String domain,
                                                     String dkimSelector, Map<String, Boolean> rblStatus) {
        return ips.stream()
                .map(ip -> CompletableFuture.supplyAsync(() ->
                    scoreIp(ip, domain, dkimSelector, rblStatus.getOrDefault(ip, true)), ThreadPoolManager.get().ioPool()))
                .map(CompletableFuture::join)
                .toList();
    }

    // ==================== DNS Helper ====================

    private String queryDnsTxt(String hostname, String prefix) {
        try {
            java.util.Hashtable<String, String> env = new java.util.Hashtable<>();
            env.put("java.naming.factory.initial", "com.sun.jndi.dns.DnsContextFactory");
            env.put("java.naming.provider.url", "dns://8.8.8.8");
            env.put("com.sun.jndi.dns.timeout.initial", "5000");
            env.put("com.sun.jndi.dns.timeout.retries", "2");
            javax.naming.directory.DirContext ctx = new javax.naming.directory.InitialDirContext(env);
            javax.naming.directory.Attributes attrs = ctx.getAttributes(hostname, new String[]{"TXT"});
            javax.naming.directory.Attribute txtAttr = attrs.get("TXT");
            ctx.close();
            if (txtAttr != null) {
                for (int i = 0; i < txtAttr.size(); i++) {
                    String val = txtAttr.get(i).toString().replace("\"", "");
                    if (prefix == null || val.startsWith(prefix)) {
                        return val;
                    }
                }
            }
        } catch (Exception e) {
            log.debug("DNS TXT lookup failed for {}: {}", hostname, e.getMessage());
        }
        return null;
    }
}
