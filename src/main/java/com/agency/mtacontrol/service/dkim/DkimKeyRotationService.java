package com.agency.mtacontrol.service.dkim;

import com.agency.mtacontrol.service.db.DatabaseService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.*;
import java.time.LocalDateTime;
import java.util.*;

/**
 * DKIM Key Rotation management service.
 * Tracks active selectors, schedules rotations, and maintains rotation history.
 * Uses H2 database for persistence.
 */
public class DkimKeyRotationService {

    private static final Logger log = LoggerFactory.getLogger(DkimKeyRotationService.class);

    // ==================== Data Models ====================

    public static class DkimSelector {
        public long id;
        public String domain;
        public String selector;        // e.g., "mail", "dkim202603"
        public int keyBits;            // 1024, 2048, 4096
        public String status;          // ACTIVE, RETIRING, RETIRED, PENDING
        public LocalDateTime createdAt;
        public LocalDateTime activatedAt;
        public LocalDateTime retiredAt;
        public LocalDateTime expiresAt; // When this key should be rotated
        public String publicKeyHash;   // SHA256 of public key for identification

        public boolean isExpired() {
            return expiresAt != null && LocalDateTime.now().isAfter(expiresAt);
        }

        public long daysUntilExpiry() {
            if (expiresAt == null) return Long.MAX_VALUE;
            return java.time.Duration.between(LocalDateTime.now(), expiresAt).toDays();
        }
    }

    public static class RotationPlan {
        public String domain;
        public DkimSelector currentSelector;
        public String newSelectorName;   // Generated name like "dkim202604"
        public int newKeyBits;
        public LocalDateTime plannedDate;
        public String status;            // PLANNED, IN_PROGRESS, COMPLETED, FAILED

        public List<String> steps = new ArrayList<>();
    }

    // ==================== Schema ====================

    /**
     * Create the DKIM rotation tables if they don't exist.
     * Call during DatabaseService initialization.
     */
    public void ensureSchema() {
        if (!DatabaseService.getInstance().isInitialized()) return;
        try (Connection conn = DatabaseService.getInstance().getConnection();
             Statement stmt = conn.createStatement()) {

            stmt.execute("""
                CREATE TABLE IF NOT EXISTS dkim_selectors (
                    id BIGINT AUTO_INCREMENT PRIMARY KEY,
                    domain VARCHAR(255) NOT NULL,
                    selector VARCHAR(100) NOT NULL,
                    key_bits INT DEFAULT 2048,
                    status VARCHAR(20) DEFAULT 'ACTIVE',
                    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    activated_at TIMESTAMP,
                    retired_at TIMESTAMP,
                    expires_at TIMESTAMP,
                    public_key_hash VARCHAR(64),
                    UNIQUE(domain, selector)
                )
            """);

            stmt.execute("CREATE INDEX IF NOT EXISTS idx_dkim_sel_domain ON dkim_selectors(domain)");
            stmt.execute("CREATE INDEX IF NOT EXISTS idx_dkim_sel_status ON dkim_selectors(status)");

            stmt.execute("""
                CREATE TABLE IF NOT EXISTS dkim_rotation_history (
                    id BIGINT AUTO_INCREMENT PRIMARY KEY,
                    domain VARCHAR(255) NOT NULL,
                    old_selector VARCHAR(100),
                    new_selector VARCHAR(100),
                    key_bits INT,
                    rotated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    rotated_by VARCHAR(100),
                    status VARCHAR(20),
                    error_message TEXT
                )
            """);

            log.debug("DKIM rotation schema verified");
        } catch (SQLException e) {
            log.warn("Failed to create DKIM rotation schema: {}", e.getMessage());
        }
    }

    // ==================== Selector Management ====================

    public void registerSelector(String domain, String selector, int keyBits, int rotationDays) {
        // INSERT into dkim_selectors with expires_at = now + rotationDays
        if (!DatabaseService.getInstance().isInitialized()) return;
        try (Connection conn = DatabaseService.getInstance().getConnection();
             PreparedStatement ps = conn.prepareStatement(
                "MERGE INTO dkim_selectors (domain, selector, key_bits, status, activated_at, expires_at) " +
                "KEY (domain, selector) VALUES (?, ?, ?, 'ACTIVE', CURRENT_TIMESTAMP, DATEADD('DAY', ?, CURRENT_TIMESTAMP))")) {
            ps.setString(1, domain);
            ps.setString(2, selector);
            ps.setInt(3, keyBits);
            ps.setInt(4, rotationDays);
            ps.executeUpdate();
            log.info("Registered DKIM selector: {}._domainkey.{} ({}bit, {}day rotation)", selector, domain, keyBits, rotationDays);
        } catch (SQLException e) {
            log.warn("Failed to register selector: {}", e.getMessage());
        }
    }

    public List<DkimSelector> getActiveSelectors(String domain) {
        List<DkimSelector> results = new ArrayList<>();
        if (!DatabaseService.getInstance().isInitialized()) return results;
        try (Connection conn = DatabaseService.getInstance().getConnection();
             PreparedStatement ps = conn.prepareStatement(
                "SELECT * FROM dkim_selectors WHERE domain = ? AND status = 'ACTIVE' ORDER BY activated_at DESC")) {
            ps.setString(1, domain);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) results.add(mapSelector(rs));
            }
        } catch (SQLException e) {
            log.warn("Failed to get active selectors: {}", e.getMessage());
        }
        return results;
    }

    public List<DkimSelector> getAllSelectors(String domain) {
        List<DkimSelector> results = new ArrayList<>();
        if (!DatabaseService.getInstance().isInitialized()) return results;
        try (Connection conn = DatabaseService.getInstance().getConnection();
             PreparedStatement ps = conn.prepareStatement(
                "SELECT * FROM dkim_selectors WHERE domain = ? ORDER BY created_at DESC")) {
            ps.setString(1, domain);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) results.add(mapSelector(rs));
            }
        } catch (SQLException e) {
            log.warn("Failed to get selectors: {}", e.getMessage());
        }
        return results;
    }

    public List<DkimSelector> getExpiringSoon(int daysThreshold) {
        List<DkimSelector> results = new ArrayList<>();
        if (!DatabaseService.getInstance().isInitialized()) return results;
        try (Connection conn = DatabaseService.getInstance().getConnection();
             PreparedStatement ps = conn.prepareStatement(
                "SELECT * FROM dkim_selectors WHERE status = 'ACTIVE' AND expires_at IS NOT NULL " +
                "AND expires_at < DATEADD('DAY', ?, CURRENT_TIMESTAMP) ORDER BY expires_at")) {
            ps.setInt(1, daysThreshold);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) results.add(mapSelector(rs));
            }
        } catch (SQLException e) {
            log.warn("Failed to get expiring selectors: {}", e.getMessage());
        }
        return results;
    }

    // ==================== Rotation Planning ====================

    public RotationPlan planRotation(String domain, int newKeyBits) {
        RotationPlan plan = new RotationPlan();
        plan.domain = domain;
        plan.newKeyBits = newKeyBits;
        plan.newSelectorName = generateSelectorName();
        plan.plannedDate = LocalDateTime.now();
        plan.status = "PLANNED";

        List<DkimSelector> active = getActiveSelectors(domain);
        plan.currentSelector = active.isEmpty() ? null : active.get(0);

        plan.steps.add("1. Generate new " + newKeyBits + "-bit RSA key pair");
        plan.steps.add("2. Deploy new key to all PMTA servers with selector '" + plan.newSelectorName + "'");
        plan.steps.add("3. Add DNS TXT record: " + plan.newSelectorName + "._domainkey." + domain);
        plan.steps.add("4. Wait for DNS propagation (up to 24h)");
        plan.steps.add("5. Update PMTA config to use new selector for signing");
        plan.steps.add("6. Verify DKIM signatures with new key");
        if (plan.currentSelector != null) {
            plan.steps.add("7. Retire old selector '" + plan.currentSelector.selector + "' (keep DNS for 7 days)");
            plan.steps.add("8. Remove old DNS record after grace period");
        }

        return plan;
    }

    public void recordRotation(String domain, String oldSelector, String newSelector,
                                int keyBits, String username, boolean success, String error) {
        if (!DatabaseService.getInstance().isInitialized()) return;
        try (Connection conn = DatabaseService.getInstance().getConnection();
             PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO dkim_rotation_history (domain, old_selector, new_selector, key_bits, rotated_by, status, error_message) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?)")) {
            ps.setString(1, domain);
            ps.setString(2, oldSelector);
            ps.setString(3, newSelector);
            ps.setInt(4, keyBits);
            ps.setString(5, username);
            ps.setString(6, success ? "COMPLETED" : "FAILED");
            ps.setString(7, error);
            ps.executeUpdate();

            if (success) {
                // Retire old selector
                if (oldSelector != null) {
                    try (PreparedStatement retire = conn.prepareStatement(
                        "UPDATE dkim_selectors SET status = 'RETIRED', retired_at = CURRENT_TIMESTAMP WHERE domain = ? AND selector = ?")) {
                        retire.setString(1, domain);
                        retire.setString(2, oldSelector);
                        retire.executeUpdate();
                    }
                }
            }
        } catch (SQLException e) {
            log.warn("Failed to record rotation: {}", e.getMessage());
        }
    }

    public List<Map<String, Object>> getRotationHistory(String domain, int limit) {
        List<Map<String, Object>> results = new ArrayList<>();
        if (!DatabaseService.getInstance().isInitialized()) return results;
        try (Connection conn = DatabaseService.getInstance().getConnection();
             PreparedStatement ps = conn.prepareStatement(
                "SELECT * FROM dkim_rotation_history WHERE domain = ? ORDER BY rotated_at DESC LIMIT ?")) {
            ps.setString(1, domain);
            ps.setInt(2, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("domain", rs.getString("domain"));
                    row.put("oldSelector", rs.getString("old_selector"));
                    row.put("newSelector", rs.getString("new_selector"));
                    row.put("keyBits", rs.getInt("key_bits"));
                    row.put("rotatedAt", rs.getTimestamp("rotated_at") != null ? rs.getTimestamp("rotated_at").toLocalDateTime() : null);
                    row.put("rotatedBy", rs.getString("rotated_by"));
                    row.put("status", rs.getString("status"));
                    row.put("error", rs.getString("error_message"));
                    results.add(row);
                }
            }
        } catch (SQLException e) {
            log.warn("Failed to get rotation history: {}", e.getMessage());
        }
        return results;
    }

    // ==================== Helpers ====================

    private String generateSelectorName() {
        java.time.format.DateTimeFormatter fmt = java.time.format.DateTimeFormatter.ofPattern("yyyyMM");
        return "dkim" + LocalDateTime.now().format(fmt);
    }

    private DkimSelector mapSelector(ResultSet rs) throws SQLException {
        DkimSelector sel = new DkimSelector();
        sel.id = rs.getLong("id");
        sel.domain = rs.getString("domain");
        sel.selector = rs.getString("selector");
        sel.keyBits = rs.getInt("key_bits");
        sel.status = rs.getString("status");
        sel.createdAt = rs.getTimestamp("created_at") != null ? rs.getTimestamp("created_at").toLocalDateTime() : null;
        sel.activatedAt = rs.getTimestamp("activated_at") != null ? rs.getTimestamp("activated_at").toLocalDateTime() : null;
        sel.retiredAt = rs.getTimestamp("retired_at") != null ? rs.getTimestamp("retired_at").toLocalDateTime() : null;
        sel.expiresAt = rs.getTimestamp("expires_at") != null ? rs.getTimestamp("expires_at").toLocalDateTime() : null;
        sel.publicKeyHash = rs.getString("public_key_hash");
        return sel;
    }
}
