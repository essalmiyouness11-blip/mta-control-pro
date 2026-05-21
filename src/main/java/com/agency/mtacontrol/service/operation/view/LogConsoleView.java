package com.agency.mtacontrol.service.operation.view;

import com.agency.mtacontrol.service.operation.ExecutionState;
import com.agency.mtacontrol.service.operation.LogLine;
import javafx.application.Platform;
import javafx.collections.ListChangeListener;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * Streaming log view bound to an {@link ExecutionState#getLog() ObservableList&lt;LogLine&gt;}.
 *
 * <p>The view listens to list-change events and incrementally appends new
 * lines to an internal {@link TextFlow}, so binding is O(1) per append. On
 * rebind (when switching which job this view follows), the TextFlow is
 * cleared and the entire log history is rendered once.
 *
 * <h2>Features</h2>
 * <ul>
 *   <li>Color-coded per log level (info/success/warn/error/phase/debug)</li>
 *   <li>Monospace font with timestamp column</li>
 *   <li>Filter by level + live search</li>
 *   <li>Auto-scroll toggle (pin/unpin)</li>
 *   <li>Copy-all button</li>
 *   <li>Live line count</li>
 *   <li>Theme-aware via CSS classes (not hardcoded dark)</li>
 * </ul>
 *
 * <p>Unlike the legacy {@code ExecutionConsole} this view is purely binding
 * — no polling timer, no direct OperationManager coupling, no hardcoded
 * theme. Swap which job you're watching with {@link #bind(ExecutionState)}.
 */
public class LogConsoleView extends VBox {

    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final Font FONT_NORMAL = Font.font("JetBrains Mono", FontWeight.NORMAL, 12);
    private static final Font FONT_BOLD = Font.font("JetBrains Mono", FontWeight.BOLD, 12);

    private final TextFlow textFlow;
    private final ScrollPane scrollPane;
    private final Label lineCountLabel;
    private final TextField searchField;
    private final ToggleButton autoScrollBtn;
    private final ToggleButton filterInfoBtn;
    private final ToggleButton filterWarnBtn;
    private final ToggleButton filterErrorBtn;

    private ObservableList<LogLine> boundList;
    private ListChangeListener<LogLine> listListener;
    private String currentSearch = "";
    private boolean autoScroll = true;

    public LogConsoleView() {
        getStyleClass().add("log-console");
        setSpacing(0);
        setFillWidth(true);
        // Inline fallback styling so the panel is visible even when
        // aws-theme.css fails to load (e.g. when the runner is launched in a
        // context that didn't propagate stylesheets). Slate background with
        // light text is unambiguously a "log panel" even with no CSS classes
        // resolving — users were reporting "no logs" because an unstyled
        // panel rendered fully white-on-white.
        setStyle("-fx-background-color: #0F172A;");

        // ===== Toolbar =====
        HBox toolbar = new HBox(6);
        toolbar.getStyleClass().add("log-console-toolbar");
        toolbar.setStyle("-fx-background-color: #1E293B; -fx-border-color: #334155; -fx-border-width: 0 0 1 0;");
        toolbar.setAlignment(Pos.CENTER_LEFT);
        toolbar.setPadding(new Insets(4, 8, 4, 8));

        Label title = new Label("Log");
        title.getStyleClass().add("log-console-title");
        title.setStyle("-fx-font-size: 11px; -fx-font-weight: 700; -fx-text-fill: #CBD5E1;");

        Region spacer1 = new Region();
        HBox.setHgrow(spacer1, Priority.ALWAYS);

        // Level filters — all ON by default; click to hide a level
        filterInfoBtn = makeFilterToggle("Info", FontAwesomeSolid.INFO_CIRCLE);
        filterWarnBtn = makeFilterToggle("Warn", FontAwesomeSolid.EXCLAMATION_TRIANGLE);
        filterErrorBtn = makeFilterToggle("Error", FontAwesomeSolid.TIMES_CIRCLE);
        filterInfoBtn.setSelected(true);
        filterWarnBtn.setSelected(true);
        filterErrorBtn.setSelected(true);
        filterInfoBtn.setOnAction(e -> rerender());
        filterWarnBtn.setOnAction(e -> rerender());
        filterErrorBtn.setOnAction(e -> rerender());

        // Search field
        searchField = new TextField();
        searchField.setPromptText("Search…");
        searchField.setPrefWidth(160);
        searchField.getStyleClass().add("log-console-search");
        searchField.textProperty().addListener((obs, o, n) -> {
            currentSearch = n != null ? n.toLowerCase() : "";
            rerender();
        });

        // Auto-scroll toggle
        autoScrollBtn = new ToggleButton();
        autoScrollBtn.setSelected(true);
        FontIcon pinIcon = new FontIcon(FontAwesomeSolid.ANGLE_DOUBLE_DOWN);
        pinIcon.setIconSize(11);
        autoScrollBtn.setGraphic(pinIcon);
        autoScrollBtn.setTooltip(new Tooltip("Auto-scroll to bottom"));
        autoScrollBtn.getStyleClass().add("log-console-btn");
        autoScrollBtn.setOnAction(e -> autoScroll = autoScrollBtn.isSelected());

        // Copy all
        javafx.scene.control.Button copyBtn = new javafx.scene.control.Button();
        FontIcon copyIcon = new FontIcon(FontAwesomeSolid.COPY);
        copyIcon.setIconSize(11);
        copyBtn.setGraphic(copyIcon);
        copyBtn.setTooltip(new Tooltip("Copy log to clipboard"));
        copyBtn.getStyleClass().add("log-console-btn");
        copyBtn.setOnAction(e -> copyAll());

        lineCountLabel = new Label("0 lines");
        lineCountLabel.getStyleClass().add("log-console-count");

        toolbar.getChildren().addAll(
                title, spacer1, filterInfoBtn, filterWarnBtn, filterErrorBtn,
                searchField, autoScrollBtn, copyBtn, lineCountLabel);

        // ===== Scrolling text flow =====
        textFlow = new TextFlow();
        textFlow.getStyleClass().add("log-console-content");
        textFlow.setPadding(new Insets(6, 10, 6, 10));

        scrollPane = new ScrollPane(textFlow);
        scrollPane.setFitToWidth(true);
        scrollPane.getStyleClass().add("log-console-scroll");
        scrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scrollPane.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        VBox.setVgrow(scrollPane, Priority.ALWAYS);

        getChildren().addAll(toolbar, scrollPane);
    }

    // ==================== Binding ====================

    /**
     * Start rendering the log lines from this execution state. Safe to call
     * multiple times — previous bindings are released and the view fully
     * re-renders from the new source.
     */
    public void bind(ExecutionState state) {
        unbind();
        if (state == null) return;
        this.boundList = state.getLog();
        // Listener appends new lines without re-rendering the whole history.
        this.listListener = c -> {
            while (c.next()) {
                if (c.wasAdded()) {
                    Platform.runLater(() -> appendLines(c.getAddedSubList()));
                }
                if (c.wasRemoved() && !c.wasAdded()) {
                    // Log was trimmed for memory — do a full re-render so
                    // the TextFlow stays in sync with the bounded list.
                    Platform.runLater(this::rerender);
                }
            }
        };
        boundList.addListener(listListener);
        rerender();
    }

    public void unbind() {
        if (boundList != null && listListener != null) {
            boundList.removeListener(listListener);
        }
        boundList = null;
        listListener = null;
        textFlow.getChildren().clear();
        lineCountLabel.setText("0 lines");
    }

    // ==================== Rendering ====================

    private void rerender() {
        textFlow.getChildren().clear();
        if (boundList == null) return;
        appendLines(new ArrayList<>(boundList));
    }

    private void appendLines(List<? extends LogLine> lines) {
        if (lines == null || lines.isEmpty()) return;
        for (LogLine line : lines) {
            if (!isVisible(line)) continue;
            textFlow.getChildren().addAll(renderLine(line));
        }
        if (boundList != null) {
            lineCountLabel.setText(boundList.size() + " line" + (boundList.size() == 1 ? "" : "s"));
        }
        if (autoScroll) {
            Platform.runLater(() -> scrollPane.setVvalue(1.0));
        }
    }

    private boolean isVisible(LogLine line) {
        // Level filter
        switch (line.level) {
            case INFO, DEBUG, PHASE, SUCCESS -> {
                if (!filterInfoBtn.isSelected()) return false;
            }
            case WARN -> { if (!filterWarnBtn.isSelected()) return false; }
            case ERROR -> { if (!filterErrorBtn.isSelected()) return false; }
        }
        // Search filter
        if (!currentSearch.isEmpty()) {
            return line.message.toLowerCase().contains(currentSearch);
        }
        return true;
    }

    /** Render one log line as three Text nodes: timestamp, level tag, message. */
    private Text[] renderLine(LogLine line) {
        Text ts = new Text("[" + line.time.format(TIME_FMT) + "] ");
        ts.setFont(FONT_NORMAL);
        ts.setFill(Color.web("#6a737d"));

        String tag;
        Color color;
        switch (line.level) {
            case SUCCESS -> { tag = "[OK]    "; color = Color.web("#4caf50"); }
            case WARN ->    { tag = "[WARN]  "; color = Color.web("#ff9800"); }
            case ERROR ->   { tag = "[ERROR] "; color = Color.web("#f44336"); }
            case PHASE ->   { tag = "[PHASE] "; color = Color.web("#ce93d8"); }
            case DEBUG ->   { tag = "[DEBUG] "; color = Color.web("#9e9e9e"); }
            default ->      { tag = "[INFO]  "; color = Color.web("#4fc3f7"); }
        }
        Text lvl = new Text(tag);
        lvl.setFont(FONT_BOLD);
        lvl.setFill(color);

        Text msg = new Text(line.message + "\n");
        msg.setFont(FONT_NORMAL);
        msg.setFill(color);

        return new Text[] { ts, lvl, msg };
    }

    // ==================== Actions ====================

    private void copyAll() {
        if (boundList == null) return;
        StringBuilder sb = new StringBuilder();
        for (LogLine line : boundList) {
            sb.append("[").append(line.time.format(TIME_FMT)).append("] ")
              .append(line.level).append(" ").append(line.message).append("\n");
        }
        ClipboardContent cc = new ClipboardContent();
        cc.putString(sb.toString());
        Clipboard.getSystemClipboard().setContent(cc);
    }

    // ==================== Helpers ====================

    private ToggleButton makeFilterToggle(String label, FontAwesomeSolid icon) {
        ToggleButton btn = new ToggleButton();
        FontIcon fi = new FontIcon(icon);
        fi.setIconSize(10);
        btn.setGraphic(fi);
        btn.setTooltip(new Tooltip("Show " + label));
        btn.getStyleClass().add("log-console-filter-btn");
        return btn;
    }
}
