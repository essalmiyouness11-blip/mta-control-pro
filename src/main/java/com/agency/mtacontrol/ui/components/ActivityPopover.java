package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.security.Role;
import com.agency.mtacontrol.security.UserSession;
import com.agency.mtacontrol.service.OperationManager;
import com.agency.mtacontrol.service.OperationManager.Operation;
import com.agency.mtacontrol.service.OperationManager.OperationStatus;
import com.agency.mtacontrol.service.db.DatabaseService;
import com.agency.mtacontrol.service.db.OperationRepository;
import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.application.Platform;
import javafx.collections.ListChangeListener;
import javafx.geometry.Insets;
import javafx.geometry.Point2D;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.stage.Popup;
import javafx.stage.Window;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;

/**
 * Lightweight glance-and-go activity panel. Replaces the old always-on
 * Activity Center bottom drawer: opens on demand, auto-dismisses, doesn't eat
 * screen space when closed.
 *
 * <p>Two sections: "Running now" and "Recent". Each row is clickable and
 * routes to the full Team Activity page. Bound to
 * {@link OperationManager#getOperationsForCurrentUser()} so admins/users only
 * see ops they're authorized to view.
 */
public class ActivityPopover {

    private static final int RUNNING_MAX = 6;
    private static final int RECENT_MAX = 6;
    private static final int POPOVER_WIDTH = 420;

    private final Popup popup = new Popup();
    private final Runnable onOpenFullActivity;
    private final VBox runningList = new VBox(4);
    private final VBox recentList = new VBox(4);
    private final Label runningEmpty = muted("No operations running");
    private final Label recentEmpty = muted("No recent activity");
    private boolean wired = false;

    public ActivityPopover(Runnable onOpenFullActivity) {
        this.onOpenFullActivity = onOpenFullActivity;
        popup.setAutoHide(true);
        popup.setHideOnEscape(true);
        popup.getContent().add(buildRoot());
    }

    /** Show anchored above the given node, or hide if already showing. */
    public void toggleAnchoredTo(Node anchor) {
        if (popup.isShowing()) { popup.hide(); return; }
        ensureWired();
        refreshLists();
        Window owner = anchor.getScene() != null ? anchor.getScene().getWindow() : null;
        if (owner == null) return;
        Point2D pt = anchor.localToScreen(0, 0);
        if (pt == null) return;
        // Anchor just above the chip (popover floats upward from the status bar).
        double x = Math.max(owner.getX() + 8, pt.getX() - 16);
        double y = pt.getY() - 10;
        // We don't know the popover height yet — JavaFX lays out on show.
        // Use the owner window's bottom minus a reasonable popover height.
        popup.show(owner, x, y - 440);
    }

    private VBox buildRoot() {
        VBox root = new VBox(0);
        root.setPrefWidth(POPOVER_WIDTH);
        root.setMaxWidth(POPOVER_WIDTH);
        root.setStyle(
                "-fx-background-color: " + AppTheme.surface() + ";"
                + "-fx-border-color: " + AppTheme.border() + ";"
                + "-fx-border-width: 1;"
                + "-fx-background-radius: 8;"
                + "-fx-border-radius: 8;"
                + "-fx-effect: dropshadow(gaussian, rgba(0,0,0,0.25), 16, 0.1, 0, 4);");

        root.getChildren().addAll(
                buildHeader(),
                buildSectionHeader("Running now", FontAwesomeSolid.BOLT, AppTheme.INFO),
                wrapScroll(runningList, 170),
                buildSectionHeader("Recent", FontAwesomeSolid.HISTORY, AppTheme.textSecondary()),
                wrapScroll(recentList, 170),
                buildFooter());
        return root;
    }

    private HBox buildHeader() {
        FontIcon icon = new FontIcon(FontAwesomeSolid.STREAM);
        icon.setIconSize(13);
        icon.setIconColor(Color.web(AppTheme.PRIMARY));
        Label title = new Label("Activity");
        title.setStyle("-fx-font-weight: 700; -fx-font-size: 13px; -fx-text-fill: " + AppTheme.textPrimary() + ";");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button close = new Button();
        close.setGraphic(iconNode(FontAwesomeSolid.TIMES, 12, AppTheme.textSecondary()));
        close.setStyle("-fx-background-color: transparent; -fx-padding: 2 6 2 6;");
        close.setOnAction(e -> popup.hide());
        Tooltip.install(close, new Tooltip("Close"));

        HBox header = new HBox(8, icon, title, spacer, close);
        header.setAlignment(Pos.CENTER_LEFT);
        header.setPadding(new Insets(10, 10, 8, 12));
        header.setStyle("-fx-border-color: transparent transparent " + AppTheme.border() + " transparent;"
                + "-fx-border-width: 0 0 1 0;");
        return header;
    }

    private HBox buildSectionHeader(String text, org.kordamp.ikonli.Ikon icon, String color) {
        FontIcon fi = new FontIcon(icon);
        fi.setIconSize(11);
        fi.setIconColor(Color.web(color));
        Label l = new Label(text.toUpperCase());
        l.setStyle("-fx-font-size: 10px; -fx-font-weight: 700; -fx-text-fill: " + AppTheme.textSecondary() + ";"
                + "-fx-letter-spacing: 0.05em;");
        HBox box = new HBox(6, fi, l);
        box.setAlignment(Pos.CENTER_LEFT);
        box.setPadding(new Insets(8, 12, 6, 12));
        return box;
    }

    private ScrollPane wrapScroll(VBox content, double maxHeight) {
        content.setPadding(new Insets(2, 8, 6, 8));
        ScrollPane sp = new ScrollPane(content);
        sp.setFitToWidth(true);
        sp.setMaxHeight(maxHeight);
        sp.setPrefHeight(maxHeight);
        sp.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        sp.setStyle("-fx-background-color: transparent; -fx-background: transparent;");
        return sp;
    }

    private HBox buildFooter() {
        Button viewAll = new Button("View all →");
        viewAll.setStyle(
                "-fx-background-color: transparent;"
                + "-fx-text-fill: " + AppTheme.PRIMARY + ";"
                + "-fx-font-weight: 600;"
                + "-fx-font-size: 12px;"
                + "-fx-padding: 6 8 6 8;");
        viewAll.setOnAction(e -> {
            popup.hide();
            if (onOpenFullActivity != null) onOpenFullActivity.run();
        });

        HBox footer = new HBox(viewAll);
        footer.setAlignment(Pos.CENTER_RIGHT);
        footer.setPadding(new Insets(4, 8, 8, 8));
        footer.setStyle("-fx-border-color: " + AppTheme.border() + " transparent transparent transparent;"
                + "-fx-border-width: 1 0 0 0;");
        return footer;
    }

    private void ensureWired() {
        if (wired) return;
        wired = true;
        // Re-render on every list mutation while the popup is open. Cheap
        // enough for 100-op ceilings; listener self-disables when popup closes.
        OperationManager.getInstance().getOperationsForCurrentUser().addListener(
                (ListChangeListener<Operation>) c -> {
                    if (popup.isShowing()) Platform.runLater(this::refreshLists);
                });
    }

    private void refreshLists() {
        List<Operation> all = OperationManager.getInstance().getOperationsForCurrentUser();

        List<Operation> running = all.stream()
                .filter(op -> op.getStatus() == OperationStatus.RUNNING
                        || op.getStatus() == OperationStatus.PAUSED
                        || op.getStatus() == OperationStatus.PENDING)
                .sorted(Comparator.comparing(Operation::getStartTime).reversed())
                .limit(RUNNING_MAX)
                .toList();

        runningList.getChildren().clear();
        if (running.isEmpty()) {
            runningList.getChildren().add(runningEmpty);
        } else {
            for (Operation op : running) runningList.getChildren().add(buildRow(op, true));
        }

        // Recent section merges in-memory finished ops (fresh from this session)
        // with H2 history (so the popover is useful on first login too).
        recentList.getChildren().clear();
        java.util.LinkedHashMap<String, Node> rowsById = new java.util.LinkedHashMap<>();

        all.stream()
                .filter(Operation::isFinished)
                .sorted(Comparator.comparing(
                        (Operation op) -> op.getEndTime() != null ? op.getEndTime() : op.getStartTime()).reversed())
                .limit(RECENT_MAX)
                .forEach(op -> rowsById.put(op.getId(), buildRow(op, false)));

        try {
            DatabaseService db = DatabaseService.getInstance();
            if (db != null && db.isInitialized()) {
                List<OperationRepository.OperationRecord> history = db.operations().findRecent(RECENT_MAX * 3);
                for (OperationRepository.OperationRecord rec : history) {
                    if (rowsById.size() >= RECENT_MAX) break;
                    if (rec.id == null || rowsById.containsKey(rec.id)) continue;
                    if (!isRecordVisibleToCurrentUser(rec)) continue;
                    rowsById.put(rec.id, buildHistoryRow(rec));
                }
            }
        } catch (Exception ignored) { /* DB unavailable — in-memory only */ }

        if (rowsById.isEmpty()) {
            recentList.getChildren().add(recentEmpty);
        } else {
            recentList.getChildren().addAll(rowsById.values());
        }
    }

    private boolean isRecordVisibleToCurrentUser(OperationRepository.OperationRecord rec) {
        try {
            UserSession s = UserSession.getInstance();
            String me = s.getUsername();
            if (me == null || me.isEmpty()) return true;
            Role r = s.getRole();
            if (r == Role.SUPER_ADMIN || r == Role.ADMIN) return true;
            if (rec.username == null || rec.username.isEmpty()) return true;
            return rec.username.equals(me);
        } catch (Exception e) { return true; }
    }

    private HBox buildRow(Operation op, boolean live) {
        Circle dot = new Circle(4);
        dot.setFill(Color.web(statusColor(op.getStatus())));

        Label name = new Label(op.getName());
        name.setStyle("-fx-font-size: 12px; -fx-text-fill: " + AppTheme.textPrimary() + "; -fx-font-weight: 600;");
        name.setMaxWidth(240);

        Label sub = new Label(subLine(op, live));
        sub.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.textSecondary() + ";");

        VBox textCol = new VBox(1, name, sub);
        textCol.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(textCol, Priority.ALWAYS);

        Label statusChip = new Label(op.getStatus().getDisplayName());
        statusChip.setStyle(
                "-fx-font-size: 10px; -fx-font-weight: 700;"
                + "-fx-text-fill: white;"
                + "-fx-background-color: " + statusColor(op.getStatus()) + ";"
                + "-fx-background-radius: 4;"
                + "-fx-padding: 2 6 2 6;");

        HBox row = new HBox(8, dot, textCol);
        // "Why?" button for failed ops with errors — grouped error breakdown
        if (op.getStatus() == OperationStatus.FAILED && op.hasErrors()) {
            javafx.scene.control.Button why = whyButton(op);
            row.getChildren().add(why);
        }
        row.getChildren().add(statusChip);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(6, 8, 6, 8));
        row.setStyle("-fx-background-radius: 4;");
        row.setOnMouseEntered(e -> row.setStyle(
                "-fx-background-radius: 4; -fx-background-color: " + AppTheme.bgSecondary() + ";"));
        row.setOnMouseExited(e -> row.setStyle("-fx-background-radius: 4;"));
        row.setOnMouseClicked(e -> {
            if (e.getButton() != MouseButton.PRIMARY) return;
            popup.hide();
            if (onOpenFullActivity != null) onOpenFullActivity.run();
        });
        Tooltip.install(row, new Tooltip(op.getName()
                + " — " + op.getStatus().getDisplayName()
                + (op.getMessage() != null && !op.getMessage().isEmpty() ? "\n" + op.getMessage() : "")));
        return row;
    }

    private HBox buildHistoryRow(OperationRepository.OperationRecord rec) {
        OperationStatus status;
        try { status = OperationStatus.valueOf(rec.status); }
        catch (Exception e) { status = OperationStatus.COMPLETED; }

        Circle dot = new Circle(4);
        dot.setFill(Color.web(statusColor(status)));

        Label name = new Label(rec.name != null ? rec.name : "(unnamed)");
        name.setStyle("-fx-font-size: 12px; -fx-text-fill: " + AppTheme.textPrimary() + "; -fx-font-weight: 600;");
        name.setMaxWidth(240);

        StringBuilder sb = new StringBuilder();
        if (rec.username != null && !rec.username.isEmpty()) sb.append(rec.username);
        if (rec.endTime != null) {
            if (sb.length() > 0) sb.append(" · ");
            sb.append(timeAgo(rec.endTime));
        } else if (rec.startTime != null) {
            if (sb.length() > 0) sb.append(" · ");
            sb.append(timeAgo(rec.startTime));
        }
        Label sub = new Label(sb.toString());
        sub.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.textSecondary() + ";");

        VBox textCol = new VBox(1, name, sub);
        textCol.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(textCol, Priority.ALWAYS);

        Label statusChip = new Label(status.getDisplayName());
        statusChip.setStyle(
                "-fx-font-size: 10px; -fx-font-weight: 700;"
                + "-fx-text-fill: white;"
                + "-fx-background-color: " + statusColor(status) + ";"
                + "-fx-background-radius: 4;"
                + "-fx-padding: 2 6 2 6;");

        HBox row = new HBox(8, dot, textCol, statusChip);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(6, 8, 6, 8));
        row.setStyle("-fx-background-radius: 4;");
        row.setOnMouseEntered(e -> row.setStyle(
                "-fx-background-radius: 4; -fx-background-color: " + AppTheme.bgSecondary() + ";"));
        row.setOnMouseExited(e -> row.setStyle("-fx-background-radius: 4;"));
        row.setOnMouseClicked(e -> {
            if (e.getButton() != MouseButton.PRIMARY) return;
            popup.hide();
            if (onOpenFullActivity != null) onOpenFullActivity.run();
        });
        Tooltip.install(row, new Tooltip(
                (rec.name != null ? rec.name : "(unnamed)")
                + " — " + status.getDisplayName()
                + (rec.message != null && !rec.message.isEmpty() ? "\n" + rec.message : "")));
        return row;
    }

    private String subLine(Operation op, boolean live) {
        StringBuilder sb = new StringBuilder();
        if (op.getUsername() != null && !op.getUsername().isEmpty()) {
            sb.append(op.getUsername());
        }
        String duration = op.getDuration();
        if (duration != null && !duration.isEmpty()) {
            if (sb.length() > 0) sb.append(" · ");
            sb.append(duration);
        }
        if (live && op.getTotalItems() > 0) {
            if (sb.length() > 0) sb.append(" · ");
            sb.append(op.getProcessedItems()).append("/").append(op.getTotalItems());
        }
        if (!live && op.getEndTime() != null) {
            if (sb.length() > 0) sb.append(" · ");
            sb.append(timeAgo(op.getEndTime()));
        }
        return sb.toString();
    }

    private javafx.scene.control.Button whyButton(Operation op) {
        javafx.scene.control.Button btn = new javafx.scene.control.Button("Why?");
        btn.setStyle(
                "-fx-background-color: transparent;"
                + "-fx-border-color: " + AppTheme.DANGER + ";"
                + "-fx-border-radius: 3;"
                + "-fx-text-fill: " + AppTheme.DANGER + ";"
                + "-fx-font-size: 10px;"
                + "-fx-font-weight: 700;"
                + "-fx-padding: 1 6 1 6;");
        btn.setOnAction(e -> {
            e.consume();
            showWhyPopup(btn, op);
        });
        return btn;
    }

    private void showWhyPopup(Node anchor, Operation op) {
        // Group errors by normalized message so repeated failures collapse to
        // a single row with a count. Huge help when 40 items fail for the same reason.
        java.util.Map<String, Integer> grouped = new java.util.LinkedHashMap<>();
        for (String err : op.getErrors()) {
            if (err == null) continue;
            String norm = err.length() > 120 ? err.substring(0, 120) + "…" : err;
            grouped.merge(norm, 1, Integer::sum);
        }

        VBox box = new VBox(4);
        box.setPadding(new Insets(10));
        box.setStyle(
                "-fx-background-color: " + AppTheme.surface() + ";"
                + "-fx-border-color: " + AppTheme.border() + ";"
                + "-fx-border-width: 1;"
                + "-fx-background-radius: 6;"
                + "-fx-border-radius: 6;"
                + "-fx-effect: dropshadow(gaussian, rgba(0,0,0,0.25), 12, 0.1, 0, 3);");
        box.setMaxWidth(460);
        box.setPrefWidth(460);

        Label title = new Label("Top failure reasons (" + op.getErrorCount() + " total)");
        title.setStyle("-fx-font-size: 11px; -fx-font-weight: 700; -fx-text-fill: " + AppTheme.DANGER + ";");
        box.getChildren().add(title);

        grouped.entrySet().stream()
                .sorted(java.util.Map.Entry.<String, Integer>comparingByValue().reversed())
                .limit(8)
                .forEach(entry -> {
                    Label count = new Label(String.valueOf(entry.getValue()));
                    count.setStyle(
                            "-fx-font-size: 10px; -fx-font-weight: 700; -fx-text-fill: white;"
                            + "-fx-background-color: " + AppTheme.DANGER + ";"
                            + "-fx-background-radius: 8;"
                            + "-fx-padding: 1 6 1 6; -fx-min-width: 26;");
                    Label msg = new Label(entry.getKey());
                    msg.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.textPrimary() + ";");
                    msg.setWrapText(true);
                    msg.setMaxWidth(400);
                    HBox line = new HBox(8, count, msg);
                    line.setAlignment(Pos.TOP_LEFT);
                    box.getChildren().add(line);
                });
        if (grouped.size() > 8) {
            Label more = new Label("+" + (grouped.size() - 8) + " more reason(s)");
            more.setStyle("-fx-font-size: 10px; -fx-text-fill: " + AppTheme.textTertiary() + ";");
            box.getChildren().add(more);
        }

        javafx.stage.Popup p = new javafx.stage.Popup();
        p.setAutoHide(true);
        p.setHideOnEscape(true);
        p.getContent().add(box);

        javafx.stage.Window w = anchor.getScene() != null ? anchor.getScene().getWindow() : null;
        if (w == null) return;
        javafx.geometry.Point2D pt = anchor.localToScreen(0, 0);
        if (pt == null) return;
        p.show(w, pt.getX() - 200, pt.getY() - 16);
    }

    private static String timeAgo(LocalDateTime when) {
        long sec = Duration.between(when, LocalDateTime.now()).getSeconds();
        if (sec < 60) return sec + "s ago";
        if (sec < 3600) return (sec / 60) + "m ago";
        if (sec < 86400) return (sec / 3600) + "h ago";
        return (sec / 86400) + "d ago";
    }

    private static String statusColor(OperationStatus s) {
        return switch (s) {
            case RUNNING -> AppTheme.INFO;
            case COMPLETED -> AppTheme.SUCCESS;
            case FAILED -> AppTheme.DANGER;
            case CANCELLED -> AppTheme.WARNING;
            case PAUSED -> AppTheme.WARNING;
            case PENDING -> AppTheme.NEUTRAL;
            default -> AppTheme.NEUTRAL;
        };
    }

    private static Label muted(String text) {
        Label l = new Label(text);
        l.setStyle("-fx-font-size: 12px; -fx-text-fill: " + AppTheme.textSecondary() + "; -fx-padding: 8 0 8 0;");
        return l;
    }

    private static FontIcon iconNode(org.kordamp.ikonli.Ikon icon, int size, String color) {
        FontIcon fi = new FontIcon(icon);
        fi.setIconSize(size);
        fi.setIconColor(Color.web(color));
        return fi;
    }
}
