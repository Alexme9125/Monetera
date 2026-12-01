package com.monetera.mnera.core;

import com.monetera.mnera.api.MneraRegistryApi;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class JsonConfigAndApiTest {

    @AfterEach
    void resetApi() {
        MneraRegistryApi.reset();
    }

    @Test
    void jsonLiteRfc8259RoundTripAndValidation() {
        Map<String, Object> doc = new LinkedHashMap<>();
        doc.put("title", "经贸纪元: \"New Era\"\nLine2");
        doc.put("intVal", 42L);
        doc.put("negVal", -100L);
        doc.put("floatVal", 0.55);
        doc.put("flag", true);
        doc.put("nothing", null);
        doc.put("items", List.of("mhera:coin", "mnera:coin_1000", 123L, false));

        String compact = JsonLite.toJson(doc);
        String pretty = JsonLite.toPrettyJson(doc);

        assertEquals(doc, JsonLite.parseObject(compact));
        assertEquals(doc, JsonLite.parseObject(pretty));

        // Unicode escape decoding
        assertEquals("中文", JsonLite.parse("\"\\u4e2d\\u6587\""));

        // Strict RFC-8259 syntax rejection
        assertThrows(JsonLite.JsonParseException.class, () -> JsonLite.parse("{a: 1}"));
        assertThrows(JsonLite.JsonParseException.class, () -> JsonLite.parse("[1, 2,]"));
        assertThrows(JsonLite.JsonParseException.class, () -> JsonLite.parse("01"));
        assertThrows(JsonLite.JsonParseException.class, () -> JsonLite.parse("{\"a\":1} trailing"));
        assertThrows(JsonLite.JsonParseException.class, () -> JsonLite.parse("\"unterminated"));
    }

    @Test
    void configLoadSaveAndGuardrailClamping(@TempDir Path tempDir) throws Exception {
        Path cfgPath = tempDir.resolve("config/mnera/general.json");
        MneraConfig created = MneraConfig.loadOrCreate(cfgPath);
        assertTrue(Files.exists(cfgPath));
        assertTrue(created.disableMheraMetalFormerCoinRecipe());
        assertTrue(created.enforceIndustrialTierCap());
        assertEquals(0.25, created.minPriceMultiplier(), 1e-6);
        assertEquals(4.00, created.maxPriceMultiplier(), 1e-6);
        assertEquals(168_000, created.demandRefreshTicks());
        assertEquals(3.5, created.weeklyQuantityMultiplier(), 1e-6);
        assertEquals(1.75, created.weeklyRareQuantityMultiplier(), 1e-6);
        assertEquals(500L, created.initialVillageWorkingCapital());
        assertEquals(0.45, created.weeklyMunicipalStipendRatio(), 1e-6);
        assertEquals(18_000, created.expansionIntervalTicks());
        assertEquals(100L, created.negotiationCostUc());

        created.setMinPriceMultiplier(0.40)
                .setMaxPriceMultiplier(3.50)
                .setDisableMheraMetalFormerCoinRecipe(false)
                .setNegotiationCostUc(250L)
                .setWeeklyQuantityMultiplier(4.5)
                .setWeeklyRareQuantityMultiplier(2.25)
                .setInitialVillageWorkingCapital(750L)
                .setWeeklyMunicipalStipendRatio(0.50);
        created.save(cfgPath);

        MneraConfig reloaded = MneraConfig.loadOrCreate(cfgPath);
        assertFalse(reloaded.disableMheraMetalFormerCoinRecipe());
        assertEquals(0.40, reloaded.minPriceMultiplier(), 1e-6);
        assertEquals(3.50, reloaded.maxPriceMultiplier(), 1e-6);
        assertEquals(250L, reloaded.negotiationCostUc());
        assertEquals(4.5, reloaded.weeklyQuantityMultiplier(), 1e-6);
        assertEquals(2.25, reloaded.weeklyRareQuantityMultiplier(), 1e-6);
        assertEquals(750L, reloaded.initialVillageWorkingCapital());
        assertEquals(0.50, reloaded.weeklyMunicipalStipendRatio(), 1e-6);

        // Extreme out-of-range JSON values are safely clamped
        MneraConfig clamped = MneraConfig.fromJson(
                "{\"minPriceMultiplier\": -5, \"maxPriceMultiplier\": 999, \"demandRefreshTicks\": 1,"
                        + "\"weeklyQuantityMultiplier\": 99.0, \"weeklyRareQuantityMultiplier\": 0.05,"
                        + "\"initialVillageWorkingCapital\": 9999999, \"weeklyMunicipalStipendRatio\": 3.5,"
                        + "\"aidGatherTicksSmall\": 0, \"maxQueuedAidProjects\": 99,"
                        + "\"lowUnemploymentThreshold\": 5.0, \"lowUnempRestockMinMult\": 0.5,"
                        + "\"lowUnempRestockMaxMult\": 0.2, \"lowUnempQtyMinMult\": 0.1,"
                        + "\"lowUnempQtyMaxMult\": 99.0}");
        assertEquals(0.05, clamped.minPriceMultiplier(), 1e-6);
        assertEquals(20.0, clamped.maxPriceMultiplier(), 1e-6);
        assertEquals(200, clamped.demandRefreshTicks());
        assertEquals(20.0, clamped.weeklyQuantityMultiplier(), 1e-6);
        assertEquals(0.5, clamped.weeklyRareQuantityMultiplier(), 1e-6);
        assertEquals(100_000L, clamped.initialVillageWorkingCapital());
        assertEquals(1.0, clamped.weeklyMunicipalStipendRatio(), 1e-6);
        assertEquals(20, clamped.aidGatherTicksSmall());
        assertEquals(16, clamped.maxQueuedAidProjects());
        assertEquals(1.0, clamped.lowUnemploymentThreshold(), 1e-6);
        assertEquals(1.0, clamped.lowUnempRestockMinMult(), 1e-6);
        assertEquals(1.0, clamped.lowUnempRestockMaxMult(), 1e-6);
        assertEquals(1.0, clamped.lowUnempQtyMinMult(), 1e-6);
        assertEquals(10.0, clamped.lowUnempQtyMaxMult(), 1e-6);

        // Aid & employment config round-trip persistence
        created.setAidGatherTicksSmall(2_400)
                .setAidGatherTicksLarge(4_800)
                .setAidLaborSpeedPerUnemployed(0.2)
                .setAidMaxLaborSpeedBonus(1.5)
                .setMaxQueuedAidProjects(5)
                .setLowUnemploymentThreshold(0.20)
                .setLowUnempRestockMinMult(1.30)
                .setLowUnempRestockMaxMult(1.60)
                .setLowUnempQtyMinMult(1.20)
                .setLowUnempQtyMaxMult(1.45)
                .setEnableModdedProfessions(false)
                .setModdedProfessionBlacklist(List.of("modx:guard", "badmod:*"));
        created.save(cfgPath);

        MneraConfig reloadedAid = MneraConfig.loadOrCreate(cfgPath);
        assertEquals(2_400, reloadedAid.aidGatherTicksSmall());
        assertEquals(4_800, reloadedAid.aidGatherTicksLarge());
        assertEquals(0.2, reloadedAid.aidLaborSpeedPerUnemployed(), 1e-6);
        assertEquals(1.5, reloadedAid.aidMaxLaborSpeedBonus(), 1e-6);
        assertEquals(5, reloadedAid.maxQueuedAidProjects());
        assertEquals(0.20, reloadedAid.lowUnemploymentThreshold(), 1e-6);
        assertEquals(1.30, reloadedAid.lowUnempRestockMinMult(), 1e-6);
        assertEquals(1.60, reloadedAid.lowUnempRestockMaxMult(), 1e-6);
        assertEquals(1.20, reloadedAid.lowUnempQtyMinMult(), 1e-6);
        assertEquals(1.45, reloadedAid.lowUnempQtyMaxMult(), 1e-6);
        assertFalse(reloadedAid.enableModdedProfessions());
        assertTrue(reloadedAid.isModdedProfessionBlacklisted("modx:guard"));
        assertTrue(reloadedAid.isModdedProfessionBlacklisted("badmod:anything"));
        assertFalse(reloadedAid.isModdedProfessionBlacklisted("create:engineer"));
    }

    @Test
    void configVersionMigrationUpgradesLegacy12000TicksPreservingCustomValues(@TempDir Path tempDir) throws Exception {
        // 1. Legacy v1 config (missing configVersion) with old 12,000 default migrates to 168,000 and bumps to v2
        Path legacyPath = tempDir.resolve("legacy_general.json");
        Files.writeString(legacyPath,
                "{\"demandRefreshTicks\": 12000, \"negotiationCostUc\": 350, \"enforceIndustrialTierCap\": false}");
        MneraConfig migrated = MneraConfig.loadOrCreate(legacyPath);
        assertEquals(MneraConfig.CURRENT_CONFIG_VERSION, migrated.configVersion());
        assertEquals(MneraConfig.DEFAULT_DEMAND_REFRESH_TICKS, migrated.demandRefreshTicks());
        assertEquals(350L, migrated.negotiationCostUc());
        assertFalse(migrated.enforceIndustrialTierCap());
        // Persisted back to disk as v2
        String persistedJson = Files.readString(legacyPath);
        assertTrue(persistedJson.contains("\"configVersion\": 2"));
        assertTrue(persistedJson.contains("\"demandRefreshTicks\": 168000"));

        // 2. Legacy config with custom non-12000 interval preserves the user's custom cadence
        Path customLegacyPath = tempDir.resolve("custom_legacy.json");
        Files.writeString(customLegacyPath, "{\"demandRefreshTicks\": 48000, \"negotiationCostUc\": 200}");
        MneraConfig customMigrated = MneraConfig.loadOrCreate(customLegacyPath);
        assertEquals(MneraConfig.CURRENT_CONFIG_VERSION, customMigrated.configVersion());
        assertEquals(48_000, customMigrated.demandRefreshTicks());
        assertEquals(200L, customMigrated.negotiationCostUc());

        // 3. Explicit v2 config intentionally set to 12,000 is NOT overwritten
        Path v2ExplicitPath = tempDir.resolve("v2_explicit.json");
        Files.writeString(v2ExplicitPath, "{\"configVersion\": 2, \"demandRefreshTicks\": 12000}");
        MneraConfig v2Loaded = MneraConfig.loadOrCreate(v2ExplicitPath);
        assertEquals(2, v2Loaded.configVersion());
        assertEquals(12_000, v2Loaded.demandRefreshTicks());
    }

    @Test
    void goodsCatalogJsonMergeAndSeasonalOverlay(@TempDir Path tempDir) throws Exception {
        GoodsCatalog catalog = GoodsCatalog.createDefault();
        Path customGoodsPath = tempDir.resolve("custom_goods.json");
        assertEquals(0, catalog.loadExternalConfig(customGoodsPath, true));
        assertTrue(Files.exists(customGoodsPath));

        String datapackGoods = """
                {
                  "goods": [
                    {
                      "id": "modx:truffle",
                      "itemId": "modx:truffle",
                      "category": "FOOD_FINE",
                      "basePrice": 75,
                      "minLevel": 7,
                      "maxLevel": 10,
                      "industrialTierRequired": "TIER_1",
                      "harvestSeasons": ["AUTUMN"],
                      "isSellableByVillage": false,
                      "isBuyableByVillage": true,
                      "baseMinQty": 2,
                      "baseMaxQty": 6
                    }
                  ]
                }
                """;
        assertEquals(1, catalog.mergeFromJson(datapackGoods));
        TradeGood truffle = catalog.getById("modx:truffle").orElseThrow();
        assertEquals(75L, truffle.basePrice());
        assertTrue(truffle.isInSeason(Season.AUTUMN));
        assertTrue(truffle.isOffSeason(Season.WINTER));

        // Seasonal overlay overrides harvest seasons for wheat
        String overlay = "{\"seasons\": {\"minecraft:wheat\": [\"SPRING\", \"WINTER\"]}}";
        assertTrue(catalog.mergeSeasonsOverlayJson(overlay) >= 1);
        TradeGood wheat = catalog.getById("mnera:wheat").orElseThrow();
        assertTrue(wheat.isInSeason(Season.WINTER));
        assertTrue(wheat.isOffSeason(Season.SUMMER));
    }

    @Test
    void registryApiExtendsGoodsMintRecipesSeasonsAndIndustrialTiers() {
        // 1. Custom TradeGood
        TradeGood customGood = TradeGood.builder("ext:quantum_tea", "ext:quantum_tea", GoodsCategory.FOOD_FINE, 120)
                .levelRange(7, 10)
                .industrialTier(IndustrialTier.TIER_1)
                .sellable(false)
                .buyable(true)
                .quantityRange(2, 5)
                .build();
        MneraRegistryApi.registerTradeGood(customGood);

        GoodsCatalog catalog = GoodsCatalog.createDefault();
        assertTrue(catalog.getAvailableGoods(id -> true).stream().anyMatch(g -> g.id().equals("ext:quantum_tea")));
        assertFalse(catalog.getAvailableGoods(id -> !id.equals("ext:quantum_tea")).stream().anyMatch(g -> g.id().equals("ext:quantum_tea")));

        // 2. Custom MintRecipe
        MintRecipe customMint = new MintRecipe(
                "ext:brass_mint",
                List.of(MintIngredient.ofItem("create:brass_ingot", 1)),
                CurrencyDenomination.X20,
                1,
                700,
                80,
                null
        );
        MneraRegistryApi.registerMintRecipe(customMint);
        MintRecipeRegistry mintRegistry = MintRecipeRegistry.createDefault();
        var matched = mintRegistry.findMatch("create:brass_ingot", 1, null, 0, null, mod -> true);
        assertTrue(matched.isPresent());
        assertEquals("ext:brass_mint", matched.get().recipe().id());

        // 3. Custom SeasonProvider
        assertEquals(Season.NONE, MneraRegistryApi.resolveSeason("minecraft:overworld"));
        MneraRegistryApi.registerSeasonProvider("custom_cal", dim ->
                "minecraft:overworld".equals(dim) ? Season.AUTUMN : Season.NONE);
        assertEquals(Season.AUTUMN, MneraRegistryApi.resolveSeason("minecraft:overworld"));
        assertEquals(Season.NONE, MneraRegistryApi.resolveSeason("minecraft:the_nether"));

        // 4. Custom IndustrialTierProvider
        assertEquals(IndustrialTier.TIER_0, IndustrialTier.detectFromItemId("mekanism:atomic_disassembler", false));
        MneraRegistryApi.registerIndustrialTierProvider("mekanism", (itemId, mheraLoaded) ->
                "mekanism:atomic_disassembler".equals(itemId) ? IndustrialTier.TIER_4 : IndustrialTier.TIER_0);
        assertEquals(IndustrialTier.TIER_4, IndustrialTier.detectFromItemId("mekanism:atomic_disassembler", false));

        // Verify DemandGenerator seamlessly sees API-registered good
        DemandGenerator gen = new DemandGenerator(catalog, MneraConfig.defaults());
        DemandGenerator.GeneratedDemand demand = gen.generate(
                8, "plains", 50_000L, IndustrialTier.TIER_4, Season.AUTUMN,
                new MacroEconomyEngine(), "ext:quantum_tea"::equals, new Random(7)
        );
        assertEquals(1, demand.buyOrders().size());
        assertEquals("ext:quantum_tea", demand.buyOrders().get(0).itemId());
    }
}
