package com.agency.mtacontrol.service.db;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.*;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * JDBC repository for dns_audit, security_audit, and cloud_audit tables.
 */
public class AuditRepository {
    private static final Logger log = LoggerFactory.getLogger(AuditRepository.class);

    // ==================== DNS Audit ====================

    public static class DnsAuditEntry {
        public long id;
        public LocalDateTime timestamp;
        public String domain;
        public String recordType;
        public String recordName;
        public String operation;  // CREATE, UPDATE, DELETE
        public String oldValue;
        public String newValue;
        public String provider;
        public int ttl;
        public String username;
        public boolean success;
        public String errorMessage;
        public String rollbackData;
    }

    public void saveDnsAudit(DnsAuditEntry entry) {
        String sql = "INSERT INTO dns_audit (timestamp, domain, record_type, record_name, operation, " +
                "old_value, new_value, provider, ttl, username, success, error_message, rollback_data) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        try (Connection conn = DatabaseService.getInstance().getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setTimestamp(1, Timestamp.valueOf(entry.timestamp != null ? entry.timestamp : LocalDateTime.now()));
            ps.setString(2, entry.domain);
            ps.setString(3, entry.recordType);
            ps.setString(4, entry.recordName);
            ps.setString(5, entry.operation);
            ps.setString(6, entry.oldValue);
            ps.setString(7, entry.newValue);
            ps.setString(8, entry.provider);
            ps.setInt(9, entry.ttl);
            ps.setString(10, entry.username);
            ps.setBoolean(11, entry.success);
            ps.setString(12, entry.errorMessage);
            ps.setString(13, entry.rollbackData);
            ps.executeUpdate();
        } catch (SQLException e) {
            log.warn("Failed to save DNS audit entry: {}", e.getMessage());
        }
    }

    public List<DnsAuditEntry> findDnsAuditByDomain(String domain, int limit) {
        String sql = "SELECT id, timestamp, domain, record_type, record_name, operation, " +
                "old_value, new_value, provider, ttl, username, success, error_message, rollback_data " +
                "FROM dns_audit WHERE domain = ? ORDER BY timestamp DESC LIMIT ?";
        List<DnsAuditEntry> results = new ArrayList<>();
        try (Connection conn = DatabaseService.getInstance().getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, domain);
            ps.setInt(2, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    results.add(mapDnsAuditRow(rs));
                }
            }
        } catch (SQLException e) {
            log.warn("Failed to find DNS audit by domain: {}", e.getMessage());
        }
        return results;
    }

    public List<DnsAuditEntry> findDnsAuditRecent(int limit) {
        String sql = "SELECT id, timestamp, domain, record_type, record_name, operation, " +
                "old_value, new_value, provider, ttl, username, success, error_message, rollback_data " +
                "FROM dns_audit ORDER BY timestamp DESC LIMIT ?";
        List<DnsAuditEntry> results = new ArrayList<>();
        try (Connection conn = DatabaseService.getInstance().getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    results.add(mapDnsAuditRow(rs));
                }
            }
        } catch (SQLException e) {
            log.warn("Failed to find recent DNS audit entries: {}", e.getMessage());
        }
        return results;
    }

    private DnsAuditEntry mapDnsAuditRow(ResultSet rs) throws SQLException {
        DnsAuditEntry entry = new DnsAuditEntry();
        entry.id = rs.getLong("id");
        Timestamp ts = rs.getTimestamp("timestamp");
        entry.timestamp = ts != null ? ts.toLocalDateTime() : null;
        entry.domain = rs.getString("domain");
        entry.recordType = rs.getString("record_type");
        entry.recordName = rs.getString("record_name");
        entry.operation = rs.getString("operation");
        entry.oldValue = rs.getString("old_value");
        entry.newValue = rs.getString("new_value");
        entry.provider = rs.getString("provider");
        entry.ttl = rs.getInt("ttl");
        entry.username = rs.getString("username");
        entry.success = rs.getBoolean("success");
        entry.errorMessage = rs.getString("error_message");
        entry.rollbackData = rs.getString("rollback_data");
        return entry;
    }

    // ==================== Security Audit ====================

    public static class SecurityAuditEntry {
        public long id;
        public LocalDateTime timestamp;
        public String action;
        public String details;
        public String username;
        public String sessionId;
        public String role;
        public String ipAddress;
        public String machineId;
        public boolean isRemote;
    }

    public void saveSecurityAudit(SecurityAuditEntry entry) {
        String sql = "INSERT INTO security_audit (timestamp, action, details, username, session_id, role, ip_address) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?)";
        try (Connection conn = DatabaseService.getInstance().getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setTimestamp(1, Timestamp.valueOf(entry.timestamp != null ? entry.timestamp : LocalDateTime.now()));
            ps.setString(2, entry.action);
            ps.setString(3, entry.details);
            ps.setString(4, entry.username);
            ps.setString(5, entry.sessionId);
            ps.setString(6, entry.role);
            ps.setString(7, entry.ipAddress);
            ps.executeUpdate();
        } catch (SQLException e) {
            log.warn("Failed to save security audit entry: {}", e.getMessage());
        }
    }

    public List<SecurityAuditEntry> findSecurityAuditByUser(String username, int limit) {
        String sql = "SELECT id, timestamp, action, details, username, session_id, role, ip_address " +
                "FROM security_audit WHERE username = ? ORDER BY timestamp DESC LIMIT ?";
        List<SecurityAuditEntry> results = new ArrayList<>();
        try (Connection conn = DatabaseService.getInstance().getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, username);
            ps.setInt(2, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    results.add(mapSecurityAuditRow(rs));
                }
            }
        } catch (SQLException e) {
            log.warn("Failed to find security audit by user: {}", e.getMessage());
        }
        return results;
    }

    public List<SecurityAuditEntry> findSecurityAuditRecent(int limit) {
        String sql = "SELECT id, timestamp, action, details, username, session_id, role, ip_address " +
                "FROM security_audit ORDER BY timestamp DESC LIMIT ?";
        List<SecurityAuditEntry> results = new ArrayList<>();
        try (Connection conn = DatabaseService.getInstance().getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    results.add(mapSecurityAuditRow(rs));
                }
            }
        } catch (SQLException e) {
            log.warn("Failed to find recent security audit entries: {}", e.getMessage());
        }
        return results;
    }

    public void saveRemoteSecurityAudit(SecurityAuditEntry entry, String machineId) {
        String sql = "INSERT INTO security_audit (timestamp, action, details, username, session_id, role, ip_address, machine_id, is_remote) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, TRUE)";
        try (Connection conn = DatabaseService.getInstance().getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setTimestamp(1, Timestamp.valueOf(entry.timestamp != null ? entry.timestamp : LocalDateTime.now()));
            ps.setString(2, entry.action);
            ps.setString(3, entry.details);
            ps.setString(4, entry.username);
            ps.setString(5, entry.sessionId);
            ps.setString(6, entry.role);
            ps.setString(7, entry.ipAddress);
            ps.setString(8, machineId);
            ps.executeUpdate();
        } catch (SQLException e) {
            log.warn("Failed to save remote security audit entry: {}", e.getMessage());
        }
    }

    public List<SecurityAuditEntry> findAllAuditRecent(int limit) {
        String sql = "SELECT id, timestamp, action, details, username, session_id, role, ip_address, machine_id, is_remote " +
                "FROM security_audit ORDER BY timestamp DESC LIMIT ?";
        List<SecurityAuditEntry> results = new ArrayList<>();
        try (Connection conn = DatabaseService.getInstance().getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    SecurityAuditEntry entry = mapSecurityAuditRow(rs);
                    entry.machineId = rs.getString("machine_id");
                    entry.isRemote = rs.getBoolean("is_remote");
                    results.add(entry);
                }
            }
        } catch (SQLException e) {
            log.warn("Failed to find all audit entries: {}", e.getMessage());
        }
        return results;
    }

    public boolean isDuplicateAudit(LocalDateTime timestamp, String username, String action) {
        String sql = "SELECT COUNT(*) FROM security_audit WHERE timestamp = ? AND username = ? AND action = ?";
        try (Connection conn = DatabaseService.getInstance().getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setTimestamp(1, Timestamp.valueOf(timestamp));
            ps.setString(2, username);
            ps.setString(3, action);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return rs.getInt(1) > 0;
                }
            }
        } catch (SQLException e) {
            log.warn("Failed to check duplicate audit entry: {}", e.getMessage());
        }
        return false;
    }

    private SecurityAuditEntry mapSecurityAuditRow(ResultSet rs) throws SQLException {
        SecurityAuditEntry entry = new SecurityAuditEntry();
        entry.id = rs.getLong("id");
        Timestamp ts = rs.getTimestamp("timestamp");
        entry.timestamp = ts != null ? ts.toLocalDateTime() : null;
        entry.action = rs.getString("action");
        entry.details = rs.getString("details");
        entry.username = rs.getString("username");
        entry.sessionId = rs.getString("session_id");
        entry.role = rs.getString("role");
        entry.ipAddress = rs.getString("ip_address");
        return entry;
    }

    // ==================== Cloud Audit ====================

    public static class CloudAuditEntry {
        public long id;
        public LocalDateTime timestamp;
        public String username;
        public String operation;
        public String provider;
        public String resourceType;
        public String resourceId;
        public boolean authorized;
        public boolean success;
        public long durationMs;
        public String errorMessage;
    }

    public void saveCloudAudit(CloudAuditEntry entry) {
        String sql = "INSERT INTO cloud_audit (timestamp, username, operation, provider, resource_type, " +
                "resource_id, authorized, success, duration_ms, error_message) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        try (Connection conn = DatabaseService.getInstance().getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setTimestamp(1, Timestamp.valueOf(entry.timestamp != null ? entry.timestamp : LocalDateTime.now()));
            ps.setString(2, entry.username);
            ps.setString(3, entry.operation);
            ps.setString(4, entry.provider);
            ps.setString(5, entry.resourceType);
            ps.setString(6, entry.resourceId);
            ps.setBoolean(7, entry.authorized);
            ps.setBoolean(8, entry.success);
            ps.setLong(9, entry.durationMs);
            ps.setString(10, entry.errorMessage);
            ps.executeUpdate();
        } catch (SQLException e) {
            log.warn("Failed to save cloud audit entry: {}", e.getMessage());
        }
    }

    public List<CloudAuditEntry> findCloudAuditRecent(int limit) {
        String sql = "SELECT id, timestamp, username, operation, provider, resource_type, " +
                "resource_id, authorized, success, duration_ms, error_message " +
                "FROM cloud_audit ORDER BY timestamp DESC LIMIT ?";
        List<CloudAuditEntry> results = new ArrayList<>();
        try (Connection conn = DatabaseService.getInstance().getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    results.add(mapCloudAuditRow(rs));
                }
            }
        } catch (SQLException e) {
            log.warn("Failed to find recent cloud audit entries: {}", e.getMessage());
        }
        return results;
    }

    public List<CloudAuditEntry> findCloudAuditByUser(String username, int limit) {
        String sql = "SELECT id, timestamp, username, operation, provider, resource_type, " +
                "resource_id, authorized, success, duration_ms, error_message " +
                "FROM cloud_audit WHERE username = ? ORDER BY timestamp DESC LIMIT ?";
        List<CloudAuditEntry> results = new ArrayList<>();
        try (Connection conn = DatabaseService.getInstance().getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, username);
            ps.setInt(2, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    results.add(mapCloudAuditRow(rs));
                }
            }
        } catch (SQLException e) {
            log.warn("Failed to find cloud audit by user: {}", e.getMessage());
        }
        return results;
    }

    public int countUnauthorized() {
        String sql = "SELECT COUNT(*) FROM cloud_audit WHERE authorized = false";
        try (Connection conn = DatabaseService.getInstance().getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            if (rs.next()) {
                return rs.getInt(1);
            }
        } catch (SQLException e) {
            log.warn("Failed to count unauthorized cloud audit entries: {}", e.getMessage());
        }
        return 0;
    }

    private CloudAuditEntry mapCloudAuditRow(ResultSet rs) throws SQLException {
        CloudAuditEntry entry = new CloudAuditEntry();
        entry.id = rs.getLong("id");
        Timestamp ts = rs.getTimestamp("timestamp");
        entry.timestamp = ts != null ? ts.toLocalDateTime() : null;
        entry.username = rs.getString("username");
        entry.operation = rs.getString("operation");
        entry.provider = rs.getString("provider");
        entry.resourceType = rs.getString("resource_type");
        entry.resourceId = rs.getString("resource_id");
        entry.authorized = rs.getBoolean("authorized");
        entry.success = rs.getBoolean("success");
        entry.durationMs = rs.getLong("duration_ms");
        entry.errorMessage = rs.getString("error_message");
        return entry;
    }
}
