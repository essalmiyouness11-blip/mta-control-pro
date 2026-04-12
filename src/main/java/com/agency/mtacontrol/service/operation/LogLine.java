package com.agency.mtacontrol.service.operation;

import java.time.LocalTime;

/**
 * Immutable log entry flowing through {@link ExecutionState#log}. The
 * {@code ExecutionConsole} widget renders these with timestamp + level color.
 *
 * <p>Levels correspond 1:1 with {@code OperationManager.LogLevel} so existing
 * code that speaks the old enum continues to work.
 */
public final class LogLine {

    public enum Level {
        INFO("#4fc3f7"),
        SUCCESS("#4caf50"),
        WARN("#ff9800"),
        ERROR("#f44336"),
        PHASE("#ce93d8"),
        DEBUG("#9e9e9e");

        public final String color;
        Level(String color) { this.color = color; }
    }

    public final LocalTime time;
    public final Level level;
    public final String message;

    private LogLine(Level level, String message) {
        this.time = LocalTime.now();
        this.level = level;
        this.message = message != null ? message : "";
    }

    public static LogLine info(String msg) { return new LogLine(Level.INFO, msg); }
    public static LogLine success(String msg) { return new LogLine(Level.SUCCESS, msg); }
    public static LogLine warn(String msg) { return new LogLine(Level.WARN, msg); }
    public static LogLine error(String msg) { return new LogLine(Level.ERROR, msg); }
    public static LogLine phase(String msg) { return new LogLine(Level.PHASE, msg); }
    public static LogLine debug(String msg) { return new LogLine(Level.DEBUG, msg); }
}
