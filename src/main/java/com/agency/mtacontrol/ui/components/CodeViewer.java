package com.agency.mtacontrol.ui.components;

import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.*;
import javafx.stage.FileChooser;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import java.io.File;
import java.io.PrintWriter;

/**
 * Enhanced code/config viewer with professional features:
 *
 * - Line numbers gutter (togglable)
 * - Monospace font with consistent spacing
 * - Floating copy button in top-right
 * - Download to file button
 * - Word wrap toggle
 * - Find/search with match highlighting
 * - Read-only mode (distinct visual style)
 * - Line count + character count in footer
 * - Configurable language hint (for future syntax highlighting)
 *
 * Usage:
 *   CodeViewer viewer = new CodeViewer();
 *   viewer.setContent(configText);
 *   viewer.setReadOnly(true);
 *   viewer.setShowLineNumbers(true);
 *   container.getChildren().add(viewer);
 *
 * Or the fluent builder:
 *   CodeViewer.of(configText).readOnly().withLineNumbers().build();
 */
public class CodeViewer extends VBox {

    private final TextArea textArea;
    private final TextArea lineNumbersArea;
    private final HBox textRow;
    private final HBox toolbar;
    private final Label statsLabel;
    private final TextField searchField;
    private final SimpleStringProperty language = new SimpleStringProperty("text");
    private final SimpleBooleanProperty showLineNumbers = new SimpleBooleanProperty(true);
    private final SimpleBooleanProperty wordWrap = new SimpleBooleanProperty(false);
    private final SimpleBooleanProperty readOnly = new SimpleBooleanProperty(false);

    public CodeViewer() {
        setSpacing(0);
        setFillWidth(true);
        getStyleClass().add("code-viewer");

        // ===== Toolbar =====
        toolbar = buildToolbar();

        // ===== Line numbers gutter =====
        lineNumbersArea = new TextArea();
        lineNumbersArea.setEditable(false);
        lineNumbersArea.setFocusTraversable(false);
        lineNumbersArea.setPrefWidth(48);
        lineNumbersArea.setMinWidth(48);
        lineNumbersArea.setMaxWidth(48);
        lineNumbersArea.getStyleClass().add("code-gutter");
        lineNumbersArea.setMouseTransparent(true);

        // ===== Main text area =====
        textArea = new TextArea();
        textArea.getStyleClass().addAll("styled-textarea", "mono", "code-content");
        textArea.setWrapText(false);
        HBox.setHgrow(textArea, Priority.ALWAYS);

        textRow = new HBox(0);
        textRow.getChildren().addAll(lineNumbersArea, textArea);
        VBox.setVgrow(textRow, Priority.ALWAYS);

        // ===== Footer with stats =====
        HBox footer = new HBox(8);
        footer.setPadding(new Insets(6, 12, 6, 12));
        footer.setAlignment(Pos.CENTER_LEFT);
        footer.getStyleClass().add("toolbar-container");
        footer.setStyle("-fx-border-width: 1 0 0 0;");

        Label langLabel = new Label();
        langLabel.getStyleClass().add("label-helper");
        language.addListener((obs, o, n) -> langLabel.setText(n != null ? n.toUpperCase() : ""));
        langLabel.setText(language.get().toUpperCase());

        Region footerSpacer = new Region();
        HBox.setHgrow(footerSpacer, Priority.ALWAYS);

        statsLabel = new Label("0 lines • 0 chars");
        statsLabel.getStyleClass().add("label-helper");

        footer.getChildren().addAll(langLabel, footerSpacer, statsLabel);

        // Assemble
        searchField = new TextField();  // held for find-bar toggle
        searchField.setPromptText("Search...");
        searchField.getStyleClass().add("styled-input");

        getChildren().addAll(toolbar, textRow, footer);

        // ===== Listeners =====
        textArea.textProperty().addListener((obs, o, n) -> {
            updateStats();
            updateLineNumbers();
        });

        showLineNumbers.addListener((obs, o, n) -> {
            lineNumbersArea.setVisible(n);
            lineNumbersArea.setManaged(n);
        });

        wordWrap.addListener((obs, o, n) -> {
            textArea.setWrapText(n);
            // When wrapping, line numbers get out of sync — hide them
            if (n) {
                lineNumbersArea.setVisible(false);
                lineNumbersArea.setManaged(false);
            } else if (showLineNumbers.get()) {
                lineNumbersArea.setVisible(true);
                lineNumbersArea.setManaged(true);
            }
        });

        readOnly.addListener((obs, o, n) -> {
            textArea.setEditable(!n);
            if (n) {
                if (!textArea.getStyleClass().contains("code-readonly")) {
                    textArea.getStyleClass().add("code-readonly");
                }
            } else {
                textArea.getStyleClass().remove("code-readonly");
            }
        });

        // Sync scroll of line numbers with main text area
        textArea.scrollTopProperty().addListener((obs, o, n) -> lineNumbersArea.setScrollTop(n.doubleValue()));

        // Ctrl+F to focus search
        setOnKeyPressed(e -> {
            if (e.isControlDown() && e.getCode() == KeyCode.F) {
                focusSearch();
                e.consume();
            }
        });

        updateLineNumbers();
        updateStats();
    }

    private HBox buildToolbar() {
        HBox bar = new HBox(6);
        bar.setPadding(new Insets(6, 10, 6, 10));
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.getStyleClass().add("toolbar-container");

        // Wrap toggle
        ToggleButton wrapBtn = new ToggleButton();
        FontIcon wrapIcon = new FontIcon(FontAwesomeSolid.ALIGN_LEFT);
        wrapIcon.setIconSize(12);
        wrapBtn.setGraphic(wrapIcon);
        wrapBtn.getStyleClass().addAll("button", "button-icon");
        wrapBtn.setTooltip(new Tooltip("Toggle word wrap"));
        wrapBtn.selectedProperty().bindBidirectional(wordWrap);

        // Line numbers toggle
        ToggleButton lineNumBtn = new ToggleButton();
        FontIcon lineNumIcon = new FontIcon(FontAwesomeSolid.LIST_OL);
        lineNumIcon.setIconSize(12);
        lineNumBtn.setGraphic(lineNumIcon);
        lineNumBtn.getStyleClass().addAll("button", "button-icon");
        lineNumBtn.setTooltip(new Tooltip("Toggle line numbers"));
        lineNumBtn.setSelected(true);
        lineNumBtn.selectedProperty().bindBidirectional(showLineNumbers);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        // Search toggle
        Button findBtn = new Button();
        FontIcon findIcon = new FontIcon(FontAwesomeSolid.SEARCH);
        findIcon.setIconSize(12);
        findBtn.setGraphic(findIcon);
        findBtn.getStyleClass().addAll("button", "button-icon");
        findBtn.setTooltip(new Tooltip("Find (Ctrl+F)"));
        findBtn.setOnAction(e -> focusSearch());

        // Copy button
        Button copyBtn = new Button();
        FontIcon copyIcon = new FontIcon(FontAwesomeSolid.COPY);
        copyIcon.setIconSize(12);
        copyBtn.setGraphic(copyIcon);
        copyBtn.getStyleClass().addAll("button", "button-icon");
        copyBtn.setTooltip(new Tooltip("Copy all to clipboard"));
        copyBtn.setOnAction(e -> copyToClipboard());

        // Download button
        Button downloadBtn = new Button();
        FontIcon downloadIcon = new FontIcon(FontAwesomeSolid.DOWNLOAD);
        downloadIcon.setIconSize(12);
        downloadBtn.setGraphic(downloadIcon);
        downloadBtn.getStyleClass().addAll("button", "button-icon");
        downloadBtn.setTooltip(new Tooltip("Save to file"));
        downloadBtn.setOnAction(e -> saveToFile());

        bar.getChildren().addAll(wrapBtn, lineNumBtn, spacer, findBtn, copyBtn, downloadBtn);
        return bar;
    }

    private void updateLineNumbers() {
        if (!showLineNumbers.get()) return;
        String text = textArea.getText();
        int lineCount = text.isEmpty() ? 1 : text.split("\n", -1).length;
        StringBuilder sb = new StringBuilder();
        for (int i = 1; i <= lineCount; i++) {
            sb.append(i).append("\n");
        }
        lineNumbersArea.setText(sb.toString());
    }

    private void updateStats() {
        String text = textArea.getText();
        int lines = text.isEmpty() ? 0 : text.split("\n", -1).length;
        int chars = text.length();
        statsLabel.setText(lines + " lines • " + chars + " chars");
    }

    private void focusSearch() {
        // Toggle search bar inline in toolbar
        if (!toolbar.getChildren().contains(searchField)) {
            searchField.setPrefWidth(200);
            toolbar.getChildren().add(2, searchField);
            searchField.textProperty().addListener((obs, o, n) -> highlightMatches(n));
        }
        searchField.requestFocus();
        searchField.selectAll();
    }

    private void highlightMatches(String query) {
        if (query == null || query.isEmpty()) {
            textArea.deselect();
            return;
        }
        String text = textArea.getText();
        int idx = text.toLowerCase().indexOf(query.toLowerCase());
        if (idx >= 0) {
            textArea.positionCaret(idx);
            textArea.selectRange(idx, idx + query.length());
        }
    }

    private void copyToClipboard() {
        ClipboardContent content = new ClipboardContent();
        content.putString(textArea.getText());
        Clipboard.getSystemClipboard().setContent(content);
        ToastNotification.success("Copied " + textArea.getText().length() + " characters to clipboard");
    }

    private void saveToFile() {
        FileChooser fileChooser = new FileChooser();
        fileChooser.setTitle("Save Code to File");
        String defaultName = "export";
        switch (language.get().toLowerCase()) {
            case "pmta", "conf" -> fileChooser.setInitialFileName(defaultName + ".conf");
            case "json" -> fileChooser.setInitialFileName(defaultName + ".json");
            case "yaml", "yml" -> fileChooser.setInitialFileName(defaultName + ".yaml");
            case "xml" -> fileChooser.setInitialFileName(defaultName + ".xml");
            default -> fileChooser.setInitialFileName(defaultName + ".txt");
        }

        File file = fileChooser.showSaveDialog(getScene() != null ? getScene().getWindow() : null);
        if (file == null) return;

        try (PrintWriter writer = new PrintWriter(file)) {
            writer.print(textArea.getText());
            ToastNotification.success("Saved to " + file.getName());
        } catch (Exception e) {
            ToastNotification.error("Save failed: " + e.getMessage());
        }
    }

    // ==================== Public API ====================

    public void setContent(String text) {
        textArea.setText(text != null ? text : "");
    }

    public String getContent() {
        return textArea.getText();
    }

    public TextArea getTextArea() {
        return textArea;
    }

    public void setReadOnly(boolean value) {
        readOnly.set(value);
    }

    public boolean isReadOnly() {
        return readOnly.get();
    }

    public void setShowLineNumbers(boolean value) {
        showLineNumbers.set(value);
    }

    public void setWordWrap(boolean value) {
        wordWrap.set(value);
    }

    public void setLanguage(String lang) {
        language.set(lang != null ? lang : "text");
    }

    public void setPrefRowCount(int rows) {
        textArea.setPrefRowCount(rows);
        lineNumbersArea.setPrefRowCount(rows);
    }

    // ==================== Fluent Builder ====================

    public static Builder of(String content) {
        return new Builder().content(content);
    }

    public static class Builder {
        private String content = "";
        private boolean readOnly = false;
        private boolean showLineNumbers = true;
        private boolean wordWrap = false;
        private String language = "text";
        private int prefRowCount = 20;

        public Builder content(String c) { this.content = c; return this; }
        public Builder readOnly() { this.readOnly = true; return this; }
        public Builder withLineNumbers() { this.showLineNumbers = true; return this; }
        public Builder withoutLineNumbers() { this.showLineNumbers = false; return this; }
        public Builder wordWrap() { this.wordWrap = true; return this; }
        public Builder language(String lang) { this.language = lang; return this; }
        public Builder rows(int rows) { this.prefRowCount = rows; return this; }

        public CodeViewer build() {
            CodeViewer viewer = new CodeViewer();
            viewer.setLanguage(language);
            viewer.setShowLineNumbers(showLineNumbers);
            viewer.setWordWrap(wordWrap);
            viewer.setContent(content);
            viewer.setReadOnly(readOnly);
            viewer.setPrefRowCount(prefRowCount);
            return viewer;
        }
    }
}
