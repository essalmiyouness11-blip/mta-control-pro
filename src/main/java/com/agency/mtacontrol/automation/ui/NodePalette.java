package com.agency.mtacontrol.automation.ui;

import com.agency.mtacontrol.automation.model.WorkflowNode;
import com.agency.mtacontrol.automation.model.WorkflowNode.*;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.control.*;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.Dragboard;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import com.agency.mtacontrol.ui.theme.AppTheme;

import java.util.*;
import java.util.function.Supplier;

/**
 * Professional Jira-style node palette for workflow automation.
 * Groups all available operations by category with clear visibility.
 */
public class NodePalette extends VBox {

    private static final Map<NodeCategory, List<NodeTemplate>> NODE_TEMPLATES = new LinkedHashMap<>();
    private TextField searchField;
    private VBox contentBox;

    static {
        // ========== TRIGGER NODES ==========
        NODE_TEMPLATES.put(NodeCategory.TRIGGER, List.of(
                new NodeTemplate("Manual Trigger", "Start workflow manually on demand",
                        FontAwesomeSolid.PLAY_CIRCLE, ManualTriggerNode::new),
                new NodeTemplate("Schedule Trigger", "Run on a cron schedule",
                        FontAwesomeSolid.CLOCK, ScheduleTriggerNode::new),
                new NodeTemplate("Event Trigger", "Trigger on system events",
                        FontAwesomeSolid.BOLT, EventTriggerNode::new)
        ));

        // ========== AWS OPERATIONS ==========
        NODE_TEMPLATES.put(NodeCategory.AWS, List.of(
                new NodeTemplate("Allocate Elastic IP", "Allocate new AWS Elastic IP address",
                        FontAwesomeSolid.PLUS_CIRCLE, AllocateIPNode::new),
                new NodeTemplate("Release Elastic IP", "Release Elastic IP back to AWS pool",
                        FontAwesomeSolid.MINUS_CIRCLE, ReleaseIPNode::new),
                new NodeTemplate("Get EC2 Instances", "List and filter EC2 instances",
                        FontAwesomeSolid.SERVER, GetInstancesNode::new),
                new NodeTemplate("Set AWS PTR", "Configure PTR record via AWS",
                        FontAwesomeSolid.EXCHANGE_ALT, SetPTRNode::new),
                new NodeTemplate("Remove AWS PTR", "Remove PTR/rDNS record from Elastic IP",
                        FontAwesomeSolid.ERASER, RemovePTRNode::new),
                new NodeTemplate("Start Instance", "Start stopped EC2 instance",
                        FontAwesomeSolid.PLAY, StartInstanceNode::new),
                new NodeTemplate("Stop Instance", "Stop running EC2 instance",
                        FontAwesomeSolid.STOP, StopInstanceNode::new),
                new NodeTemplate("Associate EIP", "Associate Elastic IP with instance",
                        FontAwesomeSolid.LINK, AssociateIPNode::new),
                new NodeTemplate("Disassociate EIP", "Remove Elastic IP from instance",
                        FontAwesomeSolid.UNLINK, DisassociateIPNode::new)
        ));

        // ========== DNS & EMAIL OPERATIONS ==========
        NODE_TEMPLATES.put(NodeCategory.DNS, List.of(
                // SPF/DMARC
                new NodeTemplate("Update SPF Record", "Configure SPF for email authentication",
                        FontAwesomeSolid.SHIELD_ALT, UpdateSPFNode::new),
                new NodeTemplate("Update DMARC Record", "Configure DMARC policy",
                        FontAwesomeSolid.USER_SHIELD, UpdateDMARCNode::new),
                // DKIM
                new NodeTemplate("Generate DKIM Keys", "Create DKIM key pair for domain",
                        FontAwesomeSolid.KEY, GenerateDKIMNode::new),
                new NodeTemplate("Deploy DKIM Config", "Deploy DKIM to PowerMTA server",
                        FontAwesomeSolid.UPLOAD, DeployDKIMNode::new),
                // DNS Records
                new NodeTemplate("Set A Record", "Create/update DNS A record",
                        FontAwesomeSolid.MAP_MARKER_ALT, SetARecordNode::new),
                new NodeTemplate("Set TXT Record", "Create/update DNS TXT record",
                        FontAwesomeSolid.FILE_ALT, SetTxtRecordNode::new),
                new NodeTemplate("Set PTR Record", "Configure reverse DNS PTR record",
                        FontAwesomeSolid.REPLY, SetPtrRecordNode::new),
                new NodeTemplate("Delete DNS Record", "Remove DNS record",
                        FontAwesomeSolid.TRASH_ALT, DeleteDnsRecordNode::new),
                // Desec DNS Operations
                new NodeTemplate("Desec Delete A Record", "Delete A record from Desec.io",
                        FontAwesomeSolid.TRASH, DesecDeleteARecordNode::new),
                new NodeTemplate("Desec Create A Record", "Create A record in Desec.io",
                        FontAwesomeSolid.PLUS, DesecCreateARecordNode::new),
                new NodeTemplate("Desec Set SPF", "Create SPF record in Desec.io",
                        FontAwesomeSolid.SHIELD_ALT, DesecSetSpfNode::new),
                new NodeTemplate("Desec Set DMARC", "Create DMARC record in Desec.io",
                        FontAwesomeSolid.USER_SHIELD, DesecSetDmarcNode::new),
                // Verification
                new NodeTemplate("Verify DNS", "Check DNS propagation status",
                        FontAwesomeSolid.CHECK_DOUBLE, VerifyDnsNode::new)
        ));

        // ========== SSH & SERVER OPERATIONS ==========
        NODE_TEMPLATES.put(NodeCategory.SSH, List.of(
                // Basic SSH
                new NodeTemplate("SSH Command", "Execute command on remote server",
                        FontAwesomeSolid.TERMINAL, SSHCommandNode::new),
                new NodeTemplate("SSH Sudo Command", "Execute command with sudo",
                        FontAwesomeSolid.USER_COG, SSHSudoCommandNode::new),
                // File Operations
                new NodeTemplate("Upload File", "Upload file to remote server",
                        FontAwesomeSolid.CLOUD_UPLOAD_ALT, UploadFileNode::new),
                new NodeTemplate("Download File", "Download file from server",
                        FontAwesomeSolid.CLOUD_DOWNLOAD_ALT, DownloadFileNode::new),
                new NodeTemplate("Deploy Config", "Deploy configuration file",
                        FontAwesomeSolid.FILE_CODE, DeployConfigNode::new),
                // PMTA Operations
                new NodeTemplate("PMTA Restart", "Restart PowerMTA service",
                        FontAwesomeSolid.REDO, PmtaRestartNode::new),
                new NodeTemplate("PMTA Reload", "Reload PowerMTA configuration",
                        FontAwesomeSolid.SYNC, PmtaReloadNode::new),
                new NodeTemplate("PMTA Status", "Get PowerMTA service status",
                        FontAwesomeSolid.INFO_CIRCLE, PmtaStatusNode::new),
                new NodeTemplate("Flush Queue", "Flush PowerMTA mail queue",
                        FontAwesomeSolid.BROOM, PmtaFlushNode::new),
                // Health & Monitoring
                new NodeTemplate("Health Check", "Run server health diagnostics",
                        FontAwesomeSolid.HEARTBEAT, HealthCheckNode::new),
                new NodeTemplate("RBL Check", "Check IP against blacklists",
                        FontAwesomeSolid.BAN, RblCheckNode::new)
        ));

        // ========== LOGIC & FLOW CONTROL ==========
        NODE_TEMPLATES.put(NodeCategory.LOGIC, List.of(
                new NodeTemplate("Condition", "If/else branching logic",
                        FontAwesomeSolid.CODE_BRANCH, ConditionNode::new),
                new NodeTemplate("Loop", "Iterate over a collection",
                        FontAwesomeSolid.RETWEET, LoopNode::new),
                new NodeTemplate("Delay", "Wait for specified duration",
                        FontAwesomeSolid.HOURGLASS_HALF, DelayNode::new),
                new NodeTemplate("Set Variable", "Set or modify workflow variable",
                        FontAwesomeSolid.EQUALS, SetVariableNode::new),
                new NodeTemplate("Switch", "Multi-way branching based on value",
                        FontAwesomeSolid.RANDOM, SwitchNode::new),
                new NodeTemplate("Try/Catch", "Error handling block",
                        FontAwesomeSolid.EXCLAMATION_TRIANGLE, TryCatchNode::new),
                new NodeTemplate("Parallel", "Execute branches in parallel",
                        FontAwesomeSolid.COLUMNS, ParallelNode::new),
                // Advanced Logic
                new NodeTemplate("Wait & Verify", "Wait and verify condition with retries",
                        FontAwesomeSolid.CLOCK, WaitAndVerifyNode::new),
                new NodeTemplate("Group By", "Group items by prefix/size/field",
                        FontAwesomeSolid.LAYER_GROUP, GroupByNode::new),
                new NodeTemplate("Build SPF Record", "Build SPF record from IPs",
                        FontAwesomeSolid.SHIELD_ALT, BuildSPFRecordNode::new),
                new NodeTemplate("Collect Results", "Collect values across loop iterations",
                        FontAwesomeSolid.DATABASE, CollectResultsNode::new)
        ));

        // ========== UTILITIES ==========
        NODE_TEMPLATES.put(NodeCategory.UTILITY, List.of(
                new NodeTemplate("Workflow Config", "Configure workflow settings",
                        FontAwesomeSolid.COG, WorkflowConfigNode::new),
                new NodeTemplate("Log Message", "Write to workflow log",
                        FontAwesomeSolid.FILE_ALT, LogNode::new),
                new NodeTemplate("Toast Notification", "Show UI notification",
                        FontAwesomeSolid.BELL, NotificationNode::new),
                new NodeTemplate("Email Alert", "Send email notification",
                        FontAwesomeSolid.ENVELOPE, EmailAlertNode::new),
                new NodeTemplate("HTTP Request", "Make HTTP API call",
                        FontAwesomeSolid.GLOBE, HttpRequestNode::new),
                new NodeTemplate("Format Text", "Format string with variables",
                        FontAwesomeSolid.TEXT_HEIGHT, FormatTextNode::new),
                new NodeTemplate("JSON Parse", "Parse and extract JSON data",
                        FontAwesomeSolid.CODE, JsonParseNode::new)
        ));
    }

    public NodePalette() {
        setSpacing(0);
        setPadding(new Insets(0));
        setStyle("-fx-background-color: " + AppTheme.surface() + ";");
        setPrefWidth(280);
        setMinWidth(260);

        // Header
        VBox headerBox = new VBox(4);
        headerBox.setPadding(new Insets(16, 16, 12, 16));
        headerBox.setStyle("-fx-background-color: " + AppTheme.bgPrimary() + "; -fx-border-color: " + AppTheme.border() + "; -fx-border-width: 0 0 1 0;");

        Label header = new Label("Node Library");
        header.setFont(Font.font("System", FontWeight.BOLD, 16));
        header.setTextFill(Color.web(AppTheme.textPrimary()));

        Label subtitle = new Label("Drag nodes to canvas to build workflow");
        subtitle.setFont(Font.font("System", 11));
        subtitle.setTextFill(Color.web(AppTheme.textSecondary()));

        headerBox.getChildren().addAll(header, subtitle);

        // Search field with icon
        HBox searchBox = new HBox(8);
        searchBox.setPadding(new Insets(12, 16, 12, 16));
        searchBox.setAlignment(Pos.CENTER_LEFT);
        searchBox.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-border-color: " + AppTheme.border() + "; -fx-border-width: 0 0 1 0;");

        FontIcon searchIcon = new FontIcon(FontAwesomeSolid.SEARCH);
        searchIcon.setIconSize(14);
        searchIcon.setIconColor(Color.web(AppTheme.textSecondary()));

        searchField = new TextField();
        searchField.setPromptText("Search nodes...");
        searchField.setStyle(
                "-fx-background-color: " + AppTheme.bgSecondary() + "; " +
                "-fx-background-radius: 4; " +
                "-fx-border-color: transparent; " +
                "-fx-border-radius: 4; " +
                "-fx-padding: 8 12; " +
                "-fx-font-size: 12;"
        );
        HBox.setHgrow(searchField, Priority.ALWAYS);

        searchField.textProperty().addListener((obs, old, val) -> filterNodes(val));
        searchField.focusedProperty().addListener((obs, old, focused) -> {
            if (focused) {
                searchField.setStyle(searchField.getStyle().replace(
                        "-fx-border-color: transparent",
                        "-fx-border-color: #0052CC"
                ));
            } else {
                searchField.setStyle(searchField.getStyle().replace(
                        "-fx-border-color: #0052CC",
                        "-fx-border-color: transparent"
                ));
            }
        });

        searchBox.getChildren().addAll(searchIcon, searchField);

        // Content area with scroll
        contentBox = new VBox(0);
        contentBox.setStyle("-fx-background-color: " + AppTheme.surface() + ";");

        ScrollPane scrollPane = new ScrollPane(contentBox);
        scrollPane.setFitToWidth(true);
        scrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scrollPane.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-background: #FFFFFF;");
        VBox.setVgrow(scrollPane, Priority.ALWAYS);

        getChildren().addAll(headerBox, searchBox, scrollPane);

        // Build initial content
        buildNodeList("");
    }

    private void filterNodes(String filter) {
        buildNodeList(filter.toLowerCase().trim());
    }

    private void buildNodeList(String filter) {
        contentBox.getChildren().clear();

        for (Map.Entry<NodeCategory, List<NodeTemplate>> entry : NODE_TEMPLATES.entrySet()) {
            NodeCategory category = entry.getKey();
            List<NodeTemplate> templates = entry.getValue();

            // Filter templates
            List<NodeTemplate> filtered = templates.stream()
                    .filter(t -> filter.isEmpty() ||
                            t.name.toLowerCase().contains(filter) ||
                            t.description.toLowerCase().contains(filter) ||
                            category.getDisplayName().toLowerCase().contains(filter))
                    .toList();

            if (filtered.isEmpty()) continue;

            // Category section
            VBox categorySection = createCategorySection(category, filtered);
            contentBox.getChildren().add(categorySection);
        }
    }

    private VBox createCategorySection(NodeCategory category, List<NodeTemplate> templates) {
        VBox section = new VBox(0);

        // Category header
        HBox header = new HBox(10);
        header.setAlignment(Pos.CENTER_LEFT);
        header.setPadding(new Insets(12, 16, 10, 16));
        header.setStyle(String.format(
                "-fx-background-color: %s; " +
                "-fx-border-color: %s; " +
                "-fx-border-width: 0 0 0 4;",
                AppTheme.bgSecondary(), category.getColor()
        ));

        // Category icon
        FontIcon categoryIcon = getCategoryIcon(category);
        categoryIcon.setIconSize(16);
        categoryIcon.setIconColor(Color.web(category.getColor()));

        // Category title and count
        VBox titleBox = new VBox(2);
        Label titleLabel = new Label(category.getDisplayName());
        titleLabel.setFont(Font.font("System", FontWeight.BOLD, 13));
        titleLabel.setTextFill(Color.web(AppTheme.textPrimary()));

        Label countLabel = new Label(templates.size() + " nodes");
        countLabel.setFont(Font.font("System", 10));
        countLabel.setTextFill(Color.web(AppTheme.textSecondary()));

        titleBox.getChildren().addAll(titleLabel, countLabel);
        HBox.setHgrow(titleBox, Priority.ALWAYS);

        header.getChildren().addAll(categoryIcon, titleBox);

        // Nodes container
        VBox nodesContainer = new VBox(6);
        nodesContainer.setPadding(new Insets(8, 12, 12, 12));
        nodesContainer.setStyle("-fx-background-color: " + AppTheme.surface() + ";");

        for (NodeTemplate template : templates) {
            nodesContainer.getChildren().add(createNodeItem(template, category));
        }

        section.getChildren().addAll(header, nodesContainer);
        return section;
    }

    private FontIcon getCategoryIcon(NodeCategory category) {
        return switch (category) {
            case TRIGGER -> new FontIcon(FontAwesomeSolid.PLAY_CIRCLE);
            case AWS -> new FontIcon(FontAwesomeSolid.CLOUD);
            case DNS -> new FontIcon(FontAwesomeSolid.GLOBE);
            case SSH -> new FontIcon(FontAwesomeSolid.TERMINAL);
            case LOGIC -> new FontIcon(FontAwesomeSolid.PROJECT_DIAGRAM);
            case UTILITY -> new FontIcon(FontAwesomeSolid.TOOLS);
        };
    }

    private HBox createNodeItem(NodeTemplate template, NodeCategory category) {
        HBox item = new HBox(12);
        item.setAlignment(Pos.CENTER_LEFT);
        item.setPadding(new Insets(10, 14, 10, 14));

        String defaultStyle = String.format(
                "-fx-background-color: " + AppTheme.surface() + "; " +
                "-fx-background-radius: 8; " +
                "-fx-border-color: #E4E6EA; " +
                "-fx-border-radius: 8; " +
                "-fx-border-width: 1; " +
                "-fx-effect: dropshadow(gaussian, rgba(0,0,0,0.04), 4, 0, 0, 1);"
        );
        item.setStyle(defaultStyle);

        // Icon container with category color background
        StackPane iconContainer = new StackPane();
        iconContainer.setMinSize(36, 36);
        iconContainer.setMaxSize(36, 36);
        iconContainer.setStyle(String.format(
                "-fx-background-color: %s20; " +
                "-fx-background-radius: 8;",
                category.getColor()
        ));

        FontIcon icon = new FontIcon(template.icon);
        icon.setIconSize(16);
        icon.setIconColor(Color.web(category.getColor()));
        iconContainer.getChildren().add(icon);

        // Text content
        VBox textBox = new VBox(3);
        Label nameLabel = new Label(template.name);
        nameLabel.setFont(Font.font("System", FontWeight.BOLD, 12));
        nameLabel.setTextFill(Color.web(AppTheme.textPrimary()));

        Label descLabel = new Label(template.description);
        descLabel.setFont(Font.font("System", FontWeight.NORMAL, 10));
        descLabel.setTextFill(Color.web(AppTheme.textSecondary()));
        descLabel.setWrapText(true);
        descLabel.setMaxWidth(180);

        textBox.getChildren().addAll(nameLabel, descLabel);
        HBox.setHgrow(textBox, Priority.ALWAYS);

        item.getChildren().addAll(iconContainer, textBox);

        // Hover effect
        String hoverStyle = String.format(
                "-fx-background-color: %s10; " +
                "-fx-background-radius: 8; " +
                "-fx-border-color: %s; " +
                "-fx-border-radius: 8; " +
                "-fx-border-width: 1; " +
                "-fx-effect: dropshadow(gaussian, rgba(0,0,0,0.08), 6, 0, 0, 2);",
                category.getColor(), category.getColor()
        );

        item.setOnMouseEntered(e -> {
            item.setStyle(hoverStyle);
            item.setCursor(Cursor.HAND);
        });
        item.setOnMouseExited(e -> {
            item.setStyle(defaultStyle);
            item.setCursor(Cursor.DEFAULT);
        });

        // Drag support
        item.setOnDragDetected(e -> {
            Dragboard db = item.startDragAndDrop(TransferMode.COPY);
            ClipboardContent content = new ClipboardContent();
            content.putString(template.name);
            db.setContent(content);
            item.getProperties().put("nodeFactory", template.factory);
            e.consume();
        });

        item.setUserData(template.factory);

        return item;
    }

    /**
     * Get all node templates for a category.
     */
    public static List<NodeTemplate> getTemplatesForCategory(NodeCategory category) {
        return NODE_TEMPLATES.getOrDefault(category, List.of());
    }

    /**
     * Get all categories.
     */
    public static Set<NodeCategory> getCategories() {
        return NODE_TEMPLATES.keySet();
    }

    /**
     * Create a node from a template name.
     */
    public static WorkflowNode createNode(String templateName) {
        for (List<NodeTemplate> templates : NODE_TEMPLATES.values()) {
            for (NodeTemplate template : templates) {
                if (template.name.equals(templateName)) {
                    return template.factory.get();
                }
            }
        }
        return null;
    }

    /**
     * Node template definition with icon support.
     */
    public record NodeTemplate(
            String name,
            String description,
            FontAwesomeSolid icon,
            Supplier<WorkflowNode> factory
    ) {}
}
