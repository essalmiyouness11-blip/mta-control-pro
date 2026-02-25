package com.agency.mtacontrol.ui;

import com.agency.mtacontrol.service.UserPreferencesService;
import javafx.application.Platform;
import javafx.scene.Parent;
import javafx.scene.Scene;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Manages application theme switching between light and dark modes.
 * Provides centralized theme control for the entire application.
 */
public class ThemeManager {
    private static final Logger log = LoggerFactory.getLogger(ThemeManager.class);
    private static final String DARK_MODE_STYLE_CLASS = "dark-mode";
    private static final String DARK_THEME_CSS = "/css/dark-theme.css";

    private static ThemeManager instance;

    private Scene mainScene;
    private boolean darkMode = false;
    private final List<Runnable> themeChangeListeners = new CopyOnWriteArrayList<>();

    private ThemeManager() {
        // Load initial setting from preferences
        loadFromPreferences();
    }

    public static synchronized ThemeManager getInstance() {
        if (instance == null) {
            instance = new ThemeManager();
        }
        return instance;
    }

    /**
     * Sets the main application scene to apply theme changes to.
     */
    public void setMainScene(Scene scene) {
        this.mainScene = scene;
        // Apply current theme setting to the scene
        applyTheme();
    }

    /**
     * Returns the current main scene.
     */
    public Scene getMainScene() {
        return mainScene;
    }

    /**
     * Checks if dark mode is currently enabled.
     */
    public boolean isDarkMode() {
        return darkMode;
    }

    /**
     * Enables or disables dark mode.
     */
    public void setDarkMode(boolean enabled) {
        if (this.darkMode != enabled) {
            this.darkMode = enabled;
            applyTheme();
            saveToPreferences();
            notifyListeners();
            log.info("Theme changed to: {}", enabled ? "Dark" : "Light");
        }
    }

    /**
     * Toggles between dark and light mode.
     */
    public void toggleDarkMode() {
        setDarkMode(!darkMode);
    }

    /**
     * Applies the current theme to the main scene.
     */
    private void applyTheme() {
        if (mainScene == null) {
            return;
        }

        Platform.runLater(() -> {
            Parent root = mainScene.getRoot();
            if (root == null) {
                return;
            }

            // Apply or remove dark mode class
            if (darkMode) {
                if (!root.getStyleClass().contains(DARK_MODE_STYLE_CLASS)) {
                    root.getStyleClass().add(DARK_MODE_STYLE_CLASS);
                }
                // Add dark theme CSS if not already present
                String darkThemeUrl = getClass().getResource(DARK_THEME_CSS).toExternalForm();
                if (!mainScene.getStylesheets().contains(darkThemeUrl)) {
                    mainScene.getStylesheets().add(darkThemeUrl);
                }
            } else {
                root.getStyleClass().remove(DARK_MODE_STYLE_CLASS);
                // Remove dark theme CSS
                String darkThemeUrl = getClass().getResource(DARK_THEME_CSS).toExternalForm();
                mainScene.getStylesheets().remove(darkThemeUrl);
            }
        });
    }

    /**
     * Applies the current theme to a specific node (useful for dialogs/popups).
     */
    public void applyThemeToNode(Parent node) {
        if (node == null) {
            return;
        }

        Platform.runLater(() -> {
            if (darkMode) {
                if (!node.getStyleClass().contains(DARK_MODE_STYLE_CLASS)) {
                    node.getStyleClass().add(DARK_MODE_STYLE_CLASS);
                }
            } else {
                node.getStyleClass().remove(DARK_MODE_STYLE_CLASS);
            }
        });
    }

    /**
     * Applies the current theme to a scene (useful for separate windows).
     */
    public void applyThemeToScene(Scene scene) {
        if (scene == null) {
            return;
        }

        Platform.runLater(() -> {
            Parent root = scene.getRoot();
            if (root == null) {
                return;
            }

            if (darkMode) {
                if (!root.getStyleClass().contains(DARK_MODE_STYLE_CLASS)) {
                    root.getStyleClass().add(DARK_MODE_STYLE_CLASS);
                }
                String darkThemeUrl = getClass().getResource(DARK_THEME_CSS).toExternalForm();
                if (!scene.getStylesheets().contains(darkThemeUrl)) {
                    scene.getStylesheets().add(darkThemeUrl);
                }
            } else {
                root.getStyleClass().remove(DARK_MODE_STYLE_CLASS);
                String darkThemeUrl = getClass().getResource(DARK_THEME_CSS).toExternalForm();
                scene.getStylesheets().remove(darkThemeUrl);
            }
        });
    }

    /**
     * Adds a listener to be notified when the theme changes.
     */
    public void addThemeChangeListener(Runnable listener) {
        themeChangeListeners.add(listener);
    }

    /**
     * Removes a theme change listener.
     */
    public void removeThemeChangeListener(Runnable listener) {
        themeChangeListeners.remove(listener);
    }

    private void notifyListeners() {
        for (Runnable listener : themeChangeListeners) {
            try {
                Platform.runLater(listener);
            } catch (Exception e) {
                log.error("Error notifying theme change listener", e);
            }
        }
    }

    private void loadFromPreferences() {
        UserPreferencesService prefs = UserPreferencesService.getInstance();
        if (prefs != null) {
            this.darkMode = prefs.isDarkModeEnabled();
        }
    }

    private void saveToPreferences() {
        UserPreferencesService prefs = UserPreferencesService.getInstance();
        if (prefs != null) {
            prefs.setDarkModeEnabled(darkMode);
        }
    }

    /**
     * Returns the appropriate text color for the current theme.
     */
    public String getTextColor() {
        return darkMode ? "#C9D1D9" : "#172B4D";
    }

    /**
     * Returns the appropriate secondary text color for the current theme.
     */
    public String getSecondaryTextColor() {
        return darkMode ? "#8B949E" : "#6B778C";
    }

    /**
     * Returns the appropriate background color for the current theme.
     */
    public String getBackgroundColor() {
        return darkMode ? "#0D1117" : "#FAFBFC";
    }

    /**
     * Returns the appropriate surface color for the current theme.
     */
    public String getSurfaceColor() {
        return darkMode ? "#161B22" : "#FFFFFF";
    }

    /**
     * Returns the appropriate border color for the current theme.
     */
    public String getBorderColor() {
        return darkMode ? "#30363D" : "#DFE1E6";
    }

    /**
     * Returns the appropriate primary color for the current theme.
     */
    public String getPrimaryColor() {
        return darkMode ? "#58A6FF" : "#0052CC";
    }

    /**
     * Returns the appropriate success color for the current theme.
     */
    public String getSuccessColor() {
        return darkMode ? "#3FB950" : "#36B37E";
    }

    /**
     * Returns the appropriate warning color for the current theme.
     */
    public String getWarningColor() {
        return darkMode ? "#D29922" : "#FFAB00";
    }

    /**
     * Returns the appropriate danger color for the current theme.
     */
    public String getDangerColor() {
        return darkMode ? "#F85149" : "#DE350B";
    }
}
