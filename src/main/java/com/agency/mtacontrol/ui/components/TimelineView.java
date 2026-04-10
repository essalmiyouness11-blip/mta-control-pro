package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import org.kordamp.ikonli.Ikon;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

/**
 * Vertical activity timeline component — displays a chronological feed of events
 * with colored dots, connecting line, and per-event metadata.
 *
 * Use cases:
 * - DNS change history
 * - Operation audit feed
 * - Server lifecycle events
 * - Recent activity sidebar
 *
 * Each entry has:
 * - Status type (success/info/warning/error/neutral) → dot color
 * - Optional icon (overrides default dot)
 * - Title (bold)
 * - Description (smaller, wrap)
 * - Timestamp (relative + absolute on hover)
 * - Connecting line to the next entry
 *
 * Usage:
 *   TimelineView timeline = new TimelineView();
 *   timeline.setEntries(List.of(
 *       new TimelineView.Entry("PTR record set", "1.2.3.4 → mail.example.com",
 *           LocalDateTime.now().minusMinutes(5), TimelineView.Type.SUCCESS),
 *       new TimelineView.Entry("DNS propagation", "Verified across 7 nameservers",
 *           LocalDateTime.now().minusHours(2), TimelineView.Type.INFO,
 *           FontAwesomeSolid.GLOBE)
 *   ));
 */
public class TimelineView extends VBox {

    public enum Type {
        SUCCESS(AppTheme.SUCCESS, FontAwesomeSolid.CHECK_CIRCLE),
        INFO(AppTheme.INFO, FontAwesomeSolid.INFO_CIRCLE),
        WARNING(AppTheme.WARNING, FontAwesomeSolid.EXCLAMATION_TRIANGLE),
        ERROR(AppTheme.DANGER, FontAwesomeSolid.TIMES_CIRCLE),
        NEUTRAL(AppTheme.NEUTRAL, FontAwesomeSolid.CIRCLE);

        public final String color;
        public final FontAwesomeSolid defaultIcon;

        Type(String color, FontAwesomeSolid icon) {
            this.color = color;
            this.defaultIcon = icon;
        }
    }

    public static class Entry {
        public final String title;
        public final String description;
        public final LocalDateTime timestamp;
        public final Type type;
        public final Ikon icon; // optional override

        public Entry(String title, String description, LocalDateTime timestamp, Type type) {
            this(title, description, timestamp, type, null);
        }

        public Entry(String title, String description, LocalDateTime timestamp, Type type, Ikon icon) {
            this.title = title;
            this.description = description;
            this.timestamp = timestamp != null ? timestamp : LocalDateTime.now();
            this.type = type != null ? type : Type.NEUTRAL;
            this.icon = icon;
        }
    }

    private final VBox entriesContainer;
    private final Label emptyLabel;
    private final List<Entry> entries = new ArrayList<>();

    public TimelineView() {
        setSpacing(0);
        setFillWidth(true);

        entriesContainer = new VBox(0);
        entriesContainer.setFillWidth(true);

        emptyLabel = new Label("No activity yet");
        emptyLabel.getStyleClass().add("label-caption");
        emptyLabel.setPadding(new Insets(40, 20, 40, 20));
        emptyLabel.setMaxWidth(Double.MAX_VALUE);
        emptyLabel.setAlignment(Pos.CENTER);

        ScrollPane scroll = new ScrollPane(entriesContainer);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.getStyleClass().add("scroll-transparent");
        VBox.setVgrow(scroll, Priority.ALWAYS);

        getChildren().add(scroll);
    }

    /**
     * Replace all entries with a new list. Entries are displayed top-to-bottom
     * (newest first if pre-sorted that way).
     */
    public void setEntries(List<Entry> newEntries) {
        entries.clear();
        if (newEntries != null) entries.addAll(newEntries);
        rebuild();
    }

    /**
     * Add a single entry to the top of the timeline.
     */
    public void prepend(Entry entry) {
        entries.add(0, entry);
        rebuild();
    }

    /**
     * Add a single entry to the bottom of the timeline.
     */
    public void append(Entry entry) {
        entries.add(entry);
        rebuild();
    }

    public void clear() {
        entries.clear();
        rebuild();
    }

    private void rebuild() {
        entriesContainer.getChildren().clear();
        if (entries.isEmpty()) {
            entriesContainer.getChildren().add(emptyLabel);
            return;
        }

        for (int i = 0; i < entries.size(); i++) {
            entriesContainer.getChildren().add(buildEntryRow(entries.get(i), i == entries.size() - 1));
        }
    }

    private HBox buildEntryRow(Entry entry, boolean isLast) {
        HBox row = new HBox(12);
        row.setAlignment(Pos.TOP_LEFT);
        row.setPadding(new Insets(0, 16, 0, 16));

        // Left rail: dot + connecting line
        VBox rail = new VBox(0);
        rail.setAlignment(Pos.TOP_CENTER);
        rail.setMinWidth(24);
        rail.setMaxWidth(24);

        // Dot or icon node
        StackPane dotWrap = new StackPane();
        dotWrap.setMinSize(24, 24);
        dotWrap.setMaxSize(24, 24);

        if (entry.icon != null) {
            Circle bg = new Circle(11);
            bg.setFill(Color.web(entry.type.color));
            FontIcon fi = new FontIcon(entry.icon);
            fi.setIconSize(10);
            fi.setIconColor(Color.WHITE);
            dotWrap.getChildren().addAll(bg, fi);
        } else {
            Circle ring = new Circle(11);
            ring.setFill(Color.web(entry.type.color, 0.18));
            ring.setStroke(Color.web(entry.type.color));
            ring.setStrokeWidth(2);

            Circle dot = new Circle(4);
            dot.setFill(Color.web(entry.type.color));
            dotWrap.getChildren().addAll(ring, dot);
        }

        rail.getChildren().add(dotWrap);

        // Connecting line (if not last)
        if (!isLast) {
            Region line = new Region();
            line.setMinWidth(2);
            line.setMaxWidth(2);
            line.setMinHeight(40);
            VBox.setVgrow(line, Priority.ALWAYS);
            line.setStyle("-fx-background-color: " + AppTheme.border() + ";");
            rail.getChildren().add(line);
        }

        // Right side: content
        VBox content = new VBox(2);
        content.setPadding(new Insets(0, 0, isLast ? 0 : 16, 0));
        HBox.setHgrow(content, Priority.ALWAYS);

        HBox titleRow = new HBox(8);
        titleRow.setAlignment(Pos.CENTER_LEFT);

        Label title = new Label(entry.title);
        title.getStyleClass().add("label-form-field");

        Region titleSpacer = new Region();
        HBox.setHgrow(titleSpacer, Priority.ALWAYS);

        Label time = new Label(relativeTime(entry.timestamp));
        time.getStyleClass().add("label-helper");
        // Tooltip with absolute time
        javafx.scene.control.Tooltip.install(time, new javafx.scene.control.Tooltip(
            entry.timestamp.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))));

        titleRow.getChildren().addAll(title, titleSpacer, time);

        content.getChildren().add(titleRow);

        if (entry.description != null && !entry.description.isEmpty()) {
            Label desc = new Label(entry.description);
            desc.getStyleClass().add("label-caption");
            desc.setWrapText(true);
            content.getChildren().add(desc);
        }

        row.getChildren().addAll(rail, content);
        return row;
    }

    private static String relativeTime(LocalDateTime ts) {
        LocalDateTime now = LocalDateTime.now();
        long seconds = ChronoUnit.SECONDS.between(ts, now);
        if (seconds < 0) return "just now";
        if (seconds < 60) return "just now";
        long minutes = ChronoUnit.MINUTES.between(ts, now);
        if (minutes < 60) return minutes + "m ago";
        long hours = ChronoUnit.HOURS.between(ts, now);
        if (hours < 24) return hours + "h ago";
        long days = ChronoUnit.DAYS.between(ts, now);
        if (days < 7) return days + "d ago";
        return ts.format(DateTimeFormatter.ofPattern("MMM d"));
    }
}
