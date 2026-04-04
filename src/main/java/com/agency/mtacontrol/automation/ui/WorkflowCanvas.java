package com.agency.mtacontrol.automation.ui;

import com.agency.mtacontrol.automation.model.*;
import javafx.geometry.Point2D;
import javafx.scene.Cursor;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Pane;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;

import com.agency.mtacontrol.ui.theme.AppTheme;

import java.util.*;
import java.util.function.Consumer;

/**
 * Visual canvas for workflow editing.
 * Supports drag-and-drop node placement, connection drawing, and zoom/pan.
 */
public class WorkflowCanvas extends Pane {

    private static final double NODE_WIDTH = 160;
    private static final double NODE_HEIGHT = 55;
    private static final double PORT_RADIUS = 6;
    private static final double GRID_SIZE = 20;

    private final Canvas canvas;
    private Workflow workflow;

    // Interaction state
    private WorkflowNode selectedNode;
    private WorkflowNode hoveredNode;
    private String hoveredPort;
    private boolean isDraggingNode = false;
    private boolean isDraggingConnection = false;
    private boolean isPanning = false;
    private Point2D dragStart;
    private Point2D connectionStart;
    private String connectionStartNodeId;
    private String connectionStartPort;

    // View state
    private double offsetX = 0;
    private double offsetY = 0;
    private double zoom = 1.0;

    // Callbacks
    private Consumer<WorkflowNode> onNodeSelected;
    private Consumer<WorkflowNode> onNodeDoubleClick;
    private Runnable onWorkflowChanged;

    public WorkflowCanvas() {
        this.canvas = new Canvas();
        getChildren().add(canvas);

        // Bind canvas size to pane size
        canvas.widthProperty().bind(widthProperty());
        canvas.heightProperty().bind(heightProperty());

        // Redraw when size changes
        widthProperty().addListener((obs, old, val) -> redraw());
        heightProperty().addListener((obs, old, val) -> redraw());

        // Mouse handlers
        setupMouseHandlers();

        // Style
        setStyle("-fx-background-color: " + AppTheme.bgPrimary() + ";");
    }

    private void setupMouseHandlers() {
        canvas.setOnMousePressed(this::handleMousePressed);
        canvas.setOnMouseDragged(this::handleMouseDragged);
        canvas.setOnMouseReleased(this::handleMouseReleased);
        canvas.setOnMouseMoved(this::handleMouseMoved);
        canvas.setOnMouseClicked(this::handleMouseClicked);

        // Scroll handling for zoom and pan
        setOnScroll(e -> {
            if (e.isControlDown()) {
                // Ctrl + Scroll = Zoom (centered on mouse position)
                double mouseX = e.getX();
                double mouseY = e.getY();

                // Get world position before zoom
                Point2D worldBefore = screenToWorld(mouseX, mouseY);

                // Apply zoom
                double zoomFactor = e.getDeltaY() > 0 ? 1.1 : 0.9;
                double newZoom = Math.max(0.25, Math.min(3.0, zoom * zoomFactor));

                if (newZoom != zoom) {
                    zoom = newZoom;

                    // Adjust offset to keep mouse position at the same world point
                    offsetX = mouseX - worldBefore.getX() * zoom;
                    offsetY = mouseY - worldBefore.getY() * zoom;
                }
            } else if (e.isShiftDown()) {
                // Shift + Scroll = Horizontal pan (left-right)
                double scrollAmount = e.getDeltaY() * 2.0;
                offsetX += scrollAmount;
            } else {
                // Regular scroll = Pan (vertical scroll pans up/down, horizontal scroll pans left/right)
                // Check for trackpad horizontal scroll
                if (Math.abs(e.getDeltaX()) > 0) {
                    offsetX += e.getDeltaX() * 2.0;
                }
                // Vertical scroll = pan up/down
                if (Math.abs(e.getDeltaY()) > 0) {
                    offsetY += e.getDeltaY() * 2.0;
                }
            }
            redraw();
            e.consume();
        });

        // Make canvas focusable for keyboard events
        setFocusTraversable(true);

        // Keyboard handlers for panning
        setOnKeyPressed(e -> {
            double panAmount = e.isShiftDown() ? 100 : 50; // Faster with shift
            switch (e.getCode()) {
                case LEFT -> { offsetX += panAmount; redraw(); e.consume(); }
                case RIGHT -> { offsetX -= panAmount; redraw(); e.consume(); }
                case UP -> { offsetY += panAmount; redraw(); e.consume(); }
                case DOWN -> { offsetY -= panAmount; redraw(); e.consume(); }
                case PLUS, EQUALS -> { if (e.isControlDown()) { zoomIn(); e.consume(); } }
                case MINUS -> { if (e.isControlDown()) { zoomOut(); e.consume(); } }
                case DIGIT0 -> { if (e.isControlDown()) { resetZoom(); e.consume(); } }
                default -> {}
            }
        });

        // Request focus when clicked
        setOnMouseClicked(e -> requestFocus());
    }

    public void setWorkflow(Workflow workflow) {
        this.workflow = workflow;
        this.selectedNode = null;
        redraw();
    }

    public Workflow getWorkflow() {
        return workflow;
    }

    public void setOnNodeSelected(Consumer<WorkflowNode> handler) {
        this.onNodeSelected = handler;
    }

    public void setOnNodeDoubleClick(Consumer<WorkflowNode> handler) {
        this.onNodeDoubleClick = handler;
    }

    public void setOnWorkflowChanged(Runnable handler) {
        this.onWorkflowChanged = handler;
    }

    /**
     * Add a node at the specified position.
     */
    public void addNode(WorkflowNode node, double x, double y) {
        if (workflow == null) return;

        // Snap to grid
        node.setPositionX(Math.round(x / GRID_SIZE) * GRID_SIZE);
        node.setPositionY(Math.round(y / GRID_SIZE) * GRID_SIZE);

        workflow.addNode(node);
        selectedNode = node;
        notifyNodeSelected();
        notifyWorkflowChanged();
        redraw();
    }

    /**
     * Delete the selected node.
     */
    public void deleteSelectedNode() {
        if (workflow == null || selectedNode == null) return;

        workflow.removeNode(selectedNode.getId());
        selectedNode = null;
        notifyNodeSelected();
        notifyWorkflowChanged();
        redraw();
    }

    /**
     * Get the currently selected node.
     */
    public WorkflowNode getSelectedNode() {
        return selectedNode;
    }

    /**
     * Select a specific node.
     */
    public void selectNode(WorkflowNode node) {
        this.selectedNode = node;
        notifyNodeSelected();
        redraw();
    }

    /**
     * Center the view on all nodes.
     */
    public void centerView() {
        if (workflow == null || workflow.getNodes().isEmpty()) return;

        double minX = Double.MAX_VALUE, maxX = Double.MIN_VALUE;
        double minY = Double.MAX_VALUE, maxY = Double.MIN_VALUE;

        for (WorkflowNode node : workflow.getNodes()) {
            minX = Math.min(minX, node.getPositionX());
            maxX = Math.max(maxX, node.getPositionX() + NODE_WIDTH);
            minY = Math.min(minY, node.getPositionY());
            maxY = Math.max(maxY, node.getPositionY() + NODE_HEIGHT);
        }

        double centerX = (minX + maxX) / 2;
        double centerY = (minY + maxY) / 2;

        offsetX = getWidth() / 2 - centerX * zoom;
        offsetY = getHeight() / 2 - centerY * zoom;

        redraw();
    }

    /**
     * Zoom in by a factor.
     */
    public void zoomIn() {
        zoomBy(1.2);
    }

    /**
     * Zoom out by a factor.
     */
    public void zoomOut() {
        zoomBy(0.8);
    }

    /**
     * Reset zoom to 100%.
     */
    public void resetZoom() {
        zoom = 1.0;
        redraw();
    }

    /**
     * Zoom by a factor, centered on the canvas.
     */
    public void zoomBy(double factor) {
        double centerX = getWidth() / 2;
        double centerY = getHeight() / 2;

        Point2D worldBefore = screenToWorld(centerX, centerY);

        zoom = Math.max(0.25, Math.min(3.0, zoom * factor));

        offsetX = centerX - worldBefore.getX() * zoom;
        offsetY = centerY - worldBefore.getY() * zoom;

        redraw();
    }

    /**
     * Get current zoom level.
     */
    public double getZoom() {
        return zoom;
    }

    /**
     * Set zoom level.
     */
    public void setZoom(double zoom) {
        this.zoom = Math.max(0.25, Math.min(3.0, zoom));
        redraw();
    }

    /**
     * Pan the view by the specified delta.
     */
    public void panBy(double dx, double dy) {
        offsetX += dx;
        offsetY += dy;
        redraw();
    }

    /**
     * Fit all nodes in view.
     */
    public void fitToView() {
        if (workflow == null || workflow.getNodes().isEmpty()) {
            zoom = 1.0;
            offsetX = 0;
            offsetY = 0;
            redraw();
            return;
        }

        double minX = Double.MAX_VALUE, maxX = Double.MIN_VALUE;
        double minY = Double.MAX_VALUE, maxY = Double.MIN_VALUE;

        for (WorkflowNode node : workflow.getNodes()) {
            minX = Math.min(minX, node.getPositionX());
            maxX = Math.max(maxX, node.getPositionX() + NODE_WIDTH);
            minY = Math.min(minY, node.getPositionY());
            maxY = Math.max(maxY, node.getPositionY() + NODE_HEIGHT);
        }

        double contentWidth = maxX - minX + 100; // padding
        double contentHeight = maxY - minY + 100;

        double scaleX = getWidth() / contentWidth;
        double scaleY = getHeight() / contentHeight;

        zoom = Math.max(0.25, Math.min(1.5, Math.min(scaleX, scaleY)));

        double centerX = (minX + maxX) / 2;
        double centerY = (minY + maxY) / 2;

        offsetX = getWidth() / 2 - centerX * zoom;
        offsetY = getHeight() / 2 - centerY * zoom;

        redraw();
    }

    // ============= Drawing =============

    public void redraw() {
        GraphicsContext gc = canvas.getGraphicsContext2D();
        double w = canvas.getWidth();
        double h = canvas.getHeight();

        // Clear
        gc.setFill(Color.web("#FAFBFC"));
        gc.fillRect(0, 0, w, h);

        // Draw grid
        drawGrid(gc, w, h);

        if (workflow == null) {
            drawEmptyState(gc, w, h);
            return;
        }

        gc.save();
        gc.translate(offsetX, offsetY);
        gc.scale(zoom, zoom);

        // Draw connections
        for (NodeConnection conn : workflow.getConnections()) {
            drawConnection(gc, conn);
        }

        // Draw connection being created
        if (isDraggingConnection && connectionStart != null) {
            gc.setStroke(Color.web(AppTheme.PRIMARY));
            gc.setLineDashes(5);
            gc.setLineWidth(2);

            Point2D end = screenToWorld(dragStart.getX(), dragStart.getY());
            gc.strokeLine(connectionStart.getX(), connectionStart.getY(), end.getX(), end.getY());
            gc.setLineDashes(null);
        }

        // Draw nodes
        for (WorkflowNode node : workflow.getNodes()) {
            drawNode(gc, node);
        }

        gc.restore();
    }

    private void drawGrid(GraphicsContext gc, double w, double h) {
        gc.setStroke(Color.web("#E4E7EB"));
        gc.setLineWidth(1);

        double gridSpacing = GRID_SIZE * zoom;
        double startX = offsetX % gridSpacing;
        double startY = offsetY % gridSpacing;

        for (double x = startX; x < w; x += gridSpacing) {
            gc.strokeLine(x, 0, x, h);
        }
        for (double y = startY; y < h; y += gridSpacing) {
            gc.strokeLine(0, y, w, y);
        }
    }

    private void drawEmptyState(GraphicsContext gc, double w, double h) {
        gc.setFill(Color.web(AppTheme.textSecondary()));
        gc.setFont(Font.font("System", FontWeight.NORMAL, 14));
        String text = "Drag nodes from the palette to create your workflow";
        gc.fillText(text, w / 2 - 180, h / 2);
    }

    private void drawNode(GraphicsContext gc, WorkflowNode node) {
        double x = node.getPositionX();
        double y = node.getPositionY();

        boolean isSelected = node == selectedNode;
        boolean isHovered = node == hoveredNode;

        // Get category color
        Color categoryColor = Color.web(node.getCategory().getColor());
        Color bgColor = isSelected ? Color.web("#E6F2FF") : (isHovered ? Color.web("#F8F9FA") : Color.web("#FFFFFF"));
        Color borderColor = isSelected ? Color.web(AppTheme.PRIMARY) : (isHovered ? categoryColor : Color.web(AppTheme.border()));

        // Shadow (enhanced for depth)
        gc.setFill(Color.rgb(9, 30, 66, isSelected ? 0.15 : 0.08));
        gc.fillRoundRect(x + 2, y + 3, NODE_WIDTH, NODE_HEIGHT, 8, 8);

        // Background
        gc.setFill(bgColor);
        gc.fillRoundRect(x, y, NODE_WIDTH, NODE_HEIGHT, 8, 8);

        // Left accent bar (category color)
        gc.setFill(categoryColor);
        gc.fillRoundRect(x, y, 5, NODE_HEIGHT, 5, 5);
        gc.fillRect(x + 2, y, 3, NODE_HEIGHT);

        // Border
        gc.setStroke(borderColor);
        gc.setLineWidth(isSelected ? 2.5 : 1);
        gc.strokeRoundRect(x, y, NODE_WIDTH, NODE_HEIGHT, 8, 8);

        // Icon circle with category color
        gc.setFill(categoryColor);
        gc.fillOval(x + 12, y + 14, 26, 26);

        // Icon letter (white on colored background)
        gc.setFill(Color.WHITE);
        gc.setFont(Font.font("System", FontWeight.BOLD, 13));
        String initial = node.getName().length() > 0 ? node.getName().substring(0, 1).toUpperCase() : "?";
        gc.fillText(initial, x + 21, y + 32);

        // Node name (dark text for readability)
        gc.setFill(Color.web(AppTheme.textPrimary()));
        gc.setFont(Font.font("System", FontWeight.BOLD, 11));
        String name = node.getName();
        if (name.length() > 14) name = name.substring(0, 12) + "...";
        gc.fillText(name, x + 44, y + 24);

        // Node type (muted but visible)
        gc.setFill(Color.web("#5E6C84"));
        gc.setFont(Font.font("System", FontWeight.NORMAL, 9));
        gc.fillText(node.getCategory().getDisplayName(), x + 44, y + 38);

        // Status indicator (top-right)
        if (node.getStatus() != null && node.getStatus() != WorkflowNode.NodeStatus.PENDING) {
            Color statusColor = switch (node.getStatus()) {
                case RUNNING -> Color.web(AppTheme.PRIMARY);
                case COMPLETED -> Color.web(AppTheme.SUCCESS);
                case FAILED -> Color.web(AppTheme.DANGER);
                case SKIPPED -> Color.web("#FF8B00");
                default -> Color.TRANSPARENT;
            };
            // Status badge background
            gc.setFill(Color.WHITE);
            gc.fillOval(x + NODE_WIDTH - 18, y + 6, 12, 12);
            gc.setFill(statusColor);
            gc.fillOval(x + NODE_WIDTH - 16, y + 8, 8, 8);
        }

        // Draw ports
        drawPorts(gc, node, x, y);
    }

    private void drawPorts(GraphicsContext gc, WorkflowNode node, double x, double y) {
        // Input ports (left side)
        List<WorkflowNode.PortDefinition> inputs = node.getInputPorts();
        double inputSpacing = NODE_HEIGHT / (inputs.size() + 1);
        for (int i = 0; i < inputs.size(); i++) {
            double py = y + inputSpacing * (i + 1);
            boolean isHovered = hoveredNode == node && hoveredPort != null &&
                    hoveredPort.equals("in:" + inputs.get(i).id());

            gc.setFill(isHovered ? Color.web(AppTheme.PRIMARY) : Color.web(AppTheme.border()));
            gc.fillOval(x - PORT_RADIUS, py - PORT_RADIUS, PORT_RADIUS * 2, PORT_RADIUS * 2);
            gc.setStroke(Color.web(AppTheme.textSecondary()));
            gc.setLineWidth(1);
            gc.strokeOval(x - PORT_RADIUS, py - PORT_RADIUS, PORT_RADIUS * 2, PORT_RADIUS * 2);
        }

        // Output ports (right side)
        List<WorkflowNode.PortDefinition> outputs = node.getOutputPorts();
        double outputSpacing = NODE_HEIGHT / (outputs.size() + 1);
        for (int i = 0; i < outputs.size(); i++) {
            double py = y + outputSpacing * (i + 1);
            boolean isHovered = hoveredNode == node && hoveredPort != null &&
                    hoveredPort.equals("out:" + outputs.get(i).id());

            gc.setFill(isHovered ? Color.web(AppTheme.PRIMARY) : Color.web(node.getCategory().getColor()));
            gc.fillOval(x + NODE_WIDTH - PORT_RADIUS, py - PORT_RADIUS, PORT_RADIUS * 2, PORT_RADIUS * 2);
            gc.setStroke(Color.WHITE);
            gc.setLineWidth(1);
            gc.strokeOval(x + NODE_WIDTH - PORT_RADIUS, py - PORT_RADIUS, PORT_RADIUS * 2, PORT_RADIUS * 2);
        }
    }

    private void drawConnection(GraphicsContext gc, NodeConnection conn) {
        Optional<WorkflowNode> fromNodeOpt = workflow.getNode(conn.getFromNodeId());
        Optional<WorkflowNode> toNodeOpt = workflow.getNode(conn.getToNodeId());

        if (fromNodeOpt.isEmpty() || toNodeOpt.isEmpty()) return;

        WorkflowNode fromNode = fromNodeOpt.get();
        WorkflowNode toNode = toNodeOpt.get();

        // Calculate port positions
        Point2D start = getOutputPortPosition(fromNode, conn.getFromPort());
        Point2D end = getInputPortPosition(toNode, conn.getToPort());

        // Connection color based on source node category
        Color connColor = Color.web(fromNode.getCategory().getColor()).deriveColor(0, 0.7, 0.9, 0.8);

        // Draw bezier curve with smooth gradient
        gc.setStroke(connColor);
        gc.setLineWidth(2.5);
        gc.setLineCap(javafx.scene.shape.StrokeLineCap.ROUND);

        double controlPointOffset = Math.abs(end.getX() - start.getX()) / 2;
        controlPointOffset = Math.max(60, controlPointOffset);

        gc.beginPath();
        gc.moveTo(start.getX(), start.getY());
        gc.bezierCurveTo(
                start.getX() + controlPointOffset, start.getY(),
                end.getX() - controlPointOffset, end.getY(),
                end.getX(), end.getY()
        );
        gc.stroke();

        // Arrow at end (slightly larger and filled)
        double angle = Math.atan2(end.getY() - (end.getY() - 20), end.getX() - (end.getX() - controlPointOffset / 2));
        double arrowSize = 9;
        gc.setFill(connColor);
        gc.fillPolygon(
                new double[]{
                        end.getX(),
                        end.getX() - arrowSize * Math.cos(angle - Math.PI / 6),
                        end.getX() - arrowSize * Math.cos(angle + Math.PI / 6)
                },
                new double[]{
                        end.getY(),
                        end.getY() - arrowSize * Math.sin(angle - Math.PI / 6),
                        end.getY() - arrowSize * Math.sin(angle + Math.PI / 6)
                },
                3
        );
    }

    private Point2D getOutputPortPosition(WorkflowNode node, String portId) {
        List<WorkflowNode.PortDefinition> outputs = node.getOutputPorts();
        int index = 0;
        for (int i = 0; i < outputs.size(); i++) {
            if (outputs.get(i).id().equals(portId)) {
                index = i;
                break;
            }
        }
        double spacing = NODE_HEIGHT / (outputs.size() + 1);
        return new Point2D(
                node.getPositionX() + NODE_WIDTH,
                node.getPositionY() + spacing * (index + 1)
        );
    }

    private Point2D getInputPortPosition(WorkflowNode node, String portId) {
        List<WorkflowNode.PortDefinition> inputs = node.getInputPorts();
        int index = 0;
        for (int i = 0; i < inputs.size(); i++) {
            if (inputs.get(i).id().equals(portId)) {
                index = i;
                break;
            }
        }
        double spacing = NODE_HEIGHT / (inputs.size() + 1);
        return new Point2D(
                node.getPositionX(),
                node.getPositionY() + spacing * (index + 1)
        );
    }

    // ============= Mouse Handling =============

    private void handleMousePressed(MouseEvent e) {
        Point2D world = screenToWorld(e.getX(), e.getY());
        dragStart = new Point2D(e.getX(), e.getY());

        if (e.getButton() == MouseButton.PRIMARY) {
            // Check if clicking on a port
            PortHitResult portHit = findPortAt(world.getX(), world.getY());
            if (portHit != null && portHit.isOutput) {
                // Start connection drag
                isDraggingConnection = true;
                connectionStartNodeId = portHit.node.getId();
                connectionStartPort = portHit.portId;
                connectionStart = getOutputPortPosition(portHit.node, portHit.portId);
                return;
            }

            // Check if clicking on a node
            WorkflowNode node = findNodeAt(world.getX(), world.getY());
            if (node != null) {
                selectedNode = node;
                isDraggingNode = true;
                notifyNodeSelected();
                redraw();
            } else {
                // Clicking on empty canvas - start panning
                selectedNode = null;
                isPanning = true;
                setCursor(Cursor.MOVE);
                notifyNodeSelected();
                redraw();
            }
        } else if (e.getButton() == MouseButton.MIDDLE || e.getButton() == MouseButton.SECONDARY) {
            // Pan with middle/right button
            isPanning = true;
            setCursor(Cursor.MOVE);
        }
    }

    private void handleMouseDragged(MouseEvent e) {
        double dx = e.getX() - dragStart.getX();
        double dy = e.getY() - dragStart.getY();

        if (isDraggingNode && selectedNode != null) {
            // Move node
            Point2D world = screenToWorld(e.getX(), e.getY());
            double newX = Math.round(world.getX() / GRID_SIZE) * GRID_SIZE - NODE_WIDTH / 2;
            double newY = Math.round(world.getY() / GRID_SIZE) * GRID_SIZE - NODE_HEIGHT / 2;
            selectedNode.setPositionX(newX);
            selectedNode.setPositionY(newY);
            redraw();
        } else if (isDraggingConnection) {
            dragStart = new Point2D(e.getX(), e.getY());
            redraw();
        } else if (isPanning) {
            // Pan the canvas
            offsetX += dx;
            offsetY += dy;
            dragStart = new Point2D(e.getX(), e.getY());
            redraw();
        }
    }

    private void handleMouseReleased(MouseEvent e) {
        if (isDraggingConnection) {
            Point2D world = screenToWorld(e.getX(), e.getY());
            PortHitResult portHit = findPortAt(world.getX(), world.getY());

            if (portHit != null && !portHit.isOutput &&
                    !portHit.node.getId().equals(connectionStartNodeId)) {
                // Create connection
                workflow.connect(connectionStartNodeId, connectionStartPort,
                        portHit.node.getId(), portHit.portId);
                notifyWorkflowChanged();
            }

            isDraggingConnection = false;
            connectionStart = null;
            connectionStartNodeId = null;
            connectionStartPort = null;
            redraw();
        }

        if (isDraggingNode) {
            isDraggingNode = false;
            notifyWorkflowChanged();
        }

        if (isPanning) {
            isPanning = false;
        }

        setCursor(Cursor.DEFAULT);
    }

    private void handleMouseMoved(MouseEvent e) {
        Point2D world = screenToWorld(e.getX(), e.getY());

        WorkflowNode oldHovered = hoveredNode;
        String oldHoveredPort = hoveredPort;

        hoveredNode = findNodeAt(world.getX(), world.getY());
        PortHitResult portHit = findPortAt(world.getX(), world.getY());
        hoveredPort = portHit != null ? (portHit.isOutput ? "out:" : "in:") + portHit.portId : null;

        if (oldHovered != hoveredNode || !Objects.equals(oldHoveredPort, hoveredPort)) {
            redraw();
        }

        // Update cursor
        if (portHit != null) {
            setCursor(Cursor.CROSSHAIR);
        } else if (hoveredNode != null) {
            setCursor(Cursor.HAND);
        } else {
            setCursor(Cursor.DEFAULT);
        }
    }

    private void handleMouseClicked(MouseEvent e) {
        if (e.getClickCount() == 2 && selectedNode != null && onNodeDoubleClick != null) {
            onNodeDoubleClick.accept(selectedNode);
        }
    }

    // ============= Hit Testing =============

    private WorkflowNode findNodeAt(double x, double y) {
        if (workflow == null) return null;

        // Check in reverse order (top nodes first)
        List<WorkflowNode> nodes = new ArrayList<>(workflow.getNodes());
        Collections.reverse(nodes);

        for (WorkflowNode node : nodes) {
            if (x >= node.getPositionX() && x <= node.getPositionX() + NODE_WIDTH &&
                    y >= node.getPositionY() && y <= node.getPositionY() + NODE_HEIGHT) {
                return node;
            }
        }
        return null;
    }

    private PortHitResult findPortAt(double x, double y) {
        if (workflow == null) return null;

        double hitRadius = PORT_RADIUS * 2;

        for (WorkflowNode node : workflow.getNodes()) {
            // Check output ports
            List<WorkflowNode.PortDefinition> outputs = node.getOutputPorts();
            double outputSpacing = NODE_HEIGHT / (outputs.size() + 1);
            for (int i = 0; i < outputs.size(); i++) {
                double px = node.getPositionX() + NODE_WIDTH;
                double py = node.getPositionY() + outputSpacing * (i + 1);
                if (Math.hypot(x - px, y - py) < hitRadius) {
                    return new PortHitResult(node, outputs.get(i).id(), true);
                }
            }

            // Check input ports
            List<WorkflowNode.PortDefinition> inputs = node.getInputPorts();
            double inputSpacing = NODE_HEIGHT / (inputs.size() + 1);
            for (int i = 0; i < inputs.size(); i++) {
                double px = node.getPositionX();
                double py = node.getPositionY() + inputSpacing * (i + 1);
                if (Math.hypot(x - px, y - py) < hitRadius) {
                    return new PortHitResult(node, inputs.get(i).id(), false);
                }
            }
        }
        return null;
    }

    private Point2D screenToWorld(double screenX, double screenY) {
        return new Point2D(
                (screenX - offsetX) / zoom,
                (screenY - offsetY) / zoom
        );
    }

    private void notifyNodeSelected() {
        if (onNodeSelected != null) {
            onNodeSelected.accept(selectedNode);
        }
    }

    private void notifyWorkflowChanged() {
        if (onWorkflowChanged != null) {
            onWorkflowChanged.run();
        }
    }

    private record PortHitResult(WorkflowNode node, String portId, boolean isOutput) {}
}
