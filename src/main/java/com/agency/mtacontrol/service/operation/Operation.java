package com.agency.mtacontrol.service.operation;

import com.agency.mtacontrol.service.job.JobContext;
import javafx.scene.Node;

import java.util.List;
import java.util.function.Consumer;

/**
 * Universal contract every long-running operation implements. This is the
 * keystone of the Pattern-3 architecture: the UI ({@code OperationRunnerView})
 * knows NOTHING about specific operations — it just renders whatever the
 * {@link Operation} declares via this interface.
 *
 * <h2>Why this exists</h2>
 * Before this, every dialog built its own layout, its own execution loop,
 * its own progress reporting, its own error panel. 20+ dialogs → 20+
 * divergent styles. By collapsing "what an operation needs" into a single
 * interface, every new operation becomes:
 *
 * <pre>
 *     public class MyOp implements Operation&lt;MyInput, MyResult&gt; {
 *         public OperationMetadata getMetadata() { ... }
 *         public Plan plan(MyInput input, JobContext ctx) { ... }
 *         public MyResult execute(MyInput input, JobContext ctx) { ... }
 *     }
 * </pre>
 *
 * And the dialog that hosts it shrinks to five lines:
 * <pre>
 *     new Dialog&lt;&gt;().getDialogPane()
 *         .setContent(new OperationRunnerView&lt;&gt;(new MyOp(), defaultInput));
 * </pre>
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>{@link #getMetadata()} — static, cheap, returns immutable data.</li>
 *   <li>{@link #getPhases()} — declare ahead of time so the stepper can
 *       render them; the work function advances the current phase via
 *       {@code ctx.getState().setCurrentPhase(...)}.</li>
 *   <li>{@link #getTargets(Object)} — optional. If non-null/non-empty,
 *       the runner view shows a per-target live table so users see the
 *       status of every individual IP/server/domain.</li>
 *   <li>{@link #plan(Object, JobContext)} — MUST have zero side effects.
 *       Returns a {@link Plan} preview the user reviews before Execute.</li>
 *   <li>{@link #execute(Object, JobContext)} — the real work. Pushes
 *       progress/log/targets/errors into {@code ctx.getState()}. Throws
 *       {@code CancelledException} if {@code ctx.isCancelled()} returns
 *       true (via {@code ctx.checkCancelled()}).</li>
 *   <li>{@link #retry(Object, List, JobContext)} — optional. Re-runs only
 *       the targets the user selected (failed-only button).</li>
 * </ul>
 *
 * @param <I> input type — the configuration the user chose in the input form
 * @param <O> output/result type — structured result of the execution
 */
public interface Operation<I, O> {

    /** Static metadata driving header chrome + confirmation prompts. */
    OperationMetadata getMetadata();

    /**
     * Declare the phases this op goes through. Defaults to a single-phase
     * operation (no stepper shown by the runner view).
     */
    default List<Phase> getPhases() {
        return List.of(Phase.single());
    }

    /**
     * Optional per-item targets so the runner view can show a live table.
     * Return {@code null} or empty list for single-shot ops.
     *
     * <p>Called BEFORE execute — typically a cheap query (e.g. list the IPs
     * that will be affected). The returned targets start in QUEUED state
     * and transition to RUNNING/SUCCESS/FAILED as execute progresses.
     */
    default List<Target> getTargets(I input) {
        return null;
    }

    /**
     * Build a dry-run preview of what execute() will do. MUST be read-only —
     * no API writes, no file changes, no DNS mutations, nothing. If your
     * operation genuinely cannot preview without side effects, return a
     * summary-only plan: {@code Plan.ofSummary("This op cannot be previewed")}.
     */
    Plan plan(I input, JobContext ctx) throws Exception;

    /**
     * Run the operation. The work function pushes updates into
     * {@code ctx.getState()} — log lines, progress, per-target transitions,
     * errors. Call {@code ctx.checkCancelled()} at every natural breakpoint.
     *
     * @return typed result the runner view/caller can inspect
     */
    O execute(I input, JobContext ctx) throws Exception;

    /**
     * Optional: rerun only the specified failed targets. Called when the
     * user clicks "Retry Failed" after a partial failure. Default throws —
     * operations that support selective retry override this.
     */
    default O retry(I input, List<Target> failedOnly, JobContext ctx) throws Exception {
        throw new UnsupportedOperationException("This operation does not support retry");
    }

    /**
     * Optional human-readable summary message shown in the runner view's
     * summary pane when the operation completes successfully. Default returns
     * the result's {@code toString()}.
     */
    default String renderSummary(O result) {
        return result != null ? result.toString() : "Completed";
    }

    // ==================== Optional UI slots ====================
    //
    // These default to null and let specialized operations (DKIM, SPF/DMARC,
    // SetPtr, renewal…) inject domain-specific UI into OperationRunnerView
    // without bloating the core runner. Ops that only need the generic
    // header/stepper/targets/log flow override nothing.

    /**
     * Build a pre-execute configuration form. The runner inserts the returned
     * node directly above the phase stepper during {@code CONFIGURE} mode.
     * The form is responsible for wiring its own controls and invoking
     * {@code onInputChanged.accept(newInput)} whenever the user edits a field,
     * so the runner always holds a fresh input when Plan/Execute is clicked.
     *
     * <p>Return {@code null} (default) to skip — callers can still use
     * {@link com.agency.mtacontrol.service.operation.view.OperationRunnerView#setInputPane(Node)}
     * for externally-built forms.
     *
     * @param initialInput   the input the runner was constructed with
     * @param onInputChanged callback the form invokes on every edit
     */
    default Node buildInputPane(I initialInput, Consumer<I> onInputChanged) {
        return null;
    }

    /**
     * Build an artifact pane that binds to the live {@link ExecutionState}
     * and renders operation-specific output produced mid-execution (DKIM
     * DNS TXT records, SPF/DMARC diffs, renewal before/after tables, …).
     *
     * <p>The pane is constructed once and added to the runner layout below
     * the stats bar. It should listen to {@code state.getArtifacts()} via a
     * {@link javafx.collections.MapChangeListener} and reveal itself (set
     * visible/managed) when the key of interest appears. Starts hidden.
     *
     * <p>Return {@code null} (default) to skip the slot entirely.
     */
    default Node buildArtifactPane(ExecutionState state) {
        return null;
    }

    /**
     * Build a terminal result pane displayed after the operation transitions
     * to a terminal state (COMPLETED / FAILED / CANCELLED). Typically a
     * summary card with counts + a "View details" affordance.
     *
     * <p>Return {@code null} (default) — the runner falls back to the
     * {@link #renderSummary(Object)} string for simple ops.
     */
    default Node buildResultPane(O result) {
        return null;
    }

    /**
     * Build a custom per-target table that replaces the default
     * {@code LiveTargetTable} in the runner's body split. Return {@code null}
     * (default) to use the built-in table; return a non-null node to take
     * over the left side of the split with a domain-specific layout
     * (e.g. IP-renewal's before/after columns bound to
     * {@link Target#getAttributes()}).
     *
     * <p>The returned node is typically a {@code TableView<Target>} bound to
     * {@code state.getTargets()} plus {@code MapChangeListener}s on each
     * target's attribute map for live column updates.
     */
    default Node buildTargetTable(ExecutionState state) {
        return null;
    }

    /**
     * Escape hatch for specialized ops whose layout cannot coexist with the
     * standard {@code SplitPane(LiveTargetTable | LogConsoleView)} body. When
     * this returns {@code false}, the runner hides its default body and lets
     * the operation's {@link #buildArtifactPane(ExecutionState)} own the full
     * content region. The log console is still available via a drawer the
     * runner renders automatically, so no functionality is lost.
     *
     * <p>Use this for SetPtr's grouped-by-group target view, renewal's
     * before/after table, etc. Default: {@code true} (use standard body).
     */
    default boolean wantsSplitBody() {
        return true;
    }

    /**
     * If {@code false}, the log console is moved from the split-pane's right
     * side into the bottom collapsible drawer, and the target table gets the
     * full dialog width. Useful when the operation provides a rich custom
     * target table with many columns (renewal, SPF/DMARC) where a 30%
     * horizontal strip isn't enough.
     *
     * <p>Default {@code true} — the log stays in the side split pane.
     */
    default boolean wantsLogInSplit() {
        return true;
    }
}
