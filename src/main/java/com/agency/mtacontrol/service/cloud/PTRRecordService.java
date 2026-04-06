package com.agency.mtacontrol.service.cloud;

import com.agency.mtacontrol.service.cloud.common.OperationResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.services.ec2.Ec2Client;
import software.amazon.awssdk.services.ec2.model.*;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

/**
 * Service for PTR/RDNS record operations.
 * Supports parallel processing for bulk operations with smart verification.
 */
public class PTRRecordService {

    private static final Logger log = LoggerFactory.getLogger(PTRRecordService.class);

    // Parallel processing configuration
    private static final int MAX_CONCURRENT_OPERATIONS = 5; // Process 5 operations concurrently
    private static final long OPERATION_DELAY_MS = 200; // 200ms between operations (5 req/sec, under AWS 20/sec limit)

    private final AWSClientFactory clientFactory;

    public PTRRecordService(AWSClientFactory clientFactory) {
        this.clientFactory = clientFactory;
    }

    /**
     * Resets (removes) PTR records for Elastic IPs.
     * Sequential processing for small batches.
     *
     * @param allocationIds List of allocation IDs to reset PTR for
     * @return Result containing success status
     */
    public OperationResult resetPtrRecords(List<String> allocationIds) {
        if (allocationIds == null || allocationIds.isEmpty()) {
            return OperationResult.failure("No allocation IDs specified");
        }

        StringBuilder details = new StringBuilder();
        int successCount = 0;
        int failCount = 0;

        try { Ec2Client ec2 = clientFactory.createEc2Client();
            for (String allocationId : allocationIds) {
                try {
                    ResetAddressAttributeRequest request = ResetAddressAttributeRequest.builder()
                            .allocationId(allocationId)
                            .attribute(AddressAttributeName.DOMAIN_NAME)
                            .build();

                    ec2.resetAddressAttribute(request);
                    details.append("✓ Reset PTR for ").append(allocationId).append("\n");
                    successCount++;
                    log.info("Reset PTR for allocation: {}", allocationId);

                } catch (Ec2Exception e) {
                    details.append("✗ ").append(allocationId).append(": ").append(e.awsErrorDetails().errorMessage()).append("\n");
                    failCount++;
                    log.error("Failed to reset PTR for {}: {}", allocationId, e.getMessage());
                }
            }

            if (failCount == 0) {
                return OperationResult.success("Reset " + successCount + " PTR record(s)", details.toString());
            } else if (successCount == 0) {
                return OperationResult.failure("Failed to reset all PTR records\n" + details);
            } else {
                return OperationResult.partial("Reset " + successCount + ", failed " + failCount, details.toString());
            }

        } catch (Exception e) {
            log.error("Unexpected error resetting PTR records", e);
            return OperationResult.failure("Unexpected error: " + e.getMessage());
        }
    }

    /**
     * Resets PTR records in parallel for faster processing.
     * Automatically uses parallel processing for 5+ IPs.
     *
     * @param allocationIds List of allocation IDs to reset PTR for
     * @param progressCallback Optional callback for progress updates
     * @return Result containing success status
     */
    public OperationResult resetPtrRecordsParallel(List<String> allocationIds, ProgressCallback progressCallback) {
        if (allocationIds == null || allocationIds.isEmpty()) {
            return OperationResult.failure("No allocation IDs specified");
        }

        // For small batches, use sequential method
        if (allocationIds.size() < 5) {
            return resetPtrRecords(allocationIds);
        }

        AtomicInteger successCount = new AtomicInteger(0);
        AtomicInteger failCount = new AtomicInteger(0);
        List<String> errors = new CopyOnWriteArrayList<>();
        List<String> successMessages = new CopyOnWriteArrayList<>();

        ExecutorService executor = Executors.newFixedThreadPool(MAX_CONCURRENT_OPERATIONS);
        List<Future<?>> futures = new ArrayList<>();

        try { Ec2Client ec2 = clientFactory.createEc2Client();
            for (String allocationId : allocationIds) {
                Future<?> future = executor.submit(() -> {
                    try {
                        Thread.sleep(OPERATION_DELAY_MS); // Rate limiting

                        ResetAddressAttributeRequest request = ResetAddressAttributeRequest.builder()
                                .allocationId(allocationId)
                                .attribute(AddressAttributeName.DOMAIN_NAME)
                                .build();

                        ec2.resetAddressAttribute(request);
                        successCount.incrementAndGet();
                        successMessages.add("✓ Reset PTR for " + allocationId);
                        log.info("Reset PTR for allocation: {}", allocationId);

                        if (progressCallback != null) {
                            int total = successCount.get() + failCount.get();
                            progressCallback.onProgress("Resetting PTR records...", total, allocationIds.size());
                        }

                    } catch (Ec2Exception e) {
                        failCount.incrementAndGet();
                        String error = "✗ " + allocationId + ": " + e.awsErrorDetails().errorMessage();
                        errors.add(error);
                        log.error("Failed to reset PTR for {}: {}", allocationId, e.getMessage());

                        // Retry with exponential backoff if rate limited
                        if (e.awsErrorDetails().errorCode().equals("RequestLimitExceeded")) {
                            try {
                                Thread.sleep(2000);
                                ResetAddressAttributeRequest request = ResetAddressAttributeRequest.builder()
                                        .allocationId(allocationId)
                                        .attribute(AddressAttributeName.DOMAIN_NAME)
                                        .build();
                                ec2.resetAddressAttribute(request);
                                successCount.incrementAndGet();
                                failCount.decrementAndGet();
                                successMessages.add("✓ Reset PTR for " + allocationId + " (retry)");
                            } catch (Exception retryEx) {
                                log.error("Retry failed for {}", allocationId, retryEx);
                            }
                        }

                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        errors.add("Operation interrupted for " + allocationId);
                    } catch (Exception e) {
                        failCount.incrementAndGet();
                        errors.add("✗ " + allocationId + ": " + e.getMessage());
                        log.error("Unexpected error resetting PTR for {}", allocationId, e);
                    }
                });

                futures.add(future);
            }

            // Wait for all operations to complete
            for (Future<?> future : futures) {
                try {
                    future.get(30, TimeUnit.SECONDS);
                } catch (TimeoutException e) {
                    future.cancel(true);
                    errors.add("PTR reset timed out after 30s — record may still be pending in AWS.");
                    log.error("PTR reset timed out after 30s. Future cancelled. Record state may be inconsistent.", e);
                } catch (Exception e) {
                    errors.add("Operation failed: " + e.getMessage());
                    log.error("Error waiting for PTR reset operation", e);
                }
            }

        } catch (Exception e) {
            log.error("Fatal error in parallel PTR reset", e);
            return OperationResult.failure("Fatal error: " + e.getMessage());
        } finally {
            executor.shutdown();
            try {
                if (!executor.awaitTermination(10, TimeUnit.SECONDS)) {
                    executor.shutdownNow();
                }
            } catch (InterruptedException e) {
                executor.shutdownNow();
                Thread.currentThread().interrupt();
            }
        }

        // Build result
        StringBuilder details = new StringBuilder();
        successMessages.forEach(msg -> details.append(msg).append("\n"));
        errors.forEach(error -> details.append(error).append("\n"));

        if (failCount.get() == 0) {
            return OperationResult.success("Reset " + successCount.get() + " PTR record(s)", details.toString());
        } else if (successCount.get() == 0) {
            return OperationResult.failure("Failed to reset all PTR records\n" + details);
        } else {
            return OperationResult.partial("Reset " + successCount.get() + ", failed " + failCount.get(), details.toString());
        }
    }

    /**
     * Verifies that PTR records have been removed with smart polling.
     * If PTRs are pending removal (AWS processing delay), waits and re-checks.
     * Uses batch API call (DescribeAddressesAttribute supports up to 100 IPs per call).
     *
     * @param allocationIds List of allocation IDs to verify
     * @param maxAttempts Maximum number of verification attempts
     * @param delaySeconds Delay in seconds between verification attempts
     * @return Result containing verification status
     */
    public VerificationResult verifyPtrRemoval(List<String> allocationIds, int maxAttempts, int delaySeconds) {
        if (allocationIds == null || allocationIds.isEmpty()) {
            return VerificationResult.success("No IPs to verify", 0, 0);
        }

        try { Ec2Client ec2 = clientFactory.createEc2Client();
            List<String> remainingIds = new ArrayList<>(allocationIds);

            log.info("Starting PTR verification for {} IPs (max {} attempts, {}s between checks)",
                    allocationIds.size(), maxAttempts, delaySeconds);

            for (int attempt = 1; attempt <= maxAttempts; attempt++) {
                // Single batch API call to check PTRs (up to 100 IPs)
                DescribeAddressesAttributeRequest request = DescribeAddressesAttributeRequest.builder()
                        .allocationIds(remainingIds)
                        .attribute(AddressAttributeName.DOMAIN_NAME)
                        .build();

                DescribeAddressesAttributeResponse response = ec2.describeAddressesAttribute(request);

                // Check which IPs still have PTR records
                List<String> ipsWithPendingPtr = new ArrayList<>();
                for (AddressAttribute attr : response.addresses()) {
                    if (attr.ptrRecord() != null && !attr.ptrRecord().isBlank()) {
                        // Filter out default AWS PTR (ec2-*.compute.amazonaws.com)
                        boolean isDefaultAwsPtr = attr.ptrRecord().startsWith("ec2-") &&
                                attr.ptrRecord().contains(".compute.amazonaws.com");

                        if (!isDefaultAwsPtr) {
                            ipsWithPendingPtr.add(attr.allocationId());
                            log.debug("Attempt {}/{}: PTR still present for {}: {}",
                                    attempt, maxAttempts, attr.allocationId(), attr.ptrRecord());
                        }
                    }
                }

                // If all PTRs removed, we're done
                if (ipsWithPendingPtr.isEmpty()) {
                    log.info("Verified: All {} PTRs successfully removed (attempt {})",
                            allocationIds.size(), attempt);
                    return VerificationResult.success(
                            "All PTRs verified removed",
                            allocationIds.size(),
                            attempt);
                }

                // If this is not the last attempt, wait and retry
                if (attempt < maxAttempts) {
                    log.info("{} PTR(s) still pending removal, waiting {} seconds before re-check (attempt {}/{})",
                            ipsWithPendingPtr.size(), delaySeconds, attempt, maxAttempts);
                    Thread.sleep(delaySeconds * 1000L); // Convert seconds to milliseconds
                    remainingIds = ipsWithPendingPtr; // Only re-check pending IPs
                } else {
                    // Last attempt - log warning but return partial success
                    log.warn("PTR removal incomplete after {} attempts for {} IP(s) - AWS may still be processing.",
                            maxAttempts, ipsWithPendingPtr.size());

                    // Log each pending IP for troubleshooting
                    for (String allocId : ipsWithPendingPtr) {
                        log.warn("  - Pending PTR removal: {}", allocId);
                    }

                    return VerificationResult.partial(
                            "PTR removal incomplete - AWS still processing",
                            allocationIds.size() - ipsWithPendingPtr.size(),
                            ipsWithPendingPtr.size(),
                            maxAttempts,
                            ipsWithPendingPtr);
                }
            }

            return VerificationResult.failure("Verification failed", allocationIds.size());

        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("PTR verification interrupted - continuing anyway");
            return VerificationResult.failure("Verification interrupted", allocationIds.size());
        } catch (Exception e) {
            // Verification failure is not critical - continue anyway
            log.warn("PTR verification failed: {} - continuing anyway", e.getMessage());
            return VerificationResult.failure("Verification error: " + e.getMessage(), allocationIds.size());
        }
    }

    /**
     * Checks if an IP has a PTR record set (excluding default AWS PTR).
     *
     * @param allocationId The allocation ID to check
     * @return true if PTR is set (non-default), false otherwise
     */
    public boolean hasPtrRecord(String allocationId) {
        try { Ec2Client ec2 = clientFactory.createEc2Client();
            DescribeAddressesAttributeRequest request = DescribeAddressesAttributeRequest.builder()
                    .allocationIds(allocationId)
                    .attribute(AddressAttributeName.DOMAIN_NAME)
                    .build();

            DescribeAddressesAttributeResponse response = ec2.describeAddressesAttribute(request);

            if (!response.addresses().isEmpty()) {
                AddressAttribute attr = response.addresses().get(0);
                if (attr.ptrRecord() != null && !attr.ptrRecord().isBlank()) {
                    // Filter out default AWS PTR
                    boolean isDefaultAwsPtr = attr.ptrRecord().startsWith("ec2-") &&
                            attr.ptrRecord().contains(".compute.amazonaws.com");
                    return !isDefaultAwsPtr;
                }
            }

            return false;

        } catch (Exception e) {
            log.error("Failed to check PTR for {}: {}", allocationId, e.getMessage());
            return false;
        }
    }

    /**
     * Filters allocation IDs by PTR record presence.
     *
     * @param allocationIds List of allocation IDs to filter
     * @param withPtrOnly If true, returns only IPs with PTR; if false, returns only IPs without PTR
     * @return Filtered list of allocation IDs
     */
    public List<String> filterByPtrPresence(List<String> allocationIds, boolean withPtrOnly) {
        if (allocationIds == null || allocationIds.isEmpty()) {
            return new ArrayList<>();
        }

        try { Ec2Client ec2 = clientFactory.createEc2Client();
            DescribeAddressesAttributeRequest request = DescribeAddressesAttributeRequest.builder()
                    .allocationIds(allocationIds)
                    .attribute(AddressAttributeName.DOMAIN_NAME)
                    .build();

            DescribeAddressesAttributeResponse response = ec2.describeAddressesAttribute(request);

            return response.addresses().stream()
                    .filter(attr -> {
                        boolean hasPtr = false;
                        if (attr.ptrRecord() != null && !attr.ptrRecord().isBlank()) {
                            // Filter out default AWS PTR
                            boolean isDefaultAwsPtr = attr.ptrRecord().startsWith("ec2-") &&
                                    attr.ptrRecord().contains(".compute.amazonaws.com");
                            hasPtr = !isDefaultAwsPtr;
                        }
                        return withPtrOnly ? hasPtr : !hasPtr;
                    })
                    .map(AddressAttribute::allocationId)
                    .collect(Collectors.toList());

        } catch (Exception e) {
            log.error("Failed to filter IPs by PTR presence: {}", e.getMessage());
            return new ArrayList<>();
        }
    }

    /**
     * Callback interface for progress updates.
     */
    public interface ProgressCallback {
        void onProgress(String message, int current, int total);
    }

    // ===== Result Classes =====

    /**
     * Result of PTR verification.
     */
    public static class VerificationResult {
        private final boolean success;
        private final boolean partial;
        private final String message;
        private final int verifiedCount;
        private final int pendingCount;
        private final int attempts;
        private final List<String> pendingAllocationIds;

        private VerificationResult(boolean success, boolean partial, String message,
                                    int verifiedCount, int pendingCount, int attempts,
                                    List<String> pendingAllocationIds) {
            this.success = success;
            this.partial = partial;
            this.message = message;
            this.verifiedCount = verifiedCount;
            this.pendingCount = pendingCount;
            this.attempts = attempts;
            this.pendingAllocationIds = pendingAllocationIds != null ? pendingAllocationIds : new ArrayList<>();
        }

        public static VerificationResult success(String message, int verifiedCount, int attempts) {
            return new VerificationResult(true, false, message, verifiedCount, 0, attempts, null);
        }

        public static VerificationResult partial(String message, int verifiedCount, int pendingCount,
                                                  int attempts, List<String> pendingIds) {
            return new VerificationResult(false, true, message, verifiedCount, pendingCount, attempts, pendingIds);
        }

        public static VerificationResult failure(String message, int totalCount) {
            return new VerificationResult(false, false, message, 0, totalCount, 0, null);
        }

        public boolean isSuccess() { return success; }
        public boolean isPartial() { return partial; }
        public String getMessage() { return message; }
        public int getVerifiedCount() { return verifiedCount; }
        public int getPendingCount() { return pendingCount; }
        public int getAttempts() { return attempts; }
        public List<String> getPendingAllocationIds() { return pendingAllocationIds; }
    }
}
