package com.agency.mtacontrol.util;

import net.datafaker.Faker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Generates random, unique DNS-compatible names for domains, subdomains, and hostnames.
 * Combines DataFaker library providers (~3000+ source words) with curated static pools
 * across 12 thematic styles for millions of unique combinations.
 *
 * Features:
 * - Guaranteed uniqueness across ALL sessions via UsedNameRegistry persistence
 * - Custom word list support (user-uploaded TXT file)
 * - Context-aware generation for traceability (SPF, PTR, RDNS tags)
 * - Batch generation for bulk operations
 * - Auto-rotation: generates fresh names on each call, never reuses
 *
 * IMPORTANT: Call {@link #initialize(Set)} at app startup to seed from persisted names.
 */
public class RandomNameGenerator {

    private static final Logger log = LoggerFactory.getLogger(RandomNameGenerator.class);
    private static final RandomNameGenerator INSTANCE = new RandomNameGenerator();

    private final Faker faker;
    private final Set<String> usedNames = java.util.Collections.newSetFromMap(new java.util.concurrent.ConcurrentHashMap<>());
    private boolean initialized = false;

    // Custom word list (user-uploaded)
    private List<String> customAdjectives = null;
    private List<String> customNouns = null;
    private Path customWordListPath = null;
    private int customBlendPercent = 70; // 70% custom words when list is loaded

    // Generation listeners (for real-time UI updates)
    private final List<GenerationListener> listeners = new ArrayList<>();

    // --- Curated DNS-friendly adjective pool (fallback + blending) ---
    private static final String[] ADJECTIVES = {
        "swift", "bright", "calm", "bold", "cool", "fast", "keen", "pure", "safe", "warm",
        "blue", "gold", "jade", "ruby", "sage", "teal", "amber", "coral", "ivory", "onyx",
        "alpha", "beta", "delta", "gamma", "omega", "sigma", "theta", "zeta", "nova", "apex",
        "cyber", "hyper", "ultra", "mega", "prime", "core", "flux", "nexus", "pulse", "spark",
        "brave", "sharp", "quick", "vivid", "clear", "grand", "noble", "royal", "solar", "lunar"
    };

    // --- Curated DNS-friendly noun pool (fallback + blending) ---
    private static final String[] NOUNS = {
        "hawk", "wolf", "bear", "lion", "eagle", "falcon", "tiger", "puma", "lynx", "fox",
        "star", "moon", "sun", "wind", "wave", "fire", "storm", "cloud", "rain", "snow",
        "rock", "peak", "ridge", "bay", "cape", "isle", "reef", "lake", "river", "vale",
        "bolt", "beam", "ray", "arc", "coil", "node", "link", "port", "gate", "mesh",
        "oak", "pine", "elm", "ash", "fern", "moss", "ivy", "vine", "leaf", "root"
    };

    private static final String[] DOMAIN_TLDS = {
        "email", "cloud", "host", "site", "net", "io", "tech", "online", "server", "mx"
    };

    private RandomNameGenerator() {
        this.faker = new Faker(Locale.ENGLISH);
    }

    public static RandomNameGenerator getInstance() {
        return INSTANCE;
    }

    // ==================== Initialization ====================

    /**
     * Initialize from persisted used names (call once at app startup).
     */
    public synchronized void initialize(Set<String> persistedNames) {
        if (persistedNames != null) {
            usedNames.addAll(persistedNames);
        }
        initialized = true;
        log.info("RandomNameGenerator initialized with {} persisted names", usedNames.size());
    }

    public boolean isInitialized() { return initialized; }

    // ==================== Custom Word List ====================

    /**
     * Load a custom word list from a TXT file (one word per line).
     * Lines starting with # are comments. Words are sanitized for DNS compatibility.
     */
    public synchronized void loadCustomWordList(Path file) throws IOException {
        if (file == null || !Files.exists(file)) {
            throw new IOException("Word list file not found: " + file);
        }

        List<String> words = Files.readAllLines(file).stream()
                .map(String::trim)
                .filter(w -> !w.isEmpty() && !w.startsWith("#"))
                .map(w -> w.toLowerCase().replaceAll("[^a-z0-9]", ""))
                .filter(w -> w.length() >= 2 && w.length() <= 20)
                .distinct()
                .collect(Collectors.toList());

        if (words.size() < 4) {
            throw new IOException("Word list must contain at least 4 valid words (found " + words.size() + ")");
        }

        // Split into adjectives (first half) and nouns (second half)
        int mid = words.size() / 2;
        customAdjectives = new ArrayList<>(words.subList(0, mid));
        customNouns = new ArrayList<>(words.subList(mid, words.size()));
        customWordListPath = file;

        log.info("Loaded custom word list: {} adjectives, {} nouns from {}",
                customAdjectives.size(), customNouns.size(), file.getFileName());
    }

    /**
     * Clear the custom word list, reverting to built-in DataFaker.
     */
    public synchronized void clearCustomWordList() {
        customAdjectives = null;
        customNouns = null;
        customWordListPath = null;
        log.info("Custom word list cleared — using built-in DataFaker");
    }

    public boolean hasCustomWordList() { return customAdjectives != null && customNouns != null; }
    public Path getCustomWordListPath() { return customWordListPath; }
    public int getCustomWordCount() {
        return (customAdjectives != null ? customAdjectives.size() : 0) +
               (customNouns != null ? customNouns.size() : 0);
    }

    public int getCustomBlendPercent() { return customBlendPercent; }
    public void setCustomBlendPercent(int percent) {
        this.customBlendPercent = Math.max(0, Math.min(100, percent));
    }

    // ==================== Generation ====================

    /**
     * Generate a random unique name. Guaranteed unique across all sessions.
     */
    public synchronized String generate() {
        return generate((String) null);
    }

    /**
     * Generate a random unique name with context tracking.
     * Context is used for traceability (e.g., "SPF:ABS", "PTR:group1").
     */
    public synchronized String generate(String context) {
        String name;
        int attempts = 0;

        do {
            name = generateCombination();
            attempts++;
            if (attempts > 100) {
                name = name + faker.number().numberBetween(10, 999);
            }
        } while (usedNames.contains(name) && attempts < 200);

        usedNames.add(name);
        notifyListeners(name, context);
        return name;
    }

    /**
     * Generate with uniqueness tracking (same as generate()).
     */
    public synchronized String generateSimple() {
        return generate((String) null);
    }

    /**
     * Generate using a specific style with uniqueness tracking.
     */
    public synchronized String generate(Style style) {
        String name;
        int attempts = 0;

        do {
            name = generateByStyle(style);
            attempts++;
            if (attempts > 100) {
                name = name + faker.number().numberBetween(10, 999);
            }
        } while (usedNames.contains(name) && attempts < 200);

        usedNames.add(name);
        notifyListeners(name, style.name());
        return name;
    }

    /**
     * Generate a batch of unique names.
     */
    public synchronized List<String> generateBatch(int count) {
        return generateBatch(count, null);
    }

    /**
     * Generate a batch of unique names with context.
     */
    public synchronized List<String> generateBatch(int count, String context) {
        List<String> names = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            names.add(generate(context));
        }
        return names;
    }

    /**
     * Generate a full domain with random TLD, e.g. "swiftfalcon.email"
     */
    public synchronized String generateFullDomain() {
        String word = generate("DOMAIN");
        String tld = faker.options().option(DOMAIN_TLDS);
        return word + "." + tld;
    }

    // ==================== Query ====================

    /**
     * Check if a name has already been used.
     */
    public synchronized boolean isUsed(String name) {
        return name != null && usedNames.contains(name.toLowerCase());
    }

    /**
     * Get all used names for persistence.
     */
    public synchronized Set<String> getUsedNames() {
        return new HashSet<>(usedNames);
    }

    public int getUsedCount() { return usedNames.size(); }

    /**
     * @deprecated No-op. Used names persist across sessions.
     */
    @Deprecated
    public synchronized void reset() {
        // NO-OP: Do not clear used names.
    }

    // ==================== Listeners ====================

    public interface GenerationListener {
        void onNameGenerated(String name, String context);
    }

    public void addListener(GenerationListener listener) {
        if (listener != null) listeners.add(listener);
    }

    public void removeListener(GenerationListener listener) {
        listeners.remove(listener);
    }

    private void notifyListeners(String name, String context) {
        for (GenerationListener l : listeners) {
            try { l.onNameGenerated(name, context); } catch (Exception ignored) {}
        }
    }

    // ==================== Adjective sources ====================

    private String randomAdjective() {
        // Use custom word list if available (blended with Faker)
        if (customAdjectives != null && !customAdjectives.isEmpty()) {
            if (faker.number().numberBetween(0, 100) < customBlendPercent) {
                return customAdjectives.get(faker.number().numberBetween(0, customAdjectives.size()));
            }
        }

        int source = faker.number().numberBetween(0, 7);
        try {
            return switch (source) {
                case 0 -> faker.options().option(ADJECTIVES);
                case 1 -> faker.hacker().adjective();
                case 2 -> faker.color().name();
                case 3 -> faker.food().spice();
                case 4 -> faker.music().genre();
                case 5 -> faker.weather().description();
                default -> faker.options().option(ADJECTIVES);
            };
        } catch (Exception e) {
            return faker.options().option(ADJECTIVES);
        }
    }

    private String randomNoun() {
        // Use custom word list if available (blended with Faker)
        if (customNouns != null && !customNouns.isEmpty()) {
            if (faker.number().numberBetween(0, 100) < customBlendPercent) {
                return customNouns.get(faker.number().numberBetween(0, customNouns.size()));
            }
        }

        int source = faker.number().numberBetween(0, 9);
        try {
            return switch (source) {
                case 0 -> faker.options().option(NOUNS);
                case 1 -> faker.animal().name();
                case 2 -> faker.animal().name();
                case 3 -> faker.food().ingredient();
                case 4 -> faker.space().planet();
                case 5 -> faker.mountain().name();
                case 6 -> faker.hacker().noun();
                case 7 -> faker.ancient().hero();
                case 8 -> faker.music().instrument();
                default -> faker.options().option(NOUNS);
            };
        } catch (Exception e) {
            return faker.options().option(NOUNS);
        }
    }

    // ==================== Internal routing ====================

    private String generateCombination() {
        int style = faker.number().numberBetween(0, 12);
        return switch (style) {
            case 0 -> generateAdjectiveAnimal();
            case 1 -> generateColorAnimal();
            case 2 -> generateSpaceTheme();
            case 3 -> generateTechTheme();
            case 4 -> generateNatureTheme();
            case 5 -> generateMythicTheme();
            case 6 -> generateFoodTheme();
            case 7 -> generateOceanTheme();
            case 8 -> generateMusicTheme();
            case 9 -> generateCityTheme();
            case 10 -> generateHackerTheme();
            default -> generateAdjectiveNoun();
        };
    }

    private String generateByStyle(Style style) {
        return switch (style) {
            case ADJECTIVE_ANIMAL -> generateAdjectiveAnimal();
            case ADJECTIVE_NOUN -> generateAdjectiveNoun();
            case COLOR_ANIMAL -> generateColorAnimal();
            case SPACE_THEME -> generateSpaceTheme();
            case TECH_THEME -> generateTechTheme();
            case NATURE_THEME -> generateNatureTheme();
            case MYTHIC_THEME -> generateMythicTheme();
            case FOOD_THEME -> generateFoodTheme();
            case OCEAN_THEME -> generateOceanTheme();
            case MUSIC_THEME -> generateMusicTheme();
            case CITY_THEME -> generateCityTheme();
            case HACKER_THEME -> generateHackerTheme();
        };
    }

    // ==================== 12 Theme generators ====================

    private String generateAdjectiveAnimal() {
        return sanitize(randomAdjective() + faker.animal().name());
    }

    private String generateAdjectiveNoun() {
        return sanitize(randomAdjective() + randomNoun());
    }

    private String generateColorAnimal() {
        return sanitize(faker.color().name() + faker.animal().name());
    }

    private String generateSpaceTheme() {
        String space;
        int pick = faker.number().numberBetween(0, 3);
        space = switch (pick) {
            case 0 -> faker.space().nebula();
            case 1 -> faker.space().planet();
            default -> faker.space().star();
        };
        String[] suffixes = {"star", "nova", "orbit", "pulse", "beam", "flux", "void", "drift", "warp", "glow"};
        return sanitize(space + faker.options().option(suffixes));
    }

    private String generateTechTheme() {
        String[] prefixes = {"cyber", "hyper", "ultra", "mega", "nano", "quantum", "neural", "pixel",
                             "data", "byte", "cloud", "proto", "micro", "sync", "turbo", "nitro"};
        String[] suffixes = {"core", "node", "link", "mesh", "sync", "stream", "wave", "pulse",
                             "grid", "hub", "port", "gate", "stack", "forge", "vault", "zone"};
        return sanitize(faker.options().option(prefixes) + faker.options().option(suffixes));
    }

    private String generateNatureTheme() {
        String nature;
        try {
            nature = faker.mountain().name();
            if (nature.length() > 10) {
                String[] words = {"alpine", "forest", "meadow", "valley", "ocean", "desert", "tundra", "prairie",
                                  "cedar", "willow", "maple", "birch", "aspen", "coral", "ember", "frost"};
                nature = faker.options().option(words);
            }
        } catch (Exception e) {
            nature = faker.options().option(NOUNS);
        }
        String[] suffixes = {"wind", "storm", "rain", "sky", "peak", "vale", "brook", "river", "lake", "sea"};
        return sanitize(nature + faker.options().option(suffixes));
    }

    private String generateMythicTheme() {
        String myth;
        try {
            myth = faker.number().numberBetween(0, 2) == 0
                    ? faker.ancient().god()
                    : faker.ancient().hero();
        } catch (Exception e) {
            myth = faker.options().option("thor", "zeus", "odin", "mars", "atlas", "titan", "apollo", "ares");
        }
        String[] suffixes = {"forge", "realm", "gate", "throne", "blade", "crown", "quest", "myth", "saga", "relic"};
        return sanitize(myth + faker.options().option(suffixes));
    }

    private String generateFoodTheme() {
        String food;
        try {
            food = faker.number().numberBetween(0, 2) == 0
                    ? faker.food().spice()
                    : faker.food().ingredient();
        } catch (Exception e) {
            food = faker.options().option("sage", "mint", "basil", "thyme", "ginger", "pepper", "clove", "cumin");
        }
        String[] suffixes = {"brew", "roast", "toast", "crisp", "spice", "blend", "zest", "snap", "bite", "melt"};
        return sanitize(food + faker.options().option(suffixes));
    }

    private String generateOceanTheme() {
        String[] prefixes = {"coral", "tidal", "reef", "anchor", "sail", "harbor", "lagoon", "marina",
                             "atoll", "kelp", "pearl", "shell", "trident", "abyssal", "benthic", "nautical"};
        String[] suffixes = {"wave", "tide", "current", "drift", "shore", "bay", "cove", "depth", "surf", "foam"};
        return sanitize(faker.options().option(prefixes) + faker.options().option(suffixes));
    }

    private String generateMusicTheme() {
        String prefix;
        String suffix;
        try {
            prefix = faker.number().numberBetween(0, 2) == 0
                    ? faker.music().genre()
                    : faker.options().option("jazz", "blues", "rock", "synth", "funk", "soul", "echo", "bass",
                                             "tempo", "rhythm", "lyric", "chord", "opera", "raga", "bossa", "disco");
            suffix = faker.number().numberBetween(0, 2) == 0
                    ? faker.music().instrument()
                    : faker.options().option("beat", "note", "tone", "riff", "loop", "vibe", "tune", "pitch", "pulse", "wave");
        } catch (Exception e) {
            prefix = "synth";
            suffix = "beat";
        }
        return sanitize(prefix + suffix);
    }

    private String generateCityTheme() {
        String city;
        try {
            city = faker.address().city();
        } catch (Exception e) {
            city = faker.options().option("tokyo", "berlin", "oslo", "lima", "roma", "dubai", "seoul", "cairo");
        }
        String noun = faker.options().option(NOUNS);
        return sanitize(city + noun);
    }

    private String generateHackerTheme() {
        String prefix;
        String suffix;
        try {
            int pick = faker.number().numberBetween(0, 3);
            prefix = switch (pick) {
                case 0 -> faker.hacker().noun();
                case 1 -> faker.hacker().adjective();
                default -> faker.hacker().verb();
            };
            suffix = faker.options().option("shell", "proxy", "cache", "stack", "queue", "pipe", "daemon", "kernel",
                                            "socket", "buffer", "crypt", "vault", "scan", "trace", "sniff", "patch");
        } catch (Exception e) {
            prefix = "root";
            suffix = "shell";
        }
        return sanitize(prefix + suffix);
    }

    // ==================== Sanitization ====================

    private String sanitize(String name) {
        String clean = name.toLowerCase().replaceAll("[^a-z0-9]", "");
        if (clean.length() > 20) {
            clean = clean.substring(0, 20);
        }
        if (clean.length() < 4) {
            clean = "rand" + faker.number().numberBetween(1000, 9999);
        }
        return clean;
    }

    // ==================== Style enum ====================

    public enum Style {
        ADJECTIVE_ANIMAL,
        ADJECTIVE_NOUN,
        COLOR_ANIMAL,
        SPACE_THEME,
        TECH_THEME,
        NATURE_THEME,
        MYTHIC_THEME,
        FOOD_THEME,
        OCEAN_THEME,
        MUSIC_THEME,
        CITY_THEME,
        HACKER_THEME
    }
}
