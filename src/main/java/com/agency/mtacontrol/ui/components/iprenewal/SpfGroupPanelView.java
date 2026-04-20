package com.agency.mtacontrol.ui.components.iprenewal;

import com.agency.mtacontrol.ui.theme.AppTheme;
import com.agency.mtacontrol.ui.theme.StyleUtils;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.collections.FXCollections;
import javafx.collections.ListChangeListener;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * View for a single SPF/DMARC group card with chip-based instance display.
 * Binds all controls to a {@link SpfGroupViewModel}.
 */
public class SpfGroupPanelView extends VBox {

    private final SpfGroupViewModel viewModel;
    private final IPRenewalModel model;
    private final Runnable onRemove;
    private final BooleanProperty expanded = new SimpleBooleanProperty(true);
    private FlowPane chipPane;
    private Label statusPill;
    private VBox body;

    public SpfGroupPanelView(SpfGroupViewModel viewModel, IPRenewalModel model, Runnable onRemove) {
        super(AppTheme.SPACING_SM);
        this.viewModel = viewModel;
        this.model = model;
        this.onRemove = onRemove;
        setPadding(new Insets(12, 16, 12, 16));
        setStyle(GroupCardHelpers.cardStyle());
        buildUI();
        viewModel.selectedInstanceIds().addListener((ListChangeListener<String>) c -> refreshStatus());
        refreshStatus();
    }

    /** SPF validation: subdomain + domain must be set; has instances. */
    private boolean validateSpf() {
        if (viewModel.getSubdomain() == null || viewModel.getSubdomain().isBlank()) return false;
        String domain = viewModel.dnsProvider().getSelectedDomain();
        return domain != null && !domain.isBlank();
    }

    private void refreshStatus() {
        if (statusPill == null) return;
        boolean hasContent = !viewModel.selectedInstanceIds().isEmpty();
        boolean valid = validateSpf();
        String err = !hasContent ? "No instances" : !valid ? "Missing subdomain or domain" : "";
        GroupCardHelpers.updateStatusPill(statusPill, valid, err, hasContent);
        setStyle(valid || !hasContent ? GroupCardHelpers.cardStyle() : GroupCardHelpers.cardWarningStyle());
    }

    private void buildUI() {
        // ── Header: chevron + icon + name + status pill + remove ──
        HBox header = new HBox(AppTheme.SPACING_SM);
        header.setAlignment(Pos.CENTER_LEFT);
        header.setPadding(new Insets(0, 0, 6, 0));

        Button chevron = GroupCardHelpers.createCollapseChevron(expanded);

        FontIcon groupIcon = new FontIcon(FontAwesomeSolid.SHIELD_ALT);
        groupIcon.setIconSize(14);
        try { groupIcon.setIconColor(javafx.scene.paint.Color.web(AppTheme.INFO)); } catch (Exception ignored) {}

        TextField nameField = new TextField();
        nameField.textProperty().bindBidirectional(viewModel.groupNameProperty());
        StyleUtils.applyTextField(nameField);
        nameField.setPrefWidth(180);
        HBox.setHgrow(nameField, Priority.ALWAYS);
        // Inline validation on blur — highlight red if blank
        nameField.focusedProperty().addListener((o, was, now) -> {
            if (!now && (nameField.getText() == null || nameField.getText().isBlank())) {
                nameField.setStyle(nameField.getStyle() + "-fx-border-color: " + AppTheme.DANGER + ";");
            } else if (now) {
                nameField.setStyle("");
                StyleUtils.applyTextField(nameField);
            }
        });

        statusPill = GroupCardHelpers.createStatusPill();

        Button removeBtn = new Button();
        removeBtn.setGraphic(icon(FontAwesomeSolid.TRASH_ALT, 11));
        removeBtn.setStyle("-fx-background-color: transparent; -fx-cursor: hand; -fx-padding: 4;");
        removeBtn.setTooltip(new Tooltip("Remove this group"));
        removeBtn.setOnAction(e -> onRemove.run());
        removeBtn.setOnMouseEntered(ev -> removeBtn.setStyle("-fx-background-color: " + AppTheme.DANGER_BG + "; -fx-cursor: hand; -fx-padding: 4; -fx-background-radius: 4;"));
        removeBtn.setOnMouseExited(ev -> removeBtn.setStyle("-fx-background-color: transparent; -fx-cursor: hand; -fx-padding: 4;"));

        header.getChildren().addAll(chevron, groupIcon, nameField, statusPill, removeBtn);
        getChildren().add(header);

        // ── Collapsible body ──
        body = new VBox(AppTheme.SPACING_SM);
        body.visibleProperty().bind(expanded);
        body.managedProperty().bind(expanded);
        getChildren().add(body);

        // Refresh pill when fields change
        viewModel.subdomainProperty().addListener((o, a, b) -> refreshStatus());
        viewModel.dnsProvider().selectedDomainProperty().addListener((o, a, b) -> refreshStatus());

        // ── Subdomain ──
        HBox subdomainRow = formRow("Subdomain:");
        TextField subdomainField = new TextField();
        subdomainField.textProperty().bindBidirectional(viewModel.subdomainProperty());
        subdomainField.setPromptText("e.g. mail, smtp");
        StyleUtils.applyTextField(subdomainField);
        HBox.setHgrow(subdomainField, Priority.ALWAYS);

        Button regenBtn = new Button();
        regenBtn.setGraphic(icon(FontAwesomeSolid.DICE, 11));
        regenBtn.setTooltip(new Tooltip("Randomize"));
        StyleUtils.applyGhostButton(regenBtn);
        regenBtn.setOnAction(e -> viewModel.subdomainProperty().set(
                com.agency.mtacontrol.util.RandomNameGenerator.getInstance().generate("SPF")));

        subdomainRow.getChildren().addAll(subdomainField, regenBtn);
        body.getChildren().add(subdomainRow);

        // ── SPF / DMARC policies ──
        HBox policyRow = new HBox(AppTheme.SPACING_MD);
        policyRow.setAlignment(Pos.CENTER_LEFT);

        ComboBox<String> spfPolicyCombo = new ComboBox<>();
        spfPolicyCombo.getItems().addAll("-all", "~all", "?all");
        spfPolicyCombo.setValue(viewModel.getSpfPolicy());
        spfPolicyCombo.valueProperty().addListener((obs, o, n) -> { if (n != null) viewModel.spfPolicyProperty().set(n); });
        StyleUtils.applyComboBox(spfPolicyCombo);
        spfPolicyCombo.setPrefWidth(100);

        ComboBox<String> dmarcPolicyCombo = new ComboBox<>();
        dmarcPolicyCombo.getItems().addAll("none", "quarantine", "reject");
        dmarcPolicyCombo.setValue(viewModel.getDmarcPolicy());
        dmarcPolicyCombo.valueProperty().addListener((obs, o, n) -> { if (n != null) viewModel.dmarcPolicyProperty().set(n); });
        StyleUtils.applyComboBox(dmarcPolicyCombo);
        dmarcPolicyCombo.setPrefWidth(130);

        policyRow.getChildren().addAll(fieldLabel("SPF:"), spfPolicyCombo, fieldLabel("DMARC:"), dmarcPolicyCombo);
        body.getChildren().add(policyRow);

        // ── DMARC email ──
        HBox emailRow = formRow("DMARC Email:");
        TextField emailField = new TextField();
        emailField.textProperty().bindBidirectional(viewModel.dmarcEmailProperty());
        emailField.setPromptText("rua/ruf email (optional)");
        StyleUtils.applyTextField(emailField);
        HBox.setHgrow(emailField, Priority.ALWAYS);
        emailRow.getChildren().add(emailField);
        body.getChildren().add(emailRow);

        // ── A Records option ──
        javafx.scene.control.CheckBox addARecordsCheck = new javafx.scene.control.CheckBox("Add A records for IPs");
        addARecordsCheck.selectedProperty().bindBidirectional(viewModel.addARecordsProperty());
        addARecordsCheck.setStyle("-fx-font-size: 12px;");

        HBox aRecordOptions = new HBox(AppTheme.SPACING_SM);
        aRecordOptions.setAlignment(Pos.CENTER_LEFT);
        aRecordOptions.setPadding(new Insets(0, 0, 0, 20));
        javafx.scene.control.RadioButton allIpsRb = new javafx.scene.control.RadioButton("All IPs");
        javafx.scene.control.RadioButton customCountRb = new javafx.scene.control.RadioButton("Custom count:");
        allIpsRb.setStyle("-fx-font-size: 12px;");
        customCountRb.setStyle("-fx-font-size: 12px;");
        javafx.scene.control.ToggleGroup aRecordToggle = new javafx.scene.control.ToggleGroup();
        allIpsRb.setToggleGroup(aRecordToggle);
        customCountRb.setToggleGroup(aRecordToggle);
        allIpsRb.setSelected(viewModel.allIpsForARecordsProperty().get());
        customCountRb.setSelected(!viewModel.allIpsForARecordsProperty().get());
        allIpsRb.setOnAction(e -> viewModel.allIpsForARecordsProperty().set(true));
        customCountRb.setOnAction(e -> viewModel.allIpsForARecordsProperty().set(false));

        javafx.scene.control.Spinner<Integer> aCountSpinner = new javafx.scene.control.Spinner<>(1, 100, viewModel.aRecordCountProperty().get());
        aCountSpinner.setPrefWidth(75);
        aCountSpinner.setEditable(true);
        aCountSpinner.getValueFactory().valueProperty().addListener((obs, o, n) -> viewModel.aRecordCountProperty().set(n));

        aRecordOptions.getChildren().addAll(allIpsRb, customCountRb, aCountSpinner);
        aRecordOptions.visibleProperty().bind(addARecordsCheck.selectedProperty());
        aRecordOptions.managedProperty().bind(addARecordsCheck.selectedProperty());

        // Wipe checkbox moved to the step-level toolbar — it's a single global
        // toggle that applies to every group before execution, so users don't
        // have to re-confirm per group.
        body.getChildren().addAll(addARecordsCheck, aRecordOptions);

        // ── DNS provider cascade ──
        DnsProviderViewModel dns = viewModel.dnsProvider();
        HBox providerRow = new HBox(AppTheme.SPACING_SM);
        providerRow.setAlignment(Pos.CENTER_LEFT);

        ComboBox<String> providerCombo = new ComboBox<>(dns.availableProviders());
        StyleUtils.applyComboBox(providerCombo);
        providerCombo.setPrefWidth(120);
        providerCombo.valueProperty().addListener((obs, o, n) -> { if (n != null) dns.setProvider(n); });
        if (dns.getSelectedProvider() != null) providerCombo.setValue(dns.getSelectedProvider());

        ComboBox<String> accountCombo = new ComboBox<>(dns.availableAccounts());
        StyleUtils.applyComboBox(accountCombo);
        accountCombo.setPrefWidth(130);
        accountCombo.valueProperty().addListener((obs, o, n) -> { if (n != null) dns.setAccount(n); });
        dns.selectedAccountProperty().addListener((obs, o, n) -> { if (n != null) accountCombo.setValue(n); });
        // Seed the combo with the VM's current value — otherwise a restored
        // preset with a pre-selected account shows a blank combo because the
        // property change fired before the listener was attached.
        if (dns.getSelectedAccount() != null) accountCombo.setValue(dns.getSelectedAccount());

        ComboBox<String> domainCombo = new ComboBox<>(dns.availableDomains());
        StyleUtils.applyComboBox(domainCombo);
        domainCombo.setPrefWidth(160);
        domainCombo.valueProperty().addListener((obs, o, n) -> { if (n != null) dns.setDomain(n); });
        dns.selectedDomainProperty().addListener((obs, o, n) -> { if (n != null) domainCombo.setValue(n); });
        if (dns.getSelectedDomain() != null) domainCombo.setValue(dns.getSelectedDomain());

        // Skeleton shimmer while loading
        GroupCardHelpers.bindSkeletonToLoading(domainCombo, dns.loadingProperty());

        Label loadingLabel = new Label("Loading...");
        loadingLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.PRIMARY + ";");
        loadingLabel.visibleProperty().bind(dns.loadingProperty());
        loadingLabel.managedProperty().bind(dns.loadingProperty());

        providerRow.getChildren().addAll(
                fieldLabel("DNS:"), providerCombo,
                fieldLabel("Account:"), accountCombo,
                fieldLabel("Domain:"), domainCombo,
                loadingLabel);
        body.getChildren().add(providerRow);

        // Error boundary for DNS provider
        HBox dnsErrorRow = new HBox(AppTheme.SPACING_SM);
        dnsErrorRow.setAlignment(Pos.CENTER_LEFT);
        dnsErrorRow.setStyle("-fx-background-color: " + AppTheme.DANGER_BG + "; "
                + "-fx-background-radius: 6; -fx-padding: 6 10;");
        FontIcon errIcon = new FontIcon(FontAwesomeSolid.EXCLAMATION_CIRCLE);
        errIcon.setIconSize(11);
        try { errIcon.setIconColor(javafx.scene.paint.Color.web(AppTheme.DANGER)); } catch (Exception ignored) {}
        Label dnsErrLabel = new Label();
        dnsErrLabel.textProperty().bind(dns.errorMessageProperty());
        dnsErrLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.DANGER_DARK + ";");
        Button retryBtn = new Button("Retry");
        retryBtn.setGraphic(icon(FontAwesomeSolid.REDO, 10));
        StyleUtils.applyGhostButton(retryBtn);
        retryBtn.setOnAction(e -> {
            dns.errorMessageProperty().set("");
            if (dns.getSelectedAccount() != null) dns.setAccount(dns.getSelectedAccount());
        });
        dnsErrorRow.getChildren().addAll(errIcon, dnsErrLabel, retryBtn);
        dnsErrorRow.visibleProperty().bind(javafx.beans.binding.Bindings.createBooleanBinding(
                () -> {
                    String err = dns.errorMessageProperty().get();
                    return err != null && !err.isBlank();
                }, dns.errorMessageProperty()));
        dnsErrorRow.managedProperty().bind(dnsErrorRow.visibleProperty());
        body.getChildren().add(dnsErrorRow);

        // ── Instance chips ──
        HBox instanceHeader = new HBox(AppTheme.SPACING_SM);
        instanceHeader.setAlignment(Pos.CENTER_LEFT);
        instanceHeader.setPadding(new Insets(6, 0, 2, 0));

        Label instancesLabel = fieldLabel("Instances:");
        Label instanceCountBadge = new Label();
        instanceCountBadge.textProperty().bind(javafx.beans.binding.Bindings.createStringBinding(
                () -> String.valueOf(viewModel.selectedInstanceIds().size()),
                viewModel.selectedInstanceIds()));
        instanceCountBadge.setStyle(
                "-fx-background-color: " + AppTheme.INFO + "; -fx-text-fill: white; "
                + "-fx-background-radius: 10; -fx-padding: 1 6; -fx-font-size: 10px; -fx-font-weight: bold;");

        Button addBtn = new Button("Add");
        addBtn.setGraphic(icon(FontAwesomeSolid.PLUS, 10));
        StyleUtils.applyGhostButton(addBtn);
        addBtn.setOnAction(e -> showAddInstanceDialog());

        Button addAllBtn = new Button("All");
        addAllBtn.setGraphic(icon(FontAwesomeSolid.CHECK_DOUBLE, 10));
        StyleUtils.applyGhostButton(addAllBtn);
        addAllBtn.setOnAction(e -> addAllUnassigned());

        HBox spacer = new HBox();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        instanceHeader.getChildren().addAll(instancesLabel, instanceCountBadge, spacer, addBtn, addAllBtn);
        body.getChildren().add(instanceHeader);

        // Chip flow pane
        chipPane = new FlowPane(6, 4);
        chipPane.setPadding(new Insets(2, 0, 2, 0));
        chipPane.setMinHeight(24);
        rebuildChips();
        viewModel.selectedInstanceIds().addListener((ListChangeListener<String>) c -> rebuildChips());
        // Rebuild when instances load (names arrive after the panel was created)
        model.instancesData().addListener((ListChangeListener<IPRenewalModel.InstanceRowData>) c -> rebuildChips());
        body.getChildren().add(chipPane);
    }

    private void rebuildChips() {
        // Refresh the cache from live data so saved presets carry forward the
        // latest names next time the user hits "Save preset".
        viewModel.refreshLabelCache(model);
        GroupCardHelpers.syncChips(chipPane,
                new java.util.ArrayList<>(viewModel.selectedInstanceIds()),
                model,
                AppTheme.INFO_BG,
                id -> viewModel.selectedInstanceIds().remove(id),
                "No instances assigned",
                viewModel.instanceLabelCache());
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

        Map<String, javafx.beans.property.BooleanProperty> selectionState = new LinkedHashMap<>();
        for (IPRenewalModel.InstanceRowData row : available) {
            selectionState.put(row.getInstanceId(), new javafx.beans.property.SimpleBooleanProperty(false));
        }

        javafx.scene.control.Dialog<List<String>> dialog = new javafx.scene.control.Dialog<>();
        dialog.setTitle("Add Instances — " + viewModel.getGroupName());
        dialog.setHeaderText(null);
        dialog.getDialogPane().getButtonTypes().addAll(
                javafx.scene.control.ButtonType.OK, javafx.scene.control.ButtonType.CANCEL);
        dialog.getDialogPane().setPrefWidth(460);
        RdnsGroupPanelView.applyDialogTheme(dialog);

        // Search filter
        TextField searchField = new TextField();
        searchField.setPromptText("Search instances...");
        StyleUtils.applyTextField(searchField);

        javafx.collections.ObservableList<IPRenewalModel.InstanceRowData> filteredList =
                FXCollections.observableArrayList(available);

        ListView<IPRenewalModel.InstanceRowData> listView = new ListView<>(filteredList);
        listView.setCellFactory(lv -> new javafx.scene.control.ListCell<>() {
            private final javafx.scene.control.CheckBox cb = new javafx.scene.control.CheckBox();
            @Override
            protected void updateItem(IPRenewalModel.InstanceRowData item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) { setGraphic(null); setText(null); return; }
                cb.setText(item.getInstanceName() + "  (" + item.getIpCount() + " IPs)");
                cb.setStyle("-fx-font-size: 12px;");
                cb.selectedProperty().unbind();
                cb.selectedProperty().bindBidirectional(selectionState.get(item.getInstanceId()));
                setGraphic(cb);
            }
        });
        listView.setPrefHeight(240);
        listView.setFixedCellSize(32);

        // Debounced filter (150ms)
        GroupCardHelpers.debouncedTextListener(searchField, 150, text -> {
            String query = text.toLowerCase().trim();
            filteredList.setAll(available.stream()
                    .filter(r -> query.isEmpty()
                            || r.getInstanceName().toLowerCase().contains(query)
                            || r.getInstanceId().toLowerCase().contains(query))
                    .collect(Collectors.toList()));
        });

        Button selectAll = new Button("Select All");
        selectAll.setGraphic(icon(FontAwesomeSolid.CHECK_DOUBLE, 10));
        StyleUtils.applyGhostButton(selectAll);
        selectAll.setOnAction(e -> selectionState.values().forEach(bp -> bp.set(true)));

        Button deselectAll = new Button("Clear");
        deselectAll.setGraphic(icon(FontAwesomeSolid.SQUARE, 10));
        StyleUtils.applyGhostButton(deselectAll);
        deselectAll.setOnAction(e -> selectionState.values().forEach(bp -> bp.set(false)));

        Label countLabel = new Label(available.size() + " available");
        countLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.TEXT_SECONDARY + ";");

        HBox toolbar = new HBox(AppTheme.SPACING_SM, selectAll, deselectAll, new HBox() {{ HBox.setHgrow(this, Priority.ALWAYS); }}, countLabel);
        toolbar.setAlignment(Pos.CENTER_LEFT);

        VBox content = new VBox(AppTheme.SPACING_SM, searchField, toolbar, listView);
        content.setPadding(new Insets(8));
        dialog.getDialogPane().setContent(content);

        dialog.setResultConverter(btn -> {
            if (btn == javafx.scene.control.ButtonType.OK) {
                return selectionState.entrySet().stream()
                        .filter(e -> e.getValue().get())
                        .map(Map.Entry::getKey)
                        .collect(Collectors.toList());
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

    // ── Helpers ──

    private static HBox formRow(String labelText) {
        HBox row = new HBox(AppTheme.SPACING_SM);
        row.setAlignment(Pos.CENTER_LEFT);
        Label lbl = fieldLabel(labelText);
        lbl.setMinWidth(90);
        row.getChildren().add(lbl);
        return row;
    }

    private static Label fieldLabel(String text) {
        Label lbl = new Label(text);
        lbl.setStyle("-fx-font-size: 12px; -fx-font-weight: 600; -fx-text-fill: " + AppTheme.TEXT_SECONDARY + ";");
        return lbl;
    }

    private static FontIcon icon(FontAwesomeSolid type, int size) {
        FontIcon fi = new FontIcon(type);
        fi.setIconSize(size);
        return fi;
    }
}
