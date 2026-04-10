package com.agency.mtacontrol.service.job;

import java.util.List;

/**
 * Opt-in interface for jobs that support safe resume across restart.
 *
 * <p>Implementing this interface means the job author has:
 * <ol>
 *   <li>Broken the work into discrete idempotent steps ({@link JobStep})</li>
 *   <li>Provided an {@link JobStep#isAlreadyDone} verification that can
 *       cheaply check external state to see if a step was already applied</li>
 *   <li>Ensured each step uses idempotency tokens where available (AWS SDK's
 *       {@code ClientRequestToken}, Azure's ETag, etc.) so retrying an
 *       in-flight step doesn't create duplicates</li>
 * </ol>
 *
 * <p>On restart, {@link BackgroundJobManager} can re-submit the job and its
 * work function will walk through {@code getSteps()}, calling
 * {@code isAlreadyDone} on each until it finds the first step that still
 * needs to run — then execute forward from there.
 *
 * <p>This is an opt-in pattern: most jobs are fine with the "Strategy A"
 * safe-by-default behavior (persist state, show recovery dialog, let the
 * user decide). Only long-running multi-step workflows where re-running
 * from scratch is painful should implement ResumableJob.
 */
public interface ResumableJob {

    /**
     * Returns the ordered list of idempotent steps that comprise this job.
     * Called at job construction AND on resume — must return the same list
     * given the same job state.
     */
    List<JobStep> getSteps();

    /**
     * Execute this job. The default implementation walks the step list and
     * skips steps where {@link JobStep#isAlreadyDone} returns true, so
     * custom implementations are rarely needed.
     */
    default JobResult run(JobContext ctx) throws Exception {
        List<JobStep> steps = getSteps();
        int total = steps.size();
        int executed = 0;
        int skipped = 0;

        for (int i = 0; i < total; i++) {
            ctx.checkCancelled();
            JobStep step = steps.get(i);
            ctx.setPhase("Step " + (i + 1) + "/" + total + ": " + step.getName());
            ctx.setProgress(i, total);

            // Verify external state — skip if already done.
            if (step.isAlreadyDone(ctx)) {
                ctx.logInfo("Skipping '" + step.getName() + "' — already completed");
                skipped++;
                continue;
            }

            // Run the step. Any exception propagates and terminates the job.
            step.execute(ctx);
            executed++;
        }

        ctx.setProgress(1.0);
        return JobResult.success("Completed " + executed + " step(s), skipped "
                + skipped + " already-done step(s)");
    }
}
