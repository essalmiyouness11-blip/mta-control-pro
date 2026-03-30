package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.model.RoleConfig;
import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.geometry.*;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

/**
 * Dialog for adding or editing a single IAM role configuration.
 */
public class RoleEditDialog extends Dialog<RoleConfig> {

    private final TextField nameField;
    private final TextField roleArnField;
    private final TextField mfaSerialField;
    private final TextField externalIdField;
    private final ComboBox<String> sessionDurationCombo;
    private final CheckBox defaultCheckBox;
    private final boolean isEdit;

    public RoleEditDialog(RoleConfig existingRole) {
        this.isEdit = existingRole != null;
        setTitle(isEdit ? "Edit Role" : "Add Role");
        setResizable(true);

        DialogPane pane = getDialogPane();
        pane.setPrefWidth(500);
        pane.setMinWidth(420);

        // Header
        VBox header = new VBox(4);
        header.setPadding(new Insets(20, 24, 16, 24));
        header.setStyle("-fx-background-color: " + AppTheme.BG_SECONDARY + "; -fx-border-color: " + AppTheme.BORDER + "; -fx-border-width: 0 0 1 0;");

        HBox titleRow = new HBox(12);
        titleRow.setAlignment(Pos.CENTER_LEFT);
        FontIcon icon = new FontIcon(FontAwesomeSolid.USER_SHIELD);
        icon.setIconSize(20);
        icon.setIconColor(Color.web(AppTheme.PRIMARY));
        Label title = new Label(isEdit ? "Edit IAM Role" : "Add IAM Role");
        title.setStyle("-fx-font-size: 18px; -fx-font-weight: 600; -fx-text-fill: " + AppTheme.TEXT_PRIMARY + ";");
        titleRow.getChildren().addAll(icon, title);

        Label subtitle = new Label("Configure role ARN, MFA device, and session settings");
        subtitle.setStyle("-fx-font-size: 13px; -fx-text-fill: " + AppTheme.TEXT_SECONDARY + ";");
        header.getChildren().addAll(titleRow, subtitle);
        pane.setHeader(header);

        // Content
        VBox content = new VBox(16);
        content.setPadding(new Insets(20));

        nameField = new TextField();
        nameField.setPromptText("e.g., Admin, ReadOnly, Operator");
        nameField.setPrefHeight(40);
        nameField.setStyle("-fx-font-size: 14px; -fx-background-radius: 8; -fx-border-radius: 8; -fx-border-color: " + AppTheme.BORDER + "; -fx-padding: 8 12;");

        roleArnField = new TextField();
        roleArnField.setPromptText("arn:aws:iam::123456789012:role/MyRole");
        roleArnField.setPrefHeight(40);
        roleArnField.setStyle("-fx-font-size: 14px; -fx-background-radius: 8; -fx-border-radius: 8; -fx-border-color: " + AppTheme.BORDER + "; -fx-padding: 8 12;");

        mfaSerialField = new TextField();
        mfaSerialField.setPromptText("arn:aws:iam::123456789012:mfa/username (optional)");
        mfaSerialField.setPrefHeight(40);
        mfaSerialField.setStyle("-fx-font-size: 14px; -fx-background-radius: 8; -fx-border-radius: 8; -fx-border-color: " + AppTheme.BORDER + "; -fx-padding: 8 12;");

        externalIdField = new TextField();
        externalIdField.setPromptText("Optional external ID");
        externalIdField.setPrefHeight(40);
        externalIdField.setStyle("-fx-font-size: 14px; -fx-background-radius: 8; -fx-border-radius: 8; -fx-border-color: " + AppTheme.BORDER + "; -fx-padding: 8 12;");

        sessionDurationCombo = new ComboBox<>();
        sessionDurationCombo.getItems().addAll("1 hour", "2 hours", "4 hours", "8 hours", "12 hours");
        sessionDurationCombo.setValue("8 hours");
        sessionDurationCombo.setMaxWidth(Double.MAX_VALUE);
        sessionDurationCombo.setPrefHeight(40);

        defaultCheckBox = new CheckBox("Set as default role");
        defaultCheckBox.setStyle("-fx-font-size: 13px; -fx-text-fill: " + AppTheme.TEXT_PRIMARY + ";");

        content.getChildren().addAll(
            createFieldGroup("Role Name *", "A friendly name to identify this role", nameField),
            createFieldGroup("IAM Role ARN *", "The ARN of the IAM role to assume", roleArnField),
            createFieldGroup("MFA Serial Number", "MFA device ARN (required if role needs MFA)", mfaSerialField),
            createFieldGroup("External ID", "External ID for additional security", externalIdField),
            createFieldGroup("Session Duration", "How long credentials remain valid", sessionDurationCombo),
            defaultCheckBox
        );

        ScrollPane scrollPane = new ScrollPane(content);
        scrollPane.setFitToWidth(true);
        scrollPane.setStyle("-fx-background-color: transparent;");
        pane.setContent(scrollPane);

        // Buttons
        ButtonType saveType = new ButtonType(isEdit ? "Save" : "Add Role", ButtonBar.ButtonData.OK_DONE);
        pane.getButtonTypes().addAll(saveType, ButtonType.CANCEL);

        // Style buttons
        Button saveBtn = (Button) pane.lookupButton(saveType);
        saveBtn.setStyle(AppTheme.buttonStyle(AppTheme.PRIMARY, "white"));
        javafx.scene.Node cancelBtn = pane.lookupButton(ButtonType.CANCEL);
        if (cancelBtn != null) cancelBtn.getStyleClass().add("button-ghost");

        // Validation
        saveBtn.addEventFilter(javafx.event.ActionEvent.ACTION, event -> {
            if (nameField.getText().trim().isEmpty() || roleArnField.getText().trim().isEmpty()) {
                if (nameField.getText().trim().isEmpty())
                    nameField.setStyle(nameField.getStyle() + "; -fx-border-color: " + AppTheme.DANGER + ";");
                if (roleArnField.getText().trim().isEmpty())
                    roleArnField.setStyle(roleArnField.getStyle() + "; -fx-border-color: " + AppTheme.DANGER + ";");
                ToastNotification.warning("Role name and ARN are required");
                event.consume();
            }
        });

        // Populate if editing
        if (existingRole != null) {
            nameField.setText(existingRole.getName() != null ? existingRole.getName() : "");
            roleArnField.setText(existingRole.getRoleArn() != null ? existingRole.getRoleArn() : "");
            mfaSerialField.setText(existingRole.getMfaSerialNumber() != null ? existingRole.getMfaSerialNumber() : "");
            externalIdField.setText(existingRole.getExternalId() != null ? existingRole.getExternalId() : "");
            defaultCheckBox.setSelected(existingRole.isDefault());
            int mins = existingRole.getSessionDurationMinutes();
            sessionDurationCombo.setValue(mins <= 60 ? "1 hour" : mins <= 120 ? "2 hours" : mins <= 240 ? "4 hours" : mins <= 480 ? "8 hours" : "12 hours");
        }

        // Result converter
        setResultConverter(bt -> {
            if (bt == saveType) {
                RoleConfig role = existingRole != null ? existingRole : new RoleConfig();
                role.setName(nameField.getText().trim());
                role.setRoleArn(roleArnField.getText().trim());
                role.setMfaSerialNumber(mfaSerialField.getText().trim().isEmpty() ? null : mfaSerialField.getText().trim());
                role.setExternalId(externalIdField.getText().trim().isEmpty() ? null : externalIdField.getText().trim());
                role.setDefault(defaultCheckBox.isSelected());
                String dur = sessionDurationCombo.getValue();
                role.setSessionDurationMinutes(dur.startsWith("1") ? 60 : dur.startsWith("2") ? 120 : dur.startsWith("4") ? 240 : dur.startsWith("12") ? 720 : 480);
                return role;
            }
            return null;
        });
    }

    private VBox createFieldGroup(String label, String help, javafx.scene.Node field) {
        VBox group = new VBox(4);
        Label l = new Label(label);
        l.setStyle("-fx-font-size: 13px; -fx-font-weight: 600; -fx-text-fill: " + AppTheme.TEXT_PRIMARY + ";");
        Label h = new Label(help);
        h.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.TEXT_TERTIARY + ";");
        group.getChildren().addAll(l, h, field);
        return group;
    }
}
