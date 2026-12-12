package com.monetera.mnera.api.commerce;

import com.monetera.mnera.core.CommonTagAliases;
import com.monetera.mnera.core.DeliveryTags;
import com.monetera.mnera.core.GoodsInput;
import com.monetera.mnera.core.IndustrialTier;
import com.monetera.mnera.core.JsonLite;
import com.monetera.mnera.core.Season;
import com.monetera.mnera.core.TradeGood;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Tag-level batch pricing rule expanding every registered item belonging to a Minecraft/common
 * item tag (such as {@code "#c:foods/meal"}, {@code "#crops/grain"}, or {@code "#building_blocks"})
 * into concrete {@link TradeGood} catalog entries without hand-writing hundreds of JSON files.
 */
public final class TagGoodsRule {

    private final String ruleId;
    private final String tagSpec;
    private final String categoryId;
    private final long basePrice;
    private final int minLevel;
    private final int maxLevel;
    private final IndustrialTier industrialTierRequired;
    private final Set<Season> harvestSeasons;
    private final Set<String> biomeAffinities;
    private final boolean biomeExclusive;
    private final Set<String> demandBiomes;
    private final Set<Season> demandSeasons;
    private final boolean sellableByVillage;
    private final boolean buyableByVillage;
    private final int baseMinQty;
    private final int baseMaxQty;
    private final Set<String> excludeItemIds;
    private final boolean skipIfItemAlreadyInCatalog;
    private final boolean longTerm;
    private final int weeklyLimit;
    private final boolean interchangeable;

    private TagGoodsRule(Builder b) {
        if (b.ruleId == null || b.ruleId.isBlank()) {
            throw new IllegalArgumentException("TagGoodsRule ruleId must not be blank");
        }
        if (b.tagSpec == null || b.tagSpec.isBlank()) {
            throw new IllegalArgumentException("TagGoodsRule tagSpec must not be blank: " + b.ruleId);
        }
        if (b.basePrice <= 0L) {
            throw new IllegalArgumentException("TagGoodsRule basePrice must be > 0: " + b.ruleId);
        }
        if (b.minLevel < 1 || b.maxLevel < b.minLevel) {
            throw new IllegalArgumentException("TagGoodsRule level range invalid: " + b.minLevel + ".." + b.maxLevel);
        }
        if (b.baseMinQty < 1 || b.baseMaxQty < b.baseMinQty) {
            throw new IllegalArgumentException("TagGoodsRule quantity range invalid: " + b.baseMinQty + ".." + b.baseMaxQty);
        }
        this.ruleId = b.ruleId.trim().toLowerCase(Locale.ROOT);
        this.tagSpec = CommonTagAliases.normalizeTagSpec(b.tagSpec);
        this.categoryId = CategorySpec.normalizeCategoryId(b.categoryId);
        this.basePrice = b.basePrice;
        this.minLevel = b.minLevel;
        this.maxLevel = b.maxLevel;
        this.industrialTierRequired = b.industrialTierRequired == null ? IndustrialTier.TIER_0 : b.industrialTierRequired;
        this.harvestSeasons = freezeSeasons(b.harvestSeasons);
        this.biomeAffinities = freezeLowerSet(b.biomeAffinities);
        this.biomeExclusive = b.biomeExclusive;
        this.demandBiomes = freezeLowerSet(b.demandBiomes);
        this.demandSeasons = freezeSeasons(b.demandSeasons);
        this.sellableByVillage = b.sellableByVillage;
        this.buyableByVillage = b.buyableByVillage;
        this.baseMinQty = b.baseMinQty;
        this.baseMaxQty = b.baseMaxQty;
        this.excludeItemIds = freezeLowerSet(b.excludeItemIds);
        this.skipIfItemAlreadyInCatalog = b.skipIfItemAlreadyInCatalog;
        this.longTerm = b.longTerm;
        this.weeklyLimit = Math.max(1, b.weeklyLimit);
        this.interchangeable = b.interchangeable == null
                ? DeliveryTags.interchangeableByDefault(tagSpec) : b.interchangeable;
    }

    private static Set<Season> freezeSeasons(Collection<Season> src) {
        EnumSet<Season> set = EnumSet.noneOf(Season.class);
        if (src != null) {
            for (Season s : src) {
                if (s != null && s.isActive()) {
                    set.add(s);
                }
            }
        }
        return Collections.unmodifiableSet(set);
    }

    private static Set<String> freezeLowerSet(Collection<String> src) {
        Set<String> set = new LinkedHashSet<>();
        if (src != null) {
            for (String s : src) {
                if (s != null && !s.isBlank()) {
                    set.add(s.trim().toLowerCase(Locale.ROOT));
                }
            }
        }
        return Collections.unmodifiableSet(set);
    }

    /** Creates a fluent builder for a {@link TagGoodsRule}. */
    public static Builder builder(String ruleId, String tagSpec, String categoryId, long basePrice) {
        return new Builder(ruleId, tagSpec, categoryId, basePrice);
    }

    /** @return unique lowercase rule identifier */
    public String ruleId() {
        return ruleId;
    }

    /** @return normalized tag spec with leading {@code '#'} */
    public String tagSpec() {
        return tagSpec;
    }

    /** @return open namespaced category ID */
    public String categoryId() {
        return categoryId;
    }

    /** @return base reference price in UC */
    public long basePrice() {
        return basePrice;
    }

    public int minLevel() {
        return minLevel;
    }

    public int maxLevel() {
        return maxLevel;
    }

    public IndustrialTier industrialTierRequired() {
        return industrialTierRequired;
    }

    public Set<Season> harvestSeasons() {
        return harvestSeasons;
    }

    public Set<String> biomeAffinities() {
        return biomeAffinities;
    }

    public boolean isBiomeExclusive() {
        return biomeExclusive;
    }

    public Set<String> demandBiomes() {
        return demandBiomes;
    }

    public Set<Season> demandSeasons() {
        return demandSeasons;
    }

    public boolean isSellableByVillage() {
        return sellableByVillage;
    }

    public boolean isBuyableByVillage() {
        return buyableByVillage;
    }

    public int baseMinQty() {
        return baseMinQty;
    }

    public int baseMaxQty() {
        return baseMaxQty;
    }

    /** Whether the expanded goods can join the permanent offers. */
    public boolean longTerm() { return longTerm; }

    /** Per-order cap after all demand scaling. */
    public int weeklyLimit() { return weeklyLimit; }

    /** Whether unexcluded members share a single order and quota. */
    public boolean interchangeable() { return interchangeable; }

    /** Stable expanded identifier used by persisted orders and the inspector. */
    public String entryId(String itemId) {
        return ruleId + "/" + itemId.replace(':', '_');
    }

    /** @return normalized item IDs excluded from expansion */
    public Set<String> excludeItemIds() {
        return excludeItemIds;
    }

    /** @return {@code true} if explicit catalog entries take precedence over this tag rule */
    public boolean skipIfItemAlreadyInCatalog() {
        return skipIfItemAlreadyInCatalog;
    }

    /**
     * Checks whether {@code itemId} is explicitly excluded by {@link #excludeItemIds()}.
     */
    public boolean isExcluded(String itemId) {
        return itemId == null || itemId.isBlank()
                || excludeItemIds.contains(itemId.trim().toLowerCase(Locale.ROOT));
    }

    /**
     * Materializes a concrete {@link TradeGood} for {@code itemId} using this rule's pricing and
     * market metadata.
     *
     * @param itemId concrete item registry ID discovered in {@link #tagSpec()}
     * @return generated {@link TradeGood}
     */
    public TradeGood expandForItem(String itemId) {
        String normItem = Objects.requireNonNull(itemId, "itemId").trim().toLowerCase(Locale.ROOT);
        return TradeGood.builder(entryId(normItem), normItem, categoryId, basePrice)
                .longTerm(longTerm).weeklyLimit(weeklyLimit)
                .interchangeable(interchangeable).optionalTag(interchangeable ? tagSpec : null)
                .levelRange(minLevel, maxLevel)
                .industrialTier(industrialTierRequired)
                .harvestSeasons(harvestSeasons)
                .biomeAffinities(biomeAffinities)
                .biomeExclusive(biomeExclusive)
                .demandBiomes(demandBiomes)
                .demandSeasons(demandSeasons)
                .sellable(sellableByVillage)
                .buyable(buyableByVillage)
                .quantityRange(baseMinQty, baseMaxQty)
                .build();
    }

    /** Serializes this rule to a JSON-compatible map. */
    public Map<String, Object> toDataMap() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", ruleId);
        map.put("tag", tagSpec);
        map.put("longTerm", longTerm);
        map.put("interchangeable", interchangeable);
        if (weeklyLimit != Integer.MAX_VALUE) map.put("weeklyLimit", weeklyLimit);
        map.put("category", categoryId);
        map.put("basePrice", basePrice);
        map.put("minLevel", minLevel);
        map.put("maxLevel", maxLevel);
        map.put("industrialTierRequired", industrialTierRequired.name());
        if (!harvestSeasons.isEmpty()) {
            List<String> s = new ArrayList<>();
            for (Season season : harvestSeasons) {
                s.add(season.name());
            }
            map.put("harvestSeasons", s);
        }
        if (!biomeAffinities.isEmpty()) {
            map.put("biomeAffinities", new ArrayList<>(biomeAffinities));
        }
        if (biomeExclusive) {
            map.put("biomeExclusive", true);
        }
        if (!demandBiomes.isEmpty()) {
            map.put("demandBiomes", new ArrayList<>(demandBiomes));
        }
        if (!demandSeasons.isEmpty()) {
            List<String> ds = new ArrayList<>();
            for (Season season : demandSeasons) {
                ds.add(season.name());
            }
            map.put("demandSeasons", ds);
        }
        map.put("isSellableByVillage", sellableByVillage);
        map.put("isBuyableByVillage", buyableByVillage);
        map.put("baseMinQty", baseMinQty);
        map.put("baseMaxQty", baseMaxQty);
        if (!excludeItemIds.isEmpty()) {
            map.put("excludeItems", new ArrayList<>(excludeItemIds));
        }
        map.put("skipIfItemAlreadyInCatalog", skipIfItemAlreadyInCatalog);
        return map;
    }

    /** Parses a {@link TagGoodsRule} from a datapack/config JSON map. */
    public static TagGoodsRule fromDataMap(Map<String, Object> map) {
        map = GoodsInput.expand(Objects.requireNonNull(map, "TagGoodsRule map must not be null"));
        String tag = JsonLite.getString(map, "tag", JsonLite.getString(map, "tagSpec", null));
        String id = JsonLite.getString(map, "id", JsonLite.getString(map, "ruleId", tag));
        if (id == null || id.isBlank() || tag == null || tag.isBlank()) {
            throw new IllegalArgumentException("TagGoodsRule requires 'id' and 'tag'");
        }
        String category = JsonLite.getString(map, "category", JsonLite.getString(map, "categoryId", "mnera:agriculture"));
        long basePrice = Math.max(1L, JsonLite.getLong(map, "basePrice", 10L));
        int minLevel = Math.max(1, JsonLite.getInt(map, "minLevel", 1));
        int maxLevel = Math.max(minLevel, JsonLite.getInt(map, "maxLevel", 10));

        Object tierObj = map.containsKey("industrialTierRequired")
                ? map.get("industrialTierRequired")
                : map.get("industrialTier");
        IndustrialTier tier = IndustrialTier.TIER_0;
        if (tierObj instanceof Number) {
            tier = IndustrialTier.fromLevel(((Number) tierObj).intValue());
        } else if (tierObj instanceof String) {
            tier = IndustrialTier.parse((String) tierObj);
        }

        List<Season> seasons = parseSeasonList(map, map.containsKey("harvestSeasons") ? "harvestSeasons" : "seasons");
        List<String> biomes = JsonLite.getStringList(map, map.containsKey("biomeAffinities") ? "biomeAffinities" : "biomes");
        boolean biomeExclusive = JsonLite.getBoolean(map, "biomeExclusive", false);
        List<String> demandBiomes = JsonLite.getStringList(map, "demandBiomes");
        List<Season> demandSeasons = parseSeasonList(map, "demandSeasons");

        boolean sellable = map.containsKey("isSellableByVillage")
                ? JsonLite.getBoolean(map, "isSellableByVillage", false)
                : JsonLite.getBoolean(map, "sellable", false);
        boolean buyable = map.containsKey("isBuyableByVillage")
                ? JsonLite.getBoolean(map, "isBuyableByVillage", true)
                : JsonLite.getBoolean(map, "buyable", true);
        int minQty = Math.max(1, JsonLite.getInt(map, "baseMinQty", JsonLite.getInt(map, "minQty", 4)));
        int maxQty = Math.max(minQty, JsonLite.getInt(map, "baseMaxQty", JsonLite.getInt(map, "maxQty", Math.max(minQty, 16))));
        List<String> excludes = JsonLite.getStringList(map, map.containsKey("excludeItemIds")
                ? "excludeItemIds" : map.containsKey("excludeItems") ? "excludeItems" : "exclude");
        boolean skipExisting = JsonLite.getBoolean(map, "skipIfItemAlreadyInCatalog", true);

        return builder(id, tag, category, basePrice)
                .longTerm(JsonLite.getBoolean(map, "longTerm", false))
                .weeklyLimit(JsonLite.getInt(map, "weeklyLimit", Integer.MAX_VALUE))
                .interchangeable(JsonLite.getBoolean(map, "interchangeable", DeliveryTags.interchangeableByDefault(tag)))
                .levelRange(minLevel, maxLevel)
                .industrialTier(tier)
                .harvestSeasons(seasons)
                .biomeAffinities(biomes)
                .biomeExclusive(biomeExclusive)
                .demandBiomes(demandBiomes)
                .demandSeasons(demandSeasons)
                .sellable(sellable)
                .buyable(buyable)
                .quantityRange(minQty, maxQty)
                .excludeItems(excludes)
                .skipIfItemAlreadyInCatalog(skipExisting)
                .build();
    }

    private static List<Season> parseSeasonList(Map<String, Object> map, String key) {
        List<Season> out = new ArrayList<>();
        for (String s : JsonLite.getStringList(map, key)) {
            if ("ALL".equalsIgnoreCase(s)) {
                out.addAll(Season.allFourSeasons());
            } else {
                Season parsed = Season.parse(s);
                if (parsed.isActive()) {
                    out.add(parsed);
                }
            }
        }
        return out;
    }

    /** Fluent builder for {@link TagGoodsRule}. */
    public static final class Builder {
        private final String ruleId;
        private final String tagSpec;
        private final String categoryId;
        private final long basePrice;
        private int minLevel = 1;
        private int maxLevel = 10;
        private IndustrialTier industrialTierRequired = IndustrialTier.TIER_0;
        private Collection<Season> harvestSeasons = Collections.emptyList();
        private Collection<String> biomeAffinities = Collections.emptyList();
        private boolean biomeExclusive = false;
        private Collection<String> demandBiomes = Collections.emptyList();
        private Collection<Season> demandSeasons = Collections.emptyList();
        private boolean sellableByVillage = false;
        private boolean buyableByVillage = true;
        private int baseMinQty = 4;
        private int baseMaxQty = 16;
        private Collection<String> excludeItemIds = Collections.emptyList();
        private boolean skipIfItemAlreadyInCatalog = true;
        private boolean longTerm;
        private int weeklyLimit = Integer.MAX_VALUE;
        private Boolean interchangeable;

        /** Permits long-term contracts under the same conditions as explicit goods. */
        public Builder longTerm(boolean value) { longTerm = value; return this; }

        /** Sets the weekly limit for each effective order. */
        public Builder weeklyLimit(int value) { weeklyLimit = value; return this; }

        /** Overrides the safe default for broad or narrowly defined tags. */
        public Builder interchangeable(boolean value) { interchangeable = value; return this; }

        Builder(String ruleId, String tagSpec, String categoryId, long basePrice) {
            this.ruleId = ruleId;
            this.tagSpec = tagSpec;
            this.categoryId = categoryId;
            this.basePrice = basePrice;
        }

        public Builder levelRange(int min, int max) {
            this.minLevel = min;
            this.maxLevel = max;
            return this;
        }

        public Builder industrialTier(IndustrialTier tier) {
            this.industrialTierRequired = tier;
            return this;
        }

        public Builder harvestSeasons(Collection<Season> seasons) {
            this.harvestSeasons = seasons;
            return this;
        }

        public Builder biomeAffinities(Collection<String> biomes) {
            this.biomeAffinities = biomes;
            return this;
        }

        public Builder biomeExclusive(boolean exclusive) {
            this.biomeExclusive = exclusive;
            return this;
        }

        public Builder demandBiomes(Collection<String> biomes) {
            this.demandBiomes = biomes;
            return this;
        }

        public Builder demandSeasons(Collection<Season> seasons) {
            this.demandSeasons = seasons;
            return this;
        }

        public Builder sellable(boolean sellable) {
            this.sellableByVillage = sellable;
            return this;
        }

        public Builder buyable(boolean buyable) {
            this.buyableByVillage = buyable;
            return this;
        }

        public Builder quantityRange(int min, int max) {
            this.baseMinQty = min;
            this.baseMaxQty = max;
            return this;
        }

        public Builder excludeItems(Collection<String> excludes) {
            this.excludeItemIds = excludes;
            return this;
        }

        public Builder skipIfItemAlreadyInCatalog(boolean skip) {
            this.skipIfItemAlreadyInCatalog = skip;
            return this;
        }

        public TagGoodsRule build() {
            return new TagGoodsRule(this);
        }
    }
}
