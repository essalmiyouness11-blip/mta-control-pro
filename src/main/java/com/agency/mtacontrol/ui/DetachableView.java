package com.agency.mtacontrol.ui;

import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Tooltip;
import javafx.scene.image.Image;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import java.util.function.Supplier;

/**
 * Helper for "popping out" a view into its own top-level window.
 *
 * Typical usage from a pane:
 *
 * <pre>
 *   Button popOut = DetachableView.buildDetachButton("rt-monitor", "Real-Time Monitor",
 *       () -&gt; new RealtimeMonitoringPane(() -&gt; cachedServers));
 * </pre>
 *
 * - If a detached window with the same id is already open, it is focused
 *   instead of duplicated.
 * - New windows are registered with {@link WindowManager} so the Windows menu
 *   can list them and the theme manager can propagate dark-mode changes.
 * - The created Stage is non-modal and shares the same app-wide stylesheets.
 */
public final class DetachableView {

    private DetachableView() {}

    /**
     * Create a fresh detached window. If one with the same id already exists,
     * it is raised to the front instead.
     *
     * @param id        stable id for de-duplication (e.g., "rt-monitor")
     * @param title     window title bar text
     * @param supplier  builds the content Node each time a new window opens
     * @param owner     parent window (for positioning / focus group)
     */
    public static void open(String id, String title, Supplier<Parent> supplier, Window owner) {
        WindowManager wm = WindowManager.getInstance();
        WindowManager.DetachedWindow existing = wm.findById(id);
        if (existing != null) {
            wm.focus(existing);
            return;
        }

        Parent content = supplier.get();
        if (!(content instanceof VBox) && !(content.getStyleClass().contains("bg-primary"))) {
            // Ensure every detached window has a background so dark mode renders correctly.
            content.getStyleClass().add("bg-primary");
        }

        Stage stage = new Stage();
        stage.setTitle(title + " — MTA Control Center");
        if (owner != null) stage.initOwner(owner);
        stage.setWidth(1100);
        stage.setHeight(720);

        Scene scene = new Scene(content);
        // Link the same stylesheets as the main scene.
        if (owner instanceof Stage os && os.getScene() != null) {
            scene.getStylesheets().addAll(os.getScene().getStylesheets());
        } else {
            String awsTheme = DetachableView.class.getResource("/css/aws-theme.css").toExternalForm();
            scene.getStylesheets().add(awsTheme);
        }

        // Copy the app icon from the main window, if set.
        if (owner instanceof Stage ownerStage) {
            for (Image icon : ownerStage.getIcons()) {
                stage.getIcons().add(icon);
            }
        }

        stage.setScene(scene);
        wm.register(id, title, stage);
        stage.show();
    }

    /**
     * Build a reusable "Detach" button that opens the given view in a new window.
     * Place this in the toolbar/header of any view you want to make detachable.
     */
    public static Button buildDetachButton(String id, String title, Supplier<Parent> supplier) {
        Button btn = new Button();
        FontIcon icon = new FontIcon(FontAwesomeSolid.EXTERNAL_LINK_ALT);
        icon.setIconSize(12);
        btn.setGraphic(icon);
        btn.getStyleClass().addAll("button", "button-ghost");
        btn.setTooltip(new Tooltip("Open in a new window"));
        btn.setOnAction(e -> {
            Window owner = btn.getScene() != null ? btn.getScene().getWindow() : null;
            open(id, title, supplier, owner);
        });
        return btn;
    }

    /**
     * Variant that includes a visible "Detach" label next to the icon.
     */
    public static Button buildDetachButtonWithLabel(String id, String title, Supplier<Parent> supplier) {
        Button btn = buildDetachButton(id, title, supplier);
        btn.setText("Detach");
        return btn;
    }

    /**
     * Convenience helper for custom stylized detach affordances.
     */
    public static FontIcon detachIcon() {
        FontIcon icon = new FontIcon(FontAwesomeSolid.EXTERNAL_LINK_ALT);
        icon.setIconSize(AppTheme.ICON_SM);
        return icon;
    }
}
