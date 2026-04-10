package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.Timeline;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.util.Duration;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.function.Predicate;

/**
 * Slide-out notification drawer that overlays the right side of the main window.
 *
 * Features:
 * - Slides in from the right edge (250ms ease-out)
 * - Semi-transparent scrim behind drawer (dismisses on click)
 * - Filter by type: All / Success / Info / Warning / Error
 * - "Mark all read" and "Clear all" actions
 * - Relative time display ("5m ago", "2h ago")
 * - Empty state with icon
 * - ESC to close
 *
 * Usage:
 *   NotificationDrawer drawer = new NotificationDrawer();
 *   drawer.show(rootStackPane);
 */
public class NotificationDrawer extends StackPane {

    private static final double DRAWER_WIDTH = 400;
    private static final int ANIM_MS = 250;

    private final VBox drawer;
    private final VBox listContainer;
    private final Label titleLabel;
    private final Label emptyLabel;
    private final ObservableList<ToastNotification.NotificationRecord> allRecords;
    private final FilteredList<ToastNotification.NotificationRecord> filtered;
    private Predicate<ToastNotification.NotificationRecord> currentFilter = r -> true;
    private Pane overlayParent;

    public NotificationDrawer() {
        setMouseTransparent(false);
        setPickOnBounds(true);
        setStyle("-fx-background-color: rgba(0, 0, 0, 0.35);");
        setAlignment(Pos.CENTER_RIGHT);

        // Dismiss on scrim click (not on drawer itself)
        setOnMouseClicked(e -> {
            if (e.getTarget() == this) {
                hide();
            }
        });

        // Load history
        List<ToastNotification.NotificationRecord> history = ToastNotification.getHistoryForCurrentUser();
        allRecords = FXCollections.observableArrayList(history);
        // Reverse so newest is first
        java.util.Collections.reverse(allRecords);
        filtered = new FilteredList<>(allRecords, currentFilter);

        // Build drawer panel
        drawer = new VBox(0);
        drawer.setMinWidth(DRAWER_WIDTH);
        drawer.setMaxWidth(DRAWER_WIDTH);
        drawer.setPrefWidth(DRAWER_WIDTH);
        drawer.getStyleClass().add("bg-surface");
        drawer.setStyle("-fx-effect: dropshadow(gaussian, rgba(0,0,0,0.25), 20, 0, -5, 0);");
        drawer.setMaxHeight(Double.MAX_VALUE);

        // ===== Header =====
        HBox header = new HBox(10);
        header.setPadding(new Insets(16, 20, 14, 20));
        header.setAlignment(Pos.CENTER_LEFT);
        header.getStyleClass().add("dialog-header");

        FontIcon bellIcon = new FontIcon(FontAwesomeSolid.BELL);
        bellIcon.setIconSize(16);
        bellIcon.setIconColor(Color.web(AppTheme.PRIMARY));

        titleLabel = new Label("Notifications");
        titleLabel.getStyleClass().add("label-subtitle");

        Region headerSpacer = new Region();
        HBox.setHgrow(headerSpacer, Priority.ALWAYS);

        Button closeBtn = new Button();
        FontIcon closeIcon = new FontIcon(FontAwesomeSolid.TIMES);
        closeIcon.setIconSize(14);
        closeBtn.setGraphic(closeIcon);
        closeBtn.getStyleClass().addAll("button", "button-icon", "button-ghost");
        closeBtn.setTooltip(new Tooltip("Close (Esc)"));
        closeBtn.setOnAction(e -> hide());

        header.getChildren().addAll(bellIcon, titleLabel, headerSpacer, closeBtn);

        // ===== Filter bar =====
        HBox filterBar = new HBox(6);
        filterBar.setPadding(new Insets(10, 20, 10, 20));
        filterBar.setAlignment(Pos.CENTER_LEFT);
        filterBar.getStyleClass().add("toolbar-container");

        ToggleGroup filterGroup = new ToggleGroup();
        ToggleButton allBtn = createFilterBtn("All", null, filterGroup);
        allBtn.setSelected(true);
        ToggleButton successBtn = createFilterBtn("Success", ToastNotification.Type.SUCCESS, filterGroup);
        ToggleButton infoBtn = createFilterBtn("Info", ToastNotification.Type.INFO, filterGroup);
        ToggleButton warningBtn = createFilterBtn("Warning", ToastNotification.Type.WARNING, filterGroup);
        ToggleButton errorBtn = createFilterBtn("Errors", ToastNotification.Type.ERROR, filterGroup);

        filterBar.getChildren().addAll(allBtn, successBtn, infoBtn, warningBtn, errorBtn);

        // ===== Action bar =====
        HBox actionBar = new HBox(8);
        actionBar.setPadding(new Insets(8, 20, 8, 20));
        actionBar.setAlignment(Pos.CENTER_LEFT);
        actionBar.getStyleClass().add("section-header-bar");

        Label countLabel = new Label();
        countLabel.getStyleClass().add("label-helper");
        updateCountLabel(countLabel);
        filtered.addListener((javafx.collections.ListChangeListener<ToastNotification.NotificationRecord>) c ->
            updateCountLabel(countLabel));

        Region actionSpacer = new Region();
        HBox.setHgrow(actionSpacer, Priority.ALWAYS);

        Button markReadBtn = new Button("Mark all read");
        markReadBtn.getStyleClass().addAll("button", "button-ghost", "button-sm");
        markReadBtn.setOnAction(e -> {
            ToastNotification.markAllRead();
        });

        Button clearBtn = new Button("Clear all");
        clearBtn.getStyleClass().addAll("button", "button-ghost", "button-sm");
        clearBtn.setOnAction(e -> {
            ToastNotification.clearHistory();
            allRecords.clear();
            updateCountLabel(countLabel);
        });

        actionBar.getChildren().addAll(countLabel, actionSpacer, markReadBtn, clearBtn);

        // ===== List container =====
        listContainer = new VBox(0);
        listContainer.setFillWidth(true);

        emptyLabel = new Label();
        emptyLabel.setWrapText(true);
        emptyLabel.setAlignment(Pos.CENTER);
        emptyLabel.setMaxWidth(Double.MAX_VALUE);
        emptyLabel.getStyleClass().add("label-caption");
        emptyLabel.setPadding(new Insets(60, 20, 60, 20));

        ScrollPane scrollPane = new ScrollPane(listContainer);
        scrollPane.setFitToWidth(true);
        scrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scrollPane.getStyleClass().add("scroll-transparent");
        VBox.setVgrow(scrollPane, Priority.ALWAYS);

        drawer.getChildren().addAll(header, filterBar, actionBar, scrollPane);
        getChildren().add(drawer);

        renderList();

        // ESC to close
        setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ESCAPE) {
                hide();
                e.consume();
            }
        });
    }

    private ToggleButton createFilterBtn(String text, ToastNotification.Type type, ToggleGroup group) {
        ToggleButton btn = new ToggleButton(text);
        btn.setToggleGroup(group);
        btn.getStyleClass().addAll("tab-toggle-btn");
        btn.selectedProperty().addListener((obs, old, val) -> {
            if (val) {
                btn.getStyleClass().add("active");
                if (type == null) {
                    currentFilter = r -> true;
                } else {
                    currentFilter = r -> r.type == type;
                }
                filtered.setPredicate(currentFilter);
                renderList();
            } else {
                btn.getStyleClass().remove("active");
            }
        });
        return btn;
    }

    private void updateCountLabel(Label label) {
        int count = filtered.size();
        label.setText(count == 0 ? "No notifications" : count + (count == 1 ? " notification" : " notifications"));
    }

    private void renderList() {
        listContainer.getChildren().clear();
        if (filtered.isEmpty()) {
            VBox emptyBox = new VBox(12);
            emptyBox.setAlignment(Pos.CENTER);
            emptyBox.setPadding(new Insets(60, 20, 60, 20));

            FontIcon emptyIcon = new FontIcon(FontAwesomeSolid.BELL_SLASH);
            emptyIcon.setIconSize(32);
            emptyIcon.setIconColor(Color.web(AppTheme.textTertiary()));

            Label empty = new Label("No notifications yet");
            empty.getStyleClass().add("label-body");

            Label hint = new Label("Notifications will appear here as actions complete");
            hint.getStyleClass().add("label-helper");
            hint.setWrapText(true);
            hint.setMaxWidth(280);
            hint.setAlignment(Pos.CENTER);

            emptyBox.getChildren().addAll(emptyIcon, empty, hint);
            listContainer.getChildren().add(emptyBox);
            return;
        }

        for (ToastNotification.NotificationRecord record : filtered) {
            listContainer.getChildren().add(buildNotificationRow(record));
        }
    }

    private HBox buildNotificationRow(ToastNotification.NotificationRecord record) {
        HBox row = new HBox(12);
        row.setPadding(new Insets(12, 20, 12, 20));
        row.setAlignment(Pos.TOP_LEFT);
        row.setStyle("-fx-border-color: " + AppTheme.border() + "; -fx-border-width: 0 0 1 0;");
        row.setOnMouseEntered(e -> row.setStyle("-fx-background-color: " + AppTheme.bgSecondary() + "; -fx-border-color: " + AppTheme.border() + "; -fx-border-width: 0 0 1 0;"));
        row.setOnMouseExited(e -> row.setStyle("-fx-border-color: " + AppTheme.border() + "; -fx-border-width: 0 0 1 0;"));

        // Type icon circle
        StackPane iconCircle = new StackPane();
        iconCircle.setMinSize(32, 32);
        iconCircle.setMaxSize(32, 32);
        iconCircle.getStyleClass().add("metric-icon-circle");
        iconCircle.getStyleClass().add(iconCircleClass(record.type));

        FontIcon icon = new FontIcon(record.type.getIcon());
        icon.setIconSize(14);
        icon.setIconColor(Color.web(record.type.getColor()));
        iconCircle.getChildren().add(icon);

        // Content
        VBox content = new VBox(4);
        HBox.setHgrow(content, Priority.ALWAYS);

        Label msg = new Label(record.message);
        msg.setWrapText(true);
        msg.setMaxWidth(280);
        msg.getStyleClass().add("label-form-field");

        Label timeLabel = new Label(relativeTime(record.timestamp));
        timeLabel.getStyleClass().add("label-helper");

        content.getChildren().addAll(msg, timeLabel);

        row.getChildren().addAll(iconCircle, content);
        return row;
    }

    private String iconCircleClass(ToastNotification.Type type) {
        return switch (type) {
            case SUCCESS -> "success";
            case ERROR -> "danger";
            case WARNING -> "warning";
            case INFO -> "primary";
        };
    }

    private String relativeTime(LocalDateTime ts) {
        LocalDateTime now = LocalDateTime.now();
        long seconds = ChronoUnit.SECONDS.between(ts, now);
        if (seconds < 60) return "just now";
        long minutes = ChronoUnit.MINUTES.between(ts, now);
        if (minutes < 60) return minutes + "m ago";
        long hours = ChronoUnit.HOURS.between(ts, now);
        if (hours < 24) return hours + "h ago";
        long days = ChronoUnit.DAYS.between(ts, now);
        if (days < 7) return days + "d ago";
        return ts.format(java.time.format.DateTimeFormatter.ofPattern("MMM d, HH:mm"));
    }

    /**
     * Show the drawer overlayed on the given parent pane (typically a root StackPane).
     * Slides in from the right.
     */
    public void show(Pane parent) {
        this.overlayParent = parent;
        if (!parent.getChildren().contains(this)) {
            parent.getChildren().add(this);
        }
        setOpacity(0);
        drawer.setTranslateX(DRAWER_WIDTH);

        Timeline slideIn = new Timeline(
            new KeyFrame(Duration.ZERO,
                new KeyValue(opacityProperty(), 0),
                new KeyValue(drawer.translateXProperty(), DRAWER_WIDTH)),
            new KeyFrame(Duration.millis(ANIM_MS),
                new KeyValue(opacityProperty(), 1, Interpolator.EASE_OUT),
                new KeyValue(drawer.translateXProperty(), 0, Interpolator.EASE_OUT))
        );
        slideIn.play();

        // Focus for ESC handling
        requestFocus();
        setFocusTraversable(true);
    }

    /**
     * Slide out and remove from parent.
     */
    public void hide() {
        Timeline slideOut = new Timeline(
            new KeyFrame(Duration.ZERO,
                new KeyValue(opacityProperty(), 1),
                new KeyValue(drawer.translateXProperty(), 0)),
            new KeyFrame(Duration.millis(ANIM_MS),
                new KeyValue(opacityProperty(), 0, Interpolator.EASE_IN),
                new KeyValue(drawer.translateXProperty(), DRAWER_WIDTH, Interpolator.EASE_IN))
        );
        slideOut.setOnFinished(e -> {
            if (overlayParent != null) {
                overlayParent.getChildren().remove(this);
            }
        });
        slideOut.play();
    }
}
