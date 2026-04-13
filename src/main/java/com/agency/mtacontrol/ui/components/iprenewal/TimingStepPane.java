package com.agency.mtacontrol.ui.components.iprenewal;

import com.agency.mtacontrol.security.VaultService;
import com.agency.mtacontrol.ui.components.ToastNotification;
import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Spinner;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

/**
 * Step 4: Timing & Options. Six spinners for concurrency, delays, and retry
 * settings, plus a "Save as Defaults" button. Simple extraction — binds
 * directly to {@link IPRenewalModel} integer properties, no ViewModel needed.
 */
public class TimingStepPane {

    private final IPRenewalModel model;
    private final VaultService vaultService;
    private final VBox root;

    public TimingStepPane(IPRenewalModel model, VaultService vaultService) {
        this.model = model;
        this.vaultService = vaultService;
        this.root = buildContent();
    }

    public Node getContent() { return root; }

    private VBox buildContent() {
        VBox content = new VBox(20);
        content.setFillWidth(true);

        // Concurrency
        VBox concurrencySection = com.agency.mtacontrol.ui.theme.StyleUtils.createSectionBox(
                "Concurrency", FontAwesomeSolid.LAYER_GROUP);
        Spinner<Integer> concurrency = createSpinner(1, 20, model.maxConcurrentProperty().get());
        concurrency.getValueFactory().valueProperty().addListener((obs, o, n) -> model.maxConcurrentProperty().set(n));
        Spinner<Integer> batchDelay = createSpinner(0, 60, model.batchDelayProperty().get());
        batchDelay.getValueFactory().valueProperty().addListener((obs, o, n) -> model.batchDelayProperty().set(n));
        concurrencySection.getChildren().addAll(
                labeledField("Max Concurrent Operations", concurrency, "parallel"),
                labeledField("Delay Between Batches", batchDelay, "seconds"));

        // Timing
        VBox timingSection = com.agency.mtacontrol.ui.theme.StyleUtils.createSectionBox(
                "Operation Timing", FontAwesomeSolid.CLOCK);
        Spinner<Integer> releaseWait = createSpinner(0, 300, model.releaseWaitProperty().get());
        releaseWait.getValueFactory().valueProperty().addListener((obs, o, n) -> model.releaseWaitProperty().set(n));
        Spinner<Integer> dnsProp = createSpinner(0, 300, model.dnsPropagationProperty().get());
        dnsProp.getValueFactory().valueProperty().addListener((obs, o, n) -> model.dnsPropagationProperty().set(n));
        timingSection.getChildren().addAll(
                labeledField("Wait After IP Release", releaseWait, "seconds"),
                labeledField("DNS Propagation Wait", dnsProp, "seconds"));

        // Retry
        VBox retrySection = com.agency.mtacontrol.ui.theme.StyleUtils.createSectionBox(
                "Error Handling", FontAwesomeSolid.REDO);
        Spinner<Integer> retryAttempts = createSpinner(0, 10, model.retryAttemptsProperty().get());
        retryAttempts.getValueFactory().valueProperty().addListener((obs, o, n) -> model.retryAttemptsProperty().set(n));
        Spinner<Integer> retryDelay = createSpinner(0, 120, model.retryDelayProperty().get());
        retryDelay.getValueFactory().valueProperty().addListener((obs, o, n) -> model.retryDelayProperty().set(n));
        retrySection.getChildren().addAll(
                labeledField("Retry Attempts", retryAttempts, "times"),
                labeledField("Retry Delay", retryDelay, "seconds"));

        // Save defaults
        Button saveBtn = new Button("Save as Defaults");
        FontIcon icon = new FontIcon(FontAwesomeSolid.SAVE);
        icon.setIconSize(12);
        saveBtn.setGraphic(icon);
        com.agency.mtacontrol.ui.theme.StyleUtils.applyAccentButton(saveBtn);
        saveBtn.setOnAction(e -> {
            model.saveTimingDefaults(vaultService);
            ToastNotification.success("Timing defaults saved");
        });
        HBox saveRow = new HBox(saveBtn);
        saveRow.setAlignment(Pos.CENTER_RIGHT);

        content.getChildren().addAll(concurrencySection, timingSection, retrySection, saveRow);
        return content;
    }

    // ==================== Helpers ====================

    private static VBox createSection(String title) {
        VBox section = new VBox(AppTheme.SPACING_SM);
        Label label = new Label(title);
        label.setStyle("-fx-font-weight: 700; -fx-font-size: 13px;");
        section.getChildren().add(label);
        return section;
    }

    private static Spinner<Integer> createSpinner(int min, int max, int initial) {
        Spinner<Integer> spinner = new Spinner<>(min, max, initial);
        spinner.setEditable(true);
        spinner.setPrefWidth(100);
        return spinner;
    }

    private static HBox labeledField(String labelText, Spinner<?> spinner, String unit) {
        HBox row = new HBox(AppTheme.SPACING_SM);
        row.setAlignment(Pos.CENTER_LEFT);
        Label label = new Label(labelText);
        label.setMinWidth(200);
        label.getStyleClass().add("label-field");
        Label unitLabel = new Label(unit);
        unitLabel.getStyleClass().add("label-caption");
        row.getChildren().addAll(label, spinner, unitLabel);
        return row;
    }
}
