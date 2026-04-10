package com.agency.mtacontrol.ui.components;
import com.agency.mtacontrol.ui.theme.AppTheme;

import com.agency.mtacontrol.service.dns.*;
import com.agency.mtacontrol.ui.TableViewStyler;
import javafx.application.Platform;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * DNS Health Dashboard providing comprehensive DNS monitoring and analysis.
 * Shows email authentication status, blacklist checks, and DNS record health.
 */
public class DnsHealthDashboard extends VBox {

    private final DnsVerificationService verificationService;
    private final EmailAuthAnalyzerService emailAuthService;
    private final DnsBlacklistService blacklistService;
    private final DnsAuditService auditService;

    // UI Components
    private TextField domainField;
    private Button analyzeButton;
    private VBox resultsContainer;
    private ProgressIndicator progressIndicator;

    // Score display
    private Label scoreLabel;
    private Label gradeLabel;
    private Circle scoreCircle;

    // Status cards
    private VBox spfCard;
    private VBox dkimCard;
    private VBox dmarcCard;
    private VBox blacklistCard;

    // Audit table
    private TableView<DnsAuditService.DnsAuditEntry> auditTable;
    private ObservableList<DnsAuditService.DnsAuditEntry> auditEntries;

    public DnsHealthDashboard(DnsAuditService auditService) {
        this.verificationService = new DnsVerificationService();
        this.emailAuthService = new EmailAuthAnalyzerService(verificationService);
        this.blacklistService = new DnsBlacklistService();
        this.auditService = auditService;

        initializeUI();
        loadRecentAuditEntries();
    }

    private void initializeUI() {
        setSpacing(24);
        setPadding(new Insets(24));
        getStyleClass().add("dns-health-dashboard");

        // Header
        var header = createHeader();
        getChildren().add(header);

        // Domain input section
        var inputSection = createDomainInputSection();
        getChildren().add(inputSection);

        // Results container
        resultsContainer = new VBox(20);
        resultsContainer.setVisible(false);
        resultsContainer.setManaged(false);
        getChildren().add(resultsContainer);

        // Recent activity section
        var activity = createRecentActivitySection();
        getChildren().add(activity);

        // Staggered fade-in entrance
        com.agency.mtacontrol.ui.PageTransitions.staggerFadeIn(60, header, inputSection, activity).play();
    }

    private HBox createHeader() {
        HBox header = new HBox(16);
        header.setAlignment(Pos.CENTER_LEFT);

        FontIcon icon = new FontIcon(FontAwesomeSolid.SHIELD_ALT);
        icon.setIconSize(28);
        icon.setIconColor(Color.web("#0969DA"));

        VBox titleBox = new VBox(4);
        Label title = new Label("DNS Health Dashboard");
        title.getStyleClass().add("label-page-header");

        Label subtitle = new Label("Monitor email authentication, blacklist status, and DNS record health");
        subtitle.getStyleClass().add("label-caption");

        titleBox.getChildren().addAll(title, subtitle);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        // Quick actions
        Button templatesBtn = createActionButton("Templates", FontAwesomeSolid.FILE_ALT);
        Button propagationBtn = createActionButton("Propagation", FontAwesomeSolid.GLOBE);

        header.getChildren().addAll(icon, titleBox, spacer, templatesBtn, propagationBtn);
        return header;
    }

    private Button createActionButton(String text, FontAwesomeSolid iconType) {
        Button btn = new Button(text);
        FontIcon icon = new FontIcon(iconType);
        icon.setIconSize(14);
        btn.setGraphic(icon);
        btn.getStyleClass().addAll("button", "button-ghost");
        return btn;
    }

    private VBox createDomainInputSection() {
        VBox section = new VBox(16);
        section.getStyleClass().add("card");

        Label sectionTitle = new Label("Analyze Domain");
        sectionTitle.getStyleClass().add("label-subtitle");

        HBox inputRow = new HBox(12);
        inputRow.setAlignment(Pos.CENTER_LEFT);

        domainField = new TextField();
        domainField.setPromptText("Enter domain to analyze (e.g., example.com)");
        domainField.setPrefWidth(400);
        domainField.getStyleClass().add("styled-input");

        analyzeButton = new Button("Analyze");
        FontIcon analyzeIcon = new FontIcon(FontAwesomeSolid.SEARCH);
        analyzeIcon.setIconSize(14);
        analyzeIcon.setIconColor(Color.WHITE);
        analyzeButton.setGraphic(analyzeIcon);
        analyzeButton.getStyleClass().addAll("button", "button-primary", "button-lg");
        analyzeButton.setOnAction(e -> analyzeDomain());

        progressIndicator = new ProgressIndicator();
        progressIndicator.setPrefSize(24, 24);
        progressIndicator.setVisible(false);

        inputRow.getChildren().addAll(domainField, analyzeButton, progressIndicator);

        // Hint text
        Label hint = new Label("Checks SPF, DKIM, DMARC records and blacklist status");
        hint.getStyleClass().add("label-helper");

        section.getChildren().addAll(sectionTitle, inputRow, hint);
        return section;
    }

    private void analyzeDomain() {
        String domain = domainField.getText().trim();
        if (domain.isEmpty()) {
            showAlert("Please enter a domain to analyze");
            return;
        }

        // Clean domain
        domain = domain.toLowerCase()
                .replaceFirst("^https?://", "")
                .replaceFirst("^www\\.", "")
                .split("/")[0];

        final String cleanDomain = domain;

        // Show loading state
        analyzeButton.setDisable(true);
        progressIndicator.setVisible(true);
        resultsContainer.setVisible(false);
        resultsContainer.setManaged(false);

        // Run analysis in background
        CompletableFuture.supplyAsync(() -> {
            EmailAuthAnalyzerService.EmailAuthReport authReport = emailAuthService.analyzeEmailAuth(cleanDomain);
            DnsBlacklistService.BlacklistReport blacklistReport = null;

            // Get IPs for blacklist check if A records exist
            List<String> aRecords = verificationService.lookupA(cleanDomain);
            if (!aRecords.isEmpty()) {
                blacklistReport = blacklistService.quickCheckIP(aRecords.get(0));
            }

            return new AnalysisResult(authReport, blacklistReport);
        }).thenAcceptAsync(result -> Platform.runLater(() -> {
            displayResults(result);
            analyzeButton.setDisable(false);
            progressIndicator.setVisible(false);
        })).exceptionally(ex -> {
            Platform.runLater(() -> {
                showAlert("Analysis failed: " + ex.getMessage());
                analyzeButton.setDisable(false);
                progressIndicator.setVisible(false);
            });
            return null;
        });
    }

    private void displayResults(AnalysisResult result) {
        resultsContainer.getChildren().clear();

        // Score overview
        resultsContainer.getChildren().add(createScoreOverview(result.authReport));

        // Status cards grid
        resultsContainer.getChildren().add(createStatusCardsGrid(result));

        // Recommendations
        if (!result.authReport.getRecommendations().isEmpty()) {
            resultsContainer.getChildren().add(createRecommendationsSection(result.authReport));
        }

        // Raw records section
        resultsContainer.getChildren().add(createRawRecordsSection(result.authReport));

        resultsContainer.setVisible(true);
        resultsContainer.setManaged(true);
    }

    private HBox createScoreOverview(EmailAuthAnalyzerService.EmailAuthReport report) {
        HBox overview = new HBox(32);
        overview.setAlignment(Pos.CENTER_LEFT);
        overview.getStyleClass().add("card");

        // Score circle
        StackPane scorePane = new StackPane();
        scorePane.setPrefSize(120, 120);

        Circle bgCircle = new Circle(55);
        bgCircle.setFill(Color.web("#F6F8FA"));
        bgCircle.setStroke(Color.web("#D0D7DE"));
        bgCircle.setStrokeWidth(2);

        Circle progressCircle = new Circle(55);
        progressCircle.setFill(Color.TRANSPARENT);
        progressCircle.setStroke(getScoreColor(report.getOverallScore()));
        progressCircle.setStrokeWidth(6);
        progressCircle.getStrokeDashArray().addAll(
                report.getOverallScore() * 3.45, // Circumference portion
                345.0 - (report.getOverallScore() * 3.45)
        );
        progressCircle.setRotate(-90);

        VBox scoreText = new VBox(2);
        scoreText.setAlignment(Pos.CENTER);

        scoreLabel = new Label(String.valueOf(report.getOverallScore()));
        scoreLabel.setStyle("-fx-font-size: 32px; -fx-font-weight: 700; -fx-text-fill: " +
                toHex(getScoreColor(report.getOverallScore())) + ";");

        gradeLabel = new Label("Grade: " + report.getScoreGrade());
        gradeLabel.getStyleClass().add("label-field");

        scoreText.getChildren().addAll(scoreLabel, gradeLabel);
        scorePane.getChildren().addAll(bgCircle, progressCircle, scoreText);

        // Score details
        VBox details = new VBox(8);
        details.setAlignment(Pos.CENTER_LEFT);

        Label domainLabel = new Label(report.getDomain());
        domainLabel.getStyleClass().add("label-page-header");

        Label statusLabel = new Label(getStatusText(report.getOverallScore()));
        statusLabel.getStyleClass().add("label-caption");

        HBox badges = new HBox(8);
        badges.getChildren().addAll(
                createStatusBadge("SPF", report.getSpfAnalysis().isRecordFound()),
                createStatusBadge("DKIM", !report.getDkimAnalyses().isEmpty()),
                createStatusBadge("DMARC", report.getDmarcAnalysis().isRecordFound())
        );

        details.getChildren().addAll(domainLabel, statusLabel, badges);

        overview.getChildren().addAll(scorePane, details);
        return overview;
    }

    private HBox createStatusBadge(String label, boolean found) {
        HBox badge = new HBox(6);
        badge.setAlignment(Pos.CENTER);
        badge.setStyle(
            "-fx-background-color: " + (found ? "#DAFBE1" : "#FFEBE9") + "; " +
            "-fx-background-radius: 16; " +
            "-fx-padding: 6 12;"
        );

        FontIcon icon = new FontIcon(found ? FontAwesomeSolid.CHECK : FontAwesomeSolid.TIMES);
        icon.setIconSize(12);
        icon.setIconColor(Color.web(found ? "#1A7F37" : "#CF222E"));

        Label text = new Label(label);
        text.setStyle("-fx-font-size: 12px; -fx-font-weight: 600; -fx-text-fill: " +
                (found ? "#1A7F37" : "#CF222E") + ";");

        badge.getChildren().addAll(icon, text);
        return badge;
    }

    private GridPane createStatusCardsGrid(AnalysisResult result) {
        GridPane grid = new GridPane();
        grid.setHgap(16);
        grid.setVgap(16);

        // SPF Card
        spfCard = createSpfCard(result.authReport.getSpfAnalysis());
        grid.add(spfCard, 0, 0);

        // DKIM Card
        dkimCard = createDkimCard(result.authReport.getDkimAnalyses());
        grid.add(dkimCard, 1, 0);

        // DMARC Card
        dmarcCard = createDmarcCard(result.authReport.getDmarcAnalysis());
        grid.add(dmarcCard, 0, 1);

        // Blacklist Card
        blacklistCard = createBlacklistCard(result.blacklistReport);
        grid.add(blacklistCard, 1, 1);

        // Make cards expand equally
        ColumnConstraints col = new ColumnConstraints();
        col.setPercentWidth(50);
        grid.getColumnConstraints().addAll(col, col);

        return grid;
    }

    private VBox createSpfCard(EmailAuthAnalyzerService.SpfAnalysis analysis) {
        VBox card = createStatusCard(
                "SPF Record",
                FontAwesomeSolid.ENVELOPE,
                analysis.isRecordFound() ? (analysis.isValid() ? "valid" : "warning") : "error"
        );

        VBox content = (VBox) card.getChildren().get(1);

        if (analysis.isRecordFound()) {
            addCardRow(content, "Policy", analysis.getPolicy() != null ? analysis.getPolicy().name() : "None");
            addCardRow(content, "DNS Lookups", analysis.getDnsLookupCount() + "/10");
            addCardRow(content, "IP4 Mechanisms", String.valueOf(analysis.getIp4Mechanisms().size()));

            if (!analysis.getIssues().isEmpty()) {
                Label issuesLabel = new Label(analysis.getIssues().size() + " issue(s) found");
                issuesLabel.getStyleClass().add("label-caption");
                issuesLabel.setStyle("-fx-text-fill: #9A6700;");
                content.getChildren().add(issuesLabel);
            }
        } else {
            Label notFound = new Label("No SPF record found");
            notFound.getStyleClass().add("label-error");
            content.getChildren().add(notFound);
        }

        return card;
    }

    private VBox createDkimCard(List<EmailAuthAnalyzerService.DkimAnalysis> analyses) {
        boolean hasValid = analyses.stream().anyMatch(EmailAuthAnalyzerService.DkimAnalysis::isValid);

        VBox card = createStatusCard(
                "DKIM Record",
                FontAwesomeSolid.KEY,
                hasValid ? "valid" : (analyses.isEmpty() ? "error" : "warning")
        );

        VBox content = (VBox) card.getChildren().get(1);

        if (!analyses.isEmpty()) {
            for (EmailAuthAnalyzerService.DkimAnalysis dkim : analyses) {
                HBox row = new HBox(8);
                row.setAlignment(Pos.CENTER_LEFT);

                FontIcon icon = new FontIcon(dkim.isValid() ? FontAwesomeSolid.CHECK_CIRCLE : FontAwesomeSolid.EXCLAMATION_CIRCLE);
                icon.setIconSize(12);
                icon.setIconColor(Color.web(dkim.isValid() ? "#1A7F37" : "#9A6700"));

                Label selectorLabel = new Label(dkim.getSelector() + " (" + dkim.getKeySize() + " bits)");
                selectorLabel.getStyleClass().add("label-form-field");

                row.getChildren().addAll(icon, selectorLabel);
                content.getChildren().add(row);
            }
        } else {
            Label notFound = new Label("No DKIM records found");
            notFound.getStyleClass().add("label-error");
            content.getChildren().add(notFound);
        }

        return card;
    }

    private VBox createDmarcCard(EmailAuthAnalyzerService.DmarcAnalysis analysis) {
        VBox card = createStatusCard(
                "DMARC Record",
                FontAwesomeSolid.SHIELD_ALT,
                analysis.isRecordFound() ? (analysis.isValid() ? "valid" : "warning") : "error"
        );

        VBox content = (VBox) card.getChildren().get(1);

        if (analysis.isRecordFound()) {
            addCardRow(content, "Policy", analysis.getPolicy() != null ? analysis.getPolicy().toUpperCase() : "None");
            addCardRow(content, "Percentage", analysis.getPercentage() + "%");
            addCardRow(content, "Reports", analysis.getRuaEmail() != null ? "Enabled" : "Disabled");

            if (!analysis.getIssues().isEmpty()) {
                Label issuesLabel = new Label(analysis.getIssues().size() + " issue(s) found");
                issuesLabel.getStyleClass().add("label-caption");
                issuesLabel.setStyle("-fx-text-fill: #9A6700;");
                content.getChildren().add(issuesLabel);
            }
        } else {
            Label notFound = new Label("No DMARC record found");
            notFound.getStyleClass().add("label-error");
            content.getChildren().add(notFound);
        }

        return card;
    }

    private VBox createBlacklistCard(DnsBlacklistService.BlacklistReport report) {
        String status = report != null ? (report.isClean() ? "valid" : "error") : "neutral";

        VBox card = createStatusCard("Blacklist Status", FontAwesomeSolid.BAN, status);

        VBox content = (VBox) card.getChildren().get(1);

        if (report != null) {
            addCardRow(content, "Status", report.isClean() ? "Clean" : report.getListedCount() + " listing(s)");
            addCardRow(content, "Checked", report.getTotalChecked() + " blacklists");

            if (!report.isClean()) {
                for (DnsBlacklistService.BlacklistCheckResult listing : report.getListings()) {
                    Label listingLabel = new Label("• " + listing.getInfo().getName());
                    listingLabel.getStyleClass().add("label-error");
                    content.getChildren().add(listingLabel);
                }
            }
        } else {
            Label noCheck = new Label("No IP address to check");
            noCheck.getStyleClass().add("label-caption");
            content.getChildren().add(noCheck);
        }

        return card;
    }

    private VBox createStatusCard(String title, FontAwesomeSolid iconType, String status) {
        VBox card = new VBox(12);
        card.getStyleClass().add("card");

        // Header
        HBox header = new HBox(12);
        header.setAlignment(Pos.CENTER_LEFT);

        FontIcon icon = new FontIcon(iconType);
        icon.setIconSize(20);
        icon.setIconColor(Color.web(getStatusIconColor(status)));

        Label titleLabel = new Label(title);
        titleLabel.getStyleClass().add("label-subtitle");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Label statusBadge = new Label(getStatusLabel(status));
        statusBadge.setStyle(
            "-fx-background-color: " + getStatusBgColor(status) + "; " +
            "-fx-text-fill: " + getStatusTextColor(status) + "; " +
            "-fx-background-radius: 12; " +
            "-fx-padding: 4 12; " +
            "-fx-font-size: 11px; " +
            "-fx-font-weight: 600;"
        );

        header.getChildren().addAll(icon, titleLabel, spacer, statusBadge);

        // Content container
        VBox content = new VBox(8);
        content.setPadding(new Insets(8, 0, 0, 0));

        card.getChildren().addAll(header, content);
        return card;
    }

    private void addCardRow(VBox container, String label, String value) {
        HBox row = new HBox();
        row.setAlignment(Pos.CENTER_LEFT);

        Label labelText = new Label(label + ":");
        labelText.getStyleClass().add("label-form-field");
        labelText.setMinWidth(100);

        Label valueText = new Label(value);
        valueText.getStyleClass().addAll("label-form-field", "font-bold");

        row.getChildren().addAll(labelText, valueText);
        container.getChildren().add(row);
    }

    private VBox createRecommendationsSection(EmailAuthAnalyzerService.EmailAuthReport report) {
        VBox section = new VBox(12);
        section.getStyleClass().addAll("alert-box", "alert-box-warning");

        HBox header = new HBox(8);
        header.setAlignment(Pos.CENTER_LEFT);

        FontIcon icon = new FontIcon(FontAwesomeSolid.LIGHTBULB);
        icon.setIconSize(18);
        icon.setIconColor(Color.web("#9A6700"));

        Label title = new Label("Recommendations");
        title.getStyleClass().add("label-subtitle");

        header.getChildren().addAll(icon, title);
        section.getChildren().add(header);

        for (String recommendation : report.getRecommendations()) {
            Label recLabel = new Label("• " + recommendation);
            recLabel.getStyleClass().add("label-form-field");
            recLabel.setWrapText(true);
            section.getChildren().add(recLabel);
        }

        return section;
    }

    private VBox createRawRecordsSection(EmailAuthAnalyzerService.EmailAuthReport report) {
        VBox section = new VBox(12);
        section.getStyleClass().add("card-flat");

        Label title = new Label("Raw DNS Records");
        title.getStyleClass().add("label-subtitle");
        section.getChildren().add(title);

        // SPF
        if (report.getSpfAnalysis().isRecordFound()) {
            addRawRecordDisplay(section, "SPF", report.getSpfAnalysis().getRawRecord());
        }

        // DMARC
        if (report.getDmarcAnalysis().isRecordFound()) {
            addRawRecordDisplay(section, "DMARC", report.getDmarcAnalysis().getRawRecord());
        }

        // DKIM
        for (EmailAuthAnalyzerService.DkimAnalysis dkim : report.getDkimAnalyses()) {
            addRawRecordDisplay(section, "DKIM (" + dkim.getSelector() + ")", dkim.getRawRecord());
        }

        return section;
    }

    private void addRawRecordDisplay(VBox container, String label, String value) {
        VBox recordBox = new VBox(4);

        Label labelText = new Label(label);
        labelText.getStyleClass().add("label-field");

        TextArea valueArea = new TextArea(value);
        valueArea.setEditable(false);
        valueArea.setWrapText(true);
        valueArea.setPrefRowCount(2);
        valueArea.getStyleClass().addAll("styled-textarea", "mono");

        recordBox.getChildren().addAll(labelText, valueArea);
        container.getChildren().add(recordBox);
    }

    private VBox createRecentActivitySection() {
        VBox section = new VBox(16);
        section.getStyleClass().add("card");

        HBox header = new HBox(12);
        header.setAlignment(Pos.CENTER_LEFT);

        FontIcon icon = new FontIcon(FontAwesomeSolid.HISTORY);
        icon.setIconSize(18);
        icon.setIconColor(Color.web("#656D76"));

        Label title = new Label("Recent DNS Activity");
        title.getStyleClass().add("label-subtitle");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button refreshBtn = new Button("Refresh");
        refreshBtn.getStyleClass().addAll("button", "button-ghost", "button-sm");
        refreshBtn.setOnAction(e -> loadRecentAuditEntries());

        header.getChildren().addAll(icon, title, spacer, refreshBtn);

        // Audit table
        auditEntries = FXCollections.observableArrayList();
        auditTable = new TableView<>(auditEntries);
        auditTable.setPrefHeight(200);
        TableViewStyler.applyCompactStyle(auditTable);

        TableColumn<DnsAuditService.DnsAuditEntry, String> timeCol = new TableColumn<>("Time");
        timeCol.setCellValueFactory(data -> new SimpleStringProperty(data.getValue().getDisplayTimestamp()));
        timeCol.setPrefWidth(150);

        TableColumn<DnsAuditService.DnsAuditEntry, String> domainCol = new TableColumn<>("Domain");
        domainCol.setCellValueFactory(data -> new SimpleStringProperty(data.getValue().getDomain()));
        domainCol.setPrefWidth(150);

        TableColumn<DnsAuditService.DnsAuditEntry, String> typeCol = new TableColumn<>("Type");
        typeCol.setCellValueFactory(data -> new SimpleStringProperty(data.getValue().getRecordType()));
        typeCol.setPrefWidth(80);

        TableColumn<DnsAuditService.DnsAuditEntry, String> opCol = new TableColumn<>("Operation");
        opCol.setCellValueFactory(data -> new SimpleStringProperty(data.getValue().getDisplayOperation()));
        opCol.setPrefWidth(100);

        TableColumn<DnsAuditService.DnsAuditEntry, String> statusCol = new TableColumn<>("Status");
        statusCol.setCellValueFactory(data -> new SimpleStringProperty(data.getValue().isSuccess() ? "Success" : "Failed"));
        statusCol.setCellFactory(col -> TableViewStyler.createMinimalStatusCell());
        statusCol.setPrefWidth(100);

        auditTable.getColumns().addAll(timeCol, domainCol, typeCol, opCol, statusCol);

        // Enhanced table toolbar (column toggle + CSV export)
        HBox tableToolbar = new com.agency.mtacontrol.ui.TableViewEnhancer<>(auditTable).buildCompactToolbar();

        section.getChildren().addAll(header, tableToolbar, auditTable);
        return section;
    }

    private void loadRecentAuditEntries() {
        if (auditService != null) {
            List<DnsAuditService.DnsAuditEntry> recent = auditService.getRecentChanges(10);
            auditEntries.setAll(recent);
        }
    }

    // ==================== Helper Methods ====================

    private Color getScoreColor(int score) {
        if (score >= 80) return Color.web("#1A7F37");
        if (score >= 60) return Color.web("#9A6700");
        return Color.web("#CF222E");
    }

    private String getStatusText(int score) {
        if (score >= 90) return "Excellent email authentication setup";
        if (score >= 80) return "Good email authentication with minor improvements possible";
        if (score >= 60) return "Moderate email authentication - improvements recommended";
        return "Poor email authentication - immediate action required";
    }

    private String getStatusLabel(String status) {
        return switch (status) {
            case "valid" -> "Valid";
            case "warning" -> "Warning";
            case "error" -> "Error";
            default -> "Unknown";
        };
    }

    private String getStatusBgColor(String status) {
        return switch (status) {
            case "valid" -> "#DAFBE1";
            case "warning" -> "#FFF8C5";
            case "error" -> "#FFEBE9";
            default -> "#F6F8FA";
        };
    }

    private String getStatusTextColor(String status) {
        return switch (status) {
            case "valid" -> "#1A7F37";
            case "warning" -> "#9A6700";
            case "error" -> "#CF222E";
            default -> "#656D76";
        };
    }

    private String getStatusIconColor(String status) {
        return switch (status) {
            case "valid" -> "#1A7F37";
            case "warning" -> "#9A6700";
            case "error" -> "#CF222E";
            default -> "#656D76";
        };
    }

    private String toHex(Color color) {
        return String.format("#%02X%02X%02X",
                (int) (color.getRed() * 255),
                (int) (color.getGreen() * 255),
                (int) (color.getBlue() * 255));
    }

    private void showAlert(String message) {
        Alert alert = new Alert(Alert.AlertType.WARNING);
        alert.setTitle("DNS Health Check");
        alert.setHeaderText(null);
        alert.setContentText(message);
        alert.showAndWait();
    }

    /**
     * Shutdown services.
     */
    public void shutdown() {
        verificationService.shutdown();
        blacklistService.shutdown();
    }

    // ==================== Data Classes ====================

    private record AnalysisResult(
            EmailAuthAnalyzerService.EmailAuthReport authReport,
            DnsBlacklistService.BlacklistReport blacklistReport
    ) {}
}
