package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.model.Credentials;
import com.agency.mtacontrol.model.IpAllocation;
import com.agency.mtacontrol.model.Vault;
import com.agency.mtacontrol.security.VaultService;
import com.agency.mtacontrol.service.ErrorSuggestionEngine;
import com.agency.mtacontrol.service.GroupingUtils;
import com.agency.mtacontrol.service.dns.CloudflareDnsService;
import com.agency.mtacontrol.service.dns.DnsProvider;
import com.agency.mtacontrol.service.dns.SpfDmarcService;
import com.agency.mtacontrol.util.RandomNameGenerator;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.stage.Modality;
import javafx.util.Duration;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;
import com.agency.mtacontrol.ui.theme.AppTheme;
import com.agency.mtacontrol.ui.theme.StyleUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;
import java.util.concurrent.CompletableFuture;

/**
 * Professional SPF & DMARC Configuration Dialog with modern UI design.
 *
 * Features:
 * - Modern card-based UI design with StyleUtils integration
 * - DNS provider selection with live connection status
 * - Real-time record preview with syntax highlighting
 * - OperationManager integration for background operations
 * - Progress tracking with detailed logs
 */
public class SpfDmarcDialog extends Dialog<Void> {

    private static final Logger log = LoggerFactory.getLogger(SpfDmarcDialog.class);

    // Design tokens
    private static final String COLOR_PRIMARY = AppTheme.PRIMARY;
    private static final String COLOR_SUCCESS = AppTheme.SUCCESS_DARK;
    private static final String COLOR_WARNING = AppTheme.WARNING;
    private static final String COLOR_DANGER = AppTheme.DANGER;
    private static final String COLOR_MUTED = AppTheme.NEUTRAL_DARK;
    private static final String COLOR_CARD_BG = AppTheme.bgPrimary();
    private static final String COLOR_CARD_BORDER = AppTheme.border();

    private final VaultService vaultService;
    private final List<String> publicIps;
    private final SpfDmarcService spfDmarcService;

    // DNS Provider selection
    private ComboBox<String> providerCombo;
    private ComboBox<String> accountCombo;
    private ComboBox<String> domainCombo;
    private Label connectionStatusIcon;
    private Label connectionStatusText;
    private CheckBox wipeExistingRecordsCheckbox;
    private CheckBox addARecordsCheckbox;

    // SPF Configuration
    private CheckBox enableSpfCheckbox;
    private TextField spfHostnameField;
    private CheckBox useRootCheckbox;
    private CheckBox includeACheckbox;
    private CheckBox includeMxCheckbox;
    private ComboBox<String> spfPolicyCombo;
    private Label spfPreviewLabel;

    // DMARC Configuration
    private CheckBox enableDmarcCheckbox;
    private ComboBox<String> dmarcPolicyCombo;
    private TextField ruaEmailField;
    private TextField rufEmailField;
    private Spinner<Integer> dmarcPctSpinner;
    private ComboBox<String> subdomainPolicyCombo;
    private Label dmarcPreviewLabel;

    // Action buttons and progress
    private Button applyButton;
    private Button copyRecordsButton;
    private VBox scrollContent;

    // Operation tracking

    // Group mode
    private List<IpAllocation> ipAllocations;
    private CheckBox groupModeCheck;
    private CheckBox groupWipeCheck;
    private VBox singleModeContainer;
    private VBox groupsContainer;

    // Group persistence -- model-backed (not DOM-extracted)
    private static final ObjectMapper JSON = new ObjectMapper();
    private final List<SpfGroupData> groupConfigModels = new ArrayList<>();
    private final PauseTransition autoSaveDebounce = new PauseTransition(Duration.millis(400));

    /** Name of the preset currently loaded (if any). Set by {@link #loadPreset}
     *  and cleared only by {@link #deletePreset} of that same preset. Drives
     *  the "Save" (to current) menu item + the header badge + the active-row
     *  checkmark in the Load submenu. */
    private String currentPresetName;
    /** Whether the current working state differs from the last-saved preset —
     *  also drives the Save-to-current enablement and the "Save" label. */
    private boolean currentPresetDirty = false;
    /** Debounced save-back to the currently loaded preset. Only fires when a
     *  preset is loaded; fresh groups without a loaded preset aren't auto-saved. */
    private final PauseTransition presetAutoSaveDebounce = new PauseTransition(Duration.millis(800));
    private Label presetBadge;
    private javafx.scene.control.MenuItem saveToCurrentItem;

    // Live-updating header stats — cached Label refs so refreshStats() can
    // rewrite them on every group add/remove/edit without rebuilding the
    // whole header card.
    private Label statGroupsValue;
    private Label statDomainsValue;
    private Label statReadyValue;
    private FontIcon statReadyIcon;
    // Track active futures for cancellation on close
    private final List<java.util.concurrent.Future<?>> activeFutures = new java.util.concurrent.CopyOnWriteArrayList<>();
    private volatile boolean dialogClosed = false;

    public SpfDmarcDialog(VaultService vaultService, List<String> publicIps) {
        this.vaultService = vaultService;
        this.publicIps = publicIps != null ? publicIps : new ArrayList<>();
        this.spfDmarcService = new SpfDmarcService();

        setTitle("SPF & DMARC Configuration");
        initModality(Modality.NONE);  // Non-modal for parallel operations
        setResizable(true);

        // Build modern UI
        DialogPane dialogPane = getDialogPane();
        dialogPane.setContent(buildContent());
        dialogPane.getButtonTypes().add(ButtonType.CLOSE);
        dialogPane.setPrefWidth(920);
        dialogPane.setPrefHeight(820);

        // Attach the app's theme stylesheets to the DialogPane so every
        // CSS class the inner controls reference (`label-field`,
        // `section-box`, `card-flat`, `button-primary`, status pills, …)
        // actually resolves. Without this the dialog rendered with native
        // JavaFX defaults — grey fields, unthemed buttons, no card
        // elevation — which is exactly what "no theme integrated" looked like.
        try {
            String awsCss = SpfDmarcDialog.class.getResource("/css/aws-theme.css") != null
                    ? SpfDmarcDialog.class.getResource("/css/aws-theme.css").toExternalForm() : null;
            String darkCss = SpfDmarcDialog.class.getResource("/css/dark-theme.css") != null
                    ? SpfDmarcDialog.class.getResource("/css/dark-theme.css").toExternalForm() : null;
            if (awsCss != null) dialogPane.getStylesheets().add(awsCss);
            if (darkCss != null) dialogPane.getStylesheets().add(darkCss);
        } catch (Exception ignored) {}

        // Style dialog
        dialogPane.getStyleClass().add("bg-surface");

        // Auto-save: immediate save on every change (no debounce — vault save is fast)
        autoSaveDebounce.setOnFinished(e -> saveGroupsToVault());

        // Save on dialog close + cancel running operations
        setResultConverter(buttonType -> {
            cleanupOnClose();
            return null;
        });

        // Also cleanup when dialog window is hidden (covers X button, ESC, etc.)
        dialogPane.sceneProperty().addListener((obs, oldScene, newScene) -> {
            if (newScene != null) {
                newScene.windowProperty().addListener((wobs, oldW, newW) -> {
                    if (newW != null) {
                        newW.setOnHidden(we -> cleanupOnClose());
                    }
                });
            }
        });

        // Defer heavy initialization to after dialog is shown (avoids blocking FX thread)
        Platform.runLater(() -> {
            // Auto-populate SPF hostname with fresh name if empty or already used
            if (spfHostnameField != null) {
                String current = spfHostnameField.getText();
                if (current == null || current.isBlank() || RandomNameGenerator.getInstance().isUsed(current)) {
                    spfHostnameField.setText(RandomNameGenerator.getInstance().generate("SPF"));
                }
            }
            // Initial preview
            updatePreview();
        });
    }

    // =========================================================================
    // UI Construction
    // =========================================================================

    private BorderPane buildContent() {
        BorderPane root = new BorderPane();
        root.getStyleClass().add("bg-surface");

        // TOP: Modern header with stat cards
        root.setTop(buildHeader());

        // CENTER: Scrollable content area
        ScrollPane scrollPane = new ScrollPane();
        scrollPane.setFitToWidth(true);
        scrollPane.getStyleClass().add("scroll-transparent");

        scrollContent = new VBox(AppTheme.SPACING_LG);
        scrollContent.setPadding(new Insets(AppTheme.SPACING_XL));
        scrollContent.getStyleClass().add("bg-surface");

        // Toolbar section
        HBox toolbar = buildToolbar();

        // Single mode container
        singleModeContainer = new VBox(AppTheme.SPACING_LG);
        singleModeContainer.getChildren().addAll(
                buildProviderCard(),
                buildSpfCard(),
                buildDmarcCard(),
                buildARecordsCard(),
                buildRecordPreview(),
                buildIpListCard()
        );

        // Group mode container
        groupsContainer = new VBox(AppTheme.SPACING_LG);
        groupsContainer.setVisible(false);
        groupsContainer.setManaged(false);

        // Group toolbar (inside groupsContainer)
        HBox groupToolbar = buildGroupToolbar();
        groupsContainer.getChildren().add(groupToolbar);

        // Empty-state hero card — shown when group mode is on but there are
        // no groups yet. Otherwise users see a big blank area and don't know
        // they can click "Add Group" in the toolbar above.
        VBox emptyGroupsHero = buildEmptyGroupsHero();
        groupsContainer.getChildren().add(emptyGroupsHero);
        // Hide it as soon as the user adds any group.
        groupConfigModels.getClass(); // compile-time guard
        Runnable syncEmpty = () -> {
            boolean show = groupConfigModels.isEmpty();
            emptyGroupsHero.setVisible(show);
            emptyGroupsHero.setManaged(show);
        };
        groupsContainer.getChildren().addListener(
                (javafx.collections.ListChangeListener<javafx.scene.Node>) c -> syncEmpty.run());
        syncEmpty.run();

        // Toggle visibility + auto-load saved groups
        groupModeCheck.selectedProperty().addListener((obs, old, val) -> {
            singleModeContainer.setVisible(!val);
            singleModeContainer.setManaged(!val);
            groupsContainer.setVisible(val);
            groupsContainer.setManaged(val);
            if (val) loadGroupsFromVault();
            syncEmpty.run();
        });

        scrollContent.getChildren().addAll(toolbar, singleModeContainer, groupsContainer);

        scrollPane.setContent(scrollContent);
        root.setCenter(scrollPane);

        // BOTTOM: Pinned action bar
        root.setBottom(buildActionBar());

        return root;
    }

    private VBox buildHeader() {
        VBox headerContainer = new VBox(0);
        headerContainer.getStyleClass().add("dialog-header");

        // Top row: icon + title + badge
        HBox titleRow = new HBox(AppTheme.SPACING_MD);
        titleRow.setAlignment(Pos.CENTER_LEFT);
        titleRow.setPadding(new Insets(AppTheme.SPACING_XL, AppTheme.SPACING_XXL, AppTheme.SPACING_SM, AppTheme.SPACING_XXL));

        // Left accent bar
        Region accent = new Region();
        accent.setMinWidth(4);
        accent.setMaxWidth(4);
        accent.setMinHeight(40);
        accent.setStyle("-fx-background-color: " + COLOR_PRIMARY + "; -fx-background-radius: 2;");

        FontIcon icon = new FontIcon(FontAwesomeSolid.SHIELD_ALT);
        icon.setIconSize(26);
        icon.setIconColor(Color.web(COLOR_PRIMARY));

        VBox titleBox = new VBox(2);
        Label title = new Label("SPF & DMARC Configuration");
        title.getStyleClass().add("label-title");

        Label subtitle = new Label("Configure email authentication records for your infrastructure");
        subtitle.getStyleClass().add("label-caption");
        titleBox.getChildren().addAll(title, subtitle);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Label ipBadge = new Label(publicIps.size() + " IPs");
        ipBadge.setStyle(
                "-fx-background-color: " + COLOR_PRIMARY + "; -fx-text-fill: white;" +
                "-fx-padding: 6 14; -fx-background-radius: 16;" +
                "-fx-font-size: " + (int) AppTheme.FONT_SM + "px; -fx-font-weight: 700;");

        titleRow.getChildren().addAll(accent, icon, titleBox, spacer, ipBadge);

        // Stat mini-cards row
        HBox statsRow = new HBox(AppTheme.SPACING_MD);
        statsRow.setAlignment(Pos.CENTER_LEFT);
        statsRow.setPadding(new Insets(AppTheme.SPACING_SM, AppTheme.SPACING_XXL, AppTheme.SPACING_LG, AppTheme.SPACING_XXL));

        VBox ipsCard = buildStatCard(String.valueOf(publicIps.size()), "IPs", FontAwesomeSolid.SERVER, COLOR_PRIMARY);
        VBox groupsCard = buildStatCard("0", "Groups", FontAwesomeSolid.LAYER_GROUP, AppTheme.ACCENT);
        VBox domainsCard = buildStatCard("0", "Domains", FontAwesomeSolid.GLOBE, COLOR_SUCCESS);
        VBox readyCard = buildStatCard("Ready", "Status", FontAwesomeSolid.CHECK_CIRCLE, COLOR_SUCCESS);

        // Cache the value labels so refreshStats() can live-update them.
        statGroupsValue = statValueLabel(groupsCard);
        statDomainsValue = statValueLabel(domainsCard);
        statReadyValue = statValueLabel(readyCard);
        statReadyIcon = statIconOf(readyCard);

        statsRow.getChildren().addAll(ipsCard, groupsCard, domainsCard, readyCard);
        headerContainer.getChildren().addAll(titleRow, statsRow);
        refreshStats();
        return headerContainer;
    }

    private static Label statValueLabel(VBox card) {
        // Card layout: [icon, valueLabel, nameLabel]
        return card.getChildren().stream()
                .filter(n -> n instanceof Label)
                .map(n -> (Label) n)
                .findFirst().orElse(null);
    }

    private static FontIcon statIconOf(VBox card) {
        return card.getChildren().stream()
                .filter(n -> n instanceof FontIcon)
                .map(n -> (FontIcon) n)
                .findFirst().orElse(null);
    }

    /**
     * Repaint the header stats from the current {@link #groupConfigModels}.
     * Called from {@link #scheduleAutoSave()} so every group add/remove/edit
     * updates the counts without rebuilding the whole header card.
     */
    private void refreshStats() {
        if (statGroupsValue == null) return;
        statGroupsValue.setText(String.valueOf(countGroups()));
        statDomainsValue.setText(String.valueOf(countDomains()));
        // Re-run each group card's status-pill refresher — picks up changes
        // to provider/account/domain/IPs after every auto-save tick.
        if (groupsContainer != null) {
            groupsContainer.lookupAll("#spf-group-status-pill").forEach(n -> {
                if (n.getUserData() instanceof Runnable r) r.run();
            });
        }
        boolean ready = !groupConfigModels.isEmpty()
                && groupConfigModels.stream().allMatch(g ->
                        g.provider != null && g.account != null && g.domain != null
                                && g.ips != null && !g.ips.isEmpty());
        if (ready) {
            statReadyValue.setText("Ready");
            if (statReadyIcon != null) {
                try { statReadyIcon.setIconColor(Color.web(COLOR_SUCCESS)); } catch (Exception ignored) {}
                statReadyIcon.setIconCode(FontAwesomeSolid.CHECK_CIRCLE);
            }
        } else if (groupConfigModels.isEmpty()) {
            statReadyValue.setText("Empty");
            if (statReadyIcon != null) {
                try { statReadyIcon.setIconColor(Color.web(AppTheme.TEXT_SECONDARY)); } catch (Exception ignored) {}
                statReadyIcon.setIconCode(FontAwesomeSolid.CIRCLE);
            }
        } else {
            statReadyValue.setText("Incomplete");
            if (statReadyIcon != null) {
                try { statReadyIcon.setIconColor(Color.web(AppTheme.WARNING)); } catch (Exception ignored) {}
                statReadyIcon.setIconCode(FontAwesomeSolid.EXCLAMATION_CIRCLE);
            }
        }
    }

    private VBox buildStatCard(String value, String label, FontAwesomeSolid iconCode, String color) {
        VBox card = new VBox(2);
        card.setAlignment(Pos.CENTER);
        card.setPadding(new Insets(AppTheme.SPACING_SM, AppTheme.SPACING_LG, AppTheme.SPACING_SM, AppTheme.SPACING_LG));
        card.getStyleClass().add("card-interactive");
        card.setMinWidth(90);

        FontIcon statIcon = new FontIcon(iconCode);
        statIcon.setIconSize(14);
        statIcon.setIconColor(Color.web(color));

        Label valueLabel = new Label(value);
        valueLabel.getStyleClass().add("label-subtitle");

        Label nameLabel = new Label(label);
        nameLabel.getStyleClass().add("label-helper");

        card.getChildren().addAll(statIcon, valueLabel, nameLabel);

        return card;
    }

    private HBox buildToolbar() {
        HBox toolbar = new HBox(AppTheme.SPACING_MD);
        toolbar.setAlignment(Pos.CENTER_LEFT);
        toolbar.setPadding(new Insets(AppTheme.SPACING_MD, AppTheme.SPACING_LG, AppTheme.SPACING_MD, AppTheme.SPACING_LG));
        toolbar.getStyleClass().add("section-box");

        // Group mode toggle
        groupModeCheck = new CheckBox("Group Mode");
        groupModeCheck.getStyleClass().add("styled-checkbox");
        groupModeCheck.setTooltip(new Tooltip("Split IPs into separate SPF/DMARC configurations per group"));

        // Vertical divider
        Separator divider = new Separator(javafx.geometry.Orientation.VERTICAL);
        divider.getStyleClass().add("separator-line-vertical");
        divider.setPrefHeight(24);

        Label modeHint = new Label("Configure all IPs under a single SPF/DMARC record, or split into groups");
        modeHint.getStyleClass().add("label-helper");

        toolbar.getChildren().addAll(groupModeCheck, divider, modeHint);
        return toolbar;
    }

    /**
     * Big friendly empty-state card shown when Group Mode is on but the user
     * hasn't added any groups. Offers three routes: Add Group, Auto-Group
     * (by instance-name prefix), or Load Preset.
     */
    private VBox buildEmptyGroupsHero() {
        VBox hero = new VBox(AppTheme.SPACING_MD);
        hero.setAlignment(Pos.CENTER);
        hero.setPadding(new Insets(AppTheme.SPACING_XXL, AppTheme.SPACING_XL, AppTheme.SPACING_XXL, AppTheme.SPACING_XL));
        hero.setStyle(
                "-fx-background-color: " + AppTheme.bgSecondary() + ";"
                        + "-fx-border-color: " + AppTheme.border() + ";"
                        + "-fx-border-radius: 12; -fx-background-radius: 12;"
                        + "-fx-border-width: 1; -fx-border-style: dashed;");

        FontIcon icon = new FontIcon(FontAwesomeSolid.LAYER_GROUP);
        icon.setIconSize(36);
        icon.setIconColor(Color.web(AppTheme.PRIMARY));

        Label title = new Label("No groups configured yet");
        title.getStyleClass().add("label-title");

        Label subtitle = new Label("Split " + publicIps.size() + " IP"
                + (publicIps.size() == 1 ? "" : "s")
                + " into groups that each get their own SPF/DMARC configuration.");
        subtitle.setWrapText(true);
        subtitle.setMaxWidth(420);
        subtitle.setStyle("-fx-text-alignment: center;");
        subtitle.getStyleClass().add("label-caption");

        Button addBtn = new Button("Add Group");
        FontIcon addIcon = new FontIcon(FontAwesomeSolid.PLUS);
        addIcon.setIconSize(12);
        addBtn.setGraphic(addIcon);
        StyleUtils.applySuccessButton(addBtn);
        addBtn.setOnAction(e -> { addSpfGroup(); scheduleAutoSave(); });

        Button autoBtn = new Button("Auto-Group by instance name");
        FontIcon autoIcon = new FontIcon(FontAwesomeSolid.MAGIC);
        autoIcon.setIconSize(12);
        autoBtn.setGraphic(autoIcon);
        StyleUtils.applyAccentButton(autoBtn);
        autoBtn.setOnAction(e -> autoGroupSpf());

        HBox actions = new HBox(AppTheme.SPACING_MD, addBtn, autoBtn);
        actions.setAlignment(Pos.CENTER);

        Label presetHint = new Label("Or open Presets in the toolbar above to load a saved configuration.");
        presetHint.getStyleClass().add("label-helper");
        presetHint.setStyle("-fx-text-alignment: center;");
        presetHint.setWrapText(true);
        presetHint.setMaxWidth(420);

        hero.getChildren().addAll(icon, title, subtitle, actions, presetHint);
        return hero;
    }

    private HBox buildGroupToolbar() {
        HBox toolbar = new HBox(AppTheme.SPACING_SM);
        toolbar.setAlignment(Pos.CENTER_LEFT);
        toolbar.setPadding(new Insets(AppTheme.SPACING_SM, 0, AppTheme.SPACING_SM, 0));

        Button autoGroupBtn = new Button("Auto-Group");
        FontIcon autoGroupIcon = new FontIcon(FontAwesomeSolid.MAGIC);
        autoGroupIcon.setIconSize(13);
        autoGroupBtn.setGraphic(autoGroupIcon);
        StyleUtils.applyAccentButton(autoGroupBtn);
        autoGroupBtn.setOnAction(e -> autoGroupSpf());

        Button addGroupBtn = new Button("Add Group");
        FontIcon addGroupIcon = new FontIcon(FontAwesomeSolid.PLUS);
        addGroupIcon.setIconSize(13);
        addGroupBtn.setGraphic(addGroupIcon);
        StyleUtils.applySuccessButton(addGroupBtn);
        addGroupBtn.setOnAction(e -> { addSpfGroup(); scheduleAutoSave(); });

        Separator divider = new Separator(javafx.geometry.Orientation.VERTICAL);
        divider.getStyleClass().add("separator-line-vertical");
        divider.setPrefHeight(24);

        groupWipeCheck = new CheckBox("Wipe ALL existing A & TXT records across all groups before apply");
        groupWipeCheck.getStyleClass().addAll("styled-checkbox", "label-error");
        groupWipeCheck.setTooltip(new Tooltip("Delete ALL existing A and TXT records on each domain before applying new SPF/DMARC records"));
        // Type-to-confirm on enable — destructive and global.
        groupWipeCheck.setOnAction(e -> {
            if (groupWipeCheck.isSelected()) {
                boolean ok = com.agency.mtacontrol.ui.components.iprenewal.GroupCardHelpers
                        .confirmDestructive("Wipe DNS Records (global)",
                                "This will delete ALL A and TXT records for EVERY group's domain before applying new ones.",
                                null);
                if (!ok) groupWipeCheck.setSelected(false);
            }
        });

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        // Presets menu — save current groups as a named preset, load later.
        javafx.scene.control.MenuButton presetsBtn = new javafx.scene.control.MenuButton("Presets");
        FontIcon presetsIcon = new FontIcon(FontAwesomeSolid.SAVE);
        presetsIcon.setIconSize(12);
        presetsBtn.setGraphic(presetsIcon);
        presetsBtn.getStyleClass().addAll("button", "button-sm");
        presetsBtn.setOnShowing(evt -> rebuildPresetsMenu(presetsBtn));
        rebuildPresetsMenu(presetsBtn);

        // Active-preset badge next to the Presets button — shows the currently
        // loaded preset name (with • prefix when dirty) so users know where
        // auto-save goes.
        presetBadge = new Label();
        presetBadge.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.TEXT_SECONDARY
                + "; -fx-font-weight: 600; -fx-padding: 0 6 0 6;");
        presetBadge.setVisible(false); presetBadge.setManaged(false);

        // Debounced auto-save into the currently loaded preset. User edits a
        // group → 800 ms later we snapshot the whole group list back onto the
        // same preset key. If no preset is loaded, this is a no-op.
        presetAutoSaveDebounce.setOnFinished(ev -> autoSaveCurrentPreset());

        toolbar.getChildren().addAll(autoGroupBtn, addGroupBtn, divider, groupWipeCheck, spacer,
                presetBadge, presetsBtn);
        return toolbar;
    }

    private void rebuildPresetsMenu(javafx.scene.control.MenuButton presetsBtn) {
        presetsBtn.getItems().clear();

        // ── Save (to current) ──────────────────────────────────────────────
        // Only enabled when a preset is loaded. Fires a silent overwrite —
        // no name prompt, no confirmation — because the user's intent is
        // explicit ("save my changes to this preset").
        saveToCurrentItem = new javafx.scene.control.MenuItem();
        saveToCurrentItem.setOnAction(e -> saveToCurrentPreset());
        updateSaveToCurrentMenuItem();

        javafx.scene.control.MenuItem saveAs = new javafx.scene.control.MenuItem("Save as new preset…");
        saveAs.setOnAction(e -> promptSavePreset());

        javafx.scene.control.Menu loadMenu = new javafx.scene.control.Menu("Load preset");
        javafx.scene.control.Menu deleteMenu = new javafx.scene.control.Menu("Delete preset");
        java.util.LinkedHashMap<String, PresetRef> merged = mergedPresets();
        if (merged.isEmpty()) {
            javafx.scene.control.MenuItem empty = new javafx.scene.control.MenuItem("(no presets saved)");
            empty.setDisable(true);
            loadMenu.getItems().add(empty);
            javafx.scene.control.MenuItem empty2 = new javafx.scene.control.MenuItem("(no presets saved)");
            empty2.setDisable(true);
            deleteMenu.getItems().add(empty2);
        } else {
            for (PresetRef ref : merged.values()) {
                // Mark currently-loaded with ✓, tag wizard-imported presets with
                // a (wizard) suffix so users know the preset originated there and
                // will be converted on load.
                String tag = ref.source == PresetRef.Source.WIZARD ? "   (wizard)" : "";
                String loadLabel = (ref.name.equals(currentPresetName) ? "✓  " : "     ") + ref.name + tag;
                javafx.scene.control.MenuItem load = new javafx.scene.control.MenuItem(loadLabel);
                load.setOnAction(e -> loadPreset(ref.name));
                loadMenu.getItems().add(load);
                javafx.scene.control.MenuItem del = new javafx.scene.control.MenuItem(ref.name + tag);
                del.setOnAction(e -> deletePreset(ref.name));
                deleteMenu.getItems().add(del);
            }
        }
        presetsBtn.getItems().addAll(saveToCurrentItem, saveAs,
                new javafx.scene.control.SeparatorMenuItem(),
                loadMenu, deleteMenu);
    }

    /** Refresh the "Save" (to current) menu item label + enablement based on
     *  whether a preset is loaded and whether there are unsaved changes. */
    private void updateSaveToCurrentMenuItem() {
        if (saveToCurrentItem == null) return;
        if (currentPresetName == null) {
            saveToCurrentItem.setText("Save (no preset loaded)");
            saveToCurrentItem.setDisable(true);
        } else {
            saveToCurrentItem.setText(currentPresetDirty
                    ? "Save  →  '" + currentPresetName + "'  (unsaved changes)"
                    : "Save  →  '" + currentPresetName + "'");
            saveToCurrentItem.setDisable(!currentPresetDirty);
        }
    }

    /** Refresh the badge next to the MenuButton and the Save menu item. */
    private void refreshPresetUi() {
        if (presetBadge != null) {
            if (currentPresetName == null) {
                presetBadge.setVisible(false);
                presetBadge.setManaged(false);
            } else {
                presetBadge.setText((currentPresetDirty ? "● " : "") + currentPresetName);
                presetBadge.setVisible(true);
                presetBadge.setManaged(true);
            }
        }
        updateSaveToCurrentMenuItem();
    }

    /** Mark the working state as changed vs the loaded preset + queue an
     *  auto-save debounce. Called by every autoSave hook path. */
    private void markPresetDirty() {
        if (currentPresetName == null) return;
        if (!currentPresetDirty) {
            currentPresetDirty = true;
            refreshPresetUi();
        }
        presetAutoSaveDebounce.playFromStart();
    }

    /** Silent save-to-current path: snapshot current groups into the loaded
     *  preset, persist, clear dirty flag. Called by the auto-save debounce
     *  and by the Save menu item. Writes to both namespaces. */
    private void saveToCurrentPreset() {
        if (currentPresetName == null) return;
        try {
            dualWritePreset(currentPresetName);
            persistPresets();
            currentPresetDirty = false;
            refreshPresetUi();
            auditPreset(com.agency.mtacontrol.security.UserSession.AuditAction.PRESET_SAVE,
                    currentPresetName);
            log.debug("Auto-saved preset '{}'", currentPresetName);
        } catch (Exception ex) {
            log.warn("Auto-save of preset '{}' failed: {}", currentPresetName, ex.getMessage());
        }
    }

    private void autoSaveCurrentPreset() {
        if (currentPresetName != null && currentPresetDirty) saveToCurrentPreset();
    }

    /** Cached workspace for the life of this dialog — mutating presets in place
     *  only works if reads and writes share the same instance. */
    private com.agency.mtacontrol.model.UserWorkspace cachedWorkspace;

    private com.agency.mtacontrol.model.UserWorkspace workspace() {
        if (cachedWorkspace != null) return cachedWorkspace;
        if (vaultService == null) return null;
        String username = effectiveUsername();
        if (username == null) return null;
        cachedWorkspace = vaultService.loadUserWorkspace(username);
        if (cachedWorkspace == null) return null;
        // One-time-per-user migration. Each user gets their own copy of any
        // legacy shared presets; we do NOT clear the shared field, so a
        // second user opening this dialog later still gets the same starting
        // point instead of finding it empty (first-user-wins data theft).
        // After this user's first migration, the flag prevents re-reading
        // the shared field, so subsequent edits stay isolated per-user.
        java.util.Map<String, String> wsMap = cachedWorkspace.getSpfDmarcDialogPresets();
        if (wsMap.isEmpty() && !cachedWorkspace.isLegacyMigrated("spfDmarcDialogPresets")
                && vaultService.getCurrentVault() != null
                && vaultService.getCurrentVault().getSettings() != null) {
            java.util.Map<String, String> legacy =
                    vaultService.getCurrentVault().getSettings().getSpfDmarcDialogPresets();
            if (legacy != null && !legacy.isEmpty()) {
                wsMap.putAll(legacy);
                log.info("One-time legacy SPF/DMARC presets migration for '{}' — copied {} preset(s)",
                        username, wsMap.size());
            }
            cachedWorkspace.markLegacyMigrated("spfDmarcDialogPresets");
            vaultService.saveUserWorkspaceAsync(username, cachedWorkspace);
        }
        return cachedWorkspace;
    }

    /** Local (dialog-native) namespace — JSON of List&lt;SpfGroupData&gt; keyed by preset name. */
    private java.util.Map<String, String> currentPresetsMap() {
        com.agency.mtacontrol.model.UserWorkspace ws = workspace();
        return ws != null ? ws.getSpfDmarcDialogPresets() : java.util.Collections.emptyMap();
    }

    /** Wizard namespace — JSON of List&lt;IPRenewalModel.SpfGroupConfig&gt; keyed by preset name.
     *  Same storage the IP Renewal Wizard SPF step uses, so presets saved there
     *  show up here and vice versa. */
    private java.util.Map<String, String> wizardPresetsMap() {
        com.agency.mtacontrol.model.UserWorkspace ws = workspace();
        return ws != null ? ws.getSpfGroupPresets() : java.util.Collections.emptyMap();
    }

    /** Merged view of BOTH namespaces — names from the dialog map win when both
     *  have the same key, since the dialog format carries richer fields (IPs).
     *  Used by the menu rendering so users see every preset in one place. */
    private java.util.LinkedHashMap<String, PresetRef> mergedPresets() {
        java.util.LinkedHashMap<String, PresetRef> out = new java.util.LinkedHashMap<>();
        java.util.Map<String, String> dialogMap = currentPresetsMap();
        java.util.Map<String, String> wizardMap = wizardPresetsMap();
        if (dialogMap != null) {
            for (String name : dialogMap.keySet()) out.put(name, new PresetRef(name, PresetRef.Source.DIALOG));
        }
        if (wizardMap != null) {
            for (String name : wizardMap.keySet()) out.putIfAbsent(name, new PresetRef(name, PresetRef.Source.WIZARD));
        }
        return out;
    }

    /** Record identifying a preset by name + which namespace it originated from. */
    private static final class PresetRef {
        enum Source { DIALOG, WIZARD }
        final String name;
        final Source source;
        PresetRef(String name, Source source) { this.name = name; this.source = source; }
    }

    private String effectiveUsername() {
        try { return com.agency.mtacontrol.security.ImpersonationContext.effectiveUsername(); }
        catch (Throwable t) { return null; }
    }

    private void persistPresets() {
        if (vaultService == null || cachedWorkspace == null) return;
        String username = effectiveUsername();
        if (username == null) return;
        vaultService.saveUserWorkspaceAsync(username, cachedWorkspace);
    }

    // ==================== Cross-namespace preset sharing ====================
    //
    // The standalone dialog's SpfGroupData and the IP Renewal Wizard's
    // SpfGroupConfig hold the same settings but target different things
    // (IPs vs instance IDs). The converters below move what we can; the
    // target list is empty in the destination format because IPs aren't
    // instance IDs and vice versa — the loading dialog substitutes its own
    // current target selection.

    /** Convert a dialog-native SpfGroupData to the wizard's SpfGroupConfig so
     *  presets saved here appear in the wizard's preset list. */
    private static com.agency.mtacontrol.ui.components.iprenewal.IPRenewalModel.SpfGroupConfig
            toWizardConfig(SpfGroupData d) {
        var cfg = new com.agency.mtacontrol.ui.components.iprenewal.IPRenewalModel.SpfGroupConfig();
        if (d == null) return cfg;
        cfg.name = d.name;
        cfg.subdomain = d.subdomain;
        cfg.spfPolicy = d.spfPolicy != null ? d.spfPolicy : "-all";
        cfg.dmarcPolicy = d.dmarcPolicy != null ? d.dmarcPolicy : "quarantine";
        cfg.dmarcEmail = d.dmarcEmail;
        cfg.dnsProvider = d.provider;
        cfg.dnsAccount = d.account;
        cfg.dnsDomain = d.domain;
        cfg.wipeOldRecords = d.wipeExisting;
        cfg.addARecords = d.addARecords;
        cfg.allIpsForARecords = d.allIpsForARecords;
        cfg.aRecordCount = Math.max(1, d.aRecordCount);
        // instanceIds stays empty — the wizard will populate from current selection
        return cfg;
    }

    /** Convert a wizard SpfGroupConfig back into a dialog SpfGroupData for load.
     *  Uses the dialog's currently-visible IPs as the IP list since SpfGroupConfig
     *  doesn't carry IPs (only instance IDs). */
    private SpfGroupData fromWizardConfig(
            com.agency.mtacontrol.ui.components.iprenewal.IPRenewalModel.SpfGroupConfig cfg) {
        SpfGroupData d = new SpfGroupData();
        if (cfg == null) return d;
        d.name = cfg.name;
        d.subdomain = cfg.subdomain;
        d.spfPolicy = cfg.spfPolicy;
        d.dmarcPolicy = cfg.dmarcPolicy;
        d.dmarcEmail = cfg.dmarcEmail;
        d.provider = cfg.dnsProvider;
        d.account = cfg.dnsAccount;
        d.domain = cfg.dnsDomain;
        d.wipeExisting = cfg.wipeOldRecords;
        d.addARecords = cfg.addARecords;
        d.allIpsForARecords = cfg.allIpsForARecords;
        d.aRecordCount = Math.max(1, cfg.aRecordCount);
        // Seed IPs from whatever the dialog currently knows about — the user
        // can adjust after load. Wizard-saved presets don't carry IPs.
        d.ips = new java.util.ArrayList<>(publicIps);
        return d;
    }

    /** Serialize a list of dialog groups into BOTH namespaces so the wizard
     *  can see them too. Called on every save path. */
    private void dualWritePreset(String name) throws Exception {
        String dialogJson = JSON.writeValueAsString(groupConfigModels);
        java.util.List<com.agency.mtacontrol.ui.components.iprenewal.IPRenewalModel.SpfGroupConfig> wizardList =
                new java.util.ArrayList<>();
        for (SpfGroupData d : groupConfigModels) wizardList.add(toWizardConfig(d));
        String wizardJson = JSON.writeValueAsString(wizardList);
        com.agency.mtacontrol.model.UserWorkspace ws = workspace();
        if (ws == null) return;
        ws.getSpfDmarcDialogPresets().put(name, dialogJson);
        ws.getSpfGroupPresets().put(name, wizardJson);
    }

    private void promptSavePreset() {
        javafx.scene.control.TextInputDialog dlg = new javafx.scene.control.TextInputDialog();
        dlg.setTitle("Save SPF/DMARC Preset");
        dlg.setHeaderText("Name this preset so you can load it later");
        dlg.setContentText("Preset name:");
        dlg.showAndWait().ifPresent(raw -> {
            if (raw == null) return;
            String name = raw.trim();
            // Validation: non-empty, sane length, safe chars
            if (name.isEmpty()) {
                ToastNotification.warning("Preset name cannot be empty");
                return;
            }
            if (name.length() > 64) {
                ToastNotification.warning("Preset name too long (max 64 chars)");
                return;
            }
            if (!name.matches("[A-Za-z0-9 _.\\-]+")) {
                ToastNotification.warning("Preset name can only contain letters, digits, spaces, . _ -");
                return;
            }
            // Duplicate warning — confirm overwrite
            java.util.Map<String, String> map = currentPresetsMap();
            if (map.containsKey(name)) {
                javafx.scene.control.Alert confirm = new javafx.scene.control.Alert(
                        javafx.scene.control.Alert.AlertType.CONFIRMATION);
                confirm.setTitle("Overwrite Preset?");
                confirm.setHeaderText("A preset named '" + name + "' already exists");
                confirm.setContentText("Overwrite it with the current configuration?");
                var choice = confirm.showAndWait();
                if (choice.isEmpty() || choice.get() != javafx.scene.control.ButtonType.OK) return;
            }
            try {
                // Write to BOTH namespaces so the wizard's SPF step sees it too.
                dualWritePreset(name);
                persistPresets();
                auditPreset(com.agency.mtacontrol.security.UserSession.AuditAction.PRESET_SAVE, name);
                currentPresetName = name;
                currentPresetDirty = false;
                refreshPresetUi();
                ToastNotification.success("Saved preset: " + name);
            } catch (Exception ex) {
                ToastNotification.error("Failed to save preset: " + ex.getMessage());
            }
        });
    }

    /** Fixed-width leading label for a group-card form row — matches the
     *  wizard's SpfGroupPanelView column alignment so labels line up. */
    private static Label rowLabel(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("label-field");
        l.setMinWidth(120);
        l.setPrefWidth(120);
        return l;
    }

    /** Inline label (no fixed width) used between two controls on the same
     *  row, e.g. between SPF combo and DMARC combo. */
    private static Label inlineLabel(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("label-field");
        l.setPadding(new Insets(0, 0, 0, AppTheme.SPACING_SM));
        return l;
    }

    private void auditPreset(com.agency.mtacontrol.security.UserSession.AuditAction action,
                             String presetName) {
        try {
            com.agency.mtacontrol.security.AuditLogger.getInstance()
                    .log(action, "SPF/DMARC preset: " + presetName);
        } catch (Exception ignored) { /* audit must never break UI */ }
    }

    @SuppressWarnings("unchecked")
    private void loadPreset(String name) {
        // Try dialog-native format first (richer, carries IPs). Fall back to
        // the wizard's SpfGroupConfig format if this preset was saved from the
        // wizard step. In both cases we end up with a List<SpfGroupData>.
        List<SpfGroupData> loaded = null;
        String dialogJson = currentPresetsMap().get(name);
        if (dialogJson != null && !dialogJson.isBlank()) {
            try {
                loaded = JSON.readValue(dialogJson,
                        JSON.getTypeFactory().constructCollectionType(List.class, SpfGroupData.class));
            } catch (Exception ex) {
                log.warn("Dialog-format preset '{}' is corrupt; falling through to wizard format: {}",
                        name, ex.getMessage());
            }
        }
        if (loaded == null) {
            String wizardJson = wizardPresetsMap().get(name);
            if (wizardJson != null && !wizardJson.isBlank()) {
                try {
                    List<com.agency.mtacontrol.ui.components.iprenewal.IPRenewalModel.SpfGroupConfig> cfgs =
                            JSON.readValue(wizardJson, JSON.getTypeFactory().constructCollectionType(
                                    List.class,
                                    com.agency.mtacontrol.ui.components.iprenewal.IPRenewalModel.SpfGroupConfig.class));
                    loaded = new java.util.ArrayList<>();
                    for (var cfg : cfgs) loaded.add(fromWizardConfig(cfg));
                } catch (Exception ex) {
                    ToastNotification.error("Wizard-format preset corrupt, cannot load: " + ex.getMessage());
                    return;
                }
            }
        }
        if (loaded == null) {
            ToastNotification.warning("Preset not found: " + name);
            return;
        }
        // Confirm replace when current config is non-empty
        if (!groupConfigModels.isEmpty()) {
            javafx.scene.control.Alert confirm = new javafx.scene.control.Alert(
                    javafx.scene.control.Alert.AlertType.CONFIRMATION);
            confirm.setTitle("Replace Current Groups?");
            confirm.setHeaderText("Loading preset '" + name + "' will replace your current " +
                    groupConfigModels.size() + " group(s)");
            confirm.setContentText("Continue?");
            var choice = confirm.showAndWait();
            if (choice.isEmpty() || choice.get() != javafx.scene.control.ButtonType.OK) return;
        }
        // Block auto-save during the rebuild so we don't mark the freshly-
        // loaded preset as dirty from our own group-card restore.
        boolean prev = suppressAutoSave;
        suppressAutoSave = true;
        try {
            groupConfigModels.clear();
            // Only drop group-card VBoxes (they carry a SpfGroupData userData).
            // Clearing everything wipes the Add/Auto/Wipe/Presets toolbar too —
            // the bug that made the dialog unusable after loading a preset.
            groupsContainer.getChildren().removeIf(n -> n instanceof VBox && n.getUserData() != null);
            for (SpfGroupData gd : loaded) {
                addSpfGroupFromData(gd);
            }
        } finally {
            suppressAutoSave = prev;
        }
        currentPresetName = name;
        currentPresetDirty = false;
        refreshPresetUi();
        refreshStats();
        auditPreset(com.agency.mtacontrol.security.UserSession.AuditAction.PRESET_LOAD, name);
        ToastNotification.success("Loaded preset: " + name);
    }

    private void deletePreset(String name) {
        // Confirm — deleting a preset is undoable only by re-saving.
        javafx.scene.control.Alert confirm = new javafx.scene.control.Alert(
                javafx.scene.control.Alert.AlertType.CONFIRMATION);
        confirm.setTitle("Delete Preset?");
        confirm.setHeaderText("Delete preset '" + name + "'?");
        confirm.setContentText("This cannot be undone.");
        var choice = confirm.showAndWait();
        if (choice.isEmpty() || choice.get() != javafx.scene.control.ButtonType.OK) return;
        // Delete from BOTH namespaces so the preset disappears from the wizard too.
        boolean removedDialog = currentPresetsMap().remove(name) != null;
        boolean removedWizard = wizardPresetsMap().remove(name) != null;
        if (removedDialog || removedWizard) {
            persistPresets();
            auditPreset(com.agency.mtacontrol.security.UserSession.AuditAction.PRESET_DELETE, name);
            if (name.equals(currentPresetName)) {
                currentPresetName = null;
                currentPresetDirty = false;
                refreshPresetUi();
            }
            ToastNotification.success("Deleted preset: " + name);
        }
    }

    /**
     * Build a group card from saved {@link SpfGroupData}. Mirrors what
     * {@link #loadGroupsFromVault} does for the autosave draft — shared by
     * the Load-preset path so restored presets pick up DNS account/domain
     * restoration, policy fields, etc.
     */
    private void addSpfGroupFromData(SpfGroupData gd) {
        if (gd == null) return;
        addSpfGroupCard(gd.name != null ? gd.name : "Group",
                gd.ips != null ? gd.ips : new ArrayList<>(), gd);
    }

    private VBox buildProviderCard() {
        VBox section = StyleUtils.createSectionBox("DNS Provider", FontAwesomeSolid.CLOUD);

        providerCombo = new ComboBox<>(FXCollections.observableArrayList("Cloudflare", "GoDaddy", "Namecheap", "DeSec"));
        providerCombo.setPromptText("Select DNS provider");
        providerCombo.setMaxWidth(Double.MAX_VALUE);
        providerCombo.setOnAction(e -> onProviderChanged());
        StyleUtils.applyComboBox(providerCombo);

        accountCombo = new ComboBox<>();
        accountCombo.setPromptText("Select account");
        accountCombo.setMaxWidth(Double.MAX_VALUE);
        accountCombo.setOnAction(e -> onAccountChanged());
        StyleUtils.applyComboBox(accountCombo);

        domainCombo = new ComboBox<>();
        domainCombo.setPromptText("Select domain");
        domainCombo.setMaxWidth(Double.MAX_VALUE);
        domainCombo.setOnAction(e -> updatePreview());
        StyleUtils.applyComboBox(domainCombo);

        GridPane grid = new GridPane();
        grid.setHgap(AppTheme.SPACING_MD);
        grid.setVgap(AppTheme.SPACING_SM);
        ColumnConstraints c1 = new ColumnConstraints(); c1.setPercentWidth(33.33); c1.setFillWidth(true);
        ColumnConstraints c2 = new ColumnConstraints(); c2.setPercentWidth(33.33); c2.setFillWidth(true);
        ColumnConstraints c3 = new ColumnConstraints(); c3.setPercentWidth(33.34); c3.setFillWidth(true);
        grid.getColumnConstraints().addAll(c1, c2, c3);
        grid.add(labeledField("Provider", providerCombo), 0, 0);
        grid.add(labeledField("Account", accountCombo), 1, 0);
        grid.add(labeledField("Domain", domainCombo), 2, 0);

        HBox statusBox = new HBox(6);
        statusBox.setAlignment(Pos.CENTER_LEFT);
        statusBox.setPadding(new Insets(AppTheme.SPACING_XS, 0, 0, 0));
        connectionStatusIcon = new Label();
        connectionStatusText = new Label("Select a provider to begin");
        connectionStatusText.getStyleClass().add("label-caption");
        statusBox.getChildren().addAll(connectionStatusIcon, connectionStatusText);

        section.getChildren().addAll(grid, statusBox);
        return section;
    }

    private VBox labeledField(String labelText, javafx.scene.Node field) {
        VBox box = new VBox(4);
        Label label = new Label(labelText);
        label.getStyleClass().add("label-field");
        box.getChildren().addAll(label, field);
        return box;
    }

    private VBox buildSpfCard() {
        VBox section = StyleUtils.createSectionBox("SPF Record", FontAwesomeSolid.ENVELOPE);

        enableSpfCheckbox = new CheckBox("Enable SPF Record");
        enableSpfCheckbox.setSelected(true);
        enableSpfCheckbox.getStyleClass().add("styled-checkbox");
        enableSpfCheckbox.setOnAction(e -> updatePreview());

        Separator topDivider = new Separator();
        topDivider.getStyleClass().add("separator-line");
        VBox.setMargin(topDivider, new Insets(AppTheme.SPACING_XS, 0, AppTheme.SPACING_XS, 0));

        // Record Name field with attached action buttons
        spfHostnameField = new TextField();
        spfHostnameField.setPromptText("mail, smtp, or leave empty for root");
        StyleUtils.applyTextField(spfHostnameField);
        com.agency.mtacontrol.util.DnsShortcodeProcessor.attach(spfHostnameField, "SPF");
        spfHostnameField.textProperty().addListener((obs, oldVal, newVal) -> {
            if (newVal != null && !newVal.isEmpty()) {
                useRootCheckbox.setSelected(false);
            }
            updatePreview();
        });
        HBox.setHgrow(spfHostnameField, Priority.ALWAYS);

        Button randomHostnameBtn = new Button("Random");
        FontIcon randomIcon = new FontIcon(FontAwesomeSolid.DICE);
        randomIcon.setIconSize(12);
        randomHostnameBtn.setGraphic(randomIcon);
        StyleUtils.applySuccessButton(randomHostnameBtn);
        randomHostnameBtn.setTooltip(new Tooltip("Generate random hostname"));
        randomHostnameBtn.setOnAction(e -> {
            com.agency.mtacontrol.util.DnsShortcodeProcessor.generateIntoField(spfHostnameField, "SPF");
            useRootCheckbox.setSelected(false);
        });

        Button regenerateBtn = new Button();
        FontIcon refreshIcon = new FontIcon(FontAwesomeSolid.SYNC_ALT);
        refreshIcon.setIconSize(12);
        regenerateBtn.setGraphic(refreshIcon);
        StyleUtils.applyGhostButton(regenerateBtn);
        regenerateBtn.setTooltip(new Tooltip("Regenerate random name"));
        regenerateBtn.setOnAction(e -> {
            com.agency.mtacontrol.util.DnsShortcodeProcessor.generateIntoField(spfHostnameField, "SPF");
            useRootCheckbox.setSelected(false);
        });

        HBox hostControls = new HBox(AppTheme.SPACING_SM, spfHostnameField, randomHostnameBtn, regenerateBtn);
        hostControls.setAlignment(Pos.CENTER_LEFT);

        VBox hostnameBox = new VBox(4);
        Label hostnameLabel = new Label("Record Name");
        hostnameLabel.getStyleClass().add("label-field");
        hostnameBox.getChildren().addAll(hostnameLabel, hostControls);

        // Option checkboxes — grouped on a single row
        useRootCheckbox = new CheckBox("Use @ (root)");
        useRootCheckbox.getStyleClass().add("styled-checkbox");
        useRootCheckbox.setSelected(true);
        useRootCheckbox.setOnAction(e -> {
            if (useRootCheckbox.isSelected()) spfHostnameField.setText("");
            updatePreview();
        });

        includeACheckbox = new CheckBox("Include A record");
        includeACheckbox.getStyleClass().add("styled-checkbox");
        includeACheckbox.setOnAction(e -> updatePreview());

        includeMxCheckbox = new CheckBox("Include MX servers");
        includeMxCheckbox.getStyleClass().add("styled-checkbox");
        includeMxCheckbox.setOnAction(e -> updatePreview());

        HBox optionsRow = new HBox(AppTheme.SPACING_XL, useRootCheckbox, includeACheckbox, includeMxCheckbox);
        optionsRow.setAlignment(Pos.CENTER_LEFT);
        optionsRow.setPadding(new Insets(AppTheme.SPACING_XS, 0, 0, 0));

        // Policy full-width
        spfPolicyCombo = new ComboBox<>(FXCollections.observableArrayList(
                "-all (Fail - Strict)",
                "~all (SoftFail - Recommended)",
                "?all (Neutral)"
        ));
        spfPolicyCombo.setValue("~all (SoftFail - Recommended)");
        spfPolicyCombo.setMaxWidth(Double.MAX_VALUE);
        spfPolicyCombo.setOnAction(e -> updatePreview());
        StyleUtils.applyComboBox(spfPolicyCombo);

        VBox policyBox = labeledField("SPF Policy", spfPolicyCombo);

        section.getChildren().addAll(enableSpfCheckbox, topDivider, hostnameBox, optionsRow, policyBox);
        return section;
    }

    private VBox buildDmarcCard() {
        VBox section = StyleUtils.createSectionBox("DMARC Record", FontAwesomeSolid.CHECK_DOUBLE);

        enableDmarcCheckbox = new CheckBox("Enable DMARC Record");
        enableDmarcCheckbox.setSelected(true);
        enableDmarcCheckbox.getStyleClass().add("styled-checkbox");
        enableDmarcCheckbox.setOnAction(e -> updatePreview());

        Separator topDivider = new Separator();
        topDivider.getStyleClass().add("separator-line");
        VBox.setMargin(topDivider, new Insets(AppTheme.SPACING_XS, 0, AppTheme.SPACING_XS, 0));

        dmarcPolicyCombo = new ComboBox<>(FXCollections.observableArrayList(
                "reject (Strict)", "quarantine (Medium)", "none (Monitor)"
        ));
        dmarcPolicyCombo.setValue("reject (Strict)");
        dmarcPolicyCombo.setMaxWidth(Double.MAX_VALUE);
        dmarcPolicyCombo.setOnAction(e -> updatePreview());
        StyleUtils.applyComboBox(dmarcPolicyCombo);

        dmarcPctSpinner = new Spinner<>(0, 100, 100, 10);
        dmarcPctSpinner.setMaxWidth(Double.MAX_VALUE);
        dmarcPctSpinner.valueProperty().addListener((obs, oldVal, newVal) -> updatePreview());

        subdomainPolicyCombo = new ComboBox<>(FXCollections.observableArrayList(
                "(inherit)", "reject", "quarantine", "none"
        ));
        subdomainPolicyCombo.setValue("(inherit)");
        subdomainPolicyCombo.setMaxWidth(Double.MAX_VALUE);
        subdomainPolicyCombo.setOnAction(e -> updatePreview());
        StyleUtils.applyComboBox(subdomainPolicyCombo);

        GridPane policyGrid = new GridPane();
        policyGrid.setHgap(AppTheme.SPACING_MD);
        policyGrid.setVgap(AppTheme.SPACING_SM);
        ColumnConstraints pc1 = new ColumnConstraints(); pc1.setPercentWidth(40); pc1.setFillWidth(true);
        ColumnConstraints pc2 = new ColumnConstraints(); pc2.setPercentWidth(20); pc2.setFillWidth(true);
        ColumnConstraints pc3 = new ColumnConstraints(); pc3.setPercentWidth(40); pc3.setFillWidth(true);
        policyGrid.getColumnConstraints().addAll(pc1, pc2, pc3);
        policyGrid.add(labeledField("DMARC Policy", dmarcPolicyCombo), 0, 0);
        policyGrid.add(labeledField("Apply %", dmarcPctSpinner), 1, 0);
        policyGrid.add(labeledField("Subdomain Policy", subdomainPolicyCombo), 2, 0);

        ruaEmailField = new TextField();
        ruaEmailField.setPromptText("dmarc-reports@domain.com");
        ruaEmailField.setMaxWidth(Double.MAX_VALUE);
        ruaEmailField.textProperty().addListener((obs, oldVal, newVal) -> updatePreview());
        StyleUtils.applyTextField(ruaEmailField);

        rufEmailField = new TextField();
        rufEmailField.setPromptText("(optional)");
        rufEmailField.setMaxWidth(Double.MAX_VALUE);
        rufEmailField.textProperty().addListener((obs, oldVal, newVal) -> updatePreview());
        StyleUtils.applyTextField(rufEmailField);

        GridPane reportsGrid = new GridPane();
        reportsGrid.setHgap(AppTheme.SPACING_MD);
        reportsGrid.setVgap(AppTheme.SPACING_SM);
        ColumnConstraints rc1 = new ColumnConstraints(); rc1.setPercentWidth(50); rc1.setFillWidth(true);
        ColumnConstraints rc2 = new ColumnConstraints(); rc2.setPercentWidth(50); rc2.setFillWidth(true);
        reportsGrid.getColumnConstraints().addAll(rc1, rc2);
        reportsGrid.add(labeledField("Aggregate Reports (rua)", ruaEmailField), 0, 0);
        reportsGrid.add(labeledField("Forensic Reports (ruf)", rufEmailField), 1, 0);

        section.getChildren().addAll(enableDmarcCheckbox, topDivider, policyGrid, reportsGrid);
        return section;
    }

    private VBox buildRecordPreview() {
        VBox previewCard = new VBox(AppTheme.SPACING_SM);
        previewCard.setPadding(new Insets(AppTheme.SPACING_LG));
        // Theme-aware surface — was hardcoded DARK_BG, looked wrong in light mode.
        previewCard.setStyle(
                "-fx-background-color: " + AppTheme.surfaceElevated() + ";" +
                "-fx-border-color: " + AppTheme.border() + ";");
        previewCard.getStyleClass().add("card-flat");

        Label previewTitle = new Label("Record Preview");
        previewTitle.setStyle("-fx-text-fill: " + AppTheme.accent() + ";");
        previewTitle.getStyleClass().add("label-field");

        spfPreviewLabel = new Label();
        spfPreviewLabel.setWrapText(true);
        spfPreviewLabel.setStyle("-fx-text-fill: " + AppTheme.primary() + "; -fx-padding: 6 0 2 0;");
        spfPreviewLabel.getStyleClass().add("mono");
        spfPreviewLabel.setMaxWidth(Double.MAX_VALUE);

        Separator sep = new Separator();
        sep.getStyleClass().add("separator-line");

        dmarcPreviewLabel = new Label();
        dmarcPreviewLabel.setWrapText(true);
        dmarcPreviewLabel.setStyle("-fx-text-fill: " + AppTheme.warning() + "; -fx-padding: 2 0 4 0;");
        dmarcPreviewLabel.getStyleClass().add("mono");
        dmarcPreviewLabel.setMaxWidth(Double.MAX_VALUE);

        previewCard.getChildren().addAll(previewTitle, spfPreviewLabel, sep, dmarcPreviewLabel);
        return previewCard;
    }

    private VBox buildARecordsCard() {
        VBox section = StyleUtils.createSectionBox("A Records & Options", FontAwesomeSolid.SERVER);

        // Wipe checkbox (was in provider card before)
        wipeExistingRecordsCheckbox = new CheckBox("Wipe existing A and TXT records before apply");
        wipeExistingRecordsCheckbox.setSelected(false);
        wipeExistingRecordsCheckbox.setTooltip(new Tooltip("Delete ALL existing records on the domain before creating new ones"));
        wipeExistingRecordsCheckbox.getStyleClass().addAll("styled-checkbox", "label-error");

        HBox aRecordRow = new HBox(AppTheme.SPACING_MD);
        aRecordRow.setAlignment(Pos.CENTER_LEFT);

        addARecordsCheckbox = new CheckBox("Add A records");
        addARecordsCheckbox.setSelected(true);
        addARecordsCheckbox.getStyleClass().add("styled-checkbox");

        ComboBox<String> aRecordModeCombo = new ComboBox<>();
        aRecordModeCombo.getItems().addAll("All IPs", "Custom count");
        aRecordModeCombo.setValue("All IPs");
        StyleUtils.applyComboBox(aRecordModeCombo);

        Spinner<Integer> aRecordCountSpinner = new Spinner<>(1, Math.max(1, publicIps.size()), publicIps.size());
        aRecordCountSpinner.setPrefWidth(90);
        aRecordCountSpinner.setEditable(true);
        aRecordCountSpinner.setVisible(false);
        aRecordCountSpinner.setManaged(false);

        Label aRecordInfo = new Label(publicIps.size() + " A records");
        aRecordInfo.getStyleClass().add("label-caption");

        aRecordModeCombo.setOnAction(e -> {
            boolean custom = "Custom count".equals(aRecordModeCombo.getValue());
            aRecordCountSpinner.setVisible(custom);
            aRecordCountSpinner.setManaged(custom);
            aRecordInfo.setText(custom ? aRecordCountSpinner.getValue() + " of " + publicIps.size() + " IPs" : publicIps.size() + " A records");
        });

        aRecordCountSpinner.valueProperty().addListener((o, ov, nv) ->
            aRecordInfo.setText(nv + " of " + publicIps.size() + " IPs"));

        addARecordsCheckbox.selectedProperty().addListener((o, ov, nv) -> {
            aRecordModeCombo.setDisable(!nv);
            aRecordInfo.setText(nv ? publicIps.size() + " A records" : "Disabled");
        });

        aRecordRow.getChildren().addAll(addARecordsCheckbox, aRecordModeCombo, aRecordCountSpinner, aRecordInfo);
        section.getChildren().addAll(aRecordRow, wipeExistingRecordsCheckbox);
        return section;
    }

    private VBox buildIpListCard() {
        VBox section = StyleUtils.createSectionBox("IP Addresses (" + publicIps.size() + ")", FontAwesomeSolid.NETWORK_WIRED);

        // Collapsible IP list — hidden by default (72 labels is heavy)
        FlowPane ipFlow = new FlowPane(6, 6);
        ipFlow.setPadding(new Insets(AppTheme.SPACING_SM, 0, 0, 0));
        ipFlow.setVisible(false);
        ipFlow.setManaged(false);

        Button toggleBtn = new Button("Show IPs");
        FontIcon eyeIcon = new FontIcon(FontAwesomeSolid.EYE);
        eyeIcon.setIconSize(12);
        toggleBtn.setGraphic(eyeIcon);
        StyleUtils.applySecondaryButton(toggleBtn);
        toggleBtn.setOnAction(e -> {
            boolean show = !ipFlow.isVisible();
            ipFlow.setVisible(show);
            ipFlow.setManaged(show);
            toggleBtn.setText(show ? "Hide IPs" : "Show IPs");
            // Lazy-load IP badges on first expand
            if (show && ipFlow.getChildren().isEmpty()) {
                for (String ip : publicIps) {
                    Label ipBadge = new Label(ip);
                    ipBadge.getStyleClass().addAll("chip", "mono");
                    ipFlow.getChildren().add(ipBadge);
                }
            }
        });

        Label countLabel = new Label(publicIps.size() + " IP addresses assigned");
        countLabel.getStyleClass().add("label-caption");

        HBox headerRow = new HBox(AppTheme.SPACING_MD);
        headerRow.setAlignment(Pos.CENTER_LEFT);
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        headerRow.getChildren().addAll(countLabel, spacer, toggleBtn);

        section.getChildren().addAll(headerRow, ipFlow);
        return section;
    }

    private HBox buildActionBar() {
        HBox actionBar = new HBox(AppTheme.SPACING_SM);
        actionBar.setAlignment(Pos.CENTER_LEFT);
        actionBar.setPadding(new Insets(AppTheme.SPACING_MD, AppTheme.SPACING_XL, AppTheme.SPACING_MD, AppTheme.SPACING_XL));
        actionBar.getStyleClass().add("dialog-footer");

        // Regenerate All Names
        Button regenAllBtn = new Button("Regenerate Names");
        FontIcon regenIcon = new FontIcon(FontAwesomeSolid.SYNC_ALT);
        regenIcon.setIconSize(12);
        regenAllBtn.setGraphic(regenIcon);
        StyleUtils.applyAccentButton(regenAllBtn);
        regenAllBtn.setTooltip(new Tooltip("Generate fresh unique names for ALL SPF subdomains"));
        regenAllBtn.setOnAction(e -> regenerateAllSpfNames());

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        // Copy Records
        copyRecordsButton = new Button("Copy Records");
        FontIcon copyIcon = new FontIcon(FontAwesomeSolid.COPY);
        copyIcon.setIconSize(13);
        copyRecordsButton.setGraphic(copyIcon);
        StyleUtils.applySecondaryButton(copyRecordsButton);
        copyRecordsButton.setOnAction(e -> copyRecordsToClipboard());

        // Apply button — routes straight through the unified runner. The
        // legacy in-dialog execution panel + background/pause controls have
        // been retired; the runner owns pause/stop/retry for every operation.
        applyButton = new Button("Apply Records");
        FontIcon applyIcon = new FontIcon(FontAwesomeSolid.CHECK);
        applyIcon.setIconSize(13);
        applyButton.setGraphic(applyIcon);
        StyleUtils.applyPrimaryButton(applyButton);
        applyButton.setOnAction(e -> launchInAdvancedRunner());

        actionBar.getChildren().addAll(regenAllBtn, spacer, copyRecordsButton, applyButton);
        return actionBar;
    }

    /**
     * Build a {@link SpfDmarcOperation.Input} from the current form state
     * (supports both single mode and group mode) and launch the unified
     * {@link com.agency.mtacontrol.service.operation.view.OperationRunnerView}.
     * Closes this dialog once the runner takes over.
     */
    private void launchInAdvancedRunner() {
        boolean isGroupMode = groupModeCheck != null && groupModeCheck.isSelected();
        List<com.agency.mtacontrol.service.operation.impl.SpfDmarcOperation.GroupRequest> groups = new ArrayList<>();

        if (isGroupMode) {
            // Validate every group up front and tell the user EXACTLY which
            // ones are incomplete + why. The previous behavior silently
            // filtered out any group missing provider/account/domain — so a
            // user with 3 cards saw the operation run with only 1 group and
            // had no idea where the other 2 went.
            List<SpfGroupData> validGroups = new ArrayList<>();
            List<String> incomplete = new ArrayList<>();
            int idx = 0;
            for (SpfGroupData g : groupConfigModels) {
                idx++;
                List<String> missing = new ArrayList<>();
                if (g.provider == null || g.provider.isBlank()) missing.add("DNS provider");
                if (g.account == null || g.account.isBlank()) missing.add("account");
                if (g.domain == null || g.domain.isBlank()) missing.add("domain");
                if (g.ips == null || g.ips.isEmpty()) missing.add("IPs");
                if (missing.isEmpty()) {
                    validGroups.add(g);
                } else {
                    String label = (g.name != null && !g.name.isBlank()) ? g.name : ("Group " + idx);
                    incomplete.add(label + " — missing: " + String.join(", ", missing));
                }
            }
            if (!incomplete.isEmpty()) {
                String detail = String.join("\n", incomplete);
                javafx.scene.control.Alert err = new javafx.scene.control.Alert(
                        javafx.scene.control.Alert.AlertType.ERROR);
                err.setTitle("Incomplete groups");
                err.setHeaderText(incomplete.size()
                        + " group(s) are missing required fields — cannot apply");
                err.setContentText(detail
                      + "\n\nFix or remove the listed groups, then click Apply Records again.");
                err.initOwner(getDialogPane().getScene() != null
                        ? getDialogPane().getScene().getWindow() : null);
                err.showAndWait();
                return;
            }
            if (validGroups.isEmpty()) {
                ToastNotification.warning("Add at least one group before applying.");
                return;
            }

            // Cross-group overlap detection. Group Mode is meant to SPLIT the
            // IP pool into distinct subsets — each group ships its own SPF
            // record listing only its own IPs. If the same IP ends up in
            // multiple groups, every group's SPF record contains it, which
            // (a) makes the records identical for the duplicated IP and
            // (b) usually means the operator forgot to deselect it from one
            // of the groups. Surface it explicitly and let them decide.
            Map<String, List<String>> ipToGroups = new LinkedHashMap<>();
            for (SpfGroupData gc : validGroups) {
                String groupLabel = (gc.name != null && !gc.name.isBlank()) ? gc.name : "(unnamed)";
                if (gc.ips != null) {
                    for (String ip : gc.ips) {
                        ipToGroups.computeIfAbsent(ip, k -> new ArrayList<>()).add(groupLabel);
                    }
                }
            }
            List<String> overlaps = ipToGroups.entrySet().stream()
                    .filter(e -> e.getValue().size() > 1)
                    .map(e -> e.getKey() + "  →  " + String.join(", ", e.getValue()))
                    .toList();
            if (!overlaps.isEmpty()) {
                javafx.scene.control.Alert dlg = new javafx.scene.control.Alert(
                        javafx.scene.control.Alert.AlertType.CONFIRMATION);
                dlg.setTitle("IPs assigned to multiple groups");
                dlg.setHeaderText(overlaps.size()
                        + " IP(s) appear in more than one group");
                String preview = overlaps.size() <= 10
                        ? String.join("\n", overlaps)
                        : String.join("\n", overlaps.subList(0, 10))
                          + "\n…and " + (overlaps.size() - 10) + " more";
                dlg.setContentText(
                        "Group Mode normally splits the IP pool — each group's SPF "
                      + "record lists only its own IPs. Overlapping IPs end up in "
                      + "every group's SPF record.\n\n" + preview
                      + "\n\nGo back and fix, or apply anyway?");
                javafx.scene.control.ButtonType applyAnyway = new javafx.scene.control.ButtonType(
                        "Apply anyway", javafx.scene.control.ButtonBar.ButtonData.YES);
                javafx.scene.control.ButtonType goBack = new javafx.scene.control.ButtonType(
                        "Go back", javafx.scene.control.ButtonBar.ButtonData.CANCEL_CLOSE);
                dlg.getButtonTypes().setAll(goBack, applyAnyway);
                dlg.initOwner(getDialogPane().getScene() != null
                        ? getDialogPane().getScene().getWindow() : null);
                java.util.Optional<javafx.scene.control.ButtonType> choice = dlg.showAndWait();
                if (choice.isEmpty() || choice.get() != applyAnyway) return;
            }

            for (SpfGroupData gc : validGroups) {
                Credentials creds = getCredentials(gc.provider, gc.account);
                if (creds == null) continue;
                com.agency.mtacontrol.service.operation.impl.SpfDmarcOperation.GroupRequest r =
                        new com.agency.mtacontrol.service.operation.impl.SpfDmarcOperation.GroupRequest();
                r.name = gc.name != null ? gc.name : "Group";
                r.provider = gc.provider;
                r.credentials = creds;
                r.domain = gc.domain;
                r.subdomain = gc.subdomain != null && !gc.subdomain.isBlank()
                        ? gc.subdomain : r.name.toLowerCase();
                r.ips = gc.ips != null && !gc.ips.isEmpty() ? new ArrayList<>(gc.ips) : new ArrayList<>(publicIps);
                r.addARecords = gc.addARecords;
                r.aRecordLimit = gc.addARecords && !gc.allIpsForARecords ? gc.aRecordCount : Integer.MAX_VALUE;
                // Wipe is a global flag — one toolbar checkbox controls all groups
                // so users don't tick it per group. Per-group gc.wipeExisting is
                // still preserved for forward compat but overridden here.
                r.wipeExisting = groupWipeCheck != null && groupWipeCheck.isSelected();
                fillSharedOptions(r);
                // Group Mode: per-group fields override the dialog-level
                // widgets. Each group's card has its own SPF mechanisms,
                // DMARC sp= / pct= / ruf= so the user can configure each
                // group differently. Without this, all groups would inherit
                // the (hidden, group-mode-irrelevant) dialog-level values.
                applyGroupOverrides(r, gc);
                groups.add(r);
            }
        } else {
            String provider = providerCombo.getValue();
            String accountLabel = accountCombo.getValue();
            String domain = domainCombo.getValue();
            if (provider == null || accountLabel == null || domain == null) {
                ToastNotification.warning("Please select a provider, account, and domain");
                return;
            }
            Credentials creds = getCredentials(provider, accountLabel);
            if (creds == null) {
                ToastNotification.warning("Could not find credentials for " + accountLabel);
                return;
            }
            com.agency.mtacontrol.service.operation.impl.SpfDmarcOperation.GroupRequest r =
                    new com.agency.mtacontrol.service.operation.impl.SpfDmarcOperation.GroupRequest();
            r.name = domain;
            r.provider = provider;
            r.credentials = creds;
            r.domain = domain;
            r.subdomain = getSpfHostname();
            r.ips = new ArrayList<>(publicIps);
            r.addARecords = addARecordsCheckbox.isSelected();
            r.wipeExisting = wipeExistingRecordsCheckbox.isSelected();
            fillSharedOptions(r);
            groups.add(r);
        }

        if (groups.isEmpty()) {
            ToastNotification.warning("No groups with valid credentials to apply");
            return;
        }

        com.agency.mtacontrol.service.operation.impl.SpfDmarcOperation.Input input =
                new com.agency.mtacontrol.service.operation.impl.SpfDmarcOperation.Input();
        input.groups = groups;

        com.agency.mtacontrol.service.operation.impl.SpfDmarcOperation op =
                new com.agency.mtacontrol.service.operation.impl.SpfDmarcOperation(
                        spfDmarcService,
                        (provider, creds) -> createDnsProvider(provider, creds,
                                groups.stream().filter(g -> g.provider.equals(provider))
                                        .findFirst().map(g -> g.domain).orElse("")));

        javafx.scene.Node owner = getDialogPane();
        com.agency.mtacontrol.service.operation.view.OperationLaunchSupport.launchAndExecute(owner, op, input);
        javafx.application.Platform.runLater(this::close);
    }

    /** Copy the global SPF/DMARC form options into a group request. */
    private void fillSharedOptions(com.agency.mtacontrol.service.operation.impl.SpfDmarcOperation.GroupRequest r) {
        r.enableSpf = enableSpfCheckbox.isSelected();
        r.enableDmarc = enableDmarcCheckbox.isSelected();
        r.includeA = includeACheckbox.isSelected();
        r.includeMx = includeMxCheckbox.isSelected();
        r.spfPolicy = getSpfPolicyValue();
        r.dmarcPolicy = getDmarcPolicyValue();
        r.ruaEmail = ruaEmailField.getText().trim().isEmpty() ? null : ruaEmailField.getText().trim();
        r.rufEmail = rufEmailField.getText().trim().isEmpty() ? null : rufEmailField.getText().trim();
        r.dmarcPct = dmarcPctSpinner.getValue();
        r.subdomainPolicy = getSubdomainPolicyValue();
    }

    /**
     * Override the request's SPF / DMARC fields with per-group values from
     * {@link SpfGroupData}. Called after {@link #fillSharedOptions} in Group
     * Mode so each group's own widgets take precedence over the dialog-level
     * inputs (which are hidden in group mode anyway).
     */
    private void applyGroupOverrides(
            com.agency.mtacontrol.service.operation.impl.SpfDmarcOperation.GroupRequest r,
            SpfGroupData gc) {
        if (gc == null) return;
        // SPF mechanisms — per-group checkboxes
        r.includeA = gc.includeA;
        r.includeMx = gc.includeMx;
        // SPF policy — strip the human-readable suffix ("~all (SoftFail)" → "~all")
        if (gc.spfPolicy != null && !gc.spfPolicy.isBlank()) {
            r.spfPolicy = gc.spfPolicy.split(" ")[0];
        }
        // DMARC core
        if (gc.dmarcPolicy != null && !gc.dmarcPolicy.isBlank()) {
            r.dmarcPolicy = gc.dmarcPolicy;
        }
        if (gc.dmarcEmail != null && !gc.dmarcEmail.isBlank()) {
            r.ruaEmail = gc.dmarcEmail.trim();
        }
        if (gc.rufEmail != null && !gc.rufEmail.isBlank()) {
            r.rufEmail = gc.rufEmail.trim();
        }
        // DMARC pct + sp — null sp means omit the tag entirely
        r.dmarcPct = gc.dmarcPct;
        r.subdomainPolicy = (gc.subdomainPolicy != null && !gc.subdomainPolicy.isBlank())
                ? gc.subdomainPolicy : null;
    }

    // =========================================================================
    // Helper stat methods for header
    // =========================================================================

    private int countGroups() {
        return groupConfigModels.size();
    }

    private int countDomains() {
        Set<String> domains = new HashSet<>();
        for (SpfGroupData g : groupConfigModels) {
            if (g.domain != null) domains.add(g.domain);
        }
        return Math.max(domains.size(), domainCombo != null && domainCombo.getValue() != null ? 1 : 0);
    }

    // =========================================================================
    // Event handlers (unchanged business logic)
    // =========================================================================

    private void onProviderChanged() {
        String provider = providerCombo.getValue();
        if (provider == null) return;

        accountCombo.getItems().clear();
        domainCombo.getItems().clear();
        updateConnectionStatus("pending", "Select an account");

        // A-records and wipe are always available (in their own card now)

        if (vaultService == null) return;

        Vault vault = vaultService.getCurrentVault();
        if (vault == null || vault.getVisibleCredentials() == null) return;

        for (Credentials cred : vault.getVisibleCredentials()) {
            boolean matches = switch (provider) {
                case "Cloudflare" -> cred instanceof Credentials.CloudflareCredentials;
                case "GoDaddy" -> cred instanceof Credentials.GodaddyCredentials;
                case "Namecheap" -> cred instanceof Credentials.NamecheapCredentials;
                case "DeSec" -> cred instanceof Credentials.DesecCredentials;
                default -> false;
            };

            if (matches && cred.getLabel() != null) {
                accountCombo.getItems().add(cred.getLabel());
            }
        }

        if (accountCombo.getItems().isEmpty()) {
            updateConnectionStatus("error", "No " + provider + " accounts configured");
        }
    }

    private void onAccountChanged() {
        String provider = providerCombo.getValue();
        String accountLabel = accountCombo.getValue();

        if (provider == null || accountLabel == null) return;

        domainCombo.getItems().clear();
        updateConnectionStatus("loading", "Loading domains...");

        CompletableFuture.runAsync(() -> {
            try {
                List<String> domains = loadDomainsForAccount(provider, accountLabel);
                Platform.runLater(() -> {
                    domainCombo.getItems().addAll(domains);
                    if (!domains.isEmpty()) {
                        domainCombo.setValue(domains.get(0));
                        updateConnectionStatus("success", "Connected - " + domains.size() + " domain(s)");
                    } else {
                        updateConnectionStatus("warning", "No domains found");
                    }
                });
            } catch (Exception e) {
                String friendlyMsg = ErrorSuggestionEngine.friendly(e);
                Platform.runLater(() -> updateConnectionStatus("error", "Error: " + friendlyMsg));
            }
        });
    }

    private void updateConnectionStatus(String type, String message) {
        FontIcon icon = new FontIcon();
        icon.setIconSize(12);

        switch (type) {
            case "success" -> {
                icon.setIconCode(FontAwesomeSolid.CHECK_CIRCLE);
                icon.setIconColor(Color.web(COLOR_SUCCESS));
                connectionStatusText.getStyleClass().add("text-success");
            }
            case "error" -> {
                icon.setIconCode(FontAwesomeSolid.TIMES_CIRCLE);
                icon.setIconColor(Color.web(COLOR_DANGER));
                connectionStatusText.getStyleClass().add("text-danger");
            }
            case "warning" -> {
                icon.setIconCode(FontAwesomeSolid.EXCLAMATION_TRIANGLE);
                icon.setIconColor(Color.web(COLOR_WARNING));
                connectionStatusText.getStyleClass().add("text-warning");
            }
            case "loading" -> {
                icon.setIconCode(FontAwesomeSolid.SPINNER);
                icon.setIconColor(Color.web(COLOR_PRIMARY));
                connectionStatusText.getStyleClass().add("text-primary-color");
            }
            default -> {
                icon.setIconCode(FontAwesomeSolid.INFO_CIRCLE);
                icon.setIconColor(Color.web(COLOR_MUTED));
                connectionStatusText.setStyle("-fx-text-fill: " + COLOR_MUTED + ";");
            }
        }

        connectionStatusIcon.setGraphic(icon);
        connectionStatusText.setText(message);
    }

    private List<String> loadDomainsForAccount(String provider, String accountLabel) throws Exception {
        List<String> domains = new ArrayList<>();

        Vault vault = vaultService.getCurrentVault();
        if (vault == null || vault.getVisibleCredentials() == null) return domains;

        for (Credentials cred : vault.getVisibleCredentials()) {
            if (!accountLabel.equals(cred.getLabel())) continue;

            switch (provider) {
                case "Cloudflare" -> {
                    if (cred instanceof Credentials.CloudflareCredentials cfCred) {
                        CloudflareDnsService cf = new CloudflareDnsService(cfCred.getApiToken(), null, null);
                        domains.addAll(cf.listDomains());
                    }
                }
                case "GoDaddy" -> {
                    if (cred instanceof Credentials.GodaddyCredentials gdCred) {
                        var gd = new com.agency.mtacontrol.service.dns.GodaddyDnsService(
                                gdCred.getApiKey(), gdCred.getApiSecret(), null);
                        domains.addAll(gd.listDomains());
                    }
                }
                case "Namecheap" -> {
                    if (cred instanceof Credentials.NamecheapCredentials ncCred) {
                        var nc = new com.agency.mtacontrol.service.dns.NamecheapDnsService(
                                ncCred.getApiUser(), ncCred.getApiKey(),
                                ncCred.getUsername(), ncCred.getClientIp(), null);
                        domains.addAll(nc.listDomains());
                    }
                }
                case "DeSec" -> {
                    if (cred instanceof Credentials.DesecCredentials dsCred) {
                        var ds = new com.agency.mtacontrol.service.dns.DesecDnsService(dsCred.getApiToken(), null);
                        domains.addAll(ds.listDomains());
                    }
                }
            }
            break;
        }

        // Per-user DNS domain ACL — operators must only see zones admin
        // assigned to them, even if the underlying credential can list more.
        return com.agency.mtacontrol.security.DnsDomainAcl.filter(domains);
    }

    private void updatePreview() {
        // SPF preview
        if (enableSpfCheckbox.isSelected()) {
            String policy = getSpfPolicyValue();
            String spf = spfDmarcService.generateSpfRecord(publicIps, includeACheckbox.isSelected(),
                    includeMxCheckbox.isSelected(), policy);
            String hostname = getSpfHostname();
            String domain = domainCombo.getValue() != null ? domainCombo.getValue() : "example.com";
            String displayName = hostname.equals("@") ? domain : hostname + "." + domain;
            spfPreviewLabel.setText(displayName + " TXT \"" + spf + "\"");
            spfPreviewLabel.setStyle("-fx-text-fill: " + AppTheme.primary() + "; -fx-padding: 6 0 2 0;");
        } else {
            spfPreviewLabel.setText("(SPF record disabled)");
            spfPreviewLabel.setStyle("-fx-text-fill: " + AppTheme.textSecondary() + "; -fx-padding: 6 0 2 0;");
        }

        // DMARC preview
        if (enableDmarcCheckbox.isSelected()) {
            String policy = getDmarcPolicyValue();
            String subPolicy = getSubdomainPolicyValue();
            String dmarc = spfDmarcService.generateDmarcRecord(policy,
                    ruaEmailField.getText().trim().isEmpty() ? null : ruaEmailField.getText().trim(),
                    rufEmailField.getText().trim().isEmpty() ? null : rufEmailField.getText().trim(),
                    dmarcPctSpinner.getValue() < 100 ? dmarcPctSpinner.getValue() : null,
                    subPolicy);
            String domain = domainCombo.getValue() != null ? domainCombo.getValue() : "example.com";
            dmarcPreviewLabel.setText("_dmarc." + domain + " TXT \"" + dmarc + "\"");
            dmarcPreviewLabel.setStyle("-fx-text-fill: " + AppTheme.warning() + "; -fx-padding: 2 0 4 0;");
        } else {
            dmarcPreviewLabel.setText("(DMARC record disabled)");
            dmarcPreviewLabel.setStyle("-fx-text-fill: " + AppTheme.textSecondary() + "; -fx-padding: 2 0 4 0;");
        }
    }

    private String getSpfPolicyValue() {
        String selected = spfPolicyCombo.getValue();
        if (selected == null) return "-all";
        if (selected.contains("-all")) return "-all";
        if (selected.contains("~all")) return "~all";
        if (selected.contains("?all")) return "?all";
        return "-all";
    }

    private String getDmarcPolicyValue() {
        String selected = dmarcPolicyCombo.getValue();
        if (selected == null) return "reject";
        if (selected.contains("reject")) return "reject";
        if (selected.contains("quarantine")) return "quarantine";
        if (selected.contains("none")) return "none";
        return "reject";
    }

    private String getSubdomainPolicyValue() {
        String selected = subdomainPolicyCombo.getValue();
        if (selected == null || selected.contains("inherit")) return null;
        return selected;
    }

    private String getSpfHostname() {
        if (useRootCheckbox.isSelected() || spfHostnameField.getText().trim().isEmpty()) {
            return "@";
        }
        return spfHostnameField.getText().trim();
    }

    /**
     * Regenerate ALL SPF name fields -- single-mode hostname + all group subdomains.
     */
    private volatile boolean suppressAutoSave = false;

    private void regenerateAllSpfNames() {
        // Suppress auto-save during batch update to avoid N vault writes
        suppressAutoSave = true;

        CompletableFuture.supplyAsync(() -> {
            // Generate all names on background thread (synchronized RandomNameGenerator)
            var gen = com.agency.mtacontrol.util.RandomNameGenerator.getInstance();
            Map<SpfGroupData, String> newNames = new LinkedHashMap<>();
            String singleName = gen.generate("SPF");
            for (SpfGroupData model : groupConfigModels) {
                newNames.put(model, gen.generate("SPF"));
            }
            return Map.entry(singleName, newNames);
        }).thenAcceptAsync(result -> {
            // Apply to UI on FX thread (single batch update)
            String singleName = result.getKey();
            Map<SpfGroupData, String> groupNames = result.getValue();

            // Single-mode hostname
            if (spfHostnameField != null) {
                spfHostnameField.setText(singleName);
            }

            // Group subdomains — update model + UI
            for (var entry : groupNames.entrySet()) {
                entry.getKey().subdomain = entry.getValue();
            }
            if (groupsContainer != null) {
                for (javafx.scene.Node child : groupsContainer.getChildren()) {
                    if (child instanceof VBox groupCard && groupCard.getUserData() instanceof SpfGroupData cardModel) {
                        String newName = groupNames.get(cardModel);
                        if (newName != null) {
                            groupCard.lookupAll(".text-field").forEach(node -> {
                                if (node instanceof TextField tf && "spf-subdomain".equals(tf.getUserData())) {
                                    tf.setText(newName);
                                }
                            });
                        }
                    }
                }
            }

            // Re-enable auto-save + single save at the end
            suppressAutoSave = false;
            saveGroupsToVault();
            updatePreview();

            int count = 1 + groupNames.size();
            ToastNotification.success("Regenerated " + count + " SPF names");
        }, Platform::runLater);
    }

    private Credentials getCredentials(String provider, String accountLabel) {
        if (vaultService == null) return null;

        Vault vault = vaultService.getCurrentVault();
        if (vault == null || vault.getVisibleCredentials() == null) return null;

        for (Credentials cred : vault.getVisibleCredentials()) {
            if (accountLabel.equals(cred.getLabel())) {
                boolean matches = switch (provider) {
                    case "Cloudflare" -> cred instanceof Credentials.CloudflareCredentials;
                    case "GoDaddy" -> cred instanceof Credentials.GodaddyCredentials;
                    case "Namecheap" -> cred instanceof Credentials.NamecheapCredentials;
                    case "DeSec" -> cred instanceof Credentials.DesecCredentials;
                    default -> false;
                };
                if (matches) return cred;
            }
        }
        return null;
    }

    /**
     * Create a DnsProvider instance for the selected provider, credentials, and domain.
     */
    private DnsProvider createDnsProvider(String provider, Credentials credentials, String domain) {
        return switch (provider) {
            case "Cloudflare" -> {
                var cfCred = (Credentials.CloudflareCredentials) credentials;
                yield new CloudflareDnsService(cfCred.getApiToken(), cfCred.getZoneId(), cfCred.getZoneName());
            }
            case "DeSec" -> {
                var dsCred = (Credentials.DesecCredentials) credentials;
                yield new com.agency.mtacontrol.service.dns.DesecDnsService(dsCred.getApiToken(), domain);
            }
            case "GoDaddy" -> {
                var gdCred = (Credentials.GodaddyCredentials) credentials;
                yield new com.agency.mtacontrol.service.dns.GodaddyDnsService(gdCred.getApiKey(), gdCred.getApiSecret(), domain);
            }
            case "Namecheap" -> {
                var ncCred = (Credentials.NamecheapCredentials) credentials;
                yield new com.agency.mtacontrol.service.dns.NamecheapDnsService(
                        ncCred.getApiUser(), ncCred.getApiKey(), ncCred.getUsername(), ncCred.getClientIp(), domain);
            }
            default -> null;
        };
    }

    private void copyRecordsToClipboard() {
        StringBuilder sb = new StringBuilder();
        sb.append("=== SPF & DMARC Configuration ===\n\n");

        // SPF Record
        if (enableSpfCheckbox != null && enableSpfCheckbox.isSelected()) {
            sb.append("SPF Record:\n");
            if (spfPreviewLabel != null) {
                sb.append(spfPreviewLabel.getText()).append("\n\n");
            }
        }

        // DMARC Record
        if (enableDmarcCheckbox != null && enableDmarcCheckbox.isSelected()) {
            sb.append("DMARC Record:\n");
            if (dmarcPreviewLabel != null) {
                sb.append(dmarcPreviewLabel.getText()).append("\n\n");
            }
        }

        // IP list
        sb.append("IP Addresses (").append(publicIps.size()).append("):\n");
        for (String ip : publicIps) {
            sb.append("  ").append(ip).append("\n");
        }

        javafx.scene.input.Clipboard clipboard = javafx.scene.input.Clipboard.getSystemClipboard();
        javafx.scene.input.ClipboardContent cc = new javafx.scene.input.ClipboardContent();
        cc.putString(sb.toString());
        clipboard.setContent(cc);
        ToastNotification.info("SPF & DMARC records copied to clipboard");
    }


    // ===== Group Mode Methods =====

    /**
     * Set IP allocation data for smart auto-grouping.
     * Call this after construction to enable the Auto-Group feature.
     */
    public void setIpAllocations(List<IpAllocation> allocations) {
        this.ipAllocations = allocations;
    }

    /**
     * Check whether group mode is currently active.
     */
    public boolean isGroupMode() {
        return groupModeCheck != null && groupModeCheck.isSelected();
    }

    private void autoGroupSpf() {
        if (ipAllocations == null || ipAllocations.isEmpty()) {
            ToastNotification.warning("IP allocation data not available for smart grouping");
            return;
        }

        Map<String, List<IpAllocation>> groups = GroupingUtils.groupIpsByInstanceName(ipAllocations);
        String summary = GroupingUtils.generateGroupSummary(groups);

        if (!DialogUtils.showConfirmation("Auto-Group", summary, "Create these groups?")) return;

        // Clear existing group cards and model
        groupsContainer.getChildren().removeIf(n -> n instanceof VBox && n.getUserData() != null);
        groupConfigModels.clear();

        // Create a card for each group
        for (Map.Entry<String, List<IpAllocation>> entry : groups.entrySet()) {
            addSpfGroupCard(entry.getKey(), entry.getValue().stream()
                    .map(IpAllocation::getPublicIp).filter(Objects::nonNull).toList());
        }
        scheduleAutoSave();
    }

    private void addSpfGroup() {
        addSpfGroupCard("Group " + (groupsContainer.getChildren().size()), List.of());
    }

    private void addSpfGroupCard(String name, List<String> ips) {
        addSpfGroupCard(name, ips, null);
    }

    private void addSpfGroupCard(String name, List<String> ips, SpfGroupData saved) {
        // Create or reuse model
        SpfGroupData model = saved != null ? saved : new SpfGroupData();
        if (saved == null) {
            model.name = name;
            model.ips = new ArrayList<>(ips);
            model.subdomain = name.toLowerCase();
            model.addARecords = true;
            model.allIpsForARecords = true;
            model.aRecordCount = Math.max(1, ips.size());
        }
        groupConfigModels.add(model);

        // Outer card with elevated style
        VBox card = new VBox(0);
        card.setUserData(model);
        StyleUtils.applyElevatedCard(card);

        // ─── Card Header ───
        HBox header = new HBox(AppTheme.SPACING_SM);
        header.setAlignment(Pos.CENTER_LEFT);
        header.setPadding(new Insets(AppTheme.SPACING_MD, AppTheme.SPACING_LG, AppTheme.SPACING_MD, AppTheme.SPACING_LG));
        header.getStyleClass().add("dialog-header");

        // Color accent dot
        Region dot = new Region();
        dot.setMinSize(10, 10);
        dot.setMaxSize(10, 10);
        dot.setStyle("-fx-background-color: " + COLOR_PRIMARY + "; -fx-background-radius: 5;");

        TextField nameField = new TextField(name);
        nameField.setStyle("-fx-background-color: transparent; -fx-border-color: transparent; -fx-padding: 0;");
        nameField.getStyleClass().add("label-subtitle");
        nameField.setPrefWidth(180);

        Label ipCount = new Label(ips.size() + " IPs");
        ipCount.setStyle(
                "-fx-background-color: " + COLOR_PRIMARY + "20; -fx-text-fill: " + COLOR_PRIMARY + ";" +
                "-fx-padding: 3 10; -fx-background-radius: 10;" +
                "-fx-font-size: " + (int) AppTheme.FONT_XS + "px; -fx-font-weight: 700;");

        // Status pill — live-updates Ready/Incomplete/Empty as user edits the
        // group. Matches the pattern used in the new wizard so both dialogs
        // feel consistent.
        Label statusPill = new Label("Empty");
        statusPill.setStyle(
                "-fx-background-color: " + AppTheme.neutral() + "22; -fx-text-fill: " + AppTheme.textSecondary() + ";" +
                "-fx-padding: 3 10; -fx-background-radius: 10;" +
                "-fx-font-size: " + (int) AppTheme.FONT_XS + "px; -fx-font-weight: 700;");
        Runnable refreshStatusPill = () -> {
            boolean hasIps = model.ips != null && !model.ips.isEmpty();
            boolean hasDns = model.provider != null && model.account != null && model.domain != null;
            if (hasIps && hasDns) {
                statusPill.setText("Ready");
                statusPill.setStyle(
                        "-fx-background-color: " + AppTheme.success() + "22; -fx-text-fill: " + AppTheme.success() + ";" +
                        "-fx-padding: 3 10; -fx-background-radius: 10;" +
                        "-fx-font-size: " + (int) AppTheme.FONT_XS + "px; -fx-font-weight: 700;");
            } else if (!hasIps && !hasDns) {
                statusPill.setText("Empty");
                statusPill.setStyle(
                        "-fx-background-color: " + AppTheme.neutral() + "22; -fx-text-fill: " + AppTheme.textSecondary() + ";" +
                        "-fx-padding: 3 10; -fx-background-radius: 10;" +
                        "-fx-font-size: " + (int) AppTheme.FONT_XS + "px; -fx-font-weight: 700;");
            } else {
                statusPill.setText("Incomplete");
                statusPill.setStyle(
                        "-fx-background-color: " + AppTheme.warning() + "22; -fx-text-fill: " + AppTheme.warning() + ";" +
                        "-fx-padding: 3 10; -fx-background-radius: 10;" +
                        "-fx-font-size: " + (int) AppTheme.FONT_XS + "px; -fx-font-weight: 700;");
            }
        };
        refreshStatusPill.run();
        // Identify the pill so refreshStats() can re-run it on every edit
        // without coupling card.getUserData() to anything but the SpfGroupData.
        statusPill.setId("spf-group-status-pill");
        statusPill.setUserData(refreshStatusPill);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button copyBtn = new Button();
        FontIcon copyIcon = new FontIcon(FontAwesomeSolid.COPY);
        copyIcon.setIconSize(12);
        copyBtn.setGraphic(copyIcon);
        StyleUtils.applyIconButton(copyBtn);
        copyBtn.setTooltip(new Tooltip("Copy group config"));

        Button removeBtn = new Button();
        FontIcon removeIcon = new FontIcon(FontAwesomeSolid.TIMES);
        removeIcon.setIconSize(13);
        removeIcon.setIconColor(Color.web(AppTheme.DANGER));
        removeBtn.setGraphic(removeIcon);
        StyleUtils.applyIconButton(removeBtn);
        removeBtn.setOnAction(e -> { groupsContainer.getChildren().remove(card); groupConfigModels.remove(model); scheduleAutoSave(); });

        header.getChildren().addAll(dot, nameField, ipCount, statusPill, spacer, copyBtn, removeBtn);

        // ─── Config section (row-per-field stacked layout — mirrors the
        // IP Renewal Wizard's SpfGroupPanelView so both dialogs feel
        // identical). Widget creation stays as-is; only the final assembly
        // switches from section-boxes-with-grid to stacked label:field rows.
        VBox configSection = new VBox(AppTheme.SPACING_MD);
        configSection.setPadding(new Insets(AppTheme.SPACING_LG, AppTheme.SPACING_XL, AppTheme.SPACING_LG, AppTheme.SPACING_XL));

        // Widgets — shape and ordering follow the wizard exactly.
        ComboBox<String> provCombo = new ComboBox<>();
        provCombo.getItems().addAll("Cloudflare", "DeSec", "GoDaddy", "Namecheap");
        provCombo.setPromptText("Select provider");
        provCombo.setPrefHeight(34);
        provCombo.setPrefWidth(130);
        StyleUtils.applyComboBox(provCombo);

        ComboBox<String> acctCombo = new ComboBox<>();
        acctCombo.setPromptText("Select account");
        acctCombo.setPrefHeight(34);
        acctCombo.setPrefWidth(150);
        acctCombo.setDisable(true);
        StyleUtils.applyComboBox(acctCombo);

        ComboBox<String> domCombo = new ComboBox<>();
        domCombo.setPromptText("Select domain");
        domCombo.setPrefHeight(34);
        domCombo.setPrefWidth(180);
        domCombo.setDisable(true);
        StyleUtils.applyComboBox(domCombo);

        TextField subField = new TextField(saved != null && saved.subdomain != null ? saved.subdomain : name.toLowerCase());
        subField.setPrefHeight(34);
        subField.setPromptText("e.g. mail, smtp");
        subField.setUserData("spf-subdomain"); // Tag for regenerateAllSpfNames() lookup
        StyleUtils.applyTextField(subField);
        com.agency.mtacontrol.util.DnsShortcodeProcessor.attach(subField, "SPF");
        HBox.setHgrow(subField, Priority.ALWAYS);

        Button randomBtn = new Button();
        FontIcon diceIcon = new FontIcon(FontAwesomeSolid.DICE);
        diceIcon.setIconSize(11);
        randomBtn.setGraphic(diceIcon);
        StyleUtils.applyGhostButton(randomBtn);
        randomBtn.setTooltip(new Tooltip("Randomize"));
        randomBtn.setOnAction(e -> { subField.setText(RandomNameGenerator.getInstance().generate("SPF")); scheduleAutoSave(); });

        // Provider -> load accounts
        Runnable loadAccounts = () -> {
            String prov = provCombo.getValue();
            acctCombo.getItems().clear();
            domCombo.getItems().clear();
            domCombo.setDisable(true);
            if (prov == null) { acctCombo.setDisable(true); return; }
            acctCombo.setDisable(false);
            if (vaultService != null && vaultService.getCurrentVault() != null) {
                for (Credentials cred : vaultService.getCurrentVault().getVisibleCredentials()) {
                    boolean matches = switch (prov) {
                        case "Cloudflare" -> cred instanceof Credentials.CloudflareCredentials;
                        case "GoDaddy" -> cred instanceof Credentials.GodaddyCredentials;
                        case "Namecheap" -> cred instanceof Credentials.NamecheapCredentials;
                        case "DeSec" -> cred instanceof Credentials.DesecCredentials;
                        default -> false;
                    };
                    if (matches) {
                        String label = cred.getLabel() != null ? cred.getLabel() :
                                (cred.getId() != null ? cred.getId().substring(0, Math.min(8, cred.getId().length())) : prov);
                        if (!acctCombo.getItems().contains(label)) acctCombo.getItems().add(label);
                    }
                }
                // Auto-select if only one account
                if (acctCombo.getItems().size() == 1) {
                    acctCombo.setValue(acctCombo.getItems().get(0));
                }
            }
        };
        provCombo.setOnAction(e -> { model.provider = provCombo.getValue(); loadAccounts.run(); scheduleAutoSave(); });

        // Account -> sync model + load domains async
        acctCombo.setOnAction(e -> {
            model.account = acctCombo.getValue() != null ? acctCombo.getValue().toString() : null;
            String prov = provCombo.getValue();
            String acct = acctCombo.getValue();
            domCombo.getItems().clear();
            if (prov == null || acct == null) { domCombo.setDisable(true); return; }
            domCombo.setDisable(false);
            domCombo.setPromptText("Loading...");
            CompletableFuture.runAsync(() -> {
                try {
                    List<String> domains = loadDomainsForAccount(prov, acct);
                    Platform.runLater(() -> {
                        domCombo.getItems().addAll(domains);
                        domCombo.setPromptText(domains.isEmpty() ? "No domains" : "Select domain");
                        if (saved != null && saved.domain != null && domains.contains(saved.domain)) {
                            domCombo.setValue(saved.domain);
                            model.domain = saved.domain;
                        } else if (domains.size() == 1) {
                            domCombo.setValue(domains.get(0));
                            model.domain = domains.get(0);
                        }
                    });
                } catch (Exception ex) {
                    Platform.runLater(() -> domCombo.setPromptText("Error loading"));
                }
            });
            scheduleAutoSave();
        });

        // Domain change -> update model + auto-save
        domCombo.setOnAction(e -> { model.domain = domCombo.getValue() != null ? domCombo.getValue().toString() : null; scheduleAutoSave(); });

        // Policy combos (flat — wizard uses inline "SPF:" / "DMARC:" labels)
        ComboBox<String> spfCombo = new ComboBox<>();
        spfCombo.getItems().addAll("~all (SoftFail)", "-all (Fail)", "?all (Neutral)");
        spfCombo.setValue(saved != null && saved.spfPolicy != null ? saved.spfPolicy : "~all (SoftFail)");
        spfCombo.setPrefHeight(34);
        spfCombo.setPrefWidth(170);
        StyleUtils.applyComboBox(spfCombo);

        ComboBox<String> dmarcCombo = new ComboBox<>();
        dmarcCombo.getItems().addAll("none", "quarantine", "reject");
        dmarcCombo.setValue(saved != null && saved.dmarcPolicy != null ? saved.dmarcPolicy : "quarantine");
        dmarcCombo.setPrefHeight(34);
        dmarcCombo.setPrefWidth(150);
        StyleUtils.applyComboBox(dmarcCombo);

        // SPF mechanism checkboxes (RFC 7208) — when checked, the generated
        // record adds the corresponding mechanism token: "+a" / "+mx".
        // These map to GroupRequest.includeA / includeMx in the operation.
        CheckBox includeACheck = new CheckBox("Include A records (+a)");
        includeACheck.setSelected(model.includeA);
        includeACheck.setTooltip(new Tooltip(
                "Add the +a mechanism — authorizes any host listed in the domain's A records to send mail."));
        includeACheck.getStyleClass().add("styled-checkbox");
        includeACheck.selectedProperty().addListener((o, ov, nv) -> { model.includeA = nv; scheduleAutoSave(); });

        CheckBox includeMxCheck = new CheckBox("Include MX servers (+mx)");
        includeMxCheck.setSelected(model.includeMx);
        includeMxCheck.setTooltip(new Tooltip(
                "Add the +mx mechanism — authorizes any host listed in the domain's MX records."));
        includeMxCheck.getStyleClass().add("styled-checkbox");
        includeMxCheck.selectedProperty().addListener((o, ov, nv) -> { model.includeMx = nv; scheduleAutoSave(); });

        // DMARC rua email field (rua= aggregate-report URI).
        TextField emailField = new TextField(saved != null && saved.dmarcEmail != null ? saved.dmarcEmail : "");
        emailField.setPromptText("rua= aggregate-report email (optional)");
        emailField.setPrefHeight(34);
        StyleUtils.applyTextField(emailField);
        HBox.setHgrow(emailField, Priority.ALWAYS);
        emailField.textProperty().addListener((o, ov, nv) -> { model.dmarcEmail = nv; scheduleAutoSave(); });

        // DMARC ruf= forensic-report URI — separate from rua. Many real-world
        // configs send aggregate to one address and forensic to another.
        TextField rufField = new TextField(saved != null && saved.rufEmail != null ? saved.rufEmail : "");
        rufField.setPromptText("ruf= forensic-report email (optional)");
        rufField.setPrefHeight(34);
        StyleUtils.applyTextField(rufField);
        HBox.setHgrow(rufField, Priority.ALWAYS);
        rufField.textProperty().addListener((o, ov, nv) -> { model.rufEmail = nv; scheduleAutoSave(); });

        // DMARC sp= subdomain policy. Defaults to "(inherit p=)" — sent as
        // null so the operation omits the sp= tag and downstream resolvers
        // fall back to the parent policy.
        ComboBox<String> spCombo = new ComboBox<>();
        spCombo.getItems().addAll("(inherit)", "none", "quarantine", "reject");
        spCombo.setValue(saved != null && saved.subdomainPolicy != null && !saved.subdomainPolicy.isBlank()
                ? saved.subdomainPolicy : "(inherit)");
        spCombo.setPrefHeight(34);
        spCombo.setPrefWidth(150);
        StyleUtils.applyComboBox(spCombo);
        spCombo.setTooltip(new Tooltip("DMARC sp= — policy applied to subdomains. (inherit) omits the tag."));
        spCombo.setOnAction(e -> {
            String v = spCombo.getValue();
            model.subdomainPolicy = ("(inherit)".equals(v) || v == null || v.isBlank()) ? null : v;
            scheduleAutoSave();
        });

        // DMARC pct= apply percentage (0–100). 100 = full enforcement.
        Spinner<Integer> pctSpinner = new Spinner<>(0, 100, model.dmarcPct);
        pctSpinner.setEditable(true);
        pctSpinner.setPrefHeight(34);
        pctSpinner.setPrefWidth(80);
        pctSpinner.setTooltip(new Tooltip(
                "DMARC pct= — percent of failing mail to apply policy to (0–100)."));
        pctSpinner.valueProperty().addListener((o, ov, nv) -> { model.dmarcPct = nv != null ? nv : 100; scheduleAutoSave(); });

        // A Records widgets
        CheckBox addARecordsCheck = new CheckBox("Add A records for IPs");
        addARecordsCheck.setSelected(model.addARecords);
        addARecordsCheck.getStyleClass().add("styled-checkbox");

        ComboBox<String> aRecordModeCombo = new ComboBox<>();
        aRecordModeCombo.getItems().addAll("All IPs", "Custom count");
        aRecordModeCombo.setValue(model.allIpsForARecords ? "All IPs" : "Custom count");
        aRecordModeCombo.setPrefHeight(30);
        aRecordModeCombo.setDisable(!model.addARecords);
        StyleUtils.applyComboBox(aRecordModeCombo);

        Spinner<Integer> aRecordCountSpinner = new Spinner<>(1, Math.max(1, ips.size()), model.aRecordCount);
        aRecordCountSpinner.setPrefWidth(80);
        aRecordCountSpinner.setPrefHeight(30);
        aRecordCountSpinner.setEditable(true);
        aRecordCountSpinner.setVisible(!model.allIpsForARecords && model.addARecords);
        aRecordCountSpinner.setManaged(!model.allIpsForARecords && model.addARecords);

        Label aRecordInfo = new Label(model.allIpsForARecords ?
                ips.size() + " A records" :
                model.aRecordCount + " of " + ips.size() + " IPs");
        aRecordInfo.getStyleClass().add("label-caption");

        // Bind A-record controls to model
        addARecordsCheck.selectedProperty().addListener((o, ov, nv) -> {
            model.addARecords = nv;
            aRecordModeCombo.setDisable(!nv);
            aRecordCountSpinner.setVisible(nv && !model.allIpsForARecords);
            aRecordCountSpinner.setManaged(nv && !model.allIpsForARecords);
            aRecordInfo.setText(nv ? (model.allIpsForARecords ? ips.size() + " A records" : model.aRecordCount + " of " + ips.size() + " IPs") : "No A records");
            scheduleAutoSave();
        });

        aRecordModeCombo.setOnAction(e -> {
            boolean allIps = "All IPs".equals(aRecordModeCombo.getValue());
            model.allIpsForARecords = allIps;
            aRecordCountSpinner.setVisible(!allIps && model.addARecords);
            aRecordCountSpinner.setManaged(!allIps && model.addARecords);
            aRecordInfo.setText(allIps ? ips.size() + " A records" : model.aRecordCount + " of " + ips.size() + " IPs");
            scheduleAutoSave();
        });

        aRecordCountSpinner.valueProperty().addListener((o, ov, nv) -> {
            model.aRecordCount = nv;
            aRecordInfo.setText(nv + " of " + ips.size() + " IPs");
            scheduleAutoSave();
        });

        // ───── Row assembly — matches the wizard's SpfGroupPanelView order
        // exactly: Subdomain → Policies → DMARC Email → A Records → DNS.
        // Reuses all widgets + listeners above; only the visual container
        // changes from section-boxes to flat label-prefixed rows.

        // 1. Subdomain row
        Label subLabel = rowLabel("Subdomain:");
        HBox subdomainRow = new HBox(AppTheme.SPACING_SM, subLabel, subField, randomBtn);
        subdomainRow.setAlignment(Pos.CENTER_LEFT);

        // 2. SPF / DMARC policies row
        HBox policyRow = new HBox(AppTheme.SPACING_SM,
                rowLabel("SPF:"), spfCombo,
                inlineLabel("DMARC:"), dmarcCombo);
        policyRow.setAlignment(Pos.CENTER_LEFT);

        // 2b. SPF mechanisms — Include A / Include MX checkboxes (RFC 7208).
        HBox spfMechRow = new HBox(AppTheme.SPACING_SM,
                rowLabel("SPF mechanisms:"), includeACheck, includeMxCheck);
        spfMechRow.setAlignment(Pos.CENTER_LEFT);

        // 2c. DMARC advanced — sp= subdomain policy + pct= percentage.
        HBox dmarcAdvRow = new HBox(AppTheme.SPACING_SM,
                rowLabel("DMARC sp:"), spCombo,
                inlineLabel("Apply %:"), pctSpinner);
        dmarcAdvRow.setAlignment(Pos.CENTER_LEFT);

        // 3. DMARC rua / ruf email rows (rua = aggregate, ruf = forensic).
        HBox emailRow = new HBox(AppTheme.SPACING_SM, rowLabel("DMARC rua:"), emailField);
        emailRow.setAlignment(Pos.CENTER_LEFT);
        HBox rufRow = new HBox(AppTheme.SPACING_SM, rowLabel("DMARC ruf:"), rufField);
        rufRow.setAlignment(Pos.CENTER_LEFT);

        // 4. A records (checkbox + indented options row, mirrors wizard)
        HBox aRecordOptions = new HBox(AppTheme.SPACING_SM,
                aRecordModeCombo, aRecordCountSpinner, aRecordInfo);
        aRecordOptions.setAlignment(Pos.CENTER_LEFT);
        aRecordOptions.setPadding(new Insets(0, 0, 0, 20));
        aRecordOptions.visibleProperty().bind(addARecordsCheck.selectedProperty());
        aRecordOptions.managedProperty().bind(addARecordsCheck.selectedProperty());

        // 5. DNS provider cascade (inline combos)
        HBox dnsRow = new HBox(AppTheme.SPACING_SM,
                rowLabel("DNS:"), provCombo, acctCombo, domCombo);
        dnsRow.setAlignment(Pos.CENTER_LEFT);

        configSection.getChildren().addAll(
                subdomainRow, policyRow, spfMechRow, dmarcAdvRow,
                emailRow, rufRow,
                addARecordsCheck, aRecordOptions, dnsRow);

        // Sync UI -> model on every change, then auto-save
        nameField.textProperty().addListener((o, ov, nv) -> { model.name = nv; scheduleAutoSave(); });
        subField.textProperty().addListener((o, ov, nv) -> { model.subdomain = nv; scheduleAutoSave(); });
        spfCombo.setOnAction(e -> { model.spfPolicy = spfCombo.getValue(); scheduleAutoSave(); });
        dmarcCombo.setOnAction(e -> { model.dmarcPolicy = dmarcCombo.getValue(); scheduleAutoSave(); });

        // ─── IP footer — interactive multi-select picker ───
        // Previously this was a read-only "Show IPs" footer that only listed
        // whatever the group already had. That made manually-added groups
        // permanently empty (no UI to ASSIGN IPs). Now every chip is a
        // ToggleButton bound to model.ips: click to add/remove.
        VBox ipFooterContainer = new VBox(0);
        ipFooterContainer.getStyleClass().add("bg-secondary");

        HBox ipFooter = new HBox(AppTheme.SPACING_SM);
        ipFooter.setAlignment(Pos.CENTER_LEFT);
        ipFooter.setPadding(new Insets(AppTheme.SPACING_SM, AppTheme.SPACING_LG, AppTheme.SPACING_SM, AppTheme.SPACING_LG));

        FontIcon ipIcon = new FontIcon(FontAwesomeSolid.NETWORK_WIRED);
        ipIcon.setIconSize(12);
        ipIcon.setIconColor(Color.web(AppTheme.textTertiary()));

        Label ipSummary = new Label(ips.size() + " of " + publicIps.size() + " IPs assigned");
        ipSummary.getStyleClass().add("label-caption");

        Region footerSpacer = new Region();
        HBox.setHgrow(footerSpacer, Priority.ALWAYS);

        // Two-section picker: an "instance" row (bulk-pick by EC2 name) and
        // an "individual IPs" row below it. Wrapping each in its own labeled
        // VBox makes the picker scan as two distinct controls instead of one
        // wall of chips. Both sections collapse together via the toggleBtn.

        // ── Section 1: Select by instance ─────────────────────────────
        Label instanceSectionLabel = new Label("Select by instance");
        instanceSectionLabel.setStyle(
                "-fx-font-size: 11px; -fx-font-weight: 600; "
                + "-fx-text-fill: " + AppTheme.textSecondary() + "; "
                + "-fx-padding: 0 0 2 0;");
        Label instanceSectionHint = new Label("Click a chip to add or remove all of its IPs.");
        instanceSectionHint.setStyle(
                "-fx-font-size: 10px; -fx-text-fill: " + AppTheme.textTertiary() + ";");
        HBox instanceHeaderRow = new HBox(8, instanceSectionLabel, instanceSectionHint);
        instanceHeaderRow.setAlignment(Pos.BASELINE_LEFT);

        FlowPane instanceTags = new FlowPane(6, 6);

        VBox instanceSection = new VBox(4, instanceHeaderRow, instanceTags);
        instanceSection.setPadding(new Insets(AppTheme.SPACING_SM, AppTheme.SPACING_LG,
                AppTheme.SPACING_SM, AppTheme.SPACING_LG));
        instanceSection.setVisible(false);
        instanceSection.setManaged(false);

        // Divider between the two sections.
        javafx.scene.control.Separator picksDivider = new javafx.scene.control.Separator();
        picksDivider.setVisible(false);
        picksDivider.setManaged(false);

        // ── Section 2: Individual IPs ─────────────────────────────────
        Label ipSectionLabel = new Label("Individual IPs");
        ipSectionLabel.setStyle(
                "-fx-font-size: 11px; -fx-font-weight: 600; "
                + "-fx-text-fill: " + AppTheme.textSecondary() + "; "
                + "-fx-padding: 0 0 2 0;");
        Label ipSectionHint = new Label("Fine-grained selection. Yellow border = used by another group.");
        ipSectionHint.setStyle(
                "-fx-font-size: 10px; -fx-text-fill: " + AppTheme.textTertiary() + ";");
        HBox ipHeaderRow = new HBox(8, ipSectionLabel, ipSectionHint);
        ipHeaderRow.setAlignment(Pos.BASELINE_LEFT);

        FlowPane ipTags = new FlowPane(4, 4);

        VBox ipSection = new VBox(4, ipHeaderRow, ipTags);
        ipSection.setPadding(new Insets(AppTheme.SPACING_SM, AppTheme.SPACING_LG,
                AppTheme.SPACING_SM, AppTheme.SPACING_LG));
        ipSection.setVisible(false);
        ipSection.setManaged(false);

        // Build the toggle chips up front (publicIps is small — ≤200 in
        // realistic scenarios; lazy-load no longer needed since toggling
        // requires the chips to be live anyway).
        //
        // Cross-group hint: each chip checks whether the IP is already in
        // ANOTHER group's model.ips and applies a warning style + tooltip
        // so the operator sees the overlap at-a-glance. The user is still
        // free to keep the overlap (apply-time confirms) — this is a
        // non-blocking hint, not a hard constraint.
        java.util.Set<String> assigned = new java.util.HashSet<>(model.ips != null ? model.ips : java.util.List.of());
        java.util.Map<String, javafx.scene.control.ToggleButton> chipsByIp = new java.util.HashMap<>();
        Runnable refreshOverlapStyles = () -> {
            for (var entry : chipsByIp.entrySet()) {
                String ip = entry.getKey();
                javafx.scene.control.ToggleButton c = entry.getValue();
                java.util.List<String> otherGroups = new java.util.ArrayList<>();
                for (SpfGroupData other : groupConfigModels) {
                    if (other == model || other.ips == null) continue;
                    if (other.ips.contains(ip)) {
                        otherGroups.add(other.name != null && !other.name.isBlank() ? other.name : "(unnamed)");
                    }
                }
                if (!otherGroups.isEmpty()) {
                    if (!c.getStyleClass().contains("chip-overlap")) c.getStyleClass().add("chip-overlap");
                    c.setStyle("-fx-border-color: " + AppTheme.warning() + "; -fx-border-width: 1.5; -fx-text-fill: " + AppTheme.warning() + ";");
                    c.setTooltip(new Tooltip("Already assigned to: " + String.join(", ", otherGroups)
                            + "\nApplying with overlap will publish this IP in every listed group's SPF record."));
                } else {
                    c.getStyleClass().remove("chip-overlap");
                    c.setStyle("");
                    c.setTooltip(null);
                }
            }
        };
        for (String ip : publicIps) {
            javafx.scene.control.ToggleButton chip = new javafx.scene.control.ToggleButton(ip);
            chip.getStyleClass().addAll("chip", "mono");
            chip.setSelected(assigned.contains(ip));
            chip.selectedProperty().addListener((o, ov, nv) -> {
                if (model.ips == null) model.ips = new java.util.ArrayList<>();
                if (nv) {
                    if (!model.ips.contains(ip)) model.ips.add(ip);
                } else {
                    model.ips.remove(ip);
                }
                ipSummary.setText(model.ips.size() + " of " + publicIps.size() + " IPs assigned");
                ipCount.setText(model.ips.size() + " IPs");
                refreshStatusPill.run();
                refreshOverlapStyles.run();
                scheduleAutoSave();
            });
            chipsByIp.put(ip, chip);
            ipTags.getChildren().add(chip);
        }
        refreshOverlapStyles.run(); // initial pass — overlap from saved/auto-grouped state

        // Build per-instance grouping. Each entry is "instance name" → list of
        // its public IPs (deduped, only IPs that exist in this dialog's pool).
        // Skips instances with no public IP and IPs with no instance metadata.
        java.util.Map<String, java.util.List<String>> ipsByInstance = new java.util.LinkedHashMap<>();
        if (ipAllocations != null && !ipAllocations.isEmpty()) {
            java.util.Set<String> poolSet = new java.util.HashSet<>(publicIps);
            // Stable sort by instance name so chips appear ABS-1, ABS-2, …
            java.util.List<IpAllocation> sorted = new java.util.ArrayList<>(ipAllocations);
            sorted.sort(java.util.Comparator.comparing(
                    a -> a.getInstanceName() == null ? "~" : a.getInstanceName(),
                    String.CASE_INSENSITIVE_ORDER));
            for (IpAllocation a : sorted) {
                String instName = a.getInstanceName();
                String ip = a.getPublicIp();
                if (instName == null || instName.isBlank() || ip == null || !poolSet.contains(ip)) continue;
                ipsByInstance.computeIfAbsent(instName, k -> new java.util.ArrayList<>()).add(ip);
            }
        }

        // Map IP → instance chip(s) so per-IP toggles can update the instance
        // chip's visual state (all-selected / partial / none).
        java.util.Map<String, javafx.scene.control.ToggleButton> instChipByName = new java.util.HashMap<>();
        java.util.Map<String, java.util.List<String>> finalIpsByInstance = ipsByInstance;
        Runnable refreshInstanceChipStates = () -> {
            java.util.Set<String> selectedIps = new java.util.HashSet<>(
                    model.ips != null ? model.ips : java.util.List.of());
            for (var entry : finalIpsByInstance.entrySet()) {
                javafx.scene.control.ToggleButton instChip = instChipByName.get(entry.getKey());
                if (instChip == null) continue;
                int total = entry.getValue().size();
                int hit = 0;
                for (String ip : entry.getValue()) if (selectedIps.contains(ip)) hit++;
                boolean allOn = hit == total;
                boolean none = hit == 0;
                // setSelected fires the listener — guard with a property to avoid loop
                if (instChip.isSelected() != allOn) {
                    instChip.setUserData(Boolean.TRUE); // suppress next handler
                    instChip.setSelected(allOn);
                    instChip.setUserData(null);
                }
                // Style hint for "partial" (some-but-not-all IPs selected)
                instChip.getStyleClass().remove("chip-partial");
                if (!allOn && !none) instChip.getStyleClass().add("chip-partial");
            }
        };

        if (!ipsByInstance.isEmpty()) {
            for (var entry : ipsByInstance.entrySet()) {
                String instName = entry.getKey();
                java.util.List<String> instIps = entry.getValue();
                FontIcon instIcon = new FontIcon(FontAwesomeSolid.SERVER);
                instIcon.setIconSize(11);
                Label instCount = new Label("(" + instIps.size() + ")");
                instCount.setStyle("-fx-font-size: 10px; -fx-opacity: 0.7;");
                javafx.scene.control.ToggleButton instChip = new javafx.scene.control.ToggleButton(instName);
                instChip.setGraphic(new HBox(6, instIcon, instCount));
                instChip.setContentDisplay(javafx.scene.control.ContentDisplay.RIGHT);
                instChip.getStyleClass().addAll("chip", "chip-instance");
                instChip.setStyle(
                        "-fx-font-size: 12px; -fx-font-weight: 600; "
                        + "-fx-padding: 4 10 4 10; -fx-background-radius: 14;");
                instChip.setTooltip(new Tooltip(instIps.size() + " IP(s): " + String.join(", ", instIps)));
                instChip.selectedProperty().addListener((o, ov, nv) -> {
                    // Suppression flag set by refreshInstanceChipStates while
                    // syncing UI from model — don't re-toggle the IPs in that case.
                    if (Boolean.TRUE.equals(instChip.getUserData())) return;
                    for (String ip : instIps) {
                        javafx.scene.control.ToggleButton ipChip = chipsByIp.get(ip);
                        if (ipChip != null && ipChip.isSelected() != nv) {
                            ipChip.setSelected(nv); // fires IP listener → updates model.ips
                        }
                    }
                });
                instChipByName.put(instName, instChip);
                instanceTags.getChildren().add(instChip);
            }
            // Keep instance chips in sync when individual IP chips are clicked.
            for (var ipEntry : chipsByIp.entrySet()) {
                ipEntry.getValue().selectedProperty().addListener((o, ov, nv) ->
                        refreshInstanceChipStates.run());
            }
            refreshInstanceChipStates.run();
        }

        // Header buttons: Show/Hide + Select all / None for fast assignment.
        Button toggleBtn = new Button(publicIps.isEmpty() ? "No IPs available"
                : (model.ips != null && !model.ips.isEmpty() ? "Edit IPs" : "Assign IPs"));
        StyleUtils.applyLinkButton(toggleBtn);
        Button selectAllBtn = new Button("All");
        StyleUtils.applyLinkButton(selectAllBtn);
        selectAllBtn.setVisible(false); selectAllBtn.setManaged(false);
        Button selectNoneBtn = new Button("None");
        StyleUtils.applyLinkButton(selectNoneBtn);
        selectNoneBtn.setVisible(false); selectNoneBtn.setManaged(false);

        toggleBtn.setOnAction(e -> {
            boolean show = !ipSection.isVisible();
            ipSection.setVisible(show);
            ipSection.setManaged(show);
            boolean hasInstanceChips = !instanceTags.getChildren().isEmpty();
            instanceSection.setVisible(show && hasInstanceChips);
            instanceSection.setManaged(show && hasInstanceChips);
            picksDivider.setVisible(show && hasInstanceChips);
            picksDivider.setManaged(show && hasInstanceChips);
            selectAllBtn.setVisible(show); selectAllBtn.setManaged(show);
            selectNoneBtn.setVisible(show); selectNoneBtn.setManaged(show);
            toggleBtn.setText(show ? "Done" : (model.ips != null && !model.ips.isEmpty() ? "Edit IPs" : "Assign IPs"));
        });
        selectAllBtn.setOnAction(e -> {
            for (javafx.scene.Node n : ipTags.getChildren()) {
                if (n instanceof javafx.scene.control.ToggleButton tb) tb.setSelected(true);
            }
        });
        selectNoneBtn.setOnAction(e -> {
            for (javafx.scene.Node n : ipTags.getChildren()) {
                if (n instanceof javafx.scene.control.ToggleButton tb) tb.setSelected(false);
            }
        });

        ipFooter.getChildren().addAll(ipIcon, ipSummary, footerSpacer, selectAllBtn, selectNoneBtn, toggleBtn);
        ipFooterContainer.getChildren().addAll(ipFooter, instanceSection, picksDivider, ipSection);

        // Copy button wiring
        copyBtn.setOnAction(e -> {
            String sub = subField.getText().trim().isEmpty() ? "@" : subField.getText().trim();
            String domain = domCombo.getValue() != null ? domCombo.getValue() : "example.com";
            StringBuilder sb = new StringBuilder();
            sb.append("Group: ").append(nameField.getText()).append("\n");
            sb.append("Domain: ").append(domain).append("\n");
            sb.append("Subdomain: ").append(sub).append("\n");
            sb.append("IPs: ").append(String.join(", ", ips)).append("\n");
            String spfPolicy = spfCombo.getValue() != null ? spfCombo.getValue().split(" ")[0] : "~all";
            sb.append("SPF: v=spf1 ").append(ips.stream().map(ip -> "ip4:" + ip).collect(java.util.stream.Collectors.joining(" "))).append(" ").append(spfPolicy);
            javafx.scene.input.Clipboard.getSystemClipboard().setContent(
                    java.util.Collections.singletonMap(javafx.scene.input.DataFormat.PLAIN_TEXT, sb.toString()));
            ToastNotification.success("Group config copied to clipboard");
        });

        // Restore saved provider/account/domain — setValue() does NOT fire
        // the combo's setOnAction handler, so the SpfGroupData model fields
        // would stay null and validation would wrongly report "No valid
        // group configurations found". Write them explicitly here so the
        // apply path sees a complete config.
        if (saved != null && saved.provider != null) {
            provCombo.setValue(saved.provider);
            model.provider = saved.provider;
            loadAccounts.run();
            if (saved.account != null) {
                Platform.runLater(() -> {
                    if (acctCombo.getItems().contains(saved.account)) {
                        acctCombo.setValue(saved.account);
                        model.account = saved.account;
                    } else if (!acctCombo.getItems().isEmpty()) {
                        acctCombo.setValue(acctCombo.getItems().get(0));
                        model.account = acctCombo.getItems().get(0);
                    }
                    // Domain loads async via acctCombo's setOnAction — but that
                    // handler also doesn't fire for setValue(). Trigger it
                    // manually so the domain dropdown populates, and let the
                    // async callback set model.domain when the saved domain
                    // arrives in the list.
                    acctCombo.getOnAction().handle(null);
                });
            }
        } else {
            provCombo.setValue("Cloudflare");
            model.provider = "Cloudflare";
            loadAccounts.run();
        }

        card.getChildren().addAll(header, configSection, ipFooterContainer);
        groupsContainer.getChildren().add(card);
    }

    // ─── Group persistence ───

    /**
     * Cleanup on dialog close: save state, cancel running operations, stop timers.
     */
    private void cleanupOnClose() {
        if (dialogClosed) return; // Prevent double-cleanup
        dialogClosed = true;

        // Stop timers
        autoSaveDebounce.stop();

        // Save groups immediately (sync — dialog is closing anyway)
        saveGroupsToVault();

        // Cancel all running background futures
        for (java.util.concurrent.Future<?> f : activeFutures) {
            if (!f.isDone()) f.cancel(true);
        }
        activeFutures.clear();

    }

    private void scheduleAutoSave() {
        if (suppressAutoSave) return; // Skip during batch operations (e.g., regenerate all names)
        // Use short debounce to coalesce rapid changes (e.g., typing in subdomain field)
        autoSaveDebounce.playFromStart();
        // Header stats reflect group count/domain count/ready state — refresh
        // immediately (not on debounce) so the top bar tracks user input live.
        refreshStats();
        // Any edit while a preset is loaded counts as a dirty change that the
        // preset auto-save debounce should flush back to the preset key.
        markPresetDirty();
    }

    private void saveGroupsToVault() {
        // Per-user scoped: groups live in UserWorkspace, not the shared vault.
        // Previously this wrote to Vault.Settings.savedSpfGroups, which every
        // user shares — two users editing groups simultaneously raced over the
        // same JSON blob, with last-write-wins silently clobbering the loser.
        if (vaultService == null) return;
        String username = com.agency.mtacontrol.security.UserSession.getInstance().getUsername();
        if (username == null) return;
        try {
            com.agency.mtacontrol.model.UserWorkspace ws = vaultService.loadUserWorkspace(username);
            if (ws == null) return;
            String json = JSON.writeValueAsString(groupConfigModels);
            ws.setSavedSpfGroups(json);
            vaultService.saveUserWorkspaceAsync(username, ws);
            log.debug("Auto-saved {} SPF groups to workspace for user '{}'", groupConfigModels.size(), username);
        } catch (Exception e) {
            log.warn("Failed to auto-save SPF groups", e);
        }
    }

    private SpfGroupData extractGroupData(VBox card) {
        SpfGroupData data = new SpfGroupData();
        // Header -> nameField is first child of header HBox
        if (card.getChildren().size() < 2) return null;
        HBox header = (HBox) card.getChildren().get(0);
        for (javafx.scene.Node n : header.getChildren()) {
            if (n instanceof TextField tf) { data.name = tf.getText(); break; }
        }
        // Config section
        VBox configSection = (VBox) card.getChildren().get(1);
        // Grid is first child of configSection
        GridPane grid = (GridPane) configSection.getChildren().get(0);
        for (javafx.scene.Node n : grid.getChildren()) {
            Integer col = GridPane.getColumnIndex(n);
            Integer row = GridPane.getRowIndex(n);
            if (col == null) col = 0;
            if (row == null) row = 0;
            if (row == 1) {
                if (col == 0 && n instanceof ComboBox<?> cb) data.provider = (String) cb.getValue();
                if (col == 1 && n instanceof ComboBox<?> cb) data.account = (String) cb.getValue();
                if (col == 2 && n instanceof ComboBox<?> cb) data.domain = (String) cb.getValue();
                if (col == 3 && n instanceof HBox subBox) {
                    for (javafx.scene.Node sn : subBox.getChildren()) {
                        if (sn instanceof TextField tf) { data.subdomain = tf.getText(); break; }
                    }
                }
            }
        }
        // Policy row is second child of configSection
        HBox policyRow = (HBox) configSection.getChildren().get(1);
        int comboIdx = 0;
        for (javafx.scene.Node pn : policyRow.getChildren()) {
            if (pn instanceof VBox vb) {
                for (javafx.scene.Node vbn : vb.getChildren()) {
                    if (vbn instanceof ComboBox<?> cb) {
                        if (comboIdx == 0) data.spfPolicy = (String) cb.getValue();
                        else if (comboIdx == 1) data.dmarcPolicy = (String) cb.getValue();
                        comboIdx++;
                    }
                }
            }
        }
        // IPs from footer tags
        data.ips = new ArrayList<>();
        if (card.getChildren().size() > 2) {
            VBox footer = (VBox) card.getChildren().get(2);
            for (javafx.scene.Node fn : footer.getChildren()) {
                if (fn instanceof FlowPane fp) {
                    for (javafx.scene.Node tag : fp.getChildren()) {
                        if (tag instanceof Label l) data.ips.add(l.getText());
                    }
                }
            }
        }
        return data;
    }

    private void loadGroupsFromVault() {
        // Read from per-user UserWorkspace ONLY. Legacy shared Vault.Settings
        // fallback caused cross-user contamination (user B sees user A's
        // groups when their workspace is empty). Migration is one-time per
        // user, tracked via UserWorkspace.legacyMigrationsCompleted.
        if (vaultService == null) return;
        if (!groupConfigModels.isEmpty()) return; // already populated (e.g. auto-group)

        String username = com.agency.mtacontrol.security.UserSession.getInstance().getUsername();
        if (username == null) return;
        com.agency.mtacontrol.model.UserWorkspace ws = vaultService.loadUserWorkspace(username);
        if (ws == null) return;

        String json = ws.getSavedSpfGroups();

        // One-time legacy migration. Subsequent loads use workspace only.
        if ((json == null || json.isBlank()) && !ws.isLegacyMigrated("spfGroups")) {
            Vault vault = vaultService.getCurrentVault();
            String legacy = (vault != null && vault.getSettings() != null)
                    ? vault.getSettings().getSavedSpfGroups() : null;
            if (legacy != null && !legacy.isBlank()) {
                log.info("One-time legacy SPF groups migration for user '{}' — adopting {} bytes from shared vault",
                        username, legacy.length());
                ws.setSavedSpfGroups(legacy);
                json = legacy;
            } else {
                log.debug("No legacy SPF groups for user '{}' — starting with empty workspace", username);
            }
            ws.markLegacyMigrated("spfGroups");
            vaultService.saveUserWorkspaceAsync(username, ws);
        }
        if (json == null || json.isBlank()) return;

        try {
            List<SpfGroupData> groups = JSON.readValue(json, new TypeReference<List<SpfGroupData>>() {});
            for (SpfGroupData g : groups) {
                addSpfGroupCard(g.name, g.ips != null ? g.ips : List.of(), g);
            }
            log.debug("Loaded {} saved SPF groups", groups.size());
        } catch (Exception e) {
            log.warn("Failed to load saved SPF groups", e);
        }
    }

    /**
     * Serializable data for a single SPF group card.
     */
    public static class SpfGroupData {
        public String name;
        public String provider;
        public String account;
        public String domain;
        public String subdomain;
        public String spfPolicy;
        public String dmarcPolicy;
        /** rua/ruf email for DMARC — matches the wizard's SpfGroupConfig.dmarcEmail. */
        public String dmarcEmail;
        public boolean wipeExisting;
        public boolean addARecords = true;
        public boolean allIpsForARecords = true;  // true = all group IPs, false = custom count
        public int aRecordCount = 1;              // used when allIpsForARecords is false (min 1)
        public List<String> ips;

        // ── SPF mechanisms (RFC 7208) ──
        /** Include {@code a} mechanism — authorize the domain's A records. */
        public boolean includeA = false;
        /** Include {@code mx} mechanism — authorize the domain's MX hosts. */
        public boolean includeMx = false;

        // ── DMARC tags (RFC 7489) ──
        /** {@code sp=} — policy for subdomains. null/empty = inherit p=. */
        public String subdomainPolicy;
        /** {@code pct=} — percentage of mail to apply policy to. Default 100. */
        public int dmarcPct = 100;
        /** {@code ruf=} — forensic-report URI (separate from rua). */
        public String rufEmail;
    }


    /**
     * Result of SPF/DMARC operation.
     */
    public static class SpfDmarcResult {
        public String provider;
        public String domain;
        public String spfHostname;  // The subdomain/hostname used for SPF record
        public int ipsProcessed;
        public boolean spfSuccess;
        public boolean dmarcSuccess;
        public String spfRecord;
        public String dmarcRecord;
        public String spfError;
        public String dmarcError;

        public boolean isSuccess() {
            return spfSuccess || dmarcSuccess;
        }
    }
}
