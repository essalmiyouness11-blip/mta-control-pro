package com.agency.mtacontrol.security.export;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Admin-configurable settings for {@link ScheduledAuditExporter}.
 * Persisted as a single JSON file so admins can tweak without rebuilding.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class ExportScheduleConfig {

    private boolean enabled = false;
    /** Destination folder. If null, defaults to {@code <appData>/audit-exports}. */
    private String targetFolder;
    /** Hour of day (0-23, local time) at which to run the daily export. */
    private int runAtHour = 2;
    /** How many days back to include in each export. */
    private int rangeDays = 30;
    /** Keep exports newer than this many days; older ones are swept. */
    private int retentionDays = 90;

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }

    public String getTargetFolder() { return targetFolder; }
    public void setTargetFolder(String targetFolder) { this.targetFolder = targetFolder; }

    public int getRunAtHour() { return runAtHour; }
    public void setRunAtHour(int runAtHour) { this.runAtHour = runAtHour; }

    public int getRangeDays() { return rangeDays; }
    public void setRangeDays(int rangeDays) { this.rangeDays = rangeDays; }

    public int getRetentionDays() { return retentionDays; }
    public void setRetentionDays(int retentionDays) { this.retentionDays = retentionDays; }
}
