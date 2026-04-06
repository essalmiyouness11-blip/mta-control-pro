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
 * Service for Public IP disassociation operations.
 * Supports parallel processing for bulk operations.
 */
public class PublicIPDisassociationService {

    private static final Logger log = LoggerFactory.getLogger(PublicIPDisassociationService.class);

    // Parallel processing configuration
    private static final int MAX_CONCURRENT_OPERATIONS = 5; // Process 5 operations concurrently
    private static final long OPERATION_DELAY_MS = 200; // 200ms between operations for rate limiting

    private final AWSClientFactory clientFactory;

    public PublicIPDisassociationService(AWSClientFactory clientFactory) {
        this.clientFactory = clientFactory;
    }

    /**
     * Disassociates Elastic IPs from their current associations.
     * Sequential processing for small batches.
     *
     * @param associationIds List of association IDs to disassociate
     * @return Result containing success status
     */
    public OperationResult disassociateIps(List<String> associationIds) {
        if (associationIds == null || associationIds.isEmpty()) {
            return OperationResult.failure("No association IDs specified");
        }

        StringBuilder details = new StringBuilder();
        int successCount = 0;
        int failCount = 0;

        try { Ec2Client ec2 = clientFactory.createEc2Client();
            for (String associationId : associationIds) {
                try {
                    DisassociateAddressRequest request = DisassociateAddressRequest.builder()
                            .associationId(associationId)
                            .build();

                    ec2.disassociateAddress(request);
                    details.append("✓ Disassociated ").append(associationId).append("\n");
                    successCount++;
                    log.info("Disassociated IP: {}", associationId);

                } catch (Ec2Exception e) {
                    details.append("✗ ").append(associationId).append(": ").append(e.awsErrorDetails().errorMessage()).append("\n");
                    failCount++;
                    log.error("Failed to disassociate {}: {}", associationId, e.getMessage());
                }
            }

            if (failCount == 0) {
                return OperationResult.success("Disassociated " + successCount + " IP(s)", details.toString());
            } else if (successCount == 0) {
                return OperationResult.failure("Failed to disassociate all IPs\n" + details);
            } else {
                return OperationResult.partial("Disassociated " + successCount + ", failed " + failCount, details.toString());
            }

        } catch (Exception e) {
            log.error("Unexpected error disassociating IPs", e);
            return OperationResult.failure("Unexpected error: " + e.getMessage());
        }
    }

    /**
     * Disassociates IPs in parallel for faster processing.
     * Automatically uses parallel processing for 5+ IPs.
     *
     * @param associationIds List of association IDs to disassociate
     * @param progressCallback Optional callback for progress updates
     * @return Result containing success status
     */
    public OperationResult disassociateIpsParallel(List<String> associationIds, ProgressCallback progressCallback) {
        if (associationIds == null || associationIds.isEmpty()) {
            return OperationResult.failure("No association IDs specified");
        }

        // For small batches, use sequential method
        if (associationIds.size() < 5) {
            return disassociateIps(associationIds);
        }

        AtomicInteger successCount = new AtomicInteger(0);
        AtomicInteger failCount = new AtomicInteger(0);
        List<String> errors = new CopyOnWriteArrayList<>();
        List<String> successMessages = new CopyOnWriteArrayList<>();

        ExecutorService executor = Executors.newFixedThreadPool(MAX_CONCURRENT_OPERATIONS);
        List<Future<?>> futures = new ArrayList<>();

        try { Ec2Client ec2 = clientFactory.createEc2Client();
            for (String associationId : associationIds) {
                Future<?> future = executor.submit(() -> {
                    try {
                        Thread.sleep(OPERATION_DELAY_MS); // Rate limiting

                        DisassociateAddressRequest request = DisassociateAddressRequest.builder()
                                .associationId(associationId)
                                .build();

                        ec2.disassociateAddress(request);
                        successCount.incrementAndGet();
                        successMessages.add("✓ Disassociated " + associationId);
                        log.info("Disassociated IP: {}", associationId);

                        if (progressCallback != null) {
                            int total = successCount.get() + failCount.get();
                            progressCallback.onProgress("Disassociating IPs...", total, associationIds.size());
                        }

                    } catch (Ec2Exception e) {
                        failCount.incrementAndGet();
                        String error = "✗ " + associationId + ": " + e.awsErrorDetails().errorMessage();
                        errors.add(error);
                        log.error("Failed to disassociate {}: {}", associationId, e.getMessage());

                        // Retry with exponential backoff if rate limited
                        if (e.awsErrorDetails().errorCode().equals("RequestLimitExceeded")) {
                            try {
                                Thread.sleep(2000);
                                DisassociateAddressRequest request = DisassociateAddressRequest.builder()
                                        .associationId(associationId)
                                        .build();
                                ec2.disassociateAddress(request);
                                successCount.incrementAndGet();
                                failCount.decrementAndGet();
                                successMessages.add("✓ Disassociated " + associationId + " (retry)");
                            } catch (Exception retryEx) {
                                log.error("Retry failed for {}", associationId, retryEx);
                            }
                        }

                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        errors.add("Operation interrupted for " + associationId);
                    } catch (Exception e) {
                        failCount.incrementAndGet();
                        errors.add("✗ " + associationId + ": " + e.getMessage());
                        log.error("Unexpected error disassociating {}", associationId, e);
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
                    errors.add("IP disassociation timed out after 30s — association may still be active in AWS.");
                    log.error("IP disassociation timed out after 30s. Future cancelled. Association state uncertain.", e);
                } catch (Exception e) {
                    errors.add("Operation failed: " + e.getMessage());
                    log.error("Error waiting for disassociation operation", e);
                }
            }

        } catch (Exception e) {
            log.error("Fatal error in parallel disassociation", e);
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
            return OperationResult.success("Disassociated " + successCount.get() + " IP(s)", details.toString());
        } else if (successCount.get() == 0) {
            return OperationResult.failure("Failed to disassociate all IPs\n" + details);
        } else {
            return OperationResult.partial("Disassociated " + successCount.get() + ", failed " + failCount.get(), details.toString());
        }
    }

    /**
     * Callback interface for progress updates.
     */
    public interface ProgressCallback {
        void onProgress(String message, int current, int total);
    }

}
