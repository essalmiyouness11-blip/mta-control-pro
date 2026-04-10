package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Click-to-edit text label. Displays as a label normally; clicking switches it
 * to a TextField for editing. Enter commits, Escape cancels.
 *
 * Use cases: server name editing, group name renaming, tag editing, any
 * place where users want to edit a single string in-place without opening
 * a dialog.
 *
 * Features:
 * - Hover shows a subtle pencil icon to hint editability
 * - Optional validator (returns error message or null) — invalid input shows
 *   shake animation and stays in edit mode
 * - Optional change handler called only when value actually changed
 * - Configurable label CSS class for styling
 * - Programmatic value via textProperty()
 *
 * Usage:
 *   InlineEditableLabel name = new InlineEditableLabel(server.getDisplayName());
 *   name.setOnCommit(newValue -> server.setLabel(newValue));
 *   name.setValidator(s -> s.isEmpty() ? "Cannot be empty" : null);
 *   container.getChildren().add(name);
 */
public class InlineEditableLabel extends StackPane {

    private final Label viewLabel;
    private final TextField editor;
    private final FontIcon hintIcon;
    private final StringProperty text = new SimpleStringProperty("");
    private Consumer<String> onCommit;
    private Function<String, String> validator;
    private boolean editing = false;

    public InlineEditableLabel() {
        this("");
    }

    public InlineEditableLabel(String initialText) {
        text.set(initialText != null ? initialText : "");
        setAlignment(Pos.CENTER_LEFT);
        setPadding(new Insets(2, 4, 2, 4));

        // View mode label
        viewLabel = new Label(text.get());
        viewLabel.getStyleClass().add("label-form-field");
        viewLabel.textProperty().bind(text);

        // Hover hint icon (pencil)
        hintIcon = new FontIcon(FontAwesomeSolid.PEN);
        hintIcon.setIconSize(10);
        hintIcon.setIconColor(Color.web(AppTheme.textTertiary()));
        hintIcon.setVisible(false);
        StackPane.setAlignment(hintIcon, Pos.CENTER_RIGHT);

        // Edit mode TextField
        editor = new TextField();
        editor.getStyleClass().add("styled-input");
        editor.setVisible(false);
        editor.setManaged(false);

        getChildren().addAll(viewLabel, hintIcon, editor);

        // Mouse hover → show pencil hint
        setOnMouseEntered(e -> {
            if (!editing) {
                hintIcon.setVisible(true);
                setStyle("-fx-background-color: " + AppTheme.bgSecondary() + "; -fx-background-radius: 4;");
                setCursor(javafx.scene.Cursor.TEXT);
            }
        });
        setOnMouseExited(e -> {
            if (!editing) {
                hintIcon.setVisible(false);
                setStyle("");
                setCursor(javafx.scene.Cursor.DEFAULT);
            }
        });

        // Click → enter edit mode
        setOnMouseClicked(e -> {
            if (!editing && e.getClickCount() >= 1) {
                startEdit();
            }
        });

        // Editor commit on Enter
        editor.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ENTER) {
                commitEdit();
            } else if (e.getCode() == KeyCode.ESCAPE) {
                cancelEdit();
            }
        });

        // Editor commit on focus lost
        editor.focusedProperty().addListener((obs, was, isFocused) -> {
            if (was && !isFocused && editing) {
                commitEdit();
            }
        });

        Tooltip.install(this, new Tooltip("Click to edit"));
    }

    /**
     * Switch to edit mode programmatically.
     */
    public void startEdit() {
        if (editing) return;
        editing = true;
        editor.setText(text.get());
        editor.setVisible(true);
        editor.setManaged(true);
        viewLabel.setVisible(false);
        viewLabel.setManaged(false);
        hintIcon.setVisible(false);
        editor.requestFocus();
        editor.selectAll();
    }

    private void commitEdit() {
        if (!editing) return;
        String newValue = editor.getText() != null ? editor.getText() : "";

        // Validate
        if (validator != null) {
            String error = validator.apply(newValue);
            if (error != null) {
                // Shake editor + show tooltip with error
                javafx.animation.Timeline shake = new javafx.animation.Timeline(
                    new javafx.animation.KeyFrame(javafx.util.Duration.millis(0), new javafx.animation.KeyValue(editor.translateXProperty(), 0)),
                    new javafx.animation.KeyFrame(javafx.util.Duration.millis(50), new javafx.animation.KeyValue(editor.translateXProperty(), -6)),
                    new javafx.animation.KeyFrame(javafx.util.Duration.millis(100), new javafx.animation.KeyValue(editor.translateXProperty(), 6)),
                    new javafx.animation.KeyFrame(javafx.util.Duration.millis(150), new javafx.animation.KeyValue(editor.translateXProperty(), -3)),
                    new javafx.animation.KeyFrame(javafx.util.Duration.millis(200), new javafx.animation.KeyValue(editor.translateXProperty(), 0))
                );
                shake.play();
                Tooltip.install(editor, new Tooltip(error));
                editor.requestFocus();
                return; // stay in edit mode
            }
        }

        boolean changed = !newValue.equals(text.get());
        editing = false;
        editor.setVisible(false);
        editor.setManaged(false);
        viewLabel.setVisible(true);
        viewLabel.setManaged(true);

        if (changed) {
            text.set(newValue);
            if (onCommit != null) {
                onCommit.accept(newValue);
            }
        }
    }

    private void cancelEdit() {
        if (!editing) return;
        editing = false;
        editor.setVisible(false);
        editor.setManaged(false);
        viewLabel.setVisible(true);
        viewLabel.setManaged(true);
    }

    // ==================== Public API ====================

    public StringProperty textProperty() {
        return text;
    }

    public String getText() {
        return text.get();
    }

    public void setText(String value) {
        text.set(value != null ? value : "");
    }

    public InlineEditableLabel setOnCommit(Consumer<String> handler) {
        this.onCommit = handler;
        return this;
    }

    public InlineEditableLabel setValidator(Function<String, String> validator) {
        this.validator = validator;
        return this;
    }

    /**
     * Expose the underlying view-mode Label so callers can apply custom CSS classes
     * or adjust font/size without subclassing.
     */
    public Label getViewLabel() {
        return viewLabel;
    }

    public InlineEditableLabel withLabelStyleClass(String cssClass) {
        viewLabel.getStyleClass().clear();
        viewLabel.getStyleClass().add(cssClass);
        return this;
    }

    public boolean isEditing() {
        return editing;
    }
}
