package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.service.db.OperationRepository.OperationRecord;
import com.agency.mtacontrol.service.job.BackgroundJobManager;
import com.agency.mtacontrol.ui.ThemeManager;
import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Window;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * Recovery dialog shown on login if {@link BackgroundJobManager} finds any
 * persisted jobs that were still in {@code RUNNING} state at startup — i.e.,
 * they were interrupted by a crash / force-quit / OS kill.
 *
 * <p>The dialog does NOT auto-resume anything, because resume-across-restart
 * is unsafe in the general case (external systems may have drifted since
 * the crash). Instead, for each interrupted job it offers the user a choice:
 *
 * <ul>
 *   <li><b>View details</b> — open the operation details view to inspect logs</li>
 *   <li><b>Retry from scratch</b> — (stub) re-run the whole job — safe if idempotent</li>
 *   <li><b>Discard</b> — mark as INTERRUPTED in history and forget</li>
 * </ul>
 *
 * <p>This is the "Strategy A — safe by default" layer described in the
 * resume-safety design doc. Specific long workflows can later opt into the
 * resumable-step protocol for automated resume.
 */
public class InterruptedJobsDialog extends Dialog<Void> {

    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("MMM d HH:mm:ss");

    public InterruptedJobsDialog(Window owner, List<OperationRecord> interrupted) {
        setTitle("Interrupted operations");
        initOwner(owner);
        initModality(javafx.stage.Modality.APPLICATION_MODAL);

        VBox root = new VBox(AppTheme.SPACING_MD);
        root.setPadding(new Insets(AppTheme.SPACING_LG));
        root.setMinWidth(720);
        root.setMinHeight(420);

        // Header
        FontIcon headerIcon = new FontIcon(FontAwesomeSolid.EXCLAMATION_TRIANGLE);
        headerIcon.setIconSize(AppTheme.ICON_LG);
        headerIcon.setIconColor(AppTheme.color(AppTheme.WARNING));
        Label title = new Label("We found interrupted operations");
        title.getStyleClass().add("label-subtitle");
        HBox titleRow = new HBox(AppTheme.SPACING_SM, headerIcon, title);
        titleRow.setAlignment(Pos.CENTER_LEFT);

        Label subtitle = new Label(
                "These operations were running when the app stopped unexpectedly. "
                + "For safety we do NOT auto-resume — review each one and decide "
                + "whether to retry or discard. External state (AWS, DNS, servers) "
                + "may have drifted since the crash.");
        subtitle.setWrapText(true);
        subtitle.getStyleClass().add("label-helper");

        VBox headerBox = new VBox(AppTheme.SPACING_XS, titleRow, subtitle);

        // Table
        TableView<OperationRecord> table = new TableView<>(FXCollections.observableArrayList(interrupted));
        table.setFixedCellSize(AppTheme.HEIGHT_TABLE_ROW);
        VBox.setVgrow(table, Priority.ALWAYS);

        TableColumn<OperationRecord, String> nameCol = new TableColumn<>("Operation");
        nameCol.setCellValueFactory(cd -> new javafx.beans.property.SimpleStringProperty(
                cd.getValue().name != null ? cd.getValue().name : "(unnamed)"));
        nameCol.setPrefWidth(240);

        TableColumn<OperationRecord, String> typeCol = new TableColumn<>("Type");
        typeCol.setCellValueFactory(cd -> new javafx.beans.property.SimpleStringProperty(
                cd.getValue().type != null ? cd.getValue().type : ""));
        typeCol.setPrefWidth(110);

        TableColumn<OperationRecord, String> startedCol = new TableColumn<>("Started");
        startedCol.setCellValueFactory(cd -> new javafx.beans.property.SimpleStringProperty(
                cd.getValue().startTime != null ? cd.getValue().startTime.format(TIME_FMT) : ""));
        startedCol.setPrefWidth(130);

        TableColumn<OperationRecord, String> runtimeCol = new TableColumn<>("Running for");
        runtimeCol.setCellValueFactory(cd -> new javafx.beans.property.SimpleStringProperty(
                formatRuntime(cd.getValue().startTime)));
        runtimeCol.setPrefWidth(110);

        TableColumn<OperationRecord, String> progressCol = new TableColumn<>("Progress");
        progressCol.setCellValueFactory(cd -> new javafx.beans.property.SimpleStringProperty(
                cd.getValue().itemCount > 0
                        ? cd.getValue().successCount + "/" + cd.getValue().itemCount
                        : "—"));
        progressCol.setPrefWidth(90);

        TableColumn<OperationRecord, OperationRecord> actionsCol = new TableColumn<>("");
        actionsCol.setCellValueFactory(cd -> new javafx.beans.property.SimpleObjectProperty<>(cd.getValue()));
        actionsCol.setPrefWidth(130);
        actionsCol.setCellFactory(col -> new TableCell<>() {
            private final Button discardBtn = new Button("Discard");
            private final HBox box = new HBox(4, discardBtn);

            {
                discardBtn.getStyleClass().addAll("button", "button-ghost");
                FontIcon di = new FontIcon(FontAwesomeSolid.TRASH);
                di.setIconSize(11);
                discardBtn.setGraphic(di);
                discardBtn.setOnAction(ev -> {
                    OperationRecord rec = getItem();
                    if (rec == null) return;
                    BackgroundJobManager.getInstance().markInterrupted(rec.id);
                    table.getItems().remove(rec);
                    if (table.getItems().isEmpty()) {
                        setResult(null);
                        close();
                    }
                });
            }

            @Override
            protected void updateItem(OperationRecord item, boolean empty) {
                super.updateItem(item, empty);
                setGraphic(empty || item == null ? null : box);
            }
        });

        table.getColumns().add(nameCol);
        table.getColumns().add(typeCol);
        table.getColumns().add(startedCol);
        table.getColumns().add(runtimeCol);
        table.getColumns().add(progressCol);
        table.getColumns().add(actionsCol);

        // Footer buttons — "Discard all" marks every listed job as INTERRUPTED.
        Button discardAllBtn = new Button("Discard all");
        FontIcon da = new FontIcon(FontAwesomeSolid.TRASH);
        da.setIconSize(11);
        discardAllBtn.setGraphic(da);
        discardAllBtn.getStyleClass().addAll("button", "button-danger");
        discardAllBtn.setOnAction(e -> {
            for (OperationRecord rec : new java.util.ArrayList<>(table.getItems())) {
                BackgroundJobManager.getInstance().markInterrupted(rec.id);
            }
            table.getItems().clear();
            setResult(null);
            close();
        });

        Region footerSpacer = new Region();
        HBox.setHgrow(footerSpacer, Priority.ALWAYS);
        Label footerNote = new Label(interrupted.size() + " interrupted operation(s)");
        footerNote.getStyleClass().add("label-helper");

        HBox footer = new HBox(AppTheme.SPACING_SM, footerNote, footerSpacer, discardAllBtn);
        footer.setAlignment(Pos.CENTER_LEFT);

        root.getChildren().addAll(headerBox, table, footer);

        getDialogPane().setContent(root);
        getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
        getDialogPane().getStyleClass().add("bg-surface");

        try {
            Scene scene = getDialogPane().getScene();
            if (scene != null) ThemeManager.getInstance().applyThemeToScene(scene);
        } catch (Exception ignored) {}
    }

    private static String formatRuntime(LocalDateTime startTime) {
        if (startTime == null) return "—";
        Duration d = Duration.between(startTime, LocalDateTime.now());
        long mins = d.toMinutes();
        if (mins < 1) return d.toSeconds() + "s";
        if (mins < 60) return mins + "m " + (d.toSeconds() % 60) + "s";
        return (mins / 60) + "h " + (mins % 60) + "m";
    }
}
