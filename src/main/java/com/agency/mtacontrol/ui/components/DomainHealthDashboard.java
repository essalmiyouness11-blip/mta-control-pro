package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.application.Platform;
import javafx.geometry.*;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.agency.mtacontrol.service.ThreadPoolManager;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import com.agency.mtacontrol.service.ThreadPoolManager;

/**
 * Unified domain health dashboard showing SPF, DKIM, DMARC, and PTR status
 * for all configured domains.
 */
public class DomainHealthDashboard extends VBox {

    private static final Logger log = LoggerFactory.getLogger(DomainHealthDashboard.class);
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");

    // Data
    private final List<DomainHealth> domainHealthList = new ArrayList<>();
    private final List<String> dkimSelectors = List.of("mail", "default", "selector1", "selector2", "dkim", "google", "k1");

    // UI components
    private final Label lastCheckedLabel = new Label("Last checked: --:--:--");
    private final Label totalDomainsValue = new Label("0");
    private final Label spfCountValue = new Label("0 / 0");
    private final Label dkimCountValue = new Label("0 / 0");
    private final Label dmarcCountValue = new Label("0 / 0");
    private final VBox domainCardsContainer = new VBox(AppTheme.SPACING_MD);
    private final VBox emptyState = new VBox();
    private final TextField addDomainField = new TextField();
    private final ProgressIndicator scanProgress = new ProgressIndicator();
    private final Label scanProgressLabel = new Label();
    private final Label aggregateSummaryLabel = new Label();

    public DomainHealthDashboard() {
        setSpacing(AppTheme.SPACING_XL);
        setPadding(new Insets(AppTheme.SPACING_XL));
        setStyle("-fx-background-color: " + AppTheme.bgPrimary() + ";");

        scanProgress.setMaxSize(20, 20);
        scanProgress.setVisible(false);

        scanProgressLabel.setStyle(AppTheme.labelStyle(AppTheme.LabelType.CAPTION));
        scanProgressLabel.setVisible(false);

        aggregateSummaryLabel.setStyle(String.format(
                "-fx-font-size: %.0fpx; -fx-font-weight: %s; -fx-text-fill: %s; -fx-padding: 4 12 4 12; -fx-background-color: %s; -fx-background-radius: %.0fpx;",
                AppTheme.FONT_MD, AppTheme.FONT_WEIGHT_MEDIUM, AppTheme.textSecondary(), AppTheme.bgSecondary(), AppTheme.RADIUS_MD));
        aggregateSummaryLabel.setVisible(false);

        getChildren().addAll(
                buildHeader(),
                buildSummaryCards(),
                aggregateSummaryLabel,
                buildAddDomainBar(),
                buildDomainList()
        );
    }

    // ==================== Header ====================

    private HBox buildHeader() {
        FontIcon globeIcon = new FontIcon(FontAwesomeSolid.GLOBE);
        globeIcon.setIconSize(AppTheme.ICON_XL);
        globeIcon.setIconColor(AppTheme.color(AppTheme.PRIMARY));

        Label title = new Label("Domain Health");
        title.setStyle(String.format(
                "-fx-font-size: %.0fpx; -fx-font-weight: %s; -fx-text-fill: %s;",
                AppTheme.FONT_XXXL, AppTheme.FONT_WEIGHT_BOLD, AppTheme.textPrimary()));

        Label subtitle = new Label("Email authentication status for all domains");
        subtitle.setStyle(AppTheme.labelStyle(AppTheme.LabelType.CAPTION));

        VBox titleBox = new VBox(AppTheme.SPACING_XXS, title, subtitle);
        HBox titleRow = new HBox(AppTheme.SPACING_MD, globeIcon, titleBox);
        titleRow.setAlignment(Pos.CENTER_LEFT);

        lastCheckedLabel.setStyle(AppTheme.labelStyle(AppTheme.LabelType.MUTED));

        Button checkAllBtn = new Button("Check All");
        FontIcon refreshIcon = new FontIcon(FontAwesomeSolid.SYNC_ALT);
        refreshIcon.setIconSize(AppTheme.ICON_SM);
        refreshIcon.setIconColor(Color.WHITE);
        checkAllBtn.setGraphic(refreshIcon);
        checkAllBtn.setStyle(AppTheme.buttonStyle(AppTheme.PRIMARY, AppTheme.TEXT_INVERSE));
        checkAllBtn.setOnAction(e -> checkAll());

        VBox rightBox = new VBox(AppTheme.SPACING_XS, checkAllBtn, lastCheckedLabel);
        rightBox.setAlignment(Pos.CENTER_RIGHT);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        HBox header = new HBox(titleRow, spacer, rightBox);
        header.setAlignment(Pos.CENTER_LEFT);
        header.setPadding(new Insets(AppTheme.SPACING_LG, AppTheme.SPACING_XL, AppTheme.SPACING_LG, AppTheme.SPACING_XL));
        header.setStyle(String.format(
                "-fx-background-color: %s; -fx-background-radius: %.0fpx; -fx-border-color: %s; -fx-border-radius: %.0fpx; -fx-effect: %s;",
                AppTheme.surface(), AppTheme.RADIUS_XL, AppTheme.border(), AppTheme.RADIUS_XL, AppTheme.SHADOW_SM));
        return header;
    }

    // ==================== Summary Cards ====================

    private FlowPane buildSummaryCards() {
        FlowPane flow = new FlowPane(AppTheme.SPACING_MD, AppTheme.SPACING_MD);
        flow.setAlignment(Pos.CENTER_LEFT);

        flow.getChildren().addAll(
                buildMetricCard("Total Domains", totalDomainsValue, FontAwesomeSolid.SERVER, AppTheme.PRIMARY),
                buildMetricCard("SPF Configured", spfCountValue, FontAwesomeSolid.SHIELD_ALT, AppTheme.SUCCESS),
                buildMetricCard("DKIM Active", dkimCountValue, FontAwesomeSolid.KEY, AppTheme.ACCENT),
                buildMetricCard("DMARC Enforced", dmarcCountValue, FontAwesomeSolid.LOCK, AppTheme.WARNING_DARK)
        );
        return flow;
    }

    private VBox buildMetricCard(String label, Label valueLabel, FontAwesomeSolid icon, String color) {
        FontIcon fi = new FontIcon(icon);
        fi.setIconSize(AppTheme.ICON_LG);
        fi.setIconColor(AppTheme.color(color));

        Label lbl = new Label(label);
        lbl.setStyle(String.format(
                "-fx-font-size: %.0fpx; -fx-font-weight: %s; -fx-text-fill: %s;",
                AppTheme.FONT_SM, AppTheme.FONT_WEIGHT_MEDIUM, AppTheme.textSecondary()));

        valueLabel.setStyle(String.format(
                "-fx-font-size: %.0fpx; -fx-font-weight: %s; -fx-text-fill: %s;",
                AppTheme.FONT_XXL, AppTheme.FONT_WEIGHT_BOLD, AppTheme.textPrimary()));

        HBox iconRow = new HBox(AppTheme.SPACING_SM, fi, lbl);
        iconRow.setAlignment(Pos.CENTER_LEFT);

        VBox card = new VBox(AppTheme.SPACING_SM, iconRow, valueLabel);
        card.setPadding(new Insets(AppTheme.SPACING_LG));
        card.setMinWidth(180);
        card.setPrefWidth(200);
        card.setStyle(AppTheme.cardStyle());

        card.setOnMouseEntered(e -> card.setStyle(AppTheme.cardHoverStyle()));
        card.setOnMouseExited(e -> card.setStyle(AppTheme.cardStyle()));
        return card;
    }

    // ==================== Add Domain Bar ====================

    private HBox buildAddDomainBar() {
        addDomainField.setPromptText("Enter domain (e.g., example.com)");
        addDomainField.setStyle(AppTheme.inputStyle());
        addDomainField.setPrefWidth(300);
        addDomainField.focusedProperty().addListener((obs, o, n) ->
                addDomainField.setStyle(n ? AppTheme.inputFocusedStyle() : AppTheme.inputStyle()));

        Button addBtn = new Button("Add Domain");
        FontIcon plusIcon = new FontIcon(FontAwesomeSolid.PLUS);
        plusIcon.setIconSize(AppTheme.ICON_SM);
        plusIcon.setIconColor(Color.WHITE);
        addBtn.setGraphic(plusIcon);
        addBtn.setStyle(AppTheme.buttonStyle(AppTheme.SUCCESS, AppTheme.TEXT_INVERSE));
        addBtn.setOnAction(e -> handleAddDomain());

        addDomainField.setOnAction(e -> handleAddDomain());

        HBox bar = new HBox(AppTheme.SPACING_SM, addDomainField, addBtn, scanProgress, scanProgressLabel);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.setPadding(new Insets(AppTheme.SPACING_SM, 0, AppTheme.SPACING_SM, 0));
        return bar;
    }

    private void handleAddDomain() {
        String raw = addDomainField.getText().trim().toLowerCase();
        if (raw.isEmpty() || !raw.contains(".")) return;

        // Remove protocol prefixes if present
        String domain = raw.replaceAll("^https?://", "").replaceAll("/.*$", "");

        boolean alreadyExists = domainHealthList.stream()
                .anyMatch(d -> d.domain.equalsIgnoreCase(domain));
        if (alreadyExists) {
            addDomainField.clear();
            return;
        }

        addDomain(domain);
        addDomainField.clear();
    }

    // ==================== Domain List ====================

    private VBox buildDomainList() {
        // Empty state
        FontIcon emptyIcon = new FontIcon(FontAwesomeSolid.SEARCH);
        emptyIcon.setIconSize(AppTheme.ICON_XXL);
        emptyIcon.setIconColor(AppTheme.color(AppTheme.TEXT_MUTED));

        Label emptyTitle = new Label("No domains configured");
        emptyTitle.setStyle(AppTheme.labelStyle(AppTheme.LabelType.SUBTITLE));

        Label emptyHint = new Label("Add domains above to check their email authentication status");
        emptyHint.setStyle(AppTheme.labelStyle(AppTheme.LabelType.MUTED));

        emptyState.setAlignment(Pos.CENTER);
        emptyState.setSpacing(AppTheme.SPACING_MD);
        emptyState.setPadding(new Insets(AppTheme.SPACING_XXXL));
        emptyState.getChildren().addAll(emptyIcon, emptyTitle, emptyHint);

        domainCardsContainer.setPadding(new Insets(AppTheme.SPACING_XS));

        ScrollPane scrollPane = new ScrollPane(domainCardsContainer);
        scrollPane.setFitToWidth(true);
        scrollPane.setStyle("-fx-background: transparent; -fx-background-color: transparent; -fx-border-color: transparent;");
        VBox.setVgrow(scrollPane, Priority.ALWAYS);

        VBox listContainer = new VBox();
        listContainer.getChildren().addAll(emptyState, scrollPane);
        VBox.setVgrow(listContainer, Priority.ALWAYS);
        return listContainer;
    }

    // ==================== Domain Card Builder ====================

    private VBox buildDomainCard(DomainHealth health) {
        // Domain name and score header
        Label domainLabel = new Label(health.domain);
        domainLabel.setStyle(String.format(
                "-fx-font-size: %.0fpx; -fx-font-weight: %s; -fx-text-fill: %s;",
                AppTheme.FONT_LG, AppTheme.FONT_WEIGHT_BOLD, AppTheme.textPrimary()));

        int score = health.calculateScore();
        String scoreColor = score >= 80 ? AppTheme.SUCCESS : score >= 50 ? AppTheme.WARNING : AppTheme.DANGER;

        Label scoreLabel = new Label("Score: " + score + "%");
        scoreLabel.setStyle(String.format(
                "-fx-font-size: %.0fpx; -fx-font-weight: %s; -fx-text-fill: %s;",
                AppTheme.FONT_BASE, AppTheme.FONT_WEIGHT_BOLD, scoreColor));

        // Score progress bar
        ProgressBar scoreBar = new ProgressBar(score / 100.0);
        scoreBar.setPrefWidth(80);
        scoreBar.setPrefHeight(6);
        scoreBar.setStyle(String.format(
                "-fx-accent: %s; -fx-background-color: %s; -fx-background-radius: 3;",
                scoreColor, AppTheme.BG_TERTIARY));

        HBox scoreBox = new HBox(AppTheme.SPACING_SM, scoreLabel, scoreBar);
        scoreBox.setAlignment(Pos.CENTER_RIGHT);

        Region headerSpacer = new Region();
        HBox.setHgrow(headerSpacer, Priority.ALWAYS);

        HBox headerRow = new HBox(domainLabel, headerSpacer, scoreBox);
        headerRow.setAlignment(Pos.CENTER_LEFT);

        // Separator
        Separator sep = new Separator();
        sep.setStyle("-fx-background-color: " + AppTheme.BORDER_LIGHT + ";");

        // Auth status rows
        VBox authRows = new VBox(AppTheme.SPACING_SM);
        authRows.getChildren().addAll(
                buildAuthRow("SPF", health.spfFound, buildSpfDetail(health), buildSpfExtra(health)),
                buildAuthRow("DKIM", health.dkimFound, buildDkimDetail(health), buildDkimExtra(health)),
                buildAuthRow("DMARC", health.dmarcFound, buildDmarcDetail(health), buildDmarcExtra(health)),
                buildAuthRow("MX", health.mxFound, buildMxDetail(health), buildMxExtra(health)),
                buildAuthRow("PTR", health.totalIps > 0 && health.ipsWithPtr > 0,
                        buildPtrDetail(health), buildPtrExtra(health))
        );

        // Action buttons
        Button checkBtn = new Button("Check DNS");
        FontIcon checkIcon = new FontIcon(FontAwesomeSolid.SEARCH);
        checkIcon.setIconSize(AppTheme.ICON_SM);
        checkIcon.setIconColor(AppTheme.color(AppTheme.PRIMARY));
        checkBtn.setGraphic(checkIcon);
        checkBtn.setStyle(AppTheme.buttonOutlineStyle(AppTheme.PRIMARY, AppTheme.PRIMARY));
        checkBtn.setOnAction(e -> checkDomain(health.domain));

        Button viewBtn = new Button("View Records");
        FontIcon viewIcon = new FontIcon(FontAwesomeSolid.LIST);
        viewIcon.setIconSize(AppTheme.ICON_SM);
        viewIcon.setIconColor(AppTheme.color(AppTheme.NEUTRAL_DARK));
        viewBtn.setGraphic(viewIcon);
        viewBtn.setStyle(AppTheme.buttonOutlineStyle(AppTheme.BORDER_MEDIUM, AppTheme.textPrimary()));
        viewBtn.setOnAction(e -> showRecordsDialog(health));

        Button removeBtn = new Button("Remove");
        FontIcon removeIcon = new FontIcon(FontAwesomeSolid.TRASH);
        removeIcon.setIconSize(AppTheme.ICON_SM);
        removeIcon.setIconColor(AppTheme.color(AppTheme.DANGER));
        removeBtn.setGraphic(removeIcon);
        removeBtn.setStyle(AppTheme.buttonOutlineStyle(AppTheme.DANGER, AppTheme.DANGER));
        removeBtn.setOnAction(e -> removeDomain(health.domain));

        HBox actionBar = new HBox(AppTheme.SPACING_SM, checkBtn, viewBtn, removeBtn);
        actionBar.setAlignment(Pos.CENTER_LEFT);
        actionBar.setPadding(new Insets(AppTheme.SPACING_SM, 0, 0, 0));

        // Card container
        VBox card = new VBox(AppTheme.SPACING_SM, headerRow, sep, authRows, actionBar);
        card.setPadding(new Insets(AppTheme.SPACING_LG, AppTheme.SPACING_XL, AppTheme.SPACING_LG, AppTheme.SPACING_XL));
        card.setStyle(AppTheme.cardStyle());

        card.setOnMouseEntered(e -> card.setStyle(AppTheme.cardHoverStyle()));
        card.setOnMouseExited(e -> card.setStyle(AppTheme.cardStyle()));

        return card;
    }

    private HBox buildAuthRow(String protocol, boolean found, String detail, String extra) {
        // Status icon
        FontIcon statusIcon;
        if (found) {
            statusIcon = new FontIcon(FontAwesomeSolid.CHECK_CIRCLE);
            statusIcon.setIconColor(AppTheme.color(AppTheme.SUCCESS));
        } else if (detail != null && !detail.isEmpty()) {
            statusIcon = new FontIcon(FontAwesomeSolid.EXCLAMATION_TRIANGLE);
            statusIcon.setIconColor(AppTheme.color(AppTheme.WARNING));
        } else {
            statusIcon = new FontIcon(FontAwesomeSolid.TIMES_CIRCLE);
            statusIcon.setIconColor(AppTheme.color(AppTheme.DANGER));
        }
        statusIcon.setIconSize(AppTheme.ICON_BASE);

        // Protocol label
        Label protocolLabel = new Label(protocol);
        protocolLabel.setMinWidth(55);
        protocolLabel.setStyle(String.format(
                "-fx-font-size: %.0fpx; -fx-font-weight: %s; -fx-text-fill: %s;",
                AppTheme.FONT_MD, AppTheme.FONT_WEIGHT_SEMIBOLD, AppTheme.textPrimary()));

        // Detail
        Label detailLabel = new Label(detail != null ? detail : "Not found");
        detailLabel.setStyle(String.format(
                "-fx-font-size: %.0fpx; -fx-text-fill: %s;",
                AppTheme.FONT_MD, found ? AppTheme.textPrimary() : AppTheme.textSecondary()));
        detailLabel.setMinWidth(200);

        // Extra info
        Label extraLabel = new Label(extra != null ? extra : "");
        extraLabel.setStyle(AppTheme.labelStyle(AppTheme.LabelType.CAPTION));

        HBox row = new HBox(AppTheme.SPACING_MD, statusIcon, protocolLabel, detailLabel, extraLabel);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(AppTheme.SPACING_XS, 0, AppTheme.SPACING_XS, 0));
        return row;
    }

    // ==================== Detail Builders ====================

    private String buildSpfDetail(DomainHealth h) {
        if (!h.spfFound) return "Not configured";
        String qualifier = "Unknown";
        if (h.spfPolicy != null) {
            switch (h.spfPolicy) {
                case "-all" -> qualifier = "-all (HardFail)";
                case "~all" -> qualifier = "~all (SoftFail)";
                case "?all" -> qualifier = "?all (Neutral)";
                case "+all" -> qualifier = "+all (Pass)";
                default -> qualifier = h.spfPolicy;
            }
        }
        return qualifier;
    }

    private String buildSpfExtra(DomainHealth h) {
        if (!h.spfFound) return "";
        return h.spfIpCount > 0 ? h.spfIpCount + " IPs covered" : "";
    }

    private String buildDkimDetail(DomainHealth h) {
        if (!h.dkimFound) return "Not found";
        return "selector: " + (h.dkimSelector != null ? h.dkimSelector : "unknown");
    }

    private String buildDkimExtra(DomainHealth h) {
        if (!h.dkimFound) return "";
        return h.dkimKeyBits > 0 ? "Key: " + h.dkimKeyBits + "-bit" : "";
    }

    private String buildDmarcDetail(DomainHealth h) {
        if (!h.dmarcFound) return "Not configured";
        return "p=" + (h.dmarcPolicy != null ? h.dmarcPolicy : "none");
    }

    private String buildDmarcExtra(DomainHealth h) {
        if (!h.dmarcFound) return "";
        if (h.dmarcReportEmail != null && !h.dmarcReportEmail.isEmpty()) {
            return "Reports: " + h.dmarcReportEmail;
        }
        return "No reports configured";
    }

    private String buildMxDetail(DomainHealth h) {
        if (!h.mxFound) return "No MX record found";
        return h.mxRecord != null ? h.mxRecord : "Found";
    }

    private String buildMxExtra(DomainHealth h) {
        if (!h.mxFound) return "Mail delivery may fail";
        return "";
    }

    private String buildPtrDetail(DomainHealth h) {
        if (h.totalIps == 0) return "No IPs to check";
        return h.ipsWithPtr + "/" + h.totalIps + " IPs configured";
    }

    private String buildPtrExtra(DomainHealth h) {
        int missing = h.totalIps - h.ipsWithPtr;
        if (missing > 0) return missing + " missing";
        if (h.totalIps > 0) return "All configured";
        return "";
    }

    // ==================== DNS Checking ====================

    private String queryDnsTxt(String hostname) {
        try {
            java.util.Hashtable<String, String> env = new java.util.Hashtable<>();
            env.put("java.naming.factory.initial", "com.sun.jndi.dns.DnsContextFactory");
            env.put("java.naming.provider.url", "dns://8.8.8.8");
            env.put("com.sun.jndi.dns.timeout.initial", "5000");
            env.put("com.sun.jndi.dns.timeout.retries", "2");
            javax.naming.directory.DirContext ctx = new javax.naming.directory.InitialDirContext(env);
            javax.naming.directory.Attributes attrs = ctx.getAttributes(hostname, new String[]{"TXT"});
            javax.naming.directory.Attribute txtAttr = attrs.get("TXT");
            ctx.close();
            if (txtAttr != null && txtAttr.size() > 0) {
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < txtAttr.size(); i++) {
                    if (i > 0) sb.append(" ");
                    sb.append(txtAttr.get(i).toString().replace("\"", ""));
                }
                return sb.toString();
            }
        } catch (Exception e) {
            log.debug("DNS TXT lookup failed for {}: {}", hostname, e.getMessage());
        }
        return null;
    }

    private void checkSpf(DomainHealth health) {
        String txt = queryDnsTxt(health.domain);
        if (txt == null) {
            health.spfFound = false;
            return;
        }
        // Find SPF record — may be among multiple TXT records
        String spfRecord = null;
        if (txt.contains("v=spf1")) {
            int idx = txt.indexOf("v=spf1");
            spfRecord = txt.substring(idx);
            // If there are multiple records concatenated, try to isolate the SPF one
            int nextV = spfRecord.indexOf("v=", 2);
            if (nextV > 0) {
                spfRecord = spfRecord.substring(0, nextV).trim();
            }
        }

        if (spfRecord != null) {
            health.spfFound = true;
            health.spfRecord = spfRecord;

            // Extract policy
            if (spfRecord.contains("-all")) health.spfPolicy = "-all";
            else if (spfRecord.contains("~all")) health.spfPolicy = "~all";
            else if (spfRecord.contains("?all")) health.spfPolicy = "?all";
            else if (spfRecord.contains("+all")) health.spfPolicy = "+all";

            // Count IPs (ip4: and ip6: mechanisms)
            int ipCount = 0;
            String[] tokens = spfRecord.split("\\s+");
            for (String token : tokens) {
                if (token.startsWith("ip4:") || token.startsWith("ip6:") ||
                        token.startsWith("+ip4:") || token.startsWith("+ip6:")) {
                    // Check for CIDR ranges
                    if (token.contains("/")) {
                        try {
                            int prefix = Integer.parseInt(token.substring(token.indexOf('/') + 1));
                            if (token.contains("ip4:")) {
                                ipCount += (int) Math.pow(2, 32 - prefix);
                            } else {
                                ipCount += 1; // IPv6 ranges counted as 1
                            }
                        } catch (NumberFormatException e) {
                            ipCount++;
                        }
                    } else {
                        ipCount++;
                    }
                }
            }
            health.spfIpCount = ipCount;
        } else {
            health.spfFound = false;
        }
    }

    private void checkDkim(DomainHealth health) {
        health.dkimFound = false;
        for (String selector : dkimSelectors) {
            String hostname = selector + "._domainkey." + health.domain;
            String txt = queryDnsTxt(hostname);
            if (txt != null && txt.contains("v=DKIM1")) {
                health.dkimFound = true;
                health.dkimSelector = selector;

                // Estimate key size from public key length
                if (txt.contains("p=")) {
                    String keyPart = txt.substring(txt.indexOf("p=") + 2);
                    // Remove trailing tags
                    int semiIdx = keyPart.indexOf(';');
                    if (semiIdx > 0) keyPart = keyPart.substring(0, semiIdx);
                    keyPart = keyPart.trim();

                    int keyLen = keyPart.length();
                    if (keyLen > 350) health.dkimKeyBits = 2048;
                    else if (keyLen > 170) health.dkimKeyBits = 1024;
                    else if (keyLen > 80) health.dkimKeyBits = 512;
                    else health.dkimKeyBits = 0;
                }
                break;
            }
        }
    }

    private void checkDmarc(DomainHealth health) {
        String txt = queryDnsTxt("_dmarc." + health.domain);
        if (txt != null && txt.contains("v=DMARC1")) {
            health.dmarcFound = true;

            // Extract policy
            java.util.regex.Matcher pm = java.util.regex.Pattern.compile("p=([^;\\s]+)").matcher(txt);
            if (pm.find()) {
                health.dmarcPolicy = pm.group(1).trim();
            }

            // Extract report email
            java.util.regex.Matcher rm = java.util.regex.Pattern.compile("rua=mailto:([^;\\s,]+)").matcher(txt);
            if (rm.find()) {
                health.dmarcReportEmail = rm.group(1).trim();
            }
        } else {
            health.dmarcFound = false;
        }
    }

    private String queryMxRecord(String domain) {
        try {
            java.util.Hashtable<String, String> env = new java.util.Hashtable<>();
            env.put("java.naming.factory.initial", "com.sun.jndi.dns.DnsContextFactory");
            env.put("java.naming.provider.url", "dns://8.8.8.8");
            env.put("com.sun.jndi.dns.timeout.initial", "3000");
            env.put("com.sun.jndi.dns.timeout.retries", "1");
            javax.naming.directory.DirContext ctx = new javax.naming.directory.InitialDirContext(env);
            javax.naming.directory.Attributes attrs = ctx.getAttributes(domain, new String[]{"MX"});
            javax.naming.directory.Attribute mxAttr = attrs.get("MX");
            ctx.close();
            if (mxAttr != null && mxAttr.size() > 0) {
                return mxAttr.get(0).toString();
            }
        } catch (Exception e) {
            log.debug("DNS MX lookup failed for {}: {}", domain, e.getMessage());
        }
        return null;
    }

    private void checkMx(DomainHealth health) {
        String mx = queryMxRecord(health.domain);
        if (mx != null && !mx.isEmpty()) {
            health.mxFound = true;
            health.mxRecord = mx;
        } else {
            health.mxFound = false;
        }
    }

    private DomainHealth performFullCheck(String domain) {
        DomainHealth health = new DomainHealth();
        health.domain = domain;

        checkSpf(health);
        checkDkim(health);
        checkDmarc(health);
        checkMx(health);
        // PTR requires IP knowledge; default to 0 for pure DNS checks
        health.totalIps = 0;
        health.ipsWithPtr = 0;

        health.score = health.calculateScore();
        return health;
    }

    // ==================== Public API ====================

    /**
     * Add a single domain and immediately check its health.
     */
    public void addDomain(String domain) {
        addDomains(List.of(domain));
    }

    /**
     * Add multiple domains and check their health in parallel.
     */
    public void addDomains(List<String> domains) {
        List<String> newDomains = new ArrayList<>();
        for (String d : domains) {
            String normalized = d.trim().toLowerCase();
            if (normalized.isEmpty() || !normalized.contains(".")) continue;
            boolean exists = domainHealthList.stream()
                    .anyMatch(h -> h.domain.equalsIgnoreCase(normalized));
            if (!exists) {
                newDomains.add(normalized);
                // Add placeholder
                DomainHealth placeholder = new DomainHealth();
                placeholder.domain = normalized;
                domainHealthList.add(placeholder);
            }
        }

        if (newDomains.isEmpty()) return;

        updateEmptyState();
        refreshCards();

        // Check in parallel
        Platform.runLater(() -> scanProgress.setVisible(true));
        CompletableFuture.runAsync(() -> {
            List<CompletableFuture<Void>> futures = new ArrayList<>();
            for (String domain : newDomains) {
                futures.add(CompletableFuture.runAsync(() -> {
                    DomainHealth result = performFullCheck(domain);
                    Platform.runLater(() -> {
                        domainHealthList.removeIf(h -> h.domain.equalsIgnoreCase(domain));
                        domainHealthList.add(result);
                        refreshCards();
                        updateSummary();
                    });
                }));
            }
            CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).join();
            Platform.runLater(() -> {
                scanProgress.setVisible(false);
                lastCheckedLabel.setText("Last checked: " + LocalDateTime.now().format(TIME_FMT));
            });
        }, ThreadPoolManager.get().ioPool(), ThreadPoolManager.get().ioPool(), ThreadPoolManager.get().ioPool())
    }

    /**
     * Re-check all domains in parallel.
     */
    public void checkAll() {
        if (domainHealthList.isEmpty()) return;

        List<String> domains = new ArrayList<>();
        for (DomainHealth h : domainHealthList) {
            domains.add(h.domain);
        }
        final int totalCount = domains.size();
        final java.util.concurrent.atomic.AtomicInteger checkedCount = new java.util.concurrent.atomic.AtomicInteger(0);

        Platform.runLater(() -> {
            scanProgress.setVisible(true);
            scanProgressLabel.setVisible(true);
            scanProgressLabel.setText("Checking 0/" + totalCount + " domains...");
        });

        CompletableFuture.runAsync(() -> {
            List<CompletableFuture<Void>> futures = new ArrayList<>();
            for (String domain : domains) {
                futures.add(CompletableFuture.runAsync(() -> {
                    DomainHealth result = performFullCheck(domain);
                    int done = checkedCount.incrementAndGet();
                    Platform.runLater(() -> {
                        domainHealthList.removeIf(h -> h.domain.equalsIgnoreCase(domain));
                        domainHealthList.add(result);
                        refreshCards();
                        updateSummary();
                        scanProgressLabel.setText("Checking " + done + "/" + totalCount + " domains...");
                    });
                }));
            }
            CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).join();
            Platform.runLater(() -> {
                scanProgress.setVisible(false);
                scanProgressLabel.setVisible(false);
                lastCheckedLabel.setText("Last checked: " + LocalDateTime.now().format(TIME_FMT));
            });
        }, ThreadPoolManager.get().ioPool(), ThreadPoolManager.get().ioPool(), ThreadPoolManager.get().ioPool())
    }

    /**
     * Check a single domain and update its card.
     */
    public void checkDomain(String domain) {
        Platform.runLater(() -> scanProgress.setVisible(true));
        CompletableFuture.runAsync(() -> {
            DomainHealth result = performFullCheck(domain);
            Platform.runLater(() -> {
                domainHealthList.removeIf(h -> h.domain.equalsIgnoreCase(domain));
                domainHealthList.add(result);
                refreshCards();
                updateSummary();
                scanProgress.setVisible(false);
                lastCheckedLabel.setText("Last checked: " + LocalDateTime.now().format(TIME_FMT));
            });
        }, ThreadPoolManager.get().ioPool(), ThreadPoolManager.get().ioPool(), ThreadPoolManager.get().ioPool())
    }

    /**
     * Remove a domain from the dashboard.
     */
    public void removeDomain(String domain) {
        domainHealthList.removeIf(h -> h.domain.equalsIgnoreCase(domain));
        refreshCards();
        updateSummary();
        updateEmptyState();
    }

    /**
     * Get all current domain health results.
     */
    public List<DomainHealth> getDomainHealthList() {
        return Collections.unmodifiableList(domainHealthList);
    }

    // ==================== UI Updates ====================

    private void refreshCards() {
        Platform.runLater(() -> {
            domainCardsContainer.getChildren().clear();
            // Sort by score descending
            List<DomainHealth> sorted = new ArrayList<>(domainHealthList);
            sorted.sort(Comparator.comparingInt(DomainHealth::calculateScore).reversed());

            for (DomainHealth health : sorted) {
                domainCardsContainer.getChildren().add(buildDomainCard(health));
            }
        });
    }

    private void updateSummary() {
        Platform.runLater(() -> {
            int total = domainHealthList.size();
            long spf = domainHealthList.stream().filter(h -> h.spfFound).count();
            long dkim = domainHealthList.stream().filter(h -> h.dkimFound).count();
            long dmarc = domainHealthList.stream().filter(h -> h.dmarcFound &&
                    ("quarantine".equals(h.dmarcPolicy) || "reject".equals(h.dmarcPolicy))).count();

            totalDomainsValue.setText(String.valueOf(total));
            spfCountValue.setText(spf + " / " + total);
            dkimCountValue.setText(dkim + " / " + total);
            dmarcCountValue.setText(dmarc + " / " + total);

            // Color the counts
            spfCountValue.setStyle(countStyle(spf, total));
            dkimCountValue.setStyle(countStyle(dkim, total));
            dmarcCountValue.setStyle(countStyle(dmarc, total));

            // Aggregate summary: "8 domains, 6 healthy (75%), 2 need attention"
            if (total > 0) {
                long healthy = domainHealthList.stream()
                        .filter(h -> h.calculateScore() >= 80).count();
                long needsAttention = total - healthy;
                int pct = (int) (100 * healthy / total);
                String summary = total + " domain" + (total != 1 ? "s" : "") + ", "
                        + healthy + " healthy (" + pct + "%)";
                if (needsAttention > 0) {
                    summary += ", " + needsAttention + " need" + (needsAttention == 1 ? "s" : "") + " attention";
                }
                aggregateSummaryLabel.setText(summary);
                aggregateSummaryLabel.setVisible(true);
            } else {
                aggregateSummaryLabel.setVisible(false);
            }
        });
    }

    private String countStyle(long found, int total) {
        String color;
        if (total == 0) color = AppTheme.textPrimary();
        else if (found == total) color = AppTheme.SUCCESS;
        else if (found > 0) color = AppTheme.WARNING;
        else color = AppTheme.DANGER;

        return String.format(
                "-fx-font-size: %.0fpx; -fx-font-weight: %s; -fx-text-fill: %s;",
                AppTheme.FONT_XXL, AppTheme.FONT_WEIGHT_BOLD, color);
    }

    private void updateEmptyState() {
        Platform.runLater(() -> emptyState.setVisible(domainHealthList.isEmpty()));
    }

    // ==================== Records Dialog ====================

    private void showRecordsDialog(DomainHealth health) {
        Alert dialog = new Alert(Alert.AlertType.INFORMATION);
        dialog.setTitle("DNS Records - " + health.domain);
        dialog.setHeaderText("Email Authentication Records");

        StringBuilder sb = new StringBuilder();

        sb.append("=== SPF ===\n");
        if (health.spfFound && health.spfRecord != null) {
            sb.append(health.spfRecord).append("\n");
        } else {
            sb.append("No SPF record found\n");
        }

        sb.append("\n=== DKIM ===\n");
        if (health.dkimFound) {
            sb.append("Selector: ").append(health.dkimSelector).append("\n");
            sb.append("Key size: ").append(health.dkimKeyBits).append("-bit\n");
            sb.append("Hostname: ").append(health.dkimSelector).append("._domainkey.").append(health.domain).append("\n");
        } else {
            sb.append("No DKIM record found (checked selectors: ")
                    .append(String.join(", ", dkimSelectors)).append(")\n");
        }

        sb.append("\n=== DMARC ===\n");
        if (health.dmarcFound) {
            sb.append("Policy: ").append(health.dmarcPolicy).append("\n");
            if (health.dmarcReportEmail != null && !health.dmarcReportEmail.isEmpty()) {
                sb.append("Report email: ").append(health.dmarcReportEmail).append("\n");
            }
        } else {
            sb.append("No DMARC record found\n");
        }

        sb.append("\n=== MX ===\n");
        if (health.mxFound && health.mxRecord != null) {
            sb.append(health.mxRecord).append("\n");
        } else {
            sb.append("No MX record found\n");
        }

        sb.append("\n=== PTR ===\n");
        if (health.totalIps > 0) {
            sb.append(health.ipsWithPtr).append("/").append(health.totalIps).append(" IPs with PTR records\n");
        } else {
            sb.append("No IP addresses configured for PTR check\n");
        }

        sb.append("\n=== Score: ").append(health.calculateScore()).append("/100 ===\n");

        TextArea textArea = new TextArea(sb.toString());
        textArea.setEditable(false);
        textArea.setWrapText(true);
        textArea.setPrefRowCount(18);
        textArea.setPrefColumnCount(50);
        textArea.setStyle(String.format(
                "-fx-font-family: 'Courier New', monospace; -fx-font-size: %.0fpx;",
                AppTheme.FONT_MD));

        dialog.getDialogPane().setContent(textArea);
        dialog.getDialogPane().setPrefWidth(600);
        dialog.showAndWait();
    }

    // ==================== Domain Health Model ====================

    /**
     * Data model representing the email authentication health of a single domain.
     */
    public static class DomainHealth {
        public String domain;
        public int score; // 0-100

        // SPF
        public boolean spfFound;
        public String spfPolicy;   // ~all, -all, ?all, +all
        public int spfIpCount;
        public String spfRecord;

        // DKIM
        public boolean dkimFound;
        public String dkimSelector;
        public int dkimKeyBits;

        // DMARC
        public boolean dmarcFound;
        public String dmarcPolicy;     // none, quarantine, reject
        public String dmarcReportEmail;

        // MX
        public boolean mxFound;
        public String mxRecord;

        // PTR
        public int totalIps;
        public int ipsWithPtr;

        /**
         * Calculate an overall health score from 0-100 based on authentication status.
         * SPF: 25 points, DKIM: 25 points, DMARC: 20-30 points, PTR: up to 15 points, MX: 5 points.
         */
        public int calculateScore() {
            int s = 0;
            if (spfFound) s += 25;
            if (dkimFound) s += 25;
            if (dmarcFound) s += 20;
            if ("reject".equals(dmarcPolicy)) s += 10;
            else if ("quarantine".equals(dmarcPolicy)) s += 5;
            if (mxFound) s += 5;
            if (totalIps > 0 && ipsWithPtr == totalIps) s += 15;
            else if (totalIps > 0) s += (8 * ipsWithPtr / totalIps);
            return Math.min(100, s);
        }
    }
}
