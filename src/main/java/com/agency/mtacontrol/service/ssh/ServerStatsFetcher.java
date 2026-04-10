package com.agency.mtacontrol.service.ssh;

import com.agency.mtacontrol.model.Credentials;
import com.agency.mtacontrol.ui.components.ServerStatsWidget;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Fetches live CPU/memory/disk stats from a remote host over SSH and returns
 * them as a {@link ServerStatsWidget.Stats} snapshot.
 *
 * Uses a single compound command to minimize round-trips:
 *   top -bn1  (CPU idle)
 *   free -m   (memory usage)
 *   df -h /   (root disk usage)
 *
 * Parsing is tolerant — any field that fails falls back to 0 rather than
 * throwing, so a partial failure still produces a usable snapshot.
 */
public final class ServerStatsFetcher {

    private static final Logger log = LoggerFactory.getLogger(ServerStatsFetcher.class);

    // One-shot compound command with unique delimiters we can split on client side.
    private static final String COMMAND =
            "echo '===CPU===' && top -bn1 | grep 'Cpu(s)' && "
                    + "echo '===MEM===' && free -m | awk '/Mem:/{print $2,$3}' && "
                    + "echo '===DISK===' && df -h --output=pcent / | tail -n1";

    private ServerStatsFetcher() {}

    /**
     * Run the remote command and parse a Stats snapshot. Returns null on
     * failure (caller can decide to keep the previous value).
     */
    private static final SshConnectionService SSH = new SshConnectionService();

    public static ServerStatsWidget.Stats fetch(Credentials.SshCredentials creds) {
        if (creds == null) return null;
        try {
            SshConnectionService.CommandResult result = SSH.executeCommand(creds, COMMAND, 10);
            if (result == null || result.stdout == null) return null;
            return parse(result.stdout);
        } catch (Exception e) {
            log.debug("ServerStatsFetcher SSH query failed: {}", e.getMessage());
            return null;
        }
    }

    /** Parse the compound command output into a Stats snapshot. */
    static ServerStatsWidget.Stats parse(String stdout) {
        double cpu = 0, mem = 0, disk = 0;
        String section = null;
        for (String raw : stdout.split("\\r?\\n")) {
            String line = raw.trim();
            if (line.isEmpty()) continue;
            if (line.startsWith("===")) {
                section = line.replace("=", "").trim();
                continue;
            }
            try {
                switch (section == null ? "" : section) {
                    case "CPU" -> cpu = parseCpu(line);
                    case "MEM" -> mem = parseMem(line);
                    case "DISK" -> disk = parseDisk(line);
                    default -> { /* ignore */ }
                }
            } catch (Exception ignored) {
                // Tolerate malformed lines from odd distros
            }
        }
        return new ServerStatsWidget.Stats(cpu, mem, disk);
    }

    /**
     * Parse the 'Cpu(s)' line from top. Format varies across distros; we look
     * for an "id" (idle) field and compute 100 - idle.
     *
     * Example: Cpu(s):  3.2 us,  0.8 sy,  0.0 ni, 95.5 id,  0.5 wa, ...
     */
    private static double parseCpu(String line) {
        String[] parts = line.split(",");
        for (String p : parts) {
            p = p.trim();
            if (p.endsWith("id")) {
                String numStr = p.substring(0, p.length() - 2).trim();
                int sp = numStr.lastIndexOf(' ');
                if (sp >= 0) numStr = numStr.substring(sp + 1);
                double idle = Double.parseDouble(numStr);
                return Math.max(0, Math.min(100, 100 - idle));
            }
        }
        return 0;
    }

    /** Parse "total used" from free -m and return percent. */
    private static double parseMem(String line) {
        String[] parts = line.trim().split("\\s+");
        if (parts.length < 2) return 0;
        double total = Double.parseDouble(parts[0]);
        double used = Double.parseDouble(parts[1]);
        if (total <= 0) return 0;
        return Math.max(0, Math.min(100, 100.0 * used / total));
    }

    /** Parse df percentage like "42%". */
    private static double parseDisk(String line) {
        String s = line.trim();
        if (s.endsWith("%")) s = s.substring(0, s.length() - 1);
        return Math.max(0, Math.min(100, Double.parseDouble(s.trim())));
    }
}
