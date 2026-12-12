package com.monetera.mnera.core;

import static org.junit.jupiter.api.Assertions.*;

import com.monetera.mnera.core.DemandGenerator.GeneratedOrder;
import com.monetera.mnera.village.BiomeStyle;
import com.monetera.mnera.village.BlockPos3i;
import com.monetera.mnera.village.VillageProjects;
import com.monetera.mnera.village.VillageRecord;
import com.monetera.mnera.village.VillageTradeOrder;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

final class SeasonalPurchaseIncomeTest {
    @SuppressWarnings("deprecation")
    private static GeneratedOrder quote(boolean buying, int quantity, long price, long base) {
        return new GeneratedOrder("order", buying ? DemandGenerator.OrderSide.VILLAGE_BUYS
                : DemandGenerator.OrderSide.VILLAGE_SELLS, "test:part", "test:part", "", "",
                GoodsCategory.INDUSTRIAL, quantity, price, base, false, false);
    }

    @Test
    void incomeHistoryAndTreasurySurplusAreAlternativesAndNeverAdded() {
        var basket = List.of(quote(true, 4, 640, 640));
        assertArrayEquals(new int[]{4}, DemandGenerator.seasonalQuantities(basket, -1, 0, 350));
        assertArrayEquals(new int[]{1}, DemandGenerator.seasonalQuantities(basket, 0, 350, 350));
        assertArrayEquals(new int[]{1}, DemandGenerator.seasonalQuantities(basket, 1279, 350, 350));
        assertArrayEquals(new int[]{2}, DemandGenerator.seasonalQuantities(basket, 1280, 1630, 350));
        assertArrayEquals(new int[]{3}, DemandGenerator.seasonalQuantities(basket, 0, 2270, 350));
        assertArrayEquals(new int[]{4}, DemandGenerator.seasonalQuantities(basket, 2560, 0, 350));
        assertArrayEquals(new int[]{4}, DemandGenerator.seasonalQuantities(basket, 0, 2910, 350));
    }

    @Test
    void expensivePurchasesShareOneEstimateAtActualQuotesAndKeepOneUnitEach() {
        var basket = List.of(quote(true, 5, 100, 100), quote(true, 3, 400, 320),
                quote(true, 1, 500, 460), quote(true, 50, 150, 99), quote(false, 7, 500, 500));
        // One of each expensive purchase costs 1,000 UC. 600 of the 1,200 UC extra value
        // buys half the remaining units. The cheap staple and sale are unaffected.
        assertArrayEquals(new int[]{3, 2, 1, 50, 7}, DemandGenerator.seasonalQuantities(basket, 1600, 0, 350));
        assertArrayEquals(new int[]{1, 1, 1, 50, 7}, DemandGenerator.seasonalQuantities(basket, 0, 0, 350));
        assertArrayEquals(new int[]{5, 3, 1, 50, 7}, DemandGenerator.seasonalQuantities(basket, 2200, 0, 350));
        // Largest fractional remainder is too costly. The cheaper whole item fits.
        assertArrayEquals(new int[]{3, 1, 1, 50, 7}, DemandGenerator.seasonalQuantities(basket, 1350, 0, 350));
    }

    @Test
    void customCatalogCostsCannotOverflowOrExceedTheOriginalQuantity() {
        var huge = List.of(quote(true, Integer.MAX_VALUE, Long.MAX_VALUE / 3, 500));
        assertArrayEquals(new int[]{3}, DemandGenerator.seasonalQuantities(huge, Long.MAX_VALUE, 0, 350));
        var floors = List.of(quote(true, 2, Long.MAX_VALUE, 500), quote(true, 3, Long.MAX_VALUE, 500));
        assertArrayEquals(new int[]{1, 1}, DemandGenerator.seasonalQuantities(floors, Long.MAX_VALUE, 0, 350));
    }

    @Test
    void refreshUsesOnlyCompletedWeeksAndLeavesContractsSalesSelectionAndPricesIntact() {
        MneraConfig config = MneraConfig.defaults();
        GoodsCatalog goods = new GoodsCatalog();
        goods.register(TradeGood.builder("test:bulk", "test:bulk", GoodsCategory.METAL, 200)
                .longTerm(true).sellable(false).buyable(true).weeklyLimit(6).build());
        goods.register(TradeGood.builder("test:cheap", "test:cheap", GoodsCategory.AGRICULTURE, 3)
                .sellable(false).buyable(true).weeklyLimit(45).build());
        goods.register(TradeGood.builder("test:expensive", "test:expensive", GoodsCategory.INDUSTRIAL, 400)
                .sellable(false).buyable(true).weeklyLimit(5).build());
        goods.register(TradeGood.builder("test:sale", "test:sale", GoodsCategory.METAL, 1200)
                .weeklyLimit(8).build());
        DemandGenerator generator = new DemandGenerator(goods, config);
        MacroEconomyEngine economy = new MacroEconomyEngine(config);
        VillageRecord village = new VillageRecord(UUID.randomUUID(), "minecraft:overworld", "Port",
                new BlockPos3i(0, 64, 0), BiomeStyle.PLAINS);
        village.establishPartnership(UUID.randomUUID(), null, 500);
        village.setHubDeployed(true);
        village.setLevel(7);
        generator.initializeProjects(village, economy, id -> true, id -> false, null, null, Season.NONE,
                0L, new Random(42));
        var preview = village.projects().snapshot(village, true, config);
        String request = preview.get("revision") + "/" + preview.get("fee") + "/0/-1";
        assertEquals("signed", village.projects().select(village, true, request, new BankAccountManager(),
                economy, config, 0L, null));

        List<VillageTradeOrder> initial = refresh(generator, village, economy, 0);
        assertEquals(4, initial.size());
        assertEquals(5, find(initial, "test:expensive").totalQty());
        assertTrue(VillageProjects.isLongTerm(find(initial, "test:bulk").orderId()));
        assertEquals(6, find(initial, "test:bulk").totalQty());
        village.finance().closeWeek();
        village.finance().recordIncome(100_000L);
        List<VillageTradeOrder> slow = refresh(generator, village, economy, 1);
        assertEquals(initial.size(), slow.size());
        for (VillageTradeOrder previous : initial) {
            VillageTradeOrder now = find(slow, previous.displayHint());
            assertEquals(previous.unitPrice(), now.unitPrice());
            assertEquals(previous.side(), now.side());
            assertEquals(previous.displayHint().equals("test:expensive") ? 1 : previous.totalQty(), now.totalQty());
        }
        village.finance().closeWeek();
        assertEquals(5, find(refresh(generator, village, economy, 2), "test:expensive").totalQty());
        assertEquals(500L, village.getVillageBalance());
    }

    private static VillageTradeOrder find(List<VillageTradeOrder> orders, String goodId) {
        return orders.stream().filter(order -> order.displayHint().equals(goodId)).findFirst().orElseThrow();
    }

    private static List<VillageTradeOrder> refresh(DemandGenerator generator, VillageRecord village,
            MacroEconomyEngine economy, long week) {
        generator.refresh(village, IndustrialTier.TIER_0, Season.NONE, economy, id -> true, id -> false,
                null, null, null, Set.of(), week * 168000, week * 168000, new Random(123));
        return List.copyOf(village.getActiveOrders());
    }
}
