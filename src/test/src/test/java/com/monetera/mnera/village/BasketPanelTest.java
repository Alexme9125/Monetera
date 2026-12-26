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
import com.monetera.mnera.village.OrderBoard.Line;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

final class BasketPanelTest {
    private final String village = UUID.randomUUID().toString();
    private final Line delivery = line("d", true, 8, 10);
    private final Line extra = line("d2", true, 6, 16);
    private final Line coal = line("coal", false, 19, 3);
    private final Line wool = line("wool", false, 6, 7);
    private final List<Line> orders = List.of(delivery, extra, coal, wool);

    private static Line line(String id, boolean delivery, int left, long price) {
        return new Line(id, delivery, "test:" + id, "", "", left, 0, price, false, false, false);
    }

    private static Map<String, Long> quote(Line line, long n) {
        return Map.of("qty", n, "price", line.price(), "left", (long) line.left());
    }

    @Test
    void checkedLinesOnlyLeaveTheCartAfterAcknowledgment() {
        var ui = new Editor(false);
        ui.panel.sync(village, orders, 0, 0, true);
        ui.panel.add(delivery, 1);
        ui.panel.add(extra, 1);
        ui.panel.add(coal, 1);
        ui.panel.add(wool, 1);
        ui.panel.open();
        ui.draw();
        assertTrue(ui.writes.contains("village_short"));
        assertNull(ui.panel.actionPoint("confirm", 0));
        ui.click("check", 1);
        var request = ui.checkout();
        assertTrue(ui.writes.contains("even"));
        assertEquals(village, request.get("village"));
        assertEquals(Map.of("d", quote(delivery, 1)), request.get("sell"));
        assertEquals(Map.of("coal", quote(coal, 1), "wool", quote(wool, 1)), request.get("buy"));
        assertEquals(0L, request.get("net"));
        ui.draw();
        assertNull(ui.panel.actionPoint("confirm", 0));
        assertEquals(4, ui.panel.size());
        ui.panel.result("outbound");
        assertEquals(4, ui.panel.size());
        ui.draw();
        assertTrue(ui.writes.contains("outbound"));
        ui.checkout();
        ui.panel.result("ok");
        assertEquals(1, ui.panel.size());
        assertEquals(1, ui.panel.count(extra.id()));
        assertEquals(0, ui.panel.count(coal.id()));
    }

    @Test
    void confirmedSnapshotPayloadIsAcceptedOnceWithEmptyTreasuryAndWallet() {
        UUID owner = UUID.randomUUID();
        var record = new VillageRecord(UUID.fromString(village), "minecraft:overworld", "Port",
                new BlockPos3i(0, 64, 0), BiomeStyle.PLAINS);
        record.establishPartnership(owner, null, 0);
        record.setHubDeployed(true);
        record.setVillageBalance(0);
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Line e : orders) {
            OrderSide side = e.buying() ? OrderSide.VILLAGE_BUYS : OrderSide.VILLAGE_SELLS;
            record.addOrder(new VillageTradeOrder(e.id(), side, e.item(), e.id(), "", e.left(),
                    0, e.price(), 0, 168000, false, false));
            rows.add(Map.of("id", e.id(), "side", side.name(), "itemId", e.item(),
                    "totalQty", e.left(), "fulfilledQty", 0, "unitPrice", e.price()));
        }
        var ui = new Editor(false);
        ui.panel.sync(Map.of("villageId", village, "orders", rows, "playerBankBalance", 0, "villageBalance", 0), true);
        ui.panel.add(delivery, 1);
        ui.panel.add(coal, 1);
        ui.panel.add(wool, 1);
        ui.panel.open();
        String request = JsonLite.toJson(ui.checkout());
        var bank = new BankAccountManager();
        bank.getOrCreatePersonal(owner, "owner");
        var economy = new MacroEconomyEngine();
        var ledger = new LedgerService(bank, economy, VillageAccountAdapter.fromMap(Map.of(record.getVillageId(), record)),
                AccountScopeRegistry.createDefault(), new EconomyEventBus());
        record.getStorage().insertExternal(delivery.item(), 2, "");
        for (int i = 0; i < 2; i++) {
            var result = BasketSettlement.settle(record, owner, request, bank, ledger, economy, new GoodsCatalog(),
                    5, 5, o -> slot -> slot.matchesItem(o.itemId()),
                    o -> new BasketSettlement.Product("", 64), () -> true);
            assertEquals(i == 0, result.success(), result.status());
            assertEquals(0, result.net());
            assertEquals(0, bank.getActiveBalance(owner));
            assertEquals(0, record.getVillageBalance());
            assertEquals(1, record.getStorage().countInInbound(delivery.item()));
            assertEquals(1, record.getStorage().countInOutbound(coal.item()));
            assertEquals(1, record.getStorage().countInOutbound(wool.item()));
        }
    }

    @Test
    void compactAndLargeHubsCanEditAndReviewThenResumeShopping() {
        for (var layout : List.of(HubLayout.fit(320, 240), HubLayout.fit(427, 240), HubLayout.fit(854, 480))) {
            var ui = new Editor(false);
            ui.panel.layout(11, 51, layout.bodyWidth(), layout.bottom() - 51);
            ui.panel.sync(village, orders, 100, 100, true);
            ui.panel.add(coal, 1);
            ui.panel.add(wool, 1);
            ui.panel.open();
            ui.click("plus", 1);
            ui.click("exit", 0);
            assertFalse(ui.panel.active());
            ui.panel.open();
            ui.click("confirm", 0);
            ui.click("edit", 0);
            assertEquals(Map.of("coal", quote(coal, 1), "wool", quote(wool, 2)), ui.checkout().get("buy"));
        }
    }

    @Test
    void remoteChecksPowerAndBankAndSupportsShiftAndMax() {
        var ui = new Editor(true);
        ui.panel.sync(village, orders, 20, 0, false);
        ui.panel.add(delivery, 1);
        ui.panel.add(coal, 1);
        ui.panel.open();
        ui.click("plus", 1, true);
        assertEquals(17, ui.panel.count("coal"));
        ui.draw();
        assertTrue(ui.writes.contains("bank_short"));
        ui.panel.sync(village, orders, 20, 100, false);
        ui.draw();
        assertTrue(ui.writes.contains("power"));
        assertNull(ui.panel.actionPoint("confirm", 0));
        ui.panel.sync(village, orders, 20, 100, true);
        ui.click("max", 1);
        ui.click("minus", 1);
        var request = ui.checkout();
        assertEquals(-44L, request.get("net"));
        assertEquals(Map.of("coal", quote(coal, 18)), request.get("buy"));
    }

    @Test
    void changedTermsRequireFreshSelectionAndSwitchingVillageClearsEverything() {
        for (var fresh : List.of(List.of(delivery), List.of(delivery, line("coal", false, 19, 4)),
                List.of(delivery, line("coal", false, 1, 3)))) {
            var ui = new Editor(false);
            ui.panel.sync(village, orders, 10, 0, true);
            ui.panel.add(delivery, 1);
            ui.panel.add(coal, 2);
            ui.panel.open();
            ui.click("confirm", 0);
            ui.panel.sync(village, fresh, 10, 0, true);
            ui.draw();
            assertTrue(ui.writes.contains("changed"));
            assertEquals(1, ui.panel.count("d"));
            assertNotNull(ui.panel.actionPoint("check", 0));
            ui.panel.sync("other", orders, 10, 0, true);
            assertFalse(ui.panel.active());
            assertEquals(0, ui.panel.size());
        }
    }

    @Test
    void fullCartFitsBothLoadersAndOnlySellReceiptsNeverAdvertiseOutboundItems() {
        var ui = new Editor(true);
        List<Line> rows = new ArrayList<>();
        for (int i = 0; i < 32; i++) rows.add(line("contract_" + UUID.randomUUID(), i < 16, 120000, 1234567));
        ui.panel.sync(village, rows, 0, 0, true);
        rows.forEach(line -> ui.panel.add(line, 100000));
        ui.panel.open();
        var full = ui.checkout();
        assertEquals(16, JsonLite.asObject(full.get("sell")).size());
        assertEquals(16, JsonLite.asObject(full.get("buy")).size());
        assertTrue(JsonLite.toJson(full).length() <= 4096);
        ui.panel.result("ok");
        ui.draw();
        assertTrue(ui.writes.contains("sent"));
        ui.panel.sync(village, orders, 100, 0, true);
        ui.panel.add(delivery, 1);
        ui.checkout();
        ui.panel.result("ok");
        ui.draw();
        assertTrue(ui.writes.contains("sold"));
        assertFalse(ui.writes.contains("sent"));
    }

    @Test
    void paginationRemovalOverflowAndCartLimit() {
        var ui = new Editor(false);
        List<Line> rows = new ArrayList<>();
        for (int i = 0; i < 17; i++) rows.add(line("p" + i, false, 4, 1));
        ui.panel.sync(village, rows, 10, 30, true);
        rows.forEach(line -> ui.panel.add(line, 1));
        assertEquals(16, ui.panel.size());
        ui.panel.open();
        ui.click("next", 0);
        ui.click("remove", 0);
        assertEquals(0, ui.panel.count("p2"));
        assertEquals(15, ui.panel.size());
        ui.click("all", 0);
        ui.draw();
        assertNull(ui.panel.actionPoint("confirm", 0));
        ui.click("all", 0);
        ui.click("clear", 0);
        assertEquals(0, ui.panel.size());
        Line expensive = line("expensive", false, 9, Long.MAX_VALUE);
        ui.panel.sync(village, List.of(delivery, expensive), Long.MAX_VALUE, Long.MAX_VALUE, true);
        ui.panel.add(expensive, 2);
        ui.draw();
        assertTrue(ui.writes.contains("large"));
        assertNull(ui.panel.actionPoint("confirm", 0));
    }

    private static final class Editor implements IndustryPanel.Display {
        final BasketPanel panel;
        final List<String> writes = new ArrayList<>();

        Editor(boolean remote) { panel = new BasketPanel(remote); }
        void draw() {
            writes.clear();
            panel.draw(this, 0, 0);
        }
        String click(String action, int row) { return click(action, row, false); }
        String click(String action, int row, boolean shift) {
            draw();
            int[] point = panel.actionPoint(action, row);
            assertNotNull(point, action);
            assertTrue(panel.contains(point[0], point[1]));
            return panel.click(point[0], point[1], shift);
        }
        Map<String, Object> checkout() {
            assertNull(click("confirm", 0));
            String request = click("confirm", 0);
            assertNotNull(request);
            return JsonLite.parseObject(request);
        }
        @Override public void rect(int x, int y, int w, int h, int color) { assertTrue(w > 0 && h > 0); }
        @Override public void text(String text, int x, int y, int width, float scale, int color) { assertTrue(width > 0); }
        @Override public String translate(String key, Object... args) {
            writes.add(key.substring(key.lastIndexOf('.') + 1));
            return key;
        }
        @Override public String itemName(String id) { return id; }
        @Override public void item(String id, int x, int y) {}
    }
}
