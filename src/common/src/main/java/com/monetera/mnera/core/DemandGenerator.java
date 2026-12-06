package com.monetera.mnera.core;

import com.monetera.mnera.api.commerce.CategorySpec;
import com.monetera.mnera.api.commerce.GoodsCategoryRegistry;
import com.monetera.mnera.api.commerce.OrderExtensionRegistry;
import com.monetera.mnera.api.commerce.OrderSource;
import com.monetera.mnera.api.commerce.OrderWeightModifier;
import com.monetera.mnera.api.market.MacroEventRegistry;
import com.monetera.mnera.village.VillageEmploymentStats;
import com.monetera.mnera.village.VillageLevelTable;
import com.monetera.mnera.village.WorkplaceCatalog;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Dynamic village trade order generator dynamically consuming {@link VillageLevelTable},
 * player/company {@link IndustrialTier} &amp; milestone gating, {@link MacroEconomyEngine}
 * composable pricing, {@link MacroEventRegistry} market shocks, {@link GoodsCategoryRegistry}
 * open categories, {@link OrderWeightModifier} &amp; {@link OrderSource} SPI extensions,
 * biome specialties, runtime item-registry existence filtering, and cross-season agricultural arbitrage.
 */
public final class DemandGenerator {

    private static final double PROFESSION_WEIGHT_STEP = 0.12;
    private static final double MAX_PROFESSION_WEIGHT_MULT = 1.40;
    private static final WorkplaceCatalog DEFAULT_WORKPLACES = WorkplaceCatalog.createDefault();

    /**
     * Legacy side enum retained for source compatibility; prefer canonical
     * {@link com.monetera.mnera.village.OrderSide}.
     */
    @Deprecated(since = "3.0.0")
    public enum OrderSide {
        /** Village sells goods to player (player pays UC, receives items in Outbound zone). */
        VILLAGE_SELLS,
        /** Village buys goods from player (player delivers items to Inbound zone, receives UC). */
        VILLAGE_BUYS;

        /** @return canonical {@link com.monetera.mnera.village.OrderSide} equivalent */
        public com.monetera.mnera.village.OrderSide toVillageOrderSide() {
            return this == VILLAGE_SELLS
                    ? com.monetera.mnera.village.OrderSide.VILLAGE_SELLS
                    : com.monetera.mnera.village.OrderSide.VILLAGE_BUYS;
        }

        /** Converts a canonical {@link com.monetera.mnera.village.OrderSide} into this legacy enum. */
        public static OrderSide fromVillageOrderSide(com.monetera.mnera.village.OrderSide side) {
            return side == com.monetera.mnera.village.OrderSide.VILLAGE_SELLS ? VILLAGE_SELLS : VILLAGE_BUYS;
        }
    }

    /**
     * Immutable trade order produced by {@link DemandGenerator}.
     *
     * @param orderId unique order ID within the cycle
     * @param side whether the village is selling or buying (legacy enum; see {@link #canonicalSide()})
     * @param goodId catalog good ID
     * @param itemId Minecraft item registry ID
     * @param optionalTag optional item tag spec (may be {@code null})
     * @param optionalEnchantmentSpec optional enchantment spec for enchanted books (may be {@code null})
     * @param category economic category (legacy enum fallback for custom categories)
     * @param quantity total order quantity (>= 1)
     * @param unitPrice dynamic unit price in UC (>= 1)
     * @param baseUnitPrice catalog base unit price in UC
     * @param seasonalHighlight {@code true} if discounted in-season harvest or premium off-season buy order
     * @param biomeSpecialty {@code true} if matched village biome specialty
     */
    public record GeneratedOrder(
            String orderId,
            OrderSide side,
            String goodId,
            String itemId,
            String optionalTag,
            String optionalEnchantmentSpec,
            GoodsCategory category,
            int quantity,
            long unitPrice,
            long baseUnitPrice,
            boolean seasonalHighlight,
            boolean biomeSpecialty
    ) {
        /** @return total order UC value ({@code quantity * unitPrice}) */
        public long totalValue() {
            return Math.multiplyExact(unitPrice, quantity);
        }

        /** @return canonical {@link com.monetera.mnera.village.OrderSide} */
        public com.monetera.mnera.village.OrderSide canonicalSide() {
            return side.toVillageOrderSide();
        }
    }

    /**
     * Bundle of Sell Orders and Buy Orders generated for one village demand cycle.
     *
     * @param sellOrders orders where the village sells to the player
     * @param buyOrders orders where the village buys from the player
     */
    public record GeneratedDemand(
            List<GeneratedOrder> sellOrders,
            List<GeneratedOrder> buyOrders
    ) {
        /** @return combined list of sell orders followed by buy orders */
        public List<GeneratedOrder> allOrders() {
            List<GeneratedOrder> combined = new ArrayList<>(sellOrders.size() + buyOrders.size());
            combined.addAll(sellOrders);
            combined.addAll(buyOrders);
            return Collections.unmodifiableList(combined);
        }
    }

    private final GoodsCatalog catalog;
    private final MneraConfig config;
    private VillageLevelTable levelTable;
    private OrderExtensionRegistry orderExtensionRegistry;
    private GoodsCategoryRegistry categoryRegistry;

    /**
     * Creates a demand generator backed by the default {@link GoodsCatalog} and {@link MneraConfig}.
     */
    public DemandGenerator() {
        this(GoodsCatalog.createDefault(), MneraConfig.defaults(), null);
    }

    /**
     * Creates a demand generator backed by a custom catalog and configuration, dynamically consuming
     * {@link VillageLevelTable#active()}.
     *
     * @param catalog goods catalog
     * @param config active configuration
     */
    public DemandGenerator(GoodsCatalog catalog, MneraConfig config) {
        this(catalog, config, null);
    }

    /**
     * Creates a demand generator explicitly bound to a {@link VillageLevelTable}
     * (null dynamically delegates to {@link VillageLevelTable#active()}).
     *
     * @param catalog goods catalog
     * @param config active configuration
     * @param levelTable optional explicit level table
     */
    public DemandGenerator(GoodsCatalog catalog, MneraConfig config, VillageLevelTable levelTable) {
        this.catalog = Objects.requireNonNull(catalog, "catalog must not be null");
        this.config = Objects.requireNonNull(config, "config must not be null");
        this.levelTable = levelTable;
    }

    /** Overrides the {@link VillageLevelTable} for this generator (null uses {@link VillageLevelTable#active()}). */
    public DemandGenerator setLevelTable(VillageLevelTable levelTable) {
        this.levelTable = levelTable;
        return this;
    }

    /** Overrides the {@link OrderExtensionRegistry} for this generator (null uses global registry). */
    public DemandGenerator setOrderExtensionRegistry(OrderExtensionRegistry registry) {
        this.orderExtensionRegistry = registry;
        return this;
    }

    /** Overrides the {@link GoodsCategoryRegistry} for this generator (null uses global registry). */
    public DemandGenerator setCategoryRegistry(GoodsCategoryRegistry registry) {
        this.categoryRegistry = registry;
        return this;
    }

    private VillageLevelTable activeLevelTable() {
        return levelTable != null ? levelTable : VillageLevelTable.active();
    }

    private OrderExtensionRegistry activeOrderExtensions() {
        return orderExtensionRegistry != null ? orderExtensionRegistry : OrderExtensionRegistry.global();
    }

    private GoodsCategoryRegistry activeCategoryRegistry() {
        return categoryRegistry != null ? categoryRegistry : GoodsCategoryRegistry.global();
    }

    /**
     * Returns the configured Sell Order count for a village level from {@link VillageLevelTable#active()}.
     *
     * @param villageLevel village level
     * @return target sell order count
     */
    public static int sellOrderCountForLevel(int villageLevel) {
        return VillageLevelTable.active().getSpecClamped(villageLevel).sellOrderCount();
    }

    /**
     * Returns the configured Buy Order count for a village level from {@link VillageLevelTable#active()}.
     *
     * @param villageLevel village level
     * @return target buy order count
     */
    public static int buyOrderCountForLevel(int villageLevel) {
        return VillageLevelTable.active().getSpecClamped(villageLevel).buyOrderCount();
    }

    /**
     * Returns the configured quantity scale multiplier for a village level from {@link VillageLevelTable#active()}.
     *
     * @param villageLevel village level
     * @return quantity scale factor
     */
    public static double quantityScaleForLevel(int villageLevel) {
        return VillageLevelTable.active().getSpecClamped(villageLevel).qtyScale();
    }

    /**
     * Generates Sell Orders and Buy Orders for a partnered village using the full
     * progression, tier-gating, seasonal arbitrage, biome affinity, and macro-economy rules.
     */
    public GeneratedDemand generate(
            int villageLevel,
            String biomeId,
            long villageBalance,
            IndustrialTier playerIndustrialTier,
            Season currentSeason,
            MacroEconomyEngine economy,
            Predicate<String> itemExists,
            Random random
    ) {
        return generate(
                villageLevel,
                biomeId,
                villageBalance,
                playerIndustrialTier,
                currentSeason,
                economy,
                itemExists,
                VillageEmploymentStats.EMPTY,
                DEFAULT_WORKPLACES,
                random
        );
    }

    /**
     * Generates Sell Orders and Buy Orders factoring in {@link VillageEmploymentStats} and
     * {@link WorkplaceCatalog}.
     */
    public GeneratedDemand generate(
            int villageLevel,
            String biomeId,
            long villageBalance,
            IndustrialTier playerIndustrialTier,
            Season currentSeason,
            MacroEconomyEngine economy,
            Predicate<String> itemExists,
            VillageEmploymentStats employmentStats,
            WorkplaceCatalog workplaceCatalog,
            Random random
    ) {
        return generate(
                villageLevel,
                biomeId,
                villageBalance,
                playerIndustrialTier,
                currentSeason,
                economy,
                itemExists,
                null,
                null,
                employmentStats,
                workplaceCatalog,
                random
        );
    }

    /**
     * Generates Sell Orders and Buy Orders with tag-backed cross-mod activation.
     */
    public GeneratedDemand generate(
            int villageLevel,
            String biomeId,
            long villageBalance,
            IndustrialTier playerIndustrialTier,
            Season currentSeason,
            MacroEconomyEngine economy,
            Predicate<String> itemExists,
            Predicate<String> modLoaded,
            Function<String, Optional<String>> firstTagItemResolver,
            VillageEmploymentStats employmentStats,
            WorkplaceCatalog workplaceCatalog,
            Random random
    ) {
        return generate(
                villageLevel,
                biomeId,
                villageBalance,
                playerIndustrialTier,
                currentSeason,
                economy,
                itemExists,
                modLoaded,
                firstTagItemResolver,
                null,
                employmentStats,
                workplaceCatalog,
                Collections.emptySet(),
                -1L,
                random
        );
    }

    /**
     * Full-featured order generation overload supporting tag-batch goods expansion, named
     * progression milestones, active {@link MacroEventRegistry} tick filtering, and
     * {@link OrderSource}/{@link OrderWeightModifier} SPI extensions.
     */
    public GeneratedDemand generate(
            int villageLevel,
            String biomeId,
            long villageBalance,
            IndustrialTier playerIndustrialTier,
            Season currentSeason,
            MacroEconomyEngine economy,
            Predicate<String> itemExists,
            Predicate<String> modLoaded,
            Function<String, Optional<String>> firstTagItemResolver,
            Function<String, Collection<String>> allTagMembersResolver,
            VillageEmploymentStats employmentStats,
            WorkplaceCatalog workplaceCatalog,
            Set<String> unlockedMilestones,
            long currentTick,
            Random random
    ) {
        Objects.requireNonNull(economy, "economy must not be null");
        Objects.requireNonNull(itemExists, "itemExists must not be null");
        Random rng = random == null ? new Random() : random;
        VillageEmploymentStats stats = employmentStats == null ? VillageEmploymentStats.EMPTY : employmentStats;
        WorkplaceCatalog workplaces = workplaceCatalog == null ? DEFAULT_WORKPLACES : workplaceCatalog;
        VillageLevelTable table = activeLevelTable();
        Set<String> milestones = unlockedMilestones == null ? Collections.emptySet() : unlockedMilestones;

        int level = table.clampLevel(villageLevel);
        VillageLevelTable.LevelSpec levelSpec = table.getSpecClamped(level);
        Season season = currentSeason == null ? Season.NONE : currentSeason;
        boolean seasonalActive = config.enableSeasonalArbitrage() && season.isActive();
        int maxUnlockedTier = IndustrialTier.effectiveUnlockedTier(
                level,
                playerIndustrialTier == null ? IndustrialTier.TIER_0 : playerIndustrialTier,
                config.enforceIndustrialTierCap()
        );
        double qtyScale = levelSpec.qtyScale();
        double empQtyMult = stats.tradeQuantityMultiplier(config);
        double empRareQtyMult = stats.rareTradeQuantityMultiplier(config);
        Map<GoodsCategory, Integer> profCountByCategory = countProfessionsByCategory(stats, workplaces);
        List<TradeGood> liveGoods = catalog.getAvailableGoods(
                itemExists, modLoaded, firstTagItemResolver, allTagMembersResolver);

        List<GeneratedOrder> sellOrders = new ArrayList<>(generateSellOrders(
                level, levelSpec.sellOrderCount(), biomeId, villageBalance, maxUnlockedTier, milestones,
                season, seasonalActive, qtyScale, empQtyMult, empRareQtyMult, profCountByCategory,
                economy, liveGoods, currentTick, rng
        ));
        Set<String> soldItemIds = new HashSet<>(sellOrders.size());
        for (GeneratedOrder sell : sellOrders) {
            soldItemIds.add(sell.itemId());
        }
        List<GeneratedOrder> buyOrders = new ArrayList<>(generateBuyOrders(
                level, levelSpec.buyOrderCount(), biomeId, villageBalance, maxUnlockedTier, milestones,
                season, seasonalActive, qtyScale, empQtyMult, empRareQtyMult, profCountByCategory,
                soldItemIds, economy, liveGoods, currentTick, rng
        ));

        // Append additional orders from registered OrderSource SPI extensions
        List<OrderSource> sources = activeOrderExtensions().orderSources();
        if (!sources.isEmpty()) {
            OrderSource.OrderSourceContext sourceCtx = new OrderSource.OrderSourceContext(
                    level, biomeId, villageBalance, maxUnlockedTier, season, economy,
                    liveGoods, sellOrders, buyOrders, rng);
            for (OrderSource source : sources) {
                List<GeneratedOrder> extra = source.generateAdditionalOrders(sourceCtx);
                if (extra == null || extra.isEmpty()) {
                    continue;
                }
                for (GeneratedOrder ord : extra) {
                    if (ord == null) {
                        continue;
                    }
                    if (ord.canonicalSide() == com.monetera.mnera.village.OrderSide.VILLAGE_SELLS) {
                        sellOrders.add(ord);
                    } else {
                        buyOrders.add(ord);
                    }
                }
            }
        }

        return new GeneratedDemand(
                Collections.unmodifiableList(sellOrders),
                Collections.unmodifiableList(buyOrders)
        );
    }

    private List<GeneratedOrder> generateSellOrders(
            int level,
            int targetCount,
            String biomeId,
            long villageBalance,
            int maxUnlockedTier,
            Set<String> unlockedMilestones,
            Season season,
            boolean seasonalActive,
            double qtyScale,
            double empQtyMult,
            double empRareQtyMult,
            Map<GoodsCategory, Integer> profCountByCategory,
            MacroEconomyEngine economy,
            List<TradeGood> liveGoods,
            long currentTick,
            Random rng
    ) {
        GoodsCategoryRegistry catReg = activeCategoryRegistry();
        OrderExtensionRegistry extReg = activeOrderExtensions();
        MacroEventRegistry events = economy.macroEventRegistry();
        List<WeightedCandidate> pool = new ArrayList<>();

        for (TradeGood good : liveGoods) {
            if (!good.isSellableByVillage()) {
                continue;
            }
            if (!good.matchesLevel(level)) {
                continue;
            }
            if (good.industrialTierRequired().level() > maxUnlockedTier) {
                continue;
            }
            if (good.requiredMilestoneId() != null && !unlockedMilestones.contains(good.requiredMilestoneId())) {
                continue;
            }
            if (good.isBiomeExclusive() && !good.hasBiomeAffinity(biomeId)) {
                continue;
            }
            if (seasonalActive && good.isSeasonalCrop() && good.isOffSeason(season)) {
                continue;
            }

            double weight = 1.0;
            boolean inSeasonCrop = seasonalActive && good.isSeasonalCrop() && good.isInSeason(season);
            if (inSeasonCrop) {
                weight *= 2.0;
            }
            boolean biomeMatch = good.hasBiomeAffinity(biomeId);
            if (biomeMatch) {
                weight *= 2.2;
            }
            CategorySpec catSpec = catReg.resolveOrCreateFallback(good.categoryId());
            if (level <= 3) {
                weight *= catSpec.earlyLevelSellWeight();
            } else if (level >= 7) {
                if (good.category() == GoodsCategory.ENDGAME) {
                    weight *= (level >= 10 ? 3.2 : 2.2);
                } else if (catSpec.highLevelWeight() > 1.0 && good.category() != GoodsCategory.FOOD_FINE) {
                    weight *= catSpec.highLevelWeight();
                }
            }
            weight *= professionCategoryWeight(good.category(), profCountByCategory);
            weight *= events.effectiveDemandWeightMultiplier(good, biomeId, currentTick);

            weight = extReg.applyWeightModifiers(
                    new OrderWeightModifier.OrderWeightContext(
                            good, com.monetera.mnera.village.OrderSide.VILLAGE_SELLS,
                            level, biomeId, villageBalance, season, maxUnlockedTier),
                    weight);
            if (weight <= 0.0) {
                continue;
            }
            pool.add(new WeightedCandidate(good, weight, inSeasonCrop, biomeMatch, false, false));
        }

        List<WeightedCandidate> chosen = new ArrayList<>(targetCount);
        Set<String> usedGoods = new HashSet<>();

        if (targetCount > 0) {
            List<WeightedCandidate> biomePool = new ArrayList<>();
            for (WeightedCandidate wc : pool) {
                if (wc.biomeMatch) {
                    biomePool.add(wc);
                }
            }
            if (!biomePool.isEmpty()) {
                WeightedCandidate guaranteed = pickOneWeighted(biomePool, rng);
                chosen.add(guaranteed);
                usedGoods.add(guaranteed.good.id());
            }
        }

        if (chosen.size() < targetCount) {
            List<WeightedCandidate> remainingPool = new ArrayList<>();
            for (WeightedCandidate wc : pool) {
                if (!usedGoods.contains(wc.good.id())) {
                    remainingPool.add(wc);
                }
            }
            chosen.addAll(pickWeightedDistinct(remainingPool, targetCount - chosen.size(), rng, false));
        }

        List<GeneratedOrder> orders = new ArrayList<>(chosen.size());
        int idx = 1;
        for (WeightedCandidate wc : chosen) {
            TradeGood good = wc.good;
            MacroEconomyEngine.PriceQuote quote = economy.quotePrice(
                    good, level, villageBalance, biomeId, season, false
            );
            double biomeQtyMult = wc.biomeMatch ? 1.25 : 1.0;
            double seasonalQtyMult = wc.seasonalHighlight ? 1.5 : 1.0;
            double eventQtyMult = events.effectiveQuantityMultiplier(good, biomeId, currentTick);
            int qty = rollQuantity(good, catReg, qtyScale, biomeQtyMult, seasonalQtyMult,
                    empQtyMult, empRareQtyMult, eventQtyMult, rng);
            orders.add(new GeneratedOrder(
                    "sell_" + level + "_" + idx++,
                    OrderSide.VILLAGE_SELLS,
                    good.id(),
                    good.itemId(),
                    good.optionalTag(),
                    good.optionalEnchantmentSpec(),
                    good.category(),
                    qty,
                    quote.finalUnitPrice(),
                    good.basePrice(),
                    wc.seasonalHighlight,
                    wc.biomeMatch
            ));
        }
        return orders;
    }

    private List<GeneratedOrder> generateBuyOrders(
            int level,
            int targetCount,
            String biomeId,
            long villageBalance,
            int maxUnlockedTier,
            Set<String> unlockedMilestones,
            Season season,
            boolean seasonalActive,
            double qtyScale,
            double empQtyMult,
            double empRareQtyMult,
            Map<GoodsCategory, Integer> profCountByCategory,
            Set<String> soldItemIds,
            MacroEconomyEngine economy,
            List<TradeGood> liveGoods,
            long currentTick,
            Random rng
    ) {
        GoodsCategoryRegistry catReg = activeCategoryRegistry();
        OrderExtensionRegistry extReg = activeOrderExtensions();
        MacroEventRegistry events = economy.macroEventRegistry();

        Map<String, WeightedCandidate> byItem = new LinkedHashMap<>();
        for (TradeGood good : liveGoods) {
            if (good.industrialTierRequired().level() > maxUnlockedTier) {
                continue;
            }
            if (good.requiredMilestoneId() != null && !unlockedMilestones.contains(good.requiredMilestoneId())) {
                continue;
            }
            if (soldItemIds.contains(good.itemId())) {
                continue;
            }
            boolean normalBuy = good.isBuyableByVillage() && good.matchesLevel(level);
            if (normalBuy && good.isBiomeExclusive()
                    && !good.demandBiomes().isEmpty()
                    && !good.hasDemandBiome(biomeId)) {
                normalBuy = false;
            }
            boolean biomeAccessibleCrop = !good.isBiomeExclusive() || good.hasBiomeAffinity(biomeId);
            boolean offSeasonArbitrage = seasonalActive
                    && good.isSeasonalCrop()
                    && good.isOffSeason(season)
                    && good.minLevel() <= level
                    && biomeAccessibleCrop;

            if (!normalBuy && !offSeasonArbitrage) {
                continue;
            }

            boolean demandBiomeMatch = good.hasDemandBiome(biomeId);
            boolean demandSeasonMatch = seasonalActive && !good.isSeasonalCrop() && good.hasDemandSeason(season);
            boolean seasonalHighlight = offSeasonArbitrage || demandSeasonMatch;

            double weight = 1.0;
            if (offSeasonArbitrage) {
                weight *= 2.4;
            }
            if (demandSeasonMatch) {
                weight *= 1.9;
            }
            if (demandBiomeMatch) {
                weight *= 2.0;
            }
            CategorySpec catSpec = catReg.resolveOrCreateFallback(good.categoryId());
            if (level <= 3) {
                weight *= catSpec.earlyLevelBuyWeight();
            } else if (level >= 7 && good.category() == GoodsCategory.FOOD_FINE) {
                weight *= catSpec.highLevelWeight();
            }
            weight *= professionCategoryWeight(good.category(), profCountByCategory);
            weight *= events.effectiveDemandWeightMultiplier(good, biomeId, currentTick);

            MacroEconomyEngine.PriceQuote preview = economy.quotePrice(
                    good, level, villageBalance, biomeId, season, true
            );
            if (villageBalance > 0L && preview.finalUnitPrice() > villageBalance) {
                weight *= 0.05;
            }

            weight = extReg.applyWeightModifiers(
                    new OrderWeightModifier.OrderWeightContext(
                            good, com.monetera.mnera.village.OrderSide.VILLAGE_BUYS,
                            level, biomeId, villageBalance, season, maxUnlockedTier),
                    weight);
            if (weight <= 0.0) {
                continue;
            }

            WeightedCandidate candidate = new WeightedCandidate(
                    good, weight, seasonalHighlight, demandBiomeMatch, offSeasonArbitrage, demandSeasonMatch
            );
            WeightedCandidate existing = byItem.get(good.itemId());
            if (existing == null || (good.matchesLevel(level) && !existing.good.matchesLevel(level))) {
                byItem.put(good.itemId(), candidate);
            }
        }

        List<WeightedCandidate> pool = new ArrayList<>(byItem.values());
        List<WeightedCandidate> chosen = new ArrayList<>(targetCount);
        Set<String> usedGoods = new HashSet<>();
        int maxOffSeasonCrops = (level <= 4) ? 1 : 2;
        int offSeasonCropCount = 0;

        // 1. At Lv 1-6, guarantee at least 1 locally accessible staple buy order
        if (level <= 6 && targetCount > 0) {
            List<WeightedCandidate> staplePool = new ArrayList<>();
            for (WeightedCandidate wc : pool) {
                if (!wc.offSeasonCrop && catReg.isAccessibleStaple(wc.good.categoryId())) {
                    staplePool.add(wc);
                }
            }
            if (!staplePool.isEmpty()) {
                WeightedCandidate guaranteedStaple = pickOneWeighted(staplePool, rng);
                chosen.add(guaranteedStaple);
                usedGoods.add(guaranteedStaple.good.id());
            }
        }

        // 2. Guarantee at least 1 accessible off-season crop buy order when active season creates scarcity
        if (seasonalActive && chosen.size() < targetCount && offSeasonCropCount < maxOffSeasonCrops) {
            List<WeightedCandidate> offSeasonPool = new ArrayList<>();
            for (WeightedCandidate wc : pool) {
                if (wc.offSeasonCrop && !usedGoods.contains(wc.good.id())) {
                    offSeasonPool.add(wc);
                }
            }
            if (!offSeasonPool.isEmpty()) {
                WeightedCandidate guaranteed = pickOneWeighted(offSeasonPool, rng);
                chosen.add(guaranteed);
                usedGoods.add(guaranteed.good.id());
                offSeasonCropCount++;
            }
        }

        // 3. At Lv 7+, guarantee strong representation of Fine Cuisine / High-Quality Food
        if (level >= 7 && chosen.size() < targetCount) {
            List<WeightedCandidate> fineFoodPool = new ArrayList<>();
            for (WeightedCandidate wc : pool) {
                if (wc.good.category() == GoodsCategory.FOOD_FINE && !usedGoods.contains(wc.good.id())) {
                    fineFoodPool.add(wc);
                }
            }
            int fineFoodGuarantees = Math.min(2, Math.min(fineFoodPool.size(), targetCount - chosen.size()));
            List<WeightedCandidate> guaranteedFoods = pickWeightedDistinct(fineFoodPool, fineFoodGuarantees, rng, false);
            for (WeightedCandidate wc : guaranteedFoods) {
                chosen.add(wc);
                usedGoods.add(wc.good.id());
            }
        }

        // 4. Fill remaining slots while capping off-season crop buy orders
        while (chosen.size() < targetCount) {
            List<WeightedCandidate> eligible = new ArrayList<>();
            List<WeightedCandidate> overflowOffSeason = new ArrayList<>();
            for (WeightedCandidate wc : pool) {
                if (usedGoods.contains(wc.good.id())) {
                    continue;
                }
                if (wc.offSeasonCrop && offSeasonCropCount >= maxOffSeasonCrops) {
                    overflowOffSeason.add(wc);
                } else {
                    eligible.add(wc);
                }
            }
            List<WeightedCandidate> pickFrom = !eligible.isEmpty() ? eligible : overflowOffSeason;
            if (pickFrom.isEmpty()) {
                break;
            }
            WeightedCandidate picked = pickOneWeighted(pickFrom, rng);
            chosen.add(picked);
            usedGoods.add(picked.good.id());
            if (picked.offSeasonCrop) {
                offSeasonCropCount++;
            }
        }

        List<GeneratedOrder> orders = new ArrayList<>(chosen.size());
        int idx = 1;
        for (WeightedCandidate wc : chosen) {
            TradeGood good = wc.good;
            MacroEconomyEngine.PriceQuote quote = economy.quotePrice(
                    good, level, villageBalance, biomeId, season, true
            );
            double biomeQtyMult = wc.biomeMatch ? 1.20 : 1.0;
            double seasonalQtyMult = wc.demandSeasonMatch ? 1.20 : 1.0;
            double eventQtyMult = events.effectiveQuantityMultiplier(good, biomeId, currentTick);
            int qty = rollQuantity(good, catReg, qtyScale, biomeQtyMult, seasonalQtyMult,
                    empQtyMult, empRareQtyMult, eventQtyMult, rng);
            if (villageBalance > 0L) {
                long maxAffordable = villageBalance / quote.finalUnitPrice();
                if (maxAffordable >= 1L) {
                    qty = (int) Math.min(qty, Math.min(Integer.MAX_VALUE, maxAffordable));
                } else {
                    qty = 1;
                }
            }
            orders.add(new GeneratedOrder(
                    "buy_" + level + "_" + idx++,
                    OrderSide.VILLAGE_BUYS,
                    good.id(),
                    good.itemId(),
                    good.optionalTag(),
                    good.optionalEnchantmentSpec(),
                    good.category(),
                    qty,
                    quote.finalUnitPrice(),
                    good.basePrice(),
                    wc.seasonalHighlight,
                    wc.biomeMatch
            ));
        }
        return orders;
    }

    private static Map<GoodsCategory, Integer> countProfessionsByCategory(
            VillageEmploymentStats stats, WorkplaceCatalog workplaces) {
        Map<String, Integer> activeProfs = stats.activeProfessionCounts();
        if (activeProfs.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<GoodsCategory, Integer> counts = new EnumMap<>(GoodsCategory.class);
        for (Map.Entry<String, Integer> entry : activeProfs.entrySet()) {
            int count = entry.getValue() == null ? 0 : entry.getValue();
            if (count <= 0) {
                continue;
            }
            for (GoodsCategory cat : workplaces.tradeCategoriesFor(entry.getKey())) {
                counts.merge(cat, count, Integer::sum);
            }
        }
        return counts;
    }

    private static double professionCategoryWeight(
            GoodsCategory category, Map<GoodsCategory, Integer> profCountByCategory) {
        int matchingCount = profCountByCategory.getOrDefault(category, 0);
        if (matchingCount <= 0) {
            return 1.0;
        }
        return Math.min(MAX_PROFESSION_WEIGHT_MULT, 1.0 + PROFESSION_WEIGHT_STEP * matchingCount);
    }

    private int rollQuantity(
            TradeGood good,
            GoodsCategoryRegistry catReg,
            double qtyScale,
            double biomeQtyMult,
            double seasonalQtyMult,
            double empQtyMult,
            double empRareQtyMult,
            double eventQtyMult,
            Random rng) {
        int min = good.baseMinQty();
        int max = good.baseMaxQty();
        int baseRoll = min == max ? min : (min + rng.nextInt(max - min + 1));
        CategorySpec catSpec = catReg.resolveOrCreateFallback(good.categoryId());
        boolean rare = catSpec.rare();
        double effectiveScale = rare
                ? Math.min(2.0, 1.0 + (qtyScale - 1.0) * 0.15)
                : qtyScale;
        double weeklyMult = rare
                ? config.weeklyRareQuantityMultiplier()
                : config.weeklyQuantityMultiplier();
        double empMult = rare ? empRareQtyMult : empQtyMult;
        double scaled = baseRoll * effectiveScale * weeklyMult * catSpec.defaultQuantityScale()
                * biomeQtyMult * seasonalQtyMult * empMult * eventQtyMult;
        return Math.max(1, (int) Math.round(scaled));
    }

    private static List<WeightedCandidate> pickWeightedDistinct(
            List<WeightedCandidate> pool,
            int count,
            Random rng,
            boolean allowDuplicates
    ) {
        if (pool.isEmpty() || count <= 0) {
            return Collections.emptyList();
        }
        List<WeightedCandidate> available = new ArrayList<>(pool);
        List<WeightedCandidate> picked = new ArrayList<>(Math.min(count, available.size()));
        while (picked.size() < count && !available.isEmpty()) {
            WeightedCandidate chosen = pickOneWeighted(available, rng);
            picked.add(chosen);
            if (!allowDuplicates) {
                available.remove(chosen);
            }
        }
        return picked;
    }

    private static WeightedCandidate pickOneWeighted(List<WeightedCandidate> pool, Random rng) {
        double totalWeight = 0.0;
        for (WeightedCandidate wc : pool) {
            totalWeight += Math.max(0.001, wc.weight);
        }
        double roll = rng.nextDouble() * totalWeight;
        double acc = 0.0;
        for (WeightedCandidate wc : pool) {
            acc += Math.max(0.001, wc.weight);
            if (roll <= acc) {
                return wc;
            }
        }
        return pool.get(pool.size() - 1);
    }

    private static final class WeightedCandidate {
        final TradeGood good;
        final double weight;
        final boolean seasonalHighlight;
        final boolean biomeMatch;
        final boolean offSeasonCrop;
        final boolean demandSeasonMatch;

        WeightedCandidate(
                TradeGood good,
                double weight,
                boolean seasonalHighlight,
                boolean biomeMatch,
                boolean offSeasonCrop,
                boolean demandSeasonMatch) {
            this.good = good;
            this.weight = weight;
            this.seasonalHighlight = seasonalHighlight;
            this.biomeMatch = biomeMatch;
            this.offSeasonCrop = offSeasonCrop;
            this.demandSeasonMatch = demandSeasonMatch;
        }
    }
}
