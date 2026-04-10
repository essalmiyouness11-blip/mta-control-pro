package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.service.ScheduledOperationService;
import com.agency.mtacontrol.service.ScheduledOperationService.ScheduledTask;
import com.agency.mtacontrol.service.ScheduledOperationService.TriggerType;
import com.agency.mtacontrol.ui.ThemeManager;
import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.Spinner;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.cell.CheckBoxTableCell;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Window;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import java.time.format.DateTimeFormatter;

/**
 * Modal dialog for creating, editing, enabling/disabling scheduled operations.
 * Uses {@link ScheduledOperationService} for persistence and dispatch.
 */
public class ScheduledOperationsDialog extends Dialog<Void> {

    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("MMM d HH:mm");

    private final ScheduledOperationService svc = ScheduledOperationService.getInstance();

    public ScheduledOperationsDialog(Window owner) {
        setTitle("Scheduled Operations");
        initOwner(owner);
        initModality(javafx.stage.Modality.APPLICATION_MODAL);

        VBox root = new VBox(AppTheme.SPACING_MD);
        root.setPadding(new Insets(AppTheme.SPACING_LG));
        root.setMinWidth(820);
        root.setMinHeight(520);

        // Header
        FontIcon headerIcon = new FontIcon(FontAwesomeSolid.CLOCK);
        headerIcon.setIconSize(AppTheme.ICON_LG);
        headerIcon.setIconColor(AppTheme.color(AppTheme.PRIMARY));
        Label title = new Label("Scheduled Operations");
        title.getStyleClass().add("label-subtitle");
        Label subtitle = new Label("Recurring tasks (health checks, backups, cleanups) run in the background on fixed intervals or at specific times.");
        subtitle.getStyleClass().add("label-helper");
        HBox titleRow = new HBox(AppTheme.SPACING_SM, headerIcon, title);
        titleRow.setAlignment(Pos.CENTER_LEFT);
        VBox headerBox = new VBox(AppTheme.SPACING_XXS, titleRow, subtitle);

        // Table
        TableView<ScheduledTask> table = new TableView<>(svc.getTasks());
        table.setFixedCellSize(AppTheme.HEIGHT_TABLE_ROW);
        table.setEditable(true);
        table.getStyleClass().add("card-flat");
        VBox.setVgrow(table, Priority.ALWAYS);

        TableColumn<ScheduledTask, Boolean> enabledCol = new TableColumn<>("On");
        enabledCol.setCellValueFactory(cd -> {
            SimpleBooleanProperty p = new SimpleBooleanProperty(cd.getValue().isEnabled());
            p.addListener((obs, was, is) -> {
                svc.setEnabled(cd.getValue().getId(), is);
                table.refresh();
            });
            return p;
        });
        enabledCol.setCellFactory(CheckBoxTableCell.forTableColumn(enabledCol));
        enabledCol.setPrefWidth(50);
        enabledCol.setEditable(true);

        TableColumn<ScheduledTask, String> nameCol = new TableColumn<>("Name");
        nameCol.setCellValueFactory(cd -> new SimpleStringProperty(cd.getValue().getName() != null ? cd.getValue().getName() : ""));
        nameCol.setPrefWidth(180);

        TableColumn<ScheduledTask, String> actionCol = new TableColumn<>("Action");
        actionCol.setCellValueFactory(cd -> new SimpleStringProperty(cd.getValue().getActionKey() != null ? cd.getValue().getActionKey() : ""));
        actionCol.setPrefWidth(160);

        TableColumn<ScheduledTask, String> triggerCol = new TableColumn<>("Trigger");
        triggerCol.setCellValueFactory(cd -> new SimpleStringProperty(cd.getValue().describeTrigger()));
        triggerCol.setPrefWidth(150);

        TableColumn<ScheduledTask, String> nextCol = new TableColumn<>("Next run");
        nextCol.setCellValueFactory(cd -> new SimpleStringProperty(
                cd.getValue().getNextRun() != null ? cd.getValue().getNextRun().format(FMT) : "—"));
        nextCol.setPrefWidth(110);

        TableColumn<ScheduledTask, String> inCol = new TableColumn<>("In");
        inCol.setCellValueFactory(cd -> new SimpleStringProperty(ScheduledOperationService.relativeTimeUntil(cd.getValue().getNextRun())));
        inCol.setPrefWidth(80);

        TableColumn<ScheduledTask, String> runCountCol = new TableColumn<>("Runs");
        runCountCol.setCellValueFactory(cd -> new SimpleStringProperty(String.valueOf(cd.getValue().getRunCount())));
        runCountCol.setPrefWidth(60);

        TableColumn<ScheduledTask, ScheduledTask> actionsCol = new TableColumn<>("");
        actionsCol.setCellValueFactory(cd -> new SimpleObjectProperty<>(cd.getValue()));
        actionsCol.setPrefWidth(160);
        actionsCol.setCellFactory(col -> new TableCell<>() {
            private final Button runBtn = new Button();
            private final Button editBtn = new Button();
            private final Button delBtn = new Button();
            private final HBox box = new HBox(4, runBtn, editBtn, delBtn);

            {
                FontIcon runIcon = new FontIcon(FontAwesomeSolid.PLAY);
                runIcon.setIconSize(12);
                runBtn.setGraphic(runIcon);
                runBtn.getStyleClass().addAll("button", "button-ghost");
                runBtn.setOnAction(ev -> {
                    ScheduledTask t = getItem();
                    if (t != null && svc.runNow(t.getId())) {
                        ToastNotification.info("Running '" + t.getName() + "'");
                        table.refresh();
                    }
                });

                FontIcon editIcon = new FontIcon(FontAwesomeSolid.PEN);
                editIcon.setIconSize(12);
                editBtn.setGraphic(editIcon);
                editBtn.getStyleClass().addAll("button", "button-ghost");
                editBtn.setOnAction(ev -> {
                    ScheduledTask t = getItem();
                    if (t != null && showEditDialog(t)) {
                        svc.save(t);
                        table.refresh();
                    }
                });

                FontIcon delIcon = new FontIcon(FontAwesomeSolid.TRASH);
                delIcon.setIconSize(12);
                delBtn.setGraphic(delIcon);
                delBtn.getStyleClass().addAll("button", "button-ghost");
                delBtn.setOnAction(ev -> {
                    ScheduledTask t = getItem();
                    if (t == null) return;
                    if (DialogUtils.showDangerConfirmation(
                            "Delete Scheduled Task",
                            "Delete '" + t.getName() + "'?",
                            "The task will stop running. You can recreate it later.",
                            "Delete")) {
                        svc.delete(t.getId());
                    }
                });
            }

            @Override
            protected void updateItem(ScheduledTask item, boolean empty) {
                super.updateItem(item, empty);
                setGraphic(empty || item == null ? null : box);
            }
        });

        table.getColumns().add(enabledCol);
        table.getColumns().add(nameCol);
        table.getColumns().add(actionCol);
        table.getColumns().add(triggerCol);
        table.getColumns().add(nextCol);
        table.getColumns().add(inCol);
        table.getColumns().add(runCountCol);
        table.getColumns().add(actionsCol);

        // Toolbar
        Button addBtn = new Button("New Task");
        FontIcon addIcon = new FontIcon(FontAwesomeSolid.PLUS);
        addIcon.setIconSize(12);
        addBtn.setGraphic(addIcon);
        addBtn.getStyleClass().addAll("button", "button-primary");
        addBtn.setOnAction(e -> {
            ScheduledTask t = new ScheduledTask();
            t.setName("New task");
            java.util.List<String> keys = svc.getRegisteredActionKeys();
            if (!keys.isEmpty()) t.setActionKey(keys.get(0));
            if (showEditDialog(t)) {
                svc.save(t);
                table.refresh();
            }
        });

        Label stats = new Label(svc.getTasks().size() + " task(s) configured");
        stats.getStyleClass().add("label-helper");
        svc.getTasks().addListener((javafx.collections.ListChangeListener<ScheduledTask>) c ->
                stats.setText(svc.getTasks().size() + " task(s) configured"));

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox toolbar = new HBox(AppTheme.SPACING_SM, addBtn, spacer, stats);
        toolbar.setAlignment(Pos.CENTER_LEFT);

        root.getChildren().addAll(headerBox, toolbar, table);

        getDialogPane().setContent(root);
        getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
        getDialogPane().getStyleClass().add("bg-surface");
        try {
            Scene scene = getDialogPane().getScene();
            if (scene != null) ThemeManager.getInstance().applyThemeToScene(scene);
        } catch (Exception ignored) {}
    }

    private boolean showEditDialog(ScheduledTask task) {
        Dialog<Boolean> dlg = new Dialog<>();
        dlg.setTitle(task.getRunCount() > 0 ? "Edit Scheduled Task" : "New Scheduled Task");
        dlg.initOwner(getOwner());
        dlg.initModality(javafx.stage.Modality.APPLICATION_MODAL);

        GridPane grid = new GridPane();
        grid.setHgap(AppTheme.SPACING_SM);
        grid.setVgap(AppTheme.SPACING_SM);
        grid.setPadding(new Insets(AppTheme.SPACING_LG));
        grid.setMinWidth(500);

        TextField nameField = new TextField(task.getName() != null ? task.getName() : "");
        nameField.getStyleClass().add("styled-input");

        java.util.List<String> keys = svc.getRegisteredActionKeys();
        if (keys.isEmpty()) keys = java.util.List.of("(no actions registered)");
        ComboBox<String> actionCombo = new ComboBox<>(FXCollections.observableArrayList(keys));
        actionCombo.setValue(task.getActionKey() != null ? task.getActionKey() : keys.get(0));
        actionCombo.getStyleClass().add("styled-combo");
        actionCombo.setPrefWidth(220);

        ComboBox<TriggerType> triggerCombo = new ComboBox<>(FXCollections.observableArrayList(TriggerType.values()));
        triggerCombo.setValue(task.getTriggerType());
        triggerCombo.getStyleClass().add("styled-combo");

        Spinner<Integer> intervalSpinner = new Spinner<>(1, 10000, Math.max(1, task.getIntervalValue()), 1);
        intervalSpinner.setEditable(true);

        TextField timeField = new TextField(task.getDailyAtTime() != null ? task.getDailyAtTime() : "03:00");
        timeField.setPromptText("HH:mm");
        timeField.getStyleClass().add("styled-input");
        timeField.setPrefWidth(90);

        Runnable updateVisibility = () -> {
            TriggerType tt = triggerCombo.getValue();
            boolean daily = tt == TriggerType.DAILY_AT;
            intervalSpinner.setDisable(daily);
            timeField.setDisable(!daily);
        };
        triggerCombo.valueProperty().addListener((obs, o, n) -> updateVisibility.run());
        updateVisibility.run();

        CheckBox enabledBox = new CheckBox("Enabled");
        enabledBox.setSelected(task.isEnabled());

        int r = 0;
        grid.add(new Label("Name:"), 0, r); grid.add(nameField, 1, r++);
        grid.add(new Label("Action:"), 0, r); grid.add(actionCombo, 1, r++);
        grid.add(new Label("Trigger:"), 0, r); grid.add(triggerCombo, 1, r++);
        grid.add(new Label("Every (N):"), 0, r); grid.add(intervalSpinner, 1, r++);
        grid.add(new Label("Daily at:"), 0, r); grid.add(timeField, 1, r++);
        grid.add(new Label(""), 0, r); grid.add(enabledBox, 1, r++);

        dlg.getDialogPane().setContent(grid);
        dlg.getDialogPane().getButtonTypes().addAll(ButtonType.CANCEL, ButtonType.OK);
        dlg.getDialogPane().getStyleClass().add("bg-surface");
        try {
            ThemeManager.getInstance().applyThemeToScene(dlg.getDialogPane().getScene());
        } catch (Exception ignored) {}

        dlg.setResultConverter(btn -> {
            if (btn == ButtonType.OK) {
                task.setName(nameField.getText().trim());
                String action = actionCombo.getValue();
                if (action != null && !action.startsWith("(")) task.setActionKey(action);
                task.setTriggerType(triggerCombo.getValue());
                task.setIntervalValue(intervalSpinner.getValue());
                task.setDailyAtTime(timeField.getText().trim());
                task.setEnabled(enabledBox.isSelected());
                task.setNextRun(task.computeNextRun(java.time.LocalDateTime.now()));
                return true;
            }
            return false;
        });

        return dlg.showAndWait().orElse(false);
    }
}
