package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.model.Credentials;
import com.agency.mtacontrol.model.Vault;
import com.agency.mtacontrol.security.VaultService;
import com.agency.mtacontrol.service.dns.*;
import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Dialog for managing DMARC DNS records.
 * Provides a visual policy builder that generates a valid DMARC TXT record
 * and applies it via the configured DNS provider.
 */
public class DmarcManagerDialog extends BaseDialog<Void> {

    private static final Logger log = LoggerFactory.getLogger(DmarcManagerDialog.class);

    private final VaultService vaultService;
    private DnsRecordService dnsRecordService;

    // Domain configuration
    private ComboBox<String> dnsProviderCombo;
    private ComboBox<String> dnsAccountCombo;
    private ComboBox<String> dnsDomainCombo;

    // DMARC policy fields
    private ComboBox<String> policyCombo;
    private ComboBox<String> subdomainPolicyCombo;
    private ComboBox<String> dkimAlignmentCombo;
    private ComboBox<String> spfAlignmentCombo;
    private Spinner<Integer> percentageSpinner;
    private TextField ruaField;
    private TextField rufField;
    private ComboBox<String> reportFormatCombo;
    private Spinner<Integer> reportIntervalSpinner;
    private ComboBox<String> failureOptionsCombo;

    // Preview
    private TextArea previewArea;

    // Status
    private VBox statusContainer;

    public DmarcManagerDialog(VaultService vaultService) {
        super("DMARC Record Management", FontAwesomeSolid.SHIELD_ALT, DialogType.INFO);

        this.vaultService = vaultService;
        this.dnsRecordService = new DnsRecordService(vaultService, new DnsAuditService());

        setHeaderDescription("Build and apply DMARC policies to protect your domains from email spoofing.");
        setResponsiveSize(0.5, 0.7, 500, 800, 400, 700);

        buildDomainConfigCard();
        buildPolicyBuilderCard();
        buildPreviewCard();
        configureFooter();

        wrapContentInScrollPane();

        // Initial preview
        updatePreview();
    }

    // ==================== Card 1: Domain Configuration ====================

    private void buildDomainConfigCard() {
        dnsProviderCombo = createStyledComboBox();
        dnsProviderCombo.setItems(FXCollections.observableArrayList("Cloudflare", "DeSec", "GoDaddy", "Namecheap"));
        dnsProviderCombo.setPromptText("Select provider");
        dnsProviderCombo.setOnAction(e -> onDnsProviderChanged());

        dnsAccountCombo = createStyledComboBox();
        dnsAccountCombo.setPromptText("Select account");
        dnsAccountCombo.setOnAction(e -> onDnsAccountChanged());

        dnsDomainCombo = createStyledComboBox();
        dnsDomainCombo.setPromptText("Select domain");
        dnsDomainCombo.setOnAction(e -> updatePreview());

        VBox card = createCard("Domain Configuration",
                createFormRow("DNS Provider", dnsProviderCombo),
                createFormRow("DNS Account", dnsAccountCombo),
                createFormRow("Domain", dnsDomainCombo));

        addContent(card);
    }

    // ==================== Card 2: DMARC Policy Builder ====================

    private void buildPolicyBuilderCard() {
        // Policy (p=)
        policyCombo = createStyledComboBox();
        policyCombo.setItems(FXCollections.observableArrayList("none", "quarantine", "reject"));
        policyCombo.setValue("none");
        policyCombo.setOnAction(e -> updatePreview());

        // Subdomain Policy (sp=)
        subdomainPolicyCombo = createStyledComboBox();
        subdomainPolicyCombo.setItems(FXCollections.observableArrayList("none", "quarantine", "reject"));
        subdomainPolicyCombo.setValue("none");
        subdomainPolicyCombo.setOnAction(e -> updatePreview());

        // DKIM Alignment (adkim=)
        dkimAlignmentCombo = createStyledComboBox();
        dkimAlignmentCombo.setItems(FXCollections.observableArrayList("r", "s"));
        dkimAlignmentCombo.setValue("r");
        dkimAlignmentCombo.setOnAction(e -> updatePreview());

        // SPF Alignment (aspf=)
        spfAlignmentCombo = createStyledComboBox();
        spfAlignmentCombo.setItems(FXCollections.observableArrayList("r", "s"));
        spfAlignmentCombo.setValue("r");
        spfAlignmentCombo.setOnAction(e -> updatePreview());

        // Percentage (pct=)
        percentageSpinner = new Spinner<>(0, 100, 100);
        percentageSpinner.setEditable(true);
        percentageSpinner.setPrefWidth(120);
        percentageSpinner.setStyle(String.format("-fx-font-size: %.0fpx;", AppTheme.FONT_MD));
        percentageSpinner.valueProperty().addListener((obs, oldVal, newVal) -> updatePreview());

        Label pctSuffix = new Label("%");
        pctSuffix.setStyle(String.format("-fx-font-size: %.0fpx; -fx-text-fill: %s;",
                AppTheme.FONT_MD, AppTheme.textSecondary()));

        HBox pctRow = new HBox(AppTheme.SPACING_SM);
        pctRow.setAlignment(Pos.CENTER_LEFT);
        pctRow.getChildren().addAll(percentageSpinner, pctSuffix);

        // Aggregate Reports (rua=)
        ruaField = createStyledTextField("mailto:dmarc@example.com");
        ruaField.textProperty().addListener((obs, oldVal, newVal) -> updatePreview());

        // Forensic Reports (ruf=)
        rufField = createStyledTextField("mailto:dmarc-forensic@example.com");
        rufField.textProperty().addListener((obs, oldVal, newVal) -> updatePreview());

        // Report Format (rf=)
        reportFormatCombo = createStyledComboBox();
        reportFormatCombo.setItems(FXCollections.observableArrayList("afrf", "iodef"));
        reportFormatCombo.setValue("afrf");
        reportFormatCombo.setOnAction(e -> updatePreview());

        // Report Interval (ri=)
        reportIntervalSpinner = new Spinner<>(0, 604800, 86400, 3600);
        reportIntervalSpinner.setEditable(true);
        reportIntervalSpinner.setPrefWidth(120);
        reportIntervalSpinner.setStyle(String.format("-fx-font-size: %.0fpx;", AppTheme.FONT_MD));
        reportIntervalSpinner.valueProperty().addListener((obs, oldVal, newVal) -> updatePreview());

        Label riSuffix = new Label("seconds");
        riSuffix.setStyle(String.format("-fx-font-size: %.0fpx; -fx-text-fill: %s;",
                AppTheme.FONT_MD, AppTheme.textSecondary()));

        HBox riRow = new HBox(AppTheme.SPACING_SM);
        riRow.setAlignment(Pos.CENTER_LEFT);
        riRow.getChildren().addAll(reportIntervalSpinner, riSuffix);

        // Failure Options (fo=)
        failureOptionsCombo = createStyledComboBox();
        failureOptionsCombo.setItems(FXCollections.observableArrayList("0", "1", "d", "s"));
        failureOptionsCombo.setValue("1");
        failureOptionsCombo.setOnAction(e -> updatePreview());

        VBox card = createCard("DMARC Policy Builder",
                createFormRow("Policy (p)", policyCombo),
                createFormRow("Subdomain Policy (sp)", subdomainPolicyCombo),
                createFormRow("DKIM Alignment (adkim)", dkimAlignmentCombo),
                createFormRow("SPF Alignment (aspf)", spfAlignmentCombo),
                createFormRow("Percentage (pct)", pctRow),
                createFormRow("Aggregate Reports (rua)", ruaField),
                createFormRow("Forensic Reports (ruf)", rufField),
                createFormRow("Report Format (rf)", reportFormatCombo),
                createFormRow("Report Interval (ri)", riRow),
                createFormRow("Failure Options (fo)", failureOptionsCombo));

        addContent(card);
    }

    // ==================== Card 3: Preview & Apply ====================

    private void buildPreviewCard() {
        previewArea = createStyledTextArea("Generated DMARC record will appear here...", 3);
        previewArea.setEditable(false);
        previewArea.setStyle(String.format(
                "-fx-font-size: %.0fpx; -fx-font-family: monospace; " +
                "-fx-background-color: %s; -fx-border-color: %s; " +
                "-fx-border-radius: %.0f; -fx-background-radius: %.0f;",
                AppTheme.FONT_MD, AppTheme.bgSecondary(), AppTheme.border(),
                AppTheme.RADIUS_MD, AppTheme.RADIUS_MD));

        String domain = dnsDomainCombo.getValue() != null ? dnsDomainCombo.getValue() : "yourdomain.com";
        HBox infoBox = createInfoBox(
                "This will create a TXT record at _dmarc." + domain,
                DialogType.INFO);

        statusContainer = new VBox(AppTheme.SPACING_SM);

        VBox card = createCard("Preview & Apply",
                previewArea,
                infoBox,
                statusContainer);

        addContent(card);
    }

    // ==================== Footer ====================

    private void configureFooter() {
        Button cancelBtn = new Button("Cancel");
        styleSecondaryButton(cancelBtn);
        cancelBtn.setOnAction(e -> {
            setResult(null);
            close();
        });

        Button applyBtn = new Button("Apply DMARC Record");
        stylePrimaryButton(applyBtn);
        applyBtn.setOnAction(e -> applyDmarc());

        setFooterButtons(cancelBtn, applyBtn);
    }

    // ==================== DNS Provider / Account / Domain Loading ====================

    private void onDnsProviderChanged() {
        String provider = dnsProviderCombo.getValue();
        if (provider == null) return;

        dnsAccountCombo.getItems().clear();
        dnsDomainCombo.getItems().clear();

        if (vaultService == null) return;

        Vault vault = vaultService.getCurrentVault();
        if (vault == null || vault.getVisibleCredentials() == null) return;

        for (Credentials cred : vault.getVisibleCredentials()) {
            boolean matches = switch (provider) {
                case "Cloudflare" -> cred instanceof Credentials.CloudflareCredentials;
                case "DeSec" -> cred instanceof Credentials.DesecCredentials;
                case "GoDaddy" -> cred instanceof Credentials.GodaddyCredentials;
                case "Namecheap" -> cred instanceof Credentials.NamecheapCredentials;
                default -> false;
            };

            if (matches && cred.getLabel() != null) {
                dnsAccountCombo.getItems().add(cred.getLabel());
            }
        }
    }

    private void onDnsAccountChanged() {
        String provider = dnsProviderCombo.getValue();
        String accountLabel = dnsAccountCombo.getValue();

        if (provider == null || accountLabel == null) return;

        dnsDomainCombo.getItems().clear();
        log.info("Loading domains for {} account: {}", provider, accountLabel);

        CompletableFuture.runAsync(() -> {
            try {
                List<String> domains = loadDomainsForAccount(provider, accountLabel);
                Platform.runLater(() -> {
                    dnsDomainCombo.getItems().addAll(domains);
                    if (!domains.isEmpty()) {
                        dnsDomainCombo.setValue(domains.get(0));
                        updatePreview();
                    }
                });
            } catch (Exception e) {
                log.error("Error loading domains from {}", provider, e);
                String friendlyMsg = com.agency.mtacontrol.service.ErrorSuggestionEngine.friendly(e);
                Platform.runLater(() -> showStatus("Error loading domains: " + friendlyMsg, false));
            }
        });
    }

    private List<String> loadDomainsForAccount(String provider, String accountLabel) throws Exception {
        List<String> domains = new ArrayList<>();

        if (vaultService == null) return domains;

        Vault vault = vaultService.getCurrentVault();
        if (vault == null || vault.getVisibleCredentials() == null) return domains;

        for (Credentials cred : vault.getVisibleCredentials()) {
            if (!accountLabel.equals(cred.getLabel())) continue;

            switch (provider) {
                case "Cloudflare" -> {
                    if (cred instanceof Credentials.CloudflareCredentials cfCred) {
                        var cf = new CloudflareDnsService(cfCred.getApiToken(), null, null);
                        domains.addAll(cf.listDomains());
                    }
                }
                case "DeSec" -> {
                    if (cred instanceof Credentials.DesecCredentials desecCred) {
                        var desec = new DesecDnsService(desecCred.getApiToken(), null);
                        domains.addAll(desec.listDomains());
                    }
                }
                case "GoDaddy" -> {
                    if (cred instanceof Credentials.GodaddyCredentials gdCred) {
                        var gd = new GodaddyDnsService(gdCred.getApiKey(), gdCred.getApiSecret(), null);
                        domains.addAll(gd.listDomains());
                    }
                }
                case "Namecheap" -> {
                    if (cred instanceof Credentials.NamecheapCredentials ncCred) {
                        var nc = new NamecheapDnsService(ncCred.getApiUser(), ncCred.getApiKey(),
                                ncCred.getUsername(), ncCred.getClientIp(), null);
                        domains.addAll(nc.listDomains());
                    }
                }
            }
            break;
        }

        // Per-user DNS domain ACL — see DnsDomainAcl.
        return com.agency.mtacontrol.security.DnsDomainAcl.filter(domains);
    }

    // ==================== DMARC Record Building ====================

    /**
     * Assembles the DMARC TXT record value from all form fields.
     */
    private String buildDmarcRecord() {
        StringBuilder sb = new StringBuilder("v=DMARC1");

        // Policy (p=) - required
        String policy = policyCombo.getValue();
        if (policy != null) {
            sb.append("; p=").append(policy);
        }

        // Subdomain Policy (sp=)
        String sp = subdomainPolicyCombo.getValue();
        if (sp != null && !sp.equals(policy)) {
            sb.append("; sp=").append(sp);
        }

        // DKIM Alignment (adkim=)
        String adkim = dkimAlignmentCombo.getValue();
        if (adkim != null && !"r".equals(adkim)) {
            sb.append("; adkim=").append(adkim);
        }

        // SPF Alignment (aspf=)
        String aspf = spfAlignmentCombo.getValue();
        if (aspf != null && !"r".equals(aspf)) {
            sb.append("; aspf=").append(aspf);
        }

        // Percentage (pct=)
        int pct = percentageSpinner.getValue();
        if (pct < 100) {
            sb.append("; pct=").append(pct);
        }

        // Aggregate Reports (rua=)
        String rua = ruaField.getText();
        if (rua != null && !rua.trim().isEmpty()) {
            sb.append("; rua=").append(rua.trim());
        }

        // Forensic Reports (ruf=)
        String ruf = rufField.getText();
        if (ruf != null && !ruf.trim().isEmpty()) {
            sb.append("; ruf=").append(ruf.trim());
        }

        // Report Format (rf=)
        String rf = reportFormatCombo.getValue();
        if (rf != null && !"afrf".equals(rf)) {
            sb.append("; rf=").append(rf);
        }

        // Report Interval (ri=)
        int ri = reportIntervalSpinner.getValue();
        if (ri != 86400) {
            sb.append("; ri=").append(ri);
        }

        // Failure Options (fo=)
        String fo = failureOptionsCombo.getValue();
        if (fo != null && !"0".equals(fo)) {
            sb.append("; fo=").append(fo);
        }

        return sb.toString();
    }

    // ==================== Live Preview ====================

    private void updatePreview() {
        String dmarcValue = buildDmarcRecord();
        previewArea.setText(dmarcValue);
    }

    // ==================== Apply DMARC Record ====================

    private void applyDmarc() {
        String provider = dnsProviderCombo.getValue();
        String accountLabel = dnsAccountCombo.getValue();
        String domain = dnsDomainCombo.getValue();

        if (provider == null || provider.isEmpty()) {
            showStatus("Please select a DNS provider.", false);
            return;
        }
        if (accountLabel == null || accountLabel.isEmpty()) {
            showStatus("Please select a DNS account.", false);
            return;
        }
        if (domain == null || domain.isEmpty()) {
            showStatus("Please select a domain.", false);
            return;
        }

        String dmarcValue = buildDmarcRecord();

        // Build the UnifiedDnsRecord
        UnifiedDnsRecord record = new UnifiedDnsRecord();
        record.setType(UnifiedDnsRecord.RecordType.TXT);
        record.setHostname("_dmarc");
        record.setName("_dmarc." + domain);
        record.setDomain(domain);
        record.setProviderName(provider);
        record.setValues(List.of(dmarcValue));
        record.setTtl(3600);

        // Build ProviderInfo for DnsRecordService
        DnsRecordService.ProviderInfo providerInfo = buildProviderInfo(provider, accountLabel, domain);
        if (providerInfo == null) {
            showStatus("Failed to resolve DNS provider credentials.", false);
            return;
        }

        showStatus("Applying DMARC record to _dmarc." + domain + "...", true);

        final String finalDomain = domain;
        final String finalProvider = provider;
        final String finalDmarcValue = dmarcValue;
        dnsRecordService.createRecord(providerInfo, record)
                .thenAccept(result -> Platform.runLater(() -> {
                    if (result.success) {
                        showStatus("DMARC record created successfully for _dmarc." + finalDomain, true);
                        try {
                            com.agency.mtacontrol.security.UserSession.getInstance().audit(
                                    com.agency.mtacontrol.security.UserSession.AuditAction.DMARC_POLICY_SAVE,
                                    "DMARC policy saved: " + finalProvider + " _dmarc." + finalDomain
                                            + " → " + finalDmarcValue);
                        } catch (Throwable ignored) {}
                    } else {
                        String detail = result.errorDetail != null ? ": " + result.errorDetail : "";
                        showStatus("Failed to create DMARC record" + detail, false);
                    }
                }))
                .exceptionally(ex -> {
                    Platform.runLater(() ->
                            showStatus("Error applying DMARC record: " + ex.getMessage(), false));
                    return null;
                });
    }

    /**
     * Build a ProviderInfo from the selected provider, account, and domain.
     */
    private DnsRecordService.ProviderInfo buildProviderInfo(String provider, String accountLabel, String domain) {
        if (vaultService == null) return null;

        Vault vault = vaultService.getCurrentVault();
        if (vault == null || vault.getVisibleCredentials() == null) return null;

        for (Credentials cred : vault.getVisibleCredentials()) {
            if (!accountLabel.equals(cred.getLabel())) continue;

            boolean matches = switch (provider) {
                case "Cloudflare" -> cred instanceof Credentials.CloudflareCredentials;
                case "DeSec" -> cred instanceof Credentials.DesecCredentials;
                case "GoDaddy" -> cred instanceof Credentials.GodaddyCredentials;
                case "Namecheap" -> cred instanceof Credentials.NamecheapCredentials;
                default -> false;
            };

            if (matches) {
                DnsRecordService.ProviderInfo info = new DnsRecordService.ProviderInfo();
                info.providerName = provider;
                info.credentialLabel = accountLabel;
                info.domain = domain;
                info.capabilities = DnsProviderCapability.forProvider(provider);
                return info;
            }
        }

        return null;
    }

    // ==================== Status Display ====================

    private void showStatus(String message, boolean success) {
        statusContainer.getChildren().clear();
        HBox statusBox = createInfoBox(message,
                success ? DialogType.SUCCESS : DialogType.DANGER);
        statusContainer.getChildren().add(statusBox);
    }
}
