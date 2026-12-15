package com.monetera.mnera.api.commerce;

import com.monetera.mnera.api.RegistrationBatch;
import com.monetera.mnera.village.BiomePalette;
import com.monetera.mnera.village.BiomeStyle;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Open, thread-safe registry of village architectural biome styles and block palettes generalizing
 * {@link BiomeStyle} so biome mods (e.g. Biomes O' Plenty, Twilight Forest, Aether) can register
 * bespoke architectural palettes and biome ID/keyword matchers.
 */
public final class BiomeStyleRegistry {

    private static final BiomeStyleRegistry GLOBAL = createDefault();

    /** @return shared global {@link BiomeStyleRegistry} instance */
    public static BiomeStyleRegistry global() {
        return GLOBAL;
    }

    /**
     * Extensible architectural biome style descriptor.
     *
     * @param id normalized lowercase style ID (e.g. {@code "mnera:plains"}, {@code "bop:cherry"})
     * @param palette full block palette for village buildings and roads
     * @param exactBiomeIds exact biome registry IDs matching this style
     * @param pathKeywords lowercase biome path substrings matching this style
     * @param legacyFallback closest built-in {@link BiomeStyle} fallback (never null)
     */
    public record BiomeStyleSpec(
            String id,
            BiomePalette palette,
            Set<String> exactBiomeIds,
            Set<String> pathKeywords,
            BiomeStyle legacyFallback) {

        public BiomeStyleSpec {
            if (id == null || id.isBlank()) {
                throw new IllegalArgumentException("BiomeStyleSpec id must not be blank");
            }
            String lower = id.trim().toLowerCase(Locale.ROOT);
            id = lower.contains(":") ? lower : ("mnera:" + lower);
            Objects.requireNonNull(palette, "palette must not be null");
            exactBiomeIds = freezeLower(exactBiomeIds);
            pathKeywords = freezeLower(pathKeywords);
            legacyFallback = legacyFallback == null ? BiomeStyle.PLAINS : legacyFallback;
        }

        private static Set<String> freezeLower(Set<String> src) {
            if (src == null || src.isEmpty()) {
                return Collections.emptySet();
            }
            Set<String> copy = new LinkedHashSet<>();
            for (String s : src) {
                if (s != null && !s.isBlank()) {
                    copy.add(s.trim().toLowerCase(Locale.ROOT));
                }
            }
            return Collections.unmodifiableSet(copy);
        }

        /** Checks whether this spec matches a biome registry ID or path. */
        public boolean matchesBiome(String biomeId) {
            if (biomeId == null || biomeId.isBlank()) {
                return false;
            }
            String norm = biomeId.trim().toLowerCase(Locale.ROOT);
            if (exactBiomeIds.contains(norm)) {
                return true;
            }
            int colon = norm.indexOf(':');
            String path = colon >= 0 ? norm.substring(colon + 1) : norm;
            for (String kw : pathKeywords) {
                if (path.contains(kw)) {
                    return true;
                }
            }
            return false;
        }
    }

    private final Map<String, BiomeStyleSpec> builtIn = new LinkedHashMap<>();
    private final Map<String, BiomeStyleSpec> custom = new LinkedHashMap<>();

    /** Creates an empty biome style registry. */
    public BiomeStyleRegistry() {
    }

    /** @return registry pre-populated with all 7 built-in {@link BiomeStyle}s */
    public static BiomeStyleRegistry createDefault() {
        BiomeStyleRegistry reg = new BiomeStyleRegistry();
        reg.registerBuiltInDefaults();
        return reg;
    }

    /** Populates all 7 built-in {@link BiomeStyle} entries and palettes. */
    public synchronized void registerBuiltInDefaults() {
        putBuiltIn(new BiomeStyleSpec(
                "mnera:snowy", BiomeStyle.SNOWY.palette(),
                Set.of("minecraft:grove", "minecraft:jagged_peaks"),
                Set.of("snow", "ice", "frozen", "glacier", "tundra"),
                BiomeStyle.SNOWY));
        putBuiltIn(new BiomeStyleSpec(
                "mnera:desert", BiomeStyle.DESERT.palette(),
                Set.of(), Set.of("desert", "badlands", "mesa", "dune"),
                BiomeStyle.DESERT));
        putBuiltIn(new BiomeStyleSpec(
                "mnera:savanna", BiomeStyle.SAVANNA.palette(),
                Set.of(), Set.of("savanna"),
                BiomeStyle.SAVANNA));
        putBuiltIn(new BiomeStyleSpec(
                "mnera:jungle", BiomeStyle.JUNGLE.palette(),
                Set.of(), Set.of("jungle", "bamboo", "rainforest"),
                BiomeStyle.JUNGLE));
        putBuiltIn(new BiomeStyleSpec(
                "mnera:swamp", BiomeStyle.SWAMP.palette(),
                Set.of(), Set.of("swamp", "mangrove", "marsh", "bog", "bayou"),
                BiomeStyle.SWAMP));
        putBuiltIn(new BiomeStyleSpec(
                "mnera:taiga", BiomeStyle.TAIGA.palette(),
                Set.of(), Set.of("taiga", "spruce", "pine", "boreal", "redwood", "windswept"),
                BiomeStyle.TAIGA));
        putBuiltIn(new BiomeStyleSpec(
                "mnera:plains", BiomeStyle.PLAINS.palette(),
                Set.of(), Set.of("plains", "meadow", "forest"),
                BiomeStyle.PLAINS));
    }

    private void putBuiltIn(BiomeStyleSpec spec) {
        builtIn.put(spec.id(), spec);
    }

    /** Registers or replaces a custom biome style spec (evaluated ahead of built-in styles). */
    public synchronized void register(BiomeStyleSpec spec) {
        Objects.requireNonNull(spec, "spec must not be null");
        custom().put(spec.id(), spec);
    }

    /** Unregisters a custom biome style by ID. */
    public synchronized boolean unregister(String id) {
        if (id == null || id.isBlank()) {
            return false;
        }
        String norm = id.trim().toLowerCase(Locale.ROOT);
        norm = norm.contains(":") ? norm : ("mnera:" + norm);
        return custom().remove(norm) != null;
    }

    /** Looks up a style by exact ID. */
    public synchronized Optional<BiomeStyleSpec> getById(String id) {
        if (id == null || id.isBlank()) {
            return Optional.empty();
        }
        String norm = id.trim().toLowerCase(Locale.ROOT);
        norm = norm.contains(":") ? norm : ("mnera:" + norm);
        BiomeStyleSpec found = custom().get(norm);
        return found != null ? Optional.of(found) : Optional.ofNullable(builtIn.get(norm));
    }

    /**
     * Resolves a Minecraft biome registry ID to the best matching {@link BiomeStyleSpec},
     * checking custom addon styles first (exact IDs then keywords) before falling back to the 7
     * built-in architectural styles and ultimately {@code mnera:plains}.
     *
     * @param biomeId biome registry ID (nullable)
     * @return matched {@link BiomeStyleSpec} (never null)
     */
    public synchronized BiomeStyleSpec resolve(String biomeId) {
        if (biomeId != null && !biomeId.isBlank()) {
            String norm = biomeId.trim().toLowerCase(Locale.ROOT);
            for (BiomeStyleSpec spec : custom().values()) {
                if (spec.exactBiomeIds().contains(norm)) {
                    return spec;
                }
            }
            for (BiomeStyleSpec spec : custom().values()) {
                if (spec.matchesBiome(norm)) {
                    return spec;
                }
            }
            String path = norm.substring(norm.indexOf(':') + 1);
            if (path.equals("grove") || path.equals("jagged_peaks")) return builtIn.get("mnera:snowy");
            for (BiomeStyleSpec spec : builtIn.values()) {
                if (spec.matchesBiome(norm)) {
                    return spec;
                }
            }
        }
        return builtIn.getOrDefault("mnera:plains",
                new BiomeStyleSpec("mnera:plains", BiomeStyle.PLAINS.palette(), Set.of(), Set.of(), BiomeStyle.PLAINS));
    }

    /** @return unmodifiable list of all registered biome styles */
    public synchronized List<BiomeStyleSpec> allStyles() {
        Map<String, BiomeStyleSpec> merged = new LinkedHashMap<>(builtIn);
        merged.putAll(custom());
        return Collections.unmodifiableList(new ArrayList<>(merged.values()));
    }

    /** Clears custom biome styles (for test isolation). */
    public synchronized void resetToBuiltIn() {
        custom().clear();
    }

    private Map<String, BiomeStyleSpec> custom() {
        return this == GLOBAL ? RegistrationBatch.view(this, custom) : custom;
    }
}
