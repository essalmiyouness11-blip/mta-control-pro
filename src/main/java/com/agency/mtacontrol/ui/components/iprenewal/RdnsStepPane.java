package com.agency.mtacontrol.ui.components.iprenewal;

import com.agency.mtacontrol.security.VaultService;
import com.agency.mtacontrol.ui.components.ToastNotification;
import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Step 2: RDNS Configuration. Container that holds an enable checkbox, a
 * scrollable list of {@link RdnsGroupPanelView} cards, and a toolbar with
 * Add/Auto-group/Regenerate/Save buttons.
 *
 * <p>Listens to {@link IPRenewalModel#rdnsGroups()} and creates/removes
 * panel views dynamically.
 */
public class RdnsStepPane {

    private final IPRenewalModel model;
    private final VaultService vaultService;
    private final VBox root;
    private final VBox groupsContainer;
    private final List<RdnsGroupPanelView> panelViews = new ArrayList<>();

    public RdnsStepPane(IPRenewalModel model, VaultService vaultService) {
        this.model = model;
        this.vaultService = vaultService;
        this.groupsContainer = new VBox(AppTheme.SPACING_MD);
        this.root = buildContent();

        // Sync panel views to model's group list
        rebuildPanels();
        model.rdnsGroups().addListener((javafx.collections.ListChangeListener<IPRenewalModel.RdnsGroupConfig>)
                c -> rebuildPanels());
    }

    public Node getContent() { return root; }

    public Supplier<Boolean> getValidator() {
        return () -> {
            if (!model.rdnsEnabledProperty().get()) return true;
            if (model.rdnsGroups().isEmpty()) {
                ToastNotification.warning("Add at least one RDNS group");
                return false;
            }
            return true;
        };
    }

    /** Returns toolbar buttons for the WizardDialog step toolbar. */
    public Node[] getToolbarButtons() {
        Button addBtn = new Button("Add Group");
        addBtn.setGraphic(icon(FontAwesomeSolid.PLUS));
        com.agency.mtacontrol.ui.theme.StyleUtils.applyPrimaryButton(addBtn);
        addBtn.setOnAction(e -> {
            String name = "RDNS " + (model.rdnsGroups().size() + 1);
            IPRenewalModel.RdnsGroupConfig cfg = new IPRenewalModel.RdnsGroupConfig();
            cfg.name = name;
            cfg.hostnamePattern = com.agency.mtacontrol.util.RandomNameGenerator.getInstance().generate("RDNS") + "-{ip_last}";
            model.rdnsGroups().add(cfg);
        });

        Button autoGroupBtn = new Button("Auto-Group");
        autoGroupBtn.setGraphic(icon(FontAwesomeSolid.MAGIC));
        com.agency.mtacontrol.ui.theme.StyleUtils.applySecondaryButton(autoGroupBtn);
        autoGroupBtn.setOnAction(e -> autoGroup());

        Button regenBtn = new Button("Regenerate Names");
        regenBtn.setGraphic(icon(FontAwesomeSolid.SYNC_ALT));
        com.agency.mtacontrol.ui.theme.StyleUtils.applySecondaryButton(regenBtn);
        regenBtn.setTooltip(new javafx.scene.control.Tooltip("Generate fresh random hostnames for all RDNS groups"));
        regenBtn.setOnAction(e -> {
            var gen = com.agency.mtacontrol.util.RandomNameGenerator.getInstance();
            for (IPRenewalModel.RdnsGroupConfig g : model.rdnsGroups()) {
                g.hostnamePattern = gen.generate("RDNS") + "-{ip_last}";
            }
            rebuildPanels();
            ToastNotification.success("Regenerated RDNS hostnames");
        });

        Button saveBtn = new Button("Save");
        saveBtn.setGraphic(icon(FontAwesomeSolid.SAVE));
        com.agency.mtacontrol.ui.theme.StyleUtils.applyAccentButton(saveBtn);
        saveBtn.setOnAction(e -> {
            syncViewModelsToModel();
            model.saveRdnsGroupsToVault(vaultService);
            ToastNotification.success("RDNS groups saved");
        });

        return new Node[]{ addBtn, autoGroupBtn, regenBtn, saveBtn };
    }

    private static FontIcon icon(FontAwesomeSolid type) {
        FontIcon fi = new FontIcon(type);
        fi.setIconSize(12);
        return fi;
    }

    /**
     * Auto-group: distribute all selected instances evenly across groups.
     * If no groups exist, creates one. Each group gets a fresh random pattern.
     */
    private void autoGroup() {
        List<String> selectedIds = model.getSelectedInstanceIds();
        if (selectedIds.isEmpty()) {
            ToastNotification.warning("Select instances on the Scope step first");
            return;
        }

        // Ensure at least one group exists
        if (model.rdnsGroups().isEmpty()) {
            IPRenewalModel.RdnsGroupConfig cfg = new IPRenewalModel.RdnsGroupConfig();
            cfg.name = "RDNS 1";
            cfg.hostnamePattern = com.agency.mtacontrol.util.RandomNameGenerator.getInstance().generate("RDNS") + "-{ip_last}";
            model.rdnsGroups().add(cfg);
        }

        // Clear all existing assignments
        for (IPRenewalModel.RdnsGroupConfig g : model.rdnsGroups()) {
            if (g.instanceIds == null) g.instanceIds = new java.util.ArrayList<>();
            g.instanceIds.clear();
        }

        // Distribute evenly
        int groupCount = model.rdnsGroups().size();
        for (int i = 0; i < selectedIds.size(); i++) {
            model.rdnsGroups().get(i % groupCount).instanceIds.add(selectedIds.get(i));
        }

        // Trigger UI rebuild
        rebuildPanels();
        ToastNotification.success("Auto-grouped " + selectedIds.size() + " instances into " + groupCount + " group(s)");
    }

    private VBox buildContent() {
        VBox content = new VBox(AppTheme.SPACING_MD);
        content.setFillWidth(true);

        CheckBox enableCheck = new CheckBox("Enable RDNS (reverse DNS) configuration");
        enableCheck.selectedProperty().bindBidirectional(model.rdnsEnabledProperty());
        enableCheck.getStyleClass().add("styled-checkbox");

        // Info banner — themed
        HBox info = com.agency.mtacontrol.ui.theme.StyleUtils.createInfoBox(
                "Configure DNS groups to set up reverse DNS (PTR records) for your renewed IPs. "
                + "Each group can use a different DNS provider and hostname pattern.");

        // Groups container
        javafx.scene.control.ScrollPane scroll = new javafx.scene.control.ScrollPane(groupsContainer);
        scroll.setFitToWidth(true);
        VBox.setVgrow(scroll, javafx.scene.layout.Priority.ALWAYS);

        // Show/hide based on enabled
        info.visibleProperty().bind(model.rdnsEnabledProperty());
        info.managedProperty().bind(model.rdnsEnabledProperty());
        scroll.visibleProperty().bind(model.rdnsEnabledProperty());
        scroll.managedProperty().bind(model.rdnsEnabledProperty());

        content.getChildren().addAll(enableCheck, info, scroll);
        return content;
    }

    private void rebuildPanels() {
        groupsContainer.getChildren().clear();
        panelViews.clear();
        for (int i = 0; i < model.rdnsGroups().size(); i++) {
            IPRenewalModel.RdnsGroupConfig cfg = model.rdnsGroups().get(i);
            RdnsGroupViewModel vm = new RdnsGroupViewModel(cfg.name, vaultService);
            vm.applyConfig(cfg);
            final int idx = i;
            RdnsGroupPanelView panel = new RdnsGroupPanelView(vm, model, () -> model.rdnsGroups().remove(idx));
            panelViews.add(panel);
            groupsContainer.getChildren().add(panel);
        }
    }

    /** Push current ViewModel state back into the model's config list before saving. */
    private void syncViewModelsToModel() {
        List<IPRenewalModel.RdnsGroupConfig> updated = new ArrayList<>();
        for (RdnsGroupPanelView panel : panelViews) {
            // Access the panel's VM field — the panel doesn't expose it publicly yet
            // For now, the panel builds from a config and the save path re-reads from it
            // TODO: expose VM from panel or have panel write back to a config ref
        }
        // For this wave, save uses the existing model.rdnsGroups() list directly
    }

    private static Button toolbarButton(String text, FontAwesomeSolid iconType, String color) {
        Button btn = new Button(text);
        FontIcon icon = new FontIcon(iconType);
        icon.setIconSize(12);
        btn.setGraphic(icon);
        btn.getStyleClass().addAll("button", "button-sm");
        btn.setStyle("-fx-background-color: " + color + "; -fx-text-fill: white;");
        return btn;
    }
}
