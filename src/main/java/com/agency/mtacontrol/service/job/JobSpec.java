package com.agency.mtacontrol.service.job;

import com.agency.mtacontrol.service.OperationManager.OperationType;

import java.time.Duration;

/**
 * Builder for submitting a background job to {@link BackgroundJobManager}.
 *
 * <p>Example:
 * <pre>
 *   BackgroundJob job = BackgroundJobManager.getInstance().submit(
 *       JobSpec.of("Renew 50 Elastic IPs")
 *           .category("aws")
 *           .type(OperationType.IP_RENEWAL)
 *           .timeout(Duration.ofMinutes(10))
 *           .retryOnTransient(3)
 *           .persistent(true)
 *           .work(ctx -&gt; {
 *               ctx.setPhase("Releasing old IPs");
 *               for (int i = 0; i &lt; ips.size(); i++) {
 *                   ctx.checkCancelled();
 *                   ctx.setProgress(i, ips.size());
 *                   releaseOne(ips.get(i));
 *               }
 *               return JobResult.success(ips.size() + " IPs renewed");
 *           })
 *   );
 * </pre>
 */
public class JobSpec {

    /** Functional work signature — receives a context and returns a result. */
    @FunctionalInterface
    public interface Work {
        JobResult run(JobContext ctx) throws Exception;
    }

    String name;
    String category = "general";
    OperationType type = OperationType.OTHER;
    Duration timeout;                    // null = no timeout
    int retryOnTransient = 0;            // 0 = no retry
    boolean persistent = false;          // write metadata+heartbeat to H2
    boolean resumable = false;           // declares this job supports resume
    String resumableJobClassName;        // reconstruct on resume
    Work work;

    private JobSpec(String name) {
        this.name = name;
    }

    public static JobSpec of(String name) {
        return new JobSpec(name);
    }

    /** Free-form category tag (e.g. "aws", "pmta", "dns") — used for filtering. */
    public JobSpec category(String category) {
        this.category = category != null ? category : "general";
        return this;
    }

    public JobSpec type(OperationType type) {
        this.type = type != null ? type : OperationType.OTHER;
        return this;
    }

    /** Maximum wall-clock time before the job manager interrupts the worker. */
    public JobSpec timeout(Duration timeout) {
        this.timeout = timeout;
        return this;
    }

    /**
     * Number of automatic retries on transient errors (wrapped via the
     * existing ResilientExecutor). Fatal errors never retry.
     */
    public JobSpec retryOnTransient(int retries) {
        this.retryOnTransient = Math.max(0, retries);
        return this;
    }

    /**
     * Persist this job's metadata + heartbeat to H2 so on next launch the
     * recovery dialog can show "was running when app stopped".
     */
    public JobSpec persistent(boolean persistent) {
        this.persistent = persistent;
        return this;
    }

    /**
     * Declare this job supports {@link ResumableJob}-style restart. Requires
     * that the work function reads {@code ctx.getResumeFromStep()} and skips
     * already-completed steps.
     */
    public JobSpec resumable(boolean resumable) {
        this.resumable = resumable;
        return this;
    }

    /** FQN of the ResumableJob class — used to reconstruct on restart. */
    public JobSpec resumableJobClass(String className) {
        this.resumableJobClassName = className;
        return this;
    }

    public JobSpec work(Work work) {
        this.work = work;
        return this;
    }
}
