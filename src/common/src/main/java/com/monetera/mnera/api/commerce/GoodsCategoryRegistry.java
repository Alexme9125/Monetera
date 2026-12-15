package com.monetera.mnera.api.commerce;

import com.monetera.mnera.api.RegistrationBatch;
import com.monetera.mnera.core.GoodsCategory;
import com.monetera.mnera.core.JsonLite;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Layered, thread-safe open registry of trade-good categories ({@link CategorySpec}), pre-populated
 * with all 13 built-in {@link GoodsCategory} definitions and extensible via Java SPI/API,
 * datapacks ({@code data/<ns>/mnera/categories/*.json}), and external config.
 *
 * <p>Precedence follows {@code built-in < SPI/API < datapack < config}.
 */
public final class GoodsCategoryRegistry {

    private static final GoodsCategoryRegistry GLOBAL = createDefault();

    /** @return shared global {@link GoodsCategoryRegistry} instance */
    public static GoodsCategoryRegistry global() {
        return GLOBAL;
    }

    private final Map<String, CategorySpec> builtIn = new LinkedHashMap<>();
    private final Map<String, CategorySpec> spiAndApi = new LinkedHashMap<>();
    private final Map<String, CategorySpec> datapack = new LinkedHashMap<>();
    private final Map<String, CategorySpec> config = new LinkedHashMap<>();
    private final Set<String> disabledIds = new LinkedHashSet<>();

    /** Creates an empty category registry. */
    public GoodsCategoryRegistry() {
    }

    /** @return registry pre-populated with all 13 built-in categories */
    public static GoodsCategoryRegistry createDefault() {
        GoodsCategoryRegistry reg = new GoodsCategoryRegistry();
        reg.registerBuiltInDefaults();
        return reg;
    }

    /** Populates all 13 built-in {@link GoodsCategory} specs preserving exact vanilla balance curves. */
    public synchronized void registerBuiltInDefaults() {
        putBuiltIn(new CategorySpec("mnera:textile", "category.mnera.textile", false, false, 1.0, 1.4, 1.0, 1.0, GoodsCategory.TEXTILE));
        putBuiltIn(new CategorySpec("mnera:monster_drop", "category.mnera.monster_drop", false, false, 1.0, 1.4, 1.0, 1.0, GoodsCategory.MONSTER_DROP));
        putBuiltIn(new CategorySpec("mnera:agriculture", "category.mnera.agriculture", false, false, 1.0, 1.4, 1.0, 1.0, GoodsCategory.AGRICULTURE));
        putBuiltIn(new CategorySpec("mnera:forestry", "category.mnera.forestry", false, false, 1.0, 1.4, 1.0, 1.0, GoodsCategory.FORESTRY));
        putBuiltIn(new CategorySpec("mnera:mining", "category.mnera.mining", false, true, 1.0, 1.0, 1.6, 1.0, GoodsCategory.MINING));
        putBuiltIn(new CategorySpec("mnera:metal", "category.mnera.metal", false, true, 1.0, 1.0, 1.6, 1.0, GoodsCategory.METAL));
        putBuiltIn(new CategorySpec("mnera:industrial", "category.mnera.industrial", false, false, 1.0, 1.0, 1.0, 1.0, GoodsCategory.INDUSTRIAL));
        putBuiltIn(new CategorySpec("mnera:food_basic", "category.mnera.food_basic", false, true, 1.0, 1.0, 1.0, 1.0, GoodsCategory.FOOD_BASIC));
        putBuiltIn(new CategorySpec("mnera:food_fine", "category.mnera.food_fine", false, false, 1.0, 1.0, 1.0, 2.5, GoodsCategory.FOOD_FINE));
        putBuiltIn(new CategorySpec("mnera:enchanted_book", "category.mnera.enchanted_book", true, false, 1.0, 1.0, 1.0, 2.2, GoodsCategory.ENCHANTED_BOOK));
        putBuiltIn(new CategorySpec("mnera:rare_alloy", "category.mnera.rare_alloy", false, false, 1.0, 1.0, 1.0, 2.2, GoodsCategory.RARE_ALLOY));
        putBuiltIn(new CategorySpec("mnera:endgame", "category.mnera.endgame", true, false, 1.0, 1.0, 1.0, 2.2, GoodsCategory.ENDGAME));
        putBuiltIn(new CategorySpec("mnera:building", "category.mnera.building", false, true, 1.0, 1.0, 1.0, 1.0, GoodsCategory.BUILDING));
    }

    private void putBuiltIn(CategorySpec spec) {
        builtIn.put(spec.id(), spec);
    }

    /** Registers a category in the SPI/API layer (survives datapack reload). */
    public synchronized void register(CategorySpec spec) {
        Objects.requireNonNull(spec, "spec must not be null");
        spiAndApi().put(spec.id(), spec);
    }

    /** Unregisters a category from the SPI/API layer. */
    public synchronized boolean unregister(String categoryId) {
        if (categoryId == null || categoryId.isBlank()) {
            return false;
        }
        return spiAndApi().remove(CategorySpec.normalizeCategoryId(categoryId)) != null;
    }

    /**
     * Merges categories from datapack or config JSON ({@code data/<ns>/mnera/categories/*.json}).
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
            throw new IllegalArgumentException("Categories JSON must be an object or array");
        }
        if (JsonLite.getBoolean(obj, "replace", false)) {
            if (configLayer) {
                config.clear();
            } else {
                datapack.clear();
            }
        }
        if (obj.containsKey("categories")) {
            List<Object> list = JsonLite.asArray(obj.get("categories"));
            return list == null ? 0 : applyList(list, configLayer);
        }
        return applySingle(obj, configLayer) ? 1 : 0;
    }

    /** Convenience overload merging into the datapack layer. */
    public int mergeFromJson(String json) {
        return mergeFromJson(json, false);
    }

    /** Looks up a registered category by normalized ID or bare enum name. */
    public synchronized Optional<CategorySpec> getById(String rawId) {
        if (rawId == null || rawId.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(effectiveMap().get(CategorySpec.normalizeCategoryId(rawId)));
    }

    /**
     * Resolves {@code rawId} to its registered {@link CategorySpec}, or synthesizes a clean
     * default {@link CategorySpec} for any unregistered custom namespaced ID without throwing.
     *
     * @param rawId raw category name or namespaced ID
     * @return non-null {@link CategorySpec}
     */
    public synchronized CategorySpec resolveOrCreateFallback(String rawId) {
        String norm = CategorySpec.normalizeCategoryId(rawId);
        CategorySpec found = effectiveMap().get(norm);
        if (found != null) {
            return found;
        }
        return new CategorySpec(
                norm,
                "category." + norm.replace(':', '.'),
                false,
                false,
                1.0,
                1.0,
                1.0,
                1.0,
                CategorySpec.inferLegacyCategory(norm));
    }

    /** @return {@code true} if the category is marked rare */
    public boolean isRare(String categoryId) {
        return getById(categoryId).map(CategorySpec::rare).orElse(false);
    }

    /** @return {@code true} if the category qualifies as an accessible Lv 1–6 staple buy category */
    public boolean isAccessibleStaple(String categoryId) {
        return getById(categoryId).map(CategorySpec::accessibleStaple).orElse(false);
    }

    /** @return unmodifiable list of all active categories */
    public synchronized List<CategorySpec> allCategories() {
        return Collections.unmodifiableList(new ArrayList<>(effectiveMap().values()));
    }

    /** Clears only datapack and config layers, preserving built-in and SPI registrations. */
    public synchronized void clearReloadableLayers() {
        datapack.clear();
        config.clear();
        disabledIds.clear();
    }

    /** Resets all layers back to the 13 built-in categories (for test isolation). */
    public synchronized void resetToBuiltIn() {
        builtIn.clear();
        spiAndApi().clear();
        datapack.clear();
        config.clear();
        disabledIds.clear();
        registerBuiltInDefaults();
    }

    private Map<String, CategorySpec> effectiveMap() {
        Map<String, CategorySpec> merged = new LinkedHashMap<>(builtIn);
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
            String id = JsonLite.getString(map, "id", null);
            if (id != null && !id.isBlank()) {
                disabledIds.add(CategorySpec.normalizeCategoryId(id));
                return true;
            }
            return false;
        }
        CategorySpec spec = CategorySpec.fromDataMap(map);
        disabledIds.remove(spec.id());
        if (configLayer) {
            config.put(spec.id(), spec);
        } else {
            datapack.put(spec.id(), spec);
        }
        return true;
    }

    private Map<String, CategorySpec> spiAndApi() {
        return this == GLOBAL ? RegistrationBatch.view(this, spiAndApi) : spiAndApi;
    }
}
