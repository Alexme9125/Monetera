package com.monetera.mnera.village;

import static org.junit.jupiter.api.Assertions.*;

import com.monetera.mnera.api.market.MacroEventRegistry;
import com.monetera.mnera.core.JsonLite;
import com.monetera.mnera.core.MacroEconomyEngine;
import com.monetera.mnera.core.MneraConfig;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class MarketBoardTest {
    private static final class Bounds implements IndustryPanel.Display {
        final int w;
        final int h;
        final List<String> labels = new ArrayList<>();

        Bounds(int w, int h) {
            this.w = w;
            this.h = h;
        }

        public void rect(int x, int y, int width, int height, int color) {
            assertTrue(x >= 11 && y >= 51 && width > 0 && height > 0 && x + width <= 11 + w && y + height <= 51 + h,
                    () -> "Outside " + w + "x" + h + " at " + x + "," + y + " size " + width + "x" + height);
        }

        public void text(String value, int x, int y, int width, float scale, int color) {
            assertTrue(scale > 0);
            rect(x, y, width, (int) Math.ceil(9 * scale), color);
            labels.add(value);
        }

        public String translate(String key, Object... args) { return key + List.of(args); }
        public String itemName(String id) { throw new AssertionError(); }
        public void item(String id, int x, int y) { throw new AssertionError(); }
    }

    @Test
    void serverSnapshotCarriesLastWeeklyReceiptsAndHistoricalPointsThroughJson() {
        var economy = new MacroEconomyEngine().setMacroEventRegistry(new MacroEventRegistry());
        var village = new VillageRecord(UUID.randomUUID(), "minecraft:overworld", "Village",
                new BlockPos3i(0, 64, 0), BiomeStyle.PLAINS);
        economy.advanceDemandCycle(0);
        for (int i = 1; i <= 55; ++i) {
            economy.recordMinting(2_000);
            economy.recordTrade("minecraft:bread", 2, 12, false, 29);
            economy.advanceDemandCycle(168_000L * i);
        }
        var snapshot = MarketBoard.snapshot(economy, village, MneraConfig.defaults(), "SPRING", 1, 1_000);
        String text = JsonLite.toJson(snapshot);
        assertTrue(text.length() < 8192);
        var data = JsonLite.asObject(JsonLite.parse(text));
        assertEquals(48, JsonLite.asArray(data.get("history")).size());
        assertEquals(2000, JsonLite.getLong(data, "issuance", 0));
        assertEquals(-29, JsonLite.getLong(data, "trade", 0));
        assertEquals("spring", data.get("season"));
        data.put("event", "test.event");
        for (boolean terminal : List.of(true, false)) {
            for (int[] area : List.of(new int[]{289, 91}, new int[]{449, 183}, new int[]{596, 278})) {
                var display = new Bounds(area[0], area[1]);
                MarketBoard.draw(display, data, 11, 51, display.w, display.h, terminal, 130, 51 + display.h - 22);
                assertTrue(display.labels.contains("+2000 UC"));
                assertTrue(display.labels.contains("-29 UC"));
                assertTrue(display.labels.stream().anyMatch(v -> v.startsWith("gui.mnera.market.ago[")
                        && v.contains("CPI") && v.contains("%")));
            }
        }
    }

    @Test
    void emptyHistoryAndStableLowPricesDoNotAnnounceAFallingTrend() {
        var display = new Bounds(289, 91);
        MarketBoard.draw(display, Map.of("cpi", .90, "target", .90), 11, 51, 289, 91, false, -1, -1);
        assertTrue(display.labels.stream().anyMatch(s -> s.contains("market.collecting")));
        assertTrue(display.labels.stream().anyMatch(s -> s.contains("market.low")));
        assertTrue(display.labels.stream().anyMatch(s -> s.contains("market.flat")));
    }
}
