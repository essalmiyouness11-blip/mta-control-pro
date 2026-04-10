package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.Timeline;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.scene.Scene;
import javafx.util.Duration;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import java.util.ArrayList;
import java.util.List;

/**
 * First-run welcome tour overlay that introduces users to key app features.
 *
 * Shows a series of slides with:
 * - Large icon
 * - Title
 * - Description text
 * - Optional "Try it" action button
 * - Step indicator dots at the bottom
 * - Previous / Next / Skip / Finish buttons
 *
 * Slides are user-defined and the tour can be dismissed at any time.
 *
 * Usage:
 *   WelcomeTourDialog tour = new WelcomeTourDialog(owner);
 *   tour.addSlide("Welcome", "Manage your MTA infrastructure", FontAwesomeSolid.ROCKET);
 *   tour.addSlide("Servers", "View and manage EC2 instances", FontAwesomeSolid.SERVER,
 *                 "View Servers", () -> showServers());
 *   tour.addSlide("DNS", "Configure SPF, DKIM, DMARC records", FontAwesomeSolid.GLOBE);
 *   tour.show();
 */
public class WelcomeTourDialog extends Stage {

    public static class Slide {
        final String title;
        final String description;
        final FontAwesomeSolid icon;
        final String actionLabel;
        final Runnable action;

        public Slide(String title, String description, FontAwesomeSolid icon) {
            this(title, description, icon, null, null);
        }

        public Slide(String title, String description, FontAwesomeSolid icon, String actionLabel, Runnable action) {
            this.title = title;
            this.description = description;
            this.icon = icon;
            this.actionLabel = actionLabel;
            this.action = action;
        }
    }

    private final List<Slide> slides = new ArrayList<>();
    private int currentIndex = 0;

    private final StackPane iconCircle;
    private final FontIcon iconNode;
    private final Label titleLabel;
    private final Label descLabel;
    private final Button actionBtn;
    private final HBox dotsContainer;
    private final Button prevBtn;
    private final Button nextBtn;
    private final Button skipBtn;

    public WelcomeTourDialog(Stage owner) {
        initOwner(owner);
        initModality(Modality.APPLICATION_MODAL);
        initStyle(StageStyle.TRANSPARENT);
        setTitle("Welcome");

        // ===== Card layout =====
        VBox card = new VBox(0);
        card.setMinWidth(560);
        card.setMaxWidth(560);
        card.setMinHeight(440);
        card.setMaxHeight(440);
        card.getStyleClass().add("bg-surface");
        card.setStyle(
            "-fx-background-radius: 16; " +
            "-fx-effect: dropshadow(gaussian, rgba(0,0,0,0.4), 40, 0, 0, 8);"
        );

        // ===== Header with skip button =====
        HBox header = new HBox();
        header.setPadding(new Insets(16, 20, 0, 20));
        header.setAlignment(Pos.CENTER_RIGHT);

        skipBtn = new Button("Skip Tour");
        skipBtn.getStyleClass().addAll("button", "button-ghost", "button-sm");
        skipBtn.setOnAction(e -> close());

        header.getChildren().add(skipBtn);

        // ===== Body — icon + title + description =====
        VBox body = new VBox(20);
        body.setAlignment(Pos.CENTER);
        body.setPadding(new Insets(20, 60, 20, 60));
        VBox.setVgrow(body, Priority.ALWAYS);

        // Large icon circle
        iconCircle = new StackPane();
        iconCircle.setMinSize(96, 96);
        iconCircle.setMaxSize(96, 96);
        iconCircle.setStyle(
            "-fx-background-color: " + AppTheme.PRIMARY_SUBTLE + "; " +
            "-fx-background-radius: 48;"
        );

        iconNode = new FontIcon(FontAwesomeSolid.ROCKET);
        iconNode.setIconSize(40);
        iconNode.setIconColor(Color.web(AppTheme.PRIMARY));
        iconCircle.getChildren().add(iconNode);

        titleLabel = new Label();
        titleLabel.getStyleClass().add("label-page-header");

        descLabel = new Label();
        descLabel.getStyleClass().add("label-body");
        descLabel.setWrapText(true);
        descLabel.setMaxWidth(420);
        descLabel.setStyle("-fx-text-alignment: center; -fx-alignment: center;");

        actionBtn = new Button();
        actionBtn.getStyleClass().addAll("button", "button-primary");
        actionBtn.setVisible(false);
        actionBtn.setManaged(false);

        body.getChildren().addAll(iconCircle, titleLabel, descLabel, actionBtn);

        // ===== Footer with dots + nav buttons =====
        HBox footer = new HBox();
        footer.setPadding(new Insets(16, 20, 20, 20));
        footer.setAlignment(Pos.CENTER);

        prevBtn = new Button("← Previous");
        prevBtn.getStyleClass().addAll("button", "button-ghost");
        prevBtn.setOnAction(e -> showSlide(currentIndex - 1));

        Region leftSpacer = new Region();
        HBox.setHgrow(leftSpacer, Priority.ALWAYS);

        // Step dots
        dotsContainer = new HBox(8);
        dotsContainer.setAlignment(Pos.CENTER);

        Region rightSpacer = new Region();
        HBox.setHgrow(rightSpacer, Priority.ALWAYS);

        nextBtn = new Button("Next →");
        nextBtn.getStyleClass().addAll("button", "button-primary");
        nextBtn.setOnAction(e -> {
            if (currentIndex == slides.size() - 1) {
                close();
            } else {
                showSlide(currentIndex + 1);
            }
        });

        footer.getChildren().addAll(prevBtn, leftSpacer, dotsContainer, rightSpacer, nextBtn);

        card.getChildren().addAll(header, body, footer);

        // Outer scrim wrapper
        StackPane scrim = new StackPane(card);
        scrim.setStyle("-fx-background-color: rgba(0, 0, 0, 0.5);");
        scrim.setPrefSize(800, 600);

        Scene scene = new Scene(scrim, 800, 600);
        scene.setFill(Color.TRANSPARENT);

        // Apply theme stylesheets to inherit dark/light mode
        try {
            com.agency.mtacontrol.ui.ThemeManager.getInstance().applyThemeToScene(scene);
        } catch (Exception ignored) {}

        setScene(scene);
        sizeToScene();
    }

    public WelcomeTourDialog addSlide(String title, String description, FontAwesomeSolid icon) {
        slides.add(new Slide(title, description, icon));
        return this;
    }

    public WelcomeTourDialog addSlide(String title, String description, FontAwesomeSolid icon,
                                       String actionLabel, Runnable action) {
        slides.add(new Slide(title, description, icon, actionLabel, action));
        return this;
    }

    /**
     * Show the tour. Initializes the first slide before displaying the window.
     */
    public void start() {
        if (slides.isEmpty()) {
            return;
        }
        rebuildDots();
        showSlide(0);
        show();

        // Center on owner
        if (getOwner() != null) {
            centerOnScreen();
        }
    }

    private void showSlide(int index) {
        if (index < 0 || index >= slides.size()) return;
        currentIndex = index;
        Slide slide = slides.get(index);

        // Fade out → update content → fade in
        Timeline fadeOut = new Timeline(
            new KeyFrame(Duration.ZERO, new KeyValue(iconCircle.opacityProperty(), 1)),
            new KeyFrame(Duration.millis(120), new KeyValue(iconCircle.opacityProperty(), 0))
        );
        fadeOut.setOnFinished(e -> {
            iconNode.setIconCode(slide.icon);
            titleLabel.setText(slide.title);
            descLabel.setText(slide.description);

            if (slide.actionLabel != null && slide.action != null) {
                actionBtn.setText(slide.actionLabel);
                actionBtn.setOnAction(ev -> {
                    slide.action.run();
                    close();
                });
                actionBtn.setVisible(true);
                actionBtn.setManaged(true);
            } else {
                actionBtn.setVisible(false);
                actionBtn.setManaged(false);
            }

            // Update dots + buttons
            updateDots();
            prevBtn.setDisable(currentIndex == 0);
            nextBtn.setText(currentIndex == slides.size() - 1 ? "Get Started ✓" : "Next →");

            Timeline fadeIn = new Timeline(
                new KeyFrame(Duration.ZERO,
                    new KeyValue(iconCircle.opacityProperty(), 0),
                    new KeyValue(iconCircle.scaleXProperty(), 0.85),
                    new KeyValue(iconCircle.scaleYProperty(), 0.85)),
                new KeyFrame(Duration.millis(220),
                    new KeyValue(iconCircle.opacityProperty(), 1, Interpolator.EASE_OUT),
                    new KeyValue(iconCircle.scaleXProperty(), 1, Interpolator.EASE_OUT),
                    new KeyValue(iconCircle.scaleYProperty(), 1, Interpolator.EASE_OUT))
            );
            fadeIn.play();
        });
        fadeOut.play();
    }

    private void rebuildDots() {
        dotsContainer.getChildren().clear();
        for (int i = 0; i < slides.size(); i++) {
            Region dot = new Region();
            dot.setMinSize(8, 8);
            dot.setMaxSize(8, 8);
            dot.setStyle("-fx-background-color: " + AppTheme.BORDER_MEDIUM + "; -fx-background-radius: 4;");
            dotsContainer.getChildren().add(dot);
        }
    }

    private void updateDots() {
        for (int i = 0; i < dotsContainer.getChildren().size(); i++) {
            Region dot = (Region) dotsContainer.getChildren().get(i);
            if (i == currentIndex) {
                dot.setMinSize(20, 8);
                dot.setMaxSize(20, 8);
                dot.setStyle("-fx-background-color: " + AppTheme.PRIMARY + "; -fx-background-radius: 4;");
            } else {
                dot.setMinSize(8, 8);
                dot.setMaxSize(8, 8);
                dot.setStyle("-fx-background-color: " + AppTheme.BORDER_MEDIUM + "; -fx-background-radius: 4;");
            }
        }
    }

    /**
     * Build a default 5-slide tour for the MTA Control Center.
     */
    public static WelcomeTourDialog buildDefaultTour(Stage owner) {
        WelcomeTourDialog tour = new WelcomeTourDialog(owner);
        tour.addSlide(
            "Welcome to MTA Control Center",
            "Your central hub for managing email infrastructure, servers, and DNS records across multiple cloud accounts.",
            FontAwesomeSolid.ROCKET
        );
        tour.addSlide(
            "Multi-Cloud Management",
            "Connect AWS and Azure accounts to manage EC2 instances, Elastic IPs, and Azure VMs from a single dashboard.",
            FontAwesomeSolid.CLOUD
        );
        tour.addSlide(
            "Email Authentication",
            "Configure SPF, DKIM, and DMARC records across all your domains. Bulk operations and propagation checks built in.",
            FontAwesomeSolid.SHIELD_ALT
        );
        tour.addSlide(
            "Operations & Audit",
            "Track every operation with real-time progress, structured logs, and a complete audit trail.",
            FontAwesomeSolid.HISTORY
        );
        tour.addSlide(
            "Keyboard Shortcuts",
            "Press Ctrl+K for command palette, Ctrl+B to toggle sidebar, Ctrl+D for dark mode. Press Ctrl+/ to see all shortcuts.",
            FontAwesomeSolid.KEYBOARD
        );
        return tour;
    }
}
