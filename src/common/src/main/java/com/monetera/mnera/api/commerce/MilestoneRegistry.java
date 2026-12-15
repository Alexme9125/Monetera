package com.monetera.mnera.api.commerce;

import com.monetera.mnera.api.RegistrationBatch;
import com.monetera.mnera.core.IndustrialTier;
import com.monetera.mnera.core.JsonLite;
import com.monetera.mnera.core.MintIngredient;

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
import java.util.function.Predicate;

/**
 * Layered, thread-safe registry of {@link MilestoneSpec} progression tracks generalizing
 * {@link IndustrialTier} beyond the legacy {@code mheraLoaded} boolean switch.
 *
 * <p>Pre-populates both the Machinera progression track ({@code requiredModId = "mhera"}) and the
 * standalone Vanilla track ({@code excludedModId = "mhera"}), while allowing third-party tech,
 * magic, agriculture, or RPG mods to declare additional milestones via Java SPI or
 * {@code data/<ns>/mnera/milestones/*.json}.
 */
public final class MilestoneRegistry {

    private static final MilestoneRegistry GLOBAL = createDefault();

    /** @return shared global {@link MilestoneRegistry} instance */
    public static MilestoneRegistry global() {
        return GLOBAL;
    }

    private final Map<String, MilestoneSpec> builtIn = new LinkedHashMap<>();
    private final Map<String, MilestoneSpec> spiAndApi = new LinkedHashMap<>();
    private final Map<String, MilestoneSpec> datapack = new LinkedHashMap<>();
    private final Map<String, MilestoneSpec> config = new LinkedHashMap<>();
    private final Set<String> disabledIds = new LinkedHashSet<>();

    /** Creates an empty milestone registry. */
    public MilestoneRegistry() {
    }

    /** @return registry pre-populated with Monetera's built-in Machinera & Vanilla progression tracks */
    public static MilestoneRegistry createDefault() {
        MilestoneRegistry reg = new MilestoneRegistry();
        reg.registerBuiltInDefaults();
        return reg;
    }

    /** Populates built-in Machinera and Vanilla milestone tracks matching {@link IndustrialTier}. */
    public synchronized void registerBuiltInDefaults() {
        // Machinera track (active when mhera is loaded)
        putBuiltIn(new MilestoneSpec(
                "mnera:machinera_tier_0", 0,
                Set.of("minecraft:wooden_pickaxe", "minecraft:stone_pickaxe", "minecraft:iron_ingot"),
                Set.of(), "mhera", null));
        putBuiltIn(new MilestoneSpec(
                "mnera:machinera_tier_1", 1,
                Set.of(
                        "mhera:generator", "mhera:batbox", "mhera:macerator", "mhera:extractor",
                        "mhera:compressor", "mhera:electric_furnace", "mhera:copper_plate",
                        "mhera:tin_plate", "mhera:bronze_plate", "mhera:circuit",
                        "mhera:re_battery", "mhera:copper_cable", "mhera:machine"),
                Set.of("#plates/copper", "#plates/tin", "#plates/bronze", "#circuits/basic",
                        "#cables/copper", "#batteries"),
                "mhera", null));
        putBuiltIn(new MilestoneSpec(
                "mnera:machinera_tier_2", 2,
                Set.of(
                        "mhera:cesu", "mhera:metal_former", "mhera:ore_washing_plant",
                        "mhera:centrifuge", "mhera:blast_furnace", "mhera:steel_ingot",
                        "mhera:refined_iron_ingot", "mhera:advanced_machine", "mhera:advanced_circuit"),
                Set.of("#ingots/steel", "#circuits/advanced"),
                "mhera", null));
        putBuiltIn(new MilestoneSpec(
                "mnera:machinera_tier_3", 3,
                Set.of(
                        "mhera:mfe", "mhera:induction_furnace", "mhera:nuclear_reactor",
                        "mhera:alloy", "mhera:carbon_plate", "mhera:energy_crystal"),
                Set.of("#plates/advanced_alloy"),
                "mhera", null));
        putBuiltIn(new MilestoneSpec(
                "mnera:machinera_tier_4", 4,
                Set.of(
                        "mhera:mfsu", "mhera:mass_fabricator", "mhera:scanner", "mhera:advanced_scanner",
                        "mhera:uu_scanner", "mhera:replicator", "mhera:lapotron_crystal",
                        "mhera:uranium", "mhera:uranium_fuel_rod", "mhera:dual_uranium_fuel_rod",
                        "mhera:quad_uranium_fuel_rod", "mhera:mox_fuel_rod",
                        "mhera:dual_mox_fuel_rod", "mhera:quad_mox_fuel_rod"),
                Set.of("#ingots/uranium"),
                "mhera", null));
        putBuiltIn(new MilestoneSpec(
                "mnera:machinera_tier_5", 5,
                Set.of(
                        "mhera:uu_matter", "mhera:iridium_shard", "mhera:iridium_ore", "mhera:iridium",
                        "mhera:iridium_neutron_reflector", "mhera:iridium_drill", "mhera:quantum_helmet",
                        "mhera:quantum_chestplate", "mhera:quantum_leggings", "mhera:quantum_boots"),
                Set.of("#ingots/iridium"),
                "mhera", null));

        // Standalone Vanilla track (active when mhera is NOT loaded)
        putBuiltIn(new MilestoneSpec(
                "mnera:vanilla_tier_0", 0,
                Set.of("minecraft:wooden_pickaxe", "minecraft:stone_pickaxe", "minecraft:furnace"),
                Set.of(), null, "mhera"));
        putBuiltIn(new MilestoneSpec(
                "mnera:vanilla_tier_1", 1,
                Set.of("minecraft:iron_ingot", "minecraft:iron_pickaxe", "minecraft:iron_sword",
                        "minecraft:iron_chestplate", "minecraft:blast_furnace", "minecraft:smoker"),
                Set.of("#ingots/iron"), null, "mhera"));
        putBuiltIn(new MilestoneSpec(
                "mnera:vanilla_tier_2", 2,
                Set.of("minecraft:diamond", "minecraft:diamond_pickaxe", "minecraft:diamond_sword",
                        "minecraft:diamond_chestplate", "minecraft:enchanting_table",
                        "minecraft:brewing_stand", "minecraft:anvil"),
                Set.of("#gems/diamond"), null, "mhera"));
        putBuiltIn(new MilestoneSpec(
                "mnera:vanilla_tier_3", 3,
                Set.of("minecraft:blaze_rod", "minecraft:quartz", "minecraft:netherite_scrap",
                        "minecraft:ancient_debris", "minecraft:crying_obsidian", "minecraft:ghast_tear"),
                Set.of("#rods/blaze", "#gems/quartz"), null, "mhera"));
        putBuiltIn(new MilestoneSpec(
                "mnera:vanilla_tier_4", 4,
                Set.of("minecraft:netherite_ingot", "minecraft:netherite_pickaxe",
                        "minecraft:netherite_sword", "minecraft:netherite_chestplate",
                        "minecraft:beacon", "minecraft:end_crystal",
                        "minecraft:shulker_shell", "minecraft:chorus_fruit"),
                Set.of("#ingots/netherite"), null, "mhera"));
        putBuiltIn(new MilestoneSpec(
                "mnera:vanilla_tier_5", 5,
                Set.of("minecraft:dragon_egg", "minecraft:elytra", "minecraft:heavy_core",
                        "minecraft:mace", "minecraft:nether_star"),
                Set.of(), null, "mhera"));
    }

    private void putBuiltIn(MilestoneSpec spec) {
        builtIn.put(spec.milestoneId(), spec);
    }

    /** Registers a milestone in the SPI/API layer (survives datapack reload). */
    public synchronized void register(MilestoneSpec spec) {
        Objects.requireNonNull(spec, "spec must not be null");
        spiAndApi().put(spec.milestoneId(), spec);
    }

    /** Unregisters a milestone from the SPI/API layer. */
    public synchronized boolean unregister(String milestoneId) {
        if (milestoneId == null || milestoneId.isBlank()) {
            return false;
        }
        return spiAndApi().remove(milestoneId.trim().toLowerCase(Locale.ROOT)) != null;
    }

    /**
     * Merges milestone declarations from datapack or config JSON ({@code data/<ns>/mnera/milestones/*.json}).
     *
     * @param json JSON object or array
     * @param configLayer {@code true} for config precedence, {@code false} for datapack precedence
     * @return number of entries applied
     */
    public synchronized int mergeFromJson(String json, boolean configLayer) {
        Object parsed = JsonLite.parse(json);
        if (parsed instanceof List<?>) {
            return applyList(JsonLite.asArray(parsed), configLayer);
        }
        Map<String, Object> obj = JsonLite.asObject(parsed);
        if (obj == null) {
            throw new IllegalArgumentException("Milestones JSON must be an object or array");
        }
        if (JsonLite.getBoolean(obj, "replace", false)) {
            if (configLayer) {
                config.clear();
            } else {
                datapack.clear();
            }
        }
        if (obj.containsKey("milestones")) {
            List<Object> list = JsonLite.asArray(obj.get("milestones"));
            return list == null ? 0 : applyList(list, configLayer);
        }
        return applySingle(obj, configLayer) ? 1 : 0;
    }

    /** Convenience overload merging into the datapack layer. */
    public int mergeFromJson(String json) {
        return mergeFromJson(json, false);
    }

    /** Looks up an active milestone by ID. */
    public synchronized Optional<MilestoneSpec> getById(String milestoneId) {
        if (milestoneId == null || milestoneId.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(effectiveMap().get(milestoneId.trim().toLowerCase(Locale.ROOT)));
    }

    /** @return unmodifiable list of all active milestone specs */
    public synchronized List<MilestoneSpec> allMilestones() {
        return Collections.unmodifiableList(new ArrayList<>(effectiveMap().values()));
    }

    /**
     * Detects the highest {@link IndustrialTier} unlocked by {@code itemId} across all active
     * milestones matching {@code modLoaded} and {@code tagMatcher}.
     *
     * @param itemId item or block registry ID
     * @param modLoaded predicate checking loaded mod IDs
     * @param tagMatcher optional platform tag matcher
     * @return highest detected tier
     */
    public synchronized IndustrialTier detectTier(
            String itemId, Predicate<String> modLoaded, MintIngredient.TagMatcher tagMatcher) {
        if (itemId == null || itemId.isBlank()) {
            return IndustrialTier.TIER_0;
        }
        int best = 0;
        for (MilestoneSpec spec : effectiveMap().values()) {
            if (spec.tierLevel() <= best) {
                continue;
            }
            if (!spec.isActiveForMods(modLoaded)) {
                continue;
            }
            if (spec.matchesItem(itemId, tagMatcher)) {
                best = spec.tierLevel();
                if (best >= 5) {
                    break;
                }
            }
        }
        return IndustrialTier.fromLevel(best);
    }

    /**
     * Returns all milestone IDs unlocked by acquiring/placing {@code itemId}.
     *
     * @param itemId item or block registry ID
     * @param modLoaded predicate checking loaded mod IDs
     * @param tagMatcher optional platform tag matcher
     * @return unmodifiable set of matched milestone IDs
     */
    public synchronized Set<String> detectUnlockedMilestones(
            String itemId, Predicate<String> modLoaded, MintIngredient.TagMatcher tagMatcher) {
        if (itemId == null || itemId.isBlank()) {
            return Collections.emptySet();
        }
        Set<String> matched = new LinkedHashSet<>();
        for (MilestoneSpec spec : effectiveMap().values()) {
            if (spec.isActiveForMods(modLoaded) && spec.matchesItem(itemId, tagMatcher)) {
                matched.add(spec.milestoneId());
            }
        }
        return Collections.unmodifiableSet(matched);
    }

    /** Clears datapack and config layers while retaining built-in and SPI milestones. */
    public synchronized void clearReloadableLayers() {
        datapack.clear();
        config.clear();
        disabledIds.clear();
    }

    /** Resets all layers back to built-in defaults (for test isolation). */
    public synchronized void resetToBuiltIn() {
        builtIn.clear();
        spiAndApi().clear();
        datapack.clear();
        config.clear();
        disabledIds.clear();
        registerBuiltInDefaults();
    }

    private Map<String, MilestoneSpec> effectiveMap() {
        Map<String, MilestoneSpec> merged = new LinkedHashMap<>(builtIn);
        merged.putAll(spiAndApi());
        merged.putAll(datapack);
        merged.putAll(config);
        for (String disabled : disabledIds) {
            merged.remove(disabled);
        }
        return merged;
    }

    private int applyList(List<Object> list, boolean configLayer) {
        int count = 0;
        for (Object elem : list) {
            Map<String, Object> m = JsonLite.asObject(elem);
            if (m != null && applySingle(m, configLayer)) {
                count++;
            }
        }
        return count;
    }

    private boolean applySingle(Map<String, Object> map, boolean configLayer) {
        if (JsonLite.getBoolean(map, "disabled", false) || JsonLite.getBoolean(map, "remove", false)) {
            String id = JsonLite.getString(map, "id", JsonLite.getString(map, "milestoneId", null));
            if (id != null && !id.isBlank()) {
                disabledIds.add(id.trim().toLowerCase(Locale.ROOT));
                return true;
            }
            return false;
        }
        MilestoneSpec spec = MilestoneSpec.fromDataMap(map);
        disabledIds.remove(spec.milestoneId());
        if (configLayer) {
            config.put(spec.milestoneId(), spec);
        } else {
            datapack.put(spec.milestoneId(), spec);
        }
        return true;
    }

    private Map<String, MilestoneSpec> spiAndApi() {
        return this == GLOBAL ? RegistrationBatch.view(this, spiAndApi) : spiAndApi;
    }
}
