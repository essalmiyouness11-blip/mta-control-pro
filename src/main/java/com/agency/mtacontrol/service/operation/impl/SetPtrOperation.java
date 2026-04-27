package com.agency.mtacontrol.service.operation.impl;

import com.agency.mtacontrol.service.cloud.AWSSessionManager;
import com.agency.mtacontrol.service.dns.SetPtrOrchestrator;
import com.agency.mtacontrol.service.dns.SetPtrOrchestrator.GroupInput;
import com.agency.mtacontrol.service.dns.SetPtrOrchestrator.GroupOutcome;
import com.agency.mtacontrol.service.dns.SetPtrOrchestrator.GroupStatus;
import com.agency.mtacontrol.service.dns.SetPtrOrchestrator.IpOutcome;
import com.agency.mtacontrol.service.dns.SetPtrOrchestrator.Level;
import com.agency.mtacontrol.service.dns.SetPtrOrchestrator.PhaseEvent;
import com.agency.mtacontrol.service.job.JobContext;
import com.agency.mtacontrol.service.operation.ExecutionState;
import com.agency.mtacontrol.service.operation.Operation;
import com.agency.mtacontrol.service.operation.OperationMetadata;
import com.agency.mtacontrol.service.operation.Phase;
import com.agency.mtacontrol.service.operation.Plan;
import com.agency.mtacontrol.service.operation.Target;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * First-class {@link Operation} replacement for {@code SetPtrDialog} +
 * {@code SetPtrExecutionDialog}. Delegates the real work to
 * {@link SetPtrOrchestrator} (the headless extract of the old dialog's
 * orchestrator) and exposes a grouped, live-updating PTR view through the
 * unified runner.
 *
 * <h2>Slot usage</h2>
 * <ul>
 *   <li><b>{@code wantsSplitBody = false}</b> — replaces the default target
 *       table with a custom <em>grouped</em> view (one expandable section per
 *       PTR group). The log moves into the runner's drawer.</li>
 *   <li><b>Custom artifact pane</b> — the grouped view itself, built in
 *       {@link #buildArtifactPane(ExecutionState)} and driven by live
 *       {@link GroupViewModel} observables.</li>
 *   <li><b>Result pane</b> — terminal summary with per-group counts.</li>
 * </ul>
 */
public class SetPtrOperation
        implements Operation<SetPtrOperation.Input, SetPtrOperation.Result> {

    public static class Input {
        public List<GroupInput> groups = List.of();
        public int propagationDelaySeconds = 30;
        public int maxConcurrent = 5;
        public AWSSessionManager awsSessionManager;
    }

    public static class Result {
        public SetPtrOrchestrator.Result orchestratorResult;
        public int groupsCompleted;
        public int groupsFailed;
        public int totalIps;
        public int ptrSet;
        public int ptrFailed;
    }

    /** Per-group view-model rendered by the custom grouped table. */
    public static class GroupViewModel {
        public final String name;
        public final javafx.beans.property.StringProperty status =
                new javafx.beans.property.SimpleStringProperty("QUEUED");
        public final javafx.beans.property.StringProperty phaseLabel =
                new javafx.beans.property.SimpleStringProperty("Queued");
        public final javafx.beans.property.DoubleProperty progress =
                new javafx.beans.property.SimpleDoubleProperty(0.0);
        public final ObservableList<IpRow> ips = FXCollections.observableArrayList();
        public GroupViewModel(String name) { this.name = name; }
    }

    /** Per-IP row in a group — bound to the nested IP table. */
    public static class IpRow {
        public final String publicIp;
        public final javafx.beans.property.StringProperty hostname =
                new javafx.beans.property.SimpleStringProperty("");
        public final javafx.beans.property.StringProperty dnsStatus =
                new javafx.beans.property.SimpleStringProperty("PENDING");
        public final javafx.beans.property.StringProperty ptrStatus =
                new javafx.beans.property.SimpleStringProperty("PENDING");
        public final javafx.beans.property.StringProperty error =
                new javafx.beans.property.SimpleStringProperty("");
        public IpRow(String publicIp) { this.publicIp = publicIp; }
    }

    // View-model state is held on the operation instance so buildArtifactPane
    // and execute() share it. This is acceptable because each OperationRunnerView
    // builds its own SetPtrOperation instance.
    private final ObservableList<GroupViewModel> viewGroups = FXCollections.observableArrayList();
    private final Map<String, GroupViewModel> viewByName = new HashMap<>();
    private final Map<String, Map<String, IpRow>> rowByGroupAndIp = new HashMap<>();

    // ==================== Metadata / phases / targets ====================

    @Override
    public OperationMetadata getMetadata() {
        return OperationMetadata.builder()
                .title("Set PTR records")
                .description("Publish forward A records and set AWS reverse DNS for grouped Elastic IPs.")
                .category("dns")
                .icon(FontAwesomeSolid.TAGS)
                .danger(OperationMetadata.Danger.CAUTION)
                .actionLabel("Set PTR")
                .planLabel("Preview")
                .build();
    }

    @Override
    public List<Phase> getPhases() {
        return List.of(
                Phase.of("Domain",      "DNS domain setup",          FontAwesomeSolid.GLOBE),
                Phase.of("A Records",   "Publish forward A records", FontAwesomeSolid.SERVER),
                Phase.of("Propagate",   "Wait for DNS propagation",  FontAwesomeSolid.HOURGLASS_HALF),
                Phase.of("Verify",      "Resolve against resolvers", FontAwesomeSolid.CHECK_DOUBLE),
                Phase.of("AWS PTR",     "Set reverse DNS on EIPs",   FontAwesomeSolid.TAGS));
    }

    @Override
    public List<Target> getTargets(Input input) {
        // One high-level target per group. Per-IP rows live inside the
        // custom artifact pane (since wantsSplitBody=false), not on the
        // runner's default target list.
        if (input == null || input.groups == null) return List.of();
        List<Target> out = new ArrayList<>(input.groups.size());
        for (GroupInput g : input.groups) {
            int count = g.ips != null ? g.ips.size() : 0;
            out.add(Target.of(g.name, g.name, count + " IP(s) · " + safeDomain(g), g));
        }
        return out;
    }

    private String safeDomain(GroupInput g) {
        if (g.manualDomain && g.manualDomainValue != null) return g.manualDomainValue;
        if (g.createNewDomain && g.newDomainName != null) return g.newDomainName + ".dedyn.io";
        return g.dnsDomain != null ? g.dnsDomain : "—";
    }

    @Override
    public boolean wantsSplitBody() { return false; }

    @Override
    public Plan plan(Input input, JobContext ctx) {
        int ipTotal = input.groups.stream()
                .mapToInt(g -> g.ips != null ? g.ips.size() : 0).sum();
        Plan.Builder b = Plan.builder()
                .summary("Set PTR on " + ipTotal + " IP(s) across " + input.groups.size() + " group(s)")
                .estimatedTime(Duration.ofSeconds(Math.max(30, ipTotal * 2L + input.propagationDelaySeconds)));
        for (GroupInput g : input.groups) {
            b.addItem(g.name + "  →  " + g.providerType + " / " + safeDomain(g)
                    + "  (" + (g.ips != null ? g.ips.size() : 0) + " IP(s)"
                    + (g.useWildcard ? ", wildcard" : "")
                    + (g.manualDomain ? ", manual domain" : "")
                    + ")");
        }
        if (input.propagationDelaySeconds > 0) {
            b.addItem("Wait " + input.propagationDelaySeconds + "s for DNS propagation before PTR");
        }
        b.addWarning("AWS ModifyAddressAttribute calls are rate-limited — large batches may queue");
        return b.build();
    }

    // ==================== Execute ====================

    @Override
    public Result execute(Input input, JobContext ctx) throws Exception {
        ExecutionState s = ctx.getState();
        Result result = new Result();
        long startedAt = System.currentTimeMillis();

        // Seed the view-model so the artifact pane shows the groups + IPs as
        // soon as the runner binds, before the orchestrator actually starts.
        seedViewModel(input);

        SetPtrOrchestrator orchestrator = new SetPtrOrchestrator(
                input.awsSessionManager, input.propagationDelaySeconds, input.maxConcurrent);

        SetPtrOrchestrator.ProgressCallback cb = new SetPtrOrchestrator.ProgressCallback() {
            @Override public void onMessage(Level level, String message) {
                // Cooperative pause/cancel between orchestrator log emissions.
                try { ctx.awaitResume(); ctx.checkCancelled(); }
                catch (com.agency.mtacontrol.service.job.CancelledException ce) { throw ce; }
                switch (level) {
                    case SUCCESS -> s.logSuccess(message);
                    case WARN    -> s.logWarn(message);
                    case ERROR   -> s.logError(message);
                    default       -> s.logInfo(message);
                }
            }

            @Override public void onGroupPhase(String groupName, int phaseIndex,
                                                 String phaseName, PhaseEvent event) {
                // Advance the runner's stepper on the max phase seen across
                // all groups — groups run in parallel, so the global stepper
                // moves as the frontmost group does.
                if (event == PhaseEvent.START) {
                    s.setCurrentPhase(phaseIndex);
                }
            }

            @Override public void onGroupStatus(String groupName, GroupStatus status,
                                                  String phaseLabel, double progressPct) {
                GroupViewModel vm = viewByName.get(groupName);
                if (vm != null) {
                    Platform.runLater(() -> {
                        vm.status.set(status.name());
                        vm.phaseLabel.set(phaseLabel != null ? phaseLabel : "");
                        vm.progress.set(Math.max(0, Math.min(1.0, progressPct / 100.0)));
                    });
                }
                // Also fan to the corresponding runner Target so the action
                // bar's Retry-Failed + stats counters work correctly.
                Target t = s.findTarget(groupName);
                if (t != null) {
                    switch (status) {
                        case QUEUED -> { /* no-op */ }
                        case DNS_SETUP, DNS_RECORDS, PROPAGATING, VERIFYING_DNS, SETTING_PTR ->
                                t.markRunning(phaseLabel);
                        case COMPLETED -> {
                            t.markSuccess(phaseLabel);
                            // Increment the runner-view "✓ ✗ ⊘" counter pill
                            // so it stops contradicting the result footer.
                            s.incrementSuccess();
                        }
                        case FAILED -> {
                            t.markFailed(phaseLabel);
                            s.incrementFailed();
                        }
                        case SKIPPED -> {
                            t.markSkipped(phaseLabel);
                            s.incrementSkipped();
                        }
                    }
                }
            }

            @Override public void onIpEvent(String groupName, IpOutcome ip) {
                Map<String, IpRow> byIp = rowByGroupAndIp.get(groupName);
                if (byIp == null) return;
                IpRow row = byIp.get(ip.publicIp);
                if (row == null) return;
                Platform.runLater(() -> {
                    row.hostname.set(ip.hostname != null ? ip.hostname : "");
                    row.dnsStatus.set(ip.dnsStatus != null ? ip.dnsStatus.name() : "PENDING");
                    row.ptrStatus.set(ip.ptrStatus != null ? ip.ptrStatus.name() : "PENDING");
                    row.error.set(ip.error != null ? ip.error : "");
                });
            }
        };

        // Cancellation hook: route JobContext cancel into orchestrator stop.
        // The orchestrator is cooperative — it polls stopRequested at each
        // natural breakpoint.
        Thread cancelWatcher = new Thread(() -> {
            try {
                while (!Thread.currentThread().isInterrupted()) {
                    if (ctx.isCancelled()) { orchestrator.requestStop(); return; }
                    Thread.sleep(500);
                }
            } catch (InterruptedException ignored) { /* shutting down */ }
        }, "setptr-cancel-watch");
        cancelWatcher.setDaemon(true);
        cancelWatcher.start();

        try {
            SetPtrOrchestrator.Result orchRes = orchestrator.execute(input.groups, cb);
            result.orchestratorResult = orchRes;
            for (GroupOutcome o : orchRes.groups) {
                result.totalIps += o.totalIps;
                result.ptrSet += o.ptrSet;
                result.ptrFailed += o.ptrFailed;
                if (o.status == GroupStatus.COMPLETED) result.groupsCompleted++;
                else if (o.status == GroupStatus.FAILED) result.groupsFailed++;
            }
        } finally {
            cancelWatcher.interrupt();
        }

        s.logSuccess("PTR setup complete: " + result.groupsCompleted + " / "
                + input.groups.size() + " group(s), " + result.ptrSet + " / "
                + result.totalIps + " PTR record(s)");
        writeOperationAudit(input, result, startedAt);
        return result;
    }

    /** Record PTR set in OperationAuditLog with target IPs for resource-level search. */
    private void writeOperationAudit(Input input, Result result, long startedAt) {
        try {
            java.util.List<String> ips = new java.util.ArrayList<>();
            java.util.Set<String> domains = new java.util.LinkedHashSet<>();
            if (input != null && input.groups != null) {
                for (var g : input.groups) {
                    if (g.ips != null) {
                        for (var ip : g.ips) {
                            if (ip != null && ip.getPublicIp() != null) ips.add(ip.getPublicIp());
                        }
                    }
                    if (g.dnsDomain != null) domains.add(g.dnsDomain);
                }
            }
            long duration = System.currentTimeMillis() - startedAt;
            String status = result.groupsFailed > 0 && result.groupsCompleted == 0 ? "FAILURE"
                    : result.groupsFailed > 0 ? "PARTIAL" : "SUCCESS";
            String summary = "Set PTR on " + result.ptrSet + "/" + result.totalIps
                    + " IP(s) across " + result.groupsCompleted + "/" + (input == null ? 0 : input.groups.size())
                    + " group(s)";
            java.util.Map<String, Object> params = new java.util.HashMap<>();
            params.put("domains", new java.util.ArrayList<>(domains));
            if (input != null) params.put("maxConcurrent", input.maxConcurrent);
            com.agency.mtacontrol.service.OperationAuditLog.getInstance().log(
                    "Set PTR",
                    "Set PTR for " + ips.size() + " IP(s)",
                    status, duration,
                    null, ips, params, summary, null);
        } catch (Exception ignored) { /* audit must not break op */ }
    }

    private void seedViewModel(Input input) {
        viewGroups.clear();
        viewByName.clear();
        rowByGroupAndIp.clear();
        for (GroupInput g : input.groups) {
            GroupViewModel vm = new GroupViewModel(g.name);
            viewGroups.add(vm);
            viewByName.put(g.name, vm);
            Map<String, IpRow> byIp = new HashMap<>();
            if (g.ips != null) {
                for (int i = 0; i < g.ips.size(); i++) {
                    var ip = g.ips.get(i);
                    IpRow row = new IpRow(ip.getPublicIp());
                    vm.ips.add(row);
                    byIp.put(ip.getPublicIp(), row);
                }
            }
            rowByGroupAndIp.put(g.name, byIp);
        }
    }

    // ==================== Slot panes ====================

    @Override
    public Node buildInputPane(Input initialInput, java.util.function.Consumer<Input> onInputChanged) {
        if (initialInput == null || initialInput.groups == null || initialInput.groups.isEmpty()) return null;
        int totalIps = 0;
        for (GroupInput g : initialInput.groups) {
            totalIps += g.ips != null ? g.ips.size() : 0;
        }
        VBox card = new VBox(4);
        Label title = new Label("PTR setup");
        title.setStyle("-fx-font-weight: 700;");
        Label summary = new Label(initialInput.groups.size() + " group(s) · " + totalIps + " IP(s)  ·  Propagation wait "
                + initialInput.propagationDelaySeconds + "s");
        summary.getStyleClass().add("label-helper");
        card.getChildren().addAll(title, summary);
        return card;
    }

    @Override
    public Node buildArtifactPane(ExecutionState state) {
        // Custom grouped view: one section per group, each with a header
        // (status badge + phase label + progress bar) and a nested IP table.
        VBox groupsPane = new VBox(10);
        groupsPane.setPadding(new Insets(6, 0, 6, 0));
        VBox.setVgrow(groupsPane, Priority.ALWAYS);

        // Build each group's section once at bind time. Since execute() seeds
        // the view-model before the orchestrator runs, the view-model list is
        // already populated when bindState() triggers this method… unless
        // bindState() runs before execute() (which is the normal case for the
        // runner!). So instead of reading viewGroups directly, we listen for
        // additions and render on the fly.
        ObservableList<Node> children = groupsPane.getChildren();
        viewGroups.addListener((javafx.collections.ListChangeListener<GroupViewModel>) change -> {
            Platform.runLater(() -> {
                while (change.next()) {
                    for (GroupViewModel vm : change.getAddedSubList()) {
                        children.add(buildGroupSection(vm));
                    }
                    if (change.wasRemoved()) {
                        // Full clears only — rebuild from the view-model.
                        if (viewGroups.isEmpty()) children.clear();
                    }
                }
            });
        });

        // If execute() already populated the view-model (e.g. history replay)
        // render immediately without waiting for the listener.
        for (GroupViewModel vm : viewGroups) {
            children.add(buildGroupSection(vm));
        }

        javafx.scene.control.ScrollPane scroll = new javafx.scene.control.ScrollPane(groupsPane);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("scroll-transparent");
        VBox.setVgrow(scroll, Priority.ALWAYS);
        return scroll;
    }

    private Node buildGroupSection(GroupViewModel vm) {
        VBox section = new VBox(6);
        section.setPadding(new Insets(10, 12, 10, 12));
        section.getStyleClass().add("setptr-group-section");
        section.setStyle("-fx-background-color: #F8FAFC; -fx-background-radius: 6; "
                + "-fx-border-color: #E2E8F0; -fx-border-radius: 6;");

        // Header
        HBox header = new HBox(10);
        header.setAlignment(Pos.CENTER_LEFT);
        FontIcon icon = new FontIcon(FontAwesomeSolid.TAGS);
        icon.setIconSize(13);
        Label name = new Label(vm.name);
        name.setStyle("-fx-font-weight: 700; -fx-font-size: 13px;");
        Label phase = new Label();
        phase.textProperty().bind(vm.phaseLabel);
        phase.getStyleClass().add("label-helper");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Label status = new Label();
        status.textProperty().bind(vm.status);
        status.setStyle("-fx-font-weight: 700; -fx-font-size: 10px; -fx-padding: 2 8; "
                + "-fx-background-color: #E0E7FF; -fx-text-fill: #3730A3; -fx-background-radius: 10;");
        header.getChildren().addAll(icon, name, phase, spacer, status);

        // Progress bar
        javafx.scene.control.ProgressBar pb = new javafx.scene.control.ProgressBar();
        pb.progressProperty().bind(vm.progress);
        pb.setPrefHeight(4);
        pb.setMaxWidth(Double.MAX_VALUE);

        // Nested IP table
        TableView<IpRow> table = new TableView<>(vm.ips);
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setPrefHeight(Math.min(240, 30 + vm.ips.size() * 24));

        TableColumn<IpRow, String> ipCol = new TableColumn<>("Public IP");
        ipCol.setCellValueFactory(c -> new javafx.beans.property.SimpleStringProperty(c.getValue().publicIp));
        ipCol.setPrefWidth(130);

        TableColumn<IpRow, String> hostCol = new TableColumn<>("Hostname");
        hostCol.setCellValueFactory(c -> c.getValue().hostname);

        TableColumn<IpRow, String> dnsCol = new TableColumn<>("DNS");
        dnsCol.setCellValueFactory(c -> c.getValue().dnsStatus);
        dnsCol.setPrefWidth(80);
        dnsCol.setCellFactory(col -> statusCell());

        TableColumn<IpRow, String> ptrCol = new TableColumn<>("PTR");
        ptrCol.setCellValueFactory(c -> c.getValue().ptrStatus);
        ptrCol.setPrefWidth(80);
        ptrCol.setCellFactory(col -> statusCell());

        TableColumn<IpRow, String> errCol = new TableColumn<>("Error");
        errCol.setCellValueFactory(c -> c.getValue().error);

        @SuppressWarnings("unchecked")
        TableColumn<IpRow, String>[] cols = new TableColumn[]{ipCol, hostCol, dnsCol, ptrCol, errCol};
        table.getColumns().addAll(cols);

        section.getChildren().addAll(header, pb, table);
        return section;
    }

    private static TableCell<IpRow, String> statusCell() {
        return new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) { setText(null); setStyle(""); return; }
                setText(item);
                setStyle(switch (item) {
                    case "CREATED", "SET" -> "-fx-text-fill: #166534; -fx-font-weight: 700;";
                    case "FAILED"         -> "-fx-text-fill: #B91C1C; -fx-font-weight: 700;";
                    case "SKIPPED"        -> "-fx-text-fill: #64748B;";
                    case "PENDING"        -> "-fx-text-fill: #94A3B8;";
                    default                -> "";
                });
            }
        };
    }

    @Override
    public Node buildResultPane(Result result) {
        if (result == null) return null;
        VBox card = new VBox(4);
        Label header = new Label(result.groupsFailed == 0 ? "PTR setup complete" : "PTR setup partial");
        header.setStyle("-fx-font-weight: 700; -fx-font-size: 13px; -fx-text-fill: "
                + (result.groupsFailed == 0 ? "#166534" : "#B45309") + ";");
        Label counts = new Label(
                "Groups: " + result.groupsCompleted + " / " + (result.groupsCompleted + result.groupsFailed)
                + "    PTR: " + result.ptrSet + " / " + result.totalIps
                + (result.ptrFailed > 0 ? "  (" + result.ptrFailed + " failed)" : ""));
        counts.getStyleClass().add("label-helper");
        card.getChildren().addAll(header, counts);
        return card;
    }

    @Override
    public String renderSummary(Result result) {
        if (result == null) return "PTR setup complete";
        return "PTR set: " + result.ptrSet + " / " + result.totalIps
                + " across " + result.groupsCompleted + " group(s)"
                + (result.ptrFailed > 0 ? ", " + result.ptrFailed + " failed" : "");
    }
}
