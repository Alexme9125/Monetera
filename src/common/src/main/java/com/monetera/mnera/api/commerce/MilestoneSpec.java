package com.monetera.mnera.api.commerce;

import com.monetera.mnera.core.CommonTagAliases;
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
import java.util.Set;
import java.util.function.Predicate;

/**
 * Data-driven progression milestone specification mapping exact item/block IDs and/or common item
 * tags to a named milestone ID and an optional numeric {@link IndustrialTier} level.
 *
 * <p>Supports mod-presence gating ({@code requiredModId} and {@code excludedModId}) so the built-in
 * Machinera progression track ({@code requiredModId = "mhera"}) and standalone Vanilla track
 * ({@code excludedModId = "mhera"}) coexist seamlessly alongside universal third-party tech,
 * agriculture, magic, or RPG boss milestones ({@code requiredModId = null} or specific mod ID).
 *
 * @param milestoneId unique lowercase milestone ID (e.g. {@code "mnera:tier_3_hv"}, {@code "avera:lich_defeated"})
 * @param tierLevel numeric industrial tier unlocked ({@code 0..5})
 * @param itemIds exact item/block IDs triggering this milestone
 * @param tagSpecs common/namespaced item tags triggering this milestone
 * @param requiredModId optional mod ID that MUST be loaded for this milestone track to apply (nullable)
 * @param excludedModId optional mod ID that MUST NOT be loaded for this milestone track to apply (nullable)
 */
public record MilestoneSpec(
        String milestoneId,
        int tierLevel,
        Set<String> itemIds,
        Set<String> tagSpecs,
        String requiredModId,
        String excludedModId) {

    /** Validates and normalizes milestone fields. */
    public MilestoneSpec {
        if (milestoneId == null || milestoneId.isBlank()) {
            throw new IllegalArgumentException("MilestoneSpec milestoneId must not be blank");
        }
        milestoneId = milestoneId.trim().toLowerCase(Locale.ROOT);
        tierLevel = Math.max(0, Math.min(5, tierLevel));
        Set<String> cleanItems = new LinkedHashSet<>();
        if (itemIds != null) {
            for (String item : itemIds) {
                if (item != null && !item.isBlank()) {
                    cleanItems.add(item.trim().toLowerCase(Locale.ROOT));
                }
            }
        }
        itemIds = Collections.unmodifiableSet(cleanItems);

        Set<String> cleanTags = new LinkedHashSet<>();
        if (tagSpecs != null) {
            for (String tag : tagSpecs) {
                if (tag != null && !tag.isBlank()) {
                    cleanTags.add(CommonTagAliases.normalizeTagSpec(tag));
                }
            }
        }
        tagSpecs = Collections.unmodifiableSet(cleanTags);
        requiredModId = (requiredModId == null || requiredModId.isBlank())
                ? null : requiredModId.trim().toLowerCase(Locale.ROOT);
        excludedModId = (excludedModId == null || excludedModId.isBlank())
                ? null : excludedModId.trim().toLowerCase(Locale.ROOT);
    }

    /**
     * Returns whether this milestone applies under the current set of loaded mods.
     *
     * @param modLoaded predicate checking whether a mod ID is loaded (nullable treats only un-gated milestones as active)
     * @return {@code true} if active
     */
    public boolean isActiveForMods(Predicate<String> modLoaded) {
        if (requiredModId != null) {
            if (modLoaded == null || !modLoaded.test(requiredModId)) {
                return false;
            }
        }
        if (excludedModId != null && modLoaded != null && modLoaded.test(excludedModId)) {
            return false;
        }
        return true;
    }

    /**
     * Checks whether acquiring/placing {@code itemId} triggers this milestone.
     *
     * @param itemId normalized lowercase item or block ID
     * @param tagMatcher optional platform tag matcher (nullable)
     * @return {@code true} if matched
     */
    public boolean matchesItem(String itemId, MintIngredient.TagMatcher tagMatcher) {
        if (itemId == null || itemId.isBlank()) {
            return false;
        }
        String norm = itemId.trim().toLowerCase(Locale.ROOT);
        if (itemIds.contains(norm)) {
            return true;
        }
        if (tagMatcher != null && !tagSpecs.isEmpty()) {
            for (String tag : tagSpecs) {
                if (CommonTagAliases.matchesTagSpec(norm, tag, tagMatcher)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** @return matching {@link IndustrialTier} enum */
    public IndustrialTier industrialTier() {
        return IndustrialTier.fromLevel(tierLevel);
    }

    /** Serializes this milestone to a JSON-compatible map. */
    public Map<String, Object> toDataMap() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", milestoneId);
        map.put("tier", tierLevel);
        if (!itemIds.isEmpty()) {
            map.put("items", new ArrayList<>(itemIds));
        }
        if (!tagSpecs.isEmpty()) {
            map.put("tags", new ArrayList<>(tagSpecs));
        }
        if (requiredModId != null) {
            map.put("requiredModId", requiredModId);
        }
        if (excludedModId != null) {
            map.put("excludedModId", excludedModId);
        }
        return map;
    }

    /** Parses a {@link MilestoneSpec} from datapack/config JSON ({@code data/<ns>/mnera/milestones/*.json}). */
    public static MilestoneSpec fromDataMap(Map<String, Object> map) {
        Objects.requireNonNull(map, "MilestoneSpec map must not be null");
        String id = JsonLite.getString(map, "id", JsonLite.getString(map, "milestoneId", null));
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("MilestoneSpec requires 'id'");
        }
        Object tierObj = map.containsKey("tier")
                ? map.get("tier")
                : (map.containsKey("tierLevel") ? map.get("tierLevel") : map.get("industrialTier"));
        int tier = 0;
        if (tierObj instanceof Number) {
            tier = ((Number) tierObj).intValue();
        } else if (tierObj instanceof String) {
            tier = IndustrialTier.parse((String) tierObj).level();
        }
        List<String> items = JsonLite.getStringList(map, map.containsKey("items") ? "items" : "itemIds");
        List<String> tags = JsonLite.getStringList(map, map.containsKey("tags") ? "tags" : "tagSpecs");
        String reqMod = JsonLite.getString(map, "requiredModId", JsonLite.getString(map, "requiredMod", null));
        String excMod = JsonLite.getString(map, "excludedModId", JsonLite.getString(map, "excludedMod", null));
        return new MilestoneSpec(id, tier, new LinkedHashSet<>(items), new LinkedHashSet<>(tags), reqMod, excMod);
    }
}
