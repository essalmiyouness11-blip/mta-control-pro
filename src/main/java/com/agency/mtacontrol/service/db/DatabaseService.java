package com.agency.mtacontrol.service.db;

import org.h2.jdbcx.JdbcConnectionPool;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.sql.*;

/**
 * Embedded H2 database service for MTA Control Center.
 * Manages connection lifecycle, schema creation, and migrations.
 * Stores operational data (audit logs, IP history, operations) — NOT secrets.
 */
public class DatabaseService {

    private static final Logger log = LoggerFactory.getLogger(DatabaseService.class);
    private static final int SCHEMA_VERSION = 4;

    private static DatabaseService instance;
    private String jdbcUrl;
    private JdbcConnectionPool pool;
    private boolean initialized = false;

    private OperationRepository operationRepository;
    private IpEventRepository ipEventRepository;
    private AuditRepository auditRepository;

    private DatabaseService() {}

    public static synchronized DatabaseService getInstance() {
        if (instance == null) {
            instance = new DatabaseService();
        }
        return instance;
    }

    /**
     * Initialize the database at the given data directory.
     * Creates schema if needed, runs migrations if version changed.
     */
    public void initialize(Path dataDir) {
        if (initialized) return;

        Path dbPath = dataDir.resolve("mtacontrol");
        this.jdbcUrl = "jdbc:h2:file:" + dbPath.toAbsolutePath()
                + ";DB_CLOSE_ON_EXIT=FALSE"
                + ";FILE_LOCK=FILE"
                + ";MODE=MySQL"
                + ";TRACE_LEVEL_FILE=0";

        try {
            // Force H2 driver registration
            Class.forName("org.h2.Driver");

            pool = JdbcConnectionPool.create(jdbcUrl, "", "");
            pool.setMaxConnections(4);

            try (Connection conn = pool.getConnection()) {
                createSchema(conn);
                int currentVersion = getSchemaVersion(conn);
                if (currentVersion < SCHEMA_VERSION) {
                    runMigrations(conn, currentVersion);
                }
            }

            initialized = true;
            log.info("H2 database initialized at {}", dbPath);
        } catch (Exception e) {
            log.error("Failed to initialize H2 database", e);
            throw new RuntimeException("Database initialization failed", e);
        }
    }

    /**
     * Get a database connection. Callers must close it (use try-with-resources).
     */
    public Connection getConnection() throws SQLException {
        if (jdbcUrl == null) {
            throw new IllegalStateException("DatabaseService not initialized. Call initialize() first.");
        }
        return pool.getConnection();
    }

    public boolean isInitialized() {
        return initialized;
    }

    /**
     * Create all tables if they don't exist.
     */
    private void createSchema(Connection conn) throws SQLException {
        try (Statement stmt = conn.createStatement()) {

            // Schema version tracking
            stmt.execute("""
                CREATE TABLE IF NOT EXISTS schema_version (
                    version INT NOT NULL,
                    applied_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
                )
            """);

            // Operations
            stmt.execute("""
                CREATE TABLE IF NOT EXISTS operations (
                    id VARCHAR(36) PRIMARY KEY,
                    name VARCHAR(500) NOT NULL,
                    type VARCHAR(50) NOT NULL,
                    status VARCHAR(20) NOT NULL,
                    start_time TIMESTAMP NOT NULL,
                    end_time TIMESTAMP,
                    duration_ms BIGINT,
                    message TEXT,
                    username VARCHAR(100),
                    account_context VARCHAR(200),
                    item_count INT DEFAULT 0,
                    success_count INT DEFAULT 0,
                    error_count INT DEFAULT 0
                )
            """);
            // Idempotent forward-migration for installs that created the table
            // before the account_context column existed.
            stmt.execute("ALTER TABLE operations ADD COLUMN IF NOT EXISTS account_context VARCHAR(200)");

            stmt.execute("""
                CREATE TABLE IF NOT EXISTS operation_errors (
                    id BIGINT AUTO_INCREMENT PRIMARY KEY,
                    operation_id VARCHAR(36) NOT NULL,
                    timestamp TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    error_message TEXT,
                    FOREIGN KEY (operation_id) REFERENCES operations(id) ON DELETE CASCADE
                )
            """);

            stmt.execute("""
                CREATE TABLE IF NOT EXISTS operation_logs (
                    id BIGINT AUTO_INCREMENT PRIMARY KEY,
                    operation_id VARCHAR(36) NOT NULL,
                    timestamp TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    level VARCHAR(10),
                    message TEXT,
                    FOREIGN KEY (operation_id) REFERENCES operations(id) ON DELETE CASCADE
                )
            """);

            stmt.execute("CREATE INDEX IF NOT EXISTS idx_operations_type ON operations(type)");
            stmt.execute("CREATE INDEX IF NOT EXISTS idx_operations_status ON operations(status)");
            stmt.execute("CREATE INDEX IF NOT EXISTS idx_operations_time ON operations(start_time)");

            // IP Events
            stmt.execute("""
                CREATE TABLE IF NOT EXISTS ip_events (
                    id BIGINT AUTO_INCREMENT PRIMARY KEY,
                    public_ip VARCHAR(45) NOT NULL,
                    event_type VARCHAR(30) NOT NULL,
                    details TEXT,
                    timestamp TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    allocation_id VARCHAR(50),
                    instance_id VARCHAR(50),
                    instance_name VARCHAR(100),
                    region VARCHAR(30),
                    username VARCHAR(100),
                    operation_id VARCHAR(36),
                    ptr_old VARCHAR(255),
                    ptr_new VARCHAR(255)
                )
            """);

            stmt.execute("CREATE INDEX IF NOT EXISTS idx_ip_events_ip ON ip_events(public_ip)");
            stmt.execute("CREATE INDEX IF NOT EXISTS idx_ip_events_time ON ip_events(timestamp)");
            stmt.execute("CREATE INDEX IF NOT EXISTS idx_ip_events_instance ON ip_events(instance_id)");

            // DNS Audit
            stmt.execute("""
                CREATE TABLE IF NOT EXISTS dns_audit (
                    id BIGINT AUTO_INCREMENT PRIMARY KEY,
                    timestamp TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    domain VARCHAR(255) NOT NULL,
                    record_type VARCHAR(10),
                    record_name VARCHAR(255),
                    operation VARCHAR(20),
                    old_value TEXT,
                    new_value TEXT,
                    provider VARCHAR(30),
                    ttl INT,
                    username VARCHAR(100),
                    success BOOLEAN DEFAULT TRUE,
                    error_message TEXT,
                    rollback_data TEXT
                )
            """);

            stmt.execute("CREATE INDEX IF NOT EXISTS idx_dns_audit_domain ON dns_audit(domain)");
            stmt.execute("CREATE INDEX IF NOT EXISTS idx_dns_audit_time ON dns_audit(timestamp)");

            // Security Audit
            stmt.execute("""
                CREATE TABLE IF NOT EXISTS security_audit (
                    id BIGINT AUTO_INCREMENT PRIMARY KEY,
                    timestamp TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    action VARCHAR(50) NOT NULL,
                    details TEXT,
                    username VARCHAR(100),
                    session_id VARCHAR(50),
                    role VARCHAR(30),
                    ip_address VARCHAR(45)
                )
            """);

            stmt.execute("CREATE INDEX IF NOT EXISTS idx_security_audit_user ON security_audit(username)");
            stmt.execute("CREATE INDEX IF NOT EXISTS idx_security_audit_time ON security_audit(timestamp)");

            // Cloud Operation Audit
            stmt.execute("""
                CREATE TABLE IF NOT EXISTS cloud_audit (
                    id BIGINT AUTO_INCREMENT PRIMARY KEY,
                    timestamp TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    username VARCHAR(100),
                    operation VARCHAR(100),
                    provider VARCHAR(20),
                    resource_type VARCHAR(50),
                    resource_id VARCHAR(100),
                    authorized BOOLEAN,
                    success BOOLEAN,
                    duration_ms BIGINT,
                    error_message TEXT
                )
            """);

            stmt.execute("CREATE INDEX IF NOT EXISTS idx_cloud_audit_time ON cloud_audit(timestamp)");

            // Server Health Snapshots (NEW — time-series)
            stmt.execute("""
                CREATE TABLE IF NOT EXISTS server_health_snapshots (
                    id BIGINT AUTO_INCREMENT PRIMARY KEY,
                    server_id VARCHAR(50) NOT NULL,
                    server_name VARCHAR(100),
                    timestamp TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    pmta_running BOOLEAN,
                    delivery_rate DOUBLE,
                    bounce_rate DOUBLE,
                    queue_size INT,
                    active_connections INT,
                    rbl_clean BOOLEAN
                )
            """);

            stmt.execute("CREATE INDEX IF NOT EXISTS idx_health_server ON server_health_snapshots(server_id, timestamp)");

            // Workflow Executions
            stmt.execute("""
                CREATE TABLE IF NOT EXISTS workflow_executions (
                    id VARCHAR(36) PRIMARY KEY,
                    workflow_id VARCHAR(100) NOT NULL,
                    workflow_name VARCHAR(255),
                    started_at TIMESTAMP NOT NULL,
                    completed_at TIMESTAMP,
                    status VARCHAR(20),
                    trigger_type VARCHAR(20),
                    error_message TEXT,
                    node_results TEXT
                )
            """);

            stmt.execute("CREATE INDEX IF NOT EXISTS idx_workflow_exec_time ON workflow_executions(started_at)");

            // Set initial schema version if empty
            try (ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM schema_version")) {
                rs.next();
                if (rs.getInt(1) == 0) {
                    stmt.execute("INSERT INTO schema_version (version) VALUES (" + SCHEMA_VERSION + ")");
                }
            }

            log.debug("Database schema created/verified successfully");
        }
    }

    private int getSchemaVersion(Connection conn) throws SQLException {
        try (Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery("SELECT MAX(version) FROM schema_version")) {
            if (rs.next()) {
                return rs.getInt(1);
            }
            return 0;
        }
    }

    private void runMigrations(Connection conn, int fromVersion) throws SQLException {
        log.info("Running database migrations from v{} to v{}", fromVersion, SCHEMA_VERSION);

        if (fromVersion < 2) {
            try (Statement stmt = conn.createStatement()) {
                stmt.execute("CREATE INDEX IF NOT EXISTS idx_op_errors_opid ON operation_errors(operation_id)");
                stmt.execute("CREATE INDEX IF NOT EXISTS idx_op_logs_opid ON operation_logs(operation_id)");
                stmt.execute("CREATE INDEX IF NOT EXISTS idx_ip_events_type ON ip_events(event_type)");
                stmt.execute("CREATE INDEX IF NOT EXISTS idx_ip_events_opid ON ip_events(operation_id)");
                stmt.execute("CREATE INDEX IF NOT EXISTS idx_cloud_audit_user ON cloud_audit(username)");
                stmt.execute("CREATE INDEX IF NOT EXISTS idx_cloud_audit_auth ON cloud_audit(authorized)");
            }
            log.info("Migration v1->v2: Added 6 indexes");
        }

        if (fromVersion < 3) {
            try (Statement stmt = conn.createStatement()) {
                stmt.execute("ALTER TABLE ip_events ADD COLUMN IF NOT EXISTS ptr_old VARCHAR(255)");
                stmt.execute("ALTER TABLE ip_events ADD COLUMN IF NOT EXISTS ptr_new VARCHAR(255)");
            }
            log.info("Migration v2->v3: Added ptr_old, ptr_new columns to ip_events");
        }

        if (fromVersion < 4) {
            try (Statement stmt = conn.createStatement()) {
                stmt.execute("ALTER TABLE security_audit ADD COLUMN IF NOT EXISTS machine_id VARCHAR(255)");
                stmt.execute("ALTER TABLE security_audit ADD COLUMN IF NOT EXISTS is_remote BOOLEAN DEFAULT FALSE");
            }
            log.info("Migration v3->v4: Added machine_id, is_remote columns to security_audit");
        }

        try (Statement stmt = conn.createStatement()) {
            stmt.execute("INSERT INTO schema_version (version) VALUES (" + SCHEMA_VERSION + ")");
        }
    }

    /**
     * Execute a cleanup to remove old records beyond retention period.
     * Called periodically (e.g., on startup or daily).
     */
    public void cleanupOldRecords(int retentionDays) {
        if (!initialized) return;

        // [AGENT-FIX] Replaced string-concatenated SQL with parameterized queries
        try (Connection conn = getConnection()) {
            java.sql.Timestamp cutoffTs = java.sql.Timestamp.valueOf(
                    java.time.LocalDateTime.now().minusDays(retentionDays));

            int opLogs = executeParamDelete(conn, "DELETE FROM operation_logs WHERE timestamp < ?", cutoffTs);
            int opErrors = executeParamDelete(conn,
                    "DELETE FROM operation_errors WHERE operation_id IN (SELECT id FROM operations WHERE start_time < ?)", cutoffTs);
            int ops = executeParamDelete(conn, "DELETE FROM operations WHERE start_time < ?", cutoffTs);
            int ipEvents = executeParamDelete(conn, "DELETE FROM ip_events WHERE timestamp < ?", cutoffTs);
            int dnsAudit = executeParamDelete(conn, "DELETE FROM dns_audit WHERE timestamp < ?", cutoffTs);
            int secAudit = executeParamDelete(conn, "DELETE FROM security_audit WHERE timestamp < ?", cutoffTs);
            int cloudAudit = executeParamDelete(conn, "DELETE FROM cloud_audit WHERE timestamp < ?", cutoffTs);
            int health = executeParamDelete(conn, "DELETE FROM server_health_snapshots WHERE timestamp < ?", cutoffTs);

            int total = ops + opErrors + opLogs + ipEvents + dnsAudit + secAudit + cloudAudit + health;
            if (total > 0) {
                log.info("Database cleanup: removed {} records older than {} days", total, retentionDays);
            }
        } catch (SQLException e) {
            log.warn("Database cleanup failed: {}", e.getMessage());
        }
    }

    // [AGENT-GENERATED] Parameterized delete helper to prevent SQL injection
    private int executeParamDelete(Connection conn, String sql, java.sql.Timestamp cutoff) throws SQLException {
        try (java.sql.PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setTimestamp(1, cutoff);
            return ps.executeUpdate();
        }
    }

    public OperationRepository operations() {
        if (operationRepository == null) operationRepository = new OperationRepository();
        return operationRepository;
    }

    public IpEventRepository ipEvents() {
        if (ipEventRepository == null) ipEventRepository = new IpEventRepository();
        return ipEventRepository;
    }

    public AuditRepository audit() {
        if (auditRepository == null) auditRepository = new AuditRepository();
        return auditRepository;
    }

    /**
     * Shutdown the database gracefully.
     */
    public void shutdown() {
        if (!initialized) return;
        try {
            // Run SHUTDOWN COMPACT using a pool connection BEFORE disposing
            try (Connection conn = pool.getConnection();
                 Statement stmt = conn.createStatement()) {
                stmt.execute("SHUTDOWN COMPACT");
                log.info("H2 database shutdown compact completed");
            }
        } catch (Exception e) {
            log.warn("H2 shutdown compact failed: {}", e.getMessage());
        } finally {
            // Now dispose the pool
            try {
                if (pool != null) pool.dispose();
            } catch (Exception e) {
                log.debug("Pool dispose: {}", e.getMessage());
            }
            initialized = false;
        }
    }
}
