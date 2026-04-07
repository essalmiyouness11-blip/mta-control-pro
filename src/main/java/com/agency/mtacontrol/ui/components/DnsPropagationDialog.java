package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.service.dns.DnsPropagationService;
import com.agency.mtacontrol.service.dns.DnsVerificationService;
import com.agency.mtacontrol.ui.components.DialogStyler;
import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.stage.Modality;
import javafx.stage.Stage;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * Dialog for monitoring DNS propagation across global resolvers.
 * Provides real-time tracking of DNS record propagation status.
 */
public class DnsPropagationDialog extends Dialog<Void> {

    private final DnsPropagationService propagationService;

    // Input controls
    private TextField hostnameField;
    private ComboBox<DnsVerificationService.RecordType> recordTypeCombo;
    private TextField expectedValueField;
    private Button checkButton;
    private Button monitorButton;
    private Button stopButton;

    // Results display
    private Label statusLabel;
    private ProgressBar progressBar;
    private Label progressLabel;
    private VBox resultsContainer;
    private Label avgResponseLabel;
    private Label checkTimeLabel;

    // Monitoring state
    private String activeMonitorId;
    private boolean isMonitoring = false;

    public DnsPropagationDialog() {
        this.propagationService = new DnsPropagationService();

        setTitle("DNS Propagation Checker");
        initOwner(null);
        initModality(Modality.NONE); // Allow interaction with main window
        setResizable(true);

        DialogPane dialogPane = getDialogPane();
        dialogPane.setContent(createContent());
        dialogPane.getButtonTypes().add(ButtonType.CLOSE);
        dialogPane.setPrefWidth(800);
        dialogPane.setPrefHeight(700);

        // Style the dialog
        dialogPane.setStyle("-fx-background-color: #f6f8fa;");

        // Handle close
        setOnCloseRequest(event -> cleanup());

        // Position dialog
        setOnShown(event -> {
            Stage stage = (Stage) dialogPane.getScene().getWindow();
            stage.setMinWidth(700);
            stage.setMinHeight(600);
        });

        DialogStyler.applyStandardStyling(this);
    }

    public DnsPropagationDialog(String initialHostname, DnsVerificationService.RecordType initialType) {
        this();
        if (initialHostname != null) {
            hostnameField.setText(initialHostname);
        }
        if (initialType != null) {
            recordTypeCombo.setValue(initialType);
        }
    }

    private VBox createContent() {
        VBox content = new VBox(16);
        content.setPadding(new Insets(20));
        content.setStyle("-fx-background-color: #f6f8fa;");

        // Header
        content.getChildren().add(createHeader());

        // Input section
        content.getChildren().add(createInputSection());

        // Status section
        content.getChildren().add(createStatusSection());

        // Results section (scrollable)
        ScrollPane scrollPane = new ScrollPane(createResultsSection());
        scrollPane.setFitToWidth(true);
        scrollPane.setStyle("-fx-background-color: transparent; -fx-background: transparent;");
        VBox.setVgrow(scrollPane, Priority.ALWAYS);
        content.getChildren().add(scrollPane);

        return content;
    }

    private HBox createHeader() {
        HBox header = new HBox(12);
        header.setAlignment(Pos.CENTER_LEFT);

        FontIcon icon = new FontIcon(FontAwesomeSolid.GLOBE);
        icon.setIconSize(28);
        icon.setIconColor(Color.web("#0969DA"));

        VBox titleBox = new VBox(2);
        Label title = new Label("DNS Propagation Checker");
        title.setStyle("-fx-font-size: 20px; -fx-font-weight: bold; -fx-text-fill: #1f2328;");

        Label subtitle = new Label("Monitor DNS record propagation across global resolvers");
        subtitle.setStyle("-fx-font-size: 13px; -fx-text-fill: #656d76;");

        titleBox.getChildren().addAll(title, subtitle);
        header.getChildren().addAll(icon, titleBox);

        return header;
    }

    private VBox createInputSection() {
        VBox section = new VBox(12);
        section.setPadding(new Insets(16));
        section.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-background-radius: 8; " +
                "-fx-border-color: #d0d7de; -fx-border-radius: 8; -fx-border-width: 1;");

        // Row 1: Hostname and Record Type
        HBox row1 = new HBox(12);
        row1.setAlignment(Pos.CENTER_LEFT);

        VBox hostnameBox = new VBox(4);
        Label hostnameLabel = new Label("Hostname");
        hostnameLabel.setStyle("-fx-font-size: 12px; -fx-font-weight: bold; -fx-text-fill: #1f2328;");
        hostnameField = new TextField();
        hostnameField.setPromptText("example.com or mail.example.com");
        hostnameField.setPrefWidth(350);
        hostnameField.setStyle("-fx-background-radius: 6; -fx-border-radius: 6; " +
                "-fx-border-color: #d0d7de; -fx-padding: 8 12;");
        hostnameBox.getChildren().addAll(hostnameLabel, hostnameField);
        HBox.setHgrow(hostnameBox, Priority.ALWAYS);

        VBox typeBox = new VBox(4);
        Label typeLabel = new Label("Record Type");
        typeLabel.setStyle("-fx-font-size: 12px; -fx-font-weight: bold; -fx-text-fill: #1f2328;");
        recordTypeCombo = new ComboBox<>();
        recordTypeCombo.getItems().addAll(DnsVerificationService.RecordType.values());
        recordTypeCombo.setValue(DnsVerificationService.RecordType.A);
        recordTypeCombo.setPrefWidth(120);
        recordTypeCombo.setStyle("-fx-background-radius: 6; -fx-border-radius: 6;");
        typeBox.getChildren().addAll(typeLabel, recordTypeCombo);

        row1.getChildren().addAll(hostnameBox, typeBox);

        // Row 2: Expected value (optional)
        VBox expectedBox = new VBox(4);
        Label expectedLabel = new Label("Expected Value (Optional)");
        expectedLabel.setStyle("-fx-font-size: 12px; -fx-font-weight: bold; -fx-text-fill: #1f2328;");
        expectedValueField = new TextField();
        expectedValueField.setPromptText("Enter expected record value to verify propagation");
        expectedValueField.setStyle("-fx-background-radius: 6; -fx-border-radius: 6; " +
                "-fx-border-color: #d0d7de; -fx-padding: 8 12;");
        expectedBox.getChildren().addAll(expectedLabel, expectedValueField);

        // Row 3: Buttons
        HBox buttonRow = new HBox(12);
        buttonRow.setAlignment(Pos.CENTER_LEFT);

        checkButton = new Button("Check Now");
        FontIcon checkIcon = new FontIcon(FontAwesomeSolid.SEARCH);
        checkIcon.setIconSize(14);
        checkIcon.setIconColor(Color.WHITE);
        checkButton.setGraphic(checkIcon);
        checkButton.setStyle("-fx-background-color: #0969DA; -fx-text-fill: white; " +
                "-fx-background-radius: 6; -fx-padding: 8 16; -fx-font-weight: bold; -fx-cursor: hand;");
        checkButton.setOnAction(e -> performCheck());

        monitorButton = new Button("Start Monitoring");
        FontIcon monitorIcon = new FontIcon(FontAwesomeSolid.SYNC);
        monitorIcon.setIconSize(14);
        monitorIcon.setIconColor(Color.WHITE);
        monitorButton.setGraphic(monitorIcon);
        monitorButton.setStyle("-fx-background-color: #1A7F37; -fx-text-fill: white; " +
                "-fx-background-radius: 6; -fx-padding: 8 16; -fx-font-weight: bold; -fx-cursor: hand;");
        monitorButton.setOnAction(e -> startMonitoring());

        stopButton = new Button("Stop");
        FontIcon stopIcon = new FontIcon(FontAwesomeSolid.STOP);
        stopIcon.setIconSize(14);
        stopIcon.setIconColor(Color.WHITE);
        stopButton.setGraphic(stopIcon);
        stopButton.setStyle("-fx-background-color: #CF222E; -fx-text-fill: white; " +
                "-fx-background-radius: 6; -fx-padding: 8 16; -fx-font-weight: bold; -fx-cursor: hand;");
        stopButton.setOnAction(e -> stopMonitoring());
        stopButton.setVisible(false);
        stopButton.setManaged(false);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        // Stats labels
        avgResponseLabel = new Label("");
        avgResponseLabel.setStyle("-fx-font-size: 12px; -fx-text-fill: #656d76;");

        checkTimeLabel = new Label("");
        checkTimeLabel.setStyle("-fx-font-size: 12px; -fx-text-fill: #656d76;");

        buttonRow.getChildren().addAll(checkButton, monitorButton, stopButton, spacer, avgResponseLabel, checkTimeLabel);

        section.getChildren().addAll(row1, expectedBox, buttonRow);

        return section;
    }

    private HBox createStatusSection() {
        HBox section = new HBox(16);
        section.setPadding(new Insets(16));
        section.setAlignment(Pos.CENTER_LEFT);
        section.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-background-radius: 8; " +
                "-fx-border-color: #d0d7de; -fx-border-radius: 8; -fx-border-width: 1;");

        statusLabel = new Label("Enter a hostname and click 'Check Now' to start");
        statusLabel.setStyle("-fx-font-size: 14px; -fx-text-fill: #656d76;");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        progressBar = new ProgressBar(0);
        progressBar.setPrefWidth(200);
        progressBar.setStyle("-fx-accent: #0969DA;");
        progressBar.setVisible(false);

        progressLabel = new Label("0%");
        progressLabel.setStyle("-fx-font-size: 14px; -fx-font-weight: bold; -fx-text-fill: #1f2328;");
        progressLabel.setVisible(false);

        section.getChildren().addAll(statusLabel, spacer, progressBar, progressLabel);

        return section;
    }

    private VBox createResultsSection() {
        resultsContainer = new VBox(12);
        resultsContainer.setPadding(new Insets(4));
        return resultsContainer;
    }

    private void performCheck() {
        String hostname = hostnameField.getText().trim();
        if (hostname.isEmpty()) {
            showError("Please enter a hostname");
            return;
        }

        setCheckingState(true);
        statusLabel.setText("Checking propagation...");
        resultsContainer.getChildren().clear();

        // Run check in background
        new Thread(() -> {
            try {
                DnsVerificationService.RecordType recordType = recordTypeCombo.getValue();
                String expectedValue = expectedValueField.getText().trim();
                if (expectedValue.isEmpty()) expectedValue = null;

                DnsPropagationService.PropagationReport report = propagationService.checkPropagation(
                        hostname, recordType, expectedValue);

                Platform.runLater(() -> displayReport(report));

            } catch (Exception e) {
                Platform.runLater(() -> {
                    showError("Check failed: " + com.agency.mtacontrol.service.ErrorSuggestionEngine.friendly(e));
                    setCheckingState(false);
                });
            }
        }).start();
    }

    private void startMonitoring() {
        String hostname = hostnameField.getText().trim();
        if (hostname.isEmpty()) {
            showError("Please enter a hostname");
            return;
        }

        isMonitoring = true;
        setMonitoringState(true);
        statusLabel.setText("Monitoring propagation...");

        DnsVerificationService.RecordType recordType = recordTypeCombo.getValue();
        String expectedValue = expectedValueField.getText().trim();
        if (expectedValue.isEmpty()) expectedValue = null;

        activeMonitorId = propagationService.startMonitoring(
                hostname, recordType, expectedValue,
                Duration.ofMinutes(30), // Timeout
                Duration.ofSeconds(30), // Check interval
                report -> Platform.runLater(() -> displayReport(report)), // On update
                report -> Platform.runLater(() -> {
                    displayReport(report);
                    if (report.isFullyPropagated()) {
                        statusLabel.setText("✓ Fully propagated!");
                        statusLabel.setStyle("-fx-font-size: 14px; -fx-font-weight: bold; -fx-text-fill: #1A7F37;");
                    } else {
                        statusLabel.setText("Monitoring timed out");
                        statusLabel.setStyle("-fx-font-size: 14px; -fx-text-fill: #9A6700;");
                    }
                    setMonitoringState(false);
                    isMonitoring = false;
                }) // On complete
        );
    }

    private void stopMonitoring() {
        if (activeMonitorId != null) {
            propagationService.stopMonitoring(activeMonitorId);
            activeMonitorId = null;
        }
        isMonitoring = false;
        setMonitoringState(false);
        statusLabel.setText("Monitoring stopped");
        statusLabel.setStyle("-fx-font-size: 14px; -fx-text-fill: #656d76;");
    }

    private void displayReport(DnsPropagationService.PropagationReport report) {
        setCheckingState(false);

        // Update progress
        double percentage = report.getPropagationPercentage();
        progressBar.setProgress(percentage / 100.0);
        progressLabel.setText(String.format("%.0f%%", percentage));
        progressBar.setVisible(true);
        progressLabel.setVisible(true);

        // Update progress bar color
        if (percentage >= 100) {
            progressBar.setStyle("-fx-accent: #1A7F37;");
        } else if (percentage >= 50) {
            progressBar.setStyle("-fx-accent: #0969DA;");
        } else if (percentage > 0) {
            progressBar.setStyle("-fx-accent: #9A6700;");
        } else {
            progressBar.setStyle("-fx-accent: #CF222E;");
        }

        // Update status
        statusLabel.setText(report.getStatusSummary());
        if (report.isFullyPropagated()) {
            statusLabel.setStyle("-fx-font-size: 14px; -fx-font-weight: bold; -fx-text-fill: #1A7F37;");
        } else if (percentage > 0) {
            statusLabel.setStyle("-fx-font-size: 14px; -fx-font-weight: bold; -fx-text-fill: #0969DA;");
        } else {
            statusLabel.setStyle("-fx-font-size: 14px; -fx-font-weight: bold; -fx-text-fill: #CF222E;");
        }

        // Update stats
        avgResponseLabel.setText(String.format("Avg Response: %dms", report.getAverageResponseTimeMs()));
        if (report.getDuration().toMillis() > 0) {
            checkTimeLabel.setText(String.format("Check Time: %dms", report.getDuration().toMillis()));
        }

        // Display results by region
        resultsContainer.getChildren().clear();

        Map<String, List<DnsPropagationService.ResolverResult>> byRegion = report.getResultsByRegion();

        for (Map.Entry<String, List<DnsPropagationService.ResolverResult>> entry : byRegion.entrySet()) {
            resultsContainer.getChildren().add(createRegionSection(entry.getKey(), entry.getValue()));
        }
    }

    private VBox createRegionSection(String region, List<DnsPropagationService.ResolverResult> results) {
        VBox section = new VBox(8);
        section.setPadding(new Insets(12));
        section.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-background-radius: 8; " +
                "-fx-border-color: #d0d7de; -fx-border-radius: 8; -fx-border-width: 1;");

        // Region header
        HBox header = new HBox(8);
        header.setAlignment(Pos.CENTER_LEFT);

        FontIcon regionIcon = getRegionIcon(region);
        regionIcon.setIconSize(16);
        regionIcon.setIconColor(Color.web("#656d76"));

        Label regionLabel = new Label(region);
        regionLabel.setStyle("-fx-font-size: 14px; -fx-font-weight: bold; -fx-text-fill: #1f2328;");

        // Region stats
        long propagated = results.stream().filter(DnsPropagationService.ResolverResult::isPropagated).count();
        Label statsLabel = new Label(String.format("%d/%d propagated", propagated, results.size()));
        statsLabel.setStyle("-fx-font-size: 12px; -fx-text-fill: #656d76;");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        header.getChildren().addAll(regionIcon, regionLabel, spacer, statsLabel);
        section.getChildren().add(header);

        // Resolver grid
        FlowPane resolverGrid = new FlowPane(8, 8);
        resolverGrid.setPrefWrapLength(700);

        for (DnsPropagationService.ResolverResult result : results) {
            resolverGrid.getChildren().add(createResolverCard(result));
        }

        section.getChildren().add(resolverGrid);

        return section;
    }

    private HBox createResolverCard(DnsPropagationService.ResolverResult result) {
        HBox card = new HBox(8);
        card.setPadding(new Insets(8, 12, 8, 12));
        card.setAlignment(Pos.CENTER_LEFT);
        card.setPrefWidth(220);

        // Status indicator
        Circle statusDot = new Circle(5);
        if (result.isPropagated()) {
            statusDot.setFill(Color.web("#1A7F37"));
            card.setStyle("-fx-background-color: #dafbe1; -fx-background-radius: 6; " +
                    "-fx-border-color: #1A7F37; -fx-border-radius: 6; -fx-border-width: 1;");
        } else if (result.isSuccess()) {
            statusDot.setFill(Color.web("#9A6700"));
            card.setStyle("-fx-background-color: #fff8c5; -fx-background-radius: 6; " +
                    "-fx-border-color: #9A6700; -fx-border-radius: 6; -fx-border-width: 1;");
        } else {
            statusDot.setFill(Color.web("#CF222E"));
            card.setStyle("-fx-background-color: #ffebe9; -fx-background-radius: 6; " +
                    "-fx-border-color: #CF222E; -fx-border-radius: 6; -fx-border-width: 1;");
        }

        VBox info = new VBox(2);

        String name = result.getResolverInfo() != null ? result.getResolverInfo().getName() : result.getResolverIp();
        Label nameLabel = new Label(name);
        nameLabel.setStyle("-fx-font-size: 11px; -fx-font-weight: bold; -fx-text-fill: #1f2328;");
        nameLabel.setMaxWidth(170);
        nameLabel.setEllipsisString("...");

        HBox detailsRow = new HBox(8);
        Label ipLabel = new Label(result.getResolverIp());
        ipLabel.setStyle("-fx-font-size: 10px; -fx-text-fill: #656d76; -fx-font-family: 'Consolas', 'SF Mono', 'DejaVu Sans Mono', 'Liberation Mono', monospace;");

        Label responseLabel = new Label(result.getResponseTimeMs() + "ms");
        responseLabel.setStyle("-fx-font-size: 10px; -fx-text-fill: #656d76;");

        detailsRow.getChildren().addAll(ipLabel, responseLabel);

        info.getChildren().addAll(nameLabel, detailsRow);

        // Show records or error
        if (result.isSuccess() && result.getRecords() != null && !result.getRecords().isEmpty()) {
            String recordText = result.getRecords().get(0);
            if (recordText.length() > 30) {
                recordText = recordText.substring(0, 27) + "...";
            }
            Label recordLabel = new Label(recordText);
            recordLabel.setStyle("-fx-font-size: 9px; -fx-text-fill: #656d76; -fx-font-family: 'Consolas', 'SF Mono', 'DejaVu Sans Mono', 'Liberation Mono', monospace;");
            recordLabel.setMaxWidth(180);
            info.getChildren().add(recordLabel);

            // Tooltip with full records
            Tooltip tooltip = new Tooltip(String.join("\n", result.getRecords()));
            tooltip.setStyle("-fx-font-family: 'Consolas', 'SF Mono', 'DejaVu Sans Mono', 'Liberation Mono', monospace;");
            Tooltip.install(card, tooltip);
        } else if (result.getError() != null) {
            Label errorLabel = new Label(result.getError());
            errorLabel.setStyle("-fx-font-size: 9px; -fx-text-fill: #CF222E;");
            errorLabel.setMaxWidth(180);
            info.getChildren().add(errorLabel);
        }

        card.getChildren().addAll(statusDot, info);

        return card;
    }

    private FontIcon getRegionIcon(String region) {
        return switch (region) {
            case "North America" -> new FontIcon(FontAwesomeSolid.FLAG_USA);
            case "Europe" -> new FontIcon(FontAwesomeSolid.GLOBE_EUROPE);
            case "Asia" -> new FontIcon(FontAwesomeSolid.GLOBE_ASIA);
            default -> new FontIcon(FontAwesomeSolid.GLOBE);
        };
    }

    private void setCheckingState(boolean checking) {
        checkButton.setDisable(checking);
        monitorButton.setDisable(checking);
        hostnameField.setDisable(checking);
        recordTypeCombo.setDisable(checking);
        expectedValueField.setDisable(checking);

        if (checking) {
            checkButton.setText("Checking...");
        } else {
            checkButton.setText("Check Now");
        }
    }

    private void setMonitoringState(boolean monitoring) {
        checkButton.setDisable(monitoring);
        monitorButton.setVisible(!monitoring);
        monitorButton.setManaged(!monitoring);
        stopButton.setVisible(monitoring);
        stopButton.setManaged(monitoring);
        hostnameField.setDisable(monitoring);
        recordTypeCombo.setDisable(monitoring);
        expectedValueField.setDisable(monitoring);
    }

    private void showError(String message) {
        statusLabel.setText(message);
        statusLabel.setStyle("-fx-font-size: 14px; -fx-text-fill: #CF222E;");
    }

    private void cleanup() {
        if (activeMonitorId != null) {
            propagationService.stopMonitoring(activeMonitorId);
        }
        propagationService.shutdown();
    }

    /**
     * Show the dialog.
     */
    public void showDialog() {
        show();
    }

    /**
     * Static factory method for convenience.
     */
    public static void showPropagationChecker() {
        DnsPropagationDialog dialog = new DnsPropagationDialog();
        dialog.showDialog();
    }

    /**
     * Static factory method with initial values.
     */
    public static void showPropagationChecker(String hostname, DnsVerificationService.RecordType recordType) {
        DnsPropagationDialog dialog = new DnsPropagationDialog(hostname, recordType);
        dialog.showDialog();
    }
}
