package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.stage.Modality;
import javafx.stage.StageStyle;
import org.kordamp.ikonli.Ikon;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

/**
 * Standardized base dialog with consistent Atlassian-style theming.
 * All application dialogs should extend this class for consistency.
 */
public abstract class BaseDialog<R> extends Dialog<R> {

    public enum DialogType {
        DEFAULT, SUCCESS, WARNING, DANGER, INFO
    }

    protected final VBox contentContainer;
    protected final VBox headerContainer;
    protected final HBox footerContainer;
    protected final DialogPane dialogPane;
    private Label headerBadge;
    private HBox titleRow;

    // Standard colors (from centralized AppTheme)
    protected static final String COLOR_PRIMARY = AppTheme.PRIMARY;
    protected static final String COLOR_SUCCESS = AppTheme.SUCCESS;
    protected static final String COLOR_WARNING = AppTheme.WARNING;
    protected static final String COLOR_DANGER = AppTheme.DANGER;
    protected static final String COLOR_INFO = AppTheme.INFO;
    protected static final String COLOR_NEUTRAL = AppTheme.NEUTRAL;
    protected static final String COLOR_TEXT = AppTheme.textPrimary();
    protected static final String COLOR_TEXT_SUBTLE = AppTheme.textSecondary();
    protected static final String COLOR_BORDER = AppTheme.border();
    protected static final String COLOR_BACKGROUND = AppTheme.surface();
    protected static final String COLOR_BACKGROUND_SUBTLE = AppTheme.bgSecondary();

    public BaseDialog() {
        this("Dialog", null, DialogType.DEFAULT);
    }

    public BaseDialog(String title, Ikon icon, DialogType type) {
        super();
        initModality(Modality.APPLICATION_MODAL);
        initStyle(StageStyle.DECORATED);
        setTitle(title);
        setResizable(true);

        dialogPane = getDialogPane();
        dialogPane.setStyle("-fx-background-color: " + COLOR_BACKGROUND + ";");

        // Header container
        headerContainer = new VBox(8);
        headerContainer.setPadding(new Insets(20, 24, 16, 24));
        headerContainer.setStyle("-fx-background-color: " + COLOR_BACKGROUND_SUBTLE + "; " +
                "-fx-border-color: " + COLOR_BORDER + "; -fx-border-width: 0 0 1 0;");

        // Build header with icon and title
        titleRow = new HBox(12);
        titleRow.setAlignment(Pos.CENTER_LEFT);

        if (icon != null) {
            FontIcon titleIcon = new FontIcon(icon);
            titleIcon.setIconSize(24);
            titleIcon.setIconColor(Color.web(getTypeColor(type)));
            titleRow.getChildren().add(titleIcon);
        }

        Label titleLabel = new Label(title);
        titleLabel.setStyle("-fx-font-size: 18px; -fx-font-weight: 600; -fx-text-fill: " + COLOR_TEXT + ";");
        titleRow.getChildren().add(titleLabel);

        headerContainer.getChildren().add(titleRow);

        // Content container
        contentContainer = new VBox(16);
        contentContainer.setPadding(new Insets(20, 24, 20, 24));
        contentContainer.setFillWidth(true);

        // Footer container
        footerContainer = new HBox(12);
        footerContainer.setAlignment(Pos.CENTER_RIGHT);
        footerContainer.setPadding(new Insets(16, 24, 20, 24));
        footerContainer.setStyle("-fx-background-color: " + COLOR_BACKGROUND_SUBTLE + "; " +
                "-fx-border-color: " + COLOR_BORDER + "; -fx-border-width: 1 0 0 0;");

        // Main layout
        VBox mainLayout = new VBox();
        mainLayout.getChildren().addAll(headerContainer, contentContainer, footerContainer);
        VBox.setVgrow(contentContainer, Priority.ALWAYS);

        dialogPane.setContent(mainLayout);

        // Remove default header (we use custom)
        dialogPane.setHeaderText(null);
        dialogPane.setGraphic(null);

        // Add a hidden CLOSE ButtonType so Dialog.close() and the X button work.
        // Without this, JavaFX Dialog won't allow closing via close() or window X.
        dialogPane.getButtonTypes().add(ButtonType.CLOSE);
        Node closeButtonNode = dialogPane.lookupButton(ButtonType.CLOSE);
        if (closeButtonNode != null) {
            closeButtonNode.setManaged(false);
            closeButtonNode.setVisible(false);
        }

        // Apply standard dialog styling
        applyStandardStyling();

        // Apply ghost style to CANCEL and CLOSE buttons
        Node cancelBtn = dialogPane.lookupButton(ButtonType.CANCEL);
        if (cancelBtn != null) {
            cancelBtn.getStyleClass().add("button-ghost");
        }
        Node closeBtnNode = dialogPane.lookupButton(ButtonType.CLOSE);
        if (closeBtnNode != null) {
            closeBtnNode.getStyleClass().add("button-ghost");
        }

        // Fade-in animation on show
        dialogPane.setOpacity(0);
        setOnShowing(e -> {
            javafx.animation.FadeTransition ft = new javafx.animation.FadeTransition(
                javafx.util.Duration.millis(150), dialogPane);
            ft.setFromValue(0);
            ft.setToValue(1);
            ft.play();
        });

        // Enter / Ctrl+Enter to submit — activate default button
        dialogPane.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            boolean isEnter = event.getCode() == KeyCode.ENTER && !event.isShiftDown();
            boolean isCtrlEnter = event.isControlDown() && event.getCode() == KeyCode.ENTER;
            if (isEnter || isCtrlEnter) {
                // Don't consume plain Enter if focus is on TextArea (allow newlines)
                // Ctrl+Enter always submits, even from TextArea
                if (!isCtrlEnter && dialogPane.getScene() != null &&
                        dialogPane.getScene().getFocusOwner() instanceof TextArea) {
                    return;
                }
                // Find and fire the default/primary button
                for (ButtonType bt : dialogPane.getButtonTypes()) {
                    if (bt.getButtonData() == ButtonBar.ButtonData.OK_DONE ||
                        bt.getButtonData() == ButtonBar.ButtonData.APPLY) {
                        Node btn = dialogPane.lookupButton(bt);
                        if (btn instanceof Button button && !button.isDisabled()) {
                            button.fire();
                            event.consume();
                            return;
                        }
                    }
                }
            }
        });
    }

    private void applyStandardStyling() {
        // Style the dialog buttons
        dialogPane.getButtonTypes().forEach(buttonType -> {
            Button button = (Button) dialogPane.lookupButton(buttonType);
            if (button != null) {
                styleButton(button, buttonType);
            }
        });
    }

    /**
     * Style buttons based on their type.
     */
    protected void styleButton(Button button, ButtonType buttonType) {
        button.setMinWidth(100);
        button.setPrefHeight(36);
        button.setStyle("-fx-font-size: 13px; -fx-font-weight: 600; -fx-cursor: hand;");

        if (buttonType == ButtonType.OK || buttonType == ButtonType.APPLY) {
            stylePrimaryButton(button);
        } else if (buttonType == ButtonType.CANCEL || buttonType == ButtonType.CLOSE) {
            styleSecondaryButton(button);
        } else {
            styleSecondaryButton(button);
        }
    }

    /** Style a button as primary (filled). CSS handles hover/pressed/focus. */
    protected void stylePrimaryButton(Button button) {
        button.setStyle("");
        button.getStyleClass().addAll("button", "button-primary");
    }

    /** Style a button as secondary (outlined). CSS handles hover/pressed/focus. */
    protected void styleSecondaryButton(Button button) {
        button.setStyle("");
        if (!button.getStyleClass().contains("button")) {
            button.getStyleClass().add("button");
        }
    }

    /** Style a button as danger (red). CSS handles hover/pressed/focus. */
    protected void styleDangerButton(Button button) {
        button.setStyle("");
        button.getStyleClass().addAll("button", "button-danger");
    }

    /** Style a button as success (green). CSS handles hover/pressed/focus. */
    protected void styleSuccessButton(Button button) {
        button.setStyle("");
        button.getStyleClass().addAll("button", "button-success");
    }

    private String getTypeColor(DialogType type) {
        return switch (type) {
            case SUCCESS -> COLOR_SUCCESS;
            case WARNING -> COLOR_WARNING;
            case DANGER -> COLOR_DANGER;
            case INFO -> COLOR_INFO;
            default -> COLOR_PRIMARY;
        };
    }

    // ===== Helper methods for building dialog content =====

    /**
     * Add a subtitle/description to the header.
     */
    protected void setHeaderDescription(String description) {
        Label descLabel = new Label(description);
        descLabel.setStyle("-fx-font-size: 13px; -fx-text-fill: " + COLOR_TEXT_SUBTLE + ";");
        descLabel.setWrapText(true);
        headerContainer.getChildren().add(descLabel);
    }

    /**
     * Set a status badge in the dialog header (e.g., "12 IPs", "Connected").
     */
    protected void setHeaderBadge(String text, String bgColor) {
        if (headerBadge == null) {
            headerBadge = new Label();
            headerBadge.getStyleClass().add("dialog-header-badge");
            Region spacer = new Region();
            HBox.setHgrow(spacer, Priority.ALWAYS);
            titleRow.getChildren().addAll(spacer, headerBadge);
        }
        headerBadge.setText(text);
        headerBadge.setStyle("-fx-background-color: " + bgColor + "; -fx-text-fill: white; " +
            "-fx-background-radius: 10; -fx-padding: 2 10; -fx-font-size: 11px; -fx-font-weight: 600;");
        headerBadge.setVisible(true);
        headerBadge.setManaged(true);
    }

    /**
     * Create a styled section header.
     */
    protected Label createSectionHeader(String text) {
        Label label = new Label(text);
        label.setStyle("-fx-font-size: 14px; -fx-font-weight: 600; -fx-text-fill: " + COLOR_TEXT + ";");
        return label;
    }

    /**
     * Create a styled field label.
     */
    protected Label createFieldLabel(String text) {
        Label label = new Label(text);
        label.setStyle("-fx-font-size: 12px; -fx-font-weight: 600; -fx-text-fill: " + COLOR_TEXT + ";");
        return label;
    }

    /**
     * Create a styled text field.
     */
    protected TextField createStyledTextField(String promptText) {
        TextField field = new TextField();
        field.setPromptText(promptText);
        field.setStyle("-fx-font-size: 14px; -fx-padding: 8 12; " +
                "-fx-background-color: " + AppTheme.surface() + "; -fx-border-color: " + COLOR_BORDER + "; " +
                "-fx-border-radius: 8; -fx-background-radius: 8;");
        field.setPrefHeight(40);
        return field;
    }

    /**
     * Create a styled combo box.
     */
    protected <T> ComboBox<T> createStyledComboBox() {
        ComboBox<T> combo = new ComboBox<>();
        combo.setStyle("-fx-font-size: 14px; -fx-background-color: " + AppTheme.surface() + "; " +
                "-fx-border-color: " + COLOR_BORDER + "; -fx-border-radius: 8; -fx-background-radius: 8;");
        combo.setPrefHeight(40);
        combo.setMaxWidth(Double.MAX_VALUE);
        return combo;
    }

    /**
     * Create a combo box with search/filter capability.
     */
    protected <T> ComboBox<T> createSearchableComboBox(javafx.collections.ObservableList<T> items) {
        ComboBox<T> combo = new ComboBox<>();
        combo.setEditable(true);
        combo.setMaxWidth(Double.MAX_VALUE);

        javafx.collections.transformation.FilteredList<T> filteredItems = new javafx.collections.transformation.FilteredList<>(items, p -> true);
        combo.setItems(filteredItems);

        combo.getEditor().textProperty().addListener((obs, oldVal, newVal) -> {
            final T selected = combo.getSelectionModel().getSelectedItem();

            javafx.application.Platform.runLater(() -> {
                if (selected == null || !selected.toString().equals(newVal)) {
                    filteredItems.setPredicate(item -> {
                        if (newVal == null || newVal.isEmpty()) return true;
                        return item.toString().toLowerCase().contains(newVal.toLowerCase());
                    });
                }
            });
        });

        // Style matching other combo boxes
        combo.setStyle("-fx-font-size: 13px;");
        return combo;
    }

    /**
     * Create a styled text area.
     */
    protected TextArea createStyledTextArea(String promptText, int rows) {
        TextArea area = new TextArea();
        area.setPromptText(promptText);
        area.setStyle("-fx-font-size: 13px; -fx-font-family: monospace; " +
                "-fx-background-color: " + AppTheme.surface() + "; -fx-border-color: " + COLOR_BORDER + "; " +
                "-fx-border-radius: 8; -fx-background-radius: 8;");
        area.setPrefRowCount(rows);
        area.setWrapText(true);
        return area;
    }

    /**
     * Create a styled check box.
     */
    protected CheckBox createStyledCheckBox(String text) {
        CheckBox checkBox = new CheckBox(text);
        checkBox.setStyle("-fx-font-size: 13px; -fx-text-fill: " + COLOR_TEXT + ";");
        return checkBox;
    }

    /**
     * Create a form row with label and control.
     */
    protected HBox createFormRow(String labelText, Node control) {
        HBox row = new HBox(12);
        row.setAlignment(Pos.CENTER_LEFT);

        Label label = createFieldLabel(labelText);
        label.setMinWidth(120);
        label.setPrefWidth(140);

        HBox.setHgrow(control, Priority.ALWAYS);

        row.getChildren().addAll(label, control);
        return row;
    }

    /**
     * Create a form row with label, control, and action button.
     */
    protected HBox createFormRowWithAction(String labelText, Node control, Button actionBtn) {
        HBox row = new HBox(8);
        row.setAlignment(Pos.CENTER_LEFT);

        Label label = createFieldLabel(labelText);
        label.setMinWidth(120);
        label.setPrefWidth(140);

        HBox.setHgrow(control, Priority.ALWAYS);

        row.getChildren().addAll(label, control, actionBtn);
        return row;
    }

    /**
     * Create a form row with a helper text description below the control.
     */
    protected VBox createFormRowWithHelp(String labelText, javafx.scene.Node field, String helpText) {
        VBox container = new VBox(2);

        HBox row = new HBox(8);
        row.setAlignment(javafx.geometry.Pos.CENTER_LEFT);

        Label label = new Label(labelText);
        label.setStyle("-fx-font-size: 13px; -fx-font-weight: 500; -fx-text-fill: " + AppTheme.textPrimary() + ";");
        label.setMinWidth(120);

        row.getChildren().addAll(label, field);
        HBox.setHgrow(field, javafx.scene.layout.Priority.ALWAYS);

        Label help = new Label(helpText);
        help.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.textTertiary() + "; -fx-padding: 0 0 0 128;");
        help.setWrapText(true);

        container.getChildren().addAll(row, help);
        return container;
    }

    /**
     * Create an info box with icon.
     */
    protected HBox createInfoBox(String message, DialogType type) {
        HBox box = new HBox(12);
        box.setAlignment(Pos.CENTER_LEFT);
        box.setPadding(new Insets(12));
        box.setStyle("-fx-background-color: " + getInfoBackground(type) + "; -fx-background-radius: 6;");

        FontIcon icon = new FontIcon(getInfoIcon(type));
        icon.setIconSize(16);
        icon.setIconColor(Color.web(getTypeColor(type)));

        Label label = new Label(message);
        label.setStyle("-fx-font-size: 12px; -fx-text-fill: " + COLOR_TEXT + ";");
        label.setWrapText(true);
        HBox.setHgrow(label, Priority.ALWAYS);

        box.getChildren().addAll(icon, label);
        return box;
    }

    private String getInfoBackground(DialogType type) {
        return switch (type) {
            case SUCCESS -> AppTheme.SUCCESS_BG;
            case WARNING -> AppTheme.WARNING_BG;
            case DANGER -> AppTheme.DANGER_BG;
            case INFO -> AppTheme.INFO_BG;
            default -> COLOR_BACKGROUND_SUBTLE;
        };
    }

    private Ikon getInfoIcon(DialogType type) {
        return switch (type) {
            case SUCCESS -> FontAwesomeSolid.CHECK_CIRCLE;
            case WARNING -> FontAwesomeSolid.EXCLAMATION_TRIANGLE;
            case DANGER -> FontAwesomeSolid.TIMES_CIRCLE;
            case INFO -> FontAwesomeSolid.INFO_CIRCLE;
            default -> FontAwesomeSolid.INFO_CIRCLE;
        };
    }

    /**
     * Mark a text field as having an error. Adds red border and shows error message below.
     * Returns the error label so it can be removed later.
     */
    protected Label markFieldError(TextField field, String errorMessage) {
        field.getStyleClass().remove("input-success");
        if (!field.getStyleClass().contains("input-error")) {
            field.getStyleClass().add("input-error");
        }
        Label errorLabel = new Label(errorMessage);
        errorLabel.getStyleClass().add("input-error-label");
        errorLabel.setStyle("-fx-text-fill: " + AppTheme.DANGER + "; -fx-font-size: 11px; -fx-padding: 2 0 0 4;");
        // Store reference on the field for later removal
        field.getProperties().put("error-label", errorLabel);
        // Try to add after the field in its parent
        if (field.getParent() instanceof VBox vbox) {
            int idx = vbox.getChildren().indexOf(field);
            if (idx >= 0 && idx < vbox.getChildren().size()) {
                vbox.getChildren().add(idx + 1, errorLabel);
            }
        }
        return errorLabel;
    }

    /**
     * Clear error state from a text field.
     */
    protected void clearFieldError(TextField field) {
        field.getStyleClass().remove("input-error");
        Object errorLabel = field.getProperties().remove("error-label");
        if (errorLabel instanceof Label label && field.getParent() instanceof VBox vbox) {
            vbox.getChildren().remove(label);
        }
    }

    /**
     * Mark a text field as valid/success.
     */
    protected void markFieldSuccess(TextField field) {
        field.getStyleClass().remove("input-error");
        if (!field.getStyleClass().contains("input-success")) {
            field.getStyleClass().add("input-success");
        }
        Object errorLabel = field.getProperties().remove("error-label");
        if (errorLabel instanceof Label label && field.getParent() instanceof VBox vbox) {
            vbox.getChildren().remove(label);
        }
    }

    /**
     * Validate a required field. Returns true if valid.
     */
    protected boolean validateRequired(TextField field, String fieldName) {
        if (field.getText() == null || field.getText().trim().isEmpty()) {
            markFieldError(field, fieldName + " is required");
            return false;
        }
        clearFieldError(field);
        return true;
    }

    /**
     * Create a horizontal separator.
     */
    protected Region createSeparator() {
        Region separator = new Region();
        separator.setMinHeight(1);
        separator.setMaxHeight(1);
        separator.setStyle("-fx-background-color: " + COLOR_BORDER + ";");
        return separator;
    }

    /**
     * Create a card container for grouping related content.
     */
    protected VBox createCard(String title, Node... content) {
        return createCard(title, null, content);
    }

    /**
     * Create a card with icon in section header.
     */
    protected VBox createCard(String title, Ikon icon, Node... content) {
        VBox card = new VBox(12);
        card.setPadding(new Insets(16));
        card.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-background-radius: 12; " +
                "-fx-border-color: " + COLOR_BORDER + "; -fx-border-radius: 12;");

        if (title != null && !title.isEmpty()) {
            HBox headerRow = new HBox(8);
            headerRow.setAlignment(Pos.CENTER_LEFT);

            if (icon != null) {
                FontIcon fi = new FontIcon(icon);
                fi.setIconSize(16);
                fi.setIconColor(Color.web(AppTheme.PRIMARY));
                headerRow.getChildren().add(fi);
            }

            Label titleLabel = createSectionHeader(title);
            headerRow.getChildren().add(titleLabel);
            card.getChildren().add(headerRow);
        }

        card.getChildren().addAll(content);
        return card;
    }

    /**
     * Create a form section with title, optional description, and content.
     * Renders as a card with a header, separator, and content area.
     */
    protected VBox createFormSection(String title, String description, Node... content) {
        VBox section = new VBox(12);
        section.setStyle(
            "-fx-background-color: " + AppTheme.surface() + ";" +
            "-fx-border-color: " + AppTheme.border() + ";" +
            "-fx-border-radius: 12;" +
            "-fx-background-radius: 12;" +
            "-fx-padding: 20;" +
            "-fx-effect: " + AppTheme.SHADOW_XS + ";"
        );

        VBox headerBox = new VBox(4);
        Label titleLabel = new Label(title);
        titleLabel.setStyle("-fx-font-size: 15px; -fx-font-weight: 600; -fx-text-fill: " + AppTheme.textPrimary() + ";");
        headerBox.getChildren().add(titleLabel);

        if (description != null && !description.isEmpty()) {
            Label descLabel = new Label(description);
            descLabel.setStyle("-fx-font-size: 12px; -fx-text-fill: " + AppTheme.textTertiary() + ";");
            descLabel.setWrapText(true);
            headerBox.getChildren().add(descLabel);
        }

        section.getChildren().add(headerBox);

        Separator sep = new Separator();
        section.getChildren().add(sep);

        for (Node node : content) {
            section.getChildren().add(node);
        }

        return section;
    }

    /**
     * Create a form section with title and content (no description).
     */
    protected VBox createFormSection(String title, Node... content) {
        return createFormSection(title, (String) null, content);
    }

    /**
     * Create a form section with icon, title, optional description, and content.
     */
    protected VBox createFormSection(String title, Ikon icon, String description, Node... content) {
        VBox section = new VBox(12);
        section.setStyle(
            "-fx-background-color: " + AppTheme.surface() + ";" +
            "-fx-border-color: " + AppTheme.border() + ";" +
            "-fx-border-radius: 12;" +
            "-fx-background-radius: 12;" +
            "-fx-padding: 20;" +
            "-fx-effect: " + AppTheme.SHADOW_XS + ";"
        );

        VBox headerBox = new VBox(4);

        HBox titleRow = new HBox(8);
        titleRow.setAlignment(Pos.CENTER_LEFT);

        if (icon != null) {
            FontIcon fi = new FontIcon(icon);
            fi.setIconSize(16);
            fi.setIconColor(Color.web(AppTheme.PRIMARY));
            titleRow.getChildren().add(fi);
        }

        Label titleLabel = new Label(title);
        titleLabel.setStyle("-fx-font-size: 15px; -fx-font-weight: 600; -fx-text-fill: " + AppTheme.textPrimary() + ";");
        titleRow.getChildren().add(titleLabel);
        headerBox.getChildren().add(titleRow);

        if (description != null && !description.isEmpty()) {
            Label descLabel = new Label(description);
            descLabel.setStyle("-fx-font-size: 12px; -fx-text-fill: " + AppTheme.textTertiary() + ";");
            descLabel.setWrapText(true);
            headerBox.getChildren().add(descLabel);
        }

        section.getChildren().add(headerBox);

        Separator sep = new Separator();
        section.getChildren().add(sep);

        for (Node node : content) {
            section.getChildren().add(node);
        }

        return section;
    }

    /**
     * Create a compact icon button.
     */
    protected Button createIconButton(Ikon icon, String tooltip) {
        Button btn = new Button();
        FontIcon fontIcon = new FontIcon(icon);
        fontIcon.setIconSize(14);
        fontIcon.setIconColor(Color.web(COLOR_NEUTRAL));
        btn.setGraphic(fontIcon);
        btn.setTooltip(new Tooltip(tooltip));
        btn.getStyleClass().addAll("button", "button-icon");
        return btn;
    }

    /**
     * Add content to the dialog content area.
     */
    protected void addContent(Node... nodes) {
        contentContainer.getChildren().addAll(nodes);
    }

    /**
     * Wrap the content area in a ScrollPane for dialogs with overflow-prone content.
     * The header and footer remain fixed; only the contentContainer scrolls.
     */
    protected ScrollPane wrapContentInScrollPane() {
        VBox mainLayout = (VBox) dialogPane.getContent();
        mainLayout.getChildren().remove(contentContainer);

        ScrollPane scrollPane = new ScrollPane(contentContainer);
        scrollPane.setFitToWidth(true);
        scrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scrollPane.setStyle("-fx-background-color: transparent; -fx-background: transparent;");

        // Insert after header (index 1), before footer
        mainLayout.getChildren().add(1, scrollPane);
        VBox.setVgrow(scrollPane, Priority.ALWAYS);
        return scrollPane;
    }

    /**
     * Set min/pref/max size constraints on the dialog pane for responsive sizing.
     */
    protected void setDialogSizeConstraints(double minW, double prefW, double maxW,
                                             double minH, double prefH, double maxH) {
        dialogPane.setMinWidth(minW);
        dialogPane.setPrefWidth(prefW);
        dialogPane.setMaxWidth(maxW);
        dialogPane.setMinHeight(minH);
        dialogPane.setPrefHeight(prefH);
        dialogPane.setMaxHeight(maxH);
    }

    /**
     * Set responsive size as percentage of screen, clamped to min/max bounds.
     * Preferred size = percentage of primary screen; min/max ensure usability at extremes.
     */
    protected void setResponsiveSize(double widthPct, double heightPct,
                                      double minW, double maxW, double minH, double maxH) {
        javafx.geometry.Rectangle2D screen = javafx.stage.Screen.getPrimary().getVisualBounds();
        double prefW = Math.max(minW, Math.min(maxW, screen.getWidth() * widthPct));
        double prefH = Math.max(minH, Math.min(maxH, screen.getHeight() * heightPct));
        setDialogSizeConstraints(minW, prefW, maxW, minH, prefH, maxH);
    }

    /**
     * Add custom buttons to the footer.
     */
    protected void addFooterButton(Button button) {
        footerContainer.getChildren().add(button);
    }

    /**
     * Clear the footer and add custom buttons.
     */
    protected void setFooterButtons(Button... buttons) {
        footerContainer.getChildren().clear();
        footerContainer.getChildren().addAll(buttons);
    }

    // ===== Form Validation Helpers =====

    /**
     * Create a validated text field that shows inline error messages.
     * Returns a VBox containing the field and a hidden error label.
     */
    protected VBox createValidatedField(String promptText, java.util.function.Function<String, String> validator) {
        VBox container = new VBox(4);
        TextField field = createStyledTextField(promptText);
        Label errorLabel = new Label();
        errorLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: " + COLOR_DANGER + ";");
        errorLabel.setVisible(false);
        errorLabel.setManaged(false);

        field.focusedProperty().addListener((obs, wasFocused, isFocused) -> {
            if (!isFocused && validator != null) {
                String error = validator.apply(field.getText());
                if (error != null && !error.isEmpty()) {
                    showFieldError(field, errorLabel, error);
                } else {
                    clearFieldError(field, errorLabel);
                }
            }
        });

        container.getChildren().addAll(field, errorLabel);
        return container;
    }

    /**
     * Show an error state on a field using CSS class.
     */
    protected void showFieldError(TextField field, Label errorLabel, String message) {
        if (!field.getStyleClass().contains("field-error")) {
            field.getStyleClass().add("field-error");
        }
        errorLabel.setText(message);
        errorLabel.setVisible(true);
        errorLabel.setManaged(true);
    }

    /**
     * Clear error state on a field.
     */
    protected void clearFieldError(TextField field, Label errorLabel) {
        field.getStyleClass().remove("field-error");
        errorLabel.setVisible(false);
        errorLabel.setManaged(false);
    }

    /**
     * Get the TextField from a validated field container.
     */
    protected TextField getFieldFromValidated(VBox validatedField) {
        return (TextField) validatedField.getChildren().get(0);
    }

    /**
     * Get the error Label from a validated field container.
     */
    protected Label getErrorFromValidated(VBox validatedField) {
        return (Label) validatedField.getChildren().get(1);
    }

    // ===== Modern Form Components =====

    /**
     * Create a modern toggle switch with label.
     */
    protected HBox createToggleSwitch(String labelText, javafx.beans.property.BooleanProperty bindTo) {
        HBox row = new HBox(12);
        row.setAlignment(javafx.geometry.Pos.CENTER_LEFT);

        Label label = new Label(labelText);
        label.setStyle("-fx-font-size: 13px; -fx-font-weight: 500; -fx-text-fill: " + AppTheme.textPrimary() + ";");

        javafx.scene.layout.Region spacer = new javafx.scene.layout.Region();
        HBox.setHgrow(spacer, javafx.scene.layout.Priority.ALWAYS);

        // Toggle track
        javafx.scene.layout.StackPane toggle = new javafx.scene.layout.StackPane();
        toggle.setMinSize(44, 24);
        toggle.setMaxSize(44, 24);
        toggle.setCursor(javafx.scene.Cursor.HAND);

        // Toggle thumb
        javafx.scene.shape.Circle thumb = new javafx.scene.shape.Circle(10);
        thumb.setFill(javafx.scene.paint.Color.WHITE);
        thumb.setEffect(new javafx.scene.effect.DropShadow(3, 0, 1, javafx.scene.paint.Color.rgb(0, 0, 0, 0.2)));

        javafx.scene.layout.StackPane.setAlignment(thumb, javafx.geometry.Pos.CENTER_LEFT);
        toggle.getChildren().add(thumb);

        // State management
        Runnable updateToggle = () -> {
            boolean on = bindTo.get();
            toggle.setStyle("-fx-background-color: " + (on ? AppTheme.PRIMARY : AppTheme.BORDER_MEDIUM) +
                "; -fx-background-radius: 12;");
            thumb.setTranslateX(on ? 10 : -10);
        };

        updateToggle.run();
        bindTo.addListener((obs, old, val) -> updateToggle.run());

        toggle.setOnMouseClicked(e -> bindTo.set(!bindTo.get()));

        row.getChildren().addAll(label, spacer, toggle);
        return row;
    }

    /**
     * Create a label with red required asterisk.
     */
    protected Label createRequiredLabel(String text) {
        Label label = new Label(text + " ");
        label.setStyle("-fx-font-size: 13px; -fx-font-weight: 500; -fx-text-fill: " + AppTheme.textPrimary() + ";");

        javafx.scene.text.Text asterisk = new javafx.scene.text.Text("*");
        asterisk.setStyle("-fx-fill: " + AppTheme.DANGER + "; -fx-font-size: 14px; -fx-font-weight: bold;");

        // Use TextFlow for inline asterisk
        javafx.scene.text.TextFlow flow = new javafx.scene.text.TextFlow(
            new javafx.scene.text.Text(text + " ") {{ setStyle("-fx-font-size: 13px; -fx-font-weight: 500;"); }},
            asterisk
        );

        // Wrap in label for compatibility
        Label result = new Label();
        result.setGraphic(flow);
        return result;
    }

    /**
     * Create a form row with required field marker.
     */
    protected HBox createRequiredFormRow(String labelText, javafx.scene.Node field) {
        HBox row = new HBox(8);
        row.setAlignment(javafx.geometry.Pos.CENTER_LEFT);

        Label label = createRequiredLabel(labelText);
        label.setMinWidth(120);

        row.getChildren().addAll(label, field);
        HBox.setHgrow(field, javafx.scene.layout.Priority.ALWAYS);
        return row;
    }

    /**
     * Create a text field with character counter.
     */
    protected VBox createCountedTextField(String prompt, int maxLength) {
        VBox container = new VBox(4);

        TextField field = createStyledTextField(prompt);

        Label counter = new Label("0/" + maxLength);
        counter.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.textTertiary() + ";");
        counter.setAlignment(javafx.geometry.Pos.CENTER_RIGHT);
        counter.setMaxWidth(Double.MAX_VALUE);

        field.textProperty().addListener((obs, old, val) -> {
            int len = val != null ? val.length() : 0;
            counter.setText(len + "/" + maxLength);
            if (len > maxLength) {
                counter.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.DANGER + "; -fx-font-weight: 600;");
                field.setStyle(field.getStyle() + "; -fx-border-color: " + AppTheme.DANGER + ";");
            } else if (len > maxLength * 0.9) {
                counter.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.WARNING + ";");
            } else {
                counter.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.textTertiary() + ";");
            }
        });

        container.getChildren().addAll(field, counter);
        return container;
    }
}
