package com.agency.mtacontrol.service.operation.view;

import com.agency.mtacontrol.service.operation.ErrorEntry;
import com.agency.mtacontrol.service.operation.ExecutionState;
import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.collections.ListChangeListener;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextArea;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import java.time.format.DateTimeFormatter;

/**
 * Collapsible error list bound to {@link ExecutionState#getErrors()}. Shows
 * a header with the error count, and expandable rows for each error with
 * lazy stack-trace rendering.
 *
 * <p>Auto-hides when the error list is empty so the runner view doesn't
 * show an empty red box on successful runs.
 */
public class ErrorListView extends VBox {

    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");

    private final Label headerLabel;
    private final VBox entriesContainer;
    private final ScrollPane scrollPane;

    private ExecutionState boundState;
    private ListChangeListener<ErrorEntry> listListener;
    private boolean expanded = false;

    public ErrorListView() {
        getStyleClass().add("error-list");
        setSpacing(0);
        setFillWidth(true);
        setMaxHeight(Double.MAX_VALUE);

        // ===== Expandable body (built first so header click handler can reference it) =====
        entriesContainer = new VBox(4);
        entriesContainer.setPadding(new Insets(8, 12, 8, 12));

        scrollPane = new ScrollPane(entriesContainer);
        scrollPane.setFitToWidth(true);
        scrollPane.setMaxHeight(200);
        scrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scrollPane.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        scrollPane.setVisible(false);
        scrollPane.setManaged(false);
        scrollPane.getStyleClass().add("error-list-body");

        // ===== Header (always visible when errors exist) =====
        HBox header = new HBox(8);
        header.setAlignment(Pos.CENTER_LEFT);
        header.setPadding(new Insets(8, 12, 8, 12));
        header.getStyleClass().add("error-list-header");
        header.setStyle("-fx-background-color: #FEE2E2; -fx-border-color: #FCA5A5; "
                + "-fx-border-width: 0 0 1 0; -fx-cursor: hand;");

        FontIcon warn = new FontIcon(FontAwesomeSolid.EXCLAMATION_TRIANGLE);
        warn.setIconSize(14);
        warn.setIconColor(Color.web(AppTheme.DANGER));

        headerLabel = new Label("0 errors");
        headerLabel.setStyle("-fx-font-weight: 700; -fx-text-fill: #B91C1C;");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        FontIcon chevron = new FontIcon(FontAwesomeSolid.CHEVRON_DOWN);
        chevron.setIconSize(10);
        chevron.setIconColor(Color.web("#B91C1C"));
        Label chevronLabel = new Label("", chevron);

        header.getChildren().addAll(warn, headerLabel, spacer, chevronLabel);
        header.setOnMouseClicked(e -> {
            expanded = !expanded;
            scrollPane.setVisible(expanded);
            scrollPane.setManaged(expanded);
            chevron.setIconCode(expanded ? FontAwesomeSolid.CHEVRON_UP : FontAwesomeSolid.CHEVRON_DOWN);
        });

        getChildren().addAll(header, scrollPane);

        setVisible(false);
        setManaged(false);
    }

    // ==================== Binding ====================

    public void bind(ExecutionState state) {
        unbind();
        if (state == null) return;
        boundState = state;

        listListener = c -> {
            while (c.next()) {
                if (c.wasAdded()) {
                    for (ErrorEntry e : c.getAddedSubList()) {
                        javafx.application.Platform.runLater(() -> {
                            entriesContainer.getChildren().add(renderEntry(e));
                            refreshHeader();
                        });
                    }
                }
            }
        };
        state.getErrors().addListener(listListener);

        // Initial render of any pre-existing errors
        entriesContainer.getChildren().clear();
        for (ErrorEntry e : state.getErrors()) {
            entriesContainer.getChildren().add(renderEntry(e));
        }
        refreshHeader();
    }

    public void unbind() {
        if (boundState != null && listListener != null) {
            boundState.getErrors().removeListener(listListener);
        }
        boundState = null;
        listListener = null;
        entriesContainer.getChildren().clear();
        setVisible(false);
        setManaged(false);
    }

    // ==================== Rendering ====================

    private void refreshHeader() {
        int count = boundState != null ? boundState.getErrors().size() : 0;
        headerLabel.setText(count + " error" + (count == 1 ? "" : "s"));
        boolean visible = count > 0;
        setVisible(visible);
        setManaged(visible);
    }

    private VBox renderEntry(ErrorEntry entry) {
        VBox row = new VBox(2);
        row.setPadding(new Insets(6, 8, 6, 8));
        row.setStyle("-fx-background-color: #FFFFFF; -fx-background-radius: 4; "
                + "-fx-border-color: #FECACA; -fx-border-radius: 4;");

        HBox head = new HBox(6);
        head.setAlignment(Pos.CENTER_LEFT);
        Label time = new Label(entry.time.format(TIME_FMT));
        time.setStyle("-fx-font-family: monospace; -fx-font-size: 10px; -fx-text-fill: #6B7280;");
        Label msg = new Label(entry.message);
        msg.setStyle("-fx-font-size: 12px; -fx-font-weight: 600; -fx-text-fill: #991B1B;");
        msg.setWrapText(true);
        head.getChildren().addAll(time, msg);

        if (entry.context != null && !entry.context.isEmpty()) {
            Label ctx = new Label("context: " + entry.context);
            ctx.setStyle("-fx-font-size: 10px; -fx-text-fill: #6B7280;");
            row.getChildren().addAll(head, ctx);
        } else {
            row.getChildren().add(head);
        }

        // Lazy stack trace — show on click
        if (entry.cause != null) {
            row.setCursor(Cursor.HAND);
            final boolean[] shown = { false };
            row.setOnMouseClicked(e -> {
                if (shown[0]) return;
                shown[0] = true;
                TextArea stack = new TextArea(entry.getStackTrace());
                stack.setEditable(false);
                stack.setStyle("-fx-font-family: monospace; -fx-font-size: 10px;");
                stack.setPrefRowCount(6);
                row.getChildren().add(stack);
            });
        }

        return row;
    }
}
