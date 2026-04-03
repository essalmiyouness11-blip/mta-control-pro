package com.agency.mtacontrol.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.function.Consumer;

/**
 * Network health check utilities for verifying connectivity before operations.
 * Used to detect network failures early and pause operations gracefully
 * instead of flooding with connection errors.
 */
public final class NetworkHealthCheck {

    private static final Logger log = LoggerFactory.getLogger(NetworkHealthCheck.class);

    private static final int DEFAULT_TIMEOUT_MS = 5000;
    private static final long POLL_INTERVAL_MS = 5000;

    // Well-known reliable hosts for connectivity testing
    private static final String[] DNS_TEST_HOSTS = {
            "dns.google",          // Google Public DNS
            "one.one.one.one",     // Cloudflare DNS
            "resolver1.opendns.com" // OpenDNS
    };

    private NetworkHealthCheck() {}

    /**
     * Quick internet connectivity test. Tries DNS resolution + socket connection.
     * Returns true if at least one test host is reachable.
     */
    public static boolean isInternetAvailable() {
        for (String host : DNS_TEST_HOSTS) {
            if (isReachable(host, 443, DEFAULT_TIMEOUT_MS)) {
                return true;
            }
        }
        // Fallback: try DNS resolution only
        try {
            InetAddress addr = InetAddress.getByName("dns.google");
            return addr != null && !addr.getHostAddress().isEmpty();
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Test if AWS STS endpoint is reachable for a given region.
     */
    public static boolean isAwsReachable(String region) {
        String host = "sts." + (region != null ? region : "us-east-1") + ".amazonaws.com";
        return isReachable(host, 443, DEFAULT_TIMEOUT_MS);
    }

    /**
     * Test if a specific host:port is reachable within timeout.
     */
    public static boolean isReachable(String host, int port, int timeoutMs) {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), timeoutMs);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Block until network is available or timeout is reached.
     * Polls every 5 seconds and reports status via callback.
     *
     * @param maxWaitMs      Maximum time to wait in ms
     * @param statusCallback Optional callback for status messages (e.g., "Waiting for network... 15s")
     * @return true if network became available, false if timed out
     */
    public static boolean waitForNetwork(long maxWaitMs, Consumer<String> statusCallback) {
        long startTime = System.currentTimeMillis();
        long elapsed = 0;

        while (elapsed < maxWaitMs) {
            if (isInternetAvailable()) {
                if (statusCallback != null) {
                    statusCallback.accept("Network connection restored");
                }
                log.info("Network available after {}ms", elapsed);
                return true;
            }

            long remaining = (maxWaitMs - elapsed) / 1000;
            if (statusCallback != null) {
                statusCallback.accept("Waiting for network... (" + remaining + "s remaining)");
            }

            try {
                Thread.sleep(POLL_INTERVAL_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }

            elapsed = System.currentTimeMillis() - startTime;
        }

        log.warn("Network unavailable after waiting {}ms", maxWaitMs);
        return false;
    }

    /**
     * Check both internet and AWS connectivity.
     * Returns a status string describing the result.
     */
    public static String getConnectivityStatus(String awsRegion) {
        boolean internet = isInternetAvailable();
        if (!internet) {
            return "No internet connection";
        }
        boolean aws = isAwsReachable(awsRegion);
        if (!aws) {
            return "Internet OK but AWS unreachable (region: " + awsRegion + ")";
        }
        return "Connected";
    }
}
