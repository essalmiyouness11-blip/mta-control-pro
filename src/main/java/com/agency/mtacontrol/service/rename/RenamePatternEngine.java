package com.agency.mtacontrol.service.rename;

import com.agency.mtacontrol.util.RandomNameGenerator;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Expands a bulk-rename pattern across a list of {@link RenameTarget}s.
 *
 * Supported tokens:
 * <ul>
 *   <li>{@code {n}}    — sequence number, zero-padded to width of total count
 *                        (1..N → "01", "02", ...)</li>
 *   <li>{@code {i}}    — sequence number, no padding (1..N)</li>
 *   <li>{@code {az}}   — target's availability zone / region suffix; empty if unset</li>
 *   <li>{@code {rand}} — fresh random name from {@link RandomNameGenerator}</li>
 *   <li>{@code {old}}  — target's current name (useful for "prefix-{old}")</li>
 * </ul>
 */
public final class RenamePatternEngine {

    private RenamePatternEngine() {}

    /**
     * Apply {@code pattern} to each target. Returns an ordered map of
     * {@code resourceId → newName} preserving the input order.
     */
    public static Map<String, String> expand(String pattern, List<RenameTarget> targets) {
        Map<String, String> out = new LinkedHashMap<>();
        if (pattern == null || targets == null || targets.isEmpty()) return out;

        int total = targets.size();
        int width = String.valueOf(total).length();

        for (int i = 0; i < total; i++) {
            RenameTarget t = targets.get(i);
            String name = expandOne(pattern, i + 1, width, t);
            out.put(t.resourceId(), name);
        }
        return out;
    }

    /**
     * Expand the pattern but return preview rows (id, old, new) — used by the dialog
     * to show a live preview without committing.
     */
    public static List<PreviewRow> preview(String pattern, List<RenameTarget> targets) {
        List<PreviewRow> rows = new ArrayList<>(targets.size());
        if (pattern == null || pattern.isEmpty()) {
            for (RenameTarget t : targets) {
                rows.add(new PreviewRow(t.resourceId(), t.safeCurrentName(), t.safeCurrentName()));
            }
            return rows;
        }
        int total = targets.size();
        int width = String.valueOf(total).length();
        for (int i = 0; i < total; i++) {
            RenameTarget t = targets.get(i);
            rows.add(new PreviewRow(t.resourceId(), t.safeCurrentName(),
                    expandOne(pattern, i + 1, width, t)));
        }
        return rows;
    }

    private static String expandOne(String pattern, int index, int width, RenameTarget t) {
        String paddedN = String.format("%0" + width + "d", index);
        String result = pattern;
        // Order matters: replace {rand} first since it should be unique per row.
        if (result.contains("{rand}")) {
            result = result.replace("{rand}", RandomNameGenerator.getInstance().generate("BULK_RENAME"));
        }
        result = result.replace("{n}", paddedN);
        result = result.replace("{i}", String.valueOf(index));
        result = result.replace("{az}", t.azOrRegion() == null ? "" : t.azOrRegion());
        result = result.replace("{old}", t.safeCurrentName());
        return result;
    }

    /** A single row of the dialog's live preview table. */
    public record PreviewRow(String resourceId, String oldName, String newName) {}
}
