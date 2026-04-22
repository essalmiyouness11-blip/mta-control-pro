package com.agency.mtacontrol;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

/**
 * Which build of the app is this — production-stable or v2 preview?
 *
 * <p>Decided at build time by the presence of {@code /channel.properties}
 * on the classpath:
 * <ul>
 *   <li>Missing → {@link Channel#STABLE} (main branch / production users)</li>
 *   <li>Present with {@code channel=preview} → {@link Channel#PREVIEW}
 *       (v2-multiuser branch / dev testers)</li>
 * </ul>
 *
 * <p>Consumers read {@link #current()} once and branch on the result. The
 * value is resolved lazily on first access and then cached for the JVM
 * lifetime — never changes at runtime.
 *
 * <p>Used to gate things like:
 * <ul>
 *   <li>S3 bucket-name validation (preview refuses buckets that look like
 *       production)</li>
 *   <li>S3 object metadata tagging (preview stamps objects
 *       {@code channel=preview}; reads verify a match)</li>
 *   <li>Admin UI badges / warnings</li>
 * </ul>
 */
public final class BuildChannel {

    private static final Logger log = LoggerFactory.getLogger(BuildChannel.class);
    private static final String RESOURCE_PATH = "/channel.properties";

    public enum Channel { STABLE, PREVIEW }

    private static volatile Channel cached;
    private static volatile boolean resolved;

    private BuildChannel() {}

    /** Which channel this build belongs to. Resolved once, cached forever. */
    public static Channel current() {
        if (!resolved) resolve();
        return cached;
    }

    /** Convenience — true if this build is the stable/production line. */
    public static boolean isStable() { return current() == Channel.STABLE; }

    /** Convenience — true if this build is the v2 preview line. */
    public static boolean isPreview() { return current() == Channel.PREVIEW; }

    private static synchronized void resolve() {
        if (resolved) return;
        Channel c = Channel.STABLE; // default when the file is absent
        try (InputStream in = BuildChannel.class.getResourceAsStream(RESOURCE_PATH)) {
            if (in != null) {
                Properties p = new Properties();
                p.load(in);
                String raw = p.getProperty("channel", "stable").trim().toLowerCase();
                if ("preview".equals(raw)) c = Channel.PREVIEW;
            }
        } catch (IOException e) {
            log.warn("Could not read {} — defaulting to STABLE channel: {}", RESOURCE_PATH, e.getMessage());
        }
        cached = c;
        resolved = true;
        log.info("Build channel: {}", c);
    }
}
