package com.agency.mtacontrol.automation.ui;

import com.agency.mtacontrol.automation.model.WorkflowNode;
import com.agency.mtacontrol.automation.model.WorkflowNode.ConfigField;
import com.agency.mtacontrol.automation.model.WorkflowNode.ConfigFieldType;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import com.agency.mtacontrol.ui.theme.AppTheme;

import java.util.function.Consumer;

/**
 * Enhanced property editor panel for editing workflow node configurations.
 * Includes guidance, field descriptions, examples, and validation hints.
 */
public class NodePropertyEditor extends VBox {

    private WorkflowNode currentNode;
    private Consumer<WorkflowNode> onNodeChanged;

    private Label titleLabel;
    private Label categoryLabel;
    private TextField nameField;
    private TextArea descriptionField;
    private CheckBox enabledCheckbox;
    private VBox configFieldsContainer;
    private VBox emptyState;
    private VBox guidanceSection;
    private ScrollPane scrollPane;

    public NodePropertyEditor() {
        setSpacing(0);
        setPadding(new Insets(0));
        setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-border-color: " + AppTheme.border() + "; -fx-border-width: 0 0 0 1;");
        setPrefWidth(320);
        setMinWidth(280);

        buildUI();
        showEmptyState();
    }

    private void buildUI() {
        // Header section
        VBox headerSection = createHeaderSection();

        // Scrollable content
        scrollPane = new ScrollPane();
        scrollPane.setFitToWidth(true);
        scrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scrollPane.setStyle("-fx-background-color: transparent; -fx-background: transparent;");
        VBox.setVgrow(scrollPane, Priority.ALWAYS);

        VBox content = new VBox(12);
        content.setPadding(new Insets(12));

        // Guidance section (collapsible)
        guidanceSection = createGuidanceSection();

        // Basic properties section
        VBox basicSection = createSection("Basic Properties", FontAwesomeSolid.INFO_CIRCLE);

        // Name field
        nameField = new TextField();
        nameField.setPromptText("Enter node name");
        styleTextField(nameField);
        nameField.textProperty().addListener((obs, old, val) -> {
            if (currentNode != null) {
                currentNode.setName(val);
                titleLabel.setText(val);
                notifyNodeChanged();
            }
        });
        basicSection.getChildren().add(createFieldRow("Name", nameField, true, "Unique name for this node"));

        // Description field
        descriptionField = new TextArea();
        descriptionField.setPromptText("Optional description");
        descriptionField.setPrefRowCount(2);
        descriptionField.setWrapText(true);
        styleTextArea(descriptionField);
        descriptionField.textProperty().addListener((obs, old, val) -> {
            if (currentNode != null) {
                currentNode.setDescription(val);
                notifyNodeChanged();
            }
        });
        basicSection.getChildren().add(createFieldRow("Description", descriptionField, false, "Add notes about this node"));

        // Enabled checkbox
        enabledCheckbox = new CheckBox("Enabled");
        enabledCheckbox.setSelected(true);
        enabledCheckbox.setStyle("-fx-text-fill: " + AppTheme.textPrimary() + ";");
        enabledCheckbox.selectedProperty().addListener((obs, old, val) -> {
            if (currentNode != null) {
                currentNode.setEnabled(val);
                notifyNodeChanged();
            }
        });
        basicSection.getChildren().add(enabledCheckbox);

        content.getChildren().addAll(guidanceSection, basicSection);

        // Configuration section
        VBox configSection = createSection("Configuration", FontAwesomeSolid.SLIDERS_H);
        configFieldsContainer = new VBox(14);
        configSection.getChildren().add(configFieldsContainer);
        content.getChildren().add(configSection);

        scrollPane.setContent(content);

        // Empty state
        emptyState = createEmptyState();

        getChildren().addAll(headerSection, scrollPane, emptyState);
    }

    private VBox createHeaderSection() {
        VBox headerSection = new VBox(4);
        headerSection.setPadding(new Insets(14, 16, 14, 16));
        headerSection.setStyle("-fx-background-color: " + AppTheme.bgSecondary() + "; " +
                "-fx-border-color: " + AppTheme.border() + "; -fx-border-width: 0 0 1 0;");

        HBox titleRow = new HBox(8);
        titleRow.setAlignment(Pos.CENTER_LEFT);

        FontIcon nodeIcon = new FontIcon(FontAwesomeSolid.CUBE);
        nodeIcon.setIconSize(16);
        nodeIcon.setIconColor(Color.web(AppTheme.PRIMARY));

        titleLabel = new Label("Node Properties");
        titleLabel.setFont(Font.font("System", FontWeight.BOLD, 15));
        titleLabel.setTextFill(Color.web(AppTheme.textPrimary()));

        titleRow.getChildren().addAll(nodeIcon, titleLabel);

        categoryLabel = new Label("");
        categoryLabel.setFont(Font.font("System", FontWeight.NORMAL, 11));
        categoryLabel.setTextFill(Color.web(AppTheme.textSecondary()));

        headerSection.getChildren().addAll(titleRow, categoryLabel);
        return headerSection;
    }

    private VBox createGuidanceSection() {
        VBox section = new VBox(8);
        section.setPadding(new Insets(12));
        section.setStyle("-fx-background-color: #E6F2FF; -fx-background-radius: 6; -fx-border-color: #B3D4FF; -fx-border-radius: 6;");

        HBox headerRow = new HBox(8);
        headerRow.setAlignment(Pos.CENTER_LEFT);

        FontIcon helpIcon = new FontIcon(FontAwesomeSolid.LIGHTBULB);
        helpIcon.setIconSize(14);
        helpIcon.setIconColor(Color.web(AppTheme.PRIMARY));

        Label helpTitle = new Label("Guidance");
        helpTitle.setFont(Font.font("System", FontWeight.BOLD, 12));
        helpTitle.setTextFill(Color.web(AppTheme.PRIMARY));

        headerRow.getChildren().addAll(helpIcon, helpTitle);

        section.getChildren().add(headerRow);
        return section;
    }

    private VBox createEmptyState() {
        VBox empty = new VBox(12);
        empty.setAlignment(Pos.CENTER);
        empty.setPadding(new Insets(60, 20, 60, 20));

        FontIcon emptyIcon = new FontIcon(FontAwesomeSolid.HAND_POINTER);
        emptyIcon.setIconSize(40);
        emptyIcon.setIconColor(Color.web("#C1C7D0"));

        Label emptyTitle = new Label("No Node Selected");
        emptyTitle.setFont(Font.font("System", FontWeight.BOLD, 14));
        emptyTitle.setTextFill(Color.web(AppTheme.textPrimary()));

        Label emptyDesc = new Label("Click on a node in the canvas to view and edit its properties");
        emptyDesc.setFont(Font.font("System", FontWeight.NORMAL, 12));
        emptyDesc.setTextFill(Color.web(AppTheme.textSecondary()));
        emptyDesc.setWrapText(true);
        emptyDesc.setMaxWidth(220);
        emptyDesc.setAlignment(Pos.CENTER);

        // Tips section
        VBox tips = new VBox(8);
        tips.setPadding(new Insets(20, 0, 0, 0));

        Label tipsTitle = new Label("Quick Tips");
        tipsTitle.setFont(Font.font("System", FontWeight.BOLD, 11));
        tipsTitle.setTextFill(Color.web("#5E6C84"));

        String[] tipTexts = {
                "Drag nodes from the palette on the left",
                "Connect nodes by dragging from output to input ports",
                "Double-click a node to edit it",
                "Use Ctrl+S to save, Ctrl+R to run"
        };

        for (String tip : tipTexts) {
            HBox tipRow = new HBox(6);
            tipRow.setAlignment(Pos.CENTER_LEFT);
            FontIcon tipIcon = new FontIcon(FontAwesomeSolid.CHECK);
            tipIcon.setIconSize(10);
            tipIcon.setIconColor(Color.web(AppTheme.SUCCESS));
            Label tipLabel = new Label(tip);
            tipLabel.setFont(Font.font("System", FontWeight.NORMAL, 11));
            tipLabel.setTextFill(Color.web(AppTheme.textSecondary()));
            tipRow.getChildren().addAll(tipIcon, tipLabel);
            tips.getChildren().add(tipRow);
        }

        tips.getChildren().add(0, tipsTitle);

        empty.getChildren().addAll(emptyIcon, emptyTitle, emptyDesc, tips);
        VBox.setVgrow(empty, Priority.ALWAYS);
        return empty;
    }

    private VBox createSection(String title, FontAwesomeSolid icon) {
        VBox section = new VBox(10);

        HBox labelBox = new HBox(6);
        labelBox.setAlignment(Pos.CENTER_LEFT);

        FontIcon sectionIcon = new FontIcon(icon);
        sectionIcon.setIconSize(12);
        sectionIcon.setIconColor(Color.web("#5E6C84"));

        Label sectionLabel = new Label(title);
        sectionLabel.setFont(Font.font("System", FontWeight.BOLD, 12));
        sectionLabel.setTextFill(Color.web("#5E6C84"));

        labelBox.getChildren().addAll(sectionIcon, sectionLabel);

        Separator separator = new Separator();
        separator.setStyle("-fx-background-color: #DFE1E6;");

        section.getChildren().addAll(labelBox, separator);
        return section;
    }

    private VBox createFieldRow(String label, Control field, boolean required, String hint) {
        VBox row = new VBox(4);

        HBox labelBox = new HBox(4);
        labelBox.setAlignment(Pos.CENTER_LEFT);

        Label fieldLabel = new Label(label);
        fieldLabel.setFont(Font.font("System", FontWeight.MEDIUM, 12));
        fieldLabel.setTextFill(Color.web(AppTheme.textPrimary()));
        labelBox.getChildren().add(fieldLabel);

        if (required) {
            Label reqLabel = new Label("*");
            reqLabel.setFont(Font.font("System", FontWeight.BOLD, 12));
            reqLabel.setTextFill(Color.web(AppTheme.DANGER));
            labelBox.getChildren().add(reqLabel);
        }

        row.getChildren().addAll(labelBox, field);

        // Add hint if provided
        if (hint != null && !hint.isEmpty()) {
            Label hintLabel = new Label(hint);
            hintLabel.setFont(Font.font("System", FontWeight.NORMAL, 10));
            hintLabel.setTextFill(Color.web(AppTheme.textSecondary()));
            hintLabel.setWrapText(true);
            row.getChildren().add(hintLabel);
        }

        return row;
    }

    private VBox createEnhancedFieldRow(ConfigField field, Region control, String nodeType) {
        VBox row = new VBox(4);

        // Label with required indicator
        HBox labelBox = new HBox(4);
        labelBox.setAlignment(Pos.CENTER_LEFT);

        Label fieldLabel = new Label(field.label());
        fieldLabel.setFont(Font.font("System", FontWeight.MEDIUM, 12));
        fieldLabel.setTextFill(Color.web(AppTheme.textPrimary()));
        labelBox.getChildren().add(fieldLabel);

        if (field.required()) {
            Label reqLabel = new Label("*");
            reqLabel.setFont(Font.font("System", FontWeight.BOLD, 12));
            reqLabel.setTextFill(Color.web(AppTheme.DANGER));
            labelBox.getChildren().add(reqLabel);
        }

        // Info button with tooltip
        if (field.description() != null && !field.description().isEmpty()) {
            FontIcon infoIcon = new FontIcon(FontAwesomeSolid.INFO_CIRCLE);
            infoIcon.setIconSize(11);
            infoIcon.setIconColor(Color.web(AppTheme.textSecondary()));
            Tooltip.install(infoIcon, new Tooltip(field.description()));
            labelBox.getChildren().add(infoIcon);
        }

        row.getChildren().addAll(labelBox, control);

        // Get field-specific guidance
        String guidance = NodeGuidance.getFieldGuidance(nodeType, field.key());
        String example = NodeGuidance.getFieldExample(nodeType, field.key());

        // Add guidance text
        if (!guidance.isEmpty() || !example.isEmpty()) {
            VBox guidanceBox = new VBox(2);

            if (!guidance.isEmpty()) {
                Label guidanceLabel = new Label(guidance);
                guidanceLabel.setFont(Font.font("System", FontWeight.NORMAL, 10));
                guidanceLabel.setTextFill(Color.web(AppTheme.textSecondary()));
                guidanceLabel.setWrapText(true);
                guidanceBox.getChildren().add(guidanceLabel);
            }

            if (!example.isEmpty()) {
                HBox exampleBox = new HBox(4);
                exampleBox.setAlignment(Pos.CENTER_LEFT);

                Label exampleLabel = new Label("Example:");
                exampleLabel.setFont(Font.font("System", FontWeight.BOLD, 10));
                exampleLabel.setTextFill(Color.web("#97A0AF"));

                Label exampleValue = new Label(example);
                exampleValue.setFont(Font.font("Monospace", FontWeight.NORMAL, 10));
                exampleValue.setTextFill(Color.web(AppTheme.PRIMARY));
                exampleValue.setStyle("-fx-background-color: " + AppTheme.bgSecondary() + "; -fx-padding: 1 4; -fx-background-radius: 2;");

                exampleBox.getChildren().addAll(exampleLabel, exampleValue);
                guidanceBox.getChildren().add(exampleBox);
            }

            row.getChildren().add(guidanceBox);
        }

        return row;
    }

    public void setNode(WorkflowNode node) {
        this.currentNode = node;

        if (node == null) {
            showEmptyState();
            return;
        }

        hideEmptyState();

        // Update header
        titleLabel.setText(node.getName());
        categoryLabel.setText(node.getCategory().getDisplayName() + " - " + formatNodeType(node.getNodeType()));

        // Update basic fields
        nameField.setText(node.getName() != null ? node.getName() : "");
        descriptionField.setText(node.getDescription() != null ? node.getDescription() : "");
        enabledCheckbox.setSelected(node.isEnabled());

        // Update guidance section
        updateGuidanceSection(node);

        // Build config fields
        buildConfigFields(node);
    }

    private void updateGuidanceSection(WorkflowNode node) {
        guidanceSection.getChildren().removeIf(n -> !(n instanceof HBox));

        NodeGuidance.NodeHelp help = NodeGuidance.getHelp(node.getNodeType());

        // Description - use dark text color with explicit CSS style
        Label descLabel = new Label(help.description());
        descLabel.setFont(Font.font("System", FontWeight.NORMAL, 11));
        descLabel.setStyle("-fx-text-fill: " + AppTheme.textPrimary() + ";");
        descLabel.setWrapText(true);
        guidanceSection.getChildren().add(descLabel);

        // Usage
        if (help.usage() != null && !help.usage().isEmpty()) {
            Label usageLabel = new Label(help.usage());
            usageLabel.setFont(Font.font("System", FontWeight.NORMAL, 11));
            usageLabel.setStyle("-fx-text-fill: #42526E;");
            usageLabel.setWrapText(true);
            usageLabel.setPadding(new Insets(4, 0, 0, 0));
            guidanceSection.getChildren().add(usageLabel);
        }

        // Tips
        if (help.tips() != null && help.tips().length > 0) {
            VBox tipsBox = new VBox(4);
            tipsBox.setPadding(new Insets(6, 0, 0, 0));

            for (String tip : help.tips()) {
                HBox tipRow = new HBox(6);
                tipRow.setAlignment(Pos.CENTER_LEFT);

                FontIcon tipIcon = new FontIcon(FontAwesomeSolid.EXCLAMATION_CIRCLE);
                tipIcon.setIconSize(10);
                tipIcon.setIconColor(Color.web("#FF8B00"));

                Label tipLabel = new Label(tip);
                tipLabel.setFont(Font.font("System", FontWeight.NORMAL, 10));
                tipLabel.setStyle("-fx-text-fill: #42526E;");
                tipLabel.setWrapText(true);

                tipRow.getChildren().addAll(tipIcon, tipLabel);
                tipsBox.getChildren().add(tipRow);
            }
            guidanceSection.getChildren().add(tipsBox);
        }

        // Output fields
        if (help.outputFields() != null && help.outputFields().length > 0) {
            VBox outputBox = new VBox(4);
            outputBox.setPadding(new Insets(6, 0, 0, 0));

            Label outputTitle = new Label("Output fields:");
            outputTitle.setFont(Font.font("System", FontWeight.BOLD, 10));
            outputTitle.setStyle("-fx-text-fill: #42526E;");
            outputBox.getChildren().add(outputTitle);

            FlowPane fieldsRow = new FlowPane(4, 4);
            fieldsRow.setAlignment(Pos.CENTER_LEFT);
            for (String field : help.outputFields()) {
                Label fieldBadge = new Label("{{" + field + "}}");
                fieldBadge.setFont(Font.font("Monospace", FontWeight.NORMAL, 9));
                fieldBadge.setStyle("-fx-background-color: #DEEBFF; -fx-padding: 2 6; -fx-background-radius: 10; -fx-text-fill: " + AppTheme.PRIMARY + ";");
                fieldsRow.getChildren().add(fieldBadge);
            }
            outputBox.getChildren().add(fieldsRow);
            guidanceSection.getChildren().add(outputBox);
        }

        // Example flow
        if (help.exampleFlow() != null && !help.exampleFlow().isEmpty()) {
            HBox flowBox = new HBox(6);
            flowBox.setPadding(new Insets(6, 0, 0, 0));
            flowBox.setAlignment(Pos.CENTER_LEFT);

            FontIcon flowIcon = new FontIcon(FontAwesomeSolid.ROUTE);
            flowIcon.setIconSize(10);
            flowIcon.setIconColor(Color.web("#6554C0"));

            Label flowLabel = new Label("Example: " + help.exampleFlow());
            flowLabel.setFont(Font.font("System", FontWeight.NORMAL, 10));
            flowLabel.setStyle("-fx-text-fill: #6554C0;");
            flowLabel.setWrapText(true);

            flowBox.getChildren().addAll(flowIcon, flowLabel);
            guidanceSection.getChildren().add(flowBox);
        }
    }

    private String formatNodeType(String nodeType) {
        if (nodeType == null) return "";
        // Convert snake_case to Title Case
        String[] parts = nodeType.split("_");
        StringBuilder sb = new StringBuilder();
        for (String part : parts) {
            if (!part.isEmpty()) {
                sb.append(Character.toUpperCase(part.charAt(0)));
                if (part.length() > 1) {
                    sb.append(part.substring(1));
                }
                sb.append(" ");
            }
        }
        return sb.toString().trim();
    }

    private void buildConfigFields(WorkflowNode node) {
        configFieldsContainer.getChildren().clear();

        for (ConfigField field : node.getConfigFields()) {
            Region control = createConfigControl(field, node);
            if (control != null) {
                VBox row = createEnhancedFieldRow(field, control, node.getNodeType());
                configFieldsContainer.getChildren().add(row);
            }
        }

        if (configFieldsContainer.getChildren().isEmpty()) {
            VBox noConfig = new VBox(6);
            noConfig.setAlignment(Pos.CENTER);
            noConfig.setPadding(new Insets(12));
            noConfig.setStyle("-fx-background-color: " + AppTheme.bgSecondary() + "; -fx-background-radius: 4;");

            FontIcon icon = new FontIcon(FontAwesomeSolid.CHECK_CIRCLE);
            icon.setIconSize(20);
            icon.setIconColor(Color.web(AppTheme.SUCCESS));

            Label label = new Label("No configuration needed");
            label.setFont(Font.font("System", FontWeight.NORMAL, 12));
            label.setTextFill(Color.web(AppTheme.textSecondary()));

            noConfig.getChildren().addAll(icon, label);
            configFieldsContainer.getChildren().add(noConfig);
        }
    }

    private Region createConfigControl(ConfigField field, WorkflowNode node) {
        Object currentValue = node.getConfigValue(field.key(), field.defaultValue());

        return switch (field.type()) {
            case STRING -> {
                TextField tf = new TextField();
                tf.setPromptText("Enter " + field.label().toLowerCase());
                tf.setText(currentValue != null ? currentValue.toString() : "");
                styleTextField(tf);
                tf.textProperty().addListener((obs, old, val) -> {
                    node.setConfigValue(field.key(), val);
                    notifyNodeChanged();
                });
                yield tf;
            }

            case TEXT -> {
                TextArea ta = new TextArea();
                ta.setPromptText("Enter " + field.label().toLowerCase());
                ta.setText(currentValue != null ? currentValue.toString() : "");
                ta.setPrefRowCount(3);
                ta.setWrapText(true);
                styleTextArea(ta);
                ta.textProperty().addListener((obs, old, val) -> {
                    node.setConfigValue(field.key(), val);
                    notifyNodeChanged();
                });
                yield ta;
            }

            case NUMBER -> {
                Spinner<Integer> spinner = new Spinner<>(0, Integer.MAX_VALUE,
                        currentValue instanceof Number ? ((Number) currentValue).intValue() : 0);
                spinner.setEditable(true);
                spinner.setMaxWidth(Double.MAX_VALUE);
                spinner.getStyleClass().add(Spinner.STYLE_CLASS_SPLIT_ARROWS_HORIZONTAL);
                spinner.valueProperty().addListener((obs, old, val) -> {
                    node.setConfigValue(field.key(), val);
                    notifyNodeChanged();
                });
                yield spinner;
            }

            case BOOLEAN -> {
                CheckBox cb = new CheckBox();
                cb.setSelected(currentValue instanceof Boolean ? (Boolean) currentValue : false);
                cb.selectedProperty().addListener((obs, old, val) -> {
                    node.setConfigValue(field.key(), val);
                    notifyNodeChanged();
                });
                yield cb;
            }

            case SELECT -> {
                ComboBox<String> combo = new ComboBox<>();
                if (field.options() != null) {
                    combo.getItems().addAll(field.options());
                }
                combo.setValue(currentValue != null ? currentValue.toString() : "");
                combo.setMaxWidth(Double.MAX_VALUE);
                combo.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-border-color: " + AppTheme.border() + "; -fx-border-radius: 3;");
                combo.valueProperty().addListener((obs, old, val) -> {
                    node.setConfigValue(field.key(), val);
                    notifyNodeChanged();
                });
                yield combo;
            }

            case CRON -> {
                VBox cronBox = new VBox(4);
                TextField tf = new TextField();
                tf.setPromptText("0 0 * * * (cron expression)");
                tf.setText(currentValue != null ? currentValue.toString() : "");
                styleTextField(tf);
                tf.textProperty().addListener((obs, old, val) -> {
                    node.setConfigValue(field.key(), val);
                    notifyNodeChanged();
                });

                // Quick cron presets
                HBox presets = new HBox(4);
                String[] cronPresets = {"* * * * *", "*/5 * * * *", "0 * * * *", "0 0 * * *"};
                String[] cronLabels = {"1m", "5m", "1h", "Daily"};
                for (int i = 0; i < cronPresets.length; i++) {
                    Button preset = new Button(cronLabels[i]);
                    preset.setStyle("-fx-font-size: 9; -fx-padding: 2 6; -fx-background-color: " + AppTheme.bgSecondary() + "; -fx-border-color: " + AppTheme.border() + "; -fx-border-radius: 2; -fx-background-radius: 2;");
                    String cronValue = cronPresets[i];
                    preset.setOnAction(e -> tf.setText(cronValue));
                    presets.getChildren().add(preset);
                }

                cronBox.getChildren().addAll(tf, presets);
                yield cronBox;
            }

            case JSON -> {
                TextArea ta = new TextArea();
                ta.setPromptText("{ }");
                ta.setText(currentValue != null ? currentValue.toString() : "{}");
                ta.setPrefRowCount(4);
                ta.setFont(Font.font("Monospace", 11));
                ta.setStyle("-fx-background-color: #1E1E1E; -fx-text-fill: #D4D4D4; -fx-border-radius: 3;");
                ta.textProperty().addListener((obs, old, val) -> {
                    node.setConfigValue(field.key(), val);
                    notifyNodeChanged();
                });
                yield ta;
            }

            case PASSWORD -> {
                PasswordField pf = new PasswordField();
                pf.setPromptText("Enter " + field.label().toLowerCase());
                pf.setText(currentValue != null ? currentValue.toString() : "");
                styleTextField(pf);
                pf.textProperty().addListener((obs, old, val) -> {
                    node.setConfigValue(field.key(), val);
                    notifyNodeChanged();
                });
                yield pf;
            }

            case SERVER_SELECT, IP_SELECT, DOMAIN_SELECT -> {
                ComboBox<String> combo = new ComboBox<>();
                combo.setEditable(true);
                combo.setPromptText("Select or enter...");
                combo.setValue(currentValue != null ? currentValue.toString() : "");
                combo.setMaxWidth(Double.MAX_VALUE);
                combo.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-border-color: " + AppTheme.border() + "; -fx-border-radius: 3;");
                combo.valueProperty().addListener((obs, old, val) -> {
                    node.setConfigValue(field.key(), val);
                    notifyNodeChanged();
                });
                yield combo;
            }
        };
    }

    private void styleTextField(TextField tf) {
        tf.setStyle(
                "-fx-background-color: " + AppTheme.surface() + "; " +
                "-fx-border-color: " + AppTheme.border() + "; " +
                "-fx-border-radius: 4; " +
                "-fx-background-radius: 4; " +
                "-fx-padding: 6 8;"
        );
        tf.focusedProperty().addListener((obs, old, focused) -> {
            if (focused) {
                tf.setStyle(tf.getStyle().replace("-fx-border-color: #DFE1E6", "-fx-border-color: #0052CC"));
            } else {
                tf.setStyle(tf.getStyle().replace("-fx-border-color: #0052CC", "-fx-border-color: #DFE1E6"));
            }
        });
    }

    private void styleTextArea(TextArea ta) {
        ta.setStyle(
                "-fx-background-color: " + AppTheme.surface() + "; " +
                "-fx-border-color: " + AppTheme.border() + "; " +
                "-fx-border-radius: 4; " +
                "-fx-background-radius: 4;"
        );
    }

    private void showEmptyState() {
        emptyState.setVisible(true);
        emptyState.setManaged(true);
        scrollPane.setVisible(false);
        scrollPane.setManaged(false);
    }

    private void hideEmptyState() {
        emptyState.setVisible(false);
        emptyState.setManaged(false);
        scrollPane.setVisible(true);
        scrollPane.setManaged(true);
    }

    public void setOnNodeChanged(Consumer<WorkflowNode> handler) {
        this.onNodeChanged = handler;
    }

    private void notifyNodeChanged() {
        if (onNodeChanged != null && currentNode != null) {
            onNodeChanged.accept(currentNode);
        }
    }
}
