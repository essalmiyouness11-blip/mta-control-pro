package com.agency.mtacontrol.service.cloud;

import com.agency.mtacontrol.model.IpAllocation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.services.ec2.Ec2Client;
import software.amazon.awssdk.services.ec2.model.*;

import java.util.*;
import java.util.concurrent.*;

/**
 * AWS Network Service - Manages Elastic IPs and network interfaces.
 * Implements UC-102 (Secondary IP Allocation) and UC-103 (RDNS Configuration).
 */
public class AWSNetworkService {

    private static final Logger log = LoggerFactory.getLogger(AWSNetworkService.class);

    private final AWSClientFactory clientFactory;

    // Ban list for anti-stickiness (recently released IPs)
    private final Set<String> bannedIps = ConcurrentHashMap.newKeySet();

    public AWSNetworkService(AWSClientFactory clientFactory) {
        this.clientFactory = clientFactory;
    }

    // ===== Elastic IP Operations =====

    /**
     * Allocates a new Elastic IP.
     */
    public IpAllocation allocateElasticIp() {
        try (Ec2Client ec2 = clientFactory.createEc2Client()) {
            AllocateAddressResponse response = ec2.allocateAddress(
                    AllocateAddressRequest.builder()
                            .domain(DomainType.VPC)
                            .build()
            );

            IpAllocation alloc = new IpAllocation();
            alloc.setAllocationId(response.allocationId());
            alloc.setPublicIp(response.publicIp());

            log.info("Allocated Elastic IP: {} ({})", response.publicIp(), response.allocationId());
            return alloc;

        } catch (Exception e) {
            log.error("Failed to allocate Elastic IP", e);
            throw new RuntimeException("Allocate failed: " + getFriendlyErrorMessage(e), e);
        }
    }

    /**
     * Allocates a new Elastic IP with anti-stickiness check.
     * Retries if the IP is in the ban list.
     */
    public IpAllocation allocateElasticIpWithAntiStickiness(int maxRetries) {
        for (int i = 0; i < maxRetries; i++) {
            IpAllocation alloc = allocateElasticIp();

            if (!bannedIps.contains(alloc.getPublicIp())) {
                return alloc;
            }

            log.warn("Got banned IP {}, releasing and retrying ({}/{})",
                    alloc.getPublicIp(), i + 1, maxRetries);
            releaseElasticIp(alloc.getAllocationId());
        }

        throw new RuntimeException("Failed to allocate non-banned IP after " + maxRetries + " retries");
    }

    /**
     * Releases an Elastic IP.
     *
     * <p>If AWS rejects with "has a PTR record set" we transparently clear the
     * AWS-managed reverse DNS via {@code ResetAddressAttribute} and retry once
     * after a short delay. This matters for the IP renewal flow, which
     * releases old IPs that still carry the previous PTR — without this,
     * every renewal would surface a 400 error per old IP and leave them
     * dangling in the account.
     */
    public void releaseElasticIp(String allocationId) {
        try (Ec2Client ec2 = clientFactory.createEc2Client()) {
            try {
                ec2.releaseAddress(
                        ReleaseAddressRequest.builder()
                                .allocationId(allocationId)
                                .build()
                );
                log.info("Released Elastic IP: {}", allocationId);
                return;
            } catch (Ec2Exception e) {
                String msg = e.awsErrorDetails() != null
                        ? e.awsErrorDetails().errorMessage() : (e.getMessage() == null ? "" : e.getMessage());
                if (msg == null || !msg.contains("PTR record")) {
                    throw e;
                }
                log.warn("Release blocked by PTR record for {} — clearing PTR and retrying", allocationId);
                try {
                    ec2.resetAddressAttribute(ResetAddressAttributeRequest.builder()
                            .allocationId(allocationId)
                            .attribute(AddressAttributeName.DOMAIN_NAME)
                            .build());
                } catch (Exception resetEx) {
                    log.warn("PTR reset failed for {} (may be externally managed): {}",
                            allocationId, resetEx.getMessage());
                    throw e;
                }
                // AWS PTR clearance is eventually consistent and is often slower
                // than naive intuition — empirically 30–120s during renewals.
                // Retry the release with backoff: 10s → 20s → 40s → 60s (≈130s
                // total). Anything still blocked after that is almost certainly
                // an externally-managed PTR (Route53/DeSec/etc.) that must be
                // cleared at the DNS provider, so we surface the AWS error
                // unchanged.
                int[] backoffSec = { 10, 20, 40, 60 };
                Ec2Exception last = e;
                for (int i = 0; i < backoffSec.length; i++) {
                    try { Thread.sleep(backoffSec[i] * 1000L); } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        throw new RuntimeException("Interrupted while waiting for PTR clear on " + allocationId);
                    }
                    try {
                        ec2.releaseAddress(ReleaseAddressRequest.builder()
                                .allocationId(allocationId).build());
                        log.info("Released Elastic IP after PTR clear: {} (attempt {}/{})",
                                allocationId, i + 1, backoffSec.length);
                        return;
                    } catch (Ec2Exception retryEx) {
                        String rmsg = retryEx.awsErrorDetails() != null
                                ? retryEx.awsErrorDetails().errorMessage()
                                : (retryEx.getMessage() == null ? "" : retryEx.getMessage());
                        if (rmsg == null || !rmsg.contains("PTR record")) {
                            throw retryEx; // different error — bail
                        }
                        last = retryEx;
                        log.debug("PTR still set for {} after {}s — retrying", allocationId, backoffSec[i]);
                    }
                }
                throw last;
            }
        } catch (Exception e) {
            log.error("Failed to release Elastic IP: {}", allocationId, e);
            throw new RuntimeException("Release failed: " + getFriendlyErrorMessage(e), e);
        }
    }

    /**
     * Associates an Elastic IP with a private IP on a network interface.
     */
    public String associateElasticIp(String allocationId, String networkInterfaceId, String privateIp) {
        try (Ec2Client ec2 = clientFactory.createEc2Client()) {
            AssociateAddressResponse response = ec2.associateAddress(
                    AssociateAddressRequest.builder()
                            .allocationId(allocationId)
                            .networkInterfaceId(networkInterfaceId)
                            .privateIpAddress(privateIp)
                            .allowReassociation(true)
                            .build()
            );

            log.info("Associated {} with {} on {}", allocationId, privateIp, networkInterfaceId);
            return response.associationId();

        } catch (Exception e) {
            log.error("Failed to associate IP {} with {}", allocationId, privateIp, e);
            throw new RuntimeException("Associate failed: " + getFriendlyErrorMessage(e), e);
        }
    }

    /**
     * Disassociates an Elastic IP.
     */
    public void disassociateElasticIp(String associationId) {
        try (Ec2Client ec2 = clientFactory.createEc2Client()) {
            ec2.disassociateAddress(
                    DisassociateAddressRequest.builder()
                            .associationId(associationId)
                            .build()
            );
            log.info("Disassociated IP: {}", associationId);

        } catch (Exception e) {
            log.error("Failed to disassociate IP: {}", associationId, e);
            throw new RuntimeException("Disassociate failed: " + getFriendlyErrorMessage(e), e);
        }
    }

    // ===== Reverse DNS (PTR) Operations =====

    /**
     * Sets the reverse DNS (PTR) record for an Elastic IP.
     * Implements UC-103.
     */
    public void setReverseDns(String allocationId, String domainName) {
        try (Ec2Client ec2 = clientFactory.createEc2Client()) {
            ec2.modifyAddressAttribute(
                    ModifyAddressAttributeRequest.builder()
                            .allocationId(allocationId)
                            .domainName(domainName)
                            .build()
            );
            log.info("Set rDNS for {}: {}", allocationId, domainName);

        } catch (Exception e) {
            log.error("Failed to set rDNS for {}: {}", allocationId, domainName, e);
            String errorDetail = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
            throw new RuntimeException("rDNS failed for " + domainName + ": " + errorDetail, e);
        }
    }

    /**
     * Sets reverse DNS with exponential backoff retry.
     * @param allocationId  AWS allocation ID
     * @param domainName    FQDN for PTR record
     * @param maxRetries    Max retry attempts (0 = single attempt, no retry)
     */
    public void setReverseDnsWithRetry(String allocationId, String domainName, int maxRetries) {
        int attempt = 0;
        long delayMs = 2000;
        while (true) {
            try {
                setReverseDns(allocationId, domainName);
                return;
            } catch (Exception e) {
                attempt++;
                if (attempt > maxRetries) {
                    throw e;
                }
                log.warn("setReverseDns attempt {}/{} failed for {}: {} — retrying in {}ms",
                        attempt, maxRetries, allocationId, e.getMessage(), delayMs);
                try {
                    Thread.sleep(delayMs);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw new RuntimeException("Interrupted during retry", ie);
                }
                delayMs = Math.min(delayMs * 2, 30000);
            }
        }
    }

    /**
     * Resets (removes) the reverse DNS record for an Elastic IP.
     */
    public void resetReverseDns(String allocationId) {
        try (Ec2Client ec2 = clientFactory.createEc2Client()) {
            ec2.resetAddressAttribute(
                    ResetAddressAttributeRequest.builder()
                            .allocationId(allocationId)
                            .attribute(AddressAttributeName.DOMAIN_NAME)
                            .build()
            );
            log.info("Reset rDNS for {}", allocationId);

        } catch (Exception e) {
            log.error("Failed to reset rDNS for {}", allocationId, e);
            throw new RuntimeException("PTR reset failed: " + getFriendlyErrorMessage(e), e);
        }
    }

    /**
     * Gets the current reverse DNS status for an Elastic IP.
     */
    public Optional<String> getReverseDns(String allocationId) {
        try (Ec2Client ec2 = clientFactory.createEc2Client()) {
            DescribeAddressesAttributeResponse response = ec2.describeAddressesAttribute(
                    DescribeAddressesAttributeRequest.builder()
                            .allocationIds(allocationId)
                            .attribute(AddressAttributeName.DOMAIN_NAME)
                            .build()
            );

            return response.addresses().stream()
                    .findFirst()
                    .map(AddressAttribute::ptrRecord);

        } catch (Exception e) {
            log.error("Failed to get rDNS for {}", allocationId, e);
            return Optional.empty();
        }
    }

    /**
     * Batch-checks the reverse DNS (PTR) status for multiple Elastic IPs.
     * Returns a map of allocationId -> Optional PTR record value (empty if no PTR).
     */
    public Map<String, Optional<String>> batchGetReverseDns(List<String> allocationIds) {
        Map<String, Optional<String>> result = new HashMap<>();
        try (Ec2Client ec2 = clientFactory.createEc2Client()) {
            for (int i = 0; i < allocationIds.size(); i += 20) {
                List<String> batch = allocationIds.subList(i, Math.min(i + 20, allocationIds.size()));
                try {
                    DescribeAddressesAttributeResponse response = ec2.describeAddressesAttribute(
                            DescribeAddressesAttributeRequest.builder()
                                    .allocationIds(batch)
                                    .attribute(AddressAttributeName.DOMAIN_NAME)
                                    .build()
                    );
                    for (AddressAttribute attr : response.addresses()) {
                        result.put(attr.allocationId(),
                                Optional.ofNullable(attr.ptrRecord()).filter(s -> !s.isEmpty()));
                    }
                } catch (Exception e) {
                    log.debug("Batch PTR check failed for batch: {}", e.getMessage());
                    for (String allocId : batch) {
                        result.putIfAbsent(allocId, Optional.empty());
                    }
                }
            }
        } catch (Exception e) {
            log.error("Failed to batch check PTR status", e);
            for (String allocId : allocationIds) {
                result.putIfAbsent(allocId, Optional.empty());
            }
        }
        return result;
    }

    // ===== Network Interface Operations =====

    /**
     * Assigns secondary private IPs to a network interface.
     */
    public List<String> assignSecondaryPrivateIps(String networkInterfaceId, int count) {
        try (Ec2Client ec2 = clientFactory.createEc2Client()) {
            AssignPrivateIpAddressesResponse response = ec2.assignPrivateIpAddresses(
                    AssignPrivateIpAddressesRequest.builder()
                            .networkInterfaceId(networkInterfaceId)
                            .secondaryPrivateIpAddressCount(count)
                            .build()
            );

            List<String> assignedIps = response.assignedPrivateIpAddresses().stream()
                    .map(AssignedPrivateIpAddress::privateIpAddress)
                    .toList();

            log.info("Assigned {} secondary IPs to {}: {}", count, networkInterfaceId, assignedIps);
            return assignedIps;

        } catch (Exception e) {
            log.error("Failed to assign secondary IPs to {}", networkInterfaceId, e);
            throw new RuntimeException("Secondary IP assignment failed: " + getFriendlyErrorMessage(e), e);
        }
    }

    /**
     * Unassigns secondary private IPs from a network interface.
     */
    public void unassignSecondaryPrivateIps(String networkInterfaceId, List<String> privateIps) {
        try (Ec2Client ec2 = clientFactory.createEc2Client()) {
            ec2.unassignPrivateIpAddresses(
                    UnassignPrivateIpAddressesRequest.builder()
                            .networkInterfaceId(networkInterfaceId)
                            .privateIpAddresses(privateIps)
                            .build()
            );
            log.info("Unassigned {} IPs from {}", privateIps.size(), networkInterfaceId);

        } catch (Exception e) {
            log.error("Failed to unassign IPs from {}", networkInterfaceId, e);
            throw new RuntimeException("Secondary IP unassignment failed: " + getFriendlyErrorMessage(e), e);
        }
    }

    // ===== Ban List Management =====

    /**
     * Adds IPs to the ban list (anti-stickiness).
     */
    public void addToBanList(Collection<String> ips) {
        bannedIps.addAll(ips);
        log.debug("Added {} IPs to ban list, total: {}", ips.size(), bannedIps.size());
    }

    /**
     * Clears the ban list.
     */
    public void clearBanList() {
        bannedIps.clear();
        log.debug("Cleared ban list");
    }

    /**
     * Checks if an IP is banned.
     */
    public boolean isBanned(String ip) {
        return bannedIps.contains(ip);
    }

    // ===== Bulk Operations =====

    /**
     * Releases all Elastic IPs associated with an instance (except primary).
     * Returns list of released IPs for ban list.
     */
    public List<String> releaseSecondaryIps(String instanceId, String primaryPrivateIp) {
        List<String> releasedIps = new ArrayList<>();

        try (Ec2Client ec2 = clientFactory.createEc2Client()) {
            // Get all addresses associated with the instance
            DescribeAddressesResponse response = ec2.describeAddresses(
                    DescribeAddressesRequest.builder()
                            .filters(Filter.builder()
                                    .name("instance-id")
                                    .values(instanceId)
                                    .build())
                            .build()
            );

            for (Address address : response.addresses()) {
                // Skip primary IP
                if (primaryPrivateIp != null && primaryPrivateIp.equals(address.privateIpAddress())) {
                    log.debug("Skipping primary IP: {}", address.publicIp());
                    continue;
                }

                try {
                    // Disassociate
                    if (address.associationId() != null) {
                        disassociateElasticIp(address.associationId());
                    }

                    // Release
                    releaseElasticIp(address.allocationId());

                    releasedIps.add(address.publicIp());

                } catch (Exception e) {
                    log.warn("Failed to release IP {}: {}", address.publicIp(), e.getMessage());
                }
            }

            // Add to ban list
            addToBanList(releasedIps);

            log.info("Released {} secondary IPs from instance {}", releasedIps.size(), instanceId);
            return releasedIps;

        } catch (Exception e) {
            log.error("Failed to release secondary IPs for instance {}", instanceId, e);
            throw new RuntimeException("Bulk IP release failed: " + getFriendlyErrorMessage(e), e);
        }
    }

    /**
     * Allocates and associates multiple Elastic IPs to an instance.
     * Uses Virtual Threads for parallel execution.
     *
     * @param networkInterfaceId Network interface to attach IPs to
     * @param privateIps         List of private IPs to associate with new Elastic IPs
     * @param maxRetries         Max retries for anti-stickiness
     * @return List of allocated IPs
     */
    public List<IpAllocation> allocateAndAssociateIps(String networkInterfaceId,
                                                       List<String> privateIps,
                                                       int maxRetries) {
        List<IpAllocation> allocations = Collections.synchronizedList(new ArrayList<>());
        List<CompletableFuture<Void>> futures = new ArrayList<>();

        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (String privateIp : privateIps) {
                CompletableFuture<Void> future = CompletableFuture.runAsync(() -> {
                    try {
                        // Allocate with anti-stickiness
                        IpAllocation alloc = allocateElasticIpWithAntiStickiness(maxRetries);

                        // Associate
                        String assocId = associateElasticIp(
                                alloc.getAllocationId(),
                                networkInterfaceId,
                                privateIp
                        );

                        alloc.setAssociationId(assocId);
                        alloc.setPrivateIp(privateIp);
                        alloc.setNetworkInterfaceId(networkInterfaceId);

                        allocations.add(alloc);

                    } catch (Exception e) {
                        log.error("Failed to allocate/associate IP for {}: {}", privateIp, e.getMessage());
                    }
                }, executor);

                futures.add(future);
            }

            // Wait for all to complete
            CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).join();
        }

        log.info("Allocated and associated {} IPs to {}", allocations.size(), networkInterfaceId);
        return allocations;
    }

    // ===== Error Classification =====

    /**
     * Determines if an AWS EC2 exception is retryable (transient) or permanent.
     * Retryable errors: throttling, rate limits, transient server errors.
     * Permanent errors: invalid parameters, authorization failures.
     */
    public static boolean isRetryableError(Exception e) {
        // Walk the full cause chain — errors are often wrapped in RuntimeException
        Throwable current = e;
        while (current != null) {
            if (current instanceof software.amazon.awssdk.core.exception.SdkClientException) {
                return true; // Network/connection errors
            }
            if (current instanceof Ec2Exception ec2Ex) {
                String errorCode = ec2Ex.awsErrorDetails() != null ? ec2Ex.awsErrorDetails().errorCode() : "";
                return switch (errorCode) {
                    case "RequestLimitExceeded", "Throttling", "ThrottlingException",
                         "InternalError", "InternalFailure", "ServiceUnavailable",
                         "Unavailable", "RequestTimeout", "EC2ThrottledException" -> true;
                    default -> false;
                };
            }
            if (current instanceof java.net.SocketException ||
                current instanceof java.net.UnknownHostException ||
                current instanceof java.net.SocketTimeoutException ||
                current instanceof java.net.ConnectException ||
                current instanceof javax.net.ssl.SSLException) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    /**
     * Get a user-friendly error message for AWS exceptions.
     */
    public static String getFriendlyErrorMessage(Exception e) {
        if (e instanceof Ec2Exception ec2Ex) {
            String code = ec2Ex.awsErrorDetails() != null ? ec2Ex.awsErrorDetails().errorCode() : "Unknown";
            String msg = ec2Ex.awsErrorDetails() != null ? ec2Ex.awsErrorDetails().errorMessage() : e.getMessage();
            return switch (code) {
                case "RequestLimitExceeded", "Throttling" -> "AWS rate limit reached — will retry automatically";
                case "UnauthorizedOperation" -> "Permission denied — check IAM policy";
                case "InvalidParameterValue" -> "Invalid parameter: " + msg;
                case "AddressLimitExceeded" -> "Elastic IP limit reached for this account";
                case "InvalidAddress.NotFound" -> "IP address not found (already released?)";
                case "InvalidAssociationID.NotFound" -> "Association not found (already disassociated?)";
                case "InvalidAllocationID.NotFound" -> "Allocation not found (already released?)";
                case "AuthFailure" -> "AWS authentication failed — check credentials";
                case "InvalidAddress.Locked" -> "IP address is locked — cannot modify";
                case "InsufficientFreeAddressesInSubnet" -> "No free addresses in subnet";
                case "InternalError", "ServiceUnavailable" -> "AWS service temporarily unavailable";
                default -> code + ": " + msg;
            };
        }
        // Walk cause chain for network exceptions
        Throwable cause = e;
        while (cause != null) {
            if (cause instanceof java.net.UnknownHostException) {
                return "DNS resolution failed — check internet connection";
            }
            if (cause instanceof java.net.SocketTimeoutException) {
                return "Connection timed out — check network";
            }
            if (cause instanceof java.net.SocketException) {
                return "Network connection lost";
            }
            if (cause instanceof java.net.ConnectException) {
                return "Cannot connect to AWS — check internet";
            }
            if (cause instanceof javax.net.ssl.SSLException) {
                return "SSL/TLS error — check network or proxy";
            }
            if (cause instanceof java.util.concurrent.CancellationException
                    || cause instanceof InterruptedException) {
                return "Cancelled";
            }
            if (cause instanceof java.util.concurrent.TimeoutException) {
                return "AWS call timed out";
            }
            cause = cause.getCause();
        }
        // Last resort: return the message, but strip "software.amazon.awssdk" noise
        // and the unhelpful Future/Task toString forms that leak internals into
        // the toast (e.g. "Task java.util.concurrent.ScheduledThreadPoolExecutor$
        // ScheduledFutureTask@...[Not completed, task = ...]").
        String msg = e.getMessage();
        if (msg != null) {
            // Detect Future/Task toString leaks and replace with something readable.
            if (msg.startsWith("Task ") && msg.contains("ScheduledFutureTask")) {
                return "AWS call was cancelled or timed out";
            }
            if (msg.contains("java.util.concurrent.") && msg.contains("@")) {
                return "AWS call was cancelled or timed out";
            }
            if (msg.length() > 200) msg = msg.substring(0, 200) + "...";
        }
        return msg != null ? msg : "Unknown error";
    }
}
