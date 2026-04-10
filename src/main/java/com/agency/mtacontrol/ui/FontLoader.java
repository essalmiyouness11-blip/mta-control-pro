package com.agency.mtacontrol.ui;

import javafx.scene.text.Font;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Loads bundled font resources at startup so the application has a consistent
 * typography across Windows, macOS, and Linux.
 *
 * Drop font files into src/main/resources/fonts/ and they will be auto-loaded
 * on startup. Currently configured to look for:
 *
 *   /fonts/Inter-Regular.ttf
 *   /fonts/Inter-Medium.ttf
 *   /fonts/Inter-SemiBold.ttf
 *   /fonts/Inter-Bold.ttf
 *   /fonts/JetBrainsMono-Regular.ttf
 *   /fonts/JetBrainsMono-Bold.ttf
 *
 * If a font file is missing the loader logs a debug message and falls back to
 * system fonts via the existing CSS font-family stack. This means the app
 * works even without bundled fonts — users can opt in by dropping the TTFs.
 *
 * To activate the loaded fonts in the UI, the CSS font-family stacks reference
 * "Inter" and "JetBrains Mono" by name. JavaFX's Font.loadFont registers them
 * globally so the CSS stack picks them up automatically.
 *
 * Sources:
 *   Inter — https://github.com/rsms/inter (SIL Open Font License)
 *   JetBrains Mono — https://www.jetbrains.com/lp/mono/ (SIL Open Font License)
 */
public class FontLoader {

    private static final Logger log = LoggerFactory.getLogger(FontLoader.class);

    private static final String[] BUNDLED_FONTS = {
        "/fonts/Inter-Regular.ttf",
        "/fonts/Inter-Medium.ttf",
        "/fonts/Inter-SemiBold.ttf",
        "/fonts/Inter-Bold.ttf",
        "/fonts/JetBrainsMono-Regular.ttf",
        "/fonts/JetBrainsMono-Bold.ttf",
    };

    private static boolean loaded = false;
    private static final List<String> loadedFontNames = new ArrayList<>();

    private FontLoader() {}

    /**
     * Load all bundled fonts from the classpath. Safe to call multiple times —
     * subsequent calls are no-ops.
     *
     * @return list of font family names that were successfully loaded
     */
    public static synchronized List<String> loadAll() {
        if (loaded) return new ArrayList<>(loadedFontNames);
        loaded = true;

        int loaded = 0;
        int missing = 0;
        for (String resource : BUNDLED_FONTS) {
            try (InputStream is = FontLoader.class.getResourceAsStream(resource)) {
                if (is == null) {
                    missing++;
                    log.debug("Bundled font not found (skipping): {}", resource);
                    continue;
                }
                Font font = Font.loadFont(is, 14);
                if (font != null) {
                    loadedFontNames.add(font.getFamily());
                    loaded++;
                    log.debug("Loaded bundled font: {} ({})", font.getName(), resource);
                } else {
                    log.warn("Font.loadFont returned null for {}", resource);
                }
            } catch (Exception e) {
                log.warn("Failed to load bundled font {}: {}", resource, e.getMessage());
            }
        }

        if (loaded > 0) {
            log.info("FontLoader: loaded {} bundled fonts ({} missing — using system fallback)",
                loaded, missing);
        } else {
            log.info("FontLoader: no bundled fonts found in /fonts/ — using system fallback");
        }

        return new ArrayList<>(loadedFontNames);
    }

    /**
     * Check if any bundled fonts have been successfully loaded.
     */
    public static boolean hasBundledFonts() {
        return !loadedFontNames.isEmpty();
    }

    /**
     * Get the list of font family names that have been loaded.
     */
    public static List<String> getLoadedFontNames() {
        return new ArrayList<>(loadedFontNames);
    }
}
