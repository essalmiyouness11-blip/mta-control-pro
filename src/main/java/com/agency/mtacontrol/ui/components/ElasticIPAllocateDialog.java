package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.service.cloud.AWSClientFactory;
import com.agency.mtacontrol.service.cloud.ElasticIPService;
import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.stage.Modality;
import javafx.stage.Window;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import java.util.function.Supplier;

/**
 * Thin configuration dialog for allocating new Elastic IP addresses. Collects
 * the count, then hands off to {@link com.agency.mtacontrol.service.operation.impl.ElasticIpAllocateOperation}
 * via the unified {@code OperationRunnerView}. All execution / progress UI
 * lives in the runner — this dialog owns only the input form.
 */
public class ElasticIPAllocateDialog extends Dialog<Void> {

    private static final String COLOR_ACCENT = AppTheme.PRIMARY_LIGHT;

    private final Supplier<AWSClientFactory> clientFactorySupplier;
    private final Runnable onSuccess;

    // UI components — the dialog is now purely a config surface; execution
    // surface lives in OperationRunnerView (via openInRunner → ElasticIpAllocateOperation).
    private VBox configContent;
    private Spinner<Integer> countSpinner;
    private Button allocateBtn;

    public ElasticIPAllocateDialog(Window owner, Supplier<AWSClientFactory> clientFactorySupplier, Runnable onSuccess) {
        this.clientFactorySupplier = clientFactorySupplier;
        this.onSuccess = onSuccess;

        initOwner(owner);
        initModality(Modality.APPLICATION_MODAL);
        setTitle("Allocate Elastic IP");
        setResizable(true);

        buildUI();
    }

    private void buildUI() {
        DialogPane dialogPane = getDialogPane();
        dialogPane.setMinWidth(440);
        dialogPane.setPrefWidth(440);
        dialogPane.getStyleClass().add("bg-surface");

        VBox mainContent = new VBox(0);
        mainContent.getStyleClass().add("bg-surface");

        // Clean header
        HBox header = buildHeader();

        // Config content (the only content — execution moves to the runner)
        configContent = buildConfigContent();

        mainContent.getChildren().addAll(header, configContent);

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

        FontIcon headerIcon = new FontIcon(FontAwesomeSolid.PLUS_CIRCLE);
        headerIcon.setIconSize(22);
        headerIcon.setIconColor(Color.web(AppTheme.PRIMARY));

        VBox headerText = new VBox(3);
        Label titleLabel = new Label("Allocate Elastic IP");
        titleLabel.getStyleClass().add("label-subtitle");
        Label subtitleLabel = new Label("Request new static IP addresses");
        subtitleLabel.getStyleClass().add("label-caption");
        headerText.getChildren().addAll(titleLabel, subtitleLabel);

        header.getChildren().addAll(headerIcon, headerText);
        return header;
    }

    private VBox buildConfigContent() {
        VBox content = new VBox(0);

        // Configuration card
        VBox configCard = new VBox(20);
        configCard.setPadding(new Insets(24));
        configCard.getStyleClass().add("bg-surface");

        // Count selection row
        VBox countSection = new VBox(10);

        Label sectionLabel = new Label("Number of IPs");
        sectionLabel.getStyleClass().add("label-field");

        HBox countRow = new HBox(12);
        countRow.setAlignment(Pos.CENTER_LEFT);

        countSpinner = new Spinner<>(1, 10, 1);
        countSpinner.setEditable(true);
        countSpinner.setPrefWidth(90);
        countSpinner.getStyleClass().add("split-arrows-horizontal");
        countSpinner.getStyleClass().add("styled-input");

        Label hintLabel = new Label("Max 10 per request");
        hintLabel.getStyleClass().add("label-helper");

        countRow.getChildren().addAll(countSpinner, hintLabel);
        countSection.getChildren().addAll(sectionLabel, countRow);

        configCard.getChildren().add(countSection);

        // Info section - minimal
        HBox infoBox = new HBox(12);
        infoBox.setPadding(new Insets(16, 24, 16, 24));
        infoBox.setAlignment(Pos.TOP_LEFT);
        infoBox.getStyleClass().add("alert-box-info");

        FontIcon infoIcon = new FontIcon(FontAwesomeSolid.INFO_CIRCLE);
        infoIcon.setIconSize(14);
        infoIcon.setIconColor(Color.web(COLOR_ACCENT));

        VBox infoContent = new VBox(6);
        Label infoText = new Label(
                "Elastic IPs are static public IPv4 addresses.\n" +
                "Unassociated IPs incur hourly charges.\n" +
                "Default limit: 5 per region."
        );
        infoText.getStyleClass().add("label-helper");
        infoText.setWrapText(true);
        infoContent.getChildren().add(infoText);

        infoBox.getChildren().addAll(infoIcon, infoContent);
        HBox.setHgrow(infoContent, Priority.ALWAYS);

        // Action row
        HBox actionRow = buildActionRow();

        content.getChildren().addAll(configCard, infoBox, actionRow);
        return content;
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

        allocateBtn = new Button("Allocate");
        FontIcon plusIcon = new FontIcon(FontAwesomeSolid.PLUS);
        plusIcon.setIconSize(11);
        plusIcon.setIconColor(Color.WHITE);
        allocateBtn.setGraphic(plusIcon);
        allocateBtn.getStyleClass().addAll("button", "button-primary");
        allocateBtn.setOnAction(e -> openInRunner());

        actionRow.getChildren().addAll(spacer, cancelBtn, allocateBtn);
        return actionRow;
    }

    /**
     * Launches the allocation inside the new
     * {@link com.agency.mtacontrol.service.operation.view.OperationRunnerView}.
     * Closes this dialog so the runner takes over — allocate is a one-shot
     * operation, no reason to keep both windows.
     */
    private void openInRunner() {
        ElasticIPService service = new ElasticIPService(clientFactorySupplier.get());
        com.agency.mtacontrol.service.operation.impl.ElasticIpAllocateOperation op =
                new com.agency.mtacontrol.service.operation.impl.ElasticIpAllocateOperation(service);
        com.agency.mtacontrol.service.operation.impl.ElasticIpAllocateOperation.Input input =
                new com.agency.mtacontrol.service.operation.impl.ElasticIpAllocateOperation.Input();
        input.count = countSpinner.getValue();

        javafx.stage.Stage stage = com.agency.mtacontrol.service.operation.view.OperationLaunchSupport
                .launch(allocateBtn, op, input);
        if (onSuccess != null) {
            stage.setOnHidden(ev -> onSuccess.run());
        }
        close();
    }
}
