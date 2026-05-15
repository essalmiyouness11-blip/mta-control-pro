package com.agency.mtacontrol.service.dns;

import com.agency.mtacontrol.model.Credentials;
import com.agency.mtacontrol.model.IpAllocation;
import com.agency.mtacontrol.service.ErrorSuggestionEngine;
import com.agency.mtacontrol.service.ThreadPoolManager;
import com.agency.mtacontrol.service.cloud.AWSClientFactory;
import com.agency.mtacontrol.service.cloud.AWSNetworkService;
import com.agency.mtacontrol.service.cloud.AWSSessionManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Headless PTR-setup orchestrator extracted from {@code SetPtrExecutionDialog}.
 * Reproduces the dialog's two-phase pipeline (DNS setup + AWS PTR) without any
 * JavaFX coupling so the flow can run inside
 * {@link com.agency.mtacontrol.service.operation.view.OperationRunnerView}
 * via a delegating {@code SetPtrOperation}.
 *
 * <h2>Pipeline</h2>
 * <ol>
 *   <li><b>Phase 1 (parallel per group)</b> — DNS setup: optional domain
 *       creation, A-record publishing (bulk → chunked → individual fallback),
 *       propagation wait, multi-resolver verification.</li>
 *   <li><b>Phase 2 (parallel per group)</b> — AWS PTR: set reverse DNS on
 *       each allocation via {@code EC2 ModifyAddressAttribute}, with
 *       per-operation rate limiting.</li>
 * </ol>
 *
 * <h2>Control</h2>
 * Cooperative stop/pause via {@link #requestStop()} / {@link #pause()} /
 * {@link #resume()}. Loops consult the flags at every natural breakpoint.
 * Workers acquire {@link #dnsRateLimiter} (for DeSec batching) and
 * {@link #awsRateLimiter} (for AWS ModifyAddress quotas) before calling
 * providers.
 */
public class SetPtrOrchestrator {

    private static final Logger log = LoggerFactory.getLogger(SetPtrOrchestrator.class);

    // ==================== Public API types ====================

    public enum Level { INFO, SUCCESS, WARN, ERROR }

    public enum GroupStatus {
        QUEUED, DNS_SETUP, DNS_RECORDS, PROPAGATING, VERIFYING_DNS,
        SETTING_PTR, COMPLETED, FAILED, SKIPPED
    }

    public enum DnsStatus { PENDING, CREATED, FAILED, SKIPPED }

    public enum PtrStatus { PENDING, SET, FAILED, SKIPPED }

    /** Input payload for a single PTR group — detangled from the UI's {@code PtrGroupConfig}. */
    public static class GroupInput {
        public String name;
        /** Provider type string: {@code DESEC}, {@code CLOUDFLARE}, {@code NAMECHEAP}, {@code GODADDY}. */
        public String providerType;
        public String pattern = "mail-{ip_last}";
        public int startIndex = 1;
        public String dnsDomain;
        public Credentials credentials;
        public boolean useWildcard = false;
        public boolean manualDomain = false;
        public String manualDomainValue = "";
        public boolean createNewDomain = false;
        public String newDomainName;
        public List<IpAllocation> ips = new ArrayList<>();
    }

    /** Single-IP row in the final orchestrator result. */
    public static class IpOutcome {
        public String publicIp;
        public String allocationId;
        public String hostname;
        public DnsStatus dnsStatus = DnsStatus.PENDING;
        public PtrStatus ptrStatus = PtrStatus.PENDING;
        public String error;
    }

    /** Aggregate result for one group. */
    public static class GroupOutcome {
        public String groupName;
        public String fullDomain;
        public GroupStatus status = GroupStatus.QUEUED;
        public int totalIps;
        public int dnsCreated;
        public int dnsFailed;
        public int ptrSet;
        public int ptrFailed;
        public List<IpOutcome> ips = new ArrayList<>();
    }

    /** Top-level result across every group. */
    public static class Result {
        public List<GroupOutcome> groups = new ArrayList<>();
        public boolean success;
        public boolean stopped;
    }

    /**
     * Callback surface. The orchestrator invokes these as work progresses —
     * all calls may come from worker threads, implementations must marshal
     * to their own UI thread if needed.
     */
    public interface ProgressCallback {
        void onMessage(Level level, String message);

        /**
         * Group-level phase transition. Phases are (in order):
         * {@code 0=DomainSetup, 1=DnsARecords, 2=Propagation, 3=Verify, 4=AwsPtr}.
         */
        void onGroupPhase(String groupName, int phaseIndex, String phaseName, PhaseEvent event);

        /** High-level group-status update (drives a group-status badge/table row). */
        void onGroupStatus(String groupName, GroupStatus status, String phaseLabel, double progressPct);

        /** Per-IP event — status/hostname/error updates land on the IP table. */
        void onIpEvent(String groupName, IpOutcome ip);
    }

    public enum PhaseEvent { START, COMPLETE, FAILED, SKIPPED }

    // ==================== State ====================

    private final AWSSessionManager awsSessionManager;
    private final int propagationDelaySeconds;
    private final int maxConcurrent;

    private final Semaphore awsRateLimiter;
    private final Semaphore dnsRateLimiter = new Semaphore(3);
    private volatile boolean stopRequested = false;
    private volatile boolean paused = false;
    private final Object pauseLock = new Object();

    public SetPtrOrchestrator(AWSSessionManager awsSessionManager,
                                int propagationDelaySeconds,
                                int maxConcurrent) {
        this.awsSessionManager = awsSessionManager;
        this.propagationDelaySeconds = propagationDelaySeconds;
        this.maxConcurrent = Math.max(1, maxConcurrent);
        this.awsRateLimiter = new Semaphore(this.maxConcurrent);
    }

    // ==================== Public control ====================

    public void requestStop() {
        stopRequested = true;
        paused = false;
        synchronized (pauseLock) { pauseLock.notifyAll(); }
    }

    public void pause() {
        paused = true;
    }

    public void resume() {
        paused = false;
        synchronized (pauseLock) { pauseLock.notifyAll(); }
    }

    public boolean isStopRequested() { return stopRequested; }

    public boolean isPaused() { return paused; }

    // ==================== Execute ====================

    /**
     * Run the full PTR-setup pipeline. Blocks until all groups finish or
     * {@link #requestStop()} is called.
     */
    public Result execute(List<GroupInput> groups, ProgressCallback callback) {
        Result result = new Result();
        if (groups == null || groups.isEmpty()) {
            result.success = true;
            return result;
        }

        // Seed outcomes + initial per-IP rows so the caller's table has every
        // IP visible as QUEUED before any work starts.
        List<GroupState> workingGroups = new ArrayList<>();
        for (GroupInput g : groups) {
            GroupOutcome out = new GroupOutcome();
            out.groupName = g.name;
            out.fullDomain = resolveFullDomain(g);
            out.totalIps = g.ips != null ? g.ips.size() : 0;
            for (int i = 0; g.ips != null && i < g.ips.size(); i++) {
                IpAllocation ip = g.ips.get(i);
                IpOutcome ipo = new IpOutcome();
                ipo.publicIp = ip.getPublicIp();
                ipo.allocationId = ip.getAllocationId();
                ipo.hostname = generateHostname(ip.getPublicIp(), g.pattern,
                        out.fullDomain, g.startIndex + i);
                out.ips.add(ipo);
                callback.onIpEvent(g.name, ipo);
            }
            result.groups.add(out);
            workingGroups.add(new GroupState(g, out));
            callback.onGroupStatus(g.name, GroupStatus.QUEUED, "Queued", 0);
        }

        // ─── PHASE A: DNS setup, all groups in parallel ───
        callback.onMessage(Level.INFO, "Phase 1: DNS setup for " + workingGroups.size() + " group(s) in parallel");
        ExecutorService dnsExecutor = ThreadPoolManager.get().ioPool();
        List<Future<?>> dnsFutures = new ArrayList<>();
        for (GroupState gs : workingGroups) {
            dnsFutures.add(dnsExecutor.submit(() -> {
                if (stopRequested) return;
                checkPause();
                if (stopRequested) return;
                processGroupDns(gs, callback);
            }));
        }
        awaitAll(dnsFutures, 120, "DNS phase");
        if (stopRequested) {
            result.stopped = true;
            result.success = false;
            return result;
        }

        // ─── PHASE B: AWS PTR, all groups in parallel ───
        // Guard: if no AWSSessionManager was provided (e.g. unit tests), skip PTR entirely.
        if (awsSessionManager == null) {
            callback.onMessage(Level.WARN, "No AWS session — skipping PTR phase");
            for (GroupState gs : workingGroups) {
                if (gs.outcome.status != GroupStatus.FAILED) {
                    gs.outcome.status = GroupStatus.COMPLETED;
                    callback.onGroupStatus(gs.input.name, GroupStatus.COMPLETED, "PTR skipped (no session)", 100);
                }
            }
        } else {
        callback.onMessage(Level.INFO, "Phase 2: Setting AWS PTR records for " + workingGroups.size() + " group(s)");
        AWSNetworkService networkService = new AWSNetworkService(new AWSClientFactory(awsSessionManager));
        ExecutorService ptrExecutor = ThreadPoolManager.get().ioPool();
        List<Future<?>> ptrFutures = new ArrayList<>();
        for (GroupState gs : workingGroups) {
            if (gs.outcome.status == GroupStatus.FAILED) continue;
            ptrFutures.add(ptrExecutor.submit(() -> {
                if (stopRequested) return;
                checkPause();
                if (stopRequested) return;
                processGroupPtr(gs, networkService, callback);
            }));
        }
        awaitAll(ptrFutures, 120, "PTR phase");
        } // end else (awsSessionManager != null)

        // Final aggregate.
        int successGroups = 0, failedGroups = 0;
        for (GroupState gs : workingGroups) {
            GroupOutcome o = gs.outcome;
            if (o.status == GroupStatus.COMPLETED) successGroups++;
            else if (o.status == GroupStatus.FAILED) failedGroups++;
        }
        result.success = failedGroups == 0 && successGroups > 0;
        result.stopped = stopRequested;
        return result;
    }

    // ==================== Phase 1: DNS ====================

    private void processGroupDns(GroupState gs, ProgressCallback cb) {
        GroupInput g = gs.input;
        GroupOutcome out = gs.outcome;
        String name = g.name;
        String fullDomain = out.fullDomain;

        cb.onMessage(Level.INFO, "[" + name + "] " + g.ips.size() + " IP(s) on " + fullDomain);

        try {
            if (g.manualDomain || g.credentials == null) {
                cb.onMessage(Level.INFO, "[" + name + "] Manual domain — skipping DNS setup");
                for (IpOutcome ip : out.ips) {
                    ip.dnsStatus = DnsStatus.SKIPPED;
                    cb.onIpEvent(name, ip);
                }
                cb.onGroupPhase(name, 0, "Domain setup", PhaseEvent.SKIPPED);
                cb.onGroupPhase(name, 1, "A records",    PhaseEvent.SKIPPED);
                cb.onGroupPhase(name, 2, "Propagation",  PhaseEvent.SKIPPED);
                cb.onGroupPhase(name, 3, "Verify",       PhaseEvent.SKIPPED);
                cb.onGroupStatus(name, GroupStatus.DNS_RECORDS, "DNS skipped", 50);
                return;
            }

            // ---- Phase 0: Domain setup ----
            cb.onGroupPhase(name, 0, "Domain setup", PhaseEvent.START);
            cb.onGroupStatus(name, GroupStatus.DNS_SETUP, "Domain setup", 5);

            DnsProvider dnsProvider = createDnsProvider(g, fullDomain);
            if (dnsProvider == null) {
                cb.onGroupPhase(name, 0, "Domain setup", PhaseEvent.FAILED);
                cb.onMessage(Level.ERROR, "[" + name + "] Unsupported DNS provider: " + g.providerType);
                out.status = GroupStatus.FAILED;
                cb.onGroupStatus(name, GroupStatus.FAILED, "Unsupported provider", 0);
                return;
            }

            try {
                if (dnsProvider.testConnection()) {
                    cb.onMessage(Level.INFO, "[" + name + "] DNS provider connection verified");
                } else {
                    cb.onMessage(Level.WARN, "[" + name + "] DNS provider pre-flight returned false — will attempt anyway");
                }
            } catch (Exception e) {
                cb.onMessage(Level.WARN, "[" + name + "] DNS pre-flight skipped: " + friendly(e));
            }

            if (g.createNewDomain && "DESEC".equals(g.providerType)) {
                if (stopRequested) { markStopped(gs, cb); return; }
                cb.onMessage(Level.INFO, "[" + name + "] Creating domain: " + fullDomain);
                Credentials.DesecCredentials dc = (Credentials.DesecCredentials) g.credentials;
                DesecAccountManager manager = new DesecAccountManager();
                DesecAccountManager.DomainSwitchResult switchResult =
                        manager.switchDomain(dc.getApiToken(), g.newDomainName);
                if (!switchResult.success) {
                    cb.onGroupPhase(name, 0, "Domain setup", PhaseEvent.FAILED);
                    cb.onMessage(Level.ERROR, "[" + name + "] Failed to create domain: " + switchResult.error);
                    out.status = GroupStatus.FAILED;
                    cb.onGroupStatus(name, GroupStatus.FAILED, "Domain creation failed", 0);
                    return;
                }
                cb.onMessage(Level.SUCCESS, "[" + name + "] Domain created: " + fullDomain);
                String domainName = fullDomain.replace(".dedyn.io", "");
                dc.setDomain(domainName);
                dnsProvider = createDnsProvider(g, fullDomain);
                Thread.sleep(2000);
            } else {
                cb.onMessage(Level.INFO, "[" + name + "] Using existing domain: " + fullDomain);
            }
            cb.onGroupPhase(name, 0, "Domain setup", PhaseEvent.COMPLETE);
            cb.onGroupStatus(name, GroupStatus.DNS_SETUP, "Domain ready", 10);

            // ---- Phase 1: A records ----
            cb.onGroupPhase(name, 1, "A records", PhaseEvent.START);
            cb.onGroupStatus(name, GroupStatus.DNS_RECORDS, "Creating A records", 15);
            boolean dnsCreated = g.useWildcard
                    ? createWildcardRecords(gs, dnsProvider, cb)
                    : createIndividualRecords(gs, dnsProvider, cb);
            cb.onGroupPhase(name, 1, "A records",
                    dnsCreated ? PhaseEvent.COMPLETE : PhaseEvent.FAILED);
            cb.onGroupStatus(name, GroupStatus.DNS_RECORDS,
                    dnsCreated ? "A records created" : "A records failed", 35);

            // ---- Phase 2 + 3: Propagation + verify ----
            if (propagationDelaySeconds > 0 && dnsCreated) {
                cb.onGroupPhase(name, 2, "Propagation", PhaseEvent.START);
                cb.onGroupStatus(name, GroupStatus.PROPAGATING, "Propagating…", 35);
                for (int remaining = propagationDelaySeconds; remaining > 0; remaining--) {
                    if (stopRequested) { markStopped(gs, cb); return; }
                    checkPause();
                    int mins = remaining / 60;
                    int secs = remaining % 60;
                    cb.onGroupStatus(name, GroupStatus.PROPAGATING,
                            String.format("Propagation %d:%02d", mins, secs),
                            35.0 + (10.0 * (1.0 - (double) remaining / propagationDelaySeconds)));
                    Thread.sleep(1000);
                }
                cb.onGroupPhase(name, 2, "Propagation", PhaseEvent.COMPLETE);

                cb.onGroupPhase(name, 3, "Verify", PhaseEvent.START);
                cb.onGroupStatus(name, GroupStatus.VERIFYING_DNS, "Verifying DNS", 45);
                verifyDnsPropagation(gs, cb);
                cb.onGroupPhase(name, 3, "Verify", PhaseEvent.COMPLETE);
            } else if (!dnsCreated) {
                cb.onGroupPhase(name, 2, "Propagation", PhaseEvent.SKIPPED);
                cb.onGroupPhase(name, 3, "Verify", PhaseEvent.SKIPPED);
            } else {
                cb.onGroupPhase(name, 2, "Propagation", PhaseEvent.COMPLETE);
                cb.onGroupPhase(name, 3, "Verify", PhaseEvent.COMPLETE);
            }
            cb.onGroupStatus(name, GroupStatus.VERIFYING_DNS, "DNS done — waiting for PTR", 50);

        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            out.status = GroupStatus.FAILED;
            cb.onGroupStatus(g.name, GroupStatus.FAILED, "Interrupted", 0);
        } catch (Exception ex) {
            log.error("Group {} DNS phase failed", g.name, ex);
            out.status = GroupStatus.FAILED;
            cb.onMessage(Level.ERROR, "[" + g.name + "] DNS error: " + friendly(ex));
            cb.onGroupStatus(g.name, GroupStatus.FAILED, "DNS error", 0);
        }
    }

    // ==================== DNS record helpers ====================

    private boolean createWildcardRecords(GroupState gs, DnsProvider dnsProvider, ProgressCallback cb) {
        String name = gs.input.name;
        String fullDomain = gs.outcome.fullDomain;
        List<String> groupIps = new ArrayList<>();
        for (IpOutcome ip : gs.outcome.ips) groupIps.add(ip.publicIp);

        try { dnsProvider.deleteARecord("*"); } catch (Exception e) { /* ok */ }

        cb.onMessage(Level.INFO, "[" + name + "] Creating wildcard *." + fullDomain + " with " + groupIps.size() + " IPs");
        try {
            dnsProvider.setARecords("*", groupIps, 3600);
            for (IpOutcome ip : gs.outcome.ips) {
                ip.dnsStatus = DnsStatus.CREATED;
                cb.onIpEvent(name, ip);
            }
            gs.outcome.dnsCreated = groupIps.size();
            cb.onMessage(Level.SUCCESS, "[" + name + "] Wildcard *." + fullDomain + " created with " + groupIps.size() + " IPs");
            return true;
        } catch (Exception e) {
            String friendlyMsg = friendly(e);
            for (IpOutcome ip : gs.outcome.ips) {
                ip.dnsStatus = DnsStatus.FAILED;
                ip.error = "Wildcard failed: " + friendlyMsg;
                cb.onIpEvent(name, ip);
            }
            gs.outcome.dnsFailed = groupIps.size();
            cb.onMessage(Level.ERROR, "[" + name + "] Wildcard batch failed: " + friendlyMsg);
        }
        return false;
    }

    private boolean createIndividualRecords(GroupState gs, DnsProvider dnsProvider, ProgressCallback cb) {
        String name = gs.input.name;
        String fullDomain = gs.outcome.fullDomain;
        List<IpOutcome> ipResults = gs.outcome.ips;
        boolean isDeSec = dnsProvider instanceof DesecDnsService;

        record IpRecord(String subdomain, IpOutcome result) {}
        List<IpRecord> allRecords = new ArrayList<>();
        for (IpOutcome r : ipResults) {
            String subdomain = extractSubdomain(r.hostname, fullDomain);
            allRecords.add(new IpRecord(subdomain, r));
        }

        int totalRecords = allRecords.size();
        AtomicInteger totalCreated = new AtomicInteger(0);
        AtomicInteger totalFailed = new AtomicInteger(0);

        // ---- Tier 1: full bulk ----
        Map<String, List<String>> batchRecords = new LinkedHashMap<>();
        for (IpRecord rec : allRecords) {
            batchRecords.computeIfAbsent(rec.subdomain(), k -> new ArrayList<>()).add(rec.result().publicIp);
        }
        cb.onMessage(Level.INFO, "[" + name + "] Trying bulk creation of " + totalRecords + " A records");
        try {
            dnsProvider.setARecordsBulk(batchRecords, 3600);
            for (IpOutcome r : ipResults) {
                r.dnsStatus = DnsStatus.CREATED;
                cb.onIpEvent(name, r);
            }
            gs.outcome.dnsCreated = totalRecords;
            cb.onMessage(Level.SUCCESS, "[" + name + "] Bulk created " + totalRecords + " A records");
            return true;
        } catch (Exception batchErr) {
            cb.onMessage(Level.WARN, "[" + name + "] Bulk failed: " + batchErr.getMessage());
        }

        // ---- Tier 2: chunked batches ----
        int chunkSize = 5;
        List<List<IpRecord>> chunks = new ArrayList<>();
        for (int i = 0; i < allRecords.size(); i += chunkSize) {
            chunks.add(allRecords.subList(i, Math.min(i + chunkSize, allRecords.size())));
        }
        List<IpRecord> failedFromChunks = Collections.synchronizedList(new ArrayList<>());
        cb.onMessage(Level.INFO, "[" + name + "] Trying " + chunks.size() + " chunked batches (" + chunkSize + " records each)");

        ExecutorService chunkExecutor = ThreadPoolManager.get().ioPool();
        List<Future<?>> chunkFutures = new ArrayList<>();
        for (List<IpRecord> chunk : chunks) {
            chunkFutures.add(chunkExecutor.submit(() -> {
                if (stopRequested) return;
                if (isDeSec) {
                    try { dnsRateLimiter.acquire(); } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt(); return;
                    }
                }
                Map<String, List<String>> chunkBatch = new LinkedHashMap<>();
                for (IpRecord rec : chunk) {
                    chunkBatch.computeIfAbsent(rec.subdomain(), k -> new ArrayList<>()).add(rec.result().publicIp);
                }
                try {
                    dnsProvider.setARecordsBulk(chunkBatch, 3600);
                    for (IpRecord rec : chunk) {
                        rec.result().dnsStatus = DnsStatus.CREATED;
                        totalCreated.incrementAndGet();
                        cb.onIpEvent(name, rec.result());
                    }
                    cb.onMessage(Level.INFO, "[" + name + "] Chunk OK: " + chunk.size() + " records");
                } catch (Exception e) {
                    failedFromChunks.addAll(chunk);
                    String friendlyMsg = friendly(e);
                    cb.onMessage(Level.WARN, "[" + name + "] Chunk failed (" + chunk.size() + " records): " + friendlyMsg);
                } finally {
                    if (isDeSec) dnsRateLimiter.release();
                }
            }));
        }
        for (Future<?> f : chunkFutures) {
            try { f.get(); } catch (Exception e) { log.warn("Chunk thread error", e); }
        }

        // ---- Tier 3: individual fallback ----
        if (!failedFromChunks.isEmpty()) {
            cb.onMessage(Level.INFO, "[" + name + "] Creating " + failedFromChunks.size() + " remaining records individually");
            ExecutorService individualExecutor = ThreadPoolManager.get().ioPool();
            List<Future<?>> indFutures = new ArrayList<>();
            for (IpRecord rec : failedFromChunks) {
                indFutures.add(individualExecutor.submit(() -> {
                    if (stopRequested) return;
                    checkPause();
                    if (isDeSec) {
                        try { dnsRateLimiter.acquire(); } catch (InterruptedException ie) {
                            Thread.currentThread().interrupt(); return;
                        }
                    }
                    try {
                        dnsProvider.setARecord(rec.subdomain(), rec.result().publicIp, 3600);
                        rec.result().dnsStatus = DnsStatus.CREATED;
                        totalCreated.incrementAndGet();
                        cb.onIpEvent(name, rec.result());
                        cb.onMessage(Level.INFO, "[" + name + "] " + rec.subdomain() + "." + fullDomain + " -> " + rec.result().publicIp);
                    } catch (Exception e) {
                        String errMsg = e.getMessage();
                        String friendlyMsg = friendly(e);
                        boolean ipNotAllowed = isDeSec && errMsg != null && errMsg.contains("not allowed");
                        rec.result().dnsStatus = ipNotAllowed ? DnsStatus.SKIPPED : DnsStatus.FAILED;
                        rec.result().error = ipNotAllowed ? "IP not allowed by DeSec" : "DNS: " + friendlyMsg;
                        totalFailed.incrementAndGet();
                        cb.onIpEvent(name, rec.result());
                        cb.onMessage(Level.WARN, "[" + name + "] " + (ipNotAllowed ? "Skipped (IP not allowed): " : "Failed: ")
                                + rec.subdomain() + " (" + rec.result().publicIp + ")"
                                + (ipNotAllowed ? "" : " — " + friendlyMsg));
                    } finally {
                        if (isDeSec) dnsRateLimiter.release();
                    }
                    try { Thread.sleep(isDeSec ? 100 : 50); } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                    }
                }));
            }
            for (Future<?> f : indFutures) {
                try { f.get(); } catch (Exception e) { log.warn("Individual DNS thread error", e); }
            }
        }

        int created = totalCreated.get();
        int failed = totalFailed.get();
        gs.outcome.dnsCreated = created;
        gs.outcome.dnsFailed = failed;
        if (created > 0) {
            cb.onMessage(Level.SUCCESS, "[" + name + "] Created " + created + "/" + totalRecords + " A records"
                    + (failed > 0 ? " (" + failed + " skipped/failed)" : ""));
            return true;
        }
        return false;
    }

    private void verifyDnsPropagation(GroupState gs, ProgressCallback cb) {
        GroupInput g = gs.input;
        DnsVerificationService dnsVerifier = new DnsVerificationService();
        try {
            String sampleIp = g.ips.stream()
                    .map(IpAllocation::getPublicIp)
                    .findFirst().orElse(null);
            if (sampleIp == null) return;

            String sampleHostname = g.useWildcard
                    ? "verify-check." + gs.outcome.fullDomain
                    : generateHostname(sampleIp, g.pattern, gs.outcome.fullDomain, g.startIndex);

            DnsVerificationService.PropagationStatus status =
                    dnsVerifier.checkPropagation(sampleHostname,
                            DnsVerificationService.RecordType.A, sampleIp);

            String verifyMsg = String.format("DNS verification: %d/%d resolvers confirmed (%s)",
                    status.getPropagatedCount(), status.getTotalResolvers(),
                    status.isFullyPropagated() ? "fully propagated" : "partial");
            cb.onMessage(Level.INFO, "[" + g.name + "] " + verifyMsg);
            if (status.getPropagatedCount() == 0) {
                cb.onMessage(Level.WARN, "[" + g.name + "] DNS not yet propagated — PTR may fail");
            }
        } catch (Exception e) {
            cb.onMessage(Level.WARN, "[" + g.name + "] DNS verification failed: " + friendly(e));
        } finally {
            dnsVerifier.shutdown();
        }
    }

    // ==================== Phase 2: AWS PTR ====================

    private void processGroupPtr(GroupState gs, AWSNetworkService networkService, ProgressCallback cb) {
        String name = gs.input.name;
        GroupOutcome out = gs.outcome;
        try {
            if (stopRequested) { markStopped(gs, cb); return; }
            cb.onGroupPhase(name, 4, "AWS PTR", PhaseEvent.START);
            cb.onGroupStatus(name, GroupStatus.SETTING_PTR, "Setting PTR records", 55);

            setPtrRecords(gs, networkService, cb);

            if (out.ptrFailed == 0) {
                cb.onGroupPhase(name, 4, "AWS PTR", PhaseEvent.COMPLETE);
                out.status = GroupStatus.COMPLETED;
                cb.onGroupStatus(name, GroupStatus.COMPLETED,
                        out.ptrSet + "/" + out.totalIps + " PTR set", 100);
            } else {
                cb.onGroupPhase(name, 4, "AWS PTR", PhaseEvent.FAILED);
                out.status = GroupStatus.FAILED;
                cb.onGroupStatus(name, GroupStatus.FAILED,
                        out.ptrFailed + " PTR failed", 100);
            }
        } catch (Exception ex) {
            log.error("Group {} PTR phase failed", name, ex);
            out.status = GroupStatus.FAILED;
            cb.onMessage(Level.ERROR, "[" + name + "] PTR error: " + friendly(ex));
            cb.onGroupStatus(name, GroupStatus.FAILED, "PTR error", 0);
        }
    }

    private void setPtrRecords(GroupState gs, AWSNetworkService networkService, ProgressCallback cb) {
        String name = gs.input.name;
        List<IpOutcome> ipResults = gs.outcome.ips;
        int total = ipResults.size();
        AtomicInteger processed = new AtomicInteger(0);
        AtomicInteger errors = new AtomicInteger(0);

        ExecutorService ptrExecutor = ThreadPoolManager.get().ioPool();
        List<Future<?>> futures = new ArrayList<>();

        for (IpOutcome ipResult : ipResults) {
            futures.add(ptrExecutor.submit(() -> {
                if (stopRequested) return;
                checkPause();
                if (stopRequested) return;

                if (ipResult.allocationId == null || ipResult.allocationId.isBlank()) {
                    ipResult.ptrStatus = PtrStatus.SKIPPED;
                    // Be specific about WHY: PTR records on AWS can only be set on
                    // Elastic IPs (allocations). An IP without an allocationId is
                    // almost always either (a) an auto-assigned AWS public IP — the
                    // random IP an EC2 instance gets at launch when no EIP is
                    // associated — or (b) an EIP that AWS didn't return for this
                    // instance from describeAddresses (rare; usually means it was
                    // released externally). Pretty up the message so users know
                    // to either allocate an EIP or refresh and retry.
                    ipResult.error = "Not an Elastic IP — AWS only supports PTR on EIPs. "
                            + "If this should be an EIP, allocate one and associate it to the instance first.";
                    cb.onIpEvent(name, ipResult);
                    cb.onMessage(Level.WARN, "[" + name + "] Skipping " + ipResult.publicIp
                            + " — not an Elastic IP (auto-assigned public IPs cannot have custom PTR records)");
                    int done = processed.incrementAndGet();
                    cb.onGroupStatus(name, GroupStatus.SETTING_PTR,
                            "PTR " + done + "/" + total,
                            50.0 + (50.0 * done / total));
                    return;
                }
                try {
                    awsRateLimiter.acquire();
                    try {
                        networkService.setReverseDnsWithRetry(ipResult.allocationId, ipResult.hostname, 3);
                        ipResult.ptrStatus = PtrStatus.SET;
                        gs.outcome.ptrSet++;
                        cb.onIpEvent(name, ipResult);
                        int done = processed.incrementAndGet();
                        cb.onGroupStatus(name, GroupStatus.SETTING_PTR,
                                "PTR " + done + "/" + total,
                                50.0 + (50.0 * done / total));
                    } finally {
                        awsRateLimiter.release();
                    }
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                } catch (Exception e) {
                    if (AWSNetworkService.isRetryableError(e)
                            && !com.agency.mtacontrol.service.NetworkHealthCheck.isInternetAvailable()) {
                        cb.onMessage(Level.WARN, "Network error during PTR set — stopping");
                        stopRequested = true;
                        return;
                    }
                    String friendlyMsg = friendly(e);
                    ipResult.ptrStatus = PtrStatus.FAILED;
                    ipResult.error = friendlyMsg;
                    gs.outcome.ptrFailed++;
                    errors.incrementAndGet();
                    cb.onIpEvent(name, ipResult);
                    int done = processed.incrementAndGet();
                    cb.onGroupStatus(name, GroupStatus.SETTING_PTR,
                            "PTR " + done + "/" + total,
                            50.0 + (50.0 * done / total));
                    cb.onMessage(Level.ERROR, "[" + name + "] " + ipResult.publicIp + ": " + friendlyMsg);
                }
            }));
        }
        for (Future<?> f : futures) {
            try { f.get(); } catch (Exception ex) { /* logged above */ }
        }
    }

    // ==================== Helpers ====================

    private DnsProvider createDnsProvider(GroupInput g, String fullDomain) {
        Credentials cred = g.credentials;
        if (cred == null) return null;
        return switch (g.providerType) {
            case "DESEC" -> {
                Credentials.DesecCredentials dc = (Credentials.DesecCredentials) cred;
                String domainName = fullDomain.replace(".dedyn.io", "");
                yield new DesecDnsService(dc.getApiToken(), domainName);
            }
            case "CLOUDFLARE" -> new CloudflareDnsService((Credentials.CloudflareCredentials) cred);
            case "NAMECHEAP"  -> new NamecheapDnsService((Credentials.NamecheapCredentials) cred, fullDomain);
            case "GODADDY"    -> new GodaddyDnsService((Credentials.GodaddyCredentials) cred, fullDomain);
            default -> null;
        };
    }

    private void awaitAll(List<Future<?>> futures, int timeoutSeconds, String label) {
        for (Future<?> f : futures) {
            try {
                f.get(timeoutSeconds, TimeUnit.SECONDS);
            } catch (java.util.concurrent.TimeoutException tex) {
                f.cancel(true);
                log.warn("{} task timed out after {}s", label, timeoutSeconds);
            } catch (Exception ex) {
                log.error("{} task error", label, ex);
            }
        }
    }

    private void checkPause() {
        synchronized (pauseLock) {
            while (paused && !stopRequested) {
                try {
                    pauseLock.wait(1000);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
    }

    private void markStopped(GroupState gs, ProgressCallback cb) {
        gs.outcome.status = GroupStatus.FAILED;
        cb.onGroupStatus(gs.input.name, GroupStatus.FAILED, "Stopped", 0);
    }

    private static String friendly(Exception e) {
        return ErrorSuggestionEngine.friendly(e);
    }

    private static String extractSubdomain(String hostname, String fullDomain) {
        if (hostname.endsWith("." + fullDomain)) {
            return hostname.substring(0, hostname.length() - fullDomain.length() - 1);
        } else if (hostname.contains(".")) {
            return hostname.split("\\.")[0];
        }
        return hostname;
    }

    /**
     * Derive the effective domain used for DNS records and PTR hostnames.
     * Supports: manual domain override, new-domain creation (DeSec), or the
     * current credentials' configured domain.
     */
    private static String resolveFullDomain(GroupInput g) {
        if (g.manualDomain && g.manualDomainValue != null && !g.manualDomainValue.isBlank()) {
            return g.manualDomainValue;
        }
        if (g.createNewDomain && "DESEC".equals(g.providerType)
                && g.newDomainName != null && !g.newDomainName.isBlank()) {
            return g.newDomainName + ".dedyn.io";
        }
        return g.dnsDomain;
    }

    /**
     * Hostname template substitution. Mirrors
     * {@code SetPtrDialog.generateHostname} verbatim — kept local to the
     * service so the operation has no UI dependency.
     */
    private static String generateHostname(String publicIp, String pattern,
                                             String fullDomain, int index) {
        if (pattern == null || publicIp == null) return null;
        String hostname = pattern;
        hostname = hostname.replace("{ip}", publicIp.replace(".", "-"));
        String[] octets = publicIp.split("\\.");
        if (octets.length == 4) hostname = hostname.replace("{ip_last}", octets[3]);
        hostname = hostname.replace("{index}", String.valueOf(index));
        hostname = hostname.replace("{n}", String.valueOf(index));
        if (!hostname.contains(".") && fullDomain != null) hostname = hostname + "." + fullDomain;
        return hostname;
    }

    /** Internal working-set entry pairing an input group with its evolving outcome. */
    private static class GroupState {
        final GroupInput input;
        final GroupOutcome outcome;
        GroupState(GroupInput input, GroupOutcome outcome) {
            this.input = input;
            this.outcome = outcome;
        }
    }
}
