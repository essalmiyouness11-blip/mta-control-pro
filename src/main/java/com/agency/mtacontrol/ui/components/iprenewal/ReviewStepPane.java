package com.agency.mtacontrol.ui.components.iprenewal;

import com.agency.mtacontrol.security.VaultService;
import com.agency.mtacontrol.service.cloud.AWSClientFactory;
import com.agency.mtacontrol.service.cloud.SecondaryIPRenewalService;
import com.agency.mtacontrol.service.cloud.SecondaryIPRenewalService.SecondaryIPInfo;
import com.agency.mtacontrol.service.dns.SpfDmarcService;
import com.agency.mtacontrol.service.operation.impl.SecondaryIpRenewalOperation;
import com.agency.mtacontrol.service.operation.view.OperationLaunchSupport;
import com.agency.mtacontrol.ui.components.ToastNotification;
import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

/**
 * Step 5: Review & Execute. Shows a summary of the planned operation
 * (instances, IPs, RDNS/SPF groups, timing) and launches the unified
 * {@link com.agency.mtacontrol.service.operation.view.OperationRunnerView}
 * via {@link OperationLaunchSupport}.
 *
 * <p>This is the bridge between the wizard's config-collection flow and
 * the universal execution surface. No execution logic lives here — the
 * runner and {@link SecondaryIpRenewalOperation} own that entirely.
 */
public class ReviewStepPane {

    private static final Logger log = LoggerFactory.getLogger(ReviewStepPane.class);

    private final IPRenewalModel model;
    private final AWSClientFactory clientFactory;
    private final VaultService vaultService;
    private final SecondaryIPRenewalService renewalService;
    private final SpfDmarcService spfDmarcService;
    private final Runnable closeWizard;

    private final VBox root;
    private final VBox summaryContainer;

    public ReviewStepPane(IPRenewalModel model, AWSClientFactory clientFactory,
                           VaultService vaultService, SecondaryIPRenewalService renewalService,
                           Runnable closeWizard) {
        this.model = model;
        this.clientFactory = clientFactory;
        this.vaultService = vaultService;
        this.renewalService = renewalService;
        this.spfDmarcService = new SpfDmarcService();
        this.closeWizard = closeWizard;
        this.summaryContainer = new VBox(AppTheme.SPACING_MD);
        this.root = buildContent();
    }

    public Node getContent() { return root; }

    /** Call when the review step becomes visible — refreshes the summary. */
    public void updateReview() {
        summaryContainer.getChildren().clear();

        long selectedInstances = model.instancesData().stream()
                .filter(IPRenewalModel.InstanceRowData::isSelected).count();
        long totalIps = model.getSelectedIpCount();

        // Instance summary card
        summaryContainer.getChildren().add(summaryCard(
                "Scope",
                selectedInstances + " instance(s), " + totalIps + " secondary IP(s)",
                FontAwesomeSolid.SERVER, AppTheme.PRIMARY));

        // RDNS summary
        if (model.rdnsEnabledProperty().get() && !model.rdnsGroups().isEmpty()) {
            StringBuilder rdns = new StringBuilder();
            for (IPRenewalModel.RdnsGroupConfig g : model.rdnsGroups()) {
                rdns.append("• ").append(g.name)
                        .append(" — pattern: ").append(g.hostnamePattern)
                        .append(", ").append(g.instanceIds != null ? g.instanceIds.size() : 0).append(" instance(s)")
                        .append("\n");
            }
            summaryContainer.getChildren().add(summaryCard(
                    "RDNS: " + model.rdnsGroups().size() + " group(s)",
                    rdns.toString().trim(),
                    FontAwesomeSolid.GLOBE, AppTheme.SUCCESS));
        } else {
            summaryContainer.getChildren().add(summaryCard(
                    "RDNS", "Disabled — PTR records will not be set",
                    FontAwesomeSolid.GLOBE, AppTheme.NEUTRAL));
        }

        // SPF summary
        if (model.spfEnabledProperty().get() && !model.spfGroups().isEmpty()) {
            StringBuilder spf = new StringBuilder();
            for (IPRenewalModel.SpfGroupConfig g : model.spfGroups()) {
                spf.append("• ").append(g.name)
                        .append(" — subdomain: ").append(g.subdomain)
                        .append(", SPF: ").append(g.spfPolicy)
                        .append(", DMARC: ").append(g.dmarcPolicy)
                        .append("\n");
            }
            summaryContainer.getChildren().add(summaryCard(
                    "SPF/DMARC: " + model.spfGroups().size() + " group(s)",
                    spf.toString().trim(),
                    FontAwesomeSolid.SHIELD_ALT, AppTheme.INFO));
        } else {
            summaryContainer.getChildren().add(summaryCard(
                    "SPF/DMARC", "Disabled",
                    FontAwesomeSolid.SHIELD_ALT, AppTheme.NEUTRAL));
        }

        // Timing summary
        summaryContainer.getChildren().add(summaryCard(
                "Timing",
                "Concurrency: " + model.maxConcurrentProperty().get()
                        + " | Batch delay: " + model.batchDelayProperty().get() + "s"
                        + " | Release wait: " + model.releaseWaitProperty().get() + "s"
                        + " | DNS propagation: " + model.dnsPropagationProperty().get() + "s"
                        + " | Retries: " + model.retryAttemptsProperty().get() + "×" + model.retryDelayProperty().get() + "s",
                FontAwesomeSolid.CLOCK, "#5243AA"));

        // Time estimate
        long estimatedSeconds = estimateTime(totalIps);
        summaryContainer.getChildren().add(summaryCard(
                "Estimated time",
                formatDuration(estimatedSeconds),
                FontAwesomeSolid.HOURGLASS_HALF, AppTheme.WARNING));
    }

    /** Returns toolbar buttons for the execution step. */
    public Node[] getToolbarButtons() {
        Button startBtn = new Button("Start Execution");
        FontIcon playIcon = new FontIcon(FontAwesomeSolid.PLAY);
        playIcon.setIconSize(13);
        playIcon.setIconColor(javafx.scene.paint.Color.WHITE);
        startBtn.setGraphic(playIcon);
        startBtn.getStyleClass().addAll("button");
        startBtn.setStyle("-fx-background-color: " + AppTheme.SUCCESS + "; -fx-text-fill: white;");
        startBtn.setOnAction(e -> launchRunner());

        return new Node[]{ startBtn };
    }

    private void launchRunner() {
        long totalIps = model.getSelectedIpCount();
        if (totalIps == 0) {
            ToastNotification.warning("No instances with IPs selected");
            return;
        }

        try {
            log.info("[ReviewStep] Discovering IPs for {} selected instance(s)...", model.getSelectedInstanceIds().size());

            // Configure service timing from the model
            model.configureServiceTiming(renewalService);
            renewalService.resetControlFlags();

            // Build operation input from the model
            SecondaryIpRenewalOperation.Input input = model.buildOperationInput(
                    renewalService, spfDmarcService, vaultService,
                    (rdnsCfg, domain) -> {
                        // DNS provider factory — uses DnsProviderViewModel's static creation logic
                        DnsProviderViewModel tempVm = new DnsProviderViewModel(vaultService);
                        return tempVm.createDnsProvider(rdnsCfg.dnsProvider, rdnsCfg.dnsAccount, domain);
                    });

            if (input.ips == null || input.ips.isEmpty()) {
                ToastNotification.warning("No secondary IPs found on selected instances");
                return;
            }

            log.info("[ReviewStep] Launching runner with {} IPs, {} RDNS groups, {} SPF groups",
                    input.ips.size(), input.rdnsGroups.size(), input.spfGroups.size());

            SecondaryIpRenewalOperation op = new SecondaryIpRenewalOperation(renewalService);

            // Pass root node so stylesheets get copied; launchAndExecute auto-starts
            javafx.scene.Node ownerNode = root.getScene() != null ? root.getScene().getRoot() : null;
            javafx.stage.Stage runnerStage = OperationLaunchSupport.launchAndExecute(ownerNode, op, input);

            log.info("[ReviewStep] Runner Stage created: {} (showing={})",
                    runnerStage.getTitle(), runnerStage.isShowing());

            closeWizard.run();

        } catch (Exception ex) {
            log.error("[ReviewStep] Failed to launch runner", ex);
            ToastNotification.error("Launch failed: " + ex.getMessage());
        }
    }

    private VBox buildContent() {
        VBox content = new VBox(AppTheme.SPACING_MD);
        content.setFillWidth(true);

        // Warning banner
        HBox warning = new HBox(AppTheme.SPACING_SM);
        warning.setAlignment(Pos.CENTER_LEFT);
        warning.setPadding(new Insets(10, 14, 10, 14));
        warning.setStyle("-fx-background-color: #FFFAE6; -fx-background-radius: 6; -fx-border-color: " + AppTheme.WARNING + "; -fx-border-radius: 6;");
        FontIcon warnIcon = new FontIcon(FontAwesomeSolid.EXCLAMATION_TRIANGLE);
        warnIcon.setIconSize(16);
        Label warnLabel = new Label("This operation will RELEASE existing secondary IPs and allocate NEW ones. "
                + "Make sure you have saved any important IP information.");
        warnLabel.setWrapText(true);
        warning.getChildren().addAll(warnIcon, warnLabel);
        content.getChildren().add(warning);

        // Summary cards (populated by updateReview)
        ScrollPane scroll = new ScrollPane(summaryContainer);
        scroll.setFitToWidth(true);
        VBox.setVgrow(scroll, Priority.ALWAYS);
        content.getChildren().add(scroll);

        return content;
    }

    private long estimateTime(long totalIps) {
        if (totalIps == 0) return 0;
        int concurrent = Math.max(1, model.maxConcurrentProperty().get());
        long batchCount = (totalIps + concurrent - 1) / concurrent;
        long perBatch = model.batchDelayProperty().get() + 3; // ~3s per IP operation
        long releaseWait = model.releaseWaitProperty().get();
        long propagation = model.dnsPropagationProperty().get();
        return batchCount * perBatch + releaseWait + propagation + 10; // 10s overhead
    }

    private static String formatDuration(long seconds) {
        if (seconds < 60) return seconds + "s";
        long mins = seconds / 60;
        long secs = seconds % 60;
        if (mins < 60) return mins + "m " + secs + "s";
        long hours = mins / 60;
        return hours + "h " + (mins % 60) + "m";
    }

    private static VBox summaryCard(String title, String body, FontAwesomeSolid iconType, String color) {
        VBox card = new VBox(4);
        card.setPadding(new Insets(10, 14, 10, 14));
        card.setStyle("-fx-background-color: #F8FAFC; -fx-background-radius: 6; "
                + "-fx-border-color: #E2E8F0; -fx-border-radius: 6;");

        HBox header = new HBox(8);
        header.setAlignment(Pos.CENTER_LEFT);
        FontIcon icon = new FontIcon(iconType);
        icon.setIconSize(14);
        try { icon.setIconColor(javafx.scene.paint.Color.web(color)); } catch (Exception ignored) {}
        Label titleLabel = new Label(title);
        titleLabel.setStyle("-fx-font-weight: 700; -fx-font-size: 12px;");
        header.getChildren().addAll(icon, titleLabel);

        Label bodyLabel = new Label(body);
        bodyLabel.setWrapText(true);
        bodyLabel.getStyleClass().add("label-helper");

        card.getChildren().addAll(header, bodyLabel);
        return card;
    }
}
