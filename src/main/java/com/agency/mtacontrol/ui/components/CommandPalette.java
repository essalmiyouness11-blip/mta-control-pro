package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.application.Platform;
import javafx.geometry.*;
import javafx.scene.control.*;
import javafx.scene.input.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.stage.*;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Command palette (Ctrl+K) for quick navigation and action execution.
 */
public class CommandPalette extends Popup {

    public static class Command {
        public final String name;
        public final String category;
        public final FontAwesomeSolid icon;
        public final Runnable action;
        public final String shortcut;

        public Command(String name, String category, FontAwesomeSolid icon, Runnable action, String shortcut) {
            this.name = name;
            this.category = category;
            this.icon = icon;
            this.action = action;
            this.shortcut = shortcut;
        }

        public Command(String name, String category, FontAwesomeSolid icon, Runnable action) {
            this(name, category, icon, action, null);
        }
    }

    private final TextField searchField;
    private final VBox resultsList;
    private final List<Command> allCommands;
    private List<Command> filtered;
    private int selectedIndex = 0;

    public CommandPalette(List<Command> commands) {
        this.allCommands = commands;
        this.filtered = new ArrayList<>(commands);
        setAutoHide(true);

        VBox container = new VBox();
        container.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-background-radius: 16; " +
            "-fx-border-color: " + AppTheme.border() + "; -fx-border-radius: 16; " +
            "-fx-effect: dropshadow(gaussian, rgba(0,0,0,0.12), 30, 0, 0, 5);");
        container.setPrefWidth(500);
        container.setMaxHeight(400);

        searchField = new TextField();
        searchField.setPromptText("Type a command or search...");
        searchField.setStyle("-fx-font-size: 15px; -fx-padding: 12 16; -fx-background-color: transparent; " +
            "-fx-border-color: transparent transparent " + AppTheme.border() + " transparent; -fx-border-width: 0 0 1 0;");

        Label hintLabel = new Label("Use arrows to navigate, Enter to select, Esc to close");
        hintLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.textTertiary() + "; -fx-padding: 4 16;");

        resultsList = new VBox();
        ScrollPane scrollPane = new ScrollPane(resultsList);
        scrollPane.setFitToWidth(true);
        scrollPane.setStyle("-fx-background-color: transparent; -fx-border-color: transparent;");
        scrollPane.setPrefHeight(300);

        container.getChildren().addAll(searchField, hintLabel, scrollPane);
        getContent().add(container);

        searchField.textProperty().addListener((obs, old, val) -> filterCommands(val));

        searchField.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            if (e.getCode() == KeyCode.DOWN) {
                selectedIndex = Math.min(selectedIndex + 1, filtered.size() - 1);
                renderResults();
                e.consume();
            } else if (e.getCode() == KeyCode.UP) {
                selectedIndex = Math.max(selectedIndex - 1, 0);
                renderResults();
                e.consume();
            } else if (e.getCode() == KeyCode.ENTER) {
                if (selectedIndex >= 0 && selectedIndex < filtered.size()) {
                    hide();
                    filtered.get(selectedIndex).action.run();
                }
                e.consume();
            } else if (e.getCode() == KeyCode.ESCAPE) {
                hide();
                e.consume();
            }
        });

        filterCommands("");
    }

    private void filterCommands(String query) {
        if (query == null || query.isBlank()) {
            filtered = new ArrayList<>(allCommands);
        } else {
            String lower = query.toLowerCase();
            filtered = allCommands.stream()
                .filter(c -> c.name.toLowerCase().contains(lower) || c.category.toLowerCase().contains(lower))
                .collect(Collectors.toList());
        }
        selectedIndex = 0;
        renderResults();
    }

    private void renderResults() {
        resultsList.getChildren().clear();
        String currentCategory = "";
        for (int i = 0; i < filtered.size(); i++) {
            Command cmd = filtered.get(i);

            if (!cmd.category.equals(currentCategory)) {
                currentCategory = cmd.category;
                Label catLabel = new Label(currentCategory.toUpperCase());
                catLabel.setStyle("-fx-font-size: 10px; -fx-font-weight: 700; -fx-text-fill: " +
                    AppTheme.textTertiary() + "; -fx-padding: 8 16 4 16;");
                resultsList.getChildren().add(catLabel);
            }

            HBox row = new HBox(12);
            row.setAlignment(Pos.CENTER_LEFT);
            row.setPadding(new Insets(8, 16, 8, 16));

            FontIcon icon = new FontIcon(cmd.icon);
            icon.setIconSize(14);
            icon.setIconColor(Color.web(AppTheme.textSecondary()));

            Label nameLabel = new Label(cmd.name);
            nameLabel.setStyle("-fx-font-size: 13px; -fx-text-fill: " + AppTheme.textPrimary() + ";");

            Region spacer = new Region();
            HBox.setHgrow(spacer, Priority.ALWAYS);

            row.getChildren().addAll(icon, nameLabel, spacer);

            if (cmd.shortcut != null) {
                Label shortcutLabel = new Label(cmd.shortcut);
                shortcutLabel.setStyle("-fx-font-size: 10px; -fx-text-fill: " + AppTheme.textTertiary() +
                    "; -fx-background-color: " + AppTheme.bgSecondary() + "; -fx-padding: 2 6; -fx-background-radius: 4;");
                row.getChildren().add(shortcutLabel);
            }

            if (i == selectedIndex) {
                row.setStyle("-fx-background-color: " + AppTheme.PRIMARY_SUBTLE + ";");
            }

            final int idx = i;
            row.setOnMouseClicked(e -> { hide(); filtered.get(idx).action.run(); });
            row.setOnMouseEntered(e -> { selectedIndex = idx; renderResults(); });

            resultsList.getChildren().add(row);
        }

        if (filtered.isEmpty()) {
            Label noResults = new Label("No matching commands");
            noResults.setStyle("-fx-font-size: 13px; -fx-text-fill: " + AppTheme.textTertiary() + "; -fx-padding: 20;");
            noResults.setAlignment(Pos.CENTER);
            resultsList.getChildren().add(noResults);
        }
    }

    public void showCentered(Window owner) {
        searchField.clear();
        filterCommands("");
        double x = owner.getX() + (owner.getWidth() - 500) / 2;
        double y = owner.getY() + 80;
        show(owner, x, y);
        Platform.runLater(() -> searchField.requestFocus());
    }
}
