package com.monetera.mnera.village;

import com.monetera.mnera.api.commerce.BiomeStyleRegistry;
import com.monetera.mnera.api.commerce.WorkplaceArchetypeRegistry;
import java.util.Locale;

/** Stable village registry keys alongside old save files' enum names. */
public final class VillageIds {
    private VillageIds() {}

    /** Normalizes legacy enum names without discarding unknown addon namespaces. */
    public static String key(String id, Enum<?> fallback) {
        String name = id == null || id.isBlank() ? fallback.name() : id.trim();
        name = name.toLowerCase(Locale.ROOT);
        return name.contains(":") ? name : "mnera:" + name;
    }

    /** Returns the layout chosen by an archetype, retaining the original key separately. */
    public static WorkplaceArchetype archetype(String id, WorkplaceArchetype fallback) {
        return WorkplaceArchetypeRegistry.global().getById(id).map(s -> s.legacyFallback()).orElse(fallback);
    }

    /** Resolves a built-in or modded theme from the actual biome. */
    public static BiomeStyleRegistry.BiomeStyleSpec biome(String biomeId) {
        return BiomeStyleRegistry.global().resolve(biomeId);
    }

    /** Keeps old unqualified names for built-ins where UI or trade APIs use them. */
    public static String displayKey(String id) {
        return id.startsWith("mnera:") ? id.substring("mnera:".length()) : id;
    }

    /** Translation key for built-in and addon project types. */
    public static String projectLabel(String id) {
        return id.contains(":") ? "project." + id.replace(':', '.') : "project.mnera." + id;
    }
}
