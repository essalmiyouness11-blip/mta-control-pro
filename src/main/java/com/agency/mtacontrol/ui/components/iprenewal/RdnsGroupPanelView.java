package com.agency.mtacontrol.ui.components.iprenewal;

import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.RadioButton;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * View for a single RDNS group card. Binds all controls to a
 * {@link RdnsGroupViewModel}. The DNS provider combos are bound to
 * the VM's embedded {@link DnsProviderViewModel}.
 *
 * <p>This is the extracted + MVVM-ified version of the old wizard's
 * {@code RdnsGroupPanel} inner class (~650 lines). The View owns layout
 * and event wiring; the ViewModel owns state and validation.
 */
public class RdnsGroupPanelView extends VBox {

    private final RdnsGroupViewModel viewModel;
    private final IPRenewalModel model;
    private final Runnable onRemove;

    public RdnsGroupPanelView(RdnsGroupViewModel viewModel, IPRenewalModel model, Runnable onRemove) {
        super(AppTheme.SPACING_SM);
        this.viewModel = viewModel;
        this.model = model;
        this.onRemove = onRemove;
        setPadding(new Insets(12));
        getStyleClass().add("card-flat");
        buildUI();
    }

    private void buildUI() {
        // ── Header: group name + remove button ──
        HBox header = new HBox(AppTheme.SPACING_SM);
        header.setAlignment(Pos.CENTER_LEFT);

        TextField nameField = new TextField();
        nameField.textProperty().bindBidirectional(viewModel.groupNameProperty());
        nameField.getStyleClass().add("styled-input");
        nameField.setPrefWidth(200);
        HBox.setHgrow(nameField, Priority.ALWAYS);

        Button removeBtn = new Button();
        removeBtn.setGraphic(icon(FontAwesomeSolid.TRASH_ALT, 12));
        removeBtn.getStyleClass().addAll("button", "button-danger", "button-sm");
        removeBtn.setTooltip(new Tooltip("Remove this group"));
        removeBtn.setOnAction(e -> onRemove.run());

        header.getChildren().addAll(new Label("Group:"), nameField, removeBtn);
        getChildren().add(header);

        // ── Hostname pattern ──
        HBox patternRow = new HBox(AppTheme.SPACING_SM);
        patternRow.setAlignment(Pos.CENTER_LEFT);
        TextField patternField = new TextField();
        patternField.textProperty().bindBidirectional(viewModel.hostnamePatternProperty());
        patternField.setPromptText("e.g. mail-{ip_last}");
        patternField.getStyleClass().add("styled-input");
        HBox.setHgrow(patternField, Priority.ALWAYS);

        Button regenBtn = new Button();
        regenBtn.setGraphic(icon(FontAwesomeSolid.DICE, 12));
        regenBtn.setTooltip(new Tooltip("Generate random hostname pattern"));
        regenBtn.getStyleClass().addAll("button", "button-ghost", "button-sm");
        regenBtn.setOnAction(e -> {
            String fresh = com.agency.mtacontrol.util.RandomNameGenerator.getInstance().generate("RDNS");
            viewModel.hostnamePatternProperty().set(fresh + "-{ip_last}");
        });

        patternRow.getChildren().addAll(new Label("Pattern:"), patternField, regenBtn);
        getChildren().add(patternRow);

        // Preview hostname
        Label previewLabel = new Label();
        previewLabel.textProperty().bind(viewModel.previewHostnameBinding());
        previewLabel.getStyleClass().addAll("label-helper", "mono");
        getChildren().add(previewLabel);

        // Validation error
        Label errorLabel = new Label();
        errorLabel.textProperty().bind(viewModel.validationErrorProperty());
        errorLabel.setStyle("-fx-text-fill: " + AppTheme.DANGER + "; -fx-font-size: 11px;");
        errorLabel.visibleProperty().bind(viewModel.validProperty().not());
        errorLabel.managedProperty().bind(errorLabel.visibleProperty());
        getChildren().add(errorLabel);

        // ── Domain mode ──
        ToggleGroup domainToggle = new ToggleGroup();
        RadioButton existingRb = new RadioButton("Use existing domain");
        RadioButton createNewRb = new RadioButton("Create new DeSec domain");
        RadioButton manualRb = new RadioButton("Manual domain");
        existingRb.setToggleGroup(domainToggle);
        createNewRb.setToggleGroup(domainToggle);
        manualRb.setToggleGroup(domainToggle);

        // Bind radio buttons to VM domain mode
        existingRb.setSelected(viewModel.getDomainMode() == RdnsGroupViewModel.DomainMode.EXISTING);
        createNewRb.setSelected(viewModel.getDomainMode() == RdnsGroupViewModel.DomainMode.CREATE_NEW);
        manualRb.setSelected(viewModel.getDomainMode() == RdnsGroupViewModel.DomainMode.MANUAL);

        existingRb.setOnAction(e -> viewModel.domainModeProperty().set(RdnsGroupViewModel.DomainMode.EXISTING));
        createNewRb.setOnAction(e -> viewModel.domainModeProperty().set(RdnsGroupViewModel.DomainMode.CREATE_NEW));
        manualRb.setOnAction(e -> viewModel.domainModeProperty().set(RdnsGroupViewModel.DomainMode.MANUAL));

        HBox domainModeRow = new HBox(AppTheme.SPACING_MD, existingRb, createNewRb, manualRb);
        getChildren().add(domainModeRow);

        // ── DNS provider cascade (for EXISTING mode) ──
        DnsProviderViewModel dns = viewModel.dnsProvider();

        HBox providerRow = new HBox(AppTheme.SPACING_SM);
        providerRow.setAlignment(Pos.CENTER_LEFT);

        ComboBox<String> providerCombo = new ComboBox<>(dns.availableProviders());
        providerCombo.valueProperty().addListener((obs, o, n) -> { if (n != null) dns.setProvider(n); });
        if (dns.getSelectedProvider() != null) providerCombo.setValue(dns.getSelectedProvider());

        ComboBox<String> accountCombo = new ComboBox<>(dns.availableAccounts());
        accountCombo.valueProperty().addListener((obs, o, n) -> { if (n != null) dns.setAccount(n); });
        dns.selectedAccountProperty().addListener((obs, o, n) -> { if (n != null) accountCombo.setValue(n); });

        ComboBox<String> domainCombo = new ComboBox<>(dns.availableDomains());
        domainCombo.valueProperty().addListener((obs, o, n) -> { if (n != null) dns.setDomain(n); });
        dns.selectedDomainProperty().addListener((obs, o, n) -> { if (n != null) domainCombo.setValue(n); });

        Label loadingLabel = new Label("Loading...");
        loadingLabel.getStyleClass().add("label-caption");
        loadingLabel.visibleProperty().bind(dns.loadingProperty());
        loadingLabel.managedProperty().bind(dns.loadingProperty());

        providerRow.getChildren().addAll(
                new Label("Provider:"), providerCombo,
                new Label("Account:"), accountCombo,
                new Label("Domain:"), domainCombo,
                loadingLabel);

        // Show/hide based on domain mode
        providerRow.visibleProperty().bind(viewModel.domainModeProperty().isEqualTo(RdnsGroupViewModel.DomainMode.EXISTING));
        providerRow.managedProperty().bind(providerRow.visibleProperty());
        getChildren().add(providerRow);

        // ── Create new domain field ──
        HBox createNewRow = new HBox(AppTheme.SPACING_SM);
        createNewRow.setAlignment(Pos.CENTER_LEFT);
        TextField newDomainField = new TextField();
        newDomainField.textProperty().bindBidirectional(viewModel.newDomainNameProperty());
        newDomainField.setPromptText("e.g. myhost");
        Label dedynSuffix = new Label(".dedyn.io");
        dedynSuffix.getStyleClass().add("label-caption");
        createNewRow.getChildren().addAll(new Label("New domain:"), newDomainField, dedynSuffix);
        createNewRow.visibleProperty().bind(viewModel.domainModeProperty().isEqualTo(RdnsGroupViewModel.DomainMode.CREATE_NEW));
        createNewRow.managedProperty().bind(createNewRow.visibleProperty());
        getChildren().add(createNewRow);

        // ── Manual domain field ──
        HBox manualRow = new HBox(AppTheme.SPACING_SM);
        manualRow.setAlignment(Pos.CENTER_LEFT);
        TextField manualField = new TextField();
        manualField.textProperty().bindBidirectional(viewModel.manualDomainValueProperty());
        manualField.setPromptText("e.g. example.com");
        manualRow.getChildren().addAll(new Label("Domain:"), manualField);
        manualRow.visibleProperty().bind(viewModel.domainModeProperty().isEqualTo(RdnsGroupViewModel.DomainMode.MANUAL));
        manualRow.managedProperty().bind(manualRow.visibleProperty());
        getChildren().add(manualRow);

        // ── Instance list ──
        Label instancesLabel = new Label("Instances in this group:");
        instancesLabel.getStyleClass().add("label-field");
        getChildren().add(instancesLabel);

        ListView<String> instanceList = new ListView<>(viewModel.selectedInstanceIds());
        instanceList.setPrefHeight(100);
        getChildren().add(instanceList);

        HBox instanceBtns = new HBox(AppTheme.SPACING_SM);
        instanceBtns.setAlignment(Pos.CENTER_LEFT);

        Button addBtn = new Button("Add");
        addBtn.setGraphic(icon(FontAwesomeSolid.PLUS, 11));
        addBtn.getStyleClass().addAll("button", "button-ghost", "button-sm");
        addBtn.setOnAction(e -> showAddInstanceDialog());

        Button removeInstBtn = new Button("Remove");
        removeInstBtn.setGraphic(icon(FontAwesomeSolid.MINUS, 11));
        removeInstBtn.getStyleClass().addAll("button", "button-ghost", "button-sm");
        removeInstBtn.setOnAction(e -> {
            String sel = instanceList.getSelectionModel().getSelectedItem();
            if (sel != null) viewModel.selectedInstanceIds().remove(sel);
        });

        instanceBtns.getChildren().addAll(addBtn, removeInstBtn);
        getChildren().add(instanceBtns);
    }

    private void showAddInstanceDialog() {
        // Collect all instance IDs already assigned to any RDNS group
        Set<String> usedIds = model.rdnsGroups().stream()
                .flatMap(g -> {
                    // Find ViewModel for this config — match by name
                    // For now, use selectedInstanceIds directly from config
                    return g.instanceIds != null ? g.instanceIds.stream() : java.util.stream.Stream.empty();
                })
                .collect(Collectors.toSet());

        // Available = selected in step 1 AND not assigned to any group
        List<String> available = model.getSelectedInstanceIds().stream()
                .filter(id -> !usedIds.contains(id))
                .collect(Collectors.toList());

        if (available.isEmpty()) {
            com.agency.mtacontrol.ui.components.ToastNotification.info("All selected instances are already assigned to groups");
            return;
        }

        // Simple choice dialog
        javafx.scene.control.ChoiceDialog<String> dialog = new javafx.scene.control.ChoiceDialog<>(available.get(0), available);
        dialog.setTitle("Add Instance");
        dialog.setHeaderText("Select an instance to add to " + viewModel.getGroupName());
        dialog.showAndWait().ifPresent(id -> viewModel.addInstanceIds(List.of(id)));
    }

    private static FontIcon icon(FontAwesomeSolid type, int size) {
        FontIcon fi = new FontIcon(type);
        fi.setIconSize(size);
        return fi;
    }
}
