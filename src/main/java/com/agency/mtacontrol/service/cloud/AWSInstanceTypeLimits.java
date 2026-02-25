package com.agency.mtacontrol.service.cloud;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * AWS EC2 Instance Type Limits - IP addresses per network interface.
 *
 * Based on AWS documentation:
 * https://docs.aws.amazon.com/AWSEC2/latest/UserGuide/using-eni.html#AvailableIpPerENI
 *
 * Each instance type has a maximum number of:
 * - Network interfaces (ENIs)
 * - Private IPv4 addresses per network interface
 * - Public IPv4 addresses per network interface (same as private)
 */
public class AWSInstanceTypeLimits {

    private static final Map<String, InstanceLimits> LIMITS_CACHE = new ConcurrentHashMap<>();

    /**
     * Instance limits container.
     */
    public static class InstanceLimits {
        private final int maxNetworkInterfaces;
        private final int ipv4PerInterface;

        public InstanceLimits(int maxNetworkInterfaces, int ipv4PerInterface) {
            this.maxNetworkInterfaces = maxNetworkInterfaces;
            this.ipv4PerInterface = ipv4PerInterface;
        }

        public int getMaxNetworkInterfaces() {
            return maxNetworkInterfaces;
        }

        public int getIpv4PerInterface() {
            return ipv4PerInterface;
        }

        /**
         * Get maximum secondary private IPs (total - 1 for primary).
         */
        public int getMaxSecondaryPrivateIps() {
            return ipv4PerInterface - 1;
        }

        /**
         * Get total possible private IPs across all interfaces.
         */
        public int getTotalMaxPrivateIps() {
            return maxNetworkInterfaces * ipv4PerInterface;
        }

        /**
         * Get total possible secondary IPs (excluding primary on each interface).
         */
        public int getTotalMaxSecondaryIps() {
            return maxNetworkInterfaces * (ipv4PerInterface - 1);
        }
    }

    // Static initialization of known instance type limits
    static {
        // Micro instances
        addLimits("t2.micro", 2, 2);
        addLimits("t2.small", 3, 4);
        addLimits("t2.medium", 3, 6);
        addLimits("t2.large", 3, 12);
        addLimits("t2.xlarge", 3, 15);
        addLimits("t2.2xlarge", 3, 15);

        // T3 instances
        addLimits("t3.micro", 2, 2);
        addLimits("t3.small", 3, 4);
        addLimits("t3.medium", 3, 6);
        addLimits("t3.large", 3, 12);
        addLimits("t3.xlarge", 4, 15);
        addLimits("t3.2xlarge", 4, 15);

        // T3a instances
        addLimits("t3a.micro", 2, 2);
        addLimits("t3a.small", 2, 4);
        addLimits("t3a.medium", 3, 6);
        addLimits("t3a.large", 3, 12);
        addLimits("t3a.xlarge", 4, 15);
        addLimits("t3a.2xlarge", 4, 15);

        // M5 instances
        addLimits("m5.large", 3, 10);
        addLimits("m5.xlarge", 4, 15);
        addLimits("m5.2xlarge", 4, 15);
        addLimits("m5.4xlarge", 8, 30);
        addLimits("m5.8xlarge", 8, 30);
        addLimits("m5.12xlarge", 8, 30);
        addLimits("m5.16xlarge", 15, 50);
        addLimits("m5.24xlarge", 15, 50);

        // M6i instances
        addLimits("m6i.large", 3, 10);
        addLimits("m6i.xlarge", 4, 15);
        addLimits("m6i.2xlarge", 4, 15);
        addLimits("m6i.4xlarge", 8, 30);
        addLimits("m6i.8xlarge", 8, 30);
        addLimits("m6i.12xlarge", 8, 30);
        addLimits("m6i.16xlarge", 15, 50);
        addLimits("m6i.24xlarge", 15, 50);
        addLimits("m6i.32xlarge", 15, 50);

        // C5 instances
        addLimits("c5.large", 3, 10);
        addLimits("c5.xlarge", 4, 15);
        addLimits("c5.2xlarge", 4, 15);
        addLimits("c5.4xlarge", 8, 30);
        addLimits("c5.9xlarge", 8, 30);
        addLimits("c5.12xlarge", 8, 30);
        addLimits("c5.18xlarge", 15, 50);
        addLimits("c5.24xlarge", 15, 50);

        // C6i instances
        addLimits("c6i.large", 3, 10);
        addLimits("c6i.xlarge", 4, 15);
        addLimits("c6i.2xlarge", 4, 15);
        addLimits("c6i.4xlarge", 8, 30);
        addLimits("c6i.8xlarge", 8, 30);
        addLimits("c6i.12xlarge", 8, 30);
        addLimits("c6i.16xlarge", 15, 50);
        addLimits("c6i.24xlarge", 15, 50);
        addLimits("c6i.32xlarge", 15, 50);

        // R5 instances (memory optimized)
        addLimits("r5.large", 3, 10);
        addLimits("r5.xlarge", 4, 15);
        addLimits("r5.2xlarge", 4, 15);
        addLimits("r5.4xlarge", 8, 30);
        addLimits("r5.8xlarge", 8, 30);
        addLimits("r5.12xlarge", 8, 30);
        addLimits("r5.16xlarge", 15, 50);
        addLimits("r5.24xlarge", 15, 50);

        // R6i instances
        addLimits("r6i.large", 3, 10);
        addLimits("r6i.xlarge", 4, 15);
        addLimits("r6i.2xlarge", 4, 15);
        addLimits("r6i.4xlarge", 8, 30);
        addLimits("r6i.8xlarge", 8, 30);
        addLimits("r6i.12xlarge", 8, 30);
        addLimits("r6i.16xlarge", 15, 50);
        addLimits("r6i.24xlarge", 15, 50);
        addLimits("r6i.32xlarge", 15, 50);

        // I3 instances (storage optimized)
        addLimits("i3.large", 3, 10);
        addLimits("i3.xlarge", 4, 15);
        addLimits("i3.2xlarge", 4, 15);
        addLimits("i3.4xlarge", 8, 30);
        addLimits("i3.8xlarge", 8, 30);
        addLimits("i3.16xlarge", 15, 50);

        // Default fallbacks by size
        addLimits("default.nano", 2, 2);
        addLimits("default.micro", 2, 2);
        addLimits("default.small", 3, 4);
        addLimits("default.medium", 3, 6);
        addLimits("default.large", 3, 10);
        addLimits("default.xlarge", 4, 15);
        addLimits("default.2xlarge", 4, 15);
        addLimits("default.4xlarge", 8, 30);
        addLimits("default.8xlarge", 8, 30);
        addLimits("default.12xlarge", 8, 30);
        addLimits("default.16xlarge", 15, 50);
        addLimits("default.24xlarge", 15, 50);
    }

    private static void addLimits(String instanceType, int maxENIs, int ipv4PerENI) {
        LIMITS_CACHE.put(instanceType.toLowerCase(), new InstanceLimits(maxENIs, ipv4PerENI));
    }

    /**
     * Get limits for a specific instance type.
     *
     * @param instanceType EC2 instance type (e.g., "t2.medium")
     * @return Instance limits, or default limits based on size if type not found
     */
    public static InstanceLimits getLimits(String instanceType) {
        if (instanceType == null || instanceType.isEmpty()) {
            return new InstanceLimits(2, 4); // Conservative default
        }

        String type = instanceType.toLowerCase().trim();

        // First, try exact match
        InstanceLimits limits = LIMITS_CACHE.get(type);
        if (limits != null) {
            return limits;
        }

        // Try default by size
        String size = extractSize(type);
        if (size != null) {
            limits = LIMITS_CACHE.get("default." + size);
            if (limits != null) {
                return limits;
            }
        }

        // Ultimate fallback
        return new InstanceLimits(3, 10);
    }

    /**
     * Get maximum secondary private IPs for an instance type.
     *
     * @param instanceType EC2 instance type
     * @return Maximum number of secondary private IPs per interface
     */
    public static int getMaxSecondaryPrivateIps(String instanceType) {
        return getLimits(instanceType).getMaxSecondaryPrivateIps();
    }

    /**
     * Get total maximum private IPs for an instance type (all interfaces).
     *
     * @param instanceType EC2 instance type
     * @return Total maximum private IPs
     */
    public static int getTotalMaxPrivateIps(String instanceType) {
        return getLimits(instanceType).getTotalMaxPrivateIps();
    }

    /**
     * Get IPs per interface for an instance type.
     *
     * @param instanceType EC2 instance type
     * @return IPs per interface
     */
    public static int getIpsPerInterface(String instanceType) {
        return getLimits(instanceType).getIpv4PerInterface();
    }

    /**
     * Calculate how many more secondary IPs can be added.
     *
     * @param instanceType EC2 instance type
     * @param currentSecondaryIpCount Current number of secondary IPs
     * @return Number of additional IPs that can be added
     */
    public static int getAvailableSlots(String instanceType, int currentSecondaryIpCount) {
        int max = getMaxSecondaryPrivateIps(instanceType);
        return Math.max(0, max - currentSecondaryIpCount);
    }

    /**
     * Check if more secondary IPs can be added.
     *
     * @param instanceType EC2 instance type
     * @param currentSecondaryIpCount Current number of secondary IPs
     * @return true if more IPs can be added
     */
    public static boolean canAddMoreIps(String instanceType, int currentSecondaryIpCount) {
        return getAvailableSlots(instanceType, currentSecondaryIpCount) > 0;
    }

    /**
     * Get a human-readable summary of limits.
     *
     * @param instanceType EC2 instance type
     * @return Summary string
     */
    public static String getLimitsSummary(String instanceType) {
        InstanceLimits limits = getLimits(instanceType);
        return String.format("%d ENIs, %d IPs/ENI, %d max secondary IPs",
                limits.getMaxNetworkInterfaces(),
                limits.getIpv4PerInterface(),
                limits.getMaxSecondaryPrivateIps());
    }

    private static String extractSize(String instanceType) {
        // Extract size from instance type (e.g., "m5.large" -> "large")
        int dotIndex = instanceType.lastIndexOf('.');
        if (dotIndex > 0 && dotIndex < instanceType.length() - 1) {
            return instanceType.substring(dotIndex + 1);
        }
        return null;
    }

    /**
     * Check if an instance type is known in the cache.
     */
    public static boolean isKnownInstanceType(String instanceType) {
        return instanceType != null && LIMITS_CACHE.containsKey(instanceType.toLowerCase());
    }
}
