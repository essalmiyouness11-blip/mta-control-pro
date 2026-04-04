package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.service.OperationManager;
import com.agency.mtacontrol.service.OperationManager.Operation;
import com.agency.mtacontrol.service.OperationManager.OperationStatus;
import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.stage.Modality;
import javafx.util.Duration;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import java.util.List;

/**
 * Shared terminal-style operation details view.
 * Used by both OperationCenterPanel and OperationsCenterDialog.
 * Features live-updating console, progress tracking, and action controls.
 */
public final class OperationDetailsView {

    private OperationDetailsView() {}

    /**
     * Show a live operation details dialog with terminal console.
     */
    public static void show(Operation op) {
        createAndShow(op, false);
    }

    /**
     * Show an error-focused details dialog.
     */
    public static void showErrors(Operation op) {
        createAndShow(op, true);
    }

    private static void createAndShow(Operation op, boolean errorMode) {
        Dialog<Void> dialog = new Dialog<>();
        dialog.setTitle(errorMode ? "Operation Errors" : "Operation Details");
        dialog.setHeaderText(null);
        dialog.initModality(Modality.NONE);
        dialog.setResizable(true);

        DialogPane dialogPane = dialog.getDialogPane();
        dialogPane.setPrefWidth(780);
        dialogPane.setPrefHeight(620);
        dialogPane.getButtonTypes().add(ButtonType.CLOSE);
        dialogPane.getStyleClass().add("op-detail-dialog");

        VBox root = new VBox(0);
        root.getStyleClass().add("op-detail-root");

        // === Header ===
        HBox header = buildHeader(op, errorMode);

        // === Progress Section ===
        VBox progressSection = buildProgressSection(op);

        // === Console Section ===
        VBox consoleSection = new VBox(0);
        VBox.setVgrow(consoleSection, Priority.ALWAYS);

        HBox consoleHeader = new HBox(8);
        consoleHeader.setPadding(new Insets(8, 12, 8, 12));
        consoleHeader.setAlignment(Pos.CENTER_LEFT);
        consoleHeader.getStyleClass().add("op-console-header");

        FontIcon terminalIcon = new FontIcon(errorMode ? FontAwesomeSolid.BUG : FontAwesomeSolid.TERMINAL);
        terminalIcon.setIconSize(12);
        terminalIcon.setIconColor(Color.web(errorMode ? "#f48771" : "#cccccc"));

        Label consoleTitle = new Label(errorMode ? "Error Details" : "Execution Console");
        consoleTitle.setStyle("-fx-font-size: 12px; -fx-font-weight: bold; -fx-text-fill: #cccccc;");

        Region consoleSpacer = new Region();
        HBox.setHgrow(consoleSpacer, Priority.ALWAYS);

        CheckBox autoScrollCheck = new CheckBox("Auto-scroll");
        autoScrollCheck.setSelected(true);
        autoScrollCheck.setStyle("-fx-text-fill: " + AppTheme.textTertiary() + "; -fx-font-size: " + (int)AppTheme.FONT_XS + "px;");

        consoleHeader.getChildren().addAll(terminalIcon, consoleTitle, consoleSpacer);
        if (!errorMode) {
            consoleHeader.getChildren().add(autoScrollCheck);
        }

        TextArea consoleArea = new TextArea();
        consoleArea.setEditable(false);
        consoleArea.setWrapText(true);
        consoleArea.getStyleClass().add("op-console");
        VBox.setVgrow(consoleArea, Priority.ALWAYS);

        consoleSection.getChildren().addAll(consoleHeader, consoleArea);

        // === Action Bar ===
        HBox actionBar = buildActionBar(op, consoleArea, errorMode);

        root.getChildren().addAll(header, progressSection, consoleSection, actionBar);
        dialogPane.setContent(root);

        // Apply dark terminal styling to dialog
        dialogPane.setStyle("-fx-background-color: #1e1e1e;");
        root.setStyle("-fx-background-color: #1e1e1e;");

        // === Initial Content ===
        StringBuilder initial = new StringBuilder();
        initial.append("═══════════════════════════════════════════════════════════════\n");
        if (errorMode) {
            initial.append("  ERROR REPORT\n");
        } else {
            initial.append("  OPERATION: ").append(op.getName()).append("\n");
        }
        initial.append("  TYPE: ").append(op.getType().getDisplayName()).append("\n");
        initial.append("  STARTED: ").append(op.getStartTimeFormatted()).append("\n");
        if (errorMode && op.getEndTime() != null) {
            initial.append("  ENDED: ").append(op.getEndTimeFormatted()).append("\n");
        }
        initial.append("═══════════════════════════════════════════════════════════════\n\n");

        if (errorMode) {
            List<String> errors = op.getErrors();
            for (int i = 0; i < errors.size(); i++) {
                initial.append("ERROR #").append(i + 1).append(":\n");
                initial.append("  ").append(errors.get(i)).append("\n\n");
            }
            List<String> warnings = op.getWarnings();
            if (!warnings.isEmpty()) {
                initial.append("───────────────────────────────────────────────────────────────\n");
                initial.append("WARNINGS (").append(warnings.size()).append("):\n\n");
                for (int i = 0; i < warnings.size(); i++) {
                    initial.append("  ⚠ ").append(warnings.get(i)).append("\n");
                }
            }
        } else {
            List<String> existingLogs = op.getLogs();
            for (String log : existingLogs) {
                initial.append(log).append("\n");
            }
        }
        consoleArea.setText(initial.toString());

        // === Live Update Timeline ===
        final int[] lastLogCount = {errorMode ? 0 : op.getLogs().size()};

        // References for status/progress labels in header
        Label statusLabel = (Label) header.lookup("#op-detail-status");
        Label durationLabel = (Label) header.lookup("#op-detail-duration");
        Label etaLabel = (Label) progressSection.lookup("#op-detail-eta");
        ProgressBar progressBar = (ProgressBar) progressSection.lookup("#op-detail-progress-bar");
        Label percentLabel = (Label) progressSection.lookup("#op-detail-percent");
        Label phaseLabel = (Label) progressSection.lookup("#op-detail-phase");
        Label itemsLabel = (Label) progressSection.lookup("#op-detail-items");

        Timeline liveUpdate = new Timeline(new KeyFrame(Duration.millis(250), e -> {
            // Update status
            if (statusLabel != null) {
                statusLabel.setText(op.getStatus().getDisplayName());
                statusLabel.setStyle("-fx-font-size: 12px; -fx-font-weight: bold; -fx-text-fill: " +
                        op.getStatus().getColor() + ";");
            }
            if (durationLabel != null) {
                durationLabel.setText(op.getDuration());
            }

            // Update progress
            double prog = op.getProgress();
            if (progressBar != null) {
                progressBar.setProgress(prog >= 0 ? prog / 100.0 : -1);
                String accent = switch (op.getStatus()) {
                    case RUNNING -> "#0e639c";
                    case PAUSED -> "#f0ad4e";
                    case COMPLETED -> "#28a745";
                    case FAILED -> "#dc3545";
                    default -> "#6c757d";
                };
                progressBar.setStyle("-fx-accent: " + accent + ";");
            }
            if (percentLabel != null) {
                percentLabel.setText(prog >= 0 ? String.format("%.0f%%", prog) : "");
            }
            if (etaLabel != null) {
                String eta = op.getEta();
                etaLabel.setText(eta != null && !eta.isEmpty() ? eta : "");
                etaLabel.setVisible(eta != null && !eta.isEmpty());
                etaLabel.setManaged(eta != null && !eta.isEmpty());
            }
            if (phaseLabel != null) {
                String phase = op.getCurrentPhase();
                phaseLabel.setText(phase != null ? phase : "");
            }
            if (itemsLabel != null && op.getTotalItems() > 0) {
                itemsLabel.setText(op.getProcessedItems() + "/" + op.getTotalItems() + " items");
            }

            // Update message
            String msg = op.getMessage();
            Label messageLabel = (Label) progressSection.lookup("#op-detail-message");
            if (messageLabel != null && msg != null && !msg.isEmpty()) {
                messageLabel.setText("▶ " + msg);
            }

            // Update console logs (only for non-error mode)
            if (!errorMode) {
                List<String> logs = op.getLogs();
                if (logs.size() > lastLogCount[0]) {
                    StringBuilder sb = new StringBuilder(consoleArea.getText());
                    for (int i = lastLogCount[0]; i < logs.size(); i++) {
                        if (sb.length() > 0) sb.append("\n");
                        sb.append(logs.get(i));
                    }
                    consoleArea.setText(sb.toString());
                    lastLogCount[0] = logs.size();

                    if (autoScrollCheck.isSelected()) {
                        consoleArea.positionCaret(consoleArea.getText().length());
                        consoleArea.setScrollTop(Double.MAX_VALUE);
                    }
                }
            }

            // Update action bar button visibility
            HBox actions = (HBox) root.lookup("#op-detail-actions");
            if (actions != null) {
                Button stopBtn = (Button) actions.lookup("#op-detail-stop");
                Button pauseBtn = (Button) actions.lookup("#op-detail-pause");
                Button resumeBtn = (Button) actions.lookup("#op-detail-resume");
                if (stopBtn != null) {
                    boolean canStop = op.canCancel() || op.canResume();
                    stopBtn.setVisible(canStop);
                    stopBtn.setManaged(canStop);
                }
                if (pauseBtn != null) {
                    pauseBtn.setVisible(op.canPause());
                    pauseBtn.setManaged(op.canPause());
                }
                if (resumeBtn != null) {
                    resumeBtn.setVisible(op.canResume());
                    resumeBtn.setManaged(op.canResume());
                }
            }
        }));
        liveUpdate.setCycleCount(Timeline.INDEFINITE);
        liveUpdate.play();

        dialog.setOnCloseRequest(e -> liveUpdate.stop());
        dialog.show();
    }

    private static HBox buildHeader(Operation op, boolean errorMode) {
        HBox header = new HBox(12);
        header.setPadding(new Insets(16));
        header.setAlignment(Pos.CENTER_LEFT);
        header.getStyleClass().add("op-detail-header");
        header.setStyle("-fx-background-color: " + (errorMode ? "#3d1f1f" : "#252526") +
                "; -fx-border-color: " + (errorMode ? "#5c2b2b" : "#3c3c3c") + "; -fx-border-width: 0 0 1 0;");

        FontIcon statusIcon = createStatusIcon(op.getStatus());
        statusIcon.setIconSize(20);

        Label nameLabel = new Label(op.getName());
        nameLabel.setStyle("-fx-font-size: 15px; -fx-font-weight: bold; -fx-text-fill: " +
                (errorMode ? "#f48771" : "#cccccc") + ";");
        nameLabel.setMaxWidth(350);
        nameLabel.setWrapText(true);

        Label typeBadge = new Label(op.getType().getDisplayName());
        typeBadge.setStyle("-fx-background-color: " + op.getType().getColor() + "; " +
                "-fx-text-fill: white; -fx-padding: 3 10; -fx-background-radius: 12; -fx-font-size: 11px;");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        VBox statusBox = new VBox(2);
        statusBox.setAlignment(Pos.CENTER_RIGHT);

        Label statusLabel = new Label(op.getStatus().getDisplayName());
        statusLabel.setId("op-detail-status");
        statusLabel.setStyle("-fx-font-size: 12px; -fx-font-weight: bold; -fx-text-fill: " +
                op.getStatus().getColor() + ";");

        Label durationLabel = new Label(op.getDuration());
        durationLabel.setId("op-detail-duration");
        durationLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.textTertiary() + ";");

        statusBox.getChildren().addAll(statusLabel, durationLabel);

        if (errorMode) {
            Label errorCount = new Label(op.getErrorCount() + " error(s)");
            errorCount.setStyle("-fx-font-size: 11px; -fx-text-fill: #ce9178;");
            statusBox.getChildren().add(errorCount);
        }

        header.getChildren().addAll(statusIcon, nameLabel, typeBadge, spacer, statusBox);
        return header;
    }

    private static VBox buildProgressSection(Operation op) {
        VBox section = new VBox(6);
        section.setPadding(new Insets(12, 16, 12, 16));
        section.setStyle("-fx-background-color: #252526;");

        HBox progressRow = new HBox(12);
        progressRow.setAlignment(Pos.CENTER_LEFT);

        ProgressBar bar = new ProgressBar();
        bar.setId("op-detail-progress-bar");
        bar.setPrefHeight(8);
        bar.setStyle("-fx-accent: #0e639c;");
        HBox.setHgrow(bar, Priority.ALWAYS);

        double prog = op.getProgress();
        bar.setProgress(prog >= 0 ? prog / 100.0 : -1);

        Label percentLabel = new Label(prog >= 0 ? String.format("%.0f%%", prog) : "");
        percentLabel.setId("op-detail-percent");
        percentLabel.setMinWidth(50);
        percentLabel.setStyle("-fx-font-size: 14px; -fx-font-weight: bold; -fx-text-fill: #4fc3f7;");

        progressRow.getChildren().addAll(bar, percentLabel);

        // Info row: items | phase | ETA
        HBox infoRow = new HBox(16);
        infoRow.setAlignment(Pos.CENTER_LEFT);

        Label itemsLabel = new Label();
        itemsLabel.setId("op-detail-items");
        itemsLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: #9cdcfe;");
        if (op.getTotalItems() > 0) {
            itemsLabel.setText(op.getProcessedItems() + "/" + op.getTotalItems() + " items");
        }

        Label phaseLabel = new Label();
        phaseLabel.setId("op-detail-phase");
        phaseLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.textTertiary() + "; -fx-font-style: italic;");
        String phase = op.getCurrentPhase();
        if (phase != null && !phase.isEmpty()) {
            phaseLabel.setText(phase);
        }

        Region infoSpacer = new Region();
        HBox.setHgrow(infoSpacer, Priority.ALWAYS);

        Label etaLabel = new Label();
        etaLabel.setId("op-detail-eta");
        etaLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: #4fc3f7; -fx-font-style: italic;");
        String eta = op.getEta();
        if (eta != null && !eta.isEmpty()) {
            etaLabel.setText(eta);
        }

        infoRow.getChildren().addAll(itemsLabel, phaseLabel, infoSpacer, etaLabel);

        // Message
        Label messageLabel = new Label();
        messageLabel.setId("op-detail-message");
        messageLabel.setStyle("-fx-font-size: 12px; -fx-text-fill: #9cdcfe; " +
                "-fx-font-family: 'Consolas', 'Monaco', monospace;");
        messageLabel.setWrapText(true);
        String msg = op.getMessage();
        if (msg != null && !msg.isEmpty()) {
            messageLabel.setText("▶ " + msg);
        }

        section.getChildren().addAll(progressRow, infoRow, messageLabel);
        return section;
    }

    private static HBox buildActionBar(Operation op, TextArea consoleArea, boolean errorMode) {
        HBox actionBar = new HBox(8);
        actionBar.setId("op-detail-actions");
        actionBar.setPadding(new Insets(12, 16, 12, 16));
        actionBar.setAlignment(Pos.CENTER_RIGHT);
        actionBar.setStyle("-fx-background-color: #252526; -fx-border-color: #3c3c3c; -fx-border-width: 1 0 0 0;");

        if (!errorMode) {
            // Pause button
            Button pauseBtn = new Button("Pause");
            pauseBtn.setId("op-detail-pause");
            FontIcon pauseIcon = new FontIcon(FontAwesomeSolid.PAUSE);
            pauseIcon.setIconSize(12);
            pauseIcon.setIconColor(Color.WHITE);
            pauseBtn.setGraphic(pauseIcon);
            pauseBtn.setStyle("-fx-background-color: #f0ad4e; -fx-text-fill: white; " +
                    "-fx-padding: 8 16; -fx-background-radius: 4; -fx-font-weight: bold;");
            pauseBtn.setVisible(op.canPause());
            pauseBtn.setManaged(op.canPause());
            pauseBtn.setOnAction(e -> OperationManager.getInstance().pauseOperation(op.getId()));

            // Resume button
            Button resumeBtn = new Button("Resume");
            resumeBtn.setId("op-detail-resume");
            FontIcon resumeIcon = new FontIcon(FontAwesomeSolid.PLAY);
            resumeIcon.setIconSize(12);
            resumeIcon.setIconColor(Color.WHITE);
            resumeBtn.setGraphic(resumeIcon);
            resumeBtn.setStyle("-fx-background-color: #28a745; -fx-text-fill: white; " +
                    "-fx-padding: 8 16; -fx-background-radius: 4; -fx-font-weight: bold;");
            resumeBtn.setVisible(op.canResume());
            resumeBtn.setManaged(op.canResume());
            resumeBtn.setOnAction(e -> OperationManager.getInstance().resumeOperation(op.getId()));

            // Stop button
            Button stopBtn = new Button("Stop");
            stopBtn.setId("op-detail-stop");
            FontIcon stopIcon = new FontIcon(FontAwesomeSolid.STOP);
            stopIcon.setIconSize(12);
            stopIcon.setIconColor(Color.WHITE);
            stopBtn.setGraphic(stopIcon);
            stopBtn.setStyle("-fx-background-color: #dc3545; -fx-text-fill: white; " +
                    "-fx-padding: 8 16; -fx-background-radius: 4; -fx-font-weight: bold;");
            boolean canStop = op.canCancel() || op.canResume();
            stopBtn.setVisible(canStop);
            stopBtn.setManaged(canStop);
            stopBtn.setOnAction(e -> OperationManager.getInstance().cancelOperation(op.getId()));

            actionBar.getChildren().addAll(pauseBtn, resumeBtn, stopBtn);
        }

        // Copy Report button
        Button copyBtn = new Button("Copy Report");
        FontIcon copyIcon = new FontIcon(FontAwesomeSolid.COPY);
        copyIcon.setIconSize(12);
        copyIcon.setIconColor(Color.WHITE);
        copyBtn.setGraphic(copyIcon);
        copyBtn.setStyle("-fx-background-color: #0e639c; -fx-text-fill: white; " +
                "-fx-padding: 8 16; -fx-background-radius: 4; -fx-font-weight: bold;");
        copyBtn.setOnAction(e -> {
            String content = errorMode ? op.getFullErrorReport() : consoleArea.getText();
            javafx.scene.input.ClipboardContent clip = new javafx.scene.input.ClipboardContent();
            clip.putString(content);
            javafx.scene.input.Clipboard.getSystemClipboard().setContent(clip);
            ToastNotification.success("Report copied to clipboard");
        });

        // Close button
        Button closeBtn = new Button("Close");
        FontIcon closeIcon = new FontIcon(FontAwesomeSolid.TIMES);
        closeIcon.setIconSize(12);
        closeIcon.setIconColor(Color.web("#cccccc"));
        closeBtn.setGraphic(closeIcon);
        closeBtn.setStyle("-fx-background-color: #3c3c3c; -fx-text-fill: #cccccc; " +
                "-fx-padding: 8 16; -fx-background-radius: 4;");
        closeBtn.setOnAction(e -> {
            Dialog<?> dlg = (Dialog<?>) closeBtn.getScene().getWindow().getUserData();
            if (dlg != null) {
                dlg.setResult(null);
                dlg.close();
            } else {
                closeBtn.getScene().getWindow().hide();
            }
        });

        actionBar.getChildren().addAll(copyBtn, closeBtn);
        return actionBar;
    }

    private static FontIcon createStatusIcon(OperationStatus status) {
        FontAwesomeSolid iconType = switch (status) {
            case PENDING -> FontAwesomeSolid.CLOCK;
            case RUNNING -> FontAwesomeSolid.SPINNER;
            case PAUSED -> FontAwesomeSolid.PAUSE_CIRCLE;
            case COMPLETED -> FontAwesomeSolid.CHECK_CIRCLE;
            case FAILED -> FontAwesomeSolid.EXCLAMATION_CIRCLE;
            case CANCELLED -> FontAwesomeSolid.BAN;
            case STOPPED -> FontAwesomeSolid.STOP_CIRCLE;
        };
        FontIcon icon = new FontIcon(iconType);
        icon.setIconColor(Color.web(status.getColor()));
        return icon;
    }
}
