package com.agency.mtacontrol.service.cloud;

import com.agency.mtacontrol.service.cloud.common.OperationResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.services.ec2.Ec2Client;
import software.amazon.awssdk.services.ec2.model.*;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Service for Public IP release operations.
 * Supports parallel processing for bulk operations with optional PTR handling.
 */
public class PublicIPReleaseService {

    private static final Logger log = LoggerFactory.getLogger(PublicIPReleaseService.class);

    // Parallel processing configuration
    private static final int MAX_CONCURRENT_OPERATIONS = 5; // Process 5 operations concurrently
    private static final long OPERATION_DELAY_MS = 200; // 200ms between operations for rate limiting

    private final AWSClientFactory clientFactory;
    private final PTRRecordService ptrService;

    public PublicIPReleaseService(AWSClientFactory clientFactory) {
        this.clientFactory = clientFactory;
        this.ptrService = new PTRRecordService(clientFactory);
    }

    /**
     * Releases Elastic IPs without PTR/RDNS handling.
     * Use this when you're certain the IPs don't have PTR records.
     * Sequential processing for small batches.
     *
     * @param allocationIds List of allocation IDs to release
     * @return Result containing success status
     */
    public OperationResult releaseIpsWithoutRDNS(List<String> allocationIds) {
        if (allocationIds == null || allocationIds.isEmpty()) {
            return OperationResult.failure("No allocation IDs specified");
        }

        StringBuilder details = new StringBuilder();
        int successCount = 0;
        int failCount = 0;

        try { Ec2Client ec2 = clientFactory.createEc2Client();
            for (String allocationId : allocationIds) {
                try {
                    ReleaseAddressRequest request = ReleaseAddressRequest.builder()
                            .allocationId(allocationId)
                            .build();

                    ec2.releaseAddress(request);
                    details.append("✓ Released ").append(allocationId).append("\n");
                    successCount++;
                    log.info("Released Elastic IP: {}", allocationId);

                } catch (Ec2Exception e) {
                    details.append("✗ ").append(allocationId).append(": ").append(e.awsErrorDetails().errorMessage()).append("\n");
                    failCount++;
                    log.error("Failed to release {}: {}", allocationId, e.getMessage());
                }
            }

            if (failCount == 0) {
                return OperationResult.success("Released " + successCount + " IP(s)", details.toString());
            } else if (successCount == 0) {
                return OperationResult.failure("Failed to release all IPs\n" + details);
            } else {
                return OperationResult.partial("Released " + successCount + ", failed " + failCount, details.toString());
            }

        } catch (Exception e) {
            log.error("Unexpected error releasing IPs", e);
            return OperationResult.failure("Unexpected error: " + e.getMessage());
        }
    }

    /**
     * Releases Elastic IPs with automatic PTR/RDNS handling.
     * This method will:
     * 1. Reset PTR records (parallel)
     * 2. Optionally verify PTR removal
     * 3. Release the IPs (parallel)
     *
     * @param allocationIds List of allocation IDs to release
     * @param verifyPtrRemoval If true, verifies PTR removal before releasing
     * @param ptrCheckMaxAttempts Max attempts for PTR verification (if enabled)
     * @param ptrCheckDelaySeconds Delay in seconds between PTR verification attempts (if enabled)
     * @param progressCallback Optional callback for progress updates
     * @return Result containing success status
     */
    public OperationResult releaseIpsWithRDNS(List<String> allocationIds,
                                               boolean verifyPtrRemoval,
                                               int ptrCheckMaxAttempts,
                                               int ptrCheckDelaySeconds,
                                               ProgressCallback progressCallback) {
        if (allocationIds == null || allocationIds.isEmpty()) {
            return OperationResult.failure("No allocation IDs specified");
        }

        try {
            // Step 1: Reset PTR records (parallel)
            log.info("Step 1/3: Resetting PTR records for {} IPs", allocationIds.size());
            OperationResult ptrResetResult = ptrService.resetPtrRecordsParallel(
                    allocationIds,
                    progressCallback != null ? (msg, cur, tot) -> progressCallback.onProgress("Resetting PTR records...", cur, tot) : null
            );

            if (!ptrResetResult.isSuccess() && !ptrResetResult.isPartial()) {
                log.warn("PTR reset failed, but continuing with release");
            }

            // Step 2: Verify PTR removal (optional)
            if (verifyPtrRemoval) {
                log.info("Step 2/3: Verifying PTR removal for {} IPs", allocationIds.size());
                PTRRecordService.VerificationResult verifyResult = ptrService.verifyPtrRemoval(
                        allocationIds,
                        ptrCheckMaxAttempts,
                        ptrCheckDelaySeconds
                );

                if (!verifyResult.isSuccess() && verifyResult.isPartial()) {
                    log.warn("Some PTRs still pending after verification, continuing anyway");
                }
            } else {
                log.info("Step 2/3: Skipping PTR verification (disabled)");
            }

            // Step 3: Release IPs (parallel)
            log.info("Step 3/3: Releasing {} IPs", allocationIds.size());
            return releaseIpsParallel(allocationIds, progressCallback);

        } catch (Exception e) {
            log.error("Error in IP release with RDNS handling", e);
            return OperationResult.failure("Error: " + e.getMessage());
        }
    }

    /**
     * Releases IPs in parallel for faster processing.
     * Automatically uses parallel processing for 5+ IPs.
     * Does NOT handle PTR records - use releaseIpsWithRDNS for that.
     *
     * @param allocationIds List of allocation IDs to release
     * @param progressCallback Optional callback for progress updates
     * @return Result containing success status
     */
    public OperationResult releaseIpsParallel(List<String> allocationIds, ProgressCallback progressCallback) {
        if (allocationIds == null || allocationIds.isEmpty()) {
            return OperationResult.failure("No allocation IDs specified");
        }

        // For small batches, use sequential method
        if (allocationIds.size() < 5) {
            return releaseIpsWithoutRDNS(allocationIds);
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

                        ReleaseAddressRequest request = ReleaseAddressRequest.builder()
                                .allocationId(allocationId)
                                .build();

                        ec2.releaseAddress(request);
                        successCount.incrementAndGet();
                        successMessages.add("✓ Released " + allocationId);
                        log.info("Released Elastic IP: {}", allocationId);

                        if (progressCallback != null) {
                            int total = successCount.get() + failCount.get();
                            progressCallback.onProgress("Releasing IPs...", total, allocationIds.size());
                        }

                    } catch (Ec2Exception e) {
                        failCount.incrementAndGet();
                        String error = "✗ " + allocationId + ": " + e.awsErrorDetails().errorMessage();
                        errors.add(error);
                        log.error("Failed to release {}: {}", allocationId, e.getMessage());

                        // Retry with exponential backoff if rate limited
                        if (e.awsErrorDetails().errorCode().equals("RequestLimitExceeded")) {
                            try {
                                Thread.sleep(2000);
                                ReleaseAddressRequest request = ReleaseAddressRequest.builder()
                                        .allocationId(allocationId)
                                        .build();
                                ec2.releaseAddress(request);
                                successCount.incrementAndGet();
                                failCount.decrementAndGet();
                                successMessages.add("✓ Released " + allocationId + " (retry)");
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
                        log.error("Unexpected error releasing {}", allocationId, e);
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
                    errors.add("IP release timed out after 30s — check AWS Console for orphaned EIPs.");
                    log.error("IP release timed out after 30s. Future cancelled. May leave orphaned Elastic IPs.", e);
                } catch (Exception e) {
                    errors.add("Operation failed: " + e.getMessage());
                    log.error("Error waiting for release operation", e);
                }
            }

        } catch (Exception e) {
            log.error("Fatal error in parallel release", e);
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
            return OperationResult.success("Released " + successCount.get() + " IP(s)", details.toString());
        } else if (successCount.get() == 0) {
            return OperationResult.failure("Failed to release all IPs\n" + details);
        } else {
            return OperationResult.partial("Released " + successCount.get() + ", failed " + failCount.get(), details.toString());
        }
    }

    /**
     * Callback interface for progress updates.
     */
    public interface ProgressCallback {
        void onProgress(String message, int current, int total);
    }

}
