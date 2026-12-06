package com.monetera.mnera.core;

import com.monetera.mnera.api.commerce.MilestoneRegistry;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Player and company industrial progression tier ({@code TIER_0} through {@code TIER_5}).
 *
 * <p>Provides separate milestone item/block progression tables for IC2-enabled worlds
 * and pure Vanilla worlds, plus the tech-gating rule keeping village trade offerings
 * naturally one tier behind the player's current industrial peak (with endgame unlock
 * at {@code TIER_5} + Village Level 10).
 */
public enum IndustrialTier {
    TIER_0(0, "pre_industrial"),
    TIER_1(1, "lv_basic"),
    TIER_2(2, "mv_industrial"),
    TIER_3(3, "hv_advanced"),
    TIER_4(4, "ev_high_tech"),
    TIER_5(5, "endgame_iridium");

    private static final Map<IndustrialTier, Set<String>> IC2_MILESTONES;
    private static final Map<IndustrialTier, Set<String>> VANILLA_MILESTONES;
    private static final Map<String, IndustrialTier> IC2_LOOKUP;
    private static final Map<String, IndustrialTier> VANILLA_LOOKUP;
    private static final Map<String, IndustrialTier> IC2_TAG_MILESTONES;
    private static final Map<String, IndustrialTier> VANILLA_TAG_MILESTONES;

    static {
        Map<IndustrialTier, Set<String>> ic2 = new EnumMap<>(IndustrialTier.class);
        ic2.put(TIER_0, Set.of(
                "minecraft:wooden_pickaxe", "minecraft:stone_pickaxe", "minecraft:iron_ingot"
        ));
        ic2.put(TIER_1, Set.of(
                "mhera:generator", "mhera:batbox", "mhera:macerator", "mhera:extractor",
                "mhera:compressor", "mhera:electric_furnace", "mhera:copper_plate",
                "mhera:tin_plate", "mhera:bronze_plate", "mhera:circuit",
                "mhera:re_battery", "mhera:copper_cable", "mhera:machine"
        ));
        ic2.put(TIER_2, Set.of(
                "mhera:cesu", "mhera:metal_former", "mhera:ore_washing_plant",
                "mhera:centrifuge", "mhera:blast_furnace", "mhera:steel_ingot",
                "mhera:refined_iron_ingot", "mhera:advanced_machine", "mhera:advanced_circuit"
        ));
        ic2.put(TIER_3, Set.of(
                "mhera:mfe", "mhera:induction_furnace", "mhera:nuclear_reactor",
                "mhera:alloy", "mhera:carbon_plate", "mhera:energy_crystal"
        ));
        ic2.put(TIER_4, Set.of(
                "mhera:mfsu", "mhera:mass_fabricator", "mhera:scanner", "mhera:advanced_scanner",
                "mhera:uu_scanner", "mhera:replicator", "mhera:lapotron_crystal",
                "mhera:uranium", "mhera:uranium_fuel_rod", "mhera:dual_uranium_fuel_rod",
                "mhera:quad_uranium_fuel_rod", "mhera:mox_fuel_rod",
                "mhera:dual_mox_fuel_rod", "mhera:quad_mox_fuel_rod"
        ));
        ic2.put(TIER_5, Set.of(
                "mhera:uu_matter", "mhera:iridium_shard", "mhera:iridium_ore", "mhera:iridium",
                "mhera:iridium_neutron_reflector", "mhera:iridium_drill", "mhera:quantum_helmet",
                "mhera:quantum_chestplate", "mhera:quantum_leggings", "mhera:quantum_boots"
        ));
        IC2_MILESTONES = Collections.unmodifiableMap(ic2);

        Map<IndustrialTier, Set<String>> vanilla = new EnumMap<>(IndustrialTier.class);
        vanilla.put(TIER_0, Set.of(
                "minecraft:wooden_pickaxe", "minecraft:stone_pickaxe", "minecraft:furnace"
        ));
        vanilla.put(TIER_1, Set.of(
                "minecraft:iron_ingot", "minecraft:iron_pickaxe", "minecraft:iron_sword",
                "minecraft:iron_chestplate", "minecraft:blast_furnace", "minecraft:smoker"
        ));
        vanilla.put(TIER_2, Set.of(
                "minecraft:diamond", "minecraft:diamond_pickaxe", "minecraft:diamond_sword",
                "minecraft:diamond_chestplate", "minecraft:enchanting_table",
                "minecraft:brewing_stand", "minecraft:anvil"
        ));
        vanilla.put(TIER_3, Set.of(
                "minecraft:blaze_rod", "minecraft:quartz", "minecraft:netherite_scrap",
                "minecraft:ancient_debris", "minecraft:crying_obsidian", "minecraft:ghast_tear"
        ));
        vanilla.put(TIER_4, Set.of(
                "minecraft:netherite_ingot", "minecraft:netherite_pickaxe",
                "minecraft:netherite_sword", "minecraft:netherite_chestplate",
                "minecraft:beacon", "minecraft:end_crystal",
                "minecraft:shulker_shell", "minecraft:chorus_fruit"
        ));
        vanilla.put(TIER_5, Set.of(
                "minecraft:dragon_egg", "minecraft:elytra", "minecraft:heavy_core",
                "minecraft:mace", "minecraft:nether_star"
        ));
        VANILLA_MILESTONES = Collections.unmodifiableMap(vanilla);

        Map<String, IndustrialTier> ic2Map = new HashMap<>();
        for (Map.Entry<IndustrialTier, Set<String>> entry : ic2.entrySet()) {
            for (String id : entry.getValue()) {
                ic2Map.merge(id, entry.getKey(), IndustrialTier::max);
            }
        }
        IC2_LOOKUP = Collections.unmodifiableMap(ic2Map);

        Map<String, IndustrialTier> vanMap = new HashMap<>();
        for (Map.Entry<IndustrialTier, Set<String>> entry : vanilla.entrySet()) {
            for (String id : entry.getValue()) {
                vanMap.merge(id, entry.getKey(), IndustrialTier::max);
            }
        }
        VANILLA_LOOKUP = Collections.unmodifiableMap(vanMap);

        Map<String, IndustrialTier> ic2Tags = new LinkedHashMap<>();
        ic2Tags.put("#plates/copper", TIER_1);
        ic2Tags.put("#plates/tin", TIER_1);
        ic2Tags.put("#plates/bronze", TIER_1);
        ic2Tags.put("#circuits/basic", TIER_1);
        ic2Tags.put("#cables/copper", TIER_1);
        ic2Tags.put("#batteries", TIER_1);
        ic2Tags.put("#ingots/steel", TIER_2);
        ic2Tags.put("#circuits/advanced", TIER_2);
        ic2Tags.put("#plates/advanced_alloy", TIER_3);
        ic2Tags.put("#ingots/uranium", TIER_4);
        ic2Tags.put("#ingots/iridium", TIER_5);
        IC2_TAG_MILESTONES = Collections.unmodifiableMap(ic2Tags);

        Map<String, IndustrialTier> vanTags = new LinkedHashMap<>();
        vanTags.put("#ingots/iron", TIER_1);
        vanTags.put("#gems/diamond", TIER_2);
        vanTags.put("#rods/blaze", TIER_3);
        vanTags.put("#gems/quartz", TIER_3);
        vanTags.put("#ingots/netherite", TIER_4);
        VANILLA_TAG_MILESTONES = Collections.unmodifiableMap(vanTags);
    }

    private final int level;
    private final String key;

    IndustrialTier(int level, String key) {
        this.level = level;
        this.key = key;
    }

    /**
     * Returns the numeric tier index ({@code 0..5}).
     *
     * @return tier index
     */
    public int level() {
        return level;
    }

    /**
     * Returns the lowercase translation/serialization key.
     *
     * @return tier key
     */
    public String key() {
        return key;
    }

    /**
     * Returns the milestone item/block IDs for this tier in IC2 mode or Vanilla-only mode.
     *
     * @param mheraLoaded whether IC2 is installed
     * @return unmodifiable set of milestone item/block IDs
     */
    public Set<String> milestoneItemIds(boolean mheraLoaded) {
        return mheraLoaded ? IC2_MILESTONES.get(this) : VANILLA_MILESTONES.get(this);
    }

    /**
     * Returns the tier corresponding to {@code level}, clamped to {@code [0, 5]}.
     *
     * @param level numeric tier level
     * @return matching {@link IndustrialTier}
     */
    public static IndustrialTier fromLevel(int level) {
        if (level <= 0) {
            return TIER_0;
        }
        if (level >= 5) {
            return TIER_5;
        }
        return values()[level];
    }

    /**
     * Parses a tier from enum name (e.g. {@code "TIER_3"}), numeric string ({@code "3"}), or key.
     *
     * @param raw tier spec
     * @return matching tier, defaulting to {@link #TIER_0}
     */
    public static IndustrialTier parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return TIER_0;
        }
        String trimmed = raw.trim();
        for (IndustrialTier t : values()) {
            if (t.name().equalsIgnoreCase(trimmed) || t.key.equalsIgnoreCase(trimmed)) {
                return t;
            }
        }
        try {
            return fromLevel(Integer.parseInt(trimmed));
        } catch (NumberFormatException ignored) {
            return TIER_0;
        }
    }

    /**
     * Returns the higher of two industrial tiers.
     *
     * @param a first tier (may be {@code null})
     * @param b second tier (may be {@code null})
     * @return higher tier (never {@code null})
     */
    public static IndustrialTier max(IndustrialTier a, IndustrialTier b) {
        if (a == null) {
            return b == null ? TIER_0 : b;
        }
        if (b == null) {
            return a;
        }
        return a.level >= b.level ? a : b;
    }

    /**
     * Detects the industrial tier unlocked by owning/crafting/placing a single item or block ID.
     *
     * @param itemId item or block registry ID
     * @param mheraLoaded whether IC2 is installed
     * @return detected tier ({@link #TIER_0} if not a milestone)
     */
    public static IndustrialTier detectFromItemId(String itemId, boolean mheraLoaded) {
        return detectFromItemId(itemId, mheraLoaded, null);
    }

    /**
     * Detects the industrial tier unlocked by owning/crafting/placing a single item or block ID,
     * checking both exact milestone IDs and common item tags when {@code tagMatcher} is provided.
     *
     * @param itemId item or block registry ID
     * @param mheraLoaded whether IC2 is installed
     * @param tagMatcher optional platform tag matcher (may be {@code null})
     * @return detected tier ({@link #TIER_0} if not a milestone)
     */
    public static IndustrialTier detectFromItemId(
            String itemId,
            boolean mheraLoaded,
            MintIngredient.TagMatcher tagMatcher) {
        return detectFromItemId(itemId, mod -> mheraLoaded && "mhera".equals(mod), tagMatcher);
    }

    /**
     * Detects the industrial tier unlocked by owning/crafting/placing a single item or block ID
     * using {@link MilestoneRegistry#global()} (supporting built-in Machinera/Vanilla tracks,
     * SPI/datapack milestones for arbitrary mods, and {@link com.monetera.mnera.api.MneraRegistryApi}).
     *
     * @param itemId item or block registry ID
     * @param modLoaded predicate checking whether a mod ID is loaded (nullable)
     * @param tagMatcher optional platform tag matcher (nullable)
     * @return detected tier ({@link #TIER_0} if not a milestone)
     */
    public static IndustrialTier detectFromItemId(
            String itemId,
            Predicate<String> modLoaded,
            MintIngredient.TagMatcher tagMatcher) {
        if (itemId == null || itemId.isBlank()) {
            return TIER_0;
        }
        String normalized = itemId.trim().toLowerCase(Locale.ROOT);
        boolean mheraLoaded = modLoaded != null && modLoaded.test("mhera");
        IndustrialTier fromMilestones = MilestoneRegistry.global().detectTier(normalized, modLoaded, tagMatcher);
        IndustrialTier custom = com.monetera.mnera.api.MneraRegistryApi.resolveIndustrialTier(normalized, mheraLoaded);
        return max(fromMilestones, custom);
    }

    /**
     * Evaluates the highest industrial tier represented across a collection of item/block IDs.
     *
     * @param itemIds item or block IDs owned/crafted by a player
     * @param mheraLoaded whether IC2 is installed
     * @return highest detected tier
     */
    public static IndustrialTier evaluateHighestTier(Collection<String> itemIds, boolean mheraLoaded) {
        return evaluateHighestTier(itemIds, mheraLoaded, null);
    }

    /**
     * Evaluates the highest industrial tier represented across a collection of item/block IDs,
     * checking both exact IDs and common item tags.
     *
     * @param itemIds item or block IDs owned/crafted by a player
     * @param mheraLoaded whether IC2 is installed
     * @param tagMatcher optional platform tag matcher (may be {@code null})
     * @return highest detected tier
     */
    public static IndustrialTier evaluateHighestTier(
            Collection<String> itemIds,
            boolean mheraLoaded,
            MintIngredient.TagMatcher tagMatcher) {
        IndustrialTier best = TIER_0;
        if (itemIds == null) {
            return best;
        }
        for (String id : itemIds) {
            best = max(best, detectFromItemId(id, mheraLoaded, tagMatcher));
            if (best == TIER_5) {
                break;
            }
        }
        return best;
    }

    /**
     * Maps a village level (1..10) to its natural target industrial tier (0..5).
     *
     * @param villageLevel village level {@code 1..10}
     * @return natural target tier {@code 0..5}
     */
    public static int villageTargetTier(int villageLevel) {
        if (villageLevel <= 2) {
            return 0;
        }
        if (villageLevel <= 4) {
            return 1;
        }
        if (villageLevel <= 6) {
            return 2;
        }
        if (villageLevel <= 8) {
            return 3;
        }
        if (villageLevel == 9) {
            return 4;
        }
        return 5;
    }

    /**
     * Computes the effective maximum item industrial tier unlocked for a village's trade orders.
     *
     * <p>When {@code enforceCap} is enabled:
     * {@code min(villageTargetTier, max(0, playerTier - 1))}, with the endgame exception that
     * at {@code playerTier == TIER_5} and {@code villageLevel >= 10}, Tier 5 endgame goods unlock.
     *
     * @param villageLevel village level (1..10)
     * @param playerTier player or company highest industrial tier
     * @param enforceCap whether {@code enforceIndustrialTierCap} config is enabled
     * @return effective unlocked tier level (0..5)
     */
    public static int effectiveUnlockedTier(int villageLevel, IndustrialTier playerTier, boolean enforceCap) {
        int target = villageTargetTier(villageLevel);
        if (!enforceCap) {
            return target;
        }
        IndustrialTier safeTier = playerTier == null ? TIER_0 : playerTier;
        if (safeTier.level >= 5 && villageLevel >= 10) {
            return 5;
        }
        return Math.min(target, Math.max(0, safeTier.level - 1));
    }

    /**
     * Pure-Java tracker mapping player UUIDs to their highest achieved {@link IndustrialTier},
     * with company-wide max aggregation and JSON/Map persistence.
     */
    public static final class Tracker {
        private final Map<UUID, IndustrialTier> playerTiers = new LinkedHashMap<>();
        private final Map<UUID, Set<String>> playerMilestones = new LinkedHashMap<>();

        /**
         * Returns the tracked tier for a player (default {@link #TIER_0}).
         *
         * @param playerUuid player UUID
         * @return current tier
         */
        public IndustrialTier getTier(UUID playerUuid) {
            return playerUuid == null ? TIER_0 : playerTiers.getOrDefault(playerUuid, TIER_0);
        }

        /**
         * Returns all named milestone IDs unlocked by {@code playerUuid}.
         *
         * @param playerUuid player UUID
         * @return unmodifiable set of unlocked milestone IDs
         */
        public Set<String> getUnlockedMilestones(UUID playerUuid) {
            if (playerUuid == null) {
                return Collections.emptySet();
            }
            Set<String> set = playerMilestones.get(playerUuid);
            return set == null ? Collections.emptySet() : Collections.unmodifiableSet(set);
        }

        /**
         * Checks whether {@code playerUuid} has unlocked a specific named milestone ID.
         */
        public boolean hasMilestone(UUID playerUuid, String milestoneId) {
            if (playerUuid == null || milestoneId == null || milestoneId.isBlank()) {
                return false;
            }
            Set<String> set = playerMilestones.get(playerUuid);
            return set != null && set.contains(milestoneId.trim().toLowerCase(Locale.ROOT));
        }

        /**
         * Records a named milestone ID for {@code playerUuid}.
         *
         * @return {@code true} if newly added
         */
        public boolean recordMilestone(UUID playerUuid, String milestoneId) {
            if (playerUuid == null || milestoneId == null || milestoneId.isBlank()) {
                return false;
            }
            return playerMilestones
                    .computeIfAbsent(playerUuid, k -> new LinkedHashSet<>())
                    .add(milestoneId.trim().toLowerCase(Locale.ROOT));
        }

        /**
         * Computes the union of named milestones across a group of players (e.g. a Company).
         */
        public Set<String> getCombinedMilestones(Collection<UUID> memberUuids) {
            if (memberUuids == null || memberUuids.isEmpty()) {
                return Collections.emptySet();
            }
            Set<String> union = new LinkedHashSet<>();
            for (UUID member : memberUuids) {
                Set<String> set = playerMilestones.get(member);
                if (set != null) {
                    union.addAll(set);
                }
            }
            return Collections.unmodifiableSet(union);
        }

        /**
         * Monotonically promotes a player's tracked tier if {@code candidate} is higher.
         *
         * @param playerUuid player UUID
         * @param candidate candidate tier
         * @return {@code true} if the player's tier increased
         */
        public boolean recordTier(UUID playerUuid, IndustrialTier candidate) {
            if (playerUuid == null || candidate == null) {
                return false;
            }
            IndustrialTier current = getTier(playerUuid);
            if (candidate.level > current.level) {
                playerTiers.put(playerUuid, candidate);
                return true;
            }
            return false;
        }

        /**
         * Inspects an item/block ID acquired or placed by a player and promotes their tier if applicable.
         *
         * @param playerUuid player UUID
         * @param itemId item or block registry ID
         * @param mheraLoaded whether IC2 is installed
         * @return {@code true} if the player's tier increased
         */
        public boolean recordItemMilestone(UUID playerUuid, String itemId, boolean mheraLoaded) {
            return recordItemMilestone(playerUuid, itemId, mheraLoaded, null);
        }

        /**
         * Inspects an item/block ID acquired or placed by a player (including common item tags) and
         * promotes their tier if applicable.
         *
         * @param playerUuid player UUID
         * @param itemId item or block registry ID
         * @param mheraLoaded whether IC2 is installed
         * @param tagMatcher optional platform tag matcher (may be {@code null})
         * @return {@code true} if the player's tier increased
         */
        public boolean recordItemMilestone(
                UUID playerUuid,
                String itemId,
                boolean mheraLoaded,
                MintIngredient.TagMatcher tagMatcher) {
            return recordItemMilestone(playerUuid, itemId, mod -> mheraLoaded && "mhera".equals(mod), tagMatcher);
        }

        /**
         * Inspects an item/block ID using a general {@code modLoaded} predicate, promoting both
         * numeric {@link IndustrialTier} and any named milestones in {@link MilestoneRegistry#global()}.
         */
        public boolean recordItemMilestone(
                UUID playerUuid,
                String itemId,
                Predicate<String> modLoaded,
                MintIngredient.TagMatcher tagMatcher) {
            boolean tierUp = recordTier(playerUuid, detectFromItemId(itemId, modLoaded, tagMatcher));
            boolean milestoneAdded = false;
            for (String mid : MilestoneRegistry.global().detectUnlockedMilestones(itemId, modLoaded, tagMatcher)) {
                if (recordMilestone(playerUuid, mid)) {
                    milestoneAdded = true;
                }
            }
            return tierUp || milestoneAdded;
        }

        /**
         * Computes the effective tier for a group of players (e.g., all members of a Company).
         *
         * @param memberUuids member UUIDs
         * @return highest tier among all members
         */
        public IndustrialTier getMaxTier(Collection<UUID> memberUuids) {
            IndustrialTier best = TIER_0;
            if (memberUuids == null) {
                return best;
            }
            for (UUID member : memberUuids) {
                best = max(best, getTier(member));
            }
            return best;
        }

        /**
         * Exports tracked tiers to a pure-Java map suitable for JSON/NBT storage.
         *
         * @return map of UUID string to integer tier level
         */
        public Map<String, Object> toDataMap() {
            Map<String, Object> map = new LinkedHashMap<>();
            for (Map.Entry<UUID, IndustrialTier> entry : playerTiers.entrySet()) {
                map.put(entry.getKey().toString(), entry.getValue().level());
            }
            if (!playerMilestones.isEmpty()) {
                Map<String, Object> msMap = new LinkedHashMap<>();
                for (Map.Entry<UUID, Set<String>> entry : playerMilestones.entrySet()) {
                    if (!entry.getValue().isEmpty()) {
                        msMap.put(entry.getKey().toString(), new ArrayList<>(entry.getValue()));
                    }
                }
                if (!msMap.isEmpty()) {
                    map.put("_milestones", msMap);
                }
            }
            return map;
        }

        /**
         * Restores a {@link Tracker} from a data map.
         *
         * @param map persisted map
         * @return restored tracker
         */
        public static Tracker fromDataMap(Map<String, Object> map) {
            Tracker tracker = new Tracker();
            if (map == null) {
                return tracker;
            }
            for (Map.Entry<String, Object> entry : map.entrySet()) {
                if ("_milestones".equals(entry.getKey())) {
                    Map<String, Object> msMap = JsonLite.asObject(entry.getValue());
                    if (msMap != null) {
                        for (Map.Entry<String, Object> msEntry : msMap.entrySet()) {
                            try {
                                UUID uuid = UUID.fromString(msEntry.getKey());
                                for (String mid : JsonLite.getStringList(msMap, msEntry.getKey())) {
                                    tracker.recordMilestone(uuid, mid);
                                }
                            } catch (IllegalArgumentException ignored) {
                                // Skip malformed UUID keys
                            }
                        }
                    }
                    continue;
                }
                try {
                    UUID uuid = UUID.fromString(entry.getKey());
                    if (entry.getValue() instanceof Number) {
                        tracker.playerTiers.put(uuid, fromLevel(((Number) entry.getValue()).intValue()));
                    } else if (entry.getValue() instanceof String) {
                        tracker.playerTiers.put(uuid, parse((String) entry.getValue()));
                    }
                } catch (IllegalArgumentException ignored) {
                    // Skip malformed UUID keys gracefully
                }
            }
            return tracker;
        }
    }
}
