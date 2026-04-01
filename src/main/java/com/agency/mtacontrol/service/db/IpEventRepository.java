package com.agency.mtacontrol.service.db;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.*;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * JDBC repository for the ip_events table.
 * Uses DatabaseService for connection management and try-with-resources for cleanup.
 */
public class IpEventRepository {
    private static final Logger log = LoggerFactory.getLogger(IpEventRepository.class);

    public static class IpEvent {
        public long id;
        public String publicIp;
        public String eventType;   // ALLOCATED, RELEASED, ASSOCIATED, DISASSOCIATED, PTR_SET, PTR_RESET, BLACKLISTED, RENEWED
        public String details;
        public LocalDateTime timestamp;
        public String allocationId;
        public String instanceId;
        public String instanceName;
        public String region;
        public String username;
        public String operationId;
        public String ptrOld;
        public String ptrNew;
    }

    /**
     * Insert a new ip_event record.
     */
    public void save(IpEvent event) {
        String sql = """
                INSERT INTO ip_events (public_ip, event_type, details, timestamp, allocation_id,
                    instance_id, instance_name, region, username, operation_id, ptr_old, ptr_new)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """;

        try (Connection conn = DatabaseService.getInstance().getConnection();
             PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {

            ps.setString(1, event.publicIp);
            ps.setString(2, event.eventType);
            ps.setString(3, event.details);
            ps.setTimestamp(4, event.timestamp != null
                    ? Timestamp.valueOf(event.timestamp)
                    : Timestamp.valueOf(LocalDateTime.now()));
            ps.setString(5, event.allocationId);
            ps.setString(6, event.instanceId);
            ps.setString(7, event.instanceName);
            ps.setString(8, event.region);
            ps.setString(9, event.username);
            ps.setString(10, event.operationId);
            ps.setString(11, event.ptrOld);
            ps.setString(12, event.ptrNew);

            ps.executeUpdate();

            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) {
                    event.id = keys.getLong(1);
                }
            }
        } catch (SQLException e) {
            log.warn("Failed to save ip_event for IP {}: {}", event.publicIp, e.getMessage());
        }
    }

    /**
     * Find all events for a specific IP address, most recent first.
     */
    public List<IpEvent> findByIp(String publicIp, int limit) {
        String sql = "SELECT * FROM ip_events WHERE public_ip = ? ORDER BY timestamp DESC LIMIT ?";

        try (Connection conn = DatabaseService.getInstance().getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {

            ps.setString(1, publicIp);
            ps.setInt(2, limit);

            return extractEvents(ps);
        } catch (SQLException e) {
            log.warn("Failed to find ip_events by IP {}: {}", publicIp, e.getMessage());
            return List.of();
        }
    }

    /**
     * Find all events for a specific instance, most recent first.
     */
    public List<IpEvent> findByInstance(String instanceId, int limit) {
        String sql = "SELECT * FROM ip_events WHERE instance_id = ? ORDER BY timestamp DESC LIMIT ?";

        try (Connection conn = DatabaseService.getInstance().getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {

            ps.setString(1, instanceId);
            ps.setInt(2, limit);

            return extractEvents(ps);
        } catch (SQLException e) {
            log.warn("Failed to find ip_events by instance {}: {}", instanceId, e.getMessage());
            return List.of();
        }
    }

    /**
     * Find all events within a date range, most recent first.
     */
    public List<IpEvent> findByDateRange(LocalDateTime from, LocalDateTime to) {
        String sql = "SELECT * FROM ip_events WHERE timestamp >= ? AND timestamp <= ? ORDER BY timestamp DESC";

        try (Connection conn = DatabaseService.getInstance().getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {

            ps.setTimestamp(1, Timestamp.valueOf(from));
            ps.setTimestamp(2, Timestamp.valueOf(to));

            return extractEvents(ps);
        } catch (SQLException e) {
            log.warn("Failed to find ip_events by date range: {}", e.getMessage());
            return List.of();
        }
    }

    /**
     * Find events filtered by event type, most recent first.
     */
    public List<IpEvent> findByType(String eventType, int limit) {
        String sql = "SELECT * FROM ip_events WHERE event_type = ? ORDER BY timestamp DESC LIMIT ?";

        try (Connection conn = DatabaseService.getInstance().getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {

            ps.setString(1, eventType);
            ps.setInt(2, limit);

            return extractEvents(ps);
        } catch (SQLException e) {
            log.warn("Failed to find ip_events by type {}: {}", eventType, e.getMessage());
            return List.of();
        }
    }

    /**
     * Find the most recent events across all IPs.
     */
    public List<IpEvent> findRecent(int limit) {
        String sql = "SELECT * FROM ip_events ORDER BY timestamp DESC LIMIT ?";

        try (Connection conn = DatabaseService.getInstance().getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {

            ps.setInt(1, limit);

            return extractEvents(ps);
        } catch (SQLException e) {
            log.warn("Failed to find recent ip_events: {}", e.getMessage());
            return List.of();
        }
    }

    /**
     * Find all events linked to a specific operation.
     */
    public List<IpEvent> findByOperationId(String operationId) {
        String sql = "SELECT * FROM ip_events WHERE operation_id = ? ORDER BY timestamp DESC";

        try (Connection conn = DatabaseService.getInstance().getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {

            ps.setString(1, operationId);

            return extractEvents(ps);
        } catch (SQLException e) {
            log.warn("Failed to find ip_events by operation {}: {}", operationId, e.getMessage());
            return List.of();
        }
    }

    /**
     * Count the total number of events for a specific IP.
     */
    public int countByIp(String publicIp) {
        String sql = "SELECT COUNT(*) FROM ip_events WHERE public_ip = ?";

        try (Connection conn = DatabaseService.getInstance().getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {

            ps.setString(1, publicIp);

            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return rs.getInt(1);
                }
            }
        } catch (SQLException e) {
            log.warn("Failed to count ip_events for IP {}: {}", publicIp, e.getMessage());
        }
        return 0;
    }

    // ==================== Internal helpers ====================

    /**
     * Execute a prepared statement and map the ResultSet to a list of IpEvent objects.
     */
    private List<IpEvent> extractEvents(PreparedStatement ps) throws SQLException {
        List<IpEvent> events = new ArrayList<>();

        try (ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                events.add(mapRow(rs));
            }
        }
        return events;
    }

    /**
     * Map a single ResultSet row to an IpEvent.
     */
    private IpEvent mapRow(ResultSet rs) throws SQLException {
        IpEvent event = new IpEvent();
        event.id = rs.getLong("id");
        event.publicIp = rs.getString("public_ip");
        event.eventType = rs.getString("event_type");
        event.details = rs.getString("details");

        Timestamp ts = rs.getTimestamp("timestamp");
        event.timestamp = ts != null ? ts.toLocalDateTime() : null;

        event.allocationId = rs.getString("allocation_id");
        event.instanceId = rs.getString("instance_id");
        event.instanceName = rs.getString("instance_name");
        event.region = rs.getString("region");
        event.username = rs.getString("username");
        event.operationId = rs.getString("operation_id");
        event.ptrOld = rs.getString("ptr_old");
        event.ptrNew = rs.getString("ptr_new");

        return event;
    }
}
