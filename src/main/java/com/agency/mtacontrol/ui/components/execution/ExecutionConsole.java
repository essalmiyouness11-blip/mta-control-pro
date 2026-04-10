package com.agency.mtacontrol.ui.components.execution;

import com.agency.mtacontrol.service.OperationManager;
import com.agency.mtacontrol.service.OperationManager.LogLevel;
import com.agency.mtacontrol.service.OperationManager.LogEntry;
import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.*;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;
import javafx.scene.paint.Color;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * Professional color-coded execution console with toolbar.
 * Replaces plain TextArea log areas across the application.
 *
 * Performance optimizations:
 * - Capped at MAX_ENTRIES to prevent unbounded memory growth
 * - Batched UI updates via coalescing timer (no per-line Platform.runLater flood)
 * - Cached Font/Color objects to reduce object allocation
 */
public class ExecutionConsole extends VBox {

    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final int MAX_ENTRIES = 2000;
    private static final long FLUSH_INTERVAL_MS = 150; // batch UI updates every 150ms

    // Log level colors (matching OperationManager.LogLevel)
    private static final String COLOR_INFO = "#4fc3f7";
    private static final String COLOR_SUCCESS = "#4caf50";
    private static final String COLOR_WARN = "#ff9800";
    private static final String COLOR_ERROR = "#f44336";
    private static final String COLOR_PHASE = "#ce93d8";
    private static final String COLOR_DEBUG = "#9e9e9e";
    private static final String COLOR_TIMESTAMP = "#6a737d";
    private static final String COLOR_BG = AppTheme.DARK_BG;
    private static final String COLOR_BG_TOOLBAR = AppTheme.DARK_SURFACE_ELEVATED;

    // Pre-cached Color objects to avoid repeated Color.web() calls
    private static final Color CLR_INFO = Color.web(COLOR_INFO);
    private static final Color CLR_SUCCESS = Color.web(COLOR_SUCCESS);
    private static final Color CLR_WARN = Color.web(COLOR_WARN);
    private static final Color CLR_ERROR = Color.web(COLOR_ERROR);
    private static final Color CLR_PHASE = Color.web(COLOR_PHASE);
    private static final Color CLR_DEBUG = Color.web(COLOR_DEBUG);
    private static final Color CLR_TIMESTAMP = Color.web(COLOR_TIMESTAMP);

    // Pre-cached Font objects
    private static final Font FONT_NORMAL = Font.font("Monospaced", FontWeight.NORMAL, 12);
    private static final Font FONT_BOLD = Font.font("Monospaced", FontWeight.BOLD, 12);

    private TextFlow textFlow;
    private ScrollPane scrollPane;
    private Label lineCountLabel;
    private ComboBox<String> filterCombo;
    private TextField searchField;
    private ToggleButton autoScrollBtn;

    // Bounded entry storage — oldest entries evicted when full
    private final Deque<LogEntry> allEntries = new ArrayDeque<>();
    private boolean autoScroll = true;
    private Timeline operationPollTimer;
    private String currentFilter = "All";
    private String currentSearch = "";
    private int lineCount = 0;

    // Batching: pending entries queued from background threads, flushed on timer
    private final List<LogEntry> pendingEntries = new ArrayList<>();
    private Timeline flushTimer;

    // Error grouping state
    private String lastErrorMessage = null;
    private int consecutiveErrorCount = 0;
    private Text lastErrorCountText = null;

    public ExecutionConsole() {
        this(300);
    }

    public ExecutionConsole(double prefHeight) {
        getStyleClass().add("execution-console");
        setSpacing(0);

        // --- Toolbar ---
        HBox toolbar = buildToolbar();

        // --- TextFlow in ScrollPane ---
        textFlow = new TextFlow();
        textFlow.setPadding(new Insets(8, 12, 8, 12));
        textFlow.setStyle("-fx-background-color: " + COLOR_BG + ";");
        textFlow.setLineSpacing(2);

        scrollPane = new ScrollPane(textFlow);
        scrollPane.setFitToWidth(true);
        scrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        scrollPane.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        scrollPane.setPrefHeight(prefHeight);
        scrollPane.setStyle(
            "-fx-background: " + COLOR_BG + ";" +
            "-fx-background-color: " + COLOR_BG + ";" +
            "-fx-border-color: " + AppTheme.border() + ";" +
            "-fx-border-width: 0 0 1 0;"
        );
        VBox.setVgrow(scrollPane, Priority.ALWAYS);

        getChildren().addAll(toolbar, scrollPane);
        setStyle("-fx-border-color: " + AppTheme.border() + "; -fx-border-radius: 8; -fx-background-radius: 8;");

        // Start the coalescing flush timer
        startFlushTimer();
    }

    /**
     * Timer that flushes batched log entries to the UI every FLUSH_INTERVAL_MS.
     * This prevents flooding Platform.runLater with one call per log line.
     */
    private void startFlushTimer() {
        flushTimer = new Timeline(new KeyFrame(javafx.util.Duration.millis(FLUSH_INTERVAL_MS), e -> flushPending()));
        flushTimer.setCycleCount(Timeline.INDEFINITE);
        flushTimer.play();
    }

    /**
     * Flush all pending entries to the TextFlow in a single UI update.
     */
    private void flushPending() {
        List<LogEntry> batch;
        synchronized (pendingEntries) {
            if (pendingEntries.isEmpty()) return;
            batch = new ArrayList<>(pendingEntries);
            pendingEntries.clear();
        }

        boolean needsFullRebuild = false;

        for (LogEntry entry : batch) {
            allEntries.addLast(entry);
            // Evict oldest if over limit
            if (allEntries.size() > MAX_ENTRIES) {
                allEntries.pollFirst();
                needsFullRebuild = true; // TextFlow nodes must be rebuilt since we removed from the front
            }
        }

        if (needsFullRebuild) {
            rebuildDisplay();
        } else {
            // Fast path: append only the new entries
            for (LogEntry entry : batch) {
                if (shouldDisplay(entry)) {
                    // Handle error grouping
                    LogLevel level = entry.getLevel();
                    String message = entry.getMessage();

                    if ((level == LogLevel.ERROR || level == LogLevel.WARN) && lastErrorMessage != null
                            && extractErrorCause(message).equals(extractErrorCause(lastErrorMessage))) {
                        consecutiveErrorCount++;
                        if (lastErrorCountText != null) {
                            lastErrorCountText.setText(" (×" + consecutiveErrorCount + ")");
                        }
                        continue; // Don't add a new line
                    }

                    // Reset grouping
                    if (level == LogLevel.ERROR || level == LogLevel.WARN) {
                        lastErrorMessage = message;
                        consecutiveErrorCount = 1;
                        lastErrorCountText = null;
                    } else {
                        lastErrorMessage = null;
                        consecutiveErrorCount = 0;
                        lastErrorCountText = null;
                    }

                    addEntryToFlow(entry);

                    // For errors/warnings, add a count text placeholder
                    if (level == LogLevel.ERROR || level == LogLevel.WARN) {
                        lastErrorCountText = new Text("");
                        lastErrorCountText.setFont(FONT_BOLD);
                        lastErrorCountText.setFill(level == LogLevel.ERROR ? CLR_ERROR : CLR_WARN);
                        int insertIdx = textFlow.getChildren().size() - 1;
                        if (insertIdx >= 0) {
                            textFlow.getChildren().add(insertIdx, lastErrorCountText);
                        }
                    }

                    lineCount++;
                }
            }
            lineCountLabel.setText(lineCount + " lines");
        }

        if (autoScroll) {
            scrollPane.setVvalue(1.0);
        }
    }

    private HBox buildToolbar() {
        HBox toolbar = new HBox(8);
        toolbar.setAlignment(Pos.CENTER_LEFT);
        toolbar.setPadding(new Insets(4, 8, 4, 8));
        toolbar.setStyle(
            "-fx-background-color: " + COLOR_BG_TOOLBAR + ";" +
            "-fx-border-color: " + AppTheme.border() + ";" +
            "-fx-border-width: 0 0 1 0;" +
            "-fx-background-radius: 8 8 0 0;"
        );

        // Terminal icon + title
        FontIcon termIcon = new FontIcon(FontAwesomeSolid.TERMINAL);
        termIcon.setIconSize(12);
        termIcon.setIconColor(CLR_INFO);
        Label title = new Label("Execution Console");
        title.setStyle("-fx-text-fill: " + AppTheme.DARK_TEXT + "; -fx-font-size: 11px; -fx-font-weight: bold;");

        // Line count
        lineCountLabel = new Label("0 lines");
        lineCountLabel.setStyle("-fx-text-fill: " + COLOR_DEBUG + "; -fx-font-size: 10px;");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        // Filter
        filterCombo = new ComboBox<>();
        filterCombo.getItems().addAll("All", "Errors", "Warnings+", "Info+");
        filterCombo.setValue("All");
        filterCombo.setStyle(
            "-fx-background-color: " + AppTheme.DARK_SURFACE_ELEVATED + "; -fx-text-fill: " + AppTheme.DARK_TEXT + "; -fx-font-size: 10px;" +
            "-fx-pref-height: 22; -fx-background-radius: 3;"
        );
        filterCombo.setPrefWidth(90);
        filterCombo.setOnAction(e -> {
            currentFilter = filterCombo.getValue();
            rebuildDisplay();
        });

        // Search
        searchField = new TextField();
        searchField.setPromptText("Search...");
        searchField.setPrefWidth(120);
        searchField.setPrefHeight(22);
        searchField.setStyle(
            "-fx-background-color: " + AppTheme.DARK_SURFACE_ELEVATED + "; -fx-text-fill: " + AppTheme.DARK_TEXT + "; -fx-font-size: 10px;" +
            "-fx-prompt-text-fill: " + AppTheme.DARK_TEXT_SECONDARY + "; -fx-background-radius: 3;"
        );
        searchField.textProperty().addListener((obs, old, val) -> {
            currentSearch = val != null ? val.toLowerCase() : "";
            rebuildDisplay();
        });

        // Auto-scroll toggle
        autoScrollBtn = new ToggleButton();
        autoScrollBtn.setSelected(true);
        FontIcon scrollIcon = new FontIcon(FontAwesomeSolid.ANGLE_DOUBLE_DOWN);
        scrollIcon.setIconSize(10);
        scrollIcon.setIconColor(Color.web(COLOR_SUCCESS));
        autoScrollBtn.setGraphic(scrollIcon);
        autoScrollBtn.setTooltip(new Tooltip("Auto-scroll"));
        autoScrollBtn.setPrefSize(22, 22);
        autoScrollBtn.setStyle("-fx-background-color: " + AppTheme.DARK_SURFACE_ELEVATED + "; -fx-background-radius: 3; -fx-cursor: hand;");
        autoScrollBtn.selectedProperty().addListener((obs, old, val) -> {
            autoScroll = val;
            ((FontIcon) autoScrollBtn.getGraphic()).setIconColor(
                Color.web(val ? COLOR_SUCCESS : COLOR_DEBUG));
        });

        // Copy button
        Button copyBtn = new Button();
        FontIcon copyIcon = new FontIcon(FontAwesomeSolid.COPY);
        copyIcon.setIconSize(10);
        copyIcon.setIconColor(Color.web(AppTheme.DARK_TEXT));
        copyBtn.setGraphic(copyIcon);
        copyBtn.setTooltip(new Tooltip("Copy to clipboard"));
        copyBtn.setPrefSize(22, 22);
        copyBtn.setStyle("-fx-background-color: " + AppTheme.DARK_SURFACE_ELEVATED + "; -fx-background-radius: 3; -fx-cursor: hand;");
        copyBtn.setOnAction(e -> copyToClipboard());

        // Download button
        Button downloadBtn = new Button();
        FontIcon downloadIcon = new FontIcon(FontAwesomeSolid.DOWNLOAD);
        downloadIcon.setIconSize(10);
        downloadIcon.setIconColor(Color.web(AppTheme.DARK_TEXT));
        downloadBtn.setGraphic(downloadIcon);
        downloadBtn.setTooltip(new Tooltip("Save log to file"));
        downloadBtn.setPrefSize(22, 22);
        downloadBtn.setStyle("-fx-background-color: " + AppTheme.DARK_SURFACE_ELEVATED + "; -fx-background-radius: 3; -fx-cursor: hand;");
        downloadBtn.setOnAction(e -> saveToFile());

        // Clear button
        Button clearBtn = new Button();
        FontIcon clearIcon = new FontIcon(FontAwesomeSolid.TRASH_ALT);
        clearIcon.setIconSize(10);
        clearIcon.setIconColor(Color.web(AppTheme.DARK_TEXT));
        clearBtn.setGraphic(clearIcon);
        clearBtn.setTooltip(new Tooltip("Clear console"));
        clearBtn.setPrefSize(22, 22);
        clearBtn.setStyle("-fx-background-color: " + AppTheme.DARK_SURFACE_ELEVATED + "; -fx-background-radius: 3; -fx-cursor: hand;");
        clearBtn.setOnAction(e -> clear());

        toolbar.getChildren().addAll(
            termIcon, title, lineCountLabel, spacer,
            filterCombo, searchField, autoScrollBtn, copyBtn, downloadBtn, clearBtn
        );
        return toolbar;
    }

    // --- Public API ---

    public void appendLog(LogLevel level, String message) {
        LogEntry entry = new LogEntry(level, message);
        synchronized (pendingEntries) {
            pendingEntries.add(entry);
        }
        // No Platform.runLater here — the flushTimer handles it in batches
    }

    /**
     * Extract the error "cause" part for grouping — strips IP addresses and instance names
     * so "1.2.3.4 — Release failed: connection reset" and "5.6.7.8 — Release failed: connection reset"
     * are grouped together.
     */
    private String extractErrorCause(String message) {
        if (message == null) return "";
        // Remove IP addresses (xxx.xxx.xxx.xxx)
        String cause = message.replaceAll("\\d+\\.\\d+\\.\\d+\\.\\d+", "IP");
        // Remove allocation IDs
        cause = cause.replaceAll("eipalloc-[a-f0-9]+", "ID");
        // Remove instance IDs
        cause = cause.replaceAll("i-[a-f0-9]+", "ID");
        return cause.trim();
    }

    public void appendInfo(String message) {
        appendLog(LogLevel.INFO, message);
    }

    public void appendSuccess(String message) {
        appendLog(LogLevel.SUCCESS, message);
    }

    public void appendWarning(String message) {
        appendLog(LogLevel.WARN, message);
    }

    public void appendError(String message) {
        appendLog(LogLevel.ERROR, message);
    }

    public void appendPhase(String phaseName) {
        appendLog(LogLevel.PHASE, phaseName);
    }

    public void appendDebug(String message) {
        appendLog(LogLevel.DEBUG, message);
    }

    /**
     * Append a raw message (auto-detect level from content).
     */
    public void appendRaw(String message) {
        if (message == null || message.isEmpty()) return;
        LogLevel level = LogLevel.INFO;
        if (message.contains("ERROR") || message.contains("FAIL") || message.contains("FATAL")) {
            level = LogLevel.ERROR;
        } else if (message.contains("WARNING") || message.contains("WARN")) {
            level = LogLevel.WARN;
        } else if (message.contains("PHASE") || message.contains("===")) {
            level = LogLevel.PHASE;
        } else if (message.contains("OK") || message.contains("SUCCESS") || message.contains("COMPLETE")) {
            level = LogLevel.SUCCESS;
        }
        appendLog(level, message);
    }

    public void clear() {
        synchronized (pendingEntries) {
            pendingEntries.clear();
        }
        allEntries.clear();
        lineCount = 0;
        lastErrorMessage = null;
        consecutiveErrorCount = 0;
        lastErrorCountText = null;
        Platform.runLater(() -> {
            textFlow.getChildren().clear();
            lineCountLabel.setText("0 lines");
        });
    }

    public void setLogs(List<LogEntry> entries) {
        clear();
        for (LogEntry entry : entries) {
            allEntries.addLast(entry);
        }
        // Trim to MAX_ENTRIES (keep newest)
        while (allEntries.size() > MAX_ENTRIES) {
            allEntries.pollFirst();
        }
        Platform.runLater(this::rebuildDisplay);
    }

    public void copyToClipboard() {
        StringBuilder sb = new StringBuilder();
        for (LogEntry entry : allEntries) {
            sb.append(entry.getFormattedLine()).append("\n");
        }
        ClipboardContent content = new ClipboardContent();
        content.putString(sb.toString());
        Clipboard.getSystemClipboard().setContent(content);
        com.agency.mtacontrol.ui.components.ToastNotification.success(
            "Copied " + allEntries.size() + " log entries to clipboard");
    }

    /**
     * Save the full log to a file. Opens a file chooser dialog.
     */
    public void saveToFile() {
        javafx.stage.FileChooser fileChooser = new javafx.stage.FileChooser();
        fileChooser.setTitle("Save Execution Log");
        String timestamp = java.time.LocalDateTime.now().format(
            java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
        fileChooser.setInitialFileName("execution-log-" + timestamp + ".log");
        fileChooser.getExtensionFilters().addAll(
            new javafx.stage.FileChooser.ExtensionFilter("Log Files", "*.log", "*.txt"),
            new javafx.stage.FileChooser.ExtensionFilter("All Files", "*.*"));

        java.io.File file = fileChooser.showSaveDialog(getScene() != null ? getScene().getWindow() : null);
        if (file == null) return;

        try (java.io.PrintWriter writer = new java.io.PrintWriter(file)) {
            writer.println("# Execution Log");
            writer.println("# Saved: " + java.time.LocalDateTime.now());
            writer.println("# Entries: " + allEntries.size());
            writer.println();
            for (LogEntry entry : allEntries) {
                writer.println(entry.getFormattedLine());
            }
            com.agency.mtacontrol.ui.components.ToastNotification.success(
                "Saved " + allEntries.size() + " log entries to " + file.getName());
        } catch (Exception ex) {
            com.agency.mtacontrol.ui.components.ToastNotification.error(
                "Failed to save log: " + ex.getMessage());
        }
    }

    public String getPlainText() {
        StringBuilder sb = new StringBuilder();
        for (LogEntry entry : allEntries) {
            sb.append(entry.getFormattedLine()).append("\n");
        }
        return sb.toString();
    }

    public void setAutoScroll(boolean autoScroll) {
        this.autoScroll = autoScroll;
        autoScrollBtn.setSelected(autoScroll);
    }

    public List<LogEntry> getEntries() {
        return new ArrayList<>(allEntries);
    }

    public int getLineCount() {
        return lineCount;
    }

    /**
     * Bind to an OperationManager.Operation to display its structured logs.
     * Uses polling (500ms) since Operation.getLogs() returns a plain List copy.
     */
    public void bindToOperation(OperationManager.Operation operation) {
        if (operation == null) return;
        stopOperationPoll();

        // Load existing logs
        List<LogEntry> existing = operation.getStructuredLogs();
        if (existing != null && !existing.isEmpty()) {
            setLogs(existing);
        }

        // Poll for new log entries every 500ms
        final int[] lastKnownSize = {allEntries.size()};
        operationPollTimer = new Timeline(new KeyFrame(javafx.util.Duration.millis(500), e -> {
            List<LogEntry> structured = operation.getStructuredLogs();
            if (structured != null && structured.size() > lastKnownSize[0]) {
                // Queue new entries into the batching system
                synchronized (pendingEntries) {
                    for (int i = lastKnownSize[0]; i < structured.size(); i++) {
                        pendingEntries.add(structured.get(i));
                    }
                }
                lastKnownSize[0] = structured.size();
            }

            // Auto-stop polling when operation is finished
            if (operation.isFinished()) {
                stopOperationPoll();
            }
        }));
        operationPollTimer.setCycleCount(Timeline.INDEFINITE);
        operationPollTimer.play();
    }

    /**
     * Stop polling for operation logs.
     */
    public void stopOperationPoll() {
        if (operationPollTimer != null) {
            operationPollTimer.stop();
            operationPollTimer = null;
        }
    }

    /**
     * Stop all timers and release resources. Call when the console is being removed from the scene.
     */
    public void dispose() {
        stopOperationPoll();
        if (flushTimer != null) {
            flushTimer.stop();
            flushTimer = null;
        }
    }

    // --- Internal ---

    private void addEntryToFlow(LogEntry entry) {
        String time = entry.getTimestamp().format(TIME_FMT);
        Color levelColor = getLevelColor(entry.getLevel());

        if (entry.getLevel() == LogLevel.PHASE) {
            // Phase header: full-width separator
            Text separator = createText("\n  " + entry.getMessage() + "\n", CLR_PHASE, true);
            Text line = createText("  " + "\u2500".repeat(60) + "\n", Color.web("#444444"), false);
            textFlow.getChildren().addAll(separator, line);
        } else {
            Text timeText = createText("[" + time + "] ", CLR_TIMESTAMP, false);
            Text levelText = createText("[" + entry.getLevel().getLabel() + "] ", levelColor, true);
            Text msgText = createText(entry.getMessage(), levelColor, false);
            Text newline = createText("\n", levelColor, false);
            textFlow.getChildren().addAll(timeText, levelText, msgText, newline);
        }
    }

    private Text createText(String content, Color color, boolean bold) {
        Text text = new Text(content);
        text.setFont(bold ? FONT_BOLD : FONT_NORMAL);
        text.setFill(color);
        return text;
    }

    private Color getLevelColor(LogLevel level) {
        return switch (level) {
            case INFO -> CLR_INFO;
            case SUCCESS -> CLR_SUCCESS;
            case WARN -> CLR_WARN;
            case ERROR -> CLR_ERROR;
            case PHASE -> CLR_PHASE;
            case DEBUG -> CLR_DEBUG;
        };
    }

    private boolean shouldDisplay(LogEntry entry) {
        // Filter check
        boolean passesFilter = switch (currentFilter) {
            case "Errors" -> entry.getLevel() == LogLevel.ERROR;
            case "Warnings+" -> entry.getLevel() == LogLevel.ERROR || entry.getLevel() == LogLevel.WARN;
            case "Info+" -> entry.getLevel() != LogLevel.DEBUG;
            default -> true;
        };

        // Search check
        boolean passesSearch = currentSearch.isEmpty() ||
            entry.getMessage().toLowerCase().contains(currentSearch);

        return passesFilter && passesSearch;
    }

    private void rebuildDisplay() {
        textFlow.getChildren().clear();
        lineCount = 0;
        lastErrorMessage = null;
        consecutiveErrorCount = 0;
        lastErrorCountText = null;
        for (LogEntry entry : allEntries) {
            if (shouldDisplay(entry)) {
                addEntryToFlow(entry);
                lineCount++;
            }
        }
        lineCountLabel.setText(lineCount + " lines");
        if (autoScroll) scrollPane.setVvalue(1.0);
    }
}
