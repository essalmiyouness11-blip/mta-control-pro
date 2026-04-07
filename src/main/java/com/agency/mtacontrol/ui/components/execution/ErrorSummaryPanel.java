package com.agency.mtacontrol.ui.components.execution;

import com.agency.mtacontrol.service.OperationManager;
import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.animation.FadeTransition;
import javafx.application.Platform;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.IntegerProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tooltip;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.util.Duration;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Collapsible error summary panel that auto-shows when errors occur.
 * Hidden when no errors, slides in on first error with red banner.
 */
public class ErrorSummaryPanel extends VBox {

    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");

    private final VBox errorListBox;
    private final Label errorCountBadge;
    private final Label headerLabel;
    private final HBox headerBar;
    private final ScrollPane errorScrollPane;
    private final HBox footerBar;
    private boolean expanded = false;

    private final List<ErrorEntry> errors = new ArrayList<>();
    private final IntegerProperty errorCount = new SimpleIntegerProperty(0);
    private final BooleanProperty hasErrors = new SimpleBooleanProperty(false);

    public ErrorSummaryPanel() {
        getStyleClass().add("error-summary-panel");
        setSpacing(0);
        setVisible(false);
        setManaged(false);

        // --- Header bar ---
        headerBar = new HBox(8);
        headerBar.setAlignment(Pos.CENTER_LEFT);
        headerBar.setPadding(new Insets(8, 12, 8, 12));
        headerBar.setStyle(
            "-fx-background-color: " + AppTheme.DANGER_BG + ";" +
            "-fx-border-color: " + AppTheme.DANGER + " " + AppTheme.DANGER + " " + AppTheme.border() + " " + AppTheme.DANGER + ";" +
            "-fx-border-width: 1 1 0 3;" +
            "-fx-background-radius: 6 6 0 0;" +
            "-fx-border-radius: 6 6 0 0;" +
            "-fx-cursor: hand;"
        );

        FontIcon errorIcon = new FontIcon(FontAwesomeSolid.EXCLAMATION_TRIANGLE);
        errorIcon.setIconSize(14);
        errorIcon.setIconColor(Color.web(AppTheme.DANGER));

        headerLabel = new Label("Errors");
        headerLabel.setStyle("-fx-text-fill: " + AppTheme.DANGER_DARK + "; -fx-font-weight: bold; -fx-font-size: 12px;");

        errorCountBadge = new Label("0");
        errorCountBadge.setStyle(
            "-fx-background-color: " + AppTheme.DANGER + ";" +
            "-fx-text-fill: white;" +
            "-fx-font-size: 10px;" +
            "-fx-font-weight: bold;" +
            "-fx-padding: 1 6;" +
            "-fx-background-radius: 10;"
        );

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        FontIcon expandIcon = new FontIcon(FontAwesomeSolid.CHEVRON_DOWN);
        expandIcon.setIconSize(10);
        expandIcon.setIconColor(Color.web(AppTheme.DANGER_DARK));

        headerBar.getChildren().addAll(errorIcon, headerLabel, errorCountBadge, spacer, expandIcon);
        headerBar.setOnMouseClicked(e -> toggleExpanded());

        // --- Error list ---
        errorListBox = new VBox(2);
        errorListBox.setPadding(new Insets(8));
        errorListBox.setStyle("-fx-background-color: " + AppTheme.surface() + ";");

        errorScrollPane = new ScrollPane(errorListBox);
        errorScrollPane.setFitToWidth(true);
        errorScrollPane.setPrefHeight(120);
        errorScrollPane.setMaxHeight(200);
        errorScrollPane.setStyle(
            "-fx-background: " + AppTheme.surface() + ";" +
            "-fx-background-color: " + AppTheme.surface() + ";" +
            "-fx-border-color: " + AppTheme.border() + ";" +
            "-fx-border-width: 0 1 0 3;" +
            "-fx-border-color: transparent " + AppTheme.border() + " transparent " + AppTheme.DANGER + ";"
        );
        errorScrollPane.setVisible(false);
        errorScrollPane.setManaged(false);

        // --- Footer ---
        footerBar = new HBox(8);
        footerBar.setAlignment(Pos.CENTER_RIGHT);
        footerBar.setPadding(new Insets(6, 12, 6, 12));
        footerBar.setStyle(
            "-fx-background-color: " + AppTheme.bgSecondary() + ";" +
            "-fx-border-color: " + AppTheme.border() + ";" +
            "-fx-border-width: 1 1 1 3;" +
            "-fx-border-color: " + AppTheme.border() + " " + AppTheme.border() + " " + AppTheme.border() + " " + AppTheme.DANGER + ";" +
            "-fx-background-radius: 0 0 6 6;" +
            "-fx-border-radius: 0 0 6 6;"
        );

        Button copyBtn = new Button("Copy Error Report");
        FontIcon copyIcon = new FontIcon(FontAwesomeSolid.COPY);
        copyIcon.setIconSize(11);
        copyBtn.setGraphic(copyIcon);
        copyBtn.setStyle(
            "-fx-background-color: " + AppTheme.DANGER + ";" +
            "-fx-text-fill: white;" +
            "-fx-font-size: 11px;" +
            "-fx-padding: 4 10;" +
            "-fx-background-radius: 4;" +
            "-fx-cursor: hand;"
        );
        copyBtn.setOnAction(e -> copyErrorReport());
        copyBtn.setTooltip(new Tooltip("Copy all errors to clipboard"));

        footerBar.getChildren().add(copyBtn);
        footerBar.setVisible(false);
        footerBar.setManaged(false);

        getChildren().addAll(headerBar, errorScrollPane, footerBar);
    }

    // --- Public API ---

    public void addError(String error) {
        addError(error, null);
    }

    public void addError(String error, String context) {
        ErrorEntry entry = new ErrorEntry(LocalTime.now(), error, context);
        errors.add(entry);

        Platform.runLater(() -> {
            errorCount.set(errors.size());
            hasErrors.set(true);
            errorCountBadge.setText(String.valueOf(errors.size()));
            headerLabel.setText(errors.size() + " Error" + (errors.size() > 1 ? "s" : ""));

            // Rebuild grouped display
            rebuildGroupedDisplay();

            // Auto-show on first error
            if (!isVisible()) {
                setVisible(true);
                setManaged(true);
                FadeTransition fade = new FadeTransition(Duration.millis(300), this);
                fade.setFromValue(0);
                fade.setToValue(1);
                fade.play();
            }
        });
    }

    public void setErrors(List<String> errorMessages) {
        clear();
        for (String msg : errorMessages) {
            addError(msg);
        }
    }

    public void clear() {
        errors.clear();
        Platform.runLater(() -> {
            errorCount.set(0);
            hasErrors.set(false);
            errorCountBadge.setText("0");
            headerLabel.setText("Errors");
            errorListBox.getChildren().clear();
            setVisible(false);
            setManaged(false);
            expanded = false;
            errorScrollPane.setVisible(false);
            errorScrollPane.setManaged(false);
            footerBar.setVisible(false);
            footerBar.setManaged(false);
        });
    }

    public void copyErrorReport() {
        StringBuilder sb = new StringBuilder();
        sb.append("=== ERROR REPORT ===\n");
        sb.append("Total Errors: ").append(errors.size()).append("\n\n");
        for (int i = 0; i < errors.size(); i++) {
            ErrorEntry e = errors.get(i);
            sb.append("ERROR #").append(i + 1).append(" [").append(e.time.format(TIME_FMT)).append("]\n");
            if (e.context != null) sb.append("  Context: ").append(e.context).append("\n");
            sb.append("  ").append(e.message).append("\n\n");
        }
        ClipboardContent content = new ClipboardContent();
        content.putString(sb.toString());
        Clipboard.getSystemClipboard().setContent(content);
    }

    public IntegerProperty errorCountProperty() { return errorCount; }
    public BooleanProperty hasErrorsProperty() { return hasErrors; }
    public int getErrorCount() { return errorCount.get(); }
    public List<String> getErrorMessages() {
        return errors.stream().map(e -> e.message).collect(java.util.stream.Collectors.toList());
    }

    /**
     * Bind to an OperationManager.Operation for error tracking.
     */
    public void bindToOperation(OperationManager.Operation operation) {
        if (operation == null) return;
        operation.errorCountProperty().addListener((obs, old, val) -> {
            int newCount = val.intValue();
            if (newCount > errors.size()) {
                List<String> opErrors = operation.getErrors();
                for (int i = errors.size(); i < opErrors.size(); i++) {
                    addError(opErrors.get(i));
                }
            }
        });
    }

    // --- Internal ---

    private void toggleExpanded() {
        expanded = !expanded;
        errorScrollPane.setVisible(expanded);
        errorScrollPane.setManaged(expanded);
        footerBar.setVisible(expanded);
        footerBar.setManaged(expanded);
    }

    /**
     * Rebuild the error list grouped by cause.
     * e.g., "Network connection lost (×12)" instead of 12 separate rows.
     */
    private void rebuildGroupedDisplay() {
        errorListBox.getChildren().clear();

        // Group errors by normalized message
        Map<String, List<ErrorEntry>> grouped = new LinkedHashMap<>();
        for (ErrorEntry e : errors) {
            String key = normalizeErrorMessage(e.message);
            grouped.computeIfAbsent(key, k -> new ArrayList<>()).add(e);
        }

        for (Map.Entry<String, List<ErrorEntry>> group : grouped.entrySet()) {
            List<ErrorEntry> entries = group.getValue();
            ErrorEntry first = entries.get(0);
            int count = entries.size();

            VBox groupBox = new VBox(4);
            groupBox.setPadding(new Insets(6, 8, 6, 8));
            groupBox.setStyle("-fx-background-color: " + AppTheme.DANGER_BG + "; -fx-background-radius: 6;");

            // Header: icon + message + count badge
            HBox header = new HBox(6);
            header.setAlignment(Pos.CENTER_LEFT);

            FontIcon icon = new FontIcon(FontAwesomeSolid.TIMES_CIRCLE);
            icon.setIconSize(12);
            icon.setIconColor(Color.web(AppTheme.DANGER));

            Label msgLabel = new Label(first.message);
            msgLabel.setStyle("-fx-text-fill: " + AppTheme.DANGER_DARK + "; -fx-font-size: 11px; -fx-font-weight: 600;");
            msgLabel.setWrapText(true);
            HBox.setHgrow(msgLabel, Priority.ALWAYS);

            header.getChildren().addAll(icon, msgLabel);

            if (count > 1) {
                Label countBadge = new Label("×" + count);
                countBadge.setStyle("-fx-background-color: " + AppTheme.DANGER + "; -fx-text-fill: white; " +
                        "-fx-font-size: 10px; -fx-font-weight: bold; -fx-padding: 1 6; -fx-background-radius: 8;");
                header.getChildren().add(countBadge);
            }

            groupBox.getChildren().add(header);

            // Suggested action
            String suggestion = suggestAction(first.message);
            if (suggestion != null) {
                Label actionLabel = new Label("💡 " + suggestion);
                actionLabel.setStyle("-fx-text-fill: " + AppTheme.textSecondary() + "; -fx-font-size: 10px; -fx-padding: 0 0 0 18;");
                actionLabel.setWrapText(true);
                groupBox.getChildren().add(actionLabel);
            }

            // Affected items (show contexts, max 5)
            if (count > 1) {
                List<String> contexts = entries.stream()
                        .map(e -> e.context)
                        .filter(Objects::nonNull)
                        .limit(5)
                        .collect(Collectors.toList());
                if (!contexts.isEmpty()) {
                    String affected = "Affected: " + String.join(", ", contexts);
                    if (count > 5) affected += " + " + (count - 5) + " more";
                    Label affectedLabel = new Label(affected);
                    affectedLabel.setStyle("-fx-text-fill: " + AppTheme.textTertiary() + "; -fx-font-size: 9px; " +
                            "-fx-font-family: 'Consolas', 'SF Mono', 'DejaVu Sans Mono', 'Liberation Mono', monospace; -fx-padding: 0 0 0 18;");
                    affectedLabel.setWrapText(true);
                    groupBox.getChildren().add(affectedLabel);
                }
            }

            errorListBox.getChildren().add(groupBox);
        }
    }

    /**
     * Normalize error message for grouping — strip IPs, IDs, timestamps.
     */
    private String normalizeErrorMessage(String msg) {
        if (msg == null) return "";
        return msg.replaceAll("\\d+\\.\\d+\\.\\d+\\.\\d+", "IP")
                  .replaceAll("eipalloc-[a-f0-9]+", "ID")
                  .replaceAll("eipassoc-[a-f0-9]+", "ID")
                  .replaceAll("i-[a-f0-9]+", "ID")
                  .replaceAll("\\[\\d{2}:\\d{2}:\\d{2}]", "")
                  .trim();
    }

    /**
     * Suggest a fix action based on the error message.
     */
    private String suggestAction(String error) {
        if (error == null) return null;
        String lower = error.toLowerCase();
        if (lower.contains("network") || lower.contains("connection lost") || lower.contains("dns resolution"))
            return "Check your internet connection and retry";
        if (lower.contains("permission denied") || lower.contains("unauthorized") || lower.contains("auth"))
            return "Check IAM policy permissions for this operation";
        if (lower.contains("limit") || lower.contains("exceeded"))
            return "Request a limit increase from AWS Support";
        if (lower.contains("not found") || lower.contains("already released") || lower.contains("already disassociated"))
            return "Resource may have been modified externally — refresh and retry";
        if (lower.contains("timeout") || lower.contains("timed out"))
            return "AWS service may be slow — wait and retry";
        if (lower.contains("throttl") || lower.contains("rate"))
            return "AWS rate limit hit — reduce concurrent operations or wait";
        return null;
    }

    private record ErrorEntry(LocalTime time, String message, String context) {}
}
