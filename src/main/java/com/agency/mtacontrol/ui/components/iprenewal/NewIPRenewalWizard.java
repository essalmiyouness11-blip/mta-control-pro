package com.agency.mtacontrol.ui.components.iprenewal;

import com.agency.mtacontrol.security.VaultService;
import com.agency.mtacontrol.service.cloud.AWSClientFactory;
import com.agency.mtacontrol.service.cloud.SecondaryIPRenewalService;
import com.agency.mtacontrol.ui.components.WizardDialog;
import javafx.application.Platform;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Optional;

/**
 * Rebuilt IP Renewal Wizard using the hybrid MVVM architecture.
 *
 * <p>This is the reduced orchestrator (~250 lines) that replaces the old
 * 5,400-line monolith. It creates the shared {@link IPRenewalModel},
 * instantiates each step pane, and registers them with {@link WizardDialog}.
 *
 * <h2>Architecture</h2>
 * <ul>
 *   <li><b>Model</b>: {@link IPRenewalModel} — observable shared state</li>
 *   <li><b>ViewModels</b>: {@link DnsProviderViewModel}, {@link RdnsGroupViewModel},
 *       {@link SpfGroupViewModel} — own validation + DNS cascade logic</li>
 *   <li><b>Views</b>: {@link ScopeStepPane}, {@link RdnsStepPane}, {@link SpfStepPane},
 *       {@link TimingStepPane}, {@link ReviewStepPane} — pure UI, bind to model/VMs</li>
 * </ul>
 *
 * <p>Execution is delegated to the universal {@code OperationRunnerView}
 * via {@code ReviewStepPane.launchRunner()} — no execution logic here.
 */
public class NewIPRenewalWizard extends WizardDialog {

    private static final Logger log = LoggerFactory.getLogger(NewIPRenewalWizard.class);

    private final IPRenewalModel model;
    private final ScopeStepPane scopeStep;
    private final ReviewStepPane reviewStep;

    public NewIPRenewalWizard(AWSClientFactory clientFactory, VaultService vaultService) {
        super("IP Renewal Wizard");

        // ── Shared model ──
        model = new IPRenewalModel();
        model.loadDefaults(vaultService);

        // Resume prompt — ask before restoring draft if one exists
        boolean hasDraft = model.hasDraft(vaultService);
        if (hasDraft) {
            javafx.scene.control.Alert resumeAlert = new javafx.scene.control.Alert(
                    javafx.scene.control.Alert.AlertType.CONFIRMATION);
            resumeAlert.setTitle("Resume Previous Draft?");
            resumeAlert.setHeaderText("A previous IP Renewal configuration was found");
            resumeAlert.setContentText("Load your saved RDNS/SPF groups? Choose 'No' to start fresh.");
            resumeAlert.getButtonTypes().setAll(
                    new javafx.scene.control.ButtonType("Resume", javafx.scene.control.ButtonBar.ButtonData.YES),
                    new javafx.scene.control.ButtonType("Start Fresh", javafx.scene.control.ButtonBar.ButtonData.NO));
            // Theme the alert
            try {
                String awsCss = getClass().getResource("/css/aws-theme.css") != null
                        ? getClass().getResource("/css/aws-theme.css").toExternalForm() : null;
                if (awsCss != null) resumeAlert.getDialogPane().getStylesheets().add(awsCss);
            } catch (Exception ignored) {}
            var result = resumeAlert.showAndWait();
            if (result.isPresent() && result.get().getButtonData() == javafx.scene.control.ButtonBar.ButtonData.YES) {
                model.restoreRdnsGroupsFromVault(vaultService);
                model.restoreSpfGroupsFromVault(vaultService);
                log.info("Restored wizard draft from vault");
            } else {
                model.clearDraft(vaultService);
                log.info("User chose to start fresh; draft cleared");
            }
        }

        // Start autosave every 10s
        model.startAutosave(vaultService, 10);

        // ── Service ──
        SecondaryIPRenewalService renewalService = new SecondaryIPRenewalService(clientFactory);

        // ── Step panes ──
        scopeStep = new ScopeStepPane(model, vaultService, renewalService);
        RdnsStepPane rdnsStep = new RdnsStepPane(model, vaultService);
        SpfStepPane spfStep = new SpfStepPane(model, vaultService);
        TimingStepPane timingStep = new TimingStepPane(model, vaultService);
        reviewStep = new ReviewStepPane(model, clientFactory, vaultService,
                renewalService, this::closeWithSuccess);

        // ── Register steps ──
        addStep("Select Instances",
                "Choose which EC2 instances to renew secondary IPs for",
                FontAwesomeSolid.SERVER,
                scopeStep.getContent(),
                scopeStep.getValidator());

        addStep("RDNS Configuration",
                "Configure reverse DNS groups and hostname patterns",
                FontAwesomeSolid.GLOBE,
                rdnsStep.getContent(),
                rdnsStep.getValidator());

        addStep("SPF & DMARC",
                "Configure SPF/DMARC email authentication records",
                FontAwesomeSolid.SHIELD_ALT,
                spfStep.getContent(),
                () -> true);

        addStep("Timing & Options",
                "Set concurrency, delays, and retry settings",
                FontAwesomeSolid.CLOCK,
                timingStep.getContent(),
                () -> true);

        addStep("Review & Execute",
                "Review configuration and start the renewal operation",
                FontAwesomeSolid.CHECK_DOUBLE,
                reviewStep.getContent(),
                () -> true);

        // ── Step toolbars (shown/hidden per step) ──
        getSteps().get(0).setOnShow(() -> {
            clearStepToolbar();
            // Auto-load instances on first show
        });
        getSteps().get(1).setOnShow(() -> setStepToolbar(rdnsStep.getToolbarButtons()));
        getSteps().get(2).setOnShow(() -> setStepToolbar(spfStep.getToolbarButtons()));
        getSteps().get(3).setOnShow(this::clearStepToolbar);
        getSteps().get(4).setOnShow(() -> {
            reviewStep.updateReview();
            setStepToolbar(reviewStep.getToolbarButtons());
        });

        // ── Sizing ──
        setHideNextOnLastStep(true);
        getStage().setWidth(1100);
        getStage().setHeight(750);

        // ── Auto-load instances ──
        Platform.runLater(() -> scopeStep.refresh());

        // Stop autosave when the wizard stage closes
        getStage().setOnHiding(e -> model.stopAutosave());

        log.info("NewIPRenewalWizard initialized with {} RDNS groups, {} SPF groups",
                model.rdnsGroups().size(), model.spfGroups().size());
    }

    /**
     * Open the wizard and wait for user to complete or cancel.
     */
    public Optional<Boolean> openWizard() {
        return showAndWait();
    }
}
