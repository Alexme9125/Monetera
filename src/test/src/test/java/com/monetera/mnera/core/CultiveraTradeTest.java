package com.monetera.mnera.core;

import static org.junit.jupiter.api.Assertions.*;

import com.monetera.mnera.api.ledger.LedgerService;
import com.monetera.mnera.api.ledger.VillageAccountAdapter;
import com.monetera.mnera.village.BasketSettlement;
import com.monetera.mnera.village.BiomeStyle;
import com.monetera.mnera.village.BlockPos3i;
import com.monetera.mnera.village.OrderSide;
import com.monetera.mnera.village.VillageProjects;
import com.monetera.mnera.village.VillageRecord;
import com.monetera.mnera.village.VillageTradeOrder;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CultiveraTradeTest {
    private static final String CORN = "cvera:corn";
    private static final String FIBER = "cvera:flax_fiber";
    private static final int WEEK = 168_000;
    private final GoodsCatalog catalog = GoodsCatalog.createDefault();
    private final UUID player = UUID.randomUUID();

    private VillageRecord village() {
        var village = new VillageRecord(UUID.randomUUID(), "minecraft:overworld", "Mill",
                new BlockPos3i(0, 64, 0), BiomeStyle.PLAINS);
        village.establishPartnership(player, null, 500);
        village.setHubDeployed(true);
        return village;
    }

    private static boolean fromCultivera(TradeGood good) {
        return good.id().startsWith("mnera:cvera_");
    }

    @Test
    void missingProviderOrMissingItemCannotBeReplacedByAnUnrelatedCropMod() {
        var absent = catalog.getAvailableGoods(id -> true, mod -> !mod.equals("cvera"),
                tag -> Optional.of("other:corn"));
        assertTrue(absent.stream().noneMatch(CultiveraTradeTest::fromCultivera));
        var missingCorn = catalog.getAvailableGoods(id -> !id.equals(CORN), "cvera"::equals,
                tag -> Optional.of("other:corn"));
        assertEquals(16, missingCorn.stream().filter(CultiveraTradeTest::fromCultivera).count());
        var active = catalog.getAvailableGoods(id -> true, "cvera"::equals).stream()
                .filter(CultiveraTradeTest::fromCultivera).toList();
        assertEquals(18, active.size());
        assertEquals(16, active.stream().map(TradeGood::itemId).distinct().count());
        assertEquals(List.of(FIBER), active.stream().filter(TradeGood::longTerm).map(TradeGood::itemId).toList());
        assertTrue(GoodsAudit.review(active, null, catalog).isEmpty());
        for (var g : active) {
            assertEquals("cvera", g.requiredModId());
            assertEquals(g.category() == GoodsCategory.AGRICULTURE, g.interchangeable(), g.id());
            if (!g.interchangeable()) {
                assertFalse(g.isSellableByVillage(), g.id());
                assertFalse(catalog.matchesDelivery(g.id(), g.itemId(), "#c:foods/bread",
                        "minecraft:bread", (item, tag) -> true), g.id());
            }
        }
    }

    @Test
    void cropsChangeDirectionAndWinesOnlyAppearAtTheirOwnLevels() {
        var gen = new DemandGenerator(catalog, MneraConfig.defaults());
        var economy = new MacroEconomyEngine();
        var seen = new HashSet<String>();
        var random = new Random(325);
        for (int level = 1; level <= 10; level++) {
            for (Season season : Season.values()) {
                for (int draw = 0; draw < 32; draw++) {
                    var demand = gen.generate(level, "plains", 10_000, IndustrialTier.TIER_5, season,
                            economy, id -> true, "cvera"::equals, null, null, null, random);
                    var items = new HashSet<String>();
                    for (var order : demand.allOrders()) {
                        if (!order.itemId().startsWith("cvera:")) continue;
                        var g = catalog.getById(order.goodId()).orElseThrow();
                        seen.add(g.id());
                        assertTrue(items.add(g.itemId()), g.id());
                        assertTrue(order.quantity() > 0 && order.quantity() <= g.weeklyLimit());
                        if (g.isSellableByVillage()) {
                            assertEquals(g.isOffSeason(season), order.canonicalSide() == OrderSide.VILLAGE_BUYS);
                        }
                        if (g.itemId().contains("/wine/")) {
                            assertTrue(level >= 5);
                            assertEquals(level <= 7 ? "cvera:bottle/wine/wheat_beer/young"
                                    : "cvera:bottle/wine/red_wine/aged", g.itemId());
                        }
                    }
                }
            }
        }
        assertEquals(18, seen.size());
    }

    @Test
    void cropsHaveOffSeasonDemandButPreparedFoodIsAvailableAllYearOnceUnlocked() {
        var grain = catalog.getById("mnera:cvera_sorghum").orElseThrow();
        var urban = catalog.getById("mnera:cvera_sorghum_demand").orElseThrow();
        assertTrue(GoodsEligibility.seasonal(grain, false, 1, "savanna", 0, Set.of(), true, Season.SUMMER).isEmpty());
        assertFalse(GoodsEligibility.seasonal(grain, false, 1, "savanna", 0, Set.of(), true, Season.WINTER).isEmpty());
        assertTrue(GoodsEligibility.seasonal(grain, true, 1, "savanna", 0, Set.of(), true, Season.WINTER).isEmpty());
        assertTrue(GoodsEligibility.seasonal(urban, true, 7, "desert", 0, Set.of(), false, Season.NONE).isEmpty());
        var porridge = catalog.getById("mnera:cvera_bowl_sorghum_porridge").orElseThrow();
        assertFalse(GoodsEligibility.seasonal(porridge, true, 4, "taiga", 0, Set.of(), true, Season.WINTER).isEmpty());
        for (var season : Season.allFourSeasons()) {
            assertTrue(GoodsEligibility.seasonal(porridge, true, 4, "taiga", 1, Set.of(), true, season).isEmpty());
        }
    }

    @Test
    void mixedCornSettlesOnceAndLowFundsLeaveUnpaidItemsInStorage() {
        catalog.setItemTagResolver(item -> item.equals(CORN) ? List.of("forge:crops/corn") : List.of());
        var corn = catalog.getAvailableGoods(id -> true, "cvera"::equals).stream()
                .filter(g -> g.id().equals("mnera:cvera_corn_demand")).findFirst().orElseThrow();
        var v = village();
        v.setVillageBalance(13);
        v.addOrder(new VillageTradeOrder("corn", OrderSide.VILLAGE_BUYS, CORN, corn.id(), "",
                4, 0, 4, 0, WEEK, true, false, false, corn.optionalTag()));
        v.setDeliveryMatcher(order -> slot -> catalog.matchesDelivery(order.displayHint(), order.itemId(),
                order.optionalTag(), slot.itemId(), (item, tag) -> item.equals("other:corn") && tag.equals("c:crops/corn")));
        var hub = v.getStorage();
        hub.insertExternal(CORN, 2, "");
        hub.insertExternal("other:corn", 2, "");
        hub.insertExternal("cvera:corn_kernels", 1, "");
        var econ = new MacroEconomyEngine();
        var trade = v.executeBuyOrderAndRecord("corn", 4, null, econ, catalog);
        assertEquals(3, trade.executedQty());
        assertEquals(12, trade.totalCurrency());
        assertEquals(1, v.getVillageBalance());
        assertEquals(1, trade.updatedOrder().remainingQty());
        assertEquals(2, v.finance().held(CORN));
        assertEquals(1, v.finance().held("other:corn"));
        assertEquals(1, hub.countInInbound("other:corn"));
        assertEquals(1, hub.countInInbound("cvera:corn_kernels"));
        assertFalse(v.executeBuyOrderFromInbound("corn", 1).success());
        v.adjustVillageBalance(3);
        assertEquals(1, v.executeBuyOrderFromInbound("corn", 4).executedQty());
        assertEquals(0, v.getVillageBalance());
    }

    @Test
    void basketRejectsWrongVintageAndDoesNotReturnPackaging() {
        var wine = catalog.getById("mnera:cvera_bottle_wine_red_wine_aged").orElseThrow();
        var v = village();
        v.addOrder(new VillageTradeOrder("wine", OrderSide.VILLAGE_BUYS, wine.itemId(), wine.id(),
                "", 4, 0, 13, 0, WEEK, false, false));
        v.addOrder(new VillageTradeOrder("glass", OrderSide.VILLAGE_SELLS, "minecraft:glass", "mnera:glass",
                "", 2, 0, 4, 0, WEEK, false, false));
        var bank = new BankAccountManager();
        bank.getOrCreatePersonal(player, "Grower");
        var economy = new MacroEconomyEngine();
        var ledger = new LedgerService(bank, economy, VillageAccountAdapter.fromMap(Map.of(v.getVillageId(), v)));
        String request = JsonLite.toJson(Map.of("village", v.getVillageId().toString(), "deliver", "wine",
                "qty", 1, "prices", Map.of("wine", 13, "glass", 4), "buy", Map.of("glass", 1), "net", 9));
        var hub = v.getStorage();
        String young = "cvera:bottle/wine/red_wine/young";
        hub.insertExternal(young, 1, "");
        for (boolean valid : List.of(false, true)) {
            if (valid) hub.insertExternal(wine.itemId(), 1, "");
            var result = BasketSettlement.settle(v, player, request, bank, ledger, economy, catalog, 1, 1,
                    o -> s -> catalog.matchesDelivery(o.displayHint(), o.itemId(), o.optionalTag(),
                            s.itemId(), (item, tag) -> true),
                    o -> new BasketSettlement.Product("", 64), () -> true);
            assertEquals(valid, result.success(), result.status());
            assertEquals(valid ? 491 : 500, v.getVillageBalance());
            assertEquals(valid ? 1 : 0, hub.countInOutbound("minecraft:glass"));
            assertEquals(1, hub.countInInbound(young));
            assertEquals(0, hub.countInInbound(wine.itemId()));
            assertEquals(0, hub.countInOutbound("minecraft:glass_bottle"));
        }
    }

    @Test
    void fiberContractSurvivesReloadAndDropsOutWhenCultiveraIsRemoved() {
        var goods = new GoodsCatalog();
        catalog.allGoods().stream().filter(CultiveraTradeTest::fromCultivera).forEach(goods::register);
        var cfg = MneraConfig.defaults();
        var gen = new DemandGenerator(goods, cfg);
        var economy = new MacroEconomyEngine();
        var random = new Random(56);
        var v = village();
        gen.initializeProjects(v, economy, id -> true, "cvera"::equals, null, null, Season.NONE, 0, random);
        assertEquals(1, v.projects().offers().size());
        var view = v.projects().snapshot(v, true, cfg);
        String request = view.get("revision") + "/" + view.get("fee") + "/0/-1";
        assertEquals("signed", v.projects().select(v, true, request, new BankAccountManager(), economy, cfg, 0, null));
        String saved = JsonLite.toJson(v.projects().save());
        var restored = village();
        restored.projects().restore(saved);
        restored.setLevel(10);
        gen.refresh(restored, IndustrialTier.TIER_5, Season.WINTER, economy, id -> true, "cvera"::equals,
                null, null, null, Set.of(), WEEK, WEEK, random);
        var orders = restored.getActiveOrders().stream().filter(o -> o.itemId().equals(FIBER)).toList();
        assertEquals(1, orders.size());
        assertTrue(VillageProjects.isLongTerm(orders.get(0).orderId()));
        assertEquals(32, orders.get(0).totalQty());
        gen.refresh(restored, IndustrialTier.TIER_5, Season.SPRING, economy, id -> false, mod -> false,
                null, null, null, Set.of(), 2L * WEEK, 2L * WEEK, random);
        assertTrue(restored.projects().offers().isEmpty());
        assertTrue(restored.getActiveOrders().isEmpty());
    }
}
