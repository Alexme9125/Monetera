package com.monetera.mnera.api;

import com.monetera.mnera.api.currency.CurrencyExchangeProvider;
import com.monetera.mnera.api.currency.CurrencyExchangeRegistry;
import com.monetera.mnera.api.currency.LegalTenderRegistry;
import com.monetera.mnera.api.currency.LegalTenderSpec;
import com.monetera.mnera.api.currency.MintArbitrageRegistry;
import com.monetera.mnera.api.currency.PrimitiveMintPolicyRegistry;
import com.monetera.mnera.core.CurrencyDenomination;
import com.monetera.mnera.core.GoodsCatalog;
import com.monetera.mnera.core.MacroEconomyEngine;
import com.monetera.mnera.core.MintIngredient;
import com.monetera.mnera.core.MintRecipe;
import com.monetera.mnera.core.MintRecipeRegistry;
import com.monetera.mnera.core.Season;
import com.monetera.mnera.core.TradeGood;
import com.monetera.mnera.village.WorkplaceArchetype;
import com.monetera.mnera.village.WorkplaceCatalog;
import com.monetera.mnera.village.WorkplaceSpec;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests unified SPI discovery ({@link MoneteraExtensions}, {@link MoneteraApi}), 4-layer
 * precedence ({@code built-in < SPI/API < datapack < config}), deterministic {@link MneraRegistryApi}
 * provider ordering, and Layer 1 currency/minting/arbitrage extensibility.
 */
final class SpiAndCurrencyLayerTest {

    @AfterEach
    void cleanup() {
        MoneteraApi.resetAllForTest();
    }

    @Test
    void serviceLoaderDiscoversExtensionIdempotentlyAndSurvivesReload() {
        List<String> errors = new ArrayList<>();
        int first = MoneteraApi.discoverExtensions((id, err) -> errors.add(id + ":" + err.getMessage()));
        assertTrue(first >= 1, "TestMoneteraExtensionProvider should be discovered via META-INF/services");
        assertTrue(errors.isEmpty(), "No discovery errors expected: " + errors);
        assertTrue(MoneteraApi.loadedExtensionIds().contains(TestMoneteraExtensionProvider.EXTENSION_ID));

        // Second call is strictly idempotent
        assertEquals(0, MoneteraApi.discoverExtensions((id, err) -> errors.add(id)));

        // SPI registrations exist consistently across GoodsCatalog getById/findByItemId/allGoods
        GoodsCatalog catalog = GoodsCatalog.createDefault();
        assertTrue(catalog.getById(TestMoneteraExtensionProvider.TEST_GOOD_ID).isPresent());
        assertTrue(catalog.findByItemId(TestMoneteraExtensionProvider.TEST_ITEM_ID).isPresent());
        assertTrue(catalog.allGoods().stream()
                .anyMatch(g -> g.id().equals(TestMoneteraExtensionProvider.TEST_GOOD_ID)));
        assertTrue(MoneteraApi.categories().getById(TestMoneteraExtensionProvider.TEST_CATEGORY_ID).isPresent());
        assertEquals(100_000L, MoneteraApi.legalTenders().valueOf(TestMoneteraExtensionProvider.TEST_TENDER_ITEM_ID));

        // Datapack layer overrides SPI, and config layer overrides datapack
        MoneteraApi.legalTenders().mergeFromJson("""
                {
                  "tenders": [
                    {
                      "tenderId": "testaddon:trade_bond_100k",
                      "primaryItemId": "testaddon:trade_bond",
                      "faceValueUc": 120000
                    }
                  ]
                }
                """, false);
        assertEquals(120_000L, MoneteraApi.legalTenders().valueOf(TestMoneteraExtensionProvider.TEST_TENDER_ITEM_ID));

        MoneteraApi.legalTenders().mergeFromJson("""
                {
                  "tenders": [
                    {
                      "tenderId": "testaddon:trade_bond_100k",
                      "primaryItemId": "testaddon:trade_bond",
                      "faceValueUc": 150000
                    }
                  ]
                }
                """, true);
        assertEquals(150_000L, MoneteraApi.legalTenders().valueOf(TestMoneteraExtensionProvider.TEST_TENDER_ITEM_ID));

        // Simulated /reload clears datapack+config layers while preserving SPI registration!
        MoneteraApi.clearReloadableDatapackLayers();
        assertEquals(100_000L, MoneteraApi.legalTenders().valueOf(TestMoneteraExtensionProvider.TEST_TENDER_ITEM_ID));
        assertTrue(MoneteraApi.categories().getById(TestMoneteraExtensionProvider.TEST_CATEGORY_ID).isPresent());
    }

    @Test
    void faultyExtensionProviderIsIsolatedWithoutBlockingSiblings() {
        List<String> failedIds = new ArrayList<>();
        AtomicInteger goodRuns = new AtomicInteger();

        boolean failedOk = MoneteraExtensions.registerProvider(new MoneteraExtensionProvider() {
            @Override
            public String extensionId() {
                return "broken:addon";
            }

            @Override
            public void register(MoneteraExtensionContext context) {
                throw new IllegalStateException("simulated init crash");
            }
        }, (id, err) -> failedIds.add(id));

        boolean goodOk = MoneteraExtensions.registerProvider(new MoneteraExtensionProvider() {
            @Override
            public String extensionId() {
                return "healthy:addon";
            }

            @Override
            public void register(MoneteraExtensionContext context) {
                goodRuns.incrementAndGet();
            }
        }, (id, err) -> failedIds.add(id));

        assertFalse(failedOk);
        assertTrue(goodOk);
        assertEquals(List.of("broken:addon"), failedIds);
        assertEquals(1, goodRuns.get());
        assertTrue(MoneteraExtensions.loadedExtensionIds().contains("healthy:addon"));
        assertFalse(MoneteraExtensions.loadedExtensionIds().contains("broken:addon"));
    }

    @Test
    void fourLayerPrecedenceAcrossGoodsMintAndWorkplacesAndDeterministicSeasonOrder() {
        // SeasonProvider deterministic priority ordering (lower priority wins regardless of insertion order)
        MneraRegistryApi.registerSeasonProvider("low_priority", 50, dim -> Season.WINTER);
        MneraRegistryApi.registerSeasonProvider("high_priority", -10, dim -> Season.SUMMER);
        MneraRegistryApi.registerSeasonProvider("mid_priority", 10, dim -> Season.SPRING);
        assertEquals(List.of("high_priority", "mid_priority", "low_priority"),
                MneraRegistryApi.getRegisteredSeasonProviderIds());
        assertEquals(Season.SUMMER, MneraRegistryApi.resolveSeason("minecraft:overworld"));

        // GoodsCatalog precedence: built-in < SPI/API < datapack < config
        GoodsCatalog catalog = GoodsCatalog.createDefault();
        long builtInWheat = catalog.getById("mnera:wheat").orElseThrow().basePrice();
        assertTrue(builtInWheat > 0L);

        MneraRegistryApi.registerTradeGood(TradeGood.builder("mnera:wheat", "minecraft:wheat", "agriculture", 15L).build());
        assertEquals(15L, catalog.getById("mnera:wheat").orElseThrow().basePrice());

        catalog.mergeFromJson("""
                {"goods":[{"id":"mnera:wheat","itemId":"minecraft:wheat","category":"agriculture","basePrice":25}]}
                """);
        assertEquals(25L, catalog.getById("mnera:wheat").orElseThrow().basePrice());

        catalog.mergeFromJson("""
                {"goods":[{"id":"mnera:wheat","itemId":"minecraft:wheat","category":"agriculture","basePrice":40}]}
                """);
        assertEquals(40L, catalog.getById("mnera:wheat").orElseThrow().basePrice());

        // WorkplaceCatalog 4-layer precedence: built-in < SPI/API < datapack < config
        WorkplaceCatalog workplaces = WorkplaceCatalog.createDefault();
        MneraRegistryApi.registerWorkplace(new WorkplaceSpec(
                "minecraft:farmer", "minecraft:composter", WorkplaceArchetype.FARMER,
                300L, 2.2, 1, 3, List.of(), true, false, ""));
        assertEquals(300L, workplaces.getByProfessionId("minecraft:farmer").orElseThrow().baseCostSmallUc());

        workplaces.mergeFromJson("""
                {"workplaces":[{"professionId":"minecraft:farmer","workstationBlockId":"minecraft:composter","archetype":"FARMER","baseCostSmallUc":350}]}
                """);
        assertEquals(350L, workplaces.getByProfessionId("minecraft:farmer").orElseThrow().baseCostSmallUc());

        workplaces.mergeConfigFromJson("""
                {"workplaces":[{"professionId":"minecraft:farmer","workstationBlockId":"minecraft:composter","archetype":"FARMER","baseCostSmallUc":420}]}
                """);
        assertEquals(420L, workplaces.getByProfessionId("minecraft:farmer").orElseThrow().baseCostSmallUc());
    }

    @Test
    void legalTenderRegistryDecomposesCustomHighNotesAndPreservesMheraAlias() {
        LegalTenderRegistry tenders = LegalTenderRegistry.createDefault();
        assertEquals(1L, tenders.valueOf("mnera:coin_1"));
        assertEquals(1L, tenders.valueOf("mhera:coin"));
        assertEquals(1_000L, tenders.valueOf("mnera:coin_1000"));
        assertEquals(9, tenders.allTenders().size());

        tenders.register(new LegalTenderSpec(
                "bankmod:sovereign_bond",
                "bankmod:bond_100k",
                List.of("bankmod:bond_alias"),
                100_000L,
                true,
                true,
                null,
                null,
                64,
                null));

        assertEquals(100_000L, tenders.valueOf("bankmod:bond_100k"));
        assertEquals(100_000L, tenders.valueOf("bankmod:bond_alias"));

        Map<LegalTenderSpec, Integer> breakdown = tenders.decompose(201_011L);
        long reconstructed = 0L;
        for (Map.Entry<LegalTenderSpec, Integer> e : breakdown.entrySet()) {
            reconstructed += e.getKey().faceValueUc() * e.getValue();
        }
        assertEquals(201_011L, reconstructed);
        assertEquals(2, breakdown.get(tenders.getById("bankmod:sovereign_bond").orElseThrow()));
        assertEquals(1, breakdown.get(tenders.getById("mnera:coin_1000").orElseThrow()));
        assertEquals(1, breakdown.get(tenders.getById("mnera:coin_10").orElseThrow()));
        assertEquals(1, breakdown.get(tenders.getById("mnera:coin_1").orElseThrow()));

        // Currency exchange SPI
        CurrencyExchangeRegistry exchanges = new CurrencyExchangeRegistry();
        exchanges.register(new CurrencyExchangeProvider() {
            @Override
            public String providerId() {
                return "emeralds:exchange";
            }

            @Override
            public int priority() {
                return 10;
            }

            @Override
            public String currencyId() {
                return "minecraft:emerald";
            }

            @Override
            public ExchangeQuote quoteToUc(long foreignAmount) {
                long gross = foreignAmount * 100L;
                long fee = Math.max(1L, gross / 20L);
                return new ExchangeQuote(currencyId(), foreignAmount, gross - fee, fee, 95.0, true, null);
            }

            @Override
            public ExchangeQuote quoteFromUc(long ucAmount) {
                long fee = Math.max(1L, ucAmount / 20L);
                long units = Math.max(0L, (ucAmount - fee) / 100L);
                return new ExchangeQuote(currencyId(), ucAmount, units, fee, 0.0095, true, null);
            }
        });
        CurrencyExchangeProvider.ExchangeQuote q = exchanges.quoteToUc("minecraft:emerald", 5L);
        assertTrue(q.supported());
        assertEquals(475L, q.outputAmount());
        assertEquals(25L, q.feeUc());
    }

    @Test
    void multiIngredientMintRecipePrimitivePolicyAndDynamicArbitrageFloor() {
        // 3-ingredient alloy recipe + order-independent backtracking match
        MintRecipe triAlloy = new MintRecipe(
                "addon:tri_alloy_note",
                List.of(
                        MintIngredient.ofItem("minecraft:gold_ingot", 2),
                        MintIngredient.ofItem("minecraft:diamond", 1),
                        MintIngredient.ofItem("minecraft:amethyst_shard", 4)),
                CurrencyDenomination.X1000,
                1,
                120,
                4_800,
                null,
                false);
        assertEquals(3, triAlloy.ingredients().size());

        MintRecipeRegistry registry = MintRecipeRegistry.createDefault();
        registry.register(triAlloy);

        // Input slots deliberately scrambled + empty slot 0 (exact bijection with 3 occupied slots)
        List<MintRecipeRegistry.SlotInput> slots = List.of(
                new MintRecipeRegistry.SlotInput("", 0),
                new MintRecipeRegistry.SlotInput("minecraft:amethyst_shard", 8),
                new MintRecipeRegistry.SlotInput("minecraft:gold_ingot", 4),
                new MintRecipeRegistry.SlotInput("minecraft:diamond", 2));
        Optional<MintRecipeRegistry.MultiMatchResult> matched =
                registry.findMatch(slots, (item, tag) -> false, mod -> true, false);
        assertTrue(matched.isPresent());
        assertEquals("addon:tri_alloy_note", matched.get().recipe().id());
        assertEquals(0, matched.get().consumePerSlot()[0]);
        assertEquals(4, matched.get().consumePerSlot()[1]);
        assertEquals(2, matched.get().consumePerSlot()[2]);
        assertEquals(1, matched.get().consumePerSlot()[3]);

        // Unrelated extra occupied slot prevents accidental partial-setup consumption
        List<MintRecipeRegistry.SlotInput> withUnrelated = List.of(
                new MintRecipeRegistry.SlotInput("minecraft:dirt", 64),
                new MintRecipeRegistry.SlotInput("minecraft:amethyst_shard", 8),
                new MintRecipeRegistry.SlotInput("minecraft:gold_ingot", 4),
                new MintRecipeRegistry.SlotInput("minecraft:diamond", 2));
        assertTrue(registry.findMatch(withUnrelated, (item, tag) -> false, mod -> true, false).isEmpty());

        // PrimitiveMintPolicy dynamically permits a high-value recipe when overridden
        PrimitiveMintPolicyRegistry.global().register(
                "addon:allow_custom_primitive",
                10,
                (ingredients, unitFaceValueUc, reqMod) ->
                        ingredients.size() == 1
                                && "addon:primitive_token".equals(ingredients.get(0).spec())
                                ? Optional.of(true)
                                : Optional.empty());
        assertTrue(MintRecipe.inferDefaultPrimitiveAllowed(
                List.of(MintIngredient.ofItem("addon:primitive_token", 1)),
                CurrencyDenomination.X1000.value(),
                null));

        // Dynamic MintArbitrageRegistry + live GoodsCatalog (NO static GoodsCatalog.createDefault() snapshot!)
        GoodsCatalog liveCatalog = GoodsCatalog.createDefault();
        liveCatalog.register(TradeGood.builder("custom_ore", "addon:mythril_ore", "mining", 50L).build());
        liveCatalog.register(TradeGood.builder("custom_ingot", "addon:mythril_ingot", "metal", 100L).build());
        liveCatalog.register(TradeGood.builder("custom_catalyst", "addon:catalyst", "mining", 5L).build());

        MintRecipeRegistry customMints = new MintRecipeRegistry();
        customMints.register(new MintRecipe(
                "addon:mythril_solo_coin",
                List.of(MintIngredient.ofItem("addon:mythril_ingot", 1)),
                CurrencyDenomination.X1000,
                1,
                100,
                2_000,
                null,
                false));
        customMints.register(new MintRecipe(
                "addon:catalyst_combo",
                List.of(
                        MintIngredient.ofItem("addon:rare_gem", 1),
                        MintIngredient.ofItem("addon:catalyst", 1)),
                CurrencyDenomination.X500,
                1,
                100,
                2_000,
                null,
                false));

        MintArbitrageRegistry arb = MintArbitrageRegistry.createDefault();
        arb.registerPrecursor("addon:mythril_ore", "addon:mythril_ingot", 1);

        MacroEconomyEngine engine = new MacroEconomyEngine();
        engine.setMintRecipeRegistry(customMints, null);
        engine.setGoodsCatalog(liveCatalog);
        engine.setMintArbitrageRegistry(arb);

        // Precursor maps addon:mythril_ore -> addon:mythril_ingot (1000 UC * 1.10 = 1100 UC floor!)
        long oreFloor = engine.computeMintingArbitrageFloor("addon:mythril_ore");
        assertEquals(1_100L, oreFloor);

        // Dynamic live GoodsCatalog change: when catalyst is cheap (5 UC), addon:rare_gem gets full 550 UC floor;
        // when catalyst's intrinsic value rises to 1000 UC via MintArbitrageRegistry JSON, catalyst carries the value!
        long rareGemFloorCheapCatalyst = engine.computeMintingArbitrageFloor("addon:rare_gem");
        assertEquals(550L, rareGemFloorCheapCatalyst);

        arb.mergeFromJson("""
                {
                  "intrinsicValues": {
                    "addon:catalyst": 1000
                  }
                }
                """, false);
        long rareGemFloorExpensiveCatalyst = engine.computeMintingArbitrageFloor("addon:rare_gem");
        assertTrue(rareGemFloorExpensiveCatalyst < rareGemFloorCheapCatalyst,
                "Dynamic MintArbitrageRegistry update must immediately recalculate multi-ingredient arbitrage floor");
    }
}
