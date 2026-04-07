package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.model.Credentials;
import com.agency.mtacontrol.model.IpAllocation;
import com.agency.mtacontrol.model.Vault;
import com.agency.mtacontrol.service.OperationManager;
import com.agency.mtacontrol.service.OperationManager.OperationType;
import com.agency.mtacontrol.service.ThreadPoolManager;

import com.agency.mtacontrol.security.VaultService;
import com.agency.mtacontrol.service.cloud.AWSClientFactory;
import com.agency.mtacontrol.service.cloud.AWSNetworkService;
import com.agency.mtacontrol.service.cloud.AWSSessionManager;
import com.agency.mtacontrol.service.dns.CloudflareDnsService;
import com.agency.mtacontrol.service.dns.DesecAccountManager;
import com.agency.mtacontrol.service.dns.DesecDnsService;
import com.agency.mtacontrol.service.dns.GodaddyDnsService;
import com.agency.mtacontrol.service.dns.NamecheapDnsService;
import com.agency.mtacontrol.service.GroupingUtils;
import com.agency.mtacontrol.util.RandomNameGenerator;
import javafx.application.Platform;
import javafx.beans.property.SimpleStringProperty;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.stage.Modality;
import javafx.stage.Window;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;
import com.agency.mtacontrol.ui.components.execution.ExecutionPanel;
import com.agency.mtacontrol.ui.theme.AppTheme;
import com.agency.mtacontrol.ui.theme.StyleUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.agency.mtacontrol.service.ThreadPoolManager;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;
import com.agency.mtacontrol.service.ThreadPoolManager;

/**
 * Professional Set PTR Records Dialog with modern styling.
 * Features:
 * - Modern gradient header with icon
 * - Professional form styling
 * - Live preview with validation
 * - Background operation support via OperationManager
 * - DNS provider selection (DeSec, Cloudflare, etc.)
 */
public class SetPtrDialog extends Dialog<Void> {

    private static final Logger log = LoggerFactory.getLogger(SetPtrDialog.class);

    // Colors matching the application theme
    private static final String COLOR_PRIMARY = AppTheme.PRIMARY;
    private static final String COLOR_SUCCESS = AppTheme.SUCCESS_DARK;
    private static final String COLOR_ERROR = AppTheme.DANGER;
    private static final String COLOR_WARNING = AppTheme.WARNING;
    private static final String COLOR_BG_DARK = AppTheme.BG_DARK;
    private static final String COLOR_BG_LIGHT = AppTheme.bgPrimary();
    private static final String COLOR_BORDER = AppTheme.border();
    private static final String COLOR_TEXT_MUTED = AppTheme.textSecondary();

    // Services
    private final VaultService vaultService;
    private final AWSSessionManager awsSessionManager;
    private final List<IpAllocation> selectedIps;
    private final Runnable onComplete;

    // UI Components
    private ComboBox<String> providerCombo;
    private ComboBox<String> accountCombo;
    private ToggleGroup domainToggle;
    private RadioButton useExistingRb;
    private RadioButton createNewRb;
    private RadioButton singleManualDomainRb;
    private TextField singleManualDomainField;
    private CheckBox singleWildcardCheck;
    private VBox singleProviderContainer;
    private VBox singleProviderSectionRef;
    private ComboBox<String> existingDomainCombo;
    private TextField newDomainField;
    private TextField patternField;
    private Spinner<Integer> ipCountSpinner;
    private Spinner<Integer> propagationSpinner;
    private TableView<PtrPreviewRow> previewTable;
    private Label statusLabel;
    private Button executeButton;
    private VBox domainSection;
    private Label domainWarningLabel;

    // Group mode
    private CheckBox groupModeCheck;
    private VBox groupsContainer;
    private List<PtrGroupPanel> ptrGroupPanels = new ArrayList<>();
    private VBox singleModeContainer; // wraps provider + domain + pattern sections

    // State
    private Credentials selectedCredentials;
    private String selectedDomain = "";

    public SetPtrDialog(VaultService vaultService, AWSSessionManager awsSessionManager,
                        List<IpAllocation> selectedIps, Window owner, Runnable onComplete) {
        this.vaultService = vaultService;
        this.awsSessionManager = awsSessionManager;
        this.selectedIps = selectedIps;
        this.onComplete = onComplete;

        setTitle("Set PTR Records");
        initOwner(owner);
        initModality(Modality.APPLICATION_MODAL);
        setResizable(true);

        // RandomNameGenerator no longer resets — used names are persisted across sessions
        buildUI();
        setupBindings();
        loadAccounts();

        // Auto-restore saved group configurations if available
        List<SaveablePtrGroupConfig> saved = loadSavedPtrGroups();
        if (!saved.isEmpty()) {
            restoreSavedPtrGroups();
            log.info("Auto-restored {} saved PTR group(s) on dialog open", saved.size());
        }

        updatePreview();
    }

    private void buildUI() {
        DialogPane dialogPane = getDialogPane();
        dialogPane.getButtonTypes().addAll(ButtonType.CANCEL);
        // [AGENT-FIX] Responsive sizing — adapts to screen resolution
        javafx.geometry.Rectangle2D screenBounds = javafx.stage.Screen.getPrimary().getVisualBounds();
        dialogPane.setPrefWidth(Math.min(screenBounds.getWidth() * 0.5, screenBounds.getWidth() - 100));
        dialogPane.setPrefHeight(Math.min(screenBounds.getHeight() * 0.8, screenBounds.getHeight() - 80));
        dialogPane.setMinWidth(650);
        dialogPane.setMinHeight(550);
        dialogPane.setMinWidth(600);
        dialogPane.setMinHeight(550);

        // Use BorderPane: Top=header, Center=scroll, Bottom=actions (always visible)
        javafx.scene.layout.BorderPane root = new javafx.scene.layout.BorderPane();
        root.setStyle("-fx-background-color: " + AppTheme.surface() + ";");

        // TOP: Modern gradient header
        root.setTop(createHeader());

        // CENTER: Scrollable content area
        ScrollPane scrollPane = new ScrollPane();
        scrollPane.setFitToWidth(true);
        scrollPane.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-background: " + AppTheme.surface() + ";");

        VBox content = new VBox(16);
        content.setPadding(new Insets(20));
        content.setStyle("-fx-background-color: " + AppTheme.surface() + ";");

        // Stats cards showing IP count
        HBox statsRow = createStatsRow();

        // Group mode toggle
        HBox groupModeRow = createGroupModeToggle();

        // DNS Provider Section
        VBox providerSection = createProviderSection();
        singleProviderSectionRef = providerSection;

        // Domain Section (for DeSec)
        domainSection = createDomainSection();

        // Hostname Pattern Section
        VBox patternSection = createPatternSection();

        // Wrap single-config sections in a container for easy show/hide
        singleModeContainer = new VBox(0);
        singleModeContainer.getChildren().addAll(
                providerSection,
                domainSection,
                createSectionSeparator(),
                patternSection
        );

        // Groups container (hidden by default)
        groupsContainer = new VBox(12);
        groupsContainer.setVisible(false);
        groupsContainer.setManaged(false);

        // Options Section
        VBox optionsSection = createOptionsSection();

        // Preview Section
        VBox previewSection = createPreviewSection();

        content.getChildren().addAll(
                statsRow,
                createSectionSeparator(),
                groupModeRow,
                singleModeContainer,
                groupsContainer,
                createSectionSeparator(),
                optionsSection,
                createSectionSeparator(),
                previewSection
        );

        scrollPane.setContent(content);
        root.setCenter(scrollPane);

        // BOTTOM: Action section — PINNED, always visible via BorderPane.setBottom()
        VBox actionSection = createActionSection();
        actionSection.setPadding(new Insets(12, 20, 12, 20));
        actionSection.setStyle("-fx-background-color: " + AppTheme.bgSecondary() + "; -fx-border-color: " +
                AppTheme.border() + "; -fx-border-width: 1 0 0 0;");
        root.setBottom(actionSection);

        dialogPane.setContent(root);
        dialogPane.setStyle("-fx-padding: 0;");
    }

    private VBox createHeader() {
        VBox header = new VBox(4);
        header.setPadding(new Insets(20, 24, 16, 24));
        header.setStyle("-fx-background-color: " + AppTheme.bgSecondary() + "; -fx-border-color: " + AppTheme.border() + "; -fx-border-width: 0 0 1 0; -fx-background-radius: 12 12 0 0;");

        HBox titleRow = new HBox(12);
        titleRow.setAlignment(Pos.CENTER_LEFT);

        FontIcon icon = new FontIcon(FontAwesomeSolid.NETWORK_WIRED);
        icon.setIconSize(28);
        icon.setIconColor(Color.web(AppTheme.PRIMARY));

        VBox titleBox = new VBox(2);
        Label titleLabel = new Label("Configure Reverse DNS (PTR)");
        titleLabel.setStyle("-fx-text-fill: " + AppTheme.textPrimary() + "; -fx-font-size: " + (int)AppTheme.FONT_XL + "px; -fx-font-weight: 600;");

        Label subtitleLabel = new Label(selectedIps.size() + " Elastic IP(s) selected");
        subtitleLabel.setStyle("-fx-text-fill: " + AppTheme.textSecondary() + "; -fx-font-size: " + (int)AppTheme.FONT_MD + "px;");

        titleBox.getChildren().addAll(titleLabel, subtitleLabel);
        titleRow.getChildren().addAll(icon, titleBox);

        header.getChildren().add(titleRow);
        return header;
    }

    private HBox createStatsRow() {
        HBox row = new HBox(16);
        row.setAlignment(Pos.CENTER_LEFT);

        // Count IPs with/without PTR
        long withPtr = selectedIps.stream()
                .filter(ip -> ip.getReverseDnsRecord() != null && !ip.getReverseDnsRecord().isEmpty())
                .count();
        long withoutPtr = selectedIps.size() - withPtr;

        row.getChildren().addAll(
                createStatCard("Total IPs", selectedIps.size(), COLOR_PRIMARY, FontAwesomeSolid.GLOBE),
                createStatCard("With PTR", withPtr, COLOR_SUCCESS, FontAwesomeSolid.CHECK_CIRCLE),
                createStatCard("Without PTR", withoutPtr, withoutPtr > 0 ? COLOR_WARNING : COLOR_SUCCESS, FontAwesomeSolid.EXCLAMATION_CIRCLE)
        );

        return row;
    }

    private VBox createStatCard(String label, long count, String color, FontAwesomeSolid iconType) {
        VBox card = new VBox(4);
        card.setAlignment(Pos.CENTER);
        card.setPadding(new Insets(12, 20, 12, 20));
        card.setStyle("-fx-background-color: " + COLOR_BG_LIGHT + "; -fx-background-radius: 8; " +
                "-fx-border-color: " + COLOR_BORDER + "; -fx-border-radius: 8;");

        FontIcon icon = new FontIcon(iconType);
        icon.setIconSize(20);
        icon.setIconColor(Color.web(color));

        Label countLabel = new Label(String.valueOf(count));
        countLabel.setStyle("-fx-font-size: " + (int)AppTheme.FONT_XXXL + "px; -fx-font-weight: bold; -fx-text-fill: " + color + ";");

        Label textLabel = new Label(label);
        textLabel.setStyle("-fx-font-size: " + (int)AppTheme.FONT_XS + "px; -fx-text-fill: " + COLOR_TEXT_MUTED + ";");

        card.getChildren().addAll(icon, countLabel, textLabel);

        // Hover effect
        card.setOnMouseEntered(e -> card.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-background-radius: 8; " +
                "-fx-border-color: " + color + "; -fx-border-radius: 8; -fx-effect: dropshadow(gaussian, rgba(0,0,0,0.15), 8, 0, 0, 2);"));
        card.setOnMouseExited(e -> card.setStyle("-fx-background-color: " + COLOR_BG_LIGHT + "; -fx-background-radius: 8; " +
                "-fx-border-color: " + COLOR_BORDER + "; -fx-border-radius: 8;"));

        return card;
    }

    private HBox createGroupModeToggle() {
        HBox row = new HBox(12);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(4, 0, 4, 0));

        groupModeCheck = new CheckBox("Use Groups");
        groupModeCheck.setStyle("-fx-font-size: " + (int)AppTheme.FONT_MD + "px; -fx-font-weight: 600; -fx-text-fill: " + AppTheme.textPrimary() + ";");
        groupModeCheck.setSelected(false);

        Label groupModeDesc = new Label("Create groups with different DNS configs — assign instances to each group");
        groupModeDesc.setStyle("-fx-font-size: " + (int)AppTheme.FONT_XS + "px; -fx-text-fill: " + COLOR_TEXT_MUTED + ";");

        groupModeCheck.selectedProperty().addListener((obs, old, val) -> {
            singleModeContainer.setVisible(!val);
            singleModeContainer.setManaged(!val);
            groupsContainer.setVisible(val);
            groupsContainer.setManaged(val);

            if (val) {
                // Show empty groups container; add one starter group if none exist
                if (ptrGroupPanels.isEmpty()) {
                    addPtrGroup();
                } else {
                    rebuildGroupsContainer();
                }
            } else {
                ptrGroupPanels.clear();
                groupsContainer.getChildren().clear();
            }

            updatePreview();
            validateForm();
        });

        row.getChildren().addAll(groupModeCheck, groupModeDesc);
        return row;
    }

    private void addPtrGroup() {
        String groupName = "PTR Group " + (ptrGroupPanels.size() + 1);
        PtrGroupPanel panel = new PtrGroupPanel(groupName, selectedIps);
        panel.setOnRemove(() -> {
            ptrGroupPanels.remove(panel);
            rebuildGroupsContainer();
            validateForm();
        });
        panel.setOnChange(() -> {
            updatePreview();
            validateForm();
        });
        ptrGroupPanels.add(panel);
        rebuildGroupsContainer();
    }

    private void createGroupsByInstance() {
        // Smart auto-group by instance name pattern
        Map<String, List<IpAllocation>> detectedGroups = GroupingUtils.groupIpsByInstanceName(selectedIps);
        String summary = GroupingUtils.generateGroupSummary(detectedGroups);

        boolean confirmed = DialogUtils.showConfirmation(
                "Smart Auto-Group",
                "Auto-group by instance name pattern",
                summary + "\n\nThis will replace existing groups. Continue?"
        );
        if (!confirmed) return;

        ptrGroupPanels.clear();

        for (Map.Entry<String, List<IpAllocation>> entry : detectedGroups.entrySet()) {
            String groupName = entry.getKey();
            List<IpAllocation> groupIps = entry.getValue();

            PtrGroupPanel panel = new PtrGroupPanel(groupName, selectedIps);
            panel.setOnRemove(() -> {
                ptrGroupPanels.remove(panel);
                rebuildGroupsContainer();
                validateForm();
            });
            panel.setOnChange(() -> {
                updatePreview();
                validateForm();
            });
            // Add instance IDs for all IPs in this group
            Set<String> instanceIds = new LinkedHashSet<>();
            for (IpAllocation ip : groupIps) {
                String instId = (ip.getInstanceId() != null && !ip.getInstanceId().isBlank()) ? ip.getInstanceId() : "unattached";
                instanceIds.add(instId);
            }
            for (String instId : instanceIds) {
                panel.addInstanceId(instId);
            }
            ptrGroupPanels.add(panel);
        }

        rebuildGroupsContainer();
    }

    private void rebuildGroupsContainer() {
        groupsContainer.getChildren().clear();

        Label groupsHeader = createSectionTitle("RDNS Groups", FontAwesomeSolid.LAYER_GROUP);

        // Save configuration button
        Button saveConfigBtn = new Button("Save");
        FontIcon saveIcon = new FontIcon(FontAwesomeSolid.SAVE);
        saveIcon.setIconSize(11);
        saveIcon.setIconColor(Color.WHITE);
        saveConfigBtn.setGraphic(saveIcon);
        saveConfigBtn.setStyle("-fx-background-color: " + AppTheme.PRIMARY + "; -fx-text-fill: white; " +
                "-fx-font-size: " + (int)AppTheme.FONT_XS + "px; -fx-padding: 4 10; -fx-background-radius: 4;");
        saveConfigBtn.setOnAction(e -> {
            savePtrGroups();
            statusLabel.setText("Group configuration saved");
            statusLabel.setStyle("-fx-font-size: " + (int)AppTheme.FONT_SM + "px; -fx-text-fill: " + COLOR_SUCCESS + ";");
            statusLabel.setVisible(true);
        });

        // Load configuration button
        Button loadConfigBtn = new Button("Load");
        FontIcon loadIcon = new FontIcon(FontAwesomeSolid.FOLDER_OPEN);
        loadIcon.setIconSize(11);
        loadIcon.setIconColor(Color.WHITE);
        loadConfigBtn.setGraphic(loadIcon);
        loadConfigBtn.setStyle("-fx-background-color: " + AppTheme.INFO + "; -fx-text-fill: white; " +
                "-fx-font-size: " + (int)AppTheme.FONT_XS + "px; -fx-padding: 4 10; -fx-background-radius: 4;");
        loadConfigBtn.setOnAction(e -> {
            List<SaveablePtrGroupConfig> saved = loadSavedPtrGroups();
            if (saved.isEmpty()) {
                statusLabel.setText("No saved configuration found");
                statusLabel.setStyle("-fx-font-size: " + (int)AppTheme.FONT_SM + "px; -fx-text-fill: " + COLOR_WARNING + ";");
                statusLabel.setVisible(true);
                return;
            }
            restoreSavedPtrGroups();
            statusLabel.setText("Loaded " + saved.size() + " group(s) from saved configuration");
            statusLabel.setStyle("-fx-font-size: " + (int)AppTheme.FONT_SM + "px; -fx-text-fill: " + COLOR_SUCCESS + ";");
            statusLabel.setVisible(true);
        });

        // Auto-group by instance button
        Button autoGroupBtn = new Button("Auto-group");
        FontIcon magicIcon = new FontIcon(FontAwesomeSolid.MAGIC);
        magicIcon.setIconSize(11);
        magicIcon.setIconColor(Color.WHITE);
        autoGroupBtn.setGraphic(magicIcon);
        autoGroupBtn.setStyle("-fx-background-color: " + COLOR_WARNING + "; -fx-text-fill: white; " +
                "-fx-font-size: " + (int)AppTheme.FONT_XS + "px; -fx-padding: 4 10; -fx-background-radius: 4;");
        autoGroupBtn.setTooltip(new Tooltip("Auto-create one group per instance"));
        autoGroupBtn.setOnAction(e -> createGroupsByInstance());

        Button addGroupBtn = new Button("Add Group");
        FontIcon plusIcon = new FontIcon(FontAwesomeSolid.PLUS);
        plusIcon.setIconSize(12);
        plusIcon.setIconColor(Color.WHITE);
        addGroupBtn.setGraphic(plusIcon);
        addGroupBtn.setStyle("-fx-background-color: " + COLOR_SUCCESS + "; -fx-text-fill: white; " +
                "-fx-font-weight: bold; -fx-padding: 6 14; -fx-background-radius: 4;");
        addGroupBtn.setOnAction(e -> addPtrGroup());

        HBox headerRow = new HBox(8);
        headerRow.setAlignment(Pos.CENTER_LEFT);
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Button regenNamesBtn = new Button("Regenerate Names");
        FontIcon regenIcon = new FontIcon(FontAwesomeSolid.SYNC_ALT);
        regenIcon.setIconSize(11);
        regenIcon.setIconColor(Color.WHITE);
        regenNamesBtn.setGraphic(regenIcon);
        regenNamesBtn.setStyle("-fx-background-color: " + AppTheme.PRIMARY + "; -fx-text-fill: white; " +
                "-fx-font-size: " + (int)AppTheme.FONT_XS + "px; -fx-padding: 4 10; -fx-background-radius: 4;");
        regenNamesBtn.setTooltip(new Tooltip("Generate fresh random names for ALL group patterns"));
        regenNamesBtn.setOnAction(e -> {
            int count = 0;
            for (PtrGroupPanel panel : ptrGroupPanels) {
                String current = panel.getPattern();
                String fresh = com.agency.mtacontrol.util.RandomNameGenerator.getInstance().generate("PTR");
                if (current != null && current.contains("{ip_last}")) {
                    panel.patternField.setText(fresh + "-{ip_last}");
                } else if (current != null && current.contains("{index}")) {
                    panel.patternField.setText(fresh + "-{index}");
                } else {
                    panel.patternField.setText(fresh);
                }
                count++;
            }
            if (count > 0) ToastNotification.success("Regenerated " + count + " PTR pattern(s)");
            else ToastNotification.warning("No groups to regenerate");
            updatePreview();
        });

        headerRow.getChildren().addAll(groupsHeader, spacer, saveConfigBtn, loadConfigBtn, autoGroupBtn, regenNamesBtn, addGroupBtn);

        groupsContainer.getChildren().add(headerRow);
        for (PtrGroupPanel p : ptrGroupPanels) {
            groupsContainer.getChildren().add(p);
        }
    }

    private Separator createSectionSeparator() {
        Separator sep = new Separator();
        sep.setStyle("-fx-background-color: " + COLOR_BORDER + ";");
        return sep;
    }

    private VBox createProviderSection() {
        VBox section = new VBox(12);

        Label sectionTitle = createSectionTitle("DNS Provider", FontAwesomeSolid.SERVER);

        GridPane grid = new GridPane();
        grid.setHgap(16);
        grid.setVgap(12);
        grid.setStyle("-fx-padding: 0 0 0 8;");

        // DNS Provider
        Label providerLabel = createFieldLabel("Provider:");
        providerCombo = new ComboBox<>();
        providerCombo.getItems().addAll("DeSec", "Cloudflare", "Namecheap", "GoDaddy");
        providerCombo.setValue("DeSec");
        providerCombo.setPrefWidth(250);
        styleComboBox(providerCombo);

        // Account
        Label accountLabel = createFieldLabel("Account:");
        accountCombo = new ComboBox<>();
        accountCombo.setPromptText("Select an account...");
        accountCombo.setPrefWidth(250);
        accountCombo.setMaxWidth(Double.MAX_VALUE);
        styleComboBox(accountCombo);
        GridPane.setHgrow(accountCombo, Priority.ALWAYS);

        grid.add(providerLabel, 0, 0);
        grid.add(providerCombo, 1, 0);
        grid.add(accountLabel, 0, 1);
        grid.add(accountCombo, 1, 1);

        section.getChildren().addAll(sectionTitle, grid);
        return section;
    }

    private VBox createDomainSection() {
        VBox section = new VBox(12);

        Label sectionTitle = createSectionTitle("Domain Configuration", FontAwesomeSolid.GLOBE_AMERICAS);

        // Domain type toggle
        HBox domainTypeBox = new HBox(16);
        domainTypeBox.setAlignment(Pos.CENTER_LEFT);
        domainTypeBox.setPadding(new Insets(0, 0, 0, 8));

        domainToggle = new ToggleGroup();
        useExistingRb = new RadioButton("Use existing domain");
        useExistingRb.setToggleGroup(domainToggle);
        useExistingRb.setSelected(true);
        styleRadioButton(useExistingRb);

        createNewRb = new RadioButton("Create new domain");
        createNewRb.setToggleGroup(domainToggle);
        styleRadioButton(createNewRb);

        singleManualDomainRb = new RadioButton("Manual domain");
        singleManualDomainRb.setToggleGroup(domainToggle);
        styleRadioButton(singleManualDomainRb);

        domainTypeBox.getChildren().addAll(useExistingRb, createNewRb, singleManualDomainRb);

        // Existing domain combo
        HBox existingBox = new HBox(12);
        existingBox.setAlignment(Pos.CENTER_LEFT);
        existingBox.setPadding(new Insets(0, 0, 0, 8));

        Label existingLabel = createFieldLabel("Existing Domain:");
        existingLabel.setMinWidth(120);
        existingDomainCombo = new ComboBox<>();
        existingDomainCombo.setPromptText("Select a domain...");
        existingDomainCombo.setPrefWidth(300);
        existingDomainCombo.setMaxWidth(Double.MAX_VALUE);
        styleComboBox(existingDomainCombo);
        HBox.setHgrow(existingDomainCombo, Priority.ALWAYS);

        existingBox.getChildren().addAll(existingLabel, existingDomainCombo);

        // New domain field
        HBox newBox = new HBox(12);
        newBox.setAlignment(Pos.CENTER_LEFT);
        newBox.setPadding(new Insets(0, 0, 0, 8));

        Label newLabel = createFieldLabel("New Domain:");
        newLabel.setMinWidth(120);
        newDomainField = new TextField();
        newDomainField.setPromptText("{random} or mymail (will be .dedyn.io)");
        newDomainField.setPrefWidth(250);
        com.agency.mtacontrol.util.DnsShortcodeProcessor.attach(newDomainField, "DOMAIN");
        newDomainField.setDisable(true);
        styleTextField(newDomainField);

        // Random domain button
        Button randomDomainBtn = new Button("Random");
        FontIcon randomDomainIcon = new FontIcon(FontAwesomeSolid.DICE);
        randomDomainIcon.setIconSize(11);
        randomDomainIcon.setIconColor(Color.WHITE);
        randomDomainBtn.setGraphic(randomDomainIcon);
        randomDomainBtn.setStyle("-fx-background-color: " + COLOR_SUCCESS + "; -fx-text-fill: white; " +
                "-fx-font-size: " + (int)AppTheme.FONT_XXS + "px; -fx-font-weight: 600; -fx-padding: 5 10; " +
                "-fx-background-radius: 4; -fx-cursor: hand;");
        randomDomainBtn.setDisable(true);
        randomDomainBtn.setOnAction(e -> com.agency.mtacontrol.util.DnsShortcodeProcessor.generateIntoField(newDomainField, "DOMAIN"));

        // Enable/disable random button with the field
        newDomainField.disabledProperty().addListener((obs, wasDisabled, isDisabled) -> {
            randomDomainBtn.setDisable(isDisabled);
        });

        newBox.getChildren().addAll(newLabel, newDomainField, randomDomainBtn);

        // Warning label
        domainWarningLabel = new Label("Note: Free DeSec accounts allow only 1 domain. Creating a new domain will delete the existing one.");
        domainWarningLabel.setStyle("-fx-font-size: " + (int)AppTheme.FONT_XS + "px; -fx-text-fill: " + COLOR_ERROR + "; -fx-padding: 4 0 0 8;");
        domainWarningLabel.setWrapText(true);
        domainWarningLabel.setVisible(false);
        domainWarningLabel.setManaged(false);

        // Wrap provider-dependent items in a container that hides when manual
        singleProviderContainer = new VBox(12);
        singleProviderContainer.getChildren().addAll(existingBox, newBox, domainWarningLabel);

        // Manual domain field
        HBox manualBox = new HBox(12);
        manualBox.setAlignment(Pos.CENTER_LEFT);
        manualBox.setPadding(new Insets(0, 0, 0, 8));

        Label manualLabel = createFieldLabel("Domain:");
        manualLabel.setMinWidth(120);
        singleManualDomainField = new TextField();
        singleManualDomainField.setPromptText("mail.example.com");
        singleManualDomainField.setPrefWidth(250);
        singleManualDomainField.setDisable(true);
        styleTextField(singleManualDomainField);

        Button randomManualDomainBtn = new Button("Random");
        FontIcon randomManualIcon = new FontIcon(FontAwesomeSolid.DICE);
        randomManualIcon.setIconSize(11);
        randomManualIcon.setIconColor(Color.WHITE);
        randomManualDomainBtn.setGraphic(randomManualIcon);
        randomManualDomainBtn.setStyle("-fx-background-color: " + COLOR_SUCCESS + "; -fx-text-fill: white; " +
                "-fx-font-size: " + (int)AppTheme.FONT_XXS + "px; -fx-font-weight: 600; -fx-padding: 5 10; " +
                "-fx-background-radius: 4; -fx-cursor: hand;");
        randomManualDomainBtn.setDisable(true);
        randomManualDomainBtn.setTooltip(new Tooltip("Generate random domain name"));
        randomManualDomainBtn.setOnAction(e -> singleManualDomainField.setText(
                com.agency.mtacontrol.util.RandomNameGenerator.getInstance().generateFullDomain()));
        singleManualDomainField.disabledProperty().addListener((obs, wasDisabled, isDisabled) -> randomManualDomainBtn.setDisable(isDisabled));

        Label manualHint = new Label("(DNS managed externally — A records skipped)");
        manualHint.setStyle("-fx-font-size: " + (int)AppTheme.FONT_XXS + "px; -fx-text-fill: " + COLOR_TEXT_MUTED + ";");

        manualBox.getChildren().addAll(manualLabel, singleManualDomainField, randomManualDomainBtn, manualHint);
        manualBox.setVisible(false);
        manualBox.setManaged(false);

        // Wildcard checkbox
        singleWildcardCheck = new CheckBox("Use wildcard A record (*.domain)");
        singleWildcardCheck.setStyle("-fx-font-size: " + (int)AppTheme.FONT_XS + "px; -fx-padding: 4 0 0 8; -fx-text-fill: " + AppTheme.textPrimary() + ";");
        singleWildcardCheck.setSelected(false);
        singleWildcardCheck.setTooltip(new Tooltip("Batch all IPs into a single wildcard record"));

        // Toggle visibility: hide provider + existing/new sections when manual
        singleManualDomainRb.selectedProperty().addListener((obs, old, val) -> {
            singleProviderContainer.setVisible(!val);
            singleProviderContainer.setManaged(!val);
            singleWildcardCheck.setVisible(!val);
            singleWildcardCheck.setManaged(!val);
            manualBox.setVisible(val);
            manualBox.setManaged(val);
            singleManualDomainField.setDisable(!val);
            // Also hide the provider combo section
            if (singleProviderSectionRef != null) {
                singleProviderSectionRef.setVisible(!val);
                singleProviderSectionRef.setManaged(!val);
            }
            updatePreview();
            validateForm();
        });

        section.getChildren().addAll(sectionTitle, domainTypeBox, singleProviderContainer, manualBox, singleWildcardCheck);
        return section;
    }

    private VBox createPatternSection() {
        VBox section = new VBox(12);

        Label sectionTitle = createSectionTitle("Hostname Pattern", FontAwesomeSolid.EDIT);

        GridPane grid = new GridPane();
        grid.setHgap(16);
        grid.setVgap(12);
        grid.setStyle("-fx-padding: 0 0 0 8;");

        // Pattern field with random button
        Label patternLabel = createFieldLabel("Pattern:");
        HBox patternBox = new HBox(8);
        patternBox.setAlignment(Pos.CENTER_LEFT);

        String autoPattern = com.agency.mtacontrol.util.RandomNameGenerator.getInstance().generate("PTR") + "-{ip_last}";
        patternField = new TextField(autoPattern);
        patternField.setPromptText("{random}-{ip_last} or mail-{index}");
        com.agency.mtacontrol.util.DnsShortcodeProcessor.attach(patternField, "PTR");
        patternField.setPrefWidth(250);
        styleTextField(patternField);

        // Random pattern template dropdown
        MenuButton randomBtn = createRandomPatternMenuButton(patternField);

        patternBox.getChildren().addAll(patternField, randomBtn);

        grid.add(patternLabel, 0, 0);
        grid.add(patternBox, 1, 0);

        // Pattern help
        VBox helpBox = new VBox(4);
        helpBox.setPadding(new Insets(8, 0, 0, 8));
        helpBox.setStyle("-fx-background-color: #e8f4fd; -fx-background-radius: 6; -fx-padding: 12;");

        Label helpTitle = new Label("Available Patterns:");
        helpTitle.setStyle("-fx-font-weight: bold; -fx-text-fill: " + COLOR_PRIMARY + "; -fx-font-size: " + (int)AppTheme.FONT_SM + "px;");

        Label helpText = new Label(
                "  {ip} = Full IP with dashes (1-2-3-4)\n" +
                "  {ip_last} = Last octet (e.g., 147)\n" +
                "  {index} = Sequence number (1, 2, 3...)\n" +
                "  {random} = Random word (click Random button)"
        );
        helpText.setStyle("-fx-font-size: " + (int)AppTheme.FONT_XS + "px; -fx-text-fill: " + COLOR_TEXT_MUTED + "; -fx-font-family: monospace;");

        helpBox.getChildren().addAll(helpTitle, helpText);

        section.getChildren().addAll(sectionTitle, grid, helpBox);
        return section;
    }

    /**
     * Generate a random subdomain pattern using RandomNameGenerator.
     */
    private String generateRandomWord() {
        return com.agency.mtacontrol.util.RandomNameGenerator.getInstance().generate("PTR");
    }

    /**
     * Creates a MenuButton dropdown with random pattern templates for hostname generation.
     */
    private MenuButton createRandomPatternMenuButton(TextField targetField) {
        FontIcon diceIcon = new FontIcon(FontAwesomeSolid.DICE);
        diceIcon.setIconSize(12);
        diceIcon.setIconColor(Color.WHITE);
        MenuButton menuBtn = new MenuButton("Random", diceIcon);
        menuBtn.setStyle("-fx-background-color: " + COLOR_SUCCESS + "; -fx-text-fill: white; " +
                "-fx-font-size: " + (int)AppTheme.FONT_XS + "px; -fx-font-weight: 600; -fx-padding: 4 10; " +
                "-fx-background-radius: 4; -fx-cursor: hand;");

        final String[] lastTemplate = {"{random}-{ip_last}"};

        String[][] templates = {
                {"{random}-{ip_last}", "random + IP last octet"},
                {"mail-{random}", "mail- prefix + random"},
                {"{random}-{index}", "random + sequential index"},
                {"{random}", "random word only"},
                {"mail-{ip_last}", "mail- + IP last octet"},
                {"srv-{index}", "srv- + sequential index"},
                {"out-{random}", "out- prefix + random"},
                {"smtp-{random}", "smtp- prefix + random"},
                {"{random}-mx", "random + -mx suffix"},
                {"mx{index}-{random}", "mx + index + random"},
                {"{random}{ip_last}", "random + IP (no separator)"},
                {"relay-{random}", "relay- prefix + random"}
        };

        for (String[] tmpl : templates) {
            MenuItem item = new MenuItem(tmpl[0] + "  —  " + tmpl[1]);
            final String pattern = tmpl[0];
            item.setOnAction(e -> {
                lastTemplate[0] = pattern;
                String word = generateRandomWord();
                targetField.setText(pattern.replace("{random}", word));
            });
            menuBtn.getItems().add(item);
        }

        menuBtn.getItems().add(new SeparatorMenuItem());

        MenuItem regenerate = new MenuItem("Regenerate");
        FontIcon refreshIcon = new FontIcon(FontAwesomeSolid.SYNC_ALT);
        refreshIcon.setIconSize(12);
        regenerate.setGraphic(refreshIcon);
        regenerate.setOnAction(e -> {
            String word = generateRandomWord();
            targetField.setText(lastTemplate[0].replace("{random}", word));
        });
        menuBtn.getItems().add(regenerate);

        return menuBtn;
    }

    private VBox createOptionsSection() {
        VBox section = new VBox(12);

        Label sectionTitle = createSectionTitle("Options", FontAwesomeSolid.COGS);

        GridPane grid = new GridPane();
        grid.setHgap(16);
        grid.setVgap(12);
        grid.setStyle("-fx-padding: 0 0 0 8;");

        // IPs to add to DNS
        Label ipCountLabel = createFieldLabel("IPs to add to DNS:");
        HBox ipCountBox = new HBox(8);
        ipCountBox.setAlignment(Pos.CENTER_LEFT);
        ipCountSpinner = new Spinner<>(1, selectedIps.size(), Math.min(3, selectedIps.size()));
        ipCountSpinner.setPrefWidth(80);
        ipCountSpinner.setEditable(true);
        styleSpinner(ipCountSpinner);
        Label ipCountUnit = new Label("IP(s)");
        ipCountUnit.setStyle("-fx-text-fill: " + COLOR_TEXT_MUTED + ";");
        ipCountBox.getChildren().addAll(ipCountSpinner, ipCountUnit);

        // DNS Propagation - no max limit, users can set any duration
        Label propagationLabel = createFieldLabel("DNS Propagation:");
        HBox propagationBox = new HBox(8);
        propagationBox.setAlignment(Pos.CENTER_LEFT);
        propagationSpinner = new Spinner<>(0, Integer.MAX_VALUE, 130, 10);
        propagationSpinner.setPrefWidth(100);
        propagationSpinner.setEditable(true);
        styleSpinner(propagationSpinner);
        Label propagationUnit = new Label("seconds");
        propagationUnit.setStyle("-fx-text-fill: " + COLOR_TEXT_MUTED + ";");
        propagationBox.getChildren().addAll(propagationSpinner, propagationUnit);

        // Help text for propagation
        Label propagationHelp = new Label("(AWS requires A record to propagate before setting PTR)");
        propagationHelp.setStyle("-fx-font-size: " + (int)AppTheme.FONT_XXS + "px; -fx-text-fill: " + COLOR_TEXT_MUTED + ";");

        grid.add(ipCountLabel, 0, 0);
        grid.add(ipCountBox, 1, 0);
        grid.add(propagationLabel, 0, 1);
        grid.add(propagationBox, 1, 1);
        grid.add(propagationHelp, 1, 2);

        section.getChildren().addAll(sectionTitle, grid);
        return section;
    }

    private VBox createPreviewSection() {
        VBox section = new VBox(12);

        Label sectionTitle = createSectionTitle("Preview", FontAwesomeSolid.EYE);

        previewTable = new TableView<>();
        previewTable.setPrefHeight(150);
        previewTable.setMinHeight(120);
        previewTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        previewTable.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-border-color: " + COLOR_BORDER + "; -fx-border-radius: 4;");

        TableColumn<PtrPreviewRow, String> ipCol = new TableColumn<>("IP Address");
        ipCol.setCellValueFactory(data -> new SimpleStringProperty(data.getValue().ip));
        ipCol.setMinWidth(130);
        ipCol.setPrefWidth(150);

        TableColumn<PtrPreviewRow, String> hostnameCol = new TableColumn<>("Hostname (PTR)");
        hostnameCol.setCellValueFactory(data -> new SimpleStringProperty(data.getValue().hostname));
        hostnameCol.setMinWidth(250);

        previewTable.getColumns().addAll(ipCol, hostnameCol);

        section.getChildren().addAll(sectionTitle, previewTable);
        return section;
    }

    private VBox createActionSection() {
        VBox section = new VBox(12);

        HBox actionRow = new HBox(12);
        actionRow.setAlignment(Pos.CENTER_LEFT);

        // Main execute button - runs with progress dialog
        executeButton = new Button("Set PTR Records");
        FontIcon executeIcon = new FontIcon(FontAwesomeSolid.PLAY);
        executeIcon.setIconSize(14);
        executeIcon.setIconColor(Color.WHITE);
        executeButton.setGraphic(executeIcon);
        executeButton.setStyle("-fx-background-color: " + COLOR_PRIMARY + "; -fx-text-fill: white; " +
                "-fx-font-size: " + (int)AppTheme.FONT_BASE + "px; -fx-font-weight: bold; -fx-padding: 12 24; -fx-background-radius: 6; -fx-cursor: hand;");
        executeButton.setOnMouseEntered(e -> executeButton.setStyle("-fx-background-color: #005a91; -fx-text-fill: white; " +
                "-fx-font-size: " + (int)AppTheme.FONT_BASE + "px; -fx-font-weight: bold; -fx-padding: 12 24; -fx-background-radius: 6; -fx-cursor: hand;"));
        executeButton.setOnMouseExited(e -> executeButton.setStyle("-fx-background-color: " + COLOR_PRIMARY + "; -fx-text-fill: white; " +
                "-fx-font-size: " + (int)AppTheme.FONT_BASE + "px; -fx-font-weight: bold; -fx-padding: 12 24; -fx-background-radius: 6; -fx-cursor: hand;"));
        executeButton.setOnAction(e -> executePtrSetupForeground());
        executeButton.setDisable(true);

        statusLabel = new Label();
        statusLabel.setStyle("-fx-font-size: " + (int)AppTheme.FONT_SM + "px;");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        // Regenerate All Names button — refreshes ALL pattern fields (single + groups)
        Button regenAllBtn = new Button("Regenerate All Names");
        FontIcon regenAllIcon = new FontIcon(FontAwesomeSolid.SYNC_ALT);
        regenAllIcon.setIconSize(12);
        regenAllIcon.setIconColor(Color.WHITE);
        regenAllBtn.setGraphic(regenAllIcon);
        regenAllBtn.setStyle("-fx-background-color: " + AppTheme.ACCENT + "; -fx-text-fill: white; " +
                "-fx-font-size: " + (int)AppTheme.FONT_SM + "px; -fx-font-weight: bold; -fx-padding: 10 18; -fx-background-radius: 6; -fx-cursor: hand;");
        regenAllBtn.setTooltip(new Tooltip("Generate fresh unique names for ALL hostname patterns"));
        regenAllBtn.setOnAction(e -> regenerateAllPtrNames());

        actionRow.getChildren().addAll(regenAllBtn, executeButton, spacer, statusLabel);

        section.getChildren().add(actionRow);
        return section;
    }

    /**
     * Regenerate ALL pattern names across single-mode and all group panels.
     */
    private void regenerateAllPtrNames() {
        int count = 0;
        var gen = com.agency.mtacontrol.util.RandomNameGenerator.getInstance();

        // Single-mode pattern field
        if (patternField != null && patternField.isVisible()) {
            String current = patternField.getText();
            String fresh = gen.generate("PTR");
            if (current != null && current.contains("{ip_last}")) {
                patternField.setText(fresh + "-{ip_last}");
            } else if (current != null && current.contains("{index}")) {
                patternField.setText(fresh + "-{index}");
            } else {
                patternField.setText(fresh);
            }
            count++;
        }

        // Group panels
        for (PtrGroupPanel panel : ptrGroupPanels) {
            String current = panel.getPattern();
            String fresh = gen.generate("PTR:" + panel.getGroupName());
            if (current != null && current.contains("{ip_last}")) {
                panel.patternField.setText(fresh + "-{ip_last}");
            } else if (current != null && current.contains("{index}")) {
                panel.patternField.setText(fresh + "-{index}");
            } else {
                panel.patternField.setText(fresh);
            }
            count++;
        }

        if (count > 0) {
            ToastNotification.success("Regenerated " + count + " PTR pattern(s)");
        }
        updatePreview();
    }

    private Label createSectionTitle(String text, FontAwesomeSolid iconType) {
        HBox titleBox = new HBox(8);
        titleBox.setAlignment(Pos.CENTER_LEFT);

        FontIcon icon = new FontIcon(iconType);
        icon.setIconSize(16);
        icon.setIconColor(Color.web(COLOR_PRIMARY));

        Label label = new Label(text);
        label.setStyle("-fx-font-size: " + (int)AppTheme.FONT_BASE + "px; -fx-font-weight: bold; -fx-text-fill: " + COLOR_BG_DARK + ";");

        titleBox.getChildren().addAll(icon, label);

        VBox wrapper = new VBox(titleBox);
        wrapper.setPadding(new Insets(4, 0, 4, 0));
        return label;
    }

    private Label createFieldLabel(String text) {
        Label label = new Label(text);
        label.setStyle("-fx-font-size: " + (int)AppTheme.FONT_MD + "px; -fx-text-fill: " + COLOR_BG_DARK + ";");
        label.setMinWidth(120);
        return label;
    }

    private void styleComboBox(ComboBox<?> combo) {
        combo.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-border-color: " + COLOR_BORDER + "; " +
                "-fx-border-radius: 4; -fx-background-radius: 4;");
    }

    private void styleTextField(TextField field) {
        field.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-border-color: " + COLOR_BORDER + "; " +
                "-fx-border-radius: 4; -fx-background-radius: 4; -fx-padding: 8;");
    }

    private void styleRadioButton(RadioButton rb) {
        rb.setStyle("-fx-font-size: " + (int)AppTheme.FONT_MD + "px; -fx-text-fill: " + AppTheme.textPrimary() + ";");
    }

    private void styleSpinner(Spinner<?> spinner) {
        spinner.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-border-color: " + COLOR_BORDER + "; " +
                "-fx-border-radius: 4;");
    }

    private void setupBindings() {
        // Provider change — domain section stays visible for all, only "Create new domain" is DeSec-only
        providerCombo.valueProperty().addListener((obs, old, val) -> {
            loadAccounts();
            boolean isDesec = "DeSec".equals(val);
            createNewRb.setVisible(isDesec);
            createNewRb.setManaged(isDesec);
            domainWarningLabel.setVisible(false);
            domainWarningLabel.setManaged(false);
            // If "Create new domain" was selected but provider changed away from DeSec, switch to "Use existing"
            if (!isDesec && createNewRb.isSelected()) {
                useExistingRb.setSelected(true);
            }
        });

        // Account change
        accountCombo.valueProperty().addListener((obs, old, val) -> {
            if (val == null) return;
            loadAccountDomains(val);
            validateForm();
        });

        // Domain type toggle
        useExistingRb.selectedProperty().addListener((obs, old, val) -> {
            existingDomainCombo.setDisable(!val);
            newDomainField.setDisable(val);
            domainWarningLabel.setVisible(!val && !existingDomainCombo.getItems().isEmpty());
            domainWarningLabel.setManaged(!val && !existingDomainCombo.getItems().isEmpty());
            updatePreview();
            validateForm();
        });

        // Domain selection change
        existingDomainCombo.valueProperty().addListener((obs, old, val) -> {
            updatePreview();
            validateForm();
        });

        newDomainField.textProperty().addListener((obs, old, val) -> {
            updatePreview();
            validateForm();
        });

        // Pattern change
        patternField.textProperty().addListener((obs, old, val) -> {
            updatePreview();
            validateForm();
        });

        // Manual domain field change
        singleManualDomainField.textProperty().addListener((obs, old, val) -> {
            updatePreview();
            validateForm();
        });
    }

    private void loadAccounts() {
        accountCombo.getItems().clear();
        existingDomainCombo.getItems().clear();
        selectedCredentials = null;

        String provider = providerCombo.getValue();
        Vault vault = vaultService.getCurrentVault();

        if (vault != null && vault.getVisibleCredentials() != null) {
            for (Credentials cred : vault.getVisibleCredentials()) {
                if ("DeSec".equals(provider) && cred instanceof Credentials.DesecCredentials) {
                    accountCombo.getItems().add(cred.getLabel());
                } else if ("Cloudflare".equals(provider) && cred instanceof Credentials.CloudflareCredentials) {
                    accountCombo.getItems().add(cred.getLabel());
                } else if ("Namecheap".equals(provider) && cred instanceof Credentials.NamecheapCredentials) {
                    accountCombo.getItems().add(cred.getLabel());
                } else if ("GoDaddy".equals(provider) && cred instanceof Credentials.GodaddyCredentials) {
                    accountCombo.getItems().add(cred.getLabel());
                }
            }
        }

        if (accountCombo.getItems().isEmpty()) {
            accountCombo.setPromptText("No " + provider + " accounts configured");
        } else {
            accountCombo.setPromptText("Select an account...");
            if (accountCombo.getItems().size() == 1) {
                accountCombo.getSelectionModel().selectFirst();
            }
        }

        validateForm();
    }

    private void loadAccountDomains(String accountLabel) {
        existingDomainCombo.getItems().clear();
        selectedCredentials = null;

        String provider = providerCombo.getValue();
        Vault vault = vaultService.getCurrentVault();

        if (vault != null && vault.getVisibleCredentials() != null) {
            for (Credentials cred : vault.getVisibleCredentials()) {
                if (accountLabel.equals(cred.getLabel())) {
                    selectedCredentials = cred;
                    loadDomainsForProvider(provider, cred);
                    break;
                }
            }
        }
    }

    private void loadDomainsForProvider(String provider, Credentials cred) {
        existingDomainCombo.setPromptText("Loading domains...");
        CompletableFuture.runAsync(() -> {
            try {
                List<String> domainNames;
                if ("DeSec".equals(provider) && cred instanceof Credentials.DesecCredentials) {
                    Credentials.DesecCredentials dc = (Credentials.DesecCredentials) cred;
                    DesecAccountManager manager = new DesecAccountManager();
                    domainNames = manager.listDomains(dc.getApiToken()).stream()
                            .map(d -> d.name).collect(Collectors.toList());
                } else if ("Cloudflare".equals(provider) && cred instanceof Credentials.CloudflareCredentials) {
                    domainNames = new CloudflareDnsService((Credentials.CloudflareCredentials) cred).listDomains();
                } else if ("Namecheap".equals(provider) && cred instanceof Credentials.NamecheapCredentials) {
                    domainNames = new NamecheapDnsService((Credentials.NamecheapCredentials) cred, "").listDomains();
                } else if ("GoDaddy".equals(provider) && cred instanceof Credentials.GodaddyCredentials) {
                    domainNames = new GodaddyDnsService((Credentials.GodaddyCredentials) cred, "").listDomains();
                } else {
                    domainNames = List.of();
                }
                Platform.runLater(() -> {
                    existingDomainCombo.getItems().clear();
                    existingDomainCombo.getItems().addAll(domainNames);
                    if (!domainNames.isEmpty()) {
                        existingDomainCombo.getSelectionModel().selectFirst();
                        existingDomainCombo.setPromptText("Select domain");
                        boolean isDesec = "DeSec".equals(provider);
                        domainWarningLabel.setVisible(isDesec && createNewRb.isSelected());
                        domainWarningLabel.setManaged(isDesec && createNewRb.isSelected());
                    } else {
                        existingDomainCombo.setPromptText("No domains found");
                        domainWarningLabel.setVisible(false);
                        domainWarningLabel.setManaged(false);
                    }
                    updatePreview();
                    validateForm();
                });
            } catch (Exception e) {
                log.warn("Failed to load domains for {}: {}", provider, e.getMessage());
                Platform.runLater(() -> existingDomainCombo.setPromptText("Failed to load"));
            }
        }, ThreadPoolManager.get().ioPool(), ThreadPoolManager.get().ioPool(), ThreadPoolManager.get().ioPool())
    }


    private void updatePreview() {
        previewTable.getItems().clear();

        if (groupModeCheck.isSelected()) {
            // Group mode: show per-group previews
            for (PtrGroupPanel panel : ptrGroupPanels) {
                String pattern = panel.getPattern();
                String domain = panel.getGroupDomain();

                int index = panel.getStartIndex();
                for (IpAllocation ip : panel.getSelectedIps()) {
                    String hostname;
                    if (pattern.isEmpty() || domain.isEmpty()) {
                        hostname = "(pending DNS configuration)";
                    } else {
                        hostname = generateHostname(ip.getPublicIp(), pattern, domain, index);
                    }
                    previewTable.getItems().add(new PtrPreviewRow(ip.getPublicIp(),
                            "[" + panel.getGroupName() + "] " + hostname));
                    index++;
                }
            }
            return;
        }

        String pattern = patternField.getText().trim();
        String domain = getDomain();

        if (!domain.isEmpty()) {
            selectedDomain = domain;
        }

        int index = 1;
        for (IpAllocation ip : selectedIps) {
            String hostname;
            if (pattern.isEmpty() || domain.isEmpty()) {
                hostname = "(pending DNS configuration)";
            } else {
                hostname = generateHostname(ip.getPublicIp(), pattern, domain, index);
            }
            previewTable.getItems().add(new PtrPreviewRow(ip.getPublicIp(), hostname));
            index++;
        }
    }

    private String getDomain() {
        // Manual domain mode — domain typed directly
        if (singleManualDomainRb.isSelected()) {
            return singleManualDomainField.getText().trim();
        }
        // Provider-based domain
        if (useExistingRb.isSelected() && existingDomainCombo.getValue() != null) {
            return existingDomainCombo.getValue();
        } else if (createNewRb.isSelected() && !newDomainField.getText().trim().isEmpty()) {
            String newDom = newDomainField.getText().trim();
            // .dedyn.io suffix only for DeSec
            if ("DeSec".equals(providerCombo.getValue())) {
                return newDom.endsWith(".dedyn.io") ? newDom : newDom + ".dedyn.io";
            }
            return newDom;
        }
        return "";
    }

    static String generateHostname(String publicIp, String pattern, String domain, int index) {
        String hostname = pattern;
        hostname = hostname.replace("{ip}", publicIp.replace(".", "-"));

        String[] octets = publicIp.split("\\.");
        if (octets.length == 4) {
            hostname = hostname.replace("{ip_last}", octets[3]);
        }
        hostname = hostname.replace("{index}", String.valueOf(index));
        hostname = hostname.replace("{random}", RandomNameGenerator.getInstance().generate("PTR"));

        if (!hostname.contains(".")) {
            hostname = hostname + "." + domain;
        }

        return hostname;
    }

    private void validateForm() {
        if (groupModeCheck.isSelected()) {
            // Group mode validation
            boolean valid = !ptrGroupPanels.isEmpty();
            for (PtrGroupPanel panel : ptrGroupPanels) {
                if (panel.getPattern().isEmpty()) { valid = false; break; }
                if (panel.getGroupDomain().isEmpty()) { valid = false; break; }
                if (panel.getSelectedIps().isEmpty()) { valid = false; break; }
                if (!panel.isManualDomain() && panel.getCredentials() == null) { valid = false; break; }
            }
            executeButton.setDisable(!valid);
            if (valid) {
                statusLabel.setText("");
            } else if (ptrGroupPanels.isEmpty()) {
                statusLabel.setText("Add at least one group");
                statusLabel.setStyle("-fx-text-fill: " + COLOR_WARNING + "; -fx-font-size: " + (int)AppTheme.FONT_SM + "px;");
            } else {
                statusLabel.setText("Complete all group configurations");
                statusLabel.setStyle("-fx-text-fill: " + COLOR_WARNING + "; -fx-font-size: " + (int)AppTheme.FONT_SM + "px;");
            }
            return;
        }

        boolean valid;
        if (singleManualDomainRb.isSelected()) {
            // Manual domain: no credentials needed, just pattern + domain
            valid = !patternField.getText().trim().isEmpty() && !singleManualDomainField.getText().trim().isEmpty();
        } else {
            valid = selectedCredentials != null && !patternField.getText().trim().isEmpty();
            if (useExistingRb.isSelected()) {
                valid = valid && existingDomainCombo.getValue() != null;
            } else if (createNewRb.isSelected()) {
                valid = valid && !newDomainField.getText().trim().isEmpty();
            }
        }

        executeButton.setDisable(!valid);

        if (valid) {
            statusLabel.setText("");
        } else if (selectedCredentials == null) {
            statusLabel.setText("Please select an account");
            statusLabel.setStyle("-fx-text-fill: " + COLOR_WARNING + "; -fx-font-size: " + (int)AppTheme.FONT_SM + "px;");
        } else if (patternField.getText().trim().isEmpty()) {
            statusLabel.setText("Please enter a hostname pattern");
            statusLabel.setStyle("-fx-text-fill: " + COLOR_WARNING + "; -fx-font-size: " + (int)AppTheme.FONT_SM + "px;");
        }
    }

    /**
     * Execute PTR setup with a progress dialog (foreground mode).
     */
    private void executePtrSetupForeground() {
        // Save group config if in group mode
        if (groupModeCheck.isSelected()) {
            savePtrGroups();
        }

        // Build the group configs list
        List<PtrGroupConfig> groups = new ArrayList<>();

        if (groupModeCheck.isSelected()) {
            // Group mode
            for (PtrGroupPanel panel : ptrGroupPanels) {
                PtrGroupConfig config = new PtrGroupConfig();
                config.name = panel.getGroupName();
                config.providerType = panel.getProviderType();
                config.pattern = panel.getPattern();
                config.startIndex = panel.getStartIndex();
                config.ips = panel.getSelectedIps();
                config.createNewDomain = panel.isCreateNewDomain();
                config.newDomainName = panel.getNewDomainName();
                config.dnsDomain = panel.getGroupDomain();
                config.credentials = panel.getCredentials();
                config.useWildcard = panel.isUseWildcard();
                config.manualDomain = panel.isManualDomain();
                config.manualDomainValue = panel.getManualDomainValue();
                groups.add(config);
            }
        } else if (singleManualDomainRb.isSelected()) {
            // Single mode with manual domain
            PtrGroupConfig config = new PtrGroupConfig();
            config.name = "Manual";
            config.providerType = "MANUAL";
            config.pattern = patternField.getText().trim();
            config.startIndex = 1;
            config.ips = new ArrayList<>(selectedIps);
            config.manualDomain = true;
            config.manualDomainValue = singleManualDomainField.getText().trim();
            config.dnsDomain = config.manualDomainValue;
            groups.add(config);
        } else {
            // Single mode with DNS provider
            if (selectedCredentials == null) return;
            PtrGroupConfig config = new PtrGroupConfig();
            config.name = "Default";
            String prov = providerCombo.getValue();
            config.providerType = switch (prov) {
                case "Cloudflare" -> "CLOUDFLARE";
                case "Namecheap" -> "NAMECHEAP";
                case "GoDaddy" -> "GODADDY";
                default -> "DESEC";
            };
            config.pattern = patternField.getText().trim();
            config.startIndex = 1;
            config.ips = new ArrayList<>(selectedIps);
            config.credentials = selectedCredentials;
            config.createNewDomain = createNewRb.isSelected();
            config.newDomainName = newDomainField.getText().trim();
            config.dnsDomain = selectedDomain;
            config.useWildcard = singleWildcardCheck.isSelected();
            groups.add(config);
        }

        if (groups.isEmpty()) return;

        int propDelay;
        try {
            propDelay = Integer.parseInt(propagationSpinner.getEditor().getText().trim());
        } catch (NumberFormatException e) {
            propDelay = propagationSpinner.getValue();
        }

        // Get settings
        Vault vault = vaultService.getCurrentVault();
        Vault.Settings vaultSettings = vault != null ? vault.getSettings() : null;

        Window owner = getOwner();

        // Close this config dialog
        close();

        // Open the execution dialog
        SetPtrExecutionDialog execDialog = new SetPtrExecutionDialog(
                groups, vaultService, awsSessionManager, vaultSettings, propDelay, onComplete);
        execDialog.initOwner(owner);
        execDialog.show();
    }

    /**
     * Simple row class for preview table.
     */
    public static class PtrPreviewRow {
        public final String ip;
        public final String hostname;

        public PtrPreviewRow(String ip, String hostname) {
            this.ip = ip;
            this.hostname = hostname;
        }
    }

    /**
     * Configuration for a PTR group.
     */
    static class PtrGroupConfig {
        String name;
        String providerType = "DESEC"; // DESEC, CLOUDFLARE, NAMECHEAP, GODADDY
        String pattern = "mail-{ip_last}";
        int startIndex = 1;
        boolean createNewDomain = false;
        String newDomainName;
        String dnsDomain;
        Credentials credentials;
        boolean useWildcard = false;
        boolean manualDomain = false;
        String manualDomainValue = "";
        List<IpAllocation> ips = new ArrayList<>();
    }

    /**
     * Serializable PTR group configuration for vault persistence.
     * Uses only primitives and strings (no Credentials or IpAllocation objects).
     */
    public static class SaveablePtrGroupConfig {
        public String name;
        public String providerType = "DESEC";
        public String pattern = "mail-{ip_last}";
        public int startIndex = 1;
        public List<String> instanceIds = new ArrayList<>();
        public String dnsAccount;
        public String dnsDomain;
        public boolean createNewDomain = false;
        public String newDomainName;
        public boolean useWildcard = false;
        public boolean manualDomain = false;
        public String manualDomainValue = "";
    }

    // ── Save/Load Group Configurations ──────────────────────────────

    private List<SaveablePtrGroupConfig> collectPtrGroupConfigs() {
        List<SaveablePtrGroupConfig> configs = new ArrayList<>();
        for (PtrGroupPanel panel : ptrGroupPanels) {
            SaveablePtrGroupConfig config = new SaveablePtrGroupConfig();
            config.name = panel.getGroupName();
            config.providerType = panel.getProviderType();
            config.pattern = panel.getPattern();
            config.startIndex = panel.getStartIndex();
            config.instanceIds = new ArrayList<>(panel.selectedInstanceIds);
            config.dnsAccount = panel.accountCombo.getValue();
            config.dnsDomain = panel.getGroupDomain();
            config.createNewDomain = panel.isCreateNewDomain();
            config.newDomainName = panel.getNewDomainName();
            config.useWildcard = panel.isUseWildcard();
            config.manualDomain = panel.isManualDomain();
            config.manualDomainValue = panel.getManualDomainValue();
            configs.add(config);
        }
        return configs;
    }

    private void savePtrGroups() {
        if (vaultService == null) return;
        Vault vault = vaultService.getCurrentVault();
        if (vault == null) return;

        Vault.Settings settings = vault.getSettings();
        if (settings == null) {
            settings = new Vault.Settings();
            vault.setSettings(settings);
        }

        try {
            List<SaveablePtrGroupConfig> groups = collectPtrGroupConfigs();
            com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
            settings.setSavedPtrGroups(mapper.writeValueAsString(groups));
            vaultService.saveCurrentVault();
            log.info("Saved {} PTR group configurations to vault", groups.size());
        } catch (Exception e) {
            log.warn("Failed to save PTR groups", e);
        }
    }

    private List<SaveablePtrGroupConfig> loadSavedPtrGroups() {
        List<SaveablePtrGroupConfig> groups = new ArrayList<>();
        if (vaultService == null) return groups;
        Vault vault = vaultService.getCurrentVault();
        if (vault == null || vault.getSettings() == null) return groups;

        String json = vault.getSettings().getSavedPtrGroups();
        if (json == null || json.isEmpty()) return groups;

        try {
            com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
            com.fasterxml.jackson.core.type.TypeReference<List<SaveablePtrGroupConfig>> typeRef =
                    new com.fasterxml.jackson.core.type.TypeReference<>() {};
            groups = mapper.readValue(json, typeRef);
        } catch (Exception e) {
            log.warn("Failed to load saved PTR groups", e);
        }
        return groups;
    }

    private void restoreSavedPtrGroups() {
        List<SaveablePtrGroupConfig> savedGroups = loadSavedPtrGroups();
        if (savedGroups.isEmpty()) return;

        ptrGroupPanels.clear();
        for (SaveablePtrGroupConfig config : savedGroups) {
            PtrGroupPanel panel = new PtrGroupPanel(config.name != null ? config.name : "Group", selectedIps);
            panel.setOnRemove(() -> {
                ptrGroupPanels.remove(panel);
                rebuildGroupsContainer();
                validateForm();
            });
            panel.setOnChange(() -> {
                updatePreview();
                validateForm();
            });
            panel.applyConfig(config);
            ptrGroupPanels.add(panel);
        }

        // Activate group mode
        groupModeCheck.setSelected(true);
        rebuildGroupsContainer();
        log.info("Restored {} saved PTR groups from vault", savedGroups.size());
    }

    /**
     * Panel for configuring a PTR group with DNS provider, hostname pattern, and IP selection.
     */
    private class PtrGroupPanel extends VBox {
        private Runnable onRemove;
        private Runnable onChange;
        private TextField groupNameField;
        private TextField patternField;
        private Spinner<Integer> startIndexSpinner;
        private ComboBox<String> providerCombo;
        private ComboBox<String> accountCombo;
        private ToggleGroup domainToggle;
        private RadioButton useExistingRb;
        private RadioButton createNewRb;
        private RadioButton manualDomainRb;
        private ComboBox<String> existingDomainCombo;
        private TextField newDomainField;
        private TextField manualDomainField;
        private CheckBox wildcardCheck;
        private VBox providerSection;
        private VBox createNewDomainSection;
        private ListView<String> instanceListView;
        private javafx.collections.ObservableList<String> selectedInstanceIds;
        private Map<String, List<IpAllocation>> ipsByInstance;
        private Credentials resolvedCredentials;

        public PtrGroupPanel(String groupName, List<IpAllocation> allIps) {
            super(AppTheme.SPACING_MD);
            setPadding(new Insets(AppTheme.SPACING_LG));
            setStyle(String.format("-fx-background-color: %s; -fx-background-radius: %.0f; -fx-border-color: %s; -fx-border-radius: %.0f;",
                    AppTheme.surface(), AppTheme.RADIUS_XL, AppTheme.border(), AppTheme.RADIUS_XL));

            selectedInstanceIds = javafx.collections.FXCollections.observableArrayList();

            // Build instance → IPs mapping from all selected IPs
            ipsByInstance = new LinkedHashMap<>();
            for (IpAllocation ip : allIps) {
                String instId = (ip.getInstanceId() != null && !ip.getInstanceId().isBlank()) ? ip.getInstanceId() : "unattached";
                ipsByInstance.computeIfAbsent(instId, k -> new ArrayList<>()).add(ip);
            }

            // ── HEADER ──────────────────────────────────────────────
            HBox header = new HBox(AppTheme.SPACING_MD);
            header.setAlignment(Pos.CENTER_LEFT);

            Label groupLabel = new Label("Group:");
            groupLabel.setStyle(String.format("-fx-font-size: %.0fpx; -fx-font-weight: %s; -fx-text-fill: %s;",
                    AppTheme.FONT_SM, AppTheme.FONT_WEIGHT_SEMIBOLD, AppTheme.textPrimary()));

            groupNameField = new TextField(groupName);
            groupNameField.setStyle(String.format("-fx-font-size: %.0fpx; -fx-font-weight: %s;",
                    AppTheme.FONT_BASE, AppTheme.FONT_WEIGHT_BOLD));
            groupNameField.setPrefWidth(200);

            Region spacer = new Region();
            HBox.setHgrow(spacer, Priority.ALWAYS);

            Button removeBtn = new Button();
            FontIcon removeIcon = new FontIcon(FontAwesomeSolid.TIMES);
            removeIcon.setIconSize(14);
            removeIcon.setIconColor(Color.web(AppTheme.DANGER));
            removeBtn.setGraphic(removeIcon);
            removeBtn.setStyle("-fx-background-color: transparent; -fx-cursor: hand;");
            removeBtn.setOnAction(e -> { if (onRemove != null) onRemove.run(); });

            header.getChildren().addAll(groupLabel, groupNameField, spacer, removeBtn);

            // ── DNS PROVIDER SECTION ────────────────────────────────
            VBox dnsSection = StyleUtils.createSectionBox("DNS Provider", FontAwesomeSolid.GLOBE);

            // Provider + Account row (hidden when manual domain)
            providerSection = new VBox(AppTheme.SPACING_SM);

            // Provider selection row
            HBox providerRow = new HBox(AppTheme.SPACING_MD);
            providerRow.setAlignment(Pos.CENTER_LEFT);

            Label provLabel = new Label("Provider:");
            provLabel.setMinWidth(100);
            provLabel.setStyle(String.format("-fx-font-size: %.0fpx; -fx-text-fill: %s;",
                    AppTheme.FONT_SM, AppTheme.textPrimary()));

            providerCombo = new ComboBox<>();
            providerCombo.getItems().addAll("DeSec", "Cloudflare", "Namecheap", "GoDaddy");
            providerCombo.setValue("DeSec");
            providerCombo.setPrefWidth(150);
            providerCombo.setStyle(String.format("-fx-font-size: %.0fpx;", AppTheme.FONT_SM));

            providerRow.getChildren().addAll(provLabel, providerCombo);

            HBox accountRow = new HBox(AppTheme.SPACING_MD);
            accountRow.setAlignment(Pos.CENTER_LEFT);

            Label accLabel = new Label("DNS Account:");
            accLabel.setMinWidth(100);
            accLabel.setStyle(String.format("-fx-font-size: %.0fpx; -fx-text-fill: %s;",
                    AppTheme.FONT_SM, AppTheme.textPrimary()));

            accountCombo = new ComboBox<>();
            accountCombo.setPromptText("Select account");
            accountCombo.setPrefWidth(200);
            accountCombo.setStyle(String.format("-fx-font-size: %.0fpx;", AppTheme.FONT_SM));

            // Load accounts for initial provider
            Vault vault = vaultService.getCurrentVault();
            loadGroupAccounts("DeSec", vault);

            // Provider change listener — reload accounts
            providerCombo.valueProperty().addListener((obs, old, val) -> {
                accountCombo.getItems().clear();
                existingDomainCombo.getItems().clear();
                resolvedCredentials = null;
                loadGroupAccounts(val, vault);
                fireChange();
            });

            accountCombo.valueProperty().addListener((obs, old, val) -> {
                resolvedCredentials = null;
                if (val != null && vault != null) {
                    for (Credentials cred : vault.getVisibleCredentials()) {
                        if (val.equals(cred.getLabel())) {
                            resolvedCredentials = cred;
                            loadDomainsForGroup(providerCombo.getValue(), cred);
                            break;
                        }
                    }
                }
                fireChange();
            });

            accountRow.getChildren().addAll(accLabel, accountCombo);
            providerSection.getChildren().addAll(providerRow, accountRow);

            // Separator between provider and domain selection
            Region dnsSep = StyleUtils.createSeparator();

            // Domain selection label
            Label domainLabel = new Label("Domain Selection");
            domainLabel.setStyle(String.format("-fx-font-size: %.0fpx; -fx-font-weight: %s; -fx-text-fill: %s;",
                    AppTheme.FONT_SM, AppTheme.FONT_WEIGHT_SEMIBOLD, AppTheme.textPrimary()));

            // Domain toggle group
            domainToggle = new ToggleGroup();

            // Existing domain row
            HBox existingRow = new HBox(AppTheme.SPACING_SM);
            existingRow.setAlignment(Pos.CENTER_LEFT);

            useExistingRb = new RadioButton("Use existing domain");
            useExistingRb.setToggleGroup(domainToggle);
            useExistingRb.setSelected(true);
            useExistingRb.setStyle(String.format("-fx-font-size: %.0fpx; -fx-text-fill: %s;", AppTheme.FONT_SM, AppTheme.textPrimary()));
            useExistingRb.setMinWidth(160);

            existingDomainCombo = new ComboBox<>();
            existingDomainCombo.setPromptText("Select domain");
            existingDomainCombo.setPrefWidth(260);
            existingDomainCombo.setStyle(String.format("-fx-font-size: %.0fpx;", AppTheme.FONT_SM));
            existingDomainCombo.valueProperty().addListener((obs, old, val) -> fireChange());

            existingRow.getChildren().addAll(useExistingRb, existingDomainCombo);

            // Create new domain row (DeSec only)
            HBox newRow = new HBox(AppTheme.SPACING_SM);
            newRow.setAlignment(Pos.CENTER_LEFT);

            createNewRb = new RadioButton("Create new domain");
            createNewRb.setToggleGroup(domainToggle);
            createNewRb.setStyle(String.format("-fx-font-size: %.0fpx; -fx-text-fill: %s;", AppTheme.FONT_SM, AppTheme.textPrimary()));
            createNewRb.setMinWidth(160);

            newDomainField = new TextField();
            newDomainField.setPromptText("{random} or new-domain-name");
            newDomainField.setPrefWidth(180);
            newDomainField.setDisable(true);
            newDomainField.textProperty().addListener((obs, old, val) -> fireChange());
            com.agency.mtacontrol.util.DnsShortcodeProcessor.attach(newDomainField, "DOMAIN");

            Button randomNewDomainBtn = new Button();
            FontIcon rndNewIcon = new FontIcon(FontAwesomeSolid.DICE);
            rndNewIcon.setIconSize(11);
            rndNewIcon.setIconColor(Color.WHITE);
            randomNewDomainBtn.setGraphic(rndNewIcon);
            randomNewDomainBtn.setStyle("-fx-background-color: " + AppTheme.SUCCESS + "; -fx-text-fill: white; " +
                    "-fx-font-size: " + (int)AppTheme.FONT_XXS + "px; -fx-padding: 4 8; -fx-background-radius: 4; -fx-cursor: hand;");
            randomNewDomainBtn.setTooltip(new Tooltip("Generate random domain name"));
            randomNewDomainBtn.setDisable(true);
            randomNewDomainBtn.setOnAction(e -> newDomainField.setText(
                    com.agency.mtacontrol.util.RandomNameGenerator.getInstance().generate("PTR")));
            newDomainField.disabledProperty().addListener((obs2, was, is2) -> randomNewDomainBtn.setDisable(is2));

            Label dedynSuffix = new Label(".dedyn.io");
            dedynSuffix.setStyle(String.format("-fx-font-size: %.0fpx; -fx-text-fill: %s;",
                    AppTheme.FONT_SM, AppTheme.textSecondary()));

            newRow.getChildren().addAll(createNewRb, newDomainField, randomNewDomainBtn, dedynSuffix);

            // Wrap "Create new domain" in a section that is DeSec-only
            createNewDomainSection = new VBox(0);
            createNewDomainSection.getChildren().add(newRow);
            createNewDomainSection.setVisible(true);
            createNewDomainSection.setManaged(true);

            // Provider change → show/hide "Create new domain" option
            providerCombo.valueProperty().addListener((obs, old, val) -> {
                boolean isDesec = "DeSec".equals(val);
                createNewDomainSection.setVisible(isDesec);
                createNewDomainSection.setManaged(isDesec);
                // If not DeSec and "create new" was selected, switch to "use existing"
                if (!isDesec && createNewRb.isSelected()) {
                    useExistingRb.setSelected(true);
                }
            });

            // Manual domain row
            HBox manualRow = new HBox(AppTheme.SPACING_SM);
            manualRow.setAlignment(Pos.CENTER_LEFT);

            manualDomainRb = new RadioButton("Manual domain");
            manualDomainRb.setToggleGroup(domainToggle);
            manualDomainRb.setStyle(String.format("-fx-font-size: %.0fpx; -fx-text-fill: %s;", AppTheme.FONT_SM, AppTheme.textPrimary()));
            manualDomainRb.setMinWidth(160);

            manualDomainField = new TextField();
            manualDomainField.setPromptText("mail.example.com");
            manualDomainField.setPrefWidth(260);
            manualDomainField.setStyle(String.format("-fx-font-size: %.0fpx;", AppTheme.FONT_SM));
            manualDomainField.setDisable(true);
            manualDomainField.textProperty().addListener((obs, old, val) -> fireChange());

            Button randomManualBtn = new Button();
            FontIcon rndManualIcon = new FontIcon(FontAwesomeSolid.DICE);
            rndManualIcon.setIconSize(11);
            rndManualIcon.setIconColor(Color.WHITE);
            randomManualBtn.setGraphic(rndManualIcon);
            randomManualBtn.setStyle("-fx-background-color: " + AppTheme.SUCCESS + "; -fx-text-fill: white; " +
                    "-fx-font-size: " + (int)AppTheme.FONT_XXS + "px; -fx-padding: 4 8; -fx-background-radius: 4; -fx-cursor: hand;");
            randomManualBtn.setTooltip(new Tooltip("Generate random domain name"));
            randomManualBtn.setDisable(true);
            randomManualBtn.setOnAction(e -> manualDomainField.setText(
                    com.agency.mtacontrol.util.RandomNameGenerator.getInstance().generateFullDomain()));
            manualDomainField.disabledProperty().addListener((obs2, was, is2) -> randomManualBtn.setDisable(is2));

            Label manualHint = new Label("(DNS managed externally)");
            manualHint.setStyle(String.format("-fx-font-size: %.0fpx; -fx-text-fill: %s;",
                    AppTheme.FONT_XXS, AppTheme.textTertiary()));

            manualRow.getChildren().addAll(manualDomainRb, manualDomainField, randomManualBtn, manualHint);

            // Domain toggle listeners
            useExistingRb.selectedProperty().addListener((obs, old, val) -> {
                existingDomainCombo.setDisable(!val);
                newDomainField.setDisable(true);
                manualDomainField.setDisable(true);
                providerSection.setVisible(true);
                providerSection.setManaged(true);
                fireChange();
            });
            createNewRb.selectedProperty().addListener((obs, old, val) -> {
                existingDomainCombo.setDisable(true);
                newDomainField.setDisable(!val);
                manualDomainField.setDisable(true);
                providerSection.setVisible(true);
                providerSection.setManaged(true);
                fireChange();
            });
            manualDomainRb.selectedProperty().addListener((obs, old, val) -> {
                existingDomainCombo.setDisable(true);
                newDomainField.setDisable(true);
                manualDomainField.setDisable(!val);
                providerSection.setVisible(!val);
                providerSection.setManaged(!val);
                fireChange();
            });

            // Wildcard checkbox
            wildcardCheck = new CheckBox("Use wildcard A record (*.domain)");
            wildcardCheck.setStyle(String.format("-fx-font-size: %.0fpx; -fx-text-fill: %s;", AppTheme.FONT_XS, AppTheme.textPrimary()));
            wildcardCheck.setSelected(false);
            wildcardCheck.setTooltip(new Tooltip("Batch all IPs into a single wildcard record"));

            // Assemble DNS section
            dnsSection.getChildren().addAll(providerSection, dnsSep, domainLabel, existingRow, createNewDomainSection, manualRow, wildcardCheck);

            // ── HOSTNAME PATTERN SECTION ────────────────────────────
            VBox patternSection = StyleUtils.createSectionBox("Hostname Pattern", FontAwesomeSolid.EDIT);

            HBox patternRow = new HBox(AppTheme.SPACING_SM);
            patternRow.setAlignment(Pos.CENTER_LEFT);

            Label patLabel = new Label("Pattern:");
            patLabel.setMinWidth(70);
            patLabel.setStyle(String.format("-fx-font-size: %.0fpx; -fx-text-fill: %s;",
                    AppTheme.FONT_SM, AppTheme.textPrimary()));

            String groupAutoPattern = com.agency.mtacontrol.util.RandomNameGenerator.getInstance().generate("PTR") + "-{ip_last}";
            patternField = new TextField(groupAutoPattern);
            patternField.setPrefWidth(220);
            com.agency.mtacontrol.util.DnsShortcodeProcessor.attach(patternField, "PTR");
            patternField.setStyle(String.format("-fx-font-size: %.0fpx;", AppTheme.FONT_SM));
            patternField.textProperty().addListener((obs, old, val) -> fireChange());

            MenuButton randomBtn = createRandomPatternMenuButton(patternField);

            Label idxLabel = new Label("Start Index:");
            idxLabel.setStyle(String.format("-fx-font-size: %.0fpx; -fx-text-fill: %s;",
                    AppTheme.FONT_SM, AppTheme.textPrimary()));

            startIndexSpinner = new Spinner<>(1, 10000, 1);
            startIndexSpinner.setEditable(true);
            startIndexSpinner.setPrefWidth(80);

            patternRow.getChildren().addAll(patLabel, patternField, randomBtn, idxLabel, startIndexSpinner);

            // Preview label
            Label rdnsPreviewLabel = new Label("Preview: mail-123.example.com");
            rdnsPreviewLabel.setStyle(String.format("-fx-font-size: %.0fpx; -fx-font-style: italic; -fx-text-fill: %s;",
                    AppTheme.FONT_XS, AppTheme.textSecondary()));

            // Update preview when pattern/domain changes
            Runnable updatePreview = () -> {
                String pattern = patternField.getText();
                String domain = getGroupDomain();
                if (domain == null || domain.isEmpty()) domain = "example.com";
                String preview = pattern
                        .replace("{ip_last}", "123")
                        .replace("{index}", String.valueOf(startIndexSpinner.getValue()))
                        .replace("{random}", "fluxwolf");
                rdnsPreviewLabel.setText("Preview: " + preview + "." + domain);
            };
            patternField.textProperty().addListener((obs, old, val) -> updatePreview.run());
            existingDomainCombo.valueProperty().addListener((obs, old, val) -> updatePreview.run());
            newDomainField.textProperty().addListener((obs, old, val) -> updatePreview.run());
            manualDomainField.textProperty().addListener((obs, old, val) -> updatePreview.run());

            Label patternDesc = new Label("Variables: {ip_last} = last octet, {index} = sequential number, {random} = random word");
            patternDesc.setStyle(String.format("-fx-font-size: %.0fpx; -fx-text-fill: %s;",
                    AppTheme.FONT_XXS, AppTheme.textTertiary()));

            patternSection.getChildren().addAll(patternRow, rdnsPreviewLabel, patternDesc);

            // ── INSTANCES SECTION ────────────────────────────────────
            VBox instanceSection = StyleUtils.createSectionBox("Instances", FontAwesomeSolid.SERVER);

            HBox instanceContent = new HBox(AppTheme.SPACING_MD);

            instanceListView = new ListView<>(selectedInstanceIds);
            instanceListView.setPrefHeight(120);
            instanceListView.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
            instanceListView.setCellFactory(lv -> new ListCell<>() {
                @Override
                protected void updateItem(String instanceId, boolean empty) {
                    super.updateItem(instanceId, empty);
                    if (empty || instanceId == null) {
                        setText(null);
                    } else {
                        List<IpAllocation> ips = ipsByInstance.getOrDefault(instanceId, List.of());
                        String name = ips.isEmpty() ? instanceId :
                            (ips.get(0).getInstanceName() != null ? ips.get(0).getInstanceName() : instanceId);
                        setText(name + " (" + ips.size() + " IPs)");
                    }
                }
            });
            HBox.setHgrow(instanceListView, Priority.ALWAYS);

            VBox btnBox = new VBox(AppTheme.SPACING_XS);
            btnBox.setAlignment(Pos.TOP_CENTER);
            btnBox.setPrefWidth(90);

            Button addBtn = new Button("\u2190 Add");
            addBtn.setStyle(String.format("-fx-font-size: %.0fpx; -fx-padding: 4 10;", AppTheme.FONT_XS));
            addBtn.setMaxWidth(Double.MAX_VALUE);
            addBtn.setTooltip(new Tooltip("Add instances to this group"));
            addBtn.setOnAction(e -> showAddInstanceDialog(allIps));

            Button removeBtn2 = new Button("Remove \u2192");
            removeBtn2.setStyle(String.format("-fx-font-size: %.0fpx; -fx-padding: 4 10;", AppTheme.FONT_XS));
            removeBtn2.setMaxWidth(Double.MAX_VALUE);
            removeBtn2.setTooltip(new Tooltip("Remove selected instances"));
            removeBtn2.setOnAction(e -> {
                List<String> selected = new ArrayList<>(instanceListView.getSelectionModel().getSelectedItems());
                selectedInstanceIds.removeAll(selected);
                fireChange();
            });

            Button moveToBtn = new Button("Move to...");
            moveToBtn.setStyle(String.format("-fx-font-size: %.0fpx; -fx-padding: 4 10;", AppTheme.FONT_XS));
            moveToBtn.setMaxWidth(Double.MAX_VALUE);
            moveToBtn.setTooltip(new Tooltip("Move selected instances to another group"));
            moveToBtn.setOnAction(e -> showMoveToDialog());

            Button addAllBtn = new Button("Add All");
            addAllBtn.setStyle(String.format("-fx-font-size: %.0fpx; -fx-padding: 4 10;", AppTheme.FONT_XS));
            addAllBtn.setMaxWidth(Double.MAX_VALUE);
            addAllBtn.setTooltip(new Tooltip("Add all unassigned instances"));
            addAllBtn.setOnAction(e -> {
                Set<String> usedIds = getUsedInstanceIds();
                for (String instId : ipsByInstance.keySet()) {
                    if (!usedIds.contains(instId) && !selectedInstanceIds.contains(instId)) {
                        selectedInstanceIds.add(instId);
                    }
                }
                fireChange();
            });

            btnBox.getChildren().addAll(addBtn, removeBtn2, moveToBtn, new Separator(), addAllBtn);

            instanceContent.getChildren().addAll(instanceListView, btnBox);

            Label countLabel = new Label("0 instance(s), 0 IP(s)");
            countLabel.setStyle(String.format("-fx-font-size: %.0fpx; -fx-text-fill: %s;",
                    AppTheme.FONT_XS, AppTheme.textTertiary()));
            selectedInstanceIds.addListener((javafx.collections.ListChangeListener<String>) c -> {
                long ipCount = selectedInstanceIds.stream()
                    .mapToLong(id -> ipsByInstance.getOrDefault(id, List.of()).size())
                    .sum();
                countLabel.setText(selectedInstanceIds.size() + " instance(s), " + ipCount + " IP(s)");
            });

            instanceSection.getChildren().addAll(instanceContent, countLabel);

            getChildren().addAll(header, dnsSection, patternSection, instanceSection);

            // Auto-trigger domain load if account was auto-selected
            if (resolvedCredentials == null && accountCombo.getValue() != null) {
                accountCombo.fireEvent(new javafx.event.ActionEvent());
            }
        }

        private void loadGroupAccounts(String provider, Vault vault) {
            accountCombo.getItems().clear();
            if (vault != null && vault.getVisibleCredentials() != null) {
                for (Credentials cred : vault.getVisibleCredentials()) {
                    if ("DeSec".equals(provider) && cred instanceof Credentials.DesecCredentials) {
                        accountCombo.getItems().add(cred.getLabel());
                    } else if ("Cloudflare".equals(provider) && cred instanceof Credentials.CloudflareCredentials) {
                        accountCombo.getItems().add(cred.getLabel());
                    } else if ("Namecheap".equals(provider) && cred instanceof Credentials.NamecheapCredentials) {
                        accountCombo.getItems().add(cred.getLabel());
                    } else if ("GoDaddy".equals(provider) && cred instanceof Credentials.GodaddyCredentials) {
                        accountCombo.getItems().add(cred.getLabel());
                    }
                }
            }
            if (accountCombo.getItems().isEmpty()) {
                accountCombo.setPromptText("No " + provider + " accounts");
            } else {
                accountCombo.setPromptText("Select account");
                if (accountCombo.getItems().size() == 1) {
                    accountCombo.getSelectionModel().selectFirst();
                }
            }
        }

        private void loadDomainsForGroup(String provider, Credentials cred) {
            existingDomainCombo.setPromptText("Loading...");
            CompletableFuture.runAsync(() -> {
                try {
                    List<String> domainNames;
                    if ("DeSec".equals(provider) && cred instanceof Credentials.DesecCredentials) {
                        Credentials.DesecCredentials dc = (Credentials.DesecCredentials) cred;
                        DesecAccountManager mgr = new DesecAccountManager();
                        domainNames = mgr.listDomains(dc.getApiToken()).stream()
                                .map(d -> d.name).collect(Collectors.toList());
                    } else if ("Cloudflare".equals(provider) && cred instanceof Credentials.CloudflareCredentials) {
                        domainNames = new CloudflareDnsService((Credentials.CloudflareCredentials) cred).listDomains();
                    } else if ("Namecheap".equals(provider) && cred instanceof Credentials.NamecheapCredentials) {
                        domainNames = new NamecheapDnsService((Credentials.NamecheapCredentials) cred, "").listDomains();
                    } else if ("GoDaddy".equals(provider) && cred instanceof Credentials.GodaddyCredentials) {
                        domainNames = new GodaddyDnsService((Credentials.GodaddyCredentials) cred, "").listDomains();
                    } else {
                        domainNames = List.of();
                    }
                    Platform.runLater(() -> {
                        existingDomainCombo.getItems().clear();
                        existingDomainCombo.getItems().addAll(domainNames);
                        if (!domainNames.isEmpty()) {
                            existingDomainCombo.getSelectionModel().selectFirst();
                            existingDomainCombo.setPromptText("Select domain");
                        } else {
                            existingDomainCombo.setPromptText("No domains found");
                        }
                        fireChange();
                    });
                } catch (Exception e) {
                    log.warn("Failed to load domains for {}", provider, e);
                    Platform.runLater(() -> existingDomainCombo.setPromptText("Failed to load"));
                }
            }, ThreadPoolManager.get().ioPool(), ThreadPoolManager.get().ioPool(), ThreadPoolManager.get().ioPool())
        }

        private void showAddInstanceDialog(List<IpAllocation> allIps) {
            Set<String> usedIds = getUsedInstanceIds();

            // Build available instances (not yet assigned to any group)
            Map<String, List<IpAllocation>> available = new LinkedHashMap<>();
            for (var entry : ipsByInstance.entrySet()) {
                if (!usedIds.contains(entry.getKey())) {
                    available.put(entry.getKey(), entry.getValue());
                }
            }

            if (available.isEmpty()) {
                DialogUtils.showWarning("No Instances", "No Available Instances", "All instances are already assigned to groups.");
                return;
            }

            Dialog<List<String>> dialog = new Dialog<>();
            dialog.setTitle("Add Instances to " + groupNameField.getText());
            dialog.initModality(Modality.APPLICATION_MODAL);

            ListView<String> listView = new ListView<>(
                    javafx.collections.FXCollections.observableArrayList(available.keySet()));
            listView.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
            listView.setPrefHeight(200);
            listView.setCellFactory(lv -> new ListCell<>() {
                @Override
                protected void updateItem(String instanceId, boolean empty) {
                    super.updateItem(instanceId, empty);
                    if (empty || instanceId == null) {
                        setText(null);
                    } else {
                        List<IpAllocation> ips = ipsByInstance.getOrDefault(instanceId, List.of());
                        String name = ips.isEmpty() ? instanceId :
                            (ips.get(0).getInstanceName() != null ? ips.get(0).getInstanceName() : instanceId);
                        setText(name + " (" + ips.size() + " IPs)");
                    }
                }
            });

            VBox content = new VBox(10);
            content.setPadding(new Insets(10));
            content.getChildren().addAll(new Label("Select instances to add (showing unassigned):"), listView);

            dialog.getDialogPane().setContent(content);
            dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
            dialog.getDialogPane().setPrefWidth(400);

            dialog.setResultConverter(bt -> bt == ButtonType.OK
                    ? new ArrayList<>(listView.getSelectionModel().getSelectedItems()) : null);

            dialog.showAndWait().ifPresent(ids -> {
                selectedInstanceIds.addAll(ids);
                fireChange();
            });
        }

        private void showMoveToDialog() {
            List<String> selected = new ArrayList<>(instanceListView.getSelectionModel().getSelectedItems());
            if (selected.isEmpty()) {
                DialogUtils.showWarning("No Selection", "No Instances Selected", "Please select instances to move.");
                return;
            }

            List<PtrGroupPanel> otherPanels = ptrGroupPanels.stream()
                    .filter(p -> p != this)
                    .collect(Collectors.toList());

            if (otherPanels.isEmpty()) {
                DialogUtils.showWarning("No Target", "No Other Groups", "Create another group first to move instances.");
                return;
            }

            ChoiceDialog<String> dialog = new ChoiceDialog<>();
            dialog.setTitle("Move Instances");
            dialog.setHeaderText("Move " + selected.size() + " instance(s) to another group");
            dialog.setContentText("Select target group:");

            for (PtrGroupPanel panel : otherPanels) {
                dialog.getItems().add(panel.groupNameField.getText());
            }
            if (!dialog.getItems().isEmpty()) {
                dialog.setSelectedItem(dialog.getItems().get(0));
            }

            dialog.showAndWait().ifPresent(targetName -> {
                PtrGroupPanel target = otherPanels.stream()
                        .filter(p -> p.groupNameField.getText().equals(targetName))
                        .findFirst().orElse(null);
                if (target != null) {
                    selectedInstanceIds.removeAll(selected);
                    target.selectedInstanceIds.addAll(selected);
                    fireChange();
                }
            });
        }

        private Set<String> getUsedInstanceIds() {
            Set<String> used = new HashSet<>();
            for (PtrGroupPanel panel : ptrGroupPanels) {
                used.addAll(panel.selectedInstanceIds);
            }
            return used;
        }

        private void fireChange() {
            if (onChange != null) onChange.run();
        }

        public void setOnRemove(Runnable callback) { this.onRemove = callback; }
        public void setOnChange(Runnable callback) { this.onChange = callback; }

        public String getGroupName() { return groupNameField.getText(); }
        public String getPattern() { return patternField.getText().trim(); }
        public int getStartIndex() { return startIndexSpinner.getValue(); }
        public boolean isCreateNewDomain() { return createNewRb.isSelected(); }
        public String getNewDomainName() { return newDomainField.getText().trim(); }

        public List<IpAllocation> getSelectedIps() {
            List<IpAllocation> result = new ArrayList<>();
            for (String instanceId : selectedInstanceIds) {
                result.addAll(ipsByInstance.getOrDefault(instanceId, List.of()));
            }
            return result;
        }

        public void addInstanceId(String instanceId) {
            if (!selectedInstanceIds.contains(instanceId)) {
                selectedInstanceIds.add(instanceId);
            }
        }

        public Credentials getCredentials() { return resolvedCredentials; }

        public String getProviderType() {
            String val = providerCombo.getValue();
            if (val == null) return "DESEC";
            return switch (val) {
                case "DeSec" -> "DESEC";
                case "Cloudflare" -> "CLOUDFLARE";
                case "Namecheap" -> "NAMECHEAP";
                case "GoDaddy" -> "GODADDY";
                default -> "DESEC";
            };
        }

        public String getGroupDomain() {
            if (manualDomainRb.isSelected()) {
                return manualDomainField.getText().trim();
            } else if (useExistingRb.isSelected() && existingDomainCombo.getValue() != null) {
                return existingDomainCombo.getValue();
            } else if (createNewRb.isSelected() && !newDomainField.getText().trim().isEmpty()) {
                String nd = newDomainField.getText().trim();
                // .dedyn.io suffix only for DeSec
                if ("DeSec".equals(providerCombo.getValue())) {
                    return nd.endsWith(".dedyn.io") ? nd : nd + ".dedyn.io";
                }
                return nd;
            }
            return "";
        }

        public boolean isUseWildcard() { return wildcardCheck.isSelected(); }
        public boolean isManualDomain() { return manualDomainRb.isSelected(); }
        public String getManualDomainValue() { return manualDomainField.getText().trim(); }

        /**
         * Restore panel state from a saved configuration.
         */
        public void applyConfig(SaveablePtrGroupConfig config) {
            groupNameField.setText(config.name != null ? config.name : "Group");
            patternField.setText(config.pattern != null ? config.pattern : "mail-{ip_last}");
            startIndexSpinner.getValueFactory().setValue(config.startIndex > 0 ? config.startIndex : 1);

            // Restore provider type
            if (config.providerType != null) {
                String provName = switch (config.providerType) {
                    case "DESEC" -> "DeSec";
                    case "CLOUDFLARE" -> "Cloudflare";
                    case "NAMECHEAP" -> "Namecheap";
                    case "GODADDY" -> "GoDaddy";
                    default -> "DeSec";
                };
                providerCombo.setValue(provName);
            }

            // Restore instance IDs
            selectedInstanceIds.clear();
            if (config.instanceIds != null) {
                for (String id : config.instanceIds) {
                    if (ipsByInstance.containsKey(id)) {
                        selectedInstanceIds.add(id);
                    }
                }
            }

            // Restore domain selection
            if (config.manualDomain) {
                manualDomainRb.setSelected(true);
                manualDomainField.setText(config.manualDomainValue != null ? config.manualDomainValue : "");
            } else if (config.createNewDomain) {
                createNewRb.setSelected(true);
                newDomainField.setText(config.newDomainName != null ? config.newDomainName : "");
            } else {
                useExistingRb.setSelected(true);
            }

            // Restore wildcard
            wildcardCheck.setSelected(config.useWildcard);

            // Restore DNS account and domain (triggers async domain loading)
            if (!config.manualDomain && config.dnsAccount != null) {
                accountCombo.setValue(config.dnsAccount);
                // Domain will be loaded async when account is set; set saved domain after a delay
                if (config.dnsDomain != null && !config.dnsDomain.isEmpty()) {
                    String savedDomain = config.dnsDomain;
                    javafx.application.Platform.runLater(() -> {
                        // Give domain loading time to complete, then try to select
                        new javafx.animation.Timeline(new javafx.animation.KeyFrame(
                                javafx.util.Duration.millis(1500), e -> {
                            if (existingDomainCombo.getItems().contains(savedDomain)) {
                                existingDomainCombo.setValue(savedDomain);
                            }
                        })).play();
                    });
                }
            }

            fireChange();
        }
    }
}
