package com.monetera.mnera.core;

import static org.junit.jupiter.api.Assertions.*;

import com.monetera.mnera.api.MneraRegistryApi;
import com.monetera.mnera.api.commerce.TagGoodsRegistry;
import com.monetera.mnera.api.commerce.TagGoodsRule;
import com.monetera.mnera.village.BiomeStyle;
import com.monetera.mnera.village.BlockPos3i;
import com.monetera.mnera.village.OrderSide;
import com.monetera.mnera.village.VillageProjects;
import com.monetera.mnera.village.VillageRecord;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

final class GoodsIntegrationTest {
    private static final String A = "alpha:tin";
    private static final String B = "beta:tin";
    private static final String C = "gamma:tin";
    private static final String TAG = "#c:ingots/tin";
    private static final String RULE = """
            {"rules":[{"id":"sample:tin","tag":"#forge:ingots/tin","price":6,"direction":"buy",
             "longTerm":true,"weeklyLimit":3,"excludeItemIds":["gamma:tin"]}]}
            """;
    private final TagGoodsRegistry rules = new TagGoodsRegistry();
    private final GoodsCatalog catalog = new GoodsCatalog().setTagGoodsRegistry(rules);
    private final MneraConfig cfg = MneraConfig.defaults();
    private final MacroEconomyEngine economy = new MacroEconomyEngine(cfg);

    private static Collection<String> members(String tag) {
        return switch (tag) {
            case "forge:ingots/tin" -> List.of(A);
            case "c:ingots/tin" -> List.of(B, C);
            case "#forge:ingots/tin", "#c:ingots/tin", "#ingots/tin" -> List.of(A, B, C);
            case "#sample:tin", "sample:tin" -> List.of(C, B);
            case "c:ingots", "forge:ingots" -> List.of(A, B, "other:gold");
            default -> List.of();
        };
    }

    private static boolean match(String item, String tag) {
        return members(tag).contains(item);
    }

    private List<TradeGood> available() {
        return catalog.getAvailableGoods(id -> !id.startsWith("absent:"), m -> false, null, GoodsIntegrationTest::members);
    }

    private VillageRecord village() {
        var v = new VillageRecord(UUID.randomUUID(), "minecraft:overworld", "Test",
                new BlockPos3i(0, 64, 0), BiomeStyle.PLAINS);
        v.establishPartnership(UUID.randomUUID(), null, 500);
        v.setHubDeployed(true);
        v.setLevel(10);
        return v;
    }

    private void refresh(VillageRecord v, int week) {
        new DemandGenerator(catalog, cfg).refresh(v, IndustrialTier.TIER_5, Season.WINTER, economy,
                id -> true, mod -> true, null, GoodsIntegrationTest::members, null, Set.of(),
                week * 168000L, week * 168000L, new Random(week));
    }

    @Test
    void shortSyntaxRoundTripsAndAllowsConditionalLongOverrides() {
        var goods = GoodsCatalog.createDefault("example"::equals);
        goods.mergeFromJson("""
                {"item":"local:x","direction":"buy","price":3,"whenModLoaded":
                {"example":{"basePrice":5,"sellable":true}}}
                """);
        var g = goods.getById("local:x").orElseThrow();
        assertTrue(g.isSellableByVillage() && g.isBuyableByVillage());
        assertEquals(5, g.basePrice());
        assertEquals(g, TradeGood.fromDataMap(g.toDataMap()));
        goods.mergeFromJson("""
                {"itemId":"local:y","basePrice":17,"isSellableByVillage":false,
                 "whenModLoaded":{"example":{"price":9,"direction":"both"}}}
                """);
        g = goods.getById("local:y").orElseThrow();
        assertEquals(9, g.basePrice());
        assertTrue(g.isSellableByVillage() && g.isBuyableByVillage());
    }

    @Test
    void aBrokenFileCannotEraseTheOldCatalogOrApplyHalfAnOverlay() {
        catalog.mergeFromJson("""
                {"item":"sample:old","price":7,"direction":"sell"}
                """);
        for (String bad : List.of("\"price\":0", "\"price\":0.5", "\"direction\":\"bogus\"",
                "\"direction\":\"buy\",\"sellable\":true", "\"price\":2,\"basePrice\":3")) {
            String file = "{\"replace\":true,\"goods\":[{\"item\":\"sample:new\"},{\"item\":\"sample:x\"," + bad + "}]}";
            assertThrows(IllegalArgumentException.class, () -> catalog.mergeFromJson(file));
            assertTrue(catalog.getById("sample:old").isPresent());
            assertTrue(catalog.getById("sample:new").isEmpty());
        }
        rules.mergeFromJson(RULE);
        assertThrows(IllegalArgumentException.class, () -> rules.mergeFromJson("""
                {"replace":true,"rules":[{"tag":"#a:b"},{"tag":"#a:c","direction":"typo"}]}
                """));
        assertTrue(rules.getById("sample:tin").isPresent());
    }

    @Test
    void recordsWinningConfigurationDisabledEntriesAndProvider() {
        String id = "sample:pricing";
        try {
            MneraRegistryApi.registerTradeGood(TradeGood.builder(id, A, GoodsCategory.METAL, 4).build());
            String row = """
                    {"id":"sample:pricing","item":"alpha:tin","price":5,"direction":"buy"}
                    """;
            catalog.mergeFromJson(row, "a:mnera/goods/first.json");
            catalog.mergeFromJson(row.replace("5", "8"), "config/mnera/custom_goods.json");
            catalog.mergeSeasonsOverlayJson("{\"sample:pricing\":[\"WINTER\"]}", "a:seasons");
            assertEquals(List.of("Java API", "a:mnera/goods/first.json", "config/mnera/custom_goods.json",
                    "seasons a:seasons"), catalog.sources(id, A));
            assertEquals(8, catalog.getById(id).orElseThrow().basePrice());
            catalog.mergeFromJson("{\"id\":\"sample:pricing\",\"disabled\":true}", "b:hide");
            assertTrue(catalog.getById(id).isEmpty());
            assertTrue(catalog.knownIds(A).contains(id));
            assertTrue(catalog.sources(id, A).contains("b:hide (disabled)"));
            assertNotNull(MneraRegistryApi.registeredTradeGood(id));
        } finally {
            MneraRegistryApi.unregisterTradeGood(id);
        }
    }

    @Test
    void inferOnlyUnambiguousMaterialsAndRespectExactOnlyOptOut() {
        assertEquals(TAG, DeliveryTags.infer(List.of("forge:ingots/tin", "c:ingots", TAG, "x:machines")));
        assertEquals("", DeliveryTags.infer(List.of("c:ingots", "c:tools/wrench", "minecraft:planks")));
        assertEquals("", DeliveryTags.infer(List.of("c:ingots/tin", "forge:ingots/iron")));
        catalog.setItemTagResolver(id -> List.of("forge:ingots/tin"));
        catalog.mergeFromJson("""
                [{"item":"alpha:tin","price":7,"direction":"buy"},
                 {"item":"beta:tin","price":8,"direction":"buy","interchangeable":false}]
                """);
        assertEquals(TAG, available().get(0).optionalTag());
        assertNull(available().get(1).optionalTag());
        assertTrue(catalog.matchesDelivery(A, A, "", B, GoodsIntegrationTest::match));
        assertFalse(catalog.matchesDelivery(B, B, TAG, A, GoodsIntegrationTest::match));
        assertTrue(catalog.matchesDelivery(B, B, "", B, null));
        assertEquals("#forge:ingots/tin", catalog.deliveryTagLabel(A, A, "", true));
        assertEquals("", catalog.deliveryTagLabel(B, B, "", false));
        assertFalse(TradeGood.fromDataMap(available().get(1).toDataMap()).interchangeable());
    }

    @Test
    void expandedEntriesShareOneWeeklyOrderAndOneLongTermSlot() {
        rules.mergeFromJson(RULE, false, "sample:mnera/tag_goods/metals.json");
        var rule = rules.getById("sample:tin").orElseThrow();
        var copy = TagGoodsRule.fromDataMap(rule.toDataMap());
        assertTrue(copy.interchangeable() && copy.longTerm() && copy.isExcluded(C));
        assertEquals(3, copy.weeklyLimit());
        assertEquals(2, available().size());
        var v = village();
        refresh(v, 0);
        assertEquals(1, v.projects().offers().size());
        var offer = v.projects().offers().get(0);
        assertTrue(offer.buying());
        assertEquals(3, offer.quantity());
        assertEquals(1, v.getActiveOrders().size());
        assertEquals(3, v.getActiveOrders().get(0).totalQty());
        assertTrue(catalog.matchesDelivery(offer.id(), offer.itemId(), offer.tag(), B, GoodsIntegrationTest::match));
        assertFalse(catalog.matchesDelivery(offer.id(), offer.itemId(), offer.tag(), C, GoodsIntegrationTest::match));
        assertEquals(6, catalog.findOrderGood(offer.id(), offer.itemId(), true).orElseThrow().basePrice());
        assertEquals(List.of("sample:mnera/tag_goods/metals.json"), catalog.sources(offer.id(), offer.itemId()));
        var view = v.projects().snapshot(v, true, cfg);
        var request = view.get("revision") + "/" + view.get("fee") + "/0/-1";
        assertEquals("deferred", v.projects().select(v, true, request, new BankAccountManager(), economy, cfg, 0,
                GoodsIntegrationTest::members));
        refresh(v, 1);
        assertEquals(1, v.getActiveOrders().size());
        assertTrue(VillageProjects.isLongTerm(v.getActiveOrders().get(0).orderId()));
        assertEquals(3, v.getActiveOrders().get(0).totalQty());
        assertEquals(offer.id(), v.projects().offers().get(0).id());
        rules.clearReloadableLayers();
        assertFalse(catalog.matchesDelivery(offer.id(), offer.itemId(), offer.tag(), C, GoodsIntegrationTest::match));
    }

    @Test
    void broadTagsKeepIndependentItemsDistinctUnlessDeliberatelyOptedIn() {
        rules.mergeFromJson("""
                {"id":"sample:broad","tag":"#c:ingots","direction":"buy","weeklyLimit":2}
                """);
        assertEquals(3, available().size());
        for (var g : available()) assertNull(g.optionalTag());
        var v = village();
        refresh(v, 0);
        assertEquals(3, v.getActiveOrders().size());
        rules.mergeFromJson("""
                {"id":"sample:broad","tag":"#c:ingots","direction":"buy","interchangeable":true}
                """, true);
        refresh(v, 1);
        assertEquals(1, v.getActiveOrders().size());
    }

    @Test
    void overlappingProvidersCannotCreateAnOppositeOrderOrSecondQuota() {
        catalog.mergeFromJson("""
                [{"item":"alpha:tin","price":6,"direction":"sell","tag":"#forge:ingots/tin"},
                 {"item":"beta:tin","price":50,"direction":"buy","tag":"#sample:tin"},
                 {"item":"gamma:tin","price":60,"direction":"buy","tag":"#ingots/tin"}]
                """);
        var v = village();
        refresh(v, 0);
        assertEquals(1, v.getActiveOrders().size());
        assertEquals(OrderSide.VILLAGE_SELLS, v.getActiveOrders().get(0).side());
        assertTrue(DeliveryTags.overlaps(A, "#forge:ingots/tin", B, TAG, null));
        assertTrue(DeliveryTags.overlaps(A, "#sample:tin", B, TAG, GoodsIntegrationTest::members));
    }

    @Test
    void inspectionIsReadOnlyAndExplainsMissingGatesAndAliasMatches() {
        catalog.setItemTagResolver(id -> List.of("forge:ingots/tin"));
        catalog.mergeFromJson("""
                [{"item":"alpha:tin","direction":"buy","minLevel":6,"price":4},
                 {"item":"absent:reed","direction":"sell","requiredModId":"absent","price":5}]
                """, "example:custom");
        var info = new GoodsDiagnostics(catalog, id -> !id.startsWith("absent:"), m -> false,
                t -> Optional.empty(), GoodsIntegrationTest::members, false);
        var v = village();
        v.setLevel(1);
        var lines = String.join(" ", info.inspect(B, v, IndustrialTier.TIER_0, Set.of(), Season.NONE, economy, cfg, 0));
        assertTrue(lines.contains("村庄等级不符") && lines.contains("example:custom") && lines.contains(TAG), lines);
        assertTrue(info.inspect("absent:reed", v, IndustrialTier.TIER_0, Set.of(), Season.NONE, economy, cfg, 0)
                .stream().anyMatch(line -> line.contains("缺少模组 absent")));
        assertFalse(v.projects().initialized());
        assertTrue(v.getActiveOrders().isEmpty());
    }
}
