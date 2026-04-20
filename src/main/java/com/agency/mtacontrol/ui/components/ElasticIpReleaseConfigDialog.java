package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.model.Server;
import com.agency.mtacontrol.service.cloud.AWSClientFactory;
import com.agency.mtacontrol.service.cloud.ElasticIPReleaseWorkflow;
import com.agency.mtacontrol.service.cloud.ElasticIPReleaseWorkflow.IpReleaseInfo;
import com.agency.mtacontrol.service.cloud.SecondaryIPRenewalService;
import com.agency.mtacontrol.service.cloud.SecondaryIPRenewalService.SecondaryIPInfo;
import com.agency.mtacontrol.service.operation.impl.ElasticIpReleaseOperation;
import com.agency.mtacontrol.ui.theme.AppTheme;
import com.agency.mtacontrol.ui.theme.StyleUtils;
import javafx.application.Platform;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.control.cell.CheckBoxTableCell;
import javafx.scene.control.cell.PropertyValueFactory;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.stage.Modality;
import javafx.stage.StageStyle;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Pre-release configuration dialog for the "Release Elastic IPs" flow.
 *
 * Replaces the plain yes/no ConfirmationDialog. While the dialog is open we
 * run {@link SecondaryIPRenewalService#discoverSecondaryIPs(List)} in the
 * background, populate a stats card (instances / EIPs / has-PTR), and let the
 * user tune {@link ElasticIpReleaseOperation.Input#ptrCheckDelaySeconds}
 * before confirming. Returns a fully-populated Input on confirm, empty on
 * cancel.
 */
public class ElasticIpReleaseConfigDialog extends Dialog<ElasticIpReleaseOperation.Input> {

    private static final Logger log = LoggerFactory.getLogger(ElasticIpReleaseConfigDialog.class);

    private static final int DEFAULT_PTR_WAIT = 30;
    private static final int MIN_PTR_WAIT = 0;
    private static final int MAX_PTR_WAIT = 300;

    private final List<Server> selected;
    private final AWSClientFactory clientFactory;
    private final List<IpReleaseInfo> preDiscovered;

    private List<IpReleaseInfo> releasables = new ArrayList<>();

    private Label instancesValue;
    private Label eipsValue;
    private Label ptrValue;
    private Label freeValue;
    private Label discoveryHint;
    private ProgressIndicator discoverySpinner;

    private Spinner<Integer> ptrWaitSpinner;
    private Slider ptrWaitSlider;
    private CheckBox confirmCheckbox;
    private CheckBox dryRunCheckbox;
    private Button releaseButton;

    private TableView<ReleaseRow> ipTable;
    private final ObservableList<ReleaseRow> tableRows = FXCollections.observableArrayList();
    private VBox tableCard;
    private Label tableSubtitle;

    private final AtomicBoolean discoveryDone = new AtomicBoolean(false);

    public ElasticIpReleaseConfigDialog(List<Server> selected, AWSClientFactory clientFactory) {
        this(selected, clientFactory, null);
    }

    public static ElasticIpReleaseConfigDialog forPreDiscovered(List<IpReleaseInfo> ips) {
        return new ElasticIpReleaseConfigDialog(List.of(), null, ips);
    }

    private ElasticIpReleaseConfigDialog(List<Server> selected, AWSClientFactory clientFactory,
                                         List<IpReleaseInfo> preDiscovered) {
        this.selected = selected != null ? selected : List.of();
        this.clientFactory = clientFactory;
        this.preDiscovered = preDiscovered;

        initModality(Modality.APPLICATION_MODAL);
        initStyle(StageStyle.DECORATED);
        setTitle("Release Elastic IPs");
        setResizable(true);

        ScrollPane scroll = new ScrollPane(buildContent());
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("scroll-transparent");
        scroll.setStyle("-fx-background-color: transparent; -fx-background: transparent;");

        getDialogPane().setContent(scroll);
        getDialogPane().setPrefWidth(720);
        getDialogPane().setPrefHeight(760);
        getDialogPane().setMinHeight(520);
        getDialogPane().getStyleClass().add("bg-surface");
        try {
            String awsCss = ElasticIpReleaseConfigDialog.class.getResource("/css/aws-theme.css") != null
                    ? ElasticIpReleaseConfigDialog.class.getResource("/css/aws-theme.css").toExternalForm() : null;
            String darkCss = ElasticIpReleaseConfigDialog.class.getResource("/css/dark-theme.css") != null
                    ? ElasticIpReleaseConfigDialog.class.getResource("/css/dark-theme.css").toExternalForm() : null;
            if (awsCss != null) getDialogPane().getStylesheets().add(awsCss);
            if (darkCss != null) getDialogPane().getStylesheets().add(darkCss);
        } catch (Exception ignored) {}

        ButtonType releaseBtnType = new ButtonType("Release IPs", ButtonBar.ButtonData.OK_DONE);
        ButtonType cancelBtnType = new ButtonType("Cancel", ButtonBar.ButtonData.CANCEL_CLOSE);
        getDialogPane().getButtonTypes().addAll(cancelBtnType, releaseBtnType);

        releaseButton = (Button) getDialogPane().lookupButton(releaseBtnType);
        releaseButton.setText("Release IPs");
        StyleUtils.applyDangerButton(releaseButton);
        releaseButton.setDisable(true);
        releaseButton.addEventFilter(javafx.event.ActionEvent.ACTION, e -> {
            if (!canConfirm()) {
                e.consume();
            }
        });

        Button cancelBtn = (Button) getDialogPane().lookupButton(cancelBtnType);
        StyleUtils.applySecondaryButton(cancelBtn);

        setResultConverter(btn -> {
            if (btn == releaseBtnType && canConfirm()) {
                ElasticIpReleaseOperation.Input input = new ElasticIpReleaseOperation.Input();
                input.ips = selectedReleasables();
                input.ptrCheckDelaySeconds = ptrWaitSpinner.getValue();
                input.dryRun = dryRunCheckbox.isSelected();
                return input;
            }
            return null;
        });

        if (preDiscovered != null) {
            applyPreDiscovered(preDiscovered);
        } else {
            kickOffDiscovery();
        }
    }

    private void applyPreDiscovered(List<IpReleaseInfo> ips) {
        int eip = 0, ptrCount = 0, freeCount = 0;
        java.util.Set<String> instanceIds = new java.util.HashSet<>();
        for (IpReleaseInfo ip : ips) {
            eip++;
            if (ip.hasPtrRecord) ptrCount++;
            if (!ip.isAssociated) freeCount++;
            if (ip.instanceId != null && !ip.instanceId.isBlank()) instanceIds.add(ip.instanceId);
        }
        applyDiscovery(new ArrayList<>(ips), null, instanceIds.size(), eip, ptrCount, freeCount);
    }

    private VBox buildContent() {
        VBox root = new VBox(AppTheme.SPACING_LG);
        root.setPadding(new Insets(AppTheme.SPACING_XL));

        root.getChildren().addAll(
                buildHeader(),
                buildStatsCard(),
                buildIpTableCard(),
                buildTimingCard(),
                buildDryRunCard(),
                buildImpactCard(),
                buildConfirmRow()
        );
        return root;
    }

    private VBox buildIpTableCard() {
        tableCard = StyleUtils.createSectionBox("Selected Elastic IPs", FontAwesomeSolid.NETWORK_WIRED);

        tableSubtitle = new Label("Uncheck any row to skip it from this release.");
        tableSubtitle.getStyleClass().add("label-caption");

        ipTable = new TableView<>(tableRows);
        ipTable.setPlaceholder(new Label("No releasable Elastic IPs."));
        ipTable.setPrefHeight(280);
        ipTable.setMinHeight(200);
        ipTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_SUBSEQUENT_COLUMNS);

        TableColumn<ReleaseRow, Boolean> selCol = new TableColumn<>("");
        selCol.setCellValueFactory(cd -> cd.getValue().selected);
        selCol.setCellFactory(CheckBoxTableCell.forTableColumn(selCol));
        selCol.setEditable(true);
        selCol.setMaxWidth(36);
        selCol.setMinWidth(36);
        selCol.setPrefWidth(36);

        TableColumn<ReleaseRow, String> ipCol = new TableColumn<>("Public IP");
        ipCol.setCellValueFactory(new PropertyValueFactory<>("publicIp"));
        ipCol.setPrefWidth(130);

        TableColumn<ReleaseRow, String> allocCol = new TableColumn<>("Allocation");
        allocCol.setCellValueFactory(new PropertyValueFactory<>("allocationId"));
        allocCol.setPrefWidth(150);

        TableColumn<ReleaseRow, String> ptrCol = new TableColumn<>("PTR");
        ptrCol.setCellValueFactory(new PropertyValueFactory<>("ptr"));
        ptrCol.setPrefWidth(140);

        TableColumn<ReleaseRow, String> instCol = new TableColumn<>("Instance");
        instCol.setCellValueFactory(new PropertyValueFactory<>("instance"));
        instCol.setPrefWidth(120);

        ipTable.getColumns().addAll(selCol, ipCol, allocCol, ptrCol, instCol);
        ipTable.setEditable(true);

        tableRows.addListener((javafx.collections.ListChangeListener<ReleaseRow>) c -> updateReleaseButtonState());

        tableCard.getChildren().addAll(tableSubtitle, ipTable);
        tableCard.setVisible(false);
        tableCard.setManaged(false);
        return tableCard;
    }

    private VBox buildDryRunCard() {
        VBox card = new VBox(AppTheme.SPACING_XS);
        card.setPadding(new Insets(AppTheme.SPACING_MD));
        card.getStyleClass().add("section-box");

        dryRunCheckbox = new CheckBox("Dry run — preview the flow without making AWS changes");
        dryRunCheckbox.getStyleClass().add("styled-checkbox");
        dryRunCheckbox.selectedProperty().addListener((obs, o, n) -> updateReleaseButtonState());

        Label helper = new Label("Runs every phase (disassociate, PTR reset, release) as a simulation — logs each step "
                + "and marks targets as if they succeeded, but skips actual AWS calls. Safe to experiment with timing.");
        helper.setWrapText(true);
        helper.getStyleClass().add("label-caption");

        card.getChildren().addAll(dryRunCheckbox, helper);
        return card;
    }

    private HBox buildHeader() {
        HBox header = new HBox(AppTheme.SPACING_MD);
        header.setAlignment(Pos.CENTER_LEFT);

        Region accent = new Region();
        accent.setMinWidth(4);
        accent.setMaxWidth(4);
        accent.setMinHeight(40);
        accent.setStyle("-fx-background-color: " + AppTheme.DANGER + "; -fx-background-radius: 2;");

        FontIcon icon = new FontIcon(FontAwesomeSolid.TRASH_ALT);
        icon.setIconSize(24);
        icon.setIconColor(Color.web(AppTheme.DANGER));

        VBox titleBox = new VBox(2);
        Label title = new Label("Release Elastic IPs");
        title.getStyleClass().add("label-title");
        Label subtitle = new Label("Disassociate, clear PTR, then release allocated Elastic IPs");
        subtitle.getStyleClass().add("label-caption");
        titleBox.getChildren().addAll(title, subtitle);
        HBox.setHgrow(titleBox, Priority.ALWAYS);

        header.getChildren().addAll(accent, icon, titleBox);
        return header;
    }

    private VBox buildStatsCard() {
        VBox section = StyleUtils.createSectionBox("Release Summary", FontAwesomeSolid.LIST_ALT);

        GridPane grid = new GridPane();
        grid.setHgap(AppTheme.SPACING_MD);
        grid.setVgap(AppTheme.SPACING_SM);
        ColumnConstraints c1 = new ColumnConstraints(); c1.setPercentWidth(25); c1.setFillWidth(true);
        ColumnConstraints c2 = new ColumnConstraints(); c2.setPercentWidth(25); c2.setFillWidth(true);
        ColumnConstraints c3 = new ColumnConstraints(); c3.setPercentWidth(25); c3.setFillWidth(true);
        ColumnConstraints c4 = new ColumnConstraints(); c4.setPercentWidth(25); c4.setFillWidth(true);
        grid.getColumnConstraints().addAll(c1, c2, c3, c4);

        instancesValue = new Label(String.valueOf(selected.size()));
        eipsValue = new Label("—");
        ptrValue = new Label("—");
        freeValue = new Label("—");

        grid.add(buildStatTile("Instances", instancesValue, FontAwesomeSolid.SERVER, AppTheme.PRIMARY), 0, 0);
        grid.add(buildStatTile("Elastic IPs", eipsValue, FontAwesomeSolid.NETWORK_WIRED, AppTheme.DANGER), 1, 0);
        grid.add(buildStatTile("With PTR", ptrValue, FontAwesomeSolid.TAG, AppTheme.WARNING), 2, 0);
        grid.add(buildStatTile("Free (skip)", freeValue, FontAwesomeSolid.MINUS_CIRCLE, AppTheme.NEUTRAL_DARK), 3, 0);

        discoverySpinner = new ProgressIndicator();
        discoverySpinner.setPrefSize(14, 14);
        discoveryHint = new Label("Discovering secondary IPs…");
        discoveryHint.getStyleClass().add("label-caption");

        HBox hintRow = new HBox(AppTheme.SPACING_SM, discoverySpinner, discoveryHint);
        hintRow.setAlignment(Pos.CENTER_LEFT);
        hintRow.setPadding(new Insets(AppTheme.SPACING_XS, 0, 0, 0));

        section.getChildren().addAll(grid, hintRow);
        return section;
    }

    private VBox buildStatTile(String labelText, Label value, FontAwesomeSolid iconCode, String color) {
        VBox tile = new VBox(2);
        tile.setAlignment(Pos.CENTER);
        tile.setPadding(new Insets(AppTheme.SPACING_SM));
        tile.getStyleClass().add("card-interactive");

        FontIcon icon = new FontIcon(iconCode);
        icon.setIconSize(14);
        icon.setIconColor(Color.web(color));

        value.getStyleClass().add("label-subtitle");
        Label name = new Label(labelText);
        name.getStyleClass().add("label-helper");

        tile.getChildren().addAll(icon, value, name);
        return tile;
    }

    private VBox buildTimingCard() {
        VBox section = StyleUtils.createSectionBox("Release Timing", FontAwesomeSolid.CLOCK);

        ptrWaitSpinner = new Spinner<>(MIN_PTR_WAIT, MAX_PTR_WAIT, DEFAULT_PTR_WAIT, 5);
        ptrWaitSpinner.setEditable(true);
        ptrWaitSpinner.setPrefWidth(100);

        ptrWaitSlider = new Slider(MIN_PTR_WAIT, MAX_PTR_WAIT, DEFAULT_PTR_WAIT);
        ptrWaitSlider.setBlockIncrement(5);
        ptrWaitSlider.setMajorTickUnit(60);
        ptrWaitSlider.setMinorTickCount(5);
        ptrWaitSlider.setShowTickMarks(true);
        HBox.setHgrow(ptrWaitSlider, Priority.ALWAYS);

        ptrWaitSpinner.valueProperty().addListener((obs, o, n) -> {
            if (n != null && Math.abs(ptrWaitSlider.getValue() - n) > 0.5) {
                ptrWaitSlider.setValue(n);
            }
        });
        ptrWaitSlider.valueProperty().addListener((obs, o, n) -> {
            if (n == null) return;
            int v = (int) Math.round(n.doubleValue());
            if (!ptrWaitSpinner.getValue().equals(v)) {
                ptrWaitSpinner.getValueFactory().setValue(v);
            }
        });

        Label unit = new Label("seconds");
        unit.getStyleClass().add("label-caption");

        HBox ptrRow = new HBox(AppTheme.SPACING_MD, ptrWaitSpinner, unit, ptrWaitSlider);
        ptrRow.setAlignment(Pos.CENTER_LEFT);

        VBox fieldBox = new VBox(4);
        Label fieldLabel = new Label("PTR removal wait");
        fieldLabel.getStyleClass().add("label-field");
        fieldBox.getChildren().addAll(fieldLabel, ptrRow);

        Label helper = new Label("Wait this long after resetting each PTR before releasing the Elastic IP. "
                + "Longer waits give DNS more time to propagate and reduce retry loops.");
        helper.setWrapText(true);
        helper.getStyleClass().add("label-caption");

        section.getChildren().addAll(fieldBox, helper);
        return section;
    }

    private VBox buildImpactCard() {
        VBox card = new VBox(AppTheme.SPACING_XS);
        card.setPadding(new Insets(AppTheme.SPACING_MD));
        card.setStyle(
                "-fx-background-color: " + AppTheme.DANGER_BG + ";"
                        + "-fx-border-color: " + AppTheme.DANGER + ";"
                        + "-fx-border-radius: 8; -fx-background-radius: 8;"
                        + "-fx-border-width: 1;");

        HBox titleRow = new HBox(AppTheme.SPACING_SM);
        titleRow.setAlignment(Pos.CENTER_LEFT);
        FontIcon warnIcon = new FontIcon(FontAwesomeSolid.EXCLAMATION_TRIANGLE);
        warnIcon.setIconSize(14);
        warnIcon.setIconColor(Color.web(AppTheme.DANGER));
        Label titleLbl = new Label("Impact");
        titleLbl.setStyle("-fx-text-fill: " + AppTheme.DANGER + "; -fx-font-weight: 700;");
        titleRow.getChildren().addAll(warnIcon, titleLbl);

        Label l1 = bulletLine("Selected instances lose public connectivity on their Elastic IPs.");
        Label l2 = bulletLine("PTR records are reset but existing SPF/DMARC TXT records are untouched.");
        Label l3 = bulletLine("Released allocations cannot be recovered. Re-allocation will assign new IPs.");

        card.getChildren().addAll(titleRow, l1, l2, l3);
        return card;
    }

    private Label bulletLine(String text) {
        Label l = new Label("•  " + text);
        l.setWrapText(true);
        l.setStyle("-fx-text-fill: " + AppTheme.DANGER + ";");
        return l;
    }

    private HBox buildConfirmRow() {
        confirmCheckbox = new CheckBox("I understand this action cannot be undone");
        confirmCheckbox.getStyleClass().add("styled-checkbox");
        confirmCheckbox.selectedProperty().addListener((obs, o, n) -> updateReleaseButtonState());

        HBox row = new HBox(confirmCheckbox);
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    private boolean canConfirm() {
        return discoveryDone.get()
                && !selectedReleasables().isEmpty()
                && confirmCheckbox != null
                && confirmCheckbox.isSelected();
    }

    private List<IpReleaseInfo> selectedReleasables() {
        List<IpReleaseInfo> out = new ArrayList<>();
        for (ReleaseRow r : tableRows) if (r.selected.get()) out.add(r.info);
        return out;
    }

    private void updateReleaseButtonState() {
        if (releaseButton == null) return;
        int n = discoveryDone.get() ? selectedReleasables().size() : 0;
        boolean dry = dryRunCheckbox != null && dryRunCheckbox.isSelected();
        boolean enabled = canConfirm();
        releaseButton.setDisable(!enabled);
        if (n == 0) {
            releaseButton.setText(dry ? "Simulate" : "Release IPs");
        } else {
            String verb = dry ? "Simulate" : "Release";
            releaseButton.setText(verb + " " + n + " IP" + (n == 1 ? "" : "s"));
        }
    }

    private void kickOffDiscovery() {
        Thread t = new Thread(() -> {
            List<IpReleaseInfo> result = new ArrayList<>();
            String errMsg = null;
            int scanned = selected.size();
            int eipCount = 0;
            int withPtr = 0;
            int freeCount = 0;

            try {
                SecondaryIPRenewalService svc = new SecondaryIPRenewalService(clientFactory);
                List<String> ids = selected.stream().map(Server::getId).toList();
                List<SecondaryIPInfo> ips = svc.discoverSecondaryIPs(ids);
                if (ips != null) {
                    for (SecondaryIPInfo ip : ips) {
                        if (!ip.hasPublicIp || ip.allocationId == null) { freeCount++; continue; }
                        IpReleaseInfo info = new IpReleaseInfo();
                        info.publicIp = ip.publicIp;
                        info.allocationId = ip.allocationId;
                        info.associationId = ip.associationId;
                        info.instanceId = ip.instanceId;
                        info.networkInterfaceId = ip.networkInterfaceId;
                        info.ptrValue = ip.currentRdns;
                        info.isAssociated = ip.associationId != null;
                        info.hasPtrRecord = ip.hasRdns;
                        result.add(info);
                        eipCount++;
                        if (ip.hasRdns) withPtr++;
                    }
                }
            } catch (Exception ex) {
                log.warn("Release dialog discovery failed", ex);
                errMsg = ex.getMessage();
            }

            final List<IpReleaseInfo> finalResult = result;
            final String finalErr = errMsg;
            final int finalEip = eipCount;
            final int finalPtr = withPtr;
            final int finalFree = freeCount;
            Platform.runLater(() -> applyDiscovery(finalResult, finalErr, scanned, finalEip, finalPtr, finalFree));
        }, "eip-release-discovery");
        t.setDaemon(true);
        t.start();
    }

    private void applyDiscovery(List<IpReleaseInfo> result, String errMsg,
                                int instances, int eips, int withPtr, int freeCount) {
        this.releasables = result;
        discoveryDone.set(true);
        discoverySpinner.setVisible(false);
        discoverySpinner.setManaged(false);

        instancesValue.setText(String.valueOf(instances));
        eipsValue.setText(String.valueOf(eips));
        ptrValue.setText(String.valueOf(withPtr));
        freeValue.setText(String.valueOf(freeCount));

        tableRows.clear();
        for (IpReleaseInfo info : result) {
            ReleaseRow row = new ReleaseRow(info, instanceLabel(info.instanceId));
            row.selected.addListener((obs, o, n) -> updateReleaseButtonState());
            tableRows.add(row);
        }
        boolean showTable = !result.isEmpty();
        tableCard.setVisible(showTable);
        tableCard.setManaged(showTable);

        if (errMsg != null) {
            discoveryHint.setText("Discovery failed: " + errMsg);
            discoveryHint.setStyle("-fx-text-fill: " + AppTheme.DANGER + ";");
            confirmCheckbox.setDisable(true);
        } else if (eips == 0) {
            discoveryHint.setText("No releasable Elastic IPs found on the selected instances.");
            discoveryHint.setStyle("-fx-text-fill: " + AppTheme.WARNING + ";");
            confirmCheckbox.setDisable(true);
        } else {
            discoveryHint.setText(eips + " Elastic IP" + (eips == 1 ? "" : "s") + " ready to release"
                    + (withPtr > 0 ? " · " + withPtr + " need PTR reset" : ""));
            discoveryHint.setStyle("-fx-text-fill: " + AppTheme.SUCCESS_DARK + ";");
        }
        updateReleaseButtonState();
    }

    private String instanceLabel(String instanceId) {
        if (instanceId == null) return "—";
        for (Server s : selected) {
            if (instanceId.equals(s.getId())) {
                String name = s.getLabel();
                return (name != null && !name.isBlank()) ? name : instanceId;
            }
        }
        return instanceId;
    }

    public static class ReleaseRow {
        public final IpReleaseInfo info;
        public final SimpleBooleanProperty selected = new SimpleBooleanProperty(true);
        private final SimpleStringProperty publicIp;
        private final SimpleStringProperty allocationId;
        private final SimpleStringProperty ptr;
        private final SimpleStringProperty instance;

        public ReleaseRow(IpReleaseInfo info, String instanceLabel) {
            this.info = info;
            this.publicIp = new SimpleStringProperty(info.publicIp != null ? info.publicIp : "—");
            this.allocationId = new SimpleStringProperty(info.allocationId != null ? info.allocationId : "—");
            this.ptr = new SimpleStringProperty(info.hasPtrRecord
                    ? (info.ptrValue != null && !info.ptrValue.isBlank() ? info.ptrValue : "(has PTR)")
                    : "—");
            this.instance = new SimpleStringProperty(instanceLabel != null ? instanceLabel : "—");
        }

        public javafx.beans.property.BooleanProperty selectedProperty() { return selected; }
        public String getPublicIp() { return publicIp.get(); }
        public String getAllocationId() { return allocationId.get(); }
        public String getPtr() { return ptr.get(); }
        public String getInstance() { return instance.get(); }
    }
}
