package com.monetera.mnera.village;

import static org.junit.jupiter.api.Assertions.*;

import com.monetera.mnera.village.IndustryPanel.Action;
import com.monetera.mnera.village.IndustryPanel.Bounds;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

final class HubLayoutTest {
    private static final List<HubLayout> SIZES = List.of(HubLayout.fit(320, 240), HubLayout.ORIGINAL,
            HubLayout.fit(400, 276), HubLayout.fit(421, 256), HubLayout.fit(432, 300), HubLayout.fit(1000, 600));

    @Test
    void frameCoversEveryPixelAndKeepsSocketsAtOneToOneScale() {
        assertEquals(new HubLayout(312, 232), HubLayout.fit(320, 240));
        assertEquals(new HubLayout(472, 324), HubLayout.fit(480, 332));
        assertEquals(3, HubLayout.fit(320, 240).rows());
        assertEquals(6, HubLayout.fit(480, 332).rows());
        for (HubLayout l : SIZES) {
            boolean[] painted = new boolean[l.width() * l.height()];
            l.paintFrame((x, y, u, v, w, h) -> {
                assertTrue(x >= 0 && y >= 0 && x + w <= l.width() && y + h <= l.height());
                assertTrue(u >= 0 && v >= 0 && w > 0 && h > 0 && u + w <= 332 && v + h <= 236);
                for (int j = 0; j < h; j++) {
                    for (int i = 0; i < w; i++) {
                        int idx = (y + j) * l.width() + x + i;
                        assertFalse(painted[idx]);
                        painted[idx] = true;
                        if (y + j >= l.height() - 84 && x + i < 254) {
                            assertEquals(i + x, i + u);
                            assertEquals(y + j - l.height() + 236, j + v);
                        }
                    }
                }
            });
            for (boolean covered : painted) assertTrue(covered);
            for (int i = 0; i < HubLayout.INVENTORY_SLOTS; i++) {
                assertEquals(i < 3 ? new int[]{185, 213, 233}[i] : 10 + (i - 3) % 9 * 18, l.slotX(i));
                assertEquals(i < 3 ? 156 : i < 30 ? 154 + (i - 3) / 9 * 18 : 212,
                        l.slotY(i) - l.height() + 236);
                assertEquals(-1, l.stockIndex(l.slotX(i), l.slotY(i)));
            }
        }
    }

    @Test
    void sixtyFourVirtualSlotsExcludeGuttersAndNeverCrossPhysicalSlots() {
        for (HubLayout l : SIZES) {
            int[] hits = new int[64];
            for (int y = 0; y < l.height(); y++) {
                for (int x = 0; x < l.width(); x++) {
                    int idx = l.stockIndex(x + .5, y + .5);
                    if (idx == -1) continue;
                    assertTrue(x >= l.stockX(idx) && x < l.stockX(idx) + 18);
                    assertTrue(y >= l.stockY(idx) && y < l.stockY(idx) + 18);
                    hits[idx]++;
                }
            }
            for (int i = 0; i < 64; i++) {
                assertEquals(324, hits[i]);
                assertTrue(l.stockY(i) >= 68 && l.stockY(i) + 18 <= l.bottom());
                assertTrue(l.stockX(i) >= 11 && l.stockX(i) + 18 <= 11 + l.stockWidth());
            }
        }
    }

    @Test
    void ordersAndAidGrowWithinThePageAtEverySupportedHeight() {
        for (int y = 240; y <= 332; y++) {
            HubLayout l = HubLayout.fit(480, y);
            assertTrue(l.rows() >= 3 && l.rows() <= HubLayout.MAX_ROWS);
            for (int i = 0; i < l.rows(); i++) {
                assertTrue(l.rowContentY(i) - 2 >= l.rowY(i));
                assertTrue(l.rowContentY(i) + 16 <= l.rowY(i) + l.rowHeight(i) - 2);
                assertTrue(l.rowY(i) + l.rowHeight(i) <= l.bottom());
                int x = l.actionX(), cy = l.rowContentY(i);
                assertTrue(l.onAction(i, x + l.actionWidth() / 2, cy + 7));
                assertFalse(l.onAction(i, x + l.actionWidth(), cy + 7));
                assertFalse(l.onAction(i, x, cy + 15));
                assertFalse(l.onAuto(i, x, cy));
                assertTrue(l.cartButton(i).contains(x - 6, cy + 7));
                assertFalse(l.onAuto(i, x - 6, cy + 7));
                assertTrue(l.onAuto(i, l.autoButton(i).x() + 3, cy + 7));
            }
            for (int i = 0; i < 3; i++) {
                assertTrue(l.cancelY(i) >= l.aidY(i));
                assertTrue(l.cancelY(i) + l.cancelHeight() <= l.aidY(i) + l.aidHeight(i));
                assertTrue(l.aidY(i) + l.aidHeight(i) <= l.bottom());
                assertTrue(l.onCancel(i, l.x(262), l.cancelY(i)));
                assertFalse(l.onCancel(i, l.x(318), l.cancelY(i)));
                assertFalse(l.onCancel(i, l.x(262), l.cancelY(i) + l.cancelHeight()));
            }
        }
    }

    @Test
    void industryControlsAndReserveEditorFitHubAndTerminalSizes() {
        IndustryPanel p = new IndustryPanel();
        p.sync(Map.of("industry", Map.of("revision", "a", "manager", true, "canReserve", true,
                "level", 8, "workers", 2, "capacity", 4, "trait", "mining", "paid", true, "quantity", 10)));
        for (boolean terminal : new boolean[]{false, true}) {
            for (int h = 74; h <= 268; h++) {
                int w = terminal ? 270 + h - 74 : 289 + Math.min(160, 2 * (h - 74));
                p.layout(terminal, 11, 68, w, h);
                for (Action a : Action.values()) {
                    Bounds b = p.bounds(a);
                    assertTrue(b.x() >= 11 && b.y() >= 68 && b.w() > 0 && b.h() > 0);
                    assertTrue(b.x() + b.w() <= 11 + w && b.y() + b.h() <= 68 + h);
                    for (Action other : Action.values()) {
                        if (a != other) assertFalse(intersects(b, p.bounds(other)));
                    }
                }
                assertFalse(intersects(p.reserveBounds(), p.bounds(Action.APPLY)));
                assertFalse(intersects(p.reserveBounds(), p.bounds(Action.STOP)));
                var d = new Display(new Bounds(11, 68, w, h));
                p.draw(terminal, d);
                p.click(Action.RESERVE);
                assertTrue(p.editingReserve());
                p.draw(terminal, d);
                p.reset();
            }
        }
    }

    @Test
    void warehouseSummariesAndGrowthCardsStayClearOfTheRealInventory() {
        for (HubLayout l : SIZES) {
            var pages = new HubPages(l, new Display(new Bounds(11, 68, l.bodyWidth(), l.bodyHeight())));
            pages.warehouse(Map.of("minecraft:stone", 200, "minecraft:dirt", 2), 120, 70);
            pages.aid("mnera:lighting", false, "minecraft:lantern", "Lighting", 50, true, 1.3, 2, true, 8, 25, 3, 3);
            for (int i = 0; i < 3; i++) pages.aidRow(i, "Lighting", "Collecting", 3, false, 50);
            var goals = new HubPages.Goals(5, 20, 100, 600, 30, 500, 500, 200);
            for (ProjectType type : ProjectType.values()) {
                var items = type.defaultRequiredMaterials(BiomeStyle.PLAINS).entrySet().stream()
                        .map(e -> new HubPages.Material(e.getKey(), 1, e.getValue())).toList();
                pages.growth(goals, "House", -1, "Materials", items);
                for (int i = 0; i < items.size(); i++) {
                    var b = HubPages.material(l, i, items.size());
                    assertTrue(b.y() + 16 <= l.bottom() - 18);
                    assertTrue(b.w() >= 36);
                }
            }
            pages.growth(goals, "House", 64, "Building", List.of());
            pages.settings("Village", "Stations", "Owner");
            new HubPages(l, new Display(new Bounds(182, l.height() - 84, l.width() - 182, 84)))
                    .accounts("200", 5, 6, 1.11, true, "300", "1d", "Feedback");
        }
    }

    private static boolean intersects(Bounds a, Bounds b) {
        return a.x() < b.x() + b.w() && b.x() < a.x() + a.w()
                && a.y() < b.y() + b.h() && b.y() < a.y() + a.h();
    }

    private record Display(Bounds viewport) implements IndustryPanel.Display {
        public void rect(int x, int y, int width, int height, int color) {
            assertTrue(width > 0 && height > 0 && x >= viewport.x() && y >= viewport.y()
                    && x + width <= viewport.x() + viewport.w() && y + height <= viewport.y() + viewport.h(),
                    () -> x + "," + y + " " + width + "x" + height + " outside " + viewport);
        }

        public void text(String value, int x, int y, int width, float scale, int color) {
            rect(x, y, width, (int) Math.ceil(8 * scale), color);
        }

        public String translate(String key, Object... args) { return key; }
        public String itemName(String id) { return id; }
        public void item(String id, int x, int y) { rect(x, y, 16, 16, 0); }
    }
}
