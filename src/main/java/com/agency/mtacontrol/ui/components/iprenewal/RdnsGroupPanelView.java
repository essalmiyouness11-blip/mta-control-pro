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
import javafx.scene.control.RadioButton;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleGroup;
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
 * View for a single RDNS group card with chip-based instance display.
 * Binds all controls to a {@link RdnsGroupViewModel}.
 */
public class RdnsGroupPanelView extends VBox {

    private final RdnsGroupViewModel viewModel;
    private final IPRenewalModel model;
    private final Runnable onRemove;
    private final BooleanProperty expanded = new SimpleBooleanProperty(true);
    private FlowPane chipPane;
    private Label statusPill;
    private VBox body;

    public RdnsGroupPanelView(RdnsGroupViewModel viewModel, IPRenewalModel model, Runnable onRemove) {
        super(AppTheme.SPACING_SM);
        this.viewModel = viewModel;
        this.model = model;
        this.onRemove = onRemove;
        setPadding(new Insets(12, 16, 12, 16));
        setStyle(GroupCardHelpers.cardStyle());
        buildUI();
        // Refresh status pill + card border when validation changes
        viewModel.validProperty().addListener((o, a, b) -> refreshStatus());
        viewModel.validationErrorProperty().addListener((o, a, b) -> refreshStatus());
        viewModel.selectedInstanceIds().addListener((ListChangeListener<String>) c -> refreshStatus());
        refreshStatus();
    }

    private void refreshStatus() {
        if (statusPill == null) return;
        boolean hasContent = !viewModel.selectedInstanceIds().isEmpty();
        GroupCardHelpers.updateStatusPill(statusPill,
                viewModel.validProperty().get(),
                viewModel.validationErrorProperty().get(),
                hasContent);
        // Amber border when invalid
        setStyle(viewModel.validProperty().get() || !hasContent
                ? GroupCardHelpers.cardStyle()
                : GroupCardHelpers.cardWarningStyle());
    }

    private void buildUI() {
        // ── Header: chevron + icon + name + status pill + remove ──
        HBox header = new HBox(AppTheme.SPACING_SM);
        header.setAlignment(Pos.CENTER_LEFT);
        header.setPadding(new Insets(0, 0, 6, 0));

        Button chevron = GroupCardHelpers.createCollapseChevron(expanded);

        FontIcon groupIcon = new FontIcon(FontAwesomeSolid.GLOBE);
        groupIcon.setIconSize(14);
        try { groupIcon.setIconColor(javafx.scene.paint.Color.web(AppTheme.SUCCESS)); } catch (Exception ignored) {}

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

        // ── Hostname pattern ──
        HBox patternRow = formRow("Pattern:");
        TextField patternField = new TextField();
        patternField.textProperty().bindBidirectional(viewModel.hostnamePatternProperty());
        patternField.setPromptText("e.g. mail-{ip_last}");
        StyleUtils.applyTextField(patternField);
        HBox.setHgrow(patternField, Priority.ALWAYS);

        Button regenBtn = new Button();
        regenBtn.setGraphic(icon(FontAwesomeSolid.DICE, 11));
        regenBtn.setTooltip(new Tooltip("Randomize"));
        StyleUtils.applyGhostButton(regenBtn);
        regenBtn.setOnAction(e -> {
            String fresh = com.agency.mtacontrol.util.RandomNameGenerator.getInstance().generate("RDNS");
            viewModel.hostnamePatternProperty().set(fresh + "-{ip_last}");
        });
        patternRow.getChildren().addAll(patternField, regenBtn);
        body.getChildren().add(patternRow);

        // Preview hostname — monospace with muted color
        Label previewLabel = new Label();
        previewLabel.textProperty().bind(viewModel.previewHostnameBinding());
        previewLabel.setStyle("-fx-font-family: monospace; -fx-font-size: 11px; -fx-text-fill: " + AppTheme.TEXT_SECONDARY + "; -fx-padding: 0 0 0 80;");
        body.getChildren().add(previewLabel);

        // Inline validation error — shown below pattern field
        Label errorLabel = new Label();
        errorLabel.textProperty().bind(viewModel.validationErrorProperty());
        errorLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.DANGER + "; -fx-padding: 0 0 0 80;");
        errorLabel.visibleProperty().bind(viewModel.validProperty().not());
        errorLabel.managedProperty().bind(errorLabel.visibleProperty());
        body.getChildren().add(errorLabel);

        // ── Domain mode ──
        ToggleGroup domainToggle = new ToggleGroup();
        RadioButton existingRb = new RadioButton("Use existing domain");
        RadioButton createNewRb = new RadioButton("Create new DeSec domain");
        RadioButton manualRb = new RadioButton("Manual domain");
        existingRb.setToggleGroup(domainToggle);
        createNewRb.setToggleGroup(domainToggle);
        manualRb.setToggleGroup(domainToggle);
        existingRb.setStyle("-fx-font-size: 12px;");
        createNewRb.setStyle("-fx-font-size: 12px;");
        manualRb.setStyle("-fx-font-size: 12px;");

        existingRb.setSelected(viewModel.getDomainMode() == RdnsGroupViewModel.DomainMode.EXISTING);
        createNewRb.setSelected(viewModel.getDomainMode() == RdnsGroupViewModel.DomainMode.CREATE_NEW);
        manualRb.setSelected(viewModel.getDomainMode() == RdnsGroupViewModel.DomainMode.MANUAL);

        existingRb.setOnAction(e -> viewModel.domainModeProperty().set(RdnsGroupViewModel.DomainMode.EXISTING));
        createNewRb.setOnAction(e -> viewModel.domainModeProperty().set(RdnsGroupViewModel.DomainMode.CREATE_NEW));
        manualRb.setOnAction(e -> viewModel.domainModeProperty().set(RdnsGroupViewModel.DomainMode.MANUAL));

        HBox domainModeRow = new HBox(AppTheme.SPACING_MD, existingRb, createNewRb, manualRb);
        domainModeRow.setPadding(new Insets(4, 0, 4, 0));
        body.getChildren().add(domainModeRow);

        // ── DNS provider cascade (for EXISTING mode) ──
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
        if (dns.getSelectedAccount() != null) accountCombo.setValue(dns.getSelectedAccount());

        ComboBox<String> domainCombo = new ComboBox<>(dns.availableDomains());
        StyleUtils.applyComboBox(domainCombo);
        domainCombo.setPrefWidth(160);
        domainCombo.valueProperty().addListener((obs, o, n) -> { if (n != null) dns.setDomain(n); });
        dns.selectedDomainProperty().addListener((obs, o, n) -> { if (n != null) domainCombo.setValue(n); });
        if (dns.getSelectedDomain() != null) domainCombo.setValue(dns.getSelectedDomain());

        // Skeleton loading shimmer on the domain combo while accounts/domains fetch
        GroupCardHelpers.bindSkeletonToLoading(domainCombo, dns.loadingProperty());

        Label loadingLabel = new Label("Loading...");
        loadingLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.PRIMARY + ";");
        loadingLabel.visibleProperty().bind(dns.loadingProperty());
        loadingLabel.managedProperty().bind(dns.loadingProperty());

        providerRow.getChildren().addAll(
                fieldLabel("Provider:"), providerCombo,
                fieldLabel("Account:"), accountCombo,
                fieldLabel("Domain:"), domainCombo,
                loadingLabel);

        providerRow.visibleProperty().bind(viewModel.domainModeProperty().isEqualTo(RdnsGroupViewModel.DomainMode.EXISTING));
        providerRow.managedProperty().bind(providerRow.visibleProperty());
        body.getChildren().add(providerRow);

        // Error boundary for DNS provider — show inline error with Retry button
        HBox dnsErrorRow = new HBox(AppTheme.SPACING_SM);
        dnsErrorRow.setAlignment(Pos.CENTER_LEFT);
        dnsErrorRow.setPadding(new Insets(4, 0, 0, 80));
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

        // ── Create new domain field ──
        HBox createNewRow = formRow("New domain:");
        TextField newDomainField = new TextField();
        newDomainField.textProperty().bindBidirectional(viewModel.newDomainNameProperty());
        newDomainField.setPromptText("e.g. myhost");
        StyleUtils.applyTextField(newDomainField);
        newDomainField.setPrefWidth(200);
        Label dedynSuffix = new Label(".dedyn.io");
        dedynSuffix.setStyle("-fx-font-size: 12px; -fx-text-fill: " + AppTheme.TEXT_SECONDARY + ";");
        createNewRow.getChildren().addAll(newDomainField, dedynSuffix);
        createNewRow.visibleProperty().bind(viewModel.domainModeProperty().isEqualTo(RdnsGroupViewModel.DomainMode.CREATE_NEW));
        createNewRow.managedProperty().bind(createNewRow.visibleProperty());
        body.getChildren().add(createNewRow);

        // ── Manual domain field ──
        HBox manualRow = formRow("Domain:");
        TextField manualField = new TextField();
        manualField.textProperty().bindBidirectional(viewModel.manualDomainValueProperty());
        manualField.setPromptText("e.g. example.com");
        StyleUtils.applyTextField(manualField);
        HBox.setHgrow(manualField, Priority.ALWAYS);
        manualRow.getChildren().add(manualField);
        manualRow.visibleProperty().bind(viewModel.domainModeProperty().isEqualTo(RdnsGroupViewModel.DomainMode.MANUAL));
        manualRow.managedProperty().bind(manualRow.visibleProperty());
        body.getChildren().add(manualRow);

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
                "-fx-background-color: " + AppTheme.PRIMARY + "; -fx-text-fill: white; "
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

        // Chip flow pane — compact removable tags
        chipPane = new FlowPane(6, 4);
        chipPane.setPadding(new Insets(2, 0, 2, 0));
        chipPane.setMinHeight(24);
        rebuildChips();
        viewModel.selectedInstanceIds().addListener((ListChangeListener<String>) c -> rebuildChips());
        // Rebuild when instances load (names arrive after the panel was created)
        model.instancesData().addListener((ListChangeListener<IPRenewalModel.InstanceRowData>) c -> rebuildChips());
        body.getChildren().add(chipPane);
    }

    /** Rebuild chips using diff-based sync — only add/remove changed chips. */
    private void rebuildChips() {
        // Refresh the persisted label cache from live wizard data so the next
        // preset save snapshots the current names, and chips fall back to
        // cached labels when instancesData() doesn't have the id yet.
        viewModel.refreshLabelCache(model);
        GroupCardHelpers.syncChips(chipPane,
                new java.util.ArrayList<>(viewModel.selectedInstanceIds()),
                model,
                AppTheme.PRIMARY_SUBTLE,
                id -> viewModel.selectedInstanceIds().remove(id),
                "No instances assigned",
                viewModel.instanceLabelCache());
    }

    private void showAddInstanceDialog() {
        Set<String> usedIds = model.rdnsGroups().stream()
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

        // State map — tracks checkbox selection independent of cell virtualization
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
        applyDialogTheme(dialog);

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

        // Debounced filter (150ms) — avoids rebuilding the list on every keystroke
        GroupCardHelpers.debouncedTextListener(searchField, 150, text -> {
            String query = text.toLowerCase().trim();
            filteredList.setAll(available.stream()
                    .filter(r -> query.isEmpty()
                            || r.getInstanceName().toLowerCase().contains(query)
                            || r.getInstanceId().toLowerCase().contains(query))
                    .collect(Collectors.toList()));
        });

        // Toolbar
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

        dialog.showAndWait().ifPresent(ids -> {
            if (!ids.isEmpty()) viewModel.addInstanceIds(ids);
        });
    }

    private void addAllUnassigned() {
        Set<String> usedIds = model.rdnsGroups().stream()
                .flatMap(g -> g.instanceIds != null ? g.instanceIds.stream() : java.util.stream.Stream.empty())
                .collect(Collectors.toSet());
        List<String> available = model.getSelectedInstanceIds().stream()
                .filter(id -> !usedIds.contains(id))
                .collect(Collectors.toList());
        if (available.isEmpty()) {
            com.agency.mtacontrol.ui.components.ToastNotification.info("All instances already assigned");
        } else {
            viewModel.addInstanceIds(available);
        }
    }

    // ── Helpers ──

    /** Apply theme stylesheets to a Dialog so it matches the app look. */
    static void applyDialogTheme(javafx.scene.control.Dialog<?> dialog) {
        try {
            String awsCss = RdnsGroupPanelView.class.getResource("/css/aws-theme.css") != null
                    ? RdnsGroupPanelView.class.getResource("/css/aws-theme.css").toExternalForm() : null;
            String darkCss = RdnsGroupPanelView.class.getResource("/css/dark-theme.css") != null
                    ? RdnsGroupPanelView.class.getResource("/css/dark-theme.css").toExternalForm() : null;
            if (awsCss != null) dialog.getDialogPane().getStylesheets().add(awsCss);
            if (darkCss != null) dialog.getDialogPane().getStylesheets().add(darkCss);
            dialog.getDialogPane().getStyleClass().add("bg-surface");
        } catch (Exception ignored) {}
    }

    private static HBox formRow(String labelText) {
        HBox row = new HBox(AppTheme.SPACING_SM);
        row.setAlignment(Pos.CENTER_LEFT);
        Label lbl = fieldLabel(labelText);
        lbl.setMinWidth(70);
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
