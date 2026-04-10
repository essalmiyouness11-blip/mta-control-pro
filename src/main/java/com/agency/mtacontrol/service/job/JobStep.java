package com.agency.mtacontrol.service.job;

/**
 * One idempotent step of a {@link ResumableJob}. Pairs a unit of work with
 * an "is this already done?" check that the job manager can call on resume
 * to skip steps that completed before the crash.
 *
 * <p>Construction patterns:
 * <pre>
 * // Simple lambda form
 * JobStep step = JobStep.of("release-old-ips",
 *     ctx -&gt; awsClient.releaseAddresses(allocationIds),
 *     ctx -&gt; awsClient.allReleased(allocationIds));
 *
 * // Subclass for stateful steps
 * class AllocateStep implements JobStep {
 *     public String getName() { return "allocate-new-ips"; }
 *     public boolean isAlreadyDone(JobContext ctx) {
 *         return awsClient.describeAddressesByTag(idempotencyKey).size() == count;
 *     }
 *     public void execute(JobContext ctx) {
 *         newIps = awsClient.allocateAddresses(count, idempotencyKey);
 *     }
 * }
 * </pre>
 *
 * <p><b>The golden rule:</b> both {@code execute()} and {@code isAlreadyDone()}
 * must be pure functions of external state (the AWS account, the DNS zone,
 * the server filesystem). They must NOT depend on transient in-memory state
 * that a crash would destroy.
 */
public interface JobStep {

    /** Human-readable step name shown in the UI ("Release old IPs"). */
    String getName();

    /**
     * Cheap check that returns true if this step's effect is already present
     * in the external system. Called before {@link #execute} on resume so
     * already-completed steps are skipped.
     *
     * <p>Implementations should be read-only and avoid expensive API calls
     * where possible. If the check itself is uncertain, return false and
     * let {@code execute} handle the idempotency (e.g. via an AWS SDK
     * {@code ClientRequestToken}).
     *
     * <p>The default implementation returns false, meaning the step always
     * runs — use this for genuinely non-idempotent steps where resume
     * isn't possible.
     */
    default boolean isAlreadyDone(JobContext ctx) {
        return false;
    }

    /** Run the step. Any thrown exception terminates the enclosing job. */
    void execute(JobContext ctx) throws Exception;

    // ==================== Lambda factory ====================

    @FunctionalInterface
    interface StepWork {
        void run(JobContext ctx) throws Exception;
    }

    @FunctionalInterface
    interface DoneCheck {
        boolean isDone(JobContext ctx);
    }

    /**
     * Build a JobStep from two lambdas. Useful when the step is stateless
     * enough to inline.
     */
    static JobStep of(String name, StepWork execute, DoneCheck doneCheck) {
        return new JobStep() {
            @Override public String getName() { return name; }
            @Override public boolean isAlreadyDone(JobContext ctx) {
                return doneCheck != null && doneCheck.isDone(ctx);
            }
            @Override public void execute(JobContext ctx) throws Exception {
                execute.run(ctx);
            }
        };
    }

    /** Convenience: build a non-resumable step (always runs on resume). */
    static JobStep of(String name, StepWork execute) {
        return of(name, execute, null);
    }
}
