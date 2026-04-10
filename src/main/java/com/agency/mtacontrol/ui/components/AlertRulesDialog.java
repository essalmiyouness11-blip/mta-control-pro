package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.service.ThresholdAlertService;
import com.agency.mtacontrol.service.ThresholdAlertService.MetricType;
import com.agency.mtacontrol.service.ThresholdAlertService.ThresholdConfig;
import com.agency.mtacontrol.ui.ThemeManager;
import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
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

/**
 * Modal management dialog for alert rules (threshold configurations).
 *
 * Supports create/edit/delete/enable/disable of rules backed by
 * {@link ThresholdAlertService}. Rules persist via the service's own
 * JSON storage.
 */
public class AlertRulesDialog extends Dialog<Void> {

    private final ThresholdAlertService svc = ThresholdAlertService.getInstance();
    private final ObservableList<ThresholdConfig> rows = FXCollections.observableArrayList();

    public AlertRulesDialog(Window owner) {
        setTitle("Alert Rules");
        initOwner(owner);
        initModality(javafx.stage.Modality.APPLICATION_MODAL);

        VBox root = new VBox(AppTheme.SPACING_MD);
        root.setPadding(new Insets(AppTheme.SPACING_LG));
        root.setMinWidth(780);
        root.setMinHeight(520);

        // Header
        FontIcon headerIcon = new FontIcon(FontAwesomeSolid.BELL);
        headerIcon.setIconSize(AppTheme.ICON_LG);
        headerIcon.setIconColor(AppTheme.color(AppTheme.WARNING));
        Label title = new Label("Alert Rules");
        title.getStyleClass().add("label-subtitle");
        Label subtitle = new Label("Define thresholds that trigger notifications when metrics cross warning or critical limits.");
        subtitle.getStyleClass().add("label-helper");
        HBox titleRow = new HBox(AppTheme.SPACING_SM, headerIcon, title);
        titleRow.setAlignment(Pos.CENTER_LEFT);
        VBox headerBox = new VBox(AppTheme.SPACING_XXS, titleRow, subtitle);

        // Table
        TableView<ThresholdConfig> table = new TableView<>(rows);
        table.setFixedCellSize(AppTheme.HEIGHT_TABLE_ROW);
        table.setEditable(true);
        table.getStyleClass().add("card-flat");
        VBox.setVgrow(table, Priority.ALWAYS);

        TableColumn<ThresholdConfig, Boolean> enabledCol = new TableColumn<>("On");
        enabledCol.setCellValueFactory(cd -> {
            SimpleBooleanProperty p = new SimpleBooleanProperty(cd.getValue().isEnabled());
            p.addListener((obs, was, is) -> {
                cd.getValue().setEnabled(is);
                svc.saveThreshold(cd.getValue());
            });
            return p;
        });
        enabledCol.setCellFactory(CheckBoxTableCell.forTableColumn(enabledCol));
        enabledCol.setPrefWidth(50);
        enabledCol.setEditable(true);

        TableColumn<ThresholdConfig, String> nameCol = new TableColumn<>("Name");
        nameCol.setCellValueFactory(cd -> new SimpleStringProperty(cd.getValue().getName() != null ? cd.getValue().getName() : ""));
        nameCol.setPrefWidth(180);

        TableColumn<ThresholdConfig, String> metricCol = new TableColumn<>("Metric");
        metricCol.setCellValueFactory(cd -> new SimpleStringProperty(
                cd.getValue().getMetricType() != null ? cd.getValue().getMetricType().getDisplayName() : ""));
        metricCol.setPrefWidth(160);

        TableColumn<ThresholdConfig, String> warnCol = new TableColumn<>("Warning");
        warnCol.setCellValueFactory(cd -> new SimpleStringProperty(formatThreshold(cd.getValue(), cd.getValue().getWarningThreshold())));
        warnCol.setPrefWidth(100);

        TableColumn<ThresholdConfig, String> critCol = new TableColumn<>("Critical");
        critCol.setCellValueFactory(cd -> new SimpleStringProperty(formatThreshold(cd.getValue(), cd.getValue().getCriticalThreshold())));
        critCol.setPrefWidth(100);

        TableColumn<ThresholdConfig, String> cooldownCol = new TableColumn<>("Cooldown");
        cooldownCol.setCellValueFactory(cd -> new SimpleStringProperty(cd.getValue().getCooldownMinutes() + " min"));
        cooldownCol.setPrefWidth(90);

        TableColumn<ThresholdConfig, ThresholdConfig> actionsCol = new TableColumn<>("");
        actionsCol.setCellValueFactory(cd -> new javafx.beans.property.SimpleObjectProperty<>(cd.getValue()));
        actionsCol.setPrefWidth(150);
        actionsCol.setCellFactory(col -> new TableCell<>() {
            private final Button editBtn = new Button();
            private final Button delBtn = new Button();
            private final HBox box = new HBox(4, editBtn, delBtn);

            {
                FontIcon editIcon = new FontIcon(FontAwesomeSolid.PEN);
                editIcon.setIconSize(12);
                editBtn.setGraphic(editIcon);
                editBtn.getStyleClass().addAll("button", "button-ghost");
                editBtn.setOnAction(ev -> {
                    ThresholdConfig cfg = getItem();
                    if (cfg != null && showEditDialog(cfg)) {
                        svc.saveThreshold(cfg);
                        table.refresh();
                    }
                });

                FontIcon delIcon = new FontIcon(FontAwesomeSolid.TRASH);
                delIcon.setIconSize(12);
                delBtn.setGraphic(delIcon);
                delBtn.getStyleClass().addAll("button", "button-ghost");
                delBtn.setOnAction(ev -> {
                    ThresholdConfig cfg = getItem();
                    if (cfg == null) return;
                    if (DialogUtils.showDangerConfirmation(
                            "Delete Alert Rule",
                            "Delete '" + cfg.getName() + "'?",
                            "This rule will no longer trigger alerts. You can recreate it later.",
                            "Delete")) {
                        svc.deleteThreshold(cfg.getId());
                        reload();
                    }
                });
            }

            @Override
            protected void updateItem(ThresholdConfig item, boolean empty) {
                super.updateItem(item, empty);
                setGraphic(empty || item == null ? null : box);
            }
        });

        table.getColumns().add(enabledCol);
        table.getColumns().add(nameCol);
        table.getColumns().add(metricCol);
        table.getColumns().add(warnCol);
        table.getColumns().add(critCol);
        table.getColumns().add(cooldownCol);
        table.getColumns().add(actionsCol);

        // Toolbar
        Button addBtn = new Button("New Rule");
        FontIcon addIcon = new FontIcon(FontAwesomeSolid.PLUS);
        addIcon.setIconSize(12);
        addBtn.setGraphic(addIcon);
        addBtn.getStyleClass().addAll("button", "button-primary");
        addBtn.setOnAction(e -> {
            ThresholdConfig cfg = new ThresholdConfig();
            cfg.setMetricType(MetricType.BOUNCE_RATE);
            if (showEditDialog(cfg)) {
                svc.saveThreshold(cfg);
                reload();
            }
        });

        Label stats = new Label();
        stats.getStyleClass().add("label-helper");
        rows.addListener((javafx.collections.ListChangeListener<ThresholdConfig>) c ->
                stats.setText(rows.size() + " rule(s) configured"));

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

        reload();
    }

    private void reload() {
        rows.setAll(svc.getAllThresholds());
    }

    private static String formatThreshold(ThresholdConfig cfg, double value) {
        String unit = cfg.getMetricType() != null ? cfg.getMetricType().getUnit() : "";
        return String.format("%.1f%s", value, unit);
    }

    /**
     * Modal editor for a single rule. Returns true if the user clicked Save.
     */
    private boolean showEditDialog(ThresholdConfig cfg) {
        Dialog<Boolean> dlg = new Dialog<>();
        dlg.setTitle(cfg.getName() == null || cfg.getName().isEmpty() ? "New Alert Rule" : "Edit Alert Rule");
        dlg.initOwner(getOwner());
        dlg.initModality(javafx.stage.Modality.APPLICATION_MODAL);

        GridPane grid = new GridPane();
        grid.setHgap(AppTheme.SPACING_SM);
        grid.setVgap(AppTheme.SPACING_SM);
        grid.setPadding(new Insets(AppTheme.SPACING_LG));
        grid.setMinWidth(460);

        TextField nameField = new TextField(cfg.getName() != null ? cfg.getName() : "");
        nameField.setPromptText("e.g., High Bounce Rate");
        nameField.getStyleClass().add("styled-input");

        ComboBox<MetricType> metricCombo = new ComboBox<>(FXCollections.observableArrayList(MetricType.values()));
        metricCombo.setValue(cfg.getMetricType() != null ? cfg.getMetricType() : MetricType.BOUNCE_RATE);
        metricCombo.getStyleClass().add("styled-combo");

        Spinner<Double> warnSpinner = new Spinner<>(0, 1_000_000, cfg.getWarningThreshold(), 0.1);
        warnSpinner.setEditable(true);

        Spinner<Double> critSpinner = new Spinner<>(0, 1_000_000, cfg.getCriticalThreshold(), 0.1);
        critSpinner.setEditable(true);

        Spinner<Integer> cooldownSpinner = new Spinner<>(1, 1440, cfg.getCooldownMinutes(), 1);
        cooldownSpinner.setEditable(true);

        CheckBox notifyOnResolveBox = new CheckBox("Notify when resolved");
        notifyOnResolveBox.setSelected(cfg.isNotifyOnResolve());

        CheckBox enabledBox = new CheckBox("Enabled");
        enabledBox.setSelected(cfg.isEnabled());

        Label hint = new Label();
        hint.getStyleClass().add("label-helper");
        Runnable updateHint = () -> {
            MetricType m = metricCombo.getValue();
            if (m == null) { hint.setText(""); return; }
            hint.setText(m.isHigherBetter()
                    ? "Higher is better — alert when value drops below thresholds."
                    : "Lower is better — alert when value rises above thresholds.");
        };
        metricCombo.valueProperty().addListener((obs, o, n) -> updateHint.run());
        updateHint.run();

        int r = 0;
        grid.add(new Label("Name:"), 0, r); grid.add(nameField, 1, r++);
        grid.add(new Label("Metric:"), 0, r); grid.add(metricCombo, 1, r++);
        grid.add(new Label(""), 0, r); grid.add(hint, 1, r++);
        grid.add(new Label("Warning:"), 0, r); grid.add(warnSpinner, 1, r++);
        grid.add(new Label("Critical:"), 0, r); grid.add(critSpinner, 1, r++);
        grid.add(new Label("Cooldown:"), 0, r); grid.add(cooldownSpinner, 1, r++);
        grid.add(new Label(""), 0, r); grid.add(notifyOnResolveBox, 1, r++);
        grid.add(new Label(""), 0, r); grid.add(enabledBox, 1, r++);

        dlg.getDialogPane().setContent(grid);
        dlg.getDialogPane().getButtonTypes().addAll(ButtonType.CANCEL, ButtonType.OK);
        dlg.getDialogPane().getStyleClass().add("bg-surface");
        try {
            ThemeManager.getInstance().applyThemeToScene(dlg.getDialogPane().getScene());
        } catch (Exception ignored) {}

        dlg.setResultConverter(btn -> {
            if (btn == ButtonType.OK) {
                cfg.setName(nameField.getText().trim());
                cfg.setMetricType(metricCombo.getValue());
                cfg.setWarningThreshold(warnSpinner.getValue());
                cfg.setCriticalThreshold(critSpinner.getValue());
                cfg.setCooldownMinutes(cooldownSpinner.getValue());
                cfg.setNotifyOnResolve(notifyOnResolveBox.isSelected());
                cfg.setEnabled(enabledBox.isSelected());
                return true;
            }
            return false;
        });

        return dlg.showAndWait().orElse(false);
    }
}
