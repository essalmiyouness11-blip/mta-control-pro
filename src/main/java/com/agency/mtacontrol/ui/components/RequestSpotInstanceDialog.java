package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.service.cloud.AWSClientFactory;
import com.agency.mtacontrol.service.cloud.EC2InstanceService;
import com.agency.mtacontrol.service.cloud.SpotInstanceService.SpotRequestConfig;
import com.agency.mtacontrol.ui.components.DialogStyler;
import com.agency.mtacontrol.ui.theme.AppTheme;
import com.agency.mtacontrol.ui.theme.StyleUtils;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.control.cell.PropertyValueFactory;
import javafx.scene.layout.*;
import javafx.stage.Modality;
import javafx.stage.StageStyle;
import software.amazon.awssdk.services.ec2.model.*;
import software.amazon.awssdk.services.sts.StsClient;
import software.amazon.awssdk.services.sts.model.GetCallerIdentityRequest;
import software.amazon.awssdk.services.sts.model.GetCallerIdentityResponse;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Multi-step wizard dialog for requesting AWS Spot Instances.
 * Professional UX aligned with application design.
 */
public class RequestSpotInstanceDialog extends Dialog<SpotRequestConfig> {

    // Allowed instance types — must match SpotInstanceService.ALLOWED_INSTANCE_TYPES.
    // The service re-validates so a future CLI/REST surface can't bypass this UI cap.
    // Product policy: keep cost predictable; large/xlarge tiers excluded.
    private static final List<String> ALLOWED_INSTANCE_TYPES = Arrays.asList(
        "t2.micro", "t2.small", "t2.medium",
        "t3.micro", "t3.small", "t3.medium"
    );

    // Step 1: Instance Type
    private ComboBox<String> instanceTypeCombo;
    private Label onDemandPriceLabel;
    private Label spotPriceLabel;
    private Label savingsLabel;

    // AWS Client
    private final AWSClientFactory clientFactory;
    private EC2InstanceService ec2Service;

    // Step 2: AMI Selection
    private TableView<AMIInfo> amiTable;
    private TextField amiSearchField;
    private TextField manualAmiIdField;
    private RadioButton amiFromListRadio;
    private RadioButton amiManualRadio;
    private ToggleGroup amiSourceToggle;
    private TabPane amiTabPane;
    private Label amiStatusLabel;

    // Step 3: Network Configuration
    private ComboBox<VPCInfo> vpcCombo;
    private ComboBox<SubnetInfo> subnetCombo;
    private ListView<SecurityGroupInfo> securityGroupsList;
    private CheckBox autoAssignPublicIpCheck;
    private ComboBox<String> keyPairCombo;
    private Spinner<Integer> secondaryIpSpinner;
    private Label secondaryIpReadout;

    // Step 4: Storage Configuration
    private Spinner<Integer> volumeSizeSpinner;
    private ComboBox<String> volumeTypeCombo;
    private CheckBox deleteOnTerminationCheck;

    // Step 5: Spot Options
    private TextField maxPriceField;
    private RadioButton oneTimeRadio;
    private RadioButton persistentRadio;
    private ToggleGroup requestTypeGroup;
    private ComboBox<String> interruptionBehaviorCombo;
    private Spinner<Integer> instanceCountSpinner;
    private TextField keyNameField;
    private ComboBox<String> availabilityZoneCombo;
    private DatePicker validUntilDatePicker;
    private Spinner<Integer> validUntilHourSpinner;
    private Spinner<Integer> validUntilMinuteSpinner;
    private TextField iamFleetRoleField;

    // AWS Account Info
    private String awsAccountId;
    private String defaultFleetRoleArn;

    // Result storage
    private SpotRequestConfig resultConfig;

    /** Per-user template storage. Optional — null in older call sites that don't pass it. */
    private final com.agency.mtacontrol.security.VaultService vaultService;
    /** Selected template, populated when user picks from dropdown. */
    private com.agency.mtacontrol.model.SpotFleetTemplate activeTemplate;
    private ComboBox<String> templateCombo;
    private static final com.fasterxml.jackson.databind.ObjectMapper TEMPLATE_JSON =
            new com.fasterxml.jackson.databind.ObjectMapper()
                    .registerModule(new com.fasterxml.jackson.datatype.jsr310.JavaTimeModule());

    /** Container for the full wizard; swapped out when Quick Launch is active. */
    private ScrollPane wizardScrollPane;
    /** Quick Launch view shown when a template is loaded — just summary + count + Launch. */
    private VBox quickLaunchView;
    /** Container for the detailed config summary grid (rebuilt each template load). */
    private VBox quickSummaryGrid;
    private Spinner<Integer> quickCountSpinner;
    private Label quickTemplateName;
    /** Header band that holds the step indicator + progress bar; hidden in Quick Launch. */
    private VBox stepHeaderBand;
    /** Bar of Cancel / Prev / Next / Launch buttons. Swapped between wizard and Quick Launch modes. */
    private Button cancelButton;
    private ProgressBar progressBarRef;

    /** Get the result config after dialog closes. Null if cancelled. */
    public SpotRequestConfig getResultConfig() { return resultConfig; }

    // Step navigation
    private int currentStep = 0;
    private final List<VBox> steps = new ArrayList<>();
    private Button nextButton;
    private Button prevButton;
    private Button launchButton;
    private Label stepIndicator;

    public RequestSpotInstanceDialog(AWSClientFactory clientFactory, javafx.stage.Window owner) {
        this(clientFactory, null, owner);
    }

    public RequestSpotInstanceDialog(AWSClientFactory clientFactory,
                                     com.agency.mtacontrol.security.VaultService vaultService,
                                     javafx.stage.Window owner) {
        super();
        this.clientFactory = clientFactory;
        this.vaultService = vaultService;
        this.ec2Service = new EC2InstanceService(clientFactory);
        if (owner != null) {
            initOwner(owner);
        }
        initModality(Modality.APPLICATION_MODAL);
        initStyle(StageStyle.DECORATED);
        setTitle("Request Spot Instances");
        setResizable(true);

        DialogPane dialogPane = getDialogPane();
        dialogPane.setPrefWidth(700);
        dialogPane.setPrefHeight(650);
        dialogPane.getStyleClass().add("bg-surface");

        buildDialogContent(dialogPane);

        // Add hidden close button type
        dialogPane.getButtonTypes().add(ButtonType.CLOSE);
        Node closeNode = dialogPane.lookupButton(ButtonType.CLOSE);
        if (closeNode != null) {
            closeNode.setManaged(false);
            closeNode.setVisible(false);
        }

        DialogStyler.applyStandardStyling(this);
    }

    private void buildDialogContent(DialogPane dialogPane) {
        VBox mainContent = new VBox(0);

        // Templates bar — sits above the step indicator. Lets the user pick a
        // previously-saved configuration and skip the manual 5-step setup.
        Node templatesBar = buildTemplatesBar();

        // Step indicator
        stepIndicator = new Label("Step 1 of 5: Instance Type");
        stepIndicator.getStyleClass().add("label-subtitle");

        // Progress bar
        ProgressBar progressBar = new ProgressBar(0.2);
        progressBar.setMaxWidth(Double.MAX_VALUE);
        progressBar.setStyle("-fx-accent: " + AppTheme.PRIMARY + ";");
        progressBarRef = progressBar;

        stepHeaderBand = new VBox(AppTheme.SPACING_SM, stepIndicator, progressBar);

        VBox header = new VBox(AppTheme.SPACING_SM, templatesBar, stepHeaderBand);
        header.setPadding(new Insets(AppTheme.SPACING_LG, AppTheme.SPACING_LG, AppTheme.SPACING_MD, AppTheme.SPACING_LG));
        header.getStyleClass().add("dialog-header");

        // Wizard scroll pane (full 5-step flow)
        wizardScrollPane = new ScrollPane();
        wizardScrollPane.setFitToWidth(true);
        wizardScrollPane.getStyleClass().add("scroll-transparent");
        VBox.setVgrow(wizardScrollPane, Priority.ALWAYS);

        StackPane stepContainer = new StackPane();
        stepContainer.setPadding(new Insets(AppTheme.SPACING_LG));

        // Build all steps
        steps.add(buildStep1InstanceType());
        steps.add(buildStep2AmiSelection());
        steps.add(buildStep3NetworkConfig());
        steps.add(buildStep4StorageConfig());
        steps.add(buildStep5SpotOptions());

        stepContainer.getChildren().addAll(steps);

        wizardScrollPane.setContent(stepContainer);

        // Quick Launch view (shown only when a template is loaded)
        quickLaunchView = buildQuickLaunchView();
        quickLaunchView.setVisible(false);
        quickLaunchView.setManaged(false);

        StackPane contentStack = new StackPane(wizardScrollPane, quickLaunchView);
        VBox.setVgrow(contentStack, Priority.ALWAYS);

        // Footer with navigation buttons
        HBox footer = new HBox(AppTheme.SPACING_MD);
        footer.setAlignment(Pos.CENTER_RIGHT);
        footer.setPadding(new Insets(AppTheme.SPACING_LG));
        footer.getStyleClass().add("dialog-footer");

        cancelButton = new Button("Cancel");
        StyleUtils.applySecondaryButton(cancelButton);
        cancelButton.setMinWidth(100);
        cancelButton.setOnAction(e -> close());

        prevButton = new Button("Previous");
        StyleUtils.applySecondaryButton(prevButton);
        prevButton.setMinWidth(100);
        prevButton.setDisable(true);
        prevButton.setOnAction(e -> previousStep(progressBar));

        nextButton = new Button("Next");
        StyleUtils.applyPrimaryButton(nextButton);
        nextButton.setMinWidth(100);
        nextButton.setOnAction(e -> nextStep(progressBar));

        launchButton = new Button("Launch");
        StyleUtils.applySuccessButton(launchButton);
        launchButton.setMinWidth(100);
        launchButton.setVisible(false);
        launchButton.setManaged(false);
        launchButton.setOnAction(e -> handleLaunch());

        javafx.scene.layout.Region spacer = new javafx.scene.layout.Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        footer.getChildren().addAll(cancelButton, spacer, prevButton, nextButton, launchButton);

        mainContent.getChildren().addAll(header, contentStack, footer);
        dialogPane.setContent(mainContent);
        dialogPane.setHeaderText(null);
        dialogPane.setGraphic(null);

        // Initialize to first step (must be after buttons are created)
        showStep(0);

        // Set up result converter to properly handle dialog result
        setResultConverter(dialogButton -> resultConfig);
    }

    // ============================ Quick Launch view ============================

    /**
     * Build the express launch view shown when a template is loaded. Displays
     * the template's saved config as a read-only summary, lets the user adjust
     * just the instance count, and offers a single Launch button. A Customize
     * link drops back into the full 5-step wizard if they need to tweak something.
     */
    private VBox buildQuickLaunchView() {
        VBox root = new VBox(10);
        root.setPadding(new Insets(14, 16, 14, 16));
        root.setAlignment(Pos.TOP_CENTER);

        // Hero card — compact spacing so the dialog stays within screen bounds.
        VBox card = new VBox(10);
        card.setMaxWidth(640);
        card.setPadding(new Insets(14, 18, 14, 18));
        card.setStyle("-fx-background-color: " + AppTheme.surface() + ";"
                + " -fx-background-radius: 10;"
                + " -fx-border-color: " + AppTheme.border() + ";"
                + " -fx-border-radius: 10;"
                + " -fx-border-width: 1;");

        // Header row
        org.kordamp.ikonli.javafx.FontIcon rocket =
                new org.kordamp.ikonli.javafx.FontIcon(org.kordamp.ikonli.fontawesome5.FontAwesomeSolid.ROCKET);
        rocket.setIconSize(18);
        rocket.setIconColor(javafx.scene.paint.Color.web(AppTheme.PRIMARY));

        Label heroTitle = new Label("Quick Launch");
        heroTitle.setStyle("-fx-font-size: 17px; -fx-font-weight: 700; -fx-text-fill: " + AppTheme.textPrimary() + ";");

        quickTemplateName = new Label();
        quickTemplateName.setStyle("-fx-font-size: 14px; -fx-text-fill: " + AppTheme.PRIMARY + "; -fx-font-weight: 600;");

        HBox titleRow = new HBox(10, rocket, heroTitle, new Label("·"), quickTemplateName);
        titleRow.setAlignment(Pos.CENTER_LEFT);

        Label tagline = new Label("Saved configuration loaded. Set the instance count and launch.");
        tagline.setStyle("-fx-font-size: 12px; -fx-text-fill: " + AppTheme.textSecondary() + ";");
        tagline.setWrapText(true);

        // Summary grid — populated each template load. Wrapped in a ScrollPane
        // so the dialog stays within screen bounds even when the summary is long.
        quickSummaryGrid = new VBox(3);
        quickSummaryGrid.setStyle("-fx-padding: 10 12; -fx-background-color: " + AppTheme.bgSecondary()
                + "; -fx-background-radius: 6;");
        quickSummaryGrid.setMaxWidth(Double.MAX_VALUE);

        ScrollPane summaryScroll = new ScrollPane(quickSummaryGrid);
        summaryScroll.setFitToWidth(true);
        summaryScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        summaryScroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        summaryScroll.setPrefViewportHeight(280);
        summaryScroll.setMaxHeight(280);
        summaryScroll.setStyle("-fx-background: transparent; -fx-background-color: transparent;");
        summaryScroll.getStyleClass().add("scroll-transparent");

        // Instance count row
        Label countLabel = new Label("Number of instances");
        countLabel.setStyle("-fx-font-size: 13px; -fx-font-weight: 600; -fx-text-fill: " + AppTheme.textPrimary() + ";");

        quickCountSpinner = new Spinner<>(1, 1000, 1);
        quickCountSpinner.setEditable(true);
        quickCountSpinner.setPrefWidth(120);
        // Mirror changes back to the wizard's count spinner so Launch reads the
        // same value either way the user got here.
        quickCountSpinner.valueProperty().addListener((obs, oldV, newV) -> {
            if (newV != null && instanceCountSpinner != null) {
                try { instanceCountSpinner.getValueFactory().setValue(newV); } catch (Exception ignored) {}
            }
        });

        Label countHint = new Label("Each instance will use the saved configuration.");
        countHint.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.textSecondary() + ";");

        VBox countBox = new VBox(6, countLabel, quickCountSpinner, countHint);

        card.getChildren().addAll(titleRow, tagline, new Separator(), summaryScroll, new Separator(), countBox);

        // Footer link row
        Hyperlink customizeLink = new Hyperlink("← Customize this template's settings");
        customizeLink.setOnAction(e -> showFullWizardMode());
        customizeLink.setStyle("-fx-font-size: 12px;");

        javafx.scene.layout.Region cardSpacer = new javafx.scene.layout.Region();
        cardSpacer.setMinHeight(4);

        root.getChildren().addAll(card, cardSpacer, customizeLink);
        return root;
    }

    /** Switch the dialog into Quick Launch mode. Called when a template is loaded. */
    private void showQuickLaunchMode(com.agency.mtacontrol.model.SpotFleetTemplate t) {
        if (quickLaunchView == null) return;

        // Populate summary
        if (quickTemplateName != null) quickTemplateName.setText(t.getName());
        if (quickSummaryGrid != null) {
            quickSummaryGrid.getChildren().clear();
            populateSummaryGrid(quickSummaryGrid, t);
        }
        if (quickCountSpinner != null) {
            try { quickCountSpinner.getValueFactory().setValue(t.getInstanceCount()); }
            catch (Exception ignored) {}
        }

        // Swap visible content
        if (wizardScrollPane != null) {
            wizardScrollPane.setVisible(false);
            wizardScrollPane.setManaged(false);
        }
        quickLaunchView.setVisible(true);
        quickLaunchView.setManaged(true);

        // Hide step indicator + progress bar
        if (stepHeaderBand != null) {
            stepHeaderBand.setVisible(false);
            stepHeaderBand.setManaged(false);
        }

        // Footer buttons: hide Previous/Next, show Launch
        if (prevButton != null) { prevButton.setVisible(false); prevButton.setManaged(false); }
        if (nextButton != null) { nextButton.setVisible(false); nextButton.setManaged(false); }
        if (launchButton != null) { launchButton.setVisible(true); launchButton.setManaged(true); }
    }

    /** Switch the dialog back to the full wizard. Called on template clear or Customize. */
    private void showFullWizardMode() {
        if (quickLaunchView == null) return;
        quickLaunchView.setVisible(false);
        quickLaunchView.setManaged(false);
        if (wizardScrollPane != null) {
            wizardScrollPane.setVisible(true);
            wizardScrollPane.setManaged(true);
        }
        if (stepHeaderBand != null) {
            stepHeaderBand.setVisible(true);
            stepHeaderBand.setManaged(true);
        }
        if (prevButton != null) { prevButton.setVisible(true); prevButton.setManaged(true); }
        if (nextButton != null) { nextButton.setVisible(true); nextButton.setManaged(true); }
        if (launchButton != null) {
            // Visible only on the last step.
            boolean onLast = currentStep == steps.size() - 1;
            launchButton.setVisible(onLast);
            launchButton.setManaged(onLast);
        }
    }

    /**
     * Populate the Quick Launch summary grid with every template field, grouped
     * into Instance / AMI / Network / Storage / Spot Options. Empty values are
     * shown as "—" so users can see what's set and what's defaulted.
     */
    private void populateSummaryGrid(VBox container, com.agency.mtacontrol.model.SpotFleetTemplate t) {
        container.getChildren().add(sectionHeading("Instance"));
        container.getChildren().add(summaryRow("Instance type", safe(t.getInstanceType())));
        container.getChildren().add(summaryRow("Instance count (default)", String.valueOf(t.getInstanceCount())));

        container.getChildren().add(sectionHeading("AMI"));
        String amiVal;
        if (t.getAmiName() != null && !t.getAmiName().isBlank()) {
            amiVal = t.getAmiName() + "   (" + safe(t.getAmiId()) + ")";
        } else {
            amiVal = safe(t.getAmiId());
        }
        container.getChildren().add(summaryRow("AMI", amiVal));
        container.getChildren().add(summaryRow("Source", labelForAmiSource(t)));
        if (t.getAmiArchitecture() != null && !t.getAmiArchitecture().isBlank()) {
            container.getChildren().add(summaryRow("Architecture", t.getAmiArchitecture()));
        }

        container.getChildren().add(sectionHeading("Network"));
        container.getChildren().add(summaryRow("VPC", safe(t.getVpcId())));
        container.getChildren().add(summaryRow("Subnet", safe(t.getSubnetId())));
        if (t.getAvailabilityZone() != null && !t.getAvailabilityZone().isBlank()) {
            container.getChildren().add(summaryRow("Availability zone", t.getAvailabilityZone()));
        }
        String sgList = (t.getSecurityGroupIds() == null || t.getSecurityGroupIds().isEmpty())
                ? "—"
                : String.join(", ", t.getSecurityGroupIds())
                        + "   (" + t.getSecurityGroupIds().size() + " selected)";
        container.getChildren().add(summaryRow("Security groups", sgList));
        container.getChildren().add(summaryRow("Auto-assign public IP", t.isAutoAssignPublicIp() ? "Yes" : "No"));
        container.getChildren().add(summaryRow("Key pair", safe(t.getKeyName())));
        int secIps = t.getSecondaryPrivateIpCount() == null ? 0 : t.getSecondaryPrivateIpCount();
        container.getChildren().add(summaryRow("Secondary private IPs",
                secIps == 0 ? "0 (primary only)" : secIps + " per instance"));

        container.getChildren().add(sectionHeading("Storage"));
        container.getChildren().add(summaryRow("Volume size", t.getVolumeSize() + " GB"));
        container.getChildren().add(summaryRow("Volume type", safe(t.getVolumeType())));
        container.getChildren().add(summaryRow("Delete on termination",
                t.isDeleteOnTermination() ? "Yes" : "No"));

        container.getChildren().add(sectionHeading("Spot options"));
        container.getChildren().add(summaryRow("Max price",
                t.getMaxPrice() == null || t.getMaxPrice().isBlank() ? "(use AWS spot price)" : "$" + t.getMaxPrice() + "/hr"));
        container.getChildren().add(summaryRow("Request type", safe(t.getRequestType())));
        container.getChildren().add(summaryRow("Interruption behavior", safe(t.getInterruptionBehavior())));
        if (t.getIamFleetRole() != null && !t.getIamFleetRole().isBlank()) {
            container.getChildren().add(summaryRow("IAM fleet role", t.getIamFleetRole()));
        }
    }

    private Label sectionHeading(String text) {
        Label l = new Label(text.toUpperCase());
        l.setStyle("-fx-font-size: 10px; -fx-font-weight: 700; -fx-text-fill: " + AppTheme.PRIMARY
                + "; -fx-padding: 6 0 1 0;");
        return l;
    }

    /** Renders one "label · value" row in the summary grid with proper alignment. Compact spacing. */
    private HBox summaryRow(String key, String value) {
        Label k = new Label(key);
        k.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.textSecondary() + ";");
        k.setMinWidth(150);
        k.setPrefWidth(150);

        Label v = new Label(value);
        v.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.textPrimary()
                + "; -fx-font-family: 'JetBrains Mono', 'Consolas', monospace;");
        v.setWrapText(true);
        HBox.setHgrow(v, Priority.ALWAYS);
        v.setMaxWidth(Double.MAX_VALUE);

        HBox row = new HBox(10, k, v);
        row.setAlignment(Pos.TOP_LEFT);
        row.setPadding(new Insets(1, 0, 1, 0));
        return row;
    }

    private String labelForAmiSource(com.agency.mtacontrol.model.SpotFleetTemplate t) {
        if ("manual".equalsIgnoreCase(t.getAmiSource())) return "Manual ID entry";
        if (t.getAmiTab() != null) {
            switch (t.getAmiTab().toLowerCase()) {
                case "quickstart": return "Catalog · Quick Start";
                case "myamis":     return "Catalog · My AMIs";
                case "community":  return "Catalog · Community";
            }
        }
        return "—";
    }

    private static String safe(String s) { return s == null || s.isBlank() ? "—" : s; }

    // ============================ Templates bar ============================

    /**
     * Build the top-of-dialog templates card: dropdown + Save / Delete buttons.
     * Modern card layout with proper spacing, no truncation, clear icons.
     * Hidden gracefully when {@code vaultService} is null (legacy path).
     */
    private Node buildTemplatesBar() {
        if (vaultService == null) {
            // No workspace available — skip the whole bar.
            VBox empty = new VBox();
            empty.setVisible(false);
            empty.setManaged(false);
            return empty;
        }

        // === Card container ===
        VBox card = new VBox(8);
        card.setPadding(new Insets(12, 14, 12, 14));
        card.setStyle("-fx-background-color: " + AppTheme.bgSecondary() + ";"
                + " -fx-background-radius: 8;"
                + " -fx-border-color: " + AppTheme.border() + ";"
                + " -fx-border-radius: 8;"
                + " -fx-border-width: 1;");

        // === Header row: icon + title + tagline ===
        org.kordamp.ikonli.javafx.FontIcon tplIcon =
                new org.kordamp.ikonli.javafx.FontIcon(org.kordamp.ikonli.fontawesome5.FontAwesomeSolid.BOOKMARK);
        tplIcon.setIconSize(14);
        tplIcon.setIconColor(javafx.scene.paint.Color.web(AppTheme.PRIMARY));

        Label title = new Label("Saved templates");
        title.setStyle("-fx-font-weight: 600; -fx-font-size: 13px; -fx-text-fill: " + AppTheme.textPrimary() + ";");

        Label tagline = new Label("— optional");
        tagline.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.textSecondary() + ";");

        HBox header = new HBox(8, tplIcon, title, tagline);
        header.setAlignment(Pos.CENTER_LEFT);

        // === Controls row: dropdown + buttons ===
        templateCombo = new ComboBox<>();
        templateCombo.setPromptText("Start from scratch — pick a template to pre-fill all 5 steps");
        HBox.setHgrow(templateCombo, Priority.ALWAYS);
        templateCombo.setMaxWidth(Double.MAX_VALUE);
        StyleUtils.applyComboBox(templateCombo);

        Button saveBtn = new Button("Save as…");
        org.kordamp.ikonli.javafx.FontIcon saveIcon =
                new org.kordamp.ikonli.javafx.FontIcon(org.kordamp.ikonli.fontawesome5.FontAwesomeSolid.SAVE);
        saveIcon.setIconSize(13);
        saveBtn.setGraphic(saveIcon);
        StyleUtils.applySecondaryButton(saveBtn);
        saveBtn.setOnAction(e -> openSaveTemplateDialog());

        Button deleteBtn = new Button();
        org.kordamp.ikonli.javafx.FontIcon delIcon =
                new org.kordamp.ikonli.javafx.FontIcon(org.kordamp.ikonli.fontawesome5.FontAwesomeSolid.TRASH_ALT);
        delIcon.setIconSize(13);
        deleteBtn.setGraphic(delIcon);
        deleteBtn.setTooltip(new Tooltip("Delete selected template"));
        StyleUtils.applySecondaryButton(deleteBtn);
        deleteBtn.setDisable(true);
        deleteBtn.setOnAction(e -> deleteSelectedTemplate());

        templateCombo.valueProperty().addListener((obs, oldVal, newVal) -> {
            deleteBtn.setDisable(newVal == null || newVal.isBlank());
            if (newVal != null && !newVal.isBlank() && !newVal.equals(oldVal)) {
                loadTemplate(newVal);
            } else if (newVal == null || newVal.isBlank()) {
                // User cleared the selection — drop back to manual wizard mode.
                activeTemplate = null;
                showFullWizardMode();
            }
        });

        HBox controls = new HBox(8, templateCombo, saveBtn, deleteBtn);
        controls.setAlignment(Pos.CENTER_LEFT);

        refreshTemplateDropdown();

        card.getChildren().addAll(header, controls);
        return card;
    }

    private com.agency.mtacontrol.model.UserWorkspace currentWorkspace() {
        if (vaultService == null) return null;
        String username = com.agency.mtacontrol.security.UserSession.getInstance().getUsername();
        if (username == null) return null;
        return vaultService.loadUserWorkspace(username);
    }

    private void refreshTemplateDropdown() {
        if (templateCombo == null) return;
        com.agency.mtacontrol.model.UserWorkspace ws = currentWorkspace();
        if (ws == null) return;
        java.util.List<String> names = new java.util.ArrayList<>(ws.getSpotFleetTemplates().keySet());
        java.util.Collections.sort(names, String.CASE_INSENSITIVE_ORDER);
        String previous = templateCombo.getValue();
        templateCombo.getItems().setAll(names);
        // Only restore an explicit current selection (e.g. after Save refresh).
        // Do NOT auto-select last-used — opening the dialog must default to
        // "start from scratch" so the feature stays strictly opt-in.
        if (previous != null && names.contains(previous)) {
            templateCombo.setValue(previous);
        }
    }

    private void loadTemplate(String name) {
        com.agency.mtacontrol.model.UserWorkspace ws = currentWorkspace();
        if (ws == null) return;
        String json = ws.getSpotFleetTemplates().get(name);
        if (json == null || json.isBlank()) return;
        try {
            com.agency.mtacontrol.model.SpotFleetTemplate tpl =
                    TEMPLATE_JSON.readValue(json, com.agency.mtacontrol.model.SpotFleetTemplate.class);
            this.activeTemplate = tpl;
            applyTemplateToFields(tpl);
            // Drop into Quick Launch — single-click flow, only instance count tweakable.
            showQuickLaunchMode(tpl);
            tpl.setLastUsedAt(java.time.Instant.now());
            ws.getSpotFleetTemplates().put(name, TEMPLATE_JSON.writeValueAsString(tpl));
            ws.setLastUsedSpotTemplate(name);
            vaultService.saveUserWorkspaceAsync(
                    com.agency.mtacontrol.security.UserSession.getInstance().getUsername(), ws);
            ToastNotification.success("Template loaded: " + name + " — set instance count and click Launch");
        } catch (Exception ex) {
            ToastNotification.error("Failed to load template: " + ex.getMessage());
        }
    }

    /**
     * Push values from a template into every wizard field. Each step's controls
     * have already been built at this point (buildDialogContent created them
     * upfront), so we can write directly to them.
     */
    private void applyTemplateToFields(com.agency.mtacontrol.model.SpotFleetTemplate t) {
        if (t == null) return;
        // Step 1
        if (t.getInstanceType() != null && instanceTypeCombo != null) {
            instanceTypeCombo.setValue(t.getInstanceType());
        }
        // Step 2 — AMI radio + tab + ID + table row selection.
        if ("manual".equalsIgnoreCase(t.getAmiSource()) && amiManualRadio != null) {
            amiManualRadio.setSelected(true);
            if (manualAmiIdField != null && t.getAmiId() != null) manualAmiIdField.setText(t.getAmiId());
        } else if (amiFromListRadio != null) {
            amiFromListRadio.setSelected(true);
            // First switch to the tab the AMI was saved from. Each tab has its
            // own AMI list; the row won't be found if we're on the wrong tab.
            if (amiTabPane != null && t.getAmiTab() != null) {
                String targetTab = t.getAmiTab().toLowerCase();
                for (javafx.scene.control.Tab tab : amiTabPane.getTabs()) {
                    String text = tab.getText() == null ? "" : tab.getText().toLowerCase();
                    if (("quickstart".equals(targetTab) && text.contains("quick"))
                            || ("myamis".equals(targetTab) && text.contains("my"))
                            || ("community".equals(targetTab) && text.contains("community"))) {
                        amiTabPane.getSelectionModel().select(tab);
                        break;
                    }
                }
            }
            // Find and select the row in the AMI table matching the saved AMI ID.
            // If the table hasn't loaded yet, this no-ops and reapplyTemplateAfterAsyncLoad
            // will fire again when loadAMIsForTab finishes.
            if (amiTable != null && t.getAmiId() != null) {
                for (AMIInfo ami : amiTable.getItems()) {
                    if (t.getAmiId().equals(ami.getId())) {
                        amiTable.getSelectionModel().select(ami);
                        amiTable.scrollTo(ami);
                        break;
                    }
                }
            }
        }
        // Step 3
        if (subnetCombo != null && t.getSubnetId() != null) {
            // Subnet combo holds SubnetInfo objects — match by id.
            subnetCombo.getItems().stream()
                    .filter(s -> s.getSubnetId().equals(t.getSubnetId()))
                    .findFirst().ifPresent(subnetCombo::setValue);
        }
        if (vpcCombo != null && t.getVpcId() != null) {
            vpcCombo.getItems().stream()
                    .filter(v -> v.getVpcId().equals(t.getVpcId()))
                    .findFirst().ifPresent(vpcCombo::setValue);
        }
        if (securityGroupsList != null && t.getSecurityGroupIds() != null) {
            securityGroupsList.getSelectionModel().clearSelection();
            for (var sg : securityGroupsList.getItems()) {
                if (t.getSecurityGroupIds().contains(sg.getGroupId())) {
                    securityGroupsList.getSelectionModel().select(sg);
                }
            }
        }
        if (autoAssignPublicIpCheck != null) autoAssignPublicIpCheck.setSelected(t.isAutoAssignPublicIp());
        if (keyPairCombo != null && t.getKeyName() != null) {
            if (keyPairCombo.getItems().contains(t.getKeyName())) keyPairCombo.setValue(t.getKeyName());
        }
        if (secondaryIpSpinner != null && t.getSecondaryPrivateIpCount() != null) {
            try { secondaryIpSpinner.getValueFactory().setValue(t.getSecondaryPrivateIpCount()); }
            catch (Exception ignored) {}
        }
        // Step 4
        if (volumeSizeSpinner != null) {
            try { volumeSizeSpinner.getValueFactory().setValue(t.getVolumeSize()); } catch (Exception ignored) {}
        }
        if (volumeTypeCombo != null && t.getVolumeType() != null) volumeTypeCombo.setValue(t.getVolumeType());
        if (deleteOnTerminationCheck != null) deleteOnTerminationCheck.setSelected(t.isDeleteOnTermination());
        // Step 5
        if (maxPriceField != null && t.getMaxPrice() != null) maxPriceField.setText(t.getMaxPrice());
        if (oneTimeRadio != null && "one-time".equalsIgnoreCase(t.getRequestType())) oneTimeRadio.setSelected(true);
        if (persistentRadio != null && "persistent".equalsIgnoreCase(t.getRequestType())) persistentRadio.setSelected(true);
        if (interruptionBehaviorCombo != null && t.getInterruptionBehavior() != null) {
            interruptionBehaviorCombo.setValue(t.getInterruptionBehavior());
        }
        if (availabilityZoneCombo != null && t.getAvailabilityZone() != null) {
            availabilityZoneCombo.setValue(t.getAvailabilityZone());
        }
        if (iamFleetRoleField != null && t.getIamFleetRole() != null) iamFleetRoleField.setText(t.getIamFleetRole());

        // Instance count — the only field the user typically tweaks per launch.
        if (instanceCountSpinner != null) {
            try { instanceCountSpinner.getValueFactory().setValue(t.getInstanceCount()); }
            catch (Exception ignored) {}
        }
        // No auto-jump to Step 5 — leave the user free to walk through each step
        // (verify / tweak fields) or skip to the end manually. The template is a
        // shortcut, not a forced fast-path.
    }

    /**
     * Re-apply the active template after async AWS data (VPCs, subnets, SGs,
     * key pairs) finishes loading. The first apply runs immediately when the
     * user picks a template, but at that point the dropdowns may still be
     * empty — selections won't stick. This second pass picks up the values
     * the moment the AWS lists arrive. Idempotent, safe to call many times.
     */
    private void reapplyTemplateAfterAsyncLoad() {
        if (activeTemplate != null) {
            applyTemplateToFields(activeTemplate);
        }
    }

    private void openSaveTemplateDialog() {
        if (vaultService == null) {
            ToastNotification.warning("Template storage not available");
            return;
        }
        com.agency.mtacontrol.model.UserWorkspace ws = currentWorkspace();
        if (ws == null) {
            ToastNotification.warning("No active user workspace");
            return;
        }

        javafx.scene.control.TextInputDialog d = new javafx.scene.control.TextInputDialog(
                activeTemplate != null ? activeTemplate.getName() : "");
        d.setTitle("Save Spot Fleet Template");
        d.setHeaderText("Save this configuration so you can re-launch with just the instance count next time.");
        d.setContentText("Template name:");
        d.initOwner(getDialogPane().getScene().getWindow());

        d.showAndWait().ifPresent(name -> {
            if (name == null || name.isBlank()) return;
            String trimmed = name.trim();
            if (ws.getSpotFleetTemplates().containsKey(trimmed)) {
                boolean ok = new ConfirmationDialog(
                        "Overwrite template?",
                        "A template named \"" + trimmed + "\" already exists. Replace it?",
                        ConfirmationDialog.ConfirmationType.WARNING, "Overwrite", "Cancel")
                        .showAndWait().orElse(false);
                if (!ok) return;
            }
            com.agency.mtacontrol.model.SpotFleetTemplate t = captureCurrentAsTemplate(trimmed);
            try {
                ws.getSpotFleetTemplates().put(trimmed, TEMPLATE_JSON.writeValueAsString(t));
                ws.setLastUsedSpotTemplate(trimmed);
                vaultService.saveUserWorkspaceAsync(
                        com.agency.mtacontrol.security.UserSession.getInstance().getUsername(), ws);
                refreshTemplateDropdown();
                templateCombo.setValue(trimmed);
                ToastNotification.success("Saved template: " + trimmed);
            } catch (Exception ex) {
                ToastNotification.error("Failed to save: " + ex.getMessage());
            }
        });
    }

    private void deleteSelectedTemplate() {
        String name = templateCombo.getValue();
        if (name == null || name.isBlank()) return;
        com.agency.mtacontrol.model.UserWorkspace ws = currentWorkspace();
        if (ws == null) return;
        boolean ok = new ConfirmationDialog(
                "Delete template?",
                "Delete the template \"" + name + "\"? This cannot be undone.",
                ConfirmationDialog.ConfirmationType.DANGER, "Delete", "Cancel")
                .showAndWait().orElse(false);
        if (!ok) return;
        ws.getSpotFleetTemplates().remove(name);
        if (name.equals(ws.getLastUsedSpotTemplate())) ws.setLastUsedSpotTemplate(null);
        vaultService.saveUserWorkspaceAsync(
                com.agency.mtacontrol.security.UserSession.getInstance().getUsername(), ws);
        refreshTemplateDropdown();
        templateCombo.setValue(null);
        activeTemplate = null;
        ToastNotification.info("Deleted template: " + name);
    }

    /** Read every wizard field and produce a serializable template snapshot. */
    private com.agency.mtacontrol.model.SpotFleetTemplate captureCurrentAsTemplate(String name) {
        com.agency.mtacontrol.model.SpotFleetTemplate t = new com.agency.mtacontrol.model.SpotFleetTemplate();
        t.setName(name);

        if (instanceTypeCombo != null) t.setInstanceType(instanceTypeCombo.getValue());

        if (amiManualRadio != null && amiManualRadio.isSelected()) {
            t.setAmiSource("manual");
            t.setAmiId(manualAmiIdField != null ? manualAmiIdField.getText() : null);
        } else {
            t.setAmiSource("list");
            // Save which tab the AMI was selected from so we can switch back
            // to it on load (otherwise the loader can't find the row).
            if (amiTabPane != null && amiTabPane.getSelectionModel().getSelectedItem() != null) {
                String tabText = amiTabPane.getSelectionModel().getSelectedItem().getText();
                if (tabText != null) {
                    if (tabText.toLowerCase().contains("quick")) t.setAmiTab("quickstart");
                    else if (tabText.toLowerCase().contains("my")) t.setAmiTab("myamis");
                    else if (tabText.toLowerCase().contains("community")) t.setAmiTab("community");
                }
            }
            if (amiTable != null && amiTable.getSelectionModel().getSelectedItem() != null) {
                AMIInfo selected = amiTable.getSelectionModel().getSelectedItem();
                t.setAmiId(selected.getId());
                t.setAmiName(selected.getName());
                t.setAmiArchitecture(selected.getArchitecture());
            }
        }

        if (vpcCombo != null && vpcCombo.getValue() != null) t.setVpcId(vpcCombo.getValue().getVpcId());
        if (subnetCombo != null && subnetCombo.getValue() != null) t.setSubnetId(subnetCombo.getValue().getSubnetId());
        if (securityGroupsList != null) {
            java.util.List<String> ids = securityGroupsList.getSelectionModel().getSelectedItems().stream()
                    .map(SecurityGroupInfo::getGroupId)
                    .collect(java.util.stream.Collectors.toList());
            t.setSecurityGroupIds(ids);
        }
        if (autoAssignPublicIpCheck != null) t.setAutoAssignPublicIp(autoAssignPublicIpCheck.isSelected());
        if (keyPairCombo != null && keyPairCombo.getValue() != null && !"None".equals(keyPairCombo.getValue())) {
            t.setKeyName(keyPairCombo.getValue());
        }
        if (secondaryIpSpinner != null && secondaryIpSpinner.getValue() != null) {
            t.setSecondaryPrivateIpCount(secondaryIpSpinner.getValue());
        }
        if (volumeSizeSpinner != null && volumeSizeSpinner.getValue() != null) {
            t.setVolumeSize(volumeSizeSpinner.getValue());
        }
        if (volumeTypeCombo != null) t.setVolumeType(volumeTypeCombo.getValue());
        if (deleteOnTerminationCheck != null) t.setDeleteOnTermination(deleteOnTerminationCheck.isSelected());

        if (maxPriceField != null) t.setMaxPrice(maxPriceField.getText());
        t.setRequestType(oneTimeRadio != null && oneTimeRadio.isSelected() ? "one-time" : "persistent");
        if (interruptionBehaviorCombo != null) t.setInterruptionBehavior(interruptionBehaviorCombo.getValue());
        if (availabilityZoneCombo != null && availabilityZoneCombo.getValue() != null
                && !"No preference".equals(availabilityZoneCombo.getValue())) {
            t.setAvailabilityZone(availabilityZoneCombo.getValue());
        }
        if (iamFleetRoleField != null && iamFleetRoleField.getText() != null) {
            String typed = iamFleetRoleField.getText().trim();
            if (!typed.isEmpty()) t.setIamFleetRole(typed);
        }
        if (instanceCountSpinner != null && instanceCountSpinner.getValue() != null) {
            t.setInstanceCount(instanceCountSpinner.getValue());
        }
        return t;
    }

    /**
     * Load AWS account ID and populate the default fleet role ARN.
     */
    private void loadAwsAccountId() {
        javafx.concurrent.Task<String> task = new javafx.concurrent.Task<>() {
            @Override
            protected String call() throws Exception {
                try (StsClient stsClient = clientFactory.createStsClient()) {
                    GetCallerIdentityResponse response = stsClient.getCallerIdentity(
                        GetCallerIdentityRequest.builder().build()
                    );
                    return response.account();
                } catch (Exception e) {
                    // If we can't get account ID, return null and let user enter manually
                    return null;
                }
            }
        };

        task.setOnSucceeded(event -> {
            awsAccountId = task.getValue();
            if (awsAccountId != null) {
                // Construct default fleet role ARN
                defaultFleetRoleArn = String.format(
                    "arn:aws:iam::%s:role/aws-ec2-spot-fleet-tagging-role",
                    awsAccountId
                );

                // Populate field with masked account ID for security
                String maskedArn = String.format(
                    "arn:aws:iam::%s:role/aws-ec2-spot-fleet-tagging-role",
                    maskAccountId(awsAccountId)
                );

                Platform.runLater(() -> {
                    iamFleetRoleField.setText(defaultFleetRoleArn);
                    iamFleetRoleField.setPromptText(maskedArn);
                });
            }
        });

        task.setOnFailed(event -> {
            // Failed to get account ID - user will need to enter manually
            Platform.runLater(() -> {
                iamFleetRoleField.setPromptText("arn:aws:iam::************:role/aws-ec2-spot-fleet-tagging-role");
            });
        });

        Thread thread = new Thread(task);
        thread.setDaemon(true);
        thread.start();
    }

    /**
     * Load availability zones from AWS dynamically.
     */
    private void loadAvailabilityZonesAsync() {
        javafx.concurrent.Task<List<String>> task = new javafx.concurrent.Task<>() {
            @Override
            protected List<String> call() throws Exception {
                return ec2Service.describeAvailabilityZones().stream()
                        .map(az -> az.zoneName())
                        .sorted()
                        .collect(Collectors.toList());
            }
        };

        task.setOnSucceeded(event -> {
            List<String> azs = task.getValue();
            Platform.runLater(() -> {
                String current = availabilityZoneCombo.getValue();
                List<String> items = new ArrayList<>();
                items.add("No preference");
                items.addAll(azs);
                availabilityZoneCombo.setItems(FXCollections.observableArrayList(items));
                if (current != null && items.contains(current)) {
                    availabilityZoneCombo.setValue(current);
                } else {
                    availabilityZoneCombo.getSelectionModel().selectFirst();
                }
            });
        });

        task.setOnFailed(event -> {
            // Keep "No preference" as the only option
        });

        Thread thread = new Thread(task);
        thread.setDaemon(true);
        thread.start();
    }

    /**
     * Mask AWS account ID for security (show only last 4 digits).
     */
    private String maskAccountId(String accountId) {
        if (accountId == null || accountId.length() < 4) {
            return "************";
        }
        String lastFour = accountId.substring(accountId.length() - 4);
        return "********" + lastFour;
    }

    /**
     * Update spot pricing information for the selected instance type.
     */
    private void updateSpotPricing(String instanceType) {
        if (instanceType == null || instanceType.isEmpty()) {
            return;
        }

        // Set loading state
        Platform.runLater(() -> {
            spotPriceLabel.setText("Loading...");
            onDemandPriceLabel.setText("Loading...");
            savingsLabel.setText("...");
        });

        // Fetch pricing asynchronously
        javafx.concurrent.Task<PricingInfo> task = new javafx.concurrent.Task<>() {
            @Override
            protected PricingInfo call() throws Exception {
                PricingInfo pricing = new PricingInfo();

                // Get on-demand price (hardcoded map for common instance types)
                pricing.onDemandPrice = getOnDemandPrice(instanceType);

                // Get current spot price from AWS
                try {
                    com.agency.mtacontrol.service.cloud.SpotInstanceService spotService =
                        new com.agency.mtacontrol.service.cloud.SpotInstanceService(clientFactory.createEc2Client());

                    List<SpotPrice> spotPrices = spotService.getSpotPriceHistory(instanceType, null, 1);

                    if (!spotPrices.isEmpty()) {
                        // Get the most recent spot price
                        SpotPrice latestPrice = spotPrices.get(0);
                        pricing.spotPrice = Double.parseDouble(latestPrice.spotPrice());
                    } else {
                        // No spot price available, estimate at 70% savings
                        pricing.spotPrice = pricing.onDemandPrice * 0.3;
                    }
                } catch (Exception e) {
                    // If we can't fetch spot price, estimate at 70% savings
                    pricing.spotPrice = pricing.onDemandPrice * 0.3;
                }

                // Calculate savings
                if (pricing.onDemandPrice > 0) {
                    pricing.savingsPercent = ((pricing.onDemandPrice - pricing.spotPrice) / pricing.onDemandPrice) * 100;
                }

                // Calculate recommended max price
                // Set to spot price + 20% margin, but cap at on-demand price
                pricing.recommendedMaxPrice = Math.min(
                    pricing.spotPrice * 1.20,
                    pricing.onDemandPrice
                );

                return pricing;
            }
        };

        task.setOnSucceeded(event -> {
            PricingInfo pricing = task.getValue();
            Platform.runLater(() -> {
                onDemandPriceLabel.setText(String.format("$%.4f/hour", pricing.onDemandPrice));
                spotPriceLabel.setText(String.format("~$%.4f/hour", pricing.spotPrice));
                savingsLabel.setText(String.format("~%.0f%%", pricing.savingsPercent));

                // Auto-set recommended max price
                maxPriceField.setText(String.format("%.4f", pricing.recommendedMaxPrice));
            });
        });

        task.setOnFailed(event -> {
            Platform.runLater(() -> {
                spotPriceLabel.setText("N/A");
                onDemandPriceLabel.setText("N/A");
                savingsLabel.setText("N/A");
            });
        });

        Thread thread = new Thread(task);
        thread.setDaemon(true);
        thread.start();
    }

    /**
     * Get on-demand price for instance type (us-east-1 pricing).
     */
    private double getOnDemandPrice(String instanceType) {
        // Pricing as of 2024 for us-east-1 region
        return switch (instanceType) {
            case "t2.micro" -> 0.0116;
            case "t2.small" -> 0.0232;
            case "t2.medium" -> 0.0464;
            case "t2.large" -> 0.0928;
            case "t3.micro" -> 0.0104;
            case "t3.small" -> 0.0208;
            case "t3.medium" -> 0.0416;
            case "t3.large" -> 0.0832;
            case "t3a.micro" -> 0.0094;
            case "t3a.small" -> 0.0188;
            case "t3a.medium" -> 0.0376;
            case "t3a.large" -> 0.0752;
            default -> 0.05; // fallback
        };
    }

    /**
     * Helper class to hold pricing information.
     */
    private static class PricingInfo {
        double onDemandPrice = 0.0;
        double spotPrice = 0.0;
        double savingsPercent = 0.0;
        double recommendedMaxPrice = 0.0;
    }

    private VBox buildStep1InstanceType() {
        VBox step = new VBox(AppTheme.SPACING_MD);
        step.setVisible(false);

        Label title = new Label("Choose Instance Type");
        title.getStyleClass().add("label-title");

        Label subtitle = new Label("Select from allowed T2/T3 instance types");
        subtitle.getStyleClass().add("label-body");

        VBox titleBox = new VBox(AppTheme.SPACING_XS, title, subtitle);

        // Instance type selection
        Label instanceTypeLabel = new Label("Instance Type *");
        StyleUtils.applyFieldLabel(instanceTypeLabel);

        instanceTypeCombo = new ComboBox<>(FXCollections.observableArrayList(ALLOWED_INSTANCE_TYPES));
        instanceTypeCombo.setPromptText("Select instance type");
        instanceTypeCombo.setMaxWidth(Double.MAX_VALUE);
        StyleUtils.applyComboBox(instanceTypeCombo);
        instanceTypeCombo.getSelectionModel().selectFirst(); // Default to t2.micro

        // Load initial pricing for default instance type
        updateSpotPricing(instanceTypeCombo.getValue());

        // Pricing info
        HBox pricingBox = new HBox(AppTheme.SPACING_XL);
        pricingBox.setPadding(new Insets(AppTheme.SPACING_MD));
        pricingBox.getStyleClass().add("section-box");

        VBox onDemandBox = new VBox(AppTheme.SPACING_XS);
        Label onDemandTitle = new Label("On-Demand Price");
        onDemandTitle.getStyleClass().add("label-caption");
        onDemandPriceLabel = new Label("$0.0116/hour");
        onDemandPriceLabel.getStyleClass().add("label-subtitle");
        onDemandBox.getChildren().addAll(onDemandTitle, onDemandPriceLabel);

        VBox spotBox = new VBox(AppTheme.SPACING_XS);
        Label spotTitle = new Label("Current Spot Price");
        spotTitle.getStyleClass().add("label-caption");
        spotPriceLabel = new Label("~$0.0035/hour");
        spotPriceLabel.getStyleClass().add("label-subtitle");
        spotPriceLabel.getStyleClass().add("text-success");
        spotBox.getChildren().addAll(spotTitle, spotPriceLabel);

        VBox savingsBox = new VBox(AppTheme.SPACING_XS);
        Label savingsTitle = new Label("Potential Savings");
        savingsTitle.getStyleClass().add("label-caption");
        savingsLabel = new Label("~70%");
        savingsLabel.getStyleClass().add("label-subtitle");
        savingsLabel.getStyleClass().add("text-success");
        savingsBox.getChildren().addAll(savingsTitle, savingsLabel);

        pricingBox.getChildren().addAll(onDemandBox, spotBox, savingsBox);

        // Add listener to update pricing when instance type changes
        instanceTypeCombo.setOnAction(e -> updateSpotPricing(instanceTypeCombo.getValue()));

        // Instance count
        Label countLabel = new Label("Instance Count *");
        StyleUtils.applyFieldLabel(countLabel);
        instanceCountSpinner = new Spinner<>(1, 1000, 1);
        instanceCountSpinner.setEditable(true);
        instanceCountSpinner.setMaxWidth(200);

        Label countHint = new Label("You can request up to 1000 instances per request");
        countHint.getStyleClass().add("label-caption");

        HBox infoBox = StyleUtils.createInfoBox(
            "Spot instances can save up to 70-90% compared to On-Demand pricing. " +
            "However, AWS can interrupt spot instances with 2-minute notice when capacity is needed."
        );

        step.getChildren().addAll(titleBox, new Separator(), instanceTypeLabel, instanceTypeCombo, countLabel, instanceCountSpinner, countHint, pricingBox, infoBox);

        return step;
    }

    private VBox buildStep2AmiSelection() {
        VBox step = new VBox(AppTheme.SPACING_MD);
        step.setVisible(false);

        Label title = new Label("Choose AMI");
        title.getStyleClass().add("label-title");

        Label subtitle = new Label("Select an Amazon Machine Image or enter an AMI ID manually");
        subtitle.getStyleClass().add("label-body");

        VBox titleBox = new VBox(AppTheme.SPACING_XS, title, subtitle);

        // --- AMI source toggle: Browse / Manual ---
        amiSourceToggle = new ToggleGroup();
        amiFromListRadio = new RadioButton("Browse AMI catalog");
        amiFromListRadio.setToggleGroup(amiSourceToggle);
        amiFromListRadio.setSelected(true);
        amiFromListRadio.getStyleClass().add("label-form-field");

        amiManualRadio = new RadioButton("Enter AMI ID manually");
        amiManualRadio.setToggleGroup(amiSourceToggle);
        amiManualRadio.getStyleClass().add("label-form-field");

        HBox sourceToggleRow = new HBox(AppTheme.SPACING_LG, amiFromListRadio, amiManualRadio);
        sourceToggleRow.setAlignment(Pos.CENTER_LEFT);

        // --- Browse section: TabPane with Quick Start / My AMIs / Community ---
        VBox browseSection = new VBox(AppTheme.SPACING_SM);

        amiTabPane = new TabPane();
        amiTabPane.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        // amiTabPane font size handled by CSS

        // Shared AMI table
        amiTable = new TableView<>();
        amiTable.setPlaceholder(new Label("Loading AMIs..."));
        amiTable.setPrefHeight(250);
        VBox.setVgrow(amiTable, Priority.ALWAYS);

        TableColumn<AMIInfo, String> idCol = new TableColumn<>("AMI ID");
        idCol.setCellValueFactory(new PropertyValueFactory<>("id"));
        idCol.setPrefWidth(130);

        TableColumn<AMIInfo, String> nameCol = new TableColumn<>("Name");
        nameCol.setCellValueFactory(new PropertyValueFactory<>("name"));
        nameCol.setPrefWidth(200);

        TableColumn<AMIInfo, String> platformCol = new TableColumn<>("Platform");
        platformCol.setCellValueFactory(new PropertyValueFactory<>("platform"));
        platformCol.setPrefWidth(80);

        TableColumn<AMIInfo, String> archCol = new TableColumn<>("Arch");
        archCol.setCellValueFactory(new PropertyValueFactory<>("architecture"));
        archCol.setPrefWidth(55);

        TableColumn<AMIInfo, String> dateCol = new TableColumn<>("Created");
        dateCol.setCellValueFactory(new PropertyValueFactory<>("creationDate"));
        dateCol.setPrefWidth(90);

        TableColumn<AMIInfo, String> ownerCol = new TableColumn<>("Owner");
        ownerCol.setCellValueFactory(new PropertyValueFactory<>("owner"));
        ownerCol.setPrefWidth(90);

        amiTable.getColumns().addAll(idCol, nameCol, platformCol, archCol, dateCol, ownerCol);
        amiTable.getSelectionModel().setSelectionMode(SelectionMode.SINGLE);

        // Search field (local filter for Quick Start / My AMIs tabs)
        amiSearchField = new TextField();
        amiSearchField.setPromptText("Filter by name or AMI ID...");
        StyleUtils.applyTextField(amiSearchField);

        // Status label
        amiStatusLabel = new Label("");
        amiStatusLabel.getStyleClass().add("label-helper");

        // Community search field + button (separate from local filter)
        TextField communitySearchField = new TextField();
        communitySearchField.setPromptText("Search community AMIs (e.g. 'centos', 'rocky', 'alma')...");
        StyleUtils.applyTextField(communitySearchField);

        Button communitySearchBtn = new Button("Search");
        StyleUtils.applyPrimaryButton(communitySearchBtn);
        communitySearchBtn.setMinWidth(80);

        HBox communitySearchRow = new HBox(AppTheme.SPACING_SM, communitySearchField, communitySearchBtn);
        communitySearchRow.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(communitySearchField, Priority.ALWAYS);

        // --- Tab: Quick Start (Amazon, Ubuntu, Debian) ---
        Tab quickStartTab = new Tab("Quick Start");
        VBox quickStartContent = new VBox(AppTheme.SPACING_SM);
        quickStartContent.setPadding(new Insets(AppTheme.SPACING_SM, 0, 0, 0));
        HBox amiTableToolbar = new com.agency.mtacontrol.ui.TableViewEnhancer<>(amiTable).buildCompactToolbar();
        quickStartContent.getChildren().addAll(amiSearchField, amiTableToolbar, amiTable, amiStatusLabel);
        quickStartTab.setContent(quickStartContent);

        // --- Tab: My AMIs ---
        Tab myAmisTab = new Tab("My AMIs");
        // Content set dynamically on tab switch

        // --- Tab: Community ---
        Tab communityTab = new Tab("Community");
        // Content set dynamically on tab switch

        amiTabPane.getTabs().addAll(quickStartTab, myAmisTab, communityTab);

        // --- Internal data lists ---
        ObservableList<AMIInfo> quickStartList = FXCollections.observableArrayList();
        ObservableList<AMIInfo> myAmisList = FXCollections.observableArrayList();
        ObservableList<AMIInfo> communityList = FXCollections.observableArrayList();

        // Tab switch handler: swap table data and search controls
        amiTabPane.getSelectionModel().selectedItemProperty().addListener((obs, oldTab, newTab) -> {
            if (newTab == quickStartTab) {
                quickStartContent.getChildren().setAll(amiSearchField, amiTable, amiStatusLabel);
                applyLocalFilter(amiSearchField, quickStartList, amiTable);
                amiStatusLabel.setText(quickStartList.size() + " AMIs");
            } else if (newTab == myAmisTab) {
                VBox myContent = new VBox(AppTheme.SPACING_SM);
                myContent.setPadding(new Insets(AppTheme.SPACING_SM, 0, 0, 0));
                myContent.getChildren().addAll(amiSearchField, amiTable, amiStatusLabel);
                myAmisTab.setContent(myContent);
                applyLocalFilter(amiSearchField, myAmisList, amiTable);
                amiStatusLabel.setText(myAmisList.isEmpty() ? "No custom AMIs found in this account" : myAmisList.size() + " AMIs");
            } else if (newTab == communityTab) {
                VBox commContent = new VBox(AppTheme.SPACING_SM);
                commContent.setPadding(new Insets(AppTheme.SPACING_SM, 0, 0, 0));
                commContent.getChildren().addAll(communitySearchRow, amiTable, amiStatusLabel);
                communityTab.setContent(commContent);
                amiTable.setItems(communityList);
                amiStatusLabel.setText(communityList.isEmpty() ? "Enter a search term to find community AMIs" : communityList.size() + " AMIs found");
            }
        });

        // Community search action
        Runnable doCommunitySearch = () -> {
            String term = communitySearchField.getText().trim();
            if (term.isEmpty()) return;
            amiTable.setPlaceholder(new Label("Searching community AMIs for '" + term + "'..."));
            amiStatusLabel.setText("Searching...");
            communitySearchBtn.setDisable(true);

            javafx.concurrent.Task<List<AMIInfo>> task = new javafx.concurrent.Task<>() {
                @Override
                protected List<AMIInfo> call() throws Exception {
                    return ec2Service.searchCommunityAMIs(term).stream()
                            .map(img -> mapImageToAMIInfo(img))
                            .collect(Collectors.toList());
                }
            };
            task.setOnSucceeded(ev -> {
                communityList.setAll(task.getValue());
                amiTable.setItems(communityList);
                amiStatusLabel.setText(communityList.size() + " community AMIs found" + (communityList.size() >= 100 ? " (limited to 100)" : ""));
                amiTable.setPlaceholder(new Label("No community AMIs found for '" + term + "'"));
                communitySearchBtn.setDisable(false);
                if (!communityList.isEmpty()) amiTable.getSelectionModel().selectFirst();
            });
            task.setOnFailed(ev -> {
                Throwable ex = task.getException();
                amiStatusLabel.setText("Search failed: " + (ex != null ? ex.getMessage() : "Unknown error"));
                amiTable.setPlaceholder(new Label("Search failed"));
                communitySearchBtn.setDisable(false);
            });
            Thread t = new Thread(task);
            t.setDaemon(true);
            t.start();
        };

        communitySearchBtn.setOnAction(e -> doCommunitySearch.run());
        communitySearchField.setOnAction(e -> doCommunitySearch.run());

        browseSection.getChildren().addAll(amiTabPane);
        VBox.setVgrow(amiTabPane, Priority.ALWAYS);

        // --- Manual AMI ID section ---
        VBox manualSection = new VBox(AppTheme.SPACING_SM);
        Label manualLabel = new Label("AMI ID *");
        StyleUtils.applyFieldLabel(manualLabel);

        manualAmiIdField = new TextField();
        manualAmiIdField.setPromptText("ami-0123456789abcdef0");
        manualAmiIdField.setMaxWidth(400);
        StyleUtils.applyTextField(manualAmiIdField);

        Label manualAmiInfoLabel = new Label("");
        manualAmiInfoLabel.getStyleClass().add("label-caption");
        manualAmiInfoLabel.setWrapText(true);

        Button validateBtn = new Button("Validate");
        StyleUtils.applySecondaryButton(validateBtn);
        validateBtn.setMinWidth(80);
        validateBtn.setOnAction(e -> {
            String amiId = manualAmiIdField.getText().trim();
            if (amiId.isEmpty() || !amiId.startsWith("ami-")) {
                manualAmiInfoLabel.setText("Please enter a valid AMI ID (starts with 'ami-')");
                manualAmiInfoLabel.setStyle("-fx-font-size: 12px; -fx-text-fill: " + AppTheme.DANGER + ";");
                return;
            }
            manualAmiInfoLabel.setText("Validating...");
            manualAmiInfoLabel.getStyleClass().addAll("font-sm","text-neutral-dark");
            validateBtn.setDisable(true);

            javafx.concurrent.Task<Image> valTask = new javafx.concurrent.Task<>() {
                @Override
                protected Image call() throws Exception {
                    return ec2Service.describeAMI(amiId);
                }
            };
            valTask.setOnSucceeded(ev -> {
                Image img = valTask.getValue();
                String info = String.format("Valid  |  %s  |  %s  |  %s  |  %s",
                        img.name() != null ? img.name() : "N/A",
                        img.platformDetails() != null ? img.platformDetails() : "Linux",
                        img.architectureAsString(),
                        img.stateAsString());
                manualAmiInfoLabel.setText(info);
                manualAmiInfoLabel.setStyle("-fx-font-size: 12px; -fx-text-fill: " + AppTheme.SUCCESS + ";");
                validateBtn.setDisable(false);
            });
            valTask.setOnFailed(ev -> {
                Throwable ex = valTask.getException();
                manualAmiInfoLabel.setText("Invalid: " + (ex != null ? ex.getMessage() : "AMI not found"));
                manualAmiInfoLabel.setStyle("-fx-font-size: 12px; -fx-text-fill: " + AppTheme.DANGER + ";");
                validateBtn.setDisable(false);
            });
            Thread t = new Thread(valTask);
            t.setDaemon(true);
            t.start();
        });

        HBox manualInputRow = new HBox(AppTheme.SPACING_SM, manualAmiIdField, validateBtn);
        manualInputRow.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(manualAmiIdField, Priority.ALWAYS);

        Label manualHint = new Label("Enter any AMI ID from any source. Click Validate to verify it exists in your region.");
        manualHint.getStyleClass().add("label-helper");
        manualHint.setWrapText(true);

        manualSection.getChildren().addAll(manualLabel, manualInputRow, manualAmiInfoLabel, manualHint);
        manualSection.setVisible(false);
        manualSection.setManaged(false);

        // --- Toggle visibility ---
        amiSourceToggle.selectedToggleProperty().addListener((obs, oldT, newT) -> {
            boolean browseMode = newT == amiFromListRadio;
            browseSection.setVisible(browseMode);
            browseSection.setManaged(browseMode);
            manualSection.setVisible(!browseMode);
            manualSection.setManaged(!browseMode);
        });

        step.getChildren().addAll(titleBox, new Separator(), sourceToggleRow, browseSection, manualSection);
        VBox.setVgrow(browseSection, Priority.ALWAYS);

        // --- Load Quick Start AMIs on init ---
        loadAMIsForTab("quickstart", quickStartList, amiTable, amiStatusLabel, amiSearchField);

        // Load My AMIs when that tab is first selected
        final boolean[] myAmisLoaded = {false};
        amiTabPane.getSelectionModel().selectedItemProperty().addListener((obs, oldTab, newTab) -> {
            if (newTab == myAmisTab && !myAmisLoaded[0]) {
                myAmisLoaded[0] = true;
                loadAMIsForTab("myamis", myAmisList, amiTable, amiStatusLabel, amiSearchField);
            }
        });

        return step;
    }

    private AMIInfo mapImageToAMIInfo(Image img) {
        String name = img.name() != null ? img.name() : "N/A";
        String desc = img.description() != null ? img.description() : "";
        if (desc.length() > 60) desc = desc.substring(0, 57) + "...";

        String dateStr = "N/A";
        if (img.creationDate() != null) {
            try {
                Instant instant = Instant.parse(img.creationDate());
                LocalDateTime ldt = LocalDateTime.ofInstant(instant, ZoneId.systemDefault());
                dateStr = ldt.format(DateTimeFormatter.ofPattern("yyyy-MM-dd"));
            } catch (Exception ignored) {}
        }

        String platform = "Linux";
        if (img.platformDetails() != null) {
            String pd = img.platformDetails().toLowerCase();
            if (pd.contains("windows")) platform = "Windows";
            else if (pd.contains("red hat")) platform = "RHEL";
            else if (pd.contains("suse")) platform = "SUSE";
        } else if (img.name() != null) {
            String n = img.name().toLowerCase();
            if (n.contains("ubuntu")) platform = "Ubuntu";
            else if (n.contains("debian")) platform = "Debian";
            else if (n.contains("amzn") || n.contains("al2023")) platform = "Amazon";
            else if (n.contains("centos")) platform = "CentOS";
            else if (n.contains("rocky")) platform = "Rocky";
        }

        String arch = img.architectureAsString() != null ? img.architectureAsString() : "x86_64";
        String owner = img.imageOwnerAlias() != null ? img.imageOwnerAlias() : shortenOwnerId(img.ownerId());

        return new AMIInfo(img.imageId(), name, desc, dateStr, owner, platform, arch);
    }

    private String shortenOwnerId(String ownerId) {
        if (ownerId == null) return "N/A";
        // Known owner IDs
        if ("099720109477".equals(ownerId)) return "Canonical";
        if ("136693071363".equals(ownerId)) return "Debian";
        if ("137112412989".equals(ownerId)) return "Amazon";
        if (ownerId.length() > 8) return ownerId.substring(0, 4) + ".." + ownerId.substring(ownerId.length() - 4);
        return ownerId;
    }

    private void loadAMIsForTab(String source, ObservableList<AMIInfo> targetList,
                                TableView<AMIInfo> table, Label statusLabel, TextField searchField) {
        table.setPlaceholder(new Label("Loading AMIs from AWS..."));
        statusLabel.setText("Loading...");

        javafx.concurrent.Task<List<AMIInfo>> task = new javafx.concurrent.Task<>() {
            @Override
            protected List<AMIInfo> call() throws Exception {
                List<Image> images = switch (source) {
                    case "quickstart" -> ec2Service.describeQuickStartAMIs();
                    case "myamis" -> ec2Service.describeMyAMIs();
                    default -> List.of();
                };
                return images.stream()
                        .map(img -> mapImageToAMIInfo(img))
                        .collect(Collectors.toList());
            }
        };

        task.setOnSucceeded(event -> {
            targetList.setAll(task.getValue());
            applyLocalFilter(searchField, targetList, table);
            statusLabel.setText(targetList.size() + " AMIs");
            table.setPlaceholder(new Label("No AMIs found"));
            if (!targetList.isEmpty()) table.getSelectionModel().selectFirst();
            // If a template was loaded, re-apply now that AMIs are listed —
            // selects the row matching the saved AMI ID.
            reapplyTemplateAfterAsyncLoad();
        });

        task.setOnFailed(event -> {
            Throwable ex = task.getException();
            statusLabel.setText("Failed: " + (ex != null ? ex.getMessage() : "Unknown error"));
            table.setPlaceholder(new Label("Failed to load AMIs"));
        });

        Thread thread = new Thread(task);
        thread.setDaemon(true);
        thread.start();
    }

    private void applyLocalFilter(TextField searchField, ObservableList<AMIInfo> sourceList, TableView<AMIInfo> table) {
        String current = searchField.getText();
        if (current == null || current.isEmpty()) {
            table.setItems(sourceList);
        } else {
            String search = current.toLowerCase();
            table.setItems(sourceList.filtered(ami ->
                    ami.getId().toLowerCase().contains(search) ||
                    ami.getName().toLowerCase().contains(search) ||
                    ami.getPlatform().toLowerCase().contains(search) ||
                    ami.getDescription().toLowerCase().contains(search)));
        }

        // Re-wire the listener (remove old, add new for current list)
        searchField.setOnKeyReleased(e -> {
            String text = searchField.getText();
            if (text == null || text.isEmpty()) {
                table.setItems(sourceList);
            } else {
                String s = text.toLowerCase();
                table.setItems(sourceList.filtered(ami ->
                        ami.getId().toLowerCase().contains(s) ||
                        ami.getName().toLowerCase().contains(s) ||
                        ami.getPlatform().toLowerCase().contains(s) ||
                        ami.getDescription().toLowerCase().contains(s)));
            }
        });
    }

    private VBox buildStep3NetworkConfig() {
        VBox step = new VBox(AppTheme.SPACING_MD);
        step.setVisible(false);

        Label title = new Label("Network Configuration");
        title.getStyleClass().add("label-title");

        Label subtitle = new Label("Configure VPC, subnet, and security settings");
        subtitle.getStyleClass().add("label-body");

        VBox titleBox = new VBox(AppTheme.SPACING_XS, title, subtitle);

        // VPC
        Label vpcLabel = new Label("VPC");
        StyleUtils.applyFieldLabel(vpcLabel);
        vpcCombo = new ComboBox<>();
        vpcCombo.setPromptText("Select VPC (loaded from AWS)");
        vpcCombo.setMaxWidth(Double.MAX_VALUE);
        StyleUtils.applyComboBox(vpcCombo);

        // Subnet
        Label subnetLabel = new Label("Subnet");
        StyleUtils.applyFieldLabel(subnetLabel);
        subnetCombo = new ComboBox<>();
        subnetCombo.setPromptText("Select Subnet");
        subnetCombo.setMaxWidth(Double.MAX_VALUE);
        StyleUtils.applyComboBox(subnetCombo);

        // Security Groups
        Label sgLabel = new Label("Security Groups");
        StyleUtils.applyFieldLabel(sgLabel);
        securityGroupsList = new ListView<>();
        securityGroupsList.setPlaceholder(new Label("No security groups available"));
        securityGroupsList.setPrefHeight(120);
        securityGroupsList.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);

        // Auto-assign public IP
        autoAssignPublicIpCheck = new CheckBox("Auto-assign Public IP");
        autoAssignPublicIpCheck.getStyleClass().add("label-body");

        // Secondary private IPs (per launched instance, attached to the primary ENI at launch).
        // Cap is set dynamically from AWSInstanceTypeLimits when instance type changes.
        Label secIpLabel = new Label("Secondary Private IPs per Instance");
        StyleUtils.applyFieldLabel(secIpLabel);
        secondaryIpSpinner = new Spinner<>(0, 5, 0);
        secondaryIpSpinner.setEditable(true);
        secondaryIpSpinner.setPrefWidth(120);
        Label secIpHelp = new Label("0 = primary IP only. Each launched instance gets this many extra private IPs auto-assigned at launch.");
        secIpHelp.getStyleClass().add("label-helper");
        secIpHelp.setWrapText(true);
        secondaryIpReadout = new Label();
        secondaryIpReadout.getStyleClass().add("label-body");
        secondaryIpReadout.setWrapText(true);

        HBox secIpRow = new HBox(AppTheme.SPACING_SM, secondaryIpSpinner);
        secIpRow.setAlignment(javafx.geometry.Pos.CENTER_LEFT);

        // Key Pair
        Label keyLabel = new Label("Key Pair (optional)");
        StyleUtils.applyFieldLabel(keyLabel);
        keyPairCombo = new ComboBox<>();
        keyPairCombo.setPromptText("Select Key Pair (loading from AWS)");
        keyPairCombo.setMaxWidth(Double.MAX_VALUE);
        StyleUtils.applyComboBox(keyPairCombo);

        // Load network data asynchronously
        loadNetworkConfigAsync(vpcCombo, subnetCombo, securityGroupsList, keyPairCombo);

        // Live updates: cap depends on instance type, readout depends on subnet + count + cap.
        Runnable refreshSecondaryIpUI = this::refreshSecondaryIpUI;
        instanceTypeCombo.valueProperty().addListener((o, a, b) -> refreshSecondaryIpUI.run());
        subnetCombo.valueProperty().addListener((o, a, b) -> refreshSecondaryIpUI.run());
        secondaryIpSpinner.valueProperty().addListener((o, a, b) -> refreshSecondaryIpUI.run());
        // instanceCountSpinner is built later (Step 5) — bind a one-shot listener once it exists.
        javafx.application.Platform.runLater(() -> {
            if (instanceCountSpinner != null) {
                instanceCountSpinner.valueProperty().addListener((o, a, b) -> refreshSecondaryIpUI.run());
            }
            refreshSecondaryIpUI.run();
        });

        step.getChildren().addAll(
            titleBox,
            new Separator(),
            vpcLabel, vpcCombo,
            subnetLabel, subnetCombo,
            sgLabel, securityGroupsList,
            autoAssignPublicIpCheck,
            new Separator(),
            secIpLabel, secIpRow, secIpHelp, secondaryIpReadout,
            new Separator(),
            keyLabel, keyPairCombo
        );

        return step;
    }

    /**
     * Recompute the secondary-IP spinner cap (from instance type limits) and the live
     * capacity readout (instances × IPs vs subnet free).
     */
    private void refreshSecondaryIpUI() {
        if (secondaryIpSpinner == null || secondaryIpReadout == null) return;

        String type = instanceTypeCombo != null ? instanceTypeCombo.getValue() : null;
        int maxSecondary = (type != null && !type.isBlank())
                ? com.agency.mtacontrol.service.cloud.AWSInstanceTypeLimits.getMaxSecondaryPrivateIps(type)
                : 5;
        // Tighten the spinner factory's max if needed.
        javafx.scene.control.SpinnerValueFactory.IntegerSpinnerValueFactory vf =
                (javafx.scene.control.SpinnerValueFactory.IntegerSpinnerValueFactory) secondaryIpSpinner.getValueFactory();
        if (vf != null && vf.getMax() != maxSecondary) {
            int current = secondaryIpSpinner.getValue() == null ? 0 : secondaryIpSpinner.getValue();
            secondaryIpSpinner.setValueFactory(new javafx.scene.control.SpinnerValueFactory.IntegerSpinnerValueFactory(
                    0, maxSecondary, Math.min(current, maxSecondary)));
        }

        int sec = secondaryIpSpinner.getValue() == null ? 0 : secondaryIpSpinner.getValue();
        int count = (instanceCountSpinner != null && instanceCountSpinner.getValue() != null)
                ? instanceCountSpinner.getValue() : 1;
        int requestedTotal = count * (1 + sec);
        SubnetInfo subnet = subnetCombo != null ? subnetCombo.getValue() : null;

        StringBuilder msg = new StringBuilder();
        msg.append(count).append(" instance(s) × (1 primary + ").append(sec).append(" secondary) = ")
                .append(requestedTotal).append(" IP(s)");
        if (subnet != null) {
            msg.append(" in ").append(subnet.getSubnetId());
            if (subnet.getAvailableIps() >= 0) {
                msg.append("  •  ").append(subnet.getAvailableIps()).append(" free");
                if (requestedTotal > subnet.getAvailableIps()) {
                    msg.append("  ⚠ subnet is short by ")
                            .append(requestedTotal - subnet.getAvailableIps()).append(" IP(s)");
                    secondaryIpReadout.setStyle("-fx-text-fill: " + AppTheme.WARNING + ";");
                } else {
                    secondaryIpReadout.setStyle("-fx-text-fill: " + AppTheme.SUCCESS + ";");
                }
            } else {
                secondaryIpReadout.setStyle("");
            }
        } else {
            msg.append("  •  select a subnet to see free-IP check");
            secondaryIpReadout.setStyle("");
        }
        if (type != null && !type.isBlank()) {
            msg.append("\n").append(type).append(" supports up to ").append(maxSecondary).append(" secondary IP(s) per ENI.");
        }
        secondaryIpReadout.setText(msg.toString());
    }

    private void loadNetworkConfigAsync(ComboBox<VPCInfo> vpcCombo, ComboBox<SubnetInfo> subnetCombo,
                                        ListView<SecurityGroupInfo> sgList, ComboBox<String> keyPairCombo) {
        // Load VPCs
        javafx.concurrent.Task<List<VPCInfo>> vpcTask = new javafx.concurrent.Task<>() {
            @Override
            protected List<VPCInfo> call() throws Exception {
                List<Vpc> vpcs = ec2Service.describeVPCs();
                return vpcs.stream()
                    .map(vpc -> {
                        String name = vpc.tags().stream()
                            .filter(tag -> "Name".equals(tag.key()))
                            .map(Tag::value)
                            .findFirst()
                            .orElse(null);
                        return new VPCInfo(vpc.vpcId(), name, vpc.cidrBlock());
                    })
                    .collect(Collectors.toList());
            }
        };

        vpcTask.setOnSucceeded(event -> {
            List<VPCInfo> vpcs = vpcTask.getValue();
            vpcCombo.setItems(FXCollections.observableArrayList(vpcs));
            if (!vpcs.isEmpty()) {
                vpcCombo.getSelectionModel().selectFirst();
            }
            // If a template was already chosen, reapply now that the list exists.
            reapplyTemplateAfterAsyncLoad();
        });

        // Load subnets when VPC changes
        vpcCombo.setOnAction(e -> {
            VPCInfo selectedVpc = vpcCombo.getValue();
            if (selectedVpc != null) {
                loadSubnetsForVpc(selectedVpc.getVpcId(), subnetCombo);
                loadSecurityGroupsForVpc(selectedVpc.getVpcId(), sgList);
            }
        });

        // Load Key Pairs
        javafx.concurrent.Task<List<String>> keyPairTask = new javafx.concurrent.Task<>() {
            @Override
            protected List<String> call() throws Exception {
                List<KeyPairInfo> keyPairs = ec2Service.describeKeyPairs();
                return keyPairs.stream()
                    .map(KeyPairInfo::keyName)
                    .collect(Collectors.toList());
            }
        };

        keyPairTask.setOnSucceeded(event -> {
            List<String> keyPairs = keyPairTask.getValue();
            keyPairs.add(0, "None");  // Add "None" option
            keyPairCombo.setItems(FXCollections.observableArrayList(keyPairs));
            keyPairCombo.getSelectionModel().selectFirst();
            reapplyTemplateAfterAsyncLoad();
        });

        keyPairTask.setOnFailed(event -> {
            keyPairCombo.setPromptText("Failed to load key pairs");
        });

        Thread vpcThread = new Thread(vpcTask);
        vpcThread.setDaemon(true);
        vpcThread.start();

        Thread keyPairThread = new Thread(keyPairTask);
        keyPairThread.setDaemon(true);
        keyPairThread.start();
    }

    private void loadSubnetsForVpc(String vpcId, ComboBox<SubnetInfo> subnetCombo) {
        javafx.concurrent.Task<List<SubnetInfo>> task = new javafx.concurrent.Task<>() {
            @Override
            protected List<SubnetInfo> call() throws Exception {
                List<Subnet> subnets = ec2Service.describeSubnets(vpcId);
                return subnets.stream()
                    .map(subnet -> {
                        String name = subnet.tags().stream()
                            .filter(tag -> "Name".equals(tag.key()))
                            .map(Tag::value)
                            .findFirst()
                            .orElse(null);
                        int free = subnet.availableIpAddressCount() != null
                                ? subnet.availableIpAddressCount() : -1;
                        return new SubnetInfo(subnet.subnetId(), name, subnet.availabilityZone(),
                                subnet.cidrBlock(), free);
                    })
                    .collect(Collectors.toList());
            }
        };

        task.setOnSucceeded(event -> {
            List<SubnetInfo> subnets = task.getValue();
            subnetCombo.setItems(FXCollections.observableArrayList(subnets));
            if (!subnets.isEmpty()) {
                subnetCombo.getSelectionModel().selectFirst();
            }
            reapplyTemplateAfterAsyncLoad();
        });

        Thread thread = new Thread(task);
        thread.setDaemon(true);
        thread.start();
    }

    private void loadSecurityGroupsForVpc(String vpcId, ListView<SecurityGroupInfo> sgList) {
        javafx.concurrent.Task<List<SecurityGroupInfo>> task = new javafx.concurrent.Task<>() {
            @Override
            protected List<SecurityGroupInfo> call() throws Exception {
                List<SecurityGroup> sgs = ec2Service.describeSecurityGroups(vpcId);
                return sgs.stream()
                    .map(sg -> new SecurityGroupInfo(sg.groupId(), sg.groupName(), sg.description()))
                    .collect(Collectors.toList());
            }
        };

        task.setOnSucceeded(event -> {
            List<SecurityGroupInfo> sgs = task.getValue();
            sgList.setItems(FXCollections.observableArrayList(sgs));
            reapplyTemplateAfterAsyncLoad();
        });

        Thread thread = new Thread(task);
        thread.setDaemon(true);
        thread.start();
    }

    private VBox buildStep4StorageConfig() {
        VBox step = new VBox(AppTheme.SPACING_MD);
        step.setVisible(false);

        Label title = new Label("Storage Configuration");
        title.getStyleClass().add("label-title");

        Label subtitle = new Label("Configure root volume settings");
        subtitle.getStyleClass().add("label-body");

        VBox titleBox = new VBox(AppTheme.SPACING_XS, title, subtitle);

        // Volume size
        Label sizeLabel = new Label("Root Volume Size (GB) *");
        StyleUtils.applyFieldLabel(sizeLabel);
        volumeSizeSpinner = new Spinner<>(8, 100, 20);
        volumeSizeSpinner.setEditable(true);
        volumeSizeSpinner.setMaxWidth(200);

        // Volume type
        Label typeLabel = new Label("Volume Type *");
        StyleUtils.applyFieldLabel(typeLabel);
        volumeTypeCombo = new ComboBox<>(FXCollections.observableArrayList("gp3", "gp2", "io2"));
        volumeTypeCombo.getSelectionModel().selectFirst();
        volumeTypeCombo.setMaxWidth(200);
        StyleUtils.applyComboBox(volumeTypeCombo);

        // Delete on termination
        deleteOnTerminationCheck = new CheckBox("Delete on Termination");
        deleteOnTerminationCheck.setSelected(true);
        deleteOnTerminationCheck.getStyleClass().add("label-body");

        HBox sizeBox = new HBox(AppTheme.SPACING_MD);
        sizeBox.setAlignment(Pos.CENTER_LEFT);
        sizeBox.getChildren().addAll(volumeSizeSpinner, new Label("GB"));

        step.getChildren().addAll(
            titleBox,
            new Separator(),
            sizeLabel, sizeBox,
            typeLabel, volumeTypeCombo,
            deleteOnTerminationCheck
        );

        return step;
    }

    private VBox buildStep5SpotOptions() {
        VBox step = new VBox(AppTheme.SPACING_MD);
        step.setVisible(false);

        Label title = new Label("Spot Instance Options");
        title.getStyleClass().add("label-title");

        Label subtitle = new Label("Configure spot-specific settings");
        subtitle.getStyleClass().add("label-body");

        VBox titleBox = new VBox(AppTheme.SPACING_XS, title, subtitle);

        // Max price
        Label maxPriceLabel = new Label("Maximum Price ($/hour) *");
        StyleUtils.applyFieldLabel(maxPriceLabel);
        maxPriceField = new TextField();
        maxPriceField.setPromptText("Auto-calculated from spot price");
        maxPriceField.setMaxWidth(200);
        StyleUtils.applyTextField(maxPriceField);

        Label maxPriceHint = new Label("Automatically set to current spot price + 20% margin. You can adjust if needed.");
        maxPriceHint.getStyleClass().add("label-caption");
        maxPriceHint.setWrapText(true);

        // Request type
        Label requestTypeLabel = new Label("Request Type *");
        StyleUtils.applyFieldLabel(requestTypeLabel);
        requestTypeGroup = new ToggleGroup();
        oneTimeRadio = new RadioButton("One-time (terminate after interruption)");
        oneTimeRadio.setToggleGroup(requestTypeGroup);
        oneTimeRadio.setSelected(true);
        oneTimeRadio.getStyleClass().add("label-body");
        persistentRadio = new RadioButton("Persistent (re-launch after interruption)");
        persistentRadio.setToggleGroup(requestTypeGroup);
        persistentRadio.getStyleClass().add("label-body");

        // Interruption behavior
        Label interruptionLabel = new Label("Interruption Behavior *");
        StyleUtils.applyFieldLabel(interruptionLabel);
        interruptionBehaviorCombo = new ComboBox<>(FXCollections.observableArrayList("terminate", "stop", "hibernate"));
        interruptionBehaviorCombo.getSelectionModel().selectFirst();
        interruptionBehaviorCombo.setMaxWidth(200);
        StyleUtils.applyComboBox(interruptionBehaviorCombo);

        // Availability Zone (loaded dynamically from AWS)
        Label azLabel = new Label("Availability Zone (optional)");
        StyleUtils.applyFieldLabel(azLabel);
        availabilityZoneCombo = new ComboBox<>(FXCollections.observableArrayList("No preference"));
        availabilityZoneCombo.getSelectionModel().selectFirst();
        availabilityZoneCombo.setMaxWidth(Double.MAX_VALUE);
        StyleUtils.applyComboBox(availabilityZoneCombo);
        loadAvailabilityZonesAsync();

        // Valid Until
        Label validUntilLabel = new Label("Valid Until (optional)");
        StyleUtils.applyFieldLabel(validUntilLabel);

        validUntilDatePicker = new DatePicker();
        validUntilDatePicker.setPromptText("Select date");
        validUntilDatePicker.setMaxWidth(200);
        StyleUtils.applyTextField((TextField) validUntilDatePicker.getEditor());

        validUntilHourSpinner = new Spinner<>(0, 23, 23);
        validUntilHourSpinner.setEditable(true);
        validUntilHourSpinner.setMaxWidth(80);

        validUntilMinuteSpinner = new Spinner<>(0, 59, 59);
        validUntilMinuteSpinner.setEditable(true);
        validUntilMinuteSpinner.setMaxWidth(80);

        HBox timeBox = new HBox(AppTheme.SPACING_SM);
        timeBox.setAlignment(Pos.CENTER_LEFT);
        timeBox.getChildren().addAll(
            validUntilDatePicker,
            new Label("at"),
            validUntilHourSpinner,
            new Label(":"),
            validUntilMinuteSpinner
        );

        Label validUntilHint = new Label("If not specified, the request will remain active indefinitely (for persistent requests)");
        validUntilHint.getStyleClass().add("label-caption");
        validUntilHint.setWrapText(true);

        HBox warningBox = StyleUtils.createWarningBox(
            "Spot instances can be interrupted by AWS with 2-minute notice. " +
            "Set your maximum price above the current spot price to reduce interruption risk."
        );

        step.getChildren().addAll(
            titleBox,
            new Separator(),
            maxPriceLabel, maxPriceField, maxPriceHint,
            requestTypeLabel, oneTimeRadio, persistentRadio,
            interruptionLabel, interruptionBehaviorCombo,
            azLabel, availabilityZoneCombo,
            validUntilLabel, timeBox, validUntilHint,
            warningBox
        );

        return step;
    }

    private void showStep(int stepIndex) {
        currentStep = stepIndex;
        for (int i = 0; i < steps.size(); i++) {
            steps.get(i).setVisible(i == stepIndex);
            steps.get(i).setManaged(i == stepIndex);
        }

        // Update step indicator
        String[] stepTitles = {
            "Instance Type", "AMI Selection", "Network Configuration",
            "Storage Configuration", "Spot Options"
        };
        stepIndicator.setText("Step " + (stepIndex + 1) + " of 5: " + stepTitles[stepIndex]);

        // Update buttons
        prevButton.setDisable(stepIndex == 0);

        if (stepIndex == steps.size() - 1) {
            nextButton.setVisible(false);
            nextButton.setManaged(false);
            launchButton.setVisible(true);
            launchButton.setManaged(true);
        } else {
            nextButton.setVisible(true);
            nextButton.setManaged(true);
            launchButton.setVisible(false);
            launchButton.setManaged(false);
        }
    }

    private void nextStep(ProgressBar progressBar) {
        if (currentStep < steps.size() - 1) {
            showStep(currentStep + 1);
            progressBar.setProgress((currentStep + 1) / 5.0);
        }
    }

    private void previousStep(ProgressBar progressBar) {
        if (currentStep > 0) {
            showStep(currentStep - 1);
            progressBar.setProgress((currentStep + 1) / 5.0);
        }
    }

    private void handleLaunch() {
        // Validate inputs
        if (instanceTypeCombo.getValue() == null) {
            showError("Please select an instance type");
            return;
        }

        if (maxPriceField.getText().isBlank()) {
            showError("Please enter a maximum price");
            return;
        }

        try {
            Double.parseDouble(maxPriceField.getText());
        } catch (NumberFormatException e) {
            showError("Invalid maximum price format");
            return;
        }

        // Build configuration
        SpotRequestConfig config = new SpotRequestConfig();
        config.setInstanceType(instanceTypeCombo.getValue());
        config.setMaxPrice(maxPriceField.getText());
        config.setInstanceCount(instanceCountSpinner.getValue());
        config.setRequestType(oneTimeRadio.isSelected() ? "one-time" : "persistent");
        config.setInterruptionBehavior(interruptionBehaviorCombo.getValue());
        config.setVolumeSize(volumeSizeSpinner.getValue());
        config.setVolumeType(volumeTypeCombo.getValue());
        config.setDeleteOnTermination(deleteOnTerminationCheck.isSelected());
        config.setAutoAssignPublicIp(autoAssignPublicIpCheck.isSelected());

        // AMI — from browse table or manual entry
        if (amiManualRadio.isSelected()) {
            String manualId = manualAmiIdField.getText().trim();
            if (manualId.isEmpty() || !manualId.startsWith("ami-")) {
                showError("Please enter a valid AMI ID (must start with 'ami-')");
                return;
            }
            config.setAmiId(manualId);
        } else {
            AMIInfo selectedAMI = amiTable.getSelectionModel().getSelectedItem();
            if (selectedAMI == null) {
                showError("Please select an AMI from the catalog");
                return;
            }
            config.setAmiId(selectedAMI.getId());
        }

        // Network
        if (vpcCombo.getValue() != null) {
            config.setVpcId(vpcCombo.getValue().getVpcId());
        }
        if (subnetCombo.getValue() != null) {
            config.setSubnetId(subnetCombo.getValue().getSubnetId());
        }

        // Secondary private IPs — validate against per-instance-type cap and
        // subnet free-IP count before submitting. AWS would reject otherwise
        // with cryptic errors (`Maximum private IP addresses per ENI exceeded`
        // or `InsufficientFreeAddressesInSubnet`); fail-fast here gives the
        // user an actionable message instead.
        int secondaryCount = secondaryIpSpinner != null && secondaryIpSpinner.getValue() != null
                ? secondaryIpSpinner.getValue() : 0;
        if (secondaryCount > 0) {
            String typeForCap = config.getInstanceType();
            int cap = com.agency.mtacontrol.service.cloud.AWSInstanceTypeLimits
                    .getMaxSecondaryPrivateIps(typeForCap);
            if (secondaryCount > cap) {
                showError(typeForCap + " supports at most " + cap
                        + " secondary IP(s) per ENI. Lower the count or pick a larger instance type.");
                return;
            }
            SubnetInfo subnet = subnetCombo.getValue();
            if (subnet != null && subnet.getAvailableIps() >= 0) {
                int needed = config.getInstanceCount() * (1 + secondaryCount);
                if (needed > subnet.getAvailableIps()) {
                    showError("Subnet " + subnet.getSubnetId() + " has only "
                            + subnet.getAvailableIps() + " free IP(s); this request needs "
                            + needed + ". Pick a larger subnet or reduce instance count / secondary IPs.");
                    return;
                }
            }
            config.setSecondaryPrivateIpCount(secondaryCount);
        }

        if (!securityGroupsList.getSelectionModel().getSelectedItems().isEmpty()) {
            List<String> sgIds = securityGroupsList.getSelectionModel().getSelectedItems().stream()
                .map(SecurityGroupInfo::getGroupId)
                .collect(Collectors.toList());
            config.setSecurityGroupIds(sgIds);
        }

        // Key Pair
        if (keyPairCombo.getValue() != null && !"None".equals(keyPairCombo.getValue())) {
            config.setKeyName(keyPairCombo.getValue());
        }

        // Availability Zone
        if (availabilityZoneCombo.getValue() != null && !"No preference".equals(availabilityZoneCombo.getValue())) {
            config.setAvailabilityZone(availabilityZoneCombo.getValue());
        }

        // Valid Until
        if (validUntilDatePicker.getValue() != null) {
            java.time.LocalTime time = java.time.LocalTime.of(
                validUntilHourSpinner.getValue(),
                validUntilMinuteSpinner.getValue()
            );
            LocalDateTime validUntil = LocalDateTime.of(validUntilDatePicker.getValue(), time);
            config.setValidUntil(validUntil);
        }

        // IAM Fleet Role ARN — required by RequestSpotFleet (Spot Fleet uses it
        // via PassRole to launch instances on the user's behalf). Two-tier
        // resolution: if the optional override field is shown and the user
        // typed something, use it; otherwise fall back to the auto-detected
        // default ARN that we built from STS GetCallerIdentity at dialog
        // open. The field is null-safe because newer layouts hide it (only
        // rendered when STS detection fails).
        String typedRole = "";
        if (iamFleetRoleField != null && iamFleetRoleField.getText() != null) {
            typedRole = iamFleetRoleField.getText().trim();
        }
        if (!typedRole.isEmpty()) {
            config.setIamFleetRole(typedRole);
        } else if (defaultFleetRoleArn != null && !defaultFleetRoleArn.isBlank()) {
            config.setIamFleetRole(defaultFleetRoleArn);
        }

        // Show confirmation dialog before launching
        if (!showLaunchConfirmation(config)) {
            return;
        }

        // Store the config and close the dialog
        this.resultConfig = config;
        setResult(config);
        close();
    }

    /**
     * Show confirmation dialog before launching spot fleet.
     */
    private boolean showLaunchConfirmation(SpotRequestConfig config) {
        Alert confirmAlert = new Alert(Alert.AlertType.CONFIRMATION);
        confirmAlert.setTitle("Confirm Spot Instance Request");
        confirmAlert.setHeaderText("Launch Spot Instance Request?");

        // Build detailed summary
        StringBuilder summary = new StringBuilder();
        summary.append("Please review your spot instance request:\n\n");
        summary.append("Instance Details:\n");
        summary.append("  • Type: ").append(config.getInstanceType()).append("\n");
        summary.append("  • Count: ").append(config.getInstanceCount()).append(" instance(s)\n");
        summary.append("  • AMI: ").append(config.getAmiId()).append("\n\n");

        summary.append("Pricing:\n");
        summary.append("  • Max Price: $").append(config.getMaxPrice()).append("/hour\n");
        summary.append("  • Request Type: ").append(config.getRequestType()).append("\n\n");

        summary.append("Storage:\n");
        summary.append("  • Volume Size: ").append(config.getVolumeSize()).append(" GB (").append(config.getVolumeType()).append(")\n\n");

        if (config.getSubnetId() != null) {
            summary.append("Network:\n");
            summary.append("  • Subnet: ").append(config.getSubnetId()).append("\n");
            if (config.getSecurityGroupIds() != null && !config.getSecurityGroupIds().isEmpty()) {
                summary.append("  • Security Groups: ").append(config.getSecurityGroupIds().size()).append(" selected\n");
            }
            summary.append("\n");
        }

        summary.append("This will create a spot instance request in your AWS account.");

        confirmAlert.setContentText(summary.toString());

        // Make it modal
        confirmAlert.initOwner(getDialogPane().getScene().getWindow());
        confirmAlert.initModality(javafx.stage.Modality.APPLICATION_MODAL);

        // Show and wait for user response
        Optional<ButtonType> result = confirmAlert.showAndWait();
        return result.isPresent() && result.get() == ButtonType.OK;
    }

    private void showError(String message) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.setTitle("Validation Error");
        alert.setHeaderText("Please fix the following issue:");
        alert.setContentText(message);

        // Make it modal and on top
        alert.initOwner(getDialogPane().getScene().getWindow());
        alert.initModality(javafx.stage.Modality.APPLICATION_MODAL);

        alert.showAndWait();
    }

    /**
     * Helper class to hold AMI information for the table.
     */
    public static class AMIInfo {
        private final String id;
        private final String name;
        private final String description;
        private final String creationDate;
        private final String owner;
        private final String platform;
        private final String architecture;

        public AMIInfo(String id, String name, String description, String creationDate,
                       String owner, String platform, String architecture) {
            this.id = id;
            this.name = name;
            this.description = description;
            this.creationDate = creationDate;
            this.owner = owner;
            this.platform = platform;
            this.architecture = architecture;
        }

        public String getId() { return id; }
        public String getName() { return name; }
        public String getDescription() { return description; }
        public String getCreationDate() { return creationDate; }
        public String getOwner() { return owner; }
        public String getPlatform() { return platform; }
        public String getArchitecture() { return architecture; }
    }

    /**
     * Helper class to hold VPC information.
     */
    public static class VPCInfo {
        private final String vpcId;
        private final String name;
        private final String cidrBlock;

        public VPCInfo(String vpcId, String name, String cidrBlock) {
            this.vpcId = vpcId;
            this.name = name;
            this.cidrBlock = cidrBlock;
        }

        public String getVpcId() { return vpcId; }
        public String getName() { return name; }
        public String getCidrBlock() { return cidrBlock; }

        @Override
        public String toString() {
            return name != null ? name + " (" + vpcId + ")" : vpcId;
        }
    }

    /**
     * Helper class to hold Subnet information.
     */
    public static class SubnetInfo {
        private final String subnetId;
        private final String name;
        private final String availabilityZone;
        private final String cidrBlock;
        /** From {@code DescribeSubnets.AvailableIpAddressCount}; -1 when unknown. */
        private final int availableIps;

        public SubnetInfo(String subnetId, String name, String availabilityZone, String cidrBlock) {
            this(subnetId, name, availabilityZone, cidrBlock, -1);
        }

        public SubnetInfo(String subnetId, String name, String availabilityZone, String cidrBlock, int availableIps) {
            this.subnetId = subnetId;
            this.name = name;
            this.availabilityZone = availabilityZone;
            this.cidrBlock = cidrBlock;
            this.availableIps = availableIps;
        }

        public String getSubnetId() { return subnetId; }
        public String getName() { return name; }
        public String getAvailabilityZone() { return availabilityZone; }
        public String getCidrBlock() { return cidrBlock; }
        public int getAvailableIps() { return availableIps; }

        @Override
        public String toString() {
            String displayName = name != null ? name : subnetId;
            return displayName + " (" + availabilityZone + " - " + cidrBlock + ")";
        }
    }

    /**
     * Helper class to hold Security Group information.
     */
    public static class SecurityGroupInfo {
        private final String groupId;
        private final String groupName;
        private final String description;

        public SecurityGroupInfo(String groupId, String groupName, String description) {
            this.groupId = groupId;
            this.groupName = groupName;
            this.description = description;
        }

        public String getGroupId() { return groupId; }
        public String getGroupName() { return groupName; }
        public String getDescription() { return description; }

        @Override
        public String toString() {
            return groupName + " (" + groupId + ")";
        }
    }
}
