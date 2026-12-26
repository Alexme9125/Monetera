package com.monetera.mnera.village;

import static org.junit.jupiter.api.Assertions.*;

import com.monetera.mnera.village.OrderBoard.Control;
import com.monetera.mnera.village.OrderBoard.Line;
import com.monetera.mnera.village.OrderBoard.Quantity;
import com.monetera.mnera.village.ProjectPicker.Filter;
import com.monetera.mnera.village.TerminalLayout.Box;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

final class OrderBoardTest {
    @Test
    void directionAndPeriodAreIndependentOfThePriceModifier() {
        var picker = new ProjectPicker();
        List<Object> orders = List.of(
                Map.of("side", "VILLAGE_SELLS", "id", "old", "seasonalBonus", false),
                Map.of("side", "VILLAGE_BUYS", "id", "wheat"),
                Map.of("side", "VILLAGE_SELLS", "id", "contract_1", "seasonalBonus", true),
                Map.of("side", "VILLAGE_BUYS", "id", "contract_2"));
        assertEquals(2, picker.orders(orders).size());
        picker.select(Filter.BUY);
        assertEquals("wheat", picker.orders(orders).get(0).get("id"));
        picker.select(Filter.LONG);
        assertTrue(picker.selected(Filter.BUY));
        assertEquals("contract_2", picker.orders(orders).get(0).get("id"));
        picker.select(Filter.SELL);
        assertEquals("contract_1", picker.orders(orders).get(0).get("id"));
        picker.select(Filter.SEASONAL);
        assertEquals("old", picker.orders(orders).get(0).get("id"));
        picker.select(Filter.ALL);
        assertEquals(2, picker.orders(orders).size());
    }

    @Test
    void changingSidesCannotConfirmAnOldOfferAndDeferredGoodsAreNotTradable() {
        var picker = new ProjectPicker();
        picker.sync(Map.of("revision", "r", "slots", 3, "fee", 200, "manager", true, "rows", List.of(
                Map.of("id", "sale", "side", "VILLAGE_SELLS"),
                Map.of("id", "pending", "side", "VILLAGE_BUYS", "deferred", true, "signed", true),
                Map.of("id", "new", "side", "VILLAGE_BUYS"))));
        picker.select(Filter.PICK);
        assertTrue(picker.buying());
        assertFalse(picker.enabled(Filter.ALL));
        assertFalse(picker.enabled("pending"));
        assertNull(picker.click("new"));
        picker.select(Filter.SELL);
        assertEquals(1, picker.orders(null).size());
        picker.select(Filter.BUY);
        assertNull(picker.click("new"));
        assertEquals("r/200/2/-1", picker.click("new"));
        picker.select(Filter.LONG);
        assertTrue(picker.orders(null).isEmpty());
        assertEquals(1, picker.deferred());
        assertEquals("gui.mnera.projects.waiting", picker.emptyKey());
        picker.select(Filter.SELL);
        assertEquals(0, picker.deferred());
        assertEquals("gui.mnera.projects.no_contracts", picker.emptyKey());
    }

    @Test
    void playerActionsAndQuotesRespectDirectionFundsAndRemainingQuantity() {
        var picker = new ProjectPicker();
        var delivery = new Line("gold", true, "gold", "", "", 9, 3, 30, true, true, true);
        var purchase = new Line("paper", false, "paper", "", "", 10, 0, 4, false, false, false);
        assertFalse(delivery.enabled(picker, 29));
        assertTrue(delivery.enabled(picker, 30));
        assertEquals("gui.mnera.order.sell", delivery.action(picker, 30));
        assertTrue(purchase.enabled(picker, 0));
        assertEquals("gui.mnera.order.buy", purchase.action(picker, 0));
        assertEquals(6, Quantity.SIXTEEN.count(delivery));
        assertEquals(10, Quantity.ALL.count(purchase));
        var done = new Line("end", true, "gold", "", "", 20, 20, 30, false, false, false);
        assertFalse(done.enabled(picker, 2000));
        assertEquals("gui.mnera.terminal.done", done.action(picker, 2000));
        var display = new Bounds();
        delivery.draw(display, new Box(0, 0, 440, 24), 300, false, Quantity.SIXTEEN, 65, (x, y, u) -> {}, "SUMMER");
        assertTrue(display.labels.contains("gui.mnera.order.receive[2, 60]"));
    }

    @Test
    void localGoodsAndSeasonalDemandUseDistinctSpritesWithoutLosingTooltipText() {
        var seasons = List.of("none", "spring", "SUMMER", "autumn", "winter", "fall");
        for (boolean buying : List.of(true, false)) {
            var line = new Line("test", buying, "item", "", "", 10, 0, 5, false, true, true);
            var expected = List.of(buying ? 190 : 180, 200, 210, 220, 230, 220);
            for (int i = 0; i < seasons.size(); i++) {
                List<Integer> icons = new ArrayList<>();
                line.draw(new Bounds(), new Box(0, 0, 440, 24), 300, false, Quantity.ONE, 5,
                        (x, y, u) -> icons.add(u), seasons.get(i));
                assertEquals(List.of(expected.get(i), buying ? 170 : 160), icons);
            }
            var tips = line.details(new Bounds(), false);
            String direction = buying ? "buy" : "sell";
            assertTrue(tips.contains("gui.mnera.order.tooltip.season_" + direction + "[]"));
            assertTrue(tips.contains("gui.mnera.order.tooltip.biome_" + direction + "[]"));
        }
    }

    @Test
    void tradeControlsLabelsAndPagingStaySeparateAtEveryHubSize() {
        for (int w = 320; w <= 480; w++) {
            for (int h : new int[]{240, 251, 252, 253, 256, 276, 300, 332}) {
                var layout = HubLayout.fit(w, h);
                for (boolean picking : List.of(false, true)) {
                    var picker = new ProjectPicker();
                    if (picking) picker.select(Filter.PICK);
                    var display = new Bounds();
                    for (var filter : Filter.values()) display.add(filter.box(layout.filters()));
                    for (var control : Control.values()) {
                        boolean visible = switch (control) {
                            case BACK, RESET -> picking;
                            case PREVIOUS, NEXT -> true;
                            default -> !picking;
                        };
                        if (visible) display.add(control.box(layout));
                    }
                    OrderBoard.footer(display, layout, picker, 0, 28);
                    for (int i = 0; i < layout.rows(); i++) {
                        Box row = layout.orderRow(i);
                        assertTrue(row.bottom() <= layout.orderFooter().y());
                        var line = new Line("test", true, "item", "", "", 64, 12, 25, false, true, true);
                        int y = layout.rowContentY(i);
                        display.add(new Box(15, y, 16, 16));
                        display.add(new Box(layout.actionX(), y, layout.actionWidth(), 15));
                        if (!picking) {
                            display.add(layout.autoButton(i));
                            display.add(layout.cartButton(i));
                        }
                        line.draw(display, row, picking ? layout.actionX() : layout.autoButton(i).x(), picking,
                                Quantity.SIXTEEN, 200, (x, iconY, u) -> display.add(new Box(x, iconY, 8, 8)), "WINTER");
                    }
                }
            }
        }
    }

    private static final class Bounds implements IndustryPanel.Display {
        private final List<Box> occupied = new ArrayList<>();
        private final List<String> labels = new ArrayList<>();

        void add(Box b) {
            assertTrue(b.w() > 0 && b.h() > 0);
            for (var old : occupied) {
                if (b.x() < old.right() && old.x() < b.right() && b.y() < old.bottom() && old.y() < b.bottom())
                    fail(b + " overlaps " + old);
            }
            occupied.add(b);
        }

        @Override public void text(String value, int x, int y, int width, float scale, int color) {
            labels.add(value);
            add(new Box(x, y, width, 8));
        }

        @Override public void rect(int x, int y, int w, int h, int color) {
            assertTrue(w > 0 && h > 0);
        }

        @Override public String translate(String key, Object... args) { return key + List.of(args); }
        @Override public String itemName(String id) { return id; }
        @Override public void item(String id, int x, int y) { add(new Box(x, y, 16, 16)); }
    }
}
