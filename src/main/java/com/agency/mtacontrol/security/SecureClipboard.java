package com.agency.mtacontrol.security;

import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.util.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Secure clipboard utility that auto-clears sensitive data after a timeout.
 * Prevents credentials from lingering in the system clipboard indefinitely.
 */
public final class SecureClipboard {

    private static final Logger log = LoggerFactory.getLogger(SecureClipboard.class);
    private static final int DEFAULT_CLEAR_SECONDS = 30;

    private static Timeline clearTimer;

    private SecureClipboard() {}

    /**
     * Copy text to clipboard and auto-clear after the default timeout (30 seconds).
     */
    public static void copyWithAutoClear(String text) {
        copyWithAutoClear(text, DEFAULT_CLEAR_SECONDS);
    }

    /**
     * Copy text to clipboard and auto-clear after the specified number of seconds.
     *
     * @param text               The text to copy
     * @param clearAfterSeconds  Seconds before clipboard is cleared
     */
    public static void copyWithAutoClear(String text, int clearAfterSeconds) {
        Clipboard clipboard = Clipboard.getSystemClipboard();
        ClipboardContent content = new ClipboardContent();
        content.putString(text);
        clipboard.setContent(content);

        // Cancel any previous clear timer
        if (clearTimer != null) {
            clearTimer.stop();
        }

        // Schedule clipboard clear
        clearTimer = new Timeline(new KeyFrame(
                Duration.seconds(clearAfterSeconds),
                e -> {
                    try {
                        ClipboardContent empty = new ClipboardContent();
                        empty.putString("");
                        clipboard.setContent(empty);
                        log.debug("Clipboard auto-cleared after {}s", clearAfterSeconds);
                    } catch (Exception ex) {
                        log.debug("Could not clear clipboard: {}", ex.getMessage());
                    }
                }
        ));
        clearTimer.play();
    }
}
