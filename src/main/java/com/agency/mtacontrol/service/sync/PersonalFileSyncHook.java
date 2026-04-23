package com.agency.mtacontrol.service.sync;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;

/**
 * Process-wide hook that lets save paths (VaultService, PersonalKeyService)
 * push freshly-written per-user files to S3 without having to thread
 * {@link S3SyncService} through their constructors.
 *
 * <p>Wiring: {@code MtaControlApp} calls {@link #setService(S3SyncService)}
 * once the sync service is initialized, and clears it on shutdown. Every
 * save site then calls {@link #pushAfterLocalWrite} — it's a no-op when
 * sync isn't active, a fire-and-forget push otherwise.
 *
 * <p>Design intent: this is deliberately a static service-locator instead
 * of a constructor-injected dependency. Per-user file saves happen from
 * dozens of call sites across the codebase; constructor-plumbing would
 * require touching every controller + every dialog. A single global hook
 * is pragmatic. It is opt-in on the write side (save paths choose whether
 * to notify) and null-safe everywhere.
 */
public final class PersonalFileSyncHook {

    private static final Logger log = LoggerFactory.getLogger(PersonalFileSyncHook.class);

    private static volatile S3SyncService service;

    private PersonalFileSyncHook() {}

    /** Wired by MtaControlApp after the sync service is initialized. Pass
     *  {@code null} on shutdown so late-firing background saves don't race
     *  against a closed S3 client. */
    public static void setService(S3SyncService svc) {
        service = svc;
    }

    /** True if there's an active sync service ready to receive pushes. */
    public static boolean isEnabled() {
        S3SyncService s = service;
        return s != null && s.isInitialized() && s.isSyncEnabled();
    }

    /** Current S3 sync service (may be null). Exposed for pull-at-login
     *  flows that need to reach through the hook rather than thread the
     *  service through another constructor. */
    public static S3SyncService currentService() {
        return service;
    }

    /**
     * Fire-and-forget push of a freshly-written per-user file. Reads the
     * cached ETag from the side-car next to {@code localPath}, pushes with
     * {@code If-Match} (or {@code If-None-Match:"*"} on first push), and
     * persists the new ETag on success.
     *
     * <p>On CONFLICT the local side-car is cleared so the next push won't
     * reuse a stale ETag. Users are expected to reload from remote; for
     * this MVP we log and leave reconciliation to the existing user-facing
     * "workspace changed remotely" flow.
     *
     * <p>All failures are swallowed — save already succeeded locally, and
     * the next save will retry.
     */
    public static void pushAfterLocalWrite(String username, String filename,
                                            byte[] encryptedBytes, Path localPath) {
        S3SyncService s = service;
        if (s == null || !s.isInitialized() || !s.isSyncEnabled()) return;
        if (username == null || username.isBlank() || encryptedBytes == null) return;

        com.agency.mtacontrol.service.ThreadPoolManager.get().ioPool().execute(() -> {
            try {
                String etag = PersonalFileETagStore.read(localPath);
                S3SyncService.PersonalSyncResult result =
                        s.pushPersonalFile(username, filename, encryptedBytes, etag);

                switch (result.outcome()) {
                    case SUCCESS -> {
                        PersonalFileETagStore.write(localPath, result.eTag());
                        log.debug("Pushed {} for '{}' to S3 (ETag: {})",
                                filename, username, result.eTag());
                    }
                    case CONFLICT -> {
                        PersonalFileETagStore.clear(localPath);
                        log.warn("S3 conflict pushing {} for '{}' — remote has a newer version. "
                                + "Local save is intact; user needs to reload before next save.",
                                filename, username);
                    }
                    case NOT_FOUND -> {
                        // Shouldn't happen on push; ignore.
                    }
                    case ERROR -> {
                        log.warn("Non-fatal: S3 push of {} for '{}' failed: {}",
                                filename, username, result.message());
                    }
                }
            } catch (Exception e) {
                log.warn("Non-fatal: S3 push of {} for '{}' threw: {}",
                        filename, username, e.getMessage());
            }
        });
    }
}
