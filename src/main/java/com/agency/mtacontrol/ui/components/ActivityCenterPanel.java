package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.service.OperationManager;
import com.agency.mtacontrol.service.ThresholdAlertService;
import com.agency.mtacontrol.service.UserPreferencesService;
import com.agency.mtacontrol.service.db.DatabaseService;
import com.agency.mtacontrol.service.db.OperationRepository;
import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.application.Platform;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.ListChangeListener;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * Unified Activity Center — the single dockable surface for everything that
 * happens in the app. Replaces the scattered collection of
 * {@code OperationCenterPanel} (bottom strip), {@code TaskTrayBar} (pill
 * rack in the breadcrumb) and ad-hoc alert toasts with one place users learn
 * once and know forever.
 *
 * <h2>Why one panel</h2>
 * The app had three places showing overlapping status: operations at the
 * bottom, minimized dialogs in the breadcrumb, threshold alerts as toasts.
 * This confused users because they had to look in three places to see what
 * was happening. Pattern 3 (Slack/Discord/Figma dock) folds them into one
 * tabbed surface with configurable docking.
 *
 * <h2>Three tabs</h2>
 * <ul>
 *   <li><b>Active</b> — everything currently in progress: live operations
 *       (wraps the existing {@link OperationCenterPanel} unchanged so all
 *       its rich per-row rendering carries over), plus a subsection listing
 *       minimized dialogs (from {@code TaskTrayService}) so users can
 *       restore them.</li>
 *   <li><b>History</b> — completed/failed operations from the last 7 days,
 *       loaded from the H2 operations table via {@link OperationRepository}.
 *       Read-only, double-click to open details.</li>
 *   <li><b>Alerts</b> — active threshold alerts from
 *       {@link ThresholdAlertService}. Click to acknowledge or resolve.</li>
 * </ul>
 *
 * <h2>Dock modes</h2>
 * The user can park this panel in one of four positions via a dropdown in
 * its header:
 * <ul>
 *   <li><b>Bottom</b> (default) — matches the legacy Operation Center layout.</li>
 *   <li><b>Right</b> — docks to the right edge for users with wide monitors
 *       who want permanent visibility without losing vertical table space.</li>
 *   <li><b>Floating</b> — pops out into a second Stage via the existing
 *       {@link com.agency.mtacontrol.ui.WindowManager} / DetachableView
 *       plumbing, perfect for multi-monitor setups.</li>
 *   <li><b>Hidden</b> — collapsed to a slim re-open button; no chrome at all.</li>
 * </ul>
 * The choice is persisted per-user via {@link UserPreferencesService}.
 *
 * <h2>Collapsed state</h2>
 * A Collapse button shrinks the panel to a slim header strip (no tab content).
 * Clicking it again expands. The state persists across restarts so users who
 * collapse it once don't see it pop open every launch.
 *
 * <h2>Integration with existing code</h2>
 * All legacy {@code OperationCenterPanel.expandPanel()} calls are kept
 * working by forwarding to {@link #showTab(String)} on the singleton instance.
 * No dialog code has to change — the operation bubbles up through the usual
 * {@link OperationManager} observable list and appears in the Active tab
 * automatically because OCP is literally embedded inside it.
 */
public class ActivityCenterPanel extends VBox {

    private static final Logger log = LoggerFactory.getLogger(ActivityCenterPanel.class);
    private static ActivityCenterPanel instance;

    public enum DockPosition { BOTTOM, RIGHT, FLOATING, HIDDEN }

    // ==================== Tabs ====================
    private final StackPane tabContentArea;
    private final ToggleButton activeTabBtn;
    private final ToggleButton historyTabBtn;
    private final ToggleButton alertsTabBtn;
    private final Label activeBadge;
    private final Label historyBadge;
    private final Label alertsBadge;

    // ==================== Tab contents ====================
    private final VBox activeTabContent;
    private final VBox minimizedDialogsSection;
    private final OperationCenterPanel operationCenterPanel;
    private final TableView<OperationRepository.OperationRecord> historyTable;
    private final TableView<ThresholdAlertService.Alert> alertsTable;

    // ==================== Header controls ====================
    private final Label titleLabel;
    private final MenuButton dockMenu;
    private final ToggleButton collapseBtn;
    private final Button hideBtn;

    // ==================== State ====================
    private DockPosition currentDock = DockPosition.BOTTOM;
    private boolean collapsed = false;
    private String currentTab = "active";
    /** Listeners fired when the dock position changes — MainController binds the root layout. */
    private final java.util.List<Runnable> dockListeners = new java.util.concurrent.CopyOnWriteArrayList<>();

    public ActivityCenterPanel() {
        super(0);
        instance = this;
        setFillWidth(true);
        getStyleClass().add("activity-center-panel");
        // Keep the panel visible even when all tabs are empty. Without this,
        // the minimum height collapses to ~40px and the tab content becomes
        // unreadable on dashboards with no active operations.
        setMinHeight(220);
        setPrefHeight(260);

        // Load persisted preferences
        UserPreferencesService prefs = UserPreferencesService.getInstance();
        if (prefs != null) {
            currentDock = parseDock(prefs.getActivityCenterDock());
            collapsed = prefs.isActivityCenterCollapsed();
            currentTab = prefs.getActivityCenterActiveTab();
        }

        // ========== Header (always visible, even when collapsed) ==========
        HBox header = new HBox(AppTheme.SPACING_SM);
        header.setAlignment(Pos.CENTER_LEFT);
        header.setPadding(new Insets(8, 14, 8, 14));
        header.getStyleClass().add("activity-center-header");
        header.setStyle("-fx-background-color: linear-gradient(to right, #F8FAFC, #FFFFFF); "
                + "-fx-border-color: #E2E8F0; -fx-border-width: 1 0 1 0;");

        FontIcon headerIcon = new FontIcon(FontAwesomeSolid.BOLT);
        headerIcon.setIconSize(14);
        headerIcon.setIconColor(Color.web(AppTheme.PRIMARY));

        titleLabel = new Label("Activity Center");
        titleLabel.setStyle("-fx-font-weight: 700; -fx-font-size: 13px;");

        // Tab selector buttons (pill-style toggles in a ToggleGroup so
        // clicking a selected tab doesn't deselect it — a single tab is
        // always active).
        activeTabBtn = buildTabButton("Active", FontAwesomeSolid.BOLT);
        historyTabBtn = buildTabButton("History", FontAwesomeSolid.HISTORY);
        alertsTabBtn = buildTabButton("Alerts", FontAwesomeSolid.BELL);

        javafx.scene.control.ToggleGroup tabGroup = new javafx.scene.control.ToggleGroup();
        activeTabBtn.setToggleGroup(tabGroup);
        historyTabBtn.setToggleGroup(tabGroup);
        alertsTabBtn.setToggleGroup(tabGroup);
        // Guard against deselection: if user clicks the currently-selected
        // tab, JavaFX would normally unselect it — we re-select so at least
        // one tab is always active.
        tabGroup.selectedToggleProperty().addListener((obs, oldT, newT) -> {
            if (newT == null && oldT != null) {
                oldT.setSelected(true);
            }
        });

        activeBadge = buildBadge(AppTheme.PRIMARY);
        historyBadge = buildBadge(AppTheme.NEUTRAL);
        alertsBadge = buildBadge(AppTheme.DANGER);

        StackPane activeWrap = wrapTabWithBadge(activeTabBtn, activeBadge);
        StackPane historyWrap = wrapTabWithBadge(historyTabBtn, historyBadge);
        StackPane alertsWrap = wrapTabWithBadge(alertsTabBtn, alertsBadge);

        activeTabBtn.setOnAction(e -> showTab("active"));
        historyTabBtn.setOnAction(e -> showTab("history"));
        alertsTabBtn.setOnAction(e -> showTab("alerts"));

        HBox tabRow = new HBox(AppTheme.SPACING_XS, activeWrap, historyWrap, alertsWrap);
        tabRow.setAlignment(Pos.CENTER_LEFT);

        Region headerSpacer = new Region();
        HBox.setHgrow(headerSpacer, Priority.ALWAYS);

        // Dock position dropdown
        dockMenu = new MenuButton();
        FontIcon dockIcon = new FontIcon(FontAwesomeSolid.THUMBTACK);
        dockIcon.setIconSize(11);
        dockMenu.setGraphic(dockIcon);
        dockMenu.setText("Dock");
        dockMenu.getStyleClass().addAll("button", "button-ghost");
        dockMenu.setTooltip(new Tooltip("Dock position"));
        addDockMenuItem("Bottom", FontAwesomeSolid.ARROW_DOWN, DockPosition.BOTTOM);
        addDockMenuItem("Right", FontAwesomeSolid.ARROW_RIGHT, DockPosition.RIGHT);
        addDockMenuItem("Floating", FontAwesomeSolid.WINDOW_RESTORE, DockPosition.FLOATING);

        // Collapse toggle
        collapseBtn = new ToggleButton();
        FontIcon collapseIcon = new FontIcon(FontAwesomeSolid.CHEVRON_DOWN);
        collapseIcon.setIconSize(11);
        collapseBtn.setGraphic(collapseIcon);
        collapseBtn.getStyleClass().addAll("button", "button-ghost");
        collapseBtn.setTooltip(new Tooltip("Collapse / expand"));
        collapseBtn.setSelected(collapsed);
        collapseBtn.setOnAction(e -> setCollapsed(!collapsed));

        // Hide (× button) — parks the panel in HIDDEN dock mode
        hideBtn = new Button();
        FontIcon hideIcon = new FontIcon(FontAwesomeSolid.TIMES);
        hideIcon.setIconSize(11);
        hideBtn.setGraphic(hideIcon);
        hideBtn.getStyleClass().addAll("button", "button-ghost");
        hideBtn.setTooltip(new Tooltip("Hide the Activity Center"));
        hideBtn.setOnAction(e -> setDockPosition(DockPosition.HIDDEN));

        header.getChildren().addAll(
                headerIcon, titleLabel,
                new javafx.scene.control.Separator(javafx.geometry.Orientation.VERTICAL),
                tabRow,
                headerSpacer,
                dockMenu, collapseBtn, hideBtn
        );

        // ========== Tab content container ==========
        tabContentArea = new StackPane();
        tabContentArea.setPadding(new Insets(0));
        tabContentArea.setMinHeight(0);
        VBox.setVgrow(tabContentArea, Priority.ALWAYS);

        // --- Active tab: minimized-dialogs section + embedded OperationCenterPanel ---
        minimizedDialogsSection = buildMinimizedDialogsSection();
        operationCenterPanel = new OperationCenterPanel();
        // Hide OCP's own header/toolbar so only the outer ActivityCenter
        // header is shown. Fixes the "double header" visual bug where both
        // "Activity Center" and "Operation Center" labels appeared stacked.
        operationCenterPanel.setEmbedded(true);
        VBox.setVgrow(operationCenterPanel, Priority.ALWAYS);
        activeTabContent = new VBox(0, minimizedDialogsSection, operationCenterPanel);
        activeTabContent.setMinHeight(200);  // don't collapse to nothing when empty
        VBox.setVgrow(activeTabContent, Priority.ALWAYS);

        // --- History tab ---
        historyTable = buildHistoryTable();

        // --- Alerts tab ---
        alertsTable = buildAlertsTable();

        // Initial tab selection
        showTab(currentTab);

        // Badge wire-up — update counts as the underlying models change.
        wireActiveBadge();
        wireAlertsBadge();

        // Apply initial collapsed state
        applyCollapsedState();

        getChildren().addAll(header, tabContentArea);
    }

    public static ActivityCenterPanel getInstance() {
        return instance;
    }

    // ==================== Tab header helpers ====================

    private ToggleButton buildTabButton(String text, FontAwesomeSolid icon) {
        ToggleButton btn = new ToggleButton(text);
        FontIcon i = new FontIcon(icon);
        i.setIconSize(11);
        btn.setGraphic(i);
        btn.getStyleClass().addAll("button", "button-ghost", "activity-tab-btn");
        btn.setFocusTraversable(false);
        return btn;
    }

    private Label buildBadge(String colorHex) {
        Label badge = new Label();
        badge.setStyle("-fx-background-color: " + colorHex + "; -fx-text-fill: white; "
                + "-fx-font-size: 9px; -fx-font-weight: 700; -fx-padding: 1 5; "
                + "-fx-background-radius: 8;");
        badge.setVisible(false);
        badge.setManaged(false);
        return badge;
    }

    private StackPane wrapTabWithBadge(ToggleButton btn, Label badge) {
        StackPane wrap = new StackPane(btn, badge);
        StackPane.setAlignment(badge, Pos.TOP_RIGHT);
        StackPane.setMargin(badge, new Insets(-2, -4, 0, 0));
        wrap.setPickOnBounds(false);
        return wrap;
    }

    private void addDockMenuItem(String label, FontAwesomeSolid icon, DockPosition pos) {
        MenuItem item = new MenuItem(label);
        FontIcon i = new FontIcon(icon);
        i.setIconSize(10);
        item.setGraphic(i);
        item.setOnAction(e -> setDockPosition(pos));
        dockMenu.getItems().add(item);
    }

    // ==================== Tab switching ====================

    public void showTab(String tab) {
        currentTab = tab != null ? tab : "active";
        tabContentArea.getChildren().clear();
        switch (currentTab) {
            case "history" -> {
                refreshHistory();
                tabContentArea.getChildren().add(historyTable);
                historyTabBtn.setSelected(true);
                activeTabBtn.setSelected(false);
                alertsTabBtn.setSelected(false);
            }
            case "alerts" -> {
                tabContentArea.getChildren().add(alertsTable);
                alertsTabBtn.setSelected(true);
                activeTabBtn.setSelected(false);
                historyTabBtn.setSelected(false);
            }
            default -> {
                currentTab = "active";
                tabContentArea.getChildren().add(activeTabContent);
                activeTabBtn.setSelected(true);
                historyTabBtn.setSelected(false);
                alertsTabBtn.setSelected(false);
            }
        }
        UserPreferencesService prefs = UserPreferencesService.getInstance();
        if (prefs != null) prefs.setActivityCenterActiveTab(currentTab);

        // If collapsed, expand when a tab is clicked so content is visible.
        if (collapsed) setCollapsed(false);
    }

    // ==================== Minimized dialogs section (Active tab) ====================

    private VBox buildMinimizedDialogsSection() {
        VBox section = new VBox(AppTheme.SPACING_XS);
        section.setPadding(new Insets(AppTheme.SPACING_SM, AppTheme.SPACING_MD, 0, AppTheme.SPACING_MD));
        section.setVisible(false);
        section.setManaged(false);

        Label header = new Label("Minimized");
        header.setStyle("-fx-font-size: 10px; -fx-font-weight: 700; -fx-text-fill: #94A3B8; "
                + "-fx-letter-spacing: 0.5;");

        VBox rows = new VBox(4);

        section.getChildren().addAll(header, rows);

        // Listen to TaskTrayService for minimized-dialog changes.
        com.agency.mtacontrol.service.TaskTrayService tray =
                com.agency.mtacontrol.service.TaskTrayService.getInstance();
        Runnable rebuild = () -> Platform.runLater(() -> {
            rows.getChildren().clear();
            int count = 0;
            for (com.agency.mtacontrol.service.TaskTrayService.TaskTrayItem item : tray.getItems()) {
                if (item.source != com.agency.mtacontrol.service.TaskTrayService.Source.DIALOG) continue;
                rows.getChildren().add(buildMinimizedRow(item, tray));
                count++;
            }
            section.setVisible(count > 0);
            section.setManaged(count > 0);
        });
        rebuild.run();
        tray.getItems().addListener(
                (ListChangeListener<com.agency.mtacontrol.service.TaskTrayService.TaskTrayItem>) c -> rebuild.run());

        return section;
    }

    private HBox buildMinimizedRow(com.agency.mtacontrol.service.TaskTrayService.TaskTrayItem item,
                                    com.agency.mtacontrol.service.TaskTrayService tray) {
        HBox row = new HBox(AppTheme.SPACING_SM);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(6, 10, 6, 10));
        String color = item.categoryColor != null ? item.categoryColor : AppTheme.PRIMARY;
        row.setStyle("-fx-background-color: derive(" + color + ", 90%); "
                + "-fx-background-radius: 6; "
                + "-fx-border-color: " + color + "; -fx-border-radius: 6; "
                + "-fx-border-width: 0 0 0 3;");

        FontIcon icon = new FontIcon(item.icon != null ? item.icon : FontAwesomeSolid.WINDOW_MINIMIZE);
        icon.setIconSize(12);
        icon.setIconColor(Color.web(color));

        Label title = new Label();
        title.textProperty().bind(item.title);
        title.setStyle("-fx-font-size: 12px; -fx-font-weight: 600;");
        HBox.setHgrow(title, Priority.ALWAYS);
        title.setMaxWidth(Double.MAX_VALUE);

        Button restoreBtn = new Button("Restore");
        restoreBtn.getStyleClass().addAll("button", "button-ghost");
        restoreBtn.setOnAction(e -> {
            if (item.onRestore != null) item.onRestore.run();
            tray.getItems().remove(item);
        });

        Button closeBtn = new Button();
        FontIcon closeIcon = new FontIcon(FontAwesomeSolid.TIMES);
        closeIcon.setIconSize(10);
        closeBtn.setGraphic(closeIcon);
        closeBtn.getStyleClass().addAll("button", "button-ghost");
        closeBtn.setOnAction(e -> {
            if (item.onClose != null) item.onClose.run();
            tray.getItems().remove(item);
        });

        row.getChildren().addAll(icon, title, restoreBtn, closeBtn);
        return row;
    }

    // ==================== History tab ====================

    private static final DateTimeFormatter HIST_FMT = DateTimeFormatter.ofPattern("MMM d HH:mm:ss");

    private TableView<OperationRepository.OperationRecord> buildHistoryTable() {
        TableView<OperationRepository.OperationRecord> t = new TableView<>();
        t.setPlaceholder(new Label("No completed operations in history."));
        t.setFixedCellSize(26);

        TableColumn<OperationRepository.OperationRecord, String> when = new TableColumn<>("When");
        when.setCellValueFactory(cd -> new SimpleStringProperty(
                cd.getValue().startTime != null ? cd.getValue().startTime.format(HIST_FMT) : ""));
        when.setPrefWidth(130);

        TableColumn<OperationRepository.OperationRecord, String> name = new TableColumn<>("Operation");
        name.setCellValueFactory(cd -> new SimpleStringProperty(
                cd.getValue().name != null ? cd.getValue().name : ""));
        name.setPrefWidth(280);

        TableColumn<OperationRepository.OperationRecord, String> type = new TableColumn<>("Type");
        type.setCellValueFactory(cd -> new SimpleStringProperty(
                cd.getValue().type != null ? cd.getValue().type : ""));
        type.setPrefWidth(120);

        TableColumn<OperationRepository.OperationRecord, OperationRepository.OperationRecord> status = new TableColumn<>("Status");
        status.setCellValueFactory(cd -> new javafx.beans.property.SimpleObjectProperty<>(cd.getValue()));
        status.setPrefWidth(110);
        status.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(OperationRepository.OperationRecord item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null || item.status == null) {
                    setGraphic(null);
                    return;
                }
                Label pill = new Label(item.status);
                String bg = switch (item.status) {
                    case "COMPLETED" -> "#DCFCE7";
                    case "FAILED" -> "#FEE2E2";
                    case "CANCELLED", "STOPPED" -> "#F1F5F9";
                    case "RUNNING" -> "#DBEAFE";
                    case "INTERRUPTED" -> "#FEF3C7";
                    default -> "#F1F5F9";
                };
                String fg = switch (item.status) {
                    case "COMPLETED" -> "#15803D";
                    case "FAILED" -> "#B91C1C";
                    case "RUNNING" -> "#1D4ED8";
                    case "INTERRUPTED" -> "#B45309";
                    default -> "#42526E";
                };
                pill.setStyle("-fx-background-color: " + bg + "; -fx-text-fill: " + fg + "; "
                        + "-fx-padding: 2 8; -fx-background-radius: 10; -fx-font-size: 10px; "
                        + "-fx-font-weight: 700;");
                setGraphic(pill);
            }
        });

        TableColumn<OperationRepository.OperationRecord, String> items = new TableColumn<>("Items");
        items.setCellValueFactory(cd -> new SimpleStringProperty(
                cd.getValue().itemCount > 0
                        ? (cd.getValue().successCount + "/" + cd.getValue().itemCount)
                        : ""));
        items.setPrefWidth(70);

        TableColumn<OperationRepository.OperationRecord, String> msg = new TableColumn<>("Message");
        msg.setCellValueFactory(cd -> new SimpleStringProperty(
                cd.getValue().message != null ? cd.getValue().message : ""));
        msg.setPrefWidth(320);

        t.getColumns().add(when);
        t.getColumns().add(name);
        t.getColumns().add(type);
        t.getColumns().add(status);
        t.getColumns().add(items);
        t.getColumns().add(msg);

        // Double-click → open operation details. OperationManager doesn't
        // expose findById, so we scan the observable list for a live match
        // (running ops visible in the Active tab). For terminal ops that are
        // only in H2 we just toast the message — a richer historical details
        // dialog can come later if users ask.
        t.setRowFactory(tv -> {
            javafx.scene.control.TableRow<OperationRepository.OperationRecord> row = new javafx.scene.control.TableRow<>();
            row.setOnMouseClicked(ev -> {
                if (ev.getClickCount() == 2 && !row.isEmpty()) {
                    OperationRepository.OperationRecord rec = row.getItem();
                    if (rec == null || rec.id == null) return;
                    OperationManager.Operation live = OperationManager.getInstance().getOperations().stream()
                            .filter(op -> rec.id.equals(op.getId()))
                            .findFirst().orElse(null);
                    if (live != null) {
                        OperationDetailsView.showErrors(live);
                    } else {
                        ToastNotification.info(rec.name + ": " + (rec.message != null ? rec.message : rec.status));
                    }
                }
            });
            return row;
        });

        return t;
    }

    private void refreshHistory() {
        try {
            DatabaseService db = DatabaseService.getInstance();
            if (db == null || !db.isInitialized()) return;
            List<OperationRepository.OperationRecord> recent = db.operations().findRecent(100);
            historyTable.getItems().setAll(recent);
            updateHistoryBadge(recent.size());
        } catch (Exception e) {
            log.debug("History refresh failed: {}", e.getMessage());
        }
    }

    // ==================== Alerts tab ====================

    private TableView<ThresholdAlertService.Alert> buildAlertsTable() {
        TableView<ThresholdAlertService.Alert> t = new TableView<>(
                ThresholdAlertService.getInstance().getActiveAlerts());
        t.setPlaceholder(new Label("No active alerts."));
        t.setFixedCellSize(26);

        TableColumn<ThresholdAlertService.Alert, String> time = new TableColumn<>("Triggered");
        time.setCellValueFactory(cd -> new SimpleStringProperty(cd.getValue().getTriggeredAtFormatted()));
        time.setPrefWidth(100);

        TableColumn<ThresholdAlertService.Alert, String> sev = new TableColumn<>("Severity");
        sev.setCellValueFactory(cd -> new SimpleStringProperty(
                cd.getValue().getSeverity() != null ? cd.getValue().getSeverity().getDisplayName() : ""));
        sev.setPrefWidth(90);

        TableColumn<ThresholdAlertService.Alert, String> rule = new TableColumn<>("Rule");
        rule.setCellValueFactory(cd -> new SimpleStringProperty(
                cd.getValue().getConfig() != null ? cd.getValue().getConfig().getName() : ""));
        rule.setPrefWidth(180);

        TableColumn<ThresholdAlertService.Alert, String> server = new TableColumn<>("Server");
        server.setCellValueFactory(cd -> new SimpleStringProperty(cd.getValue().getServerName()));
        server.setPrefWidth(160);

        TableColumn<ThresholdAlertService.Alert, String> value = new TableColumn<>("Value");
        value.setCellValueFactory(cd -> new SimpleStringProperty(cd.getValue().getFormattedValue()));
        value.setPrefWidth(90);

        TableColumn<ThresholdAlertService.Alert, ThresholdAlertService.Alert> actions = new TableColumn<>("");
        actions.setCellValueFactory(cd -> new javafx.beans.property.SimpleObjectProperty<>(cd.getValue()));
        actions.setPrefWidth(180);
        actions.setCellFactory(col -> new TableCell<>() {
            private final Button ackBtn = new Button("Ack");
            private final Button resolveBtn = new Button("Resolve");
            private final HBox box = new HBox(4, ackBtn, resolveBtn);

            {
                ackBtn.getStyleClass().addAll("button", "button-ghost");
                resolveBtn.getStyleClass().addAll("button", "button-ghost");
                ackBtn.setOnAction(ev -> {
                    ThresholdAlertService.Alert a = getItem();
                    if (a != null) ThresholdAlertService.getInstance().acknowledgeAlert(a, null);
                });
                resolveBtn.setOnAction(ev -> {
                    ThresholdAlertService.Alert a = getItem();
                    if (a != null) ThresholdAlertService.getInstance().manuallyResolve(a, null);
                });
            }

            @Override
            protected void updateItem(ThresholdAlertService.Alert item, boolean empty) {
                super.updateItem(item, empty);
                setGraphic(empty || item == null ? null : box);
            }
        });

        t.getColumns().add(time);
        t.getColumns().add(sev);
        t.getColumns().add(rule);
        t.getColumns().add(server);
        t.getColumns().add(value);
        t.getColumns().add(actions);
        return t;
    }

    // ==================== Badges ====================

    private void wireActiveBadge() {
        Runnable refresh = () -> {
            long running = OperationManager.getInstance().getRunningCount();
            long minimized = com.agency.mtacontrol.service.TaskTrayService.getInstance().getItems().stream()
                    .filter(i -> i.source == com.agency.mtacontrol.service.TaskTrayService.Source.DIALOG)
                    .count();
            long total = running + minimized;
            updateBadge(activeBadge, total, AppTheme.PRIMARY);
        };
        OperationManager.getInstance().getOperations().addListener(
                (ListChangeListener<OperationManager.Operation>) c -> Platform.runLater(refresh));
        com.agency.mtacontrol.service.TaskTrayService.getInstance().getItems().addListener(
                (ListChangeListener<com.agency.mtacontrol.service.TaskTrayService.TaskTrayItem>) c -> Platform.runLater(refresh));
        refresh.run();
    }

    private void wireAlertsBadge() {
        Runnable refresh = () -> updateBadge(alertsBadge,
                ThresholdAlertService.getInstance().getActiveAlertCount(), AppTheme.DANGER);
        ThresholdAlertService.getInstance().getActiveAlerts().addListener(
                (ListChangeListener<ThresholdAlertService.Alert>) c -> Platform.runLater(refresh));
        refresh.run();
    }

    private void updateHistoryBadge(int count) {
        updateBadge(historyBadge, count, AppTheme.NEUTRAL);
    }

    private void updateBadge(Label badge, long count, String color) {
        if (count <= 0) {
            badge.setVisible(false);
            badge.setManaged(false);
            return;
        }
        badge.setText(count > 99 ? "99+" : String.valueOf(count));
        badge.setStyle("-fx-background-color: " + color + "; -fx-text-fill: white; "
                + "-fx-font-size: 9px; -fx-font-weight: 700; -fx-padding: 1 5; "
                + "-fx-background-radius: 8;");
        badge.setVisible(true);
        badge.setManaged(true);
    }

    // ==================== Collapse ====================

    public void setCollapsed(boolean c) {
        if (this.collapsed == c) return;
        this.collapsed = c;
        applyCollapsedState();
        UserPreferencesService prefs = UserPreferencesService.getInstance();
        if (prefs != null) prefs.setActivityCenterCollapsed(c);
    }

    private void applyCollapsedState() {
        tabContentArea.setVisible(!collapsed);
        tabContentArea.setManaged(!collapsed);
        if (collapseBtn != null) collapseBtn.setSelected(collapsed);
    }

    // ==================== Dock position ====================

    public DockPosition getDockPosition() {
        return currentDock;
    }

    public void setDockPosition(DockPosition pos) {
        if (pos == null || pos == currentDock) return;
        currentDock = pos;
        UserPreferencesService prefs = UserPreferencesService.getInstance();
        if (prefs != null) prefs.setActivityCenterDock(pos.name());
        dockListeners.forEach(Runnable::run);
    }

    public void addDockListener(Runnable listener) {
        if (listener != null) dockListeners.add(listener);
    }

    private static DockPosition parseDock(String s) {
        if (s == null) return DockPosition.BOTTOM;
        try {
            return DockPosition.valueOf(s);
        } catch (Exception e) {
            return DockPosition.BOTTOM;
        }
    }

    // ==================== Static helpers for legacy callers ====================

    /**
     * Compatibility shim: legacy code calls
     * {@code OperationCenterPanel.expandPanel()} from many places. We forward
     * that to the new panel's Active tab and also expand if collapsed.
     */
    public static void show(String tab) {
        if (instance == null) return;
        Platform.runLater(() -> {
            if (instance.collapsed) instance.setCollapsed(false);
            instance.showTab(tab);
        });
    }
}
