package com.agency.mtacontrol.automation.ui;

import com.agency.mtacontrol.automation.engine.NodeResult;
import com.agency.mtacontrol.automation.engine.WorkflowExecution;
import com.agency.mtacontrol.automation.model.Workflow;
import com.agency.mtacontrol.automation.model.WorkflowNode;
import com.agency.mtacontrol.automation.model.WorkflowNode.NodeStatus;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import com.agency.mtacontrol.ui.theme.AppTheme;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.Consumer;

/**
 * Panel that displays live workflow execution trace and logs.
 * Shows progress, node statuses, timing, and output data.
 */
public class ExecutionTracePanel extends VBox {

    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm:ss.SSS");

    private WorkflowExecution currentExecution;
    private Workflow workflow;
    private Consumer<String> onNodeClick;

    // UI Components
    private Label statusLabel;
    private ProgressBar progressBar;
    private Label progressLabel;
    private VBox nodeStatusList;
    private TextArea logArea;
    private TabPane tabPane;
    private VBox outputDataPane;
    private Button clearButton;
    private Button expandCollapseButton;
    private boolean isExpanded = true;

    // Track execution state
    private final Map<String, NodeTraceItem> nodeTraceItems = new LinkedHashMap<>();
    private final List<String> executionLogs = new ArrayList<>();

    public ExecutionTracePanel() {
        setSpacing(0);
        setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-border-color: " + AppTheme.border() + "; -fx-border-width: 1 0 0 0;");
        setPrefHeight(250);
        setMinHeight(100);
        setMaxHeight(400);

        buildUI();
        showIdleState();
    }

    private void buildUI() {
        // Header with status and controls
        HBox header = createHeader();

        // Progress section
        HBox progressSection = createProgressSection();

        // Tab pane for different views
        tabPane = new TabPane();
        tabPane.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        tabPane.setStyle("-fx-background-color: " + AppTheme.surface() + ";");
        VBox.setVgrow(tabPane, Priority.ALWAYS);

        // Node Status Tab
        Tab nodeTab = new Tab("Execution Trace");
        nodeTab.setGraphic(createTabIcon(FontAwesomeSolid.LIST_UL));
        ScrollPane nodeScroll = new ScrollPane();
        nodeScroll.setFitToWidth(true);
        nodeScroll.setStyle("-fx-background-color: transparent; -fx-background: #FAFBFC;");
        nodeStatusList = new VBox(2);
        nodeStatusList.setPadding(new Insets(8));
        nodeStatusList.setStyle("-fx-background-color: " + AppTheme.bgPrimary() + ";");
        nodeScroll.setContent(nodeStatusList);
        nodeTab.setContent(nodeScroll);

        // Logs Tab
        Tab logsTab = new Tab("Logs");
        logsTab.setGraphic(createTabIcon(FontAwesomeSolid.FILE_ALT));
        logArea = new TextArea();
        logArea.setEditable(false);
        logArea.setWrapText(true);
        logArea.setFont(Font.font("Monospace", 11));
        logArea.setStyle("-fx-background-color: #1E1E1E; -fx-text-fill: #D4D4D4;");
        logsTab.setContent(logArea);

        // Output Data Tab
        Tab outputTab = new Tab("Output Data");
        outputTab.setGraphic(createTabIcon(FontAwesomeSolid.DATABASE));
        ScrollPane outputScroll = new ScrollPane();
        outputScroll.setFitToWidth(true);
        outputScroll.setStyle("-fx-background-color: transparent; -fx-background: #FAFBFC;");
        outputDataPane = new VBox(8);
        outputDataPane.setPadding(new Insets(8));
        outputDataPane.setStyle("-fx-background-color: " + AppTheme.bgPrimary() + ";");
        outputScroll.setContent(outputDataPane);
        outputTab.setContent(outputScroll);

        tabPane.getTabs().addAll(nodeTab, logsTab, outputTab);

        getChildren().addAll(header, progressSection, tabPane);
    }

    private HBox createHeader() {
        HBox header = new HBox(12);
        header.setPadding(new Insets(10, 12, 10, 12));
        header.setAlignment(Pos.CENTER_LEFT);
        header.setStyle("-fx-background-color: " + AppTheme.bgPrimary() + "; -fx-border-color: " + AppTheme.border() + "; -fx-border-width: 0 0 1 0;");

        FontIcon icon = new FontIcon(FontAwesomeSolid.PLAY_CIRCLE);
        icon.setIconSize(16);
        icon.setIconColor(Color.web(AppTheme.PRIMARY));

        Label titleLabel = new Label("Execution Trace");
        titleLabel.setFont(Font.font("System", FontWeight.BOLD, 13));
        titleLabel.setTextFill(Color.web(AppTheme.textPrimary()));

        statusLabel = new Label("Idle");
        statusLabel.setFont(Font.font("System", FontWeight.NORMAL, 12));
        statusLabel.setTextFill(Color.web(AppTheme.textSecondary()));
        statusLabel.setPadding(new Insets(2, 8, 2, 8));
        statusLabel.setStyle("-fx-background-color: " + AppTheme.bgSecondary() + "; -fx-background-radius: 10;");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        clearButton = createSmallButton("Clear", "#6B778C");
        clearButton.setOnAction(e -> clearExecution());

        expandCollapseButton = createSmallButton("▼", "#6B778C");
        expandCollapseButton.setOnAction(e -> toggleExpand());

        header.getChildren().addAll(icon, titleLabel, statusLabel, spacer, clearButton, expandCollapseButton);
        return header;
    }

    private HBox createProgressSection() {
        HBox progressSection = new HBox(12);
        progressSection.setPadding(new Insets(8, 12, 8, 12));
        progressSection.setAlignment(Pos.CENTER_LEFT);
        progressSection.setStyle("-fx-background-color: " + AppTheme.surface() + ";");

        progressBar = new ProgressBar(0);
        progressBar.setPrefWidth(200);
        progressBar.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(progressBar, Priority.ALWAYS);

        progressLabel = new Label("0%");
        progressLabel.setMinWidth(50);
        progressLabel.setFont(Font.font("System", FontWeight.BOLD, 12));
        progressLabel.setTextFill(Color.web(AppTheme.textPrimary()));

        progressSection.getChildren().addAll(progressBar, progressLabel);
        return progressSection;
    }

    private FontIcon createTabIcon(FontAwesomeSolid iconType) {
        FontIcon icon = new FontIcon(iconType);
        icon.setIconSize(12);
        icon.setIconColor(Color.web(AppTheme.textSecondary()));
        return icon;
    }

    private Button createSmallButton(String text, String color) {
        Button btn = new Button(text);
        btn.setStyle(String.format(
                "-fx-background-color: transparent; " +
                "-fx-border-color: " + AppTheme.border() + "; " +
                "-fx-border-radius: 3; " +
                "-fx-text-fill: %s; " +
                "-fx-font-size: 11; " +
                "-fx-padding: 2 8; " +
                "-fx-cursor: hand;", color));
        btn.setOnMouseEntered(e -> btn.setStyle(btn.getStyle().replace("transparent", "#F4F5F7")));
        btn.setOnMouseExited(e -> btn.setStyle(btn.getStyle().replace("#F4F5F7", "transparent")));
        return btn;
    }

    // =========== Public API ===========

    /**
     * Set the workflow to track.
     */
    public void setWorkflow(Workflow workflow) {
        this.workflow = workflow;
        initializeNodeTraces();
    }

    /**
     * Start tracking a new execution.
     */
    public void startExecution(WorkflowExecution execution) {
        this.currentExecution = execution;

        Platform.runLater(() -> {
            clearExecution();
            if (workflow == null && execution != null) {
                workflow = execution.getWorkflow();
            }
            initializeNodeTraces();

            statusLabel.setText("Running");
            statusLabel.setStyle("-fx-background-color: #DEEBFF; -fx-background-radius: 10; -fx-text-fill: " + AppTheme.PRIMARY + ";");

            addLog("INFO", "Workflow execution started: " + (workflow != null ? workflow.getName() : "Unknown"));
            addLog("INFO", "Execution ID: " + execution.getId());
        });
    }

    /**
     * Update the execution state.
     */
    public void updateExecution(WorkflowExecution execution) {
        if (execution == null) return;
        this.currentExecution = execution;

        Platform.runLater(() -> {
            // Update progress
            int progress = execution.getProgressPercent();
            progressBar.setProgress(progress / 100.0);
            progressLabel.setText(progress + "%");

            // Update node statuses
            for (NodeResult result : execution.getNodeResults().values()) {
                updateNodeTrace(result);
            }

            // Update status label
            if (execution.isFinished()) {
                if (execution.getStatus() == Workflow.WorkflowStatus.COMPLETED) {
                    statusLabel.setText("Completed");
                    statusLabel.setStyle("-fx-background-color: #E3FCEF; -fx-background-radius: 10; -fx-text-fill: #006644;");
                    addLog("SUCCESS", "Workflow completed successfully");
                } else if (execution.getStatus() == Workflow.WorkflowStatus.FAILED) {
                    statusLabel.setText("Failed");
                    statusLabel.setStyle("-fx-background-color: #FFEBE6; -fx-background-radius: 10; -fx-text-fill: #DE350B;");
                    addLog("ERROR", "Workflow failed: " + execution.getError());
                } else if (execution.getStatus() == Workflow.WorkflowStatus.CANCELLED) {
                    statusLabel.setText("Cancelled");
                    statusLabel.setStyle("-fx-background-color: #FFF0B3; -fx-background-radius: 10; -fx-text-fill: #FF8B00;");
                    addLog("WARN", "Workflow was cancelled");
                }

                // Add final summary
                WorkflowExecution.ExecutionSummary summary = execution.getSummary();
                addLog("INFO", String.format("Summary: %d completed, %d failed, %d skipped out of %d nodes",
                        summary.completedNodes, summary.failedNodes, summary.skippedNodes, summary.totalNodes));
                addLog("INFO", "Duration: " + formatDuration(execution.getDuration()));
            }

            // Scroll to see latest
            logArea.setScrollTop(Double.MAX_VALUE);
        });
    }

    /**
     * Mark a specific node as starting execution.
     */
    public void nodeStarted(String nodeId, String nodeName) {
        Platform.runLater(() -> {
            NodeTraceItem item = nodeTraceItems.get(nodeId);
            if (item != null) {
                item.setStatus(NodeStatus.RUNNING);
                item.setStartTime(Instant.now());
            }
            addLog("INFO", "▶ Starting: " + nodeName);
        });
    }

    /**
     * Mark a node as completed with result.
     */
    public void nodeCompleted(String nodeId, String nodeName, NodeResult result) {
        Platform.runLater(() -> {
            NodeTraceItem item = nodeTraceItems.get(nodeId);
            if (item != null) {
                item.setStatus(result.getStatus());
                item.setEndTime(Instant.now());
                item.setMessage(result.getMessage());
                item.setOutputData(result.getOutputData());
            }

            if (result.getStatus() == NodeStatus.COMPLETED) {
                addLog("SUCCESS", "✓ Completed: " + nodeName + " - " + result.getMessage());
            } else if (result.getStatus() == NodeStatus.FAILED) {
                addLog("ERROR", "✗ Failed: " + nodeName + " - " + result.getMessage());
            } else if (result.getStatus() == NodeStatus.SKIPPED) {
                addLog("WARN", "⊘ Skipped: " + nodeName);
            }

            // Update output data pane
            updateOutputDataPane();
        });
    }

    /**
     * Set handler for node clicks in the trace.
     */
    public void setOnNodeClick(Consumer<String> handler) {
        this.onNodeClick = handler;
    }

    // =========== Private Methods ===========

    private void initializeNodeTraces() {
        nodeTraceItems.clear();
        nodeStatusList.getChildren().clear();

        if (workflow == null) return;

        for (WorkflowNode node : workflow.getNodes()) {
            NodeTraceItem item = new NodeTraceItem(node.getId(), node.getName(), node.getNodeType());
            nodeTraceItems.put(node.getId(), item);
            nodeStatusList.getChildren().add(item);

            // Handle click
            item.setOnMouseClicked(e -> {
                if (onNodeClick != null) {
                    onNodeClick.accept(node.getId());
                }
            });
        }
    }

    private void updateNodeTrace(NodeResult result) {
        NodeTraceItem item = nodeTraceItems.get(result.getNodeId());
        if (item != null) {
            item.setStatus(result.getStatus());
            item.setMessage(result.getMessage());
            if (result.getStartedAt() != null) {
                item.setStartTime(result.getStartedAt());
            }
            if (result.getCompletedAt() != null) {
                item.setEndTime(result.getCompletedAt());
            }
            item.setOutputData(result.getOutputData());
        }
    }

    private void updateOutputDataPane() {
        outputDataPane.getChildren().clear();

        for (NodeTraceItem item : nodeTraceItems.values()) {
            if (item.getOutputData() != null && !item.getOutputData().isEmpty()) {
                VBox nodeOutput = new VBox(4);
                nodeOutput.setPadding(new Insets(8));
                nodeOutput.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-border-color: " + AppTheme.border() + "; -fx-border-radius: 4; -fx-background-radius: 4;");

                Label nodeLabel = new Label(item.getNodeName());
                nodeLabel.setFont(Font.font("System", FontWeight.BOLD, 12));
                nodeLabel.setTextFill(Color.web(AppTheme.textPrimary()));

                TextArea dataArea = new TextArea(formatOutputData(item.getOutputData()));
                dataArea.setEditable(false);
                dataArea.setWrapText(true);
                dataArea.setPrefRowCount(3);
                dataArea.setFont(Font.font("Monospace", 10));
                dataArea.setStyle("-fx-background-color: " + AppTheme.bgSecondary() + ";");

                nodeOutput.getChildren().addAll(nodeLabel, dataArea);
                outputDataPane.getChildren().add(nodeOutput);
            }
        }

        if (outputDataPane.getChildren().isEmpty()) {
            Label emptyLabel = new Label("No output data yet");
            emptyLabel.setTextFill(Color.web(AppTheme.textSecondary()));
            outputDataPane.getChildren().add(emptyLabel);
        }
    }

    private void addLog(String level, String message) {
        String timestamp = LocalDateTime.now().format(TIME_FORMAT);
        String levelColor = switch (level) {
            case "ERROR" -> "\u001B[31m";
            case "WARN" -> "\u001B[33m";
            case "SUCCESS" -> "\u001B[32m";
            case "DEBUG" -> "\u001B[36m";
            default -> "";
        };

        String logEntry = String.format("[%s] [%s] %s", timestamp, level, message);
        executionLogs.add(logEntry);

        // Update log area
        StringBuilder sb = new StringBuilder();
        for (String log : executionLogs) {
            sb.append(log).append("\n");
        }
        logArea.setText(sb.toString());
        logArea.setScrollTop(Double.MAX_VALUE);
    }

    private void clearExecution() {
        currentExecution = null;
        progressBar.setProgress(0);
        progressLabel.setText("0%");
        executionLogs.clear();
        logArea.clear();
        outputDataPane.getChildren().clear();

        // Reset node traces
        for (NodeTraceItem item : nodeTraceItems.values()) {
            item.reset();
        }

        showIdleState();
    }

    private void showIdleState() {
        statusLabel.setText("Idle");
        statusLabel.setStyle("-fx-background-color: " + AppTheme.bgSecondary() + "; -fx-background-radius: 10; -fx-text-fill: " + AppTheme.textSecondary() + ";");
    }

    private void toggleExpand() {
        isExpanded = !isExpanded;
        if (isExpanded) {
            setPrefHeight(250);
            setMaxHeight(400);
            tabPane.setVisible(true);
            tabPane.setManaged(true);
            expandCollapseButton.setText("▼");
        } else {
            setPrefHeight(60);
            setMaxHeight(60);
            tabPane.setVisible(false);
            tabPane.setManaged(false);
            expandCollapseButton.setText("▲");
        }
    }

    private String formatDuration(Duration d) {
        if (d == null) return "N/A";
        long seconds = d.getSeconds();
        long millis = d.toMillisPart();
        if (seconds < 60) return seconds + "." + (millis / 100) + "s";
        if (seconds < 3600) return (seconds / 60) + "m " + (seconds % 60) + "s";
        return (seconds / 3600) + "h " + ((seconds % 3600) / 60) + "m";
    }

    private String formatOutputData(Map<String, Object> data) {
        if (data == null || data.isEmpty()) return "{}";
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Object> entry : data.entrySet()) {
            sb.append(entry.getKey()).append(": ");
            Object value = entry.getValue();
            if (value instanceof List) {
                sb.append("[").append(((List<?>) value).size()).append(" items]");
            } else if (value instanceof Map) {
                sb.append("{").append(((Map<?, ?>) value).size()).append(" entries}");
            } else {
                String strVal = String.valueOf(value);
                if (strVal.length() > 50) {
                    sb.append(strVal.substring(0, 50)).append("...");
                } else {
                    sb.append(strVal);
                }
            }
            sb.append("\n");
        }
        return sb.toString();
    }

    // =========== Inner Class: NodeTraceItem ===========

    /**
     * Individual node trace item in the execution list.
     */
    private static class NodeTraceItem extends HBox {

        private final String nodeId;
        private final String nodeName;
        private final String nodeType;

        private final FontIcon statusIcon;
        private final Label nameLabel;
        private final Label messageLabel;
        private final Label durationLabel;

        private NodeStatus status = NodeStatus.PENDING;
        private Instant startTime;
        private Instant endTime;
        private Map<String, Object> outputData;

        public NodeTraceItem(String nodeId, String nodeName, String nodeType) {
            this.nodeId = nodeId;
            this.nodeName = nodeName;
            this.nodeType = nodeType;

            setSpacing(8);
            setPadding(new Insets(6, 10, 6, 10));
            setAlignment(Pos.CENTER_LEFT);
            setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-background-radius: 4; -fx-border-color: #EBECF0; -fx-border-radius: 4; -fx-cursor: hand;");

            // Hover effect
            setOnMouseEntered(e -> setStyle(getStyle().replace("#FFFFFF", "#F4F5F7")));
            setOnMouseExited(e -> setStyle(getStyle().replace("#F4F5F7", "#FFFFFF")));

            // Status icon
            statusIcon = new FontIcon(FontAwesomeSolid.CIRCLE);
            statusIcon.setIconSize(10);
            statusIcon.setIconColor(Color.web("#C1C7D0"));

            // Node name
            nameLabel = new Label(nodeName);
            nameLabel.setFont(Font.font("System", FontWeight.NORMAL, 12));
            nameLabel.setTextFill(Color.web(AppTheme.textPrimary()));
            nameLabel.setMaxWidth(150);

            // Type badge
            Label typeLabel = new Label(nodeType);
            typeLabel.setFont(Font.font("System", FontWeight.NORMAL, 9));
            typeLabel.setTextFill(Color.web(AppTheme.textSecondary()));
            typeLabel.setPadding(new Insets(1, 6, 1, 6));
            typeLabel.setStyle("-fx-background-color: " + AppTheme.bgSecondary() + "; -fx-background-radius: 8;");

            // Spacer
            Region spacer = new Region();
            HBox.setHgrow(spacer, Priority.ALWAYS);

            // Message
            messageLabel = new Label("");
            messageLabel.setFont(Font.font("System", FontWeight.NORMAL, 10));
            messageLabel.setTextFill(Color.web(AppTheme.textSecondary()));
            messageLabel.setMaxWidth(150);

            // Duration
            durationLabel = new Label("");
            durationLabel.setFont(Font.font("System", FontWeight.NORMAL, 10));
            durationLabel.setTextFill(Color.web("#97A0AF"));
            durationLabel.setMinWidth(50);
            durationLabel.setAlignment(Pos.CENTER_RIGHT);

            getChildren().addAll(statusIcon, nameLabel, typeLabel, spacer, messageLabel, durationLabel);
        }

        public void setStatus(NodeStatus status) {
            this.status = status;
            updateStatusIcon();
        }

        public void setStartTime(Instant time) {
            this.startTime = time;
            updateDuration();
        }

        public void setEndTime(Instant time) {
            this.endTime = time;
            updateDuration();
        }

        public void setMessage(String message) {
            if (message != null && message.length() > 30) {
                messageLabel.setText(message.substring(0, 30) + "...");
                messageLabel.setTooltip(new Tooltip(message));
            } else {
                messageLabel.setText(message != null ? message : "");
            }
        }

        public void setOutputData(Map<String, Object> data) {
            this.outputData = data;
        }

        public Map<String, Object> getOutputData() {
            return outputData;
        }

        public String getNodeName() {
            return nodeName;
        }

        public void reset() {
            status = NodeStatus.PENDING;
            startTime = null;
            endTime = null;
            outputData = null;
            messageLabel.setText("");
            durationLabel.setText("");
            updateStatusIcon();
        }

        private void updateStatusIcon() {
            switch (status) {
                case PENDING -> {
                    statusIcon.setIconCode(FontAwesomeSolid.CIRCLE);
                    statusIcon.setIconColor(Color.web("#C1C7D0"));
                }
                case RUNNING -> {
                    statusIcon.setIconCode(FontAwesomeSolid.SPINNER);
                    statusIcon.setIconColor(Color.web(AppTheme.PRIMARY));
                }
                case COMPLETED -> {
                    statusIcon.setIconCode(FontAwesomeSolid.CHECK_CIRCLE);
                    statusIcon.setIconColor(Color.web(AppTheme.SUCCESS));
                }
                case FAILED -> {
                    statusIcon.setIconCode(FontAwesomeSolid.TIMES_CIRCLE);
                    statusIcon.setIconColor(Color.web(AppTheme.DANGER));
                }
                case SKIPPED -> {
                    statusIcon.setIconCode(FontAwesomeSolid.MINUS_CIRCLE);
                    statusIcon.setIconColor(Color.web("#FF8B00"));
                }
            }
        }

        private void updateDuration() {
            if (startTime != null) {
                Instant end = endTime != null ? endTime : Instant.now();
                Duration d = Duration.between(startTime, end);
                long millis = d.toMillis();
                if (millis < 1000) {
                    durationLabel.setText(millis + "ms");
                } else if (millis < 60000) {
                    durationLabel.setText(String.format("%.1fs", millis / 1000.0));
                } else {
                    durationLabel.setText(String.format("%dm %ds", millis / 60000, (millis % 60000) / 1000));
                }
            }
        }
    }
}
