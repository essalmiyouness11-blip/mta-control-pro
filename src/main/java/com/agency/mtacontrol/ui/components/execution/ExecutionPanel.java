package com.agency.mtacontrol.ui.components.execution;

import com.agency.mtacontrol.service.OperationManager;
import com.agency.mtacontrol.service.OperationManager.LogLevel;
import javafx.geometry.Insets;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

/**
 * Composite execution panel combining PhaseProgressBar, ExecutionStatsBar,
 * ExecutionConsole, and ErrorSummaryPanel into a single drop-in component.
 *
 * Layout:
 * ┌─ PhaseProgressBar ──────────────────────────┐
 * ├─ ExecutionStatsBar ─────────────────────────┤
 * ├─ ExecutionConsole (grows) ──────────────────┤
 * ├─ ErrorSummaryPanel (auto-show on error) ────┤
 * └─────────────────────────────────────────────┘
 */
public class ExecutionPanel extends VBox {

    private final PhaseProgressBar phaseBar;
    private final ExecutionStatsBar statsBar;
    private final ExecutionConsole console;
    private final ErrorSummaryPanel errorPanel;
    private NetworkStatusBanner networkBanner;

    /**
     * Create an execution panel with the given phase names.
     */
    public ExecutionPanel(String... phases) {
        getStyleClass().add("execution-panel");
        setSpacing(8);
        setPadding(new Insets(0));

        phaseBar = new PhaseProgressBar(phases);
        statsBar = ExecutionStatsBar.createStandard();
        console = new ExecutionConsole(250);
        errorPanel = new ErrorSummaryPanel();

        VBox.setVgrow(console, Priority.ALWAYS);

        getChildren().addAll(phaseBar, statsBar, console, errorPanel);
    }

    /**
     * Enable the network resilience banner above the phase bar.
     * Call this for dialogs that use ResilientOperationController.
     */
    public NetworkStatusBanner enableResilienceBanner() {
        if (networkBanner == null) {
            networkBanner = new NetworkStatusBanner();
            getChildren().add(0, networkBanner);
        }
        return networkBanner;
    }

    public NetworkStatusBanner getNetworkBanner() { return networkBanner; }

    // --- Access to sub-components ---

    public PhaseProgressBar getPhaseBar() { return phaseBar; }
    public ExecutionStatsBar getStatsBar() { return statsBar; }
    public ExecutionConsole getConsole() { return console; }
    public ErrorSummaryPanel getErrorPanel() { return errorPanel; }

    // --- Convenience logging ---

    public void log(LogLevel level, String message) {
        console.appendLog(level, message);
    }

    public void logInfo(String message) {
        console.appendInfo(message);
    }

    public void logSuccess(String message) {
        console.appendSuccess(message);
    }

    public void logWarning(String message) {
        console.appendWarning(message);
    }

    public void logError(String error) {
        console.appendError(error);
        errorPanel.addError(error);
    }

    public void logError(String error, String context) {
        console.appendError(error);
        errorPanel.addError(error, context);
    }

    public void logPhase(String phaseName) {
        console.appendPhase(phaseName);
    }

    // --- Phase control ---

    public void startPhase(int index) {
        phaseBar.startPhase(index);
    }

    public void startPhase(String name) {
        phaseBar.startPhase(name);
    }

    public void completePhase(int index) {
        phaseBar.completePhase(index);
    }

    public void failPhase(int index) {
        phaseBar.failPhase(index);
    }

    public void completeAllPhases() {
        phaseBar.completeAll();
    }

    // --- Stats control ---

    public void setTotal(int total) { statsBar.setTotal(total); }
    public void setSuccess(int success) { statsBar.setSuccess(success); }
    public void setFailed(int failed) { statsBar.setFailed(failed); }
    public void setPending(int pending) { statsBar.setPending(pending); }

    public void startTimer() { statsBar.startTimer(); }
    public void stopTimer() { statsBar.stopTimer(); }

    // --- Lifecycle ---

    /**
     * Bind all sub-components to an OperationManager.Operation.
     */
    public void bindToOperation(OperationManager.Operation operation) {
        console.bindToOperation(operation);
        statsBar.bindToOperation(operation);
        errorPanel.bindToOperation(operation);
    }

    /**
     * Reset all components to initial state.
     */
    public void reset() {
        phaseBar.reset();
        statsBar.reset();
        console.clear();
        console.stopOperationPoll();
        errorPanel.clear();
    }

    /**
     * Show the panel (visible + managed).
     */
    public void show() {
        setVisible(true);
        setManaged(true);
    }

    /**
     * Hide the panel.
     */
    public void hide() {
        setVisible(false);
        setManaged(false);
    }
}
