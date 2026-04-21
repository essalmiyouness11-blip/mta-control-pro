package com.agency.mtacontrol.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * [AGENT-GENERATED] Centralized thread pool registry.
 * Single source of truth for ALL executor services in the application.
 * Handles graceful shutdown automatically via shutdown hook.
 *
 * Usage:
 *   ThreadPoolManager.get().ioPool().submit(task);
 *   CompletableFuture.runAsync(task, ThreadPoolManager.get().ioPool());
 */
public final class ThreadPoolManager {

    private static final Logger log = LoggerFactory.getLogger(ThreadPoolManager.class);
    private static volatile ThreadPoolManager INSTANCE;

    // Pool definitions
    private final ThreadPoolExecutor ioPool;          // I/O-bound: network, file, SSH, AWS API calls
    private final ThreadPoolExecutor cpuPool;          // CPU-bound: data processing, encryption
    private final ScheduledExecutorService scheduler;  // Periodic housekeeping tasks

    private ThreadPoolManager() {
        int cpus = Runtime.getRuntime().availableProcessors();

        // I/O pool: larger, for network/file/AWS operations
        // Most of the app's async work is I/O-bound (AWS API, SSH, DNS)
        // IMPORTANT: Use AbortPolicy instead of CallerRunsPolicy.
        // CallerRunsPolicy can cause UI freezes when the caller is the FX Application Thread,
        // because it forces the FX thread to execute slow I/O tasks synchronously.
        ioPool = new ThreadPoolExecutor(
            Math.max(4, cpus),                           // corePoolSize
            Math.max(20, cpus * 4),                      // maxPoolSize
            60L, TimeUnit.SECONDS,                       // keepAlive for idle threads
            new LinkedBlockingQueue<>(2000),              // Bounded queue (larger to absorb bursts)
            namedFactory("io-worker"),
            (runnable, executor) -> {
                // Log rejection instead of blocking the caller (which may be the FX thread)
                log.warn("[ThreadPoolManager] IO pool rejected task — queue full (active={}, queued={}). Task dropped.",
                    executor.getActiveCount(), executor.getQueue().size());
            }
        );
        ioPool.allowCoreThreadTimeOut(true);

        // CPU pool: sized to core count, for compute-heavy tasks
        cpuPool = new ThreadPoolExecutor(
            cpus, cpus,
            0L, TimeUnit.MILLISECONDS,
            new LinkedBlockingQueue<>(256),
            namedFactory("cpu-worker"),
            new ThreadPoolExecutor.CallerRunsPolicy()
        );

        // Scheduler: for periodic tasks (health checks, cache cleanup)
        scheduler = Executors.newScheduledThreadPool(2, namedFactory("scheduler"));

        registerShutdownHook();

        log.info("[ThreadPoolManager] Initialized: ioPool(core={}, max={}), cpuPool(core={}), scheduler(2)",
                ioPool.getCorePoolSize(), ioPool.getMaximumPoolSize(), cpuPool.getCorePoolSize());
    }

    public static ThreadPoolManager get() {
        if (INSTANCE == null) {
            synchronized (ThreadPoolManager.class) {
                if (INSTANCE == null) INSTANCE = new ThreadPoolManager();
            }
        }
        return INSTANCE;
    }

    /**
     * I/O-bound pool: use for AWS API calls, SSH, DNS, file operations, network requests.
     * This is the DEFAULT pool for CompletableFuture.runAsync() and .supplyAsync().
     */
    public ExecutorService ioPool() { return ioPool; }

    /**
     * Shared virtual-thread executor for I/O-bound tasks (Java 21+). A single
     * instance — each submitted task still gets its own lightweight virtual
     * thread (~1KB vs ~1MB for a platform thread), which is the whole point.
     *
     * <p>Previously this returned {@code Executors.newVirtualThreadPerTaskExecutor()}
     * on every call, creating and leaking a new executor each time — bad.
     * Now it's a process-wide singleton backed by a single factory.
     *
     * <p>Usage: {@code ThreadPoolManager.get().virtualIo().execute(task);} or
     * {@code CompletableFuture.runAsync(task, ThreadPoolManager.get().virtualIo());}
     *
     * <p>Do NOT use for CPU-bound work or long-running synchronized blocks (causes pinning).
     */
    private final ExecutorService virtualIoShared = Executors.newThreadPerTaskExecutor(
            Thread.ofVirtual().name("vtio-", 0).factory());

    public ExecutorService virtualIo() {
        return virtualIoShared;
    }

    /**
     * CPU-bound pool: use for data processing, encryption, heavy computation.
     */
    public ExecutorService cpuPool() { return cpuPool; }

    /**
     * Scheduler: use for periodic tasks (health checks, cache eviction, status polling).
     */
    public ScheduledExecutorService scheduler() { return scheduler; }

    /**
     * Get pool stats for monitoring.
     */
    public String getStats() {
        return String.format(
            "io[active=%d, queued=%d, completed=%d] cpu[active=%d, queued=%d] scheduler[active]",
            ioPool.getActiveCount(), ioPool.getQueue().size(), ioPool.getCompletedTaskCount(),
            cpuPool.getActiveCount(), cpuPool.getQueue().size());
    }

    private ThreadFactory namedFactory(String prefix) {
        AtomicInteger idx = new AtomicInteger(0);
        return r -> {
            Thread t = new Thread(r, prefix + "-" + idx.incrementAndGet());
            t.setDaemon(true); // Daemon threads don't prevent JVM shutdown
            t.setUncaughtExceptionHandler((th, ex) ->
                log.error("[UNCAUGHT] Thread {} threw: {}", th.getName(), ex.getMessage(), ex));
            return t;
        };
    }

    private void registerShutdownHook() {
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            log.info("[SHUTDOWN] Initiating graceful thread pool shutdown...");
            shutdownPool("ioPool", ioPool, 10);
            shutdownPool("cpuPool", cpuPool, 5);
            shutdownPool("scheduler", scheduler, 5);
            shutdownPool("virtualIo", virtualIoShared, 5);
            log.info("[SHUTDOWN] All pools terminated.");
        }, "pool-shutdown-hook"));
    }

    private void shutdownPool(String name, ExecutorService pool, int timeoutSec) {
        pool.shutdown();
        try {
            if (!pool.awaitTermination(timeoutSec, TimeUnit.SECONDS)) {
                log.warn("[SHUTDOWN] {} did not terminate in {}s — forcing.", name, timeoutSec);
                pool.shutdownNow();
            }
        } catch (InterruptedException e) {
            pool.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
}
