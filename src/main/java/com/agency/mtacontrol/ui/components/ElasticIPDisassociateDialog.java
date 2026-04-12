package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.model.IpAllocation;
import com.agency.mtacontrol.service.OperationManager;
import com.agency.mtacontrol.service.OperationManager.Operation;
import com.agency.mtacontrol.service.OperationManager.OperationType;
import com.agency.mtacontrol.service.OperationManager.OperationStatus;
import com.agency.mtacontrol.service.cloud.AWSClientFactory;
import com.agency.mtacontrol.service.cloud.ElasticIPService;
import com.agency.mtacontrol.ui.theme.AppTheme;
import com.agency.mtacontrol.service.cloud.common.OperationResult;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.stage.Modality;
import javafx.stage.Window;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.function.Supplier;

/**
 * Professional dialog for disassociating Elastic IPs from EC2 instances.
 * Clean, minimal design with dark theme and background operation support.
 */
public class ElasticIPDisassociateDialog extends Dialog<Void> {
    private static final Logger log = LoggerFactory.getLogger(ElasticIPDisassociateDialog.class);

    // Theme colors — delegated to AppTheme for consistency
    private static final String COLOR_WARNING = AppTheme.WARNING;
    private static final String COLOR_SUCCESS = AppTheme.SUCCESS;
    private static final String COLOR_DANGER = AppTheme.DANGER;
    private static final String COLOR_BG_DARK = AppTheme.bgPrimary();
    private static final String COLOR_BG_CARD = AppTheme.surface();
    private static final String COLOR_BORDER = AppTheme.border();
    private static final String COLOR_TEXT = AppTheme.textPrimary();
    private static final String COLOR_TEXT_MUTED = AppTheme.textSecondary();
    private static final String COLOR_ACCENT = AppTheme.PRIMARY_LIGHT;

    private final IpAllocation elasticIp;
    private final Supplier<AWSClientFactory> clientFactorySupplier;
    private final Runnable onSuccess;

    // UI components — pure config/confirm surface; execution lives in the runner.
    private VBox confirmContent;
    private Button disassociateBtn;

    public ElasticIPDisassociateDialog(Window owner, IpAllocation elasticIp,
                                       Supplier<AWSClientFactory> clientFactorySupplier, Runnable onSuccess) {
        this.elasticIp = elasticIp;
        this.clientFactorySupplier = clientFactorySupplier;
        this.onSuccess = onSuccess;

        initOwner(owner);
        initModality(Modality.APPLICATION_MODAL);
        setTitle("Disassociate Elastic IP");
        setResizable(false);

        buildUI();
    }

    private void buildUI() {
        DialogPane dialogPane = getDialogPane();
        dialogPane.setPrefWidth(480);
        dialogPane.getStyleClass().add("bg-primary");

        VBox mainContent = new VBox(0);
        mainContent.getStyleClass().add("bg-primary");

        // Clean header
        HBox header = buildHeader();

        // Confirm content (the only content — execution moves to the runner)
        confirmContent = buildConfirmContent();

        mainContent.getChildren().addAll(header, confirmContent);

        dialogPane.setContent(mainContent);
        dialogPane.getButtonTypes().add(ButtonType.CLOSE);

        setOnShowing(event -> {
            Button defaultCloseBtn = (Button) dialogPane.lookupButton(ButtonType.CLOSE);
            if (defaultCloseBtn != null) {
                defaultCloseBtn.setVisible(false);
                defaultCloseBtn.setManaged(false);
            }
        });
    }

    private HBox buildHeader() {
        HBox header = new HBox(14);
        header.setPadding(new Insets(20, 24, 20, 24));
        header.setAlignment(Pos.CENTER_LEFT);
        header.getStyleClass().add("dialog-header");

        FontIcon headerIcon = new FontIcon(FontAwesomeSolid.UNLINK);
        headerIcon.setIconSize(22);
        headerIcon.setIconColor(Color.web(AppTheme.WARNING));

        VBox headerText = new VBox(3);
        Label titleLabel = new Label("Disassociate Elastic IP");
        titleLabel.getStyleClass().add("label-section-header");
        Label subtitleLabel = new Label("Remove IP from instance");
        subtitleLabel.getStyleClass().add("label-caption");
        headerText.getChildren().addAll(titleLabel, subtitleLabel);

        header.getChildren().addAll(headerIcon, headerText);
        return header;
    }

    private VBox buildConfirmContent() {
        VBox content = new VBox(0);

        // Details card
        VBox detailsCard = new VBox(14);
        detailsCard.setPadding(new Insets(20, 24, 20, 24));
        detailsCard.getStyleClass().add("bg-surface");

        // IP row with prominent styling
        HBox ipRow = new HBox(0);
        ipRow.setAlignment(Pos.CENTER_LEFT);

        VBox ipInfo = new VBox(2);
        Label ipLabel = new Label("Elastic IP");
        ipLabel.getStyleClass().addAll("label-helper", "font-bold");
        Label ipValue = new Label(elasticIp.getPublicIp());
        ipValue.getStyleClass().addAll("label-title", "mono");
        ipValue.setStyle("-fx-text-fill: " + COLOR_ACCENT + ";");
        ipInfo.getChildren().addAll(ipLabel, ipValue);

        ipRow.getChildren().add(ipInfo);

        // Separator
        Separator sep = new Separator();
        sep.setStyle("-fx-background-color: " + COLOR_BORDER + ";");
        VBox.setMargin(sep, new Insets(6, 0, 6, 0));

        // Instance info
        String instanceName = elasticIp.getInstanceName() != null ? elasticIp.getInstanceName() : "Unknown";
        String instanceId = elasticIp.getInstanceId() != null ? elasticIp.getInstanceId() : "";

        GridPane detailsGrid = new GridPane();
        detailsGrid.setHgap(16);
        detailsGrid.setVgap(10);

        addDetailRow(detailsGrid, 0, "Instance", instanceName, COLOR_TEXT);
        addDetailRow(detailsGrid, 1, "Instance ID", instanceId.isEmpty() ? "N/A" : instanceId, COLOR_TEXT_MUTED);
        addDetailRow(detailsGrid, 2, "Association ID",
                elasticIp.getAssociationId() != null ? elasticIp.getAssociationId() : "N/A", COLOR_TEXT_MUTED);

        detailsCard.getChildren().addAll(ipRow, sep, detailsGrid);

        // Warning section - minimal
        HBox warningBox = new HBox(12);
        warningBox.setPadding(new Insets(14, 24, 14, 24));
        warningBox.setAlignment(Pos.CENTER_LEFT);
        warningBox.setStyle("-fx-background-color: " + AppTheme.WARNING_BG + "; -fx-border-color: " + COLOR_BORDER + "; -fx-border-width: 1 0 0 0;");

        FontIcon warnIcon = new FontIcon(FontAwesomeSolid.EXCLAMATION_CIRCLE);
        warnIcon.setIconSize(14);
        warnIcon.setIconColor(Color.web(COLOR_WARNING));

        Label warnLabel = new Label("Instance may lose public connectivity after disassociation");
        warnLabel.getStyleClass().add("label-caption");
        warnLabel.getStyleClass().add("text-warning-dark");
        warnLabel.setWrapText(true);
        HBox.setHgrow(warnLabel, Priority.ALWAYS);

        warningBox.getChildren().addAll(warnIcon, warnLabel);

        // Action row
        HBox actionRow = buildActionRow();

        content.getChildren().addAll(detailsCard, warningBox, actionRow);
        return content;
    }

    private void addDetailRow(GridPane grid, int row, String label, String value, String valueColor) {
        Label labelNode = new Label(label);
        labelNode.getStyleClass().add("label-caption");
        labelNode.setMinWidth(100);

        Label valueNode = new Label(value);
        valueNode.getStyleClass().addAll("label-caption", "mono");
        valueNode.setStyle("-fx-text-fill: " + valueColor + ";");

        grid.add(labelNode, 0, row);
        grid.add(valueNode, 1, row);
    }

    private HBox buildActionRow() {
        HBox actionRow = new HBox(10);
        actionRow.setPadding(new Insets(16, 24, 16, 24));
        actionRow.setAlignment(Pos.CENTER_RIGHT);
        actionRow.getStyleClass().add("dialog-footer");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button cancelBtn = new Button("Cancel");
        cancelBtn.getStyleClass().addAll("button", "button-ghost");
        cancelBtn.setOnAction(e -> close());

        disassociateBtn = new Button("Disassociate");
        FontIcon unlinkIcon = new FontIcon(FontAwesomeSolid.UNLINK);
        unlinkIcon.setIconSize(11);
        unlinkIcon.setIconColor(Color.WHITE);
        disassociateBtn.setGraphic(unlinkIcon);
        disassociateBtn.getStyleClass().addAll("button", "button-warning");
        disassociateBtn.setOnAction(e -> openInRunner());

        actionRow.getChildren().addAll(spacer, cancelBtn, disassociateBtn);
        return actionRow;
    }

    /** Launches the disassociate operation inside the new OperationRunnerView. */
    private void openInRunner() {
        ElasticIPService service = new ElasticIPService(clientFactorySupplier.get());
        com.agency.mtacontrol.service.operation.impl.ElasticIpDisassociateOperation op =
                new com.agency.mtacontrol.service.operation.impl.ElasticIpDisassociateOperation(service);
        com.agency.mtacontrol.service.operation.impl.ElasticIpDisassociateOperation.Input input =
                new com.agency.mtacontrol.service.operation.impl.ElasticIpDisassociateOperation.Input();
        input.associationId = elasticIp.getAssociationId();
        input.allocationId = elasticIp.getAllocationId();
        input.publicIp = elasticIp.getPublicIp();
        input.currentInstanceId = elasticIp.getInstanceId();

        javafx.stage.Stage stage = com.agency.mtacontrol.service.operation.view.OperationLaunchSupport
                .launch(disassociateBtn, op, input);
        if (onSuccess != null) {
            stage.setOnHidden(ev -> onSuccess.run());
        }
        close();
    }

}
