package com.agency.mtacontrol.service.diagnostics;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import javafx.application.Platform;
import javafx.beans.property.IntegerProperty;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

/**
 * Singleton in-app issue tracker. Collects WARN+ERROR log events, uncaught
 * exceptions, and explicit reports from operations into a bounded ring
 * buffer that the UI binds to.
 *
 * <p>Persistence: every issue is appended to {@code ~/.config/mta-control-center-preview/issues.jsonl}
 * (best-effort, fire-and-forget) so the user can see issues from a previous
 * session after a crash.
 *
 * <p>Thread-safe: the FX-bound observable list is mutated only on the
 * Application Thread (via {@link Platform#runLater}). The disk append runs
 * on a background daemon thread so logging callers never block.
 */
public final class IssueTracker {

    private static final IssueTracker INSTANCE = new IssueTracker();

    /** Hard cap on in-memory issues — oldest dropped. */
    private static final int MAX_BUFFER = 500;

    /** Hard cap on persisted lines — file rotated when reached. */
    private static final int MAX_PERSISTED = 5000;

    private final ObservableList<IssueRecord> issues = FXCollections.observableArrayList();
    private final IntegerProperty unreadCount = new SimpleIntegerProperty(0);
    private final IntegerProperty errorCount = new SimpleIntegerProperty(0);

    private final Path issuesFile;
    private final ObjectMapper json;
    private final java.util.concurrent.ExecutorService writer;

    /** Reentrancy guard: prevent feedback loops if writing the issue itself logs. */
    private final ThreadLocal<Boolean> reentrant = ThreadLocal.withInitial(() -> false);

    private IssueTracker() {
        // Match logback path convention: ~/.config/mta-control-center-preview
        Path baseDir = Paths.get(System.getProperty("user.home"), ".config", "mta-control-center-preview");
        try { Files.createDirectories(baseDir); } catch (Exception ignored) {}
        this.issuesFile = baseDir.resolve("issues.jsonl");

        this.json = new ObjectMapper();
        this.json.registerModule(new JavaTimeModule());
        this.json.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

        this.writer = java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "issue-tracker-writer");
            t.setDaemon(true);
            return t;
        });

        // Best-effort restore on startup: tail of previous session
        loadRecentFromDisk();
    }

    public static IssueTracker get() { return INSTANCE; }

    /** Observable list — bind UI to this. Mutated on FX thread only. */
    public ObservableList<IssueRecord> issues() { return issues; }

    /** Number of issues not yet acknowledged. UI badge binds here. */
    public IntegerProperty unreadCountProperty() { return unreadCount; }

    /** Number of ERROR/FATAL issues not acknowledged — used for red badge. */
    public IntegerProperty errorCountProperty() { return errorCount; }

    // ──────────────── Reporting API ────────────────

    /** Convenience: report an issue. Safe to call from any thread. */
    public void report(IssueRecord.Severity severity, String source, String message, Throwable t) {
        report(new IssueRecord(severity, source, message, t));
    }

    public void warn(String source, String message) {
        report(new IssueRecord(IssueRecord.Severity.WARNING, source, message, null));
    }

    public void error(String source, String message, Throwable t) {
        report(new IssueRecord(IssueRecord.Severity.ERROR, source, message, t));
    }

    public void fatal(String source, String message, Throwable t) {
        report(new IssueRecord(IssueRecord.Severity.FATAL, source, message, t));
    }

    /** Report an issue. Buffer + persist + update counts. Safe from any thread. */
    public void report(IssueRecord record) {
        if (record == null) return;
        // Avoid feedback loop: don't capture issues that arose from inside the tracker
        if (Boolean.TRUE.equals(reentrant.get())) return;

        // Always update FX state on the Application Thread
        if (Platform.isFxApplicationThread()) {
            applyToBuffer(record);
        } else {
            Platform.runLater(() -> applyToBuffer(record));
        }

        // Persist on background thread
        writer.execute(() -> appendToDisk(record));
    }

    private void applyToBuffer(IssueRecord r) {
        issues.add(0, r); // newest first
        while (issues.size() > MAX_BUFFER) {
            issues.remove(issues.size() - 1);
        }
        recomputeCounts();
    }

    private void recomputeCounts() {
        int unread = 0, errs = 0;
        for (IssueRecord r : issues) {
            if (!r.isAcknowledged()) {
                unread++;
                if (r.getSeverity() != IssueRecord.Severity.WARNING) errs++;
            }
        }
        unreadCount.set(unread);
        errorCount.set(errs);
    }

    // ──────────────── User actions ────────────────

    /** Mark all issues as acknowledged — clears the unread badge. */
    public void acknowledgeAll() {
        for (IssueRecord r : issues) r.setAcknowledged(true);
        recomputeCounts();
    }

    public void acknowledge(IssueRecord r) {
        if (r == null) return;
        r.setAcknowledged(true);
        recomputeCounts();
    }

    /** Clear all in-memory issues. Disk file is preserved. */
    public void clearAll() {
        issues.clear();
        recomputeCounts();
    }

    /** Delete the persisted issues file. */
    public void clearPersisted() {
        try { Files.deleteIfExists(issuesFile); } catch (Exception ignored) {}
    }

    public Path getIssuesFilePath() { return issuesFile; }

    // ──────────────── Disk I/O ────────────────

    private void appendToDisk(IssueRecord r) {
        reentrant.set(true);
        try {
            String line = json.writeValueAsString(r);
            Files.writeString(issuesFile, line + System.lineSeparator(),
                    StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.APPEND);
            // Lazy rotation when file grows too large
            if (Files.size(issuesFile) > 2_000_000) rotateIfNeeded();
        } catch (Exception e) {
            // Don't surface — we're already an error sink, so silently skip
        } finally {
            reentrant.set(false);
        }
    }

    private void rotateIfNeeded() {
        try {
            List<String> lines = Files.readAllLines(issuesFile, StandardCharsets.UTF_8);
            if (lines.size() > MAX_PERSISTED) {
                List<String> tail = lines.subList(lines.size() - MAX_PERSISTED, lines.size());
                Path tmp = issuesFile.resolveSibling(issuesFile.getFileName() + ".tmp");
                try (BufferedWriter bw = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
                    for (String l : tail) { bw.write(l); bw.newLine(); }
                }
                Files.move(tmp, issuesFile, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (Exception ignored) {}
    }

    /**
     * On startup, load the last ~100 entries from the persisted file.
     * Mutates the FX-bound ObservableList — must run on the FX thread, otherwise
     * change notifications don't fire and panels created later show empty.
     */
    private void loadRecentFromDisk() {
        if (!Files.exists(issuesFile)) return;
        // Read disk content on the calling thread (could be background)
        java.util.List<IssueRecord> restored = new java.util.ArrayList<>();
        try (BufferedReader br = Files.newBufferedReader(issuesFile, StandardCharsets.UTF_8)) {
            Deque<String> tail = new ArrayDeque<>(100);
            String line;
            while ((line = br.readLine()) != null) {
                if (tail.size() >= 100) tail.pollFirst();
                tail.addLast(line);
            }
            for (String l : tail) {
                try {
                    IssueRecord r = json.readValue(l, IssueRecord.class);
                    r.setAcknowledged(true); // historical entries don't pulse the badge
                    restored.add(r);
                } catch (Exception ignored) {}
            }
        } catch (Exception ignored) {}
        if (restored.isEmpty()) return;

        // Apply on FX thread so observers (FilteredList, Tables) get change events
        Runnable apply = () -> {
            for (int i = restored.size() - 1; i >= 0; i--) {
                issues.add(restored.get(i));
            }
            while (issues.size() > MAX_BUFFER) {
                issues.remove(issues.size() - 1);
            }
            recomputeCounts();
        };
        if (Platform.isFxApplicationThread()) {
            apply.run();
        } else {
            try { Platform.runLater(apply); }
            catch (IllegalStateException notReady) {
                // FX toolkit not initialized yet — defer
                new Thread(() -> {
                    try { Thread.sleep(500); Platform.runLater(apply); }
                    catch (Exception ignored) {}
                }, "issue-tracker-deferred-restore").start();
            }
        }
    }
}
