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
                c -> { rebuildPanels(); markPresetDirty(); });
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

        javafx.scene.control.MenuButton presetsBtn = new javafx.scene.control.MenuButton("Presets");
        presetsBtn.setGraphic(icon(FontAwesomeSolid.SAVE));
        presetsBtn.getStyleClass().addAll("button", "button-sm");
        presetsBtn.setStyle("-fx-background-color: " + AppTheme.PRIMARY + "; -fx-text-fill: white;");
        presetsBtn.setOnShowing(evt -> rebuildPresetMenu(presetsBtn));
        rebuildPresetMenu(presetsBtn);

        return new Node[]{ addBtn, autoGroupBtn, regenBtn, presetsBtn };
    }

    /** Active preset tracking (see SpfStepPane for rationale). */
    private String currentPresetName;
    private boolean currentPresetDirty = false;
    private final javafx.animation.PauseTransition presetAutoSaveDebounce =
            new javafx.animation.PauseTransition(javafx.util.Duration.millis(1000));
    {
        presetAutoSaveDebounce.setOnFinished(e -> autoSaveCurrentPreset());
    }

    private void rebuildPresetMenu(javafx.scene.control.MenuButton presetsBtn) {
        presetsBtn.getItems().clear();

        javafx.scene.control.MenuItem saveToCurrent = new javafx.scene.control.MenuItem();
        if (currentPresetName == null) {
            saveToCurrent.setText("Save (no preset loaded)");
            saveToCurrent.setDisable(true);
        } else {
            saveToCurrent.setText(currentPresetDirty
                    ? "Save  →  '" + currentPresetName + "'  (unsaved changes)"
                    : "Save  →  '" + currentPresetName + "'");
            saveToCurrent.setDisable(!currentPresetDirty);
        }
        saveToCurrent.setOnAction(e -> saveToCurrentPreset());

        javafx.scene.control.MenuItem saveAs = new javafx.scene.control.MenuItem("Save as new preset…");
        saveAs.setOnAction(e -> {
            javafx.scene.control.TextInputDialog dlg = new javafx.scene.control.TextInputDialog();
            dlg.setTitle("Save RDNS Preset");
            dlg.setHeaderText("Name this preset so you can load it later");
            dlg.setContentText("Preset name:");
            dlg.showAndWait().ifPresent(name -> {
                if (name == null || name.isBlank()) return;
                if (model.saveRdnsPreset(vaultService, name)) {
                    currentPresetName = name;
                    currentPresetDirty = false;
                    presetsBtn.setText(labelForPresetsButton());
                    ToastNotification.success("Saved preset: " + name);
                } else {
                    ToastNotification.error("Failed to save preset");
                }
            });
        });

        javafx.scene.control.MenuItem saveDraft = new javafx.scene.control.MenuItem("Save as draft (autosaved slot)");
        saveDraft.setOnAction(e -> {
            model.saveRdnsGroupsToVault(vaultService);
            ToastNotification.success("RDNS groups saved to draft");
        });

        List<String> presets = model.listRdnsPresetNames(vaultService);
        javafx.scene.control.Menu loadMenu = new javafx.scene.control.Menu("Load preset");
        if (presets.isEmpty()) {
            javafx.scene.control.MenuItem empty = new javafx.scene.control.MenuItem("(no presets saved)");
            empty.setDisable(true);
            loadMenu.getItems().add(empty);
        } else {
            for (String name : presets) {
                String label = name.equals(currentPresetName) ? "✓  " + name : "     " + name;
                javafx.scene.control.MenuItem mi = new javafx.scene.control.MenuItem(label);
                mi.setOnAction(e -> {
                    if (model.loadRdnsPreset(vaultService, name)) {
                        currentPresetName = name;
                        currentPresetDirty = false;
                        presetsBtn.setText(labelForPresetsButton());
                        ToastNotification.success("Loaded preset: " + name);
                    } else {
                        ToastNotification.error("Failed to load preset");
                    }
                });
                loadMenu.getItems().add(mi);
            }
        }

        javafx.scene.control.Menu deleteMenu = new javafx.scene.control.Menu("Delete preset");
        if (presets.isEmpty()) {
            javafx.scene.control.MenuItem empty = new javafx.scene.control.MenuItem("(no presets saved)");
            empty.setDisable(true);
            deleteMenu.getItems().add(empty);
        } else {
            for (String name : presets) {
                javafx.scene.control.MenuItem mi = new javafx.scene.control.MenuItem(name);
                mi.setOnAction(e -> {
                    if (model.deleteRdnsPreset(vaultService, name)) {
                        if (name.equals(currentPresetName)) {
                            currentPresetName = null;
                            currentPresetDirty = false;
                            presetsBtn.setText(labelForPresetsButton());
                        }
                        ToastNotification.success("Deleted preset: " + name);
                    }
                });
                deleteMenu.getItems().add(mi);
            }
        }

        presetsBtn.getItems().addAll(saveToCurrent, saveAs, saveDraft,
                new javafx.scene.control.SeparatorMenuItem(),
                loadMenu, deleteMenu);
        presetsBtn.setText(labelForPresetsButton());
    }

    private String labelForPresetsButton() {
        if (currentPresetName == null) return "Presets";
        return "Presets: " + (currentPresetDirty ? "● " : "") + currentPresetName;
    }

    private void saveToCurrentPreset() {
        if (currentPresetName == null) return;
        if (model.saveRdnsPreset(vaultService, currentPresetName)) currentPresetDirty = false;
    }

    private void autoSaveCurrentPreset() {
        if (currentPresetName != null && currentPresetDirty) saveToCurrentPreset();
    }

    void markPresetDirty() {
        if (currentPresetName == null) return;
        currentPresetDirty = true;
        presetAutoSaveDebounce.playFromStart();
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

        // Build prefix → instance-ids map from instance names.
        // "ABS_1", "ABS_2" → prefix "ABS"; "BBS_1", "BBS_3" → prefix "BBS".
        // Instances without an underscore fall into a "misc" bucket so the
        // user at least sees them grouped together rather than silently dropped.
        java.util.LinkedHashMap<String, java.util.List<String>> byPrefix = new java.util.LinkedHashMap<>();
        for (String id : selectedIds) {
            String name = model.instancesData().stream()
                    .filter(r -> r.getInstanceId().equals(id))
                    .map(IPRenewalModel.InstanceRowData::getInstanceName)
                    .filter(n -> n != null && !n.isBlank())
                    .findFirst().orElse(null);
            String prefix = extractPrefix(name);
            byPrefix.computeIfAbsent(prefix, k -> new java.util.ArrayList<>()).add(id);
        }

        // Replace existing groups with one per prefix
        model.rdnsGroups().clear();
        int idx = 1;
        for (var entry : byPrefix.entrySet()) {
            IPRenewalModel.RdnsGroupConfig cfg = new IPRenewalModel.RdnsGroupConfig();
            cfg.name = entry.getKey();
            cfg.hostnamePattern = com.agency.mtacontrol.util.RandomNameGenerator.getInstance()
                    .generate("RDNS-" + entry.getKey()) + "-{ip_last}";
            cfg.instanceIds = entry.getValue();
            model.rdnsGroups().add(cfg);
            idx++;
        }

        rebuildPanels();
        ToastNotification.success("Auto-grouped " + selectedIds.size()
                + " instances into " + byPrefix.size() + " group(s) by name prefix");
    }

    /**
     * Extract a grouping prefix from an instance name. Supports common
     * patterns like {@code ABS_1}, {@code prod-west-1}, {@code mail01}.
     * Strips the trailing numeric/index suffix so related instances group
     * together.
     */
    private static String extractPrefix(String name) {
        if (name == null || name.isBlank()) return "Group";
        // Trim trailing separator + digits. "ABS_12" → "ABS", "prod-west-1" → "prod-west", "mail01" → "mail"
        String trimmed = name.trim().replaceAll("[_\\-]?\\d+$", "");
        return trimmed.isBlank() ? name.trim() : trimmed;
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
            // ViewModel → Config write-back so the Review step and autosave
            // see live user edits. Without this, DNS domain selection is lost.
            wireWriteBack(vm, cfg);
            final int idx = i;
            RdnsGroupPanelView panel = new RdnsGroupPanelView(vm, model, () -> {
                // Snapshot for undo
                IPRenewalModel.RdnsGroupConfig removed = model.rdnsGroups().get(idx);
                model.rdnsGroups().remove(idx);
                com.agency.mtacontrol.ui.components.ToastNotification.successWithUndo(
                        "Removed RDNS group: " + removed.name,
                        () -> {
                            int insertAt = Math.min(idx, model.rdnsGroups().size());
                            model.rdnsGroups().add(insertAt, removed);
                        });
            });
            panelViews.add(panel);
            groupsContainer.getChildren().add(panel);
        }
    }

    private static void wireWriteBack(RdnsGroupViewModel vm, IPRenewalModel.RdnsGroupConfig cfg) {
        vm.groupNameProperty().addListener((o, a, b) -> cfg.name = b);
        vm.hostnamePatternProperty().addListener((o, a, b) -> cfg.hostnamePattern = b);
        vm.startIndexProperty().addListener((o, a, b) -> cfg.startIndex = b.intValue());
        vm.useWildcardProperty().addListener((o, a, b) -> cfg.useWildcard = b);
        vm.newDomainNameProperty().addListener((o, a, b) -> cfg.newDomainName = b);
        vm.manualDomainValueProperty().addListener((o, a, b) -> cfg.manualDomainValue = b);
        vm.domainModeProperty().addListener((o, a, b) -> {
            cfg.manualDomain = b == RdnsGroupViewModel.DomainMode.MANUAL;
            cfg.createNewDomain = b == RdnsGroupViewModel.DomainMode.CREATE_NEW;
        });
        vm.dnsProvider().selectedProviderProperty().addListener((o, a, b) -> cfg.dnsProvider = b);
        vm.dnsProvider().selectedAccountProperty().addListener((o, a, b) -> cfg.dnsAccount = b);
        vm.dnsProvider().selectedDomainProperty().addListener((o, a, b) -> cfg.dnsDomain = b);
        vm.selectedInstanceIds().addListener((javafx.collections.ListChangeListener<String>) c ->
                cfg.instanceIds = new java.util.ArrayList<>(vm.selectedInstanceIds()));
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
