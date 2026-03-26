package com.agency.mtacontrol.ui.theme;

import java.time.Duration;
import java.time.LocalDateTime;

/**
 * Utility for formatting timestamps in user-friendly relative format.
 */
public final class TimeUtils {
    private TimeUtils() {}

    /**
     * Format a timestamp as relative time ("just now", "5m ago", "2h ago", "yesterday", etc.)
     */
    public static String relative(LocalDateTime timestamp) {
        if (timestamp == null) return "—";
        Duration d = Duration.between(timestamp, LocalDateTime.now());
        long seconds = d.getSeconds();
        if (seconds < 0) return "just now";
        if (seconds < 60) return "just now";
        if (seconds < 3600) return (seconds / 60) + "m ago";
        if (seconds < 86400) return (seconds / 3600) + "h ago";
        if (seconds < 172800) return "yesterday";
        if (seconds < 604800) return (seconds / 86400) + "d ago";
        return timestamp.format(java.time.format.DateTimeFormatter.ofPattern("dd MMM"));
    }

    /**
     * Format a timestamp as relative time with full date tooltip text.
     */
    public static String relativeWithFull(LocalDateTime timestamp) {
        return relative(timestamp);
    }

    /**
     * Get full formatted timestamp for tooltip.
     */
    public static String full(LocalDateTime timestamp) {
        if (timestamp == null) return "—";
        return timestamp.format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
    }
}
