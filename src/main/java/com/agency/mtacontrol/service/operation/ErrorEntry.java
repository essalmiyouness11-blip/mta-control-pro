package com.agency.mtacontrol.service.operation;

import java.time.LocalTime;

/**
 * One entry in the execution error log. Keeps the raw throwable alongside a
 * formatted message so the UI can show a short summary and lazily render
 * the full stack trace when the user expands the row.
 */
public final class ErrorEntry {

    public final LocalTime time;
    public final String message;
    public final String context;   // optional — e.g., which target or step
    public final Throwable cause;  // optional — full stack for drill-down

    private ErrorEntry(String message, String context, Throwable cause) {
        this.time = LocalTime.now();
        this.message = message != null ? message : "";
        this.context = context;
        this.cause = cause;
    }

    public static ErrorEntry of(String message) {
        return new ErrorEntry(message, null, null);
    }

    public static ErrorEntry of(String message, String context) {
        return new ErrorEntry(message, context, null);
    }

    public static ErrorEntry from(Throwable t) {
        if (t == null) return new ErrorEntry("Unknown error", null, null);
        String msg = t.getClass().getSimpleName() + ": "
                + (t.getMessage() != null ? t.getMessage() : "");
        return new ErrorEntry(msg, null, t);
    }

    public static ErrorEntry from(Throwable t, String context) {
        if (t == null) return new ErrorEntry("Unknown error", context, null);
        String msg = t.getClass().getSimpleName() + ": "
                + (t.getMessage() != null ? t.getMessage() : "");
        return new ErrorEntry(msg, context, t);
    }

    /** Get the full stack trace as a string (for expandable display). */
    public String getStackTrace() {
        if (cause == null) return message;
        java.io.StringWriter sw = new java.io.StringWriter();
        cause.printStackTrace(new java.io.PrintWriter(sw));
        return sw.toString();
    }
}
