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
        setPadding(new Insets(12));
        getStyleClass().add("card-flat");
        buildUI();
    }

    private void buildUI() {
        // ── Header: group name + remove ──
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

        // ── Subdomain ──
        HBox subdomainRow = new HBox(AppTheme.SPACING_SM);
        subdomainRow.setAlignment(Pos.CENTER_LEFT);
        TextField subdomainField = new TextField();
        subdomainField.textProperty().bindBidirectional(viewModel.subdomainProperty());
        subdomainField.setPromptText("e.g. mail, smtp");
        subdomainField.getStyleClass().add("styled-input");
        HBox.setHgrow(subdomainField, Priority.ALWAYS);

        Button regenBtn = new Button();
        regenBtn.setGraphic(icon(FontAwesomeSolid.DICE, 12));
        regenBtn.setTooltip(new Tooltip("Generate random subdomain"));
        regenBtn.getStyleClass().addAll("button", "button-ghost", "button-sm");
        regenBtn.setOnAction(e -> viewModel.subdomainProperty().set(
                com.agency.mtacontrol.util.RandomNameGenerator.getInstance().generate("SPF")));

        subdomainRow.getChildren().addAll(new Label("Subdomain:"), subdomainField, regenBtn);
        getChildren().add(subdomainRow);

        // ── SPF / DMARC policies ──
        HBox policyRow = new HBox(AppTheme.SPACING_MD);
        policyRow.setAlignment(Pos.CENTER_LEFT);

        ComboBox<String> spfPolicyCombo = new ComboBox<>();
        spfPolicyCombo.getItems().addAll("-all", "~all", "?all");
        spfPolicyCombo.setValue(viewModel.getSpfPolicy());
        spfPolicyCombo.valueProperty().addListener((obs, o, n) -> { if (n != null) viewModel.spfPolicyProperty().set(n); });

        ComboBox<String> dmarcPolicyCombo = new ComboBox<>();
        dmarcPolicyCombo.getItems().addAll("none", "quarantine", "reject");
        dmarcPolicyCombo.setValue(viewModel.getDmarcPolicy());
        dmarcPolicyCombo.valueProperty().addListener((obs, o, n) -> { if (n != null) viewModel.dmarcPolicyProperty().set(n); });

        policyRow.getChildren().addAll(
                new Label("SPF:"), spfPolicyCombo,
                new Label("DMARC:"), dmarcPolicyCombo);
        getChildren().add(policyRow);

        // ── DMARC email ──
        HBox emailRow = new HBox(AppTheme.SPACING_SM);
        emailRow.setAlignment(Pos.CENTER_LEFT);
        TextField emailField = new TextField();
        emailField.textProperty().bindBidirectional(viewModel.dmarcEmailProperty());
        emailField.setPromptText("rua/ruf email (optional)");
        emailField.getStyleClass().add("styled-input");
        HBox.setHgrow(emailField, Priority.ALWAYS);
        emailRow.getChildren().addAll(new Label("DMARC Email:"), emailField);
        getChildren().add(emailRow);

        // ── DNS provider cascade ──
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
                new Label("DNS:"), providerCombo,
                new Label("Account:"), accountCombo,
                new Label("Domain:"), domainCombo,
                loadingLabel);
        getChildren().add(providerRow);

        // ── Instance list ──
        Label instancesLabel = new Label("Instances:");
        instancesLabel.getStyleClass().add("label-field");
        getChildren().add(instancesLabel);

        ListView<String> instanceList = new ListView<>(viewModel.selectedInstanceIds());
        instanceList.setPrefHeight(80);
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
        Set<String> usedIds = model.spfGroups().stream()
                .flatMap(g -> g.instanceIds != null ? g.instanceIds.stream() : java.util.stream.Stream.empty())
                .collect(Collectors.toSet());

        List<String> available = model.getSelectedInstanceIds().stream()
                .filter(id -> !usedIds.contains(id))
                .collect(Collectors.toList());

        if (available.isEmpty()) {
            com.agency.mtacontrol.ui.components.ToastNotification.info("All selected instances are already assigned");
            return;
        }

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
