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

        // RDNS summary with copyable record names
        if (model.rdnsEnabledProperty().get() && !model.rdnsGroups().isEmpty()) {
            VBox rdnsCard = summaryCardWithRecords(
                    "RDNS: " + model.rdnsGroups().size() + " group(s)",
                    FontAwesomeSolid.GLOBE, AppTheme.SUCCESS);
            for (IPRenewalModel.RdnsGroupConfig g : model.rdnsGroups()) {
                String domain = g.manualDomain ? g.manualDomainValue
                        : (g.createNewDomain && g.newDomainName != null ? g.newDomainName + ".dedyn.io"
                        : (g.dnsDomain != null ? g.dnsDomain : "—"));
                String sampleHost = g.hostnamePattern != null
                        ? g.hostnamePattern.replace("{ip_last}", "XX").replace("{index}", "1") + "." + domain
                        : "—";

                VBox groupBox = new VBox(2);
                groupBox.setPadding(new Insets(4, 0, 4, 12));
                Label nameLabel = new Label("• " + g.name + " — " + (g.instanceIds != null ? g.instanceIds.size() : 0) + " instance(s)");
                nameLabel.getStyleClass().add("label-body");

                HBox recordRow = copyableRow("PTR pattern:", sampleHost);
                HBox domainRow = copyableRow("Domain:", domain);

                groupBox.getChildren().addAll(nameLabel, recordRow, domainRow);
                rdnsCard.getChildren().add(groupBox);
            }
            summaryContainer.getChildren().add(rdnsCard);
        } else {
            summaryContainer.getChildren().add(summaryCard(
                    "RDNS", "Disabled — PTR records will not be set",
                    FontAwesomeSolid.GLOBE, AppTheme.NEUTRAL));
        }

        // SPF/DMARC summary with copyable record names AND actual record values
        if (model.spfEnabledProperty().get() && !model.spfGroups().isEmpty()) {
            VBox spfCard = summaryCardWithRecords(
                    "SPF/DMARC: " + model.spfGroups().size() + " group(s)",
                    FontAwesomeSolid.SHIELD_ALT, AppTheme.INFO);
            for (IPRenewalModel.SpfGroupConfig g : model.spfGroups()) {
                String domain = g.dnsDomain != null ? g.dnsDomain : "—";
                String spfHost = (g.subdomain != null && !g.subdomain.isBlank() ? g.subdomain + "." : "") + domain;
                String dmarcHost = "_dmarc." + (g.subdomain != null && !g.subdomain.isBlank() ? g.subdomain + "." : "") + domain;

                // Collect public IPs from instances in this group (current IPs — new IPs will be allocated)
                List<String> groupIps = g.instanceIds == null ? java.util.List.of()
                        : g.instanceIds.stream()
                                .flatMap(id -> {
                                    var ips = model.ipsByInstance().get(id);
                                    return ips == null ? java.util.stream.Stream.<String>empty()
                                            : ips.stream()
                                                    .filter(ip -> ip.publicIp != null && !ip.publicIp.isBlank())
                                                    .map(ip -> ip.publicIp);
                                })
                                .distinct()
                                .collect(java.util.stream.Collectors.toList());

                // Build actual SPF value: v=spf1 ip4:X ip4:Y ... -all
                StringBuilder spfValue = new StringBuilder("v=spf1");
                if (groupIps.isEmpty()) {
                    spfValue.append(" ip4:<renewed-ips>");
                } else {
                    for (String ip : groupIps) spfValue.append(" ip4:").append(ip);
                }
                spfValue.append(" ").append(g.spfPolicy != null ? g.spfPolicy : "-all");

                // Build actual DMARC value
                StringBuilder dmarcValue = new StringBuilder("v=DMARC1; p=")
                        .append(g.dmarcPolicy != null ? g.dmarcPolicy : "quarantine");
                if (g.dmarcEmail != null && !g.dmarcEmail.isBlank()) {
                    dmarcValue.append("; rua=mailto:").append(g.dmarcEmail)
                              .append("; ruf=mailto:").append(g.dmarcEmail);
                }
                dmarcValue.append("; fo=1");

                VBox groupBox = new VBox(3);
                groupBox.setPadding(new Insets(6, 0, 6, 12));
                Label nameLabel = new Label("• " + g.name + "  ·  "
                        + (g.instanceIds != null ? g.instanceIds.size() : 0) + " instance(s)  ·  "
                        + groupIps.size() + " IP(s)");
                nameLabel.setStyle("-fx-font-weight: 600; -fx-text-fill: " + AppTheme.TEXT_PRIMARY + ";");

                HBox spfHostRow = copyableRow("SPF host:", spfHost);
                HBox spfValueRow = copyableRow("SPF value:", spfValue.toString());
                HBox dmarcHostRow = copyableRow("DMARC host:", dmarcHost);
                HBox dmarcValueRow = copyableRow("DMARC value:", dmarcValue.toString());

                groupBox.getChildren().addAll(nameLabel, spfHostRow, spfValueRow, dmarcHostRow, dmarcValueRow);

                // A records preview if enabled
                if (g.addARecords) {
                    int aCount = g.allIpsForARecords ? groupIps.size() : Math.min(g.aRecordCount, groupIps.size());
                    Label aLabel = new Label("  └ A records: " + aCount + " × " + spfHost
                            + (groupIps.isEmpty() ? "" : "  →  " + String.join(", ", groupIps.subList(0, Math.min(aCount, groupIps.size())))));
                    aLabel.setStyle("-fx-font-size: 10px; -fx-text-fill: " + AppTheme.TEXT_SECONDARY + "; -fx-font-family: monospace;");
                    aLabel.setWrapText(true);
                    groupBox.getChildren().add(aLabel);
                }
                if (g.wipeOldRecords) {
                    Label wipeLabel = new Label("  ⚠ Existing A & TXT records will be WIPED before apply");
                    wipeLabel.setStyle("-fx-font-size: 10px; -fx-text-fill: " + AppTheme.DANGER + "; -fx-font-weight: 600;");
                    groupBox.getChildren().add(wipeLabel);
                }

                spfCard.getChildren().add(groupBox);
            }
            summaryContainer.getChildren().add(spfCard);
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
        Button previewBtn = new Button("Preview Changes");
        FontIcon previewIcon = new FontIcon(FontAwesomeSolid.CLIPBOARD_LIST);
        previewIcon.setIconSize(13);
        previewBtn.setGraphic(previewIcon);
        com.agency.mtacontrol.ui.theme.StyleUtils.applySecondaryButton(previewBtn);
        previewBtn.setTooltip(new javafx.scene.control.Tooltip("See all planned DNS and IP changes before executing"));
        previewBtn.setOnAction(e -> DryRunPreviewDialog.showAndConfirm(model));

        Button startBtn = new Button("Start Execution");
        FontIcon playIcon = new FontIcon(FontAwesomeSolid.PLAY);
        playIcon.setIconSize(13);
        startBtn.setGraphic(playIcon);
        com.agency.mtacontrol.ui.theme.StyleUtils.applySuccessButton(startBtn);
        startBtn.setOnAction(e -> {
            // Pre-flight health check: verify network + config validity
            List<String> issues = runHealthCheck();
            if (!issues.isEmpty()) {
                javafx.scene.control.Alert alert = new javafx.scene.control.Alert(
                        javafx.scene.control.Alert.AlertType.WARNING);
                alert.setTitle("Health Check Failed");
                alert.setHeaderText("Pre-flight checks found " + issues.size() + " issue(s)");
                alert.setContentText("• " + String.join("\n• ", issues));
                alert.showAndWait();
                return;
            }
            // Show dry-run preview first — user must confirm before launching
            if (DryRunPreviewDialog.showAndConfirm(model)) {
                launchRunner();
            }
        });

        return new Node[]{ previewBtn, startBtn };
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

        // Warning banner — themed. Includes an explicit "point of no return"
        // line so the operator understands why mid-execution cancel is unsafe:
        // once Phase 2 (Release) starts, AWS has freed EIPs that cannot be
        // re-acquired. The runner will refuse to cancel destructively until
        // Phase 5 (Propagation) completes.
        HBox warning = com.agency.mtacontrol.ui.theme.StyleUtils.createWarningBox(
                "This operation will RELEASE existing secondary IPs and allocate NEW ones. "
                + "Make sure you have saved any important IP information.\n\n"
                + "⚠ Point of no return: once Phase 2 (Release) starts, cancelling will leave "
                + "AWS in a half-state. The runner will require a typed confirmation to cancel "
                + "after that point.");
        content.getChildren().add(warning);

        // Summary cards (populated by updateReview)
        ScrollPane scroll = new ScrollPane(summaryContainer);
        scroll.setFitToWidth(true);
        VBox.setVgrow(scroll, Priority.ALWAYS);
        content.getChildren().add(scroll);

        return content;
    }

    /**
     * Pre-flight health check — validates config before allowing execution.
     * Returns list of issues (empty if all good).
     */
    private List<String> runHealthCheck() {
        List<String> issues = new java.util.ArrayList<>();

        // IPs selected
        if (model.getSelectedIpCount() == 0) {
            issues.add("No instances with IPs selected");
        }

        // RDNS groups: all enabled groups must be valid + have instances
        if (model.rdnsEnabledProperty().get()) {
            for (IPRenewalModel.RdnsGroupConfig g : model.rdnsGroups()) {
                if (g.instanceIds == null || g.instanceIds.isEmpty()) {
                    issues.add("RDNS group '" + g.name + "' has no instances");
                }
                if (!g.manualDomain && !g.createNewDomain
                        && (g.dnsDomain == null || g.dnsDomain.isBlank())) {
                    issues.add("RDNS group '" + g.name + "' has no DNS domain");
                }
            }
        }

        // SPF groups
        if (model.spfEnabledProperty().get()) {
            for (IPRenewalModel.SpfGroupConfig g : model.spfGroups()) {
                if (g.instanceIds == null || g.instanceIds.isEmpty()) {
                    issues.add("SPF group '" + g.name + "' has no instances");
                }
                if (g.dnsDomain == null || g.dnsDomain.isBlank()) {
                    issues.add("SPF group '" + g.name + "' has no DNS domain");
                }
                if (g.subdomain == null || g.subdomain.isBlank()) {
                    issues.add("SPF group '" + g.name + "' has no subdomain");
                }
            }
        }

        // No pre-flight network probe: the real operation reaches its DNS
        // providers over HTTPS (api.cloudflare.com / desec.io / api.godaddy.com
        // / api.namecheap.com), so probing 8.8.8.8:53 was just noise — many
        // corporate networks block outbound TCP/53 while HTTPS to DNS
        // provider APIs works fine. Any connectivity problem that actually
        // affects the operation will surface as a precise per-group error
        // during execution.
        return issues;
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

    /** Summary card that allows child nodes to be added below the header. */
    private static VBox summaryCardWithRecords(String title, FontAwesomeSolid iconType, String color) {
        VBox card = new VBox(4);
        card.setPadding(new Insets(10, 14, 10, 14));
        card.getStyleClass().add("card");
        card.setStyle("-fx-border-color: " + color + " transparent transparent transparent; -fx-border-width: 3 0 0 0;");

        HBox header = new HBox(8);
        header.setAlignment(Pos.CENTER_LEFT);
        FontIcon icon = new FontIcon(iconType);
        icon.setIconSize(14);
        try { icon.setIconColor(javafx.scene.paint.Color.web(color)); } catch (Exception ignored) {}
        Label titleLabel = new Label(title);
        titleLabel.getStyleClass().add("label-field");
        header.getChildren().addAll(icon, titleLabel);
        card.getChildren().add(header);
        return card;
    }

    /** A row with a label + copyable monospace value + copy button. */
    private static HBox copyableRow(String label, String value) {
        HBox row = new HBox(6);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(1, 0, 1, 8));

        Label lbl = new Label(label);
        lbl.getStyleClass().add("label-caption");
        lbl.setMinWidth(90);

        Label val = new Label(value != null ? value : "—");
        val.getStyleClass().addAll("label-body", "mono");
        val.setStyle("-fx-font-size: 11px;");

        Button copyBtn = new Button();
        FontIcon copyIcon = new FontIcon(FontAwesomeSolid.COPY);
        copyIcon.setIconSize(10);
        copyBtn.setGraphic(copyIcon);
        copyBtn.getStyleClass().addAll("button", "button-ghost");
        copyBtn.setStyle("-fx-padding: 1 4; -fx-min-width: 0;");
        copyBtn.setTooltip(new javafx.scene.control.Tooltip("Copy: " + value));
        copyBtn.setOnAction(e -> {
            if (value != null && !value.isBlank()) {
                javafx.scene.input.ClipboardContent cc = new javafx.scene.input.ClipboardContent();
                cc.putString(value);
                javafx.scene.input.Clipboard.getSystemClipboard().setContent(cc);
                ToastNotification.success("Copied: " + value);
            }
        });

        row.getChildren().addAll(lbl, val, copyBtn);
        return row;
    }

    private static VBox summaryCard(String title, String body, FontAwesomeSolid iconType, String color) {
        VBox card = new VBox(4);
        card.setPadding(new Insets(10, 14, 10, 14));
        card.getStyleClass().add("card");
        // Colored left accent via border
        card.setStyle("-fx-border-color: " + color + " transparent transparent transparent; "
                + "-fx-border-width: 3 0 0 0;");

        HBox header = new HBox(8);
        header.setAlignment(Pos.CENTER_LEFT);
        FontIcon icon = new FontIcon(iconType);
        icon.setIconSize(14);
        try { icon.setIconColor(javafx.scene.paint.Color.web(color)); } catch (Exception ignored) {}
        Label titleLabel = new Label(title);
        titleLabel.getStyleClass().add("label-field");
        header.getChildren().addAll(icon, titleLabel);

        Label bodyLabel = new Label(body);
        bodyLabel.setWrapText(true);
        bodyLabel.getStyleClass().add("label-body");

        card.getChildren().addAll(header, bodyLabel);
        return card;
    }
}
