package com.agency.mtacontrol.ui.components.iprenewal;

import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * View for a single SPF/DMARC group card. Binds all controls to a
 * {@link SpfGroupViewModel}. Simpler than {@link RdnsGroupPanelView} —
 * no hostname pattern, no domain mode selection.
 */
public class SpfGroupPanelView extends VBox {

    private final SpfGroupViewModel viewModel;
    private final IPRenewalModel model;
    private final Runnable onRemove;

    public SpfGroupPanelView(SpfGroupViewModel viewModel, IPRenewalModel model, Runnable onRemove) {
        super(AppTheme.SPACING_SM);
        this.viewModel = viewModel;
        this.model = model;
        this.onRemove = onRemove;
        setPadding(new Insets(14));
        getStyleClass().add("card");
        buildUI();
    }

    private void buildUI() {
        // ── Header: group name + remove ──
        HBox header = new HBox(AppTheme.SPACING_SM);
        header.setAlignment(Pos.CENTER_LEFT);

        TextField nameField = new TextField();
        nameField.textProperty().bindBidirectional(viewModel.groupNameProperty());
        com.agency.mtacontrol.ui.theme.StyleUtils.applyTextField(nameField);
        nameField.setPrefWidth(200);
        HBox.setHgrow(nameField, Priority.ALWAYS);

        Button removeBtn = new Button();
        removeBtn.setGraphic(icon(FontAwesomeSolid.TRASH_ALT, 12));
        removeBtn.getStyleClass().addAll("button", "button-danger", "button-sm");
        removeBtn.setTooltip(new Tooltip("Remove this group"));
        removeBtn.setOnAction(e -> onRemove.run());

        Label groupLabel = new Label("Group:");
        groupLabel.getStyleClass().add("label-field");
        header.getChildren().addAll(groupLabel, nameField, removeBtn);
        getChildren().add(header);

        // ── Subdomain ──
        HBox subdomainRow = new HBox(AppTheme.SPACING_SM);
        subdomainRow.setAlignment(Pos.CENTER_LEFT);
        TextField subdomainField = new TextField();
        subdomainField.textProperty().bindBidirectional(viewModel.subdomainProperty());
        subdomainField.setPromptText("e.g. mail, smtp");
        com.agency.mtacontrol.ui.theme.StyleUtils.applyTextField(subdomainField);
        HBox.setHgrow(subdomainField, Priority.ALWAYS);

        Button regenBtn = new Button();
        regenBtn.setGraphic(icon(FontAwesomeSolid.DICE, 12));
        regenBtn.setTooltip(new Tooltip("Generate random subdomain"));
        regenBtn.getStyleClass().addAll("button", "button-ghost", "button-sm");
        regenBtn.setOnAction(e -> viewModel.subdomainProperty().set(
                com.agency.mtacontrol.util.RandomNameGenerator.getInstance().generate("SPF")));

        Label subLabel = new Label("Subdomain:");
        subLabel.getStyleClass().add("label-field");
        subdomainRow.getChildren().addAll(subLabel, subdomainField, regenBtn);
        getChildren().add(subdomainRow);

        // ── SPF / DMARC policies ──
        HBox policyRow = new HBox(AppTheme.SPACING_MD);
        policyRow.setAlignment(Pos.CENTER_LEFT);

        ComboBox<String> spfPolicyCombo = new ComboBox<>();
        spfPolicyCombo.getItems().addAll("-all", "~all", "?all");
        spfPolicyCombo.setValue(viewModel.getSpfPolicy());
        spfPolicyCombo.valueProperty().addListener((obs, o, n) -> { if (n != null) viewModel.spfPolicyProperty().set(n); });
        com.agency.mtacontrol.ui.theme.StyleUtils.applyComboBox(spfPolicyCombo);

        ComboBox<String> dmarcPolicyCombo = new ComboBox<>();
        dmarcPolicyCombo.getItems().addAll("none", "quarantine", "reject");
        dmarcPolicyCombo.setValue(viewModel.getDmarcPolicy());
        dmarcPolicyCombo.valueProperty().addListener((obs, o, n) -> { if (n != null) viewModel.dmarcPolicyProperty().set(n); });
        com.agency.mtacontrol.ui.theme.StyleUtils.applyComboBox(dmarcPolicyCombo);

        Label spfLabel = new Label("SPF:"); spfLabel.getStyleClass().add("label-field");
        Label dmarcLabel = new Label("DMARC:"); dmarcLabel.getStyleClass().add("label-field");
        policyRow.getChildren().addAll(spfLabel, spfPolicyCombo, dmarcLabel, dmarcPolicyCombo);
        getChildren().add(policyRow);

        // ── DMARC email ──
        HBox emailRow = new HBox(AppTheme.SPACING_SM);
        emailRow.setAlignment(Pos.CENTER_LEFT);
        TextField emailField = new TextField();
        emailField.textProperty().bindBidirectional(viewModel.dmarcEmailProperty());
        emailField.setPromptText("rua/ruf email (optional)");
        com.agency.mtacontrol.ui.theme.StyleUtils.applyTextField(emailField);
        HBox.setHgrow(emailField, Priority.ALWAYS);
        Label emailLabel = new Label("DMARC Email:");
        emailLabel.getStyleClass().add("label-field");
        emailRow.getChildren().addAll(emailLabel, emailField);
        getChildren().add(emailRow);

        // ── A Records option ──
        javafx.scene.control.CheckBox addARecordsCheck = new javafx.scene.control.CheckBox("Add A records for IPs");
        addARecordsCheck.selectedProperty().bindBidirectional(viewModel.addARecordsProperty());
        addARecordsCheck.getStyleClass().add("styled-checkbox");

        HBox aRecordOptions = new HBox(AppTheme.SPACING_SM);
        aRecordOptions.setAlignment(Pos.CENTER_LEFT);
        javafx.scene.control.RadioButton allIpsRb = new javafx.scene.control.RadioButton("All IPs");
        javafx.scene.control.RadioButton customCountRb = new javafx.scene.control.RadioButton("Custom count:");
        javafx.scene.control.ToggleGroup aRecordToggle = new javafx.scene.control.ToggleGroup();
        allIpsRb.setToggleGroup(aRecordToggle);
        customCountRb.setToggleGroup(aRecordToggle);
        allIpsRb.setSelected(viewModel.allIpsForARecordsProperty().get());
        customCountRb.setSelected(!viewModel.allIpsForARecordsProperty().get());
        allIpsRb.setOnAction(e -> viewModel.allIpsForARecordsProperty().set(true));
        customCountRb.setOnAction(e -> viewModel.allIpsForARecordsProperty().set(false));

        javafx.scene.control.Spinner<Integer> aCountSpinner = new javafx.scene.control.Spinner<>(1, 100, viewModel.aRecordCountProperty().get());
        aCountSpinner.setPrefWidth(80);
        aCountSpinner.setEditable(true);
        aCountSpinner.getValueFactory().valueProperty().addListener((obs, o, n) -> viewModel.aRecordCountProperty().set(n));

        aRecordOptions.getChildren().addAll(allIpsRb, customCountRb, aCountSpinner);
        aRecordOptions.visibleProperty().bind(addARecordsCheck.selectedProperty());
        aRecordOptions.managedProperty().bind(addARecordsCheck.selectedProperty());

        // ── Wipe old records ──
        javafx.scene.control.CheckBox wipeCheck = new javafx.scene.control.CheckBox("Wipe ALL existing A & TXT records before apply");
        wipeCheck.selectedProperty().bindBidirectional(viewModel.wipeOldRecordsProperty());
        wipeCheck.getStyleClass().addAll("styled-checkbox", "label-error");

        getChildren().addAll(addARecordsCheck, aRecordOptions, wipeCheck);

        // ── DNS provider cascade ──
        DnsProviderViewModel dns = viewModel.dnsProvider();
        HBox providerRow = new HBox(AppTheme.SPACING_SM);
        providerRow.setAlignment(Pos.CENTER_LEFT);

        ComboBox<String> providerCombo = new ComboBox<>(dns.availableProviders());
        com.agency.mtacontrol.ui.theme.StyleUtils.applyComboBox(providerCombo);
        providerCombo.valueProperty().addListener((obs, o, n) -> { if (n != null) dns.setProvider(n); });
        if (dns.getSelectedProvider() != null) providerCombo.setValue(dns.getSelectedProvider());

        ComboBox<String> accountCombo = new ComboBox<>(dns.availableAccounts());
        com.agency.mtacontrol.ui.theme.StyleUtils.applyComboBox(accountCombo);
        accountCombo.valueProperty().addListener((obs, o, n) -> { if (n != null) dns.setAccount(n); });
        dns.selectedAccountProperty().addListener((obs, o, n) -> { if (n != null) accountCombo.setValue(n); });

        ComboBox<String> domainCombo = new ComboBox<>(dns.availableDomains());
        com.agency.mtacontrol.ui.theme.StyleUtils.applyComboBox(domainCombo);
        domainCombo.valueProperty().addListener((obs, o, n) -> { if (n != null) dns.setDomain(n); });
        dns.selectedDomainProperty().addListener((obs, o, n) -> { if (n != null) domainCombo.setValue(n); });

        Label loadingLabel = new Label("Loading...");
        loadingLabel.getStyleClass().add("label-caption");
        loadingLabel.visibleProperty().bind(dns.loadingProperty());
        loadingLabel.managedProperty().bind(dns.loadingProperty());

        Label dnsLabel = new Label("DNS:"); dnsLabel.getStyleClass().add("label-field");
        Label accLabel = new Label("Account:"); accLabel.getStyleClass().add("label-field");
        Label domLabel = new Label("Domain:"); domLabel.getStyleClass().add("label-field");
        providerRow.getChildren().addAll(dnsLabel, providerCombo, accLabel, accountCombo, domLabel, domainCombo, loadingLabel);
        getChildren().add(providerRow);

        // ── Instance list ──
        Label instancesLabel = new Label("Instances:");
        instancesLabel.getStyleClass().add("label-field");
        getChildren().add(instancesLabel);

        ListView<String> instanceList = new ListView<>(viewModel.selectedInstanceIds());
        instanceList.setPrefHeight(80);
        instanceList.setCellFactory(lv -> new javafx.scene.control.ListCell<>() {
            @Override
            protected void updateItem(String id, boolean empty) {
                super.updateItem(id, empty);
                if (empty || id == null) { setText(null); return; }
                String name = model.instancesData().stream()
                        .filter(r -> r.getInstanceId().equals(id))
                        .map(IPRenewalModel.InstanceRowData::getInstanceName)
                        .findFirst().orElse(id);
                setText(name + " (" + id + ")");
            }
        });
        getChildren().add(instanceList);

        HBox instanceBtns = new HBox(AppTheme.SPACING_SM);
        instanceBtns.setAlignment(Pos.CENTER_LEFT);

        Button addBtn = new Button("Add");
        addBtn.setGraphic(icon(FontAwesomeSolid.PLUS, 11));
        addBtn.getStyleClass().addAll("button", "button-ghost", "button-sm");
        addBtn.setOnAction(e -> showAddInstanceDialog());

        Button addAllBtn = new Button("Add All");
        addAllBtn.setGraphic(icon(FontAwesomeSolid.CHECK_DOUBLE, 11));
        addAllBtn.getStyleClass().addAll("button", "button-ghost", "button-sm");
        addAllBtn.setOnAction(e -> addAllUnassigned());

        Button removeInstBtn = new Button("Remove");
        removeInstBtn.setGraphic(icon(FontAwesomeSolid.MINUS, 11));
        removeInstBtn.getStyleClass().addAll("button", "button-ghost", "button-sm");
        removeInstBtn.setOnAction(e -> {
            String sel = instanceList.getSelectionModel().getSelectedItem();
            if (sel != null) viewModel.selectedInstanceIds().remove(sel);
        });

        instanceBtns.getChildren().addAll(addBtn, addAllBtn, removeInstBtn);
        getChildren().add(instanceBtns);
    }

    private void showAddInstanceDialog() {
        Set<String> usedIds = model.spfGroups().stream()
                .flatMap(g -> g.instanceIds != null ? g.instanceIds.stream() : java.util.stream.Stream.empty())
                .collect(Collectors.toSet());

        List<IPRenewalModel.InstanceRowData> available = model.instancesData().stream()
                .filter(IPRenewalModel.InstanceRowData::isSelected)
                .filter(r -> !usedIds.contains(r.getInstanceId()))
                .collect(Collectors.toList());

        if (available.isEmpty()) {
            com.agency.mtacontrol.ui.components.ToastNotification.info("All selected instances are already assigned");
            return;
        }

        javafx.scene.control.Dialog<List<String>> dialog = new javafx.scene.control.Dialog<>();
        dialog.setTitle("Add Instances to " + viewModel.getGroupName());
        dialog.setHeaderText("Select instances to add:");
        dialog.getDialogPane().getButtonTypes().addAll(
                javafx.scene.control.ButtonType.OK, javafx.scene.control.ButtonType.CANCEL);
        dialog.getDialogPane().setPrefWidth(450);

        javafx.scene.control.ListView<IPRenewalModel.InstanceRowData> listView = new javafx.scene.control.ListView<>(
                javafx.collections.FXCollections.observableArrayList(available));
        listView.setCellFactory(lv -> new javafx.scene.control.ListCell<>() {
            private final javafx.scene.control.CheckBox cb = new javafx.scene.control.CheckBox();
            @Override
            protected void updateItem(IPRenewalModel.InstanceRowData item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) { setGraphic(null); return; }
                cb.setText(item.getInstanceName() + " (" + item.getInstanceId() + ") — " + item.getIpCount() + " IPs");
                cb.setSelected(false);
                cb.setUserData(item.getInstanceId());
                setGraphic(cb);
            }
        });
        listView.setPrefHeight(250);
        dialog.getDialogPane().setContent(listView);

        dialog.setResultConverter(btn -> {
            if (btn == javafx.scene.control.ButtonType.OK) {
                java.util.ArrayList<String> selected = new java.util.ArrayList<>();
                listView.lookupAll(".check-box").forEach(n -> {
                    javafx.scene.control.CheckBox cb = (javafx.scene.control.CheckBox) n;
                    if (cb.isSelected() && cb.getUserData() instanceof String id) selected.add(id);
                });
                return selected;
            }
            return null;
        });
        dialog.showAndWait().ifPresent(ids -> { if (!ids.isEmpty()) viewModel.addInstanceIds(ids); });
    }

    private void addAllUnassigned() {
        Set<String> usedIds = model.spfGroups().stream()
                .flatMap(g -> g.instanceIds != null ? g.instanceIds.stream() : java.util.stream.Stream.empty())
                .collect(Collectors.toSet());
        List<String> available = model.getSelectedInstanceIds().stream()
                .filter(id -> !usedIds.contains(id)).collect(Collectors.toList());
        if (available.isEmpty()) com.agency.mtacontrol.ui.components.ToastNotification.info("All instances already assigned");
        else viewModel.addInstanceIds(available);
    }

    private static FontIcon icon(FontAwesomeSolid type, int size) {
        FontIcon fi = new FontIcon(type);
        fi.setIconSize(size);
        return fi;
    }
}
