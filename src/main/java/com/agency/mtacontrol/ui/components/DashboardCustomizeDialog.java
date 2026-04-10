package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.service.UserPreferencesService;
import com.agency.mtacontrol.ui.ThemeManager;
import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Window;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

/**
 * Modal dialog where users can show/hide dashboard sections. Changes apply
 * immediately via {@link UserPreferencesService#addDashboardWidgetListener}.
 */
public class DashboardCustomizeDialog extends Dialog<Void> {

    public DashboardCustomizeDialog(Window owner) {
        setTitle("Customize Dashboard");
        initOwner(owner);
        initModality(javafx.stage.Modality.APPLICATION_MODAL);

        VBox root = new VBox(AppTheme.SPACING_MD);
        root.setPadding(new Insets(AppTheme.SPACING_LG));
        root.setMinWidth(420);

        FontIcon headerIcon = new FontIcon(FontAwesomeSolid.SLIDERS_H);
        headerIcon.setIconSize(AppTheme.ICON_LG);
        headerIcon.setIconColor(AppTheme.color(AppTheme.PRIMARY));
        Label title = new Label("Customize Dashboard");
        title.getStyleClass().add("label-subtitle");
        Label subtitle = new Label("Toggle visibility for each dashboard section. Changes save automatically.");
        subtitle.getStyleClass().add("label-helper");
        subtitle.setWrapText(true);
        HBox titleRow = new HBox(AppTheme.SPACING_SM, headerIcon, title);
        titleRow.setAlignment(Pos.CENTER_LEFT);
        VBox headerBox = new VBox(AppTheme.SPACING_XXS, titleRow, subtitle);

        UserPreferencesService prefs = UserPreferencesService.getInstance();

        VBox toggles = new VBox(AppTheme.SPACING_SM);
        toggles.getChildren().addAll(
                buildToggle(prefs, "email-stats", "Email Delivery Stats",
                        "Delivery rate, bounce rate, queue size, RBL status"),
                buildToggle(prefs, "infra-stats", "Infrastructure Stats",
                        "Active servers, sending IPs, PMTA status, DNS status"),
                buildToggle(prefs, "quick-actions", "Quick Actions",
                        "Frequently used shortcut buttons"),
                buildToggle(prefs, "bottom-row", "Activity & Alerts",
                        "Recent operations timeline and alerts panel"));

        root.getChildren().addAll(headerBox, toggles);

        getDialogPane().setContent(root);
        getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
        getDialogPane().getStyleClass().add("bg-surface");

        try {
            Scene scene = getDialogPane().getScene();
            if (scene != null) ThemeManager.getInstance().applyThemeToScene(scene);
        } catch (Exception ignored) {}
    }

    private HBox buildToggle(UserPreferencesService prefs, String key, String label, String desc) {
        CheckBox cb = new CheckBox();
        cb.setSelected(prefs.isDashboardWidgetVisible(key));
        cb.setOnAction(e -> prefs.setDashboardWidgetVisible(key, cb.isSelected()));

        Label nameLbl = new Label(label);
        nameLbl.getStyleClass().add("label-section-header");
        Label descLbl = new Label(desc);
        descLbl.getStyleClass().add("label-helper");
        descLbl.setWrapText(true);
        VBox info = new VBox(2, nameLbl, descLbl);

        HBox row = new HBox(AppTheme.SPACING_SM, cb, info);
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().add("settings-provider-row");
        row.setPadding(new Insets(AppTheme.SPACING_SM, AppTheme.SPACING_MD, AppTheme.SPACING_SM, AppTheme.SPACING_MD));
        return row;
    }
}
