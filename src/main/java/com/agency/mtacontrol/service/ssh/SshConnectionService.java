package com.agency.mtacontrol.service.ssh;

import com.agency.mtacontrol.model.Credentials;
import net.schmizz.sshj.SSHClient;
import net.schmizz.sshj.common.IOUtils;
import net.schmizz.sshj.connection.channel.direct.Session;
import net.schmizz.sshj.transport.verification.HostKeyVerifier;
import net.schmizz.sshj.userauth.keyprovider.KeyProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.agency.mtacontrol.service.NetworkHealthCheck;

import java.io.*;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import java.util.Base64;

/**
 * Service for managing SSH connections to servers.
 * Supports both password and private key authentication.
 *
 * Uses {@link SshConnectionPool} to reuse authenticated connections,
 * dramatically reducing latency for bulk operations and PMTA workflows.
 *
 * Security features:
 * - Input validation for all parameters
 * - Secure host key verification with TOFU (Trust On First Use)
 * - Secure temporary file handling
 * - Command injection prevention
 */
public class SshConnectionService {

    private static final Logger log = LoggerFactory.getLogger(SshConnectionService.class);

    private static final int DEFAULT_TIMEOUT_SECONDS = 30;
    private static final int COMMAND_TIMEOUT_SECONDS = 60;

    // Connection pool for session reuse
    private final SshConnectionPool connectionPool;
    private final boolean poolingEnabled;

    // Security: Input validation patterns
    private static final Pattern VALID_PERMISSION_PATTERN = Pattern.compile("^[0-7]{3,4}$");
    private static final Pattern VALID_OWNER_PATTERN = Pattern.compile("^[a-zA-Z0-9_][a-zA-Z0-9_-]*(?::[a-zA-Z0-9_][a-zA-Z0-9_-]*)?$");
    private static final Pattern PATH_TRAVERSAL_PATTERN = Pattern.compile("(?:^|/)\\.\\.(?:/|$)");

    // Security: Heredoc delimiter - use random suffix to prevent injection
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    // Security: Host key storage for TOFU (Trust On First Use)
    private static final Map<String, String> trustedHostKeys = new ConcurrentHashMap<>();

    /**
     * Default constructor — uses connection pooling.
     */
    public SshConnectionService() {
        this.connectionPool = SshConnectionPool.getInstance();
        this.poolingEnabled = true;
    }

    /**
     * Constructor with explicit pool control.
     *
     * @param usePooling true to reuse SSH sessions, false for one-shot connections
     */
    public SshConnectionService(boolean usePooling) {
        this.connectionPool = usePooling ? SshConnectionPool.getInstance() : null;
        this.poolingEnabled = usePooling;
    }

    /**
     * Result of an SSH command execution.
     */
    public static class CommandResult {
        public boolean success;
        public int exitCode;
        public String stdout;
        public String stderr;
        public String error;
        public long executionTimeMs;

        public CommandResult() {
            this.success = false;
            this.exitCode = -1;
            this.stdout = "";
            this.stderr = "";
        }

        public boolean isSuccess() {
            return success && exitCode == 0;
        }

        @Override
        public String toString() {
            return "CommandResult{" +
                    "success=" + success +
                    ", exitCode=" + exitCode +
                    ", stdout='" + (stdout != null ? stdout.substring(0, Math.min(100, stdout.length())) : "") + "..." +
                    '}';
        }
    }

    /**
     * Connection info for tracking active connections.
     */
    public static class ConnectionInfo {
        public String host;
        public int port;
        public String username;
        public boolean connected;
        public String error;
        public long connectedAt;
    }

    /**
     * Security: Custom host key verifier implementing TOFU (Trust On First Use).
     * On first connection, stores the host key fingerprint.
     * On subsequent connections, verifies the key matches.
     */
    private static class SecureHostKeyVerifier implements HostKeyVerifier {
        private final String hostId;

        public SecureHostKeyVerifier(String host, int port) {
            this.hostId = host + ":" + port;
        }

        @Override
        public boolean verify(String hostname, int port, PublicKey key) {
            try {
                String fingerprint = getFingerprint(key);
                String storedFingerprint = trustedHostKeys.get(hostId);

                if (storedFingerprint == null) {
                    // TOFU: Trust on first use
                    trustedHostKeys.put(hostId, fingerprint);
                    log.info("TOFU: Stored host key for {} (fingerprint: {})", hostId, fingerprint);
                    return true;
                } else if (storedFingerprint.equals(fingerprint)) {
                    log.debug("Host key verified for {}", hostId);
                    return true;
                } else {
                    log.error("SECURITY WARNING: Host key mismatch for {}! Possible MITM attack. " +
                            "Expected: {}, Got: {}", hostId, storedFingerprint, fingerprint);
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

    // ========== SECURITY VALIDATION METHODS ==========

    /**
     * Security: Validate remote path to prevent path traversal attacks.
     * @throws SecurityException if path is invalid
     */
    private void validateRemotePath(String remotePath) {
        if (remotePath == null || remotePath.isEmpty()) {
            throw new SecurityException("Remote path cannot be null or empty");
        }
        if (PATH_TRAVERSAL_PATTERN.matcher(remotePath).find()) {
            throw new SecurityException("Path traversal detected in remote path: " + remotePath);
        }
        if (!remotePath.startsWith("/")) {
            throw new SecurityException("Remote path must be absolute (start with /): " + remotePath);
        }
    }

    /**
     * Security: Validate permission mode to prevent command injection.
     * @throws SecurityException if permissions are invalid
     */
    private void validatePermissions(String permissions) {
        if (permissions == null || !VALID_PERMISSION_PATTERN.matcher(permissions).matches()) {
            throw new SecurityException("Invalid permission mode. Must be octal (e.g., 644, 755): " + permissions);
        }
    }

    /**
     * Security: Validate owner string to prevent command injection.
     * @throws SecurityException if owner is invalid
     */
    private void validateOwner(String owner) {
        if (owner == null || !VALID_OWNER_PATTERN.matcher(owner).matches()) {
            throw new SecurityException("Invalid owner format. Expected 'user' or 'user:group': " + owner);
        }
    }

    /**
     * Security: Generate a secure random heredoc delimiter to prevent injection.
     */
    private String generateSecureDelimiter() {
        byte[] bytes = new byte[16];
        SECURE_RANDOM.nextBytes(bytes);
        StringBuilder sb = new StringBuilder("EOF_");
        for (byte b : bytes) {
            sb.append(String.format("%02x", b & 0xff));
        }
        return sb.toString();
    }

    /**
     * Security: Sanitize content for heredoc to prevent delimiter injection.
     * Uses iterative replacement to ensure the delimiter cannot appear in content.
     */
    private String sanitizeHeredocContent(String content, String delimiter) {
        // Iteratively replace delimiter occurrences - the replacement itself could
        // create a new match, so keep replacing until stable
        String result = content;
        int maxIterations = 10;
        int iteration = 0;
        while (result.contains(delimiter) && iteration < maxIterations) {
            result = result.replace(delimiter, "ESCAPED_DELIM_" + iteration);
            iteration++;
        }
        return result;
    }

    // ========== PUBLIC API METHODS ==========

    /**
     * Test SSH connection to a server.
     *
     * @param credentials SSH credentials
     * @return ConnectionInfo with connection status
     */
    public ConnectionInfo testConnection(Credentials.SshCredentials credentials) {
        ConnectionInfo info = new ConnectionInfo();
        info.host = credentials.getHost();
        info.port = credentials.getPort();
        info.username = credentials.getUsername();
        info.connected = false;

        if (poolingEnabled && connectionPool != null) {
            // Test via pool — if borrow succeeds, connection is good
            SshConnectionPool.PooledConnection pooledConn = null;
            try {
                pooledConn = connectionPool.borrowConnection(credentials);
                info.connected = true;
                info.connectedAt = System.currentTimeMillis();
                connectionPool.returnConnection(pooledConn);
                pooledConn = null;
                log.info("SSH connection test successful (pooled): {}@{}:{}",
                        credentials.getUsername(), credentials.getHost(), credentials.getPort());
            } catch (Exception e) {
                info.error = e.getMessage();
                if (pooledConn != null) connectionPool.invalidateConnection(pooledConn);
                log.error("SSH connection test failed: {}@{}:{} - {}",
                        credentials.getUsername(), credentials.getHost(), credentials.getPort(), e.getMessage());
            }
        } else {
            try (SSHClient ssh = createClient(credentials)) {
                info.connected = true;
                info.connectedAt = System.currentTimeMillis();
                log.info("SSH connection test successful: {}@{}:{}",
                        credentials.getUsername(), credentials.getHost(), credentials.getPort());
            } catch (Exception e) {
                info.error = e.getMessage();
                log.error("SSH connection test failed: {}@{}:{} - {}",
                        credentials.getUsername(), credentials.getHost(), credentials.getPort(), e.getMessage());
            }
        }

        return info;
    }

    /**
     * Execute a command on the remote server.
     *
     * @param credentials SSH credentials
     * @param command Command to execute
     * @return CommandResult with output and exit code
     */
    public CommandResult executeCommand(Credentials.SshCredentials credentials, String command) {
        return executeCommand(credentials, command, COMMAND_TIMEOUT_SECONDS);
    }

    /**
     * Execute a command on the remote server with custom timeout.
     * Uses connection pooling when enabled — reuses existing authenticated sessions
     * instead of connecting/authenticating/disconnecting for each command.
     *
     * @param credentials SSH credentials
     * @param command Command to execute
     * @param timeoutSeconds Command timeout in seconds
     * @return CommandResult with output and exit code
     */
    public CommandResult executeCommand(Credentials.SshCredentials credentials, String command, int timeoutSeconds) {
        if (poolingEnabled && connectionPool != null) {
            return executeCommandPooled(credentials, command, timeoutSeconds);
        }
        return executeCommandDirect(credentials, command, timeoutSeconds);
    }

    /**
     * Execute command using a pooled (reused) SSH connection.
     */
    private CommandResult executeCommandPooled(Credentials.SshCredentials credentials, String command, int timeoutSeconds) {
        CommandResult result = new CommandResult();
        long startTime = System.currentTimeMillis();
        SshConnectionPool.PooledConnection pooledConn = null;

        log.debug("Executing SSH command (pooled) on {}@{}", credentials.getUsername(), credentials.getHost());

        try {
            pooledConn = connectionPool.borrowConnection(credentials);
            SSHClient ssh = pooledConn.getClient();

            try (Session session = ssh.startSession()) {
                Session.Command cmd = session.exec(command);

                result.stdout = IOUtils.readFully(cmd.getInputStream()).toString(StandardCharsets.UTF_8.name());
                result.stderr = IOUtils.readFully(cmd.getErrorStream()).toString(StandardCharsets.UTF_8.name());

                cmd.join(timeoutSeconds, TimeUnit.SECONDS);
                result.exitCode = cmd.getExitStatus() != null ? cmd.getExitStatus() : -1;
                result.success = true;

                log.debug("SSH command completed with exit code {} (pooled)", result.exitCode);
            }

            // Return connection to pool for reuse
            connectionPool.returnConnection(pooledConn);
            pooledConn = null; // prevent double-return in finally

        } catch (Exception e) {
            result.error = e.getMessage();
            log.error("SSH command execution failed on {}: {}", credentials.getHost(), e.getMessage());

            // Invalidate broken connection
            if (pooledConn != null) {
                connectionPool.invalidateConnection(pooledConn);
                pooledConn = null;
            }
        } finally {
            // Safety net — return if not already returned/invalidated
            if (pooledConn != null) {
                connectionPool.returnConnection(pooledConn);
            }
        }

        result.executionTimeMs = System.currentTimeMillis() - startTime;
        return result;
    }

    /**
     * Execute command using a one-shot SSH connection (no pooling).
     */
    private CommandResult executeCommandDirect(Credentials.SshCredentials credentials, String command, int timeoutSeconds) {
        CommandResult result = new CommandResult();
        long startTime = System.currentTimeMillis();

        log.debug("Executing SSH command (direct) on {}@{}", credentials.getUsername(), credentials.getHost());

        try (SSHClient ssh = createClient(credentials)) {
            try (Session session = ssh.startSession()) {
                Session.Command cmd = session.exec(command);

                result.stdout = IOUtils.readFully(cmd.getInputStream()).toString(StandardCharsets.UTF_8.name());
                result.stderr = IOUtils.readFully(cmd.getErrorStream()).toString(StandardCharsets.UTF_8.name());

                cmd.join(timeoutSeconds, TimeUnit.SECONDS);
                result.exitCode = cmd.getExitStatus() != null ? cmd.getExitStatus() : -1;
                result.success = true;

                log.debug("SSH command completed with exit code {}", result.exitCode);
            }
        } catch (Exception e) {
            result.error = e.getMessage();
            log.error("SSH command execution failed on {}: {}", credentials.getHost(), e.getMessage());
        }

        result.executionTimeMs = System.currentTimeMillis() - startTime;
        return result;
    }

    /**
     * Execute a command with sudo privileges.
     *
     * @param credentials SSH credentials (password required for sudo)
     * @param command Command to execute (without sudo prefix)
     * @return CommandResult with output and exit code
     */
    public CommandResult executeSudoCommand(Credentials.SshCredentials credentials, String command) {
        // Security: Validate command is not null or empty
        if (command == null || command.isEmpty()) {
            CommandResult result = new CommandResult();
            result.error = "Command cannot be null or empty";
            return result;
        }

        // Ensure /usr/sbin and /usr/local/sbin are in PATH for sbin binaries like pmta
        String pathPrefix = "export PATH=$PATH:/usr/sbin:/usr/local/sbin:/sbin; ";
        String fullCommand = pathPrefix + command;

        // For password auth, we can use sudo with stdin password
        if ("password".equals(credentials.getAuthType()) && credentials.getPassword() != null) {
            // Security: Escape both password and command to prevent injection
            String sudoCommand = String.format("echo '%s' | sudo -S sh -c '%s'",
                    escapeShell(credentials.getPassword()), escapeShell(fullCommand));
            return executeCommand(credentials, sudoCommand);
        } else {
            // For key auth, assume passwordless sudo or sudo with NOPASSWD
            // Security: Wrap command in sh -c with escaping to prevent injection
            return executeCommand(credentials, "sudo sh -c '" + escapeShell(fullCommand) + "'");
        }
    }

    /**
     * Write content to a remote file.
     * Security: Uses random heredoc delimiter to prevent injection.
     *
     * @param credentials SSH credentials
     * @param remotePath Remote file path
     * @param content File content
     * @param sudo Use sudo for writing
     * @return CommandResult indicating success/failure
     */
    public CommandResult writeFile(Credentials.SshCredentials credentials, String remotePath,
                                    String content, boolean sudo) {
        // Security: Validate path
        validateRemotePath(remotePath);

        // Security: Use base64 encoding to safely transfer content, preventing heredoc injection
        String base64Content = Base64.getEncoder().encodeToString(content.getBytes(StandardCharsets.UTF_8));
        String escapedPath = escapeShell(remotePath);

        String command = String.format("echo '%s' | base64 -d > '%s'", base64Content, escapedPath);

        if (sudo) {
            // For sudo, pipe base64 through tee
            command = String.format("echo '%s' | base64 -d | sudo tee '%s' > /dev/null", base64Content, escapedPath);
            return executeCommand(credentials, command);
        } else {
            return executeCommand(credentials, command);
        }
    }

    /**
     * Read content from a remote file.
     *
     * @param credentials SSH credentials
     * @param remotePath Remote file path
     * @param sudo Use sudo for reading
     * @return CommandResult with file content in stdout
     */
    public CommandResult readFile(Credentials.SshCredentials credentials, String remotePath, boolean sudo) {
        // Security: Validate path
        validateRemotePath(remotePath);

        String command = sudo ? "sudo cat '" + escapeShell(remotePath) + "'" : "cat '" + escapeShell(remotePath) + "'";
        return executeCommand(credentials, command);
    }

    /**
     * Check if a file exists on the remote server.
     *
     * @param credentials SSH credentials
     * @param remotePath Remote file path
     * @return true if file exists
     */
    public boolean fileExists(Credentials.SshCredentials credentials, String remotePath) {
        // Security: Validate path
        validateRemotePath(remotePath);

        CommandResult result = executeCommand(credentials, "test -f '" + escapeShell(remotePath) + "' && echo 'exists'");
        return result.isSuccess() && result.stdout.contains("exists");
    }

    /**
     * Check if a directory exists on the remote server.
     *
     * @param credentials SSH credentials
     * @param remotePath Remote directory path
     * @return true if directory exists
     */
    public boolean directoryExists(Credentials.SshCredentials credentials, String remotePath) {
        // Security: Validate path
        validateRemotePath(remotePath);

        CommandResult result = executeCommand(credentials, "test -d '" + escapeShell(remotePath) + "' && echo 'exists'");
        return result.isSuccess() && result.stdout.contains("exists");
    }

    /**
     * Create a directory on the remote server.
     *
     * @param credentials SSH credentials
     * @param remotePath Remote directory path
     * @param sudo Use sudo for creating
     * @return CommandResult indicating success/failure
     */
    public CommandResult createDirectory(Credentials.SshCredentials credentials, String remotePath, boolean sudo) {
        // Security: Validate path
        validateRemotePath(remotePath);

        String command = "mkdir -p '" + escapeShell(remotePath) + "'";
        return sudo ? executeSudoCommand(credentials, command) : executeCommand(credentials, command);
    }

    /**
     * Set file permissions on remote server.
     * Security: Validates permission mode to prevent command injection.
     *
     * @param credentials SSH credentials
     * @param remotePath Remote file path
     * @param permissions Permission mode (e.g., "600", "755")
     * @param sudo Use sudo
     * @return CommandResult indicating success/failure
     */
    public CommandResult setPermissions(Credentials.SshCredentials credentials, String remotePath,
                                         String permissions, boolean sudo) {
        // Security: Validate inputs
        validateRemotePath(remotePath);
        validatePermissions(permissions);

        String command = "chmod " + permissions + " '" + escapeShell(remotePath) + "'";
        return sudo ? executeSudoCommand(credentials, command) : executeCommand(credentials, command);
    }

    /**
     * Set file ownership on remote server.
     * Security: Validates owner format to prevent command injection.
     *
     * @param credentials SSH credentials
     * @param remotePath Remote file path
     * @param owner Owner:group (e.g., "pmta:pmta")
     * @return CommandResult indicating success/failure
     */
    public CommandResult setOwnership(Credentials.SshCredentials credentials, String remotePath, String owner) {
        // Security: Validate inputs
        validateRemotePath(remotePath);
        validateOwner(owner);

        return executeSudoCommand(credentials, "chown " + owner + " '" + escapeShell(remotePath) + "'");
    }

    /**
     * Create SSH client with credentials.
     * Security: Uses TOFU host key verification instead of accepting all keys.
     * Resilience: Checks network availability before attempting connection,
     * and wraps SSH exceptions with user-friendly error messages.
     */
    private SSHClient createClient(Credentials.SshCredentials credentials) throws IOException {
        // Resilience: Check network availability before attempting SSH connection
        if (!NetworkHealthCheck.isInternetAvailable()) {
            throw new IOException("Network unavailable — check your internet connection");
        }

        SSHClient ssh = new SSHClient();
        ssh.setConnectTimeout(DEFAULT_TIMEOUT_SECONDS * 1000);
        ssh.setTimeout(DEFAULT_TIMEOUT_SECONDS * 1000);

        // Security: Use TOFU (Trust On First Use) host key verification
        ssh.addHostKeyVerifier(new SecureHostKeyVerifier(credentials.getHost(), credentials.getPort()));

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
                authenticateWithPassword(ssh, credentials);
            }
        } catch (net.schmizz.sshj.userauth.UserAuthException e) {
            ssh.close();
            throw new IOException("SSH authentication failed for " + credentials.getUsername() + "@"
                    + credentials.getHost() + " — check username, password, or key", e);
        } catch (Exception e) {
            ssh.close();
            throw new IOException("Authentication failed: " + e.getMessage(), e);
        }

        return ssh;
    }

    /**
     * Authenticate using password.
     */
    private void authenticateWithPassword(SSHClient ssh, Credentials.SshCredentials credentials) throws IOException {
        ssh.authPassword(credentials.getUsername(), credentials.getPassword());
    }

    /**
     * Authenticate using private key.
     * Security: Creates temp file with restrictive permissions atomically.
     */
    private void authenticateWithKey(SSHClient ssh, Credentials.SshCredentials credentials) throws IOException {
        String privateKeyContent = credentials.getPrivateKey();
        String passphrase = credentials.getPassphrase();

        if (privateKeyContent == null || privateKeyContent.isEmpty()) {
            throw new IOException("Private key content is empty");
        }

        Path tempKeyFile = null;
        try {
            // Security: Create temp file with restrictive permissions atomically
            Set<PosixFilePermission> ownerOnly = EnumSet.of(
                    PosixFilePermission.OWNER_READ,
                    PosixFilePermission.OWNER_WRITE
            );

            try {
                // Try POSIX-compliant creation (Unix/Linux/Mac)
                tempKeyFile = Files.createTempFile("ssh_key_", ".pem",
                        PosixFilePermissions.asFileAttribute(ownerOnly));
            } catch (UnsupportedOperationException e) {
                // Fallback for Windows - create file then set permissions
                tempKeyFile = Files.createTempFile("ssh_key_", ".pem");
                File f = tempKeyFile.toFile();
                f.setReadable(false, false);
                f.setWritable(false, false);
                f.setExecutable(false, false);
                f.setReadable(true, true);
                f.setWritable(true, true);
            }

            // Write key content
            Files.write(tempKeyFile, privateKeyContent.getBytes(StandardCharsets.UTF_8));

            KeyProvider keyProvider;
            if (passphrase != null && !passphrase.isEmpty()) {
                keyProvider = ssh.loadKeys(tempKeyFile.toString(), passphrase);
            } else {
                keyProvider = ssh.loadKeys(tempKeyFile.toString());
            }

            ssh.authPublickey(credentials.getUsername(), keyProvider);

        } finally {
            // Security: Securely delete temp file
            if (tempKeyFile != null) {
                try {
                    // Overwrite with zeros before deletion
                    byte[] zeros = new byte[(int) Files.size(tempKeyFile)];
                    Files.write(tempKeyFile, zeros);
                    Files.delete(tempKeyFile);
                } catch (IOException e) {
                    log.warn("Failed to securely delete temp key file: {}", e.getMessage());
                    // Try regular delete as fallback
                    try {
                        Files.deleteIfExists(tempKeyFile);
                    } catch (IOException ignored) {
                    }
                }
            }
        }
    }

    /**
     * Escape string for shell commands.
     * Security: Properly escapes single quotes.
     */
    private String escapeShell(String input) {
        if (input == null) return "";
        return input.replace("'", "'\\''");
    }

    /**
     * Get connection pool statistics (null if pooling disabled).
     */
    public SshConnectionPool.PoolStats getPoolStats() {
        return poolingEnabled && connectionPool != null ? connectionPool.getStats() : null;
    }

    /**
     * Evict all pooled connections to a specific host (e.g., after credential change).
     */
    public void evictPooledConnections(String host, int port) {
        if (poolingEnabled && connectionPool != null) {
            connectionPool.evictHost(host, port);
        }
    }

    /**
     * Shutdown the connection pool. Called during application shutdown.
     */
    public void shutdownPool() {
        if (poolingEnabled && connectionPool != null) {
            connectionPool.shutdown();
        }
    }

    /**
     * Clear trusted host keys (for testing or when keys need to be refreshed).
     */
    public static void clearTrustedHostKeys() {
        trustedHostKeys.clear();
        SshConnectionPool.trustedHostKeys.clear();
        log.info("Cleared all trusted host keys");
    }

    /**
     * Remove a specific trusted host key.
     */
    public static void removeTrustedHostKey(String host, int port) {
        String key = host + ":" + port;
        trustedHostKeys.remove(key);
        SshConnectionPool.trustedHostKeys.remove(key);
        log.info("Removed trusted host key for {}", key);
    }

    /**
     * Build SSH credentials from Server model (for convenience).
     */
    public static Credentials.SshCredentials buildCredentials(String host, int port, String username,
                                                                String password) {
        Credentials.SshCredentials creds = new Credentials.SshCredentials();
        creds.setHost(host);
        creds.setPort(port);
        creds.setUsername(username);
        creds.setAuthType("password");
        creds.setPassword(password);
        return creds;
    }

    /**
     * Build SSH credentials with private key.
     */
    public static Credentials.SshCredentials buildKeyCredentials(String host, int port, String username,
                                                                   String privateKey, String passphrase) {
        Credentials.SshCredentials creds = new Credentials.SshCredentials();
        creds.setHost(host);
        creds.setPort(port);
        creds.setUsername(username);
        creds.setAuthType("key");
        creds.setPrivateKey(privateKey);
        creds.setPassphrase(passphrase);
        return creds;
    }
}
