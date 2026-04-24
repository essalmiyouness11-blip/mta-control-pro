package com.agency.mtacontrol.ui.components.diagnostics;

import com.agency.mtacontrol.security.AuditLogger;
import com.agency.mtacontrol.security.SessionHeartbeatService;
import com.agency.mtacontrol.security.SessionRegistry;
import com.agency.mtacontrol.service.OperationManager;
import com.agency.mtacontrol.ui.components.ToastNotification;
import com.agency.mtacontrol.ui.theme.AppTheme;
import com.agency.mtacontrol.ui.theme.StyleUtils;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.collections.ListChangeListener;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.chart.BarChart;
import javafx.scene.chart.CategoryAxis;
import javafx.scene.chart.NumberAxis;
import javafx.scene.chart.XYChart;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.collections.transformation.SortedList;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.beans.property.SimpleStringProperty;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Full-screen admin-only "Team Activity" dashboard — the single page admins
 * open to answer "what is my team doing right now and recently?"
 *
 * <p>Three panels:
 * <ul>
 *   <li><b>Live Operations</b> (left) — bound to {@link OperationManager#getOperations()},
 *       filtered to RUNNING. Auto-updates via FX observable list.</li>
 *   <li><b>Team Activity Feed</b> (center) — unified scrollable timeline of every
 *       audit entry across all users, auto-refreshes every 15s.</li>
 *   <li><b>Productivity Overview</b> (right) — session-count stat cards + 14-day
 *       actions-per-day bar chart + top-5 most-active users.</li>
 * </ul>
 *
 * <p>Designed to be embedded in the main content pane by
 * {@code MainController.showTeamActivity()} — not a separate window.
 */
public class TeamActivityDashboard extends BorderPane {

    private static final DateTimeFormatter TIME_FMT =
            DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault());
    private static final DateTimeFormatter DATE_FMT =
            DateTimeFormatter.ofPattern("MM-dd");

    private final OperationManager operationManager;
    private final SessionRegistry sessionRegistry;

    private final VBox liveOpsContainer;
    private final VBox feedContainer;
    private final VBox productivityContainer;
    private final Label refreshedAtLabel;
    private Label witnessLabel;

    private final javafx.animation.Timeline refresher;

    /** Cached bar chart — reused across refreshes to avoid re-layouting. */
    private BarChart<String, Number> cachedBarChart;
    private XYChart.Series<String, Number> cachedChartSeries;

    /** Sortable/filterable team feed — state created lazily in renderFeed. */
    private final ObservableList<AuditLogger.AuditEntry> feedData = FXCollections.observableArrayList();
    private FilteredList<AuditLogger.AuditEntry> filteredFeed;
    private TableView<AuditLogger.AuditEntry> feedTable;
    private TextField feedSearch;
    private ComboBox<String> feedUserFilter;
    private ComboBox<String> feedActionFilter;
    private Label feedSummaryLabel;

    public TeamActivityDashboard(OperationManager operationManager, Path vaultDirectory) {
        this.operationManager = operationManager;
        this.sessionRegistry = new SessionRegistry(vaultDirectory);

        setPadding(new Insets(14));
        setStyle("-fx-background-color: " + AppTheme.BG_PRIMARY + ";");

        // ── Header ──
        setTop(buildHeader());

        // ── Main area: 3 panels ──
        liveOpsContainer = panelBox();
        feedContainer = panelBox();
        productivityContainer = panelBox();

        HBox main = new HBox(AppTheme.SPACING_MD);
        main.setPadding(new Insets(8, 0, 0, 0));

        // Online Now lives above Live Operations — compact widget with its
        // own poller, visible at a glance without opening anything.
        OnlineNowWidget onlineNow = new OnlineNowWidget();
        VBox onlineNowPanel = wrapPanel("Online Now", FontAwesomeSolid.USER_CHECK,
                AppTheme.SUCCESS, onlineNow, 280);

        VBox liveOpsPanel = wrapPanel("Live Operations", FontAwesomeSolid.PLAY_CIRCLE,
                AppTheme.PRIMARY, liveOpsContainer, 280);

        VBox leftCol = new VBox(AppTheme.SPACING_MD, onlineNowPanel, liveOpsPanel);
        leftCol.setPrefWidth(280);
        VBox centerCol = wrapPanel("Team Activity Feed", FontAwesomeSolid.STREAM,
                AppTheme.INFO, feedContainer, 0);
        HBox.setHgrow(centerCol, Priority.ALWAYS);
        VBox rightCol = wrapPanel("Productivity Overview", FontAwesomeSolid.CHART_BAR,
                AppTheme.SUCCESS, productivityContainer, 320);

        main.getChildren().addAll(leftCol, centerCol, rightCol);
        setCenter(main);

        // ── Footer ──
        refreshedAtLabel = new Label();
        refreshedAtLabel.setStyle("-fx-font-size: 10px; -fx-text-fill: " + AppTheme.TEXT_TERTIARY + ";");
        witnessLabel = new Label();
        witnessLabel.setStyle("-fx-font-size: 10px; -fx-text-fill: " + AppTheme.TEXT_TERTIARY + ";");
        updateWitnessLabel(witnessLabel);

        Region footerSpacer = new Region();
        HBox.setHgrow(footerSpacer, Priority.ALWAYS);
        HBox footer = new HBox(AppTheme.SPACING_SM, refreshedAtLabel, footerSpacer, witnessLabel);
        footer.setPadding(new Insets(6, 0, 0, 0));
        setBottom(footer);

        // ── Live binding for Live Operations ──
        if (operationManager != null) {
            // Initial render + listen for changes
            operationManager.getOperations().addListener(
                    (ListChangeListener<OperationManager.Operation>) c -> Platform.runLater(this::renderLiveOps));
        }

        // ── Auto-refresh timer for feed + productivity ──
        // 60s (not 15s) — avoids redundant disk reads when admin is away from
        // this tab. Manual "Refresh" button still gives instant updates.
        refresher = new javafx.animation.Timeline(
                new javafx.animation.KeyFrame(javafx.util.Duration.seconds(60), e -> refreshFeedAndStats()));
        refresher.setCycleCount(javafx.animation.Timeline.INDEFINITE);
        if (!com.agency.mtacontrol.service.FeatureFlags.teamFeaturesDisabled()) {
            refresher.play();
        }

        // Stop refresher when dashboard is removed from scene — saves cycles
        // when admin navigates elsewhere, restart when they come back.
        sceneProperty().addListener((obs, o, n) -> {
            if (n == null) refresher.stop();
            else if (!refresher.getStatus().equals(javafx.animation.Animation.Status.RUNNING)) {
                refresher.play();
            }
        });

        // Initial render
        renderLiveOps();
        refreshFeedAndStats();
    }

    // ──────────────── Header ────────────────

    private Node buildHeader() {
        FontIcon icon = new FontIcon(FontAwesomeSolid.USERS_COG);
        icon.setIconSize(22);
        icon.setIconColor(Color.web(AppTheme.PRIMARY));

        Label title = new Label("Team Activity");
        title.setStyle("-fx-font-size: 18px; -fx-font-weight: 700; -fx-text-fill: " + AppTheme.TEXT_PRIMARY + ";");

        Label subtitle = new Label("Live operations, unified activity feed, and productivity metrics — all fully audited.");
        subtitle.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.TEXT_SECONDARY + ";");

        VBox titleBox = new VBox(2, title, subtitle);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button refreshBtn = new Button("Refresh");
        refreshBtn.setGraphic(iconSmall(FontAwesomeSolid.SYNC));
        StyleUtils.applyGhostButton(refreshBtn);
        refreshBtn.setTooltip(new Tooltip(
                "Pull latest activity from all machines and re-render"));
        refreshBtn.setOnAction(e -> {
            // Force immediate remote pull so admin sees the freshest team activity
            com.agency.mtacontrol.security.CrossMachineAuditSync.get().pullNow();
            renderLiveOps();
            // Give the pull a second to land before re-rendering
            com.agency.mtacontrol.service.ThreadPoolManager.get().scheduler().schedule(
                    () -> Platform.runLater(this::refreshFeedAndStats),
                    1500, java.util.concurrent.TimeUnit.MILLISECONDS);
        });

        Button openAuditBtn = new Button("Open Audit Log");
        openAuditBtn.setGraphic(iconSmall(FontAwesomeSolid.CLIPBOARD_LIST));
        StyleUtils.applySecondaryButton(openAuditBtn);
        openAuditBtn.setOnAction(e -> new AuditLogViewerDialog(getScene() != null ? getScene().getWindow() : null).show());

        Button liveStreamBtn = new Button("Live Stream");
        liveStreamBtn.setGraphic(iconSmall(FontAwesomeSolid.BROADCAST_TOWER));
        StyleUtils.applyGhostButton(liveStreamBtn);
        liveStreamBtn.setTooltip(new Tooltip(
                "Watch team activity as it happens (5s polling). Events are "
                        + "encrypted with the team activity key and live at "
                        + "<prefix>/activity/… on S3."));
        liveStreamBtn.setOnAction(e -> new LiveActivityStreamDialog(
                getScene() != null ? getScene().getWindow() : null).show());

        Button revisionsBtn = new Button("Revisions");
        revisionsBtn.setGraphic(iconSmall(FontAwesomeSolid.HISTORY));
        StyleUtils.applyGhostButton(revisionsBtn);
        revisionsBtn.setTooltip(new Tooltip(
                "Browse and restore previous versions of the team vault. "
                        + "Uses S3 bucket versioning — every save creates a new "
                        + "version, restore is a server-side copy."));
        revisionsBtn.setOnAction(e -> new VaultRevisionsDialog(
                getScene() != null ? getScene().getWindow() : null,
                "vault.enc", "Team Vault").show());

        Button breakGlassBtn = new Button("Break-Glass");
        breakGlassBtn.setGraphic(iconSmall(FontAwesomeSolid.KEY));
        StyleUtils.applyGhostButton(breakGlassBtn);
        breakGlassBtn.setTooltip(new Tooltip(
                "Audited admin access to another user's personal files. "
                        + "Every use writes an activity-stream event that the "
                        + "target user will see on their next login."));
        breakGlassBtn.setOnAction(e -> {
            var owner = getScene() != null ? getScene().getWindow() : null;
            java.nio.file.Path vaultDir = com.agency.mtacontrol.MtaControlApp.getAppDataDir();
            if (vaultDir == null) {
                ToastNotification.error("App data directory unavailable");
                return;
            }
            new AdminBreakGlassDialog(owner, vaultDir).showAndWait().ifPresent(result -> {
                if (result != null && result.personalKey() != null) {
                    try {
                        ToastNotification.success(
                                "Access granted for '" + result.targetUsername()
                                + "' — key fingerprint " + result.keyFingerprint()
                                + ". Event recorded in activity stream.");
                    } finally {
                        com.agency.mtacontrol.security.PersonalKeyService.wipe(result.personalKey());
                    }
                }
            });
        });

        Button alertRulesBtn = new Button("Alert Rules");
        alertRulesBtn.setGraphic(iconSmall(FontAwesomeSolid.BELL));
        StyleUtils.applyGhostButton(alertRulesBtn);
        alertRulesBtn.setTooltip(new Tooltip("Configure anomaly detection rules that alert all admins"));
        alertRulesBtn.setOnAction(e -> new AlertRuleEditorDialog(
                getScene() != null ? getScene().getWindow() : null).show());

        Button exportScheduleBtn = new Button("Scheduled Export");
        exportScheduleBtn.setGraphic(iconSmall(FontAwesomeSolid.FILE_EXPORT));
        StyleUtils.applyGhostButton(exportScheduleBtn);
        exportScheduleBtn.setTooltip(new Tooltip(
                "Configure daily audit-log CSV exports for compliance review"));
        exportScheduleBtn.setOnAction(e -> new ScheduledExportSettingsDialog(
                getScene() != null ? getScene().getWindow() : null).show());

        HBox header = new HBox(AppTheme.SPACING_MD, icon, titleBox, spacer,
                refreshBtn, liveStreamBtn, revisionsBtn, breakGlassBtn, alertRulesBtn,
                exportScheduleBtn, openAuditBtn);
        header.setAlignment(Pos.CENTER_LEFT);
        header.setPadding(new Insets(0, 0, 10, 0));
        return header;
    }

    // ──────────────── Live Operations panel ────────────────

    private void renderLiveOps() {
        liveOpsContainer.getChildren().clear();
        if (operationManager == null) {
            liveOpsContainer.getChildren().add(emptyLabel("Operation manager not available"));
            return;
        }
        // Filter to running operations (and recent pending)
        List<OperationManager.Operation> running = operationManager.getOperations().stream()
                .filter(op -> op.getStatus() == OperationManager.OperationStatus.RUNNING
                        || op.getStatus() == OperationManager.OperationStatus.PENDING)
                .sorted((a, b) -> {
                    LocalDateTime aT = a.getStartTime(), bT = b.getStartTime();
                    if (aT == null && bT == null) return 0;
                    if (aT == null) return 1;
                    if (bT == null) return -1;
                    return bT.compareTo(aT);
                })
                .collect(Collectors.toList());

        if (running.isEmpty()) {
            VBox empty = new VBox(AppTheme.SPACING_SM);
            empty.setAlignment(Pos.CENTER);
            empty.setPadding(new Insets(30, 12, 30, 12));
            FontIcon check = new FontIcon(FontAwesomeSolid.CHECK_CIRCLE);
            check.setIconSize(24);
            check.setIconColor(Color.web(AppTheme.SUCCESS));
            Label msg = new Label("No running operations");
            msg.setStyle("-fx-font-size: 12px; -fx-font-weight: 600; -fx-text-fill: " + AppTheme.TEXT_PRIMARY + ";");
            Label sub = new Label("The team is idle.");
            sub.setStyle("-fx-font-size: 10px; -fx-text-fill: " + AppTheme.TEXT_SECONDARY + ";");
            empty.getChildren().addAll(check, msg, sub);
            liveOpsContainer.getChildren().add(empty);
            return;
        }

        for (OperationManager.Operation op : running) {
            liveOpsContainer.getChildren().add(buildLiveOpRow(op));
        }
    }

    private Node buildLiveOpRow(OperationManager.Operation op) {
        VBox card = new VBox(4);
        card.setPadding(new Insets(10, 12, 10, 12));
        card.setStyle("-fx-background-color: " + AppTheme.SURFACE + "; "
                + "-fx-border-color: " + AppTheme.BORDER + "; "
                + "-fx-border-radius: " + AppTheme.RADIUS_MD + "; "
                + "-fx-background-radius: " + AppTheme.RADIUS_MD + ";");
        card.setCursor(javafx.scene.Cursor.HAND);
        // Left-click opens live log tail; right-click opens context menu with
        // the same + quick actions (cancel, copy id).
        card.setOnMouseClicked(e -> {
            if (e.getButton() == javafx.scene.input.MouseButton.PRIMARY) {
                new OperationLogTailDialog(op).showAndWait();
            }
        });
        javafx.scene.control.ContextMenu ctx = new javafx.scene.control.ContextMenu();
        javafx.scene.control.MenuItem viewLogs = new javafx.scene.control.MenuItem("View live logs");
        viewLogs.setOnAction(e -> new OperationLogTailDialog(op).showAndWait());
        javafx.scene.control.MenuItem copyName = new javafx.scene.control.MenuItem("Copy operation name");
        copyName.setOnAction(e -> {
            javafx.scene.input.ClipboardContent cc = new javafx.scene.input.ClipboardContent();
            cc.putString(op.getName() != null ? op.getName() : op.getId());
            javafx.scene.input.Clipboard.getSystemClipboard().setContent(cc);
            ToastNotification.success("Copied to clipboard", 1500);
        });
        javafx.scene.control.MenuItem copyId = new javafx.scene.control.MenuItem("Copy operation id");
        copyId.setOnAction(e -> {
            javafx.scene.input.ClipboardContent cc = new javafx.scene.input.ClipboardContent();
            cc.putString(op.getId() != null ? op.getId() : "");
            javafx.scene.input.Clipboard.getSystemClipboard().setContent(cc);
            ToastNotification.success("Copied id", 1500);
        });
        javafx.scene.control.MenuItem cancelItem = new javafx.scene.control.MenuItem("Cancel operation");
        cancelItem.setOnAction(e -> {
            boolean ok = operationManager.cancelOperation(op.getId());
            ToastNotification.info(ok ? "Cancel requested" : "Could not cancel — may have finished", 3000);
        });
        cancelItem.setDisable(!op.canCancel());
        ctx.getItems().addAll(viewLogs, copyName, copyId,
                new javafx.scene.control.SeparatorMenuItem(), cancelItem);
        card.setOnContextMenuRequested(e -> ctx.show(card, e.getScreenX(), e.getScreenY()));

        // Header row: type + status
        FontIcon statusDot = new FontIcon(FontAwesomeSolid.CIRCLE);
        statusDot.setIconSize(8);
        statusDot.setIconColor(op.getStatus() == OperationManager.OperationStatus.RUNNING
                ? Color.web(AppTheme.PRIMARY) : Color.web(AppTheme.WARNING));
        Label name = new Label(op.getName() != null ? op.getName()
                : (op.getType() != null ? op.getType().toString() : "Operation"));
        name.setStyle("-fx-font-size: 12px; -fx-font-weight: 600; -fx-text-fill: " + AppTheme.TEXT_PRIMARY + ";");
        HBox nameRow = new HBox(AppTheme.SPACING_XS, statusDot, name);
        nameRow.setAlignment(Pos.CENTER_LEFT);

        // Progress bar
        ProgressBar pb = new ProgressBar();
        pb.progressProperty().bind(Bindings.createDoubleBinding(
                () -> op.getProgress() / 100.0, op.progressProperty()));
        pb.setMaxWidth(Double.MAX_VALUE);
        pb.setPrefHeight(4);

        // Meta row: user + duration
        String startedBy = op.getAccountName() != null ? op.getAccountName() : "—";
        String duration = formatDuration(op.getStartTime());
        Label meta = new Label(startedBy + "  ·  " + duration);
        meta.setStyle("-fx-font-size: 10px; -fx-text-fill: " + AppTheme.TEXT_TERTIARY + ";");

        // Phase + cancel
        Label phase = new Label(op.getCurrentPhase() != null ? op.getCurrentPhase() : "");
        phase.setStyle("-fx-font-size: 10px; -fx-text-fill: " + AppTheme.TEXT_SECONDARY + "; -fx-font-style: italic;");

        Button cancelBtn = new Button();
        FontIcon cancelIcon = new FontIcon(FontAwesomeSolid.STOP);
        cancelIcon.setIconSize(10);
        cancelBtn.setGraphic(cancelIcon);
        cancelBtn.setTooltip(new Tooltip("Cancel this operation"));
        cancelBtn.setStyle("-fx-background-color: transparent; -fx-cursor: hand; "
                + "-fx-padding: 2 6; -fx-text-fill: " + AppTheme.DANGER + ";");
        cancelBtn.setOnAction(e -> {
            boolean cancelled = operationManager.cancelOperation(op.getId());
            if (cancelled) {
                ToastNotification.success("Cancel requested for " + op.getName());
            } else {
                ToastNotification.warning("Could not cancel — may have already finished");
            }
        });

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox phaseRow = new HBox(AppTheme.SPACING_XS, phase, spacer, cancelBtn);
        phaseRow.setAlignment(Pos.CENTER_LEFT);

        card.getChildren().addAll(nameRow, pb, meta, phaseRow);
        return card;
    }

    // ──────────────── Team Activity Feed panel ────────────────

    private void refreshFeedAndStats() {
        // Show loading state immediately so the UI never feels stuck
        showLoadingStates();
        com.agency.mtacontrol.service.ThreadPoolManager.get().ioPool().execute(() -> {
            // Do ALL DB + S3 work on this background thread — never block the FX thread.
            // Aggregator merges local + cached-remote so the dashboard shows
            // team-wide activity, not just this machine's.
            List<AuditLogger.AuditEntry> recent;
            Map<LocalDate, Long> byDay;
            try {
                recent = com.agency.mtacontrol.security.CrossMachineAuditSync.get()
                        .getAllRecentEntries(80, 7);
                recent = com.agency.mtacontrol.security.AuditVisibility.scope(recent);
            } catch (Exception e) {
                recent = List.of();
            }

            // Fold in v2 activity-stream events from S3 — these carry
            // session.login / operation.start / vault.save / break-glass /
            // impersonation markers that the v1 audit log doesn't see.
            // Previously only viewable via the separate Live Stream dialog;
            // now they show up in the same unified feed.
            try {
                List<com.agency.mtacontrol.service.sync.ActivityStreamReader.Event> activity =
                        com.agency.mtacontrol.service.sync.ActivityStreamReader.pollRecent(24, 200);
                if (!activity.isEmpty()) {
                    java.util.List<AuditLogger.AuditEntry> merged = new java.util.ArrayList<>(recent);
                    for (var e : activity) merged.add(toAuditEntry(e));
                    merged.sort((a, b) -> {
                        if (a.getTimestamp() == null) return 1;
                        if (b.getTimestamp() == null) return -1;
                        return b.getTimestamp().compareTo(a.getTimestamp());
                    });
                    if (merged.size() > 200) merged = merged.subList(0, 200);
                    recent = merged;
                }
            } catch (Throwable t) {
                // Stream unavailable — just show the v1 entries we already have.
            }
            try {
                // 7 days (not 14) keeps the chart query cheap. Limited to 2000
                // entries — plenty for histogram buckets even on active teams
                // but avoids allocating a 3-5MB list every refresh cycle.
                List<AuditLogger.AuditEntry> chartWindow =
                        com.agency.mtacontrol.security.CrossMachineAuditSync.get()
                                .getAllRecentEntries(2000, 7);
                chartWindow = com.agency.mtacontrol.security.AuditVisibility.scope(chartWindow);
                byDay = chartWindow.stream()
                        .filter(e -> e.getTimestamp() != null)
                        .collect(Collectors.groupingBy(
                                e -> e.getTimestamp().atZone(ZoneId.systemDefault()).toLocalDate(),
                                Collectors.counting()));
            } catch (Exception e) {
                byDay = Map.of();
            }
            final var finalRecent = recent;
            final var finalByDay = byDay;
            Platform.runLater(() -> {
                renderFeed(finalRecent);
                renderProductivity(finalRecent, finalByDay);
                refreshedAtLabel.setText("Refreshed at " + TIME_FMT.format(Instant.now())
                        + " · auto-refreshes every 60s");
                if (witnessLabel != null) updateWitnessLabel(witnessLabel);
            });
        });
    }

    private void showLoadingStates() {
        if (feedContainer.getChildren().isEmpty()) {
            feedContainer.getChildren().add(loadingLabel("Loading activity…"));
        }
        if (productivityContainer.getChildren().isEmpty()) {
            productivityContainer.getChildren().add(loadingLabel("Loading metrics…"));
        }
    }

    private Label loadingLabel(String text) {
        Label l = new Label(text);
        l.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.TEXT_TERTIARY + "; "
                + "-fx-font-style: italic; -fx-padding: 20 8 20 8;");
        l.setMaxWidth(Double.MAX_VALUE);
        l.setAlignment(Pos.CENTER);
        return l;
    }

    private void renderFeed(List<AuditLogger.AuditEntry> entries) {
        if (feedTable == null) buildFeedTableOnce();
        feedData.setAll(entries);
        refreshFeedFilterOptions(entries);
        applyFeedPredicate();
    }

    /** Build the filter bar + TableView once, reuse across refreshes. */
    private void buildFeedTableOnce() {
        feedSearch = new TextField();
        feedSearch.setPromptText("Search user, action, details, or resource (IP / allocation / server)…");
        feedSearch.textProperty().addListener((obs, o, n) -> applyFeedPredicate());
        HBox.setHgrow(feedSearch, Priority.ALWAYS);

        feedUserFilter = new ComboBox<>();
        feedUserFilter.setPromptText("Any user");
        feedUserFilter.getItems().add("");
        feedUserFilter.setOnAction(e -> applyFeedPredicate());
        feedUserFilter.setMinWidth(120);

        feedActionFilter = new ComboBox<>();
        feedActionFilter.setPromptText("Any action");
        feedActionFilter.getItems().add("");
        feedActionFilter.setOnAction(e -> applyFeedPredicate());
        feedActionFilter.setMinWidth(140);

        Button clear = new Button("Clear");
        clear.setOnAction(e -> {
            feedSearch.clear();
            feedUserFilter.setValue(null);
            feedActionFilter.setValue(null);
            applyFeedPredicate();
        });

        HBox filterBar = new HBox(AppTheme.SPACING_SM, feedSearch, feedUserFilter, feedActionFilter, clear);
        filterBar.setAlignment(Pos.CENTER_LEFT);
        filterBar.setPadding(new Insets(0, 0, AppTheme.SPACING_SM, 0));

        // Quick-view chips: one-click common scopes. Admin's most-used filters
        // baked in so they don't have to rebuild them every session.
        HBox quickViews = buildQuickViewChips();

        filteredFeed = new FilteredList<>(feedData, e -> true);
        SortedList<AuditLogger.AuditEntry> sorted = new SortedList<>(filteredFeed);

        feedTable = new TableView<>(sorted);
        sorted.comparatorProperty().bind(feedTable.comparatorProperty());
        feedTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_SUBSEQUENT_COLUMNS);
        feedTable.setPlaceholder(new Label("No matching activity"));
        feedTable.getStyleClass().add("live-target-table");

        TableColumn<AuditLogger.AuditEntry, Instant> timeCol = new TableColumn<>("When");
        timeCol.setCellValueFactory(c -> new javafx.beans.property.SimpleObjectProperty<>(
                c.getValue().getTimestamp()));
        timeCol.setCellFactory(col -> new TableCell<>() {
            @Override protected void updateItem(Instant ts, boolean empty) {
                super.updateItem(ts, empty);
                if (empty || ts == null) { setText(null); setTooltip(null); return; }
                setText(formatRelative(ts));
                setTooltip(new Tooltip(TIME_FMT.format(ts) + " · " + ts));
                setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.TEXT_TERTIARY + ";");
            }
        });
        timeCol.setComparator(java.util.Comparator.nullsLast(java.util.Comparator.naturalOrder()));
        timeCol.setPrefWidth(90);

        TableColumn<AuditLogger.AuditEntry, String> userCol = new TableColumn<>("User");
        userCol.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().getUsername() != null ? c.getValue().getUsername() : "—"));
        userCol.setPrefWidth(120);
        userCol.setCellFactory(col -> new TableCell<>() {
            @Override protected void updateItem(String v, boolean empty) {
                super.updateItem(v, empty);
                if (empty || v == null) { setText(null); setGraphic(null); setCursor(null); return; }
                String initial = v.isEmpty() ? "?" : v.substring(0, 1).toUpperCase();
                Label avatar = new Label(initial);
                avatar.setStyle("-fx-background-color: " + userColor(v) + "; -fx-text-fill: white; "
                        + "-fx-font-size: 10px; -fx-font-weight: 700; "
                        + "-fx-min-width: 18; -fx-min-height: 18; -fx-max-width: 18; -fx-max-height: 18; "
                        + "-fx-alignment: center; -fx-background-radius: 9;");
                Label nameLabel = new Label(v);
                nameLabel.setStyle("-fx-font-size: 11px; -fx-font-weight: 600;"
                        + "-fx-text-fill: " + AppTheme.PRIMARY + "; -fx-underline: false;");
                HBox row = new HBox(6, avatar, nameLabel);
                row.setAlignment(Pos.CENTER_LEFT);
                row.setCursor(javafx.scene.Cursor.HAND);
                row.setOnMouseEntered(e -> nameLabel.setStyle(
                        "-fx-font-size: 11px; -fx-font-weight: 600;"
                                + "-fx-text-fill: " + AppTheme.PRIMARY + "; -fx-underline: true;"));
                row.setOnMouseExited(e -> nameLabel.setStyle(
                        "-fx-font-size: 11px; -fx-font-weight: 600;"
                                + "-fx-text-fill: " + AppTheme.PRIMARY + "; -fx-underline: false;"));
                row.setOnMouseClicked(e -> {
                    if (e.getButton() == javafx.scene.input.MouseButton.PRIMARY) {
                        e.consume();
                        new UserActivityDrilldown(v).showAndWait();
                    }
                });
                Tooltip.install(row, new Tooltip("Click to view " + v + "'s activity"));
                setGraphic(row);
                setText(null);
                setCursor(javafx.scene.Cursor.HAND);
            }
        });

        TableColumn<AuditLogger.AuditEntry, String> actionCol = new TableColumn<>("Action");
        actionCol.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().getAction() != null ? c.getValue().getAction().replace('_', ' ') : ""));
        actionCol.setPrefWidth(160);
        actionCol.setCellFactory(col -> new TableCell<>() {
            @Override protected void updateItem(String v, boolean empty) {
                super.updateItem(v, empty);
                if (empty || v == null) { setText(null); setStyle(""); return; }
                setText(v);
                setStyle("-fx-text-fill: " + actionColor(getTableView().getItems().get(getIndex()).getAction())
                        + "; -fx-font-weight: 600; -fx-font-size: 11px;");
            }
        });

        TableColumn<AuditLogger.AuditEntry, String> detailsCol = new TableColumn<>("Details");
        detailsCol.setCellValueFactory(c -> new SimpleStringProperty(
                (c.getValue().getDetails() != null ? c.getValue().getDetails() : "")
                        + (c.getValue().getAdditionalData() != null
                                ? "  " + c.getValue().getAdditionalData() : "")));
        detailsCol.setPrefWidth(360);
        detailsCol.setCellFactory(col -> new TableCell<>() {
            @Override protected void updateItem(String v, boolean empty) {
                super.updateItem(v, empty);
                if (empty || v == null) { setText(null); setTooltip(null); return; }
                setText(v);
                setTooltip(new Tooltip(v));
                setStyle("-fx-font-size: 11px;");
            }
        });

        feedTable.getColumns().addAll(timeCol, userCol, actionCol, detailsCol);
        feedTable.getSortOrder().add(timeCol);
        timeCol.setSortType(TableColumn.SortType.DESCENDING);

        // Double-click / Enter on a feed row opens the user drill-down for that row.
        feedTable.setRowFactory(tv -> {
            javafx.scene.control.TableRow<AuditLogger.AuditEntry> r = new javafx.scene.control.TableRow<>();
            r.setOnMouseClicked(ev -> {
                if (ev.getClickCount() == 2 && !r.isEmpty() && r.getItem().getUsername() != null) {
                    new UserActivityDrilldown(r.getItem().getUsername()).showAndWait();
                }
            });
            return r;
        });

        // Keyboard shortcuts: "/" focuses search, j/k navigates rows, Enter opens drill-down.
        feedTable.setOnKeyPressed(ev -> {
            if (ev.isControlDown() || ev.isMetaDown() || ev.isAltDown()) return;
            switch (ev.getCode()) {
                case SLASH -> {
                    feedSearch.requestFocus();
                    feedSearch.selectAll();
                    ev.consume();
                }
                case J, DOWN -> {
                    int idx = feedTable.getSelectionModel().getSelectedIndex();
                    feedTable.getSelectionModel().select(Math.min(idx + 1, feedTable.getItems().size() - 1));
                    ev.consume();
                }
                case K, UP -> {
                    int idx = feedTable.getSelectionModel().getSelectedIndex();
                    feedTable.getSelectionModel().select(Math.max(idx - 1, 0));
                    ev.consume();
                }
                case ENTER -> {
                    AuditLogger.AuditEntry sel = feedTable.getSelectionModel().getSelectedItem();
                    if (sel != null && sel.getUsername() != null) {
                        new UserActivityDrilldown(sel.getUsername()).showAndWait();
                        ev.consume();
                    }
                }
                default -> {}
            }
        });

        feedSummaryLabel = new Label();
        feedSummaryLabel.setStyle("-fx-font-size: 10px; -fx-text-fill: " + AppTheme.TEXT_TERTIARY
                + "; -fx-padding: " + AppTheme.SPACING_XS + " 0 0 0;");

        VBox.setVgrow(feedTable, Priority.ALWAYS);
        feedContainer.getChildren().clear();
        feedContainer.getChildren().addAll(quickViews, filterBar, feedTable, feedSummaryLabel);
    }

    /** Clickable chips that pre-configure the feed filters to common admin scopes. */
    /** Currently-selected quick-view chip label (for visual active state). */
    private String activeQuickView = "All";
    private final java.util.Map<String, Label> quickViewChips = new java.util.LinkedHashMap<>();

    private HBox buildQuickViewChips() {
        HBox box = new HBox(AppTheme.SPACING_XS);
        box.setAlignment(Pos.CENTER_LEFT);
        box.setPadding(new Insets(0, 0, AppTheme.SPACING_XS, 0));

        Label prompt = new Label("Quick views:");
        prompt.setStyle("-fx-font-size: 10px; -fx-text-fill: " + AppTheme.TEXT_TERTIARY + ";"
                + "-fx-font-weight: 600;");
        box.getChildren().add(prompt);

        // "Auth events" now catches LOGIN / LOGOUT / LOGIN_FAILED /
        // PERMISSION_DENIED instead of only LOGIN-prefixed actions.
        // "Security" maps to SECURITY_VIOLATION which is a real action code
        // (+SSH_HOST_KEY_MISMATCH via the prefix AUTH-like match below).
        box.getChildren().addAll(
                quickViewChip("All", "", "", "", AppTheme.NEUTRAL),
                quickViewChip("Only failures", "", "", "OPERATION_FAILED", AppTheme.DANGER),
                quickViewChip("Only me", "", currentUsername(), "", AppTheme.INFO),
                quickViewChip("Operations", "", "", "OPERATION_", AppTheme.PRIMARY),
                quickViewChip("Auth events", "", "", "__AUTH__", AppTheme.SUCCESS),
                quickViewChip("Security", "", "", "SECURITY_VIOLATION", AppTheme.WARNING));
        return box;
    }

    private Node quickViewChip(String label, String search, String user, String action, String color) {
        Label chip = new Label(label);
        chip.setCursor(javafx.scene.Cursor.HAND);
        chip.setUserData(color);
        styleQuickViewChip(chip, label.equals(activeQuickView));
        quickViewChips.put(label, chip);

        Tooltip.install(chip, new Tooltip("Apply filter: " + label));
        chip.setOnMouseClicked(e -> {
            activeQuickView = label;
            for (var entry : quickViewChips.entrySet()) {
                styleQuickViewChip(entry.getValue(), entry.getKey().equals(activeQuickView));
            }
            feedSearch.setText(search);
            if (user == null || user.isEmpty()) {
                feedUserFilter.setValue(null);
            } else {
                // only set if the user is in the dropdown items
                if (feedUserFilter.getItems().contains(user)) feedUserFilter.setValue(user);
                else feedSearch.setText(user);
            }
            feedActionFilter.setValue(action == null || action.isEmpty() ? null : action);
            applyFeedPredicate();
        });
        return chip;
    }

    /** Paint a chip as active (filled) or inactive (outline). */
    private void styleQuickViewChip(Label chip, boolean active) {
        String color = (String) chip.getUserData();
        if (active) {
            chip.setStyle(
                    "-fx-font-size: 10px; -fx-font-weight: 700;"
                    + "-fx-text-fill: white;"
                    + "-fx-background-color: " + color + ";"
                    + "-fx-border-color: " + color + ";"
                    + "-fx-border-width: 1;"
                    + "-fx-border-radius: 10;"
                    + "-fx-background-radius: 10;"
                    + "-fx-padding: 2 8 2 8;");
        } else {
            chip.setStyle(
                    "-fx-font-size: 10px; -fx-font-weight: 700;"
                    + "-fx-text-fill: " + color + ";"
                    + "-fx-background-color: transparent;"
                    + "-fx-border-color: " + color + ";"
                    + "-fx-border-width: 1;"
                    + "-fx-border-radius: 10;"
                    + "-fx-background-radius: 10;"
                    + "-fx-padding: 2 8 2 8;");
        }
    }

    private static String currentUsername() {
        try { return com.agency.mtacontrol.security.UserSession.getInstance().getUsername(); }
        catch (Exception e) { return ""; }
    }

    /** Rebuild user + action dropdown options from current entries. Preserves selection. */
    private void refreshFeedFilterOptions(List<AuditLogger.AuditEntry> entries) {
        java.util.Set<String> users = new java.util.TreeSet<>();
        java.util.Set<String> actions = new java.util.TreeSet<>();
        for (AuditLogger.AuditEntry e : entries) {
            if (e.getUsername() != null) users.add(e.getUsername());
            if (e.getAction() != null) actions.add(e.getAction());
        }
        String savedUser = feedUserFilter.getValue();
        String savedAction = feedActionFilter.getValue();
        feedUserFilter.getItems().setAll("");
        feedUserFilter.getItems().addAll(users);
        feedActionFilter.getItems().setAll("");
        feedActionFilter.getItems().addAll(actions);
        if (savedUser != null && users.contains(savedUser)) feedUserFilter.setValue(savedUser);
        if (savedAction != null && actions.contains(savedAction)) feedActionFilter.setValue(savedAction);
    }

    /** Apply current search + dropdown filters to the feed and update summary. */
    private void applyFeedPredicate() {
        if (filteredFeed == null) return;
        String q = feedSearch.getText() != null ? feedSearch.getText().trim().toLowerCase() : "";
        String userSel = feedUserFilter.getValue();
        String actionSel = feedActionFilter.getValue();
        filteredFeed.setPredicate(e -> {
            if (userSel != null && !userSel.isEmpty()
                    && !userSel.equalsIgnoreCase(e.getUsername())) return false;
            if (actionSel != null && !actionSel.isEmpty()) {
                String act = e.getAction() != null ? e.getAction() : "";
                boolean match;
                if ("__AUTH__".equals(actionSel)) {
                    // Auth-events pseudo-filter: catches LOGIN / LOGOUT /
                    // LOGIN_FAILED / PERMISSION_DENIED. Previously the
                    // "LOGIN" prefix missed LOGOUT and PERMISSION_DENIED.
                    match = act.equals("LOGIN") || act.equals("LOGOUT")
                            || act.equals("LOGIN_FAILED") || act.equals("PERMISSION_DENIED");
                } else if (actionSel.endsWith("_")) {
                    match = act.startsWith(actionSel);
                } else {
                    match = act.equals(actionSel);
                }
                if (!match) return false;
            }
            if (!q.isEmpty()) {
                String hay = ((e.getUsername() != null ? e.getUsername() : "") + " "
                        + (e.getAction() != null ? e.getAction() : "") + " "
                        + (e.getDetails() != null ? e.getDetails() : "") + " "
                        + (e.getAdditionalData() != null ? e.getAdditionalData() : "")
                ).toLowerCase();
                if (!hay.contains(q)) return false;
            }
            return true;
        });
        // Summary + zero-match hint with a clickable reset.
        int shown = filteredFeed.size();
        int total = feedData.size();
        if (shown == 0 && total > 0) {
            feedSummaryLabel.setText("Filter matched 0 of " + total + " — click \"All\" to reset");
            feedSummaryLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.WARNING
                    + "; -fx-font-weight: 600;");
        } else {
            feedSummaryLabel.setText(shown + " of " + total + " shown");
            feedSummaryLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.TEXT_SECONDARY + ";");
        }
    }

    // ──────────────── Productivity Overview panel ────────────────

    private void renderProductivity(List<AuditLogger.AuditEntry> entries,
                                     Map<LocalDate, Long> dayCounts) {
        productivityContainer.getChildren().clear();

        // Session stats (in-memory only, no DB)
        Map<String, com.agency.mtacontrol.security.SessionHeartbeat> online = sessionRegistry.latestByUser();
        long onlineCount = online.values().stream()
                .filter(hb -> hb.isFresh(SessionHeartbeatService.STALENESS_SECONDS))
                .count();

        HBox statsRow = new HBox(AppTheme.SPACING_SM);
        statsRow.setAlignment(Pos.CENTER_LEFT);
        statsRow.getChildren().addAll(
                compactStat(String.valueOf(onlineCount), "online", AppTheme.SUCCESS),
                compactStat(String.valueOf(countToday(entries)), "today", AppTheme.PRIMARY),
                compactStat(String.valueOf(entries.size()), "recent", AppTheme.NEUTRAL)
        );
        productivityContainer.getChildren().add(statsRow);

        // Top users (last 80 entries — all in-memory)
        Label topUsersHeader = new Label("Top contributors (recent)");
        topUsersHeader.setStyle("-fx-font-size: 10px; -fx-font-weight: 700; "
                + "-fx-text-fill: " + AppTheme.TEXT_SECONDARY + "; -fx-padding: 10 0 2 0;");
        productivityContainer.getChildren().add(topUsersHeader);

        Map<String, Long> byUser = entries.stream()
                .filter(e -> e.getUsername() != null)
                .collect(Collectors.groupingBy(AuditLogger.AuditEntry::getUsername,
                        Collectors.counting()));
        long maxUserCount = byUser.values().stream().mapToLong(Long::longValue).max().orElse(1);
        byUser.entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                .limit(5)
                .forEach(entry -> productivityContainer.getChildren().add(
                        buildTopUserRow(entry.getKey(), entry.getValue(), maxUserCount)));

        if (byUser.isEmpty()) {
            productivityContainer.getChildren().add(emptyLabel("No contributors yet"));
        }

        // 7-day chart — pre-computed data, chart is cached + reused
        Label chartHeader = new Label("Actions per day (last 7 days)");
        chartHeader.setStyle("-fx-font-size: 10px; -fx-font-weight: 700; "
                + "-fx-text-fill: " + AppTheme.TEXT_SECONDARY + "; -fx-padding: 10 0 2 0;");
        productivityContainer.getChildren().add(chartHeader);
        productivityContainer.getChildren().add(getOrUpdateBarChart(dayCounts));

        // Recent alerts (from AlertRuleEngine fire history)
        Label alertsHeader = new Label("Recent alerts");
        alertsHeader.setStyle("-fx-font-size: 10px; -fx-font-weight: 700; "
                + "-fx-text-fill: " + AppTheme.TEXT_SECONDARY + "; -fx-padding: 10 0 2 0;");
        productivityContainer.getChildren().add(alertsHeader);

        List<com.agency.mtacontrol.security.alerts.AlertFiring> firings =
                com.agency.mtacontrol.security.alerts.AlertRuleEngine.get().getRecentFirings(5);
        if (firings.isEmpty()) {
            productivityContainer.getChildren().add(emptyLabel("No alerts — team is behaving normally"));
        } else {
            for (var f : firings) {
                productivityContainer.getChildren().add(buildAlertFiringRow(f));
            }
        }
    }

    private Node buildAlertFiringRow(com.agency.mtacontrol.security.alerts.AlertFiring f) {
        FontIcon icon = new FontIcon(
                f.getSeverity() == com.agency.mtacontrol.security.alerts.AlertRule.Severity.CRITICAL
                        ? FontAwesomeSolid.EXCLAMATION_CIRCLE
                        : f.getSeverity() == com.agency.mtacontrol.security.alerts.AlertRule.Severity.WARNING
                        ? FontAwesomeSolid.EXCLAMATION_TRIANGLE
                        : FontAwesomeSolid.INFO_CIRCLE);
        icon.setIconSize(11);
        String color = switch (f.getSeverity()) {
            case CRITICAL -> AppTheme.DANGER;
            case WARNING -> AppTheme.WARNING_DARK;
            default -> AppTheme.PRIMARY;
        };
        try { icon.setIconColor(Color.web(color)); } catch (Exception ignored) {}

        Label name = new Label(f.getRuleName() != null ? f.getRuleName() : "Alert");
        name.setStyle("-fx-font-size: 11px; -fx-font-weight: 600; -fx-text-fill: " + AppTheme.TEXT_PRIMARY + ";");

        Label time = new Label(formatRelative(f.getFiredAt()));
        time.setStyle("-fx-font-size: 10px; -fx-text-fill: " + AppTheme.TEXT_TERTIARY + ";");

        Label summary = new Label(f.getSummary() != null ? f.getSummary() : "");
        summary.setWrapText(true);
        summary.setStyle("-fx-font-size: 10px; -fx-text-fill: " + AppTheme.TEXT_SECONDARY + ";");

        VBox text = new VBox(1);
        HBox topRow = new HBox(AppTheme.SPACING_XS, icon, name);
        topRow.setAlignment(Pos.CENTER_LEFT);
        text.getChildren().addAll(topRow, summary, time);

        VBox container = new VBox(text);
        container.setPadding(new Insets(6, 8, 6, 8));
        container.setStyle("-fx-background-color: " + AppTheme.BG_PRIMARY + "; "
                + "-fx-background-radius: 6; -fx-border-radius: 6; "
                + "-fx-border-color: " + AppTheme.BORDER + ";");
        return container;
    }

    private Node compactStat(String value, String label, String color) {
        Label v = new Label(value);
        v.setStyle("-fx-font-size: 18px; -fx-font-weight: 700; -fx-text-fill: " + color + ";");
        Label l = new Label(label);
        l.setStyle("-fx-font-size: 9px; -fx-text-fill: " + AppTheme.TEXT_TERTIARY + "; -fx-font-weight: 600;");
        VBox box = new VBox(-2, v, l);
        box.setAlignment(Pos.CENTER);
        box.setPadding(new Insets(8));
        box.setStyle("-fx-background-color: " + AppTheme.BG_PRIMARY + "; "
                + "-fx-background-radius: 6; -fx-border-radius: 6; "
                + "-fx-border-color: " + AppTheme.BORDER + ";");
        HBox.setHgrow(box, Priority.ALWAYS);
        box.setMaxWidth(Double.MAX_VALUE);
        return box;
    }

    private Node buildTopUserRow(String user, long count, long max) {
        Label name = new Label(user);
        name.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.TEXT_PRIMARY + ";");
        name.setMinWidth(120);

        ProgressBar bar = new ProgressBar(max > 0 ? (double) count / max : 0);
        bar.setPrefHeight(6);
        bar.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(bar, Priority.ALWAYS);

        Label countLabel = new Label(String.valueOf(count));
        countLabel.setStyle("-fx-font-size: 10px; -fx-font-weight: 600; -fx-text-fill: " + AppTheme.TEXT_SECONDARY + ";");
        countLabel.setMinWidth(24);

        HBox row = new HBox(AppTheme.SPACING_SM, name, bar, countLabel);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(2, 0, 2, 0));
        return row;
    }

    /**
     * Return the cached bar chart, creating it once and updating only the
     * series data on subsequent calls. Rebuilding the chart every refresh
     * triggers full JavaFX layout + CSS pass which is what caused the UI to
     * feel sluggish.
     */
    private Node getOrUpdateBarChart(Map<LocalDate, Long> dayCounts) {
        if (cachedBarChart == null) {
            CategoryAxis xAxis = new CategoryAxis();
            xAxis.setTickLabelFont(javafx.scene.text.Font.font(8));
            NumberAxis yAxis = new NumberAxis();
            yAxis.setTickLabelFont(javafx.scene.text.Font.font(8));
            cachedBarChart = new BarChart<>(xAxis, yAxis);
            cachedBarChart.setLegendVisible(false);
            cachedBarChart.setPrefHeight(140);
            cachedBarChart.setMaxHeight(140);
            cachedBarChart.setAnimated(false);
            cachedBarChart.setStyle("-fx-padding: 0;");
            cachedChartSeries = new XYChart.Series<>();
            cachedBarChart.getData().add(cachedChartSeries);
        }

        // Update existing series data in-place — bar widths/positions are reused.
        // 7 days matches the query window for the chart data.
        java.util.List<XYChart.Data<String, Number>> newPoints = new java.util.ArrayList<>(7);
        for (int i = 6; i >= 0; i--) {
            LocalDate d = LocalDate.now().minusDays(i);
            long count = dayCounts.getOrDefault(d, 0L);
            newPoints.add(new XYChart.Data<>(DATE_FMT.format(d), count));
        }
        cachedChartSeries.getData().setAll(newPoints);
        return cachedBarChart;
    }

    /** Update the witness-status label in the footer. */
    private void updateWitnessLabel(Label label) {
        var recorder = com.agency.mtacontrol.MtaControlApp.getAuditTipRecorder();
        if (recorder == null) {
            label.setText("");
            return;
        }
        var last = recorder.loadMostRecent();
        if (last == null) {
            label.setText("● Witness: no snapshot yet");
            label.setStyle("-fx-font-size: 10px; -fx-text-fill: " + AppTheme.TEXT_TERTIARY + ";");
            return;
        }
        long sec = java.time.Duration.between(last.getTimestamp(), java.time.Instant.now()).getSeconds();
        String age = sec < 60 ? sec + "s ago"
                : sec < 3600 ? (sec / 60) + "m ago"
                : (sec / 3600) + "h ago";
        label.setText("● External witness: " + last.getCount() + " entries · " + age);
        label.setStyle("-fx-font-size: 10px; -fx-text-fill: " + AppTheme.SUCCESS_DARK + ";");
    }

    // ──────────────── Shared helpers ────────────────

    private VBox panelBox() {
        VBox box = new VBox(AppTheme.SPACING_XS);
        box.setPadding(new Insets(8, 6, 8, 6));
        return box;
    }

    private VBox wrapPanel(String title, FontAwesomeSolid iconType, String color,
                            VBox content, double fixedWidth) {
        FontIcon icon = new FontIcon(iconType);
        icon.setIconSize(14);
        icon.setIconColor(Color.web(color));
        Label titleLabel = new Label(title);
        titleLabel.setStyle("-fx-font-size: 12px; -fx-font-weight: 700; -fx-text-fill: " + AppTheme.TEXT_PRIMARY + ";");
        HBox header = new HBox(AppTheme.SPACING_SM, icon, titleLabel);
        header.setAlignment(Pos.CENTER_LEFT);
        header.setPadding(new Insets(2, 8, 8, 8));

        ScrollPane sp = new ScrollPane(content);
        sp.setFitToWidth(true);
        sp.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        sp.setStyle("-fx-background-color: transparent; -fx-background: transparent;");
        VBox.setVgrow(sp, Priority.ALWAYS);

        VBox panel = new VBox(0, header, sp);
        panel.setStyle("-fx-background-color: " + AppTheme.SURFACE + "; "
                + "-fx-border-color: " + AppTheme.BORDER + "; "
                + "-fx-border-radius: " + AppTheme.RADIUS_MD + "; "
                + "-fx-background-radius: " + AppTheme.RADIUS_MD + ";");
        if (fixedWidth > 0) {
            panel.setPrefWidth(fixedWidth);
            panel.setMinWidth(fixedWidth);
            panel.setMaxWidth(fixedWidth);
        }
        return panel;
    }

    private Label emptyLabel(String text) {
        Label l = new Label(text);
        l.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.TEXT_TERTIARY + "; "
                + "-fx-font-style: italic; -fx-padding: 20 8 20 8;");
        l.setMaxWidth(Double.MAX_VALUE);
        l.setAlignment(Pos.CENTER);
        return l;
    }

    private FontIcon iconSmall(FontAwesomeSolid t) {
        FontIcon i = new FontIcon(t);
        i.setIconSize(10);
        return i;
    }

    private static String formatDuration(LocalDateTime started) {
        if (started == null) return "—";
        long sec = Duration.between(started, LocalDateTime.now()).getSeconds();
        if (sec < 60) return sec + "s";
        if (sec < 3600) return (sec / 60) + "m " + (sec % 60) + "s";
        return (sec / 3600) + "h " + ((sec % 3600) / 60) + "m";
    }

    private static String formatRelative(Instant ts) {
        if (ts == null) return "";
        Duration d = Duration.between(ts, Instant.now());
        long sec = d.getSeconds();
        if (sec < 60) return sec + "s ago";
        if (sec < 3600) return (sec / 60) + "m ago";
        if (sec < 86400) return (sec / 3600) + "h ago";
        return TIME_FMT.format(ts);
    }

    private static long countToday(List<AuditLogger.AuditEntry> entries) {
        LocalDate today = LocalDate.now();
        return entries.stream()
                .filter(e -> e.getTimestamp() != null
                        && e.getTimestamp().atZone(ZoneId.systemDefault()).toLocalDate().equals(today))
                .count();
    }

    private static String userColor(String username) {
        if (username == null) return AppTheme.NEUTRAL;
        String[] palette = { AppTheme.PRIMARY, AppTheme.SUCCESS, AppTheme.WARNING,
                AppTheme.INFO, AppTheme.ACCENT, AppTheme.TEAL };
        return palette[Math.abs(username.hashCode()) % palette.length];
    }

    private static String actionColor(String action) {
        if (action == null) return AppTheme.TEXT_PRIMARY;
        String a = action.toUpperCase();
        if (a.contains("DELETE") || a.contains("REMOVE") || a.contains("REVOKE")) return AppTheme.DANGER;
        if (a.contains("ADD") || a.contains("CREATE")) return AppTheme.SUCCESS_DARK;
        if (a.contains("LOGIN") || a.contains("LOGOUT") || a.contains("AUTH")) return AppTheme.PRIMARY;
        if (a.contains("MODIFY") || a.contains("UPDATE") || a.contains("EDIT")) return AppTheme.WARNING_DARK;
        if (a.contains("IMPERSONATION")) return AppTheme.ACCENT;
        return AppTheme.TEXT_PRIMARY;
    }

    /**
     * Convert a v2 activity-stream event into an AuditEntry so the feed
     * can render both alongside each other. The action string is
     * upper-snake-case-ified so the existing quick-view prefix filters
     * (OPERATION_, __AUTH__) also catch activity events — "operation.start"
     * becomes "OPERATION_START", "session.login" becomes "SESSION_LOGIN",
     * "audit.admin.breakglass.access" becomes "AUDIT_ADMIN_BREAKGLASS_ACCESS".
     */
    private static AuditLogger.AuditEntry toAuditEntry(
            com.agency.mtacontrol.service.sync.ActivityStreamReader.Event e) {
        AuditLogger.AuditEntry row = new AuditLogger.AuditEntry();
        row.setTimestamp(e.timestamp());
        String rawAction = e.action() == null ? "ACTIVITY" : e.action();
        String normalized = rawAction.toUpperCase().replace('.', '_');
        row.setAction(normalized);
        // Human-friendly display derived from the dotted form
        row.setActionDisplay(toDisplay(rawAction));
        row.setUsername(e.actor());
        row.setSessionId(e.sessionId());
        row.setMachineId(e.machineId());
        // Details: include target + flattened metadata as a readable blob
        StringBuilder details = new StringBuilder();
        if (e.target() != null && !e.target().isEmpty()) details.append(e.target());
        if (e.metadata() != null && !e.metadata().isEmpty()) {
            if (details.length() > 0) details.append(" · ");
            for (var entry : e.metadata().entrySet()) {
                details.append(entry.getKey()).append("=").append(entry.getValue()).append(" ");
            }
        }
        row.setDetails(details.toString().trim());
        return row;
    }

    /** "operation.start" → "Operation Start"; "audit.admin.breakglass.access"
     *  → "Audit: Admin Breakglass Access". Purely cosmetic. */
    private static String toDisplay(String action) {
        String[] parts = action.split("\\.");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) sb.append(i == 1 && "audit".equalsIgnoreCase(parts[0]) ? ": " : " ");
            String p = parts[i];
            if (p.isEmpty()) continue;
            sb.append(Character.toUpperCase(p.charAt(0)));
            if (p.length() > 1) sb.append(p.substring(1));
        }
        return sb.toString();
    }
}
