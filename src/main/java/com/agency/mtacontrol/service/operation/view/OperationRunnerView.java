package com.agency.mtacontrol.service.operation.view;

import com.agency.mtacontrol.service.OperationManager;
import com.agency.mtacontrol.service.job.BackgroundJob;
import com.agency.mtacontrol.service.job.BackgroundJobManager;
import com.agency.mtacontrol.service.job.JobSpec;
import com.agency.mtacontrol.service.operation.ExecutionState;
import com.agency.mtacontrol.service.operation.Operation;
import com.agency.mtacontrol.service.operation.OperationMetadata;
import com.agency.mtacontrol.service.operation.Plan;
import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SplitPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import java.time.Duration;
import java.util.List;
import java.util.function.Consumer;

/**
 * The universal "run an operation" surface — one view that handles every
 * long-running workflow in the app. This is the keystone of the
 * Pattern-3 architecture described in the design discussion:
 *
 * <h2>Sections</h2>
 * <ol>
 *   <li><b>Header</b> — category-colored title + icon + danger badge from
 *       {@link OperationMetadata}</li>
 *   <li><b>Input pane</b> (optional) — caller-supplied form for the op's
 *       configuration. Null if the op has no input.</li>
 *   <li><b>Phase stepper</b> — hidden until the op declares phases</li>
 *   <li><b>Stats bar</b> — overall progress + counters + elapsed/ETA</li>
 *   <li><b>Body</b> — split pane with {@link LiveTargetTable} on the left
 *       and {@link LogConsoleView} on the right. Single pane if the op
 *       has no targets.</li>
 *   <li><b>Error list</b> — auto-shown when errors accumulate</li>
 *   <li><b>Action bar</b> — Plan / Execute / Cancel / Retry Failed / Close</li>
 * </ol>
 *
 * <h2>Lifecycle</h2>
 * The runner view has three modes:
 * <ul>
 *   <li><b>Configure</b> — user adjusts the input, clicks Plan or Execute.</li>
 *   <li><b>Preview</b> — shows the {@link Plan} returned from
 *       {@code operation.plan()}. User reviews and confirms.</li>
 *   <li><b>Execute</b> — bound to a running {@link BackgroundJob}'s
 *       {@link ExecutionState}. User watches live progress, can cancel.</li>
 * </ul>
 *
 * <h2>Binding</h2>
 * All sub-views bind via {@code bind(state)} — the dialog close doesn't
 * destroy state. The Activity Center can bind the same state to show the
 * running op in its Active tab, and the history view can rehydrate a
 * terminal {@link ExecutionState} for replay.
 *
 * @param <I> operation input type
 * @param <O> operation result type
 */
public class OperationRunnerView<I, O> extends VBox {

    public enum Mode { CONFIGURE, PREVIEW, EXECUTE, DONE }

    private final Operation<I, O> operation;
    private final OperationMetadata metadata;
    private I currentInput;

    // ==================== View state ====================
    private Mode mode = Mode.CONFIGURE;
    private BackgroundJob currentJob;
    private ExecutionState boundState;

    // ==================== Sub-views ====================
    private final VBox headerBox;
    private final StackPane contentSwap;
    private final PhaseStepperView phaseStepper;
    private final StatsBarView statsBar;
    private final LogConsoleView logConsole;
    private final LiveTargetTable targetTable;
    /** Retained so {@code bindState()} can swap in a custom target view when the op provides one. */
    private final SplitPane bodySplit;
    private final ErrorListView errorList;
    private final HBox actionBar;

    // ==================== Slot holders (Phase-1 runner extension) ====================
    //
    // Managed containers that host Operation-supplied custom panes. Each
    // holder is added to the VBox upfront but starts hidden/unmanaged; the
    // operation's buildInputPane / buildArtifactPane / buildResultPane
    // populates them. This keeps the layout stable (no mid-flight structural
    // reshuffles) while letting specialized ops inject domain UI.
    private final StackPane inputPaneHolder;
    private final StackPane artifactHolder;
    private final StackPane resultHolder;
    /** Collapsible drawer shown when wantsSplitBody() is false — keeps the log reachable. */
    private final javafx.scene.control.TitledPane logDrawer;

    // ==================== Action buttons ====================
    private final Button planBtn;
    private final Button executeBtn;
    private final Button cancelBtn;
    private final Button pauseBtn;
    private final Button resumeBtn;
    private final Button retryFailedBtn;
    private final Button closeBtn;

    // ==================== Optional caller hooks ====================
    private Node inputPane;  // caller-supplied form for configuring input
    private Consumer<O> onComplete;

    public OperationRunnerView(Operation<I, O> operation, I initialInput) {
        this.operation = operation;
        this.metadata = operation.getMetadata();
        this.currentInput = initialInput;

        setSpacing(0);
        setFillWidth(true);
        getStyleClass().add("operation-runner-view");

        // ========== Header ==========
        headerBox = buildHeader();

        // ========== Input slot holder ==========
        // Starts hidden; populated either by setInputPane(Node) (legacy) or
        // by the operation's buildInputPane() during CONFIGURE mode.
        inputPaneHolder = new StackPane();
        inputPaneHolder.getStyleClass().add("runner-input-pane");
        inputPaneHolder.setVisible(false);
        inputPaneHolder.setManaged(false);
        VBox.setVgrow(inputPaneHolder, Priority.NEVER);

        // Let the operation supply its own form up front.
        Node opInput = operation.buildInputPane(currentInput, this::setInput);
        if (opInput != null) {
            inputPaneHolder.getChildren().setAll(opInput);
            inputPaneHolder.setVisible(true);
            inputPaneHolder.setManaged(true);
        }

        // ========== Phase stepper (only visible for multi-phase ops) ==========
        phaseStepper = new PhaseStepperView();

        // ========== Stats bar ==========
        statsBar = new StatsBarView();
        statsBar.setVisible(false);
        statsBar.setManaged(false);

        // ========== Artifact slot holder ==========
        // Populated lazily during bindState() so the artifact pane can bind
        // to the live ExecutionState. Specialized ops (DKIM DNS records,
        // SetPtr group view, renewal before/after table) inject their
        // custom node here.
        artifactHolder = new StackPane();
        artifactHolder.getStyleClass().add("runner-artifact-pane");
        artifactHolder.setVisible(false);
        artifactHolder.setManaged(false);
        VBox.setVgrow(artifactHolder, Priority.NEVER);

        // ========== Body — log + target table ==========
        logConsole = new LogConsoleView();
        targetTable = new LiveTargetTable();

        // The runner always starts with the default LiveTargetTable on the
        // left. If the operation supplies a custom target view via
        // buildTargetTable(state), bindState() swaps it in below — doing the
        // swap there (not here) means the custom view can bind directly to
        // the live ExecutionState without an awkward second-pass rebinding.
        // The body split keeps the targets table. Log moves to the bottom
        // drawer below so it's always visible regardless of split divider.
        // Targets table gets a sensible minimum so it doesn't collapse when
        // the log drawer is expanded with lots of lines.
        SplitPane bodySplit = new SplitPane();
        bodySplit.getStyleClass().add("operation-runner-body");
        bodySplit.getItems().add(targetTable);
        targetTable.setMinHeight(220);
        VBox.setVgrow(bodySplit, Priority.ALWAYS);
        this.bodySplit = bodySplit;

        contentSwap = new StackPane();
        contentSwap.setPadding(new Insets(0));
        VBox.setVgrow(contentSwap, Priority.SOMETIMES);
        contentSwap.getChildren().add(bodySplit);

        // Log drawer: always-visible bottom panel, expanded by default. Uses
        // Priority.ALWAYS so it claims any remaining vertical space — the
        // dialog previously had a blank white gap below the targets because
        // SOMETIMES priority isn't enough to win against a fixed-size
        // sibling. ALWAYS forces it to fill, which is what users expect from
        // a streaming log panel.
        // Custom graphic in the TitledPane header: icon + label + live count.
        org.kordamp.ikonli.javafx.FontIcon logIcon = new org.kordamp.ikonli.javafx.FontIcon(
                org.kordamp.ikonli.fontawesome5.FontAwesomeSolid.TERMINAL);
        logIcon.setIconSize(12);
        logIcon.setIconColor(javafx.scene.paint.Color.web(AppTheme.textSecondary()));
        javafx.scene.control.Label logTitleLabel = new javafx.scene.control.Label("Execution log");
        logTitleLabel.setStyle("-fx-font-size: 12px; -fx-font-weight: 700; -fx-text-fill: "
                + AppTheme.textPrimary() + ";");
        javafx.scene.layout.Region drawerSpacer = new javafx.scene.layout.Region();
        HBox.setHgrow(drawerSpacer, Priority.ALWAYS);
        javafx.scene.control.Label logLiveBadge = new javafx.scene.control.Label("LIVE");
        logLiveBadge.setStyle("-fx-font-size: 9px; -fx-font-weight: 800; "
                + "-fx-background-color: " + AppTheme.DANGER + "; "
                + "-fx-text-fill: white; "
                + "-fx-padding: 2 6 2 6; -fx-background-radius: 8;");
        HBox drawerHeader = new HBox(8, logIcon, logTitleLabel, drawerSpacer, logLiveBadge);
        drawerHeader.setAlignment(Pos.CENTER_LEFT);
        drawerHeader.setMinWidth(0);
        drawerHeader.setMaxWidth(Double.MAX_VALUE);
        // The TitledPane chevron + this graphic share the header row.
        logDrawer = new javafx.scene.control.TitledPane();
        logDrawer.setGraphic(drawerHeader);
        // Make the graphic expand horizontally with the pane so the LIVE pill
        // hugs the right edge.
        drawerHeader.prefWidthProperty().bind(
                logDrawer.widthProperty().subtract(40));
        logDrawer.setContent(logConsole);
        logDrawer.setExpanded(true);
        logDrawer.setCollapsible(true);
        logDrawer.setAnimated(true);
        logDrawer.getStyleClass().add("runner-log-drawer");
        logConsole.setMinHeight(180);
        logDrawer.setMinHeight(220);
        VBox.setVgrow(logDrawer, Priority.ALWAYS);
        // Op-specific overrides still work: ops that explicitly disown the
        // split body (renewal wizard's custom grouped view) hide contentSwap
        // and rely on the drawer.
        if (!operation.wantsSplitBody()) {
            contentSwap.setVisible(false);
            contentSwap.setManaged(false);
        }

        // ========== Result slot holder ==========
        // Revealed when the operation transitions to a terminal state with
        // a non-null buildResultPane() result.
        resultHolder = new StackPane();
        resultHolder.getStyleClass().add("runner-result-pane");
        resultHolder.setVisible(false);
        resultHolder.setManaged(false);
        VBox.setVgrow(resultHolder, Priority.NEVER);

        // ========== Error list (collapsible, auto-show on errors) ==========
        errorList = new ErrorListView();

        // ========== Action bar ==========
        planBtn = buildPrimaryButton(metadata.getPlanLabel(), FontAwesomeSolid.EYE);
        executeBtn = buildPrimaryButton(metadata.getActionLabel(),
                metadata.getDanger() == OperationMetadata.Danger.DESTRUCTIVE
                        ? FontAwesomeSolid.EXCLAMATION_TRIANGLE : FontAwesomeSolid.PLAY);
        cancelBtn = buildGhostButton("Cancel", FontAwesomeSolid.BAN);
        pauseBtn = buildGhostButton("Pause", FontAwesomeSolid.PAUSE);
        resumeBtn = buildGhostButton("Resume", FontAwesomeSolid.PLAY);
        retryFailedBtn = buildGhostButton("Retry Failed Targets", FontAwesomeSolid.REDO);
        Button runAgainBtn = buildGhostButton("Run Again", FontAwesomeSolid.SYNC);
        Button exportBtn = buildGhostButton("Export CSV", FontAwesomeSolid.FILE_EXPORT);
        closeBtn = buildGhostButton("Close", null);

        styleExecuteButtonForDanger();

        planBtn.setOnAction(e -> runPlan());
        executeBtn.setOnAction(e -> runExecute());
        cancelBtn.setOnAction(e -> {
            if (currentJob == null) return;
            // For DESTRUCTIVE / CAUTION operations, require a typed confirmation
            // before tearing down an in-flight job. The renewal/release flows
            // can leave AWS in a half-state if cancelled mid-Phase 2 (Release)
            // or mid-Phase 3 (Allocate); the typed gate forces the user to
            // pause and acknowledge that risk instead of clicking through it.
            OperationMetadata.Danger dangerLevel =
                    metadata != null ? metadata.getDanger() : OperationMetadata.Danger.NORMAL;
            boolean dangerous = dangerLevel == OperationMetadata.Danger.DESTRUCTIVE
                    || dangerLevel == OperationMetadata.Danger.CAUTION;
            boolean midFlight = boundState != null
                    && boundState.getStatus() == ExecutionState.Status.RUNNING;
            if (dangerous && midFlight) {
                if (!confirmDestructiveCancel()) return;
            }
            currentJob.cancel();
        });
        pauseBtn.setOnAction(e -> {
            if (currentJob != null) currentJob.pause();
            refreshControlVisibility();
        });
        resumeBtn.setOnAction(e -> {
            if (currentJob != null) currentJob.resume();
            refreshControlVisibility();
        });
        retryFailedBtn.setOnAction(e -> runRetryFailed());
        runAgainBtn.setOnAction(e -> runExecute());
        exportBtn.setOnAction(e -> exportResults());
        closeBtn.setOnAction(e -> closeRequested());

        // Hide pause/resume by default — they toggle based on current job state.
        pauseBtn.setVisible(false); pauseBtn.setManaged(false);
        resumeBtn.setVisible(false); resumeBtn.setManaged(false);
        pauseBtn.setTooltip(new javafx.scene.control.Tooltip(
                "Pause the operation — worker stops at the next safe checkpoint"));
        resumeBtn.setTooltip(new javafx.scene.control.Tooltip("Resume a paused operation"));

        // Tooltips for clarity
        retryFailedBtn.setTooltip(new javafx.scene.control.Tooltip(
                "Re-run only the targets that failed — successful targets are kept"));
        runAgainBtn.setTooltip(new javafx.scene.control.Tooltip(
                "Re-run the entire operation with the same input"));
        exportBtn.setTooltip(new javafx.scene.control.Tooltip(
                "Export target results and log to CSV file"));

        actionBar = new HBox(AppTheme.SPACING_SM);
        actionBar.setAlignment(Pos.CENTER_RIGHT);
        actionBar.setPadding(new Insets(10, 14, 10, 14));
        actionBar.getStyleClass().add("operation-runner-action-bar");
        Region actionSpacer = new Region();
        HBox.setHgrow(actionSpacer, Priority.ALWAYS);
        actionBar.getChildren().addAll(actionSpacer, exportBtn, retryFailedBtn,
                runAgainBtn, pauseBtn, resumeBtn, cancelBtn, planBtn, executeBtn, closeBtn);

        // Final layout order:
        //   header → (input slot) → phase stepper → stats bar → (artifact slot)
        //     → body split (contentSwap) → (log drawer, only when !wantsSplitBody)
        //     → (result slot) → error list → action bar
        getChildren().addAll(
                headerBox,
                inputPaneHolder,
                phaseStepper,
                statsBar,
                artifactHolder,
                contentSwap,
                logDrawer,
                resultHolder,
                errorList,
                actionBar);

        applyMode(Mode.CONFIGURE);

        // Keyboard shortcuts (Linear/VS Code pattern)
        setOnKeyPressed(e -> {
            switch (e.getCode()) {
                case ESCAPE -> {
                    if (mode == Mode.DONE || mode == Mode.CONFIGURE) closeBtn.fire();
                    else if (mode == Mode.EXECUTE) cancelBtn.fire();
                }
                case ENTER -> {
                    if (mode == Mode.CONFIGURE) executeBtn.fire();
                }
                default -> {}
            }
            // Ctrl+E toggles log drawer
            if (e.isControlDown() && e.getCode() == javafx.scene.input.KeyCode.E && logDrawer != null) {
                logDrawer.setExpanded(!logDrawer.isExpanded());
            }
        });
        setFocusTraversable(true);

        // Defensive stylesheet load — the launcher (OperationLaunchSupport)
        // adds aws-theme.css to its scene, but some entry points construct
        // OperationRunnerView directly without going through the launcher
        // (e.g. embedded preview, future detach-to-tab). Without aws-theme,
        // .log-console renders with no background → white-on-white text →
        // users see an empty panel and assume nothing's running. Idempotent:
        // we only add if missing.
        sceneProperty().addListener((obs, oldS, ns) -> {
            if (ns == null) return;
            try {
                String aws = getClass().getResource("/css/aws-theme.css").toExternalForm();
                if (!ns.getStylesheets().contains(aws)) ns.getStylesheets().add(aws);
            } catch (Exception ignored) {}
            try {
                String table = getClass().getResource("/css/table-styles.css").toExternalForm();
                if (!ns.getStylesheets().contains(table)) ns.getStylesheets().add(table);
            } catch (Exception ignored) {}
        });

        // Hook into Stage close (X button, Alt+F4, OS close menu) so the
        // window X doesn't orphan a running AWS job. Waits until attached
        // to a Scene because the Window isn't known at construction time.
        sceneProperty().addListener((obs, oldScene, newScene) -> {
            if (newScene == null) return;
            newScene.windowProperty().addListener((o2, oldW, newW) -> {
                if (newW instanceof javafx.stage.Stage stage) {
                    stage.addEventFilter(javafx.stage.WindowEvent.WINDOW_CLOSE_REQUEST, ev -> {
                        // If running, confirm + cancel. We do NOT consume the
                        // event — the user asked to close, we respect that,
                        // we just make sure the worker stops too.
                        if (mode == Mode.EXECUTE && currentJob != null && !currentJob.isDone()) {
                            try { currentJob.cancel(); } catch (Exception ignored) {}
                        }
                    });
                }
            });
        });
    }

    /**
     * Confirmation gate before cancelling a DESTRUCTIVE / CAUTION-class
     * operation that's currently running. Single Yes/No prompt — no typed
     * input — but the message explicitly warns that a partially-mutated
     * phase will be left in its current state. Simple enough for routine
     * use, prominent enough that an accidental click on Cancel doesn't
     * silently abort.
     *
     * @return true if the user confirmed and cancel should proceed
     */
    private boolean confirmDestructiveCancel() {
        javafx.scene.control.Alert dlg = new javafx.scene.control.Alert(
                javafx.scene.control.Alert.AlertType.CONFIRMATION);
        dlg.setTitle("Cancel destructive operation?");
        dlg.setHeaderText("Cancelling now may leave AWS in a half-state");
        dlg.setContentText(
                "This is a destructive operation. If a phase has already partially mutated "
              + "AWS (e.g. some IPs released but not yet re-allocated), cancelling here "
              + "will leave those resources in their current state.\n\nCancel anyway?");
        javafx.scene.control.ButtonType yes = new javafx.scene.control.ButtonType(
                "Cancel operation",
                javafx.scene.control.ButtonBar.ButtonData.YES);
        javafx.scene.control.ButtonType no = new javafx.scene.control.ButtonType(
                "Keep running",
                javafx.scene.control.ButtonBar.ButtonData.NO);
        dlg.getButtonTypes().setAll(no, yes);
        if (getScene() != null && getScene().getWindow() != null) {
            dlg.initOwner(getScene().getWindow());
        }
        return dlg.showAndWait().map(b -> b == yes).orElse(false);
    }

    /**
     * Unified close path — cancels any in-flight work first, then closes the
     * owning Stage. Called by the Close button, ESC in DONE/CONFIGURE mode,
     * and (indirectly) by the Stage close-request filter above.
     */
    private void closeRequested() {
        if (mode == Mode.EXECUTE && currentJob != null && !currentJob.isDone()) {
            try { currentJob.cancel(); } catch (Exception ignored) {}
        }
        if (getScene() != null && getScene().getWindow() instanceof javafx.stage.Stage s) {
            s.close();
        }
    }

    // ==================== Optional configuration ====================

    /**
     * Install an input form above the execution body. The caller builds
     * whatever form they need (text fields, combo boxes, etc.) and wires
     * it to produce the {@code I} input that will be passed to plan/execute.
     *
     * <p>This is the legacy path for externally-built forms. Operations that
     * own their form should override
     * {@link Operation#buildInputPane(Object, java.util.function.Consumer)}
     * instead — the runner picks that up automatically during construction.
     * Both paths funnel into the same {@link #inputPaneHolder} so they
     * render identically.
     */
    public void setInputPane(Node inputPane) {
        this.inputPane = inputPane;
        if (inputPane != null) {
            ScrollPane wrapper = new ScrollPane(inputPane);
            wrapper.setFitToWidth(true);
            wrapper.getStyleClass().add("operation-runner-input");
            inputPaneHolder.getChildren().setAll(wrapper);
            inputPaneHolder.setVisible(true);
            inputPaneHolder.setManaged(true);
        } else {
            inputPaneHolder.getChildren().clear();
            inputPaneHolder.setVisible(false);
            inputPaneHolder.setManaged(false);
        }
    }

    /** Called with the typed result when the op completes successfully. */
    public void setOnComplete(Consumer<O> handler) {
        this.onComplete = handler;
    }

    /** Update the current input used for the next plan/execute. */
    public void setInput(I input) {
        this.currentInput = input;
    }

    // ==================== Header ====================

    private VBox buildHeader() {
        String color = categoryColorFor(metadata.getCategory());

        HBox row = new HBox(AppTheme.SPACING_MD);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(14, 18, 10, 18));

        // Left edge accent bar in the category color.
        Region accent = new Region();
        accent.setMinSize(4, 28);
        accent.setMaxSize(4, 28);
        accent.setStyle("-fx-background-color: " + color + "; -fx-background-radius: 2;");

        FontIcon icon = new FontIcon(metadata.getIcon());
        icon.setIconSize(22);
        icon.setIconColor(Color.web(color));

        VBox titleBox = new VBox(2);
        Label title = new Label(metadata.getTitle());
        title.getStyleClass().add("label-title");
        title.setStyle("-fx-font-size: 18px; -fx-font-weight: 700;");
        titleBox.getChildren().add(title);
        if (metadata.getDescription() != null) {
            Label subtitle = new Label(metadata.getDescription());
            subtitle.getStyleClass().add("label-helper");
            subtitle.setWrapText(true);
            titleBox.getChildren().add(subtitle);
        }
        HBox.setHgrow(titleBox, Priority.ALWAYS);

        // Danger badge
        if (metadata.getDanger() != OperationMetadata.Danger.NORMAL
                && metadata.getDanger() != OperationMetadata.Danger.SAFE) {
            Label dangerBadge = new Label(metadata.getDanger().name());
            dangerBadge.setStyle("-fx-background-color: "
                    + (metadata.getDanger() == OperationMetadata.Danger.DESTRUCTIVE ? "#FEE2E2" : "#FEF3C7")
                    + "; -fx-text-fill: "
                    + (metadata.getDanger() == OperationMetadata.Danger.DESTRUCTIVE ? "#B91C1C" : "#B45309")
                    + "; -fx-padding: 3 10; -fx-background-radius: 10; "
                    + "-fx-font-size: 10px; -fx-font-weight: 700;");
            row.getChildren().addAll(accent, icon, titleBox, dangerBadge);
        } else {
            row.getChildren().addAll(accent, icon, titleBox);
        }

        VBox wrapper = new VBox(row);
        wrapper.getStyleClass().add("operation-runner-header");
        wrapper.setStyle("-fx-background-color: linear-gradient(to right, derive(" + color
                + ", 92%), #FFFFFF); -fx-border-color: #E2E8F0; -fx-border-width: 0 0 1 0;");
        return wrapper;
    }

    // ==================== Mode transitions ====================

    private void applyMode(Mode newMode) {
        this.mode = newMode;
        boolean isConfigure = newMode == Mode.CONFIGURE;
        boolean isExecuting = newMode == Mode.EXECUTE;
        boolean isDone = newMode == Mode.DONE;

        statsBar.setVisible(isExecuting || isDone);
        statsBar.setManaged(isExecuting || isDone);

        // CONFIGURE mode: Plan + Execute visible
        planBtn.setVisible(isConfigure);
        planBtn.setManaged(isConfigure);
        executeBtn.setVisible(isConfigure);
        executeBtn.setManaged(isConfigure);

        // EXECUTE mode: Cancel visible
        cancelBtn.setVisible(isExecuting);
        cancelBtn.setManaged(isExecuting);

        // DONE mode: Retry Failed + Run Again + Export + Close visible
        retryFailedBtn.setVisible(isDone);
        retryFailedBtn.setManaged(isDone);

        // Find Run Again and Export buttons by walking the action bar children
        for (Node n : actionBar.getChildren()) {
            if (n instanceof Button btn) {
                String text = btn.getText();
                if ("Run Again".equals(text) || "Export CSV".equals(text)) {
                    btn.setVisible(isDone);
                    btn.setManaged(isDone);
                }
            }
        }

        refreshControlVisibility();
    }

    /** Reconcile Pause/Resume visibility with the job's current canPause/canResume state.
     *  Called after user clicks Pause or Resume, and on every applyMode(...) transition. */
    private void refreshControlVisibility() {
        boolean canPause = currentJob != null && currentJob.canPause();
        boolean canResume = currentJob != null && currentJob.canResume();
        boolean isExecuting = mode == Mode.EXECUTE;
        pauseBtn.setVisible(isExecuting && canPause);
        pauseBtn.setManaged(isExecuting && canPause);
        resumeBtn.setVisible(isExecuting && canResume);
        resumeBtn.setManaged(isExecuting && canResume);
    }

    // ==================== Plan ====================

    private void runPlan() {
        // Run plan() off the FX thread because it may hit the network.
        // We build a throwaway JobContext wrapping a fresh legacy Operation
        // so plan() code can push log lines / use ctx.checkCancelled without
        // the runner submitting a real background job.
        Thread t = new Thread(() -> {
            try {
                ExecutionState tempState = new ExecutionState();
                tempState.setTitle("Plan: " + metadata.getTitle());
                com.agency.mtacontrol.service.job.JobContext ctx =
                        com.agency.mtacontrol.service.job.JobContext.detached(
                                "Plan: " + metadata.getTitle(), tempState);
                Plan plan = operation.plan(currentInput, ctx);
                Platform.runLater(() -> showPlanDialog(plan));
            } catch (Exception ex) {
                Platform.runLater(() -> showPlanError(ex));
            }
        }, "operation-plan");
        t.setDaemon(true);
        t.start();
    }

    private void showPlanDialog(Plan plan) {
        javafx.scene.control.Dialog<javafx.scene.control.ButtonType> dlg = new javafx.scene.control.Dialog<>();
        dlg.setTitle("Plan preview — " + metadata.getTitle());
        dlg.initOwner(getScene() != null ? getScene().getWindow() : null);

        VBox content = new VBox(AppTheme.SPACING_SM);
        content.setPadding(new Insets(AppTheme.SPACING_LG));
        content.setMinWidth(560);

        Label summary = new Label(plan.getSummary());
        summary.setStyle("-fx-font-size: 14px; -fx-font-weight: 700;");
        summary.setWrapText(true);
        content.getChildren().add(summary);

        if (plan.getEstimatedTime() != null) {
            Label eta = new Label("Estimated time: " + formatDuration(plan.getEstimatedTime()));
            eta.getStyleClass().add("label-helper");
            content.getChildren().add(eta);
        }

        if (!plan.getWarnings().isEmpty()) {
            VBox warnings = new VBox(4);
            warnings.setPadding(new Insets(AppTheme.SPACING_SM));
            warnings.setStyle("-fx-background-color: #FFFAE6; -fx-background-radius: 6; "
                    + "-fx-border-color: #F59E0B; -fx-border-radius: 6;");
            Label wLabel = new Label("⚠ Warnings");
            wLabel.setStyle("-fx-font-weight: 700; -fx-text-fill: #B45309;");
            warnings.getChildren().add(wLabel);
            for (String w : plan.getWarnings()) {
                Label wl = new Label("• " + w);
                wl.setWrapText(true);
                warnings.getChildren().add(wl);
            }
            content.getChildren().add(warnings);
        }

        if (!plan.getItems().isEmpty()) {
            Label itemsHeader = new Label("Actions (" + plan.getItems().size() + "):");
            itemsHeader.getStyleClass().add("label-field");
            content.getChildren().add(itemsHeader);

            VBox items = new VBox(2);
            items.setPadding(new Insets(AppTheme.SPACING_SM));
            items.setStyle("-fx-background-color: #F8FAFC; -fx-background-radius: 6;");
            for (String item : plan.getItems()) {
                Label il = new Label("• " + item);
                il.getStyleClass().add("mono-sm");
                items.getChildren().add(il);
            }
            ScrollPane sp = new ScrollPane(items);
            sp.setFitToWidth(true);
            sp.setMaxHeight(280);
            content.getChildren().add(sp);
        }

        dlg.getDialogPane().setContent(content);
        dlg.getDialogPane().getButtonTypes().addAll(
                javafx.scene.control.ButtonType.CANCEL, javafx.scene.control.ButtonType.OK);
        javafx.scene.control.Button okBtn =
                (javafx.scene.control.Button) dlg.getDialogPane().lookupButton(javafx.scene.control.ButtonType.OK);
        okBtn.setText(metadata.getActionLabel());
        try {
            com.agency.mtacontrol.ui.ThemeManager.getInstance().applyThemeToScene(dlg.getDialogPane().getScene());
        } catch (Exception ignored) {}

        dlg.showAndWait().ifPresent(btn -> {
            if (btn == javafx.scene.control.ButtonType.OK) runExecute();
        });
    }

    private void showPlanError(Exception ex) {
        com.agency.mtacontrol.ui.components.ToastNotification.error(
                "Plan failed: " + ex.getMessage());
    }

    // ==================== Execute ====================

    /**
     * Start execution immediately — bypasses the CONFIGURE mode. Use this
     * when the caller (e.g. wizard) has already collected all input and the
     * user expects execution to begin the moment the runner opens.
     */
    public void autoExecute() {
        javafx.application.Platform.runLater(this::runExecute);
    }

    private void runExecute() {
        // Build the JobSpec and submit to BackgroundJobManager — the spec's
        // work function calls operation.execute() which pushes updates into
        // the job's ExecutionState. We then bind our sub-views to that same
        // state so everything lights up live.
        BackgroundJob job = BackgroundJobManager.getInstance().submit(
                JobSpec.of(metadata.getTitle())
                        .category(metadata.getCategory())
                        .type(OperationManager.OperationType.OTHER)
                        .persistent(true)
                        .timeout(Duration.ofMinutes(30))
                        .work(ctx -> {
                            try {
                                // Seed identity + declared phases so the stepper renders immediately.
                                ctx.getState().setTitle(metadata.getTitle());
                                ctx.getState().setCategory(metadata.getCategory(),
                                        categoryColorFor(metadata.getCategory()));
                                ctx.getState().setPhases(operation.getPhases());
                                // Pre-populate targets for ops that declare them.
                                List<com.agency.mtacontrol.service.operation.Target> targets =
                                        operation.getTargets(currentInput);
                                if (targets != null && !targets.isEmpty()) {
                                    ctx.getState().setTargets(targets);
                                }
                                O result = operation.execute(currentInput, ctx);
                                return com.agency.mtacontrol.service.job.JobResult.success(
                                        operation.renderSummary(result), result);
                            } catch (com.agency.mtacontrol.service.job.CancelledException ce) {
                                throw ce;
                            } catch (Exception ex) {
                                ctx.getState().addError(ex, null);
                                return com.agency.mtacontrol.service.job.JobResult.failure(ex.getMessage(), ex);
                            }
                        })
        );
        currentJob = job;
        bindToJob(job);
        applyMode(Mode.EXECUTE);

        // Note: BackgroundJobManager.submit() already registers the Operation
        // with OperationManager and drives its status/message/progress during
        // runJob(). No shadow Operation is needed here — adding one caused
        // duplicate rows in the Team Activity "Live Operations" view.

        // Transition to DONE when the job reaches a terminal state.
        ChangeListener<ExecutionState.Status> statusListener = (obs, oldS, newS) -> {
            if (newS == ExecutionState.Status.COMPLETED
                    || newS == ExecutionState.Status.FAILED
                    || newS == ExecutionState.Status.CANCELLED) {
                Platform.runLater(() -> {
                    applyMode(Mode.DONE);
                    @SuppressWarnings("unchecked")
                    O result = (O) (job.getResult() != null ? job.getResult().getPayload() : null);
                    installResultPane(result);
                    if (newS == ExecutionState.Status.COMPLETED && onComplete != null) {
                        try {
                            onComplete.accept(result);
                        } catch (Exception ignored) {}
                    }
                });
            }
        };
        job.getState().statusProperty().addListener(statusListener);
    }

    /**
     * Ask the operation for a terminal result pane and reveal the result
     * holder if it supplies one. If the operation doesn't provide a custom
     * pane, show a default completion summary with counts and elapsed time.
     */
    private void installResultPane(O result) {
        try {
            Node pane = operation.buildResultPane(result);
            if (pane == null) {
                // Default summary for operations that don't provide a custom result pane
                pane = buildDefaultSummary(result);
            }
            if (pane != null) {
                resultHolder.getChildren().setAll(pane);
                resultHolder.setVisible(true);
                resultHolder.setManaged(true);
            }
        } catch (Exception ignored) {}
    }

    /** Default completion summary showing target counts + elapsed time. */
    private Node buildDefaultSummary(O result) {
        if (boundState == null) return null;
        HBox summary = new HBox(AppTheme.SPACING_MD);
        summary.setAlignment(javafx.geometry.Pos.CENTER_LEFT);

        int success = boundState.successItemsProperty().get();
        int failed = boundState.failedItemsProperty().get();
        int skipped = boundState.skippedItemsProperty().get();
        long elapsed = boundState.getElapsedMs();

        String statusText = boundState.getStatus() == ExecutionState.Status.COMPLETED
                ? "Completed" : boundState.getStatus().name();
        String color = boundState.getStatus() == ExecutionState.Status.COMPLETED
                ? "#166534" : "#B91C1C";

        Label statusLabel = new Label(statusText);
        statusLabel.setStyle("-fx-font-weight: 700; -fx-font-size: 13px; -fx-text-fill: " + color + ";");

        String summaryStr = operation.renderSummary(result);
        Label detailLabel = new Label(summaryStr != null ? summaryStr : "");
        detailLabel.getStyleClass().add("label-helper");

        String time = formatDuration(Duration.ofMillis(elapsed));
        Label timeLabel = new Label("(" + time + ")");
        timeLabel.getStyleClass().add("label-caption");

        String counts = success + " ✓";
        if (failed > 0) counts += "  " + failed + " ✗";
        if (skipped > 0) counts += "  " + skipped + " skipped";
        Label countsLabel = new Label(counts);
        countsLabel.getStyleClass().add("label-field");

        summary.getChildren().addAll(statusLabel, countsLabel, detailLabel, timeLabel);
        return summary;
    }

    /** Export target results + log to a CSV file via a file chooser. */
    private void exportResults() {
        if (boundState == null) return;
        javafx.stage.FileChooser chooser = new javafx.stage.FileChooser();
        chooser.setTitle("Export Operation Results");
        chooser.setInitialFileName(metadata.getTitle().replace(" ", "_") + "_results.csv");
        chooser.getExtensionFilters().add(new javafx.stage.FileChooser.ExtensionFilter("CSV", "*.csv"));

        javafx.stage.Window window = getScene() != null ? getScene().getWindow() : null;
        java.io.File file = chooser.showSaveDialog(window);
        if (file == null) return;

        try (java.io.PrintWriter pw = new java.io.PrintWriter(file)) {
            // Header
            pw.println("Target ID,Label,State,Message");
            // Targets
            for (com.agency.mtacontrol.service.operation.Target t : boundState.getTargets()) {
                pw.printf("\"%s\",\"%s\",\"%s\",\"%s\"%n",
                        csvEscape(t.getId()),
                        csvEscape(t.getLabel()),
                        t.getState().name(),
                        csvEscape(t.getMessage()));
            }
            pw.println();
            pw.println("# Log");
            for (com.agency.mtacontrol.service.operation.LogLine line : boundState.getLog()) {
                pw.printf("[%s] %s%n", line.level.name(), line.message);
            }
            com.agency.mtacontrol.ui.components.ToastNotification.success("Exported to " + file.getName());
        } catch (Exception e) {
            com.agency.mtacontrol.ui.components.ToastNotification.error("Export failed: " + e.getMessage());
        }
    }

    private static String csvEscape(String s) {
        return s != null ? s.replace("\"", "\"\"") : "";
    }

    // ==================== Retry failed ====================

    private void runRetryFailed() {
        if (currentJob == null || boundState == null) return;
        List<com.agency.mtacontrol.service.operation.Target> failed =
                boundState.getTargets().stream()
                        .filter(t -> t.getState() == com.agency.mtacontrol.service.operation.Target.State.FAILED)
                        .toList();
        if (failed.isEmpty()) {
            com.agency.mtacontrol.ui.components.ToastNotification.info("No failed targets to retry");
            return;
        }

        // Drop stale artifacts + result pane so previous-run DNS records,
        // diff previews, summaries etc. don't bleed into the retry attempt.
        boundState.clearArtifacts();
        resultHolder.getChildren().clear();
        resultHolder.setVisible(false);
        resultHolder.setManaged(false);
        // Delegate to operation.retry() via a new job submission.
        BackgroundJobManager.getInstance().submit(
                JobSpec.of("Retry Failed: " + metadata.getTitle())
                        .category(metadata.getCategory())
                        .persistent(true)
                        .work(ctx -> {
                            try {
                                ctx.getState().setTitle("Retry: " + metadata.getTitle());
                                ctx.getState().setPhases(operation.getPhases());
                                operation.retry(currentInput, failed, ctx);
                                return com.agency.mtacontrol.service.job.JobResult.success("Retry complete");
                            } catch (UnsupportedOperationException uoe) {
                                return com.agency.mtacontrol.service.job.JobResult.failure(
                                        "This operation does not support retry");
                            } catch (Exception ex) {
                                return com.agency.mtacontrol.service.job.JobResult.failure(ex.getMessage(), ex);
                            }
                        })
        );
    }

    // ==================== Binding ====================

    /** Bind every sub-view to a job's execution state. */
    public void bindToJob(BackgroundJob job) {
        this.currentJob = job;
        bindState(job != null ? job.getState() : null);
        // Flip Pause/Resume as the Operation's status transitions.
        if (job != null) {
            job.statusProperty().addListener((obs, o, n) ->
                    Platform.runLater(this::refreshControlVisibility));
        }
        refreshControlVisibility();
    }

    /** Bind sub-views directly to an ExecutionState (for history replay). */
    public void bindState(ExecutionState state) {
        this.boundState = state;
        phaseStepper.bind(state);
        statsBar.bind(state);
        logConsole.bind(state);
        targetTable.bind(state);
        errorList.bind(state);

        // Install the operation's artifact pane now that we have a live state
        // to bind to. Idempotent: if we re-bind to the same state (history
        // replay or retry), skip re-building so listeners don't accumulate.
        if (state != null && artifactHolder.getChildren().isEmpty()) {
            Node artifact = operation.buildArtifactPane(state);
            if (artifact != null) {
                artifactHolder.getChildren().setAll(artifact);
                artifactHolder.setVisible(true);
                artifactHolder.setManaged(true);
            }
        }

        // Swap in a custom target table if the operation provides one.
        // The default LiveTargetTable still lives in the runner (bound above)
        // as a no-op fallback — the swap just replaces the split's left item.
        // Idempotent: only swap on the first bind, so retries don't stack
        // duplicate nodes.
        if (state != null && bodySplit != null && !bodySplit.getItems().isEmpty()) {
            Node currentLeft = bodySplit.getItems().get(0);
            if (currentLeft == targetTable) {
                Node customTable = operation.buildTargetTable(state);
                if (customTable != null) {
                    bodySplit.getItems().set(0, customTable);
                }
            }
        }
    }

    // ==================== Helpers ====================

    private Button buildPrimaryButton(String label, FontAwesomeSolid icon) {
        Button b = new Button(label);
        if (icon != null) {
            FontIcon i = new FontIcon(icon);
            i.setIconSize(12);
            b.setGraphic(i);
        }
        b.getStyleClass().addAll("button", "button-primary");
        return b;
    }

    private Button buildGhostButton(String label, FontAwesomeSolid icon) {
        Button b = new Button(label);
        if (icon != null) {
            FontIcon i = new FontIcon(icon);
            i.setIconSize(12);
            b.setGraphic(i);
        }
        b.getStyleClass().addAll("button", "button-ghost");
        return b;
    }

    private void styleExecuteButtonForDanger() {
        if (metadata.getDanger() == OperationMetadata.Danger.DESTRUCTIVE) {
            executeBtn.getStyleClass().remove("button-primary");
            executeBtn.getStyleClass().add("button-danger");
        }
    }

    private static String categoryColorFor(String category) {
        if (category == null) return AppTheme.PRIMARY;
        return switch (category.toLowerCase()) {
            case "mta"     -> AppTheme.CAT_MTA;
            case "pmta"    -> AppTheme.CAT_PMTA;
            case "aws"     -> AppTheme.CAT_AWS;
            case "azure"   -> AppTheme.CAT_AZURE;
            case "manual"  -> AppTheme.CAT_MANUAL;
            case "ops"     -> AppTheme.CAT_OPS;
            case "admin"   -> AppTheme.CAT_ADMIN;
            case "dns"     -> AppTheme.CAT_OPS;
            default        -> AppTheme.PRIMARY;
        };
    }

    private static String formatDuration(Duration d) {
        long s = d.getSeconds();
        if (s < 60) return s + "s";
        long m = s / 60;
        if (m < 60) return m + "m " + (s % 60) + "s";
        long h = m / 60;
        return h + "h " + (m % 60) + "m";
    }
}
