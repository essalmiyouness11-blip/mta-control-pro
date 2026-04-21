package com.agency.mtacontrol.service.db;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.*;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * JDBC repository for the operations, operation_errors, and operation_logs tables.
 * All methods use try-with-resources for connection/statement/result-set lifecycle.
 */
public class OperationRepository {

    private static final Logger log = LoggerFactory.getLogger(OperationRepository.class);

    /**
     * Record class for query results.
     */
    public static class OperationRecord {
        public String id;
        public String name;
        public String type;
        public String status;
        public LocalDateTime startTime;
        public LocalDateTime endTime;
        public long durationMs;
        public String message;
        /** App user who ran the operation (from UserSession). */
        public String username;
        /** Cloud account + IAM role tag (e.g. "prod-aws / admin-role"). Separate from app user. */
        public String accountContext;
        public int itemCount;
        public int successCount;
        public int errorCount;
        public List<String> errors = new ArrayList<>();
        public List<String> logs = new ArrayList<>();
    }

    // ---------------------------------------------------------------
    // Save (INSERT or UPDATE)
    // ---------------------------------------------------------------

    /**
     * Insert a new operation record, or update it if one with the same id already exists.
     */
    public void save(OperationRecord record) {
        String mergeSql = """
                MERGE INTO operations (id, name, type, status, start_time, end_time,
                                       duration_ms, message, username, account_context,
                                       item_count, success_count, error_count)
                KEY (id)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """;

        try (Connection conn = DatabaseService.getInstance().getConnection();
             PreparedStatement ps = conn.prepareStatement(mergeSql)) {

            ps.setString(1, record.id);
            ps.setString(2, record.name);
            ps.setString(3, record.type);
            ps.setString(4, record.status);
            ps.setTimestamp(5, record.startTime != null ? Timestamp.valueOf(record.startTime) : null);
            ps.setTimestamp(6, record.endTime != null ? Timestamp.valueOf(record.endTime) : null);
            ps.setLong(7, record.durationMs);
            ps.setString(8, record.message);
            ps.setString(9, record.username);
            ps.setString(10, record.accountContext);
            ps.setInt(11, record.itemCount);
            ps.setInt(12, record.successCount);
            ps.setInt(13, record.errorCount);

            ps.executeUpdate();
        } catch (SQLException e) {
            log.warn("Failed to save operation {}: {}", record.id, e.getMessage());
        }
    }

    // ---------------------------------------------------------------
    // Add error
    // ---------------------------------------------------------------

    /**
     * Insert a row into operation_errors for the given operation.
     */
    public void addError(String operationId, String errorMessage) {
        String sql = "INSERT INTO operation_errors (operation_id, error_message) VALUES (?, ?)";

        try (Connection conn = DatabaseService.getInstance().getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {

            ps.setString(1, operationId);
            ps.setString(2, errorMessage);
            ps.executeUpdate();
        } catch (SQLException e) {
            log.warn("Failed to add error for operation {}: {}", operationId, e.getMessage());
        }
    }

    // ---------------------------------------------------------------
    // Add log
    // ---------------------------------------------------------------

    /**
     * Insert a row into operation_logs for the given operation.
     */
    public void addLog(String operationId, String level, String message) {
        String sql = "INSERT INTO operation_logs (operation_id, level, message) VALUES (?, ?, ?)";

        try (Connection conn = DatabaseService.getInstance().getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {

            ps.setString(1, operationId);
            ps.setString(2, level);
            ps.setString(3, message);
            ps.executeUpdate();
        } catch (SQLException e) {
            log.warn("Failed to add log for operation {}: {}", operationId, e.getMessage());
        }
    }

    // ---------------------------------------------------------------
    // Find by ID (with errors and logs)
    // ---------------------------------------------------------------

    /**
     * Load a single operation together with its errors and logs.
     * Returns null if no row is found.
     */
    public OperationRecord findById(String id) {
        String sql = "SELECT * FROM operations WHERE id = ?";

        try (Connection conn = DatabaseService.getInstance().getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {

            ps.setString(1, id);

            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    OperationRecord record = mapRow(rs);
                    loadErrors(conn, record);
                    loadLogs(conn, record);
                    return record;
                }
            }
        } catch (SQLException e) {
            log.warn("Failed to find operation {}: {}", id, e.getMessage());
        }
        return null;
    }

    // ---------------------------------------------------------------
    // Find recent
    // ---------------------------------------------------------------

    /**
     * Return the most recent operations ordered by start_time descending.
     */
    public List<OperationRecord> findRecent(int limit) {
        String sql = "SELECT * FROM operations ORDER BY start_time DESC LIMIT ?";
        return queryList(sql, ps -> ps.setInt(1, limit));
    }

    // ---------------------------------------------------------------
    // Find by type
    // ---------------------------------------------------------------

    /**
     * Return operations filtered by type, most recent first.
     */
    public List<OperationRecord> findByType(String type, int limit) {
        String sql = "SELECT * FROM operations WHERE type = ? ORDER BY start_time DESC LIMIT ?";
        return queryList(sql, ps -> {
            ps.setString(1, type);
            ps.setInt(2, limit);
        });
    }

    // ---------------------------------------------------------------
    // Find by date range
    // ---------------------------------------------------------------

    /**
     * Return operations whose start_time falls within [from, to].
     */
    public List<OperationRecord> findByDateRange(LocalDateTime from, LocalDateTime to) {
        String sql = "SELECT * FROM operations WHERE start_time >= ? AND start_time <= ? ORDER BY start_time DESC";
        return queryList(sql, ps -> {
            ps.setTimestamp(1, Timestamp.valueOf(from));
            ps.setTimestamp(2, Timestamp.valueOf(to));
        });
    }

    // ---------------------------------------------------------------
    // Find by status
    // ---------------------------------------------------------------

    /**
     * Return operations filtered by status, most recent first.
     */
    public List<OperationRecord> findByStatus(String status, int limit) {
        String sql = "SELECT * FROM operations WHERE status = ? ORDER BY start_time DESC LIMIT ?";
        return queryList(sql, ps -> {
            ps.setString(1, status);
            ps.setInt(2, limit);
        });
    }

    // ---------------------------------------------------------------
    // Count by status
    // ---------------------------------------------------------------

    /**
     * Return the number of operations with the given status.
     */
    public int countByStatus(String status) {
        String sql = "SELECT COUNT(*) FROM operations WHERE status = ?";

        try (Connection conn = DatabaseService.getInstance().getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {

            ps.setString(1, status);

            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return rs.getInt(1);
                }
            }
        } catch (SQLException e) {
            log.warn("Failed to count operations by status {}: {}", status, e.getMessage());
        }
        return 0;
    }

    // ---------------------------------------------------------------
    // Delete older than
    // ---------------------------------------------------------------

    /**
     * Delete operations (and their cascaded errors/logs) older than the given cutoff.
     */
    public void deleteOlderThan(LocalDateTime cutoff) {
        String sql = "DELETE FROM operations WHERE start_time < ?";

        try (Connection conn = DatabaseService.getInstance().getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {

            ps.setTimestamp(1, Timestamp.valueOf(cutoff));
            int deleted = ps.executeUpdate();

            if (deleted > 0) {
                log.info("Deleted {} operations older than {}", deleted, cutoff);
            }
        } catch (SQLException e) {
            log.warn("Failed to delete operations older than {}: {}", cutoff, e.getMessage());
        }
    }

    // ---------------------------------------------------------------
    // Internal helpers
    // ---------------------------------------------------------------

    /**
     * Functional interface for setting parameters on a PreparedStatement.
     */
    @FunctionalInterface
    private interface StatementPreparer {
        void prepare(PreparedStatement ps) throws SQLException;
    }

    /**
     * Execute a query that returns a list of OperationRecords (without errors/logs).
     */
    private List<OperationRecord> queryList(String sql, StatementPreparer preparer) {
        List<OperationRecord> results = new ArrayList<>();

        try (Connection conn = DatabaseService.getInstance().getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {

            preparer.prepare(ps);

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    results.add(mapRow(rs));
                }
            }
        } catch (SQLException e) {
            log.warn("Failed to query operations: {}", e.getMessage());
        }
        return results;
    }

    /**
     * Map a single ResultSet row to an OperationRecord.
     */
    private OperationRecord mapRow(ResultSet rs) throws SQLException {
        OperationRecord record = new OperationRecord();
        record.id = rs.getString("id");
        record.name = rs.getString("name");
        record.type = rs.getString("type");
        record.status = rs.getString("status");

        Timestamp startTs = rs.getTimestamp("start_time");
        record.startTime = startTs != null ? startTs.toLocalDateTime() : null;

        Timestamp endTs = rs.getTimestamp("end_time");
        record.endTime = endTs != null ? endTs.toLocalDateTime() : null;

        record.durationMs = rs.getLong("duration_ms");
        record.message = rs.getString("message");
        record.username = rs.getString("username");
        try { record.accountContext = rs.getString("account_context"); } catch (SQLException ignored) { /* column added later */ }
        record.itemCount = rs.getInt("item_count");
        record.successCount = rs.getInt("success_count");
        record.errorCount = rs.getInt("error_count");
        return record;
    }

    /**
     * Load error messages for a given operation into its record.
     */
    private void loadErrors(Connection conn, OperationRecord record) throws SQLException {
        String sql = "SELECT error_message FROM operation_errors WHERE operation_id = ? ORDER BY timestamp";

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, record.id);

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String msg = rs.getString("error_message");
                    if (msg != null) {
                        record.errors.add(msg);
                    }
                }
            }
        }
    }

    /**
     * Load log messages for a given operation into its record.
     */
    private void loadLogs(Connection conn, OperationRecord record) throws SQLException {
        String sql = "SELECT level, message FROM operation_logs WHERE operation_id = ? ORDER BY timestamp";

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, record.id);

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String level = rs.getString("level");
                    String message = rs.getString("message");
                    String entry = (level != null ? "[" + level + "] " : "") + (message != null ? message : "");
                    record.logs.add(entry);
                }
            }
        }
    }
}
