package com.monetera.mnera.village;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Loader-independent ledger pages. All coordinates are relative to the hub's top left. */
public final class HubPages {
    private static final int GOLD = 0xFFFFDF86;
    private static final int ICE = 0xFFE0F0FF;
    private static final int BLUE = 0xFF99C5E9;
    private static final int AQUA = 0xFF68E6F7;
    private static final int MINT = 0xFF78F1B1;
    private static final int AMBER = 0xFFFFB372;
    private static final String WIDE = "gui.mnera.hub.wide.";
    private final HubLayout l;
    private final IndustryPanel.Display d;
    private final boolean tall;
    private final float font;
    private final float small;

    /** One component of the next growth project, with a physical icon and a hover target. */
    public record Material(String item, int delivered, int needed) {}

    /** Three independent upgrade targets, in the village's own currency and population units. */
    public record Goals(int level, int population, long volume, long funds, int needPop,
                        long needVolume, long needFunds, long cost) {}

    /** Builds the common layout around the loader's native rendering interface. */
    public HubPages(HubLayout layout, IndustryPanel.Display display) {
        l = layout;
        d = display;
        tall = layout.bodyHeight() >= 109;
        font = tall ? 0.95F : 0.73F;
        small = tall ? 0.81F : 0.62F;
    }

    private void panel(int x, int y, int w, int h, int accent) {
        d.rect(x, y, w, h, 0xFF304259);
        d.rect(x + 1, y + 1, w - 2, h - 2, 0xFF101D2B);
        d.rect(x, y, 2, h, accent);
    }

    private void bar(int x, int y, int width, int height, double value, int color) {
        d.rect(x, y, width, height, 0xFF24394A);
        int fill = Math.min(width, (int) Math.round(width * Math.min(1, value)));
        if (fill > 0) d.rect(x, y, fill, height, color);
    }

    /** Bank status and storage fill levels alongside the native inventory and upgrade slots. */
    public void accounts(String bank, int inbound, int outbound, double cpi, boolean loader, String trade,
                         String remaining, String feedback) {
        int y = l.height() - 55, w = l.width() - 200;
        boolean wide = w >= 210;
        d.text(d.translate(WIDE + "ledger"), 255, y - 21, l.width() - 264, 0.82F, 0xFF473120);
        String[] rows = {
                d.translate("gui.mnera.hub.status.bank", bank),
                d.translate("gui.mnera.hub.status.inbound", inbound),
                d.translate("gui.mnera.hub.status.outbound", outbound),
                d.translate("gui.mnera.hub.status.cpi", String.format(Locale.ROOT, "%.2f", cpi)),
                d.translate(loader ? "gui.mnera.hub.status.cl_on" : "gui.mnera.hub.status.cl_off")
        };
        int[] colors = {GOLD, 0xFF83CBFF, 0xFFFFBA64, cpi > 1.08 ? AMBER : MINT, loader ? AQUA : BLUE};
        int col = wide ? (w - 5) / 2 : w;
        for (int i = 0; i < rows.length; i++) {
            if (!wide && !feedback.isBlank() && i >= 3) continue;
            d.text(rows[i], 187, y + i * 9, col, 0.79F, colors[i]);
        }
        if (wide) {
            int second = 187 + col + 5;
            d.rect(second - 4, y, 1, 43, 0xFF364B61);
            d.text(d.translate(WIDE + "trade", trade), second, y, col, 0.76F, ICE);
            bar(second, y + 11, col, 4, inbound / (double) CooperationHubStorage.INBOUND_SLOTS, colors[1]);
            bar(second, y + 20, col, 4, outbound / (double) CooperationHubStorage.OUTBOUND_SLOTS, colors[2]);
            d.text(d.translate(WIDE + "day", remaining), second, y + 27, col, 0.74F, GOLD);
            if (!feedback.isBlank()) d.text(feedback, second, y + 36, col, 0.7F, AMBER);
        } else if (!feedback.isBlank()) {
            d.text(feedback, 187, y + 30, w, 0.77F, AMBER);
        }
    }

    /** Summarizes the current filtered warehouse page, never a second copy of its clickable slots. */
    public void warehouse(Map<String, Integer> totals, int in, int out) {
        if (l.stockRail()) {
            int x = 16 + l.stockWidth(), w = l.bodyWidth() - l.stockWidth() - 5;
            int h = Math.min(l.bodyHeight(), l.pitchY() * 4);
            panel(x, 68, w, h, AQUA);
            int count = totals.values().stream().mapToInt(Integer::intValue).sum();
            d.text(d.translate(WIDE + "stock"), x + 6, 74, w - 11, font, GOLD);
            d.text(d.translate(WIDE + "stock_totals", totals.size(), count), x + 6, 86, w - 11, small, ICE);
            int step = (h - 29) / 2;
            for (int i = 0; i < 2; i++) {
                int used = i == 0 ? in : out;
                String key = i == 0 ? "gui.mnera.hub.status.inbound" : "gui.mnera.hub.status.outbound";
                int y = 99 + i * step;
                d.text(d.translate(key, used), x + 6, y, w - 11, small, i == 0 ? BLUE : AMBER);
                int capacity = i == 0 ? CooperationHubStorage.INBOUND_SLOTS : CooperationHubStorage.OUTBOUND_SLOTS;
                bar(x + 6, y + step - 9, w - 12, 3, used / (double) capacity, i == 0 ? BLUE : AMBER);
            }
        }
        int y = l.stockSummaryY(), h = l.bottom() - y;
        if (h < 22) return;
        panel(11, y, l.bodyWidth(), h, GOLD);
        int cols = l.bodyWidth() >= 386 ? 4 : 3;
        int col = (l.bodyWidth() - 10) / cols;
        boolean heading = h >= 37;
        if (heading) d.text(d.translate(WIDE + "most"), 17, y + 4, l.bodyWidth() - 12, small, GOLD);
        int cy = y + (h - 16 + (heading ? 12 : 0)) / 2;
        var sorted = totals.entrySet().stream().sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                .limit(cols).toList();
        for (int i = 0; i < sorted.size(); i++) {
            var entry = sorted.get(i);
            int x = 16 + i * col;
            d.item(entry.getKey(), x, cy);
            d.text(d.itemName(entry.getKey()), x + 18, cy, col - 22, 0.72F, ICE);
            d.text("× " + entry.getValue(), x + 18, cy + 9, col - 22, 0.68F, BLUE);
        }
    }

    /** Renders both upgrade goals and current construction without reducing supplies to an ellipsis. */
    public void growth(Goals goals, String title, int percent, String details, List<Material> materials) {
        int w = l.goalsWidth(), h = l.bodyHeight() - 18;
        int x = 16 + w, right = l.bodyWidth() - w - 5;
        panel(11, 68, w, h, GOLD);
        panel(x, 68, right, h, AQUA);
        boolean max = goals.level() >= 10;
        String summary = max ? d.translate("gui.mnera.hub.max_level")
                : d.translate("gui.mnera.hub.upgrade_cost", goals.cost());
        boolean room = h >= 94;
        if (room) d.text(d.translate(WIDE + "upgrade"), 17, 73, w - 12, font, ICE);
        d.text(summary, 17, room ? 87 : 71, w - 12, small, GOLD);
        int start = room ? 100 : 81, spacing = (68 + h - start) / 3;
        String[] labels = {"goal_population", "goal_volume", "goal_funds"};
        long[] values = {goals.population(), goals.volume(), goals.funds()};
        long[] targets = {goals.needPop(), goals.needVolume(), goals.needFunds()};
        for (int i = 0; i < labels.length; i++) {
            int cy = start + spacing * i;
            boolean done = max || values[i] >= targets[i];
            String amount = values[i] + (max ? "" : " / " + targets[i]);
            d.text(d.translate(WIDE + labels[i]) + "  " + amount, 17, cy, w - 12, small, done ? MINT : ICE);
            bar(17, cy + (room ? 12 : 10), w - 12, room ? 4 : 2,
                    max ? 1 : values[i] / (double) Math.max(1L, targets[i]), done ? MINT : BLUE);
        }
        d.text(title, x + 6, 72, right - 12, font, AQUA);
        if (percent >= 0) {
            bar(x + 6, 68 + h / 2 - 3, right - 12, 7, percent / 100.0, MINT);
            d.text(details, x + 6, 68 + h - 15, right - 12, small, BLUE);
        } else if (materials.isEmpty()) {
            d.text(details, x + 6, 68 + h / 2, right - 12, small, BLUE);
        } else {
            if (h >= 75) d.text(details, x + 6, 86, right - 12, small, BLUE);
            if (h >= 118) d.text(d.translate(WIDE + "materials"), x + 6, 102, right - 12, small, GOLD);
            for (int i = 0; i < materials.size(); i++) {
                var cell = material(i, materials.size());
                var m = materials.get(i);
                d.item(m.item(), cell.x(), cell.y());
                boolean named = cell.w() >= 67 && cell.h() >= 19;
                if (named) d.text(d.itemName(m.item()), cell.x() + 18, cell.y(), cell.w() - 20, small, ICE);
                d.text(m.delivered() + "/" + m.needed(), cell.x() + 18, cell.y() + (named ? 10 : 4),
                        cell.w() - 20, small, m.delivered() >= m.needed() ? MINT : AMBER);
            }
        }
    }

    /** Mirrored by the two item tooltip adapters. */
    public static IndustryPanel.Bounds material(HubLayout layout, int index, int count) {
        int h = layout.bodyHeight() - 18;
        int offset = h >= 118 ? 48 : h >= 75 ? 31 : 15;
        int w = layout.bodyWidth() - layout.goalsWidth() - 15;
        int rows = Math.min(Math.max(1, (h - offset) / 18), Math.max(1, (count + 1) / 2));
        int cols = (count + rows - 1) / rows;
        int pitch = w / Math.max(1, cols), step = Math.max(16, (h - offset) / rows);
        int x = 21 + layout.goalsWidth() + (index % cols) * pitch;
        int y = 68 + offset + (index / cols) * step + (step - 16) / 3;
        return new IndustryPanel.Bounds(x, y, pitch, step);
    }

    private IndustryPanel.Bounds material(int index, int count) { return material(l, index, count); }

    static String aidBenefit(IndustryPanel.Display d, String id, boolean large) {
        CivicProject type = CivicProject.fromId(id);
        if (type == null || type.benefitKey().isEmpty()) return "";
        int count = type.units(large ? WorkplaceSize.LARGE : WorkplaceSize.SMALL);
        return d.translate(type.benefitKey(), count, count);
    }

    /** Common area for project selection, public receipts, and the employment multiplier. */
    public void aid(String id, boolean large, String icon, String name, long quote, boolean unlocked, double speed, int jobless,
                    boolean bonus, int percent, int threshold, int size, int limit) {
        int x = l.x(29), w = l.span(29, 118);
        panel(x, 68, w, 16, AQUA);
        if (!icon.isBlank()) d.item(icon, x + 2, 68);
        d.text(name, x + 21, 72, w - 24, font, ICE);
        int gap = (l.aidY(0) - 84) / 2;
        d.text(d.translate("gui.mnera.aid.quote", quote, VillageRecord.aidTreasuryShare(quote)),
                12, 84 + (gap - 6) / 2, l.span(11, 149), small, unlocked ? GOLD : AMBER);
        d.text(d.translate("gui.mnera.aid.gather_rate", String.format(Locale.ROOT, "%.2f", speed), jobless),
                l.x(165), 84 + (gap - 6) / 2, l.span(165, 155), small, BLUE);
        String message = aidBenefit(d, id, large);
        if (message.isEmpty()) {
            message = bonus ? d.translate("gui.mnera.aid.bonus_active", percent)
                    : d.translate("gui.mnera.aid.bonus_inactive", threshold);
        }
        d.text(message, 12, 84 + gap + (gap - 6) / 2, l.span(11, 208), small, bonus ? MINT : BLUE);
        d.text(d.translate("gui.mnera.aid.queue_header", size, limit), l.x(223), 84 + gap + (gap - 6) / 2,
                l.span(223, 97), small, GOLD);
        if (size == 0) {
            panel(11, l.aidY(0), l.bodyWidth(), l.bottom() - l.aidY(0), BLUE);
            d.text(d.translate("gui.mnera.aid.queue_empty"), 18, (l.aidY(0) + l.bottom()) / 2 - 4,
                    l.bodyWidth() - 14, font, BLUE);
        }
    }

    /** One queued project. Native cancel buttons and tooltips use the same row index. */
    public void aidRow(int i, String name, String status, int percent, boolean blocked, long paid) {
        int y = l.aidY(i), h = l.aidHeight(i);
        int color = blocked ? AMBER : AQUA;
        panel(11, y, l.bodyWidth(), h, color);
        int line = y + (h >= 22 ? 3 : Math.max(1, (h - 8) / 2));
        d.text(name, 16, line, l.x(142) - 20, h < 14 ? 0.61F : small, ICE);
        d.text(status, l.x(142), line, l.span(142, 117), h < 14 ? 0.61F : small, color);
        if (h >= 22) d.text(d.translate(WIDE + "paid", paid), 16, y + h - 12, l.span(16, 240), 0.72F, GOLD);
        bar(14, y + h - 2, l.x(260) - 15, 1, percent / 100.0, color);
    }

    /** A centered settings sheet under the text field and above the two destructive actions. */
    public void settings(String radius, String logistic, String permission) {
        int top = 88, h = l.bottom() - 18 - top;
        panel(11, top, l.bodyWidth(), h, GOLD);
        String[] lines = {radius, logistic, permission};
        for (int i = 0; i < lines.length; i++) {
            d.text(lines[i], 17, top + (2 * i + 1) * h / 6 - 3, l.bodyWidth() - 12, small,
                    i == 0 ? ICE : i == 1 ? AQUA : AMBER);
        }
    }
}
