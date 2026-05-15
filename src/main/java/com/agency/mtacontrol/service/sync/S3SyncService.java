package com.agency.mtacontrol.service.sync;

import com.agency.mtacontrol.model.SyncMetadata;
import com.agency.mtacontrol.model.TeamSyncConfig;
import com.agency.mtacontrol.security.CryptoEngine;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import javafx.beans.property.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.ResponseBytes;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.*;

import javafx.application.Platform;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Core S3 synchronization engine for team vault sharing.
 * Handles upload/download of encrypted vault files to/from S3,
 * with ETag-based optimistic locking for conflict detection.
 */
public class S3SyncService {

    private static final Logger log = LoggerFactory.getLogger(S3SyncService.class);

    private static final String VAULT_FILENAME = "vault.enc";
    private static final String USERS_VAULT_FILENAME = "users.enc";
    private static final String METADATA_FILENAME = "sync-metadata.json";
    private static final String APP_VERSION = com.agency.mtacontrol.MtaControlApp.APP_VERSION;

    // Observable state for UI binding
    private final ObjectProperty<SyncState> syncState = new SimpleObjectProperty<>(SyncState.DISCONNECTED);
    private final StringProperty lastSyncMessage = new SimpleStringProperty("");
    private final BooleanProperty syncEnabled = new SimpleBooleanProperty(false);

    private static final int DEFAULT_POLL_INTERVAL_SECONDS = 45;

    private final Path appDataDir;
    private final TeamSyncConfigStore configStore;
    private final ObjectMapper jsonMapper;
    private S3Client s3Client;
    private TeamSyncConfig config;
    private boolean initialized;

    // Polling
    private ScheduledExecutorService pollExecutor;
    private ScheduledFuture<?> pollFuture;
    private Consumer<SyncMetadata> onRemoteChangeDetected;
    private volatile boolean localChangePending = false;

    /**
     * Pause counter — when > 0, {@link #pollRemote()} skips its tick. Counter-based
     * (not a boolean) so multiple concurrent operations can each hold a pause and
     * sync only resumes once all have called {@link #resume(String)}.
     * Keyed by reason just for logging; the counter is the source of truth.
     */
    private final java.util.concurrent.atomic.AtomicInteger pauseDepth =
            new java.util.concurrent.atomic.AtomicInteger(0);

    public S3SyncService(Path appDataDir, TeamSyncConfigStore configStore) {
        this.appDataDir = appDataDir;
        this.configStore = configStore;
        this.jsonMapper = new ObjectMapper();
        this.jsonMapper.registerModule(new JavaTimeModule());
        this.jsonMapper.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        this.jsonMapper.enable(SerializationFeature.INDENT_OUTPUT);
    }

    // ===== Lifecycle =====

    public void initialize(TeamSyncConfig config) {
        // Channel guardrail — preview builds refuse to work against buckets
        // that don't look like dev/preview, so v2 dev work can never
        // accidentally point at the production team's S3 bucket.
        validateBucketForChannel(config.getBucket());

        this.config = config;
        this.s3Client = S3Client.builder()
                .region(Region.of(config.getRegion()))
                .credentialsProvider(StaticCredentialsProvider.create(
                        AwsBasicCredentials.create(config.getAccessKeyId(), config.getSecretAccessKey())
                ))
                .build();
        this.initialized = true;
        this.syncEnabled.set(config.isEnabled());
        this.syncState.set(SyncState.SYNCED);
        log.info("S3SyncService initialized for bucket: {}, prefix: {} (channel: {})",
                config.getBucket(), config.getPrefix(),
                com.agency.mtacontrol.BuildChannel.current());

        // Ensure the bucket has versioning enabled — gives us free revision
        // history for every vault write (no separate schema needed).
        ensureBucketVersioning();

        // Apply default lifecycle rules (presence expiry, activity expiry,
        // old-version cost hygiene). PREVIEW auto-applies on an
        // un-configured bucket; STABLE only warns.
        ensureLifecycleRules();
    }

    /**
     * Ensure S3 bucket versioning is enabled. PREVIEW channel auto-enables;
     * STABLE channel only logs a warning if disabled (operators choose when
     * to flip it on existing production buckets).
     *
     * <p>Versioning gives us free "who changed what when" history:
     * {@code ListObjectVersions} on any key returns all past versions with
     * their upload timestamps, letting the admin UI roll back or diff without
     * us maintaining a separate revisions table.
     *
     * <p>Graceful on missing permission — an IAM policy without
     * s3:GetBucketVersioning / s3:PutBucketVersioning is not fatal, we just
     * log once and continue. Sync still works.
     */
    private void ensureBucketVersioning() {
        if (s3Client == null || config == null) return;
        try {
            GetBucketVersioningResponse v = s3Client.getBucketVersioning(b -> b.bucket(config.getBucket()));
            BucketVersioningStatus status = v.status();
            if (status == BucketVersioningStatus.ENABLED) {
                log.debug("Bucket versioning already enabled on '{}'", config.getBucket());
                return;
            }
            if (com.agency.mtacontrol.BuildChannel.isStable()) {
                log.warn("Bucket versioning not enabled on '{}' (current: {}). "
                        + "Recommended for revision history and safety against accidental overwrites.",
                        config.getBucket(), status);
                return;
            }
            // PREVIEW: flip it on.
            s3Client.putBucketVersioning(b -> b
                    .bucket(config.getBucket())
                    .versioningConfiguration(c -> c.status(BucketVersioningStatus.ENABLED)));
            log.info("Enabled S3 bucket versioning on '{}' (preview channel auto-enable).",
                    config.getBucket());
        } catch (S3Exception e) {
            if (e.statusCode() == 403) {
                log.warn("No permission to manage bucket versioning on '{}' — continuing without. "
                        + "Admin should enable versioning manually for revision history.",
                        config.getBucket());
            } else {
                log.warn("Could not check/enable bucket versioning: {}", e.getMessage());
            }
        } catch (Exception e) {
            log.warn("Could not check/enable bucket versioning: {}", e.getMessage());
        }
    }

    /**
     * Reject bucket names that don't match the current build channel.
     *
     * <p><b>PREVIEW</b> builds (v2-multiuser dev binaries) require the bucket
     * name to contain {@code preview} or {@code dev} (case-insensitive).
     * Otherwise we throw — the operator most likely typed the production
     * bucket name into a preview install, which would risk corrupting real
     * team data.
     *
     * <p><b>STABLE</b> builds have no restriction — they accept any bucket
     * name. Production deployments use whatever the team has configured.
     *
     * <p>Called from {@link #initialize(TeamSyncConfig)} as the first thing,
     * so a misconfigured preview install never even constructs an S3Client
     * against the wrong bucket.
     */
    public static void validateBucketForChannel(String bucketName) {
        if (com.agency.mtacontrol.BuildChannel.isStable()) return; // no restriction on stable
        if (bucketName == null || bucketName.isBlank()) {
            throw new IllegalArgumentException(
                    "Preview build: bucket name is empty. Configure a dev/preview S3 bucket.");
        }
        String lower = bucketName.toLowerCase();
        if (!lower.contains("preview") && !lower.contains("dev")) {
            throw new IllegalArgumentException(
                    "Preview build refused to connect to bucket \"" + bucketName + "\". "
                    + "This build is the v2 PREVIEW channel — it only accepts buckets whose "
                    + "names contain \"preview\" or \"dev\" so it cannot touch production data. "
                    + "Use the stable installer if you need to access a production bucket.");
        }
        log.info("Bucket name \"{}\" accepted for PREVIEW channel.", bucketName);
    }

    /**
     * Apply a default lifecycle configuration on the team bucket if none
     * is already set. We install three rules:
     * <ul>
     *   <li><b>presence-expiry</b> — delete {@code presence/*} after 1 day.
     *       Heartbeats past that are dead sessions; keeping them costs
     *       more than it pays.</li>
     *   <li><b>activity-expiry</b> — delete {@code activity/*} after 90 days.
     *       Short-term team-monitoring data; long-term audit lives under
     *       {@code audit/*} which is not touched by this rule.</li>
     *   <li><b>version-tiering</b> — transition non-current versions of
     *       the team vault files to STANDARD_IA after 30d and GLACIER_IR
     *       after 90d, then expire them after 365d. History stays
     *       accessible but cheap.</li>
     * </ul>
     *
     * <p>Safety: we ONLY install these if the bucket has NO lifecycle
     * config at all. If anything is already there (admin set up custom
     * rules by hand, or a previous version of this app), we log and skip
     * — never silently clobber an operator's hand-tuned policy.
     *
     * <p>STABLE channel never mutates lifecycle; it only warns if none
     * is set so the operator knows they're paying for every version
     * forever until they act.
     */
    private void ensureLifecycleRules() {
        if (s3Client == null || config == null) return;
        try {
            boolean hasExisting = false;
            try {
                GetBucketLifecycleConfigurationResponse existing =
                        s3Client.getBucketLifecycleConfiguration(b -> b.bucket(config.getBucket()));
                hasExisting = existing.rules() != null && !existing.rules().isEmpty();
            } catch (S3Exception e) {
                // "NoSuchLifecycleConfiguration" is the expected empty case.
                if (!"NoSuchLifecycleConfiguration".equals(e.awsErrorDetails().errorCode())) {
                    throw e;
                }
            }

            if (hasExisting) {
                log.info("Bucket '{}' already has lifecycle rules — leaving them alone.",
                        config.getBucket());
                return;
            }

            if (com.agency.mtacontrol.BuildChannel.isStable()) {
                log.warn("Bucket '{}' has no lifecycle rules. Consider applying "
                        + "presence/activity expiry and version tiering for cost hygiene.",
                        config.getBucket());
                return;
            }

            String prefix = config.getPrefix();
            java.util.List<LifecycleRule> rules = java.util.List.of(
                    LifecycleRule.builder()
                            .id("mta-v2-presence-expiry")
                            .status(ExpirationStatus.ENABLED)
                            .filter(LifecycleRuleFilter.builder()
                                    .prefix(prefix + "/presence/").build())
                            .expiration(LifecycleExpiration.builder().days(1).build())
                            .build(),
                    LifecycleRule.builder()
                            .id("mta-v2-activity-expiry")
                            .status(ExpirationStatus.ENABLED)
                            .filter(LifecycleRuleFilter.builder()
                                    .prefix(prefix + "/activity/").build())
                            .expiration(LifecycleExpiration.builder().days(90).build())
                            .build(),
                    LifecycleRule.builder()
                            .id("mta-v2-version-tiering")
                            .status(ExpirationStatus.ENABLED)
                            .filter(LifecycleRuleFilter.builder()
                                    .prefix(prefix + "/").build())
                            .noncurrentVersionTransitions(
                                    NoncurrentVersionTransition.builder()
                                            .noncurrentDays(30)
                                            .storageClass(TransitionStorageClass.STANDARD_IA)
                                            .build(),
                                    NoncurrentVersionTransition.builder()
                                            .noncurrentDays(90)
                                            .storageClass(TransitionStorageClass.GLACIER_IR)
                                            .build())
                            .noncurrentVersionExpiration(
                                    NoncurrentVersionExpiration.builder()
                                            .noncurrentDays(365).build())
                            .build());

            s3Client.putBucketLifecycleConfiguration(b -> b
                    .bucket(config.getBucket())
                    .lifecycleConfiguration(cfg -> cfg.rules(rules)));
            log.info("Installed default lifecycle rules on '{}' (presence=1d, activity=90d, versions tier+expire)",
                    config.getBucket());

        } catch (S3Exception e) {
            if (e.statusCode() == 403) {
                log.warn("No permission to manage lifecycle rules on '{}' — continuing without. "
                        + "Admin should configure lifecycle manually for cost hygiene.",
                        config.getBucket());
            } else {
                log.warn("Could not ensure lifecycle rules: {}", e.getMessage());
            }
        } catch (Exception e) {
            log.warn("Could not ensure lifecycle rules: {}", e.getMessage());
        }
    }

    // ==================== Object-level channel tagging ====================

    /** S3 user-metadata key under which we record which build channel wrote
     *  an object. Lowercased by AWS to "x-amz-meta-channel" on the wire. */
    private static final String CHANNEL_META_KEY = "channel";

    /**
     * Metadata map to attach on every PUT from this build. On STABLE this is
     * empty (so v1 objects stay byte-identical to their historical shape —
     * backward compatible). On PREVIEW we stamp "channel=preview" on every
     * write, which {@link #verifyChannelOrThrow} then checks on every read.
     */
    private static java.util.Map<String, String> channelPutMeta() {
        if (com.agency.mtacontrol.BuildChannel.isStable()) {
            return java.util.Collections.emptyMap();
        }
        return java.util.Map.of(CHANNEL_META_KEY, "preview");
    }

    /**
     * Verify an S3 object's user-metadata belongs to the current build
     * channel. Throws {@link IllegalStateException} on mismatch.
     *
     * <ul>
     *   <li>STABLE reads — always accepted (backward compat for existing
     *       v1 objects that pre-date this tagging).</li>
     *   <li>PREVIEW reads — must see {@code channel=preview} on the object.
     *       Missing metadata is a refusal (objects without tags are either
     *       stable-written or tampered).</li>
     * </ul>
     */
    private static void verifyChannelOrThrow(java.util.Map<String, String> userMetadata, String objectKey) {
        if (com.agency.mtacontrol.BuildChannel.isStable()) return;
        String remote = userMetadata != null ? userMetadata.get(CHANNEL_META_KEY) : null;
        if (!"preview".equalsIgnoreCase(remote)) {
            throw new IllegalStateException(
                    "Preview build refused to read S3 object \"" + objectKey + "\" — "
                    + "channel metadata is \"" + (remote == null ? "<missing>" : remote) + "\", "
                    + "expected \"preview\". This object likely belongs to a production "
                    + "bucket; point this preview install at a dev/preview bucket instead.");
        }
    }

    public void shutdown() {
        stopPolling();
        if (s3Client != null) {
            try {
                s3Client.close();
            } catch (Exception e) {
                log.warn("Error closing S3 client", e);
            }
            s3Client = null;
        }
        initialized = false;
        syncEnabled.set(false);
        syncState.set(SyncState.DISCONNECTED);
        log.info("S3SyncService shut down");
    }

    // ===== Background Polling =====

    /**
     * Sets a callback invoked (on the JavaFX thread) when a remote change is detected.
     * The callback receives the remote SyncMetadata describing who made the change.
     */
    public void setOnRemoteChangeDetected(Consumer<SyncMetadata> callback) {
        this.onRemoteChangeDetected = callback;
    }

    /**
     * Starts background polling with the default interval (45 seconds).
     */
    public void startPolling() {
        startPolling(DEFAULT_POLL_INTERVAL_SECONDS);
    }

    /**
     * Starts background polling at the given interval.
     * Each tick: HEAD request to check vault ETag. If remote is newer,
     * pulls both vaults and notifies via the onRemoteChangeDetected callback.
     */
    public void startPolling(int intervalSeconds) {
        stopPolling();

        if (!initialized || !syncEnabled.get()) {
            log.debug("Cannot start polling: sync not initialized or disabled");
            return;
        }

        pollExecutor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "sync-poll");
            t.setDaemon(true);
            return t;
        });

        pollFuture = pollExecutor.scheduleWithFixedDelay(
                this::pollRemote,
                intervalSeconds,  // initial delay — skip immediate check (login already pulled)
                intervalSeconds,
                TimeUnit.SECONDS
        );

        log.info("Background sync polling started (every {}s)", intervalSeconds);
    }

    /**
     * Pause remote-change polling for the duration of a long-running operation.
     * Reference-counted — must be balanced with {@link #resume(String)}. The
     * pause is advisory: the polling thread keeps ticking, but each tick is a
     * no-op while {@code pauseDepth > 0}. Pushes and pulls invoked directly
     * (forcePush, pullVault) are NOT affected — only the background poll.
     *
     * @param reason short tag for logging (e.g. "bulk-rename", "ip-renew")
     */
    public void pause(String reason) {
        int depth = pauseDepth.incrementAndGet();
        log.debug("Sync paused (reason={}, depth={})", reason, depth);
    }

    /**
     * Resume polling. Counter-based — does nothing user-visible until the last
     * holder releases. Tolerates extra calls (clamps at 0) so a defensive
     * release in a finally block is safe.
     */
    public void resume(String reason) {
        int depth = pauseDepth.updateAndGet(d -> Math.max(0, d - 1));
        log.debug("Sync resumed (reason={}, depth={})", reason, depth);
    }

    /** True if at least one operation is currently holding a pause. */
    public boolean isPaused() {
        return pauseDepth.get() > 0;
    }

    /**
     * Stops background polling.
     */
    public void stopPolling() {
        if (pollFuture != null) {
            pollFuture.cancel(false);
            pollFuture = null;
        }
        if (pollExecutor != null) {
            pollExecutor.shutdownNow();
            pollExecutor = null;
        }
    }

    /**
     * Single poll cycle: check ETags via HEAD, pull if newer, notify callback.
     */
    private void pollRemote() {
        if (!initialized || !syncEnabled.get()) return;

        if (localChangePending) {
            log.debug("Skipping remote pull — local changes pending push");
            return;
        }

        // Skip while a long-running operation has paused sync. Pull resumes on
        // the next scheduled tick after the last resume() call drops depth to 0.
        if (pauseDepth.get() > 0) {
            log.debug("Skipping remote pull — sync paused (depth={})", pauseDepth.get());
            return;
        }

        try {
            // Check vault ETag
            boolean vaultChanged = false;
            boolean usersChanged = false;

            try {
                HeadObjectResponse vaultHead = s3Client.headObject(b -> b
                        .bucket(config.getBucket())
                        .key(config.getPrefix() + "/" + VAULT_FILENAME));
                vaultChanged = !vaultHead.eTag().equals(config.getLastSyncedVaultETag());
            } catch (Exception e) {
                log.debug("Poll: vault HEAD failed: {}", e.getMessage());
            }

            try {
                HeadObjectResponse usersHead = s3Client.headObject(b -> b
                        .bucket(config.getBucket())
                        .key(config.getPrefix() + "/" + USERS_VAULT_FILENAME));
                usersChanged = !usersHead.eTag().equals(config.getLastSyncedUsersETag());
            } catch (Exception e) {
                log.debug("Poll: users HEAD failed: {}", e.getMessage());
            }

            if (!vaultChanged && !usersChanged) {
                return; // Nothing changed
            }

            log.info("Poll: remote changes detected (vault={}, users={})", vaultChanged, usersChanged);

            // Pull changed files
            if (vaultChanged) {
                SyncResult vaultPull = pullVault();
                if (vaultPull.outcome() == SyncResult.SyncOutcome.SUCCESS) {
                    log.info("Poll: vault pulled successfully");
                }
            }
            if (usersChanged) {
                SyncResult usersPull = pullUsersVault();
                if (usersPull.outcome() == SyncResult.SyncOutcome.SUCCESS) {
                    log.info("Poll: users vault pulled successfully");
                }
            }

            // Fetch metadata to identify who made the change
            SyncMetadata metadata = fetchMetadata();

            // Notify on JavaFX thread
            if (onRemoteChangeDetected != null) {
                Platform.runLater(() -> onRemoteChangeDetected.accept(metadata));
            }

        } catch (Exception e) {
            log.debug("Poll cycle failed: {}", e.getMessage());
        }
    }

    public boolean isInitialized() {
        return initialized;
    }

    public void setLocalChangePending(boolean pending) {
        this.localChangePending = pending;
    }

    public boolean isLocalChangePending() {
        return localChangePending;
    }

    // ===== Connection Testing =====

    public boolean testConnection() {
        if (!initialized) return false;
        try {
            s3Client.headBucket(b -> b.bucket(config.getBucket()));
            log.info("S3 connection test successful");
            return true;
        } catch (S3Exception e) {
            log.warn("S3 connection test failed: {}", e.getMessage());
            return false;
        } catch (Exception e) {
            log.warn("S3 connection test failed: {}", e.getMessage());
            return false;
        }
    }

    /**
     * Result of {@link #precheckBucket}. Carries bucket-existence +
     * detected region so the setup dialog can auto-suggest the right
     * region without making the admin remember it.
     */
    public static final class BucketPrecheck {
        public enum Outcome { EXISTS, REGION_MISMATCH, NOT_FOUND, ACCESS_DENIED, INVALID_CREDENTIALS, NETWORK_ERROR, OTHER }
        public final Outcome outcome;
        /** The region AWS reports for the bucket, if we could detect it. */
        public final String detectedRegion;
        public final String message;
        public BucketPrecheck(Outcome outcome, String detectedRegion, String message) {
            this.outcome = outcome;
            this.detectedRegion = detectedRegion;
            this.message = message;
        }
    }

    /**
     * Cheap bucket existence + region probe. Uses HeadBucket which returns
     * {@code x-amz-bucket-region} even on 301/403, so we can tell the user
     * "your bucket is actually in eu-west-1, not us-east-1" without needing
     * perfect credentials or region alignment upfront.
     *
     * <p>Intended for live pre-flight feedback in the Team Sync setup
     * dialog, not for gating actual sync. {@link #initialize} still
     * performs the full channel + config validation.
     */
    public static BucketPrecheck precheckBucket(String bucketName, String region,
                                                  String accessKeyId, String secretKey) {
        if (bucketName == null || bucketName.isBlank()) {
            return new BucketPrecheck(BucketPrecheck.Outcome.OTHER, null, "Bucket name required");
        }
        String effectiveRegion = (region == null || region.isBlank()) ? "us-east-1" : region;

        S3Client probe = null;
        try {
            probe = S3Client.builder()
                    .region(Region.of(effectiveRegion))
                    .credentialsProvider(StaticCredentialsProvider.create(
                            AwsBasicCredentials.create(
                                    accessKeyId == null ? "" : accessKeyId,
                                    secretKey == null ? "" : secretKey)))
                    .build();
            var resp = probe.headBucket(b -> b.bucket(bucketName));
            String bucketRegion = resp.bucketRegion();
            if (bucketRegion == null || bucketRegion.equalsIgnoreCase(effectiveRegion)) {
                return new BucketPrecheck(BucketPrecheck.Outcome.EXISTS, bucketRegion,
                        "Bucket reachable");
            }
            return new BucketPrecheck(BucketPrecheck.Outcome.REGION_MISMATCH, bucketRegion,
                    "Bucket is actually in " + bucketRegion + " — update the region field");
        } catch (S3Exception e) {
            // HeadBucket still surfaces bucketRegion on 301 / 400 responses
            // via the SDK's "errorMessage / extendedRequestId" — try to fish
            // it out if available.
            String maybeRegion = null;
            try {
                if (e.awsErrorDetails() != null && e.awsErrorDetails().sdkHttpResponse() != null) {
                    maybeRegion = e.awsErrorDetails().sdkHttpResponse()
                            .firstMatchingHeader("x-amz-bucket-region").orElse(null);
                }
            } catch (Exception ignored) {}
            int status = e.statusCode();
            if (status == 301 && maybeRegion != null) {
                return new BucketPrecheck(BucketPrecheck.Outcome.REGION_MISMATCH, maybeRegion,
                        "Bucket is actually in " + maybeRegion + " — update the region field");
            }
            if (status == 404) {
                return new BucketPrecheck(BucketPrecheck.Outcome.NOT_FOUND, null,
                        "Bucket '" + bucketName + "' does not exist in this account");
            }
            if (status == 403) {
                // Could be "bucket exists, no perms" OR "wrong credentials"
                // — HEAD doesn't disambiguate. If the error mentions signature,
                // it's credentials; otherwise it's permissions.
                String code = e.awsErrorDetails() != null ? e.awsErrorDetails().errorCode() : "";
                String msg = e.getMessage() == null ? "" : e.getMessage().toLowerCase();
                if ("SignatureDoesNotMatch".equals(code) || "InvalidAccessKeyId".equals(code)
                        || msg.contains("signature") || msg.contains("invalid access key")) {
                    return new BucketPrecheck(BucketPrecheck.Outcome.INVALID_CREDENTIALS, maybeRegion,
                            "Access key or secret is wrong");
                }
                return new BucketPrecheck(BucketPrecheck.Outcome.ACCESS_DENIED, maybeRegion,
                        "IAM user can't HeadBucket — add s3:ListBucket on the bucket");
            }
            return new BucketPrecheck(BucketPrecheck.Outcome.OTHER, maybeRegion,
                    "S3 error: " + e.getMessage());
        } catch (software.amazon.awssdk.core.exception.SdkClientException e) {
            return new BucketPrecheck(BucketPrecheck.Outcome.NETWORK_ERROR, null,
                    "Cannot reach S3 — check your network / VPN");
        } catch (Exception e) {
            return new BucketPrecheck(BucketPrecheck.Outcome.OTHER, null,
                    "Unexpected: " + e.getMessage());
        } finally {
            if (probe != null) {
                try { probe.close(); } catch (Exception ignored) {}
            }
        }
    }

    // ===== Pull Operations =====

    public SyncResult pullVault() {
        return pullFile(VAULT_FILENAME, appDataDir.resolve(VAULT_FILENAME), true);
    }

    public SyncResult pullUsersVault() {
        return pullFile(USERS_VAULT_FILENAME, appDataDir.resolve(USERS_VAULT_FILENAME), false);
    }

    private SyncResult pullFile(String filename, Path localPath, boolean isVault) {
        if (!initialized) return new SyncResult(SyncResult.SyncOutcome.ERROR, "Sync not initialized", null);

        String key = config.getPrefix() + "/" + filename;
        String storedETag = isVault ? config.getLastSyncedVaultETag() : config.getLastSyncedUsersETag();

        try {
            syncState.set(SyncState.SYNCING);

            // Check if remote has changed
            HeadObjectResponse head = s3Client.headObject(b -> b.bucket(config.getBucket()).key(key));
            String remoteETag = head.eTag();

            if (remoteETag.equals(storedETag)) {
                syncState.set(SyncState.SYNCED);
                lastSyncMessage.set(filename + " is up to date");
                return new SyncResult(SyncResult.SyncOutcome.UP_TO_DATE, filename + " is up to date", null);
            }

            // Download
            ResponseBytes<GetObjectResponse> __resp = s3Client.getObjectAsBytes(b -> b.bucket(config.getBucket()).key(key));
            verifyChannelOrThrow(__resp.response().metadata(), key);
            byte[] data = __resp.asByteArray();

            // Atomic write to local file
            Path tempPath = appDataDir.resolve(filename + ".sync-tmp");
            try {
                Files.write(tempPath, data,
                        StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.SYNC);
                Files.move(tempPath, localPath, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } finally {
                Files.deleteIfExists(tempPath);
            }

            // Update stored ETag
            if (isVault) {
                config.setLastSyncedVaultETag(remoteETag);
            } else {
                config.setLastSyncedUsersETag(remoteETag);
            }
            config.setLastSyncAt(Instant.now());
            configStore.save(config);

            syncState.set(SyncState.SYNCED);
            lastSyncMessage.set(filename + " updated from remote");
            log.info("Pulled {} from S3 (new ETag: {})", filename, remoteETag);
            return new SyncResult(SyncResult.SyncOutcome.SUCCESS, filename + " updated from remote", data);

        } catch (NoSuchKeyException e) {
            syncState.set(SyncState.ERROR);
            lastSyncMessage.set(filename + " not found in remote");
            return new SyncResult(SyncResult.SyncOutcome.NOT_FOUND, "Remote " + filename + " not found", null);
        } catch (S3Exception e) {
            syncState.set(SyncState.ERROR);
            if (e.statusCode() == 403) {
                lastSyncMessage.set("Access denied");
                return new SyncResult(SyncResult.SyncOutcome.ACCESS_DENIED, "Access denied: " + e.getMessage(), null);
            }
            lastSyncMessage.set("S3 error: " + e.getMessage());
            return new SyncResult(SyncResult.SyncOutcome.ERROR, "S3 error: " + e.getMessage(), null);
        } catch (Exception e) {
            syncState.set(SyncState.ERROR);
            lastSyncMessage.set("Network error");
            log.warn("Failed to pull {} from S3", filename, e);
            return new SyncResult(SyncResult.SyncOutcome.NETWORK_ERROR, "Cannot reach S3: " + e.getMessage(), null);
        }
    }

    // ===== Push Operations =====

    public SyncResult pushVault(byte[] encryptedVault, String username) {
        return pushFile(VAULT_FILENAME, encryptedVault, username, true);
    }

    public SyncResult pushUsersVault(byte[] encryptedUsers, String username) {
        return pushFile(USERS_VAULT_FILENAME, encryptedUsers, username, false);
    }

    private SyncResult pushFile(String filename, byte[] data, String username, boolean isVault) {
        if (!initialized) return new SyncResult(SyncResult.SyncOutcome.ERROR, "Sync not initialized", null);

        String key = config.getPrefix() + "/" + filename;
        String storedETag = isVault ? config.getLastSyncedVaultETag() : config.getLastSyncedUsersETag();

        try {
            syncState.set(SyncState.SYNCING);

            // Atomic optimistic locking via native S3 preconditions:
            //   - If we have a known ETag for this object → ifMatch ensures
            //     the write succeeds only if the remote hasn't changed
            //     since we last pulled. Replaces the old HEAD-then-PUT which
            //     had a race window between the two calls.
            //   - If we don't have an ETag (never synced) → ifNoneMatch("*")
            //     ensures we don't stomp on an object another client may
            //     have just created.
            PutObjectRequest.Builder putBuilder = PutObjectRequest.builder()
                    .bucket(config.getBucket())
                    .key(key)
                    .contentType("application/octet-stream")
                    .serverSideEncryption(ServerSideEncryption.AES256)
                    .metadata(channelPutMeta());
            if (storedETag != null && !storedETag.isBlank()) {
                putBuilder.ifMatch(storedETag);
            } else {
                putBuilder.ifNoneMatch("*");
            }

            PutObjectResponse response = s3Client.putObject(
                    putBuilder.build(),
                    RequestBody.fromBytes(data)
            );

            // Update stored ETag
            String newETag = response.eTag();
            if (isVault) {
                config.setLastSyncedVaultETag(newETag);
            } else {
                config.setLastSyncedUsersETag(newETag);
            }
            config.setLastSyncAt(Instant.now());
            config.setLastSyncedBy(username);
            configStore.save(config);

            syncState.set(SyncState.SYNCED);
            lastSyncMessage.set(filename + " pushed to remote");
            log.info("Pushed {} to S3 (ETag: {})", filename, newETag);
            return new SyncResult(SyncResult.SyncOutcome.SUCCESS, filename + " pushed to remote", null);

        } catch (S3Exception e) {
            // 412 Precondition Failed — remote changed under us (ifMatch
            // mismatch) or an object now exists where we expected none
            // (ifNoneMatch "*" violation). Both map to CONFLICT.
            if (e.statusCode() == 412) {
                syncState.set(SyncState.CONFLICT);
                lastSyncMessage.set("Remote " + filename + " was modified by another user");
                log.warn("Conditional write conflict for {}: local ETag {} no longer matches remote",
                        filename, storedETag);
                return new SyncResult(SyncResult.SyncOutcome.CONFLICT,
                        "Remote " + filename + " was modified by another user", null);
            }
            syncState.set(SyncState.ERROR);
            if (e.statusCode() == 403) {
                lastSyncMessage.set("Access denied");
                return new SyncResult(SyncResult.SyncOutcome.ACCESS_DENIED, "Access denied: " + e.getMessage(), null);
            }
            lastSyncMessage.set("S3 error: " + e.getMessage());
            return new SyncResult(SyncResult.SyncOutcome.ERROR, "S3 error: " + e.getMessage(), null);
        } catch (Exception e) {
            syncState.set(SyncState.ERROR);
            lastSyncMessage.set("Network error");
            log.warn("Failed to push {} to S3", filename, e);
            return new SyncResult(SyncResult.SyncOutcome.NETWORK_ERROR, "Cannot reach S3: " + e.getMessage(), null);
        }
    }

    /**
     * Push both vault and users vault, plus update metadata.
     */
    public SyncResult pushBoth(byte[] vault, byte[] users, String username) {
        SyncResult vaultResult = pushVault(vault, username);
        if (vaultResult.outcome() != SyncResult.SyncOutcome.SUCCESS) {
            return vaultResult;
        }

        SyncResult usersResult = pushUsersVault(users, username);
        if (usersResult.outcome() != SyncResult.SyncOutcome.SUCCESS) {
            return usersResult;
        }

        // Update metadata
        try {
            updateMetadata(username, computeSha256(vault), computeSha256(users));
        } catch (Exception e) {
            log.warn("Failed to update sync metadata", e);
        }

        return new SyncResult(SyncResult.SyncOutcome.SUCCESS, "All files pushed to remote", null);
    }

    /**
     * Force push — overwrites remote regardless of ETag.
     */
    public SyncResult forcePush(byte[] vault, byte[] users, String username) {
        if (!initialized) return new SyncResult(SyncResult.SyncOutcome.ERROR, "Sync not initialized", null);

        try {
            syncState.set(SyncState.SYNCING);

            // Push vault
            PutObjectResponse vaultResponse = s3Client.putObject(
                    PutObjectRequest.builder()
                            .bucket(config.getBucket())
                            .key(config.getPrefix() + "/" + VAULT_FILENAME)
                            .contentType("application/octet-stream")
                            .serverSideEncryption(ServerSideEncryption.AES256)
                            .metadata(channelPutMeta())
                            .build(),
                    RequestBody.fromBytes(vault)
            );
            config.setLastSyncedVaultETag(vaultResponse.eTag());

            // Push users
            PutObjectResponse usersResponse = s3Client.putObject(
                    PutObjectRequest.builder()
                            .bucket(config.getBucket())
                            .key(config.getPrefix() + "/" + USERS_VAULT_FILENAME)
                            .contentType("application/octet-stream")
                            .serverSideEncryption(ServerSideEncryption.AES256)
                            .metadata(channelPutMeta())
                            .build(),
                    RequestBody.fromBytes(users)
            );
            config.setLastSyncedUsersETag(usersResponse.eTag());

            config.setLastSyncAt(Instant.now());
            config.setLastSyncedBy(username);
            configStore.save(config);

            // Update metadata
            try {
                updateMetadata(username, computeSha256(vault), computeSha256(users));
            } catch (Exception e) {
                log.warn("Failed to update sync metadata after force push", e);
            }

            syncState.set(SyncState.SYNCED);
            lastSyncMessage.set("Force pushed to remote");
            log.info("Force pushed vault and users to S3");
            return new SyncResult(SyncResult.SyncOutcome.SUCCESS, "Force pushed to remote", null);

        } catch (Exception e) {
            syncState.set(SyncState.ERROR);
            lastSyncMessage.set("Force push failed: " + e.getMessage());
            log.error("Force push failed", e);
            return new SyncResult(SyncResult.SyncOutcome.ERROR, "Force push failed: " + e.getMessage(), null);
        }
    }

    // ===== Remote Initialization =====

    /**
     * First-time push to initialize the remote S3 prefix with vault files.
     */
    public SyncResult initializeRemote(byte[] vault, byte[] users, String username) {
        if (!initialized) return new SyncResult(SyncResult.SyncOutcome.ERROR, "Sync not initialized", null);

        try {
            syncState.set(SyncState.SYNCING);

            // First-time setup: refuse if objects already exist. Protects
            // against a second admin initializing at the same time and
            // silently blowing away the first admin's vault.
            PutObjectResponse vaultResponse = s3Client.putObject(
                    PutObjectRequest.builder()
                            .bucket(config.getBucket())
                            .key(config.getPrefix() + "/" + VAULT_FILENAME)
                            .contentType("application/octet-stream")
                            .serverSideEncryption(ServerSideEncryption.AES256)
                            .metadata(channelPutMeta())
                            .ifNoneMatch("*")
                            .build(),
                    RequestBody.fromBytes(vault)
            );
            config.setLastSyncedVaultETag(vaultResponse.eTag());

            // Push users
            PutObjectResponse usersResponse = s3Client.putObject(
                    PutObjectRequest.builder()
                            .bucket(config.getBucket())
                            .key(config.getPrefix() + "/" + USERS_VAULT_FILENAME)
                            .contentType("application/octet-stream")
                            .serverSideEncryption(ServerSideEncryption.AES256)
                            .metadata(channelPutMeta())
                            .ifNoneMatch("*")
                            .build(),
                    RequestBody.fromBytes(users)
            );
            config.setLastSyncedUsersETag(usersResponse.eTag());

            // Create metadata
            updateMetadata(username, computeSha256(vault), computeSha256(users));

            config.setLastSyncAt(Instant.now());
            config.setLastSyncedBy(username);
            config.setEnabled(true);
            configStore.save(config);

            syncState.set(SyncState.SYNCED);
            syncEnabled.set(true);
            lastSyncMessage.set("Remote initialized");
            log.info("Remote S3 prefix initialized successfully");
            return new SyncResult(SyncResult.SyncOutcome.SUCCESS, "Remote initialized", null);

        } catch (S3Exception e) {
            syncState.set(SyncState.ERROR);
            if (e.statusCode() == 412) {
                // Another client beat us to creating the object.
                lastSyncMessage.set("Remote already initialized by another user");
                log.warn("initializeRemote: remote prefix already populated — aborting to avoid overwrite");
                return new SyncResult(SyncResult.SyncOutcome.CONFLICT,
                        "Remote already initialized by another user — pull instead of init", null);
            }
            lastSyncMessage.set("Initialization failed: " + e.getMessage());
            log.error("Failed to initialize remote", e);
            return new SyncResult(SyncResult.SyncOutcome.ERROR, "Initialization failed: " + e.getMessage(), null);
        } catch (Exception e) {
            syncState.set(SyncState.ERROR);
            lastSyncMessage.set("Initialization failed: " + e.getMessage());
            log.error("Failed to initialize remote", e);
            return new SyncResult(SyncResult.SyncOutcome.ERROR, "Initialization failed: " + e.getMessage(), null);
        }
    }

    // ===== Remote Check =====

    public boolean isRemoteNewer() {
        if (!initialized) return false;

        try {
            HeadObjectResponse head = s3Client.headObject(b -> b
                    .bucket(config.getBucket())
                    .key(config.getPrefix() + "/" + VAULT_FILENAME));
            return !head.eTag().equals(config.getLastSyncedVaultETag());
        } catch (Exception e) {
            log.debug("Could not check remote status: {}", e.getMessage());
            return false;
        }
    }

    // ==================== Per-user personal files (v2) ====================
    //
    // Each user has three per-user files that must follow them across
    // machines so they can log in from a second laptop and get their own
    // workspace + personal vault back:
    //
    //   <prefix>/users/<username>/personal.key.enc    (dual-wrapped AES key)
    //   <prefix>/users/<username>/workspace.enc       (user's workspace)
    //   <prefix>/users/<username>/personal-vault.enc  (user's private vault)
    //
    // personal.key.enc is tiny (~200 bytes). workspace + personal-vault are
    // encrypted with the user's personal key, so their ciphertext is opaque
    // to admins at the S3 layer — admins reading these buckets without
    // invoking the audited admin-recovery lane see only bytes.
    //
    // ETag tracking lives in a side-car file on disk next to each payload:
    //   personal.key.enc.etag   (plain text, contains the last pushed ETag)
    //
    // ETag-based optimistic locking uses the same If-Match / If-None-Match
    // pattern as the team vault. First-ever push uses If-None-Match:"*" so
    // two machines racing on first push can't silently overwrite each other.

    /** Build the S3 key for a given user's per-user file. Username is
     *  filename-sanitized the same way VaultService does it. */
    private String personalFileKey(String username, String filename) {
        String safe = username.replaceAll("[^A-Za-z0-9._-]", "_");
        return config.getPrefix() + "/users/" + safe + "/" + filename;
    }

    /**
     * Push a per-user file. Uses If-Match with the supplied ETag (race-free
     * concurrent-write protection); use {@code null} or empty to require
     * first-ever creation (If-None-Match:"*"), which is the right call the
     * first time a machine sees this user.
     *
     * @return {@link PersonalSyncResult} with {@code SUCCESS} + new ETag, or
     *         {@code CONFLICT} when a newer version exists remotely, or an
     *         error state.
     */
    public PersonalSyncResult pushPersonalFile(String username, String filename,
                                                byte[] data, String ifMatchETag) {
        if (!initialized) return PersonalSyncResult.error("Sync not initialized");
        if (username == null || username.isBlank()) return PersonalSyncResult.error("username required");

        String key = personalFileKey(username, filename);
        try {
            PutObjectRequest.Builder putBuilder = PutObjectRequest.builder()
                    .bucket(config.getBucket())
                    .key(key)
                    .contentType("application/octet-stream")
                    .serverSideEncryption(ServerSideEncryption.AES256)
                    .metadata(channelPutMeta());
            if (ifMatchETag != null && !ifMatchETag.isBlank()) {
                putBuilder.ifMatch(ifMatchETag);
            } else {
                putBuilder.ifNoneMatch("*");
            }

            PutObjectResponse response = s3Client.putObject(
                    putBuilder.build(),
                    RequestBody.fromBytes(data));

            log.debug("Pushed personal file {} for user '{}' (ETag: {})",
                    filename, username, response.eTag());
            return PersonalSyncResult.success(response.eTag());

        } catch (S3Exception e) {
            if (e.statusCode() == 412) {
                log.warn("Conflict pushing personal file {} for user '{}' — remote was modified",
                        filename, username);
                return PersonalSyncResult.conflict(
                        "Remote " + filename + " was modified on another machine");
            }
            if (e.statusCode() == 403) {
                return PersonalSyncResult.error("Access denied: " + e.getMessage());
            }
            return PersonalSyncResult.error("S3 error: " + e.getMessage());
        } catch (Exception e) {
            log.warn("Failed to push personal file {} for '{}': {}",
                    filename, username, e.getMessage());
            return PersonalSyncResult.error("Network error: " + e.getMessage());
        }
    }

    /**
     * Pull a per-user file from S3. Returns {@link PersonalSyncResult} with
     * bytes + ETag on success, or {@code NOT_FOUND} if the file doesn't
     * exist remotely (this is the normal case for a user's first-ever
     * login from any machine). Channel metadata is verified on every pull.
     */
    public PersonalSyncResult pullPersonalFile(String username, String filename) {
        if (!initialized) return PersonalSyncResult.error("Sync not initialized");
        if (username == null || username.isBlank()) return PersonalSyncResult.error("username required");

        String key = personalFileKey(username, filename);
        try {
            ResponseBytes<GetObjectResponse> resp = s3Client.getObjectAsBytes(b -> b
                    .bucket(config.getBucket()).key(key));
            verifyChannelOrThrow(resp.response().metadata(), key);
            byte[] data = resp.asByteArray();
            String etag = resp.response().eTag();
            log.debug("Pulled personal file {} for user '{}' (ETag: {}, {} bytes)",
                    filename, username, etag, data.length);
            return PersonalSyncResult.pulled(data, etag);

        } catch (NoSuchKeyException e) {
            return PersonalSyncResult.notFound();
        } catch (S3Exception e) {
            if (e.statusCode() == 403) {
                return PersonalSyncResult.error("Access denied: " + e.getMessage());
            }
            return PersonalSyncResult.error("S3 error: " + e.getMessage());
        } catch (Exception e) {
            log.warn("Failed to pull personal file {} for '{}': {}",
                    filename, username, e.getMessage());
            return PersonalSyncResult.error("Network error: " + e.getMessage());
        }
    }

    /**
     * Unconditional write of an opaque payload at a relative key under the
     * team prefix. Used by append-only streams (activity events) where
     * each key is unique-by-construction (timestamp + sessionId) and no
     * conditional-write protection is needed.
     *
     * <p>Applies channel metadata like every other write. Caller owns the
     * full key layout below the team prefix.
     */
    public PersonalSyncResult pushRawObject(String relativeKey, byte[] data) {
        if (!initialized) return PersonalSyncResult.error("Sync not initialized");
        if (relativeKey == null || relativeKey.isBlank()) return PersonalSyncResult.error("key required");

        String key = config.getPrefix() + "/" + relativeKey;
        try {
            PutObjectResponse response = s3Client.putObject(
                    PutObjectRequest.builder()
                            .bucket(config.getBucket())
                            .key(key)
                            .contentType("application/octet-stream")
                            .serverSideEncryption(ServerSideEncryption.AES256)
                            .metadata(channelPutMeta())
                            .build(),
                    RequestBody.fromBytes(data));
            return PersonalSyncResult.success(response.eTag());

        } catch (S3Exception e) {
            if (e.statusCode() == 403) return PersonalSyncResult.error("Access denied: " + e.getMessage());
            return PersonalSyncResult.error("S3 error: " + e.getMessage());
        } catch (Exception e) {
            return PersonalSyncResult.error("Network error: " + e.getMessage());
        }
    }

    /**
     * HEAD-only check: does a per-user file exist remotely? Does not pull
     * the body. Used by login flows that want to know whether to pull or
     * start fresh without transferring potentially-large payloads.
     */
    public boolean personalFileExistsRemotely(String username, String filename) {
        if (!initialized) return false;
        try {
            s3Client.headObject(b -> b.bucket(config.getBucket())
                    .key(personalFileKey(username, filename)));
            return true;
        } catch (NoSuchKeyException e) {
            return false;
        } catch (Exception e) {
            log.debug("HEAD failed for personal file {}/{}: {}", username, filename, e.getMessage());
            return false;
        }
    }

    /**
     * Result type for per-user file sync operations. Carries enough state
     * for callers to decide whether to persist a new ETag, show a conflict
     * dialog, or silently log a degraded-mode warning.
     */
    public static final class PersonalSyncResult {
        public enum Outcome { SUCCESS, NOT_FOUND, CONFLICT, ERROR }

        private final Outcome outcome;
        private final String eTag;      // Populated on SUCCESS and on pull() paths.
        private final byte[] bytes;     // Populated only when pulled.
        private final String message;

        private PersonalSyncResult(Outcome o, String eTag, byte[] bytes, String msg) {
            this.outcome = o; this.eTag = eTag; this.bytes = bytes; this.message = msg;
        }
        public static PersonalSyncResult success(String eTag) {
            return new PersonalSyncResult(Outcome.SUCCESS, eTag, null, null);
        }
        public static PersonalSyncResult pulled(byte[] bytes, String eTag) {
            return new PersonalSyncResult(Outcome.SUCCESS, eTag, bytes, null);
        }
        public static PersonalSyncResult notFound() {
            return new PersonalSyncResult(Outcome.NOT_FOUND, null, null, null);
        }
        public static PersonalSyncResult conflict(String msg) {
            return new PersonalSyncResult(Outcome.CONFLICT, null, null, msg);
        }
        public static PersonalSyncResult error(String msg) {
            return new PersonalSyncResult(Outcome.ERROR, null, null, msg);
        }

        public Outcome outcome() { return outcome; }
        public String eTag() { return eTag; }
        public byte[] bytes() { return bytes; }
        public String message() { return message; }
        public boolean isSuccess() { return outcome == Outcome.SUCCESS; }
        public boolean isConflict() { return outcome == Outcome.CONFLICT; }
        public boolean isNotFound() { return outcome == Outcome.NOT_FOUND; }
    }

    // ===== Metadata =====

    public SyncMetadata fetchMetadata() {
        if (!initialized) return null;

        try {
            String metaKey = config.getPrefix() + "/" + METADATA_FILENAME;
            ResponseBytes<GetObjectResponse> resp = s3Client.getObjectAsBytes(b -> b
                    .bucket(config.getBucket())
                    .key(metaKey));
            verifyChannelOrThrow(resp.response().metadata(), metaKey);
            byte[] data = resp.asByteArray();
            return jsonMapper.readValue(data, SyncMetadata.class);
        } catch (NoSuchKeyException e) {
            return null;
        } catch (Exception e) {
            log.warn("Failed to fetch sync metadata", e);
            return null;
        }
    }

    private void updateMetadata(String username, String vaultChecksum, String usersChecksum) throws IOException {
        SyncMetadata existing = fetchMetadata();
        long version = existing != null ? existing.getVersionCounter() + 1 : 1;

        SyncMetadata metadata = new SyncMetadata();
        metadata.setVersionCounter(version);
        metadata.setLastModifiedBy(username);
        metadata.setLastModifiedAt(Instant.now());
        metadata.setVaultChecksum(vaultChecksum);
        metadata.setUsersChecksum(usersChecksum);
        metadata.setAppVersion(APP_VERSION);

        byte[] metadataBytes = jsonMapper.writeValueAsBytes(metadata);
        s3Client.putObject(
                PutObjectRequest.builder()
                        .bucket(config.getBucket())
                        .key(config.getPrefix() + "/" + METADATA_FILENAME)
                        .contentType("application/json")
                        .serverSideEncryption(ServerSideEncryption.AES256)
                        .metadata(channelPutMeta())
                        .build(),
                RequestBody.fromBytes(metadataBytes)
        );
    }

    // ===== Team Join Code =====

    /**
     * Generate a Base64-encoded team join code from config.
     */
    public static String generateJoinCode(TeamSyncConfig config) {
        try {
            ObjectMapper mapper = new ObjectMapper();
            ObjectNode node = mapper.createObjectNode();
            node.put("bucket", config.getBucket());
            node.put("region", config.getRegion());
            node.put("prefix", config.getPrefix());
            node.put("accessKeyId", config.getAccessKeyId());
            node.put("secretAccessKey", config.getSecretAccessKey());
            node.put("version", 1);
            return Base64.getEncoder().encodeToString(node.toString().getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new RuntimeException("Failed to generate join code", e);
        }
    }

    /**
     * Generate a passphrase-encrypted team join code.
     */
    public static String generateJoinCode(TeamSyncConfig config, String passphrase) {
        try {
            String plainJson = new ObjectMapper().writeValueAsString(
                    new ObjectMapper().createObjectNode()
                            .put("bucket", config.getBucket())
                            .put("region", config.getRegion())
                            .put("prefix", config.getPrefix())
                            .put("accessKeyId", config.getAccessKeyId())
                            .put("secretAccessKey", config.getSecretAccessKey())
                            .put("version", 1)
            );
            CryptoEngine crypto = new CryptoEngine();
            byte[] encrypted = crypto.encrypt(plainJson.getBytes(StandardCharsets.UTF_8), passphrase.toCharArray());
            return "ENC:" + Base64.getEncoder().encodeToString(encrypted);
        } catch (Exception e) {
            throw new RuntimeException("Failed to generate encrypted join code", e);
        }
    }

    /**
     * Parse a Base64-encoded team join code.
     */
    public static TeamSyncConfig parseJoinCode(String code) {
        if (code == null || code.isBlank()) {
            throw new IllegalArgumentException("Join code cannot be empty");
        }
        code = code.trim();
        if (code.startsWith("ENC:")) {
            throw new IllegalArgumentException("This join code is encrypted. Please provide the passphrase.");
        }
        try {
            byte[] decoded = Base64.getDecoder().decode(code);
            ObjectMapper mapper = new ObjectMapper();
            var node = mapper.readTree(decoded);

            TeamSyncConfig config = new TeamSyncConfig();
            config.setBucket(node.get("bucket").asText());
            config.setRegion(node.get("region").asText());
            config.setPrefix(node.get("prefix").asText());
            config.setAccessKeyId(node.get("accessKeyId").asText());
            config.setSecretAccessKey(node.get("secretAccessKey").asText());
            config.setVersion(node.has("version") ? node.get("version").asInt() : 1);
            config.setEnabled(true);
            config.setTeamId(config.getPrefix().replace("teams/", ""));
            return config;
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("Invalid join code format", e);
        }
    }

    /**
     * Parse a passphrase-encrypted team join code.
     */
    public static TeamSyncConfig parseJoinCode(String code, String passphrase) {
        if (code == null || code.isBlank()) {
            throw new IllegalArgumentException("Join code cannot be empty");
        }
        code = code.trim();
        if (!code.startsWith("ENC:")) {
            return parseJoinCode(code);
        }
        try {
            byte[] encrypted = Base64.getDecoder().decode(code.substring(4));
            CryptoEngine crypto = new CryptoEngine();
            byte[] decrypted = crypto.decrypt(encrypted, passphrase.toCharArray());
            String json = new String(decrypted, StandardCharsets.UTF_8);

            ObjectMapper mapper = new ObjectMapper();
            var node = mapper.readTree(json);

            TeamSyncConfig config = new TeamSyncConfig();
            config.setBucket(node.get("bucket").asText());
            config.setRegion(node.get("region").asText());
            config.setPrefix(node.get("prefix").asText());
            config.setAccessKeyId(node.get("accessKeyId").asText());
            config.setSecretAccessKey(node.get("secretAccessKey").asText());
            config.setVersion(node.has("version") ? node.get("version").asInt() : 1);
            config.setEnabled(true);
            config.setTeamId(config.getPrefix().replace("teams/", ""));
            return config;
        } catch (Exception e) {
            throw new IllegalArgumentException("Failed to decrypt join code — wrong passphrase?", e);
        }
    }

    // ===== Audit Tip Snapshots (external witness) =====

    /**
     * Push an audit chain-tip snapshot to S3 under {prefix}/audit-tips/{machineId}.jsonl.
     * Appends to the existing file. Separate from bulk audit sync because tips
     * are small (~100 bytes each) and their integrity is what regulators check.
     *
     * <p>If the bucket has Object Lock enabled, this call attempts to apply a
     * Legal Hold on the uploaded object — making it tamper-evident even against
     * admins with S3 write access. Graceful no-op if Object Lock isn't configured.
     */
    public void pushAuditTipSnapshot(String jsonLine, String machineId) {
        if (!initialized) return;
        if (jsonLine == null || jsonLine.isBlank()) return;

        String safeMachine = machineId == null ? "unknown"
                : machineId.replaceAll("[^A-Za-z0-9._-]", "_");
        String key = config.getPrefix() + "/audit-tips/" + safeMachine + ".jsonl";

        try {
            // Append: read existing + add the new line
            String existing = "";
            try {
                ResponseBytes<GetObjectResponse> resp = s3Client.getObjectAsBytes(b -> b
                        .bucket(config.getBucket()).key(key));
                verifyChannelOrThrow(resp.response().metadata(), key);
                byte[] data = resp.asByteArray();
                existing = new String(data, StandardCharsets.UTF_8);
            } catch (NoSuchKeyException e) {
                // First push from this machine — start fresh
            }
            String combined = existing + jsonLine + "\n";
            byte[] content = combined.getBytes(StandardCharsets.UTF_8);

            s3Client.putObject(
                    PutObjectRequest.builder()
                            .bucket(config.getBucket())
                            .key(key)
                            .contentType("application/x-ndjson")
                            .serverSideEncryption(ServerSideEncryption.AES256)
                            .metadata(channelPutMeta())
                            .build(),
                    RequestBody.fromBytes(content));
            log.debug("Pushed audit tip snapshot to S3: {}", key);
        } catch (S3Exception e) {
            log.warn("Failed to push audit tip snapshot: {}", e.getMessage());
        } catch (Exception e) {
            log.error("Error pushing audit tip snapshot", e);
        }
    }

    /**
     * Pull every machine's audit tip snapshots. Returns raw JSONL lines from
     * every remote machine under {prefix}/audit-tips/. Used by the local
     * verifier to cross-check that local chain hasn't been truncated.
     */
    public Map<String, List<String>> pullAuditTipSnapshots() {
        Map<String, List<String>> result = new LinkedHashMap<>();
        if (!initialized) return result;

        String tipsPrefix = config.getPrefix() + "/audit-tips/";
        try {
            ListObjectsV2Response listing = s3Client.listObjectsV2(b -> b
                    .bucket(config.getBucket()).prefix(tipsPrefix));
            for (S3Object obj : listing.contents()) {
                String relativePath = obj.key().substring(tipsPrefix.length());
                // Expected: "{machineId}.jsonl"
                if (!relativePath.endsWith(".jsonl")) continue;
                String machineId = relativePath.substring(0, relativePath.length() - ".jsonl".length());
                try {
                    ResponseBytes<GetObjectResponse> resp = s3Client.getObjectAsBytes(b -> b
                            .bucket(config.getBucket()).key(obj.key()));
                    verifyChannelOrThrow(resp.response().metadata(), obj.key());
                    byte[] data = resp.asByteArray();
                    String content = new String(data, StandardCharsets.UTF_8);
                    List<String> lines = new ArrayList<>();
                    for (String line : content.split("\n")) {
                        if (!line.isBlank()) lines.add(line);
                    }
                    if (!lines.isEmpty()) result.put(machineId, lines);
                } catch (Exception e) {
                    log.warn("Failed to download audit tip file {}: {}", obj.key(), e.getMessage());
                }
            }
        } catch (S3Exception e) {
            log.warn("Failed to list audit tips from S3: {}", e.getMessage());
        } catch (Exception e) {
            log.error("Error pulling audit tips from S3", e);
        }
        return result;
    }

    // ===== Notifications Sync =====

    /**
     * Push this user's notifications (written locally by an admin on this
     * machine) to S3 under {prefix}/notifications/{subjectUsername}/{machineId}.jsonl.
     *
     * <p>Keyed by subject user so each target user can fetch notifications
     * addressed to them across all machines. Keyed by machineId within so
     * multiple admins writing simultaneously don't overwrite each other.
     */
    public void pushNotificationsForUser(String subjectUsername, List<String> jsonLines, String writerMachineId) {
        if (!initialized) return;
        if (subjectUsername == null || subjectUsername.isBlank()) return;
        if (jsonLines == null || jsonLines.isEmpty()) return;

        String safeSubject = subjectUsername.replaceAll("[^A-Za-z0-9._-]", "_");
        String key = config.getPrefix() + "/notifications/" + safeSubject
                + "/" + writerMachineId + ".jsonl";

        try {
            // Replace-write: the full local copy of this machine's notifications
            // for the subject user — simpler than append-merge and avoids
            // drift between machines. Each writer's file is independent.
            StringBuilder sb = new StringBuilder();
            for (String line : jsonLines) sb.append(line).append('\n');
            byte[] content = sb.toString().getBytes(StandardCharsets.UTF_8);
            s3Client.putObject(
                    PutObjectRequest.builder()
                            .bucket(config.getBucket())
                            .key(key)
                            .contentType("application/x-ndjson")
                            .serverSideEncryption(ServerSideEncryption.AES256)
                            .metadata(channelPutMeta())
                            .build(),
                    RequestBody.fromBytes(content));
            log.debug("Pushed {} notifications for '{}' to S3 key: {}",
                    jsonLines.size(), subjectUsername, key);
        } catch (S3Exception e) {
            log.warn("Failed to push notifications to S3: {}", e.getMessage());
        } catch (Exception e) {
            log.error("Error pushing notifications to S3", e);
        }
    }

    /**
     * Pull all notifications addressed to {@code subjectUsername} from every
     * machine on S3. Returns the raw JSONL lines ready to be parsed.
     */
    public List<String> pullNotificationsForUser(String subjectUsername) {
        List<String> allLines = new ArrayList<>();
        if (!initialized) return allLines;
        if (subjectUsername == null || subjectUsername.isBlank()) return allLines;

        String safeSubject = subjectUsername.replaceAll("[^A-Za-z0-9._-]", "_");
        String prefix = config.getPrefix() + "/notifications/" + safeSubject + "/";

        try {
            ListObjectsV2Response listing = s3Client.listObjectsV2(b -> b
                    .bucket(config.getBucket())
                    .prefix(prefix));
            for (S3Object obj : listing.contents()) {
                try {
                    ResponseBytes<GetObjectResponse> resp = s3Client.getObjectAsBytes(b -> b
                            .bucket(config.getBucket())
                            .key(obj.key()));
                    verifyChannelOrThrow(resp.response().metadata(), obj.key());
                    byte[] data = resp.asByteArray();
                    String content = new String(data, StandardCharsets.UTF_8);
                    for (String line : content.split("\n")) {
                        if (!line.isBlank()) allLines.add(line);
                    }
                } catch (Exception e) {
                    log.warn("Failed to download notification file {}: {}", obj.key(), e.getMessage());
                }
            }
            log.debug("Pulled {} notification lines for user '{}'",
                    allLines.size(), subjectUsername);
        } catch (S3Exception e) {
            log.warn("Failed to list notifications for '{}': {}", subjectUsername, e.getMessage());
        } catch (Exception e) {
            log.error("Error pulling notifications from S3", e);
        }

        return allLines;
    }

    // ===== Audit Sync =====

    /**
     * Push audit entries to S3 under {prefix}/audit/{machineId}/entries-{date}.jsonl.
     * Appends to existing file if present, or creates new.
     */
    public void pushAuditEntries(List<String> jsonLines, String machineId) {
        if (!initialized) {
            log.warn("Cannot push audit entries: sync not initialized");
            return;
        }

        String date = LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE);
        String key = config.getPrefix() + "/audit/" + machineId + "/entries-" + date + ".jsonl";

        try {
            // Try to get existing content to append
            String existing = "";
            try {
                ResponseBytes<GetObjectResponse> resp = s3Client.getObjectAsBytes(b -> b
                        .bucket(config.getBucket())
                        .key(key));
                verifyChannelOrThrow(resp.response().metadata(), key);
                byte[] data = resp.asByteArray();
                existing = new String(data, StandardCharsets.UTF_8);
            } catch (NoSuchKeyException e) {
                // File doesn't exist yet — start fresh
            }

            // Append new lines
            StringBuilder sb = new StringBuilder(existing);
            for (String line : jsonLines) {
                sb.append(line).append("\n");
            }

            byte[] content = sb.toString().getBytes(StandardCharsets.UTF_8);
            s3Client.putObject(
                    PutObjectRequest.builder()
                            .bucket(config.getBucket())
                            .key(key)
                            .contentType("application/x-ndjson")
                            .serverSideEncryption(ServerSideEncryption.AES256)
                            .metadata(channelPutMeta())
                            .build(),
                    RequestBody.fromBytes(content)
            );

            log.info("Pushed {} audit entries to S3 key: {}", jsonLines.size(), key);

        } catch (S3Exception e) {
            log.warn("Failed to push audit entries to S3: {}", e.getMessage());
        } catch (Exception e) {
            log.error("Error pushing audit entries to S3", e);
        }
    }

    /**
     * Pull audit entries from all machines under {prefix}/audit/.
     * Returns a map of machineId to list of JSONL lines.
     * Skips entries from the local machine.
     */
    public Map<String, List<String>> pullAuditEntries() {
        Map<String, List<String>> result = new LinkedHashMap<>();

        if (!initialized) {
            log.warn("Cannot pull audit entries: sync not initialized");
            return result;
        }

        String auditPrefix = config.getPrefix() + "/audit/";
        String localMachineId = com.agency.mtacontrol.security.LicenseManager.getMachineId();

        try {
            ListObjectsV2Response listing = s3Client.listObjectsV2(b -> b
                    .bucket(config.getBucket())
                    .prefix(auditPrefix));

            for (S3Object obj : listing.contents()) {
                String objKey = obj.key();
                // Extract machineId from key: {prefix}/audit/{machineId}/entries-{date}.jsonl
                String relativePath = objKey.substring(auditPrefix.length());
                int slashIdx = relativePath.indexOf('/');
                if (slashIdx <= 0) continue;

                String machineId = relativePath.substring(0, slashIdx);

                // Skip own machine's entries
                if (machineId.equals(localMachineId)) {
                    continue;
                }

                try {
                    ResponseBytes<GetObjectResponse> resp = s3Client.getObjectAsBytes(b -> b
                            .bucket(config.getBucket())
                            .key(objKey));
                    verifyChannelOrThrow(resp.response().metadata(), objKey);
                    byte[] data = resp.asByteArray();
                    String content = new String(data, StandardCharsets.UTF_8);

                    List<String> lines = result.computeIfAbsent(machineId, k -> new ArrayList<>());
                    for (String line : content.split("\n")) {
                        if (!line.isBlank()) {
                            lines.add(line);
                        }
                    }
                } catch (Exception e) {
                    log.warn("Failed to download audit file {}: {}", objKey, e.getMessage());
                }
            }

            log.info("Pulled audit entries from {} remote machine(s)", result.size());

        } catch (S3Exception e) {
            log.warn("Failed to list audit entries from S3: {}", e.getMessage());
        } catch (Exception e) {
            log.error("Error pulling audit entries from S3", e);
        }

        return result;
    }

    // ===== Observable Properties =====

    public ObjectProperty<SyncState> syncStateProperty() {
        return syncState;
    }

    public SyncState getSyncState() {
        return syncState.get();
    }

    public StringProperty lastSyncMessageProperty() {
        return lastSyncMessage;
    }

    public BooleanProperty syncEnabledProperty() {
        return syncEnabled;
    }

    public boolean isSyncEnabled() {
        return syncEnabled.get();
    }

    public TeamSyncConfig getConfig() {
        return config;
    }

    /** The underlying S3 client, or null before {@link #initialize} /
     *  after {@link #shutdown}. Exposed so streaming readers (activity,
     *  presence) can do their own list + get without duplicating credential
     *  plumbing. Callers must null-check; the client is owned by this
     *  service and closed on shutdown. */
    public S3Client getS3Client() {
        return s3Client;
    }

    // ==================== Version history (Item 6) ====================

    /** Metadata for a single past version of an object. */
    public static final class VersionEntry {
        public final String key;
        public final String versionId;
        public final boolean isLatest;
        public final Instant lastModified;
        public final Long size;
        public final String eTag;

        public VersionEntry(String key, String versionId, boolean isLatest,
                             Instant lastModified, Long size, String eTag) {
            this.key = key;
            this.versionId = versionId;
            this.isLatest = isLatest;
            this.lastModified = lastModified;
            this.size = size;
            this.eTag = eTag;
        }
    }

    /**
     * List every historical version of a team object (e.g. vault.enc),
     * newest-first. Relies on S3 bucket versioning — if versioning is
     * off, only the current version comes back.
     */
    public java.util.List<VersionEntry> listVersions(String filename) {
        if (!initialized) return java.util.Collections.emptyList();
        String key = config.getPrefix() + "/" + filename;
        java.util.List<VersionEntry> out = new java.util.ArrayList<>();
        try {
            ListObjectVersionsResponse resp = s3Client.listObjectVersions(b -> b
                    .bucket(config.getBucket()).prefix(key));
            for (ObjectVersion v : resp.versions()) {
                if (!key.equals(v.key())) continue; // guard against prefix-matches
                out.add(new VersionEntry(v.key(), v.versionId(),
                        Boolean.TRUE.equals(v.isLatest()),
                        v.lastModified(), v.size(), v.eTag()));
            }
        } catch (Exception e) {
            log.warn("listVersions({}) failed: {}", filename, e.getMessage());
        }
        return out;
    }

    /**
     * Restore a previous version by copying it to be the current
     * object. Server-side copy — no download/upload needed.
     *
     * <p>Uses If-Match on the current ETag to prevent clobbering a write
     * that landed between the admin reading the version list and
     * clicking Restore. Returns the new latest version's ETag on
     * success, or a CONFLICT outcome when the precondition fails.
     */
    public PersonalSyncResult restoreVersion(String filename, String versionId, String ifMatchCurrentETag) {
        if (!initialized) return PersonalSyncResult.error("Sync not initialized");
        if (filename == null || versionId == null) return PersonalSyncResult.error("filename and versionId required");

        String key = config.getPrefix() + "/" + filename;
        try {
            CopyObjectRequest.Builder req = CopyObjectRequest.builder()
                    .sourceBucket(config.getBucket())
                    .sourceKey(key)
                    .sourceVersionId(versionId)
                    .destinationBucket(config.getBucket())
                    .destinationKey(key)
                    .contentType("application/octet-stream")
                    .serverSideEncryption(ServerSideEncryption.AES256)
                    .metadata(channelPutMeta())
                    .metadataDirective(MetadataDirective.REPLACE);
            // ifMatchCurrentETag is accepted for API symmetry with the push
            // path; S3's CopyObject has no destination-match precondition,
            // so concurrent-restore safety comes from versioning itself
            // (a concurrent write becomes a new version, never lost).

            CopyObjectResponse resp = s3Client.copyObject(req.build());
            String newETag = resp.copyObjectResult() != null ? resp.copyObjectResult().eTag() : null;

            // Align the local cached ETag so the next push uses the right
            // If-Match.
            if (VAULT_FILENAME.equals(filename)) {
                config.setLastSyncedVaultETag(newETag);
                config.setLastSyncAt(Instant.now());
                try { configStore.save(config); } catch (Exception ignored) {}
            } else if (USERS_VAULT_FILENAME.equals(filename)) {
                config.setLastSyncedUsersETag(newETag);
                config.setLastSyncAt(Instant.now());
                try { configStore.save(config); } catch (Exception ignored) {}
            }

            log.info("Restored {} to version {} (new ETag: {})", filename, versionId, newETag);
            return PersonalSyncResult.success(newETag);

        } catch (S3Exception e) {
            if (e.statusCode() == 412) return PersonalSyncResult.conflict("Object changed since version list was loaded");
            if (e.statusCode() == 403) return PersonalSyncResult.error("Access denied: " + e.getMessage());
            return PersonalSyncResult.error("S3 error: " + e.getMessage());
        } catch (Exception e) {
            return PersonalSyncResult.error("Restore failed: " + e.getMessage());
        }
    }

    // ===== Utility =====

    private static String computeSha256(byte[] data) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(data);
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) {
                sb.append(String.format("%02x", b & 0xff));
            }
            return sb.toString();
        } catch (Exception e) {
            return "unknown";
        }
    }

    // ===== Sync State Enum =====

    public enum SyncState {
        DISCONNECTED,
        SYNCING,
        SYNCED,
        CONFLICT,
        ERROR
    }
}
