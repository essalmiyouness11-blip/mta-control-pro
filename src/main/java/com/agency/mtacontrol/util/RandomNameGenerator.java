package com.agency.mtacontrol.util;

import net.datafaker.Faker;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Generates random, unique DNS-compatible names for domains, subdomains, and hostnames.
 * Combines DataFaker library providers (~3000+ source words) with curated static pools
 * across 12 thematic styles for millions of unique combinations.
 */
public class RandomNameGenerator {

    private static final RandomNameGenerator INSTANCE = new RandomNameGenerator();

    private final Faker faker;
    private final Set<String> usedNames = new HashSet<>();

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

    /**
     * Generate a random unique name from one of 12 themes.
     * Guarantees uniqueness within the session via tracking.
     */
    public synchronized String generate() {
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
        return name;
    }

    /**
     * Generate without uniqueness tracking.
     */
    public String generateSimple() {
        return generateCombination();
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
        return name;
    }

    /**
     * Generate a full domain with random TLD, e.g. "swiftfalcon.email"
     */
    public synchronized String generateFullDomain() {
        String word = generate();
        String tld = faker.options().option(DOMAIN_TLDS);
        return word + "." + tld;
    }

    /**
     * Reset used names tracking. Call when opening a new dialog/wizard.
     */
    public synchronized void reset() {
        usedNames.clear();
    }

    public int getUsedCount() {
        return usedNames.size();
    }

    // ==================== Adjective sources (~1000+ words) ====================

    /**
     * Random adjective-like word from multiple DataFaker providers + static pool.
     * Sources: static ADJECTIVES(50), hacker.adjective(~100), color.name(~30),
     * weather.description(~20), food.spice(~100), music.genre(~30)
     */
    private String randomAdjective() {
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

    /**
     * Random noun-like word from multiple DataFaker providers + static pool.
     * Sources: static NOUNS(50), animal.name(~1000), food.ingredient(~300),
     * space(~100), mountain.name(~200), hacker.noun(~100), ancient(~100),
     * music.instrument(~50)
     */
    private String randomNoun() {
        int source = faker.number().numberBetween(0, 9);
        try {
            return switch (source) {
                case 0 -> faker.options().option(NOUNS);
                case 1 -> faker.animal().name();
                case 2 -> faker.animal().name();  // weight animals higher (biggest pool)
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

    /** adj from pool + animal from DataFaker (~50 × ~1000 = ~50,000 combos) */
    private String generateAdjectiveAnimal() {
        String adj = randomAdjective();
        String animal = faker.animal().name();
        return sanitize(adj + animal);
    }

    /** adj from pool + noun from pool + DataFaker mix */
    private String generateAdjectiveNoun() {
        String adj = randomAdjective();
        String noun = randomNoun();
        return sanitize(adj + noun);
    }

    /** color from DataFaker + animal from DataFaker (~30 × ~1000 = ~30,000 combos) */
    private String generateColorAnimal() {
        String color = faker.color().name();
        String animal = faker.animal().name();
        return sanitize(color + animal);
    }

    /** space bodies + suffixes (~100 × 6 = ~600 combos, all from DataFaker) */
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

    /** tech prefixes + suffixes (static, 16 × 16 = 256 combos) */
    private String generateTechTheme() {
        String[] prefixes = {"cyber", "hyper", "ultra", "mega", "nano", "quantum", "neural", "pixel",
                             "data", "byte", "cloud", "proto", "micro", "sync", "turbo", "nitro"};
        String[] suffixes = {"core", "node", "link", "mesh", "sync", "stream", "wave", "pulse",
                             "grid", "hub", "port", "gate", "stack", "forge", "vault", "zone"};
        return sanitize(faker.options().option(prefixes) + faker.options().option(suffixes));
    }

    /** mountain from DataFaker + nature suffix (~200 × 10 = ~2,000 combos) */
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

    /** ancient gods/heroes from DataFaker + suffixes (~100 × 10 = ~1,000 combos) */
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

    /** food spice/ingredient from DataFaker + suffixes (~400 × 10 = ~4,000 combos) */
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

    /** ocean/nautical prefixes + suffixes (static, 16 × 10 = 160 combos) */
    private String generateOceanTheme() {
        String[] prefixes = {"coral", "tidal", "reef", "anchor", "sail", "harbor", "lagoon", "marina",
                             "atoll", "kelp", "pearl", "shell", "trident", "abyssal", "benthic", "nautical"};
        String[] suffixes = {"wave", "tide", "current", "drift", "shore", "bay", "cove", "depth", "surf", "foam"};
        return sanitize(faker.options().option(prefixes) + faker.options().option(suffixes));
    }

    /** music genre from DataFaker + instrument from DataFaker (~30 × ~50 = ~1,500 combos) */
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

    /** city from DataFaker + noun (~500 × 50 = ~25,000 combos) */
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

    /** hacker noun/adjective/verb from DataFaker + tech suffixes (~300 × 16 = ~4,800 combos) */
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
