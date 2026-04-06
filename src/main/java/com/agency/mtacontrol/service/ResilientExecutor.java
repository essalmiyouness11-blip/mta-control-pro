package com.agency.mtacontrol.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.*;
import com.agency.mtacontrol.service.ThreadPoolManager;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * A resilient executor that never dies on transient errors.
 *
 * Key behaviors:
 * - Auto-recreates the internal ThreadPoolExecutor if it's terminated
 * - Integrates with CircuitBreaker to pause during sustained failures
 * - Catches RejectedExecutionException and retries after recreation
 * - Provides submitWithRetry() for automatic retry with exponential backoff
 * - Graceful shutdown that waits for running tasks
 */
public class ResilientExecutor {

    private static final Logger log = LoggerFactory.getLogger(ResilientExecutor.class);

    private final int coreThreads;
    private final int maxThreads;
    private final int queueCapacity;
    private final CircuitBreaker circuitBreaker;
    private final AtomicInteger threadCounter = new AtomicInteger(0);

    private volatile ExecutorService executor;
    private volatile boolean shuttingDown = false;

    /**
     * Create a resilient executor with default circuit breaker (5 failures, 30s cooldown).
     */
    public ResilientExecutor(int coreThreads, int maxThreads, int queueCapacity) {
        this(coreThreads, maxThreads, queueCapacity, new CircuitBreaker("executor"));
    }

    /**
     * Create a resilient executor with custom circuit breaker.
     */
    public ResilientExecutor(int coreThreads, int maxThreads, int queueCapacity, CircuitBreaker circuitBreaker) {
        this.coreThreads = coreThreads;
        this.maxThreads = maxThreads;
        this.queueCapacity = queueCapacity;
        this.circuitBreaker = circuitBreaker;
        this.executor = createExecutor();
    }

    /**
     * Submit a task for execution. Auto-recreates executor if terminated.
     */
    public Future<?> submit(Runnable task) {
        if (shuttingDown) {
            throw new RejectedExecutionException("Executor is shutting down");
        }

        // Check circuit breaker
        if (!circuitBreaker.allowRequest()) {
            long remaining = circuitBreaker.getRemainingCooldownMs();
            log.warn("Circuit breaker OPEN — task queued after {}ms cooldown", remaining);
            // Schedule after cooldown instead of rejecting
            return CompletableFuture.runAsync(() -> {
                try {
                    Thread.sleep(remaining + 100);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
                submitInternal(task);
            }, ThreadPoolManager.get().ioPool(), ThreadPoolManager.get().ioPool(), ThreadPoolManager.get().ioPool())
        }

        return submitInternal(task);
    }

    /**
     * Submit a callable task for execution.
     */
    public <T> Future<T> submit(Callable<T> task) {
        if (shuttingDown) {
            throw new RejectedExecutionException("Executor is shutting down");
        }
        return getOrRecreateExecutor().submit(task);
    }

    /**
     * Submit a task with automatic retry on failure.
     *
     * @param task       The task to execute
     * @param maxRetries Maximum number of retries (0 = no retry)
     * @return CompletableFuture that completes when task succeeds or all retries exhausted
     */
    public <T> CompletableFuture<T> submitWithRetry(Callable<T> task, int maxRetries) {
        return CompletableFuture.supplyAsync(() -> {
            Exception lastException = null;

            for (int attempt = 0; attempt <= maxRetries; attempt++) {
                try {
                    T result = task.call();
                    circuitBreaker.recordSuccess();
                    return result;
                } catch (Exception e) {
                    lastException = e;
                    circuitBreaker.recordFailure();

                    if (attempt < maxRetries) {
                        long backoffMs = calculateBackoff(attempt);
                        log.warn("Task failed (attempt {}/{}), retrying in {}ms: {}",
                                attempt + 1, maxRetries + 1, backoffMs, e.getMessage());
                        try {
                            Thread.sleep(backoffMs);
                        } catch (InterruptedException ie) {
                            Thread.currentThread().interrupt();
                            throw new CompletionException(e);
                        }
                    }
                }
            }

            throw new CompletionException("All " + (maxRetries + 1) + " attempts failed", lastException);
        }, getOrRecreateExecutor(), ThreadPoolManager.get().ioPool(), ThreadPoolManager.get().ioPool());
    }

    /**
     * Submit a runnable with automatic retry.
     */
    public CompletableFuture<Void> submitWithRetry(Runnable task, int maxRetries) {
        return submitWithRetry(() -> { task.run(); return null; }, maxRetries);
    }

    /**
     * Check if the executor is healthy and accepting tasks.
     */
    public boolean isHealthy() {
        return !shuttingDown && executor != null && !executor.isShutdown() && !executor.isTerminated()
                && circuitBreaker.getState() != CircuitBreaker.State.OPEN;
    }

    /**
     * Get the circuit breaker for external monitoring.
     */
    public CircuitBreaker getCircuitBreaker() {
        return circuitBreaker;
    }

    /**
     * Graceful shutdown — waits for running tasks to complete.
     */
    public void shutdown(long timeoutSeconds) {
        shuttingDown = true;
        if (executor != null) {
            executor.shutdown();
            try {
                if (!executor.awaitTermination(timeoutSeconds, TimeUnit.SECONDS)) {
                    log.warn("Executor didn't terminate in {}s, forcing shutdown", timeoutSeconds);
                    executor.shutdownNow();
                }
            } catch (InterruptedException e) {
                executor.shutdownNow();
                Thread.currentThread().interrupt();
            }
        }
    }

    // ─── Internal ───

    private Future<?> submitInternal(Runnable task) {
        try {
            return getOrRecreateExecutor().submit(() -> {
                try {
                    task.run();
                    circuitBreaker.recordSuccess();
                } catch (Exception e) {
                    circuitBreaker.recordFailure();
                    throw e;
                }
            });
        } catch (RejectedExecutionException e) {
            log.warn("Task rejected — recreating executor and retrying");
            recreateExecutor();
            return getOrRecreateExecutor().submit(task);
        }
    }

    private synchronized ExecutorService getOrRecreateExecutor() {
        if (executor == null || executor.isShutdown() || executor.isTerminated()) {
            if (!shuttingDown) {
                log.info("Executor terminated — recreating");
                executor = createExecutor();
            }
        }
        return executor;
    }

    private synchronized void recreateExecutor() {
        if (!shuttingDown) {
            log.info("Recreating executor (previous was terminated/shutdown)");
            executor = createExecutor();
            circuitBreaker.reset();
        }
    }

    private ExecutorService createExecutor() {
        ThreadPoolExecutor tpe = new ThreadPoolExecutor(
                coreThreads, maxThreads,
                60L, TimeUnit.SECONDS,
                new LinkedBlockingQueue<>(queueCapacity),
                r -> {
                    Thread t = new Thread(r);
                    t.setDaemon(true);
                    t.setName("mta-resilient-" + threadCounter.incrementAndGet());
                    return t;
                },
                new ThreadPoolExecutor.CallerRunsPolicy() // Run in caller thread instead of rejecting
        );
        tpe.allowCoreThreadTimeOut(true);
        log.debug("Created executor: core={}, max={}, queue={}", coreThreads, maxThreads, queueCapacity);
        return tpe;
    }

    private long calculateBackoff(int attempt) {
        // Exponential backoff: 1s, 2s, 4s, 8s, 16s (capped at 30s)
        return Math.min(1000L * (1L << attempt), 30_000L);
    }
}
