package com.agency.mtacontrol.automation.ui;

import com.agency.mtacontrol.automation.model.Workflow;
import com.agency.mtacontrol.automation.service.WorkflowService;
import com.agency.mtacontrol.automation.templates.WorkflowTemplates;
import com.agency.mtacontrol.ui.components.ToastNotification;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;

import com.agency.mtacontrol.ui.theme.AppTheme;

import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;

/**
 * Main automation panel for managing workflows.
 * Integrates into the main application UI.
 */
public class AutomationPanel extends BorderPane {

    private static final Logger log = LoggerFactory.getLogger(AutomationPanel.class);
    private final WorkflowService workflowService;
    private ListView<Workflow> workflowList;
    private VBox detailsPane;
    private Label selectedWorkflowLabel;

    public AutomationPanel(WorkflowService workflowService) {
        this.workflowService = workflowService;
        buildUI();
        loadWorkflows();
    }

    private void buildUI() {
        setStyle("-fx-background-color: " + AppTheme.bgPrimary() + ";");

        // Top header
        setTop(createHeader());

        // Left - Workflow list
        setLeft(createWorkflowList());

        // Center - Details or empty state
        setCenter(createDetailsPane());
    }

    private HBox createHeader() {
        HBox header = new HBox(16);
        header.setPadding(new Insets(20, 24, 20, 24));
        header.setAlignment(Pos.CENTER_LEFT);
        header.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-border-color: " + AppTheme.border() + "; -fx-border-width: 0 0 1 0;");

        // Title
        Label title = new Label("Workflow Automation");
        title.setFont(Font.font("System", FontWeight.BOLD, 20));
        title.setTextFill(Color.web(AppTheme.textPrimary()));

        Label subtitle = new Label("Create and manage automated workflows");
        subtitle.setTextFill(Color.web(AppTheme.textSecondary()));

        VBox titleBox = new VBox(4, title, subtitle);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        // Actions
        Button newButton = createActionButton("New Workflow", "#0052CC", true);
        newButton.setOnAction(e -> createNewWorkflow());

        MenuButton templateButton = new MenuButton("From Template");
        templateButton.setStyle("-fx-background-color: " + AppTheme.bgSecondary() + "; -fx-background-radius: 3; " +
                "-fx-border-color: " + AppTheme.border() + "; -fx-border-radius: 3; -fx-padding: 8 16;");

        // Populate templates
        for (var template : WorkflowTemplates.getAllTemplates()) {
            MenuItem item = new MenuItem(template.name());
            item.setOnAction(e -> createFromTemplate(template.id()));
            templateButton.getItems().add(item);
        }

        header.getChildren().addAll(titleBox, spacer, templateButton, newButton);

        return header;
    }

    private VBox createWorkflowList() {
        VBox listPane = new VBox();
        listPane.setPrefWidth(300);
        listPane.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-border-color: " + AppTheme.border() + "; -fx-border-width: 0 1 0 0;");

        // List header
        HBox listHeader = new HBox();
        listHeader.setPadding(new Insets(12, 16, 12, 16));
        listHeader.setAlignment(Pos.CENTER_LEFT);
        listHeader.setStyle("-fx-border-color: " + AppTheme.border() + "; -fx-border-width: 0 0 1 0;");

        Label listTitle = new Label("Workflows");
        listTitle.setFont(Font.font("System", FontWeight.SEMI_BOLD, 14));
        listTitle.setTextFill(Color.web(AppTheme.textPrimary()));

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button refreshBtn = new Button("Refresh");
        refreshBtn.setStyle("-fx-background-color: transparent; -fx-text-fill: " + AppTheme.PRIMARY + "; -fx-cursor: hand;");
        refreshBtn.setOnAction(e -> loadWorkflows());

        listHeader.getChildren().addAll(listTitle, spacer, refreshBtn);

        // Workflow list
        workflowList = new ListView<>();
        workflowList.setCellFactory(lv -> new WorkflowListCell());
        workflowList.getSelectionModel().selectedItemProperty().addListener((obs, old, workflow) -> {
            if (workflow != null) {
                showWorkflowDetails(workflow);
            }
        });
        VBox.setVgrow(workflowList, Priority.ALWAYS);

        listPane.getChildren().addAll(listHeader, workflowList);

        return listPane;
    }

    private VBox createDetailsPane() {
        detailsPane = new VBox(20);
        detailsPane.setPadding(new Insets(24));
        detailsPane.setAlignment(Pos.TOP_CENTER);

        // Empty state
        showEmptyState();

        return detailsPane;
    }

    private void showEmptyState() {
        detailsPane.getChildren().clear();
        detailsPane.setAlignment(Pos.CENTER);

        VBox emptyState = new VBox(16);
        emptyState.setAlignment(Pos.CENTER);

        Label icon = new Label("No workflow selected");
        icon.setFont(Font.font("System", FontWeight.SEMI_BOLD, 18));
        icon.setTextFill(Color.web(AppTheme.textSecondary()));

        Label hint = new Label("Select a workflow from the list or create a new one");
        hint.setTextFill(Color.web("#97A0AF"));

        emptyState.getChildren().addAll(icon, hint);
        detailsPane.getChildren().add(emptyState);
    }

    private void showWorkflowDetails(Workflow workflow) {
        detailsPane.getChildren().clear();
        detailsPane.setAlignment(Pos.TOP_LEFT);

        // Header with name and status
        HBox header = new HBox(16);
        header.setAlignment(Pos.CENTER_LEFT);

        selectedWorkflowLabel = new Label(workflow.getName());
        selectedWorkflowLabel.setFont(Font.font("System", FontWeight.BOLD, 24));
        selectedWorkflowLabel.setTextFill(Color.web(AppTheme.textPrimary()));

        Label statusBadge = createStatusBadge(workflow);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button editBtn = createActionButton("Edit", "#0052CC", false);
        editBtn.setOnAction(e -> editWorkflow(workflow));

        Button runBtn = createActionButton("Run Now", "#36B37E", true);
        runBtn.setOnAction(e -> runWorkflow(workflow));

        Button deleteBtn = createActionButton("Delete", "#DE350B", false);
        deleteBtn.setOnAction(e -> deleteWorkflow(workflow));

        header.getChildren().addAll(selectedWorkflowLabel, statusBadge, spacer, editBtn, runBtn, deleteBtn);

        // Description
        VBox descBox = new VBox(8);
        Label descLabel = new Label("Description");
        descLabel.setFont(Font.font("System", FontWeight.SEMI_BOLD, 12));
        descLabel.setTextFill(Color.web(AppTheme.textSecondary()));

        Label description = new Label(workflow.getDescription() != null ? workflow.getDescription() : "No description");
        description.setTextFill(Color.web(AppTheme.textPrimary()));
        description.setWrapText(true);

        descBox.getChildren().addAll(descLabel, description);

        // Info grid
        GridPane infoGrid = new GridPane();
        infoGrid.setHgap(32);
        infoGrid.setVgap(16);

        addInfoRow(infoGrid, 0, "Nodes", String.valueOf(workflow.getNodes().size()));
        addInfoRow(infoGrid, 1, "Connections", String.valueOf(workflow.getConnections().size()));
        addInfoRow(infoGrid, 2, "Enabled", workflow.isEnabled() ? "Yes" : "No");
        addInfoRow(infoGrid, 3, "Trigger", workflow.getTrigger() != null ? workflow.getTrigger().toString() : "None");

        if (workflow.getCreatedAt() != null) {
            addInfoRow(infoGrid, 4, "Created", workflow.getCreatedAt()
                    .atZone(java.time.ZoneId.systemDefault())
                    .format(DateTimeFormatter.ofPattern("MMM d, yyyy HH:mm")));
        }

        if (workflow.getLastRunAt() != null) {
            addInfoRow(infoGrid, 5, "Last Run", workflow.getLastRunAt()
                    .atZone(java.time.ZoneId.systemDefault())
                    .format(DateTimeFormatter.ofPattern("MMM d, yyyy HH:mm")));
        }

        // Workflow preview (simplified)
        VBox previewBox = new VBox(8);
        Label previewLabel = new Label("Workflow Preview");
        previewLabel.setFont(Font.font("System", FontWeight.SEMI_BOLD, 12));
        previewLabel.setTextFill(Color.web(AppTheme.textSecondary()));

        VBox nodeList = new VBox(4);
        nodeList.setStyle("-fx-background-color: " + AppTheme.bgSecondary() + "; -fx-background-radius: 4; -fx-padding: 12;");

        for (var node : workflow.getNodes()) {
            HBox nodeRow = new HBox(8);
            nodeRow.setAlignment(Pos.CENTER_LEFT);

            Label nodeIcon = new Label(getNodeIcon(node.getCategory().name()));
            nodeIcon.setStyle("-fx-background-color: " + node.getCategory().getColor() + "; " +
                    "-fx-text-fill: white; -fx-padding: 2 6; -fx-background-radius: 3;");

            Label nodeName = new Label(node.getName());
            nodeName.setTextFill(Color.web(AppTheme.textPrimary()));

            Label nodeType = new Label("(" + node.getNodeType() + ")");
            nodeType.setTextFill(Color.web("#97A0AF"));
            nodeType.setFont(Font.font("System", 11));

            nodeRow.getChildren().addAll(nodeIcon, nodeName, nodeType);
            nodeList.getChildren().add(nodeRow);
        }

        ScrollPane scrollPane = new ScrollPane(nodeList);
        scrollPane.setFitToWidth(true);
        scrollPane.setPrefHeight(200);
        scrollPane.setStyle("-fx-background-color: transparent;");

        previewBox.getChildren().addAll(previewLabel, scrollPane);

        detailsPane.getChildren().addAll(header, descBox, infoGrid, previewBox);
    }

    private void addInfoRow(GridPane grid, int row, String label, String value) {
        Label labelNode = new Label(label);
        labelNode.setFont(Font.font("System", FontWeight.SEMI_BOLD, 12));
        labelNode.setTextFill(Color.web(AppTheme.textSecondary()));

        Label valueNode = new Label(value);
        valueNode.setTextFill(Color.web(AppTheme.textPrimary()));

        grid.add(labelNode, 0, row);
        grid.add(valueNode, 1, row);
    }

    private Label createStatusBadge(Workflow workflow) {
        String status = workflow.isEnabled() ? "ENABLED" : "DISABLED";
        String color = workflow.isEnabled() ? "#36B37E" : "#6B778C";

        Label badge = new Label(status);
        badge.setStyle(String.format(
                "-fx-background-color: %s20; -fx-text-fill: %s; " +
                        "-fx-padding: 4 8; -fx-background-radius: 3; -fx-font-size: 10; -fx-font-weight: bold;",
                color, color));

        return badge;
    }

    private Button createActionButton(String text, String color, boolean filled) {
        Button btn = new Button(text);
        if (filled) {
            btn.setStyle(String.format(
                    "-fx-background-color: %s; -fx-text-fill: white; " +
                            "-fx-background-radius: 3; -fx-padding: 8 16; -fx-cursor: hand;", color));
        } else {
            btn.setStyle(String.format(
                    "-fx-background-color: transparent; -fx-text-fill: %s; " +
                            "-fx-border-color: %s; -fx-border-radius: 3; -fx-padding: 8 16; -fx-cursor: hand;",
                    color, color));
        }
        return btn;
    }

    private String getNodeIcon(String category) {
        return switch (category) {
            case "TRIGGER" -> "T";
            case "AWS" -> "A";
            case "DNS" -> "D";
            case "SSH" -> "S";
            case "LOGIC" -> "L";
            case "UTILITY" -> "U";
            default -> "?";
        };
    }

    // ========== Actions ==========

    private void loadWorkflows() {
        List<Workflow> workflows = workflowService.getAllWorkflows();
        workflowList.getItems().setAll(workflows);

        if (workflows.isEmpty()) {
            showEmptyState();
        }
    }

    private void createNewWorkflow() {
        try {
            Optional<Workflow> result = WorkflowEditorDialog.showEditor(workflowService, null);
            result.ifPresent(workflow -> {
                loadWorkflows();
                workflowList.getSelectionModel().select(workflow);
            });
        } catch (Exception e) {
            log.error("Error creating workflow", e);
            ToastNotification.error("Error creating workflow: " + e.getMessage());
        }
    }

    private void createFromTemplate(String templateId) {
        try {
            Workflow workflow = WorkflowTemplates.createFromTemplate(templateId);
            if (workflow != null) {
                Optional<Workflow> result = WorkflowEditorDialog.showEditor(workflowService, workflow);
                result.ifPresent(w -> {
                    loadWorkflows();
                    workflowList.getSelectionModel().select(w);
                });
            } else {
                ToastNotification.error("Failed to create workflow from template: template not found");
            }
        } catch (Exception e) {
            log.error("Error creating workflow from template", e);
            ToastNotification.error("Error creating workflow: " + e.getMessage());
        }
    }

    private void editWorkflow(Workflow workflow) {
        try {
            Optional<Workflow> result = WorkflowEditorDialog.showEditor(workflowService, workflow);
            result.ifPresent(w -> {
                loadWorkflows();
                workflowList.getSelectionModel().select(w);
                showWorkflowDetails(w);
            });
        } catch (Exception e) {
            log.error("Error editing workflow", e);
            ToastNotification.error("Error editing workflow: " + e.getMessage());
        }
    }

    private void runWorkflow(Workflow workflow) {
        // Validate first
        var errors = workflow.validate();
        if (!errors.isEmpty()) {
            ToastNotification.warning("Cannot run workflow: " + errors.get(0));
            return;
        }

        ToastNotification.info("Starting workflow: " + workflow.getName());

        workflowService.executeWorkflow(workflow.getId(), null, execution -> {
            Platform.runLater(() -> {
                if (execution.isFinished()) {
                    if (execution.getStatus() == Workflow.WorkflowStatus.COMPLETED) {
                        ToastNotification.success("Workflow completed successfully");
                    } else if (execution.getStatus() == Workflow.WorkflowStatus.FAILED) {
                        ToastNotification.error("Workflow failed: " + execution.getError());
                    }
                    loadWorkflows();
                    showWorkflowDetails(workflow);
                }
            });
        });
    }

    private void deleteWorkflow(Workflow workflow) {
        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
        confirm.setTitle("Delete Workflow");
        confirm.setHeaderText("Delete \"" + workflow.getName() + "\"?");
        confirm.setContentText("This action cannot be undone.");

        confirm.showAndWait().ifPresent(response -> {
            if (response == ButtonType.OK) {
                workflowService.deleteWorkflow(workflow.getId());
                loadWorkflows();
                showEmptyState();
                ToastNotification.success("Workflow deleted");
            }
        });
    }

    /**
     * Custom list cell for workflows.
     */
    private class WorkflowListCell extends ListCell<Workflow> {
        @Override
        protected void updateItem(Workflow workflow, boolean empty) {
            super.updateItem(workflow, empty);

            if (empty || workflow == null) {
                setText(null);
                setGraphic(null);
            } else {
                VBox content = new VBox(4);
                content.setPadding(new Insets(8, 12, 8, 12));

                HBox header = new HBox(8);
                header.setAlignment(Pos.CENTER_LEFT);

                Label name = new Label(workflow.getName());
                name.setFont(Font.font("System", FontWeight.SEMI_BOLD, 13));
                name.setTextFill(Color.web(AppTheme.textPrimary()));

                Region spacer = new Region();
                HBox.setHgrow(spacer, Priority.ALWAYS);

                Label status = new Label(workflow.isEnabled() ? "ON" : "OFF");
                status.setStyle(workflow.isEnabled() ?
                        "-fx-background-color: #36B37E20; -fx-text-fill: #36B37E; -fx-padding: 2 6; -fx-background-radius: 3; -fx-font-size: 9;" :
                        "-fx-background-color: #6B778C20; -fx-text-fill: " + AppTheme.textSecondary() + "; -fx-padding: 2 6; -fx-background-radius: 3; -fx-font-size: 9;");

                header.getChildren().addAll(name, spacer, status);

                Label info = new Label(String.format("%d nodes | %s",
                        workflow.getNodes().size(),
                        workflow.getTrigger() != null ? workflow.getTrigger().getType().getDisplayName() : "No trigger"));
                info.setTextFill(Color.web(AppTheme.textSecondary()));
                info.setFont(Font.font("System", 11));

                content.getChildren().addAll(header, info);

                setGraphic(content);
                setText(null);

                // Hover effect
                setOnMouseEntered(e -> setStyle("-fx-background-color: " + AppTheme.bgSecondary() + ";"));
                setOnMouseExited(e -> setStyle("-fx-background-color: transparent;"));
            }
        }
    }
}
