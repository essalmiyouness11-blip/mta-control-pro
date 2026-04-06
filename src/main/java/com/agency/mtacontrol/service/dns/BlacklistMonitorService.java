package com.agency.mtacontrol.service.dns;

import com.agency.mtacontrol.service.db.DatabaseService;
import com.agency.mtacontrol.service.db.IpEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.InetAddress;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.*;
import com.agency.mtacontrol.service.ThreadPoolManager;

/**
 * Continuous blacklist monitoring service.
 * Periodically checks IPs against major blacklists and stores results.
 */
public class BlacklistMonitorService {
    private static final Logger log = LoggerFactory.getLogger(BlacklistMonitorService.class);

    private static final String[] BLACKLISTS = {
        "zen.spamhaus.org",
        "bl.spamcop.net",
        "b.barracudacentral.org",
        "dnsbl.sorbs.net",
        "spam.dnsbl.sorbs.net",
        "bl.mailspike.org",
        "dnsbl-1.uceprotect.net",
        "psbl.surriel.com",
        "all.s5h.net",
        "rbl.interserver.net"
    };

    public static class BlacklistCheckResult {
        public String ip;
        public LocalDateTime checkedAt;
        public boolean clean;
        public List<String> listedOn = new ArrayList<>();
        public int totalChecked;

        public String getStatusText() {
            if (clean) return "CLEAN (" + totalChecked + " lists checked)";
            return "LISTED on " + listedOn.size() + "/" + totalChecked + ": " + String.join(", ", listedOn);
        }
    }

    /**
     * Check a single IP against all blacklists.
     */
    public BlacklistCheckResult checkIp(String ip) {
        BlacklistCheckResult result = new BlacklistCheckResult();
        result.ip = ip;
        result.checkedAt = LocalDateTime.now();
        result.totalChecked = BLACKLISTS.length;

        String reversed = reverseIp(ip);

        for (String bl : BLACKLISTS) {
            try {
                InetAddress.getByName(reversed + "." + bl);
                result.listedOn.add(bl);
            } catch (Exception e) {
                // Not listed — good
            }
        }

        result.clean = result.listedOn.isEmpty();

        // Persist to H2 if listed
        if (!result.clean) {
            persistBlacklistEvent(ip, result);
        }

        return result;
    }

    /**
     * Check multiple IPs in parallel.
     */
    public List<BlacklistCheckResult> checkIpsBatch(List<String> ips) {
        ExecutorService executor = Executors.newFixedThreadPool(Math.min(ips.size(), 8));
        List<CompletableFuture<BlacklistCheckResult>> futures = ips.stream()
            .map(ip -> CompletableFuture.supplyAsync(() -> checkIp(ip), executor, ThreadPoolManager.get().ioPool()))
            .toList();

        List<BlacklistCheckResult> results = futures.stream()
            .map(CompletableFuture::join)
            .toList();

        executor.shutdown();
        return results;
    }

    /**
     * Get all available blacklists.
     */
    public static String[] getBlacklists() {
        return BLACKLISTS;
    }

    /**
     * Get delisting URLs for common blacklists.
     */
    public static Map<String, String> getDelistingUrls() {
        Map<String, String> urls = new LinkedHashMap<>();
        urls.put("zen.spamhaus.org", "https://www.spamhaus.org/lookup/");
        urls.put("bl.spamcop.net", "https://www.spamcop.net/bl.shtml");
        urls.put("b.barracudacentral.org", "https://www.barracudacentral.org/lookups");
        urls.put("dnsbl.sorbs.net", "http://www.sorbs.net/lookup.shtml");
        return urls;
    }

    private void persistBlacklistEvent(String ip, BlacklistCheckResult result) {
        try {
            if (DatabaseService.getInstance().isInitialized()) {
                IpEventRepository.IpEvent event = new IpEventRepository.IpEvent();
                event.publicIp = ip;
                event.eventType = "BLACKLISTED";
                event.details = "Listed on: " + String.join(", ", result.listedOn);
                event.timestamp = result.checkedAt;
                DatabaseService.getInstance().ipEvents().save(event);
            }
        } catch (Exception e) {
            log.debug("Failed to persist blacklist event: {}", e.getMessage());
        }
    }

    private String reverseIp(String ip) {
        String[] parts = ip.split("\\.");
        return parts[3] + "." + parts[2] + "." + parts[1] + "." + parts[0];
    }
}
