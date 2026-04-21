package com.agency.mtacontrol.service.operation.view;

import com.agency.mtacontrol.service.operation.ExecutionState;
import com.agency.mtacontrol.service.operation.Target;
import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.transformation.FilteredList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import java.util.stream.Collectors;

/**
 * Per-target live table bound to {@link ExecutionState#getTargets()}.
 *
 * <p>Every bulk operation (release 200 IPs, deploy to 12 servers, etc.)
 * declares its targets via {@code Operation.getTargets(input)}, and this
 * component renders one row per target with:
 * <ul>
 *   <li>Status icon (queued / running / success / failed / skipped / retrying)</li>
 *   <li>Per-item progress bar (for ops that report sub-item progress)</li>
 *   <li>Human-readable label + optional subtitle</li>
 *   <li>Live message column that updates as the work progresses</li>
 * </ul>
 *
 * <p>The header bar includes filter toggles (All / Running / Failed), a
 * search field, a live counter, a copy-IDs button, and an export-to-CSV
 * action — everything users want without each dialog having to reinvent it.
 *
 * <p>Unlike the legacy {@code BatchProgressGrid}, this component binds to
 * an observable state instead of receiving imperative method calls, so it
 * works identically in a dialog, in the Activity Center, or in a history
 * replay view.
 */
public class LiveTargetTable extends VBox {

    /** What's currently visible — drives the filter predicate. */
    public enum Filter { ALL, RUNNING, FAILED, SUCCESS }

    private final TableView<Target> table;
    private final FilteredList<Target> filteredList;
    private final Label countLabel;
    private final TextField searchField;
    private final ToggleButton filterAllBtn;
    private final ToggleButton filterRunningBtn;
    private final ToggleButton filterFailedBtn;
    private final Button copyIdsBtn;

    private ExecutionState boundState;
    private Filter currentFilter = Filter.ALL;
    private String currentSearch = "";

    public LiveTargetTable() {
        getStyleClass().add("live-target-table");
        setSpacing(0);
        setFillWidth(true);

        // ===== Toolbar =====
        HBox toolbar = new HBox(6);
        toolbar.setAlignment(Pos.CENTER_LEFT);
        toolbar.setPadding(new Insets(6, 10, 6, 10));
        toolbar.getStyleClass().add("live-target-toolbar");

        Label title = new Label("Targets");
        title.setStyle("-fx-font-weight: 700; -fx-font-size: 11px;");

        countLabel = new Label("0");
        countLabel.setStyle("-fx-background-color: " + AppTheme.PRIMARY_SUBTLE + "; "
                + "-fx-text-fill: " + AppTheme.PRIMARY + "; "
                + "-fx-padding: 1 7; -fx-background-radius: 8; "
                + "-fx-font-size: 10px; -fx-font-weight: 700;");

        filterAllBtn = makeFilterToggle("All", null);
        filterRunningBtn = makeFilterToggle("Running", FontAwesomeSolid.SPINNER);
        filterFailedBtn = makeFilterToggle("Failed", FontAwesomeSolid.TIMES_CIRCLE);
        filterAllBtn.setSelected(true);
        filterAllBtn.setOnAction(e -> setFilter(Filter.ALL));
        filterRunningBtn.setOnAction(e -> setFilter(Filter.RUNNING));
        filterFailedBtn.setOnAction(e -> setFilter(Filter.FAILED));

        searchField = new TextField();
        searchField.setPromptText("Search targets…");
        searchField.setPrefWidth(180);
        searchField.getStyleClass().add("live-target-search");
        searchField.textProperty().addListener((obs, o, n) -> {
            currentSearch = n != null ? n.toLowerCase() : "";
            reapplyFilter();
        });

        copyIdsBtn = new Button();
        FontIcon copyIcon = new FontIcon(FontAwesomeSolid.COPY);
        copyIcon.setIconSize(11);
        copyIdsBtn.setGraphic(copyIcon);
        copyIdsBtn.setTooltip(new Tooltip("Copy visible target IDs to clipboard"));
        copyIdsBtn.getStyleClass().addAll("button", "button-ghost");
        copyIdsBtn.setOnAction(e -> copyVisibleIds());

        Button exportBtn = new Button();
        FontIcon exportIcon = new FontIcon(FontAwesomeSolid.FILE_EXPORT);
        exportIcon.setIconSize(11);
        exportBtn.setGraphic(exportIcon);
        exportBtn.setTooltip(new Tooltip("Export targets to CSV"));
        exportBtn.getStyleClass().addAll("button", "button-ghost");
        exportBtn.setOnAction(e -> exportCsv());

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        toolbar.getChildren().addAll(
                title, countLabel,
                filterAllBtn, filterRunningBtn, filterFailedBtn,
                searchField, spacer, copyIdsBtn, exportBtn);

        // ===== Table =====
        filteredList = new FilteredList<>(javafx.collections.FXCollections.observableArrayList());
        table = new TableView<>(filteredList);
        table.setFixedCellSize(26);
        table.getStyleClass().add("live-target-tableview");
        table.setPlaceholder(new Label("No targets yet"));
        VBox.setVgrow(table, Priority.ALWAYS);

        buildColumns();

        getChildren().addAll(toolbar, table);
    }

    // ==================== Binding ====================

    public void bind(ExecutionState state) {
        unbind();
        if (state == null) return;
        boundState = state;
        // Re-point the filtered list at the state's targets.
        filteredList.setPredicate(t -> true);
        table.setItems(new FilteredList<>(state.getTargets(), this::isVisible));
        state.getTargets().addListener((javafx.collections.ListChangeListener<Target>) c -> refreshCount());
        refreshCount();
    }

    public void unbind() {
        boundState = null;
        table.setItems(javafx.collections.FXCollections.observableArrayList());
        countLabel.setText("0");
    }

    // ==================== Columns ====================

    private void buildColumns() {
        // Status icon
        TableColumn<Target, Target> statusCol = new TableColumn<>("");
        statusCol.setCellValueFactory(cd -> new SimpleObjectProperty<>(cd.getValue()));
        statusCol.setPrefWidth(30);
        statusCol.setMinWidth(30);
        statusCol.setMaxWidth(30);
        statusCol.setSortable(false);
        statusCol.setCellFactory(col -> new TableCell<>() {
            // One FontIcon per cell, reused across state changes. Previously
            // every status transition allocated a fresh FontIcon — for a bulk
            // op with 200 targets × 3 state changes = 600 icon allocations,
            // every one of them a fresh Node with CSS pass + layout pass.
            // Now the cell owns its icon and we just flip the icon code +
            // color in place.
            private final FontIcon icon = new FontIcon();
            { icon.setIconSize(12); }
            private Target bound;
            private final javafx.beans.value.ChangeListener<Target.State> listener =
                    (obs, o, n) -> applyState(n);
            private void applyState(Target.State s) {
                if (s == null) { setGraphic(null); return; }
                icon.setIconCode(switch (s) {
                    case QUEUED    -> FontAwesomeSolid.CIRCLE;
                    case RUNNING   -> FontAwesomeSolid.SPINNER;
                    case SUCCESS   -> FontAwesomeSolid.CHECK_CIRCLE;
                    case FAILED    -> FontAwesomeSolid.TIMES_CIRCLE;
                    case SKIPPED   -> FontAwesomeSolid.MINUS_CIRCLE;
                    case RETRYING  -> FontAwesomeSolid.REDO;
                });
                icon.setIconColor(Color.web(switch (s) {
                    case QUEUED    -> "#CBD5E1";
                    case RUNNING   -> AppTheme.PRIMARY;
                    case SUCCESS   -> AppTheme.SUCCESS;
                    case FAILED    -> AppTheme.DANGER;
                    case SKIPPED   -> "#94A3B8";
                    case RETRYING  -> AppTheme.WARNING;
                }));
                setGraphic(icon);
            }
            @Override
            protected void updateItem(Target item, boolean empty) {
                super.updateItem(item, empty);
                if (bound != null) {
                    bound.stateProperty().removeListener(listener);
                    bound = null;
                }
                if (empty || item == null) {
                    setGraphic(null);
                    return;
                }
                applyState(item.getState());
                item.stateProperty().addListener(listener);
                bound = item;
            }
        });

        // Label column
        TableColumn<Target, String> labelCol = new TableColumn<>("Target");
        labelCol.setCellValueFactory(cd -> new SimpleStringProperty(
                cd.getValue().getLabel() != null ? cd.getValue().getLabel() : cd.getValue().getId()));
        labelCol.setPrefWidth(220);

        // Subtitle column (hidden if all targets lack subtitles)
        TableColumn<Target, String> subCol = new TableColumn<>("");
        subCol.setCellValueFactory(cd -> new SimpleStringProperty(
                cd.getValue().getSubtitle() != null ? cd.getValue().getSubtitle() : ""));
        subCol.setPrefWidth(160);

        // Progress column
        TableColumn<Target, Target> progCol = new TableColumn<>("Progress");
        progCol.setCellValueFactory(cd -> new SimpleObjectProperty<>(cd.getValue()));
        progCol.setPrefWidth(130);
        progCol.setCellFactory(col -> new TableCell<>() {
            private final ProgressBar bar = new ProgressBar(0);
            {
                bar.setMaxWidth(Double.MAX_VALUE);
                bar.setPrefHeight(6);
            }
            @Override
            protected void updateItem(Target item, boolean empty) {
                super.updateItem(item, empty);
                // Always unbind before re-binding — recycled cells inherit
                // the previous row's binding otherwise.
                bar.progressProperty().unbind();
                if (empty || item == null) {
                    setGraphic(null);
                    return;
                }
                bar.progressProperty().bind(item.progressProperty());
                setGraphic(bar);
            }
        });

        // Message column
        TableColumn<Target, String> msgCol = new TableColumn<>("Message");
        msgCol.setCellValueFactory(cd -> cd.getValue().messageProperty());
        msgCol.setPrefWidth(320);

        table.getColumns().add(statusCol);
        table.getColumns().add(labelCol);
        table.getColumns().add(subCol);
        table.getColumns().add(progCol);
        table.getColumns().add(msgCol);

        // Per-row context menu: copy helpers + re-queue for retry.
        // Built once per row and reused — the MenuItems read the current bound
        // Target inside their handlers so there's no stale capture.
        MenuItem copyMessageItem = new MenuItem("Copy error message");
        MenuItem copyIdItem = new MenuItem("Copy target ID");
        MenuItem copyLabelItem = new MenuItem("Copy target");
        MenuItem markQueuedItem = new MenuItem("Re-queue target for retry");
        ContextMenu rowMenu = new ContextMenu(copyLabelItem, copyIdItem, copyMessageItem,
                new javafx.scene.control.SeparatorMenuItem(), markQueuedItem);

        // Row style reflects state (subtle tint). Same listener-per-row pattern
        // as the status cell to avoid leaking listeners on virtual flow recycle.
        table.setRowFactory(tv -> {
            TableRow<Target> row = new TableRow<>() {
                private Target bound;
                private final javafx.beans.value.ChangeListener<Target.State> listener =
                        (obs, o, n) -> setStyle(rowStyleFor(n));
                @Override
                protected void updateItem(Target item, boolean empty) {
                    super.updateItem(item, empty);
                    if (bound != null) {
                        bound.stateProperty().removeListener(listener);
                        bound = null;
                    }
                    if (empty || item == null) {
                        setStyle("");
                        setContextMenu(null);
                        return;
                    }
                    setStyle(rowStyleFor(item.getState()));
                    item.stateProperty().addListener(listener);
                    bound = item;
                    setContextMenu(rowMenu);
                }
            };
            copyLabelItem.setOnAction(e -> {
                Target t = row.getItem();
                if (t != null) putClipboard(t.getLabel() != null ? t.getLabel() : t.getId());
            });
            copyIdItem.setOnAction(e -> {
                Target t = row.getItem();
                if (t != null && t.getId() != null) putClipboard(t.getId());
            });
            copyMessageItem.setOnAction(e -> {
                Target t = row.getItem();
                if (t != null && t.getMessage() != null) putClipboard(t.getMessage());
            });
            markQueuedItem.setOnAction(e -> {
                Target t = row.getItem();
                if (t != null && t.getState() == Target.State.FAILED) {
                    t.markQueued();
                }
            });
            return row;
        });
    }

    private static void putClipboard(String s) {
        if (s == null) return;
        ClipboardContent c = new ClipboardContent();
        c.putString(s);
        Clipboard.getSystemClipboard().setContent(c);
    }

    private static String rowStyleFor(Target.State s) {
        if (s == null) return "";
        return switch (s) {
            case RUNNING  -> "-fx-background-color: rgba(59,130,246,0.08);";
            case SUCCESS  -> "-fx-background-color: rgba(34,197,94,0.05);";
            case FAILED   -> "-fx-background-color: rgba(239,68,68,0.08);";
            case SKIPPED  -> "-fx-background-color: rgba(148,163,184,0.05);";
            default       -> "";
        };
    }

    // ==================== Filtering ====================

    private void setFilter(Filter f) {
        currentFilter = f;
        filterAllBtn.setSelected(f == Filter.ALL);
        filterRunningBtn.setSelected(f == Filter.RUNNING);
        filterFailedBtn.setSelected(f == Filter.FAILED);
        reapplyFilter();
    }

    private void reapplyFilter() {
        if (boundState == null) return;
        table.setItems(new FilteredList<>(boundState.getTargets(), this::isVisible));
        refreshCount();
    }

    private boolean isVisible(Target t) {
        if (t == null) return false;
        // Filter by state
        switch (currentFilter) {
            case RUNNING -> { if (t.getState() != Target.State.RUNNING) return false; }
            case FAILED  -> { if (t.getState() != Target.State.FAILED) return false; }
            case SUCCESS -> { if (t.getState() != Target.State.SUCCESS) return false; }
            default -> { /* ALL */ }
        }
        // Filter by search
        if (!currentSearch.isEmpty()) {
            String label = (t.getLabel() != null ? t.getLabel() : t.getId()).toLowerCase();
            if (!label.contains(currentSearch)) return false;
        }
        return true;
    }

    private void refreshCount() {
        if (boundState == null) {
            countLabel.setText("0");
            return;
        }
        int total = boundState.getTargets().size();
        int visible = table.getItems().size();
        countLabel.setText(visible == total ? String.valueOf(total) : (visible + " / " + total));
    }

    // ==================== Actions ====================

    private void copyVisibleIds() {
        String joined = table.getItems().stream()
                .map(Target::getId)
                .collect(Collectors.joining("\n"));
        ClipboardContent cc = new ClipboardContent();
        cc.putString(joined);
        Clipboard.getSystemClipboard().setContent(cc);
    }

    private void exportCsv() {
        javafx.stage.FileChooser fc = new javafx.stage.FileChooser();
        fc.setTitle("Export target list");
        fc.setInitialFileName("targets.csv");
        fc.getExtensionFilters().add(new javafx.stage.FileChooser.ExtensionFilter("CSV", "*.csv"));
        java.io.File file = fc.showSaveDialog(getScene() != null ? getScene().getWindow() : null);
        if (file == null) return;
        try (java.io.PrintWriter pw = new java.io.PrintWriter(new java.io.FileWriter(file))) {
            pw.println("id,label,state,message");
            for (Target t : table.getItems()) {
                pw.printf("%s,%s,%s,%s%n",
                        csv(t.getId()),
                        csv(t.getLabel()),
                        csv(t.getState() != null ? t.getState().name() : ""),
                        csv(t.getMessage()));
            }
        } catch (java.io.IOException ignored) {}
    }

    private static String csv(String s) {
        if (s == null) return "";
        if (s.contains(",") || s.contains("\"") || s.contains("\n")) {
            return "\"" + s.replace("\"", "\"\"") + "\"";
        }
        return s;
    }

    // ==================== Helpers ====================

    private ToggleButton makeFilterToggle(String text, FontAwesomeSolid icon) {
        ToggleButton btn = new ToggleButton(text);
        if (icon != null) {
            FontIcon fi = new FontIcon(icon);
            fi.setIconSize(10);
            btn.setGraphic(fi);
        }
        btn.getStyleClass().addAll("button", "button-ghost", "live-target-filter-btn");
        btn.setFocusTraversable(false);
        return btn;
    }
}
