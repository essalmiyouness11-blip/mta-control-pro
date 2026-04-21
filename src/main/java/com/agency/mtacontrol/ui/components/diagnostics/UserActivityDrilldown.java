package com.agency.mtacontrol.ui.components.diagnostics;

import com.agency.mtacontrol.security.AuditLogger;
import com.agency.mtacontrol.security.CrossMachineAuditSync;
import com.agency.mtacontrol.ui.components.BaseDialog;
import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * "What has user X been up to?" — click a username anywhere in Team Activity
 * to open this modal. Shows the selected user's activity for the last 7 days:
 * counts by action, success/failure mix, last-active timestamp, and a full
 * chronological feed.
 */
public class UserActivityDrilldown extends BaseDialog<Void> {

    private static final DateTimeFormatter TIME =
            DateTimeFormatter.ofPattern("MMM d  HH:mm:ss").withZone(ZoneId.systemDefault());

    private final String username;
    private final Label summaryLabel = new Label("Loading…");
    private final ObservableList<AuditLogger.AuditEntry> entries = FXCollections.observableArrayList();
    private final Label statStartedLabel = bigStat("—", AppTheme.INFO);
    private final Label statCompletedLabel = bigStat("—", AppTheme.SUCCESS);
    private final Label statFailedLabel = bigStat("—", AppTheme.DANGER);
    private final Label statActionsLabel = bigStat("—", AppTheme.PRIMARY);
    private final Label lastActiveLabel = new Label("—");
    private final VBox topActionsBox = new VBox(4);

    public UserActivityDrilldown(String username) {
        super("User Activity · " + username, FontAwesomeSolid.USER_COG, DialogType.DEFAULT);
        this.username = username;

        setHeaderDescription("Last 7 days of activity for " + username);
        setResponsiveSize(0.65, 0.75, 780, 1200, 520, 820);
        setResultConverter(btn -> null);

        addContent(buildContent());

        Button close = new Button("Close");
        styleSecondaryButton(close);
        close.setOnAction(e -> close());
        setFooterButtons(close);

        loadAsync();
    }

    private Node buildContent() {
        VBox root = new VBox(12);
        root.setPadding(new Insets(12, 16, 12, 16));

        // Profile strip: avatar + name + role chip + last active
        Circle avatar = new Circle(18);
        avatar.setFill(Color.web(userColor(username)));
        Label initial = new Label(username == null || username.isEmpty()
                ? "?" : username.substring(0, 1).toUpperCase());
        initial.setStyle("-fx-text-fill: white; -fx-font-size: 14px; -fx-font-weight: 700;");
        javafx.scene.layout.StackPane avatarStack = new javafx.scene.layout.StackPane(avatar, initial);

        Label name = new Label(username != null ? username : "(unknown)");
        name.setStyle("-fx-font-size: 16px; -fx-font-weight: 700; -fx-text-fill: " + AppTheme.textPrimary() + ";");
        lastActiveLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.textSecondary() + ";");
        VBox nameCol = new VBox(2, name, lastActiveLabel);
        nameCol.setAlignment(Pos.CENTER_LEFT);

        HBox profile = new HBox(12, avatarStack, nameCol);
        profile.setAlignment(Pos.CENTER_LEFT);
        profile.setPadding(new Insets(0, 0, 4, 0));

        // Stat cards
        HBox stats = new HBox(10,
                statCard("Ops started", statStartedLabel, FontAwesomeSolid.BOLT, AppTheme.INFO),
                statCard("Completed", statCompletedLabel, FontAwesomeSolid.CHECK_CIRCLE, AppTheme.SUCCESS),
                statCard("Failed", statFailedLabel, FontAwesomeSolid.TIMES_CIRCLE, AppTheme.DANGER),
                statCard("Total actions", statActionsLabel, FontAwesomeSolid.HISTORY, AppTheme.PRIMARY));

        // Top actions panel
        Label topActionsTitle = sectionTitle("Top actions (7d)");
        VBox topActionsPanel = new VBox(6, topActionsTitle, topActionsBox);
        topActionsPanel.setPadding(new Insets(10));
        topActionsPanel.setStyle(panelStyle());

        // Feed table
        Label feedTitle = sectionTitle("Activity feed");
        TableView<AuditLogger.AuditEntry> table = new TableView<>(entries);
        table.setPlaceholder(new Label("No activity in the last 7 days"));
        VBox.setVgrow(table, Priority.ALWAYS);
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_SUBSEQUENT_COLUMNS);

        TableColumn<AuditLogger.AuditEntry, Instant> timeCol = new TableColumn<>("When");
        timeCol.setCellValueFactory(c -> new javafx.beans.property.SimpleObjectProperty<>(c.getValue().getTimestamp()));
        timeCol.setCellFactory(col -> new TableCell<>() {
            @Override protected void updateItem(Instant ts, boolean empty) {
                super.updateItem(ts, empty);
                setText(empty || ts == null ? null : TIME.format(ts));
                setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.textSecondary() + ";");
            }
        });
        timeCol.setPrefWidth(150);

        TableColumn<AuditLogger.AuditEntry, String> actionCol = new TableColumn<>("Action");
        actionCol.setCellValueFactory(c -> new javafx.beans.property.SimpleStringProperty(
                c.getValue().getAction() == null ? "" : c.getValue().getAction().replace('_', ' ')));
        actionCol.setPrefWidth(170);
        actionCol.setCellFactory(col -> new TableCell<>() {
            @Override protected void updateItem(String v, boolean empty) {
                super.updateItem(v, empty);
                if (empty || v == null) { setText(null); setStyle(""); return; }
                setText(v);
                AuditLogger.AuditEntry row = getTableView().getItems().get(getIndex());
                setStyle("-fx-font-size: 11px; -fx-font-weight: 600; -fx-text-fill: "
                        + actionColor(row.getAction()) + ";");
            }
        });

        TableColumn<AuditLogger.AuditEntry, String> detailsCol = new TableColumn<>("Details");
        detailsCol.setCellValueFactory(c -> new javafx.beans.property.SimpleStringProperty(
                c.getValue().getDetails() != null ? c.getValue().getDetails() : ""));
        detailsCol.setCellFactory(col -> new TableCell<>() {
            @Override protected void updateItem(String v, boolean empty) {
                super.updateItem(v, empty);
                setText(empty ? null : v);
                if (v != null && !v.isEmpty()) setTooltip(new Tooltip(v));
                setStyle("-fx-font-size: 11px;");
            }
        });

        table.getColumns().addAll(timeCol, actionCol, detailsCol);

        summaryLabel.setStyle("-fx-font-size: 10px; -fx-text-fill: " + AppTheme.textTertiary() + ";");

        root.getChildren().addAll(profile, stats, topActionsPanel, feedTitle, table, summaryLabel);
        return root;
    }

    private void loadAsync() {
        com.agency.mtacontrol.service.ThreadPoolManager.get().ioPool().execute(() -> {
            List<AuditLogger.AuditEntry> recent;
            try {
                recent = CrossMachineAuditSync.get().getAllRecentEntries(2000, 7);
            } catch (Exception e) {
                recent = List.of();
            }
            final List<AuditLogger.AuditEntry> mine = recent.stream()
                    .filter(e -> username != null && username.equals(e.getUsername()))
                    .sorted((a, b) -> {
                        if (a.getTimestamp() == null) return 1;
                        if (b.getTimestamp() == null) return -1;
                        return b.getTimestamp().compareTo(a.getTimestamp());
                    })
                    .toList();
            Platform.runLater(() -> renderData(mine));
        });
    }

    private void renderData(List<AuditLogger.AuditEntry> mine) {
        entries.setAll(mine);

        long started = mine.stream().filter(e -> "OPERATION_START".equals(e.getAction())).count();
        long completed = mine.stream().filter(e -> "OPERATION_COMPLETE".equals(e.getAction())).count();
        long failed = mine.stream().filter(e -> "OPERATION_FAILED".equals(e.getAction())).count();

        statStartedLabel.setText(Long.toString(started));
        statCompletedLabel.setText(Long.toString(completed));
        statFailedLabel.setText(Long.toString(failed));
        statActionsLabel.setText(Long.toString(mine.size()));

        if (!mine.isEmpty() && mine.get(0).getTimestamp() != null) {
            lastActiveLabel.setText("Last active " + timeAgo(mine.get(0).getTimestamp()));
        } else {
            lastActiveLabel.setText("No recent activity");
        }

        topActionsBox.getChildren().clear();
        Map<String, Long> byAction = mine.stream()
                .filter(e -> e.getAction() != null)
                .collect(Collectors.groupingBy(AuditLogger.AuditEntry::getAction, Collectors.counting()));
        byAction.entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                .limit(6)
                .forEach(e -> topActionsBox.getChildren().add(topActionRow(e.getKey(), e.getValue())));
        if (topActionsBox.getChildren().isEmpty()) {
            Label empty = new Label("No actions yet");
            empty.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.textTertiary() + ";");
            topActionsBox.getChildren().add(empty);
        }

        summaryLabel.setText(mine.size() + " entries · " + started + " started · "
                + completed + " completed · " + failed + " failed");
    }

    private HBox topActionRow(String action, long count) {
        Label label = new Label(action.replace('_', ' '));
        label.setStyle("-fx-font-size: 11px; -fx-font-weight: 600; -fx-text-fill: " + actionColor(action) + ";");
        Label countLbl = new Label(Long.toString(count));
        countLbl.setStyle(
                "-fx-font-size: 10px; -fx-font-weight: 700;"
                + "-fx-text-fill: white; -fx-background-color: " + AppTheme.NEUTRAL + ";"
                + "-fx-background-radius: 8; -fx-padding: 1 6 1 6;");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox row = new HBox(8, label, spacer, countLbl);
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    private VBox statCard(String title, Label value, org.kordamp.ikonli.Ikon icon, String color) {
        FontIcon fi = new FontIcon(icon);
        fi.setIconSize(14);
        fi.setIconColor(Color.web(color));
        Label t = new Label(title);
        t.setStyle("-fx-font-size: 10px; -fx-text-transform: uppercase; -fx-letter-spacing: 0.05em;"
                + "-fx-text-fill: " + AppTheme.textSecondary() + ";");
        HBox titleRow = new HBox(6, fi, t);
        titleRow.setAlignment(Pos.CENTER_LEFT);
        VBox card = new VBox(2, titleRow, value);
        card.setPadding(new Insets(8, 12, 8, 12));
        card.setStyle(panelStyle());
        HBox.setHgrow(card, Priority.ALWAYS);
        return card;
    }

    private static Label bigStat(String text, String color) {
        Label l = new Label(text);
        l.setStyle("-fx-font-size: 20px; -fx-font-weight: 700; -fx-text-fill: " + color + ";");
        return l;
    }

    private Label sectionTitle(String text) {
        Label l = new Label(text);
        l.setStyle("-fx-font-size: 11px; -fx-font-weight: 700;"
                + "-fx-text-fill: " + AppTheme.textSecondary() + ";"
                + "-fx-padding: 4 0 2 0;");
        return l;
    }

    private String panelStyle() {
        return "-fx-background-color: " + AppTheme.surface() + ";"
                + "-fx-border-color: " + AppTheme.border() + ";"
                + "-fx-border-width: 1; -fx-border-radius: 6; -fx-background-radius: 6;";
    }

    private static String timeAgo(Instant ts) {
        long sec = Duration.between(ts, Instant.now()).getSeconds();
        if (sec < 60) return sec + "s ago";
        if (sec < 3600) return (sec / 60) + "m ago";
        if (sec < 86400) return (sec / 3600) + "h ago";
        return (sec / 86400) + "d ago";
    }

    private static String actionColor(String action) {
        if (action == null) return AppTheme.textPrimary();
        return switch (action) {
            case "LOGIN", "LOGOUT" -> AppTheme.INFO;
            case "OPERATION_START" -> AppTheme.PRIMARY;
            case "OPERATION_COMPLETE" -> AppTheme.SUCCESS;
            case "OPERATION_FAILED", "PERMISSION_DENIED", "SECURITY_VIOLATION" -> AppTheme.DANGER;
            case "OPERATION_CANCEL" -> AppTheme.WARNING;
            default -> AppTheme.textPrimary();
        };
    }

    private static String userColor(String user) {
        if (user == null || user.isEmpty()) return AppTheme.NEUTRAL;
        int hash = Math.abs(user.hashCode());
        String[] palette = { AppTheme.PRIMARY, AppTheme.INFO, AppTheme.SUCCESS,
                AppTheme.WARNING, AppTheme.DANGER, "#6f42c1", "#e83e8c", "#20c997" };
        return palette[hash % palette.length];
    }
}
