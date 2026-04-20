package com.agency.mtacontrol.service.diagnostics;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.classic.spi.ThrowableProxy;
import ch.qos.logback.core.AppenderBase;

/**
 * Logback appender that pipes WARN+ERROR log events into {@link IssueTracker}.
 * Wired in {@code logback.xml} alongside the existing CONSOLE/FILE appenders.
 */
public class IssueTrackerAppender extends AppenderBase<ILoggingEvent> {

    @Override
    protected void append(ILoggingEvent event) {
        Level level = event.getLevel();
        if (!level.isGreaterOrEqual(Level.WARN)) return;

        IssueRecord.Severity severity = level == Level.ERROR
                ? IssueRecord.Severity.ERROR
                : IssueRecord.Severity.WARNING;

        Throwable t = null;
        IThrowableProxy proxy = event.getThrowableProxy();
        if (proxy instanceof ThrowableProxy tp) {
            t = tp.getThrowable();
        }

        IssueRecord record = new IssueRecord(severity,
                shortLoggerName(event.getLoggerName()),
                event.getFormattedMessage(),
                t);
        record.setThreadName(event.getThreadName());
        IssueTracker.get().report(record);
    }

    /** Trim "com.agency.mtacontrol.service.cloud.SecondaryIPRenewalService" → "SecondaryIPRenewalService". */
    private static String shortLoggerName(String fqcn) {
        if (fqcn == null) return "";
        int dot = fqcn.lastIndexOf('.');
        return dot < 0 ? fqcn : fqcn.substring(dot + 1);
    }
}
