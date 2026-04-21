package com.agency.mtacontrol.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

// ThreadPoolManager is in the same package, no import needed.

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.SourceDataLine;

/**
 * Plays short synthetic notification beeps for success/info/warning/error events.
 *
 * Uses {@link javax.sound.sampled} tone generation so there are no bundled audio
 * assets to ship. Each variant is a short two-note chord that plays in under
 * 400ms so it doesn't interfere with the UI.
 *
 * Sounds are played on a daemon thread and honor the user's enable/disable
 * preference (persisted via {@link UserPreferencesService}).
 */
public final class NotificationSoundService {

    private static final Logger log = LoggerFactory.getLogger(NotificationSoundService.class);
    private static final int SAMPLE_RATE = 44_100;
    private static final float VOLUME = 0.22f; // keep subtle

    private NotificationSoundService() {}

    public enum Variant {
        /** Soft two-note rising chime. */
        SUCCESS,
        /** Single neutral tap. */
        INFO,
        /** Descending two-note warning chime. */
        WARNING,
        /** Urgent triple chirp. */
        ERROR
    }

    public static void play(Variant variant) {
        UserPreferencesService prefs = UserPreferencesService.getInstance();
        if (prefs == null || !prefs.isNotificationSoundsEnabled()) return;

        // Use shared I/O pool — avoids spawning a fresh OS thread for every
        // notification chirp. Sound generation is short (~100-300 ms) and fits
        // cleanly in the existing pool's queue.
        ThreadPoolManager.get().ioPool().execute(() -> playBlocking(variant));
    }

    private static void playBlocking(Variant variant) {
        try {
            switch (variant) {
                case SUCCESS -> {
                    tone(660, 80);
                    tone(990, 120);
                }
                case INFO -> {
                    tone(750, 90);
                }
                case WARNING -> {
                    tone(880, 100);
                    tone(660, 130);
                }
                case ERROR -> {
                    tone(520, 70);
                    tone(520, 70);
                    tone(390, 120);
                }
            }
        } catch (Exception e) {
            // Sound is best-effort — never surface an error
            log.debug("Notification sound failed: {}", e.getMessage());
        }
    }

    /**
     * Synthesize and play a sine-wave tone with short fade in/out to avoid clicks.
     */
    private static void tone(double frequencyHz, int durationMs) throws Exception {
        int samples = (int) (SAMPLE_RATE * (durationMs / 1000.0));
        byte[] buffer = new byte[samples * 2];
        int fadeSamples = Math.min(samples / 5, 256);

        for (int i = 0; i < samples; i++) {
            double t = (double) i / SAMPLE_RATE;
            double env = 1.0;
            if (i < fadeSamples) env = (double) i / fadeSamples;
            else if (i > samples - fadeSamples) env = (double) (samples - i) / fadeSamples;
            double sample = Math.sin(2 * Math.PI * frequencyHz * t) * VOLUME * env;
            short pcm = (short) (sample * Short.MAX_VALUE);
            buffer[i * 2] = (byte) (pcm & 0xff);
            buffer[i * 2 + 1] = (byte) ((pcm >> 8) & 0xff);
        }

        AudioFormat format = new AudioFormat(SAMPLE_RATE, 16, 1, true, false);
        DataLine.Info info = new DataLine.Info(SourceDataLine.class, format);
        try (SourceDataLine line = (SourceDataLine) AudioSystem.getLine(info)) {
            line.open(format);
            line.start();
            line.write(buffer, 0, buffer.length);
            line.drain();
            line.stop();
        }
    }
}
