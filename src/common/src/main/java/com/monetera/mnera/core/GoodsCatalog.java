package com.monetera.mnera.core;

import com.monetera.mnera.api.MneraRegistryApi;
import com.monetera.mnera.api.commerce.TagGoodsRegistry;
import com.monetera.mnera.api.commerce.TagGoodsRule;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Built-in and extensible village goods, with optional provider and variant rules.
 *
 * <p>All runtime queries filter through {@code Predicate<String> itemExists} so items from
 * uninstalled mods never appear in village trade orders.
 */
public final class GoodsCatalog {

    private final Map<String, TradeGood> goods = new LinkedHashMap<>();
    private final Map<String, TradeGood> dataOverrides = new LinkedHashMap<>();
    private final Set<String> disabledIds = new LinkedHashSet<>();
    private final Map<String, Set<Season>> seasonOverlayByKey = new LinkedHashMap<>();
    private TagGoodsRegistry instanceTagGoodsRegistry;
    private Function<String, Collection<String>> itemTags = ignored -> List.of();
    private final Map<String, List<String>> sources = new LinkedHashMap<>();
    private final Map<String, Set<String>> itemHistory = new LinkedHashMap<>();
    private final Map<String, String> seasonSources = new LinkedHashMap<>();

    /** Supplies actual item tags from the currently bound registry. Do not cache across tag reloads. */
    public GoodsCatalog setItemTagResolver(Function<String, Collection<String>> resolver) {
        itemTags = Objects.requireNonNull(resolver);
        return this;
    }

    private TradeGood direct(String id) {
        if (id == null || disabledIds.contains(id)) return null;
        TradeGood override = dataOverrides.get(id);
        if (override != null) return override;
        TradeGood api = MneraRegistryApi.registeredTradeGood(id);
        return api != null ? api : goods.get(id);
    }

    /** Active binding of an expanded good, unless shadowed by an explicitly priced definition. */
    public TagGoodsRule ruleFor(String id, String item) {
        return direct(id) == null ? effectiveTagGoodsRegistry().ruleFor(id, item) : null;
    }

    /** Resolves the tag stored in the order or recovers a missing tag for a legacy order. */
    public String deliveryTag(String goodId, String exactItem, String optionalTag) {
        TradeGood definition = direct(goodId);
        if (disabledIds.contains(goodId) || definition != null && !definition.interchangeable()) return "";
        if (definition == null) {
            TagGoodsRule rule = effectiveTagGoodsRegistry().ruleFor(goodId, exactItem);
            if (rule != null) return rule.interchangeable() && !rule.isExcluded(exactItem) ? rule.tagSpec() : "";
            // A removed batch rule no longer supplies its exclusions. Do not treat its saved tag
            // as permission to accept previously excluded items.
            if (goodId != null && exactItem != null && goodId.endsWith("/" + exactItem.replace(':', '_'))) return "";
        }
        if (optionalTag != null && !optionalTag.isBlank()) return CommonTagAliases.normalizeTagSpec(optionalTag);
        if (definition == null) definition = findOrderGood(goodId, exactItem, true).orElse(null);
        if (definition != null) {
            if (!definition.interchangeable() || definition.optionalEnchantmentSpec() != null) return "";
            if (definition.optionalTag() != null) return CommonTagAliases.normalizeTagSpec(definition.optionalTag());
        }
        return exactItem == null ? "" : DeliveryTags.infer(itemTags.apply(exactItem));
    }

    /** Loader-specific spelling for the tooltip on the very same order. */
    public String deliveryTagLabel(String goodId, String exactItem, String optionalTag, boolean forge) {
        return CommonTagAliases.displayTagLabel(deliveryTag(goodId, exactItem, optionalTag), forge);
    }

    /** Inventory, warehouse, automatic and peripheral delivery share the same alias and exclusion checks. */
    public boolean matchesDelivery(String goodId, String exactItem, String optionalTag, String candidate,
            BiPredicate<String, String> itemHasTag) {
        if (candidate == null || candidate.isBlank() || "minecraft:air".equals(candidate)) return false;
        if (candidate.equals(exactItem)) return true;
        if (itemHasTag == null || disabledIds.contains(goodId)) return false;
        TagGoodsRule rule = ruleFor(goodId, exactItem);
        if (rule != null && (!rule.interchangeable() || rule.isExcluded(candidate)
                || optionalTag != null && !optionalTag.isBlank()
                        && !canonicalTagRoleKey(rule.tagSpec()).equals(canonicalTagRoleKey(optionalTag)))) return false;
        String tag = deliveryTag(goodId, exactItem, optionalTag);
        return CommonTagAliases.matchesTagSpec(candidate, tag, itemHasTag::test);
    }

    private TradeGood withInferredTag(TradeGood good) {
        if (good.optionalTag() != null || !good.interchangeable() || good.optionalEnchantmentSpec() != null) return good;
        String tag = DeliveryTags.infer(itemTags.apply(good.itemId()));
        return tag.isEmpty() ? good : good.withDeliveryTag(tag);
    }

    /** Origin chain in precedence order, including explicit removals and seasonal overlays. */
    public List<String> sources(String id, String item) {
        List<String> chain = new ArrayList<>();
        if (goods.containsKey(id)) chain.add("Monetera");
        String provider = MneraRegistryApi.tradeGoodSource(id);
        if (!provider.isEmpty()) chain.add(provider);
        chain.addAll(sources.getOrDefault(id, List.of()));
        TagGoodsRule rule = ruleFor(id, item);
        if (rule != null) chain.addAll(effectiveTagGoodsRegistry().sources(rule.ruleId()));
        String overlay = seasonSources.getOrDefault(id, seasonSources.get(item));
        if (overlay != null) chain.add("seasons " + overlay);
        return List.copyOf(chain);
    }

    /** Known IDs even when an overlay disabled or replaced the item. */
    public Set<String> knownIds(String query) {
        Set<String> ids = new LinkedHashSet<>(itemHistory.getOrDefault(query, Set.of()));
        if (sources.containsKey(query) || disabledIds.contains(query)) ids.add(query);
        for (var def : goods.values()) if (def.id().equals(query) || def.itemId().equals(query)) ids.add(def.id());
        for (var def : MneraRegistryApi.getRegisteredTradeGoods()) {
            if (def.id().equals(query) || def.itemId().equals(query)) ids.add(def.id());
        }
        return ids;
    }

    /** Tag rules used by this catalog, including isolated test registries. */
    public TagGoodsRegistry rules() { return effectiveTagGoodsRegistry(); }


    /**
     * Overrides the {@link TagGoodsRegistry} used for tag-batch expansion
     * (null delegates to {@link TagGoodsRegistry#global()}).
     */
    public GoodsCatalog setTagGoodsRegistry(TagGoodsRegistry registry) {
        this.instanceTagGoodsRegistry = registry;
        return this;
    }

    private TagGoodsRegistry effectiveTagGoodsRegistry() {
        return instanceTagGoodsRegistry != null ? instanceTagGoodsRegistry : TagGoodsRegistry.global();
    }

    /**
     * Creates an empty catalog. Use {@link #createDefault()} for the complete built-in catalog.
     */
    public GoodsCatalog() {
    }

    private Predicate<String> loaded = ignored -> false;

    /** Creates the default catalog without optional pricing variants. */
    public static GoodsCatalog createDefault() {
        return createDefault(ignored -> false);
    }

    /** Loads the same definitions shipped to every platform, resolving installed-mod variants. */
    public static GoodsCatalog createDefault(Predicate<String> modLoaded) {
        GoodsCatalog catalog = new GoodsCatalog();
        catalog.loaded = Objects.requireNonNull(modLoaded);
        catalog.registerBuiltInDefaults();
        return catalog;
    }

    private static final class Defaults {
        private static final List<Object> ENTRIES = readCatalog();

        private static List<Object> readCatalog() {
            try (var stream = GoodsCatalog.class.getResourceAsStream("catalog.json")) {
                if (stream == null) {
                    throw new IllegalStateException("Missing generated default trade catalog");
                }
                return List.copyOf(JsonLite.asArray(JsonLite.parse(
                        new String(stream.readAllBytes(), StandardCharsets.UTF_8))));
            } catch (IOException ex) {
                throw new IllegalStateException("Cannot load default trade catalog", ex);
            }
        }
    }

    /** Restores the built-in layer while leaving higher priority overrides in place. */
    public void registerBuiltInDefaults() {
        for (Object entry : Defaults.ENTRIES) {
            TradeGood good = parseGood(JsonLite.asObject(entry));
            goods.put(good.id(), good);
        }
    }

    private TradeGood parseGood(Map<String, Object> map) {
        Map<String, Object> variants = JsonLite.asObject(map.get("whenModLoaded"));
        if (variants == null) {
            return TradeGood.fromDataMap(map);
        }
        Map<String, Object> resolved = new LinkedHashMap<>(GoodsInput.expand(map));
        resolved.remove("price");
        resolved.remove("direction");
        variants.forEach((mod, fields) -> {
            if (loaded.test(mod)) {
                Map<String, Object> override = JsonLite.asObject(fields);
                if (override == null) throw new IllegalArgumentException("Invalid whenModLoaded entry for " + mod);
                var changes = GoodsInput.expand(override);
                resolved.putAll(changes);
                resolved.remove("price");
                resolved.remove("direction");
                if (changes.containsKey("buyable")) resolved.remove("isBuyableByVillage");
                if (changes.containsKey("sellable")) resolved.remove("isSellableByVillage");
                if (changes.containsKey("item")) resolved.remove("itemId");
                if (changes.containsKey("tag")) resolved.remove("optionalTag");
            }
        });
        return TradeGood.fromDataMap(resolved);
    }

    /**
     * Registers or replaces a {@link TradeGood} in this catalog's datapack/config override layer
     * (higher precedence than built-in and SPI/API defaults).
     *
     * @param good trade good to register
     */
    public void register(TradeGood good) {
        Objects.requireNonNull(good, "good must not be null");
        register(good, "GoodsCatalog.register");
    }

    private void register(TradeGood good, String source) {
        disabledIds.remove(good.id());
        dataOverrides.put(good.id(), good);
        sources.computeIfAbsent(good.id(), k -> new ArrayList<>()).add(source);
        itemHistory.computeIfAbsent(good.itemId(), k -> new LinkedHashSet<>()).add(good.id());
    }

    /**
     * Removes or suppresses a good by ID across built-in, SPI/API, and datapack/config layers.
     *
     * @param goodId catalog ID
     * @return {@code true} if removed
     */
    public boolean unregister(String goodId) {
        if (goodId == null) {
            return false;
        }
        return unregister(goodId, "GoodsCatalog.unregister");
    }

    private boolean unregister(String goodId, String source) {
        boolean existed = direct(goodId) != null;
        disabledIds.add(goodId);
        sources.computeIfAbsent(goodId, k -> new ArrayList<>()).add(source + " (disabled)");
        return existed;
    }

    private Map<String, TradeGood> effectiveGoodsMap() {
        Map<String, TradeGood> merged = new LinkedHashMap<>(goods);
        for (TradeGood apiGood : MneraRegistryApi.getRegisteredTradeGoods()) {
            merged.put(apiGood.id(), apiGood);
        }
        merged.putAll(dataOverrides);
        for (String disabled : disabledIds) {
            merged.remove(disabled);
        }
        if (!seasonOverlayByKey.isEmpty()) {
            for (Map.Entry<String, TradeGood> entry : new ArrayList<>(merged.entrySet())) {
                TradeGood g = entry.getValue();
                Set<Season> overlay = seasonOverlayByKey.get(g.id());
                if (overlay == null) {
                    overlay = seasonOverlayByKey.get(g.itemId());
                }
                if (overlay != null) {
                    merged.put(entry.getKey(), g.withHarvestSeasons(overlay));
                }
            }
        }
        return merged;
    }

    /**
     * Looks up a good by its catalog ID across built-in, SPI/API, datapack, and config layers
     * ({@code built-in < SPI/API < datapack < config}).
     *
     * @param goodId catalog ID
     * @return optional trade good
     */
    public Optional<TradeGood> getById(String goodId) {
        if (goodId == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(effectiveGoodsMap().get(goodId));
    }

    /**
     * Finds the first good matching the given item registry ID across built-in, SPI/API,
     * datapack, and config layers.
     *
     * @param itemId item registry ID
     * @return optional trade good
     */
    public Optional<TradeGood> findByItemId(String itemId) {
        if (itemId == null || itemId.isBlank()) {
            return Optional.empty();
        }
        String norm = itemId.trim().toLowerCase(Locale.ROOT);
        for (TradeGood good : effectiveGoodsMap().values()) {
            if (good.itemId().equals(norm)) {
                return Optional.of(good);
            }
        }
        return Optional.empty();
    }

    /**
     * Resolves the best matching {@link TradeGood} for an active order, checking catalog ID
     * ({@code goodId}) first before falling back to {@code itemId}.
     *
     * @param goodId optional catalog ID
     * @param itemId item registry ID
     * @param preferBuyable {@code true} for village buy orders, {@code false} for village sell orders
     * @return optional matching trade good
     */
    public Optional<TradeGood> findOrderGood(String goodId, String itemId, boolean preferBuyable) {
        Map<String, TradeGood> effective = effectiveGoodsMap();
        if (goodId != null && !goodId.isBlank()) {
            TradeGood direct = effective.get(goodId.trim());
            if (direct != null) {
                return Optional.of(direct);
            }
            TagGoodsRule rule = ruleFor(goodId, itemId);
            if (rule != null && !rule.isExcluded(itemId)) return Optional.of(rule.expandForItem(itemId));
        }
        if (itemId == null || itemId.isBlank()) {
            return Optional.empty();
        }
        String norm = itemId.trim().toLowerCase(Locale.ROOT);
        TradeGood fallback = null;
        for (TradeGood good : effective.values()) {
            if (!good.itemId().equals(norm)) {
                continue;
            }
            if (preferBuyable ? good.isBuyableByVillage() : good.isSellableByVillage()) {
                return Optional.of(good);
            }
            if (fallback == null) {
                fallback = good;
            }
        }
        return Optional.ofNullable(fallback);
    }

    /**
     * Returns all goods across built-in, SPI/API, datapack, and config layers (unfiltered).
     *
     * @return unmodifiable list of all goods
     */
    public List<TradeGood> allGoods() {
        return Collections.unmodifiableList(new ArrayList<>(effectiveGoodsMap().values()));
    }

    /**
     * Returns all goods whose item exists in the live Minecraft registry.
     * Automatically includes any custom goods registered via {@link com.monetera.mnera.api.MneraRegistryApi}.
     *
     * @param itemExists predicate checking {@code BuiltInRegistries.ITEM.containsKey(...)} (must not be {@code null})
     * @return unmodifiable list of live goods
     */
    public List<TradeGood> getAvailableGoods(Predicate<String> itemExists) {
        return getAvailableGoods(itemExists, null);
    }

    /**
     * Returns all goods whose item exists in the live Minecraft registry AND whose
     * optional {@code requiredModId} is loaded (when {@code modLoaded} is provided).
     *
     * @param itemExists predicate returning {@code true} if an item ID exists in the registry
     * @param modLoaded optional predicate returning {@code true} if a mod ID is loaded
     * @return unmodifiable list of active goods
     */
    public List<TradeGood> getAvailableGoods(Predicate<String> itemExists, Predicate<String> modLoaded) {
        return getAvailableGoods(itemExists, modLoaded, null);
    }

    /**
     * Returns all goods available in the live runtime registry.
     *
     * <p>Pass 1 includes every good whose concrete {@link TradeGood#itemId()} is registered and
     * whose {@link TradeGood#requiredModId()} (if set) is loaded. When {@code firstTagItemResolver}
     * is provided, Pass 2 additionally activates goods carrying a non-blank {@link TradeGood#optionalTag()}
     * whose primary provider mod is absent, substituting the first registered item belonging to that
     * tag as the display/trade item ID (while deduplicating overlapping tag+direction roles).
     *
     * @param itemExists predicate returning {@code true} if an item ID exists in the registry
     * @param modLoaded optional predicate returning {@code true} if a mod ID is loaded
     * @param firstTagItemResolver optional resolver mapping a tag spec (e.g. {@code "#ingots/tin"})
     *                             to the first registered item ID in that tag
     * @return unmodifiable list of active goods
     */
    public List<TradeGood> getAvailableGoods(
            Predicate<String> itemExists,
            Predicate<String> modLoaded,
            Function<String, Optional<String>> firstTagItemResolver) {
        return getAvailableGoods(itemExists, modLoaded, firstTagItemResolver, null);
    }

    /**
     * Returns all goods available in the live runtime registry, including Pass 1 exact items,
     * Pass 2 optional-tag fallback activations, and Pass 3 {@link TagGoodsRegistry} batch rules
     * when {@code allTagMembersResolver} is supplied.
     *
     * @param itemExists predicate returning {@code true} if an item ID exists in the registry
     * @param modLoaded optional predicate returning {@code true} if a mod ID is loaded
     * @param firstTagItemResolver optional resolver mapping a tag spec to its first registered item
     * @param allTagMembersResolver optional resolver mapping a tag ID (without {@code '#'}) to all member item IDs
     * @return unmodifiable list of active goods
     */
    public List<TradeGood> getAvailableGoods(
            Predicate<String> itemExists,
            Predicate<String> modLoaded,
            Function<String, Optional<String>> firstTagItemResolver,
            Function<String, Collection<String>> allTagMembersResolver) {
        Objects.requireNonNull(itemExists, "itemExists predicate must not be null");
        Map<String, TradeGood> merged = effectiveGoodsMap();

        List<TradeGood> available = new ArrayList<>();
        Set<String> coveredGoodIds = new HashSet<>();
        Set<String> coveredTagRoles = new HashSet<>();
        Set<String> coveredItemIds = new HashSet<>();

        // Pass 1: exact item exists and requiredModId (if any) is loaded
        for (TradeGood good : merged.values()) {
            if (good.requiredModId() != null && modLoaded != null && !modLoaded.test(good.requiredModId())) {
                continue;
            }
            if (itemExists.test(good.itemId())) {
                good = withInferredTag(good);
                available.add(good);
                coveredGoodIds.add(good.id());
                coveredItemIds.add(good.itemId());
                recordTagRoles(coveredTagRoles, good);
            }
        }

        // Pass 2: tag-backed fallback activation when primary provider mod is absent
        if (firstTagItemResolver != null) {
            for (TradeGood good : merged.values()) {
                if (coveredGoodIds.contains(good.id())) {
                    continue;
                }
                String optTag = good.optionalTag();
                if (optTag == null || optTag.isBlank()) {
                    continue;
                }
                String tagKey = canonicalTagRoleKey(optTag);
                boolean needsBuy = good.isBuyableByVillage() && !coveredTagRoles.contains("B:" + tagKey);
                boolean needsSell = good.isSellableByVillage() && !coveredTagRoles.contains("S:" + tagKey);
                if (!needsBuy && !needsSell) {
                    continue;
                }
                Optional<String> resolvedOpt = firstTagItemResolver.apply(optTag);
                if (resolvedOpt == null || resolvedOpt.isEmpty()) {
                    continue;
                }
                String resolvedId = resolvedOpt.get().trim().toLowerCase(Locale.ROOT);
                if (resolvedId.isEmpty() || !itemExists.test(resolvedId)) {
                    continue;
                }
                TradeGood adapted = resolvedId.equals(good.itemId()) ? good : good.withItemId(resolvedId);
                available.add(adapted);
                coveredGoodIds.add(good.id());
                coveredItemIds.add(adapted.itemId());
                recordTagRoles(coveredTagRoles, adapted);
            }
        }

        // Pass 3: tag-level batch goods rules (e.g. #c:foods/meal)
        if (allTagMembersResolver != null) {
            for (TradeGood expanded : effectiveTagGoodsRegistry().expand(allTagMembersResolver, coveredItemIds)) {
                if (!disabledIds.contains(expanded.id()) && !merged.containsKey(expanded.id())
                        && itemExists.test(expanded.itemId()) && coveredGoodIds.add(expanded.id())) {
                    available.add(expanded);
                }
            }
        }
        return Collections.unmodifiableList(available);
    }

    private static void recordTagRoles(Set<String> coveredTagRoles, TradeGood good) {
        String optTag = good.optionalTag();
        if (optTag == null || optTag.isBlank()) {
            return;
        }
        String key = canonicalTagRoleKey(optTag);
        if (good.isBuyableByVillage()) {
            coveredTagRoles.add("B:" + key);
        }
        if (good.isSellableByVillage()) {
            coveredTagRoles.add("S:" + key);
        }
    }

    private static String canonicalTagRoleKey(String tagSpec) {
        return CommonTagAliases.displayTagLabel(tagSpec, false);
    }

    /**
     * Merges trade goods from datapack or external config JSON.
     * Supports single good object, {@code { "replace": bool, "goods": [...] }}, or top-level array {@code [...]}.
     * Entries with {@code "disabled": true} or {@code "remove": true} unregister that ID.
     *
     * @param json JSON text
     * @return number of entries processed
     */
    public int mergeFromJson(String json) {
        return mergeFromJson(json, "datapack");
    }

    /** Applies one complete file after validating it and records its resource name. */
    public int mergeFromJson(String json, String source) {
        var batch = GoodsInput.parse(json, "goods", this::parseGood, TradeGood::id);
        if (batch.replace()) {
            for (TradeGood entry : effectiveGoodsMap().values()) {
                unregister(entry.id(), source + " (replace)");
            }
        }
        int count = 0;
        for (var entry : batch.entries()) {
            if (entry.value() != null) {
                register(entry.value(), source);
                count++;
            } else if (unregister(entry.id(), source)) count++;
        }
        return count;
    }

    /**
     * Merges a seasonal harvest overlay JSON (such as {@code data/<ns>/mnera/seasons/*.json})
     * mapping item IDs to harvest season lists:
     * {@code { "seasons": { "minecraft:wheat": ["SPRING", "SUMMER"] } }} or flat
     * {@code { "minecraft:wheat": ["SPRING", "SUMMER"] }}.
     *
     * @param json season overlay JSON text
     * @return number of catalog goods updated
     */
    public int mergeSeasonsOverlayJson(String json) {
        return mergeSeasonsOverlayJson(json, "datapack");
    }

    /** Tracks the winning season override separately from the price and direction. */
    public int mergeSeasonsOverlayJson(String json, String source) {
        Map<String, Object> root = JsonLite.parseObject(json);
        Map<String, Object> entries = root.containsKey("seasons")
                ? JsonLite.asObject(root.get("seasons"))
                : root;
        if (entries == null) {
            return 0;
        }
        int updated = 0;
        for (Map.Entry<String, Object> entry : entries.entrySet()) {
            String key = entry.getKey();
            if (key.startsWith("_")) {
                continue;
            }
            List<Object> rawSeasons = JsonLite.asArray(entry.getValue());
            if (rawSeasons == null) {
                continue;
            }
            Set<Season> seasonSet = EnumSet.noneOf(Season.class);
            for (Object sObj : rawSeasons) {
                if (sObj instanceof String) {
                    String s = (String) sObj;
                    if ("ALL".equalsIgnoreCase(s)) {
                        seasonSet.addAll(Season.allFourSeasons());
                    } else {
                        Season parsed = Season.parse(s);
                        if (parsed.isActive()) {
                            seasonSet.add(parsed);
                        }
                    }
                }
            }
            String normItem = key.trim().toLowerCase(Locale.ROOT);
            seasonSources.put(normItem, source);
            seasonSources.put(key, source);
            seasonOverlayByKey.put(normItem, EnumSet.copyOf(seasonSet.isEmpty() ? EnumSet.noneOf(Season.class) : seasonSet));
            if (!key.equals(normItem)) {
                seasonOverlayByKey.put(key, EnumSet.copyOf(seasonSet.isEmpty() ? EnumSet.noneOf(Season.class) : seasonSet));
            }
            for (Map.Entry<String, TradeGood> goodEntry : new ArrayList<>(effectiveGoodsMap().entrySet())) {
                TradeGood existing = goodEntry.getValue();
                if (existing.itemId().equals(normItem) || existing.id().equals(key)) {
                    updated++;
                }
            }
        }
        return updated;
    }

    /**
     * Loads and merges {@code config/mnera/custom_goods.json}, optionally creating a clean starter file.
     *
     * @param path file path
     * @param createTemplateIfMissing whether to write a starter template if absent
     * @return number of goods applied
     * @throws IOException if I/O fails
     */
    public int loadExternalConfig(Path path, boolean createTemplateIfMissing) throws IOException {
        if (!Files.exists(path)) {
            if (createTemplateIfMissing) {
                Path parent = path.getParent();
                if (parent != null) {
                    Files.createDirectories(parent);
                }
                Files.writeString(path, defaultCustomConfigTemplate() + "\n", StandardCharsets.UTF_8);
            }
            return 0;
        }
        return mergeFromJson(Files.readString(path, StandardCharsets.UTF_8), "config/mnera/" + path.getFileName());
    }

    /**
     * Returns a starter JSON template for {@code config/mnera/custom_goods.json}.
     *
     * @return pretty-printed JSON template
     */
    public static String defaultCustomConfigTemplate() {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("_comment", "Add or override village trade goods below. Set 'disabled': true on an existing id to remove it.");
        root.put("replace", false);
        root.put("goods", Collections.emptyList());
        return JsonLite.toPrettyJson(root);
    }

    /**
     * Serializes the entire catalog to pretty-printed JSON.
     *
     * @return JSON text
     */
    public String toJson() {
        Map<String, Object> root = new LinkedHashMap<>();
        Map<String, TradeGood> effective = effectiveGoodsMap();
        List<Map<String, Object>> list = new ArrayList<>(effective.size());
        for (TradeGood good : effective.values()) {
            list.add(good.toDataMap());
        }
        root.put("goods", list);
        return JsonLite.toPrettyJson(root);
    }
}
