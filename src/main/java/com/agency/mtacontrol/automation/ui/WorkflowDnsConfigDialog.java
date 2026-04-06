package com.agency.mtacontrol.automation.ui;

import com.agency.mtacontrol.model.Credentials;
import com.agency.mtacontrol.model.Server;
import com.agency.mtacontrol.model.Vault;
import com.agency.mtacontrol.security.VaultService;
import com.agency.mtacontrol.service.dns.*;
import javafx.application.Platform;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.control.cell.CheckBoxTableCell;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.stage.Modality;
import javafx.stage.Stage;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.agency.mtacontrol.ui.theme.AppTheme;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import com.agency.mtacontrol.service.ThreadPoolManager;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * Comprehensive DNS configuration dialog for workflows.
 * Allows configuring rDNS, SPF, DMARC settings with instance grouping.
 */
public class WorkflowDnsConfigDialog extends Stage {

    private static final Logger log = LoggerFactory.getLogger(WorkflowDnsConfigDialog.class);

    private final VaultService vaultService;
    private final List<Server> availableInstances;
    private DnsWorkflowConfig resultConfig;

    // rDNS Section
    private ComboBox<String> rdnsProviderCombo;
    private ComboBox<String> rdnsDomainCombo;
    private CheckBox createNewDomainCheckbox;
    private TextField newDomainField;
    private Spinner<Integer> ptrDelaySpinner;
    private Spinner<Integer> ptrVerifyDelaySpinner;
    private Spinner<Integer> ptrVerifyRetriesSpinner;
    private TextField hostnamePatternField;

    // SPF/DMARC Section
    private ComboBox<String> spfProviderCombo;
    private ComboBox<String> spfDomainCombo;
    private Spinner<Integer> spfGroupSizeSpinner;
    private ComboBox<String> dmarcPolicyCombo;
    private TextField dmarcEmailField;
    private CheckBox includeARecordCheckbox;
    private CheckBox includeMxRecordCheckbox;
    private ComboBox<String> spfPolicyCombo;

    // Instance Groups Section
    private VBox groupsContainer;
    private final List<SpfGroupPanel> spfGroups = new ArrayList<>();

    // Loaded data
    private final Map<String, List<String>> providerDomains = new HashMap<>();

    public WorkflowDnsConfigDialog(VaultService vaultService, List<Server> instances) {
        this.vaultService = vaultService;
        this.availableInstances = instances != null ? instances : new ArrayList<>();

        initModality(Modality.APPLICATION_MODAL);
        setTitle("DNS Workflow Configuration");
        setMinWidth(900);
        setMinHeight(700);

        buildUI();

        setWidth(950);
        setHeight(750);
    }

    private void buildUI() {
        VBox root = new VBox(0);
        root.setStyle("-fx-background-color: " + AppTheme.bgPrimary() + ";");

        // Header
        root.getChildren().add(createHeader());

        // Main content with tabs
        TabPane tabPane = new TabPane();
        tabPane.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        tabPane.setStyle("-fx-background-color: " + AppTheme.surface() + ";");
        VBox.setVgrow(tabPane, Priority.ALWAYS);

        // Tab 1: rDNS Configuration
        Tab rdnsTab = new Tab("rDNS (PTR) Configuration");
        rdnsTab.setGraphic(createTabIcon(FontAwesomeSolid.NETWORK_WIRED));
        rdnsTab.setContent(createRdnsSection());

        // Tab 2: SPF/DMARC Configuration
        Tab spfTab = new Tab("SPF & DMARC Configuration");
        spfTab.setGraphic(createTabIcon(FontAwesomeSolid.SHIELD_ALT));
        spfTab.setContent(createSpfDmarcSection());

        // Tab 3: Instance Groups
        Tab groupsTab = new Tab("Instance Groups");
        groupsTab.setGraphic(createTabIcon(FontAwesomeSolid.LAYER_GROUP));
        groupsTab.setContent(createGroupsSection());

        tabPane.getTabs().addAll(rdnsTab, spfTab, groupsTab);
        root.getChildren().add(tabPane);

        // Footer with buttons
        root.getChildren().add(createFooter());

        Scene scene = new Scene(root);
        setScene(scene);

        // Load DNS providers
        loadDnsProviders();
    }

    private HBox createHeader() {
        HBox header = new HBox(12);
        header.setPadding(new Insets(16, 20, 16, 20));
        header.setAlignment(Pos.CENTER_LEFT);
        header.setStyle("-fx-background-color: " + AppTheme.bgSecondary() + "; " +
                "-fx-border-color: " + AppTheme.border() + "; -fx-border-width: 0 0 1 0;");

        FontIcon icon = new FontIcon(FontAwesomeSolid.GLOBE);
        icon.setIconSize(24);
        icon.setIconColor(Color.web(AppTheme.PRIMARY));

        VBox titleBox = new VBox(2);
        Label title = new Label("DNS Workflow Configuration");
        title.setFont(Font.font("System", FontWeight.BOLD, 18));
        title.setTextFill(Color.web(AppTheme.textPrimary()));

        Label subtitle = new Label("Configure rDNS, SPF, and DMARC settings for your workflow");
        subtitle.setFont(Font.font("System", FontWeight.NORMAL, 12));
        subtitle.setTextFill(Color.web(AppTheme.textSecondary()));

        titleBox.getChildren().addAll(title, subtitle);
        header.getChildren().addAll(icon, titleBox);

        return header;
    }

    private ScrollPane createRdnsSection() {
        VBox content = new VBox(16);
        content.setPadding(new Insets(20));
        content.setStyle("-fx-background-color: " + AppTheme.surface() + ";");

        // Provider Selection
        VBox providerSection = createSectionBox("DNS Provider for rDNS", FontAwesomeSolid.SERVER);

        HBox providerRow = new HBox(12);
        providerRow.setAlignment(Pos.CENTER_LEFT);

        rdnsProviderCombo = new ComboBox<>();
        rdnsProviderCombo.setPromptText("Select DNS Provider");
        rdnsProviderCombo.setPrefWidth(200);
        rdnsProviderCombo.getItems().addAll("DeSec", "Cloudflare", "GoDaddy", "Namecheap");
        rdnsProviderCombo.setOnAction(e -> onRdnsProviderChanged());
        styleComboBox(rdnsProviderCombo);

        Button refreshBtn = createSmallButton("Refresh Domains", FontAwesomeSolid.SYNC);
        refreshBtn.setOnAction(e -> loadDomainsForProvider(rdnsProviderCombo.getValue(), rdnsDomainCombo));

        providerRow.getChildren().addAll(
                createFieldLabel("Provider:"),
                rdnsProviderCombo,
                refreshBtn
        );
        providerSection.getChildren().add(providerRow);

        // Domain Selection
        HBox domainRow = new HBox(12);
        domainRow.setAlignment(Pos.CENTER_LEFT);

        rdnsDomainCombo = new ComboBox<>();
        rdnsDomainCombo.setPromptText("Select Domain");
        rdnsDomainCombo.setPrefWidth(250);
        rdnsDomainCombo.setEditable(true);
        styleComboBox(rdnsDomainCombo);

        createNewDomainCheckbox = new CheckBox("Create new domain");
        createNewDomainCheckbox.setStyle("-fx-text-fill: " + AppTheme.textPrimary() + ";");
        createNewDomainCheckbox.setOnAction(e -> {
            newDomainField.setDisable(!createNewDomainCheckbox.isSelected());
            rdnsDomainCombo.setDisable(createNewDomainCheckbox.isSelected());
        });

        domainRow.getChildren().addAll(
                createFieldLabel("Domain:"),
                rdnsDomainCombo,
                createNewDomainCheckbox
        );
        providerSection.getChildren().add(domainRow);

        // New domain field
        HBox newDomainRow = new HBox(12);
        newDomainRow.setAlignment(Pos.CENTER_LEFT);

        newDomainField = new TextField();
        newDomainField.setPromptText("Enter new domain name (e.g., mail.example)");
        newDomainField.setPrefWidth(300);
        newDomainField.setDisable(true);
        styleTextField(newDomainField);

        Label suffixLabel = new Label(".dedyn.io (for DeSec)");
        suffixLabel.setStyle("-fx-text-fill: " + AppTheme.textSecondary() + "; -fx-font-size: 11;");

        newDomainRow.getChildren().addAll(
                createFieldLabel("New Domain:"),
                newDomainField,
                suffixLabel
        );
        providerSection.getChildren().add(newDomainRow);

        content.getChildren().add(providerSection);

        // Hostname Pattern
        VBox patternSection = createSectionBox("Hostname Pattern", FontAwesomeSolid.TAG);

        HBox patternRow = new HBox(12);
        patternRow.setAlignment(Pos.CENTER_LEFT);

        hostnamePatternField = new TextField("{name}");
        hostnamePatternField.setPromptText("Pattern: {name}, {ip}, {ip_last}, {index}");
        hostnamePatternField.setPrefWidth(300);
        styleTextField(hostnamePatternField);

        Label patternHelp = new Label("Variables: {name}=server name, {ip}=IP as dashes, {ip_last}=last octet, {index}=sequence");
        patternHelp.setStyle("-fx-text-fill: " + AppTheme.textSecondary() + "; -fx-font-size: 10;");
        patternHelp.setWrapText(true);

        patternRow.getChildren().addAll(
                createFieldLabel("Pattern:"),
                hostnamePatternField
        );
        patternSection.getChildren().addAll(patternRow, patternHelp);
        content.getChildren().add(patternSection);

        // Timing Configuration
        VBox timingSection = createSectionBox("Timing & Delays", FontAwesomeSolid.CLOCK);

        GridPane timingGrid = new GridPane();
        timingGrid.setHgap(20);
        timingGrid.setVgap(12);

        ptrDelaySpinner = new Spinner<>(30, 600, 150, 10);
        ptrDelaySpinner.setEditable(true);
        ptrDelaySpinner.setPrefWidth(100);

        ptrVerifyDelaySpinner = new Spinner<>(30, 300, 100, 10);
        ptrVerifyDelaySpinner.setEditable(true);
        ptrVerifyDelaySpinner.setPrefWidth(100);

        ptrVerifyRetriesSpinner = new Spinner<>(1, 10, 3, 1);
        ptrVerifyRetriesSpinner.setEditable(true);
        ptrVerifyRetriesSpinner.setPrefWidth(80);

        timingGrid.add(createFieldLabel("PTR Delay (sec):"), 0, 0);
        timingGrid.add(ptrDelaySpinner, 1, 0);
        timingGrid.add(createHelpLabel("Wait before setting PTR after IP allocation"), 2, 0);

        timingGrid.add(createFieldLabel("Verify Delay (sec):"), 0, 1);
        timingGrid.add(ptrVerifyDelaySpinner, 1, 1);
        timingGrid.add(createHelpLabel("Wait before verifying PTR removal"), 2, 1);

        timingGrid.add(createFieldLabel("Verify Retries:"), 0, 2);
        timingGrid.add(ptrVerifyRetriesSpinner, 1, 2);
        timingGrid.add(createHelpLabel("Number of retry attempts for verification"), 2, 2);

        timingSection.getChildren().add(timingGrid);
        content.getChildren().add(timingSection);

        ScrollPane scrollPane = new ScrollPane(content);
        scrollPane.setFitToWidth(true);
        scrollPane.setStyle("-fx-background-color: transparent; -fx-background: #FFFFFF;");
        return scrollPane;
    }

    private ScrollPane createSpfDmarcSection() {
        VBox content = new VBox(16);
        content.setPadding(new Insets(20));
        content.setStyle("-fx-background-color: " + AppTheme.surface() + ";");

        // Provider Selection
        VBox providerSection = createSectionBox("DNS Provider for SPF/DMARC", FontAwesomeSolid.SERVER);

        HBox providerRow = new HBox(12);
        providerRow.setAlignment(Pos.CENTER_LEFT);

        spfProviderCombo = new ComboBox<>();
        spfProviderCombo.setPromptText("Select DNS Provider");
        spfProviderCombo.setPrefWidth(200);
        spfProviderCombo.getItems().addAll("DeSec", "Cloudflare", "GoDaddy", "Namecheap");
        spfProviderCombo.setOnAction(e -> onSpfProviderChanged());
        styleComboBox(spfProviderCombo);

        Button refreshBtn = createSmallButton("Refresh Domains", FontAwesomeSolid.SYNC);
        refreshBtn.setOnAction(e -> loadDomainsForProvider(spfProviderCombo.getValue(), spfDomainCombo));

        providerRow.getChildren().addAll(
                createFieldLabel("Provider:"),
                spfProviderCombo,
                refreshBtn
        );
        providerSection.getChildren().add(providerRow);

        // Domain Selection
        HBox domainRow = new HBox(12);
        domainRow.setAlignment(Pos.CENTER_LEFT);

        spfDomainCombo = new ComboBox<>();
        spfDomainCombo.setPromptText("Select Domain");
        spfDomainCombo.setPrefWidth(250);
        spfDomainCombo.setEditable(true);
        styleComboBox(spfDomainCombo);

        domainRow.getChildren().addAll(
                createFieldLabel("Domain:"),
                spfDomainCombo
        );
        providerSection.getChildren().add(domainRow);

        content.getChildren().add(providerSection);

        // SPF Configuration
        VBox spfSection = createSectionBox("SPF Configuration", FontAwesomeSolid.ENVELOPE);

        GridPane spfGrid = new GridPane();
        spfGrid.setHgap(20);
        spfGrid.setVgap(12);

        spfGroupSizeSpinner = new Spinner<>(1, 20, 4, 1);
        spfGroupSizeSpinner.setEditable(true);
        spfGroupSizeSpinner.setPrefWidth(80);

        spfPolicyCombo = new ComboBox<>();
        spfPolicyCombo.getItems().addAll("-all (Strict/Fail)", "~all (Soft Fail)", "?all (Neutral)");
        spfPolicyCombo.setValue("-all (Strict/Fail)");
        spfPolicyCombo.setPrefWidth(180);
        styleComboBox(spfPolicyCombo);

        includeARecordCheckbox = new CheckBox("Include 'a' mechanism");
        includeARecordCheckbox.setStyle("-fx-text-fill: " + AppTheme.textPrimary() + ";");

        includeMxRecordCheckbox = new CheckBox("Include 'mx' mechanism");
        includeMxRecordCheckbox.setStyle("-fx-text-fill: " + AppTheme.textPrimary() + ";");

        spfGrid.add(createFieldLabel("Group Size:"), 0, 0);
        spfGrid.add(spfGroupSizeSpinner, 1, 0);
        spfGrid.add(createHelpLabel("Number of IPs per SPF record"), 2, 0);

        spfGrid.add(createFieldLabel("SPF Policy:"), 0, 1);
        spfGrid.add(spfPolicyCombo, 1, 1);

        HBox checkboxRow = new HBox(20);
        checkboxRow.getChildren().addAll(includeARecordCheckbox, includeMxRecordCheckbox);
        spfGrid.add(checkboxRow, 1, 2, 2, 1);

        spfSection.getChildren().add(spfGrid);
        content.getChildren().add(spfSection);

        // DMARC Configuration
        VBox dmarcSection = createSectionBox("DMARC Configuration", FontAwesomeSolid.USER_SHIELD);

        GridPane dmarcGrid = new GridPane();
        dmarcGrid.setHgap(20);
        dmarcGrid.setVgap(12);

        dmarcPolicyCombo = new ComboBox<>();
        dmarcPolicyCombo.getItems().addAll("none", "quarantine", "reject");
        dmarcPolicyCombo.setValue("reject");
        dmarcPolicyCombo.setPrefWidth(150);
        styleComboBox(dmarcPolicyCombo);

        dmarcEmailField = new TextField();
        dmarcEmailField.setPromptText("dmarc-reports@example.com");
        dmarcEmailField.setPrefWidth(250);
        styleTextField(dmarcEmailField);

        dmarcGrid.add(createFieldLabel("DMARC Policy:"), 0, 0);
        dmarcGrid.add(dmarcPolicyCombo, 1, 0);
        dmarcGrid.add(createHelpLabel("none=monitor, quarantine=spam, reject=block"), 2, 0);

        dmarcGrid.add(createFieldLabel("Report Email:"), 0, 1);
        dmarcGrid.add(dmarcEmailField, 1, 1);
        dmarcGrid.add(createHelpLabel("Email for DMARC aggregate reports (rua)"), 2, 1);

        dmarcSection.getChildren().add(dmarcGrid);
        content.getChildren().add(dmarcSection);

        ScrollPane scrollPane = new ScrollPane(content);
        scrollPane.setFitToWidth(true);
        scrollPane.setStyle("-fx-background-color: transparent; -fx-background: #FFFFFF;");
        return scrollPane;
    }

    private ScrollPane createGroupsSection() {
        VBox content = new VBox(16);
        content.setPadding(new Insets(20));
        content.setStyle("-fx-background-color: " + AppTheme.surface() + ";");

        // Header with auto-group button
        HBox headerRow = new HBox(12);
        headerRow.setAlignment(Pos.CENTER_LEFT);

        Label sectionLabel = new Label("SPF Instance Groups");
        sectionLabel.setFont(Font.font("System", FontWeight.BOLD, 14));
        sectionLabel.setTextFill(Color.web(AppTheme.textPrimary()));

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button autoGroupBtn = createButton("Auto-Group by Size", FontAwesomeSolid.MAGIC, "#0052CC");
        autoGroupBtn.setOnAction(e -> autoGroupInstances());

        Button addGroupBtn = createButton("Add Group", FontAwesomeSolid.PLUS, "#36B37E");
        addGroupBtn.setOnAction(e -> addNewGroup());

        headerRow.getChildren().addAll(sectionLabel, spacer, autoGroupBtn, addGroupBtn);
        content.getChildren().add(headerRow);

        // Info box
        HBox infoBox = new HBox(8);
        infoBox.setPadding(new Insets(10));
        infoBox.setStyle("-fx-background-color: #E6F2FF; -fx-background-radius: 6;");
        infoBox.setAlignment(Pos.CENTER_LEFT);

        FontIcon infoIcon = new FontIcon(FontAwesomeSolid.INFO_CIRCLE);
        infoIcon.setIconSize(14);
        infoIcon.setIconColor(Color.web(AppTheme.PRIMARY));

        Label infoLabel = new Label("Create groups of instances that will share the same SPF record. Each group gets its own SPF subdomain.");
        infoLabel.setStyle("-fx-text-fill: " + AppTheme.PRIMARY + "; -fx-font-size: 11;");
        infoLabel.setWrapText(true);

        infoBox.getChildren().addAll(infoIcon, infoLabel);
        content.getChildren().add(infoBox);

        // Groups container
        groupsContainer = new VBox(12);
        content.getChildren().add(groupsContainer);

        // Add initial group if instances available
        if (!availableInstances.isEmpty()) {
            addNewGroup();
        }

        ScrollPane scrollPane = new ScrollPane(content);
        scrollPane.setFitToWidth(true);
        scrollPane.setStyle("-fx-background-color: transparent; -fx-background: #FFFFFF;");
        return scrollPane;
    }

    private HBox createFooter() {
        HBox footer = new HBox(12);
        footer.setPadding(new Insets(16, 20, 16, 20));
        footer.setAlignment(Pos.CENTER_RIGHT);
        footer.setStyle("-fx-background-color: " + AppTheme.bgPrimary() + "; -fx-border-color: " + AppTheme.border() + "; -fx-border-width: 1 0 0 0;");

        Button cancelBtn = new Button("Cancel");
        cancelBtn.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-border-color: " + AppTheme.border() + "; -fx-border-radius: 4; -fx-background-radius: 4; -fx-text-fill: " + AppTheme.textPrimary() + "; -fx-padding: 8 16;");
        cancelBtn.setOnAction(e -> close());

        Button applyBtn = new Button("Apply Configuration");
        applyBtn.setStyle("-fx-background-color: " + AppTheme.PRIMARY + "; -fx-text-fill: white; -fx-border-radius: 4; -fx-background-radius: 4; -fx-padding: 8 20; -fx-font-weight: bold;");
        applyBtn.setOnAction(e -> applyConfiguration());

        footer.getChildren().addAll(cancelBtn, applyBtn);
        return footer;
    }

    // ============= Helper Methods =============

    private VBox createSectionBox(String title, FontAwesomeSolid icon) {
        VBox section = new VBox(12);
        section.setPadding(new Insets(16));
        section.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-border-color: " + AppTheme.border() + "; -fx-border-radius: 6; -fx-background-radius: 6;");

        HBox header = new HBox(8);
        header.setAlignment(Pos.CENTER_LEFT);

        FontIcon sectionIcon = new FontIcon(icon);
        sectionIcon.setIconSize(14);
        sectionIcon.setIconColor(Color.web(AppTheme.PRIMARY));

        Label sectionLabel = new Label(title);
        sectionLabel.setFont(Font.font("System", FontWeight.BOLD, 13));
        sectionLabel.setTextFill(Color.web(AppTheme.textPrimary()));

        header.getChildren().addAll(sectionIcon, sectionLabel);
        section.getChildren().add(header);

        return section;
    }

    private FontIcon createTabIcon(FontAwesomeSolid iconType) {
        FontIcon icon = new FontIcon(iconType);
        icon.setIconSize(14);
        icon.setIconColor(Color.web(AppTheme.PRIMARY));
        return icon;
    }

    private Label createFieldLabel(String text) {
        Label label = new Label(text);
        label.setFont(Font.font("System", FontWeight.MEDIUM, 12));
        label.setTextFill(Color.web(AppTheme.textPrimary()));
        label.setMinWidth(120);
        return label;
    }

    private Label createHelpLabel(String text) {
        Label label = new Label(text);
        label.setStyle("-fx-text-fill: " + AppTheme.textSecondary() + "; -fx-font-size: 10;");
        return label;
    }

    private void styleComboBox(ComboBox<?> combo) {
        combo.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-border-color: " + AppTheme.border() + "; -fx-border-radius: 4; -fx-background-radius: 4;");
    }

    private void styleTextField(TextField tf) {
        tf.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-border-color: " + AppTheme.border() + "; -fx-border-radius: 4; -fx-background-radius: 4; -fx-padding: 6 8;");
    }

    private Button createSmallButton(String text, FontAwesomeSolid icon) {
        Button btn = new Button(text);
        FontIcon btnIcon = new FontIcon(icon);
        btnIcon.setIconSize(11);
        btnIcon.setIconColor(Color.web(AppTheme.textSecondary()));
        btn.setGraphic(btnIcon);
        btn.setStyle("-fx-background-color: " + AppTheme.bgSecondary() + "; -fx-border-color: " + AppTheme.border() + "; -fx-border-radius: 3; -fx-background-radius: 3; -fx-text-fill: " + AppTheme.textPrimary() + "; -fx-font-size: 11; -fx-padding: 4 8;");
        return btn;
    }

    private Button createButton(String text, FontAwesomeSolid icon, String color) {
        Button btn = new Button(text);
        FontIcon btnIcon = new FontIcon(icon);
        btnIcon.setIconSize(12);
        btnIcon.setIconColor(Color.WHITE);
        btn.setGraphic(btnIcon);
        btn.setStyle(String.format("-fx-background-color: %s; -fx-text-fill: white; -fx-border-radius: 4; -fx-background-radius: 4; -fx-padding: 6 12; -fx-font-size: 11;", color));
        return btn;
    }

    // ============= Data Loading =============

    private void loadDnsProviders() {
        // Pre-select DeSec as default
        rdnsProviderCombo.setValue("DeSec");
        spfProviderCombo.setValue("DeSec");

        // Load domains for default provider
        onRdnsProviderChanged();
        onSpfProviderChanged();
    }

    private void onRdnsProviderChanged() {
        String provider = rdnsProviderCombo.getValue();
        if (provider != null) {
            loadDomainsForProvider(provider, rdnsDomainCombo);
        }
    }

    private void onSpfProviderChanged() {
        String provider = spfProviderCombo.getValue();
        if (provider != null) {
            loadDomainsForProvider(provider, spfDomainCombo);
        }
    }

    private void loadDomainsForProvider(String provider, ComboBox<String> domainCombo) {
        if (provider == null || vaultService == null) return;

        CompletableFuture.runAsync(() -> {
            try {
                List<String> domains = new ArrayList<>();
                Vault vault = vaultService.getCurrentVault();
                if (vault == null || vault.getVisibleCredentials() == null) {
                    log.warn("Vault not available or no credentials");
                    return;
                }

                switch (provider) {
                    case "DeSec" -> {
                        for (Credentials cred : vault.getVisibleCredentials()) {
                            if (cred instanceof Credentials.DesecCredentials desecCreds) {
                                DesecAccountManager manager = new DesecAccountManager();
                                try {
                                    List<DesecAccountManager.DomainInfo> domainList = manager.listDomains(desecCreds.getApiToken());
                                    if (domainList != null) {
                                        domains.addAll(domainList.stream().map(d -> d.name).toList());
                                    }
                                } catch (Exception e) {
                                    log.warn("Failed to list DeSec domains: {}", e.getMessage());
                                }
                                break;
                            }
                        }
                    }
                    case "Cloudflare" -> {
                        for (Credentials cred : vault.getVisibleCredentials()) {
                            if (cred instanceof Credentials.CloudflareCredentials cfCreds) {
                                CloudflareDnsService service = new CloudflareDnsService(cfCreds);
                                try {
                                    domains.addAll(service.listDomains());
                                } catch (Exception e) {
                                    log.warn("Failed to list Cloudflare domains: {}", e.getMessage());
                                }
                                break;
                            }
                        }
                    }
                    case "GoDaddy" -> {
                        for (Credentials cred : vault.getVisibleCredentials()) {
                            if (cred instanceof Credentials.GodaddyCredentials gdCreds) {
                                // GoDaddy needs a domain for constructor, but we can pass null to list all
                                GodaddyDnsService service = new GodaddyDnsService(gdCreds.getApiKey(), gdCreds.getApiSecret(), null);
                                try {
                                    domains.addAll(service.listDomains());
                                } catch (Exception e) {
                                    log.warn("Failed to list GoDaddy domains: {}", e.getMessage());
                                }
                                break;
                            }
                        }
                    }
                    case "Namecheap" -> {
                        for (Credentials cred : vault.getVisibleCredentials()) {
                            if (cred instanceof Credentials.NamecheapCredentials ncCreds) {
                                NamecheapDnsService service = new NamecheapDnsService(
                                        ncCreds.getApiUser(), ncCreds.getApiKey(),
                                        ncCreds.getUsername(), ncCreds.getClientIp(), null);
                                try {
                                    domains.addAll(service.listDomains());
                                } catch (Exception e) {
                                    log.warn("Failed to list Namecheap domains: {}", e.getMessage());
                                }
                                break;
                            }
                        }
                    }
                }

                providerDomains.put(provider, domains);

                Platform.runLater(() -> {
                    domainCombo.getItems().clear();
                    domainCombo.getItems().addAll(domains);
                    if (!domains.isEmpty()) {
                        domainCombo.setValue(domains.get(0));
                    }
                });
            } catch (Exception e) {
                log.error("Failed to load domains for provider {}: {}", provider, e.getMessage());
                Platform.runLater(() -> {
                    domainCombo.getItems().clear();
                    domainCombo.setPromptText("Error loading domains");
                });
            }
        }, ThreadPoolManager.get().ioPool(), ThreadPoolManager.get().ioPool(), ThreadPoolManager.get().ioPool())
    }

    // ============= Group Management =============

    private void addNewGroup() {
        int groupNum = spfGroups.size() + 1;
        SpfGroupPanel panel = new SpfGroupPanel(groupNum, availableInstances, this::removeGroup);
        spfGroups.add(panel);
        groupsContainer.getChildren().add(panel);
    }

    private void removeGroup(SpfGroupPanel panel) {
        spfGroups.remove(panel);
        groupsContainer.getChildren().remove(panel);
        // Renumber remaining groups
        for (int i = 0; i < spfGroups.size(); i++) {
            spfGroups.get(i).setGroupNumber(i + 1);
        }
    }

    private void autoGroupInstances() {
        // Clear existing groups
        spfGroups.clear();
        groupsContainer.getChildren().clear();

        int groupSize = spfGroupSizeSpinner.getValue();
        List<Server> instances = new ArrayList<>(availableInstances);

        int groupNum = 1;
        for (int i = 0; i < instances.size(); i += groupSize) {
            int end = Math.min(i + groupSize, instances.size());
            List<Server> groupInstances = instances.subList(i, end);

            SpfGroupPanel panel = new SpfGroupPanel(groupNum, availableInstances, this::removeGroup);
            panel.setSelectedInstances(groupInstances);
            spfGroups.add(panel);
            groupsContainer.getChildren().add(panel);
            groupNum++;
        }
    }

    // ============= Configuration =============

    private void applyConfiguration() {
        // Build configuration object
        resultConfig = new DnsWorkflowConfig();

        // rDNS settings
        resultConfig.rdnsProvider = rdnsProviderCombo.getValue();
        resultConfig.rdnsDomain = createNewDomainCheckbox.isSelected() ? newDomainField.getText() : rdnsDomainCombo.getValue();
        resultConfig.createNewRdnsDomain = createNewDomainCheckbox.isSelected();
        resultConfig.hostnamePattern = hostnamePatternField.getText();
        resultConfig.ptrDelaySeconds = ptrDelaySpinner.getValue();
        resultConfig.ptrVerifyDelaySeconds = ptrVerifyDelaySpinner.getValue();
        resultConfig.ptrVerifyRetries = ptrVerifyRetriesSpinner.getValue();

        // SPF/DMARC settings
        resultConfig.spfProvider = spfProviderCombo.getValue();
        resultConfig.spfDomain = spfDomainCombo.getValue();
        resultConfig.spfGroupSize = spfGroupSizeSpinner.getValue();
        resultConfig.spfPolicy = extractSpfPolicy(spfPolicyCombo.getValue());
        resultConfig.includeA = includeARecordCheckbox.isSelected();
        resultConfig.includeMx = includeMxRecordCheckbox.isSelected();
        resultConfig.dmarcPolicy = dmarcPolicyCombo.getValue();
        resultConfig.dmarcEmail = dmarcEmailField.getText();

        // Groups
        resultConfig.instanceGroups = new ArrayList<>();
        for (SpfGroupPanel panel : spfGroups) {
            SpfGroupConfig group = new SpfGroupConfig();
            group.groupName = panel.getGroupName();
            group.subdomain = panel.getSubdomain();
            group.instances = panel.getSelectedInstances().stream()
                    .map(s -> s.getId())
                    .collect(Collectors.toList());
            group.ips = panel.getSelectedInstances().stream()
                    .map(s -> s.getPrimaryPublicIp())
                    .filter(ip -> ip != null && !ip.isEmpty())
                    .collect(Collectors.toList());
            resultConfig.instanceGroups.add(group);
        }

        close();
    }

    private String extractSpfPolicy(String policyDisplay) {
        if (policyDisplay == null) return "-all";
        if (policyDisplay.contains("-all")) return "-all";
        if (policyDisplay.contains("~all")) return "~all";
        if (policyDisplay.contains("?all")) return "?all";
        return "-all";
    }

    public DnsWorkflowConfig getConfig() {
        return resultConfig;
    }

    // ============= Inner Classes =============

    /**
     * Panel for configuring a single SPF group.
     */
    private static class SpfGroupPanel extends VBox {
        private int groupNumber;
        private final TextField groupNameField;
        private final TextField subdomainField;
        private final TableView<InstanceRow> instanceTable;
        private final ObservableList<InstanceRow> tableData;

        public SpfGroupPanel(int groupNum, List<Server> availableInstances, Consumer<SpfGroupPanel> onRemove) {
            this.groupNumber = groupNum;

            setSpacing(10);
            setPadding(new Insets(12));
            setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-border-color: " + AppTheme.border() + "; -fx-border-radius: 6; -fx-background-radius: 6;");

            // Header
            HBox header = new HBox(12);
            header.setAlignment(Pos.CENTER_LEFT);

            Label titleLabel = new Label("Group " + groupNum);
            titleLabel.setFont(Font.font("System", FontWeight.BOLD, 13));
            titleLabel.setTextFill(Color.web(AppTheme.textPrimary()));

            Region spacer = new Region();
            HBox.setHgrow(spacer, Priority.ALWAYS);

            Button removeBtn = new Button("Remove");
            removeBtn.setStyle("-fx-background-color: transparent; -fx-text-fill: #DE350B; -fx-border-color: #DE350B; -fx-border-radius: 3; -fx-background-radius: 3; -fx-font-size: 10; -fx-padding: 2 8;");
            removeBtn.setOnAction(e -> onRemove.accept(this));

            header.getChildren().addAll(titleLabel, spacer, removeBtn);
            getChildren().add(header);

            // Group settings
            HBox settingsRow = new HBox(20);
            settingsRow.setAlignment(Pos.CENTER_LEFT);

            groupNameField = new TextField("spf-group-" + groupNum);
            groupNameField.setPrefWidth(150);
            groupNameField.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-border-color: " + AppTheme.border() + "; -fx-border-radius: 3;");

            subdomainField = new TextField("spf" + groupNum);
            subdomainField.setPrefWidth(120);
            subdomainField.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-border-color: " + AppTheme.border() + "; -fx-border-radius: 3;");

            settingsRow.getChildren().addAll(
                    createSmallLabel("Name:"), groupNameField,
                    createSmallLabel("SPF Subdomain:"), subdomainField
            );
            getChildren().add(settingsRow);

            // Instance table
            tableData = FXCollections.observableArrayList();
            for (Server server : availableInstances) {
                tableData.add(new InstanceRow(server));
            }

            instanceTable = new TableView<>(tableData);
            instanceTable.setPrefHeight(150);
            instanceTable.setStyle("-fx-background-color: " + AppTheme.bgPrimary() + ";");

            TableColumn<InstanceRow, Boolean> selectCol = new TableColumn<>("Select");
            selectCol.setCellValueFactory(data -> data.getValue().selectedProperty());
            selectCol.setCellFactory(tc -> new CheckBoxTableCell<>());
            selectCol.setPrefWidth(60);
            selectCol.setEditable(true);

            TableColumn<InstanceRow, String> nameCol = new TableColumn<>("Server Name");
            nameCol.setCellValueFactory(data -> data.getValue().nameProperty());
            nameCol.setPrefWidth(150);

            TableColumn<InstanceRow, String> ipCol = new TableColumn<>("Public IP");
            ipCol.setCellValueFactory(data -> data.getValue().ipProperty());
            ipCol.setPrefWidth(120);

            TableColumn<InstanceRow, String> instanceCol = new TableColumn<>("Instance ID");
            instanceCol.setCellValueFactory(data -> data.getValue().instanceIdProperty());
            instanceCol.setPrefWidth(150);

            instanceTable.getColumns().addAll(selectCol, nameCol, ipCol, instanceCol);
            instanceTable.setEditable(true);

            getChildren().add(instanceTable);

            // Select all / none buttons
            HBox selectButtons = new HBox(8);
            Button selectAllBtn = new Button("Select All");
            selectAllBtn.setStyle("-fx-background-color: " + AppTheme.bgSecondary() + "; -fx-border-color: " + AppTheme.border() + "; -fx-border-radius: 2; -fx-font-size: 10; -fx-padding: 2 6;");
            selectAllBtn.setOnAction(e -> tableData.forEach(r -> r.setSelected(true)));

            Button selectNoneBtn = new Button("Select None");
            selectNoneBtn.setStyle("-fx-background-color: " + AppTheme.bgSecondary() + "; -fx-border-color: " + AppTheme.border() + "; -fx-border-radius: 2; -fx-font-size: 10; -fx-padding: 2 6;");
            selectNoneBtn.setOnAction(e -> tableData.forEach(r -> r.setSelected(false)));

            Label countLabel = new Label("0 selected");
            countLabel.setStyle("-fx-text-fill: " + AppTheme.textSecondary() + "; -fx-font-size: 10;");

            // Update count when selection changes
            tableData.forEach(row -> row.selectedProperty().addListener((obs, old, val) -> {
                long count = tableData.stream().filter(InstanceRow::isSelected).count();
                countLabel.setText(count + " selected");
            }));

            selectButtons.getChildren().addAll(selectAllBtn, selectNoneBtn, countLabel);
            getChildren().add(selectButtons);
        }

        private Label createSmallLabel(String text) {
            Label label = new Label(text);
            label.setStyle("-fx-text-fill: #5E6C84; -fx-font-size: 11;");
            return label;
        }

        public void setGroupNumber(int num) {
            this.groupNumber = num;
            ((Label) ((HBox) getChildren().get(0)).getChildren().get(0)).setText("Group " + num);
        }

        public String getGroupName() {
            return groupNameField.getText();
        }

        public String getSubdomain() {
            return subdomainField.getText();
        }

        public List<Server> getSelectedInstances() {
            return tableData.stream()
                    .filter(InstanceRow::isSelected)
                    .map(InstanceRow::getServer)
                    .collect(Collectors.toList());
        }

        public void setSelectedInstances(List<Server> instances) {
            Set<String> selectedIds = instances.stream()
                    .map(Server::getId)
                    .collect(Collectors.toSet());
            tableData.forEach(row -> row.setSelected(selectedIds.contains(row.getServer().getId())));
        }
    }

    /**
     * Table row model for instance selection.
     */
    public static class InstanceRow {
        private final Server server;
        private final SimpleBooleanProperty selected = new SimpleBooleanProperty(false);
        private final SimpleStringProperty name;
        private final SimpleStringProperty ip;
        private final SimpleStringProperty instanceId;

        public InstanceRow(Server info) {
            this.server = info;
            this.name = new SimpleStringProperty(info.getLabel() != null ? info.getLabel() : info.getId());
            this.ip = new SimpleStringProperty(info.getPrimaryPublicIp() != null ? info.getPrimaryPublicIp() : "N/A");
            this.instanceId = new SimpleStringProperty(info.getId());
        }

        public Server getServer() { return server; }
        public boolean isSelected() { return selected.get(); }
        public void setSelected(boolean val) { selected.set(val); }
        public SimpleBooleanProperty selectedProperty() { return selected; }
        public SimpleStringProperty nameProperty() { return name; }
        public SimpleStringProperty ipProperty() { return ip; }
        public SimpleStringProperty instanceIdProperty() { return instanceId; }
    }

    // ============= Configuration Classes =============

    /**
     * Complete DNS workflow configuration.
     */
    public static class DnsWorkflowConfig {
        // rDNS settings
        public String rdnsProvider;
        public String rdnsDomain;
        public boolean createNewRdnsDomain;
        public String hostnamePattern;
        public int ptrDelaySeconds;
        public int ptrVerifyDelaySeconds;
        public int ptrVerifyRetries;

        // SPF/DMARC settings
        public String spfProvider;
        public String spfDomain;
        public int spfGroupSize;
        public String spfPolicy;
        public boolean includeA;
        public boolean includeMx;
        public String dmarcPolicy;
        public String dmarcEmail;

        // Instance groups
        public List<SpfGroupConfig> instanceGroups;

        public Map<String, Object> toMap() {
            Map<String, Object> map = new HashMap<>();
            map.put("rdnsProvider", rdnsProvider);
            map.put("rdnsDomain", rdnsDomain);
            map.put("createNewRdnsDomain", createNewRdnsDomain);
            map.put("hostnamePattern", hostnamePattern);
            map.put("ptrDelaySeconds", ptrDelaySeconds);
            map.put("ptrVerifyDelaySeconds", ptrVerifyDelaySeconds);
            map.put("ptrVerifyRetries", ptrVerifyRetries);
            map.put("spfProvider", spfProvider);
            map.put("spfDomain", spfDomain);
            map.put("spfGroupSize", spfGroupSize);
            map.put("spfPolicy", spfPolicy);
            map.put("includeA", includeA);
            map.put("includeMx", includeMx);
            map.put("dmarcPolicy", dmarcPolicy);
            map.put("dmarcEmail", dmarcEmail);
            map.put("instanceGroups", instanceGroups != null ? instanceGroups.stream().map(SpfGroupConfig::toMap).toList() : List.of());
            return map;
        }
    }

    /**
     * SPF group configuration.
     */
    public static class SpfGroupConfig {
        public String groupName;
        public String subdomain;
        public List<String> instances;
        public List<String> ips;

        public Map<String, Object> toMap() {
            Map<String, Object> map = new HashMap<>();
            map.put("groupName", groupName);
            map.put("subdomain", subdomain);
            map.put("instances", instances);
            map.put("ips", ips);
            return map;
        }
    }
}
