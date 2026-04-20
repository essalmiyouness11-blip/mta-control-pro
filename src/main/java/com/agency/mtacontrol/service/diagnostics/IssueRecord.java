package com.agency.mtacontrol.service.diagnostics;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.time.Instant;
import java.util.UUID;

/**
 * Single captured issue — a warning, error, or uncaught exception observed
 * while the app is running. Immutable; written to {@link IssueTracker}'s
 * ring buffer and optionally persisted to the issues JSONL file.
 *
 * <p>Sources: SLF4J/Logback events at WARN+ERROR level, uncaught exceptions
 * from background threads, JavaFX Application Thread errors, and explicit
 * {@code IssueTracker.report(...)} calls from operations.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class IssueRecord {

    public enum Severity {
        WARNING, ERROR, FATAL
    }

    private String id = UUID.randomUUID().toString();
    private Instant timestamp = Instant.now();
    private Severity severity = Severity.ERROR;

    /** Logger name or component (e.g. "VaultService", "OperationRunner"). */
    private String source = "";

    /** Short message — first line shown in the table. */
    private String message = "";

    /** Optional structured context (operation id, target id, etc.). */
    private String context = "";

    /** Full stack trace if there's an exception; null otherwise. */
    private String stackTrace;

    /** Exception class name (e.g. "java.io.IOException"). */
    private String exceptionType;

    /** User who was logged in when this happened. May be null. */
    private String username;

    /** Thread where this happened. */
    private String threadName;

    /** Whether the user has dismissed this from the viewer. */
    private boolean acknowledged = false;

    public IssueRecord() {}

    /** Convenience constructor — the common case. */
    public IssueRecord(Severity severity, String source, String message, Throwable t) {
        this.severity = severity;
        this.source = source != null ? source : "";
        this.message = message != null ? message : "";
        if (t != null) {
            this.exceptionType = t.getClass().getName();
            StringWriter sw = new StringWriter();
            t.printStackTrace(new PrintWriter(sw));
            this.stackTrace = sw.toString();
            if (this.message.isBlank()) this.message = t.getMessage() != null ? t.getMessage() : t.toString();
        }
        this.threadName = Thread.currentThread().getName();
        try {
            this.username = com.agency.mtacontrol.security.UserSession.getInstance().getUsername();
        } catch (Throwable ignored) {}
    }

    // ── getters / setters ──

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public Instant getTimestamp() { return timestamp; }
    public void setTimestamp(Instant timestamp) { this.timestamp = timestamp; }

    public Severity getSeverity() { return severity; }
    public void setSeverity(Severity severity) { this.severity = severity; }

    public String getSource() { return source; }
    public void setSource(String source) { this.source = source; }

    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message; }

    public String getContext() { return context; }
    public void setContext(String context) { this.context = context; }

    public String getStackTrace() { return stackTrace; }
    public void setStackTrace(String stackTrace) { this.stackTrace = stackTrace; }

    public String getExceptionType() { return exceptionType; }
    public void setExceptionType(String exceptionType) { this.exceptionType = exceptionType; }

    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }

    public String getThreadName() { return threadName; }
    public void setThreadName(String threadName) { this.threadName = threadName; }

    public boolean isAcknowledged() { return acknowledged; }
    public void setAcknowledged(boolean acknowledged) { this.acknowledged = acknowledged; }

    /** Short single-line summary suitable for tooltips and copy-to-clipboard. */
    public String summarize() {
        StringBuilder sb = new StringBuilder()
                .append('[').append(severity).append("] ")
                .append(source).append(" — ")
                .append(message);
        if (exceptionType != null) sb.append(" (").append(exceptionType).append(')');
        return sb.toString();
    }
}
