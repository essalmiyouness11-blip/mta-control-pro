package com.agency.mtacontrol.ui;

import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.scene.Scene;
import javafx.stage.Stage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Iterator;

/**
 * Tracks detached application windows (views popped out into their own Stage)
 * and broadcasts theme changes to all of them.
 *
 * The main application window is managed by MtaControlApp directly; this
 * service only owns the secondary windows created via {@link DetachableView}.
 * It provides:
 *
 *  - A live {@link ObservableList} of open windows so a "Windows" menu can
 *    refresh as windows open/close.
 *  - Automatic theme propagation — when the user toggles dark/high-contrast,
 *    all detached windows pick it up.
 *  - {@link #focus(DetachedWindow)} to raise an existing window instead of
 *    opening a duplicate.
 *  - {@link #closeAll()} for a clean shutdown hook.
 *
 * All operations are thread-safe for FX-thread callers.
 */
public class WindowManager {

    private static final Logger log = LoggerFactory.getLogger(WindowManager.class);
    private static WindowManager instance;

    private final ObservableList<DetachedWindow> openWindows = FXCollections.observableArrayList();
    private boolean themeListenerInstalled = false;

    public static class DetachedWindow {
        public final String id;
        public final String title;
        public final Stage stage;

        DetachedWindow(String id, String title, Stage stage) {
            this.id = id;
            this.title = title;
            this.stage = stage;
        }
    }

    private WindowManager() {}

    public static synchronized WindowManager getInstance() {
        if (instance == null) {
            instance = new WindowManager();
        }
        return instance;
    }

    /**
     * Register a newly created detached window. The window will be added to
     * {@link #getOpenWindows()} and auto-removed on close.
     *
     * @return the tracker object (useful for later focus() calls)
     */
    public DetachedWindow register(String id, String title, Stage stage) {
        installThemeListenerIfNeeded();
        DetachedWindow w = new DetachedWindow(id, title, stage);
        openWindows.add(w);

        // Apply current theme immediately so the new window matches the main.
        Scene scene = stage.getScene();
        if (scene != null) {
            ThemeManager.getInstance().applyThemeToScene(scene);
        }

        stage.setOnCloseRequest(e -> remove(w));
        stage.setOnHidden(e -> remove(w));
        log.info("Registered detached window: id='{}' title='{}' ({} total)", id, title, openWindows.size());
        return w;
    }

    private void remove(DetachedWindow w) {
        openWindows.remove(w);
        log.debug("Unregistered detached window: id='{}' ({} remaining)", w.id, openWindows.size());
    }

    /** All currently open detached windows (observable, safe to bind to). */
    public ObservableList<DetachedWindow> getOpenWindows() {
        return openWindows;
    }

    /** Find an already-open window with this id, or null. */
    public DetachedWindow findById(String id) {
        for (DetachedWindow w : openWindows) {
            if (w.id.equals(id)) return w;
        }
        return null;
    }

    /** Bring an existing detached window to front. */
    public void focus(DetachedWindow w) {
        if (w == null) return;
        Platform.runLater(() -> {
            w.stage.show();
            w.stage.toFront();
            w.stage.requestFocus();
        });
    }

    /** Close every detached window (shutdown / logout hook). */
    public void closeAll() {
        // Iterate over a copy — closing mutates the list via setOnHidden.
        for (Iterator<DetachedWindow> it = openWindows.iterator(); it.hasNext();) {
            DetachedWindow w = it.next();
            try {
                w.stage.close();
            } catch (Exception ignored) {}
        }
        openWindows.clear();
    }

    /**
     * Install a one-time listener on ThemeManager so toggling dark mode or
     * high contrast immediately updates every detached window.
     */
    private void installThemeListenerIfNeeded() {
        if (themeListenerInstalled) return;
        themeListenerInstalled = true;
        ThemeManager.getInstance().addThemeChangeListener(() -> {
            for (DetachedWindow w : openWindows) {
                Scene s = w.stage.getScene();
                if (s != null) {
                    ThemeManager.getInstance().applyThemeToScene(s);
                }
            }
        });
    }
}
