package com.monetera.mnera.village;

import static org.junit.jupiter.api.Assertions.*;

import com.monetera.mnera.api.service.ServiceButton;
import com.monetera.mnera.api.service.ServiceInput;
import com.monetera.mnera.api.service.ServicePanelView;
import com.monetera.mnera.api.service.ServiceSection;
import com.monetera.mnera.core.JsonLite;
import com.monetera.mnera.village.TerminalLayout.Box;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

final class TerminalPanelTest {
    private static final int[][] SIZES = {{320, 240}, {427, 240}, {566, 306}, {640, 360}, {854, 480}};

    @Test
    void allPagesAndControlsFitAcrossViewportSizesAndVillageCounts() {
        for (var size : SIZES) for (int count : new int[]{1, 16}) {
            var ui = new Client(size, count);
            var l = ui.panel.layout();
            assertEquals(Math.min(620, size[0] - 16), l.width());
            assertEquals(Math.min(376, size[1] - 16), l.height());
            assertEquals(count > 1 && l.width() >= 550, l.rail());
            ui.draw();
            ui.press("gui.mnera.projects.pick");
            ui.draw();
            assertNotNull(ui.panel.projectActionPoint(3));
            if (size[0] >= 640) assertNotNull(ui.panel.projectActionPoint(9));
            ui.press("gui.mnera.hub.filter.sell");
            ui.draw();
            ui.press("gui.mnera.terminal.tab.stock");
            ui.draw();
            ui.press("gui.mnera.terminal.tab.cpi");
            ui.draw();
            assertTrue(ui.panel.marketActive());
            ui.press("gui.mnera.terminal.tab.growth");
            ui.draw();
            ui.press("gui.mnera.hub.tab.aid");
            ui.draw();
            ui.press("gui.mnera.industry.tab");
            ui.draw();
            assertTrue(ui.panel.industryActive());
            ui.press("gui.mnera.terminal.tab.services");
            ui.draw();
            assertTrue(ui.commands.isEmpty());
        }
    }

    @Test
    void villagePickerReachesTheLastVillageAtAllSizesAndDropsAnyDraft() {
        for (var size : SIZES) {
            Client ui = new Client(size, 16);
            ui.pressAt(ui.panel.basketActionPoint("add", 0));
            ui.press("gui.mnera.basket.open");
            ui.basket("check", 0);
            TerminalLayout layout = ui.panel.layout();
            if (!layout.rail()) ui.press("gui.mnera.terminal.level_prefix  >");
            Box area = layout.rail() ? layout.railBox() : layout.full();
            for (int i = 0; i < 4; i++) ui.panel.scroll(area.x() + 6, area.y() + 30, -1);
            ui.draw();
            int y = ui.villageRows.get(ui.villageRows.size() - 1);
            assertTrue(ui.panel.click(area.x() + 10, y, false));
            assertEquals(List.of(TerminalPanel.Command.SELECT_VILLAGE), ui.commands);
            assertEquals("v15", ui.sent);
            assertNull(ui.panel.basketActionPoint("check", 0));
        }
    }

    @Test
    void bothTerminalColumnsSpellOutTheVillageDirection() {
        var ui = new Client(SIZES[4], 1);
        ui.draw();
        assertTrue(ui.writes.contains("gui.mnera.hub.filter.buy"));
        assertTrue(ui.writes.contains("gui.mnera.hub.filter.sell"));
        assertTrue(ui.writes.contains("gui.mnera.order.delivered"));
        assertTrue(ui.writes.contains("gui.mnera.order.purchased"));
    }

    @Test
    void buyingAndSellingSendPlayerCommandsOnlyForTheVisibleSide() {
        for (int[] size : SIZES) {
            var ui = new Client(size, 1);
            ui.wheel();
            ui.press("gui.mnera.hub.filter.buy");
            ui.draw();
            assertFalse(ui.actions.containsKey("gui.mnera.order.buy"));
            ui.pressAt(ui.panel.projectActionPoint(0));
            assertEquals("d0", ui.sent);
            ui.press("gui.mnera.projects.long");
            ui.draw();
            assertNull(ui.panel.projectActionPoint(0));
            assertTrue(ui.writes.contains("gui.mnera.projects.no_contracts"));
            ui.press("gui.mnera.projects.pick");
            assertFalse(ui.actions.containsKey("gui.mnera.basket.open"));
            assertFalse(ui.actions.containsKey("gui.mnera.hub.filter.all"));
            ui.pressAt(ui.panel.projectActionPoint(0));
            ui.press("gui.mnera.hub.filter.sell");
            ui.press("gui.mnera.projects.back");
            ui.press("gui.mnera.projects.seasonal");
            assertFalse(ui.actions.containsKey("gui.mnera.order.sell"));
            ui.pressAt(ui.panel.projectActionPoint(0));
            assertEquals("b0", ui.sent);
            assertEquals(List.of(TerminalPanel.Command.SELL_ORDER, TerminalPanel.Command.BUY_ORDER), ui.commands);
        }
    }

    @Test
    void twoClicksCommitOnlyTheIntendedOfferOnTheCurrentSide() {
        var ui = new Client(SIZES[4], 1);
        ui.press("gui.mnera.projects.pick");
        ui.press("gui.mnera.hub.filter.sell");
        int[] point = ui.panel.projectActionPoint(3);
        ui.pressAt(point);
        assertTrue(ui.commands.isEmpty());
        ui.pressAt(point);
        assertEquals(List.of(TerminalPanel.Command.SELECT_PROJECT), ui.commands);
        assertEquals("r/200/13/-1", ui.sent);
    }

    @Test
    void remoteBasketCommitsAfterExplicitReviewEvenWhenResized() {
        for (var size : SIZES) {
            var ui = new Client(size, 1);
            for (int i = 0; i < 3; i++) ui.press("gui.mnera.hub.qty_preset");
            ui.press("gui.mnera.hub.filter.buy");
            ui.pressAt(ui.panel.basketActionPoint("add", 0));
            ui.press("gui.mnera.hub.filter.sell");
            ui.pressAt(ui.panel.basketActionPoint("add", 1));
            ui.pressAt(ui.panel.basketActionPoint("add", 0));
            ui.press("gui.mnera.basket.open");
            ui.basket("plus", 1);
            ui.panel.resize(320, 240);
            ui.rebuild();
            ui.basket("confirm", 0);
            ui.draw();
            assertTrue(ui.commands.isEmpty());
            assertTrue(ui.writes.contains("gui.mnera.basket.pay"));
            assertNull(ui.panel.basketActionPoint("check", 0));
            ui.basket("confirm", 0);
            assertEquals(List.of(TerminalPanel.Command.SETTLE_BASKET), ui.commands);
            var request = JsonLite.parseObject(ui.sent);
            assertEquals(-20, JsonLite.getLong(request, "net", 0));
            assertEquals(1, JsonLite.getInt(JsonLite.asObject(JsonLite.asObject(request.get("sell")).get("d0")), "qty", 0));
            assertEquals(2, JsonLite.getInt(JsonLite.asObject(JsonLite.asObject(request.get("buy")).get("b1")), "qty", 0));
            assertNull(ui.panel.basketActionPoint("confirm", 0));
        }
    }

    @Test
    void stockSearchCanFindTheLastOfFiveHundredAndDoesNotIssueCommands() {
        for (var size : SIZES) {
            var ui = new Client(size, 1);
            ui.press("gui.mnera.terminal.tab.stock");
            ui.draw();
            assertTrue(ui.writes.contains("test:item0"));
            ui.wheel();
            ui.draw();
            assertFalse(ui.writes.contains("test:item0"));
            ui.editors.get("gui.mnera.hub.search_placeholder").accept("ITEM499");
            ui.draw();
            assertTrue(ui.writes.contains("test:item499"));
            assertTrue(ui.commands.isEmpty());
        }
    }

    @Test
    void formPagingRetainsOtherPagesAndSubmitsOnlyTheCurrentServiceFields() {
        for (var size : SIZES) {
            var ui = new Client(size, 1);
            List<ServiceInput> fields = new ArrayList<>();
            for (int i = 0; i < 12; i++) {
                fields.add(new ServiceInput("f" + i, "name" + i, ServiceInput.InputType.TEXT,
                        "default", "", List.of(), false));
            }
            List<ServiceButton> actions = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                actions.add(new ServiceButton("act" + i, "submit" + i, ServiceButton.ButtonStyle.PRIMARY,
                        true, "", Map.of("token", "fixed")));
            }
            ServiceSection section = new ServiceSection("section", "title", List.of(), List.of(), fields, actions);
            var service = new TerminalServices.Service("test", "sample", "");
            var snap = new TerminalServices.Snapshot(List.of(service), "test",
                    new ServicePanelView("test", "", "", List.of(section), "", false));
            ui.panel.services(snap);
            ui.press("gui.mnera.terminal.tab.services");
            ui.draw();
            ui.editors.get("name0").accept("remembered");
            assertFalse(ui.panel.services(snap));
            for (int i = 0; i < 7 && !ui.actions.containsKey("submit7"); i++) {
                ui.wheel();
                ui.draw();
            }
            ui.press("submit7");
            assertEquals("remembered", ui.form.get("f0"));
            assertEquals("default", ui.form.get("f11"));
            assertEquals("fixed", ui.form.get("token"));
        }
    }

    private static Map<String, Object> snapshot(int count) {
        List<Map<String, Object>> villages = new ArrayList<>();
        for (int i = 0; i < count; i++) villages.add(Map.of("id", "v" + i, "name", "village", "level", 5));
        List<Map<String, Object>> orders = new ArrayList<>();
        for (String prefix : List.of("d", "b")) for (int i = 0; i < 10; i++) {
            orders.add(Map.of("itemId", "test:item" + i, "id", prefix + i, "unitPrice", 10L, "totalQty", 64,
                    "side", prefix.equals("d") ? "VILLAGE_BUYS" : "VILLAGE_SELLS", "seasonalBonus", true,
                    "biomeSpecialty", true));
        }
        Map<String, Object> stock = new LinkedHashMap<>();
        for (int i = 0; i < 500; i++) stock.put("test:item" + i, i + 1);
        Map<String, Object> village = new LinkedHashMap<>();
        village.put("villageId", "v0");
        village.put("villageName", "Town");
        village.put("season", "SUMMER");
        village.put("villageBalance", 400);
        village.put("playerBankBalance", 100);
        village.put("orders", orders);
        village.put("projects", Map.of("revision", "r", "manager", true, "fee", 200, "slots", 3, "rows", orders));
        village.put("inboundSummary", stock);
        village.put("outboundSummary", Map.of("test:result", 24));
        village.put("expansionDesire", Map.of("projectType", "SMALL_COTTAGE", "required", Map.of("test:item2", 12)));
        village.put("workplaces", List.of(Map.of("professionId", "mnera:lighting", "smallUnlocked", true)));
        var aid = Map.of("canCancel", true, "status", "BLOCKED", "professionId", "mnera:lighting");
        village.put("aidProjects", List.of(aid, aid, aid));
        village.put("maxAidQueue", 3);
        return Map.of("boundVillages", villages, "selectedVillage", village, "selectedId", "v0", "energyFe", 12000);
    }

    private static final class Client implements TerminalPanel.Host, IndustryPanel.Display {
        final TerminalPanel panel = new TerminalPanel(this);
        final List<Box> controls = new ArrayList<>();
        final Map<String, Runnable> actions = new LinkedHashMap<>();
        final Map<Box, Runnable> buttons = new LinkedHashMap<>();
        final Map<String, Consumer<String>> editors = new LinkedHashMap<>();
        final List<String> writes = new ArrayList<>();
        final List<Integer> villageRows = new ArrayList<>();
        final List<TerminalPanel.Command> commands = new ArrayList<>();
        Map<String, String> form;
        String sent;

        Client(int[] size, int count) {
            panel.resize(size[0], size[1]);
            panel.sync(snapshot(count), false);
            rebuild();
        }

        void draw() {
            writes.clear();
            villageRows.clear();
            panel.draw(this, (x, y, u, v, w, h) -> {
                inside(new Box(x, y, w, h));
                assertTrue(u >= 0 && v >= 0 && u + w <= 256 && v + h <= 256);
            }, "Terminal", "", 0, 0, 0);
        }

        void inside(Box b) {
            var layout = panel.layout();
            assertTrue(b.w() > 0 && b.h() > 0 && b.x() >= 0 && b.y() >= 0 && b.right() <= layout.width()
                    && b.bottom() <= layout.height(), () -> b + " outside " + layout);
        }

        void register(Box b) {
            clearOfWidgets(b);
            controls.add(b);
        }

        void clearOfWidgets(Box b) {
            inside(b);
            for (Box old : controls) assertFalse(b.x() < old.right() && old.x() < b.right()
                    && b.y() < old.bottom() && old.y() < b.bottom(), () -> old + " intersects " + b);
        }

        void press(String label) {
            assertTrue(actions.containsKey(label), () -> label + " absent in " + actions.keySet());
            actions.get(label).run();
        }

        void pressAt(int[] p) {
            assertNotNull(p);
            var action = buttons.entrySet().stream().filter(e -> e.getKey().contains(p[0], p[1])).findFirst().orElseThrow();
            action.getValue().run();
        }

        void basket(String action, int row) {
            draw();
            int[] point = panel.basketActionPoint(action, row);
            assertNotNull(point);
            assertTrue(panel.click(point[0], point[1], false));
        }

        void wheel() {
            var b = panel.layout().body();
            assertTrue(panel.scroll(b.x() + 6, b.y() + 14, -1));
        }

        @Override public void rebuild() {
            actions.clear();
            buttons.clear();
            controls.clear();
            editors.clear();
            panel.controls();
        }

        @Override public void addButton(Box b, String label, TerminalPanel.Style style,
                                       boolean enabled, boolean selected, Runnable action) {
            register(b);
            if (!enabled) return;
            actions.put(label, action);
            buttons.put(b, action);
        }
        @Override public void addInput(Box b, String label, String initial, boolean numeric, Consumer<String> change) {
            register(b);
            editors.put(label, change);
        }
        @Override public void installIndustry(Box b) { register(b); }
        @Override public void resetIndustry() {}
        @Override public String tr(String key, Object... args) { return key; }
        @Override public String profession(String id, String archetype, String fallback) { return id; }
        @Override public String station(String id) { return id; }
        @Override public String countdown(long remaining) { return "7d"; }
        @Override public void send(TerminalPanel.Command action, String value, int amount) {
            commands.add(action);
            sent = value;
        }
        @Override public void selectService(String id) {}
        @Override public void invokeService(String id, String action, Map<String, String> values) { form = values; }
        @Override public void rect(int x, int y, int w, int h, int color) { inside(new Box(x, y, w, h)); }
        @Override public void text(String value, int x, int y, int w, float scale, int color) {
            writes.add(value);
            if (value.equals("village")) villageRows.add(y);
            clearOfWidgets(new Box(x, y, w, 8));
        }
        @Override public String translate(String key, Object... args) { return key; }
        @Override public String itemName(String id) { return id; }
        @Override public void item(String id, int x, int y) { clearOfWidgets(new Box(x, y, 16, 16)); }
    }
}
