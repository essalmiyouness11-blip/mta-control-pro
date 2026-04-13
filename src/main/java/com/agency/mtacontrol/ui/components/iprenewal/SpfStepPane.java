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

/**
 * Step 3: SPF/DMARC Configuration. Container that holds an enable checkbox,
 * a scrollable list of {@link SpfGroupPanelView} cards, and a toolbar.
 */
public class SpfStepPane {

    private final IPRenewalModel model;
    private final VaultService vaultService;
    private final VBox root;
    private final VBox groupsContainer;
    private final List<SpfGroupPanelView> panelViews = new ArrayList<>();

    public SpfStepPane(IPRenewalModel model, VaultService vaultService) {
        this.model = model;
        this.vaultService = vaultService;
        this.groupsContainer = new VBox(AppTheme.SPACING_MD);
        this.root = buildContent();

        rebuildPanels();
        model.spfGroups().addListener((javafx.collections.ListChangeListener<IPRenewalModel.SpfGroupConfig>)
                c -> rebuildPanels());
    }

    public Node getContent() { return root; }

    public Node[] getToolbarButtons() {
        Button addBtn = new Button("Add Group");
        addBtn.setGraphic(icon(FontAwesomeSolid.PLUS));
        com.agency.mtacontrol.ui.theme.StyleUtils.applyPrimaryButton(addBtn);
        addBtn.setOnAction(e -> {
            String name = "SPF " + (model.spfGroups().size() + 1);
            String subdomain = com.agency.mtacontrol.util.RandomNameGenerator.getInstance().generate("SPF");
            IPRenewalModel.SpfGroupConfig cfg = new IPRenewalModel.SpfGroupConfig();
            cfg.name = name;
            cfg.subdomain = subdomain;
            model.spfGroups().add(cfg);
        });

        Button autoGroupBtn = new Button("Auto-Group");
        autoGroupBtn.setGraphic(icon(FontAwesomeSolid.MAGIC));
        com.agency.mtacontrol.ui.theme.StyleUtils.applySecondaryButton(autoGroupBtn);
        autoGroupBtn.setOnAction(e -> autoGroup());

        Button regenBtn = new Button("Regenerate Names");
        regenBtn.setGraphic(icon(FontAwesomeSolid.SYNC_ALT));
        com.agency.mtacontrol.ui.theme.StyleUtils.applySecondaryButton(regenBtn);
        regenBtn.setTooltip(new javafx.scene.control.Tooltip("Generate fresh random subdomains for all SPF groups"));
        regenBtn.setOnAction(e -> {
            var gen = com.agency.mtacontrol.util.RandomNameGenerator.getInstance();
            for (IPRenewalModel.SpfGroupConfig g : model.spfGroups()) {
                g.subdomain = gen.generate("SPF");
            }
            rebuildPanels();
            ToastNotification.success("Regenerated SPF subdomains");
        });

        Button saveBtn = new Button("Save");
        saveBtn.setGraphic(icon(FontAwesomeSolid.SAVE));
        com.agency.mtacontrol.ui.theme.StyleUtils.applyAccentButton(saveBtn);
        saveBtn.setOnAction(e -> {
            model.saveSpfGroupsToVault(vaultService);
            ToastNotification.success("SPF groups saved");
        });

        return new Node[]{ addBtn, autoGroupBtn, regenBtn, saveBtn };
    }

    private static FontIcon icon(FontAwesomeSolid type) {
        FontIcon fi = new FontIcon(type);
        fi.setIconSize(12);
        return fi;
    }

    private void autoGroup() {
        List<String> selectedIds = model.getSelectedInstanceIds();
        if (selectedIds.isEmpty()) {
            ToastNotification.warning("Select instances on the Scope step first");
            return;
        }
        if (model.spfGroups().isEmpty()) {
            IPRenewalModel.SpfGroupConfig cfg = new IPRenewalModel.SpfGroupConfig();
            cfg.name = "SPF 1";
            cfg.subdomain = com.agency.mtacontrol.util.RandomNameGenerator.getInstance().generate("SPF");
            model.spfGroups().add(cfg);
        }
        for (IPRenewalModel.SpfGroupConfig g : model.spfGroups()) {
            if (g.instanceIds == null) g.instanceIds = new java.util.ArrayList<>();
            g.instanceIds.clear();
        }
        int groupCount = model.spfGroups().size();
        for (int i = 0; i < selectedIds.size(); i++) {
            model.spfGroups().get(i % groupCount).instanceIds.add(selectedIds.get(i));
        }
        rebuildPanels();
        ToastNotification.success("Auto-grouped " + selectedIds.size() + " instances into " + groupCount + " SPF group(s)");
    }

    private VBox buildContent() {
        VBox content = new VBox(AppTheme.SPACING_MD);
        content.setFillWidth(true);

        CheckBox enableCheck = new CheckBox("Enable SPF/DMARC configuration");
        enableCheck.selectedProperty().bindBidirectional(model.spfEnabledProperty());
        enableCheck.getStyleClass().add("styled-checkbox");

        HBox info = com.agency.mtacontrol.ui.theme.StyleUtils.createInfoBox(
                "Configure SPF/DMARC groups to set up email authentication DNS records. "
                + "Each group creates SPF and DMARC TXT records on its own DNS provider/domain.");

        javafx.scene.control.ScrollPane scroll = new javafx.scene.control.ScrollPane(groupsContainer);
        scroll.setFitToWidth(true);
        VBox.setVgrow(scroll, javafx.scene.layout.Priority.ALWAYS);

        info.visibleProperty().bind(model.spfEnabledProperty());
        info.managedProperty().bind(model.spfEnabledProperty());
        scroll.visibleProperty().bind(model.spfEnabledProperty());
        scroll.managedProperty().bind(model.spfEnabledProperty());

        content.getChildren().addAll(enableCheck, info, scroll);
        return content;
    }

    private void rebuildPanels() {
        groupsContainer.getChildren().clear();
        panelViews.clear();
        for (int i = 0; i < model.spfGroups().size(); i++) {
            IPRenewalModel.SpfGroupConfig cfg = model.spfGroups().get(i);
            SpfGroupViewModel vm = new SpfGroupViewModel(cfg.name, cfg.subdomain, vaultService);
            vm.applyConfig(cfg);
            final int idx = i;
            SpfGroupPanelView panel = new SpfGroupPanelView(vm, model, () -> model.spfGroups().remove(idx));
            panelViews.add(panel);
            groupsContainer.getChildren().add(panel);
        }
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
