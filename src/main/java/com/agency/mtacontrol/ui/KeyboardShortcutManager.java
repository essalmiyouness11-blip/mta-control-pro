package com.agency.mtacontrol.ui;

import javafx.scene.Scene;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.Map;
import java.util.function.BooleanSupplier;

/**
 * Manages global keyboard shortcuts for the application.
 * Provides centralized shortcut handling with customizable actions.
 */
public class KeyboardShortcutManager {
    private static final Logger log = LoggerFactory.getLogger(KeyboardShortcutManager.class);

    private static KeyboardShortcutManager instance;

    private Scene mainScene;
    private final Map<String, Runnable> actions = new HashMap<>();
    private final Map<String, BooleanSupplier> enabledConditions = new HashMap<>();
    private final Map<String, KeyCombination> currentBindings = new java.util.LinkedHashMap<>();
    private final java.util.List<Runnable> bindingListeners = new java.util.ArrayList<>();

    // Action keys
    public static final String ACTION_REFRESH = "refresh";
    public static final String ACTION_RELEASE_SELECTED = "release_selected";
    public static final String ACTION_COPY = "copy";
    public static final String ACTION_SEARCH = "search";
    public static final String ACTION_TOGGLE_DARK_MODE = "toggle_dark_mode";
    public static final String ACTION_SELECT_ALL = "select_all";
    public static final String ACTION_ESCAPE = "escape";
    public static final String ACTION_NEW = "new";
    public static final String ACTION_SAVE = "save";
    public static final String ACTION_UNDO = "undo";
    public static final String ACTION_REDO = "redo";
    public static final String ACTION_HELP = "help";
    public static final String ACTION_SWITCH_ACCOUNT = "switch_account";

    private KeyboardShortcutManager() {
    }

    public static synchronized KeyboardShortcutManager getInstance() {
        if (instance == null) {
            instance = new KeyboardShortcutManager();
        }
        return instance;
    }

    /**
     * Sets the main scene and initializes default shortcuts.
     */
    public void initialize(Scene scene) {
        this.mainScene = scene;
        setupDefaultShortcuts();
        log.info("Keyboard shortcuts initialized");
    }

    /**
     * Sets up the default keyboard shortcuts.
     */
    private void setupDefaultShortcuts() {
        if (mainScene == null) {
            return;
        }

        // Ctrl+R - Refresh current view
        addShortcut(
                new KeyCodeCombination(KeyCode.R, KeyCombination.CONTROL_DOWN),
                ACTION_REFRESH
        );

        // Delete - Release selected IPs
        addShortcut(
                new KeyCodeCombination(KeyCode.DELETE),
                ACTION_RELEASE_SELECTED
        );

        // Ctrl+C - Copy selected
        addShortcut(
                new KeyCodeCombination(KeyCode.C, KeyCombination.CONTROL_DOWN),
                ACTION_COPY
        );

        // Ctrl+F - Focus search
        addShortcut(
                new KeyCodeCombination(KeyCode.F, KeyCombination.CONTROL_DOWN),
                ACTION_SEARCH
        );

        // Ctrl+D - Toggle dark mode
        addShortcut(
                new KeyCodeCombination(KeyCode.D, KeyCombination.CONTROL_DOWN),
                ACTION_TOGGLE_DARK_MODE
        );

        // Ctrl+A - Select all
        addShortcut(
                new KeyCodeCombination(KeyCode.A, KeyCombination.CONTROL_DOWN),
                ACTION_SELECT_ALL
        );

        // Escape - Clear selection / Close dialog
        addShortcut(
                new KeyCodeCombination(KeyCode.ESCAPE),
                ACTION_ESCAPE
        );

        // Ctrl+N - New (allocate IP, etc.)
        addShortcut(
                new KeyCodeCombination(KeyCode.N, KeyCombination.CONTROL_DOWN),
                ACTION_NEW
        );

        // Ctrl+S - Save
        addShortcut(
                new KeyCodeCombination(KeyCode.S, KeyCombination.CONTROL_DOWN),
                ACTION_SAVE
        );

        // Ctrl+Z - Undo
        addShortcut(
                new KeyCodeCombination(KeyCode.Z, KeyCombination.CONTROL_DOWN),
                ACTION_UNDO
        );

        // Ctrl+Y or Ctrl+Shift+Z - Redo
        addShortcut(
                new KeyCodeCombination(KeyCode.Y, KeyCombination.CONTROL_DOWN),
                ACTION_REDO
        );

        // F1 - Help
        addShortcut(
                new KeyCodeCombination(KeyCode.F1),
                ACTION_HELP
        );

        // F5 - Refresh current view (alternative to Ctrl+R)
        addShortcut(
                new KeyCodeCombination(KeyCode.F5),
                ACTION_REFRESH
        );

        // Ctrl+Shift+A - Switch cloud account
        addShortcut(
                new KeyCodeCombination(KeyCode.A, KeyCombination.CONTROL_DOWN, KeyCombination.SHIFT_DOWN),
                ACTION_SWITCH_ACCOUNT
        );
    }

    /**
     * Adds a keyboard shortcut to the scene.
     */
    private void addShortcut(KeyCombination keyCombination, String actionKey) {
        if (mainScene == null) {
            return;
        }
        currentBindings.put(actionKey, keyCombination);

        mainScene.getAccelerators().put(keyCombination, () -> {
            // Check if the action should be suppressed (e.g., when typing in a text field)
            if (shouldSuppressShortcut(keyCombination)) {
                return;
            }

            // Check if the action is enabled
            BooleanSupplier condition = enabledConditions.get(actionKey);
            if (condition != null && !condition.getAsBoolean()) {
                return;
            }

            // Execute the action
            Runnable action = actions.get(actionKey);
            if (action != null) {
                try {
                    action.run();
                    log.debug("Executed shortcut action: {}", actionKey);
                } catch (Exception e) {
                    log.error("Error executing shortcut action: {}", actionKey, e);
                }
            }
        });
    }

    /**
     * Checks if the shortcut should be suppressed based on current focus.
     */
    private boolean shouldSuppressShortcut(KeyCombination keyCombination) {
        if (mainScene == null || mainScene.getFocusOwner() == null) {
            return false;
        }

        // Don't suppress if it's a system shortcut (Ctrl+C, Ctrl+V, etc. in text fields are handled by the field)
        if (mainScene.getFocusOwner() instanceof javafx.scene.control.TextInputControl) {
            // Allow Ctrl+C, Ctrl+V, Ctrl+A, Ctrl+X in text fields (they handle it themselves)
            if (keyCombination instanceof KeyCodeCombination kcc) {
                KeyCode code = kcc.getCode();
                if (kcc.getControl() == KeyCombination.ModifierValue.DOWN) {
                    // These are handled by the text field itself
                    if (code == KeyCode.C || code == KeyCode.V || code == KeyCode.X ||
                            code == KeyCode.A || code == KeyCode.Z || code == KeyCode.Y) {
                        return true;
                    }
                }
            }
        }

        return false;
    }

    /**
     * Registers an action handler for a shortcut.
     */
    public void setAction(String actionKey, Runnable action) {
        actions.put(actionKey, action);
    }

    /**
     * Sets a condition that must be true for the action to execute.
     */
    public void setEnabledCondition(String actionKey, BooleanSupplier condition) {
        enabledConditions.put(actionKey, condition);
    }

    /**
     * Removes an action handler.
     */
    public void removeAction(String actionKey) {
        actions.remove(actionKey);
        enabledConditions.remove(actionKey);
    }

    /**
     * Convenience method to set up refresh action.
     */
    public void setRefreshAction(Runnable action) {
        setAction(ACTION_REFRESH, action);
    }

    /**
     * Convenience method to set up release selected action.
     */
    public void setReleaseSelectedAction(Runnable action) {
        setAction(ACTION_RELEASE_SELECTED, action);
    }

    /**
     * Convenience method to set up copy action.
     */
    public void setCopyAction(Runnable action) {
        setAction(ACTION_COPY, action);
    }

    /**
     * Convenience method to set up search focus action.
     */
    public void setSearchAction(Runnable action) {
        setAction(ACTION_SEARCH, action);
    }

    /**
     * Convenience method to set up dark mode toggle.
     */
    public void setToggleDarkModeAction(Runnable action) {
        setAction(ACTION_TOGGLE_DARK_MODE, action);
    }

    /**
     * Convenience method to set up select all action.
     */
    public void setSelectAllAction(Runnable action) {
        setAction(ACTION_SELECT_ALL, action);
    }

    /**
     * Convenience method to set up escape action.
     */
    public void setEscapeAction(Runnable action) {
        setAction(ACTION_ESCAPE, action);
    }

    /**
     * Convenience method to set up new action.
     */
    public void setNewAction(Runnable action) {
        setAction(ACTION_NEW, action);
    }

    /**
     * Convenience method to set up save action.
     */
    public void setSaveAction(Runnable action) {
        setAction(ACTION_SAVE, action);
    }

    /**
     * Convenience method to set up help action.
     */
    public void setHelpAction(Runnable action) {
        setAction(ACTION_HELP, action);
    }

    /**
     * Adds a custom shortcut with a specific key combination.
     */
    public void addCustomShortcut(KeyCode key, boolean ctrl, boolean shift, boolean alt, String actionKey, Runnable action) {
        KeyCombination.ModifierValue ctrlMod = ctrl ? KeyCombination.ModifierValue.DOWN : KeyCombination.ModifierValue.UP;
        KeyCombination.ModifierValue shiftMod = shift ? KeyCombination.ModifierValue.DOWN : KeyCombination.ModifierValue.UP;
        KeyCombination.ModifierValue altMod = alt ? KeyCombination.ModifierValue.DOWN : KeyCombination.ModifierValue.UP;

        KeyCodeCombination combination = new KeyCodeCombination(key, shiftMod, ctrlMod, altMod,
                KeyCombination.ModifierValue.UP, KeyCombination.ModifierValue.UP);

        actions.put(actionKey, action);
        addShortcut(combination, actionKey);
    }

    /**
     * Rebind an action to a new key combination. Removes the old accelerator
     * (if any) and installs the new one. Returns false if the new combination
     * is already bound to a different action.
     */
    public boolean rebind(String actionKey, KeyCombination newCombo) {
        if (mainScene == null || actionKey == null || newCombo == null) return false;

        for (Map.Entry<String, KeyCombination> e : currentBindings.entrySet()) {
            if (!e.getKey().equals(actionKey) && newCombo.equals(e.getValue())) {
                return false; // conflict
            }
        }

        KeyCombination old = currentBindings.get(actionKey);
        if (old != null) {
            mainScene.getAccelerators().remove(old);
        }
        addShortcut(newCombo, actionKey);
        bindingListeners.forEach(Runnable::run);
        return true;
    }

    /** Snapshot of all currently bound actions -> key combinations. */
    public Map<String, KeyCombination> getBindings() {
        return new java.util.LinkedHashMap<>(currentBindings);
    }

    /** Listener fired whenever bindings change (used by the rebinding UI). */
    public void addBindingListener(Runnable listener) {
        if (listener != null) bindingListeners.add(listener);
    }

    /** Reset all shortcuts to their hardcoded defaults. */
    public void resetToDefaults() {
        if (mainScene == null) return;
        for (KeyCombination k : currentBindings.values()) {
            mainScene.getAccelerators().remove(k);
        }
        currentBindings.clear();
        setupDefaultShortcuts();
        bindingListeners.forEach(Runnable::run);
    }

    /** Returns the current shortcut combination for an action, or null. */
    public KeyCombination getBinding(String actionKey) {
        return currentBindings.get(actionKey);
    }

    /**
     * Returns a formatted string describing the shortcut for display.
     */
    public static String getShortcutText(String actionKey) {
        return switch (actionKey) {
            case ACTION_REFRESH -> "Ctrl+R / F5";
            case ACTION_RELEASE_SELECTED -> "Delete";
            case ACTION_COPY -> "Ctrl+C";
            case ACTION_SEARCH -> "Ctrl+F";
            case ACTION_TOGGLE_DARK_MODE -> "Ctrl+D";
            case ACTION_SELECT_ALL -> "Ctrl+A";
            case ACTION_ESCAPE -> "Esc";
            case ACTION_NEW -> "Ctrl+N";
            case ACTION_SAVE -> "Ctrl+S";
            case ACTION_UNDO -> "Ctrl+Z";
            case ACTION_REDO -> "Ctrl+Y";
            case ACTION_HELP -> "F1";
            case ACTION_SWITCH_ACCOUNT -> "Ctrl+Shift+A";
            default -> "";
        };
    }

    /**
     * Returns a description of the shortcut for tooltips.
     */
    public static String getShortcutDescription(String actionKey) {
        return switch (actionKey) {
            case ACTION_REFRESH -> "Refresh current view (Ctrl+R / F5)";
            case ACTION_RELEASE_SELECTED -> "Release selected IPs (Delete)";
            case ACTION_COPY -> "Copy selected items (Ctrl+C)";
            case ACTION_SEARCH -> "Focus search box (Ctrl+F)";
            case ACTION_TOGGLE_DARK_MODE -> "Toggle dark mode (Ctrl+D)";
            case ACTION_SELECT_ALL -> "Select all items (Ctrl+A)";
            case ACTION_ESCAPE -> "Clear selection / Close (Esc)";
            case ACTION_NEW -> "New item (Ctrl+N)";
            case ACTION_SAVE -> "Save changes (Ctrl+S)";
            case ACTION_UNDO -> "Undo last action (Ctrl+Z)";
            case ACTION_REDO -> "Redo last action (Ctrl+Y)";
            case ACTION_HELP -> "Show help (F1)";
            case ACTION_SWITCH_ACCOUNT -> "Switch cloud account (Ctrl+Shift+A)";
            default -> "";
        };
    }
}
