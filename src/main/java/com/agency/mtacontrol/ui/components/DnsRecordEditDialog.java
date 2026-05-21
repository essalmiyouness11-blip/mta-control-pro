package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.service.dns.DnsProviderCapability;
import com.agency.mtacontrol.service.dns.DnsRecordValidator;
import com.agency.mtacontrol.service.dns.UnifiedDnsRecord;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Modal sub-dialog for adding or editing a single DNS record.
 * Dynamically shows/hides fields based on the selected record type
 * and the DNS provider's capabilities.
 */
public class DnsRecordEditDialog extends BaseDialog<UnifiedDnsRecord> {

    public enum Mode { CREATE, EDIT }

    private final Mode mode;
    private final String providerName;
    private final String domain;
    private final Set<DnsProviderCapability> capabilities;
    private final UnifiedDnsRecord existingRecord;

    // Form fields
    private ComboBox<UnifiedDnsRecord.RecordType> typeCombo;
    private Label typeHelpLabel;
    private TextField hostnameField;
    private TextField valueField;
    private TextArea valueTxtArea;
    private Spinner<Integer> ttlSpinner;
    private Spinner<Integer> prioritySpinner;
    private Spinner<Integer> weightSpinner;
    private Spinner<Integer> portSpinner;
    private CheckBox proxiedCheckbox;
    private Label validationLabel;
    private Button saveBtn;

    // Dynamic field containers
    private VBox priorityBox, weightBox, portBox, proxiedBox;
    private VBox valueFieldBox, valueTxtBox;

    /**
     * Create a DNS record edit dialog.
     *
     * @param mode           CREATE or EDIT
     * @param providerName   DNS provider name (e.g. "Cloudflare", "DeSec")
     * @param domain         The domain being managed (e.g. "example.com")
     * @param capabilities   Provider capability set for filtering supported types
     * @param existingRecord The record to edit (null for CREATE mode)
     */
    public DnsRecordEditDialog(Mode mode, String providerName, String domain,
                               Set<DnsProviderCapability> capabilities,
                               UnifiedDnsRecord existingRecord) {
        super(mode == Mode.CREATE ? "Add DNS Record" : "Edit DNS Record",
              mode == Mode.CREATE ? FontAwesomeSolid.PLUS_CIRCLE : FontAwesomeSolid.EDIT,
              DialogType.DEFAULT);

        this.mode = mode;
        this.providerName = providerName;
        this.domain = domain;
        this.capabilities = capabilities;
        this.existingRecord = existingRecord;

        setHeaderDescription(domain + " (" + providerName + ")");
        setDialogSizeConstraints(400, 500, 600, 350, 500, 600);

        buildForm();
        configureFooter();

        if (mode == Mode.EDIT && existingRecord != null) {
            populateFromExisting();
        }
    }

    // ==================== Form Construction ====================

    private void buildForm() {
        // Record type
        typeCombo = createStyledComboBox();
        Set<UnifiedDnsRecord.RecordType> supportedTypes = DnsProviderCapability.getSupportedTypes(capabilities);
        typeCombo.setItems(FXCollections.observableArrayList(supportedTypes));
        if (!supportedTypes.isEmpty()) {
            typeCombo.setValue(supportedTypes.iterator().next());
        }
        typeCombo.setOnAction(e -> updateFormForType());

        if (mode == Mode.EDIT) {
            typeCombo.setDisable(true);
        }

        addContent(createFormRow("Record Type", typeCombo));

        // One-liner hint under the type combo: explains in plain English what
        // the user just picked (A = IPv4 address mapping, MX = mail server,
        // etc.) so operators who don't live in DNS don't have to guess.
        typeHelpLabel = new Label();
        typeHelpLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: " + COLOR_TEXT_SUBTLE
                + "; -fx-padding: 0 0 4 152;");
        typeHelpLabel.setWrapText(true);
        addContent(typeHelpLabel);

        // Hostname with domain suffix label
        hostnameField = createStyledTextField("e.g. www, mail, or @ for apex");
        if (mode == Mode.EDIT) {
            hostnameField.setDisable(true);
        }

        Label domainSuffix = new Label("." + domain);
        domainSuffix.setStyle("-fx-font-size: 13px; -fx-text-fill: " + COLOR_TEXT_SUBTLE + ";");
        domainSuffix.setMinWidth(Region.USE_PREF_SIZE);

        HBox hostnameRow = new HBox(8);
        hostnameRow.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(hostnameField, Priority.ALWAYS);
        hostnameRow.getChildren().addAll(hostnameField, domainSuffix);

        addContent(createFormRow("Hostname", hostnameRow));

        // Value field (single-line, for most types)
        valueField = createStyledTextField("Record value");
        valueFieldBox = new VBox(valueField);

        // Value text area (multi-line, for TXT records)
        valueTxtArea = createStyledTextArea("TXT record value", 3);
        valueTxtBox = new VBox(valueTxtArea);
        valueTxtBox.setVisible(false);
        valueTxtBox.setManaged(false);

        // Stack both in a container so we can toggle
        VBox valueContainer = new VBox();
        valueContainer.getChildren().addAll(valueFieldBox, valueTxtBox);

        addContent(createFormRow("Value", valueContainer));

        // TTL spinner
        ttlSpinner = new Spinner<>(1, 86400, 3600);
        ttlSpinner.setEditable(true);
        ttlSpinner.setPrefWidth(120);
        ttlSpinner.getStyleClass().add("font-base");

        Label ttlSuffix = new Label("seconds");
        ttlSuffix.setStyle("-fx-font-size: 13px; -fx-text-fill: " + COLOR_TEXT_SUBTLE + ";");

        HBox ttlRow = new HBox(8);
        ttlRow.setAlignment(Pos.CENTER_LEFT);
        ttlRow.getChildren().addAll(ttlSpinner, ttlSuffix);

        addContent(createFormRow("TTL", ttlRow));

        // Priority spinner (MX, SRV)
        prioritySpinner = new Spinner<>(0, 65535, 10);
        prioritySpinner.setEditable(true);
        prioritySpinner.setPrefWidth(120);
        prioritySpinner.getStyleClass().add("font-base");
        priorityBox = new VBox(createFormRow("Priority", prioritySpinner));
        priorityBox.setVisible(false);
        priorityBox.setManaged(false);
        addContent(priorityBox);

        // Weight spinner (SRV only)
        weightSpinner = new Spinner<>(0, 65535, 0);
        weightSpinner.setEditable(true);
        weightSpinner.setPrefWidth(120);
        weightSpinner.getStyleClass().add("font-base");
        weightBox = new VBox(createFormRow("Weight", weightSpinner));
        weightBox.setVisible(false);
        weightBox.setManaged(false);
        addContent(weightBox);

        // Port spinner (SRV only)
        portSpinner = new Spinner<>(0, 65535, 443);
        portSpinner.setEditable(true);
        portSpinner.setPrefWidth(120);
        portSpinner.getStyleClass().add("font-base");
        portBox = new VBox(createFormRow("Port", portSpinner));
        portBox.setVisible(false);
        portBox.setManaged(false);
        addContent(portBox);

        // Proxied checkbox (Cloudflare only, for A/AAAA/CNAME)
        proxiedCheckbox = createStyledCheckBox("Proxied through Cloudflare");
        proxiedBox = new VBox(proxiedCheckbox);
        proxiedBox.setPadding(new Insets(0, 0, 0, 152)); // Align with form field area
        proxiedBox.setVisible(false);
        proxiedBox.setManaged(false);
        addContent(proxiedBox);

        // Validation error label
        validationLabel = new Label();
        validationLabel.setStyle("-fx-font-size: 12px; -fx-text-fill: " + COLOR_DANGER + ";");
        validationLabel.setWrapText(true);
        validationLabel.setVisible(false);
        validationLabel.setManaged(false);
        addContent(validationLabel);

        // Live validation: re-evaluate as the user types so they see errors
        // immediately instead of waiting for a Save click. Hostname, value
        // and the type-dependent spinners all feed into validate().
        hostnameField.textProperty().addListener((o, ov, nv) -> revalidateLive());
        valueField.textProperty().addListener((o, ov, nv) -> revalidateLive());
        valueTxtArea.textProperty().addListener((o, ov, nv) -> revalidateLive());

        // Set initial form state based on default type selection
        updateFormForType();
    }

    /**
     * Re-runs the validator without surfacing every keystroke as a red error —
     * we only show the validation label once the user has actually typed
     * something and it's wrong. Save stays disabled until the form is valid.
     */
    private void revalidateLive() {
        if (saveBtn == null) return; // not configured yet (early bind)
        UnifiedDnsRecord candidate = buildRecord();
        String error = DnsRecordValidator.validate(candidate);
        String hostText = hostnameField.getText();
        String valueText = typeCombo.getValue() == UnifiedDnsRecord.RecordType.TXT
                ? valueTxtArea.getText() : valueField.getText();
        boolean userHasTyped = (hostText != null && !hostText.isBlank())
                || (valueText != null && !valueText.isBlank());

        saveBtn.setDisable(error != null);
        if (error != null && userHasTyped) {
            validationLabel.setText(error);
            validationLabel.setVisible(true);
            validationLabel.setManaged(true);
        } else {
            validationLabel.setVisible(false);
            validationLabel.setManaged(false);
        }
    }

    // ==================== Footer ====================

    private void configureFooter() {
        Button cancelBtn = new Button("Cancel");
        styleSecondaryButton(cancelBtn);
        cancelBtn.setOnAction(e -> {
            setResult(null);
            close();
        });

        saveBtn = new Button("Save Record");
        stylePrimaryButton(saveBtn);
        saveBtn.setOnAction(e -> handleSave());

        setFooterButtons(cancelBtn, saveBtn);

        // Initial validity check — empty form should leave Save disabled
        // (CREATE mode) but still allow EDIT to save unchanged records.
        revalidateLive();
    }

    // ==================== Dynamic Form Updates ====================

    /**
     * Show/hide fields based on the currently selected record type.
     */
    private void updateFormForType() {
        UnifiedDnsRecord.RecordType selectedType = typeCombo.getValue();
        if (selectedType == null) return;

        // Priority: visible for MX and SRV
        boolean showPriority = selectedType == UnifiedDnsRecord.RecordType.MX
                || selectedType == UnifiedDnsRecord.RecordType.SRV;
        priorityBox.setVisible(showPriority);
        priorityBox.setManaged(showPriority);

        // Weight and Port: visible for SRV only
        boolean showSrv = selectedType == UnifiedDnsRecord.RecordType.SRV;
        weightBox.setVisible(showSrv);
        weightBox.setManaged(showSrv);
        portBox.setVisible(showSrv);
        portBox.setManaged(showSrv);

        // Proxied: visible for Cloudflare AND (A or AAAA or CNAME)
        boolean isCloudflare = "Cloudflare".equalsIgnoreCase(providerName);
        boolean isProxiableType = selectedType == UnifiedDnsRecord.RecordType.A
                || selectedType == UnifiedDnsRecord.RecordType.AAAA
                || selectedType == UnifiedDnsRecord.RecordType.CNAME;
        boolean showProxied = isCloudflare && isProxiableType;
        proxiedBox.setVisible(showProxied);
        proxiedBox.setManaged(showProxied);

        // Toggle between single-line value field and multi-line text area for TXT
        boolean isTxt = selectedType == UnifiedDnsRecord.RecordType.TXT;
        valueFieldBox.setVisible(!isTxt);
        valueFieldBox.setManaged(!isTxt);
        valueTxtBox.setVisible(isTxt);
        valueTxtBox.setManaged(isTxt);

        // Update value field prompt text + type-help one-liner.
        updateValuePrompt(selectedType);
        if (typeHelpLabel != null) {
            typeHelpLabel.setText(switch (selectedType) {
                case A    -> "Maps the hostname to an IPv4 address.";
                case AAAA -> "Maps the hostname to an IPv6 address.";
                case CNAME -> "Aliases this hostname to another DNS name.";
                case TXT  -> "Free-form text — used for SPF, DKIM, DMARC, verification, etc.";
                case MX   -> "Routes mail for the hostname to a mail server (lower priority wins).";
                case NS   -> "Delegates the hostname to a nameserver.";
                case SRV  -> "Locates a service (priority, weight, port + target host).";
                case CAA  -> "Restricts which CAs may issue certs for the hostname.";
                case PTR  -> "Reverse DNS — maps an IP back to a hostname.";
                case SOA  -> "Zone authority record (rarely edited manually).";
            });
        }
        revalidateLive();
    }

    /**
     * Update the prompt text of the value field based on the selected record type.
     */
    private void updateValuePrompt(UnifiedDnsRecord.RecordType type) {
        String prompt = switch (type) {
            case A -> "IPv4 address (e.g. 192.168.1.1)";
            case AAAA -> "IPv6 address (e.g. 2001:db8::1)";
            case TXT -> "TXT record content";
            case MX -> "Mail server hostname (e.g. mail.example.com.)";
            case CNAME -> "Target hostname (e.g. www.example.com.)";
            case NS -> "Nameserver hostname (e.g. ns1.example.com.)";
            case SRV -> "Target hostname (e.g. sipserver.example.com.)";
            case CAA -> "Flags tag value (e.g. 0 issue letsencrypt.org)";
            case PTR -> "Target hostname (e.g. host.example.com.)";
            case SOA -> "SOA record value";
        };
        valueField.setPromptText(prompt);
        valueTxtArea.setPromptText(prompt);
    }

    // ==================== Pre-fill for EDIT mode ====================

    private void populateFromExisting() {
        if (existingRecord.getType() != null) {
            typeCombo.setValue(existingRecord.getType());
        }

        if (existingRecord.getHostname() != null) {
            hostnameField.setText(existingRecord.getHostname());
        }

        // Value
        String primaryValue = existingRecord.getPrimaryValue();
        if (primaryValue != null && !primaryValue.isEmpty()) {
            if (existingRecord.getType() == UnifiedDnsRecord.RecordType.TXT) {
                valueTxtArea.setText(primaryValue);
            } else {
                valueField.setText(primaryValue);
            }
        }

        // TTL
        if (existingRecord.getTtl() > 0) {
            ttlSpinner.getValueFactory().setValue(existingRecord.getTtl());
        }

        // Priority
        if (existingRecord.getPriority() != null) {
            prioritySpinner.getValueFactory().setValue(existingRecord.getPriority());
        }

        // Weight
        if (existingRecord.getWeight() != null) {
            weightSpinner.getValueFactory().setValue(existingRecord.getWeight());
        }

        // Port
        if (existingRecord.getPort() != null) {
            portSpinner.getValueFactory().setValue(existingRecord.getPort());
        }

        // Proxied
        proxiedCheckbox.setSelected(existingRecord.isProxied());

        // Update dynamic field visibility after populating type
        updateFormForType();
    }

    // ==================== Save ====================

    private void handleSave() {
        // Hide any previous validation error
        validationLabel.setVisible(false);
        validationLabel.setManaged(false);

        UnifiedDnsRecord record = buildRecord();

        String error = DnsRecordValidator.validate(record);
        if (error != null) {
            validationLabel.setText(error);
            validationLabel.setVisible(true);
            validationLabel.setManaged(true);
            return;
        }

        setResult(record);
        close();
    }

    /**
     * Collect form values into a UnifiedDnsRecord.
     */
    private UnifiedDnsRecord buildRecord() {
        UnifiedDnsRecord record = new UnifiedDnsRecord();

        record.setProviderName(providerName);
        record.setDomain(domain);
        record.setType(typeCombo.getValue());

        // Hostname
        String hostname = hostnameField.getText() != null ? hostnameField.getText().trim() : "";
        record.setHostname(hostname.isEmpty() ? "@" : hostname);

        // Build FQDN name
        if ("@".equals(record.getHostname())) {
            record.setName(domain);
        } else {
            record.setName(record.getHostname() + "." + domain);
        }

        // Value
        UnifiedDnsRecord.RecordType selectedType = typeCombo.getValue();
        String value;
        if (selectedType == UnifiedDnsRecord.RecordType.TXT) {
            value = valueTxtArea.getText() != null ? valueTxtArea.getText().trim() : "";
        } else {
            value = valueField.getText() != null ? valueField.getText().trim() : "";
        }
        List<String> values = new ArrayList<>();
        if (!value.isEmpty()) {
            values.add(value);
        }
        record.setValues(values);

        // TTL
        record.setTtl(ttlSpinner.getValue());

        // Priority (MX, SRV)
        if (selectedType == UnifiedDnsRecord.RecordType.MX
                || selectedType == UnifiedDnsRecord.RecordType.SRV) {
            record.setPriority(prioritySpinner.getValue());
        }

        // Weight and Port (SRV)
        if (selectedType == UnifiedDnsRecord.RecordType.SRV) {
            record.setWeight(weightSpinner.getValue());
            record.setPort(portSpinner.getValue());
        }

        // Proxied (Cloudflare A/AAAA/CNAME)
        if (proxiedBox.isVisible()) {
            record.setProxied(proxiedCheckbox.isSelected());
        }

        // Preserve ID from existing record in EDIT mode
        if (mode == Mode.EDIT && existingRecord != null) {
            record.setId(existingRecord.getId());
        }

        return record;
    }
}
