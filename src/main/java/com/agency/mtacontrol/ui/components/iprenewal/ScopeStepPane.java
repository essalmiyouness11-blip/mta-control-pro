package com.agency.mtacontrol.ui.components.iprenewal;

import com.agency.mtacontrol.security.VaultService;
import com.agency.mtacontrol.service.cloud.SecondaryIPRenewalService;
import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.cell.CheckBoxTableCell;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import java.util.function.Supplier;

/**
 * Step 1: Select Instances. Instance table with checkboxes, search filter,
 * select-all/deselect, refresh. Simple extraction — reads from and writes
 * to {@link IPRenewalModel} directly, no ViewModel needed.
 */
public class ScopeStepPane {

    private static final String COLOR_SUCCESS = AppTheme.SUCCESS_DARK;
    private static final String COLOR_WARNING = AppTheme.WARNING;
    private static final String COLOR_DANGER = AppTheme.DANGER;
    private static final String COLOR_PRIMARY = AppTheme.PRIMARY;

    private final IPRenewalModel model;
    private final VaultService vaultService;
    private final SecondaryIPRenewalService renewalService;
    private final VBox root;
    private Label selectionSummaryLabel;

    public ScopeStepPane(IPRenewalModel model, VaultService vaultService,
                          SecondaryIPRenewalService renewalService) {
        this.model = model;
        this.vaultService = vaultService;
        this.renewalService = renewalService;
        this.root = buildContent();
    }

    public Node getContent() { return root; }

    public Supplier<Boolean> getValidator() {
        return () -> {
            long selected = model.getSelectedIpCount();
            if (selected == 0) {
                com.agency.mtacontrol.ui.components.ToastNotification.warning(
                        "Select at least one instance with secondary IPs");
                return false;
            }
            return true;
        };
    }

    /** Trigger an async instance load + refresh the selection summary. */
    public void refresh() {
        selectionSummaryLabel.setText("Loading instances...");
        new Thread(() -> {
            model.loadInstances(renewalService);
            Platform.runLater(this::updateSummary);
        }, "scope-load-instances").start();
    }

    private VBox buildContent() {
        VBox content = new VBox(16);
        content.setFillWidth(true);

        // Info banner
        HBox info = new HBox(AppTheme.SPACING_SM);
        info.setAlignment(Pos.CENTER_LEFT);
        info.setPadding(new javafx.geometry.Insets(10, 14, 10, 14));
        info.setStyle("-fx-background-color: #DEEBFF; -fx-background-radius: 6;");
        FontIcon infoIcon = new FontIcon(FontAwesomeSolid.INFO_CIRCLE);
        infoIcon.setIconSize(16);
        infoIcon.setIconColor(Color.web(COLOR_PRIMARY));
        Label infoLabel = new Label("Select the instances you want to renew secondary IPs for. "
                + "All secondary public IPs on selected instances will be released and replaced.");
        infoLabel.setWrapText(true);
        info.getChildren().addAll(infoIcon, infoLabel);
        content.getChildren().add(info);

        // Search field
        TextField searchField = new TextField();
        searchField.setPromptText("Search instances by name or ID...");
        searchField.getStyleClass().add("styled-input");
        searchField.textProperty().bindBidirectional(model.searchFilterProperty());
        content.getChildren().add(searchField);

        // Selection controls
        FlowPane controls = new FlowPane(8, 8);
        controls.setAlignment(Pos.CENTER_LEFT);

        Button selectAllBtn = smallButton("Select All", FontAwesomeSolid.CHECK_DOUBLE);
        selectAllBtn.setOnAction(e -> model.filteredInstances().forEach(i -> i.setSelected(true)));

        Button deselectAllBtn = smallButton("Deselect All", FontAwesomeSolid.SQUARE);
        deselectAllBtn.setOnAction(e -> model.filteredInstances().forEach(i -> i.setSelected(false)));

        Button refreshBtn = smallButton("Refresh", FontAwesomeSolid.SYNC);
        refreshBtn.setOnAction(e -> refresh());

        selectionSummaryLabel = new Label("Loading instances...");
        selectionSummaryLabel.getStyleClass().add("label-field");
        com.agency.mtacontrol.ui.theme.StyleUtils.applyTextColor(
                selectionSummaryLabel, com.agency.mtacontrol.ui.theme.StyleUtils.TextColor.PRIMARY);

        controls.getChildren().addAll(selectAllBtn, deselectAllBtn, refreshBtn, selectionSummaryLabel);
        content.getChildren().add(controls);

        // Instance table
        TableView<IPRenewalModel.InstanceRowData> table = new TableView<>(model.filteredInstances());
        table.setEditable(true);
        table.getStyleClass().add("card-flat");
        table.setPrefHeight(350);

        TableColumn<IPRenewalModel.InstanceRowData, Boolean> selectCol = new TableColumn<>("");
        selectCol.setCellValueFactory(cd -> cd.getValue().selectedProperty());
        selectCol.setCellFactory(CheckBoxTableCell.forTableColumn(selectCol));
        selectCol.setEditable(true);
        selectCol.prefWidthProperty().bind(table.widthProperty().multiply(0.04));

        TableColumn<IPRenewalModel.InstanceRowData, String> nameCol = new TableColumn<>("Instance Name");
        nameCol.setCellValueFactory(cd -> cd.getValue().instanceNameProperty());
        nameCol.prefWidthProperty().bind(table.widthProperty().multiply(0.18));

        TableColumn<IPRenewalModel.InstanceRowData, String> idCol = new TableColumn<>("Instance ID");
        idCol.setCellValueFactory(cd -> cd.getValue().instanceIdProperty());
        idCol.prefWidthProperty().bind(table.widthProperty().multiply(0.20));

        TableColumn<IPRenewalModel.InstanceRowData, Number> ipCountCol = new TableColumn<>("Secondary IPs");
        ipCountCol.setCellValueFactory(cd -> cd.getValue().ipCountProperty());
        ipCountCol.prefWidthProperty().bind(table.widthProperty().multiply(0.10));

        TableColumn<IPRenewalModel.InstanceRowData, String> publicIpsCol = new TableColumn<>("Public IP Status");
        publicIpsCol.setCellValueFactory(cd -> cd.getValue().ipsPreviewProperty());
        publicIpsCol.prefWidthProperty().bind(table.widthProperty().multiply(0.35));
        publicIpsCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) { setText(null); setStyle(""); return; }
                setText(item);
                if (item.contains("no public IPs")) setStyle("-fx-text-fill: " + COLOR_DANGER + "; -fx-font-style: italic;");
                else if (item.contains("w/o public IP")) setStyle("-fx-text-fill: " + COLOR_WARNING + ";");
                else setStyle("-fx-text-fill: " + COLOR_SUCCESS + ";");
            }
        });

        TableColumn<IPRenewalModel.InstanceRowData, Number> rdnsCol = new TableColumn<>("With RDNS");
        rdnsCol.setCellValueFactory(cd -> cd.getValue().rdnsCountProperty());
        rdnsCol.prefWidthProperty().bind(table.widthProperty().multiply(0.10));

        table.getColumns().addAll(selectCol, nameCol, idCol, ipCountCol, publicIpsCol, rdnsCol);
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);

        // Update summary when data or selection changes
        model.instancesData().addListener((javafx.collections.ListChangeListener<IPRenewalModel.InstanceRowData>)
                c -> updateSummary());

        VBox.setVgrow(table, Priority.ALWAYS);
        content.getChildren().add(table);

        Label tip = new Label("Tip: Double-click an instance to view its secondary IP details");
        tip.getStyleClass().addAll("label-helper");
        content.getChildren().add(tip);

        return content;
    }

    private void updateSummary() {
        long selectedInstances = model.instancesData().stream()
                .filter(IPRenewalModel.InstanceRowData::isSelected).count();
        long selectedIps = model.getSelectedIpCount();
        selectionSummaryLabel.setText(
                selectedInstances + " instance(s) / " + selectedIps + " IP(s) selected");
    }

    private static Button smallButton(String text, FontAwesomeSolid icon) {
        Button btn = new Button(text);
        FontIcon fi = new FontIcon(icon);
        fi.setIconSize(12);
        btn.setGraphic(fi);
        btn.getStyleClass().addAll("button", "button-ghost", "button-sm");
        return btn;
    }
}
