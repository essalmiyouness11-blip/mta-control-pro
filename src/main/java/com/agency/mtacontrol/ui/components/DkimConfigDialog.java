package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.model.Credentials;
import com.agency.mtacontrol.model.DkimKeyRecord;
import com.agency.mtacontrol.model.Server;
import com.agency.mtacontrol.model.Vault;
import com.agency.mtacontrol.security.VaultService;
import com.agency.mtacontrol.service.ErrorSuggestionEngine;
import com.agency.mtacontrol.service.OperationManager;
import com.agency.mtacontrol.service.OperationManager.Operation;
import com.agency.mtacontrol.service.OperationManager.OperationType;
import com.agency.mtacontrol.service.dkim.DkimService;
import com.agency.mtacontrol.service.dns.*;
import com.agency.mtacontrol.service.ssh.SshConnectionService;
import com.agency.mtacontrol.service.ssh.SshCredentialResolver;
import javafx.application.Platform;
import java.util.prefs.Preferences;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.Modality;
import com.agency.mtacontrol.ui.theme.AppTheme;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

/**
 * Professional DKIM configuration dialog for PowerMTA servers.
 *
 * Features:
 * - Auto-resolved SSH credentials via SshCredentialResolver hierarchy
 * - OperationManager-tracked background execution
 * - Parallel deployment across servers with per-server progress
 * - Danger confirmation before destructive operations
 * - DNS record auto-addition via configured providers
 * - Per-IP DKIM selector support
 * - Version-aware PMTA configuration
 */
public class DkimConfigDialog extends Dialog<DkimConfigDialog.DkimConfigResult> {

    private static final Logger log = LoggerFactory.getLogger(DkimConfigDialog.class);

    private final VaultService vaultService;
    /** Full pool of servers the user may pick from. Drives the in-dialog
     *  picker so the operator can target ANY server, not just whatever was
     *  pre-selected in the calling view. */
    private final List<Server> availableServers;
    /** Live selection — the subset of availableServers the user has checked
     *  in the picker. Initialised to the preSelected list from the caller and
     *  kept in sync with the picker's selectionModel. Downstream code reads
     *  this when actually applying DKIM. */
    private final List<Server> servers;
    private final DkimService dkimService;
    private final SshConnectionService sshConnectionService;
    private Label headerSubtitleLabel;

    // Server selection — Server-typed checkbox list (replaces the old
    // string-based ListView). Selection state is owned per-Server so we don't
    // have to round-trip through display strings.
    private ListView<Server> serverListView;
    /** Tracks the checked subset of {@link #availableServers}. Updated by
     *  per-row checkbox cells; mirrored into {@link #servers} on every change. */
    private final java.util.Set<Server> checkedServers = new java.util.HashSet<>();
    private Label serverSummaryLabel;
    private Button showAllToggleBtn;
    /** When true, the picker exposes the full pool. When false (default), it
     *  only shows the caller's pre-selected subset — matching what the user
     *  ticked in the source table. The user clicks "Add more servers…" to
     *  expand. */
    private boolean showAllServers = false;
    private java.util.List<Server> initialPreSelection = new java.util.ArrayList<>();

    // SSH Resolution
    private Label sshResolutionStatus;
    private CheckBox overrideSshCheckbox;
    private VBox manualSshBox;

    // SSH manual override fields
    private ComboBox<String> sshCredentialsCombo;
    private RadioButton passwordAuthRadio;
    private RadioButton keyAuthRadio;
    private TextField sshHostField;
    private TextField sshPortField;
    private TextField sshUsernameField;
    private PasswordField sshPasswordField;
    private TextArea sshPrivateKeyArea;
    private PasswordField sshPassphraseField;

    // DKIM Configuration
    private static final Preferences prefs = Preferences.userNodeForPackage(DkimConfigDialog.class);
    private TextField domainField;
    private TextField selectorField;
    private CheckBox useIpBasedSelectorsCheckbox;
    private TextField selectorPrefixField;
    private ComboBox<Integer> keySizeCombo;
    private ComboBox<String> pmtaVersionCombo;
    private CheckBox backupConfigCheckbox;
    private CheckBox restartPmtaCheckbox;
    private TextField pmtaConfigPathField;
    private TextField dkimIdentityField;

    // DNS Options
    private CheckBox addToDnsCheckbox;
    private ComboBox<String> dnsProviderCombo;
    private ComboBox<String> dnsAccountCombo;
    private ComboBox<String> dnsDomainCombo;
    private CheckBox useCustomDomainCheckbox;

    // SSH auth visibility toggle
    private VBox passwordAuthBox;
    private VBox keyAuthBox;

    // Progress

    /**
     * Legacy single-list constructor — keeps the dialog functional for
     * callers that haven't been migrated to pass the full server pool yet.
     * Treats the provided list as BOTH the preselection AND the available
     * pool, so the picker shows only those servers (current behaviour).
     */
    public DkimConfigDialog(VaultService vaultService, List<Server> servers) {
        this(vaultService, servers, servers);
    }

    /**
     * Full constructor: the picker exposes {@code availableServers} as the
     * choice pool, with {@code preSelected} initially highlighted. The user
     * can add or remove any server from the target list inside the dialog
     * (the SPF/DMARC dialog uses the same pattern). When the user clicks
     * Configure DKIM, the actual operation runs against the live selection,
     * not the constructor's preSelection.
     */
    public DkimConfigDialog(VaultService vaultService,
                            List<Server> preSelected,
                            List<Server> availableServers) {
        this.vaultService = vaultService;
        List<Server> pool = availableServers != null && !availableServers.isEmpty()
                ? new ArrayList<>(availableServers)
                : (preSelected != null ? new ArrayList<>(preSelected) : new ArrayList<>());
        this.availableServers = pool;
        // Start `servers` (the live selection) as the preSelected subset;
        // we'll keep it in sync with the listview's selectionModel below.
        this.servers = new ArrayList<>(preSelected != null ? preSelected : pool);
        this.dkimService = new DkimService();
        this.sshConnectionService = new SshConnectionService();

        setTitle("DKIM Configuration for PowerMTA");
        setHeaderText(null);
        initModality(Modality.NONE);
        setResizable(true);

        DialogPane dialogPane = getDialogPane();
        dialogPane.getStyleClass().add("bg-surface");

        // Explicitly load the app theme stylesheets into the dialog pane.
        // Without this, the DialogPane has no parent Scene to inherit from
        // (the dialog is initModality(NONE) with no owner), and *none* of
        // the .styled-input / .button-primary / .card / .toggle-switch /
        // .chip CSS classes resolve — defaulting to bare JavaFX styling.
        // That's why earlier visual changes "didn't work" — the classes were
        // attached but never had a stylesheet to look them up in.
        try {
            String awsTheme = getClass().getResource("/css/aws-theme.css").toExternalForm();
            if (!dialogPane.getStylesheets().contains(awsTheme)) {
                dialogPane.getStylesheets().add(awsTheme);
            }
        } catch (Exception ignored) {}
        try {
            String tableStyles = getClass().getResource("/css/table-styles.css").toExternalForm();
            if (!dialogPane.getStylesheets().contains(tableStyles)) {
                dialogPane.getStylesheets().add(tableStyles);
            }
        } catch (Exception ignored) {}
        // Push stylesheets onto the dialog's *Scene* (not just the pane). The
        // Scene is created by JavaFX on first show, and child stages launched
        // from this dialog (OperationRunnerView) copy stylesheets from the
        // parent's Scene — so without this, the runner window opens with zero
        // theme classes resolved (log console renders white-on-white, buttons
        // look like default JavaFX). Also applies dark/high-contrast classes.
        setOnShown(e -> {
            try {
                javafx.scene.Scene scene = dialogPane.getScene();
                if (scene == null) return;
                try {
                    String aws = getClass().getResource("/css/aws-theme.css").toExternalForm();
                    if (!scene.getStylesheets().contains(aws)) scene.getStylesheets().add(aws);
                } catch (Exception ignored) {}
                try {
                    String table = getClass().getResource("/css/table-styles.css").toExternalForm();
                    if (!scene.getStylesheets().contains(table)) scene.getStylesheets().add(table);
                } catch (Exception ignored) {}
                try {
                    com.agency.mtacontrol.ui.ThemeManager.getInstance().applyThemeToScene(scene);
                } catch (Exception ignored) {}
            } catch (Exception ignored) {}
        });

        // Header built from the app's standard CSS classes so it picks up
        // the same look as every other modern dialog (matches BaseDialog).
        // No inline styling: light/dark/high-contrast themes auto-apply via
        // .dialog-header / .dialog-title / .dialog-description / .dialog-header-badge.
        org.kordamp.ikonli.javafx.FontIcon headerIcon = new org.kordamp.ikonli.javafx.FontIcon(
                org.kordamp.ikonli.fontawesome5.FontAwesomeSolid.KEY);
        headerIcon.setIconSize(22);
        headerIcon.setIconColor(javafx.scene.paint.Color.web(AppTheme.PRIMARY));

        Label headerTitleLabel = new Label("DKIM Configuration");
        headerTitleLabel.getStyleClass().add("dialog-title");
        headerSubtitleLabel = new Label("Configure DKIM signing for " + this.servers.size() + " server(s)");
        headerSubtitleLabel.getStyleClass().add("dialog-description");
        VBox titleStack = new VBox(2, headerTitleLabel, headerSubtitleLabel);

        Label badge = new Label("PowerMTA");
        badge.getStyleClass().add("dialog-header-badge");

        javafx.scene.layout.Region headerSpacer = new javafx.scene.layout.Region();
        HBox.setHgrow(headerSpacer, Priority.ALWAYS);

        HBox headerRow = new HBox(14, headerIcon, titleStack, headerSpacer, badge);
        headerRow.setAlignment(Pos.CENTER_LEFT);

        VBox headerBox = new VBox(headerRow);
        headerBox.getStyleClass().add("dialog-header");
        dialogPane.setHeader(headerBox);

        ScrollPane scrollPane = new ScrollPane(buildContent());
        scrollPane.setFitToWidth(true);
        scrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scrollPane.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        scrollPane.getStyleClass().add("scroll-transparent");

        dialogPane.setContent(scrollPane);
        dialogPane.getButtonTypes().addAll(ButtonType.APPLY, ButtonType.CANCEL);

        // Responsive sizing: cap at 1100px wide for huge monitors, scale down
        // to 720px min so it fits on 1280x800 laptops without horizontal
        // scrolling. Height is bounded so the user always sees the footer
        // (Apply / Cancel) even on short screens — the scroll pane handles
        // long form bodies.
        javafx.geometry.Rectangle2D screen = javafx.stage.Screen.getPrimary().getVisualBounds();
        double targetW = Math.min(1100, Math.max(720, screen.getWidth() * 0.55));
        double targetH = Math.min(820, Math.max(540, screen.getHeight() * 0.78));
        dialogPane.setPrefWidth(targetW);
        dialogPane.setPrefHeight(targetH);
        dialogPane.setMinWidth(720);
        dialogPane.setMinHeight(540);

        // Apply modern .styled-* CSS classes to every input in one sweep so
        // the form matches the rest of the app: 8px-radius fields, primary
        // focus glow, larger touch target heights — without editing every
        // declaration site.
        applyModernInputStyles(scrollPane);

        // Footer: single primary "Apply" + ghost Cancel. The legacy "Run in
        // Advanced View" button has been removed because Apply now routes
        // through the same OperationRunnerView path — having two buttons that
        // do the same thing was UI noise and confused new users.
        Button applyButton = (Button) dialogPane.lookupButton(ButtonType.APPLY);
        applyButton.setText("Apply DKIM Configuration");
        applyButton.getStyleClass().add("button-primary");
        // Beefy primary CTA: visible shadow, slightly larger touch target.
        applyButton.setStyle("-fx-pref-height: 42; -fx-font-size: 13px; "
                + "-fx-font-weight: 700; -fx-padding: 0 22 0 18; "
                + "-fx-background-radius: 10; "
                + "-fx-effect: dropshadow(gaussian, rgba(59,130,246,0.35), 8, 0, 0, 2);");
        org.kordamp.ikonli.javafx.FontIcon applyIcon = new org.kordamp.ikonli.javafx.FontIcon(
                org.kordamp.ikonli.fontawesome5.FontAwesomeSolid.PLAY_CIRCLE);
        applyIcon.setIconSize(14);
        applyIcon.setIconColor(javafx.scene.paint.Color.WHITE);
        applyButton.setGraphic(applyIcon);
        applyButton.setTooltip(new javafx.scene.control.Tooltip(
                "Review confirmation, then run via the unified operation runner — "
                + "per-server live status, retries, streaming logs, exportable DNS records."));
        applyButton.addEventFilter(javafx.event.ActionEvent.ACTION, event -> {
            event.consume();
            confirmAndApply();
        });

        Node cancelBtn = dialogPane.lookupButton(ButtonType.CANCEL);
        if (cancelBtn != null) cancelBtn.getStyleClass().add("button-ghost");

        setResultConverter(buttonType -> null);

        updateSshResolutionStatus();
    }

    private VBox buildContent() {
        VBox content = new VBox(18);
        content.setPadding(new Insets(AppTheme.SPACING_LG));

        try {
            content.getChildren().add(wrapInCard(
                    1, "Target Servers",
                    "Pick which servers will receive DKIM",
                    org.kordamp.ikonli.fontawesome5.FontAwesomeSolid.SERVER,
                    "Required", AppTheme.PRIMARY,
                    buildServerSection()));
            content.getChildren().add(wrapInCard(
                    2, "SSH Connection",
                    "How we'll authenticate to each target server",
                    org.kordamp.ikonli.fontawesome5.FontAwesomeSolid.PLUG,
                    "Auto-resolved", AppTheme.SUCCESS,
                    buildSshSection()));
            content.getChildren().add(wrapInCard(
                    3, "DKIM Configuration",
                    "Signing key, selector, and PowerMTA wiring",
                    org.kordamp.ikonli.fontawesome5.FontAwesomeSolid.KEY,
                    "Required", AppTheme.PRIMARY,
                    buildDkimSection()));
            content.getChildren().add(wrapInCard(
                    4, "DNS Records",
                    "Auto-publish the DKIM TXT record at your DNS provider",
                    org.kordamp.ikonli.fontawesome5.FontAwesomeSolid.GLOBE,
                    "Optional", "#94A3B8",
                    buildDnsSection()));
        } catch (Exception e) {
            log.error("Error building DKIM dialog content", e);
            content.getChildren().add(new Label("Error building dialog: " + ErrorSuggestionEngine.friendly(e)));
        }

        return content;
    }

    /**
     * Walks the dialog's scene graph and attaches the modern .styled-*
     * CSS classes to every form control. Single-pass post-build so the
     * individual field declarations stay terse — no need to remember to
     * add a class on each new input. The classes give:
     *   - .styled-input  → 40px height, 8px radius, primary-blue focus glow
     *   - .styled-combo  → matching combo styling
     *   - .styled-textarea → mono-font textarea with focus glow
     *   - .styled-checkbox → larger, themed checkbox
     */
    private void applyModernInputStyles(javafx.scene.Parent root) {
        java.util.Deque<javafx.scene.Node> stack = new java.util.ArrayDeque<>();
        stack.push(root);
        while (!stack.isEmpty()) {
            javafx.scene.Node n = stack.pop();
            if (n instanceof javafx.scene.control.TextArea ta) {
                if (!ta.getStyleClass().contains("styled-textarea")) ta.getStyleClass().add("styled-textarea");
            } else if (n instanceof javafx.scene.control.TextField tf) {
                if (!tf.getStyleClass().contains("styled-input")) tf.getStyleClass().add("styled-input");
            } else if (n instanceof javafx.scene.control.ComboBox<?> cb) {
                if (!cb.getStyleClass().contains("styled-combo")) cb.getStyleClass().add("styled-combo");
            } else if (n instanceof javafx.scene.control.CheckBox ck) {
                if (!ck.getStyleClass().contains("styled-checkbox")) ck.getStyleClass().add("styled-checkbox");
            }
            // Recurse into children.
            if (n instanceof javafx.scene.Parent p) {
                for (javafx.scene.Node child : p.getChildrenUnmodifiable()) stack.push(child);
            }
            // ScrollPane.content is not in getChildren — descend explicitly.
            if (n instanceof javafx.scene.control.ScrollPane sp && sp.getContent() != null) {
                stack.push(sp.getContent());
            }
        }
    }

    /**
     * Rebuilt section card: numbered step badge + icon + title + status pill
     * + helper subtitle, with a top "rule" separating header from form body.
     * Visually distinct sections give the dialog a clear flow instead of
     * looking like a bag of fields.
     */
    private VBox wrapInCard(int stepNumber, String title, String subtitle,
                            org.kordamp.ikonli.fontawesome5.FontAwesomeSolid iconType,
                            String statusText, String statusColor,
                            VBox content) {
        // Numbered step badge — a 24px circle with the number, primary tint.
        Label stepBadge = new Label(String.valueOf(stepNumber));
        stepBadge.setMinSize(26, 26);
        stepBadge.setMaxSize(26, 26);
        stepBadge.setAlignment(Pos.CENTER);
        stepBadge.setStyle("-fx-background-color: " + AppTheme.PRIMARY + "; "
                + "-fx-text-fill: white; -fx-font-size: 12px; -fx-font-weight: 700; "
                + "-fx-background-radius: 13;");

        org.kordamp.ikonli.javafx.FontIcon icon = new org.kordamp.ikonli.javafx.FontIcon(iconType);
        icon.setIconSize(16);
        icon.setIconColor(javafx.scene.paint.Color.web(AppTheme.PRIMARY));

        Label titleLabel = new Label(title);
        titleLabel.setStyle("-fx-font-size: 15px; -fx-font-weight: 700; "
                + "-fx-text-fill: " + AppTheme.textPrimary() + ";");

        // Right-aligned status pill that varies per section.
        Label statusPill = new Label(statusText);
        statusPill.setStyle("-fx-font-size: 10px; -fx-font-weight: 700; "
                + "-fx-text-transform: uppercase; "
                + "-fx-padding: 4 10 4 10; "
                + "-fx-background-color: " + statusColor + "1F; "
                + "-fx-text-fill: " + statusColor + "; "
                + "-fx-background-radius: 10;");

        javafx.scene.layout.Region titleSpacer = new javafx.scene.layout.Region();
        HBox.setHgrow(titleSpacer, Priority.ALWAYS);

        HBox titleRow = new HBox(10, stepBadge, icon, titleLabel, titleSpacer, statusPill);
        titleRow.setAlignment(Pos.CENTER_LEFT);

        Label subtitleLabel = new Label(subtitle);
        subtitleLabel.setStyle("-fx-font-size: 12px; -fx-text-fill: "
                + AppTheme.textSecondary() + "; -fx-padding: 0 0 0 36;");
        subtitleLabel.setWrapText(true);

        javafx.scene.control.Separator headerRule = new javafx.scene.control.Separator();
        headerRule.setStyle("-fx-padding: 4 0 4 0; -fx-opacity: 0.45;");

        VBox card = new VBox(AppTheme.SPACING_SM, titleRow, subtitleLabel, headerRule);
        card.getChildren().addAll(content.getChildren());
        card.getStyleClass().addAll("card");
        card.setStyle("-fx-background-color: " + AppTheme.surface() + "; "
                + "-fx-background-radius: 14; "
                + "-fx-border-color: " + AppTheme.border() + "; "
                + "-fx-border-radius: 14; "
                + "-fx-border-width: 1; "
                + "-fx-effect: dropshadow(gaussian, rgba(0,0,0,0.05), 8, 0, 0, 2);");
        card.setPadding(new Insets(18, 20, 20, 20));
        return card;
    }

    /**
     * Wraps a CheckBox visually as a modern toggle switch (Material/iOS style)
     * while keeping it functional. The original CheckBox stays in the scene
     * graph as the source of truth so all existing listeners + persistence
     * continue to work; we just hide its native rendering and bind a styled
     * switch to its {@code selectedProperty()}.
     */
    private HBox asToggleRow(String labelText, CheckBox source) {
        Label label = new Label(labelText);
        label.setStyle("-fx-font-size: 13px; -fx-text-fill: " + AppTheme.textPrimary() + ";");

        javafx.scene.layout.Region spacer = new javafx.scene.layout.Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        javafx.scene.layout.StackPane track = new javafx.scene.layout.StackPane();
        track.setMinSize(40, 22);
        track.setMaxSize(40, 22);
        track.setCursor(javafx.scene.Cursor.HAND);

        javafx.scene.shape.Circle thumb = new javafx.scene.shape.Circle(8);
        thumb.setFill(javafx.scene.paint.Color.WHITE);
        thumb.setEffect(new javafx.scene.effect.DropShadow(3, 0, 1,
                javafx.scene.paint.Color.rgb(0, 0, 0, 0.25)));
        javafx.scene.layout.StackPane.setAlignment(thumb, Pos.CENTER_LEFT);
        track.getChildren().add(thumb);

        Runnable paint = () -> {
            boolean on = source.isSelected();
            track.setStyle("-fx-background-color: " + (on ? AppTheme.PRIMARY : "#CBD5E1")
                    + "; -fx-background-radius: 11;");
            javafx.animation.TranslateTransition tt = new javafx.animation.TranslateTransition(
                    javafx.util.Duration.millis(120), thumb);
            tt.setToX(on ? 18 : 2);
            tt.play();
        };
        paint.run();
        source.selectedProperty().addListener((o, ov, nv) -> paint.run());
        // Use fire() so any setOnAction handler attached to the underlying
        // CheckBox (DNS auto-add, IP-based selectors, etc.) runs as if the
        // user clicked the native checkbox. Plain setSelected() only flips
        // the property — it doesn't dispatch the action event.
        track.setOnMouseClicked(e -> source.fire());
        label.setOnMouseClicked(e -> source.fire());
        label.setCursor(javafx.scene.Cursor.HAND);

        // The native CheckBox stays alive (off-screen) so other code paths
        // that read its isSelected() / bind to it keep working.
        source.setVisible(false);
        source.setManaged(false);

        HBox row = new HBox(12, label, spacer, track);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(6, 4, 6, 4));
        return row;
    }

    private VBox buildServerSection() {
        VBox section = new VBox(AppTheme.SPACING_SM);

        // Capture the caller's pre-selection — the dialog defaults to ONLY
        // these servers in the picker, matching what the user ticked in the
        // source table. The full pool is only revealed when they click
        // "Add more servers…", so the dialog respects intent on open.
        initialPreSelection = new java.util.ArrayList<>(servers);
        checkedServers.clear();
        checkedServers.addAll(initialPreSelection);

        // Stable display ordering: by display name, case-insensitive.
        availableServers.sort(java.util.Comparator.comparing(
                s -> s.getDisplayName() == null ? "~" : s.getDisplayName(),
                String.CASE_INSENSITIVE_ORDER));

        serverListView = new ListView<>();
        serverListView.setMaxHeight(220);
        serverListView.setPrefHeight(180);
        serverListView.getStyleClass().add("bg-secondary");

        // Per-row CheckBox cell. Makes multi-select visually obvious (the old
        // ListView selection highlight was easy to miss) and lets the user
        // toggle items without holding Ctrl/Shift.
        serverListView.setCellFactory(lv -> new javafx.scene.control.ListCell<>() {
            private final CheckBox cb = new CheckBox();
            private final Label nameLabel = new Label();
            private final Label providerChip = new Label();
            private final Label ipLabel = new Label();
            private final javafx.scene.layout.Region grow = new javafx.scene.layout.Region();
            private final HBox row = new HBox(10, cb, nameLabel, providerChip, grow, ipLabel);
            {
                row.setAlignment(Pos.CENTER_LEFT);
                row.setPadding(new Insets(4, 8, 4, 8));
                HBox.setHgrow(grow, Priority.ALWAYS);
                providerChip.setStyle("-fx-font-size: 10px; -fx-background-radius: 6; "
                        + "-fx-padding: 1 8 1 8; -fx-background-color: #2563eb22; "
                        + "-fx-text-fill: #2563eb;");
                ipLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.textSecondary() + ";");
                cb.setOnAction(e -> {
                    Server item = getItem();
                    if (item == null) return;
                    if (cb.isSelected()) checkedServers.add(item);
                    else checkedServers.remove(item);
                    syncCheckedToSelection();
                });
                row.setOnMouseClicked(e -> {
                    if (getItem() != null && !cb.isFocused()) {
                        cb.setSelected(!cb.isSelected());
                        cb.getOnAction().handle(null);
                    }
                });
            }
            @Override
            protected void updateItem(Server item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) { setGraphic(null); return; }
                nameLabel.setText(item.getDisplayName() != null ? item.getDisplayName() : "(unnamed)");
                providerChip.setText(item.getProvider() != null ? item.getProvider().name() : "—");
                int extras = item.getSecondaryIps() != null ? item.getSecondaryIps().size() : 0;
                String ip = item.getPrimaryPublicIp() != null ? item.getPrimaryPublicIp() : "—";
                ipLabel.setText(extras > 0 ? ip + "  +" + extras + " IPs" : ip);
                cb.setSelected(checkedServers.contains(item));
                setGraphic(row);
            }
        });

        // Quick actions row: summary on the left, All/None + expand/collapse on the right.
        serverSummaryLabel = new Label();
        serverSummaryLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.textSecondary() + ";");

        Button allBtn = new Button("All");
        Button noneBtn = new Button("None");
        for (Button b : new Button[]{allBtn, noneBtn}) {
            b.getStyleClass().add("button-ghost");
            b.setStyle("-fx-font-size: 11px; -fx-padding: 2 10 2 10;");
        }
        allBtn.setOnAction(e -> {
            checkedServers.addAll(serverListView.getItems());
            serverListView.refresh();
            syncCheckedToSelection();
        });
        noneBtn.setOnAction(e -> {
            for (Server s : serverListView.getItems()) checkedServers.remove(s);
            serverListView.refresh();
            syncCheckedToSelection();
        });

        // Expand control — toggles between "your selection" and "all servers".
        // Hidden when the pool is already equal to the pre-selection (nothing
        // extra to reveal).
        showAllToggleBtn = new Button();
        showAllToggleBtn.getStyleClass().add("button-link");
        showAllToggleBtn.setStyle("-fx-font-size: 11px;");
        showAllToggleBtn.setOnAction(e -> {
            showAllServers = !showAllServers;
            populateServerListItems();
        });

        javafx.scene.layout.Region quickSpacer = new javafx.scene.layout.Region();
        HBox.setHgrow(quickSpacer, Priority.ALWAYS);
        HBox quickActions = new HBox(6, serverSummaryLabel, quickSpacer, showAllToggleBtn, allBtn, noneBtn);
        quickActions.setAlignment(javafx.geometry.Pos.CENTER_LEFT);

        section.getChildren().addAll(quickActions, serverListView);
        populateServerListItems();
        return section;
    }

    /**
     * Refresh the visible list. When {@link #showAllServers} is false, only the
     * caller's pre-selected subset is shown — matches what they ticked in the
     * source table. When true, the full {@link #availableServers} pool is shown.
     */
    private void populateServerListItems() {
        List<Server> visible = showAllServers
                ? new ArrayList<>(availableServers)
                : new ArrayList<>(initialPreSelection);
        serverListView.getItems().setAll(visible);
        // If the pool has the same size as the preselection, nothing extra to
        // show — hide the toggle entirely.
        boolean hasMore = availableServers.size() > initialPreSelection.size();
        showAllToggleBtn.setVisible(hasMore);
        showAllToggleBtn.setManaged(hasMore);
        showAllToggleBtn.setText(showAllServers
                ? "← Show only my selection"
                : "+ Add more servers (" + (availableServers.size() - initialPreSelection.size()) + ")");
        syncCheckedToSelection();
    }

    /** Mirror {@link #checkedServers} into {@link #servers} and refresh header. */
    private void syncCheckedToSelection() {
        servers.clear();
        // Preserve original ordering when copying back.
        for (Server s : availableServers) {
            if (checkedServers.contains(s)) servers.add(s);
        }
        int total = serverListView != null ? serverListView.getItems().size() : 0;
        int checked = 0;
        if (serverListView != null) {
            for (Server s : serverListView.getItems()) if (checkedServers.contains(s)) checked++;
        }
        if (serverSummaryLabel != null) {
            serverSummaryLabel.setText(checked + " of " + total + " selected");
        }
        if (headerSubtitleLabel != null) {
            headerSubtitleLabel.setText("Configure DKIM signing for " + servers.size() + " server(s)");
        }
        updateSshResolutionStatus();
    }

    private VBox buildSshSection() {
        VBox section = new VBox(AppTheme.SPACING_SM);

        // Auto-resolution status
        sshResolutionStatus = new Label();
        sshResolutionStatus.setWrapText(true);
        sshResolutionStatus.setStyle("-fx-font-size: " + AppTheme.FONT_SM + "px; -fx-text-fill: " +
                AppTheme.textPrimary() + ";");

        HBox resolutionRow = new HBox(AppTheme.SPACING_MD);
        resolutionRow.setAlignment(Pos.CENTER_LEFT);

        Button viewResolutionBtn = new Button("View Resolution Details");
        viewResolutionBtn.setOnAction(e -> showResolutionDetails());
        viewResolutionBtn.getStyleClass().add("button-secondary");

        resolutionRow.getChildren().addAll(sshResolutionStatus, viewResolutionBtn);
        HBox.setHgrow(sshResolutionStatus, Priority.ALWAYS);

        // Override checkbox
        overrideSshCheckbox = new CheckBox("Override auto-resolved credentials (enter manually)");
        overrideSshCheckbox.setStyle("-fx-font-size: " + AppTheme.FONT_SM + "px; -fx-text-fill: " +
                AppTheme.textSecondary() + ";");
        overrideSshCheckbox.setOnAction(e -> {
            manualSshBox.setVisible(overrideSshCheckbox.isSelected());
            manualSshBox.setManaged(overrideSshCheckbox.isSelected());
            if (overrideSshCheckbox.isSelected()) {
                loadSshCredentials();
            }
        });

        // Manual SSH fields (hidden by default)
        manualSshBox = buildManualSshFields();
        manualSshBox.setVisible(false);
        manualSshBox.setManaged(false);

        section.getChildren().addAll(resolutionRow, overrideSshCheckbox, manualSshBox);
        return section;
    }

    private VBox buildManualSshFields() {
        VBox box = new VBox(AppTheme.SPACING_SM);
        box.setPadding(new Insets(AppTheme.SPACING_SM, 0, 0, AppTheme.SPACING_LG));
        box.setStyle("-fx-border-color: " + AppTheme.border() + "; -fx-border-width: 0 0 0 3; -fx-padding: 10;");

        // Saved credentials dropdown
        HBox credRow = new HBox(AppTheme.SPACING_MD);
        credRow.setAlignment(Pos.CENTER_LEFT);

        VBox credBox = new VBox(AppTheme.SPACING_XS);
        Label credLabel = new Label("Saved Credentials:");
        credLabel.getStyleClass().add("label-field");
        sshCredentialsCombo = new ComboBox<>();
        sshCredentialsCombo.setPromptText("Select or enter manually");
        sshCredentialsCombo.setPrefWidth(300);
        sshCredentialsCombo.setOnAction(e -> onSshCredentialSelected());
        credBox.getChildren().addAll(credLabel, sshCredentialsCombo);

        credRow.getChildren().add(credBox);

        // Auth type
        HBox authTypeRow = new HBox(AppTheme.SPACING_XXL);
        authTypeRow.setAlignment(Pos.CENTER_LEFT);

        ToggleGroup authGroup = new ToggleGroup();
        passwordAuthRadio = new RadioButton("Password");
        passwordAuthRadio.getStyleClass().add("label-field");
        passwordAuthRadio.setToggleGroup(authGroup);
        passwordAuthRadio.setSelected(true);
        passwordAuthRadio.setOnAction(e -> updateAuthFields());

        keyAuthRadio = new RadioButton("SSH Key");
        keyAuthRadio.getStyleClass().add("label-field");
        keyAuthRadio.setToggleGroup(authGroup);
        keyAuthRadio.setOnAction(e -> updateAuthFields());

        authTypeRow.getChildren().addAll(passwordAuthRadio, keyAuthRadio);

        sshHostField = new TextField();
        sshHostField.setVisible(false);
        sshHostField.setManaged(false);

        HBox sshRow1 = new HBox(AppTheme.SPACING_LG);
        sshRow1.setAlignment(Pos.CENTER_LEFT);

        VBox portBox = new VBox(AppTheme.SPACING_XS);
        Label portLabel = new Label("Port:");
        portLabel.getStyleClass().add("label-field");
        sshPortField = new TextField("22");
        sshPortField.setPrefWidth(80);
        portBox.getChildren().addAll(portLabel, sshPortField);

        VBox userBox = new VBox(AppTheme.SPACING_XS);
        Label userLabel = new Label("Username:");
        userLabel.getStyleClass().add("label-field");
        sshUsernameField = new TextField();
        sshUsernameField.setPromptText("root");
        sshUsernameField.setPrefWidth(150);
        userBox.getChildren().addAll(userLabel, sshUsernameField);

        sshRow1.getChildren().addAll(portBox, userBox);

        // Password auth
        passwordAuthBox = new VBox(AppTheme.SPACING_XS);
        Label pwLabel = new Label("Password:");
        pwLabel.getStyleClass().add("label-field");
        sshPasswordField = new PasswordField();
        sshPasswordField.setPromptText("SSH password");
        sshPasswordField.setPrefWidth(300);
        passwordAuthBox.getChildren().addAll(pwLabel, sshPasswordField);

        // Key auth
        keyAuthBox = new VBox(AppTheme.SPACING_SM);
        keyAuthBox.setVisible(false);
        keyAuthBox.setManaged(false);

        Label keyLabel = new Label("Private Key (PEM):");
        keyLabel.getStyleClass().add("label-field");
        sshPrivateKeyArea = new TextArea();
        sshPrivateKeyArea.setPromptText("-----BEGIN RSA PRIVATE KEY-----\n...\n-----END RSA PRIVATE KEY-----");
        sshPrivateKeyArea.setPrefHeight(80);
        sshPrivateKeyArea.getStyleClass().addAll("styled-textarea", "mono");

        HBox passphraseRow = new HBox(AppTheme.SPACING_MD);
        passphraseRow.setAlignment(Pos.CENTER_LEFT);
        Label passphraseLabel = new Label("Passphrase:");
        passphraseLabel.getStyleClass().add("label-field");
        sshPassphraseField = new PasswordField();
        sshPassphraseField.setPromptText("Optional");
        sshPassphraseField.setPrefWidth(200);
        passphraseRow.getChildren().addAll(passphraseLabel, sshPassphraseField);

        keyAuthBox.getChildren().addAll(keyLabel, sshPrivateKeyArea, passphraseRow);

        box.getChildren().addAll(credRow, authTypeRow, sshRow1, passwordAuthBox, keyAuthBox);
        return box;
    }

    private VBox buildDkimSection() {
        VBox section = new VBox(AppTheme.SPACING_SM);

        // Row 1: Domain, Selector, Key Size, PMTA Version
        FlowPane row1 = new FlowPane(AppTheme.SPACING_LG, AppTheme.SPACING_SM);
        row1.setAlignment(Pos.CENTER_LEFT);

        VBox domainBox = new VBox(AppTheme.SPACING_XS);
        Label domainLabel = new Label("Signing Domain:");
        domainLabel.getStyleClass().add("label-field");
        domainField = new TextField(prefs.get("dkim.domain", ""));
        domainField.setPromptText("e.g., example.com");
        domainField.setPrefWidth(200);
        Label domainHelp = new Label("The domain used for DKIM signing (e.g., example.com)");
        domainHelp.getStyleClass().add("label-helper");
        domainBox.getChildren().addAll(domainLabel, domainField, domainHelp);

        VBox selectorBox = new VBox(AppTheme.SPACING_XS);
        Label selectorLabel = new Label("DKIM Selector:");
        selectorLabel.getStyleClass().add("label-field");
        selectorField = new TextField(prefs.get("dkim.selector", "mail"));
        selectorField.setPromptText("e.g., mail, dkim2024");
        selectorField.setPrefWidth(150);
        Label selectorHelp = new Label("DNS selector prefix for the DKIM key (default: mail)");
        selectorHelp.getStyleClass().add("label-helper");
        selectorBox.getChildren().addAll(selectorLabel, selectorField, selectorHelp);

        VBox keySizeBox = new VBox(AppTheme.SPACING_XS);
        Label keySizeLabel = new Label("Key Size:");
        keySizeLabel.getStyleClass().add("label-field");
        keySizeCombo = new ComboBox<>(FXCollections.observableArrayList(1024, 2048, 4096));
        keySizeCombo.setValue(2048);
        keySizeCombo.setPrefWidth(100);
        keySizeBox.getChildren().addAll(keySizeLabel, keySizeCombo);

        VBox pmtaVersionBox = new VBox(AppTheme.SPACING_XS);
        Label pmtaLabel = new Label("PowerMTA Version:");
        pmtaLabel.getStyleClass().add("label-field");
        pmtaVersionCombo = new ComboBox<>(FXCollections.observableArrayList(
                "5.x (Latest)", "4.5.x", "4.0.x", "3.x (Legacy)"));
        pmtaVersionCombo.setValue("4.5.x");
        pmtaVersionCombo.setPrefWidth(130);
        pmtaVersionBox.getChildren().addAll(pmtaLabel, pmtaVersionCombo);

        row1.getChildren().addAll(domainBox, selectorBox, keySizeBox, pmtaVersionBox);

        // Row 2: IP-based selectors
        HBox row2 = new HBox(AppTheme.SPACING_LG);
        row2.setAlignment(Pos.CENTER_LEFT);
        useIpBasedSelectorsCheckbox = new CheckBox("Use unique selector per IP (recommended for multiple IPs)");
        useIpBasedSelectorsCheckbox.getStyleClass().add("label-field");
        useIpBasedSelectorsCheckbox.setOnAction(e -> {
            selectorPrefixField.setDisable(!useIpBasedSelectorsCheckbox.isSelected());
            selectorField.setDisable(useIpBasedSelectorsCheckbox.isSelected());
        });

        VBox prefixBox = new VBox(AppTheme.SPACING_XS);
        Label prefixLabel = new Label("Selector Prefix:");
        prefixLabel.getStyleClass().add("label-field");
        selectorPrefixField = new TextField("dkim");
        selectorPrefixField.setPrefWidth(120);
        selectorPrefixField.setDisable(true);
        prefixBox.getChildren().addAll(prefixLabel, selectorPrefixField);

        row2.getChildren().addAll(useIpBasedSelectorsCheckbox, prefixBox);

        // Row 3: PowerMTA service options — toggle switches, not checkboxes.
        // The underlying CheckBox stays for compatibility but is rendered as
        // a modern toggle via asToggleRow().
        backupConfigCheckbox = new CheckBox("Backup existing config");
        backupConfigCheckbox.setSelected(true);
        restartPmtaCheckbox = new CheckBox("Restart PowerMTA after configuration");
        restartPmtaCheckbox.setSelected(true);

        Label optionsHeader = new Label("POWERMTA SERVICE");
        optionsHeader.setStyle("-fx-font-size: 10px; -fx-font-weight: 700; "
                + "-fx-text-fill: " + AppTheme.textTertiary() + "; "
                + "-fx-padding: 8 0 4 0;");

        HBox toggleBackup = asToggleRow("Back up existing config before writing", backupConfigCheckbox);
        HBox toggleRestart = asToggleRow("Restart PowerMTA after configuration", restartPmtaCheckbox);

        // asToggleRow() already hides the source CheckBox via setManaged(false),
        // but adding them again here resurrected them visibly. Drop the source
        // refs — the underlying state still lives in the CheckBox objects,
        // they just don't need to be in the layout.
        VBox row3 = new VBox(2, optionsHeader, toggleBackup, toggleRestart);

        // Row 4: Config path (label above)
        VBox row4 = new VBox(4);
        Label configPathLabel = new Label("Config Path");
        configPathLabel.getStyleClass().add("label-form-field");
        pmtaConfigPathField = new TextField();
        pmtaConfigPathField.setPromptText("/etc/pmta/config (default)");
        pmtaConfigPathField.setPrefWidth(250);
        row4.getChildren().addAll(configPathLabel, pmtaConfigPathField);

        // Row 5: DKIM Identity (label above)
        VBox row5 = new VBox(4);
        Label identityLabel = new Label("DKIM Identity");
        identityLabel.getStyleClass().add("label-form-field");
        dkimIdentityField = new TextField();
        dkimIdentityField.setPromptText("e.g., @mailupdates.org (optional)");
        dkimIdentityField.setPrefWidth(250);
        row5.getChildren().addAll(identityLabel, dkimIdentityField);

        section.getChildren().addAll(row1, row2, row3, row4, row5);
        return section;
    }

    private VBox buildDnsSection() {
        VBox section = new VBox(AppTheme.SPACING_SM);

        addToDnsCheckbox = new CheckBox("Automatically add DKIM DNS TXT records");
        addToDnsCheckbox.setOnAction(e -> {
            boolean enabled = addToDnsCheckbox.isSelected();
            dnsProviderCombo.setDisable(!enabled);
            dnsAccountCombo.setDisable(!enabled);
            dnsDomainCombo.setDisable(!enabled);
            if (!enabled) {
                domainField.setDisable(false);
            } else if (dnsDomainCombo.getValue() != null) {
                if (useCustomDomainCheckbox == null || !useCustomDomainCheckbox.isSelected()) {
                    domainField.setText(dnsDomainCombo.getValue());
                    domainField.setDisable(true);
                }
            }
        });

        FlowPane dnsRow = new FlowPane(AppTheme.SPACING_LG, AppTheme.SPACING_SM);
        dnsRow.setAlignment(Pos.CENTER_LEFT);

        VBox providerBox = new VBox(AppTheme.SPACING_XS);
        Label providerLabel = new Label("DNS Provider:");
        providerLabel.getStyleClass().add("label-field");
        dnsProviderCombo = new ComboBox<>(FXCollections.observableArrayList("Cloudflare", "DeSec", "GoDaddy", "Namecheap"));
        dnsProviderCombo.setPromptText("Select provider");
        dnsProviderCombo.setPrefWidth(150);
        dnsProviderCombo.setDisable(true);
        dnsProviderCombo.setOnAction(e -> onDnsProviderChanged());
        providerBox.getChildren().addAll(providerLabel, dnsProviderCombo);

        VBox accountBox = new VBox(AppTheme.SPACING_XS);
        Label accountLabel = new Label("Account:");
        accountLabel.getStyleClass().add("label-field");
        dnsAccountCombo = new ComboBox<>();
        dnsAccountCombo.setPromptText("Select account");
        dnsAccountCombo.setPrefWidth(200);
        dnsAccountCombo.setDisable(true);
        dnsAccountCombo.setOnAction(e -> onDnsAccountChanged());
        accountBox.getChildren().addAll(accountLabel, dnsAccountCombo);

        VBox domainSelectBox = new VBox(AppTheme.SPACING_XS);
        Label domainSelectLabel = new Label("Domain:");
        domainSelectLabel.getStyleClass().add("label-field");
        dnsDomainCombo = new ComboBox<>();
        dnsDomainCombo.setPromptText("Select domain");
        dnsDomainCombo.setPrefWidth(200);
        dnsDomainCombo.setDisable(true);
        dnsDomainCombo.setOnAction(e -> onDnsDomainSelected());
        domainSelectBox.getChildren().addAll(domainSelectLabel, dnsDomainCombo);

        dnsRow.getChildren().addAll(providerBox, accountBox, domainSelectBox);

        // Render as a modern toggle. asToggleRow() already hides the source
        // CheckBox via setManaged(false); we just don't re-add it here so it
        // doesn't show up as a duplicate next to the toggle.
        HBox dnsToggleRow = asToggleRow("Automatically add DKIM DNS TXT records",
                addToDnsCheckbox);
        section.getChildren().addAll(dnsToggleRow, dnsRow);
        return section;
    }

    // ========== SSH Resolution ==========

    private void updateSshResolutionStatus() {
        if (sshResolutionStatus == null) return;
        Vault vault = vaultService != null ? vaultService.getCurrentVault() : null;
        if (vault == null) {
            sshResolutionStatus.setText("No vault available. Use manual override.");
            sshResolutionStatus.setStyle("-fx-font-size: " + AppTheme.FONT_SM + "px; -fx-text-fill: " + AppTheme.DANGER + ";");
            return;
        }

        // Iterate the live `servers` list — the new picker keeps it in sync
        // with the per-row checkboxes via syncCheckedToSelection(). Previously
        // this read from serverListView.getSelectionModel(), which is unused
        // since the rewrite, so the count was always 0 and the dialog falsely
        // claimed "No SSH credentials found" even when profiles existed.
        int resolved = 0;
        int unresolved = 0;
        for (Server server : new ArrayList<>(servers)) {
            SshCredentialResolver.ResolvedCredentials creds =
                    SshCredentialResolver.resolve(vault, server);
            if (creds != null) resolved++;
            else unresolved++;
        }

        if (unresolved == 0 && resolved > 0) {
            sshResolutionStatus.setText("All " + resolved + " selected server(s) have SSH credentials auto-resolved.");
            sshResolutionStatus.setStyle("-fx-font-size: " + AppTheme.FONT_SM + "px; -fx-text-fill: " + AppTheme.SUCCESS + "; -fx-font-weight: bold;");
        } else if (unresolved > 0 && resolved > 0) {
            sshResolutionStatus.setText(resolved + " server(s) resolved, " + unresolved +
                    " need credentials. Set up via SSH Credentials Manager or use manual override.");
            sshResolutionStatus.setStyle("-fx-font-size: " + AppTheme.FONT_SM + "px; -fx-text-fill: " + AppTheme.WARNING + ";");
        } else if (resolved == 0) {
            sshResolutionStatus.setText("No SSH credentials found. Set up via SSH Credentials Manager or use manual override below.");
            sshResolutionStatus.setStyle("-fx-font-size: " + AppTheme.FONT_SM + "px; -fx-text-fill: " + AppTheme.DANGER + ";");
        }
    }

    private void showResolutionDetails() {
        Vault vault = vaultService != null ? vaultService.getCurrentVault() : null;
        if (vault == null) return;

        VBox content = new VBox(AppTheme.SPACING_SM);
        content.setPadding(new Insets(AppTheme.SPACING_MD));

        for (int i = 0; i < servers.size(); i++) {
            Server server = servers.get(i);
            SshCredentialResolver.ResolvedCredentials resolved =
                    SshCredentialResolver.resolve(vault, server);

            HBox row = new HBox(AppTheme.SPACING_MD);
            row.setAlignment(Pos.CENTER_LEFT);

            String provider = server.getProvider() != null ? " [" + server.getProvider().name() + "]" : "";
            Label serverLabel = new Label(server.getDisplayName() + provider);
            serverLabel.setStyle("-fx-font-weight: bold; -fx-font-size: " + AppTheme.FONT_SM + "px;");
            serverLabel.setMinWidth(150);

            Label ipLabel = new Label(server.getPrimaryPublicIp());
            ipLabel.setStyle("-fx-font-family: monospace; -fx-font-size: " + AppTheme.FONT_SM + "px;");
            ipLabel.setMinWidth(120);

            Label statusLabel;
            if (resolved != null) {
                Credentials.SshCredentials creds = resolved.getCredentials();
                statusLabel = new Label(creds.getUsername() + "@" +
                        (creds.getPort() > 0 ? creds.getPort() : 22) +
                        " via " + resolved.getSource().getDisplayName());
                statusLabel.setStyle("-fx-text-fill: " + AppTheme.SUCCESS + "; -fx-font-size: " + AppTheme.FONT_SM + "px;");
            } else {
                statusLabel = new Label("No credentials");
                statusLabel.setStyle("-fx-text-fill: " + AppTheme.DANGER + "; -fx-font-size: " + AppTheme.FONT_SM + "px;");
            }

            row.getChildren().addAll(serverLabel, ipLabel, statusLabel);
            content.getChildren().add(row);
        }

        ScrollPane scroll = new ScrollPane(content);
        scroll.setFitToWidth(true);
        scroll.setPrefHeight(300);
        scroll.getStyleClass().add("scroll-transparent");

        Alert details = new Alert(Alert.AlertType.INFORMATION);
        details.setTitle("SSH Credential Resolution");
        details.setHeaderText("Per-server SSH credential resolution status");
        details.getDialogPane().setContent(scroll);
        details.getDialogPane().setPrefWidth(650);
        details.initOwner(getDialogPane().getScene() != null ? getDialogPane().getScene().getWindow() : null);
        details.showAndWait();
    }

    // ========== SSH Credentials (manual override) ==========

    private void loadSshCredentials() {
        sshCredentialsCombo.getItems().clear();
        sshCredentialsCombo.getItems().add("-- Enter manually --");

        if (vaultService == null) return;
        Vault vault = vaultService.getCurrentVault();
        if (vault == null) return;

        // Add SSH profiles grouped by scope (Global > Provider > Custom)
        var globalProfiles = vault.getGlobalProfiles();
        if (!globalProfiles.isEmpty()) {
            sshCredentialsCombo.getItems().add("--- Global Profiles ---");
            for (var profile : globalProfiles) {
                if (profile.isConfigured()) {
                    sshCredentialsCombo.getItems().add("\u2731 " + profile.getName() + " (" + profile.getUsername() + ")");
                }
            }
        }

        // Provider profiles matching the first selected server's provider
        if (!servers.isEmpty() && servers.get(0).getProvider() != null) {
            var providerProfiles = vault.getProviderProfiles(servers.get(0).getProvider());
            if (!providerProfiles.isEmpty()) {
                sshCredentialsCombo.getItems().add("--- " + servers.get(0).getProvider().getDisplayName() + " Profiles ---");
                for (var profile : providerProfiles) {
                    if (profile.isConfigured()) {
                        sshCredentialsCombo.getItems().add("\u2731 " + profile.getName() + " (" + profile.getUsername() + ")");
                    }
                }
            }
        }

        var customProfiles = vault.getCustomProfiles();
        if (!customProfiles.isEmpty()) {
            sshCredentialsCombo.getItems().add("--- Custom Profiles ---");
            for (var profile : customProfiles) {
                if (profile.isConfigured()) {
                    sshCredentialsCombo.getItems().add("\u2731 " + profile.getName() + " (" + profile.getUsername() + ")");
                }
            }
        }

        // Add per-server saved credentials
        if (vault.getVisibleCredentials() != null) {
            boolean headerAdded = false;
            for (Credentials cred : vault.getVisibleCredentials()) {
                if (cred instanceof Credentials.SshCredentials sshCred) {
                    if (!headerAdded) {
                        sshCredentialsCombo.getItems().add("--- Per-Server Credentials ---");
                        headerAdded = true;
                    }
                    String label = cred.getLabel() != null ? cred.getLabel() : sshCred.getHost();
                    sshCredentialsCombo.getItems().add(label);
                }
            }
        }

        // Auto-fill default username
        if (!servers.isEmpty()) {
            Server firstServer = servers.get(0);
            if (firstServer.getProvider() != null &&
                    firstServer.getProvider().name().toLowerCase().contains("aws")) {
                sshUsernameField.setText("ec2-user");
            } else {
                sshUsernameField.setText("root");
            }
        }
    }

    private void onSshCredentialSelected() {
        String selected = sshCredentialsCombo.getValue();
        if (selected == null || selected.equals("-- Enter manually --") || selected.startsWith("---")) return;

        if (vaultService == null) return;
        Vault vault = vaultService.getCurrentVault();
        if (vault == null) return;

        // Check if it's a profile selection (marked with ✱)
        if (selected.startsWith("\u2731 ")) {
            String profileDisplay = selected.substring(2); // Remove "✱ "
            for (var profile : vault.getSshProfiles()) {
                String display = profile.getName() + " (" + profile.getUsername() + ")";
                if (display.equals(profileDisplay) && profile.isConfigured()) {
                    sshPortField.setText(String.valueOf(profile.getPort()));
                    sshUsernameField.setText(profile.getUsername());
                    if ("key".equals(profile.getAuthType())) {
                        keyAuthRadio.setSelected(true);
                        sshPrivateKeyArea.setText(profile.getPrivateKey() != null ? profile.getPrivateKey() : "");
                        sshPassphraseField.setText(profile.getPassphrase() != null ? profile.getPassphrase() : "");
                    } else {
                        passwordAuthRadio.setSelected(true);
                        sshPasswordField.setText(profile.getPassword() != null ? profile.getPassword() : "");
                    }
                    updateAuthFields();
                    return;
                }
            }
        }

        // Otherwise it's a per-server credential
        if (vault.getVisibleCredentials() != null) {
            for (Credentials cred : vault.getVisibleCredentials()) {
                if (cred instanceof Credentials.SshCredentials sshCred) {
                    String label = cred.getLabel() != null ? cred.getLabel() : sshCred.getHost();
                    if (label.equals(selected)) {
                        sshHostField.setText(sshCred.getHost());
                        sshPortField.setText(String.valueOf(sshCred.getPort()));
                        sshUsernameField.setText(sshCred.getUsername());
                        if ("key".equals(sshCred.getAuthType())) {
                            keyAuthRadio.setSelected(true);
                            sshPrivateKeyArea.setText(sshCred.getPrivateKey());
                            sshPassphraseField.setText(sshCred.getPassphrase());
                        } else {
                            passwordAuthRadio.setSelected(true);
                            sshPasswordField.setText(sshCred.getPassword());
                        }
                        updateAuthFields();
                        return;
                    }
                }
            }
        }
    }

    private void updateAuthFields() {
        boolean useKey = keyAuthRadio.isSelected();
        if (passwordAuthBox != null) {
            passwordAuthBox.setVisible(!useKey);
            passwordAuthBox.setManaged(!useKey);
        }
        if (keyAuthBox != null) {
            keyAuthBox.setVisible(useKey);
            keyAuthBox.setManaged(useKey);
        }
    }

    private Credentials.SshCredentials buildSshCredentials() {
        String portStr = sshPortField.getText().trim();
        String username = sshUsernameField.getText().trim();
        if (username.isEmpty()) return null;

        if (keyAuthRadio.isSelected()) {
            if (sshPrivateKeyArea.getText().trim().isEmpty()) return null;
        } else {
            if (sshPasswordField.getText().isEmpty()) return null;
        }

        int port = 22;
        try { port = Integer.parseInt(portStr); } catch (NumberFormatException ignored) {}

        Credentials.SshCredentials creds = new Credentials.SshCredentials();
        creds.setHost("");
        creds.setPort(port);
        creds.setUsername(username);

        if (keyAuthRadio.isSelected()) {
            creds.setAuthType("key");
            creds.setPrivateKey(sshPrivateKeyArea.getText());
            creds.setPassphrase(sshPassphraseField.getText());
        } else {
            creds.setAuthType("password");
            creds.setPassword(sshPasswordField.getText());
        }
        return creds;
    }

    private Credentials.SshCredentials createServerSshCredentials(Credentials.SshCredentials template, String serverIp) {
        Credentials.SshCredentials creds = new Credentials.SshCredentials();
        creds.setHost(serverIp);
        creds.setPort(template.getPort());
        creds.setUsername(template.getUsername());
        creds.setAuthType(template.getAuthType());
        creds.setPassword(template.getPassword());
        creds.setPrivateKey(template.getPrivateKey());
        creds.setPassphrase(template.getPassphrase());
        return creds;
    }

    /**
     * Resolve SSH credentials for a server.
     * Uses manual override if checked, otherwise auto-resolves via SshCredentialResolver.
     */
    private Credentials.SshCredentials resolveCredsForServer(Server server, Credentials.SshCredentials manualCreds) {
        if (overrideSshCheckbox.isSelected() && manualCreds != null) {
            return createServerSshCredentials(manualCreds, server.getPrimaryPublicIp());
        }

        Vault vault = vaultService != null ? vaultService.getCurrentVault() : null;
        if (vault != null) {
            SshCredentialResolver.ResolvedCredentials resolved =
                    SshCredentialResolver.resolve(vault, server);
            if (resolved != null) {
                Credentials.SshCredentials creds = resolved.getCredentials();
                creds.setHost(server.getPrimaryPublicIp());
                return creds;
            }
        }

        // Fallback to manual if available
        if (manualCreds != null) {
            return createServerSshCredentials(manualCreds, server.getPrimaryPublicIp());
        }
        return null;
    }

    // ========== DNS ==========

    private void onDnsProviderChanged() {
        String provider = dnsProviderCombo.getValue();
        if (provider == null) return;

        dnsAccountCombo.getItems().clear();
        dnsDomainCombo.getItems().clear();

        if (vaultService == null) return;
        Vault vault = vaultService.getCurrentVault();
        if (vault == null || vault.getVisibleCredentials() == null) return;

        for (Credentials cred : vault.getVisibleCredentials()) {
            boolean matches = switch (provider) {
                case "Cloudflare" -> cred instanceof Credentials.CloudflareCredentials;
                case "DeSec" -> cred instanceof Credentials.DesecCredentials;
                case "GoDaddy" -> cred instanceof Credentials.GodaddyCredentials;
                case "Namecheap" -> cred instanceof Credentials.NamecheapCredentials;
                default -> false;
            };
            if (matches && cred.getLabel() != null) {
                dnsAccountCombo.getItems().add(cred.getLabel());
            }
        }
    }

    private void onDnsAccountChanged() {
        String provider = dnsProviderCombo.getValue();
        String accountLabel = dnsAccountCombo.getValue();
        if (provider == null || accountLabel == null) return;

        dnsDomainCombo.getItems().clear();

        CompletableFuture.runAsync(() -> {
            try {
                List<String> domains = loadDomainsForAccount(provider, accountLabel);
                Platform.runLater(() -> {
                    dnsDomainCombo.getItems().addAll(domains);
                    if (!domains.isEmpty()) {
                        dnsDomainCombo.setValue(domains.get(0));
                        onDnsDomainSelected();
                    }
                });
            } catch (Exception e) {
                log.error("Error loading domains from {}", provider, e);
            }
        });
    }

    private void onDnsDomainSelected() {
        String selectedDomain = dnsDomainCombo.getValue();
        if (selectedDomain == null || selectedDomain.isEmpty()) return;
        if (useCustomDomainCheckbox == null || !useCustomDomainCheckbox.isSelected()) {
            domainField.setText(selectedDomain);
            domainField.setDisable(true);
        }
    }

    private List<String> loadDomainsForAccount(String provider, String accountLabel) throws Exception {
        List<String> domains = new ArrayList<>();
        if (vaultService == null) return domains;
        var vault = vaultService.getCurrentVault();
        if (vault == null || vault.getVisibleCredentials() == null) return domains;

        for (var cred : vault.getVisibleCredentials()) {
            if (!accountLabel.equals(cred.getLabel())) continue;
            switch (provider) {
                case "Cloudflare" -> {
                    if (cred instanceof Credentials.CloudflareCredentials cfCred) {
                        var cf = new CloudflareDnsService(cfCred.getApiToken(), null, null);
                        domains.addAll(cf.listDomains());
                    }
                }
                case "DeSec" -> {
                    if (cred instanceof Credentials.DesecCredentials desecCred) {
                        var desec = new DesecDnsService(desecCred.getApiToken(), null);
                        domains.addAll(desec.listDomains());
                    }
                }
                case "GoDaddy" -> {
                    if (cred instanceof Credentials.GodaddyCredentials gdCred) {
                        var gd = new GodaddyDnsService(gdCred.getApiKey(), gdCred.getApiSecret(), null);
                        domains.addAll(gd.listDomains());
                    }
                }
                case "Namecheap" -> {
                    if (cred instanceof Credentials.NamecheapCredentials ncCred) {
                        var nc = new NamecheapDnsService(ncCred.getApiUser(), ncCred.getApiKey(),
                                ncCred.getUsername(), ncCred.getClientIp(), null);
                        domains.addAll(nc.listDomains());
                    }
                }
            }
            break;
        }
        // Per-user DNS domain ACL — see DnsDomainAcl.
        return com.agency.mtacontrol.security.DnsDomainAcl.filter(domains);
    }

    private DnsProvider createDnsProvider() {
        String provider = dnsProviderCombo.getValue();
        String accountLabel = dnsAccountCombo.getValue();
        String domain = domainField.getText().trim();
        if (provider == null || accountLabel == null || domain.isEmpty()) return null;
        if (vaultService == null) return null;

        Vault vault = vaultService.getCurrentVault();
        if (vault == null || vault.getVisibleCredentials() == null) return null;

        for (Credentials cred : vault.getVisibleCredentials()) {
            String label = cred.getLabel();
            if (label == null || !label.equals(accountLabel)) continue;
            try {
                return switch (provider) {
                    case "Cloudflare" -> {
                        if (cred instanceof Credentials.CloudflareCredentials cf)
                            yield new CloudflareDnsService(cf);
                        yield null;
                    }
                    case "DeSec" -> {
                        if (cred instanceof Credentials.DesecCredentials desec)
                            yield new DesecDnsService(desec);
                        yield null;
                    }
                    case "GoDaddy" -> {
                        if (cred instanceof Credentials.GodaddyCredentials gd)
                            yield new GodaddyDnsService(gd, domain);
                        yield null;
                    }
                    case "Namecheap" -> {
                        if (cred instanceof Credentials.NamecheapCredentials nc)
                            yield new NamecheapDnsService(nc, domain);
                        yield null;
                    }
                    default -> null;
                };
            } catch (Exception e) {
                log.error("Failed to create DNS provider: {}", e.getMessage());
                return null;
            }
        }
        return null;
    }

    // ========== Advanced runner path (Phase-2 pilot) ==========

    /**
     * Validate the form (same rules as {@link #confirmAndApply()}), build a
     * {@link DkimConfigOperation.Input}, and hand off to the unified
     * {@link com.agency.mtacontrol.service.operation.view.OperationRunnerView}.
     * Closes this dialog once the runner opens — the runner owns execution UI.
     */
    private void launchInAdvancedRunner() {
        String domain = domainField.getText().trim();
        if (domain.isEmpty()) {
            showError("Please enter a signing domain.");
            return;
        }
        // Selection now lives in checkedServers (mirrored into servers by
        // syncCheckedToSelection). Trust the live list rather than re-deriving
        // from a selection-model that no longer drives the UI.
        List<Server> selectedServers = new ArrayList<>(servers);
        if (selectedServers.isEmpty()) {
            showError("Please select at least one server to configure DKIM on.");
            return;
        }

        Credentials.SshCredentials manualCreds = overrideSshCheckbox.isSelected() ? buildSshCredentials() : null;
        if (overrideSshCheckbox.isSelected() && manualCreds == null) {
            showError("Manual override is enabled but SSH credentials are incomplete.");
            return;
        }

        // Pre-flight confirmation: summarize what we're about to do so the
        // operator can catch typos before kicking off the runner. Most pro
        // apps gate the destructive moment behind a "review-and-confirm" step.
        StringBuilder summary = new StringBuilder();
        summary.append("Configure DKIM signing on ").append(selectedServers.size())
                .append(" server(s)?\n\n");
        summary.append("Domain:   ").append(domain).append('\n');
        summary.append("Selector: ").append(selectorField.getText().trim().isEmpty()
                ? "mail" : selectorField.getText().trim()).append('\n');
        summary.append("Key size: ").append(keySizeCombo.getValue()).append(" bits\n");
        summary.append("PowerMTA: ").append(pmtaVersionCombo.getValue() != null
                ? pmtaVersionCombo.getValue() : "?").append('\n');
        if (restartPmtaCheckbox.isSelected()) summary.append("• PowerMTA will be restarted on each target\n");
        if (backupConfigCheckbox.isSelected()) summary.append("• Existing config will be backed up first\n");
        boolean addingDns = addToDnsCheckbox.isSelected()
                && dnsProviderCombo.getValue() != null
                && dnsAccountCombo.getValue() != null;
        if (addingDns) summary.append("• DKIM TXT record will be added via ")
                .append(dnsProviderCombo.getValue()).append('\n');
        summary.append("\nTargets:\n");
        int shown = 0;
        for (Server s : selectedServers) {
            if (shown++ == 8) { summary.append("…and ").append(selectedServers.size() - 8)
                    .append(" more\n"); break; }
            summary.append("  • ").append(s.getDisplayName() != null ? s.getDisplayName() : "?")
                    .append(" (").append(s.getPrimaryPublicIp() != null
                            ? s.getPrimaryPublicIp() : "—").append(")\n");
        }
        if (!com.agency.mtacontrol.ui.components.DialogUtils.showConfirmation(
                "Confirm DKIM Configuration", "Ready to apply DKIM configuration", summary.toString())) {
            return;
        }

        // Build DkimConfig from the existing form state — same fields the
        // legacy applyConfiguration() reads.
        DkimService.DkimConfig config = new DkimService.DkimConfig();
        config.domain = domain;
        config.selector = selectorField.getText().trim();
        config.useIpBasedSelectors = useIpBasedSelectorsCheckbox.isSelected();
        config.selectorPrefix = selectorPrefixField.getText().trim();
        config.keySize = keySizeCombo.getValue();
        config.pmtaVersion = getPmtaVersionNumber();
        config.backupExisting = backupConfigCheckbox.isSelected();
        config.restartPmta = restartPmtaCheckbox.isSelected();
        config.pmtaConfigPath = pmtaConfigPathField.getText().trim().isEmpty()
                ? null : pmtaConfigPathField.getText().trim();
        config.dkimIdentity = dkimIdentityField.getText().trim().isEmpty()
                ? null : dkimIdentityField.getText().trim();

        boolean addToDns = addToDnsCheckbox.isSelected()
                && dnsProviderCombo.getValue() != null
                && dnsAccountCombo.getValue() != null;
        com.agency.mtacontrol.service.dns.DnsProvider provider = addToDns ? createDnsProvider() : null;

        com.agency.mtacontrol.service.operation.impl.DkimConfigOperation.Input input =
                new com.agency.mtacontrol.service.operation.impl.DkimConfigOperation.Input();
        input.servers = selectedServers;
        input.config = config;
        input.addToDns = addToDns;
        input.dnsProvider = provider;
        // Capture manualCreds by final copy so the resolver lambda sees the
        // right value even if the user edits the form after launching.
        final Credentials.SshCredentials capturedManual = manualCreds;
        input.credsResolver = server -> resolveCredsForServer(server, capturedManual);

        com.agency.mtacontrol.service.operation.impl.DkimConfigOperation op =
                new com.agency.mtacontrol.service.operation.impl.DkimConfigOperation();

        // Persist last-used values like confirmAndApply() does.
        prefs.put("dkim.domain", domain);
        prefs.put("dkim.selector", selectorField.getText().trim());

        javafx.scene.Node owner = getDialogPane();
        com.agency.mtacontrol.service.operation.view.OperationLaunchSupport.launchAndExecute(owner, op, input);
        javafx.application.Platform.runLater(this::close);
    }

    // ========== Confirmation & Execution ==========

    /**
     * Primary "Configure DKIM" button handler. The legacy in-dialog
     * {@code applyConfiguration()} orchestrator has been retired — all
     * execution now flows through {@link #launchInAdvancedRunner()} which
     * hands off to {@link com.agency.mtacontrol.service.operation.impl.DkimConfigOperation}.
     */
    private void confirmAndApply() {
        launchInAdvancedRunner();
    }


    private int getPmtaVersionNumber() {
        String version = pmtaVersionCombo.getValue();
        return switch (version) {
            case "5.x (Latest)" -> 5;
            case "4.5.x" -> 45;
            case "4.0.x" -> 40;
            case "3.x (Legacy)" -> 3;
            default -> 5;
        };
    }

    private void showError(String message) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.setTitle("Validation Error");
        alert.setHeaderText(null);
        alert.setContentText(message);
        alert.initOwner(getDialogPane().getScene() != null ? getDialogPane().getScene().getWindow() : null);
        alert.showAndWait();
    }

    /**
     * Result of DKIM configuration operation.
     */
    public static class DkimConfigResult {
        public boolean success;
        public int totalKeysGenerated;
        public int totalVmtasConfigured;
        public int dnsRecordsAdded;
        public List<DkimService.DkimResult> serverResults;
        public String dnsRecords;
        public List<String> errors = new ArrayList<>();

        public boolean isSuccess() {
            return success;
        }
    }
}
