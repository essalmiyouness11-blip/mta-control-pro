package com.agency.mtacontrol.service.cloud;

import com.agency.mtacontrol.model.Credentials;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.client.config.ClientOverrideConfiguration;
import software.amazon.awssdk.http.SdkHttpClient;
import software.amazon.awssdk.http.apache.ApacheHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.ec2.Ec2Client;
import software.amazon.awssdk.services.sts.StsClient;
import software.amazon.awssdk.services.sts.model.GetCallerIdentityResponse;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Factory for creating AWS SDK clients.
 * Supports both static credentials and session-based credentials from AWSSessionManager.
 * Caches EC2 clients per region to avoid creating new clients per call.
 */
public class AWSClientFactory {

    private final AwsCredentialsProvider credentialsProvider;
    private final Region region;

    // Client cache: region -> Ec2Client (avoids creating new client per call)
    private final Map<String, Ec2Client> ec2ClientCache = new ConcurrentHashMap<>();

    /**
     * Creates factory using static AWS credentials (legacy).
     */
    public AWSClientFactory(Credentials.AwsCredentials credentials) {
        this.credentialsProvider = StaticCredentialsProvider.create(
                AwsBasicCredentials.create(
                        credentials.getAccessKeyId(),
                        credentials.getSecretAccessKey()
                )
        );
        this.region = Region.of(credentials.getRegion() != null ?
                credentials.getRegion() : "eu-west-1");
    }

    /**
     * Creates factory using session-based credentials from AWSSessionManager.
     * This is the preferred method for MFA-authenticated sessions.
     * Also checks CloudAccountRegistry for active sessions.
     */
    public AWSClientFactory(AWSSessionManager sessionManager) {
        // First check CloudAccountRegistry for active sessions
        CloudAccountRegistry registry = CloudAccountRegistry.getInstance();
        AWSSessionManager activeSessionManager = registry != null ? registry.getActiveSessionManager() : null;

        if (activeSessionManager != null && activeSessionManager.hasActiveSession()) {
            // Use credentials from the active account in registry
            this.credentialsProvider = activeSessionManager.getSessionCredentialsProvider();
            this.region = activeSessionManager.getRegion();
        } else if (sessionManager.hasActiveSession()) {
            // Fall back to legacy session manager
            this.credentialsProvider = sessionManager.getSessionCredentialsProvider();
            this.region = sessionManager.getRegion();
        } else {
            throw new IllegalStateException("No active AWS session. Start a session with MFA first.");
        }
    }

    /**
     * Creates factory with explicit credentials provider and region.
     */
    public AWSClientFactory(AwsCredentialsProvider credentialsProvider, Region region) {
        this.credentialsProvider = credentialsProvider;
        this.region = region;
    }

    /**
     * Creates or retrieves a cached EC2 client for the default region.
     * Callers should NOT close the returned client — it is managed by this factory.
     * Call {@link #close()} to release all cached clients.
     */
    // Timeout configuration — fail fast on network issues instead of hanging
    private static final ClientOverrideConfiguration CLIENT_CONFIG = ClientOverrideConfiguration.builder()
            .apiCallTimeout(Duration.ofSeconds(15))        // Total call timeout
            .apiCallAttemptTimeout(Duration.ofSeconds(10))  // Per-attempt timeout
            .build();

    /**
     * Shared HTTP client for all EC2/STS clients built through this factory.
     * Default AWS SDK pool is ~50 connections per client; for a desktop app
     * that issues maybe 2-3 concurrent calls, that's wasteful native memory
     * (~1MB per connection's TLS context + buffers). 10 is plenty.
     *
     * <p>Lazily initialized so test code that never makes a real API call
     * doesn't pay the HTTP-client-creation cost.
     */
    private static volatile SdkHttpClient sharedHttpClient;

    private static SdkHttpClient getSharedHttpClient() {
        SdkHttpClient client = sharedHttpClient;
        if (client == null) {
            synchronized (AWSClientFactory.class) {
                client = sharedHttpClient;
                if (client == null) {
                    client = ApacheHttpClient.builder()
                            .maxConnections(10)
                            .connectionTimeout(Duration.ofSeconds(10))
                            .connectionAcquisitionTimeout(Duration.ofSeconds(5))
                            .build();
                    sharedHttpClient = client;
                }
            }
        }
        return client;
    }

    public Ec2Client createEc2Client() {
        // Build a fresh client per call. Caching was previously used here for
        // throughput, but it surfaced "ScheduledFutureTask … rejected from
        // ScheduledThreadPoolExecutor[Terminated]" errors whenever any path
        // (try-with-resources, factory.close(), STS credential refresh, idle
        // teardown by the SDK) terminated the cached client's internal
        // timeout scheduler — leaving the next caller with a dead reference.
        // The actual cost saved by caching was negligible (the heavy resource
        // is the HTTP connection pool, which we share via the static
        // sharedHttpClient anyway).
        return Ec2Client.builder()
                .region(region)
                .credentialsProvider(credentialsProvider)
                .overrideConfiguration(CLIENT_CONFIG)
                .httpClient(getSharedHttpClient())
                .build();
    }

    /** Build a fresh EC2 client for a specific region — see {@link #createEc2Client()}. */
    public Ec2Client createEc2Client(String regionName) {
        return Ec2Client.builder()
                .region(Region.of(regionName))
                .credentialsProvider(credentialsProvider)
                .overrideConfiguration(CLIENT_CONFIG)
                .httpClient(getSharedHttpClient())
                .build();
    }

    /**
     * No-op: kept for API compatibility. Clients are no longer cached, so
     * there's nothing to close at the factory level. The shared HTTP client
     * (static, used across factories) is intentionally never closed during
     * normal operation — see {@link #getSharedHttpClient()}.
     */
    public void close() {
        ec2ClientCache.clear();
    }

    /**
     * Creates an STS client for identity verification. Uses the shared HTTP
     * client so STS calls share the same connection pool as EC2 clients.
     */
    public StsClient createStsClient() {
        return StsClient.builder()
                .region(region)
                .credentialsProvider(credentialsProvider)
                .httpClient(getSharedHttpClient())
                .build();
    }

    /**
     * Validates the credentials by calling GetCallerIdentity.
     */
    public GetCallerIdentityResponse validateCredentials() {
        try (StsClient stsClient = createStsClient()) {
            return stsClient.getCallerIdentity();
        }
    }

    /**
     * Returns the configured region.
     */
    public Region getRegion() {
        return region;
    }
}
