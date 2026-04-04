package com.agency.mtacontrol.automation.ui;

import com.agency.mtacontrol.automation.engine.WorkflowExecution;
import com.agency.mtacontrol.automation.model.*;
import com.agency.mtacontrol.automation.service.WorkflowService;
import com.agency.mtacontrol.model.Server;
import com.agency.mtacontrol.security.VaultService;
import com.agency.mtacontrol.ui.components.ToastNotification;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.stage.Modality;
import javafx.stage.Stage;

import com.agency.mtacontrol.ui.theme.AppTheme;

import java.util.Optional;

/**
 * Main workflow editor dialog with visual canvas, node palette, and property editor.
 */
public class WorkflowEditorDialog extends Stage {

    private final WorkflowService workflowService;
    private Workflow workflow;
    private boolean isNewWorkflow;

    private WorkflowCanvas canvas;
    private NodePalette palette;
    private NodePropertyEditor propertyEditor;
    private ExecutionTracePanel executionTracePanel;
    private Label statusLabel;
    private Button runButton;
    private Button saveButton;

    public WorkflowEditorDialog(WorkflowService workflowService, Workflow workflow) {
        this.workflowService = workflowService;
        this.workflow = workflow;
        this.isNewWorkflow = workflow == null;

        if (this.workflow == null) {
            this.workflow = new Workflow("New Workflow");
        }

        initModality(Modality.APPLICATION_MODAL);
        setTitle("Workflow Editor - " + this.workflow.getName());
        setMinWidth(1200);
        setMinHeight(700);

        buildUI();
        setupKeyboardShortcuts();

        // Set initial size
        setWidth(1400);
        setHeight(800);
    }

    private void buildUI() {
        BorderPane root = new BorderPane();
        root.setStyle("-fx-background-color: " + AppTheme.bgPrimary() + ";");

        // Top toolbar
        root.setTop(createToolbar());

        // Left panel - Node palette
        palette = new NodePalette();
        root.setLeft(palette);

        // Center - Canvas
        canvas = new WorkflowCanvas();
        canvas.setWorkflow(workflow);
        canvas.setOnNodeSelected(this::onNodeSelected);
        canvas.setOnNodeDoubleClick(this::onNodeDoubleClick);
        canvas.setOnWorkflowChanged(this::onWorkflowChanged);

        // Setup drop handling on canvas
        setupCanvasDrop();

        // Wrap canvas in a container
        StackPane canvasContainer = new StackPane(canvas);
        canvasContainer.setStyle("-fx-background-color: " + AppTheme.bgPrimary() + ";");

        // Execution trace panel at bottom
        executionTracePanel = new ExecutionTracePanel();
        executionTracePanel.setWorkflow(workflow);
        executionTracePanel.setOnNodeClick(nodeId -> {
            // Select the clicked node in canvas
            workflow.getNode(nodeId).ifPresent(node -> {
                canvas.selectNode(node);
                propertyEditor.setNode(node);
            });
        });

        // Create a split pane for canvas and execution trace
        SplitPane centerSplit = new SplitPane();
        centerSplit.setOrientation(javafx.geometry.Orientation.VERTICAL);
        centerSplit.getItems().addAll(canvasContainer, executionTracePanel);
        centerSplit.setDividerPositions(0.7);
        SplitPane.setResizableWithParent(executionTracePanel, false);

        root.setCenter(centerSplit);

        // Right panel - Property editor
        propertyEditor = new NodePropertyEditor();
        propertyEditor.setOnNodeChanged(node -> {
            canvas.redraw();
            onWorkflowChanged();
        });
        root.setRight(propertyEditor);

        // Bottom status bar
        root.setBottom(createStatusBar());

        Scene scene = new Scene(root);
        setScene(scene);

        // Center view after the dialog is shown and canvas has proper dimensions
        setOnShown(e -> Platform.runLater(() -> {
            canvas.fitToView();
        }));
    }

    private HBox createToolbar() {
        HBox toolbar = new HBox(16);
        toolbar.setPadding(new Insets(14, 20, 14, 20));
        toolbar.setAlignment(Pos.CENTER_LEFT);
        toolbar.setStyle(
                "-fx-background-color: " + AppTheme.bgSecondary() + "; " +
                "-fx-border-color: " + AppTheme.border() + "; " +
                "-fx-border-width: 0 0 1 0;"
        );

        // Workflow name with better styling
        TextField nameField = new TextField(workflow.getName());
        nameField.setFont(Font.font("System", FontWeight.BOLD, 18));
        nameField.setStyle(
                "-fx-background-color: transparent; " +
                "-fx-border-width: 0 0 2 0; " +
                "-fx-border-color: transparent; " +
                "-fx-text-fill: " + AppTheme.PRIMARY + "; " +
                "-fx-padding: 4 8;"
        );
        nameField.setPrefWidth(280);
        nameField.textProperty().addListener((obs, old, val) -> {
            workflow.setName(val);
            setTitle("Workflow Editor - " + val);
        });
        // Focus effect on name field
        nameField.focusedProperty().addListener((obs, old, focused) -> {
            if (focused) {
                nameField.setStyle(nameField.getStyle().replace("-fx-border-color: transparent", "-fx-border-color: #0052CC"));
            } else {
                nameField.setStyle(nameField.getStyle().replace("-fx-border-color: #0052CC", "-fx-border-color: transparent"));
            }
        });

        // Enabled toggle with better styling
        CheckBox enabledToggle = new CheckBox("Enabled");
        enabledToggle.setSelected(workflow.isEnabled());
        enabledToggle.setStyle("-fx-text-fill: " + AppTheme.textPrimary() + "; -fx-font-weight: bold;");
        enabledToggle.selectedProperty().addListener((obs, old, val) -> {
            workflow.setEnabled(val);
        });

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        // Action buttons with improved styling
        Button centerButton = createToolbarButton("Center View", "#6B778C", false);
        centerButton.setOnAction(e -> canvas.centerView());

        Button deleteButton = createToolbarButton("Delete Node", "#DE350B", false);
        deleteButton.setOnAction(e -> canvas.deleteSelectedNode());

        // Zoom controls
        Button zoomOutButton = createSmallToolbarButton("−", "#6B778C");
        zoomOutButton.setOnAction(e -> canvas.zoomOut());

        Label zoomLabel = new Label("100%");
        zoomLabel.setMinWidth(50);
        zoomLabel.setAlignment(Pos.CENTER);
        zoomLabel.setStyle("-fx-text-fill: " + AppTheme.textPrimary() + "; -fx-font-weight: bold;");

        Button zoomInButton = createSmallToolbarButton("+", "#6B778C");
        zoomInButton.setOnAction(e -> canvas.zoomIn());

        Button fitButton = createSmallToolbarButton("Fit", "#6B778C");
        fitButton.setOnAction(e -> canvas.fitToView());

        // Update zoom label when buttons are clicked
        zoomInButton.setOnAction(e -> {
            canvas.zoomIn();
            zoomLabel.setText((int)(canvas.getZoom() * 100) + "%");
        });
        zoomOutButton.setOnAction(e -> {
            canvas.zoomOut();
            zoomLabel.setText((int)(canvas.getZoom() * 100) + "%");
        });
        fitButton.setOnAction(e -> {
            canvas.fitToView();
            zoomLabel.setText((int)(canvas.getZoom() * 100) + "%");
        });

        HBox zoomControls = new HBox(4);
        zoomControls.setAlignment(Pos.CENTER);
        zoomControls.getChildren().addAll(zoomOutButton, zoomLabel, zoomInButton, fitButton);

        Button dnsConfigButton = createToolbarButton("DNS Config", "#6554C0", false);
        dnsConfigButton.setOnAction(e -> openDnsConfiguration());

        runButton = createToolbarButton("Run", "#36B37E", true);
        runButton.setOnAction(e -> runWorkflow());

        saveButton = createToolbarButton("Save", "#0052CC", true);
        saveButton.setOnAction(e -> saveWorkflow());

        Button closeButton = createToolbarButton("Close", "#6B778C", false);
        closeButton.setOnAction(e -> close());

        toolbar.getChildren().addAll(
                nameField, enabledToggle,
                spacer,
                zoomControls,
                createVerticalSeparator(),
                centerButton, deleteButton,
                createVerticalSeparator(),
                dnsConfigButton, runButton, saveButton, closeButton
        );

        return toolbar;
    }

    private Region createVerticalSeparator() {
        Region separator = new Region();
        separator.setMinWidth(1);
        separator.setMaxWidth(1);
        separator.setMinHeight(24);
        separator.setStyle("-fx-background-color: #DFE1E6;");
        return separator;
    }

    private Button createToolbarButton(String text, String color, boolean filled) {
        Button btn = new Button(text);

        String baseStyle;
        String hoverStyle;

        if (filled) {
            baseStyle = String.format(
                    "-fx-background-color: %s; " +
                    "-fx-background-radius: 4; " +
                    "-fx-border-color: transparent; " +
                    "-fx-border-radius: 4; " +
                    "-fx-text-fill: white; " +
                    "-fx-font-weight: bold; " +
                    "-fx-padding: 8 16; " +
                    "-fx-cursor: hand; " +
                    "-fx-effect: dropshadow(gaussian, rgba(0,0,0,0.15), 2, 0, 0, 1);",
                    color
            );
            hoverStyle = baseStyle.replace(
                    "-fx-effect: dropshadow(gaussian, rgba(0,0,0,0.15), 2, 0, 0, 1);",
                    "-fx-effect: dropshadow(gaussian, rgba(0,0,0,0.25), 4, 0, 0, 2);"
            );
        } else {
            baseStyle = String.format(
                    "-fx-background-color: " + AppTheme.surface() + "; " +
                    "-fx-background-radius: 4; " +
                    "-fx-border-color: " + AppTheme.border() + "; " +
                    "-fx-border-radius: 4; " +
                    "-fx-text-fill: %s; " +
                    "-fx-font-weight: bold; " +
                    "-fx-padding: 8 16; " +
                    "-fx-cursor: hand;",
                    color
            );
            hoverStyle = String.format(
                    "-fx-background-color: " + AppTheme.bgSecondary() + "; " +
                    "-fx-background-radius: 4; " +
                    "-fx-border-color: %s; " +
                    "-fx-border-radius: 4; " +
                    "-fx-text-fill: %s; " +
                    "-fx-font-weight: bold; " +
                    "-fx-padding: 8 16; " +
                    "-fx-cursor: hand;",
                    color, color
            );
        }

        btn.setStyle(baseStyle);
        btn.setOnMouseEntered(e -> btn.setStyle(hoverStyle));
        btn.setOnMouseExited(e -> btn.setStyle(baseStyle));

        return btn;
    }

    private Button createSmallToolbarButton(String text, String color) {
        Button btn = new Button(text);

        String baseStyle = String.format(
                "-fx-background-color: " + AppTheme.surface() + "; " +
                "-fx-background-radius: 4; " +
                "-fx-border-color: " + AppTheme.border() + "; " +
                "-fx-border-radius: 4; " +
                "-fx-text-fill: %s; " +
                "-fx-font-weight: bold; " +
                "-fx-font-size: 14px; " +
                "-fx-padding: 4 10; " +
                "-fx-min-width: 32; " +
                "-fx-cursor: hand;",
                color
        );
        String hoverStyle = String.format(
                "-fx-background-color: " + AppTheme.bgSecondary() + "; " +
                "-fx-background-radius: 4; " +
                "-fx-border-color: %s; " +
                "-fx-border-radius: 4; " +
                "-fx-text-fill: %s; " +
                "-fx-font-weight: bold; " +
                "-fx-font-size: 14px; " +
                "-fx-padding: 4 10; " +
                "-fx-min-width: 32; " +
                "-fx-cursor: hand;",
                color, color
        );

        btn.setStyle(baseStyle);
        btn.setOnMouseEntered(e -> btn.setStyle(hoverStyle));
        btn.setOnMouseExited(e -> btn.setStyle(baseStyle));

        return btn;
    }

    private HBox createStatusBar() {
        HBox statusBar = new HBox(12);
        statusBar.setPadding(new Insets(8, 16, 8, 16));
        statusBar.setAlignment(Pos.CENTER_LEFT);
        statusBar.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-border-color: " + AppTheme.border() + "; -fx-border-width: 1 0 0 0;");

        statusLabel = new Label("Ready");
        statusLabel.setTextFill(Color.web(AppTheme.textSecondary()));

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Label nodeCount = new Label(String.format("%d nodes, %d connections",
                workflow.getNodes().size(), workflow.getConnections().size()));
        nodeCount.setTextFill(Color.web(AppTheme.textSecondary()));

        // Update node count when workflow changes
        canvas.setOnWorkflowChanged(() -> {
            nodeCount.setText(String.format("%d nodes, %d connections",
                    workflow.getNodes().size(), workflow.getConnections().size()));
            onWorkflowChanged();
        });

        Label shortcutsHint = new Label("Del: Delete | Ctrl+S: Save | Arrows: Pan | Scroll: Pan | Ctrl+Scroll: Zoom | Drag empty: Pan");
        shortcutsHint.setTextFill(Color.web("#97A0AF"));
        shortcutsHint.setFont(Font.font("System", 10));

        statusBar.getChildren().addAll(statusLabel, spacer, nodeCount, new Separator(), shortcutsHint);

        return statusBar;
    }

    private void setupCanvasDrop() {
        canvas.setOnDragOver(e -> {
            if (e.getDragboard().hasString()) {
                e.acceptTransferModes(TransferMode.COPY);
            }
            e.consume();
        });

        canvas.setOnDragDropped(e -> {
            String nodeName = e.getDragboard().getString();
            WorkflowNode node = NodePalette.createNode(nodeName);

            if (node != null) {
                canvas.addNode(node, e.getX(), e.getY());
                statusLabel.setText("Added node: " + nodeName);
            }

            e.setDropCompleted(true);
            e.consume();
        });
    }

    private void setupKeyboardShortcuts() {
        getScene().getAccelerators().put(
                new KeyCodeCombination(KeyCode.S, KeyCombination.CONTROL_DOWN),
                this::saveWorkflow
        );

        getScene().getAccelerators().put(
                new KeyCodeCombination(KeyCode.R, KeyCombination.CONTROL_DOWN),
                this::runWorkflow
        );

        getScene().getAccelerators().put(
                new KeyCodeCombination(KeyCode.DELETE),
                () -> canvas.deleteSelectedNode()
        );

        getScene().getAccelerators().put(
                new KeyCodeCombination(KeyCode.ESCAPE),
                this::close
        );

        // Zoom shortcuts
        getScene().getAccelerators().put(
                new KeyCodeCombination(KeyCode.EQUALS, KeyCombination.CONTROL_DOWN),
                () -> canvas.zoomIn()
        );

        getScene().getAccelerators().put(
                new KeyCodeCombination(KeyCode.PLUS, KeyCombination.CONTROL_DOWN),
                () -> canvas.zoomIn()
        );

        getScene().getAccelerators().put(
                new KeyCodeCombination(KeyCode.MINUS, KeyCombination.CONTROL_DOWN),
                () -> canvas.zoomOut()
        );

        getScene().getAccelerators().put(
                new KeyCodeCombination(KeyCode.DIGIT0, KeyCombination.CONTROL_DOWN),
                () -> canvas.resetZoom()
        );

        // Arrow key panning
        getScene().getAccelerators().put(
                new KeyCodeCombination(KeyCode.LEFT),
                () -> canvas.panBy(50, 0)
        );

        getScene().getAccelerators().put(
                new KeyCodeCombination(KeyCode.RIGHT),
                () -> canvas.panBy(-50, 0)
        );

        getScene().getAccelerators().put(
                new KeyCodeCombination(KeyCode.UP),
                () -> canvas.panBy(0, 50)
        );

        getScene().getAccelerators().put(
                new KeyCodeCombination(KeyCode.DOWN),
                () -> canvas.panBy(0, -50)
        );
    }

    private void onNodeSelected(WorkflowNode node) {
        propertyEditor.setNode(node);
    }

    private void onNodeDoubleClick(WorkflowNode node) {
        // Could open a more detailed editor dialog
        propertyEditor.setNode(node);
    }

    private void onWorkflowChanged() {
        // Mark as unsaved
        if (!getTitle().endsWith("*")) {
            setTitle(getTitle() + " *");
        }
    }

    private void saveWorkflow() {
        // Validate
        var errors = workflow.validate();
        if (!errors.isEmpty()) {
            ToastNotification.warning("Please fix validation errors: " + errors.get(0));
            return;
        }

        try {
            workflowService.saveWorkflow(workflow);
            statusLabel.setText("Workflow saved");
            setTitle("Workflow Editor - " + workflow.getName());
            ToastNotification.success("Workflow saved successfully");
        } catch (Exception e) {
            ToastNotification.error("Failed to save: " + e.getMessage());
        }
    }

    private void openDnsConfiguration() {
        VaultService vaultService = workflowService.getVaultService();
        if (vaultService == null || !vaultService.isUnlocked()) {
            ToastNotification.warning("Vault must be unlocked to configure DNS");
            return;
        }

        // Get available servers from workflow context (could be passed as a parameter)
        java.util.List<Server> servers = new java.util.ArrayList<>();

        // For now, we'll show the dialog even with an empty server list
        // The dialog allows manual configuration and domain selection
        WorkflowDnsConfigDialog dnsDialog = new WorkflowDnsConfigDialog(vaultService, servers);
        dnsDialog.initOwner(this);
        dnsDialog.showAndWait();

        WorkflowDnsConfigDialog.DnsWorkflowConfig config = dnsDialog.getConfig();
        if (config != null) {
            // Store DNS config in workflow variables
            workflow.getVariables().put("dnsConfig", config.toMap());
            onWorkflowChanged();
            statusLabel.setText("DNS configuration applied");
            ToastNotification.success("DNS configuration saved to workflow");
        }
    }

    private void runWorkflow() {
        // Validate first
        var errors = workflow.validate();
        if (!errors.isEmpty()) {
            ToastNotification.warning("Cannot run - validation errors: " + errors.get(0));
            return;
        }

        // Save before running
        workflowService.saveWorkflow(workflow);

        // Disable run button
        runButton.setDisable(true);
        statusLabel.setText("Running workflow...");

        // Execute with execution trace panel tracking
        workflowService.executeWorkflow(workflow.getId(), null, execution -> {
            Platform.runLater(() -> {
                // Initialize trace panel on first callback
                if (execution.getStatus() == Workflow.WorkflowStatus.RUNNING &&
                    execution.getNodeResults().isEmpty()) {
                    executionTracePanel.startExecution(execution);
                }

                // Update execution trace panel
                executionTracePanel.updateExecution(execution);

                // Update node results in trace panel
                for (var entry : execution.getNodeResults().entrySet()) {
                    String nodeId = entry.getKey();
                    var result = entry.getValue();
                    workflow.getNode(nodeId).ifPresent(node -> {
                        executionTracePanel.nodeCompleted(nodeId, node.getName(), result);
                    });
                }

                // Update canvas to show node statuses
                canvas.redraw();

                if (execution.isFinished()) {
                    runButton.setDisable(false);
                    WorkflowExecution.ExecutionSummary summary = execution.getSummary();

                    if (execution.getStatus() == Workflow.WorkflowStatus.COMPLETED) {
                        statusLabel.setText(String.format("Completed: %d/%d nodes succeeded",
                                summary.completedNodes, summary.totalNodes));
                        ToastNotification.success("Workflow completed successfully");
                    } else if (execution.getStatus() == Workflow.WorkflowStatus.FAILED) {
                        statusLabel.setText("Failed: " + execution.getError());
                        ToastNotification.error("Workflow failed: " + execution.getError());
                    } else {
                        statusLabel.setText("Execution " + execution.getStatus());
                    }
                } else {
                    statusLabel.setText(String.format("Running... %d%%", execution.getProgressPercent()));
                }
            });
        });
    }

    /**
     * Show the editor and return the workflow if saved.
     */
    public static Optional<Workflow> showEditor(WorkflowService service, Workflow workflow) {
        WorkflowEditorDialog dialog = new WorkflowEditorDialog(service, workflow);
        dialog.showAndWait();
        return Optional.ofNullable(dialog.workflow);
    }
}
