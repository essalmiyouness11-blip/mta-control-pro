package com.agency.mtacontrol.ui.components.diagnostics;

import com.agency.mtacontrol.service.OperationManager.LogEntry;
import com.agency.mtacontrol.service.OperationManager.Operation;
import com.agency.mtacontrol.ui.components.BaseDialog;
import com.agency.mtacontrol.ui.components.ToastNotification;
import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Circle;
import javafx.scene.paint.Color;
import javafx.util.Duration;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;

/**
 * Live "tail -f" for an operation's logs. Binds to {@link Operation#getStructuredLogs()}
 * and redraws on a short timer so the user sees log lines stream in while the
 * op runs. Auto-scrolls to bottom unless the user scrolls up (sticky-bottom
 * behavior familiar from terminals and Kubernetes dashboards).
 */
public class OperationLogTailDialog extends BaseDialog<Void> {

    private final Operation operation;
    private final VBox logBox = new VBox(0);
    private final ScrollPane scroll = new ScrollPane();
    private final Timeline refresher;
    private final CheckBox follow = new CheckBox("Follow");
    private int lastRenderedCount = -1;

    public OperationLogTailDialog(Operation operation) {
        super("Live Log · " + (operation != null ? operation.getName() : "Operation"),
                FontAwesomeSolid.STREAM, DialogType.DEFAULT);
        this.operation = operation;

        setHeaderDescription("Streaming logs — updates every 500ms while the operation runs.");
        setResponsiveSize(0.55, 0.7, 720, 1100, 480, 760);
        setResultConverter(btn -> null);

        addContent(buildContent());

        Button close = new Button("Close");
        styleSecondaryButton(close);
        close.setOnAction(e -> close());
        setFooterButtons(close);

        // 500ms tick — cheap: only appends the delta, doesn't rebuild the whole log.
        refresher = new Timeline(new KeyFrame(Duration.millis(500), e -> refresh()));
        refresher.setCycleCount(Timeline.INDEFINITE);
        refresher.play();

        // Stop the timer when the dialog closes, avoiding a background wake-up leak.
        setOnHidden(e -> refresher.stop());

        refresh();
    }

    private Node buildContent() {
        VBox root = new VBox(8);
        root.setPadding(new Insets(10, 14, 10, 14));

        HBox toolbar = new HBox(10);
        toolbar.setAlignment(Pos.CENTER_LEFT);

        Circle statusDot = new Circle(5);
        statusDot.setFill(Color.web(AppTheme.INFO));
        Label statusLbl = new Label(operation != null ? operation.getStatus().getDisplayName() : "—");
        statusLbl.setStyle("-fx-font-size: 11px; -fx-font-weight: 700; -fx-text-fill: " + AppTheme.INFO + ";");
        if (operation != null) {
            operation.statusProperty().addListener((obs, o, n) -> Platform.runLater(() -> {
                statusLbl.setText(n.getDisplayName());
                statusLbl.setStyle("-fx-font-size: 11px; -fx-font-weight: 700; -fx-text-fill: "
                        + statusColorFor(n.name()) + ";");
                statusDot.setFill(Color.web(statusColorFor(n.name())));
                if (operation.isFinished()) refresher.stop();
            }));
        }

        follow.setSelected(true);
        follow.setTooltip(new javafx.scene.control.Tooltip(
                "Auto-scroll to newest log lines. Turn off if you want to read history."));

        Button copyBtn = new Button("Copy all");
        copyBtn.setOnAction(e -> {
            if (operation == null) return;
            StringBuilder sb = new StringBuilder();
            for (LogEntry entry : operation.getStructuredLogs()) {
                sb.append(entry.getFormattedLine()).append('\n');
            }
            ClipboardContent cc = new ClipboardContent();
            cc.putString(sb.toString());
            Clipboard.getSystemClipboard().setContent(cc);
            ToastNotification.success("Log copied (" + operation.getStructuredLogs().size() + " lines)", 2000);
        });

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        toolbar.getChildren().addAll(statusDot, statusLbl, spacer, follow, copyBtn);

        // Terminal-ish log area
        logBox.setStyle("-fx-background-color: #0e1117; -fx-padding: 8;");
        scroll.setContent(logBox);
        scroll.setFitToWidth(true);
        scroll.setStyle("-fx-background-color: transparent;");
        VBox.setVgrow(scroll, Priority.ALWAYS);

        root.getChildren().addAll(toolbar, scroll);
        return root;
    }

    private void refresh() {
        if (operation == null) return;
        java.util.List<LogEntry> entries = operation.getStructuredLogs();
        int size = entries.size();
        // Only append the delta — avoids redrawing thousands of rows every tick.
        if (size == lastRenderedCount) return;
        if (size < lastRenderedCount) {
            // Log was trimmed (transient buffer cleanup). Rebuild.
            logBox.getChildren().clear();
            lastRenderedCount = 0;
        }
        int from = Math.max(lastRenderedCount, 0);
        for (int i = from; i < size; i++) {
            logBox.getChildren().add(buildLine(entries.get(i)));
        }
        lastRenderedCount = size;
        if (follow.isSelected()) {
            Platform.runLater(() -> scroll.setVvalue(1.0));
        }
    }

    private Label buildLine(LogEntry e) {
        String color = e.getLevel() != null ? e.getLevel().getColor() : "#d0d6e0";
        Label l = new Label("[" + e.getFormattedTimestamp() + "]  "
                + e.getLevel().getLabel() + "  " + e.getMessage());
        l.setStyle("-fx-font-family: 'Monaco', 'Menlo', 'Courier New', monospace;"
                + "-fx-font-size: 11px;"
                + "-fx-text-fill: " + color + ";"
                + "-fx-padding: 0 0 0 0;");
        l.setWrapText(true);
        return l;
    }

    private static String statusColorFor(String status) {
        return switch (status) {
            case "RUNNING" -> AppTheme.INFO;
            case "PAUSED" -> AppTheme.WARNING;
            case "COMPLETED" -> AppTheme.SUCCESS;
            case "FAILED" -> AppTheme.DANGER;
            case "CANCELLED" -> AppTheme.WARNING;
            default -> AppTheme.NEUTRAL;
        };
    }
}
