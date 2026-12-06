package com.monetera.mnera.api;

import com.monetera.mnera.api.commerce.BiomeStyleRegistry;
import com.monetera.mnera.api.commerce.CategorySpec;
import com.monetera.mnera.api.commerce.CommercialContract;
import com.monetera.mnera.api.commerce.FuelRegistry;
import com.monetera.mnera.api.commerce.GoodsCategoryRegistry;
import com.monetera.mnera.api.commerce.HubUpgradeRegistry;
import com.monetera.mnera.api.commerce.MilestoneRegistry;
import com.monetera.mnera.api.commerce.NegotiationRequirementRegistry;
import com.monetera.mnera.api.commerce.OrderExtensionRegistry;
import com.monetera.mnera.api.commerce.OrderSource;
import com.monetera.mnera.api.commerce.OrderWeightModifier;
import com.monetera.mnera.api.commerce.ProgressionGate;
import com.monetera.mnera.api.commerce.ProjectTypeRegistry;
import com.monetera.mnera.api.commerce.TagGoodsRegistry;
import com.monetera.mnera.api.commerce.WorkplaceArchetypeRegistry;
import com.monetera.mnera.api.ledger.AccountId;
import com.monetera.mnera.api.market.MacroEventRegistry;
import com.monetera.mnera.api.market.PricingContext;
import com.monetera.mnera.api.market.PricingFactor;
import com.monetera.mnera.api.market.PricingPipeline;
import com.monetera.mnera.api.market.PricingState;
import com.monetera.mnera.core.DemandGenerator;
import com.monetera.mnera.core.GoodsCatalog;
import com.monetera.mnera.core.GoodsCategory;
import com.monetera.mnera.core.IndustrialTier;
import com.monetera.mnera.core.MacroEconomyEngine;
import com.monetera.mnera.core.MneraConfig;
import com.monetera.mnera.core.Season;
import com.monetera.mnera.core.TradeGood;
import com.monetera.mnera.core.TriModePowerMath;
import com.monetera.mnera.village.BiomePalette;
import com.monetera.mnera.village.BiomeStyle;
import com.monetera.mnera.village.BlockPos3i;
import com.monetera.mnera.village.ExpansionPlanner;
import com.monetera.mnera.village.OrderSide;
import com.monetera.mnera.village.ProjectType;
import com.monetera.mnera.village.VillageLevelTable;
import com.monetera.mnera.village.VillageRecord;
import com.monetera.mnera.village.VillageTradeOrder;
import com.monetera.mnera.village.WorkplaceArchetype;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests Layer 3 composable {@link PricingPipeline} & {@link com.monetera.mnera.api.market.MacroMarketEvent},
 * plus Layer 4 open categories, batch {@link com.monetera.mnera.api.commerce.TagGoodsRule},
 * {@link MilestoneRegistry}, dynamic {@link VillageLevelTable} wiring & partial overrides,
 * {@link OrderSource}/{@link OrderWeightModifier}, {@link CommercialContract}, and open
 * village/machine registries.
 */
final class MarketPricingAndCommerceLayerTest {

    @AfterEach
    void cleanup() {
        MoneteraApi.resetAllForTest();
    }

    @Test
    void pricingPipelineMatchesBaselineAndAppliesPriorityOrderedAddonFactorsAndMacroEvents() {
        MacroEconomyEngine engine = new MacroEconomyEngine();
        GoodsCatalog catalog = GoodsCatalog.createDefault();
        TradeGood iron = catalog.getById("mnera:iron_ingot").orElseThrow();

        // Baseline quote with zero external factors & zero active events
        PricingPipeline.PricingResult baseline = engine.quotePriceDetailed(
                new PricingContext(iron, 3, 20_000L, "plains", Season.SPRING, true, engine));
        assertEquals(1.0, baseline.macroEventFactor(), 1e-9);
        assertEquals(
                engine.quotePrice(iron, 3, 20_000L, "plains", Season.SPRING, true).finalUnitPrice(),
                baseline.finalUnitPrice());

        // Add custom tariff (+20% at priority 600) and guild discount (-10% at priority 700)
        PricingPipeline pipeline = PricingPipeline.createDefault();
        List<String> executionOrder = new ArrayList<>();
        pipeline.registerFactor(new PricingFactor() {
            @Override
            public String factorId() {
                return "addon:tariff";
            }

            @Override
            public int priority() {
                return 600;
            }

            @Override
            public void apply(PricingContext ctx, PricingState state) {
                executionOrder.add("tariff");
                state.multiply(factorId(), 1.20);
            }
        });
        pipeline.registerFactor(new PricingFactor() {
            @Override
            public String factorId() {
                return "addon:guild_discount";
            }

            @Override
            public int priority() {
                return 700;
            }

            @Override
            public void apply(PricingContext ctx, PricingState state) {
                executionOrder.add("discount");
                state.multiply(factorId(), 0.90);
            }
        });
        engine.setPricingPipeline(pipeline);

        // Trigger a category-scoped MacroMarketEvent (metal boom: +50% buy price, 2x demand)
        MacroEventRegistry events = new MacroEventRegistry();
        events.mergeFromJson("""
                {
                  "events": [
                    {
                      "eventId": "addon:steel_boom",
                      "scopeType": "CATEGORY",
                      "scopeTarget": "metal",
                      "durationTicks": 24000,
                      "buyPriceMultiplier": 1.5,
                      "sellPriceMultiplier": 1.3,
                      "demandWeightMultiplier": 2.0,
                      "quantityMultiplier": 1.5,
                      "titleKey": "event.addon.steel_boom.title",
                      "descriptionKey": "event.addon.steel_boom.desc"
                    }
                  ]
                }
                """, false);
        assertTrue(events.triggerFromPool("addon:steel_boom", 100L).isPresent());
        engine.setMacroEventRegistry(events);

        PricingPipeline.PricingResult boosted = engine.quotePriceDetailed(
                new PricingContext(iron, 3, 20_000L, "plains", Season.SPRING, true, engine, 200L, null, null, Map.of()));
        assertEquals(List.of("tariff", "discount"), executionOrder);
        assertEquals(1.5, boosted.macroEventFactor(), 1e-9);
        assertTrue(boosted.factorBreakdown().containsKey("addon:tariff"));
        assertTrue(boosted.factorBreakdown().containsKey("addon:guild_discount"));
        assertTrue(boosted.finalUnitPrice() > baseline.finalUnitPrice(),
                "Combined 1.2 * 0.9 * 1.5 must raise iron price above baseline");

        // PriceSnapshot records active event markers and round-trips through JSON
        MacroEconomyEngine.PriceSnapshot snap = engine.advanceDemandCycle(500L);
        assertTrue(snap.eventMarkers().contains("addon:steel_boom"));
        MacroEconomyEngine restored = MacroEconomyEngine.fromJson(engine.toJson(), engine.config());
        assertEquals(List.of("addon:steel_boom"), restored.history().get(0).eventMarkers());

        // Event expires cleanly after durationTicks (100 + 24000 = 24100)
        MacroEconomyEngine.PriceSnapshot postExpiry = engine.advanceDemandCycle(30_000L);
        assertTrue(postExpiry.eventMarkers().isEmpty());
    }

    @Test
    void openCategoriesBatchTagGoodsAndMilestonesWorkWithoutHardcodedModFlags() {
        // 1. Open GoodsCategoryRegistry & TradeGood.fromDataMap without GoodsCategory.valueOf throw
        GoodsCategoryRegistry categories = GoodsCategoryRegistry.global();
        assertTrue(categories.allCategories().size() >= 13);
        categories.register(new CategorySpec(
                "magicmod:arcane_reagents",
                "category.magicmod.arcane_reagents",
                false,
                false,
                1.4,
                1.0,
                1.0,
                1.2,
                GoodsCategory.INDUSTRIAL));

        TradeGood customCatGood = TradeGood.fromDataMap(Map.of(
                "id", "magicmod:mana_crystal",
                "itemId", "magicmod:mana_crystal",
                "category", "magicmod:arcane_reagents",
                "basePrice", 320,
                "minLevel", 3,
                "maxLevel", 12,
                "requiredMilestoneId", "magicmod:altar_tier2"));
        assertEquals("magicmod:arcane_reagents", customCatGood.categoryId());
        assertEquals(12, customCatGood.maxLevel());
        assertEquals("magicmod:altar_tier2", customCatGood.requiredMilestoneId());

        // 2. TagGoodsRule batch expansion into GoodsCatalog (e.g., #c:foods/meal)
        TagGoodsRegistry.global().mergeFromJson("""
                {
                  "rules": [
                    {
                      "ruleId": "farmers:meals",
                      "tagSpec": "#c:foods/meal",
                      "categoryId": "food_fine",
                      "basePrice": 45,
                      "minLevel": 1,
                      "maxLevel": 10
                    }
                  ]
                }
                """, false);
        GoodsCatalog catalog = GoodsCatalog.createDefault();
        Set<String> allItems = Set.of("minecraft:wheat", "farmersdelight:beef_stew", "farmersdelight:pasta");
        List<TradeGood> expanded = catalog.getAvailableGoods(
                allItems::contains,
                mod -> true,
                tag -> Optional.empty(),
                tag -> tag.equals("c:foods/meal")
                        ? List.of("farmersdelight:beef_stew", "farmersdelight:pasta")
                        : List.of());
        assertTrue(expanded.stream().anyMatch(g -> g.itemId().equals("farmersdelight:beef_stew")));
        assertTrue(expanded.stream().anyMatch(g -> g.itemId().equals("farmersdelight:pasta")));

        // 3. MilestoneRegistry & ProgressionGate independent of mheraLoaded boolean
        MilestoneRegistry.global().mergeFromJson("""
                {
                  "milestones": [
                    {
                      "milestoneId": "magicmod:altar_tier2",
                      "tierLevel": 2,
                      "itemIds": ["magicmod:blood_altar"],
                      "requiredModId": "magicmod"
                    }
                  ]
                }
                """, false);
        IndustrialTier detected = IndustrialTier.detectFromItemId(
                "magicmod:blood_altar",
                "magicmod"::equals,
                (item, tag) -> false);
        assertEquals(IndustrialTier.TIER_2, detected);
        assertEquals(
                Set.of("magicmod:altar_tier2"),
                MilestoneRegistry.global().detectUnlockedMilestones(
                        "magicmod:blood_altar", "magicmod"::equals, (i, t) -> false));

        UUID player = UUID.randomUUID();
        IndustrialTier.Tracker tracker = new IndustrialTier.Tracker();
        assertTrue(tracker.recordItemMilestone(player, "magicmod:blood_altar", "magicmod"::equals, (i, t) -> false));
        assertTrue(tracker.hasMilestone(player, "magicmod:altar_tier2"));
        assertEquals(IndustrialTier.TIER_2, tracker.getTier(player));

        ProgressionGate gate = ProgressionGate.allOf(
                ProgressionGate.minTier(2),
                ProgressionGate.hasMilestone("magicmod:altar_tier2"));
        ProgressionGate.ProgressionContext progCtx = new ProgressionGate.ProgressionContext(
                3, tracker.getTier(player).level(), tracker.getUnlockedMilestones(player), Set.of("magicmod"));
        assertTrue(gate.isSatisfied(progCtx));

        // Persistence round-trip preserves named milestones alongside legacy numeric tier
        IndustrialTier.Tracker restored = IndustrialTier.Tracker.fromDataMap(tracker.toDataMap());
        assertTrue(restored.hasMilestone(player, "magicmod:altar_tier2"));
        assertEquals(IndustrialTier.TIER_2, restored.getTier(player));
    }

    @Test
    void villageLevelTableSupportsPartialOverridesBeyondLevel10AndIsConsumedByAllEngines() {
        // Extend beyond Lv 10 to Lv 12 AND partially override Lv 3 sellOrderCount only
        VillageLevelTable custom = VillageLevelTable.DEFAULT.mergeFromJson("""
                {
                  "levels": [
                    {
                      "level": 3,
                      "sellOrderCount": 7
                    },
                    {
                      "level": 11,
                      "minPopulation": 60,
                      "minCumulativeTrade": 1200000,
                      "upgradeCostSink": 300000,
                      "targetReserve": 500000,
                      "expansionRadiusMax": 150,
                      "sellOrderCount": 6,
                      "buyOrderCount": 14,
                      "quantityScale": 6.0,
                      "maxIndustrialTier": 5,
                      "unlockedProjects": ["RESIDENTIAL", "FARMLAND", "ROAD", "WAREHOUSE", "MARKET_STALL", "WORKSHOP", "LIGHTING", "HELIPAD"]
                    },
                    {
                      "level": 12,
                      "minPopulation": 80,
                      "minCumulativeTrade": 2500000,
                      "upgradeCostSink": 600000,
                      "targetReserve": 900000,
                      "expansionRadiusMax": 170,
                      "sellOrderCount": 7,
                      "buyOrderCount": 16,
                      "quantityScale": 7.5,
                      "maxIndustrialTier": 5,
                      "unlockedProjects": ["RESIDENTIAL", "FARMLAND", "ROAD", "WAREHOUSE", "MARKET_STALL", "WORKSHOP", "LIGHTING", "HELIPAD"]
                    }
                  ]
                }
                """);
        assertEquals(12, custom.maxLevel());
        assertEquals(VillageLevelTable.DEFAULT.getSpec(3).minPopulation(), custom.getSpec(3).minPopulation());
        assertEquals(7, custom.getSpec(3).sellOrderCount());

        MoneteraApi.setVillageLevelTable(custom);

        // 1. Single source of truth between MacroEconomyEngine & VillageLevelTable
        double expectedLv11Reserve = 350.0 * Math.pow(11, 1.8);
        assertEquals(expectedLv11Reserve, MacroEconomyEngine.targetVillageReserve(11), 1e-6);
        assertEquals(VillageLevelTable.targetReserve(11), MacroEconomyEngine.targetVillageReserve(11), 1e-6);

        // 2. VillageRecord consumes active table for level 11/12 upgrades!
        VillageRecord village = new VillageRecord(
                UUID.randomUUID(), "minecraft:overworld", "Metropolis", BlockPos3i.ZERO, BiomeStyle.PLAINS);
        village.setLevel(10);
        village.setPopulation(65);
        village.setCumulativeTradeVolume(1_500_000L);
        village.setVillageBalance(400_000L);
        assertTrue(village.canUpgrade());
        long burned = village.tryUpgrade();
        assertEquals(300_000L, burned);
        assertEquals(11, village.getLevel());

        // 3. DemandGenerator consumes active table (Lv 3 has 7 sell orders instead of default 3!)
        MacroEconomyEngine economy = new MacroEconomyEngine();
        GoodsCatalog catalog = GoodsCatalog.createDefault();
        DemandGenerator gen = new DemandGenerator(catalog, MneraConfig.defaults());
        DemandGenerator.GeneratedDemand lv3Demand = gen.generate(
                3, "plains", 50_000L, IndustrialTier.TIER_2, Season.SPRING, economy,
                item -> true, new Random(42L));
        assertEquals(7, lv3Demand.sellOrders().size(),
                "DemandGenerator must consume dynamic VillageLevelTable Lv 3 sellOrderCount=7");

        // 4. ExpansionPlanner consumes active table at Lv 11 without clamping/crashing
        ExpansionPlanner planner = new ExpansionPlanner();
        ProjectType nextProject = planner.selectNextProjectType(village, true);
        assertNotNull(nextProject);
    }

    @Test
    void orderSourcesWeightModifiersCommercialContractsAndOpenVillageMachineRegistriesWork() {
        // 1. OrderSource + OrderWeightModifier in DemandGenerator
        OrderExtensionRegistry.global().registerWeightModifier(new OrderWeightModifier() {
            @Override
            public String modifierId() {
                return "addon:wheat_boost";
            }

            @Override
            public double modifyWeight(OrderWeightContext ctx, double currentWeight) {
                return "mnera:wheat".equals(ctx.good().id()) ? currentWeight * 5.0 : currentWeight;
            }
        });
        OrderExtensionRegistry.global().registerOrderSource(new OrderSource() {
            @Override
            public String sourceId() {
                return "addon:guild_tender";
            }

            @Override
            public List<DemandGenerator.GeneratedOrder> generateAdditionalOrders(OrderSourceContext ctx) {
                return List.of(new DemandGenerator.GeneratedOrder(
                        "tender_" + ctx.villageLevel(),
                        DemandGenerator.OrderSide.VILLAGE_BUYS,
                        "mnera:iron_ingot",
                        "minecraft:iron_ingot",
                        null,
                        null,
                        GoodsCategory.METAL,
                        64,
                        25L,
                        20L,
                        false,
                        false));
            }
        });

        DemandGenerator gen = new DemandGenerator(GoodsCatalog.createDefault(), MneraConfig.defaults());
        DemandGenerator.GeneratedDemand demand = gen.generate(
                2, "plains", 10_000L, IndustrialTier.TIER_0, Season.NONE,
                new MacroEconomyEngine(), item -> true, new Random(7L));
        assertTrue(demand.buyOrders().stream().anyMatch(o -> o.orderId().equals("tender_2")));

        // 2. CommercialContract recurring supply lifecycle + JSON round-trip + toVillageTradeOrder
        AccountId issuer = AccountId.company("comp_guild");
        AccountId supplier = AccountId.personal(UUID.randomUUID());
        CommercialContract contract = CommercialContract.builder(
                        "ctr_steel_01",
                        CommercialContract.ContractType.RECURRING_SUPPLY,
                        issuer,
                        "minecraft:iron_ingot",
                        128,
                        18L)
                .counterpartyAccount(supplier)
                .escrowAccount(AccountId.of(AccountId.SCOPE_ESCROW, "ctr_steel_01"))
                .escrowDepositUc(500L)
                .cyclesTotal(4)
                .cycleIntervalTicks(168_000L)
                .createdTick(1000L)
                .expiresTick(900_000L)
                .build();

        CommercialContract restored = CommercialContract.fromDataMap(contract.toDataMap());
        assertEquals("ctr_steel_01", restored.contractId());
        assertEquals(CommercialContract.ContractType.RECURRING_SUPPLY, restored.contractType());
        assertEquals(500L, restored.escrowDepositUc());

        VillageTradeOrder hubOrder = restored.toVillageTradeOrder(OrderSide.VILLAGE_BUYS, false);
        assertEquals("ctr_steel_01", hubOrder.orderId());
        assertEquals(128, hubOrder.totalQty());
        assertEquals(18L, hubOrder.unitPrice());

        // 3. Open registries: FuelRegistry & HubUpgradeRegistry wired into TriModePowerMath
        FuelRegistry.global().registerPrimitiveFuel("addon:bio_briquette", 3_200);
        assertEquals(3_200, TriModePowerMath.primitiveBurnTicks("addon:bio_briquette"));

        HubUpgradeRegistry.global().register(new HubUpgradeRegistry.MachineUpgradeSpec(
                "addon:turbo_overclocker_mint",
                "addon:turbo_overclocker",
                false,
                HubUpgradeRegistry.MachineTarget.MINT_MACHINE,
                HubUpgradeRegistry.UpgradeRole.OVERCLOCKER,
                null,
                8,
                0.70));
        HubUpgradeRegistry.global().register(new HubUpgradeRegistry.MachineUpgradeSpec(
                "addon:turbo_chunk_loader_hub",
                "addon:turbo_chunk_loader",
                false,
                HubUpgradeRegistry.MachineTarget.COOPERATION_HUB,
                HubUpgradeRegistry.UpgradeRole.CHUNK_LOADER,
                null,
                1,
                1.0));
        assertTrue(TriModePowerMath.isSupportedMintUpgrade("addon:turbo_overclocker"));
        assertTrue(TriModePowerMath.isSupportedHubUpgrade("addon:turbo_chunk_loader"));
        assertTrue(TriModePowerMath.isHubChunkLoaderUpgrade("addon:turbo_chunk_loader"));

        // 4. ProjectTypeRegistry, BiomeStyleRegistry, WorkplaceArchetypeRegistry, NegotiationRequirementRegistry
        ProjectTypeRegistry.global().register(new ProjectTypeRegistry.ProjectTypeSpec(
                "addon:train_depot", 5, 11, 9, false, false, false, false, 2_000L,
                null, style -> Map.of("minecraft:iron_block", 4)));
        assertTrue(ProjectTypeRegistry.global().getById("addon:train_depot").isPresent());

        BiomeStyleRegistry.global().register(new BiomeStyleRegistry.BiomeStyleSpec(
                "addon:cherry_grove", BiomePalette.forStyle(BiomeStyle.PLAINS),
                Set.of("minecraft:cherry_grove"), Set.of("cherry", "sakura"), BiomeStyle.PLAINS));
        assertEquals("addon:cherry_grove",
                BiomeStyleRegistry.global().resolve("minecraft:cherry_grove").id());

        WorkplaceArchetypeRegistry.global().register(new WorkplaceArchetypeRegistry.ArchetypeSpec(
                "addon:alchemist", "archetype.addon.alchemist", WorkplaceArchetype.CLERIC,
                (style, size) -> Map.of("minecraft:brewing_stand", 2)));
        assertTrue(WorkplaceArchetypeRegistry.global().getById("addon:alchemist").isPresent());

        NegotiationRequirementRegistry.global().register(
                new NegotiationRequirementRegistry.NegotiationRequirement(
                        "addon:jade_seal", "addon:jade_seal", false, 1, "plains", null));
        assertTrue(NegotiationRequirementRegistry.global().requirementsForBiome("plains").stream()
                .anyMatch(r -> r.id().equals("addon:jade_seal")));
    }
}
