package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.service.dns.*;
import com.agency.mtacontrol.ui.components.DialogStyler;
import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Dialog for comprehensive email authentication analysis.
 * Analyzes SPF, DKIM, and DMARC records with detailed reporting.
 */
public class EmailAuthAnalyzerDialog extends Dialog<EmailAuthAnalyzerService.EmailAuthReport> {

    private final DnsVerificationService dnsService;
    private final EmailAuthAnalyzerService analyzerService;

    private TextField domainField;
    private TextField dkimSelectorsField;
    private Button analyzeButton;
    private ProgressIndicator progressIndicator;

    private VBox resultsPane;
    private EmailAuthAnalyzerService.EmailAuthReport currentReport;

    public EmailAuthAnalyzerDialog() {
        this.dnsService = new DnsVerificationService();
        this.analyzerService = new EmailAuthAnalyzerService(dnsService);

        setTitle("Email Authentication Analyzer");
        setHeaderText(null);
        initializeDialog();
    }

    private void initializeDialog() {
        // Set dialog properties
        getDialogPane().setPrefWidth(700);
        getDialogPane().setPrefHeight(600);

        // Create content
        VBox content = new VBox(20);
        content.setPadding(new Insets(20));

        // Header
        content.getChildren().add(createHeader());

        // Input section
        content.getChildren().add(createInputSection());

        // Results section (initially hidden)
        resultsPane = new VBox(16);
        resultsPane.setVisible(false);
        resultsPane.setManaged(false);

        ScrollPane scrollPane = new ScrollPane(resultsPane);
        scrollPane.setFitToWidth(true);
        scrollPane.getStyleClass().add("scroll-transparent");
        VBox.setVgrow(scrollPane, Priority.ALWAYS);

        content.getChildren().add(scrollPane);

        getDialogPane().setContent(content);

        // Buttons
        ButtonType closeButton = new ButtonType("Close", ButtonBar.ButtonData.CANCEL_CLOSE);
        ButtonType exportButton = new ButtonType("Export Report", ButtonBar.ButtonData.LEFT);
        getDialogPane().getButtonTypes().addAll(exportButton, closeButton);

        // Disable export until we have results
        getDialogPane().lookupButton(exportButton).setDisable(true);

        setResultConverter(buttonType -> {
            if (buttonType == exportButton) {
                exportReport();
                return null; // Don't close
            }
            return currentReport;
        });

        // Style the dialog
        getDialogPane().getStyleClass().add("bg-secondary");

        DialogStyler.applyStandardStyling(this);
    }

    private HBox createHeader() {
        HBox header = new HBox(16);
        header.setAlignment(Pos.CENTER_LEFT);

        FontIcon icon = new FontIcon(FontAwesomeSolid.ENVELOPE_OPEN_TEXT);
        icon.setIconSize(32);
        icon.setIconColor(Color.web("#0969DA"));

        VBox titleBox = new VBox(4);
        Label title = new Label("Email Authentication Analyzer");
        title.getStyleClass().add("label-title");

        Label subtitle = new Label("Analyze SPF, DKIM, and DMARC records for any domain");
        subtitle.getStyleClass().add("label-body");

        titleBox.getChildren().addAll(title, subtitle);
        header.getChildren().addAll(icon, titleBox);

        return header;
    }

    private VBox createInputSection() {
        VBox section = new VBox(16);
        section.getStyleClass().add("card");

        // Domain input
        VBox domainBox = new VBox(8);
        Label domainLabel = new Label("Domain to Analyze");
        domainLabel.getStyleClass().add("label-form-field");

        domainField = new TextField();
        domainField.setPromptText("example.com");
        domainField.getStyleClass().add("styled-input");

        domainBox.getChildren().addAll(domainLabel, domainField);

        // DKIM selectors input
        VBox selectorsBox = new VBox(8);
        Label selectorsLabel = new Label("DKIM Selectors (optional, comma-separated)");
        selectorsLabel.getStyleClass().add("label-form-field");

        dkimSelectorsField = new TextField();
        dkimSelectorsField.setPromptText("default, selector1, google, mail");
        dkimSelectorsField.getStyleClass().add("styled-input");

        Label hint = new Label("Leave empty to check common selectors automatically");
        hint.getStyleClass().add("label-helper");

        selectorsBox.getChildren().addAll(selectorsLabel, dkimSelectorsField, hint);

        // Analyze button
        HBox buttonBox = new HBox(12);
        buttonBox.setAlignment(Pos.CENTER_LEFT);

        analyzeButton = new Button("Analyze Domain");
        FontIcon analyzeIcon = new FontIcon(FontAwesomeSolid.SEARCH);
        analyzeIcon.setIconSize(14);
        analyzeIcon.setIconColor(Color.WHITE);
        analyzeButton.setGraphic(analyzeIcon);
        analyzeButton.getStyleClass().addAll("button", "button-primary");
        analyzeButton.setOnAction(e -> runAnalysis());

        progressIndicator = new ProgressIndicator();
        progressIndicator.setPrefSize(24, 24);
        progressIndicator.setVisible(false);

        buttonBox.getChildren().addAll(analyzeButton, progressIndicator);

        section.getChildren().addAll(domainBox, selectorsBox, buttonBox);
        return section;
    }

    private void runAnalysis() {
        String domain = domainField.getText().trim();
        if (domain.isEmpty()) {
            showError("Please enter a domain to analyze");
            return;
        }

        // Clean domain
        domain = domain.toLowerCase()
                .replaceFirst("^https?://", "")
                .replaceFirst("^www\\.", "")
                .split("/")[0];

        final String cleanDomain = domain;

        // Parse DKIM selectors
        List<String> selectors = null;
        String selectorsText = dkimSelectorsField.getText().trim();
        if (!selectorsText.isEmpty()) {
            selectors = Arrays.stream(selectorsText.split(","))
                    .map(String::trim)
                    .filter(s -> !s.isEmpty())
                    .toList();
        }
        final List<String> dkimSelectors = selectors;

        // Show loading state
        analyzeButton.setDisable(true);
        progressIndicator.setVisible(true);

        CompletableFuture.supplyAsync(() -> analyzerService.analyzeEmailAuth(cleanDomain, dkimSelectors))
                .thenAcceptAsync(report -> Platform.runLater(() -> {
                    currentReport = report;
                    displayResults(report);
                    analyzeButton.setDisable(false);
                    progressIndicator.setVisible(false);

                    // Enable export button
                    getDialogPane().getButtonTypes().stream()
                            .filter(bt -> bt.getText().equals("Export Report"))
                            .findFirst()
                            .ifPresent(bt -> getDialogPane().lookupButton(bt).setDisable(false));
                }))
                .exceptionally(ex -> {
                    Platform.runLater(() -> {
                        showError("Analysis failed: " + ex.getMessage());
                        analyzeButton.setDisable(false);
                        progressIndicator.setVisible(false);
                    });
                    return null;
                });
    }

    private void displayResults(EmailAuthAnalyzerService.EmailAuthReport report) {
        resultsPane.getChildren().clear();

        // Overall score card
        resultsPane.getChildren().add(createScoreCard(report));

        // SPF Analysis
        resultsPane.getChildren().add(createSpfSection(report.getSpfAnalysis()));

        // DKIM Analysis
        resultsPane.getChildren().add(createDkimSection(report.getDkimAnalyses()));

        // DMARC Analysis
        resultsPane.getChildren().add(createDmarcSection(report.getDmarcAnalysis()));

        // MX Records
        resultsPane.getChildren().add(createMxSection(report.getMxRecords()));

        // Recommendations
        if (!report.getRecommendations().isEmpty()) {
            resultsPane.getChildren().add(createRecommendationsSection(report.getRecommendations()));
        }

        resultsPane.setVisible(true);
        resultsPane.setManaged(true);
    }

    private HBox createScoreCard(EmailAuthAnalyzerService.EmailAuthReport report) {
        HBox card = new HBox(24);
        card.setAlignment(Pos.CENTER_LEFT);
        card.getStyleClass().add("card");

        // Score circle
        StackPane scorePane = new StackPane();

        Circle bgCircle = new Circle(40);
        bgCircle.setFill(Color.web("#F6F8FA"));

        Circle progressCircle = new Circle(40);
        progressCircle.setFill(Color.TRANSPARENT);
        progressCircle.setStroke(getScoreColor(report.getOverallScore()));
        progressCircle.setStrokeWidth(5);

        Label scoreLabel = new Label(String.valueOf(report.getOverallScore()));
        scoreLabel.getStyleClass().add("label-display");
        scoreLabel.setStyle("-fx-font-size: 24px;");

        scorePane.getChildren().addAll(bgCircle, progressCircle, scoreLabel);

        // Details
        VBox details = new VBox(4);

        Label gradeLabel = new Label("Grade: " + report.getScoreGrade());
        gradeLabel.getStyleClass().add("label-title");
        gradeLabel.setStyle("-fx-text-fill: " + toHex(getScoreColor(report.getOverallScore())) + ";");

        Label domainLabel = new Label(report.getDomain());
        domainLabel.getStyleClass().add("label-body");

        details.getChildren().addAll(gradeLabel, domainLabel);

        // Status badges
        VBox badgesBox = new VBox(8);

        HBox badges = new HBox(8);
        badges.getChildren().addAll(
                createMiniStatusBadge("SPF", report.getSpfAnalysis().isRecordFound(), report.getSpfAnalysis().isValid()),
                createMiniStatusBadge("DKIM", !report.getDkimAnalyses().isEmpty(),
                        report.getDkimAnalyses().stream().anyMatch(EmailAuthAnalyzerService.DkimAnalysis::isValid)),
                createMiniStatusBadge("DMARC", report.getDmarcAnalysis().isRecordFound(), report.getDmarcAnalysis().isValid())
        );

        badgesBox.getChildren().add(badges);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        card.getChildren().addAll(scorePane, details, spacer, badgesBox);
        return card;
    }

    private VBox createMiniStatusBadge(String label, boolean found, boolean valid) {
        VBox badge = new VBox(2);
        badge.setAlignment(Pos.CENTER);
        badge.setStyle(
            "-fx-background-color: " + (found ? (valid ? "#DAFBE1" : "#FFF8C5") : "#FFEBE9") + "; " +
            "-fx-background-radius: 8; " +
            "-fx-padding: 8 12;"
        );

        FontIcon icon = new FontIcon(found ? (valid ? FontAwesomeSolid.CHECK_CIRCLE : FontAwesomeSolid.EXCLAMATION_CIRCLE) : FontAwesomeSolid.TIMES_CIRCLE);
        icon.setIconSize(16);
        icon.setIconColor(Color.web(found ? (valid ? "#1A7F37" : "#9A6700") : "#CF222E"));

        Label text = new Label(label);
        text.setStyle("-fx-font-size: 11px; -fx-font-weight: 600; -fx-text-fill: " +
                (found ? (valid ? "#1A7F37" : "#9A6700") : "#CF222E") + ";");

        badge.getChildren().addAll(icon, text);
        return badge;
    }

    private VBox createSpfSection(EmailAuthAnalyzerService.SpfAnalysis analysis) {
        VBox section = createSection("SPF Record", FontAwesomeSolid.ENVELOPE,
                analysis.isRecordFound() ? (analysis.isValid() ? "#1A7F37" : "#9A6700") : "#CF222E");

        if (analysis.isRecordFound()) {
            GridPane grid = new GridPane();
            grid.setHgap(20);
            grid.setVgap(8);

            int row = 0;
            addDetailRow(grid, row++, "Status", analysis.isValid() ? "Valid" : "Has Issues");
            addDetailRow(grid, row++, "Policy", analysis.getPolicy() != null ? analysis.getPolicy().name() : "None");
            addDetailRow(grid, row++, "DNS Lookups", analysis.getDnsLookupCount() + " / 10");
            addDetailRow(grid, row++, "IPv4 Addresses", String.valueOf(analysis.getIp4Mechanisms().size()));
            addDetailRow(grid, row++, "Includes", String.valueOf(analysis.getIncludes().size()));
            addDetailRow(grid, row++, "Has 'a' mechanism", analysis.isHasAMechanism() ? "Yes" : "No");
            addDetailRow(grid, row++, "Has 'mx' mechanism", analysis.isHasMxMechanism() ? "Yes" : "No");

            section.getChildren().add(grid);

            // Raw record
            addRawRecord(section, analysis.getRawRecord());

            // Issues
            if (!analysis.getIssues().isEmpty()) {
                addIssuesList(section, analysis.getIssues());
            }
        } else {
            Label notFound = new Label("No SPF record found for this domain");
            notFound.getStyleClass().add("label-error");
            section.getChildren().add(notFound);
        }

        return section;
    }

    private VBox createDkimSection(List<EmailAuthAnalyzerService.DkimAnalysis> analyses) {
        boolean hasValid = analyses.stream().anyMatch(EmailAuthAnalyzerService.DkimAnalysis::isValid);
        VBox section = createSection("DKIM Records", FontAwesomeSolid.KEY,
                analyses.isEmpty() ? "#CF222E" : (hasValid ? "#1A7F37" : "#9A6700"));

        if (!analyses.isEmpty()) {
            for (EmailAuthAnalyzerService.DkimAnalysis dkim : analyses) {
                VBox dkimBox = new VBox(8);
                dkimBox.getStyleClass().add("section-box");

                HBox headerRow = new HBox(8);
                headerRow.setAlignment(Pos.CENTER_LEFT);

                FontIcon statusIcon = new FontIcon(dkim.isValid() ? FontAwesomeSolid.CHECK_CIRCLE : FontAwesomeSolid.EXCLAMATION_CIRCLE);
                statusIcon.setIconSize(14);
                statusIcon.setIconColor(Color.web(dkim.isValid() ? "#1A7F37" : "#9A6700"));

                Label selectorLabel = new Label("Selector: " + dkim.getSelector());
                selectorLabel.getStyleClass().add("label-section-header");

                headerRow.getChildren().addAll(statusIcon, selectorLabel);

                GridPane grid = new GridPane();
                grid.setHgap(20);
                grid.setVgap(4);

                int row = 0;
                addDetailRow(grid, row++, "Key Type", dkim.getKeyType() != null ? dkim.getKeyType().toUpperCase() : "RSA");
                addDetailRow(grid, row++, "Key Size", dkim.getKeySize() + " bits");

                dkimBox.getChildren().addAll(headerRow, grid);

                if (!dkim.getIssues().isEmpty()) {
                    for (var issue : dkim.getIssues()) {
                        Label issueLabel = new Label("⚠ " + issue.getMessage());
                        issueLabel.getStyleClass().add("label-caption");
                        dkimBox.getChildren().add(issueLabel);
                    }
                }

                section.getChildren().add(dkimBox);
            }
        } else {
            Label notFound = new Label("No DKIM records found. Checked common selectors.");
            notFound.getStyleClass().add("label-error");
            section.getChildren().add(notFound);
        }

        return section;
    }

    private VBox createDmarcSection(EmailAuthAnalyzerService.DmarcAnalysis analysis) {
        VBox section = createSection("DMARC Record", FontAwesomeSolid.SHIELD_ALT,
                analysis.isRecordFound() ? (analysis.isValid() ? "#1A7F37" : "#9A6700") : "#CF222E");

        if (analysis.isRecordFound()) {
            GridPane grid = new GridPane();
            grid.setHgap(20);
            grid.setVgap(8);

            int row = 0;
            addDetailRow(grid, row++, "Policy", analysis.getPolicy() != null ? analysis.getPolicy().toUpperCase() : "None");
            addDetailRow(grid, row++, "Subdomain Policy", analysis.getSubdomainPolicy() != null ? analysis.getSubdomainPolicy().toUpperCase() : "Inherit");
            addDetailRow(grid, row++, "Percentage", analysis.getPercentage() + "%");
            addDetailRow(grid, row++, "Aggregate Reports", analysis.getRuaEmail() != null ? "Enabled" : "Disabled");
            addDetailRow(grid, row++, "Forensic Reports", analysis.getRufEmail() != null ? "Enabled" : "Disabled");
            addDetailRow(grid, row++, "DKIM Alignment", analysis.getDkimAlignment());
            addDetailRow(grid, row++, "SPF Alignment", analysis.getSpfAlignment());

            section.getChildren().add(grid);

            // Raw record
            addRawRecord(section, analysis.getRawRecord());

            // Issues
            if (!analysis.getIssues().isEmpty()) {
                addIssuesList(section, analysis.getIssues());
            }
        } else {
            Label notFound = new Label("No DMARC record found for this domain");
            notFound.getStyleClass().add("label-error");
            section.getChildren().add(notFound);
        }

        return section;
    }

    private VBox createMxSection(List<DnsVerificationService.MxRecord> mxRecords) {
        VBox section = createSection("MX Records", FontAwesomeSolid.SERVER,
                mxRecords.isEmpty() ? "#9A6700" : "#1A7F37");

        if (!mxRecords.isEmpty()) {
            VBox list = new VBox(6);
            for (DnsVerificationService.MxRecord mx : mxRecords) {
                HBox row = new HBox(12);
                row.setAlignment(Pos.CENTER_LEFT);

                Label priorityLabel = new Label(String.valueOf(mx.getPriority()));
                priorityLabel.getStyleClass().addAll("chip", "mono");

                Label hostLabel = new Label(mx.getHostname());
                hostLabel.getStyleClass().add("label-body");

                row.getChildren().addAll(priorityLabel, hostLabel);
                list.getChildren().add(row);
            }
            section.getChildren().add(list);
        } else {
            Label notFound = new Label("No MX records found (domain cannot receive email)");
            notFound.getStyleClass().add("label-body");
            notFound.setStyle("-fx-text-fill: #9A6700;");
            section.getChildren().add(notFound);
        }

        return section;
    }

    private VBox createRecommendationsSection(List<String> recommendations) {
        VBox section = new VBox(12);
        section.getStyleClass().addAll("alert-box", "alert-box-warning");

        HBox header = new HBox(8);
        header.setAlignment(Pos.CENTER_LEFT);

        FontIcon icon = new FontIcon(FontAwesomeSolid.LIGHTBULB);
        icon.setIconSize(16);
        icon.setIconColor(Color.web("#9A6700"));

        Label title = new Label("Recommendations");
        title.getStyleClass().add("label-section-header");
        title.setStyle("-fx-text-fill: #9A6700;");

        header.getChildren().addAll(icon, title);
        section.getChildren().add(header);

        for (String rec : recommendations) {
            Label recLabel = new Label("• " + rec);
            recLabel.getStyleClass().add("label-body");
            recLabel.setWrapText(true);
            section.getChildren().add(recLabel);
        }

        return section;
    }

    private VBox createSection(String title, FontAwesomeSolid iconType, String iconColor) {
        VBox section = new VBox(12);
        section.getStyleClass().add("card");

        HBox header = new HBox(10);
        header.setAlignment(Pos.CENTER_LEFT);

        FontIcon icon = new FontIcon(iconType);
        icon.setIconSize(18);
        icon.setIconColor(Color.web(iconColor));

        Label titleLabel = new Label(title);
        titleLabel.getStyleClass().add("label-subtitle");

        header.getChildren().addAll(icon, titleLabel);
        section.getChildren().add(header);

        return section;
    }

    private void addDetailRow(GridPane grid, int row, String label, String value) {
        Label labelText = new Label(label + ":");
        labelText.getStyleClass().add("label-body");

        Label valueText = new Label(value);
        valueText.getStyleClass().add("label-form-field");

        grid.add(labelText, 0, row);
        grid.add(valueText, 1, row);
    }

    private void addRawRecord(VBox container, String record) {
        if (record == null) return;

        VBox box = new VBox(4);
        box.setPadding(new Insets(8, 0, 0, 0));

        Label label = new Label("Raw Record:");
        label.getStyleClass().add("label-field");

        TextArea textArea = new TextArea(record);
        textArea.setEditable(false);
        textArea.setWrapText(true);
        textArea.setPrefRowCount(2);
        textArea.getStyleClass().addAll("styled-textarea", "mono");

        box.getChildren().addAll(label, textArea);
        container.getChildren().add(box);
    }

    private <T extends Enum<T>> void addIssuesList(VBox container, List<EmailAuthAnalyzerService.Issue<T>> issues) {
        VBox issuesBox = new VBox(4);
        issuesBox.setPadding(new Insets(8, 0, 0, 0));

        Label label = new Label("Issues Found:");
        label.getStyleClass().add("label-field");
        label.setStyle("-fx-text-fill: #9A6700;");
        issuesBox.getChildren().add(label);

        for (var issue : issues) {
            String prefix = switch (issue.getSeverity()) {
                case CRITICAL -> "🔴";
                case HIGH -> "🟠";
                case MEDIUM -> "🟡";
                case LOW -> "🔵";
            };

            Label issueLabel = new Label(prefix + " " + issue.getMessage());
            issueLabel.getStyleClass().add("label-caption");
            issueLabel.setWrapText(true);
            issuesBox.getChildren().add(issueLabel);
        }

        container.getChildren().add(issuesBox);
    }

    private void exportReport() {
        if (currentReport == null) return;

        StringBuilder sb = new StringBuilder();
        sb.append("Email Authentication Report for: ").append(currentReport.getDomain()).append("\n");
        sb.append("=".repeat(60)).append("\n\n");

        sb.append("Overall Score: ").append(currentReport.getOverallScore()).append("/100 (Grade: ")
                .append(currentReport.getScoreGrade()).append(")\n\n");

        // SPF
        sb.append("SPF Analysis:\n");
        sb.append("-".repeat(40)).append("\n");
        if (currentReport.getSpfAnalysis().isRecordFound()) {
            sb.append("Record: ").append(currentReport.getSpfAnalysis().getRawRecord()).append("\n");
            sb.append("Policy: ").append(currentReport.getSpfAnalysis().getPolicy()).append("\n");
            sb.append("DNS Lookups: ").append(currentReport.getSpfAnalysis().getDnsLookupCount()).append("/10\n");
        } else {
            sb.append("No SPF record found\n");
        }
        sb.append("\n");

        // DKIM
        sb.append("DKIM Analysis:\n");
        sb.append("-".repeat(40)).append("\n");
        if (!currentReport.getDkimAnalyses().isEmpty()) {
            for (var dkim : currentReport.getDkimAnalyses()) {
                sb.append("Selector: ").append(dkim.getSelector())
                        .append(" (").append(dkim.getKeySize()).append(" bits)\n");
            }
        } else {
            sb.append("No DKIM records found\n");
        }
        sb.append("\n");

        // DMARC
        sb.append("DMARC Analysis:\n");
        sb.append("-".repeat(40)).append("\n");
        if (currentReport.getDmarcAnalysis().isRecordFound()) {
            sb.append("Record: ").append(currentReport.getDmarcAnalysis().getRawRecord()).append("\n");
            sb.append("Policy: ").append(currentReport.getDmarcAnalysis().getPolicy()).append("\n");
        } else {
            sb.append("No DMARC record found\n");
        }
        sb.append("\n");

        // Recommendations
        if (!currentReport.getRecommendations().isEmpty()) {
            sb.append("Recommendations:\n");
            sb.append("-".repeat(40)).append("\n");
            for (String rec : currentReport.getRecommendations()) {
                sb.append("• ").append(rec).append("\n");
            }
        }

        // Copy to clipboard
        javafx.scene.input.Clipboard clipboard = javafx.scene.input.Clipboard.getSystemClipboard();
        javafx.scene.input.ClipboardContent content = new javafx.scene.input.ClipboardContent();
        content.putString(sb.toString());
        clipboard.setContent(content);

        showInfo("Report copied to clipboard!");
    }

    private Color getScoreColor(int score) {
        if (score >= 80) return Color.web("#1A7F37");
        if (score >= 60) return Color.web("#9A6700");
        return Color.web("#CF222E");
    }

    private String toHex(Color color) {
        return String.format("#%02X%02X%02X",
                (int) (color.getRed() * 255),
                (int) (color.getGreen() * 255),
                (int) (color.getBlue() * 255));
    }

    private void showError(String message) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.setTitle("Error");
        alert.setHeaderText(null);
        alert.setContentText(message);
        alert.showAndWait();
    }

    private void showInfo(String message) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION);
        alert.setTitle("Information");
        alert.setHeaderText(null);
        alert.setContentText(message);
        alert.showAndWait();
    }

    public void shutdown() {
        dnsService.shutdown();
    }
}
