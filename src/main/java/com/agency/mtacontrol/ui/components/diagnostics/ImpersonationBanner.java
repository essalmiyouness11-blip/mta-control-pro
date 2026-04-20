package com.agency.mtacontrol.ui.components.diagnostics;

import com.agency.mtacontrol.security.ImpersonationContext;
import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

/**
 * Top-of-window banner shown while admin impersonation is active.
 * Unmissable amber strip with "Acting as &lt;user&gt; — [Exit]".
 *
 * <p>Bind-based visibility: the banner self-hides when
 * {@link ImpersonationContext#impersonatedUsernameProperty()} is null, and
 * appears as soon as an admin starts impersonating someone.
 *
 * <p>Mount this once at the top of the main window — {@code BorderPane.setTop}
 * works well. The banner collapses to zero height when inactive via
 * {@code managedProperty} binding, so it doesn't consume layout space.
 */
public class ImpersonationBanner extends HBox {

    public ImpersonationBanner() {
        super(AppTheme.SPACING_MD);
        setAlignment(Pos.CENTER_LEFT);
        setPadding(new Insets(8, 16, 8, 16));
        setStyle("-fx-background-color: " + AppTheme.WARNING_BG + "; "
                + "-fx-border-color: " + AppTheme.WARNING + "; "
                + "-fx-border-width: 0 0 2 0;");

        FontIcon icon = new FontIcon(FontAwesomeSolid.USER_SECRET);
        icon.setIconSize(16);
        try { icon.setIconColor(javafx.scene.paint.Color.web(AppTheme.WARNING_DARK)); } catch (Exception ignored) {}

        Label label = new Label();
        label.setStyle("-fx-font-size: 12px; -fx-font-weight: 700; -fx-text-fill: " + AppTheme.WARNING_DARK + ";");
        ImpersonationContext ctx = ImpersonationContext.get();
        label.textProperty().bind(
                javafx.beans.binding.Bindings.createStringBinding(() -> {
                    String target = ctx.impersonatedUsernameProperty().get();
                    if (target == null) return "";
                    String admin = ctx.getActor() != null ? ctx.getActor() : "admin";
                    return "Acting as '" + target + "' — all actions will be audited as performed by '"
                            + admin + "' on their behalf.";
                }, ctx.impersonatedUsernameProperty()));

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button exit = new Button("Exit impersonation");
        FontIcon exitIcon = new FontIcon(FontAwesomeSolid.SIGN_OUT_ALT);
        exitIcon.setIconSize(11);
        exit.setGraphic(exitIcon);
        exit.setStyle("-fx-background-color: " + AppTheme.WARNING_DARK + "; -fx-text-fill: white; "
                + "-fx-font-size: 11px; -fx-font-weight: 700; -fx-padding: 4 10; "
                + "-fx-background-radius: 4; -fx-cursor: hand;");
        exit.setOnAction(e -> ctx.end());

        getChildren().addAll(icon, label, spacer, exit);

        // Bind visibility to the impersonation state
        visibleProperty().bind(ctx.impersonatedUsernameProperty().isNotNull());
        managedProperty().bind(visibleProperty());
    }
}
