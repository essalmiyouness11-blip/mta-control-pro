package com.agency.mtacontrol.service.sync;

import com.agency.mtacontrol.security.UserSession;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Lets a user see every admin break-glass access that ever targeted
 * them, by scanning the activity stream for
 * {@code action="audit.admin.breakglass.access" AND target=&lt;me&gt;}.
 *
 * <p>This is the user-visible side of the audit: admins can see the
 * same events via the Live Stream dialog, but end users have a right
 * to know when their personal data has been accessed — this is how
 * they find out.
 *
 * <p>The activity stream is append-only and encrypted with the team
 * activity key, so an admin can't hide their access by deleting past
 * events from their own machine — the events are S3-durable and every
 * teammate with the master password can decrypt them. Tampering
 * requires S3 write access to other admins' keys, which shows up in
 * server access logs.
 *
 * <p>Reads scan the current + previous day's partitions. Deeper history
 * is available by explicitly asking for earlier date ranges — but for
 * the login banner use-case, "last 24h" is plenty.
 */
public final class UserBreakGlassAuditFeed {

    private static final String TARGET_ACTION = "audit.admin.breakglass.access";
    private static final int LOOKBACK_HOURS = 48;

    private UserBreakGlassAuditFeed() {}

    /**
     * Entries where the current session's user was the target of a
     * break-glass access, sorted newest-first.
     */
    public static List<BreakGlassEntry> forCurrentUser() {
        String me = UserSession.getInstance().getUsername();
        if (me == null || me.isBlank()) return Collections.emptyList();
        return forUser(me);
    }

    public static List<BreakGlassEntry> forUser(String targetUsername) {
        if (!PersonalFileSyncHook.isEnabled()) return Collections.emptyList();
        if (UserSession.getInstance().getTeamActivityKey() == null) return Collections.emptyList();

        // Walk the activity stream cursor back through LOOKBACK_HOURS and
        // filter in-memory. Events are small; this is cheap.
        List<BreakGlassEntry> matches = new ArrayList<>();
        String cursor = "";
        int hopsRemaining = LOOKBACK_HOURS;
        while (hopsRemaining-- > 0) {
            ActivityStreamReader.PollResult result = ActivityStreamReader.poll(cursor);
            if (result.events().isEmpty()) break;
            for (ActivityStreamReader.Event e : result.events()) {
                if (TARGET_ACTION.equals(e.action()) && targetUsername.equals(e.target())) {
                    matches.add(BreakGlassEntry.from(e));
                }
            }
            if (result.cursor().equals(cursor)) break; // no progress — stop
            cursor = result.cursor();
        }

        matches.sort((a, b) -> {
            if (a.timestamp == null) return 1;
            if (b.timestamp == null) return -1;
            return b.timestamp.compareTo(a.timestamp);
        });
        return matches;
    }

    /** Short summary for the login banner: N accesses, latest admin + when. */
    public static String loginBannerSummary() {
        List<BreakGlassEntry> entries = forCurrentUser();
        if (entries.isEmpty()) return null;

        BreakGlassEntry latest = entries.get(0);
        String when = latest.timestamp != null
                ? java.time.Duration.between(latest.timestamp, Instant.now()).toHours() + "h ago"
                : "recently";
        if (entries.size() == 1) {
            return "Admin '" + latest.admin + "' accessed your personal files "
                    + when + ". Reason: " + latest.reason + ".";
        }
        return entries.size() + " admin break-glass accesses in the last "
                + LOOKBACK_HOURS + "h — latest by '" + latest.admin + "' " + when + ".";
    }

    /** Parsed break-glass access event. */
    public static final class BreakGlassEntry {
        public final String admin;      // actor field from the event
        public final String targetUser; // target field
        public final Instant timestamp;
        public final String reason;
        public final String machineId;
        public final String eventId;

        BreakGlassEntry(String admin, String targetUser, Instant timestamp,
                         String reason, String machineId, String eventId) {
            this.admin = admin;
            this.targetUser = targetUser;
            this.timestamp = timestamp;
            this.reason = reason;
            this.machineId = machineId;
            this.eventId = eventId;
        }

        static BreakGlassEntry from(ActivityStreamReader.Event e) {
            String reason = "";
            if (e.metadata() != null) {
                Object r = e.metadata().get("reason");
                if (r != null) reason = r.toString();
            }
            return new BreakGlassEntry(
                    e.actor(), e.target(), e.timestamp(),
                    reason, e.machineId(), e.eventId());
        }
    }
}
