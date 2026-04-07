package com.agency.mtacontrol.ui.components;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.stage.Modality;
import javafx.stage.Stage;
import org.kordamp.ikonli.Ikon;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import com.agency.mtacontrol.ui.theme.AppTheme;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Multi-step wizard window for complex workflows.
 * Uses Stage directly (not Dialog) for reliable window sizing.
 * Features: step indicator, navigation, validation, progress tracking.
 */
public class WizardDialog {

    // Colors
    private static final String COLOR_PRIMARY = AppTheme.PRIMARY;
    private static final String COLOR_SUCCESS = AppTheme.SUCCESS;
    private static final String COLOR_TEXT = AppTheme.textPrimary();
    private static final String COLOR_TEXT_SUBTLE = AppTheme.textSecondary();
    private static final String COLOR_BORDER = AppTheme.border();
    private static final String COLOR_BACKGROUND = AppTheme.surface();
    private static final String COLOR_BACKGROUND_SUBTLE = AppTheme.bgSecondary();

    private final Stage stage;
    private final List<WizardStep> steps = new ArrayList<>();

    public List<WizardStep> getSteps() { return steps; }
    private int currentStepIndex = 0;

    private final VBox stepIndicatorContainer;
    private final VBox contentArea;
    private final HBox stepToolbar; // Fixed toolbar between scroll and footer for step-specific action buttons
    protected final Button backBtn;
    protected final Button nextBtn;
    protected final Button cancelBtn;
    private final Label stepTitleLabel;
    private final Label stepDescriptionLabel;

    // Result
    private Boolean result = false;

    // Close interceptor - if set, called when Cancel/Close is clicked.
    // Return true to allow close, false to prevent.
    private Supplier<Boolean> closeInterceptor;

    // Whether to hide the Next button on the last step
    private boolean hideNextOnLastStep = false;

    /**
     * Represents a single step in the wizard.
     */
    public static class WizardStep {
        private final String title;
        private final String description;
        private final Ikon icon;
        private final Node content;
        private final Supplier<Boolean> validator;
        private Runnable onShow;

        public WizardStep(String title, String description, Ikon icon, Node content) {
            this(title, description, icon, content, () -> true);
        }

        public WizardStep(String title, String description, Ikon icon, Node content, Supplier<Boolean> validator) {
            this.title = title;
            this.description = description;
            this.icon = icon;
            this.content = content;
            this.validator = validator;
        }

        public String getTitle() { return title; }
        public String getDescription() { return description; }
        public Ikon getIcon() { return icon; }
        public Node getContent() { return content; }
        public boolean validate() { return validator.get(); }

        public void setOnShow(Runnable onShow) { this.onShow = onShow; }
        public Runnable getOnShow() { return onShow; }
    }

    public WizardDialog(String title) {
        stage = new Stage();
        stage.initModality(Modality.APPLICATION_MODAL);
        stage.setTitle(title);
        stage.setResizable(true);

        // Main layout: left sidebar + right content
        HBox mainLayout = new HBox(0);
        mainLayout.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(mainLayout, Priority.ALWAYS);

        // Left sidebar with step indicators
        VBox sidebar = new VBox(0);
        sidebar.setMinWidth(240);
        sidebar.setPrefWidth(240);
        sidebar.setStyle("-fx-background-color: " + COLOR_BACKGROUND_SUBTLE + ";");

        // Sidebar header
        VBox sidebarHeader = new VBox(4);
        sidebarHeader.setPadding(new Insets(24, 20, 20, 20));
        sidebarHeader.setStyle("-fx-border-color: " + COLOR_BORDER + "; -fx-border-width: 0 0 1 0;");

        Label wizardTitle = new Label(title);
        wizardTitle.setStyle("-fx-font-size: " + (int)AppTheme.FONT_LG + "px; -fx-font-weight: bold; -fx-text-fill: " + COLOR_TEXT + ";");
        sidebarHeader.getChildren().add(wizardTitle);

        // Step indicators
        stepIndicatorContainer = new VBox(0);
        stepIndicatorContainer.setPadding(new Insets(16, 0, 16, 0));
        VBox.setVgrow(stepIndicatorContainer, Priority.ALWAYS);

        sidebar.getChildren().addAll(sidebarHeader, stepIndicatorContainer);

        // Right content area
        VBox contentPane = new VBox(0);
        contentPane.setMinWidth(600);
        contentPane.setFillWidth(true);
        HBox.setHgrow(contentPane, Priority.ALWAYS);

        // Content header
        VBox contentHeader = new VBox(4);
        contentHeader.setPadding(new Insets(24, 32, 20, 32));
        contentHeader.setStyle("-fx-border-color: " + COLOR_BORDER + "; -fx-border-width: 0 0 1 0;");

        stepTitleLabel = new Label("");
        stepTitleLabel.setStyle("-fx-font-size: " + (int)AppTheme.FONT_XXL + "px; -fx-font-weight: bold; -fx-text-fill: " + COLOR_TEXT + ";");

        stepDescriptionLabel = new Label("");
        stepDescriptionLabel.setStyle("-fx-font-size: " + (int)AppTheme.FONT_MD + "px; -fx-text-fill: " + COLOR_TEXT_SUBTLE + ";");
        stepDescriptionLabel.setWrapText(true);

        contentHeader.getChildren().addAll(stepTitleLabel, stepDescriptionLabel);

        // Scrollable content area - VBox with fillWidth to stretch children
        contentArea = new VBox();
        contentArea.setPadding(new Insets(24, 32, 24, 32));
        contentArea.setFillWidth(true);
        contentArea.setAlignment(Pos.TOP_LEFT);

        ScrollPane scrollPane = new ScrollPane(contentArea);
        scrollPane.setFitToWidth(true);
        scrollPane.setFitToHeight(false);
        scrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scrollPane.setStyle("-fx-background-color: transparent; -fx-background: transparent;");
        VBox.setVgrow(scrollPane, Priority.ALWAYS);

        // Footer with navigation buttons
        HBox footer = new HBox(12);
        footer.setAlignment(Pos.CENTER_RIGHT);
        footer.setPadding(new Insets(16, 32, 20, 32));
        footer.setStyle("-fx-background-color: " + COLOR_BACKGROUND_SUBTLE + "; " +
                "-fx-border-color: " + COLOR_BORDER + "; -fx-border-width: 1 0 0 0;");

        // Cancel button
        cancelBtn = createDangerSecondaryButton("Cancel");
        FontIcon cancelIcon = createIcon(FontAwesomeSolid.TIMES, 12);
        cancelIcon.setIconColor(Color.web(AppTheme.DANGER));
        cancelBtn.setGraphic(cancelIcon);
        cancelBtn.setOnAction(e -> handleClose());

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        // Back button
        backBtn = createSecondaryButton("\u2190 Back");
        backBtn.setOnAction(e -> goBack());

        // Next button
        nextBtn = createPrimaryButton("Next \u2192");
        nextBtn.setOnAction(e -> goNext());

        footer.getChildren().addAll(cancelBtn, spacer, backBtn, nextBtn);

        // Step-specific toolbar — pinned between scroll and footer, populated per step
        stepToolbar = new HBox(8);
        stepToolbar.setAlignment(Pos.CENTER_LEFT);
        stepToolbar.setPadding(new Insets(10, 32, 10, 32));
        stepToolbar.setStyle("-fx-background-color: " + COLOR_BACKGROUND_SUBTLE + "; -fx-border-color: " +
                COLOR_BORDER + "; -fx-border-width: 1 0 0 0;");
        stepToolbar.setVisible(false);
        stepToolbar.setManaged(false);

        contentPane.getChildren().addAll(contentHeader, scrollPane, stepToolbar, footer);
        mainLayout.getChildren().addAll(sidebar, contentPane);

        // Enforce layout constraints on mainLayout
        mainLayout.setMinWidth(1150);
        mainLayout.setPrefWidth(1200);

        // Create scene and set explicit Stage dimensions (Scene constructor dims unreliable on Linux)
        Scene scene = new Scene(mainLayout);
        scene.getRoot().setStyle("-fx-background-color: " + COLOR_BACKGROUND + ";");
        stage.setScene(scene);
        // [AGENT-FIX] Responsive sizing — adapts to screen resolution
        javafx.geometry.Rectangle2D screenBounds = javafx.stage.Screen.getPrimary().getVisualBounds();
        stage.setWidth(Math.min(screenBounds.getWidth() * 0.75, screenBounds.getWidth() - 100));
        stage.setHeight(Math.min(screenBounds.getHeight() * 0.85, screenBounds.getHeight() - 80));
        stage.setMinWidth(Math.min(1000, screenBounds.getWidth() * 0.6));
        stage.setMinHeight(Math.min(600, screenBounds.getHeight() * 0.6));

        // Intercept window close (X button)
        stage.setOnCloseRequest(event -> {
            if (closeInterceptor != null && !closeInterceptor.get()) {
                event.consume(); // Prevent close
            } else {
                result = false;
            }
        });
    }

    /**
     * Show the wizard and wait for it to close.
     * Equivalent to Dialog.showAndWait().
     */
    public Optional<Boolean> showAndWait() {
        stage.showAndWait();
        return Optional.ofNullable(result);
    }

    /**
     * Get the underlying Stage (for FileChooser owner, etc.)
     */
    public Stage getStage() {
        return stage;
    }

    /**
     * Set the step-specific toolbar content (pinned between scroll and footer).
     * Call this from step onShow callbacks to populate the toolbar for each step.
     * Pass null or empty to hide the toolbar.
     */
    public void setStepToolbar(javafx.scene.Node... buttons) {
        stepToolbar.getChildren().clear();
        if (buttons != null && buttons.length > 0) {
            stepToolbar.getChildren().addAll(buttons);
            stepToolbar.setVisible(true);
            stepToolbar.setManaged(true);
        } else {
            stepToolbar.setVisible(false);
            stepToolbar.setManaged(false);
        }
    }

    /**
     * Clear and hide the step toolbar.
     */
    public void clearStepToolbar() {
        stepToolbar.getChildren().clear();
        stepToolbar.setVisible(false);
        stepToolbar.setManaged(false);
    }

    /**
     * Handle Cancel/Close button click with interceptor support.
     */
    private void handleClose() {
        if (closeInterceptor != null && !closeInterceptor.get()) {
            return; // Interceptor prevented close
        }
        result = false;
        stage.close();
    }

    /**
     * Close the wizard window.
     */
    public void close() {
        stage.close();
    }

    /**
     * Add a step to the wizard.
     */
    public void addStep(WizardStep step) {
        steps.add(step);
        updateStepIndicators();
        if (steps.size() == 1) {
            showStep(0);
        }
        updateNavigationButtons();
    }

    /**
     * Add a step with builder pattern.
     */
    public void addStep(String title, String description, Ikon icon, Node content) {
        addStep(new WizardStep(title, description, icon, content));
    }

    /**
     * Add a step with validation.
     */
    public void addStep(String title, String description, Ikon icon, Node content, Supplier<Boolean> validator) {
        addStep(new WizardStep(title, description, icon, content, validator));
    }

    private void updateStepIndicators() {
        stepIndicatorContainer.getChildren().clear();

        for (int i = 0; i < steps.size(); i++) {
            WizardStep step = steps.get(i);
            HBox indicator = createStepIndicator(i, step);
            stepIndicatorContainer.getChildren().add(indicator);

            if (i < steps.size() - 1) {
                Region connector = new Region();
                connector.setMinHeight(24);
                connector.setMaxWidth(2);
                connector.setStyle("-fx-background-color: " + (i < currentStepIndex ? COLOR_SUCCESS : COLOR_BORDER) + ";");
                HBox connectorBox = new HBox(connector);
                connectorBox.setAlignment(Pos.CENTER_LEFT);
                connectorBox.setPadding(new Insets(0, 0, 0, 35));
                stepIndicatorContainer.getChildren().add(connectorBox);
            }
        }
    }

    private HBox createStepIndicator(int index, WizardStep step) {
        HBox indicator = new HBox(12);
        indicator.setAlignment(Pos.CENTER_LEFT);
        indicator.setPadding(new Insets(12, 20, 12, 20));

        boolean isCompleted = index < currentStepIndex;
        boolean isCurrent = index == currentStepIndex;
        boolean isFuture = index > currentStepIndex;

        StackPane circle = new StackPane();
        circle.setMinSize(32, 32);
        circle.setMaxSize(32, 32);

        if (isCompleted) {
            circle.setStyle("-fx-background-color: " + COLOR_SUCCESS + "; -fx-background-radius: 16;");
            FontIcon checkIcon = new FontIcon(FontAwesomeSolid.CHECK);
            checkIcon.setIconSize(14);
            checkIcon.setIconColor(Color.WHITE);
            circle.getChildren().add(checkIcon);
        } else if (isCurrent) {
            circle.setStyle("-fx-background-color: " + COLOR_PRIMARY + "; -fx-background-radius: 16;");
            Label numLabel = new Label(String.valueOf(index + 1));
            numLabel.setStyle("-fx-font-size: " + (int)AppTheme.FONT_BASE + "px; -fx-font-weight: bold; -fx-text-fill: white;");
            circle.getChildren().add(numLabel);
        } else {
            circle.setStyle("-fx-background-color: " + COLOR_BORDER + "; -fx-background-radius: 16;");
            Label numLabel = new Label(String.valueOf(index + 1));
            numLabel.setStyle("-fx-font-size: " + (int)AppTheme.FONT_BASE + "px; -fx-font-weight: bold; -fx-text-fill: " + COLOR_TEXT_SUBTLE + ";");
            circle.getChildren().add(numLabel);
        }

        Label titleLabel = new Label(step.getTitle());
        titleLabel.setStyle("-fx-font-size: " + (int)AppTheme.FONT_MD + "px; -fx-font-weight: " + (isCurrent ? "bold" : "normal") +
                "; -fx-text-fill: " + (isFuture ? COLOR_TEXT_SUBTLE : COLOR_TEXT) + ";");

        indicator.getChildren().addAll(circle, titleLabel);

        if (isCurrent) {
            indicator.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-background-radius: 6;");
        }

        if (!isFuture) {
            indicator.setStyle(indicator.getStyle() + " -fx-cursor: hand;");
            final int stepIndex = index;
            indicator.setOnMouseClicked(e -> goToStep(stepIndex));
        }

        return indicator;
    }

    private void showStep(int index) {
        if (index < 0 || index >= steps.size()) return;

        currentStepIndex = index;
        WizardStep step = steps.get(index);

        stepTitleLabel.setText(step.getTitle());
        stepDescriptionLabel.setText(step.getDescription());
        stepDescriptionLabel.setVisible(step.getDescription() != null && !step.getDescription().isEmpty());
        stepDescriptionLabel.setManaged(stepDescriptionLabel.isVisible());

        contentArea.getChildren().clear();
        Node stepContent = step.getContent();
        contentArea.getChildren().add(stepContent);
        if (stepContent instanceof Region region) {
            region.setMaxWidth(Double.MAX_VALUE);
            VBox.setVgrow(region, Priority.ALWAYS);
        }

        updateNavigationButtons();
        updateStepIndicators();

        if (step.getOnShow() != null) {
            step.getOnShow().run();
        }
    }

    private void updateNavigationButtons() {
        backBtn.setDisable(currentStepIndex == 0);
        backBtn.setVisible(currentStepIndex > 0);
        backBtn.setManaged(currentStepIndex > 0);

        boolean isLastStep = currentStepIndex == steps.size() - 1;

        if (isLastStep && hideNextOnLastStep) {
            nextBtn.setVisible(false);
            nextBtn.setManaged(false);
        } else {
            nextBtn.setVisible(true);
            nextBtn.setManaged(true);
            nextBtn.setText("Next \u2192");
            nextBtn.setStyle("-fx-background-color: " + COLOR_PRIMARY + "; -fx-text-fill: white; " +
                    "-fx-font-size: " + (int)AppTheme.FONT_MD + "px; -fx-font-weight: 600; -fx-background-radius: " + (int)AppTheme.RADIUS_SM + "; " +
                    "-fx-padding: 10 20; -fx-cursor: hand;");
        }
    }

    private void goBack() {
        if (currentStepIndex > 0) {
            showStep(currentStepIndex - 1);
        }
    }

    private void goNext() {
        WizardStep currentStep = steps.get(currentStepIndex);
        if (!currentStep.validate()) {
            return;
        }

        if (currentStepIndex < steps.size() - 1) {
            showStep(currentStepIndex + 1);
        }
    }

    /**
     * Set a close interceptor. Return true to allow close, false to prevent.
     */
    public void setCloseInterceptor(Supplier<Boolean> interceptor) {
        this.closeInterceptor = interceptor;
    }

    /**
     * Set whether to hide the Next button on the last step.
     */
    public void setHideNextOnLastStep(boolean hide) {
        this.hideNextOnLastStep = hide;
        updateNavigationButtons();
    }

    /**
     * Close the wizard with a success result.
     */
    public void closeWithSuccess() {
        result = true;
        stage.close();
    }

    /**
     * Close the wizard with a failure/cancel result.
     */
    public void closeWithCancel() {
        result = false;
        stage.close();
    }

    private void goToStep(int index) {
        if (index <= currentStepIndex) {
            showStep(index);
        }
    }

    /**
     * Get current step index.
     */
    public int getCurrentStepIndex() {
        return currentStepIndex;
    }

    /**
     * Get total number of steps.
     */
    public int getStepCount() {
        return steps.size();
    }

    // ===== Button Helpers =====

    private Button createPrimaryButton(String text) {
        Button btn = new Button(text);
        btn.setStyle("-fx-background-color: " + COLOR_PRIMARY + "; -fx-text-fill: white; " +
                "-fx-font-size: " + (int)AppTheme.FONT_MD + "px; -fx-font-weight: 600; -fx-background-radius: " + (int)AppTheme.RADIUS_SM + "; " +
                "-fx-padding: 10 20; -fx-cursor: hand;");
        btn.setOnMouseEntered(e -> {
            if (!btn.isDisabled()) {
                btn.setStyle("-fx-background-color: " + AppTheme.PRIMARY_HOVER + "; -fx-text-fill: white; " +
                        "-fx-font-size: " + (int)AppTheme.FONT_MD + "px; -fx-font-weight: 600; -fx-background-radius: " + (int)AppTheme.RADIUS_SM + "; " +
                        "-fx-padding: 10 20; -fx-cursor: hand;");
            }
        });
        btn.setOnMouseExited(e -> btn.setStyle(
                "-fx-background-color: " + COLOR_PRIMARY + "; -fx-text-fill: white; " +
                "-fx-font-size: " + (int)AppTheme.FONT_MD + "px; -fx-font-weight: 600; -fx-background-radius: " + (int)AppTheme.RADIUS_SM + "; " +
                "-fx-padding: 10 20; -fx-cursor: hand;"));
        return btn;
    }

    private Button createSecondaryButton(String text) {
        Button btn = new Button(text);
        btn.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-text-fill: " + COLOR_TEXT + "; " +
                "-fx-font-size: " + (int)AppTheme.FONT_MD + "px; -fx-font-weight: 600; -fx-background-radius: " + (int)AppTheme.RADIUS_SM + "; " +
                "-fx-border-color: " + COLOR_BORDER + "; -fx-border-radius: 4; " +
                "-fx-padding: 10 20; -fx-cursor: hand;");
        btn.setOnMouseEntered(e -> {
            if (!btn.isDisabled()) {
                btn.setStyle("-fx-background-color: " + COLOR_BACKGROUND_SUBTLE + "; -fx-text-fill: " + COLOR_TEXT + "; " +
                        "-fx-font-size: " + (int)AppTheme.FONT_MD + "px; -fx-font-weight: 600; -fx-background-radius: " + (int)AppTheme.RADIUS_SM + "; " +
                        "-fx-border-color: " + COLOR_TEXT_SUBTLE + "; -fx-border-radius: 4; " +
                        "-fx-padding: 10 20; -fx-cursor: hand;");
            }
        });
        btn.setOnMouseExited(e -> btn.setStyle(
                "-fx-background-color: " + AppTheme.surface() + "; -fx-text-fill: " + COLOR_TEXT + "; " +
                "-fx-font-size: " + (int)AppTheme.FONT_MD + "px; -fx-font-weight: 600; -fx-background-radius: " + (int)AppTheme.RADIUS_SM + "; " +
                "-fx-border-color: " + COLOR_BORDER + "; -fx-border-radius: 4; " +
                "-fx-padding: 10 20; -fx-cursor: hand;"));
        return btn;
    }

    private Button createDangerSecondaryButton(String text) {
        Button btn = new Button(text);
        btn.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-text-fill: " + AppTheme.DANGER + "; " +
                "-fx-font-size: " + (int)AppTheme.FONT_MD + "px; -fx-font-weight: 600; -fx-background-radius: " + (int)AppTheme.RADIUS_SM + "; " +
                "-fx-border-color: " + AppTheme.DANGER_BG + "; -fx-border-radius: 4; " +
                "-fx-padding: 10 20; -fx-cursor: hand;");
        btn.setOnMouseEntered(e -> {
            if (!btn.isDisabled()) {
                btn.setStyle("-fx-background-color: " + AppTheme.DANGER_BG + "; -fx-text-fill: " + AppTheme.DANGER_DARK + "; " +
                        "-fx-font-size: " + (int)AppTheme.FONT_MD + "px; -fx-font-weight: 600; -fx-background-radius: " + (int)AppTheme.RADIUS_SM + "; " +
                        "-fx-border-color: " + AppTheme.DANGER_HOVER + "; -fx-border-radius: 4; " +
                        "-fx-padding: 10 20; -fx-cursor: hand;");
            }
        });
        btn.setOnMouseExited(e -> btn.setStyle(
                "-fx-background-color: " + AppTheme.surface() + "; -fx-text-fill: " + AppTheme.DANGER + "; " +
                "-fx-font-size: " + (int)AppTheme.FONT_MD + "px; -fx-font-weight: 600; -fx-background-radius: " + (int)AppTheme.RADIUS_SM + "; " +
                "-fx-border-color: " + AppTheme.DANGER_BG + "; -fx-border-radius: 4; " +
                "-fx-padding: 10 20; -fx-cursor: hand;"));
        return btn;
    }

    private FontIcon createIcon(FontAwesomeSolid iconType, int size) {
        FontIcon icon = new FontIcon(iconType);
        icon.setIconSize(size);
        icon.setIconColor(Color.web(COLOR_TEXT_SUBTLE));
        return icon;
    }

    // ===== Content Builder Helpers =====

    public static VBox createFormContainer() {
        VBox container = new VBox(16);
        container.setFillWidth(true);
        return container;
    }

    public static VBox createSection(String title, Node... content) {
        VBox section = new VBox(12);
        Label header = new Label(title);
        header.setStyle("-fx-font-size: " + (int)AppTheme.FONT_BASE + "px; -fx-font-weight: bold; -fx-text-fill: " + COLOR_TEXT + ";");
        section.getChildren().add(header);
        section.getChildren().addAll(content);
        return section;
    }

    public static VBox createFormField(String label, Node control) {
        VBox field = new VBox(6);
        Label labelNode = new Label(label);
        labelNode.setStyle("-fx-font-size: " + (int)AppTheme.FONT_SM + "px; -fx-font-weight: 600; -fx-text-fill: " + COLOR_TEXT + ";");
        field.getChildren().addAll(labelNode, control);
        return field;
    }

    public static TextField createTextField(String prompt) {
        TextField field = new TextField();
        field.setPromptText(prompt);
        field.setStyle("-fx-font-size: " + (int)AppTheme.FONT_MD + "px; -fx-padding: 10 12; " +
                "-fx-background-color: " + AppTheme.surface() + "; -fx-border-color: " + COLOR_BORDER + "; " +
                "-fx-border-radius: 4; -fx-background-radius: " + (int)AppTheme.RADIUS_SM + ";");
        field.setPrefHeight(40);
        return field;
    }

    public static HBox createInfoCard(String message, String iconColor, String bgColor) {
        HBox card = new HBox(12);
        card.setAlignment(Pos.CENTER_LEFT);
        card.setPadding(new Insets(16));
        card.setStyle("-fx-background-color: " + bgColor + "; -fx-background-radius: 8;");
        FontIcon icon = new FontIcon(FontAwesomeSolid.INFO_CIRCLE);
        icon.setIconSize(20);
        icon.setIconColor(Color.web(iconColor));
        Label label = new Label(message);
        label.setStyle("-fx-font-size: " + (int)AppTheme.FONT_MD + "px; -fx-text-fill: " + COLOR_TEXT + ";");
        label.setWrapText(true);
        HBox.setHgrow(label, Priority.ALWAYS);
        card.getChildren().addAll(icon, label);
        return card;
    }
}
