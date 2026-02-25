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
import java.util.ArrayList;
import java.util.List;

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
            "-fx-border-color: " + AppTheme.DANGER + " " + AppTheme.DANGER + " " + AppTheme.BORDER + " " + AppTheme.DANGER + ";" +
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
        errorListBox.setStyle("-fx-background-color: " + AppTheme.SURFACE + ";");

        errorScrollPane = new ScrollPane(errorListBox);
        errorScrollPane.setFitToWidth(true);
        errorScrollPane.setPrefHeight(120);
        errorScrollPane.setMaxHeight(200);
        errorScrollPane.setStyle(
            "-fx-background: " + AppTheme.SURFACE + ";" +
            "-fx-background-color: " + AppTheme.SURFACE + ";" +
            "-fx-border-color: " + AppTheme.BORDER + ";" +
            "-fx-border-width: 0 1 0 3;" +
            "-fx-border-color: transparent " + AppTheme.BORDER + " transparent " + AppTheme.DANGER + ";"
        );
        errorScrollPane.setVisible(false);
        errorScrollPane.setManaged(false);

        // --- Footer ---
        footerBar = new HBox(8);
        footerBar.setAlignment(Pos.CENTER_RIGHT);
        footerBar.setPadding(new Insets(6, 12, 6, 12));
        footerBar.setStyle(
            "-fx-background-color: " + AppTheme.BG_SECONDARY + ";" +
            "-fx-border-color: " + AppTheme.BORDER + ";" +
            "-fx-border-width: 1 1 1 3;" +
            "-fx-border-color: " + AppTheme.BORDER + " " + AppTheme.BORDER + " " + AppTheme.BORDER + " " + AppTheme.DANGER + ";" +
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

            // Add to list
            errorListBox.getChildren().add(createErrorRow(entry));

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

    private HBox createErrorRow(ErrorEntry entry) {
        HBox row = new HBox(6);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(4, 8, 4, 8));
        row.setStyle(
            "-fx-background-color: " + AppTheme.DANGER_BG + ";" +
            "-fx-background-radius: 4;"
        );

        FontIcon icon = new FontIcon(FontAwesomeSolid.TIMES_CIRCLE);
        icon.setIconSize(11);
        icon.setIconColor(Color.web(AppTheme.DANGER));

        Label timeLabel = new Label("[" + entry.time.format(TIME_FMT) + "]");
        timeLabel.setStyle("-fx-text-fill: " + AppTheme.TEXT_TERTIARY + "; -fx-font-size: 10px; -fx-font-family: 'Consolas';");

        Label msgLabel = new Label(entry.message);
        msgLabel.setStyle("-fx-text-fill: " + AppTheme.DANGER_DARK + "; -fx-font-size: 11px;");
        msgLabel.setWrapText(true);
        HBox.setHgrow(msgLabel, Priority.ALWAYS);

        row.getChildren().addAll(icon, timeLabel, msgLabel);

        if (entry.context != null) {
            Label ctxLabel = new Label(entry.context);
            ctxLabel.setStyle(
                "-fx-text-fill: " + AppTheme.TEXT_SECONDARY + ";" +
                "-fx-font-size: 9px;" +
                "-fx-background-color: " + AppTheme.BG_TERTIARY + ";" +
                "-fx-padding: 1 4;" +
                "-fx-background-radius: 3;"
            );
            row.getChildren().add(1, ctxLabel); // After icon
        }

        return row;
    }

    private record ErrorEntry(LocalTime time, String message, String context) {}
}
