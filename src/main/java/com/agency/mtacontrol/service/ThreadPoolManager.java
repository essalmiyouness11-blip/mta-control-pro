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
        ioPool = new ThreadPoolExecutor(
            Math.max(4, cpus),                           // corePoolSize
            Math.max(20, cpus * 4),                      // maxPoolSize
            60L, TimeUnit.SECONDS,                       // keepAlive for idle threads
            new LinkedBlockingQueue<>(1000),              // Bounded queue
            namedFactory("io-worker"),
            new ThreadPoolExecutor.CallerRunsPolicy()    // Backpressure: caller executes if full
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

        // [AGENT-GENERATED] Periodic health logging every 5 minutes
        scheduler.scheduleAtFixedRate(() -> {
            if (ioPool.getActiveCount() > 0 || cpuPool.getActiveCount() > 0) {
                log.debug("[POOL-HEALTH] {}", getStats());
            }
            // Warn if queues are getting full
            if (ioPool.getQueue().size() > 500) {
                log.warn("[POOL-HEALTH] IO pool queue high: {}/1000", ioPool.getQueue().size());
            }
        }, 5, 5, TimeUnit.MINUTES);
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
