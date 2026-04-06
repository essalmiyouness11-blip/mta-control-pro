package com.agency.mtacontrol.util;

import javafx.scene.control.TextField;
import javafx.scene.control.TextArea;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Universal DNS shortcode processor for the entire application.
 *
 * Type shortcodes in ANY text field and they auto-resolve:
 *
 * <b>Random Names (unique, never repeat):</b>
 *   {random}       → unique random word (e.g., "swiftfalcon")
 *   {random:spf}   → unique random word tagged as SPF context
 *   {random:ptr}   → unique random word tagged as PTR context
 *   {random:rdns}  → unique random word tagged as RDNS context
 *   {adj}          → random adjective (e.g., "swift")
 *   {noun}         → random noun (e.g., "falcon")
 *
 * <b>Identifiers:</b>
 *   {uuid4}        → 4-char UUID segment (e.g., "a1b2")
 *   {uuid8}        → 8-char UUID segment (e.g., "a1b2c3d4")
 *   {date}         → current date as yyyyMMdd (e.g., "20260405")
 *   {ts}           → unix timestamp seconds (e.g., "1743868800")
 *
 * <b>Already supported in RDNS patterns (processed at execution time):</b>
 *   {ip_last}      → last octet of IP
 *   {index}        → sequential index
 *   {instance}     → instance name
 *
 * Usage:
 *   // Attach to any TextField for live shortcode processing
 *   DnsShortcodeProcessor.attach(myTextField);
 *   DnsShortcodeProcessor.attach(myTextField, "SPF");
 *
 *   // Process a string programmatically
 *   String result = DnsShortcodeProcessor.process("mail-{random}");
 *   String result = DnsShortcodeProcessor.process("{random:spf}.example.com");
 */
public final class DnsShortcodeProcessor {

    private static final Logger log = LoggerFactory.getLogger(DnsShortcodeProcessor.class);

    // Matches {shortcode} or {shortcode:param}
    private static final Pattern SHORTCODE_PATTERN = Pattern.compile("\\{([a-z_]+)(?::([a-z0-9_]+))?\\}");

    // Shortcodes that should NOT be processed here (handled at execution time by the renewal service)
    private static final java.util.Set<String> DEFERRED_SHORTCODES = java.util.Set.of(
            "ip_last", "index", "instance", "ip"
    );

    public static final String SHORTCODE_HINT =
            "Shortcodes: {random} {adj} {noun} {uuid4} {uuid8} {date}\n" +
            "With context: {random:spf} {random:ptr} {random:rdns}";

    // Context-specific hints
    private static final Map<String, String> CONTEXT_HINTS = Map.of(
            "SPF", "Tip: {random} or {random:spf} | Type } to auto-resolve",
            "PTR", "Tip: {random}-{ip_last} or {adj}-{noun} | {ip_last} {index} resolve at execution",
            "RDNS", "Tip: {random} or {adj}-{noun} | Type } to auto-resolve",
            "DOMAIN", "Tip: {random} for domain name | Type } to auto-resolve"
    );

    /**
     * Get a context-specific hint string for a given context.
     */
    public static String getContextHint(String context) {
        return CONTEXT_HINTS.getOrDefault(context != null ? context.toUpperCase() : "", SHORTCODE_HINT);
    }

    private DnsShortcodeProcessor() {}

    // ==================== String Processing ====================

    /**
     * Process all shortcodes in a string, replacing them with generated values.
     * Deferred shortcodes ({ip_last}, {index}, {instance}) are left intact.
     */
    public static String process(String input) {
        return process(input, null, null);
    }

    /**
     * Process shortcodes with a default context for {random} calls.
     */
    public static String process(String input, String defaultContext) {
        return process(input, defaultContext, null);
    }

    /**
     * Process shortcodes with context and optional runtime variables.
     * Variables can override specific shortcodes (e.g., {instance} → "ABS4").
     */
    public static String process(String input, String defaultContext, Map<String, String> variables) {
        if (input == null || !input.contains("{")) return input;

        RandomNameGenerator gen = RandomNameGenerator.getInstance();
        StringBuffer result = new StringBuffer();
        Matcher matcher = SHORTCODE_PATTERN.matcher(input);

        while (matcher.find()) {
            String code = matcher.group(1);     // e.g., "random", "adj", "uuid4"
            String param = matcher.group(2);    // e.g., "spf", "ptr" (or null)

            // Check runtime variables first
            if (variables != null && variables.containsKey(code)) {
                matcher.appendReplacement(result, Matcher.quoteReplacement(variables.get(code)));
                continue;
            }

            // Skip deferred shortcodes (handled at execution time)
            if (DEFERRED_SHORTCODES.contains(code)) {
                matcher.appendReplacement(result, Matcher.quoteReplacement(matcher.group()));
                continue;
            }

            String replacement = resolveShortcode(code, param, defaultContext, gen);
            matcher.appendReplacement(result, Matcher.quoteReplacement(replacement));
        }
        matcher.appendTail(result);

        return result.toString();
    }

    /**
     * Check if a string contains any processable shortcodes.
     */
    public static boolean hasShortcodes(String input) {
        if (input == null || !input.contains("{")) return false;
        Matcher matcher = SHORTCODE_PATTERN.matcher(input);
        while (matcher.find()) {
            if (!DEFERRED_SHORTCODES.contains(matcher.group(1))) {
                return true;
            }
        }
        return false;
    }

    // ==================== TextField Attachment ====================

    /**
     * Attach shortcode processing to a TextField.
     * Shortcodes are resolved when the user presses Enter or types the closing '}'.
     */
    public static void attach(TextField field) {
        attach(field, null);
    }

    /**
     * Attach shortcode processing with a default context tag.
     * Adds auto-resolve on typing }, Enter key processing, context-aware tooltip,
     * and uniqueness visual feedback.
     */
    public static void attach(TextField field, String defaultContext) {
        if (field == null) return;

        // Process on Enter key
        field.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ENTER) {
                String text = field.getText();
                if (hasShortcodes(text)) {
                    String resolved = process(text, defaultContext);
                    field.setText(resolved);
                    field.positionCaret(field.getText().length());
                    showResolvedFeedback(field, resolved);
                }
            }
        });

        // Auto-process when user types closing '}'
        field.textProperty().addListener((obs, oldVal, newVal) -> {
            if (newVal != null && newVal.endsWith("}") && hasShortcodes(newVal)) {
                javafx.application.Platform.runLater(() -> {
                    String processed = process(newVal, defaultContext);
                    if (!processed.equals(newVal)) {
                        field.setText(processed);
                        field.positionCaret(field.getText().length());
                        showResolvedFeedback(field, processed);
                    }
                });
            }

            // Update uniqueness border indicator
            if (newVal != null && !newVal.isBlank() && !hasShortcodes(newVal)) {
                javafx.application.Platform.runLater(() -> updateUniquenessIndicator(field, newVal));
            }
        });

        // Context-aware tooltip
        String hint = getContextHint(defaultContext);
        field.setTooltip(new Tooltip(hint));

        // Set prompt text if empty
        if (field.getPromptText() == null || field.getPromptText().isBlank()) {
            String prompt = switch (defaultContext != null ? defaultContext.toUpperCase() : "") {
                case "SPF" -> "{random} or custom-name";
                case "PTR" -> "{random}-{ip_last} or mail-{index}";
                case "RDNS" -> "{random} or custom-hostname";
                case "DOMAIN" -> "{random} or domain-name";
                default -> "{random} or enter manually";
            };
            field.setPromptText(prompt);
        }
    }

    /**
     * Show visual feedback after shortcode resolution.
     */
    private static void showResolvedFeedback(TextField field, String resolved) {
        // Brief green flash on the field
        String originalStyle = field.getStyle();
        field.setStyle(field.getStyle() + "; -fx-border-color: #22C55E; -fx-border-width: 2;");
        javafx.animation.PauseTransition pause = new javafx.animation.PauseTransition(javafx.util.Duration.millis(800));
        pause.setOnFinished(e -> field.setStyle(originalStyle));
        pause.play();
    }

    /**
     * Update the field border to indicate whether the current value is unique or already used.
     * Green = unique/new, Orange = already used in registry.
     */
    private static void updateUniquenessIndicator(TextField field, String value) {
        if (value == null || value.isBlank()) return;
        RandomNameGenerator gen = RandomNameGenerator.getInstance();
        if (gen.isUsed(value.toLowerCase())) {
            // Already used — orange hint border
            if (!field.getStyle().contains("-fx-border-color")) {
                field.setStyle(field.getStyle() + "; -fx-border-color: #F59E0B; -fx-border-width: 1;");
            }
        }
    }

    /**
     * Attach shortcode processing to a TextArea.
     */
    public static void attach(TextArea area, String defaultContext) {
        if (area == null) return;

        area.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ENTER && event.isControlDown()) {
                String text = area.getText();
                if (hasShortcodes(text)) {
                    area.setText(process(text, defaultContext));
                    area.positionCaret(area.getText().length());
                }
            }
        });
    }

    // ==================== Dice Button Helper ====================

    /**
     * Generate a fresh random name into a TextField with visual feedback + toast.
     * Use this as the standard action handler for all dice/random buttons.
     */
    public static void generateIntoField(TextField field, String context) {
        if (field == null) return;
        String name = RandomNameGenerator.getInstance().generate(context);
        field.setText(name);
        showResolvedFeedback(field, name);
    }

    /**
     * Create an inline help label showing available shortcodes for a context.
     * Add this below DNS fields for discoverability.
     */
    public static javafx.scene.control.Label createHintLabel(String context) {
        String hint = getContextHint(context);
        javafx.scene.control.Label label = new javafx.scene.control.Label(hint);
        label.setStyle("-fx-font-size: 10px; -fx-text-fill: #9CA3AF; -fx-font-style: italic;");
        label.setWrapText(true);
        return label;
    }

    // ==================== Shortcode Resolution ====================

    private static String resolveShortcode(String code, String param, String defaultContext, RandomNameGenerator gen) {
        return switch (code) {
            case "random" -> {
                String ctx = param != null ? param.toUpperCase() :
                        (defaultContext != null ? defaultContext : "auto");
                yield gen.generate(ctx);
            }
            case "adj" -> sanitizeDns(gen.generate("ADJ"));
            case "noun" -> sanitizeDns(gen.generate("NOUN"));
            case "uuid4" -> UUID.randomUUID().toString().replace("-", "").substring(0, 4);
            case "uuid8" -> UUID.randomUUID().toString().replace("-", "").substring(0, 8);
            case "date" -> LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"));
            case "ts" -> String.valueOf(System.currentTimeMillis() / 1000);
            case "word" -> sanitizeDns(gen.generate("WORD"));
            default -> "{" + code + (param != null ? ":" + param : "") + "}"; // Unknown → leave as-is
        };
    }

    private static String sanitizeDns(String name) {
        if (name == null) return "rand";
        return name.toLowerCase().replaceAll("[^a-z0-9]", "");
    }
}
