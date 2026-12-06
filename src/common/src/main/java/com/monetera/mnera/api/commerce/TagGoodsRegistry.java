package com.monetera.mnera.api.commerce;

import com.monetera.mnera.core.CommonTagAliases;
import com.monetera.mnera.core.JsonLite;
import com.monetera.mnera.core.TradeGood;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/**
 * Layered, thread-safe registry of {@link TagGoodsRule} definitions that batch-expand item tags
 * (e.g. {@code "#c:foods/meal"}) into concrete {@link TradeGood} entries at runtime.
 *
 * <p>Precedence follows {@code built-in < SPI/API < datapack < config}.
 */
public final class TagGoodsRegistry {

    private static final TagGoodsRegistry GLOBAL = new TagGoodsRegistry();

    /** @return shared global {@link TagGoodsRegistry} instance */
    public static TagGoodsRegistry global() {
        return GLOBAL;
    }

    private final Map<String, TagGoodsRule> builtIn = new LinkedHashMap<>();
    private final Map<String, TagGoodsRule> spiAndApi = new LinkedHashMap<>();
    private final Map<String, TagGoodsRule> datapack = new LinkedHashMap<>();
    private final Map<String, TagGoodsRule> config = new LinkedHashMap<>();
    private final Set<String> disabledIds = new LinkedHashSet<>();

    /** Creates an empty tag-goods registry. */
    public TagGoodsRegistry() {
    }

    /** Registers a batch rule in the SPI/API layer (survives datapack reload). */
    public synchronized void register(TagGoodsRule rule) {
        Objects.requireNonNull(rule, "rule must not be null");
        spiAndApi.put(rule.ruleId(), rule);
    }

    /** Unregisters a batch rule from the SPI/API layer. */
    public synchronized boolean unregister(String ruleId) {
        if (ruleId == null || ruleId.isBlank()) {
            return false;
        }
        return spiAndApi.remove(ruleId.trim().toLowerCase(Locale.ROOT)) != null;
    }

    /**
     * Merges tag goods rules from datapack or config JSON ({@code data/<ns>/mnera/tag_goods/*.json}).
     *
     * @param json JSON object or array
     * @param configLayer {@code true} for config precedence, {@code false} for datapack precedence
     * @return number of rules applied
     */
    public synchronized int mergeFromJson(String json, boolean configLayer) {
        Object parsed = JsonLite.parse(json);
        if (parsed instanceof List<?>) {
            return applyList(JsonLite.asArray(parsed), configLayer);
        }
        Map<String, Object> obj = JsonLite.asObject(parsed);
        if (obj == null) {
            throw new IllegalArgumentException("Tag goods JSON must be an object or array");
        }
        if (JsonLite.getBoolean(obj, "replace", false)) {
            if (configLayer) {
                config.clear();
            } else {
                datapack.clear();
            }
        }
        if (obj.containsKey("rules")) {
            List<Object> list = JsonLite.asArray(obj.get("rules"));
            return list == null ? 0 : applyList(list, configLayer);
        }
        return applySingle(obj, configLayer) ? 1 : 0;
    }

    /** Convenience overload merging into the datapack layer. */
    public int mergeFromJson(String json) {
        return mergeFromJson(json, false);
    }

    /** Looks up an active rule by ID. */
    public synchronized Optional<TagGoodsRule> getById(String ruleId) {
        if (ruleId == null || ruleId.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(effectiveMap().get(ruleId.trim().toLowerCase(Locale.ROOT)));
    }

    /** @return unmodifiable list of all active tag batch rules */
    public synchronized List<TagGoodsRule> allRules() {
        return Collections.unmodifiableList(new ArrayList<>(effectiveMap().values()));
    }

    /**
     * Expands all active {@link TagGoodsRule}s against a live tag-membership resolver
     * (mapping concrete tag IDs without leading {@code '#'} such as {@code "c:foods/meal"}
     * or {@code "forge:foods/meal"} to registered item IDs), deduplicating items across rules and
     * optionally skipping items already present in {@code existingItemIds}.
     *
     * @param tagMembersResolver function returning concrete item IDs belonging to a tag ID (nullable)
     * @param existingItemIds set of already-catalogued lowercase item IDs (nullable)
     * @return unmodifiable list of expanded concrete {@link TradeGood} entries
     */
    public synchronized List<TradeGood> expand(
            Function<String, Collection<String>> tagMembersResolver,
            Set<String> existingItemIds) {
        if (tagMembersResolver == null) {
            return List.of();
        }
        Collection<TagGoodsRule> rules = effectiveMap().values();
        if (rules.isEmpty()) {
            return List.of();
        }
        Set<String> existing = new LinkedHashSet<>();
        if (existingItemIds != null) {
            for (String item : existingItemIds) {
                if (item != null && !item.isBlank()) {
                    existing.add(item.trim().toLowerCase(Locale.ROOT));
                }
            }
        }
        Set<String> emittedKeys = new LinkedHashSet<>();
        List<TradeGood> expanded = new ArrayList<>();
        for (TagGoodsRule rule : rules) {
            Set<String> matchedItems = new LinkedHashSet<>();
            for (String tagCandidate : CommonTagAliases.expandTagCandidates(rule.tagSpec())) {
                Collection<String> members = tagMembersResolver.apply(tagCandidate);
                if (members != null) {
                    for (String itemId : members) {
                        if (itemId != null && !itemId.isBlank()) {
                            matchedItems.add(itemId.trim().toLowerCase(Locale.ROOT));
                        }
                    }
                }
            }
            for (String itemId : matchedItems) {
                if (rule.isExcluded(itemId)) {
                    continue;
                }
                if (rule.skipIfItemAlreadyInCatalog() && existing.contains(itemId)) {
                    continue;
                }
                String dedupKey = itemId + "|" + rule.isSellableByVillage() + "|" + rule.isBuyableByVillage();
                if (!emittedKeys.add(dedupKey)) {
                    continue;
                }
                expanded.add(rule.expandForItem(itemId));
            }
        }
        return Collections.unmodifiableList(expanded);
    }

    /** Clears datapack and config layers, keeping SPI registrations intact. */
    public synchronized void clearReloadableLayers() {
        datapack.clear();
        config.clear();
        disabledIds.clear();
    }

    /** Resets all layers (for test isolation). */
    public synchronized void resetToBuiltIn() {
        builtIn.clear();
        spiAndApi.clear();
        datapack.clear();
        config.clear();
        disabledIds.clear();
    }

    private Map<String, TagGoodsRule> effectiveMap() {
        Map<String, TagGoodsRule> merged = new LinkedHashMap<>(builtIn);
        merged.putAll(spiAndApi);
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
            String id = JsonLite.getString(map, "id", JsonLite.getString(map, "ruleId", null));
            if (id != null && !id.isBlank()) {
                disabledIds.add(id.trim().toLowerCase(Locale.ROOT));
                return true;
            }
            return false;
        }
        TagGoodsRule rule = TagGoodsRule.fromDataMap(map);
        disabledIds.remove(rule.ruleId());
        if (configLayer) {
            config.put(rule.ruleId(), rule);
        } else {
            datapack.put(rule.ruleId(), rule);
        }
        return true;
    }
}
