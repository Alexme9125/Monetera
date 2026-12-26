package com.monetera.mnera.village;

import static org.junit.jupiter.api.Assertions.*;

import com.monetera.mnera.api.event.EconomyEventBus;
import com.monetera.mnera.api.ledger.AccountScopeRegistry;
import com.monetera.mnera.api.ledger.LedgerService;
import com.monetera.mnera.api.ledger.VillageAccountAdapter;
import com.monetera.mnera.core.BankAccountManager;
import com.monetera.mnera.core.GoodsCatalog;
import com.monetera.mnera.core.GoodsCategory;
import com.monetera.mnera.core.JsonLite;
import com.monetera.mnera.core.MacroEconomyEngine;
import com.monetera.mnera.core.TradeGood;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

final class TagDeliveryTest {
    private static final String OAK = "minecraft:oak_log", BIRCH = "minecraft:birch_log";
    private static final String SPRUCE = "minecraft:spruce_log", PLANKS = "minecraft:oak_planks";
    private static final String LOGS = "#minecraft:logs";
    private final GoodsCatalog goods = new GoodsCatalog();
    private final MacroEconomyEngine economy = new MacroEconomyEngine();
    private final UUID player = UUID.randomUUID();
    private final VillageRecord village = new VillageRecord(UUID.randomUUID(), "minecraft:overworld", "Test",
            new BlockPos3i(0, 64, 0), BiomeStyle.PLAINS);
    private final CooperationHubStorage storage = village.getStorage();

    TagDeliveryTest() {
        goods.register(TradeGood.builder("test:logs", OAK, GoodsCategory.FORESTRY, 11).optionalTag(LOGS).build());
        village.establishPartnership(player, null, 0);
        village.setHubDeployed(true);
        village.setVillageBalance(100);
        village.setDeliveryMatcher(o -> s -> goods.matchesDelivery(o.displayHint(), o.itemId(), o.optionalTag(),
                s.itemId(), (id, tag) -> "minecraft:logs".equals(tag) && Set.of(BIRCH, SPRUCE).contains(id)));
        village.addOrder(new VillageTradeOrder("d", OrderSide.VILLAGE_BUYS, OAK, "test:logs", "",
                10, 0, 5L, 0, 168_000L, false, false));
    }

    private VillageRecord.TradeExecutionResult deliver(int amount) {
        return village.executeBuyOrderAndRecord("d", amount, null, economy, goods);
    }

    @Test
    void legacyOrderRecordsOnlyAcceptedSlotsAndCombinesRepeatedVariants() {
        storage.setSlotRaw(0, SlotStack.of(PLANKS, 2));
        storage.setSlotRaw(1, SlotStack.of(BIRCH, 2));
        storage.setSlotRaw(2, SlotStack.of(SPRUCE, 1));
        storage.setSlotRaw(3, SlotStack.of(BIRCH, 4));
        village.setVillageBalance(25L);
        var result = deliver(8);
        assertTrue(result.success());
        assertEquals(5, result.executedQty());
        assertEquals(25, result.totalCurrency());
        assertEquals(0, village.getVillageBalance());
        assertEquals(2, storage.countInInbound(PLANKS));
        assertEquals(2, storage.countInInbound(BIRCH));
        assertEquals(4, village.finance().held(BIRCH));
        assertEquals(1, village.finance().held(SPRUCE));
        assertEquals(0, village.finance().held(OAK));
        assertEquals(4.0 / 32, economy.getNetSupplyFlow(BIRCH));
        assertEquals(1.0 / 32, economy.getNetSupplyFlow(SPRUCE));
        assertEquals(0, economy.getNetSupplyFlow(OAK));
        assertEquals(55, economy.rollingGoodsCirculation());
        assertFalse(deliver(1).success());
        assertEquals(55, economy.rollingGoodsCirculation());
    }

    @Test
    void sameTagCannotSpendUnrelatedPayrollAndBlockedSlotsStayIntact() {
        String source = PayrollDelivery.marker(village.getVillageId());
        storage.setSlotRaw(0, new SlotStack(BIRCH, 2, source));
        storage.setSlotRaw(1, SlotStack.of(SPRUCE, 1));
        village.finance().payroll(OAK, 10);
        assertEquals(1, deliver(3).executedQty());
        assertEquals(10, village.finance().recoverable(OAK));
        assertEquals(new SlotStack(BIRCH, 2, source), storage.getSlot(0).orElseThrow());
        assertFalse(deliver(2).success());
        village.finance().payroll(BIRCH, 5);
        assertEquals(1, deliver(2).executedQty());
        assertEquals(0, village.finance().recoverable(BIRCH));
        assertEquals(10, village.finance().recoverable(OAK));
        assertEquals(new SlotStack(BIRCH, 1, source), storage.getSlot(0).orElseThrow());
        assertEquals(90, village.getVillageBalance());
        assertEquals(22, economy.rollingGoodsCirculation());
    }

    @Test
    void insufficientSpaceForAllVariantsRejectsTheWholeDelivery() {
        for (int i = 0; i < 511; i++) village.finance().acquired("test:stock_" + i, 1, 1);
        storage.setSlotRaw(3, SlotStack.of(BIRCH, 1));
        storage.setSlotRaw(4, SlotStack.of(SPRUCE, 1));
        assertFalse(deliver(2).success());
        assertEquals(1, storage.countInInbound(BIRCH));
        assertEquals(1, storage.countInInbound(SPRUCE));
        assertEquals(100, village.getVillageBalance());
        assertEquals(0, village.findOrder("d").orElseThrow().fulfilledQty());
        assertEquals(0, economy.rollingGoodsCirculation());
        assertTrue(deliver(1).success());
        assertEquals(1, village.finance().held(BIRCH));
    }

    @Test
    void basketUsesActualInputsAgainstOneSaleWithOnePayment() {
        BankAccountManager bank = new BankAccountManager();
        bank.getOrCreatePersonal(player, "buyer");
        LedgerService ledger = new LedgerService(bank, economy,
                VillageAccountAdapter.fromMap(Map.of(village.getVillageId(), village)),
                AccountScopeRegistry.createDefault(), new EconomyEventBus());
        village.addOrder(new VillageTradeOrder("s", OrderSide.VILLAGE_SELLS, PLANKS, "", "",
                10, 0, 4, 0, 168_000L, false, false));
        String request = JsonLite.toJson(Map.of("village", village.getVillageId().toString(), "deliver", "d",
                "qty", 3, "buy", Map.of("s", 2), "prices", Map.of("d", 5, "s", 4), "net", 7));
        storage.insertExternal(BIRCH, 2, "");
        storage.insertExternal(SPRUCE, 1, "");
        var result = BasketSettlement.settle(village, player, request, bank, ledger, economy, goods,
                1, 1, village::matches, o -> new BasketSettlement.Product("", 64), () -> true);
        assertTrue(result.success(), result.status());
        assertEquals(7, bank.getActiveBalance(player));
        assertEquals(93, village.getVillageBalance());
        assertEquals(2, storage.countInOutbound(PLANKS));
        assertEquals(2, village.finance().held(BIRCH));
        assertEquals(1, village.finance().held(SPRUCE));
        assertEquals(0, village.finance().held(OAK));
        assertEquals(2.0 / 32, economy.getNetSupplyFlow(BIRCH));
        assertEquals(1.0 / 32, economy.getNetSupplyFlow(SPRUCE));
        assertEquals(-2.0 / 32, economy.getNetSupplyFlow(PLANKS));
        assertEquals(41, economy.rollingGoodsCirculation());
    }

    @Test
    void basketShowsAcceptedTagOnlyOverDeliveryIcons() {
        var panel = new BasketPanel(false);
        var delivery = new OrderBoard.Line("d", true, OAK, "", LOGS, 4, 0, 3, false, false, false);
        var sale = new OrderBoard.Line("s", false, PLANKS, "", LOGS, 2, 0, 4, false, false, false);
        panel.sync(village.getVillageId().toString(), List.of(delivery, sale), 10, 10, true);
        panel.add(delivery, 1);
        panel.add(sale, 1);
        panel.open();
        var display = new IndustryPanel.Display() {
            @Override public void rect(int x, int y, int w, int h, int color) {}
            @Override public void text(String text, int x, int y, int w, float scale, int color) {}
            @Override public void item(String id, int x, int y) {}
            @Override public String itemName(String id) { return id; }
            @Override public String translate(String key, Object... args) {
                return key.endsWith(".accepts_tag") ? String.valueOf(args[0]) : key;
            }
        };
        for (int width : List.of(309, 500)) {
            panel.layout(10, 50, width, width == 309 ? 95 : 255);
            panel.draw(display, 0, 0);
            int[] first = panel.actionPoint("check", 0), second = panel.actionPoint("check", 1);
            panel.draw(display, first[0] + 7, first[1]);
            assertTrue(panel.tooltip().contains(OAK));
            assertTrue(panel.tooltip().contains(LOGS));
            panel.draw(display, second[0] + 7, second[1]);
            assertTrue(panel.tooltip().contains(PLANKS));
            assertFalse(panel.tooltip().contains(LOGS));
        }
        panel.close();
        assertTrue(panel.tooltip().isEmpty());
    }
}
