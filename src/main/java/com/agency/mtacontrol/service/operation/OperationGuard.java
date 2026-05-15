package com.agency.mtacontrol.service.operation;

import com.agency.mtacontrol.service.sync.ResourceLockService;
import com.agency.mtacontrol.service.sync.ResourceLockService.AcquireResult;
import com.agency.mtacontrol.service.sync.ResourceLockService.Lease;
import com.agency.mtacontrol.service.sync.S3SyncService;
import javafx.collections.ObservableList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Supplier;

/**
 * Wraps a long-running operation with three concurrency guarantees so multiple
 * team members can work the same app without stepping on each other:
 *
 * <ol>
 *   <li><b>Snapshot</b> — copies any live caches passed in via {@link #snapshot}
 *       into immutable lists, so the work iterates a frozen view. A remote sync
 *       pull during the operation rewrites the live cache but does NOT affect
 *       this run. Eliminates {@code ConcurrentModificationException} and
 *       half-applied bulk operations.</li>
 *   <li><b>Sync pause</b> — calls {@link S3SyncService#pause(String)} so the
 *       background poll skips ticks while the op runs. Resumed automatically
 *       on {@link #release()}.</li>
 *   <li><b>Advisory leases</b> — for every resource id added via
 *       {@link #lock(String)}, acquires a {@link ResourceLockService.Lease}.
 *       If any lock is already held by another machine, the {@link Builder}
 *       fails with an {@code AcquireResult} the caller can surface in the UI.</li>
 * </ol>
 *
 * Typical use:
 * <pre>{@code
 * try (OperationGuard guard = OperationGuard.builder("bulk-rename")
 *         .syncService(s3SyncService)
 *         .snapshot(cachedServers)
 *         .lock("instance:i-abc")
 *         .lock("instance:i-def")
 *         .build()) {
 *     List<Server> frozenServers = guard.snapshotOf(cachedServers);
 *     // do work against frozenServers — safe from sync pulls
 * }  // sync resumed + leases released here
 * }</pre>
 *
 * Failure handling: if any lease can't be acquired, {@link Builder#build()}
 * throws {@link BusyException} naming the conflicting holder, and any leases
 * already acquired are released cleanly (no half-locked state).
 */
public final class OperationGuard implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(OperationGuard.class);

    private final String reason;
    private final S3SyncService syncService;
    private final List<Lease> leases;
    private final java.util.IdentityHashMap<ObservableList<?>, List<?>> snapshots;
    private boolean released = false;

    private OperationGuard(String reason, S3SyncService syncService,
                           List<Lease> leases,
                           java.util.IdentityHashMap<ObservableList<?>, List<?>> snapshots) {
        this.reason = reason;
        this.syncService = syncService;
        this.leases = leases;
        this.snapshots = snapshots;
    }

    /** Return the immutable snapshot taken of {@code source} at build time. */
    @SuppressWarnings("unchecked")
    public <T> List<T> snapshotOf(ObservableList<T> source) {
        List<?> snap = snapshots.get(source);
        if (snap == null) {
            // Caller forgot to register; fall back to a fresh copy on the fly.
            log.warn("snapshotOf called for unregistered list — falling back to live copy");
            return new ArrayList<>(source);
        }
        return (List<T>) snap;
    }

    /** Release leases + resume sync. Safe to call multiple times. */
    public void release() {
        if (released) return;
        released = true;
        for (Lease l : leases) {
            try { l.release(); } catch (Exception ignored) {}
        }
        if (syncService != null) {
            try { syncService.resume(reason); } catch (Exception ignored) {}
        }
    }

    @Override public void close() { release(); }

    // ===== Builder =====

    public static Builder builder(String reason) { return new Builder(reason); }

    public static final class Builder {
        private final String reason;
        private S3SyncService syncService;
        private final List<String> resourceIds = new ArrayList<>();
        private final List<ObservableList<?>> sources = new ArrayList<>();
        private int leaseTtlSeconds = 300;

        private Builder(String reason) { this.reason = reason; }

        public Builder syncService(S3SyncService s) { this.syncService = s; return this; }

        public Builder lock(String resourceId) {
            if (resourceId != null && !resourceId.isBlank()) {
                resourceIds.add(resourceId);
            }
            return this;
        }

        public Builder snapshot(ObservableList<?> source) {
            if (source != null) sources.add(source);
            return this;
        }

        public Builder leaseTtl(int seconds) { this.leaseTtlSeconds = Math.max(60, seconds); return this; }

        /**
         * Acquire leases (in order), pause sync, freeze caches. On lease conflict,
         * releases everything acquired so far and throws {@link BusyException}.
         */
        public OperationGuard build() throws BusyException {
            List<Lease> acquired = new ArrayList<>();
            boolean syncPaused = false;
            try {
                for (String id : resourceIds) {
                    AcquireResult r = ResourceLockService.get().tryAcquire(id, leaseTtlSeconds);
                    if (r.isAcquired()) {
                        acquired.add(r.lease());
                    } else if (r.isBusy()) {
                        // Release everything acquired so far.
                        for (Lease l : acquired) {
                            try { l.release(); } catch (Exception ignored) {}
                        }
                        String holder = r.currentHolder() != null
                                ? (r.currentHolder().owner == null ? "?" : r.currentHolder().owner)
                                  + "@" + (r.currentHolder().machineId == null ? "?" : r.currentHolder().machineId)
                                : "another user";
                        throw new BusyException(id, holder);
                    } else {
                        // Error path — release and abort.
                        for (Lease l : acquired) {
                            try { l.release(); } catch (Exception ignored) {}
                        }
                        throw new BusyException(id, "lease error: " + r.error());
                    }
                }

                if (syncService != null) {
                    syncService.pause(reason);
                    syncPaused = true;
                }

                java.util.IdentityHashMap<ObservableList<?>, List<?>> snaps = new java.util.IdentityHashMap<>();
                for (ObservableList<?> src : sources) {
                    snaps.put(src, Collections.unmodifiableList(new ArrayList<>(src)));
                }
                return new OperationGuard(reason, syncService, acquired, snaps);
            } catch (BusyException be) {
                throw be;
            } catch (RuntimeException re) {
                // Defensive: release any leases + resume sync on unexpected build failure.
                // Without resuming sync here, a snapshot-time exception would leave
                // the polling thread paused for the rest of the session.
                for (Lease l : acquired) {
                    try { l.release(); } catch (Exception ignored) {}
                }
                if (syncPaused && syncService != null) {
                    try { syncService.resume(reason); } catch (Exception ignored) {}
                }
                throw re;
            }
        }
    }

    /** Thrown when a lease is held by another user/machine and we won't proceed. */
    public static final class BusyException extends Exception {
        private final String resourceId;
        private final String holder;

        public BusyException(String resourceId, String holder) {
            super("Resource '" + resourceId + "' is locked by " + holder);
            this.resourceId = resourceId;
            this.holder = holder;
        }

        public String resourceId() { return resourceId; }
        public String holder() { return holder; }
    }

    /**
     * Convenience: build a guard, run the work, release. Use when you don't
     * need the snapshot view (just want pause+lease around a chunk of work).
     */
    public static <T> T runGuarded(Builder builder, Supplier<T> work) throws BusyException {
        try (OperationGuard guard = builder.build()) {
            return work.get();
        }
    }
}
