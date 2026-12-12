package com.monetera.mnera.village;

import static org.junit.jupiter.api.Assertions.*;

import com.monetera.mnera.api.event.EconomyEventBus;
import com.monetera.mnera.api.ledger.AccountScopeRegistry;
import com.monetera.mnera.api.ledger.LedgerService;
import com.monetera.mnera.api.ledger.VillageAccountAdapter;
import com.monetera.mnera.core.BankAccountManager;
import com.monetera.mnera.core.GoodsCatalog;
import com.monetera.mnera.core.JsonLite;
import com.monetera.mnera.core.MacroEconomyEngine;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

final class BasketPanelTest {
    private final String village = UUID.randomUUID().toString();
    private final BasketPanel.Entry delivery = line("d", true, 8, 10);
    private final BasketPanel.Entry extra = line("d2", true, 6, 16);
    private final BasketPanel.Entry coal = line("coal", false, 19, 3);
    private final BasketPanel.Entry wool = line("wool", false, 6, 7);
    private final List<BasketPanel.Entry> orders = List.of(delivery, extra, coal, wool);

    private static BasketPanel.Entry line(String id, boolean delivery, int left, long price) {
        return new BasketPanel.Entry(id, delivery, "test:" + id, "", left, price);
    }

    @Test
    void hubSettlesOnlyChosenRowsAtNetAndNeverResubmitsAClosedDraft() {
        Editor ui = new Editor(false);
        ui.panel.sync(village, orders, 0, 0, true);
        assertNull(ui.click(275, 133));
        assertTrue(ui.writes.contains("need_delivery"));
        assertNull(ui.click(19, 94)); // second delivery
        assertNull(ui.click(19, 76)); // replaces it
        assertNull(ui.click(128, 58));
        assertNull(ui.click(19, 76));
        assertNull(ui.click(275, 133));
        assertTrue(ui.writes.contains("village_short"));
        assertNull(ui.click(19, 94));
        assertNull(ui.click(275, 133));
        assertTrue(ui.writes.contains("even"));
        String request = ui.click(275, 133);
        assertTrue(ui.writes.contains("confirm"));
        assertTrue(ui.writes.contains("bank"));
        var payload = JsonLite.parseObject(request);
        assertEquals(village, payload.get("village"));
        assertEquals("d", payload.get("deliver"));
        assertEquals(1, JsonLite.getInt(payload, "qty", -1));
        assertEquals(0, JsonLite.getLong(payload, "net", -1));
        var purchases = JsonLite.asObject(payload.get("buy"));
        assertEquals(2, purchases.size());
        assertEquals(1, JsonLite.getInt(purchases, "coal", 0));
        assertEquals(1, JsonLite.getInt(purchases, "wool", 0));
        var prices = JsonLite.asObject(payload.get("prices"));
        assertEquals(3, prices.size());
        assertEquals(10, JsonLite.getLong(prices, "d", 0));
        assertFalse(prices.containsKey("d2"));
        assertFalse(ui.panel.active());
        assertNull(ui.click(275, 133));
    }

    @Test
    void confirmedSnapshotPayloadIsAcceptedByServerWithEmptyTreasuryAndWallet() {
        UUID owner = UUID.randomUUID();
        VillageRecord record = new VillageRecord(UUID.fromString(village), "minecraft:overworld", "Port",
                new BlockPos3i(0, 64, 0), BiomeStyle.PLAINS);
        record.establishPartnership(owner, null, 0);
        record.setHubDeployed(true);
        record.setVillageBalance(0);
        List<Map<String, Object>> rows = new ArrayList<>();
        for (BasketPanel.Entry e : orders) {
            OrderSide side = e.delivery() ? OrderSide.VILLAGE_BUYS : OrderSide.VILLAGE_SELLS;
            record.addOrder(new VillageTradeOrder(e.id(), side, e.item(), e.id(), "", e.left(),
                    0, e.price(), 0, 168000, false, false));
            rows.add(Map.of("id", e.id(), "side", side.name(), "itemId", e.item(),
                    "totalQty", e.left(), "fulfilledQty", 0, "unitPrice", e.price()));
        }
        Editor ui = new Editor(false);
        ui.panel.sync(Map.of("villageId", village, "orders", rows, "playerBankBalance", 0, "villageBalance", 0), true);
        ui.click(19, 76);
        ui.click(128, 58);
        ui.click(19, 76);
        ui.click(19, 94);
        ui.click(275, 133);
        String request = ui.click(275, 133);
        assertNotNull(request);

        BankAccountManager bank = new BankAccountManager();
        bank.getOrCreatePersonal(owner, "owner");
        MacroEconomyEngine economy = new MacroEconomyEngine();
        LedgerService ledger = new LedgerService(bank, economy,
                VillageAccountAdapter.fromMap(Map.of(record.getVillageId(), record)),
                AccountScopeRegistry.createDefault(), new EconomyEventBus());
        record.getStorage().insertExternal(delivery.item(), 1, "");
        var result = BasketSettlement.settle(record, owner, request, bank, ledger, economy, new GoodsCatalog(),
                5, 5, o -> slot -> slot.matchesItem(o.itemId()),
                o -> new BasketSettlement.Product("", 64), () -> true);
        assertTrue(result.success(), result.status());
        assertEquals(0, result.net());
        assertEquals(0, bank.getActiveBalance(owner));
        assertEquals(0, record.getVillageBalance());
        assertEquals(0, record.getStorage().countInInbound(delivery.item()));
        assertEquals(1, record.getStorage().countInOutbound(coal.item()));
        assertEquals(1, record.getStorage().countInOutbound(wool.item()));
    }

    @Test
    void compactAndLargeHubsCanSelectTwoPurchasesWithNativeHitBoxes() {
        for (var layout : List.of(HubLayout.fit(320, 240), HubLayout.fit(427, 240), HubLayout.fit(854, 480))) {
            Editor ui = new Editor(false);
            ui.panel.layout(11, 51, layout.bodyWidth(), layout.bottom() - 51);
            ui.panel.sync(village, orders, 100, 100, true);
            String request = null;
            record Step(String action, int row) {}
            for (Step step : List.of(new Step("check", 0), new Step("buy", 0), new Step("check", 0),
                    new Step("check", 1), new Step("plus", 1), new Step("confirm", 0), new Step("confirm", 0))) {
                ui.panel.draw(ui, 0, 0);
                String key = step.action();
                int row = step.row();
                int[] point = ui.panel.actionPoint(key, row);
                assertNotNull(point, key);
                assertTrue(ui.panel.contains(point[0], point[1]));
                request = ui.panel.click(point[0], point[1], false);
            }
            var buy = JsonLite.asObject(JsonLite.parseObject(request).get("buy"));
            assertEquals(2, JsonLite.getInt(buy, "wool", 0));
        }
    }

    @Test
    void remoteChecksPowerAndBankAndSupportsShiftAndMax() {
        Editor ui = new Editor(true);
        ui.panel.sync(village, orders, 20, 0, false);
        assertNull(ui.click(86, 82));
        assertNull(ui.click(133, 62));
        assertNull(ui.click(86, 82));
        assertNull(ui.click(232, 82, true)); // 1 + 16
        assertNull(ui.click(205, 176));
        assertTrue(ui.writes.contains("bank_short"));
        ui.panel.sync(village, orders, 20, 100, false);
        assertNull(ui.click(205, 176));
        assertTrue(ui.writes.contains("power"));
        ui.panel.sync(village, orders, 20, 100, true);
        assertNull(ui.click(207, 82)); // full remaining quantity
        assertNull(ui.click(184, 82)); // 19 - 1
        assertNull(ui.click(205, 176));
        assertTrue(ui.writes.contains("pay"));
        var payload = JsonLite.parseObject(ui.click(205, 176));
        assertEquals(-44, JsonLite.getLong(payload, "net", -1));
        assertEquals(18, JsonLite.getInt(JsonLite.asObject(payload.get("buy")), "coal", 0));
    }

    @Test
    void newQuoteMissingOrderOrSwitchingVillageDiscardsConfirmation() {
        for (List<BasketPanel.Entry> updated : List.of(List.of(delivery), orders,
                List.of(delivery, line("coal", false, 19, 4)), List.of(delivery, line("coal", false, 1, 3)))) {
            Editor ui = new Editor(false);
            ui.panel.sync(village, orders, 10, 0, true);
            ui.click(19, 76);
            ui.click(128, 58);
            ui.click(19, 76);
            ui.click(310, 76);
            assertNull(ui.click(275, 133));
            assertTrue(ui.writes.contains("receive"));
            ui.panel.sync(updated == orders ? "other" : village, updated, 10, 0, true);
            assertNull(ui.click(275, 133));
            assertFalse(ui.writes.contains("confirm"));
            assertTrue(ui.writes.contains(updated == orders ? "need_delivery" : "changed"));
        }
    }

    @Test
    void paginationRetainsIndividualPurchasesAndNeverWrapsCurrency() {
        Editor ui = new Editor(false);
        List<BasketPanel.Entry> rows = new ArrayList<>(orders);
        rows.add(line("iron", false, 100, 4));
        rows.add(line("stone", false, 13, 2));
        ui.panel.sync(village, rows, 10, 30, true);
        ui.click(19, 76);
        ui.click(128, 58);
        ui.click(19, 76);
        ui.click(308, 58);
        ui.click(19, 76);
        ui.click(275, 133);
        var payload = JsonLite.parseObject(ui.click(275, 133));
        assertEquals(5, JsonLite.getLong(payload, "net", -1));
        ui.panel.open();
        ui.panel.sync(village, List.of(delivery, line("expensive", false, 9, Long.MAX_VALUE)),
                Long.MAX_VALUE, Long.MAX_VALUE, true);
        ui.click(19, 76);
        ui.click(128, 58);
        ui.click(264, 76);
        assertNull(ui.click(275, 133));
        assertTrue(ui.writes.contains("large"));
        ui.click(192, 56);
        assertFalse(ui.panel.active());
    }

    private static final class Editor implements IndustryPanel.Display {
        final BasketPanel panel;
        final List<String> writes = new ArrayList<>();

        Editor(boolean remote) {
            panel = new BasketPanel(remote);
            panel.open();
        }

        String click(int x, int y) { return click(x, y, false); }

        String click(int x, int y, boolean shift) {
            writes.clear();
            panel.draw(this, x, y);
            return panel.click(x, y, shift);
        }

        @Override public void rect(int x, int y, int w, int h, int color) {}
        @Override public void text(String text, int x, int y, int width, float scale, int color) {}
        @Override public String translate(String key, Object... args) {
            writes.add(key.substring(key.lastIndexOf('.') + 1));
            return key;
        }
        @Override public String itemName(String id) { return id; }
        @Override public void item(String id, int x, int y) {}
    }
}
