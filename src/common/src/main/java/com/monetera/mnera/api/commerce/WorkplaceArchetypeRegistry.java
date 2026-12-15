package com.monetera.mnera.api.commerce;

import com.monetera.mnera.api.RegistrationBatch;
import com.monetera.mnera.village.BiomePalette;
import com.monetera.mnera.village.BiomeStyle;
import com.monetera.mnera.village.WorkplaceArchetype;
import com.monetera.mnera.village.WorkplaceSize;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BiFunction;

/**
 * Open, thread-safe registry of aided villager workplace archetypes generalizing
 * {@link WorkplaceArchetype} so third-party profession mods can define bespoke decorative material
 * requirements and localization keys without modifying the built-in enum.
 */
public final class WorkplaceArchetypeRegistry {

    private static final WorkplaceArchetypeRegistry GLOBAL = createDefault();

    /** @return shared global {@link WorkplaceArchetypeRegistry} instance */
    public static WorkplaceArchetypeRegistry global() {
        return GLOBAL;
    }

    /**
     * Extensible workplace archetype descriptor.
     *
     * @param id normalized lowercase namespaced ID (e.g. {@code "mnera:farmer"}, {@code "create:machinist"})
     * @param langKey localization key for UI labels
     * @param legacyFallback fallback built-in {@link WorkplaceArchetype} for blueprint generation
     * @param extraMaterialsProvider optional callback returning extra themed materials for {@code (BiomeStyle, WorkplaceSize)}
     */
    public record ArchetypeSpec(
            String id,
            String langKey,
            WorkplaceArchetype legacyFallback,
            BiFunction<BiomeStyle, WorkplaceSize, Map<String, Integer>> extraMaterialsProvider) {

        public ArchetypeSpec {
            if (id == null || id.isBlank()) {
                throw new IllegalArgumentException("ArchetypeSpec id must not be blank");
            }
            String lower = id.trim().toLowerCase(Locale.ROOT);
            id = lower.contains(":") ? lower : ("mnera:" + lower);
            langKey = (langKey == null || langKey.isBlank())
                    ? "profession." + id.replace(':', '.')
                    : langKey.trim();
            legacyFallback = legacyFallback == null ? WorkplaceArchetype.GENERIC : legacyFallback;
        }

        /** Computes extra themed bill-of-quantities materials for this archetype. */
        public Map<String, Integer> extraMaterials(BiomeStyle style, WorkplaceSize size) {
            if (extraMaterialsProvider == null) {
                return Map.of();
            }
            Map<String, Integer> result = extraMaterialsProvider.apply(style, size);
            return result == null ? Map.of() : Collections.unmodifiableMap(result);
        }
    }

    private final Map<String, ArchetypeSpec> builtIn = new LinkedHashMap<>();
    private final Map<String, ArchetypeSpec> custom = new LinkedHashMap<>();

    /** Creates an empty archetype registry. */
    public WorkplaceArchetypeRegistry() {
    }

    /** @return registry pre-populated with all 14 built-in {@link WorkplaceArchetype}s */
    public static WorkplaceArchetypeRegistry createDefault() {
        WorkplaceArchetypeRegistry reg = new WorkplaceArchetypeRegistry();
        reg.registerBuiltInDefaults();
        return reg;
    }

    /** Populates all 14 built-in vanilla + generic workplace archetypes. */
    public synchronized void registerBuiltInDefaults() {
        for (WorkplaceArchetype arch : WorkplaceArchetype.values()) {
            String id = "mnera:" + arch.name().toLowerCase(Locale.ROOT);
            builtIn.put(id, new ArchetypeSpec(id, arch.langKey(), arch, (style, size) -> builtInExtraMaterials(arch, style, size)));
        }
    }

    private static Map<String, Integer> builtInExtraMaterials(
            WorkplaceArchetype arch, BiomeStyle style, WorkplaceSize size) {
        return builtInExtraMaterials(arch, style.palette(), size);
    }

    /** Selects custom material callbacks by key and uses the actual palette for built-in layouts. */
    public synchronized Map<String, Integer> extraMaterials(String id, BiomeStyle style,
            WorkplaceSize size, BiomePalette palette) {
        String key = normalizeId(id);
        ArchetypeSpec override = custom().get(key);
        if (override != null) return override.extraMaterials(style, size);
        ArchetypeSpec vanilla = builtIn.get(key);
        return vanilla == null ? Map.of() : builtInExtraMaterials(vanilla.legacyFallback(), palette, size);
    }

    private static Map<String, Integer> builtInExtraMaterials(
            WorkplaceArchetype arch, BiomePalette p, WorkplaceSize size) {
        boolean large = size == WorkplaceSize.LARGE;
        Map<String, Integer> mats = new LinkedHashMap<>();
        switch (arch) {
            case FARMER -> mats.put("minecraft:hay_block", large ? 6 : 3);
            case FISHERMAN -> mats.put(p.slab(), large ? 10 : 5);
            case SHEPHERD -> mats.put("minecraft:white_wool", large ? 12 : 6);
            case FLETCHER -> mats.put("minecraft:target", large ? 2 : 1);
            case BUTCHER -> mats.put("minecraft:bricks", large ? 16 : 8);
            case LEATHERWORKER -> mats.put(p.fence(), large ? 8 : 4);
            case MASON -> mats.put("minecraft:polished_andesite", large ? 16 : 8);
            case CARTOGRAPHER -> mats.put("minecraft:bookshelf", large ? 6 : 3);
            case TOOLSMITH, WEAPONSMITH, ARMORER -> {
                mats.put("minecraft:iron_bars", large ? 8 : 4);
                mats.put("minecraft:anvil", 1);
            }
            case CLERIC -> mats.put("minecraft:purple_stained_glass_pane", large ? 8 : 4);
            case LIBRARIAN -> mats.put("minecraft:bookshelf", large ? 14 : 6);
            case GENERIC -> mats.put("minecraft:chest", large ? 2 : 1);
        }
        return mats;
    }

    /** Registers or replaces a custom workplace archetype. */
    public synchronized void register(ArchetypeSpec spec) {
        Objects.requireNonNull(spec, "spec must not be null");
        custom().put(spec.id(), spec);
    }

    /** Unregisters a custom workplace archetype by ID. */
    public synchronized boolean unregister(String id) {
        if (id == null || id.isBlank()) {
            return false;
        }
        String norm = normalizeId(id);
        return custom().remove(norm) != null;
    }

    /** Looks up an archetype spec by ID or legacy enum name. */
    public synchronized Optional<ArchetypeSpec> getById(String id) {
        if (id == null || id.isBlank()) {
            return Optional.empty();
        }
        String norm = normalizeId(id);
        ArchetypeSpec found = custom().get(norm);
        return found != null ? Optional.of(found) : Optional.ofNullable(builtIn.get(norm));
    }

    /** @return unmodifiable list of all registered workplace archetypes */
    public synchronized List<ArchetypeSpec> allArchetypes() {
        Map<String, ArchetypeSpec> merged = new LinkedHashMap<>(builtIn);
        merged.putAll(custom());
        return Collections.unmodifiableList(new ArrayList<>(merged.values()));
    }

    /** Resets custom entries back to built-in defaults (for test isolation). */
    public synchronized void resetToBuiltIn() {
        custom().clear();
    }

    private static String normalizeId(String id) {
        String lower = id.trim().toLowerCase(Locale.ROOT);
        return lower.contains(":") ? lower : ("mnera:" + lower);
    }

    private Map<String, ArchetypeSpec> custom() {
        return this == GLOBAL ? RegistrationBatch.view(this, custom) : custom;
    }
}
