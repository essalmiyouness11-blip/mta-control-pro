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
                c -> { rebuildPanels(); markPresetDirty(); });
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

        javafx.scene.control.MenuButton presetsBtn = new javafx.scene.control.MenuButton("Presets");
        presetsBtn.setGraphic(icon(FontAwesomeSolid.SAVE));
        presetsBtn.getStyleClass().addAll("button", "button-sm");
        presetsBtn.setStyle("-fx-background-color: " + AppTheme.PRIMARY + "; -fx-text-fill: white;");
        // Build menu lazily each time it opens so the Load submenu reflects the
        // current preset list (the user may have saved a new one since last open).
        presetsBtn.setOnShowing(evt -> rebuildPresetMenu(presetsBtn));
        rebuildPresetMenu(presetsBtn);

        return new Node[]{ addBtn, autoGroupBtn, regenBtn, presetsBtn };
    }

    /** Name of the preset currently loaded, if any. Drives "Save" enablement
     *  and auto-save-to-loaded. */
    private String currentPresetName;
    private boolean currentPresetDirty = false;
    private final javafx.animation.PauseTransition presetAutoSaveDebounce =
            new javafx.animation.PauseTransition(javafx.util.Duration.millis(1000));
    {
        presetAutoSaveDebounce.setOnFinished(e -> autoSaveCurrentPreset());
    }

    private void rebuildPresetMenu(javafx.scene.control.MenuButton presetsBtn) {
        presetsBtn.getItems().clear();

        // Save (to current) — disabled when no preset is loaded or nothing changed.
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
            dlg.setTitle("Save SPF Preset");
            dlg.setHeaderText("Name this preset so you can load it later");
            dlg.setContentText("Preset name:");
            dlg.showAndWait().ifPresent(name -> {
                if (name == null || name.isBlank()) return;
                if (model.saveSpfPreset(vaultService, name)) {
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
            model.saveSpfGroupsToVault(vaultService);
            ToastNotification.success("SPF groups saved to draft");
        });

        List<String> presets = model.listSpfPresetNames(vaultService);
        javafx.scene.control.Menu loadMenu = new javafx.scene.control.Menu("Load preset");
        if (presets.isEmpty()) {
            javafx.scene.control.MenuItem empty = new javafx.scene.control.MenuItem("(no presets saved)");
            empty.setDisable(true);
            loadMenu.getItems().add(empty);
        } else {
            for (String name : presets) {
                // Mark active preset with ✓ so users know which one auto-save targets.
                String label = name.equals(currentPresetName) ? "✓  " + name : "     " + name;
                javafx.scene.control.MenuItem mi = new javafx.scene.control.MenuItem(label);
                mi.setOnAction(e -> {
                    if (model.loadSpfPreset(vaultService, name)) {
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
                    if (model.deleteSpfPreset(vaultService, name)) {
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

    /** Button text with an inline active-preset indicator. */
    private String labelForPresetsButton() {
        if (currentPresetName == null) return "Presets";
        return "Presets: " + (currentPresetDirty ? "● " : "") + currentPresetName;
    }

    /** Silent save-to-loaded-preset path — fired by the auto-save debounce
     *  and by the "Save → '<name>'" menu item. */
    private void saveToCurrentPreset() {
        if (currentPresetName == null) return;
        if (model.saveSpfPreset(vaultService, currentPresetName)) {
            currentPresetDirty = false;
            // rebuild happens on next menu open
        }
    }

    private void autoSaveCurrentPreset() {
        if (currentPresetName != null && currentPresetDirty) saveToCurrentPreset();
    }

    /** Called by the step's group-change listeners to mark the loaded preset
     *  as having unsaved edits and to kick off the auto-save debounce. */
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

    private void autoGroup() {
        List<String> selectedIds = model.getSelectedInstanceIds();
        if (selectedIds.isEmpty()) {
            ToastNotification.warning("Select instances on the Scope step first");
            return;
        }

        // Group by shared instance-name prefix (e.g. "ABS_1","ABS_2" → "ABS")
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

        model.spfGroups().clear();
        for (var entry : byPrefix.entrySet()) {
            IPRenewalModel.SpfGroupConfig cfg = new IPRenewalModel.SpfGroupConfig();
            cfg.name = entry.getKey();
            cfg.subdomain = com.agency.mtacontrol.util.RandomNameGenerator.getInstance()
                    .generate("SPF-" + entry.getKey());
            cfg.instanceIds = entry.getValue();
            model.spfGroups().add(cfg);
        }

        rebuildPanels();
        ToastNotification.success("Auto-grouped " + selectedIds.size()
                + " instances into " + byPrefix.size() + " SPF group(s) by name prefix");
    }

    /** Same prefix extraction as {@link RdnsStepPane} — trims trailing digits
     *  so ABS_1/ABS_2/ABS_3 all land in the same "ABS" group. */
    private static String extractPrefix(String name) {
        if (name == null || name.isBlank()) return "Group";
        String trimmed = name.trim().replaceAll("[_\\-]?\\d+$", "");
        return trimmed.isBlank() ? name.trim() : trimmed;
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

        // Global wipe toggle — applies to every group before execution, so the
        // user doesn't have to tick a checkbox per group. Type-to-confirm still
        // triggers on first enable to avoid accidental destructive wipes.
        CheckBox wipeCheck = new CheckBox("Wipe ALL existing A & TXT records across all groups before apply");
        wipeCheck.setStyle("-fx-font-size: 12px; -fx-text-fill: " + AppTheme.DANGER + "; -fx-font-weight: 600;");
        wipeCheck.selectedProperty().bindBidirectional(model.spfWipeRecordsProperty());
        wipeCheck.setOnAction(e -> {
            if (wipeCheck.isSelected()) {
                boolean ok = GroupCardHelpers.confirmDestructive("Wipe DNS Records (global)",
                        "This will delete ALL A and TXT records for EVERY group's domain before applying new ones. This affects all "
                                + model.spfGroups().size() + " group(s).",
                        null);
                if (!ok) wipeCheck.setSelected(false);
            }
        });
        wipeCheck.visibleProperty().bind(model.spfEnabledProperty());
        wipeCheck.managedProperty().bind(model.spfEnabledProperty());

        javafx.scene.control.ScrollPane scroll = new javafx.scene.control.ScrollPane(groupsContainer);
        scroll.setFitToWidth(true);
        VBox.setVgrow(scroll, javafx.scene.layout.Priority.ALWAYS);

        info.visibleProperty().bind(model.spfEnabledProperty());
        info.managedProperty().bind(model.spfEnabledProperty());
        scroll.visibleProperty().bind(model.spfEnabledProperty());
        scroll.managedProperty().bind(model.spfEnabledProperty());

        // Cascade the global wipe flag onto every group so downstream services
        // (ReviewStep, SecondaryIPRenewalService) don't have to know about the
        // new global property. Fires immediately and on every change.
        Runnable cascade = () -> {
            boolean wipe = model.spfWipeRecordsProperty().get();
            for (IPRenewalModel.SpfGroupConfig g : model.spfGroups()) g.wipeOldRecords = wipe;
        };
        model.spfWipeRecordsProperty().addListener((o, a, b) -> cascade.run());
        model.spfGroups().addListener((javafx.collections.ListChangeListener<IPRenewalModel.SpfGroupConfig>) c -> cascade.run());
        cascade.run();

        content.getChildren().addAll(enableCheck, wipeCheck, info, scroll);
        return content;
    }

    private void rebuildPanels() {
        groupsContainer.getChildren().clear();
        panelViews.clear();
        for (int i = 0; i < model.spfGroups().size(); i++) {
            IPRenewalModel.SpfGroupConfig cfg = model.spfGroups().get(i);
            SpfGroupViewModel vm = new SpfGroupViewModel(cfg.name, cfg.subdomain, vaultService);
            vm.applyConfig(cfg);
            // ViewModel → Config write-back. Without this, toConfig() is never
            // called and user edits (DNS domain, SPF/DMARC policy, subdomain,
            // etc.) never land on the SpfGroupConfig the Review step reads.
            wireWriteBack(vm, cfg);
            final int idx = i;
            SpfGroupPanelView panel = new SpfGroupPanelView(vm, model, () -> {
                IPRenewalModel.SpfGroupConfig removed = model.spfGroups().get(idx);
                model.spfGroups().remove(idx);
                com.agency.mtacontrol.ui.components.ToastNotification.successWithUndo(
                        "Removed SPF group: " + removed.name,
                        () -> {
                            int insertAt = Math.min(idx, model.spfGroups().size());
                            model.spfGroups().add(insertAt, removed);
                        });
            });
            panelViews.add(panel);
            groupsContainer.getChildren().add(panel);
        }
    }

    private static void wireWriteBack(SpfGroupViewModel vm, IPRenewalModel.SpfGroupConfig cfg) {
        vm.groupNameProperty().addListener((o, a, b) -> cfg.name = b);
        vm.subdomainProperty().addListener((o, a, b) -> cfg.subdomain = b);
        vm.spfPolicyProperty().addListener((o, a, b) -> cfg.spfPolicy = b);
        vm.dmarcPolicyProperty().addListener((o, a, b) -> cfg.dmarcPolicy = b);
        vm.dmarcEmailProperty().addListener((o, a, b) -> cfg.dmarcEmail = b);
        vm.wipeOldRecordsProperty().addListener((o, a, b) -> cfg.wipeOldRecords = b);
        vm.addARecordsProperty().addListener((o, a, b) -> cfg.addARecords = b);
        vm.allIpsForARecordsProperty().addListener((o, a, b) -> cfg.allIpsForARecords = b);
        vm.aRecordCountProperty().addListener((o, a, b) -> cfg.aRecordCount = b.intValue());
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
