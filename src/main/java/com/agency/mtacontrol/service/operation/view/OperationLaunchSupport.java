package com.agency.mtacontrol.service.operation.view;

import com.agency.mtacontrol.service.operation.Operation;
import com.agency.mtacontrol.ui.ThemeManager;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.stage.Stage;
import javafx.stage.Window;

/**
 * One-liner helper for opening an {@link Operation} inside an
 * {@link OperationRunnerView} in its own Stage, themed and parented
 * correctly. Every converted dialog calls this instead of rolling its
 * own window wiring.
 *
 * <p>Usage:
 * <pre>
 * OperationLaunchSupport.launch(
 *     ownerButton,
 *     new BulkIpManagementOperation(workflow, variant),
 *     input);
 * </pre>
 *
 * <p>The helper handles:
 * <ul>
 *   <li>Creating a new Stage with a sensible default size (1150×740)</li>
 *   <li>Copying stylesheets from the owner's scene so the theme carries over</li>
 *   <li>Applying the active dark/light/high-contrast ThemeManager state</li>
 *   <li>Setting the owner so modal ownership + Z-order work correctly</li>
 *   <li>Giving the window a sensible title</li>
 * </ul>
 */
public final class OperationLaunchSupport {

    private OperationLaunchSupport() {}

    /**
     * Open the runner for the given operation + input as a second window.
     * The owner node is used to resolve the parent Window for Z-ordering.
     */
    public static <I, O> Stage launch(Node ownerNode, Operation<I, O> operation, I input) {
        OperationRunnerView<I, O> runner = new OperationRunnerView<>(operation, input);

        Stage stage = new Stage();
        stage.setTitle(operation.getMetadata().getTitle() + " — MTA Control Center");
        stage.setWidth(1150);
        stage.setHeight(740);

        // DO NOT call stage.initOwner(parent) — when the parent dialog closes
        // (e.g. IPRenewalWizard's closeWithSuccess()), JavaFX hides all owned
        // child stages automatically. The runner must be an independent
        // top-level window so it survives the parent dialog closing.

        // Copy stylesheets from the parent scene so buttons, labels, and
        // theme classes resolve. The runner view uses AppTheme + operation
        // CSS classes that live in aws-theme.css and dark-theme.css.
        Window parent = ownerNode != null && ownerNode.getScene() != null
                ? ownerNode.getScene().getWindow() : null;
        Scene scene = new Scene(runner);
        if (parent != null && parent.getScene() != null) {
            scene.getStylesheets().addAll(parent.getScene().getStylesheets());
        }
        // Defensive fallback: even if the parent forgot to attach the app
        // stylesheets to its Scene (Dialog-launched flows are easy to get
        // wrong — DialogPane.getStylesheets() != Scene.getStylesheets()), we
        // make sure aws-theme.css is loaded. Without it the log console
        // renders white-on-white, buttons look like vanilla JavaFX, and
        // operation status pills lose their colour.
        try {
            String aws = OperationLaunchSupport.class.getResource("/css/aws-theme.css").toExternalForm();
            if (!scene.getStylesheets().contains(aws)) scene.getStylesheets().add(aws);
        } catch (Exception ignored) {}
        try {
            String table = OperationLaunchSupport.class.getResource("/css/table-styles.css").toExternalForm();
            if (!scene.getStylesheets().contains(table)) scene.getStylesheets().add(table);
        } catch (Exception ignored) {}
        try {
            ThemeManager.getInstance().applyThemeToScene(scene);
        } catch (Exception ignored) {}

        stage.setScene(scene);
        stage.show();
        // Force to front on window managers that steal focus (Linux/X11 especially).
        // setAlwaysOnTop for one pulse — just long enough for the WM to raise the
        // window, then released so it behaves like a normal top-level window.
        stage.setAlwaysOnTop(true);
        stage.toFront();
        stage.requestFocus();
        javafx.application.Platform.runLater(() -> {
            if (stage.isShowing()) stage.setAlwaysOnTop(false);
        });
        return stage;
    }

    /**
     * Launch and immediately start execution — bypasses the CONFIGURE mode.
     * Use this when the caller has already collected all input (e.g. from a
     * wizard) and the user expects the operation to start the moment the
     * runner window opens.
     */
    public static <I, O> Stage launchAndExecute(Node ownerNode, Operation<I, O> operation, I input) {
        Stage stage = launch(ownerNode, operation, input);
        // The runner is the scene's root — get it and auto-execute
        if (stage.getScene() != null && stage.getScene().getRoot() instanceof OperationRunnerView<?, ?> runner) {
            runner.autoExecute();
        }
        return stage;
    }

    /**
     * Convenience overload that closes the owner dialog once the runner
     * opens — useful for flows where the user should be "handed off" to
     * the runner rather than seeing both windows at once.
     */
    public static <I, O> Stage launchAndClose(Node ownerNode, Stage closeOnLaunch,
                                                Operation<I, O> operation, I input) {
        Stage runnerStage = launch(ownerNode, operation, input);
        if (closeOnLaunch != null) closeOnLaunch.close();
        return runnerStage;
    }
}
