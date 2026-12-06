package com.monetera.mnera.api.commerce;

import com.monetera.mnera.core.GoodsCategory;
import com.monetera.mnera.core.JsonLite;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Immutable descriptor for an extensible trade-good category (generalizing the 13 built-in
 * {@link GoodsCategory} values so farming, culinary, magic, building, and RPG addons can define
 * their own namespaced categories with scarcity, staple, and level-curve weight semantics).
 *
 * @param id normalized lowercase namespaced category ID (e.g. {@code "mnera:food_fine"}, {@code "magicmod:relics"})
 * @param displayNameKey localization key for UI badges
 * @param rare {@code true} for scarce/high-value categories that scale quantities gently (like enchanted books / endgame)
 * @param accessibleStaple {@code true} for locally accessible early/mid-game staple buy-order categories
 * @param defaultQuantityScale multiplier applied to base order quantities for this category (default {@code 1.0})
 * @param earlyLevelSellWeight weight multiplier on sell orders at Lv 1–3 (default {@code 1.0})
 * @param earlyLevelBuyWeight weight multiplier on buy orders at Lv 1–3 (default {@code 1.0})
 * @param highLevelWeight weight multiplier at Lv 7+ (default {@code 1.0})
 * @param legacyCategory non-null fallback {@link GoodsCategory} enum for backwards-compatible callers
 */
public record CategorySpec(
        String id,
        String displayNameKey,
        boolean rare,
        boolean accessibleStaple,
        double defaultQuantityScale,
        double earlyLevelSellWeight,
        double earlyLevelBuyWeight,
        double highLevelWeight,
        GoodsCategory legacyCategory) {

    /** Validates and normalizes category fields. */
    public CategorySpec {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("CategorySpec id must not be blank");
        }
        id = normalizeCategoryId(id);
        displayNameKey = (displayNameKey == null || displayNameKey.isBlank())
                ? "category." + id.replace(':', '.')
                : displayNameKey.trim();
        defaultQuantityScale = sanitizePositive(defaultQuantityScale, 1.0);
        earlyLevelSellWeight = sanitizePositive(earlyLevelSellWeight, 1.0);
        earlyLevelBuyWeight = sanitizePositive(earlyLevelBuyWeight, 1.0);
        highLevelWeight = sanitizePositive(highLevelWeight, 1.0);
        legacyCategory = legacyCategory == null ? inferLegacyCategory(id) : legacyCategory;
    }

    /**
     * Normalizes a raw category string (either a built-in enum name like {@code "FOOD_FINE"} or
     * a namespaced ID like {@code "farmersdelight:beverages"}) into canonical lowercase
     * {@code namespace:path} form.
     *
     * @param raw raw category name or ID
     * @return normalized lowercase namespaced ID
     */
    public static String normalizeCategoryId(String raw) {
        if (raw == null || raw.isBlank()) {
            return "mnera:agriculture";
        }
        String lower = raw.trim().toLowerCase(Locale.ROOT);
        return lower.contains(":") ? lower : ("mnera:" + lower);
    }

    /**
     * Converts a built-in {@link GoodsCategory} to its canonical namespaced ID (e.g. {@code "mnera:food_fine"}).
     *
     * @param category built-in category enum
     * @return canonical ID
     */
    public static String idForLegacy(GoodsCategory category) {
        Objects.requireNonNull(category, "category must not be null");
        return "mnera:" + category.name().toLowerCase(Locale.ROOT);
    }

    /**
     * Infers the closest built-in {@link GoodsCategory} from a normalized category ID, falling back
     * to {@link GoodsCategory#INDUSTRIAL} for novel custom namespaces.
     *
     * @param normalizedId normalized category ID
     * @return non-null legacy category
     */
    public static GoodsCategory inferLegacyCategory(String normalizedId) {
        if (normalizedId == null || normalizedId.isBlank()) {
            return GoodsCategory.AGRICULTURE;
        }
        String clean = normalizedId.trim().toLowerCase(Locale.ROOT);
        int colon = clean.indexOf(':');
        String path = colon >= 0 ? clean.substring(colon + 1) : clean;
        for (GoodsCategory cat : GoodsCategory.values()) {
            if (cat.name().equalsIgnoreCase(path)) {
                return cat;
            }
        }
        return GoodsCategory.INDUSTRIAL;
    }

    /**
     * Serializes this category specification to a JSON-compatible map.
     *
     * @return ordered map
     */
    public Map<String, Object> toDataMap() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", id);
        map.put("displayNameKey", displayNameKey);
        map.put("rare", rare);
        map.put("accessibleStaple", accessibleStaple);
        map.put("defaultQuantityScale", defaultQuantityScale);
        map.put("earlyLevelSellWeight", earlyLevelSellWeight);
        map.put("earlyLevelBuyWeight", earlyLevelBuyWeight);
        map.put("highLevelWeight", highLevelWeight);
        map.put("legacyCategory", legacyCategory.name());
        return map;
    }

    /**
     * Parses a {@link CategorySpec} from a JSON map.
     *
     * @param map JSON map
     * @return parsed spec
     */
    public static CategorySpec fromDataMap(Map<String, Object> map) {
        Objects.requireNonNull(map, "CategorySpec map must not be null");
        String id = JsonLite.requireString(map, "id");
        String displayNameKey = JsonLite.getString(map, "displayNameKey", null);
        boolean rare = JsonLite.getBoolean(map, "rare", false);
        boolean staple = JsonLite.getBoolean(map, "accessibleStaple", false);
        double qtyScale = JsonLite.getDouble(map, "defaultQuantityScale", 1.0);
        double earlySell = JsonLite.getDouble(map, "earlyLevelSellWeight", 1.0);
        double earlyBuy = JsonLite.getDouble(map, "earlyLevelBuyWeight", 1.0);
        double highW = JsonLite.getDouble(map, "highLevelWeight", 1.0);
        String legacyStr = JsonLite.getString(map, "legacyCategory", null);
        GoodsCategory legacy = null;
        if (legacyStr != null && !legacyStr.isBlank()) {
            try {
                legacy = GoodsCategory.valueOf(legacyStr.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ignored) {
                legacy = null;
            }
        }
        return new CategorySpec(id, displayNameKey, rare, staple, qtyScale, earlySell, earlyBuy, highW, legacy);
    }

    private static double sanitizePositive(double v, double fallback) {
        return Double.isFinite(v) && v > 0.0 ? v : fallback;
    }
}
