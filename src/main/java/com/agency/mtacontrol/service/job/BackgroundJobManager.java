package com.agency.mtacontrol.service.job;

import com.agency.mtacontrol.service.OperationManager;
import com.agency.mtacontrol.service.OperationManager.Operation;
import com.agency.mtacontrol.service.OperationManager.OperationStatus;
import com.agency.mtacontrol.service.db.DatabaseService;
import com.agency.mtacontrol.service.db.OperationRepository;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Central scheduler for background jobs. Owns a bounded worker pool, routes
 * jobs through it, handles cancellation/timeout/retry, and publishes live
 * updates to the existing {@link OperationManager} observable list so the
 * entire existing UI (Operation Center, task tray, details view) renders
 * jobs automatically.
 *
 * <p>Design choices explained:
 * <ul>
 *   <li><b>Bounded pool</b> — {@code Runtime.availableProcessors() * 2} workers
 *       with a named daemon thread factory. Extra submissions queue up rather
 *       than spawning new threads (no thread explosion under load).</li>
 *   <li><b>Facade over Operation</b> — each job wraps an existing
 *       {@link Operation}, so the OperationCenterPanel/TaskTrayBar/details
 *       dialog already know how to display it.</li>
 *   <li><b>Heartbeat persistence</b> — jobs marked {@code persistent=true}
 *       write their metadata to H2 every 2s so the next launch can detect
 *       "was running when JVM died" and show an interrupted-jobs recovery
 *       dialog.</li>
 *   <li><b>Cooperative cancellation</b> — work functions poll
 *       {@link JobContext#checkCancelled()} / {@code isCancelled()}. The
 *       manager also interrupts the worker thread so blocking I/O throws.</li>
 *   <li><b>Timeout enforcement</b> — a scheduled watchdog cancels the job if
 *       wall-clock exceeds the declared timeout.</li>
 *   <li><b>Retry policy</b> — transient failures (subclass of
 *       {@link java.io.IOException} or tagged via {@code TransientException})
 *       are retried with linear backoff up to {@code JobSpec.retryOnTransient}.</li>
 *   <li><b>Graceful shutdown</b> — on JVM shutdown hook, the manager cancels
 *       all running jobs and waits briefly before force-terminating workers.</li>
 * </ul>
 */
public class BackgroundJobManager {

    private static final Logger log = LoggerFactory.getLogger(BackgroundJobManager.class);
    private static BackgroundJobManager instance;

    /** Bounded worker pool — jobs queue when all workers are busy. */
    private final ExecutorService workers;
    /** Watchdog pool for timeout enforcement and heartbeat ticks. */
    private final ScheduledExecutorService watchdog;
    /** All jobs we're currently tracking (terminal or running), for lookup. */
    private final ConcurrentHashMap<String, BackgroundJob> jobs = new ConcurrentHashMap<>();
    /** Observable live list of jobs — binds to UI. */
    private final ObservableList<BackgroundJob> liveJobs = FXCollections.observableArrayList();
    private volatile boolean shuttingDown = false;

    private BackgroundJobManager() {
        int workerCount = Math.max(4, Runtime.getRuntime().availableProcessors() * 2);
        AtomicInteger workerIdx = new AtomicInteger();
        this.workers = Executors.newFixedThreadPool(workerCount, r -> {
            Thread t = new Thread(r, "mta-job-worker-" + workerIdx.incrementAndGet());
            t.setDaemon(true);
            t.setPriority(Thread.NORM_PRIORITY - 1);
            return t;
        });
        this.watchdog = Executors.newScheduledThreadPool(2, r -> {
            Thread t = new Thread(r, "mta-job-watchdog");
            t.setDaemon(true);
            return t;
        });

        // Heartbeat tick every 10s — flushes persistent job state to H2 so
        // the recovery dialog can detect crashes on next launch. Was 2s,
        // which was 30x/min wake-ups for persistence-staleness that nobody
        // needed to be that fresh: if the app crashes between ticks, the
        // recovery dialog just shows the last-known state from up to 10s
        // prior. In practice no user cares about that granularity.
        watchdog.scheduleAtFixedRate(this::flushHeartbeats, 10, 10, TimeUnit.SECONDS);

        Runtime.getRuntime().addShutdownHook(new Thread(this::shutdown, "mta-job-shutdown"));
        log.info("BackgroundJobManager started with {} worker threads", workerCount);
    }

    public static synchronized BackgroundJobManager getInstance() {
        if (instance == null) instance = new BackgroundJobManager();
        return instance;
    }

    // ==================== Submission ====================

    /**
     * Submit a job to the worker pool. Returns a handle the caller can
     * observe (bind to progress) or cancel. The job also appears in the
     * existing OperationManager observable list, so the Operation Center
     * Panel and TaskTrayBar show it automatically.
     */
    public BackgroundJob submit(JobSpec spec) {
        Objects.requireNonNull(spec, "JobSpec");
        Objects.requireNonNull(spec.work, "JobSpec.work");
        if (shuttingDown) {
            throw new IllegalStateException("BackgroundJobManager is shutting down");
        }

        // Create the Operation and register it with OperationManager so it
        // appears in every existing UI consumer — no new rendering code needed.
        Operation op = new Operation(spec.name, spec.type);
        tagWithActiveAccount(op);

        // Add to OperationManager's observable list on FX thread (the common
        // consumer pattern for live ops).
        Platform.runLater(() -> {
            try {
                OperationManager.getInstance().getOperations().add(op);
            } catch (Exception e) {
                log.warn("Failed to register operation with OperationManager: {}", e.getMessage());
            }
        });

        // Construct the job first so the closure captured by the worker sees
        // a stable reference. Attach the Future after submission — the worker
        // doesn't need the future (only cancel() does), so racing is fine.
        BackgroundJob job = new BackgroundJob(op, spec);
        jobs.put(op.getId(), job);
        Future<?> f = workers.submit(() -> runJob(job, spec, op));
        job.attachFuture(f);
        Platform.runLater(() -> liveJobs.add(job));

        // Initial persistence row for persistent jobs so a crash before first
        // heartbeat still shows a recovery entry.
        if (spec.persistent) {
            persistRunning(job);
        }

        // Timeout watchdog — if set, schedule cancellation.
        if (spec.timeout != null) {
            Duration to = spec.timeout;
            watchdog.schedule(() -> {
                if (!job.isDone()) {
                    log.warn("Job '{}' exceeded timeout of {}, cancelling", spec.name, to);
                    Platform.runLater(() -> op.logWarn("Timeout exceeded — cancelling"));
                    job.cancel();
                }
            }, to.toMillis(), TimeUnit.MILLISECONDS);
        }

        return job;
    }

    // ==================== Worker body ====================

    private void runJob(BackgroundJob job, JobSpec spec, Operation op) {
        final JobContext ctx = new JobContext(op, job.getState());
        int attempt = 0;

        try {
            // Mark RUNNING in both the legacy Operation model and the new
            // observable ExecutionState (consumed by OperationRunnerView).
            Platform.runLater(() -> {
                op.setStatus(OperationStatus.RUNNING);
                op.setMessage("Running...");
            });
            job.getState().markRunning();

            JobResult result = null;

            // Retry loop — only wraps the work() call, not setup/teardown.
            int maxAttempts = 1 + Math.max(0, spec.retryOnTransient);
            while (attempt < maxAttempts) {
                attempt++;
                try {
                    if (attempt > 1) {
                        long backoff = Math.min(30, 2L * attempt) * 1000L;
                        ctx.logInfo("Retry " + (attempt - 1) + "/" + spec.retryOnTransient
                                + " after " + backoff + "ms");
                        Thread.sleep(backoff);
                        ctx.checkCancelled();
                    }
                    // Fail fast if the user cancelled between submit and actual
                    // dispatch (e.g. a queued job whose dialog was closed while
                    // waiting for an earlier job to finish).
                    ctx.checkCancelled();
                    result = spec.work.run(ctx);
                    break;
                } catch (CancelledException ce) {
                    throw ce;  // don't retry cancels
                } catch (Throwable t) {
                    if (!isTransient(t) || attempt >= maxAttempts) {
                        throw t;
                    }
                    ctx.logWarn("Transient error: " + t.getMessage());
                }
            }

            // Defensive default if work returned null.
            final JobResult finalResult = result != null ? result :
                    JobResult.success("Completed");
            job.setResult(finalResult);

            // Terminal state on FX thread — update BOTH the legacy Operation
            // and the new ExecutionState so every binding consumer lights up.
            Platform.runLater(() -> {
                op.setProgress(100);
                op.setEndTime(LocalDateTime.now());
                op.setMessage(finalResult.getMessage());
                switch (finalResult.getOutcome()) {
                    case SUCCESS -> op.setStatus(OperationStatus.COMPLETED);
                    case PARTIAL -> {
                        op.setStatus(OperationStatus.COMPLETED);
                        finalResult.getErrors().forEach(op::addError);
                    }
                    case FAILURE -> {
                        op.setStatus(OperationStatus.FAILED);
                        finalResult.getErrors().forEach(op::addError);
                    }
                }
            });
            if (finalResult.getOutcome() == JobResult.Outcome.FAILURE) {
                job.getState().markFailed(finalResult.getMessage());
            } else {
                job.getState().markCompleted(finalResult.getMessage());
            }
            persistTerminal(job, finalResult);

        } catch (CancelledException ce) {
            log.info("Job '{}' cancelled", spec.name);
            Platform.runLater(() -> {
                op.setStatus(OperationStatus.CANCELLED);
                op.setEndTime(LocalDateTime.now());
                op.setMessage("Cancelled");
            });
            job.getState().markCancelled();
            job.setResult(JobResult.failure("Cancelled"));
            persistTerminal(job, job.getResult());

        } catch (Throwable t) {
            log.error("Job '{}' failed with unexpected error", spec.name, t);
            Platform.runLater(() -> {
                op.setStatus(OperationStatus.FAILED);
                op.setEndTime(LocalDateTime.now());
                op.setMessage(t.getClass().getSimpleName() + ": " + t.getMessage());
                op.addError(rootCause(t));
                op.logError("Exception: " + rootCause(t));
            });
            job.getState().addError(t, null);
            job.getState().markFailed(t.getMessage());
            job.setResult(JobResult.failure(t.getMessage() != null ? t.getMessage() : "Error", t));
            persistTerminal(job, job.getResult());

        } finally {
            // Remove from live list so tray pill disappears, but keep in the
            // lookup map so history queries still work.
            Platform.runLater(() -> liveJobs.remove(job));
        }
    }

    // ==================== Transient error detection ====================

    /**
     * Best-effort classification of retry-worthy errors. Override in subclasses
     * or change here if your work functions use specific transient markers.
     */
    private static boolean isTransient(Throwable t) {
        if (t == null) return false;
        if (t instanceof java.io.IOException) return true;
        if (t instanceof java.net.SocketTimeoutException) return true;
        if (t instanceof java.util.concurrent.TimeoutException) return true;
        String name = t.getClass().getName();
        // AWS SDK throttling / network hiccups
        return name.contains("Throttling") || name.contains("RetryableException")
                || name.contains("SdkClientException");
    }

    private static String rootCause(Throwable t) {
        Throwable r = t;
        while (r.getCause() != null && r.getCause() != r) r = r.getCause();
        return r.getClass().getSimpleName() + ": " + (r.getMessage() != null ? r.getMessage() : "");
    }

    // ==================== Persistence (heartbeat + terminal) ====================

    private void flushHeartbeats() {
        try {
            DatabaseService db = DatabaseService.getInstance();
            if (db == null || !db.isInitialized()) return;
            for (BackgroundJob job : jobs.values()) {
                if (!job.getSpec().persistent) continue;
                if (job.isDone()) continue;
                persistRunning(job);
            }
        } catch (Exception e) {
            log.debug("Heartbeat flush failed: {}", e.getMessage());
        }
    }

    /** Current logged-in user's display username, or null if no session. */
    private static String currentUsernameSafe() {
        try { return com.agency.mtacontrol.security.UserSession.getInstance().getUsername(); }
        catch (Throwable t) { return null; }
    }

    private void persistRunning(BackgroundJob job) {
        try {
            DatabaseService db = DatabaseService.getInstance();
            if (db == null || !db.isInitialized()) return;
            OperationRepository repo = db.operations();
            OperationRepository.OperationRecord rec = new OperationRepository.OperationRecord();
            Operation op = job.getOperation();
            rec.id = op.getId();
            rec.name = op.getName();
            rec.type = op.getType().name();
            rec.status = "RUNNING"; // overwritten on terminal
            rec.startTime = op.getStartTime();
            rec.message = op.getMessage();
            rec.itemCount = op.getTotalItems();
            rec.successCount = Math.max(0, op.getProcessedItems() - op.getErrorCount());
            rec.errorCount = op.getErrorCount();
            // Populate username so the crash-recovery dialog can attribute
            // the interrupted op to the admin who started it. Was previously
            // left null — recovery showed "— / —" columns for user.
            rec.username = currentUsernameSafe();
            repo.save(rec);
        } catch (Exception e) {
            log.debug("persistRunning failed: {}", e.getMessage());
        }
    }

    private void persistTerminal(BackgroundJob job, JobResult result) {
        if (!job.getSpec().persistent) return;
        try {
            DatabaseService db = DatabaseService.getInstance();
            if (db == null || !db.isInitialized()) return;
            OperationRepository repo = db.operations();
            OperationRepository.OperationRecord rec = new OperationRepository.OperationRecord();
            Operation op = job.getOperation();
            rec.id = op.getId();
            rec.name = op.getName();
            rec.type = op.getType().name();
            rec.status = op.getStatus().name();
            rec.startTime = op.getStartTime();
            rec.endTime = op.getEndTime();
            rec.message = result != null ? result.getMessage() : op.getMessage();
            rec.itemCount = op.getTotalItems();
            rec.successCount = Math.max(0, op.getProcessedItems() - op.getErrorCount());
            rec.errorCount = op.getErrorCount();
            rec.username = currentUsernameSafe();
            if (result != null && !result.getErrors().isEmpty()) {
                rec.errors = new ArrayList<>(result.getErrors());
            }
            repo.save(rec);
        } catch (Exception e) {
            log.debug("persistTerminal failed: {}", e.getMessage());
        }
    }

    // ==================== Recovery (interrupted jobs on startup) ====================

    /**
     * Find jobs whose persisted status is still {@code RUNNING} when the app
     * starts up — those were interrupted by a crash. Returns the
     * {@link OperationRepository.OperationRecord}s so the recovery dialog can
     * display them and offer actions.
     */
    public List<OperationRepository.OperationRecord> findInterruptedFromLastSession() {
        try {
            DatabaseService db = DatabaseService.getInstance();
            if (db == null || !db.isInitialized()) return List.of();
            return db.operations().findByStatus("RUNNING", 20);
        } catch (Exception e) {
            log.debug("findInterruptedFromLastSession failed: {}", e.getMessage());
            return List.of();
        }
    }

    /**
     * Mark an interrupted persisted record as {@code INTERRUPTED} so it
     * doesn't appear again on next startup. Called by the recovery dialog
     * after the user decides what to do.
     */
    public void markInterrupted(String operationId) {
        try {
            DatabaseService db = DatabaseService.getInstance();
            if (db == null || !db.isInitialized()) return;
            OperationRepository repo = db.operations();
            OperationRepository.OperationRecord rec = repo.findById(operationId);
            if (rec != null) {
                rec.status = "INTERRUPTED";
                rec.endTime = LocalDateTime.now();
                if (rec.message == null || rec.message.isEmpty()) {
                    rec.message = "Interrupted by unexpected shutdown";
                }
                repo.save(rec);
            }
        } catch (Exception e) {
            log.debug("markInterrupted failed: {}", e.getMessage());
        }
    }

    // ==================== Lookup ====================

    public BackgroundJob get(String id) { return jobs.get(id); }
    public ObservableList<BackgroundJob> getLiveJobs() { return liveJobs; }

    /**
     * Exposes the bounded worker pool so legacy call sites (e.g., OperationManager)
     * can route their own {@code CompletableFuture.supplyAsync} calls through
     * the same named-daemon pool instead of the common ForkJoinPool.
     *
     * <p>This is the minimum-churn path for legacy code — you get bounded
     * execution, daemon threads, and readable thread dumps without migrating
     * to the full JobSpec API.
     */
    public ExecutorService getExecutor() {
        return workers;
    }

    // ==================== Shutdown ====================

    /**
     * Cancel all running jobs and wait briefly for workers to finish, then
     * force-terminate. Called automatically from the JVM shutdown hook.
     */
    public void shutdown() {
        if (shuttingDown) return;
        shuttingDown = true;
        log.info("BackgroundJobManager shutting down, cancelling {} live jobs", liveJobs.size());
        for (BackgroundJob job : new ArrayList<>(jobs.values())) {
            if (!job.isDone()) {
                try { job.cancel(); } catch (Exception ignored) {}
            }
        }
        workers.shutdown();
        watchdog.shutdown();
        try {
            if (!workers.awaitTermination(5, TimeUnit.SECONDS)) {
                workers.shutdownNow();
            }
        } catch (InterruptedException e) {
            workers.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }

    // ==================== Helpers ====================

    private static void tagWithActiveAccount(Operation op) {
        try {
            com.agency.mtacontrol.service.cloud.CloudAccountRegistry registry =
                    com.agency.mtacontrol.service.cloud.CloudAccountRegistry.getInstance();
            if (registry != null) {
                com.agency.mtacontrol.service.cloud.CloudAccount active = registry.getActiveAccount();
                if (active != null) {
                    op.setAccountId(active.getId());
                    op.setAccountName(active.getDisplayName());
                }
            }
        } catch (Exception ignored) {}
    }
}
