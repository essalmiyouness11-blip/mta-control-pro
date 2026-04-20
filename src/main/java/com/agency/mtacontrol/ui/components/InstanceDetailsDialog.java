package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.model.IpAllocation;
import com.agency.mtacontrol.model.Server;
import com.agency.mtacontrol.service.db.*;
import com.agency.mtacontrol.service.dns.EmailDeliverabilityService;
import com.agency.mtacontrol.ui.theme.AppTheme;
import com.agency.mtacontrol.ui.theme.StyleUtils;
import javafx.application.Platform;
import javafx.geometry.*;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.stage.Window;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.CompletableFuture;

public class InstanceDetailsDialog extends Dialog<Void> {
    private static final Logger log = LoggerFactory.getLogger(InstanceDetailsDialog.class);
    private final Server server;
    private final List<IpAllocation> instanceIps;
    private final com.agency.mtacontrol.security.VaultService vaultService;
    private final DateTimeFormatter timeFmt = DateTimeFormatter.ofPattern("HH:mm:ss dd/MM/yyyy");

    public InstanceDetailsDialog(Window owner, Server server) {
        this(owner, server, null, null);
    }

    public InstanceDetailsDialog(Window owner, Server server, List<IpAllocation> allElasticIps) {
        this(owner, server, allElasticIps, null);
    }

    public InstanceDetailsDialog(Window owner, Server server, List<IpAllocation> allElasticIps,
                                  com.agency.mtacontrol.security.VaultService vaultService) {
        this.server = server;
        this.vaultService = vaultService;
        // Filter elastic IPs belonging to this instance
        if (allElasticIps != null) {
            this.instanceIps = allElasticIps.stream()
                .filter(ip -> server.getId() != null && server.getId().equals(ip.getInstanceId()))
                .toList();
        } else {
            this.instanceIps = List.of();
        }
        initOwner(owner);
        setTitle("Instance Details");
        setResizable(true);

        DialogPane pane = getDialogPane();
        pane.setPrefWidth(820);
        pane.setPrefHeight(620);
        pane.setMinWidth(700);
        pane.setMinHeight(500);
        pane.getStyleClass().add("bg-primary");

        pane.setHeader(buildHeader());

        TabPane tabPane = new TabPane();
        tabPane.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        tabPane.getTabs().addAll(buildOverviewTab(), buildLiveStatsTab(), buildEmailAuthTab(), buildHistoryTab());
        pane.setContent(tabPane);

        pane.getButtonTypes().add(ButtonType.CLOSE);
        Node closeBtn = pane.lookupButton(ButtonType.CLOSE);
        if (closeBtn != null) closeBtn.getStyleClass().add("button-ghost");
    }

    private String getServerState() {
        if (server.getInstanceState() != null) return server.getInstanceState().name();
        return "UNKNOWN";
    }

    private String getStateColor() {
        String state = getServerState().toUpperCase();
        return switch (state) {
            case "RUNNING", "ACTIVE" -> AppTheme.SUCCESS;
            case "STOPPED", "TERMINATED" -> AppTheme.DANGER;
            default -> AppTheme.WARNING;
        };
    }

    // ==================== HEADER ====================
    private HBox buildHeader() {
        HBox header = new HBox(16);
        header.setAlignment(Pos.CENTER_LEFT);
        header.setPadding(new Insets(20, 24, 16, 24));
        header.getStyleClass().add("dialog-header");

        String stateColor = getStateColor();
        StackPane iconCircle = new StackPane();
        iconCircle.setMinSize(44, 44);
        iconCircle.setMaxSize(44, 44);
        iconCircle.setStyle("-fx-background-color: " + stateColor + "20; -fx-background-radius: 22;");
        FontIcon icon = new FontIcon(FontAwesomeSolid.SERVER);
        icon.setIconSize(20);
        icon.setIconColor(Color.web(stateColor));
        iconCircle.getChildren().add(icon);

        VBox titleBox = new VBox(4);
        // Inline-editable label for renaming the server's custom label in place.
        InlineEditableLabel title = new InlineEditableLabel(server.getDisplayName());
        title.getViewLabel().getStyleClass().add("label-title");
        title.setValidator(s -> s == null || s.trim().isEmpty() ? "Name cannot be empty" : null);
        title.setOnCommit(newLabel -> {
            server.setLabel(newLabel.trim());
            if (vaultService != null) {
                vaultService.saveCurrentVaultAsync();
            }
            log.info("Renamed server {} to '{}'", server.getId(), newLabel.trim());
        });

        String subtitle = server.getId();
        if (server.getRegion() != null) subtitle += " | " + server.getRegion();
        if (server.getInstanceType() != null) subtitle += " | " + server.getInstanceType();
        Label subLabel = new Label(subtitle);
        subLabel.getStyleClass().add("label-caption");
        subLabel.getStyleClass().add("mono");
        titleBox.getChildren().addAll(title, subLabel);
        HBox.setHgrow(titleBox, Priority.ALWAYS);

        Label stateBadge = new Label(getServerState());
        stateBadge.setStyle("-fx-background-color: " + stateColor + "; -fx-text-fill: white; " +
            "-fx-padding: 3 10; -fx-background-radius: 10; -fx-font-size: 11px; -fx-font-weight: 600;");

        String provider = server.getProvider() != null ? server.getProvider().name() : "MANUAL";
        Label provBadge = new Label(provider);
        provBadge.setStyle("-fx-background-color: " + AppTheme.PRIMARY + "20; -fx-text-fill: " + AppTheme.PRIMARY + "; " +
            "-fx-padding: 3 10; -fx-background-radius: 10; -fx-font-size: 11px; -fx-font-weight: 600;");

        header.getChildren().addAll(iconCircle, titleBox, stateBadge, provBadge);
        return header;
    }

    // ==================== TAB 1: OVERVIEW ====================
    private Tab buildOverviewTab() {
        Tab tab = new Tab("Overview");
        tab.setGraphic(createTabIcon(FontAwesomeSolid.INFO_CIRCLE));

        ScrollPane scroll = new ScrollPane();
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("bg-surface");

        VBox content = new VBox(16);
        content.setPadding(new Insets(20));

        // === IP Summary Cards ===
        long withPtr = instanceIps.stream().filter(ip -> ip.getReverseDnsRecord() != null && !ip.getReverseDnsRecord().isEmpty()).count();
        long withoutPtr = instanceIps.size() - withPtr;

        FlowPane summaryCards = new FlowPane(12, 12);
        summaryCards.getChildren().addAll(
            createMiniCard(String.valueOf(instanceIps.size()), "Total IPs", AppTheme.PRIMARY, FontAwesomeSolid.NETWORK_WIRED),
            createMiniCard(String.valueOf(withPtr), "With PTR", AppTheme.SUCCESS, FontAwesomeSolid.CHECK_CIRCLE),
            createMiniCard(String.valueOf(withoutPtr), "Missing PTR", withoutPtr > 0 ? AppTheme.DANGER : AppTheme.SUCCESS, FontAwesomeSolid.EXCLAMATION_CIRCLE)
        );

        // === Quick Actions ===
        HBox quickActions = new HBox(8);
        quickActions.setAlignment(Pos.CENTER_LEFT);
        quickActions.setPadding(new Insets(0, 0, 4, 0));

        Button copyIdBtn = createQuickAction("Copy ID", FontAwesomeSolid.COPY, () -> copyToClipboard(server.getId()));
        Button copyIpBtn = createQuickAction("Copy IP", FontAwesomeSolid.COPY,
            () -> copyToClipboard(server.getPrimaryPublicIp() != null ? server.getPrimaryPublicIp() : ""));
        quickActions.getChildren().addAll(copyIdBtn, copyIpBtn);

        VBox identity = createSection("Identity", null,
            createCopyableRow("Name", server.getDisplayName()),
            createCopyableRow("Instance ID", server.getId()),
            createInfoRow("Provider", server.getProvider() != null ? server.getProvider().name() : "Manual"),
            createInfoRow("State", getServerState())
        );

        VBox network = createSection("Network", null,
            createCopyableRow("Public IP", server.getPrimaryPublicIp() != null ? server.getPrimaryPublicIp() : "None"),
            createCopyableRow("Private IP", server.getPrimaryPrivateIp() != null ? server.getPrimaryPrivateIp() : "None"),
            createInfoRow("Region", server.getRegion() != null ? server.getRegion() : "N/A"),
            createInfoRow("Instance Type", server.getInstanceType() != null ? server.getInstanceType() : "N/A")
        );

        // Cloud Details section (only for cloud providers, not manual)
        VBox cloudDetails = null;
        if (server.getProvider() != null && server.getProvider() != com.agency.mtacontrol.model.CloudProvider.MANUAL) {
            cloudDetails = createSection("Cloud Details", null);

            if (server.getVpcId() != null)
                cloudDetails.getChildren().add(createCopyableRow("VPC ID", server.getVpcId()));
            if (server.getSubnetId() != null)
                cloudDetails.getChildren().add(createCopyableRow("Subnet ID", server.getSubnetId()));
            if (server.getImageId() != null)
                cloudDetails.getChildren().add(createInfoRow("AMI", server.getImageId()));
            if (server.getKeyName() != null)
                cloudDetails.getChildren().add(createInfoRow("Key Pair", server.getKeyName()));
            if (server.getSecurityGroups() != null && !server.getSecurityGroups().isEmpty())
                cloudDetails.getChildren().add(createInfoRow("Security Groups", server.getSecurityGroups()));
            if (server.getLaunchTime() != null)
                cloudDetails.getChildren().add(createInfoRow("Launch Time",
                    java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
                        .withZone(java.time.ZoneId.systemDefault())
                        .format(server.getLaunchTime())));
            if (server.getPlatform() != null)
                cloudDetails.getChildren().add(createInfoRow("Platform", server.getPlatform()));

            // Only keep if we have at least one detail beyond section header + separator
            if (cloudDetails.getChildren().size() <= 2) {
                cloudDetails = null;
            }
        }

        VBox ipsSection = createSection("IP Addresses",
            instanceIps.size() + " Elastic IP(s) associated — Primary + Secondary allocations");

        if (!instanceIps.isEmpty()) {
            // Table header
            HBox headerRow = new HBox(0);
            headerRow.getStyleClass().add("section-header-bar");
            headerRow.setStyle("-fx-background-radius: 8 8 0 0;");
            Label hPrivate = new Label("Private IP");
            hPrivate.setMinWidth(130);
            hPrivate.getStyleClass().addAll("label-helper", "font-bold");
            Label hPublic = new Label("Public IP");
            hPublic.setMinWidth(140);
            hPublic.getStyleClass().addAll("label-helper", "font-bold");
            Label hPtr = new Label("PTR Record");
            hPtr.getStyleClass().addAll("label-helper", "font-bold");
            HBox.setHgrow(hPtr, Priority.ALWAYS);
            Label hStatus = new Label("Status");
            hStatus.setMinWidth(80);
            hStatus.getStyleClass().addAll("label-helper", "font-bold");
            headerRow.getChildren().addAll(hPrivate, hPublic, hPtr, hStatus);
            ipsSection.getChildren().add(headerRow);

            // IP rows
            VBox ipRows = new VBox(1);
            ipRows.setStyle("-fx-border-color: " + AppTheme.border() + "; -fx-border-width: 0 1 1 1; -fx-border-radius: 0 0 8 8;");
            for (IpAllocation alloc : instanceIps) {
                String ptrCheck = alloc.getReverseDnsRecord();
                boolean rowHasPtr = ptrCheck != null && !ptrCheck.isEmpty();
                HBox row = new HBox(0);
                row.setPadding(new Insets(8, 12, 8, 12));
                row.setStyle("-fx-background-color: " + (rowHasPtr ? AppTheme.SUCCESS + "08" : AppTheme.DANGER + "06") +
                    "; -fx-border-color: " + AppTheme.border() + "; -fx-border-width: 0 0 1 0;");
                row.setAlignment(Pos.CENTER_LEFT);

                Label privateIp = new Label(alloc.getPrivateIp() != null ? alloc.getPrivateIp() : "—");
                privateIp.setMinWidth(130);
                privateIp.getStyleClass().addAll("label-caption", "mono");

                Label publicIp = new Label(alloc.getPublicIp() != null ? alloc.getPublicIp() : "—");
                publicIp.setMinWidth(140);
                publicIp.getStyleClass().addAll("label-field", "mono");

                String ptr = alloc.getReverseDnsRecord();
                boolean hasPtr = ptr != null && !ptr.isEmpty();
                Label ptrLabel = new Label(hasPtr ? ptr : "Not configured");
                ptrLabel.setStyle("-fx-font-size: 12px; -fx-text-fill: " + (hasPtr ? AppTheme.textPrimary() : AppTheme.textTertiary()) + ";" +
                    (hasPtr ? "" : " -fx-font-style: italic;"));
                HBox.setHgrow(ptrLabel, Priority.ALWAYS);

                Circle statusDot = new Circle(4);
                statusDot.setFill(Color.web(hasPtr ? AppTheme.SUCCESS : AppTheme.DANGER));
                Label statusLabel = new Label(hasPtr ? "Set" : "Missing");
                statusLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: " + (hasPtr ? AppTheme.SUCCESS : AppTheme.DANGER) + "; -fx-font-weight: 600;");
                HBox statusBox = new HBox(4, statusDot, statusLabel);
                statusBox.setAlignment(Pos.CENTER_LEFT);
                statusBox.setMinWidth(80);

                row.getChildren().addAll(privateIp, publicIp, ptrLabel, statusBox);
                ipRows.getChildren().add(row);
            }
            ipsSection.getChildren().add(ipRows);
        } else {
            Label noIps = new Label("No Elastic IPs associated with this instance");
            noIps.getStyleClass().add("label-helper");
            noIps.setStyle("-fx-font-style: italic; -fx-padding: 8 0;");
            ipsSection.getChildren().add(noIps);
        }

        // PMTA Status section
        VBox pmtaSection = createSection("PMTA Status", "PowerMTA installation and configuration");
        String pmtaInstalled = server.isPmtaInstalled() ? "Yes" : "Not detected";
        String pmtaVersion = server.getPmtaVersion() != null ? server.getPmtaVersion() : "—";
        pmtaSection.getChildren().addAll(
            createInfoRow("Installed", pmtaInstalled),
            createInfoRow("Version", pmtaVersion),
            createInfoRow("Config Path", server.getPmtaConfigPath() != null ? server.getPmtaConfigPath() : "/etc/pmta/config"),
            createInfoRow("Last Check", server.getLastPmtaCheck() != null ?
                java.time.format.DateTimeFormatter.ofPattern("dd/MM HH:mm")
                    .withZone(java.time.ZoneId.systemDefault())
                    .format(server.getLastPmtaCheck()) : "Never")
        );

        content.getChildren().addAll(summaryCards, quickActions, identity, network);
        if (cloudDetails != null) content.getChildren().add(cloudDetails);
        content.getChildren().addAll(ipsSection, pmtaSection);
        scroll.setContent(content);
        tab.setContent(scroll);
        return tab;
    }

    // ==================== TAB: LIVE STATS ====================
    private Tab buildLiveStatsTab() {
        Tab tab = new Tab("Live Stats");
        tab.setGraphic(createTabIcon(FontAwesomeSolid.CHART_LINE));

        VBox content = new VBox(16);
        content.setPadding(new Insets(20));
        content.getStyleClass().add("bg-surface");

        Label header = new Label("Real-Time Resource Usage");
        header.getStyleClass().add("label-subtitle");

        Label hint = new Label("CPU, memory, and disk usage updated every 5 seconds");
        hint.getStyleClass().add("label-helper");

        // Build the widget — pulls live CPU/MEM/DISK via SSH when credentials resolve
        ServerStatsWidget statsWidget = new ServerStatsWidget(
            server.getDisplayName() != null ? server.getDisplayName() : server.getId());

        com.agency.mtacontrol.model.Credentials.SshCredentials resolvedCreds;
        try {
            resolvedCreds = vaultService != null
                    ? com.agency.mtacontrol.service.ssh.SshCredentialResolver
                        .resolveCredentials(vaultService.getCurrentVault(), server)
                    : null;
        } catch (Exception ex) {
            log.debug("SSH credentials could not be resolved for {}: {}", server.getId(), ex.getMessage());
            resolvedCreds = null;
        }
        final com.agency.mtacontrol.model.Credentials.SshCredentials creds = resolvedCreds;

        // Fallback to sample data when no credentials are configured.
        java.util.Random rng = new java.util.Random();
        double[] cpuBase = {25.0};
        double[] memBase = {55.0};
        double[] diskBase = {42.0};
        statsWidget.setStatsSupplier(() -> {
            if (creds != null) {
                ServerStatsWidget.Stats live =
                        com.agency.mtacontrol.service.ssh.ServerStatsFetcher.fetch(creds);
                if (live != null) return live;
            }
            cpuBase[0] = clamp01(cpuBase[0] + (rng.nextDouble() - 0.5) * 10);
            memBase[0] = clamp01(memBase[0] + (rng.nextDouble() - 0.5) * 4);
            diskBase[0] = clamp01(diskBase[0] + (rng.nextDouble() - 0.5) * 1);
            return new ServerStatsWidget.Stats(cpuBase[0], memBase[0], diskBase[0]);
        });
        statsWidget.setIntervalSeconds(5);
        statsWidget.start();

        // Auto-stop polling when the dialog is closed
        setOnHidden(ev -> statsWidget.stop());

        Label note = new Label(creds != null
                ? "Live data — polled over SSH every 5 seconds."
                : "No SSH credentials configured for this server — showing sample data.");
        note.getStyleClass().add("label-helper");
        note.setWrapText(true);
        note.setMaxWidth(560);

        content.getChildren().addAll(header, hint, statsWidget, note);
        VBox.setVgrow(statsWidget, Priority.ALWAYS);

        ScrollPane scroll = new ScrollPane(content);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("scroll-transparent");
        tab.setContent(scroll);
        return tab;
    }

    private static double clamp01(double v) {
        if (v < 5) return 5;
        if (v > 95) return 95;
        return v;
    }

    // ==================== TAB 2: EMAIL AUTH ====================
    private Tab buildEmailAuthTab() {
        Tab tab = new Tab("Email Authentication");
        tab.setGraphic(createTabIcon(FontAwesomeSolid.SHIELD_ALT));

        ScrollPane scroll = new ScrollPane();
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("bg-surface");

        VBox outerContent = new VBox(0);
        outerContent.setPadding(new Insets(0));

        // --- DNS Registry section (instant, no network needed) — always visible at top ---
        VBox registryContainer = new VBox(0);

        VBox content = new VBox(16);
        content.setPadding(new Insets(20));

        ProgressIndicator spinner = new ProgressIndicator();
        spinner.setMaxSize(40, 40);
        Label loadingLabel = new Label("Checking email authentication...");
        loadingLabel.getStyleClass().add("label-caption");
        VBox loadingBox = new VBox(12, spinner, loadingLabel);
        loadingBox.setAlignment(Pos.CENTER);
        loadingBox.setPadding(new Insets(40));
        content.getChildren().add(loadingBox);

        outerContent.getChildren().addAll(registryContainer, content);
        scroll.setContent(outerContent);
        tab.setContent(scroll);

        // --- DNS Registry section (instant, no network needed) ---
        if (vaultService != null && vaultService.getCurrentVault() != null) {
            List<com.agency.mtacontrol.model.ServerDnsRecord> dnsRecords =
                    vaultService.getCurrentVault().findDnsRecordsByServerIps(server.getAllPublicIps());
            if (!dnsRecords.isEmpty()) {
                VBox registrySection = createSection("Configured DNS Records",
                        "From DNS Registry — " + dnsRecords.size() + " record(s) for this server");
                for (com.agency.mtacontrol.model.ServerDnsRecord rec : dnsRecords) {
                    VBox ipCard = new VBox(4);
                    ipCard.setPadding(new Insets(8, 12, 8, 12));
                    ipCard.getStyleClass().add("section-box");
                    Label ipLabel = new Label(rec.getPublicIp() != null ? rec.getPublicIp() : "N/A");
                    ipLabel.getStyleClass().addAll("label-form-field", "mono", "font-bold");
                    ipCard.getChildren().add(ipLabel);

                    if (rec.hasPtr()) {
                        ipCard.getChildren().add(createCopyableRow("PTR", rec.getPtrHostname()));
                        ipCard.getChildren().add(createCopyableRow("PTR Domain", rec.getPtrDomain()));
                    }
                    if (rec.hasSpf()) {
                        String spfFqdn = rec.getSpfSubdomain() != null && rec.getSpfDomain() != null
                                ? rec.getSpfSubdomain() + "." + rec.getSpfDomain() : rec.getSpfDomain();
                        ipCard.getChildren().add(createCopyableRow("SPF Group", rec.getSpfGroupName()));
                        ipCard.getChildren().add(createCopyableRow("SPF Record", rec.getSpfSubdomain()));
                        ipCard.getChildren().add(createCopyableRow("SPF Domain", spfFqdn));
                        if (rec.getSpfPolicy() != null)
                            ipCard.getChildren().add(createCopyableRow("SPF Policy", rec.getSpfPolicy()));
                        if (rec.getDmarcPolicy() != null)
                            ipCard.getChildren().add(createCopyableRow("DMARC Policy", rec.getDmarcPolicy()));
                    }
                    if (rec.hasDkim()) {
                        String dkimFull = rec.getDkimSelector() + (rec.getDkimDomain() != null ? "._domainkey." + rec.getDkimDomain() : "");
                        ipCard.getChildren().add(createCopyableRow("DKIM", dkimFull));
                    }
                    if (rec.getRdnsDnsProvider() != null) {
                        ipCard.getChildren().add(createCopyableRow("DNS Provider", rec.getRdnsDnsProvider()));
                    }

                    // Copy all button
                    Button copyAllBtn = new Button("Copy All");
                    FontIcon cpIcon = new FontIcon(FontAwesomeSolid.CLIPBOARD);
                    cpIcon.setIconSize(10); cpIcon.setIconColor(Color.WHITE);
                    copyAllBtn.setGraphic(cpIcon);
                    copyAllBtn.getStyleClass().addAll("button", "button-primary", "button-sm");
                    final com.agency.mtacontrol.model.ServerDnsRecord finalRec = rec;
                    copyAllBtn.setOnAction(ev -> {
                        StringBuilder sb = new StringBuilder();
                        sb.append("Server: ").append(finalRec.getServerName()).append("\n");
                        sb.append("IP: ").append(finalRec.getPublicIp()).append("\n");
                        if (finalRec.hasPtr()) {
                            sb.append("PTR: ").append(finalRec.getPtrHostname()).append("\n");
                            sb.append("PTR Domain: ").append(finalRec.getPtrDomain()).append("\n");
                        }
                        if (finalRec.hasSpf()) {
                            sb.append("SPF Group: ").append(finalRec.getSpfGroupName()).append("\n");
                            sb.append("SPF Record: ").append(finalRec.getSpfSubdomain()).append("\n");
                            if (finalRec.getSpfDomain() != null) {
                                sb.append("SPF Domain: ").append(finalRec.getSpfSubdomain()).append(".").append(finalRec.getSpfDomain()).append("\n");
                            }
                            if (finalRec.getSpfPolicy() != null) sb.append("SPF Policy: ").append(finalRec.getSpfPolicy()).append("\n");
                            if (finalRec.getDmarcPolicy() != null) sb.append("DMARC: ").append(finalRec.getDmarcPolicy()).append("\n");
                        }
                        if (finalRec.hasDkim()) sb.append("DKIM: ").append(finalRec.getDkimSelector()).append("._domainkey.").append(finalRec.getDkimDomain()).append("\n");
                        if (finalRec.getRdnsDnsProvider() != null) sb.append("Provider: ").append(finalRec.getRdnsDnsProvider()).append("\n");
                        copyToClipboard(sb.toString());
                    });
                    HBox btnRow = new HBox(copyAllBtn);
                    btnRow.setAlignment(Pos.CENTER_RIGHT);
                    ipCard.getChildren().add(btnRow);

                    registrySection.getChildren().add(ipCard);
                }
                registryContainer.getChildren().add(registrySection);
            }
        }

        CompletableFuture.runAsync(() -> {
            try {
                EmailDeliverabilityService svc = new EmailDeliverabilityService();

                // Use user-configured IPs from cached Elastic IPs (not server model)
                List<IpAllocation> ipsForInstance = new ArrayList<>(instanceIps);
                List<String> ipAddresses = ipsForInstance.stream()
                    .map(IpAllocation::getPublicIp)
                    .filter(ip -> ip != null && !ip.isEmpty())
                    .toList();

                if (ipAddresses.isEmpty()) {
                    Platform.runLater(() -> {
                        content.getChildren().clear();
                        content.getChildren().add(createSection("No Elastic IPs",
                            "No Elastic IPs associated with this instance. Allocate and associate IPs first."));
                    });
                    return;
                }

                // Try DNS Registry first for domain info
                String userDomain = null;
                if (vaultService != null && vaultService.getCurrentVault() != null) {
                    List<com.agency.mtacontrol.model.ServerDnsRecord> registryRecords =
                            vaultService.getCurrentVault().findDnsRecordsByServerIps(server.getAllPublicIps());
                    for (var reg : registryRecords) {
                        {
                            if (userDomain == null && reg.getPtrDomain() != null && !reg.getPtrDomain().isBlank()) {
                                userDomain = reg.getPtrDomain();
                            }
                            if (userDomain == null && reg.getSpfDomain() != null && !reg.getSpfDomain().isBlank()) {
                                userDomain = reg.getSpfDomain();
                            }
                        }
                    }
                }

                // Get user-configured PTR domains from IpAllocation.getReverseDnsRecord()
                Map<String, String> userPtrMap = new LinkedHashMap<>();
                for (IpAllocation alloc : ipsForInstance) {
                    String ptr = alloc.getReverseDnsRecord();
                    userPtrMap.put(alloc.getPublicIp(), ptr != null ? ptr : "");
                    if (ptr != null && !ptr.isEmpty() && userDomain == null) {
                        String[] parts = ptr.split("\\.", 2);
                        if (parts.length > 1) userDomain = parts[1];
                    }
                }

                // If no domain from PTR, check H2 dns_audit for previously configured SPF/DMARC
                if (userDomain == null && DatabaseService.getInstance().isInitialized()) {
                    try {
                        List<AuditRepository.DnsAuditEntry> dnsHistory = DatabaseService.getInstance().audit()
                            .findDnsAuditRecent(50);
                        for (AuditRepository.DnsAuditEntry entry : dnsHistory) {
                            if (entry.domain != null && !entry.domain.isEmpty() &&
                                ("TXT".equals(entry.recordType) || "SPF".equals(entry.recordType))) {
                                // Check if this DNS record was for any of our IPs
                                if (entry.newValue != null) {
                                    for (String ip : ipAddresses) {
                                        if (entry.newValue.contains(ip)) {
                                            userDomain = entry.domain;
                                            break;
                                        }
                                    }
                                }
                                if (userDomain != null) break;
                            }
                        }
                    } catch (Exception e) {
                        // Non-critical — continue without audit data
                    }
                }

                // Also check ip_events for PTR_SET events with domain info
                if (userDomain == null && DatabaseService.getInstance().isInitialized()) {
                    try {
                        List<IpEventRepository.IpEvent> ptrEvents = DatabaseService.getInstance().ipEvents()
                            .findByInstance(server.getId(), 50);
                        for (IpEventRepository.IpEvent event : ptrEvents) {
                            if ("PTR_SET".equals(event.eventType) && event.details != null) {
                                // Extract domain from PTR hostname in event details
                                String detail = event.details;
                                if (detail.contains(".")) {
                                    String[] parts = detail.split("\\.", 2);
                                    if (parts.length > 1 && parts[1].contains(".")) {
                                        userDomain = parts[1];
                                        break;
                                    }
                                }
                            }
                        }
                    } catch (Exception e) {
                        // Non-critical
                    }
                }

                // Verify via live DNS (FCrDNS check)
                List<EmailDeliverabilityService.FCrDNSResult> fcrResults = svc.checkFCrDNSBatch(ipAddresses);

                final String finalDomain = userDomain;
                EmailDeliverabilityService.SpfCoverageResult spfResult = userDomain != null ?
                    svc.checkSpfCoverage(userDomain, ipAddresses) : null;

                // Blacklist check — OFF the FX thread. Each InetAddress.getByName
                // can block up to 30s on UnknownHostException, so up to 30 DNS
                // lookups happening inside the Platform.runLater below used to
                // freeze the whole app. Do them here, on the bg thread, and
                // build a ready-to-render result map.
                String[] blacklists = {"zen.spamhaus.org", "bl.spamcop.net", "b.barracudacentral.org"};
                java.util.Map<String, String[]> blacklistResults = new java.util.LinkedHashMap<>();
                for (String ip : ipAddresses) {
                    boolean clean = true;
                    StringBuilder listings = new StringBuilder();
                    for (String bl : blacklists) {
                        try {
                            String reversedIp = reverseIp(ip);
                            String lookup = reversedIp + "." + bl;
                            java.net.InetAddress.getByName(lookup);
                            clean = false;
                            listings.append(bl).append(", ");
                        } catch (java.net.UnknownHostException ex) {
                            // Not listed — good
                        } catch (Exception ex) {
                            // Swallow — blacklist lookup is best-effort
                        }
                    }
                    String status = clean ? "CLEAN" : "LISTED";
                    String detail = clean ? "Not listed on checked blacklists"
                            : "Listed on: " + listings.toString().replaceAll(", $", "");
                    blacklistResults.put(ip, new String[] { status, detail });
                }

                // DKIM check — also OFF the FX thread. queryDnsTxt() makes DNS
                // calls; with 6 selectors × per-domain lookup that can stall
                // the UI 30–180s if DNS is slow.
                String dkimRecord = null;
                String dkimSelector = null;
                String[] commonSelectors = {"mail", "dkim", "default", "selector1", "selector2", "k1"};
                if (finalDomain != null) {
                    for (String sel : commonSelectors) {
                        String rec = queryDnsTxt(sel + "._domainkey." + finalDomain);
                        if (rec != null && rec.contains("p=")) {
                            dkimRecord = rec; dkimSelector = sel; break;
                        }
                    }
                }
                final String finalDkimRecord = dkimRecord;
                final String finalDkimSelector = dkimSelector;
                final String[] finalCommonSelectors = commonSelectors;
                final java.util.Map<String, String[]> finalBlacklistResults = blacklistResults;

                Platform.runLater(() -> {
                    content.getChildren().clear();

                    // PTR section — show user-configured PTR + live DNS verification
                    VBox ptrSection = createSection("PTR / Reverse DNS",
                        "User-configured PTR records" + (finalDomain != null ? " (Domain: " + finalDomain + ")" : ""));
                    for (EmailDeliverabilityService.FCrDNSResult r : fcrResults) {
                        String userPtr = userPtrMap.getOrDefault(r.ip, "");
                        String displayHostname = !userPtr.isEmpty() ? userPtr :
                            (r.ptrHostname != null ? r.ptrHostname : "Not configured");
                        String status = !userPtr.isEmpty() ?
                            ("CONFIRMED".equals(r.getStatus()) ? "VERIFIED" : "PENDING") :
                            "NOT SET";
                        String color = "VERIFIED".equals(status) ? AppTheme.SUCCESS :
                            "PENDING".equals(status) ? AppTheme.WARNING : AppTheme.DANGER;
                        ptrSection.getChildren().add(createAuthRow(r.ip, displayHostname, status, color));
                    }
                    content.getChildren().add(ptrSection);

                    // Check H2 audit for user-applied SPF/DMARC records
                    String savedSpfRecord = null;
                    String savedSpfDomain = null;
                    String savedDmarcRecord = null;
                    if (DatabaseService.getInstance().isInitialized()) {
                        try {
                            List<AuditRepository.DnsAuditEntry> recent = DatabaseService.getInstance().audit().findDnsAuditRecent(100);
                            for (AuditRepository.DnsAuditEntry entry : recent) {
                                if (entry.newValue != null && entry.domain != null) {
                                    // Check if this record contains any of our IPs
                                    boolean matchesOurIps = false;
                                    for (String ip : ipAddresses) {
                                        if (entry.newValue.contains(ip)) { matchesOurIps = true; break; }
                                    }
                                    if (entry.newValue.startsWith("v=spf1") && matchesOurIps && savedSpfRecord == null) {
                                        savedSpfRecord = entry.newValue;
                                        savedSpfDomain = (entry.recordName != null ? entry.recordName + "." : "") + entry.domain;
                                    }
                                    if (entry.newValue.startsWith("v=DMARC1") && savedDmarcRecord == null &&
                                        finalDomain != null && entry.domain.equals(finalDomain)) {
                                        savedDmarcRecord = entry.newValue;
                                    }
                                }
                            }
                        } catch (Exception ignored) {}
                    }

                    // SPF section
                    final String spfFromAudit = savedSpfRecord;
                    final String spfDomainFromAudit = savedSpfDomain;
                    final String dmarcFromAudit = savedDmarcRecord;
                    VBox spfSection = createSection("SPF Record",
                        finalDomain != null ? "Domain: " + finalDomain : "No domain detected from PTR");
                    if (spfResult != null && spfResult.spfFound) {
                        spfSection.getChildren().addAll(
                            createStatusRow("Status", "Found (DNS)", AppTheme.SUCCESS),
                            createCopyableRow("Domain", finalDomain),
                            createCopyableRow("Record", spfResult.spfRecord),
                            createStatusRow("Coverage", spfResult.coveredIps.size() + "/" + spfResult.totalIps + " IPs covered",
                                spfResult.coveredIps.size() == spfResult.totalIps ? AppTheme.SUCCESS : AppTheme.WARNING)
                        );
                        if (!spfResult.uncoveredIps.isEmpty()) {
                            Label uncovered = new Label("Uncovered: " + String.join(", ", spfResult.uncoveredIps));
                            uncovered.getStyleClass().add("label-error");
                            uncovered.setWrapText(true);
                            spfSection.getChildren().add(uncovered);
                        }
                    } else if (spfFromAudit != null) {
                        // SPF not found in DNS but we have a record from app history
                        // Extract subdomain and base domain
                        String spfSubdomain = null;
                        String spfBaseDomain = spfDomainFromAudit != null ? spfDomainFromAudit : finalDomain;
                        if (spfBaseDomain != null && spfBaseDomain.contains(".")) {
                            // Check if there's a subdomain prefix (e.g., "startcovered.commerza.it.com")
                            String[] domParts = spfBaseDomain.split("\\.", 2);
                            if (domParts.length > 1 && domParts[1].contains(".")) {
                                spfSubdomain = domParts[0];
                                spfBaseDomain = domParts[1];
                            }
                        }

                        spfSection.getChildren().add(createStatusRow("Status", "Configured (from app history)", AppTheme.PRIMARY));
                        spfSection.getChildren().add(createCopyableRow("Base Domain", spfBaseDomain));
                        if (spfSubdomain != null) {
                            spfSection.getChildren().add(createCopyableRow("Subdomain", spfSubdomain));
                            spfSection.getChildren().add(createCopyableRow("Full Record Host", spfDomainFromAudit));
                        }
                        spfSection.getChildren().add(createCopyableRow("Record Value", spfFromAudit));

                        Label note = new Label("Note: This record was applied via the app. Check DNS to verify propagation.");
                        note.getStyleClass().add("label-helper");
                        note.getStyleClass().add("text-italic");
                        note.setWrapText(true);
                        spfSection.getChildren().add(note);
                    } else {
                        spfSection.getChildren().add(createStatusRow("Status",
                            finalDomain != null ? "Not found" : "Cannot check (no PTR domain)", AppTheme.DANGER));
                    }
                    content.getChildren().add(spfSection);

                    // DMARC section
                    VBox dmarcSection = createSection("DMARC Record", null);
                    if (finalDomain != null) {
                        String dmarcRecord = queryDnsTxt("_dmarc." + finalDomain);
                        if (dmarcRecord != null) {
                            String policy = "none";
                            for (String part : dmarcRecord.split(";")) {
                                if (part.trim().startsWith("p=")) policy = part.trim().substring(2);
                            }
                            dmarcSection.getChildren().addAll(
                                createStatusRow("Status", "Found (DNS)", AppTheme.SUCCESS),
                                createCopyableRow("Host", "_dmarc." + finalDomain),
                                createInfoRow("Policy", policy),
                                createCopyableRow("Record", dmarcRecord)
                            );
                        } else if (dmarcFromAudit != null) {
                            String policy = "none";
                            for (String part : dmarcFromAudit.split(";")) {
                                if (part.trim().startsWith("p=")) policy = part.trim().substring(2);
                            }
                            dmarcSection.getChildren().addAll(
                                createStatusRow("Status", "Configured (from app history)", AppTheme.PRIMARY),
                                createCopyableRow("Host", "_dmarc." + finalDomain),
                                createInfoRow("Policy", policy),
                                createCopyableRow("Record", dmarcFromAudit)
                            );
                        } else {
                            dmarcSection.getChildren().add(createStatusRow("Status", "Not found", AppTheme.DANGER));
                        }
                    } else {
                        dmarcSection.getChildren().add(createStatusRow("Status", "Cannot check (no domain)", AppTheme.textTertiary()));
                    }
                    content.getChildren().add(dmarcSection);

                    // Blacklist section — use the pre-computed results so the
                    // FX thread only renders; no DNS lookups happen here.
                    VBox rblSection = createSection("Blacklist Status", "Checking IPs against major blacklists");
                    for (java.util.Map.Entry<String, String[]> entry : finalBlacklistResults.entrySet()) {
                        String rblStatus = entry.getValue()[0];
                        String detail = entry.getValue()[1];
                        String rblColor = "CLEAN".equals(rblStatus) ? AppTheme.SUCCESS : AppTheme.DANGER;
                        rblSection.getChildren().add(createAuthRow(entry.getKey(), detail, rblStatus, rblColor));
                    }
                    content.getChildren().add(rblSection);

                    // DKIM section — pre-computed off the FX thread too.
                    VBox dkimSection = createSection("DKIM Record", null);
                    if (finalDomain == null) {
                        dkimSection.getChildren().add(
                                createStatusRow("Status", "Cannot check (no domain)", AppTheme.textTertiary()));
                    } else if (finalDkimRecord != null) {
                        dkimSection.getChildren().addAll(
                                createStatusRow("Status", "Found", AppTheme.SUCCESS),
                                createInfoRow("Selector", finalDkimSelector),
                                createInfoRow("Record", finalDkimRecord.length() > 80
                                        ? finalDkimRecord.substring(0, 80) + "..." : finalDkimRecord));
                    } else {
                        dkimSection.getChildren().add(
                                createStatusRow("Status", "Not found (checked: "
                                        + String.join(", ", finalCommonSelectors) + ")", AppTheme.DANGER));
                    }
                    content.getChildren().add(dkimSection);
                });
            } catch (Exception e) {
                log.warn("Email auth check failed: {}", e.getMessage());
                Platform.runLater(() -> {
                    content.getChildren().clear();
                    Label error = new Label("Failed to check: " + e.getMessage());
                    error.getStyleClass().add("label-error");
                    content.getChildren().add(error);
                });
            }
        });

        return tab;
    }

    // ==================== TAB 3: HISTORY ====================
    private Tab buildHistoryTab() {
        Tab tab = new Tab("History");
        tab.setGraphic(createTabIcon(FontAwesomeSolid.HISTORY));

        ScrollPane scroll = new ScrollPane();
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("bg-surface");

        VBox content = new VBox(0);
        content.setPadding(new Insets(20));

        if (DatabaseService.getInstance().isInitialized()) {
            Label historyTitle = new Label("Configuration Timeline");
            historyTitle.getStyleClass().add("label-subtitle");
            historyTitle.setPadding(new Insets(0, 0, 12, 0));
            content.getChildren().add(historyTitle);

            // Date filter bar
            HBox filterBar = new HBox(12);
            filterBar.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
            filterBar.setPadding(new javafx.geometry.Insets(0, 0, 8, 0));

            javafx.scene.control.DatePicker fromDate = new javafx.scene.control.DatePicker(java.time.LocalDate.now().minusDays(30));
            fromDate.setPromptText("From");
            fromDate.setPrefWidth(130);
            fromDate.getStyleClass().add("styled-combo");

            javafx.scene.control.DatePicker toDate = new javafx.scene.control.DatePicker(java.time.LocalDate.now());
            toDate.setPromptText("To");
            toDate.setPrefWidth(130);
            toDate.getStyleClass().add("styled-combo");

            Label filterLabel = new Label("Filter:");
            filterLabel.getStyleClass().add("label-caption");

            Button applyFilter = new Button("Apply");
            applyFilter.getStyleClass().addAll("button", "button-primary", "button-sm");

            filterBar.getChildren().addAll(filterLabel, fromDate, new Label("to"), toDate, applyFilter);
            content.getChildren().add(filterBar);

            applyFilter.setOnAction(e -> {
                content.getChildren().removeIf(n -> n.getUserData() != null && "timeline-entry".equals(n.getUserData()));

                java.time.LocalDateTime from = fromDate.getValue() != null ? fromDate.getValue().atStartOfDay() : null;
                java.time.LocalDateTime to = toDate.getValue() != null ? toDate.getValue().atTime(23, 59, 59) : null;

                List<IpEventRepository.IpEvent> filtered;
                if (from != null && to != null) {
                    filtered = DatabaseService.getInstance().ipEvents().findByDateRange(from, to)
                        .stream()
                        .filter(ev -> server.getId() != null && server.getId().equals(ev.instanceId))
                        .limit(100)
                        .toList();
                } else {
                    filtered = DatabaseService.getInstance().ipEvents().findByInstance(server.getId(), 100);
                }

                if (filtered.isEmpty()) {
                    Label empty = new Label("No events found for selected date range");
                    empty.getStyleClass().add("label-helper");
                    empty.setUserData("timeline-entry");
                    content.getChildren().add(empty);
                } else {
                    for (int i = 0; i < filtered.size(); i++) {
                        HBox entry = createTimelineEntry(filtered.get(i), i == filtered.size() - 1);
                        entry.setUserData("timeline-entry");
                        content.getChildren().add(entry);
                    }
                }
            });

            // Load initial events
            List<IpEventRepository.IpEvent> ipEvents = DatabaseService.getInstance().ipEvents()
                .findByInstance(server.getId(), 50);

            if (ipEvents.isEmpty()) {
                Label empty = new Label("No configuration history found for this instance.");
                empty.getStyleClass().add("label-helper");
                empty.setUserData("timeline-entry");
                content.getChildren().add(empty);
            } else {
                for (int i = 0; i < ipEvents.size(); i++) {
                    HBox entry = createTimelineEntry(ipEvents.get(i), i == ipEvents.size() - 1);
                    entry.setUserData("timeline-entry");
                    content.getChildren().add(entry);
                }
            }
        } else {
            Label noDb = new Label("Database not available.");
            noDb.getStyleClass().add("label-helper");
            content.getChildren().add(noDb);
        }

        scroll.setContent(content);
        tab.setContent(scroll);
        return tab;
    }

    // ==================== HELPERS ====================

    private VBox createSection(String title, String description, Node... children) {
        VBox section = new VBox(10);
        section.getStyleClass().add("form-section");
        Label titleLabel = new Label(title);
        titleLabel.getStyleClass().add("label-section-header");
        section.getChildren().add(titleLabel);
        if (description != null) {
            Label desc = new Label(description);
            desc.getStyleClass().add("label-caption");
            desc.setWrapText(true);
            section.getChildren().add(desc);
        }
        section.getChildren().add(new Separator());
        section.getChildren().addAll(children);
        return section;
    }

    private HBox createInfoRow(String label, String value) {
        HBox row = new HBox(8);
        row.setAlignment(Pos.CENTER_LEFT);
        Label l = new Label(label);
        l.getStyleClass().add("label-form-field");
        l.setMinWidth(120);
        Label v = new Label(value != null ? value : "N/A");
        v.getStyleClass().add("label-body");
        v.setWrapText(true);
        if (value != null && (value.matches(".*\\d+\\.\\d+\\.\\d+\\.\\d+.*") || value.startsWith("i-") || value.startsWith("eipalloc"))) {
            v.getStyleClass().add("mono");
        }
        row.getChildren().addAll(l, v);
        return row;
    }

    private HBox createStatusRow(String label, String value, String color) {
        HBox row = new HBox(8);
        row.setAlignment(Pos.CENTER_LEFT);
        Circle dot = new Circle(4);
        dot.setFill(Color.web(color));
        Label l = new Label(label);
        l.getStyleClass().add("label-form-field");
        l.setMinWidth(100);
        Label v = new Label(value);
        v.setStyle("-fx-font-size: 13px; -fx-font-weight: 600; -fx-text-fill: " + color + ";"); // dynamic color
        row.getChildren().addAll(dot, l, v);
        return row;
    }

    private HBox createAuthRow(String ip, String hostname, String status, String color) {
        HBox row = new HBox(12);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(6, 8, 6, 8));
        row.setStyle("-fx-background-color: " + color + "10; -fx-background-radius: 8;");
        Circle dot = new Circle(4);
        dot.setFill(Color.web(color));
        Label ipLabel = new Label(ip);
        ipLabel.getStyleClass().addAll("label-body", "mono");
        ipLabel.setMinWidth(130);
        Label hostLabel = new Label(hostname);
        hostLabel.getStyleClass().add("label-caption");
        HBox.setHgrow(hostLabel, Priority.ALWAYS);
        Label statusLabel = new Label(status);
        statusLabel.setStyle("-fx-font-size: 11px; -fx-font-weight: 600; -fx-text-fill: " + color + "; " +
            "-fx-background-color: " + color + "20; -fx-padding: 2 8; -fx-background-radius: 8;"); // dynamic color
        row.getChildren().addAll(dot, ipLabel, hostLabel, statusLabel);
        return row;
    }

    private HBox createIpRow(String ip, String type, boolean isPrimary) {
        HBox row = new HBox(8);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(4, 8, 4, 8));
        Circle dot = new Circle(4);
        dot.setFill(Color.web(isPrimary ? AppTheme.PRIMARY : AppTheme.textTertiary()));
        Label ipLabel = new Label(ip);
        ipLabel.getStyleClass().addAll("label-body", "mono");
        Label typeLabel = new Label(type);
        typeLabel.getStyleClass().add("chip");
        row.getChildren().addAll(dot, ipLabel, typeLabel);
        return row;
    }

    private HBox createTimelineEntry(IpEventRepository.IpEvent event, boolean isLast) {
        HBox entry = new HBox(12);
        entry.setPadding(new Insets(0, 0, isLast ? 0 : 4, 0));

        VBox dotColumn = new VBox();
        dotColumn.setAlignment(Pos.TOP_CENTER);
        dotColumn.setMinWidth(24);

        String eventColor = getEventColor(event.eventType);
        Circle dot = new Circle(5);
        dot.setFill(Color.web(eventColor));
        dot.setStroke(Color.web(eventColor + "40"));
        dot.setStrokeWidth(3);
        dotColumn.getChildren().add(dot);

        if (!isLast) {
            Region line = new Region();
            line.setMinWidth(2);
            line.setMaxWidth(2);
            line.setMinHeight(30);
            line.getStyleClass().add("separator-line-vertical");
            VBox.setVgrow(line, Priority.ALWAYS);
            dotColumn.getChildren().add(line);
        }

        VBox card = new VBox(4);
        card.setPadding(new Insets(8, 12, 12, 12));
        card.getStyleClass().add("card-flat");
        HBox.setHgrow(card, Priority.ALWAYS);

        HBox titleRow = new HBox(8);
        titleRow.setAlignment(Pos.CENTER_LEFT);
        FontIcon eventIcon = new FontIcon(getEventIcon(event.eventType));
        eventIcon.setIconSize(12);
        eventIcon.setIconColor(Color.web(eventColor));
        Label eventLabel = new Label(event.eventType != null ? event.eventType.replace("_", " ") : "Event");
        eventLabel.getStyleClass().add("label-form-field");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Label timeLabel = new Label(event.timestamp != null ? event.timestamp.format(timeFmt) : "");
        timeLabel.getStyleClass().add("label-helper");
        titleRow.getChildren().addAll(eventIcon, eventLabel, spacer, timeLabel);
        card.getChildren().add(titleRow);

        if (event.details != null && !event.details.isEmpty()) {
            Label detail = new Label(event.details);
            detail.getStyleClass().add("label-caption");
            detail.setWrapText(true);
            card.getChildren().add(detail);
        }
        if (event.publicIp != null) {
            Label ipDetail = new Label("IP: " + event.publicIp);
            ipDetail.getStyleClass().add("label-caption");
            ipDetail.getStyleClass().add("mono");
            card.getChildren().add(ipDetail);
        }

        entry.getChildren().addAll(dotColumn, card);
        return entry;
    }

    private String getEventColor(String type) {
        if (type == null) return AppTheme.NEUTRAL;
        return switch (type.toUpperCase()) {
            case "ALLOCATED", "ASSOCIATED", "CREATED" -> AppTheme.SUCCESS;
            case "RELEASED", "DISASSOCIATED", "DELETED", "BLACKLISTED" -> AppTheme.DANGER;
            case "PTR_SET", "PTR_RESET", "UPDATED" -> AppTheme.PRIMARY;
            case "RENEWED" -> AppTheme.ACCENT;
            default -> AppTheme.NEUTRAL;
        };
    }

    private FontAwesomeSolid getEventIcon(String type) {
        if (type == null) return FontAwesomeSolid.CIRCLE;
        return switch (type.toUpperCase()) {
            case "ALLOCATED" -> FontAwesomeSolid.PLUS_CIRCLE;
            case "RELEASED" -> FontAwesomeSolid.MINUS_CIRCLE;
            case "ASSOCIATED" -> FontAwesomeSolid.LINK;
            case "DISASSOCIATED" -> FontAwesomeSolid.UNLINK;
            case "PTR_SET" -> FontAwesomeSolid.EXCHANGE_ALT;
            case "PTR_RESET" -> FontAwesomeSolid.UNDO;
            case "BLACKLISTED" -> FontAwesomeSolid.BAN;
            case "RENEWED" -> FontAwesomeSolid.SYNC;
            default -> FontAwesomeSolid.CIRCLE;
        };
    }

    private FontIcon createTabIcon(FontAwesomeSolid icon) {
        FontIcon fi = new FontIcon(icon);
        fi.setIconSize(14);
        fi.setIconColor(Color.web(AppTheme.textSecondary()));
        return fi;
    }

    private String reverseIp(String ip) {
        String[] parts = ip.split("\\.");
        return parts[3] + "." + parts[2] + "." + parts[1] + "." + parts[0];
    }

    private String queryDnsTxt(String hostname) {
        try {
            java.util.Hashtable<String, String> env = new java.util.Hashtable<>();
            env.put("java.naming.factory.initial", "com.sun.jndi.dns.DnsContextFactory");
            env.put("java.naming.provider.url", "dns://8.8.8.8");
            env.put("com.sun.jndi.dns.timeout.initial", "3000");
            env.put("com.sun.jndi.dns.timeout.retries", "1");
            javax.naming.directory.DirContext ctx = new javax.naming.directory.InitialDirContext(env);
            javax.naming.directory.Attributes attrs = ctx.getAttributes(hostname, new String[]{"TXT"});
            javax.naming.directory.Attribute txtAttr = attrs.get("TXT");
            ctx.close();
            if (txtAttr != null && txtAttr.size() > 0) return txtAttr.get(0).toString().replace("\"", "");
        } catch (Exception e) { /* not found */ }
        return null;
    }

    private VBox createMiniCard(String value, String label, String color, FontAwesomeSolid iconType) {
        VBox card = new VBox(4);
        card.setAlignment(Pos.CENTER);
        card.setPadding(new Insets(12, 20, 12, 20));
        card.setStyle("-fx-background-color: " + color + "10; -fx-background-radius: 10; " +
            "-fx-border-color: " + color + "30; -fx-border-radius: 10;");
        card.setMinWidth(120);

        FontIcon ic = new FontIcon(iconType);
        ic.setIconSize(16);
        ic.setIconColor(Color.web(color));

        Label val = new Label(value);
        val.setStyle("-fx-font-size: 22px; -fx-font-weight: 700; -fx-text-fill: " + color + ";"); // dynamic color

        Label lbl = new Label(label);
        lbl.getStyleClass().add("label-helper");

        card.getChildren().addAll(ic, val, lbl);
        return card;
    }

    private Button createQuickAction(String text, FontAwesomeSolid iconType, Runnable action) {
        Button btn = new Button(text);
        FontIcon ic = new FontIcon(iconType);
        ic.setIconSize(12);
        ic.setIconColor(Color.web(AppTheme.textSecondary()));
        btn.setGraphic(ic);
        btn.getStyleClass().addAll("button", "button-ghost", "button-sm");
        btn.setOnAction(e -> action.run());
        return btn;
    }

    private HBox createCopyableRow(String label, String value) {
        HBox row = new HBox(8);
        row.setAlignment(Pos.CENTER_LEFT);
        Label l = new Label(label);
        l.getStyleClass().add("label-form-field");
        l.setMinWidth(120);
        Label v = new Label(value != null ? value : "N/A");
        v.getStyleClass().add("label-body");
        v.setWrapText(true);
        if (value != null && (value.matches(".*\\d+\\.\\d+\\.\\d+\\.\\d+.*") || value.startsWith("i-") || value.startsWith("eipalloc"))) {
            v.getStyleClass().add("mono");
        }
        HBox.setHgrow(v, Priority.ALWAYS);

        Button copyBtn = new Button();
        FontIcon copyIcon = new FontIcon(FontAwesomeSolid.COPY);
        copyIcon.setIconSize(11);
        copyIcon.setIconColor(Color.web(AppTheme.textTertiary()));
        copyBtn.setGraphic(copyIcon);
        copyBtn.getStyleClass().addAll("button", "button-ghost", "button-icon");
        copyBtn.setVisible(false);
        copyBtn.setOnAction(e -> copyToClipboard(value));

        row.setOnMouseEntered(e -> copyBtn.setVisible(true));
        row.setOnMouseExited(e -> copyBtn.setVisible(false));

        row.getChildren().addAll(l, v, copyBtn);
        return row;
    }

    private void copyToClipboard(String text) {
        if (text != null && !text.isEmpty()) {
            javafx.scene.input.Clipboard clipboard = javafx.scene.input.Clipboard.getSystemClipboard();
            javafx.scene.input.ClipboardContent cc = new javafx.scene.input.ClipboardContent();
            cc.putString(text);
            clipboard.setContent(cc);
            ToastNotification.info("Copied: " + text);
        }
    }
}
