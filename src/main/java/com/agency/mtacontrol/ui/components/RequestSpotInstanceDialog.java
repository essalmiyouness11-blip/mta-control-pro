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
        super();
        this.clientFactory = clientFactory;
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

        // Step indicator
        stepIndicator = new Label("Step 1 of 5: Instance Type");
        stepIndicator.getStyleClass().add("label-subtitle");

        // Progress bar
        ProgressBar progressBar = new ProgressBar(0.2);
        progressBar.setMaxWidth(Double.MAX_VALUE);
        progressBar.setStyle("-fx-accent: " + AppTheme.PRIMARY + ";");

        VBox header = new VBox(AppTheme.SPACING_SM, stepIndicator, progressBar);
        header.setPadding(new Insets(AppTheme.SPACING_LG, AppTheme.SPACING_LG, AppTheme.SPACING_MD, AppTheme.SPACING_LG));
        header.getStyleClass().add("dialog-header");

        // Content area (scrollable)
        ScrollPane scrollPane = new ScrollPane();
        scrollPane.setFitToWidth(true);
        scrollPane.getStyleClass().add("scroll-transparent");
        VBox.setVgrow(scrollPane, Priority.ALWAYS);

        StackPane stepContainer = new StackPane();
        stepContainer.setPadding(new Insets(AppTheme.SPACING_LG));

        // Build all steps
        steps.add(buildStep1InstanceType());
        steps.add(buildStep2AmiSelection());
        steps.add(buildStep3NetworkConfig());
        steps.add(buildStep4StorageConfig());
        steps.add(buildStep5SpotOptions());

        stepContainer.getChildren().addAll(steps);

        scrollPane.setContent(stepContainer);

        // Footer with navigation buttons
        HBox footer = new HBox(AppTheme.SPACING_MD);
        footer.setAlignment(Pos.CENTER_RIGHT);
        footer.setPadding(new Insets(AppTheme.SPACING_LG));
        footer.getStyleClass().add("dialog-footer");

        Button cancelButton = new Button("Cancel");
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

        mainContent.getChildren().addAll(header, scrollPane, footer);
        dialogPane.setContent(mainContent);
        dialogPane.setHeaderText(null);
        dialogPane.setGraphic(null);

        // Initialize to first step (must be after buttons are created)
        showStep(0);

        // Set up result converter to properly handle dialog result
        setResultConverter(dialogButton -> resultConfig);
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
