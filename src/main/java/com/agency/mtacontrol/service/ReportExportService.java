package com.agency.mtacontrol.service;

import com.agency.mtacontrol.model.IpAllocation;
import com.agency.mtacontrol.model.Server;
import com.agency.mtacontrol.service.db.AuditRepository;
import com.agency.mtacontrol.service.db.DatabaseService;
import com.agency.mtacontrol.service.db.OperationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.io.PrintWriter;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * Generates shareable HTML reports summarizing infrastructure state, recent
 * activity, and alerts. The HTML is self-contained (embedded CSS) so the file
 * can be emailed or opened in any browser — and "Print → Save as PDF" in the
 * browser produces a clean PDF without an extra dependency.
 */
public class ReportExportService {

    private static final Logger log = LoggerFactory.getLogger(ReportExportService.class);
    private static final DateTimeFormatter TS_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("MMM d, yyyy 'at' HH:mm");

    /**
     * Build and write an infrastructure summary HTML report to {@code outFile}.
     * Never throws — logs and returns false on error.
     */
    public static boolean exportInfrastructureReport(File outFile,
                                                     List<Server> servers,
                                                     List<IpAllocation> elasticIps) {
        if (outFile == null) return false;

        StringBuilder html = new StringBuilder(8192);
        writeHeader(html, "Infrastructure Report");

        // Summary stats
        long totalServers = servers != null ? servers.size() : 0;
        long runningServers = servers == null ? 0 : servers.stream()
                .filter(s -> s.getInstanceState() == Server.Status.RUNNING).count();
        long healthyServers = servers == null ? 0 : servers.stream()
                .filter(s -> s.getHealthStatus() == Server.HealthStatus.HEALTHY).count();
        long totalIps = elasticIps != null ? elasticIps.size() : 0;

        html.append("<section class=\"stats\">");
        html.append(statCard("Servers (total)", totalServers));
        html.append(statCard("Running", runningServers));
        html.append(statCard("Healthy", healthyServers));
        html.append(statCard("Elastic IPs", totalIps));
        html.append("</section>");

        // Servers table
        html.append("<h2>Servers</h2>");
        if (servers == null || servers.isEmpty()) {
            html.append("<p class=\"empty\">No servers discovered.</p>");
        } else {
            html.append("<table><thead><tr>")
                    .append("<th>Name</th><th>ID</th><th>State</th><th>Region</th><th>Type</th><th>Health</th>")
                    .append("</tr></thead><tbody>");
            for (Server s : servers) {
                html.append("<tr>")
                        .append("<td>").append(escape(s.getDisplayName())).append("</td>")
                        .append("<td class=\"mono\">").append(escape(s.getId())).append("</td>")
                        .append("<td>").append(stateBadge(s.getInstanceState())).append("</td>")
                        .append("<td>").append(escape(s.getRegion())).append("</td>")
                        .append("<td>").append(escape(s.getInstanceType())).append("</td>")
                        .append("<td>").append(healthBadge(s.getHealthStatus())).append("</td>")
                        .append("</tr>");
            }
            html.append("</tbody></table>");
        }

        // IPs table (truncated to first 50)
        html.append("<h2>Elastic IPs</h2>");
        if (elasticIps == null || elasticIps.isEmpty()) {
            html.append("<p class=\"empty\">No elastic IPs allocated.</p>");
        } else {
            html.append("<table><thead><tr>")
                    .append("<th>Public IP</th><th>Allocation ID</th><th>Instance</th><th>Instance Name</th>")
                    .append("</tr></thead><tbody>");
            int shown = 0;
            for (IpAllocation ip : elasticIps) {
                if (shown++ >= 50) break;
                html.append("<tr>")
                        .append("<td class=\"mono\">").append(escape(ip.getPublicIp())).append("</td>")
                        .append("<td class=\"mono\">").append(escape(ip.getAllocationId())).append("</td>")
                        .append("<td class=\"mono\">").append(escape(ip.getInstanceId())).append("</td>")
                        .append("<td>").append(escape(ip.getInstanceName())).append("</td>")
                        .append("</tr>");
            }
            html.append("</tbody></table>");
            if (elasticIps.size() > 50) {
                html.append("<p class=\"note\">Showing first 50 of ")
                        .append(elasticIps.size()).append(" IPs.</p>");
            }
        }

        // Recent operations (from DB)
        html.append("<h2>Recent Operations</h2>");
        try {
            DatabaseService db = DatabaseService.getInstance();
            if (db != null && db.isInitialized()) {
                List<OperationRepository.OperationRecord> recent =
                        db.operations().findByDateRange(LocalDateTime.now().minusDays(7), LocalDateTime.now());
                if (recent.isEmpty()) {
                    html.append("<p class=\"empty\">No operations in the last 7 days.</p>");
                } else {
                    html.append("<table><thead><tr>")
                            .append("<th>Started</th><th>Name</th><th>Status</th><th>User</th>")
                            .append("</tr></thead><tbody>");
                    int count = 0;
                    for (OperationRepository.OperationRecord r : recent) {
                        if (count++ >= 30) break;
                        html.append("<tr>")
                                .append("<td class=\"mono\">").append(r.startTime != null ? r.startTime.format(TS_FMT) : "").append("</td>")
                                .append("<td>").append(escape(r.name)).append("</td>")
                                .append("<td>").append(escape(r.status)).append("</td>")
                                .append("<td>").append(escape(r.username)).append("</td>")
                                .append("</tr>");
                    }
                    html.append("</tbody></table>");
                    if (recent.size() > 30) {
                        html.append("<p class=\"note\">Showing 30 most recent of ")
                                .append(recent.size()).append(" operations.</p>");
                    }
                }
            } else {
                html.append("<p class=\"empty\">Database not initialized.</p>");
            }
        } catch (Exception e) {
            html.append("<p class=\"empty\">Failed to load operations: ").append(escape(e.getMessage())).append("</p>");
        }

        writeFooter(html);

        try (PrintWriter pw = new PrintWriter(new FileWriter(outFile))) {
            pw.write(html.toString());
            log.info("Infrastructure report written to {}", outFile.getAbsolutePath());
            return true;
        } catch (IOException e) {
            log.error("Failed to write report: {}", e.getMessage());
            return false;
        }
    }

    /**
     * Build and write an audit-trail HTML report for a date range.
     */
    public static boolean exportAuditReport(File outFile, LocalDateTime from, LocalDateTime to) {
        if (outFile == null || from == null || to == null) return false;

        StringBuilder html = new StringBuilder(8192);
        writeHeader(html, "Audit Trail Report");

        html.append("<p class=\"period\">Period: <strong>")
                .append(from.format(DATE_FMT)).append("</strong> — <strong>")
                .append(to.format(DATE_FMT)).append("</strong></p>");

        try {
            DatabaseService db = DatabaseService.getInstance();
            if (db == null || !db.isInitialized()) {
                html.append("<p class=\"empty\">Database not initialized.</p>");
            } else {
                List<OperationRepository.OperationRecord> ops = db.operations().findByDateRange(from, to);
                List<AuditRepository.DnsAuditEntry> dns = db.audit().findDnsAuditRecent(500);
                List<AuditRepository.SecurityAuditEntry> sec = db.audit().findSecurityAuditRecent(500);
                List<AuditRepository.CloudAuditEntry> cloud = db.audit().findCloudAuditRecent(500);

                html.append("<section class=\"stats\">");
                html.append(statCard("Operations", ops.size()));
                html.append(statCard("DNS Changes", dns.size()));
                html.append(statCard("Security Events", sec.size()));
                html.append(statCard("Cloud Events", cloud.size()));
                html.append("</section>");

                html.append("<h2>Operations</h2>");
                renderOperations(html, ops, 50);

                html.append("<h2>DNS Changes</h2>");
                html.append("<table><thead><tr>")
                        .append("<th>When</th><th>Operation</th><th>Record</th><th>User</th><th>Success</th>")
                        .append("</tr></thead><tbody>");
                for (AuditRepository.DnsAuditEntry d : dns) {
                    if (d.timestamp == null || d.timestamp.isBefore(from) || d.timestamp.isAfter(to)) continue;
                    html.append("<tr>")
                            .append("<td class=\"mono\">").append(d.timestamp.format(TS_FMT)).append("</td>")
                            .append("<td>").append(escape(d.operation + " " + (d.recordType != null ? d.recordType : ""))).append("</td>")
                            .append("<td>").append(escape(d.domain + (d.recordName != null ? " / " + d.recordName : ""))).append("</td>")
                            .append("<td>").append(escape(d.username)).append("</td>")
                            .append("<td>").append(d.success ? "✓" : "✗").append("</td>")
                            .append("</tr>");
                }
                html.append("</tbody></table>");
            }
        } catch (Exception e) {
            html.append("<p class=\"empty\">Failed to build report: ").append(escape(e.getMessage())).append("</p>");
        }

        writeFooter(html);

        try (PrintWriter pw = new PrintWriter(new FileWriter(outFile))) {
            pw.write(html.toString());
            log.info("Audit report written to {}", outFile.getAbsolutePath());
            return true;
        } catch (IOException e) {
            log.error("Failed to write audit report: {}", e.getMessage());
            return false;
        }
    }

    private static void renderOperations(StringBuilder html,
                                         List<OperationRepository.OperationRecord> ops,
                                         int limit) {
        if (ops.isEmpty()) {
            html.append("<p class=\"empty\">No operations.</p>");
            return;
        }
        html.append("<table><thead><tr>")
                .append("<th>Started</th><th>Name</th><th>Status</th><th>User</th><th>Message</th>")
                .append("</tr></thead><tbody>");
        int count = 0;
        for (OperationRepository.OperationRecord r : ops) {
            if (count++ >= limit) break;
            html.append("<tr>")
                    .append("<td class=\"mono\">").append(r.startTime != null ? r.startTime.format(TS_FMT) : "").append("</td>")
                    .append("<td>").append(escape(r.name)).append("</td>")
                    .append("<td>").append(escape(r.status)).append("</td>")
                    .append("<td>").append(escape(r.username)).append("</td>")
                    .append("<td>").append(escape(r.message)).append("</td>")
                    .append("</tr>");
        }
        html.append("</tbody></table>");
    }

    // ============================================================
    // HTML shell
    // ============================================================

    private static void writeHeader(StringBuilder html, String title) {
        String generated = LocalDateTime.now().format(DATE_FMT);
        html.append("<!doctype html><html lang=\"en\"><head>")
                .append("<meta charset=\"utf-8\">")
                .append("<title>").append(escape(title)).append("</title>")
                .append("<style>")
                .append("body{font-family:-apple-system,Segoe UI,Roboto,Helvetica,Arial,sans-serif;margin:40px;color:#172B4D;max-width:1100px;}")
                .append("h1{border-bottom:3px solid #0052CC;padding-bottom:8px;color:#0052CC;}")
                .append("h2{margin-top:32px;color:#253858;border-bottom:1px solid #DFE1E6;padding-bottom:6px;}")
                .append(".mono{font-family:'JetBrains Mono','Courier New',monospace;font-size:12px;}")
                .append("table{width:100%;border-collapse:collapse;margin:12px 0;font-size:13px;}")
                .append("th,td{padding:8px 10px;border-bottom:1px solid #EBECF0;text-align:left;vertical-align:top;}")
                .append("th{background:#F4F5F7;color:#5E6C84;font-size:11px;text-transform:uppercase;letter-spacing:0.5px;}")
                .append("tr:hover{background:#FAFBFC;}")
                .append(".stats{display:flex;gap:16px;margin:20px 0;flex-wrap:wrap;}")
                .append(".stat-card{flex:1;min-width:180px;background:#F4F5F7;padding:16px;border-radius:8px;border-left:4px solid #0052CC;}")
                .append(".stat-value{font-size:28px;font-weight:700;color:#0052CC;}")
                .append(".stat-label{font-size:11px;text-transform:uppercase;color:#5E6C84;letter-spacing:0.5px;}")
                .append(".badge{display:inline-block;padding:2px 8px;border-radius:10px;font-size:11px;font-weight:600;}")
                .append(".badge-success{background:#E3FCEF;color:#006644;}")
                .append(".badge-warning{background:#FFFAE6;color:#974F0C;}")
                .append(".badge-danger{background:#FFEBE6;color:#BF2600;}")
                .append(".badge-neutral{background:#DFE1E6;color:#42526E;}")
                .append(".empty{color:#97A0AF;font-style:italic;}")
                .append(".note{color:#6B778C;font-size:12px;}")
                .append(".period{background:#F4F5F7;padding:12px;border-radius:6px;}")
                .append(".footer{margin-top:40px;padding-top:16px;border-top:1px solid #DFE1E6;color:#97A0AF;font-size:12px;}")
                .append("@media print{body{margin:20px;}.stats{display:block;}.stat-card{margin:8px 0;}}")
                .append("</style></head><body>")
                .append("<h1>").append(escape(title)).append("</h1>")
                .append("<p class=\"note\">Generated ").append(escape(generated)).append(" • MTA Control Center</p>");
    }

    private static void writeFooter(StringBuilder html) {
        html.append("<div class=\"footer\">Report generated by MTA Control Center.</div>")
                .append("</body></html>");
    }

    private static String statCard(String label, long value) {
        return "<div class=\"stat-card\"><div class=\"stat-value\">"
                + value
                + "</div><div class=\"stat-label\">" + escape(label) + "</div></div>";
    }

    private static String stateBadge(Server.Status state) {
        if (state == null) return "<span class=\"badge badge-neutral\">—</span>";
        String cls = switch (state) {
            case RUNNING -> "badge-success";
            case PENDING -> "badge-warning";
            case STOPPED, UNREACHABLE -> "badge-danger";
            default -> "badge-neutral";
        };
        return "<span class=\"badge " + cls + "\">" + state.name() + "</span>";
    }

    private static String healthBadge(Server.HealthStatus h) {
        if (h == null) return "<span class=\"badge badge-neutral\">unknown</span>";
        String cls = switch (h) {
            case HEALTHY -> "badge-success";
            case NEEDS_ATTENTION -> "badge-warning";
            case CRITICAL -> "badge-danger";
            default -> "badge-neutral";
        };
        return "<span class=\"badge " + cls + "\">" + h.name() + "</span>";
    }

    private static String escape(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;");
    }
}
