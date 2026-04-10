package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.service.cloud.AWSClientFactory;
import com.agency.mtacontrol.service.cloud.EC2InstanceService;
import com.agency.mtacontrol.service.cloud.common.OperationResult;
import com.agency.mtacontrol.service.cloud.common.ServerCreationConfig;
import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.application.Platform;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.Spinner;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

/**
 * Multi-batch EC2 provisioning wizard.
 *
 * Unlike the one-shot {@link LaunchEC2InstanceDialog}, this wizard lets the
 * operator queue several different configurations (e.g., 2× m5.large in
 * us-east-1, 5× t3.medium in eu-west-1) and launch them all in sequence,
 * streaming per-batch progress into a {@link BatchProgressGrid}.
 *
 * Steps:
 *   1. Queue  — add/remove/edit batches
 *   2. Review — confirm every batch is valid
 *   3. Launch — live progress grid as each batch is submitted
 */
public class BulkServerProvisioningWizard {

    private final WizardDialog wizard;
    private final Supplier<AWSClientFactory> clientFactorySupplier;
    private final ObservableList<Batch> batches = FXCollections.observableArrayList();
    private final BatchProgressGrid<String> progressGrid = new BatchProgressGrid<>();

    /** A single batch of identical instances to launch. */
    public static class Batch {
        public String namePrefix = "srv";
        public int count = 1;
        public String region = "us-east-1";
        public String instanceType = "t3.medium";
        public String imageId = "";
        public String keyPairName = "";
        public String subnetId = "";
        public String securityGroupId = "";
        public int rootVolumeSizeGb = 30;

        public boolean isValid() {
            return namePrefix != null && !namePrefix.isBlank()
                    && imageId != null && !imageId.isBlank()
                    && instanceType != null && !instanceType.isBlank()
                    && region != null && !region.isBlank()
                    && count >= 1 && count <= 50;
        }

        public String describe() {
            return count + "× " + instanceType + " in " + region
                    + " (prefix: " + namePrefix + ", AMI: " + imageId + ")";
        }
    }

    public BulkServerProvisioningWizard(Supplier<AWSClientFactory> clientFactorySupplier) {
        this.clientFactorySupplier = clientFactorySupplier;
        this.wizard = new WizardDialog("Bulk Server Provisioning");

        wizard.addStep("Queue", "Define the batches of instances to provision",
                FontAwesomeSolid.LIST_UL, buildQueueStep(), this::validateQueue);

        wizard.addStep("Review", "Verify each batch before launching",
                FontAwesomeSolid.CLIPBOARD_CHECK, buildReviewStep());

        wizard.addStep("Launch", "Provisioning in progress — watch per-batch status",
                FontAwesomeSolid.ROCKET, buildLaunchStep());
    }

    public void showAndWait() {
        wizard.showAndWait();
    }

    // ==================== Step 1: Queue ====================

    private Node buildQueueStep() {
        VBox root = new VBox(AppTheme.SPACING_MD);
        root.setPadding(new Insets(AppTheme.SPACING_MD));

        Label hint = new Label("Add one or more batches. Each batch launches N identical instances.");
        hint.getStyleClass().add("label-helper");

        TableView<Batch> table = new TableView<>(batches);
        table.setFixedCellSize(AppTheme.HEIGHT_TABLE_ROW);
        table.setPlaceholder(new Label("No batches yet — click 'Add Batch' to start"));
        VBox.setVgrow(table, Priority.ALWAYS);

        TableColumn<Batch, String> prefixCol = new TableColumn<>("Name prefix");
        prefixCol.setCellValueFactory(cd -> new SimpleStringProperty(cd.getValue().namePrefix));
        prefixCol.setPrefWidth(120);

        TableColumn<Batch, Number> countCol = new TableColumn<>("Count");
        countCol.setCellValueFactory(cd -> new SimpleIntegerProperty(cd.getValue().count));
        countCol.setPrefWidth(60);

        TableColumn<Batch, String> typeCol = new TableColumn<>("Type");
        typeCol.setCellValueFactory(cd -> new SimpleStringProperty(cd.getValue().instanceType));
        typeCol.setPrefWidth(110);

        TableColumn<Batch, String> regionCol = new TableColumn<>("Region");
        regionCol.setCellValueFactory(cd -> new SimpleStringProperty(cd.getValue().region));
        regionCol.setPrefWidth(100);

        TableColumn<Batch, String> amiCol = new TableColumn<>("AMI");
        amiCol.setCellValueFactory(cd -> new SimpleStringProperty(cd.getValue().imageId));
        amiCol.setPrefWidth(160);

        TableColumn<Batch, Batch> actionsCol = new TableColumn<>("");
        actionsCol.setCellValueFactory(cd -> new javafx.beans.property.SimpleObjectProperty<>(cd.getValue()));
        actionsCol.setPrefWidth(120);
        actionsCol.setCellFactory(col -> new TableCell<>() {
            private final Button editBtn = new Button();
            private final Button delBtn = new Button();
            private final HBox box = new HBox(4, editBtn, delBtn);

            {
                editBtn.setGraphic(new org.kordamp.ikonli.javafx.FontIcon(FontAwesomeSolid.PEN));
                editBtn.getStyleClass().addAll("button", "button-ghost");
                editBtn.setOnAction(ev -> {
                    Batch b = getItem();
                    if (b != null && showBatchEditor(b)) table.refresh();
                });
                delBtn.setGraphic(new org.kordamp.ikonli.javafx.FontIcon(FontAwesomeSolid.TRASH));
                delBtn.getStyleClass().addAll("button", "button-ghost");
                delBtn.setOnAction(ev -> {
                    Batch b = getItem();
                    if (b != null) batches.remove(b);
                });
            }

            @Override
            protected void updateItem(Batch item, boolean empty) {
                super.updateItem(item, empty);
                setGraphic(empty || item == null ? null : box);
            }
        });

        table.getColumns().add(prefixCol);
        table.getColumns().add(countCol);
        table.getColumns().add(typeCol);
        table.getColumns().add(regionCol);
        table.getColumns().add(amiCol);
        table.getColumns().add(actionsCol);

        Button addBtn = new Button("Add Batch");
        addBtn.setGraphic(new org.kordamp.ikonli.javafx.FontIcon(FontAwesomeSolid.PLUS));
        addBtn.getStyleClass().addAll("button", "button-primary");
        addBtn.setOnAction(e -> {
            Batch b = new Batch();
            if (showBatchEditor(b)) batches.add(b);
        });

        Label totalLbl = new Label();
        totalLbl.getStyleClass().add("label-helper");
        Runnable updateTotal = () -> {
            int total = batches.stream().mapToInt(b -> b.count).sum();
            totalLbl.setText(batches.size() + " batch(es) — " + total + " instance(s) total");
        };
        batches.addListener((javafx.collections.ListChangeListener<Batch>) c -> updateTotal.run());
        updateTotal.run();

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox toolbar = new HBox(AppTheme.SPACING_SM, addBtn, spacer, totalLbl);
        toolbar.setAlignment(Pos.CENTER_LEFT);

        root.getChildren().addAll(hint, toolbar, table);
        return root;
    }

    private boolean validateQueue() {
        if (batches.isEmpty()) {
            ToastNotification.warning("Add at least one batch before continuing");
            return false;
        }
        for (Batch b : batches) {
            if (!b.isValid()) {
                ToastNotification.warning("Batch '" + b.namePrefix + "' is missing required fields");
                return false;
            }
        }
        return true;
    }

    // Modal editor for a single batch.
    private boolean showBatchEditor(Batch b) {
        javafx.scene.control.Dialog<Boolean> dlg = new javafx.scene.control.Dialog<>();
        dlg.setTitle("Batch Configuration");
        dlg.initOwner(wizard.getStage());
        dlg.initModality(javafx.stage.Modality.APPLICATION_MODAL);

        GridPane grid = new GridPane();
        grid.setHgap(AppTheme.SPACING_SM);
        grid.setVgap(AppTheme.SPACING_SM);
        grid.setPadding(new Insets(AppTheme.SPACING_LG));
        grid.setMinWidth(520);

        TextField prefixField = new TextField(b.namePrefix);
        prefixField.getStyleClass().add("styled-input");
        Spinner<Integer> countSpinner = new Spinner<>(1, 50, b.count);
        countSpinner.setEditable(true);

        ComboBox<String> typeCombo = new ComboBox<>(FXCollections.observableArrayList(
                "t3.micro", "t3.small", "t3.medium", "t3.large",
                "m5.large", "m5.xlarge", "m5.2xlarge",
                "c5.large", "c5.xlarge", "c5.2xlarge"));
        typeCombo.setEditable(true);
        typeCombo.setValue(b.instanceType);
        typeCombo.getStyleClass().add("styled-combo");

        ComboBox<String> regionCombo = new ComboBox<>(FXCollections.observableArrayList(
                "us-east-1", "us-east-2", "us-west-1", "us-west-2",
                "eu-west-1", "eu-west-2", "eu-central-1",
                "ap-southeast-1", "ap-northeast-1"));
        regionCombo.setEditable(true);
        regionCombo.setValue(b.region);
        regionCombo.getStyleClass().add("styled-combo");

        TextField amiField = new TextField(b.imageId);
        amiField.setPromptText("ami-xxxxxxxx");
        amiField.getStyleClass().add("styled-input");

        TextField keyField = new TextField(b.keyPairName);
        keyField.setPromptText("optional");
        keyField.getStyleClass().add("styled-input");

        TextField subnetField = new TextField(b.subnetId);
        subnetField.setPromptText("optional");
        subnetField.getStyleClass().add("styled-input");

        TextField sgField = new TextField(b.securityGroupId);
        sgField.setPromptText("optional");
        sgField.getStyleClass().add("styled-input");

        Spinner<Integer> diskSpinner = new Spinner<>(8, 2048, b.rootVolumeSizeGb);
        diskSpinner.setEditable(true);

        int r = 0;
        grid.add(new Label("Name prefix:"), 0, r); grid.add(prefixField, 1, r++);
        grid.add(new Label("Count:"), 0, r); grid.add(countSpinner, 1, r++);
        grid.add(new Label("Type:"), 0, r); grid.add(typeCombo, 1, r++);
        grid.add(new Label("Region:"), 0, r); grid.add(regionCombo, 1, r++);
        grid.add(new Label("AMI ID:"), 0, r); grid.add(amiField, 1, r++);
        grid.add(new Label("Key Pair:"), 0, r); grid.add(keyField, 1, r++);
        grid.add(new Label("Subnet:"), 0, r); grid.add(subnetField, 1, r++);
        grid.add(new Label("Security Group:"), 0, r); grid.add(sgField, 1, r++);
        grid.add(new Label("Root Disk (GB):"), 0, r); grid.add(diskSpinner, 1, r++);

        dlg.getDialogPane().setContent(grid);
        dlg.getDialogPane().getButtonTypes().addAll(
                javafx.scene.control.ButtonType.CANCEL, javafx.scene.control.ButtonType.OK);
        dlg.getDialogPane().getStyleClass().add("bg-surface");

        try {
            com.agency.mtacontrol.ui.ThemeManager.getInstance()
                    .applyThemeToScene(dlg.getDialogPane().getScene());
        } catch (Exception ignored) {}

        dlg.setResultConverter(btn -> {
            if (btn == javafx.scene.control.ButtonType.OK) {
                b.namePrefix = prefixField.getText().trim();
                b.count = countSpinner.getValue();
                b.instanceType = typeCombo.getValue();
                b.region = regionCombo.getValue();
                b.imageId = amiField.getText().trim();
                b.keyPairName = keyField.getText().trim();
                b.subnetId = subnetField.getText().trim();
                b.securityGroupId = sgField.getText().trim();
                b.rootVolumeSizeGb = diskSpinner.getValue();
                return true;
            }
            return false;
        });

        return dlg.showAndWait().orElse(false);
    }

    // ==================== Step 2: Review ====================

    private Node buildReviewStep() {
        VBox root = new VBox(AppTheme.SPACING_MD);
        root.setPadding(new Insets(AppTheme.SPACING_MD));

        Label title = new Label("Review batches before provisioning");
        title.getStyleClass().add("label-subtitle");

        Label warning = new Label("⚠ This will create real cloud resources and may incur charges. "
                + "Verify each batch carefully before clicking Launch.");
        warning.setWrapText(true);
        warning.setStyle("-fx-text-fill: " + AppTheme.WARNING_DARK + ";");

        VBox list = new VBox(AppTheme.SPACING_SM);

        WizardDialog.WizardStep reviewStep = wizard.getSteps().get(1);
        reviewStep.setOnShow(() -> {
            list.getChildren().clear();
            int total = 0;
            for (int i = 0; i < batches.size(); i++) {
                Batch b = batches.get(i);
                VBox card = new VBox(4);
                card.setPadding(new Insets(AppTheme.SPACING_MD));
                card.getStyleClass().add("card-flat");
                Label header = new Label("Batch " + (i + 1) + ": " + b.namePrefix);
                header.getStyleClass().add("label-section-header");
                Label body = new Label(b.describe());
                body.getStyleClass().add("label-body");
                Label details = new Label(String.format(
                        "Root disk: %d GB • Key pair: %s • Subnet: %s • SG: %s",
                        b.rootVolumeSizeGb,
                        b.keyPairName.isEmpty() ? "(none)" : b.keyPairName,
                        b.subnetId.isEmpty() ? "(default)" : b.subnetId,
                        b.securityGroupId.isEmpty() ? "(default)" : b.securityGroupId));
                details.getStyleClass().add("label-helper");
                card.getChildren().addAll(header, body, details);
                list.getChildren().add(card);
                total += b.count;
            }
            Label totalLabel = new Label("Total instances: " + total);
            totalLabel.getStyleClass().add("label-subtitle");
            list.getChildren().add(totalLabel);
        });

        root.getChildren().addAll(title, warning, list);
        return root;
    }

    // ==================== Step 3: Launch ====================

    private Node buildLaunchStep() {
        VBox root = new VBox(AppTheme.SPACING_MD);
        root.setPadding(new Insets(AppTheme.SPACING_MD));

        Label title = new Label("Provisioning instances");
        title.getStyleClass().add("label-subtitle");

        VBox.setVgrow(progressGrid, Priority.ALWAYS);

        WizardDialog.WizardStep launchStep = wizard.getSteps().get(2);
        launchStep.setOnShow(this::startProvisioning);

        root.getChildren().addAll(title, progressGrid);
        return root;
    }

    private void startProvisioning() {
        List<String> targets = new ArrayList<>();
        for (int i = 0; i < batches.size(); i++) {
            targets.add("Batch " + (i + 1) + ": " + batches.get(i).namePrefix);
        }
        progressGrid.setTargets(targets);

        AtomicInteger index = new AtomicInteger(0);
        CompletableFuture.runAsync(() -> {
            for (int i = 0; i < batches.size(); i++) {
                Batch b = batches.get(i);
                String target = targets.get(i);
                progressGrid.update(target, BatchProgressGrid.Status.RUNNING, 10, "Submitting " + b.count + " instance(s)...");
                try {
                    ServerCreationConfig cfg = new ServerCreationConfig()
                            .withName(b.namePrefix)
                            .withRegion(b.region)
                            .withInstanceType(b.instanceType)
                            .withImageId(b.imageId)
                            .withInstanceCount(b.count)
                            .withRootVolumeSizeGb(b.rootVolumeSizeGb);
                    if (!b.keyPairName.isEmpty()) cfg.withKeyPairName(b.keyPairName);
                    if (!b.subnetId.isEmpty()) cfg.withSubnetId(b.subnetId);
                    if (!b.securityGroupId.isEmpty()) cfg.withSecurityGroupId(b.securityGroupId);

                    AWSClientFactory factory = clientFactorySupplier.get();
                    if (factory == null) {
                        progressGrid.update(target, BatchProgressGrid.Status.FAILED, 0, "No active AWS session");
                        continue;
                    }
                    EC2InstanceService svc = new EC2InstanceService(factory);
                    OperationResult result = svc.launchInstances(cfg);

                    if (result.isSuccess()) {
                        progressGrid.update(target, BatchProgressGrid.Status.SUCCESS, 100, result.getMessage());
                    } else {
                        progressGrid.update(target, BatchProgressGrid.Status.FAILED, 0, result.getMessage());
                    }
                } catch (Exception ex) {
                    progressGrid.update(target, BatchProgressGrid.Status.FAILED, 0, ex.getMessage());
                } finally {
                    index.incrementAndGet();
                }
            }
            Platform.runLater(() -> ToastNotification.info("Bulk provisioning finished"));
        });
    }
}
