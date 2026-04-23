package com.agency.mtacontrol.ui.components.diagnostics;

import com.agency.mtacontrol.model.User;
import com.agency.mtacontrol.security.AuditLogger;
import com.agency.mtacontrol.security.Role;
import com.agency.mtacontrol.security.SessionHeartbeat;
import com.agency.mtacontrol.security.SessionHeartbeatService;
import com.agency.mtacontrol.security.SessionRegistry;
import com.agency.mtacontrol.security.UserService;
import com.agency.mtacontrol.security.UserSession;
import com.agency.mtacontrol.security.VaultService;
import com.agency.mtacontrol.ui.components.ToastNotification;
import com.agency.mtacontrol.ui.theme.AppTheme;
import com.agency.mtacontrol.ui.theme.StyleUtils;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.PasswordField;
import javafx.scene.control.SplitPane;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Admin-only "Team" dashboard — lists every user with per-user drill-down
 * showing today's activity count, recent actions, last login, role, and
 * admin actions (suspend, reset password, view workspace).
 *
 * <p>Opens as a non-modal window. Requires the current user to have
 * {@code USERS_MANAGE} permission; otherwise the dialog refuses to open
 * and a warning toast is shown.
 *
 * <p>Every admin action taken here writes its own audit entry so the
 * audit trail stays complete — admins are accountable too.
 */
public class TeamDashboardDialog {

    private static final DateTimeFormatter DT_FMT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault());

    private final Stage stage;
    private final UserService userService;
    private final VaultService vaultService;
    private final SessionRegistry sessionRegistry;

    private final ListView<User> userList;
    private final VBox detailPane;
    private final Label statusLabel;

    /** Cache: today's audit entries, loaded once on open, refreshed on demand. */
    private List<AuditLogger.AuditEntry> todayEntries = List.of();
    /** Cache: online heartbeats keyed by username. */
    private Map<String, SessionHeartbeat> onlineByUser = Map.of();

    public TeamDashboardDialog(javafx.stage.Window owner,
                                UserService userService,
                                VaultService vaultService) {
        this.userService = userService;
        this.vaultService = vaultService;
        this.sessionRegistry = new SessionRegistry(vaultService.getVaultPath().getParent());

        stage = new Stage();
        stage.setTitle("Team Dashboard");
        if (owner != null) stage.initOwner(owner);
        stage.initModality(Modality.NONE);

        userList = buildUserList();
        detailPane = new VBox(AppTheme.SPACING_MD);
        detailPane.setPadding(new Insets(16));
        detailPane.setStyle("-fx-background-color: " + AppTheme.SURFACE + ";");
        detailPane.getChildren().add(buildEmptyDetailState());

        SplitPane split = new SplitPane();
        split.getItems().addAll(userList, detailPane);
        split.setDividerPositions(0.35);
        VBox.setVgrow(split, Priority.ALWAYS);

        statusLabel = new Label();
        statusLabel.setStyle("-fx-font-size: 10px; -fx-text-fill: " + AppTheme.TEXT_TERTIARY + ";");

        VBox root = new VBox(AppTheme.SPACING_SM);
        root.setPadding(new Insets(12));
        root.setStyle("-fx-background-color: " + AppTheme.BG_PRIMARY + ";");
        root.getChildren().addAll(buildHeader(), split, statusLabel);

        Scene scene = new Scene(root, 960, 600);
        try {
            String awsCss = getClass().getResource("/css/aws-theme.css") != null
                    ? getClass().getResource("/css/aws-theme.css").toExternalForm() : null;
            String darkCss = getClass().getResource("/css/dark-theme.css") != null
                    ? getClass().getResource("/css/dark-theme.css").toExternalForm() : null;
            if (awsCss != null) scene.getStylesheets().add(awsCss);
            if (darkCss != null) scene.getStylesheets().add(darkCss);
        } catch (Exception ignored) {}
        stage.setScene(scene);

        userList.getSelectionModel().selectedItemProperty().addListener((obs, o, n) -> showUserDetail(n));

        refreshAll();
    }

    /**
     * Entry point — checks admin permission and shows the dashboard.
     * If the user is not an admin, a warning toast is shown and nothing opens.
     */
    public static void open(javafx.stage.Window owner, UserService userService, VaultService vaultService) {
        UserSession session = UserSession.getInstance();
        if (session == null || !session.isAuthenticated()) {
            ToastNotification.warning("You must be logged in to view the team dashboard");
            return;
        }
        Role role = session.getRole();
        if (role != Role.ADMIN && role != Role.SUPER_ADMIN) {
            ToastNotification.warning("Team dashboard is admin-only");
            return;
        }
        session.audit(UserSession.AuditAction.VIEW_TEAM,
                "Opened team dashboard");
        new TeamDashboardDialog(owner, userService, vaultService).stage.show();
    }

    // ──────────────── Data loading ────────────────

    public void refreshAll() {
        new Thread(() -> {
            List<User> users;
            try {
                users = userService.getAllUsers();
            } catch (Exception e) {
                Platform.runLater(() -> ToastNotification.error("Failed to load users: " + e.getMessage()));
                return;
            }
            // Pre-load today's audit entries so the per-user count is cheap
            LocalDateTime from = LocalDate.now().atStartOfDay();
            LocalDateTime to = LocalDate.now().atTime(23, 59, 59);
            List<AuditLogger.AuditEntry> today;
            try {
                today = AuditLogger.getInstance().readEntries(from, to);
            } catch (Exception e) {
                today = List.of();
            }
            final var todayFinal = today;
            // Snapshot current online presence from the sessions/ dir
            final Map<String, SessionHeartbeat> online = sessionRegistry.latestByUser();
            Platform.runLater(() -> {
                todayEntries = todayFinal;
                onlineByUser = online;
                ObservableList<User> items = FXCollections.observableArrayList(
                        users.stream()
                                .sorted(Comparator.comparing((User u) -> u.getRole() != null ? u.getRole().ordinal() : 99)
                                        .thenComparing(u -> u.getUsername() != null ? u.getUsername() : ""))
                                .collect(Collectors.toList()));
                userList.setItems(items);
                long onlineCount = online.values().stream()
                        .filter(hb -> hb.isFresh(SessionHeartbeatService.STALENESS_SECONDS))
                        .count();
                statusLabel.setText(users.size() + " users · " + onlineCount + " online now · "
                        + todayEntries.size() + " actions today");
                // Re-render selected user so indicators refresh too
                User sel = userList.getSelectionModel().getSelectedItem();
                if (sel != null) showUserDetail(sel);
                if (!items.isEmpty() && sel == null) {
                    userList.getSelectionModel().selectFirst();
                }
            });
        }, "team-dashboard-load").start();
    }

    // ──────────────── UI construction ────────────────

    private HBox buildHeader() {
        FontIcon icon = new FontIcon(FontAwesomeSolid.USERS);
        icon.setIconSize(20);
        try { icon.setIconColor(javafx.scene.paint.Color.web(AppTheme.PRIMARY)); } catch (Exception ignored) {}

        Label title = new Label("Team Dashboard");
        title.setStyle("-fx-font-size: 16px; -fx-font-weight: 700;");

        Label subtitle = new Label("Admin oversight — every user, every action, fully audited.");
        subtitle.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.TEXT_SECONDARY + ";");

        VBox titleBox = new VBox(2, title, subtitle);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button refresh = new Button("Refresh");
        refresh.setGraphic(icon(FontAwesomeSolid.SYNC, 10));
        StyleUtils.applyGhostButton(refresh);
        refresh.setOnAction(e -> refreshAll());

        Button openAudit = new Button("Full audit log");
        openAudit.setGraphic(icon(FontAwesomeSolid.CLIPBOARD_LIST, 10));
        StyleUtils.applySecondaryButton(openAudit);
        openAudit.setOnAction(e -> new AuditLogViewerDialog(stage).show());

        HBox header = new HBox(AppTheme.SPACING_MD, icon, titleBox, spacer, refresh, openAudit);
        header.setAlignment(Pos.CENTER_LEFT);
        header.setPadding(new Insets(0, 0, 8, 0));
        return header;
    }

    private ListView<User> buildUserList() {
        ListView<User> list = new ListView<>();
        list.setStyle("-fx-font-size: 12px;");
        list.setCellFactory(lv -> new ListCell<>() {
            @Override
            protected void updateItem(User user, boolean empty) {
                super.updateItem(user, empty);
                if (empty || user == null) { setGraphic(null); setText(null); return; }

                // Avatar
                String initial = user.getUsername() != null && !user.getUsername().isEmpty()
                        ? user.getUsername().substring(0, 1).toUpperCase() : "?";
                Label avatar = new Label(initial);
                avatar.setStyle("-fx-background-color: " + userColor(user.getUsername())
                        + "; -fx-text-fill: white; -fx-font-size: 12px; -fx-font-weight: 700; "
                        + "-fx-min-width: 30; -fx-min-height: 30; -fx-max-width: 30; -fx-max-height: 30; "
                        + "-fx-alignment: center; -fx-background-radius: 15;");

                // Name + role
                Label name = new Label(user.getUsername() != null ? user.getUsername() : "—");
                name.setStyle("-fx-font-size: 13px; -fx-font-weight: 600;");

                Label roleChip = new Label(user.getRole() != null ? user.getRole().name() : "USER");
                roleChip.setStyle(roleChipStyle(user.getRole()));

                // Status dot — account active/suspended
                Label statusDot = new Label("●");
                if (user.isActive()) {
                    statusDot.setStyle("-fx-text-fill: " + AppTheme.SUCCESS + "; -fx-font-size: 10px;");
                    statusDot.setTooltip(new Tooltip("Active"));
                } else {
                    statusDot.setStyle("-fx-text-fill: " + AppTheme.NEUTRAL + "; -fx-font-size: 10px;");
                    statusDot.setTooltip(new Tooltip("Suspended"));
                }

                // Online presence dot — distinct from account status
                SessionHeartbeat hb = onlineByUser.get(user.getUsername());
                Label onlineDot = new Label("●");
                if (hb != null && hb.isFresh(SessionHeartbeatService.STALENESS_SECONDS)) {
                    onlineDot.setStyle("-fx-text-fill: " + AppTheme.SUCCESS + "; -fx-font-size: 12px;");
                    onlineDot.setTooltip(new Tooltip("Online now (machine " + hb.getMachineId() + ")"));
                } else {
                    onlineDot.setStyle("-fx-text-fill: " + AppTheme.BORDER + "; -fx-font-size: 12px;");
                    String lastSeen = hb != null && hb.getLastHeartbeat() != null
                            ? "Last seen " + formatRelativeSmall(hb.getLastHeartbeat())
                            : "Never seen";
                    onlineDot.setTooltip(new Tooltip(lastSeen));
                }

                HBox top = new HBox(AppTheme.SPACING_SM, onlineDot, name, statusDot);
                top.setAlignment(Pos.CENTER_LEFT);

                HBox bottom = new HBox(AppTheme.SPACING_SM, roleChip);
                bottom.setAlignment(Pos.CENTER_LEFT);

                VBox textBox = new VBox(2, top, bottom);

                HBox row = new HBox(AppTheme.SPACING_MD, avatar, textBox);
                row.setAlignment(Pos.CENTER_LEFT);
                row.setPadding(new Insets(6, 8, 6, 8));
                setGraphic(row);
                setText(null);
            }
        });
        return list;
    }

    private Label buildEmptyDetailState() {
        Label l = new Label("Select a user to view details");
        l.setStyle("-fx-font-size: 13px; -fx-text-fill: " + AppTheme.TEXT_TERTIARY + "; -fx-font-style: italic;");
        return l;
    }

    private void showUserDetail(User user) {
        detailPane.getChildren().clear();
        if (user == null) {
            detailPane.getChildren().add(buildEmptyDetailState());
            return;
        }

        // ── Header: large avatar + name + role + status ──
        Label avatar = new Label(user.getUsername() != null && !user.getUsername().isEmpty()
                ? user.getUsername().substring(0, 1).toUpperCase() : "?");
        avatar.setStyle("-fx-background-color: " + userColor(user.getUsername())
                + "; -fx-text-fill: white; -fx-font-size: 28px; -fx-font-weight: 700; "
                + "-fx-min-width: 64; -fx-min-height: 64; -fx-max-width: 64; -fx-max-height: 64; "
                + "-fx-alignment: center; -fx-background-radius: 32;");

        Label name = new Label(user.getUsername() != null ? user.getUsername() : "—");
        name.setStyle("-fx-font-size: 20px; -fx-font-weight: 700;");

        Label email = new Label(user.getEmail() != null ? user.getEmail() : "(no email)");
        email.setStyle("-fx-font-size: 12px; -fx-text-fill: " + AppTheme.TEXT_SECONDARY + ";");

        Label roleChip = new Label(user.getRole() != null ? user.getRole().name() : "USER");
        roleChip.setStyle(roleChipStyle(user.getRole()));

        Label statusChip = new Label(user.isActive() ? "Active" : "Suspended");
        statusChip.setStyle(user.isActive()
                ? statusChipStyle(AppTheme.SUCCESS_BG, AppTheme.SUCCESS_DARK)
                : statusChipStyle(AppTheme.NEUTRAL_BG, AppTheme.NEUTRAL_DARK));

        HBox chipRow = new HBox(AppTheme.SPACING_SM, roleChip, statusChip);

        VBox nameBox = new VBox(4, name, email, chipRow);
        HBox topRow = new HBox(AppTheme.SPACING_LG, avatar, nameBox);
        topRow.setAlignment(Pos.CENTER_LEFT);
        detailPane.getChildren().add(topRow);

        // ── Stats row: last login + today count + total in vault ──
        HBox stats = new HBox(AppTheme.SPACING_LG);
        stats.getChildren().addAll(
                statBox("Today's actions", String.valueOf(countActionsForUser(user.getUsername())),
                        FontAwesomeSolid.BOLT, AppTheme.PRIMARY),
                statBox("Last login", formatInstant(user.getLastLoginAt()),
                        FontAwesomeSolid.SIGN_IN_ALT, AppTheme.SUCCESS),
                statBox("Created", formatInstant(user.getCreatedAt()),
                        FontAwesomeSolid.CALENDAR_PLUS, AppTheme.NEUTRAL)
        );
        detailPane.getChildren().add(stats);

        // ── Recent actions ──
        HBox recentHeaderRow = new HBox(AppTheme.SPACING_SM);
        recentHeaderRow.setAlignment(Pos.CENTER_LEFT);
        Label recentHeader = new Label("Recent activity (today)");
        recentHeader.setStyle("-fx-font-size: 12px; -fx-font-weight: 700; -fx-text-fill: " + AppTheme.TEXT_PRIMARY + ";");
        Region recentSpacer = new Region();
        HBox.setHgrow(recentSpacer, Priority.ALWAYS);
        Button viewAllOps = new Button("View all operations");
        viewAllOps.setGraphic(icon(FontAwesomeSolid.LIST_UL, 10));
        viewAllOps.setTooltip(new Tooltip(
                "Open the full audit log pre-filtered to this user's actions"));
        StyleUtils.applyGhostButton(viewAllOps);
        viewAllOps.setOnAction(e ->
                new AuditLogViewerDialog(stage, user.getUsername()).show());
        recentHeaderRow.getChildren().addAll(recentHeader, recentSpacer, viewAllOps);
        detailPane.getChildren().add(recentHeaderRow);

        VBox recent = new VBox(2);
        List<AuditLogger.AuditEntry> userEntries = todayEntries.stream()
                .filter(e -> user.getUsername() != null && user.getUsername().equals(e.getUsername()))
                .sorted((a, b) -> b.getTimestamp().compareTo(a.getTimestamp()))
                .limit(10)
                .toList();

        if (userEntries.isEmpty()) {
            Label empty = new Label("No activity today.");
            empty.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.TEXT_TERTIARY + "; -fx-font-style: italic;");
            recent.getChildren().add(empty);
        } else {
            for (AuditLogger.AuditEntry e : userEntries) {
                recent.getChildren().add(buildActionRow(e));
            }
        }
        detailPane.getChildren().add(recent);

        // ── Admin actions ──
        Label actionsHeader = new Label("Admin actions");
        actionsHeader.setStyle("-fx-font-size: 12px; -fx-font-weight: 700; -fx-text-fill: " + AppTheme.TEXT_PRIMARY + ";");
        detailPane.getChildren().add(actionsHeader);

        Button suspendBtn = new Button(user.isActive() ? "Suspend user" : "Reactivate user");
        suspendBtn.setGraphic(icon(user.isActive() ? FontAwesomeSolid.USER_SLASH : FontAwesomeSolid.USER_CHECK, 10));
        if (user.isActive()) {
            StyleUtils.applyDangerButton(suspendBtn);
        } else {
            StyleUtils.applySuccessButton(suspendBtn);
        }
        suspendBtn.setOnAction(e -> toggleSuspend(user));
        // Can't suspend yourself
        if (user.getUsername() != null
                && user.getUsername().equals(UserSession.getInstance().getUsername())) {
            suspendBtn.setDisable(true);
            suspendBtn.setTooltip(new Tooltip("You can't suspend your own account"));
        }

        Button resetPwdBtn = new Button("Reset password");
        resetPwdBtn.setGraphic(icon(FontAwesomeSolid.KEY, 10));
        StyleUtils.applySecondaryButton(resetPwdBtn);
        resetPwdBtn.setOnAction(e -> resetPassword(user));

        Button viewWsBtn = new Button("View workspace");
        viewWsBtn.setGraphic(icon(FontAwesomeSolid.FOLDER_OPEN, 10));
        StyleUtils.applyGhostButton(viewWsBtn);
        viewWsBtn.setTooltip(new Tooltip("Read-only view of this user's private workspace (audited)"));
        viewWsBtn.setOnAction(e -> viewWorkspace(user));

        // Force logout — writes a revocation file; target client polls every
        // 30s and auto-logs-out. Only useful when the user has a fresh heartbeat.
        SessionHeartbeat hb = onlineByUser.get(user.getUsername());
        boolean isOnline = hb != null && hb.isFresh(SessionHeartbeatService.STALENESS_SECONDS);
        Button forceLogoutBtn = new Button(isOnline ? "Force logout" : "Force logout (offline)");
        forceLogoutBtn.setGraphic(icon(FontAwesomeSolid.SIGN_OUT_ALT, 10));
        if (isOnline) {
            StyleUtils.applyDangerButton(forceLogoutBtn);
            forceLogoutBtn.setTooltip(new Tooltip("Revoke this user's active session(s). "
                    + "They will be logged out on their next heartbeat tick (≤30s)."));
        } else {
            StyleUtils.applyGhostButton(forceLogoutBtn);
            forceLogoutBtn.setDisable(true);
            forceLogoutBtn.setTooltip(new Tooltip("User is not currently online"));
        }
        forceLogoutBtn.setOnAction(e -> forceLogout(user));
        // Can't log yourself out
        if (user.getUsername() != null
                && user.getUsername().equals(UserSession.getInstance().getUsername())) {
            forceLogoutBtn.setDisable(true);
            forceLogoutBtn.setTooltip(new Tooltip("You can't force-logout your own session"));
        }

        // Act as user — impersonation mode. Admin "becomes" this user's context
        // for their session. Every action is audited as "admin acting as user".
        Button actAsBtn = new Button("Act as user");
        actAsBtn.setGraphic(icon(FontAwesomeSolid.USER_SECRET, 10));
        StyleUtils.applyAccentButton(actAsBtn);
        actAsBtn.setTooltip(new Tooltip(
                "Enter impersonation mode. Load this user's workspace and perform actions on their behalf. "
                + "A banner will persist until you exit. All actions are audited with both your and their names."));
        actAsBtn.setOnAction(e -> startImpersonation(user));
        // Self-check and admin-only gating
        if (user.getUsername() != null
                && user.getUsername().equals(UserSession.getInstance().getUsername())) {
            actAsBtn.setDisable(true);
            actAsBtn.setTooltip(new Tooltip("You can't impersonate yourself"));
        }
        if (com.agency.mtacontrol.security.ImpersonationContext.get().isActive()) {
            actAsBtn.setDisable(true);
            actAsBtn.setTooltip(new Tooltip("Exit current impersonation first"));
        }

        HBox actionsRow = new HBox(AppTheme.SPACING_SM, actAsBtn, suspendBtn, resetPwdBtn, viewWsBtn, forceLogoutBtn);
        actionsRow.setAlignment(Pos.CENTER_LEFT);
        detailPane.getChildren().add(actionsRow);

        // Warning about cross-machine force-logout gap
        Label note = new Label("Note: suspending a user prevents future logins. "
                + "If they have an active session on another machine, revocation takes effect on their next re-auth.");
        note.setWrapText(true);
        note.setStyle("-fx-font-size: 10px; -fx-text-fill: " + AppTheme.TEXT_TERTIARY + "; -fx-font-style: italic;");
        detailPane.getChildren().add(note);
    }

    private HBox buildActionRow(AuditLogger.AuditEntry e) {
        Label time = new Label(formatRelative(e.getTimestamp()));
        time.setMinWidth(60);
        time.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.TEXT_TERTIARY + ";");

        Label action = new Label(e.getAction() != null ? e.getAction().replace('_', ' ') : "");
        action.setMinWidth(140);
        action.setStyle("-fx-font-size: 11px; -fx-font-weight: 600;");

        Label details = new Label(e.getDetails() != null ? e.getDetails() : "");
        details.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.TEXT_SECONDARY + ";");
        if (e.getDetails() != null && e.getDetails().length() > 80) {
            details.setTooltip(new Tooltip(e.getDetails()));
        }

        HBox row = new HBox(AppTheme.SPACING_SM, time, action, details);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(2, 0, 2, 0));
        return row;
    }

    // ──────────────── Admin actions ────────────────

    private void toggleSuspend(User user) {
        if (user.isActive()) {
            Alert confirm = new Alert(Alert.AlertType.CONFIRMATION,
                    "Suspend user '" + user.getUsername() + "'?\n\n"
                    + "They won't be able to log in until reactivated.\n"
                    + "Active sessions on other machines persist until next re-auth.",
                    ButtonType.CANCEL, new ButtonType("Suspend", ButtonBar.ButtonData.YES));
            confirm.setTitle("Suspend user");
            confirm.setHeaderText(null);
            confirm.showAndWait().ifPresent(bt -> {
                if (bt.getButtonData() == ButtonBar.ButtonData.YES) {
                    try {
                        userService.deactivateUser(user.getId());
                        String admin = UserSession.getInstance().getUsername();
                        UserSession.getInstance().audit(UserSession.AuditAction.USER_SUSPEND,
                                "Suspended user '" + user.getUsername() + "'");
                        com.agency.mtacontrol.service.notifications.UserNotificationService.get().notify(
                                com.agency.mtacontrol.model.UserNotification.Type.ACCOUNT_ACTION,
                                com.agency.mtacontrol.model.UserNotification.Severity.CRITICAL,
                                user.getUsername(), admin,
                                "Your account was suspended by " + admin,
                                "You cannot log in until reactivated by an administrator.");
                        ToastNotification.success("Suspended '" + user.getUsername() + "'");
                        refreshAll();
                    } catch (Exception ex) {
                        ToastNotification.error("Suspend failed: " + ex.getMessage());
                    }
                }
            });
        } else {
            try {
                user.setActive(true);
                userService.updateUser(user);
                String admin = UserSession.getInstance().getUsername();
                UserSession.getInstance().audit(UserSession.AuditAction.USER_REACTIVATE,
                        "Reactivated user '" + user.getUsername() + "'");
                com.agency.mtacontrol.service.notifications.UserNotificationService.get().notify(
                        com.agency.mtacontrol.model.UserNotification.Type.ACCOUNT_ACTION,
                        com.agency.mtacontrol.model.UserNotification.Severity.INFO,
                        user.getUsername(), admin,
                        "Your account was reactivated by " + admin,
                        "You can now log in again.");
                ToastNotification.success("Reactivated '" + user.getUsername() + "'");
                refreshAll();
            } catch (Exception ex) {
                ToastNotification.error("Reactivate failed: " + ex.getMessage());
            }
        }
    }

    private void resetPassword(User user) {
        Dialog<char[]> dialog = new Dialog<>();
        dialog.setTitle("Reset password");
        dialog.setHeaderText("Set a new password for '" + user.getUsername() + "'");
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.CANCEL,
                new ButtonType("Reset", ButtonBar.ButtonData.OK_DONE));

        PasswordField pwd = new PasswordField();
        pwd.setPromptText("New password (min 8 chars)");
        StyleUtils.applyTextField(pwd);

        VBox content = new VBox(AppTheme.SPACING_SM,
                new Label("The user will need this new password to log in."), pwd);
        content.setPadding(new Insets(10));
        dialog.getDialogPane().setContent(content);

        dialog.setResultConverter(btn -> {
            if (btn != null && btn.getButtonData() == ButtonBar.ButtonData.OK_DONE
                    && pwd.getText() != null && pwd.getText().length() >= 8) {
                return pwd.getText().toCharArray();
            }
            return null;
        });

        dialog.showAndWait().ifPresent(newPwd -> {
            try {
                userService.changeUserPassword(user.getId(), newPwd);
                String admin = UserSession.getInstance().getUsername();
                UserSession.getInstance().audit(UserSession.AuditAction.USER_PASSWORD_RESET,
                        "Reset password for '" + user.getUsername() + "'");
                com.agency.mtacontrol.service.notifications.UserNotificationService.get().notify(
                        com.agency.mtacontrol.model.UserNotification.Type.PASSWORD_RESET,
                        com.agency.mtacontrol.model.UserNotification.Severity.WARNING,
                        user.getUsername(), admin,
                        "Your password was reset by " + admin,
                        "If this wasn't expected, contact the administrator immediately.");
                ToastNotification.success("Password reset for '" + user.getUsername() + "'");
            } catch (Exception ex) {
                ToastNotification.error("Reset failed: " + ex.getMessage());
            }
        });
    }

    private void startImpersonation(User user) {
        Dialog<String> reasonDialog = new Dialog<>();
        reasonDialog.setTitle("Act as user");
        reasonDialog.setHeaderText("Start acting on behalf of '" + user.getUsername() + "'");
        reasonDialog.getDialogPane().getButtonTypes().addAll(ButtonType.CANCEL,
                new ButtonType("Start impersonation", ButtonBar.ButtonData.OK_DONE));

        Label warn = new Label(
                "Every action you take while impersonating will be audited with both "
                + "your name and theirs. The banner at the top of the app will persist "
                + "until you exit. Their private workspace (wizard drafts, timing defaults) "
                + "will be loaded.");
        warn.setWrapText(true);
        warn.setStyle("-fx-font-size: 12px; -fx-text-fill: " + AppTheme.TEXT_SECONDARY + ";");

        Label reasonLabel = new Label("Reason (required, shown in audit log):");
        reasonLabel.setStyle("-fx-font-size: 11px; -fx-font-weight: 600; -fx-text-fill: " + AppTheme.TEXT_PRIMARY + ";");

        javafx.scene.control.TextField reason = new javafx.scene.control.TextField();
        reason.setPromptText("e.g. Reproducing a bug they reported");
        StyleUtils.applyTextField(reason);

        VBox content = new VBox(AppTheme.SPACING_SM, warn, reasonLabel, reason);
        content.setPadding(new Insets(10));
        content.setPrefWidth(460);
        reasonDialog.getDialogPane().setContent(content);

        javafx.scene.Node okBtn = reasonDialog.getDialogPane().lookupButton(
                reasonDialog.getDialogPane().getButtonTypes().stream()
                        .filter(bt -> bt.getButtonData() == ButtonBar.ButtonData.OK_DONE)
                        .findFirst().orElseThrow());
        okBtn.setDisable(true);
        reason.textProperty().addListener((o, a, b) ->
                okBtn.setDisable(b == null || b.trim().length() < 3));

        reasonDialog.setResultConverter(btn -> {
            if (btn != null && btn.getButtonData() == ButtonBar.ButtonData.OK_DONE) {
                return reason.getText().trim();
            }
            return null;
        });

        reasonDialog.showAndWait().ifPresent(providedReason -> {
            String admin = UserSession.getInstance().getUsername();

            // Serialize concurrent impersonations of the same target user
            // across admins. Two admins acting-as the same user at the
            // same time is confusing and could race on workspace saves.
            com.agency.mtacontrol.service.sync.ResourceLockService.Lease lease = null;
            if (com.agency.mtacontrol.service.sync.PersonalFileSyncHook.isEnabled()) {
                lease = com.agency.mtacontrol.ui.components.diagnostics.LockedEditGuard
                        .acquireOrPrompt(stage,
                                "impersonate:" + user.getUsername(),
                                600,
                                "impersonation of " + user.getUsername());
                if (lease == null) return;
            }
            boolean ok = com.agency.mtacontrol.security.ImpersonationContext.get()
                    .start(admin, user.getUsername(), providedReason);
            if (ok) {
                // Audit stream entry so the team (and the target user)
                // sees the impersonation start.
                try {
                    com.agency.mtacontrol.service.sync.ActivityStreamService.recordEvent(
                            "audit.admin.impersonation.start",
                            user.getUsername(),
                            java.util.Map.of("reason", providedReason));
                } catch (Throwable ignored) {}
                ToastNotification.success("Now acting as '" + user.getUsername() + "'");
                stage.close(); // close dashboard so admin uses the app as that user
                // Note: the impersonation lease is intentionally NOT
                // released here — it lives until impersonation ends.
                // The session-end path releases it via liveLeases().
            } else {
                if (lease != null) lease.release();
                ToastNotification.error("Could not start impersonation");
            }
        });
    }

    private void forceLogout(User user) {
        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION,
                "Force '" + user.getUsername() + "' to log out?\n\n"
                + "They will be signed out within 30s (on their next heartbeat tick).\n"
                + "Any unsaved work in their app will be lost.",
                ButtonType.CANCEL,
                new ButtonType("Force logout", ButtonBar.ButtonData.YES));
        confirm.setTitle("Force logout");
        confirm.setHeaderText(null);
        confirm.showAndWait().ifPresent(bt -> {
            if (bt.getButtonData() == ButtonBar.ButtonData.YES) {
                try {
                    sessionRegistry.revoke(user.getUsername(), null);
                    String admin = UserSession.getInstance().getUsername();
                    UserSession.getInstance().audit(
                            UserSession.AuditAction.USER_SUSPEND,
                            "Force-logged-out '" + user.getUsername() + "'");
                    com.agency.mtacontrol.service.notifications.UserNotificationService.get().notify(
                            com.agency.mtacontrol.model.UserNotification.Type.SESSION_REVOKED,
                            com.agency.mtacontrol.model.UserNotification.Severity.WARNING,
                            user.getUsername(), admin,
                            "Your session was revoked by " + admin,
                            "You were forcibly logged out from all active sessions.");
                    ToastNotification.success("Revocation issued — '" + user.getUsername()
                            + "' will log out within 30s");
                    refreshAll();
                } catch (Exception ex) {
                    ToastNotification.error("Force-logout failed: " + ex.getMessage());
                }
            }
        });
    }

    private void viewWorkspace(User user) {
        // Audit FIRST — this is a privileged read that users should know about
        String admin = UserSession.getInstance().getUsername();
        UserSession.getInstance().audit(UserSession.AuditAction.VIEW_OTHER_WORKSPACE,
                "Admin viewed workspace of '" + user.getUsername() + "'");
        // Notify the subject — transparency: they see this in their inbox on next login
        com.agency.mtacontrol.service.notifications.UserNotificationService.get().notify(
                com.agency.mtacontrol.model.UserNotification.Type.WORKSPACE_ACCESSED,
                com.agency.mtacontrol.model.UserNotification.Severity.INFO,
                user.getUsername(), admin,
                admin + " viewed your workspace",
                "Admin opened a read-only view of your private wizard state.");

        var ws = vaultService.loadUserWorkspace(user.getUsername());
        if (ws == null) {
            ToastNotification.info(user.getUsername() + " has no workspace file yet");
            return;
        }

        Alert info = new Alert(Alert.AlertType.INFORMATION);
        info.setTitle("Workspace of " + user.getUsername());
        info.setHeaderText("Private wizard state (read-only)");
        info.setResizable(true);

        String spfPresetNames = summarizePresetNames(ws.getSpfGroupPresets());
        String rdnsPresetNames = summarizePresetNames(ws.getRdnsGroupPresets());
        String spfDmarcPresetNames = summarizePresetNames(ws.getSpfDmarcDialogPresets());

        String content = "Revision: " + ws.getRevision() + "\n"
                + "Last modified: " + (ws.getLastModifiedAt() != null ? ws.getLastModifiedAt() : "—") + "\n"
                + "Created: " + (ws.getCreatedAt() != null ? ws.getCreatedAt() : "—") + "\n\n"
                + "Renewal settings:\n"
                + "  · Max concurrent: " + ws.getRenewalMaxConcurrentOps() + "\n"
                + "  · Batch delay: " + ws.getRenewalBatchDelaySeconds() + "s\n"
                + "  · Release wait: " + ws.getRenewalReleaseWaitSeconds() + "s\n"
                + "  · Retry: " + ws.getRenewalRetryAttempts() + "× / " + ws.getRenewalRetryDelaySeconds() + "s\n\n"
                + "Wizard drafts:\n"
                + "  · RDNS: " + (ws.getSavedRdnsGroups() != null && !ws.getSavedRdnsGroups().isBlank()
                        ? "yes (JSON, " + ws.getSavedRdnsGroups().length() + " chars)" : "none") + "\n"
                + "  · SPF: " + (ws.getSavedSpfGroups() != null && !ws.getSavedSpfGroups().isBlank()
                        ? "yes (JSON, " + ws.getSavedSpfGroups().length() + " chars)" : "none") + "\n\n"
                + "Named presets:\n"
                + "  · SPF presets (" + ws.getSpfGroupPresets().size() + "): " + spfPresetNames + "\n"
                + "  · RDNS presets (" + ws.getRdnsGroupPresets().size() + "): " + rdnsPresetNames + "\n"
                + "  · SPF/DMARC dialog presets (" + ws.getSpfDmarcDialogPresets().size() + "): "
                + spfDmarcPresetNames;
        info.setContentText(content);
        info.showAndWait();
    }

    private static String summarizePresetNames(java.util.Map<String, String> map) {
        if (map == null || map.isEmpty()) return "—";
        java.util.List<String> names = new java.util.ArrayList<>(map.keySet());
        int shown = Math.min(names.size(), 6);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < shown; i++) {
            if (i > 0) sb.append(", ");
            sb.append(names.get(i));
        }
        if (names.size() > shown) sb.append(", … +").append(names.size() - shown).append(" more");
        return sb.toString();
    }

    // ──────────────── Helpers ────────────────

    private long countActionsForUser(String username) {
        if (username == null) return 0;
        return todayEntries.stream()
                .filter(e -> username.equals(e.getUsername()))
                .count();
    }

    private VBox statBox(String label, String value, FontAwesomeSolid iconType, String color) {
        FontIcon icon = new FontIcon(iconType);
        icon.setIconSize(14);
        try { icon.setIconColor(javafx.scene.paint.Color.web(color)); } catch (Exception ignored) {}

        Label valueLabel = new Label(value);
        valueLabel.setStyle("-fx-font-size: 16px; -fx-font-weight: 700; -fx-text-fill: " + AppTheme.TEXT_PRIMARY + ";");

        Label captionLabel = new Label(label);
        captionLabel.setStyle("-fx-font-size: 10px; -fx-text-fill: " + AppTheme.TEXT_TERTIARY + "; -fx-font-weight: 600;");

        HBox topRow = new HBox(AppTheme.SPACING_XS, icon, valueLabel);
        topRow.setAlignment(Pos.CENTER_LEFT);

        VBox box = new VBox(2, topRow, captionLabel);
        box.setPadding(new Insets(10, 14, 10, 14));
        box.setStyle("-fx-background-color: " + AppTheme.BG_PRIMARY + "; "
                + "-fx-border-color: " + AppTheme.BORDER + "; "
                + "-fx-border-radius: " + AppTheme.RADIUS_MD + "; "
                + "-fx-background-radius: " + AppTheme.RADIUS_MD + ";");
        return box;
    }

    private static String formatInstant(Instant ts) {
        return ts == null ? "—" : DT_FMT.format(ts);
    }

    private static String formatRelative(Instant ts) {
        if (ts == null) return "";
        Duration d = Duration.between(ts, Instant.now());
        long sec = d.getSeconds();
        if (sec < 60) return sec + "s ago";
        if (sec < 3600) return (sec / 60) + "m ago";
        if (sec < 86400) return (sec / 3600) + "h ago";
        return DT_FMT.format(ts);
    }

    /** Short form for tooltips: "5s" / "3m" / "2h" / "4d". */
    private static String formatRelativeSmall(Instant ts) {
        if (ts == null) return "";
        Duration d = Duration.between(ts, Instant.now());
        long sec = d.getSeconds();
        if (sec < 60) return sec + "s";
        if (sec < 3600) return (sec / 60) + "m";
        if (sec < 86400) return (sec / 3600) + "h";
        return (sec / 86400) + "d";
    }

    private static String userColor(String username) {
        if (username == null) return AppTheme.NEUTRAL;
        String[] palette = { AppTheme.PRIMARY, AppTheme.SUCCESS, AppTheme.WARNING,
                AppTheme.INFO, AppTheme.ACCENT, AppTheme.TEAL };
        return palette[Math.abs(username.hashCode()) % palette.length];
    }

    private static String roleChipStyle(User.Role role) {
        String bg, fg;
        if (role == User.Role.ADMIN) { bg = AppTheme.DANGER_BG; fg = AppTheme.DANGER_DARK; }
        else if (role == User.Role.OPERATOR) { bg = AppTheme.INFO_BG; fg = AppTheme.PRIMARY_HOVER; }
        else { bg = AppTheme.NEUTRAL_BG; fg = AppTheme.NEUTRAL_DARK; }
        return "-fx-background-color: " + bg + "; -fx-text-fill: " + fg + "; "
                + "-fx-background-radius: 10; -fx-padding: 1 8; "
                + "-fx-font-size: 9px; -fx-font-weight: 700;";
    }

    private static String statusChipStyle(String bg, String fg) {
        return "-fx-background-color: " + bg + "; -fx-text-fill: " + fg + "; "
                + "-fx-background-radius: 10; -fx-padding: 1 8; "
                + "-fx-font-size: 9px; -fx-font-weight: 700;";
    }

    private static FontIcon icon(FontAwesomeSolid type, int size) {
        FontIcon i = new FontIcon(type);
        i.setIconSize(size);
        return i;
    }
}
