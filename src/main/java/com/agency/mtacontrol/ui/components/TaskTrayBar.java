package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.service.TaskTrayService;
import com.agency.mtacontrol.service.TaskTrayService.TaskTrayItem;
import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.animation.FadeTransition;
import javafx.animation.Interpolator;
import javafx.animation.RotateTransition;
import javafx.animation.Timeline;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.application.Platform;
import javafx.collections.ListChangeListener;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.util.Duration;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import java.util.HashMap;
import java.util.Map;

/**
 * Horizontal "task dock" that renders minimized dialogs and active operations
 * as colored pills. Binds to {@link TaskTrayService} so the pill list updates
 * live as dialogs minimize/restore and operations start/finish.
 *
 * <p>Each pill shows:
 * <ul>
 *   <li>A colored left edge matching its category (if provided)</li>
 *   <li>An icon (spinning for running operations)</li>
 *   <li>Title + subtitle/progress hint</li>
 *   <li>A close/× button on the right</li>
 * </ul>
 *
 * <p>Click the body of a pill to restore the dialog or focus the operation.
 * Click × to close/cancel. Pills fade in when added and fade out when removed.
 */
public class TaskTrayBar extends HBox {

    private final TaskTrayService svc = TaskTrayService.getInstance();
    private final Map<String, StackPane> pillById = new HashMap<>();

    public TaskTrayBar() {
        super(6);
        setAlignment(Pos.CENTER_LEFT);
        setPadding(new Insets(0));
        getStyleClass().add("task-tray-bar");

        // Hidden until items arrive so it doesn't leave dead space in the
        // breadcrumb row.
        setVisible(false);
        setManaged(false);

        // Seed with whatever already exists, then listen for changes.
        for (TaskTrayItem item : svc.getItems()) addPill(item);
        svc.getItems().addListener((ListChangeListener<TaskTrayItem>) c -> {
            while (c.next()) {
                if (c.wasAdded()) {
                    for (TaskTrayItem item : c.getAddedSubList()) addPill(item);
                }
                if (c.wasRemoved()) {
                    for (TaskTrayItem item : c.getRemoved()) removePill(item);
                }
            }
            updateVisibility();
        });
    }

    private void updateVisibility() {
        boolean hasItems = !getChildren().isEmpty();
        setVisible(hasItems);
        setManaged(hasItems);
    }

    // ==================== Pill rendering ====================

    private void addPill(TaskTrayItem item) {
        StackPane pill = buildPill(item);
        pillById.put(item.id, pill);
        Platform.runLater(() -> {
            getChildren().add(pill);
            updateVisibility();
            // Fade in
            pill.setOpacity(0);
            FadeTransition fade = new FadeTransition(Duration.millis(200), pill);
            fade.setFromValue(0);
            fade.setToValue(1);
            fade.play();
        });
    }

    private void removePill(TaskTrayItem item) {
        StackPane pill = pillById.remove(item.id);
        if (pill == null) return;
        Platform.runLater(() -> {
            FadeTransition fade = new FadeTransition(Duration.millis(180), pill);
            fade.setFromValue(pill.getOpacity());
            fade.setToValue(0);
            fade.setOnFinished(e -> {
                getChildren().remove(pill);
                updateVisibility();
            });
            fade.play();
        });
    }

    private StackPane buildPill(TaskTrayItem item) {
        // === Pill background + colored left edge ===
        HBox body = new HBox(8);
        body.setAlignment(Pos.CENTER_LEFT);
        body.setPadding(new Insets(6, 10, 6, 10));
        body.getStyleClass().add("task-tray-pill");

        // Use the item's category color if set; otherwise fall back to primary.
        String color = item.categoryColor != null ? item.categoryColor : AppTheme.PRIMARY;
        body.setStyle(
                "-fx-background-color: derive(" + color + ", 85%); " +
                        "-fx-background-radius: 14; " +
                        "-fx-border-color: " + color + "; " +
                        "-fx-border-radius: 14; " +
                        "-fx-border-width: 0 0 0 3;"
        );

        // === Icon / spinner ===
        StackPane iconSlot = new StackPane();
        iconSlot.setMinSize(16, 16);
        iconSlot.setMaxSize(16, 16);
        FontIcon icon = new FontIcon(item.icon != null ? item.icon : FontAwesomeSolid.WINDOW_MINIMIZE);
        icon.setIconSize(14);
        icon.setIconColor(Color.web(color));
        iconSlot.getChildren().add(icon);

        // For running operations, spin the icon so the user sees something
        // is happening even when there's no determinate progress.
        if (item.source == TaskTrayService.Source.OPERATION) {
            RotateTransition rotate = new RotateTransition(Duration.millis(1800), icon);
            rotate.setByAngle(360);
            rotate.setCycleCount(RotateTransition.INDEFINITE);
            rotate.setInterpolator(Interpolator.LINEAR);
            rotate.play();
        }

        // === Title + subtitle ===
        Label titleLbl = new Label();
        titleLbl.textProperty().bind(item.title);
        titleLbl.setStyle("-fx-font-size: 11px; -fx-font-weight: 700; -fx-text-fill: " + darken(color) + ";");

        Label subLbl = new Label();
        subLbl.textProperty().bind(item.subtitle);
        subLbl.setStyle("-fx-font-size: 10px; -fx-text-fill: " + darken(color) + "; -fx-opacity: 0.7;");
        // Hide subtitle label when it's empty to keep the pill compact.
        subLbl.managedProperty().bind(subLbl.textProperty().isNotEmpty());
        subLbl.visibleProperty().bind(subLbl.textProperty().isNotEmpty());

        javafx.scene.layout.VBox text = new javafx.scene.layout.VBox(0, titleLbl, subLbl);
        text.setAlignment(Pos.CENTER_LEFT);

        // Cap the title at ~160px so a long dialog name doesn't push the rest
        // of the breadcrumb row off-screen. Tooltip shows the full text.
        titleLbl.setMaxWidth(160);
        titleLbl.setEllipsisString("…");
        Tooltip.install(body, new Tooltip() {{
            textProperty().bind(item.title);
        }});

        // === Progress micro-indicator ===
        ProgressIndicator progressBar = new ProgressIndicator();
        progressBar.setMaxSize(12, 12);
        progressBar.setMinSize(12, 12);
        progressBar.setPrefSize(12, 12);
        progressBar.progressProperty().bind(item.progress);
        // Show the indicator when progress is any real value (including -1 for
        // indeterminate). Hide it when the item has no progress concept at all
        // (NaN sentinel). JavaFX DoubleProperty bindings treat NaN quirkily, so
        // we build a dedicated Boolean binding via Double.isNaN.
        javafx.beans.binding.BooleanBinding hasProgress = javafx.beans.binding.Bindings
                .createBooleanBinding(() -> !Double.isNaN(item.progress.get()), item.progress);
        progressBar.managedProperty().bind(hasProgress);
        progressBar.visibleProperty().bind(hasProgress);

        // === Close × button ===
        Button closeBtn = new Button();
        FontIcon closeIcon = new FontIcon(FontAwesomeSolid.TIMES);
        closeIcon.setIconSize(10);
        closeIcon.setIconColor(Color.web(darken(color)));
        closeBtn.setGraphic(closeIcon);
        closeBtn.setStyle(
                "-fx-background-color: transparent; " +
                        "-fx-padding: 2; " +
                        "-fx-background-radius: 10; " +
                        "-fx-cursor: hand;"
        );
        closeBtn.setOnAction(e -> {
            if (item.onClose != null) item.onClose.run();
            svc.getItems().remove(item);
        });
        closeBtn.setTooltip(new Tooltip(
                item.source == TaskTrayService.Source.OPERATION ? "Cancel" : "Close"));

        body.getChildren().addAll(iconSlot, text, progressBar, closeBtn);

        // Click body to restore (but not when the user clicks the close button).
        body.setCursor(Cursor.HAND);
        body.setOnMouseClicked(ev -> {
            if (ev.getTarget() instanceof javafx.scene.Node n && isDescendantOf(n, closeBtn)) return;
            if (item.onRestore != null) {
                item.onRestore.run();
                // Dialog items self-remove on restore; operations stay.
                if (item.source == TaskTrayService.Source.DIALOG) {
                    svc.getItems().remove(item);
                }
            }
        });

        // Subtle hover scale for feedback.
        body.setOnMouseEntered(e -> {
            Timeline scale = new Timeline(
                    new KeyFrame(Duration.millis(120),
                            new KeyValue(body.scaleXProperty(), 1.03),
                            new KeyValue(body.scaleYProperty(), 1.03)));
            scale.play();
        });
        body.setOnMouseExited(e -> {
            Timeline scale = new Timeline(
                    new KeyFrame(Duration.millis(120),
                            new KeyValue(body.scaleXProperty(), 1.0),
                            new KeyValue(body.scaleYProperty(), 1.0)));
            scale.play();
        });

        StackPane wrapper = new StackPane(body);
        wrapper.setPickOnBounds(false);
        return wrapper;
    }

    private static boolean isDescendantOf(javafx.scene.Node node, javafx.scene.Node ancestor) {
        while (node != null) {
            if (node == ancestor) return true;
            node = node.getParent();
        }
        return false;
    }

    /**
     * Darken a hex color by 35% for text/contrast. Simple approximation good
     * enough for pill chrome — we're not doing proper HSL interpolation.
     */
    private static String darken(String hex) {
        if (hex == null || !hex.startsWith("#") || hex.length() < 7) return "#1E293B";
        try {
            int r = Integer.parseInt(hex.substring(1, 3), 16);
            int g = Integer.parseInt(hex.substring(3, 5), 16);
            int b = Integer.parseInt(hex.substring(5, 7), 16);
            r = (int) (r * 0.55);
            g = (int) (g * 0.55);
            b = (int) (b * 0.55);
            return String.format("#%02X%02X%02X", r, g, b);
        } catch (NumberFormatException e) {
            return "#1E293B";
        }
    }
}
