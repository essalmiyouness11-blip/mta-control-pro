package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.model.PersonalVault;
import com.agency.mtacontrol.model.PersonalVault.PersonalSecret;
import com.agency.mtacontrol.model.PersonalVault.SecretType;
import com.agency.mtacontrol.security.UserSession;
import com.agency.mtacontrol.security.VaultService;
import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Objects;

/**
 * User-private secret store — SSH keys, API tokens, personal passwords kept
 * separate from the org-shared Team Vault. Each user sees only their own
 * secrets; values are persisted to {@code users/<username>/personal-vault.enc}.
 */
public class PersonalVaultDialog extends BaseDialog<Void> {

    private static final Logger log = LoggerFactory.getLogger(PersonalVaultDialog.class);

    private final VaultService vaultService;
    private final String username;
    private PersonalVault model;
    private final ObservableList<PersonalSecret> rows = FXCollections.observableArrayList();
    private TableView<PersonalSecret> table;

    public PersonalVaultDialog(VaultService vaultService) {
        super("Personal Vault", FontAwesomeSolid.USER_SHIELD, DialogType.DEFAULT);
        this.vaultService = Objects.requireNonNull(vaultService, "vaultService");
        this.username = UserSession.getInstance().getUsername();

        setHeaderDescription("Your own SSH keys, API tokens, and personal secrets — not visible to other team members");
        setResponsiveSize(0.55, 0.7, 720, 1000, 480, 720);
        setResultConverter(btn -> null);

        this.model = vaultService.loadPersonalVault(username);
        if (model == null) {
            // Vault locked — show locked state
            Label locked = new Label("Vault is locked. Sign in again to access your personal secrets.");
            locked.setStyle("-fx-text-fill: " + AppTheme.textSecondary() + "; -fx-padding: 24;");
            addContent(locked);
        } else {
            rows.setAll(model.getSecrets());
            addContent(buildContent());
        }

        Button close = new Button("Close");
        styleSecondaryButton(close);
        close.setOnAction(e -> close());
        setFooterButtons(close);
    }

    private Node buildContent() {
        VBox root = new VBox(12);
        root.setPadding(new Insets(16));

        // Toolbar
        HBox toolbar = new HBox(8);
        toolbar.setAlignment(Pos.CENTER_LEFT);

        Button addBtn = primaryIconButton("Add", FontAwesomeSolid.PLUS);
        addBtn.setOnAction(e -> openEditor(null));

        Button editBtn = iconButton("Edit", FontAwesomeSolid.PEN);
        editBtn.setOnAction(e -> {
            PersonalSecret sel = table.getSelectionModel().getSelectedItem();
            if (sel != null) openEditor(sel);
        });
        editBtn.disableProperty().bind(table == null ? null : javafx.beans.binding.Bindings.isNull(
                table != null ? table.getSelectionModel().selectedItemProperty() : null));

        Button deleteBtn = iconButton("Delete", FontAwesomeSolid.TRASH);
        deleteBtn.setOnAction(e -> deleteSelected());

        Button copyBtn = iconButton("Copy Value", FontAwesomeSolid.COPY);
        copyBtn.setOnAction(e -> copySelectedValue());

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Label countLabel = new Label();
        countLabel.setStyle("-fx-text-fill: " + AppTheme.textSecondary() + "; -fx-font-size: 12px;");
        rows.addListener((javafx.collections.ListChangeListener<PersonalSecret>)
                c -> countLabel.setText(rows.size() + " secret" + (rows.size() == 1 ? "" : "s")));
        countLabel.setText(rows.size() + " secret" + (rows.size() == 1 ? "" : "s"));

        toolbar.getChildren().addAll(addBtn, editBtn, deleteBtn, copyBtn, spacer, countLabel);

        // Table
        table = new TableView<>(rows);
        table.setPlaceholder(new Label("No personal secrets yet. Click Add to store your first one."));
        table.setRowFactory(tv -> {
            TableRow<PersonalSecret> r = new TableRow<>();
            r.setOnMouseClicked(ev -> {
                if (ev.getClickCount() == 2 && !r.isEmpty()) openEditor(r.getItem());
            });
            return r;
        });

        TableColumn<PersonalSecret, String> nameCol = new TableColumn<>("Name");
        nameCol.setCellValueFactory(cd -> new javafx.beans.property.SimpleStringProperty(cd.getValue().getName()));
        nameCol.setPrefWidth(200);

        TableColumn<PersonalSecret, String> typeCol = new TableColumn<>("Type");
        typeCol.setCellValueFactory(cd -> new javafx.beans.property.SimpleStringProperty(
                cd.getValue().getType() != null ? cd.getValue().getType().name() : ""));
        typeCol.setPrefWidth(110);

        TableColumn<PersonalSecret, String> accountCol = new TableColumn<>("Account");
        accountCol.setCellValueFactory(cd -> new javafx.beans.property.SimpleStringProperty(
                cd.getValue().getAccountName() != null ? cd.getValue().getAccountName() : ""));
        accountCol.setPrefWidth(150);

        TableColumn<PersonalSecret, String> valueCol = new TableColumn<>("Value");
        valueCol.setCellValueFactory(cd -> new javafx.beans.property.SimpleStringProperty(
                maskValue(cd.getValue().getValue())));
        valueCol.setPrefWidth(140);

        TableColumn<PersonalSecret, String> notesCol = new TableColumn<>("Notes");
        notesCol.setCellValueFactory(cd -> new javafx.beans.property.SimpleStringProperty(
                cd.getValue().getNotes() != null ? cd.getValue().getNotes() : ""));
        notesCol.setPrefWidth(180);

        table.getColumns().addAll(nameCol, typeCol, accountCol, valueCol, notesCol);
        VBox.setVgrow(table, Priority.ALWAYS);

        root.getChildren().addAll(toolbar, table);
        return root;
    }

    private Button primaryIconButton(String text, org.kordamp.ikonli.Ikon icon) {
        Button b = iconButton(text, icon);
        b.setStyle("-fx-background-color: " + AppTheme.PRIMARY + "; -fx-text-fill: white;");
        return b;
    }

    private Button iconButton(String text, org.kordamp.ikonli.Ikon icon) {
        Button b = new Button(text);
        FontIcon fi = new FontIcon(icon);
        fi.setIconSize(13);
        fi.setIconColor(Color.web(AppTheme.textPrimary()));
        b.setGraphic(fi);
        return b;
    }

    private String maskValue(String v) {
        if (v == null || v.isEmpty()) return "";
        return "••••••••";
    }

    private void copySelectedValue() {
        PersonalSecret sel = table.getSelectionModel().getSelectedItem();
        if (sel == null || sel.getValue() == null) return;
        ClipboardContent cc = new ClipboardContent();
        cc.putString(sel.getValue());
        Clipboard.getSystemClipboard().setContent(cc);
        ToastNotification.success("Value copied to clipboard", 2000);
    }

    private void deleteSelected() {
        PersonalSecret sel = table.getSelectionModel().getSelectedItem();
        if (sel == null) return;
        Alert a = new Alert(Alert.AlertType.CONFIRMATION,
                "Delete secret '" + sel.getName() + "'? This cannot be undone.",
                ButtonType.CANCEL, ButtonType.OK);
        a.setHeaderText("Confirm delete");
        a.showAndWait().filter(bt -> bt == ButtonType.OK).ifPresent(bt -> {
            rows.remove(sel);
            model.setSecrets(new java.util.ArrayList<>(rows));
            persist();
        });
    }

    private void openEditor(PersonalSecret existing) {
        SecretEditor editor = new SecretEditor(existing);
        editor.showAndWait().ifPresent(saved -> {
            if (existing == null) {
                rows.add(saved);
            } else {
                int idx = rows.indexOf(existing);
                if (idx >= 0) rows.set(idx, saved);
            }
            model.setSecrets(new java.util.ArrayList<>(rows));
            persist();
        });
    }

    private void persist() {
        try {
            vaultService.savePersonalVaultAsync(username, model);
        } catch (Exception e) {
            log.error("Failed to save personal vault", e);
            ToastNotification.error("Failed to save: " + e.getMessage(), 5000);
        }
    }

    // ==================== Editor sub-dialog ====================

    private static class SecretEditor extends Dialog<PersonalSecret> {
        private final TextField nameField = new TextField();
        private final ComboBox<SecretType> typeCombo = new ComboBox<>(
                FXCollections.observableArrayList(SecretType.values()));
        private final TextField accountField = new TextField();
        private final TextArea valueField = new TextArea();
        private final TextArea notesField = new TextArea();

        SecretEditor(PersonalSecret existing) {
            setTitle(existing == null ? "Add Secret" : "Edit Secret");
            DialogPane pane = getDialogPane();
            pane.getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
            // Attach theme stylesheets (parent BaseDialog does this; plain Dialog doesn't)
            try {
                var aws = getClass().getResource("/css/aws-theme.css");
                var dark = getClass().getResource("/css/dark-theme.css");
                if (aws != null) pane.getStylesheets().add(aws.toExternalForm());
                if (dark != null) pane.getStylesheets().add(dark.toExternalForm());
            } catch (Exception ignored) {}

            typeCombo.getSelectionModel().select(SecretType.OTHER);
            valueField.setPrefRowCount(4);
            valueField.setWrapText(true);
            notesField.setPrefRowCount(2);
            notesField.setWrapText(true);

            if (existing != null) {
                nameField.setText(existing.getName());
                typeCombo.getSelectionModel().select(existing.getType() != null ? existing.getType() : SecretType.OTHER);
                accountField.setText(existing.getAccountName());
                valueField.setText(existing.getValue());
                notesField.setText(existing.getNotes());
            }

            GridPane grid = new GridPane();
            grid.setHgap(10);
            grid.setVgap(10);
            grid.setPadding(new Insets(16));
            int r = 0;
            grid.add(new Label("Name"), 0, r);        grid.add(nameField, 1, r++);
            grid.add(new Label("Type"), 0, r);        grid.add(typeCombo, 1, r++);
            grid.add(new Label("Account"), 0, r);     grid.add(accountField, 1, r++);
            grid.add(new Label("Value"), 0, r);       grid.add(valueField, 1, r++);
            grid.add(new Label("Notes"), 0, r);       grid.add(notesField, 1, r++);

            ColumnConstraints c0 = new ColumnConstraints();
            ColumnConstraints c1 = new ColumnConstraints();
            c1.setHgrow(Priority.ALWAYS);
            c1.setPrefWidth(360);
            grid.getColumnConstraints().addAll(c0, c1);

            pane.setContent(grid);

            setResultConverter(bt -> {
                if (bt != ButtonType.OK) return null;
                if (nameField.getText() == null || nameField.getText().isBlank()) return null;
                PersonalSecret s = existing != null ? existing : new PersonalSecret();
                s.setName(nameField.getText().trim());
                s.setType(typeCombo.getValue() != null ? typeCombo.getValue() : SecretType.OTHER);
                s.setAccountName(accountField.getText());
                s.setValue(valueField.getText());
                s.setNotes(notesField.getText());
                s.setLastModifiedAt(java.time.Instant.now());
                return s;
            });
        }
    }
}
