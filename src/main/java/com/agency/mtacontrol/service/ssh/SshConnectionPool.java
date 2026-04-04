package com.agency.mtacontrol.service.ssh;

import com.agency.mtacontrol.model.Credentials;
import com.agency.mtacontrol.service.NetworkHealthCheck;
import net.schmizz.sshj.SSHClient;
import net.schmizz.sshj.transport.verification.HostKeyVerifier;
import net.schmizz.sshj.userauth.keyprovider.KeyProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * SSH connection pool that reuses authenticated SSH sessions.
 *
 * Instead of connecting/authenticating/disconnecting for every command,
 * connections are kept alive and reused across operations. This dramatically
 * reduces latency for bulk operations and PMTA monitoring workflows.
 *
 * Features:
 * - Per-host connection pooling with configurable max connections
 * - Automatic health checks before returning connections
 * - Idle connection reaping (closes connections unused for too long)
 * - Automatic reconnection on stale/broken connections
 * - Thread-safe borrowing and returning of connections
 * - TOFU (Trust On First Use) host key verification
 * - Graceful shutdown with connection draining
 */
public class SshConnectionPool {

    private static final Logger log = LoggerFactory.getLogger(SshConnectionPool.class);

    // Pool configuration defaults
    private static final int DEFAULT_MAX_CONNECTIONS_PER_HOST = 4;
    private static final int DEFAULT_CONNECT_TIMEOUT_MS = 30_000;
    private static final long DEFAULT_IDLE_TIMEOUT_MS = 5 * 60_000;      // 5 minutes
    private static final long DEFAULT_MAX_LIFETIME_MS = 30 * 60_000;     // 30 minutes
    private static final long REAPER_INTERVAL_MS = 60_000;               // 1 minute
    private static final long HEALTH_CHECK_INTERVAL_MS = 30_000;         // 30 seconds

    // Singleton
    private static volatile SshConnectionPool instance;

    // Pool state
    private final ConcurrentHashMap<String, HostPool> hostPools = new ConcurrentHashMap<>();
    private final ScheduledExecutorService reaper;
    private final AtomicBoolean shutdown = new AtomicBoolean(false);

    // Configuration
    private int maxConnectionsPerHost = DEFAULT_MAX_CONNECTIONS_PER_HOST;
    private int connectTimeoutMs = DEFAULT_CONNECT_TIMEOUT_MS;
    private long idleTimeoutMs = DEFAULT_IDLE_TIMEOUT_MS;
    private long maxLifetimeMs = DEFAULT_MAX_LIFETIME_MS;

    // Host key storage (shared with SshConnectionService)
    static final Map<String, String> trustedHostKeys = new ConcurrentHashMap<>();

    // Stats
    private final AtomicInteger totalCreated = new AtomicInteger(0);
    private final AtomicInteger totalReused = new AtomicInteger(0);
    private final AtomicInteger totalEvicted = new AtomicInteger(0);

    private SshConnectionPool() {
        reaper = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "ssh-pool-reaper");
            t.setDaemon(true);
            return t;
        });
        reaper.scheduleAtFixedRate(this::reapIdleConnections,
                REAPER_INTERVAL_MS, REAPER_INTERVAL_MS, TimeUnit.MILLISECONDS);
        log.info("SSH connection pool initialized (maxPerHost={}, idleTimeout={}s, maxLifetime={}s)",
                maxConnectionsPerHost, idleTimeoutMs / 1000, maxLifetimeMs / 1000);
    }

    /**
     * Get the singleton pool instance.
     */
    public static SshConnectionPool getInstance() {
        if (instance == null) {
            synchronized (SshConnectionPool.class) {
                if (instance == null) {
                    instance = new SshConnectionPool();
                }
            }
        }
        return instance;
    }

    // ==================== Public API ====================

    /**
     * Borrow an authenticated SSH connection from the pool.
     * If no idle connection is available, creates a new one.
     * The caller MUST return the connection via {@link #returnConnection(PooledConnection)}.
     *
     * @param credentials SSH credentials for the target host
     * @return A live, authenticated SSH connection
     * @throws IOException if connection cannot be established
     */
    public PooledConnection borrowConnection(Credentials.SshCredentials credentials) throws IOException {
        if (shutdown.get()) {
            throw new IOException("SSH connection pool is shut down");
        }

        String hostKey = buildHostKey(credentials);
        HostPool pool = hostPools.computeIfAbsent(hostKey, k -> new HostPool(hostKey));

        // Try to get an idle connection
        PooledConnection conn = pool.borrowIdle();
        if (conn != null) {
            if (isConnectionAlive(conn)) {
                totalReused.incrementAndGet();
                log.debug("Reused pooled SSH connection to {} (pool size: {})",
                        hostKey, pool.totalSize());
                return conn;
            } else {
                // Connection is dead, close it
                closeQuietly(conn);
                pool.removeConnection(conn);
            }
        }

        // No idle connection available — create new one if under limit
        if (pool.totalSize() >= maxConnectionsPerHost) {
            // Wait briefly for a connection to be returned
            conn = pool.waitForIdle(5000);
            if (conn != null && isConnectionAlive(conn)) {
                totalReused.incrementAndGet();
                return conn;
            }
            if (conn != null) {
                closeQuietly(conn);
                pool.removeConnection(conn);
            }
        }

        // Create a new connection
        conn = createConnection(credentials);
        pool.addConnection(conn);
        totalCreated.incrementAndGet();
        log.debug("Created new SSH connection to {} (pool size: {})",
                hostKey, pool.totalSize());
        return conn;
    }

    /**
     * Return a connection back to the pool for reuse.
     * If the connection is broken, it will be closed and discarded.
     */
    public void returnConnection(PooledConnection conn) {
        if (conn == null) return;

        if (shutdown.get() || !isConnectionAlive(conn)) {
            closeQuietly(conn);
            HostPool pool = hostPools.get(conn.hostKey);
            if (pool != null) pool.removeConnection(conn);
            return;
        }

        // Check max lifetime
        if (System.currentTimeMillis() - conn.createdAt > maxLifetimeMs) {
            closeQuietly(conn);
            HostPool pool = hostPools.get(conn.hostKey);
            if (pool != null) pool.removeConnection(conn);
            totalEvicted.incrementAndGet();
            log.debug("Evicted SSH connection to {} (max lifetime exceeded)", conn.hostKey);
            return;
        }

        conn.lastUsed = System.currentTimeMillis();
        conn.inUse = false;

        HostPool pool = hostPools.get(conn.hostKey);
        if (pool != null) {
            pool.returnToIdle(conn);
        } else {
            closeQuietly(conn);
        }
    }

    /**
     * Invalidate and close a specific connection (e.g., after an unrecoverable error).
     */
    public void invalidateConnection(PooledConnection conn) {
        if (conn == null) return;
        closeQuietly(conn);
        HostPool pool = hostPools.get(conn.hostKey);
        if (pool != null) pool.removeConnection(conn);
        log.debug("Invalidated SSH connection to {}", conn.hostKey);
    }

    /**
     * Evict all connections to a specific host.
     */
    public void evictHost(String host, int port) {
        String hostKey = host + ":" + port;
        HostPool pool = hostPools.remove(hostKey);
        if (pool != null) {
            pool.closeAll();
            log.info("Evicted all SSH connections to {}", hostKey);
        }
    }

    /**
     * Shutdown the pool, closing all connections.
     */
    public void shutdown() {
        if (shutdown.compareAndSet(false, true)) {
            log.info("Shutting down SSH connection pool (stats: created={}, reused={}, evicted={})",
                    totalCreated.get(), totalReused.get(), totalEvicted.get());
            reaper.shutdownNow();
            for (HostPool pool : hostPools.values()) {
                pool.closeAll();
            }
            hostPools.clear();
        }
    }

    /**
     * Get pool statistics.
     */
    public PoolStats getStats() {
        int totalActive = 0;
        int totalIdle = 0;
        int hosts = hostPools.size();
        for (HostPool pool : hostPools.values()) {
            totalActive += pool.activeCount();
            totalIdle += pool.idleCount();
        }
        return new PoolStats(hosts, totalActive, totalIdle,
                totalCreated.get(), totalReused.get(), totalEvicted.get());
    }

    // ==================== Configuration ====================

    public void setMaxConnectionsPerHost(int max) {
        this.maxConnectionsPerHost = max;
    }

    public void setIdleTimeoutMs(long ms) {
        this.idleTimeoutMs = ms;
    }

    public void setMaxLifetimeMs(long ms) {
        this.maxLifetimeMs = ms;
    }

    public void setConnectTimeoutMs(int ms) {
        this.connectTimeoutMs = ms;
    }

    // ==================== Internal ====================

    private String buildHostKey(Credentials.SshCredentials credentials) {
        return credentials.getHost() + ":" + credentials.getPort();
    }

    private PooledConnection createConnection(Credentials.SshCredentials credentials) throws IOException {
        // Resilience: Check network availability before attempting SSH connection
        if (!NetworkHealthCheck.isInternetAvailable()) {
            throw new IOException("Network unavailable — check your internet connection");
        }

        SSHClient ssh = new SSHClient();
        ssh.setConnectTimeout(connectTimeoutMs);
        ssh.setTimeout(connectTimeoutMs);

        // TOFU host key verification
        ssh.addHostKeyVerifier(new TofuHostKeyVerifier(credentials.getHost(), credentials.getPort()));

        // Connect with friendly error handling
        try {
            ssh.connect(credentials.getHost(), credentials.getPort());
        } catch (ConnectException e) {
            ssh.close();
            throw new IOException("Cannot connect to " + credentials.getHost() + ":" + credentials.getPort()
                    + " — check if the server is running and the port is correct", e);
        } catch (SocketTimeoutException e) {
            ssh.close();
            throw new IOException("Connection timed out to " + credentials.getHost() + ":" + credentials.getPort()
                    + " — the server may be unreachable or a firewall is blocking access", e);
        } catch (net.schmizz.sshj.transport.TransportException e) {
            ssh.close();
            throw new IOException("SSH transport error connecting to " + credentials.getHost()
                    + " — check host address and port", e);
        }

        // Authenticate with friendly error handling
        try {
            if ("key".equals(credentials.getAuthType())) {
                authenticateWithKey(ssh, credentials);
            } else {
                ssh.authPassword(credentials.getUsername(), credentials.getPassword());
            }
        } catch (net.schmizz.sshj.userauth.UserAuthException e) {
            ssh.close();
            throw new IOException("SSH authentication failed for " + credentials.getUsername() + "@"
                    + credentials.getHost() + " — check username, password, or key", e);
        } catch (Exception e) {
            ssh.close();
            throw new IOException("Authentication failed: " + e.getMessage(), e);
        }

        PooledConnection conn = new PooledConnection();
        conn.client = ssh;
        conn.hostKey = buildHostKey(credentials);
        conn.credentials = credentials;
        conn.createdAt = System.currentTimeMillis();
        conn.lastUsed = System.currentTimeMillis();
        conn.lastHealthCheck = System.currentTimeMillis();
        conn.inUse = true;
        return conn;
    }

    private void authenticateWithKey(SSHClient ssh, Credentials.SshCredentials credentials) throws IOException {
        String privateKeyContent = credentials.getPrivateKey();
        if (privateKeyContent == null || privateKeyContent.isEmpty()) {
            throw new IOException("Private key content is empty");
        }

        Path tempKeyFile = null;
        try {
            Set<PosixFilePermission> ownerOnly = EnumSet.of(
                    PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE);
            try {
                tempKeyFile = Files.createTempFile("ssh_pool_key_", ".pem",
                        PosixFilePermissions.asFileAttribute(ownerOnly));
            } catch (UnsupportedOperationException e) {
                tempKeyFile = Files.createTempFile("ssh_pool_key_", ".pem");
                java.io.File f = tempKeyFile.toFile();
                f.setReadable(false, false);
                f.setWritable(false, false);
                f.setExecutable(false, false);
                f.setReadable(true, true);
                f.setWritable(true, true);
            }

            Files.write(tempKeyFile, privateKeyContent.getBytes(StandardCharsets.UTF_8));

            KeyProvider keyProvider;
            String passphrase = credentials.getPassphrase();
            if (passphrase != null && !passphrase.isEmpty()) {
                keyProvider = ssh.loadKeys(tempKeyFile.toString(), passphrase);
            } else {
                keyProvider = ssh.loadKeys(tempKeyFile.toString());
            }
            ssh.authPublickey(credentials.getUsername(), keyProvider);
        } finally {
            if (tempKeyFile != null) {
                try {
                    byte[] zeros = new byte[(int) Files.size(tempKeyFile)];
                    Files.write(tempKeyFile, zeros);
                    Files.delete(tempKeyFile);
                } catch (IOException e) {
                    try { Files.deleteIfExists(tempKeyFile); } catch (IOException ignored) {}
                }
            }
        }
    }

    private boolean isConnectionAlive(PooledConnection conn) {
        if (conn.client == null) return false;
        try {
            // Check if transport is still active
            return conn.client.isConnected() && conn.client.isAuthenticated();
        } catch (Exception e) {
            return false;
        }
    }

    private void closeQuietly(PooledConnection conn) {
        if (conn != null && conn.client != null) {
            try {
                conn.client.close();
            } catch (Exception ignored) {}
        }
    }

    private void reapIdleConnections() {
        if (shutdown.get()) return;

        long now = System.currentTimeMillis();
        int reaped = 0;

        for (HostPool pool : hostPools.values()) {
            List<PooledConnection> toRemove = new ArrayList<>();

            for (PooledConnection conn : pool.getAllConnections()) {
                if (conn.inUse) continue;

                boolean expired = (now - conn.lastUsed) > idleTimeoutMs;
                boolean overLifetime = (now - conn.createdAt) > maxLifetimeMs;
                boolean dead = !isConnectionAlive(conn);

                if (expired || overLifetime || dead) {
                    toRemove.add(conn);
                }
            }

            for (PooledConnection conn : toRemove) {
                closeQuietly(conn);
                pool.removeConnection(conn);
                totalEvicted.incrementAndGet();
                reaped++;
            }
        }

        // Remove empty host pools
        hostPools.entrySet().removeIf(e -> e.getValue().totalSize() == 0);

        if (reaped > 0) {
            log.debug("SSH pool reaper: evicted {} idle/dead connections", reaped);
        }
    }

    // ==================== Inner Classes ====================

    /**
     * A pooled SSH connection wrapper.
     */
    public static class PooledConnection {
        SSHClient client;
        String hostKey;
        Credentials.SshCredentials credentials;
        long createdAt;
        long lastUsed;
        long lastHealthCheck;
        volatile boolean inUse;

        public SSHClient getClient() {
            return client;
        }

        public Credentials.SshCredentials getCredentials() {
            return credentials;
        }

        public long getAgeMs() {
            return System.currentTimeMillis() - createdAt;
        }

        public long getIdleMs() {
            return System.currentTimeMillis() - lastUsed;
        }
    }

    /**
     * Per-host connection pool.
     */
    private static class HostPool {
        private final String hostKey;
        private final List<PooledConnection> connections = new CopyOnWriteArrayList<>();
        private final BlockingQueue<PooledConnection> idleQueue = new LinkedBlockingQueue<>();

        HostPool(String hostKey) {
            this.hostKey = hostKey;
        }

        PooledConnection borrowIdle() {
            return idleQueue.poll();
        }

        PooledConnection waitForIdle(long timeoutMs) {
            try {
                return idleQueue.poll(timeoutMs, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return null;
            }
        }

        void returnToIdle(PooledConnection conn) {
            idleQueue.offer(conn);
        }

        void addConnection(PooledConnection conn) {
            connections.add(conn);
        }

        void removeConnection(PooledConnection conn) {
            connections.remove(conn);
            idleQueue.remove(conn);
        }

        List<PooledConnection> getAllConnections() {
            return new ArrayList<>(connections);
        }

        int totalSize() {
            return connections.size();
        }

        int activeCount() {
            return (int) connections.stream().filter(c -> c.inUse).count();
        }

        int idleCount() {
            return idleQueue.size();
        }

        void closeAll() {
            for (PooledConnection conn : connections) {
                try {
                    if (conn.client != null) conn.client.close();
                } catch (Exception ignored) {}
            }
            connections.clear();
            idleQueue.clear();
        }
    }

    /**
     * Pool statistics snapshot.
     */
    public static class PoolStats {
        public final int hostCount;
        public final int activeConnections;
        public final int idleConnections;
        public final int totalCreated;
        public final int totalReused;
        public final int totalEvicted;

        PoolStats(int hostCount, int active, int idle, int created, int reused, int evicted) {
            this.hostCount = hostCount;
            this.activeConnections = active;
            this.idleConnections = idle;
            this.totalCreated = created;
            this.totalReused = reused;
            this.totalEvicted = evicted;
        }

        public int hitRate() {
            int total = totalCreated + totalReused;
            return total == 0 ? 0 : (totalReused * 100) / total;
        }

        @Override
        public String toString() {
            return String.format("PoolStats{hosts=%d, active=%d, idle=%d, created=%d, reused=%d, evicted=%d, hitRate=%d%%}",
                    hostCount, activeConnections, idleConnections, totalCreated, totalReused, totalEvicted, hitRate());
        }
    }

    /**
     * TOFU (Trust On First Use) host key verifier.
     */
    private static class TofuHostKeyVerifier implements HostKeyVerifier {
        private final String hostId;

        TofuHostKeyVerifier(String host, int port) {
            this.hostId = host + ":" + port;
        }

        @Override
        public boolean verify(String hostname, int port, PublicKey key) {
            try {
                String fingerprint = getFingerprint(key);
                String stored = trustedHostKeys.get(hostId);

                if (stored == null) {
                    trustedHostKeys.put(hostId, fingerprint);
                    log.info("TOFU: Stored host key for {} (fingerprint: {})", hostId, fingerprint);
                    return true;
                } else if (stored.equals(fingerprint)) {
                    return true;
                } else {
                    log.error("SECURITY: Host key mismatch for {}! Expected: {}, Got: {}",
                            hostId, stored, fingerprint);
                    return false;
                }
            } catch (Exception e) {
                log.error("Failed to verify host key: {}", e.getMessage());
                return false;
            }
        }

        @Override
        public List<String> findExistingAlgorithms(String hostname, int port) {
            return Collections.emptyList();
        }

        private String getFingerprint(PublicKey key) throws Exception {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(key.getEncoded());
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) {
                sb.append(String.format("%02x:", b & 0xff));
            }
            return sb.substring(0, sb.length() - 1);
        }
    }
}
